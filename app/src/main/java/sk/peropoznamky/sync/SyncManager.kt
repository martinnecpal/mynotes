package sk.peropoznamky.sync

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import sk.peropoznamky.BuildConfig
import sk.peropoznamky.R
import sk.peropoznamky.model.NoteRepository
import java.io.File
import java.io.IOException
import java.util.Properties

/** Otvorené okno aplikácie, ktoré musí vedieť o zmenách zo synchronizácie. */
interface SyncHost : LocalGate {
    suspend fun onSynced()
}

sealed interface SyncStatus {
    data object Disconnected : SyncStatus
    data object Waiting : SyncStatus
    data object Running : SyncStatus
    class Done(val time: Long, val problems: Int) : SyncStatus
    class Failed(val message: String) : SyncStatus
}

/**
 * Riadi synchronizáciu s Dropboxom: po uložení poznámky, priebežne pri otvorenej aplikácii
 * (čakaním na zmeny v Dropboxe) a na pozadí cez JobScheduler.
 */
class SyncManager private constructor(private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncLock = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val account = AccountFile(File(ctx.noBackupFilesDir, "dropbox.properties"))
    private val state by lazy { SyncState(File(ctx.noBackupFilesDir, "dropbox-stav.tsv")) }
    private val repo = NoteRepository(File(ctx.filesDir, "notes"), File(ctx.noBackupFilesDir, "trash"))
    private val jobs = ctx.getSystemService(JobScheduler::class.java)

    @Volatile private var client: DropboxClient? = account.refreshToken?.let { DropboxClient(APP_KEY, it, BuildConfig.DROPBOX_FOLDER) }
    @Volatile var host: SyncHost? = null
    @Volatile private var foreground: Job? = null
    /** Môže byť niečo neodoslané. Po spustení to nevieme, preto true. */
    @Volatile private var unsent = true

    var status by mutableStateOf<SyncStatus>(if (client == null) SyncStatus.Disconnected else SyncStatus.Waiting)
        private set
    var email by mutableStateOf(account.email)
        private set
    /** Miesto v Dropboxe; null, kým ho nepoznáme. */
    var space by mutableStateOf<SpaceUsage?>(null)
        private set
    @Volatile private var spaceTime = 0L

    init {
        scope.launch {
            for (r in requests) {
                val ok = sync(onlyUnsent = true)
                // Opakovať má zmysel len pri otvorenej aplikácii, inak to dokončí úloha na pozadí.
                if ((!ok || unsent) && foreground?.isActive == true) requests.trySend(Unit)
                delay(MIN_INTERVAL_MS) // pri súvislom písaní neposielať každý ťah zvlášť
            }
        }
    }

    val connected: Boolean get() = status != SyncStatus.Disconnected && client != null

    /** Adresa na prihlásenie. Overovací reťazec sa uloží, lebo systém môže aplikáciu medzitým ukončiť. */
    fun beginConnect(): String {
        val verifier = DropboxAuth.newVerifier()
        account.update { setProperty(AccountFile.VERIFIER, verifier) }
        return DropboxAuth.authorizeUrl(APP_KEY, verifier)
    }

    /** Dokončí prihlásenie. Vráti text chyby alebo null. */
    suspend fun finishConnect(code: String): String? = withContext(Dispatchers.IO) {
        val verifier = account.verifier ?: return@withContext ctx.getString(R.string.connect_first)
        try {
            val t = DropboxClient.exchangeCode(APP_KEY, code.trim(), verifier)
            val c = DropboxClient(APP_KEY, t.refreshToken, BuildConfig.DROPBOX_FOLDER)
            val mail = try { c.accountEmail() } catch (e: IOException) { "" }
            syncLock.withLock {
                // Iný účet: starý stav by jeho chýbajúce poznámky považoval za zmazané.
                if (t.accountId != account.accountId) state.clear()
                account.update {
                    setProperty(AccountFile.TOKEN, t.refreshToken)
                    setProperty(AccountFile.ACCOUNT, t.accountId)
                    setProperty(AccountFile.EMAIL, mail)
                    remove(AccountFile.VERIFIER)
                }
                client = c
                space = null
                spaceTime = 0
                email = mail
                status = SyncStatus.Waiting
            }
            withContext(Dispatchers.Main) { onForeground() }
            null
        } catch (e: DropboxException) {
            Log.w(TAG, "Prihlásenie zlyhalo", e)
            if (e.status == 400) ctx.getString(R.string.code_invalid) else ctx.getString(R.string.dropbox_error, e.status)
        } catch (e: IOException) {
            Log.w(TAG, "Prihlásenie zlyhalo", e)
            ctx.getString(R.string.dropbox_unavailable)
        }
    }

    /** Odpojí zariadenie a zabudne účet; poznámky ostanú v zariadení aj v Dropboxe. */
    fun disconnect() {
        stopWaiting()
        scope.launch {
            syncLock.withLock {
                val c = client
                try {
                    forget()
                    account.update { clear() }
                    email = ""
                    // Bez čísla účtu sa nedá zistiť, či sa nabudúce pripojí ten istý; porovná sa všetko odznova.
                    state.clear()
                } catch (e: IOException) {
                    Log.w(TAG, "Údaje o účte sa nepodarilo zmazať", e)
                }
                try {
                    c?.revoke()
                } catch (e: IOException) {
                    Log.w(TAG, "Zrušenie prístupu v Dropboxe zlyhalo", e)
                }
            }
        }
    }

    /** Zruší pripojenie. Účet si pamätá, aby po vypršaní prístupu synchronizácia plynulo pokračovala. */
    private fun forget() {
        account.update { remove(AccountFile.TOKEN) }
        client = null
        space = null
        spaceTime = 0
        jobs.cancel(JOB_ONCE)
        jobs.cancel(JOB_PERIODIC)
        status = SyncStatus.Disconnected
    }

    /** Poznámka sa zmenila; odošle sa hneď, pri súvislom písaní najviac raz za [MIN_INTERVAL_MS]. */
    fun request() {
        unsent = true
        if (client != null) requests.trySend(Unit)
    }

    /** Úplná synchronizácia na pokyn používateľa, bez čakania. */
    fun syncNow() {
        scope.launch { sync() }
    }

    /** Obnoví nečitateľnú poznámku [key] z Dropboxu. Vráti text chyby alebo null. */
    suspend fun restore(key: String): String? = withContext(Dispatchers.IO) {
        syncLock.withLock {
            val c = client ?: return@withLock ctx.getString(R.string.dropbox_not_connected)
            try {
                when (SyncEngine(repo, c, state, host ?: DirectGate).restore(key)) {
                    SyncEngine.Restore.DONE -> null
                    SyncEngine.Restore.NOT_FOUND -> ctx.getString(R.string.dropbox_not_found)
                    SyncEngine.Restore.UNREADABLE -> ctx.getString(R.string.dropbox_unreadable)
                    SyncEngine.Restore.CHANGED -> ctx.getString(R.string.dropbox_changed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DropboxAuthException) {
                Log.w(TAG, "Prístup zrušený", e)
                forget()
                ctx.getString(R.string.dropbox_reconnect)
            } catch (e: DropboxException) {
                Log.w(TAG, "Obnova zlyhala", e)
                ctx.getString(R.string.dropbox_error, e.status)
            } catch (e: IOException) {
                Log.w(TAG, "Obnova zlyhala", e)
                ctx.getString(R.string.dropbox_restore_failed)
            } catch (e: JSONException) {
                Log.w(TAG, "Neznáma odpoveď pri obnove", e)
                ctx.getString(R.string.dropbox_unknown_answer)
            }
        }.also { syncNow() } // zoznam súborov posunul pozíciu čakania na zmeny, ostatné zmeny treba spracovať
    }

    /** Zistí miesto v Dropboxe, najviac raz za [maxAgeMs]. Pri chybe ostane posledný známy údaj. */
    fun refreshSpace(maxAgeMs: Long = SPACE_DIALOG_MS) {
        val c = client ?: return
        val now = System.currentTimeMillis()
        if (now - spaceTime < maxAgeMs) return
        spaceTime = now
        scope.launch {
            try {
                val s = c.spaceUsage()
                if (client === c) space = s
            } catch (e: IOException) {
                Log.w(TAG, "Miesto v Dropboxe sa nepodarilo zistiť", e)
            } catch (e: JSONException) {
                Log.w(TAG, "Neznáma odpoveď o mieste v Dropboxe", e)
            }
        }
    }

    /** Kým je aplikácia na obrazovke, zmeny z iných zariadení prichádzajú priebežne. */
    fun onForeground() {
        stopWaiting()
        if (client == null) return
        if (jobs.getPendingJob(JOB_PERIODIC) == null) {
            schedule(JOB_PERIODIC) { setPeriodic(PERIOD_MS).setPersisted(true) }
        }
        foreground = scope.launch {
            var compare = true
            while (isActive) {
                val ok = !compare || sync()
                val c = client ?: return@launch
                val cursor = c.cursor
                compare = true
                val pause = if (!ok || cursor == null) RETRY_S else try {
                    val change = c.waitForChange(cursor)
                    compare = change.changed // bez zmeny netreba sťahovať zoznam
                    change.pauseS
                } catch (e: IOException) {
                    Log.i(TAG, "Čakanie na zmeny prerušené: ${e.message}")
                    RETRY_S
                }
                delay(pause * 1000L)
            }
        }
    }

    /** Odošle neodoslané zmeny hneď, bez čakania na odstup. */
    fun sendUnsent() {
        if (client != null && unsent) scope.launch { sync(onlyUnsent = true) }
    }

    /** Pri odchode z aplikácie: dokončiť hneď, a ak nie je sieť alebo systém aplikáciu ukončí, neskôr. */
    fun onBackground() {
        stopWaiting()
        if (client == null || !unsent) return
        sendUnsent()
        schedule(JOB_ONCE) { setPersisted(true) }
    }

    private fun stopWaiting() {
        foreground?.cancel()
        val stop = client?.waitCanceller() ?: return
        scope.launch { stop() }
    }

    private fun schedule(id: Int, setup: JobInfo.Builder.() -> Unit) {
        val job = JobInfo.Builder(id, ComponentName(ctx, SyncJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .apply(setup)
            .build()
        if (jobs.schedule(job) != JobScheduler.RESULT_SUCCESS) Log.w(TAG, "Úloha $id sa nenaplánovala")
    }

    /** Úloha na pozadí: jednorazová len dokončí odoslanie, pravidelná porovná všetko. */
    suspend fun runJob(id: Int): Boolean = sync(onlyUnsent = id == JOB_ONCE)

    /**
     * Jedna synchronizácia. S [onlyUnsent] len odošle miestne zmeny, pokiaľ možno bez zoznamu súborov.
     * False = nepodarila sa a má zmysel skúsiť ju neskôr.
     */
    private suspend fun sync(onlyUnsent: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        syncLock.withLock {
            val c = client ?: return@withLock true
            if (onlyUnsent && !unsent) return@withLock true
            var done = false
            try {
                val h = host
                unsent = false // zmena počas synchronizácie ho znova nastaví
                val engine = SyncEngine(repo, c, state, h ?: DirectGate) { status = SyncStatus.Running }
                if (onlyUnsent && engine.pushEdits()) {
                    Log.d(TAG, "Odoslané bez zoznamu")
                    status = SyncStatus.Done(System.currentTimeMillis(), 0)
                    done = true
                    return@withLock true
                }
                Log.d(TAG, "Úplné porovnanie")
                val r = engine.run()
                if (r.incomplete) request()
                if (r.localChanged) h?.onSynced()
                if (r.problems.isNotEmpty()) Log.w(TAG, "Nečitateľné poznámky: ${r.problems}")
                status = SyncStatus.Done(System.currentTimeMillis(), r.problems.size)
                done = true
                true
            } catch (e: CancellationException) {
                status = SyncStatus.Waiting
                throw e
            } catch (e: DropboxAuthException) {
                Log.w(TAG, "Prístup zrušený", e)
                forget()
                status = SyncStatus.Failed(ctx.getString(R.string.dropbox_reconnect))
                true
            } catch (e: DropboxException) {
                Log.w(TAG, "Synchronizácia zlyhala", e)
                status = SyncStatus.Failed(explain(e))
                false
            } catch (e: IOException) {
                Log.w(TAG, "Synchronizácia zlyhala", e)
                status = SyncStatus.Failed(ctx.getString(R.string.sync_offline))
                false
            } catch (e: Exception) {
                Log.e(TAG, "Neočakávaná chyba synchronizácie", e)
                status = SyncStatus.Failed(ctx.getString(R.string.sync_failed))
                false
            } finally {
                if (!done) unsent = true
                else if (host != null) refreshSpace(SPACE_SYNC_MS)
            }
        }
    }

    private fun explain(e: DropboxException) = when {
        "insufficient_space" in e.message.orEmpty() -> ctx.getString(R.string.sync_no_space)
        "missing_scope" in e.message.orEmpty() -> ctx.getString(R.string.sync_no_scope)
        else -> ctx.getString(R.string.sync_dropbox_error, e.status)
    }

    /** Údaje účtu mimo zálohy Androidu, aby sa token nedostal do iného zariadenia. */
    private class AccountFile(private val file: File) {
        private val p = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }
        val refreshToken: String? get() = p.getProperty(TOKEN)
        val accountId: String? get() = p.getProperty(ACCOUNT)
        val email: String get() = p.getProperty(EMAIL, "")
        val verifier: String? get() = p.getProperty(VERIFIER)

        @Synchronized fun update(change: Properties.() -> Unit) {
            p.change()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { p.store(it, null) }
            if (!tmp.renameTo(file)) throw IOException("Účet sa nepodarilo uložiť")
        }

        companion object {
            const val TOKEN = "refresh_token"
            const val ACCOUNT = "account_id"
            const val EMAIL = "email"
            const val VERIFIER = "verifier"
        }
    }

    companion object {
        private const val TAG = "DropboxSync"
        private const val APP_KEY = BuildConfig.DROPBOX_APP_KEY
        private const val JOB_ONCE = 1
        private const val JOB_PERIODIC = 2
        private const val PERIOD_MS = 60 * 60 * 1000L
        private const val MIN_INTERVAL_MS = 60_000L
        private const val RETRY_S = 30
        private const val SPACE_SYNC_MS = 10 * 60_000L
        private const val SPACE_DIALOG_MS = 10_000L

        /** Bez app key je synchronizácia vypnutá a v UI sa nezobrazí. */
        val available get() = APP_KEY.isNotEmpty()

        @Volatile private var instance: SyncManager? = null

        fun get(context: Context): SyncManager = instance ?: synchronized(this) {
            instance ?: SyncManager(context.applicationContext).also { instance = it }
        }
    }
}

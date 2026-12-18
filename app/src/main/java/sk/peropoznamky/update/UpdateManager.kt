package sk.peropoznamky.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sk.peropoznamky.BuildConfig
import java.io.IOException

sealed interface UpdateState {
    data object Idle : UpdateState
    /** Kontrola z ponuky; kontrola pri spustení sa nezobrazuje. */
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    class Available(val release: AppRelease) : UpdateState
    class Downloading(val progress: Float) : UpdateState
    /** Systém žiada potvrdenie; UI otvorí [intent], až keď je aplikácia viditeľná. */
    class Confirm(val intent: Intent) : UpdateState
    class Failed(val message: String) : UpdateState
}

/** Kontrola novej verzie na GitHube, stiahnutie a odovzdanie systému na inštaláciu. Volať na hlavnom vlákne. */
class UpdateManager private constructor(private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = ctx.getSharedPreferences("aktualizacia", Context.MODE_PRIVATE)
    private val client = ReleaseClient()
    private var job: Job? = null

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    /** Pri otvorení aplikácie; nič nezobrazí, ak nie je čo ponúknuť alebo nie je sieť. */
    fun checkOnStart() {
        val now = System.currentTimeMillis()
        if (state != UpdateState.Idle || job?.isActive == true) return
        if (UpdateSchedule.shouldCheck(now, prefs.getLong(LAST_CHECK, 0))) check(manual = false)
    }

    /** Z ponuky: vždy ukáže výsledok a nehľadí na „Neskôr“. */
    fun checkNow() {
        job?.cancel()
        state = UpdateState.Checking
        check(manual = true)
    }

    private fun check(manual: Boolean) {
        job = scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { client.latest() }
                val now = System.currentTimeMillis()
                prefs.edit { putLong(LAST_CHECK, now) }
                val snoozed = if (manual) 0 else prefs.getInt(SNOOZED, 0)
                val offer = r != null && UpdateSchedule.shouldOffer(now, BuildConfig.VERSION_CODE, r.versionCode, snoozed, prefs.getLong(SNOOZED_AT, 0))
                state = if (r != null && offer) UpdateState.Available(r) else if (manual) UpdateState.UpToDate else UpdateState.Idle
            } catch (e: IOException) {
                Log.i(TAG, "Kontrola verzie zlyhala: ${e.message}")
                if (manual) state = UpdateState.Failed("Novú verziu sa nepodarilo zistiť. Skontroluj pripojenie k internetu.")
            }
        }
    }

    fun later(r: AppRelease) {
        prefs.edit { putInt(SNOOZED, r.versionCode).putLong(SNOOZED_AT, System.currentTimeMillis()) }
        state = UpdateState.Idle
    }

    /** Zavrie okno; prebiehajúcu kontrolu alebo sťahovanie zruší. */
    fun dismiss() {
        job?.cancel()
        state = UpdateState.Idle
    }

    fun canInstall() = ctx.packageManager.canRequestPackageInstalls()

    /** Systém môže aplikáciu pri zmene povolenia ukončiť; po návrate sa má aktualizácia ponúknuť znova. */
    fun onAskingPermission() = prefs.edit(commit = true) { remove(LAST_CHECK) }

    /** Stiahne a odovzdá systému. [save] uloží poznámky a vráti, či sú všetky uložené. */
    fun install(r: AppRelease, save: suspend () -> Boolean) {
        job?.cancel()
        state = UpdateState.Downloading(0f)
        job = scope.launch {
            try {
                val id = withContext(Dispatchers.IO) { downloadToSession(r) }
                if (save()) commit(id) else {
                    abandon(id)
                    state = UpdateState.Failed("Poznámku sa nepodarilo uložiť, aktualizácia sa preto nespustila.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // IOException zo siete aj zápisu, SecurityException a IllegalStateException od systému
                Log.w(TAG, "Aktualizácia zlyhala", e)
                state = UpdateState.Failed("Aktualizácia sa nepodarila: ${e.message}")
            }
        }
    }

    /** Vráti číslo inštalačnej relácie so stiahnutým APK. Pri chybe ani zrušení reláciu nenechá. */
    private suspend fun downloadToSession(r: AppRelease): Int {
        val installer = ctx.packageManager.packageInstaller
        installer.mySessions.forEach { abandon(it.sessionId) } // zvyšky po nedokončených pokusoch
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(r.size)
        val id = installer.createSession(params)
        try {
            val current = kotlin.coroutines.coroutineContext
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, r.size).use { out ->
                    var shown = 0
                    client.download(r, out) { p ->
                        current.ensureActive()
                        val percent = (p * 100).toInt()
                        if (percent > shown) {
                            shown = percent
                            scope.launch { if (state is UpdateState.Downloading && current[Job]?.isActive == true) state = UpdateState.Downloading(p) }
                        }
                    }
                    session.fsync(out)
                }
            }
            return id
        } catch (e: Throwable) {
            abandon(id)
            throw e
        }
    }

    private fun abandon(id: Int) = try {
        ctx.packageManager.packageInstaller.abandonSession(id)
    } catch (e: SecurityException) {
        Log.i(TAG, "Relácia $id už neexistuje")
    }

    private fun commit(id: Int) {
        val intent = Intent(ctx, UpdateReceiver::class.java)
        // MUTABLE: systém do zámeru dopĺňa výsledok inštalácie.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val result = PendingIntent.getBroadcast(ctx, 0, intent, flags)
        ctx.packageManager.packageInstaller.openSession(id).use { it.commit(result.intentSender) }
    }

    /** UI práve otvorilo systémové potvrdenie. */
    fun onConfirmShown() { state = UpdateState.Idle }

    internal fun onResult(intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                state = if (confirm != null) UpdateState.Confirm(confirm) else UpdateState.Failed("Systém neotvoril inštaláciu.")
            }
            PackageInstaller.STATUS_SUCCESS -> state = UpdateState.Idle
            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Log.w(TAG, "Inštalácia neprebehla ($status): $detail")
                state = installError(status, detail)?.let { UpdateState.Failed(it) } ?: UpdateState.Idle
            }
        }
    }

    companion object {
        private const val TAG = "Aktualizacia"
        private const val LAST_CHECK = "kontrola"
        private const val SNOOZED = "odlozena_verzia"
        private const val SNOOZED_AT = "odlozena_kedy"

        /** DEBUG verzia má iné ID aj podpis, vydania z GitHubu pre ňu nie sú. */
        val available get() = !BuildConfig.DEBUG

        @android.annotation.SuppressLint("StaticFieldLeak") // iba applicationContext
        private var instance: UpdateManager? = null

        fun get(context: Context): UpdateManager = instance ?: UpdateManager(context.applicationContext).also { instance = it }
    }
}

/** Vysvetlenie neúspešnej inštalácie; null, ak ju používateľ sám zrušil. */
internal fun installError(status: Int, detail: String?): String? = when (status) {
    // Zamietnutie kontrolou (Play Protect) má rovnaký stav ako zrušenie používateľom, líši sa iba textom.
    PackageInstaller.STATUS_FAILURE_ABORTED -> if ("VERIFICATION" !in detail.orEmpty()) null else
        "Inštaláciu zastavila kontrola aplikácií Google Play Protect. Skús to znova cez ⋮ › Skontrolovať aktualizáciu " +
            "a v jej okne rozbaľ podrobnosti a zvoľ „Aj tak nainštalovať“. Aplikáciu neodinštaluj, prišiel by si o poznámky."
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "Nová verzia má iný podpis, nedá sa nainštalovať. Aplikáciu neodinštaluj, prišiel by si o poznámky."
    PackageInstaller.STATUS_FAILURE_STORAGE -> "Na aktualizáciu nie je dosť miesta."
    PackageInstaller.STATUS_FAILURE_BLOCKED -> "Inštaláciu zablokovalo zariadenie."
    else -> "Inštalácia zlyhala: $detail"
}

/** Výsledok inštalácie od systému. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = UpdateManager.get(context).onResult(intent)
}

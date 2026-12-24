package sk.peropoznamky

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sk.peropoznamky.model.Backup
import sk.peropoznamky.model.Note
import sk.peropoznamky.model.NoteEditor
import sk.peropoznamky.model.NoteMeta
import sk.peropoznamky.model.NoteRepository
import sk.peropoznamky.model.PageFormat
import sk.peropoznamky.model.Paper
import sk.peropoznamky.model.Problem
import sk.peropoznamky.model.ProblemException
import sk.peropoznamky.model.Project
import sk.peropoznamky.model.TrashedNote
import sk.peropoznamky.sync.SyncHost
import sk.peropoznamky.sync.SyncManager
import sk.peropoznamky.update.UpdateManager
import java.io.File
import java.io.IOException

/** Export alebo import všetkých poznámok. */
sealed interface BackupState {
    val title: String

    class Running(override val title: String, val progress: String) : BackupState
    class Finished(override val title: String, val message: String) : BackupState
}

class NotesViewModel(app: Application) : AndroidViewModel(app), SyncHost {
    // Kôš je mimo zálohy Androidu: tá má hranicu 25 MB a zmazané PDF by z nej vytlačili poznámky.
    private val repo = NoteRepository(File(app.filesDir, "notes"), File(app.noBackupFilesDir, "trash"))
    private val saveLock = NoteRepository.lock
    private var saveJob: Job? = null
    private var dirty = false
    private val prefs = app.getSharedPreferences("nastavenia", android.content.Context.MODE_PRIVATE)

    /** Prevod mm na svetové px podľa displeja (rovnaký ako pri exporte do PDF). */
    val devicePxPerMm = app.resources.displayMetrics.densityDpi / 25.4f

    /** Veľkosť strany pre nové poznámky = naposledy zvolená (na začiatku A4). */
    private var defaultFormat: PageFormat
        get() = PageFormat(prefs.getFloat("strana_sirka", PageFormat.A4.widthMm), prefs.getFloat("strana_vyska", PageFormat.A4.heightMm))
        set(f) { prefs.edit().putFloat("strana_sirka", f.widthMm).putFloat("strana_vyska", f.heightMm).apply() }

    /** Poznámky zo všetkých projektov. */
    var allNotes by mutableStateOf<List<NoteMeta>>(emptyList())
        private set
    /** Názvy projektov podľa abecedy. */
    var projects by mutableStateOf<List<String>>(emptyList())
        private set
    /** Otvorený projekt; [Project.NONE] = poznámky bez projektu. */
    var project by mutableStateOf(prefs.getString("projekt", null) ?: Project.NONE)
        private set
    /** Poznámky otvoreného projektu. */
    val notes: List<NoteMeta> get() = allNotes.filter { it.project == project }
    var editor by mutableStateOf<NoteEditor?>(null)
        private set
    /** Zvyšuje sa pri každej zmene poznámky; UI podľa neho prekresľuje. */
    var revision by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
    /** PDF, z ktorého si používateľ práve vyberá strany. */
    var pdfImport by mutableStateOf<PdfImport?>(null)
        private set

    /** Poznámka, ktorú sa nepodarilo otvoriť; UI ponúkne obnovu. */
    var unreadable by mutableStateOf<Unreadable?>(null)
    var restoring by mutableStateOf(false)
        private set

    class Unreadable(val key: String, val reason: String)

    /** Obsah otvoreného koša; null = kôš je zatvorený. */
    var trash by mutableStateOf<List<TrashedNote>?>(null)
        private set

    /** Prebiehajúca alebo dokončená záloha; null = okno je zatvorené. */
    var backup by mutableStateOf<BackupState?>(null)
        private set

    /** Synchronizácia s Dropboxom; null, ak v tejto verzii nie je zapnutá. */
    val sync: SyncManager? = if (SyncManager.available) SyncManager.get(app) else null
    /** Aktualizácie z GitHubu; null v DEBUG verzii. */
    val update: UpdateManager? = if (UpdateManager.available) UpdateManager.get(app) else null
    /** Či sa na plátne práve kreslí (nastavuje UI). */
    var isDrawing: () -> Boolean = { false }

    init {
        sync?.host = this
        viewModelScope.launch {
            refreshList()
            openFirst()
            try {
                saveLock.withLock { withContext(Dispatchers.IO) { repo.trash.purge(System.currentTimeMillis()) } }
            } catch (e: IOException) {
                Log.w("Kos", "Staré poznámky v koši sa nepodarilo zmazať", e)
            }
        }
    }

    private fun text(@StringRes id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)

    private fun explain(e: Throwable) = e.userText(getApplication())

    private suspend fun refreshList() {
        val (list, names) = withContext(Dispatchers.IO) { repo.list() to repo.projects() }
        allNotes = list
        projects = names.sortedWith(java.text.Collator.getInstance())
        if (project !in names) switchTo(Project.NONE) // zmazaný na inom zariadení
    }

    private fun switchTo(name: String) {
        project = name
        prefs.edit().putString("projekt", name).apply()
    }

    /** Otvorí projekt a v ňom naposledy upravenú poznámku; prázdny projekt ostane bez otvorenej poznámky. */
    fun openProject(name: String) {
        if (name == project) return
        viewModelScope.launch {
            if (!closeCurrent()) return@launch
            switchTo(name)
            openFirst()
        }
    }

    /** Vytvorí projekt a otvorí ho. [name] musí byť upravený cez [Project.cleanName]. */
    fun createProject(name: String) {
        viewModelScope.launch {
            if (!closeCurrent()) return@launch
            try {
                withContext(Dispatchers.IO) { repo.createProject(name) }
                switchTo(name)
            } catch (e: IOException) {
                error = explain(e).replaceFirstChar(Char::uppercase)
            }
            openFirst()
            sync?.request()
        }
    }

    /** Zmaže otvorený projekt, jeho poznámky presunie do koša. */
    fun deleteProject() {
        val name = project
        if (name == Project.NONE) return
        viewModelScope.launch {
            saveNow() // do koša ide aj posledný ťah
            saveJob?.cancel()
            saveLock.withLock {
                dirty = false
                show(null)
                try {
                    withContext(Dispatchers.IO) { repo.deleteProject(name) }
                } catch (e: IOException) {
                    error = explain(e).replaceFirstChar(Char::uppercase)
                }
            }
            switchTo(Project.NONE)
            openFirst()
            sync?.request()
        }
    }

    /** Presunie otvorenú poznámku do projektu [to] a prejde doň s ňou. */
    fun moveCurrent(to: String) {
        val ed = editor ?: return
        if (ed.note.project == to) return
        viewModelScope.launch {
            saveNow()
            saveLock.withLock {
                if (dirty || editor !== ed) return@launch
                try {
                    withContext(Dispatchers.IO) { repo.move(ed.note.key, to) }
                } catch (e: IOException) {
                    error = text(R.string.move_failed, explain(e))
                    return@launch
                }
                ed.note.project = to
                switchTo(to)
            }
            refreshList()
            sync?.request()
        }
    }

    /** Uloží a zatvorí otvorenú poznámku. False = neuložila sa, ostáva otvorená. */
    private suspend fun closeCurrent(): Boolean {
        saveNow()
        if (dirty) return false
        show(null)
        return true
    }

    /** [key] = [NoteMeta.key]. */
    fun open(key: String) {
        if (editor?.note?.key == key) return
        viewModelScope.launch {
            saveNow()
            // Pod zámkom, aby synchronizácia nevymenila súbor medzi načítaním a zobrazením.
            saveLock.withLock {
                val note = try {
                    withContext(Dispatchers.IO) { repo.load(key) }
                } catch (e: Exception) {
                    unreadable = Unreadable(key, explain(e))
                    null
                } ?: return@launch
                show(NoteEditor(note, onChange = ::onEdited))
                revision++
            }
        }
    }

    /** Nahradí nečitateľnú poznámku verziou z Dropboxu a otvorí ju. */
    fun restoreUnreadable() {
        val key = unreadable?.key ?: return
        val s = sync ?: return
        if (restoring) return
        restoring = true
        viewModelScope.launch {
            try {
                val problem = s.restore(key)
                if (problem != null) {
                    error = problem
                    return@launch
                }
                unreadable = null
                refreshList()
                open(key)
            } finally {
                restoring = false
            }
        }
    }

    fun newNote() {
        viewModelScope.launch {
            saveNow()
            val now = System.currentTimeMillis()
            val title = text(R.string.note_title, formatDateTime(now))
            val paper = editor?.note?.paper ?: Paper.LINES
            val note = repo.create(title, now, paper, defaultFormat, devicePxPerMm).also { it.project = project }
            show(NoteEditor(note, onChange = ::onEdited))
            dirty = true
            saveNow()
            revision++
        }
    }

    /** Vymení otvorenú poznámku a uvoľní PDF predchádzajúcej. */
    private fun show(ed: NoteEditor?) {
        val old = editor?.note?.pdf
        editor = ed
        if (old !== ed?.note?.pdf) PdfSource.close(old)
    }

    /** Otvorí PDF; pri jednej strane ho hneď importuje, inak ponúkne výber strán. */
    fun openPdf(uri: Uri) {
        viewModelScope.launch {
            val import = try {
                withContext(Dispatchers.IO) { PdfImport.open(getApplication(), uri) }
            } catch (e: Exception) {
                error = text(R.string.pdf_failed, explain(e))
                return@launch
            }
            cancelImport()
            pdfImport = import
            if (import.doc.pageCount == 1) importPages(setOf(0))
        }
    }

    fun cancelImport() {
        val import = pdfImport ?: return
        pdfImport = null
        // Zatvorenie čaká na práve kreslenú miniatúru, preto nie na hlavnom vlákne.
        viewModelScope.launch(Dispatchers.IO + NonCancellable) { import.close() }
    }

    /** Vytvorí novú poznámku z vybratých strán (číslovaných od 0). */
    fun importPages(pages: Set<Int>) {
        val import = pdfImport ?: return
        if (pages.isEmpty()) return
        pdfImport = null
        viewModelScope.launch {
            saveNow()
            val sorted = pages.sorted()
            val size = try {
                withContext(Dispatchers.IO) { import.use { it.doc.size(sorted.first()) } }
            } catch (e: Exception) {
                error = text(R.string.pdf_failed, explain(e))
                return@launch
            }
            val format = PageFormat.ofPoints(size.first.toFloat(), size.second.toFloat())
            val note = repo.createFromPdf(import.title, System.currentTimeMillis(), import.pdf, sorted, format, devicePxPerMm)
                .also { it.project = project }
            show(NoteEditor(note, onChange = ::onEdited))
            dirty = true
            revision++
            saveNow()
        }
    }

    fun deleteCurrent() {
        val note = editor?.note ?: return
        viewModelScope.launch {
            saveNow() // do koša ide aj posledný ťah
            saveJob?.cancel()
            saveLock.withLock {
                try {
                    withContext(Dispatchers.IO) { if (note.untouched) repo.delete(note.key) else repo.moveToTrash(note.key) }
                } catch (e: IOException) {
                    error = text(R.string.delete_failed, explain(e))
                    return@launch
                }
                dirty = false
                show(null)
            }
            openFirst()
            sync?.request()
        }
    }

    fun closeBackup() { backup = null }

    /** Uloží všetky poznámky do súboru [uri] a skontroluje ho. */
    fun exportAll(uri: Uri) = runBackup(text(R.string.backup_export_title)) { title ->
        val resolver = getApplication<Application>().contentResolver
        // „wt“: pri prepísaní staršej, dlhšej zálohy nesmie na konci ostať jej zvyšok.
        val out = resolver.openOutputStream(uri, "wt") ?: throw ProblemException(Problem.FILE_CREATE)
        val count = Backup(repo).export(out) { i, n -> backup = BackupState.Running(title, text(R.string.backup_saving, i + 1, n)) }
        backup = BackupState.Running(title, text(R.string.backup_checking))
        val found = resolver.openInputStream(uri)?.let(Backup::verify)
        if (found != count) throw ProblemException(Problem.BACKUP_INCOMPLETE)
        text(R.string.backup_done, count)
    }

    /** Pridá poznámky zo zálohy [uri]; existujúce neprepíše. */
    fun importAll(uri: Uri) = runBackup(text(R.string.backup_import_title)) { title ->
        val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw ProblemException(Problem.FILE_OPEN)
        val r = Backup(repo).import(input) { backup = BackupState.Running(title, text(R.string.backup_processed, it)) }
        listOfNotNull(
            r.problem?.let { text(R.string.backup_interrupted, explain(it)) },
            text(R.string.backup_added, r.added),
            text(R.string.backup_same, r.same),
            if (r.copies > 0) text(R.string.backup_copies, r.copies) else null,
            if (r.unreadable > 0) text(R.string.backup_unreadable, r.unreadable) else null,
        ).joinToString("\n")
    }

    private fun runBackup(title: String, work: (String) -> String) {
        if (backup is BackupState.Running) return
        backup = BackupState.Running(title, text(R.string.backup_preparing))
        viewModelScope.launch {
            saveNow()
            val message = try {
                if (dirty) throw ProblemException(Problem.OPEN_NOTE_UNSAVED)
                saveLock.withLock { withContext(Dispatchers.IO) { work(title) } }
            } catch (e: Exception) { // IOException, alebo SecurityException a iné chyby aplikácie so súbormi
                Log.w("Zaloha", title, e)
                text(R.string.backup_failed, explain(e))
            }
            refreshList()
            sync?.request()
            backup = BackupState.Finished(title, message)
        }
    }

    fun openTrash() {
        viewModelScope.launch { loadTrash() }
    }

    fun closeTrash() { trash = null }

    private suspend fun loadTrash() {
        trash = saveLock.withLock { withContext(Dispatchers.IO) { repo.trash.list() } }
    }

    /** Vráti poznámku z koša a otvorí ju. */
    fun restoreFromTrash(n: TrashedNote) {
        viewModelScope.launch {
            if (!closeCurrent()) return@launch
            try {
                val key = saveLock.withLock { withContext(Dispatchers.IO) { repo.restore(n) } }
                trash = null
                switchTo(Project.ofKey(key))
                refreshList()
                open(key)
                sync?.request()
            } catch (e: IOException) {
                error = text(R.string.restore_failed, explain(e))
                openFirst()
            }
        }
    }

    fun deleteFromTrash(notes: List<TrashedNote>) {
        viewModelScope.launch {
            try {
                saveLock.withLock { withContext(Dispatchers.IO) { notes.forEach(repo.trash::delete) } }
            } catch (e: IOException) {
                error = text(R.string.delete_failed, explain(e))
            }
            loadTrash()
        }
    }

    private suspend fun openFirst() {
        refreshList()
        val next = notes.firstOrNull { !it.unreadable }
        when {
            next != null -> open(next.key)
            // Aspoň jedna poznámka musí existovať: prázdny Dropbox synchronizácia berie ako stratený.
            allNotes.isEmpty() || project == Project.NONE -> newNote()
        }
    }

    /** Zmena zo synchronizácie. Otvorenú poznámku s neuloženou zmenou alebo rozpísaným ťahom odmietne. */
    override suspend fun apply(id: String, note: Note?, commit: () -> Boolean): Boolean = withContext(Dispatchers.Main) {
        var closed = false
        val ok = saveLock.withLock {
            val ed = editor?.takeIf { it.note.key == id }
            if (ed != null && (dirty || ed.isErasing || isDrawing())) return@withLock false
            if (!commit()) return@withLock false
            if (ed != null) {
                show(note?.let { NoteEditor(it, onChange = ::onEdited) })
                closed = note == null
                revision++
            }
            true
        }
        if (closed) openFirst()
        ok
    }

    override suspend fun onSynced() = withContext(Dispatchers.Main) {
        refreshList()
        if (editor == null) openFirst()
    }

    fun onForeground() {
        sync?.onForeground()
        update?.checkOnStart()
    }

    override fun onCleared() {
        if (sync?.host === this) sync.host = null
        PdfSource.close(editor?.note?.pdf)
        pdfImport?.close()
    }

    /** Zmení veľkosť strany aktuálnej poznámky a zapamätá si ju pre nové poznámky. */
    fun setPageFormat(f: PageFormat) {
        editor?.setPageFormat(f, devicePxPerMm)
        defaultFormat = f
    }

    private fun onEdited() {
        revision++
        dirty = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(800)
            saveNow()
        }
    }

    /** Odoslať čo najskôr: pri šetrení batérie systém po odchode hneď zablokuje sieť. */
    fun onLeaving() {
        viewModelScope.launch(NonCancellable) {
            saveNow()
            sync?.sendUnsent()
        }
    }

    /** Pri odchode z aplikácie uloží hneď a potom zosynchronizuje. */
    fun onBackground() {
        viewModelScope.launch(NonCancellable) {
            saveNow()
            sync?.onBackground()
        }
    }

    /** Pred aktualizáciou (aplikácia sa pri nej ukončí): uloží a vráti, či je všetko uložené. */
    suspend fun saveBeforeUpdate(): Boolean {
        saveNow()
        return !dirty
    }

    /** Uloží hneď (ak sú neuložené zmeny). */
    suspend fun saveNow() {
        saveLock.withLock {
            val ed = editor ?: return
            if (!dirty) return
            dirty = false
            val snap = ed.note.snapshot()
            try {
                withContext(Dispatchers.IO + NonCancellable) { repo.save(snap) }
            } catch (e: Exception) {
                dirty = true
                error = text(R.string.save_failed, explain(e))
            }
        }
        refreshList()
        if (!dirty) sync?.request()
    }
}

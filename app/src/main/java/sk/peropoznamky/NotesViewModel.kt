package sk.peropoznamky

import android.app.Application
import android.net.Uri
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
import sk.peropoznamky.model.Note
import sk.peropoznamky.model.NoteEditor
import sk.peropoznamky.model.NoteMeta
import sk.peropoznamky.model.NoteRepository
import sk.peropoznamky.model.PageFormat
import sk.peropoznamky.model.Paper
import sk.peropoznamky.sync.SyncHost
import sk.peropoznamky.sync.SyncManager
import sk.peropoznamky.update.UpdateManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotesViewModel(app: Application) : AndroidViewModel(app), SyncHost {
    private val repo = NoteRepository(File(app.filesDir, "notes"))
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

    var notes by mutableStateOf<List<NoteMeta>>(emptyList())
        private set
    var editor by mutableStateOf<NoteEditor?>(null)
        private set
    /** Zvyšuje sa pri každej zmene poznámky; UI podľa neho prekresľuje. */
    var revision by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
    /** PDF, z ktorého si používateľ práve vyberá strany. */
    var pdfImport by mutableStateOf<PdfImport?>(null)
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
            val first = notes.firstOrNull()
            if (first != null) open(first.id) else newNote()
        }
    }

    private suspend fun refreshList() {
        notes = withContext(Dispatchers.IO) { repo.list() }
    }

    fun open(id: String) {
        if (editor?.note?.id == id) return
        viewModelScope.launch {
            saveNow()
            // Pod zámkom, aby synchronizácia nevymenila súbor medzi načítaním a zobrazením.
            saveLock.withLock {
                val note = try {
                    withContext(Dispatchers.IO) { repo.load(id) }
                } catch (e: Exception) {
                    error = "Poznámku sa nepodarilo otvoriť: ${e.message}"
                    null
                } ?: return@launch
                show(NoteEditor(note, onChange = ::onEdited))
                revision++
            }
        }
    }

    fun newNote() {
        viewModelScope.launch {
            saveNow()
            val now = System.currentTimeMillis()
            val title = "Poznámka " + SimpleDateFormat("d. M. yyyy HH:mm", Locale("sk")).format(Date(now))
            val paper = editor?.note?.paper ?: Paper.LINES
            val note = repo.create(title, now, paper, defaultFormat, devicePxPerMm)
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
                error = "PDF sa nepodarilo importovať: ${e.message}"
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
                error = "PDF sa nepodarilo importovať: ${e.message}"
                return@launch
            }
            val format = PageFormat.ofPoints(size.first.toFloat(), size.second.toFloat())
            val note = repo.createFromPdf(import.title, System.currentTimeMillis(), import.pdf, sorted, format, devicePxPerMm)
            show(NoteEditor(note, onChange = ::onEdited))
            dirty = true
            revision++
            saveNow()
        }
    }

    fun deleteCurrent() {
        val id = editor?.note?.id ?: return
        viewModelScope.launch {
            saveJob?.cancel()
            saveLock.withLock {
                dirty = false
                withContext(Dispatchers.IO) { repo.delete(id) }
                show(null)
            }
            openFirst()
            sync?.request()
        }
    }

    private suspend fun openFirst() {
        refreshList()
        val next = notes.firstOrNull()
        if (next != null) open(next.id) else newNote()
    }

    /** Zmena zo synchronizácie. Otvorenú poznámku s neuloženou zmenou alebo rozpísaným ťahom odmietne. */
    override suspend fun apply(id: String, note: Note?, commit: () -> Boolean): Boolean = withContext(Dispatchers.Main) {
        var closed = false
        val ok = saveLock.withLock {
            val ed = editor?.takeIf { it.note.id == id }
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

    override suspend fun onSynced() = withContext(Dispatchers.Main) { refreshList() }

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
                error = "Uloženie zlyhalo: ${e.message}"
            }
        }
        refreshList()
        if (!dirty) sync?.request()
    }
}

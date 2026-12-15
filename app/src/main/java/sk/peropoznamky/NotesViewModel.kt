package sk.peropoznamky

import android.app.Application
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sk.peropoznamky.model.NoteEditor
import sk.peropoznamky.model.NoteMeta
import sk.peropoznamky.model.NoteRepository
import sk.peropoznamky.model.PageFormat
import sk.peropoznamky.model.Paper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = NoteRepository(File(app.filesDir, "notes"))
    private val saveLock = Mutex()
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

    init {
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
            val note = try {
                withContext(Dispatchers.IO) { repo.load(id) }
            } catch (e: Exception) {
                error = "Poznámku sa nepodarilo otvoriť: ${e.message}"
                null
            } ?: return@launch
            editor = NoteEditor(note, onChange = ::onEdited)
            revision++
        }
    }

    fun newNote() {
        viewModelScope.launch {
            saveNow()
            val now = System.currentTimeMillis()
            val title = "Poznámka " + SimpleDateFormat("d. M. yyyy HH:mm", Locale("sk")).format(Date(now))
            val paper = editor?.note?.paper ?: Paper.LINES
            val note = repo.create(title, now, paper, defaultFormat, devicePxPerMm)
            editor = NoteEditor(note, onChange = ::onEdited)
            dirty = true
            saveNow()
            revision++
        }
    }

    fun deleteCurrent() {
        val id = editor?.note?.id ?: return
        viewModelScope.launch {
            saveJob?.cancel()
            dirty = false
            withContext(Dispatchers.IO) { repo.delete(id) }
            editor = null
            refreshList()
            val next = notes.firstOrNull()
            if (next != null) open(next.id) else newNote()
        }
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

    /** Uloží hneď (napr. pri odchode z aplikácie). */
    fun saveSoon() {
        viewModelScope.launch(NonCancellable) { saveNow() }
    }

    private suspend fun saveNow() {
        val ed = editor ?: return
        if (!dirty) return
        dirty = false
        val snap = ed.note.snapshot()
        saveLock.withLock {
            try {
                withContext(Dispatchers.IO + NonCancellable) { repo.save(snap) }
            } catch (e: Exception) {
                dirty = true
                error = "Uloženie zlyhalo: ${e.message}"
            }
        }
        refreshList()
    }
}

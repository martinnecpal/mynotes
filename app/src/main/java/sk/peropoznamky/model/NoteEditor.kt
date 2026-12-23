package sk.peropoznamky.model

/**
 * Úpravy poznámky so späť/znova. Všetky zmeny idú cez túto triedu.
 * Jedno potiahnutie gumou (beginErase..endErase) je jeden krok späť.
 */
class NoteEditor(
    val note: Note,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onChange: () -> Unit = {},
) {
    private sealed interface Action {
        class Add(val stroke: StrokeData) : Action
        /** Odstránené ťahy v poradí odstraňovania, s indexom v čase odstránenia. */
        class Remove(val items: List<Pair<Int, StrokeData>>) : Action
        /**
         * Zmena počtu strán: odstránené ťahy (index, ťah) a posunuté ťahy (pôvodný, nový).
         */
        class Pages(
            val countBefore: Int,
            val countAfter: Int,
            val removed: List<Pair<Int, StrokeData>>,
            val moved: List<Pair<StrokeData, StrokeData>>,
            val pdfBefore: List<Int>,
            val pdfAfter: List<Int>,
        ) : Action
    }

    private val undoStack = ArrayDeque<Action>()
    private val redoStack = ArrayDeque<Action>()
    private var pendingErase: MutableList<Pair<Int, StrokeData>>? = null

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val isErasing get() = pendingErase != null

    fun addStroke(stroke: StrokeData) {
        note.strokes.add(stroke)
        push(Action.Add(stroke))
    }

    fun beginErase() {
        endErase()
        pendingErase = mutableListOf()
    }

    /** Vráti true, ak sa niečo zmazalo. */
    fun eraseAt(x: Float, y: Float, radius: Float): Boolean {
        val log = pendingErase ?: return false
        var removed = false
        var i = note.strokes.size - 1
        while (i >= 0) {
            val s = note.strokes[i]
            if (s.hits(x, y, radius)) {
                note.strokes.removeAt(i)
                log.add(i to s)
                removed = true
            }
            i--
        }
        if (removed) changed()
        return removed
    }

    fun endErase() {
        val log = pendingErase ?: return
        pendingErase = null
        if (log.isNotEmpty()) push(Action.Remove(log.toList()))
    }

    fun undo() {
        endErase()
        val a = undoStack.removeLastOrNull() ?: return
        when (a) {
            is Action.Add -> note.strokes.remove(a.stroke)
            is Action.Remove -> restore(a.items)
            is Action.Pages -> {
                replace(a.moved.map { it.second to it.first })
                restore(a.removed)
                note.pageCount = a.countBefore
                note.pdfPages = a.pdfBefore
            }
        }
        redoStack.addLast(a)
        changed()
    }

    fun redo() {
        endErase()
        val a = redoStack.removeLastOrNull() ?: return
        when (a) {
            is Action.Add -> note.strokes.add(a.stroke)
            is Action.Remove -> for ((_, s) in a.items) note.strokes.remove(s)
            is Action.Pages -> {
                for ((_, s) in a.removed) note.strokes.remove(s)
                replace(a.moved)
                note.pageCount = a.countAfter
                note.pdfPages = a.pdfAfter
            }
        }
        undoStack.addLast(a)
        changed()
    }

    fun setPaper(p: Paper) {
        if (note.paper == p) return
        note.paper = p
        changed()
    }

    /**
     * Zmení veľkosť strany. [devicePxPerMm] sa použije, ak poznámka ešte nemá vlastný prevod.
     * Počet strán sa zväčší tak, aby sa zmestil existujúci obsah.
     * Poznámka s PDF veľkosť nemení – poznámky by sa posunuli mimo textu, ku ktorému patria.
     */
    fun setPageFormat(f: PageFormat, devicePxPerMm: Float) {
        if (note.pageFormat == f || note.pdf != null) return
        endErase()
        note.pageFormat = f
        if (note.pxPerMm <= 0f) note.pxPerMm = devicePxPerMm
        note.pageCount = maxOf(1, note.pageCount, note.pagesNeeded())
        changed()
    }

    /** Vloží prázdnu stranu na pozíciu [at] (0..pageCount); ťahy na ďalších stranách sa posunú nižšie. */
    fun insertPage(at: Int) {
        if (!note.paged) return
        endErase()
        val i = at.coerceIn(0, note.pageCount)
        val step = note.pageStep
        val moved = ArrayList<Pair<StrokeData, StrokeData>>()
        for (s in note.strokes) if (note.pageOf(s) >= i) moved.add(s to s.translated(0f, step))
        replace(moved)
        note.pageCount++
        val pdfBefore = note.pdfPages
        if (note.pdf != null) note.pdfPages = pdfBefore.toMutableList().apply { add(i, Note.NO_PDF_PAGE) }
        push(Action.Pages(note.pageCount - 1, note.pageCount, emptyList(), moved, pdfBefore, note.pdfPages))
    }

    /** Zmaže stranu [index] aj s ťahmi na nej; ďalšie strany sa posunú vyššie. Poslednú stranu nezmaže. */
    fun deletePage(index: Int) {
        if (!note.paged || note.pageCount <= 1 || index !in 0 until note.pageCount) return
        endErase()
        val removed = ArrayList<Pair<Int, StrokeData>>()
        var i = note.strokes.size - 1
        while (i >= 0) {
            val s = note.strokes[i]
            if (note.pageOf(s) == index) {
                note.strokes.removeAt(i)
                removed.add(i to s)
            }
            i--
        }
        val step = note.pageStep
        val moved = ArrayList<Pair<StrokeData, StrokeData>>()
        for (s in note.strokes) if (note.pageOf(s) > index) moved.add(s to s.translated(0f, -step))
        replace(moved)
        note.pageCount--
        val pdfBefore = note.pdfPages
        if (note.pdf != null) note.pdfPages = pdfBefore.filterIndexed { k, _ -> k != index }
        push(Action.Pages(note.pageCount + 1, note.pageCount, removed, moved, pdfBefore, note.pdfPages))
    }

    /** Či je na strane nejaký ťah alebo strana PDF. */
    fun pageHasContent(index: Int) = note.pdfPageOf(index) != Note.NO_PDF_PAGE || note.strokes.any { note.pageOf(it) == index }

    private fun restore(items: List<Pair<Int, StrokeData>>) {
        for ((idx, s) in items.asReversed()) note.strokes.add(idx.coerceAtMost(note.strokes.size), s)
    }

    /** Nahradí ťahy (podľa identity) na rovnakom mieste v zozname. */
    private fun replace(pairs: List<Pair<StrokeData, StrokeData>>) {
        if (pairs.isEmpty()) return
        val map = java.util.IdentityHashMap<StrokeData, StrokeData>(pairs.size * 2)
        for ((a, b) in pairs) map[a] = b
        for (k in note.strokes.indices) map[note.strokes[k]]?.let { note.strokes[k] = it }
    }

    fun rename(title: String) {
        val t = title.trim()
        if (t.isEmpty() || t == note.title) return
        note.title = t
        changed()
    }

    private fun push(a: Action) {
        undoStack.addLast(a)
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        changed()
    }

    private fun changed() {
        note.modified = clock()
        onChange()
    }

    companion object {
        const val MAX_UNDO = 300
    }
}

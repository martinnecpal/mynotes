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
            is Action.Remove -> for ((idx, s) in a.items.asReversed()) note.strokes.add(idx.coerceAtMost(note.strokes.size), s)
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
        }
        undoStack.addLast(a)
        changed()
    }

    fun setPaper(p: Paper) {
        if (note.paper == p) return
        note.paper = p
        changed()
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

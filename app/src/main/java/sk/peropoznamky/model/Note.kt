package sk.peropoznamky.model

data class NoteMeta(val id: String, val title: String, val created: Long, val modified: Long)

class Note(
    val id: String,
    var title: String,
    val created: Long,
    var modified: Long,
    var paper: Paper,
    val strokes: MutableList<StrokeData>,
) {
    val meta get() = NoteMeta(id, title, created, modified)

    /** Kópia zoznamu ťahov na bezpečné uloženie v inom vlákne. */
    fun snapshot() = Note(id, title, created, modified, paper, strokes.toMutableList())

    fun contentBounds(): Box? = strokes.map { it.bounds }.reduceOrNull { a, b -> a.union(b) }
}

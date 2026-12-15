package sk.peropoznamky.model

import java.io.File
import java.util.UUID

/** Poznámky ako súbory <id>.ppn v jednom priečinku. */
class NoteRepository(private val dir: File) {
    init { dir.mkdirs() }

    private fun file(id: String) = File(dir, "$id$EXT")

    fun list(): List<NoteMeta> =
        (dir.listFiles { f -> f.name.endsWith(EXT) } ?: emptyArray())
            .mapNotNull { f -> runCatching { f.inputStream().use(NoteSerializer::readMeta) }.getOrNull() }
            .sortedByDescending { it.modified }

    fun load(id: String): Note? {
        val f = file(id)
        if (!f.exists()) return null
        return f.inputStream().use(NoteSerializer::read)
    }

    /** Zapíše do dočasného súboru a premenuje, aby pri páde nevznikol polovičný súbor. */
    fun save(note: Note) {
        val tmp = File(dir, "${note.id}$EXT.tmp")
        tmp.outputStream().use { out ->
            NoteSerializer.write(note, out)
            out.fd.sync()
        }
        if (!tmp.renameTo(file(note.id))) {
            file(note.id).delete()
            if (!tmp.renameTo(file(note.id))) throw java.io.IOException("Uloženie zlyhalo")
        }
    }

    fun delete(id: String) {
        file(id).delete()
    }

    fun create(
        title: String,
        now: Long,
        paper: Paper = Paper.LINES,
        format: PageFormat = PageFormat.INFINITE,
        pxPerMm: Float = 0f,
    ): Note = Note(
        UUID.randomUUID().toString(), title, now, now, paper, mutableListOf(),
        format, if (format.isInfinite) 0f else pxPerMm, 1,
    )

    companion object {
        const val EXT = ".ppn"
    }
}

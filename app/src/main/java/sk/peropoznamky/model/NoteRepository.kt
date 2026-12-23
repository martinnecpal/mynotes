package sk.peropoznamky.model

import kotlinx.coroutines.sync.Mutex
import sk.peropoznamky.sync.ContentHash
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Poznámky ako súbory <id>.ppn v jednom priečinku. */
class NoteRepository(private val dir: File) {
    init { dir.mkdirs() }

    private class Hashed(val modified: Long, val length: Long, val hash: String)
    private val hashes = ConcurrentHashMap<String, Hashed>()

    fun file(id: String) = File(dir, "$id$EXT")

    fun list(): List<NoteMeta> =
        (dir.listFiles { f -> f.name.endsWith(EXT) } ?: emptyArray())
            .mapNotNull { f -> runCatching { f.inputStream().use(NoteSerializer::readMeta) }.getOrNull() }
            .sortedByDescending { it.modified }

    /** Id všetkých súborov vrátane nečitateľných. Chyba čítania priečinka nesmie vyzerať ako „žiadne poznámky“. */
    fun ids(): Set<String> =
        (dir.list() ?: throw IOException("Priečinok s poznámkami sa nedá prečítať")).mapNotNull(::idOf).toSet()

    fun readBytes(id: String): ByteArray? = file(id).takeIf { it.exists() }?.readBytes()

    /** Hash obsahu súboru (null = neexistuje); počíta sa znova, len keď sa súbor zmenil. */
    fun contentHash(id: String): String? {
        val f = file(id)
        if (!f.exists()) return null
        val modified = f.lastModified()
        val length = f.length()
        hashes[id]?.let { if (it.modified == modified && it.length == length) return it.hash }
        val hash = ContentHash.of(f.readBytes())
        hashes[id] = Hashed(modified, length, hash)
        return hash
    }

    /** Pripraví stiahnutý obsah vedľa poznámky; nahradí ju až premenovanie. */
    fun stage(id: String, bytes: ByteArray): File {
        val tmp = File(dir, "$id$EXT.sync")
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        return tmp
    }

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

    /** Nová poznámka, ktorej strany majú na pozadí strany [pages] (od 0) z [pdf]. */
    fun createFromPdf(title: String, now: Long, pdf: NotePdf, pages: List<Int>, format: PageFormat, pxPerMm: Float): Note {
        require(pages.isNotEmpty())
        return Note(
            UUID.randomUUID().toString(), title, now, now, Paper.BLANK, mutableListOf(),
            format, pxPerMm, pages.size, pdf, pages,
        )
    }

    companion object {
        const val EXT = ".ppn"
        private val NAME = Regex("([A-Za-z0-9-]+)\\.ppn")

        /** Zápisy z editora a zo synchronizácie sa nesmú prekrývať. */
        val lock = Mutex()

        /** Id poznámky z názvu súboru, alebo null, ak to nie je poznámka. */
        fun idOf(fileName: String): String? = NAME.matchEntire(fileName)?.groupValues?.get(1)
    }
}

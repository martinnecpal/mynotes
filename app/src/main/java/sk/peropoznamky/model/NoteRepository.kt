package sk.peropoznamky.model

import kotlinx.coroutines.sync.Mutex
import sk.peropoznamky.sync.ContentHash
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Poznámky ako súbory <id>.ppn; poznámky projektu sú v podpriečinku s jeho názvom. [Project.key] = cesta bez prípony. */
class NoteRepository(private val dir: File) {
    init { dir.mkdirs() }

    private class Hashed(val modified: Long, val length: Long, val hash: String)
    private val hashes = ConcurrentHashMap<String, Hashed>()

    fun file(key: String) = File(dir, "$key$EXT")

    /** Názvy projektov (aj prázdnych). */
    fun projects(): Set<String> = children().filter { Project.isValid(it.name) && it.isDirectory }.map { it.name }.toSet()

    /** Chyba čítania priečinka nesmie vyzerať ako „žiadne poznámky“. */
    private fun children(): Array<File> = dir.listFiles() ?: throw IOException("Priečinok s poznámkami sa nedá prečítať")

    private fun namesIn(project: String): List<String> {
        val d = File(dir, project)
        return d.list()?.toList() ?: if (d.exists()) throw IOException("Projekt sa nedá prečítať") else emptyList()
    }

    fun createProject(name: String) {
        require(Project.isValid(name))
        val d = File(dir, name)
        if (!d.isDirectory && !d.mkdirs()) throw IOException("Projekt sa nepodarilo vytvoriť")
    }

    /** Zmaže projekt aj so všetkými poznámkami. */
    fun deleteProject(name: String) {
        require(Project.isValid(name))
        if (!File(dir, name).deleteRecursively()) throw IOException("Projekt sa nepodarilo celý zmazať")
    }

    /** Zmaže projekt, len ak v ňom nie je žiadna poznámka. */
    fun deleteProjectIfEmpty(name: String): Boolean {
        if (namesIn(name).any { it.endsWith(EXT) }) return false
        deleteProject(name)
        return true
    }

    /** Presunie poznámku do projektu [to] (musí existovať). */
    fun move(key: String, to: String) {
        val target = file(Project.key(to, Project.idOfKey(key)))
        if (target.exists()) throw IOException("poznámka tam už je")
        if (!file(key).renameTo(target)) throw IOException("súbor sa nedá presunúť")
    }

    /** Všetky poznámky od najnovšej, aj nečitateľné, aby nevyzerali ako stratené. */
    fun list(): List<NoteMeta> = ids().mapNotNull(::meta).sortedByDescending { it.modified }

    private fun meta(key: String): NoteMeta? {
        val f = file(key)
        val id = Project.idOfKey(key)
        val m = try {
            f.inputStream().use(NoteSerializer::readMeta).takeIf { it.id == id }
        } catch (e: IOException) {
            if (!f.exists()) return null // medzitým zmazaná
            null
        }
        return m?.copy(project = Project.ofKey(key))
            ?: NoteMeta(id, UNREADABLE_TITLE, 0, f.lastModified(), Project.ofKey(key), unreadable = true)
    }

    /** Kľúče všetkých súborov vrátane nečitateľných. */
    fun ids(): Set<String> {
        val root = children().mapNotNull { idOf(it.name) }
        return (root + projects().flatMap { p -> namesIn(p).mapNotNull(::idOf).map { Project.key(p, it) } }).toSet()
    }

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
        val tmp = File(file(id).path + ".sync")
        tmp.parentFile?.mkdirs()
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        return tmp
    }

    fun load(id: String): Note? {
        val f = file(id)
        if (!f.exists()) return null
        val note = f.inputStream().use(NoteSerializer::read)
        if (note.id != Project.idOfKey(id)) throw IOException("Poškodený súbor")
        return note.also { it.project = Project.ofKey(id) }
    }

    /** Zapíše do dočasného súboru a premenuje, aby pri páde nevznikol polovičný súbor. */
    fun save(note: Note) {
        val target = file(note.key)
        val tmp = File(target.path + ".tmp")
        tmp.parentFile?.mkdirs()
        tmp.outputStream().use { out ->
            NoteSerializer.write(note, out)
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw java.io.IOException("Uloženie zlyhalo")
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
        const val UNREADABLE_TITLE = "Nečitateľná poznámka"
        private val NAME = Regex("([A-Za-z0-9-]+)\\.ppn")

        /** Zápisy z editora a zo synchronizácie sa nesmú prekrývať. */
        val lock = Mutex()

        /** Id poznámky z názvu súboru, alebo null, ak to nie je poznámka. */
        fun idOf(fileName: String): String? = NAME.matchEntire(fileName)?.groupValues?.get(1)
    }
}

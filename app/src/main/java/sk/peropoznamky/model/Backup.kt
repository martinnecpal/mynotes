package sk.peropoznamky.model

import sk.peropoznamky.sync.ContentHash
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Záloha všetkých poznámok: ZIP so súbormi [projekt/]<id>.ppn, rovnako ako v zariadení a v Dropboxe.
 * [export] a [import] volať pod [NoteRepository.lock].
 */
class Backup(private val repo: NoteRepository) {
    /**
     * [added] nové, [same] už v zariadení, [copies] iná verzia existujúcej poznámky pridaná ako kópia,
     * [unreadable] nečitateľné súbory v zálohe. [problem] = import sa predčasne skončil.
     */
    class Result(val added: Int, val same: Int, val copies: Int, val unreadable: Int, val problem: IOException?)

    /** Zapíše všetky poznámky (aj nečitateľné) a projekty (aj prázdne); vráti počet poznámok. */
    fun export(out: OutputStream, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        val keys = repo.ids().sorted()
        ZipOutputStream(out.buffered()).use { zip ->
            for (p in repo.projects().sorted()) {
                zip.putNextEntry(ZipEntry("$p/"))
                zip.closeEntry()
            }
            keys.forEachIndexed { i, key ->
                onProgress(i, keys.size)
                val f = repo.file(key)
                zip.putNextEntry(ZipEntry("$key${NoteRepository.EXT}").apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return keys.size
    }

    /** Pridá poznámky zo zálohy. Existujúcu poznámku nikdy neprepíše. IOException = nie je to záloha. */
    fun import(input: InputStream, onProgress: (Int) -> Unit = {}): Result {
        val known = repo.ids().groupByTo(HashMap(), Project::idOfKey)
        var added = 0; var same = 0; var copies = 0; var unreadable = 0
        var entries = 0
        var problem: IOException? = null
        try {
            read(input) { entry, bytes ->
                entries++
                val project = entry.project
                if (bytes == null) {
                    if (project != Project.NONE) repo.createProject(repo.existingProject(project))
                    return@read
                }
                onProgress(added + same + copies + unreadable)
                val note = parse(bytes)
                if (note == null) {
                    unreadable++
                    return@read
                }
                val target = repo.existingProject(project)
                val here = known[note.id].orEmpty()
                if (here.isEmpty()) {
                    known[note.id] = mutableListOf(store(target, note.id, bytes))
                    added++
                    return@read
                }
                val hash = ContentHash.of(bytes)
                // Id kópie závisí od obsahu, opakovaný import preto nepridá ďalšiu.
                val copyId = UUID.nameUUIDFromBytes("${note.id}/$hash".toByteArray()).toString()
                if (copyId in known || here.any { repo.contentHash(it) == hash }) {
                    same++
                    return@read
                }
                known[copyId] = mutableListOf(store(target, copyId, NoteSerializer.toBytes(note.copyAs(copyId, note.title + COPY_SUFFIX))))
                copies++
            }
        } catch (e: IOException) {
            if (entries == 0) throw e
            problem = if (e.message == null) ProblemException(Problem.INCOMPLETE, e) else e
        }
        if (entries == 0) throw ProblemException(Problem.NOT_A_BACKUP)
        return Result(added, same, copies, unreadable, problem)
    }

    /** Uloží poznámku a vráti jej kľúč. */
    private fun store(project: String, id: String, bytes: ByteArray): String {
        if (project != Project.NONE) repo.createProject(project)
        val key = Project.key(project, id)
        val staged = repo.stage(key, bytes)
        if (!staged.renameTo(repo.file(key))) {
            staged.delete()
            throw ProblemException(Problem.NOTE_SAVE)
        }
        return key
    }

    /** Null = nečitateľná poznámka alebo id, ktoré by nemohlo byť názvom súboru. */
    private fun parse(bytes: ByteArray): Note? = try {
        NoteSerializer.read(bytes.inputStream()).takeIf { NoteRepository.idOf(it.id + NoteRepository.EXT) == it.id }
    } catch (e: IOException) {
        null
    }

    private class Entry(val project: String)

    companion object {
        const val COPY_SUFFIX = " (from backup)"
        /** Ochrana pred súborom, ktorý by sa rozbalil do celej pamäte; poznámka s najväčším PDF je oveľa menšia. */
        private const val MAX_ENTRY = 128 * 1024 * 1024

        /** Skontroluje zapísanú zálohu: prečíta ju celú (aj kontrolné súčty) a vráti počet poznámok. */
        fun verify(input: InputStream): Int {
            var n = 0
            read(input) { _, bytes -> if (bytes != null) n++ }
            return n
        }

        /** Prejde súbory .ppn a priečinky (bytes = null); ostatné súbory vynechá. */
        private fun read(input: InputStream, onEntry: (Entry, ByteArray?) -> Unit) {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = try {
                        zip.nextEntry
                    } catch (e: IllegalArgumentException) {
                        throw ProblemException(Problem.BACKUP_NAMES, e)
                    } ?: return
                    val parts = e.name.split('/').filter { it.isNotEmpty() }
                    // Z cesty sa berie iba posledný priečinok a iba ak je platným názvom projektu.
                    fun project(i: Int) = parts.getOrNull(i)?.let(Project::cleanName) ?: Project.NONE
                    if (e.isDirectory) onEntry(Entry(project(parts.lastIndex)), null)
                    else {
                        val name = parts.lastOrNull().orEmpty()
                        if (name.startsWith(".") || !name.endsWith(NoteRepository.EXT, ignoreCase = true)) continue
                        onEntry(Entry(project(parts.lastIndex - 1)), readLimited(zip))
                    }
                }
            }
        }

        private fun readLimited(zip: ZipInputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > MAX_ENTRY) throw ProblemException(Problem.BACKUP_TOO_LARGE)
                out.write(buffer, 0, n)
            }
        }
    }
}

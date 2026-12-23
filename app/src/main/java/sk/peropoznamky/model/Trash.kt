package sk.peropoznamky.model

import java.io.File
import java.io.IOException

/** Poznámka v koši; [meta] má projekt, z ktorého bola zmazaná. */
class TrashedNote internal constructor(internal val file: File, val meta: NoteMeta, val deleted: Long)

/**
 * Kôš tohto zariadenia: súbory [projekt/]<čas zmazania>_<id>.ppn. Nesynchronizuje sa.
 * Volať pod [NoteRepository.lock].
 */
class Trash(private val dir: File) {
    /** Presunie [source] do koša; pri chybe ostane na mieste. */
    fun put(source: File, key: String, now: Long) {
        val d = File(dir, Project.ofKey(key))
        if (!d.isDirectory && !d.mkdirs()) throw IOException("kôš sa nedá vytvoriť")
        val target = File(d, "${now}_${Project.idOfKey(key)}${NoteRepository.EXT}")
        if (!source.renameTo(target)) throw IOException("poznámka sa nedá presunúť do koša")
    }

    /** Od naposledy zmazanej, aj nečitateľné. */
    fun list(): List<TrashedNote> {
        val projects = dir.listFiles { f -> f.isDirectory && Project.isValid(f.name) }.orEmpty().map { it.name }
        return (listOf(Project.NONE) + projects).flatMap { p ->
            File(dir, p).listFiles().orEmpty().mapNotNull { f ->
                val (time, id) = NAME.matchEntire(f.name)?.destructured ?: return@mapNotNull null
                NoteRepository.metaOf(f, Project.key(p, id))?.let { TrashedNote(f, it, time.toLong()) }
            }
        }.sortedByDescending { it.deleted }
    }

    /** Zmaže natrvalo. */
    fun delete(n: TrashedNote) {
        if (!n.file.delete() && n.file.exists()) throw IOException("poznámka sa nedá zmazať")
        n.file.parentFile?.takeIf { it != dir }?.delete() // iba prázdny priečinok projektu
    }

    /** Zmaže natrvalo poznámky, ktoré sú v koši dlhšie ako [KEEP_DAYS] dní. */
    fun purge(now: Long) = list().filter { now - it.deleted > KEEP_DAYS * DAY_MS }.forEach(::delete)

    companion object {
        const val KEEP_DAYS = 30
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private val NAME = Regex("(\\d{1,18})_([A-Za-z0-9-]+)\\.ppn")
    }
}

package sk.peropoznamky.sync

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import sk.peropoznamky.model.Note
import sk.peropoznamky.model.NoteRepository
import sk.peropoznamky.model.NoteSerializer
import sk.peropoznamky.model.Project
import java.io.IOException
import java.util.UUID

/** [id] = kľúč poznámky, pozri [Project]. */
class RemoteFile(val id: String, val hash: String, val rev: String)

/** Obsah úložiska: poznámky a projekty (aj prázdne). */
class RemoteListing(val notes: List<RemoteFile>, val projects: Set<String>)

/** Vzdialené úložisko poznámok. Metódy blokujú; chyba siete = IOException. */
interface RemoteStore {
    fun list(): RemoteListing
    fun download(file: RemoteFile): ByteArray
    /** [rev] = revízia, ktorú nahrádzame (null = nový súbor). Vráti null, ak ju medzitým niekto zmenil. */
    fun upload(id: String, bytes: ByteArray, rev: String?): RemoteFile?
    /** Zmaže súbor, len ak sa odvtedy nezmenil. */
    fun delete(file: RemoteFile): Boolean
    /** Vytvorí projekt; ak už existuje, nič sa nestane. */
    fun createProject(name: String)
    /** Zmaže projekt, len ak je prázdny; false = niečo v ňom ostalo. */
    fun deleteProject(name: String): Boolean
}

/**
 * Dohliada na zmeny súborov, ktoré robí synchronizácia. [apply] vykoná commit pod
 * [NoteRepository.lock], alebo vráti false, ak je poznámka práve rozpísaná.
 */
interface LocalGate {
    /** [note] = nový obsah, null = zmazanie. */
    suspend fun apply(id: String, note: Note?, commit: () -> Boolean): Boolean
}

/** Keď nie je otvorené okno aplikácie, stačí zámok. */
object DirectGate : LocalGate {
    override suspend fun apply(id: String, note: Note?, commit: () -> Boolean) =
        NoteRepository.lock.withLock { commit() }
}

/**
 * Obojsmerná synchronizácia. Porovnáva miestny obsah, vzdialený obsah a stav pri poslednej zhode:
 * - zmena na jednej strane sa prenesie na druhú,
 * - zmena má prednosť pred zmazaním,
 * - pri zmene na oboch stranách ostane miestna verzia a vzdialená sa uloží ako samostatná kópia.
 */
class SyncEngine(
    private val repo: NoteRepository,
    private val remote: RemoteStore,
    private val state: SyncState,
    private val gate: LocalGate,
    private val onTransfer: () -> Unit = {},
) {
    /**
     * [problems] = id poznámok, ktoré sa nedali prečítať; ostali nedotknuté.
     * [incomplete] = niečo sa odložilo (napr. rozpísaná poznámka), treba to skúsiť znova.
     */
    class Result(val localChanged: Boolean, val problems: Set<String>, val incomplete: Boolean)

    private var localChanged = false
    private var postponed = false
    private val problems = LinkedHashSet<String>()

    suspend fun run(): Result {
        localChanged = false
        var passes = 0
        var again: Boolean
        do {
            problems.clear()
            postponed = false
            again = pass()
        } while (again && ++passes < MAX_PASSES)
        return Result(localChanged, problems.toSet(), again || postponed)
    }

    /**
     * Úsporné odoslanie: upravené poznámky nahrá bez sťahovania zoznamu súborov. Či ich medzitým
     * nezmenil niekto iný, stráži revízia pri nahrávaní. False = nestačí to, treba [run]
     * (nová, zmazaná alebo nečitateľná poznámka, konflikt).
     */
    suspend fun pushEdits(): Boolean {
        if (state.ids.isEmpty() || repo.projects() != state.projects) return false
        val edited = ArrayList<Pair<String, String>>()
        for (id in repo.ids() + state.ids) {
            val here = repo.contentHash(id)
            val base = state[id]
            if (here != null && base == null && isUntouched(id)) continue
            if (here == null || base == null) return false
            if (here != base.hash) edited.add(id to base.rev)
        }
        problems.clear()
        for ((id, rev) in edited) {
            currentCoroutineContext().ensureActive()
            if (!upload(id, rev)) return false
        }
        return problems.isEmpty()
    }

    enum class Restore { DONE, NOT_FOUND, UNREADABLE, CHANGED }

    /** Nečitateľný miestny súbor nahradí verziou z Dropboxu, ale len ak sa tá dá prečítať. Čitateľnú poznámku nemení. */
    suspend fun restore(id: String): Restore {
        val expected = repo.contentHash(id)
        if (repo.readBytes(id)?.let { parse(id, it) } != null) return Restore.DONE
        val r = remote.list().notes.firstOrNull { it.id == id } ?: return Restore.NOT_FOUND
        onTransfer()
        val bytes = remote.download(r)
        val note = parse(id, bytes) ?: return Restore.UNREADABLE
        if (!store(id, note, bytes, expected)) return Restore.CHANGED
        state.put(id, r.hash, r.rev)
        return Restore.DONE
    }

    /** Vráti true, ak treba porovnať znova (konflikt alebo súbežná zmena). */
    private suspend fun pass(): Boolean {
        val listing = remote.list()
        val there = listing.notes.associateBy { it.id }
        // Aplikácia má vždy aspoň jednu poznámku. Prázdny Dropbox preto znamená stratený
        // priečinok, nie úmyselné zmazanie všetkého – poznámky sa nahrajú znova.
        if (there.isEmpty()) state.clear()

        // Nedotknuté poznámky (vznikajú pri prvom spustení) sa nerozosielajú. Výnimka: keby inak
        // ostal Dropbox prázdny, ostatné zariadenia by to považovali za stratený priečinok.
        val skipUntouched = there.values.any { repo.contentHash(it.id) != null || state[it.id]?.hash != it.hash }

        var again = false
        val deletions = ArrayList<suspend () -> Unit>()
        for (id in repo.ids() + there.keys + state.ids) {
            currentCoroutineContext().ensureActive()
            val here = repo.contentHash(id)
            val r = there[id]
            val base = state[id]
            val localEdited = here != base?.hash
            val remoteEdited = r?.hash != base?.hash
            when {
                here == null && r == null -> state.remove(id)
                here == r?.hash -> state.put(id, r!!.hash, r.rev)
                here == null && !remoteEdited -> deletions.add { onTransfer(); if (remote.delete(r!!)) state.remove(id) }
                r == null && !localEdited -> deletions.add { deleteLocal(id, here!!) }
                r != null && (here == null || !localEdited) -> download(r, here)
                r == null && base == null && skipUntouched && isUntouched(id) -> Unit
                r == null || !remoteEdited -> if (!upload(id, r?.rev)) again = true
                else -> if (keepBoth(r)) again = true
            }
        }
        // Mazanie až nakoniec, aby v Dropboxe ani na chvíľu nechýbali všetky poznámky.
        for (d in deletions) {
            currentCoroutineContext().ensureActive()
            d()
        }
        syncProjects(listing.projects)
        return again
    }

    /**
     * Priečinky projektov, až po poznámkach: projekt sa odstráni, len keď v ňom už nič neostalo.
     * Upravená poznámka tak zachráni aj svoj projekt.
     */
    private suspend fun syncProjects(there: Set<String>) {
        val here = repo.projects()
        for (name in here + there + state.projects) {
            currentCoroutineContext().ensureActive()
            val known = name in state.projects
            when {
                name in here && name in there -> state.putProject(name)
                name in here && known -> removeLocalProject(name)
                // Dropbox nerozlišuje veľkosť písmen: „praca“ je tam ten istý priečinok ako „Praca“.
                name in here && there.any { it.equals(name, ignoreCase = true) } -> removeLocalProject(name)
                name in here -> {
                    remote.createProject(name)
                    state.putProject(name)
                }
                name in there && !known -> {
                    repo.createProject(name)
                    state.putProject(name)
                    localChanged = true
                }
                name in there -> {
                    // Zmazaný počas tejto synchronizácie: jeho poznámky sa v Dropboxe zmažú až pri ďalšej.
                    if (!remote.deleteProject(name) && state.ids.any { Project.ofKey(it) == name }) postponed = true
                    // Inak v ňom ostalo niečo cudzie a projekt sa pri ďalšej synchronizácii vráti.
                    else state.removeProject(name)
                }
                else -> state.removeProject(name)
            }
        }
    }

    private suspend fun removeLocalProject(name: String) {
        if (!NoteRepository.lock.withLock { repo.deleteProjectIfEmpty(name) }) return
        state.removeProject(name)
        localChanged = true
    }

    private fun isUntouched(id: String): Boolean =
        repo.readBytes(id)?.let { parse(id, it) }?.untouched == true

    private suspend fun deleteLocal(id: String, expected: String) {
        // Presun do iného projektu je v Dropboxe zmazanie a nová poznámka; do koša nepatrí.
        val moved = repo.ids().any { it != id && Project.idOfKey(it) == Project.idOfKey(id) }
        val ok = gate.apply(id, null) {
            try {
                if (repo.contentHash(id) != expected) return@apply false
                if (moved) repo.delete(id) else repo.moveToTrash(id)
                true
            } catch (e: IOException) {
                false // nedá sa presunúť do koša, skúsi sa nabudúce
            }
        }
        if (!ok) {
            postponed = true
            return
        }
        localChanged = true
        state.remove(id)
    }

    private suspend fun download(r: RemoteFile, expected: String?) {
        onTransfer()
        val bytes = remote.download(r)
        val note = parse(r.id, bytes) ?: return
        if (store(r.id, note, bytes, expected)) state.put(r.id, r.hash, r.rev)
    }

    /** Zapíše stiahnutú poznámku, len ak je miestny súbor stále v očakávanom stave. */
    private suspend fun store(id: String, note: Note, bytes: ByteArray, expected: String?): Boolean {
        val staged = repo.stage(id, bytes)
        try {
            val ok = gate.apply(id, note) {
                repo.contentHash(id) == expected && staged.renameTo(repo.file(id))
            }
            if (ok) localChanged = true else postponed = true
            return ok
        } finally {
            staged.delete()
        }
    }

    /** False = v Dropboxe je medzitým iná verzia. */
    private fun upload(id: String, rev: String?): Boolean {
        val bytes = repo.readBytes(id) ?: return true
        // Poškodený miestny súbor nesmie prepísať dobrú zálohu.
        if (parse(id, bytes) == null) return true
        onTransfer()
        val up = remote.upload(id, bytes, rev) ?: return false
        state.put(id, up.hash, up.rev)
        return true
    }

    /** Vzdialenú verziu odloží ako novú poznámku; miestna sa potom nahrá ako pokračovanie. */
    private suspend fun keepBoth(r: RemoteFile): Boolean {
        onTransfer()
        val other = parse(r.id, remote.download(r)) ?: return false
        // Id závisí od obsahu: po prerušení nevznikne druhá kópia.
        val project = Project.ofKey(r.id)
        val copyId = UUID.nameUUIDFromBytes("${r.id}/${r.hash}".toByteArray()).toString()
        val copyKey = Project.key(project, copyId)
        if (repo.contentHash(copyKey) == null) {
            val copy = Note(
                copyId, other.title + COPY_SUFFIX, other.created, other.modified, other.paper,
                other.strokes, other.pageFormat, other.pxPerMm, other.pageCount,
                other.pdf, other.pdfPages,
            ).also { it.project = project }
            if (!store(copyKey, copy, NoteSerializer.toBytes(copy), null)) return false
        }
        state.put(r.id, r.hash, r.rev)
        return true
    }

    private fun parse(id: String, bytes: ByteArray): Note? {
        val note = try {
            NoteSerializer.read(bytes.inputStream())
        } catch (e: Exception) {
            null // poškodený súbor alebo novšia verzia formátu
        }
        if (note != null && note.id == Project.idOfKey(id)) return note.also { it.project = Project.ofKey(id) }
        problems.add(id)
        return null
    }

    companion object {
        const val COPY_SUFFIX = " (kópia z iného zariadenia)"
        private const val MAX_PASSES = 3
    }
}

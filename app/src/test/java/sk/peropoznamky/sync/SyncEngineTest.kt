package sk.peropoznamky.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sk.peropoznamky.model.Note
import sk.peropoznamky.model.NotePdf
import sk.peropoznamky.model.NoteRepository
import sk.peropoznamky.model.NoteSerializer
import sk.peropoznamky.model.PageFormat
import sk.peropoznamky.model.Project
import sk.peropoznamky.model.emptyNote
import java.io.File
import java.io.IOException

private class FakeRemote : RemoteStore {
    val files = LinkedHashMap<String, Pair<ByteArray, String>>()
    var transfers = 0
    var lists = 0
    var beforeUpload: () -> Unit = {}
    private var counter = 0

    val projects = LinkedHashSet<String>()

    fun put(id: String, bytes: ByteArray) { if ('/' in id) projects.add(Project.ofKey(id)); files[id] = bytes to "r${++counter}" }
    private fun describe(id: String) = files.getValue(id).let { (b, rev) -> RemoteFile(id, ContentHash.of(b), rev) }
    override fun list(): RemoteListing { lists++; return RemoteListing(files.keys.map(::describe), projects.toSet()) }
    override fun createProject(name: String) { projects.add(name) }
    override fun deleteProject(name: String): Boolean {
        if (files.keys.any { Project.ofKey(it) == name }) return false
        projects.remove(name)
        return true
    }
    override fun download(file: RemoteFile): ByteArray { transfers++; return files.getValue(file.id).first }
    override fun upload(id: String, bytes: ByteArray, rev: String?): RemoteFile? {
        beforeUpload().also { beforeUpload = {} }
        if (files[id]?.second != rev) return null
        transfers++
        put(id, bytes)
        return describe(id)
    }
    override fun delete(file: RemoteFile): Boolean {
        if (files[file.id]?.second != file.rev) return false
        files.remove(file.id)
        return true
    }
}

class SyncEngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val remote = FakeRemote()
    private lateinit var a: Device
    private lateinit var b: Device

    private inner class Device(dir: File) {
        val notes = File(dir, "notes")
        val repo = NoteRepository(notes)
        val state = SyncState(File(dir, "stav"))
        var gate: LocalGate = DirectGate
        fun sync() = runBlocking { SyncEngine(repo, remote, state, gate).run() }
        fun restore(id: String) = runBlocking { SyncEngine(repo, remote, state, gate).restore(id) }
        fun push() = runBlocking { SyncEngine(repo, remote, state, gate).pushEdits() }
        fun save(id: String, title: String) = repo.save(note(id).also { it.title = title; it.modified = 2000L })
        private fun note(key: String) = emptyNote(Project.idOfKey(key)).also { it.project = Project.ofKey(key) }
        fun saveUntouched(id: String) = repo.save(emptyNote(id))
        fun title(id: String) = repo.load(id)?.title
        fun titles() = repo.list().map { it.title }.toSet()
    }

    @Before fun devices() {
        a = Device(tmp.newFolder("a"))
        b = Device(tmp.newFolder("b"))
        a.save("spolocna", "prvá")
        a.save("stala", "stála")
        a.sync(); b.sync()
    }

    @Test fun newNoteAndEditTravelBothWays() {
        assertEquals("prvá", b.title("spolocna"))
        b.save("spolocna", "druhá verzia")
        b.save("nova", "z B")
        b.sync(); a.sync()
        assertEquals("druhá verzia", a.title("spolocna"))
        assertEquals("z B", a.title("nova"))
    }

    @Test fun nothingToDoTransfersNothing() {
        a.sync(); b.sync()
        val before = remote.transfers
        a.sync(); b.sync()
        assertEquals(before, remote.transfers)
    }

    @Test fun deletionTravels() {
        a.repo.delete("spolocna")
        a.sync(); b.sync()
        assertNull(b.title("spolocna"))
        assertEquals(setOf("stala"), remote.files.keys)
    }

    @Test fun editWinsOverDeletion() {
        a.repo.delete("spolocna")
        b.save("spolocna", "upravená v B")
        a.sync(); b.sync(); a.sync()
        assertEquals("upravená v B", a.title("spolocna"))

        a.save("spolocna", "upravená v A")
        a.sync()
        b.repo.delete("spolocna")
        b.sync()
        assertEquals("upravená v A", b.title("spolocna"))
    }

    @Test fun conflictKeepsBothVersionsOnBothDevices() {
        a.save("spolocna", "verzia A")
        b.save("spolocna", "verzia B ")
        a.sync(); b.sync(); a.sync(); b.sync()
        val expected = setOf("stála", "verzia B ", "verzia A" + SyncEngine.COPY_SUFFIX)
        assertEquals(expected, a.titles())
        assertEquals(expected, b.titles())
        assertEquals("verzia B ", a.title("spolocna"))
        assertEquals(3, remote.files.size)
    }

    @Test fun remoteChangeDuringUploadIsNotOverwritten() {
        a.save("spolocna", "verzia A")
        remote.beforeUpload = {
            remote.put("spolocna", NoteSerializer.toBytes(emptyNote("spolocna").also { it.title = "súbežná" }))
        }
        a.sync()
        assertEquals(setOf("stála", "verzia A", "súbežná" + SyncEngine.COPY_SUFFIX), a.titles())
    }

    @Test fun emptyDropboxRestoresInsteadOfDeleting() {
        remote.files.clear()
        a.sync()
        assertEquals(setOf("prvá", "stála"), a.titles())
        assertEquals(2, remote.files.size)
    }

    @Test fun lostStateDoesNotDuplicateOrDelete() {
        a.state.clear()
        a.sync()
        assertEquals(setOf("prvá", "stála"), a.titles())
        assertEquals(2, remote.files.size)
    }

    @Test fun reconnectAfterDisconnectLosesNothing() {
        a.save("n1", "jedna"); a.save("n2", "dva"); a.sync()
        a.state.clear() // odpojenie zabudne účet aj stav
        a.save("n1", "jedna upravená")
        a.save("n3", "tri")
        b.sync(); b.save("n2", "dva z iného zariadenia"); b.sync()
        a.sync(); b.sync()
        val all = setOf("prvá", "stála", "jedna", "jedna upravená", "dva", "dva z iného zariadenia", "tri")
        assertEquals(all, a.titles().map { it.removeSuffix(SyncEngine.COPY_SUFFIX) }.toSet())
        assertEquals(a.titles(), b.titles())
    }

    /** Súbor s nezmyselným počtom ťahov zhodil aplikáciu pri každej synchronizácii (#28). */
    @Test fun corruptRemoteNoteDoesNotStopSync() {
        val bad = NoteSerializer.toBytes(emptyNote("zla")).also { b -> for (i in b.size - 4 until b.size) b[i] = if (i == b.size - 4) 127 else -1 }
        remote.put("zla", bad)
        remote.put("nova", NoteSerializer.toBytes(emptyNote("nova").also { it.title = "nová" }))
        assertEquals(setOf("zla"), a.sync().problems)
        assertTrue("nová" in a.titles())
        assertArrayEquals(bad, remote.files.getValue("zla").first)
    }

    @Test fun trashOnBothDevicesAndRestoreTravels() {
        a.repo.moveToTrash("spolocna")
        a.sync(); b.sync()
        assertNull(b.title("spolocna"))
        assertEquals(listOf("prvá"), b.repo.trash.list().map { it.meta.title })
        b.repo.restore(b.repo.trash.list().single())
        b.sync(); a.sync()
        assertEquals("prvá", a.title("spolocna"))
        assertEquals("prvá", b.title("spolocna"))
        assertEquals(2, remote.files.size)
    }

    @Test fun restoreBeforeSyncKeepsNote() {
        a.repo.moveToTrash("spolocna")
        a.repo.restore(a.repo.trash.list().single())
        a.sync(); b.sync()
        assertEquals("prvá", b.title("spolocna"))
    }

    @Test fun movedNoteIsNotInTrash() {
        a.repo.createProject("Práca")
        a.repo.move("spolocna", "Práca")
        a.sync(); b.sync()
        assertEquals("prvá", b.title("Práca/spolocna"))
        assertTrue(b.repo.trash.list().isEmpty())
    }

    @Test fun restoreReplacesUnreadableNote() {
        b.save("spolocna", "novšia z B")
        b.sync()
        File(a.notes, "spolocna.ppn").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(SyncEngine.Restore.DONE, a.restore("spolocna"))
        assertEquals("novšia z B", a.title("spolocna"))
        assertTrue(a.sync().problems.isEmpty())
        assertEquals(2, remote.files.size)
    }

    @Test fun restoreNeverMakesThingsWorse() {
        // čitateľná poznámka s neodoslanou zmenou sa neprepíše
        a.save("stala", "neodoslaná")
        assertEquals(SyncEngine.Restore.DONE, a.restore("stala"))
        assertEquals("neodoslaná", a.title("stala"))

        val file = File(a.notes, "spolocna.ppn").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        remote.put("spolocna", byteArrayOf(9, 9))
        assertEquals(SyncEngine.Restore.UNREADABLE, a.restore("spolocna"))
        remote.files.remove("spolocna")
        assertEquals(SyncEngine.Restore.NOT_FOUND, a.restore("spolocna"))
        assertArrayEquals(byteArrayOf(1, 2, 3), file.readBytes())
    }

    @Test fun unreadableFilesAreLeftAlone() {
        File(a.notes, "spolocna.ppn").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(setOf("spolocna"), a.sync().problems)
        b.sync()
        assertEquals("prvá", b.title("spolocna"))

        remote.put("stala", byteArrayOf(9, 9))
        assertEquals(setOf("stala"), b.sync().problems)
        assertEquals("stála", b.title("stala"))
    }

    @Test fun busyNoteIsNotReplacedAndLaterBecomesConflict() {
        a.save("spolocna", "verzia A")
        a.sync()
        b.gate = object : LocalGate {
            override suspend fun apply(id: String, note: Note?, commit: () -> Boolean) = false
        }
        assertTrue(b.sync().incomplete)
        assertEquals("prvá", b.title("spolocna"))
        b.gate = DirectGate
        b.save("spolocna", "rozpísaná v B")
        b.sync()
        assertTrue(b.titles().containsAll(setOf("rozpísaná v B", "verzia A" + SyncEngine.COPY_SUFFIX)))
    }

    @Test fun localChangeDuringDownloadIsNotOverwritten() {
        a.save("spolocna", "verzia A")
        a.sync()
        b.gate = object : LocalGate {
            override suspend fun apply(id: String, note: Note?, commit: () -> Boolean): Boolean {
                b.save("spolocna", "uložená počas sťahovania")
                return commit()
            }
        }
        b.sync()
        assertEquals("uložená počas sťahovania", b.title("spolocna"))
    }

    @Test fun untouchedNoteIsSentOnlyAfterFirstChange() {
        b.saveUntouched("prazdna")
        b.sync()
        assertEquals(setOf("spolocna", "stala"), remote.files.keys)
        b.save("prazdna", "už nie")
        b.sync(); a.sync()
        assertEquals("už nie", a.title("prazdna"))
    }

    @Test fun deletingAllNotesTravelsAndDoesNotLookLikeLostFolder() {
        a.repo.delete("spolocna"); a.repo.delete("stala")
        a.saveUntouched("prazdna")
        a.sync(); b.sync(); a.sync()
        assertEquals(setOf("prazdna"), b.repo.ids())
        assertEquals(setOf("prazdna"), a.repo.ids())
    }

    @Test fun editIsPushedWithoutListing() {
        a.saveUntouched("prazdna")
        a.save("spolocna", "úsporne")
        val lists = remote.lists; val transfers = remote.transfers
        assertTrue(a.push())
        assertTrue(a.push()) // bez zmeny už nič neposiela
        assertEquals(lists, remote.lists)
        assertEquals(transfers + 1, remote.transfers)
        b.sync()
        assertEquals("úsporne", b.title("spolocna"))
    }

    @Test fun pushDetectsForeignChange() {
        a.save("spolocna", "verzia A"); b.save("spolocna", "verzia B ")
        a.sync()
        assertFalse(b.push())
        b.sync()
        assertEquals(setOf("stála", "verzia B ", "verzia A" + SyncEngine.COPY_SUFFIX), b.titles())
    }

    @Test fun pushLeavesNewAndDeletedNotesToFullSync() {
        a.save("nova", "nová")
        assertFalse(a.push())
        a.sync()
        a.repo.delete("nova")
        assertFalse(a.push())
    }

    @Test fun stateSurvivesRestart() {
        val again = SyncState(File(tmp.root, "a/stav"))
        assertNotNull(again["spolocna"])
        assertEquals(a.state["spolocna"], again["spolocna"])
    }

    @Test(expected = IOException::class) fun unreadableFolderIsNotTreatedAsEmpty() {
        a.notes.deleteRecursively()
        a.sync()
    }

    /** Poznámka s PDF sa odošle, aj keď v nej ešte nič nie je napísané, a kópia pri konflikte PDF nestratí. */
    @Test fun pdfSurvivesSyncAndConflict() {
        val pdf = NotePdf(ByteArray(100) { it.toByte() })
        val n = a.repo.createFromPdf("PDF", 1000L, pdf, listOf(4, 6), PageFormat.A4, 10f)
        a.repo.save(n)
        a.sync(); b.sync()
        assertEquals(listOf(4, 6), b.repo.load(n.id)!!.pdfPages)

        for ((d, title) in listOf(a to "Z A", b to "Z B")) d.repo.save(d.repo.load(n.id)!!.also { it.title = title })
        a.sync(); b.sync()
        val copies = b.repo.list().filter { it.title.startsWith("Z ") }.map { b.repo.load(it.id)!! }
        assertEquals(2, copies.size)
        for (c in copies) {
            assertArrayEquals(pdf.bytes, c.pdf!!.bytes)
            assertEquals(listOf(4, 6), c.pdfPages)
        }
    }

    @Test fun projectsTravelEvenEmpty() {
        a.repo.createProject("Prázdny")
        a.repo.createProject("Práca")
        a.save("Práca/p1", "v práci")
        assertFalse(a.push())
        a.sync(); b.sync()
        assertEquals(setOf("Prázdny", "Práca"), b.repo.projects())
        assertEquals("v práci", b.title("Práca/p1"))
        assertEquals("Práca", b.repo.list().single { it.id == "p1" }.project)
        a.save("Práca/p1", "úprava")
        assertTrue(a.push())
        val again = SyncState(File(tmp.root, "a/stav"))
        assertEquals(setOf("Prázdny", "Práca"), again.projects)
        assertEquals(a.state.ids, again.ids)
    }

    @Test fun deletedProjectDisappearsWithItsNotesOnly() {
        a.repo.createProject("Práca")
        a.save("Práca/p1", "v práci")
        a.sync(); b.sync()
        a.repo.deleteProject("Práca")
        a.sync(); b.sync(); a.sync()
        for (d in listOf(a, b)) {
            assertEquals(emptySet<String>(), d.repo.projects())
            assertEquals(setOf("prvá", "stála"), d.titles())
        }
        assertEquals(emptySet<String>(), remote.projects)
        assertEquals(setOf("spolocna", "stala"), remote.files.keys)
    }

    @Test fun editSavesNoteAndItsDeletedProject() {
        a.repo.createProject("Práca")
        a.save("Práca/p1", "jedna"); a.save("Práca/p2", "dva")
        a.sync(); b.sync()
        a.repo.deleteProject("Práca")
        b.save("Práca/p1", "upravená v B")
        a.sync(); b.sync(); a.sync(); b.sync()
        for (d in listOf(a, b)) {
            assertEquals(setOf("Práca"), d.repo.projects())
            assertEquals(setOf("prvá", "stála", "upravená v B"), d.titles())
        }
    }

    @Test fun moveTravels() {
        a.repo.createProject("Práca")
        a.repo.move("spolocna", "Práca")
        a.sync(); b.sync()
        for (d in listOf(a, b)) assertEquals(setOf("Práca/spolocna", "stala"), d.repo.ids())
        assertEquals(setOf("Práca/spolocna", "stala"), remote.files.keys)
    }

    @Test fun conflictCopyStaysInProject() {
        a.repo.createProject("Práca")
        a.save("Práca/p1", "prvá verzia")
        a.sync(); b.sync()
        a.save("Práca/p1", "verzia A"); b.save("Práca/p1", "verzia B ")
        a.sync(); b.sync(); a.sync()
        assertEquals(setOf("verzia B ", "verzia A" + SyncEngine.COPY_SUFFIX), a.repo.list().filter { it.project == "Práca" }.map { it.title }.toSet())
    }

    @Test fun emptyDropboxRestoresProjects() {
        a.repo.createProject("Práca")
        a.save("Práca/p1", "v práci")
        a.sync()
        remote.files.clear(); remote.projects.clear()
        a.sync()
        assertEquals(setOf("Práca"), remote.projects)
        assertEquals(setOf("prvá", "stála", "v práci"), a.titles())
        assertEquals(3, remote.files.size)
    }

    @Test fun projectDeletedDuringSyncDoesNotComeBack() {
        a.repo.createProject("Práca")
        a.save("Práca/p1", "v práci")
        a.sync()
        a.save("Práca/p1", "úprava")
        remote.beforeUpload = { a.repo.deleteProject("Práca") }
        assertTrue(a.sync().incomplete)
        a.sync()
        assertEquals(emptySet<String>(), a.repo.projects())
        assertEquals(emptySet<String>(), remote.projects)
        assertEquals(setOf("spolocna", "stala"), remote.files.keys)
    }
}

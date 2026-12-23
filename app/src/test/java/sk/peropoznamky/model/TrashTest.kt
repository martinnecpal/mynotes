package sk.peropoznamky.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TrashTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var repo: NoteRepository
    private val day = 24 * 60 * 60 * 1000L

    @Before fun open() { repo = NoteRepository(tmp.newFolder("notes")) }

    private fun save(title: String, project: String = Project.NONE): Note {
        if (project != Project.NONE) repo.createProject(project)
        return repo.create(title, 1L).also { it.project = project; it.strokes.add(line(1f, 2f, 3f, 4f)); repo.save(it) }
    }

    @Test fun deletedNoteComesBackUnchanged() {
        val n = save("A")
        val bytes = repo.readBytes(n.key)!!
        repo.moveToTrash(n.key, 5L)
        assertTrue(repo.ids().isEmpty())
        val t = repo.trash.list().single()
        assertEquals("A", t.meta.title); assertEquals(5L, t.deleted)
        assertEquals(n.key, repo.restore(t))
        assertArrayEquals(bytes, repo.readBytes(n.key))
        assertTrue(repo.trash.list().isEmpty())
    }

    @Test fun deletedProjectGoesToTrashAndNoteRestoresIt() {
        val a = save("A", "Práca"); val b = save("B", "Práca"); save("C")
        File(tmp.root, "notes/Práca/zla.ppn").writeText("nezmysel")
        repo.deleteProject("Práca", 7L)
        assertEquals(emptySet<String>(), repo.projects())
        assertEquals(setOf(a.key, b.key, "Práca/zla"), repo.trash.list().map { it.meta.key }.toSet())
        repo.restore(repo.trash.list().first { it.meta.id == a.id })
        assertEquals(setOf("Práca"), repo.projects())
        assertEquals("A", repo.load(a.key)!!.title)
    }

    @Test fun restoreUsesExistingProjectOfTheSameName() {
        val a = save("A", "Praca")
        repo.deleteProject("Praca")
        repo.createProject("praca")
        assertEquals("praca/${a.id}", repo.restore(repo.trash.list().single()))
        assertEquals(setOf("praca"), repo.projects())
    }

    @Test fun restoreNeverOverwrites() {
        val a = save("stará")
        repo.moveToTrash(a.key)
        a.title = "nová"
        repo.save(a)
        assertThrows(IOException::class.java) { repo.restore(repo.trash.list().single()) }
        assertEquals("nová", repo.load(a.key)!!.title)
        assertEquals("stará", repo.trash.list().single().meta.title)
    }

    @Test fun purgeAndDelete() {
        val old = save("stará", "Práca"); val fresh = save("nová")
        repo.moveToTrash(old.key, 0L); repo.moveToTrash(fresh.key, 10 * day)
        repo.trash.purge(30 * day)
        assertEquals(listOf("nová", "stará"), repo.trash.list().map { it.meta.title })
        repo.trash.purge(30 * day + 1)
        assertEquals(listOf("nová"), repo.trash.list().map { it.meta.title })
        repo.trash.delete(repo.trash.list().single())
        assertTrue(repo.trash.list().isEmpty())
    }
}

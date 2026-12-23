package sk.peropoznamky.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun names() {
        assertEquals("Práca 2027", Project.cleanName("  Práca 2027 "))
        assertEquals("Pr\u00e1ca", Project.cleanName("Pra\u0301ca")) // rozložená diakritika
        for (bad in listOf("", " ", "a/b", "a\\b", "a:b", "a\tb", ".skrytý", "bodka.", "..", "Debug", "x".repeat(61))) {
            assertNull(bad, Project.cleanName(bad))
        }
    }

    @Test fun notesLiveInProjectFolder() {
        val dir = tmp.newFolder("notes")
        val repo = NoteRepository(dir)
        repo.createProject("Práca")
        val n = repo.create("A", 1L).also { it.project = "Práca" }
        repo.save(n)
        assertTrue(dir.resolve("Práca/${n.id}.ppn").exists())
        assertEquals("Práca", repo.load(n.key)!!.project)
        assertEquals("Práca", n.snapshot().project)
        assertEquals(n.key, repo.list().single().key)

        repo.move(n.key, Project.NONE)
        assertEquals(setOf(n.id), repo.ids())
        assertTrue(repo.deleteProjectIfEmpty("Práca"))
        assertEquals(emptySet<String>(), repo.projects())
    }

    @Test fun projectWithNotesIsDeletedOnlyOnRequest() {
        val repo = NoteRepository(tmp.newFolder("notes"))
        repo.createProject("Práca")
        val inside = repo.create("A", 1L).also { it.project = "Práca" }
        val outside = repo.create("B", 1L)
        repo.save(inside); repo.save(outside)
        assertFalse(repo.deleteProjectIfEmpty("Práca"))
        repo.deleteProject("Práca")
        assertEquals(setOf(outside.id), repo.ids())
    }
}

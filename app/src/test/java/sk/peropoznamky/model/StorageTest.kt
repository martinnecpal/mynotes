package sk.peropoznamky.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class StorageTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sample(): Note {
        val n = Note("abc", "Poznámka ľščťžýáíé", 111L, 222L, Paper.GRID, mutableListOf())
        n.strokes.add(line(1f, 2f, 3f, 4f, 5f, 6f, size = 3.5f, color = 0xFF1E5BD8.toInt()))
        n.strokes.add(line(10f, 10f, 30f, 30f, size = 20f, kind = BrushKind.HIGHLIGHTER, color = 0x80FFE600.toInt()))
        return n
    }

    @Test fun roundTrip() {
        val out = ByteArrayOutputStream()
        val n = sample()
        NoteSerializer.write(n, out)
        val back = NoteSerializer.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(n.meta, back.meta)
        assertEquals(Paper.GRID, back.paper)
        assertEquals(2, back.strokes.size)
        for (i in 0..1) {
            val a = n.strokes[i]; val b = back.strokes[i]
            assertEquals(a.kind, b.kind); assertEquals(a.color, b.color); assertEquals(a.size, b.size, 0f)
            assertEquals(a.toolType, b.toolType); assertEquals(a.unitLengthCm, b.unitLengthCm, 0f)
            assertArrayEquals(a.points, b.points, 0f)
        }
    }

    @Test fun metaOnly() {
        val out = ByteArrayOutputStream()
        NoteSerializer.write(sample(), out)
        val m = NoteSerializer.readMeta(ByteArrayInputStream(out.toByteArray()))
        assertEquals(NoteMeta("abc", "Poznámka ľščťžýáíé", 111L, 222L), m)
    }

    @Test(expected = IOException::class)
    fun rejectsGarbage() {
        NoteSerializer.read(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
    }

    @Test fun repositorySaveListLoadDelete() {
        val dir = tmp.newFolder("notes")
        val repo = NoteRepository(dir)
        val a = repo.create("A", 100L).also { it.strokes.add(line(0f, 0f, 5f, 5f)) }
        val b = repo.create("B", 200L)
        repo.save(a); repo.save(b)
        // poškodený súbor nesmie zhodiť zoznam ani z neho zmiznúť
        dir.resolve("zly${NoteRepository.EXT}").writeText("nezmysel")
        val bad = repo.list().single { it.unreadable }
        assertEquals("zly", bad.key)
        assertEquals(dir.resolve("zly.ppn").lastModified(), bad.modified)
        assertThrows(IOException::class.java) { repo.load("zly") }
        repo.delete("zly")

        assertEquals(listOf("B", "A"), repo.list().map { it.title }) // najnovšia prvá
        assertEquals(1, repo.load(a.id)!!.strokes.size)

        a.title = "A2"; a.modified = 300L
        repo.save(a)
        assertEquals(listOf("A2", "B"), repo.list().map { it.title })
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })

        repo.delete(a.id)
        assertNull(repo.load(a.id))
        assertEquals(listOf("B"), repo.list().map { it.title })
    }

    /** Poškodené id by inak dalo dve poznámky s rovnakým kľúčom. */
    @Test fun wrongIdIsUnreadable() {
        val repo = NoteRepository(tmp.newFolder("notes"))
        repo.createProject("Práca")
        repo.file("Práca/ine").writeBytes(NoteSerializer.toBytes(sample()))
        assertEquals(listOf("Práca/ine" to true), repo.list().map { it.key to it.unreadable })
        assertThrows(IOException::class.java) { repo.load("Práca/ine") }
    }

    @Test fun snapshotIsIndependent() {
        val n = sample()
        val snap = n.snapshot()
        n.strokes.clear()
        assertEquals(2, snap.strokes.size)
    }
}

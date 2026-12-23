package sk.peropoznamky.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val from by lazy { NoteRepository(tmp.newFolder("a", "notes")) }
    private val to by lazy { NoteRepository(tmp.newFolder("b", "notes")) }

    private fun NoteRepository.add(title: String, project: String = Project.NONE, pdf: NotePdf? = null): Note {
        if (project != Project.NONE) createProject(project)
        val n = Note("n-$title", title, 1, 2, Paper.GRID, mutableListOf(line(1f, 2f, 3f, 4f)), PageFormat.A4, 10f, 1, pdf, if (pdf == null) emptyList() else listOf(0))
        n.project = project
        save(n)
        return n
    }

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> files.forEach { (name, b) -> z.putNextEntry(ZipEntry(name)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    private fun NoteRepository.export() = ByteArrayOutputStream().also { Backup(this).export(it) }.toByteArray()
    private fun NoteRepository.import(bytes: ByteArray) = Backup(this).import(bytes.inputStream())
    private fun Backup.Result.counts() = listOf(added, same, copies, unreadable)
    private fun note(id: String) = NoteSerializer.toBytes(emptyNote(id))

    @Test fun everythingComesBackUnchanged() {
        val keys = listOf(
            from.add("a"), from.add("b", "Práca ľšč"), from.add("c", "Práca ľšč", NotePdf(ByteArray(200_000) { it.toByte() })),
        ).map { it.key }
        from.createProject("Prázdny")
        val zip = from.export()
        assertEquals(3, Backup.verify(zip.inputStream()))
        val r = to.import(zip)
        assertEquals(listOf(3, 0, 0, 0), r.counts()); assertNull(r.problem)
        assertEquals(setOf("Práca ľšč", "Prázdny"), to.projects())
        assertEquals(keys.toSet(), to.ids())
        for (k in keys) assertArrayEquals(from.readBytes(k), to.readBytes(k))
    }

    @Test fun importNeverOverwritesAndCanBeRepeated() {
        val n = from.add("a", "Práca")
        val zip = from.export()
        to.import(zip)
        assertEquals(listOf(0, 1, 0, 0), to.import(zip).counts())
        // rovnaká poznámka presunutá do iného projektu
        to.move(n.key, Project.NONE)
        assertEquals(listOf(0, 1, 0, 0), to.import(zip).counts())

        val edited = to.load(n.id)!!.also { it.title = "upravená"; it.modified = 9; to.save(it) }
        assertEquals(listOf(0, 0, 1, 0), to.import(zip).counts())
        assertEquals("upravená", to.load(edited.key)!!.title)
        assertEquals(setOf("upravená", "a" + Backup.COPY_SUFFIX), to.list().map { it.title }.toSet())
        assertEquals(listOf(0, 1, 0, 0), to.import(zip).counts())
    }

    @Test fun unreadableNoteIsKeptInBackupAndReported() {
        from.add("a")
        from.file("zla").writeText("nezmysel")
        val zip = from.export()
        assertEquals(2, Backup.verify(zip.inputStream()))
        // Nečitateľná miestna poznámka sa neprepíše, dobrá verzia príde ako kópia.
        to.file("n-a").writeText("poškodená")
        assertEquals(listOf(0, 0, 1, 1), to.import(zip).counts())
        assertEquals("poškodená", to.file("n-a").readText())
    }

    @Test fun projectNameDiffersOnlyInCase() {
        to.createProject("praca")
        from.add("a", "Praca")
        to.import(from.export())
        assertEquals(setOf("praca"), to.projects())
        assertNotNull(to.load("praca/n-a"))
    }

    @Test fun foreignPathsStayInsideNotes() {
        val r = to.import(
            zip(
                "../../zlo.ppn" to note("x1"), "/abs/x.ppn" to note("x2"), "Zaloha/Práca/x.ppn" to note("x3"),
                "debug/x.ppn" to note("x4"), "x5.ppn" to note("../x5"), "Práca/._x.ppn" to ByteArray(3), "citaj.txt" to ByteArray(3),
            ),
        )
        assertEquals(listOf(4, 0, 0, 1), r.counts())
        assertEquals(setOf("x1", "abs/x2", "Práca/x3", "x4"), to.ids())
        assertEquals(listOf("notes"), tmp.root.resolve("b").list()!!.toList())
    }

    @Test fun damagedArchive() {
        assertThrows(IOException::class.java) { to.import("toto nie je zip".toByteArray()) }
        assertThrows(IOException::class.java) { to.import(zip("obrazok.png" to ByteArray(9))) }
        val zip = zip("a.ppn" to note("a"), "b.ppn" to ByteArray(50_000) { (it * it * 31 / 7).toByte() })
        val r = to.import(zip.copyOf(zip.size / 2))
        assertEquals(1, r.added)
        assertNotNull(r.problem)
        assertTrue(to.file("a").parentFile!!.list()!!.none { it.endsWith(".sync") })
    }
}

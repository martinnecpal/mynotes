package sk.peropoznamky.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.random.Random

/** Poškodený súbor smie skončiť iba ako IOException, nikdy nie nedostatkom pamäte ani inou chybou. */
class CorruptFileTest {
    private fun file(
        version: Int = 2, width: Float = 210f, height: Float = 297f, pxPerMm: Float = 10f, pages: Int = 1,
        strokes: Int = 1, floats: Int = 6, size: Float = 4f, x: Float = 1f, y: Float = 2f,
    ): ByteArray = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).apply {
            writeInt(NoteSerializer.MAGIC); writeInt(version)
            writeUTF("id"); writeUTF("Názov"); writeLong(1); writeLong(2)
            writeInt(1); writeFloat(width); writeFloat(height); writeFloat(pxPerMm); writeInt(pages)
            writeInt(strokes)
            writeInt(0); writeInt(0); writeFloat(size); writeInt(2); writeFloat(0.01f); writeInt(0)
            writeInt(floats)
            for (v in floatArrayOf(x, y, 0f, 0.5f, 0.1f, 1f)) writeFloat(v)
        }
    }.toByteArray()

    private fun read(bytes: ByteArray) = NoteSerializer.read(bytes.inputStream())

    private fun assertCorrupt(what: String, bytes: ByteArray) {
        val e = assertThrows(what, ProblemException::class.java) { read(bytes) }
        assertEquals(what, Problem.CORRUPT, e.problem)
    }

    private fun pdfNote() = Note(
        "id", "Názov ľšč", 1, 2, Paper.GRID, mutableListOf(line(1f, 2f, 3f, 4f), line(5f, 6f, 7f, 8f)),
        PageFormat.A4, 10f, 3, NotePdf(ByteArray(50) { it.toByte() }), listOf(0, -1, 2),
    )

    @Test fun validFileIsRead() {
        assertEquals(1, read(file()).strokes.size)
        read(file(width = 0f, height = 0f, pxPerMm = 0f)) // bez strán
        read(file(width = PageFormat.MAX_MM, height = PageFormat.MIN_MM, y = -5000f))
    }

    @Test fun hugeCounts() {
        assertCorrupt("ťahy", file(strokes = Int.MAX_VALUE))
        assertCorrupt("body", file(floats = Int.MAX_VALUE - 1))
        assertCorrupt("strany", file(pages = Int.MAX_VALUE))
        assertCorrupt("strany PDF", file(version = 3, pages = Int.MAX_VALUE))
        assertCorrupt("záporné", file(strokes = -1))
        assertCorrupt("verzia", file(version = 0))
    }

    @Test fun impossibleNumbers() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 1e30f)) {
            assertCorrupt("šírka $bad", file(width = bad))
            assertCorrupt("výška $bad", file(height = bad))
            assertCorrupt("mierka $bad", file(pxPerMm = bad))
            assertCorrupt("hrúbka $bad", file(size = bad))
            assertCorrupt("x $bad", file(x = bad))
            assertCorrupt("y $bad", file(y = bad))
        }
    }

    @Test fun truncatedAnywhere() {
        val bytes = NoteSerializer.toBytes(pdfNote())
        for (n in bytes.indices) assertCorrupt("dĺžka $n", bytes.copyOf(n))
    }

    @Test fun damagedBytes() {
        val good = NoteSerializer.toBytes(pdfNote())
        val random = Random(1)
        repeat(20_000) {
            val bytes = good.copyOf()
            repeat(1 + random.nextInt(4)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            try {
                val n = read(bytes)
                assertTrue(n.pageCount in 1..NoteSerializer.MAX_PAGES)
                NoteSerializer.toBytes(n)
            } catch (_: IOException) {
                // očakávané
            }
        }
    }

    @Test fun longStrokeSurvives() {
        val xy = FloatArray(60_000) { it.toFloat() }
        val note = emptyNote().also { it.strokes.add(line(*xy)) }
        assertTrue(note.strokes[0].points.contentEquals(read(NoteSerializer.toBytes(note)).strokes[0].points))
    }
}

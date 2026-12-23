package sk.peropoznamky.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer

class PdfTest {
    private val content = ByteArray(5000) { it.toByte() }

    /** 10 px na mm => A4 = 2100 x 2970 px, krok 3050 px. */
    private fun pdfNote(vararg pages: Int) = Note(
        "p", "PDF", 1L, 1L, Paper.BLANK, mutableListOf(), PageFormat.A4, 10f, pages.size, NotePdf(content), pages.toList(),
    )

    private fun versionOf(bytes: ByteArray) = ByteBuffer.wrap(bytes).getInt(4)

    @Test fun roundTrip() {
        val n = pdfNote(2, 5)
        n.strokes.add(line(1f, 2f, 3f, 4f))
        val bytes = NoteSerializer.toBytes(n)
        assertEquals(3, versionOf(bytes))
        val back = NoteSerializer.read(bytes.inputStream())
        assertArrayEquals(content, back.pdf!!.bytes)
        assertEquals(listOf(2, 5), back.pdfPages)
        assertEquals(2, back.pageCount)
        assertEquals(1, back.strokes.size)
    }

    /** Poznámky bez PDF musia ostať čitateľné v aplikácii 0.5 (pozná najviac verziu 2). */
    @Test fun noteWithoutPdfKeepsVersion2() {
        assertEquals(2, versionOf(NoteSerializer.toBytes(emptyNote())))
    }

    @Test fun unusedPdfIsNotSaved() {
        val n = pdfNote(0, 1)
        val ed = NoteEditor(n)
        ed.insertPage(0)
        ed.deletePage(1)
        ed.deletePage(1)
        val back = NoteSerializer.read(NoteSerializer.toBytes(n).inputStream())
        assertNull(back.pdf)
        assertEquals(1, back.pageCount)
    }

    @Test(expected = IOException::class)
    fun truncatedPdfIsRejected() {
        val bytes = NoteSerializer.toBytes(pdfNote(0))
        NoteSerializer.read(bytes.copyOf(bytes.size - 100).inputStream())
    }

    @Test fun insertAndDeleteKeepPagesPaired() {
        val n = pdfNote(3, 4, 7)
        val ed = NoteEditor(n)
        ed.insertPage(1)
        assertEquals(listOf(3, Note.NO_PDF_PAGE, 4, 7), n.pdfPages)
        assertFalse(ed.pageHasContent(1))
        assertTrue(ed.pageHasContent(2))
        ed.deletePage(0)
        assertEquals(listOf(Note.NO_PDF_PAGE, 4, 7), n.pdfPages)
        ed.undo()
        ed.undo()
        assertEquals(listOf(3, 4, 7), n.pdfPages)
        ed.redo()
        ed.redo()
        assertEquals(listOf(Note.NO_PDF_PAGE, 4, 7), n.pdfPages)
        assertEquals(3, n.pageCount)
    }

    @Test fun pageFormatIsFixed() {
        val n = pdfNote(0)
        NoteEditor(n).setPageFormat(PageFormat.INFINITE, 10f)
        assertEquals(PageFormat.A4, n.pageFormat)
    }

    /** Čerstvo importovaná poznámka sa musí synchronizovať, aj keď v nej ešte nič nie je napísané. */
    @Test fun importedNoteIsNotUntouched() {
        assertFalse(pdfNote(0).untouched)
        assertTrue(emptyNote().untouched)
    }

    @Test fun pdfPageIsFittedAndCentered() {
        val n = pdfNote(0, 1)
        assertEquals(Box(0f, 3050f + 435f, 2100f, 3050f + 435f + 2100f), n.pdfBox(1, 100f, 100f))
    }

    @Test fun formatFromPoints() {
        assertEquals(PageFormat.A4, PageFormat.ofPoints(595f, 842f))
        assertEquals(PageFormat.A4.rotated(), PageFormat.ofPoints(842f, 595f))
        assertEquals(PageFormat.LETTER, PageFormat.ofPoints(612f, 792f))
        assertEquals(254f, PageFormat.ofPoints(720f, 405f).widthMm, 0.01f)
    }

    @Test fun ranges() {
        assertEquals(setOf(0, 1, 2, 4), PageRanges.parse("1-3, 5", 10))
        assertEquals(emptySet<Int>(), PageRanges.parse(" ", 10))
        assertEquals(setOf(0), PageRanges.parse("1,", 10))
        for (bad in listOf("0", "11", "3-1", "a", "1-2-3", "2-")) assertNull(bad, PageRanges.parse(bad, 10))
        assertEquals("1-3, 5, 9-10", PageRanges.format(setOf(9, 8, 4, 2, 1, 0)))
        assertEquals("", PageRanges.format(emptySet()))
    }
}

package sk.peropoznamky.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class PagesTest {
    /** 10 px na mm => A4 = 2100 x 2970 px, medzera 80 px, krok 3050 px. */
    private fun pagedNote(pages: Int = 3) =
        Note("p", "Strany", 1L, 1L, Paper.LINES, mutableListOf(), PageFormat.A4, 10f, pages)

    private fun ys(n: Note) = n.strokes.map { it.y(0) }

    @Test fun geometry() {
        val n = pagedNote()
        assertEquals(3050f, n.pageStep, 0.01f)
        assertEquals(Box(0f, 3050f, 2100f, 6020f), n.pageBox(1))
        assertEquals(1, n.pageAt(4000f))
        assertEquals(2, n.pageAt(99999f))
        assertEquals(0, n.pageAt(-50f))
        assertEquals(Box(0f, 0f, 2100f, 9070f), n.pagesBounds())
    }

    @Test fun presetNames() {
        assertEquals("A4", PageFormat.A4.presetName)
        assertEquals("A3", PageFormat.A3.rotated().presetName)
        assertTrue(PageFormat.A3.rotated().landscape)
        assertEquals(null, PageFormat(100f, 100f).presetName)
        assertTrue(PageFormat.INFINITE.isInfinite)
    }

    @Test fun insertPageShiftsLaterStrokesAndUndoes() {
        val n = pagedNote()
        val a = line(10f, 100f, 20f, 100f)   // strana 0
        val b = line(10f, 3100f, 20f, 3100f) // strana 1
        val c = line(10f, 6200f, 20f, 6200f) // strana 2
        n.strokes.addAll(listOf(a, b, c))
        val ed = NoteEditor(n)
        ed.insertPage(1)
        assertEquals(4, n.pageCount)
        assertSame(a, n.strokes[0])
        assertEquals(listOf(100f, 6150f, 9250f), ys(n))
        assertEquals(listOf(0, 2, 3), n.strokes.map(n::pageOf))
        ed.undo()
        assertEquals(3, n.pageCount)
        assertEquals(listOf(a, b, c), n.strokes)
        ed.redo()
        assertEquals(4, n.pageCount)
        assertEquals(listOf(100f, 6150f, 9250f), ys(n))
    }

    @Test fun deletePageRemovesItsStrokesAndUndoes() {
        val n = pagedNote()
        val a = line(10f, 100f, 20f, 100f)
        val b1 = line(10f, 3100f, 20f, 3100f)
        val c = line(10f, 6200f, 20f, 6200f)
        val b2 = line(10f, 3500f, 20f, 3500f)
        n.strokes.addAll(listOf(a, b1, c, b2))
        val ed = NoteEditor(n)
        assertTrue(ed.pageHasContent(1))
        ed.deletePage(1)
        assertEquals(2, n.pageCount)
        assertEquals(2, n.strokes.size)
        assertSame(a, n.strokes[0])
        assertNotSame(c, n.strokes[1])
        assertEquals(listOf(100f, 3150f), ys(n))
        ed.undo()
        assertEquals(3, n.pageCount)
        assertEquals(listOf(a, b1, c, b2), n.strokes)
        ed.redo()
        assertEquals(listOf(100f, 3150f), ys(n))
        assertEquals(2, n.pageCount)
    }

    @Test fun cannotDeleteOnlyPage() {
        val n = pagedNote(1)
        NoteEditor(n).deletePage(0)
        assertEquals(1, n.pageCount)
    }

    @Test fun pagesIgnoredOnInfiniteCanvas() {
        val n = emptyNote()
        val ed = NoteEditor(n)
        ed.insertPage(0)
        assertEquals(1, n.pageCount)
        assertFalse(ed.canUndo)
    }

    @Test fun setPageFormatGrowsToFitContent() {
        val n = emptyNote()
        n.strokes.add(line(0f, 0f, 10f, 7000f))
        val ed = NoteEditor(n)
        ed.setPageFormat(PageFormat.A4, 10f)
        assertTrue(n.paged)
        assertEquals(10f, n.pxPerMm, 0f)
        assertEquals(3, n.pageCount) // 7000 px / 3050 px
        // prevod px/mm sa už nemení
        ed.setPageFormat(PageFormat.A3, 20f)
        assertEquals(10f, n.pxPerMm, 0f)
    }

    @Test fun pagesRoundTrip() {
        val n = pagedNote(5)
        n.pageFormat = PageFormat(123.5f, 456f)
        n.strokes.add(line(1f, 2f, 3f, 4f))
        val out = ByteArrayOutputStream()
        NoteSerializer.write(n, out)
        val back = NoteSerializer.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(PageFormat(123.5f, 456f), back.pageFormat)
        assertEquals(10f, back.pxPerMm, 0f)
        assertEquals(5, back.pageCount)
        assertEquals(1, back.strokes.size)
    }

    /** Súbor vo formáte verzie 1 (aplikácia 0.2) sa musí otvoriť ako nekonečné plátno. */
    @Test fun readsVersion1() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { d ->
            d.writeInt(NoteSerializer.MAGIC); d.writeInt(1)
            d.writeUTF("old"); d.writeUTF("Stará"); d.writeLong(5L); d.writeLong(6L)
            d.writeInt(Paper.GRID.code)
            d.writeInt(1) // jeden ťah
            d.writeInt(BrushKind.PEN.code); d.writeInt(-16777216); d.writeFloat(3f)
            d.writeInt(2); d.writeFloat(0.01f); d.writeInt(0)
            d.writeInt(StrokeData.STRIDE)
            repeat(StrokeData.STRIDE) { d.writeFloat(it.toFloat()) }
        }
        val n = NoteSerializer.read(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(NoteMeta("old", "Stará", 5L, 6L), n.meta)
        assertEquals(Paper.GRID, n.paper)
        assertTrue(n.pageFormat.isInfinite)
        assertFalse(n.paged)
        assertEquals(1, n.strokes.size)
        assertEquals(1f, n.strokes[0].y(0), 0f)
    }
}

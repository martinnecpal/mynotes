package sk.peropoznamky.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteEditorTest {
    private var time = 5000L
    private var changes = 0
    private fun editor(note: Note = emptyNote()) = NoteEditor(note, clock = { ++time }, onChange = { changes++ })

    @Test fun addUndoRedo() {
        val ed = editor()
        val a = line(0f, 0f, 10f, 0f); val b = line(0f, 50f, 10f, 50f)
        ed.addStroke(a); ed.addStroke(b)
        assertEquals(listOf(a, b), ed.note.strokes)
        ed.undo()
        assertEquals(listOf(a), ed.note.strokes)
        assertTrue(ed.canRedo)
        ed.redo()
        assertEquals(listOf(a, b), ed.note.strokes)
        assertFalse(ed.canRedo)
        assertEquals(time, ed.note.modified)
        assertEquals(4, changes)
    }

    @Test fun newActionClearsRedo() {
        val ed = editor()
        ed.addStroke(line(0f, 0f, 1f, 1f))
        ed.undo()
        ed.addStroke(line(5f, 5f, 6f, 6f))
        assertFalse(ed.canRedo)
    }

    @Test fun eraseGestureIsOneUndoStepAndRestoresOrder() {
        val ed = editor()
        val a = line(0f, 0f, 100f, 0f)
        val b = line(0f, 50f, 100f, 50f)
        val c = line(0f, 100f, 100f, 100f)
        listOf(a, b, c).forEach(ed::addStroke)

        ed.beginErase()
        assertTrue(ed.eraseAt(50f, 0f, 3f))     // zmaže a
        assertFalse(ed.eraseAt(50f, 25f, 3f))   // nič
        assertTrue(ed.eraseAt(50f, 100f, 3f))   // zmaže c
        ed.endErase()
        assertEquals(listOf(b), ed.note.strokes)

        ed.undo()
        assertEquals(listOf(a, b, c), ed.note.strokes)
        ed.redo()
        assertEquals(listOf(b), ed.note.strokes)
        ed.undo(); ed.undo() // druhé späť vráti pridanie c
        assertEquals(listOf(a, b), ed.note.strokes)
    }

    @Test fun eraseWithoutBeginDoesNothing() {
        val ed = editor()
        ed.addStroke(line(0f, 0f, 100f, 0f))
        assertFalse(ed.eraseAt(50f, 0f, 5f))
        assertEquals(1, ed.note.strokes.size)
    }

    @Test fun emptyEraseAddsNoUndoStep() {
        val ed = editor()
        val a = line(0f, 0f, 1f, 1f)
        ed.addStroke(a)
        ed.beginErase(); ed.eraseAt(500f, 500f, 5f); ed.endErase()
        ed.undo()
        assertTrue(ed.note.strokes.isEmpty())
    }

    @Test fun eraseOverlappingStrokesInOneSpot() {
        val ed = editor()
        val a = line(0f, 0f, 100f, 0f)
        val b = line(50f, -50f, 50f, 50f)
        val keep = line(0f, 200f, 10f, 200f)
        listOf(a, keep, b).forEach(ed::addStroke)
        ed.beginErase(); ed.eraseAt(50f, 0f, 2f); ed.endErase()
        assertEquals(listOf(keep), ed.note.strokes)
        ed.undo()
        assertEquals(listOf(a, keep, b), ed.note.strokes)
        assertSame(a, ed.note.strokes[0])
    }

    @Test fun renameAndPaper() {
        val ed = editor()
        ed.rename("  Nákup  ")
        assertEquals("Nákup", ed.note.title)
        ed.rename("   ")
        assertEquals("Nákup", ed.note.title)
        ed.setPaper(Paper.GRID)
        assertEquals(Paper.GRID, ed.note.paper)
        assertFalse(ed.canUndo) // premenovanie ani papier nie sú kroky späť
    }

    @Test fun undoHistoryIsLimited() {
        val ed = editor()
        repeat(NoteEditor.MAX_UNDO + 20) { ed.addStroke(line(it.toFloat(), 0f)) }
        repeat(NoteEditor.MAX_UNDO + 20) { ed.undo() }
        assertEquals(20, ed.note.strokes.size)
    }
}

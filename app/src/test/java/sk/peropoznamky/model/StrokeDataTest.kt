package sk.peropoznamky.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeDataTest {
    @Test fun boundsIncludeHalfOfSize() {
        val s = line(10f, 20f, 110f, 60f, size = 10f)
        assertEquals(Box(5f, 15f, 115f, 65f), s.bounds)
    }

    @Test fun hitsNearSegmentButNotFarAway() {
        val s = line(0f, 0f, 100f, 0f, size = 4f)
        assertTrue(s.hits(50f, 5f, 4f))      // 5 <= 4 + 2
        assertFalse(s.hits(50f, 7f, 4f))     // 7 > 6
        assertFalse(s.hits(200f, 0f, 10f))   // mimo ohraničenia
        assertTrue(s.hits(103f, 0f, 2f))     // za koncom, ale v dosahu
    }

    @Test fun singlePointStroke() {
        val s = line(10f, 10f, size = 2f)
        assertTrue(s.hits(12f, 10f, 1.5f))
        assertFalse(s.hits(14f, 10f, 1.5f))
    }

    @Test fun distanceToDegenerateSegment() {
        assertEquals(5f, StrokeData.distToSegment(3f, 4f, 0f, 0f, 0f, 0f), 1e-5f)
    }
}

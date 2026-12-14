package sk.peropoznamky

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import sk.peropoznamky.model.Box
import sk.peropoznamky.model.Note
import sk.peropoznamky.model.Paper
import kotlin.math.ceil
import kotlin.math.floor

/** Kreslí papier a ťahy; spoločné pre obrazovku aj export. */
class PaperPainter(private val density: Float) {
    val renderer: CanvasStrokeRenderer = CanvasStrokeRenderer.create()
    val spacing = 36f * density

    private val linePaint = Paint().apply {
        color = Color.rgb(0xC9, 0xD6, 0xEA)
        strokeWidth = 0f // vlasová čiara, rovnako tenká pri každom priblížení
        isAntiAlias = false
    }

    /**
     * @param worldToScreen transformácia zo svetových súradníc na plátno
     * @param visible viditeľná oblasť vo svetových súradniciach
     */
    fun draw(c: Canvas, note: Note, worldToScreen: Matrix, visible: RectF, withPaper: Boolean = true) {
        c.drawColor(Color.WHITE)
        if (withPaper) drawPaper(c, note.paper, worldToScreen, visible)
        val vis = Box(visible.left, visible.top, visible.right, visible.bottom)
        c.save()
        c.concat(worldToScreen)
        for (s in note.strokes) {
            if (!s.bounds.intersects(vis)) continue
            val ink = InkBridge.inkOf(s) ?: continue
            renderer.draw(c, ink, worldToScreen)
        }
        c.restore()
    }

    private fun drawPaper(c: Canvas, paper: Paper, m: Matrix, v: RectF) {
        if (paper == Paper.BLANK) return
        val p = FloatArray(4)
        // vodorovné čiary
        var y = floor(v.top / spacing) * spacing
        val yEnd = ceil(v.bottom / spacing) * spacing
        while (y <= yEnd) {
            p[0] = v.left; p[1] = y; p[2] = v.right; p[3] = y
            m.mapPoints(p)
            c.drawLine(p[0], p[1], p[2], p[3], linePaint)
            y += spacing
        }
        if (paper == Paper.GRID) {
            var x = floor(v.left / spacing) * spacing
            val xEnd = ceil(v.right / spacing) * spacing
            while (x <= xEnd) {
                p[0] = x; p[1] = v.top; p[2] = x; p[3] = v.bottom
                m.mapPoints(p)
                c.drawLine(p[0], p[1], p[2], p[3], linePaint)
                x += spacing
            }
        }
    }
}

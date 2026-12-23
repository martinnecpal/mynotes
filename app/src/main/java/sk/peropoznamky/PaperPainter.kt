package sk.peropoznamky

import android.content.res.Resources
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

/** Pozadie strán poznámky s PDF. */
interface PageBackground {
    /** Nakreslí stranu PDF [pdfPage] na stranu poznámky [page]; [m] = svet -> plátno. */
    fun drawPage(c: Canvas, note: Note, page: Int, pdfPage: Int, m: Matrix)
}

/** Kreslí papier a ťahy; spoločné pre obrazovku aj export. */
class PaperPainter(private val density: Float) {
    val renderer: CanvasStrokeRenderer = CanvasStrokeRenderer.create(forcePathRendering)
    val spacing = 36f * density

    private val linePaint = Paint().apply {
        color = Color.rgb(0xC9, 0xD6, 0xEA)
        strokeWidth = 0f // vlasová čiara, rovnako tenká pri každom priblížení
        isAntiAlias = false
    }

    private val pagePaint = Paint().apply { color = Color.WHITE }
    private val pageBorder = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 0f
        color = Color.rgb(0xB8, 0xBC, 0xC4)
    }

    /**
     * @param worldToScreen transformácia zo svetových súradníc na plátno
     * @param visible viditeľná oblasť vo svetových súradniciach
     * @param desk farba plochy medzi stranami (pri poznámke so stranami)
     */
    fun draw(
        c: Canvas,
        note: Note,
        worldToScreen: Matrix,
        visible: RectF,
        withPaper: Boolean = true,
        desk: Int = DESK,
        background: PageBackground? = null,
    ) {
        if (note.paged) {
            c.drawColor(desk)
            drawPages(c, note, worldToScreen, visible, withPaper, desk != Color.WHITE, background)
        } else {
            c.drawColor(Color.WHITE)
            if (withPaper) drawPaper(c, note.paper, worldToScreen, visible, 0f, 0f)
        }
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

    private fun drawPages(c: Canvas, note: Note, m: Matrix, v: RectF, withPaper: Boolean, border: Boolean, background: PageBackground?) {
        val first = note.pageAt(v.top)
        val last = note.pageAt(v.bottom)
        val r = RectF()
        val pv = RectF()
        for (i in first..last) {
            val b = note.pageBox(i)
            r.set(b.minX, b.minY, b.maxX, b.maxY)
            if (!pv.setIntersect(r, v)) continue
            m.mapRect(r)
            c.drawRect(r, pagePaint)
            val pdfPage = note.pdfPageOf(i)
            if (pdfPage != Note.NO_PDF_PAGE) {
                c.save()
                c.clipRect(r)
                background?.drawPage(c, note, i, pdfPage, m)
                c.restore()
            } else if (withPaper) {
                c.save()
                c.clipRect(r)
                drawPaper(c, note.paper, m, pv, b.minX, b.minY)
                c.restore()
            }
            if (border) c.drawRect(r, pageBorder)
        }
    }

    /** Linajky/štvorčeky v oblasti [v]; čiary sú v násobkoch rozostupu od bodu (ox, oy). */
    private fun drawPaper(c: Canvas, paper: Paper, m: Matrix, v: RectF, ox: Float, oy: Float) {
        if (paper == Paper.BLANK) return
        val p = FloatArray(4)
        // vodorovné čiary
        var y = oy + floor((v.top - oy) / spacing) * spacing
        val yEnd = oy + ceil((v.bottom - oy) / spacing) * spacing
        while (y <= yEnd) {
            p[0] = v.left; p[1] = y; p[2] = v.right; p[3] = y
            m.mapPoints(p)
            c.drawLine(p[0], p[1], p[2], p[3], linePaint)
            y += spacing
        }
        if (paper == Paper.GRID) {
            var x = ox + floor((v.left - ox) / spacing) * spacing
            val xEnd = ox + ceil((v.right - ox) / spacing) * spacing
            while (x <= xEnd) {
                p[0] = x; p[1] = v.top; p[2] = x; p[3] = v.bottom
                m.mapPoints(p)
                c.drawLine(p[0], p[1], p[2], p[3], linePaint)
                x += spacing
            }
        }
    }

    companion object {
        /** Plocha pod stranami. */
        val DESK = Color.rgb(0xE4, 0xE6, 0xEA)

        /**
         * Na telefónoch kreslíme ťahy cez Path namiesto Mesh: GPU niektorých telefónov
         * dekódujú zhustené súradnice vrcholov nepresne a ťahy sa roztiahnu na zvislé „ostne“
         * až po okraj ohraničenia ťahu. Na tablete Mesh funguje a je rýchlejší.
         */
        val forcePathRendering: Boolean by lazy {
            Resources.getSystem().configuration.smallestScreenWidthDp < 600
        }
    }
}

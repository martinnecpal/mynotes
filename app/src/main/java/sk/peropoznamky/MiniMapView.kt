package sk.peropoznamky

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import sk.peropoznamky.model.Note
import kotlin.math.max
import kotlin.math.min

/**
 * Náhľad celej poznámky s obdĺžnikom práve viditeľnej časti.
 * Ťuknutím alebo ťahaním sa plátno presunie na dané miesto.
 */
@SuppressLint("ViewConstructor")
class MiniMapView(context: Context) : View(context), PdfViewer {
    private val density = resources.displayMetrics.density
    private val painter = PaperPainter(density)
    private val pdfBackground = PdfThumbBackground(this)

    /** Kam posunúť plátno (svetové súradnice stredu). */
    var onNavigate: ((Float, Float) -> Unit)? = null

    private var note: Note? = null
    private var revision = -1
    private val viewport = RectF()

    /** Zobrazená oblasť sveta a jej mapovanie na tento view. */
    private val area = RectF()
    private val worldToMap = Matrix()
    private val mapToWorld = Matrix()

    private var dragging = false
    private var cache: Bitmap? = null
    private var cacheValid = false

    private val frameFill = Paint().apply { color = Color.argb(40, 30, 90, 200) }
    private val frameStroke = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.rgb(30, 90, 200)
        isAntiAlias = true
    }
    private val border = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.rgb(200, 200, 200)
    }

    fun setNote(n: Note?, rev: Int) {
        if (n !== note || rev != revision) {
            note = n
            revision = rev
            cacheValid = false
            invalidate()
        }
    }

    private val redraw = Runnable {
        cacheValid = false
        invalidate()
    }

    /** Miniatúry strán prichádzajú po jednej; prekreslí sa naraz. */
    override fun onPdfReady() {
        removeCallbacks(redraw)
        postDelayed(redraw, 100)
    }

    fun setViewport(r: RectF) {
        viewport.set(r)
        // Ak obdĺžnik vybehne mimo zobrazenej oblasti, oblasť sa prepočíta.
        if (!dragging && !area.contains(viewport)) cacheValid = false
        invalidate()
    }

    private fun computeArea() {
        val b = note?.contentBounds()
        val r = RectF(viewport)
        if (b != null) r.union(b.minX, b.minY, b.maxX, b.maxY)
        note?.pagesBounds()?.let { r.union(it.minX, it.minY, it.maxX, it.maxY) }
        if (r.isEmpty) r.set(0f, 0f, 1000f, 1000f)
        // trochu miesta okolo, aby sa oblasť neprepočítavala pri každom pohybe
        val padX = r.width() * 0.15f
        val padY = r.height() * 0.15f
        r.inset(-padX, -padY)
        // zachovať pomer strán view
        val vw = width.toFloat(); val vh = height.toFloat()
        val scale = min(vw / r.width(), vh / r.height())
        val w = vw / scale; val h = vh / scale
        area.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
        worldToMap.setScale(scale, scale)
        worldToMap.preTranslate(-area.left, -area.top)
        worldToMap.invert(mapToWorld)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cache?.recycle()
        cache = if (w > 0 && h > 0) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) else null
        cacheValid = false
    }

    override fun onDraw(c: Canvas) {
        val bmp = cache ?: return
        val n = note
        if (!cacheValid) {
            computeArea()
            val bc = Canvas(bmp)
            if (n != null) painter.draw(bc, n, worldToMap, area, withPaper = false, background = pdfBackground) else bc.drawColor(Color.WHITE)
            cacheValid = true
        }
        c.drawBitmap(bmp, 0f, 0f, null)
        if (!viewport.isEmpty) {
            val r = RectF(viewport)
            worldToMap.mapRect(r)
            // aspoň malý obdĺžnik, aby bol vidieť aj pri veľkom oddialení
            val minSide = 6f * density
            if (r.width() < minSide) r.inset((r.width() - minSide) / 2, 0f)
            if (r.height() < minSide) r.inset(0f, (r.height() - minSide) / 2)
            c.drawRect(r, frameFill)
            c.drawRect(r, frameStroke)
        }
        c.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, border)
    }

    private val pt = FloatArray(2)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (!area.contains(viewport)) { cacheValid = false; invalidate() }
            }
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                pt[0] = max(0f, min(width.toFloat(), e.x)); pt[1] = max(0f, min(height.toFloat(), e.y))
                mapToWorld.mapPoints(pt)
                onNavigate?.invoke(pt[0], pt[1])
            }
        }
        return true
    }
}

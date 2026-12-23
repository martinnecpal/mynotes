package sk.peropoznamky

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.animation.ValueAnimator
import android.graphics.RectF
import android.view.animation.DecelerateInterpolator
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import sk.peropoznamky.model.BrushKind
import sk.peropoznamky.model.NoteEditor
import kotlin.math.hypot

/** Aktuálny nástroj. */
enum class Tool { PEN, HIGHLIGHTER, ERASER }

data class ToolSettings(
    val tool: Tool = Tool.PEN,
    val penColor: Int = 0xFF1A1A1A.toInt(),
    val highlighterColor: Int = 0x80FFE600.toInt(),
    /** Hrúbka v dp. */
    val penSizeDp: Float = 2.5f,
    val highlighterSizeDp: Float = 18f,
    val eraserSizeDp: Float = 12f,
    /** Ak je zapnuté, prst kreslí (jedným prstom); inak prst len posúva a zväčšuje. */
    val fingerDraws: Boolean = false,
)

/**
 * Plátno poznámky: spodná vrstva kreslí papier a hotové ťahy, horná
 * InProgressStrokesView kreslí rozpísaný ťah s nízkym oneskorením.
 *
 * Pero (S Pen) kreslí, prst posúva (1 prst) a zväčšuje (2 prsty).
 * Tlačidlo na pere alebo gumový koniec pera = guma.
 */
@SuppressLint("ViewConstructor")
class NoteCanvasView(context: Context) : FrameLayout(context), PdfViewer {
    private val density = resources.displayMetrics.density
    private val painter = PaperPainter(density)
    private val pdfBackground = PdfScreenBackground(this)

    /** Svet -> obrazovka. */
    private val viewMatrix = Matrix()
    private val inverse = Matrix()

    var editor: NoteEditor? = null
        set(value) {
            if (field === value) return
            cancelEverything()
            // Novšia verzia tej istej poznámky zo synchronizácie: pohľad ostane na mieste.
            val sameNote = value != null && field?.note?.id == value.note.id
            field = value
            if (sameNote) {
                layer.invalidate()
                return
            }
            animator?.cancel()
            viewMatrix.reset()
            initialViewPending = true
            applyInitialView()
            layer.invalidate()
        }

    /** Po otvorení poznámky so stranami sa zobrazí prvá strana na šírku plátna (keď už je známa veľkosť). */
    private var initialViewPending = false

    private fun applyInitialView() {
        if (!initialViewPending || width == 0 || height == 0) return
        initialViewPending = false
        if (editor?.note?.paged == true) fitPageWidth(0, animate = false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyInitialView()
    }

    var settings = ToolSettings()

    /** Volá sa, keď sa zmení viditeľná oblasť (vo svetových súradniciach). */
    val viewportListeners = mutableListOf<(RectF) -> Unit>()
    private val lastViewport = RectF()
    val currentViewport: RectF get() = RectF(lastViewport)
    private var animator: ValueAnimator? = null

    private val layer = object : View(context) {
        private val visible = RectF()
        override fun onDraw(canvas: Canvas) {
            val note = editor?.note
            if (note == null) {
                canvas.drawColor(Color.WHITE)
                return
            }
            visible.set(0f, 0f, width.toFloat(), height.toFloat())
            viewMatrix.invert(inverse)
            inverse.mapRect(visible)
            painter.draw(canvas, note, viewMatrix, visible, background = pdfBackground)
            pdfBackground.sharpen(note, viewMatrix, visible, width, height)
            drawEraserCursor(canvas)
            if (visible != lastViewport) {
                lastViewport.set(visible)
                val copy = RectF(visible)
                viewportListeners.forEach { it(copy) }
            }
        }
    }

    private val inProgress = InProgressStrokesView(context)

    // --- stav kreslenia ---
    private var drawPointerId = -1
    private var drawStrokeId: InProgressStrokeId? = null
    private var drawIsPen = false
    private var erasing = false
    private var lastEraseX = 0f
    private var lastEraseY = 0f
    private val strokeKinds = HashMap<InProgressStrokeId, Pair<BrushKind, NoteEditor>>()

    /** Či sa práve kreslí alebo sa dokončuje ťah. */
    val isDrawing: Boolean get() = drawPointerId != -1 || strokeKinds.isNotEmpty()

    // --- stav posúvania/zväčšovania prstami ---
    private val panPointers = LinkedHashSet<Int>()
    private var gestureValid = false
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastSpan = 0f

    // kurzor gumy
    private var eraserCursorX = Float.NaN
    private var eraserCursorY = Float.NaN
    private val eraserPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.argb(160, 90, 90, 90)
        isAntiAlias = true
    }

    init {
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(inProgress, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        inProgress.eagerInit()
        inProgress.addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                for ((id, stroke) in strokes) {
                    // Ťah patrí poznámke, v ktorej sa začal (aj keby sa medzitým prepla).
                    val (kind, ed) = strokeKinds.remove(id) ?: continue
                    if (stroke.inputs.size > 0) ed.addStroke(InkBridge.toData(stroke, kind))
                }
                layer.invalidate()
                inProgress.removeFinishedStrokes(strokes.keys)
            }
        })
    }

    /** Volá sa pri každej zmene modelu (späť, znova, iný papier...). */
    fun refresh() = layer.invalidate()

    override fun onPdfReady() = layer.invalidate()

    private fun drawEraserCursor(c: Canvas) {
        if (eraserCursorX.isNaN()) return
        c.drawCircle(eraserCursorX, eraserCursorY, settings.eraserSizeDp * density, eraserPaint)
    }

    private fun currentBrush(): Pair<BrushKind, androidx.ink.brush.Brush> {
        val s = settings
        return if (s.tool == Tool.HIGHLIGHTER) {
            BrushKind.HIGHLIGHTER to InkBridge.brush(BrushKind.HIGHLIGHTER, s.highlighterColor, s.highlighterSizeDp * density)
        } else {
            BrushKind.PEN to InkBridge.brush(BrushKind.PEN, s.penColor, s.penSizeDp * density)
        }
    }

    private fun wantsErase(ev: MotionEvent, idx: Int): Boolean =
        settings.tool == Tool.ERASER ||
            ev.getToolType(idx) == MotionEvent.TOOL_TYPE_ERASER ||
            (ev.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val ed = editor ?: return true
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) animator?.cancel()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(ev, ed)
            MotionEvent.ACTION_MOVE -> onMove(ev, ed)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> onPointerUp(ev, ed)
            MotionEvent.ACTION_CANCEL -> cancelEverything()
        }
        return true
    }

    private fun onPointerDown(ev: MotionEvent, ed: NoteEditor) {
        val idx = ev.actionIndex
        val pid = ev.getPointerId(idx)
        val type = ev.getToolType(idx)
        val isPen = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        val isFinger = type == MotionEvent.TOOL_TYPE_FINGER

        if (isPen) {
            if (drawPointerId != -1 && !drawIsPen) cancelDrawing() // pero má prednosť pred kreslením prstom
            if (drawPointerId == -1) {
                panPointers.clear() // dlaň/prsty počas písania ignorujeme
                gestureValid = false
                beginDrawing(ev, idx, pid, isPen = true, ed)
            }
            return
        }

        if (isFinger) {
            // Kým kreslí pero, prsty (dlaň) ignorujeme úplne.
            if (drawPointerId != -1 && drawIsPen) return
            if (drawPointerId != -1 && !drawIsPen) {
                // Druhý prst počas kreslenia prstom: zrušiť ťah a prejsť na posúvanie.
                val first = drawPointerId
                cancelDrawing()
                panPointers.add(first)
            }
            if (settings.fingerDraws && panPointers.isEmpty() && ev.pointerCount == 1) {
                beginDrawing(ev, idx, pid, isPen = false, ed)
            } else {
                panPointers.add(pid)
                gestureValid = false
            }
        }
    }

    private fun beginDrawing(ev: MotionEvent, idx: Int, pid: Int, isPen: Boolean, ed: NoteEditor) {
        drawPointerId = pid
        drawIsPen = isPen
        requestUnbufferedDispatch(ev)
        if (wantsErase(ev, idx)) {
            erasing = true
            ed.beginErase()
            val (wx, wy) = toWorld(ev.getX(idx), ev.getY(idx))
            lastEraseX = wx; lastEraseY = wy
            eraseAt(ed, wx, wy)
            eraserCursorX = ev.getX(idx); eraserCursorY = ev.getY(idx)
            layer.invalidate()
        } else {
            erasing = false
            val (kind, brush) = currentBrush()
            viewMatrix.invert(inverse)
            val id = inProgress.startStroke(ev, pid, brush, Matrix(inverse), Matrix())
            strokeKinds[id] = kind to ed
            drawStrokeId = id
        }
    }

    private fun onMove(ev: MotionEvent, ed: NoteEditor) {
        if (drawPointerId != -1) {
            val idx = ev.findPointerIndex(drawPointerId)
            if (idx >= 0) {
                if (erasing) {
                    for (h in 0 until ev.historySize) {
                        val (wx, wy) = toWorld(ev.getHistoricalX(idx, h), ev.getHistoricalY(idx, h))
                        eraseLine(ed, wx, wy)
                    }
                    val (wx, wy) = toWorld(ev.getX(idx), ev.getY(idx))
                    eraseLine(ed, wx, wy)
                    eraserCursorX = ev.getX(idx); eraserCursorY = ev.getY(idx)
                    layer.invalidate()
                } else {
                    drawStrokeId?.let { inProgress.addToStroke(ev, drawPointerId, it, null) }
                }
            }
        }
        if (panPointers.isNotEmpty()) handlePan(ev)
    }

    private fun onPointerUp(ev: MotionEvent, ed: NoteEditor) {
        val idx = ev.actionIndex
        val pid = ev.getPointerId(idx)
        if (pid == drawPointerId) {
            if (erasing) {
                ed.endErase()
                erasing = false
                eraserCursorX = Float.NaN
                layer.invalidate()
            } else {
                drawStrokeId?.let { inProgress.finishStroke(ev, pid, it) }
            }
            drawStrokeId = null
            drawPointerId = -1
        }
        if (panPointers.remove(pid)) gestureValid = false
    }

    private fun cancelDrawing() {
        drawStrokeId?.let { id ->
            strokeKinds.remove(id)
            inProgress.cancelUnfinishedStrokes()
        }
        if (erasing) editor?.endErase()
        erasing = false
        eraserCursorX = Float.NaN
        drawStrokeId = null
        drawPointerId = -1
    }

    private fun cancelEverything() {
        cancelDrawing()
        panPointers.clear()
        gestureValid = false
        layer.invalidate()
    }

    // --- guma ---

    private fun eraseRadiusWorld(): Float = settings.eraserSizeDp * density / currentScale()

    private fun eraseAt(ed: NoteEditor, wx: Float, wy: Float) {
        ed.eraseAt(wx, wy, eraseRadiusWorld())
    }

    /** Zmaže pozdĺž úsečky od posledného bodu, aby rýchly pohyb nič nepreskočil. */
    private fun eraseLine(ed: NoteEditor, wx: Float, wy: Float) {
        val r = eraseRadiusWorld()
        val dist = hypot(wx - lastEraseX, wy - lastEraseY)
        val steps = (dist / (r * 0.5f)).toInt().coerceIn(1, 200)
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            ed.eraseAt(lastEraseX + (wx - lastEraseX) * t, lastEraseY + (wy - lastEraseY) * t, r)
        }
        lastEraseX = wx; lastEraseY = wy
    }

    // --- posúvanie a zväčšovanie ---

    private fun handlePan(ev: MotionEvent) {
        var sx = 0f; var sy = 0f; var n = 0
        for (pid in panPointers) {
            val i = ev.findPointerIndex(pid)
            if (i < 0) continue
            sx += ev.getX(i); sy += ev.getY(i); n++
        }
        if (n == 0) return
        val cx = sx / n; val cy = sy / n
        var span = 0f
        if (n >= 2) {
            for (pid in panPointers) {
                val i = ev.findPointerIndex(pid)
                if (i < 0) continue
                span += hypot(ev.getX(i) - cx, ev.getY(i) - cy)
            }
            span /= n
        }
        if (gestureValid) {
            viewMatrix.postTranslate(cx - lastCx, cy - lastCy)
            if (n >= 2 && lastSpan > 10f && span > 10f) {
                val cur = currentScale()
                val f = (span / lastSpan).coerceIn(MIN_SCALE / cur, MAX_SCALE / cur)
                viewMatrix.postScale(f, f, cx, cy)
            }
            layer.invalidate()
        }
        lastCx = cx; lastCy = cy; lastSpan = span
        gestureValid = true
    }

    private val tmpValues = FloatArray(9)
    private fun currentScale(): Float {
        viewMatrix.getValues(tmpValues)
        return tmpValues[Matrix.MSCALE_X]
    }

    private val tmpPt = FloatArray(2)
    private fun toWorld(x: Float, y: Float): Pair<Float, Float> {
        viewMatrix.invert(inverse)
        tmpPt[0] = x; tmpPt[1] = y
        inverse.mapPoints(tmpPt)
        return tmpPt[0] to tmpPt[1]
    }

    /** 100 % a ľavý horný roh papiera (pri stranách začiatok aktuálnej strany). */
    fun resetZoom() {
        val note = editor?.note
        if (note?.paged == true) {
            showPage(currentPage(), 1f)
        } else {
            animateTo(Matrix())
        }
    }

    /** Strana v strede obrazovky. */
    fun currentPage(): Int {
        val note = editor?.note ?: return 0
        val c = toWorld(width / 2f, height / 2f)
        return note.pageAt(c.second)
    }

    /**
     * Zobrazí stranu [page] pri priblížení [scale]: vodorovne v strede (alebo od ľavého okraja,
     * ak je širšia ako plátno), hore s malým okrajom.
     */
    fun showPage(page: Int, scale: Float = currentScale(), animate: Boolean = true) {
        val note = editor?.note ?: return
        if (!note.paged) return
        val b = note.pageBox(page.coerceIn(0, note.pageCount - 1))
        val s = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        val margin = 16f * density
        val tx = if (b.width * s + 2 * margin <= width) (width - b.width * s) / 2 - b.minX * s else margin - b.minX * s
        val ty = margin - b.minY * s
        val m = Matrix().apply { setScale(s, s); postTranslate(tx, ty) }
        if (animate) animateTo(m) else {
            animator?.cancel()
            viewMatrix.set(m)
            layer.invalidate()
        }
    }

    /** Strana [page] na celú šírku plátna. */
    fun fitPageWidth(page: Int, animate: Boolean = true) {
        val note = editor?.note ?: return
        if (!note.paged || width == 0) return
        val margin = 16f * density
        showPage(page, (width - 2 * margin) / note.pageWidth, animate)
    }

    /** Priblíži/oddiali tak, aby bolo vidieť všetko, čo je napísané (pri stranách celú aktuálnu stranu). */
    fun fitToContent() {
        val note = editor?.note
        val b = if (note?.paged == true) note.pageBox(currentPage()) else note?.contentBounds()
        if (b == null || width == 0 || height == 0) {
            resetZoom()
            return
        }
        val margin = 24f * density
        val availW = (width - 2 * margin).coerceAtLeast(1f)
        val availH = (height - 2 * margin).coerceAtLeast(1f)
        val scale = minOf(availW / b.width.coerceAtLeast(1f), availH / b.height.coerceAtLeast(1f))
            .coerceIn(MIN_SCALE, MAX_SCALE)
        val cx = (b.minX + b.maxX) / 2
        val cy = (b.minY + b.maxY) / 2
        animateTo(Matrix().apply {
            setScale(scale, scale)
            postTranslate(width / 2f - cx * scale, height / 2f - cy * scale)
        })
    }

    /** Posunie pohľad tak, aby bol bod sveta v strede (priblíženie ostane). */
    fun centerOn(wx: Float, wy: Float, animate: Boolean = false) {
        val s = currentScale()
        val m = Matrix().apply {
            setScale(s, s)
            postTranslate(width / 2f - wx * s, height / 2f - wy * s)
        }
        if (animate) animateTo(m) else {
            animator?.cancel()
            viewMatrix.set(m)
            layer.invalidate()
        }
    }

    private fun animateTo(target: Matrix) {
        animator?.cancel()
        val from = FloatArray(9).also { viewMatrix.getValues(it) }
        val to = FloatArray(9).also { target.getValues(it) }
        val cur = FloatArray(9)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                for (i in 0 until 9) cur[i] = from[i] + (to[i] - from[i]) * t
                viewMatrix.setValues(cur)
                layer.invalidate()
            }
            start()
        }
    }

    companion object {
        const val MIN_SCALE = 0.4f
        const val MAX_SCALE = 5f
    }
}

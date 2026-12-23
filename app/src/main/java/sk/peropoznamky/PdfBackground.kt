package sk.peropoznamky

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import android.view.View
import sk.peropoznamky.model.Box
import sk.peropoznamky.model.Note
import sk.peropoznamky.model.NotePdf
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/** View, ktorý kreslí strany PDF a po dokreslení ďalšej sa má obnoviť. */
interface PdfViewer {
    fun onPdfReady()
}

/**
 * Obrázky strán jedného PDF. Kreslia sa vo vedľajšom vlákne; kým nie sú hotové, [page] vráti null
 * a po dokončení sa ozve [PdfViewer]. Okrem kreslenia sa volá iba z hlavného vlákna.
 */
class PdfSource private constructor(private val pdf: NotePdf, context: Context) {
    private val tmpDir = context.applicationContext.cacheDir
    private val main = Handler(Looper.getMainLooper())
    private val viewers = Collections.newSetFromMap(WeakHashMap<PdfViewer, Boolean>())
    private val cache = object : LruCache<Long, Bitmap>(CACHE_KB) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount / 1024 + 1
    }
    /** Objednané obrázky; neúspešné tu ostanú, aby sa neskúšali donekonečna. */
    private val requested = HashSet<Long>()
    @Volatile private var closed = false
    private var doc: PdfDoc? = null // iba vlákno kreslenia

    private class Job(val priority: Int, val run: () -> Unit) : Runnable, Comparable<Job> {
        private val order = counter.getAndIncrement()
        override fun run() = run.invoke()
        override fun compareTo(other: Job) = compareValuesBy(this, other, { it.priority }, { it.order })
    }

    private val worker = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, PriorityBlockingQueue<Runnable>()).apply {
        allowCoreThreadTimeOut(true)
    }

    /** Celá strana s dlhšou stranou [side] px, alebo null, kým sa nenakreslí. */
    fun page(page: Int, side: Int, priority: Int, viewer: PdfViewer): Bitmap? {
        viewers.add(viewer)
        val key = page.toLong() shl 32 or side.toLong()
        cache.get(key)?.let { return it }
        if (requested.add(key)) {
            submit(priority, { it.render(page, side) }) { bmp ->
                requested.remove(key)
                cache.put(key, bmp)
                viewers.toList().forEach { it.onPdfReady() }
            }
        }
        return null
    }

    /** Vykoná [work] vo vlákne kreslenia a výsledok (ak nie je null) odovzdá hlavnému vláknu. */
    fun <T : Any> submit(priority: Int, work: (PdfDoc) -> T?, done: (T) -> Unit) {
        if (closed) return
        worker.execute(Job(priority) {
            if (closed) return@Job
            try {
                val d = doc ?: PdfDoc(pdf.bytes, tmpDir).also { doc = it }
                val result = work(d)
                if (result != null) main.post { if (!closed) done(result) }
            } catch (e: Exception) {
                Log.w(TAG, "Stranu PDF sa nepodarilo nakresliť", e)
            }
        })
    }

    private fun close() {
        if (closed) return
        closed = true
        cache.evictAll()
        worker.execute(Job(LAST) { doc?.close(); doc = null })
        worker.shutdown() // zaradené úlohy sa ešte dokončia
    }

    companion object {
        const val SHARP = 0
        const val BASE = 1
        const val THUMB = 2
        private const val LAST = 3
        private const val TAG = "PdfSource"
        private const val CACHE_KB = 96 * 1024
        private val counter = AtomicLong()

        fun of(pdf: NotePdf, context: Context): PdfSource =
            pdf.renderCache as? PdfSource ?: PdfSource(pdf, context).also { pdf.renderCache = it }

        /** Uvoľní PDF zatvorenej poznámky. */
        fun close(pdf: NotePdf?) {
            (pdf?.renderCache as? PdfSource)?.close()
        }
    }
}

private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
private val whitePaint = Paint().apply { color = Color.WHITE }

private fun Box.toRect(m: Matrix) = RectF(minX, minY, maxX, maxY).also { m.mapRect(it) }

private fun drawWhole(c: Canvas, note: Note, page: Int, bmp: Bitmap, m: Matrix) =
    c.drawBitmap(bmp, null, note.pdfBox(page, bmp.width.toFloat(), bmp.height.toFloat()).toRect(m), bitmapPaint)

private fun Matrix.scale(): Float = FloatArray(9).also { getValues(it) }[Matrix.MSCALE_X]

/** Miniatúry pre náhľad poznámky. */
class PdfThumbBackground<V>(private val view: V) : PageBackground where V : View, V : PdfViewer {
    override fun drawPage(c: Canvas, note: Note, page: Int, pdfPage: Int, m: Matrix) {
        val source = PdfSource.of(note.pdf ?: return, view.context)
        val wanted = max(note.pageWidth, note.pageHeight) * m.scale()
        // Iba niekoľko pevných veľkostí, aby sa pri malej zmene mierky nekreslili znova.
        var side = 32
        while (side < wanted && side < 512) side *= 2
        source.page(pdfPage, side, PdfSource.THUMB, view)?.let { drawWhole(c, note, page, it, m) }
    }
}

/**
 * Pozadie na plátne: počas pohybu celé strany v základnom rozlíšení, po zastavení
 * sa viditeľná časť dokreslí presne v rozlíšení obrazovky.
 */
class PdfScreenBackground<V>(private val view: V) : PageBackground where V : View, V : PdfViewer {
    /** Čo má byť na ostrom obrázku. */
    private data class Target(val note: Note, val pdfPages: List<Int>, val area: RectF, val scale: Float)
    private class Sharp(val target: Target, val bitmap: Bitmap)

    private var sharp: Sharp? = null
    @Volatile private var wanted: Target? = null
    private var pending: Runnable? = null

    override fun drawPage(c: Canvas, note: Note, page: Int, pdfPage: Int, m: Matrix) {
        val source = PdfSource.of(note.pdf ?: return, view.context)
        val s = sharp?.takeIf { it.target.note === note && it.target.pdfPages == note.pdfPages }
        val scale = m.scale()
        val baseScale = BASE_SIDE / max(note.pageWidth, note.pageHeight)
        source.page(pdfPage, BASE_SIDE, PdfSource.BASE, view)?.let { drawWhole(c, note, page, it, m) }
        if (s != null && (s.target.scale >= scale || s.target.scale >= baseScale)) {
            val r = RectF(s.target.area).also { m.mapRect(it) }
            c.drawBitmap(s.bitmap, null, r, bitmapPaint)
        }
    }

    /** Volá sa po každom kreslení; ak sa pohľad zmenil, objedná ostrý obrázok, keď sa zastaví. */
    fun sharpen(note: Note, m: Matrix, visible: RectF, width: Int, height: Int) {
        val pdf = note.pdf
        if (pdf == null) {
            cancel()
            sharp = null
            return
        }
        val t = Target(note, note.pdfPages, RectF(visible), m.scale())
        if (t == wanted) return
        cancel()
        wanted = t
        val pages = (note.pageAt(visible.top)..note.pageAt(visible.bottom))
            .map { it to note.pdfPageOf(it) }.filter { it.second != Note.NO_PDF_PAGE }
        if (pages.isEmpty() || width <= 0 || height <= 0) return
        val matrix = Matrix(m)
        pending = Runnable {
            PdfSource.of(pdf, view.context).submit(
                PdfSource.SHARP,
                { doc -> if (wanted == t) render(doc, note, pages, matrix, width, height) else null },
            ) { bmp ->
                if (wanted == t) {
                    sharp = Sharp(t, bmp)
                    view.onPdfReady()
                }
            }
        }.also { view.postDelayed(it, SETTLE_MS) }
    }

    private fun cancel() {
        pending?.let(view::removeCallbacks)
        pending = null
        wanted = null
    }

    private fun render(doc: PdfDoc, note: Note, pages: List<Pair<Int, Int>>, m: Matrix, width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        for ((page, pdfPage) in pages) {
            doc.renderInto(bmp, pdfPage) { w, h ->
                val box = note.pdfBox(page, w.toFloat(), h.toFloat())
                val k = box.width / w
                val place = Matrix().apply { setScale(k, k); postTranslate(box.minX, box.minY); postConcat(m) }
                val clip = Rect().also { box.toRect(m).roundOut(it) }
                if (!clip.intersect(0, 0, width, height)) clip.setEmpty()
                canvas.drawRect(clip, whitePaint) // aby spod písma nepresvital rozmazaný základ
                place to clip
            }
        }
        return bmp
    }

    private companion object {
        const val BASE_SIDE = 1024
        const val SETTLE_MS = 120L
    }
}

/** Pozadie pri exporte: kreslí hneď, [scale] px obrázka na jeden svetový px. */
class PdfExportBackground(private val doc: PdfDoc, private val scale: Float) : PageBackground {
    override fun drawPage(c: Canvas, note: Note, page: Int, pdfPage: Int, m: Matrix) {
        val (w, h) = doc.size(pdfPage)
        val box = note.pdfBox(page, w.toFloat(), h.toFloat())
        val side = (max(box.width, box.height) * scale).toInt().coerceAtLeast(1)
        drawWhole(c, note, page, doc.render(pdfPage, side), m)
    }
}

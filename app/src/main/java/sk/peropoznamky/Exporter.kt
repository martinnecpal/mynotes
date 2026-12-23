package sk.peropoznamky

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import sk.peropoznamky.model.Note
import java.io.File
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object Exporter {
    /** Oblasť s obsahom (+ okraj) vo svetových súradniciach, alebo null pre prázdnu poznámku. */
    private fun area(note: Note, margin: Float): RectF? {
        val b = note.contentBounds() ?: return null
        // Začneme od ľavého horného rohu papiera, ak je obsah blízko, aby export vyzeral ako strana.
        val left = min(0f, b.minX - margin)
        val top = min(0f, b.minY - margin)
        return RectF(left, top, b.maxX + margin, b.maxY + margin)
    }

    /** PNG s celým obsahom (pri stranách všetky strany pod sebou). Vráti false pre prázdnu poznámku. */
    fun writePng(note: Note, out: OutputStream, density: Float, tmpDir: File): Boolean {
        val a = if (note.paged) {
            val b = note.pagesBounds()!!
            val g = note.pageGap
            RectF(b.minX - g, b.minY - g, b.maxX + g, b.maxY + g)
        } else area(note, 24f * density) ?: return false
        val maxSide = 8000f
        val scale = min(1f, maxSide / max(a.width(), a.height()))
        val w = ceil(a.width() * scale).toInt().coerceAtLeast(1)
        val h = ceil(a.height() * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { setScale(scale, scale); preTranslate(-a.left, -a.top) }
        withPdf(note, tmpDir, scale) { background ->
            PaperPainter(density).draw(Canvas(bmp), note, m, a, background = background)
        }
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return true
    }

    /**
     * PDF v skutočnej veľkosti (1 px obrazovky = 1/dpi palca). Ak je obsah vyšší
     * ako strana s pomerom A4, rozdelí sa na viac strán.
     */
    fun writePdf(note: Note, out: OutputStream, density: Float, densityDpi: Int, tmpDir: File): Boolean {
        if (note.paged) return writePagedPdf(note, out, density, tmpDir)
        val a = area(note, 24f * density) ?: return false
        val k = 72f / densityDpi // px -> pt
        val pageW = a.width() * k
        val pageH = pageW * 1.4142f
        val pageHWorld = pageH / k
        val pages = max(1, ceil(a.height() / pageHWorld).toInt())
        val painter = PaperPainter(density)
        val doc = PdfDocument()
        try {
            for (i in 0 until pages) {
                val info = PdfDocument.PageInfo.Builder(ceil(pageW).toInt(), ceil(pageH).toInt(), i + 1).create()
                val page = doc.startPage(info)
                val top = a.top + i * pageHWorld
                val vis = RectF(a.left, top, a.right, top + pageHWorld)
                val m = Matrix().apply { setScale(k, k); preTranslate(-vis.left, -vis.top) }
                painter.draw(page.canvas, note, m, vis)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
        return true
    }

    /** Otvorí PDF poznámky na čas exportu; [scale] = koľko px obrázka pripadá na svetový px. */
    private fun withPdf(note: Note, tmpDir: File, scale: Float, block: (PageBackground?) -> Unit) {
        val pdf = note.pdf ?: return block(null)
        PdfDoc(pdf.bytes, tmpDir).use { block(PdfExportBackground(it, scale)) }
    }

    /**
     * Strany PDF sa exportujú ako obrázky. PdfDocument ich všetky drží v pamäti až do zápisu,
     * preto sa pri veľa stranách rozlíšenie zníži.
     */
    private fun pdfExportScale(note: Note): Float {
        val pages = (0 until note.pageCount).count { note.pdfPageOf(it) != Note.NO_PDF_PAGE }.coerceAtLeast(1)
        val worldPx = note.pageWidth.toDouble() * note.pageHeight * pages
        val fits = sqrt(MAX_EXPORT_BYTES / 4.0 / worldPx).toFloat()
        return min(EXPORT_DPI / 25.4f / note.pxPerMm, fits)
    }

    private const val EXPORT_DPI = 220f
    private const val MAX_EXPORT_BYTES = 400L * 1024 * 1024

    /** Každá strana poznámky = jedna strana PDF v zvolenej veľkosti. */
    private fun writePagedPdf(note: Note, out: OutputStream, density: Float, tmpDir: File): Boolean {
        val mmToPt = 72f / 25.4f
        val w = (note.pageFormat.widthMm * mmToPt).roundToInt().coerceAtLeast(1)
        val h = (note.pageFormat.heightMm * mmToPt).roundToInt().coerceAtLeast(1)
        val k = mmToPt / note.pxPerMm // svetové px -> pt
        val painter = PaperPainter(density)
        val doc = PdfDocument()
        try {
            withPdf(note, tmpDir, pdfExportScale(note)) { background -> for (i in 0 until note.pageCount) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                val b = note.pageBox(i)
                val vis = RectF(b.minX, b.minY, b.maxX, b.maxY)
                val m = Matrix().apply { setScale(k, k); preTranslate(-vis.left, -vis.top) }
                page.canvas.clipRect(0f, 0f, w.toFloat(), h.toFloat())
                painter.draw(page.canvas, note, m, vis, desk = Color.WHITE, background = background)
                doc.finishPage(page)
            } }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
        return true
    }
}

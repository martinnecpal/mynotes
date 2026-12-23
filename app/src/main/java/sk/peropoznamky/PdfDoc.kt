package sk.peropoznamky

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Otvorené PDF. PdfRenderer dovolí naraz jednu otvorenú stranu, preto je všetko pod zámkom. */
class PdfDoc(bytes: ByteArray, tmpDir: File) : Closeable {
    private val renderer: PdfRenderer = open(bytes, tmpDir)
    private var closed = false

    val pageCount: Int = renderer.pageCount

    /** Šírka a výška strany v bodoch (1/72 palca). */
    @Synchronized
    fun size(page: Int): Pair<Int, Int> = withPage(page) { it.width to it.height }

    /** Celá strana na bielom pozadí, dlhšia strana má [side] px. */
    @Synchronized
    fun render(page: Int, side: Int): Bitmap = withPage(page) { p ->
        val k = side.toFloat() / max(p.width, p.height)
        val w = (p.width * k).roundToInt().coerceAtLeast(1)
        val h = (p.height * k).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bmp
    }

    /** Nakreslí stranu do [target]; [place] dostane rozmery strany a vráti transformáciu bodov na px a orezanie. */
    @Synchronized
    fun renderInto(target: Bitmap, page: Int, place: (Int, Int) -> Pair<Matrix, Rect>) = withPage(page) { p ->
        val (m, clip) = place(p.width, p.height)
        if (!clip.isEmpty) p.render(target, clip, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }

    private fun <T> withPage(page: Int, block: (PdfRenderer.Page) -> T): T {
        check(!closed) { "PDF je zatvorené" }
        return renderer.openPage(page).use(block)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        renderer.close()
    }

    private companion object {
        /** PdfRenderer číta iba zo súboru; ten sa hneď po otvorení zmaže (otvorený deskriptor platí ďalej). */
        fun open(bytes: ByteArray, tmpDir: File): PdfRenderer {
            val f = File.createTempFile("poznamka", ".pdf", tmpDir)
            try {
                f.writeBytes(bytes)
                val fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    return PdfRenderer(fd)
                } catch (e: Exception) {
                    fd.close()
                    throw e
                }
            } finally {
                f.delete()
            }
        }
    }
}

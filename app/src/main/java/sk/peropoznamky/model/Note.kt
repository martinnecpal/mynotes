package sk.peropoznamky.model

import kotlin.math.ceil
import kotlin.math.floor

/** [unreadable] = súbor existuje, ale nedá sa prečítať; [modified] je potom dátum súboru. */
data class NoteMeta(
    val id: String, val title: String, val created: Long, val modified: Long,
    val project: String = Project.NONE, val unreadable: Boolean = false,
) {
    val key get() = Project.key(project, id)
}

/**
 * Poznámka. Ak má [pageFormat] veľkosť, plátno tvorí [pageCount] strán pod sebou
 * (strana i začína na y = i * [pageStep], x = 0). [pxPerMm] prevádza mm na svetové px
 * a nastaví sa raz, pri prvom zvolení veľkosti strany (podľa displeja).
 */
class Note(
    val id: String,
    var title: String,
    val created: Long,
    var modified: Long,
    var paper: Paper,
    val strokes: MutableList<StrokeData>,
    var pageFormat: PageFormat = PageFormat.INFINITE,
    var pxPerMm: Float = 0f,
    var pageCount: Int = 1,
    /** Importované PDF; jeho strany sú pozadím strán poznámky podľa [pdfPages]. */
    val pdf: NotePdf? = null,
    /** Pre každú stranu poznámky index strany v [pdf], alebo [NO_PDF_PAGE]. Bez PDF prázdne. */
    var pdfPages: List<Int> = emptyList(),
) {
    /** Projekt, v ktorom je poznámka. Neukladá sa do súboru, určuje ho priečinok. */
    var project: String = Project.NONE
    val key get() = Project.key(project, id)

    /** Nová poznámka, do ktorej používateľ ešte nič nenapísal ani ju inak nezmenil. */
    val untouched get() = strokes.isEmpty() && modified == created && pdf == null

    val meta get() = NoteMeta(id, title, created, modified, project)

    /** Kópia zoznamu ťahov na bezpečné uloženie v inom vlákne. */
    fun snapshot() = Note(id, title, created, modified, paper, strokes.toMutableList(), pageFormat, pxPerMm, pageCount, pdf, pdfPages)
        .also { it.project = project }

    /** Samostatná kópia s iným id, v tom istom projekte. */
    fun copyAs(id: String, title: String) = Note(id, title, created, modified, paper, strokes, pageFormat, pxPerMm, pageCount, pdf, pdfPages)
        .also { it.project = project }

    fun contentBounds(): Box? = strokes.map { it.bounds }.reduceOrNull { a, b -> a.union(b) }

    val paged get() = !pageFormat.isInfinite && pxPerMm > 0f
    val pageWidth get() = pageFormat.widthMm * pxPerMm
    val pageHeight get() = pageFormat.heightMm * pxPerMm
    val pageGap get() = PageFormat.GAP_MM * pxPerMm
    /** Vzdialenosť začiatkov dvoch susedných strán. */
    val pageStep get() = pageHeight + pageGap

    fun pageBox(i: Int): Box {
        val top = i * pageStep
        return Box(0f, top, pageWidth, top + pageHeight)
    }

    /** Strana PDF na pozadí strany [i], alebo [NO_PDF_PAGE]. */
    fun pdfPageOf(i: Int): Int = if (pdf == null) NO_PDF_PAGE else pdfPages.getOrElse(i) { NO_PDF_PAGE }

    /** Kam na strane [i] patrí strana PDF s pomerom strán [w] : [h] – čo najväčšia, v strede. */
    fun pdfBox(i: Int, w: Float, h: Float): Box {
        val p = pageBox(i)
        val k = minOf(p.width / w, p.height / h)
        val x = p.minX + (p.width - w * k) / 2
        val y = p.minY + (p.height - h * k) / 2
        return Box(x, y, x + w * k, y + h * k)
    }

    /** Všetky strany spolu, alebo null pre nekonečné plátno. */
    fun pagesBounds(): Box? = if (!paged) null else Box(0f, 0f, pageWidth, (pageCount - 1) * pageStep + pageHeight)

    /** Index strany pre súradnicu y (bez obmedzenia na existujúce strany). */
    fun rawPageAt(y: Float): Int = floor(y / pageStep).toInt()

    /** Strana, na ktorej je y (obmedzené na 0..pageCount-1). */
    fun pageAt(y: Float): Int = if (!paged) 0 else rawPageAt(y).coerceIn(0, pageCount - 1)

    /** Strana, ku ktorej ťah patrí (podľa stredu), bez obmedzenia. */
    fun pageOf(s: StrokeData): Int = rawPageAt((s.bounds.minY + s.bounds.maxY) / 2)

    /** Koľko strán treba, aby sa zmestil všetok obsah. */
    fun pagesNeeded(): Int {
        if (!paged) return 1
        val b = contentBounds() ?: return 1
        return maxOf(1, ceil(b.maxY / pageStep).toInt())
    }

    companion object {
        const val NO_PDF_PAGE = -1
    }
}

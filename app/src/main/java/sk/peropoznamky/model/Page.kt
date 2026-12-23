package sk.peropoznamky.model

import kotlin.math.abs

/**
 * Veľkosť strany v milimetroch. Šírka alebo výška 0 = nekonečné plátno bez strán
 * (tak sa správajú poznámky zo starších verzií).
 */
data class PageFormat(val widthMm: Float, val heightMm: Float) {
    val isInfinite get() = widthMm <= 0f || heightMm <= 0f
    val landscape get() = widthMm > heightMm

    /** Otočí na výšku/na šírku. */
    fun rotated() = PageFormat(heightMm, widthMm)
    fun portrait() = if (landscape) rotated() else this
    fun withLandscape(l: Boolean) = if (l == landscape) this else rotated()

    /** Názov predvoľby (A4, A3…) bez ohľadu na otočenie, alebo null pre vlastnú veľkosť. */
    val presetName: String?
        get() = if (isInfinite) null else PRESETS.firstOrNull { it.second == portrait() }?.first

    companion object {
        val INFINITE = PageFormat(0f, 0f)
        val A5 = PageFormat(148f, 210f)
        val A4 = PageFormat(210f, 297f)
        val A3 = PageFormat(297f, 420f)
        val LETTER = PageFormat(215.9f, 279.4f)
        val PRESETS = listOf("A5" to A5, "A4" to A4, "A3" to A3, "Letter" to LETTER)

        const val MIN_MM = 50f
        const val MAX_MM = 2000f

        private const val MM_PER_PT = 25.4f / 72f
        private const val SNAP_MM = 1.5f

        /** Veľkosť strany PDF v bodoch; rozmery blízke predvoľbe (zaokrúhlené v PDF) sa na ňu zarovnajú. */
        fun ofPoints(w: Float, h: Float): PageFormat {
            val f = PageFormat((w * MM_PER_PT).coerceIn(MIN_MM, MAX_MM), (h * MM_PER_PT).coerceIn(MIN_MM, MAX_MM))
            val p = f.portrait()
            val preset = PRESETS.map { it.second }.firstOrNull {
                abs(it.widthMm - p.widthMm) < SNAP_MM && abs(it.heightMm - p.heightMm) < SNAP_MM
            }
            return preset?.withLandscape(f.landscape) ?: f
        }

        /** Medzera medzi stranami na plátne. */
        const val GAP_MM = 8f
    }
}

package sk.peropoznamky.sync

import java.util.Locale

/** Miesto v celom Dropboxe (nielen poznámky), v bajtoch. */
data class SpaceUsage(val used: Long, val total: Long) {
    val free: Long get() = (total - used).coerceAtLeast(0)
    val usedFraction: Float get() = (used.toDouble() / total).toFloat().coerceIn(0f, 1f)

    companion object {
        private const val MB = 1024.0 * 1024

        /** Veľkosť ako „3,8 GB“ (čiarka podľa jazyka); jednotky po 1024 ako v Dropboxe. */
        fun format(bytes: Long, locale: Locale = Locale.getDefault()): String {
            val (value, unit) = when {
                bytes >= MB * 1024 * 1024 -> bytes / (MB * 1024 * 1024) to "TB"
                bytes >= MB * 1024 -> bytes / (MB * 1024) to "GB"
                else -> bytes / MB to "MB"
            }
            val whole = String.format(Locale.ROOT, "%.1f", value).endsWith(".0")
            return String.format(locale, if (whole) "%.0f" else "%.1f", value) + " " + unit
        }
    }
}

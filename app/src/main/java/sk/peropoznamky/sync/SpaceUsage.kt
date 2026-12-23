package sk.peropoznamky.sync

import java.util.Locale

/** Miesto v celom Dropboxe (nielen poznámky), v bajtoch. */
data class SpaceUsage(val used: Long, val total: Long) {
    val free: Long get() = (total - used).coerceAtLeast(0)
    val usedFraction: Float get() = (used.toDouble() / total).toFloat().coerceIn(0f, 1f)

    companion object {
        private const val MB = 1024.0 * 1024
        private val SK = Locale("sk")

        /** Veľkosť ako „3,8 GB“; jednotky po 1024 ako v Dropboxe. */
        fun format(bytes: Long): String {
            val (value, unit) = when {
                bytes >= MB * 1024 * 1024 -> bytes / (MB * 1024 * 1024) to "TB"
                bytes >= MB * 1024 -> bytes / (MB * 1024) to "GB"
                else -> bytes / MB to "MB"
            }
            return String.format(SK, "%.1f", value).removeSuffix(",0") + " " + unit
        }
    }
}

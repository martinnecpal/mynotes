package sk.peropoznamky.model

/** Výber strán zapísaný ako „1-3, 5“ (v texte od 1, v množine od 0). */
object PageRanges {
    /** Vráti null, ak text nie je platný výber zo strán 1..[count]. Prázdny text = nič nevybraté. */
    fun parse(text: String, count: Int): Set<Int>? {
        val out = sortedSetOf<Int>()
        for (part in text.split(',', ';').map { it.trim() }) {
            if (part.isEmpty()) continue
            val ends = part.split('-', '–').map { it.trim().toIntOrNull() ?: return null }
            if (ends.size > 2) return null
            val from = ends.first()
            val to = ends.last()
            if (from < 1 || to > count || from > to) return null
            for (p in from..to) out.add(p - 1)
        }
        return out
    }

    fun format(pages: Set<Int>): String {
        val sorted = pages.sorted()
        val parts = ArrayList<String>()
        var i = 0
        while (i < sorted.size) {
            var j = i
            while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
            parts.add(if (i == j) "${sorted[i] + 1}" else "${sorted[i] + 1}-${sorted[j] + 1}")
            i = j + 1
        }
        return parts.joinToString(", ")
    }
}

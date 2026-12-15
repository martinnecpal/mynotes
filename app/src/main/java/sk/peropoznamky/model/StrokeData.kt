package sk.peropoznamky.model

import kotlin.math.hypot

/** Druh štetca. Kód sa ukladá do súboru, preto sa nesmie meniť. */
enum class BrushKind(val code: Int) {
    PEN(0),
    HIGHLIGHTER(1);

    companion object {
        fun of(code: Int): BrushKind = entries.firstOrNull { it.code == code } ?: PEN
    }
}

/** Vzhľad papiera. Kód sa ukladá do súboru. */
enum class Paper(val code: Int) {
    BLANK(0),
    LINES(1),
    GRID(2);

    companion object {
        fun of(code: Int): Paper = entries.firstOrNull { it.code == code } ?: LINES
    }
}

data class Box(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    val width get() = maxX - minX
    val height get() = maxY - minY
    fun union(o: Box) = Box(minOf(minX, o.minX), minOf(minY, o.minY), maxOf(maxX, o.maxX), maxOf(maxY, o.maxY))
    fun intersects(o: Box) = minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY
}

/**
 * Jeden ťah pera, nezávislý od Androidu (aby sa dal testovať na JVM).
 * [points] má krok [STRIDE]: x, y, čas v ms, tlak, náklon, orientácia.
 * Súradnice sú "svetové" (pixely pri 100 % priblížení).
 */
class StrokeData(
    val kind: BrushKind,
    val color: Int,
    val size: Float,
    val toolType: Int,
    val unitLengthCm: Float,
    val noiseSeed: Int,
    val points: FloatArray,
) {
    /** Medzipamäť pre vykresľovaný objekt (ink Stroke). Neukladá sa. */
    var renderCache: Any? = null

    val pointCount: Int get() = points.size / STRIDE
    fun x(i: Int) = points[i * STRIDE]
    fun y(i: Int) = points[i * STRIDE + 1]

    /** Ohraničenie vrátane hrúbky čiary. */
    val bounds: Box by lazy {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until pointCount) {
            val x = x(i); val y = y(i)
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        val h = size / 2
        if (pointCount == 0) Box(0f, 0f, 0f, 0f) else Box(minX - h, minY - h, maxX + h, maxY + h)
    }

    /** Či guma s polomerom [radius] v bode (px, py) zasiahne tento ťah. */
    fun hits(px: Float, py: Float, radius: Float): Boolean {
        val b = bounds
        if (px < b.minX - radius || px > b.maxX + radius || py < b.minY - radius || py > b.maxY + radius) return false
        val r = radius + size / 2
        val n = pointCount
        if (n == 0) return false
        if (n == 1) return hypot(px - x(0), py - y(0)) <= r
        for (i in 0 until n - 1) {
            if (distToSegment(px, py, x(i), y(i), x(i + 1), y(i + 1)) <= r) return true
        }
        return false
    }

    companion object {
        const val STRIDE = 6

        fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            if (len2 == 0f) return hypot(px - ax, py - ay)
            val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
            return hypot(px - (ax + t * dx), py - (ay + t * dy))
        }
    }
}

/** Kópia ťahu posunutá o (dx, dy). */
fun StrokeData.translated(dx: Float, dy: Float): StrokeData {
    val p = points.copyOf()
    var i = 0
    while (i < p.size) {
        p[i] += dx
        p[i + 1] += dy
        i += StrokeData.STRIDE
    }
    return StrokeData(kind, color, size, toolType, unitLengthCm, noiseSeed, p)
}

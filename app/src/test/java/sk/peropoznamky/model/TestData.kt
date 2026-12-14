package sk.peropoznamky.model

/** Pomocník: ťah z bodov (x, y), ostatné hodnoty vymyslené. */
fun line(vararg xy: Float, size: Float = 4f, kind: BrushKind = BrushKind.PEN, color: Int = 0xFF000000.toInt()): StrokeData {
    val n = xy.size / 2
    val pts = FloatArray(n * StrokeData.STRIDE)
    for (i in 0 until n) {
        val o = i * StrokeData.STRIDE
        pts[o] = xy[2 * i]; pts[o + 1] = xy[2 * i + 1]
        pts[o + 2] = i * 8f; pts[o + 3] = 0.5f; pts[o + 4] = 0.1f; pts[o + 5] = 1.2f
    }
    return StrokeData(kind, color, size, toolType = 2, unitLengthCm = 0.01f, noiseSeed = 0, points = pts)
}

fun emptyNote(id: String = "n1") = Note(id, "Test", 1000L, 1000L, Paper.LINES, mutableListOf())

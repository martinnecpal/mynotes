package sk.peropoznamky

import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import sk.peropoznamky.model.BrushKind
import sk.peropoznamky.model.StrokeData

/** Prevod medzi naším modelom a knižnicou Jetpack Ink. */
object InkBridge {
    private val penFamily by lazy { StockBrushes.pressurePen() }
    private val highlighterFamily by lazy { StockBrushes.highlighter() }

    fun brush(kind: BrushKind, color: Int, size: Float): Brush =
        Brush.createWithColorIntArgb(
            family = if (kind == BrushKind.HIGHLIGHTER) highlighterFamily else penFamily,
            colorIntArgb = color,
            size = size,
            epsilon = 0.08f,
        )

    fun toData(stroke: Stroke, kind: BrushKind): StrokeData {
        val inputs = stroke.inputs
        val n = inputs.size
        val pts = FloatArray(n * StrokeData.STRIDE)
        val tmp = StrokeInput()
        for (i in 0 until n) {
            inputs.populate(i, tmp)
            val o = i * StrokeData.STRIDE
            pts[o] = tmp.x
            pts[o + 1] = tmp.y
            pts[o + 2] = tmp.elapsedTimeMillis.toFloat()
            pts[o + 3] = tmp.pressure
            pts[o + 4] = tmp.tiltRadians
            pts[o + 5] = tmp.orientationRadians
        }
        return StrokeData(
            kind = kind,
            color = stroke.brush.colorIntArgb,
            size = stroke.brush.size,
            toolType = inputs.getToolType().value,
            unitLengthCm = inputs.getStrokeUnitLengthCm(),
            noiseSeed = 0, // naše štetce šum nepoužívajú
            points = pts,
        ).also { it.renderCache = stroke }
    }

    /** Ink Stroke pre vykreslenie; vytvorí sa raz a uloží do medzipamäte. Null, ak sú dáta neplatné. */
    fun inkOf(d: StrokeData): Stroke? {
        (d.renderCache as? Stroke)?.let { return it }
        if (d.renderCache == BROKEN) return null
        return try {
            val batch = MutableStrokeInputBatch()
            val tool = InputToolType.fromInt(d.toolType)
            for (i in 0 until d.pointCount) {
                val o = i * StrokeData.STRIDE
                batch.add(
                    StrokeInput.create(
                        x = d.points[o],
                        y = d.points[o + 1],
                        elapsedTimeMillis = d.points[o + 2].toLong(),
                        toolType = tool,
                        strokeUnitLengthCm = d.unitLengthCm,
                        pressure = d.points[o + 3],
                        tiltRadians = d.points[o + 4],
                        orientationRadians = d.points[o + 5],
                    )
                )
            }
            Stroke(brush(d.kind, d.color, d.size), batch).also { d.renderCache = it }
        } catch (e: Exception) {
            d.renderCache = BROKEN
            null
        }
    }

    private val BROKEN = Any()
}

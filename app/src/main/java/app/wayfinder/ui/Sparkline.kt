package app.wayfinder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 1.5-beta3 (step P): a small line graph for the quick panel's widgets (the Frame rate card's
 * minute, the "Last 10 minutes" sheet). A Canvas path like EqCurve's, from the tokens only: a line in [colour] and, in the glass
 * look, a faint wash under it; the Plain look draws the plain line, no fill. A null point is a gap (an idle second, no game):
 * the line breaks there rather than inventing a value. [min] / [max] fix the scale (null = the points' own, with a margin).
 */
@Composable
fun Sparkline(points: List<Float?>, colour: Color, modifier: Modifier = Modifier, min: Float? = null, max: Float? = null,
              stroke: Dp = 2.dp) {
    val g = LocalGlass.current
    Canvas(modifier) {
        val segs = sparkSegments(points, size.width, size.height, min, max)
        val w = stroke.toPx()
        for (s in segs) {
            val path = Path()
            for (i in s.indices step 2) if (i == 0) path.moveTo(s[0], s[1]) else path.lineTo(s[i], s[i + 1])
            if (s.size == 2) drawCircle(colour, w, Offset(s[0], s[1]))
            else {
                if (!g.plain) {
                    val fill = Path().apply { addPath(path); lineTo(s[s.size - 2], size.height); lineTo(s[0], size.height); close() }
                    drawPath(fill, colour.copy(alpha = 0.12f))
                }
                drawPath(path, colour, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/**
 * The graph's segments in pixels: each a run of points without a null, as (x0, y0, x1, y1, …). x spreads the whole list over
 * [w] (the first point at 0, the last at [w]); y = [h] at the bottom of the scale, 0 at its top. Pure (SparklineTest).
 */
fun sparkSegments(points: List<Float?>, w: Float, h: Float, min: Float? = null, max: Float? = null): List<FloatArray> {
    val v = points.filterNotNull()
    if (v.isEmpty() || points.isEmpty()) return emptyList()
    var lo = min ?: v.min()
    var hi = max ?: v.max()
    if (min == null && max == null) { val pad = maxOf((hi - lo) * 0.15f, 1f); lo -= pad; hi += pad }
    if (hi <= lo) hi = lo + 1f
    val step = if (points.size > 1) w / (points.size - 1) else 0f
    val out = ArrayList<FloatArray>()
    var cur = ArrayList<Float>()
    for ((i, p) in points.withIndex()) {
        if (p == null) { if (cur.isNotEmpty()) { out += cur.toFloatArray(); cur = ArrayList() }; continue }
        cur += i * step
        cur += h - ((p.coerceIn(lo, hi) - lo) / (hi - lo)) * h
    }
    if (cur.isNotEmpty()) out += cur.toFloatArray()
    return out
}

/** The frame rate's level, as the counter pill colours it (FpsOverlay): 0 idle, 1 good (55 and up), 2 fair (28 and up), 3 low. */
fun rateLevel(fps: Int): Int = when { fps <= 0 -> 0; fps >= 55 -> 1; fps >= 28 -> 2; else -> 3 }

/** 1.5-beta3 (step P): the frame rate's colour on a card, from the tokens (the pill's own colours read on a dark pill only). */
fun rateColour(g: GlassColors, fps: Int): Color = when (rateLevel(fps)) {
    0 -> g.textTertiary; 1 -> g.positive; 2 -> g.warn; else -> g.danger
}

/** 1.5-beta3 (step P): a heat level's colour (0 cool, 1 warm, 2 hot; null = the text colour), from the tokens. */
fun heatColour(g: GlassColors, level: Int?): Color = when (level) {
    0 -> g.positive; 1 -> g.warn; 2 -> g.danger; else -> g.textPrimary
}

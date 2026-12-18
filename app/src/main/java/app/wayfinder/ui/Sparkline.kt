package app.wayfinder.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 1.5-beta3 (step P): a small line graph for the quick panel's widgets (the Frame rate card's
 * minute, the "Last 10 minutes" sheet). A path like EqCurve's, from the tokens only: a line in [colour] and, in the glass
 * look, a faint wash under it; the Plain look draws the plain line, no fill. A null point is a gap (an idle second, no game):
 * the line breaks there rather than inventing a value. [min] / [max] fix the scale (null = the points' own, with a margin).
 * 1.5.1 (panel polish B2): [refLine] = a 1 dp dashed line at that value (the refresh rate); [washAlpha] = the
 * wash under the line (0.08 for the frame rate, 0.12 elsewhere; Glass only); the line is inset stroke / 2 + 2 dp from the top
 * and the bottom, so no stroke touches the box's edge. The paths are made once per size and points (drawWithCache), nothing
 * is allocated while drawing.
 * 1.5.1 (panel polish round 2, A9): the wash is a gradient, [washAlpha] at the line's highest point down to nothing 60 % of
 * the way from there to the bottom, under the line only (a flat box read as a filled bar); points closer than [bucketDp]
 * merge into buckets ([sparkBucket]: [SparkBucket.MEAN] for temperatures and load, [SparkBucket.MIN] for the frame rate, so
 * a stutter survives); [refLine] only once there is a point.
 */
@Composable
fun Sparkline(points: List<Float?>, colour: Color, modifier: Modifier = Modifier, min: Float? = null, max: Float? = null,
              stroke: Dp = 2.dp, refLine: Float? = null, washAlpha: Float = WASH, bucketDp: Dp = 3.dp,
              bucket: SparkBucket = SparkBucket.MEAN) {
    val g = LocalGlass.current
    val plain = g.plain
    val refColour = g.textTertiary
    Spacer(modifier.drawWithCache {
        val w = stroke.toPx()
        val inset = w / 2f + INSET.toPx()
        val h = (size.height - 2 * inset).coerceAtLeast(1f)
        val bpx = bucketDp.toPx()
        val n = points.size
        val pts = if (n > 2 && bpx > 0f && size.width / (n - 1) < bpx) sparkBucket(points, (size.width / bpx).toInt() + 1, bucket) else points
        val segs = sparkSegments(pts, size.width, h, min, max)
        val lines = ArrayList<Path>(segs.size)
        val fills = ArrayList<Path>(segs.size)
        val dots = ArrayList<Offset>()
        var top = Float.MAX_VALUE
        for (s in segs) {
            for (i in 1 until s.size step 2) top = minOf(top, s[i] + inset)
            if (s.size == 2) { dots += Offset(s[0], s[1] + inset); continue }
            val path = Path()
            for (i in s.indices step 2) if (i == 0) path.moveTo(s[0], s[1] + inset) else path.lineTo(s[i], s[i + 1] + inset)
            lines += path
            if (!plain && washAlpha > 0f) fills += Path().apply {
                addPath(path); lineTo(s[s.size - 2], size.height); lineTo(s[0], size.height); close()
            }
        }
        val line = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val any = segs.isNotEmpty()
        val refY = if (!any) null else refLine?.let { sparkY(pts, it, h, min, max) }?.let { it + inset }
        val dash = Stroke(width = REF.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), GAP.toPx())))
        val wash = if (fills.isEmpty()) null else {
            val from = if (top == Float.MAX_VALUE) 0f else top
            val to = from + (size.height - from) * WASH_FADE
            Brush.verticalGradient(listOf(colour.copy(alpha = washAlpha), colour.copy(alpha = 0f)), startY = from, endY = maxOf(to, from + 1f))
        }
        onDrawBehind {
            if (wash != null) for (f in fills) drawPath(f, wash)
            for (p in lines) drawPath(p, colour, style = line)
            for (d in dots) drawCircle(colour, w, d)
            if (refY != null) drawLine(refColour, Offset(0f, refY), Offset(size.width, refY), dash.width, pathEffect = dash.pathEffect)
        }
    })
}

/** 1.5.1 (panel polish round 2, A9): how points closer than a bucket merge: their mean (temperatures, load) or their least
 *  (the frame rate: a stutter must survive). */
enum class SparkBucket { MEAN, MIN }

/** [points] merged into [n] buckets in order (each a run of about size / n points): each the [mode] of its values, null when
 *  all of them are null (a gap stays a gap). [n] at or over the size: [points] as they are. Pure (PanelHistoryTest). */
fun sparkBucket(points: List<Float?>, n: Int, mode: SparkBucket): List<Float?> {
    if (n <= 0 || n >= points.size) return points
    val out = ArrayList<Float?>(n)
    for (b in 0 until n) {
        val from = (b.toLong() * points.size / n).toInt()
        val to = ((b + 1).toLong() * points.size / n).toInt()
        var sum = 0f; var cnt = 0; var least = Float.MAX_VALUE
        for (i in from until to) { val p = points[i] ?: continue; sum += p; cnt++; if (p < least) least = p }
        out += if (cnt == 0) null else if (mode == SparkBucket.MIN) least else sum / cnt
    }
    return out
}

/** The wash's fade: to nothing this share of the way from the line's highest point to the bottom. */
private const val WASH_FADE = 0.6f

/** The default wash under a line (Glass), and the frame rate's lighter one. */
const val WASH = 0.12f
const val WASH_FPS = 0.08f
private val INSET = 2.dp
private val REF = 1.dp
private val DASH = 4.dp
private val GAP = 3.dp

/** The y (0 at the top, [h] at the bottom) of [value] on the scale [sparkSegments] uses for [points]; null = no scale (no
 *  point and no fixed range). Pure (SparklineTest). */
fun sparkY(points: List<Float?>, value: Float, h: Float, min: Float? = null, max: Float? = null): Float? {
    val (lo, hi) = sparkRange(points, min, max) ?: return null
    return h - ((value.coerceIn(lo, hi) - lo) / (hi - lo)) * h
}

/** The scale [sparkSegments] draws [points] on: [min] / [max] when given, else the points' own with a margin. Pure. */
fun sparkRange(points: List<Float?>, min: Float? = null, max: Float? = null): Pair<Float, Float>? {
    val v = points.filterNotNull()
    if ((v.isEmpty() || points.isEmpty()) && (min == null || max == null)) return null
    var lo = min ?: v.min()
    var hi = max ?: v.max()
    if (min == null && max == null) { val pad = maxOf((hi - lo) * 0.15f, 1f); lo -= pad; hi += pad }
    if (hi <= lo) hi = lo + 1f
    return lo to hi
}

/**
 * The graph's segments in pixels: each a run of points without a null, as (x0, y0, x1, y1, …). x spreads the whole list over
 * [w] (the first point at 0, the last at [w]); y = [h] at the bottom of the scale, 0 at its top. Pure (SparklineTest).
 */
fun sparkSegments(points: List<Float?>, w: Float, h: Float, min: Float? = null, max: Float? = null): List<FloatArray> {
    val v = points.filterNotNull()
    if (v.isEmpty() || points.isEmpty()) return emptyList()
    val (lo, hi) = sparkRange(points, min, max) ?: return emptyList()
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

/** 1.5.1 (panel polish B2, decision b): the frame rate's level on a card against the screen's [refresh] rate (null or 0 =
 *  60): 0 idle, 1 normal (at 0.8 x refresh or more), 2 warn (from 0.5 x), 3 danger (under 0.5 x). Pure. */
fun rateLevel(fps: Int, refresh: Int?): Int {
    val r = (refresh ?: 0).takeIf { it > 0 } ?: 60
    return when { fps <= 0 -> 0; fps >= r * 0.8f -> 1; fps >= r * 0.5f -> 2; else -> 3 }
}

/** 1.5.1 (panel polish B2, decision b): the frame rate's colour on a card: normal = the text's (never green), warn, danger,
 *  idle tertiary ([rateLevel] against [refresh]). */
fun rateColour(g: GlassColors, fps: Int, refresh: Int?): Color = when (rateLevel(fps, refresh)) {
    0 -> g.textTertiary; 1 -> g.textPrimary; 2 -> g.warn; else -> g.danger
}

/** 1.5-beta3 (step P): the frame rate's colour on a card. 1.5.1 (panel polish B2): [rateColour] at 60 Hz until each caller
 *  passes the refresh rate (normal is the text colour now, no longer green). */
fun rateColour(g: GlassColors, fps: Int): Color = rateColour(g, fps, 60)

/** 1.5-beta3 (step P): a heat level's colour (0 normal, 1 warm, 2 hot; null = the text colour), from the tokens. 1.5.1 (panel
 *  polish B2, decision b): normal is the text colour (no longer green): colour only for an alert ([HeatRules]). */
fun heatColour(g: GlassColors, level: Int?): Color = when (level) {
    1 -> g.warn; 2 -> g.danger; else -> g.textPrimary
}

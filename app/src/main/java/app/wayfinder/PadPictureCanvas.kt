package app.wayfinder

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.LocalLook

/*
 * 1.5-beta3 step C: draws a [PadPicture] (PadPictures.kt / ControllerPictures.kt: data) fitted and centred in its box, in
 * the data's own order — the same picture PadArtExportTest writes to SVG. Gradients are in each shape's own box (SVG's
 * objectBoundingBox); a body's edge ([PicShape.PathS.rim]) never thinner than 1.5 dp, so a 40 dp mark keeps its outline.
 * Each picture says itself to TalkBack ([PadPicture.talk]); inside a focusable row or option, the row reads it with its words.
 */

/** The current theme as a picture theme (the glass tokens; Plain's High contrast from the window's look). [selected]: drawn on
 *  a selected option's accent fill (step C review: a picture checked only against the card lost its shape there). */
@Composable
internal fun rememberPicTheme(selected: Boolean = false): PicTheme {
    val g = LocalGlass.current
    val hc = LocalLook.current?.let { it.plain && it.highContrast } == true
    return remember(g, hc, selected) { picThemeOf(g, hc, selected) }
}

/** [pic] drawn in [modifier]'s box; [talk] what TalkBack says (null: nothing, the row around it says it). */
@Composable
internal fun PadPictureView(pic: PadPicture, modifier: Modifier = Modifier, talk: String? = pic.talk) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier.then(if (talk != null) Modifier.semantics { contentDescription = app.wayfinder.ui.tr(talk) } else Modifier)) {
        drawPicture(pic, measurer)
    }
}

private val PIC_PATHS = HashMap<String, Path>()
/** SVG path data parsed once (main thread). */
private fun picPath(d: String): Path = PIC_PATHS.getOrPut(d) { PathParser().parsePathString(d).toPath() }

private fun col(argb: Long) = Color(argb)

internal fun DrawScope.drawPicture(pic: PadPicture, measurer: TextMeasurer) {
    val b = pic.box
    if (size.width <= 0f || size.height <= 0f || b.w <= 0f || b.h <= 0f) return
    val k = minOf(size.width / b.w, size.height / b.h)
    val ox = (size.width - b.w * k) / 2 - b.x * k
    val oy = (size.height - b.h * k) / 2 - b.y * k
    val minRim = 1.5.dp.toPx() / k
    // a dashed edge (a controller away): 4 dp on, 3 dp off at any size
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx() / k, 3.dp.toPx() / k))
    withTransform({ translate(ox, oy); scale(k, k, Offset.Zero) }) {
        drawShapes(pic.shapes, measurer, minRim, dash)
    }
}

private fun brush(p: PicPaint, x: Float, y: Float, w: Float, h: Float): Brush = when (p) {
    is PicPaint.Solid -> androidx.compose.ui.graphics.SolidColor(col(p.argb))
    is PicPaint.Linear -> Brush.linearGradient(*p.stops.map { it.at to col(it.argb) }.toTypedArray(),
        start = Offset(x + p.x1 * w, y + p.y1 * h), end = Offset(x + p.x2 * w, y + p.y2 * h))
    // an ellipse in SVG's box units: its mean radius here (a stick's box is square: exact)
    is PicPaint.Radial -> Brush.radialGradient(*p.stops.map { it.at to col(it.argb) }.toTypedArray(),
        center = Offset(x + p.cx * w, y + p.cy * h), radius = (p.r * (w + h) / 2).coerceAtLeast(0.01f))
}

private fun DrawScope.drawShapes(shapes: List<PicShape>, measurer: TextMeasurer, minRim: Float, dash: PathEffect) {
    for (s in shapes) when (s) {
        is PicShape.PathS -> {
            val path = picPath(s.d)
            s.fill?.let { f -> val r = path.getBounds(); drawPath(path, brush(f, r.left, r.top, r.width, r.height)) }
            s.stroke?.let { c -> drawPath(path, col(c), style = Stroke(if (s.rim) maxOf(s.width, minRim) else s.width,
                cap = if (s.round) StrokeCap.Round else StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = if (s.dash) dash else null)) }
        }
        is PicShape.CircleS -> {
            s.fill?.let { f -> drawCircle(brush(f, s.cx - s.r, s.cy - s.r, 2 * s.r, 2 * s.r), s.r, Offset(s.cx, s.cy)) }
            s.stroke?.let { c -> drawCircle(col(c), s.r, Offset(s.cx, s.cy), style = Stroke(s.width)) }
        }
        is PicShape.RectS -> {
            val cr = CornerRadius(s.rx, s.rx)
            s.fill?.let { f -> drawRoundRect(brush(f, s.x, s.y, s.w, s.h), Offset(s.x, s.y), Size(s.w, s.h), cr) }
            s.stroke?.let { c -> drawRoundRect(col(c), Offset(s.x, s.y), Size(s.w, s.h), cr,
                style = Stroke(if (s.rim) maxOf(s.width, minRim) else s.width, pathEffect = if (s.dash) dash else null)) }
        }
        is PicShape.LineS -> drawLine(col(s.stroke), Offset(s.x1, s.y1), Offset(s.x2, s.y2), s.width,
            cap = if (s.round) StrokeCap.Round else StrokeCap.Butt)
        is PicShape.TextS -> {
            // measured at its size in units (as px), drawn in the picture's scale: the same height as in the SVG
            val style = TextStyle(color = col(s.color), fontSize = (s.size / density / fontScale).sp,
                fontWeight = FontWeight(s.weight), textAlign = TextAlign.Center)
            val l = measurer.measure(app.wayfinder.ui.tr(s.text), style, maxLines = 1, softWrap = false)
            drawText(l, topLeft = Offset(s.x - l.size.width / 2f, s.y - l.size.height / 2f))
        }
        is PicShape.GroupS -> translate(s.dx, s.dy) { drawShapes(s.shapes, measurer, minRim, dash) }
    }
}


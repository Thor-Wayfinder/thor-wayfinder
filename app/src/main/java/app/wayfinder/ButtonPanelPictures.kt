package app.wayfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import app.wayfinder.ui.Icon
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wayfinder.ui.ButtonGlyph
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.recess

/*
 * 1.5-beta3 step G, phase 2 (mockup 7b): the button panel's pictures.
 * None takes the focus or a touch: each sits in an option (or beside one) that has it, whose words TalkBack reads (the
 * pictures say nothing of their own). Colours from the theme only; drawn for the option they sit in ([selected]: its
 * accent fill, so the marks are the colour on the accent).
 */

/** G8: a kind's picture (the strip's tiles): a pad, a key cap, a mouse, a finger on a screen, a star, a chain of steps. */
internal fun kindIcon(k: BindPick): ImageVector = when (k) {
    BindPick.BUTTON -> Icons.Rounded.SportsEsports
    BindPick.KEY -> Icons.Rounded.Keyboard
    BindPick.MOUSE -> Icons.Rounded.Mouse
    BindPick.TOUCH -> Icons.Rounded.TouchApp
    BindPick.ACTION -> Icons.Rounded.StarOutline
    BindPick.MACRO -> Icons.Rounded.LinearScale
    BindPick.TRIGGER_FEEL -> Icons.Rounded.Tune
}

@Composable
internal fun KindPicture(k: BindPick, selected: Boolean) {
    val g = LocalGlass.current
    Icon(kindIcon(k), null, Modifier.size(24.dp), tint = if (selected) g.onAccent else g.textPrimary)
}

/** Step M (polish): a fire picture's height, dp. */
internal const val FIRE_PICTURE_DP = 20

/** G3: how it fires, as a timing line ([ButtonPanelRules.wave]); a 2nd job's "2" in the corner. */
@Composable
internal fun FirePicture(f: Fire, selected: Boolean) {
    val g = LocalGlass.current
    val ink = if (selected) g.onAccent else g.textPrimary
    val pts = remember(f) { ButtonPanelRules.wave(f) }
    // 1.5-beta3 step M (polish): 20 dp tall (was 24): the button panel fits the top screen's side slot
    Box(Modifier.width(54.dp).height(FIRE_PICTURE_DP.dp).clearAndSetSemantics { }) {
        Canvas(Modifier.fillMaxSize().padding(start = 2.dp, end = 8.dp, top = 4.dp, bottom = 2.dp)) {
            val p = Path()
            pts.forEachIndexed { i, (x, y) ->
                val px = x * size.width; val py = y * size.height
                if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
            }
            drawPath(p, ink, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (ButtonPanelRules.second(f)) Text("2", Modifier.align(Alignment.TopEnd), color = if (selected) g.onAccent else g.warn,
            fontSize = 10.sp, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
    }
}

/** W2c: a mouse with the part it plays lit (a button, or the wheel and its way). */
@Composable
internal fun MousePicture(part: ButtonPanelRules.MousePart, selected: Boolean) {
    val g = LocalGlass.current
    val ink = if (selected) g.onAccent else g.textPrimary
    val lit = if (selected) g.onAccent else g.accent
    Canvas(Modifier.width(24.dp).height(32.dp).clearAndSetSemantics { }) {
        val w = size.width; val h = size.height
        val stroke = 1.8.dp.toPx()
        val body = Size(w * 0.78f, h * 0.92f)
        val left = (w - body.width) / 2f; val top = (h - body.height) / 2f
        val split = top + body.height * 0.42f
        val r = CornerRadius(body.width / 2f, body.width / 2f)
        // the lit button: a quarter of the body above the split line
        when (part) {
            ButtonPanelRules.MousePart.LEFT -> clipRect(left, top, w / 2f, split) { drawRoundRect(lit, Offset(left, top), body, r) }
            ButtonPanelRules.MousePart.RIGHT -> clipRect(w / 2f, top, left + body.width, split) { drawRoundRect(lit, Offset(left, top), body, r) }
            else -> {}
        }
        drawRoundRect(ink, Offset(left, top), body, r, style = Stroke(stroke))
        drawLine(ink, Offset(left, split), Offset(left + body.width, split), stroke)
        drawLine(ink, Offset(w / 2f, top), Offset(w / 2f, split), stroke)
        // the wheel: lit for the middle click and the wheel; its way as an arrow head
        val wheel = Size(body.width * 0.22f, body.height * 0.2f)
        val wheelAt = Offset(w / 2f - wheel.width / 2f, top + body.height * 0.13f)
        val onWheel = part == ButtonPanelRules.MousePart.MIDDLE || part == ButtonPanelRules.MousePart.WHEEL_UP ||
            part == ButtonPanelRules.MousePart.WHEEL_DOWN
        drawRoundRect(if (onWheel) lit else g.recess, wheelAt, wheel, CornerRadius(wheel.width / 2f, wheel.width / 2f))
        drawRoundRect(ink, wheelAt, wheel, CornerRadius(wheel.width / 2f, wheel.width / 2f), style = Stroke(stroke * 0.8f))
        if (part == ButtonPanelRules.MousePart.WHEEL_UP || part == ButtonPanelRules.MousePart.WHEEL_DOWN) {
            val up = part == ButtonPanelRules.MousePart.WHEEL_UP
            val cx = w / 2f; val y0 = top + body.height * (if (up) 0.62f else 0.86f); val dy = body.height * 0.1f * (if (up) -1 else 1)
            val a = Path().apply { moveTo(cx - body.width * 0.2f, y0); lineTo(cx, y0 + dy); lineTo(cx + body.width * 0.2f, y0); close() }
            drawPath(a, lit)
        }
    }
}

/** W2d: a small copy of the game's screen (16 : 9) with the touch spot ringed; no spot yet: the screen alone. */
@Composable
internal fun TouchScreenPicture(spot: Pair<Float, Float>?, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    val shape = RoundedCornerShape(Radii.Control)
    Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).background(g.recess, shape).border(1.dp, g.textTertiary, shape)
        .clearAndSetSemantics { }) {
        Text("the game's screen", Modifier.align(Alignment.BottomStart).padding(8.dp), color = g.textSecondary,
            style = MaterialTheme.typography.labelSmall)
        if (spot != null) Canvas(Modifier.fillMaxSize()) {
            val c = Offset(spot.first * size.width, spot.second * size.height)
            drawCircle(g.accent, radius = 11.dp.toPx(), center = c, style = Stroke(3.dp.toPx()))
            drawCircle(g.accent, radius = 3.dp.toPx(), center = c)
        }
    }
}

/** G4: one badge of the badge picker in the tab's names and Button colours. On the selected option's accent fill it sits
 *  on the card's own colour, ringed (phase 1's [faceOnFill]: a badge's letter is chosen for the card, not the accent). */
@Composable
internal fun BadgePicture(b: ThorButton, look: PadLook, selected: Boolean) {
    val g = LocalGlass.current
    val hc = app.wayfinder.ui.LocalLook.current?.let { it.plain && it.highContrast } == true
    val shape = RoundedCornerShape(Radii.Chip)
    val glyph: @Composable () -> Unit = { ButtonGlyph(b, 22.dp, look = look) }
    Box(Modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        if (!selected) glyph()
        else {
            val onFill = remember(g, hc) { faceOnFill(g, hc) }
            Box(Modifier.background(Color(onFill.edge), shape).padding(1.dp).background(Color(onFill.under), shape).padding(2.dp),
                contentAlignment = Alignment.Center) { glyph() }
        }
    }
}

package app.wayfinder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.DoNotTouch
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.TouchApp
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wayfinder.ui.ButtonGlyph
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.recess

/*
 * 1.5-beta3 step G, phase 3 (mockup 7b): the part panels' pictures. As the
 * button panel's (ButtonPanelPictures.kt): none takes the focus or a touch, each sits in an option (or beside one) whose words
 * TalkBack reads, colours from the theme only, drawn for the option they sit in ([selected]: its accent fill).
 */

private val PIC = 26.dp

@Composable
private fun ink(selected: Boolean): Color { val g = LocalGlass.current; return if (selected) g.onAccent else g.textPrimary }

@Composable
private fun IconPicture(v: ImageVector, selected: Boolean) =
    Icon(v, null, Modifier.size(24.dp), tint = ink(selected))

/** A stick seen from above: its ring and its top, the top pushed by ([dx], [dy]) of the ring. */
private fun DrawScope.stick(ink: Color, dx: Float = 0f, dy: Float = 0f, centre: Offset = Offset(size.width / 2f, size.height / 2f),
                            r: Float = size.minDimension * .44f) {
    drawCircle(ink, r, centre, style = Stroke(1.8.dp.toPx()))
    drawCircle(ink, r * .42f, Offset(centre.x + dx * r * .5f, centre.y + dy * r * .5f))
}

// ── W3: what the stick does (G8) ──────────────────────────────────────────────────────────────────────────────────

/** A stick's job: the stick, a mouse, the wheel's two ways, a flick's turn, two sticks merging, four arrows. */
@Composable
internal fun StickJobPicture(job: PartPanelRules.Job, selected: Boolean) {
    val c = ink(selected)
    when (job) {
        PartPanelRules.Job.STICK -> Canvas(Modifier.size(PIC).clearAndSetSemantics { }) { stick(c) }
        PartPanelRules.Job.MOUSE -> IconPicture(Icons.Rounded.Mouse, selected)
        PartPanelRules.Job.SCROLL -> IconPicture(Icons.Rounded.SwapVert, selected)
        PartPanelRules.Job.FLICK -> Canvas(Modifier.size(PIC).clearAndSetSemantics { }) {
            // a flick: the view turns at once, an arc of most of a turn with its arrow head
            val r = size.minDimension * .4f
            val mid = Offset(size.width / 2f, size.height / 2f)
            val sw = 1.8.dp.toPx()
            drawArc(c, -60f, 280f, false, Offset(mid.x - r, mid.y - r), Size(2 * r, 2 * r), style = Stroke(sw, cap = StrokeCap.Round))
            val t = Math.toRadians(220.0)
            val end = Offset(mid.x + (r * kotlin.math.cos(t)).toFloat(), mid.y + (r * kotlin.math.sin(t)).toFloat())
            // its head: two wings back along the turn (clockwise: the way is (-sin, cos))
            val head = 4.dp.toPx() * .7f
            val bx = kotlin.math.sin(t).toFloat(); val by = -kotlin.math.cos(t).toFloat()      // backwards
            val px = -by; val py = bx                                                           // across
            drawLine(c, end, Offset(end.x + head * (bx + px), end.y + head * (by + py)), sw, cap = StrokeCap.Round)
            drawLine(c, end, Offset(end.x + head * (bx - px), end.y + head * (by - py)), sw, cap = StrokeCap.Round)
            drawCircle(c, r * .22f, mid)
        }
        PartPanelRules.Job.OTHER -> Canvas(Modifier.width(34.dp).height(PIC).clearAndSetSemantics { }) {
            val r = size.height * .36f
            stick(c, centre = Offset(r + 1.dp.toPx(), size.height / 2f), r = r)
            stick(c, centre = Offset(size.width - r - 1.dp.toPx(), size.height / 2f), r = r)
        }
        PartPanelRules.Job.DIRECTIONS -> IconPicture(Icons.Rounded.OpenWith, selected)
    }
}

/** W3b: the stick's circle with the button each direction presses (up, down, left, right). */
@Composable
internal fun StickDirectionsPicture(bs: List<ThorButton>, look: PadLook, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    Box(modifier.size(112.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(64.dp)) { stick(g.textSecondary) }
        val at = listOf(0 to -42, 0 to 42, -42 to 0, 42 to 0)
        bs.take(4).forEachIndexed { i, b ->
            Box(Modifier.offset(at[i].first.dp, at[i].second.dp)) { ButtonGlyph(b, 24.dp, look = look) }
        }
    }
}

// ── W3a: the stick's feel (G5) ────────────────────────────────────────────────────────────────────────────────────

/** A deadzone: the stick's ring, and the middle it ignores (a filled ring that grows; Usual: a dot). */
@Composable
internal fun DeadzonePicture(dead: Int, selected: Boolean) {
    val c = ink(selected)
    Canvas(Modifier.size(PIC).clearAndSetSemantics { }) {
        val r = size.minDimension * .46f
        val mid = Offset(size.width / 2f, size.height / 2f)
        drawCircle(c, r, mid, style = Stroke(1.6.dp.toPx()))
        if (dead == 0) drawCircle(c, 1.6.dp.toPx(), mid)
        else drawCircle(c.copy(alpha = .55f), r * PartPanelRules.deadRing(dead), mid)
    }
}

/** Full at: the ring where the stick counts as pushed all the way (dashed beyond it). */
@Composable
internal fun FullAtPicture(full: Int, selected: Boolean) {
    val c = ink(selected)
    Canvas(Modifier.size(PIC).clearAndSetSemantics { }) {
        val r = size.minDimension * .46f
        val mid = Offset(size.width / 2f, size.height / 2f)
        drawCircle(c.copy(alpha = .45f), r, mid, style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f))))
        drawCircle(c, r * full.coerceIn(50, 100) / 100f, mid, style = Stroke(2.dp.toPx()))
    }
}

/** A response: how far the game's stick goes for a push (the engine's curve). */
@Composable
internal fun CurvePicture(curve: Int, selected: Boolean) {
    val c = ink(selected)
    Canvas(Modifier.size(PIC).clearAndSetSemantics { }) {
        val w = size.width; val h = size.height
        drawLine(c.copy(alpha = .45f), Offset(0f, h), Offset(w, h), 1.dp.toPx())
        drawLine(c.copy(alpha = .45f), Offset(0f, 0f), Offset(0f, h), 1.dp.toPx())
        val p = Path()
        for (i in 0..16) {
            val x = i / 16f
            val px = x * w; val py = h - PartPanelRules.curve(curve, x) * h
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        drawPath(p, c, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ── W4: the trigger's travel (G5) ─────────────────────────────────────────────────────────────────────────────────

/** The trigger's travel: what the game gets along the pull, with the start and full marks (live: it follows the rows). */
@Composable
internal fun TriggerTravelPicture(start: Int, full: Int, digital: Boolean, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    val pts = remember(start, full, digital) { PartPanelRules.travel(start, full, digital) }
    Canvas(modifier.fillMaxWidth().height(40.dp).clearAndSetSemantics { }) {
        val w = size.width; val h = size.height
        val pad = 4.dp.toPx()
        drawRoundRect(g.recess, Offset(0f, 0f), Size(w, h), CornerRadius(8.dp.toPx()))
        val p = Path()
        pts.forEachIndexed { i, (x, y) ->
            val px = pad + x * (w - 2 * pad); val py = h - pad - y * (h - 2 * pad)
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        drawPath(p, g.accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // the marks: where it starts and where it is full
        for ((x, _) in pts.drop(1).dropLast(1)) {
            val px = pad + x * (w - 2 * pad)
            drawLine(g.textSecondary, Offset(px, pad), Offset(px, h - pad), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        }
    }
}

// ── W5: the whole D-pad ───────────────────────────────────────────────────────────────────────────────────────────

/** The whole D-pad: the cross alone; the cross and the left stick trading places; the cross with the stick moving too. */
@Composable
internal fun DpadWholePicture(mode: Int, selected: Boolean) {
    val c = ink(selected)
    val arrow = PartPanelRules.dpadArrow(mode)
    Canvas(Modifier.width(52.dp).height(PIC).clearAndSetSemantics { }) {
        val h = size.height
        val arm = h * .16f
        // the cross
        val cx = if (arrow == PartPanelRules.DpadArrow.NONE) size.width / 2f else h * .5f
        val cy = h / 2f
        val r = 2.dp.toPx()
        drawRoundRect(c, Offset(cx - arm, cy - 3 * arm), Size(2 * arm, 6 * arm), CornerRadius(r))
        drawRoundRect(c, Offset(cx - 3 * arm, cy - arm), Size(6 * arm, 2 * arm), CornerRadius(r))
        if (arrow == PartPanelRules.DpadArrow.NONE) return@Canvas
        // the stick on the right, an arrow between: both ways (swapped) or one way (the stick moves too)
        stick(c, centre = Offset(size.width - h * .5f, cy), r = h * .4f)
        val x0 = cx + 3.6f * arm; val x1 = size.width - h * .95f
        val sw = 1.6.dp.toPx(); val head = 3.dp.toPx()
        drawLine(c, Offset(x0, cy), Offset(x1, cy), sw, cap = StrokeCap.Round)
        drawLine(c, Offset(x1, cy), Offset(x1 - head, cy - head), sw, cap = StrokeCap.Round)
        drawLine(c, Offset(x1, cy), Offset(x1 - head, cy + head), sw, cap = StrokeCap.Round)
        if (arrow == PartPanelRules.DpadArrow.SWAP) {
            drawLine(c, Offset(x0, cy), Offset(x0 + head, cy - head), sw, cap = StrokeCap.Round)
            drawLine(c, Offset(x0, cy), Offset(x0 + head, cy + head), sw, cap = StrokeCap.Round)
        }
    }
}

// ── W6: the gyro (G8) ─────────────────────────────────────────────────────────────────────────────────────────────

/** What the gyro moves: nothing, the pointer, the right stick, the left stick (its side marked). */
@Composable
internal fun GyroModePicture(m: GyroMode, selected: Boolean) {
    val c = ink(selected)
    when (m) {
        GyroMode.OFF -> IconPicture(Icons.Rounded.Block, selected)
        GyroMode.MOUSE -> IconPicture(Icons.Rounded.Mouse, selected)
        GyroMode.RIGHT_STICK, GyroMode.LEFT_STICK -> SidedStick(if (m == GyroMode.RIGHT_STICK) "R" else "L", c)
    }
}

/** A stick with its side's letter beside it ("L", "R"). */
@Composable
private fun SidedStick(side: String, c: Color) {
    Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        if (side == "L") Text(side, color = c, fontSize = 10.sp, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
        Canvas(Modifier.size(22.dp)) { stick(c) }
        if (side == "R") Text(side, color = c, fontSize = 10.sp, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
    }
}

/** When the gyro works: always, a held button, a toggle, off while held, a trigger pulled all the way or half, a finger. */
@Composable
internal fun GyroOnPicture(o: GyroOn, selected: Boolean) {
    val c = ink(selected)
    when (o) {
        GyroOn.ALWAYS -> IconPicture(Icons.Rounded.AllInclusive, selected)
        GyroOn.HOLD -> IconPicture(Icons.Rounded.PanTool, selected)
        GyroOn.TOGGLE -> IconPicture(Icons.Rounded.ToggleOn, selected)
        GyroOn.OFF_WHILE_HOLD -> IconPicture(Icons.Rounded.DoNotTouch, selected)
        GyroOn.TRIGGER_FULL, GyroOn.TRIGGER_HALF -> Canvas(Modifier.width(16.dp).height(PIC).clearAndSetSemantics { }) {
            // a trigger seen from the side, pulled: its travel filled all the way or half
            val w = size.width; val h = size.height
            val rr = CornerRadius(w / 2f)
            val fill = if (o == GyroOn.TRIGGER_FULL) 1f else .5f
            drawRoundRect(c.copy(alpha = .3f), Offset(0f, 0f), Size(w, h), rr)
            drawRoundRect(c, Offset(0f, h * (1f - fill)), Size(w, h * fill), rr)
            drawRoundRect(c, Offset(0f, 0f), Size(w, h), rr, style = Stroke(1.4.dp.toPx()))
        }
        GyroOn.TOUCH -> IconPicture(Icons.Rounded.TouchApp, selected)
    }
}

/** Steadiness: a shaky line that calms down from Off to Most. */
@Composable
internal fun SteadyPicture(level: Int, selected: Boolean) {
    val c = ink(selected)
    val a = PartPanelRules.shake(level)
    Canvas(Modifier.width(40.dp).height(18.dp).clearAndSetSemantics { }) {
        val w = size.width; val mid = size.height / 2f; val amp = size.height * .42f * a
        val p = Path()
        for (i in 0..24) {
            val x = i / 24f
            val y = mid + amp * kotlin.math.sin(x * 6f * Math.PI.toFloat()) * (if (i % 2 == 0) 1f else .7f)
            if (i == 0) p.moveTo(0f, y) else p.lineTo(x * w, y)
        }
        drawPath(p, c, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Left / right comes from: turn and tilt, turn (a swivel chair), tilt (a steering wheel). */
@Composable
internal fun GyroAxisPicture(a: GyroAxis, selected: Boolean) {
    val c = ink(selected)
    when (a) {
        GyroAxis.BOTH -> IconPicture(Icons.Rounded.ScreenRotation, selected)
        GyroAxis.TURN -> IconPicture(Icons.Rounded.Chair, selected)
        GyroAxis.TILT -> Canvas(Modifier.size(PIC).clearAndSetSemantics { }) {
            val r = size.minDimension * .44f
            val mid = Offset(size.width / 2f, size.height / 2f)
            val sw = 1.8.dp.toPx()
            drawCircle(c, r, mid, style = Stroke(sw))
            drawCircle(c, r * .22f, mid)
            for (deg in listOf(90.0, 210.0, 330.0)) {
                val t = Math.toRadians(deg)
                drawLine(c, mid, Offset(mid.x + (r * kotlin.math.cos(t)).toFloat(), mid.y + (r * kotlin.math.sin(t)).toFloat()), sw)
            }
        }
    }
}

// ── W7: a controller's motion aim ─────────────────────────────────────────────────────────────────────────────────

/** The stick the motion moves: none, the left one, the right one. */
@Composable
internal fun MotionStickPicture(stick: Int, selected: Boolean) {
    val c = ink(selected)
    when (stick) {
        1 -> SidedStick("L", c)
        2 -> SidedStick("R", c)
        else -> IconPicture(Icons.Rounded.Block, selected)
    }
}

/** The motion's direction: as it is, left-right reversed, up-down reversed, both reversed. */
@Composable
internal fun MotionDirPicture(flags: Int, selected: Boolean) {
    val (lr, ud) = PartPanelRules.reversed(flags)
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        if (!lr && !ud) IconPicture(Icons.Rounded.OpenWith, selected)
        if (lr) IconPicture(Icons.Rounded.SwapHoriz, selected)
        if (ud) IconPicture(Icons.Rounded.SwapVert, selected)
    }
}

// ── W8: a controller's own part ───────────────────────────────────────────────────────────────────────────────────

/** A part's first choice: itself (its own name), another button, nothing, another of its parts. */
@Composable
internal fun PartChoicePicture(c: PartPanelRules.PartChoice, own: String, selected: Boolean) {
    when (c) {
        PartPanelRules.PartChoice.ITSELF, PartPanelRules.PartChoice.OTHER_PART -> Box(Modifier.size(PIC).clearAndSetSemantics { },
            contentAlignment = Alignment.Center) {
            val k = ink(selected)
            Canvas(Modifier.fillMaxSize()) { drawCircle(k, size.minDimension * .46f, style = Stroke(1.6.dp.toPx())) }
            Text(own, color = k, fontSize = 9.sp, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        PartPanelRules.PartChoice.BUTTON -> IconPicture(Icons.Rounded.SportsEsports, selected)
        PartPanelRules.PartChoice.NOTHING -> IconPicture(Icons.Rounded.Block, selected)
    }
}

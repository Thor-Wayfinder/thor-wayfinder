package app.wayfinder.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wayfinder.ThorButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * 1.5-beta3 b3zb (2026-11-29: "X reset but pressed for 3 second with a visual timer like a circle and haptic feedback"):
 * a reset that is held, not pressed twice. One [ResetHold] per page: what is held, and a ring that fills around it for the
 * hold's length (app.wayfinder.GameKeys.RESET_HOLD_MS). A light tick when the hold starts; held to the end (still held), a
 * clear tick and the reset; let go earlier, nothing happens and the ring empties. Both haptics go through the view
 * (performHapticFeedback), so Android's own touch feedback setting decides whether they are felt, as for the keyboard's keys.
 * [HoldButton]: the Reset button itself, held by touch or by A the same way (the ring around its button badge).
 */

/** A page's hold-to-reset. [ring] = how full the ring around [what] is now (0 to 1; read it while drawing, so only the drawing
 *  follows the fill). [start] on the press, [release] on the release or when what it resets is gone. */
@Stable
class ResetHold internal constructor(private val scope: CoroutineScope, private val view: android.view.View, private val holdMs: Long,
                                     private val emptyMs: Long) {
    private val fill = Animatable(0f)
    /** What is being held now (null: nothing). */
    var held by mutableStateOf<Any?>(null)
        private set
    /** What the ring is drawn around (stays while it empties after an early release). */
    private var shown by mutableStateOf<Any?>(null)
    private var job: Job? = null
    /** When the last hold reached its end (uptime ms): the touch's own tap that follows it does nothing. */
    var doneAt = 0L
        private set

    fun ring(what: Any): Float = if (shown == what) fill.value else 0f

    /** The hold of [what] starts (a repeat of the same press does nothing): the light tick, the ring fills, then [act]. */
    fun start(what: Any, act: () -> Unit) {
        if (held == what) return
        job?.cancel()
        held = what; shown = what
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        job = scope.launch {
            fill.snapTo(0f)
            fill.animateTo(1f, tween(holdMs.toInt(), easing = LinearEasing))
            // held to the end: reset now, while the button is still down
            held = null
            doneAt = android.os.SystemClock.uptimeMillis()
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            act()
            fill.snapTo(0f); shown = null
        }
    }

    /** Let go, or what it resets changed: true when it was still filling (cancelled, nothing reset: the ring empties). */
    fun release(): Boolean {
        if (held == null) return false
        job?.cancel(); held = null
        job = scope.launch { fill.animateTo(0f, tween(emptyMs.toInt())); shown = null }
        return true
    }

    /** A hold reached its end since [t] (uptime ms; 0 = never): the touch's own tap on that release does nothing. */
    fun doneSince(t: Long): Boolean = t > 0L && doneAt >= t

    /** What the page does when a Reset button of [what] is let go early (it says to hold it); set by the page. */
    var onShort: (Any) -> Unit = {}
    fun short(what: Any) = onShort(what)
}

/** The page's [ResetHold] (released when the page goes). */
@Composable
fun rememberResetHold(holdMs: Long, emptyMs: Long): ResetHold {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val h = remember(scope, view) { ResetHold(scope, view, holdMs, emptyMs) }
    DisposableEffect(h) { onDispose { h.release() } }
    return h
}

/** The ring itself in [DrawScope]: a faint full track and the filled part from the top, clockwise, in [color]; nothing at 0.
 *  [topLeft] / [size]: the box it is drawn in (a circle in a square; an oval around a long part). */
fun DrawScope.drawHoldRing(fill: Float, color: Color, track: Color, topLeft: Offset, size: Size, width: Float) {
    if (fill <= 0f) return
    val st = Stroke(width, cap = StrokeCap.Round)
    drawArc(track, 0f, 360f, false, topLeft, size, style = Stroke(width))
    drawArc(color, -90f, 360f * fill, false, topLeft, size, style = st)
}

/**
 * The Reset button that is held ([what]: the page's hold it starts, [onDone] what it resets): held [ResetHold]'s time by touch
 * or by A it resets, its badge ([hint], the hand's X) ringed while it fills; let go earlier, [onShort] (the line saying to
 * hold it). TalkBack gets "Reset" as an action (a hold is hard to do there). The danger colour, as every Reset.
 */
@Composable
fun HoldButton(text: String, hold: ResetHold, what: Any, onDone: () -> Unit, onShort: () -> Unit, modifier: Modifier = Modifier,
               size: ButtonSize = ButtonSize.COMPACT, hint: ThorButton? = ThorButton.X, focusRequester: FocusRequester? = null) {
    val g = LocalGlass.current
    val done by rememberUpdatedState(onDone)
    val short by rememberUpdatedState(onShort)
    val target by rememberUpdatedState(what)
    // when the finger last went down on it: a tap after a hold that reached its end says nothing
    val downAt = remember { longArrayOf(0L) }
    // A went down on this button (its release, here, ends the hold): a release that comes from elsewhere is not ours, and
    // the focus leaving it while A is held (its release would go elsewhere) or the button going away ends the hold
    val aDown = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { if (aDown[0]) { aDown[0] = false; hold.release() } } }
    FocusableGlass(onClick = { if (!hold.doneSince(downAt[0])) short() }, radius = size.radius, focusRequester = focusRequester,
        contentAlignment = Alignment.Center,
        modifier = modifier
            // A held on the button: the same hold as X (the gate never sees it, so a quick A is the short press below)
            .onFocusChanged { if (!it.hasFocus && aDown[0]) { aDown[0] = false; hold.release() } }
            .onPreviewKeyEvent { e ->
                if (!ReleaseGate.isSelect(e)) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> { if (e.nativeKeyEvent.repeatCount == 0) { aDown[0] = true; hold.start(target) { done() } }; true }
                    KeyEventType.KeyUp -> { if (aDown[0]) { aDown[0] = false; if (hold.release()) short() }; true }
                    else -> false
                }
            }
            // a finger held on it: the same hold; a move (a scroll) or a release before the end cancels it (the tap that
            // follows says to hold it)
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    downAt[0] = android.os.SystemClock.uptimeMillis()
                    hold.start(target) { done() }
                    // (finally: the button going away while the finger is down ends the hold too)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            if ((ch.position - down.position).getDistance() > slop) break
                        }
                    } finally { hold.release() }
                }
            }
            .semantics { customActions = listOf(CustomAccessibilityAction(tr(text)) { done(); true }) }) {
        Row(Modifier.padding(horizontal = size.padH, vertical = size.padV), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GlyphText(text, color = g.danger, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hint != null) Box(Modifier.size(RING_BOX_DP.dp), contentAlignment = Alignment.Center) {
                KeyHint(hint)
                Canvas(Modifier.fillMaxSize()) {
                    val w = RING_LINE_DP.dp.toPx()
                    drawHoldRing(hold.ring(target), g.danger, g.track, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), w)
                }
            }
        }
    }
}

/** The ring's box around the button badge (dp): the badge is 22 dp, the ring just outside it. */
private const val RING_BOX_DP = 30
/** The ring's line (dp). */
private const val RING_LINE_DP = 3

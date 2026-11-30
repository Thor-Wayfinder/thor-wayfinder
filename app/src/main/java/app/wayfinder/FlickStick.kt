package app.wayfinder

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 1.5-beta3 (GitHub D#117): flick stick, pure (FlickStickTest). A stick set to Flick ([StickUse.FLICK]) moves the
 * virtual mouse sideways only:
 * - pushed out past [ON] (from the middle), the view turns to where the stick points, forward being up: a flick of that
 *   angle, spread over [FLICK_MS] so the game sees a fast turn, not a jump;
 * - held out, turning the stick turns the view by the same angle at once (a full circle of the stick = a full turn);
 * - back under [OFF], it stops (the gap between [ON] and [OFF] keeps the edge from flickering).
 * [turn] = the mouse pixels of one full turn in that game.
 */
object FlickStick {
    const val ON = .9f
    const val OFF = .7f
    const val FLICK_MS = 100L

    class State {
        var out = false
        var lastAngle = 0f
        /** The flick still to move (px, signed), of [flickTotal] started at [flickStart]. */
        var flickLeft = 0
        var flickTotal = 0
        var flickStart = 0L
        /** Sub-pixel rest carried to the next step. */
        var rest = 0f
        val idle get() = !out && flickLeft == 0
    }

    /** The stick's angle, radians: 0 up (forward), + to the right. Its x and y: −1..1, y + down. */
    fun angle(x: Float, y: Float): Float = atan2(x, -y)

    /** The pixels to move now (+ right). [turn] 0 = not a flick stick any more: everything stops. */
    fun step(s: State, x: Float, y: Float, turn: Int, now: Long): Int {
        if (turn <= 0) { s.out = false; s.flickLeft = 0; s.rest = 0f; return 0 }
        val m = hypot(x, y)
        val a = angle(x, y)
        var px = 0f
        val perRad = turn / (2 * PI).toFloat()
        when {
            !s.out && m > ON -> {
                s.out = true; s.lastAngle = a
                s.flickTotal = (a * perRad).roundToInt(); s.flickLeft = s.flickTotal; s.flickStart = now
            }
            s.out && m < OFF -> s.out = false
            s.out -> {
                var d = a - s.lastAngle
                if (d > PI) d -= (2 * PI).toFloat() else if (d < -PI) d += (2 * PI).toFloat()
                s.lastAngle = a
                px += d * perRad
            }
        }
        if (s.flickLeft != 0) {
            val done = ((now - s.flickStart).toFloat() / FLICK_MS).coerceIn(0f, 1f)
            val moved = s.flickTotal - s.flickLeft
            val stepPx = if (done >= 1f) s.flickLeft else (s.flickTotal * done).roundToInt() - moved
            px += stepPx; s.flickLeft -= stepPx
        }
        s.rest += px
        val out = s.rest.toInt()
        s.rest -= out
        return out
    }
}

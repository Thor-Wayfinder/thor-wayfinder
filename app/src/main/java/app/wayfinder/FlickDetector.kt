package app.wayfinder

/**
 * Stick FLICKS for Home/Back combos ("Home + right stick ↑" = controller to the top screen).
 * Fed raw stick axes (evdev ±32767; Y up = negative): a flick fires once when a stick passes
 * 60 % of its range, in its dominant direction, and re-arms only once the stick is back under
 * 40 % — so holding it pushed fires once, and a stick resting slightly off-centre never does.
 *
 * 1.5-beta3 (swap_touch C4): a stick let go springs back through the centre and can overshoot past 60 % the other way
 * (the Thor's stick node has fuzz 0 / flat 15: nothing filters it). That rebound re-armed the stick and fired the OPPOSITE
 * flick 15-40 ms later: Home + right stick down sent the controller down, then up (6/6 on the Thor). Now the opposite
 * direction of a stick's last flick within [REBOUND_MS] is the rebound, not a flick: nothing fires, and the stick re-arms
 * only once back under 40 %. The same direction twice (a double flick) and any other direction still fire at once.
 * b3x review: the window runs from the stick's last flick AND again from when it came back under 40 % after it (the let go):
 * a push held long before the let go springs back the same way.
 * [now]: the clock in ms (tests pass their own).
 */
class FlickDetector(private val now: () -> Long = android.os.SystemClock::uptimeMillis, private val onFlick: (ThorButton) -> Unit) {
    private val x = IntArray(2); private val y = IntArray(2)   // [0] left stick, [1] right stick
    private val armed = booleanArrayOf(true, true)
    private val lastFire = arrayOfNulls<ThorButton>(2)          // swap_touch C4: each stick's last flick and when
    private val lastAt = LongArray(2)                           // the flick's time, then the time it came back under 40 %

    fun onAbs(code: Int, value: Int) {
        if (disarmAsked) { disarmAsked = false; x.fill(0); y.fill(0); armed.fill(false); lastFire.fill(null) }
        val s = when (code) {
            ThorInput.ABS_LX -> { x[0] = value; 0 }
            ThorInput.ABS_LY -> { y[0] = value; 0 }
            ThorInput.ABS_RX -> { x[1] = value; 1 }
            ThorInput.ABS_RY -> { y[1] = value; 1 }
            else -> return
        }
        val ax = Math.abs(x[s]); val ay = Math.abs(y[s])
        val mag = maxOf(ax, ay)
        if (!armed[s]) {
            if (mag < ThorInput.STICK_MAX * 0.4) {
                armed[s] = true
                // b3x review: the spring back comes 15-40 ms after the LET GO, however long the push was held: the window
                // starts again here, when the stick is back under 40 % (it was timed from the fire only: a push held 250 ms
                // or more still fired the opposite send)
                if (lastFire[s] != null) lastAt[s] = now()
            }
            return
        }
        if (mag <= ThorInput.STICK_MAX * 0.6) return
        armed[s] = false
        val b = if (ay >= ax) {
            if (y[s] < 0) (if (s == 1) ThorButton.RS_UP else ThorButton.LS_UP) else (if (s == 1) ThorButton.RS_DOWN else ThorButton.LS_DOWN)
        } else {
            if (x[s] < 0) (if (s == 1) ThorButton.RS_LEFT else ThorButton.LS_LEFT) else (if (s == 1) ThorButton.RS_RIGHT else ThorButton.LS_RIGHT)
        }
        val t = now()
        if (isRebound(lastFire[s], lastAt[s], b, t)) return     // the spring back: not a flick (still disarmed until < 40 %)
        lastFire[s] = b; lastAt[s] = t
        onFlick(b)
    }

    /** Forget the sticks (a new stream, or the layer switched): everything re-armed at rest. */
    fun reset() { x.fill(0); y.fill(0); armed.fill(true); lastFire.fill(null) }

    /**
     * 1.5-beta3 step M review fix (F5): a gate just opened (the AYN button's hold). This detector saw the sticks only while
     * gated, so a stick pushed since before (a walk, an aim) would read as a flick at its first line. From the next line on,
     * each stick fires only after it has been back under 40 %: a stick at rest re-arms at its first line, a stick still
     * pushed fires nothing until let go. Any thread: the next [onAbs] applies it.
     */
    fun disarm() { disarmAsked = true }
    @Volatile private var disarmAsked = false

    companion object {
        /** swap_touch C4: a flick opposite to the stick's last one this soon after it is the stick springing back. */
        const val REBOUND_MS = 250L

        /** Pure (FlickDetectorTest): [b] at [t] is the rebound of [last], fired (or last back under 40 % after it) at [lastAt]. */
        fun isRebound(last: ThorButton?, lastAt: Long, b: ThorButton, t: Long): Boolean =
            last != null && opposite(last) == b && t - lastAt in 0 until REBOUND_MS

        /** The stick direction facing [b] (null for a button that isn't a stick direction). */
        fun opposite(b: ThorButton): ThorButton? = when (b) {
            ThorButton.RS_UP -> ThorButton.RS_DOWN; ThorButton.RS_DOWN -> ThorButton.RS_UP
            ThorButton.RS_LEFT -> ThorButton.RS_RIGHT; ThorButton.RS_RIGHT -> ThorButton.RS_LEFT
            ThorButton.LS_UP -> ThorButton.LS_DOWN; ThorButton.LS_DOWN -> ThorButton.LS_UP
            ThorButton.LS_LEFT -> ThorButton.LS_RIGHT; ThorButton.LS_RIGHT -> ThorButton.LS_LEFT
            else -> null
        }
    }
}

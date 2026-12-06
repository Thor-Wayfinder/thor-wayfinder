package app.wayfinder

/**
 * 1.5-beta4 (O-Y-2, H10 A, "player 1 speaks first"). After each write of AYN's screen lock, AYN's own service sends a
 * key from its virtual keyboard (~130-660 ms later), and a game that deals its players by each pad's first event
 * (RetroArch) could give player 1 to whoever spoke first. So just before the write ([PServiceBridge.exec] sees it,
 * [AynLockRules.isWrite]) the app asks the helper for a hello round ("E hello"): every pad games see says a harmless
 * hello (wfpad / wfhid "y": a 1-step trigger nudge and back, under any game's threshold), in player order.
 */
internal object HelloRules {
    /** The Thor's own controller: the input layer's copy (wfpad). */
    const val COPY = "@copy"
    /** Between two pads' hellos, and between two looks at the focused task. */
    const val GAP_MS = 15L
    /** How long after the round the focused task is watched (a change = one more round). */
    const val WATCH_MS = 800L

    /** Who says hello, in order: the controllers (id, player number; 0 = none yet, left out) by number, with the Thor's
     *  copy at its own place [thorNo] (0 = docked: the copy plays for the docked controller, so first; −1 = not said
     *  yet: first). Without the copy ([copyUp] false) the Thor's controller is AYN's own pad, which can't say hello:
     *  nobody after it speaks (they would come before it), so the round stops at its place. */
    fun order(pads: List<Pair<String, Int>>, thorNo: Int, copyUp: Boolean): List<String> {
        val ps = pads.filter { it.second > 0 }.sortedBy { it.second }
        if (!copyUp) return if (thorNo > 0) ps.takeWhile { it.second < thorNo }.map { it.first } else ps.map { it.first }
        val at = if (thorNo > 0) ps.count { it.second < thorNo } else 0
        return ps.take(at).map { it.first } + COPY + ps.drop(at).map { it.first }
    }

    /** The focused (screen, task) changed since the round: both known and different. */
    fun moved(from: Pair<Int, Int>?, now: Pair<Int, Int>?): Boolean = from != null && now != null && from != now
}

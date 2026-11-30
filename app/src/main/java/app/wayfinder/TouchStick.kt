package app.wayfinder

/**
 * 1.5-beta3 step G (phase 6, mockup 7b "Touch the screen"): a touch
 * button's spot picked with the stick. The Touch picker's second way ("Pick it with the stick · A sets"): a crosshair on the
 * game's screen, moved by the left stick (and the D-pad, slowly, for the last few pixels); A sets the spot there, B (or Home,
 * or Back) cancels; the tap way stays as it was. The overlay is TouchTaps' ([TouchTaps.pickWithStick]); A and B come through
 * the page's capture (as listening does), the stick through the page's window (MainActivity, before its stick-to-D-pad
 * adapter). The same stored value as the tap: [RemapTarget.Touch] in permille. Pure Kotlin (StickPickTest).
 */
internal object StickPickRules {
    /** Its own switch (study 5.1: "its own small step, behind its own switch"): false hides the row, and nothing else
     *  changes (the tap way never reads it). On, as mockup 7b draws it. */
    const val ON = true

    /** The Touch picker's row (mockup 7b's words): [set] = the name of the button that confirms (A on the Thor; the hand's
     *  names, as every hint: Say.menu). */
    fun row(set: String) = "Pick it with the stick · $set sets"
    /** The picker's line while the crosshair is up (the game's screen may be the other one); [back] = the back button's. */
    fun pageLine(set: String, back: String) = "Move the crosshair on the game's screen with the stick. $set sets it, $back cancels."
    /** The overlay's hint, on the game's screen. */
    fun hint(set: String, back: String) = "Move it with the stick · $set sets · $back cancels"

    /** A stick inside this (of its range) is at rest. */
    const val DEAD = 0.2f
    /** Pushed all the way, the crosshair crosses the screen (1000 permille) in this many ms. */
    const val FULL_MS = 1200f
    /** The D-pad moves it at this share of full speed: the last few pixels. */
    const val SLOW = 0.12f
    /** A move's frame (ms), and the longest step one frame may take (a late frame never jumps). */
    const val FRAME_MS = 16L
    const val MAX_STEP_MS = 50L
    /** It goes by itself after this long with no move (B, Home or the page going end it before). */
    const val IDLE_MS = 30_000L

    /** Where the crosshair starts: the spot set now, else the middle of the screen. */
    fun start(t: RemapTarget.Touch?): Pair<Float, Float> =
        if (t == null) 500f to 500f else t.x.coerceIn(0, 1000).toFloat() to t.y.coerceIn(0, 1000).toFloat()

    /** One axis of the stick ([a], -1..1) as a speed in permille per ms: nothing inside [DEAD], then a curve (squared, so a
     *  small push moves finely) up to full speed. */
    fun speed(a: Float): Float {
        val m = Math.abs(a).coerceAtMost(1f)
        if (m <= DEAD) return 0f
        val t = (m - DEAD) / (1f - DEAD)
        return Math.signum(a) * t * t * (1000f / FULL_MS)
    }

    /** The crosshair's speed (permille per ms, x then y; y down = positive as on the screen) from a controller's left stick
     *  ([x], [y]) and D-pad ([hx], [hy]): the stick when it is pushed, else the D-pad's slow move. */
    fun velocity(x: Float, y: Float, hx: Float, hy: Float): Pair<Float, Float> {
        val sx = speed(x); val sy = speed(y)
        if (sx != 0f || sy != 0f) return sx to sy
        val slow = SLOW * (1000f / FULL_MS)
        fun hat(h: Float) = if (h > 0.5f) slow else if (h < -0.5f) -slow else 0f
        return hat(hx) to hat(hy)
    }

    /** Several controllers: the one pushed hardest moves it (another one's idle report never stops a held push). */
    fun strongest(vs: Collection<Pair<Float, Float>>): Pair<Float, Float> =
        vs.maxByOrNull { (a, b) -> a * a + b * b } ?: (0f to 0f)

    /** The crosshair after [dtMs] at speed ([vx], [vy]): kept on the screen (0..1000 both ways); a late frame counts
     *  [MAX_STEP_MS] at most. */
    fun step(x: Float, y: Float, vx: Float, vy: Float, dtMs: Long): Pair<Float, Float> {
        val dt = dtMs.coerceIn(0L, MAX_STEP_MS).toFloat()
        return (x + vx * dt).coerceIn(0f, 1000f) to (y + vy * dt).coerceIn(0f, 1000f)
    }

    /** The spot set where the crosshair is (whole permille, as a tap's). */
    fun spot(x: Float, y: Float): Pair<Int, Int> = Math.round(x).coerceIn(0, 1000) to Math.round(y).coerceIn(0, 1000)

    /** The permille spot on a screen [w] x [h] pixels: the very pixel the finger goes down on ([TouchTaps.finger]). */
    fun px(x: Float, y: Float, w: Float, h: Float): Pair<Float, Float> = (x / 1000f * (w - 1)) to (y / 1000f * (h - 1))

    /** The overlay's hint sits at the top of the screen, unless the crosshair is up there (then at the bottom). */
    fun hintOnTop(y: Float): Boolean = y >= 250f

    /** A press while the crosshair is up ([b], pressed, a position as the capture says it): what it does. [set] / [back]
     *  = the positions doing the menu's confirm and back jobs on the controller in hand (ButtonNames.menuPos: A and B on
     *  the Thor, swapped with Xbox menus). Home and Back cancel too. Every other button does nothing (the capture swallows
     *  it: nothing reaches the page or the game). */
    enum class Press { SET, CANCEL, NONE }
    fun press(b: ThorButton, set: ThorButton = ThorButton.A, back: ThorButton = ThorButton.B): Press = when (b) {
        set -> Press.SET
        back, ThorButton.HOME, ThorButton.BACK -> Press.CANCEL
        else -> Press.NONE
    }
}

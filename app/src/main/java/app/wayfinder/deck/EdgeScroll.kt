package app.wayfinder.deck

/**
 * 1.5.1 (disc): GitHub D164, the trackpad's scroll strip (Keyboard & mouse, Mouse mode only, off by default). A one-finger
 * drag that STARTS along the pad's right edge scrolls like a mouse wheel (the two-finger scroll's numbers and direction); a
 * tap there still clicks. Pure (EdgeScrollTest); the two-finger scroll shares [steps] and [wheel].
 */
internal object EdgeScroll {
    const val STRIP_DP = 40f
    /** On a narrow pad the strip takes at most this share of its width. */
    const val MAX_SHARE = 0.2f
    /** Finger travel (px) per wheel step: the two-finger scroll's, as before. */
    const val STEP_PX = 40f

    fun stripPx(widthPx: Float, density: Float): Float = minOf(STRIP_DP * density, widthPx * MAX_SHARE)

    /** Does a gesture that starts at [x] (px from the pad's left) start in the strip? */
    fun starts(x: Float, widthPx: Float, density: Float, on: Boolean): Boolean =
        on && widthPx > 0f && x >= widthPx - stripPx(widthPx, density)

    /** [steps] whole wheel steps, [rest] the travel kept for the next move. */
    data class Acc(val steps: Int, val rest: Float)

    fun steps(acc: Float, dy: Float, step: Float = STEP_PX): Acc {
        val total = acc + dy
        val n = (total / step).toInt()
        return Acc(n, total - n * step)
    }

    /** The wheel's direction for [steps] of finger travel (down = content up, as the two-finger scroll always did). */
    fun wheel(steps: Int): Int = -steps
}

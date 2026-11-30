package app.wayfinder.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb

/**
 * 1.5-beta3 step M (F27, GitHub D#123): the combo list while you hold Home, Back or AYN (and Hints & pop-ups' Show it, its one
 * builder). Two looks: [LIST], today's table, and [CARDS], each combo a card (its buttons, the action's icon, its name: as Your
 * combos draws them), glass or plain as the app's Style. And a See-through setting, 0-60 % as See-through keys: the card lets
 * the game through, its words (on plates of their own) never drop under 4.5 : 1 over the game at its worst
 * ([TokenArgb.BEHIND]). Pure (ComboListLookTest).
 */
object CueLook {
    const val LIST = 0
    const val CARDS = 1

    /** A See-through value as stored: 0 to [TokenArgb.CLEAR_MAX] in steps of 5. */
    fun clampClear(percent: Int): Int = (Math.round(percent.coerceIn(0, TokenArgb.CLEAR_MAX) / 5f) * 5).coerceIn(0, TokenArgb.CLEAR_MAX)

    /** The See-through the list is drawn with: [percent] (stored), but 0 while High contrast is on ([highContrast]: Plain's High
     *  contrast applied, [app.wayfinder.AppSettings.highContrastOn]). The owner, 2026-11-25: "it should stay solid". The stored
     *  value is kept: High contrast off, the list is see-through again as chosen. */
    fun clearFor(percent: Int, highContrast: Boolean): Int = if (highContrast) 0 else clampClear(percent)

    /** What the list's card and a card's tile are drawn with (opaque): the sheet colour, and the panel's frost over it. */
    fun card(g: GlassColors): Color = g.surfaceModal.copy(alpha = 1f)
    fun tile(g: GlassColors): Color = g.panel.compositeOver(card(g))

    /** What the list is drawn with at a See-through value: the card's alpha (its tint and its frost), the word plates' (behind
     *  the words drawn straight on the card; 0 = none) and a card's tile's (the Cards look). */
    data class Alphas(val card: Float, val plate: Float, val tile: Float) {
        companion object { val SOLID = Alphas(1f, 0f, 1f) }
    }

    /**
     * The list at [clear] % (0 = [Alphas.SOLID], today's opaque card). Review fix (step M): as See-through keys, the card itself
     * goes to 1 − clear at every step (a floor on the card pinned it at 80 % from 20 % up in Dark: the slider did nothing), and
     * the words get plates of the card's colour instead, each as dense as its words need to read at 4.5 : 1 over the game at its
     * worst ([TokenArgb.BEHIND]) seen through the card's tint and its frost; a card's tile (Cards) the same, never thinner than
     * the card. The words (the text, the second title line) never drop under 4.5 : 1.
     */
    fun alphas(g: GlassColors, clear: Int): Alphas {
        val c = clampClear(clear) / 100.0
        if (c <= 0.0) return Alphas.SOLID
        val a = 1 - c
        val inks = listOf(opaque(g.textPrimary) to 1.0, opaque(g.textSecondary) to g.textSecondary.alpha.toDouble())
        val card = opaque(card(g))
        val tile = opaque(tile(g))
        val seen = seen(g, a)
        fun floor(face: Long) = inks.maxOf { (ink, la) -> TokenArgb.faceFloor(ink, face, 4.5, seen, labelAlpha = la) }
        return Alphas(a.toFloat(), floor(card).toFloat(), maxOf(a, floor(tile)).toFloat())
    }

    /** The game at its worst ([TokenArgb.BEHIND]) as seen through the card at [cardAlpha], as FocusCue draws it: its tint (the
     *  sheet colour at its alpha × [cardAlpha]), and that under its frost's top and bottom (the panel colour, at the panel's
     *  alpha × [cardAlpha]; the bottom at 40 % of it in Glass, as [glassFrostDrawable]). */
    fun seen(g: GlassColors, cardAlpha: Double): List<Long> {
        val card = opaque(card(g)); val panel = opaque(g.panel)
        val frost = listOf(1.0, if (g.plain) 1.0 else 0.4).distinct().map { it * g.panel.alpha * cardAlpha }
        return TokenArgb.BEHIND.flatMap { b ->
            val tint = TokenArgb.over(b, card, g.surfaceModal.alpha * cardAlpha)
            listOf(tint) + frost.map { TokenArgb.over(tint, panel, it) }
        }
    }

    private fun opaque(c: Color): Long = TokenArgb.of(c.copy(alpha = 1f).toArgb())
}

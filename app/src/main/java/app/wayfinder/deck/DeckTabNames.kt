package app.wayfinder.deck

/**
 * 1.5-beta3 b3zb (T14, the owner: "both when the deck opens and with controller seems great"): the deck's tab strip is icons,
 * with the open pad's name beside its icon. The other tabs show their names under their icons for [PEEK_MS] when the deck
 * opens and after each L1 / R1 tab step, then fade back to icons alone; the tab the controller's light is on names itself
 * for as long as it is lit. A name sits inside the strip's own height and never widens its tab, so nothing in the strip
 * moves (InputDeck's Tab). Pure (DeckTabNamesTest).
 */
object DeckTabNames {
    /** How long the names show after the deck opens or L1 / R1 steps to another tab. */
    const val PEEK_MS = 3000L

    /** How long a name takes to fade in or out. */
    const val FADE_MS = 250

    /** The Guide tab's name (beside its icon when it is open, under it otherwise). */
    const val GUIDE = "Guide"

    /** A tab's name under its icon: never on the open tab (its name is beside its icon already), always on the lit one,
     *  and on the others while the names show ([peeking]). */
    fun under(open: Boolean, lit: Boolean, peeking: Boolean): Boolean = !open && (lit || peeking)
}

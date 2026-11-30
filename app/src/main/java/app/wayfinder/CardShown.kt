package app.wayfinder

/*
 * 1.5-beta3 (D-6, test plan HUB-064, GSL-108, GSL-189, GSL-199): ONE rule for "is this registry card drawn now". The pages
 * hide some cards while another setting makes them mean nothing (Stick lights with Features › Stick lights off, Sleep's
 * conditions with Sleep actions off, High contrast without Plain, the colour sets under Your colours, the glass rows under
 * Plain, Black or Your colours). Search reads this rule, so it never offers a card that is not on its page (it opened the
 * page on nothing), and a path reads it to know whether a "More options" row is drawn (a fold of one card is drawn in place:
 * FoldRules). Pure Kotlin (CardShownTest); the live settings come through [CardVisibility.live], set by AppSettings.init.
 */

/** What decides which cards are drawn. The default (every part on, Glass, a built-in theme) draws them all. */
data class CardShown(
    /** Features › Stick lights: its page, and the More row to it. */
    val lights: Boolean = true,
    /** Sleep & standby's Sleep actions: its four conditions. */
    val sleepActions: Boolean = true,
    /** Appearance › Style is Plain: High contrast is drawn, the glass rows are not. */
    val plain: Boolean = false,
    /** Theme › Your colours: no colour set and no glass rows. */
    val own: Boolean = false,
    /** Theme › Black: no backdrop and no see-through (Black shows nothing behind). */
    val black: Boolean = false,
    /** Light refraction can be drawn (Android 13 and later). */
    val lens: Boolean = true,
    /** 1.5-beta3 b3zb (GitHub #153): the device has its own second screen (a bottom panel, lit or not,
     *  [ScreenState.ownPanel]): Screens' With a TV plugged in chooses which of its screens turn off. Slice 7d-2: a one-screen
     *  handheld has none to turn off, so the card asks what a plugged-in screen is instead ([ExternalIs]); it is drawn on both. */
    val panels: Boolean = true,
)

object CardVisibility {
    /** The settings now. JVM tests: everything drawn. Set by AppSettings.init to read the live settings (Compose state: a
     *  composition that reads it follows a change). */
    @Volatile var live: () -> CardShown = { CardShown() }

    /** A page that is not reachable now ([HubPage.LIGHTS] with Features › Stick lights off: More lists no row to it). */
    fun pageShown(page: String, s: CardShown = live()): Boolean = when (page) {
        HubPage.LIGHTS -> s.lights
        else -> true
    }

    /** [card] is drawn on its page now: its page is reachable, its condition holds, and no Simplify switch keeps it off. */
    fun shown(card: NavCard, s: CardShown = live()): Boolean = pageShown(card.page, s) && card !in simplifyHidden && when (card) {
        NavCards.COLOUR_SET -> !s.own
        NavCards.HIGH_CONTRAST -> s.plain
        NavCards.BACKDROP, NavCards.SEE_THROUGH -> !s.plain && !s.own && !s.black
        NavCards.REFRACTION -> !s.plain && !s.own && s.lens
        NavCards.SLEEP_BATTERY, NavCards.SLEEP_CHARGING, NavCards.SLEEP_SAVER, NavCards.SLEEP_HOURS -> s.sleepActions
        else -> true
    }

    /** A Search entry is offered: its page is reachable and its card (when it names one) is drawn; a stand-in only while
     *  the entry it stands in for is not offered (review fix: Search always points somewhere). */
    fun entryShown(e: SearchEntry, s: CardShown = live()): Boolean = pageShown(e.page, s) && (e.card?.let { shown(it, s) } ?: true) &&
        (e.insteadOf?.let { !entryShown(it, s) } ?: true)

    /** The cards drawn now in [card]'s fold (its page's More options, or the named fold it is in). */
    fun foldOf(card: NavCard, s: CardShown = live()): List<NavCard> =
        NavCards.all.filter { it.inMore && it.page == card.page && it.fold == card.fold && shown(it, s) }

    /** [card] sits behind a fold row now: it is in one ([NavCard.inMore]) and that fold holds 2 cards or more ([FoldRules]: a
     *  fold of one card is drawn in place, so its path has no "More options" step). */
    fun folded(card: NavCard, s: CardShown = live()): Boolean = card.inMore && FoldRules.folds(foldOf(card, s).size)
}

package app.wayfinder

/*
 * 1.5-beta3 (2026-11-24): the simplify pass's cuts and merges, each behind ONE
 * switch so each can be undone alone. true = applied. The code of a cut card or of a merged card is kept (the page reads
 * the switch): set one back to false, build, and that card is back as it was in 1.5-beta2. No pref is touched by any of
 * them (every value a user saved stays as it is). Folds, moves and renames are plain edits, listed in
 * the simplify notes with their files. Pure Kotlin (the JVM tests read it).
 */
internal object Simplify {
    /** Help & status: the "Screens right now" panel cut (the Home status strip says the same). */
    const val C1 = true
    /** Help & status › About: the "Combos" row cut (Controller › Combos, Search and the tour reach it). */
    const val C2 = true
    /** The Thor's page and each connected controller's page: their "Combos" row cut (the Controller page keeps it). */
    const val C3 = true
    /** The Thor's page: its "Games" row cut (the Games tile is on Home). */
    const val C4 = true
    /** Keyboard: the "the controller's keys" legend fold cut (the keyboard shows it: its Buttons key, or L3). */
    const val C5 = true
    /** Quick panel page: the AYN tap / hold / double tap rows cut, one row to them on Combos instead. */
    const val C6 = true

    /** "Where Wayfinder opens" on Screens › More options (three choices) replaces Appearance › Hub screen and Hints ›
     *  Combos on the other screen. Reads and writes the same two prefs (hub_on_top, controls_sheet). */
    const val M1 = true
    /** "Open on the other screen" is an inset switch of Where Game controls work (was a card of its own). */
    const val M2 = true
    /** Features › Quick panel is a row to the Quick panel page's switch (was a second switch for the same pref). */
    const val M3 = true
    /** Screens › "Off when unused": one choice Never / 15 s / 30 s / 1 min / 2 min (was a switch and a timer). */
    const val M4 = true
    /** "Re-centre its sticks" off a connected controller's page. SKIPPED in 1.5-beta3 (2026-11-24): the Test it page's
     *  controls are touch-only (the controller tests buttons there), so the D-pad couldn't reach it — step C put it beside
     *  Test it on the controller's page (ControllerRules.RECENTRE_BY_TEST). Keep false: true only hides the row (nothing on
     *  Test it replaces it). */
    const val M5 = false
    /** The quick panel's cards (which show, in which order) can be set on the Hub's Quick panel page too. */
    const val M6 = true
}

/** 1.5-beta3 (M1): "Where Wayfinder opens", one card for two prefs that stay as they are: `hub_on_top` (Wayfinder on the top
 *  screen) and `controls_sheet` ("Your combos" on the bottom screen while it does). Pure: the card reads and writes through
 *  it (Beta3SimplifyTest checks both ways). */
object WhereOpens {
    val CHOICES = listOf("Top, combos below", "Top screen", "Bottom screen")
    /** The choice the two prefs make: (top, sheet on) → 0, (top, sheet off) → 1, (bottom, either) → 2. */
    fun index(hubOnTop: Boolean, sheet: Boolean): Int = if (!hubOnTop) 2 else if (sheet) 0 else 1
    /** What picking [i] writes: Wayfinder on top or not, and the sheet's switch — null = left as it was (the bottom choice
     *  never touches it, so coming back to a top choice is exact). */
    fun pick(i: Int): Pair<Boolean, Boolean?> = when (i) { 0 -> true to true; 1 -> true to false; else -> false to null }
}

/** 1.5-beta3 (M4): "Off when unused" as one choice over the two prefs that stay as they are: `idle_blank_enabled` and
 *  `idle_blank_seconds` (the time is kept while Never is picked). Pure (Beta3SimplifyTest). */
object IdleChoice {
    val SECONDS = listOf(15, 30, 60, 120)
    val LABELS = listOf("Never") + SECONDS.map { if (it < 60) "$it s" else "${it / 60} min" }
    /** Off → Never (0); on → its time (a time no choice has: 30 s, as the old timer showed it). */
    fun index(enabled: Boolean, seconds: Int): Int = if (!enabled) 0 else 1 + SECONDS.indexOf(seconds).let { if (it < 0) 1 else it }
    /** What picking [i] writes: on or off, and the time (null = the saved time stays, for Never). */
    fun pick(i: Int): Pair<Boolean, Int?> = if (i <= 0) false to null else true to SECONDS[(i - 1).coerceAtMost(SECONDS.lastIndex)]
}

/** 1.5-beta3 (S3, the owner: one fold rule): a page folds its rare settings behind ONE "More options" row whose value lists
 *  the titles inside ([Nav.moreValue]); a fold of a single setting card is no fold (the card is shown in place); a fold
 *  for a whole feature, or a list (languages, questions), is named after what it holds. Hub.kt MoreOptions applies [folds];
 *  FoldRuleTest checks the pages. */
object FoldRules {
    /** A fold row is drawn: a list fold ([cards] = 0, its own count) always; a settings fold over 2 cards or more. */
    fun folds(cards: Int): Boolean = cards == 0 || cards >= 2
}

/** 1.5-beta3 (M1): the card that moves Wayfinder to the other screen — the window opens again on it. */
internal fun hubScreenCard(): NavCard = if (Simplify.M1) NavCards.WHERE_OPENS else NavCards.HUB_SCREEN

/** The registry cards a [Simplify] switch keeps off the pages now: Search leaves them out (it would open a page on nothing). */
internal val simplifyHidden: Set<NavCard>
    get() = buildSet {
        if (Simplify.M1) { add(NavCards.HUB_SCREEN); add(NavCards.YOUR_COMBOS) } else add(NavCards.WHERE_OPENS)
        if (!Simplify.M3) add(NavCards.FEATURES_PANEL)
        // 1.5-beta3 (panel rework, SPEC 9.1): the Quick panel page draws one of the two (PanelShortcutsPage.kt)
        if (PanelPages.ON) add(NavCards.PANEL_CARDS) else add(NavCards.PANEL_ARRANGE)
    }

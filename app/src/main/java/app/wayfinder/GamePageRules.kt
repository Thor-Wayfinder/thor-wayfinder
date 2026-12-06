package app.wayfinder

/*
 * dev build 17 (WP11, D11): the Game page's rules, apart from the page (pure — GamePageRulesTest). One page per app or game,
 * from the Games tile and from Home + the top button in a game: Game controls first, then the app's own settings Game
 * controls doesn't have. One setting, one editor: what Game controls' Performance and More edit is never a row of the app's
 * settings, and the stick lights have one editor (Stick lights) that both only link to.
 */
object GamePageRules {
    /** The page's caption (20 words at most). b3y (T26): an app's page has its own "Performance and screen" row under it, so
     *  only the lights are named there; a game's page has none. b3z (Y pass): one pattern on both pages. A game's page (its
     *  app's settings, under the game's Game controls): they apply to all of the app (it said "only to <app>" under "All of
     *  <app>"), and the game's own performance and lights are in Game controls. [player1]: Game controls shows its Player 1
     *  row here, named in the same list (", Player 1 too" was hard to read). */
    fun caption(appShort: String, gamePage: Boolean, player1: Boolean): String = when {
        // whole sentences, so a translation reads them whole
        // b3zb (gc_words 1.10): "own" says why they are elsewhere
        gamePage && player1 -> "Changes here apply to all of $appShort. This game's own performance, lights and Player 1 are in Game controls."
        gamePage -> "Changes here apply to all of $appShort. This game's own performance and lights are in Game controls."
        player1 -> "Changes here apply only to $appShort. Lights and Player 1 are in Game controls."
        else -> "Changes here apply only to $appShort. Lights are in Game controls."
    }

    /** 1.5-beta4 (b4l, 2026-12-04: "the arrow on the bottom right doesn't indicate what it does; it took a user a while
     *  to find the stick light setting"): Game controls' button to the settings below the drawing always says where it goes,
     *  on both screens (the bottom one showed the arrow alone). Where those settings draw their Stick lights row
     *  ([lightsRowShown]) it names the lights first, and it lands on that row ([doorLandsOnLights]). */
    fun doorWords(lightsRow: Boolean): String = if (lightsRow) DOOR_LIGHTS else DOOR_MORE
    const val DOOR_LIGHTS = "Lights and more"
    const val DOOR_MORE = "More settings"
    /** The button named for the lights lands on their row (else the settings' first one, as before). */
    fun doorLandsOnLights(lightsRow: Boolean): Boolean = lightsRow

    /** b4l: the legend's room (dp) beside the bottom row's buttons (Change a button, the changes count, [doorWords]) below which
     *  the changes count shows its number alone ("2  ›", [GameTabRules.changesChip] short; TalkBack still says "Changes, 2"):
     *  the door's words cost the bottom screen about 110 dp the arrow alone didn't take. */
    const val LEGEND_MIN_DP = 150f
    fun shortChanges(rowDp: Float, buttonsDp: Float, changesDp: Float): Boolean = rowDp - buttonsDp - changesDp < LEGEND_MIN_DP

    enum class Start { CONTROLS, APP }
    /** The app settings' row ids ("game:combos", "game:lights"… — [NavCards.APP_COMBOS]): back from one of them, its row. */
    const val ROW_PREFIX = "game:"

    /** A game, or an app with games or controls of its own — its page opens on Game controls. */
    fun gamey(isGameApp: Boolean, hasGames: Boolean, running: Boolean, hasControls: Boolean) =
        isGameApp || hasGames || running || hasControls

    /** Where the page opens: back from one of its app settings' rows → that row (in a game too); in a game → Game controls;
     *  an app that isn't a game, or Game controls switched off ([Features.gameControls]) → its settings; else Game controls.
     *  [returnTo]: the row the page comes back to ([app.wayfinder.ui.ReturnFocus]), null = opened anew. */
    fun start(inGame: Boolean, gamey: Boolean, controlsOn: Boolean, returnTo: String?): Start = when {
        returnTo?.startsWith(ROW_PREFIX) == true -> Start.APP
        inGame || returnTo != null -> Start.CONTROLS
        !gamey || !controlsOn -> Start.APP
        else -> Start.CONTROLS
    }

    /** 1.5-beta3 (O-SA1): a card link to one of its app settings' rows (a [ROW_PREFIX] card: "game:combos") with the game's
     *  page it names ([page]: "remap:<key>", from the Hub) opens that page on that row: the row is the one to come back to,
     *  so the page starts on its app settings ([start]). It opened on Game controls, the row out of sight. Any other card
     *  of a game's page (Game controls' popups: "gc:…"), or no such page (a game, in a game: K13): none.
     *  LAST2 review (P1): the Stick lights row ([NavCards.APP_LIGHTS]) is drawn only where [lightsRowShown] says (a game's
     *  page, the lights on; a link is from the Hub, never in a game). Elsewhere its link names no row, so the page opens as a
     *  plain page link does: it rang "Opens on", the page's first control. [lightsOn]: [Features.lights]. */
    fun linkPage(cardId: String, page: String?, lightsOn: Boolean): String? =
        page?.takeIf { cardId.startsWith(ROW_PREFIX) && it.startsWith(GAME_PAGE) && (cardId != NavCards.APP_LIGHTS.id ||
            lightsRowShown(lightsOn, inGame = false, isGamePage = GameProfiles.isGame(it.removePrefix(GAME_PAGE)))) }

    /** b3za (Z2 cards_pl 090-094): Game controls' own cards ("gc:player1", "gc:gyro"…, [GC_PREFIX]): a link naming the game's
     *  page ([page]) opens it on Game controls, its drawing ringed ([CONTROLS_LANDING] as the return makes [start] CONTROLS).
     *  It opened on "Opens on", the app settings' first row, unrelated. Null: not a Game controls card, or no game page named. */
    fun controlsLink(cardId: String, page: String?): String? =
        page?.takeIf { cardId.startsWith(GC_PREFIX) && it.startsWith(GAME_PAGE) }
    const val GC_PREFIX = "gc:"
    /** b3za: the return a Game controls card's link leaves: no row of the page, so it opens on Game controls' drawing. */
    const val CONTROLS_LANDING = "gc-open:drawing"

    /** A game's page as a page name starts ("remap:"; the key follows). */
    private val GAME_PAGE = NavPages.GAME.removeSuffix("*")

    /** Where the app settings draw their Stick lights row ([NavCards.APP_LIGHTS], GamePage.kt): the lights on, and a game's
     *  page or in a game (an app's page from the Hub has no row: Game controls' Performance opens the editor). The page and
     *  [linkPage] both read it, so a link never names a row the page doesn't draw. */
    fun lightsRowShown(lightsOn: Boolean, inGame: Boolean, isGamePage: Boolean): Boolean = lightsOn && (inGame || isGamePage)

    /** b19: which control of the app settings' "Wayfinder combos" card carries its id ([NavCards.APP_COMBOS]), the one Back
     *  from its combos lands on: "Edit its combos" where it's drawn (Custom, from the Hub), else the card's choice (an app
     *  on Usual or Off whose combos a link opened: Back landed on "Opens on", the page's first control). */
    fun combosRowHasId(custom: Boolean, inGame: Boolean): Boolean = custom && !inGame

    /** What the app settings edit (AppConfig fields) … */
    val APP_FIELDS = setOf("route", "reopenOnMove", "buttonsMode", "backToGame", "companion")
    /** … what Game controls edits (its drawing, Performance, More) — never the same field (the test) … */
    val CONTROLS_FIELDS = setOf("perf", "fan", "hz", "second", "fps", "extFirst", "layer", "followMove", "face", "remap")
    /** … and what the app settings only show, as a link to its editor (rule 7: Stick lights, a game's own lights too; review
     *  WP11-INGAME-LIGHTS-PATH: Game controls' Performance picks their mode too, as in build 16 — never the app settings). */
    val LINKED_FIELDS = setOf("lights")
}

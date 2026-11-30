package app.wayfinder

/**
 * 1.5-beta3 step G, phase 4 (mockup 7b "Game settings"): the rules and words of
 * Game settings regrouped, Changes with Put all back, and Which game?'s scope. Pure (no Android): the page reads them, the
 * tests pin them. Nothing here stores anything: every choice writes what it wrote before (same fields, same values).
 */
object GameSettingsRules {
    // ── W9: Game settings in three groups ──

    /** The top screen's wide slot shows Game settings in two columns (this game and all of its app | these controls); the
     *  bottom screen one column, the same order (its wide slot since the step G review: [sideFits] false). */
    fun twoColumns(host: PanelHost, sideFits: Boolean = true): Boolean = host == PanelHost.WIDE && sideFits

    /** b3y (T12, R2 F5): in two columns, Right from the left column's Performance row goes to the Shift button's chips at the
     *  top of the right one (one column, or a controller's every-game editor with no left column: Compose's own search). */
    fun rightToShift(twoColumns: Boolean, everyEditor: Boolean): Boolean = twoColumns && !everyEditor

    /** The first group's header: a game says so ("Mario Kart (this game)"); an app has its name alone (what follows is all of
     *  it, no second group). */
    fun thisGame(label: String, isGame: Boolean): String = if (isGame) "$label (this game)" else label
    fun allOf(appLabel: String): String = "All of $appLabel"

    /** Performance's row in Game settings (one of its three doors, study Q11): its value is the game's own setting, else
     *  "Usual (<what it gets>)"; null when a tuner app manages it (Performance then has no such row either). */
    fun perfValue(own: String?, usual: String?, tuner: Boolean): String? = if (tuner) null else own ?: Say.usual(usual)

    /** Player 1 (mockup 7b's words): the usual one, a connected controller, the Thor. Same stored values (null, true, false). */
    fun playerOne(usualConnected: Boolean): List<String> =
        listOf(Say.usual(if (usualConnected) CONNECTED_ONE.lowercase() else "the Thor"), CONNECTED_ONE, "The Thor")
    const val CONNECTED_ONE = "A connected one"
    fun playerOneIndex(own: Boolean?): Int = when (own) { null -> 0; true -> 1; false -> 2 }
    fun playerOneOf(i: Int): Boolean? = when (i) { 1 -> true; 2 -> false; else -> null }

    /** When it moves to the other screen: what each picture shows (the controller goes with the game, or stays). */
    fun moveFollows(i: Int, usualFollows: Boolean): Boolean = when (i) { 1 -> true; 2 -> false; else -> usualFollows }

    const val SHIFT_LABEL = "Shift button: hold it for a second job"
    const val PRESETS_VALUE = "web, emulator hotkeys, copy"
    fun chordsValue(n: Int): String = (if (n > 0) "$n · " else "") + "two buttons at once"

    /** The row that opens Changes (W12) from Game settings: Reset all lives there now (it was here). 1.5-beta3 (the owner,
     *  2026-11-25): "Reset" words again, never "put back" (step G had renamed them). */
    const val CHANGES_ROW = "Changes · Reset all"
    fun changesValue(n: Int): String = if (n > 0) "$n" else "none"

    // ── W12: Changes, and Put all back first ──

    const val PUT_ALL_BACK = "Reset all"
    fun changesTitle(n: Int): String = when (n) { 0 -> "Changes"; 1 -> "1 change"; else -> "$n changes" }
    /** Put all back is offered with something to put back, on a tab that has controls of its own (a controller's tab without
     *  any says so instead, as Reset all did). */
    fun canPutAllBack(empty: Boolean, nothingOwn: Boolean): Boolean = !empty && !nothingOwn
    /** Where B (or Put all back) goes from Changes: back to Game settings when it opened Changes, else the page. */
    fun changesBackToSettings(fromSettings: Boolean): Boolean = fromSettings

    // ── the Reset words (one family: the panels' "Reset", the D-pad's, Reset all). 2026-11-25: Reset, not "put back" ──

    fun nothingToPutBack(part: String): String = "$part: nothing to reset"
    /** 1.5-beta3 b3zb (2026-11-29): reset is held, not pressed twice ([GameKeys.RESET_HOLD_MS]): the line while it fills. */
    fun askPutBack(x: String, part: String): String = GameKeys.keepHolding(x, part)
    const val LEGEND_PUT_BACK = " reset"
    /** The legend's word before the X badge: "Hold X reset". */
    const val LEGEND_HOLD = "Hold "

    // ── W11: Which game?'s scope ──

    /** The scope as one choice of two pictures: all of the app, or just one game of it. [game] = the game the choice offers
     *  (the one shown now, else the one playing now if it has controls of its own); [current] 0 = all of the app, 1 = the game. */
    data class Scope(val app: String, val game: String, val gameTitle: String, val current: Int)

    /** [current] the controls shown (an app or `<app>#<game>`); [games] this app's game profiles (key, title); [playing] the
     *  game playing now's key. Null: no game to offer (the list's "+ Controls just for" and the app's row as before). */
    fun scope(current: String, appPkg: String, games: List<Pair<String, String>>, playing: String?): Scope? {
        val shown = games.firstOrNull { it.first == current }
        val g = shown ?: playing?.let { p -> games.firstOrNull { it.first == p } } ?: return null
        return Scope(appPkg, g.first, g.second, if (shown != null) 1 else 0)
    }
    fun scopeWords(appLabel: String, gameTitle: String): List<String> = listOf(allOf(appLabel), "Just $gameTitle")
    /** What a pick of the scope opens: the app's controls, or the game's. */
    fun scopePick(s: Scope, i: Int): String = if (i == 1) s.game else s.app
    const val SCOPE_LABEL = "These controls are for"
}

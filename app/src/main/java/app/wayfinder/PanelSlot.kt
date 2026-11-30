package app.wayfinder

/*
 * 1.5-beta3 step G, phase 1: Game controls' popups get
 * ONE host. On the top screen it is a slot beside the drawing (the side slot: a button, a stick, the D-pad, the gyro, a
 * controller's motion aim, Changes, Which game?) or over the drawing under the same header (the wide slot: Game settings,
 * Performance, Presets, Chords, and a button's Keyboard tab: a keyboard needs the width). Phase 5 (study W1-B2, G7; mockup
 * 7b): on the bottom screen a part's panel opens beside a mini drawing; the wide ones (review fix) the wide slot. The
 * popups' contents, the `Popup` enum and its state
 * machine, the openers' ids and every stored value stay as they were: only the host changes. Pure rules (app/src/test
 * loads them); the page is RemapScreen.kt's GameControls.
 */

/** Where an open popup shows: over the whole page as before ([MODAL]), beside the drawing ([SIDE]), over the drawing ([WIDE]),
 *  beside the bottom screen's mini drawing ([MINI], phase 5). */
enum class PanelHost { MODAL, SIDE, WIDE, MINI }

object PanelSlotRules {
    /** b3zc W03: between the legend's hints (was 3 spaces a side: "X reset · Y help" was lost on the bottom screen). */
    const val HINT_JOIN = " · "
    /** b3zc W03: the legend's lines: 2 where the page has no room for the side panel (the bottom screen), else 1. */
    fun legendLines(sideFits: Boolean): Int = if (sideFits) 1 else 2
    /** The study's top screen split (W1-T): the drawing's pane 1040, the side slot 740 (px of the Thor's 1920 px top screen). */
    const val DRAWING_WEIGHT = 1040f
    const val PANEL_WEIGHT = 740f

    /** The page's width (dp) from which the side slot fits beside the drawing: the top screen (about 794 dp inside its
     *  margins) does, the bottom screen (about 500 dp) does not. */
    const val SIDE_MIN_DP = 700f

    fun sideFits(widthDp: Float): Boolean = widthDp >= SIDE_MIN_DP

    /** 1.5-beta3 step M (Game controls polish): the side slot's read-only preview shows the whole panel: taller than its room,
     *  it is drawn smaller (How it fires' names were cut at its bottom), never under this. */
    const val PREVIEW_MIN_SCALE = 0.75f

    /** The preview's scale for a panel [contentPx] tall in [roomPx]: 1 when it fits (or nothing is known). */
    fun previewScale(contentPx: Int, roomPx: Int): Float =
        if (contentPx <= roomPx || contentPx <= 0 || roomPx <= 0) 1f else (roomPx.toFloat() / contentPx).coerceAtLeast(PREVIEW_MIN_SCALE)

    /** Phase 5 (study W1-B2): the bottom screen's split while a part's panel is open: the mini drawing 404, the panel 720 (px
     *  of the Thor's 1240 px bottom screen; the panel about as wide as the top screen's side slot). */
    const val MINI_WEIGHT = 404f
    const val MINI_PANEL_WEIGHT = 720f

    /** The page's width (dp) from which a part's panel fits beside a mini drawing: the bottom screen (about 500 dp) does; a
     *  narrower window keeps the popup over the page. */
    const val MINI_MIN_DP = 440f

    fun miniFits(widthDp: Float): Boolean = widthDp >= MINI_MIN_DP

    /** The host of an open popup: [wide] = a page-wide one (its rows of 3 to 7 choices or a keyboard need the width);
     *  [miniFits] = where the side slot doesn't fit, a part's panel goes beside a mini drawing (phase 5). Step G review fix
     *  (study 3.1, W2b, W9, W10): there the wide ones take the wide slot under the header too, as on the top screen (they
     *  were the old dimmed pop-up over the whole page, whose dim closed every level at once); only a window too narrow for
     *  the mini drawing keeps the pop-up. */
    fun host(sideFits: Boolean, wide: Boolean, miniFits: Boolean = false): PanelHost = when {
        !sideFits -> if (!miniFits) PanelHost.MODAL else if (wide) PanelHost.WIDE else PanelHost.MINI
        wide -> PanelHost.WIDE
        else -> PanelHost.SIDE
    }

    /** A D-pad press that leaves the open panel (nothing more that way inside it). */
    enum class Dir { LEFT, RIGHT, UP, DOWN, OTHER }

    /** What leaving the panel does. */
    enum class Exit {
        /** the panel closes and the drawing has the controller again (as B does there) */
        TO_DRAWING,
        /** the controller stays in the panel (today's popup kept it: nothing behind was in reach) */
        STAY,
        /** Compose's own search (not a direction: Enter, Exit) */
        DEFAULT,
    }

    /** Study 5.1 (focus hand-back): the side panel is a focus group beside the drawing — Left out of it goes back to the
     *  drawing, the other directions stay in it. The wide slot has no drawing beside it: every direction stays. Phase 5: the
     *  bottom screen's panel the same (Left: the mini drawing grows back and has the controller). */
    fun exit(host: PanelHost, dir: Dir): Exit = when {
        dir == Dir.OTHER -> Exit.DEFAULT
        (host == PanelHost.SIDE || host == PanelHost.MINI) && dir == Dir.LEFT -> Exit.TO_DRAWING
        else -> Exit.STAY
    }

    /** What a touch on the drawing does. */
    enum class Tap {
        /** nothing: a press is being captured (listening, recording, a new chord, Change a button) */
        IGNORE,
        /** select the part and open its panel (as before) */
        OPEN,
        /** the side panel is open beside it: the touched part's panel takes its place, no close needed */
        SWITCH,
    }

    /** Study 5.1 (captures with the drawing visible): while a press is captured a touch on the drawing never selects a part;
     *  with the side panel open a touched part switches the panel to it (phase 5: a part touched on the mini drawing too).
     *  Under a modal or wide popup the drawing is covered. */
    fun tap(capturing: Boolean, open: Boolean, host: PanelHost): Tap = when {
        capturing -> Tap.IGNORE
        !open -> Tap.OPEN
        host == PanelHost.SIDE || host == PanelHost.MINI -> Tap.SWITCH
        else -> Tap.IGNORE
    }

    /** Study 3.1: on the top screen, Right off the drawing's right edge (no part further that way) puts the controller in the
     *  panel beside it: the selected part's panel opens, as A does. */
    fun edgeOpens(sideFits: Boolean, open: Boolean, dx: Float, dy: Float): Boolean = sideFits && !open && dx > 0f && dy == 0f

    /** What a press off the drawing's edge does (step G review fix). */
    enum class Edge {
        /** nothing here: the key goes on (Compose's own search) */
        ON,
        /** the selected part's panel opens (a new press of Right, nothing captured) */
        OPEN,
        /** taken, nothing happens: a held Right's repeat (PadNav marks them) stops at the edge, and nothing opens while a
         *  press is captured (Change a button, listening, recording, a chord, the crosshair: study 5.1, as for taps) */
        HOLD,
    }

    /** Right off the edge ([edgeOpens]) opens only on a fresh press ([repeat] false) and never while [capturing]: before,
     *  a held Right walked to the last part and its next repeat opened that part's panel, and the D-pad captured by "Change a
     *  button" opened the stale selection's panel over the captured direction's editor. */
    fun edge(sideFits: Boolean, open: Boolean, capturing: Boolean, dx: Float, dy: Float, repeat: Boolean): Edge = when {
        !edgeOpens(sideFits, open, dx, dy) -> Edge.ON
        capturing || repeat -> Edge.HOLD
        else -> Edge.OPEN
    }

    /** Left with nothing further left in the side panel: the panel closes on a fresh press only; a held Left's repeat stops
     *  at the panel's left edge (it closed the panel, a level-2 picker too, and walked on over the drawing). */
    fun leftCloses(repeat: Boolean): Boolean = !repeat

    /** One hint of the legend under the drawing, in its order. */
    enum class Hint { A_OPENS, B_BACK, L1R1_KIND, X_RESET, Y_HELP, L1R1_CONTROLLER }

    /** Step G review fix (mockup 7b "walk the drawing · A opens · B back", study W1-B2 "B back · L1 R1 kind · Y put back"):
     *  the legend says what the keys do where the controller is. Closed: A opens, X held resets the part when it has something
     *  to reset ([xActs]), Y help where a sheet opens ([help]), L1 / R1 switch controllers ([tabs] > 1). Open (the side or mini
     *  panel, the legend still in view): B back, L1 / R1 step the kinds only in a button's panel ([bind]), X only where it acts,
     *  Y help. 1.5-beta3 b3zb (2026-11-29): reset is X held ("Hold X reset"), Y is help (it was Y twice). */
    fun legend(open: Boolean, bind: Boolean, xActs: Boolean, help: Boolean, tabs: Int): List<Hint> = if (!open)
        listOfNotNull(Hint.A_OPENS, Hint.X_RESET.takeIf { xActs }, Hint.Y_HELP.takeIf { help }, Hint.L1R1_CONTROLLER.takeIf { tabs > 1 })
    else listOfNotNull(Hint.B_BACK, Hint.L1R1_KIND.takeIf { bind }, Hint.X_RESET.takeIf { xActs }, Hint.Y_HELP.takeIf { help })

    /** Each hint's words before its button(s) ("Hold X reset"): only the hold says one. */
    fun hintLead(h: Hint): String = if (h == Hint.X_RESET) GameSettingsRules.LEGEND_HOLD else ""

    /** Each hint's words after its button(s). */
    fun hintWords(h: Hint): String = when (h) {
        Hint.A_OPENS -> " opens"
        Hint.B_BACK -> " back"
        Hint.L1R1_KIND -> " kind"
        Hint.X_RESET -> GameSettingsRules.LEGEND_PUT_BACK
        Hint.Y_HELP -> " help"
        Hint.L1R1_CONTROLLER -> " controller"
    }

    /** The side slot's live preview while the drawing has the controller (read only, it follows the walk): the part's
     *  panel title, what it does now (the inspector's two lines) and how to get in. Text only. */
    data class Preview(val title: String, val now: String, val more: String, val hint: String)

    /** [part]: the part's name in the tab's names; [button]: a button or a direction (its panel says "‹part› becomes");
     *  [inspector]: the drawing's two lines; [a]: the confirm button's name in the hand's names. */
    fun preview(part: String, button: Boolean, inspector: Pair<String, String>, a: String): Preview =
        Preview(if (button) "$part becomes" else part, inspector.first, inspector.second, hint(a))

    /** The preview's last line (study 5.1, B semantics: the panel's hint says how to get in). */
    fun hint(a: String): String = "$a or ▶: change it"
}

package app.wayfinder

/*
 * 1.5-beta3 b3zb (2026-11-29): Game controls' two menu keys, one
 * rule each, everywhere on the page (the drawing, every panel, the D-pad page, Changes), over a game and in a controller's
 * every-game editor too.
 * - Y opens help, as on the Hub: the focused control's sheet ([app.wayfinder.ui.helpKey]), else the open panel's, else the
 *   drawing's selected part's, else the page's ([sheets]). It arms on the press and opens on the release; only a capture
 *   (listening, recording, a new chord, the touch crosshair) swallows it.
 * - Reset is X HELD for [RESET_HOLD_MS]: a ring fills around what it resets (the selected part on the drawing, a panel's
 *   Reset, the D-pad page's Reset all four, Changes' Reset all), a light tick when it starts and a clear one when it is done.
 *   The reset happens while X is still held; letting go earlier cancels it and the ring empties. A 3 s press on the Reset
 *   button itself (touch, or A) does the same. A short X does nothing else: the face buttons are the header's pills, and the
 *   D-pad page's whole D-pad steps with L1 / R1 ([DpadWhole.prev] / [DpadWhole.next]).
 * Pure (GameKeysTest); RemapScreen.kt's GameControls reads them, ui/HoldRing.kt draws the ring.
 */
internal object GameKeys {
    /** How long X (or the Reset button) is held to reset: one constant, so the help texts can say it ({s:GameKeys.RESET_HOLD_MS}). */
    const val RESET_HOLD_MS = 3000L
    /** How long the ring takes to empty when the hold is let go early. */
    const val RING_EMPTY_MS = 220L
    /** 1.5-beta3 b3zb (gc_words 2.3): how long the page listens for a press (Press the new button, the gyro's button, a new
     *  chord's two buttons) before it gives up; one constant, so the help texts say it ({s:GameKeys.LISTEN_MS}). */
    const val LISTEN_MS = 8000L
    /** How long a macro records at most ({s:GameKeys.RECORD_MS}). */
    const val RECORD_MS = 15000L
    /** 1.5-beta4 (fix round, pass B "Home cancels" leak): after a listen that said "Home cancels" ran out by itself, a Home
     *  pressed this soon is still that cancel (it ends nothing more and goes nowhere): the row turned back under the thumb
     *  already on its way to Home. Later, Home is Home again. */
    const val HOME_GRACE_MS = 3000L

    /** 1.5-beta4 (O-Y-1): where the focus coming into the page from nowhere lands: the open panel's first row ([panel]), else
     *  the drawing. The drawing can't take it while a panel is open (everything behind it is out of reach): a D-pad press with
     *  nothing focused went nowhere. */
    fun <T> arrival(panelOpen: Boolean, panel: T, drawing: T): T = if (panelOpen) panel else drawing

    /** 1.5-beta4 (O-Y-1): the panel's slot changed (the page moved to the other screen: beside the drawing on the top, beside
     *  the mini drawing on the bottom) with a panel open and nothing on the page focused ([pageFocused] false): its first row
     *  takes the focus. With the focus still on the page (a header control): nothing. */
    fun refocusPanel(panelOpen: Boolean, pageFocused: Boolean): Boolean = panelOpen && !pageFocused

    /** 1.5-beta4 (fix round): Home pressed at [now] (uptime ms) is the late cancel of a listen that ran out ([guardUntil]: when its
     *  grace ends, 0 = none): swallowed, nothing else. */
    fun homeSwallowed(now: Long, guardUntil: Long): Boolean = guardUntil > 0L && now < guardUntil

    /** What is open on the page: nothing ([NONE]: the drawing, the header, the tabs, the bottom line) or one panel. */
    enum class Panel { NONE, BUTTON, DPAD, GYRO, MOTION, PART, CHANGES, SETTINGS, PERF, PRESETS, CHORDS, WHICH, OWN }

    /** What Y does. */
    enum class YAct { HELP, NOTHING }

    /** Y everywhere in Game controls: help, unless a press is being captured (then it is the captured press). */
    fun onY(capturing: Boolean): YAct = if (capturing) YAct.NOTHING else YAct.HELP

    /** What a hold of X resets: the selected part (on the drawing and in its panel), the D-pad page's four directions, or every
     *  change of these controls (Changes' Reset all). */
    enum class Hold { PART, DPAD_ALL, ALL }

    /** What X's press starts. */
    enum class XAct {
        /** the ring starts filling: held for [RESET_HOLD_MS], it resets */
        HOLD,
        /** here X resets, but there is nothing to reset: the line says so ("‹part›: nothing to reset") */
        NOTHING_TO_RESET,
        /** X does nothing here (a header control, Game settings, Performance…): the key goes on */
        PASS,
    }

    /** The hold [panel] offers (null: none, X does nothing there). The drawing's (NONE) only while it has the controller. */
    fun holdOf(panel: Panel, onDrawing: Boolean): Hold? = when (panel) {
        Panel.NONE -> Hold.PART.takeIf { onDrawing }
        Panel.BUTTON, Panel.GYRO, Panel.MOTION, Panel.PART -> Hold.PART
        Panel.DPAD -> Hold.DPAD_ALL
        Panel.CHANGES -> Hold.ALL
        else -> null
    }

    /** X pressed (its first event, not a repeat). [canReset]: what [holdOf] resets has something to reset. */
    fun onX(panel: Panel, onDrawing: Boolean, canReset: Boolean, capturing: Boolean): XAct = when {
        capturing || holdOf(panel, onDrawing) == null -> XAct.PASS
        canReset -> XAct.HOLD
        else -> XAct.NOTHING_TO_RESET
    }

    /** The ring's fill [now] for a hold started at [startedAt] (0 to 1). */
    fun progress(startedAt: Long, now: Long): Float = ((now - startedAt).toFloat() / RESET_HOLD_MS).coerceIn(0f, 1f)

    /** Held long enough: the reset happens (while still held). */
    fun done(startedAt: Long, now: Long): Boolean = now - startedAt >= RESET_HOLD_MS

    /** The line while it fills: "Keep holding X to reset A" ([x]: the hand's name of the X job, [Say.menu]); the Reset button
     *  held by touch or A says it without a button: "Keep holding to reset A". */
    fun keepHolding(x: String?, what: String): String = if (x == null) "Keep holding to reset $what" else "Keep holding $x to reset $what"

    /** A Reset button let go before the end (a tap, a short A): "Hold the button to reset A". */
    fun holdToReset(what: String): String = "Hold the button to reset $what"

    /** b3zd W11: the line under a panel's header ([note], 2.5 s after a tap on its Reset): only beside a Reset that shows
     *  ([canReset], not while it listens). Without one, the note takes Reset's place in the buttons' line, as before. */
    fun noteUnderHeader(listening: Boolean, canReset: Boolean, note: String?): String? = note.takeIf { canReset && !listening }

    /** What the D-pad page's and Changes' holds name in that line. */
    const val ALL_FOUR = "all four"
    const val ALL_CHANGES = "all changes"

    // ── the sheets Y opens (their texts: HelpText's gc:* entries; an id without an entry yet opens the next one) ──

    /** The help-only ids of Game controls' sheets. Drawn on a game's page, over a game and in a controller's
     *  every-game editor ([HelpText.GAME_CONTROLS_PAGES]). */
    object Sheet {
        const val PAGE = "gc:page"
        const val FACE = "gc:face"
        const val TABS = "gc:tabs"
        const val OWN = "gc:own"
        const val LAYER = "gc:layer"
        const val BIND = "gc:bind"
        const val FIRES = "gc:fires"
        const val KEYS = "gc:keys"
        const val MOUSE = "gc:mouse"
        const val TOUCH = "gc:touch"
        const val ACTIONS = "gc:actions"
        const val MACRO = "gc:macro"
        const val TRIGGERS = "gc:triggers"
        const val STICK = "gc:stick"
        const val STICK_FEEL = "gc:stickfeel"
        const val STICK_KEYS = "gc:stickkeys"
        const val DPAD = "gc:dpad"
        const val GYRO = "gc:gyro"
        const val GYRO_MORE = "gc:gyromore"
        const val MOTION = "gc:motion"
        const val PARTS = "gc:parts"
        const val CHANGES = "gc:changes"
        const val SETTINGS = "gc:settings"
        const val PERF = "gc:perf"
        const val PRESETS = "gc:presets"
        const val CHORDS = "gc:chords"
        const val WHICH = "gc:which"
        // slice 4 (the sheets): the rows inside a panel that have a section of their own (an INSET of the panel's sheet), and
        // Game settings' rows with a sheet of their own
        const val FLICK = "gc:flick"
        const val GYRO_WHEN = "gc:gyrowhen"
        const val GYRO_FEEL = "gc:gyrofeel"
        const val SHIFT = "gc:shift"
        const val SHARE = "gc:share"
        const val FAN = "gc:fan"
        const val HZ = "gc:hz"
        const val BOTTOM = "gc:bottom"
        const val FPS = "gc:fps"

        /** Every id the keys and the "?" rings ask for (the sheets slice 4 writes; GameKeysTest lists them). */
        val ALL = listOf(PAGE, FACE, TABS, OWN, LAYER, BIND, FIRES, KEYS, MOUSE, TOUCH, ACTIONS, MACRO, TRIGGERS, STICK, STICK_FEEL,
            STICK_KEYS, DPAD, GYRO, GYRO_MORE, MOTION, PARTS, CHANGES, SETTINGS, PERF, PRESETS, CHORDS, WHICH,
            FLICK, GYRO_WHEN, GYRO_FEEL, SHIFT, SHARE, FAN, HZ, BOTTOM, FPS)
    }

    /** A part of the drawing, as its sheet sees it. */
    enum class Part { BUTTON, STICK, DPAD, GYRO, MOTION, PART }

    /** The selected part's sheet (the drawing's Y). */
    fun partSheet(p: Part): String = when (p) {
        Part.BUTTON -> Sheet.BIND
        Part.STICK -> Sheet.STICK
        Part.DPAD -> Sheet.DPAD
        Part.GYRO -> Sheet.GYRO
        Part.MOTION -> Sheet.MOTION
        Part.PART -> Sheet.PARTS
    }

    /** The open panel's own sheet at its level: a button's picker ([pick]), a part's level 2 ([page]); [stick] = the button
     *  panel shows a stick (L3 / R3) at its first level. */
    fun panelSheet(panel: Panel, stick: Boolean = false, pick: BindPick? = null, page: PartPage? = null): String = when (panel) {
        Panel.NONE -> Sheet.PAGE
        Panel.BUTTON -> when {
            pick == BindPick.KEY -> Sheet.KEYS
            pick == BindPick.MOUSE -> Sheet.MOUSE
            pick == BindPick.TOUCH -> Sheet.TOUCH
            pick == BindPick.ACTION -> Sheet.ACTIONS
            pick == BindPick.MACRO -> Sheet.MACRO
            pick == BindPick.TRIGGER_FEEL -> Sheet.TRIGGERS
            pick == BindPick.BUTTON -> Sheet.BIND
            page == PartPage.STICK_FEEL -> Sheet.STICK_FEEL
            page == PartPage.DIRECTIONS -> Sheet.STICK_KEYS
            page == PartPage.CLICK -> Sheet.BIND
            stick -> Sheet.STICK
            else -> Sheet.BIND
        }
        Panel.DPAD -> Sheet.DPAD
        Panel.GYRO -> if (page == PartPage.GYRO_FEEL) Sheet.GYRO_MORE else Sheet.GYRO
        Panel.MOTION -> Sheet.MOTION
        Panel.PART -> Sheet.PARTS
        Panel.CHANGES -> Sheet.CHANGES
        Panel.SETTINGS -> Sheet.SETTINGS
        Panel.PERF -> Sheet.PERF
        Panel.PRESETS -> Sheet.PRESETS
        Panel.CHORDS -> Sheet.CHORDS
        Panel.WHICH -> Sheet.WHICH
        Panel.OWN -> Sheet.OWN                                  // b3zb (gc_words 3b): Which controls ›
    }

    /** The sheets the page's Y may open where no focused control took it, most fitting first, the page's last: an open
     *  panel's ([panel] not NONE), else the drawing's selected part ([part], while the drawing has the controller), else the
     *  page's. */
    fun sheets(panel: Panel, part: Part?, stick: Boolean = false, pick: BindPick? = null, page: PartPage? = null): List<String> = when {
        panel != Panel.NONE -> listOf(panelSheet(panel, stick, pick, page), Sheet.PAGE).distinct()
        part != null -> listOf(partSheet(part), Sheet.PAGE)
        else -> listOf(Sheet.PAGE)
    }

    /** The first of [ids] that has a sheet now ([has]: HelpText.has); null = none yet (Y then does nothing). */
    fun firstShipped(ids: List<String>, has: (String) -> Boolean): String? = ids.firstOrNull(has)
}

/** 1.5-beta4 (fix round, pass B "Home cancels" leak): whose capture a page's teardown may end. Pure (FixRoundB4eTest). */
internal object CaptureRules {
    /** A page ends the capture only when it started one ([hasOwner]) and that one still runs ([isCurrent]): another page's
     *  capture (Game controls listening while Your combos' card goes) is left alone. */
    fun stops(hasOwner: Boolean, isCurrent: Boolean): Boolean = hasOwner && isCurrent
}

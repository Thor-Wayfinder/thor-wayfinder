package app.wayfinder

/*
 * 1.5-beta3 step H0: the help registry's notes for developers (why a card or a page opens no sheet, which entry may be long
 * or say no default, the digits a text may type). Kept apart from HelpText.kt: these words are never on screen, so the
 * translation template leaves this file out (PotExtractor, as L10n.kt). HelpText reads them ([HelpText.noSheet] …).
 */
internal object HelpNotes {
    /** Ids that open nothing, each with its reason (NONE, HIDDEN, LATER). */
    val noSheet: Map<String, String> = mapOf(
        NavCards.EVERY.id to "a door to its page; its value lists what is inside",
        NavCards.COMBOS.id to "a door to its page",
        NavCards.TEST_IT.id to "a door; Test it explains itself and the controller feeds that page",
        NavCards.PAIRS.id to "a door to its page",
        NavCards.KB_DECK.id to "a fold: its value lists what is inside (folds get no sheet, N1)",
        NavCards.HUB_SCREEN.id to "hidden while Simplify.M1 is on (Where Wayfinder opens says it)",
        NavCards.YOUR_COMBOS.id to "hidden while Simplify.M1 is on (Where Wayfinder opens says it)",
        "pad:recentre" to "an action its value explains (Re-centre its sticks)",
        "pad:identity" to "What games see is a picture strip, not a setting (V7 drew it without a control); its text waits for a later release",
        "help:fix" to "the Help questions: the whole answer is on the card",
        "panel:ayn_rows" to "a row to Combos (Tap, hold and double tap)",
    )

    /** Pages with no sheet at all (H-1, everyRouteIsDecided): each route of HubPage.ALL, or a kind of page, has entries
     *  drawn on it or a reason here. */
    val noSheetPages: Map<String, String> = mapOf(
        HubPage.HOME to "Wayfinder's home: tiles, a status strip and warnings that act in one press",
        HubPage.MORE to "doors to the More pages: each value says what is on",
        HubPage.SEARCH to "a search box and its results",
        HubPage.TOUR to "the tour explains itself step by step",
        HubPage.LICENSES to "a list of licenses",
        HubPage.APPS to "the list of games and apps: each tile is a door",
        HubPage.PADTEST to "Test it: the controller feeds the page (its help button is a button under test)",
        "padtest:*" to "Test it: the controller feeds the page (its help button is a button under test)",
        HubPage.SHOTS to "the Screens page under another route: the sheets of the Screens page",
    )

    /** An entry over 120 words (never 150), with its reason (N4). */
    val LONG_OK: Map<String, String> = mapOf(
        NavCards.WHICH_SCREEN.id to "two controls in one card: the choice and Follows a game you move, and where it stays with one screen (GitHub #153)",
        NavCards.PAD_SPARES.id to "three jobs, the stand-ins and the trade rule",
        // 1.5-beta4 (2026-12-03): Mouse mode's triggers and its stick-click hold live here
        "features:deck" to "Keyboard & mouse, and Mouse mode where it can't open: its two clicks and its stick-click hold",
        // 1.5.1 (kb, GitHub #160): the switch and, under it while on, what the bar says (Full / Short / Empty)
        NavCards.KB_BAR.id to "two controls in one card: the switch and what the bar says (GitHub #160)",
        // 1.5.1 (Thor Guard): its last line says it can't be used with another memory tool (Thor Guard's Memory hash-checks the file)
        NavCards.MEM_GUARD.id to "what it changes, its risk and crash guard, and that it can't run with another memory tool",
        // 1.5.1 (custom pages, 2026-12-14 night): the page row's + and Page options join Arrange's keys
        "panel:arrange" to "the panel's pages, Arrange's keys and touch, new and named pages, the top row",
        NavCards.KB_DPAD.id to "every button of the keyboard, then the held directions, the clipboard page and its combo (GitHub #160)",
        // 1.5-beta4 (GitHub D#158): Korean joins Japanese and Chinese; its seven Shift letters count as seven words
        // 1.5-beta4 (b4l, 2026-12-04): the button under the drawing says where it goes ("Lights and more")
        "gc:page" to "the page's whole walk: the drawing, reset, controllers, Change a button and the button to the settings below",
        "keyboard:languages" to "three typing engines, each with its own keys, and which installs get them by default",
        "sleep:lid" to "the guard, its heat check, its default and the magnetic cable exception",   // 1.5-beta3 (GitHub D#149)
        // 1.5 (GitHub #159, 2026-12-06b): one sentence for AYN's bottom screen off undone as it comes on (device pass W1)
        "help:black" to "every way back for a dark bottom screen, and AYN's bottom screen off undone as it comes on",
        // 1.5.1 (ram-c): the Screen log also notes what Android closed for memory
        NavCards.HELP_SCREEN_LOG.id to "what the screens did, the report, and what Android closed for memory",
        // 1.5-beta3 (dfix3, 2026-11-27): the #149 sentence about the power button, after the device check D0
        NavCards.LID_MAGNET.id to "the window both ways, what ignored means, and the power button sentence (checked on the Thor)",
        // 1.5-beta3 (dfix3, 2026-11-27): one switch, two bars
        NavCards.IDLE.id to "the timer's start, every wait (the home screen app's own setting too) and how a touch wakes it",
        NavCards.NAVBAR.id to "two jobs on one switch: the navigation bar guard and the gesture bar, with its popup's two choices, flicker, restart and uninstall notes",
        // 1.5-beta3 (panel rework): a fourth choice
        NavCards.BUTTON_COLOURS.id to "four choices: Your own's pickers and the letter rule, its Other buttons groups (1.5-beta4), and Thor rainbow's printed letters",
        NavCards.PANEL_ARRANGE.id to "the whole new panel in one sheet: pages, Arrange's keys and touch, new pages, the top row",
        // 1.5-beta3 (GitHub #153): where Wayfinder opens with one screen or on a TV
        NavCards.WHERE_OPENS.id to "the three choices, and where it opens with one screen or on a TV",
        // 1.5-beta3 b3zb slice 7d-2 (GitHub #153)
        NavCards.DOCK_SCREENS.id to "two questions in one card: which of the Thor's screens turn off on a TV, and what a plugged-in screen is on a one-screen handheld",
        // 1.5-beta4 item 16 (GitHub D#113, H17)
        NavCards.HEADEQ.id to "the outputs, the presets, the curve by touch and by D-pad, and the file import with its formats",
    )

    /** A setting's CARD or INSET entry that never says "default", with its reason (rule 6: both states and the default). */
    val NO_DEFAULT: Map<String, String> = mapOf(
        NavCards.LIMIT80.id to "AYN's own setting: Wayfinder shows it and keeps no default of its own",
        NavCards.DIRECT.id to "AYN's own setting: Wayfinder shows it and keeps no default of its own",
        "sleep:credit" to "a credit, not a setting",
        "pairs:page" to "an action: its list says what each pair does",
        // step H1 (the second readers' lists)
        "thor:face" to "AYN's own controller style: Wayfinder keeps no default of its own for the positions",
        NavCards.HOME_TWICE.id to "AYN's own setting: Wayfinder shows it and keeps no default of its own",
        NavCards.BRIGHTNESS.id to "levels, not a setting with a default",
        NavCards.VOLUME.id to "levels, not a setting with a default",
        NavCards.SLEEP_LOG.id to "a log, not a setting",
        NavCards.HELP_SCREEN_LOG.id to "a log, not a setting",                  // 1.5 (GitHub #159)
        "lights:same" to "not a stored switch: on while both rings share a colour",
        "help:black" to "an action, not a setting",
        NavCards.ORDER.id to "an order, not a setting with a default: its list shows it",
        // 1.5-beta3 b3zb: Game controls' pickers, lists and actions
        "gc:mouse" to "a picker: the button becomes the mouse button picked, nothing is set before",
        "gc:touch" to "a picker: the spot is where you touch, nothing is set before",
        "gc:actions" to "a picker: the button becomes the action picked, nothing is set before",
        "gc:presets" to "actions, each applied once: no setting with a default",
        "gc:which" to "a list of what the page edits, not a setting",
        NavCards.GC_BRING_BACK.id to "actions on kept controls, not a setting with a default",
    )

    /** Digits a text may type, each with its reason (everything else comes from a constant: {n:} {s:} {min:}). */
    val ALLOWED_NUMBERS: Map<String, String> = mapOf(
        "80 %" to "AYN's fixed charge limit, also in the card's title",
        "Android 13" to "the system's name",
        "ClusterTune 1.5" to "the ClusterTune version whose app API the tile needs (1.5-beta4, GitHub #156)",
        "1 to 0" to "the number row's keys",
        "F1 to F12" to "key names",
        "F5" to "a key name",
        "Ctrl+Z" to "a key name",
        "player 1" to "the first player's name in games",
        "?123" to "the keyboard's key label",
        "1.5-beta3" to "a release name",
        // 1.5-beta3 b3zb: Game controls' sheets
        "2nd" to "How it fires' choices as drawn (Fire.label: Hold: 2nd, Twice: 2nd)",
        "4 directions" to "a stick job's name as drawn (PartPanelRules.jobWord)",
        "120 Hz" to "the refresh rate choice as drawn (Performance)",
        "60 Hz" to "the refresh rate choice as drawn (Performance)",
        "Wi-Fi 7" to "the Wi-Fi standard's name (1.5-beta4: the Wi-Fi scanner guard)",
    )

}

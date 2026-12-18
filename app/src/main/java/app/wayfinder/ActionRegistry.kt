package app.wayfinder

/**
 * The set of actions Thor Wayfinder can perform. This is the shared vocabulary
 * that the UI (Hub buttons, quick menu) and the input layer (gestures, button
 * chords) both target, so every trigger routes through one execution path in
 * [ForegroundAppService.perform]. New features add an entry here and a branch there.
 *
 * UI-agnostic on purpose (no icons/Compose here) — the UI maps actions to icons.
 */
enum class ThorAction(val title: String, val description: String) {
    SWAP_OR_SEND("Move / swap apps", "Move the app to the other screen, or swap them if both screens have one"),
    CLEAR_BACKGROUND("Close background apps", "Closes the apps you're not using, but keeps the ones on the screens"),
    /** 1.1: close the game without Android's multitask view (it broke the handheld feel). */
    CLOSE_APP("Close this app", "Closes the app on the screen that has the controller, and goes home there"),
    RECENTS("Recent apps", "Open the multitask view"),
    BACK("Back", "Android's normal Back"),
    // Wired in later phases; present now so bindings/UI can reference them.
    SCREENSHOT("Screenshot", "Capture the top, bottom or both screens (pick which in ${Say.path(NavCards.SCREENSHOTS)})"),
    TOGGLE_SECOND_SCREEN("Bottom screen off / on", "Turn the bottom screen off, or back on"),
    /** Build 18 (GitHub #91): the top screen's blank (the quick panel's "Bottom screen only"), on a combo. */
    TOGGLE_TOP_SCREEN("Top screen off / on", "Turn the top screen off, or back on. A tap on it wakes it too"),
    /** 1.5-beta3 (GitHub D#146): both screens black (an OLED pixel off) while the game keeps running and the Thor stays awake,
     *  for a long grind. Never bound by default. */
    BOTH_DARK("Both screens dark", "Both screens go black while the game keeps running. A double tap or the same combo brings them back"),
    TOGGLE_KEEP_AWAKE("Stay awake", "The screens don't turn off on their own (press again to stop)"),
    /** 1.3: sleep without the power button (Reddit request). */
    SLEEP("Sleep", "Both screens off, like a press on the power button"),
    /** 1.3 (GitHub #12): the game's guide page and notes — the other screen, or beside the game. */
    GUIDE("Guide & notes", "The game's guide page and your notes: on the other screen, or beside the game on one screen"),
    /** 1.3 (GitHub #17): AYN's virtual mouse on / off. 1.5-beta2 (Q9, GitHub D#111): while it's on AYN takes the Thor's
     *  face buttons and D-pad, so a combo ending on one of them can't turn it off; Home and Back reach Wayfinder (the Thor's
     *  own names: AYN's mouse is the Thor's). */
    AYN_MOUSE("AYN's mouse mode", "AYN's virtual mouse on or off; click a stick for the pointer. To turn it off, use " +
        "${ThorButton.HOME.printed} + ${ThorButton.BACK.printed}"),     // 1.5-beta2 (Q9, review): 20 words at most, the why above
    /** 1.5-beta4 (item 8, GitHub #155, D#111; H9 i a): Wayfinder's own Mouse mode ([MouseMode]): a pointer every
     *  connected controller moves, the same action again turns it off (any combo, Home + A too). AYN's stays above, renamed
     *  "AYN's mouse mode" (label only: stored bindings keep the enum name, so combos bound to it keep AYN's). */
    MOUSE("Mouse mode", MouseModeRules.line(ThorButton.R2.printed, ThorButton.L2.printed)),
    /** 1.5-beta2 (Q1, GitHub D#127, #3): a short Mode press for the game on the pressing controller's own pad (the Thor's
     *  copy: the input layer's virtual press). Android turns a Mode the game ignores into Home (Generic.kcm). */
    GUIDE_BUTTON("Guide button (Xbox / PS)", "A press of the Xbox / PS button for the game (Moonlight, Steam Link). " +
        "A game that ignores it gets Home"),                             // 1.5-beta2 (Q1, review): 20 words at most
    /** 1.5-beta3 (GitHub D#135): the music or video playing in the background, through [MediaNow.key] (the quick panel's
     *  Media card's path: root `cmd media_session dispatch`, the media key without the root bridge). */
    MEDIA_PLAY_PAUSE("Play / pause", "Plays or pauses the music or video playing in the background, like Spotify or YouTube"),
    MEDIA_NEXT("Next track", "Skips to the next track of what's playing in the background"),
    MEDIA_PREVIOUS("Previous track", "Back to the previous track of what's playing in the background"),
    /** 1.3: the game's gyro paused / back on (a combo, the AYN button, a button's long press). */
    GYRO_TOGGLE("Gyro on / off", "Pause the game's gyro, or turn it back on (set it up in ${Say.path(NavCards.GC_GYRO)})"),
    /** 1.4 (GitHub #58): the quick panel's screen recording, on a combo. Build 18 (GitHub #98): its folder is a choice. */
    RECORD_SCREEN("Record the screen", "Start or stop a video of the top screen (where it's saved: ${Say.path(NavCards.SCREENSHOTS)})"),
    /** 1.4 (Reddit): the app on the screen WITHOUT the controller. */
    CLOSE_OTHER("Close the other screen's app", "Closes the app on the screen the controller isn't on, and goes home there"),
    /** 1.4 (GitHub #51, Reddit): AYN's own drawer — e.g. the AYN button's hold, with the quick panel on its tap. */
    AYN_DRAWER("AYN's drawer", "AYN's own drawer, as the AYN button opened it before Wayfinder"),
    /** 1.4 (Reddit): a finger swipe on the controller's screen — Shorts, web pages, galleries. */
    SWIPE_UP("Swipe up", "A finger swipe up on the controller's screen: the next video, scroll down"),
    SWIPE_DOWN("Swipe down", "A finger swipe down on the controller's screen: the previous video, scroll up"),
    SWIPE_LEFT("Swipe left", "A finger swipe to the left on the controller's screen: the next page or photo"),
    SWIPE_RIGHT("Swipe right", "A finger swipe to the right on the controller's screen: the previous page or photo"),
    /** 1.4 (GitHub #51): Home on the screen that has the controller (what Home does by default). */
    HOME_HERE("Home on the controller's screen", "Goes home on the screen the controller works"),
    FOCUS_SWITCH_UP("Controller to the top screen", "The controller now works the top screen"),
    FOCUS_SWITCH_DOWN("Controller to the bottom screen", "The controller now works the bottom screen"),
    FOCUS_LOCK_TOGGLE("Lock the controller", "Keep the controller on its screen: touching the other one won't move it"),
    KEYBOARD("Keyboard & mouse", "Keys and a trackpad for the game, on the other screen"),
    /** 1.5.1 (kb, GitHub #160): Wayfinder Keyboard's keys for the text box in use, on a combo; the same combo hides them.
     *  Never bound by default. */
    SHOW_KEYBOARD("Show the keyboard", "Wayfinder Keyboard's keys for the text box in use. The same combo hides them"),
    QUICK_MENU("Quick panel", "Brightness, volume, performance, fan and your shortcuts on the bottom screen, or on the TV or monitor you play on"),
    BRIGHTER("Brighter", "Both screens brighter, keeping their difference"),
    DIMMER("Dimmer", "Both screens dimmer, keeping their difference"),
    /** 1.3.1 (GitHub #44): one screen's brightness, and the volume — both screens or one. */
    TOP_BRIGHTER("Top screen brighter", "Only the top screen gets brighter"),
    TOP_DIMMER("Top screen dimmer", "Only the top screen gets dimmer"),
    BOTTOM_BRIGHTER("Bottom screen brighter", "Only the bottom screen gets brighter"),
    BOTTOM_DIMMER("Bottom screen dimmer", "Only the bottom screen gets dimmer"),
    LOUDER("Louder", "Both screens louder, keeping their difference"),
    QUIETER("Quieter", "Both screens quieter, keeping their difference"),
    TOP_LOUDER("Top screen louder", "Only the top screen's apps get louder"),
    TOP_QUIETER("Top screen quieter", "Only the top screen's apps get quieter"),
    BOTTOM_LOUDER("Bottom screen louder", "Only the bottom screen's apps get louder"),
    BOTTOM_QUIETER("Bottom screen quieter", "Only the bottom screen's apps get quieter"),
    /** 1.3.2 (GitHub #42, what Mjolnir does): a screen's home, whichever screen has the controller. */
    HOME_TOP("Home on the top screen", "The top screen goes to its home screen"),
    HOME_BOTTOM("Home on the bottom screen", "The bottom screen goes to its home screen"),
    HOME_BOTH("Home on both screens", "Both screens go to their home screens"),
    FPS_COUNTER("Frame rate (FPS)", "Show or hide the frame-rate counter (where: Screens)"),
    // dev build 16 (theme F): no button letter in a fixed text — the combo is the way back on every controller
    GAME_CONTROLS("Game controls", "The game's buttons, gyro and macros, while you play; the same combo goes back to the game"),
    /** Round 8: opens an app, an app pair or a Wayfinder page — the target is on the binding
     *  ([Binding.arg], see [OpenTargets]); several can exist, each on its own combo. */
    OPEN("Open an app, a pair or a page", "Your own combos that open something (Combos page, bottom)"),
    /** Build 18 (GitHub #83): the accessibility service off (disableSelf) — one press in Wayfinder turns it back on. */
    WAYFINDER_OFF("Turn Wayfinder off", "Its accessibility service off until you turn it back on in Wayfinder, for games that refuse to run beside one"),
    /** Build 18 (GitHub #81): a combo that does nothing — e.g. a Home tap that must never leave the game. */
    NOTHING("Nothing", "The press does nothing"),
    ;
}

/** Build 18 (E1, D22 / pF20): the name where a full title wraps — the combos sheet's one-line cards. Pure; every action
 *  without a shorter name is its [ThorAction.title] (the 3 fingers' "3 fingers: tap" is the sheet's, not an action's). */
val ThorAction.shortTitle: String get() = when (this) {
    ThorAction.TOGGLE_SECOND_SCREEN -> "Bottom screen off/on"
    ThorAction.TOGGLE_TOP_SCREEN -> "Top screen off/on"
    ThorAction.FOCUS_SWITCH_UP -> "Controller to top"
    ThorAction.FOCUS_SWITCH_DOWN -> "Controller to bottom"
    ThorAction.GUIDE_BUTTON -> "Guide button"           // 1.5-beta2 (Q1)
    else -> title
}

/** Thin façade so callers don't reach into the service directly. */
object ActionRegistry {
    fun perform(action: ThorAction): Boolean = ForegroundAppService.perform(action)

    /** Actions that are fully implemented today (for enabling/greying UI). */
    fun isImplemented(action: ThorAction): Boolean = when (action) {
        ThorAction.SWAP_OR_SEND, ThorAction.CLEAR_BACKGROUND,
        ThorAction.RECENTS, ThorAction.BACK, ThorAction.TOGGLE_SECOND_SCREEN,
        ThorAction.TOGGLE_KEEP_AWAKE, ThorAction.FOCUS_SWITCH_UP, ThorAction.FOCUS_SWITCH_DOWN,
        ThorAction.FOCUS_LOCK_TOGGLE, ThorAction.SCREENSHOT, ThorAction.KEYBOARD,
        ThorAction.BRIGHTER, ThorAction.DIMMER, ThorAction.FPS_COUNTER, ThorAction.QUICK_MENU,
        ThorAction.GAME_CONTROLS, ThorAction.OPEN, ThorAction.CLOSE_APP, ThorAction.SLEEP, ThorAction.AYN_MOUSE, ThorAction.MOUSE, ThorAction.GUIDE, ThorAction.GYRO_TOGGLE,
        ThorAction.TOP_BRIGHTER, ThorAction.TOP_DIMMER, ThorAction.BOTTOM_BRIGHTER, ThorAction.BOTTOM_DIMMER,
        ThorAction.LOUDER, ThorAction.QUIETER, ThorAction.TOP_LOUDER, ThorAction.TOP_QUIETER,
        ThorAction.BOTTOM_LOUDER, ThorAction.BOTTOM_QUIETER,
        ThorAction.HOME_TOP, ThorAction.HOME_BOTTOM, ThorAction.HOME_BOTH,
        ThorAction.RECORD_SCREEN, ThorAction.CLOSE_OTHER, ThorAction.AYN_DRAWER, ThorAction.HOME_HERE,
        ThorAction.SWIPE_UP, ThorAction.SWIPE_DOWN, ThorAction.SWIPE_LEFT, ThorAction.SWIPE_RIGHT,
        ThorAction.TOGGLE_TOP_SCREEN, ThorAction.WAYFINDER_OFF, ThorAction.NOTHING,
        ThorAction.GUIDE_BUTTON, ThorAction.BOTH_DARK, ThorAction.MEDIA_PLAY_PAUSE, ThorAction.MEDIA_NEXT, ThorAction.MEDIA_PREVIOUS,
        ThorAction.SHOW_KEYBOARD -> true                                // 1.5.1 (kb)
        else -> false
    }
}

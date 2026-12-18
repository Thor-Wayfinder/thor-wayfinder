package app.wayfinder

/**
 * 1.5-beta3 (GitHub #153, design (b) 1): the one door of every action that needs the device's two
 * screens. [ForegroundAppService.perform] asks it once, right after the tour's practice: with two screens ([ScreenLayout.TWO],
 * the Thor undocked) every action goes as before (its first line; with a TV beside them, Top screen off / on says why
 * instead of blacking out the TV); with one screen or on a TV a two-screen action says why
 * in a pill instead of doing nothing, or acting on a screen nobody sees. Pure (ScreenGateTest).
 */
internal object ScreenGate {
    sealed class Verdict {
        /** As asked. */
        object Go : Verdict()
        /** Done as [to] instead (Home on the top or both screens: Android's own Home on the screen the user sees). */
        data class Redirect(val to: ThorAction) : Verdict()
        /** Not done: [words] say why. */
        data class Refuse(val words: String) : Verdict()
    }

    /** Two screens beside a TV: the actions that would black out the top screen, the TV's picture (b3zc: Both screens dark too). */
    val TV_KEEPS_TOP = setOf(ThorAction.TOGGLE_TOP_SCREEN, ThorAction.BOTH_DARK)

    /** [action] with the screens laid out as [layout]; [mainIsTv]: the screen the user looks at is a TV that shows its own
     *  content ([ForegroundAppService.mainScreen]). [panel]: the device has its own bottom panel, lit or not
     *  ([ScreenState.panelBottom]): without one the words never name a bottom screen (an Odin on a TV has none). [tv]: a TV
     *  or monitor is plugged in ([ScreenState.tvs]). Every action is listed (no `else`): a new one must say what it does here. */
    fun verdict(action: ThorAction, layout: ScreenLayout, mainIsTv: Boolean, panel: Boolean = true, tv: Boolean = false,
                topDark: Boolean = false, bothDark: Boolean = false): Verdict {
        // b3zc (review): only the way that turns the top screen off is refused beside a TV. A top screen already dark under
        // Wayfinder's cover ([topDark]: Top screen off; [bothDark]: Both screens dark), from before the TV was plugged, turns
        // back on with the same combo: refused, the TV that mirrors it stayed black with "the top screen stays on"
        val ending = (action == ThorAction.TOGGLE_TOP_SCREEN && topDark) || (action == ThorAction.BOTH_DARK && bothDark)
        // two screens: every action as before. With a TV beside them (the dock left the bottom lit, Screens' With a TV
        // plugged in), the top screen is the TV's picture: Wayfinder's black cover on it would black out the TV. b3zc (the owner's
        // calls 1): Both screens dark blanks the top too, so it says the same, as it is refused docked (Q3)
        if (layout == ScreenLayout.TWO) return if (tv && action in TV_KEEPS_TOP && !ending) Verdict.Refuse(ScreenWords.TV_TOP) else Verdict.Go
        val docked = layout == ScreenLayout.DOCKED
        fun no(one: String, onTv: String): Verdict = Verdict.Refuse(if (docked) onTv else one)
        return when (action) {
            ThorAction.SWAP_OR_SEND -> no(ScreenWords.ONE_MOVE, ScreenWords.TV_MOVE)
            ThorAction.CLOSE_OTHER -> no(ScreenWords.ONE_CLOSE_OTHER, ScreenWords.TV_CLOSE_OTHER)
            ThorAction.FOCUS_SWITCH_UP, ThorAction.FOCUS_SWITCH_DOWN, ThorAction.FOCUS_LOCK_TOGGLE ->
                no(ScreenWords.ONE_CONTROLLER, ScreenWords.TV_CONTROLLER)
            // the bottom screen's own actions; BOTTOM_LOUDER / QUIETER: LinkedVolume.setBottomOnly writes the second screen's
            // volume and learns the difference, with no screen to hear it
            ThorAction.TOGGLE_SECOND_SCREEN, ThorAction.HOME_BOTTOM, ThorAction.BOTTOM_BRIGHTER, ThorAction.BOTTOM_DIMMER,
            ThorAction.BOTTOM_LOUDER, ThorAction.BOTTOM_QUIETER -> no(ScreenWords.ONE_BOTTOM, if (panel) ScreenWords.DOCKED_BOTTOM else ScreenWords.ONE_BOTTOM)
            ThorAction.TOGGLE_TOP_SCREEN -> if (docked && ending) Verdict.Go else no(ScreenWords.ONE_TOP, ScreenWords.TV_TOP)
            // one screen: it blanks the only screen and a tap wakes it. On a TV: refused (decision Q3), except its end (b3zc)
            ThorAction.BOTH_DARK -> if (docked && !ending) Verdict.Refuse(ScreenWords.TV_BOTH_DARK) else Verdict.Go
            // 1.5-beta4 (item 8, H9 iii a): where Keyboard & mouse can't open (one screen, a TV), its combo (Home + Y)
            // turns Wayfinder's Mouse mode on / off instead: a pointer the controller moves, on the screen the user sees
            ThorAction.KEYBOARD -> Verdict.Redirect(ThorAction.MOUSE)
            // never a home started on a TV by its display: Android's own Home on the controller's screen
            ThorAction.HOME_TOP, ThorAction.HOME_BOTH -> Verdict.Redirect(ThorAction.HOME_HERE)
            ThorAction.BRIGHTER, ThorAction.DIMMER, ThorAction.TOP_BRIGHTER, ThorAction.TOP_DIMMER ->
                if (docked && mainIsTv) Verdict.Refuse(ScreenWords.TV_BRIGHTNESS) else Verdict.Go
            // the screen the user sees: these act there already (the controller's screen, the screen worked out at the moment)
            ThorAction.CLEAR_BACKGROUND, ThorAction.CLOSE_APP, ThorAction.RECENTS, ThorAction.BACK, ThorAction.SCREENSHOT,
            ThorAction.TOGGLE_KEEP_AWAKE, ThorAction.SLEEP, ThorAction.GUIDE, ThorAction.AYN_MOUSE, ThorAction.MOUSE, ThorAction.GUIDE_BUTTON,
            ThorAction.MEDIA_PLAY_PAUSE, ThorAction.MEDIA_NEXT, ThorAction.MEDIA_PREVIOUS, ThorAction.GYRO_TOGGLE,
            ThorAction.RECORD_SCREEN, ThorAction.AYN_DRAWER, ThorAction.SWIPE_UP, ThorAction.SWIPE_DOWN, ThorAction.SWIPE_LEFT,
            ThorAction.SWIPE_RIGHT, ThorAction.HOME_HERE, ThorAction.QUICK_MENU, ThorAction.LOUDER, ThorAction.QUIETER,
            ThorAction.TOP_LOUDER, ThorAction.TOP_QUIETER, ThorAction.FPS_COUNTER, ThorAction.GAME_CONTROLS, ThorAction.OPEN,
            ThorAction.WAYFINDER_OFF, ThorAction.NOTHING,
            ThorAction.SHOW_KEYBOARD -> Verdict.Go                      // 1.5.1 (kb): the keyboard places itself (a TV too)
        }
    }
}

/**
 * GitHub #153: the words of one screen and of a TV, one place (the gate's pills, the quick panel's dimmed shortcuts, the
 * greyed rows, the help). Plain, one short line each; "One screen" is the UI's word (decision Q9), the TV is "the TV".
 */
internal object ScreenWords {
    // one built-in screen, no TV
    const val ONE_MOVE = "One screen: there's no other screen to move the app to"
    const val ONE_CLOSE_OTHER = "One screen: there's no other screen's app to close"
    const val ONE_CONTROLLER = "One screen: the controller is already on it"
    /** Also on a TV when the device has no second screen of its own: never "the bottom screen" where there is none. */
    const val ONE_BOTTOM = "One screen: this handheld has no second screen"
    const val ONE_TOP = "One screen: it stays on"
    const val ONE_KEYS_MOUSE = "Keyboard & mouse needs two screens"
    // on a TV or monitor
    const val TV_MOVE = "On a TV: Wayfinder uses one screen, the one you see"
    const val TV_CLOSE_OTHER = "On a TV: Wayfinder uses one screen, so there's no other app to close"
    const val TV_CONTROLLER = "On a TV: the controller stays on the screen you see"
    /** The words of 1.5-beta3's docked Bottom screen off / on (decision 3), kept. */
    const val DOCKED_BOTTOM = "Docked: the bottom screen stays off"
    /** b3zc (the owner's calls 4): not "the TV shows this screen", wrong when the TV shows its own apps. */
    const val TV_TOP = "On a TV: the top screen stays on"
    const val TV_BOTH_DARK = "On a TV: turn the TV off instead"
    const val TV_KEYS_MOUSE = "Keyboard & mouse needs two screens. On a TV, a USB or Bluetooth keyboard and mouse work"
    const val TV_BRIGHTNESS = "On a TV, use the TV's own brightness"
    // both
    const val PAIRS = "App pairs need two screens"
    /** A quick panel shortcut or a Hub row that needs the two screens, dimmed. */
    const val NEEDS_TWO = "Needs two screens"
    const val OFF_ON_TV = "Off while on a TV. Comes back when you unplug"

    /** A dimmed row's line: [NEEDS_TWO] with one screen, [OFF_ON_TV] on a TV; null with two screens (the row acts). [panel]:
     *  the device has its own bottom panel; without one, on a TV too, [NEEDS_TWO] (unplugging gives it no second screen). */
    fun greyed(layout: ScreenLayout, panel: Boolean = true): String? = when (layout) {
        ScreenLayout.TWO -> null
        ScreenLayout.ONE -> NEEDS_TWO
        ScreenLayout.DOCKED -> if (panel) OFF_ON_TV else NEEDS_TWO
    }

    /** b3zc W04: the Screens page's line under its title; one screen or docked ([greyed] non-null), no "the bottom screen". */
    fun screensSubtitle(greyed: String?): String =
        if (greyed == null) "Brightness, the bottom screen and how they look" else "Brightness and how the screen looks"
    /** b3zc W04: the Hub's Screens card, as [screensSubtitle]. */
    fun screensSummary(greyed: String?): String =
        if (greyed == null) "Brightness · bottom screen · pairs" else "Brightness · pairs"
    /** b3zc W04: the strip's Controller cell: with two screens [where] and [how] ("Top screen · stays where you send it");
     *  one screen "One screen", docked "TV" (no other screen to send it to). */
    /** b3ze: where the controller is, in the strip's and the sheet's words (one wording, D10): [screen] the controller's
     *  screen (null: the service is off), [bottom] the Thor's own bottom screen. Never "Bottom screen" for a TV (#153). */
    fun controllerWhere(screen: Int?, bottom: Int?): String = when (screen) {
        null -> "Off"
        0 -> "Top screen"
        bottom -> "Bottom screen"
        else -> "TV"
    }

    fun stripController(layout: ScreenLayout, where: String, how: String): String = when (layout) {
        ScreenLayout.TWO -> "$where · $how"
        ScreenLayout.ONE -> "One screen"
        ScreenLayout.DOCKED -> "TV"
    }

    /** A screen as the pills say it ("Controller on the top screen"): [top] is the top screen, the bottom screen [second] the
     *  bottom one, any other (a TV, [ScreenState.tvs]) the TV. Never "bottom screen" for a TV. */
    fun name(d: Int, top: Int, second: Int?): String = when (d) {
        top -> "top screen"
        second -> "bottom screen"
        else -> "TV"
    }

    /** Every line here (ScreenGateTest reads them for the house rules). */
    val ALL = listOf(ONE_MOVE, ONE_CLOSE_OTHER, ONE_CONTROLLER, ONE_BOTTOM, ONE_TOP, ONE_KEYS_MOUSE, TV_MOVE, TV_CLOSE_OTHER,
        TV_CONTROLLER, DOCKED_BOTTOM, TV_TOP, TV_BOTH_DARK, TV_KEYS_MOUSE, TV_BRIGHTNESS, PAIRS, NEEDS_TWO, OFF_ON_TV)
}

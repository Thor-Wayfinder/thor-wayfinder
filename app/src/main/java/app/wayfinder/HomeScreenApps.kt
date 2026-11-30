package app.wayfinder

/** GitHub #150: launchers are never tracked as screen apps ([ForegroundAppService.displayApps]), so their own settings were
 *  saved but never read. The launcher last seen in front on each screen; written on the main thread, read anywhere. */
internal class LauncherFronts {
    private val on = java.util.concurrent.ConcurrentHashMap<Int, String>()
    /** [pkg] came to the front on [display]. True: another launcher than before there (or the first one seen). */
    fun seen(display: Int, pkg: String): Boolean = on.put(display, pkg) != pkg
    fun on(display: Int): String? = on[display]
    /** Screens gone (a TV unplugged): their entries go. */
    fun keepOnly(displays: Collection<Int>) { on.keys.retainAll(displays.toSet()) }
}

/** The rules that let a home screen app's own settings count (GitHub #150). Pure (HomeScreenAppsTest). */
internal object HomeScreenApps {
    /** CATEGORY_HOME answerers that are no home screen (Settings' FallbackHome, the permission controller). */
    val NOT_HOMES = setOf("com.android.settings", "com.android.permissioncontroller")

    /** The home screen app whose settings count on a screen: its [launcher] in front, only while no app is open on either
     *  screen ([trackedTop], [trackedBottom]). Null: every reader as before. */
    fun counting(trackedTop: String?, trackedBottom: String?, launcher: String?): String? =
        launcher?.takeIf { trackedTop == null && trackedBottom == null }

    /** Performance, fan, refresh rate: the tracked apps; with none, the homes in front, once each. */
    fun perfApps(tracked: List<String>, homes: List<String>): List<String> = tracked.ifEmpty { homes.distinct() }

    /** A screen's frame-rate counter: its app; else its [home] only with its own "Shown" ([homeFps]), and not again for the
     *  package already counted on the top screen ([shownTop]: the root helper counts by package, not by screen). */
    fun counterOver(app: String?, home: String?, homeFps: Boolean?, shownTop: String? = null): String? =
        app ?: home?.takeIf { homeFps == true && it != shownTop }

    /** The pad tick's look at the controller's screen: fill a missing entry from its top window ([topIsHome]), never while a
     *  move or Recents is on the way ([busy]: Recents is launcher3's). */
    fun tickFills(entry: String?, tracked: String?, topIsHome: Boolean, busy: Boolean): Boolean =
        entry == null && tracked == null && topIsHome && !busy

    /** The seed's look right after a start: an app already in front sends no event either. Tracked first ([isPkg], no home,
     *  not [ignored]: Wayfinder, the keyboard, a dialog), so no home counts beside it. */
    fun seedTracks(isPkg: Boolean, isHome: Boolean, ignored: Boolean): Boolean = isPkg && !isHome && !ignored

    /** The Games grid: the app drawer's packages, plus the default [home] when it has no drawer entry. Only a real home
     *  ([homes]: the chooser's "android" is none), never Wayfinder ([own]), never twice. */
    fun withHome(drawer: List<String>, home: String?, own: String, homes: Set<String>): List<String> =
        if (home == null || home == own || home !in homes || home in drawer) drawer else drawer + home

    /** 1.5-beta3 dfix (#150 D19): a home screen app's bottom-screen black cover for [screen] waits while the Hub is on it
     *  ([hubOn]: its screen, null = none). Wayfinder is no tracked app, so a home's "Off" counted under the Hub and hid it.
     *  Only a home's rule ([homeRule]: no app tracked on the top screen): a game started from the Hub on the bottom keeps
     *  its own Off (the Hub stays resumed there, so [hubOn] stays set while the game plays). */
    fun coverWaits(screen: Int, hubOn: Int?, homeRule: Boolean, controlsOn: Int? = null): Boolean =
        (homeRule && hubOn == screen) || controlsOn == screen

    /** 1.5-beta3 b3y (T01, R4-F1): Game controls is open on [screen] ([controlsOn]: its screen, null = none open). Any app's Off
     *  waits for it there (the game's own too): the cover went over the open page, and the page stayed under it. Applied when
     *  the page closes ([ForegroundAppService]'s coverForControls). */
    fun controlsWait(screen: Int, controlsOn: Int?): Boolean = controlsOn == screen

    /** 1.5-beta3 b3y (T02, R5-F1): the Hub was left with the bottom screen dark ([blanked]) while the app on top says Keep on
     *  ([keepOn]): it wakes again. The Hub is no tracked app, so the game "came back" without a top-app change and its Keep on
     *  never ran. Never over Both screens dark ([bothDark]) or Dock's blank ([dock]); an Off is not touched (only a wake). */
    fun keepOnAgain(keepOn: Boolean, blanked: Boolean, bothDark: Boolean, dock: Boolean): Boolean =
        keepOn && blanked && !bothDark && !dock

    /** What a bottom-screen "Off" does now ([ForegroundAppService.onTopAppMaybeChanged]'s BLANK branch). */
    enum class Cover { BLANK, WAIT, LIFT, KEEP }

    /** 1.5-beta3 dfix2 (#150 D19, F4): a home's Off waits while the Hub is on that screen ([waits]: [coverWaits]) whichever way
     *  the cover came up. [blanked]: a cover is up there; [ours]: the policy put it up (a game's Off that the home in front
     *  now follows, with the Hub still under it): it lifts. Only checked when no cover was up, a game's cover stayed over
     *  the Hub once the game left. A cover the policy did not make stays: the 3-finger blank is the user's own and newer
     *  than the Hub, the idle cover is the user's timer (it never comes while the Hub has the controller); a touch wakes
     *  either. The home's rule still waits under it, so it applies once the Hub is left. */
    fun coverStep(waits: Boolean, blanked: Boolean, ours: Boolean): Cover = when {
        waits && blanked && ours -> Cover.LIFT
        waits -> Cover.WAIT
        blanked -> Cover.KEEP
        else -> Cover.BLANK
    }

    /** 1.5-beta3 dfix2 (#150 D19, R7a O1): a cover that waited for the Hub ([coverForHub]) applies once the Hub is on another
     *  screen than [screen] ([hubOn]: the Screens card's Top moved it), as when the Hub is left: the Hub's new window can come
     *  up before the old one goes, whose leave then counts no more. The same as the Hub opened on top: the bottom's "Off"
     *  wins over the combos sheet. */
    fun coverAgain(coverForHub: Boolean, hubOn: Int, screen: Int?): Boolean = coverForHub && screen != null && hubOn != screen

    /** 1.5-beta3 O-TRA1 / O-TB2 (retest b3o): when a home in front is looked for again, after its window event named no
     *  screen or after the Hub was left: twice, as for Recents (the window list can still show the old window at the first). */
    val LOOKS_MS = listOf(250L, 900L)

    /** 1.5-beta3 O-TRA1 / O-TB2: a screen's top window [top] shows a home ([topIsHome]): [event]'s, when a home's event named
     *  no screen (null: any home, the Hub left), with nothing on the way ([busy]: a move, Recents opening or open there, as
     *  [tickFills]). It is then that home's own event on that screen: the app tracked there is left (its window event lost
     *  or with no screen, the app stayed tracked: the home's own refresh rate and bottom screen waited for the next app,
     *  Guide & notes saw no new arrival). Pure. */
    fun homeInFront(top: String?, topIsHome: Boolean, event: String?, busy: Boolean): Boolean =
        top != null && topIsHome && !busy && (event == null || top == event)
}

/** The words for a home screen app's pages (GitHub #150). */
internal object HomeScreenWords {
    // review fix: only what reads the home (perf, refresh, bottom screen, frame rate; combos; lights), not Opens on or the guide
    const val PAGE = "A home screen app: Performance and screen, Wayfinder combos and lights count while no app is open on either screen."
    fun perf(label: String) = "While $label is in front and no app is open. Usual: what the quick panel is set to."   // b3zb (gc_words 1.9)
}

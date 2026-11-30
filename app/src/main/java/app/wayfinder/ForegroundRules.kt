package app.wayfinder

/**
 * 1.5-beta3 (panel rework SPEC 7, AUDIT 3.4 options A, B and C): which app is "in front" on a screen, as pure rules the
 * service ([ForegroundAppService]) asks. A helper window another package opens over a game (a sign-in, a consent, an
 * achievement banner, an ad, a purchase sheet) used to take the game's place in `displayApps`: the quick panel named
 * "Google Play services" over Subnautica, and the game's lights, gyro and performance fell back to the usual. The fix is the
 * mechanism, never a list of packages (no package name is written here):
 *  A. the root of the top task names the app (a helper activity started into the game's task names the game);
 *  B. when a window goes, look again at what is on the screen (the game is simply uncovered: it sends no new event);
 *  C. at panel open, the tracked app must still have a window on that screen.
 */
internal object ForegroundRules {
    /** What a window-state event on a screen means for the app tracked there. */
    sealed interface Front {
        /** [pkg] is the app in front now. */
        data class Take(val pkg: String) : Front
        /** The tracked app stays (a popup or banner over it). */
        object Keep : Front
        /** Ask root for the top task's root package, then [front] again with it as the task root. */
        object Ask : Front
    }

    /** What a removed window means for the app tracked on a screen. */
    sealed interface Reconcile {
        /** Nothing to change. */
        object Keep : Reconcile
        /** The screen shows only a launcher: no app there (today's rule). */
        object Drop : Reconcile
        /** [pkg]'s window is on top now: it is the app there. */
        data class Take(val pkg: String) : Reconcile
    }

    /** How long a task root read by root stays good for the same screen and event package (ms). */
    const val TASK_ROOT_CACHE_MS = 2_000L

    /**
     * A window-state event from [eventPkg] on a screen that tracks [tracked] (null = nothing yet).
     * [trackedHasWindow] = the tracked app still has an application window on that screen; [eventIsTopAppWindow] = the
     * event's package owns the top application window there (a full activity, not a popup); [taskRoot] = the root package
     * of the screen's top task when known (null = not read); [bridgeAvailable] = root can be asked for it.
     */
    fun front(eventPkg: String, tracked: String?, trackedHasWindow: Boolean, eventIsTopAppWindow: Boolean,
              taskRoot: String?, bridgeAvailable: Boolean): Front = when {
        tracked == null || eventPkg == tracked -> Front.Take(eventPkg)
        taskRoot != null -> Front.Take(taskRoot)
        trackedHasWindow && bridgeAvailable -> Front.Ask
        trackedHasWindow && !eventIsTopAppWindow -> Front.Keep
        else -> Front.Take(eventPkg)
    }

    /**
     * A window went from a screen that tracks [tracked]. [appWindows] = the screen's application windows' packages, top to
     * bottom (Wayfinder and the ignored ones left out); a null = a window that could not be read.
     */
    fun afterRemoval(tracked: String, appWindows: List<String?>, launchers: Set<String>): Reconcile = when {
        tracked in appWindows -> Reconcile.Keep
        appWindows.isEmpty() || appWindows.any { it == null } -> Reconcile.Keep
        appWindows.all { it in launchers } -> Reconcile.Drop
        else -> Reconcile.Take(appWindows.first { it != null && it !in launchers }!!)
    }

    /** The app the quick panel names over a screen: [tracked] if it has a window there, else the first application window
     *  that is not a launcher, else [tracked] (a window that could not be read changes nothing, as in [afterRemoval]). */
    fun panelName(tracked: String?, appWindows: List<String?>, launchers: Set<String>): String? = when {
        tracked != null && tracked in appWindows -> tracked
        appWindows.any { it == null } -> tracked
        else -> appWindows.firstOrNull { it != null && it !in launchers } ?: tracked
    }
}

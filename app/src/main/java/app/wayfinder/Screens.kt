package app.wayfinder

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * 1.5-beta3 (GitHub #153, the single screen experience): ONE answer to "which screens
 * does Wayfinder have now". Three rules caused #153: a TV was "the bottom screen" on a one-panel device ([SecondDisplay]'s
 * old fallback), features took display 0 for the screen the user sees, and the apps on a TV were never counted.
 *
 * - [ScreenLayout.TWO]: the device's own two screens (the Thor undocked, and a Thor docked whose bottom panel stays lit
 *   beside the TV: [DockScreens.TOP], or Turn off both screens with AYN's screens-off option at "0"). Everything reads
 *   exactly what it read before: [ScreenState.second] is the panel. Slice 7d-2: also a one-screen handheld with a small
 *   plugged-in screen as its second one ([ExternalIs], [ScreenState.addOn]: the Retroid Dual Screen add-on).
 * - [ScreenLayout.ONE]: one built-in screen, no TV.
 * - [ScreenLayout.DOCKED]: a TV or monitor, and no lit bottom panel beside it (a one-screen device on a TV, or a Thor whose
 *   dock turned the bottom off: [DockScreens.BOTH], [DockScreens.BOTTOM]). The feature view has no bottom screen then
 *   ([ScreenState.second] null).
 *
 * Read from Android's display facts only (type, flags, the panels' names when the type can't be read), never from a list of
 * devices or apps. [ScreenRules] is pure (ScreenRulesTest); [Screens] reads the [Display]s.
 */
enum class ScreenLayout { TWO, ONE, DOCKED }

/**
 * 1.5-beta3 b3zb (GitHub #153, 2026-11-29: "the user can choose if when docked both screens are off or just the bottom
 * or top"): which of the device's own screens turn off while a TV or monitor is plugged in (Screens › More options › With a
 * TV plugged in, pref `dock_screens`; [Dock] applies it, [ScreenRules.dockOff] and [ScreenRules.dockBottomLit] decide).
 * - [BOTH] (the default): as the Thor does on its own. It follows AYN's screens-off option, as before: on ("1") both turn
 *   off, off ("0") both stay on (decision Q1, kept).
 * - [BOTTOM]: the bottom screen turns off (AYN's cover, else Wayfinder's black one); the top stays on.
 * - [TOP]: the top screen's panel turns off (a mirroring TV still shows it); the bottom stays on beside the TV, as a second
 *   screen (layout TWO). AYN's option is held at "0" for it while docked ([ScreenRules.holdsAyn]), given back at undock.
 * Stored by [key]; a missing or unknown value is [BOTH].
 */
enum class DockScreens(val key: String, val choice: String, val line: String) {
    BOTH("both", "Both screens", "Both screens turn off and you play on the TV, as the Thor does on its own"),
    BOTTOM("bottom", "Bottom screen", "The bottom screen turns off, and the top screen stays on beside the TV"),
    TOP("top", "Top screen", "The top screen turns off, the TV shows it, and the bottom screen stays on beside it");

    companion object {
        fun of(key: String?): DockScreens = values().firstOrNull { it.key == key } ?: BOTH
        /** The card's choices, under "Turn off". */
        val CHOICES: List<String> get() = values().map { it.choice }
    }
}

/**
 * 1.5-beta3 b3zb slice 7d-2 (GitHub #153, 2026-11-29: "Anything we can do to keep it somewhat working on retroid Dual
 * screen handhelds?"): what a plugged-in screen is on a handheld with ONE screen of its own (Screens › More options › With a
 * TV plugged in, pref `external_is`; [ScreenRules.addOn] decides). A device with its own second panel (the Thor) never asks:
 * a plugged-in screen is a TV there, whatever this says.
 * - [AUTO] (the default): a screen that gives its size and is under [ScreenRules.SMALL_SCREEN_INCHES] (the Retroid Dual
 *   Screen add-on is a 5.5 inch panel on DisplayPort over USB-C, an EXTERNAL display to Android) is the second screen; a
 *   bigger one, or one whose size is unknown or made up by Android, is a TV (the safe side, as before this slice).
 * - [TV]: always a TV or monitor (the layout DOCKED of #153).
 * - [SECOND]: always the second screen (the bottom screen of the features, layout TWO), as before #153 dropped the fallback.
 * Stored by [key]; a missing or unknown value is [AUTO].
 */
enum class ExternalIs(val key: String, val choice: String, val line: String) {
    AUTO("auto", "Decided for me", "A small screen, such as a dual screen add-on, is your second screen, and a bigger one is a TV"),
    TV("tv", "A TV or monitor", "A plugged-in screen is a TV or monitor, and Wayfinder uses the screen you see"),
    SECOND("second", "A second screen", "A plugged-in screen is your second screen, for two-screen games");

    companion object {
        fun of(key: String?): ExternalIs = values().firstOrNull { it.key == key } ?: AUTO
        /** The card's choices, under "An external screen is". */
        val CHOICES: List<String> get() = values().map { it.choice }
    }
}

/** What the rules found. [panelBottom]: the device's own second panel, lit or not (the physical view: black covers, the end
 *  of Both screens dark), or the plugged-in screen counted as the second one ([addOn]). [second]: the bottom screen features
 *  use, [panelBottom] when [layout] is TWO, else null. [tvs]: the TVs and monitors (EXTERNAL displays but [addOn]), in
 *  Android's order. [addOn]: slice 7d-2, on a device with one screen of its own, the plugged-in screen that is its second
 *  screen ([ExternalIs], a dual screen add-on); null on every other device (the Thor: always null). */
data class ScreenState(val layout: ScreenLayout, val panelBottom: Int?, val second: Int?, val tvs: List<Int> = emptyList(),
                       val addOn: Int? = null) {
    /** The first TV, if any. */
    val tv: Int? get() = tvs.firstOrNull()
    /** The device has a second panel of its own (the Thor's bottom screen), not a plugged-in one: Dock's With a TV plugged in
     *  choice is about its panels. */
    val ownPanel: Boolean get() = panelBottom != null && addOn == null

    companion object {
        /** Before the service read the screens: no bottom screen, as [ForegroundAppService.bottomDisplayId] was then. */
        val NONE = ScreenState(ScreenLayout.ONE, null, null)
    }
}

object ScreenRules {
    /** What one display is to Wayfinder. */
    enum class Kind { BUILT_IN, EXTERNAL, IGNORED }

    /** android.view.Display's hidden types (TYPE_INTERNAL is [SecondDisplay.TYPE_INTERNAL]). */
    const val TYPE_EXTERNAL = 2
    const val TYPE_WIFI = 3
    const val TYPE_OVERLAY = 4
    const val TYPE_VIRTUAL = 5

    /** 1.5-beta4 (T6): a display's type for the "screens:" log line. */
    fun typeName(type: Int?): String = when (type) {
        null -> "unread"
        SecondDisplay.TYPE_UNKNOWN -> "UNKNOWN"
        SecondDisplay.TYPE_INTERNAL -> "INTERNAL"
        TYPE_EXTERNAL -> "EXTERNAL"
        TYPE_WIFI -> "WIFI"
        TYPE_OVERLAY -> "OVERLAY"
        TYPE_VIRTUAL -> "VIRTUAL"
        else -> type.toString()
    }

    /**
     * [f] as Wayfinder counts it, [top] being the device's main screen (always BUILT_IN).
     * - BUILT_IN: one of the device's own panels ([SecondDisplay.builtIn]). [oneScreenHook] (debug builds only, the test of a
     *   one-screen device on the Thor): every built-in screen but [top] is IGNORED.
     * - EXTERNAL: a TV or monitor, type EXTERNAL or WIFI. Type unreadable: the old name rule ([Dock]'s: neither a panel's
     *   name nor an overlay). Android's simulated display (OVERLAY) only with [fakeDock] (debug builds only).
     * - IGNORED: private (a recording's display), gone, VIRTUAL (a public virtual display, such as scrcpy's, used to count
     *   as docked: a change, #153 notes R10), any other type.
     */
    fun classify(f: SecondDisplay.Facts, fakeDock: Boolean, oneScreenHook: Boolean, top: Int): Kind {
        if (!f.valid || f.private) return Kind.IGNORED
        if (f.id == top) return Kind.BUILT_IN
        if (SecondDisplay.builtIn(f)) return if (oneScreenHook) Kind.IGNORED else Kind.BUILT_IN
        val overlay = f.name.contains("Overlay", true)
        return when (f.type) {
            TYPE_EXTERNAL, TYPE_WIFI -> Kind.EXTERNAL
            TYPE_OVERLAY -> if (fakeDock) Kind.EXTERNAL else Kind.IGNORED
            null, SecondDisplay.TYPE_UNKNOWN -> if (!overlay || fakeDock) Kind.EXTERNAL else Kind.IGNORED
            else -> Kind.IGNORED
        }
    }

    /**
     * The screens now. [dockLeftLit]: docked, the dock left the bottom panel lit ([dockBottomLit], worked out by [Dock] from
     * the user's [DockScreens] and AYN's option), so the device keeps its two screens beside the TV. Until it is known it is
     * false: the safe side, nothing goes to a screen nobody sees.
     *
     * Slice 7d-2 ([external], the user's [ExternalIs]): on a device with no second panel of its own, a plugged-in screen may
     * be its second screen ([addOn]): then it is [ScreenState.panelBottom] and [ScreenState.second] (layout TWO), never a TV,
     * and always lit (Dock never turns a plugged-in screen off, so [dockLeftLit] doesn't apply to it). A device with its own
     * second panel reads exactly what it read before (ScreenRulesTest: the same state for every [ExternalIs]).
     */
    fun of(facts: List<SecondDisplay.Facts>, top: Int, fakeDock: Boolean, oneScreenHook: Boolean, dockLeftLit: Boolean,
           external: ExternalIs = ExternalIs.AUTO): ScreenState {
        val kinds = facts.map { it to classify(it, fakeDock, oneScreenHook, top) }
        val ownPanel = SecondDisplay.pick(kinds.filter { it.second == Kind.BUILT_IN }.map { it.first }, top)
        val externals = kinds.filter { it.second == Kind.EXTERNAL }.map { it.first }
        val plugged = if (ownPanel != null) null else addOn(externals, external)
        val tvs = externals.map { it.id }.filter { it != plugged }
        val panelBottom = ownPanel ?: plugged
        val layout = when {
            tvs.isNotEmpty() && (panelBottom == null || (plugged == null && !dockLeftLit)) -> ScreenLayout.DOCKED
            panelBottom != null -> ScreenLayout.TWO
            else -> ScreenLayout.ONE
        }
        return ScreenState(layout, panelBottom, if (layout == ScreenLayout.TWO) panelBottom else null, tvs, plugged)
    }

    /** The TVs and monitors among [facts] ([of]'s [ScreenState.tvs]: a plugged-in screen that is the second screen is not one).
     *  [Dock] docks on these, [Sleep] watches these. */
    fun tvs(facts: List<SecondDisplay.Facts>, top: Int, fakeDock: Boolean, oneScreenHook: Boolean, external: ExternalIs): List<Int> =
        of(facts, top, fakeDock, oneScreenHook, dockLeftLit = false, external = external).tvs

    /**
     * Slice 7d-2: a plugged-in screen under this many inches that gives its size counts as the second screen on a one-screen
     * handheld ([ExternalIs.AUTO]). The Retroid Dual Screen add-on is 5.5 inches; portable monitors are 10 inches and up. Not
     * 8: a TV whose EDID gives its shape (16 by 9) in place of its size in centimetres reads as 7.2 inches.
     */
    const val SMALL_SCREEN_INCHES = 7.0

    /** The dpi Android makes up for a screen that gives no size, never a size: AOSP's DisplayMode.Builder.getDefaultDensity
     *  (320 for 1080 pixels or more, else 213, the XHIGH and TV densities, Android 13 to 16) and the default density, 160. */
    val MADE_UP_DPI = listOf(160f, 213f, 320f)

    /**
     * A screen's diagonal in inches from its pixels and dpi (Display.getRealMetrics: widthPixels, heightPixels, xdpi, ydpi),
     * or null when the dpi isn't believable: not a number or outside 50 to 1000, one Android made up ([MADE_UP_DPI]), or x and
     * y more than 15 % apart (a screen's pixels are square; a wrong size often isn't). Pure.
     */
    fun inches(widthPx: Int, heightPx: Int, xdpi: Float, ydpi: Float): Double? {
        if (widthPx <= 0 || heightPx <= 0) return null
        if (!(xdpi in 50f..1000f) || !(ydpi in 50f..1000f)) return null
        if (MADE_UP_DPI.any { kotlin.math.abs(xdpi - it) < 0.5f || kotlin.math.abs(ydpi - it) < 0.5f }) return null
        if (maxOf(xdpi, ydpi) / minOf(xdpi, ydpi) > 1.15f) return null
        return kotlin.math.hypot(widthPx / xdpi.toDouble(), heightPx / ydpi.toDouble())
    }

    /** A screen of [inches] (null: unknown) counts as small: under [SMALL_SCREEN_INCHES]. */
    fun small(inches: Double?): Boolean = inches != null && inches < SMALL_SCREEN_INCHES

    /**
     * Slice 7d-2: which of [externals] (EXTERNAL displays, Android's order) is a one-screen device's second screen, by the user's
     * [external]: [ExternalIs.TV] none; [ExternalIs.SECOND] the first; [ExternalIs.AUTO] the first [small] one. A cast screen
     * (WIFI) never is: it is a TV, with no panel and no touch beside the handheld. Called only without a second panel of its own.
     */
    fun addOn(externals: List<SecondDisplay.Facts>, external: ExternalIs): Int? {
        val wired = externals.filter { it.type != TYPE_WIFI }
        return when (external) {
            ExternalIs.TV -> null
            ExternalIs.SECOND -> wired.firstOrNull()?.id
            ExternalIs.AUTO -> wired.firstOrNull { small(it.inches) }?.id
        }
    }

    /**
     * Docked, the bottom panel stays lit beside the TV (layout TWO with a TV), one place for it (it replaces Q1's "0" rule,
     * which lives on as [DockScreens.BOTH]'s). [opt]: AYN's `close_screen_when_output_video` as read (null: unread);
     * [covered]: AYN's black cover is still on the bottom panel (read only for [DockScreens.TOP]; null: the window list
     * couldn't be read). Null: can't tell, the screens keep what was known (an option the system service didn't answer for
     * a moment never takes two screens away). [DockScreens.TOP] with the option or the cover unread (no system service): not
     * known, so never lit on a guess (review of 7d: AYN's cover may be up on the bottom screen, unseen).
     */
    fun dockBottomLit(choice: DockScreens, opt: String?, covered: Boolean?): Boolean? = when (choice) {
        DockScreens.BOTH -> opt?.trim()?.let { it == "0" }
        DockScreens.BOTTOM -> false
        DockScreens.TOP -> if (opt == null || covered == null) null else !covered
    }

    /** What [Dock] turns off while docked: [top] the top panel's power, [bottom] the bottom panel (Wayfinder's black cover where
     *  AYN left it bare). */
    data class DockOff(val top: Boolean, val bottom: Boolean)

    /** [choice]'s [DockOff] with AYN's option [opt] as read. [DockScreens.BOTH] follows the option: "1" both ([dockPowersOff]),
     *  "0" neither; unread, missing ("null") or another value: null, the screens are left as they are (read again later).
     *  [DockScreens.TOP] unread: null too (the system service it needs didn't answer: nothing is held, lifted or powered off
     *  on a guess, and a top panel already off stays off until the next read). */
    fun dockOff(choice: DockScreens, opt: String?): DockOff? = when (choice) {
        DockScreens.BOTH -> if (dockPowersOff(opt)) DockOff(top = true, bottom = true)
            else if (opt?.trim() == "0") DockOff(top = false, bottom = false) else null
        DockScreens.BOTTOM -> DockOff(top = false, bottom = true)
        DockScreens.TOP -> if (opt == null) null else DockOff(top = true, bottom = false)
    }

    /** [Dock] holds AYN's screens-off option at "0" while docked with [choice]: only for [DockScreens.TOP] (AYN covers the
     *  bottom screen the user keeps lit) and only when it reads exactly "1" (the only value AYN covers with; it is "1" that is
     *  given back, at undock or when the choice changes). */
    fun holdsAyn(choice: DockScreens, opt: String?): Boolean = keepsAynOff(choice) && dockPowersOff(opt)
    /** [choice] keeps AYN's screens-off option off while docked; any other choice gives AYN's own value back. */
    fun keepsAynOff(choice: DockScreens): Boolean = choice == DockScreens.TOP

    /** b3zc (calls 2): [Dock] lifts AYN's cover off the bottom screen ([covered]) for [DockScreens.TOP] only at the
     *  first check of a dock or of a new choice ([firstCheck]): later, a cover there is the user's own (AYN's screen off). */
    fun liftsCover(choice: DockScreens, covered: Boolean, firstCheck: Boolean): Boolean = choice == DockScreens.TOP && covered && firstCheck
    /** b3zc (review): the check that uses the dock's one lift ([take]: takes it, true when it was still due) — [DockScreens.TOP]
     *  only, and only a check that read the window list ([winsRead]): one whose `dumpsys window windows` failed can't see the
     *  cover, so it leaves the lift to the next check (it used the lift up, and the bottom stayed covered for the whole dock). */
    fun takesLift(choice: DockScreens, winsRead: Boolean, take: () -> Boolean): Boolean = choice == DockScreens.TOP && winsRead && take()

    /** b3zc (calls 3): how long after the TV went AYN's own "1" is given back, so AYN no longer counts the TV then. */
    const val GIVE_BACK_MS = 1_000L
    /** When AYN's "1" goes back (uptime ms): [GIVE_BACK_MS] after the TV went ([undockedAt]), never before [now]. */
    fun giveBackAt(undockedAt: Long, now: Long): Long = maxOf(now, undockedAt + GIVE_BACK_MS)

    /** The displays AYN covered with its black window ("primaryScreenTopLayout"), from `dumpsys window windows` ([dump]): the
     *  window's line, then its display id on one of the next three lines. */
    fun aynCovered(dump: String): Set<Int> {
        val covered = HashSet<Int>()
        val lines = dump.lines()
        for ((i, l) in lines.withIndex()) {
            if (!l.contains("Window{") || !l.contains("primaryScreenTopLayout")) continue
            lines.drop(i + 1).take(3).firstNotNullOfOrNull { Regex("mDisplayId=(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                ?.let { covered.add(it) }
        }
        return covered
    }

    /** [Dock] turns a panel off (the top's power, the bottom's blank) with Turn off both screens only when AYN's option reads
     *  exactly "1": its screens-off is on and AYN left that panel bare. Unread (no system service), missing ("null") or any
     *  other value: left as it is. */
    fun dockPowersOff(opt: String?): Boolean = opt?.trim() == "1"

    /** Wayfinder's black cover ([DisplayBlanker]) never goes on a TV or monitor: it would black out the TV. */
    fun mayBlank(k: Kind): Boolean = k != Kind.EXTERNAL
    /** Slice 7d-2: [mayBlank], but a plugged-in screen that is the second screen ([ScreenState.addOn]) is the bottom screen:
     *  Bottom screen off and Both screens dark may cover it, as they cover the Thor's. */
    fun mayBlank(k: Kind, id: Int, s: ScreenState): Boolean = mayBlank(k) || id == s.addOn

    /**
     * Where the user looks ([ForegroundAppService.mainScreen]), worked out at the moment of use, never stored. DOCKED: the TV
     * that shows its own content ([appOn]: an app's window is there; Wayfinder's overlays are not apps), the controller's
     * [ctl] first ([PanelRules.tv], as the quick panel places itself); none: [top], the screen a mirroring TV shows.
     * Otherwise [top].
     */
    fun mainScreen(s: ScreenState, ctl: Int, top: Int, appOn: (Int) -> Boolean): Int =
        if (s.layout != ScreenLayout.DOCKED) top else PanelRules.tv(ctl, s.tvs.filter(appOn)) ?: top

    /** The screens whose apps count (per-game performance, fan, refresh rate, Do not disturb, the homes, the game list): the
     *  [top], the bottom screen ([ScreenState.second]) and [main] (the [mainScreen]) when it is a TV. TWO: [top] and the bottom, as before. */
    fun appScreens(s: ScreenState, top: Int, main: Int): List<Int> = listOfNotNull(top, s.second, main.takeIf { it != top }).distinct()

    /** The last two-screen layout ([Layouts.recordLast], put back at boot) is written only with two screens: docked or with
     *  one screen it would save (top, nothing) over the Thor's own layout. */
    fun recordsLast(layout: ScreenLayout): Boolean = layout == ScreenLayout.TWO
}

/**
 * 1.5.1 (GitHub #162): where the Thor's own controller goes when a TV or glasses dock it (DockFocusTest). Docked, both
 * built-in screens go dark (AYN's cover on the bottom, Wayfinder's power-off of the top), yet nothing moved the controller:
 * its keys stayed on the screen it was on (the bottom, or display 0 behind AYN's top lock while the TV shows its own
 * content), unseen, until a tap on a woken screen moved the focus. Pure: display facts and the lock only, no app lists.
 */
internal object DockFocusRules {
    enum class Act { NONE, APPLY_LOCK, MOVE_TO_MAIN }

    /** The layout went from [old] to [new]. Into DOCKED: the lock again ([lockHolds]: its target docked is the main screen,
     *  [ForegroundAppService.lockTarget]; it writes off Wayfinder's own top lock on a TV with its own content), else the
     *  controller to the main screen. Out of DOCKED: the user's lock again (its target is theirs again), else nothing. */
    fun onLayout(old: ScreenLayout, new: ScreenLayout, lockHolds: Boolean): Act = when {
        old == new -> Act.NONE
        new == ScreenLayout.DOCKED -> if (lockHolds) Act.APPLY_LOCK else Act.MOVE_TO_MAIN
        old == ScreenLayout.DOCKED -> if (lockHolds) Act.APPLY_LOCK else Act.NONE
        else -> Act.NONE
    }

    /** One more look this long after a dock: after Dock's first check (4 s), which turns the panels off, and once the TV's
     *  own content had time to come up. */
    const val FOLLOW_UP_MS = 5_000L

    /** At that look, still docked: done again when the real focus [real] (null: unread) isn't on the [main] screen, or when
     *  AYN's top lock ([aynTopOn]) still pins the keys to [top] while the main screen is a TV ([lockHolds]: the lock may
     *  write it off; the Thor's own setting is kept by [applyFocusLock]'s rule as before). */
    fun followUp(real: Int?, main: Int, aynTopOn: Boolean, lockHolds: Boolean, top: Int): Boolean =
        (real != null && real != main) || (lockHolds && aynTopOn && main != top)

    /** 1.5.1 (final review): the layout the last Wayfinder process saw, kept in a file across its restarts: "<boot count>
     *  <layout>". A new process's screens start unread (ONE), so every restart while docked (AYN's memory killer, again and
     *  again) looked like a dock and took the controller off a game on the lit top screen, to the TV. */
    fun seenLine(boot: Int, layout: ScreenLayout): String = "$boot ${layout.name}"

    /** The layout [text] names if it was written in this very boot ([boot], Android's boot count; < 0 = unknown), else null:
     *  unread, another boot, or garbled. Null = no previous layout known: the first read compares with ONE, as before (a
     *  start while docked is a dock). */
    fun lastSeen(text: String?, boot: Int): ScreenLayout? {
        if (boot < 0) return null
        val p = text?.trim()?.split(' ') ?: return null
        if (p.size != 2 || p[0].toIntOrNull() != boot) return null
        return ScreenLayout.values().firstOrNull { it.name == p[1] }
    }
}

/** [ScreenRules] on the device's [Display]s. Any thread. */
object Screens {
    /** The screens among [displays] (DisplayManager.getDisplays()). */
    fun of(displays: Array<Display>, top: Int = Display.DEFAULT_DISPLAY): ScreenState =
        ofFacts(displays.map { SecondDisplay.facts(it) }, top)

    /** The screens among displays already read ([SecondDisplay.facts]). */
    fun ofFacts(facts: List<SecondDisplay.Facts>, top: Int): ScreenState =
        ScreenRules.of(facts, top, Dock.fakeDock(), oneScreenHook(), Dock.leftLit, AppSettings.externalIs)

    /** Slice 7d-2: the TVs and monitors among [displays] ([ScreenRules.tvs], the user's [ExternalIs]): what [Dock] docks on and
     *  [Sleep] watches, never a plugged-in screen that is the second screen. [fakeDock]: [Sleep] leaves the simulated one out. */
    fun tvs(displays: Array<Display>, fakeDock: Boolean = Dock.fakeDock(), top: Int = Display.DEFAULT_DISPLAY): List<Int> =
        ScreenRules.tvs(displays.map { SecondDisplay.facts(it) }, top, fakeDock, oneScreenHook(), AppSettings.externalIs)

    /** For a page: the service's Compose copy ([ForegroundAppService.screensForUi]: read in a composable, the page is drawn
     *  again when a TV comes or goes), else [now]. */
    fun forUi(ctx: Context): ScreenState = ForegroundAppService.screensForUi ?: now(ctx)

    /** The service's state while it runs, else read on the spot (the Hub, the Levels card, the keyboard without the service). */
    fun now(ctx: Context): ScreenState =
        if (ForegroundAppService.isRunning) ForegroundAppService.screens
        else of(ctx.getSystemService(DisplayManager::class.java).displays)

    /**
     * The one-screen test hook (#153 Q5): a debug build on the Thor acts as a one-screen device (its bottom panel left out).
     * Debug builds only: the property is read by DebugHooks, which exists only in app/src/debug, so a release build has
     * neither the class nor the property's name (the release dex has no "onescreen" string), and BuildConfig.DEBUG
     * keeps the look-up out of release too. The screens are read again at the next display change.
     */
    fun oneScreenHook(): Boolean = BuildConfig.DEBUG && runCatching {
        Class.forName("app.wayfinder.DebugHooks").getMethod("oneScreen").invoke(null) == true
    }.getOrDefault(false)
}

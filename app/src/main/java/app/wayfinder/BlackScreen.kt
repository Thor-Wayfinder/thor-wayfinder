package app.wayfinder

/**
 * 1.5-beta3 (Reddit "Wayfinder may make the bottom screen black and unresponsive"; the owner:
 * "there should be always a way for the user to turn it back on like double tapping it"): the pure rules behind the black
 * screen's ways back (BottomBlackTest). A double tap on a black bottom screen turns it back on, whatever made it black:
 * - Wayfinder's own black cover ([DisplayBlanker]: the idle timer, an app's "Bottom screen: Off", Top screen only, Both screens
 *   dark, the AYN hold, Dock's blank) wakes on it in every mode ([WakeTaps]); "Wake with a double tap" off, one touch still does.
 * - Dark for another reason (AYN's own bottom-off, the panel's power cut, a brightness near 0): the root helper's raw touches
 *   (read only, they never take a touch from an app) see the double tap ([RawTaps]); one root read then tells whether the
 *   screen is dark ([DarkFacts]) and, if so, the repair runs ([BottomRepair]).
 */

/** A touch on Wayfinder's black cover: what it does. One per cover, on the cover's own thread. */
class WakeTaps {
    enum class Act { NONE, WAKE, HINT }
    private var lastDown = -1L
    private var lastUp = -1L

    /** A first finger lands at [t] (the touch's own time). [doubleOnly]: "Wake with a double tap" on. Off: it wakes at once (and
     *  a double tap's second tap goes to the see-through catcher, [WakeCatch], never to the app). On: a second tap within
     *  [DisplayBlanker.SECOND_TAP_MS] of the first one's lift (or its landing, a quick one), anywhere on the screen: the 60 dp
     *  "same spot" rule is gone (a double tap on a black screen can't aim). A single touch shows the hint. */
    fun down(t: Long, doubleOnly: Boolean): Act {
        if (!doubleOnly) return Act.WAKE
        val since = maxOf(lastDown, lastUp)
        if (lastDown >= 0 && t - since in 0..DisplayBlanker.SECOND_TAP_MS) { lastDown = -1; lastUp = -1; return Act.WAKE }
        lastDown = t; lastUp = -1
        return Act.HINT
    }

    /** The finger lifts at [t]. */
    fun up(t: Long) { if (lastDown >= 0) lastUp = t }
}

/** "Wake with a double tap" off: the first touch wakes the screen, and the cover stays a moment as a see-through layer that
 *  takes the double tap's second tap (it would land on the app under it, a stray press). */
object WakeCatch {
    /** The layer never stays longer than this from the wake. */
    const val MAX_MS = 1500L
    /** After a lift: how long the layer waits for another landing. [downs]: fingers landed on it so far, the waking one
     *  counted: a second one lifted, the double tap is done. */
    fun afterLift(downs: Int): Long = if (downs >= 2) 0L else DisplayBlanker.SECOND_TAP_MS
}

/** The root helper's raw bottom-panel touches (read only): two quick one-finger taps in a row. One per service. */
class RawTaps {
    private var lastEnd = -1L

    /** A touch session on the bottom panel ended: first finger down at [start], last up at [end] (uptime), [fingers] at most,
     *  [moved] raw px on average. True at the second of two taps, the second landing within [DisplayBlanker.SECOND_TAP_MS]
     *  of the first one's lift. Anything else (a drag, a hold, two fingers) starts over. */
    fun session(start: Long, end: Long, fingers: Int, moved: Float): Boolean {
        val tap = fingers == 1 && end - start in 0..TAP_MAX_MS && moved <= SLOP_PX
        if (!tap) { lastEnd = -1; return false }
        if (lastEnd >= 0 && start - lastEnd in 0..DisplayBlanker.SECOND_TAP_MS) { lastEnd = -1; return true }
        lastEnd = end
        return false
    }

    companion object {
        /** A tap is shorter than this. */
        const val TAP_MAX_MS = 500L
        /** And moves less (raw panel px: 1080 × 1240). */
        const val SLOP_PX = 120f
        /** One root read for a raw double tap at most this often (a game tapped twice in a row costs nothing more). */
        const val CHECK_EVERY_MS = 3000L
        /** The cover woke this recently: the double tap was its own (it woke on it), no root read. */
        const val COVER_ANSWERED_MS = 1500L
        /** The cover still up this long after a raw double tap: it never got the touches (a window above it, its thread
         *  stuck): woken from here. */
        const val COVER_BACKSTOP_MS = 250L

        /** What a raw double tap does. [coverUp]: Wayfinder's cover is on the bottom now; [coverWokeMsAgo]: since its last wake
         *  (null: never); [sinceCheck]: since the last root read for one; [root]: the Thor's system service answers. */
        fun onDouble(coverUp: Boolean, coverWokeMsAgo: Long?, sinceCheck: Long, root: Boolean): OnDouble = when {
            coverUp -> OnDouble.BACKSTOP
            coverWokeMsAgo != null && coverWokeMsAgo < COVER_ANSWERED_MS -> OnDouble.NOTHING
            !root || sinceCheck < CHECK_EVERY_MS -> OnDouble.NOTHING
            else -> OnDouble.CHECK
        }
    }

    enum class OnDouble { NOTHING, BACKSTOP, CHECK }
}

/** What can keep the bottom screen dark besides Wayfinder's cover, in ONE root read (pservice returns the first line only). */
object DarkFacts {
    /** The bottom panel's power ("On" / "Off") and AYN's dual_screen_display_mode (0 both on, 1 bottom off, 2 top off). */
    const val CMD = "echo \"\$(cat /sys/class/drm/card0-DSI-2/dpms) \$(settings get system dual_screen_display_mode)\""

    data class Facts(val panelOff: Boolean, val aynBottomOff: Boolean)

    /** The read's line; null: nothing readable in it. */
    fun parse(line: String?): Facts? {
        val w = line?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() } ?: return null
        if (w.isEmpty()) return null
        val panel = w.firstOrNull { it.equals("On", true) || it.equals("Off", true) }
        val mode = w.lastOrNull()?.toIntOrNull()
        if (panel == null && mode == null) return null
        return Facts(panelOff = panel.equals("Off", true), aynBottomOff = mode == 1)
    }

    /** Dark: the panel off, AYN's bottom-off, or a level Wayfinder knows below [ScreenLevels.DARK_BELOW]. Null: can't tell. */
    fun dark(f: Facts?, level: Float?): Boolean? {
        val dim = level != null && level < ScreenLevels.DARK_BELOW
        if (f == null) return if (dim) true else null
        return f.panelOff || f.aynBottomOff || dim
    }
}

/** "Turn it back on" ([ForegroundAppService.repairBottom]): what it does after the usual steps, and what it says. */
object BottomRepair {
    enum class Said { BACK_ON, STILL_DARK, NO_ROOT, HOME_SAID }

    /** No app window at all on the bottom screen (Android left none resumed there, ES-DE Companion #57): its home is opened.
     *  [appWindow]: any app's window is listed there (null: unreadable, nothing done). */
    fun wantsHome(appWindow: Boolean?, homeKnown: Boolean = false, sheetOver: Boolean = false): Boolean =
        appWindow == false && !homeKnown && !sheetOver
    // b3y (T45, O-R3-2): [homeKnown]: a home is known in front there (its own window event); [sheetOver]: Wayfinder's "Your
    // combos" Presentation is up there, and it hides the home's window from the list. Either way the home is there: opening
    // it again moved Android's focus to the bottom while AYN's lock stayed on the top

    /** What the pill says, honestly. [root]: the system service answered; [coverWasUp]: Wayfinder's cover was on;
     *  [stillDark]: the read after the repair ([DarkFacts.dark]); [homeTried] / [homeOk]: the home was opened, and worked
     *  (it says its own failure). */
    fun said(root: Boolean, coverWasUp: Boolean, stillDark: Boolean?, homeTried: Boolean, homeOk: Boolean): Said = when {
        !root -> if (coverWasUp) Said.BACK_ON else Said.NO_ROOT
        stillDark == true -> Said.STILL_DARK
        homeTried && !homeOk -> Said.HOME_SAID
        else -> Said.BACK_ON
    }

    /** The read after the repair waits this long (AYN's mode and the panel take a moment). */
    const val RECHECK_MS = 700L
    const val STILL_DARK = "The bottom screen still reads dark: lock the Thor, wait a few seconds and wake it. If it stays dark, let it cool, then restart it"
    /** M5 (REPORT): without the service AYN's own bottom-off can't be read, so this pill (only after "Turn it back on") names its way back. */
    const val NO_ROOT = "Without the Thor's system service only Wayfinder's black screen can be checked, and it wasn't on: lock the Thor and wake it, or give the AYN button back to AYN and hold it"
    /** AYN's own bottom-off found on while Wayfinder has the AYN button (its long press, AYN's way back, is Wayfinder's). */
    const val AYN_OFF = "AYN's own bottom screen off was on: the bottom screen is back on"
}

/**
 * 1.5 (GitHub #159): AYN's own bottom screen off (`dual_screen_display_mode` 1) while Wayfinder has the AYN button: AYN's way
 * back, its long press, is Wayfinder's then, so the bottom screen would stay off. [AynModeWatch] sees the mode change and
 * asks [decide]; the AYN press, Wayfinder's start and a late AYN press ask too. Pure (AynOffRulesTest).
 */
internal object AynOffRules {
    enum class Verdict { UNDO, NOT_OFF, UNKNOWN, AYN_BUTTON_AYNS, NO_ROOT, DOCKED, JUST_UNDOCKED, DRAWER, TOO_MANY }
    /** After a change: read again this much later, then decide (a storm of changes costs one read; a TV plugged in is seen). */
    const val SETTLE_MS = 1_000L
    /** Wayfinder's "AYN's drawer" action this recently: the user may be choosing AYN's bottom screen off in it. */
    const val DRAWER_GRACE_MS = 60_000L
    /** Dock gives AYN's screens-off option back about 1 s after the TV goes ([ScreenRules.GIVE_BACK_MS]). */
    const val UNDOCK_GRACE_MS = 5_000L
    /** At most this many undos in [UNDO_WINDOW_MS]: AYN putting it back each time is left alone for the rest of the window. */
    const val UNDO_MAX = 3
    const val UNDO_WINDOW_MS = 60_000L
    /** A change to 0 this soon after Wayfinder wrote 0 is Wayfinder's own (the log says so). */
    const val OWN_WRITE_MS = 3_000L

    /** [mode]: read after the settle (null: unread). [sinceDrawerMs] / [sinceUndockMs] / [sinceLateMs]: null = never.
     *  [undos]: this window's. [press]: the user's own AYN press asks (fix 2026-12-06a): as in beta3 it undoes it whatever the
     *  drawer's grace and the loop guard say (R3, F1); the dock still wins. A late AYN press [LATE_DRAWER_MS] before: the
     *  drawer that press's hold opened doesn't hide the leak it caused (F2). */
    fun decide(mode: Int?, aynOurs: Boolean, root: Boolean, docked: Boolean, sinceDrawerMs: Long?, sinceUndockMs: Long?,
               undos: Int, press: Boolean = false, sinceLateMs: Long? = null): Verdict = when {
        mode == null -> Verdict.UNKNOWN
        mode != 1 -> Verdict.NOT_OFF
        !aynOurs -> Verdict.AYN_BUTTON_AYNS          // AYN's own long press is the way back: nothing to undo
        docked -> Verdict.DOCKED                     // AYN's dock cover may use the same mode: left to AYN and Dock
        sinceUndockMs != null && sinceUndockMs in 0 until UNDOCK_GRACE_MS -> Verdict.JUST_UNDOCKED
        !press && sinceDrawerMs != null && sinceDrawerMs in 0 until DRAWER_GRACE_MS &&
            !(sinceLateMs != null && sinceLateMs in 0 until LATE_DRAWER_MS) -> Verdict.DRAWER
        !root -> Verdict.NO_ROOT
        !press && undos >= UNDO_MAX -> Verdict.TOO_MANY
        else -> Verdict.UNDO
    }

    /** Fix 2026-12-06a (F1): a verdict that only holds a while is looked at again when it ends (the mode may not change
     *  again, so no observer call would come): the undock's grace, the loop guard's minute, a system service not up yet
     *  (a failed probe is tried again after 10 s: [PServiceBridge.isAvailable]; at most [NO_ROOT_TRIES] times). Null: no
     *  second look (the next change or AYN press decides). [sinceOldestUndoMs]: the oldest undo still in the window. */
    fun recheckIn(v: Verdict, sinceUndockMs: Long?, sinceOldestUndoMs: Long?, noRootTries: Int): Long? = when (v) {
        Verdict.JUST_UNDOCKED -> (UNDOCK_GRACE_MS - (sinceUndockMs ?: 0L)).coerceAtLeast(0L) + RECHECK_PAD_MS
        Verdict.TOO_MANY -> (UNDO_WINDOW_MS - (sinceOldestUndoMs ?: 0L)).coerceAtLeast(0L) + RECHECK_PAD_MS
        Verdict.NO_ROOT -> if (noRootTries < NO_ROOT_TRIES) NO_ROOT_RECHECK_MS else null
        else -> null
    }
    /** The loop guard's second look ([recheckIn] for [Verdict.TOO_MANY]): one per episode. [used]: second looks taken in
     *  this episode. [oldestUndoAt]: the oldest undo still in the window (uptime ms). [lookUndoAt]: the time of the last
     *  second look's own undo, as it went into the window (0: never; reset at an AYN press and at the start). Fix
     *  2026-12-06b (CHECK nit 6): an episode ends when its second look undoes it or finds it off no more ([lookUsed]), so
     *  a later episode gets its own look. AYN putting it back after that undo is still the same episode for as long as
     *  the look's undo is in the window (review 1: stamped at the undo itself, not before it, else the episode's older
     *  undos leave the window first and AYN gets a new look every minute), so the second looks can't make a loop. */
    fun guardLook(used: Int, oldestUndoAt: Long?, lookUndoAt: Long): Boolean =
        used < 1 && (lookUndoAt <= 0L || oldestUndoAt == null || oldestUndoAt > lookUndoAt)

    /** This check is the loop guard's second look and undoes it: its undo's time becomes [guardLook]'s stamp. [used]: as
     *  before [lookUsed] resets it. */
    fun stampsLook(recheck: Boolean, v: Verdict, used: Int): Boolean = recheck && v == Verdict.UNDO && used > 0

    /** The second looks used after a check: back to 0 when a second look ([recheck]) ends in [Verdict.UNDO] or
     *  [Verdict.NOT_OFF] (fix 2026-12-06b); an AYN press resets it too (in [AynModeWatch]). */
    fun lookUsed(used: Int, recheck: Boolean, v: Verdict): Int =
        if (recheck && (v == Verdict.UNDO || v == Verdict.NOT_OFF)) 0 else used
    const val RECHECK_PAD_MS = 100L
    const val NO_ROOT_RECHECK_MS = 11_000L
    const val NO_ROOT_TRIES = 3
    /** Docked or not, the check when the TV goes: right after the undock's grace (a mode the dock left on doesn't change). */
    const val AFTER_UNDOCK_MS = UNDOCK_GRACE_MS + RECHECK_PAD_MS

    /** The undo times still inside the window at [now] (older ones dropped, in place). */
    fun inWindow(times: ArrayDeque<Long>, now: Long): Int {
        while (times.isNotEmpty() && now - times.first() >= UNDO_WINDOW_MS) times.removeFirst()
        return times.size
    }

    /** The checks after a late AYN press: AYN counts its ~2 s hold from when the press reached it (up to 500 ms after it
     *  happened), and the release can come right after the press. */
    val LATE_RECHECK_MS = longArrayOf(3_000L, 6_000L)
    /** After a late AYN press, this long the drawer's grace doesn't count: up to its last check and the settle after it. */
    const val LATE_DRAWER_MS = 6_000L + SETTLE_MS + 1_000L

    /** How late an AYN press reached Wayfinder ([ChordRules.HANDED_ON_MS] or more), or null: on time, or no key time. */
    fun late(now: Long, eventTime: Long): Long? = (now - eventTime).takeIf { eventTime > 0 && it >= ChordRules.HANDED_ON_MS }
}

/** 1.5 (GitHub #159): the main thread busy, as a Screen log line: a ping that ran [STALL_LINE_MS] or more late (a lower
 *  bound: the ping goes every [MainStall.PING_MS]), at most one line per [WINDOW_MS], the next one counting the rest. */
internal class StallLines {
    private var lineAt: Long? = null
    private var more = 0

    /** A ping [late] ms late at [now] (uptime): the line's count of the ones not logged since, or null (no line). [startedAt]
     *  (uptime; 0: unknown): the service's start. For [QUIET_AFTER_START_MS] after it no line, and none counted: Wayfinder's
     *  own cold start (a Thor still booting) is not a stall worth a line (rc3 device nit: "busy for 944 ms" after a boot). */
    fun line(late: Long, now: Long, startedAt: Long = 0L): Int? {
        if (late < STALL_LINE_MS) return null
        if (startedAt > 0 && now - startedAt < QUIET_AFTER_START_MS) return null
        val at = lineAt
        if (at != null && now - at < WINDOW_MS) { more++; return null }
        lineAt = now
        return more.also { more = 0 }
    }

    companion object {
        const val STALL_LINE_MS = 500L
        const val WINDOW_MS = 30_000L
        const val QUIET_AFTER_START_MS = 10_000L
    }
}

/** The screens' covers when something around them changes. */
object BlackCoverRules {
    /** The screens woke ([android.content.Intent.ACTION_SCREEN_ON]): over the lock screen ([locked]) a cover hid it (GitHub
     *  #73: "it came back at the lock screen"), so every cover goes but Dock's ([dockHolds]: docked, the user's own choice). Not
     *  locked: the covers stay over the apps they were on (a double tap still wakes them). */
    fun atScreenOn(locked: Boolean, blanked: Collection<Int>, dockHolds: (Int) -> Boolean): List<Int> =
        if (!locked) emptyList() else blanked.filterNot(dockHolds).sorted()

    /** The screens changed: the covers on screens that are gone are forgotten ([gone]); the old bottom screen's, when another
     *  screen is the bottom one now, is lifted ([lift]: "Turn it back on" and the double tap reach the bottom screen only). */
    data class Change(val gone: List<Int>, val lift: List<Int>)

    fun atScreensChange(oldBottom: Int?, newBottom: Int?, live: Collection<Int>, blanked: Collection<Int>, top: Int,
                        dockHolds: (Int) -> Boolean): Change {
        val gone = blanked.filter { it !in live }.sorted()
        val lift = if (oldBottom != null && oldBottom != newBottom && oldBottom != top && oldBottom in live &&
            oldBottom in blanked && !dockHolds(oldBottom)) listOf(oldBottom) else emptyList()
        return Change(gone, lift)
    }
}

/** M2 (REPORT): the main thread late. The black cover no longer waits on it ([DisplayBlanker]'s own thread); the rest of
 *  Wayfinder does, so a stall is logged with where the main thread is ([MainWatch]). */
object MainStall {
    /** A ping posted at [postedAt], last run at [ranAt], now [now]: how late it is, or null (not late, or it ran). */
    fun late(postedAt: Long, ranAt: Long, now: Long): Long? =
        if (postedAt > 0 && ranAt < postedAt && now - postedAt >= LATE_MS) now - postedAt else null
    const val LATE_MS = 2000L
    const val PING_MS = 1000L
}

/** The main thread's heartbeat: a ping every [MainStall.PING_MS] while the screens are on; one log with its stack per stall.
 *  One per process, idle (waiting, no wake-ups) while [active] is false. Logs only: it never acts. */
object MainWatch {
    private const val TAG = "ThorStall"
    private val lock = Object()
    @Volatile private var active = false
    @Volatile private var postedAt = 0L
    @Volatile private var ranAt = 0L
    private var thread: Thread? = null
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val pong = Runnable { ranAt = android.os.SystemClock.uptimeMillis() }
    /** The service's start (uptime ms; 0: not yet): no stall line just after it ([StallLines.QUIET_AFTER_START_MS]). */
    @Volatile private var startedAt = 0L

    /** The service started (or connected again). Any thread. */
    fun started() { startedAt = android.os.SystemClock.uptimeMillis() }

    fun setActive(on: Boolean) = synchronized(lock) {
        active = on
        if (on && thread == null) thread = Thread(::loop, "ThorStall").apply { isDaemon = true; start() }
        lock.notifyAll()
    }

    /** 1.5 (GitHub #159): a ping that ran late, as a Screen log line ([StallLines]). This thread only. */
    private val stalls = StallLines()

    private fun loop() {
        var logged = 0L
        var lined = 0L
        while (true) {
            synchronized(lock) { while (!active) { postedAt = 0L; lock.wait() } }
            val now = android.os.SystemClock.uptimeMillis()
            val late = MainStall.late(postedAt, ranAt, now)
            if (late != null) {
                if (logged != postedAt) {
                    logged = postedAt
                    val at = android.os.Looper.getMainLooper().thread.stackTrace.take(12).joinToString("\n  at ")
                    android.util.Log.w(TAG, "main thread ${late} ms late:\n  at $at")
                }
            } else if (ranAt >= postedAt) {
                // the last ping ran: how late it was (from its post to its run), once per ping
                if (postedAt > 0 && lined != postedAt) {
                    lined = postedAt
                    val d = ranAt - postedAt
                    stalls.line(d, now, startedAt)?.let { more -> ScreenLog.busy(d, more) }
                }
                postedAt = now; main.post(pong)
            }
            try { Thread.sleep(MainStall.PING_MS) } catch (_: InterruptedException) {}
        }
    }
}

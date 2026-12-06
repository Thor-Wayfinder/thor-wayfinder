package app.wayfinder

import android.content.Context
import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * 1.5 (GitHub #159): AYN's screen mode, Settings.System `dual_screen_display_mode` (0 both on, 1 bottom off, 2 top off),
 * read and written in one place. AYN's assistant writes it at its long press (and at a boot with it on); Wayfinder only ever
 * writes 0 ([bothOn]).
 */
object AynMode {
    const val KEY = "dual_screen_display_mode"
    enum class Via { DIRECT, ROOT, NONE }

    /** The last read (for the report): its value, when (epoch ms), and how it was read. */
    @Volatile var lastMode: Int? = null
        private set
    @Volatile var lastReadAt = 0L
        private set
    @Volatile var via = Via.NONE
        private set
    /** When Wayfinder last wrote 0 (uptime ms; 0: never): a change to 0 soon after is Wayfinder's ([AynOffRules.OWN_WRITE_MS]). */
    @Volatile var ownWriteAt = 0L
        private set

    /** The mode now: read directly first (AYN's System keys are readable by apps: THOR_PLATFORM_NOTES §2), else through the
     *  system service. [probe]: the service may be asked whether it answers (a blocking probe: never on the main thread).
     *  Null: unread. */
    fun read(ctx: Context, probe: Boolean = false): Int? {
        val direct = runCatching { Settings.System.getString(ctx.contentResolver, KEY) }.getOrNull()?.trim()?.toIntOrNull()
        val (mode, how) = when {
            direct != null -> direct to Via.DIRECT
            PServiceBridge.cachedAvailable() || (probe && PServiceBridge.isAvailable()) ->
                PServiceBridge.exec("settings get system $KEY")?.trim()?.toIntOrNull().let { it to (if (it != null) Via.ROOT else Via.NONE) }
            else -> null to Via.NONE
        }
        if (mode != null) { lastMode = mode; lastReadAt = System.currentTimeMillis(); via = how }
        return mode
    }

    /** Both screens on (mode 0), through the system service; [why] goes in the Screen log. True: written. */
    fun bothOn(why: ScreenLog.Why): Boolean {
        ownWriteAt = SystemClock.uptimeMillis()
        val ok = PServiceBridge.exec("settings put system $KEY 0") != null
        if (ok) ScreenLog.aynBothOn(why) else ScreenLog.aynBothOnFailed()
        return ok
    }
}

/**
 * 1.5 (GitHub #159, the tap fix): AYN's bottom screen off is undone as soon as
 * it comes on while Wayfinder has the AYN button ([AynOffRules]), instead of at the next AYN press. A ContentObserver on the
 * mode, on this watch's own thread [worker] (its root reads and writes); a display listener that writes each screen's power
 * state to the Screen log, on [ScreenLog.worker] (fix 2026-12-06a, F5: a root call waiting behind another thread's long one
 * never delays or reorders a screen's line). Never the main thread. The AYN press, Wayfinder's start, a late AYN press and a
 * second look at a verdict that only holds a while and the AYN button given back to Wayfinder run the same check ([check]),
 * so the undo, its pill, the drawer's grace, the dock and the loop guard are one path.
 */
object AynModeWatch {
    private const val TAG = "ThorAynMode"
    enum class Source { WATCH, AYN_PRESS, START, LATE_KEY, RECHECK, BUTTON_BACK }

    /** Set and cleared on [worker] (start / stop), so a check queued after the end does nothing. */
    @Volatile private var app: Context? = null
    @Volatile var watching = false
        private set
    /** The last change the watch saw (epoch ms; 0: none yet). */
    @Volatile var lastChangeAt = 0L
        private set
    /** Wayfinder's "AYN's drawer" action (uptime ms; 0: never) ([ForegroundAppService.openAynDrawer]). */
    @Volatile var drawerAt = 0L
        private set
    /** The last AYN press that reached Wayfinder late (uptime ms; 0: none) ([lateKey]). */
    @Volatile var lateAt = 0L
        private set

    private val thread: HandlerThread by lazy { HandlerThread("ThorAynMode").apply { isDaemon = true; start() } }
    /** This watch's thread: the observer, the reads, the undo. One per process. */
    val worker: Handler by lazy { Handler(thread.looper) }
    private val logWorker get() = ScreenLog.worker
    private var observer: ContentObserver? = null                 // worker
    private var displays: DisplayManager.DisplayListener? = null  // logWorker
    private var displaysDm: DisplayManager? = null                // logWorker
    /** Each logged display's last power state, and its name (the name is gone with the display). */
    private val state = ConcurrentHashMap<Int, Int>()
    private val names = ConcurrentHashMap<Int, String>()

    // worker only
    private val undos = ArrayDeque<Long>()
    private var seen: Int? = null              // the mode the log last named
    private var changes = 0                    // bumped at each change seen
    private var leftLogged: Pair<Int, AynOffRules.Verdict>? = null   // the change and verdict a "left on" line was written for
    private var tooManyAt = 0L                 // the window a "stops undoing" line was written for
    private var tooManyRechecks = 0            // second looks after the loop guard's minute (one per episode: [AynOffRules.guardLook])
    private var lookUndoAt = 0L                // when the loop guard's second look last undid it (uptime ms; 0: never)
    private var noRootTries = 0                // second looks while the system service didn't answer (this change's)
    private var unknownLogged = false
    private val undoLock = Any()

    fun states(): Map<Int, Int> = HashMap(state)

    fun drawerOpened() { drawerAt = SystemClock.uptimeMillis(); ScreenLog.drawerOpened() }

    /** An AYN press reached Wayfinder late (main thread): AYN's mode looked at a few seconds later ([AynOffRules.LATE_RECHECK_MS]),
     *  and for a while the drawer that press's hold may open doesn't hide what it caused ([AynOffRules.LATE_DRAWER_MS]). */
    fun lateKey() {
        lateAt = SystemClock.uptimeMillis()
        for (d in AynOffRules.LATE_RECHECK_MS) check(Source.LATE_KEY, delayMs = d)
    }

    private val settled = Runnable { act(Source.WATCH, 0) }
    private val recheck = Runnable { act(Source.RECHECK, 0) }

    /** The service connected (main thread). */
    fun start(ctx: Context) {
        val a = ctx.applicationContext
        worker.post {
            app = a
            unknownLogged = false; tooManyRechecks = 0; lookUndoAt = 0L; noRootTries = 0
            if (observer == null) {
                val o = object : ContentObserver(worker) {
                    // a storm of changes costs one read: the last one, [AynOffRules.SETTLE_MS] after it
                    override fun onChange(selfChange: Boolean) { worker.removeCallbacks(settled); worker.postDelayed(settled, AynOffRules.SETTLE_MS) }
                }
                runCatching { a.contentResolver.registerContentObserver(Settings.System.getUriFor(AynMode.KEY), false, o) }
                    .onSuccess { observer = o; watching = true }
                    .onFailure { Log.w(TAG, "watch: ${it.message}"); ScreenLog.watchFailed() }
            }
            // the mode at the start: named in the log, and undone if it is AYN's bottom screen off
            val mode = AynMode.read(a, probe = true)
            seen = mode
            ScreenLog.aynModeAtStart(mode, AynMode.via)
            act(Source.START, 0, logStart = true)
        }
        logWorker.post {
            if (displays != null) return@post
            val dm = a.getSystemService(DisplayManager::class.java) ?: return@post
            val l = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) { val d = dm.getDisplay(id) ?: return; if (!logged(d)) return
                    names[id] = ScreenLog.screenName(id); state[id] = d.state; ScreenLog.displayAdded(id, d.state) }
                override fun onDisplayRemoved(id: Int) { state.remove(id); names.remove(id)?.let { ScreenLog.displayGone(it) } }
                override fun onDisplayChanged(id: Int) {
                    val d = dm.getDisplay(id) ?: return
                    if (!logged(d)) return
                    val s = d.state
                    val was = state.put(id, s)
                    names[id] = ScreenLog.screenName(id)
                    if (was != s) ScreenLog.displayState(id, s)
                }
            }
            runCatching { dm.registerDisplayListener(l, logWorker) }.onSuccess { displays = l; displaysDm = dm }.onFailure { Log.w(TAG, "displays: ${it.message}") }
            // what the screens are now (no line: the start line comes first)
            runCatching { dm.displays.filter(::logged).forEach { state[it.displayId] = it.state; names[it.displayId] = ScreenLog.screenName(it.displayId) } }
        }
    }

    /** The service's end, when it is the current one (main thread). The threads stay, idle. Fix 2026-12-06a (F4, R5): what
     *  is still queued (a late press's checks, a second look, an undo's read, a press's check) is removed here, on the
     *  caller's thread, so a start posted after it stays; what a running check posts after this finds no [app] and stops. */
    fun stop() {
        worker.removeCallbacksAndMessages(null)
        worker.post {
            val a = app
            app = null
            observer?.let { o -> runCatching { a?.contentResolver?.unregisterContentObserver(o) } }
            observer = null; watching = false
        }
        logWorker.post {
            displays?.let { l -> runCatching { displaysDm?.unregisterDisplayListener(l) } }
            displays = null; displaysDm = null
        }
    }

    /** The top screen, the device's bottom panel and TVs: not the virtual displays apps make (a recording, a cast). */
    private fun logged(d: android.view.Display): Boolean =
        d.displayId == android.view.Display.DEFAULT_DISPLAY || d.displayId == ForegroundAppService.panelBottomId ||
            runCatching { ScreenRules.classify(SecondDisplay.facts(d), Dock.fakeDock(), false, android.view.Display.DEFAULT_DISPLAY) != ScreenRules.Kind.IGNORED }
                .getOrDefault(false)

    /** The AYN press ([src]: whose), a check [delayMs] later (a late AYN press, the TV gone), or the start's backstop. Any thread. */
    fun check(source: Source, src: Int = 0, delayMs: Long = 0L) {
        if (delayMs > 0) worker.postDelayed({ act(source, src) }, delayMs) else worker.post { act(source, src) }
    }

    /** Read, name a change, decide, act. Worker only. */
    private fun act(source: Source, src: Int, logStart: Boolean = false) {
        val a = app ?: return                                 // stopped
        val root = PServiceBridge.isAvailable()          // blocking probe on this thread; cached once it answered
        val mode = AynMode.read(a, probe = true)
        note(mode)
        if (logStart) { /* the start line above named it */ } else if (source == Source.START) ScreenLog.aynStartCheck(mode)
        // rc3 CHECK 4: the switch given back On. Fix 2026-12-06c (review 4): only while it is still On, so a quick On then Off
        // does not log "Wayfinder's again" for a button that is AYN's by the time this runs
        else if (source == Source.BUTTON_BACK && AppSettings.aynButtonOurs) ScreenLog.aynButtonBack(mode)
        val now = SystemClock.uptimeMillis()
        val dm = a.getSystemService(DisplayManager::class.java)
        val docked = Dock.docked || runCatching { Screens.tvs(dm.displays).isNotEmpty() }.getOrDefault(false)
        val sinceUndock = Dock.undockedAt.takeIf { it > 0 }?.let { now - it }
        val press = source == Source.AYN_PRESS
        if (press) { tooManyRechecks = 0; lookUndoAt = 0L }
        val v = AynOffRules.decide(mode, AppSettings.aynButtonOurs, root, docked,
            drawerAt.takeIf { it > 0 }?.let { now - it }, sinceUndock, AynOffRules.inWindow(undos, now),
            press = press, sinceLateMs = lateAt.takeIf { it > 0 }?.let { now - it })
        // fix 2026-12-06b (CHECK nit 6): a second look that undoes it, or finds it off no more, ends the loop guard's episode,
        // so a later one gets its own look. Fix 2026-12-06b (review 1): stamped with that undo's own time, so it counts as
        // this episode until it leaves the window (stamped with `now`, AYN putting it back made a new look every minute)
        val look = source == Source.RECHECK
        val stamp = AynOffRules.stampsLook(look, v, tooManyRechecks)
        tooManyRechecks = AynOffRules.lookUsed(tooManyRechecks, look, v)
        when (v) {
            AynOffRules.Verdict.UNDO -> { noRootTries = 0; val at = undo(a, source, src); if (stamp && at != null) lookUndoAt = at }
            AynOffRules.Verdict.NOT_OFF -> noRootTries = 0
            AynOffRules.Verdict.UNKNOWN -> if (!unknownLogged) { unknownLogged = true; ScreenLog.aynUnreadable() }
            AynOffRules.Verdict.TOO_MANY -> { /* its line below, once it is known whether a second look comes */ }
            else -> if (leftLogged != (changes to v)) { leftLogged = changes to v; ScreenLog.aynLeftOn(v) }
        }
        // fix 2026-12-06a (F1): a verdict that only holds a while is looked at once more when it ends (one pending at a time).
        // The loop guard's minute: once per episode, or after an AYN press (AYN putting it back each time can't make a loop)
        val again = if (v == AynOffRules.Verdict.TOO_MANY && !AynOffRules.guardLook(tooManyRechecks, undos.firstOrNull(), lookUndoAt)) null
            else AynOffRules.recheckIn(v, sinceUndock, undos.firstOrNull()?.let { now - it }, noRootTries)
        // fix 2026-12-06b (review 3): the line says whether a second look comes (no look: off until the next AYN press)
        if (v == AynOffRules.Verdict.TOO_MANY) {
            val first = undos.firstOrNull() ?: now
            if (tooManyAt != first) { tooManyAt = first; ScreenLog.aynTooMany(lookComes = again != null) }
        }
        if (again != null) {
            if (v == AynOffRules.Verdict.NO_ROOT) noRootTries++
            if (v == AynOffRules.Verdict.TOO_MANY) tooManyRechecks++
            worker.removeCallbacks(recheck); worker.postDelayed(recheck, again)
        }
    }

    /** A value other than the one the log last named: one line, saying who changed it. */
    private fun note(mode: Int?) {
        if (mode == null || mode == seen) return
        val ours = mode == 0 && AynMode.ownWriteAt > 0 && SystemClock.uptimeMillis() - AynMode.ownWriteAt < AynOffRules.OWN_WRITE_MS
        seen = mode
        changes++
        noRootTries = 0
        lastChangeAt = System.currentTimeMillis()
        ScreenLog.aynModeChanged(mode, ours)
    }

    /** The undo's time in the window (uptime ms), or null: not undone (it changed meanwhile). */
    private fun undo(a: Context, source: Source, src: Int): Long? {
        val at = synchronized(undoLock) {
            if (AynMode.read(a, probe = true) != 1) return null  // read again: it may have changed meanwhile
            val t = SystemClock.uptimeMillis()
            undos.addLast(t)
            val why = when (source) {
                Source.WATCH -> ScreenLog.Why.WATCH; Source.AYN_PRESS -> ScreenLog.Why.AYN_PRESS
                Source.START -> ScreenLog.Why.START; Source.LATE_KEY -> ScreenLog.Why.LATE_KEY
                Source.RECHECK -> ScreenLog.Why.RECHECK; Source.BUTTON_BACK -> ScreenLog.Why.BUTTON_BACK
            }
            Log.i(TAG, "AYN's bottom-off on while the AYN button is Wayfinder's ($source) → mode 0")
            if (!AynMode.bothOn(why)) return t
            // the press: on the pressing hand's screen, as before; else on the top screen (the bottom one may be dark)
            Overlays.pill(BottomRepair.AYN_OFF, if (source == Source.AYN_PRESS) CueOrigin.Press(src) else CueOrigin.Screen(android.view.Display.DEFAULT_DISPLAY))
            t
        }
        worker.postDelayed({
            if (app == null) return@postDelayed                  // stopped meanwhile
            val m = AynMode.read(a, probe = true)
            note(m)
            ScreenLog.aynUndoResult(m)
            // fix 2026-12-06a (F3): still 1, the write didn't take (a failed `settings put` answers "" too, and no change
            // comes): one more try, unless this was one (the loop guard counts it too)
            if (m == 1 && source != Source.RECHECK) act(Source.RECHECK, 0)
        }, BottomRepair.RECHECK_MS)
        return at
    }
}

package app.wayfinder

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 1.5 (GitHub #159, 2026-12-05: a way for the user to make a log of what the screen does):
 * the Screen log. What the screens did lately, in the user's hands: sleep and wake, each screen's power state, Wayfinder's
 * black screen and why, AYN's own screen mode and what Wayfinder did about it, the dock, the lid, the AYN button reaching
 * Wayfinder late and the main thread busy. Help & status shows the newest lines ([ScreenLogCard] in Hub.kt) and copies the
 * report ([report]). Release builds strip Log.d/i/v, so this log is the only way a user can show what happened.
 *
 * - Events only, never polled; never what is on the screens, never a touch's place. An app's package only in an app rule's
 *   line (the user copies the report himself).
 * - English, never translated: every word of a line and of the report lives in THIS file (PotExtractor leaves it out, as
 *   L10n.kt); call sites pass a [Why] or an id, never a sentence (ScreenLogRulesTest scans for one).
 * - Its own preferences file [FILE], runtime state: never in a backup ([Backup.FILES]), the last [ScreenLogRules.MAX_LINES].
 * - Cheap on every thread: a line is added under a lock in memory, written to disk later on [worker] (one write for a burst).
 */
object ScreenLog {
    const val FILE = "thor_screen_log"
    private const val KEY = "log"
    private const val PERSIST_MS = 250L

    /** Why Wayfinder's black screen went on or off, or why Wayfinder set AYN's screen mode. */
    enum class Why(val words: String?) {
        OTHER(null),
        TAP("a tap on it"),
        THREE_FINGER("3-finger gesture"),
        DOUBLE_TAP("double tap on the black bottom screen"),
        TOGGLE("the Bottom screen off / on action"),
        APP_RULE("an app's bottom screen rule"),
        WHEN_UNUSED("When unused"),
        BOTH_DARK("Both screens dark"),
        SCREEN_MODE("Top screen only, Bottom screen only or Top screen off / on"),
        LOCK_SCREEN("the lock screen"),
        APP_OPENED("an app or the Hub opened there"),
        REPAIR("Turn it back on"),
        SCREENS_CHANGED("the screens changed"),
        DOCK("the TV"),
        AYN_PRESS("AYN press"),
        START("start check"),
        WATCH("seen as it came on"),
        LATE_KEY("check after a late AYN press"),
        RECHECK("checked again after a wait"),
        BUTTON_BACK("the AYN button is Wayfinder's again"),
        STOPPING("Wayfinder stopping"),
    }

    // ── the worker: this log's writes and AYN's screen mode watch ([AynModeWatch]); one per process, never the main thread ──
    private val thread: HandlerThread by lazy { HandlerThread("ThorScreens").apply { isDaemon = true; start() } }
    val worker: Handler by lazy { Handler(thread.looper) }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Bumped at each line (on the main thread): the Help card draws again. */
    val version = androidx.compose.runtime.mutableIntStateOf(0)

    private val lock = Any()
    private val ring = ScreenLogRules.Ring()
    @Volatile private var app: Context? = null
    private var loaded = false
    private val tz: TimeZone get() = TimeZone.getDefault()

    /** The service's start (main thread): the file is read on the worker. */
    fun init(ctx: Context) {
        app = ctx.applicationContext
        requestLoad()
    }

    /** The file read on the worker, then the card drawn again (fix 2026-12-06a, R2 / F6: never on the main thread). */
    private fun requestLoad() {
        worker.post { val did = synchronized(lock) { !loaded && ensureLoaded() }; if (did) main.post { version.intValue++ } }
    }

    /** The stored lines under the ones added before they were read (those are newer). Under [lock]. */
    private fun ensureLoaded(): Boolean {
        if (loaded) return true
        val a = app ?: return false
        loaded = true
        val stored = runCatching {
            val j = JSONArray(a.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "[]"))
            (0 until j.length()).map { j.getString(it) }
        }.getOrDefault(emptyList())
        ring.loadUnder(stored.reversed())
        return true
    }

    /** Fix 2026-12-06a (F6): the stored lines are read first (under the lock, on the worker), so a write never replaces them
     *  with only the newer ones; not readable yet: no write (the next line posts it again). */
    private val persistPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private val persist = Runnable {
        persistPending.set(false)
        val a = app ?: return@Runnable
        val out = synchronized(lock) {
            if (!ensureLoaded()) null else JSONArray().also { j -> ring.lines.reversed().forEach { j.put(it) } }.toString()
        } ?: return@Runnable
        runCatching { a.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, out).apply() }
    }

    /** One line, from any thread. Only this file calls it (ScreenLogRulesTest): the words stay here. Never reads the file
     *  (fix 2026-12-06a, R2 / F6: the stored lines go under these when read, [ScreenLogRules.Ring.loadUnder]). [capped]: a line
     *  of the kind that comes in storms (a screen's state, sleep and wake, a black screen): at most
     *  [ScreenLogRules.PER_MINUTE] a minute; AYN's mode, Wayfinder's answers and the dock always go in (F2, R1). One disk
     *  write per burst, [PERSIST_MS] after its first line (a storm of repeats doesn't push it back). */
    private fun add(msg: String, capped: Boolean = false, now: Long = System.currentTimeMillis()) {
        val changed = synchronized(lock) { ring.add(now, msg, capped) { ScreenLogRules.line(it, msg, tz) } }
        if (!changed) return
        if (persistPending.compareAndSet(false, true)) worker.postDelayed(persist, PERSIST_MS)
        main.post { version.intValue++ }
    }

    /** The newest [n] lines, newest first (the card). Never reads the file here: if the service never ran in this process,
     *  the worker reads it and the card is drawn again. */
    fun newest(ctx: Context, n: Int): List<String> {
        val lines = synchronized(lock) {
            if (app == null) app = ctx.applicationContext
            if (!loaded) requestLoad()
            ring.lines.toList()
        }
        return lines.takeLast(n).reversed()
    }

    /** Every line, oldest first (Copy report: a press, the file read once if it wasn't). */
    fun all(ctx: Context): List<String> = synchronized(lock) {
        if (app == null) app = ctx.applicationContext
        ensureLoaded()
        ring.lines.toList()
    }

    /** Lines left out by the minute's cap and not yet counted in the log (the report ends with them). */
    private fun leftOutNow(): Int = synchronized(lock) { ring.pendingSkipped }

    // ── the words: one function per event ──

    private fun why(w: Why, app: String? = null): String =
        (w.words?.let { " ($it" + (app?.let { a -> ": $a" } ?: "") + ")" } ?: "")

    /** A display's name for a line: the top screen, the bottom screen, a TV, or a display by its number. */
    fun screenName(id: Int): String {
        val s = ForegroundAppService.screens
        return when {
            id == android.view.Display.DEFAULT_DISPLAY -> "Top screen"
            id == s.panelBottom || id == ForegroundAppService.panelBottomId -> "Bottom screen"
            id in s.tvs -> "TV (display $id)"
            else -> "Display $id"
        }
    }

    fun stateName(state: Int): String = when (state) {
        android.view.Display.STATE_ON -> "On"
        android.view.Display.STATE_OFF -> "Off"
        android.view.Display.STATE_DOZE -> "Doze"
        android.view.Display.STATE_DOZE_SUSPEND -> "Doze, suspended"
        android.view.Display.STATE_ON_SUSPEND -> "On, suspended"
        android.view.Display.STATE_VR -> "VR"
        else -> "Unknown ($state)"
    }

    fun modeName(mode: Int?): String = when (mode) {
        null -> "unknown"
        0 -> "0, both screens on"
        1 -> "1, bottom screen off"
        2 -> "2, top screen off"
        else -> "$mode"
    }

    fun started(version: String, aynOurs: Boolean) {
        val up = SystemClock.elapsedRealtime()
        val boot = if (up < 5 * 60_000L) "Thor up ${up / 1000} s, " else ""    // only near a boot: the rest is noise
        add("Wayfinder $version started (${boot}AYN button: " + (if (aynOurs) "Wayfinder's" else "AYN's") + ")")
    }
    fun stopped() { add("Wayfinder stopped"); worker.removeCallbacks(persist); persistPending.set(true); worker.post(persist) }

    fun screensOff() = add("Screens off", capped = true)
    fun screensOn(locked: Boolean) = add(if (locked) "Screens on (locked)" else "Screens on", capped = true)
    fun unlocked() = add("Unlocked", capped = true)
    fun lid(closed: Boolean) = add(if (closed) "Lid closed" else "Lid opened", capped = true)

    fun displayState(id: Int, state: Int) = add("${screenName(id)}: ${stateName(state)}", capped = true)
    fun displayAdded(id: Int, state: Int) = add("${screenName(id)} added: ${stateName(state)}", capped = true)
    fun displayGone(name: String) = add("$name gone", capped = true)

    /** Wayfinder's black screen on [id] went on or off. */
    fun cover(id: Int, on: Boolean, w: Why, app: String? = null) =
        add("${screenName(id)}: Wayfinder's black screen ${if (on) "on" else "off"}${why(w, app)}", capped = true)
    fun coverRefusedTv(id: Int) = add("${screenName(id)}: no black screen on a TV", capped = true)
    fun coversRemoved(n: Int) = add(if (n == 1) "1 black screen removed (Wayfinder stopping)" else "$n black screens removed (Wayfinder stopping)")
    fun coverForgotten(id: Int) = add("Display $id gone: its black screen forgotten")

    // AYN's screen mode ([AynModeWatch], [AynMode])
    fun aynModeAtStart(mode: Int?, via: AynMode.Via) =
        add("AYN's screen mode at start: ${modeName(mode)}" + (if (mode != null) ", read ${viaName(via)}" else ""))
    fun aynModeChanged(mode: Int?, byWayfinder: Boolean) =
        add("AYN's screen mode: ${modeName(mode)}" + if (mode == 1 || mode == 2) " (AYN)" else if (byWayfinder) " (Wayfinder)" else " (AYN)")
    fun aynBothOn(w: Why) = add("Wayfinder set AYN's screen mode to 0, both screens on${why(w)}")
    fun aynBothOnFailed() = add("Wayfinder could not set AYN's screen mode: no system service")
    fun aynUndoResult(mode: Int?) = add(when (mode) {
        0 -> "Bottom screen back on: AYN's screen mode reads 0"
        1 -> "Bottom screen still off: AYN's screen mode still reads 1"
        null -> "AYN's screen mode can't be read after the change"
        else -> "AYN's screen mode after the change: ${modeName(mode)}"
    })
    internal fun aynLeftOn(v: AynOffRules.Verdict) = add("AYN's bottom screen off left on: " + when (v) {
        AynOffRules.Verdict.AYN_BUTTON_AYNS -> "the AYN button is AYN's"
        AynOffRules.Verdict.DOCKED -> "docked"
        AynOffRules.Verdict.JUST_UNDOCKED -> "just undocked"
        AynOffRules.Verdict.DRAWER -> "AYN's drawer was opened just before"
        AynOffRules.Verdict.NO_ROOT -> "no system service"
        else -> v.name
    })
    /** [lookComes]: the loop guard's second look is on its way (else nothing comes back by itself: review 3, 2026-12-06b). */
    fun aynTooMany(lookComes: Boolean) = add(tooManyLine(lookComes))
    fun tooManyLine(lookComes: Boolean) = "AYN keeps turning the bottom screen off: " +
        if (lookComes) "Wayfinder stops undoing it for up to a minute" else "Wayfinder leaves it off until the next AYN press"
    fun aynUnreadable() = add("AYN's screen mode can't be read")
    fun aynStartCheck(mode: Int?) = add("Start check: AYN's screen mode ${modeName(mode)}")
    /** rc3 CHECK 4: "AYN button opens the panel" turned back On. */
    fun aynButtonBack(mode: Int?) = add("The AYN button is Wayfinder's again: AYN's screen mode ${modeName(mode)}")
    fun watchFailed() = add("AYN's screen mode can't be watched: checked at each AYN press only")
    /** Wayfinder sends AYN's short press, which opens the drawer or closes it: which one isn't known (rc3 device nit). */
    fun drawerOpened() = add("AYN's drawer opened or closed by Wayfinder")

    fun viaName(v: AynMode.Via): String = when (v) {
        AynMode.Via.DIRECT -> "directly"
        AynMode.Via.ROOT -> "through the system service"
        AynMode.Via.NONE -> "not read"
    }

    // the AYN button and the main thread ([MainWatch])
    fun aynLate(ms: Long) = add("AYN press reached Wayfinder $ms ms late: the Thor may have taken it as a hold")
    fun aynUpAlone() = add("AYN release without its press")
    fun busy(ms: Long, more: Int) = add("Wayfinder busy for $ms ms or more" + if (more == 1) " (1 more time since the last line)" else if (more > 1) " ($more more times since the last line)" else "")

    // "Turn it back on" and the double tap on a dark bottom screen
    fun repair(said: BottomRepair.Said, facts: String?) = add("Turn it back on: " + when (said) {
        BottomRepair.Said.BACK_ON -> "back on"
        BottomRepair.Said.STILL_DARK -> "still dark"
        BottomRepair.Said.NO_ROOT -> "no system service"
        BottomRepair.Said.HOME_SAID -> "no home to open there"
    } + (facts?.let { " (read: $it)" } ?: ""))
    fun darkCheck(dark: Boolean?, facts: String?) = add("Double tap on the bottom screen: " +
        (if (dark == true) "dark, turning it back on" else if (dark == false) "lit, nothing to do" else "can't tell") +
        (facts?.let { " (read: $it)" } ?: ""))

    // the dock
    fun docked(tvs: List<Int>) = add("Docked" + if (tvs.isEmpty()) "" else " (TV on display ${tvs.joinToString()})")
    fun undocked() = add("Undocked")
    fun dockLift(stays: Boolean) = add(if (stays) "Docked: AYN's cover on the bottom screen stays" else "Docked: AYN's cover on the bottom screen lifted")

    // 1.5.1 (ram-g): the Gentler memory killer ([MemGuard]); [detail] is a script's answer or a refusal's key, never a sentence
    // 1.5.1 (ram-b): a light start after memory closes (RestartRules), and the controller kept through a restart (HelperGrace)
    fun lightStart(kills: Int, seconds: Long) = add(ScreenLogRules.lightStartLine(kills, seconds), capped = true)
    fun helperKept() = add(ScreenLogRules.HELPER_KEPT, capped = true)

    private fun memGuard(msg: String) = add("Gentler memory killer: $msg")
    fun memGuardOn() = memGuard("on: Android waits 700 ms before closing apps (900 ms for the app in front)")
    fun memGuardOff() = memGuard("off: back to AYN's 70 ms and 400 ms")
    fun memGuardWaits() = memGuard("waits for a quiet moment")
    fun memGuardOffered() = memGuard("offered once by a notification (an app was closed for memory)")   // 1.5.1 (offer)
    fun memGuardAfterRestart() = memGuard("set again after the restart, at a quiet moment")
    fun memGuardNotOn(detail: String) = memGuard("not turned on: $detail")
    fun memGuardRefused(why: String, key: String?, found: String?) =
        memGuard("not turned on: the memory settings file isn't the one Wayfinder knows ($why" + (key?.let { " $it" } ?: "") + (found?.let { " = $it" } ?: "") + ")")
    fun memGuardBlocked(what: String) = memGuard("not turned on: another layer is on the file ($what), a restart of the Thor clears it")
    fun memGuardCrashOff() = memGuard("turned off: the Thor restarted within ${MemGuardRules.STABLE_MS / 60_000} min of setting it")
    fun memGuardStuck(detail: String) = memGuard("couldn't be turned off ($detail): a restart of the Thor turns it off")
    fun memGuardSwitchOff() = memGuard("found on with the switch off: turning it off")
    /** The report's header line's value: the switch and what it is doing (English). */
    internal fun memGuardName(s: MemGuardRules.State, wanted: Boolean): String =
        (if (wanted) "switch on, " else "switch off, ") + s.name.lowercase().replace('_', ' ')
    fun memGuardNoBudget() = memGuard("not turned on: tried ${MemGuardRules.MAX_APPLIES_PER_BOOT} times since the Thor started")

    // 1.5.1 (ram-c): what Android closed for memory ([MemLog]): a group in, the words in [ScreenLogRules]; one line per read
    internal fun memOwn(g: MemLogRules.Group) = add(ScreenLogRules.memOwnLine(g, tz, System.currentTimeMillis()))
    internal fun memClosed(groups: List<MemLogRules.Group>) {
        if (groups.isNotEmpty()) add(ScreenLogRules.memClosedLine(groups, tz, System.currentTimeMillis()), capped = true)
    }

    // ── the report (Copy report) ──

    /** The report: a few lines about this Thor and the settings that matter, then every line, oldest first. Main thread,
     *  memory only (no system call at the press). */
    fun report(ctx: Context): String {
        // fix 2026-12-06a (privacy F1): a count, not the apps (an app is named only in the line of its rule turning it off)
        val rulesOff = runCatching { AppConfigStore.configured().count { AppConfigStore.get(it).second == SecondScreenPolicy.BLANK } }
            .getOrDefault(0)
        val s = ForegroundAppService.screens
        val h = ScreenLogRules.Header(
            copiedAt = System.currentTimeMillis(),
            version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            device = ScreenLogRules.deviceName(android.os.Build.MANUFACTURER, android.os.Build.MODEL),
            rom = android.os.Build.DISPLAY,
            android = android.os.Build.VERSION.RELEASE,
            aynOurs = AppSettings.aynButtonOurs,
            aynJobs = "tap: ${AppSettings.aynTap.name}, hold: ${AppSettings.aynHold?.name ?: "none"}, double tap: ${AppSettings.aynDouble?.name ?: "none"}",
            root = if (PServiceBridge.cachedAvailable()) "working" else if (PServiceBridge.tried()) "not reachable" else "not checked yet",
            mode = AynMode.lastMode, modeReadAt = AynMode.lastReadAt, via = viaName(AynMode.via),
            watching = AynModeWatch.watching, lastChangeAt = AynModeWatch.lastChangeAt,
            gesture = AppSettings.gestureBlankMode.name,
            idle = if (AppSettings.idleBlankEnabled) "${AppSettings.idleBlankSeconds} s" else null,
            wakeDouble = AppSettings.wakeDoubleTap,
            appRulesOff = rulesOff,
            screens = AynModeWatch.states().entries.sortedBy { it.key }.map { "${screenName(it.key)} ${stateName(it.value)}" },
            layout = s.layout.name,
            docked = Dock.docked,
            memGuard = memGuardName(MemGuard.state, MemGuard.wantedNow),   // 1.5.1 (ram-g)
        )
        val lines = all(ctx)
        // 1.5.1 (ram-c): what Android closed for memory, from memory too (MemLog's last read)
        val memory = ScreenLogRules.memSection(MemLog.entries, tz, MemLog.rootOk, MemLog.readAt)
        return ScreenLogRules.report(h, lines, tz, leftOutNow(), memory)
    }
}

/** 1.5.1 (ram-g): why the Gentler memory killer stopped ([MemGuard]), for its Screen log lines: English, in this file like
 *  every word of the log (PotExtractor leaves it out). */
internal object MemGuardWhy {
    const val NO_ANSWER = "no answer"
    const val MOUNTINFO = "mountinfo unreadable"
    const val COPY = "copy"
    const val HAL = "perf HAL didn't come back"
    const val FILE = "file unreadable"
    const val NOT_OURS = "values not ours"
    const val NOT_STOCK = "values not AYN's"
    const val CHECK = "check failed"
    fun services(answer: String) = "services: $answer"
    fun mount(state: String) = "mount $state"
    fun afterRevert(why: String) = "after the revert: $why"
}

/** The Screen log's pure rules (ScreenLogRulesTest): the ring, its repeats and its cap, a line, the report. */
internal object ScreenLogRules {
    /** The lines kept. */
    const val MAX_LINES = 150
    /** The same message again within this of the last one: that line counts it ("(2 times)") instead of a new line. */
    const val REPEAT_MS = 2_000L
    /** At most this many storm lines a minute (a screen's state, sleep and wake, a black screen); the next line says how
     *  many were left out (and the report, when none came since). AYN's mode and Wayfinder's answers are never left out. */
    const val PER_MINUTE = 30
    const val MINUTE_MS = 60_000L

    /** "06 Dec 14:02:11.045  msg": English months whatever the Thor's language, with milliseconds (the order matters). */
    fun line(epochMs: Long, msg: String, tz: TimeZone): String = "${stamp(epochMs, tz, true)}  $msg"

    fun stamp(epochMs: Long, tz: TimeZone, millis: Boolean): String =
        SimpleDateFormat(if (millis) "dd MMM HH:mm:ss.SSS" else "dd MMM HH:mm:ss", Locale.US).apply { timeZone = tz }.format(Date(epochMs))

    fun leftOut(n: Int): String = if (n == 1) "1 line left out (too many in a minute)" else "$n lines left out (too many in a minute)"
    fun times(n: Int): String = " ($n times)"

    /** 1.5.1 (ram-b): a light start ([RestartRules]): after [kills] memory closes in a minute, or one just after a start. */
    fun lightStartLine(kills: Int, seconds: Long): String =
        if (kills >= 2) "Android closed Wayfinder for memory $kills times in a minute: a light start for $seconds s"
        else "Android closed Wayfinder for memory just after it started: a light start for $seconds s"
    /** 1.5.1 (ram-b): the root input helper waited and the new Wayfinder took it over ([HelperGraceRules]). */
    const val HELPER_KEPT = "Controller kept working while Wayfinder restarted"

    /** The report's Device: the model alone when it already starts with the maker ("AYN" + "AYN Thor" is "AYN Thor"; fix
     *  2026-12-06b, device pass nit 1), else both. */
    fun deviceName(manufacturer: String?, model: String?): String {
        val maker = manufacturer?.trim().orEmpty()
        val m = model?.trim().orEmpty()
        return when {
            m.isEmpty() -> maker
            maker.isEmpty() || m.startsWith(maker, ignoreCase = true) -> m
            else -> "$maker $m"
        }
    }

    /** The lines, oldest first. Not thread-safe: [ScreenLog] holds its lock. */
    class Ring(private val max: Int = MAX_LINES) {
        val lines = ArrayDeque<String>()
        private var lastMsg: String? = null
        private var lastAt = 0L
        private var lastLine: String? = null
        private var repeats = 1
        private var minuteAt = Long.MIN_VALUE
        private var inMinute = 0
        private var skipped = 0

        /** Lines read back from the file (oldest first) under the ones already here. */
        fun loadUnder(older: List<String>) {
            val now = lines.toList()
            lines.clear()
            (older + now).takeLast(max).forEach { lines.addLast(it) }
        }

        /** Left out by the cap, not yet counted by a line. */
        val pendingSkipped: Int get() = skipped

        /** A message at [at] (epoch ms); [fmt] makes its line; [capped]: under the minute's cap. False: nothing changed
         *  (left out by the cap). */
        fun add(at: Long, msg: String, capped: Boolean = false, fmt: (Long) -> String): Boolean {
            // the same message again, its line still the newest: counted on that line
            if (msg == lastMsg && lastLine != null && at - lastAt in 0 until REPEAT_MS && lines.lastOrNull() == lastLineShown()) {
                repeats++
                lastAt = at
                lines.removeLast()
                lines.addLast(lastLineShown())
                return true
            }
            if (capped) {
                if (minuteAt == Long.MIN_VALUE || at - minuteAt !in 0 until MINUTE_MS) { minuteAt = at; inMinute = 0 }
                // left out: another message came between, so the next same one is a new line, not a repeat
                if (inMinute >= PER_MINUTE) { skipped++; lastMsg = null; return false }
                inMinute++
            }
            if (skipped > 0) { push(fmt(at).substringBefore("  ") + "  " + leftOut(skipped)); skipped = 0 }
            lastMsg = msg; lastAt = at; repeats = 1
            lastLine = fmt(at)
            push(lastLine!!)
            return true
        }

        private fun lastLineShown(): String = (lastLine ?: "") + if (repeats > 1) times(repeats) else ""

        private fun push(l: String) {
            lines.addLast(l)
            while (lines.size > max) lines.removeFirst()
        }
    }

    /** What the report's first lines say. */
    data class Header(
        val copiedAt: Long, val version: String, val device: String, val rom: String, val android: String,
        val aynOurs: Boolean, val aynJobs: String, val root: String,
        val mode: Int?, val modeReadAt: Long, val via: String,
        val watching: Boolean, val lastChangeAt: Long,
        val gesture: String, val idle: String?, val wakeDouble: Boolean, val appRulesOff: Int,
        val screens: List<String>, val layout: String, val docked: Boolean,
        /** 1.5.1 (ram-g): the Gentler memory killer's switch and state (null: not said). */
        val memGuard: String? = null,
    )

    /** [leftOutSince]: lines the cap left out after the last one (none came since to count them). [memory]: 1.5.1 (ram-c), the
     *  memory kill log's section ([memSection]), after the lines. */
    fun report(h: Header, oldestFirst: List<String>, tz: TimeZone, leftOutSince: Int = 0, memory: List<String> = emptyList()): String = buildString {
        append("Wayfinder screen report (copied ${stamp(h.copiedAt, tz, false)})\n")
        append("Wayfinder ${h.version}\n")
        append("Device: ${h.device}, ROM ${h.rom}, Android ${h.android}\n")
        append("AYN button: " + (if (h.aynOurs) "Wayfinder's (${h.aynJobs})" else "AYN's") + "\n")
        append("System access: ${h.root}\n")
        append("AYN's screen mode: " + (h.mode?.let { "$it, read ${stamp(h.modeReadAt, tz, false)} (${h.via})" } ?: "unknown") + "\n")
        append("Watching AYN's screen mode: " + (if (h.watching) "yes" else "no") +
            (if (h.lastChangeAt > 0) " (last change seen ${stamp(h.lastChangeAt, tz, false)})" else "") + "\n")
        append("Bottom screen off by: 3 fingers ${h.gesture}; When unused ${h.idle ?: "off"}; Wake with a double tap " +
            (if (h.wakeDouble) "on" else "off") + "; app rules Off: " +
            (if (h.appRulesOff == 0) "none" else if (h.appRulesOff == 1) "1 app" else "${h.appRulesOff} apps") + "\n")
        append("Screens: " + (h.screens.joinToString().ifEmpty { "not read" }) + "; layout ${h.layout}; docked: " + (if (h.docked) "yes" else "no") + "\n")
        h.memGuard?.let { append("Gentler memory killer: $it\n") }                     // 1.5.1 (ram-g)
        append("Lines (oldest first):\n")
        oldestFirst.forEach { append(it).append('\n') }
        if (leftOutSince > 0) append("Since the last line: ${leftOut(leftOutSince)}\n")
        memory.forEach { append(it).append('\n') }                                     // 1.5.1 (ram-c)
    }

    // ── 1.5.1 (ram-c): the memory kill log's words ([MemLog]; English, like every word of this log) ──

    /** Why Android closed it. */
    fun memReason(kind: MemLogRules.Kind, raw: String?): String = when (kind) {
        MemLogRules.Kind.CRITICAL -> "memory was critically short"
        MemLogRules.Kind.STALL -> "the Thor was stuck waiting for memory"
        MemLogRules.Kind.OTHER -> raw?.trim()?.takeIf { it.isNotEmpty() } ?: "reason unknown"
        MemLogRules.Kind.UNKNOWN -> "reason unknown"
        MemLogRules.Kind.ROLLED -> "reason unknown, the system log no longer has it"
    }

    fun memTimes(n: Int): String = if (n == 1) "once" else "$n times"
    fun memOthers(n: Int): String = if (n == 1) "1 other app" else "$n other apps"

    /** An app's name in a line: Wayfinder, its label, its package, or "another app". */
    fun memName(g: MemLogRules.Group): String = when (g.who) {
        MemLogRules.Who.WAYFINDER -> "Wayfinder"
        MemLogRules.Who.OTHER -> "another app"
        else -> g.name ?: g.pkg ?: "an app"
    }

    /** A time in a line: the clock alone on the day of [now], else with the date. */
    fun memClock(at: Long, tz: TimeZone, now: Long): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = tz }
        return SimpleDateFormat(if (day.format(Date(at)) == day.format(Date(now))) "HH:mm:ss" else "dd MMM HH:mm:ss", Locale.US)
            .apply { timeZone = tz }.format(Date(at))
    }

    private fun memWhen(count: Int, first: Long, last: Long, tz: TimeZone, now: Long): String =
        if (count == 1 || first == last) "at ${memClock(last, tz, now)}" else "between ${memClock(first, tz, now)} and ${memClock(last, tz, now)}"

    /** The reason all of [groups] share, in brackets, or nothing. */
    private fun memShared(groups: List<MemLogRules.Group>): String {
        val kinds = groups.flatMap { it.kinds }.toSet()
        if (kinds.size != 1) return ""
        val k = kinds.single()
        val raws = groups.flatMap { it.raws }.toSet()
        if (k == MemLogRules.Kind.OTHER && raws.size != 1) return ""
        return " (${memReason(k, raws.firstOrNull())})"
    }

    /** Wayfinder's own closings since the last read: one line. */
    fun memOwnLine(g: MemLogRules.Group, tz: TimeZone, now: Long): String =
        "Wayfinder was closed by Android to free memory " + (if (g.count == 1) "" else "${g.count} times ") +
            memWhen(g.count, g.first, g.last, tz, now) + memShared(listOf(g)) + ", then started again"

    /** The other apps closed since the last read (Wayfinder's own are [memOwnLine]): one line. */
    fun memClosedLine(groups: List<MemLogRules.Group>, tz: TimeZone, now: Long): String {
        val gs = groups.filter { it.who != MemLogRules.Who.WAYFINDER }
        val count = gs.sumOf { it.count }
        val parts = gs.filter { it.who != MemLogRules.Who.OTHER }.map { "${memName(it)} ${memTimes(it.count)}" } +
            gs.filter { it.who == MemLogRules.Who.OTHER }.sumOf { it.count }.let { n -> if (n > 0) listOf(memOthers(n)) else emptyList() }
        val first = gs.minOfOrNull { it.first } ?: now
        val last = gs.maxOfOrNull { it.last } ?: now
        return "Android closed apps to free memory: ${parts.joinToString(", ")}, " + memWhen(count, first, last, tz, now) + memShared(gs)
    }

    /** The card's line: what was closed in the last 24 h (null: nothing). */
    fun memSummary(groups: List<MemLogRules.Group>): String? {
        if (groups.sumOf { it.count } == 0) return null
        val parts = groups.filter { it.who != MemLogRules.Who.OTHER }.map { "${memName(it)} ${memTimes(it.count)}" } +
            groups.filter { it.who == MemLogRules.Who.OTHER }.sumOf { it.count }.let { n -> if (n > 0) listOf(memOthers(n)) else emptyList() }
        return "Closed for memory in the last 24 h: " + parts.joinToString(", ")
    }

    /** One entry in the report: its time, who (a home or a game with its package), its size, lmkd's priority, why. */
    fun memEntryLine(e: MemLogRules.MemEntry, tz: TimeZone): String {
        val who = when (e.who) {
            MemLogRules.Who.WAYFINDER -> "Wayfinder"
            MemLogRules.Who.HOME -> "${e.name ?: e.pkg} (${e.pkg}, home app)"
            MemLogRules.Who.GAME -> "${e.name ?: e.pkg} (${e.pkg}, game)"
            MemLogRules.Who.OTHER -> "another app"
        }
        return "${stamp(e.at, tz, true)}  $who" + (e.rssKb?.let { ", ${(it + 512) / 1024} MB" } ?: "") +
            (e.adj?.let { ", adj $it" } ?: "") + ", " + memReason(e.kind, e.reason)
    }

    /** The report's section: the last 7 days, newest first ([entries] as stored), whether other apps could be read, and
     *  when it was last read ([readAt] 0: never). */
    fun memSection(entries: List<MemLogRules.MemEntry>, tz: TimeZone, rootOk: Boolean?, readAt: Long): List<String> {
        if (readAt <= 0L && entries.isEmpty()) return listOf("Memory not read yet")
        val out = ArrayList<String>()
        if (entries.isEmpty()) out += "Closed by Android for memory: nothing in the last 7 days"
        else {
            out += "Closed by Android for memory (last 7 days, newest first):"
            entries.sortedByDescending { it.at }.forEach { out += memEntryLine(it, tz) }
        }
        if (rootOk == false) out += "Other apps: not readable without system access"
        out += if (readAt > 0L) "Memory last read: ${stamp(readAt, tz, false)}" else "Memory not read yet"
        return out
    }
}

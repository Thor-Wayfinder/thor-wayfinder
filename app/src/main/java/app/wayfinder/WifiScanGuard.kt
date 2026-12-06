package app.wayfinder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/*
 * 1.5-beta4 (2026-12-05, design A): the Wi-Fi scanner guard.
 *
 * Android 13's Wi-Fi module (com.android.wifi 330400000, the Thor's factory one) has a parser bug: a Wi-Fi 7 Multi-Link
 * element with a zero-length sub-element (reachable from well-formed ones, it steps by Len instead of Len + 2) makes
 * InformationElementUtil$MultiLink.parseLinkInfoField loop forever on system_server's "WifiScanningService" thread
 * (upstream fix 3d55b4d2, Bug 271357024, never in the android13 AOSP branches). One core stays at 100 % until a restart;
 * plugged in to a computer, the Thor sat at 95 °C all night "asleep" (THOR_PLATFORM_NOTES, the WifiScanningService item).
 *
 * What Wayfinder does (nothing here can unstick the thread):
 *  - Watches the thread: ONE short root read of /proc per sample ([WifiScanRules.probe]), every [WifiScanRules.TICK_MS] on
 *    uptime (a Handler post: it never wakes the Thor, no wake lock, no alarm; it runs exactly when the CPU is awake, which is
 *    when a stuck thread can burn), and once at SCREEN_ON. A window that looks suspect brings the next sample closer
 *    ([WifiScanRules.FOLLOW_MS], [WifiScanRules.nextDelay]: a hang confirmed in under 2 min).
 *    Never WifiManager or `dumpsys wifi*` (the scanner lock is held).
 *  - Stuck twice in a row ([WifiScanWatch]): moves it to the little cores with `taskset` (affinity only: SCHED_IDLE, a cgroup
 *    freeze or SIGSTOP stall ART's suspend-all in system_server, see the platform notes), checks the move with one more read
 *    and re-applies it while stuck; one notification per episode with a Restart button (only when the user taps it). Quiet
 *    again: the cores back, the notice gone.
 *  - Writes what it did in the Sleep log.
 * The switch: Sleep & standby › Wi-Fi scanner guard (thor_sleep `wifi_guard`, on by default). Pure rules: [WifiScanRules],
 * [WifiScanWatch] (Beta4WifiGuardTest).
 */

/** The guard's numbers and its root commands. Pure (Beta4WifiGuardTest). */
internal object WifiScanRules {
    /** The process whose thread gets stuck (a debug build can point the guard at a dummy: [WifiScanGuard.targetProc]). */
    const val TARGET_PROC = "system_server"
    /** The thread's name as /proc shows it: "WifiScanningService" cut to 15 characters. */
    const val THREAD_COMM = "WifiScanningSer"
    /** How often it looks (uptime: never while the CPU is suspended). The help text says "every minute" (Beta4WifiGuardTest
     *  holds it to 60 s). Was 2 min until device pass 3: confirmed 5 min 20 s after the start, the Thor at 84.8 °C. */
    internal const val TICK_MS = 60_000L
    /** The next look after a suspect window ([Window.HOT], or [Window.STUCK] not confirmed yet), instead of [TICK_MS]: a hang
     *  is confirmed within about 2 min whatever its phase. The help text reads it. */
    internal const val FOLLOW_MS = 20_000L
    /** Suspect: the thread's CPU time is at least this share of a window. A normal WifiScanningService thread uses about 0
     *  (it waits for scan results; a parse takes milliseconds). */
    internal const val SUSPECT_PCT = 50
    /** The first look after the service starts (the root bridge is probed first). */
    internal const val START_MS = 20_000L
    /** A window shorter than this is not judged: the older sample stays. Just under [FOLLOW_MS]: a follow-up's root read can
     *  come back a few ms sooner than the one before it. */
    internal const val MIN_WINDOW_MS = 18_000L
    /** Stuck: the thread's CPU time is at least this share of the window. */
    internal const val BUSY_PCT = 90
    /** Quiet: below this share, a moved thread gets its cores back. */
    internal const val QUIET_PCT = 10
    /** Stuck windows in a row before it counts. */
    internal const val CONFIRM_WINDOWS = 2
    /** The most voluntary switches per minute a stuck thread may show. The loop itself never sleeps, but every suspend-all
     *  of system_server (a GC's flip, an ANR dump) blocks it once: the real hang showed about 5 a minute (390 in 85 min).
     *  A thread that works with waits shows hundreds a second. (review 2026-12-05: "unchanged" never confirmed the hang;
     *  device pass 2026-12-05: a dummy forcing a GC every 3 s showed 40 a minute, so 120 leaves room for a busy system).
     *  Scaled to the window: 40 in a 20 s follow-up window, where that dummy shows about 13. */
    internal const val VOL_PER_MIN = 120
    /** One clock tick of /proc's utime and stime (CLK_TCK 100 on the Thor). */
    internal const val TICK_UNIT_MS = 10L
    /** Where a stuck thread goes: cpus 0-2, the little cluster (one little core at its top speed: ~55 °C, not 95). */
    internal const val PARK_MASK = "7"
    /** Every core again (the Thor has 8). */
    internal const val FREE_MASK = "ff"
    /** The Restart button: `reboot` if no shutdown started this long after `svc power reboot`. */
    internal const val RESTART_FALLBACK_MS = 20_000L
    /** ... and the notice back if the Thor is still up this long after that. */
    internal const val RESTART_GIVEUP_MS = 40_000L
    /** Realtime minus uptime below this: the Thor never suspended since boot (the thread's CPU time is then wall time too). */
    internal const val SUSPEND_SLACK_MS = 5_000L
    /** pservice drops a longer command silently (THOR_PLATFORM_NOTES section 1). */
    internal const val PROBE_MAX = 300

    /** One line: "pid tid state utime stime voluntary_switches cpus_allowed_list". No `sleep`, reads /proc only. */
    fun probe(proc: String = TARGET_PROC): String =
        "P=\$(pidof $proc);T=\$(grep -l $THREAD_COMM /proc/\$P/task/*/comm|cut -d/ -f5);" +
            "echo \$P \$T \$(cut -d' ' -f3,14,15 /proc/\$P/task/\$T/stat) " +
            "\$(grep -m1 ^vol /proc/\$P/task/\$T/status|cut -f2) \$(grep Cpus_allowed_l /proc/\$P/task/\$T/status|cut -f2)"

    /** One read of the thread; [atMs] = uptime when it was read (the windows), [realMs] = elapsed realtime then (the clock:
     *  it goes on while the Thor is suspended). */
    data class Sample(val pid: Int, val tid: Int, val state: Char, val cpuTicks: Long, val vol: Long, val cpus: String, val atMs: Long,
                      val realMs: Long = atMs)

    private val CPUS = Regex("[0-9][0-9,-]*")

    /** The probe's line, or null (no process, no thread, two of either, a failed read). */
    fun parse(line: String?, atMs: Long, realMs: Long = atMs): Sample? {
        val t = line?.trim()?.takeIf { it.isNotEmpty() }?.split(Regex("\\s+")) ?: return null
        if (t.size != 7) return null
        val pid = t[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val tid = t[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val state = t[2].singleOrNull()?.takeIf { it.isLetter() } ?: return null
        val ut = t[3].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val st = t[4].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val vol = t[5].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val cpus = t[6].takeIf { CPUS.matches(it) } ?: return null
        return Sample(pid, tid, state, ut + st, vol, cpus, atMs, realMs)
    }

    enum class Window {
        /** No earlier sample of this thread (a first read, another pid or tid, a counter that went back). */
        NEW,
        /** Too short to judge ([MIN_WINDOW_MS]): the earlier sample stays. */
        SHORT,
        /** At least [BUSY_PCT] of the window on the CPU, running, and it hardly ever slept (at most [VOL_PER_MIN]). */
        STUCK,
        /** Not stuck, but at least [SUSPECT_PCT] on the CPU: suspect, looked at again after [FOLLOW_MS]. */
        HOT,
        /** In between. */
        BUSY,
        /** Below [QUIET_PCT] of the window. */
        QUIET,
    }

    /** The window from [prev] to [now]. */
    fun window(prev: Sample?, now: Sample, minWindowMs: Long = MIN_WINDOW_MS): Window {
        if (prev == null || prev.pid != now.pid || prev.tid != now.tid) return Window.NEW
        val dt = now.atMs - prev.atMs
        if (dt < minWindowMs) return Window.SHORT
        val cpuMs = (now.cpuTicks - prev.cpuTicks) * TICK_UNIT_MS
        val dVol = now.vol - prev.vol
        if (cpuMs < 0 || dVol < 0) return Window.NEW
        return when {
            cpuMs * 100 >= BUSY_PCT * dt && now.state == 'R' && dVol * 60_000 <= VOL_PER_MIN * dt -> Window.STUCK
            cpuMs * 100 >= SUSPECT_PCT * dt -> Window.HOT
            cpuMs * 100 < QUIET_PCT * dt -> Window.QUIET
            else -> Window.BUSY
        }
    }

    /** The shortest window judged for a tick of [tickMs] (the debug tick can be shorter than [MIN_WINDOW_MS]). */
    fun minWindow(tickMs: Long): Long = minOf(MIN_WINDOW_MS, tickMs / 2)

    /** When to look next after the last window judged ([w], never SHORT): [FOLLOW_MS] while it is suspect (HOT, or STUCK) and
     *  no episode is [confirmed] yet; else [tickMs] (an episode goes back to the tick: each tick re-checks the move).
     *  [retry]: the last line was unreadable (the first in a row): [FOLLOW_MS] too, one quick look again. */
    fun nextDelay(w: Window?, confirmed: Boolean, tickMs: Long = TICK_MS, retry: Boolean = false): Long =
        if (retry || (!confirmed && (w == Window.STUCK || w == Window.HOT))) minOf(FOLLOW_MS, tickMs) else tickMs

    /** When it got stuck (realtime): the start of the run's first stuck window, or earlier when the thread's own CPU time says
     *  so (stuck before the guard looked), but only if the Thor never suspended since boot (CPU time is uptime). Never < 0. */
    fun since(runFromRealMs: Long, now: Sample): Long {
        val neverSuspended = now.realMs - now.atMs <= SUSPEND_SLACK_MS
        val byCpu = if (neverSuspended) now.realMs - now.cpuTicks * TICK_UNIT_MS else Long.MAX_VALUE
        return minOf(runFromRealMs, byCpu).coerceAtLeast(0)
    }

    /** [mask] (hex) as the kernel's Cpus_allowed_list writes it: "7" → "0-2", "1" → "0", "ff" → "0-7", "5" → "0,2". */
    fun cpuList(mask: String): String {
        val m = mask.toLongOrNull(16) ?: return ""
        val cpus = (0 until 64).filter { (m shr it) and 1L == 1L }
        val out = ArrayList<String>()
        var i = 0
        while (i < cpus.size) {
            var j = i
            while (j + 1 < cpus.size && cpus[j + 1] == cpus[j] + 1) j++
            out += if (j == i) "${cpus[i]}" else "${cpus[i]}-${cpus[j]}"
            i = j + 1
        }
        return out.joinToString(",")
    }

    /** Pins [tid] of [pid] to [mask], only while that thread is still that process's (a tid can be reused). */
    fun pin(pid: Int, tid: Int, mask: String): String = "[ -d /proc/$pid/task/$tid ] && taskset -p $mask $tid >/dev/null 2>&1"

    /** The root command an act runs (null: none). Park → [mask], Unpark → [FREE_MASK]. */
    fun command(act: WifiScanWatch.Act, mask: String): String? = when (act) {
        is WifiScanWatch.Act.Park -> pin(act.pid, act.tid, mask)
        is WifiScanWatch.Act.Unpark -> pin(act.pid, act.tid, FREE_MASK)
        else -> null
    }

    /** The Restart button's first step, in the background: pservice returns at once (its stdout closed). */
    const val RESTART = "(svc power reboot >/dev/null 2>&1 &)"
    /** Its fallback after [RESTART_FALLBACK_MS], only if no shutdown started: Android sets sys.shutdown.requested as its
     *  shutdown begins, which can take ~30 s (a plain `reboot` then would cut it short). */
    const val REBOOT = "getprop sys.shutdown.requested | grep -q . || reboot"

    // ── debug builds: the device test's dummy (the release reads none of this: WifiScanGuard gates it on BuildConfig.DEBUG) ──
    /** A process name for the probe: letters, digits and `_ . : -`, 1 to 32 characters (it goes into a shell line). */
    fun cleanProc(s: String?): String? = s?.trim()?.takeIf { Regex("[A-Za-z0-9_.:-]{1,32}").matches(it) }
    /** A tick in seconds, 10 to 3600, as milliseconds. */
    fun cleanTick(s: String?): Long? = s?.trim()?.toLongOrNull()?.takeIf { it in 10..3600 }?.times(1000)
    /** A cpu mask, hex, 1 to ff. */
    fun cleanMask(s: String?): String? = s?.trim()?.lowercase()?.takeIf { Regex("[0-9a-f]{1,2}").matches(it) && it.toInt(16) in 1..0xff }
}

/** The guard's memory of one thread: windows judged in a row, the episode (stuck, moved, the notice). Pure: plain values in,
 *  what to do out (Beta4WifiGuardTest). Main thread. */
internal class WifiScanWatch(private val confirm: Int = WifiScanRules.CONFIRM_WINDOWS) {
    sealed class Act {
        /** Log "stuck since about …" ([sinceMs]: elapsed realtime). */
        data class Stuck(val sinceMs: Long) : Act()
        /** Move it to the little cores (the engine then reads it again: [checked]). */
        data class Park(val pid: Int, val tid: Int) : Act()
        /** Log "moved it to a small core" (seen in Cpus_allowed_list). */
        object Parked : Act()
        /** Log "couldn't move it" (once per episode). */
        object ParkFailed : Act()
        /** Post the notice (or update its text): [moved] = the "slowed it down" text. */
        data class Notice(val moved: Boolean) : Act()
        data class Unpark(val pid: Int, val tid: Int) : Act()
        object Cancel : Act()
        /** Log "back to normal". */
        object Normal : Act()
    }

    /** A confirmed episode: the thread it is about, and when it started (elapsed realtime). */
    data class Episode(val pid: Int, val tid: Int, val sinceMs: Long)

    var prev: WifiScanRules.Sample? = null
        private set
    var run = 0
        private set
    var episode: Episode? = null
        private set
    /** This episode's thread was seen on the little cores at least once. */
    var moved = false
        private set
    /** The notice this episode shows: null none yet, true the "slowed it down" text, false the plain one. */
    var noticeMoved: Boolean? = null
        private set
    private var failSaid = false
    /** Where the first stuck window of this run began (elapsed realtime). */
    private var runFrom = 0L
    var last: WifiScanRules.Window? = null
        private set
    /** The last window judged (never SHORT: a short one leaves it), what [nextDelay] goes by. */
    var judged: WifiScanRules.Window? = null
        private set
    /** Unreadable lines in a row. */
    var missed = 0
        private set

    private fun startEpisode(e: Episode?) { episode = e; moved = false; noticeMoved = null; failSaid = false }

    /** When to look next ([WifiScanRules.nextDelay]): sooner while the last window was suspect and nothing is confirmed, and
     *  once after an unreadable line. */
    fun nextDelay(tickMs: Long = WifiScanRules.TICK_MS): Long = WifiScanRules.nextDelay(judged, episode != null, tickMs, missed == 1)

    /** One sample ([now] null: an unreadable line); [parkedCpus] = the list a moved thread shows ([WifiScanRules.cpuList]). */
    fun step(now: WifiScanRules.Sample?, parkedCpus: String, minWindowMs: Long = WifiScanRules.MIN_WINDOW_MS): List<Act> {
        if (now == null) {
            // one unreadable line is skipped (a review finding: a reset cost up to 140 s): the windows stay
            // contiguous, the next good read is judged from the sample before it, and comes 20 s later ([nextDelay]). Two in
            // a row: start over. An episode stays either way.
            missed++; last = null
            if (missed >= 2) { prev = null; run = 0; judged = null }
            return emptyList()
        }
        missed = 0
        val ep = episode
        if (ep != null && (now.pid != ep.pid || now.tid != ep.tid)) {
            // the thread it was about is gone (system_server restarted, the Thor rebooted its Wi-Fi): over
            startEpisode(null); prev = now; run = 0; last = WifiScanRules.Window.NEW; judged = last
            return listOf(Act.Cancel, Act.Normal)
        }
        val w = WifiScanRules.window(prev, now, minWindowMs)
        last = w
        if (w == WifiScanRules.Window.SHORT) return emptyList()
        judged = w
        val from = prev?.realMs ?: now.realMs
        prev = now
        if (w == WifiScanRules.Window.NEW) { run = 0; return emptyList() }
        if (w == WifiScanRules.Window.STUCK) {
            if (run == 0) runFrom = from
            run++
            if (ep == null && run >= confirm) {
                val since = WifiScanRules.since(runFrom, now)
                startEpisode(Episode(now.pid, now.tid, since))
                // the log and the notice wait for the read that shows the move (or not): [checked]
                return listOf(Act.Stuck(since), Act.Park(now.pid, now.tid))
            }
        } else run = 0
        if (ep == null) return emptyList()
        if (w == WifiScanRules.Window.QUIET) {
            startEpisode(null)
            return listOf(Act.Unpark(now.pid, now.tid), Act.Cancel, Act.Normal)
        }
        // still in it: not on the little cores (a cpuset move resets it, or the move failed) → again; else what the read says
        return if (now.cpus != parkedCpus) listOf(Act.Park(now.pid, now.tid)) else verdict(true)
    }

    /** The read right after a move ([now] null or another thread: nothing; [step] goes on). */
    fun checked(now: WifiScanRules.Sample?, parkedCpus: String): List<Act> {
        val ep = episode ?: return emptyList()
        if (now == null || now.pid != ep.pid || now.tid != ep.tid) return emptyList()
        return verdict(now.cpus == parkedCpus)
    }

    private fun verdict(onLittle: Boolean): List<Act> {
        val acts = ArrayList<Act>()
        if (onLittle) {
            if (!moved) { moved = true; acts += Act.Parked }
            if (noticeMoved != true) { noticeMoved = true; acts += Act.Notice(true) }
        } else {
            if (!failSaid) { failSaid = true; acts += Act.ParkFailed }
            if (noticeMoved == null) { noticeMoved = false; acts += Act.Notice(false) }
        }
        return acts
    }

    /** The switch went off (or the service went): the cores back and the notice gone, nothing remembered. */
    fun stop(): List<Act> {
        val ep = episode
        startEpisode(null); prev = null; run = 0; last = null; judged = null; missed = 0
        return if (ep == null) emptyList() else listOf(Act.Unpark(ep.pid, ep.tid), Act.Cancel)
    }
}

/** The notification's words (translated at post time). */
object WifiGuardWords {
    const val CHANNEL = "Alerts"
    const val TITLE = "Android's Wi-Fi scanner is stuck"
    const val TEXT = "An Android bug keeps one core busy. Wayfinder slowed it down. Restart the Thor to fix it."
    /** When the move to a small core didn't take. */
    const val TEXT_UNMOVED = "An Android bug keeps one core busy. Restart the Thor to fix it."
    const val RESTART = "Restart"
}

/** The engine: ticks, the root read off the main thread, the results applied on the main thread ([apply]). */
object WifiScanGuard {
    private const val TAG = "ThorWifiGuard"
    const val CHANNEL_ID = "wayfinder_alerts"
    const val NOTIF_ID = 7302
    private const val ACTION_RESTART = "app.wayfinder.WIFI_GUARD_RESTART"
    private const val EXTRA_TOKEN = "token"
    private const val SILENT_GROUP = "wayfinder_silent"

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    /** Every root call of the guard but the Restart, one at a time, never on the main thread. */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "WifiScanGuard").apply { isDaemon = true } }
    private val busy = AtomicBoolean(false)
    private val watch = WifiScanWatch()
    private var started = false
    /** This process's key for the Restart: only our own (immutable) PendingIntent carries it (before Android 13 a runtime
     *  receiver is exported whatever its flag says). */
    private val token = java.util.UUID.randomUUID().toString()

    fun start(ctx: Context) {
        if (started) return
        app = ctx.applicationContext
        SleepSettings.init(app)
        // a notice left by an earlier process: its Restart carries an old key (a stuck thread is found again in ~2 min)
        runCatching { app.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) }
        runCatching { app.registerReceiver(restartReceiver, IntentFilter(ACTION_RESTART), Context.RECEIVER_NOT_EXPORTED) }
        SleepSettings.listen(prefsListener)
        started = true
        dueAt = SystemClock.uptimeMillis() + WifiScanRules.START_MS
        main.postDelayed(tick, WifiScanRules.START_MS)
    }

    /** The service went (onDestroy, "Turn Wayfinder off"): no more looks, a moved thread gets its cores back, the notice and
     *  its Restart go. [start] arms it again. */
    fun stop() {
        if (!started) return
        started = false
        main.removeCallbacks(tick)
        runCatching { app.unregisterReceiver(restartReceiver) }
        SleepSettings.unlisten(prefsListener)
        act(watch.stop(), parkMask())
    }

    /** SCREEN_ON: one more sample (judged against the last tick's). */
    fun onScreenOn() { if (started) sample() }

    /** Every [tickMs] of uptime, screen on or off: a Handler post never wakes the CPU (no wake lock, no alarm). A suspect
     *  window brings the next run closer ([apply]). */
    private val tick: Runnable = object : Runnable {
        override fun run() {
            sample()
            val d = tickMs()
            dueAt = SystemClock.uptimeMillis() + d
            main.postDelayed(this, d)
        }
    }
    /** When the pending [tick] runs (uptime): a follow-up only ever brings it closer (a screen-on read never pushes it back). */
    private var dueAt = 0L

    private fun sample() {
        if (!started || !SleepSettings.wifiGuard || !PServiceBridge.cachedAvailable() || !busy.compareAndSet(false, true)) return
        val cmd = WifiScanRules.probe(targetProc())
        val mask = parkMask()
        val every = tickMs()
        val minWindow = WifiScanRules.minWindow(every)
        try {
            worker.execute {
                try {
                    val line = PServiceBridge.exec(cmd)
                    val at = SystemClock.uptimeMillis(); val real = SystemClock.elapsedRealtime()
                    main.post { apply(line, at, real, mask, minWindow, every) }
                } finally { busy.set(false) }
            }
        } catch (t: Throwable) { busy.set(false) }
    }

    /** Main thread: the one place results act. */
    private fun apply(line: String?, at: Long, real: Long, mask: String, minWindow: Long, every: Long) {
        if (!started || !SleepSettings.wifiGuard) return
        val s = WifiScanRules.parse(line, at, real)
        val before = watch.prev
        val acts = watch.step(s, WifiScanRules.cpuList(mask), minWindow)
        // suspect and not confirmed: the next look FOLLOW_MS from now if that is sooner than the pending one (still uptime,
        // no wake)
        val next = watch.nextDelay(every)
        val now = SystemClock.uptimeMillis()
        if (next < every && now + next < dueAt) { main.removeCallbacks(tick); main.postDelayed(tick, next); dueAt = now + next }
        if (BuildConfig.DEBUG) {
            // dvol of one thread only (CHECK3: a target change subtracted two threads' counters on a NEW line)
            val dvol = if (s != null && before != null && s.pid == before.pid && s.tid == before.tid) "${s.vol - before.vol}" else "-"
            // next = the pending look, as posted (a sooner one pending stays: a review finding, the logged rule could differ)
            Log.d(TAG, "sample ${line?.trim()} -> ${watch.last} dvol=$dvol " +
                "run=${watch.run} episode=${watch.episode != null} moved=${watch.moved} next=${(dueAt - now + 500) / 1000}s $acts")
        }
        act(acts, mask)
    }

    /** Main thread: the read right after a move. */
    private fun applyCheck(line: String?, at: Long, real: Long, mask: String) {
        if (!started || !SleepSettings.wifiGuard) return
        val acts = watch.checked(WifiScanRules.parse(line, at, real), WifiScanRules.cpuList(mask))
        if (BuildConfig.DEBUG) Log.d(TAG, "after the move ${line?.trim()} -> $acts")
        act(acts, mask)
    }

    private fun act(acts: List<WifiScanWatch.Act>, mask: String) {
        for (a in acts) when (a) {
            is WifiScanWatch.Act.Stuck -> SleepEngine.log("Wi-Fi scanner stuck (Android bug) since about ${clock(a.sinceMs)}")
            is WifiScanWatch.Act.Park -> {
                val cmd = WifiScanRules.command(a, mask) ?: continue
                val probe = WifiScanRules.probe(targetProc())
                worker.execute {
                    PServiceBridge.exec(cmd)
                    val line = PServiceBridge.exec(probe)         // the move, seen in Cpus_allowed_list (or not)
                    val at = SystemClock.uptimeMillis(); val real = SystemClock.elapsedRealtime()
                    main.post { applyCheck(line, at, real, mask) }
                }
            }
            WifiScanWatch.Act.Parked -> SleepEngine.log("Moved it to a small core so the Thor stays cool")
            WifiScanWatch.Act.ParkFailed -> SleepEngine.log("Couldn't move it to a small core")
            is WifiScanWatch.Act.Notice -> notice(a.moved)
            is WifiScanWatch.Act.Unpark -> {
                val cmd = WifiScanRules.command(a, mask) ?: continue
                worker.execute { PServiceBridge.exec(cmd) }
            }
            WifiScanWatch.Act.Cancel -> runCatching { app.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) }
            WifiScanWatch.Act.Normal -> SleepEngine.log("Wi-Fi scanner back to normal")
        }
    }

    /** An elapsed realtime as the clock read then: "HH:mm" (realtime goes on while the Thor is suspended). */
    private fun clock(realMs: Long): String {
        val wall = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - realMs)
        return java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(wall))
    }

    /** The switch: off → the cores back and the notice gone at once; on → a first look now. Held here, strongly. */
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key != "wifi_guard") return@OnSharedPreferenceChangeListener
        main.post {
            if (!started) return@post
            if (!SleepSettings.wifiGuard) {
                val acts = watch.stop()
                if (acts.isNotEmpty()) Log.i(TAG, "switched off: the scanner thread gets its cores back")
                act(acts, parkMask())
            } else sample()
        }
    }

    // ── the notification ─────────────────────────────────────────────
    private fun notice(moved: Boolean) = runCatching {
        val nm = app.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, L10n.t(WifiGuardWords.CHANNEL), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null); enableVibration(false)        // silent: it must not wake anyone (or the screens)
            })
        val restart = PendingIntent.getBroadcast(app, 8, Intent(ACTION_RESTART).setPackage(app.packageName).putExtra(EXTRA_TOKEN, token),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = L10n.t(if (moved) WifiGuardWords.TEXT else WifiGuardWords.TEXT_UNMOVED)
        val b = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(L10n.t(WifiGuardWords.TITLE))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, L10n.t(WifiGuardWords.RESTART), restart).build())
        // silent: a lone child of a group that alerts only for its (absent) summary: no heads-up, no pulse on a dark screen
        b.setGroup(SILENT_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        nm.notify(NOTIF_ID, b.build())
    }.onFailure { Log.w(TAG, "notice: ${it.message}") }

    /** The notice's Restart (only our own PendingIntent: it carries [token]; and only while the episode lasts). A graceful
     *  restart first (apps get the shutdown broadcast), a plain one if no shutdown began [WifiScanRules.RESTART_FALLBACK_MS]
     *  later, and the notice back (and a log line) if the Thor is still up [WifiScanRules.RESTART_GIVEUP_MS] after that. */
    private val restartReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action != ACTION_RESTART || i.getStringExtra(EXTRA_TOKEN) != token || watch.episode == null) return
            runCatching { app.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) }
            SleepEngine.log("Restarting the Thor")
            Thread {
                PServiceBridge.exec(WifiScanRules.RESTART)
                Thread.sleep(WifiScanRules.RESTART_FALLBACK_MS)
                Log.w(TAG, "still up: plain reboot unless a shutdown began")
                PServiceBridge.exec(WifiScanRules.REBOOT)
                Thread.sleep(WifiScanRules.RESTART_GIVEUP_MS)
                main.post {
                    SleepEngine.log("The Thor didn't restart")
                    if (started && watch.episode != null) notice(watch.noticeMoved ?: watch.moved)
                }
            }.apply { isDaemon = true }.start()
        }
    }

    // ── debug builds only: the device test points the guard at a dummy process ──
    /** The probe's process: [WifiScanRules.TARGET_PROC]; a debug build reads `debug.wayfinder.wfg_proc` first. Each reader is
     *  behind BuildConfig.DEBUG at its call too, so a release (R8) holds neither the property names nor the reads. Set from
     *  adb on a debug build: `adb shell setprop debug.wayfinder.wfg_proc <name>` (debug.* is settable from adb shell); an
     *  empty value (`setprop … ""`) is the default again. */
    internal fun targetProc(): String =
        (if (BuildConfig.DEBUG) debugProp("debug.wayfinder.wfg_proc")?.let { WifiScanRules.cleanProc(it) } else null) ?: WifiScanRules.TARGET_PROC
    private fun tickMs(): Long =
        (if (BuildConfig.DEBUG) debugProp("debug.wayfinder.wfg_tick")?.let { WifiScanRules.cleanTick(it) } else null) ?: WifiScanRules.TICK_MS
    private fun parkMask(): String =
        (if (BuildConfig.DEBUG) debugProp("debug.wayfinder.wfg_mask")?.let { WifiScanRules.cleanMask(it) } else null) ?: WifiScanRules.PARK_MASK

    /** A system property, in debug builds only (a release reads nothing: null). */
    private fun debugProp(name: String): String? {
        if (!BuildConfig.DEBUG) return null
        return runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as String
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}

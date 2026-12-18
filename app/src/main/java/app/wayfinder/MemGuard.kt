package app.wayfinder

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import java.util.concurrent.Executors

/**
 * 1.5.1 (ram-g): the Gentler memory killer (Help & status, `help:memguard`, OFF by default). The rules, the editor and the
 * scripts are in MemGuardRules.kt (pure); this is the runtime:
 *  - [set]: the switch. On: wait for the boot delay and a quiet moment ([MemGuardRules.quiet]), then [apply]. Off: [revert]
 *    at once (the user is in the Hub, no game is loading).
 *  - [start] (the service's start): reads the real state (init's /proc/1/mountinfo and the marker) so the card never says
 *    on without our bind mounted and checked, nor off while it is there ([MemGuardRules.atStart]).
 *  - [apply]: the stock file copied and edited ([PerfConfigEdit]), the marker APPLYING written to disk, a fresh copy on
 *    /dev bound over the file, the perf HAL restarted, lmkd told to read again, then checked (the file as the HAL reads it
 *    is ours, the HAL and lmkd run, the mount is ours); any failure reverts. The marker turns STABLE after
 *    [MemGuardRules.STABLE_MS] of uptime; a boot that finds it still APPLYING turns the switch off and says so (1.5.1
 *    (final review): only until an apply reached STABLE after the user turned it on, `K_TESTED`).
 *  - [stop]: timers only. Never a revert: a Wayfinder kill or update must not change the Thor's system.
 * Every root call is short and on [worker]; the waits are here (never a long script holding pservice's one lane).
 * Its own preferences file [FILE], never in a backup: a restore never turns a system change on.
 */
object MemGuard {
    private const val TAG = "ThorMemGuard"
    const val FILE = "thor_memguard"
    private const val K_ON = "on"
    private const val K_PHASE = "phase"
    private const val K_BOOT = "boot"
    private const val K_AT = "at_uptime"
    private const val K_VERIFIED = "verified"
    private const val K_NOTE = "note"
    private const val K_APPLIES_BOOT = "applies_boot"
    private const val K_APPLIES_N = "applies_n"
    /** 1.5.1 (ram-g, offer): the one-time notification was posted, or the switch was turned (answered): never again. */
    private const val K_OFFERED = "offered"
    /** 1.5.1 (final review): an apply reached STABLE since the user last turned the switch on (cleared only by that turn-on):
     *  the crash guard is armed only before then ([MemGuardRules.atStart]). */
    private const val K_TESTED = "tested"
    const val OFFER_ID = 7303
    /** init's word for a service that runs. */
    private const val RUNNING = "running"

    /** Bumped on each change (main thread): the card draws again. */
    val version = mutableIntStateOf(0)
    @Volatile internal var state = MemGuardRules.State.OFF
        private set
    /** Android's memory kills of Wayfinder this week (null: not read yet). */
    @Volatile var lowMemKillsWeek: Int? = null
        private set

    @Volatile private var app: Context? = null
    @Volatile private var prefs: SharedPreferences? = null
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "MemGuard").apply { isDaemon = true } }
    @Volatile private var started = false
    @Volatile private var lastTopChange = SystemClock.uptimeMillis()
    /** What waits for a quiet moment (null: nothing). */
    @Volatile private var pending: Pending? = null
    private enum class Pending { APPLY, REVERT }
    private var rootTries = 0
    /** 1.5.1 (review): retries of the stable mark after no mount read ([MemGuardRules.stableRetryMs]). */
    @Volatile private var stableTries = 0

    /** The switch (the user's wish). */
    fun wanted(ctx: Context): Boolean { init(ctx); return wantedNow }
    val wantedNow: Boolean get() = prefs?.getBoolean(K_ON, false) == true

    /** The prefs and the week's count, once (the card can be drawn before the service starts). */
    fun init(ctx: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            app = ctx.applicationContext
            prefs = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            if (!wantedNow && prefs?.getBoolean(K_NOTE, false) == true) state = MemGuardRules.State.CRASH_OFF
        }
        worker.execute { countKills() }
    }

    private fun bump() = main.post { version.intValue++ }
    private fun show(s: MemGuardRules.State) { state = s; bump() }
    private fun ctx(): Context? = app

    // ── the service ──

    fun start(ctx: Context) {
        if (started) return
        init(ctx)
        started = true
        rootTries = 0
        stableTries = 0
        lastTopChange = SystemClock.uptimeMillis()
        worker.execute { atStart() }
    }

    /** Timers only: the bind (if any) stays, as does the marker ([atStart] reads both next time). */
    fun stop() {
        started = false
        pending = null
        main.removeCallbacks(quietTick); main.removeCallbacks(stableTick); main.removeCallbacks(retryStart)
    }

    /** The apps on the screens may have changed (FAS): a quiet moment starts over when they did ([apps]: what is on the
     *  screens, null = a swap, always a change). Device pass 2026-12-13: called every 2 s (checkIdle's backstop), a bare
     *  reset never let the quiet moment come. */
    @Volatile private var lastApps: String? = null
    fun topChanged(apps: String?) {
        if (!MemGuardRules.appsChanged(lastApps, apps)) return
        lastApps = apps; lastTopChange = SystemClock.uptimeMillis()
    }

    /** The screen came on: a waiting switch looks for its quiet moment now (the next look, not 30 s later). */
    fun onScreenOn() {
        if (!started || pending == null) return
        main.removeCallbacks(quietTick); main.postDelayed(quietTick, 1_000)
    }

    private val retryStart = Runnable { if (started) worker.execute { atStart() } }
    private val quietTick = Runnable { if (started && pending != null) worker.execute { checkQuiet() } }
    private val stableTick = Runnable { if (started) worker.execute { markStable() } }

    /** Worker: what is on the file now, against the marker. */
    private fun atStart() {
        if (!started) return
        val c = ctx() ?: return
        if (!PServiceBridge.isAvailable()) {
            show(if (wantedNow) MemGuardRules.State.NO_ROOT else idle())
            if (++rootTries < MemGuardRules.ROOT_TRIES) main.postDelayed(retryStart, MemGuardRules.ROOT_RETRY_MS)
            return
        }
        val mount = readMount(c) ?: run { show(if (wantedNow) MemGuardRules.State.NO_ROOT else idle()); return }
        val m = marker()
        val boot = bootCount(c)
        val s = MemGuardRules.atStart(wantedNow, m, boot, SystemClock.uptimeMillis(), mount, tested = prefs?.getBoolean(K_TESTED, false) == true)
        Log.i(TAG, "start: $mount, marker $m, boot $boot -> $s")
        when (s) {
            MemGuardRules.Start.TurnOffCrashed -> {
                edit { putBoolean(K_ON, false).putBoolean(K_NOTE, true) }
                writeMarker(MemGuardRules.Marker())
                ScreenLog.memGuardCrashOff()
                show(MemGuardRules.State.CRASH_OFF)
            }
            MemGuardRules.Start.Finish -> {
                // ours is mounted but unchecked: the HAL restart, lmkd and the check again (an APPLYING marker keeps its time)
                show(MemGuardRules.State.WORKING)
                val base = if (m.phase == MemGuardRules.Phase.APPLYING) m.copy(verified = false)
                    else MemGuardRules.Marker(MemGuardRules.Phase.APPLYING, boot, SystemClock.uptimeMillis(), verified = false)
                writeMarker(base)
                finishApply(c, base)
            }
            is MemGuardRules.Start.ResumeStable -> {
                show(MemGuardRules.State.ON)
                stableTries = 0   // 1.5.1 (review): atStart can run again in one service run; the stable mark gets fresh retries
                if (m.phase == MemGuardRules.Phase.APPLYING) {
                    if (s.remainingMs <= 0) markStable() else main.postDelayed(stableTick, s.remainingMs)
                } else if (wantedNow) edit { putBoolean(K_TESTED, true) }   // 1.5.1 (final review): already STABLE, tested
            }
            MemGuardRules.Start.FinishRevert -> revertAfterUnmount(c, failed = false)
            MemGuardRules.Start.Revert -> {
                if (!wantedNow) ScreenLog.memGuardSwitchOff()
                waitQuiet(Pending.REVERT)
            }
            MemGuardRules.Start.ApplyLater -> {
                if (m.phase != MemGuardRules.Phase.NONE && MemGuardRules.otherBoot(m, boot, SystemClock.uptimeMillis())) ScreenLog.memGuardAfterRestart()
                waitQuiet(Pending.APPLY)
            }
            is MemGuardRules.Start.Blocked -> blocked(s.state)
            MemGuardRules.Start.Idle -> {
                if (m.phase != MemGuardRules.Phase.NONE && mount == LmkMount.State.NONE) writeMarker(MemGuardRules.Marker())
                show(idle())
            }
        }
    }

    /** Off and nothing going on: the crash note if one is pending, else plain off. */
    private fun idle(): MemGuardRules.State =
        if (prefs?.getBoolean(K_NOTE, false) == true) MemGuardRules.State.CRASH_OFF else MemGuardRules.State.OFF

    private fun blocked(s: LmkMount.State) {
        ScreenLog.memGuardBlocked(s.name.lowercase())
        show(if (s == LmkMount.State.DELETED) MemGuardRules.State.BLOCKED_DELETED else MemGuardRules.State.BLOCKED_OTHER)
    }

    // ── the switch ──

    fun set(ctx: Context, on: Boolean) {
        init(ctx)
        // 1.5.1 (offer): answered. 1.5.1 (final review): the user's turn-on (only it) arms the crash guard again, in the same commit
        edit { putBoolean(K_ON, on).putBoolean(K_NOTE, false).putBoolean(K_OFFERED, true).also { if (on) it.putBoolean(K_TESTED, false) } }
        runCatching { ctx.getSystemService(android.app.NotificationManager::class.java).cancel(OFFER_ID) }
        bump()
        worker.execute {
            val c = ctx() ?: return@execute
            pending = null
            main.removeCallbacks(quietTick)
            if (!PServiceBridge.isAvailable()) { show(if (on) MemGuardRules.State.NO_ROOT else MemGuardRules.State.OFF); return@execute }
            val mount = readMount(c) ?: run { show(if (on) MemGuardRules.State.NO_ROOT else MemGuardRules.State.OFF); return@execute }
            if (on) when (mount) {
                // 1.5.1 (ram-g, review): ours is there (a revert was waiting): decided from the marker as at the start, so
                // an unchecked bind is finished and checked first (never "On" unchecked, as in checkQuiet)
                LmkMount.State.OURS -> if (started) atStart() else show(MemGuardRules.State.ON)
                LmkMount.State.NONE -> { ScreenLog.memGuardWaits(); waitQuiet(Pending.APPLY) }
                else -> blocked(mount)
            } else when (mount) {
                LmkMount.State.OURS -> revert(c, failed = false, halTouched = true)
                else -> {
                    if (marker().phase != MemGuardRules.Phase.NONE) writeMarker(MemGuardRules.Marker())
                    show(MemGuardRules.State.OFF)
                }
            }
        }
    }

    // ── the quiet moment ──

    /** Worker: [what] waits for the boot delay (an apply) and a quiet moment, looked at every [MemGuardRules.QUIET_RECHECK_MS]. */
    private fun waitQuiet(what: Pending) {
        pending = what
        if (what == Pending.APPLY) show(if (MemGuardRules.bootReady(SystemClock.elapsedRealtime())) MemGuardRules.State.WAITING_QUIET else MemGuardRules.State.WAITING_BOOT)
        else show(MemGuardRules.State.REVERTING)      // still mounted: never "Off" before it is off
        main.removeCallbacks(quietTick)
        main.postDelayed(quietTick, MemGuardRules.QUIET_RECHECK_MS)
    }

    private fun again(delay: Long = MemGuardRules.QUIET_RECHECK_MS) { main.removeCallbacks(quietTick); main.postDelayed(quietTick, delay) }

    private fun checkQuiet() {
        val what = pending ?: return
        val c = ctx() ?: return
        if (what == Pending.APPLY && !wantedNow) { pending = null; return }
        // turned on again meanwhile: decided again from what is mounted (never "On" unchecked)
        if (what == Pending.REVERT && wantedNow) { pending = null; atStart(); return }
        if (what == Pending.APPLY) {
            val left = MemGuardRules.BOOT_DELAY_MS - SystemClock.elapsedRealtime()
            if (left > 0) { show(MemGuardRules.State.WAITING_BOOT); again(minOf(left + 1_000, MemGuardRules.BOOT_DELAY_MS)); return }
            if (state == MemGuardRules.State.WAITING_BOOT) show(MemGuardRules.State.WAITING_QUIET)
        }
        val screenOn = runCatching { c.getSystemService(PowerManager::class.java).isInteractive }.getOrDefault(false)
        val psi = if (screenOn) MemGuardRules.parsePsi(PServiceBridge.exec(MemGuardRules.PSI)?.trim()) else null
        val since = SystemClock.uptimeMillis() - lastTopChange
        if (!MemGuardRules.quiet(screenOn, since, psi)) { again(); return }
        pending = null
        when (what) {
            Pending.APPLY -> apply(c)
            Pending.REVERT -> revert(c, failed = false, halTouched = true)
        }
    }

    // ── apply ──

    private fun apply(c: Context) {
        val boot = bootCount(c)
        val p = prefs ?: return
        val n = if (p.getInt(K_APPLIES_BOOT, Int.MIN_VALUE) == boot) p.getInt(K_APPLIES_N, 0) else 0
        if (!MemGuardRules.budgetLeft(n)) { ScreenLog.memGuardNoBudget(); turnOffFailed(); return }
        show(MemGuardRules.State.WORKING)
        val dir = c.cacheDir
        // 1. the checks, the stock copy and the mountinfo
        val prep = File(dir, "lmk_prep.sh")
        val r1 = runCatching { prep.writeText(MemGuardRules.prepScript(dir.absolutePath)); PServiceBridge.exec("sh ${prep.absolutePath}")?.trim() }.getOrNull()
        if (r1 != "READY") {
            Log.w(TAG, "prep: ${MemGuardRules.forLog(r1)}")
            ScreenLog.memGuardNotOn(MemGuardRules.forLog(r1))
            turnOffFailed()
            return
        }
        val mount = runCatching { LmkMount.state(File(dir, "lmk_mi.txt").readText()) }.getOrNull()
        if (mount != LmkMount.State.NONE) {
            // blocked: the wish stays (the line says a restart clears it), as when the switch was turned on
            if (mount == null) { ScreenLog.memGuardNotOn(MemGuardWhy.MOUNTINFO); turnOffFailed() } else blocked(mount)
            return
        }
        // 2. the edit (strict: anything unknown refuses, nothing is changed)
        val stock = runCatching { File(dir, "lmk_stock.xml").readText() }.getOrNull()
        val e = if (stock == null) PerfConfigEdit.Edit.Refused(PerfConfigEdit.Why.MISSING) else PerfConfigEdit.edit(stock)
        if (e is PerfConfigEdit.Edit.Refused) {
            Log.w(TAG, "refused: $e")
            ScreenLog.memGuardRefused(e.why.name.lowercase(), e.key, e.found)
            edit { putBoolean(K_ON, false) }
            show(MemGuardRules.State.REFUSED_FILE)
            return
        }
        val mine = File(dir, "lmk_wf.xml")
        if (runCatching { mine.writeText((e as PerfConfigEdit.Edit.Ok).text); mine.setReadable(true, false) }.isFailure) {
            ScreenLog.memGuardNotOn(MemGuardWhy.COPY); turnOffFailed(); return
        }
        // 3. the marker on disk before the mount (a restart from here on turns the switch off)
        val m = MemGuardRules.Marker(MemGuardRules.Phase.APPLYING, boot, SystemClock.uptimeMillis(), verified = false)
        writeMarker(m)
        edit { putInt(K_APPLIES_BOOT, boot).putInt(K_APPLIES_N, n + 1) }
        // 4. the fresh copy and the bind
        val mountSh = File(dir, "lmk_mount.sh")
        val r2 = runCatching { mountSh.writeText(MemGuardRules.mountScript(dir.absolutePath)); PServiceBridge.exec("sh ${mountSh.absolutePath}")?.trim() }.getOrNull()
        if (r2 != "OK") {
            Log.w(TAG, "mount: ${MemGuardRules.forLog(r2)}")
            // the bind didn't happen (the script answers OK right after it): nothing to undo, unless no answer came at all
            if (r2 == null) { revert(c, failed = true, halTouched = false, why = MemGuardWhy.NO_ANSWER); return }
            writeMarker(MemGuardRules.Marker())
            ScreenLog.memGuardNotOn(MemGuardRules.forLog(r2))
            if (r2.startsWith("MOUNTFAIL layer")) blocked(LmkMount.State.OTHER) else turnOffFailed()
            return
        }
        finishApply(c, m)
    }

    /** Worker: steps 5 to 8, the perf HAL restart, lmkd told, the check; any failure reverts. */
    private fun finishApply(c: Context, m: MemGuardRules.Marker) {
        if (!restartHalAndLmkd()) { revert(c, failed = true, halTouched = true, why = MemGuardWhy.HAL); return }
        val why = verify(c, ours = true)
        if (why != null) { revert(c, failed = true, halTouched = true, why = why); return }
        val done = m.copy(verified = true)
        writeMarker(done)
        ScreenLog.memGuardOn()
        Log.i(TAG, "on")
        show(MemGuardRules.State.ON)
        main.removeCallbacks(stableTick)
        stableTries = 0   // 1.5.1 (review): a new apply gets its own retries of the stable mark
        main.postDelayed(stableTick, MemGuardRules.stableLeftMs(done, SystemClock.uptimeMillis()).coerceAtLeast(1_000))
    }

    /** Worker: the HAL restarted and running again, then (3 s after the restart) lmkd told to read its properties. */
    private fun restartHalAndLmkd(): Boolean {
        val at = SystemClock.uptimeMillis()
        PServiceBridge.exec(MemGuardRules.HAL_RESTART)
        val back = pollUntil(MemGuardRules.HAL_WAIT_MS, 500, SystemClock::uptimeMillis, Thread::sleep, firstMs = 1_000) {
            PServiceBridge.exec(MemGuardRules.HAL_STATE)?.trim() == RUNNING
        }
        if (!back) return false
        val wait = MemGuardRules.REINIT_AFTER_MS - (SystemClock.uptimeMillis() - at)
        if (wait > 0) Thread.sleep(wait)
        PServiceBridge.exec(MemGuardRules.LMKD_REINIT)
        return true
    }

    /** Worker: null when the file as the HAL reads it is ours ([ours]) or AYN's, the HAL and lmkd run, and the mount is ours
     *  (or none); else what failed. Proves the file, the services and the mount, not lmkd's live values (DECIDE 9). */
    private fun verify(c: Context, ours: Boolean): String? {
        val now = File(c.cacheDir, "lmk_now.xml")
        now.delete()
        if (PServiceBridge.exec(MemGuardRules.snapshotCmd(now.absolutePath))?.trim() != "OK") return MemGuardWhy.FILE
        val text = runCatching { now.readText() }.getOrNull() ?: return MemGuardWhy.FILE
        if (ours && !PerfConfigEdit.isOurs(text)) return MemGuardWhy.NOT_OURS
        if (!ours && !PerfConfigEdit.isStock(text)) return MemGuardWhy.NOT_STOCK
        val svc = PServiceBridge.exec(MemGuardRules.SERVICES)?.trim()
        if (svc?.split(' ') != listOf(RUNNING, RUNNING)) return MemGuardWhy.services(MemGuardRules.forLog(svc))
        val mount = readMount(c) ?: return MemGuardWhy.MOUNTINFO
        if (mount != (if (ours) LmkMount.State.OURS else LmkMount.State.NONE)) return MemGuardWhy.mount(mount.name.lowercase())
        return null
    }

    private fun markStable() {
        val c = ctx() ?: return
        val m = marker()
        if (m.phase != MemGuardRules.Phase.APPLYING || !m.verified) return
        if (MemGuardRules.otherBoot(m, bootCount(c), SystemClock.uptimeMillis())) return
        // 1.5.1 (review): MemGuard.stop() before the mark (service stopped) still leaves it APPLYING, as before.
        val mount = readMount(c)
        if (mount == null) {
            // 1.5.1 (review): no answer is not a failed bind: try again later, else the next boot reads a crash
            // (and after the quick tries, every 10 min while the service runs)
            val again = MemGuardRules.stableRetryMs(started, stableTries) ?: return
            if (stableTries == MemGuardRules.STABLE_RETRIES) Log.w(TAG, "stable: no mount read after $stableTries tries, now every 10 min")
            stableTries++
            main.removeCallbacks(stableTick); main.postDelayed(stableTick, again)
            return
        }
        if (mount != LmkMount.State.OURS) return
        writeMarker(m.copy(phase = MemGuardRules.Phase.STABLE))
        edit { putBoolean(K_TESTED, true) }   // 1.5.1 (final review): later re-applies no longer arm the crash guard
        Log.i(TAG, "stable")
    }

    /** A failed apply, everything undone: the switch off (a retry is the user's), the line says so. */
    private fun turnOffFailed() {
        edit { putBoolean(K_ON, false) }
        show(MemGuardRules.State.FAILED)
    }

    // ── revert ──

    /** Worker: our bind off, then (when the HAL had read it: [halTouched]) the HAL restart, lmkd and the stock check.
     *  [failed]: undoing a failed apply ([why] for the log). */
    private fun revert(c: Context, failed: Boolean, halTouched: Boolean, why: String? = null) {
        show(MemGuardRules.State.REVERTING)
        writeMarker(marker().copy(phase = MemGuardRules.Phase.REVERTING))
        val sh = File(c.cacheDir, "lmk_umount.sh")
        val r = runCatching { sh.writeText(MemGuardRules.unmountScript()); PServiceBridge.exec("sh ${sh.absolutePath}")?.trim() }.getOrNull()
        when (r) {
            "OK" -> if (halTouched) revertAfterUnmount(c, failed, why) else done(failed, why)
            "NONE" -> done(failed, why)
            else -> {
                Log.w(TAG, "unmount: ${MemGuardRules.forLog(r)}")
                ScreenLog.memGuardStuck(MemGuardRules.forLog(r))
                if (failed) edit { putBoolean(K_ON, false) }
                show(MemGuardRules.State.STUCK_ON)
            }
        }
    }

    /** Worker: after the unmount, the HAL and lmkd read AYN's values again, then checked. */
    private fun revertAfterUnmount(c: Context, failed: Boolean, why: String? = null) {
        if (state != MemGuardRules.State.REVERTING) show(MemGuardRules.State.REVERTING)
        val back = restartHalAndLmkd()
        val bad = if (back) verify(c, ours = false) else MemGuardWhy.HAL
        if (bad != null) Log.w(TAG, "after the revert: $bad")
        done(failed, why ?: bad?.let { MemGuardWhy.afterRevert(it) })
    }

    private fun done(failed: Boolean, why: String?) {
        writeMarker(MemGuardRules.Marker())
        if (failed) {
            ScreenLog.memGuardNotOn(why ?: MemGuardWhy.CHECK)
            turnOffFailed()
        } else {
            ScreenLog.memGuardOff()
            Log.i(TAG, "off")
            // the switch turned on again meanwhile: wait for a new quiet moment
            if (wantedNow && started) waitQuiet(Pending.APPLY) else show(idle())
        }
    }

    // ── reads ──

    /** Worker: what is on the file (init's mountinfo), or null (no answer). */
    private fun readMount(c: Context): LmkMount.State? {
        val f = File(c.cacheDir, "lmk_mi.txt")
        f.delete()
        if (PServiceBridge.exec(MemGuardRules.mountinfoCmd(f.absolutePath))?.trim() != "OK") return null
        return runCatching { LmkMount.state(f.readText()) }.getOrNull()
    }

    private fun bootCount(c: Context): Int =
        android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)

    /** Worker: Android's own record of Wayfinder's memory kills this week (public API, no root). */
    private fun countKills() {
        val c = ctx() ?: return
        val n = runCatching {
            val am = c.getSystemService(ActivityManager::class.java)
            val exits = am.getHistoricalProcessExitReasons(c.packageName, 0, 0).map { it.reason to it.timestamp }
            MemGuardRules.killsThisWeek(exits, ApplicationExitInfo.REASON_LOW_MEMORY, System.currentTimeMillis())
        }.getOrNull()
        lowMemKillsWeek = n
        bump()
    }

    // ── the one-time offer (1.5.1, 2026-12-13) ──

    /** Worker (MemLog's read): the memory kill log saw new closings [added]; the switch offered once, ever, by a silent
     *  notification ([MemGuardRules.offer]). Marked on disk before it is posted, so a crash never posts it twice, but only
     *  once it can show ([MemGuardRules.canPost]). A tap opens the card (the `card` extra, as in a release build). It never
     *  turns anything on. */
    internal fun offerAfter(ctx: Context, added: List<MemLogRules.MemEntry>, root: Boolean) {
        init(ctx)
        val p = prefs ?: return
        if (!MemGuardRules.offer(added, System.currentTimeMillis(), wantedNow, p.getBoolean(K_OFFERED, false), root)) return
        val c = ctx.applicationContext
        // 1.5.1 (final review): blocked notifications (the app's, or the Alerts channel) never use the offer up: nothing
        // would show (Android 13 drops the notify silently) and the Screen log line would be false
        val nm = runCatching { c.getSystemService(android.app.NotificationManager::class.java) }.getOrNull() ?: return
        val can = runCatching {
            if (nm.getNotificationChannel(WifiScanGuard.CHANNEL_ID) == null) nm.createNotificationChannel(
                android.app.NotificationChannel(WifiScanGuard.CHANNEL_ID, L10n.t(WifiGuardWords.CHANNEL),
                    android.app.NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
            MemGuardRules.canPost(nm.areNotificationsEnabled(), nm.getNotificationChannel(WifiScanGuard.CHANNEL_ID)?.importance,
                android.app.NotificationManager.IMPORTANCE_NONE)
        }.getOrDefault(false)
        if (!can) { Log.i(TAG, "offer: notifications blocked, kept for a later read"); return }
        edit { putBoolean(K_OFFERED, true) }
        runCatching {
            // 1.5.1 (final review): the `card` extra (cardPage/navTarget), which a release build reads; the `help` extra
            // (the card's sheet) is read by debug builds only, so the device pass took a path no release user has
            val open = android.content.Intent(c, MainActivity::class.java).putExtra("card", NavCards.MEM_GUARD.id)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val tap = android.app.PendingIntent.getActivity(c, 9, open,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val text = L10n.t(MemGuardWords.OFFER_TEXT)
            val b = android.app.Notification.Builder(c, WifiScanGuard.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(L10n.t(MemGuardWords.OFFER_TITLE))
                .setContentText(text)
                .setStyle(android.app.Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                // silent, as the Wi-Fi notice: a lone child of a group that alerts only for its (absent) summary
                .setGroup("wayfinder_silent").setGroupAlertBehavior(android.app.Notification.GROUP_ALERT_SUMMARY)
            nm.notify(OFFER_ID, b.build())
            ScreenLog.memGuardOffered()
        }.onFailure { Log.w(TAG, "offer: ${it.message}") }
    }

    // ── the marker (commit: on disk before the next step) ──

    private fun marker(): MemGuardRules.Marker {
        val p = prefs ?: return MemGuardRules.Marker()
        val phase = runCatching { MemGuardRules.Phase.valueOf(p.getString(K_PHASE, null) ?: "NONE") }.getOrDefault(MemGuardRules.Phase.NONE)
        return MemGuardRules.Marker(phase, p.getInt(K_BOOT, -1), p.getLong(K_AT, 0L), p.getBoolean(K_VERIFIED, false))
    }

    private fun writeMarker(m: MemGuardRules.Marker) = edit {
        putString(K_PHASE, m.phase.name).putInt(K_BOOT, m.boot).putLong(K_AT, m.atUptime).putBoolean(K_VERIFIED, m.verified)
    }

    private inline fun edit(f: SharedPreferences.Editor.() -> SharedPreferences.Editor) {
        prefs?.edit()?.f()?.commit()
    }
}

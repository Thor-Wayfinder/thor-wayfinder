package app.wayfinder

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import android.util.Log
import java.io.BufferedReader
import java.io.FileInputStream
import java.io.OutputStream

/**
 * Persistent root helper (app_process, uid 0) that reads raw /dev/input evdev
 * devices and streams events to the app over an abstract LocalSocket. This is
 * the ONLY way to see the D-pad/stick (MotionEvents), multi-finger touch, and
 * per-screen touch globally — the accessibility service can't. Powers global
 * controller chords, touch gestures, and per-screen touch-idle.
 *
 * Launched (backgrounded) by [InputMonitor] via pservice:
 *   CLASSPATH=<apk> app_process /system/bin app.wayfinder.InputMonitorTool \
 *       <socketName> uid:<appUid> <matcher0> <matcher1> ...   (exact device name, or "@controller")
 * 1.5.1 (security bundle): <socketName> is new and random for each Wayfinder process ("app.wayfinder.input.<32 hex>",
 * [HelperGraceRules.sockName]); the app also writes it to no_backup/[HelperGraceRules.SOCK_FILE], which this helper reads
 * again (no link followed, strict format) at every connect, so a reconnect during the grace finds the new process's name.
 * Both ends check the other's uid (SO_PEERCRED): the app accepts only uid 0, the helper
 * only the app's uid.
 * Each line sent: "<devIndex> <type> <code> <value>\n". Exits when the socket dies.
 * 1.5.1 (ram-b): not at once any more when the app dies unexpectedly: it waits [HelperGraceRules.GRACE_MS] for the new
 * Wayfinder of the same build and takes up the link again, so the controller does not drop on a memory kill. The uid check
 * ([connectChecked]) is the same on that reconnect; an uninstall, an update, the app's BYE or another helper end it.
 */
object InputMonitorTool {

    private const val TAG = "ThorInputTool"
    /** 1.5.1 (final review): set in [main] from the helper's APK and the app's uid ([HelperGraceRules.dataDir]): on an SD card
     *  set up as internal storage the data folder is under /mnt/expand, not /data/data. */
    @Volatile private var data = java.io.File("/data/data/${BuildConfig.APPLICATION_ID}")
    /** 1.5.1 (ram-b): the pidfile in the app's no_backup folder. */
    private val pidFile get() = java.io.File(data, "no_backup/${HelperGraceRules.PID_FILE}")
    /** 1.5.1 (security bundle): the app's current socket name (written by each Wayfinder process before it launches us). */
    private val sockFile get() = java.io.File(data, "no_backup/${HelperGraceRules.SOCK_FILE}")

    /** 1.5.1 (security bundle): the names to try now: the app's current one from [sockFile] (a kept helper's way to the new
     *  process), then the one on our command line. Never a name [HelperGraceRules.sockOk] refuses. */
    private fun sockNow(argName: String): List<String> =
        listOfNotNull(HelperGraceRules.parseSock(readNoFollow(sockFile)), argName).distinct()

    /** 1.5.1 (security bundle): a short file of the app's folder read as root without following a link (O_NOFOLLOW: the
     *  last part of the path must be a plain file), at most [max] bytes. Null on any error. */
    private fun readNoFollow(f: java.io.File, max: Int = 512): String? = runCatching {
        val fd = android.system.Os.open(f.path, android.system.OsConstants.O_RDONLY or android.system.OsConstants.O_NOFOLLOW or
            android.system.OsConstants.O_CLOEXEC, 0)
        try {
            val buf = ByteArray(max); var n = 0
            while (n < max) { val r = android.system.Os.read(fd, buf, n, max - n); if (r <= 0) break; n += r }
            String(buf, 0, n)
        } finally { runCatching { android.system.Os.close(fd) } }
    }.getOrNull()

    /** 1.5.1 (ram-b): the link to the app now (null: none, during the grace); every writer goes through [sink]. */
    @Volatile private var out: OutputStream? = null
    private val lock = Any()
    /** 1.5.1 (ram-b): when the link went (uptime ms, 0 = linked), and whether the grace loop owns that ([backstop]). */
    @Volatile private var lostAt = 0L
    @Volatile private var inGrace = false

    /** 1.5.1 (ram-b): one write to the app, or dropped when there is no link (the grace): a failed write drops the link too. */
    private fun sink(bytes: ByteArray) {
        synchronized(lock) {
            val o = out ?: return
            try { o.write(bytes); o.flush() }
            catch (_: Exception) { out = null; if (lostAt == 0L) lostAt = SystemClock.uptimeMillis() }
        }
    }

    /** 1.5.1 (ram-b): connect to a name of [names] and keep it only if its server is the app's uid ([HelperGraceRules.peerOk]):
     *  abstract names are first-come, another app could have claimed ours to receive the (root) event stream and feed us
     *  commands. Nothing is ever sent to a wrong-uid server. The one check for the first connect and the grace's reconnect.
     *  1.5.1 (security bundle): [names] is asked again at each try ([sockNow]): the app's name changes with each process. */
    private fun connectChecked(names: () -> List<String>, appUid: Int, tries: Int): LocalSocket? {
        for (attempt in 0 until tries) {
            for (name in names()) {
                val sock = LocalSocket()
                try {
                    sock.connect(LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT))
                    val peer = runCatching { sock.peerCredentials.uid }.getOrNull()
                    if (HelperGraceRules.peerOk(peer, appUid)) return sock
                    Log.w(TAG, "@${name.take(20)}… is owned by uid $peer, not the app ($appUid) → not talking to it")
                    runCatching { sock.close() }
                } catch (e: Exception) { runCatching { sock.close() } }
            }
            if (attempt < tries - 1) Thread.sleep(200)
        }
        return null
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // 1.5.1 (security bundle): only a name of the app's own form ("app.wayfinder.input.<32 hex>")
        val sockName = args.getOrNull(0)?.takeIf { HelperGraceRules.sockOk(it) } ?: run { Log.w(TAG, "bad socket name → refusing to start"); return }
        // "uid:<n>" = the Wayfinder app's uid: the only server we'll talk to.
        val appUid = args.getOrNull(1)?.takeIf { it.startsWith("uid:") }?.removePrefix("uid:")?.toIntOrNull()
        if (appUid == null) { Log.w(TAG, "no app uid given → refusing to start"); return }
        val devices = args.drop(2)
        // 1.5.1 (ram-b): this helper's own build: the APK it runs from and its version (a reattach is to the same build only)
        val ownApk = System.getProperty("java.class.path")?.takeIf { it.isNotBlank() } ?: System.getenv("CLASSPATH")
        val selfPid = android.os.Process.myPid()
        data = java.io.File(HelperGraceRules.dataDir(ownApk, appUid, BuildConfig.APPLICATION_ID))   // 1.5.1 (final review)
        Log.i(TAG, "start; connecting to the app (uid $appUid); devices=$devices")
        val sock = connectChecked({ sockNow(sockName) }, appUid, 6) ?: run { Log.w(TAG, "connect failed after retries"); return }
        Log.i(TAG, "connected")
        // Wait for the app to ACCEPT us (its "H"): connecting only means we're in its backlog —
        // a second helper would otherwise clean up (kill the live copy of the controller, show
        // AYN's pad) and then flood the app with stale events once accepted (review 2026-09-25).
        // 1.5.1 (ram-b): its hello "H <version> <apk>" comes first (then a bare "H" for a helper of 1.5 or older); a hello of
        // another build (the old APK's helper during an update) or none: halt, touching nothing
        val br = sock.inputStream.bufferedReader()
        var first = ""
        // 1.5.1 (ram-b, device pass 2026-12-13): not accepted within [HelperGraceRules.ACCEPT_WAIT_MS]: exit. A helper launched
        // while the kept one was reconnecting sat in the backlog for good (a second root VM, seen on the Thor: the old helper
        // came back 0.3 s before the new launch ran). The app accepts at once: a wait this long means another helper has it
        runCatching { sock.soTimeout = HelperGraceRules.ACCEPT_WAIT_MS.toInt() }
        while (true) {
            first = runCatching { br.readLine() }.getOrNull() ?: run { Log.i(TAG, "never accepted → exit"); Runtime.getRuntime().halt(0); return }
            if (first == "H" || first.startsWith("H ")) break
        }
        runCatching { sock.soTimeout = 0 }   // the link itself waits without a timeout (link(): a timed-out readLine loses data)
        if (!HelperGraceRules.fresh(HelperGraceRules.parseHello(first), ownApk)) {
            Log.w(TAG, "hello from another build → exit"); Runtime.getRuntime().halt(0); return
        }
        // 1.5.1 (ram-b): this helper owns the pad now (the pidfile). A previous helper still alive yields when it reads it:
        // give it a moment first, so its copy of the controller is not taken over twice
        val before = HelperGraceRules.parsePid(readNoFollow(pidFile))
        val pidOk = ownApk != null && writePid(HelperGraceRules.Pid(selfPid, BuildConfig.VERSION_CODE, ownApk), appUid)
        if (before != null && before.pid != selfPid && helperAlive(before.pid)) {
            Log.i(TAG, "a previous helper is alive → letting it yield first"); Thread.sleep(HelperGraceRules.YIELD_MARGIN_MS)
        }
        out = sock.outputStream

        // FPS counter replies ride the same stream as the input events.
        FpsSampler.send = { l -> sink(l.toByteArray()) }   // 1.5.1 (ram-b): through [sink], dropped during the grace
        AmbientSampler.send = FpsSampler.send
        // Input layer (phase 0): a previous helper may have died with AYN's pad disabled, its
        // layout switched, or at controller #2 — PadLayer.startup() puts all that back.
        PadLayer.send = FpsSampler.send
        ExtPads.send = FpsSampler.send
        PadLayer.appUid = appUid
        PadLayer.onCloneChanged = { streams.forEach { (i, s) -> if (devices.getOrNull(i) == "@controller") runCatching { s.close() } } }
        runCatching { PadLayer.startup() }
        // 1.5-beta4 (#152): the Thor's rumble, mirrored to the controller playing as the Thor's
        runCatching { RumbleMirror.start() }

        // Started only AFTER PadLayer.startup(): an app "G on" handled while startup was still
        // cleaning up had its fresh copy killed / its marker "restored" / AYN's pad re-shown.
        // The app → helper direction: one command per line for the input deck (keys and
        // the virtual mouse, see RootInjector). It doubles as the watchdog: the app side going away
        // ends the link at once. Reader threads only notice a dead socket when they next
        // WRITE, and a reader on a quiet device (e.g. the controller) can sit in read()
        // for hours — without this, every app restart left a zombie root helper.
        Thread { link(sockName, appUid, sock, br, ownApk, selfPid, pidOk) }.apply { isDaemon = true; start() }
        backstop()

        // One reader per slot. A slot is a device MATCHER, not a path: the helper finds
        // the device itself and re-finds it whenever it disappears — AYN re-creates the
        // controller (e.g. "Odin Controller" → "Xbox Wireless Controller") when it
        // switches layout for a game, and a plain path/fd would silently go dead.
        val threads = devices.mapIndexed { idx, matcher ->
            Thread {
                // 64-bit input_event: timeval(16) + type(2)+code(2)+value(4). evdev reads return whole
                // events: read up to 64 at once and send them in ONE write (it was a syscall + a
                // flush per event — thousands a second while playing).
                val buf = ByteArray(24 * 64)
                val sb = StringBuilder()
                // Only what the app reads (ForegroundAppService.installGestureListener): top screen =
                // fingers down / up; bottom = fingers + position; controller = everything, except the
                // sticks / triggers while the input layer runs (the app doesn't use them then — one
                // every 250 ms still counts as activity for the idle timer).
                val top = matcher == "fts_ts"; val bottom = matcher == "fts_ts_3"; val pad = matcher == "@controller"
                var stickAt = 0L
                while (true) {
                    val path = resolve(matcher)
                    if (path == null) { Thread.sleep(1000); continue }
                    try {
                        FileInputStream(path).use { fis ->
                            streams[idx] = fis
                            Log.i(TAG, "opened [$idx] $matcher → $path")
                            while (true) {
                                val r = fis.read(buf, 0, buf.size)
                                if (r <= 0) throw java.io.IOException("device gone")
                                sb.setLength(0)
                                for (o in 0 until r - 23 step 24) {
                                    val type = u16(buf, o + 16); val code = u16(buf, o + 18); val value = s32(buf, o + 20)
                                    if (type == 3) {
                                        if (top && code != 47 && code != 57) continue
                                        if (bottom && code != 47 && code != 53 && code != 54 && code != 57) continue
                                        if (pad && PadLayer.running && (code <= 5 || code == 9 || code == 10)) {
                                            val now = android.os.SystemClock.uptimeMillis()
                                            if (now - stickAt < 250) continue
                                            stickAt = now
                                        }
                                    } else if (type == 1 && top) continue      // BTN_TOUCH: the app uses the slots
                                    sb.append(idx).append(' ').append(type).append(' ').append(code).append(' ').append(value).append('\n')
                                }
                                if (sb.isEmpty()) continue
                                // 1.5.1 (ram-b): no link (the grace, or a failed write): the event is dropped, the link's
                                // thread owns the exit (it was a 20 s wait, then a halt)
                                sink(sb.toString().toByteArray())
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "[$idx] $path lost (${e.message}) — re-resolving")
                        Thread.sleep(300)
                    }
                }
            }.apply { isDaemon = false; start() }
        }
        // Readers never end on their own; the socket watchdog halts us when the app goes.
        threads.forEach { runCatching { it.join() } }
        runCatching { sock.close() }
        Runtime.getRuntime().halt(0)
    }

    /** The app's lines until its socket closes; true = it said BYE first (a deliberate stop: no grace). 1.5.1 (ram-b). */
    private fun serve(br: BufferedReader): Boolean {
        var bye = false
        try {
            while (true) {
                val line = br.readLine() ?: break
                if (line == "BYE") { bye = true; continue }      // 1.5.1 (ram-b): never passed on to RootInjector
                if (line == "H") continue                          // 1.5.1 (ram-b): the hello's second line, for older helpers
                try { RootInjector.handle(line) } catch (e: Exception) { Log.w(TAG, "cmd '${line.substringBefore(' ')}': $e") }
            }
        } catch (_: Exception) {}
        return bye
    }

    /**
     * 1.5.1 (ram-b): the link's thread: [serve], then on the socket's end the grace ([HelperGraceRules]): every
     * [HelperGraceRules.TICK_MS] the uninstall, the owner and the APK are checked, and the new Wayfinder is looked for. A
     * reattach of the same build takes up the link; anything else ends here, with today's clean exit or none (YIELD).
     */
    private fun link(sockName: String, appUid: Int, sock0: LocalSocket, br0: BufferedReader, ownApk: String?, selfPid: Int, pidOk: Boolean) {
        var sock = sock0; var br = br0
        while (true) {
            val bye = serve(br)
            synchronized(lock) { out = null; if (lostAt == 0L) lostAt = SystemClock.uptimeMillis() }
            runCatching { sock.close() }
            Log.i(TAG, "app socket closed → grace or exit (bye=$bye)")
            RootInjector.exit()   // 1.5-beta3 dfix3 review: the mouse and Wayfinder Keys at once (no key held for the uninstall check)
            // 1.5.1 (final review): what the app was driving lets go now, before the grace: its virtual presses, the gyro's stick
            // and Keyboard & mouse's hold on the copy, its presses on every external controller (no timeout on any of them: a
            // camera kept turning, a macro's button stayed held until the new app was back). The raw copy carries on
            runCatching { PadLayer.releaseAppState() }; runCatching { ExtPads.releaseAppPresses() }
            runCatching { FpsSampler.watch(null) }; runCatching { AmbientSampler.watch(null) }   // the new app sends them again
            // 1.5-beta2 (GitHub #145): read now, while its files are still there: AYN's lock goes off only if Wayfinder armed it
            val lockOurs = AynLockRules.clearAtUninstall(runCatching { java.io.File(data, "shared_prefs/thor_settings.xml").readText() }.getOrNull())
            var step = HelperGraceRules.onClose(bye, data.exists(), apkThere(ownApk), HelperGraceRules.GRACE_MS, pidOk)
            val since = SystemClock.uptimeMillis()
            var next: Pair<LocalSocket, BufferedReader>? = null
            var mismatch = false
            inGrace = step.mode == HelperGraceRules.Mode.GRACE
            if (inGrace) Log.i(TAG, "waiting up to ${HelperGraceRules.GRACE_MS / 1000} s for Wayfinder to come back")
            while (step.mode == HelperGraceRules.Mode.GRACE) {
                Thread.sleep(HelperGraceRules.TICK_MS)
                step = tick(since, ownApk, selfPid)
                if (step.mode != HelperGraceRules.Mode.GRACE) break
                val c = connectChecked({ sockNow(sockName) }, appUid, 1) ?: continue
                val cbr = c.inputStream.bufferedReader()
                val h = awaitHello(c, cbr, since, ownApk, selfPid)
                when {
                    h.second != null -> { runCatching { c.close() }; step = h.second!! }   // another helper owns the pad, or uninstalled
                    h.first == null -> runCatching { c.close() }                            // no line: still in the backlog
                    else -> {
                        // any first line that is not this build's hello (a bare "H": an older Wayfinder) is a clean exit
                        step = HelperGraceRules.onHello(HelperGraceRules.parseHello(h.first), BuildConfig.VERSION_CODE, ownApk)
                        if (step.mode == HelperGraceRules.Mode.LIVE) next = c to cbr
                        else {
                            // another build accepted us: let go of the pad BEFORE the socket closes, so a fresh helper of
                            // that build (waiting in its backlog) starts only once this one is done; no uninstall wait
                            Log.i(TAG, "Wayfinder came back as another build → clean exit")
                            runCatching { ExtPads.stopForExit() }; runCatching { PadLayer.stopForExit() }
                            dropPidIfSelf(selfPid)
                            runCatching { c.close() }
                            mismatch = true
                        }
                    }
                }
            }
            inGrace = false
            val live = next
            if (step.mode == HelperGraceRules.Mode.LIVE && live != null) {
                // CRITICAL: the hello's read timeout off, or the live link would end after 2 s of quiet
                runCatching { live.first.soTimeout = 0 }
                sock = live.first; br = live.second
                synchronized(lock) { out = sock.outputStream; lostAt = 0L }
                RootInjector.resetStarts()
                runCatching { PadLayer.resendStatus() }
                sink("R $selfPid\n".toByteArray())
                Log.i(TAG, "Wayfinder came back: the controller was kept")
                continue
            }
            when (step.exit) {
                HelperGraceRules.Exit.YIELD -> { Log.i(TAG, "another helper owns the pad → exit, nothing touched"); Runtime.getRuntime().halt(0) }
                else -> if (!mismatch) cleanExit(lockOurs, selfPid)
            }
            Runtime.getRuntime().halt(0)
        }
    }

    /** Today's exit: the layer and the controllers' readers stop, and if Wayfinder was UNINSTALLED (its data folder goes a
     *  moment after its process is killed; already gone for [HelperGraceRules.Exit.UNINSTALLED]) nothing of it stays. */
    private fun cleanExit(lockOurs: Boolean, selfPid: Int) {
        dropPidIfSelf(selfPid)   // 1.5.1 (ram-b): first, so a new Wayfinder does not wait for this helper
        runCatching { ExtPads.stopForExit() }
        runCatching { PadLayer.stopForExit() }
        // Wayfinder UNINSTALLED (not just restarting): the copy of the controller goes,
        // AYN's pad gets controller #1 back, AYN's top-screen lock (Wayfinder's lock) is released. b19 (SECURITY.md):
        // and the buttons layouts written for controllers go (ExtPads.removeLayouts). b19 fix: whatever handling says (its
        // own gate is `wanted`, which only stopForExit above sets false: the layouts stayed if that ever failed)
        for (i in 0 until 12) {
            if (!data.exists()) { runCatching { PadLayer.onAppUninstalled(clearAynLock = lockOurs) }; runCatching { ExtPads.removeLayouts(on = { false }) }; break }
            Thread.sleep(500)
        }
    }

    /** 1.5.1 (ram-b): one tick of the grace ([HelperGraceRules.onTick]). */
    private fun tick(since: Long, ownApk: String?, selfPid: Int): HelperGraceRules.Step =
        HelperGraceRules.onTick(since, SystemClock.uptimeMillis(), data.exists(), apkThere(ownApk), ownerPid(), selfPid)

    /** 1.5.1 (ram-b): the first line on a reconnect (its hello), within [HelperGraceRules.HELLO_WAIT_MS]: (that line or null
     *  when none came, or a step that ends the wait: another owner, uninstalled). Waits for data without a read timeout (a timed-out readLine can lose half a
     *  line), checking the owner as it goes, so a newer helper never waits on this one. */
    private fun awaitHello(c: LocalSocket, br: BufferedReader, since: Long, ownApk: String?, selfPid: Int): Pair<String?, HelperGraceRules.Step?> {
        val until = SystemClock.uptimeMillis() + HelperGraceRules.HELLO_WAIT_MS
        while (SystemClock.uptimeMillis() < until) {
            val t = tick(since, ownApk, selfPid)
            if (t.mode == HelperGraceRules.Mode.EXIT) return null to t
            if (runCatching { c.inputStream.available() }.getOrDefault(0) > 0) {
                runCatching { c.soTimeout = HelperGraceRules.HELLO_WAIT_MS.toInt() }
                return runCatching { br.readLine() }.getOrNull() to null
            }
            Thread.sleep(100)
        }
        return null to null
    }

    /** 1.5.1 (ram-b): a backstop: no link for [HelperGraceRules.BACKSTOP_MS] outside the grace (a write failed and the read
     *  never ended): halt. */
    private fun backstop() {
        Thread {
            while (true) {
                Thread.sleep(5_000)
                val at = lostAt
                if (at != 0L && !inGrace && SystemClock.uptimeMillis() - at > HelperGraceRules.BACKSTOP_MS) {
                    Log.w(TAG, "no link for ${HelperGraceRules.BACKSTOP_MS / 1000} s outside the grace → exit")
                    Runtime.getRuntime().halt(0)
                }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun apkThere(apk: String?): Boolean = apk != null && java.io.File(apk).exists()

    /** 1.5.1 (ram-b): the pidfile's helper (null: none readable). */
    private fun ownerPid(): Int? = HelperGraceRules.parsePid(readNoFollow(pidFile))?.pid

    /** 1.5.1 (ram-b): [pid] is a live input helper (root reads /proc directly; never pkill -f, which matches its own shell). */
    private fun helperAlive(pid: Int): Boolean =
        runCatching { String(java.io.File("/proc/$pid/cmdline").readBytes()) }.getOrNull()?.contains(HelperGraceRules.TOOL_CLASS) == true

    /** 1.5.1 (ram-b): the pidfile written as the app's own file (its owner and SELinux label), through a temp file and a
     *  rename. The no_backup folder is the app's (it makes it before a launch): never made here as root. False: no grace.
     *  1.5.1 (security bundle): written as root in a folder the app owns, so nothing there is trusted. The folder is opened
     *  once without following a link (O_NOFOLLOW; O_NONBLOCK so a pipe put there cannot block) and that open folder must be
     *  a real one of the app's uid (fstat). Every later step goes through it (/proc/self/fd/<n>/name), never through the
     *  path again, so a folder swapped for a link after the check changes nothing. In it a stale temp file is unlinked (a
     *  link itself, never its target), the new one is created with O_EXCL | O_NOFOLLOW (a file or link made meanwhile:
     *  refused), its owner and mode set on the open file, and the rename replaces whatever the name was without following
     *  it. The read back goes by path: a folder moved meanwhile reads as no grace. */
    private fun writePid(p: HelperGraceRules.Pid, appUid: Int): Boolean = runCatching {
        val dir = pidFile.parentFile ?: return false
        val dfd = android.system.Os.open(dir.path, android.system.OsConstants.O_RDONLY or android.system.OsConstants.O_NOFOLLOW or
            android.system.OsConstants.O_NONBLOCK or android.system.OsConstants.O_CLOEXEC, 0)
        var held: android.os.ParcelFileDescriptor? = null
        try {
            val st = android.system.Os.fstat(dfd)
            if (!android.system.OsConstants.S_ISDIR(st.st_mode) || st.st_uid != appUid) return false
            held = android.os.ParcelFileDescriptor.dup(dfd)
            val at = "/proc/self/fd/${held.fd}"   // the open folder itself, not its path
            val tmp = "$at/${HelperGraceRules.PID_FILE}.tmp"
            try { android.system.Os.remove(tmp) }   // remove(3): unlinks a link itself, never its target
            catch (e: android.system.ErrnoException) { if (e.errno != android.system.OsConstants.ENOENT) return false }
            val fd = android.system.Os.open(tmp, android.system.OsConstants.O_WRONLY or android.system.OsConstants.O_CREAT or
                android.system.OsConstants.O_EXCL or android.system.OsConstants.O_NOFOLLOW or android.system.OsConstants.O_CLOEXEC, "644".toInt(8))
            try {
                android.system.Os.fchown(fd, appUid, appUid)
                android.system.Os.fchmod(fd, "644".toInt(8))
                val bytes = HelperGraceRules.pidLine(p).toByteArray()
                var n = 0
                while (n < bytes.size) n += android.system.Os.write(fd, bytes, n, bytes.size - n)
            } finally { runCatching { android.system.Os.close(fd) } }
            // the label: SELinux.setFileContext is lsetfilecon (it never follows the last part, the temp file)
            runCatching {
                val se = Class.forName("android.os.SELinux")
                val ctx = se.getMethod("getFileContext", String::class.java).invoke(null, at) as String?
                if (ctx != null) se.getMethod("setFileContext", String::class.java, String::class.java).invoke(null, tmp, ctx)
            }
            android.system.Os.rename(tmp, "$at/${HelperGraceRules.PID_FILE}")
        } finally {
            runCatching { held?.close() }
            runCatching { android.system.Os.close(dfd) }
        }
        ownerPid() == p.pid
    }.getOrDefault(false)

    /** 1.5.1 (ram-b): the pidfile goes on a clean exit, if it still names this helper. */
    private fun dropPidIfSelf(selfPid: Int) { if (ownerPid() == selfPid) runCatching { pidFile.delete() } }

    /** The open stream of each reader slot (the input layer closes the controller's to make
     *  it re-resolve when the clone appears / goes). */
    private val streams = java.util.concurrent.ConcurrentHashMap<Int, FileInputStream>()

    /** Device matcher → /dev/input/eventN. "@controller" = the AYN gamepad in any layout —
     *  or, while the input layer runs, its clone (the original is grabbed and silent). */
    private fun resolve(matcher: String): String? {
        val nodes = java.io.File("/sys/class/input").listFiles { f -> f.name.startsWith("event") } ?: return null
        var first: String? = null
        val foreign = if (matcher == "@controller") AynPad.foreignNames() else emptySet()
        for (n in nodes.sortedBy { it.name.removePrefix("event").toIntOrNull() ?: 0 }) {
            val name = runCatching { java.io.File(n, "device/name").readText().trim() }.getOrNull() ?: continue
            // the Thor's pad (or the layer's copy of it) — not an external pad's copy (GitHub #4)
            val hit = if (matcher == "@controller")
                CONTROLLER.containsMatchIn(name) && !name.contains("Mouse", ignoreCase = true) &&
                    (runCatching { java.io.File(n, "device/phys").readText().trim() }.getOrDefault("") == PadLayer.CLONE_PHYS || AynPad.isAyn(n, foreign))
            else name == matcher
            if (!hit) continue
            if (matcher != "@controller") return "/dev/input/${n.name}"
            val phys = runCatching { java.io.File(n, "device/phys").readText().trim() }.getOrDefault("")
            if (phys == PadLayer.CLONE_PHYS) return "/dev/input/${n.name}"
            // 1.5-beta2 (GitHub #102): AYN's pad set aside by the input layer has no node (a planned restart, the copy away for
            // the player order): not that one — the reader would fail on it every 300 ms
            if (first == null && java.io.File("/dev/input/${n.name}").exists()) first = "/dev/input/${n.name}"
        }
        return first
    }

    private val CONTROLLER = Regex("(?i)controller|gamepad|xbox")

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun s32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
}

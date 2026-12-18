package app.wayfinder

/**
 * 1.5.1 (ram-b): the root input helper keeps the controller through a Wayfinder kill (RAM guard tier B3). AYN's memory killer
 * closed Wayfinder 9 times in 15 s (12-06); each time the helper quit with it, and the next one rebuilt AYN's pad: the
 * controller dropped mid-game. Now the helper waits [GRACE_MS] for the new Wayfinder and takes up the link again, with every
 * risky edge decided here (pure, HelperGraceRulesTest):
 *  - uninstalled (the data folder gone): cleaned up at once, before anything else;
 *  - a deliberate stop (the app's "BYE": a backup restore) or an update (its APK gone): today's clean exit;
 *  - a new Wayfinder of another version or another APK path (a dev reinstall shares the version): a clean exit, never a
 *    reattach;
 *  - another helper took the pad (the pidfile names it): this one halts without touching anything ([Exit.YIELD]);
 *  - the server's uid is checked on the reconnect exactly as on the first connect ([peerOk]).
 * [GRACE_MS] = 0 turns it all off (today's behaviour).
 */
internal object HelperGraceRules {
    /** How long the helper waits for the new Wayfinder. 0 = no grace (the kill switch). */
    const val GRACE_MS = 20_000L
    const val TICK_MS = 500L
    /** A reconnect that gets no hello this soon sits in the backlog behind another helper: closed, the grace goes on. */
    const val HELLO_WAIT_MS = 2_000L
    /** A new helper that finds the old one alive waits this long before its startup, so the old one yields first (two of
     *  its 500 ms ticks: these restarts happen under memory pressure, when threads run late). */
    const val YIELD_MARGIN_MS = 1_000L
    /** The app waits this long for a helper in grace before it launches another one. */
    const val APP_WAIT_MS = GRACE_MS + 2_000L
    /** Past this with no link outside the grace: the helper halts (a backstop). */
    const val BACKSTOP_MS = GRACE_MS + 10_000L
    /** In the app's no_backup folder: not the cache (it can be cleared), never backed up. */
    const val PID_FILE = "input_helper.pid"

    /** 1.5.1 (security bundle): the name of the app's socket for the helper. Abstract names are first-come: with one fixed
     *  name another app could take it before Wayfinder and leave it with no helper at all (no combos, no input layer). Each
     *  Wayfinder process now binds a new random name ([sockName], 128 bits from SecureRandom) and writes it to [SOCK_FILE] in
     *  its no_backup folder before any launch. The helper gets it on its command line and reads the file again at each
     *  connect, so a helper kept through a Wayfinder kill (the grace) finds the NEW process's name. A name squatted on the
     *  way is refused by the uid check ([peerOk]) as before. */
    const val SOCK_PREFIX = "app.wayfinder.input"
    const val SOCK_FILE = "input_helper.sock"
    private val SOCK = Regex("^app\\.wayfinder\\.input\\.[0-9a-f]{32}$")

    /** A socket name we accept: [SOCK_PREFIX], a dot, 32 lowercase hex characters. Nothing else (no shell character). */
    fun sockOk(n: String?): Boolean = n != null && SOCK.matches(n)

    /** The name made from 16 random bytes. */
    fun sockName(rand: ByteArray): String {
        require(rand.size == 16) { "16 random bytes" }
        return SOCK_PREFIX + "." + rand.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    /** [SOCK_FILE]'s text: its first line, when it is a name we accept ([sockOk]); else null. */
    fun parseSock(text: String?): String? {
        val first = text?.lineSequence()?.firstOrNull()?.trim() ?: return null
        return first.takeIf { it.length <= 64 && sockOk(it) }
    }
    /** The helper's class: what a live helper's /proc/<pid>/cmdline holds. */
    const val TOOL_CLASS = "app.wayfinder.InputMonitorTool"

    /** 1.5.1 (device pass 12-17): the app's root check that [pid] is a helper. pservice returns output only up to its first
     *  NUL (and one line), and /proc/<pid>/cmdline is NUL-separated, so `cat` showed only "app_process". grep -a -c answers
     *  one count line instead ("1" live, "0" another process, nothing for a gone pid). [pid] is a parsed Int: no shell text. */
    fun liveCmd(pid: Int): String = "grep -a -c $TOOL_CLASS /proc/$pid/cmdline"

    /** [liveCmd]'s answer: a count above 0 = a live helper. Null, empty or anything else = not live. */
    fun liveFromGrep(out: String?): Boolean = out?.trim()?.toIntOrNull()?.let { it > 0 } == true
    private const val MAX_PID = 4_194_304
    private const val MAX_PATH = 256

    /** The app's hello: its version code and its APK path ("H <vc> <apk>"). */
    data class Hello(val vc: Int, val apk: String)
    /** The pidfile: the helper that owns the pad now, and the app build it was launched for. */
    data class Pid(val pid: Int, val vc: Int, val apk: String)

    enum class Mode { LIVE, GRACE, EXIT }
    enum class Exit { NONE, CLEAN, UNINSTALLED, YIELD }
    data class Step(val mode: Mode, val exit: Exit = Exit.NONE)

    private val LIVE = Step(Mode.LIVE)
    private val GRACE = Step(Mode.GRACE)
    private val CLEAN = Step(Mode.EXIT, Exit.CLEAN)
    private val UNINSTALLED = Step(Mode.EXIT, Exit.UNINSTALLED)
    private val YIELD = Step(Mode.EXIT, Exit.YIELD)

    private val DIGITS = Regex("^[0-9]{1,9}$")

    /** Android's APK paths ("/data/app/~~<b64>==/app.wayfinder-<b64>==/base.apk"): plain characters only, no shell ones.
     *  1.5.1 (final review): or on an SD card set up as internal storage ("/mnt/expand/<volume uuid>/app/~~…/base.apk"):
     *  every helper halted there ("hello from another build"), with no combos, gestures or input layer at all. */
    private val APK = Regex("^(/data/app/|/mnt/expand/[0-9A-Fa-f-]{1,64}/app/)[A-Za-z0-9._~=+/-]+$")
    /** 1.5.1 (final review): the volume of an APK on adoptable storage (group 1), for its data folder ([dataDir]). */
    private val EXPAND = Regex("^/mnt/expand/([0-9A-Fa-f-]{1,64})/app/")

    /** An APK path we accept: under /data/app/ (or /mnt/expand/<uuid>/app/), plain characters (no spaces, no shell ones),
     *  no "..", short. */
    fun apkOk(p: String): Boolean = p.length <= MAX_PATH && APK.matches(p) && ".." !in p

    /** 1.5.1 (final review): the app's data folder (gone = uninstalled; its no_backup holds the pidfile) for the APK the
     *  helper runs from ([ownApk]) and the app's uid: on adoptable storage the data moved with the APK
     *  ("/mnt/expand/<uuid>/user/<user>/<pkg>"; "/data/data" has none, so every close looked like an uninstall and no
     *  pidfile could be written). Else "/data/data/<pkg>" for user 0, as before, or "/data/user/<user>/<pkg>". */
    fun dataDir(ownApk: String?, appUid: Int, pkg: String): String {
        val user = if (appUid >= 0) appUid / 100_000 else 0
        val vol = ownApk?.takeIf { apkOk(it) }?.let { EXPAND.find(it)?.groupValues?.get(1) }
        return when {
            vol != null -> "/mnt/expand/$vol/user/$user/$pkg"
            user == 0 -> "/data/data/$pkg"
            else -> "/data/user/$user/$pkg"
        }
    }

    fun parseHello(line: String?): Hello? {
        val p = line?.split(' ') ?: return null
        if (p.size != 3 || p[0] != "H" || !DIGITS.matches(p[1]) || !apkOk(p[2])) return null
        return Hello(p[1].toInt(), p[2])
    }

    fun helloLine(vc: Int, apk: String) = "H $vc $apk"

    fun pidLine(p: Pid) = "${p.pid} ${p.vc} ${p.apk}\n"

    fun parsePid(text: String?): Pid? {
        val p = text?.trim()?.split(' ') ?: return null
        if (p.size != 3 || !DIGITS.matches(p[0]) || !DIGITS.matches(p[1]) || !apkOk(p[2])) return null
        val pid = p[0].toInt()
        if (pid !in 1..MAX_PID) return null
        return Pid(pid, p[1].toInt(), p[2])
    }

    /** The first hello: only the app this helper was launched from (the same APK). Anything else: halt, touch nothing (the old
     *  APK's helper during an update). */
    fun fresh(hello: Hello?, ownApk: String?): Boolean = hello != null && ownApk != null && hello.apk == ownApk

    /** The server on the other end is the app (SO_PEERCRED): the security boundary, the same on every connect. */
    fun peerOk(peerUid: Int?, appUid: Int): Boolean = peerUid != null && peerUid == appUid

    /** The app's socket closed. [bye]: it said BYE first (a deliberate stop); [dataDir]: its data folder is there; [apkThere]:
     *  this helper's APK is there; [pidOk]: this helper wrote the pidfile (no pidfile, no grace). */
    fun onClose(bye: Boolean, dataDir: Boolean, apkThere: Boolean, graceMs: Long, pidOk: Boolean): Step = when {
        !dataDir -> UNINSTALLED
        bye -> CLEAN
        !apkThere -> CLEAN
        graceMs <= 0L || !pidOk -> CLEAN
        else -> GRACE
    }

    /** Each tick of the grace: [ownerPid] = the pidfile's helper (null: none readable). */
    fun onTick(sinceMs: Long, now: Long, dataDir: Boolean, apkThere: Boolean, ownerPid: Int?, selfPid: Int, graceMs: Long = GRACE_MS): Step = when {
        !dataDir -> UNINSTALLED
        ownerPid != null && ownerPid != selfPid -> YIELD
        !apkThere -> CLEAN
        now - sinceMs >= graceMs -> CLEAN
        else -> GRACE
    }

    /** The new Wayfinder's hello on a reconnect: the same build only (version AND APK path). */
    fun onHello(hello: Hello?, ownVc: Int, ownApk: String?): Step =
        if (hello != null && ownApk != null && hello.vc == ownVc && hello.apk == ownApk) LIVE else CLEAN

    /** 1.5.1 (ram-b, device pass): a helper not accepted (no hello) this long after it connected exits: it is in the backlog
     *  behind another helper, and would wait there for good. */
    const val ACCEPT_WAIT_MS = 15_000L

    /** The app, about to launch a helper: false = wait, a helper of this very build is alive and may reconnect. */
    fun appLaunch(pid: Pid?, live: Boolean, ownVc: Int, ownApk: String?, waitedMs: Long): Boolean =
        !(pid != null && live && pid.vc == ownVc && pid.apk == ownApk && waitedMs < APP_WAIT_MS)
}

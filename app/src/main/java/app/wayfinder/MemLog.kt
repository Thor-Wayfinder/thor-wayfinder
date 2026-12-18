package app.wayfinder

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 1.5.1 (ram-c): the memory kill log (tier C of the RAM guard). What
 * Android closed to free memory, when, and why, in the Screen log (one line per read), on its card (the last 24 h) and in
 * its Copy report (the last 7 days). No switch: read only, cheap, and what a bug report needs.
 *
 * - Sources: Wayfinder's own exits from `ActivityManager.getHistoricalProcessExitReasons` (no root); other apps from root
 *   `dumpsys activity exit-info` (Android keeps it on disk: it outlives the system log); the reason from lmkd's `Kill '...'`
 *   lines (`logcat -s lowmemorykiller:I`), joined by pid. No line: "reason unknown"; the log no longer reaching back that
 *   far: said so. lmkd's `killinfo` event lines are not read (no package; their reason number is not AOSP's on the Thor).
 * - Read at the service's start (+[START_DELAY_MS]: a kill storm dies before it, the first start that lives reports it),
 *   [GAME_LEFT_DELAY_MS] after a game leaves the screens, and when the Screen log card is shown; at most one read per
 *   [MIN_GAP_MS], single-flight, on its own thread ([worker]), never polled.
 * - Privacy: Wayfinder, the home apps and the games keep their package and name; any other app is kept as "another app"
 *   (no package, no name), only counted.
 * - Every word of a line, of the card's summary and of the report is in ScreenLog.kt (English, not translated); this file
 *   holds no UI text (PotExtractor leaves it out). Its own preferences file [FILE], runtime state: never in a backup.
 */
internal object MemLog {
    private const val TAG = "ThorMemLog"
    const val FILE = "thor_mem_log"
    private const val K_ENTRIES = "entries"
    private const val K_READ_AT = "read_at"
    private const val K_ROOT = "root_ok"
    const val START_DELAY_MS = 20_000L
    const val GAME_LEFT_DELAY_MS = 5_000L
    const val MIN_GAP_MS = 60_000L
    /** The lmkd lines asked for start this long before the last read (a kill logged a little late is still seen). */
    const val SINCE_BACK_MS = 10 * 60_000L
    /** A root answer file over this is not read (the grep keeps it to tens of KB). */
    private const val MAX_FILE_BYTES = 4L * 1024 * 1024

    enum class Trigger { START, GAME_LEFT, CARD }

    /** Bumped after each read or load (main thread): the Screen log card draws again. */
    val version = mutableIntStateOf(0)
    /** The stored entries, newest first (the last [MemLogRules.KEEP_MS], at most [MemLogRules.MAX]). */
    @Volatile var entries: List<MemLogRules.MemEntry> = emptyList()
        private set
    /** When the last read ran (epoch ms, 0: never). */
    @Volatile var readAt = 0L
        private set
    /** The last read reached the system service (null: not read yet). */
    @Volatile var rootOk: Boolean? = null
        private set

    @Volatile private var app: Context? = null
    @Volatile private var launchers: (() -> Set<String>)? = null
    @Volatile private var isGame: ((String) -> Boolean)? = null
    @Volatile private var loaded = false
    private val thread: HandlerThread by lazy { HandlerThread("ThorMemLog").apply { isDaemon = true; start() } }
    private val worker: Handler by lazy { Handler(thread.looper) }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val busy = AtomicBoolean(false)
    /** elapsedRealtime of the last read (0: none in this process). */
    @Volatile private var lastReadUp = 0L
    private val later = Runnable { read(Trigger.GAME_LEFT) }
    private val atStart = Runnable { read(Trigger.START) }

    /** The service's start (main thread): the stored entries loaded, a read [START_DELAY_MS] later. [launchers]: the home
     *  apps now; [isGame]: the service's own game test (cached). */
    fun start(ctx: Context, launchers: () -> Set<String>, isGame: (String) -> Boolean) {
        app = ctx.applicationContext
        this.launchers = launchers
        this.isGame = isGame
        worker.post { load() }
        worker.removeCallbacks(atStart)
        worker.postDelayed(atStart, START_DELAY_MS)
    }

    /** A game left the screens (main thread): one read [GAME_LEFT_DELAY_MS] later; a pending one is replaced, not added. */
    fun gameLeft() {
        if (app == null) return
        worker.removeCallbacks(later)
        worker.postDelayed(later, GAME_LEFT_DELAY_MS)
    }

    /** The Screen log card is shown (once per showing: its LaunchedEffect). The Hub may run without the service. */
    fun cardShown(ctx: Context) {
        if (app == null) app = ctx.applicationContext
        worker.post { load(); read(Trigger.CARD) }
    }

    /** The card's line: what was closed in the last 24 h (null: nothing). Memory only. */
    fun summary(now: Long = System.currentTimeMillis()): String? =
        ScreenLogRules.memSummary(MemLogRules.group(entries.filter { it.at in (now - MemLogRules.DAY_MS)..now }))

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Worker: the stored entries, once. */
    private fun load() {
        if (loaded) return
        val c = app ?: return
        loaded = true
        runCatching {
            val p = prefs(c)
            entries = MemLogRules.decodeAll(p.getString(K_ENTRIES, null))
            readAt = p.getLong(K_READ_AT, 0L)
            rootOk = if (p.contains(K_ROOT)) p.getBoolean(K_ROOT, false) else null
        }
        main.post { version.intValue++ }
    }

    /** Worker: one read, subject to the gap (a start's or a game's read put off until the gap is over; the card's skipped). */
    private fun read(t: Trigger) {
        val c = app ?: return
        load()
        val up = SystemClock.elapsedRealtime()
        if (lastReadUp != 0L && up - lastReadUp < MIN_GAP_MS) {
            if (t != Trigger.CARD) { worker.removeCallbacks(later); worker.postDelayed(later, MIN_GAP_MS - (up - lastReadUp)) }
            return
        }
        if (!busy.compareAndSet(false, true)) return
        lastReadUp = up
        try { readNow(c, t) } catch (e: Throwable) { Log.w(TAG, "read: ${e.javaClass.simpleName}") } finally { busy.set(false) }
    }

    private fun readNow(c: Context, t: Trigger) {
        val t0 = SystemClock.elapsedRealtime()
        val now = System.currentTimeMillis()
        val own = c.packageName
        val tz = TimeZone.getDefault()
        val exits = ArrayList<MemLogRules.Exit>()
        // 1. Wayfinder's own exits (public API, no root)
        runCatching {
            val am = c.getSystemService(ActivityManager::class.java)
            am.getHistoricalProcessExitReasons(own, 0, 32).filter { it.reason == ApplicationExitInfo.REASON_LOW_MEMORY }.mapTo(exits) {
                MemLogRules.Exit(it.timestamp, own, it.processName ?: own, it.pid, it.reason, it.importance, it.pss, it.rss)
            }
        }
        // 2. Other apps and lmkd's reasons, through the system service
        var kills = emptyList<MemLogRules.LmkKill>()
        var oldest: Long? = null
        var logRead = false
        val root = PServiceBridge.isAvailable()
        var rootRead = false
        if (root) {
            val since = if (rootOk == true && readAt > 0) (readAt - SINCE_BACK_MS) / 1000 else 0L
            rootText(c, since)?.let { text ->
                val p = MemLogRules.parse(text, tz)
                exits += p.exits.filter { it.pkg != own }     // ours from the API above (the same exits)
                kills = p.kills
                oldest = p.oldestLogAt
                logRead = true
                rootRead = true
            }
        }
        // 3. Joined, named, merged, saved
        val recent = exits.filter { it.at >= now - MemLogRules.KEEP_MS }
        val closed = MemLogRules.join(recent, kills.filter { (it.at ?: now) >= now - MemLogRules.KEEP_MS }, oldest, logRead)
        val homes = launchers?.invoke() ?: homesOf(c)
        val game = isGame ?: { p: String -> GameApps.isGame(c, p) }
        val labels = HashMap<String, String>()
        val fresh = closed.map { MemLogRules.entry(it, own, homes, game) { p -> labels.getOrPut(p) { label(c, p) } } }
        val m = MemLogRules.merge(entries, fresh, now)
        entries = m.kept
        readAt = now
        rootOk = rootRead
        runCatching {
            prefs(c).edit().putString(K_ENTRIES, MemLogRules.encodeAll(m.kept)).putLong(K_READ_AT, now).putBoolean(K_ROOT, rootRead).apply()
        }
        // 4. The Screen log: at most one line of each kind per read (a storm is one line)
        MemLogRules.group(m.added.filter { it.who == MemLogRules.Who.WAYFINDER }).firstOrNull()?.let { ScreenLog.memOwn(it) }
        MemLogRules.group(m.added.filter { it.who != MemLogRules.Who.WAYFINDER }).takeIf { it.isNotEmpty() }?.let { ScreenLog.memClosed(it) }
        // 5. 1.5.1 (ram-g, offer): the Gentler memory killer offered once, ever, when it was ours, a home's or a game's
        runCatching { MemGuard.offerAfter(c, m.added, root) }
        main.post { version.intValue++ }
        Log.d(TAG, "read ($t): ${SystemClock.elapsedRealtime() - t0} ms, root=$rootRead exits=${exits.size} kills=${kills.size} new=${m.added.size}")
    }

    /** Worker: the root script's file ([MemLogRules.script]), or null (no answer, a failure: own exits only). */
    private fun rootText(c: Context, sinceSec: Long): String? {
        val out = File(c.cacheDir, "thor_mem.txt")
        val sh = File(c.cacheDir, "thor_mem.sh")
        return try {
            out.delete()
            sh.writeText(MemLogRules.script(out.absolutePath, sinceSec))
            val r = PServiceBridge.exec("sh ${sh.absolutePath}")?.trim()
            if (r == null || !r.startsWith(MemLogRules.OK) || !out.isFile || out.length() > MAX_FILE_BYTES) null else out.readText()
        } catch (e: Exception) {
            Log.w(TAG, "root read: ${e.javaClass.simpleName}"); null
        } finally {
            sh.delete(); out.delete(); File(out.path + ".tmp").delete()
        }
    }

    /** The home apps when the service didn't give them (the Hub without the service). */
    private fun homesOf(c: Context): Set<String> = runCatching {
        c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .mapNotNull { it.activityInfo?.packageName }.toSet()
    }.getOrDefault(emptySet())

    private fun label(c: Context, pkg: String): String = runCatching {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}

/** 1.5.1 (ram-c): the memory kill log's pure rules (MemLogRulesTest): the root script, the parsers, the join, who is kept,
 *  the merge, the stored form and the groups behind the words (the words themselves are in ScreenLog.kt). */
internal object MemLogRules {
    const val OK = "OK"
    const val MARK_EXITS = "== exit-info"
    const val MARK_OLDEST = "== oldest"
    const val MARK_LMK = "== lmk"
    /** An exit and an lmkd line of the same pid this close are the same closing. */
    const val JOIN_MS = 10_000L
    const val DAY_MS = 24 * 60 * 60_000L
    const val KEEP_MS = 7 * DAY_MS
    const val MAX = 200

    /** Why lmkd closed it. Only CRITICAL and STALL are reason strings seen on the Thor; any other text is OTHER,
     *  kept as written. UNKNOWN: no lmkd line while the log covers that time; ROLLED: older than the log's oldest line. */
    enum class Kind { CRITICAL, STALL, OTHER, UNKNOWN, ROLLED }
    enum class Who { WAYFINDER, HOME, GAME, OTHER }

    data class LmkKill(val at: Long?, val process: String, val pkg: String, val pid: Int, val uid: Int, val adj: Int,
                       val rssKb: Long, val swapKb: Long?, val reason: String, val kind: Kind)
    data class Exit(val at: Long, val pkg: String, val process: String, val pid: Int, val reason: Int, val importance: Int?,
                    val pssKb: Long?, val rssKb: Long?)
    data class Parsed(val exits: List<Exit>, val kills: List<LmkKill>, val oldestLogAt: Long?)
    /** One closing before it is named: an exit with its lmkd line, an exit alone, or an lmkd line alone. */
    data class Closed(val at: Long, val pkg: String, val pid: Int, val rssKb: Long?, val adj: Int?, val kind: Kind, val reason: String?)
    /** What is stored. [pkg] and [name] are null for [Who.OTHER] (never kept); [name] is null for Wayfinder too. */
    data class MemEntry(val at: Long, val who: Who, val pkg: String?, val name: String?, val pid: Int, val adj: Int?,
                        val rssKb: Long?, val kind: Kind, val reason: String?)
    data class Merged(val kept: List<MemEntry>, val added: List<MemEntry>)
    /** The entries of one app (or of every other app), behind a line, the summary and the report. */
    data class Group(val who: Who, val pkg: String?, val name: String?, val count: Int, val first: Long, val last: Long,
                     val kinds: Set<Kind>, val raws: Set<String>)

    /** The root script: the exit records (only the lines that matter), the log's oldest line and lmkd's lines since
     *  [sinceSec] (0: all), into [out] (the app's cache), then one answer line "OK <lines>" (pservice returns one line).
     *  [out] is the app's own path: anything else is refused. */
    fun script(out: String, sinceSec: Long): String {
        require(Regex("^/[A-Za-z0-9/._-]+$").matches(out)) { "path" }
        val since = if (sinceSec > 0) " -T '$sinceSec.000'" else ""
        return listOf(
            "cd /",
            "O=$out",
            "{",
            "echo '$MARK_EXITS'",
            "timeout 3 dumpsys activity exit-info 2>/dev/null | grep -E '^ *(package:|ApplicationExitInfo #|timestamp=|process=|importance=)'",
            "echo '$MARK_OLDEST'",
            "timeout 2 logcat -d -b main -v epoch -m 1 2>/dev/null",
            "echo '$MARK_LMK'",
            "timeout 2 logcat -d -b main -v epoch$since -s lowmemorykiller:I 2>/dev/null",
            "} > \$O.tmp 2>/dev/null",
            "chmod 644 \$O.tmp; mv -f \$O.tmp \$O",
            "echo $OK \$(wc -l < \$O)",
        ).joinToString("\n", postfix = "\n")
    }

    private val EPOCH = Regex("""^\s*(\d{9,})\.(\d{1,9})\s""")
    private val KILL = Regex("""Kill '([^']+)' \((\d+)\), uid (\d+), oom_score_adj (-?\d+) to free (\d+)kB rss(?:, (\d+)kB swap)?; reason: (.+)$""")

    /** A `-v epoch` line's time (epoch ms), or null. */
    fun epochOf(line: String): Long? = EPOCH.find(line)?.let { m ->
        val s = m.groupValues[1].toLongOrNull() ?: return null
        s * 1000 + m.groupValues[2].padEnd(3, '0').take(3).toLong()
    }

    fun kindOf(reason: String): Kind = when {
        "critical pressure" in reason -> Kind.CRITICAL
        "not responding" in reason -> Kind.STALL
        else -> Kind.OTHER
    }

    /** One lmkd line (bare, or with `-v epoch`'s prefix), or null (another lmkd line, a header, a cut line). */
    fun parseLmk(line: String): LmkKill? {
        val m = KILL.find(line.trimEnd()) ?: return null
        val g = m.groupValues
        val reason = g[7].trim()
        if (reason.isEmpty()) return null
        return LmkKill(epochOf(line), g[1], g[1].substringBefore(':'), g[2].toIntOrNull() ?: return null, g[3].toIntOrNull() ?: return null,
            g[4].toIntOrNull() ?: return null, g[5].toLongOrNull() ?: return null, g[6].takeIf { it.isNotEmpty() }?.toLongOrNull(),
            reason, kindOf(reason))
    }

    private val TS = Regex("""timestamp=(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3})""")
    private val PID = Regex("""(?<![A-Za-z])pid=(\d+)""")
    private val PROCESS = Regex("""(?<![A-Za-z])process=(\S+)""")
    private val REASON = Regex("""(?<![A-Za-z])reason=(\d+)""")
    private val IMPORTANCE = Regex("""(?<![A-Za-z])importance=(\d+)""")
    private val PSS = Regex("""(?<![A-Za-z])pss=([\d.]+)([KMG]?B)""")
    private val RSS = Regex("""(?<![A-Za-z])rss=([\d.]+)([KMG]?B)""")
    private val PACKAGE = Regex("""^\s*package:\s*(\S+)""")
    const val LOW_MEMORY = 3

    /** "129MB" as kB (KB, MB, GB, B), or null. */
    fun sizeKb(num: String, unit: String): Long? {
        val v = num.toDoubleOrNull() ?: return null
        return when (unit) {
            "B" -> (v / 1024).toLong()
            "KB" -> v.toLong()
            "MB" -> (v * 1024).toLong()
            "GB" -> (v * 1024 * 1024).toLong()
            else -> null
        }
    }

    /** `dumpsys activity exit-info`'s records (AOSP's three-line layout or one line), LOW_MEMORY only. [tz]: the Thor's. */
    fun parseExitInfo(text: String, tz: TimeZone): List<Exit> {
        val out = ArrayList<Exit>()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).apply { timeZone = tz; isLenient = false }
        var pkg: String? = null
        var block = StringBuilder()
        var blockPkg: String? = null
        fun close() {
            val b = block.toString()
            block = StringBuilder()
            val ts = TS.find(b)?.groupValues?.get(1) ?: return
            val at = runCatching { fmt.parse(ts)?.time }.getOrNull() ?: return
            val pid = PID.find(b)?.groupValues?.get(1)?.toIntOrNull() ?: return
            val reason = REASON.find(b)?.groupValues?.get(1)?.toIntOrNull() ?: return
            if (reason != LOW_MEMORY) return
            val process = PROCESS.find(b)?.groupValues?.get(1) ?: blockPkg ?: return
            val size = { r: Regex -> r.find(b)?.let { sizeKb(it.groupValues[1], it.groupValues[2]) } }
            out += Exit(at, blockPkg ?: process.substringBefore(':'), process, pid, reason,
                IMPORTANCE.find(b)?.groupValues?.get(1)?.toIntOrNull(), size(PSS), size(RSS))
        }
        for (line in text.replace("\r\n", "\n").split('\n')) {
            val header = PACKAGE.find(line)
            if (header != null) { close(); pkg = header.groupValues[1]; blockPkg = pkg; continue }
            val starts = "ApplicationExitInfo #" in line || ("timestamp=" in line && TS.containsMatchIn(block))
            if (starts) { close(); blockPkg = pkg }
            block.append(line).append('\n')
        }
        close()
        return out
    }

    /** The root file: split at its marks. */
    fun parse(text: String, tz: TimeZone): Parsed {
        val parts = HashMap<String, StringBuilder>()
        var cur: StringBuilder? = null
        for (line in text.replace("\r\n", "\n").split('\n')) {
            val t = line.trim()
            if (t == MARK_EXITS || t == MARK_OLDEST || t == MARK_LMK) { cur = parts.getOrPut(t) { StringBuilder() }; continue }
            cur?.append(line)?.append('\n')
        }
        val exits = parseExitInfo(parts[MARK_EXITS]?.toString().orEmpty(), tz)
        val oldest = parts[MARK_OLDEST]?.toString().orEmpty().split('\n').firstNotNullOfOrNull { epochOf(it) }
        val kills = parts[MARK_LMK]?.toString().orEmpty().split('\n').mapNotNull { parseLmk(it) }
        return Parsed(exits, kills, oldest)
    }

    /** Exits with their lmkd line (same pid within [JOIN_MS]); an exit without one is UNKNOWN while the log covers its
     *  time, ROLLED when older than [oldestLogAt] (or no log line at all); [logRead] false (no system service): UNKNOWN.
     *  An lmkd line without an exit is kept alone. The same pid within [JOIN_MS] is one closing (the log's repeats). */
    fun join(exits: List<Exit>, kills: List<LmkKill>, oldestLogAt: Long?, logRead: Boolean): List<Closed> {
        val ks = ArrayList<LmkKill>()
        for (k in kills) if (ks.none { it.pid == k.pid && near(it.at, k.at) }) ks += k
        val es = ArrayList<Exit>()
        for (e in exits.sortedByDescending { it.at }) if (es.none { it.pid == e.pid && kotlin.math.abs(it.at - e.at) <= JOIN_MS }) es += e
        val used = HashSet<LmkKill>()
        val out = ArrayList<Closed>()
        for (e in es) {
            val k = ks.firstOrNull { it !in used && it.pid == e.pid && near(it.at, e.at) }
            if (k != null) {
                used += k
                out += Closed(e.at, e.pkg, e.pid, e.rssKb ?: k.rssKb, k.adj, k.kind, k.reason.takeIf { k.kind == Kind.OTHER })
            } else {
                val kind = when {
                    !logRead -> Kind.UNKNOWN
                    oldestLogAt == null || e.at < oldestLogAt -> Kind.ROLLED
                    else -> Kind.UNKNOWN
                }
                out += Closed(e.at, e.pkg, e.pid, e.rssKb, null, kind, null)
            }
        }
        for (k in ks) if (k !in used && k.at != null) out += Closed(k.at, k.pkg, k.pid, k.rssKb, k.adj, k.kind, k.reason.takeIf { k.kind == Kind.OTHER })
        return out.sortedByDescending { it.at }
    }

    /** A kill without a time matches on its pid alone. */
    private fun near(a: Long?, b: Long?): Boolean = a == null || b == null || kotlin.math.abs(a - b) <= JOIN_MS

    /** Who it was: Wayfinder, a home app (before games: Cocoon matches a game prefix), a game, or another app. */
    fun classify(pkg: String?, own: String, launchers: Set<String>, isGame: (String) -> Boolean): Who = when {
        pkg == null -> Who.OTHER
        pkg == own -> Who.WAYFINDER
        pkg in launchers -> Who.HOME
        isGame(pkg) -> Who.GAME
        else -> Who.OTHER
    }

    /** A closing as stored: another app keeps neither its package nor its name. */
    fun entry(c: Closed, own: String, launchers: Set<String>, isGame: (String) -> Boolean, label: (String) -> String): MemEntry {
        val who = classify(c.pkg, own, launchers, isGame)
        val pkg = c.pkg.takeIf { who != Who.OTHER }
        val name = if (who == Who.HOME || who == Who.GAME) pkg?.let(label) else null
        return MemEntry(c.at, who, pkg, name, c.pid, c.adj, c.rssKb, c.kind, c.reason)
    }

    /** [new] into [stored]: newest first, the last [KEEP_MS], at most [MAX]. One already there (the same app and pid within
     *  [JOIN_MS]) is not added again; it takes the new one's reason when it had none. [Merged.added]: the ones not there. */
    fun merge(stored: List<MemEntry>, new: List<MemEntry>, now: Long): Merged {
        val kept = stored.filter { it.at in (now - KEEP_MS)..(now + DAY_MS) }.toMutableList()
        val added = ArrayList<MemEntry>()
        for (n in new) {
            if (n.at !in (now - KEEP_MS)..(now + DAY_MS)) continue
            val i = kept.indexOfFirst { it.who == n.who && it.pkg == n.pkg && it.pid == n.pid && kotlin.math.abs(it.at - n.at) <= JOIN_MS }
            if (i < 0) { kept += n; added += n; continue }
            val old = kept[i]
            val unknown = setOf(Kind.UNKNOWN, Kind.ROLLED)
            if (old.kind in unknown && n.kind !in unknown) kept[i] = old.copy(kind = n.kind, reason = n.reason, adj = n.adj ?: old.adj)
        }
        val out = kept.sortedByDescending { it.at }.take(MAX)
        return Merged(out, added.filter { a -> out.any { it === a } }.sortedBy { it.at })
    }

    fun encode(e: MemEntry): JSONObject = JSONObject().apply {
        put("a", e.at); put("w", e.who.name); put("i", e.pid); put("k", e.kind.name)
        e.pkg?.let { put("p", it) }; e.name?.let { put("n", it) }; e.adj?.let { put("j", it) }
        e.rssKb?.let { put("r", it) }; e.reason?.let { put("t", it) }
    }

    /** One stored entry, or null (a bad one is skipped, never thrown). */
    fun decode(o: JSONObject): MemEntry? = runCatching {
        val who = Who.valueOf(o.getString("w"))
        MemEntry(o.getLong("a"), who, if (who == Who.OTHER) null else o.optString("p").ifEmpty { null },
            if (who == Who.OTHER) null else o.optString("n").ifEmpty { null }, o.getInt("i"),
            if (o.has("j")) o.getInt("j") else null, if (o.has("r")) o.getLong("r") else null,
            Kind.valueOf(o.getString("k")), o.optString("t").ifEmpty { null })
    }.getOrNull()

    fun encodeAll(es: List<MemEntry>): String = JSONArray().also { j -> es.forEach { j.put(encode(it)) } }.toString()

    fun decodeAll(s: String?): List<MemEntry> {
        if (s.isNullOrEmpty()) return emptyList()
        val j = runCatching { JSONArray(s) }.getOrNull() ?: return emptyList()
        return (0 until j.length()).mapNotNull { i -> j.optJSONObject(i)?.let { decode(it) } }
    }

    /** The entries by app (every other app together): Wayfinder, homes, games, others; the most closed first. */
    fun group(es: List<MemEntry>): List<Group> =
        es.groupBy { it.who to (if (it.who == Who.OTHER) null else it.pkg) }.map { (k, v) ->
            Group(k.first, k.second, v.firstNotNullOfOrNull { it.name }, v.size, v.minOf { it.at }, v.maxOf { it.at },
                v.map { it.kind }.toSet(), v.mapNotNull { it.reason }.toSet())
        }.sortedWith(compareBy<Group> { it.who.ordinal }.thenByDescending { it.count })
}

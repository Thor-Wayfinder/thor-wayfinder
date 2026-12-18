package app.wayfinder

/*
 * 1.5.1 (ram-g): the "Gentler memory killer" (tier G of the RAM guard).
 *
 * AYN's lmkd kills apps at adj >= 50 ("critical pressure and device is low on memory") after a 70 ms full memory stall,
 * because its low-memory condition (free Normal zone < 4 x the high watermark) is effectively always true on the Thor; the
 * app in front (adj 0) only after a 400 ms stall. Wayfinder and a bottom screen launcher sit at adj 100, so a game's load
 * kills them (Wayfinder: 9 kills in 15 s on the test Thor, 2026-12-06). A hand-applied fix, verified 2026-12-13: an
 * edited copy of /vendor/etc/perf/perfconfigstore.xml with exactly two values changed (ro.lmk.nstrat_psi_complete_ms
 * 70 -> 700, ro.lmk.psi_scrit_complete_stall_ms 400 -> 900), bind-mounted from a tmpfs folder under /dev, then the perf
 * HAL restarted and lmkd told to read its properties again. Nothing is written to /vendor: a restart undoes it.
 *
 * Everything in this file is pure (PerfConfigEditTest, MemGuardRulesTest): the editor, the mountinfo reading, the start
 * decision, the quiet moment, the numbers, the root scripts and the card's words. The runtime is MemGuard.kt.
 */

/** 1.5.1 (ram-g): the strict editor of perfconfigstore.xml. It changes the two values and nothing else: every other byte
 *  (a BOM, CRLF, spacing, comments) stays as it was. It refuses a file it doesn't know: a key missing, there twice, without
 *  one plain number, or with another value than AYN's (an AYN update, or a file already edited). Pure. */
internal object PerfConfigEdit {
    /** key to (AYN's value, ours). */
    val TARGET: LinkedHashMap<String, Pair<String, String>> = linkedMapOf(
        "ro.lmk.nstrat_psi_complete_ms" to ("70" to "700"),
        "ro.lmk.psi_scrit_complete_stall_ms" to ("400" to "900"),
    )
    /** A bigger file is not the one Wayfinder knows (the Thor's is a few KB). */
    const val MAX_CHARS = 256 * 1024

    enum class Why { TOO_BIG, BINARY, MISSING, DUPLICATE, UNEXPECTED, NO_VALUE }

    sealed class Edit {
        data class Ok(val text: String) : Edit()
        data class Refused(val why: Why, val key: String? = null, val found: String? = null) : Edit()
    }

    /** One key's lookup: its value's digits at [start] until [end] (exclusive). */
    private sealed class Look {
        data class Found(val start: Int, val end: Int, val value: String) : Look()
        object Missing : Look()
        object Duplicate : Look()
        object NoValue : Look()
    }

    private val VALUE = Regex("""(?<=\s)Value="(\d+)"""")

    /** The ranges inside `<!-- ... -->` (the HAL never reads them); an unclosed one runs to the end. */
    private fun comments(xml: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var i = xml.indexOf("<!--")
        while (i >= 0) {
            val e = xml.indexOf("-->", i + 4)
            val end = if (e < 0) xml.length else e + 3
            out += i until end
            if (e < 0) break
            i = xml.indexOf("<!--", end)
        }
        return out
    }

    private fun look(xml: String, key: String, comments: List<IntRange>): Look {
        // the quotes are the boundary ("..._ms_extra" never matches); an attribute starts after a space or a tab
        val rx = Regex("""(?<=\s)Name="${Regex.escape(key)}"""")
        val live = rx.findAll(xml).filter { m -> comments.none { m.range.first in it } }.toList()
        if (live.isEmpty()) return Look.Missing
        if (live.size > 1) return Look.Duplicate
        val at = live[0].range.first
        val open = xml.lastIndexOf('<', at)
        val close = xml.indexOf('>', at)
        if (open < 0 || close < 0) return Look.NoValue
        val element = xml.substring(open, close + 1)
        val values = VALUE.findAll(element).toList()
        if (values.size != 1) return Look.NoValue
        val g = values[0].groups[1]!!
        return Look.Found(open + g.range.first, open + g.range.last + 1, g.value)
    }

    /** The edited text, or why not. */
    fun edit(xml: String): Edit {
        if (xml.length > MAX_CHARS) return Edit.Refused(Why.TOO_BIG)
        if ('\u0000' in xml) return Edit.Refused(Why.BINARY)
        val cs = comments(xml)
        val splices = ArrayList<Pair<Look.Found, String>>()
        for ((key, v) in TARGET) {
            when (val l = look(xml, key, cs)) {
                Look.Missing -> return Edit.Refused(Why.MISSING, key)
                Look.Duplicate -> return Edit.Refused(Why.DUPLICATE, key)
                Look.NoValue -> return Edit.Refused(Why.NO_VALUE, key)
                is Look.Found -> if (l.value != v.first) return Edit.Refused(Why.UNEXPECTED, key, l.value) else splices += l to v.second
            }
        }
        // from the end backwards: the earlier indexes stay valid
        val sb = StringBuilder(xml)
        for ((l, to) in splices.sortedByDescending { it.first.start }) sb.replace(l.start, l.end, to)
        return Edit.Ok(sb.toString())
    }

    /** Each key's value as the HAL would read it (null: missing, twice, or no plain number). */
    fun values(xml: String): Map<String, String?> {
        val cs = comments(xml)
        return TARGET.keys.associateWith { k -> (look(xml, k, cs) as? Look.Found)?.value }
    }

    /** AYN's values (70 and 400). */
    fun isStock(xml: String): Boolean = values(xml) == TARGET.mapValues { it.value.first }
    /** Ours (700 and 900). */
    fun isOurs(xml: String): Boolean = values(xml) == TARGET.mapValues { it.value.second }
}

/** 1.5.1 (ram-g): what sits on perfconfigstore.xml, read from /proc/1/mountinfo (init's: RootCall's namespace). Pure. */
internal object LmkMount {
    const val TARGET = "/vendor/etc/perf/perfconfigstore.xml"
    /** Our copies' folder, on /dev's tmpfs (never under /data: an uninstall would delete the source under a live bind, and
     *  every later bind onto it would be refused until a restart). */
    const val DIR = "/dev/wayfinder_lmk"
    /** Copies per boot (a few KB of RAM each; a copy a mount was made from is never deleted). */
    const val MAX_GENS = 4

    enum class State {
        /** Nothing: AYN's own file. */
        NONE,
        /** One bind, from our copy on /dev. */
        OURS,
        /** Another app's or tool's bind (or a manual one, /dev/wf_lmk): never touched, never stacked on. */
        OTHER,
        /** A bind of a file that was deleted: only a restart clears it. */
        DELETED,
        /** More than one layer: never stacked on. */
        STACKED,
    }

    /** /dev is tmpfs, so a bind from it shows the path inside /dev as its root field. */
    private val OUR_ROOT = Regex("""^/wayfinder_lmk/g\d+/perfconfigstore\.xml$""")

    fun state(mountinfo: String): State {
        val lines = mountinfo.lineSequence().map { it.trim().split(' ') }.filter { it.size > 5 && it[4] == TARGET }.toList()
        if (lines.isEmpty()) return State.NONE
        if (lines.size > 1) return State.STACKED
        val f = lines[0]
        val root = f[3]
        if (root.endsWith("//deleted") || root.endsWith("\\040(deleted)")) return State.DELETED
        val dash = f.indexOf("-")
        val fs = if (dash > 5) f.getOrNull(dash + 1) else null
        return if (OUR_ROOT.matches(root) && fs == "tmpfs") State.OURS else State.OTHER
    }
}

/** 1.5.1 (ram-g): the switch's numbers, its start decision and its quiet moment. Pure (MemGuardRulesTest). */
internal object MemGuardRules {
    /** 1.5.1 (ram-g, offer; 2026-12-13): the one-time notification that offers the switch. Only for a closing in the
     *  last [OFFER_RECENT_MS] of Wayfinder, a home app (the bottom screen's) or a game, never another app; only while the
     *  switch is off and the system service answers (it could not be turned on otherwise); and only if it was never offered:
     *  it is posted once, ever, whatever the answer (a tap, a dismissal, none). Turning the switch either way answers it. */
    const val OFFER_RECENT_MS = 24 * 60 * 60_000L
    /** A quiet moment starts over only when what is on the screens changed ([now] null: a swap, always). */
    fun appsChanged(last: String?, now: String?): Boolean = now == null || now != last
    fun offer(added: List<MemLogRules.MemEntry>, now: Long, wanted: Boolean, offered: Boolean, root: Boolean): Boolean =
        !offered && !wanted && root && added.any { it.who != MemLogRules.Who.OTHER && it.at >= now - OFFER_RECENT_MS }
    /** 1.5.1 (final review): the offer can show: the app's notifications on (Android 13 drops a notify silently without
     *  POST_NOTIFICATIONS or with them blocked) and its channel there and not blocked ([none]: IMPORTANCE_NONE). Not
     *  marked offered otherwise, so a later read can try again. */
    fun canPost(appEnabled: Boolean, channelImportance: Int?, none: Int): Boolean =
        appEnabled && channelImportance != null && channelImportance != none

    /** Elapsed realtime since boot before a re-apply after a restart (sys.boot_completed comes 30 to 60 s in). */
    const val BOOT_DELAY_MS = 5 * 60_000L
    /** Uptime (awake time) an apply must run before it counts as tested: a restart before this turns the switch off. */
    const val STABLE_MS = 30 * 60_000L
    /** No change of the app in front for this long (with the memory pressure read). */
    const val SETTLE_MS = 60_000L
    /** ... and this long when the pressure can't be read. */
    const val SETTLE_NO_PSI_MS = 120_000L
    /** How often a waiting switch looks for its quiet moment (uptime: never wakes the Thor). */
    const val QUIET_RECHECK_MS = 30_000L
    /** Quiet: the last 10 s of /proc/pressure/memory below these (percent of time stalled). */
    const val PSI_FULL_MAX = 1.0
    const val PSI_SOME_MAX = 10.0
    /** How long the perf HAL may take to run again after its restart. */
    const val HAL_WAIT_MS = 10_000L
    /** lmkd reads its properties again this long after the HAL's restart (about 3 s). */
    const val REINIT_AFTER_MS = 3_000L
    /** Applies per boot at most (each restarts the perf HAL). */
    const val MAX_APPLIES_PER_BOOT = 3
    /** The root bridge looked for again this often at the start, at most [ROOT_TRIES] times. */
    const val ROOT_RETRY_MS = 20_000L
    const val ROOT_TRIES = 15
    /** Android's memory kills of Wayfinder counted over this (the card's Off line). */
    const val WEEK_MS = 7 * 24 * 3_600_000L
    /** pservice drops a longer command silently: longer ones go in a script file. */
    const val EXEC_MAX = 300

    const val HAL_SVC = "perf-hal-2-3"
    const val LMKD_SVC = "lmkd"

    enum class Phase { NONE, APPLYING, STABLE, REVERTING }

    /** What the last apply or revert got to, written to disk before each step ([boot]: Settings.Global.BOOT_COUNT;
     *  [atUptime]: when the apply began; [verified]: the HAL restarted, lmkd told, and the file read back as ours). */
    data class Marker(val phase: Phase = Phase.NONE, val boot: Int = -1, val atUptime: Long = 0L, val verified: Boolean = false)

    /** What the card shows. */
    enum class State { OFF, WAITING_BOOT, WAITING_QUIET, WORKING, ON, REVERTING, BLOCKED_OTHER, BLOCKED_DELETED, REFUSED_FILE,
        NO_ROOT, FAILED, STUCK_ON, CRASH_OFF }

    sealed class Start {
        /** The last boot ended within [STABLE_MS] of an apply (whatever the reason) that had never reached STABLE since the
         *  user turned the switch on: the switch off, and the note. 1.5.1 (final review): a re-apply after a stable boot (each
         *  boot's automatic one) never turns it off ([atStart]'s `tested`). */
        object TurnOffCrashed : Start()
        /** Ours is mounted but the HAL restart, lmkd and the check never happened (Wayfinder was killed): do them now. */
        object Finish : Start()
        /** Ours, mounted and checked (Wayfinder was killed or updated): on, the stable mark [remainingMs] later. */
        data class ResumeStable(val remainingMs: Long) : Start()
        /** A revert stopped after its unmount: the HAL restart and lmkd again. */
        object FinishRevert : Start()
        /** Ours is mounted and the switch is off (cleared data, a lost setting): take it off. */
        object Revert : Start()
        /** Wanted and nothing mounted: apply after the boot delay, at a quiet moment. */
        object ApplyLater : Start()
        /** Wanted, but something that isn't ours sits on the file. */
        data class Blocked(val state: LmkMount.State) : Start()
        /** Nothing to do. */
        object Idle : Start()
    }

    /** The previous boot's marker: another boot count, or the uptime went back (BOOT_COUNT unreadable). */
    fun otherBoot(m: Marker, bootNow: Int, uptimeNow: Long): Boolean = m.boot != bootNow || uptimeNow < m.atUptime

    /** [tested]: 1.5.1 (final review): an apply reached STABLE since the user last turned the switch on (cleared only by
     *  that turn-on). The crash guard is armed only before then: every boot re-applies, and a short session after that
     *  automatic re-apply (under [STABLE_MS] of awake time, then a restart) is no crash of the setting. */
    fun atStart(wanted: Boolean, m: Marker, bootNow: Int, uptimeNow: Long, mount: LmkMount.State, tested: Boolean): Start {
        val other = otherBoot(m, bootNow, uptimeNow)
        if (wanted && !tested && m.phase == Phase.APPLYING && other) return Start.TurnOffCrashed
        return when (mount) {
            LmkMount.State.OURS -> when {
                !wanted -> Start.Revert
                m.phase == Phase.APPLYING && !other && m.verified -> Start.ResumeStable(stableLeftMs(m, uptimeNow))
                m.phase == Phase.STABLE && !other -> Start.ResumeStable(0)
                else -> Start.Finish
            }
            LmkMount.State.NONE -> when {
                m.phase == Phase.REVERTING && !other -> Start.FinishRevert
                wanted -> Start.ApplyLater
                else -> Start.Idle
            }
            else -> if (wanted) Start.Blocked(mount) else Start.Idle
        }
    }

    data class Psi(val some10: Double, val full10: Double)

    private val AVG10 = Regex("""avg10=([0-9]+(?:\.[0-9]+)?)""")

    /** "some avg10=0.12 avg60=… total=…" and "full avg10=…" (null: unreadable). */
    fun parsePsi(someLine: String?, fullLine: String?): Psi? {
        val s = someLine?.trim()?.takeIf { it.startsWith("some ") }?.let { AVG10.find(it)?.groupValues?.get(1)?.toDoubleOrNull() } ?: return null
        val f = fullLine?.trim()?.takeIf { it.startsWith("full ") }?.let { AVG10.find(it)?.groupValues?.get(1)?.toDoubleOrNull() } ?: return null
        return Psi(s, f)
    }

    /** The PSI command's one line: the two lines joined by " | " ([PSI]). */
    fun parsePsi(joined: String?): Psi? {
        val parts = joined?.split('|') ?: return null
        if (parts.size != 2) return null
        return parsePsi(parts[0], parts[1])
    }

    /** A quiet moment: the screen on, no change of the app in front for a while (an app that settled in front is fine:
     *  "never while one opens", not "never while playing"), and little memory pressure. */
    fun quiet(screenOn: Boolean, msSinceTopChange: Long, psi: Psi?): Boolean {
        if (!screenOn) return false
        if (psi == null) return msSinceTopChange >= SETTLE_NO_PSI_MS
        return msSinceTopChange >= SETTLE_MS && psi.full10 < PSI_FULL_MAX && psi.some10 < PSI_SOME_MAX
    }

    fun bootReady(elapsedSinceBootMs: Long): Boolean = elapsedSinceBootMs >= BOOT_DELAY_MS

    /** Uptime left before an apply counts as stable (0 to [STABLE_MS]). */
    fun stableLeftMs(m: Marker, uptimeNow: Long): Long = (STABLE_MS - (uptimeNow - m.atUptime)).coerceIn(0, STABLE_MS)

    /** 1.5.1 (review): the stable mark is tried again this long after the system service gave no mount read, the first
     *  [STABLE_RETRIES] times; after that every [STABLE_RETRY_SLOW_MS] (one root call per 10 min) while the service runs. */
    const val STABLE_RETRY_MS = 60_000L
    const val STABLE_RETRIES = 10
    const val STABLE_RETRY_SLOW_MS = 10 * 60_000L

    /** 1.5.1 (review): when to try the stable mark again after no mount read: null once the service stopped, else
     *  [STABLE_RETRY_MS] while [tries] (retries so far) is under [STABLE_RETRIES], then [STABLE_RETRY_SLOW_MS]. Without it
     *  an APPLYING marker stayed after a missed read and the next boot turned the switch off as a crash, even after days
     *  of running fine; it never gives up, as giving up would bring back that false crash. */
    fun stableRetryMs(started: Boolean, tries: Int): Long? = when {
        !started -> null
        tries < STABLE_RETRIES -> STABLE_RETRY_MS
        else -> STABLE_RETRY_SLOW_MS
    }

    fun budgetLeft(appliesThisBoot: Int): Boolean = appliesThisBoot < MAX_APPLIES_PER_BOOT

    /** Android's memory kills of Wayfinder in the last week: [exits] as (reason, timestamp), [lowMemory] the reason's code
     *  (ApplicationExitInfo.REASON_LOW_MEMORY). */
    fun killsThisWeek(exits: List<Pair<Int, Long>>, lowMemory: Int, nowMs: Long): Int =
        exits.count { (r, at) -> r == lowMemory && at in (nowMs - WEEK_MS)..nowMs }

    /** The card's line. [wanted]: the switch. [kills]: Android's memory kills of Wayfinder this week (null: unknown). */
    fun line(state: State, wanted: Boolean, kills: Int?): String = when (state) {
        State.OFF -> if (wanted) MemGuardWords.WAITING_QUIET else MemGuardWords.off(kills)
        State.WAITING_BOOT -> MemGuardWords.WAITING_BOOT
        State.WAITING_QUIET -> MemGuardWords.WAITING_QUIET
        State.WORKING -> MemGuardWords.WORKING
        State.REVERTING -> MemGuardWords.REVERTING
        State.ON -> MemGuardWords.ON
        State.NO_ROOT -> if (wanted) MemGuardWords.NO_ROOT else MemGuardWords.off(kills)
        State.REFUSED_FILE -> MemGuardWords.REFUSED_FILE
        State.BLOCKED_OTHER -> MemGuardWords.BLOCKED_OTHER
        State.BLOCKED_DELETED -> MemGuardWords.BLOCKED_DELETED
        State.FAILED -> MemGuardWords.FAILED
        State.STUCK_ON -> MemGuardWords.STUCK_ON
        State.CRASH_OFF -> MemGuardWords.CRASH_OFF
    }

    // ── the root scripts (pure strings; § stands for the shell's dollar) ──

    private fun sh(s: String): String = s.trimMargin().replace('§', '$')

    /** One line: "<some line> | <full line>" (pservice returns only the first line). */
    const val PSI = "echo \$(grep some /proc/pressure/memory) '|' \$(grep full /proc/pressure/memory)"
    /** One line: the HAL's and lmkd's init states ("running running"). */
    const val SERVICES = "echo \$(getprop init.svc.$HAL_SVC) \$(getprop init.svc.$LMKD_SVC)"
    const val HAL_RESTART = "setprop ctl.restart $HAL_SVC"
    const val HAL_STATE = "getprop init.svc.$HAL_SVC"
    const val LMKD_REINIT = "setprop lmkd.reinit 1"

    /** init's mountinfo into [out] (readable by the app): OK. */
    fun mountinfoCmd(out: String): String = "cat /proc/1/mountinfo > $out; chmod 644 $out; echo OK"
    /** The file as the HAL reads it now (init's namespace: through the mount) into [out]: OK. */
    fun snapshotCmd(out: String): String = "cat ${LmkMount.TARGET} > $out; chmod 644 $out; echo OK"

    /** The checks and the stock copy: READY, or ENFORCING / NOHAL / NOLMKD / NOFILE / NOCOPY. [c]: the app's cache folder. */
    fun prepScript(c: String): String = sh("""
        |cd /
        |[ "§(getenforce)" = Permissive ] || { echo ENFORCING; exit 0; }
        |[ "§(getprop init.svc.$HAL_SVC)" = running ] || { echo NOHAL; exit 0; }
        |[ "§(getprop init.svc.$LMKD_SVC)" = running ] || { echo NOLMKD; exit 0; }
        |T=${LmkMount.TARGET}
        |[ -f §T ] || { echo NOFILE; exit 0; }
        |rm -f $c/lmk_stock.xml $c/lmk_mi.txt
        |cat §T > $c/lmk_stock.xml && chmod 644 $c/lmk_stock.xml || { echo NOCOPY; exit 0; }
        |cat /proc/1/mountinfo > $c/lmk_mi.txt; chmod 644 $c/lmk_mi.txt
        |echo READY
        |""")

    /** The fresh copy on /dev and the bind: OK, or one line "MOUNTFAIL <what> <first error line>" (layer: something is on
     *  the file now; changed: the file isn't the one edited; stage: [LmkMount.MAX_GENS] copies this boot; copy; bind). The
     *  copy is marked `.bound` before its mount and never deleted after (the undo trap); `--bind` keeps the bind
     *  non-recursive. The perf HAL is restarted by the app afterwards, in short calls (never one long script with sleeps:
     *  pservice runs one command at a time). */
    fun mountScript(c: String): String = sh("""
        |cd /
        |W=${LmkMount.DIR}
        |T=${LmkMount.TARGET}
        |grep -q " §T " /proc/1/mountinfo && { echo "MOUNTFAIL layer"; exit 0; }
        |cmp -s §T $c/lmk_stock.xml || { echo "MOUNTFAIL changed"; exit 0; }
        |mkdir -p §W
        |for g in §W/g*; do [ -d §g ] && [ ! -e §g/.bound ] && rm -rf §g; done
        |n=1; while [ -e §W/g§n ]; do n=§((n+1)); done
        |[ §n -le ${LmkMount.MAX_GENS} ] || { echo "MOUNTFAIL stage"; exit 0; }
        |G=§W/g§n; mkdir -p §G
        |cp $c/lmk_wf.xml §G/perfconfigstore.xml 2>§W/err && cmp -s $c/lmk_wf.xml §G/perfconfigstore.xml || { echo "MOUNTFAIL copy §(head -n 1 §W/err)"; exit 0; }
        |chmod 755 §G; chmod 644 §G/perfconfigstore.xml; chown 0:0 §G/perfconfigstore.xml
        |chcon u:object_r:vendor_configs_file:s0 §G/perfconfigstore.xml 2>/dev/null
        |touch §G/.bound
        |mount --bind §G/perfconfigstore.xml §T 2>§W/err || { rm -f §G/.bound; echo "MOUNTFAIL bind §(head -n 1 §W/err)"; exit 0; }
        |echo OK
        |""")

    /** Our bind off: OK (gone), NONE (nothing on the file), NOTOURS (not ours, or more than one layer: left alone), STUCK
     *  (still there). The copy stays on /dev (never deleted after a mount; a restart clears /dev). */
    fun unmountScript(): String = sh("""
        |cd /
        |T=${LmkMount.TARGET}
        |M=§(grep " §T " /proc/1/mountinfo)
        |[ -z "§M" ] && { echo NONE; exit 0; }
        |[ "§(grep -c " §T " /proc/1/mountinfo)" = 1 ] || { echo NOTOURS; exit 0; }
        |case "§M" in *" /wayfinder_lmk/g"*"/perfconfigstore.xml §T "*" - tmpfs "*) ;; *) echo NOTOURS; exit 0;; esac
        |umount §T 2>/dev/null
        |grep -q " §T " /proc/1/mountinfo && { echo STUCK; exit 0; }
        |echo OK
        |""")

    /** A script's answer for the log: one line, never a path under /data (the package's name is in it). */
    fun forLog(r: String?): String =
        r?.lineSequence()?.firstOrNull()?.replace(Regex("""/data\S*"""), "/data/…")?.take(160)?.ifBlank { "(empty)" } ?: "no answer"
}

/** 1.5.1 (ram-g): the card's words (translated where drawn). Plain, no dashes. */
object MemGuardWords {
    const val OFF = "Off: Android closes apps the way AYN set it up"
    const val OFF_ONCE = "Off: Android closed Wayfinder for memory once this week. Turning this on may help"
    fun offTimes(n: Int): String = "Off: Android closed Wayfinder for memory $n times this week. Turning this on may help"
    /** The Off line: with Android's own count of Wayfinder's memory kills this week, when there were some. */
    fun off(kills: Int?): String = when {
        kills == null || kills <= 0 -> OFF
        kills == 1 -> OFF_ONCE
        else -> offTimes(kills)
    }
    const val WAITING_BOOT = "On: it starts a few minutes after the Thor starts"
    const val WAITING_QUIET = "On: it starts at a quiet moment"
    const val WORKING = "Turning it on…"
    const val REVERTING = "Turning it off…"
    const val ON = "On: Android waits longer before closing apps"
    const val NO_ROOT = "Needs the Thor's system service: see System access above"
    const val REFUSED_FILE = "Can't turn on: this Thor's memory settings aren't the ones Wayfinder knows"
    const val BLOCKED_OTHER = "Can't turn on: another app or tool changed this setting. A restart of the Thor clears it"
    const val BLOCKED_DELETED = "Can't turn on until the Thor restarts"
    const val FAILED = "Couldn't turn on, so nothing was changed. Try again later"
    const val STUCK_ON = "Still on: it couldn't be turned off. A restart of the Thor turns it off"
    const val CRASH_OFF = "Turned off: the Thor restarted soon after it was set. Turn it on again if you restarted it yourself"

    /** 1.5.1 (ram-g, offer): the one-time notification ([MemGuardRules.offer]). */
    const val OFFER_TITLE = "Android closed an app to free memory"
    const val OFFER_TEXT = "Gentler memory killer can make Android wait longer before it closes apps. Tap to see it."

    /** Help & status's question. */
    const val FIX_Q = "Apps close by themselves during games"
    const val FIX_A = "Android closes apps when memory looks short, and on the Thor it does so very quickly. Gentler memory killer makes it wait longer."
}

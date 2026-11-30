package app.wayfinder

import android.util.Log

/**
 * FPS counter — runs INSIDE the root input helper (app_process, uid 0).
 *
 * Counts the frames SurfaceFlinger actually presented for an app's layers during the
 * last second: `dumpsys SurfaceFlinger --latency <layer>` lists the last 128 frames
 * (desired-present, ACTUAL-present, frame-ready, in System.nanoTime() ns). That's the
 * real on-screen rate for GL/Vulkan games too — not an app's self-reported number.
 * The app's busiest layer wins (a game's SurfaceView "(BLAST)" layer, not its idle UI).
 * Two apps at once: the one on the top screen and the one on the bottom screen.
 * Verified: RetroArch 60.1 fps; Minecraft 60 (its frames are on the SurfaceView BLAST layer).
 *
 * b18j (D1 option C, device b18v v2): a slot can also be KEPT on one surface ([watch]'s keep): the layer that drew the most
 * when the keep was asked (the look before the ask, else the first look with frames), followed by name ([LayerPick]). Its
 * count is sent after the busiest's: `F <top> <bottom> <kept top> <kept bottom>`. Eden's game surface stopped under Game
 * controls while its window layer drew 2 frames at its onResume (its paused screen redrawn): the busiest layer read that as
 * "the game draws again", and the "paused itself" pill never came.
 *
 * 1.5-beta3 (step P): a slot can also ask for its frame gaps (the quick panel's Frame rate card):
 * two more words on the `F` command, `<detail top 0|1> <detail bottom 0|1>`, which an older helper ignores. For the busiest
 * layer of such a slot, the gaps between its NEW frames (deduplicated by the last present time seen) go before the `F` line as
 * `H <slot> <layer tag> <tenths of a ms>:<count>,...` ([FpsWire]): no extra `dumpsys`, about 20 bytes a second.
 */
object FpsSampler {
    private const val TAG = "ThorFps"
    /** What to count: the package per slot (top, bottom) and whether that slot is kept on one surface. */
    private class Want(val pkgs: List<String?>, val keep: List<Boolean>, val detail: List<Boolean> = listOf(false, false))
    @Volatile private var want = Want(listOf(null, null), listOf(false, false))
    private var thread: Thread? = null
    var send: ((String) -> Unit)? = null

    /** `F <top pkg|-> [<bottom pkg|->] [<keep top 0|1> <keep bottom 0|1>] [<detail top 0|1> <detail bottom 0|1>]`. */
    fun watch(top: String?, bottom: String? = null, keepTop: Boolean = false, keepBottom: Boolean = false,
              detailTop: Boolean = false, detailBottom: Boolean = false) {
        fun clean(p: String?) = p?.takeIf { it.isNotBlank() && it != "-" }
        val pkgs = listOf(clean(top), clean(bottom))
        want = Want(pkgs, listOf(keepTop && pkgs[0] != null, keepBottom && pkgs[1] != null),
            listOf(detailTop && pkgs[0] != null, detailBottom && pkgs[1] != null))
        if (pkgs.any { it != null } && thread?.isAlive != true) {
            thread = Thread { loop() }.apply { isDaemon = true; start() }
        }
    }

    private fun sh(cmd: String): List<String> = runCatching {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readLines().also { p.waitFor() }
    }.getOrDefault(emptyList())

    private fun loop() {
        val layers = arrayOf(emptyList<String>(), emptyList())
        val layersFor = arrayOfNulls<String>(2)
        val layersAt = LongArray(2)
        // b18j: the surface each slot is kept on (package, layer name without its id), and the previous look's counts per layer
        val kept = arrayOfNulls<Pair<String, String>>(2)
        val last = arrayOfNulls<Map<String, Int>>(2)
        val lastFor = arrayOfNulls<String>(2)
        val lastAt = LongArray(2)
        // 1.5-beta3 (step P): per slot, the layer whose gaps are sent (its name without the id) and its last present time seen
        val gapLayer = arrayOfNulls<String>(2)
        val gapSeen = LongArray(2)
        while (true) {
            val w = want
            val watch = w.pkgs
            if (watch.all { it == null }) { thread = null; return }   // stopped; watch() starts a new loop
            val now = System.nanoTime()
            val out = IntArray(2) { -1 }
            val outKept = IntArray(2) { -1 }
            var all: List<String>? = null
            val gapLines = StringBuilder()
            for (i in 0..1) {
                val p = watch[i]
                if (p == null || !w.detail[i] || lastFor[i] != p) { gapLayer[i] = null; gapSeen[i] = 0L }
                if (p == null) { kept[i] = null; last[i] = null; lastFor[i] = null; continue }
                if (!w.keep[i] || kept[i]?.first != p) kept[i] = null
                // a keep just asked: the layer that drew the most at the look before (the second before the ask), when fresh
                if (w.keep[i] && kept[i] == null && lastFor[i] == p && now - lastAt[i] <= 1_500_000_000L)
                    kept[i] = LayerPick.lead(last[i])?.let { p to LayerPick.base(it) }
                // Re-list the layers every 5 s — or at once when nothing was counted: a game
                // that rebuilds its surface (entering a level) gets a NEW layer, and the old
                // name would read "idle" until the next refresh.
                if (p != layersFor[i] || now - layersAt[i] > 5_000_000_000L) {
                    all = all ?: sh("dumpsys SurfaceFlinger --list").map { it.trim() }
                    layers[i] = all.filter {
                        it.contains(p) && !it.startsWith("ActivityRecord") && !it.contains("InputSink") &&
                            !it.contains("Bounds for") && !it.startsWith("Background for") && !it.startsWith("Surface(")
                    }
                    layersFor[i] = p; layersAt[i] = now
                }
                val counts = LinkedHashMap<String, Int>()
                val times = HashMap<String, List<Long>>()
                for (l in layers[i]) {
                    val ts = sh("dumpsys SurfaceFlinger --latency '${l.replace("'", "")}'").drop(1).mapNotNull {
                        it.trim().split(Regex("\\s+")).getOrNull(1)?.toLongOrNull()?.takeIf { v -> v in 1 until Long.MAX_VALUE / 2 }
                    }
                    counts[l] = ts.count { now - it in 0..1_000_000_000L }
                    if (w.detail[i]) times[l] = ts
                }
                // 1.5-beta3 (step P): the busiest layer's new frame gaps; another layer than last time starts over (no bridge)
                // review fix: the layer stays while it still draws about as much (two surfaces at ~60, a DS emulator's
                // screens, swapped the lead each second and the card's minute kept starting again)
                if (w.detail[i]) LayerPick.gapLayer(gapLayer[i], counts)?.let { lead ->
                    val base = LayerPick.base(lead)
                    if (base != gapLayer[i]) { gapLayer[i] = base; gapSeen[i] = 0L }
                    val (gaps, seen) = FrameGaps.next(times[lead].orEmpty(), gapSeen[i], now)
                    gapSeen[i] = seen
                    gapLines.append(FpsWire.hLine(i, FpsWire.tag(base), FrameGaps.histogram(gaps)))
                }
                val best = counts.values.maxOrNull() ?: 0
                if (best == 0) layersAt[i] = 0L   // look for a new surface next time
                out[i] = best
                if (w.keep[i]) {
                    if (kept[i] == null) kept[i] = LayerPick.lead(counts)?.let { p to LayerPick.base(it) }
                    outKept[i] = LayerPick.count(counts, kept[i]?.second)
                    // the kept surface drew nothing: list again next time too — made again, it has a new layer (a new id)
                    if (outKept[i] == 0) layersAt[i] = 0L
                }
                last[i] = counts; lastFor[i] = p; lastAt[i] = now
            }
            send?.invoke(gapLines.toString() + "F ${out[0]} ${out[1]}" + (if (w.keep.any { it }) " ${outKept[0]} ${outKept[1]}" else "") + "\n")
            val spent = (System.nanoTime() - now) / 1_000_000
            Thread.sleep((1000 - spent).coerceIn(200, 1000))
        }
    }

    init { Log.d(TAG, "ready") }
}

/**
 * b18j (D1 option C): which of an app's layers a kept count follows. Pure (D1RulesTest). A layer is named
 * `<what>#<id>`; the id changes when the app makes the surface again (a level loaded, its window recreated), the rest stays.
 */
internal object LayerPick {
    /** [name] without its trailing `#<id>`. */
    fun base(name: String): String = name.replace(Regex("#\\d+$"), "")

    /** The layer that drew the most in [counts] (the first one on a tie, in the list's order); null when none drew. */
    fun lead(counts: Map<String, Int>?): String? = counts?.entries?.filter { it.value > 0 }?.maxByOrNull { it.value }?.key

    /**
     * 1.5-beta3 review fix (step P): the layer whose frame gaps are sent. The one followed before ([prev], a [base] name)
     * stays while one of its layers drew at least half the busiest's frames; else the busiest ([lead]). Two surfaces drawing
     * about the same (59 / 60 / 61) no longer swap each second. null = none drew.
     */
    fun gapLayer(prev: String?, counts: Map<String, Int>): String? {
        val lead = lead(counts) ?: return null
        if (prev == null) return lead
        val own = counts.entries.filter { base(it.key) == prev && it.value > 0 }.maxByOrNull { it.value } ?: return lead
        return if (own.value * 2 >= counts.getValue(lead)) own.key else lead
    }

    /** The frames of the surface kept as [kept] (a [base] name): the most among the layers of that name. No layer of that name
     *  any more, or nothing kept yet: the busiest layer, the plain count. */
    fun count(counts: Map<String, Int>, kept: String?): Int {
        val own = if (kept == null) emptyList() else counts.filterKeys { base(it) == kept }.values.toList()
        return (own.ifEmpty { counts.values }).maxOrNull() ?: 0
    }
}

/**
 * 1.5-beta3 (step P): the gaps between an app's frames, from the present times of one `--latency` dump. Pure (FpsStatsTest).
 * Times are in ns; gaps in tenths of a millisecond (16.7 ms at 60 Hz = 167; whole milliseconds read 60 Hz as 58.8).
 */
internal object FrameGaps {
    /** The new frames of [ts] (after [lastSeen]; on a first look ([lastSeen] 0) only the last second's, as the count) and the
     *  gaps between them, the first one from the last frame seen when the dump still holds it: when every frame of the dump is
     *  new, frames were missed between the looks and that gap would be invented. Returns (gaps, the new last seen). */
    fun next(ts: List<Long>, lastSeen: Long, now: Long): Pair<List<Int>, Long> {
        val sorted = ts.sorted()
        val fresh = sorted.filter { it > lastSeen && (lastSeen > 0L || now - it in 0..1_000_000_000L) }
        if (fresh.isEmpty()) return emptyList<Int>() to maxOf(lastSeen, sorted.lastOrNull() ?: 0L)
        val before = if (lastSeen > 0L) sorted.lastOrNull { it <= lastSeen } else null
        val chain = listOfNotNull(before) + fresh
        val gaps = chain.zipWithNext { a, b -> ((b - a + 50_000L) / 100_000L).coerceIn(0L, MAX_TENTHS.toLong()).toInt() }
        return gaps to fresh.last()
    }

    /** Gaps → (tenths of a ms → how many), shortest first. */
    fun histogram(gaps: List<Int>): Map<Int, Int> = gaps.groupingBy { it }.eachCount().toSortedMap()

    /** The longest gap sent: 100 s (a longer one is a pause, never a frame). */
    const val MAX_TENTHS = 1_000_000
}

/** 1.5-beta3 (step P): the frame-rate wire between the app and the root helper. Pure (FpsStatsTest). */
internal object FpsWire {
    /** What follows `F <top> <bottom>`: the keep pair (b18j) when a slot is kept or a detail is asked; the detail pair only
     *  when asked. Nothing asked = the command an older build sent (an older helper reads the first four words only). */
    fun tail(keepTop: Boolean, keepBottom: Boolean, detailTop: Boolean, detailBottom: Boolean): String {
        fun b(v: Boolean) = if (v) 1 else 0
        return when {
            detailTop || detailBottom -> " ${b(keepTop)} ${b(keepBottom)} ${b(detailTop)} ${b(detailBottom)}"
            keepTop || keepBottom -> " ${b(keepTop)} ${b(keepBottom)}"
            else -> ""
        }
    }

    /** A layer's tag: its name (without its id) hashed, so no app's text crosses the socket. */
    fun tag(base: String): String = Integer.toHexString(base.hashCode())

    /** `H <slot> <tag> <gap>:<count>,...` (`-` = no new frame), one line. Three words after H: an older app (which never asks
     *  for it) would skip a line of fewer than four words anyway. */
    fun hLine(slot: Int, tag: String, hist: Map<Int, Int>): String =
        "H $slot $tag ${if (hist.isEmpty()) "-" else hist.entries.joinToString(",") { "${it.key}:${it.value}" }}\n"

    /** An `H` line's words: (slot, tag, histogram); null = not one (a bad slot, tag or entry: the whole line is dropped). */
    fun parseH(p: List<String>): Triple<Int, String, Map<Int, Int>>? {
        if (p.size != 4 || p[0] != "H") return null
        val slot = p[1].toIntOrNull()?.takeIf { it in 0..1 } ?: return null
        val tag = p[2].takeIf { TAG.matches(it) } ?: return null
        if (p[3] == "-") return Triple(slot, tag, emptyMap())
        val entries = p[3].split(',')
        if (entries.size > 400) return null
        val out = java.util.TreeMap<Int, Int>()
        for (e in entries) {
            val kv = e.split(':').takeIf { it.size == 2 } ?: return null
            val gap = kv[0].toIntOrNull()?.takeIf { it in 0..FrameGaps.MAX_TENTHS } ?: return null
            val n = kv[1].toIntOrNull()?.takeIf { it in 1..10_000 } ?: return null
            out[gap] = (out[gap] ?: 0) + n
        }
        return Triple(slot, tag, out)
    }

    private val TAG = Regex("[0-9a-f]{1,8}")
}

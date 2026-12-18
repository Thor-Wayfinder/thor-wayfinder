package app.wayfinder

import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt

/**
 * 1.5-beta3 (step P): one screen's last minute of frames, for the quick panel's Frame rate
 * card. Fed one look a second by the root helper ([FpsSampler]): the frame count, and (a helper that sends them, only when the
 * card asked) the gaps between the frames, in tenths of a millisecond ([FrameGaps], [FpsWire]). Pure (FpsStatsTest).
 *
 * - **Average** = frames ÷ the time they took, from the gaps (the counts' mean with an older helper).
 * - **Lowest** = the rate of the slowest 1 % of the frames: plain words for gamers' "1 % low". Only from the gaps: an older
 *   helper sends none, and the card then hides it.
 * - A gap over 1 s is a pause or a loading screen, not a slow frame: left out of both.
 * - An idle second (nothing drawn) is a gap in the graph, and left out of the average.
 * - Another layer counted (the game's menu surface vs its game surface): the minute starts again.
 */
class FpsStats(private val capacity: Int = 60) {
    /** One look: the frame count of the last second, and its gaps (null = none sent for it). */
    class Second(val rate: Int, val gaps: Map<Int, Int>?)

    private val secs = ArrayDeque<Second>()
    private var pending: MutableMap<Int, Int>? = null

    /** The app counted ("" = not known yet). */
    var app: String? = null
        private set
    /** The layer the gaps come from ([FpsWire.tag]). */
    var layer: String? = null
        private set
    /** Gaps were sent since the minute began: "Lowest" can be shown. */
    var detail = false
        private set
    /** When the last look came (the caller's clock, ms); 0 = never. */
    var lastAt = 0L
        private set
    /** The minute began as the panel opened (the counter wasn't counting this app): "since the panel opened". Review fix
     *  (step P): set by each opening (true only when that opening started the minute), false after any other new minute. */
    var sincePanel = false

    /** Start again for [app] (the panel opened over another app, or nothing counted it lately). */
    fun reset(app: String?) {
        secs.clear(); pending = null; layer = null; detail = false; lastAt = 0L; this.app = app; sincePanel = false
    }

    /** A look's gaps (before its count). Another layer than before: the minute starts again (not at the panel's opening). */
    fun gaps(tag: String, hist: Map<Int, Int>) {
        if (layer != null && tag != layer) { secs.clear(); pending = null; sincePanel = false }
        layer = tag; detail = true
        val p = pending ?: HashMap<Int, Int>().also { pending = it }
        for ((k, v) in hist) p[k] = (p[k] ?: 0) + v
    }

    /** A look's count for [app] at [at] ms; -1 = this screen isn't counted (nothing kept). Another app: a new minute. */
    fun look(app: String?, rate: Int, at: Long) {
        if (rate < 0 || app == null) { pending = null; return }
        if (app != this.app) {
            // a new minute; this look's gaps (sent just before it) are already the new app's
            val p = pending; val l = layer; val d = detail
            reset(app); pending = p; layer = l; detail = d
        }
        secs.addLast(Second(rate, if (detail) pending.orEmpty() else null))
        pending = null
        while (secs.size > capacity) secs.removeFirst()
        lastAt = at
    }

    val seconds get() = secs.size
    /** A whole minute is known. */
    val minuteKnown get() = secs.size >= capacity
    /** The last second's rate; null = none yet. */
    fun current(): Int? = secs.lastOrNull()?.rate
    fun idleSeconds(): Int = secs.count { it.rate == 0 }

    /** The frames' gaps of the minute that count (a gap over 1 s left out), as (tenths → count). */
    private fun allGaps(): java.util.TreeMap<Int, Int> {
        val m = java.util.TreeMap<Int, Int>()
        for (s in secs) s.gaps?.forEach { (k, v) -> if (k in 1..MAX_GAP) m[k] = (m[k] ?: 0) + v }
        return m
    }

    /** Frames per second over the minute; null = nothing drawn yet. */
    fun average(): Int? {
        val g = allGaps()
        val frames = g.values.sum()
        if (frames > 0) return (10_000.0 * frames / g.entries.sumOf { it.key.toLong() * it.value }).roundToInt()
        val drawn = secs.filter { it.rate > 0 }
        return if (drawn.isEmpty()) null else drawn.map { it.rate }.average().roundToInt()
    }

    /** The rate of the slowest 1 % of the minute's frames (at least one frame); null = no gaps (an older helper). */
    fun lowest(): Int? {
        if (!detail) return null
        val g = allGaps()
        val frames = g.values.sum()
        if (frames == 0) return null
        var want = maxOf(1, (frames + 99) / 100)
        val n = want
        var sum = 0L
        for ((gap, count) in g.descendingMap()) {
            val take = minOf(want, count)
            sum += gap.toLong() * take; want -= take
            if (want == 0) break
        }
        return (10_000.0 * n / sum).roundToInt()
    }

    /** The graph: [capacity] points, oldest first; null = no look yet, or an idle second (a gap in the line). */
    fun points(): List<Float?> {
        val out = ArrayList<Float?>(capacity)
        repeat(capacity - secs.size) { out += null }
        for (s in secs) out += if (s.rate > 0) s.rate.toFloat() else null
        return out
    }

    companion object {
        /** 1 s in tenths of a ms: a longer gap is a pause, not a frame. */
        const val MAX_GAP = 10_000
    }
}

/**
 * 1.5-beta3 (step P): the frame rates the panel's Frame rate card reads. One [FpsStats] per screen (0 top, 1 bottom), fed by
 * every look of the helper ([ForegroundAppService.applyFps]'s listener): while the counter counts a game its minute is kept,
 * so the card has it at once; otherwise the panel asks for its app while it is open ("since the panel opened"). Thread-safe:
 * the helper's thread writes, the panel reads ([tick] redraws it).
 */
object PanelFps {
    private val slots = arrayOf(FpsStats(), FpsStats())
    /** Bumped after each look: the card reads again. */
    val tick = mutableIntStateOf(0)
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /** The card's screen and app while the panel is open (slot -1 = none: "No game"). */
    @Volatile var panelSlot = -1
        private set
    @Volatile var panelApp: String? = null
        private set

    /** A card or readout that shows the frame rate is on the panel ([PanelCardRules.wantsFps]): the helper is asked for the
     *  gaps of what it counts. Set from the cards (main thread). */
    @Volatile var wanted = false

    /** One look: the apps counted on each screen and their counts (-1 = not counted). The helper's thread. */
    fun look(top: String?, t: Int, bottom: String?, b: Int, at: Long = android.os.SystemClock.uptimeMillis()) {
        synchronized(this) { slots[0].look(top, t, at); slots[1].look(bottom, b, at) }
        bump()
    }

    fun gaps(slot: Int, tag: String, gaps: Map<Int, Int>) {
        if (slot !in 0..1) return
        synchronized(this) { slots[slot].gaps(tag, gaps) }
    }

    /** The panel opened over [app] on screen [slot] (-1: none that can be counted). Its minute is kept when the counter was
     *  counting that app a moment ago ([PanelFpsRules.keeps]); else it starts now, "since the panel opened". */
    fun opened(app: String?, slot: Int, at: Long = android.os.SystemClock.uptimeMillis()) {
        panelApp = app; panelSlot = if (app == null) -1 else slot
        if (app == null || slot !in 0..1) return
        synchronized(this) {
            val s = slots[slot]
            // review fix: this opening says whether it started the minute (a kept minute is not "since the panel opened")
            val keep = PanelFpsRules.keeps(s.app, s.lastAt, app, at)
            if (!keep) s.reset(app)
            s.sincePanel = !keep
        }
        bump()
    }

    fun closed() { panelApp = null; panelSlot = -1 }

    /** What the card draws now. */
    fun view(): FpsView {
        val slot = panelSlot
        if (slot !in 0..1 || panelApp == null) return FpsView.NONE
        synchronized(this) {
            val s = slots[slot]
            if (s.app != panelApp) return FpsView(true, null, null, null, List(60) { null }, true, 0)
            return FpsView(true, s.current(), s.average(), s.lowest(), s.points(), s.sincePanel && !s.minuteKnown, s.seconds)
        }
    }

    /** The last count of a screen's app while it is fresh (the 10-minute history's frame-rate line); null = none. */
    fun lastRate(slot: Int, at: Long = android.os.SystemClock.uptimeMillis()): Int? = synchronized(this) {
        slots.getOrNull(slot)?.takeIf { it.lastAt > 0L && at - it.lastAt <= 2_500L }?.current()
    }

    private fun bump() { main.post { tick.intValue++ } }
}

/** What the Frame rate card shows. [game] false = "No game" (over the Hub, a launcher, nothing counted). */
data class FpsView(val game: Boolean, val now: Int?, val average: Int?, val lowest: Int?, val points: List<Float?>,
                   val sincePanel: Boolean, val seconds: Int) {
    companion object { val NONE = FpsView(false, null, null, null, List(60) { null }, false, 0) }
}

/** 1.5-beta3 (step P): the rules around the card's minute. Pure (FpsStatsTest). */
object PanelFpsRules {
    /** The minute counted for [had] (its last look at [lastAt]) is the panel's app's ([app]) and fresh: kept. */
    fun keeps(had: String?, lastAt: Long, app: String, now: Long): Boolean = had == app && lastAt > 0L && now - lastAt <= 2_500L

    /** The card's line under the big number: "Average 59 · lowest 48" (lowest only with the gaps). 1.5.1 (panel polish round
     *  3, item 9): a caption starts with a capital, ONE whole entry per form ("Average {1} · lowest {2}", "Average {1}",
     *  "Lowest {1}"). */
    fun line(v: FpsView): String {
        val avg = v.average
        val low = v.lowest
        return when {
            avg != null && low != null -> "Average $avg · lowest $low"
            avg != null -> "Average $avg"
            low != null -> "Lowest $low"
            else -> ""
        }
    }

    /** The old Small card's pieces after its number ("average 59 · lowest 48", each piece an entry of its own). */
    private fun pieces(v: FpsView): String =
        listOfNotNull(v.average?.let { "average $it" }, v.lowest?.let { "lowest $it" }).joinToString(" · ")

    /** 1.5.1 (phase B): [line]'s short form for a narrow slot, ONE whole entry per form ("avg 59 · low 48", "avg 59");
     *  null = no average yet. */
    fun shortLine(v: FpsView): String? {
        val avg = v.average ?: return null
        val low = v.lowest
        return if (low != null) "avg $avg · low $low" else "avg $avg"
    }

    /** The card's caption: "Last minute", or "Since the panel opened" until a minute is known. Review fix (step P): a
     *  minute begun before the panel (the counter's, or after the game changed its layer) and not full yet = "Last 20 seconds". */
    fun span(v: FpsView): String = when {
        v.sincePanel -> "Since the panel opened"
        v.seconds in 2 until 60 -> "Last ${v.seconds} seconds"
        v.seconds == 1 -> "Last second"
        else -> "Last minute"
    }

    /** What "lowest" means, said once (the card's TalkBack line, Arrange under the card, the Hub page). */
    const val LOWEST_HELP = "Lowest: the slowest 1 % of frames in the last minute."

    /** 1.5.1 (panel polish B2): A on the widget turned the counter over the game [on] or off: the pill
     *  that confirms it (the card no longer writes "counter on" / "counter off"). */
    fun toggled(on: Boolean): String = if (on) "Frame rate shown on the game" else "Frame rate hidden on the game"

    /** Review fix (phase B2, decision b: colour never the only signal): a slow frame rate in words, its caption in the state's
     *  colour, longest first ("Frame rate · low", then "FPS low"); [level] = [app.wayfinder.ui.rateLevel] against the screen's
     *  refresh rate (2 warn, 3 danger); null = normal or idle (the usual caption). Pure (PanelColourRulesTest). */
    fun alert(level: Int): Caption? = when (level) {
        2 -> Caption(listOf("Frame rate · low", "FPS low"), Tone.WARN)
        3 -> Caption(listOf("Frame rate · very low", "FPS very low"), Tone.DANGER)
        else -> null
    }

    /** A Frame rate card under the line in Arrange: nothing counts it until it is on the panel. */
    const val WAITING = "Counts the game under the panel once you add it"

    /** The Small card's one line: "60 FPS · average 59 · lowest 48", "Idle" when nothing is drawn. */
    fun small(v: FpsView): String = when {
        !v.game -> "No game"
        v.now == null -> "Counting…"
        v.now == 0 -> "Idle" + pieces(v).let { if (it.isEmpty()) "" else " · $it" }
        else -> "${v.now} FPS" + pieces(v).let { if (it.isEmpty()) "" else " · $it" }
    }
}

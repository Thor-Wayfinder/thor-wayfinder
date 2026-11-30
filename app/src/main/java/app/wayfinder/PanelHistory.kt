package app.wayfinder

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf

/**
 * 1.5-beta3 (step P, pulled in from beta4 by the owner): the last 10 minutes of the hardware, for the
 * Details card's "Last 10 minutes" sheet. OFF by default (`thor_panel` `history`). On: one reading every 5 s while a screen is
 * on and a game is in front ([gameInFront], the service's), 120 points, in memory only (gone at a restart, cleared when turned
 * off). The frame rate is kept only while the FPS counter is on (it is what counts it: no new sampler).
 *
 * Its cost is measured: each reading's time is kept ([costMs]) and, in a debug build, logged once a minute
 * (`ThorHistory: sampler …`). A reading = one [HwStats] read (kernel files, no root, no process) + the draw.
 */
object PanelHistory {
    private const val TAG = "ThorHistory"
    const val EVERY_MS = 5_000L

    private val ring = HistoryRing()
    /** Bumped after each reading: an open sheet draws again. */
    val tick = mutableIntStateOf(0)
    /** The service: a screen is on and a game is in front of one. */
    @Volatile var gameInFront: () -> Boolean = { false }
    /** The service: the FPS counter is on, and the frame rate of the game in front (null = none). */
    @Volatile var fpsNow: () -> Int? = { null }

    @Volatile private var thread: Thread? = null
    @Volatile private var on = false
    private var spentNs = 0L
    private var count = 0

    /** Turned on or off (the switch, or the service at its start). Off clears the ring. */
    fun apply(ctx: Context, on: Boolean) {
        this.on = on
        if (!on) { synchronized(ring) { ring.clear() }; thread?.interrupt(); thread = null; bump(); return }
        if (thread?.isAlive == true) return
        val app = ctx.applicationContext
        thread = Thread({ loop(app) }, "wf-history").apply { isDaemon = true; start() }
    }

    /** The service is gone (review fix, step P): the thread ends; the ring is kept (memory only) for the next instance, which
     *  turns it on again from the setting. */
    fun stop() { on = false; thread?.interrupt(); thread = null }

    private fun loop(ctx: Context) {
        val hw = HwStats(ctx)
        try {
            while (on) {
                if (gameInFront()) {
                    val t0 = System.nanoTime()
                    val s = hw.sample()
                    val w = Charging.drawWatts(ctx)
                    val p = HistoryPoint(android.os.SystemClock.uptimeMillis(), s.cpuTemp, s.gpuTemp, s.cpuLoad, s.gpuLoad, w, s.fanPct,
                        if (AppSettings.fpsCounter) fpsNow() else null)
                    synchronized(ring) { ring.add(p) }
                    val ns = System.nanoTime() - t0
                    spentNs += ns; count++
                    if (BuildConfig.DEBUG && count % 12 == 0)
                        Log.d(TAG, "sampler %.2f ms now, %.2f ms average over %d readings".format(ns / 1e6, spentNs / 1e6 / count, count))
                    bump()
                }
                Thread.sleep(EVERY_MS)
            }
        } catch (_: InterruptedException) {}
    }

    /** The average time of one reading, ms (0 = none yet): the sampler's cost, measurable. */
    fun costMs(): Double = if (count == 0) 0.0 else spentNs / 1e6 / count

    /** The last 10 minutes in 120 slots of 5 s, oldest first (null = no reading then: no game, or the screen off). Review fix
     *  (step P): placed by time ([HistoryRing.slots]): the graph's left edge is 10 minutes ago, its right edge now. */
    fun points(now: Long = android.os.SystemClock.uptimeMillis()): List<HistoryPoint?> = synchronized(ring) { ring.slots(now) }

    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private fun bump() { main.post { tick.intValue++ } }
}

/** One reading of the history (temperatures °C, loads %, watts, fan %, frame rate). */
data class HistoryPoint(val at: Long, val cpuTemp: Float?, val gpuTemp: Float?, val cpuLoad: Int?, val gpuLoad: Int?,
                        val watts: Float?, val fanPct: Int?, val fps: Int?)

/** 1.5-beta3 (step P): the 10-minute ring. Pure (PanelHistoryTest). */
class HistoryRing(private val capacity: Int = 120, private val spanMs: Long = 600_000L, private val every: Long = PanelHistory.EVERY_MS) {
    private val points = ArrayDeque<HistoryPoint>()

    fun add(p: HistoryPoint) {
        points.addLast(p)
        while (points.size > capacity) points.removeFirst()
    }

    fun clear() = points.clear()
    val size get() = points.size

    /** The points of the last [spanMs] before [now], oldest first, with a null where more than 1.5 readings' time went by
     *  without one (the line breaks there instead of joining across a pause). */
    fun window(now: Long): List<HistoryPoint?> {
        val out = ArrayList<HistoryPoint?>()
        var prev: HistoryPoint? = null
        for (p in points) {
            if (now - p.at > spanMs) continue
            if (prev != null && p.at - prev.at > every * 3 / 2) out += null
            out += p; prev = p
        }
        return out
    }

    /**
     * 1.5-beta3 review fix (step P): the last [spanMs] before [now] in [capacity] slots of [every] ms, oldest first; a point
     * goes in the slot of its age (`capacity - 1 - age / every`, the newest of two in one slot wins), an empty slot is null
     * (a gap in the line). So a minute of readings fills the right tenth, and a pause takes its real width.
     */
    fun slots(now: Long): List<HistoryPoint?> {
        val out = arrayOfNulls<HistoryPoint>(capacity)
        for (p in points) {
            val age = now - p.at
            if (age < 0 || age >= spanMs) continue
            val i = capacity - 1 - (age / every).toInt()
            if (i in 0 until capacity && (out[i]?.at ?: Long.MIN_VALUE) <= p.at) out[i] = p
        }
        // a reading a little late (5 s + its own time) can skip one slot: no pause, so no gap (the earlier reading held)
        for (i in 1 until capacity - 1) {
            val a = out[i - 1]; val b = out[i + 1]
            if (out[i] == null && a != null && b != null && b.at - a.at <= every * 5 / 2) out[i] = a
        }
        return out.toList()
    }

    companion object {
        /** One line of the graph: [pick] of each point, null where a point has none (or a gap). */
        fun line(points: List<HistoryPoint?>, pick: (HistoryPoint) -> Float?): List<Float?> = points.map { it?.let(pick) }

        /** "45° to 68°" style range of a line; null when it has no value. */
        fun range(line: List<Float?>): Pair<Float, Float>? {
            val v = line.filterNotNull()
            return if (v.isEmpty()) null else v.min() to v.max()
        }
    }
}

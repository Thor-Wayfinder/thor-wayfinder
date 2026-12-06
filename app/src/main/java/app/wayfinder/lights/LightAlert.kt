package app.wayfinder.lights

import kotlin.math.max

/**
 * 1.5-beta4 item 14 (GitHub D#154): the stick rings blink red when the battery is low. This file is the pure model only
 * (no Android; LightAlertTest): when the alert starts and ends ([LowBatteryRule]), what to write and when ([AlertBlink]),
 * and how bright ([LightAlert.level]).
 *
 * Wired in batch 5: StickLights runs [AlertBlink] on the rings, the service's battery receiver runs [LowBatteryRule], the
 * Stick lights page has the card (LightSettings.lowOn / lowLevel). The numbers are the H16 answers (2026-12-03: every
 * recommendation), here only.
 */
object LightAlert {
    /** On for everyone, existing users included (H16 i): absent = on, said in the release notes. */
    const val ON_DEFAULT = true
    /** The level a new setting starts at, in % (H16 ii). */
    const val LOW_DEFAULT = 15
    /** The levels offered, in % (H16 ii). */
    val LOW_CHOICES = listOf(10, 15, 20, 25)
    /** A stored level as one of [LOW_CHOICES] (a hand-edited backup's 17: the default). */
    fun choice(stored: Int): Int = if (stored in LOW_CHOICES) stored else LOW_DEFAULT
    /** Points above the setting before the alert ends by itself: no flapping on 15, 16, 15. */
    const val REARM_GAP = 2
    /** One blink: red this long, then dark this long (1.25 Hz, under 3 Hz). */
    const val BLINK_ON_MS = 400L
    const val BLINK_OFF_MS = 400L
    /** Blinks in a burst (H16 iii), then dark for [BURST_REST_MS]. */
    const val BURST_COUNT = 3
    const val BURST_REST_MS = 30_000L
    /** While the user picks lights, the alert waits this long so the choice shows, then comes back by itself. */
    const val HOLD_MS = 15_000L
    /** Under AYN's own lights, the red is never dimmer than this (0..1), even with AYN's rings off (H16 iv). */
    const val ALERT_MIN = 0.5f

    /** The red burst's red part: [BURST_COUNT] blinks, the last one without its dark half (the rest follows it). */
    const val BURST_MS = BURST_COUNT * (BLINK_ON_MS + BLINK_OFF_MS) - BLINK_OFF_MS
    /** One whole cycle: the burst, then the rest. */
    const val CYCLE_MS = BURST_MS + BURST_REST_MS

    /**
     * How bright the red is (0..1). Full red; with a profile that follows the screens, its factor now; under AYN's own,
     * AYN's brightness but never under [ALERT_MIN] (unknown = full).
     */
    fun level(aynOwn: Boolean, aynBrightness: Float?, followFactor: Float?): Float = when {
        aynOwn -> max(aynBrightness?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f, ALERT_MIN)
        followFactor != null && followFactor.isFinite() -> followFactor.coerceIn(0f, 1f)
        else -> 1f
    }
}

/** One battery reading as Android gives it ([level] / [scale], -1 when unknown). [plugged] includes Direct power. */
data class BatteryReading(val level: Int, val scale: Int, val plugged: Boolean, val present: Boolean = true) {
    /** The percentage the way the service reads it (level × 100 / scale), null when unknown or no battery. */
    val percent: Int? get() = if (!present || level < 0 || scale <= 0) null else level * 100 / scale
}

/**
 * When the alert runs. It starts on any reading at or below the setting while unplugged (not only on a crossing: the
 * firmware can jump from 40 % to 1 %, and the first reading after a start or a wake counts), and ends on plug-in, at the
 * setting + [LightAlert.REARM_GAP] or more, when the setting is lowered under the level, or when it is turned off. An
 * unknown level or no battery changes nothing.
 */
class LowBatteryRule {
    enum class Change { START, END, KEEP }

    var on = false
        private set
    private var setting = 0

    fun update(r: BatteryReading?, setting: Int, enabled: Boolean): Change {
        if (!enabled) return end()
        val pct = r?.percent ?: return Change.KEEP
        if (r.plugged) return end()
        if (!on) {
            if (pct > setting) return Change.KEEP
            on = true; this.setting = setting
            return Change.START
        }
        if (pct >= setting + LightAlert.REARM_GAP) return end()
        if (setting < this.setting && pct > setting) return end()      // a lowered setting ends it at once
        this.setting = setting
        return Change.KEEP
    }

    private fun end(): Change {
        if (!on) return Change.KEEP
        on = false
        return Change.END
    }
}

/**
 * What the rings show while the alert runs, as a clock: given "now" (ms, any monotonic clock), what to write (null:
 * nothing, the rings already show it) and when to ask again. The time decides, not the number of calls, so a late
 * callback writes the right thing. Every start and every wake begins with a burst; a hold shows nothing of the alert for
 * [LightAlert.HOLD_MS], then the burst starts again.
 */
class AlertBlink {
    enum class Write { RED, DARK }

    /** [write] now (null: nothing); ask again in [nextMs] (-1: never, the alert is off). */
    data class Step(val write: Write?, val nextMs: Long)

    var running = false
        private set
    private var since = 0L
    private var holdUntil: Long? = null
    private var last: Write? = null
    private var wrote = false

    /** The alert starts: a burst now. */
    fun start(now: Long): Step {
        running = true; wrote = false
        return restart(now)
    }

    /** The screens came back on: a burst now, if the alert runs. */
    fun wake(now: Long): Step = if (running) restart(now) else OFF

    /** Someone else wrote the rings (AYN's software at wake): what the time says, written again, the burst's timing kept. */
    fun rewrite(now: Long): Step {
        if (!running) return OFF
        last = null
        return step(now)
    }

    /** The alert is held for the user's own lights ([hold]) at [now]. */
    fun holding(now: Long): Boolean = running && holdUntil?.let { now < it } == true

    /** The user is picking lights: nothing from the alert for [LightAlert.HOLD_MS] (a new hold starts the time again). */
    fun hold(now: Long): Step {
        if (!running) return OFF
        holdUntil = now + LightAlert.HOLD_MS
        last = null                       // the user's lights show meanwhile
        return Step(null, LightAlert.HOLD_MS)
    }

    fun step(now: Long): Step {
        if (!running) return OFF
        holdUntil?.let { if (now < it) return Step(null, it - now) else return restart(now) }
        val t = (now - since).coerceAtLeast(0L) % LightAlert.CYCLE_MS
        val period = LightAlert.BLINK_ON_MS + LightAlert.BLINK_OFF_MS
        val want: Write
        val next: Long
        if (t < LightAlert.BURST_MS) {
            val k = t % period
            if (k < LightAlert.BLINK_ON_MS) { want = Write.RED; next = LightAlert.BLINK_ON_MS - k }
            else { want = Write.DARK; next = period - k }
        } else {
            want = Write.DARK; next = LightAlert.CYCLE_MS - t
        }
        val write = want.takeIf { it != last }
        last = want
        if (write != null) wrote = true
        return Step(write, next)
    }

    /** The alert ends. True once when the alert wrote the rings: the caller then puts the user's lights back, once. */
    fun stop(): Boolean {
        val put = running && wrote
        running = false; wrote = false; holdUntil = null; last = null
        return put
    }

    private fun restart(now: Long): Step {
        since = now; holdUntil = null; last = null
        return step(now)
    }

    private companion object { val OFF = Step(null, -1L) }
}

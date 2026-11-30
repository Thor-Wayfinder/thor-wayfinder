package app.wayfinder

/**
 * 1.5-beta3 (GitHub D#149): "Magnetic charging cable" (off by default, Sleep & standby). Some magnetic charging cables put a
 * magnet near the hall sensor, so the Thor reads its lid as closed: Wayfinder then paused the music, sent it to sleep again at
 * every wake and ran the lid guard (its heat check too) in the middle of a game on the charger.
 *
 * With the option on, a lid close that comes within [WINDOW_MS] of the charger connecting, before or after it, is the
 * charger's magnet: Wayfinder counts the lid as open until the charger is unplugged. At the unplug, a sensor that still reads
 * closed [WINDOW_MS] later counts as a close. A close with no charger (after a wait of [WINDOW_MS]: one may connect) or long
 * after plugging in keeps full protection. Off: every event acts, exactly as before (the pass-through).
 *
 * [closed] is Wayfinder's view of the lid, what every lid action reads ([SleepEngine.lidClosed]). Each [Step] says which body
 * the engine runs (today's close or open body, [Act]), when to call [onTimer] ([Step.at], only while [waiting]) and what to log.
 * Invariant (LidMagnetTest): [closed] goes true to false only with [Act.OPEN] and false to true only with [Act.CLOSE], except
 * [setOn] (false) and [probe], which set it silently like the start probe always did.
 *
 * Pure: main thread only (SleepEngine's handler), and it never reads a clock (the engine passes elapsedRealtime). Times in the
 * log through [Say.seconds] (no locale). Design: GitHub #149 (final design F1-F12).
 */
class LidMagnet {
    enum class State { OPEN, HELD, MAGNET, UNPLUG_WAIT, CLOSED }
    enum class Act { NONE, CLOSE, OPEN }
    data class Step(val act: Act = Act.NONE, val at: Long? = null, val why: String? = null)

    var state = State.OPEN
        private set
    /** The raw sensor, in every mode (closed = true). */
    var sensor = false
        private set
    var plugged = false
        private set
    /** When the charger connected; null = unknown (it was in before the watch started: long ago). */
    private var pluggedAt: Long? = null
    private var heldAt = 0L
    private var deadline = 0L

    /** Wayfinder's view of the lid. */
    val closed: Boolean get() = state == State.CLOSED
    /** A wait runs: the engine calls [onTimer] at [Step.at] (and keeps the CPU up meanwhile). */
    val waiting: Boolean get() = state == State.HELD || state == State.UNPLUG_WAIT

    private fun step(act: Act = Act.NONE, why: String? = null) = Step(act, if (waiting) deadline else null, why)

    /** The lid sensor changed ([c] = closed) at [now]; [on] = the option. */
    fun onLid(c: Boolean, now: Long, on: Boolean): Step {
        sensor = c
        if (!on) {
            state = if (c) State.CLOSED else State.OPEN
            return step(if (c) Act.CLOSE else Act.OPEN)
        }
        return when (state) {
            State.OPEN -> when {
                !c -> step()
                plugged -> {
                    val gap = pluggedAt?.let { now - it }
                    if (gap != null && gap <= WINDOW_MS) { state = State.MAGNET; step(why = closedAfterPlug(gap)) }
                    else { state = State.CLOSED; step(Act.CLOSE, if (gap != null && gap < LOG_GAP_MS) countsAfterPlug(gap) else null) }
                }
                else -> { state = State.HELD; heldAt = now; deadline = now + WINDOW_MS; step() }
            }
            State.HELD -> if (c) step() else { state = State.OPEN; step() }
            State.MAGNET -> step()                                         // the magnet's flicker
            State.UNPLUG_WAIT -> if (c) step() else { state = State.OPEN; step(why = COUNTS_AGAIN) }
            State.CLOSED -> if (c) step() else { state = State.OPEN; step(Act.OPEN) }
        }
    }

    /** The charger connected ([p]) or was unplugged at [now]. */
    fun onPlug(p: Boolean, now: Long, on: Boolean): Step {
        plugged = p
        if (p) pluggedAt = now
        if (!on) return step()
        return when (state) {
            State.HELD -> if (p && now <= deadline) { state = State.MAGNET; step(why = plugAfterClose(now - heldAt)) } else step()
            State.MAGNET -> when {
                p -> step()
                sensor -> { state = State.UNPLUG_WAIT; deadline = now + WINDOW_MS; step() }
                else -> { state = State.OPEN; step(why = COUNTS_AGAIN) }
            }
            State.UNPLUG_WAIT -> if (p) { state = State.MAGNET; step() } else step()   // a power flicker: reconnected
            State.OPEN, State.CLOSED -> step()                                        // a really closed lid stays protected
        }
    }

    /** The wait's time came (or a stale tick: nothing). A late tick still decides; an early one waits again. */
    fun onTimer(now: Long): Step = when {
        !waiting -> step()
        now < deadline -> step()
        state == State.HELD -> { state = State.CLOSED; step(Act.CLOSE) }
        else -> { state = State.CLOSED; step(Act.CLOSE, STAYS_CLOSED) }
    }

    /** The plug as a sticky read gives it (no time: plugged before the watch counts as long ago). */
    fun knowPlugged(p: Boolean) { plugged = p; pluggedAt = null }

    /** The option turned on or off (the switch, or a restore). On: a lid Wayfinder counts closed with the charger in counts
     *  again (the switch was just touched on the Hub, so the lid is open in the user's hands). Off: the lid counts as its
     *  sensor reads it, with nothing run (no pause or sleep under the user's finger), like a start with the option off. */
    fun setOn(on: Boolean): Step {
        if (on) {
            if (state == State.CLOSED && plugged) { state = State.MAGNET; return step(Act.OPEN, TURNED_ON) }
            return step()
        }
        // D-pass #149: the log line only when the off undoes something (a lid ignored, or a wait dropped); OPEN and CLOSED
        // already read the sensor, so turning off there changes nothing and says nothing.
        val undoes = state != State.OPEN && state != State.CLOSED
        state = if (sensor) State.CLOSED else State.OPEN
        return step(why = if (undoes) TURNED_OFF else null)
    }

    /** The start probe (`dumpsys window`): the lid read at a service start; nothing is run, as before. */
    fun probe(sensorClosed: Boolean, on: Boolean): Step {
        sensor = sensorClosed
        state = when { !sensorClosed -> State.OPEN; on && plugged -> State.MAGNET; else -> State.CLOSED }
        return step(why = if (state == State.MAGNET) STARTED else null)
    }

    companion object {
        /** The window, before or after the charger connects, and the wait at the unplug (the help reads it). */
        const val WINDOW_MS = 2_000L
        /** A plugged close counts at once; under this gap the log says it (to tune [WINDOW_MS] from a report). */
        const val LOG_GAP_MS = 10_000L

        const val COUNTS_AGAIN = "Charger unplugged: the lid counts again"
        const val STAYS_CLOSED = "Charger unplugged and the lid stays closed: it counts as closed"
        const val TURNED_ON = "Magnetic charging cable on: the lid counts again when you unplug"
        const val TURNED_OFF = "Magnetic charging cable off: the lid counts as its sensor reads it"
        const val STARTED = "Started with the lid closed on the charger: ignored (Magnetic charging cable)"
        fun closedAfterPlug(gap: Long) = "Lid closed ${Say.seconds(gap)} after the charger connected: ignored (Magnetic charging cable)"
        fun plugAfterClose(gap: Long) = "Charger connected ${Say.seconds(gap)} after the lid closed: ignored (Magnetic charging cable)"
        fun countsAfterPlug(gap: Long) =
            "Lid closed ${Say.seconds(gap)} after the charger connected: more than ${Say.seconds(WINDOW_MS)}, it counts"
    }
}

/** 1.5-beta3 (GitHub D#149): the "Magnetic charging cable" card's line (SleepPage.kt), as it does now. */
object LidMagnetWords {
    const val ON = "On: if a magnetic cable makes the Thor think its lid closed, Wayfinder ignores the lid until you unplug"
    const val OFF = "Off: every closed lid counts, even one a magnetic charging cable causes"
    const val IDLE = "On: nothing to ignore while the two lid settings above are off"
    /** [on] = this option; [guard] = Stay asleep, lid closed; [pause] = Lid closed: pause media. */
    fun line(on: Boolean, guard: Boolean, pause: Boolean): String = when {
        !on -> OFF
        !guard && !pause -> IDLE
        else -> ON
    }
}

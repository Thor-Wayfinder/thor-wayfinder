package app.wayfinder

/**
 * 1.5.1 (GitHub #159): the 500 ms pad tick reads the controller screen's top window on a worker thread (that read waits on the
 * app in front, and 2 s stalls of the main thread were seen in it). This gate keeps one read at a time and says what to do
 * when a read lands back on the main thread. Main thread only, pure (PadTickGateTest).
 *
 * [stop] (sleep, Turn off, the service's end, a kick) bumps [gen]: a read on its way then lands nowhere, so nothing is loaded
 * asleep and the layer is not started again. A tick asked for while a read is on its way ([run] says WAIT) runs right after it.
 */
internal class PadTickGate {
    /** Bumped by [stop]: a read started under an older gen is dropped. */
    var gen = 0
        private set
    /** A read is on its way. */
    var reading = false
        private set
    /** A tick was asked for while a read was on its way. */
    private var again = false

    enum class Run { READ, WAIT }
    /** A tick starts: READ (start the read), or WAIT (one is on its way: this tick runs after it lands). */
    fun run(): Run = if (reading) { again = true; Run.WAIT } else { reading = true; Run.READ }

    /** The tick stops: a read on its way lands nowhere. */
    fun stop() { gen++; again = false }

    enum class Landed { APPLY, DROP, AGAIN }
    /** A read landed: [g] its gen, [readOn] the screen it read, [ctlNow] the controller's screen now. APPLY: the rest of the
     *  tick on what it found; DROP: stopped meanwhile, nothing; AGAIN: run a fresh tick now (a kick meanwhile, or the
     *  controller moved to another screen during the read). */
    fun landed(g: Int, readOn: Int, ctlNow: Int): Landed {
        reading = false
        return when {
            g != gen -> if (again) { again = false; Landed.AGAIN } else Landed.DROP
            readOn != ctlNow -> Landed.AGAIN
            else -> { again = false; Landed.APPLY }
        }
    }

    /** The read could not start (the worker refused it: the service is going). */
    fun failed() { reading = false; again = false }
}

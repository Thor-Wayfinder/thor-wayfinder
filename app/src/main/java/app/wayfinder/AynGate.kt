package app.wayfinder

import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * 1.5-beta3 step M (F5, GitHub D#114 / #76): "AYN combos with sticks", off by default. The Thor's AYN button is no pad key
 * (gpio-keys, ButtonEngine.onAyn), so nothing held the game back while it was held: AYN + a stick reached Wayfinder only with
 * Game controls off (raw flicks) and then moved the game too, and AYN + L2 / R2 or the D-pad reached the game as well. With
 * the switch on, the AYN button's press asks the input layer to hold the controller: b19's hold ("G h 1", fx/wfmap.h
 * wf_hold, the one Keyboard & mouse uses). Everything pressed or pushed under AYN then comes to Wayfinder only ("J" lines:
 * ButtonEngine.onGated, onHat and the gated flicks), the game gets nothing, and what the hand held before AYN comes back at
 * its release. Off (the key absent): today's AYN button, nothing is sent.
 *
 * D-10 (input G-9): this path never raises AnalogShield's 1 px window (with it up the game loses its
 * window focus while the button is held). The hold is wfpad's gate, never ButtonEngine.Host.shieldAnalog ([ChordRules.shields]
 * says no for AYN), and with Game controls off nothing is held: today's AYN button, no window either.
 */
internal object AynGateRules {
    /** In thor_settings (backups carry it; beta2 ignores it). Absent = off. */
    const val KEY = "ayn_gate"

    /** Review fix (step M): the hold lasts while AYN is held, as Home's gate does: renewed every [RENEW_MS], well before
     *  wfpad's own lapse (fx/wfmap.h WF_HOLD_MS, 6 s, "h 1" renews it), and given back by itself [MAX_MS] after the press at
     *  the latest: a release that never came can't keep the game without its controller for long. */
    const val RENEW_MS = 2000L
    const val MAX_MS = 30_000L

    /**
     * Does a press of controller [src]'s AYN button hold the controller? The switch is [on]; it is the Thor's own AYN button
     * or one playing as it ([src] 0: the hold holds the input layer's copy, a connected controller's reader is its own); the
     * layer runs ([layerActive]: no layer, nothing to hold, today's AYN button); Keyboard & mouse does not hold it already
     * ([deckHolds]: its presses are the deck's, as today); and AYN has a combo here ([aynCombos]) or a combo is being recorded
     * ([capturing]: AYN + a stick can be recorded). Else nothing is sent and the game keeps every press, as before.
     */
    fun holds(on: Boolean, src: Int, layerActive: Boolean, deckHolds: Boolean, aynCombos: Boolean, capturing: Boolean): Boolean =
        on && src == 0 && layerActive && !deckHolds && (aynCombos || capturing)

    /** The switch's line, on and off (R7: "On: …" / "Off: …"). */
    fun line(on: Boolean): String = if (on) ON_LINE else OFF_LINE
    const val ON_LINE = "On: where Game controls run, the game gets nothing while AYN is held. AYN + a stick can be a combo."
    const val OFF_LINE = "Off: AYN + a stick works only with Game controls off, and the stick also moves the game."

    /** The combo editor's note for "AYN + [b]" with the switch [gate] (null = none). The D-pad and a stick reach the game
     *  unless the hold holds them back: with the switch on, only while Game controls are off. */
    fun note(b: ThorButton, gate: Boolean): String? = when {
        b.isDpad -> if (gate) "With Game controls off, the D-pad press still reaches the game." else "The D-pad press still reaches the game."
        b.isFlick && gate -> "With Game controls off, the stick still moves the game."
        else -> null
    }
}

/**
 * The hold one AYN press asked for ([AynGateRules.holds]): asked at its press, renewed while it is held (every
 * [AynGateRules.RENEW_MS]), given back at its release, its cancel, or [AynGateRules.MAX_MS] after the press, whichever comes
 * first, and only once. Shared with Keyboard & mouse through
 * [PadLayerCtl.hold]'s holders: the give-back goes out only when nobody else holds the controller. Main thread.
 */
internal object AynGate {
    private const val TAG = "ThorAynGate"
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** The press that asked for the hold is still down (and the hold not given back). Main thread. */
    var holding = false
        private set
    private var heldSrc = -1
    private val lapse = Runnable { release(heldSrc, "held ${AynGateRules.MAX_MS} ms") }
    private val renew: Runnable = object : Runnable {
        override fun run() { if (!holding) return; ask(); main.postDelayed(this, AynGateRules.RENEW_MS) }
    }
    /** The hold asked for, or renewed (wfpad: "h 1" again moves its lapse on). */
    private fun ask() = PadLayerCtl.hold(true, PadLayerCtl.Holder.AYN)

    /** Controller [src]'s AYN button pressed: the hold, when [AynGateRules.holds] says so. True = asked for. [onOpen] runs
     *  first, before the hold is sent (review fix: the gated flicks are disarmed, [FlickDetector.disarm]). */
    fun press(src: Int, aynCombos: Boolean, capturing: Boolean, onOpen: () -> Unit = {}): Boolean {
        if (holding) return false
        if (!AynGateRules.holds(AppSettings.aynGate, src, PadLayerCtl.active, app.wayfinder.deck.DeckHold.held, aynCombos, capturing))
            return false
        holding = true; heldSrc = src
        onOpen()
        ask()
        main.removeCallbacks(lapse); main.postDelayed(lapse, AynGateRules.MAX_MS)
        main.removeCallbacks(renew); main.postDelayed(renew, AynGateRules.RENEW_MS)
        Log.d(TAG, "AYN held: the controller is Wayfinder's")
        return true
    }

    /** Controller [src]'s AYN button let go (or its press cancelled, the service gone): the hold it asked for, given back. */
    fun release(src: Int, why: String = "let go") {
        if (!holding || src != heldSrc) return
        holding = false; heldSrc = -1
        main.removeCallbacks(lapse); main.removeCallbacks(renew)
        PadLayerCtl.hold(false, PadLayerCtl.Holder.AYN)
        Log.d(TAG, "AYN $why: the controller is back with the game")
    }
}

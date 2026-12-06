package app.wayfinder

/**
 * 1.5-beta4 (item 8, GitHub #155's idea and D#111; H9): Wayfinder's own Mouse mode, a
 * pointer that ANY controller moves (the Thor's, a docked one, a Bluetooth or 2.4 GHz one). Nothing new underneath: the
 * "Wayfinder Trackpad" mouse device ([RootInjector]'s M / B / W / R) fed by Game controls' engine, its controls applied to
 * every controller while it is on. Decided 2026-12-03 (in place of the web preset's A / X clicks): left
 * stick the pointer (at Keyboard & mouse's Pointer speed), right stick the scroll wheel, the right trigger clicks and the left
 * one right clicks (held: drags; by key or pull, with hysteresis: [PadRemap.trigPull]), B Android Back. A, X, the D-pad,
 * Start, Select, the shoulders and every combo work as usual, so the same combo turns it off again (D#111). Both stick clicks
 * held [MouseModeRules.HOLD_MS] on any controller turn it on or off too ([MouseModeRules.BothClicks], [ButtonEngine]).
 *
 * In memory only, never a stored setting: a crash or an update can't leave it on (GitHub #53's lesson). It needs the input
 * layer wherever "Where Game controls work" says ([PadLayerCtl.mouseMode]); it pauses (raw buttons) while one of Wayfinder's
 * own windows or Wayfinder Keyboard has the controller ([MouseModeRules.state]), and ends when turned off, at sleep, when
 * Wayfinder is turned off or stops, and with Home + Back held 5 s ([MouseModeRules.End]).
 *
 * AYN's own mouse mode stays, as "AYN's mouse mode" ([ThorAction.AYN_MOUSE]: combos bound to it keep it): AYN builds it from
 * the Thor's controller chip, below Wayfinder, so no other controller can ever move AYN's pointer. Turning ours on turns
 * AYN's off (one pointer; AYN would take the face buttons). Keyboard & mouse's "Stick mouse" chip stays AYN's (H9 viii).
 */
object MouseMode {
    /** On now ([ForegroundAppService] turns it on and off; [PadLayerCtl] drops it at Home + Back held 5 s). */
    @Volatile var on = false
        private set
    /** Home + Back held 5 s turned the layer off under it ([dropForEmergency]): the service still has to let go of the
     *  pointer ([takeDropped]). */
    @Volatile private var dropped = false

    /** The service only. */
    internal fun set(v: Boolean) { on = v; if (v) dropped = false }
    /** wfpad said "emergency-off": off at once, before the service's next tick could ask for the layer again. */
    internal fun dropForEmergency() { if (on) { on = false; dropped = true } }
    /** True once after [dropForEmergency]. */
    internal fun takeDropped(): Boolean = dropped.also { dropped = false }

    /** The controls while it's on, at Keyboard & mouse's Pointer speed (read each time: a change applies at once). */
    fun remap(): PadRemap = MouseModeRules.remap(runCatching { app.wayfinder.deck.DeckSettings.pointerSpeed }
        .getOrDefault(app.wayfinder.deck.PointerSpeed.DEFAULT))
}

/** 1.5-beta4 (item 8): Mouse mode's rules and words. Pure (MouseModeRulesTest). */
object MouseModeRules {
    /** Its controls on an empty remap (2026-12-03): the left stick the pointer at [speed], the right stick the wheel,
     *  R2 the click (BTN_LEFT, held: a drag), L2 the right click, B Android Back, the triggers pressed by key or pull
     *  ([PadRemap.trigPull]). A and X are the game's: no click (they were, as in the web preset, until this change). */
    fun remap(speed: Int): PadRemap =
        PadRemap().withStickJob(0, StickJob(StickUse.MOUSE, speed = app.wayfinder.deck.PointerSpeed.clamp(speed)))
            .withStickJob(1, StickJob(StickUse.SCROLL)).copy(buttons = mapOf(
                ThorButton.R2 to RemapTarget.Mouse(0), ThorButton.L2 to RemapTarget.Mouse(1),
                ThorButton.B to RemapTarget.Action(ThorAction.BACK)), trigPull = true)

    enum class State { OFF, ON, PAUSED }
    /** [on]: Mouse mode is on; [wayfinderHas]: one of Wayfinder's windows has the controller (the Hub, Game controls, Test it,
     *  the quick panel, Keyboard & mouse holding it: [wayfinderHas]); [keyboard]: Wayfinder Keyboard is open (the controller types; the
     *  keyboard closes, the pointer is back). */
    fun state(on: Boolean, wayfinderHas: Boolean, keyboard: Boolean): State = when {
        !on -> State.OFF
        wayfinderHas || keyboard -> State.PAUSED
        else -> State.ON
    }

    /** 1.5-beta4 (review of Batch 3): [state]'s "one of Wayfinder's windows HAS the controller": its own window in front on the
     *  controller's screen ([noApp]: the tick read no app there), the quick panel ([panel], open or opening), Keyboard & mouse
     *  holding it ([deckHeld]), or the Hub on the controller's screen ([hubOn] == [ctl]). The Hub (or Game controls) only left
     *  open on the other screen doesn't: the controller is on an app there, and the pointer works (it paused for as long as
     *  the Hub stayed open on the bottom). */
    fun wayfinderHas(noApp: Boolean, panel: Boolean, deckHeld: Boolean, hubOn: Int?, ctl: Int?): Boolean =
        noApp || panel || deckHeld || (hubOn != null && hubOn == ctl)

    /** Why it ended. [restoresLayer]: the input layer goes back to what its mode wants (else whoever stopped it decides:
     *  Turn Wayfinder off, Home + Back held 5 s, the service gone). [says]: a pill "Mouse mode off" (D-4: `done`). */
    enum class End(val restoresLayer: Boolean, val says: Boolean) {
        TURNED_OFF(true, true), AYN_ON(true, false), SLEEP(true, false), WAYFINDER_OFF(false, false),
        EMERGENCY(false, false), SERVICE_GONE(false, false)
    }
    /** The layer once Mouse mode ends ([now]: as it is, on). When [end] gives it back: what the mode wants for the app the
     *  controller was last on ([need], [PadLayerCtl.need]; null = it doesn't mind: as it was before, [before]), not a snapshot
     *  of when Mouse mode was turned on (review of Batch 3: a set-up game reached in Mouse mode got "G off", then "G on" 1.5 s
     *  later, a new device, RetroArch's lost port). [leftNowhere]: Nowhere with the controller away from its app: on only if it
     *  was on before (the tick holds the same copy raw, [LayerRules.holds]), never started for a launcher. Else as it is now. */
    fun layerAfter(before: Boolean?, now: Boolean, end: End, need: Boolean? = null, leftNowhere: Boolean = false): Boolean {
        if (!end.restoresLayer) return now
        val want = need ?: before ?: now
        return if (want && leftNowhere) before ?: now else want
    }

    // ── words (no em dash, 20 words at most; "Mouse mode" is Wayfinder's, "AYN's mouse mode" AYN's)
    const val OFF = "Mouse mode off"
    /** Its pill when it turns on, always shown (it says how): the triggers that click ([click], [right]) and the stick clicks
     *  that turn it off ([l3], [r3]), in the pressing controller's own words ([pillWords]). */
    fun onWords(click: String, right: String, l3: String, r3: String): String =
        "Mouse mode on: left stick moves, $click clicks, $right right clicks, right stick scrolls. Hold $l3 + $r3 to stop"
    /** [onWords] on the controller in hand ([look]): RT / LT and LS / RS on an Xbox pad, ZR / ZL on a Nintendo one, R2 / L2 on a
     *  PlayStation pad and on the Thor (its own labels), L3 / R3 everywhere but Xbox ([Vocab.name]). */
    fun pillWords(look: PadLook): String = if (look.sideways) SIDEWAYS
        else onWords(clickName(0, look), clickName(1, look), Vocab.spoken(ThorButton.L3, look), Vocab.spoken(ThorButton.R3, look))
    /** 1.5-beta4 (review): [pillWords] on a single Joy-Con held sideways. wfhid's sideways map (fx/wfhid_core.h
     *  hx_map_sideways) gives it no L2, R2, R3 or right stick: it moves the pointer only, so the pill names no button it
     *  lacks (it said "ZR clicks ... Hold L3 + R3"). fix round b4h (a device pass, then review): the way out is the one just
     *  used, whatever it was: Mouse mode is a toggle, so the tile, Home + Y (where it turns Mouse mode on: one screen, a TV)
     *  or a combo of the user's turns it off again. It has no R3 for the hold, and the Mouse mode tile isn't in the panel's
     *  default tiles, so neither is named. */
    const val SIDEWAYS = "Mouse mode on: the stick moves the pointer. Held sideways, it can't click. Do that again to turn it off"

    /** 1.5-beta4 (fix round, pass A's pill question): the button that clicks ([button] 0) or right clicks (1), as the remap
     *  binds it: a PRINTED position (R2 and L2 since the 2026-12-03 change, the Thor's A and X before). The input layer's
     *  engine reads every controller in the Thor's printed positions (fx/wfmap.h: AYN's Xbox codes swapped back on the way
     *  in, the face layout applied only on the way out; wfhid's HX_PRINTED), so a face choice moves what the GAME gets, never
     *  which button clicks. */
    fun clickPos(button: Int): ThorButton = remap(app.wayfinder.deck.PointerSpeed.DEFAULT).buttons.entries
        .first { it.value == RemapTarget.Mouse(button) }.key
    /** The name of the button at [clickPos] on the controller in hand ([look]: its own names): RT on an Xbox pad, ZR on a
     *  Nintendo one, R2 on a DualSense and on the Thor. */
    fun clickName(button: Int, look: PadLook): String = Vocab.spoken(clickPos(button), look)
    /** Once with it, when Wayfinder doesn't read other controllers ("Wayfinder handles controllers" off) and one is there. */
    const val HANDLES_OFF = "Turn on Wayfinder handles controllers to use other controllers"
    /** The action's line ([ThorAction.MOUSE]), in the Thor's own names (the picker's, as every action line). */
    fun line(click: String, right: String): String =
        "A pointer any controller moves: $click clicks, $right right clicks. Again to turn it off"

    // ── 1.5-beta4 (2026-12-03): both stick clicks held turn it on or off, on any controller ──
    /** How long both stick clicks are held (a few seconds: 2 s). A shorter press of both is the game's alone. */
    const val HOLD_MS = 2000L

    /** Whether the hold counts now: never on the Test page (it shows presses); always while Mouse mode is on (the way out
     *  that needs no combo); else as a combo to Mouse mode would ([moreCombos] on, the app's combos not Off: a game that
     *  needs both stick clicks held keeps them, Buttons: Off in Game controls). */
    fun holdCounts(on: Boolean, moreCombos: Boolean, combosOff: Boolean, testPage: Boolean, moved: Boolean = false): Boolean =
        !testPage && (on || (moreCombos && !combosOff && !moved))

    /** 1.5-beta4 (review): [moved] for [holdCounts]: the controls in force ([r], the app's Game controls on that controller)
     *  send ANOTHER button to a stick click: L1 -> L3 and R1 -> R3, one button set to "L3 + R3", a controller's own SL / SR or
     *  Home on one. The hold reads the keys as the game gets them, so holding those would turn Mouse mode on mid-game. A
     *  stick click sent to the other (L3 <-> R3) is still the stick clicks. Mouse mode's own controls leave both plain. */
    fun clicksMoved(r: PadRemap?): Boolean {
        if (r == null) return false
        val clicks = setOf(ThorButton.L3, ThorButton.R3)
        fun hits(t: RemapTarget?): Boolean = when (t) {
            is RemapTarget.Button -> t.b in clicks
            is RemapTarget.Buttons -> t.bs.any { it in clicks }
            else -> false
        }
        if (r.buttons.any { (src, t) -> src !in clicks && hits(t) }) return true
        val codes = clicks.mapNotNull { PadRemap.outCode(it) }.toSet()
        return r.pads.any { (src, d) -> src !in codes && d in codes }
    }

    /** 1.5-beta4 (review): a combo of the user's on both stick clicks ([bindings]: L3 + R3 or R3 + L3) owns stick click [b]
     *  whichever goes down first: the hold never starts on top of it (the combo only fires with its first button first, so
     *  the other order used to start the timer). */
    fun combosOwn(b: ThorButton, bindings: List<Binding>): Boolean {
        val other = when (b) { ThorButton.L3 -> ThorButton.R3; ThorButton.R3 -> ThorButton.L3; else -> return false }
        return bindings.any { it.trigger.isChord && setOf(it.trigger.modifier, it.trigger.button) == setOf(b, other) }
    }

    /**
     * Both stick clicks of ONE controller held [HOLD_MS], as the game gets them (what the copy shows, as every combo reads):
     * the presses always reach the game at once (a quick L3 + R3 is the game's, never late), the hold only adds the toggle.
     * It starts when the second of the two goes down with nothing else held; any other press of that controller (a button,
     * Home, Back, a combo's button) while one of them is down spoils it until both are let go; letting go of either stops
     * it. It fires once per hold. Pure: [ButtonEngine] feeds it one controller's key presses and runs the timer.
     */
    class BothClicks {
        private var l = false
        private var r = false
        /** The timer runs: both held, nothing else since. */
        var running = false
            private set
        private var spent = false
        /** [b] went down ([othersHeld]: another of its buttons is already held; [taken]: a combo took this press). True = start
         *  the timer now. */
        fun down(b: ThorButton, othersHeld: Boolean, taken: Boolean = false): Boolean {
            val stick = b == ThorButton.L3 || b == ThorButton.R3
            if (!stick || taken) {
                if (l || r) spent = true
                running = false
                if (taken && stick) mark(b)
                return false
            }
            mark(b)
            if (l && r && !spent && !othersHeld && !running) { running = true; return true }
            return false
        }
        private fun mark(b: ThorButton) { if (b == ThorButton.L3) l = true else r = true }
        /** [b] let go. True = stop the timer. */
        fun up(b: ThorButton): Boolean {
            when (b) { ThorButton.L3 -> l = false; ThorButton.R3 -> r = false; else -> return false }
            if (!l && !r) spent = false
            return running.also { running = false }
        }
        /** The timer ran out: true = turn Mouse mode on or off now (once). */
        fun fire(): Boolean {
            if (!running || !l || !r) return false
            running = false; spent = true
            return true
        }
    }
}

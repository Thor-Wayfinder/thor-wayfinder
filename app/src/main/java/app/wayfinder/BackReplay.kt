package app.wayfinder

/**
 * 1.5-beta4 (Reddit r/AynThor, a game streaming app's "Back as Guide"): the Back Wayfinder hands to the app in front after it
 * held the Thor's Back to tell a tap from a double tap, a triple tap or a hold. Some apps tell a controller's Back from
 * Android's soft Back by the DEVICE it comes from (a real gamepad, not the virtual keyboard). Android's own Back
 * (GLOBAL_ACTION_BACK) comes from the virtual keyboard, so with the input layer off those apps took the Thor's Back for the
 * soft one. Now a plain Back comes out of a pad whenever one can carry it, and Back is not held at all when nothing would
 * read its gestures. Pure, JVM-tested (BackReplayTest).
 */
internal object BackReplay {
    /** Where a plain Back goes: [OWN_PAD] a connected controller's own pad ("E p"), [SEAT] the docked / seated controller's
     *  reader ("E p", out of its pad or the copy), [COPY] the Thor's copy ("G p"), [THOR_PAD] AYN's own pad of the Thor (the
     *  root helper writes it into its node, "N"), [ANDROID] Android's Back (GLOBAL_ACTION_BACK). */
    enum class Way { OWN_PAD, SEAT, COPY, THOR_PAD, ANDROID }

    /**
     * [src] the controller whose Back it is (as its presses count: 0 = the Thor, or the controller playing as it);
     * [srcCanPress] its own Wayfinder pad is there; [seatCanPress] (src 0) a controller plays as the Thor's and its pad is
     * there; [layer] the input layer runs; [homeHeld] the Thor's Home is held (the copy keeps a virtual press silent then);
     * [helper] the root helper is connected; [awake] the screen is on (asleep, nothing new: Android's Back, as before).
     * [backHeld] that controller's own Back is still held (a Back hold, or a combo that fires while Back is down): Android's
     * Back, on every way. 1.5-beta4 review: on AYN's pad the kernel drops a press of a key already down, and our release then
     * ended the hand's (its real release was dropped: no Back for the app, Back stuck held in the engine, the next Home
     * taken for "Home + Back"); the copy keeps a virtual press silent under a held Back (fx/wfmap.h); and on any pad the
     * replay's window took the hand's release for ours (Back stuck held the same way).
     */
    fun way(src: Int, srcCanPress: Boolean, seatCanPress: Boolean, layer: Boolean, homeHeld: Boolean,
            helper: Boolean, awake: Boolean, backHeld: Boolean = false): Way = when {
        backHeld -> Way.ANDROID
        src > 0 -> if (srcCanPress) Way.OWN_PAD else Way.ANDROID
        seatCanPress -> Way.SEAT
        layer -> if (homeHeld) Way.ANDROID else Way.COPY
        helper && awake -> Way.THOR_PAD
        else -> Way.ANDROID
    }

    /**
     * Must Wayfinder hold Back ([bindings]: the app's effective ones)? Only when something reads it: a Back combo (Back as
     * the first button), or a press of Back alone bound to anything but a plain Back on a tap. A lone "Tap → Back" holds
     * nothing back: the hand's own Back goes on, untouched, as if Wayfinder wasn't there.
     */
    fun holdsBack(bindings: List<Binding>): Boolean = bindings.any {
        it.trigger.modifier == ThorButton.BACK ||
            (it.trigger.button == ThorButton.BACK && !it.trigger.isChord && !plainTap(it))
    }

    private fun plainTap(b: Binding) = b.trigger.press == Press.TAP && b.action == ThorAction.BACK

    /**
     * Debug log only (the key logger in app/src/debug): would an app that turns only a controller's Back into a button take
     * this Back for one? As read in such an app's source (facts only): KEYCODE_BACK with no FLAG_VIRTUAL_HARD_KEY, from a
     * real input device ([deviceId] > 0, [found]) that is a gamepad ([gamepad] source, or a joystick with X / Y axes:
     * [joystickXY]); an internal device only while no internal device declares Select ([internalSelect]).
     */
    fun padLike(deviceId: Int, virtualHardKey: Boolean, found: Boolean, gamepad: Boolean, joystickXY: Boolean,
                external: Boolean, internalSelect: Boolean): Boolean =
        deviceId > 0 && !virtualHardKey && found && (gamepad || joystickXY) && (external || !internalSelect)
}

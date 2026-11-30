package app.wayfinder.deck

import android.view.InputDevice
import android.view.KeyEvent as K

/**
 * 1.5-beta3 (KBD-147, dfix3): "Wayfinder Keys", Keyboard & mouse's own keyboard device. Pure rules (KeysDeviceTest); the
 * device itself lives in the root helper ([app.wayfinder.RootInjector]), made with Android's `uinput` tool like the
 * trackpad's mouse.
 *
 * Why: Android gives every injected key the device id -1 ("Virtual"), `input keyevent`'s too, and AYN runs
 * `input keyevent 60` (no source) after every `screen_focus_lock` write. RetroArch 1.22.2 sorts a device once, by the first
 * event it gets from it (android_input.c `handle_hotplug`): a source of exactly KEYBOARD makes it a keyboard, anything else
 * a controller. When AYN's key came first, "Virtual" became a controller and the deck's keys were its buttons: the Emulator
 * pad's Menu (F1) and every keyboard hotkey did nothing (device check). The deck's
 * keys now come from this device when it can carry them ([viaDevice]); everything else is injected as before.
 *
 * Platform facts (AOSP 13 EventHub.cpp, Generic.kl / Generic.kcm, read for this fix):
 * - A keyboard with a key Android reads as Q is "alphabetic", a physical keyboard: Android's configuration changes, on-screen
 *   keyboards hide and some games restart (the reason the deck injected). Q is the only key tested, so Q is not here.
 * - The D-pad source needs DPAD_UP, DOWN, LEFT, RIGHT AND CENTER: no key maps to CENTER here (KEY_SELECT, 353), so the arrows
 *   come too and the source stays exactly KEYBOARD (RetroArch's test).
 * - No gamepad button: never a controller (no controller number; PadLayer, ExtPads and ctl_ids.sh skip it).
 * - Caps Lock, Num Lock and the numpad stay injected: on a device they change characters through Android's lock state,
 *   injected they never did. Media keys, Back and Home stay injected too (system keys, not a keyboard's).
 * - Generic.kcm and Virtual.kcm type every key here the same: a key types what it typed when injected.
 */
internal object KeysDevice {
    const val NAME = "Wayfinder Keys"
    /** The trackpad mouse's vendor ([app.wayfinder.RootInjector]): never AYN's 0x2020, so no controller code reads it. */
    const val VENDOR = 6969
    /** The mouse is 2. */
    const val PRODUCT = 3

    /** The device appears within this after its start, or the deck's keys stay injected for this helper run. */
    const val START_WAIT_MS = 3000L
    const val POLL_MS = 50L
    /** Still listed this long after it appeared (AYN's rsinput didn't take it away). */
    const val SETTLE_MS = 300L
    /** Starts per helper run. RetroArch keeps 3 keyboard places for its whole run and never frees one: each new device takes
     *  one, so the device is made once and kept (a 4th would be sorted as a controller). */
    const val MAX_STARTS = 2

    /** AYN's lock property: "1" = keys of the controller go to the top screen. */
    const val LOCK_PROP = "persist.sys.input.dispaly"

    /** Android key code → the Linux key code Generic.kl maps to it (the device's keys). */
    private val SCAN: Map<Int, Int> = buildMap {
        put(K.KEYCODE_ESCAPE, 1)
        for (i in 1..9) put(K.KEYCODE_0 + i, 1 + i)                 // 1..9 = KEY_1..KEY_9 (2..10)
        put(K.KEYCODE_0, 11)
        put(K.KEYCODE_MINUS, 12); put(K.KEYCODE_EQUALS, 13); put(K.KEYCODE_DEL, 14); put(K.KEYCODE_TAB, 15)
        // KEY_Q (16) left out on purpose: a Q makes the device a physical keyboard to Android
        put(K.KEYCODE_W, 17); put(K.KEYCODE_E, 18); put(K.KEYCODE_R, 19); put(K.KEYCODE_T, 20); put(K.KEYCODE_Y, 21)
        put(K.KEYCODE_U, 22); put(K.KEYCODE_I, 23); put(K.KEYCODE_O, 24); put(K.KEYCODE_P, 25)
        put(K.KEYCODE_LEFT_BRACKET, 26); put(K.KEYCODE_RIGHT_BRACKET, 27); put(K.KEYCODE_ENTER, 28); put(K.KEYCODE_CTRL_LEFT, 29)
        put(K.KEYCODE_A, 30); put(K.KEYCODE_S, 31); put(K.KEYCODE_D, 32); put(K.KEYCODE_F, 33); put(K.KEYCODE_G, 34)
        put(K.KEYCODE_H, 35); put(K.KEYCODE_J, 36); put(K.KEYCODE_K, 37); put(K.KEYCODE_L, 38)
        put(K.KEYCODE_SEMICOLON, 39); put(K.KEYCODE_APOSTROPHE, 40); put(K.KEYCODE_GRAVE, 41); put(K.KEYCODE_SHIFT_LEFT, 42)
        put(K.KEYCODE_BACKSLASH, 43)
        put(K.KEYCODE_Z, 44); put(K.KEYCODE_X, 45); put(K.KEYCODE_C, 46); put(K.KEYCODE_V, 47); put(K.KEYCODE_B, 48)
        put(K.KEYCODE_N, 49); put(K.KEYCODE_M, 50)
        put(K.KEYCODE_COMMA, 51); put(K.KEYCODE_PERIOD, 52); put(K.KEYCODE_SLASH, 53); put(K.KEYCODE_SHIFT_RIGHT, 54)
        put(K.KEYCODE_ALT_LEFT, 56); put(K.KEYCODE_SPACE, 57)
        for (i in 0..9) put(K.KEYCODE_F1 + i, 59 + i)                // F1..F10 (59..68)
        put(K.KEYCODE_SCROLL_LOCK, 70)                               // RetroArch's Game focus (no character depends on it)
        put(K.KEYCODE_F11, 87); put(K.KEYCODE_F12, 88)
        put(K.KEYCODE_CTRL_RIGHT, 97); put(K.KEYCODE_SYSRQ, 99); put(K.KEYCODE_ALT_RIGHT, 100)
        put(K.KEYCODE_MOVE_HOME, 102); put(K.KEYCODE_DPAD_UP, 103); put(K.KEYCODE_PAGE_UP, 104); put(K.KEYCODE_DPAD_LEFT, 105)
        put(K.KEYCODE_DPAD_RIGHT, 106); put(K.KEYCODE_MOVE_END, 107); put(K.KEYCODE_DPAD_DOWN, 108); put(K.KEYCODE_PAGE_DOWN, 109)
        put(K.KEYCODE_INSERT, 110); put(K.KEYCODE_FORWARD_DEL, 111); put(K.KEYCODE_BREAK, 119)
        put(K.KEYCODE_META_LEFT, 125); put(K.KEYCODE_META_RIGHT, 126)
    }

    /** The Linux key [keyCode] is on this device, or null: it is injected. */
    fun scanOf(keyCode: Int): Int? = SCAN[keyCode]

    /** A custom combo key's own modifiers (Ctrl+Q, Shift+Numpad 8) go the way its base key [baseCode] can go: the device
     *  only when it carries the base key too. Else the base key is injected and would reach the app BEFORE a modifier sent
     *  on the slower device path (the uinput tool, InputReader, the accessibility key filter): a plain Q in an SDL game
     *  (dfix3 review). Latched modifiers are not a combo's (pressed long before). */
    fun comboModsOnDevice(baseCode: Int): Boolean = scanOf(baseCode) != null

    /** Every key the device declares (sorted). */
    val scanCodes: List<Int> get() = SCAN.values.sorted()

    /** What a modifier key adds to the meta state while it is down on the device (0 for any other key). */
    fun modifierMeta(keyCode: Int): Int = when (keyCode) {
        K.KEYCODE_SHIFT_LEFT -> K.META_SHIFT_ON or K.META_SHIFT_LEFT_ON
        K.KEYCODE_SHIFT_RIGHT -> K.META_SHIFT_ON or K.META_SHIFT_RIGHT_ON
        K.KEYCODE_CTRL_LEFT -> K.META_CTRL_ON or K.META_CTRL_LEFT_ON
        K.KEYCODE_CTRL_RIGHT -> K.META_CTRL_ON or K.META_CTRL_RIGHT_ON
        K.KEYCODE_ALT_LEFT -> K.META_ALT_ON or K.META_ALT_LEFT_ON
        K.KEYCODE_ALT_RIGHT -> K.META_ALT_ON or K.META_ALT_RIGHT_ON
        K.KEYCODE_META_LEFT -> K.META_META_ON or K.META_META_LEFT_ON
        K.KEYCODE_META_RIGHT -> K.META_META_ON or K.META_META_RIGHT_ON
        else -> 0
    }

    private const val MODS = K.META_SHIFT_ON or K.META_CTRL_ON or K.META_ALT_ON or K.META_META_ON

    /** The meta state of the modifier keys [down] on the device. */
    fun heldMeta(down: Collection<Int>): Int = down.fold(0) { acc, c -> acc or modifierMeta(c) }

    /** AYN's lock lets a keyboard key reach [display]: no lock, or the lock's top screen. Another value (unknown to us): no. */
    fun lockAllows(lock: String?, display: Int): Boolean = when (lock?.trim()) {
        null, "", "0" -> true
        "1" -> display == android.view.Display.DEFAULT_DISPLAY
        else -> false
    }

    /**
     * A deck key pressed now goes down on the device, not injected. A device's keys go to Android's focused screen, an
     * injected key to the screen it names ([display], the game's): so only when the focused screen IS the game's
     * ([focused], read live by the helper) and AYN's lock can't send it elsewhere ([lockAllows]). A modifier goes whenever
     * the device can carry it; another key only when the device's own modifiers say what the deck's do ([meta] vs
     * [heldMeta]: the device's meta state is its own keys', an injected key carries the deck's). Not [ready]: injected.
     */
    fun viaDevice(ready: Boolean, keyCode: Int, meta: Int, heldMeta: Int, display: Int, focused: Int?, lock: String?,
                  trustLock: Boolean = false): Boolean =
        ready && scanOf(keyCode) != null && display >= 0 && lockAllows(lock, display) &&
            (focused == display || (trustLock && lock?.trim() == "1" && display == android.view.Display.DEFAULT_DISPLAY)) &&
            (modifierMeta(keyCode) != 0 || (meta and MODS) == (heldMeta and MODS))

    /** Device check only, debug builds only (`setprop debug.wayfinder.keyslock 1`, never set by the app; a release build
     *  never reads it): with AYN's lock on and the game on top,
     *  the device's keys are used even when Android's focus is on the bottom screen, to see whether AYN's lock sends a
     *  keyboard's keys to the top as it does the controller's (THOR_INPUT_MAP "AYN lock"). Unknown until then: off. */
    const val TRUST_LOCK_PROP = "debug.wayfinder.keyslock"

    /** Why Android's view of the device rules it out (then it is closed and the keys stay injected), or null: a plain keyboard,
     *  not alphabetic, source exactly KEYBOARD (what RetroArch takes for a keyboard; no D-pad, no gamepad). */
    fun refused(sources: Int, keyboardType: Int): String? = when {
        keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC -> "alphabetic"
        sources != InputDevice.SOURCE_KEYBOARD -> "sources 0x" + Integer.toHexString(sources)
        keyboardType != InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC -> "keyboard type $keyboardType"
        else -> null
    }

    /** The device is Wayfinder Keys (Wayfinder Keyboard passes its keys through, as an injected key's). */
    fun isOurs(name: String?, vendor: Int, product: Int): Boolean = name == NAME && vendor == VENDOR && product == PRODUCT

    /** The `uinput` tool's line that makes the device: EV_KEY (1) with [scanCodes]. */
    fun registerLine(): String =
        """{"id":1,"command":"register","name":"$NAME","vid":$VENDOR,"pid":$PRODUCT,"bus":"usb",""" +
            """"configuration":[{"type":100,"data":[1]},{"type":101,"data":[${scanCodes.joinToString(",")}]}]}"""

    /** One key down or up, then SYN_REPORT. */
    fun keyLine(scan: Int, down: Boolean): String =
        """{"id":1,"command":"inject","events":[1,$scan,${if (down) 1 else 0},0,0,0]}"""
}

/**
 * Which way each of the deck's keys went (the helper's command thread; pure, KeysDeviceTest): a key that went down on Wayfinder
 * Keys comes up there, an injected one is injected up. A device that went away let go of its keys itself (the kernel does it
 * when a uinput device is removed): their releases send nothing, and a press meanwhile is injected, so nothing stays down.
 */
internal class KeysRoute {
    enum class Up { DEVICE, INJECT, NOTHING }

    private val down = LinkedHashSet<Int>()
    /** The keys down on the device now. */
    val held: Set<Int> get() = down

    /** [code] pressed: true = it goes down on the device ([KeysDevice.viaDevice]; a key already down there stays there). [alive]:
     *  the device is up; [focused] / [lock]: Android's focused screen and AYN's lock property, read now. */
    fun press(code: Int, meta: Int, display: Int, alive: Boolean, focused: Int?, lock: String?, trustLock: Boolean = false): Boolean {
        if (!alive) { down.remove(code); return false }
        val via = code in down || KeysDevice.viaDevice(true, code, meta, KeysDevice.heldMeta(down), display, focused, lock, trustLock)
        if (via) down += code
        return via
    }

    /** The press of [code] could not be written: it is injected instead (and so is its release). */
    fun failed(code: Int) { down.remove(code) }

    /** [code] let go: where its release goes. */
    fun release(code: Int, alive: Boolean): Up = when {
        !down.remove(code) -> Up.INJECT
        alive -> Up.DEVICE
        else -> Up.NOTHING
    }
}

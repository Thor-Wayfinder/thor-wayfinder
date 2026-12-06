package app.wayfinder

import android.app.Activity

/**
 * 1.5-beta4 (fix round, K2 / K3 / T2 / T4 on the fake dock): Wayfinder's own activity windows (the Hub and Game controls, the
 * guide and its notes) that hold the window focus, and their screen. Wayfinder Keyboard asks it when the field asking for
 * keys is in Wayfinder's own process (its input binding's pid): that window's screen is the field's, whatever accessibility
 * lists. Accessibility tracks no window at all on some screens (the fake dock's simulated display: the window dump's
 * `mWindowsForAccessibilityObserver` had none for it), so the Hub's Search on the TV was read as the keyboard window's screen
 * (the top) and no keys showed anywhere. Main thread. Weak: a window gone is forgotten with it.
 */
object OwnWindows {
    private val focused = java.util.WeakHashMap<Activity, Boolean>()

    /** [a]'s window gained or lost the focus. */
    fun focus(a: Activity, has: Boolean) { if (has) focused[a] = true else focused.remove(a) }

    /** The screens of Wayfinder's own windows that have the focus now (each screen keeps its own focused window on the Thor,
     *  so the Hub on one and the guide on the other can both have it). */
    fun focusedDisplays(): List<Int> = focused.keys.filter { !it.isFinishing && it.hasWindowFocus() }
        .mapNotNull { runCatching { it.window?.peekDecorView()?.display?.displayId }.getOrNull() }

    /** Fix round 12-03f: the field's screen from Wayfinder's own focused windows, [focus] the focus model's screen
     *  ([app.wayfinder.keyboard.KeyboardRules.ownScreen]); null: none, or no way to tell which. */
    fun focusedDisplay(focus: Int?): Int? = app.wayfinder.keyboard.KeyboardRules.ownScreen(focusedDisplays(), focus)
}

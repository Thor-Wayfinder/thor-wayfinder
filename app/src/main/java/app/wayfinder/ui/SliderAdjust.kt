package app.wayfinder.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/*
 * 1.5-beta3 b3zb (T39, the owner chose option B): in the quick panel a slider no longer changes when the controller merely
 * passes over it (one Down too many landed on Brightness, and Right changed it at once). A focused slider there is a stop
 * like any other: Left / Right move on. A starts adjusting it (drawn: the knob filled in the accent, an accent edge; the
 * panel's page row says "◀▶ adjust · (A) or (B) done"), Left / Right then change it, A or B ends it. B only ends it: the
 * panel stays open. Touch is unchanged (a tap or a drag sets it at once). A window that provides [LocalSliderAdjust] (the
 * quick panel) gets this; every other window's sliders work as before.
 */

/** The window's sliders that wait for A ([LocalSliderAdjust]): the one being adjusted now, and whether one has the focus. */
class SliderAdjust {
    /** A slider of this window is being adjusted now. */
    var on by mutableStateOf(false)
        private set
    /** A slider of this window has the focus now (adjusted or not). */
    var focused by mutableStateOf(false)
        private set
    private var owner: Any? = null
    private var focusOwner: Any? = null

    /** [who] starts being adjusted (A). */
    fun start(who: Any) { owner = who; on = true }
    /** [who] stops being adjusted (A, B, the focus leaving it, it leaving the screen); nothing if another one is. */
    fun end(who: Any) { if (owner === who) { owner = null; on = false } }
    /** [who] is the slider being adjusted. */
    fun isOn(who: Any): Boolean = on && owner === who
    /** [who] gained ([has] true) or lost the focus; a loss counts only for the one that has it. */
    fun focus(who: Any, has: Boolean) {
        if (has) { focusOwner = who; focused = true } else if (focusOwner === who) { focusOwner = null; focused = false }
    }
}

/** Provided by a window whose sliders wait for A (the quick panel); null everywhere else. */
val LocalSliderAdjust = staticCompositionLocalOf<SliderAdjust?> { null }

/** What a key does on a slider. Pure (SliderAdjustTest). */
object SliderKeys {
    enum class Key { LEFT, RIGHT, SELECT, OTHER }
    enum class Act {
        /** The value moves one step (taken). */
        CHANGE,
        /** A: adjusting starts (on its release, [ReleaseGate]). */
        START,
        /** A: adjusting ends (on its release). */
        DONE,
        /** Not taken: the key goes on (the focus moves, the window's own keys). */
        PASS,
    }

    /** [key] on a slider. [aToAdjust]: the window's sliders wait for A ([LocalSliderAdjust]); [adjusting]: this one is
     *  being adjusted; [atLimit]: it is at the end [key] points to; [inRow]: in a SliderRow (at a limit the key goes on to
     *  the row's other controls). Without [aToAdjust], as before b3zb. */
    fun act(key: Key, aToAdjust: Boolean, adjusting: Boolean, atLimit: Boolean, inRow: Boolean): Act {
        val side = key == Key.LEFT || key == Key.RIGHT
        if (!aToAdjust) return if (side && !(inRow && atLimit)) Act.CHANGE else Act.PASS
        return when {
            key == Key.SELECT -> if (adjusting) Act.DONE else Act.START
            // adjusting: Left / Right stay on it, also at a limit (nothing changes there, the focus stays)
            side -> if (adjusting) Act.CHANGE else Act.PASS
            else -> Act.PASS
        }
    }
}

package app.wayfinder.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import kotlinx.coroutines.launch

/**
 * dev build 16 (WP7): what every Wayfinder window gives its pages — one Back path ([BackLayerHost]), the sheets
 * ([GlassSheet]), the focus memory, and the names of the controller in hand (a PlayStation player sees ✕ ○ □ △ and PS;
 * with the Thor in hand they are the Thor's). Thor-only surfaces provide the Thor's names themselves. Used by
 * MainActivity, the quick panel and the companion screen.
 * Build 18 (E7, V01): a window that gets the controller back keeps its focus ([KeepFocusOnReturn]).
 * 1.5-beta4 (O-Y-1): a panel or sheet open when the focus falls out of the window gets it back ([ModalFocus]).
 */
@Composable
fun WindowRoot(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheets = remember { SheetHost(scope) }
    val mem = remember { FocusMemory() }
    val modals = remember { ModalFocus() }
    val info = LocalWindowInfo.current
    // whether anything in the window has the focus (a plain holder: read when the window comes back, never drawn)
    val inside = remember { booleanArrayOf(false) }
    KeepFocusOnReturn(mem, inside, modals)
    BackLayerHost {
        CompositionLocalProvider(LocalSheetHost provides sheets, LocalFocusMemory provides mem, LocalModalFocus provides modals,
            LocalPadLook provides app.wayfinder.ButtonNames.handLook) {
            Box(Modifier.fillMaxSize().onFocusChanged {
                inside[0] = it.hasFocus
                // 1.5-beta4 (O-Y-1): the focus left the window while a panel or sheet is open (its focused row went with a
                // re-laid slot): the newest one gets it back, once the page's own requests had their frames
                if (!it.hasFocus && modals.open.isNotEmpty()) scope.launch { modals.rescue(info, inside, "fell_out") }
            }) { content(); SheetLayer(sheets) }
        }
    }
}

/**
 * 1.5-beta4 (O-Y-1, a device trace): the window's open panels and sheets, newest last, each by the requester
 * that enters it (its first row, or its group). Game controls' page moved to the other screen with a button's panel open:
 * the panel was laid out again in another slot (beside the drawing on the top, beside the mini drawing on the bottom), the
 * focused row went with the old slot, Compose cleared the focus, and nothing put it back while the panel stayed open: the
 * keys reached the window and went nowhere (Y, the D-pad), only B came through as Back. Any panel or sheet open during a
 * move, not one page's: when the focus falls out of the window ([WindowRoot]) or the window gets the focus back with
 * nothing focused ([KeepFocusOnReturn], its control gone), the newest open one is entered ([FocusRescueRules.rescue]).
 * Main thread.
 */
class ModalFocus internal constructor() {
    internal val open = ArrayList<FocusRequester>()

    /** The focus is nowhere in the window ([inside] false) with the window focused and one open: the newest one is
     *  entered after the frames the page's own requests use ([requestAfterLayout]: 3). [why] for the debug trace. */
    internal suspend fun rescue(info: WindowInfo, inside: BooleanArray, why: String) {
        repeat(3) { withFrameNanos { } }
        if (!FocusRescueRules.rescue(info.isWindowFocused, inside[0], open.size)) return
        val ok = open.lastOrNull()?.requestAfterLayout(2) == true
        // debug builds only (WfFocus, the O-Y-1 trace): the device pass proves the panel took the focus back
        if (app.wayfinder.BuildConfig.DEBUG) android.util.Log.d("WfFocus", "window rescue ($why): ${if (ok) "panel or sheet focused" else "not attached"} open=${open.size}")
    }
}

val LocalModalFocus = staticCompositionLocalOf<ModalFocus?> { null }

/** 1.5-beta4 (O-Y-1): a panel or sheet is open while [open] ([target]: what enters it) — the window's [ModalFocus]. */
@Composable
fun OpenModal(target: FocusRequester, open: Boolean = true) {
    val m = LocalModalFocus.current ?: return
    DisposableEffect(m, target, open) {
        if (open) m.open += target
        onDispose { m.open.remove(target) }
    }
}

/** 1.5-beta4 (O-Y-1): pure (FocusRescueTest). */
object FocusRescueRules {
    /** The window has the focus ([windowFocused]), nothing in it does ([inside] false) and [modals] panels or sheets are
     *  open: the newest is entered. Nothing open: as before (the page's entry and arrival rules). */
    fun rescue(windowFocused: Boolean, inside: Boolean, modals: Int): Boolean = windowFocused && !inside && modals > 0
}

/**
 * Build 18 (E7, V01): the controller went to the other screen and came back (Home + RS down / up), or the quick panel or
 * Keyboard & mouse opened and closed — the focus landed on the window's first focusable (the Hub's "Support me on Ko-fi":
 * one A opened a web page). The control focused when the window LOST the focus is asked again when it gets it back:
 * [FocusMemory.last] then may already name what Compose focused on return. Not when the focus stayed where it was (a
 * control that doesn't report itself to the memory — a slider — keeps it). A requester that left the composition (the page
 * changed meanwhile: a deep link, a panel tile) throws: the new page's entry stays. A sheet open then gets its control back.
 * 1.5-beta4 (O-Y-1): that control gone (or none saved) and nothing focused with a panel or sheet open: the newest one.
 */
@Composable
private fun KeepFocusOnReturn(mem: FocusMemory, inside: BooleanArray, modals: ModalFocus) {
    val info = LocalWindowInfo.current
    LaunchedEffect(info, mem) {
        var saved: FocusRequester? = null
        snapshotFlow { info.isWindowFocused }.collect { focused ->
            if (!focused) { saved = mem.last; return@collect }
            val s = saved ?: run { if (!inside[0] && modals.open.isNotEmpty()) modals.rescue(info, inside, "back_none_saved"); return@collect }
            withFrameNanos { }
            if (inside[0] && mem.last === s) return@collect             // still where it was
            var ok = runCatching { s.requestFocus() }.isSuccess
            // the window's own touch-mode change can still clear it on the frames after: once more if nothing has it
            if (ok) { withFrameNanos { }; withFrameNanos { }; if (!inside[0]) ok = runCatching { s.requestFocus() }.isSuccess }
            // debug builds only: the lead's device check (adb logcat -s ThorFocus)
            if (app.wayfinder.BuildConfig.DEBUG) android.util.Log.d("ThorFocus", "window back: ${if (ok) "focus restored" else "control gone"}")
            if (!ok && !inside[0] && modals.open.isNotEmpty()) modals.rescue(info, inside, "back_control_gone")
        }
    }
}

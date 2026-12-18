package app.wayfinder.keyboard

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import app.wayfinder.MainActivity
import app.wayfinder.ScreenSize
import app.wayfinder.ui.ThorGlassTheme

/**
 * The keyboard drawn on the OTHER screen (the text field's screen keeps its full
 * size). An accessibility overlay: it can live on any display, and being
 * NOT_FOCUSABLE its touches never move input focus away from the field — keystrokes
 * go through the IME's InputConnection as usual. The real background shows through,
 * blurred (same system blur as the Hub's glass).
 */
class KeyboardOverlay(private val service: AccessibilityService) {

    private var view: ComposeView? = null
    private var wm: WindowManager? = null
    private var owner: ComposeOwner? = null
    var displayId: Int? = null
        private set

    private var lp: WindowManager.LayoutParams? = null

    /** A password / PIN field: the overlay stays out of screenshots and recordings (which key
     *  lights up gives the password away even with the preview masked). Only then: for any
     *  other field it blocked the user's own screenshots of that screen, and Wayfinder's move
     *  animation / light sampling of it (release test 2026-09-24). */
    fun setSecure(on: Boolean) {
        if (view == null) return
        val p = lp ?: return
        if (((p.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0) == on) return
        // Re-created, not updateViewLayout(): an in-place update re-laid the window out at the
        // TOP screen's width — keys cut off at the right (release test 2026-09-24)
        val d = displayId ?: return; val i = ime ?: return
        // 1.5.1 (GitHub #169): in the same half (a TV's half-screen keys went full screen after a password box)
        val a = area
        hide(); show(d, i, on, a)
    }

    private var ime: ThorKeyboardService? = null
    private val mainH = android.os.Handler(android.os.Looper.getMainLooper())

    /** Review fix (step L): "How the keys look" changed while it shows: the system blur behind it follows ([blur]: Glass keys
     *  yes, Plain and Black keys no). Re-created, as [setSecure] does (not updateViewLayout()); the keys' state is the IME's. */
    private fun reblur(blur: Boolean) {
        if (view == null || Build.VERSION.SDK_INT < 31) return
        val p = lp ?: return; val w = wm ?: return
        val want = blur && w.isCrossWindowBlurEnabled
        if (((p.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0) == want) return
        val d = displayId ?: return; val i = ime ?: return
        val secure = (p.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        val a = area                                            // 1.5.1 (GitHub #169): the same half, as setSecure
        hide(); show(d, i, secure, a)
    }

    /** 1.5.1 (GitHub #169): the part of its screen the overlay takes now ([show]'s [area]). */
    internal var area: KeyboardRules.KeysArea = KeyboardRules.KeysArea.FULL
        private set

    /** Show on [displayId] (replacing any other placement). [KeyboardRules.OverlayResult.UP] if it's up, else why not (1.5-beta4,
     *  T4). GitHub #153: [area] LOWER, the lower half only (keys on the field's own screen, a TV: the app stays in sight above
     *  them, as with the keyboard window); 1.5.1 (GitHub #169): UPPER, the upper half (the text box is in the lower half);
     *  FULL, the whole screen. Half-screen keys draw the small key sizes ([ThorKeyboardPanel]'s compact). */
    internal fun show(displayId: Int, ime: ThorKeyboardService, secure: Boolean = false, area: KeyboardRules.KeysArea = KeyboardRules.KeysArea.FULL): KeyboardRules.OverlayResult {
        if (view != null && this.displayId == displayId && this.area == area) { setSecure(secure); return KeyboardRules.OverlayResult.UP }
        hide()
        this.ime = ime
        val half = area != KeyboardRules.KeysArea.FULL
        val display = service.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return KeyboardRules.OverlayResult.NO_DISPLAY
        val ctx = service.createDisplayContext(display)
        val wm = ctx.getSystemService(WindowManager::class.java)
        val owner = ComposeOwner()
        val v = ComposeView(ctx).apply {
            owner.attach(this)
            setContent {
                // 1.5-beta3 (step L): the keys' own look (Keyboard › How the keys look), this window only
                ThorGlassTheme(dark = ime.isDark()) { app.wayfinder.ui.KeyboardLook { app.wayfinder.ui.CappedFontScale {
                    // review fix (step L): the system blur follows "How the keys look" while it shows ([reblur])
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        androidx.compose.runtime.snapshotFlow { app.wayfinder.ui.KeyLooks.blurs(service) }
                            .collect { blur -> mainH.post { reblur(blur) } }
                    }
                    ThorKeyboardPanel(
                        ime.kb, overlay = true, preview = ime.preview, compact = half,
                        modifier = Modifier.fillMaxSize(),
                        onHide = { ime.close() },
                        moveLabel = ime.overlayMoveLabel(),
                        onMove = { ime.moveToSameScreen() },
                    )
                }}}
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            // b3zc: the screen's height from ScreenSize (a display context's metrics follow the focused screen: ScreenSizeTest)
            if (half) ScreenSize.real(service, displayId)?.let { (it.y * KeyboardRules.FIELD_KEYS_PART).toInt() } ?: WindowManager.LayoutParams.MATCH_PARENT
            else WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                (if (secure) WindowManager.LayoutParams.FLAG_SECURE else 0),
            PixelFormat.TRANSLUCENT,
        ).apply {
            // 1.5-beta3 (step L): the system blur only behind Glass keys (Plain and Black keys draw none)
            if (Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled && app.wayfinder.ui.KeyLooks.blurs(service)) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = MainActivity.BLUR_RADIUS_PX
            }
            if (half) gravity = if (area == KeyboardRules.KeysArea.UPPER) android.view.Gravity.TOP else android.view.Gravity.BOTTOM
            dimAmount = 0f
            title = "ThorKeyboard"
        }
        return try {
            wm.addView(v, lp)
            view = v; this.wm = wm; this.owner = owner; this.displayId = displayId; this.lp = lp; this.area = area
            KeyboardRules.OverlayResult.UP
        } catch (e: Exception) {
            Log.w("ThorKeyboard", "overlay on display $displayId failed: ${e.message}")
            owner.destroy(); KeyboardRules.overlayRefusal(e.message)
        }
    }

    fun hide() {
        val v = view ?: return
        runCatching { wm?.removeViewImmediate(v) }
        owner?.destroy()
        view = null; wm = null; owner = null; displayId = null; lp = null; area = KeyboardRules.KeysArea.FULL
    }
}

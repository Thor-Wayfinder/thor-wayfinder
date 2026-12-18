package app.wayfinder

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import android.view.KeyEvent
import android.util.Log
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.wayfinder.ui.Icon
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassScreen
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.GlassSlider
import app.wayfinder.ui.GlassSwitchRow
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.requestAfterLayout
import app.wayfinder.ui.ThorGlassTheme
import app.wayfinder.ui.Radii
import app.wayfinder.ui.panelPadding
import app.wayfinder.ui.PanelLook
import app.wayfinder.ui.PanelText
import app.wayfinder.ui.TextRole
import app.wayfinder.ui.dimmed
import app.wayfinder.ui.slashed
import androidx.compose.foundation.layout.Spacer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import app.wayfinder.ui.track
import app.wayfinder.ui.frost
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.addOutline
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*

/**
 * Wayfinder's quick panel — our replacement for AYN's drawer. Opens on the bottom screen from
 * the AYN button (App settings → Controller) or the "Quick menu" action — over a dual-screen game's
 * second screen too (1.3); a sheet on the right of the top screen only if the bottom one can't show it.
 *
 * 1.3 (GitHub #30, #32): an ACCESSIBILITY OVERLAY window, like AYN's own drawer — not an activity.
 * An activity paused the game under it on the same screen (WatermelonDS paused, its audio drifted),
 * and closing it resumed the app below, which some frontends (iiSU) answer by jumping to their home.
 * The window takes the controller (focusable) unless "The panel takes the controller" is off (#31):
 * then it's touch-only and the game keeps the controller. B / Back or the AYN button closes it;
 * the service then puts the controller (and its lock) back.
 *
 * 1.5-beta2 (GitHub #139): docked on a TV or monitor, on the screen the TV shows (the top one, or the TV's own when the
 * controller is there: PanelRules.place), and it always takes the controller there (PanelRules.takes).
 */
object QuickPanelWindow {
    private const val TAG = "ThorPanel"
    @Volatile var displayId: Int? = null
        private set
    val isOpen get() = view != null
    /** 1.5.1 (device pass 2026-12-13): this panel takes the controller ([show]'s takes). */
    @Volatile var takes = false
        private set
    /** 1.5.1 (custom pages review F1): where a keyboard window for a field in this panel would show ([show]'s screen, the TV,
     *  the top screen lit), read by Page options' typed name ([PageSheetRules.typing]). */
    @Volatile var typePlace = PageSheetRules.TypePlace.SAME_SCREEN
        private set
    var startPerf = 0; var startFan = 4; var startMin = 60f; var startPeak = 60f
    private var view: android.view.View? = null
    private var wm: android.view.WindowManager? = null
    private var owner: PanelOwner? = null
    private var closing = false
    private var shownAt = 0L

    /** Lifecycle + saved state for Compose, and a Back dispatcher for the panel's BackLayers (dev build 16: ui/BackLayer.kt). */
    private class PanelOwner : androidx.activity.OnBackPressedDispatcherOwner {
        val base = app.wayfinder.keyboard.ComposeOwner()
        override val lifecycle get() = base.lifecycle
        override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
    }

    /** The window's root: B / Back go to the panel's Back handlers (edit mode…), else close it;
     *  a touch outside the side sheet closes it (as the activity's "finish on touch outside" did). */
    private class Root(ctx: Context, val back: () -> Unit, val outside: () -> Unit) : android.widget.FrameLayout(ctx) {
        // dev build 16 (WP7): the Hub's stick / D-pad adapter (latched per controller, touch mode left first) — Android's own
        // one-latch adapter skipped tiles with two controllers; and R3 / Start must not "click" a tile here either
        private val nav = app.wayfinder.ui.PadNav({ getChildAt(0) }, { dispatchKeyEvent(it) })
        private val padFallback = app.wayfinder.ui.PadFallbackFilter()
        /** The touch going on began outside the sheet (its moves and up are swallowed as its down was). */
        private var downOutside = false
        /** The shoulder / Start press going on was taken by the paged panel: its repeats and its release are eaten too. */
        private var shoulderTaken = false
        private var startTaken = false
        private var selectTaken = false
        /** 1.5.1 (custom pages review F2): the B / Back press going on was taken by a field that types (its typing ends). */
        private var typingTaken = false
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_BUTTON_B || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                // 1.5.1 (custom pages review F2): a field typing in the panel (Page options' name) sees B first: it ends the
                // typing there (ControllerTextField's rule), the next B closes the sheet. Taken here, B closed the sheet at once
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)
                    typingTaken = app.wayfinder.ui.TypingNow.fields > 0 && super.dispatchKeyEvent(event)
                if (typingTaken) {
                    if (event.action == KeyEvent.ACTION_UP) { typingTaken = false; super.dispatchKeyEvent(event) }
                    return true
                }
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) back()
                return true
            }
            // dev build 14 (critic 2): a connected controller's MODE (its Home is the game's) — unhandled, Android makes it Home
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return true
            // 1.5-beta3: L1 / R1 change the page (carry a lifted widget in Arrange), before the fallback filter
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1 || event.keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
                val dir = if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    shoulderTaken = PanelKeys.shoulder?.invoke(dir) == true
                    if (shoulderTaken) return true
                } else if (shoulderTaken) { if (event.action == KeyEvent.ACTION_UP) shoulderTaken = false; return true }
            }
            // 1.5-beta3: Start = the guide's next step while it runs; else dropped below as before (never a click)
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_START) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    startTaken = PanelKeys.start?.invoke() == true
                    if (startTaken) return true
                } else if (startTaken) { if (event.action == KeyEvent.ACTION_UP) startTaken = false; return true }
            }
            // b3w (device pass V, C3): A with a widget lifted drops it, wherever the focus is (after an L1 / R1 carry it could
            // be nowhere: A gave it to the first cell and dropped nothing). On its release, never a cancelled one (ReleaseGate)
            if (PanelKeys.isSelect(event.keyCode)) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    selectTaken = PanelKeys.drop?.invoke(false) == true
                    if (selectTaken) return true
                } else if (selectTaken) {
                    if (event.action == KeyEvent.ACTION_UP) { selectTaken = false; if (!event.isCanceled) PanelKeys.drop?.invoke(true) }
                    return true
                }
            }
            if (padFallback.shouldDrop(event)) return true   // R3/L3/Start must not "click"
            nav.focusForKey(event)   // b19 fix: the panel's view has the focus before a key reaches it (ui.PadNav.focusForKey)
            return super.dispatchKeyEvent(event)
        }
        override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean = nav.onMotion(ev) || super.dispatchGenericMotionEvent(ev)
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); if (!hasWindowFocus) nav.stop() }
        override fun onDetachedFromWindow() { nav.stop(); super.onDetachedFromWindow() }
        override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
            // build 18 (E2); device pass (P2-3): at the touch's own time — the service's focus-probe tap is no finger
            if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) app.wayfinder.ui.InputMode.noteTouch(ev.eventTime)
            // 1.5-beta3 review fix (step P): only a touch that BEGAN outside is the scrim's (it closes the panel). A drag begun
            // in the sheet (Arrange's) and let go beside it still gets its move and its up: the card was left lifted
            val out = ev.x < 0 || ev.y < 0 || ev.x > width || ev.y > height
            if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                downOutside = out
                if (out) { outside(); return true }
            }
            if (downOutside) return true
            return super.dispatchTouchEvent(ev)
        }
    }

    /** Open the panel on [display] (main thread). False if the window couldn't be added. [takes]: it takes the controller
     *  (1.5-beta2, GitHub #139: the service decides, always on a TV or monitor). */
    fun show(service: android.accessibilityservice.AccessibilityService, display: Int, takes: Boolean = AppSettings.panelTakesController): Boolean {
        if (view != null) return true
        val d = service.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(display) ?: return false
        this.takes = takes
        // Wide screen (the top one): a 540 dp sheet on the right, the game dimmed beside it.
        // Narrow screen (the bottom one): full screen, the app under it frosted (live blur).
        // 1.3.2: the display's REAL size — this context's cached metrics sometimes answered the TOP screen's
        // 1920 px for the bottom one: the panel then took its side-sheet form there (no blur, its own backdrop)
        // b18g (GitHub #49): the size from ScreenSize. On display 0, d carries the service's Resources, so its real
        // width was the process configuration's (the bottom screen's 537 dp with the bottom screen focused: the
        // full-screen form on the top). The density stays d's own (the display's, either way), but on a TV (below).
        val m = android.util.DisplayMetrics().also { @Suppress("DEPRECATION") d.getRealMetrics(it) }
        val px = ScreenSize.real(service, display) ?: android.graphics.Point(m.widthPixels, m.heightPixels)
        // 1.5.1 (#10): on a TV's own display the panel is drawn at the Thor's size: a density that
        // makes the screen's short side 468 dp (a 1080p TV: 369 dpi, 832 x 468 dp, the top screen's 540 dp sheet). Text,
        // cards and spacing grow together. The Thor's screens, and the top screen mirrored, keep their own density.
        val tv = runCatching { Dock.isExternal(d) }.getOrDefault(false)
        val dpi = PanelScale.densityDpi(minOf(px.x, px.y), m.densityDpi, tv)
        val density = if (dpi == m.densityDpi) m.density else dpi / 160f
        // phase B review: the window manager comes from the display context ITSELF (an AccessibilityContext: its window
        // manager carries the overlay's token). A configuration context made from it is a plain context, whose window manager
        // has no token: the overlay would be refused (BadTokenException) on every TV. The configuration context is the views' only.
        val shown = service.createDisplayContext(d)
        var base: android.content.Context = shown
        if (dpi != m.densityDpi) {
            // the configuration context carries it: Compose's density is read from the view's context (Density(context)),
            // the window's size below and setWide from its resources; the screen's dp sizes for LocalConfiguration readers
            base = base.createConfigurationContext(android.content.res.Configuration(base.resources.configuration).apply {
                densityDpi = dpi
                screenWidthDp = PanelScale.dp(px.x, dpi); screenHeightDp = PanelScale.dp(px.y, dpi)
                smallestScreenWidthDp = PanelScale.dp(minOf(px.x, px.y), dpi)
            })
        }
        val ctx = android.view.ContextThemeWrapper(base, R.style.Theme_Wayfinder_Glass)
        val wm = shown.getSystemService(android.view.WindowManager::class.java)
        AppSettings.init(ctx)
        // Every settings store the UI touches (the Hub may never have run since the app started).
        LinkedVolume.init(ctx); SpeakerTune.init(ctx); SleepSettings.init(ctx); Layouts.init(ctx)
        app.wayfinder.lights.LightSettings.init(ctx)
        AppConfigStore.init(ctx); ControlsStore.init(ctx)
        // what performance / fan / Hz were before any change here: the user's usual ones for
        // "Keep for <game>" (unless an override already recorded them)
        PanelShortcuts.startPanel(ForegroundAppService.panelTarget())   // 1.5.1 (final review): the app with its screen, read once
        // 1.5-beta3: the pages (they load the cards too)
        if (PanelPages.ON) PanelPages.load(ctx) else PanelCards.load(ctx)
        // 1.5-beta4 (GitHub #156): ClusterTune's state, read on its worker (a call only if its tile, pressed once, is on the
        // panel: after the pages loaded)
        ClusterTune.panelOpened(ctx)
        val cr = ctx.contentResolver
        startPerf = runCatching { Settings.System.getInt(cr, "performance_mode") }.getOrDefault(0)
        startFan = runCatching { Settings.System.getInt(cr, "fan_mode") }.getOrDefault(4)
        startMin = runCatching { Settings.System.getFloat(cr, "min_refresh_rate") }.getOrDefault(60f)
        startPeak = runCatching { Settings.System.getFloat(cr, "peak_refresh_rate") }.getOrDefault(60f)
        // the side sheet when the screen is wider than 700 dp (at the panel's density: a TV's is the Thor's, above)
        val sheet = px.x / density > 700
        // 1.5.1 (custom pages review F1): a keyboard WINDOW for a field on any screen but display 0 opens on display 0
        // — the top screen, over the game, for the bottom screen's panel; under this overlay on the
        // top screen's own sheet; dark or unseen for a TV's
        typePlace = PageSheetRules.typePlace(tv, sheet, display == android.view.Display.DEFAULT_DISPLAY, Dock.topLit())
        // 1.5-beta3 (step L): no window blur in the Plain look (nothing of it would show)
        val blur = !sheet && android.os.Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled && !AppSettings.plainLook
        val owner = PanelOwner()
        val root = Root(ctx, back = {
            if (owner.onBackPressedDispatcher.hasEnabledCallbacks()) owner.onBackPressedDispatcher.onBackPressed() else close()
        }, outside = { if (takes && android.os.SystemClock.uptimeMillis() - shownAt > 800) close() })
        owner.base.attach(root)
        root.setViewTreeOnBackPressedDispatcherOwner(owner)
        val compose = androidx.compose.ui.platform.ComposeView(ctx).apply {
            setContent {
                val dark = when (AppSettings.themeMode) {
                    ThemeMode.DARK, ThemeMode.BLACK -> true
                    ThemeMode.LIGHT -> false
                    ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                }
                // 1.5-beta3 b3zb (T39): the panel's sliders wait for A (ui/SliderAdjust.kt); its sheets get it too
                val sliders = androidx.compose.runtime.remember { app.wayfinder.ui.SliderAdjust() }
                androidx.compose.runtime.CompositionLocalProvider(
                    app.wayfinder.ui.LocalRealGlass provides (blur && !AppSettings.flatLook),
                    androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides owner,
                    app.wayfinder.ui.LocalSliderAdjust provides sliders,
                ) {
                    // dev build 16 (WP7): one Back path on the panel's dispatcher, its sheets, the hand's names (dev build 15, WP2)
                    ThorGlassTheme(dark = dark) { app.wayfinder.ui.CappedFontScale { app.wayfinder.ui.WindowRoot { PanelContent(takes, sheet, close = { close() }) } } }
                }
            }
        }
        root.addView(compose)
        // removed by the system (the service unbound): forget it, or it would count as open forever
        root.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {}
            override fun onViewDetachedFromWindow(v: android.view.View) { if (view === root && !closing) close() }
        })
        val W = android.view.WindowManager.LayoutParams.MATCH_PARENT
        val lp = android.view.WindowManager.LayoutParams(
            if (sheet) (540 * density).toInt() else W, W,
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                (if (takes) 0 else android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or
                // touch-only (#31): touches beside the sheet go to the game; else the sheet takes them (a tap
                // beside it closes it — and isn't also a tap in the game)
                (if (sheet && !takes) android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else 0),
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            if (sheet) {
                gravity = android.view.Gravity.END or android.view.Gravity.TOP
                // touch-only (#31): the game stays in view, undimmed — you keep playing it
                if (takes) { flags = flags or android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND; dimAmount = 0.45f }
            }
            if (blur) {
                flags = flags or android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = AppSettings.glassBlurPx()
            }
            title = "WayfinderQuickPanel"
        }
        return try {
            wm.addView(root, lp)
            view = root; this.wm = wm; this.owner = owner; displayId = display; shownAt = android.os.SystemClock.uptimeMillis()
            Log.i(TAG, "panel on display $display: dpi $dpi (own ${m.densityDpi}), tv $tv, sheet $sheet")
            sheetForm = sheet
            MainActivity.quickPanelShown(true)
            true
        } catch (e: Exception) {
            Log.w(TAG, "panel on display $display failed: ${e.message}"); owner.base.destroy(); false
        }
    }

    /** 1.5-beta3: what the panel open now switches to ([request], read and cleared by the paged panel), or the
     *  next opening starts with ([startWith], read once). Main thread. */
    internal var request by mutableStateOf<PanelStart?>(null)
    internal var startWith = PanelStart.NORMAL

    /** Main thread. The panel open: it switches to [start] now; closed: the next opening starts so. */
    fun ask(start: PanelStart) {
        if (view != null) request = start else startWith = start
    }

    /** The next opening's start, once (then back to NORMAL). */
    internal fun takeStart(): PanelStart = startWith.also { startWith = PanelStart.NORMAL }

    /** An opening that never came (cancelled by a second press, or its window couldn't be added): the start asked for it is
     *  dropped, so a later ordinary press opens the panel as usual (final review). */
    internal fun dropStart() { startWith = PanelStart.NORMAL }

    /** True while the side sheet spans the screen. */
    internal var wide by mutableStateOf(false)
        private set
    private var sheetForm = false

    /** Top screen only: the window spans the screen while side content shows. True = the window is as asked
     *  (false: it couldn't be changed, the panel then draws its side content inside itself). */
    internal fun setWide(on: Boolean): Boolean {
        val v = view ?: return false
        val w = wm ?: return false
        if (!sheetForm || wide == on) return sheetForm && wide == on
        val lp = v.layoutParams as? android.view.WindowManager.LayoutParams ?: return false
        val density = v.resources.displayMetrics.density
        lp.width = if (on) android.view.WindowManager.LayoutParams.MATCH_PARENT else (SHEET_DP * density).toInt()
        return runCatching { w.updateViewLayout(v, lp) }.onSuccess { wide = on }.isSuccess
    }

    /** The top screen's side sheet, dp. */
    const val SHEET_DP = 540

    /** Close it (any thread): the service gives the controller back. */
    fun close() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { close() }; return
        }
        val v = view ?: return
        if (closing) return
        closing = true
        try {
            runCatching { wm?.removeViewImmediate(v) }
            owner?.base?.destroy()
            view = null; wm = null; owner = null; displayId = null
            wide = false; sheetForm = false; request = null; PanelKeys.shoulder = null; PanelKeys.start = null; PanelKeys.drop = null
            MainActivity.quickPanelShown(false)
            ClusterTune.panelClosed()
            ForegroundAppService.quickPanelClosed()
        } finally { closing = false }
    }
}

/** 1.5-beta3: the keys the paged panel reads before the window's own handling (set by its composition). */
internal object PanelKeys {
    /** L1 (-1) / R1 (+1) pressed; true = taken. Set by the panel's composition. */
    @Volatile var shoulder: ((Int) -> Boolean)? = null
    /** Start pressed; true = taken (the tutorial's "next"). */
    @Volatile var start: (() -> Boolean)? = null
    /** b3w: A pressed ([go] = its release) while a widget is lifted in Arrange; true = taken (it drops it). */
    @Volatile var drop: ((go: Boolean) -> Boolean)? = null
    /** The select keys (ReleaseGate's): A, the D-pad centre, Enter. */
    fun isSelect(code: Int): Boolean = code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER ||
        code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
}

// ─────────────────────────────────────────────────────────────────────────────

private enum class ScreenMode(val label: String) { BOTH("Both screens on"), TOP("Top screen only"), BOTTOM("Bottom screen only") }

@Composable
private fun PanelContent(takes: Boolean, sheet: Boolean, close: () -> Unit) {
    val first = remember { FocusRequester() }
    // 1.5-beta2 (GitHub #139, review R1): the Screens card holds [first]; docked (or hidden in Arrange) it is not drawn and
    // the panel opened with nothing lit: Arrange (always in the header) takes the focus then
    val header = remember { FocusRequester() }
    // 1.5-beta3: the new panel (pages) behind PanelPages.ON; false = today's panel below, unchanged. The paged
    // panel gives its first focus itself (the page in view's first stop, else Arrange) by the same PanelRules.focusOnOpen(takes)
    if (PanelPages.ON) { PagedPanel(first, header, close, takes, sheet); return }
    // 1.5-beta3 (PNL-015): touch-only (it doesn't take the controller), nothing lit
    LaunchedEffect(Unit) {   // dev build 16 (WP7): after the first layout, no 150 ms
        if (PanelRules.focusOnOpen(takes) && !first.requestAfterLayout()) header.requestAfterLayout()
    }
    PanelBody(first, header, close)
}

@Composable
private fun PanelBody(first: FocusRequester, header: FocusRequester, close: () -> Unit) {
    // build 18 (E2, pF12): where the header row ends (window px) — Arrange's floating description never covers it
    val headerBottom = remember { intArrayOf(-1) }
    val headerEnd = remember { { headerBottom[0].takeIf { it >= 0 } } }
    // 1.5-beta3 (step P, phase 0): one sampler for the header and the Details card
    val stats = rememberPanelStats()
    var detailsSheet by remember { mutableStateOf(false) }
    // Edit mode arranges the shortcut tiles in place (like a home screen); B / Done leaves it.
    var editing by remember { mutableStateOf(false) }
    // 1.5-beta4 (GitHub #156): ClusterTune's first answer never opens its list over a sheet or while arranging
    androidx.compose.runtime.DisposableEffect(Unit) {
        val busy = { detailsSheet || editing }
        ClusterTune.panelBusy = busy
        onDispose { if (ClusterTune.panelBusy === busy) ClusterTune.panelBusy = null }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPanelStats provides stats) {
    GlassScreen(span = app.wayfinder.ui.AuroraSpan.BOTTOM) { Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // build 18 (E2, pF09): leaving edit mode (B, Done) puts the focus back on Arrange — it was lost off screen
            val arrangeFocus = header
            val wasEditing = remember { booleanArrayOf(false) }
            LaunchedEffect(editing) {
                if (!editing && wasEditing[0]) arrangeFocus.requestAfterLayout()
                wasEditing[0] = editing
            }
            Box(Modifier.onGloballyPositioned { headerBottom[0] = (it.positionInWindow().y + it.size.height).toInt().coerceAtLeast(0) }) {
                PanelHeader(close, editing, arrangeFocus) { editing = !editing }
            }
            // dev build 16 (WP7): a layer — what opens inside it (the "Open…" picker, a lifted tile) closes first
            if (editing) app.wayfinder.ui.BackLayer(onBack = { editing = false }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalHeaderBottom provides headerEnd) {
                    // 1.5-beta3 (step P): the cards arranged by drag and drop, as the real panel (round 8's list: DRAG = false)
                    if (PanelArrange.DRAG) ArrangeCards({ id -> ArrangeFace(id, close) }) else CardsEditor()
                    ShortcutGridEditor(columns = 4, cellHeight = 64.dp)
                }
            } else {
                // round 8: the cards the user picked, in their order (pencil → arrange)
                for ((id, shown) in PanelCards.cards) if (shown) when (id) {
                    "now" -> NowPlaying()
                    // 1.5-beta2 (GitHub #139): on a TV or monitor the Thor's screens are Dock's, not this card's
                    "screens" -> if (PanelShortcuts.uiLayout() == ScreenLayout.TWO) ScreenModeCard(first, close)   // GitHub #153: two screens only
                    "levels" -> LevelsCard()
                    // 1.5-beta3 (step P): focusable now — A opens its sheet (the last 10 minutes, its readouts)
                    "details" -> DetailsCard { detailsSheet = true }
                    "media" -> MediaCard()
                    "tiles" -> TilesGrid(close)
                    "fps" -> FpsCard(::toggleFpsCounter)   // 1.5-beta3 (step P): A turns the counter over the game on or off
                }
            }
        }
        if (detailsSheet) DetailsSheet(choose = false) { detailsSheet = false }
        if (PanelShortcuts.pairsOpen) PanelPairsDialog(close) { PanelShortcuts.pairsOpen = false }
        // build 18 (GitHub #71): the Screenshot tile asks which screen
        if (PanelShortcuts.shotAskOpen) PanelShotSheet(close) { PanelShortcuts.shotAskOpen = false }
        // 1.5-beta4 (GitHub #156): the ClusterTune tile's list
        if (ClusterTune.listOpen) PanelClusterTuneSheet { ClusterTune.listOpen = false }
    } }
    }
}

/**
 * 1.5-beta3 (step P): a card as Arrange draws it, the panel's own card made still (the editor takes the touch and the
 * controller; a media card reads once, not every 2 s). A card that would draw nothing here (no app under the panel, the
 * Screens card on a TV) shows its name instead, so it can still be moved.
 */
@Composable
internal fun ArrangeFace(id: String, close: () -> Unit, hub: Boolean = false) {
    val none = remember { FocusRequester() }
    when (id) {
        "now" -> NowPlaying(placeholder = true)
        "screens" -> if (PanelShortcuts.uiLayout() == ScreenLayout.TWO) ScreenModeCard(none, close)
            else CardPlaceholder(id, if (PanelShortcuts.uiLayout() == ScreenLayout.ONE) "Needs two screens." else "Not on a TV or monitor: Dock has the screens there.")
        "levels" -> LevelsCard()
        "details" -> DetailsCard(null)
        "media" -> MediaCard(live = false)
        // review fix (step P): the tiles once (their own grid edits them, under the cards), not a still copy too
        "tiles" -> {
            val n = PanelShortcuts.chosen(LocalContext.current).count { PanelShortcuts.allowed(it) }
            CardPlaceholder(id, "Your $n shortcuts: " + if (hub) "change them under Shortcuts below." else "arrange them in the grid below.")
        }
        "fps" -> FpsCard(null)
        else -> CardPlaceholder(id, "")
    }
}

/** A card's name where Arrange has nothing else to draw. */
@Composable
private fun CardPlaceholder(id: String, line: String) {
    val g = LocalGlass.current
    GlassPanel(Modifier.fillMaxWidth(), radius = Radii.Card) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(PanelCards.NAMES[id] ?: id, color = g.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            if (line.isNotEmpty()) Text(line, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Round 8 (2026-09-25): the app / game the panel is over and whether it has its own performance,
 * fan and refresh rate — and, once the user changed one of them here, "Keep for <game>": profiles
 * build themselves from normal use. A game gets a game profile (created as a copy of its app's).
 */
@Composable
internal fun NowPlaying(placeholder: Boolean = false, showEmpty: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth()) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val v = AppConfigStore.version.intValue
    val sample = LocalWidgetSample.current          // the debug gallery's fixed app; null = live
    val pkg = remember { if (sample != null) sample.app else ForegroundAppService.panelApp() } ?: run {
        if (placeholder) CardPlaceholder("now", "Over a game: its own performance, fan and refresh rate.")
        // 1.5.1 (panel polish B2): in a cell, over the Hub or a home screen, the empty state: one line, no dimmed title
        else if (showEmpty && LocalCellSize.current != null) GlassPanel(modifier, radius = Radii.Card) {
            Box(Modifier.fillMaxSize().panelPadding()) { EmptyBlock(widgetIcon("now"), NowWords.EMPTY) }
        }
        // 1.5-beta3: in a cell, over the Hub or a home screen, its line dimmed (no invisible hole on the page)
        else if (showEmpty) CellNotice(WidgetCatalog.ALL["now"]?.title ?: "This app's settings",
            "Over a game: its own performance, fan and refresh rate.", modifier, icon = widgetIcon("now"))
        return
    }
    val label = remember(pkg) {
        sample?.appLabel ?: runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }
    val game = remember(v) { GameProfiles.runningIn(pkg) }
    val key = game?.let { GameProfiles.key(pkg, it.game) }?.takeIf { GameProfiles.get(it) != null } ?: pkg
    val own = remember(v, key) { Profiles.get(key) }
    val eff = remember(v, pkg) { GameProfiles.effective(pkg) }       // what's applied: the game's, else the app's
    val title = game?.title ?: label
    // what a tuner (ClusterTune / Pulse) owns isn't applied: not listed
    val tuner = remember { Tuners.installed(ctx) }
    val pulse = tuner == "Pulse"
    // 1.5.1 (D#128): "fan quiet": the lookup finds the label by its capital (L10n.Catalogue.recased)
    // 1.5.1 (panel polish round 2, A19 / B3): the debug gallery's state (nothing to keep, keepable, its own) with stand-in texts
    val nowSample = sample?.now
    val ownText = if (nowSample != null) (if (nowSample.state == NowSample.State.OWN) nowSample.own.orEmpty() else "")
        else listOfNotNull(own.perf?.takeIf { tuner == null }?.label, own.fan?.takeIf { !pulse }?.let { "fan ${it.label.lowercase()}" },
        own.hz?.takeIf { !pulse }?.let { "$it Hz" },
        "bottom off".takeIf { own.second == SecondScreenPolicy.BLANK }).joinToString(" · ")
    val effText = if (nowSample != null) (if (nowSample.state == NowSample.State.KEEP) nowSample.own.orEmpty() else "")
        else listOfNotNull(eff.perf?.takeIf { tuner == null }?.label, eff.fan?.takeIf { !pulse }?.let { "fan ${it.label.lowercase()}" },
        eff.hz?.takeIf { !pulse }?.let { "$it Hz" }).joinToString(" · ")
    var keptAt by remember { mutableStateOf(-1) }
    val kept = keptAt == PanelShortcuts.touchCount
    // build 18 (E3, pF07): "Keep for …" only for a change that differs from what the app had when the panel opened —
    // 60 → 120 → 60 Hz offered to keep 60 Hz. Root writes land a moment later: read again after each change
    var now by remember { mutableStateOf(Triple(QuickPanelWindow.startPerf, QuickPanelWindow.startFan, QuickPanelWindow.startPeak)) }
    LaunchedEffect(PanelShortcuts.touchCount) {
        if (PanelShortcuts.touched.isEmpty()) return@LaunchedEffect
        for (wait in listOf(450L, 700L, 1200L)) {
            delay(wait)
            now = withContext(Dispatchers.IO) {
                val cr = ctx.contentResolver
                Triple(runCatching { Settings.System.getInt(cr, "performance_mode") }.getOrDefault(QuickPanelWindow.startPerf),
                    runCatching { Settings.System.getInt(cr, "fan_mode") }.getOrDefault(QuickPanelWindow.startFan),
                    runCatching { Settings.System.getFloat(cr, "peak_refresh_rate") }.getOrDefault(QuickPanelWindow.startPeak))
            }
        }
    }
    val keep = if (nowSample != null) (if (nowSample.state == NowSample.State.KEEP) listOf("perf") else emptyList())
        else PanelRules.keepable(PanelShortcuts.touched.toList(), now.first, now.second, now.third,
        QuickPanelWindow.startPerf, QuickPanelWindow.startFan, QuickPanelWindow.startPeak)
    // 1.5-beta3 review fix (step P, plan phase 3): with no button of its own the card is still a stop for the controller (the
    // column scrolls only to what can take the focus: moved under the tiles it was out of reach). A = the Hub's Apps page
    val bare = !placeholder && !(keep.isNotEmpty() && !kept) && ownText.isEmpty()
    val openApps = { ForegroundAppService.open(OpenTargets.page(HubPage.APPS)); QuickPanelWindow.close() }
    val shell: @Composable (@Composable () -> Unit) -> Unit = { body ->
        if (bare) FocusableGlass(onClick = openApps, modifier = modifier, radius = Radii.Card, strong = false) { CellCentre { body() } }
        else GlassPanel(modifier, radius = Radii.Card) { CellCentre { body() } }
    }
    // 1.5.1 (phase B): in a cell, the panel's look: its padding, the name (Body) over its state (Caption), each one line then
    // "…", the buttons an inner chip's radius; the old panel as it was
    val inCell = LocalCellSize.current != null
    val name = title + if (game != null) " · $label" else ""
    val state = when {
        ownText.isNotEmpty() -> "Its own: $ownText"
        effText.isNotEmpty() -> "From $label: $effText"
        else -> "Your usual performance, fan and refresh rate"
    }
    // the two actions, the same in the cell and in the old panel (their logic unchanged)
    val keepIt: () -> Unit = {
        val cr = ctx.contentResolver
        val perf = runCatching { Settings.System.getInt(cr, "performance_mode") }.getOrDefault(0)
        val fan = runCatching { Settings.System.getInt(cr, "fan_mode") }.getOrDefault(4)
        val peak = runCatching { Settings.System.getFloat(cr, "peak_refresh_rate") }.getOrDefault(60f)
        val k = game?.let { GameProfiles.create(pkg, it.game, it.title) } ?: pkg
        PerfProfiles.setBaselineIfMissing(ctx, QuickPanelWindow.startPerf, QuickPanelWindow.startFan,
            QuickPanelWindow.startMin, QuickPanelWindow.startPeak)
        val t = keep
        val bottomOff = ForegroundAppService.screenMode() == 1
        Profiles.update(k) { c -> c.copy(
            perf = if ("perf" in t && Tuners.installed(ctx) == null) PerfMode.ofAyn(perf) else c.perf,
            fan = if ("fan" in t) FanMode.values().firstOrNull { it.value == fan } else c.fan,
            hz = if ("hz" in t) (if (peak > 90f) 120 else 60) else c.hz,
            // 1.3 (GitHub #25): the bottom screen turned off here → off whenever this game is on top
            second = if ("bottomoff" in t) (if (bottomOff) SecondScreenPolicy.BLANK else SecondScreenPolicy.DEFAULT) else c.second) }
        ForegroundAppService.reapplyPerf(); ForegroundAppService.reapplyPolicy()
        keptAt = PanelShortcuts.touchCount; PanelShortcuts.bottomKept()
    }
    val useUsual: () -> Unit = {
        Profiles.update(key) { it.copy(perf = null, fan = null, hz = null, second = SecondScreenPolicy.DEFAULT) }
        if (GameProfiles.isGame(key)) GameProfiles.removeIfPlain(key)
        ForegroundAppService.reapplyPerf(); ForegroundAppService.reapplyPolicy(); PanelShortcuts.touched.clear(); keptAt = -1
        PanelShortcuts.bottomKept()
    }
    val canKeep = keep.isNotEmpty() && !kept
    if (inCell) {
        // 1.5.1 (panel polish B2, This app's settings, decision c): "Settings for {1}" (a Value, one line) over where
        // its settings come from; a Full row adds the effective Mode, Fan and Refresh rate (own > the app's > the live ones)
        // as three slots; the action ("Keep for …" / "Use my usual") a compact inner control at the right. A bare card: one
        // stop, A opens the Hub's Apps page, as before.
        // 1.5.1 (panel polish round 2, B3): the heading gives way to the bare title ("Racing") before it shrinks; nothing to
        // keep: "Your usual settings" and a chevron at the right (the card opens something: it said nothing of it), TalkBack
        // says what A opens; a Full row's three slots (round 3: measured by what they hold, [NowFullRow]), split from the
        // heading and each other by dividers, their values one size (then "…"); the action or the chevron centred in the
        // 59 dp. The gallery's actions do nothing
        val full = (LocalCellSize.current?.w ?: 0) >= PanelGridRules.COLS
        val values = nowSample?.eff?.takeIf { it.size == 3 }?.let { e -> NowWords.values(e[0], e[1], e[2]) }
            ?: NowWords.values(if (tuner != null) tuner else (eff.perf ?: PerfMode.ofAyn(now.first))?.label,
            if (pulse) PerfWords.PULSE else (eff.fan ?: FanMode.values().firstOrNull { it.value == now.second })?.label,
            if (pulse) PerfWords.PULSE else eff.hz?.let { "$it Hz" } ?: PerfWords.hz(now.third > PerfWords.HZ_SPLIT))
        // 1.5.1 (panel polish round 3, item 5b): nothing of its own: the usual settings in effect after "Your usual".
        // Round-3 review (finding 5): not while a change waits to be kept (the live values are then NOT the usual ones)
        val usual = if (canKeep) "" else NowWords.usual(values[0].first.takeIf { tuner == null }, values[1].first, values[2].first, pulse)
        val source = NowWords.source(ownText, effText, label, usual)
        val heading = remember(title) { NowWords.headings(title) }
        val forms = NowWords.sourceForms(source, full, ownText, effText)
        val trailing: @Composable () -> Unit = {
            if (canKeep) NowAction(NowWords.keep(title, full), g.accent, full) { if (sample == null) keepIt() }
            else if (ownText.isNotEmpty()) NowAction(listOf(NowWords.USUAL), g.textPrimary, full) { if (sample == null) useUsual() }
            else Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.ChevronRight, null, tint = g.textSecondary, modifier = Modifier.size(NowWords.CHEVRON))
            }
        }
        val cellBody: @Composable () -> Unit = {
            // 1.5.1 (panel polish round 3, item 5a): a Full row is ONE measured layout ([NowFullRow]); a Half row as before
            if (full) NowFullRow(heading, forms, values, Modifier.fillMaxSize().panelPadding(), trailing)
            else Row(Modifier.fillMaxSize().panelPadding(), horizontalArrangement = Arrangement.spacedBy(PanelLook.COL_GAP)) {
                app.wayfinder.ui.PanelBlock(Modifier.weight(1f), lineB = {
                    PanelText(forms, TextRole.CAPTION, g.textTertiary)
                }) { PanelText(heading, TextRole.VALUE, g.textPrimary) }
                trailing()
            }
        }
        // what TalkBack reads for the bare card: its heading, where its settings come from, what A opens; joined by ", " (the
        // D#128 convention: trSpoken translates each piece; a ". " join went whole to one pattern, "Settings for {1}")
        val spoken = if (bare) listOf(heading.first(), source.first(), NowWords.opens(NavPages.title(HubPage.APPS))).joinToString(", ") else null
        if (bare) FocusableGlass(onClick = { if (sample == null) openApps() }, modifier = modifier.semantics { contentDescription = app.wayfinder.ui.trSpoken(spoken!!) },
            radius = Radii.Card, strong = false) { cellBody() }
        else GlassPanel(modifier, radius = Radii.Card) { cellBody() }
        return
    }
    shell {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                // build 18 (E10, V04 / FTU-10): the app's name alone — "Now playing: RetroArch" sat under the media card's
                // "Nothing playing" (the card is "This app's settings")
                Text(name, color = g.textPrimary,
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(state, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            if (canKeep) FocusableGlass(onClick = keepIt, radius = Radii.Control) {
                Text("Keep for $title", color = g.accent, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
            else if (ownText.isNotEmpty()) FocusableGlass(onClick = useUsual, radius = Radii.Control) {
                Text("Use my usual", color = g.textSecondary, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

/** 1.5.1 (panel polish B2): This app's settings' action in a cell: a compact inner control (fill only, the focus ring inset),
 *  its text by the fit ladder ([forms]: "Keep for Racing", then "Keep"). 1.5.1 (panel polish round 2, B1): centred in the
 *  content's height (59 dp; it sat on the 52 dp block). */
@Composable
private fun NowAction(forms: List<String>, colour: androidx.compose.ui.graphics.Color, full: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        FocusableGlass(onClick = onClick, modifier = Modifier.height(NowWords.BUTTON).widthIn(max = if (full) NowWords.BUTTON_MAX_FULL else NowWords.BUTTON_MAX),
            radius = Radii.KeyCap, inner = true, contentAlignment = Alignment.Center) {
            // round-2 review (finding 1, decision b): "Keep for …" in the accent is coloured text on the card: through the
            // grid's ink (4.5 : 1 on a dark side, as the STATE words), never the raw accent (2.37 : 1 on the light veil)
            val ink = app.wayfinder.ui.panelInk(LocalGlass.current, colour, app.wayfinder.ui.LocalPanelSurface.current != null)
            PanelText(forms, TextRole.BODY, ink, Modifier.padding(horizontal = WidgetDims.SLOT_PAD))
        }
    }
}

/**
 * 1.5.1 (panel polish round 2, B5): Media's line A in a Full row with its seek bar: the title (Value) then "· Artist" (Body,
 * textSecondary) on the title's baseline, the artist only when at least [MediaWords.ARTIST_MIN] is left after the WHOLE title
 * (else the title alone, its own "…"). ONE layout node over two texts, no subcomposition.
 */
@Composable
private fun MediaTitleLine(title: String, artist: String) {
    val g = LocalGlass.current
    androidx.compose.ui.layout.Layout(contents = listOf(
        { PanelText(title, TextRole.VALUE, g.textPrimary) },
        { PanelText("· $artist", TextRole.BODY, g.textSecondary, floor = 1f) },
    )) { (t, a), c ->
        val room = if (c.hasBoundedWidth) c.maxWidth else androidx.compose.ui.unit.Constraints.Infinity
        val pt = t.first().measure(androidx.compose.ui.unit.Constraints(maxWidth = room, maxHeight = c.maxHeight))
        val gap = MediaWords.ARTIST_GAP.roundToPx()
        val left = room - pt.width - gap
        val pa = if (left >= MediaWords.ARTIST_MIN.roundToPx()) a.first().measure(androidx.compose.ui.unit.Constraints(maxWidth = left, maxHeight = c.maxHeight)) else null
        val base = pt[androidx.compose.ui.layout.FirstBaseline]
        val h = maxOf(pt.height, pa?.height ?: 0).coerceIn(c.minHeight, c.maxHeight)
        val w = (pt.width + if (pa != null) gap + pa.width else 0).coerceIn(c.minWidth, room)
        layout(w, h, mapOf(androidx.compose.ui.layout.FirstBaseline to base)) {
            pt.place(0, 0)
            if (pa != null) {
                val ab = pa[androidx.compose.ui.layout.FirstBaseline]
                pa.place(pt.width + gap, if (ab == androidx.compose.ui.layout.AlignmentLine.Unspecified || base == androidx.compose.ui.layout.AlignmentLine.Unspecified) 0 else base - ab)
            }
        }
    }
}

/** 1.5.1 (panel polish B2, Media): its words and measures in a cell (40 dp keys 4 dp apart; the
 *  app's icon 32 dp a Half row, 32 dp inside the 40 dp Open control a Full row; the seek bar 16 dp, line B). */
internal object MediaWords {
    val NONE = listOf("No music or video")
    val GAP = 8.dp
    val KEY = 40.dp
    val KEY_GAP = 4.dp
    val KEY_ICON = 24.dp
    val ICON = 32.dp
    val ICON_SMALL = 32.dp
    val SEEK = 16.dp
    /** 1.5.1 (panel polish round 2, B5): the artist beside the title only with this much room after the whole title; the
     *  gap before its "·". */
    val ARTIST_MIN = 48.dp
    val ARTIST_GAP = 6.dp
    /** 1.5.1 (album art, awaiting a decision): the app's icon on a cover's corner: its plate (Full, Half) and the icon's inset in
     *  it (a 12 dp icon on a 16 dp plate). The cover takes the app icon's place and size ([ICON], [ICON_SMALL]): inside the
     *  40 dp Open control the focus ring is drawn behind the content, 2 dp in, so a cover filling the key would hide it. */
    val PLATE = 16.dp
    val PLATE_SMALL = 16.dp
    val PLATE_INSET = 2.dp
}

/** 1.5.1 (album art): the Media card's picture, [size] square: the track's [cover] when there is one (MediaArt), with the
 *  app's icon on a frost plate in its bottom-right corner ([plate]; no icon: the cover alone); else the app's icon, else
 *  the music note (TileIcon, as before). The app's icon is loaded once for both looks (review, finding 6). Drawn in ONE
 *  node (drawWithCache: the cover's outline and the plate's, both [app.wayfinder.ui.AppIconShape]'s (review, finding 7),
 *  built once per size, cover and icon); decorative (the Open control says what it does). */
@Composable
internal fun MediaCover(cover: androidx.compose.ui.graphics.ImageBitmap?, pkg: String, size: androidx.compose.ui.unit.Dp,
                        plate: androidx.compose.ui.unit.Dp) {
    val g = LocalGlass.current
    val icon = rememberAppIcon(pkg)
    if (cover == null) { TileIcon(Icons.Rounded.MusicNote, icon, g.textSecondary, size); return }
    val frost = g.frost
    val draw = remember(cover, icon, frost, size, plate) {
        Modifier.size(size).drawWithCache {
            val w = this.size.width; val h = this.size.height
            val shape = app.wayfinder.ui.AppIconShape
            val clip = androidx.compose.ui.graphics.Path().apply { addOutline(shape.createOutline(this@drawWithCache.size, layoutDirection, this@drawWithCache)) }
            val dst = androidx.compose.ui.unit.IntSize(w.roundToInt(), h.roundToInt())
            val p = plate.toPx().coerceAtMost(minOf(w, h))
            val plateOutline = shape.createOutline(androidx.compose.ui.geometry.Size(p, p), layoutDirection, this)
            val inset = MediaWords.PLATE_INSET.toPx()
            val iconAt = androidx.compose.ui.unit.IntOffset((w - p + inset).roundToInt(), (h - p + inset).roundToInt())
            val iconSize = androidx.compose.ui.unit.IntSize((p - 2 * inset).roundToInt().coerceAtLeast(1), (p - 2 * inset).roundToInt().coerceAtLeast(1))
            onDrawBehind {
                // the plate inside the cover's rounded outline: nothing drawn past the app icon's shape
                clipPath(clip) {
                    drawImage(cover, dstSize = dst, filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
                    if (icon != null) {
                        translate(w - p, h - p) { drawOutline(plateOutline, frost) }
                        drawImage(icon, dstOffset = iconAt, dstSize = iconSize, filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
                    }
                }
            }
        }
    }
    Box(draw)
}

/** 1.5.1 (panel polish round 2, B3): a Full row slot's divider: 1 dp of the track, inset 8 dp top and bottom (as
 *  [app.wayfinder.ui.PanelSlots]'). Drawn outside the slot, no width of its own. 1.5.1 (panel polish round 3, item 5a): in
 *  the middle of the [NowWords.SLOT_GAP] before it (7.5 dp clear on each side; it was the 8 dp gap, "ClusterTune" touched it). */
private fun Modifier.nowDivider(g: app.wayfinder.ui.GlassColors): Modifier = drawBehind {
    val w = PanelLook.DIVIDER.toPx()
    val inset = PanelLook.DIVIDER_INSET.toPx()
    if (size.height > 2 * inset) drawRect(g.track, androidx.compose.ui.geometry.Offset(-(NowWords.SLOT_GAP.toPx() + w) / 2f, inset),
        androidx.compose.ui.geometry.Size(w, size.height - 2 * inset))
}

/** [NowFullRow]'s last measure of its texts (plain fields, the layout phase only). */
private class NowRowWidths {
    var fontScale = Float.NaN
    var density = Float.NaN
    var gen = -1
    var headFull = 0f
    var headShort = 0f
    var values = FloatArray(0)
    var needs = FloatArray(0)
}

/**
 * 1.5.1 (panel polish round 3, item 5a): This app's settings a Full row, ONE layout node: the heading block, the three value
 * blocks, then [trailing] (the action or the chevron, measured first at its own width). The widths come from
 * [NowWords.split] on the texts' real widths (measured here with the panel's measurer, cached by font scale, density and
 * language): "Settings for X" whenever it fits beside the values, a long value ("ClusterTune") gets its room. The three
 * values keep ONE size: a [app.wayfinder.ui.HeroShare] set here to the smallest fit of each value in its own slot (a group
 * measured against one slot's width would shrink a short value in a narrow slot).
 */
@Composable
private fun NowFullRow(heading: List<String>, forms: List<String>, values: List<Pair<String, String>>, modifier: Modifier,
                       trailing: @Composable () -> Unit) {
    val g = LocalGlass.current
    val measurer = app.wayfinder.ui.LocalPanelMeasurer.current ?: rememberTextMeasurer(cacheSize = 8)
    val sense = app.wayfinder.ui.LocalWordSense.current
    val share = remember { app.wayfinder.ui.HeroShare() }
    val kept = remember(heading, values, measurer, sense) { NowRowWidths() }
    androidx.compose.ui.layout.Layout(contents = listOf(
        { app.wayfinder.ui.PanelBlock(lineB = { PanelText(forms, TextRole.CAPTION, g.textTertiary) }) {
            PanelText(heading, TextRole.VALUE, g.textPrimary) } },
        { androidx.compose.runtime.CompositionLocalProvider(app.wayfinder.ui.LocalHeroShare provides share) {
            for ((value, kind) in values) app.wayfinder.ui.PanelBlock(Modifier.nowDivider(g), lineB = {
                PanelText(kind, TextRole.CAPTION, g.textTertiary)
            }) { PanelText(value, TextRole.VALUE, g.textPrimary, widest = value) }
        } },
        trailing,
    ), modifier) { (h, vs, t), c ->
        val row = if (c.hasBoundedWidth) c.maxWidth else 0
        val tall = if (c.hasBoundedHeight) c.maxHeight else androidx.compose.ui.unit.Constraints.Infinity
        val pt = t.map { it.measure(androidx.compose.ui.unit.Constraints(maxWidth = row, maxHeight = tall)) }
        val tw = pt.sumOf { it.width }
        val gen = app.wayfinder.ui.LangState.gen.intValue
        if (kept.fontScale != fontScale || kept.density != density || kept.gen != gen) {
            val st = app.wayfinder.ui.PanelType.styles(fontScale)
            fun w(s: String, role: TextRole) = measurer.measure(app.wayfinder.ui.tr(s, sense), st[role.ordinal], maxLines = 1,
                softWrap = false, density = this).size.width.toFloat()
            kept.headFull = w(heading.first(), TextRole.VALUE); kept.headShort = w(heading.last(), TextRole.VALUE)
            kept.values = FloatArray(values.size) { i -> w(values[i].first, TextRole.VALUE) }
            kept.needs = FloatArray(values.size) { i -> maxOf(kept.values[i], w(values[i].second, TextRole.CAPTION)) }
            kept.fontScale = fontScale; kept.density = density; kept.gen = gen
        }
        val parts = NowWords.split(row / density, tw / density, kept.headFull / density, kept.headShort / density,
            kept.needs.map { it / density })
        fun px(dp: Float) = kotlin.math.ceil(dp * density - 0.01f).toInt().coerceAtLeast(0)
        val hp = px(parts[0])
        val widths = IntArray(vs.size) { i -> px(parts.getOrElse(i + 1) { 0f }) }
        // the values' ONE size: the smallest fit of each value in its own slot
        var s = 1f
        for (i in vs.indices) if (i < kept.values.size)
            s = minOf(s, app.wayfinder.ui.TextFit.fit(listOf(kept.values[i]), widths[i].toFloat(), TextRole.VALUE, fontScale, 1, number = true).scale)
        if (share.scale.floatValue != s) share.scale.floatValue = s
        val ph = h.map { it.measure(androidx.compose.ui.unit.Constraints(minWidth = hp, maxWidth = hp, maxHeight = tall)) }
        val pv = vs.mapIndexed { i, m -> m.measure(androidx.compose.ui.unit.Constraints(minWidth = widths[i], maxWidth = widths[i], maxHeight = tall)) }
        val height = if (c.hasBoundedHeight) c.maxHeight else (ph + pv + pt).maxOfOrNull { it.height } ?: 0
        val gap = NowWords.SLOT_GAP.roundToPx()
        layout(row, height) {
            ph.forEach { it.place(0, 0) }
            var x = hp
            pv.forEach { p -> x += gap; p.place(x, 0); x += p.width }
            pt.forEach { it.place(row - tw, 0) }
        }
    }
}

/** 1.5.1 (panel polish B2, This app's settings): its words and measures in a cell. Pure (PanelNowTest). */
internal object NowWords {
    /** Nothing in front (no final period), then its short form. */
    val EMPTY = listOf("Open a game to save its settings", "Open a game")
    const val USUAL = "Use my usual"
    /** The card's heading: "Settings for Racing" (the game's title, else the app's label). */
    fun heading(title: String): String = "Settings for $title"
    /** 1.5.1 (panel polish round 2, B3): the heading's forms, longest first: "Settings for Racing", then "Racing" (a name,
     *  not a catalogue entry: it gives way before the text shrinks). */
    fun headings(title: String): List<String> = listOf(heading(title), title)
    /** What A opens on a card with nothing to keep, for TalkBack: "Opens Games" (the Hub's page of every app). */
    fun opens(page: String): String = "Opens $page"
    /** The action that keeps the changes: "Keep for Racing", then "Keep". Review fix (phase B2): a Full row says "Keep" only
     *  (its heading already names the game; "Keep for Racing" took the heading's room: "Settings f…"). */
    fun keep(title: String, full: Boolean = false): List<String> = if (full) listOf(KEEP) else listOf("Keep for $title", KEEP)
    const val KEEP = "Keep"
    /** Where its settings come from, longest first: "Its own · High · fan quiet", "Its own"; "From RetroArch · …",
     *  "From RetroArch"; "Your usual settings", "Your usual". The last form is the short one a Full row shows.
     *  1.5.1 (panel polish round 3, item 5b): with nothing of its own, [usual] (the settings in effect, [usual]) goes first:
     *  "Your usual · High · fan quiet · 60 Hz" (a Half row had 75 dp empty); empty (Pulse, or nothing known) = no such form.
     *  Revert: drop that first form. */
    fun source(own: String, eff: String, app: String, usual: String = ""): List<String> = when {
        own.isNotEmpty() -> listOf("Its own · $own", "Its own")
        eff.isNotEmpty() -> listOf("From $app · $eff", "From $app")
        usual.isNotEmpty() -> listOf("Your usual · $usual", USUAL_SETTINGS, USUAL_SHORT)
        else -> listOf(USUAL_SETTINGS, USUAL_SHORT)
    }
    const val USUAL_SETTINGS = "Your usual settings"
    const val USUAL_SHORT = "Your usual"
    /** 1.5.1 (panel polish round 3, item 5b): the usual settings in effect as one piece of [source], the format of the card's
     *  own ("High · fan quiet · 60 Hz"): the mode only without a tuner (null [mode]), unknown pieces ("…") left out; Pulse
     *  (it sets the fan and the refresh rate) = "" (no values form). Pure (PanelPolishRound3Test). */
    fun usual(mode: String?, fan: String?, hz: String?, pulse: Boolean): String =
        if (pulse) "" else listOfNotNull(mode?.takeIf { it != "…" }, fan?.takeIf { it != "…" }?.let { "fan ${it.lowercase()}" },
            hz?.takeIf { it != "…" }).joinToString(" · ")
    /** The forms line B shows: a Full row with settings of its own (or the app's) only the short one, its slots carry the
     *  values; with none, "Your usual settings", "Your usual" (the slots carry the values: round 3 drops the values form
     *  there). Round-2 review (finding 7). */
    fun sourceForms(source: List<String>, full: Boolean, own: String, eff: String): List<String> = when {
        full && (own.isNotEmpty() || eff.isNotEmpty()) -> source.takeLast(1)
        full -> source.takeLast(2)
        else -> source
    }
    /** A Full row's three slots: (value, its name); an unknown value = "…". */
    fun values(mode: String?, fan: String?, hz: String?): List<Pair<String, String>> =
        listOf((mode ?: "…") to "Performance", (fan ?: "…") to "Fan", (hz ?: "…") to "Refresh rate")
    /** The action's height and widest (a Half row, a Full row); the chevron of a card with nothing to keep. */
    val BUTTON = 40.dp
    val BUTTON_MAX = 96.dp
    val BUTTON_MAX_FULL = 96.dp
    val CHEVRON = 20.dp
    /** 1.5.1 (panel polish round 3, item 5a): a Full row's measured slots (the fixed 88 dp slots are gone: "ClusterTune" at
     *  1.1 touched its divider and "Settings for" was dropped with room to spare). The gap between the heading and each value
     *  (its divider in the middle: 7.5 dp clear on each side), a value's least width, the heading's least width. */
    val SLOT_GAP = 16.dp
    val VALUE_MIN = 64.dp
    val HEAD_MIN = 100.dp
    /**
     * 1.5.1 (panel polish round 3, item 5a): a Full row's widths in dp, [head, v1, v2, v3]. [row] = the content's width,
     * [trailing] = the action's or the chevron's width (measured first), [headFull] / [headShort] = "Settings for X" / "X"
     * in Value, [values] = each value's need (the wider of its value in Value and its name in Caption). Each need is at least
     * [VALUE_MIN]; the heading takes its full form when it fits beside the needs, else its short one, else what is left
     * (at least [HEAD_MIN]); the values get their needs and share what is left equally, or shrink in proportion when short
     * (their one size and "…" handle it). Gaps: [SLOT_GAP] between the parts, [PanelLook.COL_GAP] before the trailing part.
     * Pure (PanelPolishRound3Test).
     */
    fun split(row: Float, trailing: Float, headFull: Float, headShort: Float, values: List<Float>): List<Float> {
        val avail = row - trailing - values.size * SLOT_GAP.value - PanelLook.COL_GAP.value
        val needs = values.map { maxOf(it, VALUE_MIN.value) }
        val sum = needs.sum()
        val head = when {
            headFull + sum <= avail -> headFull
            headShort + sum <= avail -> headShort
            else -> maxOf(HEAD_MIN.value, avail - sum)
        }
        val rest = avail - head
        val vs = if (rest >= sum) { val extra = (rest - sum) / needs.size.coerceAtLeast(1); needs.map { it + extra } }
            else { val k = if (sum > 0f) (rest / sum).coerceAtLeast(0f) else 0f; needs.map { it * k } }
        return listOf(head) + vs
    }
}

/** Round 8 — edit mode: which cards show and in which order (words, not arrows). 1.5-beta3 (M6): the Hub's Quick panel page
 *  draws it too ([title] null: the page's own header says it) — one editor, two places, like the shortcut grid. */
@Composable
internal fun CardsEditor(title: String? = "Cards: what the panel shows, top to bottom") {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    GlassPanel(Modifier.fillMaxWidth(), radius = Radii.Card) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (title != null) Text(title, color = g.textPrimary, style = MaterialTheme.typography.titleSmall)
            val cards = PanelCards.cards.toList()
            for ((i, card) in cards.withIndex()) androidx.compose.runtime.key(card.first) {
                val (id, shown) = card
                CardRow(id, shown, first = i == 0, last = i == cards.lastIndex)
            }
            // build 18 (E2, pF10): two presses, and after the list — it was the first focus after Done, one press from a reset
            app.wayfinder.ui.ConfirmButton("Back to the default", "Press again to reset the cards", { PanelCards.reset(ctx) },
                size = ButtonSize.COMPACT)
        }
    }
}

/**
 * Build 18 (E10, V15): one card of the Cards editor — its switch (a "Shown / Hidden" button read as a state word), then Up and
 * Down. At an end the one that can't move it is dimmed and the D-pad skips it (it did nothing); a move onto an end first puts
 * the controller on the other button (the pressed one turns unfocusable under the press: the focus was lost).
 */
@Composable
private fun CardRow(id: String, shown: Boolean, first: Boolean, last: Boolean) {
    val ctx = LocalContext.current
    val upFocus = remember { FocusRequester() }
    val downFocus = remember { FocusRequester() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassSwitchRow(PanelCards.NAMES[id] ?: id, shown, { PanelCards.toggle(ctx, id) }, Modifier.weight(1f), compact = true)
        // dev build 17 (WP8): the shared compact buttons (was SmallButton)
        GlassButton("Up", {
            if (PanelCards.cards.indexOfFirst { it.first == id } == 1) runCatching { downFocus.requestFocus() }
            PanelCards.move(ctx, id, -1)
        }, Modifier.focusProperties { canFocus = !first }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT,
            focusRequester = upFocus, enabled = !first)
        GlassButton("Down", {
            if (PanelCards.cards.indexOfFirst { it.first == id } == PanelCards.cards.lastIndex - 1) runCatching { upFocus.requestFocus() }
            PanelCards.move(ctx, id, +1)
        }, Modifier.focusProperties { canFocus = !last }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT,
            focusRequester = downFocus, enabled = !last)
    }
}

/** Round 8 widget — what's playing, with previous / play-pause / next (media keys: no permission). 1.5-beta3 (step P): Small =
 *  one line and Play / pause only; [live] false = read once (Arrange's still copy), not every 2 s. */
@Composable
internal fun MediaCard(live: Boolean = true, modifier: Modifier = Modifier.fillMaxWidth()) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    // the debug gallery's fixed track (no root read at all); null = live (always, in the panel)
    val sample = LocalWidgetSample.current
    var now by remember { mutableStateOf<MediaNow.Now?>(sample?.media?.now) }
    // review fix (phase B2): read once yet? Not yet = placeholders in a cell, never "No music or video" (it flashed on
    // every opening over music playing, until the first root read)
    // 1.5.1 (panel polish round 2, A17): the gallery's loading state is not read yet either (its placeholders, not "No music")
    var readOnce by remember { mutableStateOf(sample != null && !sample.loading) }
    var tick by remember { mutableStateOf(0) }
    // 1.5-beta3 final review: in a cell its own size says (the Add list's preview of a Media not on the panel yet)
    val small = LocalCellSize.current?.let { it == CellSize.S2x1 } ?: (PanelCards.sizeOf("media") == CardSize.SMALL)
    // 1.5.1 (panel): GitHub #153 ask, the seek bar: the read's timing (one root read, as before: MediaNow.readLive)
    var timing by remember { mutableStateOf<MediaNow.Live?>(sample?.media) }
    // 1.5.1 (page fade-through): a page only passing by (L1 / R1 twice, quick) never starts the root read: on a page coming
    // in, the first read waits the old page's fade out, and no read runs while the page is going (back to it: it reads)
    val motion = LocalPageMotion.current
    LaunchedEffect(tick) {
        if (sample != null) return@LaunchedEffect
        if (motion != null && motion.entering()) delay(PanelDims.PAGE_OUT_MS.toLong())
        while (true) {
            if (motion != null) androidx.compose.runtime.snapshotFlow { motion.leaving() }.first { !it }
            val r = withContext(Dispatchers.IO) { MediaNow.readLive() }; now = r?.now; timing = r; readOnce = true
            // 1.5.1 (album art): the shown track's cover asked for (MediaArt: when due, the helper connected); nothing plays: none
            if (sample == null && MediaArt.ON) r?.now?.let { MediaArt.want(it.app, it.title) } ?: MediaArt.clear()
            if (!live) break; delay(2000)
        }
    }
    val n = now
    val appLabel = remember(n?.app) {
        n?.app?.let { p -> runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) }
    }
    // 1.5.1 (final review): a seek still waiting (COMMIT_MS) is dropped by Previous / Next and by a new track, else the old
    // spot landed on the next track
    var commit by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun press(code: Int) {
        if (code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { commit?.cancel(); commit = null }
        MediaNow.key(ctx, code); tick++
    }
    // 1.5-beta4 (GitHub #153): a player at work with no title ([MediaNow.parse]): its app's name in the title's place
    val title = n?.let { it.title.ifEmpty { appLabel ?: it.app } }
    // 1.5.1 (panel): GitHub #153 ask, the track's length and whether its player can jump (MediaTool, root, once a track;
    // Full size and the live card only), the value picked until the player reports it, and the clock the bar moves on
    var info by remember { mutableStateOf<MediaSeek.Info?>(null) }
    var refused by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Long?>(null) }
    var pendingAt by remember { mutableStateOf(0L) }
    var clockNow by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    val track = n?.let { it.app + "\u0000" + it.title }
    val trackNow by androidx.compose.runtime.rememberUpdatedState(track)
    // 1.5.1 (album art): the track's cover (the gallery's own picture; never a live read there), null = the app's icon
    val cover = if (sample != null) sample.mediaCover else MediaArt.cover(track)
    LaunchedEffect(track, live, small) {
        commit?.cancel(); commit = null   // 1.5.1 (final review): the track changed, its waiting seek goes
        info = null; pending = null
        if (sample != null) { info = sample.mediaInfo; return@LaunchedEffect }
        val app = n?.app
        if (app != null && live && !small) {
            val shownAt = android.os.SystemClock.elapsedRealtime()
            info = withContext(Dispatchers.IO) { MediaNow.info(ctx, app) }
            // 1.5.1 (review): no length yet (the player sets it a second after the title while buffering): read again at
            // MediaSeek.LENGTH_RETRY_AT, 3 tries at most, until one is known. Only info changes (a picked seek stays); a new
            // track cancels this effect, and its tries with it
            var retries = 0
            while (true) {
                val wait = MediaSeek.lengthRetryWait(retries, android.os.SystemClock.elapsedRealtime() - shownAt, info) ?: break
                delay(wait); retries++
                // 1.5.1 (review): no root read while the page is going (as readLive); back to it, the try goes on
                if (motion != null) androidx.compose.runtime.snapshotFlow { motion.leaving() }.first { !it }
                withContext(Dispatchers.IO) { MediaNow.info(ctx, app) }?.let { info = it }
            }
        }
    }
    val dur = info?.duration ?: 0L
    val bar = n != null && MediaSeek.showBar(dur, small, live) && refused != track
    LaunchedEffect(bar) { while (bar) { clockNow = android.os.SystemClock.elapsedRealtime(); delay(1000) } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val read = timing?.let { MediaSeek.positionAt(it.position, it.updated, it.speed, it.now.playing, clockNow, dur) } ?: 0L
    val position = MediaSeek.shown(pending, pendingAt, read, clockNow)
    // a seek sent COMMIT_MS after the last change (a drag or a held key sends one); refused: a pill, no bar for that track.
    // 1.5.1 (final review): only "ERR cannot seek" means the player can't jump (pill, no bar for that track); any other
    // failure (the bridge, no answer) says so and keeps the bar. A track changed meanwhile: nothing is sent
    fun pick(f: Float) {
        val app = n?.app ?: return
        val ms = MediaSeek.toMs(f, dur)
        val key = track
        pending = ms; pendingAt = android.os.SystemClock.elapsedRealtime(); clockNow = pendingAt
        commit?.cancel()
        commit = scope.launch {
            delay(MediaSeek.COMMIT_MS)
            if (trackNow != key) { pending = null; return@launch }
            when (withContext(Dispatchers.IO) { MediaNow.seek(ctx, app, ms) }) {
                MediaSeek.SeekResult.DONE -> { pendingAt = android.os.SystemClock.elapsedRealtime(); tick++ }
                MediaSeek.SeekResult.CANNOT_SEEK -> { refused = key; pending = null; panelPill("This player can't jump to a spot") }
                MediaSeek.SeekResult.FAILED -> { pending = null; panelPill("Couldn't jump to that spot") }
            }
        }
    }
    // a one-row cell: the bar takes the artist / app line's place (MediaSeek.barReplacesSecondLine)
    val inCell = LocalCellSize.current != null
    val density = LocalDensity.current
    var cellDp by remember { mutableStateOf<Float?>(null) }
    val barOnly = bar && MediaSeek.barReplacesSecondLine(cellDp.takeIf { inCell })
    // 1.5.1 (panel polish B2, Media): in a cell, anchored at the top. Half row: the playing app's icon, the track over
    // the artist (else the app), Play / pause. Full row: the app's icon is the Open control (no "Open" pill), the track over
    // the artist or the seek bar, Previous / Play / Next. Nothing known: the empty state alone (no Play: it resumed a player
    // nobody could see). Every control an inner one (fill only), the icons in the text colour (no accent)
    if (inCell) {
        GlassPanel(modifier, radius = Radii.Card) {
            // 1.5.1 (panel polish round 2, B1): the row the content's full height (59 dp): the keys and the Open control centred
            // in it, the text block still anchored at the top (its baselines line up with the row's other cards)
            Row(Modifier.panelPadding().fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MediaWords.GAP)) {
                if (n == null && !readOnce) app.wayfinder.ui.PanelBlock(Modifier.weight(1f).fillMaxHeight(), lineB = {
                    app.wayfinder.ui.PanelLoading(TextRole.CAPTION, app.wayfinder.ui.PanelLook.PH_CAPTION_W)
                }) { app.wayfinder.ui.PanelLoading(TextRole.VALUE, app.wayfinder.ui.PanelLook.PH_VALUE_W) }
                else if (n == null) Box(Modifier.weight(1f)) { EmptyBlock(Icons.Rounded.MusicNote, MediaWords.NONE) }
                else {
                    val second = n.artist ?: appLabel ?: n.app
                    val open = { ForegroundAppService.open(OpenTargets.app(n.app)); QuickPanelWindow.close() }
                    if (small) Box(contentAlignment = Alignment.Center) {
                        MediaCover(cover, n.app, MediaWords.ICON_SMALL, MediaWords.PLATE_SMALL)
                    }
                    else FocusableGlass(onClick = open, modifier = Modifier.size(MediaWords.KEY).semantics {
                        contentDescription = app.wayfinder.ui.tr("Open ${appLabel ?: n.app}") },
                        radius = Radii.KeyCap, inner = true, contentAlignment = Alignment.Center) {
                        MediaCover(cover, n.app, MediaWords.ICON, MediaWords.PLATE)
                    }
                    // 1.5.1 (panel polish round 2, B5): a Full row with its seek bar on line B keeps the artist beside the
                    // title ("Title · Artist", when 48 dp are left after the whole title); without the bar, line B says it
                    val besideTitle = !small && bar
                    app.wayfinder.ui.PanelBlock(Modifier.weight(1f).fillMaxHeight(), lineB = {
                        if (!small && bar) MediaSeekBar(position, dur, MediaSeek.canSeek(info?.actions), ::pick)
                        else PanelText(second, TextRole.CAPTION, g.textTertiary)
                    }) {
                        if (besideTitle && n.artist != null) MediaTitleLine(title ?: n.app, n.artist)
                        else PanelText(title ?: n.app, TextRole.VALUE, g.textPrimary)
                    }
                    val keys = if (small) listOf(Triple(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, if (n.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause"))
                    else listOf(
                        Triple(KeyEvent.KEYCODE_MEDIA_PREVIOUS, Icons.Rounded.SkipPrevious, "Previous"),
                        Triple(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, if (n.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause"),
                        Triple(KeyEvent.KEYCODE_MEDIA_NEXT, Icons.Rounded.SkipNext, "Next"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(MediaWords.KEY_GAP)) {
                        for ((code, icon, what) in keys) FocusableGlass(onClick = { press(code) }, modifier = Modifier.size(MediaWords.KEY),
                            radius = Radii.KeyCap, inner = true, contentAlignment = Alignment.Center) {
                            Icon(icon, what, tint = g.textPrimary, modifier = Modifier.size(MediaWords.KEY_ICON))
                        }
                    }
                }
            }
        }
        return
    }
    GlassPanel(modifier.then(if (inCell) Modifier.onSizeChanged { cellDp = with(density) { it.height.toDp().value } } else Modifier),
        radius = Radii.Card) { CellCentre {
        // 1.5.1 (phase B): in a cell the one padding (12 / 8) and the panel's text roles (the track in Body, the second line in
        // Caption: fixed line heights, so the two lines and the seek bar keep inside 59 dp at font scale 1.1); no title row (the
        // keys are 40 dp: 16 + 6 + 40 > 59). The old panel keeps its look
        Row(if (inCell) Modifier.panelPadding() else Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text((title ?: "No music or video") + if (small && n?.artist != null) " · ${n.artist}" else "",
                    color = if (n == null) g.textTertiary else g.textPrimary,   // build 18 (E10, V04)
                    style = if (inCell) app.wayfinder.ui.PanelType.style(app.wayfinder.ui.TextRole.BODY) else MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!barOnly && n != null && !small && (n.title.isNotEmpty() || n.artist != null))   // 1.5.1 (panel): barOnly
                    Text(listOfNotNull(n.artist, appLabel.takeIf { n.title.isNotEmpty() }).joinToString(" · "), color = g.textSecondary,
                    style = if (inCell) app.wayfinder.ui.PanelType.style(app.wayfinder.ui.TextRole.CAPTION) else MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                // 1.5.1 (panel): GitHub #153 ask, the seek bar (a player that can't jump: a thin line that only shows)
                if (bar) MediaSeekBar(position, dur, MediaSeek.canSeek(info?.actions), ::pick)
            }
            // its own controls always work (media keys don't reach playback on another device)
            if (n != null && !small) FocusableGlass(onClick = {
                ForegroundAppService.open(OpenTargets.app(n.app)); QuickPanelWindow.close()
            }, radius = Radii.Control) {
                Text("Open", color = g.accent, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            // build 18 (E10, V17): nothing playing — only Play (it resumes the last player); Previous / Next did nothing and sat in
            // the D-pad's path
            val keys = if (n == null) listOf(Triple(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Icons.Rounded.PlayArrow, "Resume the last player"))
            else if (small) listOf(Triple(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, if (n.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause"))
            else listOf(
                Triple(KeyEvent.KEYCODE_MEDIA_PREVIOUS, Icons.Rounded.SkipPrevious, "Previous"),
                Triple(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, if (n.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause"),
                Triple(KeyEvent.KEYCODE_MEDIA_NEXT, Icons.Rounded.SkipNext, "Next"),
            )
            for ((code, icon, what) in keys) FocusableGlass(onClick = { press(code) }, radius = Radii.Control) {
                Icon(icon, what, tint = g.textPrimary, modifier = Modifier.padding(8.dp).size(24.dp))
            }
        }
    } }
}

/** 1.5.1 (panel): GitHub #153 ask, the Media card's seek bar: a slim slider at [position] of [dur] ms, with "1:23 / 3:45"
 *  beside it. Touch: tap or drag; the controller: the panel's slider keys (A, then Left / Right by 10 s, held repeats, A or
 *  B ends). [seekable] false (the player has no seek): a thin line that only shows, not focusable. */
@Composable
private fun MediaSeekBar(position: Long, dur: Long, seekable: Boolean, onPick: (Float) -> Unit) {
    val g = LocalGlass.current
    // 1.5.1 (panel polish B2): in a cell it is the one-row block's line B (16 dp): no gap above, the clock in the Caption role
    val inCell = LocalCellSize.current != null
    Row(Modifier.fillMaxWidth().padding(top = if (inCell) 0.dp else 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val f = MediaSeek.toFraction(position, dur)
        // 1.5.1 (final review): TalkBack says "1:23 of 3:45" (it said "out of")
        if (seekable) GlassSlider(f, Modifier.weight(1f).semantics { contentDescription = app.wayfinder.ui.tr("Playback position"); stateDescription = app.wayfinder.ui.tr("${MediaSeek.clock(position)} of ${MediaSeek.clock(dur)}") },
            step = MediaSeek.stepFraction(dur), height = if (inCell) MediaWords.SEEK else 18.dp, onChange = onPick)
        else Box(Modifier.weight(1f).height(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(g.track)
            .clearAndSetSemantics { contentDescription = app.wayfinder.ui.tr("Playback position"); stateDescription = app.wayfinder.ui.tr("${MediaSeek.clock(position)} of ${MediaSeek.clock(dur)}") }) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(g.accent))
        }
        Text("${MediaSeek.clock(position)} / ${MediaSeek.clock(dur)}", color = g.textTertiary,
            style = if (inCell) app.wayfinder.ui.PanelType.style(TextRole.CAPTION) else MaterialTheme.typography.labelSmall, maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { })
    }
}

/** 1.5-beta3: in a grid cell the content is centred vertically in the cell; elsewhere (the old panel) as it was. */
@Composable
internal fun CellCentre(content: @Composable () -> Unit) {
    if (LocalCellSize.current == null) content()
    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { content() }
}

@Composable
private fun PanelHeader(close: () -> Unit, editing: Boolean, arrangeFocus: FocusRequester, toggleEdit: () -> Unit) {
    // One row: the time, the live readouts, edit shortcuts, Wayfinder, close.
    val g = LocalGlass.current
    val ctx = LocalContext.current
    // 1.5-beta3 (step P, phase 0): the panel's one sampler (it was a second HwStats of its own, every second)
    val stats = LocalPanelStats.current ?: rememberPanelStats()
    UseHardware(stats)
    val time = stats.time
    val s = stats.snap
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(time, color = g.textPrimary, style = MaterialTheme.typography.titleLarge)
        GlassPanel(Modifier.weight(1f), radius = Radii.Control) {
            // With the default text size (or bigger) and a 12-hour clock the four readouts overflowed —
            // "Battery" wrapped letter by letter or was cut off (1.1). Their real text is measured and
            // shrunk just enough to fit; only below a readable minimum does the last one (RAM) step aside.
            // 1.4 (GitHub #55): RAM showed for a second then left — the CPU's load only comes with the 2nd sample and
            // pushed it out. Widths are now measured on each readout's widest text from the first frame, and the
            // values get shorter (RAM used only, no battery watts) before RAM steps aside.
            fun readouts(short: Boolean) = listOf(
                "CPU" to listOfNotNull(s?.cpuLoad?.let { "$it %" }, s?.cpuTemp?.let { "%.0f°".format(it) }).joinToString(" · "),
                "GPU" to listOfNotNull(s?.gpuLoad?.let { "$it %" }, s?.gpuTemp?.let { "%.0f°".format(it) }).joinToString(" · "),
                "RAM" to (s?.ramUsedGb?.let { u -> if (short) "%.1f GB".format(u) else "%.1f/%.0f GB".format(u, s.ramTotalGb ?: 0f) } ?: ""),
                "Battery" to listOfNotNull(s?.battery?.let { "$it %" },
                    s?.watts?.takeIf { it > 0.05f && !short }?.let { (if (s.charging) "+" else "−") + "%.1f W".format(it) }).joinToString(" · "))
            // the widest each can get, so nothing jumps when a value arrives or grows
            fun widest(short: Boolean) = mapOf("CPU" to "100 % · 99°", "GPU" to "100 % · 99°",
                "RAM" to if (short) "15.9 GB" else "15.9/16 GB", "Battery" to if (short) "100 %" else "100 % · −19.9 W")
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val labelStyle = MaterialTheme.typography.labelMedium      // build 18 (E3, pF25): was labelSmall
            val valueStyle = MaterialTheme.typography.labelLarge
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                val gap = 10f   // breathing room between readouts, dp
                fun widthOf(label: String, value: String): Float = with(density) {
                    maxOf(measurer.measure(app.wayfinder.ui.tr(label), labelStyle).size.width, measurer.measure(value.ifEmpty { "…" }, valueStyle).size.width).toDp().value
                }
                // readable floor = 72 % of the DEFAULT size: users with large text can shrink further
                val minScale = (0.72f / density.fontScale).coerceAtMost(0.72f)
                var short = false
                var shown = readouts(false)
                var scale = 1f
                while (true) {
                    val w = widest(short)
                    val total = shown.sumOf { (k, _) -> widthOf(k, w.getValue(k)).toDouble() }.toFloat()
                    val fit = (maxWidth.value - gap * shown.size) / total
                    if (fit >= minScale || shown.size <= 2) { scale = fit.coerceIn(0.5f, 1f); break }
                    if (!short) { short = true; shown = readouts(true); continue }
                    shown = shown.filterNot { it.first == "RAM" }.takeIf { it.size < shown.size } ?: shown.dropLast(1)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    shown.forEach { (k, v) -> Readout(k, v, scale) }
                }
            }
        }
        FocusableGlass(onClick = toggleEdit, radius = Radii.Control, focusRequester = arrangeFocus) {
            if (editing) Text("Done", color = g.accent, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            // a word, not a bare pencil: nobody knew what it did (2026-09-26)
            else Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Edit, null, tint = g.textSecondary, modifier = Modifier.size(20.dp))
                Text("Arrange", color = g.textSecondary, style = MaterialTheme.typography.labelLarge)
            }
        }
        // build 18 (E10, V20): it leaves the panel for Wayfinder — a compass in the text colour (a blue gear read as the panel's
        // own settings, which are Arrange's, and drew the eye)
        // device pass (d3 N2): the Hub's home, as the "Wayfinder" tile — it brought back whatever was open (Game controls)
        FocusableGlass(onClick = { PanelShortcuts.openWayfinder(ctx); close() }, radius = Radii.Control) {
            Icon(Icons.Rounded.Explore, "Open Wayfinder", tint = g.textSecondary, modifier = Modifier.padding(8.dp).size(22.dp))
        }
        FocusableGlass(onClick = close, radius = Radii.Control) {
            Icon(Icons.Rounded.Close, "Close", tint = g.textSecondary, modifier = Modifier.padding(8.dp).size(22.dp))
        }
    }
}

// ── screens ──────────────────────────────────────────────────────────────

@Composable
internal fun ScreenModeCard(first: FocusRequester, close: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var mode by remember { mutableStateOf(ForegroundAppService.screenMode()) }
    // 1.3: follows the real mode (a profile or "Use my usual" can change it while the panel is open)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(500); mode = ForegroundAppService.screenMode() }
    }
    val pick = { i: Int ->
        mode = i
        PanelShortcuts.touchBottom()   // 1.3 (GitHub #25): "Keep for <game>" can remember it
        // "Top only" blanks THIS screen: close first, or the panel would sit invisible
        // under the black cover still holding the controller.
        // 1.5-beta2 (GitHub #139): "Bottom only" too when the panel is on the top screen (the side sheet)
        if (PanelRules.closesFirst(i, QuickPanelWindow.displayId == android.view.Display.DEFAULT_DISPLAY)) {
            close(); ForegroundAppService.later(300) { ForegroundAppService.setScreenMode(i) }
        } else ForegroundAppService.setScreenMode(i)
    }
    // 1.5.1 (panel polish B2, Screen modes): in a cell ONE segmented track (37 dp, under the card's title row): each
    // mode its screens' picture and its short name ("Both", "Top", "Bottom"; TalkBack the long ones), the chosen one in the
    // accent with a check. The old panel keeps its control
    if (LocalCellSize.current != null) {
        Box(modifier, contentAlignment = Alignment.TopStart) {
            app.wayfinder.ui.PanelSegments(ScreenModeWords.SHORT, mode, pick, Modifier.focusRequesterSafe(first), height = ScreenModeWords.TRACK,
                spoken = remember { ScreenMode.values().map { it.label } }) { i, tint ->
                app.wayfinder.ui.PanelScreenGlyph(ScreenModeWords.LIT[i], tint)
            }
        }
        return
    }
    // 1.5-beta3: [modifier] = the cell in the grid (the control centred in it); the old panel: its full width
    Box(modifier, contentAlignment = Alignment.Center) {
    GlassSegmentedControl(
        options = ScreenMode.values().map { it.label },
        selectedIndex = mode,
        modifier = Modifier.fillMaxWidth().focusRequesterSafe(first),
        collapse = false,
    ) { i -> pick(i) }
    }
}

/** 1.5.1 (panel polish B2): Screen modes in a cell: the modes' short names (existing entries, in [ScreenMode]'s order), the
 *  screens each lights, the track's height (22 + 37 = 59 dp under the title row). Pure. */
internal object ScreenModeWords {
    val SHORT = listOf("Both", "Top", "Bottom")
    val LIT = listOf(app.wayfinder.ui.ScreenLit.BOTH, app.wayfinder.ui.ScreenLit.TOP, app.wayfinder.ui.ScreenLit.BOTTOM)
    val TRACK = 37.dp
}

private fun Modifier.focusRequesterSafe(r: FocusRequester) = this.focusRequester(r)

@Composable
private fun LevelsCard() {
    // Brightness | Volume side by side, three sliders each (Both / Top / Bottom). Build 18 (E10, V21): one height — one card
    // opened made them lopsided
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassPanel(Modifier.weight(1f).fillMaxHeight(), radius = Radii.Card) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { PanelLevelTitle(Icons.Rounded.LightMode, "Brightness"); BrightnessSliders(compact = true, sideExit = true) }
        }
        GlassPanel(Modifier.weight(1f).fillMaxHeight(), radius = Radii.Card) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { PanelLevelTitle(Icons.Rounded.VolumeUp, "Volume"); VolumeSliders(compact = true, sideExit = true) }
        }
    }
}

@Composable
private fun PanelLevelTitle(icon: ImageVector, title: String) {
    val g = LocalGlass.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
        Icon(icon, null, tint = g.accent, modifier = Modifier.size(18.dp))
        Text(title, color = g.textPrimary, style = MaterialTheme.typography.labelLarge)
    }
}

// ── quick tiles (the user picks which, and their order: Controller → Quick panel) ──

@Composable
private fun TilesGrid(close: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }   // re-read values after a tap
    @Suppress("UNUSED_EXPRESSION") tick
    val after: (Long, () -> Unit) -> Unit = { ms, block -> close(); ForegroundAppService.later(ms, block) }
    val refresh: (Long) -> Unit = { ms -> ForegroundAppService.later(ms) { tick++ } }
    val all = PanelShortcuts.tiles(ctx, close, after, refresh)
    val chosen = PanelShortcuts.chosen(ctx).filter { PanelShortcuts.allowed(it) }.mapNotNull { all[it] }
    // phase B review: the tiles' names share one text measurer (not one each)
    app.wayfinder.ui.PanelMeasurerProvider { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chosen.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t -> TileView(t, Modifier.weight(1f)) }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (chosen.isEmpty()) Text("No shortcuts: press Arrange above to add some.", color = LocalGlass.current.textTertiary, style = MaterialTheme.typography.bodySmall)
    } }
}

@Composable
internal fun TileView(t: PanelTile, modifier: Modifier) {
    val g = LocalGlass.current
    // build 18 (E10, V05): an "on" tile is washed with the accent under its glass (its value was the only accent: blue words
    // barely read on the glass)
    // 1.5.1 (phase B): in a cell the card radius, as every widget (the old panel's tiles keep theirs)
    val inCell = LocalCellSize.current != null
    if (inCell) { CellTile(t, modifier); return }
    FocusableGlass(onClick = t.action, modifier = modifier.height(64.dp), radius = if (inCell) Radii.Card else Radii.Row,
        well = if (t.on) g.accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Unspecified) {
        // 64 - 8 = 56 dp inside: icon 20 + label 2 x 18, or icon 20 + 2 + label 18 + value 16
        Column(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            // 1.5.1 (phase B, disabled state): the icon and the label dimmed; the value (its reason) stays readable
            Box(Modifier.dimmed(t.disabled)) { TileIcon(t.icon, t.pkg, if (t.on) g.accent else g.textSecondary, PanelLook.TILE_ICON) }
            // QA2 / build 18 (E2): a long name ("Close background apps") takes two lines when there is no value, else one; then
            // it shrinks (to 85 %), then "…" (the fit ladder, PanelText: one layout node, the panel's one measurer)
            PanelText(t.label, TextRole.BODY, g.textPrimary, Modifier.dimmed(t.disabled), lines = if (t.value == null) 2 else 1,
                align = TextAlign.Center, fillWidth = true)
            if (t.value != null) {
                Spacer(Modifier.height(TILE_VALUE_GAP))
                PanelText(t.value, TextRole.CAPTION, g.textSecondary, align = TextAlign.Center, fillWidth = true)
            }
        }
    }
}

/** The gap between a tile's label and its value (20 + 2 + 18 + 16 = 56 dp inside). */
private val TILE_VALUE_GAP = 2.dp

/**
 * 1.5.1 (panel polish B2, Shortcut tiles): a tile in a cell of the grid, in ONE fixed rhythm (nothing re-centres by
 * its line count, so the names of a row share a baseline): the 20 dp icon 10 dp from the top, 4 dp, the name (Body, its
 * 18 dp line; two lines from the same first line when there is no value), 2 dp, the value (Caption, 16 dp).
 *  - A mode tile ([PanelTile.mode]: Performance, Fan, Refresh rate) and an action tile: a neutral icon, no well, the value
 *    in textSecondary ("Off" in textTertiary).
 *  - An on tile: the On look: the accent icon, the accent well, its value in the STATE role in the accent.
 *  - Disabled: no alpha: the name in textSecondary, the icon in textTertiary with the slash, its reason in textTertiary.
 */
@Composable
private fun CellTile(t: PanelTile, modifier: Modifier) {
    val g = LocalGlass.current
    val off = t.disabled
    val lit = t.on && !t.mode && !off
    FocusableGlass(onClick = t.action, modifier = modifier, radius = Radii.Card,
        well = if (lit) app.wayfinder.ui.PanelToggleLook.well(g, true) else androidx.compose.ui.graphics.Color.Unspecified) {
        Column(Modifier.fillMaxSize().padding(horizontal = TileRhythm.PAD, vertical = TileRhythm.PAD), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(TileRhythm.ICON_TOP))
            val tint = when { off -> g.textTertiary; lit -> g.accent; else -> g.textSecondary }
            Box(Modifier.size(PanelLook.TILE_ICON).slashed(off, tint)) { TileIcon(t.icon, t.pkg, tint, PanelLook.TILE_ICON) }
            Spacer(Modifier.height(TileRhythm.NAME_GAP))
            // 1.5.1 (panel polish round 2, B10, R1): a tile's name never shrinks (a row of tiles kept one size); too wide: "…"
            PanelText(t.label, TextRole.BODY, if (off) g.textSecondary else g.textPrimary, lines = if (t.value == null) 2 else 1,
                align = TextAlign.Center, fillWidth = true, floor = 1f)
            if (t.value != null) {
                Spacer(Modifier.height(TILE_VALUE_GAP))
                when {
                    off -> PanelText(t.value, TextRole.CAPTION, g.textTertiary, align = TextAlign.Center, fillWidth = true)
                    lit -> PanelText(t.value, TextRole.STATE, g.accent, align = TextAlign.Center, fillWidth = true)
                    else -> PanelText(t.value, TextRole.CAPTION, if (t.value == app.wayfinder.ui.PanelToggleLook.OFF) g.textTertiary else g.textSecondary,
                        align = TextAlign.Center, fillWidth = true)
                }
            }
        }
    }
}

/** A cell tile's rhythm: 4 dp padding, the icon's top 10 dp from the tile's (6 + 4), 4 dp before the name
 *  (4 + 6 + 20 + 4 + 18 + 2 + 16 = 70 of 75 dp). */
private object TileRhythm {
    val PAD = 4.dp
    val ICON_TOP = 6.dp
    val NAME_GAP = 4.dp
}

/** Global (not per-app) versions of AYN's quick settings, written the way AYN applies them. */

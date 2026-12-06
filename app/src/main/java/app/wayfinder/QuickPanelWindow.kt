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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_BUTTON_B || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) back()
                return true
            }
            // dev build 14 (critic 2): a connected controller's MODE (its Home is the game's) — unhandled, Android makes it Home
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return true
            // 1.5-beta3 (SPEC 2.4): L1 / R1 change the page (carry a lifted widget in Arrange), before the fallback filter
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1 || event.keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
                val dir = if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    shoulderTaken = PanelKeys.shoulder?.invoke(dir) == true
                    if (shoulderTaken) return true
                } else if (shoulderTaken) { if (event.action == KeyEvent.ACTION_UP) shoulderTaken = false; return true }
            }
            // 1.5-beta3 (SPEC 10.4): Start = the guide's next step while it runs; else dropped below as before (never a click)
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
        val ctx = android.view.ContextThemeWrapper(service.createDisplayContext(d), R.style.Theme_Wayfinder_Glass)
        val wm = ctx.getSystemService(android.view.WindowManager::class.java)
        AppSettings.init(ctx)
        // Every settings store the UI touches (the Hub may never have run since the app started).
        LinkedVolume.init(ctx); SpeakerTune.init(ctx); SleepSettings.init(ctx); Layouts.init(ctx)
        app.wayfinder.lights.LightSettings.init(ctx)
        AppConfigStore.init(ctx); ControlsStore.init(ctx)
        // what performance / fan / Hz were before any change here: the user's usual ones for
        // "Keep for <game>" (unless an override already recorded them)
        PanelShortcuts.startPanel(ForegroundAppService.panelApp())
        // 1.5-beta3 (SPEC 2.1): the pages (they load the cards too)
        if (PanelPages.ON) PanelPages.load(ctx) else PanelCards.load(ctx)
        // 1.5-beta4 (GitHub #156): ClusterTune's state, read on its worker (a call only if its tile, pressed once, is on the
        // panel: after the pages loaded)
        ClusterTune.panelOpened(ctx)
        val cr = ctx.contentResolver
        startPerf = runCatching { Settings.System.getInt(cr, "performance_mode") }.getOrDefault(0)
        startFan = runCatching { Settings.System.getInt(cr, "fan_mode") }.getOrDefault(4)
        startMin = runCatching { Settings.System.getFloat(cr, "min_refresh_rate") }.getOrDefault(60f)
        startPeak = runCatching { Settings.System.getFloat(cr, "peak_refresh_rate") }.getOrDefault(60f)
        // Wide screen (the top one): a 540 dp sheet on the right, the game dimmed beside it.
        // Narrow screen (the bottom one): full screen, the app under it frosted (live blur).
        // 1.3.2: the display's REAL size — this context's cached metrics sometimes answered the TOP screen's
        // 1920 px for the bottom one: the panel then took its side-sheet form there (no blur, its own backdrop)
        // b18g (GitHub #49): the width from ScreenSize. On display 0, d carries the service's Resources, so its real
        // width was the process configuration's (the bottom screen's 537 dp with the bottom screen focused: the
        // full-screen form on the top). The density stays d's own (the display's, either way).
        val m = android.util.DisplayMetrics().also { @Suppress("DEPRECATION") d.getRealMetrics(it) }
        val sheet = (ScreenSize.real(service, display)?.x ?: m.widthPixels) / m.density > 700
        // 1.5-beta3 (step L, PLAIN_LOOK_PLAN phase 2): no window blur in the Plain look (nothing of it would show)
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
            if (sheet) (540 * m.density).toInt() else W, W,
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
            sheetForm = sheet
            MainActivity.quickPanelShown(true)
            true
        } catch (e: Exception) {
            Log.w(TAG, "panel on display $display failed: ${e.message}"); owner.base.destroy(); false
        }
    }

    /** 1.5-beta3 (SPEC 2.6): what the panel open now switches to ([request], read and cleared by the paged panel), or the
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

    /** True while the side sheet spans the screen (SPEC 2.5). */
    internal var wide by mutableStateOf(false)
        private set
    private var sheetForm = false

    /** Top screen only: the window spans the screen while side content shows (SPEC 2.5). True = the window is as asked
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

/** 1.5-beta3 (SPEC 2.4, 10.4): the keys the paged panel reads before the window's own handling (set by its composition). */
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
    // 1.5-beta3 (SPEC 2.1): the new panel (pages) behind PanelPages.ON; false = today's panel below, unchanged. The paged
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
    val pkg = remember { ForegroundAppService.panelApp() } ?: run {
        if (placeholder) CardPlaceholder("now", "Over a game: its own performance, fan and refresh rate.")
        // 1.5-beta3 (SPEC 2.2): in a cell, over the Hub or a home screen, its line dimmed (no invisible hole on the page)
        else if (showEmpty) CellNotice(WidgetCatalog.ALL["now"]?.title ?: "This app's settings",
            "Over a game: its own performance, fan and refresh rate.", modifier)
        return
    }
    val label = remember(pkg) {
        runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }
    val game = remember(v) { GameProfiles.runningIn(pkg) }
    val key = game?.let { GameProfiles.key(pkg, it.game) }?.takeIf { GameProfiles.get(it) != null } ?: pkg
    val own = remember(v, key) { Profiles.get(key) }
    val eff = remember(v, pkg) { GameProfiles.effective(pkg) }       // what's applied: the game's, else the app's
    val title = game?.title ?: label
    // what a tuner (ClusterTune / Pulse) owns isn't applied: not listed
    val tuner = remember { Tuners.installed(ctx) }
    val pulse = tuner == "Pulse"
    val ownText = listOfNotNull(own.perf?.takeIf { tuner == null }?.label, own.fan?.takeIf { !pulse }?.let { "fan ${it.label.lowercase()}" },
        own.hz?.takeIf { !pulse }?.let { "$it Hz" },
        "bottom off".takeIf { own.second == SecondScreenPolicy.BLANK }).joinToString(" · ")
    val effText = listOfNotNull(eff.perf?.takeIf { tuner == null }?.label, eff.fan?.takeIf { !pulse }?.let { "fan ${it.label.lowercase()}" },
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
    val keep = PanelRules.keepable(PanelShortcuts.touched.toList(), now.first, now.second, now.third,
        QuickPanelWindow.startPerf, QuickPanelWindow.startFan, QuickPanelWindow.startPeak)
    // 1.5-beta3 review fix (step P, plan phase 3): with no button of its own the card is still a stop for the controller (the
    // column scrolls only to what can take the focus: moved under the tiles it was out of reach). A = the Hub's Apps page
    val bare = !placeholder && !(keep.isNotEmpty() && !kept) && ownText.isEmpty()
    val shell: @Composable (@Composable () -> Unit) -> Unit = { body ->
        if (bare) FocusableGlass(onClick = { ForegroundAppService.open(OpenTargets.page(HubPage.APPS)); QuickPanelWindow.close() },
            modifier = modifier, radius = Radii.Card, strong = false) { CellCentre { body() } }
        else GlassPanel(modifier, radius = Radii.Card) { CellCentre { body() } }
    }
    shell {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                // build 18 (E10, V04 / FTU-10): the app's name alone — "Now playing: RetroArch" sat under the media card's
                // "Nothing playing" (the card is "This app's settings")
                Text(title + if (game != null) " · $label" else "", color = g.textPrimary,
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(when {
                    ownText.isNotEmpty() -> "Its own: $ownText"
                    effText.isNotEmpty() -> "From $label: $effText"
                    else -> "Your usual performance, fan and refresh rate"
                }, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            if (keep.isNotEmpty() && !kept) FocusableGlass(onClick = {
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
            }, radius = Radii.Control) {
                Text("Keep for $title", color = g.accent, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
            else if (ownText.isNotEmpty()) FocusableGlass(onClick = {
                Profiles.update(key) { it.copy(perf = null, fan = null, hz = null, second = SecondScreenPolicy.DEFAULT) }
                if (GameProfiles.isGame(key)) GameProfiles.removeIfPlain(key)
                ForegroundAppService.reapplyPerf(); ForegroundAppService.reapplyPolicy(); PanelShortcuts.touched.clear(); keptAt = -1
                PanelShortcuts.bottomKept()
            }, radius = Radii.Control) {
                Text("Use my usual", color = g.textSecondary, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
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
    var now by remember { mutableStateOf<MediaNow.Now?>(null) }
    var tick by remember { mutableStateOf(0) }
    // 1.5-beta3 final review: in a cell its own size says (the Add list's preview of a Media not on the panel yet)
    val small = LocalCellSize.current?.let { it == CellSize.S2x1 } ?: (PanelCards.sizeOf("media") == CardSize.SMALL)
    LaunchedEffect(tick) {
        while (true) { now = withContext(Dispatchers.IO) { MediaNow.read() }; if (!live) break; delay(2000) }
    }
    val n = now
    val appLabel = remember(n?.app) {
        n?.app?.let { p -> runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) }
    }
    fun press(code: Int) { MediaNow.key(ctx, code); tick++ }
    // 1.5-beta4 (GitHub #153): a player at work with no title ([MediaNow.parse]): its app's name in the title's place
    val title = n?.let { it.title.ifEmpty { appLabel ?: it.app } }
    GlassPanel(modifier, radius = Radii.Card) { CellCentre {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text((title ?: "No music or video") + if (small && n?.artist != null) " · ${n.artist}" else "",
                    color = if (n == null) g.textTertiary else g.textPrimary,   // build 18 (E10, V04)
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (n != null && !small && (n.title.isNotEmpty() || n.artist != null))
                    Text(listOfNotNull(n.artist, appLabel.takeIf { n.title.isNotEmpty() }).joinToString(" · "), color = g.textSecondary,
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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

/** 1.5-beta3 (SPEC 2.2): in a grid cell the content is centred vertically in the cell; elsewhere (the old panel) as it was. */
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
    // 1.5-beta3 (SPEC 2.2): [modifier] = the cell in the grid (the control centred in it); the old panel: its full width
    Box(modifier, contentAlignment = Alignment.Center) {
    GlassSegmentedControl(
        options = ScreenMode.values().map { it.label },
        selectedIndex = mode,
        modifier = Modifier.fillMaxWidth().focusRequesterSafe(first),
        collapse = false,
    ) { i ->
        mode = i
        PanelShortcuts.touchBottom()   // 1.3 (GitHub #25): "Keep for <game>" can remember it
        // "Top only" blanks THIS screen: close first, or the panel would sit invisible
        // under the black cover still holding the controller.
        // 1.5-beta2 (GitHub #139): "Bottom only" too when the panel is on the top screen (the side sheet)
        if (PanelRules.closesFirst(i, QuickPanelWindow.displayId == android.view.Display.DEFAULT_DISPLAY)) {
            close(); ForegroundAppService.later(300) { ForegroundAppService.setScreenMode(i) }
        } else ForegroundAppService.setScreenMode(i)
    }
    }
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chosen.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t -> TileView(t, Modifier.weight(1f)) }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (chosen.isEmpty()) Text("No shortcuts: press Arrange above to add some.", color = LocalGlass.current.textTertiary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TileView(t: PanelTile, modifier: Modifier) {
    val g = LocalGlass.current
    // build 18 (E10, V05): an "on" tile is washed with the accent under its glass (its value was the only accent: blue words
    // barely read on the glass)
    FocusableGlass(onClick = t.action, modifier = modifier.height(64.dp), radius = Radii.Row,
        well = if (t.on) g.accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Unspecified) {
        Column(Modifier.fillMaxSize().alpha(if (t.disabled) 0.5f else 1f).padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            TileIcon(t.icon, t.pkg, if (t.on) g.accent else g.textSecondary, 20.dp)
            // QA2: a label too wide for the tile (large font: "Keyboard &…") shrinks to fit instead of being cut. Build 18 (E2,
            // pF11): the catalog's names are longer ("Close background apps") — a tile without a value line wraps them on two
            // lines first; one with a value keeps one line (the 64 dp tile has no room for three)
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val m = androidx.compose.ui.text.rememberTextMeasurer()
                val base = MaterialTheme.typography.labelMedium
                val w = m.measure(app.wayfinder.ui.tr(t.label), base).size.width.toFloat()
                val room = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
                val lines = if (t.value == null && w > room) 2 else 1
                val scale = if (w > room * lines && w > 0f) (room * lines / w).coerceAtLeast(0.7f) else 1f
                Text(t.label, color = g.textPrimary, style = base.copy(fontSize = base.fontSize * scale, letterSpacing = base.letterSpacing * scale),
                    maxLines = lines, softWrap = lines > 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
            // the value in the secondary text colour, semi-bold when on (the icon keeps the accent)
            if (t.value != null) Text(t.value, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                fontWeight = if (t.on) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
        }
    }
}

/** Global (not per-app) versions of AYN's quick settings, written the way AYN applies them. */

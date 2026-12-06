package app.wayfinder

import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import rikka.shizuku.Shizuku
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import app.wayfinder.ui.Glass
import app.wayfinder.ui.GlassActionButton
import app.wayfinder.ui.GlassListRow
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassScreen
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.SectionHeader
import app.wayfinder.ui.StatusPill
import app.wayfinder.ui.ThorGlassTheme
import app.wayfinder.ui.VSpace
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        Log.d("ThorMain", "Shizuku permission result: code=$requestCode granted=${grantResult == PackageManager.PERMISSION_GRANTED}")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        windows += this          // b18j (D1): the live windows ([sheetsOffHere])
        ButtonNames.init(this)   // 1.3 (GitHub #27)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)

        // First run: asked in the tour's setup step, with the reason. After the tour: granted
        // quietly through the system service, never Android's prompt at start — it came with no
        // context and the controller can't press its buttons (release test 2026-09-24). Without
        // the system service, the tour's setup step (Help & status → tour) offers it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Tour.done(this) &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) Thread {
            if (PServiceBridge.isAvailable()) PServiceBridge.exec("pm grant $packageName android.permission.POST_NOTIFICATIONS; echo OK")
        }.apply { isDaemon = true }.start()

        try {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED)
                Shizuku.requestPermission(0)
        } catch (e: Exception) { Log.d("ThorMain", "Shizuku not available: ${e.message}") }

        PServiceBridge.probeAsync()
        RootHelper.probeAsync()
        // 1.4: on in Android's settings but not running (stopped by Android) → looked at again in 15 s, revived
        if (ServiceWatch.stuck(this)) ServiceWatch.schedule(applicationContext, 15_000)

        // Volume keys here = the media volume (else Android picks the ring volume when nothing plays).
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        AppSettings.init(this)
        // Every settings store the UI touches: the service may not be running yet (a fresh
        // install, or the user turned it off) — opening a page must never depend on it.
        LinkedVolume.init(this); SpeakerTune.init(this); SleepSettings.init(this); Layouts.init(this)
        app.wayfinder.lights.LightSettings.init(this)
        AppConfigStore.init(this)
        // also here: the controls page can be used while the service is off (game profiles and the
        // gyro preview would otherwise work in memory only)
        GameProfiles.init(this); GyroEngine.init(this)
        ControlsStore.init(this)
        // b18i (D1): Game controls opened beside the game, on the screen the service chose (a restored window keeps its own)
        askedScreen = if (savedInstanceState == null) screenAsked(intent) else savedInstanceState.getInt(KEY_SCREEN, -1).takeIf { it >= 0 }
        // dfix3 (F-N1 / O-TA2, SCR-117): a window Android recreated (a move to the other screen, the Dark theme tile) keeps what
        // it had: in front when the change came, it is still in front where Android put it (a link to the bottom stays on the
        // bottom), and its page is the one it showed, or the one a link had just asked before it drew ([RecreateRules])
        val frontAtChange = savedInstanceState?.getBoolean(KEY_FRONT, false) == true
        if (frontAtChange) stoppedSinceResume = false
        restoredPage = savedInstanceState?.getString(KEY_PAGE)
        savedInstanceState?.getString(KEY_LINK_PAGE)?.let { deepLink.value = it to savedInstanceState.getString(KEY_LINK_PAD) }
        // dfix4 (F-Q2): the screen it was on when it was saved: did the intent that brings it up move it ([RelocateRules.named])
        screenBefore = savedInstanceState?.getInt(KEY_SCREEN_BEFORE, -1)?.takeIf { it >= 0 }
        // Opened on the wrong screen (e.g. from the bottom screen's launcher)?
        // Relaunch on the chosen one before drawing anything. dfix3 (F-N1): never a window recreated while in front. dfix4
        // (F-Q2): one recreated from the background decides at its resume, once the intent that brought it up is known
        if (RecreateRules.atCreate(restored = savedInstanceState != null, wasInFront = frontAtChange, beside = askedScreen != null) &&
            relocateIfNeeded()) return
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        // b18g (WI-5, g1 BUG-1): a new window opened on Game controls (Home + X, the tile) IS Game controls before onResume
        // tells the service "the Hub is shown" — as becomes() makes a reused window. Marked only by its page's composition
        // (after onResume), it was taken for the Hub: the service's hubOn stayed on the game's screen once it closed (its
        // stop sends no hubHidden), and the frame-rate counter never came back over the game. A restored window
        // (savedInstanceState) shows its saved page: its composition says what it is, as before.
        val first = if (savedInstanceState == null) firstPage(intent) else null
        if (first?.startsWith("play:") == true) gameControls = this
        // b19 (V02): a page the quick panel or an "Open Wayfinder" combo opened over an app: one B goes back to it. A window
        // recreated by a change (the Dark theme tile, a screen of another size) keeps its mark
        if (first != null) markLeave(intent, first, wasInFront = false) else if (savedInstanceState != null) restoreLeave(savedInstanceState)

        @Suppress("DEPRECATION")
        hubScreen.intValue = windowManager.defaultDisplay.displayId
        setContent {
            // b3zc (U03): the screen the window is on now ([landed] follows a move while in front), not the one it was made on:
            // the strip's "On the screens" read "Home screen · Wayfinder" after the Hub landed on the top
            val myDisplayId = hubScreen.intValue
            val dark = when (AppSettings.themeMode) {
                ThemeMode.DARK, ThemeMode.BLACK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            androidx.compose.runtime.CompositionLocalProvider(app.wayfinder.ui.LocalRealGlass provides (realGlass.value && !AppSettings.flatLook)) {
            ThorGlassTheme(dark = dark) {
            // build 18 (E6, D1): the status bar's icons follow the theme — over a light app the light theme's clock and battery
            // were white on white. The page's own colours decide (Your own colours on a light background: dark icons)
            val lightBars = !app.wayfinder.ui.LocalGlass.current.dark
            androidx.compose.runtime.SideEffect {
                androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = lightBars
            }
            // dev build 16 (WP7): one Back path, the sheets, the focus memory and the hand's names (ui/WindowRoot.kt)
            app.wayfinder.ui.WindowRoot {
                // Deep link: `page` extra opens a sub-page directly (e.g. "controls", "apps"),
                // on first launch or when the Hub is already open (onNewIntent).
                // First launch → the welcome tour.
                // device pass (d3 N2): the Hub's home asked for (the panel's compass, the "Wayfinder" tile now name it) is the
                // tour while the first-run tour isn't done, as a start with no page
                // b18g (WI-5): the page onCreate read (once: a card's target also sets where the focus lands). dfix4 (F-Q1): a
                // recreated window with no saved composition starts on the page it saved, never on its first intent's page
                var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(first ?: restoredPage ?: firstPage(intent)) }
                // device pass (final): the page on screen, for a page asked later (onNewIntent: the tour stays for the home).
                // b18i (leftovers, WI-5's gap): what the window is follows that page — a page the window goes to by itself
                // (Game controls' "All apps", B back to the game's page, a restored window) goes through becomes(), as a page
                // an intent asks for does. On a change only: a recomposition before an intent's page shows asks nothing
                androidx.compose.runtime.SideEffect { if (page != shownPage) { shownPage = page; becomes(page); cardShown(page) } }
                // dfix3 (O-TA2): drawn, the window's page is the one shown again (what a recreated window or B saved is spent)
                androidx.compose.runtime.SideEffect { if (page == shownPage) { restoredPage = null; pageAtStop = null } }
                // dev build 16 (WP6): the controller that opened Game controls (pad=<key>) — its tab; kept with the page
                var pad by androidx.compose.runtime.saveable.rememberSaveable {
                    mutableStateOf(intent?.getStringExtra("pad")?.takeIf { GameTabRules.padKeyOk(it) })
                }
                LaunchedEffect(deepLink.value) { deepLink.value?.let { (p, k) -> pad = k; page = p; deepLink.value = null } }
                // b19 (V02): left to the app by B ([backToApp]), the next open starts on the home, as after B up the whole
                // chain. Set while the window is stopped: its recomposer is paused then, so the page left is never drawn as
                // the home on its way out
                val owner = LocalLifecycleOwner.current
                androidx.compose.runtime.DisposableEffect(owner) {
                    val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
                        if (e == Lifecycle.Event.ON_STOP && leftToApp) { leftToApp = false; page = HubPage.HOME; pageAtStop = HubPage.HOME } }
                    owner.lifecycle.addObserver(o)
                    onDispose { owner.lifecycle.removeObserver(o) }
                }
                // b19 (V02): the page the quick panel or an "Open Wayfinder" combo opened over an app ([leave]), while it shows
                val lv = leave.value
                val toApp = lv != null && lv.page == page
                val leaveNow = remember(lv, toApp) { if (toApp && lv != null) ({ backToApp(lv) }) else null }
                // B / Back goes up one level; the Hub home itself leaves the app as usual. dev build 16 (WP7): the window's
                // root layer — a list, a popup or a sheet open in the page is deeper, and closes first
                app.wayfinder.ui.BackLayer(enabled = BackToAppRules.rootEnabled(page, lv?.page), onBack = {
                    // Game controls (opened from a game): Back returns to the game
                    if (page.startsWith("play:")) { finish(); ForegroundAppService.gameControlsClosed() }
                    // b19 (V02): the marked page goes back to its app at once (never up to More or the Hub)
                    else if (BackToAppRules.back(page, lv?.page) == BackToAppRules.Back.TO_APP) lv?.let { backToApp(it) }
                    else page = hubBack(page)
                }) {
                    // b19 (V02): the marked page's Back pill names the app ("Back to game"); a page's own onBack agrees
                    androidx.compose.runtime.CompositionLocalProvider(app.wayfinder.ui.LocalPageBack provides (if (toApp) lv!!.words else "Back"),
                        LocalLeave provides leaveNow) {
                    // build 18 (E5, pF04): Keyboard & mouse opened over Wayfinder — B closes it and the Hub stays (B left the
                    // app with the deck still "Sending to: Wayfinder"). Deeper than the page, shallower than its lists and sheets.
                    // Review (E5): never in Game controls — it belongs to the game under it, and B goes back to that game
                    app.wayfinder.ui.BackLayer(enabled = app.wayfinder.deck.InputDeck.shown.value && !page.startsWith("play:") &&
                        app.wayfinder.deck.InputDeck.targetPkg == packageName, onBack = { app.wayfinder.deck.InputDeck.hide() }) {
                        // dfix3 (F-N2): [linkAgain], a link's card on the page shown: the page is drawn again to take it
                        HubNavHost(myDisplayId, page, pad, again = linkAgain.intValue) { page = it }
                    }
                    }
                }
            }
            }
            }
        }
        // build 18 (E1, MORE-02): Hints › "Combos on the other screen" acts at once — off, the sheet stayed until the Hub was
        // next shown; on, it came back only then
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                androidx.compose.runtime.snapshotFlow { AppSettings.controlsSheet }.collect { on ->
                    if (isFinishing) return@collect
                    if (on) showCompanion() else { companion?.dismiss(); companion = null }
                }
            }
        }
        // b18n (device b18j B1): a window that lands on another screen lays out there — no Wayfinder sheet stays over it ([landed])
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener(landed)
        // After setContent: the window's decor view must exist before blur is applied.
        applyBackdrop()
        if (Build.VERSION.SDK_INT >= 31)
            windowManager.addCrossWindowBlurEnabledListener(mainExecutor, blurListener)
    }

    // ── Real glass: blur whatever is behind the (translucent) Hub window ──────
    /** True while the system blurs the real background behind us (see LocalRealGlass). */
    val realGlass = mutableStateOf(false)
    private val blurListener = java.util.function.Consumer<Boolean> { applyBackdrop() }

    /** Apply the Appearance → Backdrop choice; falls back to the aurora when the system disables blur (e.g. battery saver). */
    fun applyBackdrop() {
        // 1.5-beta3 (step L): no live blur in the Plain look (its base is opaque: the blur would cost and show nothing)
        val on = AppSettings.backdrop == Backdrop.WALLPAPER && !AppSettings.plainLook &&
            Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled
        if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(if (on) AppSettings.glassBlurPx() else 0)
        realGlass.value = on
        companion?.applyBackdrop(on)
    }

    /** A page (and the controller that asked for it: Game controls' pad=) from a later intent. */
    private val deepLink = mutableStateOf<Pair<String, String?>?>(null)
    /** dfix3 (F-N2): counts the links whose card is on the page this window shows ([LinkAgain]); [HubNavHost] draws that page
     *  again at each one, so the card is focused and scrolled to, as a link from another page does. */
    private val linkAgain = androidx.compose.runtime.mutableIntStateOf(0)
    /** dfix3 (O-TA2): the page a recreated window saved (the one it showed, or the one a link had just asked), until it draws:
     *  what a relocation relaunches before then ([RecreateRules.relaunchPage]). Main thread. */
    private var restoredPage: String? = null
    /** dfix3 (O-TA2): the home put back by B to the app at the stop ([backToApp]), while the paused composition still shows
     *  the page left ([shownPage]): what a change saves. Main thread. */
    private var pageAtStop: String? = null
    /** dfix3 (F-N1): this window was in front when its stop came, and the stop is a change's (Android recreates it). Main thread. */
    private var frontAtStop = false
    /** dfix4 (F-Q2): the screen this window was on when it was last left (its stop; a recreated window: the one it saved); null
     *  = never left. Main thread. */
    private var screenBefore: Int? = null
    /** dfix4 (F-Q2): the intent that brought this window up while it wasn't in front, until its resume reads it ([onResume]:
     *  did it move the window to another screen, [RelocateRules.named]). Main thread. */
    private var broughtBy: Intent? = null

    private val padFallback = app.wayfinder.ui.PadFallbackFilter()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 1.5-beta4 (O-Y-1 probe): each key as it reaches this window. Debug builds only (the test-only
        // `assembleDebug -PreleaseSigned`): in the release BuildConfig.DEBUG is false and R8 drops the whole line
        if (BuildConfig.DEBUG) Log.d("WfFocus", "key ${event.keyCode} ${event.action} rep=${event.repeatCount} " +
            "touchMode=${window.decorView.isInTouchMode} viewFocus=${window.decorView.findFocus()?.javaClass?.simpleName} display=${windowDisplay()}")
        if (event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_DPAD)) app.wayfinder.ui.InputMode.notePadKey()   // build 18 (A0)
        if (PadTest.onKey(event)) return true               // the controller test page reads every button
        // dev build 14 (critic 2): a connected controller whose Home is the game's sends MODE — left unhandled, Android
        // turns it into Home and Wayfinder's own page went home
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return true
        if (padFallback.shouldDrop(event)) return true   // R3/L3/Start must not "click"
        padNav.focusForKey(event)   // b19 fix: the window's view has the focus before a key reaches it (ui.PadNav.focusForKey)
        return super.dispatchKeyEvent(event)
    }

    /** Build 18 (A0): a touch — the page legend hides until the next controller key (ui.InputMode). */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // device pass (P2-3): at its own time — Wayfinder's focus-probe tap (InputMode.noteSyntheticTouch) is no finger
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            app.wayfinder.ui.InputMode.noteTouch(ev.eventTime)
            ForegroundAppService.windowTouched(windowDisplay())   // b3zf (LOCK): Android's focus is on this screen now
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Device pass (final): the page this window shows (its composition writes it) — null before it draws. */
    private var shownPage: String? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // b19 fix (H1a, F2): a page asked of this window while it is in front gets no new onResume (no hubShown): it needs the
        // controller all the same, so Keyboard & mouse's hold ends, as for a window that comes up (ForegroundAppService.onHubShown)
        if (resumed === this) app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.FOCUS)
        // b19 fix (H1a, review): and it is seen: Keyboard & mouse covering its screen closes (the Hub on the bottom under the deck)
        if (resumed === this) ForegroundAppService.windowAsked(windowDisplay())
        // b18i (D1): where this window is asked to be — Game controls beside the game, else the Hub's screen (onResume relocates)
        askedScreen = screenAsked(intent)
        // dfix4 (F-Q2): an intent that brings up a window that wasn't in front (a recreated one gets it here, after its onCreate)
        if (stoppedSinceResume) broughtBy = intent
        // dfix2 (F3, R1 step 3): an open of Wayfinder's own asked Android for the Hub's screen ([placed]): Android moves the window
        // there itself, so its resume never relaunches it from a read that still names the screen it leaves ([RelocateRules])
        placedHere = intent.getBooleanExtra(EXTRA_PLACED, false)
        // dfix2 (F3): a launcher tap while the window is in front (the other screen's launcher: Where = Top with no "Your combos",
        // or Where = Bottom) moves it to that launcher's screen, and a window moved while in front stays where it lands. A launcher
        // names no screen: the window asks for the Hub's screen again, as Wayfinder's own opens do
        if (RelocateRules.reask(wasInFront = !stoppedSinceResume, beside = askedScreen != null,
                launcher = RelocateRules.fromLauncher(intent.action, intent.categories))) reopenOnHubScreen()
        // b18i (review): a window opened as Game controls beside the game relaunches what it was asked last — a Hub page too (its
        // first intent is that Game controls). b18j (P3): every window does — a relocation relaunched a plain Hub window with its
        // FIRST intent, so a later page (`--es page controller`) was lost to it. One that asks nothing (the window brought forward
        // as it is: Recents' B back to the Hub) leaves what was asked before
        if (intent.getStringExtra("page") != null || intent.getStringExtra("card") != null || intent.getStringExtra("help") != null) relaunchWith = intent
        // dfix3 (F-N2, H149 finding 3): a card on the page shown is taken by that page drawn again (no page change draws it)
        cardPage(intent)?.let {
            becomes(it)
            if (LinkAgain.redraw(it, shownPage, app.wayfinder.ui.ReturnFocus.pending)) linkAgain.intValue++
            deepLink.value = it to null; return
        }
        HubPage.safe(intent.getStringExtra("page"))?.let {
            becomes(it)
            // device pass (final): the Hub's home asked while the tour is shown (its quick panel step's compass) keeps the tour —
            // the window comes forward, as before the compass named the home (d3 N2)
            val show = HubPage.toShow(it, shownPage, Tour.done(this)) ?: return
            if (show == HubPage.TOUR && shownPage == HubPage.TOUR) return
            // b19 (V02): asked over an app, the page is marked; a window that was in front (not stopped since it was resumed)
            // keeps the mark it has. b19 fix: not the lifecycle state — a stopped window brought forward runs onRestart and
            // onStart before this (Android 13 delivers its intent with a resume), so it was always STARTED here and a warm open
            // (the Hub window left behind by the first B) was never marked
            if (intent.hasExtra(BackToApp.EXTRA)) markLeave(intent, show, wasInFront = !stoppedSinceResume)
            deepLink.value = show to intent.getStringExtra("pad")?.takeIf { k -> GameTabRules.padKeyOk(k) }
            // b18i (D1): a window already in front made Game controls may get no new onResume (Android delivers the intent to
            // a resumed window as it is): the service hears it is up all the same — its controller hand-off waits for that
            if (resumed === this && gameControls === this) announceUp()
        }
    }

    /** The service hears this window is up on its screen (onResume, or [onNewIntent] while in front): the Hub takes the
     *  controller, Game controls on another screen than the game's too (b18i, D1). b18n review: the screen the window is on
     *  ([windowDisplay]) — the activity's own could still name the one it left (B1: the Hub announced on the top while it
     *  landed on the bottom: the controller stayed on the top, AYN's top lock kept). Remembered, so [landed] says it again
     *  once the window is somewhere else. */
    private fun announceUp(landed: Boolean = false) {
        val d = windowDisplay()
        announcedOn = d
        ForegroundAppService.hubShown(d, System.identityHashCode(this), landed)
    }
    /** b3zc (U03): the screen this window is on, as its pages read it (Compose state: a move while in front draws them again). */
    private val hubScreen = androidx.compose.runtime.mutableIntStateOf(android.view.Display.DEFAULT_DISPLAY)
    /** b18n review: the screen [announceUp] last told the service; null = not told since this window was made. */
    private var announcedOn: Int? = null

    /** b18i (D1): the screen the service opened Game controls on beside the game — kept there, never sent to the Hub's screen
     *  ([relocateIfNeeded]); null = the Hub's screen. */
    private var askedScreen: Int? = null
    /** dfix2 (F3): the last intent was one of Wayfinder's own opens that asked Android for the Hub's screen ([placed]); read by
     *  the next onResume. Main thread. */
    private var placedHere = false

    /** dfix2 (F3): the Hub's screen asked of Android for this window's task, as [placed] opens do: Android moves the window there
     *  (a window in front is moved, never relaunched: [RelocateRules]). */
    private fun reopenOnHubScreen() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        runCatching { startActivity(i, placed(this, i)) }.onFailure { Log.w("ThorMain", "back to the Hub's screen: ${it.message}") }
    }
    /** b18i (D1): the later intent that asked this window for Game controls on [askedScreen] — what a relocation relaunches.
     *  b18j (P3): any later intent (a Hub page too), for every window — but a Game controls page only while the window is
     *  Game controls ([RelaunchRules]). */
    private var relaunchWith: Intent? = null

    /** b18j (P3, device b18v v2 04:57): a `card` extra is a one-shot — WI-8's Hub screen card on the window a move opened, a card
     *  link. Once a page shows, the intents a relocation relaunches (the window's own, a later one: [relocateIfNeeded]) keep that
     *  page and no card. Kept, it outlived its use: `--es page controller` delivered to a window the Hub screen card had opened
     *  relocated it onto Appearance › Hub screen (a card wins over `page`, [firstPage]). */
    private fun cardShown(page: String) {
        for (i in listOfNotNull(intent, relaunchWith)) if (i.getStringExtra("card") != null || i.getStringExtra("help") != null) {
            i.removeExtra("card"); i.removeExtra("help"); i.putExtra("page", page)
        }
    }

    /** b18i (D1): [i]'s `screen` (the service's choice for Game controls beside the game), only with a Game controls page
     *  (`play:`) and no card; null otherwise. */
    private fun screenAsked(i: Intent?): Int? = i?.takeIf { asksControls(it) }?.getIntExtra(EXTRA_SCREEN, -1)?.takeIf { it >= 0 }

    /** b18j (review): [i] asks for Game controls — a `play:` page and no card (a card wins over `page`, [firstPage]). */
    private fun asksControls(i: Intent?): Boolean {
        return i != null && i.getStringExtra("card") == null && HubPage.safe(i.getStringExtra("page"))?.startsWith("play:") == true
    }

    /** b18i (review): [i] (a relaunch, [relocateIfNeeded]) opens the Hub on the page this window shows — no Game controls page,
     *  screen or controller; the Hub's first page when it shows none yet (restored) or shows Game controls. */
    private fun asHub(i: Intent) {
        i.removeExtra(EXTRA_SCREEN); i.removeExtra("pad")
        val p = HubPage.safe(shownPage)?.takeUnless { it.startsWith("play:") }
        if (p != null) i.putExtra("page", p) else i.removeExtra("page")
    }

    /** dfix3 (O-TA2): [i] (a relaunch) opens the Hub on [page] (a Hub page): no card, help sheet, Game controls screen or
     *  controller of an older intent. */
    private fun onPage(i: Intent, page: String) {
        i.removeExtra("card"); i.removeExtra("help"); i.removeExtra(EXTRA_SCREEN); i.removeExtra("pad")
        i.putExtra("page", page)
    }

    /** b18i (D1): the service's late game switch ([ForegroundAppService] controlsGameFound): this Game controls window shows
     *  [page] (a `play:` page) with [pad]'s tab — what [onNewIntent] does with such an intent, without an intent (one could
     *  land in the Hub's window on its own screen). Main thread. */
    fun switchTo(page: String, pad: String?) {
        val p = HubPage.safe(page)?.takeIf { it.startsWith("play:") } ?: return
        if (gameControls !== this) return
        deepLink.value = p to pad?.takeIf { GameTabRules.padKeyOk(it) }
    }

    /** b18i (D1): Game controls opened beside the game is a window of its own (its own task): it goes with its task, or Recents
     *  kept an empty Wayfinder entry after each one. Every way it closes comes here (B, Home + X again, its stop, Back at the
     *  Hub's home). b18n (device b18v #10): keyed on how its task was made ([OwnTaskRules]), no longer on [askedScreen] — onStop
     *  clears that for such a window left as the Hub, and a relocation's relaunch (a task of its own too, NEW_TASK + MULTIPLE_TASK)
     *  reused as Game controls with the switch off left task 3486 empty in Recents beside the live Hub after B. A Hub task the
     *  launcher, a link or the panel opened keeps Android's rule (a Game controls page shown in it never removes it). */
    override fun finish() {
        if (OwnTaskRules.goesWithWindow(isTaskRoot, intent?.flags ?: 0, asksControls(intent))) super.finishAndRemoveTask()
        else super.finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        askedScreen?.let { outState.putInt(KEY_SCREEN, it) }   // b18i (D1): a recreated window stays on its screen
        // b19 (V02): only a change keeps it (onStop clears it otherwise, and comes first: API 28+)
        leave.value?.let { outState.putString(KEY_LEAVE_PAGE, it.page); outState.putInt(KEY_LEAVE_SCREEN, it.screen); outState.putString(KEY_LEAVE_WORDS, it.words) }
        // dfix3 (F-N1 / O-TA2): recreated, it stays where it is if it was in front, and opens on its page ([RecreateRules]). The
        // save comes after onStop (API 28+): that stop read it; before (older Android) the state now says it
        outState.putBoolean(KEY_FRONT, frontAtStop || RecreateRules.frontAtChange(stoppedSinceResume, isChangingConfigurations))
        RecreateRules.savedPage(deepLink.value?.first, pageAtStop, shownPage, restoredPage)?.let { outState.putString(KEY_PAGE, it) }
        deepLink.value?.let { (p, k) -> outState.putString(KEY_LINK_PAGE, p); k?.let { outState.putString(KEY_LINK_PAD, it) } }
        // dfix4 (F-Q2): the screen it was left on (the stop's read; before the stop on older Android: the screen it is on)
        outState.putInt(KEY_SCREEN_BEFORE, screenBefore ?: windowDisplay())
    }

    /** b19 (V02): the page the quick panel or an "Open Wayfinder" combo opened over an app ([BackToApp]), the screen that app
     *  is on, and the Back pill's words there. One B on that page goes back to the app ([backToApp]). It lasts while the window
     *  stays up: a stop that isn't a change (Home, a touch on the other screen's app, Recents, that B) ends it. */
    private class Leave(val page: String, val screen: Int, val words: String)
    private val leave = mutableStateOf<Leave?>(null)
    /** b19 (V02): B went back to the app: the window's stop puts the home back (setContent's observer). Main thread. */
    private var leftToApp = false
    /** b19 fix (V02): the window was stopped (or is not resumed yet) since its last onResume: not in front when an intent
     *  comes ([onNewIntent]'s mark). Set by onStop, cleared by onResume. Main thread. */
    private var stoppedSinceResume = true

    /** b19 (V02): [i]'s mark, when it is the one asked for the page [shown] ([BackToApp.taken]). */
    private fun markLeave(i: Intent, shown: String, wasInFront: Boolean) {
        val a = BackToApp.taken(i.getLongExtra(BackToApp.EXTRA, 0L), shown, wasInFront, android.os.SystemClock.uptimeMillis()) ?: return
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(a.pkg, 0)).toString() }.getOrNull()
        val gamey = GameApps.isGame(this, a.pkg) || GameProfiles.runningIn(a.pkg) != null
        leave.value = Leave(a.page, a.screen, BackToAppRules.pill(a.page, a.page, gamey, label))
    }
    private fun restoreLeave(b: Bundle) {
        val p = b.getString(KEY_LEAVE_PAGE) ?: return
        leave.value = Leave(p, b.getInt(KEY_LEAVE_SCREEN), b.getString(KEY_LEAVE_WORDS) ?: "Back")
    }
    /** b19 (V02): one B on the marked page. The window goes behind, as Android's own Back at the home does (finish() left an
     *  empty Wayfinder entry in Recents, b18n #10), and the controller goes back to the app's screen. */
    private fun backToApp(l: Leave) {
        leftToApp = moveTaskToBack(true)
        if (leftToApp) ForegroundAppService.backToApp(l.screen)
    }

    /** Device pass (d3 N2): what this window is — Game controls or the Hub — is decided when a page is asked of it, not at its next
     *  start or stop. A Hub page asked of Game controls (the quick panel's compass or a tile, an "Open Wayfinder" combo) makes it
     *  the Hub: Game controls' session ends and the Hub keeps the controller the page held ([ForegroundAppService.gameControlsToHub];
     *  shown in place, the session never ended — the lock stayed set aside, B left the app). Game controls asked of the Hub (Home +
     *  X over a game, the Hub in the background) is Game controls before it shows: its start no longer takes the controller as the
     *  Hub's, which nothing gave back. b18i (leftovers): also every page the window shows (its composition's SideEffect) — Game
     *  controls' "All apps" made the window the Hub's Games page in place with the session never ended (the lock stayed set
     *  aside, the frame-rate counter showed over the page). The one mark: Hub.kt's own mark is gone, its onDispose ran first.
     *  The service sets the session aside while the window is the Hub (B on Games comes back to the game's page) and ends it
     *  when the Hub is left. */
    private fun becomes(page: String) {
        val token = System.identityHashCode(this)
        if (page.startsWith("play:")) {
            if (gameControls !== this) {
                gameControls = this
                // b18i (review): the Hub's "Your combos" sheet goes — never with Game controls ([showCompanion]). B on Games after
                // "All apps" left it over the other screen for the rest of the session (only the window's pause closed it)
                companion?.dismiss(); companion = null
                sheetsOffHere()   // b18j (D1): another window's sheet on this screen too
                ForegroundAppService.hubToGameControls(token)
            }
        } else if (gameControls === this) {
            gameControls = null
            @Suppress("DEPRECATION") ForegroundAppService.gameControlsToHub(windowManager.defaultDisplay.displayId, token)
            showCompanion()   // the Hub's "Your combos" sheet (never with Game controls)
        }
    }

    /** dev build 17 (WP9): a `card` extra — a card of the registry ([NavCards], by its id) — opens its page on it (More options
     *  open, the card focused: [navTarget]); a controller's card also needs the `page` extra naming whose ("extpad:<key>",
     *  checked by [HubPage.safe]). Any app can send an intent: only registry ids are taken, and it only opens a page (as
     *  `page` does); an unknown id is ignored. dfix3 (F-N2): the card is focused on the page shown too (`again`: [LinkAgain]). */
    private fun cardPage(i: Intent?): String? = helpPage(i) ?:
        NavCards.byId(i?.getStringExtra("card"))?.let { navTarget(it, HubPage.safe(i?.getStringExtra("page")), again = true) }

    /** 1.5-beta3 step H0 (HELP_OVERHAUL_PLAN 2.7), debug builds only: `--es help <id>` opens that entry's page (its card's,
     *  focused; a kind of page needs `page` too: "extpad:<key>", "remap:<pkg>") and its sheet once it is drawn, so the crawl
     *  can photograph every sheet. An unknown id: nothing. */
    private fun helpPage(i: Intent?): String? {
        if (!BuildConfig.DEBUG) return null
        val id = i?.getStringExtra("help") ?: return null
        val e = HelpText.entries[id] ?: return null
        val asked = HubPage.safe(i.getStringExtra("page"))
        val owner = HelpText.sheetOf(id) ?: e
        app.wayfinder.ui.HelpDebug.pending = id
        val card = NavCards.byId(e.id) ?: NavCards.byId(owner.id)
        val to = if (card != null) navTarget(card, asked, again = true) ?: asked else asked ?: (e.page ?: owner.page)?.takeIf { !it.endsWith(":*") }
        // H0 review: a one-shot once read (HelpDebug.pending holds it now): a relocation's relaunch keeps the page, never the
        // sheet (it reopened it even on a window already on that page, where no page change cleared it: cardShown)
        i.removeExtra("help")
        if (to != null) i.putExtra("page", to)
        return to
    }

    /** The page a new window opens on: a card's, else the `page` asked, else the tour (first run) or the home. b18g (WI-5): read
     *  once, in [onCreate] — what the window is (Game controls or the Hub) is known before it shows, not at its first composition. */
    private fun firstPage(i: Intent?): String = cardPage(i)
        ?: HubPage.toShow(HubPage.safe(i?.getStringExtra("page")), shown = null, tourDone = Tour.done(this))
        ?: HubPage.HOME

    // ── Hub placement: the Hub lives on the chosen screen, the Deck on the other ──
    companion object {
        // Loop guard: if Android ever refuses the target display we must not
        // bounce between screens forever.
        @Volatile private var lastRelocate = 0L

        @Volatile private var resumed: MainActivity? = null
        /** b18j (D1): every live window (main thread; onCreate → onDestroy). With Game controls opened beside the game, two windows
         *  are up at once, one per screen: the Game controls window clears the other's sheet on its screen ([sheetsOffHere]). */
        private val windows: MutableSet<MainActivity> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())
        /** The Hub instance showing "Game controls" (opened from a game): Home + X again closes it. */
        @Volatile var gameControls: MainActivity? = null
        /** b18h (review, B11): the page Game controls shows, or is about to (asked, not composed yet); null = no Game controls
         *  window, or one that hasn't drawn its first page. Main thread ([ForegroundAppService]'s late game switch). */
        fun gameControlsPage(): String? = gameControls?.let { it.deepLink.value?.first ?: it.shownPage }
        /** The service (re)connected while the Hub is open: say so again — a restarted service
         *  had lost it (the FPS counter came back over the Hub, the controller hand-off was gone). */
        fun announceHub() {
            val a = resumed ?: return
            a.announceUp()                                     // b18n review: the window's screen, remembered ([landed])
            a.runOnUiThread { a.showCompanion() }              // b3y (T34): the service is up: the sheet can show again
        }

        /** b3y (T34): the service went (Turn off, Android's switch): "Your combos" goes from every window — its combos do
         *  nothing while Wayfinder is off. Any thread. */
        fun serviceGone() {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                for (w in windows.toList()) { w.companion?.dismiss(); w.companion = null }
            }
        }

        /** The quick panel opened / closed: the Hub's bottom-screen panel is a presentation
         *  window, which Android draws ABOVE apps — step aside so the quick panel is on top. */
        /** The Hub's own screen on the bottom display is up (a Presentation — see [ForegroundAppService]). */
        fun companionShowing(): Boolean = resumed?.companion != null
        /** Build 18 (E6, MORE-19): the screen "Your combos" is up on (a pill there goes under its header cards); null = none. */
        fun companionDisplay(): Int? = resumed?.companion?.display?.displayId

        /** Build 18 (E3 pF07, E4 pF02): Wayfinder's Hub is the page in front on display [d] (Game controls over a game isn't:
         *  it belongs to the game under it). */
        fun hubOn(d: Int): Boolean = resumed?.let { a ->
            val here = a.windowDisplay()                       // b18n review: the screen it is on (B1: it had just landed)
            a !== gameControls && here == d
        } == true

        /** b19 (V02): a Wayfinder window is in front (the Hub, Game controls, the tour; on either screen). Main thread. */
        fun inFront(): Boolean = resumed != null

        /** b2 (review F1): a Wayfinder window is in front on display [d] (the Hub, Game controls, the tour): Keyboard & mouse
         *  can't take the controller from it (DeckHoldRules.ownInFront). Main thread. */
        fun frontOn(d: Int): Boolean = resumed?.windowDisplay() == d

        /** b18i (review, D1 option C): a Wayfinder window is going away — Game controls closed by B (still [gameControls] until its
         *  stop) or by Home + X again (still [resumed] until its pause). What is in front on its screen isn't settled yet. */
        fun closing(): Boolean = listOfNotNull(gameControls, resumed).any { it.isFinishing }

        fun quickPanelShown(shown: Boolean) {
            val a = resumed ?: return
            a.runOnUiThread { if (shown) { a.companion?.dismiss(); a.companion = null } else a.showCompanion() }
        }

        /** 1.5-beta3 dfix (GSL-039, SCR-144): Wayfinder opens something on display [d] (an app by a combo, a pair or a move;
         *  Guide & notes). "Your combos" there is a Presentation, above every activity on its screen: what opened stayed under it,
         *  unseen. The sheet goes, and stays away until its window is left ([SheetRules.mayShow]'s [aside]). Any thread.
         *  fix round b4i: on the main thread it is done at once, so a panel closed right after it (its close
         *  shows the sheet again) finds the mark already there. */
        fun sheetAside(d: Int) {
            val aside = Runnable {
                for (w in windows.toList()) {
                    // only a window in front: its stop clears the mark ([onStop]), so a stopped one keeps none for later.
                    // dfix2 (R6 O1): STARTED, not RESUMED: a window paused for a new intent is still in front
                    if (w.isFinishing || !w.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) continue
                    w.asideOn = d
                    if (SheetRules.clears(w.companion?.display?.displayId, d)) { w.companion?.dismiss(); w.companion = null }
                }
            }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) aside.run()
            else android.os.Handler(android.os.Looper.getMainLooper()).post(aside)
        }

        /** fix round b4i: every activity of another app that Wayfinder itself starts on display [d] (ClusterTune
         *  opened for its question, AYN's fan curve, a settings page, a web page) starts here: "Your combos" on that screen
         *  steps aside first ([sheetAside]), as for an app moved or opened there by a combo ([ForegroundAppService]'s
         *  launchOnDisplay). It sat over ClusterTune's Allow dialog on the bottom screen. True: started. Any thread. */
        fun startOtherApp(ctx: android.content.Context, i: Intent, d: Int): Boolean {
            sheetAside(d)
            return runCatching {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    android.app.ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle())
            }.isSuccess
        }
        /** dfix2 (F3, R1 step 3): the Hub's screen (Where Wayfinder opens), as [targetDisplay] reads it for a Hub window. */
        fun hubScreen(ctx: android.content.Context): Int = Screens.now(ctx).let { s ->
            // GitHub #153: one screen or on a TV, the screen the user sees (a TV with its own content), never the hidden
            // display 0 nor a dark bottom screen. Two screens: Where Wayfinder opens, as before
            if (s.layout != ScreenLayout.TWO) ForegroundAppService.mainScreenNow()
            else if (AppSettings.hubOnTop) android.view.Display.DEFAULT_DISPLAY
            else s.second ?: android.view.Display.DEFAULT_DISPLAY   // D-18: the Thor's own, never a TV
        }

        /** dfix2 (F3, R1 step 3): every open of the Hub that Wayfinder makes (the quick panel's compass and tiles, an "Open
         *  Wayfinder" combo, Keyboard & mouse's link, a launcher tap while in front) lands on the Hub's screen: [i] is marked
         *  ([EXTRA_PLACED]) and the options returned ask Android for that screen. The compass named none: with the Hub in front
         *  on the bottom and Where = Top, it stayed on the bottom (a window moved while in front is never relaunched). */
        fun placed(ctx: android.content.Context, i: Intent): Bundle {
            i.putExtra(EXTRA_PLACED, true)
            return android.app.ActivityOptions.makeBasic().setLaunchDisplayId(hubScreen(ctx)).toBundle()
        }
        /** dfix2 (F3): a boolean extra, true = the intent's options asked Android for the Hub's screen ([placed]). */
        const val EXTRA_PLACED = "placed"
        const val BLUR_RADIUS_PX = 90
        /** b18i (D1): the intent's screen for Game controls opened beside the game (a display id; ForegroundAppService). */
        const val EXTRA_SCREEN = "screen"
        private const val KEY_SCREEN = "wf_screen"
        private const val KEY_LEAVE_PAGE = "wf_leave_page"
        private const val KEY_LEAVE_SCREEN = "wf_leave_screen"
        private const val KEY_LEAVE_WORDS = "wf_leave_words"
        /** dfix3 (F-N1 / O-TA2): a recreated window's state ([RecreateRules]). */
        private const val KEY_FRONT = "wf_front"
        private const val KEY_PAGE = "wf_page"
        private const val KEY_LINK_PAGE = "wf_link_page"
        private const val KEY_LINK_PAD = "wf_link_pad"
        /** dfix4 (F-Q2): the screen a recreated window was on when it was saved ([RelocateRules.named]). */
        private const val KEY_SCREEN_BEFORE = "wf_screen_before"
    }

    private fun targetDisplay(): Int? {
        val shown = getSystemService(DisplayManager::class.java).displays
        val ids = shown.map { it.displayId }
        // b18i (D1): Game controls opened beside the game stays on the screen the service chose (Android may bring an existing
        // Wayfinder task forward on the Hub's screen: it is moved there, not left over the game)
        askedScreen?.takeIf { it in ids }?.let { return it }
        // GitHub #153: one screen or on a TV, the screen the user sees: a Hub on the hidden display 0 goes to a TV with its own
        // content, and one on that TV (an app's window there) stays. Two screens: as before
        val s = if (ForegroundAppService.isRunning) ForegroundAppService.screens else Screens.of(shown)
        if (s.layout != ScreenLayout.TWO) return ForegroundAppService.mainScreenNow()
        return if (AppSettings.hubOnTop) android.view.Display.DEFAULT_DISPLAY
        else s.second   // 1.5-beta3 (D-18): the Thor's own second screen, never a TV listed first
    }

    /** Relaunch the Hub on its chosen screen if it isn't there. True = this instance is going away. */
    fun relocateIfNeeded(userInitiated: Boolean = false): Boolean {
        @Suppress("DEPRECATION")
        val here = windowManager.defaultDisplay.displayId
        val want = targetDisplay() ?: return false
        if (here == want) return false
        // 1.5-beta3 dfix (HUB-041 / SCR-117): any of the window's reads says it is there already (landing there: the reads
        // differ while Android moves it) — a relaunch onto the screen it is landing on only loses it
        if (!userInitiated && RelocateRules.landingOn(want, listOf(display?.displayId, windowDisplay()))) return false
        val now = android.os.SystemClock.uptimeMillis()
        if (!userInitiated && now - lastRelocate < 3000) { Log.w("ThorMain", "relocate $here→$want suppressed (loop guard)"); return false }
        lastRelocate = now
        Log.d("ThorMain", "Hub opened on display $here → relaunching on display $want")
        companion?.dismiss(); companion = null
        val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(want)
        // b18j (review): what the window is now decides what the relaunch asks ([RelaunchRules]). A window that is the Hub now
        // never relaunches a Game controls page. A later one it was asked is spent: Home + X sent `page=play:` to a Hub window
        // left in the background, then "All apps" made it the Hub in place, and that Hub, brought forward on the bottom, came
        // back as Game controls with no session. Its own first one opens the Hub on the page it shows ([asHub])
        val hubNow = RelaunchRules.hubNow(gameControls === this, shownPage, askedScreen, screenAsked(intent) != null)
        val from = relaunchWith?.takeIf { RelaunchRules.keeps(hubNow, asksControls(it)) } ?: intent
        startActivity(
            Intent(this, MainActivity::class.java)
                // keep deep links (page=…); b18i (D1): Game controls asked of this window by a later intent carries ITS page,
                // controller and screen (the window's own intent is the one it was first opened with)
                .apply { from?.extras?.let { putExtras(it) } }
                // b18i (review): a window opened as Game controls beside the game that is the Hub now (left as the Hub, restored):
                // the Hub, on the page it shows — its first intent would bring the game's page back, beside a game maybe gone.
                // b18j (review): every window that is the Hub now (one first opened as Game controls where the Hub is, too)
                .apply { if (RelaunchRules.asHub(hubNow, asksControls(from))) asHub(this) }
                // dfix3 (O-TA2): a recreated window that hasn't drawn yet opens on the page it saved, not on its first intent's
                // (a Recents reopen came back on Screens, the page the Where card's first intent named, not the page left)
                .apply { RecreateRules.relaunchPage(restoredPage, later = relaunchWith != null)?.let { p -> onPage(this, p) } }
                // b18i (WI-8, P3): moved by the Hub screen card, the new window opens on that card (Appearance › More options,
                // as a card link does: cardPage), not on Home. The page shown here goes with this window, so a page already
                // shown doesn't stop the new one taking the card's focus (navTarget). 1.5-beta3 (M1): Screens › More options ›
                // Where Wayfinder opens, the card that moves it now
                .apply { if (userInitiated) { putExtra("card", hubScreenCard().id); app.wayfinder.ui.ReturnFocus.shown = null } }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            opts.toBundle(),
        )
        // b18i (D1): Game controls moving to its screen goes on there — its stop here doesn't end the session (the new window
        // is Game controls from its onCreate)
        if (gameControls === this) gameControls = null
        finishAndRemoveTask()
        overridePendingTransition(0, 0)
        return true
    }

    // ── second-screen companion ──────────────────────────────────────────
    private var companion: CompanionPresentation? = null
    /** 1.5-beta3 dfix (GSL-039, SCR-144): the screen where Wayfinder opened something while this window was in front: its sheet
     *  stays away there until the window is left ([sheetAside]; cleared by [onStop], dfix2 R6 O1). Main thread. */
    private var asideOn: Int? = null

    override fun onResume() {
        super.onResume()
        if (isFinishing) return   // this instance is being replaced on the other screen
        // An existing Hub task can be brought forward on the "wrong" screen too. 1.5-beta3 dfix (HUB-041 / SCR-117): not a
        // Hub window that stayed in front (paused, never stopped, since its last resume): Android moved it there itself, by an
        // outside launch that names a screen (a link, the quick panel, an "Open Wayfinder" combo), and its screen reads are
        // the one it is leaving until it lays out ([windowDisplay]). Relaunched from that stale read, a window coming back to
        // the top was finished as its relaunch started, and neither showed: no Hub on either screen ([RelocateRules])
        // dfix2 (F3): nor one Wayfinder's own open placed there: Android is moving it to the Hub's screen itself ([placed])
        val wasPlaced = placedHere.also { placedHere = false }
        // dfix4 (F-Q2): nor one an intent brought up from the background onto another screen: that intent named the screen (a
        // link's `--display 4`), and its page shows there. Android recreated it there in the retest, and the relocation of its
        // onCreate (the intent not delivered yet) sent it back to the top, on its Home. A launcher names no screen (R1 step 4)
        val by = broughtBy.also { broughtBy = null }
        val named = by != null && RelocateRules.named(launcher = RelocateRules.fromLauncher(by.action, by.categories),
            before = screenBefore, reads = listOf(displayNow(), display?.displayId, windowDisplay()))
        if (RelocateRules.atResume(wasInFront = !stoppedSinceResume, beside = askedScreen != null, placed = wasPlaced, named = named) && relocateIfNeeded()) return
        resumed = this
        stoppedSinceResume = false   // b19 fix (V02): in front from now until onStop
        // b18j (D1): Game controls in front: no sheet over it on its screen — before it takes the controller there
        if (gameControls === this) sheetsOffHere()
        // the Hub takes the controller while it's open (the lock gives it back when it's left); b18i (D1): Game controls on
        // another screen than the game's too
        announceUp()
        applyBackdrop()   // the setting may have changed while we were away
        showCompanion()
        // Belt-and-suspenders: also start the raw-input monitor when the app opens
        // (idempotent). onServiceConnected can be flaky; opening the app guarantees it.
        InputMonitor.start(this)
    }

    override fun onStop() {
        super.onStop()
        // Game controls left by touching the game, Home, Recents…: the controller (and AYN's top
        // lock, lifted while the page is open) go back — not only on B (review 2026-09-25)
        // The gyro popup's live preview stops with the page: the game's own gyro was dead, and the
        // sensor ran all night, after leaving by touch or Home (review 2026-09-25)
        GyroEngine.setPreview(null)
        // b19 (V02): a page left (Home, a touch, Recents, B to the app) comes back as a plain Hub page; a change keeps it
        if (!isChangingConfigurations) leave.value = null
        // dfix3 (F-N1): a change's stop of a window in front: the recreated one is in front still (the save after this keeps it)
        frontAtStop = RecreateRules.frontAtChange(stoppedSinceResume, isChangingConfigurations)
        // dfix4 (F-Q2): the screen it is left on (laid out there): an intent that brings it up somewhere else moved it
        screenBefore = windowDisplay(); broughtBy = null
        stoppedSinceResume = true   // b19 fix (V02): the next intent (with its resume) finds a window that wasn't in front
        // dfix2 review: a placed open counts only for the resume right after it. One that reached the window in front with no
        // resume after it was kept, and a later resume from the background (Recents) skipped the move to the Hub's screen
        placedHere = false
        // dfix2 (R6 O1): left, really: the next resume shows the sheet again. Not at the pause: a new intent to a window in front
        // that isn't Android's top one (an app Wayfinder opened on the other screen is) comes with a pause and a resume, and
        // "Your combos" came back over that app with the Hub never left
        asideOn = null
        // b18g (WI-5): Game controls too — token-guarded, a no-op unless this window set the service's Hub mark (hubOn). One
        // that set it (shown before it was known as Game controls) left the counter off over the game after it closed
        ForegroundAppService.hubHidden(System.identityHashCode(this))
        if (gameControls === this) {
            ForegroundAppService.gameControlsClosed()
            // a drawer-like page, like the quick panel: left = closed. Kept, the next Home + X only
            // closed this hidden page (two presses needed) and game detection ran for every app.
            gameControls = null
            finish()
        } else if (askedScreen != null) {
            // b18i (review): Game controls opened beside the game, left as the Hub ("All apps", then Home or a touch on the game):
            // a Hub window from now on. Back from Recents or restored, Hub on Top decides its screen, and a relocation opens the
            // Hub on its page ([relocateIfNeeded]). Kept on this screen, the Hub came back on the bottom against Hub on Top.
            // Before the save (API 28+: onSaveInstanceState comes after onStop)
            askedScreen = null; relaunchWith = null
        }
        sheetsBack()   // b18j (D1): a Game controls window gone — the window still in front shows its sheet again
    }

    override fun onPause() {
        super.onPause()
        if (resumed === this) resumed = null
        companion?.dismiss(); companion = null
        // dfix (GSL-039, SCR-144): the aside mark stays (dfix2, R6 O1: [onStop] clears it once the window is left)
        padNav.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) padNav.stop()
        OwnWindows.focus(this, hasFocus)                  // 1.5-beta4 (fix round, K2): Wayfinder Keyboard reads its screen
    }

    private fun showCompanion() {
        if (companion != null || QuickPanelWindow.isOpen || gameControls === this) return
        if (!AppSettings.controlsSheet) return   // 1.4 (GitHub #52)
        if (!SheetRules.serviceAllows(ForegroundAppService.isRunning)) return   // b3y (T34): Wayfinder off: its combos do nothing
        val myId = windowDisplay()   // b18n (device b18j B1): the screen the window is on, not one it just left
        val dm = getSystemService(DisplayManager::class.java)
        val shown = dm.displays
        // GitHub #153: only with the two screens (docked, the "other screen" was the TV: the Hub opened there on its combos page)
        val s = Screens.now(this)
        if (s.layout != ScreenLayout.TWO) return
        // 1.5-beta3 (D-18): from the top, the Thor's own second screen, never a TV listed first ([SecondDisplay])
        val otherId = if (myId == android.view.Display.DEFAULT_DISPLAY) s.second
            else shown.firstOrNull { it.displayId != myId }?.displayId
        val other = shown.firstOrNull { it.displayId == otherId } ?: return
        // Only when the Hub is on top: Android forbids Presentation windows on the
        // main display, and with the Hub on the bottom the top screen should stay
        // free for whatever you're playing anyway.
        if (other.displayId == android.view.Display.DEFAULT_DISPLAY) return
        // b18j (D1): never over a Game controls window opened on that screen beside the game (the quick panel's close, a resume)
        val gc = gameControls
        // dfix (GSL-039, SCR-144): nor over what Wayfinder opened there since this window came to the front ([sheetAside])
        if (!SheetRules.mayShow(other.displayId, gc?.displayNow(), gc?.isFinishing == true, asideOn)) return
        try {
            companion = CompanionPresentation(this, other).also { it.show(); it.applyBackdrop(realGlass.value) }
        } catch (e: Exception) { Log.w("ThorMain", "companion show failed: ${e.message}") }
    }

    @Suppress("DEPRECATION") private fun displayNow(): Int = windowManager.defaultDisplay.displayId

    /** b18n (device b18j B1): the screen this window is on now — its view root's, which follows its task to another screen as it
     *  lands there; the activity's own display can still name the screen it left. Android moved the Hub's task to the bottom with
     *  an intent while the Hub was in front on top (`am start --display 4`): its resume still read the top, so it kept its place
     *  and showed "Your combos" for "the other screen" — the bottom, where the window was landing. */
    private fun windowDisplay(): Int = window?.peekDecorView()?.display?.displayId ?: displayNow()

    /** b18n (device b18j B1): the window in front lays out on a screen where a Wayfinder sheet is up — it landed there (its task
     *  moved by an outside launch, a tap in the bottom screen's launcher, any path), or the sheet was shown for a screen it was
     *  leaving: the sheet goes ([sheetsOffHere]). Under it the window had no key focus, and nothing brought it back until the
     *  next intent. Every layout, a look at at most two windows: no timer, no wait. b18n review: and the service hears the
     *  Hub's new screen ([announceUp]) when it differs from the one it was told — it lends the Hub the controller there, as for
     *  any Hub on that screen. Not Game controls: its screen is the service's own pick (beside the game). */
    private val landed = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        if (resumed !== this || isFinishing) return@OnGlobalLayoutListener
        val here = windowDisplay()
        if (hubScreen.intValue != here) hubScreen.intValue = here      // b3zc (U03): the pages read the screen it is on now
        if (windows.any { SheetRules.clears(it.companion?.display?.displayId, here) }) sheetsOffHere(here)
        // 1.5-beta3 dfix (HUB-041 / SCR-117): and its sheet comes back on the other screen when it landed on the top (no
        // relaunch shows it now: [RelocateRules]); [showCompanion] keeps its rules (the bottom has none)
        // b3za (Z3-F2): a window told before and now on another screen moved while in front (an outside `--display 0` start):
        // [landed] = the service gives it the controller there, a move with no lock written ([ForegroundAppService.hubShown])
        if (gameControls !== this && announcedOn != here) {
            val moved = HubLandRules.moved(announcedOn, here)
            if (moved) Log.w("ThorMain", "Hub landed on display $here (told $announcedOn before)")   // b3zc: W (v/d/i are stripped in release)
            announceUp(landed = moved); showCompanion()
        }
    }

    /** b18j (D1, device b18v v2 05:02): this window is Game controls, in front: no Wayfinder sheet on its screen. "Your combos" is
     *  a Presentation — Android draws it above every activity on its screen, and it takes that screen's key focus. Game controls
     *  opened beside the game on the screen where the Hub (left open on the other one) showed its sheet stayed under it with no
     *  key focus: the panel's tile (its close had just brought the sheet back), Home + X, PS + △ alike. Its own sheet goes in
     *  [becomes]; [showCompanion] never shows one over it; [sheetsBack] brings it back once it's gone. b18n (B1): any window in
     *  front, landed on a screen with a sheet ([landed]) — its own sheet too. */
    private fun sheetsOffHere(here: Int = windowDisplay()) {
        for (w in windows.toList()) if (SheetRules.clears(w.companion?.display?.displayId, here)) { w.companion?.dismiss(); w.companion = null }
    }

    /** b18j (D1): a window went (Game controls closed): the windows still in front show their sheet again ([showCompanion]'s
     *  rules: Hub on top, the setting on, the panel closed, no Game controls on that screen). */
    private fun sheetsBack() {
        for (w in windows.toList())
            if (w !== this && !w.isFinishing && w.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) w.showCompanion()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 31) runCatching { windowManager.removeCrossWindowBlurEnabledListener(blurListener) }
        super.onDestroy()
        windows -= this   // b18j (D1)
        window?.peekDecorView()?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(landed)   // b18n (B1)
        companion?.dismiss(); companion = null
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
    }

    // Left stick → D-pad so the whole UI is navigable with the stick, not just the D-pad. dev build 16 (WP7): the adapter
    // (latched per controller, 400 / 120 ms, touch mode left first) moved to ui/PadNav.kt unchanged — the quick panel and
    // the companion screen use it too
    private val padNav = app.wayfinder.ui.PadNav(
        focusView = { findViewById<android.view.ViewGroup>(android.R.id.content)?.getChildAt(0) },
        send = { dispatchKeyEvent(it) },
        paused = { PadTest.active || app.wayfinder.keyboard.ThorKeyboardService.isOpen() },
        touchMode = { window.decorView.isInTouchMode },
    )

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        // the controller test page: raw sticks, no navigation — and a direction held into it stops (its "centre" ends here)
        if (PadTest.onMotion(event)) { padNav.stop(); return true }
        // 1.5-beta3 step G (phase 6, study W2d): Game controls' touch spot picked with the stick — the crosshair takes the
        // stick and the D-pad while it is up (the page's focus stays still behind it)
        if (TouchTaps.stickMotion(event)) { padNav.stop(); return true }
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK &&
            event.action == MotionEvent.ACTION_MOVE
        ) {
            // Right stick → a live pointer for controls that use it (e.g. the colour wheel).
            app.wayfinder.ui.RightStick.set(event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ))
        }
        return padNav.onMotion(event) || super.onGenericMotionEvent(event)
    }
}

/** b18j (D1, device b18v v2 05:02): the Hub's "Your combos" sheet and Game controls never share a screen — the sheet is a
 *  Presentation, above every activity there and holding that screen's key focus. Pure (D1RulesTest). */
internal object SheetRules {
    /** b3y (T34): "Your combos" shows only while Wayfinder's service runs ([running]): off, it listed combos that do nothing. */
    fun serviceAllows(running: Boolean): Boolean = running
    /** A sheet up on display [sheet] (null: none) goes when Game controls comes to the front on display [controls]. */
    fun clears(sheet: Int?, controls: Int): Boolean = sheet != null && sheet == controls

    /** A sheet may show on display [other]: no Game controls window there ([controls]: its display, null = none), or that
     *  window is going away ([going]). 1.5-beta3 dfix (GSL-039, SCR-144): and Wayfinder opened nothing there since its window
     *  came to the front ([aside]: that screen, null = none): an app or Guide & notes opened there is never under the sheet. */
    fun mayShow(other: Int, controls: Int?, going: Boolean, aside: Int? = null): Boolean =
        (controls == null || going || controls != other) && aside != other
}

/** b18n (device b18v #10): which window takes its task with it when it closes ([MainActivity.finish]). Pure (D1RulesTest). */
internal object OwnTaskRules {
    /** The window is its task's root ([root]) and that task was made for it: the intent that made it ([flags], the window's own
     *  intent) carried FLAG_ACTIVITY_MULTIPLE_TASK — Game controls beside the game (ForegroundAppService's controlsIntent), a
     *  relocation's relaunch ([MainActivity.relocateIfNeeded]) — or asked for Game controls ([controls]: a play: page and no card;
     *  with the switch off and no Wayfinder task left, Home + X makes a task for it). Such an entry is Wayfinder's own making,
     *  opened as the window's own task; left empty in Recents, it sat beside the live Hub (opening it started yet another Hub
     *  task). A Hub task the launcher, a link or the panel made — Game controls shown in it later included — is kept. */
    fun goesWithWindow(root: Boolean, flags: Int, controls: Boolean): Boolean =
        root && ((flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK) != 0 || controls)
}

/** b18j (review): what a relocation relaunches ([MainActivity.relocateIfNeeded]) follows what the window is now: a Game controls
 *  page only for Game controls. Pure (D1RulesTest). */
internal object RelaunchRules {
    /** The window is the Hub now. It isn't Game controls ([controls]), and either it shows a Hub page ([shown]; null before its
     *  first page), or it was opened beside the game ([firstBeside]) and no screen is asked any more ([asked]: cleared at the
     *  stop of such a window left as the Hub; a restored one hasn't drawn yet). A new window opened as Game controls isn't
     *  marked before its relocation in onCreate: nothing shown, no screen of its own → not the Hub. */
    fun hubNow(controls: Boolean, shown: String?, asked: Int?, firstBeside: Boolean): Boolean =
        !controls && (shown?.startsWith("play:") == false || asked == null && firstBeside)

    /** A later intent is relaunched, unless it asked Game controls ([asksControls]) of a window that is the Hub now: spent. */
    fun keeps(hubNow: Boolean, asksControls: Boolean): Boolean = !(hubNow && asksControls)

    /** The relaunch opens the Hub on the page shown ([MainActivity] asHub): the Hub now, and what it relaunches asks Game controls. */
    fun asHub(hubNow: Boolean, asksControls: Boolean): Boolean = hubNow && asksControls
}

/** 1.5-beta3 dfix (HUB-041 / SCR-117): when a resume may relaunch the window on the Hub's screen ([MainActivity.relocateIfNeeded];
 *  onCreate and the Where Wayfinder opens card always may). A window that stayed in front since its last resume ([wasInFront]:
 *  paused, never stopped) was moved by Android itself, as a link, the quick panel or an "Open Wayfinder" combo asked: it lands
 *  where it was asked, a link to the bottom included (SCR-117: "a Hub moved to the bottom without a relaunch"), and its
 *  screen reads name the screen it leaves until it lays out. One coming up from the background (the launcher, Recents) is
 *  moved to the Hub's screen as before, and Game controls opened beside the game ([beside]) always goes back beside it.
 *  Pure (DfixHubTest). */
/** b3za (Z3-F2): the Hub's window was told to the service on one screen and lays out on another now: it moved while in front
 *  (an outside start naming the other screen, the dfix4 "named" rule keeps it there). Pure (B3zaPassTest). */
internal object HubLandRules {
    fun moved(told: Int?, here: Int): Boolean = told != null && told != here
}

internal object RelocateRules {
    /** dfix2 (F3): [placed]: the intent that brought the window up asked Android for the Hub's screen ([MainActivity.placed]):
     *  Android puts it there itself, from the background too, and the window's reads may still name the screen it leaves. */
    fun atResume(wasInFront: Boolean, beside: Boolean, placed: Boolean = false, named: Boolean = false): Boolean =
        beside || (!wasInFront && !placed && !named)

    /** dfix4 (F-Q2): the intent that brought a window up from the background named the screen it is on now ([atResume]'s
     *  [named]): it moved the window there, away from the screen it was left on ([before]: null = never left, nothing to
     *  compare), as a link's `--display 4` does. One of its screen reads ([reads]: null = none yet) names another screen than
     *  [before] (a read that still names the screen it left is stale). A launcher's tap names none ([launcher], R1 step 4:
     *  the Hub's screen); Wayfinder's own opens ask Android for the Hub's screen ([MainActivity.placed]). */
    fun named(launcher: Boolean, before: Int?, reads: List<Int?>): Boolean =
        !launcher && before != null && reads.any { it != null && it != before }

    /** dfix2 (F3): a launcher's open ([fromLauncher]) of a window in front ([wasInFront]) asks for the Hub's screen again: Android
     *  moved it to the launcher's screen, and a window moved while in front is never relaunched. From the background the resume
     *  relocates it as before; Game controls beside the game ([beside]) has its own screen. */
    fun reask(wasInFront: Boolean, beside: Boolean, launcher: Boolean): Boolean = wasInFront && !beside && launcher

    /** dfix2 (F3): an app icon's open: the main entry with the launcher category, as every launcher sends it. */
    fun fromLauncher(action: String?, categories: Set<String>?): Boolean =
        action == Intent.ACTION_MAIN && categories?.contains(Intent.CATEGORY_LAUNCHER) == true

    /** The window is on [want] already, or landing there: one of its other reads ([reads]: the activity's display, its view
     *  root's; null = none yet) names it, while the one [MainActivity.relocateIfNeeded] reads first still names the screen it
     *  leaves. Never relaunched then (not by the Where Wayfinder opens card: that one moves it on purpose). */
    fun landingOn(want: Int, reads: List<Int?>): Boolean = reads.any { it == want }
}

/** dfix3 (F-N1 / O-TA2, SCR-117 intermittent): a window Android recreates (a configuration change: a move to the other
 *  screen, 1920 x 1080 against 1240 x 1080; the Dark theme tile) is a new instance with the old one's saved state. Recreated
 *  on the bottom by a `--display 4` link, its onCreate relocation (a new instance: never "in front" yet) sent it back to the
 *  top in a new task: the link's screen and the dfix / dfix2 [RelocateRules] were lost. And a recreated window relaunched
 *  by a relocation opened on its first intent's page, not on the page left (O-TA2). Pure (Dfix3HubNavTest). */
internal object RecreateRules {
    /** Saved for the recreated window: it was in front when the change came. [stoppedSinceResume]: read before the stop marks
     *  it; [changing]: the stop is the change's own (`isChangingConfigurations`). A stop by Home, Recents, a touch: false. */
    fun frontAtChange(stoppedSinceResume: Boolean, changing: Boolean): Boolean = changing && !stoppedSinceResume

    /** onCreate may relaunch the window on the Hub's screen: a new window ([restored] false). Never one recreated while in
     *  front ([wasInFront]): Android moved it where it was asked, as [RelocateRules.atResume] keeps a window moved in front.
     *  dfix4 (F-Q2): nor one recreated from the background (Recents, a link, a restore after the process was gone): the intent
     *  that brings it up comes after its onCreate (onNewIntent, before its resume), so its resume decides, as for a window
     *  brought up without a recreation ([RelocateRules.atResume]: relocated as before, unless placed or a link named the
     *  screen). [wasInFront] is kept for the rule's reading. Game controls beside the game ([beside]) always goes back beside it. */
    @Suppress("UNUSED_PARAMETER")
    fun atCreate(restored: Boolean, wasInFront: Boolean, beside: Boolean): Boolean = beside || !restored

    /** The page a window saves for its recreation: a page a link asked that it hasn't drawn yet ([asked]), else the home B put
     *  back at its stop ([atStop]), else the page it shows ([shown]), else the one it was restored with and hasn't drawn yet
     *  ([restored]); null = none (nothing drawn: the intent decides, as before). */
    fun savedPage(asked: String?, atStop: String?, shown: String?, restored: String?): String? = asked ?: atStop ?: shown ?: restored

    /** What a relocation of a recreated window that hasn't drawn yet relaunches: its saved page ([restored]) when it is a Hub
     *  page and no later intent ([later]) asked something of this instance; null = the intent, as before (Game controls'
     *  first intent keeps its game, controller and screen). */
    fun relaunchPage(restored: String?, later: Boolean): String? = restored?.takeUnless { later || it.startsWith("play:") }
}

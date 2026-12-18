package app.wayfinder

import app.wayfinder.keyboard.ThorKeyboardService
import app.wayfinder.lights.StickLights
import app.wayfinder.lights.LightSettings
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.PowerManager
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.app.NotificationCompat
import java.util.concurrent.ConcurrentHashMap

/** Screens back after a restart (maybeRestoreLayoutAtBoot): 1.5-beta3 step H0: a named constant, so the help text reads it (never typed). */
internal object BootRestore {
    /** How long after the service starts the screens are put back (AYN's boot launches settle first). */
    const val WAIT_MS = 20_000L
    /** A start later than this after boot is no fresh boot (a reinstall): nothing is put back. */
    const val WINDOW_MS = 5 * 60_000L
}

class ForegroundAppService : AccessibilityService() {

    companion object {
        private const val TAG = "ThorFgSvc"
        /** The AYN button's hold (no combos on it); 1.5-beta3 step H0: a named constant, so the help text reads it (never typed). */
        internal const val AYN_HOLD_MS = 600L
        private const val PRIMARY_DISPLAY = 0   // built-in main (top) screen
        /** GitHub #150: the one look at the screens' homes after the service connects ([seedLauncherFronts]). */
        private const val LAUNCHER_SEED_MS = 1_000L
        /** 1.5-beta3 (bottom_black M5): AYN's bottom-off is read at an AYN press at most this often (one root read). */
        private const val AYN_OFF_EVERY_MS = 2_000L

        // Per-display app tracking: displayId → packageName
        // ConcurrentHashMap: accessed from main thread (events) and background (swap logic)
        val displayApps = ConcurrentHashMap<Int, String>()

        @Volatile var isRunning = false
            private set

        @Volatile var availableDisplayIds = emptyList<Int>()
            private set
        /** 1.5-beta3 (D-18): the bottom screen, the Thor's own second screen ([SecondDisplay]); read with [availableDisplayIds],
         *  null with one screen or before the service runs. GitHub #153: the feature view, [screens]' `second`: null too while
         *  docked with the bottom dark (layout DOCKED). The Thor undocked: its bottom panel, as before. */
        @Volatile var bottomDisplayId: Int? = null
            private set
        /** GitHub #153: the device's own bottom panel, lit or not ([ScreenState.panelBottom]): only for what is physical (a
         *  black cover the user put up, the end of Both screens dark). Equal to [bottomDisplayId] with two screens. */
        @Volatile var panelBottomId: Int? = null
            private set
        /** GitHub #153: the screens now ([Screens], one source of truth), written by [refreshDisplays] only. */
        @Volatile var screens: ScreenState = ScreenState.NONE
            private set
        /** 1.5.1 (final review): [refreshDisplays] has read the screens once in this process ([screens] is no longer NONE's
         *  guess); its first read compares with the layout the last process saw instead. */
        @Volatile private var screensRead = false
        /** [screens] as Compose state, set on the main thread (refreshDisplays also runs on threads): a page that reads it is
         *  drawn again when a TV comes or goes, as [Dock.dockedForUi]. Null before the service read the screens ([Screens.now]). */
        private val screensState = androidx.compose.runtime.mutableStateOf<ScreenState?>(null)
        val screensForUi: ScreenState? get() = screensState.value
        /** GitHub #153: read the screens again (Dock read whether the dock leaves both panels lit). Any thread. */
        fun screensChanged() { instance?.let { s -> s.handler.post { s.refreshDisplays() } } }
        /** GitHub #153: where the user looks now ([mainScreen]); the top screen when the service doesn't run. Any thread. */
        fun mainScreenNow(): Int = instance?.mainScreen() ?: PRIMARY_DISPLAY
        /** 1.5.1 (device pass 2026-12-13, GitHub #156): the controller back onto the open panel's screen, when it takes the
         *  controller. ClusterTune's list opened on the panel after an Allow tapped on the other screen: that tap had moved the
         *  focus there, and B went to ClusterTune (it closed) while the list stayed open. Any thread. */
        fun panelFocusBack() {
            val s = instance ?: return
            s.handler.post {
                val d = QuickPanelWindow.displayId
                if (QuickPanelWindow.isOpen && QuickPanelWindow.takes && d != null) s.focusPanel(d, 0)
            }
        }

        @Volatile private var instance: ForegroundAppService? = null
        /** 1.5-beta3 (bottom_black): the process's uncaught-exception hook is in (once): a crash takes every black cover down
         *  first ([DisplayBlanker.removeEverywhere], on the covers' own thread), then goes on as before. */
        private var crashHookSet = false
        /** 1.5-beta3 (GitHub D#116): the game's screen for a page on [page] ([gameScreenFor]); no service: the same one. */
        fun gameScreen(page: Int): Int = instance?.gameScreenFor(page) ?: page

        /** Play a wipe transition when moving apps between screens. */
        var animateMoves: Boolean
            get() = AppSettings.animateMoves
            set(v) = AppSettings.setAnimateMovesOn(v)

        /**
         * Trigger the same swap/send path as the long-press gesture (Shizuku,
         * verification, retries included). Returns false if the service isn't
         * connected, or a swap runs and another already waits for it (b18g: one is kept).
         */
        fun requestSwap(): Boolean = instance?.startSwapInBackground() ?: false

        /** Round 8 — an "Open…" combo: an app (on its screen: [OpenTargets.opensOnTop]), an app pair, or a Wayfinder page.
         *  Every Wayfinder launch of an app comes here: "Open…" combos, the quick panel's app tiles, the media card's Open. */
        fun open(arg: String?): Boolean {
            val svc = instance ?: return false
            if (!OpenTargets.valid(arg)) return false
            if (TourPractice.intercept(ThorAction.OPEN)) return true
            val a = arg!!
            return when {
                OpenTargets.isApp(a) -> {
                    val pkg = OpenTargets.appPkg(a)
                    if (svc.packageManager.getLaunchIntentForPackage(pkg) == null) {
                        Overlays.pill("That app isn't installed any more", CueOrigin.Press(ButtonNames.handSrc)); return false }
                    // 1.3.2 (GitHub #42): on a chosen screen, or the controller's. b18p (GitHub #107): the app's own "Opens on"
                    // counts too — this launch holds the move gate, so the window-event routing (maybeRoute) can't fix it after
                    val second = svc.secondDisplayId()
                    // GitHub #153: with one screen or on a TV, the screen the user sees (a TV with its own content), never
                    // the hidden display 0. Two screens: the top screen, as before
                    val main = if (screens.layout == ScreenLayout.TWO) PRIMARY_DISPLAY else svc.mainScreen()
                    val shown = displayApps.entries.firstOrNull { it.value == pkg }?.key
                    val route = AppConfigStore.get(pkg).route
                    val top = OpenTargets.opensOnTop(a, route, second != null,
                        shownOnTop = shown?.let { it == PRIMARY_DISPLAY },
                        controllerOnTop = { svc.controllerDisplay() == PRIMARY_DISPLAY },
                        // another app's second screen there (its own doesn't count): it would open hidden under it
                        covered = { t -> (if (t) main else second)?.let { svc.presentationOwner(it) }?.let { it != pkg } == true })
                    if (BuildConfig.DEBUG) Log.d(TAG, "Open $pkg: ${if (top) "top" else "bottom"} (route $route, shown on $shown)")
                    val d = if (top) main else second
                    // already there, on a screen Wayfinder darkened: openLayout leaves the app alone (no wake) — wake the screen
                    svc.openLayout(if (top) pkg else null, if (top) null else pkg, "open", topOn = main).also { ok ->
                        if (ok && d != null && d == shown && svc.blanker?.isBlanked(d) == true) svc.handler.post { svc.blanker?.wake(d, ScreenLog.Why.APP_OPENED) }
                        // dfix (SCR-144): already there under "Your combos" (openLayout leaves it alone): the sheet steps aside too
                        if (ok && d != null && d == shown) MainActivity.sheetAside(d) }
                }
                a.startsWith("pair:") -> Layouts.pairs.firstOrNull { it.id == a.removePrefix("pair:").toLongOrNull() }
                    ?.let { openPair(it) } ?: run { Overlays.pill("That app pair was deleted", CueOrigin.Press(ButtonNames.handSrc)); false }
                else -> { svc.handler.post { svc.openHubPage(a.removePrefix("page:")) }; true }   // takes the controller along
            }
        }

        /** "Stay awake" on? For the switches. */
        fun isSecondKeptAwake(): Boolean = instance?.stayAwake?.isHeld == true

        /** Route every button press to [cb] (and swallow it) until [stopCapture]. dev build 17 (theme G): connected
         *  controllers' D-pads come too meanwhile ([updatePadWatch]). */
        fun startCapture(cb: (ThorButton, Boolean) -> Unit): Boolean {
            val s = instance ?: return false
            val e = s.buttonEngine ?: return false
            e.capture = cb; s.updatePadWatch(); return true
        }
        /** 1.5-beta4 (fix round, pass B "Home cancels" leak): ends [owner]'s capture only, never another page's (null: nothing).
         *  Before, any page's teardown ended whatever capture ran: Your combos' capture card, gone or redrawn without capturing,
         *  ended Game controls' listening under it, and the Home that should only cancel it went home. */
        fun stopCapture(owner: ((ThorButton, Boolean) -> Unit)?) {
            instance?.let { s ->
                val e = s.buttonEngine ?: return
                if (!CaptureRules.stops(owner != null, owner != null && e.capture === owner)) return
                e.capture = null; s.updatePadWatch()
            }
        }
        /** 1.5-beta4 (fix round): the capture running now (a page keeps it to end only its own: [stopCapture]). */
        fun currentCapture(): ((ThorButton, Boolean) -> Unit)? = instance?.buttonEngine?.capture
        /** 1.5-beta4 (fix round): a listen that said "Home cancels" ran out: a Home within [ms] is still that cancel, swallowed
         *  ([GameKeys.homeSwallowed], [ButtonEngine.onKey]). Main thread. */
        fun guardHome(ms: Long) { instance?.buttonEngine?.homeGuardUntil = android.os.SystemClock.uptimeMillis() + ms }
        /** b3zc (O-Y2-1): whose the engine's capture is now: [cb]'s (true), nobody's (null: none, or no service), another's (false). */
        fun captureOwner(cb: (ThorButton, Boolean) -> Unit): Boolean? = instance?.buttonEngine?.capture?.let { it === cb }

        /** Apply the controller-lock settings now (with the on-screen cue). b19: the user's choice (Hub › Which screen), so the
         *  Hub's lend ends ([lockChosen]). */
        fun reapplyFocusLock() { instance?.let { s -> s.handler.post { s.whichScreenPicked() } } }
        /** b19 (R5): the see-through task that closed Recents ([TrampolineActivity]) is gone; a moment later (its screen's focus
         *  settling on the app under it) the controller goes with B's app ([afterRecentsCloser]). */
        fun recentsCloserDone() { instance?.let { s -> s.handler.postDelayed({ s.afterRecentsCloser() }, 300) } }

        /** Re-apply the top app's 2nd-screen policy (after the user edits it). */
        fun quickPanelClosed() { instance?.let { it.handler.post { it.onQuickPanelClosed() } } }
        /** "Game controls" closed (Back to game): the controller goes back to the game. */
        /** 1.4 (Reddit): a finger is on the top or the bottom screen now (gyro "While touching a screen"). */
        fun fingerOnAScreen(): Boolean = instance?.let { it.topSlots.isNotEmpty() || it.mtActive.isNotEmpty() } ?: false
        fun gameControlsClosed() { instance?.let { it.handler.post { it.onGameControlsClosed() } } }
        /** The apps on the two screens now (not Wayfinder, not launchers) — the switch chip. */
        fun screenGames(): List<String> = instance?.screenGamesNow().orEmpty()
        fun screenMode(): Int = instance?.currentScreenMode() ?: 0
        /** The screen the controller works right now (null: service not running). */
        fun controllerScreen(): Int? = instance?.controllerDisplay()
        /** b3za (Z3-F3, Z4-F1): the real focused screen read again (off the main thread): a page that needs the controller's
         *  screen right (Test it) came in front by a start that moved no finger, and the model could still name the other one. */
        fun readControllerScreen() { instance?.let { s -> s.handler.post { s.syncFocusModel() } } }
        /** b3zf (LOCK): a finger came down on a Wayfinder window that takes keys (the Hub, "Your combos") on screen [d]: Android
         *  moved its focus there, as for any touch. The raw touch reader sees only the panels' own fingers; a touch injected
         *  by another app or a tool (`input tap`) reached the window and moved the focus, and the model kept the other screen:
         *  "Your combos" said "Top screen" with the pad on it. Any thread. */
        fun windowTouched(d: Int) { instance?.touchFocus(d) }
        fun setScreenMode(mode: Int) { instance?.let { it.handler.post { it.applyScreenMode(mode) } } }
        /** QA2: bring a dark bottom screen back, whatever made it dark (Help → Fix). */
        fun repairBottomScreen() {
            val s = instance ?: return
            // GitHub #153: with one screen or docked dark there is no bottom screen to bring back (AYN's dock cover stays): said
            when (screens.layout) {
                ScreenLayout.TWO -> s.repairBottom()
                ScreenLayout.ONE -> s.refuse(ScreenWords.ONE_BOTTOM)
                ScreenLayout.DOCKED -> s.refuse(if (screens.panelBottom != null) ScreenWords.DOCKED_BOTTOM else ScreenWords.ONE_BOTTOM)
            }
        }
        /** Docked ([Dock]): the second screen, when docking left it lit, gets Wayfinder's blank. True if done. Main thread
         *  (the blank is then made at once): a blank that failed is not Dock's, so the next re-check tries again. */
        fun blankForDock(displayId: Int): Boolean {
            val b = instance?.blanker ?: return false
            if (b.isBlanked(displayId)) return false
            // 1.5-beta3 (bottom_black M2): the cover is made on its own thread now: waited for (a failed one is not Dock's)
            return b.blankAndWait(displayId, 300, ScreenLog.Why.DOCK)
        }
        fun wakeFromDock(displayId: Int) { instance?.blanker?.let { if (it.isBlanked(displayId)) it.wake(displayId, ScreenLog.Why.DOCK) } }

        fun later(ms: Long, block: () -> Unit) { instance?.handler?.postDelayed(block, ms) ?: block() }

        /** Build 18 (GitHub #71): a screenshot of [t] — the quick panel's tile, which asks (the combo takes Screens' choice). */
        fun screenshot(t: ShotTarget) { instance?.let { s -> s.handler.post { s.takeScreenshot(t) } } }
        /** A second (bottom) screen is there now. */
        fun hasSecondScreen(): Boolean = instance?.secondDisplayId() != null

        fun reapplyFps() { instance?.let { it.handler.post { it.applyFps() } } }
        /** 1.5-beta3 (step P): a card or readout that shows the frame rate came or went on the panel: count again. */
        fun panelFpsChanged() { instance?.let { s -> s.handler.post { s.panelFpsWatch() } } }
        /** The pad profile of the app with the controller, again (a setting it depends on changed). */
        fun reapplyPadProfile() { PadLayerCtl.forgetProfile() }

        fun reapplyPolicy() { instance?.let { it.reapplyTopAppPolicy(); it.handler.post { it.applyPerf() } } }

        /** The screen with [pkg]'s focused editable field (for the keyboard), or null. */
        fun editorDisplay(pkg: String): Int? {
            val s = instance ?: return null
            return runCatching {
                val all = s.windowsNow() ?: return@runCatching null
                (0 until all.size()).firstNotNullOfOrNull { i ->
                    all.keyAt(i).takeIf {
                        all.valueAt(i).any { w ->
                            val root = w.root
                            root != null && root.packageName == pkg &&
                                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true
                        }
                    }
                }
            }.getOrNull()
        }

        /** 1.5.1 (GitHub #169): where [pkg]'s focused text box is on screen [display] (that screen's pixels), for the half-screen
         *  keys' half ([app.wayfinder.keyboard.KeyboardRules.keysArea]); null when accessibility shows none there (a game that
         *  draws its own box). The same walk as [editorDisplay], that screen's windows only, never a keyboard window nor an
         *  accessibility overlay (Wayfinder's own: no getRoot on them). getRoot waits on the app in front (the #159 stalls):
         *  never on the main thread, [editorBoundsLater] reads it. */
        private fun editorBounds(s: ForegroundAppService, pkg: String, display: Int): android.graphics.Rect? =
            runCatching {
                val wins = s.windowsNow()?.get(display) ?: return@runCatching null
                wins.firstNotNullOfOrNull { w ->
                    if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD || w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return@firstNotNullOfOrNull null
                    val root = w.root
                    if (root == null || root.packageName != pkg) null
                    else root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
                        ?.let { n -> android.graphics.Rect().also { n.getBoundsInScreen(it) } }
                }
            }.getOrNull()

        /** 1.5.1 (GitHub #169, review): [editorBounds] read on [editorReads], off the main thread (a slow app in front stalled the
         *  pad tick and the keys there); [done] on the main thread with the box (null: none). False: no service, or the read
         *  couldn't start ([done] never runs: the keys keep the lower half). Main thread. */
        fun editorBoundsLater(pkg: String, display: Int, done: (android.graphics.Rect?) -> Unit): Boolean {
            val s = instance ?: return false
            return try {
                s.editorReads.execute {
                    val t0 = android.os.SystemClock.uptimeMillis()
                    val r = editorBounds(s, pkg, display)
                    val ms = android.os.SystemClock.uptimeMillis() - t0
                    if (ms >= 500) Log.i(TAG, "editor read slow: $ms ms")
                    s.handler.post { done(r) }
                }
                true
            } catch (e: java.util.concurrent.RejectedExecutionException) { false }
        }

        /** Open a game's companion on the bottom screen now. 1.5-beta3 dfix (GSL-040): asked from a Wayfinder page ("Open it
         *  now", [takes]), it takes the controller as the Hub does ([CompanionActivity.EXTRA_TAKES]); the automatic one beside
         *  a game and the in-game guide's "Full page" never do (the game keeps it). */
        fun openCompanionNow(pkg: String, takes: Boolean = false): Boolean {
            val s = instance ?: return false
            // GitHub #153: one screen or on a TV, on the screen the user sees (it did nothing, and said nothing)
            val d = s.secondDisplayId() ?: run { s.openCompanion(pkg, s.mainScreen(), takes = takes); return true }
            // under a dual-screen game's second screen it would be invisible → the top screen (1.1)
            s.openCompanion(pkg, if (s.coveredByPresentation(d)) PRIMARY_DISPLAY else d, takes = takes); return true
        }

        /** b19 (MORE-D21): Hints & pop-ups' Show it: [which] hint as it will appear, on screen [display] (the Hub's), for its own
         *  few seconds ([postPreview]). False: the service isn't running (nothing can show). */
        fun showPreview(which: HintPreview, display: Int): Boolean {
            val s = instance ?: return false
            s.handler.post { s.postPreview(which, display) }; return true
        }
        /** …and down at once (the page left, Wayfinder stopped): only the preview, never a real list. Through the same queue as
         *  [showPreview], so a preview asked just before can't come up after it. */
        fun hidePreview() { instance?.let { s -> s.handler.post { Overlays.release(Held.PREVIEW) } } }

        /** Open a saved pair. GitHub #153: only with two screens (one screen, a TV: says why; every way to a pair comes here:
         *  the Hub, the panel's popup and widget, an "Open…" combo). */
        fun openPair(p: AppPair): Boolean {
            val s = instance ?: return false
            if (screens.layout != ScreenLayout.TWO) { s.refuse(ScreenWords.PAIRS); return true }
            return s.openLayout(p.top, p.bottom, "pair")
        }

        /** What's on the top / bottom screens right now (null = home or nothing). */
        fun currentLayout(): Pair<String?, String?> {
            val s = instance ?: return null to null
            return displayApps[PRIMARY_DISPLAY] to s.secondDisplayId()?.let { displayApps[it] }
        }

        /** Test hook (debug builds only): drive the Recents controls without a physical pad. */
        fun testRecents(cmd: String) {
            if (!BuildConfig.DEBUG) return
            val s = instance ?: return
            s.handler.post {
                when (cmd) {
                    "left" -> s.recentsBrowse(-1); "right" -> s.recentsBrowse(1)
                    "open" -> s.recentsGesture(0.50f, 0.48f, 0.50f, 0.48f, 40)
                    "close" -> s.recentsGesture(0.50f, 0.50f, 0.50f, 0.04f, 160)
                }
            }
        }

        /** The Hub is on screen [displayId] / left: it takes the controller, then gives it back. */
        /** b3za (Z3-F2): [landed] = the same window moved to [displayId] while in front (MainActivity's layout saw it). */
        fun hubShown(displayId: Int, token: Int, landed: Boolean = false) { instance?.let { s -> s.handler.post { s.onHubShown(displayId, token, landed) } } }
        /** b19 fix (H1a, review): a page was asked of a Wayfinder window in front on [displayId] (no new onResume, no
         *  [hubShown]): Keyboard & mouse covering it closes ([deckOffWindow]), as for a window that comes up. */
        fun windowAsked(displayId: Int) { instance?.let { s -> s.handler.post { s.deckOffWindow(displayId) } } }
        /** Only the Hub that took it gives it back ([token]): a relocating Hub's old copy stops AFTER the new one took it. */
        fun hubHidden(token: Int) { instance?.let { s -> s.handler.post { s.onHubHidden(token) } } }
        /** Device pass (d3 N2): the window [token] on [displayId] that showed Game controls is the Hub now (a Hub page was asked
         *  of it — the quick panel's compass, a tile, an "Open Wayfinder" combo). */
        fun gameControlsToHub(displayId: Int, token: Int) { instance?.let { s -> s.handler.post { s.onGameControlsToHub(displayId, token) } } }
        /** Device pass (d3 N2): the Hub's window [token] shows Game controls from now (Home + X over a game asked it for it). */
        fun hubToGameControls(token: Int) { instance?.let { s -> s.handler.post { s.onHubToGameControls(token) } } }
        /** Build 18 review (E1): B on "Your combos" — the controller back to the Hub on [displayId], no lock written. */
        fun controllerToHub(displayId: Int) { instance?.let { s -> s.handler.post { s.giveHubTheController(displayId) } } }
        /** Keyboard & mouse (the deck) is on screen — it uses the virtual mouse too. */
        fun keyboardDeckShowing(): Boolean? = instance?.inputDeck?.isShowing
        /** Performance / fan / refresh rate changed: apply them — and ONLY them (re-running the
         *  bottom-screen policy blanked the screen the quick panel was open on — review 2026-09-25). */
        fun reapplyPerf() { instance?.let { s -> s.handler.post { s.applyPerf() } } }
        /** Re-apply the stick lights for the app that has the controller (after an edit). */
        fun reapplyLights() { instance?.let { s -> s.handler.post { s.applyLights(force = true) } } }
        /** The "Do not disturb while playing" switch changed: apply it now. */
        fun reapplyDnd() { instance?.let { s -> s.handler.post { s.applyDnd() } } }
        /** The running game changed: its own performance / fan / Hz / lights (or back to the app's). b18g (WI-6, g1 gn16): and
         *  Game controls opened before its game was known switches to it ([controlsGameFound]). */
        fun gameChanged() { instance?.let { s -> s.handler.post { s.applyPerf(); s.applyLights(force = true); s.controlsGameFound() } } }
        /** The app the quick panel was opened over (for "Now playing" and "Keep for this game"). b19 (V02): its rule is
         *  [appOn]'s, which an "Open Wayfinder" combo reads too. */
        fun panelApp(): String? = instance?.let { s -> s.appOn(s.panelReturnTo ?: PRIMARY_DISPLAY) }
        /** 1.5.1 (final review): [panelApp] with the screen it is on, for the "Close this app" tile: read once per panel
         *  opening ([PanelShortcuts.startPanel]); the tile's name and its close use this one target. */
        fun panelTarget(): Pair<Int, String>? = instance?.let { s -> s.appAndScreenOn(s.panelReturnTo ?: PRIMARY_DISPLAY) }
        /** 1.5.1 (final review): the "Close this app" tile's close: exactly the [target] the tile named ([closeCurrentApp]). */
        fun closePanelApp(target: Pair<Int, String>) { instance?.let { s -> s.handler.post { s.closeCurrentApp(target = target) } } }
        /** 1.5.1 (GitHub D165): the "Power off" tile's second press ([powerOffNow]). */
        fun powerOff() { instance?.powerOffNow() }
        /** 1.5-beta3 (panel rework): the Hub's "Arrange on the panel" / "Show me how": the panel starts so
         *  ([QuickPanelWindow.ask]: now when open, else at the next opening), then opens if it is closed. */
        fun openQuickPanel(start: PanelStart) {
            instance?.let { s -> s.handler.post {
                QuickPanelWindow.ask(start)
                if (!QuickPanelWindow.isOpen && !s.panelOpening) s.toggleQuickPanel()
            } }
        }
        /** b19 (V02): the screen that had the controller as the quick panel opened (null: no panel). Main thread. */
        fun panelBack(): Int? = instance?.panelReturnTo
        /** b19 (V02): a page the quick panel or an "Open Wayfinder" combo opened over an app was left by B ([BackToApp]): the
         *  controller goes back to that app's screen [screen]. */
        fun backToApp(screen: Int) { instance?.let { s -> s.handler.post { s.onBackToApp(screen) } } }

        /** The bottom-screen keyboard host (needs this service's overlay rights). */
        fun keyboardOverlay(): app.wayfinder.keyboard.KeyboardOverlay? = instance?.keyboardOverlay

        /** The display that has key/controller focus, as far as we know (null = service off). */
        fun focusedDisplay(): Int? = instance?.focusedDisplayId()

        /** 1.5-beta4 (T1): an app's window on display [d] is its focused one, as accessibility reads it (false: none, or the
         *  service off). The keyboard asks it only for a TV the focus model is on ([app.wayfinder.keyboard.KeyboardRules.fieldScreen]). */
        fun focusedAppOn(d: Int): Boolean = instance?.focusedAppOnDisplay(d) == true
        /** 1.5-beta4 (fix round, K2): accessibility lists windows for display [d] at all (a simulated display, the fake dock's,
         *  gets none: nothing there can be read). Unknown (the service off, an error): true, the old path. */
        fun a11yLists(d: Int): Boolean = instance?.let { s -> runCatching { s.windowsNow()?.let { it.indexOfKey(d) >= 0 } ?: true }.getOrDefault(true) } ?: true
        /** 1.5-beta4 (T3): an app's window is on display [d] ([appWindowOn]: a TV with its own content; none = it mirrors the top
         *  screen). False with the service off. The keyboard asks it only with a TV and a field on the top screen. */
        fun ownAppsOn(d: Int): Boolean = instance?.appWindowOn(d) == true

        /**
         * Single execution path for every action, whether triggered by the UI,
         * a gesture, or a button chord. Returns false if the service isn't
         * connected or the action isn't wired yet. dev build 17 (theme G): [src] = the controller whose press it is (as its
         * presses count; 0 the Thor) — only Back reads it: on THAT controller's pad.
         */
        fun perform(action: ThorAction, src: Int = 0): Boolean {
            val svc = instance ?: return false
            // The tour's "try it" steps: ticked, not carried out — practising "move the app"
            // must not move the tour away (or send the controller off it)
            if (TourPractice.intercept(action)) return true
            // GitHub #153: the one door of the two-screen actions ([ScreenGate]); two screens: every action as before
            val layout = screens.layout
            // GitHub #153: the device's own bottom panel (words that never name one where there is none) and a TV plugged in
            val act = when (val v = ScreenGate.verdict(action, layout,
                    mainIsTv = layout == ScreenLayout.DOCKED && svc.mainScreen() != PRIMARY_DISPLAY,
                    panel = screens.panelBottom != null, tv = screens.tvs.isNotEmpty(),
                    // b3zc (review): what is dark already, so the combo that turned it off turns it back on beside a TV
                    topDark = svc.currentScreenMode() == 2, bothDark = svc.bothDark)) {
                ScreenGate.Verdict.Go -> action
                is ScreenGate.Verdict.Redirect -> v.to
                is ScreenGate.Verdict.Refuse -> { svc.refuse(v.words); return true }
            }
            return when (act) {
                ThorAction.SWAP_OR_SEND -> svc.startSwapInBackground()
                ThorAction.CLEAR_BACKGROUND -> svc.startClearInBackground()
                ThorAction.CLOSE_APP -> { svc.handler.post { svc.closeCurrentApp() }; true }
                // b19: asked while a move runs, it waits for the move ([askRecents])
                ThorAction.RECENTS -> { svc.handler.post { svc.askRecents() }; true }
                // 1.4 (GitHub #43): on the controller copy when the input layer runs — the game's own Back. dev build 17 (theme
                // G): a connected controller's on its own pad
                ThorAction.BACK -> { svc.handler.post { if (svc.buttonEngine?.pressBackOnPad(src) != true) svc.performGlobalAction(GLOBAL_ACTION_BACK) }; true }
                ThorAction.TOGGLE_SECOND_SCREEN -> svc.toggleSecondScreen()
                // build 18 (GitHub #91, #83, #81)
                ThorAction.TOGGLE_TOP_SCREEN -> svc.toggleTopScreen()
                ThorAction.BOTH_DARK -> svc.toggleBothDark()             // 1.5-beta3 (GitHub D#146)
                ThorAction.WAYFINDER_OFF -> { svc.handler.post { svc.turnOff() }; true }
                ThorAction.NOTHING -> true
                ThorAction.TOGGLE_KEEP_AWAKE -> svc.toggleKeepAwakeSecond()
                ThorAction.SLEEP -> { svc.sleepNow(); true }
                ThorAction.AYN_MOUSE -> { svc.toggleAynMouse(); true }
                // 1.5-beta4 (item 8, GitHub #155, D#111): Wayfinder's own Mouse mode, any controller; the same action ends it
                ThorAction.MOUSE -> { svc.handler.post { svc.toggleMouseMode(src) }; true }
                // 1.5-beta2 (Q1, GitHub D#127): a short Mode for the game on [src]'s own pad (the Thor's copy, a controller's)
                ThorAction.GUIDE_BUTTON -> { svc.handler.post { svc.guideButton(src) }; true }
                // 1.5-beta3 (GitHub D#135): the background player, as the quick panel's Media card does it
                // D-21: and says "Nothing playing" when no player was there to reach
                ThorAction.MEDIA_PLAY_PAUSE -> { svc.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, src); true }
                ThorAction.MEDIA_NEXT -> { svc.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, src); true }
                ThorAction.MEDIA_PREVIOUS -> { svc.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, src); true }
                ThorAction.GYRO_TOGGLE -> { svc.handler.post { svc.toggleGyro() }; true }
                ThorAction.GUIDE -> { svc.handler.post { svc.openGuide() }; true }
                ThorAction.FOCUS_LOCK_TOGGLE -> { svc.handler.post { svc.toggleFocusLock() }; true }
                ThorAction.SCREENSHOT -> { svc.handler.post { svc.takeScreenshot() }; true }
                ThorAction.KEYBOARD -> { svc.handler.post { svc.toggleInputDeck() }; true }
                // 1.5.1 (kb, GitHub #160): Wayfinder Keyboard's keys for the box in use; the same combo hides them
                ThorAction.SHOW_KEYBOARD -> { svc.handler.post { svc.showKeyboardByCombo() }; true }
                ThorAction.BRIGHTER -> { svc.stepBrightness(+1); true }
                ThorAction.DIMMER -> { svc.stepBrightness(-1); true }
                ThorAction.TOP_BRIGHTER -> { svc.stepBrightness(+1, PRIMARY_DISPLAY); true }
                ThorAction.TOP_DIMMER -> { svc.stepBrightness(-1, PRIMARY_DISPLAY); true }
                ThorAction.BOTTOM_BRIGHTER -> svc.secondDisplayId()?.let { svc.stepBrightness(+1, it); true } ?: false
                ThorAction.BOTTOM_DIMMER -> svc.secondDisplayId()?.let { svc.stepBrightness(-1, it); true } ?: false
                ThorAction.LOUDER -> { svc.stepVolume(+1, null); true }
                ThorAction.QUIETER -> { svc.stepVolume(-1, null); true }
                ThorAction.TOP_LOUDER -> { svc.stepVolume(+1, true); true }
                ThorAction.TOP_QUIETER -> { svc.stepVolume(-1, true); true }
                ThorAction.BOTTOM_LOUDER -> { svc.stepVolume(+1, false); true }
                ThorAction.BOTTOM_QUIETER -> { svc.stepVolume(-1, false); true }
                ThorAction.HOME_TOP -> { svc.homeOn(top = true, bottom = false); true }
                ThorAction.HOME_BOTTOM -> if (svc.secondDisplayId() == null) false else { svc.homeOn(top = false, bottom = true); true }
                ThorAction.HOME_BOTH -> { svc.homeOn(top = true, bottom = true); true }
                // 1.4
                ThorAction.RECORD_SCREEN -> { ScreenRecorder.toggle(byCombo = true); true }   // 1.5-beta3 (F20): either recording; b3za: its pill names the combo
                ThorAction.CLOSE_OTHER -> if (svc.secondDisplayId() == null) false else { svc.handler.post { svc.closeCurrentApp(other = true) }; true }
                ThorAction.AYN_DRAWER -> { svc.openAynDrawer(); true }
                ThorAction.HOME_HERE -> { svc.handler.post { svc.buttonHost.nativePress(ThorButton.HOME) }; true }
                ThorAction.SWIPE_UP -> { svc.swipe(0, -1); true }
                ThorAction.SWIPE_DOWN -> { svc.swipe(0, 1); true }
                ThorAction.SWIPE_LEFT -> { svc.swipe(-1, 0); true }
                ThorAction.SWIPE_RIGHT -> { svc.swipe(1, 0); true }
                ThorAction.QUICK_MENU -> { svc.handler.post { svc.toggleQuickPanel() }; true }
                ThorAction.FPS_COUNTER -> { svc.handler.post { AppSettings.setFpsCounterOn(!AppSettings.fpsCounter); svc.applyFps() }; true }
                ThorAction.GAME_CONTROLS -> { svc.handler.post { svc.openGameControls() }; true }
                // b19 (H1a): [src] — the controller that sends (one that is its own player keeps the game: Keyboard & mouse says so)
                ThorAction.FOCUS_SWITCH_UP -> { svc.handler.post { svc.focusAction(top = true, src = src) }; true }
                ThorAction.FOCUS_SWITCH_DOWN -> {
                    if (svc.secondDisplayId() == null) return false
                    svc.handler.post { svc.focusAction(top = false, src = src) }; true
                }
                else -> { Log.d(TAG, "perform($action): not yet implemented"); false }
            }
        }
    }

    // All button handling (Back taps/hold, chords…) runs through the user's bindings.
    private var buttonEngine: ButtonEngine? = null
    /** One move / swap / layout / route at a time — claimed atomically by whoever starts one, and every one ends with
     *  [endMove]. b18g (GitHub #99): a swap asked for while one runs waits for it ([MoveGate]). */
    private val moveGate = MoveGate()
    private val swapInProgress get() = moveGate.busy
    @Volatile private var clearInProgress = false
    private val handler = Handler(Looper.getMainLooper())
    private var overlayAnimator: OverlayAnimator? = null
    private var blanker: DisplayBlanker? = null

    // ── Auto-off idle timer ───────────────────────────────────────────
    private val idleCheckMs = 2000L
    // True only while the SECOND screen is blanked BY the idle timer (so we never
    // auto-wake a screen the user blanked manually, and know when to auto-wake).
    @Volatile private var idleBlanked = false
    /** 1.4: "Always bottom" and the bottom went dark — the controller is on top until it wakes. */
    @Volatile private var darkLockedBottom = false
    /** 1.5-beta4 (R10, O-V1-2): the top went dark and Wayfinder moved the controller (and a "Stays where you send it" lock)
     *  to the bottom: what it changed, until the top wakes ([topWoke]). Main thread. */
    @Volatile private var darkTopMove: ControllerScreen.DarkTopMove? = null
    private fun lockNow() = ControllerScreen.LockNow(AppSettings.focusLockEnabled, AppSettings.focusLockTop, AppSettings.focusSticky)
    /** 1.5-beta4 (R10, H18 b): the top lit again after [m]: the controller and the lock back to it when Wayfinder
     *  moved them and nothing changed since ([ControllerScreen.topWokeBack]). Quiet (no pill: the user turned the top on).
     *  Main thread, 150 ms after the wake (as the dark side waits). Review (batch 1): never under a page that has the
     *  controller ([pageHoldsController]): it stays with the page, as in beta3. */
    private fun topWoke(m: ControllerScreen.DarkTopMove) {
        val b = blanker ?: return
        val second = secondDisplayId()
        if (b.isBlanked(PRIMARY_DISPLAY)) return   // dark again meanwhile
        val back = ControllerScreen.topWokeBack(m, lockNow(), userSendGen, ctlOnBottom = second != null && controllerDisplay() == second,
            bottomLit = second != null && !b.isBlanked(second), pageHolds = pageHoldsController())
        Log.i(TAG, "top screen lit again: ${back.name.lowercase()}")
        when (back) {
            ControllerScreen.TopWokeBack.NOTHING -> {}
            ControllerScreen.TopWokeBack.LOCK -> { AppSettings.setFocusLock(m.before.on, top = m.before.top); applyFocusLock(announce = false) }
            ControllerScreen.TopWokeBack.LOCK_AND_CONTROLLER -> {
                AppSettings.setFocusLock(m.before.on, top = m.before.top); applyFocusLock(announce = false)
                switchControllerFocus(PRIMARY_DISPLAY)
            }
            ControllerScreen.TopWokeBack.CONTROLLER -> switchControllerFocus(PRIMARY_DISPLAY)
        }
    }
    /** Review (batch 1, R10): one of Wayfinder's pages has the controller now: the quick panel (open or opening), the Hub,
     *  Game controls, or the deck holding it. A move made for the screens (the top's wake) leaves it there. Main thread. */
    private fun pageHoldsController(): Boolean = QuickPanelWindow.isOpen || panelOpening || hubOn != null ||
        MainActivity.gameControls != null || app.wayfinder.deck.DeckHold.held
    /** 1.5-beta4 (review of Batch 3): Mouse mode pauses while one of Wayfinder's windows HAS the controller
     *  ([MouseModeRules.wayfinderHas]), not while the Hub is only open on the other screen ([pageHoldsController] counts that,
     *  for the top screen's wake). [noApp]: the tick read Wayfinder's window on the controller's screen ([tickTop]'s screen).
     *  Main thread (the tick). */
    private fun mouseWayfinderHas(noApp: Boolean): Boolean = MouseModeRules.wayfinderHas(noApp, QuickPanelWindow.isOpen || panelOpening,
        app.wayfinder.deck.DeckHold.held, hubOn, tickTop?.first)
    /** 1.4: the app on the second screen and when it came (the auto-off timer counts from it). */
    private var idleApp: String? = null
    private var idleAppAt = 0L
    private val idleWatcher = object : Runnable {
        override fun run() {
            try { checkIdle() } catch (e: Exception) { Log.w(TAG, "idle check: ${e.message}") }
            finally { handler.postDelayed(this, idleCheckMs) }
        }
    }

    /** The bottom screen: the Thor's own second screen, never a TV listed before it (1.5-beta3, D-18: it was the first display
     *  that isn't the top one). [refreshDisplays] works it out with the list ([Screens]). GitHub #153: the feature view, null
     *  with one screen and while docked with the bottom dark; the physical panel is [panelBottomId]. */
    private fun secondDisplayId(): Int? = bottomDisplayId

    /** GitHub #153: where the user looks, read at the moment of use, never stored ([ScreenRules.mainScreen]): docked, the TV that
     *  shows its own content (an app's window is there: a Hub, a game or a launcher on the TV; our overlays are no apps), the
     *  one [ctl] is on first; else the top screen (which a mirroring TV shows). [ctl] is Android's focus, not
     *  [controllerDisplay]: the lock's screen may one day be worked out from this. Any thread. */
    private fun mainScreen(ctl: Int = focusedDisplayId()): Int = ScreenRules.mainScreen(screens, ctl, PRIMARY_DISPLAY) { appWindowOn(it) }

    /** GitHub #153: the screens whose apps count ([ScreenRules.appScreens]): the top, the bottom, and the TV when it shows its
     *  own content. Two screens: the top and the bottom, as before. */
    private fun appScreens(): List<Int> = ScreenRules.appScreens(screens, PRIMARY_DISPLAY, mainScreen())

    /** GitHub #153: a two-screen action refused with one screen or on a TV ([ScreenGate], an app pair): said where the user
     *  looks, never a silent nothing. Any thread. */
    private fun refuse(words: String) {
        Log.d(TAG, "screens: layout ${screens.layout}, refused: $words")
        Overlays.pill(words, CueOrigin.Screen(mainScreen()))
    }

    /** 1.5.1 (kb, GitHub #160): the "Show the keyboard" combo: the keys up = they close; else they open for the text box in
     *  use. Wayfinder Keyboard not the keyboard in use (its service runs only then), or no box: a pill says so, nothing else
     *  changes. Main thread. */
    private fun showKeyboardByCombo() {
        val ime = app.wayfinder.keyboard.ThorKeyboardService.instance
        when (app.wayfinder.keyboard.KeyboardRules.comboAsk(service = ime != null, visible = ime?.keysUp() == true, box = ime?.hasBox() == true)) {
            app.wayfinder.keyboard.KeyboardRules.ComboAsk.CLOSE -> ime?.close()
            app.wayfinder.keyboard.KeyboardRules.ComboAsk.SHOW -> ime?.showByCombo()
            app.wayfinder.keyboard.KeyboardRules.ComboAsk.NOT_IN_USE ->
                refuse(app.wayfinder.keyboard.KeyboardWords.notInUse(Nav.place(HubPage.KEYBOARD, inWayfinder = true)))
            app.wayfinder.keyboard.KeyboardRules.ComboAsk.NO_BOX -> refuse(app.wayfinder.keyboard.KeyboardWords.NO_BOX)
        }
    }

    /** Where Wayfinder's own window opens (Screens › Where Wayfinder opens): two screens, the top or the bottom one as chosen
     *  (as before); GitHub #153: one screen or on a TV, the screen the user sees ([mainScreen]), never the hidden display 0
     *  nor a dark bottom screen. Game controls, a Hub page, Games. */
    private fun hubScreenNow(): Int =
        if (screens.layout != ScreenLayout.TWO) mainScreen()
        else if (AppSettings.hubOnTop) PRIMARY_DISPLAY else secondDisplayId() ?: PRIMARY_DISPLAY

    // ── On-the-fly blank: 3-finger TAP or SWIPE on the bottom screen ─────
    // Raw evdev, multi-touch protocol B: ABS_MT_SLOT (47) selects a slot,
    // ABS_MT_TRACKING_ID (57) = -1 lifts that slot's finger / ≥0 starts one,
    // ABS_MT_POSITION_X/Y (53/54) move it, SYN_REPORT closes a consistent frame.
    // A "session" runs from the first finger down to the last finger up; we judge
    // it when it ENDS, from the peak finger count, duration, and the fingers'
    // average displacement.
    // Kernel subtlety: evdev DROPS an ABS event whose value is unchanged for that
    // slot. So "no position event" means "didn't move" — a new contact may report
    // no coordinates at all (same spot as that slot's last touch). We therefore
    // mirror the per-slot state, capture each finger's start at the SYN that ends
    // its landing frame, and treat an axis that never reports as stationary.
    // Bottom panel is mounted ROTATION_90 (dumpsys input: orientation=1, raw X
    // 0..1080 / Y 0..1240 on a 1240×1080 screen): screen-X = raw Y and
    // screen-Y = 1080 − raw X, so a swipe DOWN on screen is raw X decreasing.
    private class Touch {
        var x = -1; var y = -1       // latest raw position (-1 = unknown)
        var sx = -1; var sy = -1     // raw position at contact start (-1 = unknown)
        var landing = true           // start not captured yet (captured at next SYN)
        fun dx() = if (sx >= 0 && x >= 0) x - sx else 0
        fun dy() = if (sy >= 0 && y >= 0) y - sy else 0
    }
    private val mtActive: MutableMap<Int, Touch> = java.util.concurrent.ConcurrentHashMap()   // slot → finger (bottom panel); read by the gyro (1.4)
    private var mtCurSlot = 0
    private val slotX = IntArray(16) { -1 }        // mirror of the kernel's per-slot values
    private val slotY = IntArray(16) { -1 }
    private var mtLastEvent = 0L
    private var sessStart = 0L
    private var sessBlankedAtStart = false
    private var sessMaxFingers = 0
    private var sessMoveX = 0L; private var sessMoveY = 0L; private var sessLifted = 0

    private fun installGestureListener() {
        InputMonitor.listener = listener@{ idx, type, code, value ->
            if (idx == ThorInput.DEV_CONTROLLER) { onControllerEvent(type, code, value); return@listener }
            if (idx == ThorInput.DEV_HALL) { if (type == 5 && code == 0) handler.post { SleepEngine.onLid(value == 1) }; return@listener }
            // A new finger on a screen moves input focus there (Android's own rule).
            if (type == ThorInput.EV_ABS && code == ThorInput.ABS_MT_TRACKING_ID && value >= 0) {
                if (idx == ThorInput.DEV_TOP_TOUCH) touchFocus(PRIMARY_DISPLAY)
                else if (idx == ThorInput.DEV_BOTTOM_TOUCH) secondDisplayId()?.let { touchFocus(it) }
            }
            if (idx == ThorInput.DEV_TOP_TOUCH && type == ThorInput.EV_ABS) { onTopTouch(code, value); return@listener }
            if (idx != InputMonitor.DEV_BOTTOM_TOUCH) return@listener
            if (type == 0) { if (code == 0) onTouchFrame(); return@listener }  // SYN_REPORT
            if (type != 3) return@listener                                     // only EV_ABS below
            val now = android.os.SystemClock.uptimeMillis()
            // A lost lift (e.g. helper restarted mid-touch) would leave stale fingers
            // forever — after 3s of silence, start clean.
            if (now - mtLastEvent > 3000) mtActive.clear()
            mtLastEvent = now
            val s = mtCurSlot.coerceIn(0, 15)
            when (code) {
                47 -> mtCurSlot = value
                57 -> if (value == -1) {
                    mtActive.remove(mtCurSlot)?.let { t -> sessMoveX += t.dx(); sessMoveY += t.dy(); sessLifted++ }
                    if (mtActive.isEmpty()) endGestureSession(now)
                } else {
                    if (mtActive.isEmpty()) {
                        sessStart = now; sessMaxFingers = 0
                        sessMoveX = 0; sessMoveY = 0; sessLifted = 0
                        sessBlankedAtStart = secondDisplayId()?.let { blanker?.isBlanked(it) } == true
                    }
                    mtActive[mtCurSlot] = Touch().apply { x = slotX[s]; y = slotY[s] }
                }
                53 -> { slotX[s] = value; mtActive[mtCurSlot]?.let { it.x = value; if (!it.landing && it.sx < 0) it.sx = value } }
                54 -> { slotY[s] = value; mtActive[mtCurSlot]?.let { it.y = value; if (!it.landing && it.sy < 0) it.sy = value } }
            }
        }
    }

    // ── Controller focus between screens ─────────────────────────────
    // Chord: hold R3, then D-pad Up = top screen, Down = bottom screen (haptic +
    // glass pill on the screen that now has the controller). Holding R3 alone for
    // a moment shows which screen has it right now.
    //
    // How focus moves: Android raises a display (and routes keys/gamepad to it)
    // when a touch lands on a window there that can take keys. We add a tiny,
    // invisible, FOCUSABLE overlay in the target screen's corner, tap IT with an
    // accessibility gesture, then remove it — focus falls to that screen's app,
    // which is never touched. (Off-screen `input tap` tricks only work by
    // accident; AYN's setFocusedMode(int) changes nothing — both verified.)
    // The chord itself (default R3 + ↑/↓) is a binding run by [ButtonEngine].
    private var focusCue: FocusCue? = null
    private var keyboardOverlay: app.wayfinder.keyboard.KeyboardOverlay? = null
    private var inputDeck: app.wayfinder.deck.InputDeckOverlay? = null

    /**
     * The input deck: keys, trackpad and pads for the game, drawn on the OTHER
     * screen from the one that has the controller (the game's). Home + Y by default.
     */
    fun toggleInputDeck() {
        val deck = inputDeck ?: return
        if (deck.isShowing) { deck.hide(); return }
        // The game is where the CONTROLLER is: the lock target when locked (a touch on the
        // other screen doesn't move a locked controller, so it mustn't move the deck either).
        // 1.5-beta2 (GitHub #142): unless a launcher is there and an app on the other screen ([deckGameDisplay])
        val game = deckGameDisplay()
        val deckDisplay = (if (game == PRIMARY_DISPLAY) secondDisplayId() else PRIMARY_DISPLAY) ?: run {
            Overlays.pill("Keyboard & mouse needs the second screen", CueOrigin.Screen(game)); return
        }
        val (pkg, label, dark, padKey, ownFront) = deckContext(game)
        InputMonitor.start(this)   // the root helper carries the keys; make sure it's up
        deck.show(deckDisplay, game, pkg, label, dark,
            onOpenHub = {
                deck.hide()
                // 1.5-beta3 (D-16, KBD-115): on My pad, its fold (Keyboard & mouse for games) open — the page alone opened with
                // the fold closed and My pad out of sight
                // dfix2 (F3): on the Hub's screen (Where Wayfinder opens), as every open of the Hub ([MainActivity.placed])
                val hub = Intent(this, MainActivity::class.java).putExtra("page", HubPage.KEYBOARD).putExtra("card", NavCards.KB_MYPAD.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                startActivity(hub, MainActivity.placed(this, hub))
            },
            padKey = padKey, ownFront = ownFront,   // b2 (review F3, F1)
        )
    }

    /** 1.3 (GitHub #12): the game's Guide & notes — on the other screen (over a dual-screen game's second
     *  screen too: an overlay draws above it), else a panel beside the game on its own screen (single-screen
     *  devices). The same action closes it. */
    fun openGuide() {
        val deck = inputDeck ?: return
        if (deck.isShowing) { deck.hide(); return }
        val game = deckGameDisplay()   // 1.5-beta2 (GitHub #142)
        // GitHub #153: one screen or on a TV, beside the game (a game on the TV had its guide sent to the hidden display 0)
        val other = if (screens.layout != ScreenLayout.TWO) null else if (game == PRIMARY_DISPLAY) secondDisplayId() else PRIMARY_DISPLAY
        val (pkg, label, dark, padKey, ownFront) = deckContext(game)
        deck.show(other ?: game, game, pkg, label, dark, onOpenHub = { deck.hide() }, guideOnly = true, beside = other == null,
            padKey = padKey, ownFront = ownFront)
    }

    /** 1.5-beta2 (GitHub #142): the deck's game screen, for its open and the guide's ([DeckHoldRules.gameScreen]): the
     *  controller's screen, or the other one when the controller's shows a launcher and the other an app. A game opened on the
     *  top from the bottom launcher, with the controller locked to the bottom: the deck opened over the game and its keys went
     *  to the launcher. Read here as the deck's "Sending to" reads it ([deckContext]). */
    private fun deckGameDisplay(): Int {
        val ctl = controllerDisplay()
        val other = if (ctl == PRIMARY_DISPLAY) secondDisplayId() else PRIMARY_DISPLAY
        fun frontOn(d: Int) = app.wayfinder.deck.DeckHoldRules.front(MainActivity.hubOn(d), appOnDisplay(d), displayApps[d], packageName)
        val ctlFront = frontOn(ctl)
        // review R5: the other screen is read (an accessibility call to its app, on the main thread) only when the rule needs
        // it: a launcher in front on the controller's screen. Else the answer is the controller's screen, as the rule gives
        val otherFront = if (ctlFront != null && ctlFront in launcherPackages) other?.let { frontOn(it) } else null
        return app.wayfinder.deck.DeckHoldRules.gameScreen(ctl, other, ctlFront, otherFront, packageName, launcherPackages)
    }

    /** Build 18 (E5, pF04): a window changed on [d] (null: somewhere): once it has settled, the deck's "Sending to" names the
     *  app now on its game's screen. Only while the deck is up and serves another screen than its own. b2 (O2): also when a
     *  Wayfinder window comes up or goes ([onHubShown], [onHubHidden]): the app knows its own windows then, the window
     *  event can come before ([DeckHoldRules.target]). */
    private fun deckFollow(d: Int?) {
        val deck = inputDeck?.takeIf { it.isShowing } ?: return
        val game = deck.gameDisplay ?: return
        if (d != null && d != game) return
        handler.removeCallbacks(deckFollowRun); handler.postDelayed(deckFollowRun, 300)
    }
    private val deckFollowRun = Runnable {
        val deck = inputDeck?.takeIf { it.isShowing } ?: return@Runnable
        val game = deck.gameDisplay ?: return@Runnable
        val hub = MainActivity.hubOn(game)
        val top = appOnDisplay(game)
        // b2 (review F1): a Wayfinder window in front there (Game controls, the Guide page) works with the controller: the
        // deck's switch is greyed, whichever app it names
        deck.ownInFront(app.wayfinder.deck.DeckHoldRules.ownInFront(MainActivity.frontOn(game), top, packageName))
        // build 18 review (E5): a Wayfinder window that isn't the Hub — Game controls opened over the game (Home + X), the
        // combos sheet — belongs to the app under it (as MainActivity.hubOn says): the deck keeps serving that app. Retargeted,
        // it read "Sending to: Wayfinder", its pad pick went to Wayfinder, and B in Game controls closed the deck, not the page
        if (app.wayfinder.deck.DeckHoldRules.keepsTarget(hub, top, packageName, deck.servesWayfinder, deck.guideOnly)) return@Runnable
        // b2 (O2): the deck's open reads the same rule (deckContext)
        val pkg = app.wayfinder.deck.DeckHoldRules.target(hub, top, displayApps[game], packageName, launcherPackages)
        val label = pkg?.let { p -> runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrNull() }
        deck.retarget(pkg, label, app.wayfinder.deck.DeckHoldRules.front(hub, top, displayApps[game], packageName))
    }

    /** b2 (review): what the deck reads on its game's screen ([deckContext]): the app its keys go to and its name, whether the
     *  deck is dark, the app its pad is remembered for ([DeckHoldRules.front]: a launcher's own) and whether a Wayfinder
     *  window is in front there ([DeckHoldRules.ownInFront]: it can't take the controller). */
    private data class DeckContext(val pkg: String?, val label: String?, val dark: Boolean, val padKey: String?, val ownFront: Boolean)

    /** For the deck: the app on [display], its name, and whether the deck is dark (the Hub's theme). b2 (O2): the follow's rule
     *  ([DeckHoldRules.target]): a launcher there is "the other screen" from the open on (it read "Sending to: Cocoon" until
     *  the first window change), the Hub there is Wayfinder. */
    private fun deckContext(display: Int): DeckContext {
        // Read the screen's real top app now: the event-tracked map can lag (e.g. an app
        // opened from a launcher alias arrives with no display id).
        val hub = MainActivity.hubOn(display)
        val top = appOnDisplay(display)
        val pkg = app.wayfinder.deck.DeckHoldRules.target(hub, top, displayApps[display], packageName, launcherPackages)
        val label = pkg?.let { p -> runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrNull() }
        return DeckContext(pkg, label, app.wayfinder.ui.GlassTokens.isDark(this),   // dev build 17 (WP10): the one dark rule
            app.wayfinder.deck.DeckHoldRules.front(hub, top, displayApps[display], packageName),
            app.wayfinder.deck.DeckHoldRules.ownInFront(MainActivity.frontOn(display), top, packageName))
    }

    /** GitHub #153: never "bottom screen" for a TV ([ScreenWords.name]). Two screens: the top and the bottom, as before. */
    private fun screenName(displayId: Int) = ScreenWords.name(displayId, PRIMARY_DISPLAY, secondDisplayId())

    // ── Lock: the controller stays on one screen; touches elsewhere don't move it ──
    // TOP target → AYN's native lock (Settings.System screen_focus_lock=1): it pins the
    //   controller to the top screen at the input-routing level while touch + keyboard
    //   keep working normally on the bottom (verified: buttons reach the top screen
    //   even with input focus on the bottom). It only ever targets the top screen.
    // BOTTOM target → our own lock: when a touch session on the top screen ends,
    //   hand focus back to the bottom (skipped while a keyboard is up on top).
    private fun lockTarget(): Int =
        // GitHub #153: one screen or on a TV, the screen the user sees ([mainScreen], Android's focus: never [controllerDisplay],
        // which reads this). Two screens: as before
        if (screens.layout != ScreenLayout.TWO) mainScreen()
        // 1.4 (review): "Always bottom" while the bottom screen is dark → the top one, until it wakes
        else if (AppSettings.focusLockTop || darkLockedBottom) PRIMARY_DISPLAY else (secondDisplayId() ?: PRIMARY_DISPLAY)

    /** 1.5-beta2 (GitHub #145): AYN's lock now, and whether it is the Thor's own ([AppSettings.thorTopLock]). Main thread. */
    private val aynLockWatch = object : android.database.ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { readAynLock() }
    }

    private fun aynLockOn(): Boolean =
        runCatching { android.provider.Settings.System.getInt(contentResolver, AynLockRules.KEY, 0) == 1 }.getOrDefault(false)

    private fun readAynLock() { AppSettings.thorTopLock = AynLockRules.thorsOwn(aynLockOn(), AppSettings.aynLockByUs) }

    /** 1.5-beta3 (swap_touch C1, C3): bumped by every [applyFocusLock] (main thread); its top-lock retries and its arming stop
     *  once a newer apply took over. [aynLockSeq]: Wayfinder's arming of AYN's top lock (check, mark, write) and its writes off
     *  run one at a time, in order. */
    @Volatile private var focusLockGen = 0
    private val aynLockSeq = Any()

    /** [fromUser]: the user's pick in Wayfinder (Which screen, a send, the lock combo: the announced ones), which may also write
     *  off a top lock set in the Thor's own settings ([AynLockRules]). */
    fun applyFocusLock(announce: Boolean = false, fromUser: Boolean = announce, said: SendWords.Say = SendWords.Say.LOCKED) {
        val gen = ++focusLockGen   // 1.5-beta3 (swap_touch C1, C3): a newer apply ends this one's top-lock retries and arming
        val on = AppSettings.focusLockEnabled
        val target = lockTarget()
        // GitHub #153: AYN's top lock pins the buttons to display 0, so it is armed only when that is the lock's screen: on a TV
        // that shows its own content (the lock's screen then) it is written off when Wayfinder's ([AynLockRules.mayClear]).
        // Two screens: "Always top" is always display 0, as before
        val top = AppSettings.focusLockTop && target == PRIMARY_DISPLAY
        fun done() {
            if (announce) {
                vibrateShort()
                // 1.5-beta3 dfix (CMB-163, HUB-180): a send in "Stays where you send it" says where the controller is, in that
                // mode's words ([SendWords]); "locked" is the Always modes' and the lock combo's word
                if (on) when (said) {
                    SendWords.Say.ALREADY -> Overlays.pill("The controller is already on the ${screenName(target)}", CueOrigin.Screen(target), group = "focus")
                    SendWords.Say.ON -> Overlays.pill("Controller on the ${screenName(target)}", CueOrigin.Screen(target), group = "focus", done = true)
                    SendWords.Say.LOCKED -> Overlays.pill("Controller locked to the ${screenName(target)}", CueOrigin.Screen(target), group = "focus", done = true)
                }
                else Overlays.pill("Controller unlocked: it follows your touch", CueOrigin.Press(ButtonNames.handSrc), group = "focus", done = true)
            }
            Log.d(TAG, "focus lock ${if (on) "ON → ${screenName(target)}" else "OFF"}")
        }
        // 1.5-beta2 (GitHub #142, review R1): Keyboard & mouse covers the lock's screen (the game on the other one): no focus
        // move onto it (the app under it got the controller unseen), said as for a send ([deckInTheWay]); the setting is kept
        val covered = on && inputDeck?.covers(target) == true
        if (covered) Log.v(TAG, "focus lock: Keyboard & mouse covers the ${screenName(target)}, no focus move")
        if (on && top && covered) { if (announce) deckInTheWay(target); return }
        if (on && top) {
            // AYN's native lock misbehaves if armed while input focus is on the BOTTOM
            // screen (verified: the top screen then stops taking controller AND touch
            // focus for several seconds). AYN's own UI always arms it from the top — so
            // do the same: move focus to the top first, then arm it.
            // Verified against the real input state, with retries: arming it from the
            // bottom is exactly the broken case.
            // 1.3: said as soon as the controller is on the top screen — the check and the arming
            // below cost ~140 ms more than a move to the bottom, felt as lag (Reddit)
            var announced = false
            fun armWhenOnTop(attempt: Int) {
                // swap_touch C1: a retry of an apply since replaced (a send down, a swap's follow) moves no focus to the top
                // b3x review: the send it answers is still said (vibration, pill) when the newer apply leaves the lock where this
                // one put it: an unannounced re-apply (the swap's put-back, the dark bottom, the wake, the panel's close) never says it
                if (!SendWins.armStillCurrent(gen, focusLockGen)) { Log.v(TAG, "top lock: replaced by a newer one — retry dropped"); if (!announced && instance === this && SendWins.sayDropped(on, AppSettings.focusLockEnabled, target, lockTarget())) { announced = true; done() }; return }
                focusDisplay(PRIMARY_DISPLAY) { ok ->
                    if (ok && !announced) { announced = true; focusModel = PRIMARY_DISPLAY; done() }
                    Thread {
                        val real = rootFocusedDisplay()
                        // 4 quick tries, then slower ones (~5 s in all): just after a wake the screens ignore the
                        // probe's tap for a moment (1.4 — the controller stayed on the bottom after waking)
                        if (real != null && real != PRIMARY_DISPLAY && attempt < 10) {
                            Log.v(TAG, "top lock: focus still on $real (attempt $attempt) — retrying before arming")
                            handler.postDelayed({ armWhenOnTop(attempt + 1) }, if (attempt < 4) 250L else 600L)
                            return@Thread
                        }
                        // never armed from the bottom screen (AYN's bad case) — asleep: at the wake
                        if (real != null && real != PRIMARY_DISPLAY) {
                            Log.w(TAG, "top lock: focus still on $real after $attempt tries — not arming")
                            if (!screenOn) lockOnWake = true
                            handler.post { if (!announced) { announced = true; done() } }; return@Thread
                        }
                        // swap_touch C3: the check and the write in one step against the writes off ([aynLockSeq]): a newer
                        // apply's write off can't land between them (AYN's lock left on, not marked Wayfinder's)
                        val armed = synchronized(aynLockSeq) {
                            if (!SendWins.armStillCurrent(gen, focusLockGen) || !(AppSettings.focusLockEnabled && AppSettings.focusLockTop) ||
                                QuickPanelWindow.isOpen || MainActivity.gameControls != null) false
                            else {
                                AppSettings.setAynLockByUs(true)   // 1.5-beta2 (GitHub #145): Wayfinder's own, so it may write it off
                                PServiceBridge.exec("settings put system screen_focus_lock 1")
                                true
                            }
                        }
                        if (!armed) {
                            Log.v(TAG, "top lock: no longer wanted — not arming"); handler.post { if (!announced) { announced = true; done() } }; return@Thread
                        }
                        Log.v(TAG, "top lock armed (input focus was $real, attempt $attempt)")
                        handler.post { focusModel = PRIMARY_DISPLAY; if (!announced) { announced = true; done() } }
                    }.apply { isDaemon = true }.start()
                }
            }
            armWhenOnTop(1)
        } else {
            lockHops++   // b19 (R4): a parked Recents waits for this hop too ([openParkedRecents])
            Thread {
                synchronized(aynLockSeq) {   // swap_touch C3: never between an arming's check and its write
                    if (AynLockRules.mayClear(AppSettings.aynLockByUs, fromUser)) { PServiceBridge.exec("settings put system screen_focus_lock 0"); AppSettings.setAynLockByUs(false) }   // 1.5-beta2 (GitHub #145): a top lock set in the Thor's own settings stays
                    else Log.v(TAG, "focus lock: AYN's top lock isn't Wayfinder's, kept")
                }
                handler.post {
                    lockHops--
                    if (on && !covered) focusDisplay(target) { syncFocusModel() }
                    // b3za (Z3-F1): the user unlocked it ("Stays by a touch") with the Hub open on another screen than the one the
                    // controller is on now (Always bottom just moved it there; the pick ended the Hub's lend): the Hub gets it
                    // back, a move with no lock written, as when it was shown. Kept, the bottom sheet held the window focus and
                    // the keyboard never opened in the Hub's Search
                    else if (!on) ControllerScreen.unlockGivesHub(fromUser, on, hubOn, controllerDisplay())?.let { h ->
                        Log.w(TAG, "focus lock OFF by the user: the Hub on display $h gets the controller back")
                        focusDisplay(h) { syncFocusModel() }
                    } ?: ControllerScreen.unlockRefocusesHub(fromUser, on, hubOn, controllerDisplay(), touchMove, android.os.SystemClock.uptimeMillis())?.let { h ->
                        // b3zc (U02): the pick was a touch on the Hub's screen, which moved the focus there already: the Hub's
                        // window kept that screen's own focus all along (per-screen focus) and the keyboard stayed bound to the
                        // other screen's window. A probe there, with no read, gives the Hub the window focus again
                        Log.w(TAG, "focus lock OFF by the user: the Hub on display $h takes the window focus again (a touch moved it there)")
                        focusDisplay(h, ifNeeded = false) { syncFocusModel() }
                    }
                    if (covered && announce) deckInTheWay(target) else done()
                }
            }.apply { isDaemon = true }.start()
        }
    }

    fun toggleFocusLock() {
        lockChosen()   // b19: the user's choice, the Hub's lend ends
        if (AppSettings.focusLockEnabled) AppSettings.setFocusLock(false)
        else AppSettings.setFocusLock(true, top = focusedDisplayId() == PRIMARY_DISPLAY)  // lock where it is now
        applyFocusLock(announce = true)
    }

    // Top-screen touch tracking for the bottom lock.
    private val topSlots: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()   // socket + main threads
    private var topCurSlot = 0
    private val reassertBottomLock = Runnable {
        if (!AppSettings.focusLockEnabled || AppSettings.focusLockTop || topSlots.isNotEmpty() || lockSuspended()) {
            Log.v(TAG, "lock re-assert skipped (enabled=${AppSettings.focusLockEnabled} top=${AppSettings.focusLockTop} fingers=${topSlots.size})")
            return@Runnable
        }
        if (imeVisibleOn(PRIMARY_DISPLAY)) { Log.v(TAG, "lock re-assert skipped: keyboard up on top"); return@Runnable }
        // b19 (H1a): a touch on Keyboard & mouse (never focusable) while it holds the controller moved nothing: no move, which
        // would give its hold back ([focusDisplay])
        if (app.wayfinder.deck.DeckHold.held) { Log.v(TAG, "lock re-assert skipped: Keyboard & mouse holds the controller"); return@Runnable }
        // 1.5-beta2 (GitHub #142, review R1): the deck can now cover the lock's screen (the game on the other one): the move
        // would give the controller to the app under it, unseen (the launcher), as [deckInTheWay] refuses for a send
        if (inputDeck?.covers(lockTarget()) == true) { Log.v(TAG, "lock re-assert skipped: Keyboard & mouse covers the lock's screen"); return@Runnable }
        reassertLock(attempt = 1)
    }

    /**
     * Hand focus back to the bottom lock target, verified against the real input
     * state. Android applies the top touch's own focus change asynchronously, so
     * our hand-back can occasionally land BEFORE it and get overridden (seen in
     * testing) — so check, and retry a couple of times.
     */
    private fun reassertLock(attempt: Int) {
        val target = lockTarget()
        // 1.5-beta2 (GitHub #147): a finger on the bottom screen: no probe tap under it, the hand-back starts over after its lift
        if (FocusProbe.waitForBottomLift(target, PRIMARY_DISPLAY, mtActive.size, android.os.SystemClock.uptimeMillis() - mtLastEvent)) {
            Log.v(TAG, "lock re-assert: a finger on the bottom screen, waiting for its lift")
            handler.removeCallbacks(reassertBottomLock); handler.postDelayed(reassertBottomLock, 300)
            return
        }
        focusDisplay(target) { _ ->
            Thread {
                val real = rootFocusedDisplay()
                if (real != null) focusModel = real
                Log.v(TAG, "lock re-assert #$attempt → display $target: input focus now $real")
                if (real != null && real != target && attempt < 3 &&
                    AppSettings.focusLockEnabled && !AppSettings.focusLockTop && topSlots.isEmpty()
                ) handler.postDelayed({ reassertLock(attempt + 1) }, 250)
            }.apply { isDaemon = true }.start()
        }
    }

    private fun imeVisibleOn(displayId: Int): Boolean = try {
        windowsNow()?.get(displayId)?.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true
    } catch (_: Exception) { false }

    private fun onTopTouch(code: Int, value: Int) {
        when (code) {
            ThorInput.ABS_MT_SLOT -> topCurSlot = value
            ThorInput.ABS_MT_TRACKING_ID -> {
                if (value >= 0) { topSlots.add(topCurSlot); handler.removeCallbacks(reassertBottomLock) }
                else {
                    topSlots.remove(topCurSlot)
                    Log.v(TAG, "top touch lift: fingers=${topSlots.size} lock=${AppSettings.focusLockEnabled} top=${AppSettings.focusLockTop}")
                    if (topSlots.isEmpty() && AppSettings.focusLockEnabled && !AppSettings.focusLockTop && !lockSuspended())
                        handler.postDelayed(reassertBottomLock, 300)
                }
            }
        }
    }

    // ── Screenshot ────────────────────────────────────────────────────
    private var screenshotter: Screenshotter? = null
    /** dev build 17 (WP10): the cues back if a capture never called back — one at a time (a second screenshot restarts it). */
    private val unstashLate = Runnable { Overlays.unstash() }

    /** [target]: the Screens choice (the combo), or the one picked on the quick panel's tile (build 18, GitHub #71). */
    fun takeScreenshot(target: ShotTarget = AppSettings.shotTarget) {
        val s = screenshotter ?: return
        // 1.5-beta3 O-TF1: the last one still saving: this press is skipped, said as that one ends (nothing closed or hidden)
        if (s.skipIfBusy()) return
        val ours = currentScreenMode()                          // Wayfinder's own blank (1 bottom off, 2 top off)
        // GitHub #153: "the top" is the screen the user sees with one screen or on a TV (a TV with its own content); two screens: 0
        val top = if (screens.layout == ScreenLayout.TWO) PRIMARY_DISPLAY else mainScreen()
        // 1.4 (GitHub #67): the game, not Wayfinder — close the quick panel, hide the hints, let them fade out
        // (only when the panel is on a screen that's captured)
        val shotDisplays = when (target) {
            // no bottom screen: the capture takes the top one ([Screenshotter.capture]), so the panel there steps aside too
            ShotTarget.TOP -> setOf(top); ShotTarget.BOTTOM -> setOf(secondDisplayId() ?: top)
            else -> setOfNotNull(top, secondDisplayId()) }
        val panelWasOpen = QuickPanelWindow.isOpen && QuickPanelWindow.displayId in shotDisplays
        if (panelWasOpen) QuickPanelWindow.close()
        // dev build 17 (WP10): the cues hidden for the capture and put back after it (they were destroyed) — 6 s at the
        // latest, if the capture never calls back
        Overlays.stash(); handler.removeCallbacks(unstashLate); handler.postDelayed(unstashLate, 6000)
        Thread {
            if (panelWasOpen) Thread.sleep(450)
            // 1.3 (GitHub #18): "both screens" leaves out a screen that's off — Wayfinder's blank, AYN's own
            // (holding the AYN button: dual_screen_display_mode), or a display that's really off
            var t = target
            if (t == ShotTarget.BOTH) {
                val second = secondDisplayId()
                val mode = if (ours != 0) ours else if (PServiceBridge.cachedAvailable()) aynScreenMode() else 0
                fun off(id: Int) = getSystemService(DisplayManager::class.java).getDisplay(id)?.state == android.view.Display.STATE_OFF
                val bottomOff = second == null || mode == 1 || off(second)
                val topOff = mode == 2 || off(top)
                t = when { bottomOff && !topOff -> ShotTarget.TOP; topOff && !bottomOff -> ShotTarget.BOTTOM; else -> ShotTarget.BOTH }
            }
            handler.post { shoot(s, t, top) }
        }.apply { isDaemon = true }.start()
    }

    private fun shoot(s: Screenshotter, target: ShotTarget, top: Int = PRIMARY_DISPLAY) {
        // 1.5-beta3 O-TF1: false = one on its way (a press in its panel wait): skipped, said by that one's end
        s.capture(top, secondDisplayId(), target) { name, skipped ->
            val where = if (target == ShotTarget.BOTTOM) (secondDisplayId() ?: top) else top
            handler.removeCallbacks(unstashLate); Overlays.unstash()
            if (name != null) { vibrateShort(); Overlays.pill("Screenshot saved in Pictures / Screenshots", CueOrigin.Screen(where), group = "shot", done = true) }
            else Overlays.pill("The screenshot didn't work", CueOrigin.Screen(where), group = "shot")
            // 1.5-beta3 O-TF1: a press came meanwhile (it was dropped with no cue): said in the same place, always shown
            if (skipped && name != null) Overlays.pill(ShotWords.SKIPPED, CueOrigin.Screen(where), group = "shot")
        }
    }

    /** Stick flicks for Home/Back combos: from the raw pad when the input layer is off (the
     *  stick then still reaches the game — [AnalogShield]), from the events the layer withheld
     *  from the game when it's on. Two detectors: the streams never mix. */
    private val rawFlicks = FlickDetector { b -> buttonEngine?.onFlick(b) }
    // one per controller (dev build 14): two controllers' sticks mixed in one detector, and a combo is one controller's
    private val gatedFlicks = java.util.concurrent.ConcurrentHashMap<Int, FlickDetector>()
    private fun gatedFlick(src: Int): FlickDetector =
        gatedFlicks.getOrPut(src) { FlickDetector { b -> buttonEngine?.onFlick(b, ExtPadsCtl.srcOfGated(src)) } }

    /** Input layer: a pad event the game did NOT get because Home/Back was held (printed keys). */
    private fun onGatedEvent(type: Int, code: Int, value: Int, src: Int = 0) {
        // b19 (H1a): Keyboard & mouse holding the controller takes the Thor's copy's presses (and Home / Back's own echo: where
        // they are, in the order of the presses); a press under Home / Back stays a combo's, as below ([DeckHoldRules.Router])
        if (src == 0 && app.wayfinder.deck.DeckHold.takes(type, code, value, GATED_KEYS[code])) {
            if (type == ThorInput.EV_KEY && value == 1 && code != ThorInput.KEY_HOME && code != ThorInput.KEY_BACK) Overlays.anyButton()
            return
        }
        // Wayfinder's combos: this controller as its keys count it (dev build 14, combos 5: per controller)
        when (type) {
            ThorInput.EV_KEY -> if (value != 2) {
                if (value == 1) Overlays.anyButton()            // dev build 17 (WP10): a press the game didn't get counts too
                // a Home-less pad's Select + Start just became its Home: that Home's release is no Home tap (combos 10)
                if (code == ThorInput.KEY_HOME && value == 1 && src > 0) buttonEngine?.markSynthHome(ExtPadsCtl.srcOfGated(src))
                ExtEngine.onGated(code, value, src)             // the shift layer (§6l) — of that controller
                GATED_KEYS[code]?.let { buttonEngine?.onGated(it, value != 0, ExtPadsCtl.srcOfGated(src), ExtEngine.shiftOf(src)) }
            }
            ThorInput.EV_ABS -> when (code) {
                ThorInput.ABS_HAT_X, ThorInput.ABS_HAT_Y -> buttonEngine?.onHat(code, value, ExtPadsCtl.srcOfGated(src))
                ThorInput.ABS_LX, ThorInput.ABS_LY, ThorInput.ABS_RX, ThorInput.ABS_RY -> gatedFlick(src).onAbs(code, value)
                // 1.5-beta3 D-10 review: a trigger's pull the combos' hold withheld marks that press as theirs (no Home partner)
                ThorInput.ABS_R2 -> buttonEngine?.onGatedPull(ThorButton.R2, value, ExtPadsCtl.srcOfGated(src))
                ThorInput.ABS_L2 -> buttonEngine?.onGatedPull(ThorButton.L2, value, ExtPadsCtl.srcOfGated(src))
            }
        }
    }
    /** b18o (2026-10-11 — #81's turbo leftover): a turbo button the hand holds ([value] 1) or let go, whose job is the
     *  copy's / a controller pad's button [code] (printed), pressed at [at] — said by the input layer or a controller's reader
     *  ("TU"). Its on / off pulses are then no presses for the combos ([ButtonEngine.onTurbo]). Code 0: every one let go. */
    private fun onTurboLine(code: Int, value: Int, at: Long, src: Int) {
        val s = ExtPadsCtl.srcOfGated(src)
        if (code == 0) { buttonEngine?.turboGone(s, ButtonEngine.TURBO_LAYER); return }
        GATED_KEYS[code]?.let { buttonEngine?.onTurbo(it, value != 0, s, at, ButtonEngine.TURBO_LAYER) }
    }
    private val GATED_KEYS = mapOf(
        ThorInput.BTN_A to ThorButton.A, ThorInput.BTN_B to ThorButton.B, ThorInput.BTN_X to ThorButton.X,
        ThorInput.BTN_Y to ThorButton.Y, ThorInput.BTN_L1 to ThorButton.L1, ThorInput.BTN_R1 to ThorButton.R1,
        ThorInput.BTN_L2 to ThorButton.L2, ThorInput.BTN_R2 to ThorButton.R2, ThorInput.BTN_SELECT to ThorButton.SELECT,
        ThorInput.BTN_START to ThorButton.START, ThorInput.BTN_L3 to ThorButton.L3, ThorInput.BTN_R3 to ThorButton.R3,
    )


    /** The app that really has the controller (its top window), null for Wayfinder itself. Main thread: [top] is what the
     *  tick's read found on the controller's screen [d] (1.5.1, GitHub #159: read on [tickReads], not here). */
    private fun controllerApp(d: Int, top: String?): String? {
        tickTop = d to top                       // GitHub #150: what was read, and where (the tick's fill)
        wayfinderOnTop = top == packageName
        // #150: the screen it read, not buttonHost.currentApp() (that one now has the home's combos): the tick as before
        return if (top == packageName) null else top ?: displayApps[d]
    }
    /** dev build 15: Wayfinder's own window has the controller ([controllerApp] said null for it). */
    @Volatile private var wayfinderOnTop = false

    /** The ONE answer to "where is the controller" ([ControllerScreen]): the Hub's strip, the held list and every cue, the app
     *  combos act on, Home, the deck, the panel's return. Device pass (P2-2): while a page holds it against the lock ([lockSuspended]
     *  — B on "Your combos" gave it back to the Hub, Game controls) it is where the input focus is, as with no lock: the lock's
     *  screen was read instead — the strip said "Bottom screen" and holding Home put the list on the bottom with the Hub driven
     *  on top. */
    private fun controllerDisplay(): Int = ControllerScreen.of(AppSettings.focusLockEnabled, lockSuspended(), lockTarget(), focusedDisplayId())
    /** The lock decides where the controller is: it's on and no page holds the controller against it. */
    private fun lockHolds(): Boolean = AppSettings.focusLockEnabled && !lockSuspended()

    /** Device pass (P2-2): where the controller is — pure (OverlayRulesTest). [lockOn] and nothing holding it against the lock
     *  ([suspended]): the lock's screen; else where the input focus is. */
    internal object ControllerScreen {
        fun of(lockOn: Boolean, suspended: Boolean, lockTarget: Int, focused: Int): Int = if (lockOn && !suspended) lockTarget else focused
        /** Device pass (final): a page holds the controller against the lock — the Hub that took it ([hubTook]), or Game controls
         *  open ([controlsOpen]) on another screen than the game's ([controlsAside]). On the lock's own screen nothing is held. */
        fun suspended(hubTook: Boolean, controlsOpen: Boolean, controlsAside: Boolean): Boolean = hubTook || (controlsOpen && controlsAside)
        /** b19 (1.5-beta1 device pass, d2): the Hub's lend ([lent]) holds the controller against the lock only while the Hub is on
         *  another screen than the lock's. That is how the lend is taken (onHubShown and giveHubTheController take none on the
         *  lock's screen) and how Game controls sets the lock aside (controlsAside). The lock moved onto the Hub's screen: the lend
         *  holds nothing, and AYN's lock stayed off after the quick panel until the Hub was left. No lock: nothing held. */
        fun hubHolds(lent: Boolean, hubOn: Int?, lockOn: Boolean, lockTarget: Int): Boolean =
            lent && hubOn != null && lockOn && hubOn != lockTarget
        /** b3za (Z3-F1): the user's unlock ([fromUser], lock now off: ![on]) while the Hub is open on [hubOn] and the controller
         *  is on [ctl]: the screen to give the controller back to (the Hub's), or null (no Hub, already there, a lock, not the
         *  user's: a wake or a dark bottom's re-apply moves nothing). */
        fun unlockGivesHub(fromUser: Boolean, on: Boolean, hubOn: Int?, ctl: Int): Int? =
            if (fromUser && !on && hubOn != null && hubOn != ctl) hubOn else null
        /** b3zc (U02): the same unlock where the controller already reads the Hub's screen ([ctl] == [hubOn]) because a touch
         *  moved it there from another screen [TOUCH_MOVE_MS] or less ago ([touchMove]: that screen, when): the Hub's screen to
         *  probe for its window focus again, or null (a pad pick on the Hub, an old touch, no Hub). */
        fun unlockRefocusesHub(fromUser: Boolean, on: Boolean, hubOn: Int?, ctl: Int, touchMove: Pair<Int, Long>?, now: Long): Int? =
            if (fromUser && !on && hubOn != null && hubOn == ctl && touchMove?.first == hubOn && now - touchMove.second in 0..TOUCH_MOVE_MS) hubOn
            else null
        /** How long after a touch moved the focus the user's pick still counts as made by it (a tap, its release, the pick). */
        const val TOUCH_MOVE_MS = 3_000L
        /** b3zc (U32, the owner's option B): a Which screen pick that waits for the Hub to be left: a lock picked ([lockOn]: Always
         *  top / bottom) while the Hub (not Game controls: [controlsOpen]) is open on [hubOn], another screen than the lock's
         *  ([lockTarget]). The Hub keeps the controller meanwhile. False: the pick applies at once, as before. */
        fun pickWaitsForHub(lockOn: Boolean, hubOn: Int?, lockTarget: Int, controlsOpen: Boolean): Boolean =
            lockOn && hubOn != null && hubOn != lockTarget && !controlsOpen
        /** 1.5-beta4 (R9, H18 b): the pill of a pick that waits for the Hub ([pickWaitsForHub]). */
        const val APPLIES_LATER = "Applies when you leave Wayfinder"

        /** 1.5-beta4 (R10): the controller's lock as the user's settings hold it (on, Always top, Stays where you send it). */
        data class LockNow(val on: Boolean, val top: Boolean, val sticky: Boolean)
        /** 1.5-beta4 (R10): what the top screen's going dark moved ("Top screen off / on", the quick panel's "Bottom screen
         *  only"): the controller to the bottom, the lock with it in "Stays where you send it" ([before] to [after]), with the
         *  user's sends counted to [sendGen] right after the move. */
        data class DarkTopMove(val before: LockNow, val after: LockNow, val sendGen: Int)
        enum class TopWokeBack { NOTHING, LOCK, LOCK_AND_CONTROLLER, CONTROLLER }
        /**
         * 1.5-beta4 (R10, O-V1-2, H18 b): the top screen lit again (Both screens on, a tap on its cover, the action
         * again) after Wayfinder moved the controller off it ([m]): back to the top, only when nothing changed since: no send
         * of the user's ([sendGen] still [m]'s), the lock still as Wayfinder left it ([now] == [m]'s after), the bottom lit
         * ([bottomLit]). The lock Wayfinder moved goes back as it was ([LOCK]; and the controller when there was no lock
         * before, [LOCK_AND_CONTROLLER]); no lock moved and none on: the controller alone, if it is still on the bottom
         * ([ctlOnBottom], [CONTROLLER]). A lock that was already the bottom's (Always bottom) stays: the user's.
         * Review (batch 1): a page of Wayfinder's that has the controller ([pageHolds]: the quick panel, the Hub, Game controls,
         * the deck) keeps it, and the lock stays as it is: nothing moves under the page (the controller went to the game on
         * top while the panel stayed open on the bottom, deaf to the pad).
         */
        fun topWokeBack(m: DarkTopMove?, now: LockNow, sendGen: Int, ctlOnBottom: Boolean, bottomLit: Boolean, pageHolds: Boolean): TopWokeBack = when {
            m == null || pageHolds || !bottomLit || sendGen != m.sendGen || now != m.after -> TopWokeBack.NOTHING
            m.before != m.after -> if (m.before.on) TopWokeBack.LOCK else TopWokeBack.LOCK_AND_CONTROLLER
            !now.on && ctlOnBottom -> TopWokeBack.CONTROLLER
            else -> TopWokeBack.NOTHING
        }
        /** b3ze (Z, "B on the sheet"): the Hub left with no lend ([lent] false) while the lock holds ([lockHolds]) the controller
         *  on [ctl], another screen than Android's touch focus ([focus]): as designed, nothing moves (the lock, not the touch
         *  focus, says where the pad goes); the leave says so in the log. A touch never writes the lock. */
        fun leaveKeepsLock(lent: Boolean, lockHolds: Boolean, ctl: Int, focus: Int): Boolean = !lent && lockHolds && ctl != focus
    }
    /** Keeps the layer on the current app's profile. A cheap check twice a second is simpler and
     *  sturdier than hooking every way the controller's app can change (focus, swaps, locks). */
    private var gameAskedFor: String? = null
    private var gameTicks = 0
    /** b18i (D2): the tick's count while Game controls waits for its game ([controlsWait]). */
    private var waitTicks = 0
    private var lastProfileKey: String? = null
    private var lastOrderKey: String? = null
    /** 1.5.1 (GitHub #159): one read of the tick at a time; a stop drops a read on its way ([PadTickGate]). Main thread. */
    private val padTick = PadTickGate()
    /** 1.5.1 (GitHub #159): the tick's window read (getWindowsOnAllDisplays + getRoot, which wait on the app in front: 2 s
     *  stalls of the main thread were seen there). One daemon thread at most, gone when idle. */
    /** 1.5.1 (GitHub #169, review): the half-screen keys' read of the text box ([editorBoundsLater]), off the main thread as
     *  [tickReads]. One daemon thread at most, gone when idle. */
    private val editorReads = java.util.concurrent.ThreadPoolExecutor(0, 1, 5, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()) { r -> Thread(r, "wf-editor-read").apply { isDaemon = true } }
    private val tickReads = java.util.concurrent.ThreadPoolExecutor(0, 1, 5, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()) { r -> Thread(r, "wf-tick-read").apply { isDaemon = true } }
    /** 1.5.1 (GitHub #161, review): "When unused"'s reads (the look for an app's own screen, the timer's end owner read), on
     *  a thread of their own: on [editorReads] a slow owner read held the half-screen keys' read back. One daemon thread at
     *  most, gone when idle. */
    private val idleReads = java.util.concurrent.ThreadPoolExecutor(0, 1, 5, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()) { r -> Thread(r, "wf-idle-read").apply { isDaemon = true } }
    /** Main thread: the tick stops; a read on its way (#159) lands nowhere (nothing loaded asleep, the layer not restarted). */
    private fun stopPadTick() { handler.removeCallbacks(padProfileTick); padTick.stop() }
    /** Main thread: a fresh tick now; a read on its way (#159) lands nowhere, the fresh tick runs right after it. */
    private fun kickPadTick() { stopPadTick(); handler.post(padProfileTick) }
    private val padProfileTick = object : Runnable {
        override fun run() {
            if (padTick.run() == PadTickGate.Run.WAIT) return          // 1.5.1 (#159): one read at a time
            val d = controllerDisplay(); val g = padTick.gen
            if (!mayReadWindows()) { land(g, d, null); return }        // the start-asleep hold, decided on the main thread as before
            try {
                tickReads.execute {
                    var top: String? = null
                    val t0 = android.os.SystemClock.uptimeMillis()
                    try { top = appOnDisplay(d) }                       // the a11y reads that wait on the app in front, off main
                    finally {
                        val ms = android.os.SystemClock.uptimeMillis() - t0
                        if (ms >= 1000) Log.i(TAG, "tick read slow: $ms ms")
                        val t = top; handler.post { land(g, d, t) }     // ALWAYS lands, or the tick stops for good
                    }
                }
            } catch (e: java.util.concurrent.RejectedExecutionException) { padTick.failed() }
        }
        /** Main thread: the rest of the tick, on what the read found ([top] on the controller's screen [d], read under [g]). */
        fun land(g: Int, d: Int, top: String?) {
            when (padTick.landed(g, d, controllerDisplay())) {
                PadTickGate.Landed.DROP -> return
                PadTickGate.Landed.AGAIN -> { handler.post(this); return }
                PadTickGate.Landed.APPLY -> {}
            }
            // The REAL top app of the controller's screen: the tracked one ignores Wayfinder's own
            // windows, so with the Hub open over a game the game's remap applied to the Hub — A
            // became B (= Back) in the remap editor itself (2026-09-24). Wayfinder never gets one.
            val app = controllerApp(d, top)
            // GitHub #150: a home never seen on the controller's screen (its event lost to the 100 ms throttle, a start with the
            // screen off): the top window just read fills it. Fill only (a PiP or a dialog over a home must not clear it); never
            // in a move or Recents (Recents is the launcher's)
            tickTop?.let { (d, top) -> if (top != null && HomeScreenApps.tickFills(launcherFronts.on(d), displayApps[d], top in launcherPackages,
                swapInProgress || recentsDisplay != null || recentsPending) && launcherFronts.seen(d, top)) handler.post { onTopAppMaybeChanged() } }
            // which game it runs (per-game profiles): only for an app that HAS game profiles, or while
            // the controls page is open (to offer one) — at once on a switch, then every 4 s. Never
            // for launchers: the root helper scans /proc for this.
            // dev build 16 (WP4): or a game a connected controller has its own controls for (the Thor none)
            val wantGame = app != null && app !in launcherPackages && app !in ignoredPackages &&
                (GameProfiles.forApp(app).isNotEmpty() || PadProfiles.hasGamesOf(app) || MainActivity.gameControls != null)
            if (!wantGame) { if (gameAskedFor != null) { gameAskedFor = null; GameProfiles.ask(null) } }
            else if (app != gameAskedFor || ++gameTicks >= 8) { gameAskedFor = app; gameTicks = 0; GameProfiles.ask(app) }
            // b18i (D2, B11): Game controls opened on its app's page before the game was known, and nothing above asks while the
            // page has the controller (Wayfinder's window: no app). Ask again every 2 s while the page can still switch to it
            // (its 10 s, on the page it opened on): a later look sees what one look couldn't (a game read among several files)
            val waiting = controlsWait
            if (waiting == null || !waiting.inTime(android.os.SystemClock.uptimeMillis()) || !waiting.onItsPage(MainActivity.gameControlsPage())) waitTicks = 0
            else if (++waitTicks >= 4) { waitTicks = 0; GameProfiles.ask(waiting.pkg) }
            val key = app?.let { GameProfiles.activeKey(it) }
            PadLayerCtl.follow(this@ForegroundAppService, app,   // 1.4: where the layer runs
                neutral = app == null || app in launcherPackages || app in ignoredPackages, overlay = app == null || app in ignoredPackages,
                // 1.5-beta2 (big test t3, F8): the controller left its app (a launcher, or the Hub without Game controls open).
                // Review: not while a move or Recents is on the way (Recents is the launcher's, a move shows our helper window)
                // b2l crashed at start: the sets are ConcurrentHashMap keys, which throw on a null [app] (Wayfinder on top, screen off)
                left = LayerRules.leftNow(swapInProgress || recentsDisplay != null || recentsPending,
                    app != null && app in launcherPackages, app == null && wayfinderOnTop, MainActivity.gameControls != null))
            // the app's own buttons (keys, macros, long press…): nothing held survives a switch — of
            // the profile itself, not only of the engine's tokens (two profiles can share tokens)
            // 1.3: the Wayfinder keyboard open = the controller is the keyboard's (A types, the D-pad moves
            // the cursor): the app's Game controls pause until it closes (web preset: A = click)
            val kbOpen = ThorKeyboardService.isOpen()
            // 1.5-beta4 (item 8, H9): Mouse mode — the web preset in every app, launchers too; paused (raw) while one of
            // Wayfinder's windows or Wayfinder Keyboard has the controller. Review of Batch 3: the Hub only on the controller's
            // screen (left open on the other one, it paused the pointer in the app that has the controller)
            val mouse = MouseModeRules.state(MouseMode.on, wayfinderHas = mouseWayfinderHas(noApp = app == null), keyboard = kbOpen)
            // 1.5-beta2: held over a launcher or the Hub with Nowhere (PadLayerCtl.holding): raw, no Game controls there
            val spec = when (mouse) {
                MouseModeRules.State.ON -> padProfileFor(key, MouseMode.remap())
                MouseModeRules.State.PAUSED -> ""
                MouseModeRules.State.OFF -> if (kbOpen || PadLayerCtl.holding) "" else padProfileFor(key)
            }
            // 1.5-beta4 (item 6, H8): docked with a face of its own (Nintendo / Xbox / PlayStation on its page), the copy plays
            // that face in place of the game's ([FaceRules.dockedCopy]); the other controllers get the game's spec as before
            val switched = PadLayerCtl.wanted && PadLayerCtl.setProfile(FaceRules.dockedCopy(spec, ExtPadsCtl.dockedOwnFace()))
            // Wayfinder itself on top (Game controls over a game): the game's player order stays - following "no app"
            // (the global order) re-made every controller twice, at the page's opening and closing
            if (app != null) lastOrderKey = key
            // external controllers: the same game controls (where the layer runs), this game's player 1, their own controls.
            // dev build 14 (combos 1): not while Home / Back is held — a change made a controller's reader let go of
            // everything and press it again, Home included: Home + X opened Game controls, its release then went home.
            // Sent at the release ([ButtonEngine.Host.systemReleased])
            // dev build 15 (C5): and the game app that has them — the player order waits while a game runs (critique R8:
            // "just started" = a game detected in it ≤ 15 s ago, any game, not only one with a profile)
            val fg = app?.takeIf { it !in launcherPackages && it !in ignoredPackages }
            val start = fg != null && GameProfiles.runningIn(fg) != null &&
                android.os.SystemClock.uptimeMillis() - GameProfiles.gameStartedAt(fg) < 15_000
            // dev build 16 (WP4, X7): the controllers' own controls follow the game RUNNING there, not the Thor's profile key —
            // in a game the Thor has no profile for they only flicked on as Game controls opened (Home + X makes the Thor's
            // game profile a moment before it takes the controller). No game app (Wayfinder, a launcher): null, neutral (X3)
            val padGame = fg?.let { GameProfiles.runningKey(it) }
            extPending = ExtState(if (PadLayerCtl.wanted) spec else "", if (app == null) lastOrderKey else key, padGame, fg, wayfinderOnTop, start)
            if (!ButtonEngine.systemHeld) sendExtState()
            val profKey = if (kbOpen) "keyboard" else if (mouse == MouseModeRules.State.ON) "mouse" else key
            if (switched || profKey != lastProfileKey) { lastProfileKey = profKey; ExtEngine.releaseAll() }
            ExtEngine.remap = if (kbOpen) null else if (mouse == MouseModeRules.State.ON) MouseMode.remap() else key?.let { Profiles.get(it).remap }
            // gyro: needs the layer (its stick goes through our copy of the pad, its on/off button too); none in Mouse mode
            GyroEngine.follow(key, key?.takeIf { PadLayerCtl.wanted && !PadLayerCtl.holding && mouse == MouseModeRules.State.OFF }?.let { Profiles.get(it).remap?.gyro })
            handler.postDelayed(this, 500)
        }
    }

    /** What the tick has for the connected controllers (main thread): their game controls, whose player order, which game
     *  runs ([padGame], dev build 16: their own controls' — not the Thor's profile key). */
    private class ExtState(val spec: String, val orderKey: String?, val padGame: String?, val fg: String?, val wf: Boolean, val start: Boolean)
    private var extPending: ExtState? = null
    private fun sendExtState() {
        val s = extPending ?: return
        extPending = null
        ExtPadsCtl.setGameProfile(s.spec)
        ExtPadsCtl.follow(this, s.orderKey)
        ExtPadsCtl.setGame(this, s.padGame)
        ExtPadsCtl.setForeground(this, s.fg, s.wf, s.start)
    }
    /** Home / Back let go: the controllers' part of the tick now — a moment after, so a reader pressing Home again at
     *  once (still held: [ButtonEngine]'s same-press rule) keeps it waiting. */
    private val extAfterRelease = Runnable { if (!ButtonEngine.systemHeld) sendExtState() }

    /** Raw controller events (evdev): only the D-pad matters here — keys come via the a11y filter. */
    private fun onControllerEvent(type: Int, code: Int, value: Int) {
        if (type == ThorInput.EV_ABS && !PadLayerCtl.active &&
            (code == ThorInput.ABS_LX || code == ThorInput.ABS_LY || code == ThorInput.ABS_RX || code == ThorInput.ABS_RY)) {
            rawFlicks.onAbs(code, value)
            return
        }
        if (type == ThorInput.EV_ABS && (code == ThorInput.ABS_HAT_X || code == ThorInput.ABS_HAT_Y)) {
            recentsHat(code, value, lastHatX) { lastHatX = it }
            buttonEngine?.onHat(code, value)
        }
    }

    /** Recents browses on a D-pad's fresh left / right ([last]: that D-pad's X before, [setLast] keeps it) — the HAT can
     *  report the same direction again. dev build 17 (theme G): the Thor's raw D-pad's and each connected controller's. */
    private fun recentsHat(code: Int, value: Int, last: Int, setLast: (Int) -> Unit) {
        val freshX = code == ThorInput.ABS_HAT_X && value != 0 && last == 0
        if (code == ThorInput.ABS_HAT_X) setLast(value)
        if (recentsDisplay != null && freshX) recentsClearAt = 0L           // build 18 (E8): browsing starts "close all" over
        if ((recentsDisplay != null || recentsPending) && freshX) handler.post {
            enterPendingRecents()   // b19: an entry still waiting comes on at the first press that finds the overview
            val d = recentsDisplay
            if (d != null && recentsStillOpen(d)) recentsBrowse(value) else exitRecents()
        }
    }

    // ── dev build 17 (theme G): a connected controller's D-pad, watched ──
    /** Connected controllers' D-pads to the app ("V" lines) while it reads them — Recents open, a press being captured (Find
     *  by pressing, Listen, macro recording, the Combos page). The Thor's comes raw anyway; one feeding its copy too. */
    private fun updatePadWatch() = ExtPadsCtl.setWatch(buttonEngine?.capturing == true || recentsDisplay != null)
    /** Each controller's last D-pad X (its raw source): Recents browses on a fresh press. */
    private val padHatX = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    /** A watched control of controller [raw] (any thread): its D-pad browses Recents and reaches the combos / a capture as its
     *  presses count. Under its Home the same change also comes as a withheld press: [ButtonEngine.onHat] takes it once. */
    private fun onPadWatched(raw: Int, type: Int, code: Int, value: Int) {
        if (type != ThorInput.EV_ABS || (code != ThorInput.ABS_HAT_X && code != ThorInput.ABS_HAT_Y)) return
        recentsHat(code, value, padHatX[raw] ?: 0) { padHatX[raw] = it }
        buttonEngine?.onHat(code, value, ExtPadsCtl.srcOfGated(raw))
    }

    // ── Recents with the controller ─────────────────────────────────────
    // Android's overview ignores the pad, so while it's open we drive it with small
    // touch gestures: ←/→ (or L1/R1) browse, A opens, Y closes the app, Select = Clear
    // all, B leaves. A pill shows the controls.
    @Volatile private var recentsDisplay: Int? = null
    @Volatile private var recentsEnteredAt = 0L
    /** b19 (Recents' B after a swap): Recents' event came but its controller mode is not on yet (the overview was not the top
     *  app window of the screen read, or no screen was read). It comes on at the next window change, or the first press, that
     *  finds the overview on a screen ([overviewDisplay]): B did nothing for a whole visit, and Back went to the home. b19 (R4):
     *  set too when our RECENTS asks ([openRecents]), as Recents' event itself can be lost. Set only
     *  while the mode is off ([recentsWait]); cleared on entry, once no screen shows the overview after an app's or a home's
     *  event, and at a press or window change that finds none long enough after it was set ([recentsNotFound]). */
    @Volatile private var recentsPending = false
    /** b19 review: when [recentsPending] was last set (uptime ms). */
    @Volatile private var recentsPendingAt = 0L
    /** b19: an entry waits for the overview ([recentsPending]), from now. */
    private fun recentsWait() { recentsPendingAt = android.os.SystemClock.uptimeMillis(); recentsPending = true }
    /** b19 review: a read found the overview on no screen. An entry waiting since [RecentsRules.PENDING_MS] ends: a visit left
     *  before its mode came on, with no app or home event after it (an app Quickstep kept live under Recents comes back with a
     *  focus change only), kept it set, and every press then read every screen's windows inside the key filter. Main thread. */
    private fun recentsNotFound() {
        if (recentsDisplay != null || !recentsPending) return
        if (!RecentsRules.pendingOver(recentsPendingAt, android.os.SystemClock.uptimeMillis())) return
        recentsPending = false; Log.d(TAG, "recents: no overview since its event: no longer waiting")
    }

    private fun enterRecents(displayId: Int, retry: Boolean = false) {
        // The window list can lag the event a little: check now, and once more shortly after.
        if (!recentsStillOpen(displayId)) {
            if (recentsDisplay == null) recentsWait()   // b19: and at the next window change or press
            if (!retry) handler.postDelayed({ enterRecents(displayId, retry = true) }, 350)
            else Log.d(TAG, "recents: event on $displayId but not on top: waiting for the window list")
            return
        }
        Log.d(TAG, "recents: enter on $displayId")
        recentsPending = false
        // Recents sends its event twice — a duplicate comes within moments; later = a new visit (a missed exit)
        val now = android.os.SystemClock.uptimeMillis()
        if (recentsDisplay == displayId && now - recentsEnteredAt < 1500) return
        recentsEnteredAt = now
        // Remember the app we came from (the card Recents opens centred on) for B.
        // Where B goes back to: what was on screen when WE opened Recents (the home screen
        // counts — Recents centres on the last app, so its card was wrong from home);
        // opened some other way → the card Recents centres on.
        val asked = recentsOrigin?.takeIf { android.os.SystemClock.uptimeMillis() - recentsOriginAt < 3000 }
        // build 18 review (E4, pF02): over the Hub = Recents came up on the screen where the Hub was in front — not the lock's
        // screen: the Hub holds the controller while it's open, the lock set aside ([onHubShown]). Asked over the Hub but up on
        // the other screen: that screen's app
        val origin = when {
            asked == null -> null
            recentsHub == displayId -> WAYFINDER_ORIGIN
            asked == WAYFINDER_ORIGIN -> displayApps[displayId] ?: HOME_ORIGIN
            else -> asked
        }
        recentsOrigin = null; recentsHub = null
        recentsFrom = when {
            origin == HOME_ORIGIN -> HOME_ORIGIN
            origin == WAYFINDER_ORIGIN -> WAYFINDER_ORIGIN          // build 18 (E4, pF02)
            origin != null -> runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(origin, 0)).toString() }.getOrNull()
            else -> null
        }
        if (recentsFrom == null) handler.postDelayed({ if (recentsFrom == null) recentsFrom = centredCard(displayId)?.contentDescription?.toString() }, 300)
        browseBusy = false; browseQueued = 0
        recentsClearAt = 0L                                     // build 18 (E8): a new visit asks again
        recentsDisplay = displayId
        updatePadWatch()                                        // dev build 17 (theme G): connected controllers' D-pads too
        // A few seconds is enough (it covers the card's app icon). b19 (MORE-D21): its cells from the one builder
        // ([HeldWords.recents]) Hints & pop-ups' Show it uses too; Off (2) shows nothing
        HeldWords.recents(AppSettings.recentsHint, ButtonNames.handLook)?.let {
            Overlays.held(Held.RECENTS, CueOrigin.Screen(displayId), emptyList(), it, at = AppSettings.recentsHintAt, compact = true) }
    }

    private fun exitRecents() {
        val d = recentsDisplay ?: return
        Log.d(TAG, "recents: exit")
        recentsDisplay = null
        updatePadWatch()
        Overlays.release(Held.RECENTS)                          // dev build 17 (WP10): only its own hint
        recentsLeftOn = d; recheckAfterRecents()                // b18j: what is in front there once Recents is gone
    }

    /** b18j (device b18v v3): the screen Recents was left on, read again once Recents is gone from it ([recheckAfterRecents]);
     *  null = nothing to read. An app or home window event for that screen settles it too. */
    private var recentsLeftOn: Int? = null

    /** b18j (device b18v v3, PPSSPP 2 of 2): Recents closed — the screen it covered is read once Recents is gone from it (now, or
     *  at the next window change: Recents may still be animating out). The app in front is tracked (an app Quickstep kept live
     *  under Recents comes back with no window event of its own: RetroArch's window was hidden under Recents and sent one when
     *  it showed again, PPSSPP's stayed visible and sent none); the home in front: nothing is tracked there. Main thread. */
    private fun recheckAfterRecents() {
        val d = recentsLeftOn ?: return
        if (recentsDisplay == d || !recentsGone(d)) return   // still (or again) Recents there, or unreadable: the next window change
        if (swapInProgress) { recentsLeftOn = null; return }
        val top = appOnDisplay(d)
        val launcher = top != null && top in launcherPackages
        val app = top != null && !launcher && Shell.isPkg(top) && top != packageName && top !in ignoredPackages && top != currentImePackage()
        when (RecentsRules.after(top, displayApps[d], launcher, app, own = top == packageName)) {
            RecentsRules.After.WAIT -> return
            RecentsRules.After.DONE -> {}
            RecentsRules.After.DROP -> {
                Log.d(TAG, "after Recents: the home on display $d — no app tracked there")
                displayApps.remove(d); onTopAppMaybeChanged()
            }
            // the app Recents was over, back without its own event: not one just opened (no route, no first-game tip)
            RecentsRules.After.TRACK -> top?.let { resolvedDisplay(it, d, fresh = false) }
            RecentsRules.After.CHECK -> displayApps[d]?.let { checkStillThere(it, d) }
        }
        recentsLeftOn = null
    }

    /** b18j (review, E4): Recents opened from the Hub over a game, the game's card closed (Y / X / a finger), B back to the Hub —
     *  the closed game stayed tracked while the Hub was open: Recents no longer clears it, the gone-window reconcile skips the
     *  screen while Recents is up and then counts the Hub's window as another one, and the read after Recents sees only the Hub.
     *  Do not disturb while playing, its performance mode, fan and lights, the panel's game card stayed on it (b18i cleared it
     *  when Recents opened, closed or not). One read of the task list (root, off the main thread) settles it: [pkg] with no
     *  activity left on [d] is gone. Unknown (no root, a failed read) or still there: kept, as before. Main thread. */
    private fun checkStillThere(pkg: String, d: Int) {
        Thread {
            val on = taskOnDisplay(pkg, d)
            handler.post {
                // still tracked there and still under Wayfinder's window: what was read is what is on that screen now
                if (on == false && !swapInProgress && displayApps[d] == pkg && appOnDisplay(d) == packageName) {
                    Log.d(TAG, "after Recents: display $d's app has no activity left there — no longer tracked")
                    displayApps.remove(d); onTopAppMaybeChanged()
                }
            }
        }.apply { isDaemon = true }.start()
    }

    /** b18j (review): whether [pkg] has an activity on display [d] in Android's activity list (root; one line) — true / false;
     *  null: unknown (no root daemon, the read failed or listed no display). [pkg] is a tracked package (Shell.isPkg). */
    private fun taskOnDisplay(pkg: String, d: Int): Boolean? {
        if (!PServiceBridge.isAvailable()) return null
        return RecentsRules.onDisplay(PServiceBridge.exec("dumpsys activity activities | awk '/^Display #/{n++; s=substr(\$2,2)} " +
            "index(\$0,\"mActivityComponent=$pkg/\") && s==\"$d\"{f=1; exit} END{print (f ? \"ON\" : (n ? \"NONE\" : \"UNREAD\"))}'"))
    }

    /** b18j: Recents — Android's overview — and what follows it. Pure (RecentsTrackingTest). */
    internal object RecentsRules {
        /** [pkg]'s window event with class [cls] is Recents' own ([own]: Wayfinder, never). */
        fun isRecents(pkg: String, cls: String, own: String): Boolean =
            pkg != own && (cls.contains("RecentsActivity") || (cls.contains("quickstep", ignoreCase = true) && cls.contains("Recents")))

        /** The top app window of a screen, read, holds [panels] overview panels: none = Recents is gone from it. */
        fun gone(panels: Int): Boolean = panels == 0

        enum class After { WAIT, DONE, TRACK, DROP, CHECK }
        /** Recents gone from a screen: [top] is the package of the app window in front there (null: unreadable), [tracked] the app
         *  tracked there, [launcher] / [app] / [own] what [top] is (a home; an app to track — not Wayfinder, the keyboard or an
         *  ignored one; Wayfinder's own window). WAIT: read again at the next window change; DONE: as it is; TRACK: [top] is the
         *  screen's app; DROP: no app; CHECK (b18j review): Wayfinder's window (Recents opened from the Hub, E4, and B back to
         *  it) hides the tracked app, whose card may have been closed in Recents — the task list says whether it is still there. */
        fun after(top: String?, tracked: String?, launcher: Boolean, app: Boolean, own: Boolean): After = when {
            top == null -> After.WAIT
            launcher -> if (tracked != null) After.DROP else After.DONE
            own && tracked != null -> After.CHECK
            !app || top == tracked -> After.DONE
            else -> After.TRACK
        }

        /** b18n (GitHub #102 b): the post-swap watch's call — [now], the package in front on the moved app's new screen, covers
         *  [moved] and the moved app is brought back: a home ([launcher]: a frontend such as iiSU answering its screen coming
         *  back), but never Recents ([recents]: that screen shows the overview; launcher3 hosts it and answers CATEGORY_HOME, yet
         *  it is the user's own — closed for the moved app, it "jumped to the previous app"). */
        fun coversMoved(now: String, moved: String, launcher: Boolean, recents: Boolean): Boolean = now != moved && launcher && !recents

        /** b18j (review): the task list's answer for an app on a screen ([taskOnDisplay]'s one line). ON: it has an activity there;
         *  NONE: the list was read (a display seen) and it has none; anything else (UNREAD, no answer, an error): unknown. */
        fun onDisplay(out: String?): Boolean? = when (out?.trim()) { "ON" -> true; "NONE" -> false; else -> null }

        /** b19: the screen with an overview panel in its top app window ([panels]: per screen read, how many); none: null. Recents
         *  is one activity, so two never both show it; if they did, the lower id (the top screen). */
        fun overviewDisplay(panels: Map<Int, Int>): Int? = panels.filterValues { it > 0 }.keys.minOrNull()

        /** b19 (R5): where B goes back to when that app is on ANOTHER screen than Recents ([recents]). [from]: B's app, by its
         *  label (as B finds its card); [apps]: each screen's tracked app's label. That screen: B closes Recents and leaves the
         *  app where it is (its card launched it onto Recents' screen: on the Thor that only brought this screen's home forward
         *  and left Recents up, stuck until Home). Null: as before (its card on Recents' own screen, the Hub, the home, none). */
        fun backElsewhere(recents: Int, from: String?, apps: Map<Int, String?>): Int? {
            if (from == null || apps[recents] == from) return null
            return apps.filter { (d, label) -> d != recents && label == from }.keys.minOrNull()
        }

        /** b19 (R1; recheck: 3 / 3 after a swap to the top, during the ask or 5 s before it): B's app is the one tracked on
         *  Recents' own screen, and a Wayfinder move put it there. Quickstep (Android's Recents) still takes the task it last saw
         *  come forward as its running one (the home, each time: a move reparents the task, and Android does not announce that
         *  as a task coming forward), so the app's card is a plain card for it: the tap brought the app forward but never ended
         *  Recents, which stayed up with no mode until Home. [from]: B's app by its label; [moved]: the package a move left on
         *  that screen (null: none, or the screen's home came since); [tracked]: the package tracked there now; [label]: a
         *  package's label (read only after a move). True: B closes Recents from that screen ([closeRecentsFrom]); Quickstep then
         *  puts it back as it was, with the app. */
        fun movedHere(from: String?, moved: String?, tracked: String?, label: (String) -> String?): Boolean =
            from != null && moved != null && moved == tracked && label(moved) == from

        /** b19 (the home with the controller on the bottom): Recents' own Back (GLOBAL_ACTION_BACK) goes to the screen with the
         *  input focus, the controller's ([ctl]). Not Recents' ([recents]): it reached the bottom home, Recents stayed up with no
         *  mode, and Home there changed nothing (that screen already showed its home). That screen: B closes Recents from it
         *  instead, and Recents' screen shows again what it showed. Null: Recents' own Back, as before (its screen's home). */
        fun backFrom(recents: Int, ctl: Int): Int? = if (ctl != recents) ctl else null

        /** b19 review: an entry still waiting for the overview ends at a read (a press, a window change) that finds it on no
         *  screen this long after the wait was last set (Recents' event, a failed check). Sooner, the window list may still be
         *  catching up with Recents (the wait's own reason); later, Recents was most likely left before its mode came on. */
        const val PENDING_MS = 2000L
        /** The wait set at [at] ends at [now] if a read finds no overview. */
        fun pendingOver(at: Long, now: Long): Boolean = now - at >= PENDING_MS

        /** b19 (Recents' B after a swap): our RECENTS asked during a move waits for it, then opens; older than this, it is dropped
         *  (asked, then put down: it must not pop up much later). */
        const val PARK_MS = 5000L
        /** While the controller's follow (its focus read or probe) still runs after the move, the parked one looks again this soon. */
        const val PARK_RETRY_MS = 100L

        /** A RECENTS parked at [parkedAt] (0: none) still waits at [now]. */
        fun parked(parkedAt: Long, now: Long): Boolean = parkedAt > 0L && now - parkedAt in 0..PARK_MS

        enum class Ask { RUN, PARK, UNPARK }
        /** Our RECENTS asked: [busy] a move runs (the [MoveGate]), [parked] one asked during it still waits. RUN: open it now;
         *  PARK: once the move is done (one buzz: taken); UNPARK: asked again while waiting, the toggle Android does (no Recents). */
        fun ask(busy: Boolean, parked: Boolean): Ask = when {
            parked -> Ask.UNPARK
            busy -> Ask.PARK
            else -> Ask.RUN
        }

        enum class AfterMove { NONE, OPEN, WAIT, DROP }
        /** A move ended, or the parked RECENTS looks again: [parkedAt] as in [parked], [busy] a move runs again (a queued swap took
         *  over, a route), [focusing] the controller's follow still reads or probes the focus (its probe taps the screen's left
         *  edge, over Recents' left card). NONE: nothing parked (opened, asked again, or the user's Home); DROP: too old; WAIT:
         *  look again; OPEN: now. */
        fun afterMove(parkedAt: Long, now: Long, busy: Boolean, focusing: Boolean): AfterMove = when {
            parkedAt <= 0L -> AfterMove.NONE
            !parked(parkedAt, now) -> AfterMove.DROP
            busy || focusing -> AfterMove.WAIT
            else -> AfterMove.OPEN
        }
    }

    /** b18g (GitHub #49): the whole screen from [ScreenSize], never this service's configuration (it follows the focus). */
    private fun recentsSize(d: Int): Pair<Float, Float>? =
        ScreenSize.real(this, d)?.let { it.x.toFloat() to it.y.toFloat() }

    private fun recentsGesture(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val d = recentsDisplay ?: return
        val (w, h) = recentsSize(d) ?: return
        val path = android.graphics.Path().apply { moveTo(x1 * w, y1 * h); lineTo(x2 * w, y2 * h) }
        val g = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, ms))
            .setDisplayId(d).build()
        val sent = injectGesture(g, object : GestureResultCallback() {
            override fun onCancelled(gd: android.accessibilityservice.GestureDescription?) { Log.w(TAG, "recents gesture cancelled") }
        }, null)
        Log.d(TAG, "recents gesture d=$d ($x1,$y1)→($x2,$y2) sent=$sent")
    }

    /**
     * Press one of Recents' own buttons by its view id (then its label), not by position:
     * the button row changes with the apps open — a fixed spot once hit "Screenshot"
     * instead of "Clear all" (2026-09-23).
     */
    private fun clickRecentsButton(viewId: String, label: String): Boolean {
        val d = recentsDisplay ?: return false
        val wins = runCatching { windowsNow()?.get(d) }.getOrNull().orEmpty()
        for (w in wins) {
            val root = w.root ?: continue
            val node = root.findAccessibilityNodeInfosByViewId(viewId).firstOrNull()
                ?: root.findAccessibilityNodeInfosByText(label).firstOrNull { it.text?.toString().equals(label, ignoreCase = true) }
                ?: continue
            var n: android.view.accessibility.AccessibilityNodeInfo? = node
            while (n != null && !n.isClickable) n = n.parent
            if (n?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        }
        Log.w(TAG, "recents: no \"$label\" button on display $d")
        return false
    }

    /**
     * Recents is the TOP app window of display [d]. (Our Hub is see-through, so Recents
     * can still be "visible" underneath it — that must not count.)
     */
    private fun recentsStillOpen(d: Int): Boolean {
        val top = runCatching { windowsNow()?.get(d) }.getOrNull().orEmpty()
            .filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer } ?: return false
        return top.root?.findAccessibilityNodeInfosByViewId("com.android.launcher3:id/overview_panel")?.isNotEmpty() == true
    }

    /** b19: the screen whose top app window shows the overview, read on every screen with [recentsStillOpen]'s test; null:
     *  none (or the window list unread). Recents' screen from the window list, never from the focus model (frozen during a
     *  swap, it names the screen being left). */
    private fun overviewDisplay(): Int? {
        val all = runCatching { windowsNow() }.getOrNull() ?: return null
        val panels = HashMap<Int, Int>()
        for (i in 0 until all.size()) {
            val top = all.valueAt(i).filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                .maxByOrNull { it.layer } ?: continue
            panels[all.keyAt(i)] = top.root?.findAccessibilityNodeInfosByViewId("com.android.launcher3:id/overview_panel")?.size ?: 0
        }
        return RecentsRules.overviewDisplay(panels)
    }

    /** b19: an entry still waiting ([recentsPending]), at a press: on the screen showing the overview. Recents has been up a
     *  while by then, so B's card (the one it centres on, when our RECENTS did not ask) is read at once: an entry at Recents'
     *  event waits 300 ms for it to settle, and this press may be that B. Main thread. */
    private fun enterPendingRecents() {
        if (recentsDisplay != null || !recentsPending) return
        val d = overviewDisplay() ?: return recentsNotFound()
        enterRecents(d)
        if (recentsDisplay == d && recentsFrom == null) recentsFrom = centredCard(d)?.contentDescription?.toString()
    }

    /** b18j: Recents is provably gone from display [d] — its top app window is read and shows no overview. An unreadable window
     *  proves nothing ([recentsStillOpen] says "not open" for it): the window list changes often while Recents is up. */
    private fun recentsGone(d: Int): Boolean {
        val top = runCatching { windowsNow()?.get(d) }.getOrNull().orEmpty()
            .filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer } ?: return false
        val root = top.root ?: return false
        return RecentsRules.gone(root.findAccessibilityNodeInfosByViewId("com.android.launcher3:id/overview_panel")?.size ?: 0)
    }

    /** The app cards in Recents (each card is a clickable view named after its app). */
    private fun recentsCards(d: Int): List<android.view.accessibility.AccessibilityNodeInfo> {
        val panel = runCatching { windowsNow()?.get(d) }.getOrNull().orEmpty().firstNotNullOfOrNull { w ->
            w.root?.findAccessibilityNodeInfosByViewId("com.android.launcher3:id/overview_panel")?.firstOrNull()
        } ?: return emptyList()
        return (0 until panel.childCount).mapNotNull { panel.getChild(it) }
            .filter { it.isClickable && !it.contentDescription.isNullOrEmpty() }
    }

    private fun centredCard(d: Int): android.view.accessibility.AccessibilityNodeInfo? {
        val cx = (recentsSize(d)?.first ?: return null) / 2
        val r = android.graphics.Rect()
        return recentsCards(d).firstOrNull { it.getBoundsInScreen(r); cx >= r.left && cx <= r.right }
    }

    /** B: back to the app we came from (Recents' own Back goes to the home screen). */
    @Volatile private var recentsFrom: String? = null
    @Volatile private var recentsOrigin: String? = null
    @Volatile private var recentsOriginAt = 0L
    private val HOME_ORIGIN = "<home screen>"   // never a package or app name
    /** Build 18 (E4, pF02): Recents opened over Wayfinder's Hub — B comes back to it (it went to the launcher: Wayfinder is
     *  never a tracked app, nor a card Recents can be told to open). */
    private val WAYFINDER_ORIGIN = "<wayfinder>"   // never a package or app name
    /** Build 18 review (E4): the screen where the Hub was in front when our RECENTS asked (null: none) — Recents coming up there
     *  covers the Hub, whatever [lockTarget] says (it named the bottom app with the Hub on top and the controller sent down). */
    @Volatile private var recentsHub: Int? = null

    /** b19 (Recents' B after a swap; the #99 rule, one move at a time): when our RECENTS asked during a move (0: none waiting).
     *  Opened inside a swap, Recents came up while the focus model and the tracked apps were still changing, the swap's tail
     *  (its focus probe, its watch) ran inside it, and its controller mode never came on: B did nothing, Back went home.
     *  Written on the main thread; [endMove] reads it on the move's thread. */
    @Volatile private var recentsParkedAt = 0L

    /** Our RECENTS, asked ([RecentsRules.ask]). Main thread. */
    private fun askRecents() {
        val now = android.os.SystemClock.uptimeMillis()
        when (RecentsRules.ask(swapInProgress, RecentsRules.parked(recentsParkedAt, now))) {
            RecentsRules.Ask.RUN -> { recentsParkedAt = 0L; openRecents() }
            RecentsRules.Ask.PARK -> {
                recentsParkedAt = now
                Log.w(TAG, "Recents asked during a move: it opens once the move is done")
                vibrateShort()
                if (!swapInProgress) handler.post(parkedRecents)   // the move ended meanwhile, before it could see this one
            }
            RecentsRules.Ask.UNPARK -> { recentsParkedAt = 0L; Log.w(TAG, "Recents asked again during the move: not opened") }
        }
    }

    /** b19: a move ended ([endMove], on its thread): a RECENTS parked during it opens now (on the main thread). */
    private fun afterMoveRecents() { if (recentsParkedAt > 0L) handler.post(parkedRecents) }

    /** b19: the parked RECENTS ([RecentsRules.afterMove]), once the move is done and the controller's follow too: its focus read
     *  or probe is posted before the move's end, and runs on the main thread, so it is counted by now. One at a time. */
    private val parkedRecents = Runnable { openParkedRecents() }
    private fun openParkedRecents() {
        handler.removeCallbacks(parkedRecents)
        val focusing = focusReadsPending > 0 || probesRunning > 0 || lockHops > 0
        when (RecentsRules.afterMove(recentsParkedAt, android.os.SystemClock.uptimeMillis(), swapInProgress, focusing)) {
            RecentsRules.AfterMove.NONE -> {}
            RecentsRules.AfterMove.WAIT -> handler.postDelayed(parkedRecents, RecentsRules.PARK_RETRY_MS)
            RecentsRules.AfterMove.DROP -> { recentsParkedAt = 0L; Log.w(TAG, "Recents asked during a move: waited too long, not opened") }
            RecentsRules.AfterMove.OPEN -> { recentsParkedAt = 0L; Log.w(TAG, "Recents asked during the move: opening it now"); openRecents() }
        }
    }

    /** Our RECENTS action: note what's on the screen being left. */
    private fun openRecents() {
        // device pass (P2-2): where the controller is ([controllerDisplay]) — "stays where you send it" before its first move
        // reads the lock's screen, as before; a page holding the controller against the lock has it
        val d = if (AppSettings.focusSticky && !lockSuspended()) lockTarget() else controllerDisplay()
        recentsOrigin = if (MainActivity.hubOn(d)) WAYFINDER_ORIGIN else displayApps[d] ?: HOME_ORIGIN
        recentsHub = listOfNotNull(PRIMARY_DISPLAY, secondDisplayId()).firstOrNull { MainActivity.hubOn(it) }
        recentsOriginAt = android.os.SystemClock.uptimeMillis()
        // b19 (R4): asked by us, the mode waits for the overview from now: Recents' own window event can be lost on its way
        // here (the service's 100 ms throttle keeps one event per type, and a Wayfinder window shown with Recents took its
        // place). It comes on at the next window change or press that finds the overview, whatever path Android took
        if (performGlobalAction(GLOBAL_ACTION_RECENTS) && recentsDisplay == null) recentsWait()
    }
    @Volatile private var lastHatX = 0

    private fun recentsGoBack() {
        val d = recentsDisplay
        val from = recentsFrom
        // build 18 (E4, pF02): opened from Wayfinder — back to the Hub on that screen, its page and focus as they were (no
        // `page` extra: the running Hub comes forward)
        if (d != null && from == WAYFINDER_ORIGIN) {
            exitRecents()
            val opened = runCatching {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                    android.app.ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle())
            }.onFailure { Log.w(TAG, "recents → Wayfinder: ${it.message}") }.isSuccess
            if (!opened) performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        // b19 (R5): B's app is on the other screen. Its card launched it onto Recents' screen: on the Thor that only brought this
        // screen's home forward and left Recents up, its animation running, until Home. Recents closes from the app's own screen
        // instead ([closeRecentsFrom]): the app stays where it is, the controller with it. The screens' labels are read only for an
        // app (b19 review: this runs in the key filter; no origin and the home never match one)
        val other = if (d != null && from != null && from != HOME_ORIGIN) RecentsRules.backElsewhere(d, from, trackedLabels()) else null
        if (other != null && closeRecentsFrom(other, "B's app is on display $other")) { exitRecents(); return }
        // b19 (R1): B's app is on Recents' own screen, but a move put it there: Quickstep never saw it come forward, its card is a
        // plain one, and the tap left Recents up until Home. Recents closes from its own screen instead: Quickstep puts that
        // screen back as it was, the app on it (Quickstep ends Recents the same way for a task that appears on either screen)
        if (d != null && RecentsRules.movedHere(from, movedOnto[d], displayApps[d], ::appLabel) &&
            closeRecentsFrom(d, "B's app was moved onto display $d")) { exitRecents(); return }
        val card = if (d != null && from != null) recentsCards(d).firstOrNull { it.contentDescription?.toString() == from } else null
        if (d != null && card != null && tapRecentsCard(d, card)) { exitRecents(); return }
        // b19 (the home, the controller on the other screen): Recents' own Back goes to the controller's screen, not Recents'.
        // Recents closes from the controller's screen instead: Recents' screen shows again what it showed, the controller stays
        val back = if (d != null) RecentsRules.backFrom(d, controllerDisplay()) else null
        if (back != null && closeRecentsFrom(back, "B's Back would go to display $back")) { exitRecents(); return }
        exitRecents()
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    /** b19 (R5): each screen's tracked app, by its label (B's card is found by its label too). */
    private fun trackedLabels(): Map<Int, String?> = displayApps.mapValues { (_, p) -> appLabel(p) }
    /** b19: an app's label, as Recents names its card; null: unknown. */
    private fun appLabel(pkg: String): String? =
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()

    /** b19 (R1): the app a Wayfinder move left on each screen ([performSwapOrSend]; b19 review: any move, a route, a pair, Open
     *  or the restore too, [launchOnDisplay]), until that screen's home comes forward (onAccessibilityEvent's launcher branch):
     *  Quickstep did not see it come forward ([RecentsRules.movedHere]). Another app there meanwhile: kept, the check also asks
     *  that the app tracked there is the moved one. The move's thread and the main thread write it. */
    private val movedOnto = ConcurrentHashMap<Int, String>()

    /** b19 (R5): the screen Recents closes from ([closeRecentsFrom]); the controller is put there once that is over
     *  ([afterRecentsCloser]). Null: none. */
    @Volatile private var recentsBackOn: Int? = null

    /** b19: Recents closes from screen [d], and what that screen shows stays as it is. Quickstep (Android's Recents) ends its
     *  animation when a task appears while it is up, and puts its own screen back as it was (b19 probe: a home started on the
     *  bottom screen, or an app started, ended a stuck visit: onTasksAppeared, then its finish; recheck: 8 / 8 from the bottom).
     *  The task that appears is an empty, see-through one of Wayfinder's ([TrampolineActivity.EXTRA_CLOSE_RECENTS]), gone once
     *  its entry is over: the app under it keeps its place and gets the screen's focus back. The task takes neither touches nor
     *  the focus (b19 review: the bars stay as the app set them, the window list never shows it). [d]: B's app's screen when it
     *  is not Recents' (R5), Recents' own when a move put B's app there (R1), the controller's when Recents' Back would go
     *  there (the home); [why] says which in the W line (no app name). True: asked. Main thread. */
    private fun closeRecentsFrom(d: Int, why: String): Boolean {
        val asked = runCatching {
            startActivity(Intent(this, TrampolineActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                .putExtra(TrampolineActivity.EXTRA_CLOSE_RECENTS, true),
                ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle())
        }.onFailure { Log.w(TAG, "recents: no close from display $d: ${it.message}") }.isSuccess
        if (asked) { recentsBackOn = d; Log.w(TAG, "recents: $why: Recents closes from there") }
        return asked
    }

    /** b19: the see-through task that closed Recents is gone ([TrampolineActivity]): the controller on its screen (B's app's,
     *  or the controller's own), or where the lock holds it. The focus should be there already (the task's start made its screen
     *  the focused one, and the app under it has the window focus again): read first, the probe only if not ([focusDisplay]).
     *  Main thread. */
    private fun afterRecentsCloser() {
        val d = recentsBackOn ?: return
        recentsBackOn = null
        if (swapInProgress) return
        if (lockHolds()) applyFocusLock(announce = false) else focusDisplay(d) { syncFocusModel() }
    }

    /** 1.4 (GitHub #68): open a card with a real tap at its centre. The accessibility click on the live tile (the app
     *  Recents was opened from) left the launcher frozen the second time; a tap, like a finger, never does. */
    private fun tapRecentsCard(d: Int, card: android.view.accessibility.AccessibilityNodeInfo): Boolean {
        val r = android.graphics.Rect(); card.getBoundsInScreen(r)
        if (r.isEmpty) return false
        val path = android.graphics.Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 40)).setDisplayId(d).build()
        return injectGesture(g, null, null)
    }

    /** dir -1 = older (cards to the left), +1 = newer. One quick fling = one card. */
    // Browsing = a drag of exactly one card that stops before lifting, so Recents snaps to
    // the neighbour. (Flings carried momentum: one could fall short — "stuck" — and one sent
    // mid-animation stacked up and skipped several. Recents refuses a11y scroll actions.)
    // Presses that arrive while a drag runs are queued, never overlapped.
    private var browseBusy = false
    private var browseQueued = 0

    private fun recentsBrowse(dir: Int) {
        if (browseBusy) { browseQueued = (browseQueued + dir).coerceIn(-3, 3); return }
        val d = recentsDisplay ?: return
        val (w, h) = recentsSize(d) ?: return
        val panel = runCatching { windowsNow()?.get(d) }.getOrNull().orEmpty().firstNotNullOfOrNull { win ->
            win.root?.findAccessibilityNodeInfosByViewId("com.android.launcher3:id/overview_panel")?.firstOrNull()
        }
        // Already at that end? (the list only offers the scroll directions it can go)
        val ids = panel?.actionList?.map { it.id }.orEmpty()
        val can = if (dir < 0) android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        if (ids.isNotEmpty() && can !in ids) { browseQueued = 0; return }
        // One card = the centred card's width + the gap (≈3.3 %).
        val r = android.graphics.Rect()
        val step = centredCard(d)?.let { it.getBoundsInScreen(r); r.width() * 1.033f }?.takeIf { it > 50 } ?: (w * 0.60f)
        val y = h * 0.48f
        // Older cards are on the left: to go left the finger drags right, and vice versa.
        val x1 = w / 2 + dir * step / 2
        val end = w / 2 - dir * step / 2
        val move = android.accessibilityservice.GestureDescription.StrokeDescription(
            android.graphics.Path().apply { moveTo(x1, y); lineTo(end, y) }, 0, 220, true)
        browseBusy = true
        fun finish() {
            browseBusy = false
            val q = browseQueued
            if (q != 0) { browseQueued = q - Integer.signum(q); handler.postDelayed({ recentsBrowse(Integer.signum(q)) }, 60) }
        }
        val cb = object : GestureResultCallback() {
            override fun onCompleted(g: android.accessibilityservice.GestureDescription?) {
                // Hold still, then lift: no release velocity → it snaps to the nearest card.
                val hold = move.continueStroke(android.graphics.Path().apply { moveTo(end, y); lineTo(end + 1, y) }, 0, 140, false)
                val sent = injectGesture(android.accessibilityservice.GestureDescription.Builder().addStroke(hold).setDisplayId(d).build(),
                    object : GestureResultCallback() {
                        override fun onCompleted(g: android.accessibilityservice.GestureDescription?) { handler.postDelayed({ finish() }, 180) }
                        override fun onCancelled(g: android.accessibilityservice.GestureDescription?) { finish() }
                    }, handler)
                if (!sent) finish()
            }
            override fun onCancelled(g: android.accessibilityservice.GestureDescription?) { finish() }
        }
        if (!injectGesture(android.accessibilityservice.GestureDescription.Builder().addStroke(move).setDisplayId(d).build(), cb, handler)) finish()
        Log.d(TAG, "recents browse $dir: drag ${step.toInt()} px")
    }

    private val recentsDowns = HashSet<ThorButton>()

    /** Buttons while Recents is open (swallowed so nothing else reacts). A release is swallowed
     *  only if its press was: a Back released just after Recents opened used to be eaten, and
     *  the button engine then thought Back was still held (a phantom swap 1 s later, Home dead
     *  — review 2026-09-25). */
    private fun recentsKey(event: KeyEvent): Boolean {
        val b0 = ButtonEngine.menuButton(event)   // Xbox style: the bottom button opens (GitHub #8)
        if (event.action == KeyEvent.ACTION_UP && b0 != null && recentsDowns.remove(b0)) return true
        // b19: an entry still waiting comes on at the first press that finds the overview, even with every window event missed
        if (event.action == KeyEvent.ACTION_DOWN && b0 != null && b0 != ThorButton.HOME) enterPendingRecents()
        val d = recentsDisplay ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !recentsStillOpen(d)) { exitRecents(); return false }
        val b = b0 ?: return false
        // build 18 (E8): any other press between the two Selects starts over
        if (event.action == KeyEvent.ACTION_DOWN && b != ThorButton.SELECT) recentsClearAt = 0L
        if (b == ThorButton.HOME) return false
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (event.repeatCount > 0) return b in recentsDowns
        recentsDowns.add(b)
        when (b) {
            ThorButton.A -> {                                                          // open the middle card
                val d = recentsDisplay
                val card = d?.let { centredCard(it) }
                // 1.4 (GitHub #68): a real tap on it, never the accessibility click (it froze Recents)
                if (d == null || card == null || !tapRecentsCard(d, card)) recentsGesture(0.50f, 0.48f, 0.50f, 0.48f, 40)
            }
            ThorButton.Y, ThorButton.X -> recentsGesture(0.50f, 0.50f, 0.50f, 0.04f, 160)   // swipe it away
            ThorButton.L1 -> recentsBrowse(-1)
            ThorButton.R1 -> recentsBrowse(1)
            ThorButton.SELECT -> recentsSelect(event, d)
            ThorButton.START -> { exitRecents(); performGlobalAction(GLOBAL_ACTION_HOME) }
            ThorButton.B, ThorButton.BACK -> recentsGoBack()
            else -> {}
        }
        return true
    }

    /** Build 18 (E8, ps-F3; decision H8): when the first Select of "close all" was pressed (0: none waiting). */
    @Volatile private var recentsClearAt = 0L

    /** Build 18 (E8, ps-F3; decision H8): Recents' "Clear all" asks twice, on every controller (the Thor's too) — one press of
     *  Select (Create on a DualSense, which a PS5 player presses by habit to capture) closed every app, an emulator's unsaved
     *  game included. The first press says so in the pressing controller's names; a second one within [ClearAll.MS] closes
     *  them all. The hint goes for the pill (a held list would cover it on its screen). */
    private fun recentsSelect(event: KeyEvent, d: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (ClearAll.second(recentsClearAt, now)) {
            recentsClearAt = 0L
            clickRecentsButton("com.android.launcher3:id/clear_all_button", "Clear all")
            return
        }
        recentsClearAt = now
        val look = ButtonNames.lookOfSrc(ExtPadsCtl.srcOfDevice(event.device))
        Overlays.release(Held.RECENTS)
        Overlays.pill("Press ${Say.btn(ThorButton.SELECT, look)} again to close all apps", CueOrigin.Screen(d), group = "recents-clear-all")
    }

    /** Build 18 (E8): the two presses of Recents' "close all" — pure (OverlayRulesTest). */
    internal object ClearAll {
        /** The second press must come this soon after the first. */
        const val MS = 2500L
        /** A press at [now] is the second one: a first one is waiting ([firstAt] > 0) and recent enough. */
        fun second(firstAt: Long, now: Long): Boolean = firstAt > 0L && now - firstAt in 0..MS
    }

    /** 1.5-beta3 (swap_touch C6): bumped by every send of the user ([focusAction], main thread); a swap reads it at its start and
     *  before its "controller goes with its app", so a send made during the move wins. [userSentTo]: that send's screen. */
    @Volatile private var userSendGen = 0
    @Volatile private var userSentTo: Int? = null

    /** Focus actions: move the controller — or, while locked, move the lock. b19 (H1a): [src] = the controller that sent it. */
    private fun focusAction(top: Boolean, src: Int = 0) {
        val target = if (top) PRIMARY_DISPLAY else secondDisplayId()
        if (deckTakes(target, src)) return
        if (deckInTheWay(target)) return
        // dfix (CMB-163): read before the send changes anything — the lock already holds it on that screen
        val said = SendWords.of(AppSettings.focusSticky,
            already = AppSettings.focusLockEnabled && target != null && lockTarget() == target && controllerDisplay() == target)
        userSentTo = target; userSendGen++   // 1.5-beta3 (swap_touch C6): a swap running now leaves the controller here ([SendWins])
        lockChosen()   // b19: the user's send, the Hub's lend ends
        // b3zd (O-Y-3): "Your combos" up on that screen steps aside (as for an app opened there, SCR-144): the controller sent
        // there is for the app under it. Kept, the sheet took the presses meant for the game, and a few Downs left the ring
        // on its "Close background apps". Only a send down: the sheet is never on the top screen (Android keeps a Presentation
        // off it), and a mark on the top would free the bottom one again
        if (!top && target != null) MainActivity.sheetAside(target)
        // Locked — or "stays where you send it": the move sets (or moves) the lock, so a
        // touch on the other screen can't pull the controller back.
        if (AppSettings.focusLockEnabled || AppSettings.focusSticky) { AppSettings.setFocusLock(true, top = top); applyFocusLock(announce = true, said = said) }
        // 1.5-beta2 (GitHub #145): a send to the bottom takes over a top lock set in the Thor's own settings (it held the buttons)
        else if (!top && aynLockOn()) {
            val to = secondDisplayId() ?: return
            Thread { synchronized(aynLockSeq) { PServiceBridge.exec("settings put system screen_focus_lock 0"); AppSettings.setAynLockByUs(false) }; handler.post { switchControllerFocus(to) } }
                .apply { isDaemon = true }.start()
        }
        else switchControllerFocus(if (top) PRIMARY_DISPLAY else (secondDisplayId() ?: return))
    }

    /** b19 (H1a): a send toward the screen Keyboard & mouse covers (not beside a game, not the guide alone) lends it the
     *  controller: the deck holds it ([app.wayfinder.deck.DeckHold]) and the game keeps its screen and its focus. Said either
     *  way (it holds it now, or why it can't: true, the controller stays). A send toward any other screen while it holds gives
     *  the controller back first (false: the send goes on as before). Only here, before [deckInTheWay]: the combos sheet's B
     *  ([giveHubTheController]) keeps the touch-only refusal (the Hub was wanted there, not the keys). */
    private fun deckTakes(target: Int?, src: Int): Boolean {
        val d = inputDeck?.takeIf { it.isShowing && !it.beside && !it.guideOnly && target != null && it.displayId == target }
        if (d == null) { app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.SENT); return false }
        val name = if (src > 0) ExtPadsCtl.pads["hidraw${src - 1}"]?.let { ExtPadsCtl.shownName(it) } else null
        app.wayfinder.deck.DeckHold.start(d, src, name)
        return true
    }

    /** b19 fix (H1a, review): a Wayfinder window is up on screen [d] (it came up: [onHubShown]; or a page was asked of it while
     *  in front: [windowAsked]). Keyboard & mouse covering that screen closes, as for the quick panel, "Make them in" and the
     *  Guide's "Full page": the Hub on the bottom, the game on top and the deck open on the bottom, Home + X or an "Open
     *  Wayfinder" combo opened the window under the deck, unseen, and [focusDisplay] gave it the controller. */
    private fun deckOffWindow(d: Int) { inputDeck?.takeIf { it.covers(d) }?.hide() }

    /** Build 18 (E5, pF18): never onto the screen Keyboard & mouse covers — it's touch-only, and the app under it got the
     *  controller unseen (the D-pad moved that app). The deck beside a game on its own screen (the guide) isn't in the way.
     *  True = [target] is covered: said, and the controller stays (review E1: the combos sheet's B asks too). */
    private fun deckInTheWay(target: Int?): Boolean {
        val d = inputDeck?.takeIf { it.covers(target) } ?: return false
        vibrateShort()
        Overlays.pill("${if (d.guideOnly) ThorAction.GUIDE.title else ThorAction.KEYBOARD.title} is touch-only: the controller stays here",
            CueOrigin.Screen(controllerDisplay()), group = "focus")
        return true
    }

    // Which display has input focus. The a11y window list can't tell (it flags a
    // focused window on EVERY display), so we model it the way Android decides
    // it: a touch on a screen moves focus there; so does our switch. The model is
    // seeded and verified from `dumpsys input` through root, off the main thread.
    @Volatile private var focusModel = PRIMARY_DISPLAY

    private fun focusedDisplayId(): Int = focusModel
    /** b3zc (U02): the last touch that moved the focus onto another screen: that screen, when (uptime ms). */
    @Volatile private var touchMove: Pair<Int, Long>? = null
    /** A new finger on [d] moves the focus there (Android's rule); a move from another screen is noted ([touchMove]). Any thread. */
    private fun touchFocus(d: Int) {
        if (focusModel != d) touchMove = d to android.os.SystemClock.uptimeMillis()
        focusModel = d
    }

    private fun rootFocusedDisplay(): Int? =
        PServiceBridge.exec("dumpsys input | grep -m1 FocusedDisplayId")
            ?.substringAfter(':')?.trim()?.toIntOrNull()

    private fun syncFocusModel() = Thread {
        rootFocusedDisplay()?.let { focusModel = it }
    }.apply { isDaemon = true }.start()

    fun switchControllerFocus(target: Int) {
        if (focusedDisplayId() == target) {
            // The model can be stale (e.g. an app launched on the other screen took focus
            // without a touch) — confirm with the real input state before skipping.
            Thread {
                val real = rootFocusedDisplay()
                handler.post {
                    if (real == null || real == target) {
                        if (real != null) focusModel = real
                        vibrateShort()
                        Overlays.pill("The controller is already on the ${screenName(target)}", CueOrigin.Screen(target), group = "focus")
                    } else { focusModel = real; switchControllerFocus(target) }
                }
            }.apply { isDaemon = true }.start()
            return
        }
        // b18g (#102 d): no second read — a move the user asked for, and the "already there" case above read the real focus
        focusDisplay(target, ifNeeded = false) { _ ->
            // Verify against the real input state (root), then update the model.
            Thread {
                val real = rootFocusedDisplay()
                if (real != null) focusModel = real
                val ok = (real ?: target) == target
                Log.d(TAG, "controller focus → display $target: ${if (ok) "OK" else "FAILED"} (input focus now $real)")
                handler.post {
                    if (ok) { vibrateShort(); Overlays.pill("Controller on the ${screenName(target)}", CueOrigin.Screen(target), group = "focus", done = true) }
                }
            }.apply { isDaemon = true }.start()
        }
    }

    /** Device pass (P2-3): every touch this service injects — the focus probe's tap below, Recents' drags and taps, the swipe
     *  combo — goes through here: it isn't a finger, so a Wayfinder page's button legend stays ([InputMode.noteSyntheticTouch]).
     *  The probe's tap hid it with no finger on the screen (the quick panel opening / closing, the controller sent away and back). */
    private fun injectGesture(g: android.accessibilityservice.GestureDescription, cb: GestureResultCallback?, h: android.os.Handler?): Boolean {
        app.wayfinder.ui.InputMode.noteSyntheticTouch()
        return dispatchGesture(g, cb, h)
    }

    /** b18g (GitHub #102 d): the probe takes the app's window focus even on the screen that already has the focus (device,
     *  2026-10-10: "Focus leaving ‹game›" → app.wayfinder → back, 75–95 ms, on each lock to the top and ~2 s after each swap).
     *  A Wine game takes that for an alt-tab (pause, menu: "like Esc"). So the real focused display is read first. Pure. */
    internal object FocusProbe {
        /** The probe is needed unless the real focused display [real] (null: unknown, pservice down) is already [want]. */
        fun needed(real: Int?, want: Int): Boolean = real != want
        /** 1.5-beta2 (GitHub #147): the bottom lock's hand-back ([reassertLock]) waits while a finger is on the bottom screen.
         *  Android cancels a real touch on a screen when an accessibility service starts a touch there (one injector per
         *  screen), so the probe's tap could cut that finger's touch short; the finger also takes the focus there by itself.
         *  [fingers]: down on the bottom panel now, [quietMs]: since its last event (3 s: a lost lift, the bottom reader's own
         *  rule). Only for a hand-back to the bottom ([target] is not [top]: "Always bottom" with the bottom screen dark goes top). */
        fun waitForBottomLift(target: Int, top: Int, fingers: Int, quietMs: Long): Boolean =
            target != top && fingers > 0 && quietMs <= 3000
        /** 1.5-beta3 (bottom_black M14): the probe's own tap asks again this long after (the same rule, just before it goes). */
        const val LIFT_RETRY_MS = 300L
    }

    /** 1.5-beta3 (bottom_black): the focus probes up now (a 6 px window each, up to 1.5 s), so the service's end takes them. */
    private val probeWindows = ConcurrentHashMap<android.view.View, android.view.WindowManager>()

    // b18g (#102 d), main thread only: the reads run one at a time, in order, so a later request is never overtaken by an
    // earlier one still reading; [probesRunning]: a probe whose tap may not have landed yet makes a read stale. One daemon
    // thread at most, gone when idle (nothing to shut down when the service stops).
    private val focusReads = java.util.concurrent.ThreadPoolExecutor(0, 1, 5, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()) { r -> Thread(r, "wf-focus-read").apply { isDaemon = true } }
    private var focusReadsPending = 0
    private var probesRunning = 0
    /** b19 (R4, device b19 n_fixes2 + probe): [applyFocusLock]'s bottom lock lifts AYN's top lock off the main thread before its
     *  focus read, and neither count above saw that hop. A Recents parked during a swap that sent the game (and the controller)
     *  to the bottom then opened 1 ms after "swap done", before the follow's pill and probe: their window events, within 100 ms
     *  of Recents' own, took its place in the service's throttle, and the controller mode never came on. The parked look
     *  ([openParkedRecents]) counts it, as a move to the top was already counted. Main thread. */
    private var lockHops = 0

    /** Raise [displayId] to input focus without touching its app (see block comment). [ifNeeded] (b18g, #102 d): first the
     *  real focused display, read off the main thread — already [displayId]: no probe, and [onDone] (true) as after one. False:
     *  the probe at once (a move the user asked for, whose "already there" case was read just before). */
    fun focusDisplay(displayId: Int, ifNeeded: Boolean = true, onDone: (Boolean) -> Unit = {}) {
        // b19 (H1a): every focus move (the Hub, Game controls, the panel, Recents, the wake) gives Keyboard & mouse's hold back first
        app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.FOCUS)
        val read = ifNeeded && PServiceBridge.cachedAvailable()   // no root, nothing to read: the probe, as before
        if (!read && focusReadsPending == 0) return runProbe(displayId, onDone)
        focusReadsPending++
        focusReads.execute {
            val real = if (read) rootFocusedDisplay() else null
            handler.post {
                focusReadsPending--
                if (!read || probesRunning > 0 || FocusProbe.needed(real, displayId)) runProbe(displayId, onDone)
                else { Log.d(TAG, "focus already on $displayId — no probe"); onDone(true) }
            }
        }
    }

    /** b18i (WI-8): each screen keeps its own focused window (Android's `config_perDisplayFocusEnabled`). The Thor: yes
     *  (`dumpsys input`, 2026-10-10: a focused window on display 4 while display 0 has the focus). Then the probe gets the
     *  window focus on its screen before any tap, and [probeDisplay]'s tap waits for it. Read once; unreadable = no. */
    private val perDisplayFocus: Boolean by lazy {
        val on = try {
            val res = android.content.res.Resources.getSystem()
            val id = res.getIdentifier("config_perDisplayFocusEnabled", "bool", "android")
            id != 0 && res.getBoolean(id)
        } catch (_: Exception) { false }
        Log.i(TAG, "focus probe: per-screen focus ${if (on) "on: its tap waits for its window focus" else "off: its tap goes at its first frame"}")
        on
    }

    private fun runProbe(displayId: Int, onDone: (Boolean) -> Unit) {
        probesRunning++
        probeDisplay(displayId) { ok -> probesRunning--; onDone(ok) }
    }

    /** The focus probe (b18g: split out of [focusDisplay]): a tiny focusable overlay on [displayId], tapped once it has the
     *  window focus there (b18i, WI-8), then removed. [onDone] comes exactly once. */
    private fun probeDisplay(displayId: Int, onDone: (Boolean) -> Unit) {
        val display = getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return onDone(false)
        val wm = createDisplayContext(display).getSystemService(android.view.WindowManager::class.java)
        val probe = android.view.View(this)
        val lp = android.view.WindowManager.LayoutParams(
            6, 6, android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // FOCUSABLE on purpose (no FLAG_NOT_FOCUSABLE): only a window that can
            // take keys makes a touch move display focus.
            android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            // 1.4: mid-height on the left edge — at the top corner it was under the status bar when one shows
            gravity = android.view.Gravity.TOP or android.view.Gravity.START; x = 0
            // b18i (leftovers, #49): the height from ScreenSize — a display context's metrics follow the process configuration
            // once it changes (the other screen's on a device whose screens differ in height; the Thor's are both 1080)
            y = ((ScreenSize.real(this@ForegroundAppService, displayId)?.y ?: 0) / 2 - 3).coerceAtLeast(0)
        }
        // 1.4 (GitHub #63): while it has the focus it decides the navigation bar — ask for it hidden when it's set
        // hidden, or it showed for a moment each time the controller moved (the quick panel opening / closing). Not
        // the status bar: a small window only controls it while the app shows it (asking hidden made it blink).
        @Suppress("DEPRECATION")
        if (NavBarGuard.navHiddenNow(this)) lp.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        var finished = false
        fun finish(ok: Boolean) {
            if (finished) return
            finished = true
            handler.postDelayed({
                try { wm.removeViewImmediate(probe) } catch (_: Exception) {}
                probeWindows.remove(probe)
                handler.postDelayed({ onDone(ok) }, 60)
            }, 40)
        }
        // b18i (WI-8, B7): the tap goes when the probe gets the window focus on its screen. That is the moment input knows
        // the probe (logged "Focus entering ‹probe›"), so the tap lands on it. A window gets the focus only once input has
        // its frame, never earlier. The probe is focusable and above apps, and each screen keeps its own focus
        // ([perDisplayFocus]), so its screen gives it the focus with no tap. Sent at its attach (View.post), the tap came
        // 8–14 ms before that 2 times in 4 on the device (b18f2) and hit the window under it. Once it was the launcher's
        // task under a translucent Hub still sliding in, and Android brought
        // that task forward over the Hub (setFocusedTask: the Hub moved to the bottom vanished). A tap on the probe moves the
        // focus and no task. Waits on an event, no fixed delay. No focus (a focusable window above it, the screen off): no
        // tap, and the safety nets end it as before.
        var tapped = false
        var liftWait = false
        fun tap() {
            if (tapped || finished) return
            if (liftWait) return
            // 1.5-beta3 (bottom_black M14): a finger landed on the bottom screen since the hand-back was asked: the probe's tap
            // there would cut that touch short (one injector per screen). It waits for the lift, 300 ms at a time, within the
            // probe's 1.5 s (the finger takes the focus there by itself)
            if (FocusProbe.waitForBottomLift(displayId, PRIMARY_DISPLAY, mtActive.size, android.os.SystemClock.uptimeMillis() - mtLastEvent)) {
                liftWait = true
                handler.postDelayed({ liftWait = false; tap() }, FocusProbe.LIFT_RETRY_MS)
                return
            }
            tapped = true
            val path = android.graphics.Path().apply { moveTo(2f, lp.y + 2f) }
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 20))
                .setDisplayId(displayId)
                .build()
            val sent = injectGesture(g, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) = finish(true)
                override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) = finish(false)
            }, handler)
            if (!sent) finish(false)
            handler.postDelayed({ finish(false) }, 800)   // safety net
        }
        // before addView: the view's own observer until it attaches, then moved to its window's (ViewTreeObserver.merge)
        probe.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus -> if (hasFocus) tap() }
        // without per-screen focus (not the Thor), a screen that doesn't have the focus gives the probe none before its tap:
        // there the tap goes at the probe's first frame, the last event this app sees before input knows the probe
        if (!perDisplayFocus) probe.viewTreeObserver.registerFrameCommitCallback { tap() }
        try { wm.addView(probe, lp) } catch (e: Exception) { Log.w(TAG, "focus probe: ${e.message}"); return onDone(false) }
        probeWindows[probe] = wm                       // 1.5-beta3 (bottom_black): gone with the service too ([dropDarkWindows])
        // safety net OUTSIDE the probe's own queue: if the window never attaches (screens off, no
        // frame) the probe would otherwise stay on screen and onDone never come
        handler.postDelayed({
            if (!tapped && !finished) Log.w(TAG, "focus probe on display $displayId: no window focus in 1.5 s — no tap")
            finish(false)
        }, 1500)
    }

    /**
     * If AYN's own long-press blank has the bottom screen off, wake it (mode 0);
     * otherwise run [orElse]. Off the input thread — it's a root round-trip.
     */
    private fun wakeAynOr(orElse: () -> Unit) {
        Thread {
            if (PServiceBridge.cachedAvailable() && aynScreenMode() == 1) {
                Log.d(TAG, "gesture: AYN bottom-off active → AYN mode 0")
                aynBothScreensOn(ScreenLog.Why.THREE_FINGER)
            } else orElse()
        }.apply { isDaemon = true }.start()
    }

    /** End of a consistent input frame: fix landing fingers' start positions. */
    private fun onTouchFrame() {
        for (t in mtActive.values) if (t.landing) { t.sx = t.x; t.sy = t.y; t.landing = false }
        if (mtActive.size > sessMaxFingers) sessMaxFingers = mtActive.size
    }

    private fun endGestureSession(now: Long) {
        // 1.5-beta3 (bottom_black, the owner: "always a way ... like double tapping it"): two quick one-finger taps, read raw (the
        // app under them still gets them: nothing is taken)
        val moved = kotlin.math.hypot(sessMoveX.toFloat(), sessMoveY.toFloat()) / sessLifted.coerceAtLeast(1)
        if (rawTaps.session(sessStart, now, sessMaxFingers, moved)) onRawDoubleTap(now)
        if (sessMaxFingers < 3) { Log.v(TAG, "gesture end: $sessMaxFingers finger(s)"); return }
        val second = secondDisplayId() ?: return
        val b = blanker ?: return
        // If the screen was blanked when the gesture began and the overlay's own
        // tap-to-wake already woke it, the gesture is spent — don't re-blank.
        val stillBlanked = b.isBlanked(second)
        if (sessBlankedAtStart && !stillBlanked) return
        val dur = now - sessStart
        val n = sessLifted.coerceAtLeast(1)
        val screenDx = sessMoveY.toFloat() / n        // screen-X = raw Y
        val screenDy = -sessMoveX.toFloat() / n       // screen-Y = 1080 − raw X
        val dist = kotlin.math.hypot(screenDx, screenDy)
        Log.v(TAG, "gesture end: mode=${AppSettings.gestureBlankMode} dur=$dur dx=${screenDx.toInt()} dy=${screenDy.toInt()} blankedAtStart=$sessBlankedAtStart still=$stillBlanked")
        when (AppSettings.gestureBlankMode) {
            BlankGesture.OFF -> {}
            BlankGesture.TAP -> if (dur < 600 && dist < 60f) {
                Log.d(TAG, "3-finger TAP (${dur}ms, ${dist.toInt()}px) → ${if (stillBlanked) "wake" else "blank/AYN-check"} 2nd screen")
                if (stillBlanked) handler.post { b.wake(second, ScreenLog.Why.THREE_FINGER) }
                else wakeAynOr { handler.post { vibrateShort(); b.blank(second, ScreenLog.Why.THREE_FINGER) } }
            }
            BlankGesture.SWIPE -> if (kotlin.math.abs(screenDy) > 150f &&
                kotlin.math.abs(screenDy) > 1.5f * kotlin.math.abs(screenDx)
            ) {
                if (screenDy > 0 && !stillBlanked) {
                    Log.d(TAG, "3-finger SWIPE DOWN (${screenDy.toInt()}px) → blank 2nd screen")
                    handler.post { vibrateShort(); b.blank(second, ScreenLog.Why.THREE_FINGER) }
                } else if (screenDy < 0 && stillBlanked) {
                    Log.d(TAG, "3-finger SWIPE UP (${screenDy.toInt()}px) → wake 2nd screen")
                    handler.post { b.wake(second, ScreenLog.Why.THREE_FINGER) }
                } else if (screenDy < 0) {
                    wakeAynOr { }   // not blanked by us — maybe by AYN's long-press
                }
            }
        }
    }

    // ── 1.5-beta3 (bottom_black): a double tap on a black bottom screen, whatever made it black ──────────
    private val rawTaps = RawTaps()
    @Volatile private var rawCheckAt = 0L

    /** The root helper saw a double tap on the bottom panel (its reader thread; [RawTaps.onDouble] decides). Wayfinder's cover
     *  wakes on it by itself: still up a moment later, it never got the touches (a window above it), so it is woken from here.
     *  No cover: one root read ([DarkFacts]) says whether the screen is dark for another reason (AYN's bottom-off, the
     *  panel's power cut, a level near 0), and only then the repair runs. Never on the main thread. */
    private fun onRawDoubleTap(now: Long) {
        if (!screenOn) return
        val second = secondDisplayId() ?: return
        val b = blanker
        val woke = b?.wokeAt(second)?.takeIf { it > 0 }?.let { now - it }
        val root = PServiceBridge.cachedAvailable()
        when (RawTaps.onDouble(b?.isBlanked(second) == true, woke, now - rawCheckAt, root)) {
            RawTaps.OnDouble.NOTHING -> {}
            RawTaps.OnDouble.BACKSTOP -> Thread {
                Thread.sleep(RawTaps.COVER_BACKSTOP_MS)
                val cover = b ?: return@Thread
                if (!cover.isBlanked(second)) return@Thread
                Log.w(TAG, "double tap on the bottom screen: its cover never got it → woken")
                cover.wake(second, ScreenLog.Why.DOUBLE_TAP)
                if (root) { rawCheckAt = android.os.SystemClock.uptimeMillis(); darkCheck(second) }
            }.apply { isDaemon = true }.start()
            RawTaps.OnDouble.CHECK -> { rawCheckAt = now; Thread { darkCheck(second) }.apply { isDaemon = true }.start() }
        }
    }

    /** One root read: dark for a reason outside Wayfinder's cover → the repair. Off the main thread. b3x review: the level is
     *  read as [bottomDarkElsewhere] reads it ([ScreenLevels.get]: the cache only while presses follow each other, else a fresh
     *  read), never the cache alone: a level AYN's slider, auto-brightness or another tool put under the dark line is seen. */
    private fun darkCheck(second: Int) {
        val line = PServiceBridge.exec(DarkFacts.CMD)
        val dark = DarkFacts.dark(DarkFacts.parse(line), ScreenLevels.get(this, second))
        Log.d(TAG, "double tap on the bottom screen: ${line?.trim()} → ${if (dark == true) "dark: repairing" else "lit"}")
        ScreenLog.darkCheck(dark, line?.trim()?.takeIf { it.isNotEmpty() })   // 1.5 (GitHub #159): the read, as it came
        if (dark == true) repairBottom()
    }

    // ── Per-app 2nd-screen policy ────────────────────────────────────
    // Applied when the app on the TOP screen changes (an app on the bottom screen
    // never blanks itself). Manual toggles and the blank gesture still override at
    // any time; the policy only re-applies on the next top-app change.
    @Volatile private var policyTopApp: String? = null
    @Volatile private var policyBlanked = false   // 2nd screen blanked BY a policy
    /** 1.5-beta3 dfix (#150 D19): the policy's cover waits for the Hub on that screen, or the Hub lifted it: applied again when
     *  the Hub is left. Main thread. */
    private var coverForHub = false
    /** 1.5-beta3 b3y (T01, R4-F1): the policy's cover waits while Game controls is open on that screen: applied when the page
     *  closes ([onGameControlsClosed]) or its session ends as the Hub ([onHubHidden]). Main thread. */
    private var coverForControls = false

    // 1.5-beta3 (GitHub #150): the top's app, else the home screen app in front with no app open (its own Keep on / Off)
    private fun topAppPolicy(): SecondScreenPolicy =
        policyApp()?.let { GameProfiles.effective(it).second } ?: SecondScreenPolicy.DEFAULT   // 1.3: per game too

    // ── GitHub #150: a home screen app's own settings ────────────────────
    // Launchers (CATEGORY_HOME answerers) are never tracked in displayApps, so their own settings were saved but never read.
    // They count only while no app is tracked on either screen (HomeScreenApps.counting): then the launcher last seen in front
    // on a screen stands in for that screen's app. A launcher left at Usual gives every reader today's answer.
    private val launcherFronts = LauncherFronts()
    private fun launcherOn(d: Int): String? = launcherFronts.on(d)?.takeIf { it in launcherPackages }
    /** #150: the home screen app whose own settings count on [d] now (none while an app is open on either screen). */
    private fun homeAppOn(d: Int): String? =   // GitHub #153: an app on a TV that shows its own content counts as the bottom's
        HomeScreenApps.counting(displayApps[PRIMARY_DISPLAY], appScreens().drop(1).firstNotNullOfOrNull { displayApps[it] }, launcherOn(d))
    /** #150: the app whose bottom-screen rule counts; the rule's value and its change key both read this. */
    private fun policyApp(): String? = displayApps[PRIMARY_DISPLAY] ?: homeAppOn(PRIMARY_DISPLAY)
    /** #150: the pad tick's last look (the screen, its top window), for its fill ([HomeScreenApps.tickFills]). */
    @Volatile private var tickTop: Pair<Int, String?>? = null
    /** fix round b4f (GitHub #150 ANR loop): the look at the homes is still owed (a start while asleep: at SCREEN_ON). Main thread. */
    private var seedOwed = false
    private var seedTries = 0
    /** fix round b4f: [seedLauncherFronts] when [WindowReadRules.seed] says so: asleep at the wake, after Wayfinder's own
     *  windows still coming. Main thread. */
    private val seedRun = object : Runnable {
        override fun run() {
            when (WindowReadRules.seed(screenOn, keyguardLocked(), ownWindowsComing(), seedTries)) {
                WindowReadRules.Seed.AT_WAKE -> { seedOwed = true; Log.i(TAG, "launcher look: asleep, at the wake") }
                WindowReadRules.Seed.AT_UNLOCK -> { seedOwed = true; Log.i(TAG, "launcher look: lock screen, at the unlock") }
                WindowReadRules.Seed.SOON -> { seedTries++; handler.postDelayed(this, WindowReadRules.SEED_RETRY_MS) }
                WindowReadRules.Seed.NOW -> { seedTries = 0; seedOwed = false; seedLauncherFronts() }
            }
        }
    }
    /** fix round b4f: a focus probe up or on its way (its read, the lock's hop off the main thread). Main thread. */
    private fun ownWindowsComing(): Boolean = probesRunning > 0 || focusReadsPending > 0 || lockHops > 0 || probeWindows.isNotEmpty()
    private fun keyguardLocked(): Boolean = getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true
    /** fix round b4f (GitHub #150 ANR loop): a start while asleep owes the look at the homes, and a window that went while
     *  the reads were held may have left an app tracked: both with the lists there, at SCREEN_ON, or at the unlock when the
     *  lock screen shows ([WindowReadRules.wakeLooksNow], review). Main thread. */
    private fun owedLooks(locked: Boolean) {
        if (!WindowReadRules.wakeLooksNow(locked)) return
        if (seedOwed) { seedOwed = false; seedTries = 0; handler.removeCallbacks(seedRun); handler.postDelayed(seedRun, LAUNCHER_SEED_MS) }
        if (readsHeld) { readsHeld = false; handler.removeCallbacks(reconcileGone); handler.postDelayed(reconcileGone, 400) }
    }

    /** #150: after a start the home already in front sends no event: one look at each screen's top window. fix round b4f:
     *  one window read for every screen (it read them all once a screen), none while it may wait ([windowsNow]: then owed). */
    private fun seedLauncherFronts() {
        if (swapInProgress) return
        var changed = false
        val all = windowsNow() ?: run { seedOwed = true; return }
        val tops = appScreens()   // GitHub #153: the TV's too when it shows its own content
            .filter { d -> displayApps[d] == null && d != recentsDisplay }
            .mapNotNull { d -> topAppIn(all.get(d))?.let { d to it } }
        // both screens read first: an app already in front (no event since the start) is tracked, so no home counts beside it
        for ((d, top) in tops) if (HomeScreenApps.seedTracks(Shell.isPkg(top), top in launcherPackages,
                top in ignoredPackages || top == currentImePackage())) resolvedDisplay(top, d, fresh = false)
        for ((d, top) in tops) if (top in launcherPackages && launcherFronts.seen(d, top)) changed = true
        if (changed) onTopAppMaybeChanged()
    }

    /** 1.5-beta3 O-TRA1 / O-TB2: a home may be in front on [screens] with no window event saying where: a home's event that
     *  named no screen ([home]: that home), or the Hub left ([home] null: any home). At each look ([HomeScreenApps.LOOKS_MS])
     *  a screen whose top window shows it gets that home's own event ([homeCameForward]); [force] runs the policy once more,
     *  at the first screen found (no caller forces since the dfix3 review: it re-applied a rule the user had overridden by
     *  hand under the Hub). Main thread. */
    private fun lookForHome(home: String?, screens: List<Int>, force: Boolean) {
        var forced = !force
        for (ms in HomeScreenApps.LOOKS_MS) handler.postDelayed({
            val busy = swapInProgress || recentsDisplay != null || recentsPending
            for (d in screens) {
                val top = appOnDisplay(d)
                if (!HomeScreenApps.homeInFront(top, top != null && top in launcherPackages, home, busy || recentsStillOpen(d))) continue
                homeCameForward(top ?: continue, d, force = !forced)
                forced = true
            }
        }, ms)
    }

    /** 1.5-beta3 O-TRA1 / O-TB2: home screen app [pkg] is in front on [d], as its own window event there says (the launcher
     *  branch of [onAccessibilityEvent]): the app tracked there is left, the home seen; then everything that follows the
     *  apps on the screens, only when something changed or [force]. */
    private fun homeCameForward(pkg: String, d: Int, force: Boolean) {
        if (swapInProgress) return
        if (d == recentsLeftOn) recentsLeftOn = null
        val changed = launcherFronts.seen(d, pkg)
        movedOnto.remove(d)
        val left = displayApps.remove(d)
        if (left != null) Log.d(TAG, "Launcher $pkg in front on display $d (looked) — clearing tracked app")
        if (left == null && !changed && !force) return
        if (force) policyTopApp = null
        onTopAppMaybeChanged()
    }

    // ── Stick lights: follow the app that has the controller ─────────────
    private var lightsApp: String? = "(unset)"  // never a package name: forces the first apply

    fun applyLights(force: Boolean = false) {
        val ctl = controllerDisplay()
        val app = displayApps[ctl]
            ?: displayApps[PRIMARY_DISPLAY] ?: homeAppOn(ctl)   // #150: with no app open, the home's own (at Usual: the usual)
        if (!force && app == lightsApp) return
        lightsApp = app
        val p = app?.let { GameProfiles.effective(it).lights } ?: LightSettings.global
        StickLights.apply(this, p)
    }

    @Volatile private var screenOn = true
    /** 1.4: the controller's lock to put back once the screens are on again (the panel closed as they went off). */
    @Volatile private var lockOnWake = false
    /** 1.4 (review): no lock — the screen the controller goes back to at the wake (the panel closed as it slept). */
    @Volatile private var focusOnWake: Int? = null

    /** No stick-light animation while the Thor sleeps. */
    private val screenPowerReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    idleOwnScreens = null   // 1.5.1 (review): a sleep can come before the next look; the first look after the wake only notes
                    ScreenLog.screensOff()                                     // 1.5 (GitHub #159)
                    endMouseMode(MouseModeRules.End.SLEEP)                     // 1.5-beta4 (item 8, H9 vi): sleep ends Mouse mode
                    app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.SCREEN_OFF)   // b19 (H1a): the controller back to the game
                    if (QuickPanelWindow.isOpen && panelTook && AppSettings.focusLockEnabled) lockOnWake = true
                    InputMonitor.send("S 0")   // the root helper rests too (GitHub #40)
                    QuickPanelWindow.close()
                    app.wayfinder.lights.StickLights.pause(); SleepEngine.onScreenOff(); GyroEngine.setScreenOn(false)
                    lowWatch()                                                 // 1.5-beta4 (D#154): no battery watch asleep
                    // the root helper's samplers (screen colour ~12/s, frame rate) sleep too
                    if (ambientPhys != null) { InputMonitor.send("A -"); ambientPhys = null }
                    if (fpsWatching != null) { InputMonitor.send("F - -"); fpsWatching = null }
                    AutoBackup.onScreenOff(this@ForegroundAppService)          // 1.5-beta3: one backup if due (off by default)
                    SoundRecorder.screenOff()                                  // 1.5-beta3 (F20): a recording with sound stops and saves
                    // b18i (D1): a game the screens' going off paused isn't one that paused itself for Game controls
                    pauseWatch = null; pauseFor = null
                    stopPadTick()
                    MainWatch.setActive(false)                                 // 1.5-beta3 (bottom_black M2): the heartbeat rests
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    onSinceStart = true                                        // fix round b4f: the window lists are there now
                    MainWatch.setActive(true)
                    // 1.5-beta3 (bottom_black M1, GitHub #73 "it came back at the lock screen"): a black cover over the lock screen
                    // hid it: every cover goes but Dock's. An app's own "Bottom screen: Off" comes back once it is unlocked
                    val km = getSystemService(android.app.KeyguardManager::class.java)
                    ScreenLog.screensOn(km?.isKeyguardLocked == true)            // 1.5 (GitHub #159)
                    blanker?.let { b ->
                        val lift = BlackCoverRules.atScreenOn(km?.isKeyguardLocked == true, b.blanked()) { Dock.holdsBlank(it, b::isBlanked) }
                        if (lift.isNotEmpty()) {
                            Log.i(TAG, "screens on at the lock screen: covers on $lift lifted")
                            lift.forEach { b.wake(it, ScreenLog.Why.LOCK_SCREEN) }
                            policyBlanked = false; idleBlanked = false; reapplyAtUnlock = true
                        }
                    }
                    InputMonitor.send("S 1")
                    NavBarGuard.poke()   // 1.3 (GitHub #23)
                    // 1.5-beta4 (D#154, review): the battery is read first (lowWatch takes the sticky reading at once), so a
                    // Thor charged while it slept ends the alert before the rings wake: no red burst
                    lowWatch()
                    app.wayfinder.lights.StickLights.resume(this@ForegroundAppService); SleepEngine.onScreenOn(); GyroEngine.setScreenOn(true)
                    WifiScanGuard.onScreenOn()                                 // 1.5-beta4: one more look at the Wi-Fi scanner
                    MemGuard.onScreenOn()                                      // 1.5.1 (ram-g): a waiting switch looks for its quiet moment
                    applyFps()     // the lights ask for the screen colour again themselves
                    kickPadTick()
                    if (lockOnWake) { lockOnWake = false; handler.postDelayed({ applyFocusLock(announce = false) }, 300) }
                    focusOnWake?.let { d -> focusOnWake = null; handler.postDelayed({ focusDisplay(d) { syncFocusModel() } }, 300) }
                    // fix round b4f (GitHub #150 ANR loop): what a start asleep owes the wake; at the unlock if locked (review)
                    owedLooks(km?.isKeyguardLocked == true)
                }
                Intent.ACTION_USER_PRESENT -> {
                    ScreenLog.unlocked()                                       // 1.5 (GitHub #159)
                    // 1.5-beta3 (bottom_black M1): unlocked after the covers were lifted at the lock screen: the app's own rule again
                    if (reapplyAtUnlock) { reapplyAtUnlock = false; reapplyTopAppPolicy() }
                    owedLooks(locked = false)   // fix round b4f (review): what the wake left for the unlock
                }
            }
        }
    }
    /** 1.5-beta3 (bottom_black M1): the covers were lifted over the lock screen; main thread. */
    private var reapplyAtUnlock = false

    // ── 1.5-beta4 item 14 (GitHub D#154): the stick rings blink red when the battery is low ──
    /** When the alert runs (pure: LightAlertTest). Main thread. */
    private val lowRule = app.wayfinder.lights.LowBatteryRule()
    private var lowWatching = false
    private var lowLast: app.wayfinder.lights.BatteryReading? = null
    /** ACTION_BATTERY_CHANGED, registered only while the switch is on and a screen is on ([lowWatch]). Its first (sticky)
     *  delivery is used, NOT skipped: a level crossed while the Thor slept shows at the wake. Plugged includes Direct power. */
    private val batteryReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { lowRead(i); lowCheck() }
    }
    /** An ACTION_BATTERY_CHANGED intent as the last reading (the receiver's, or the sticky one [lowWatch] gets back). */
    private fun lowRead(i: Intent) {
        lowLast = app.wayfinder.lights.BatteryReading(i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1),
            i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1), i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0,
            i.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, true))
    }
    /** The rule on the last reading: the alert on (again, if Stick lights came back in Features) or off. */
    private fun lowCheck() {
        val change = lowRule.update(lowLast, LightSettings.lowLevel, LightSettings.lowOn && Features.lights)
        if (change == app.wayfinder.lights.LowBatteryRule.Change.END) app.wayfinder.lights.StickLights.alertOff()
        else if (lowRule.on) app.wayfinder.lights.StickLights.alertOn(this)
    }
    /** Main thread: the receiver follows the switch and the screens (nothing of this runs while the Thor sleeps: no poll, no
     *  wake lock, no alarm). A level changed while watching is checked at once on the last reading. 1.5-beta4: besides the
     *  lid guard, Wayfinder's one look that goes on with the screens off is [WifiScanGuard]'s tick, a Handler post on uptime
     *  (no wake lock, no alarm: it runs only while the CPU is awake anyway, e.g. on USB to a computer, seen; a wall charger
     *  is not checked). */
    private fun lowWatch() {
        val want = LightSettings.lowOn && screenOn
        if (want == lowWatching) { if (want) lowCheck(); return }
        lowWatching = want
        // 1.5-beta4 (review): registerReceiver hands the sticky reading back at once: checked now, not when the receiver
        // hears it later (a wake reads the battery before the rings resume; the receiver's own copy changes nothing)
        if (want) runCatching {
            registerReceiver(batteryReceiver, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, handler,
                android.content.Context.RECEIVER_NOT_EXPORTED)?.let { lowRead(it); lowCheck() }
        } else {
            runCatching { unregisterReceiver(batteryReceiver) }
            if (!LightSettings.lowOn) lowCheck()                   // the switch off ends it
        }
    }

    /** (whole screen, left half, right half) — 1.3: each stick its side (GitHub #15). */
    @Volatile private var screenColor: IntArray? = null
    @Volatile private var sampling = false

    /**
     * Average colour of the controller's screen. From the root helper's [AmbientSampler]
     * (~12/s, raw screencap) when it runs; else the accessibility screenshot (~3/s, a
     * frame late — the rings lagged).
     */
    @Volatile private var ambientPhys: String? = null
    @Volatile private var ambientColor: IntArray? = null
    @Volatile private var ambientAt = 0L
    /** The screen the stick lights take their colour from (1.3, GitHub #33: can be fixed to one screen). */
    private fun screenColorDisplay(): Int = when (app.wayfinder.lights.StickLights.screenFrom) {
        1 -> PRIMARY_DISPLAY
        2 -> secondDisplayId() ?: focusedDisplayId()
        else -> focusedDisplayId()
    }

    private fun requestScreenColor(): IntArray? {
        val phys = getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(screenColorDisplay())?.let { ScreenCapture.physicalId(it) }
        if (Shell.isPhysId(phys) && phys != ambientPhys && InputMonitor.send("A $phys")) {
            ambientPhys = phys
            InputMonitor.ambientListener = { c, l, r -> ambientColor = intArrayOf(c, l, r); ambientAt = android.os.SystemClock.uptimeMillis() }
        }
        if (android.os.SystemClock.uptimeMillis() - ambientAt < 1000) return ambientColor
        if (!sampling) { sampling = true; handler.post { sampleScreenColor() } }
        return screenColor
    }

    private fun sampleScreenColor() {
        try {
            takeScreenshot(screenColorDisplay(), mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    try {
                        val hw = android.graphics.Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                        // A tiny copy is plenty for an average (and cheap to read back).
                        val small = hw?.let { android.graphics.Bitmap.createScaledBitmap(it, 32, 18, true) }
                            ?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                        if (small != null) {
                            fun avg(x0: Int, x1: Int): Int {
                                var rr = 0L; var gg = 0L; var bb = 0L
                                for (y in 0 until small.height) for (x in x0 until x1) {
                                    val c = small.getPixel(x, y)
                                    rr += android.graphics.Color.red(c); gg += android.graphics.Color.green(c); bb += android.graphics.Color.blue(c)
                                }
                                val n = (x1 - x0) * small.height
                                return android.graphics.Color.rgb((rr / n).toInt(), (gg / n).toInt(), (bb / n).toInt())
                            }
                            screenColor = intArrayOf(avg(0, small.width), avg(0, small.width / 2), avg(small.width / 2, small.width))
                        }
                    } catch (e: Exception) { Log.w(TAG, "screen colour: ${e.message}") }
                    finally { r.hardwareBuffer.close(); sampling = false }
                }
                override fun onFailure(errorCode: Int) { sampling = false }
            })
        } catch (e: Exception) { sampling = false }
    }

    /** 1.5-beta3 (panel rework): the apps on the screens (no home, nothing ignored) for This session's clock
     *  ([PanelSession.seen]), with the battery when they changed. */
    private fun sessionsSeen() {
        val on = displayApps.values.filter { Shell.isPkg(it) && it !in launcherPackages && it !in ignoredPackages }.toSet()
        if (on == sessionsOn) return   // only a change says anything (it notes who came and who left)
        // 1.5.1 (ram-c): a game left the screens: the memory kill log reads a few seconds later (homes are not in here)
        if (((sessionsOn ?: emptySet()) - on).any { p -> gameApps.getOrPut(p) { GameApps.isGame(this, p) } }) MemLog.gameLeft()
        sessionsOn = on
        PanelSession.seen(on, android.os.SystemClock.elapsedRealtime(), batteryPercent())
    }
    private var sessionsOn: Set<String>? = null

    /** 1.5-beta3 (panel rework): the battery's charge (%) from the sticky ACTION_BATTERY_CHANGED (no receiver kept); null = unknown. */
    private fun batteryPercent(): Int? = runCatching {
        val i = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return@runCatching null
        val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) null else level * 100 / scale
    }.getOrNull()

    private fun onTopAppMaybeChanged() {
        // 1.5.1 (ram-g): a quiet moment starts over when the apps on the screens change, or during a swap (before the swap's
        // return). Device pass: checkIdle calls this every 2 s, so a bare call here never let a quiet moment come
        MemGuard.topChanged(if (swapInProgress) null else displayApps.toSortedMap().toString())
        if (swapInProgress) return   // displayApps churns mid-swap; the watcher catches up
        QuickPanelWindow.displayId?.let { d -> if (displayApps[d] != panelOver && displayApps[d] != null) QuickPanelWindow.close() }
        NavBarGuard.poke()           // 1.3 (GitHub #23): a navigation bar that came back although hidden
        // GitHub #153: only with two screens (docked or with one, (top, nothing) would replace the Thor's own layout)
        if (!restoringLayout && ScreenRules.recordsLast(screens.layout)) Layouts.recordLast(displayApps[PRIMARY_DISPLAY], secondDisplayId()?.let { displayApps[it] })
        maybeOpenCompanion()
        SoundRecorder.appsChanged(displayApps.values.toList())   // 1.5-beta3 (F20): the recorded app gone from both screens
        applyPerf()
        applyDnd()
        applyFps()
        applyLights()
        sessionsSeen()               // 1.5-beta3 (panel rework): This session's clock
        // 1.3 (GitHub #25): the game inside an emulator counts — detected a moment later, it re-applies
        // GitHub #150: one source with topAppPolicy (a home at Usual too, so Off → Usual edited at home is seen)
        val top = policyApp()?.let { GameProfiles.activeKey(it) }
        if (top == policyTopApp) return
        // 1.5-beta3 (D-17, SCR-078): while both screens are dark on purpose an app's own bottom-screen rule waits (it woke the
        // bottom, which ended Both dark for both); it applies once they are back (policyTopApp not taken yet)
        if (!bothDarkState.policyMayAct()) return
        policyTopApp = top
        val second = secondDisplayId() ?: return
        val b = blanker ?: return
        when (val p = topAppPolicy()) {
            // 1.5-beta3 dfix (#150 D19): a home's black cover never goes over the Hub on that screen: it waits until the Hub
            // is left. A tracked app's own Off (a game started from the bottom Hub) blanks as before. dfix2 (F4): also when
            // the cover is already up: a game's Off that left the Hub under it, then the home's Off in front (coverStep)
            // b3y (T01, R4-F1): and never over Game controls open on that screen (set to Off from the page itself): it waits
            // for the page to close ([coverForControls])
            SecondScreenPolicy.BLANK -> {
                val controlsOn = controlsAt?.takeIf { MainActivity.gameControls != null && controlsReturnTo != null }
                val forControls = HomeScreenApps.controlsWait(second, controlsOn)
                when (HomeScreenApps.coverStep(
                    HomeScreenApps.coverWaits(second, hubOn, homeRule = displayApps[PRIMARY_DISPLAY] == null, controlsOn = controlsOn),
                    blanked = b.isBlanked(second), ours = policyBlanked)) {
                HomeScreenApps.Cover.WAIT -> { if (forControls) coverForControls = true else coverForHub = true; Log.d(TAG, "policy: $top → BLANK waits for the Hub / Game controls") }
                HomeScreenApps.Cover.LIFT -> { Log.d(TAG, "policy: $top → BLANK waits for the Hub / Game controls, cover lifted"); b.wake(second, ScreenLog.Why.APP_OPENED); policyBlanked = false; if (forControls) coverForControls = true else coverForHub = true }
                HomeScreenApps.Cover.BLANK -> { Log.d(TAG, "policy: $top → BLANK 2nd screen"); b.blank(second, ScreenLog.Why.APP_RULE, policyApp()); policyBlanked = true }
                HomeScreenApps.Cover.KEEP -> {}
                }
            }
            // 1.5-beta3 (decision 3, final review): docked, Dock's blank of the bottom screen stays (AYN's "turn off the screens
            // when a monitor is plugged" is the user's choice for the dock): an app's Keep on, or Usual after an app's Off, woke
            // it and Dock's re-check never blanked it again. Undocked, Dock blanks nothing: as before
            SecondScreenPolicy.KEEP_ON -> {
                if (b.isBlanked(second) && !Dock.holdsBlank(second, b::isBlanked)) { Log.d(TAG, "policy: $top → KEEP_ON, waking 2nd screen"); b.wake(second, ScreenLog.Why.APP_RULE) }
                policyBlanked = false; idleBlanked = false
            }
            SecondScreenPolicy.DEFAULT -> if (policyBlanked) {
                Log.d(TAG, "policy: $top → DEFAULT, restoring 2nd screen")
                if (b.isBlanked(second) && !Dock.holdsBlank(second, b::isBlanked)) b.wake(second, ScreenLog.Why.APP_RULE)
                policyBlanked = false
            }
        }
    }

    /** Re-apply after the user edits the policy of the app that's on top right now. */
    fun reapplyTopAppPolicy() = handler.post { policyTopApp = null; onTopAppMaybeChanged() }

    /** 1.5.1 (review): the timer's end read of the covering second screen's owner (its Keep on), off the main thread: the read
     *  for which end and the owner it found ([checkIdle]; its rule is read at use, on the main thread), and one on its way.
     *  Main thread. */
    private var idleOwnerRead: Pair<HomeScreenApps.IdleEnd, String?>? = null
    private var idleOwnerAsked = false
    /** 1.5.1 (GitHub #161, review): the app second screens ([presentationWindows]) seen on the bottom screen
     *  [idleOwnScreensOn] at the last look, by window id (null: no look yet), and a look on its way. Main thread. */
    private var idleOwnScreens: Set<Int>? = null
    private var idleOwnScreensOn = -1
    private var idleScanAsked = false

    /** 1.5.1 (GitHub #161, review): looks for an app's own screen on the bottom screen [second], on [idleReads] (the window
     *  list only, never a window's root), one look at a time; [ownScreensLanded] on the main thread. Main thread. */
    private fun lookForOwnScreens(second: Int) {
        // 1.5.1 (review): not while the screens sleep (no use to see); what shows at the wake is only noted
        if (!screenOn) { idleOwnScreens = null; return }
        if (idleScanAsked) return
        idleScanAsked = true
        try {
            idleReads.execute {
                val ids = runCatching { presentationWindows(second)?.map { it.id }?.toSet() }.getOrNull()
                handler.post { idleScanAsked = false; if (ids != null && instance === this) ownScreensLanded(second, ids) }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) { idleScanAsked = false }
    }

    /** 1.5.1 (GitHub #161, review): an app that starts showing its own screen on the bottom (a new one of [ids]) is use: "When
     *  unused" counts from now, and the timer's own cover lifts ([HomeScreenApps.timerCoverLifts]), never the user's blank,
     *  Both dark, Dock's or a top app's Off. One that stays shown is no use (an emulator shows one all the time: the timer
     *  still turns the bottom off). Wayfinder's own (the Hub's companion screen) never counts. Main thread. */
    private fun ownScreensLanded(second: Int, ids: Set<Int>) {
        val b = blanker ?: return
        if (second != idleOwnScreensOn) { idleOwnScreensOn = second; idleOwnScreens = null }
        val seen = idleOwnScreens
        val blanked = b.isBlanked(second)
        idleOwnScreens = HomeScreenApps.ownScreensSeen(seen, ids, blanked)
        if (secondDisplayId() != second || !AppSettings.idleBlankEnabled || MainActivity.companionShowing()) return
        if (!HomeScreenApps.newOwnScreen(seen, ids)) return
        idleAppAt = android.os.SystemClock.uptimeMillis()
        if (bothDarkState.policyMayAct() && HomeScreenApps.timerCoverLifts(idleBlanked, blanked,
                dock = Dock.holdsBlank(second, b::isBlanked), topOff = topAppPolicy() == SecondScreenPolicy.BLANK)) {
            Log.d(TAG, "idle: an app shows its own screen on the bottom, waking display $second")
            b.wake(second, ScreenLog.Why.WHEN_UNUSED); idleBlanked = false
        }
    }

    private fun checkIdle() {
        onTopAppMaybeChanged()  // backstop for events missed mid-swap
        if (!bothDarkState.policyMayAct()) { idleOwnScreens = null; return }   // 1.5-beta3 (D-17): Both dark is the user's; the idle timer leaves it alone (1.5.1 review: no look meanwhile, the first one after only notes)
        val second = secondDisplayId() ?: return
        val b = blanker ?: return
        // An app that asked to keep the 2nd screen on suspends the idle timer.
        // 1.5.1 (GitHub #161): the app on the bottom screen too, not only the top's (HomeScreenApps.idleKeptOn); a cover the
        // timer put up before it came (or came back) there lifts again, never the user's own blank, an Off or Dock's
        if (HomeScreenApps.idleKeptOn(topAppPolicy(), displayApps[second]?.let { GameProfiles.effective(it).second }, null)) {
            // review: never under a top app's Off (its rule found the timer's cover up and kept it: coverStep KEEP)
            if (idleBlanked && b.isBlanked(second) && !Dock.holdsBlank(second, b::isBlanked) && topAppPolicy() != SecondScreenPolicy.BLANK) {
                Log.d(TAG, "idle: an app with Keep on is on the bottom screen, waking display $second")
                b.wake(second, ScreenLog.Why.APP_RULE)
                idleBlanked = false
            } else if (!b.isBlanked(second)) idleBlanked = false
            // 1.5.1 (review): the timer's cover kept up here (under a top app's Off, or Dock's) stays the timer's. Cleared
            // anyway, nothing lifted it once the Off app left; now cleared only when it was woken or is gone
            idleOwnScreens = null   // 1.5.1 (review): no look meanwhile; the first one after only notes what is there
            return
        }
        if (!AppSettings.idleBlankEnabled) {
            if (idleBlanked) { b.wake(second, ScreenLog.Why.WHEN_UNUSED); idleBlanked = false }
            idleOwnScreens = null   // 1.5.1 (review): as above
            return
        }
        lookForOwnScreens(second)   // 1.5.1 (GitHub #161, review): an app starting its own screen on the bottom is use
        // typing with the controller on the bottom-screen keyboard / deck: no touches, but in use
        // (the black cover went over the keyboard — review 2026-09-25)
        if (keyboardOverlay?.displayId == second || inputDeck?.isShowing == true) return
        // played with the controller (a game swapped there, the quick panel, the Hub): no touches either
        if (controllerDisplay() == second) return
        // Raw evdev last-touch on the bottom screen (event5). 0 = no data yet
        // (helper not up) — never blank blindly in that case.
        val touched = InputMonitor.lastEventUptime(InputMonitor.DEV_BOTTOM_TOUCH)
        if (touched == 0L) return
        // 1.4 (Reddit): counted from the last touch only, a screen that just got an app (ES-DE's second screen, a game
        // sent there) went dark at once, and one just woken went dark again — count from its last use instead
        val now = android.os.SystemClock.uptimeMillis()
        val app = displayApps[second]
        if (app != idleApp) { idleApp = app; idleAppAt = now }
        val last = maxOf(touched, b.wokeAt(second), idleAppAt)
        val idleMs = now - last
        val threshold = AppSettings.idleBlankSeconds * 1000L
        if (!b.isBlanked(second)) {
            if (idleMs >= threshold) {
                // 1.5.1 (GitHub #161): an app whose second screen covers the bottom (its activity elsewhere) and says Keep on
                // counts as use. Read only here, at the timer's end: the owner's read is a call into its app (frontOf's note);
                // a kept screen is looked at again one full time later, not every 2 s. An unknown owner ("") never counts
                // 1.5.1 (review): that read waits on the owner's app (2 s on a busy emulator, the GitHub #159 stalls): made on
                // [idleReads], one at a time, it lands as [idleOwnerRead] for this very end (the screen, its app, its last use:
                // [HomeScreenApps.IdleEnd]). The next check uses it, all of the above looked at again by then
                val end = HomeScreenApps.IdleEnd(second, app, last)
                val read = idleOwnerRead?.takeIf { it.first == end }
                when (HomeScreenApps.idleOwnerStep(fits = read != null, asked = idleOwnerAsked)) {
                    HomeScreenApps.OwnerStep.WAIT -> return
                    HomeScreenApps.OwnerStep.ASK -> {
                        idleOwnerAsked = true
                        try {
                            idleReads.execute {
                                val got = runCatching { presentationOwner(second)?.takeIf { it.isNotEmpty() } }.getOrNull()
                                handler.post { idleOwnerAsked = false; idleOwnerRead = end to got }
                            }
                        } catch (e: java.util.concurrent.RejectedExecutionException) { idleOwnerAsked = false }
                        return
                    }
                    HomeScreenApps.OwnerStep.USE -> idleOwnerRead = null
                }
                // 1.5.1 (review): the owner only was read; its rule is read now, so an edit made since the read counts
                val cover = read?.second?.let { GameProfiles.effective(it).second }
                if (HomeScreenApps.idleKeptOn(null, null, cover)) { idleAppAt = now; idleBlanked = false; return }
                Log.d(TAG, "idle ${idleMs}ms ≥ ${threshold}ms → auto-blank display $second")
                b.blank(second, ScreenLog.Why.WHEN_UNUSED); idleBlanked = true
            } else idleBlanked = false
        } else if (HomeScreenApps.timerCoverLifts(idleBlanked, blanked = true, dock = Dock.holdsBlank(second, b::isBlanked),
                topOff = topAppPolicy() == SecondScreenPolicy.BLANK) && idleMs < threshold && !AppSettings.wakeDoubleTap) {
            // A touch arrived after our auto-blank (backstop; the overlay's own
            // tap-to-wake usually beats us to it) → wake.
            // 1.5.1 (review): only the timer's own cover, never under a top app's Off or Dock's blank (a Keep on app that
            // left the bottom restarts the count, it is no touch); a real tap still wakes through the cover's own tap-to-wake
            Log.d(TAG, "touch after auto-blank → wake display $second")
            b.wake(second, ScreenLog.Why.WHEN_UNUSED); idleBlanked = false
        }
    }

    /** 1.3 (GitHub #17): AYN's virtual mouse on / off — its own setting (the Keyboard & mouse deck has the
     *  same switch); once on, clicking a stick makes it the pointer. */
    /** 1.3: the game's gyro paused / back on — the deck's chip, as an action. */
    private fun toggleGyro() {
        if (GyroEngine.configuredForCurrent == null) {
            // dev build 16 (theme F): the combo as the controller in hand says it (this app's own combos), none when off
            val gc = Say.combo(ThorAction.GAME_CONTROLS, ButtonNames.handLook, buttonHost.currentApp())
            Overlays.pill("No gyro for this game: set it up in Game controls" + (gc?.let { " ($it)" } ?: "") + ", then Gyro",
                CueOrigin.Press(ButtonNames.handSrc), group = "gyro"); return
        }
        val off = !GyroEngine.pausedByUser
        GyroEngine.setPausedByUser(off)
        Overlays.pill(if (off) "Gyro off" else "Gyro on", CueOrigin.Press(ButtonNames.handSrc), group = "gyro", done = true)
    }

    /** D-21: a media action from a combo or the AYN button (controller [src]): the key, and a pill when nothing plays. */
    fun mediaKey(code: Int, src: Int) = MediaNow.press(this, code) {
        handler.post { Overlays.pill(MediaNow.NOTHING_PLAYING, CueOrigin.Press(src), group = "media") }
    }

    private fun toggleAynMouse() = Thread {
        val on = runCatching { android.provider.Settings.System.getInt(contentResolver, "global_gamepad_to_mouse_mode", 0) == 1 }.getOrDefault(false)
        PServiceBridge.exec("settings put system global_gamepad_to_mouse_mode ${if (on) 0 else 1}")
        handler.post {
            // 1.5-beta4 (item 8): one pointer at a time: AYN's on ends Wayfinder's Mouse mode (AYN takes the face buttons)
            if (!on && MouseMode.on) endMouseMode(MouseModeRules.End.AYN_ON)
            vibrateShort()
            // D-4: "Mouse mode off" only confirms (done); "on" says how to use it, so it always shows
            Overlays.pill(if (on) "Mouse mode off" else "Mouse mode on: click L3 or R3 to make that stick the pointer",
                CueOrigin.Press(ButtonNames.handSrc), group = "mouse", done = on)
        }
    }.apply { isDaemon = true }.start()

    /**
     * 1.5-beta4 (item 8, GitHub #155, D#111; H9): Wayfinder's own Mouse mode on / off ([MouseMode]): every connected
     * controller moves one pointer. On: AYN's mouse mode off if it was on (one pointer), the input layer on at once wherever
     * "Where Game controls work" says ([PadLayerCtl.mouseMode]), every controller on the Thor's controls ([ExtPadsCtl.refreshOwn]),
     * the tick now. [src]: the controller whose press it is (its names in the pill). Main thread.
     */
    private fun toggleMouseMode(src: Int) {
        if (MouseMode.on) { endMouseMode(MouseModeRules.End.TURNED_OFF, src); return }
        MouseMode.set(true)
        app.wayfinder.deck.DeckSettings.init(this)                      // Pointer speed (Keyboard & mouse's)
        Thread {
            val ayn = runCatching { android.provider.Settings.System.getInt(contentResolver, "global_gamepad_to_mouse_mode", 0) == 1 }.getOrDefault(false)
            if (ayn) PServiceBridge.exec("settings put system global_gamepad_to_mouse_mode 0")
        }.apply { isDaemon = true }.start()
        PadLayerCtl.mouseMode(this, true)
        ExtPadsCtl.refreshOwn(this)
        kickPadTick()
        vibrateShort()
        val look = ButtonNames.lookOfSrc(src)
        // 1.5-beta4 (fix round; 2026-12-03): the triggers the remap really binds and the stick clicks that turn it off,
        // in the pressing controller's own words (RT / LT, ZR / ZL, R2 / L2; LS + RS or L3 + R3)
        Overlays.pill(MouseModeRules.pillWords(look), CueOrigin.Press(src), group = "mouse")
        if (!ExtPadsCtl.isOn(this) && otherGamepadConnected())
            handler.postDelayed({ if (MouseMode.on) Overlays.pill(MouseModeRules.HANDLES_OFF, CueOrigin.Press(src), group = "mouse2") }, 2500)
    }
    /** 1.5-beta4 (item 8): Mouse mode ends ([end]): every held click let go, the pointer device gone (its arrow with it), the
     *  layer back to what it was when [end] says so, every controller's own controls back. Main thread; nothing when off. */
    private fun endMouseMode(end: MouseModeRules.End, src: Int = ButtonNames.handSrc) {
        val dropped = MouseMode.takeDropped()
        if (!MouseMode.on && !dropped) return
        MouseMode.set(false)
        // 1.5-beta4 (E1): at every end, Mouse mode's controls go first (no stick or trigger makes a new move, wheel or click),
        // then what it holds is let go and "R" follows on the engine's thread, after the last of it (sent from here, "R"
        // went ahead of a held click's up, and that up made a new Trackpad that stayed). The tick sets the app's controls.
        ExtEngine.remap = null
        ExtEngine.releaseAll { app.wayfinder.deck.VirtualInput.releaseMouse() }
        PadLayerCtl.mouseMode(this, false, end)
        if (end != MouseModeRules.End.SERVICE_GONE) ExtPadsCtl.refreshOwn(this)
        // the tick now, only where the layer goes back to its own way (Turn Wayfinder off stopped the tick on purpose).
        // 1.5-beta4 (rc2 review): not at sleep. The tick waits for the wake (the screen-off receiver stops it), and nothing is
        // loaded asleep: the controls stay cleared (above) until the wake's tick sets the app's. A new spec sent to wfpad at
        // screen off made it press again on the copy what was still held (a trigger's key could wake the Thor) and say where
        // the sticks were (a game's mouse stick then made a new Trackpad asleep)
        if (end.restoresLayer && end != MouseModeRules.End.SLEEP) kickPadTick()
        if (end.says) { vibrateShort(); Overlays.pill(MouseModeRules.OFF, CueOrigin.Press(src), group = "mouse", done = true) }
    }
    /** A game controller Android sees that isn't the Thor's own (AYN's 2020 pads) nor virtual: one Wayfinder could read. */
    private fun otherGamepadConnected(): Boolean = runCatching {
        android.view.InputDevice.getDeviceIds().any { id ->
            android.view.InputDevice.getDevice(id)?.let { d -> !d.isVirtual && d.vendorId != 0x2020 &&
                (d.sources and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD } == true }
    }.getOrDefault(false)

    /** 1.5-beta2 (Q1, GitHub D#127, #3): the Guide button's tap for the game on controller [src]'s own pad
     *  ([ButtonEngine.pressGuideOnPad]). No pad to press on (Game controls off here, no controller of its own): a pill says
     *  where to turn them on; never Android's Home in its place. Main thread. */
    private fun guideButton(src: Int) {
        if (buttonEngine?.pressGuideOnPad(src) == true) return
        Overlays.pill("No Guide button here: Game controls are off for this app (${Say.path(NavCards.LAYER)})",
            CueOrigin.Press(src), group = "guide")
    }

    /** 1.3: sleep like the power button — through the root bridge, else Android's lock action
     *  (which also turns the screens off; for devices without AYN's bridge). */
    private fun sleepNow() = Thread {
        if (PServiceBridge.isAvailable()) PServiceBridge.exec("input keyevent KEYCODE_SLEEP")
        else handler.post { performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }
    }.apply { isDaemon = true }.start()

    /** 1.5.1 (GitHub D165): power off from the panel ("Power off" tile, two presses): Android's clean shutdown through the
     *  root bridge (`svc power shutdown`, a clean shutdown), else Android's own power menu, which asks itself. */
    private fun powerOffNow() = Thread {
        Log.d(TAG, "power off: from the panel (bridge ${PServiceBridge.isAvailable()})")
        if (PServiceBridge.isAvailable()) PServiceBridge.exec("svc power shutdown")
        else handler.post { performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) }
    }.apply { isDaemon = true }.start()

    // ── AYN's native screen mode ─────────────────────────────────────────
    // Long-press on the AYN button makes AYN's assistant blank a screen with its
    // own touch-swallowing overlay ("primaryScreenTopLayout"), recorded in
    // Settings.System `dual_screen_display_mode`: 0 both on, 1 bottom off, 2 top
    // off. Waking via Wayfinder resets it to 0, so our gesture/toggle also undo AYN's blank.
    // 1.5 (GitHub #159): read and written in one place ([AynMode]): read directly first, else through the system service
    // (the old note here said apps can't read it; AYN's System keys are readable by apps); each write
    // of 0 says why in the Screen log; [AynModeWatch] undoes AYN's bottom-off as it comes on.
    private fun aynScreenMode(): Int = AynMode.read(this) ?: 0

    private fun aynBothScreensOn(why: ScreenLog.Why) { AynMode.bothOn(why) }

    /** QA2 (users: "bottom screen stuck black, touch still works"): what can leave the bottom screen dark without
     *  Wayfinder's blank — its panel's power cut underneath Android (DRM connector off: another app or tool), AYN's own
     *  bottom-off mode, or a brightness near 0. Root reads; null = can't tell. */
    private fun bottomDarkElsewhere(second: Int): Boolean? {
        if (!PServiceBridge.cachedAvailable()) return null
        // 1.5-beta3 (bottom_black): the panel's power and AYN's mode in one read ([DarkFacts]), the level as before; one
        // threshold ([ScreenLevels.DARK_BELOW]) for this and the repair
        return DarkFacts.dark(DarkFacts.parse(PServiceBridge.exec(DarkFacts.CMD)), ScreenLevels.get(this, second))
    }

    /** Undo everything that can keep the bottom screen dark: our blank, AYN's bottom-off, a cut panel power, a near-0
     *  brightness. 1.5-beta3 (bottom_black M6 / M7 / M12): a bottom screen with no app window at all gets its home; the level
     *  at Wayfinder's lowest is lifted too; then it reads again and says what it found ([BottomRepair.said]): "back on" only
     *  when nothing reads dark any more. Still dark: the pill (on the top screen) says to lock the Thor and wake it (GitHub
     *  #73's way back), then to let it cool. The cover goes on its own thread: no wait on the main thread. */
    private fun repairBottom() = Thread {
        val second = secondDisplayId() ?: return@Thread
        val coverWasUp = blanker?.isBlanked(second) == true
        blanker?.wake(second, ScreenLog.Why.REPAIR)
        val root = PServiceBridge.cachedAvailable()
        var stillDark: Boolean? = null
        var homeTried = false; var homeOk = false
        if (root) {
            if (aynScreenMode() != 0) aynBothScreensOn(ScreenLog.Why.REPAIR)
            val phys = getSystemService(DisplayManager::class.java).getDisplay(second)?.let { ScreenCapture.physicalId(it) }
            if (phys != null) PServiceBridge.runEntryPoint(this, "DisplayPowerTool", phys, "2")
            ScreenLevels.get(this, second)?.let { if (ScreenLevels.atFloor(it)) ScreenLevels.set(this, second, ScreenLevels.REPAIR_LEVEL) }   // b3x review: by its %, not a float compare
            if (BottomRepair.wantsHome(anyAppWindowOn(second), homeKnown = launcherFronts.on(second) != null,
                    sheetOver = MainActivity.companionDisplay() == second)) {
                homeTried = true
                homeOk = runCatching { goHomeOnDisplay(second) }.getOrDefault(false)
                Log.i(TAG, "bottom screen repair: no app window there → its home (${if (homeOk) "opened" else "none"})")
                // b3y (T45): a home opened there takes Android's focus: the lock goes back to its screen
                if (homeOk) handler.postDelayed({ if (AppSettings.focusLockEnabled) applyFocusLock(announce = false) }, 150)
            }
            Thread.sleep(BottomRepair.RECHECK_MS)
            stillDark = bottomDarkElsewhere(second)
        }
        val said = BottomRepair.said(root, coverWasUp, stillDark, homeTried, homeOk)
        Log.i(TAG, "bottom screen repaired: $said")
        when (said) {
            BottomRepair.Said.BACK_ON -> Overlays.pill("Bottom screen back on", CueOrigin.Screen(second), done = true)
            // the bottom may be dark: these go on the top screen
            BottomRepair.Said.STILL_DARK -> Overlays.pill(BottomRepair.STILL_DARK, CueOrigin.Screen(PRIMARY_DISPLAY))
            BottomRepair.Said.NO_ROOT -> Overlays.pill(BottomRepair.NO_ROOT, CueOrigin.Screen(PRIMARY_DISPLAY))
            BottomRepair.Said.HOME_SAID -> {}   // goHomeOnDisplay said why
        }
        // 1.5 (GitHub #159): what it found after, in the Screen log (the panel's power and AYN's mode, as read). After the
        // pill (fix 2026-12-06a, R6): this root read never holds the answer back
        ScreenLog.repair(said, if (root) PServiceBridge.exec(DarkFacts.CMD)?.trim()?.takeIf { it.isNotEmpty() } else null)
    }.apply { isDaemon = true }.start()

    /** 1.5-beta3 (bottom_black M12): any app's window (a home, the Hub, a game) is listed on [d]; null: unreadable. */
    private fun anyAppWindowOn(d: Int): Boolean? = try {
        windowsNow()?.get(d)?.any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
    } catch (e: Exception) { null }

    /** 1.5-beta3 (bottom_black M5): AYN's own bottom-off (mode 1) found on while Wayfinder has the AYN button: AYN's long press,
     *  its way back, is Wayfinder's then. At an AYN press (at most every [AYN_OFF_EVERY_MS]) and once at the start. */
    // 1.5 (GitHub #159): the watch ([AynModeWatch]) undoes it as it comes on; these stay as its backstops (a change it missed).
    // One path for all: the dock, the drawer's grace, the loop guard and the pill are [AynModeWatch]'s (the press, as in beta3,
    // undoes it whatever the drawer's grace and the loop guard say: [AynOffRules.decide]). The 2 s slot is spent
    // only by a check that runs (a skipped one left the next press unchecked)
    @Volatile private var aynOffCheckAt = 0L
    private fun checkAynBottomOff(src: Int, start: Boolean = false) {
        if (!AppSettings.aynButtonOurs) return
        val now = android.os.SystemClock.uptimeMillis()
        if (!start && now - aynOffCheckAt < AYN_OFF_EVERY_MS) return
        aynOffCheckAt = now
        AynModeWatch.check(if (start) AynModeWatch.Source.START else AynModeWatch.Source.AYN_PRESS, src)
    }

    /** Blank/wake the second (non-primary) screen — OLED black overlay, tap to wake. */
    private fun toggleSecondScreen(): Boolean {
        val b = blanker ?: DisplayBlanker(this).also { blanker = it }
        refreshDisplays()
        val second = secondDisplayId()
            ?: return false.also { Log.w(TAG, "No second display to blank") }
        vibrateShort()
        // build 18 (review): the top dark by our hand ("Top screen off / on", the panel's "Bottom screen only"): the top
        // comes back as the bottom goes — never both screens dark (the mirror of [toggleTopScreen])
        if (currentScreenMode() == 2) { handler.post { applyScreenMode(1) }; return true }
        // 1.5-beta3 (decision 3, SCR-219): docked, the bottom screen Dock blanked stays dark (woken, Dock's re-check never
        // blanks it again) and the press says why. Undocked, Dock blanks nothing: as before
        if (Dock.holdsBlank(second, b::isBlanked)) {
            // final review: during Both screens dark the press ends it, as undocked (there the bottom woke and both came back);
            // the pill would show on the top, under Both dark's black. endBothDark keeps Dock's blank
            if (bothDark) { handler.post { endBothDark() }; return true }
            Overlays.pill("Docked: the bottom screen stays off", CueOrigin.Press(ButtonNames.handSrc)); return true
        }
        // If AYN's own long-press blank is active, "toggle" means wake it.
        Thread {
            // not ours but dark anyway (AYN's bottom-off, a panel switched off by another app, brightness 0): the press
            // brings it back — never blanks a screen the user already sees as black (QA2)
            if (!b.isBlanked(second) && bottomDarkElsewhere(second) == true) {
                Log.d(TAG, "bottom screen dark without our blank → repairing instead of blanking")
                repairBottom()
            } else handler.post { b.toggle(second, ScreenLog.Why.TOGGLE) }
        }.apply { isDaemon = true }.start()
        return true
    }

    /** Build 18 (GitHub #91): blank / wake the TOP screen — the quick panel's "Bottom screen only" (a tap on it wakes it
     *  too). With one screen there's nothing to show the rest on: the only screen is never blanked. */
    private fun toggleTopScreen(): Boolean {
        refreshDisplays()
        secondDisplayId() ?: return false.also { Log.w(TAG, "No second display — the top screen stays on") }
        vibrateShort()
        handler.post { applyScreenMode(if (currentScreenMode() == 2) 0 else 2) }
        return true
    }

    /** 1.5-beta3 (GitHub D#146): "Both screens dark" — both screens black (an OLED pixel off: no burn-in) while the game
     *  keeps running, and the Thor kept awake while they are (Android's sleep would pause the game). A tap on either screen
     *  or the same combo brings both back, and Stay awake back to what it was. Only on purpose: never bound by default, and
     *  the other screen actions keep their rule (never both dark). */
    // 1.5-beta3 (D-17): its state in one pure holder (BothDarkTest); [bothDark] reads it (kept for the code that reads it)
    private val bothDarkState = BothDark()
    private val bothDark: Boolean get() = bothDarkState.on
    private fun toggleBothDark(): Boolean {
        val b = blanker ?: DisplayBlanker(this).also { blanker = it }
        refreshDisplays()
        vibrateShort()
        handler.post {
            if (bothDark) { endBothDark(); return@post }
            // docked (decision 3, SCR-083): whether the bottom screen is Dock's blank now, for the end
            // GitHub #153: the panel (what Dock blanks), the same id as the bottom screen with two screens
            bothDarkState.start(awakeNow = stayAwake?.isHeld == true, bottomDock = Dock.holdsBlank(panelBottomId, b::isBlanked))
            setStayAwake(true)
            b.blank(PRIMARY_DISPLAY, ScreenLog.Why.BOTH_DARK)
            secondDisplayId()?.let { b.blank(it, ScreenLog.Why.BOTH_DARK) }
        }
        return true
    }
    /** Both back (a tap woke one: the other follows), Stay awake as it was or as the user set it meanwhile (D-17). Main thread. */
    private fun endBothDark() {
        if (!bothDark) return
        val awake = bothDarkState.end()
        blanker?.let { b ->
            b.wake(PRIMARY_DISPLAY, ScreenLog.Why.BOTH_DARK)
            // 1.5-beta3 (decision 3, SCR-083): docked, a bottom screen Dock blanked before both went dark stays dark (woken,
            // Dock's re-check never blanks it again). Undocked, Dock blanks nothing: both wake as before
            // GitHub #153: the panel, not the feature view: a TV plugged in meanwhile leaves no bottom screen to features, and
            // the bottom blanked here would stay black after unplugging. With two screens the same id as before
            val panel = panelBottomId
            if (!(bothDarkState.bottomWasDock && Dock.holdsBlank(panel, b::isBlanked))) panel?.let { b.wake(it, ScreenLog.Why.BOTH_DARK) }
        }
        setStayAwake(awake)
    }

    /**
     * Build 18 (GitHub #83): "Turn Wayfinder off" — for games that refuse to run beside an accessibility service. The
     * service turns itself off the way Android's settings do ([onDestroy] puts the rest back), and stays off: it's no
     * longer listed, so [ServiceWatch] leaves it alone. One press in Wayfinder turns it back on ([Setup.enableService]).
     */
    private fun turnOff() {
        if (turningOff) return                          // a second press while it goes
        turningOff = true
        Setup.markOffByUser(this)
        // the tick's follow() would start the input layer again before we go (it flips after 1.5 s); 1.5.1 (#159): and a read
        // on its way lands nowhere
        stopPadTick()
        endMouseMode(MouseModeRules.End.WAYFINDER_OFF)  // 1.5-beta4 (item 8): before the layer pauses
        PadLayerCtl.pauseForOff(this)                   // AYN's own controller comes back; the mode is kept
        Overlays.pill("Wayfinder is off: open Wayfinder to turn it back on", CueOrigin.Press(ButtonNames.handSrc))
        Log.i(TAG, "turned off by the user")
        // the pill's shortest time on screen (it goes with the service). Refused: Wayfinder carries on (the layer wanted again,
        // the one tick restarted)
        handler.postDelayed({ runCatching { disableSelf() }.onFailure {
            Log.w(TAG, "disableSelf: $it"); turningOff = false; Setup.clearOffByUser(this@ForegroundAppService)
            PadLayerCtl.resumeAfterOff(this@ForegroundAppService, send = true)
            kickPadTick() } }, 1500)
    }
    private var turningOff = false

    /** Keep the second screen awake / allow it to sleep again. */
    /**
     * "Stay awake": the screens don't time out. Both screens share ONE power state, so
     * this is the whole Thor. A screen wake lock — the old 1-px FLAG_KEEP_SCREEN_ON overlay
     * was ignored by Android (measured 2026-09-23: asleep after the timeout anyway; it only
     * looked fine on the charger with "Stay awake while charging" on).
     */
    private var stayAwake: PowerManager.WakeLock? = null
    private fun setStayAwake(on: Boolean) {
        if (on == (stayAwake?.isHeld == true)) return
        if (on) {
            @Suppress("DEPRECATION")
            stayAwake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE, "Wayfinder:stay-awake")
                .apply { setReferenceCounted(false); acquire() }
        } else { runCatching { stayAwake?.release() }; stayAwake = null }
        Log.d(TAG, "stay awake ${if (on) "ON" else "OFF"}")
    }

    private fun toggleKeepAwakeSecond(): Boolean {
        vibrateShort()
        // 1.5-beta3 (D-17, SCR-079): while both screens are dark the lock stays held (the game would sleep); the press is the
        // user's choice for after, and the end of Both dark keeps it (it put back the state from before, undoing it)
        if (bothDarkState.on) {
            val on = bothDarkState.toggleAwake()
            AppSettings.rememberKeepBottom(on)    // no pill: both screens are black (it would light one)
            return true
        }
        val on = stayAwake?.isHeld != true
        setStayAwake(on)
        AppSettings.rememberKeepBottom(on)
        return true
    }

    /** b18g (GitHub #99): one move at a time — a swap, a layout (an app pair, Open), a route — and ONE swap asked for while a
     *  move runs, kept and done right after it. A quick swap back was dropped without a word (device, 2026-10-10: the second
     *  of two swaps 1.4–3 s apart, 5 / 5; done at 4 s). One atomic state: a swap queued just as the move ends is never left
     *  waiting for a move that doesn't come, and nothing gets in between a move and the swap waiting for it. Pure:
     *  MoveGateTest. */
    internal class MoveGate {
        enum class Ask { RUN, QUEUED, REFUSED }
        private val state = java.util.concurrent.atomic.AtomicInteger(FREE)
        val busy: Boolean get() = state.get() != FREE
        /** A layout or a route: only when nothing runs, never queued. True: claimed — end it with [end]. */
        fun claim(): Boolean = state.compareAndSet(FREE, RUNNING)
        /** A swap: [Ask.RUN] now (claimed), [Ask.QUEUED] for right after the running move, [Ask.REFUSED] when one waits already. */
        fun askSwap(): Ask {
            while (true) {
                when (state.get()) {
                    FREE -> if (state.compareAndSet(FREE, RUNNING)) return Ask.RUN
                    RUNNING -> if (state.compareAndSet(RUNNING, WAITING)) return Ask.QUEUED
                    else -> return Ask.REFUSED
                }
            }
        }
        /** The running move ended. True: the waiting swap takes over now (still claimed — end it with [end] too); false: free. */
        fun end(): Boolean {
            while (true) {
                when (state.get()) {
                    WAITING -> if (state.compareAndSet(WAITING, RUNNING)) return true
                    RUNNING -> if (state.compareAndSet(RUNNING, FREE)) return false
                    else -> return false                       // not claimed: nothing to end
                }
            }
        }
        private companion object { const val FREE = 0; const val RUNNING = 1; const val WAITING = 2 }
    }

    // Run on background thread so Thread.sleep doesn't block the main thread.
    // Trampoline activities need the main thread free to execute their onCreate.
    // b18g (#99): busy, it waits for the running move (one buzz: taken) — a third is refused, with a pill. W lines: release
    // keeps them, so a device log tells a refused swap from one never asked for.
    private fun startSwapInBackground(): Boolean = when (moveGate.askSwap()) {
        MoveGate.Ask.RUN -> { runSwap(null); true }
        MoveGate.Ask.QUEUED -> { Log.w(TAG, "Swap in progress — queued, it runs right after"); vibrateShort(); true }
        MoveGate.Ask.REFUSED -> { Log.w(TAG, "Swap in progress and one already queued — ignoring"); sayStillMoving(); false }
    }

    /** One swap on its own thread. [ctlHint]: where the swap just before left the controller (a queued swap: that swap's
     *  follow is still on its way, the focus model not updated yet); null: read it. */
    private fun runSwap(ctlHint: Int?) {
        Thread {
            var ctlAfter: Int? = null
            try {
                ctlAfter = performSwapOrSend(ctlHint)
            } catch (e: Exception) {
                // An uncaught exception on this thread would kill the whole
                // process (and the accessibility service with it).
                Log.e(TAG, "Swap failed: ${e.javaClass.simpleName}: ${e.message}", e)
            } finally {
                endMove(ctlAfter)
            }
        }.start()
    }

    /** Every move's end (swap, layout, route — their `finally`): the swap waiting for it starts now, the gate still claimed,
     *  so no route or layout gets in between; else the gate is free. [ctlAfter]: where a swap left the controller. */
    private fun endMove(ctlAfter: Int? = null) {
        if (!moveGate.end()) return afterMoveRecents()   // b19: free, a RECENTS asked during the move opens (a queued swap: it waits)
        if (instance !== this) { Log.w(TAG, "queued swap dropped — the service stopped"); return }
        Log.w(TAG, "queued swap — starting it now")
        runSwap(ctlAfter)
    }

    /** A move the gate can't take: said, not dropped without a word (b18g, #99). */
    private fun sayStillMoving() {
        handler.post { Overlays.pill("Still moving the apps: try again in a moment", CueOrigin.Press(ButtonNames.handSrc), group = "move") }
    }
    private val clearBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun startClearInBackground(): Boolean {
        if (!clearBusy.compareAndSet(false, true)) { Log.w(TAG, "Clear already in progress"); return false }
        vibrateShort()
        Thread {
            try { clearInProgress = true; clearBackgroundApps() }
            catch (e: Exception) { Log.e(TAG, "Clear failed: ${e.message}", e) }
            finally { clearInProgress = false; clearBusy.set(false) }
        }.apply { isDaemon = true }.start()
        return true
    }

    // Remove background app tasks like Recents' "Clear all", but keep the
    // launcher, this app, and whatever is currently on each screen.
    private fun clearBackgroundApps() {
        scanAllDisplayApps()
        val keep = HashSet<String>().apply {
            addAll(ignoredPackages)      // systemui, self, odin assistants, launchers
            addAll(launcherPackages)
            add(packageName)
            addAll(displayApps.values)   // apps currently shown on the two screens
        }
        val csv = keep.joinToString(",")
        Log.d(TAG, "Clear keep=[$csv] (${csv.length} chars)")
        fun run() = when {
            PServiceBridge.isAvailable() -> PServiceBridge.runEntryPoint(this, "RecentsTool", csv)
            RootHelper.isAvailable() -> RootHelper.runEntryPoint(this, "RecentsTool", csv)
            else -> null
        }
        // One retry: a missing answer isn't a refusal (the bridge can be busy).
        val out = run()?.takeIf { it.startsWith("OK") || it.startsWith("ERR") }
            ?: run { Thread.sleep(400); run() }
        if (out?.contains("OK") == true) {
            Log.i(TAG, "Clear background apps: $out")
        } else {
            // No privileged backend: best-effort background-process kill (weak; a
            // no-op against other apps on Android 14+, but harmless).
            if (BuildConfig.DEBUG) Log.w(TAG, "Clear via backend failed ($out); best-effort fallback")
            try {
                val am = getSystemService(ActivityManager::class.java)
                am.runningAppProcesses?.forEach { p ->
                    p.pkgList?.forEach { pkg -> if (pkg !in keep) am.killBackgroundProcesses(pkg) }
                }
            } catch (e: Exception) { Log.d(TAG, "fallback clear: ${e.message}") }
        }
    }

    // Self is added in onServiceConnected via packageName (survives applicationId
    // suffixes, e.g. debug builds)
    /** The keyboard app in use (Gboard…): its window must never become "the app on the screen" —
     *  per-app combos off, perf, lights and DND followed it (review 2026-09-25). Cached 5 s. */
    private var imeCache: Pair<Long, String?> = 0L to null
    private fun currentImePackage(): String? {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - imeCache.first > 5000) imeCache = now to runCatching {
            android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')
        }.getOrNull()
        return imeCache.second
    }
    private val ignoredPackages: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { addAll(listOf(
        "com.android.systemui",
        "com.odin.gameassistant",
        "com.odin.dualscreen.assistant",
        // Dialogs shown INSIDE an app's task (permission prompts, choosers): the app
        // underneath is still the one on that screen (they broke Swap/Send and pairs).
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "android",
    )) }
    private val DIALOG_PACKAGES = setOf("com.android.permissioncontroller", "com.google.android.permissioncontroller", "android")
    private val launcherPackages: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    // ── lifecycle ────────────────────────────────────────────────────────

    override fun onServiceConnected() {
        super.onServiceConnected()
        TouchTaps.service = this                         // 1.5-beta3 (GitHub D#116): gamepad-to-touch
        SoundRecorder.attach(this)                       // 1.5-beta3 (F20): the recording with sound

        // THIS is why back button wasn't intercepted before:
        // canRequestFilterKeyEvents in XML sets the CAPABILITY but the
        // FLAG must also be enabled for the system to deliver key events.
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED   // + removals: see [reconcileGone]
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = flags or
                    AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 100
        }

        ignoredPackages.add(packageName)
        historyHooks()                                           // 1.5-beta3 (step P): the panel's history, if it is on
        Setup.clearOffByUser(this)                               // build 18 (GitHub #83): on again, however it was turned on
        app.wayfinder.deck.InputDeckOverlay.undoLeftover(this)   // 1.4 (GitHub #53)
        handler.postDelayed({ Dock.start(this) }, 1500)          // a TV / monitor: controllers + screens
        blanker = DisplayBlanker(this).also { b ->
            // 1.4 (Reddit): the controller stayed on the bottom screen when it went dark (3 fingers, the AYN button,
            // the auto-off) — you had to touch the top screen. AYN's own blank moved it; so do we.
            b.onBlanked = { d -> if (d != PRIMARY_DISPLAY && controllerDisplay() == d) handler.postDelayed({
                // woken again meanwhile, or the top is dark too (build 18, review: nothing lit to go to)
                if (!b.isBlanked(d) || b.isBlanked(PRIMARY_DISPLAY)) return@postDelayed
                val alwaysBottom = AppSettings.focusLockEnabled && !AppSettings.focusSticky && !AppSettings.focusLockTop
                if (alwaysBottom) { darkLockedBottom = true; focusDisplay(PRIMARY_DISPLAY) { syncFocusModel() } }
                else focusAction(top = true)
            }, 150)
            // build 18 (GitHub #91): the mirror — the TOP screen went dark ("Top screen off / on", the panel's "Bottom screen
            // only"): the controller goes to the bottom one, if that one is on. "Always top" keeps it (AYN's lock pins it there)
            else if (d == PRIMARY_DISPLAY && controllerDisplay() == d) handler.postDelayed({
                val second = secondDisplayId() ?: return@postDelayed
                if (!b.isBlanked(d) || b.isBlanked(second)) return@postDelayed   // woken again meanwhile, or the bottom is dark too
                val alwaysTop = AppSettings.focusLockEnabled && !AppSettings.focusSticky && AppSettings.focusLockTop
                // 1.5-beta4 (R10): what the move changed, so the top's wake can undo it ([topWoke]); a send that didn't go
                // (Keyboard & mouse in the way) moved nothing
                if (!alwaysTop) {
                    val before = lockNow(); val gen = userSendGen
                    focusAction(top = false)
                    if (userSendGen != gen) darkTopMove = ControllerScreen.DarkTopMove(before, lockNow(), userSendGen)
                }
            }, 150) }
            b.onWoken = { d -> if (bothDark) handler.post { endBothDark() }      // 1.5-beta3 (D#146): one woken, both back
                Dock.blankWoken(d)   // decision 3 (final review): a woken Dock blank is gone; a later blank there is the user's
                if (d == PRIMARY_DISPLAY) darkTopMove?.let { m -> darkTopMove = null; handler.postDelayed({ topWoke(m) }, 150) }   // 1.5-beta4 (R10)
                if (d != PRIMARY_DISPLAY && darkLockedBottom) { darkLockedBottom = false; handler.postDelayed({ applyFocusLock(announce = false) }, 150) } }
        }
        // 1.5-beta3 (bottom_black): a crash never leaves a black cover up (the crash dialog can wait): the covers go first, on
        // their own thread, then the crash goes on as before. Once per process
        if (!crashHookSet) {
            crashHookSet = true
            val before = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                runCatching { DisplayBlanker.removeEverywhere(300) }
                if (before != null) before.uncaughtException(t, e) else throw e
            }
        }
        // the bottom screen's id may change (a screen added or gone): the covers follow ([refreshDisplays])
        runCatching { getSystemService(DisplayManager::class.java).registerDisplayListener(screensWatch, handler) }
        MainWatch.started()                            // 1.5 (rc3 device nit): no "busy" line for Wayfinder's own start
        MainWatch.setActive(screenOn)                  // 1.5-beta3 (bottom_black M2): the main thread's heartbeat (logs only)
        handler.postDelayed({ checkAynBottomOff(0, start = true) }, 5_000)   // bottom_black M5: once at the start (backstop)
        focusCue?.dismissAll()                         // a reconnect must not orphan the old cue's pills
        // dev build 17 (WP10): the one overlay host — on the one controllerDisplay(), the displays that exist now
        focusCue = FocusCue(this, ctlDisplay = { controllerDisplay() },
            live = { getSystemService(DisplayManager::class.java).displays.map { it.displayId }.toSet() }).also { Overlays.host = it }
        keyboardOverlay = app.wayfinder.keyboard.KeyboardOverlay(this)
        inputDeck = app.wayfinder.deck.InputDeckOverlay(this)
        app.wayfinder.lights.LightSettings.init(this)
        app.wayfinder.lights.StickLights.screenSampler = { requestScreenColor() }
        app.wayfinder.lights.StickLights.screenStop = { if (ambientPhys != null) { InputMonitor.send("A -"); ambientPhys = null } }
        // 1.3: a launcher / frontend installed while Wayfinder runs is known at once
        runCatching {
            registerReceiver(packagesReceiver, android.content.IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package")
            })
        }
        registerReceiver(screenPowerReceiver, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)   // 1.5-beta3 (bottom_black M1)
        })
        // 1.5-beta4 (review): started while the Thor sleeps (the service came back): asleep from the start, as at SCREEN_OFF
        // (no battery watch, no ring writes, no gyro) until SCREEN_ON. The receiver above hears every change from here on
        screenOn = getSystemService(android.os.PowerManager::class.java)?.isInteractive ?: true
        if (!screenOn) { app.wayfinder.lights.StickLights.pause(); GyroEngine.setScreenOn(false); MainWatch.setActive(false) }
        onSinceStart = screenOn   // fix round b4f: asleep, no window read on the main thread until the wake ([windowsNow])
        // 1.5-beta4 (D#154): the low battery alert follows its switch and level (the Stick lights page)
        LightSettings.onLowChanged = { handler.post { lowWatch() } }
        handler.postDelayed({ applyLights(force = true) }, 1500)
        screenshotter = Screenshotter(this)
        AppSettings.init(this)
        // 1.5.1 (ram-b): a lighter, staggered start (RestartRules): three non-essential starts wait 3 s, longer after repeated
        // memory closes (its line goes in the Screen log just below)
        val start = StartGuard.begin(this)
        // 1.5 (GitHub #159): the Screen log (after the settings: its start line names whose the AYN button is), then the watch
        // on AYN's screen mode and the screens' power
        ScreenLog.init(this)
        ScreenLog.started(BuildConfig.VERSION_NAME, AppSettings.aynButtonOurs)
        if (start.quiet) ScreenLog.lightStart(start.kills, start.deferMs / 1000)   // 1.5.1 (ram-b)
        // 1.5.1 (ram-c): what Android closed for memory, read 20 s after the start (the Screen log)
        MemLog.start(this, launchers = { launcherPackages.toSet() }, isGame = { p -> gameApps.getOrPut(p) { GameApps.isGame(this, p) } })
        AynModeWatch.start(this)
        // fix round 12-03f: the first battery check after AppSettings.init (it loads Features): lowWatch reads the sticky
        // reading at once, and before it Features.lights was still its default (on), so Stick lights off got a red flash
        lowWatch()
        ControlsStore.init(this)
        buttonEngine = ButtonEngine(buttonHost)  // settings available even if the UI was never opened
        AppConfigStore.init(this)
        LinkedVolume.init(this)                         // 1.5.1 (ram-b): settings now, its start in deferredStart
        Layouts.init(this)                             // BEFORE anything records a layout
        PerfProfiles.restoreIfLeftOver(this)            // Undo an override left by a crash
        // 1.4.1 (GitHub #79): the user's saturation back after AYN's own boot value (twice: AYN applies it late)
        handler.postDelayed({ Saturation.restore(this) }, 20_000); handler.postDelayed({ Saturation.restore(this) }, 60_000)
        PerfProfiles.keepCustomFan(this)                // 1.3: a Custom fan survives performance changes
        ButtonNames.init(this)                          // 1.3 (GitHub #27)
        SleepEngine.start(this)                         // Sleep & standby
        DirectAuto.start(this)                          // 1.5.1 (disc): Rest the battery by itself (does nothing while Off)
        MemGuard.start(this)                            // 1.5.1 (ram-g): Gentler memory killer (Help & status)
        SpeakerTune.init(this)                          // 1.5.1 (ram-b): settings now (panel and EQ calls need them)
        // 1.5.1 (ram-b): linked volume, the Wi-Fi scan guard and the speaker fix a few seconds later ([deferredStart]);
        // onDestroy's removeCallbacksAndMessages cancels it, each start is idempotent
        handler.postDelayed({ deferredStart() }, start.deferMs)
        // "Keep the bottom screen on" survives restarts (the holder overlay doesn't).
        if (AppSettings.keepBottomOn) setStayAwake(true)
        maybeRestoreLayoutAtBoot()
        // Probe privileged backends so they're ready even if the UI was never opened
        PServiceBridge.probeAsync()
        RootHelper.probeAsync()
        // Global raw-input monitor (root evdev) → touch-idle, gestures, chords
        PadLayerCtl.init(this)
        PadLayerCtl.resumeAfterOff(this)           // build 18 (review): on again in the same process — the layer is wanted again
        PadLayerCtl.onEmergencyOff = {
            handler.post { endMouseMode(MouseModeRules.End.EMERGENCY) }    // 1.5-beta4 (item 8): the pointer goes too
            // dev build 17 (WP11): its place from the registry (it named More options — the card isn't there any more). dev build
            // 17 (WP9): "Game controls" (the input layer is Help's word); the combo in the Thor's names, or the docked
            // controller's (critique F1)
            Overlays.pill("Game controls off (${Say.emergencyCombo(this@ForegroundAppService)} held). Back on: " +
                Say.path(NavCards.LAYER, inWayfinder = true), CueOrigin.System)
        }
        PadLayerCtl.onLayerFailed = { why ->
            Overlays.pill("Game controls couldn't start ($why): your controller works as usual. Try again in " +
                Say.path(NavCards.HELP_LAYER, inWayfinder = true), CueOrigin.System)
        }
        InputMonitor.gatedListener = { t, c, v, src -> onGatedEvent(t, c, v, src) }
        InputMonitor.softBackListener = { buttonEngine?.replayWentSoft() }   // 1.5-beta4 review: the Thor's Back went as Android's
        // b19 (H1a): Keyboard & mouse holding the controller — its pills (on the deck's screen), and the end of a hold that went
        // with its wfpad (a new one starts with none)
        // b3za (Z5-S1): about the deck's window ([CueOrigin.Window]: its pill at the bottom, E9), not over its header's "B back to the game"
        app.wayfinder.deck.DeckHold.say = { text, d -> handler.post { vibrateShort(); Overlays.pill(text, d?.let { CueOrigin.Window(it) } ?: CueOrigin.Screen(controllerDisplay()), group = "focus") } }
        // b19 fix (H1a): the router's ledger goes with the wfpad, held or not (layerGone), then the hold ends with its pill
        PadLayerCtl.onHoldGone = { app.wayfinder.deck.DeckHold.layerGone() }
        // b18o: turbo buttons the hand holds — the input layer's and a controller's ("TU"), and the app's own (ExtEngine)
        InputMonitor.turboListener = { c, v, at, src -> onTurboLine(c, v, at, src) }
        ExtEngine.turboSink = { src, b, held, at -> buttonEngine?.onTurbo(b, held, ExtPadsCtl.srcOfGated(src), at, ButtonEngine.TURBO_APP) }
        InputMonitor.extListener = { c, v -> ExtEngine.onExt(c, v) }
        InputMonitor.stickListener = { s, x, y -> ExtEngine.onStick(s, x, y) }
        ExtEngine.display = { controllerDisplay() }
        ExtEngine.perform = { a, src -> Companion.perform(a, src) }   // dev build 17: a controller's "→ Android Back" on its pad
        ExtEngine.padRemap = { src -> ExtPadsCtl.ownRemaps[src] }
        // a controller gone (or the helper): its combos' state and stick flicks go too — dev build 17: its AYN press, its D-pad
        ExtPadsCtl.onGone = { src -> gatedFlicks.remove(src); padHatX.remove(src); buttonEngine?.gone(src); handler.post { aynPresses.remove(src)?.cancel() } }
        // dev build 17 (theme G): a connected controller's AYN button and its watched D-pad
        ExtPadsCtl.aynListener = { src, down -> handler.post { padAyn(src, down) } }
        ExtPadsCtl.watchListener = { raw, t, c, v -> onPadWatched(raw, t, c, v) }
        GyroEngine.init(this)
        GameProfiles.init(this)
        PadProfiles.init(this)                     // dev build 16 (WP4): the older own controls moved in before the first tick
        runCatching { GameProfiles.dropPlain() }   // 1.4: untouched game copies left by a crash or an update
        // A full restore restarted Wayfinder (Backup.restartApp): back to where the user was
        if (Backup.reopenAfterRestore(this)) handler.postDelayed({
            runCatching { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("page", HubPage.HELP)) }
            Overlays.pill("Backup restored", CueOrigin.System, done = true)
        }, 1500)
        InputMonitor.onHelperConnected = {
            handler.post { fpsWatching = null; ambientPhys = null; applyFps(); applyLights(force = true) }
            InputMonitor.send(if (screenOn) "S 1" else "S 0")
            // 1.5.1 (review): a process that already said what it wants says it again after a link drop (a "G off" sent
            // while the link was down was lost); a new process never sends G off at connect
            if (PadLayerCtl.wanted || PadLayerCtl.ownState) PadLayerCtl.apply(this)
            ExtPadsCtl.apply(this)                  // external controllers
        }
        // The helper may ALREADY be connected (the app was opened before this service — a fresh
        // install — or the service restarted while the helper lived): its "connected" moment is
        // past, so tell it now. Without this the input layer never started after setup.
        if (InputMonitor.connected) InputMonitor.onHelperConnected?.invoke()
        // fix round b4f: asleep, the tick waits for SCREEN_ON as after a SCREEN_OFF (it reads the controller's screen's windows)
        if (screenOn) handler.post(padProfileTick)
        InputMonitor.start(this)
        installGestureListener()                        // Blank gesture, focus chord
        syncFocusModel()
        // 1.5-beta2 (GitHub #145): AYN's lock watched (the Controller page's line), read once now
        runCatching { contentResolver.registerContentObserver(android.provider.Settings.System.getUriFor(AynLockRules.KEY), false, aynLockWatch) }
        readAynLock()
        // Re-apply a saved lock. fix round b4f (GitHub #150 ANR loop): asleep, at the wake ([WindowReadRules.lockAtStart]): its
        // focus probe is a focusable window, and its focus event waited on a main thread stuck in a window read
        if (WindowReadRules.lockAtStart(screenOn)) applyFocusLock() else lockOnWake = true
        handler.postDelayed(idleWatcher, idleCheckMs)  // Auto-off idle timer
        refreshDisplays()
        detectLaunchers()
        // GitHub #150: the home already in front sends no event: one look ([seedLauncherFronts]); fix round b4f: through
        // [seedRun], asleep at the wake, after Wayfinder's own windows
        seedTries = 0; handler.removeCallbacks(seedRun); handler.postDelayed(seedRun, LAUNCHER_SEED_MS)
        postPersistentNotification()
        instance = this
        isRunning = true                // b3y (T34): before announceHub, whose sheet now needs it
        MainActivity.announceHub()
        Log.d(TAG, "Connected — displays: $availableDisplayIds, flags: ${serviceInfo.flags}, ignored: $ignoredPackages")
    }

    override fun onInterrupt() {}

    /** 1.5.1 (ram-b): the starts [onServiceConnected] leaves for later ([RestartRules]): 3 s after every start, longer after
     *  repeated memory closes, so a restart does not stack them on a game's load. Each is idempotent. Main thread. */
    private fun deferredStart() {
        if (instance !== this) return   // a newer instance runs its own
        LinkedVolume.start(this)                        // Volume keys move both screens
        WifiScanGuard.start(this)                       // 1.5-beta4: Android's stuck Wi-Fi scanner (Sleep & standby)
        SpeakerTune.start(this)                         // speaker fix (replaces the external DSP)
    }

    /** 1.5-beta3 (bottom_black): the screens' changes (a TV plugged or gone, a screen re-made): the covers follow them. */
    private val screensWatch = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { refreshDisplays() }
        override fun onDisplayRemoved(id: Int) { refreshDisplays() }
        override fun onDisplayChanged(id: Int) {}
    }

    /** 1.5-beta3 (bottom_black): every window of this service that can be black or unseen on a screen goes with it: the black
     *  covers (and their catchers) and a focus probe still up. Main thread. */
    private fun dropDarkWindows() {
        runCatching { blanker?.wakeAll(ScreenLog.Why.STOPPING) }
        runCatching { blanker?.removeAll(200) }
        for ((v, wm) in probeWindows.entries.toList()) runCatching { wm.removeViewImmediate(v) }
        probeWindows.clear()
    }

    /** 1.5-beta3 (bottom_black): unbound (turned off in Settings, Turn Wayfinder off, an update): nothing black stays. */
    override fun onUnbind(intent: Intent?): Boolean {
        dropDarkWindows()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        TouchTaps.reset(); TouchTaps.close(); if (TouchTaps.service === this) TouchTaps.service = null
        super.onDestroy()
        runCatching { stayAwake?.release() }; stayAwake = null
        keyboardOverlay?.hide()
        inputDeck?.hide()
        QuickPanelWindow.close()
        runCatching { unregisterReceiver(screenPowerReceiver) }
        runCatching { unregisterReceiver(packagesReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }; lowWatching = false   // 1.5-beta4 (D#154): always
        // every timer of this instance (the 500 ms profile tick, idle watcher, reconcilers…) and every
        // listener pointing at it: a rebound service must never run beside a dead one
        handler.removeCallbacksAndMessages(null)
        stopPadTick(); tickReads.shutdownNow()          // 1.5.1 (#159): a read on its way lands nowhere
        // The shared hooks are cleared ONLY if no newer instance took over: Android can create the
        // new service before this one's onDestroy runs (a rebind), and clearing them then killed
        // every combo of the new one (release test 2026-09-24).
        val current = instance === this
        if (current) {
            // review (privacy 2): a recording with sound doesn't run on without this service's stops (screen off, app gone,
            // the combo); its notification's Stop and the screen-off stop in RecordService stay as well
            if (SoundRecorder.active) SoundRecorder.stop(RecordStop.ERROR)
            // only when no newer instance took over (it had already started them: stopping here
            // killed its linked volume, and its lights — review 2026-09-25)
            LinkedVolume.stop()
            WifiScanGuard.stop()                                         // 1.5-beta4 review: no root look, no moved thread, no Restart once off
            MemGuard.stop()                                              // 1.5.1 (ram-g): timers only, the bind stays (never a revert)
            // 1.5-beta4 (D#154): the low battery alert ends first (only here: a newer instance may be running it)
            LightSettings.onLowChanged = null
            app.wayfinder.lights.StickLights.alertOff()
            // Leave the sticks as AYN's own settings say, not on our last effect.
            app.wayfinder.lights.StickLights.apply(this, app.wayfinder.lights.LightProfile())
            InputMonitor.listener = null; InputMonitor.gatedListener = null; InputMonitor.extListener = null; InputMonitor.stickListener = null
            InputMonitor.softBackListener = null                                                       // 1.5-beta4 review
            InputMonitor.turboListener = null; ExtEngine.turboSink = { _, _, _, _ -> }                 // b18o
            InputMonitor.onHelperConnected = null; InputMonitor.fpsListener = null; InputMonitor.ambientListener = null
            ExtPadsCtl.onGone = null; ExtPadsCtl.aynListener = null; ExtPadsCtl.watchListener = null
            ExtPadsCtl.setWatch(false)                                  // dev build 17: nobody reads them any more
            app.wayfinder.lights.StickLights.screenSampler = null; app.wayfinder.lights.StickLights.screenStop = null
            PadLayerCtl.onEmergencyOff = null
            PadLayerCtl.onLayerFailed = null
            PadLayerCtl.onHoldGone = null; app.wayfinder.deck.DeckHold.say = { _, _ -> }   // b19 (H1a) (the deck's hide ended any hold)
            AynGate.release(0, "gone with the service")                  // 1.5-beta3 step M (F5)
            endMouseMode(MouseModeRules.End.SERVICE_GONE)                 // 1.5-beta4 (item 8): never left on, no pointer left
            ExtEngine.releaseAll(); GyroEngine.follow(null, null)
            // the root helper outlives us (same process): stop its samplers, give every app the plain
            // pad, and put back performance / Hz / DND (review 2026-09-25: they kept running)
            InputMonitor.send("A -"); InputMonitor.send("F - -")
            // 1.5-beta3 review fix (step P): the 10-minute history's thread stops with us (it kept reading every 5 s, screen
            // off too, and held this dead service through its hooks); a new instance starts it again (historyHooks)
            PanelHistory.gameInFront = { false }; PanelHistory.fpsNow = { null }
            PanelHistory.stop()
            DirectAuto.stop()                       // 1.5.1 (disc): Direct power back if it holds it (clears its playing hook)
            PadLayerCtl.setProfile("")
            ExtPadsCtl.setGameProfile("")
            PerfProfiles.apply(this, null, null, null)
            val perfPrefs = getSharedPreferences("thor_perf", MODE_PRIVATE)
            if (perfPrefs.getBoolean("dnd_by_us", false)) Thread {
                val zen = runCatching { android.provider.Settings.Global.getInt(contentResolver, "zen_mode") }.getOrDefault(0)
                if (zen == 1) PServiceBridge.exec("cmd notification set_dnd off")
                perfPrefs.edit().putBoolean("dnd_by_us", false).apply()
            }.apply { isDaemon = true }.start()
            brightnessWorker.shutdown()
            MainWatch.setActive(false)                                  // 1.5-beta3 (bottom_black M2)
            AynModeWatch.stop(); ScreenLog.stopped()                    // 1.5 (GitHub #159)
        }
        runCatching { getSystemService(DisplayManager::class.java).unregisterDisplayListener(screensWatch) }
        dropDarkWindows()                                               // 1.5-beta3 (bottom_black): covers, catchers, probes
        // Don't leave AYN's native lock on once Wayfinder isn't managing it.
        // 1.5-beta2 (GitHub #145): only Wayfinder's own (a top lock set in the Thor's settings stays)
        if (current) runCatching { contentResolver.unregisterContentObserver(aynLockWatch) }
        // b3x review (swap_touch C3): a top-lock arming still in flight (its thread, a focus callback posted after the timers
        // went) stops at its check, and the mark is read inside the block: an arming can't land after the write off
        ++focusLockGen
        if (current)
            Thread { synchronized(aynLockSeq) { if (AppSettings.aynLockByUs) { PServiceBridge.exec("settings put system screen_focus_lock 0"); AppSettings.setAynLockByUs(false) } } }.start()
        // Note: InputMonitor is process-scoped and idempotent — we deliberately do
        // NOT stop it here. The a11y service can be unbound/rebound while the process
        // lives; tearing the socket down and rebinding races into "address in use".
        // The root helper self-exits when this process dies (its socket closes).
        if (current) { instance = null; isRunning = false; MainActivity.serviceGone() }   // b3y (T34): no "Your combos" sheet while off
        // dev build 17 (WP10): this instance's cues go with it; the host is cleared only if it is still ours
        focusCue?.let { if (Overlays.host === it) Overlays.host = null; it.dismissAll() }
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(1)
    }

    private fun postPersistentNotification() {
        val channelId = "thor_wayfinder_svc"
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(channelId) == null) {
            val channel = NotificationChannel(
                channelId, "Wayfinder Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Keeps Wayfinder running for your combos and screens" }
            nm.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Wayfinder")
            .setContentText(L10n.t("Running: open Wayfinder for settings"))       // 1.5-beta3 step K (F28)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        nm.notify(1, notification)
    }

    // ── foreground tracking (per-display) ────────────────────────────────

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            if (event.windowChanges and AccessibilityEvent.WINDOWS_CHANGE_REMOVED != 0) {
                handler.removeCallbacks(reconcileGone); handler.postDelayed(reconcileGone, 400)
            }
            // b18j (device b18v v3): Recents can close with no app window event at all — an app Quickstep kept live under it
            // (PPSSPP) comes back with a focus change only. The window list tells: Recents gone → its exit, and the screen it
            // covered is looked at again ([recheckAfterRecents])
            recentsDisplay?.let { d -> if (recentsGone(d)) exitRecents() }
            // b19: an entry still waiting comes on once the window list shows the overview on a screen (no timer); b19 review:
            // no screen shows it long after it was set, the wait ends
            if (recentsDisplay == null && recentsPending) { val o = overviewDisplay(); if (o != null) enterRecents(o) else recentsNotFound() }
            recheckAfterRecents()
            return
        }
        val pkg = event?.packageName?.toString() ?: return

        // Strategy 1: get displayId from event.source → window → displayId
        var displayId = getDisplayIdFromEvent(event)

        // Strategy 2: try windowId → find matching window in windows list
        if (displayId == null) {
            displayId = getDisplayIdFromWindowId(event.windowId)
        }
        // build 18 (E5, pF04): Keyboard & mouse follows the app on its screen — Wayfinder's own windows included (the
        // tracked apps leave Wayfinder out)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) deckFollow(displayId)

        // Recents (Android's overview) opened / left → controller mode for it.
        // Any other window change (an app — Wayfinder included — a toast, a dialog…) only
        // ends it once Recents really isn't the top app any more: a "controller
        // disconnected" toast used to switch the mode off with Recents still open.
        // b18j: Recents' own window event (launcher3's RecentsActivity on the Thor) — the one rule, also for the launcher branch below
        val recents = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            RecentsRules.isRecents(pkg, event.className?.toString().orEmpty(), packageName)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            if (recents) {
                // b18n (GitHub #102 b, b18g_102 H-b3): the user's Recents wins over a post-swap watch, as the user's Home does —
                // the watch took Recents (a "launcher" package) for a frontend covering the moved app and brought that app back
                // over it; and once Recents was left for the home or another card, the next look would bring it back again
                swapWatchGen++
                // b19: the event's screen, else the one the window list shows the overview on; never the focus model (frozen
                // during a swap, it named the screen being left and the controller mode never came on). None yet: waiting
                val on = displayId ?: overviewDisplay()
                if (on != null) enterRecents(on)
                else if (recentsDisplay == null) { recentsWait(); Log.d(TAG, "recents: event on no screen read: waiting for the window list") }
            } else if (recentsDisplay != null || recentsPending) for (ms in listOf(250L, 900L)) handler.postDelayed({
                // twice: Recents can still be animating out at the first look
                val d = recentsDisplay
                if (d != null && !recentsStillOpen(d)) { Log.d(TAG, "recents: left ($pkg/$cls)"); exitRecents() }
                // b19: an entry still waiting ends once no screen shows the overview, at the later look only (it can still be
                // animating in at the first)
                else if (d == null && recentsPending && ms == 900L && overviewDisplay() == null) {
                    recentsPending = false; Log.d(TAG, "recents: gone before its mode came on ($pkg/$cls)")
                }
            }, ms)
        }

        // If an actual launcher came to the foreground, the user went Home
        // → clear that display's tracked app so we don't swap with a ghost.
        // Suppress during swaps: the launcher briefly flashes on the target
        // display between the two 'am start' commands, which would falsely
        // clear the app we just moved there.
        if (pkg in launcherPackages) {
            // b18j (device b18v v3, PPSSPP 2 of 2): Recents is no home screen, though launcher3 hosts it and answers CATEGORY_HOME.
            // It covers the app the user came from — Quickstep keeps that app live under it — and B (or its card) brings the
            // app back with a focus change only, no window event: cleared here, it was never tracked again (Home + X named the
            // app, not its game; "Do not disturb while playing" went off; the panel's game card went). Leaving Recents for
            // Home sends the home's own event; an app closed from it goes with its window ([reconcileGone] once Recents is
            // gone); what is in front when it closes is read again ([recheckAfterRecents])
            if (recents) { Log.d(TAG, "Recents on display $displayId — the app under it stays tracked"); return }
            if (displayId != null && displayId == recentsLeftOn) recentsLeftOn = null   // the home in front: that settles it
            // Remember WHICH launcher screen each display shows (its home for [goHomeOnDisplay]).
            if (displayId != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
                event.className?.toString()?.let { cls -> rememberLauncherScreen(displayId, pkg, cls) }
            // GitHub #150: the home in front on this screen (its own settings count while no app is open); before the move
            // check: a home a move leaves behind is the one in front
            val launcherChanged = displayId != null && launcherFronts.seen(displayId, pkg)
            if (swapInProgress) {
                Log.d(TAG, "Launcher $pkg on display $displayId — ignored (swap in progress)")
                return
            }
            if (displayId != null) {
                movedOnto.remove(displayId)   // b19 (R1): its home came forward: an app a move left there is left (or seen) since
                if (displayApps.containsKey(displayId)) {
                    Log.d(TAG, "Launcher $pkg on display $displayId — clearing tracked app")
                    displayApps.remove(displayId)
                    onTopAppMaybeChanged()
                } else if (launcherChanged) onTopAppMaybeChanged()   // #150: another home in front, or the first seen
            } else {
                // displayId unknown — launcher is visible somewhere; clear any
                // display whose tracked app no longer has a visible window.
                // This prevents ghost entries when the event system can't resolve
                // which display the launcher appeared on.
                Log.d(TAG, "Launcher $pkg (display unknown) — will be reconciled on next scan")
                // 1.5-beta3 O-TB2 / O-TRA1: no scan came, so the app it covered stayed tracked: Guide & notes saw no new arrival
                // when that app came back, the home's own refresh rate and bottom screen waited for the next app. The screens
                // whose top window is this home are looked at: there it is this home's own event
                lookForHome(pkg, appScreens(), force = false)   // GitHub #153: and a TV with its own content
            }
            return
        }

        if (pkg in ignoredPackages || pkg == currentImePackage()) return

        if (displayId != null) {
            if (!Shell.isPkg(pkg)) return
            // 1.5-beta3 (panel rework): the top task's root names the app — a helper window another package opens
            // over the tracked app (a sign-in, a banner) no longer takes its place; root is asked when it can tell
            val named = when (val f = frontOf(displayId, pkg)) {
                is ForegroundRules.Front.Take -> f.pkg
                ForegroundRules.Front.Keep -> { Log.d(TAG, "Display $displayId: $pkg over ${displayApps[displayId]}, kept"); return }
                ForegroundRules.Front.Ask -> { askTaskRoot(displayId, pkg); return }
            }
            tookFront(displayId, named, pkg)
        } else {
            if (!Shell.isPkg(pkg)) return
            Log.d(TAG, "FG → $pkg (display unknown)")
            // Find its screen another way: its window, or (hidden under a permission
            // prompt) its task in Android's activity list.
            val fresh = pkg !in displayApps.values
            handler.postDelayed({
                val d = displayOfApp(pkg)
                if (d != null) resolvedDisplay(pkg, d, fresh)
                else Thread { taskDisplayOf(pkg)?.let { t -> handler.post { resolvedDisplay(pkg, t, fresh) } } }.start()
            }, 250)
        }
    }

    /** 1.5-beta3 (panel rework): [p] is in front on screen [d], named by [eventPkg]'s window event (its own, or
     *  its task's root): tracked, routed, the first game's tip, the focus model and what follows the app in front. A root
     *  that names the app already tracked there changes nothing (a helper window inside the game's task). */
    private fun tookFront(d: Int, p: String, eventPkg: String) {
        if (p != eventPkg && displayApps[d] == p) { Log.d(TAG, "Display $d: $eventPkg is in $p's task, $p stays"); return }
        val fresh = p !in displayApps.values   // just opened (not already on a screen)
        displayApps[d] = p
        if (d == recentsLeftOn) recentsLeftOn = null   // b18j: its own event says what is in front after Recents
        Log.d(TAG, "Display $d → $p" + if (p != eventPkg) " (the task of $eventPkg)" else "")
        maybeRoute(p, d, fresh)
        if (fresh) maybeFirstGameTip(p, d)
        // An app coming to the front on a screen takes input focus there (Android's
        // rule) — keep the focus model honest without waiting for a touch.
        if (!swapInProgress) focusModel = d
        if (d == secondDisplayId()) broughtToBottom(p)   // 1.5.1 (GitHub #161, general)
        onTopAppMaybeChanged()
    }

    /** 1.5.1 (GitHub #161, general): an app the user just brought to the front on the bottom screen (a touch on either screen
     *  within [HomeScreenApps.BROUGHT_MS]) is use: "When unused" counts from now, and the timer's own cover lifts. Never the
     *  user's blank, Both dark, Dock's or a top app's Off: only [idleBlanked], the timer's. */
    private fun broughtToBottom(p: String) {
        val now = android.os.SystemClock.uptimeMillis()
        val touch = maxOf(InputMonitor.lastEventUptime(InputMonitor.DEV_BOTTOM_TOUCH), InputMonitor.lastEventUptime(InputMonitor.DEV_TOP_TOUCH))
        if (!HomeScreenApps.broughtByUser(now, touch)) return
        idleApp = p; idleAppAt = now
        val second = secondDisplayId() ?: return
        val b = blanker ?: return
        if (idleBlanked && b.isBlanked(second) && bothDarkState.policyMayAct() && !Dock.holdsBlank(second, b::isBlanked)
            && topAppPolicy() != SecondScreenPolicy.BLANK) {
            Log.d(TAG, "idle: $p brought to the bottom screen by the user, waking display $second")
            b.wake(second, ScreenLog.Why.WHEN_UNUSED); idleBlanked = false
        }
    }

    // ── Per-screen brightness ───────────────────────────────────────
    private val brightnessWorker = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Brighter / dimmer on BOTH screens, keeping the difference between them. */
    private fun stepBrightness(dir: Int, only: Int? = null) {
        val ids = if (only != null) listOf(only) else listOfNotNull(PRIMARY_DISPLAY, secondDisplayId())
        brightnessWorker.execute {
            val cur = ids.mapNotNull { d -> ScreenLevels.get(this, d)?.let { d to it } }.toMap()
            if (cur.isEmpty()) return@execute
            val next = cur.mapValues { (_, v) -> ScreenLevels.step(v, dir) }
            next.forEach { (d, v) -> ScreenLevels.set(this, d, v) }
            val txt = ids.mapNotNull { d -> next[d]?.let { (if (d == PRIMARY_DISPLAY) "top " else "bottom ") + ScreenLevels.percent(it) + " %" } }
            Overlays.pill("Brightness: " + txt.joinToString(", "), CueOrigin.Press(ButtonNames.handSrc), group = "brightness", done = true)
        }
    }

    /** 1.3.2: when an app was last reopened on the other screen (its cold start isn't a failed move). */
    private val reopenedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 1.3.2 (GitHub #42): a screen's home (or both), whichever screen has the controller. b18p (GitHub #97): each screen by its
     *  own display, the controller's screen last ([HomeSteps]). Android's Home (GLOBAL_ACTION_HOME: a Home with no display) goes
     *  home on the FOCUSED screen, and the bottom's launcher start had just moved the focus there: "both" sent the bottom home
     *  twice and left the top as it was (device, AYN lock off; with it on, AYN routed that Home to the top). It stays only where
     *  nothing can have moved the focus: the top alone, with the controller on it ([nativePress]'s rule). */
    private fun homeOn(top: Boolean, bottom: Boolean) {
        handler.post { QuickPanelWindow.close() }
        swapWatchGen++
        Thread {
            if (!lockHolds()) rootFocusedDisplay()?.let { focusModel = it }
            val controller = controllerDisplay()
            val steps = HomeSteps.order(top, if (bottom) secondDisplayId() else null, controller)
            var topStarted = false
            var started = false   // b18p review: a start by its display (either screen) — it can take Android's focus there
            for (d in steps) {
                if (d != PRIMARY_DISPLAY) { if (runCatching { goHomeOnDisplay(d) }.getOrDefault(false)) started = true }
                else if (!HomeSteps.topByKey(steps, controller) && runCatching { homeByBackend(PRIMARY_DISPLAY) }.getOrDefault(false)) {
                    topStarted = true; started = true
                }
                else handler.post { performGlobalAction(GLOBAL_ACTION_HOME) }   // the top alone with the controller, or no backend
            }
            // AYN's lock routes the buttons to the top whatever Android's focus (THOR_INPUT_MAP "Controller focus")
            val aynTopLock = runCatching { android.provider.Settings.System.getInt(contentResolver, "screen_focus_lock", 0) == 1 }.getOrDefault(false)
            val back = HomeSteps.handBack(steps, controller, started, aynTopLock, canRead = PServiceBridge.cachedAvailable())
            val how = if (PRIMARY_DISPLAY !in steps) "" else ", top ${if (topStarted) "by its display" else "by Android's Home"}"
            Log.d(TAG, "Home on ${steps.joinToString(" then ")} (controller on $controller$how${if (back) ", controller handed back" else ""})")
            // a start on the other screen took the focus from a controller that stays where it was (read first: the top's start
            // had moved it ~30 ms after its START line on the device, before `am start` returned; nothing moved: no probe)
            if (back) handler.post { focusDisplay(controller) { syncFocusModel() } }
        }.apply { isDaemon = true }.start()
    }

    /** b18p (GitHub #97): pure (OverlayRulesTest) — which screens go home, in which order, and how the top does. */
    internal object HomeSteps {
        /** The top and/or [second], the [controller]'s screen last: its own start leaves Android's focus where the controller was. */
        fun order(top: Boolean, second: Int?, controller: Int): List<Int> =
            listOfNotNull(PRIMARY_DISPLAY.takeIf { top }, second).sortedBy { it == controller }
        /** Android's Home for the top only when it's the one screen and has the controller (nothing can have moved the focus). */
        fun topByKey(steps: List<Int>, controller: Int): Boolean = steps == listOf(PRIMARY_DISPLAY) && controller == PRIMARY_DISPLAY
        /** The controller is handed back to its screen when a step [started] something by its display and the controller's own
         *  screen wasn't a step (when it is, it's the last one, and its start leaves the focus there). Both mirrors: Home on the
         *  top with the controller on the bottom, and (b18p review) Home on the bottom with the controller on the top — except
         *  while AYN's lock is armed ([aynTopLock]): it already routes the buttons to the top whatever Android's focus, and a
         *  probe there would only take the game's window focus for a moment (#102 d). b18q review: and only where the real
         *  focus can be read ([canRead]: pservice). Without it the controller's screen is the model's guess and nothing says
         *  whether the start moved the focus: a hand-back would be a blind probe on that screen's game (#102 d), which these
         *  Homes never ran before — there the controller isn't handed back, as in 1.4.1. With it, [focusDisplay]'s read
         *  decides (a start whose focus move it doesn't see yet only costs the hand-back, never a probe). */
        fun handBack(steps: List<Int>, controller: Int, started: Boolean, aynTopLock: Boolean, canRead: Boolean): Boolean =
            canRead && started && controller !in steps && !(aynTopLock && controller == PRIMARY_DISPLAY)
    }

    /** 1.3.1 (GitHub #44): the volume, both screens ([top] null — keeping their difference) or one. */
    private fun stepVolume(dir: Int, top: Boolean?) {
        LinkedVolume.init(this)
        val t0 = LinkedVolume.top(); val b0 = LinkedVolume.bottom()
        val (t, b) = when (top) {
            null -> (t0 + dir).coerceIn(0, 15).let { it to (it + LinkedVolume.offset).coerceIn(0, 15) }
            true -> (t0 + dir).coerceIn(0, 15) to b0
            false -> t0 to (b0 + dir).coerceIn(0, 15)
        }
        when (top) {
            null -> LinkedVolume.setBoth(t)
            true -> LinkedVolume.setTopOnly(t)
            false -> LinkedVolume.setBottomOnly(b)
        }
        Overlays.pill(volumePill(t, if (secondDisplayId() == null) null else b), CueOrigin.Press(ButtonNames.handSrc), group = "volume", done = true)
    }

    // ── The AYN button ──────────────────────────────────────────────
    // AYN's drawer is opened from PhoneWindowManager.interceptKeyBeforeDispatching, on
    // scan code 194 (KEY_F24, gpio-keys) — which runs AFTER the accessibility key filter.
    // So consuming the key here keeps AYN's drawer shut: nothing of AYN's is disabled or
    // changed, and turning the option off gives the button straight back.
    // 1.3: a tap and a hold can each do a chosen action (Controller → Quick panel). The hold fires
    // while the button is still down; its release then does nothing more.
    /** dev build 17 (theme G): one AYN button's press — the Thor's (gpio-keys, [src] 0) or a connected controller's (its
     *  spare button, or Home + Start on one with none; [src] as its presses count): its hold fires while it's down, its
     *  release taps unless the hold fired or it made a combo (AYN + a button). Main thread. */
    private inner class AynPress(val src: Int) {
        var holdFired = false
        /** 1.5-beta2 (Q8, GitHub #51): taps let go in a row ([AynTaps]); [resolve] ends the wait for a second one (posted only
         *  while a double tap is set). */
        var taps = 0
        val resolve = Runnable { val n = taps; taps = 0; if (n > 0) tapped(n) }
        val hold = Runnable {
            val a = AppSettings.aynHold ?: return@Runnable
            if (buttonEngine?.aynInCombo(src) == true) return@Runnable      // AYN + a button: a combo, not a hold
            holdFired = true
            buttonEngine?.hideList(src) ?: Overlays.release(Held.CHORDS, src)   // 1.3.2: the combo list (if up) closes as the hold acts
            Log.d(TAG, "AYN button held → $a")
            vibrateShort()
            Companion.perform(a, src)
        }
        fun down() {
            holdFired = false
            handler.removeCallbacks(hold)
            handler.removeCallbacks(resolve)               // 1.5-beta2 (Q8): a second tap may be coming
            val engine = buttonEngine
            val aynCombos = ControlsStore.effective(buttonHost.currentApp()).any { it.trigger.modifier == ThorButton.AYN }
            // 1.5-beta3 step M (F5): "AYN combos with sticks" on — the input layer holds the controller back from the game while
            // AYN is held (its sticks, triggers and D-pad come to the combos only); recording a combo too (AYN + a stick)
            // review fix: a stick already pushed as the hold opens (a walk) is no flick: the gated flicks wait for it to rest
            AynGate.press(src, aynCombos, engine?.capturing == true) { gatedFlick(src).disarm() }
            // 1.3.1 (GitHub #44): recording a combo, or AYN + a button — the engine has it first. b19 (ps-F17): true = recording,
            // or the Test page's press: no hold timer (its release is no tap either)
            if (engine?.onAyn(true, src) == true) return
            // with AYN combos, the hold waits a little longer (time to press the combo's button). Device pass (P2-10, A's note):
            // the engine's one value — its combo list comes up before this hold ([ButtonEngine.listDelay])
            if (AppSettings.aynHold != null) handler.postDelayed(hold, if (aynCombos) ButtonEngine.AYN_COMBO_HOLD_MS else AYN_HOLD_MS)
        }
        fun up(canceled: Boolean) {
            handler.removeCallbacks(hold)
            checkAynBottomOff(src)                         // 1.5-beta3 (bottom_black M5): AYN's own bottom-off undone
            val combo = buttonEngine?.onAyn(false, src) == true
            AynGate.release(src)                           // 1.5-beta3 step M (F5): the controller back with the game
            // 1.5-beta2 (Q8): a cancel, a hold or a combo spends the taps (as Home's); else one more — it waits for a second
            // one only while a double tap is set, else it acts at once as before
            if (canceled || holdFired || combo) { taps = 0; return }
            taps++
            if (AynTaps.waits(taps, AppSettings.aynDouble != null)) { handler.postDelayed(resolve, AynTaps.DOUBLE_MS); return }
            val n = taps; taps = 0
            handler.post { tapped(n) }
        }
        /** 1.5-beta2 (Q8): [n] taps in a row, let go: the double tap's action, else the tap's ([onAynButton]). */
        private fun tapped(n: Int) {
            val d = AppSettings.aynDouble
            if (d != null && AynTaps.isDouble(n, true)) { Log.d(TAG, "AYN button double tap → $d"); Companion.perform(d, src) }
            else onAynButton(src)
        }
        fun cancel() { handler.removeCallbacks(hold); handler.removeCallbacks(resolve); taps = 0; AynGate.release(src, "cancelled") }
    }
    private val aynPresses = HashMap<Int, AynPress>()
    private fun ayn(src: Int) = aynPresses.getOrPut(src) { AynPress(src) }

    private fun aynButtonKey(event: KeyEvent): Boolean {
        if (event.scanCode != 194) return false
        // 1.5 (GitHub #159): every DOWN counts as seen, whoever takes it (the Test page, AYN while it was AYN's): a release
        // alone is then only a press that never reached Wayfinder (fix 2026-12-06a, F7)
        val upAlone = event.action == KeyEvent.ACTION_UP && !aynDownSeen
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) aynDownSeen = true
        else if (event.action == KeyEvent.ACTION_UP) aynDownSeen = false
        // b19 (ps-F17): the Test page in front with the controller lights it, asked before whose the button is: with "Just
        // switching screens" AYN's drawer stays shut there too (this filter runs before AYN's own key check)
        if ((event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) &&
            buttonEngine?.testAyn(event.action == KeyEvent.ACTION_DOWN, 0, first = event.repeatCount == 0) == true) return true
        // 1.5-beta3 step M (F5): the AYN button given to AYN while it was held — its hold still goes at the release
        if (event.action == KeyEvent.ACTION_UP && !AppSettings.aynButtonOurs) AynGate.release(0, "let go (AYN's now)")
        if (!AppSettings.aynButtonOurs) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) { aynLate(event); ayn(0).down() }
            KeyEvent.ACTION_UP -> {
                if (upAlone) ScreenLog.aynUpAlone()                      // 1.5 (GitHub #159): its press never reached Wayfinder
                ayn(0).up(event.isCanceled)
            }
        }
        return true
    }

    /** 1.5 (GitHub #159): the AYN press's DOWN reached Wayfinder (main thread). */
    private var aynDownSeen = false

    /** 1.5 (GitHub #159): an AYN press that reached Wayfinder [ChordRules.HANDED_ON_MS] or more late (the main thread busy):
     *  Android may have passed it on to the Thor, which counts its hold (AYN's bottom screen off) from then. Written to the
     *  Screen log, and AYN's mode checked a few seconds later ([AynOffRules.LATE_RECHECK_MS]): a backstop to the watch. The
     *  press still works as Wayfinder's. Main thread. Fix 2026-12-06a (F2): for a while the drawer this press's hold may
     *  open doesn't hide what the late press caused ([AynModeWatch.lateKey]). */
    private fun aynLate(event: KeyEvent) {
        val ms = AynOffRules.late(android.os.SystemClock.uptimeMillis(), event.eventTime) ?: return
        ScreenLog.aynLate(ms)
        AynModeWatch.lateKey()
    }

    /** dev build 17 (theme G): a connected controller's AYN button ([src]: as its presses count — 0 docked, the Thor's): the
     *  Thor's AYN button. With the AYN button left to AYN ("Just switching screens"), its tap opens AYN's drawer, as the
     *  Thor's does. Main thread. */
    private fun padAyn(src: Int, down: Boolean) {
        if (src > 0) ButtonNames.inHand(src)
        if (buttonEngine?.testAyn(down, src) == true) return          // b19 (ps-F17): the Test page's, before AYN's drawer
        if (!AppSettings.aynButtonOurs) { if (!down) openAynDrawer(); return }
        if (down) ayn(src).down() else ayn(src).up(false)
    }

    private fun onAynButton(src: Int = 0) {
        val a = AppSettings.aynTap
        Log.d(TAG, "AYN button → $a" + if (src != 0) " (controller $src)" else "")
        if (a != ThorAction.QUICK_MENU) { Companion.perform(a, src); return }
        if (TourPractice.intercept(ThorAction.QUICK_MENU)) return
        toggleQuickPanel()
    }


    // ── Quick panel (our drawer) ────────────────────────────────────
    private var panelReturnTo: Int? = null
    /** b19: the lock (on, top) as the panel opened. Its lock tile changed it: the user's choice at the close ([lockChosen]). */
    private var panelLock: Pair<Boolean, Boolean>? = null
    /** Between the AYN press and the panel's window (main thread only). */
    private var panelOpening = false
    /** The panel took the controller when it opened (GitHub #31: off = touch only, nothing to give back). */
    private var panelTook = true
    /** The app under the panel when it opened: another app there = the user left, the panel closes. */
    private var panelOver: String? = null
    /** Open it on the bottom screen, or close it if it's open. While it's open it has the
     *  controller: AYN's top lock would otherwise keep sending buttons to the top. */
    fun toggleQuickPanel(onDisplay: Int? = null) {
        inputDeck?.hide()   // the panel goes on top of everything — the deck included
        if (QuickPanelWindow.isOpen) { QuickPanelWindow.close(); return }
        // pressed again while it was still opening (the lock is released first, a root round-trip): cancelled
        if (panelOpening) { panelOpening = false; QuickPanelWindow.dropStart(); onQuickPanelClosed(); return }
        val bottom = secondDisplayId()
        // The bottom screen — over a dual-screen game's second screen too (1.3): the panel is an
        // accessibility overlay, drawn above its Presentation window (1.1's activity opened invisible
        // underneath, hence a side sheet on the top screen, still the fallback below)
        // 1.5-beta2 (GitHub #139): docked on a TV or monitor, where the TV shows: the controller's screen when it is the TV's
        // own, else the top one (a TV mirrors it), never the dark bottom one. Undocked: the bottom screen, as before
        // (review R2: a TV is "its own" when an app's window is on it, not by the focus model: PanelRules.tv)
        val ctl = controllerDisplay()
        // (slice 7d-2: the TVs as the screens read them, never a plugged-in screen that is the second screen)
        val tv = if (!Dock.docked) null else PanelRules.tv(ctl, screens.tvs.filter { appWindowOn(it) })
        val d = PanelRules.place(onDisplay, Dock.docked, bottom, tv ?: ctl, tv != null, PRIMARY_DISPLAY)
        panelReturnTo = focusedDisplayId()
        panelLock = AppSettings.focusLockEnabled to AppSettings.focusLockTop
        panelApp()?.let { a -> GameProfiles.ask(a); handler.postDelayed({ if (QuickPanelWindow.isOpen) GameProfiles.ask(a) }, 1500) }
        if (blanker?.isBlanked(d) == true) blanker?.wake(d, ScreenLog.Why.APP_OPENED)   // else it'd open under the black cover
        val takes = PanelRules.takes(AppSettings.panelTakesController, Dock.docked)   // 1.5-beta2 (GitHub #139): docked, always
        panelTook = takes
        panelOver = displayApps[d]
        panelOpening = true
        Thread {
            if (takes && panelOpening && AppSettings.focusLockEnabled && AppSettings.focusLockTop) PServiceBridge.exec("settings put system screen_focus_lock 0")
            handler.post {
                if (!panelOpening) return@post   // cancelled by a second press
                panelOpening = false
                // an overlay window (1.3, GitHub #30 / #32): the app under it is neither paused nor resumed
                val shown = QuickPanelWindow.show(this, d, takes) ||
                    (d != PRIMARY_DISPLAY && QuickPanelWindow.show(this, PRIMARY_DISPLAY, takes).also { if (it) panelOver = displayApps[PRIMARY_DISPLAY] })
                if (!shown) { Log.w(TAG, "quick panel: couldn't open on $d"); QuickPanelWindow.dropStart(); onQuickPanelClosed(); return@post }
                if (takes) focusPanel(QuickPanelWindow.displayId ?: d, 0)   // the controller follows the panel
                panelFpsWatch()   // 1.5-beta3 (step P): its Frame rate card counts the app it opened over
            }
        }.apply { isDaemon = true }.start()
    }

    /** The controller onto the panel's screen, checked: the focus tap can land before the new window takes
     *  input — over a dual-screen game on its second screen (a Presentation, never focused), so focus stayed on
     *  the game and B went to it (1.3). Retried while the panel is open. */
    private fun focusPanel(d: Int, attempt: Int) {
        focusDisplay(d) {
            Thread {
                val real = rootFocusedDisplay()
                if (real != null && real != d && attempt < 4 && QuickPanelWindow.isOpen && QuickPanelWindow.displayId == d) {
                    Log.w(TAG, "quick panel: focus still on $real (attempt $attempt) — again")
                    handler.postDelayed({ focusPanel(d, attempt + 1) }, 200)
                } else { if (real != null) focusModel = real }
            }.apply { isDaemon = true }.start()
        }
    }

    // ── Game controls while playing ──
    // device pass (P2-2): read off the main thread too (controllerDisplay: the engines, Home's thread)
    @Volatile private var controlsReturnTo: Int? = null
    /** 1.5-beta3 (GitHub D#116): the game's screen for a page on [page]'s screen: where Game controls goes back to, else the
     *  other screen, else the same one (one screen). */
    fun gameScreenFor(page: Int): Int = controlsReturnTo ?: secondDisplayId()?.let { s -> if (page == PRIMARY_DISPLAY) s else PRIMARY_DISPLAY } ?: page
    /** Device pass (final): Game controls opened on another screen than the game's, so it took the controller against the lock
     *  (AYN's top lock lifted, the focus sent to it). Opened on the lock's own screen it holds nothing against the lock: the lock
     *  still says where the controller is ([lockSuspended]) — a bottom touch had the controller read "bottom" with the page driven
     *  on top. */
    @Volatile private var controlsAside = false
    /** dev build 16 (WP6): the controller that opened Game controls (its tab) — passed in the intents, for this opening. */
    private var controlsPad: String? = null
    /** b18g (WI-6a, g2 BUG-g2-5): the app whose controls this session opened. When the session ends, its game profiles left with
     *  nothing of their own go ([endGameControls]), not only one this session made. */
    private var controlsApp: String? = null
    /** b18g (WI-6, g1 gn16 → gn25): the session opened on its app's page because the game wasn't known yet. The page switches
     *  to the game when it is detected ([controlsGameFound]). null = nothing to wait for. */
    private var controlsWait: ControlsWait? = null
    /** b18i (D1): the screen this session's Game controls opened on (null: none open) — the Hub's, or the other one beside the
     *  game ("Open on the other screen"); and whether its window took the controller yet ([controlsShown]: once a session). */
    private var controlsAt: Int? = null
    private var controlsHanded = false

    /** b18i (D1): Game controls' window is up on [d] — its start, or a window already in front asked for it (MainActivity's
     *  announce). Opened on another screen than the game's ([controlsAside]), it takes the controller now, once per opening.
     *  It was a move 250 ms after the launch, a guess at when the window would be there. Usually the launch has given that
     *  screen the focus already: the move reads so and does nothing (b18g, #102 d). */
    private fun controlsShown(d: Int) {
        if (MainActivity.gameControls == null || controlsReturnTo == null || !controlsAside || d != controlsAt || controlsHanded) return
        controlsHanded = true
        focusDisplay(d) { syncFocusModel() }
    }

    /** b18g (WI-6): Game controls opened on [pkg]'s page on [display] before its game was known ([openedAt]: uptime ms). [app]
     *  and [padVersion] are the app's controls and the controllers' own ([PadProfiles.version]) at that moment. The page
     *  switches to the game only while both are unchanged ([untouched]): a change made on the app's page stays where it was
     *  made, and so does the page. b18h (review): only within a bound ([inTime]), and only while the window still shows [page],
     *  the page it opened on ([onItsPage]). b18i (D2): the bound is about 10 s (1.4 polled 3 s; GameNative's first answer
     *  came later, g1 gn16, and a game read among several open files can need a second look). Pure (P3BundleTest). */
    internal class ControlsWait(val pkg: String, val display: Int, val app: AppConfig, val padVersion: Int, val openedAt: Long,
                                val page: String = HubPage.playFor(pkg)) {
        fun untouched(appNow: AppConfig, padVersionNow: Int): Boolean = appNow == app && padVersionNow == padVersion
        /** The game came [now] (uptime ms) within [SWITCH_MS] of the page opening. */
        fun inTime(now: Long): Boolean = now - openedAt in 0L..SWITCH_MS
        /** The window shows [shown] — null: not drawn yet, so the page it was opened on. A page the user went to since
         *  (another app's from "Which game?", a sub-page) stays. */
        fun onItsPage(shown: String?): Boolean = shown == null || shown == page
        companion object {
            /** The window for a game detected after the page opened. b18i (D2, the B11 call): 10 s (1.4 polled 3 s). */
            const val SWITCH_MS = 10_000L
        }
    }

    // the TRACKED apps first: they ignore Wayfinder's own windows (the controls cover the game)
    private fun screenGamesNow(): List<String> = appScreens()   // GitHub #153: a game on the TV's own screen too
        .mapNotNull { d -> displayApps[d]?.takeIf { it != packageName } ?: appOnDisplay(d) }
        .filter { Shell.isPkg(it) && it != packageName && it !in ignoredPackages && it !in launcherPackages }.distinct()

    /** Open "Buttons for <game>" where the Hub lives; the controller follows it while it's open. */
    fun openGameControls() {
        // already open (Home + X again, or the tile): close it — back to the game
        MainActivity.gameControls?.let { a ->
            MainActivity.gameControls = null
            a.finish(); onGameControlsClosed(); return
        }
        val game = controllerDisplay()
        val pkg = (appOnDisplay(game) ?: displayApps[game])
            ?.takeIf { Shell.isPkg(it) && it != packageName && it !in launcherPackages && it !in ignoredPackages }
        val hubDisplay = hubScreenNow()   // GitHub #153: one screen or on a TV, the screen the user sees
        // no game on the controller's screen (a launcher, Wayfinder): Game controls has nothing to open. Build 18 (E3, pF17 /
        // gd-D29): Wayfinder opens on Games, where each app's controls are (the tile and Home + X were a dead end); the pill
        // only if it can't open
        if (pkg == null) {
            val opened = runCatching {
                startActivity(Intent(this, MainActivity::class.java).putExtra("page", HubPage.APPS).putExtra(MainActivity.EXTRA_PLACED, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                    android.app.ActivityOptions.makeBasic().setLaunchDisplayId(hubDisplay).toBundle())
            }.onFailure { Log.w(TAG, "game controls → Games: ${it.message}") }.isSuccess
            if (!opened) Overlays.pill("Start a game first", CueOrigin.Screen(game))
            return
        }
        endParkedControls()   // b18i (leftovers): a session set aside by a Hub page shown in place ends before a new one
        controlsReturnTo = game
        // the lift of AYN's lock and the focus move below happen only then
        controlsAside = hubDisplay != game
        // b18i (D1, 2026-10-10): "Open on the other screen" — the screen the game isn't on, where the game keeps running
        // (Android keeps an app on another screen resumed; covered by the page, Eden and GameNative paused). Only when that
        // screen is free (lit, not covered by a dual-screen game's second screen nor by Keyboard & mouse): else, and with one
        // screen or docked, where the Hub is, as before. AYN's own bottom-off is read in the thread (root)
        val other = if (AppSettings.controlsOtherScreen && screens.layout == ScreenLayout.TWO) ControlsPlace.other(game, PRIMARY_DISPLAY, secondDisplayId()) else null
        val otherTaken = other != null && (blanker?.isBlanked(other) == true || coveredByPresentation(other) ||
            inputDeck?.covers(other) == true)
        // b18i (D1, option C): whether the game pauses itself while the page is open — its frames, from now ([onFpsLook])
        startPauseWatch(pkg, game)
        // Home + X pressed on a connected controller: the page opens on ITS controls (2026-10-03). dev build 16 (WP6):
        // the controller whose combo fired it (ButtonEngine counts a docked one feeding the Thor's copy as the Thor: the
        // Thor's tab), else the one in hand (the quick-panel tile) — in the intent; the page keeps it for the session
        val src = buttonEngine?.recentActionSrc(1500) ?: ButtonNames.handSrc
        controlsPad = src.takeIf { it > 0 }?.let { ExtPadsCtl.keyOfSrc(it) }
        // which game it is — the page offers "controls just for <game>" (the answer comes in ~50 ms)
        if (pkg != null && pkg !in launcherPackages) GameProfiles.ask(pkg)
        Thread {
            val dark = otherTaken || (other != null && other != PRIMARY_DISPLAY && PServiceBridge.cachedAvailable() && aynScreenMode() == 1)
            val at = ControlsPlace.pick(AppSettings.controlsOtherScreen, hubDisplay, other, screens.layout != ScreenLayout.TWO, dark)   // GitHub #153: a dock left lit keeps its other screen
            // AYN's top lock would keep the buttons on the top screen (as for the quick panel)
            if (at != PRIMARY_DISPLAY && AppSettings.focusLockEnabled && AppSettings.focusLockTop)
                PServiceBridge.exec("settings put system screen_focus_lock 0")
            // 1.4: the GAME's controls when a game runs — what you expect in a game. A new game profile starts
            // as a copy of the app's controls and is dropped again when nothing was changed ([onGameControlsClosed]).
            // The detection answers in ~50 ms: wait for it a little.
            var tries = 0
            while (GameProfiles.runningIn(pkg) == null && tries++ < 6) Thread.sleep(40)
            handler.post {
                val running = GameProfiles.runningIn(pkg)
                val key = if (running == null) GameProfiles.activeKey(pkg) else {
                    val k = GameProfiles.key(pkg, running.game)
                    if (GameProfiles.get(k) == null) {
                        GameProfiles.create(pkg, running.game, running.title)
                        controlsNewGame = k to GameProfiles.get(k)
                    }
                    k
                }
                // b18i (D1): where it opens. On another screen than the game's it takes the controller when its window is up
                // ([controlsShown]: an event, no fixed wait — it was a move 250 ms after the launch)
                controlsAt = at
                controlsAside = at != game
                controlsHanded = false
                if (at != hubDisplay) Log.w(TAG, "game controls: on the other screen ($at), the game stays on $game")
                runCatching {
                    startActivity(controlsIntent(HubPage.playFor(key), at),
                        android.app.ActivityOptions.makeBasic().setLaunchDisplayId(at).toBundle())
                }.onFailure { Log.w(TAG, "game controls: ${it.message}") }
                applyFps()   // b18i (D1): a counter over the app it covers steps aside, as for the Hub (b18n: on either screen)
                // b18g (WI-6a): the app whose game profiles this session's end looks at
                controlsApp = pkg
                // 1.4: the game wasn't known yet (just started): if it's detected within 3 s, the page switches to it. b18g
                // (WI-6): on events — the detection answering ([gameChanged] → [controlsGameFound]) and the window coming up —
                // not a polling thread. b18h (review): only while the window shows this page. b18i (D2): within 10 s
                // ([ControlsWait.SWITCH_MS]; GameNative's slow first answer, g1 gn16 → gn25), the tick asking again meanwhile
                controlsWait = if (running == null) ControlsWait(pkg, at, AppConfigStore.get(pkg), PadProfiles.version.intValue,
                    android.os.SystemClock.uptimeMillis(), HubPage.playFor(key)) else null
            }
        }.apply { isDaemon = true }.start()
    }

    /** b18i (D1): Game controls' window on [page], opened on [display]. On a screen that isn't the Hub's it is a window of its
     *  own (MULTIPLE_TASK): a Hub left in the background would otherwise be taken from the Hub's screen and moved across
     *  (Android recreates a window moved to a screen of another size, and the Hub's state with the intent went), and its
     *  screen goes in the intent ([MainActivity.EXTRA_SCREEN]): the window stays there, never moved to the Hub's screen
     *  (MainActivity.relocateIfNeeded), and its task goes when it closes (MainActivity.finish). */
    private fun controlsIntent(page: String, display: Int): Intent = Intent(this, MainActivity::class.java)
        .putExtra("page", page).putExtra("pad", controlsPad)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        .apply {
            if (display != hubScreenNow())
                putExtra(MainActivity.EXTRA_SCREEN, display).addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }

    /** b18i (D1, 2026-10-10): where Game controls opens. Pure (D1RulesTest). */
    internal object ControlsPlace {
        /** The other one of the Thor's two screens beside a game on [game]; null with one screen, or a game on neither. */
        fun other(game: Int, primary: Int, second: Int?): Int? = when {
            second == null || second == primary -> null
            game == primary -> second
            game == second -> primary
            else -> null
        }
        /** "Open on the other screen" [on] and [other] free (not [docked], not [taken]: dark, or covered by a dual-screen game's
         *  second screen or by Keyboard & mouse): [other]. Else the Hub's screen [hub] — today's place. */
        fun pick(on: Boolean, hub: Int, other: Int?, docked: Boolean, taken: Boolean): Int =
            if (on && other != null && !docked && !taken) other else hub
    }

    /** b18g (WI-6, g1 gn16 → gn25): Game controls opened on its app's page because the game wasn't known yet ([controlsWait]).
     *  Now the game is known: the page switches to it, as 1.4 did within 3 s. It waits on events, never on a timer: the game's
     *  detection ([gameChanged]) and the page's window coming up ([onHubShown]: an answer can come before the window exists).
     *  The session's end forgets it ([endGameControls]). Nothing changed on the app's page ([ControlsWait.untouched]): a
     *  change made there stays where it was made, and the page with it — its "Not this game? Switch" then offers the game.
     *  b18h (review): within a bound only ([ControlsWait.inTime]: b18i D2, 10 s), and only while the window still shows the
     *  page it opened on ([ControlsWait.onItsPage]): a late answer took the user back from a page they went to. */
    private fun controlsGameFound() {
        val w = controlsWait ?: return
        val r = GameProfiles.runningIn(w.pkg) ?: return
        // the window isn't there yet (its onResume comes back here) — or it became the Hub's page in place: no switch
        if (MainActivity.gameControls == null) return
        controlsWait = null
        val now = android.os.SystemClock.uptimeMillis()
        val after = now - w.openedAt
        if (controlsNewGame != null) return
        // release log, no app name: how late the game came (for D2 and the platform notes)
        if (!w.inTime(now)) { Log.w(TAG, "game controls: the game was found $after ms after the page opened, too late — the page stays"); return }
        if (!w.onItsPage(MainActivity.gameControlsPage())) {
            Log.w(TAG, "game controls: the game was found $after ms after the page opened, on another page now — the page stays")
            return
        }
        if (!w.untouched(AppConfigStore.get(w.pkg), PadProfiles.version.intValue)) {
            Log.w(TAG, "game controls: the game was found $after ms after the page opened, after a change there — the page stays")
            return
        }
        val k = GameProfiles.key(w.pkg, r.game)
        if (GameProfiles.get(k) == null) { GameProfiles.create(w.pkg, r.game, r.title); controlsNewGame = k to GameProfiles.get(k) }
        Log.w(TAG, "game controls: the game was found $after ms after the page opened — the page switches to it")
        // the same controller: the page keeps whichever tab the user is on (not keyed on the game). b18i (D1): handed to the
        // window itself, as its onNewIntent would — an intent could land in another Wayfinder window (the Hub's, left on its
        // own screen) now that Game controls can be a window of its own beside the game
        MainActivity.gameControls?.switchTo(HubPage.playFor(k), controlsPad)
    }

    /** Open the Hub on [page], where the Hub lives (Appearance → Hub screen). */
    private fun openHubPage(page: String) {
        val d = hubScreenNow()   // GitHub #153: one screen or on a TV, the screen the user sees
        // b19 (V02, Q7a): an "Open Wayfinder: ‹page›" combo pressed over an app marks the page, as the quick panel's
        // tiles do: one B on it goes back to that app ([BackToApp])
        val ctl = controllerDisplay()
        val n = BackToApp.ask(page, ctl, appOn(ctl), MainActivity.inFront(), android.os.SystemClock.uptimeMillis())
        runCatching {
            // dfix2 (F3): placed on the Hub's screen ([MainActivity.placed]): from the background too, Android moves it there
            startActivity(Intent(this, MainActivity::class.java).putExtra("page", page).apply { if (n != null) putExtra(BackToApp.EXTRA, n) }
                .putExtra(MainActivity.EXTRA_PLACED, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                android.app.ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle())
        }.onFailure { Log.w(TAG, "open page: ${it.message}"); return }
        // b19 (V02, Q7a): no send to the page's screen any more. The Hub's lend takes the controller there when the page
        // shows ([onHubShown]) and gives it back when it is left; the send (Home + right stick's path) wrote the saved lock, or
        // turned it on under "Stays where you send it"
    }

    /** The app on screen [d], for the quick panel ([panelApp]) and an "Open Wayfinder" combo (b19, V02): null over Wayfinder,
     *  a launcher or Wayfinder's Hub. */
    private fun appOn(d: Int): String? = appAndScreenOn(d)?.second

    /** 1.5.1 (final review): [appOn]'s app with the screen it is on (a screen covered by a dual-screen game's second screen:
     *  the top one, where that game is). The panel's "Close this app" tile names and closes this one target
     *  ([panelTarget], read once per panel opening). */
    private fun appAndScreenOn(d: Int): Pair<Int, String>? {
        fun ok(p: String?) = p?.takeIf { it !in launcherPackages && it != packageName }
        // build 18 (E3, pF07): over Wayfinder's Hub there's no app to play or keep for — the tracked app is the one behind
        // the Hub (Wayfinder is never tracked): "Now playing" and "Keep" named a game that wasn't in front
        if (MainActivity.hubOn(d)) return null
        // 1.3: that screen is covered by another app's second screen (a dual-screen game): the game,
        // not the frontend underneath ("Now playing: iiSU" over WatermelonDS)
        val covered = d != PRIMARY_DISPLAY && runCatching { coveredByPresentation(d) }.getOrDefault(false)
        val on = if (covered) PRIMARY_DISPLAY else d
        // 1.5-beta3 (panel rework): the tracked app must still have a window there, else what is on top is named
        // (a helper window's package left behind: "Google Play services" over a game). One window read per panel opening
        return ok(windowNamed(on, ok(displayApps[on])))?.let { on to it }
    }

    /** Panel rework: [tracked] on screen [d] as [ForegroundRules.panelName] says, from the screen's application windows; while
     *  the panel opens or is open the answer is kept for that screen and tracked app (one read per opening). */
    private fun windowNamed(d: Int, tracked: String?): String? {
        if (tracked == null) return null
        val open = QuickPanelWindow.isOpen || panelOpening
        panelNameMemo?.let { (md, mt, named) -> if (open && md == d && mt == tracked) return named }
        val wins = appWindowsOn(d) ?: return tracked
        val named = ForegroundRules.panelName(tracked, wins, launcherPackages)
        panelNameMemo = if (open) Triple(d, tracked, named) else null
        if (named != tracked) Log.d(TAG, "Display $d: $tracked has no window there, the panel names $named")
        return named
    }
    /** Panel rework: this panel opening's answer of [windowNamed] (screen, tracked app, named); cleared when the panel closes. */
    private var panelNameMemo: Triple<Int, String, String?>? = null

    /** 1.5-beta3 (panel rework): the packages of screen [d]'s application windows, top to bottom, Wayfinder's and the ignored
     *  ones left out; a null = a window that could not be read (a busy game's). Null: the screen's list could not be read. */
    private fun appWindowsOn(d: Int): List<String?>? {
        val wins = try { windowsNow()?.get(d) } catch (e: Exception) { null } ?: return null
        val out = ArrayList<String?>()
        for (w in wins) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val r = try { w.root } catch (e: Exception) { null }
            if (r == null) { out.add(null); continue }
            val p = r.packageName?.toString(); r.recycle()
            if (p == null) out.add(null) else if (p != packageName && p !in ignoredPackages) out.add(p)
        }
        return out
    }

    /** b19 (V02): B on a page the quick panel or an "Open Wayfinder" combo opened over an app: the window went behind, the
     *  controller goes back to that app's screen [back], 150 ms later as Game controls' close. Not the user's send: nothing
     *  is written (no lock; the Hub's lend ends at the window's stop). Lock on: that lend's restore ([onHubHidden]) does it. */
    private fun onBackToApp(back: Int) {
        val to = BackToAppRules.returnTo(AppSettings.focusLockEnabled, back) ?: return
        handler.postDelayed({ if (!deckInTheWay(to)) focusDisplay(to) { syncFocusModel() } }, 150)
    }

    /** 1.4: a game profile Home + X just made (key, as made): removed on close if still untouched. */
    private var controlsNewGame: Pair<String, GameProfile?>? = null

    private fun onGameControlsClosed() {
        val back = endGameControls() ?: return
        // b3y (T01, R4-F1): an Off that waited for the page (set from it) applies now that it is closed (controlsAt cleared)
        if (coverForControls) { coverForControls = false; Log.d(TAG, "policy: Game controls closed, the cover that waited applies"); policyTopApp = null; onTopAppMaybeChanged() }
        // b18i (D1, option C): did the game pause itself while the page was open? Its next frames tell ([onFpsLook])
        pauseWatchClosed()
        applyFps()   // b18i (D1): the counter of the app the page covered comes back (b18n: on either screen)
        handler.postDelayed({
            if (AppSettings.focusLockEnabled) applyFocusLock(announce = false)
            else focusDisplay(back) { syncFocusModel() }
        }, 150)
    }

    /** Game controls' session ends (closed, or turned into the Hub): a new game profile left untouched goes. Returns the screen
     *  it took the controller from (null: none open). */
    private fun endGameControls(): Int? {
        controlsNewGame?.let { (k, made) -> if (made != null && GameProfiles.get(k) == made) GameProfiles.remove(k) }
        controlsNewGame = null
        // b18g (WI-6a, g2 BUG-g2-5): also each game profile of the session's app left with nothing of its own (its app's
        // controls, no setting) — a copy an earlier session made, changed here and changed back, outlived this session until
        // the next service start ([GameProfiles.dropPlain]); one the page switched to or made ("Controls just for …") too
        controlsApp?.let { a -> GameProfiles.forApp(a).forEach { (k, _) -> if (GameProfiles.isGame(k)) GameProfiles.removeIfPlain(k) } }
        controlsApp = null
        controlsWait = null
        controlsPad = null
        controlsAside = false
        controlsAt = null; controlsHanded = false   // b18i (D1)
        controlsParked = 0                          // b18i (leftovers)
        TouchTaps.pageGone()                        // D-7: the touch-spot picker goes with the page
        return controlsReturnTo.also { controlsReturnTo = null }
    }

    /** b18i (leftovers): the window (its token) whose Game controls session is set aside while that window shows a Hub page in
     *  place ([onGameControlsToHub]); 0 = none. Back on the game's page in place, the session goes on ([onHubToGameControls]);
     *  the window left as the Hub ([onHubHidden]), another window taking the Hub ([onHubShown]) or a new Game controls
     *  ([openGameControls]) ends it ([endParkedControls]). */
    private var controlsParked = 0
    private fun endParkedControls() { if (controlsParked != 0) endGameControls() }

    /** Device pass (d3 N2): Game controls on [d] became the Hub (MainActivity.becomes): the controller stays on the page — lent to
     *  the Hub now, as [onHubShown] lends it: the lock set aside until the Hub is left ([onHubHidden] restores it). Sent back to
     *  the game here, it left the Hub just opened. b18i (leftovers): the session is set aside ([controlsParked]), not ended at
     *  once — Game controls' "All apps" (now through becomes()) shows the Hub's Games page, and B there comes back to the game's
     *  page (FEATURES B5.7): an untouched new game profile dropped here left that page on a profile that no longer existed, its
     *  edits lost (Profiles.update). Leaving the Hub ends it as B would. */
    private fun onGameControlsToHub(d: Int, token: Int) {
        // b2 (review): no new window, so no onHubShown: the deck's "Sending to" reads its game's screen again (the Hub there).
        // It kept naming the game with its switch live while the Hub was in front
        deckFollow(d)
        val back = controlsReturnTo
        if (back != null) controlsParked = token   // the one session, set aside by the window that holds it
        stopPauseWatch()   // b18i (D1): the Hub stays over the game — no "paused itself" pill under it
        hubOn = d; hubToken = token
        if (AppSettings.focusLockEnabled && back != null && back != d && hubReturnTo == null) hubReturnTo = back
        applyFps()
    }

    /** Device pass (d3 N2): the Hub on screen became Game controls (MainActivity.becomes): the Hub's lend ends without a move —
     *  Game controls holds the controller now, and its close puts it back ([onGameControlsClosed]). Left set, nothing cleared it:
     *  the lock stayed set aside after Game controls closed. b18i (leftovers): the session it set aside goes on (B from the Games
     *  page "All apps" opened); with no session at all (a restored window), the lend stays and the window's stop ends it. */
    private fun onHubToGameControls(token: Int) {
        deckFollow(null)   // b2 (review): and back: Game controls in place belongs to the game under it (DeckHoldRules.keepsTarget)
        if (token != hubToken || hubOn == null) return
        if (controlsParked == token) controlsParked = 0
        else if (controlsReturnTo == null) return   // cleared here, nothing would give the lock back
        hubOn = null; hubReturnTo = null
        applyFps()
    }

    // ── The Hub has the controller while it's open (2026-09-26: tapped open on the bottom
    // screen with the controller locked there, the Hub — which lives on top — couldn't be driven).
    // The lock is set aside meanwhile (AYN's top lock lifted if the Hub is on the bottom; our own
    // bottom lock doesn't pull focus back), and restored when the Hub is left.
    /** b19: read from any thread too ([lockSuspended] through [controllerDisplay], P2-2), as [hubReturnTo] is. */
    @Volatile private var hubOn: Int? = null
    /** b18j (WI-8, device b18v v2 runs 2b / 4b): the Hub's lend of the controller — the screen it goes back to when the Hub is
     *  left — and the lock's restore an ended lend asks for. Every lend taken or ended counts: a restore still waiting when
     *  another lend is taken or ended is moot, so a finished or superseded move leaves nothing behind. Pure (FocusProbeTest). */
    internal class HubLend {
        /** The screen the controller goes back to when the Hub is left; null = no lend. Read from any thread (P2-2). */
        @Volatile var returnTo: Int? = null
            private set
        private var seq = 0
        /** A lend taken ([back]: where the controller goes back to) or ended without a move (null). */
        fun set(back: Int?) { returnTo = back; seq++ }
        /** The window holding it was left: the lend ends. Returns the lock's restore ticket ([due]), or null when none was held. */
        fun end(): Int? { if (returnTo == null) return null; set(null); return seq }
        /** Ticket [t]'s restore is still the last word on the lend: nothing was taken or ended since. */
        fun due(t: Int): Boolean = t == seq
        /** Window [token] takes the Hub while window [holder]'s lend is held: that lend is superseded and ends here (the old
         *  window's stop no longer counts: its token isn't the Hub's). True: one was. */
        fun supersede(holder: Int, token: Int): Boolean {
            if (returnTo == null || holder == token) return false
            set(null); return true
        }
        /** dfix2 (F2, R1 step 2): the window holding the lend is shown on the lock's own screen ([lockTarget]) now (a link moved
         *  the Hub back from the bottom: the same window, the same token): the lend holds nothing there and ends. True: it did,
         *  and the lock comes back now. Kept, AYN's top lock stayed lifted until the Hub was left. */
        fun backOnLockScreen(d: Int, lockTarget: Int): Boolean {
            if (returnTo == null || d != lockTarget) return false
            set(null); return true
        }
        /** dfix2 review (F3's re-ask): the lend [onHubShown] took for window [token] on [d] still stands when its thread acts (the
         *  lock write, then the focus move): that window is still the Hub ([hubToken]) on that screen ([hubOn]) and, with a lock
         *  ([lockOn]), the lend is held. A launcher tap bounces the Hub to the launcher's screen and straight back: the late
         *  focus move of the bounce's lend landed on the bottom while the lock was armed for the top (AYN's bad case). */
        fun stillOn(token: Int, d: Int, hubToken: Int, hubOn: Int?, lockOn: Boolean): Boolean =
            token == hubToken && d == hubOn && (!lockOn || returnTo != null)
    }
    private val hubLend = HubLend()
    /** device pass (P2-2): controllerDisplay reads it from any thread. b18j: [hubLend]'s; every write counts as a lend taken / ended. */
    private var hubReturnTo: Int?
        get() = hubLend.returnTo
        set(v) = hubLend.set(v)
    /** dfix2 review: read by the lend's thread too ([HubLend.stillOn]). */
    @Volatile private var hubToken = 0
    private fun onHubShown(d: Int, token: Int, landed: Boolean = false) {
        // b19 fix (H1a, F2): a Wayfinder window is up (the Hub, a page, Game controls; on any screen, a focus move or not): it
        // needs the controller, so Keyboard & mouse's hold ends first. Game controls opened on the game's own screen moved no
        // focus, and the deck kept the D-pad under it
        app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.FOCUS)
        deckOffWindow(d)      // b19 fix (H1a, review): and never under the deck, before it takes the controller
        deckFollow(d)         // b2 (O2): the deck's "Sending to" reads its game's screen again (the Hub there: Wayfinder)
        controlsGameFound()   // b18g (WI-6): Game controls' window is up — its game, detected before the window existed, switches it
        controlsShown(d)      // b18i (D1): Game controls on another screen than the game's takes the controller now
        if (MainActivity.gameControls != null) return        // Game controls does this itself
        // b18i (leftovers): another window is the Hub now (a relocation's new window): the session the old one set aside ends —
        // that window's stop no longer counts (token)
        if (token != controlsParked) endParkedControls()
        // b18j (WI-8): so does the old window's lend. Hub screen › Top from the bottom: the new top window found the controller
        // on its own screen and kept the old window's lend (AYN's top lock left lifted). The next › Bottom then ended that lend
        // as the top window stopped, and its lock restore, 150 ms later, pulled the controller and AYN's lock back to the top
        // under the new bottom Hub. Superseded, it ends here: this window takes its own lend, or the lock comes back now
        val superseded = hubLend.supersede(hubToken, token)
        hubOn = d; hubToken = token
        // 1.5-beta3 dfix (#150 D19): never under Wayfinder's black cover. A home's own "Bottom screen while it's on top" = Off
        // (Cocoon) blanked the bottom with no app open (the Hub is no tracked app), and the Hub opened there stayed unseen with
        // the controller on it. A cover that rule made comes back once the Hub is left ([onHubHidden], [coverForHub])
        blanker?.takeIf { it.isBlanked(d) }?.let { b ->
            if (policyBlanked && d == secondDisplayId()) { policyBlanked = false; coverForHub = true }
            Log.i(TAG, "Hub on display $d under the black cover: woken"); b.wake(d, ScreenLog.Why.APP_OPENED)
        }
        // dfix2 (R7a O1): the Hub moved off the screen its cover waited on: the cover applies now, as when the Hub is left
        if (HomeScreenApps.coverAgain(coverForHub, hubOn = d, screen = secondDisplayId())) { coverForHub = false; policyTopApp = null; onTopAppMaybeChanged() }
        applyFps()
        val ctl = controllerDisplay()
        if (ctl == d) {
            // dfix2 (F2, R1 step 2): the same window back on the lock's screen (a link moved it back up from the bottom): its lend
            // holds nothing there and ends, and the lock comes back now. Kept, AYN's top lock stayed 0 until the Hub was left
            val back = AppSettings.focusLockEnabled && hubLend.backOnLockScreen(d, lockTarget())
            if ((superseded || back) && AppSettings.focusLockEnabled) applyFocusLock(announce = false)
            // b3za (Z3-F2): the window moved here while in front (an outside start on the other screen): the service already
            // counts the controller here, but the Thor's pad did not drive the Hub until Home and reopen. It gets the
            // controller as the combos sheet's B gives it ([giveHubTheController]): a move, no lock written, no pill; the
            // probe runs even when a read says the focus is here (the read that said so is what left it dead)
            else if (landed) {
                Log.w(TAG, "Hub landed on display $d, controller counted on $ctl (model $focusModel): a move to it")
                focusDisplay(d, ifNeeded = false) { ok -> Log.v(TAG, "Hub landed on display $d: focus move ${if (ok) "done" else "failed"}"); syncFocusModel() }
            }
            return
        }
        if (AppSettings.focusLockEnabled) hubReturnTo = ctl
        Log.i(TAG, "Hub on display $d, controller on $ctl: the Hub takes it")
        // dfix2 review: a lend gone stale meanwhile (the window shown elsewhere, another window the Hub, the lend ended) acts no more
        fun stands() = hubLend.stillOn(token, d, hubToken, hubOn, AppSettings.focusLockEnabled)
        Thread {
            if (AppSettings.focusLockEnabled && AppSettings.focusLockTop && d != PRIMARY_DISPLAY && stands())
                PServiceBridge.exec("settings put system screen_focus_lock 0")
            handler.post { if (stands()) focusDisplay(d) { syncFocusModel() } else Log.i(TAG, "Hub on display $d: moved on, no focus move") }
        }.apply { isDaemon = true }.start()
    }
    private fun onHubHidden(token: Int) {
        deckFollow(null)   // b2 (O2): a Wayfinder window went: the deck's "Sending to" reads its game's screen again
        if (token != hubToken) return
        val left = hubOn
        hubOn = null
        // 1.5-beta3 dfix (#150 D19): the home's own bottom-screen rule waited for the Hub (or the Hub lifted its cover): it
        // applies again now that the Hub is left
        if (coverForHub) { coverForHub = false; policyTopApp = null; onTopAppMaybeChanged() }
        // b3y (T02, R5-F1): back to the app on top from the Hub with the bottom dark (the panel's "Top screen only" over the Hub):
        // its Keep on wakes it again. The Hub is ignored, so the app never changed and its rule never ran. Only a wake
        else {
            val second = secondDisplayId(); val b = blanker
            if (second != null && b != null && HomeScreenApps.keepOnAgain(topAppPolicy() == SecondScreenPolicy.KEEP_ON,
                    blanked = b.isBlanked(second), bothDark = !bothDarkState.policyMayAct(), dock = Dock.holdsBlank(second, b::isBlanked))) {
                Log.d(TAG, "policy: the Hub left, Keep on wakes the bottom again"); policyTopApp = null; onTopAppMaybeChanged()
            }
        }
        // 1.5-beta3 O-TRA1 (#150): left by Home for a home whose own settings were just edited in the Hub (Cocoon's 120 Hz and
        // bottom screen Off, the Hub opened over RetroArch): the home's event changed nothing (already the one seen there) and
        // the game stayed tracked, so they waited for the next app. A home in front on the Hub's screen: its event there.
        // Not forced (dfix3 review): dropping the game already changes policyApp(); a home that already counted had its edits
        // applied live (reapplyPolicy) or through coverForHub above, so a force would only undo the user's own change made
        // under the Hub (a 3-finger blank, a touch wake)
        left?.let { lookForHome(null, listOf(it), force = false) }
        endParkedControls()   // b18i (leftovers): Game controls turned Hub in place, left — its session ends as on B
        // b3y (T01): an Off that waited for that page applies once its session is over
        if (coverForControls && controlsAt == null) { coverForControls = false; policyTopApp = null; onTopAppMaybeChanged() }
        applyFps()
        // b18j (WI-8): the lock's restore only while it is still the last word on the lend — a Hub window shown meanwhile that
        // took the controller (a relocation's new window: its start can come after this stop) holds a new lend, ended by its own stop
        val ticket = hubLend.end()
        if (ticket == null) {
            // b3ze: no lend to end; under a lock that holds, the pad stays where the lock says, whatever a touch focused (proof line)
            if (ControllerScreen.leaveKeepsLock(false, lockHolds(), controllerDisplay(), focusModel))
                Log.w(TAG, "Hub left: controller stays on display ${controllerDisplay()} (lock), touch focus on display $focusModel: no move")
            return
        }
        handler.postDelayed({ if (hubLend.due(ticket) && AppSettings.focusLockEnabled) applyFocusLock(announce = false) }, 150)
    }
    /** Build 18 review (E1): the Hub on [d] gets the controller back (B on "Your combos") the way it took it when shown: a move,
     *  never a lock written — a set lock is set aside while the Hub is open and [onHubHidden] restores it. B took Home + right
     *  stick's path, which saves the lock: one B turned "Always on the bottom screen" into "Always on the top screen". */
    private fun giveHubTheController(d: Int) {
        if (deckInTheWay(d)) return
        val ctl = controllerDisplay()
        // only for the Hub session that will give it back (its onHubHidden clears it): a stray one would hold the lock off
        if (AppSettings.focusLockEnabled && ctl != d && hubOn == d && hubReturnTo == null) hubReturnTo = ctl
        // AYN's top lock lifted only when the Hub's close re-arms it (as onHubShown does)
        val lift = hubReturnTo != null && AppSettings.focusLockEnabled && AppSettings.focusLockTop && d != PRIMARY_DISPLAY
        Thread {
            if (lift) PServiceBridge.exec("settings put system screen_focus_lock 0")
            handler.post { switchControllerFocus(d) }
        }.apply { isDaemon = true }.start()
    }
    /** A page that holds the controller against the lock is open (the Hub, Game controls) — one that took it from another screen
     *  (as [onHubShown]'s `ctl == d`): on the lock's own screen the lock keeps it there, and the focus follows any finger. */
    /** b19 (d2): only a lend that holds something counts ([ControllerScreen.hubHolds]): with the lock moved onto the Hub's own
     *  screen it holds nothing. Any thread. */
    private fun lockSuspended() = ControllerScreen.suspended(hubHolds(), controlsReturnTo != null, controlsAside)
    /** b19 (d2): the Hub's lend holds the controller against the lock now: the Hub on another screen than the lock's. */
    private fun hubHolds() = ControllerScreen.hubHolds(hubReturnTo != null, hubOn, AppSettings.focusLockEnabled, lockTarget())
    /** b19 (d2): the user placed the controller (a send, the lock combo, Which screen, the panel's lock tile, a follow-move in
     *  "Stays where you send it"). That is the last word on where it goes: the Hub's lend ends without a move (HubLend.set
     *  counts it, so a restore still waiting is moot). It never pulls the controller back to the Hub nor keeps AYN's lock off
     *  afterwards. The lock just applied is the user's. */
    private fun lockChosen() { if (hubReturnTo != null) hubReturnTo = null }

    /** b3zc (U32, the owner's option B): a pick in Hub › Which screen. Always top / Always bottom picked while the Hub is open on
     *  another screen than that lock's: the Hub keeps the controller while it is open (it was sent away at once, and the page
     *  on screen stopped answering), and the lock applies when the Hub is left ([onHubHidden]: the lend's restore). Held as a
     *  lend to the lock's screen ([hubReturnTo]): every rule that sets the lock aside for the Hub already reads it (the
     *  re-assert, the panel's close, the wake). AYN's top lock is written off now when it is Wayfinder's (or the Thor's own:
     *  the user's pick takes over, [AynLockRules.mayClear]), so a touch on the other screen moves the focus meanwhile; the
     *  top lock is armed at the restore. Every other pick (no Hub, the Hub on that lock's screen, a lock off) as before: the
     *  lend ends and the lock applies now (an unlock keeps U02's refocus of the Hub). */
    private fun whichScreenPicked() {
        val hub = hubOn
        if (!ControllerScreen.pickWaitsForHub(AppSettings.focusLockEnabled, hub, lockTarget(), MainActivity.gameControls != null)) {
            lockChosen(); applyFocusLock(announce = true); return
        }
        ++focusLockGen   // a top lock's arming still retrying from an earlier apply stops here
        hubReturnTo = lockTarget()
        // b3zf (LOCK): the lend sets the lock aside, so the controller reads the focus model again: read the real focus (the
        // Hub keeps the pad, nothing moves). The model can be left on the other screen with no finger (b3ze: "Your combos"
        // said "Bottom screen" for 3.8 s with the pad on the Hub); onHubShown's lend and B's give-back already read it
        syncFocusModel()
        Log.w(TAG, "Which screen: ${if (AppSettings.focusLockTop) "Always top" else "Always bottom"} picked with the Hub on display $hub: it applies when the Hub is left")
        // swap_touch C3: the check, the write and its mark in one block against an arming
        if (!(AppSettings.focusLockTop && lockTarget() == PRIMARY_DISPLAY)) Thread {
            synchronized(aynLockSeq) { if (AynLockRules.mayClear(AppSettings.aynLockByUs, userChoice = true) && aynLockOn()) { PServiceBridge.exec("settings put system screen_focus_lock 0"); AppSettings.setAynLockByUs(false) } }
        }.apply { isDaemon = true }.start()
        vibrateShort()
        // 1.5-beta4 (R9, H18 b): the buzz alone read as a pick that did nothing. A confirmation: "Pop-ups that confirm
        // what you did" off drops it
        Overlays.pill(ControllerScreen.APPLIES_LATER, CueOrigin.Window(hub ?: PRIMARY_DISPLAY), group = "focus", done = true)
    }

    /** The panel closed: the controller (and its lock) go back where they were. */
    private fun onQuickPanelClosed() {
        val back = panelReturnTo ?: PRIMARY_DISPLAY
        val lockWas = panelLock
        panelReturnTo = null; panelOver = null; panelLock = null
        panelNameMemo = null   // 1.5-beta3 (panel rework): the next opening reads the windows again
        stopPanelFps()   // 1.5-beta3 (step P): the helper stops counting for the panel (the counter's own count goes on)
        if (!panelTook) return   // touch-only (#31): the game never lost the controller
        // b19: the panel's lock tile changed the lock (applied now): the user's choice, the Hub's lend ends
        if (lockWas != null && lockWas != (AppSettings.focusLockEnabled to AppSettings.focusLockTop)) lockChosen()
        // 1.4: closed because the screens went off — nothing can take focus now: at the wake. b19: the same rule as below (a lend
        // that holds the controller keeps it on the Hub; Game controls holding it gets it back at [back])
        if (!screenOn) { lockOnWake = lockHolds(); if (!lockOnWake) focusOnWake = hubOn?.takeIf { hubHolds() } ?: back; return }
        handler.postDelayed({
            val hub = hubOn
            // b19 (d2): only while the lend holds it; a lend on the lock's own screen falls to the lock below (AYN's lock re-armed)
            if (hub != null && hubHolds()) focusDisplay(hub) { syncFocusModel() }
            // device pass (P2-2): Game controls holding it against the lock gets it back too (the lock sent it to the game's
            // screen with the page still open) — [back] is where it was when the panel opened
            else if (lockHolds()) applyFocusLock(announce = false)
            else focusDisplay(back) { syncFocusModel() }
        }, 150)
    }

    /** 0 both screens · 1 top only · 2 bottom only (the other one blanked). */
    private fun currentScreenMode(): Int {
        val second = secondDisplayId() ?: return 0
        val b = blanker ?: return 0
        return when { b.isBlanked(second) -> 1; b.isBlanked(PRIMARY_DISPLAY) -> 2; else -> 0 }
    }

    private fun applyScreenMode(mode: Int) {
        val second = secondDisplayId() ?: return
        val b = blanker ?: return
        // GitHub #153 (review of 7d): two screens beside a TV, the TV shows the top one: its black cover would black out the TV.
        // The quick panel's Bottom screen only says why, as Top screen off / on does ([ScreenGate]). No TV: as before
        if (mode == 2 && screens.tvs.isNotEmpty()) { refuse(ScreenWords.TV_TOP); return }
        if (mode != 1 && b.isBlanked(second)) b.wake(second, ScreenLog.Why.SCREEN_MODE)
        if (mode != 2 && b.isBlanked(PRIMARY_DISPLAY)) b.wake(PRIMARY_DISPLAY, ScreenLog.Why.SCREEN_MODE)
        when (mode) { 1 -> b.blank(second, ScreenLog.Why.SCREEN_MODE); 2 -> b.blank(PRIMARY_DISPLAY, ScreenLog.Why.SCREEN_MODE) }
    }

    // ── FPS counter ─────────────────────────────────────────────────
    private var fpsOverlay: FpsOverlay? = null
    private var fpsWatching: String? = null

    /** Watch the top-screen app while the counter is on (sampled by the root helper). */
    /** FPS counter on the chosen screen(s), in the chosen corner. */
    fun applyFps() {
        // the idle watcher (every 2 s) and a helper reconnect both land here: with the screen off
        // they restarted the frame-rate sampler all night (review 2026-09-25)
        if (!screenOn) return
        // not over the Hub: Wayfinder is ignored in the screen tracking, so the game under it
        // still looked like that screen's app and the counter stayed over the Hub (seen while filming)
        // b18i (D1): nor over the app Game controls covers on the other screen (it covers it as the Hub does). b18n (device b18v
        // #11): nor over Game controls on the game's own screen — the panel tile says "Not over Wayfinder", yet the counter
        // stayed over the page there, reading "idle" once the game under it stopped. Only the counter steps aside: the game is
        // still counted for the pause watch (countTop / countBottom below)
        val covered = controlsAt?.takeIf { controlsReturnTo != null }
        fun appOn(d: Int?) = d?.takeIf { it != hubOn && it != covered }?.let { displayApps[it] ?: appOnDisplay(it) }?.takeIf { Shell.isPkg(it) && it !in ignoredPackages && it !in launcherPackages }
        val second = secondDisplayId()
        // GitHub #153: the top slot counts the screen the user sees (a TV with its own content) with one screen or on a TV; two: 0
        val topScreen = if (screens.layout == ScreenLayout.TWO) PRIMARY_DISPLAY else mainScreen()
        val on = AppSettings.fpsCounter
        // 1.3 (GitHub #22): an app / game can turn the counter on or off for itself
        fun wants(app: String?, screenOk: Boolean) = app != null && (GameProfiles.effective(app).fps ?: (on && screenOk))
        // GitHub #150: a home only with nothing open on either screen and its own "Shown"; not over the Hub nor what Game controls
        // covers, and once (the root helper counts by package: a home on both screens is counted on the top only)
        fun homeOver(d: Int?) = d?.takeIf { it != hubOn && it != covered }?.let { homeAppOn(it) }
        val topHome = homeOver(topScreen)
        val top = HomeScreenApps.counterOver(appOn(topScreen), topHome, topHome?.let { GameProfiles.effective(it).fps })
            ?.takeIf { wants(it, AppSettings.fpsScreens != 1) }
        val bottomHome = homeOver(second)
        val bottom = HomeScreenApps.counterOver(appOn(second), bottomHome, bottomHome?.let { GameProfiles.effective(it).fps }, top)
            ?.takeIf { wants(it, AppSettings.fpsScreens != 0) }
        // b18i (D1, option C): the game Game controls opened for is counted too, while the page is open and just after — its
        // frames tell whether it paused itself ([onFpsLook]). Its counter shows only if it is on; a screen whose counter
        // counts another app can't tell ([pauseSlotOk] false)
        val watch = pauseFor
        // 1.5-beta3 (step P): and the app the quick panel opened over, while its Frame rate card (or readout) shows ([panelFpsFor])
        val panel = panelFpsFor
        val countTop = top ?: watch?.takeIf { it.second == PRIMARY_DISPLAY }?.first ?: panel?.takeIf { it.second == PRIMARY_DISPLAY }?.first
        val countBottom = bottom ?: watch?.takeIf { it.second != PRIMARY_DISPLAY && it.second == second }?.first ?:
            panel?.takeIf { it.second != PRIMARY_DISPLAY && it.second == second }?.first
        pauseSlotOk = watch != null && (if (watch.second == PRIMARY_DISPLAY) countTop else countBottom) == watch.first
        // b18j (D1, device b18v v2): the watched game's slot is kept on its own surface — the layer that drew the most when the
        // watch began (FpsSampler / LayerPick), not the app's busiest one: Eden's window redrew its paused screen (2 frames) after
        // the close while its game surface drew none, and that read as "the game draws again"
        val keepTop = pauseSlotOk && watch?.second == PRIMARY_DISPLAY
        val keepBottom = pauseSlotOk && watch?.second != PRIMARY_DISPLAY
        // 1.5-beta3 (step P): the frame gaps of what is counted, only while a panel card shows the frame rate (no extra dumpsys)
        val detailTop = PanelFps.wanted && countTop != null
        val detailBottom = PanelFps.wanted && countBottom != null
        // build 18 (GitHub #86): a new size or style places the counter again too
        // D-12: and, Anywhere, a new level ("Shows": the widest text it keeps inside)
        val anyLevel = if (AppSettings.fpsCorner == 4) AppSettings.fpsLevel else -1
        val key = "$top|$bottom|${AppSettings.fpsCorner}|${AppSettings.fpsX}|${AppSettings.fpsY}|${AppSettings.fpsSize}|${AppSettings.fpsCompact}|$countTop|$countBottom|$keepTop|$keepBottom" + "|$detailTop|$detailBottom|$anyLevel|$topScreen"
        if (key == fpsWatching) return
        fpsWatching = key
        fun place(o: FpsOverlay?, app: String?, d: Int?): FpsOverlay? {
            if (app == null || d == null) { o?.hide(); return null }
            return (o ?: FpsOverlay(this)).also { it.show(d, AppSettings.fpsCorner, AppSettings.fpsSize, AppSettings.fpsCompact, AppSettings.fpsX, AppSettings.fpsY, AppSettings.fpsLevel) }
        }
        fpsOverlay = place(fpsOverlay, top, topScreen)
        fpsOverlayBottom = place(fpsOverlayBottom, bottom, second)
        // b18i (review): counts of what was counted before go; a line in flight from before is no count of now
        val ct = countTop; val cb = countBottom; val gen = ++countsGen
        lastCounts = null
        InputMonitor.fpsListener = { t, b, kt, kb ->
            fpsOverlay?.update(t); fpsOverlayBottom?.update(b)   // the counter: the busiest layer, as before
            if (gen == countsGen) lastCounts = (ct to t) to (cb to b)
            if (gen == countsGen) PanelFps.look(ct, t, cb, b)   // 1.5-beta3 (step P): the Frame rate card's minute
            if (pauseWatch != null) handler.post { onFpsLook(kt, kb) }   // b18i (D1): the helper's thread; b18j: the kept surface
        }
        InputMonitor.gapsListener = { slot, tag, gaps -> if (gen == countsGen) PanelFps.gaps(slot, tag, gaps) }
        val keep = FpsWire.tail(keepTop, keepBottom, detailTop, detailBottom)
        val sent = InputMonitor.send(if (countTop == null && countBottom == null) "F -" else "F ${countTop ?: "-"} ${countBottom ?: "-"}$keep")
        if (!sent) fpsWatching = null   // helper not there yet: retried when it connects
        Log.d(TAG, "fps counter → top ${top ?: "-"} · bottom ${bottom ?: "-"}${if (sent) "" else " (helper not connected yet)"}" +
            if (watch != null) " · counting $countTop / $countBottom" else "")
    }
    private var fpsOverlayBottom: FpsOverlay? = null

    // ── 1.5-beta3 (step P): the quick panel's Frame rate card ──
    /** The app the open panel counts and its screen (null: none) — only while a card shows the frame rate ([PanelFps.wanted]).
     *  With the counter off it is counted only while the panel is open: no new background cost. */
    private var panelFpsFor: Pair<String, Int>? = null

    /** The panel opened, or a frame-rate card came or went in it: count the app it opened over, on that app's screen
     *  ([panelReturnTo], as [panelApp]); "No game" over the Hub or a launcher. */
    private fun panelFpsWatch() {
        val open = QuickPanelWindow.isOpen && PanelFps.wanted
        val screen = panelReturnTo ?: PRIMARY_DISPLAY
        val slot = if (screen == PRIMARY_DISPLAY) 0 else if (screen == secondDisplayId()) 1 else -1
        val app = if (!open) null else appOn(screen)?.takeIf { Shell.isPkg(it) && it !in ignoredPackages && it !in launcherPackages }
        val want = app?.takeIf { slot >= 0 }?.let { it to screen }
        if (open) PanelFps.opened(want?.first, slot)
        if (want != panelFpsFor) { panelFpsFor = want; applyFps() }
    }

    private fun stopPanelFps() {
        PanelFps.closed()
        if (panelFpsFor != null) { panelFpsFor = null; applyFps() }
    }

    /** 1.5-beta3 (step P): the 10-minute history's questions (its own thread asks): a screen on and a game in front of one. */
    private val gameApps = ConcurrentHashMap<String, Boolean>()
    /** 1.5.1 (disc): a screen on and a game in front of one (the history's question, shared with DirectAuto). */
    private fun gameOnAScreen(): Boolean =
        screenOn && displayApps.values.any { p -> Shell.isPkg(p) && p !in launcherPackages && p !in ignoredPackages &&
            gameApps.getOrPut(p) { GameApps.isGame(this, p) } }
    private fun historyHooks() {
        PanelHistory.gameInFront = { gameOnAScreen() }
        DirectAuto.playing = { gameOnAScreen() }        // 1.5.1 (disc): "Rest the battery by itself" While playing
        PanelHistory.fpsNow = { listOfNotNull(PanelFps.lastRate(0), PanelFps.lastRate(1)).maxOrNull() }
        PanelCards.load(this)
        // 1.5-beta3 (panel rework): the switch, or Temperatures placed on any page
        PanelHistory.apply(this, PanelCards.historyWanted(this))
    }

    // ── b18i (D1, option C): "The game paused itself" after Game controls ──
    // Covered by the page, some games pause (Eden, GameNative: g1 OBS-1) and stay paused once it closes; RetroArch and PPSSPP
    // go on. The signal is the root helper's frame count ([FpsSampler]: frames SurfaceFlinger presented in the last second for
    // the app's busiest layer; 0 = nothing drawn, the counter's "idle"). Watched from the page's opening to two looks after its
    // close: it ran, then stopped while open, and still draws nothing after → the pill. A game that goes on by itself: none.
    // b18j (device b18v v2, Eden ×2): the looks count the game's own surface — the helper keeps the watched slot on the layer
    // that drew the most when the watch began ([applyFps]'s keep, FpsSampler / LayerPick): Eden's window redrew its paused screen
    // (2 frames) while its game surface drew nothing, and the busiest layer read "draws again". Any frame of the kept surface after
    // the close is still "draws again" ([GamePauseWatch.after], b18j review): an app that redraws once as it resumes and then draws
    // nothing because nothing changes has not paused itself.
    /** The judgement of the current (or just closed) opening; null = nothing watched. Read on the helper's thread. */
    @Volatile private var pauseWatch: GamePauseWatch? = null
    /** The game watched and its screen. */
    private var pauseFor: Pair<String, Int>? = null
    /** The frame count of [pauseFor]'s screen is the game's own (the counter there doesn't count another app). */
    private var pauseSlotOk = false

    /** The helper's last frame counts and the apps they counted (top, bottom); null after what is counted changed ([applyFps]). */
    @Volatile private var lastCounts: Pair<Pair<String?, Int>, Pair<String?, Int>>? = null
    @Volatile private var countsGen = 0

    /** b18i (review): "ran" needs the game drawing steadily ([GamePauseWatch]) — judged against its screen's refresh rate. A game
     *  the counter already counts there starts with its last count: the second before the page (the next look may cover
     *  only part of it). */
    private fun startPauseWatch(pkg: String, d: Int) {
        val w = GamePauseWatch(getSystemService(DisplayManager::class.java)?.getDisplay(d)?.refreshRate ?: 60f)
        lastCounts?.let { (t, b) -> (if (d == PRIMARY_DISPLAY) t else b).takeIf { it.first == pkg }?.let { w.look(it.second) } }
        pauseWatch = w; pauseFor = pkg to d
        applyFps()
    }
    private fun stopPauseWatch() {
        if (pauseWatch == null && pauseFor == null) return
        pauseWatch = null; pauseFor = null
        applyFps()
    }
    /** The page closed: watched on for the next looks only when the game ran, then stopped while it was open. */
    private fun pauseWatchClosed() { if (pauseWatch?.close() != true) stopPauseWatch() }

    /** One look of the frame count (main thread): top, bottom (-1: not counted) — the kept surface's (b18j). */
    private fun onFpsLook(top: Int, bottom: Int) {
        val (pkg, d) = pauseFor ?: return
        val w = pauseWatch ?: return
        val frames = if (!pauseSlotOk) -1 else if (d == PRIMARY_DISPLAY) top else bottom
        if (controlsReturnTo != null) { w.look(frames); return }   // the page is open
        // closed: said only while the game is the one in front on its screen, nothing of Wayfinder's over it
        val still = screenOn && displayApps[d] == pkg && !MainActivity.hubOn(d) && MainActivity.gameControls == null
        // b18i (review): the page's window is still going away (B: the service hears it before the window's stop; Home + X
        // again: before its pause) — nothing is settled in front yet: look again once it is gone, not "it left its screen"
        if (!still && MainActivity.closing()) return
        val paused = if (still) w.after(frames) ?: return else false
        stopPauseWatch()
        // release lines, no app name
        if (paused) {
            Log.w(TAG, "game controls: the game stopped drawing while the page was open and still draws nothing — the pill")
            Overlays.pill(GameWords.PAUSED_ITSELF, CueOrigin.Screen(d))
        } else Log.w(TAG, "game controls: the game " + (if (!still) "left its screen" else if (frames < 0) "can't be counted any more"
            else "draws again") + " after the page closed: no pill")
    }

    // ── Per-app performance / fan ───────────────────────────────────
    /** Two apps on screen with different wishes: the chip can only run one mode, so the
     *  most demanding request wins (a game on top asking for High isn't slowed down by a
     *  browser below asking for Standard). "Default" is not a request. Buttons and stick
     *  lights don't need this rule: they follow the app that has the controller. */
    private fun applyPerf() {
        // GitHub #153: the screens whose apps count: a game on a TV that shows its own content gets its performance, fan and
        // refresh rate too. Two screens: the top and the bottom, as before
        val screensNow = appScreens()
        val onScreens = screensNow.mapNotNull { displayApps[it] }.distinct()
        GameProfiles.forgetExcept(onScreens.toSet())
        // GitHub #150: no app open on either screen: the homes in front (their own values; none = no request, as before)
        val perfFrom = HomeScreenApps.perfApps(onScreens, screensNow.mapNotNull { homeAppOn(it) })
        val cfgs = perfFrom.map { GameProfiles.effective(it) }      // a running game's own values first
        // the most demanding of the apps on the screens wins; none asks → AYN's own setting stays
        val own = cfgs.mapNotNull { it.perf }.maxByOrNull { it.ordinal }
        // QA2: ClusterTune / Pulse installed → no clocks, no AYN mode from us (fan and Hz still). 1.5.1 (GitHub #170):
        // the same when another app holds the CPU limits (Tuners.OTHER); its next apply gives the user's mode back (perf_ours)
        val tuner = Tuners.installed(this) != null
        val pulse = Tuners.ownsFanAndHz(this)
        PerfProfiles.apply(this, if (tuner) null else own,
            if (pulse) null else cfgs.mapNotNull { it.fan }.maxByOrNull { it.ordinal },
            if (pulse) null else cfgs.mapNotNull { it.hz }.maxOrNull())
    }

    // ── Round 8: Do not disturb while playing ─────────────────────────────
    private val gameCache = HashMap<String, Boolean>()
    @Volatile private var dndBusy = false
    private var gameCacheVersion = -1
    /** A game (Android's own flag, a known emulator, or one with game profiles) on either screen →
     *  Do not disturb (priority only), if the user turned the switch on. Put back when no game is
     *  left — but only if WE turned it on and it's still as we set it (the user's own DND, or a
     *  change they made meanwhile, is never touched). The flag survives a crash. */
    private fun applyDnd() {
        // runtime state: thor_perf, which backups leave out (restoring "ours" turned the user's own DND off)
        val prefs = getSharedPreferences("thor_perf", MODE_PRIVATE)
        if (AppConfigStore.version.intValue != gameCacheVersion) { gameCache.clear(); gameCacheVersion = AppConfigStore.version.intValue }
        val byUs = prefs.getBoolean("dnd_by_us", false)
        val playing = AppSettings.dndWhilePlaying && appScreens().mapNotNull { displayApps[it] }   // #153: a TV's game too
            .any { p -> gameCache.getOrPut(p) { GameApps.isGame(this, p) } }
        if (playing == byUs || dndBusy) return
        dndBusy = true
        Thread {
          try {
            val zen = runCatching { android.provider.Settings.Global.getInt(contentResolver, "zen_mode") }.getOrDefault(0)
            if (playing) {
                if (zen != 0) return@Thread                     // DND already on: the user's, leave it alone
                if (PServiceBridge.exec("cmd notification set_dnd priority") != null) {
                    prefs.edit().putBoolean("dnd_by_us", true).apply(); Log.i(TAG, "Game on screen: Do not disturb on")
                }
            } else {
                if (zen == 1) PServiceBridge.exec("cmd notification set_dnd off")   // still ours (priority)
                prefs.edit().putBoolean("dnd_by_us", false).apply(); Log.i(TAG, "No game on screen: Do not disturb ${if (zen == 1) "off" else "left as the user set it"}")
            }
          } finally { dndBusy = false }   // a change made meanwhile: caught at the next app change
        }.apply { isDaemon = true }.start()
    }

    // ── Game companion ──────────────────────────────────────────────
    private var companionFor: String? = null

    /** A game with a companion just came to the top screen, and the bottom one is free
     *  (home, not blanked) → open its companion there. Once per arrival. */
    private fun maybeOpenCompanion() {
        val top = displayApps[PRIMARY_DISPLAY]
        if (top == companionFor) return
        companionFor = top
        if (top == null || !AppConfigStore.get(top).companion) return
        val second = secondDisplayId() ?: return
        if (displayApps[second] != null || blanker?.isBlanked(second) == true) return
        if (coveredByPresentation(second)) return   // the game's own second screen is there (1.1)
        openCompanion(top, second, auto = true)
    }

    /** [takes]: the user asked for it ("Open it now"): it takes the controller as the Hub does (GSL-040). [auto]: it opens by
     *  itself as the game arrives ([maybeOpenCompanion]; dfix2 review: the only open that hands the controller back, [GuideRules]). */
    private fun openCompanion(pkg: String, display: Int, takes: Boolean = false, auto: Boolean = false) = Thread {
        if (!Shell.isPkg(pkg)) return@Thread
        val cmp = "$packageName/${CompanionActivity::class.java.name}"
        // 1.5-beta3 dfix (GSL-039): "Your combos" on that screen steps aside first (a Presentation, above every activity there:
        // the Guide opened under it, unseen)
        MainActivity.sheetAside(display)
        // dfix2 (F5, R23b / R23c): where the controller is before the start (its real focus when no lock holds it, as homeOn reads it)
        if (auto && !lockHolds()) rootFocusedDisplay()?.let { focusModel = it }
        val keep = controllerDisplay()
        // -f NEW_TASK | NO_USER_ACTION: the game isn't told the user left it (video apps → picture-in-picture)
        val out = PServiceBridge.exec("am start --display $display -f 0x10040000 -n $cmp --es ${CompanionActivity.EXTRA_PKG} ${Shell.q(pkg)}" +
            " --ez ${CompanionActivity.EXTRA_TAKES} $takes")
        Log.i(TAG, "Companion for $pkg on display $display: ${out?.trim()}")
        // dfix2 (F5): the start took Android's focus to the Guide's screen. A Guide that doesn't take the controller leaves it with
        // the game: given back to its screen, unless AYN's top lock routes the buttons there anyway ([GuideRules]). Only as the game
        // arrives: the probe's moment of window focus mid-game is an alt-tab to a Wine game (#102 d)
        if (GuideRules.handBack(takes, auto, guideOn = display, controller = keep, aynTopLock = aynLockOn(), canRead = PServiceBridge.cachedAvailable()))
            handler.postDelayed({ focusDisplay(keep) { syncFocusModel() } }, GuideRules.SETTLE_MS)
    }.start()

    // ── App pairs / restore after a restart ─────────────────────
    @Volatile private var restoringLayout = false

    /** Open [top] on the top screen and [bottom] on the bottom one (null = leave as is).
     *  Running apps are MOVED (live task), others started there. GitHub #153: [topOn], the screen [top] goes to: the top
     *  screen, or (Open with one screen or on a TV) the screen the user sees. */
    private fun openLayout(top: String?, bottom: String?, why: String, topOn: Int = PRIMARY_DISPLAY): Boolean {
        if (!moveGate.claim()) {
            // b18g (#99): a move runs — never queued (a pair or Open is the user's choice of now), but said, not silent
            Log.w(TAG, "Layout ($why): a move is running — not opened")
            if (why != "restore after restart") sayStillMoving()
            return false
        }
        val second = secondDisplayId()
        Log.i(TAG, "Layout ($why): top=$top bottom=$bottom")
        Thread {
            try {
                refreshDisplays(); scanAllDisplayApps()
                fun place(pkg: String?, d: Int?) {
                    if (pkg == null || d == null || displayApps[d] == pkg) return
                    if (packageManager.getLaunchIntentForPackage(pkg) == null) { if (BuildConfig.DEBUG) Log.w(TAG, "Layout: $pkg not installed"); return }
                    if (blanker?.isBlanked(d) == true) handler.post { blanker?.wake(d, ScreenLog.Why.APP_OPENED) }
                    val from = displayApps.entries.firstOrNull { it.value == pkg }?.key
                    launchOnDisplay(pkg, d, aggressive = false, fromDisplay = from)
                    Thread.sleep(350)
                }
                place(top, topOn)
                place(bottom, second)
                Thread.sleep(700)
                scanAllDisplayApps()
            } catch (e: Exception) {
                Log.e(TAG, "Layout failed: ${e.message}")
            } finally {
                restoringLayout = false
                endMove()                   // b18g (#99): a swap asked for meanwhile runs now
            }
            handler.post { onTopAppMaybeChanged() }
        }.start()
        return true
    }

    private fun maybeRestoreLayoutAtBoot() {
        val (top, bottom) = Layouts.bootLayout
        if (!Layouts.restoreOnBoot || (top == null && bottom == null)) return
        if (android.os.SystemClock.elapsedRealtime() > BootRestore.WINDOW_MS) return   // not a fresh boot (e.g. reinstall)
        val boot = android.provider.Settings.Global.getInt(contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
        if (Layouts.bootRestoreDone(boot)) return
        restoringLayout = true
        // Let AYN's boot launches and the frontends settle first, then put the screens back.
        // Claimed only when it RUNS: if Android kills us before (low memory at boot), the
        // restarted service schedules it again (still within the 5 min above).
        handler.postDelayed({
            // GitHub #153: the two screens only (docked or with one screen: nothing put back, the restore not spent)
            if (screens.layout != ScreenLayout.TWO) { Log.w(TAG, "Layout restore after restart: not two screens now, skipped"); restoringLayout = false; return@postDelayed }
            if (!Layouts.claimBootRestore(boot)) { restoringLayout = false; return@postDelayed }
            if (!openLayout(top, bottom, "restore after restart")) restoringLayout = false
        }, BootRestore.WAIT_MS)
    }

    // ── Per-app screen routing ──────────────────────────────────────
    // An app set to "opens on Top/Bottom" that just OPENED on the other screen is moved
    // (its live task — no relaunch). Only on a fresh open: an app you moved yourself
    // (swap/send, or dragged there) is left alone.
    private val routedAt = ConcurrentHashMap<String, Long>()

    /**
     * Is [pkg] on [displayId]? The window scan can't see an app hidden under a permission
     * prompt — and a "failed" verify escalates to force-stop + relaunch (state lost!) —
     * so when the scan found nothing there, ask the task list before saying no.
     */
    private fun isOn(pkg: String, displayId: Int): Boolean {
        if (displayApps[displayId] == pkg) return true
        if (displayApps[displayId] != null) return false
        val t = taskDisplayOf(pkg) == displayId
        if (t && Shell.isPkg(pkg)) { displayApps[displayId] = pkg; Log.d(TAG, "Verify: $pkg found on $displayId via the task list") }
        return t
    }

    private fun resolvedDisplay(pkg: String, displayId: Int, fresh: Boolean) {
        if (swapInProgress || displayApps[displayId] == pkg || !Shell.isPkg(pkg)) return
        // 1.5-beta3 (panel rework): as an event on that screen, the top task's root names the app
        when (val f = frontOf(displayId, pkg)) {
            is ForegroundRules.Front.Take -> tookResolved(displayId, f.pkg, pkg, fresh)
            ForegroundRules.Front.Keep -> Log.d(TAG, "Display $displayId: $pkg over ${displayApps[displayId]}, kept (resolved)")
            ForegroundRules.Front.Ask -> askTaskRoot(displayId, pkg) { tookResolved(displayId, it, pkg, fresh) }
        }
    }

    /** [resolvedDisplay]'s answer: [p] in front on screen [d] ([pkg]'s own, or its task's root). */
    private fun tookResolved(d: Int, p: String, pkg: String, fresh: Boolean) {
        if (displayApps[d] == p) { if (p != pkg) Log.d(TAG, "Display $d: $pkg is in $p's task, $p stays"); return }
        val isNew = if (p == pkg) fresh else p !in displayApps.values
        displayApps[d] = p
        Log.d(TAG, "Display $d → $p (resolved${if (p != pkg) ", the task of $pkg" else ""})")
        onTopAppMaybeChanged()
        maybeRoute(p, d, isNew)
        if (isNew) maybeFirstGameTip(p, d)
    }

    /** 1.5-beta3 (panel rework): [pkg]'s window event on screen [d], decided by [ForegroundRules.front]. [root] =
     *  the top task's root just read (null: a read of the last [ForegroundRules.TASK_ROOT_CACHE_MS] for this screen and
     *  package is used); [mayAsk] = root may be asked (false after its answer). During a swap, as before: the event names
     *  the app (displayApps churns mid-swap, the watch catches up). */
    private fun frontOf(d: Int, pkg: String, root: String? = null, mayAsk: Boolean = true, read: List<String?>? = null): ForegroundRules.Front {
        val tracked = displayApps[d]
        // rule 1 with no window read: nothing tracked there, or the app's own event (most events)
        if (swapInProgress || tracked == null || tracked == pkg) return ForegroundRules.Front.Take(pkg)
        val cached = taskRoots[d to pkg]?.takeIf { android.os.SystemClock.uptimeMillis() - it.second < ForegroundRules.TASK_ROOT_CACHE_MS }
        val known = root ?: cached?.first?.ifEmpty { null }
        // rule 2 with no window read: the task root names the app
        if (known != null) return ForegroundRules.front(pkg, tracked, trackedHasWindow = false, eventIsTopAppWindow = false,
            taskRoot = known, bridgeAvailable = false)
        // final review: with root at hand the windows are read on askTaskRoot's thread, never here (a window's root is a call
        // into its app: a busy game's held the service's main thread, its combos and keys)
        if (read == null && mayAsk && PServiceBridge.cachedAvailable()) return ForegroundRules.Front.Ask
        val wins = read ?: appWindowsOn(d).orEmpty()
        return ForegroundRules.front(pkg, tracked, trackedHasWindow = tracked in wins, eventIsTopAppWindow = wins.firstOrNull() == pkg,
            taskRoot = null, bridgeAvailable = mayAsk && cached == null && PServiceBridge.isAvailable())
    }

    /** 1.5-beta3 (panel rework): root is asked for screen [d]'s top task root, off the main thread; meanwhile the tracked app
     *  stays (nothing re-applies, the panel stays open). The answer is kept [ForegroundRules.TASK_ROOT_CACHE_MS] for ([d],
     *  [pkg]) and decides, unless a newer event changed the screen meanwhile; [take] runs with the app it names. */
    private fun askTaskRoot(d: Int, pkg: String, take: (String) -> Unit = { tookFront(d, it, pkg) }) {
        val key = d to pkg
        if (!taskRootAsks.add(key)) return   // asked already: that answer decides
        val tracked = displayApps[d]
        Thread {
            // final review: the windows are read here, off the main thread; root only when they can't tell (rule 3)
            val wins = appWindowsOn(d).orEmpty()
            val fresh = taskRoots[key]?.takeIf { android.os.SystemClock.uptimeMillis() - it.second < ForegroundRules.TASK_ROOT_CACHE_MS }
            val needsRoot = fresh == null && tracked != null && ForegroundRules.front(pkg, tracked, trackedHasWindow = tracked in wins,
                eventIsTopAppWindow = wins.firstOrNull() == pkg, taskRoot = null, bridgeAvailable = true) == ForegroundRules.Front.Ask
            val root = if (needsRoot) runCatching { topTaskRoot(d) }.getOrNull() else null
            handler.post {
                taskRootAsks.remove(key)
                if (needsRoot) taskRoots[key] = (root ?: "") to android.os.SystemClock.uptimeMillis()
                if (displayApps[d] != tracked) return@post   // a newer event decided meanwhile
                when (val f = frontOf(d, pkg, root, mayAsk = false, read = wins)) {
                    is ForegroundRules.Front.Take -> take(f.pkg)
                    else -> Log.d(TAG, "Display $d: $pkg over $tracked, kept (task root ${root ?: "not read"})")
                }
            }
        }.apply { isDaemon = true }.start()
    }
    /** Panel rework: the task roots root named, per (screen, event package): the root ("" = none read) and when (uptime ms).
     *  Written on the main thread; concurrent, as displayApps, for any other reader. Old entries are overwritten, never
     *  piled up (one per screen and package seen over another app). */
    private val taskRoots = ConcurrentHashMap<Pair<Int, String>, Pair<String, Long>>()
    /** Panel rework: the reads of [askTaskRoot] on their way (one per screen and package). */
    private val taskRootAsks: MutableSet<Pair<Int, String>> = ConcurrentHashMap.newKeySet()

    /** 1.5-beta3 (panel rework): the root package of the top task on screen [d], from `dumpsys activity activities` (root; one
     *  line): the bottom-most activity of the first task listed under "Display #d" (the list is top to bottom). Null: no root
     *  daemon, the read failed, or it names no app (a home, Wayfinder, an ignored package). */
    private fun topTaskRoot(d: Int): String? {
        if (!PServiceBridge.isAvailable()) return null
        val out = PServiceBridge.exec("dumpsys activity activities | awk '/^Display #/{if (f) exit; f = substr(\$2,2) == \"$d\"} " +
            "f && index(\$0,\"* Task{\") && r != \"\" {exit} " +
            "f && index(\$0,\"* Hist \") {for (i = 1; i < NF; i++) if (\$i ~ /^u[0-9]+\$/) {split(\$(i+1), a, \"/\"); r = a[1]}} " +
            "END{print \"ROOT \" r}'")?.trim() ?: return null
        if (!out.startsWith("ROOT ")) return null
        return out.removePrefix("ROOT ").trim()
            .takeIf { Shell.isPkg(it) && it != packageName && it !in ignoredPackages && it !in launcherPackages }
    }

    /** Once ever: the first game played gets a tip on how to open its own buttons (the tour
     *  no longer explains Game controls up front — it's told when it's useful, 2026-09-25). */
    private fun maybeFirstGameTip(pkg: String, displayId: Int) {
        val prefs = getSharedPreferences("thor_settings", MODE_PRIVATE)
        if (prefs.getBoolean("tip_first_game", false) || pkg == packageName) return
        // Not for the apps found already open when the service starts (after an update it
        // fired for a launcher left open, behind the tour — test 2026-09-25)
        if (android.os.SystemClock.uptimeMillis() - connectedAt < 15_000) return
        if (AppConfigStore.get(pkg).buttonsMode == ButtonsMode.OFF || !GameApps.isGame(this, pkg)) return
        handler.postDelayed({
            // still in front? (it may have been moved by its profile in the meantime)
            val d = displayApps.entries.firstOrNull { it.value == pkg }?.key ?: return@postDelayed
            if (prefs.getBoolean("tip_first_game", false)) return@postDelayed
            // dev build 16 (theme F): in the names of the controller in hand, with this game's own combos
            val look = ButtonNames.handLook
            val gc = Say.combo(ThorAction.GAME_CONTROLS, look, pkg)
            // dev build 17 (WP10): seen once it has been on screen 2 s (the host writes the flag) — written before showing, a
            // tip covered 50 ms later by another cue was never seen again
            if (Overlays.tip(this, "tip_first_game", CueOrigin.Screen(d), listOf("Your first game with Wayfinder"),
                    listOfNotNull(gc?.let { it to "its own buttons, rapid fire, gyro" },
                        Say.hold(ThorButton.HOME.spoken(look), cap = true) to "all your combos")))
                Log.i(TAG, "First game ($pkg): showing the Game controls tip")
        }, 3000)
    }
    private val connectedAt = android.os.SystemClock.uptimeMillis()

    /** The screen holding [pkg]'s top task, from `dumpsys activity` (root; one line). */
    private fun taskDisplayOf(pkg: String): Int? {
        if (!PServiceBridge.isAvailable()) return null
        val out = PServiceBridge.exec("dumpsys activity activities | awk '/^Display #/{d=substr(\$2,2)} " +
            "index(\$0,\"mActivityComponent=$pkg/\"){print \"OK \" d; exit}'")?.trim() ?: return null
        return out.removePrefix("OK ").trim().toIntOrNull()?.takeIf { out.startsWith("OK") && it in availableDisplayIds }
    }

    /** The screen showing an app window of [pkg], from the a11y window list. */
    private fun displayOfApp(pkg: String): Int? = runCatching {
        val all = windowsNow() ?: return@runCatching null
        (0 until all.size()).firstNotNullOfOrNull { i ->
            all.keyAt(i).takeIf { all.valueAt(i).any { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION && w.root?.packageName == pkg } }
        }
    }.getOrNull()

    private fun maybeRoute(pkg: String, displayId: Int, fresh: Boolean) {
        // GitHub #153: only with two screens (one screen or on a TV, "Top" would move an app on the TV to the hidden display 0)
        if (!fresh || swapInProgress || screens.layout != ScreenLayout.TWO) return
        val want = when (AppConfigStore.get(pkg).route) {
            Route.ANY -> return
            Route.TOP -> PRIMARY_DISPLAY
            Route.BOTTOM -> secondDisplayId() ?: return
        }
        if (want == displayId) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - (routedAt[pkg] ?: 0L) < 4000) return   // never bounce
        if (!moveGate.claim()) { Log.w(TAG, "Route: a move is running — not routed now"); return }   // not stamped: it can be retried
        routedAt[pkg] = now
        Log.i(TAG, "Route: $pkg opened on $displayId → display $want")
        Thread {
            try {
                if (blanker?.isBlanked(want) == true) handler.post { blanker?.wake(want, ScreenLog.Why.APP_OPENED) }
                launchOnDisplay(pkg, want, aggressive = false, fromDisplay = displayId)
                Thread.sleep(700)
                scanAllDisplayApps()
            } catch (e: Exception) {
                Log.e(TAG, "Route failed: ${e.message}")
            } finally {
                endMove()                   // b18g (#99): a swap asked for meanwhile runs now
            }
            handler.post { onTopAppMaybeChanged() }
        }.start()
    }

    private fun getDisplayIdFromEvent(event: AccessibilityEvent): Int? {
        if (!mayReadWindows()) return null   // fix round b4f: a node's window is read from the same lists ([windowsNow])
        var source: AccessibilityNodeInfo? = null
        var window: AccessibilityWindowInfo? = null
        try {
            source = event.source ?: return null
            window = source.window ?: return null
            return window.displayId
        } catch (e: Exception) {
            Log.w(TAG, "getDisplayIdFromEvent: ${e.message}")
            return null
        } finally {
            window?.recycle()
            source?.recycle()
        }
    }

    private fun getDisplayIdFromWindowId(windowId: Int): Int? {
        if (!mayReadWindows()) return null   // fix round b4f ([windowsNow])
        try {
            for (w in windows) {
                if (w.id == windowId) {
                    return w.displayId
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "getDisplayIdFromWindowId: ${e.message}")
        }
        return null
    }

    // Scan all displays for foreground apps before acting.
    // getWindowsOnAllDisplays() returns SparseArray<List<AccessibilityWindowInfo>>
    /** The app whose window is frontmost on [displayId], straight from the window list. */
    /**
     * The buffer size of [pkg]'s visible surface, from SurfaceFlinger's composition dump
     * (`geomBufferSize=[0 0 W H]`) — tells when a moved app has really re-rendered at its
     * new screen's size. ~20 ms; null when unknown.
     */
    private fun appBufferSize(pkg: String): Pair<Int, Int>? {
        if (!Shell.isPkg(pkg) || !PServiceBridge.isAvailable()) return null   // it goes into an awk string
        val out = PServiceBridge.exec("dumpsys SurfaceFlinger | awk -v p='($pkg/' 'index(\$0,\"* Layer \")&&index(\$0,p){f=1;next} f&&/geomBufferSize/{print;exit}'") ?: return null
        val m = Regex("""geomBufferSize=\[\s*-?\d+\s+-?\d+\s+(\d+)\s+(\d+)\]""").find(out) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    /** 1.1 — another app's second screen covers [displayId]: dual-screen emulators (melonDS, Azahar,
     *  Cemu…) draw it as a Presentation window, which Android stacks above EVERY activity on that
     *  display — our quick panel or Guide opened there would sit underneath, invisible. Accessibility
     *  reports it as a (nearly) full-screen window of no known type above the apps. Our own
     *  companion screen doesn't count (the Hub's; it steps aside by itself). */
    private fun coveredByPresentation(displayId: Int): Boolean = presentationOwner(displayId) != null

    /** The app whose second screen covers [displayId] (see [coveredByPresentation]), "" if it can't be
     *  read, or null. */
    private fun presentationOwner(displayId: Int): String? = try {
        if (MainActivity.companionShowing()) null
        else presentationWindows(displayId).orEmpty().firstNotNullOfOrNull { w ->
            val pkg = w.root?.let { n -> n.packageName?.toString().also { n.recycle() } }
            // unreadable (a busy game's Presentation) = covered too, owner unknown ("")
            (pkg ?: "").takeIf { it != packageName }
        }
    } catch (e: Exception) { null }

    /** 1.5.1 (review): the windows on [displayId] that look like an app's second screen ([presentationOwner]'s test, shared
     *  with the idle timer's look for a new one): no known type (Wayfinder's own overlays are accessibility overlays, its
     *  pages applications), covering at least 80 % of it. The window list only, never a window's root (no call into the
     *  app). Null: the list unreadable. */
    private fun presentationWindows(displayId: Int): List<AccessibilityWindowInfo>? {
        val wins = windowsNow()?.get(displayId) ?: return null
        val known = setOf(AccessibilityWindowInfo.TYPE_APPLICATION, AccessibilityWindowInfo.TYPE_INPUT_METHOD,
            AccessibilityWindowInfo.TYPE_SYSTEM, AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
            AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER, AccessibilityWindowInfo.TYPE_MAGNIFICATION_OVERLAY)
        // 1.5.1 (review): by type first, and the Hub's companion screen by its title (no call into an app): ScreenSize.real
        // makes a new Context, read only when a window is left (the idle timer looks every 2 s)
        val cand = wins.filter { it.type !in known && it.title?.toString() != CompanionPresentation.WINDOW_TITLE }
        if (cand.isEmpty()) return emptyList()
        // b18g (GitHub #49): the whole screen from ScreenSize; the configuration's read made the top one 1240 px wide
        val full = ScreenSize.real(this, displayId)
        val area = full?.let { it.x.toLong() * it.y } ?: 0L
        return cand.filter { w ->
            val r = android.graphics.Rect().also { w.getBoundsInScreen(it) }
            HomeScreenApps.coversScreen(r.width(), r.height(), area)
        }
    }

    /** 1.5-beta2 (GitHub #139, review R2): an app's window is on [displayId] (a TV showing its own screen, not mirroring). The
     *  window's type only: a busy game's unreadable window counts too. Wayfinder's overlays (the panel) are not apps. */
    private fun appWindowOn(displayId: Int): Boolean = try {
        windowsNow()?.get(displayId).orEmpty().any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
    } catch (e: Exception) { false }

    /** 1.5-beta4 (T1): an app's window on [displayId] is its focused one ([appWindowOn]'s read). One display: accessibility
     *  flags a focused window on every screen, so "the first screen with one" was nearly always the top. */
    private fun focusedAppOnDisplay(displayId: Int): Boolean = try {
        windowsNow()?.get(displayId).orEmpty().any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
    } catch (e: Exception) { false }

    private fun appOnDisplay(displayId: Int): String? = try {
        topAppIn(windowsNow()?.get(displayId))
    } catch (e: Exception) { null }
    /** The package of the top application window in [wins] (one screen's windows, top first), or null. */
    private fun topAppIn(wins: List<AccessibilityWindowInfo>?): String? = try {
        if (BuildConfig.DEBUG) Log.d(TAG, "appOnDisplay: " + wins?.joinToString { w ->
            "${w.type}/${w.layer}/${w.isActive}/${w.root?.packageName}" })
        wins?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.let { w -> w.root?.let { r -> r.packageName?.toString().also { r.recycle() } } }
    } catch (e: Exception) { null }

    /** fix round b4f (main thread): true when the screens were on at the start or since ([WindowReadRules.mayRead]). */
    @Volatile private var onSinceStart = true
    /** fix round b4f: a read was held back ([windowsNow]); SCREEN_ON then looks at what went meanwhile. */
    @Volatile private var readsHeld = false
    private fun onMain(): Boolean = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    /** fix round b4f (GitHub #150 ANR loop): every window-list read of this service goes through here. Null (unknown, as an
     *  unreadable list) on the main thread while [WindowReadRules.mayRead] says the read could wait: started asleep and no
     *  wake since. A worker thread reads as before. */
    private fun mayReadWindows(): Boolean {
        if (WindowReadRules.mayRead(onMain(), screenOn, onSinceStart)) return true
        if (!readsHeld) Log.i(TAG, "window reads held on the main thread until the screens wake (started asleep)")
        readsHeld = true
        return false
    }
    private fun windowsNow(): android.util.SparseArray<List<AccessibilityWindowInfo>>? =
        if (mayReadWindows()) getWindowsOnAllDisplays() else null

    /**
     * A window went away. If it was a tracked app's (force-stopped, crashed, swiped from
     * Recents), the launcher behind it doesn't always send a "came to the front" event —
     * the dead app then stayed tracked: its performance mode, buttons and lights kept
     * applying, and "Save app pair" saved it (found 2026-09-24). Drop only what is
     * provably gone: that screen now shows the launcher and nothing else. Wayfinder's
     * own Hub / panel covering a game (its window then counts as removed too), a
     * permission dialog, an unreadable window → keep it.
     */
    private val reconcileGone = Runnable {
        if (swapInProgress || displayApps.isEmpty()) return@Runnable
        val sparse = runCatching { windowsNow() }.getOrNull() ?: return@Runnable
        var changed = false
        for ((d, pkg) in displayApps.toMap()) {
            // b18j: Recents over that screen (or just closing): it covers the app, whose window isn't listed under it — nothing
            // is gone for that; once Recents is gone, [recheckAfterRecents] reads the screen
            if (d == recentsDisplay || d == recentsLeftOn) continue
            val wins = sparse.get(d) ?: continue           // screen unknown right now: leave it
            // 1.5-beta3 (panel rework): the screen's application windows, top to bottom. One that can't be read,
            // Wayfinder's own (its Hub over a game) or an ignored one (a permission dialog) can't say what is under it: null
            val apps = ArrayList<String?>()
            var lp: String? = null   // GitHub #150: that launcher (the top-most), the one in front once the app is dropped
            for (w in wins) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = w.root ?: run { apps.add(null); null } ?: continue
                val p = root.packageName?.toString(); root.recycle()
                if (p != null && p in launcherPackages && lp == null) lp = p
                apps.add(p?.takeIf { it != packageName && it !in ignoredPackages })
            }
            when (val r = ForegroundRules.afterRemoval(pkg, apps, launcherPackages)) {
                ForegroundRules.Reconcile.Drop -> {
                    Log.d(TAG, "Display $d: $pkg's window is gone — no longer tracked")
                    displayApps.remove(d); changed = true
                    lp?.let { launcherFronts.seen(d, it) }
                }
                // the banner or helper window went and the app under it is uncovered: it sends no event of its own
                is ForegroundRules.Reconcile.Take -> uncovered(d, pkg, r.pkg)
                ForegroundRules.Reconcile.Keep -> {}
            }
        }
        if (changed) onTopAppMaybeChanged()
    }

    /** 1.5-beta3 (panel rework): a window went from screen [d]: [tracked]'s window is not there any more and [top]'s is on top.
     *  [top] is in front — named by its task's root when root can tell (a helper of the game's own task names the game, as
     *  an event does: [frontOf]). Nothing changes if the screen changed meanwhile. */
    private fun uncovered(d: Int, tracked: String, top: String) {
        fun take(p: String) {
            if (swapInProgress || displayApps[d] != tracked || p == tracked || !Shell.isPkg(p)) return
            displayApps[d] = p
            Log.d(TAG, "Display $d: $tracked's window is gone, $p is on top")
            onTopAppMaybeChanged()
        }
        if (!PServiceBridge.isAvailable()) { take(top); return }
        // final review: askTaskRoot's cache and its one read on the way (a root naming the app already tracked changed nothing,
        // so every later removal read root again, each holding the bridge's lock)
        val key = d to top
        val cached = taskRoots[key]?.takeIf { android.os.SystemClock.uptimeMillis() - it.second < ForegroundRules.TASK_ROOT_CACHE_MS }
        if (cached != null) { take(cached.first.ifEmpty { top }); return }
        if (!taskRootAsks.add(key)) return   // asked already: that answer decides
        Thread {
            val root = runCatching { topTaskRoot(d) }.getOrNull()
            handler.post {
                taskRootAsks.remove(key)
                taskRoots[key] = (root ?: "") to android.os.SystemClock.uptimeMillis()
                take(root ?: top)
            }
        }.apply { isDaemon = true }.start()
    }

    private fun scanAllDisplayApps() {
        val fallback = displayApps.toMap() // save event-based data as fallback
        // built aside and applied at the end: other threads read displayApps meanwhile (an empty
        // map for a moment reset perf / fan / lights and could wake a blanked screen)
        val found = HashMap<Int, String>()
        val dialogOn = HashSet<Int>()   // screens showing only a dialog over an app's task
        try {
            val sparse = windowsNow() ?: return   // fix round b4f: unknown now: the tracked apps stay
            Log.d(TAG, "scanAll: ${sparse.size()} displays")

            for (i in 0 until sparse.size()) {
                val displayId = sparse.keyAt(i)
                val windowList = sparse.valueAt(i) ?: continue
                Log.d(TAG, "scanAll: display $displayId has ${windowList.size} windows")
                for (w in windowList) {
                    val typeName = when (w.type) {
                        AccessibilityWindowInfo.TYPE_APPLICATION -> "APP"
                        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "IME"
                        AccessibilityWindowInfo.TYPE_SYSTEM -> "SYS"
                        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "A11Y"
                        else -> "OTHER(${w.type})"
                    }
                    if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                        Log.d(TAG, "scanAll: display $displayId — skipping window type=$typeName")
                        continue
                    }
                    val root = w.root
                    if (root == null) {
                        Log.d(TAG, "scanAll: display $displayId — app window root null")
                        continue
                    }
                    val pkg = root.packageName?.toString()
                    root.recycle()
                    if (Shell.isPkg(pkg) && pkg !in ignoredPackages) {
                        found[displayId] = pkg!!
                        if (BuildConfig.DEBUG) Log.d(TAG, "Scan: display $displayId → $pkg")
                        break
                    } else if (pkg != null) {
                        if (pkg in DIALOG_PACKAGES) dialogOn.add(displayId)
                        Log.d(TAG, "scanAll: display $displayId — skipping ignored pkg $pkg")
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "scanAll failed: ${e.javaClass.simpleName}: ${e.message}")
        }
        // Don't restore event-based fallback data: if the scan can't confirm
        // an app via its window root, the app may have been closed. Restoring
        // stale entries leads to swaps trying to reopen dead apps.
        for ((id, pkg) in fallback) {
            // A permission prompt / chooser hides its app's own window: the app is still there.
            if (!found.containsKey(id) && id in dialogOn) found[id] = pkg
        }
        // apply only the differences
        for (id in displayApps.keys.toList()) if (!found.containsKey(id)) displayApps.remove(id)
        for ((id, pkg) in found) if (displayApps[id] != pkg) displayApps[id] = pkg
    }

    // ── keys: everything runs through the user's bindings ───────────

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // dev build 17 (WP10): any button, every controller — read only (nothing consumed, nothing routed differently)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) Overlays.anyButton()
        if (aynButtonKey(event)) return took(event, "ayn")
        // An open Thor Keyboard owns the whole pad (nothing leaks to the app).
        if (app.wayfinder.keyboard.ThorKeyboardService.instance?.captureKey(event) == true) return took(event, "keyboard")
        // b19 (H1a): the Thor's Back while Keyboard & mouse holds the controller gives it back (its press and release consumed)
        if (event.keyCode == KeyEvent.KEYCODE_BACK && (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) &&
            ButtonEngine.printedButton(event) == ThorButton.BACK && ExtPadsCtl.srcOfDevice(event.device) == 0 &&
            app.wayfinder.deck.DeckHold.backKey(event.action == KeyEvent.ACTION_DOWN)) return took(event, "deck back")
        if (recentsKey(event)) return took(event, "recents")
        if (buttonEngine?.onKey(event) == true) return took(event, "engine")
        if (BuildConfig.DEBUG && event.keyCode == KeyEvent.KEYCODE_BACK) logBack(event, false)
        return false
    }

    /** 1.5-beta4 (Reddit, Back as Guide): debug builds log every Back, taken ([took]) or let through ([onKeyEvent]), with its
     *  device: the logger exists only in app/src/debug ([DebugHooks].backKey), so a release build has none. */
    private val backLog: java.lang.reflect.Method? by lazy {
        if (!BuildConfig.DEBUG) null
        else runCatching { Class.forName("app.wayfinder.DebugHooks").getMethod("backKey", KeyEvent::class.java, Boolean::class.javaPrimitiveType) }.getOrNull()
    }
    private fun logBack(event: KeyEvent, took: Boolean) { backLog?.let { m -> runCatching { m.invoke(null, event, took) } } }

    /** 1.5-beta4 (O-Y-1 probe): a key this filter consumed while a Wayfinder page is up (the
     *  Hub's window: [hubOn]), so the trace says whether the service took it before the page. Debug builds only (the release
     *  drops the line: BuildConfig.DEBUG false). Always true. */
    private fun took(event: KeyEvent, by: String): Boolean {
        if (BuildConfig.DEBUG && event.keyCode == KeyEvent.KEYCODE_BACK) logBack(event, true)
        if (BuildConfig.DEBUG && hubOn != null) Log.d("WfFocus", "service took ${event.keyCode} ${event.action} by=$by hub=$hubOn")
        return true
    }

    internal val buttonHost = object : ButtonEngine.Host {
        override fun perform(action: ThorAction, fromHold: Boolean, arg: String?, src: Int) {
            if (fromHold) vibrateShort()
            if (action == ThorAction.OPEN) Companion.open(arg) else Companion.perform(action, src)
        }

        override fun nativePress(button: ThorButton, src: Int) {
            // dev build 17 (theme G): a connected controller's Back on its own pad (its game sees its Back)
            if (button == ThorButton.BACK) { if (buttonEngine?.pressBackOnPad(src) != true) performGlobalAction(GLOBAL_ACTION_BACK); return }
            // b19 (H1a): a Home tap gives Keyboard & mouse's hold back first (then Home goes home, as ever)
            app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.HOME)
            // the welcome tour in front: a Home tap stays on it (it asks you to HOLD Home; a short press lost the tour)
            if (TourPractice.inFront) {
                // build 18 (E12, ps-F7): the pressing controller's Home ("PS goes home…"), and the tour's own button's name (B13)
                Overlays.pill("${Say.btn(ThorButton.HOME, ButtonNames.lookOfSrc(src))} goes home after the tour: hold it to see your " +
                    "combos" + (if (TourPractice.leaveShown) ", or Leave the tour" else ""), CueOrigin.Window(TourPractice.display))
                return
            }
            QuickPanelWindow.close()   // Home leaves the panel too (it's a drawer)
            swapWatchGen++             // and the user's Home wins over a post-swap watch
            recentsParkedAt = 0L       // b19: and over a Recents asked during a move (it does not open after it)
            // Android's Home only knows the TOP screen: with the controller on the bottom one,
            // Home left that screen alone and sent the top one home (2026-09-24). Home
            // goes home on the screen that HAS the controller. Only the controller's Home comes
            // here — the AYN button (also a Home key) stays AYN's drawer ([printedButton]).
            // Android's own focused screen, not our model: an app moved or opened on the other
            // screen takes focus without going through us.
            // Device pass (P2-2): [controllerDisplay] — with the Hub holding the controller against the lock, Home went home on
            // the lock's screen (the game there left), not on the Hub's.
            Thread {
                if (!lockHolds()) rootFocusedDisplay()?.let { focusModel = it }
                val target = controllerDisplay()
                if (target == PRIMARY_DISPLAY) handler.post { performGlobalAction(GLOBAL_ACTION_HOME) }
                else runCatching { goHomeOnDisplay(target) }
            }.apply { isDaemon = true }.start()
        }

        override fun showChordHint(modifier: ThorButton, chords: List<Binding>, src: Int): Boolean {
            // b19 (MORE-D21): the words from the one builder ([comboList]) Hints & pop-ups' Show it uses too; the gates stay here
            val l = comboList(modifier, chords, src) ?: return false
            if (AppSettings.chordHint == 2 && !TourPractice.active) return false   // 1.4 (GitHub #52): off (the tour still shows it)
            if (modifier == ThorButton.HOME) TourPractice.sawHint()
            // dev build 17 (WP10): a held list of ITS controller (critique K12), on the controller's screen — it covers a tip or
            // a pill there, never ends one
            return Overlays.held(Held.CHORDS, CueOrigin.Press(src), l.title, l.cells, footer = l.footer, actions = l.actions)
        }

        override fun combosOffApp(): String? {
            val pkg = currentApp() ?: return null
            if (AppConfigStore.get(pkg).buttonsMode != ButtonsMode.OFF) return null
            return runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }

        override fun showCombosOff(app: String, src: Int) {
            // D-21: Home and Back in the names of the controller that holds it
            val look = ButtonNames.lookOfSrc(src)
            // 1.5-beta3 step M (F27): in the combo list's look (its See-through)
            Overlays.held(Held.CHORDS, CueOrigin.Press(src), GameWords.combosOff(app, Say.btn(ThorButton.HOME, look), Say.btn(ThorButton.BACK, look)),
                emptyList(), actions = emptyList())
        }

        // dev build 17 (critique K12, WP10): only [src]'s list — not another controller's, the Recents hint, the shift list
        // or a tip (it hid every table)
        override fun hideChordHint(src: Int) { Overlays.release(Held.CHORDS, src) }

        override fun currentApp(): String? = controllerDisplay().let { d -> displayApps[d] ?: homeAppOn(d) }   // GitHub #150: a home's own combos

        override fun shieldAnalog(on: Boolean) {
            if (on) analogShield.raise(controllerDisplay())
            else analogShield.lower()
        }

        override fun systemReleased() { handler.removeCallbacks(extAfterRelease); handler.postDelayed(extAfterRelease, 50) }

        override fun standsIn(src: Int, b: ThorButton): Boolean = ExtPadsCtl.standsIn(this@ForegroundAppService, src, b)
        override fun padAyn(src: Int, down: Boolean) = this@ForegroundAppService.padAyn(src, down)

        // b19 (H7, ps-F9): "Game + combos" — over a game its Home's tap is the game's PS / Guide; over a Wayfinder window
        // (the Hub, Game controls) or the tour it does Home's usual job ([nativePress]). b19 fix: the window on top read at
        // the press (a controller's Home only), not [wayfinderOnTop]: that one is refreshed every 500 ms, so a tap just after
        // Game controls closed went home and left the game, and one just after a page opened sent a MODE the Hub ate
        override fun homeTapToGame(src: Int): Boolean =
            src > 0 && ExtPadsCtl.homeTapsToGame(this@ForegroundAppService, src, appOnDisplay(controllerDisplay()) == packageName, TourPractice.inFront)
        /** 1.5.1 (disc): GitHub D165, "Home opens the panel" (Quick panel page; on by default). The engine asks after a
         *  binding and a "Game + combos" Home; toggleQuickPanel puts the panel on the TV (docked) or the bottom screen with the
         *  controller. A connected controller counts: its own player (src > 0) or one playing as the Thor's (by its switch, so
         *  the Thor's own Home tap counts too then: both are src 0). */
        override fun homeOpensPanel(src: Int): Boolean =
            TvHomeRules.opensPanel(1, bound = false, toGame = false, docked = Dock.docked,
                fromController = src > 0 || ExtPadsCtl.seatPadHere() != null,
                takes = PanelRules.takes(AppSettings.panelTakesController, Dock.docked), on = AppSettings.tvHomePanel,
                panelOpen = QuickPanelWindow.isOpen, allowed = Features.allows(ThorAction.QUICK_MENU), tour = TourPractice.inFront)
        /** b19 fix (H1a): Home went to Android unowned (no combo of Home in this app: its combos Off): a Home tap there gives
         *  Keyboard & mouse's hold back as [nativePress] does, or the deck kept the controller from the launcher and the game. */
        override fun homeUnowned(src: Int) { if (src == 0) app.wayfinder.deck.DeckHold.end(app.wayfinder.deck.DeckHoldRules.End.HOME) }
        /** A0 (no native change): its MODE pressed on its own pad and let go 60 ms later, as Back's short press
         *  ([ButtonEngine.pressBackOnPad]); the game reads KEYCODE_BUTTON_MODE from that player's own device. */
        override fun gameHomeTap(src: Int) {
            if (!ExtPadsCtl.canPress(src)) return              // its pad went away meanwhile: nothing (never Android's Home)
            ExtPadsCtl.press(src, ThorInput.BTN_MODE, 1)
            handler.postDelayed({ ExtPadsCtl.press(src, ThorInput.BTN_MODE, 0) }, ExtEngine.TAP_MS)
        }

        // b19 (ps-F17): Test it composed, in front (resumed, its window focused) and on the controller's screen: the Thor keeps
        // a focused window per screen, so a page on top must not take the Home of a game played on the bottom one. The
        // volatile reads first: the screen is asked only while the page is up
        // b3za (Z3-F3, Z4-F1): the page's window's screen now ([PadTest.screen]), and each first press says why when it is not held
        override fun testHolds(): Boolean {
            if (!PadTest.active) return false
            val ctl = controllerDisplay(); val screen = PadTest.screen()
            val holds = PadTestRules.holds(PadTest.inFront, ctl, screen)
            if (!holds) Log.w(TAG, "Test it: press not held (in front ${PadTest.inFront}, page on $screen, controller on $ctl, model $focusModel)")
            return holds
        }
        override fun testPress(b: ThorButton, down: Boolean, src: Int) = PadTest.onHeld(b, down, src)
        override fun awake(): Boolean = screenOn
    }
    /** b19 (MORE-D21): the combo list of [modifier] held on controller [src]: its title, cells and footer; null = nothing to
     *  list. One builder: holding the button ([buttonHost]'s showChordHint) and Hints & pop-ups' Show it ([postPreview]) both
     *  read it, so the preview never differs from the real list. No gate and no side effect here: the Off choice and the
     *  tour's step stay in showChordHint. */
    private fun comboList(modifier: ThorButton, chords: List<Binding>, src: Int): HeldWords.Lines? {
        // dev build 17 (theme G, D4): on a controller with no Back / AYN of its own, Home + Select / Start stand for them —
        // not where the user has a combo of their own (it wins, [ButtonEngine.standDown])
        val look = ButtonNames.lookOfSrc(src)
        val extra = if (modifier == ThorButton.HOME) ExtPadsCtl.standInsOf(this, src)?.let { si ->
            Say.standInLines(ExtRules.StandIns(si.back && chords.none { it.trigger.button == ThorButton.SELECT },
                si.ayn && chords.none { it.trigger.button == ThorButton.START }), look, aynJob()) }.orEmpty() else emptyList()
        if (chords.isEmpty() && extra.isEmpty()) return null
        // 1.5-beta3 step M (F4): in the order you gave them (as stored until you arrange them: ControlsStore.listed)
        val shown = ControlsStore.listed(chords)
        // In words: where the controller is and how it behaves (several ways to route it —
        // the hint says which one is on), then the combos, the button in bold
        // 1.3.2: the AYN button's own hold fires while you read its combos — so the list says what it does
        // build 18 (E6, MORE-21): actions by their titles, as everywhere else ("Game controls", not "game controls")
        val holdLine = if (modifier == ThorButton.AYN) AppSettings.aynHold?.let { listOf("keep holding" to chordLabel(it)) }.orEmpty() else emptyList()
        // build 18 (E12, ps-F14): holding a connected controller's Home, what its own Back / AYN-job buttons do alone (a
        // DualSense player never found Recent apps on a touchpad double-click) — a line under the list, at its width
        val also = if (modifier == ThorButton.HOME && src > 0) HeldWords.also(ownButtons(), look)?.let { listOf("Also" to it) }.orEmpty()
            else emptyList()
        // dev build 15 (WP2, plan F-b): in the names of the controller holding it ("Keep PS held… △") — FocusCue draws
        // PlayStation's marks from the text. Build 18 (E12, MORE-D32): what to do first, then where the controller is
        // 1.5-beta3 step M (F27): each cell's action (the Cards look's icon); the stand-in lines are no combo's
        return HeldWords.Lines(listOf(Say.keepHeld(modifier, look), controllerWhere()),
            shown.map { it.trigger.button.spoken(look) to chordLabel(it) } + extra + holdLine, footer = also,
            actions = shown.map { it.action } + extra.map { null } + holdLine.map { AppSettings.aynHold })
    }

    /** b19 (MORE-D21): Show it on Hints & pop-ups ([showPreview]): [which] hint from its one builder, on screen [display] (the
     *  Hub's), under its own token ([Held.PREVIEW]): it sits where the real one sits ([CueSpot]), never takes the focus or a
     *  touch, and a new one replaces it. No tour step and no Off gate: the page draws the button only while the hint is on.
     *  Main thread. */
    private fun postPreview(which: HintPreview, display: Int) {
        val o = CueOrigin.Window(display)
        when (which) {
            // the real one's style, place and time (Held.RECENTS)
            HintPreview.RECENTS -> HeldWords.recents(AppSettings.recentsHint, ButtonNames.handLook)?.let {
                Overlays.held(Held.PREVIEW, o, emptyList(), it, at = AppSettings.recentsHintAt, compact = true, limitMs = Held.RECENTS.maxMs) }
            HintPreview.COMBOS -> {
                // what holding Home here would list (ButtonEngine's hint: the app with the controller), in the hand's names;
                // Back's or AYN's list when Home has none
                val src = ButtonNames.handSrc
                val all = ControlsStore.effective(buttonHost.currentApp())
                val l = HeldWords.listButton(all, standIns = ExtPadsCtl.standInsOf(this, src) != null)
                    ?.let { m -> comboList(m, all.filter { it.trigger.modifier == m }, src) }
                if (l == null) { Overlays.pill("Nothing to show: you have no combos", o); return }
                // shown at once, for its reading time (a held list stays while held: here nobody holds it)
                val words = CueContent.Table(l.title, l.cells, footer = l.footer).words()
                Overlays.held(Held.PREVIEW, o, l.title, l.cells, footer = l.footer,
                    limitMs = CueTiming.readMs(words).coerceAtLeast(HeldWords.PREVIEW_MIN_MS), actions = l.actions)
            }
        }
    }

    /** dev build 17 (theme G): what a controller's AYN button's tap does, as the combo list says actions. */
    private fun aynJob(): String = if (AppSettings.aynButtonOurs) chordLabel(AppSettings.aynTap) else ThorAction.AYN_DRAWER.title
    private val analogShield by lazy { AnalogShield(this) }

    /** A combo's action in the held list. Build 18 (E6, MORE-21): its title as the app writes it ("Keyboard & mouse", "Open
     *  Chrome") — the list had lower-case copies ("keyboard & mouse"). */
    private fun chordLabel(b: Binding): String =
        if (b.action == ThorAction.OPEN) OpenTargets.label(this, b.arg) else chordLabel(b.action)
    private fun chordLabel(a: ThorAction): String = a.title.replace(" → ", " to ").replace("→", "to")

    /** Build 18 (E12, ps-F14): what a controller's own Back and AYN-job buttons do alone — the combos with no first button on
     *  Back (its tap doing Back says nothing), and the AYN button's tap (AYN's drawer while the button isn't Wayfinder's) and
     *  hold. [HeldWords.also] keeps the ones that controller has a button of its own for. */
    private fun ownButtons(): List<HeldWords.Own> =
        ControlsStore.active().filter { it.trigger.modifier == null && it.trigger.button == ThorButton.BACK && it.action != ThorAction.BACK }
            .map { HeldWords.Own(ThorButton.BACK, it.trigger.press, chordLabel(it)) } +
            listOfNotNull(HeldWords.Own(ThorButton.AYN, Press.TAP, aynJob()),
                AppSettings.aynHold?.takeIf { AppSettings.aynButtonOurs }?.let { HeldWords.Own(ThorButton.AYN, Press.HOLD, chordLabel(it)) },
                // 1.5-beta2 (Q8, GitHub #51): its double tap, when one is set
                AppSettings.aynDouble?.takeIf { AppSettings.aynButtonOurs }?.let { HeldWords.Own(ThorButton.AYN, Press.DOUBLE_TAP, chordLabel(it)) })

    /** Where the controller is now, in words — build 18 (E12, V16): the strip's and the combos sheet's mode words
     *  ([Say.controllerMode]); the combos that move it are in the list itself. */
    private fun controllerWhere(d: Int = controllerDisplay()) =
        HeldWords.where(screenName(d), AppSettings.focusLockEnabled, AppSettings.focusSticky, AppSettings.focusLockTop)

    /** Build 18 (E12): the held list's words — pure (OverlayRulesTest). b19 (MORE-D21): and the Recents hint's (HintPreviewTest). */
    internal object HeldWords {
        /** A press of a controller's own Back / AYN-job button with no modifier, and what it does. */
        class Own(val button: ThorButton, val press: Press, val what: String)

        /** b19 (MORE-D21): a combo list's words: its [title] lines, its (button, action) [cells] and its [footer] ("Also"). */
        data class Lines(val title: List<String>, val cells: List<Pair<String, String>>, val footer: List<Pair<String, String>>,
                         /** 1.5-beta3 step M (F27): each cell's action, null for a line that is no combo's. */
                         val actions: List<ThorAction?> = emptyList())

        /** b19 (MORE-D21): Show it's combo list stays at least this long (a short list's reading time is 1.5 s). */
        const val PREVIEW_MIN_MS = 3000L

        /** b19 (MORE-D21): the list Show it shows: Home's, as holding Home would show it (its combos, or the stand-in lines of
         *  a controller with no Back / AYN of its own: [standIns]), else Back's, else AYN's; null = no list at all. */
        fun listButton(bindings: List<Binding>, standIns: Boolean): ThorButton? {
            fun has(m: ThorButton) = bindings.any { it.trigger.modifier == m }
            return when {
                has(ThorButton.HOME) || standIns -> ThorButton.HOME
                has(ThorButton.BACK) -> ThorButton.BACK
                has(ThorButton.AYN) -> ThorButton.AYN
                else -> null
            }
        }

        /** b19 (MORE-D21): the Recents hint's cells, built here for the real one ([enterRecents]) and for Show it
         *  ([postPreview]): the two never differ. [mode] = [AppSettings.recentsHint]: 0 words, 1 symbols, 2 off (null). [look]:
         *  the names of the controller in hand. */
        fun recents(mode: Int, look: PadLook): List<Pair<String, String>>? {
            fun m(b: ThorButton) = Say.menu(b, look)   // the button for that meaning, in the hand's names (dev build 15, WP2; 17: Say)
            // build 18 (E4, pF19 / MORE-11): Select and Start named on the controller in hand ("Create" / "Options" on a DualSense) —
            // plain names, a cue is View text
            val select = Say.btn(ThorButton.SELECT, look); val start = Say.btn(ThorButton.START, look)
            // build 18 (E8, ps-F3): X closes a card too (a Thor habit) — the hint names both; close all takes two presses
            val close = "${m(ThorButton.Y)} / ${m(ThorButton.X)}"
            // 1.3 (GitHub #13): full, compact (one slim line of symbols, no title) or off; top centre or a corner
            return when (mode) {
                2 -> null
                // build 18 (E4 addendum, MORE-D19): the symbols are drawn icons (FocusCue: CueIcons), never a typed ↗ × ⌂ ↩
                1 -> listOf("◀ ▶" to "", m(ThorButton.A) to CueIcons.OPEN.toString(), close to CueIcons.CLOSE.toString(),
                    "$select ×2" to CueIcons.CLOSE_ALL.toString(), start to CueIcons.HOME.toString(), m(ThorButton.B) to CueIcons.BACK.toString())
                // 1.3.2: one line with words, at the very top (a titled two-row card covered the middle card)
                else -> listOf("Recent apps" to "", "◀ ▶" to "browse", m(ThorButton.A) to "open", close to "close",
                    select to "twice: close all", start to "home", m(ThorButton.B) to "back")
            }
        }

        /** Which ones a short line keeps first: Back twice (Recent apps), Back held, the AYN-job tap, then the rest. */
        private val RANK = listOf(ThorButton.BACK to Press.DOUBLE_TAP, ThorButton.BACK to Press.HOLD, ThorButton.AYN to Press.TAP,
            ThorButton.BACK to Press.TRIPLE_TAP, ThorButton.AYN to Press.HOLD, ThorButton.BACK to Press.TAP)

        /** ps-F14: "touchpad click ×2: Recent apps · hold: Move / swap apps · Mute: Quick panel" — at most [max], each button
         *  named once, in [look]'s names (A15). A button the controller has none of its own for (null name: Home + Select stands
         *  in, and the list's stand-in lines say it) is left out; null = nothing to add. */
        fun also(own: List<Own>, look: PadLook, max: Int = 3): String? {
            fun name(b: ThorButton) = when (b) { ThorButton.BACK -> look.back; ThorButton.AYN -> look.ayn; else -> null }
            val shown = own.filter { name(it.button) != null }
                .sortedBy { o -> RANK.indexOf(o.button to o.press).let { if (it < 0) RANK.size else it } }.take(max)
                .sortedWith(compareBy<Own>({ if (it.button == ThorButton.BACK) 0 else 1 }, { it.press.ordinal }))
            if (shown.isEmpty()) return null
            var last: ThorButton? = null
            return shown.joinToString(" · ") { o ->
                val p = when (o.press) { Press.TAP -> ""; Press.DOUBLE_TAP -> "×2"; Press.TRIPLE_TAP -> "×3"; Press.HOLD -> "hold" }
                val head = if (o.button != last) listOfNotNull(name(o.button), p.ifEmpty { null }).joinToString(" ") else p
                last = o.button
                "$head: ${o.what}"
            }
        }

        /** V16: "Controller on the top screen — follows touch" ([Say.controllerMode], the strip's words); a lock names its
         *  screen once: "Controller always on the bottom screen". */
        fun where(screen: String, lock: Boolean, sticky: Boolean, top: Boolean): String {
            val mode = Say.controllerMode(lock, sticky, top)
            return if (lock && !sticky) "Controller $mode" else "Controller on the $screen: $mode"
        }
    }

    private fun vibrateShort() {
        try {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
            Log.w(TAG, "Vibrate failed: ${e.message}")
        }
    }

    // ── swap / send logic ────────────────────────────────────────────────

    private data class Move(val pkg: String, val fromDisplay: Int, val toDisplay: Int)

    /**
     * Apps that hang for good if they're paused while moving to the other screen. RetroArch
     * (N64 core, threaded renderer): the move makes it rebuild its video driver; paused at
     * that moment (a swap's incoming app covering it first), its main thread waits for the
     * core, which waits for the main thread — ANR, black screen (Conker, 2026-09-24;
     * reproduced on the first swap, traces kept). A plain move never
     * pauses it, so these just leave first.
     */
    private val PAUSE_FRAGILE = setOf("com.retroarch", "com.retroarch.aarch64", "com.retroarch.ra32")

    /** Returns where the controller belongs after the swap (b18g, #99: a queued swap starts from there — [runSwap]); null
     *  when nothing moved. b18g: each way out that moves nothing leaves a W line — release keeps W, and W lines carry no
     *  app name (those stay DEBUG-gated, proguard-release.pro). */
    private fun performSwapOrSend(ctlHint: Int? = null): Int? {
        swapWatchGen++
        refreshDisplays()
        scanAllDisplayApps() // fresh scan from all displays before acting
        val ids = availableDisplayIds
        if (ids.size < 2) {
            Log.w(TAG, "Only ${ids.size} display(s) — nothing to do")
            return null
        }

        // 1.5-beta3 (D-18): the Thor's two screens, never a TV listed before the bottom one (it was ids[0] / ids[1])
        val d0 = PRIMARY_DISPLAY
        val d1 = secondDisplayId() ?: run {
            Log.w(TAG, "No bottom screen among ${ids.size} displays: nothing to do")
            return null
        }
        // Validate tracked apps are actually launchable (not uninstalled/closed ghosts)
        var app0 = displayApps[d0]
        var app1 = displayApps[d1]
        if (app0 != null && packageManager.getLaunchIntentForPackage(app0) == null) {
            if (BuildConfig.DEBUG) Log.w(TAG, "Tracked app $app0 on display $d0 has no launch intent — dropping")
            else Log.w(TAG, "swap: the app tracked on display $d0 has no launch intent — dropped")
            displayApps.remove(d0)
            app0 = null
        }
        if (app1 != null && packageManager.getLaunchIntentForPackage(app1) == null) {
            if (BuildConfig.DEBUG) Log.w(TAG, "Tracked app $app1 on display $d1 has no launch intent — dropping")
            else Log.w(TAG, "swap: the app tracked on display $d1 has no launch intent — dropped")
            displayApps.remove(d1)
            app1 = null
        }

        Log.d(TAG, "State: display $d0→$app0, display $d1→$app1")
        // 1.4: the screen the controller is on now — its app may be the one that moves. b18g (#99): a swap queued
        // behind another starts where that one left the controller ([ctlHint]): its follow is still on its way to the main
        // thread, and the focus model isn't updated during a move — read now, the controller "went with" the wrong app.
        val ctlDisplay = ctlHint ?: controllerDisplay()
        val sendGen = userSendGen            // 1.5-beta3 (swap_touch C6): a send of the user's after this wins over the follow

        // Duplicate from MULTIPLE_TASK: same app on both displays — clean up
        if (app0 != null && app0 == app1) {
            if (BuildConfig.DEBUG) Log.w(TAG, "Duplicate $app0 on both displays — force-stop + relaunch on d$d1")
            else Log.w(TAG, "swap: the same app on both displays — force-stop + relaunch on d$d1, no swap")
            launchOnDisplay(app0, d1, aggressive = true)
            Thread.sleep(1500)
            scanAllDisplayApps()
            Log.d(TAG, "After cleanup: d$d0→${displayApps[d0]}, d$d1→${displayApps[d1]}")
            return null
        }

        // Build list of intended moves
        val moves: List<Move>
        when {
            app0 != null && app1 != null -> {
                Log.d(TAG, "Swap: $app0 \u2194 $app1")
                moves = listOf(Move(app0, d0, d1), Move(app1, d1, d0))
            }
            app0 != null -> {
                Log.d(TAG, "Send: $app0 \u2192 display $d1")
                moves = listOf(Move(app0, d0, d1))
            }
            app1 != null -> {
                Log.d(TAG, "Send: $app1 \u2192 display $d0")
                moves = listOf(Move(app1, d1, d0))
            }
            else -> {
                Log.w(TAG, "No tracked apps on any display")
                return null
            }
        }

        // 1.3 (GitHub #29): another app's second screen (NeoStation's, a dual-screen game's) covers the
        // target screen — Android keeps it above every app there: the moved app would be hidden under it
        // (the screen looks frozen). Say so instead. (An app's OWN second screen is its business.)
        for (move in moves) {
            val owner = presentationOwner(move.toDisplay)?.takeIf { it.isNotEmpty() && it != move.pkg } ?: continue
            val name = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(owner, 0)).toString() }.getOrDefault(owner)
            Log.w(TAG, "swap: display ${move.toDisplay} is another app's second screen — not moving under it")
            Overlays.pill("The ${screenName(move.toDisplay)} shows $name's second screen: an app can't go under it. Turn it off in $name to swap.",
                CueOrigin.Screen(move.fromDisplay))
            return null
        }

        // 1.4: the controller goes with its app ("Follows touch", "Stays where sent"; not "Always top / bottom")
        // …per app too (Games page / Game controls → More): its own choice, else the Controller page's switch
        val followMove = if (!(AppSettings.focusLockEnabled && !AppSettings.focusSticky))
            moves.firstOrNull { it.fromDisplay == ctlDisplay }?.takeIf { AppSettings.followsMove(it.pkg) } else null
        var followed = false
        var ctlAfter = ctlDisplay           // b18g (#99): where the controller belongs after this swap (the return value)
        fun follow(move: Move) {
            if (followed) return
            followed = true
            ctlAfter = move.toDisplay
            val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(move.pkg, 0)).toString() }.getOrDefault("the game")
            handler.post {
                // swap_touch C6: the user sent the controller after this was decided (Home + right stick): that send stays
                if (!SendWins.followAllowed(sendGen, userSendGen)) { Log.w(TAG, "controller stays where it was sent during the move"); return@post }
                Log.i(TAG, "controller follows ${move.pkg} to ${move.toDisplay}")
                if (AppSettings.focusSticky) {
                    // "Stays where sent": as if sent there — the lock moves with it (b19: and the Hub's lend ends, as for a send)
                    lockChosen()
                    AppSettings.setFocusLock(true, top = move.toDisplay == PRIMARY_DISPLAY)
                    applyFocusLock(announce = false)
                } else focusDisplay(move.toDisplay) { syncFocusModel() }
                Overlays.pill("The controller went with $label", CueOrigin.Screen(move.toDisplay), group = "focus", done = true)
            }
        }

        // 1.5-beta3 (D-19, SCR-138): a screen an app moves to is woken first, as app pairs and Opens on do — the game landed
        // under the black cover. (Out of Both dark, a wake brings both screens back: onWoken.)
        for (d in SwapRules.toWake(moves.map { it.toDisplay }) { blanker?.isBlanked(it) == true }) handler.post { blanker?.wake(d, ScreenLog.Why.APP_OPENED) }

        // ── Phase 1: gentle launches ──
        // Fast path: binder task-move or shell am commands (pservice/Shizuku/root);
        // slow path: trampoline activities that need UI round-trips.
        val fastPath = PServiceBridge.isAvailable() || TaskMover.isUsable() || RootHelper.isAvailable()

        // Anti-flash ordering: bring the app INCOMING to the built-in/top screen
        // in FIRST, so it covers the outgoing app before that one leaves. Moving
        // the top app away first would briefly reveal the task beneath it in the
        // top display's back-stack (launcher or last app) — the visible "flash".
        // The unavoidable sub-frame gap is pushed to the secondary screen instead.
        // (Built-in display is the lower id — 0 on the Thor.)
        val primaryDisplay = minOf(d0, d1)
        // …except an app that hangs when it's PAUSED mid-move: it leaves first, so nothing
        // covers it on its own screen at the moment it rebuilds its video for the new one
        // (the slide overlay hides the flash anyway). See [PAUSE_FRAGILE].
        val gentleOrder = moves.sortedWith(
            compareByDescending<Move> { it.pkg in PAUSE_FRAGILE }.thenByDescending { it.toDisplay == primaryDisplay })

        // The visible part of a move: apply the reparents, then (for a send)
        // return the vacated screen to Home so only the selected app moves — it
        // would otherwise reveal whatever sits beneath in its back-stack.
        val applyMoves = {
            for ((i, move) in gentleOrder.withIndex()) {
                // No inter-move delay on the binder fast path: the two reparents
                // must land back-to-back so the cover lands in one frame window.
                if (i > 0) Thread.sleep(if (fastPath) 0 else 300)
                launchOnDisplay(move.pkg, move.toDisplay, aggressive = false, fromDisplay = move.fromDisplay, reopenOk = true)
            }
            if (moves.size == 1) goHomeOnDisplay(moves[0].fromDisplay)
        }

        // Wrap the move in a content slide (fast/binder path only — the
        // trampoline path is too slow to hide cleanly). We pre-capture each
        // source screen (fast root screencap) and hand the bitmaps to the
        // animator, which slides them between displays while the real reparent
        // happens underneath — motion and move are simultaneous.
        val slides = moves.map { it.fromDisplay to it.toDisplay }
        // Capture ALL involved displays (from AND to). For a send, the target
        // display needs its own frosted backdrop too, otherwise the incoming card
        // slides in over a black BASE_DIM (a black gap).
        val involved = (slides.map { it.first } + slides.map { it.second }).distinct()
        val caps = if (animateMoves && fastPath && ScreenCapture.isAvailable())
            ScreenCapture.captureDisplays(this, involved) else emptyMap()
        if (caps.size == involved.size && caps.isNotEmpty()) {
            // Each covered screen waits for the moved app to show up on it — or, for a
            // send, the vacated screen for its home (anything but the app that left).
            val expect = moves.map { OverlayAnimator.Expect(it.toDisplay, it.pkg, arrives = true) } +
                (if (moves.size == 1) listOf(OverlayAnimator.Expect(moves[0].fromDisplay, moves[0].pkg, arrives = false)) else emptyList())
            (overlayAnimator ?: OverlayAnimator(this).also { overlayAnimator = it })
                .animateSlide(slides, primaryDisplay, caps, expect, ::appOnDisplay, ::appBufferSize, applyMoves)
        } else {
            applyMoves()
        }

        // ── Phase 2: verify after delay ──
        Thread.sleep(if (fastPath) 800 else 1500)
        // 1.3.2: an app reopened on the other screen (Firefox) cold-starts: give it time instead of "retrying" it
        if (moves.any { android.os.SystemClock.uptimeMillis() - (reopenedAt[it.pkg] ?: 0L) < 5000 }) {
            for (i in 0 until 10) {
                if (moves.all { taskDisplayOf(it.pkg) == it.toDisplay }) break
                Thread.sleep(300)
            }
        }
        scanAllDisplayApps()

        val clean = mutableSetOf<Move>()
        val duplicates = mutableListOf<Move>()
        val failed = mutableListOf<Move>()
        val isSend = moves.size == 1
        for (move in moves) {
            val onTarget = isOn(move.pkg, move.toDisplay)
            val onSource = displayApps[move.fromDisplay] == move.pkg
            when {
                onTarget && !onSource -> {
                    Log.d(TAG, "Verify OK: ${move.pkg} clean on display ${move.toDisplay}")
                    clean.add(move)
                }
                onTarget && onSource -> {
                    if (BuildConfig.DEBUG) Log.w(TAG, "Verify DUPLICATE: ${move.pkg} on BOTH display " +
                        "${move.fromDisplay} and ${move.toDisplay}")
                    duplicates.add(move)
                }
                else -> {
                    if (BuildConfig.DEBUG) Log.w(TAG, "Verify FAIL: ${move.pkg} NOT on display ${move.toDisplay} " +
                        "(found: ${displayApps[move.toDisplay]})")
                    failed.add(move)
                }
            }
        }

        followMove?.takeIf { it in clean && SendWins.followAllowed(sendGen, userSendGen) }?.let { follow(it) }

        // Handle duplicates: app IS on target, just also lingers on source.
        // For sends: accept — source will be covered by launcher, no action needed.
        // For swaps: companion app should cover source; if not, skip to aggressive.
        val needsAggressive = mutableListOf<Move>()
        for (move in duplicates) {
            if (isSend) {
                Log.d(TAG, "DUPLICATE (send): ${move.pkg} on target — accepting, " +
                    "source covered by launcher")
                clean.add(move)
            } else {
                val companionCoversSource = moves.any {
                    it != move && it.toDisplay == move.fromDisplay && it in clean
                }
                if (companionCoversSource) {
                    Log.d(TAG, "DUPLICATE (swap): ${move.pkg} — companion covers source, accepting")
                    clean.add(move)
                } else {
                    if (BuildConfig.DEBUG) Log.w(TAG, "DUPLICATE (swap): ${move.pkg} — companion didn't cover source, " +
                        "needs aggressive cleanup")
                    needsAggressive.add(move)
                }
            }
        }

        // 1.3 (GitHub #28): on its screen but covered — a frontend (iiSU, NeoStation…) brought its main
        // screen forward when Wayfinder returned the other screen to it. To the front, as it was.
        if (failed.isNotEmpty() && PServiceBridge.isAvailable()) {
            val covered = failed.filter { taskDisplayOf(it.pkg) == it.toDisplay }
            for (move in covered) {
                Log.i(TAG, "covered after the move: ${move.pkg} on ${move.toDisplay} (found ${displayApps[move.toDisplay]}) — to the front")
                PServiceBridge.frontTask(this, move.pkg, move.toDisplay)
            }
            if (covered.isNotEmpty()) {
                Thread.sleep(500)
                scanAllDisplayApps()
                covered.filter { isOn(it.pkg, it.toDisplay) }.forEach { failed.remove(it); clean.add(it) }
            }
        }

        // ── Phase 3: gentle retry for moves that haven't landed yet ──
        // Some apps (RetroArch) are slow to appear on the target display.
        // Re-attempt with gentle launch to preserve app state before force-stopping.
        // Only for genuine failures — duplicates already on target skip this.
        val needsForceRetry = mutableListOf<Move>()
        if (failed.isNotEmpty()) {
            for ((i, move) in failed.withIndex()) {
                if (i > 0) Thread.sleep(300)
                Log.d(TAG, "Gentle retry: ${move.pkg} → display ${move.toDisplay}")
                launchOnDisplay(move.pkg, move.toDisplay, aggressive = false, fromDisplay = move.fromDisplay)
            }
            Thread.sleep(if (fastPath) 1000 else 2000)
            scanAllDisplayApps()

            for (move in failed) {
                val onTarget = isOn(move.pkg, move.toDisplay)
                if (onTarget) {
                    Log.d(TAG, "Gentle retry OK: ${move.pkg} now on display ${move.toDisplay}")
                    clean.add(move)
                } else {
                    if (BuildConfig.DEBUG) Log.w(TAG, "Gentle retry FAIL: ${move.pkg} still not on display ${move.toDisplay}")
                    needsForceRetry.add(move)
                }
            }
        }
        // Merge: duplicates that need aggressive go straight to force retry
        needsForceRetry.addAll(needsAggressive)

        // ── Phase 4: aggressive retry (force-stop + relaunch) as last resort ──
        // Force-stop kills ALL instances (including duplicates), then CLEAR_TASK
        // relaunches a single fresh instance on the target display.
        for ((i, move) in needsForceRetry.withIndex()) {
            val stillOnSource = displayApps[move.fromDisplay] == move.pkg
            val companionCoversSource = moves.any { it != move && it.toDisplay == move.fromDisplay && it in clean }
            if (stillOnSource && !isSend && !companionCoversSource) {
                if (BuildConfig.DEBUG) Log.w(TAG, "${move.pkg} still on display ${move.fromDisplay}, " +
                    "companion didn't cover it: skipping aggressive")
                continue
            }
            // 1.3 (GitHub #28): never kill an app that is still running — a game in progress (RetroArch came
            // back at its main menu). Its task goes to the front of its target screen instead.
            val liveOn = if (move in needsAggressive) null else taskDisplayOf(move.pkg)   // duplicates: cleaned up as before
            if (liveOn != null) {
                Log.w(TAG, "the app is running (task on $liveOn) — not force-stopping it; to the front of ${move.toDisplay}")
                if (liveOn != move.toDisplay) launchOnDisplay(move.pkg, move.toDisplay, aggressive = false, fromDisplay = liveOn)
                PServiceBridge.frontTask(this, move.pkg, move.toDisplay)
                clean.add(move)
                continue
            }
            if (i > 0) Thread.sleep(300)
            Log.d(TAG, "Aggressive retry: ${move.pkg} → display ${move.toDisplay} " +
                "(send=$isSend, companionCovers=$companionCoversSource)")
            launchOnDisplay(move.pkg, move.toDisplay, aggressive = true)
            clean.add(move)
        }

        // Update tracking: build final state first to avoid swap conflicts
        // (sequential remove+put would cause second move to delete first move's result)
        val finalState = mutableMapOf<Int, String?>()
        for (move in clean) {
            finalState[move.fromDisplay] = null
            finalState[move.toDisplay] = move.pkg
        }
        for ((displayId, pkg) in finalState) {
            if (Shell.isPkg(pkg)) displayApps[displayId] = pkg!!
            else displayApps.remove(displayId)
            // b19 (R1): the app this move left there, which Quickstep did not see come forward (Recents' B, [movedOnto])
            if (Shell.isPkg(pkg)) movedOnto[displayId] = pkg!! else movedOnto.remove(displayId)
        }
        followMove?.takeIf { it in clean && SendWins.followAllowed(sendGen, userSendGen) }?.let { follow(it) }
        // not following: the controller where it belongs — the vacated screen's home took the focus on a send
        if (!followed) {
            val real = rootFocusedDisplay()
            // device pass (P2-2): the lock only where it holds the controller — a page holding it against the lock keeps it
            // swap_touch C6: a send made during the move: where the user sent it (the lock already moved with a lock or "Stays")
            val sent = SendWins.sentDuring(sendGen, userSendGen)
            if (sent) Log.w(TAG, "controller stays where it was sent during the move")
            val want = SendWins.belongs(lockHolds(), lockTarget(), sent, userSentTo, ctlDisplay)
            val putGen = userSendGen
            ctlAfter = want
            if (real != null && real != want) handler.post {
                if (!SendWins.followAllowed(putGen, userSendGen)) return@post   // a newer send: it moved the controller itself
                Log.i(TAG, "after the move: input focus on $real, the controller belongs on $want — putting it back")
                if (lockHolds()) applyFocusLock(announce = false) else focusDisplay(want) { syncFocusModel() }
            }
        }

        // 1.3 (GitHub #28, #29): a frontend (iiSU…) answers its screen coming back by bringing its main
        // screen forward — over the app that just moved there. Back to the front (the game as it was).
        // Its own thread (the swap is over), ~3 s; a new swap or the user's Home stops it.
        if (PServiceBridge.isAvailable() && clean.isNotEmpty()) {
            val gen = ++swapWatchGen
            val watched = clean.toList()
            Thread {
                for (wait in longArrayOf(600, 900, 1500)) {
                    Thread.sleep(wait)
                    for (move in watched) {
                        if (gen != swapWatchGen) return@Thread
                        val now = appOnDisplay(move.toDisplay) ?: continue
                        // b18n (GitHub #102 b): Recents over the moved app is the user's, never a frontend covering it — launcher3
                        // hosts it and answers CATEGORY_HOME, so it is a "launcher" package. Read on that screen too: the window
                        // list can show Recents before its own event has reached the main thread (which ends this watch)
                        val launcher = now in launcherPackages
                        val recents = launcher && (recentsDisplay == move.toDisplay || recentsStillOpen(move.toDisplay))
                        if (!RecentsRules.coversMoved(now, move.pkg, launcher, recents) || taskDisplayOf(move.pkg) != move.toDisplay) continue
                        Log.w(TAG, "another app covered the moved one — bringing it back to the front")
                        PServiceBridge.frontTask(this, move.pkg, move.toDisplay)
                    }
                }
            }.apply { isDaemon = true }.start()
        }
        // b18g (#99): one line per swap that ran, in release too — with the early ways out above, every swap asked for leaves one
        Log.w(TAG, "swap done: ${clean.size} of ${moves.size} moved, controller → $ctlAfter${if (followed) " (went with its app)" else if (SendWins.sentDuring(sendGen, userSendGen)) " (where you sent it)" else ""}")
        return SendWins.hintAfter(sendGen, userSendGen, ctlAfter)   // swap_touch C6: sent during the move, a queued swap reads it fresh
    }

    /** Bumped by every swap, the user's Home and (b18n, #102 b) Recents opening: a running post-swap watch stops. */
    @Volatile private var swapWatchGen = 0

    private fun launchOnDisplay(pkg: String, targetDisplayId: Int, aggressive: Boolean, fromDisplay: Int? = null,
                                reopenOk: Boolean = false) {
        // b19 review (R1): every Wayfinder move of an app onto a screen goes through here (a swap or send, a route, a pair,
        // Open, the restore after a restart): Quickstep may not have seen it come forward there ([movedOnto], Recents' B)
        if (Shell.isPkg(pkg)) movedOnto[targetDisplayId] = pkg
        // 1.5-beta3 dfix (SCR-144): and "Your combos" up on that screen steps aside, so the app is seen (the sheet is a
        // Presentation, above every activity there: Clock opened by a combo stayed under it, its BOTTOM chip still "Home screen")
        MainActivity.sheetAside(targetDisplayId)
        val shizukuReady = ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission()
        // 1.3.2: apps that break after a live move (Firefox) are reopened on the other screen instead — only for
        // the user's own move of a running app, with a real force-stop (never in retries, routing, Open, pairs)
        val reopen = !aggressive && reopenOk && reopensOnMove(pkg) && PServiceBridge.isAvailable() &&
            taskDisplayOf(pkg)?.let { it != targetDisplayId } == true
        if (reopen) reopenedAt[pkg] = android.os.SystemClock.uptimeMillis()
        @Suppress("NAME_SHADOWING") val aggressive = aggressive || reopen

        if (aggressive) {
            // A real force-stop needs root/shell authority; killBackgroundProcesses
            // is a weak last resort (and a no-op against other apps on Android 14+).
            when {
                PServiceBridge.isAvailable() -> {
                    Log.d(TAG, "Aggressive: pservice force-stop $pkg")
                    PServiceBridge.forceStop(pkg)
                }
                shizukuReady -> {
                    Log.d(TAG, "Aggressive: Shizuku force-stop $pkg")
                    ShizukuHelper.forceStop(pkg)
                }
                RootHelper.isAvailable() -> {
                    Log.d(TAG, "Aggressive: root force-stop $pkg")
                    RootHelper.forceStop(pkg)
                }
                else -> {
                    Log.d(TAG, "Aggressive: fallback kill $pkg")
                    tryKillApp(pkg)
                }
            }
            Thread.sleep(500)
        }

        if (!aggressive) {
            // Best move quality: reparent the LIVE task via binder — no new
            // instance (no duplicates), no relaunch (state preserved), works on
            // singleTask apps that ignore every launch-time hint. Ordered by how
            // little setup each needs on this device:
            //   1) AYN's pservice root daemon (zero setup, always on) → RootMover
            //   2) Shizuku's binder (needs the Shizuku app)
            //   3) su/root binder (needs a rooted device)
            if (PServiceBridge.isAvailable() &&
                PServiceBridge.moveTaskViaBinder(this, pkg, targetDisplayId, fromDisplay)) {
                Log.i(TAG, "pservice binder move → $pkg → display $targetDisplayId")
                return
            }
            if (TaskMover.moveTaskToDisplay(pkg, targetDisplayId)) return
            if (RootHelper.isAvailable() && RootHelper.moveTaskViaBinder(this, pkg, targetDisplayId, fromDisplay)) {
                Log.i(TAG, "Root binder move → $pkg → display $targetDisplayId")
                return
            }

            // Next: 'am start --display' with root/shell authority —
            // reuses the existing task in most cases (no MULTIPLE_TASK dupes)
            if (PServiceBridge.isAvailable() && PServiceBridge.startOnDisplay(this, pkg, targetDisplayId)) {
                Log.i(TAG, "pservice am start → $pkg → display $targetDisplayId")
                return
            }
            if (shizukuReady && ShizukuHelper.startOnDisplay(this, pkg, targetDisplayId)) {
                Log.i(TAG, "Shizuku am start → $pkg → display $targetDisplayId")
                return
            }
            if (RootHelper.isAvailable() && RootHelper.startOnDisplay(this, pkg, targetDisplayId)) {
                Log.i(TAG, "Root am start → $pkg → display $targetDisplayId")
                return
            }
            if (BuildConfig.DEBUG) Log.w(TAG, "No privileged launch worked for $pkg, falling back to trampoline")
        }

        // Trampoline fallback — CLEAR_TASK for aggressive, MULTIPLE_TASK for gentle
        val trampolineIntent = Intent(this, TrampolineActivity::class.java).apply {
            putExtra(TrampolineActivity.EXTRA_TARGET_PKG, pkg)
            putExtra(TrampolineActivity.EXTRA_TARGET_DISPLAY, targetDisplayId)
            putExtra(TrampolineActivity.EXTRA_AGGRESSIVE, aggressive)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        try {
            val opts = ActivityOptions.makeBasic()
            opts.setLaunchDisplayId(targetDisplayId)
            startActivity(trampolineIntent, opts.toBundle())
            Log.i(TAG, "${if (aggressive) "AGGRESSIVE" else "Gentle"} trampoline → $pkg → display $targetDisplayId")
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.e(TAG, "Trampoline launch failed for $pkg: ${e.message}", e)
        }
    }

    /** Return a display to its launcher/home, via the best available backend. */
    // display → "pkg/Activity" of the launcher screen last seen there.
    private val launcherScreens = ConcurrentHashMap<Int, String>()

    private fun rememberLauncherScreen(displayId: Int, pkg: String, cls: String) {
        if (launcherScreens[displayId] == "$pkg/$cls") return
        val isActivity = runCatching { packageManager.getActivityInfo(android.content.ComponentName(pkg, cls), 0) }.isSuccess
        if (isActivity) launcherScreens[displayId] = "$pkg/$cls"
    }

    /** 1.3.1 — a second-screen home (SECONDARY_HOME): the default launcher's own if it has one,
     *  else any; "pkg/Activity" as `am start -n` wants it. */
    private fun secondaryHome(): String? = runCatching {
        val i = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.SECONDARY_HOME")
        val all = packageManager.queryIntentActivities(i, 0).mapNotNull { it.activityInfo }
        val def = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        (all.firstOrNull { it.packageName == def } ?: all.firstOrNull())?.let { "${it.packageName}/${it.name}" }
    }.getOrNull()

    /** Not seen yet (e.g. just after a restart): ask the activity list which launcher
     *  screen sits on [displayId]. One output line — pservice returns only the first. */
    private fun findLauncherScreen(displayId: Int): String? {
        if (!PServiceBridge.isAvailable() || launcherPackages.isEmpty()) return null
        val pk = launcherPackages.joinToString("|")   // (a "." matching any char is harmless here)
        val out = PServiceBridge.exec("dumpsys activity activities | sed -n '/^Display #$displayId/,/^Display #[^$displayId]/p' | grep -m1 -oE 'u0 ($pk)/[^ }]+'")
            ?.trim()?.removePrefix("u0 ")?.takeIf { it.contains('/') } ?: return null
        val (pkg, c) = out.split('/', limit = 2)
        val full = if (c.startsWith(".")) "$pkg/$pkg$c" else out
        Log.d(TAG, "Launcher screen on display $displayId: $full")
        return full
    }

    /** 1.1 — "Close this app": the app on the screen that has the controller is closed (force-stopped,
     *  like swiping it away in Recents) and that screen goes home. Never Wayfinder, a launcher or
     *  the system UI; a note says what was closed. */
    /** 1.4 (Reddit): a quick finger swipe across the middle of the controller's screen ([dx], [dy] = direction). */
    fun swipe(dx: Int, dy: Int) = handler.post {
        val d = controllerDisplay()
        // b18g (GitHub #49): the whole screen from ScreenSize (the configuration's read centred it at x 620 on the top)
        val size = ScreenSize.real(this, d) ?: return@post
        val w = size.x.toFloat(); val h = size.y.toFloat()
        // from 25 % before the centre to 25 % after it, in the swipe's direction
        val path = android.graphics.Path().apply {
            moveTo(w / 2 - dx * w * 0.25f, h / 2 - dy * h * 0.25f); lineTo(w / 2 + dx * w * 0.25f, h / 2 + dy * h * 0.25f)
        }
        val g = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 180)).setDisplayId(d).build()
        injectGesture(g, null, null)
    }

    /** 1.4 (GitHub #51): AYN's own drawer — the broadcast AYN's framework sends for the AYN button's short press
     *  A protected broadcast: sent through the system service. */
    fun openAynDrawer() = Thread {
        AynModeWatch.drawerOpened()                    // 1.5 (GitHub #159): a bottom screen off chosen in it stays a while
        QuickPanelWindow.close()
        val out = PServiceBridge.exec("am broadcast -a action.tcc.button.key.event -p com.odin.dualscreen.assistant " +
            "--ez key_action_down false --ez key_isLongPress false")
        if (out == null) Overlays.pill("AYN's drawer can't open (system access missing)", CueOrigin.Press(ButtonNames.handSrc))
    }.apply { isDaemon = true }.start()

    fun closeCurrentApp(other: Boolean = false, target: Pair<Int, String>? = null) {
        // 1.5.1 (final review): the panel's "Close this app" tile passes the app it named and its screen ([panelTarget]): that
        // app is closed, not another read (a covered bottom screen named the top game but closed the app under its cover)
        if (target != null && QuickPanelWindow.isOpen) QuickPanelWindow.close()
        // 1.3: from the quick panel, the app it's about (the controller is on the panel's own screen)
        val here = target?.first ?: if (QuickPanelWindow.isOpen) (panelReturnTo ?: PRIMARY_DISPLAY).also { QuickPanelWindow.close() }
            else focusedDisplayId()
        // 1.4 (Reddit): or the OTHER screen's app
        val d = if (!other) here else (if (here == PRIMARY_DISPLAY) secondDisplayId() ?: return else PRIMARY_DISPLAY)
        val pkg = (target?.second ?: appOnDisplay(d) ?: displayApps[d])
            ?.takeIf { Shell.isPkg(it) && it != packageName && it !in ignoredPackages && it !in launcherPackages }
        if (pkg == null) { Overlays.pill("Nothing to close on this screen", CueOrigin.Screen(d), group = "close"); return }
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        vibrateShort()
        Thread {
            val ok = PServiceBridge.isAvailable() && PServiceBridge.forceStop(pkg)
            handler.post {
                if (!ok) { Overlays.pill("Couldn't close $label", CueOrigin.Screen(d), group = "close"); return@post }
                displayApps.entries.removeAll { it.value == pkg }
                Overlays.pill("Closed $label", CueOrigin.Screen(d), group = "close", done = true)
            }
            if (ok) goHomeOnDisplay(d)
        }.apply { isDaemon = true }.start()
    }

    /** b18p review (GitHub #97): true when something was started on [displayId] (a start can take Android's focus there,
     *  [homeOn]); false: nothing to start, or it failed. The other callers ignore it. */
    private fun goHomeOnDisplay(displayId: Int): Boolean {
        // The bottom screen's home is a secondary launcher activity (e.g. a frontend's
        // external-display screen), which the HOME intent can't reach: "am start --display 4
        // -c HOME" brought the TOP screen's home to the front instead, covering the app just
        // sent up (2026-09-23). So re-open the launcher screen we saw there.
        if (displayId != PRIMARY_DISPLAY) {
            val comp = launcherScreens[displayId] ?: findLauncherScreen(displayId)?.also { launcherScreens[displayId] = it }
            if (comp != null && PServiceBridge.isAvailable()) {
                val out = Shell.component(comp)?.let { PServiceBridge.exec("am start --display $displayId -n $it -f 0x10020000") }
                Log.d(TAG, "Home on display $displayId → $comp: ${out?.trim()}")
                if (out != null && !out.contains("Error")) return true
            }
            if (comp == null) {
                val second = secondaryHome()
                if (second != null && PServiceBridge.isAvailable()) {
                    val out = PServiceBridge.exec("am start --display $displayId -n $second -f 0x10020000")
                    Log.d(TAG, "Home on display $displayId → second-screen home $second: ${out?.trim()}")
                    if (out != null && !out.contains("Error")) return true
                }
                Log.d(TAG, "No known home for display $displayId — left as is")
                Overlays.pill("No home screen found for this screen: open your launcher there once", CueOrigin.Screen(displayId))
                return false
            }
        }
        val ok = homeByBackend(displayId)
        if (ok) {
            Log.d(TAG, "Sent display $displayId to Home")
            return true
        }
        // Non-privileged fallback: start the HOME intent aimed at that display.
        // Secondary displays may refuse it, but it's the best we can do without a backend.
        try {
            val home = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opts = ActivityOptions.makeBasic().apply { launchDisplayId = displayId }
            startActivity(home, opts.toBundle())
            Log.d(TAG, "Sent display $displayId to Home (intent fallback)")
            return true
        } catch (e: Exception) {
            Log.w(TAG, "goHomeOnDisplay $displayId failed: ${e.message}")
            return false
        }
    }

    /** [displayId]'s HOME started on that display by a privileged backend (`am start --display`); false: none, or it failed.
     *  b18p (GitHub #97): also the top's Home in [homeOn] — named by its display, never Android's focused one. */
    private fun homeByBackend(displayId: Int): Boolean = when {
        PServiceBridge.isAvailable() -> PServiceBridge.goHomeOnDisplay(displayId)
        ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission() ->
            ShizukuHelper.goHomeOnDisplay(displayId)
        RootHelper.isAvailable() -> RootHelper.goHomeOnDisplay(displayId)
        else -> false
    }

    private fun tryKillApp(pkg: String) {
        // killBackgroundProcesses is the only kill available without Shizuku/root.
        // Below Android 14 it only kills background processes; on Android 14+ it
        // no longer affects other apps AT ALL (silently ignored). Best effort only —
        // the real fix is Shizuku's force-stop.
        try {
            val am = getSystemService(ActivityManager::class.java)
            am.killBackgroundProcesses(pkg)
            Log.d(TAG, "killBackgroundProcesses $pkg called")
        } catch (e: Exception) {
            Log.d(TAG, "killBackgroundProcesses $pkg: ${e.message}")
        }
    }

    /** The one writer of the screens ([screens], [bottomDisplayId], [panelBottomId], [screensForUi]). Any thread: the display
     *  listener (main), a swap or a layout (their threads). */
    private fun refreshDisplays() {
        val dm = getSystemService(DisplayManager::class.java)
        val shown = dm.displays
        val ids = shown.map { it.displayId }
        val facts = shown.map { SecondDisplay.facts(it) }
        // GitHub #153: one source of truth. 1.5-beta3 (D-18): the bottom is the Thor's own, never a TV first; null with one
        // screen or docked with the bottom dark. The Thor undocked: TWO, its bottom panel, as before
        val s = Screens.ofFacts(facts, PRIMARY_DISPLAY)
        val bottom = s.second
        if (ids != availableDisplayIds || s != screens) Log.w(TAG, "screens: $ids, layout ${s.layout}, bottom $bottom, panel " +
            "${s.panelBottom}, tv ${s.tv}" + (s.addOn?.let { ", second screen plugged in: $it (${AppSettings.externalIs.key})" } ?: "") +
            // slice 7d-2: a plugged-in screen's size as read (? = unknown or made up by Android: a TV), the one fact the add-on rests on
            facts.filter { it.id != PRIMARY_DISPLAY && it.valid && !it.private && !SecondDisplay.builtIn(it) }
                .joinToString("") { f -> ", size of ${f.id}: " + (f.inches?.let { String.format(java.util.Locale.ROOT, "%.1f in", it) } ?: "?") } +
            if (facts.any { it.type == null }) ", type unread: by name" else "")   // ids only
        // 1.5-beta4 (T6): each plugged-in screen's type (the Odin 3's TV type is the main unknown of GitHub #153)
        if (ids != availableDisplayIds || s != screens) facts.filter { it.id != PRIMARY_DISPLAY && it.valid && !it.private && !SecondDisplay.builtIn(it) }.forEach { f -> Log.w(TAG, "screens: type of ${f.id}: ${ScreenRules.typeName(f.type)}") }
        val oldPanel = panelBottomId
        // 1.5.1 (GitHub #162): a dock or an undock moves the controller ([dockFocus]). 1.5.1 (final review): a new process's
        // first read compares with the layout the last process saw this boot ([DockFocusRules.lastSeen]), not with the unread
        // ONE: a restart while docked is no dock
        val first = !screensRead
        val oldLayout = (if (first) DockFocusRules.lastSeen(runCatching { layoutSeenFile().readText() }.getOrNull(), bootCount()) else null)
            ?: screens.layout
        screensRead = true
        availableDisplayIds = ids
        screens = s
        if (first || oldLayout != s.layout) runCatching { layoutSeenFile().writeText(DockFocusRules.seenLine(bootCount(), s.layout)) }
        if (oldLayout != s.layout) handler.post { dockFocus(oldLayout, s.layout) }
        bottomDisplayId = bottom
        panelBottomId = s.panelBottom
        handler.post { screensState.value = screens }   // the latest, on the main thread
        // 1.5-beta3 (bottom_black): a cover on a screen that went is forgotten; the old bottom screen's, when another one is the
        // bottom now, is lifted (every way back reaches the bottom screen only). Dock's stays. GitHub #153: the panel, not the
        // feature view: docking must never lift a bottom cover the user put up (the feature view goes null there)
        blanker?.let { b ->
            val ch = BlackCoverRules.atScreensChange(oldPanel, s.panelBottom, ids, b.blanked(), PRIMARY_DISPLAY) { Dock.holdsBlank(it, b::isBlanked) }
            ch.gone.forEach { b.forget(it) }
            ch.lift.forEach { Log.w(TAG, "bottom screen $it → ${s.panelBottom}: its cover lifted"); b.wake(it, ScreenLog.Why.SCREENS_CHANGED) }
        }
        launcherFronts.keepOnly(availableDisplayIds)   // GitHub #150: a screen gone (a TV unplugged): its home goes
        // 1.5-beta4 (T5): the keys' screen went with them up: they close (the pad stayed theirs until B). Main thread, the latest
        handler.post { keyboardOverlay?.displayId?.let { d -> if (d !in availableDisplayIds) app.wayfinder.keyboard.ThorKeyboardService.instance?.overlayScreenGone(d) } }
    }

    /** 1.5.1 (GitHub #162): the follow-up look of a dock ([dockFocus]), one at a time. */
    private val dockFocusFollow = Any()

    /** 1.5.1 (final review): where [refreshDisplays] keeps the layout it saw ([DockFocusRules.seenLine]), and this boot's
     *  number (Android's boot count, -1 unread: then nothing read back counts). */
    private fun layoutSeenFile() = java.io.File(noBackupFilesDir, "screens_layout")
    private fun bootCount(): Int =
        runCatching { android.provider.Settings.Global.getInt(contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)

    /**
     * 1.5.1 (GitHub #162): the layout went from [old] to [new] ([refreshDisplays]). Docked, both built-in screens go dark,
     * and the controller's keys stayed where they were (the bottom screen, or display 0 behind Wayfinder's own top lock while
     * the TV shows its own content): the Thor's controls did nothing until a screen was woken and tapped. Now the lock is
     * applied again (docked its target is the main screen, [lockTarget]) or, unlocked, the controller goes to the main
     * screen; once more after Dock's first check if the real focus still isn't there ([DockFocusRules.followUp]). At the
     * undock the user's own lock target comes back. Main thread.
     */
    private fun dockFocus(old: ScreenLayout, new: ScreenLayout) {
        if (instance !== this) return
        fun act(a: DockFocusRules.Act) = when (a) {
            DockFocusRules.Act.APPLY_LOCK -> applyFocusLock(announce = false)
            DockFocusRules.Act.MOVE_TO_MAIN -> focusDisplay(mainScreen()) { syncFocusModel() }
            DockFocusRules.Act.NONE -> Unit
        }
        val a = DockFocusRules.onLayout(old, new, AppSettings.focusLockEnabled && !lockSuspended())
        handler.removeCallbacksAndMessages(dockFocusFollow)
        if (a == DockFocusRules.Act.NONE) return
        Log.w(TAG, "screens: $old → $new, controller: $a")
        act(a)
        if (new != ScreenLayout.DOCKED) return
        handler.postAtTime({
            if (instance !== this || screens.layout != ScreenLayout.DOCKED) return@postAtTime
            Thread {
                val real = rootFocusedDisplay()
                val ayn = aynLockOn()
                handler.post {
                    if (instance !== this || screens.layout != ScreenLayout.DOCKED) return@post
                    val holds = AppSettings.focusLockEnabled && !lockSuspended()
                    val main = mainScreen()
                    if (!DockFocusRules.followUp(real, main, ayn, holds, PRIMARY_DISPLAY)) return@post
                    Log.w(TAG, "screens: docked, controller focus on $real (AYN's top lock ${if (ayn) "on" else "off"}), main $main: again")
                    act(if (holds) DockFocusRules.Act.APPLY_LOCK else DockFocusRules.Act.MOVE_TO_MAIN)
                }
            }.apply { isDaemon = true }.start()
        }, dockFocusFollow, android.os.SystemClock.uptimeMillis() + DockFocusRules.FOLLOW_UP_MS)
    }

    private val packagesReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { handler.post { detectLaunchers() } }
    }

    private fun detectLaunchers() {
        // FallbackHome in com.android.settings responds to CATEGORY_HOME but isn't a real launcher (HomeScreenApps.NOT_HOMES;
        // GitHub #150: one function with the pages, homeApps)
        for (pkg in homeApps(this)) {
            launcherPackages.add(pkg)
            ignoredPackages.add(pkg)
        }
        Log.d(TAG, "Detected launchers: $launcherPackages")
    }
}

/** The input layer's profile for the app that has the controller (fx/wfmap.h tokens). */
/** [pkg] = an app, or a game profile's key (`<pkg>#<game>`, see [GameProfiles]). */
internal fun padProfileFor(pkg: String?, mouse: PadRemap? = null): String {
    val cfg = pkg?.let { Profiles.get(it) } ?: return ""     // Wayfinder itself: raw (the test page)
    val face = cfg.face?.let { "L=${it.wire}" }.orEmpty()       // dev build 15 (WP2): positions only (PlayStation = x)
    // round 8: the all-games stick / trigger shape where this profile has none of its own
    val d = AppSettings.stickDefaults
    fun merge(own: StickShape, all: StickShape) = StickShape(
        dead = if (own.dead == 0) all.dead else own.dead, full = if (own.full == 100) all.full else own.full,
        curve = if (own.curve == 0) all.curve else own.curve)
    // 1.5-beta4 (item 8): Mouse mode's controls ([mouse]) in place of the app's; its face and combos stay
    val r = (mouse ?: cfg.remap ?: PadRemap()).let { r ->
        r.copy(stickL = merge(r.stickL, d.stickL), stickR = merge(r.stickR, d.stickR),
            trigStart = if (r.trigRanged) r.trigStart else d.trigStart, trigFull = if (r.trigRanged) r.trigFull else d.trigFull)
    }
    // 1.3: Back goes to the game here → holding Back doesn't withhold the other buttons
    val bg = if (ControlsStore.backToGame(pkg)) "bg=1" else ""
    // 1.5-beta3 D-10: what the combos in force here make a game button hold back while held (L1 + R2: R2's pull, a flick's
    // stick), "cm" tokens: the tick sends the profile again when the combos change (global, the app's own, freed)
    val cm = ChordHoldRules.tokens(ControlsStore.effective(GameProfiles.pkgOf(pkg)))
    return listOf(face, r.engineTokens(), bg, cm).filter { it.isNotEmpty() }.joinToString(" ")
}

/** 1.5-beta3 dfix (CMB-163, HUB-180): what a send of the controller (Home + right stick up / down) says when it sets the lock.
 *  "Stays where you send it" works by locking the controller where it is sent ([Say.controllerMode]), but its pill said
 *  "Controller locked to the top screen", the Always modes' word, and never "already there". Pure (DfixOverlaysTest). */
object SendWords {
    enum class Say { LOCKED, ON, ALREADY }
    /** [sticky]: "Stays where you send it"; [already]: the lock held it on that screen before the send. The Always modes (and
     *  the lock combo) keep "locked". */
    fun of(sticky: Boolean, already: Boolean): Say = when {
        !sticky -> Say.LOCKED
        already -> Say.ALREADY
        else -> Say.ON
    }
}

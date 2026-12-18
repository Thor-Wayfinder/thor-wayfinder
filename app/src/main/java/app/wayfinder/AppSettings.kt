package app.wayfinder

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ThemeMode { SYSTEM, DARK, LIGHT,
    /** 1.3: pure black for OLED screens (dark glass on #000, no aurora, no background blur). */
    BLACK }

/** Glass backdrop: your real background (blurred live behind the window) or our aurora. */
enum class Backdrop { WALLPAPER, AURORA }

/** On-the-fly blank gesture: 3-finger TAP toggles; 3-finger SWIPE down blanks / up wakes. */
enum class BlankGesture { OFF, TAP, SWIPE }

/** Build 18 (GitHub #98): where screen recordings are saved — [rel] under /sdcard. Two constant folders only: the path goes
 *  straight into a root shell line, so it is never typed. Names are stored — never rename one. */
enum class RecordFolder(val rel: String, val label: String) {
    MOVIES("Movies/Wayfinder", "Movies / Wayfinder"), SHOTS("Pictures/Screenshots", "Pictures / Screenshots")
}

/**
 * Lightweight app-wide settings backed by SharedPreferences and exposed as
 * Compose snapshot state (single process, so a singleton is fine). Call [init]
 * once in MainActivity.onCreate before setContent.
 */
object AppSettings {
    private lateinit var prefs: SharedPreferences
    @Volatile private var initialized = false

    var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    /** Auto-blank the second screen after [idleBlankSeconds] with no touch on it. */
    var idleBlankEnabled by mutableStateOf(false)
        private set
    var idleBlankSeconds by mutableStateOf(30)
        private set

    var backdrop by mutableStateOf(Backdrop.WALLPAPER)
        private set

    fun setBackdropMode(b: Backdrop) {
        backdrop = b
        if (::prefs.isInitialized) prefs.edit().putString("backdrop", b.name).apply()
    }

    /** Live-blur glass (Hub + quick panel): how see-through (0 frosted … 1 clear) and how blurred (0 light … 1 heavy). */
    var glassClarity by mutableStateOf(0.5f)
        private set
    var glassBlur by mutableStateOf(0.5f)
        private set

    fun setGlassLook(clarity: Float = glassClarity, blur: Float = glassBlur) {
        glassClarity = clarity.coerceIn(0f, 1f); glassBlur = blur.coerceIn(0f, 1f)
        if (::prefs.isInitialized) prefs.edit().putFloat("glass_clarity", glassClarity).putFloat("glass_blur", glassBlur).apply()
    }

    /** Blur radius in px for [glassBlur] (the old fixed value, 90, sits in the middle). */
    fun glassBlurPx(): Int = (30 + glassBlur * 120).toInt()

    /** Glass panels bend the light behind them (Android 13+; see ui/GlassLens.kt). */
    /** Animate apps moving between the screens. */
    var animateMoves by mutableStateOf(true)
        private set
    fun setAnimateMovesOn(on: Boolean) {
        animateMoves = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("animate_moves", on).apply()
    }

    /** Round 8 — the sticks and triggers for every game (a game's own Game controls values win):
     *  drift is the stick's, not the game's. Set on the controller test page. */
    var stickDefaults by mutableStateOf(PadRemap())
        private set
    fun setStickDefaultsTo(r: PadRemap) {
        stickDefaults = PadRemap(stickL = r.stickL, stickR = r.stickR, trigStart = r.trigStart, trigFull = r.trigFull)
        if (::prefs.isInitialized) prefs.edit().putString("stick_defaults", stickDefaults.toJson().toString()).apply()
    }

    /** Round 8 — Do not disturb while a game is on a screen (opt-in, off by default). */
    var dndWhilePlaying by mutableStateOf(false)
        private set
    fun setDndWhilePlayingOn(on: Boolean) {
        dndWhilePlaying = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("dnd_while_playing", on).apply()
    }

    /** Keep the bottom screen on — remembered across restarts. */
    var keepBottomOn by mutableStateOf(false)
        private set
    fun rememberKeepBottom(on: Boolean) {
        keepBottomOn = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("keep_bottom_on", on).apply()
    }

    var refraction by mutableStateOf(true)
        private set

    fun setRefractionOn(on: Boolean) {
        refraction = on
        app.wayfinder.ui.GlassLensConfig.enabled = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("refraction", on).apply()
    }

    /** What the screenshot action captures. */
    var shotTarget by mutableStateOf(ShotTarget.TOP)
        private set

    fun setScreenshotTarget(t: ShotTarget) {
        shotTarget = t
        if (::prefs.isInitialized) prefs.edit().putString("shot_target", t.name).apply()
    }

    /** 1.5-beta3 b3zb (GitHub #153, 2026-11-29): which of the device's own screens turn off while a TV or monitor is
     *  plugged in ([DockScreens]; [Dock] applies it). Both (the default, as the Thor does on its own) when never chosen. */
    var dockScreens by mutableStateOf(DockScreens.BOTH)
        private set

    fun setDockScreensTo(c: DockScreens) {
        dockScreens = c
        if (::prefs.isInitialized) prefs.edit().putString("dock_screens", c.key).apply()
    }

    /** 1.5-beta3 b3zb slice 7d-2 (GitHub #153, 2026-11-29): on a handheld with one screen of its own, what a plugged-in
     *  screen is ([ExternalIs]; [Screens] reads it). Decided for me (the default: a small one is the second screen) when never
     *  chosen. */
    var externalIs by mutableStateOf(ExternalIs.AUTO)
        private set

    fun setExternalIsTo(c: ExternalIs) {
        externalIs = c
        if (::prefs.isInitialized) prefs.edit().putString("external_is", c.key).apply()
    }

    /** Build 18 (GitHub #98): where the screen recording goes (Movies / Wayfinder, or with the screenshots). */
    var recordFolder by mutableStateOf(RecordFolder.MOVIES)
        private set

    fun chooseRecordFolder(f: RecordFolder) {
        recordFolder = f
        if (::prefs.isInitialized) prefs.edit().putString("record_folder", f.name).apply()
    }

    /** 1.5-beta3 step K (F20, GitHub D#119): the screen recording's sound. Off (the default) = the root recording as before;
     *  Game sound = Android's screen capture with the sound apps let others record ([SoundRecorder]). A new key in
     *  thor_settings (a backup carries it; nobody's recording changes until they pick Game sound). */
    var recordSound by mutableStateOf(RecordSound.OFF)
        private set

    fun chooseRecordSound(s: RecordSound) {
        recordSound = s
        if (::prefs.isInitialized) prefs.edit().putString(RecordRules.PREF_SOUND, s.name).apply()
    }

    /** Lock — keep the controller on one screen; touching the other won't move it. */
    var focusLockEnabled by mutableStateOf(false)
        private set
    var focusLockTop by mutableStateOf(true)   // lock target: top (true) or bottom screen
        private set

    fun setFocusLock(enabled: Boolean, top: Boolean = focusLockTop) {
        focusLockEnabled = enabled; focusLockTop = top
        if (::prefs.isInitialized) prefs.edit().putBoolean("focus_lock", enabled).putBoolean("focus_lock_top", top).apply()
    }

    /** 1.5-beta2 (GitHub #145, the owner's pick): AYN's own top lock (screen_focus_lock 1) was armed by Wayfinder, so Wayfinder may
     *  write it off ([AynLockRules]). Kept across restarts; the root helper reads it from this file at an uninstall. Set before
     *  the arming write, cleared after the write off. */
    @Volatile var aynLockByUs = false
        private set

    fun setAynLockByUs(v: Boolean) {
        aynLockByUs = v
        if (::prefs.isInitialized) prefs.edit().putBoolean(AynLockRules.OURS, v).apply()
    }

    /** AYN's lock is on and Wayfinder didn't arm it: the Thor's own setting holds the controller on the top screen (the
     *  Controller page says so). Watched by the service, on the main thread. */
    var thorTopLock by mutableStateOf(false)

    /**
     * Moving the controller with its combo (Home + right stick) makes it STAY there — a touch on
     * the other screen won't pull it back (it turns the lock on at that screen). Off =
     * the controller follows your touches until you lock it yourself. The chosen default: stay.
     */
    var focusSticky by mutableStateOf(true)
        private set

    fun setFocusStickyOn(on: Boolean) {
        focusSticky = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("focus_sticky", on).apply()
    }

    /** 1.4: the controller goes with the app it was on when Wayfinder moves / swaps it ("Follows touch" and
     *  "Stays where sent" — "Always top / bottom" stay put). New installs on; an update keeps 1.3's way (off). */
    var focusFollowsMove by mutableStateOf(false)
        private set

    /** The controller goes with [pkg] when it moves: its own choice, else the switch. */
    fun followsMove(pkg: String): Boolean = AppConfigStore.get(pkg).followMove ?: focusFollowsMove

    fun setFocusFollowsMoveOn(on: Boolean) {
        focusFollowsMove = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("focus_follows_move", on).apply()
    }

    /** The AYN button opens Wayfinder's panel instead of AYN's drawer. */
    var aynButtonOurs by mutableStateOf(true)
        private set

    fun setAynButtonOursOn(on: Boolean) {
        val back = on && !aynButtonOurs
        aynButtonOurs = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("ayn_button_ours", on).apply()
        // 1.5 (GitHub #159, rc3 CHECK 4): given back, AYN's bottom screen off left on while the button was AYN's is looked at
        // now, through the watch's one gated path (the drawer's grace, the dock, the loop guard), not at the next AYN press.
        // A restore needs none: it restarts Wayfinder ([Backup.restartApp]), and the start checks it
        if (back) runCatching { AynModeWatch.check(AynModeWatch.Source.BUTTON_BACK) }
    }

    /** 1.3 (GitHub #13) — Recents' controller hint: 0 full · 1 compact (symbols, no title) · 2 off; and where:
     *  0 top centre · 1 top left · 2 top right · 3 bottom left · 4 bottom right. */
    var recentsHint by mutableStateOf(0)
        private set
    var recentsHintAt by mutableStateOf(0)
        private set
    /** 1.5-beta3 (GitHub D#140): the pop-ups that only confirm what a combo did (brightness, volume, gyro, the controller's
     *  screen, a screenshot, a closed app). Off: [Overlays.pill] drops them; a pop-up that says something went wrong stays. */
    var comboPills by mutableStateOf(true)
        private set
    fun chooseComboPills(on: Boolean) {
        comboPills = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("combo_pills", on).apply()
    }
    fun chooseRecentsHint(mode: Int, at: Int) {
        recentsHint = mode.coerceIn(0, 2); recentsHintAt = at.coerceIn(0, 4)
        if (::prefs.isInitialized) prefs.edit().putInt("recents_hint", recentsHint).putInt("recents_hint_at", recentsHintAt).apply()
    }

    /** 1.3 — what a tap on the AYN button does (the quick panel unless changed). */
    var aynTap by mutableStateOf(ThorAction.QUICK_MENU)
        private set
    /** 1.3 — what holding it does; null = nothing of its own (it acts like a tap when let go). */
    var aynHold by mutableStateOf<ThorAction?>(null)
        private set

    fun chooseAynTap(a: ThorAction) {
        aynTap = a
        if (::prefs.isInitialized) prefs.edit().putString("ayn_tap", a.name).apply()
    }

    /** 1.3 (GitHub #31): the quick panel takes the controller (off: touch only, the game keeps it). */
    var panelTakesController by mutableStateOf(true)
        private set

    fun setPanelTakesControllerOn(on: Boolean) {
        panelTakesController = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("panel_takes_controller", on).apply()
    }

    /** 1.5.1 (disc): GitHub D165, a single Home tap from a connected controller, or docked on a TV, opens the quick panel
     *  (ButtonEngine TvHomeRules). On by default (D165 follow-up: plug and play; a second tap goes home). */
    var tvHomePanel by mutableStateOf(true)
        private set

    fun setTvHomePanelOn(on: Boolean) {
        tvHomePanel = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("tv_home_panel", on).apply()
    }

    /** 1.5.1 (disc): GitHub D163, "Rest the battery by itself" (ChargeAuto.kt; DirectAuto reads the prefs, its listener follows). */
    var directAuto by mutableStateOf(DirectAutoRules.Mode.OFF)
        private set
    var directAutoAt by mutableStateOf(DirectAutoRules.DEFAULT_LEVEL)
        private set

    fun chooseDirectAuto(m: DirectAutoRules.Mode) {
        directAuto = m
        if (::prefs.isInitialized) prefs.edit().putString("direct_auto", m.key).apply()
    }

    fun chooseDirectAutoAt(n: Int) {
        directAutoAt = DirectAutoRules.level(n)
        if (::prefs.isInitialized) prefs.edit().putInt("direct_auto_at", directAutoAt).apply()
    }

    /** b18i (D1, 2026-10-10): Game controls opens on the screen the game isn't on when the game fills one, so the game keeps
     *  running (Android keeps an app on another screen resumed; covered by the page, Eden and GameNative paused). Off (the
     *  default, today's way): where the Hub lives. One screen or docked: where the Hub lives either way. */
    var controlsOtherScreen by mutableStateOf(false)
        private set

    fun setControlsOtherScreenOn(on: Boolean) {
        controlsOtherScreen = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("controls_other_screen", on).apply()
    }

    fun chooseAynHold(a: ThorAction?) {
        aynHold = a
        if (::prefs.isInitialized) prefs.edit().putString("ayn_hold", a?.name).apply()
    }

    /** 1.5-beta2 (Q8, GitHub #51): what a double tap on it does; null = none (the default, a tap acts at once). Set, a single
     *  tap waits [AynTaps.DOUBLE_MS] for a second one. In thor_settings: backups carry it. */
    var aynDouble by mutableStateOf<ThorAction?>(null)
        private set

    fun chooseAynDouble(a: ThorAction?) {
        aynDouble = a
        if (::prefs.isInitialized) prefs.edit().putString("ayn_double", a?.name).apply()
    }

    /** 1.5-beta3 step M (F5, GitHub D#114 / #76): "AYN combos with sticks". On, while the Thor's AYN button is held (and it
     *  has combos) the input layer holds the controller back from the game ([AynGate]): AYN + a stick, a trigger or the D-pad
     *  is a combo the game never sees. [AynGateRules.KEY] in thor_settings (backed up), absent = off: today's AYN button. */
    var aynGate by mutableStateOf(false)
        private set
    fun setAynGateOn(on: Boolean) {
        aynGate = on
        if (::prefs.isInitialized) prefs.edit().putBoolean(AynGateRules.KEY, on).apply()
    }

    /** FPS counter on the top screen. */
    var fpsCounter by mutableStateOf(false)
        private set

    /** FPS counter: which screens (0 top · 1 bottom · 2 both) and which corner (0 ↖ · 1 ↗ · 2 ↙ · 3 ↘). */
    var fpsScreens by mutableStateOf(0)
        private set
    var fpsCorner by mutableStateOf(0)
        private set
    /** Round 8 — what the counter shows: 0 the frame rate · 1 + battery · 2 + temperatures. */
    var fpsLevel by mutableStateOf(0)
        private set
    fun setFpsLevelTo(level: Int) {
        fpsLevel = level.coerceIn(0, 2)
        if (::prefs.isInitialized) prefs.edit().putInt("fps_level", fpsLevel).apply()
    }
    /** 1.5-beta3 (GitHub D#118): [fpsCorner] 4 = anywhere: [fpsX] % across and [fpsY] % down the screen (0..100). */
    var fpsX by mutableStateOf(50)
        private set
    var fpsY by mutableStateOf(0)
        private set
    /** One press of the frame rate's Across / Down steppers (%); 1.5-beta3 step H0: a named constant, so the help text reads it (never typed). */
    const val FPS_STEP = 10
    fun setFpsAt(x: Int, y: Int) {
        fpsX = x.coerceIn(0, 100); fpsY = y.coerceIn(0, 100)
        if (::prefs.isInitialized) prefs.edit().putInt("fps_x", fpsX).putInt("fps_y", fpsY).apply()
    }
    fun setFpsPlacement(screens: Int = fpsScreens, corner: Int = fpsCorner) {
        fpsScreens = screens; fpsCorner = corner
        if (::prefs.isInitialized) prefs.edit().putInt("fps_screens", screens).putInt("fps_corner", corner).apply()
    }
    /** Build 18 (GitHub #86): its text size (0 small 11 sp · 1 normal 13 sp, the look before · 2 large 16 sp) and the compact
     *  style (square, tight, flush in the corner). */
    var fpsSize by mutableStateOf(1)
        private set
    var fpsCompact by mutableStateOf(false)
        private set
    fun setFpsSizeTo(size: Int) {
        fpsSize = size.coerceIn(0, 2)
        if (::prefs.isInitialized) prefs.edit().putInt("fps_size", fpsSize).apply()
    }
    fun setFpsCompactOn(on: Boolean) {
        fpsCompact = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("fps_compact", on).apply()
    }

    fun setFpsCounterOn(on: Boolean) {
        fpsCounter = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("fps_counter", on).apply()
    }

    /** Which screen the Hub lives on (the Control Deck takes the other one). */
    var hubOnTop by mutableStateOf(true)
        private set

    fun setHubScreen(top: Boolean) {
        hubOnTop = top
        if (::prefs.isInitialized) prefs.edit().putBoolean("hub_on_top", top).apply()
    }

    // ── 1.4 ──
    /** 1.4 (GitHub #62 #63): hide Android's navigation bar again when it comes back although it's set hidden. */
    var navGuard by mutableStateOf(true)
        private set
    fun setNavGuardOn(on: Boolean) { navGuard = on; if (::prefs.isInitialized) prefs.edit().putBoolean("nav_guard", on).apply() }

    /** 1.5-beta3 dfix3b (2026-11-27: the gesture bar "only after turning it on with a warning popup"): the user turned
     *  "Keep the navigation bar hidden" on and picked "Hide both bars" in its popup. Absent = false: without it the service
     *  never makes, turns on or turns off our gesture bar overlays on its own ([GestureHandle.acts]). Set only by the card
     *  (Hub.kt NavBarCard; GestureHandleTest scans it), cleared by GestureHandle once the switch is off and both overlays
     *  are off (b3q review P2). In thor_settings ("nav_handle_ok"), but a full restore keeps this Thor's value, never the
     *  backup's ([BackupRules.keptOnRestore], b3q review P1). */
    var navHandleOk by mutableStateOf(false)
        private set
    fun setNavHandleOkTo(ok: Boolean) { navHandleOk = ok; if (::prefs.isInitialized) prefs.edit().putBoolean("nav_handle_ok", ok).apply() }

    /** 1.4 (GitHub #52): the "Your controls" sheet on the other screen while Wayfinder is open. */
    var controlsSheet by mutableStateOf(true)
        private set
    fun setControlsSheetOn(on: Boolean) { controlsSheet = on; if (::prefs.isInitialized) prefs.edit().putBoolean("controls_sheet", on).apply() }

    /** 1.4 (GitHub #52): the list of combos while Home / Back / AYN is held — 0 soon · 1 after a longer hold · 2 off. */
    var chordHint by mutableStateOf(0)
        private set
    fun chooseChordHint(mode: Int) { chordHint = mode.coerceIn(0, 2); if (::prefs.isInitialized) prefs.edit().putInt("chord_hint", chordHint).apply() }

    /** 1.5-beta3 step M (F27, GitHub D#123): how that list looks — [app.wayfinder.ui.CueLook.LIST] (today's table) or CARDS (each
     *  combo a card, as Your combos draws them). "combo_list_look" in thor_settings, absent = List: an update looks as before. */
    var comboListLook by mutableStateOf(app.wayfinder.ui.CueLook.LIST)
        private set
    fun chooseComboListLook(look: Int) {
        comboListLook = look.coerceIn(app.wayfinder.ui.CueLook.LIST, app.wayfinder.ui.CueLook.CARDS)
        if (::prefs.isInitialized) prefs.edit().putInt("combo_list_look", comboListLook).apply()
    }
    /** 1.5-beta3 step M (F27): its See-through, 0-60 % in steps of 5 (as See-through keys); the words stay readable
     *  ([app.wayfinder.ui.CueLook.alphas]). "combo_list_clear", absent = 0: as opaque as before. */
    var comboListClear by mutableStateOf(0)
        private set
    fun chooseComboListClear(percent: Int) {
        comboListClear = app.wayfinder.ui.CueLook.clampClear(percent)
        if (::prefs.isInitialized) prefs.edit().putInt("combo_list_clear", comboListClear).apply()
    }

    /** 1.4 (GitHub #54): a blanked screen wakes on a double tap (off: any touch). */
    var wakeDoubleTap by mutableStateOf(false)
        private set
    fun setWakeDoubleTapOn(on: Boolean) { wakeDoubleTap = on; if (::prefs.isInitialized) prefs.edit().putBoolean("wake_double_tap", on).apply() }

    /** 1.4: this install is an UPDATE (from 1.3.x or older) — new defaults then keep what it did before. */
    fun isUpdate(ctx: Context): Boolean = runCatching {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        pi.lastUpdateTime - pi.firstInstallTime > 60_000
    }.getOrDefault(false)

    /** 1.4 (GitHub #24): your own colours — a flat look. ARGB: background, cards, text, accent. */
    /** Build 18 (B15, MORE-D01): Your own colours' first values — background, cards, text, accent ("Reset colours" puts
     *  them back). The keys and the values read at start are unchanged. */
    val CUSTOM_DEFAULTS = listOf(0xFF101318.toInt(), 0xFF1E232C.toInt(), 0xFFFFFFFF.toInt(), 0xFF3D9BFF.toInt())
    var customColors by mutableStateOf(false)
        private set
    var customBg by mutableStateOf(CUSTOM_DEFAULTS[0])
        private set
    var customCard by mutableStateOf(CUSTOM_DEFAULTS[1])
        private set
    var customText by mutableStateOf(CUSTOM_DEFAULTS[2])
        private set
    var customAccent by mutableStateOf(CUSTOM_DEFAULTS[3])
        private set
    fun setCustomColorsOn(on: Boolean) { customColors = on; if (::prefs.isInitialized) prefs.edit().putBoolean("custom_colors", on).apply() }
    fun setCustomColor(which: Int, argb: Int) {
        val c = argb or 0xFF000000.toInt()
        when (which) { 0 -> customBg = c; 1 -> customCard = c; 2 -> customText = c; else -> customAccent = c }
        if (::prefs.isInitialized) prefs.edit().putInt("custom_c$which", c).apply()
    }
    /** dev build 17 (WP8): your own colours for the theme builder (ui/GlassTheme.kt glassColorsFor) — null while off. */
    fun customColours(): app.wayfinder.ui.CustomColours? =
        if (!customColors) null else app.wayfinder.ui.CustomColours(customBg, customCard, customText, customAccent)
    /** No glass: Black, or your own colours. 1.5-beta3 (step L): or the Plain look. */
    val flatLook: Boolean get() = themeMode == ThemeMode.BLACK || customColors || plainLook

    /** 1.5-beta3 (step L): Appearance › Style — Plain (solid cards, no blur or gloss), off by
     *  default (Glass). In thor_settings ("plain_look"; absent = Glass): backups carry it. */
    var plainLook by mutableStateOf(false)
        private set
    fun setPlainLookOn(on: Boolean) { plainLook = on; if (::prefs.isInitialized) prefs.edit().putBoolean("plain_look", on).apply() }

    /** 1.5-beta3 (step L, DECISIONS hc=plain): Style's High contrast switch, shown while Plain is on (the strongest text and
     *  outlines). Kept while Glass is chosen, applied only with Plain ([highContrastOn]). "high_contrast", absent = off. */
    var highContrast by mutableStateOf(false)
        private set
    fun setHighContrastOn(on: Boolean) { highContrast = on; if (::prefs.isInitialized) prefs.edit().putBoolean("high_contrast", on).apply() }
    /** High contrast as the theme applies it: only with Plain. */
    fun highContrastOn(): Boolean = plainLook && highContrast

    /** 1.5-beta3 (step L): Appearance › Colour set — the id of a [app.wayfinder.ui.ColourSets] set
     *  ("colour_set" in thor_settings; absent or unknown = Wayfinder blue, today's look). */
    var colourSetId by mutableStateOf(app.wayfinder.ui.ColourSets.BLUE)
        private set
    fun chooseColourSet(id: String) {
        colourSetId = app.wayfinder.ui.ColourSets.byId(id).id
        // blue = the key removed (absent = as before: no leftover in the settings or backups)
        if (::prefs.isInitialized) prefs.edit().also { e ->
            if (colourSetId == app.wayfinder.ui.ColourSets.BLUE) e.remove("colour_set") else e.putString("colour_set", colourSetId) }.apply()
    }
    /** The colour set for the theme builder (ui/GlassTheme.kt GlassTokens.look): every window reads it. */
    fun colourSet(): app.wayfinder.ui.ColourSet = app.wayfinder.ui.ColourSets.byId(colourSetId)

    /** 1.5-beta2 (GitHub #134): Button colours — the face buttons' badges, 0 Coloured (as before) · 1 One colour · 2 Your own
     *  ([app.wayfinder.ui.ButtonColours]); [buttonOwn] = Your own's picks for A B X Y (Xbox-way letters), null = as Coloured.
     *  In thor_settings ("button_colours", "button_c0".."button_c3"; absent = as before): backups carry them. */
    var buttonColourMode by mutableStateOf(app.wayfinder.ui.ButtonColours.COLOURED)
        private set
    var buttonOwn by mutableStateOf(listOf<Int?>(null, null, null, null))
        private set
    fun chooseButtonColours(mode: Int) {
        buttonColourMode = mode.coerceIn(0, app.wayfinder.ui.ButtonColours.LAST)   // 1.5-beta3: 3 = Thor rainbow
        // Coloured = the key removed (absent = as before #134: no leftover "button_colours" 0 in the settings or backups)
        if (::prefs.isInitialized) prefs.edit().also { e -> if (buttonColourMode == 0) e.remove("button_colours") else e.putInt("button_colours", buttonColourMode) }.apply()
    }
    fun setButtonColour(slot: Int, argb: Int) {
        if (slot !in 0..3) return
        val c = argb or 0xFF000000.toInt()
        buttonOwn = buttonOwn.toMutableList().also { it[slot] = c }
        if (::prefs.isInitialized) prefs.edit().putInt("button_c$slot", c).apply()
    }
    /** 1.5-beta4 (item 15, H15): Your own's picks for the other buttons' groups ([Vocab.GROUP_ORDER]: shoulders, sticks,
     *  D-pad, middle), null = neutral as before. In thor_settings ("button_g0".."button_g3"; absent = neutral): backups carry them. */
    var buttonOthers by mutableStateOf(listOf<Int?>(null, null, null, null))
        private set
    fun setButtonGroupColour(group: Int, argb: Int) {
        if (group !in 0..3) return
        val c = argb or 0xFF000000.toInt()
        buttonOthers = buttonOthers.toMutableList().also { it[group] = c }
        if (::prefs.isInitialized) prefs.edit().putInt("button_g$group", c).apply()
    }
    /** Every pick removed, the face buttons' and the groups' (H15: one Reset for all eight): Your own looks as before. */
    fun resetButtonColours() {
        buttonOwn = listOf(null, null, null, null)
        buttonOthers = listOf(null, null, null, null)
        if (::prefs.isInitialized) prefs.edit().also { e -> for (i in 0..3) { e.remove("button_c$i"); e.remove("button_g$i") } }.apply()
    }
    /** Button colours for the theme builder (ui/GlassTheme.kt glassColorsFor): every window's badges read it. */
    fun buttonColours(): app.wayfinder.ui.ButtonColours =
        app.wayfinder.ui.ButtonColours(buttonColourMode, buttonOwn.map { it?.let { c -> app.wayfinder.ui.TokenArgb.of(c) } },
            others = buttonOthers.map { it?.let { c -> app.wayfinder.ui.TokenArgb.of(c) } })
            // 1.5-beta3 (panel rework): Thor rainbow goes by the printed letter. The swap for the controller in hand is
            // made where a badge is drawn (ButtonGlyph, MarkBadge, the overlays' drawables: forLook), never in the theme (final
            // review: the theme then followed the hand, and every window was built again at each switch of controller)

    /** 3-finger gesture on the bottom screen blanks/wakes it (on the fly). */
    var gestureBlankMode by mutableStateOf(BlankGesture.TAP)
        private set

    /** Idempotent — safe to call from both MainActivity.onCreate and the service. */
    fun init(ctx: Context) {
        if (initialized) return
        prefs = ctx.applicationContext.getSharedPreferences("thor_settings", Context.MODE_PRIVATE)
        themeMode = runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", null) ?: "SYSTEM") }
            .getOrDefault(ThemeMode.SYSTEM)
        hubOnTop = prefs.getBoolean("hub_on_top", true)
        backdrop = runCatching { Backdrop.valueOf(prefs.getString("backdrop", null) ?: "WALLPAPER") }.getOrDefault(Backdrop.WALLPAPER)
        refraction = prefs.getBoolean("refraction", true)
        animateMoves = prefs.getBoolean("animate_moves", true)
        dndWhilePlaying = prefs.getBoolean("dnd_while_playing", false)
        stickDefaults = runCatching { PadRemap.fromJson(org.json.JSONObject(prefs.getString("stick_defaults", "{}") ?: "{}")) }.getOrNull()
            ?.let { PadRemap(stickL = it.stickL, stickR = it.stickR, trigStart = it.trigStart, trigFull = it.trigFull) } ?: PadRemap()
        keepBottomOn = prefs.getBoolean("keep_bottom_on", false)
        glassClarity = prefs.getFloat("glass_clarity", 0.5f)
        glassBlur = prefs.getFloat("glass_blur", 0.5f)
        app.wayfinder.ui.GlassLensConfig.enabled = refraction
        shotTarget = runCatching { ShotTarget.valueOf(prefs.getString("shot_target", null) ?: "TOP") }.getOrDefault(ShotTarget.TOP)
        recordFolder = runCatching { RecordFolder.valueOf(prefs.getString("record_folder", null) ?: "MOVIES") }.getOrDefault(RecordFolder.MOVIES)
        dockScreens = DockScreens.of(prefs.getString("dock_screens", null))
        externalIs = ExternalIs.of(prefs.getString("external_is", null))
        recordSound = RecordSound.of(prefs.getString(RecordRules.PREF_SOUND, null))
        focusLockEnabled = prefs.getBoolean("focus_lock", false)
        focusLockTop = prefs.getBoolean("focus_lock_top", true)
        aynLockByUs = prefs.getBoolean(AynLockRules.OURS, false)
        focusSticky = prefs.getBoolean("focus_sticky", true)
        // decided once (kept: a later update must not flip it)
        if (!prefs.contains("focus_follows_move")) prefs.edit().putBoolean("focus_follows_move", !isUpdate(ctx)).apply()
        focusFollowsMove = prefs.getBoolean("focus_follows_move", false)
        fpsCounter = prefs.getBoolean("fps_counter", false)
        fpsScreens = prefs.getInt("fps_screens", 0)
        fpsCorner = prefs.getInt("fps_corner", 0).coerceIn(0, 4)
        fpsX = prefs.getInt("fps_x", 50).coerceIn(0, 100); fpsY = prefs.getInt("fps_y", 0).coerceIn(0, 100)
        recentsHint = prefs.getInt("recents_hint", 0).coerceIn(0, 2)
        comboPills = prefs.getBoolean("combo_pills", true)
        recentsHintAt = prefs.getInt("recents_hint_at", 0).coerceIn(0, 4)
        fpsLevel = prefs.getInt("fps_level", 0).coerceIn(0, 2)
        fpsSize = prefs.getInt("fps_size", 1).coerceIn(0, 2)
        fpsCompact = prefs.getBoolean("fps_compact", false)
        aynButtonOurs = prefs.getBoolean("ayn_button_ours", true)
        aynTap = runCatching { ThorAction.valueOf(prefs.getString("ayn_tap", null) ?: "QUICK_MENU") }.getOrDefault(ThorAction.QUICK_MENU)
        aynHold = runCatching { ThorAction.valueOf(prefs.getString("ayn_hold", null)!!) }.getOrNull()
        aynDouble = runCatching { ThorAction.valueOf(prefs.getString("ayn_double", null)!!) }.getOrNull()   // 1.5-beta2 (Q8): absent = none
        aynGate = prefs.getBoolean(AynGateRules.KEY, false)                    // 1.5-beta3 step M (F5): absent = off
        panelTakesController = prefs.getBoolean("panel_takes_controller", true)
        // 1.5.1 (disc): new keys, absent = off (an update changes nothing)
        tvHomePanel = prefs.getBoolean("tv_home_panel", true)
        directAuto = DirectAutoRules.mode(prefs.getString("direct_auto", null))
        directAutoAt = DirectAutoRules.level(prefs.getInt("direct_auto_at", DirectAutoRules.DEFAULT_LEVEL))
        controlsOtherScreen = prefs.getBoolean("controls_other_screen", false)   // b18i (D1): new key, absent = off
        idleBlankEnabled = prefs.getBoolean("idle_blank_enabled", false)
        idleBlankSeconds = prefs.getInt("idle_blank_seconds", 30)
        gestureBlankMode = runCatching { BlankGesture.valueOf(prefs.getString("gesture_blank_mode", null) ?: "TAP") }
            .getOrDefault(BlankGesture.TAP)
        navGuard = prefs.getBoolean("nav_guard", true)
        navHandleOk = prefs.getBoolean("nav_handle_ok", false)                  // dfix3b: absent = not agreed (an update changes nothing)
        customColors = prefs.getBoolean("custom_colors", false)
        customBg = prefs.getInt("custom_c0", customBg); customCard = prefs.getInt("custom_c1", customCard)
        customText = prefs.getInt("custom_c2", customText); customAccent = prefs.getInt("custom_c3", customAccent)
        // 1.5-beta2 (GitHub #134): new keys, absent = Coloured and no picks (an update looks as before)
        buttonColourMode = prefs.getInt("button_colours", 0).coerceIn(0, app.wayfinder.ui.ButtonColours.LAST)   // 1.5-beta3: 3 = Thor rainbow
        if (buttonColourMode == 0 && prefs.contains("button_colours")) prefs.edit().remove("button_colours").apply()   // an old 0 left by a test build
        buttonOwn = (0..3).map { i -> if (prefs.contains("button_c$i")) prefs.getInt("button_c$i", 0) or 0xFF000000.toInt() else null }
        // 1.5-beta4 (item 15): new keys, absent = no group picks (an update looks as before)
        buttonOthers = (0..3).map { i -> if (prefs.contains("button_g$i")) prefs.getInt("button_g$i", 0) or 0xFF000000.toInt() else null }
        // 1.5-beta3 (step L): new keys, absent = Glass, no High contrast, Wayfinder blue (an update looks as before)
        plainLook = prefs.getBoolean("plain_look", false)
        highContrast = prefs.getBoolean("high_contrast", false)
        colourSetId = app.wayfinder.ui.ColourSets.byId(prefs.getString("colour_set", null)).id
        controlsSheet = prefs.getBoolean("controls_sheet", true)
        chordHint = prefs.getInt("chord_hint", 0).coerceIn(0, 2)
        // 1.5-beta3 step M (F27): new keys, absent = today's table, opaque
        comboListLook = prefs.getInt("combo_list_look", app.wayfinder.ui.CueLook.LIST).coerceIn(app.wayfinder.ui.CueLook.LIST, app.wayfinder.ui.CueLook.CARDS)
        comboListClear = app.wayfinder.ui.CueLook.clampClear(prefs.getInt("combo_list_clear", 0))
        wakeDoubleTap = prefs.getBoolean("wake_double_tap", false)
        Features.init(ctx)
        // 1.5-beta3 (D-6): the one rule for the cards a page draws now reads the live settings (Search, the paths, the pages)
        // Sleep actions: SleepSettings' own file and key (read here: its init also looks for other sleep apps)
        val sleep = ctx.applicationContext.getSharedPreferences("thor_sleep", Context.MODE_PRIVATE)
        // GitHub #153: the device's own second screen, as the service read it (Compose state), else read on the spot
        val appCtx = ctx.applicationContext
        CardVisibility.live = {
            CardShown(lights = Features.lights, sleepActions = sleep.getBoolean("enabled", false), plain = plainLook, own = customColors,
                black = themeMode == ThemeMode.BLACK, lens = app.wayfinder.ui.GlassLensConfig.supported,
                panels = (ForegroundAppService.screensForUi ?: Screens.now(appCtx)).ownPanel)
        }
        initialized = true
        AppLanguage.init(ctx)          // 1.5-beta3 step K (F28): the language picked (English: none), read once
    }

    fun setMode(mode: ThemeMode) {
        themeMode = mode
        if (::prefs.isInitialized) prefs.edit().putString("theme_mode", mode.name).apply()
    }

    fun setIdleBlank(enabled: Boolean) {
        idleBlankEnabled = enabled
        if (::prefs.isInitialized) prefs.edit().putBoolean("idle_blank_enabled", enabled).apply()
    }

    fun setIdleSeconds(seconds: Int) {
        idleBlankSeconds = seconds.coerceIn(5, 900)
        if (::prefs.isInitialized) prefs.edit().putInt("idle_blank_seconds", idleBlankSeconds).apply()
    }

    fun setGestureBlank(mode: BlankGesture) {
        gestureBlankMode = mode
        if (::prefs.isInitialized) prefs.edit().putString("gesture_blank_mode", mode.name).apply()
    }
}

/** 1.5-beta2 (GitHub #145, the owner's pick 2026-11-23): who may write AYN's own controller lock off (Settings.System
 *  screen_focus_lock, 1 = the controller held on the top screen). Wayfinder wrote it off at every start and re-apply, so a
 *  "Top" picked in the Thor's settings went back to Auto. Now only a lock Wayfinder armed itself, or the user's pick in
 *  Wayfinder (Which screen, a send, the lock combo). Pure, no Android (the root helper uses it too). */
internal object AynLockRules {
    const val KEY = "screen_focus_lock"
    /** The thor_settings key of [AppSettings.aynLockByUs]. */
    const val OURS = "ayn_lock_by_us"

    fun mayClear(armedByUs: Boolean, userChoice: Boolean): Boolean = armedByUs || userChoice

    /** 1.5-beta4 (O-Y-2): [cmd] writes AYN's lock (the pads say hello first, [HelloRules]). */
    fun isWrite(cmd: String): Boolean = cmd.startsWith("settings put system $KEY ")

    /** The Controller page's line: on, and not Wayfinder's. */
    fun thorsOwn(on: Boolean, armedByUs: Boolean): Boolean = on && !armedByUs

    /** At an uninstall, from Wayfinder's settings file as the helper read it: write it off when Wayfinder armed it, or when the
     *  file couldn't be read (a lock of Wayfinder's left on would hold the controller on the top screen for good). */
    fun clearAtUninstall(settingsXml: String?): Boolean = settingsXml == null || Regex("name=.$OURS.\\s+value=.true.").containsMatchIn(settingsXml)
}

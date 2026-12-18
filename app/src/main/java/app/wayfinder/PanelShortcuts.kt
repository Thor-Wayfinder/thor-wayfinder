package app.wayfinder

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import app.wayfinder.lights.LightMode
import app.wayfinder.lights.LightSettings
import app.wayfinder.lights.StickLights

/**
 * Every shortcut the quick panel can show (Controller → Quick panel shortcuts): Wayfinder's
 * own, Android's quick settings, and the Thor switches AYN's drawer has. The user picks
 * which, and in what order. Switches that Android or AYN apply by themselves are written
 * through root (`settings put …`, `cmd …`) — the same keys their own tiles write.
 */
object PanelShortcuts {
    /** 1.5-beta3 step H1: the Volume boost tile's steps (dB), then off; the help text reads them. */
    val BOOST_TILE_STEPS = listOf(6, 12)
    enum class Group(val title: String) { WAYFINDER("Wayfinder"), ANDROID("Android"), THOR("Thor"), OPEN("Your shortcut") }

    /** [pkg]: an app tile — its own icon is drawn instead of [icon]. */
    class Info(val icon: ImageVector, val name: String, val what: String, val group: Group, val pkg: String? = null)

    /** Wayfinder on [page] — the "Wayfinder" tile and the panel's compass (the Hub's main screen), "Stick lights". Device pass
     *  (d3 N2): always with a page — with none, the running Wayfinder came forward as it was: Game controls open over a game, a
     *  page deep in More — not "Wayfinder's main screen" (MainActivity.onNewIntent turns Game controls into the Hub).
     *  b19 (V02): opened from the panel over an app, the page is marked (before the panel's close clears what it was opened
     *  over): one B on it goes back to that app ([BackToApp]). NO_USER_ACTION as for every activity Wayfinder opens over an
     *  app (A2: else a video app goes into picture-in-picture). */
    fun openWayfinder(ctx: Context, page: String = HubPage.HOME) {
        val n = if (!QuickPanelWindow.isOpen) null else BackToApp.ask(page, ForegroundAppService.panelBack(),
            ForegroundAppService.panelApp(), MainActivity.inFront(), android.os.SystemClock.uptimeMillis())
        val i = Intent(ctx, MainActivity::class.java).putExtra("page", page).apply { if (n != null) putExtra(BackToApp.EXTRA, n) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        // dfix2 (F3, R1 step 3): on the Hub's screen (Where Wayfinder opens), as an "Open Wayfinder" combo opens it. With no
        // screen named, the Hub in front on the bottom (a link moved it there) stayed there with Where = Top
        ctx.startActivity(i, MainActivity.placed(ctx, i))
    }

    /** 1.4 (Reddit): a tile that opens an app, an app pair or a Wayfinder page — its id is the "Open…" target. */
    fun isOpenTile(id: String): Boolean = id !in CATALOG && OpenTargets.valid(id) &&
        (!id.startsWith("pair:") || Layouts.pairs.any { it.id == id.removePrefix("pair:").toLongOrNull() })

    private fun appName(ctx: Context, pkg: String) = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    /** A tile's info: the catalog's, or an "Open…" tile's (null: gone — an app uninstalled, a pair deleted). */
    fun info(ctx: Context, id: String): Info? = CATALOG[id] ?: if (!isOpenTile(id)) null else when {
        // b18p (GitHub #107): it opens where the app's own "Opens on" says, if it says (OpenTargets.opensOnTop)
        OpenTargets.isApp(id) -> appName(ctx, OpenTargets.appPkg(id))?.let {
            val route = AppConfigStore.get(OpenTargets.appPkg(id)).route
            Info(Icons.Rounded.Apps, it, if (route == Route.ANY) "Opens $it on the screen with the controller."
                else "Opens $it on the ${route.label.lowercase()} screen, as its “Opens on” says.", Group.OPEN, OpenTargets.appPkg(id)) }   // the lookup finds the label by its capital (L10n.Catalogue.recased)
        id.startsWith("pair:") -> Info(Icons.Rounded.ViewAgenda, OpenTargets.label(ctx, id).removePrefix("Open the pair "),
            "Opens this app pair, each app on its screen.", Group.OPEN)
        // build 18 (round 2): a page tile is named by the page registry, as its picker lists it — not by trimming the combo's
        // label (C10 made the home page's "Open Wayfinder", which had no prefix to trim). Home reads as the "hub" tile does.
        else -> id.removePrefix("page:").let { pid ->
            val name = OpenTargets.PAGES.firstOrNull { it.first == pid }?.second ?: "?"
            Info(Icons.Rounded.Explore, name,
                if (pid == HubPage.HOME) CATALOG.getValue("hub").what else "Opens Wayfinder's “$name” page.", Group.OPEN) }
    }

    /** id → what the Hub's picker shows. Ids are stored — never rename one. Build 18 (E2, pF11 / V03): [Info.name] is also the
     *  tile's label in the panel (one name per tile — "Light settings" opened "Stick lights"); where a name read wrong beside
     *  the tile's value, the name changed ("Bottom screen" · On). */
    val CATALOG: Map<String, Info> = linkedMapOf(
        // ── Wayfinder
        "swap" to Info(Icons.Rounded.SwapVert, "Move / swap apps", "Moves the app on the controller's screen to the other screen, or swaps the two apps when both screens have one.", Group.WAYFINDER),
        "deck" to Info(Icons.Rounded.Keyboard, "Keyboard & mouse", "Puts keys and a trackpad on the other screen, for PC games and apps that need a keyboard or mouse.", Group.WAYFINDER),
        "controls" to Info(Icons.Rounded.Tune, "Game controls", "Opens the buttons, gyro and macros of the game you're playing: change them without leaving the game. Press again to go back to it.", Group.WAYFINDER),
        "lock" to Info(Icons.Rounded.Lock, "Controller lock", "Keeps the controller on the top or the bottom screen, so touching the other screen doesn't move it. Each press switches (and, unless the controller stays where you send it, the third press unlocks it). More choices in Controller.", Group.WAYFINDER),
        "fps" to Info(Icons.Rounded.Timeline, "Frame rate", "A small counter over games, not over Wayfinder. Each press: ${PanelRules.FPS_LEVELS.joinToString(", then ")}, then off. The last press turns it off and restores the Shows choice from Screens.", Group.WAYFINDER),
        "shot" to Info(Icons.Rounded.PhotoCamera, "Screenshot", "Takes a screenshot. It asks which screen: the top, the bottom or both. The screenshot combo takes the usual one (${Say.path(NavCards.SCREENSHOTS)}) without asking.", Group.WAYFINDER),
        "recents" to Info(Icons.Rounded.GridView, "Recent apps", "Opens Android's recent-apps view on the screen with the controller.", Group.WAYFINDER),
        "clear" to Info(Icons.Rounded.DeleteSweep, "Close background apps", "Closes the apps running in the background to free memory. Press twice. The apps showing on the two screens stay open.", Group.WAYFINDER),
        "bottomoff" to Info(Icons.Rounded.DarkMode, "Bottom screen", "Turns the bottom screen off to save battery while the top keeps running. Touch it to turn it back on, or tap it twice with Wake with a double tap on.", Group.WAYFINDER),
        "guide" to Info(Icons.Rounded.MenuBook, "Guide & notes", "The game's guide page and your notes: on the other screen, or beside the game when there's only one.", Group.WAYFINDER),
        "sleep" to Info(Icons.Rounded.Bedtime, "Sleep", "Puts the Thor to sleep: both screens off, like a press on the power button.", Group.WAYFINDER),
        // 1.5.1 (GitHub D165): power off from the controller, two presses (offered in Arrange's Add; not in DEFAULT)
        "poweroff" to Info(Icons.Rounded.PowerSettingsNew, "Power off", "Turns the Thor off. Press twice. Anything not saved in your game is lost.", Group.WAYFINDER),
        "keepon" to Info(Icons.Rounded.Coffee, "Stay awake", "The screens don't turn off on their own, for maps, videos, guides. The power button still works.", Group.WAYFINDER),
        "speaker" to Info(Icons.Rounded.GraphicEq, "Speaker sound fix", "Makes the built-in speakers clearer and louder (Wayfinder's equalizer). Headphones are left alone.", Group.WAYFINDER),
        "boost" to Info(Icons.Rounded.VolumeUp, "Volume boost", "Louder than the maximum: off, +6 dB, +12 dB (a limiter keeps it clean). Every output. Start low with headphones.", Group.WAYFINDER),
        "speakereq" to Info(Icons.Rounded.Equalizer, "Speaker EQ", "The speaker fix's equalizer and loudness on or off: hear the difference (the stereo widener stays as set).", Group.WAYFINDER),
        "lights" to Info(Icons.Rounded.Lightbulb, NavPages.title(HubPage.LIGHTS), "Opens the stick-lights page: colours, effects, lighting per game.", Group.WAYFINDER),
        "lightsonoff" to Info(Icons.Rounded.FlashlightOn, "Lights on/off", "Turns the lights around the sticks off, and back on to the lighting you had.", Group.WAYFINDER),
        "hub" to Info(Icons.Rounded.Home, "Wayfinder", "Opens Wayfinder's main screen.", Group.WAYFINDER),
        // build 18 (GitHub #83): not on by default
        "wfoff" to Info(Icons.Rounded.PowerSettingsNew, "Turn Wayfinder off", "Turns Wayfinder's accessibility service off, for games that refuse to run beside one. Press twice. To turn it back on, open Wayfinder: one press.", Group.WAYFINDER),
        "pairs" to Info(Icons.Rounded.ViewAgenda, "App pairs", "Your app pairs: pick one to open both apps, each on its screen, or save the two apps on the screens right now as a new pair.", Group.WAYFINDER),
        // 1.5.1 (disc): GitHub D165, close the app the panel opened over (offered in Arrange's Add; not in DEFAULT)
        "closeapp" to Info(Icons.Rounded.Close, "Close this app", "Closes the app the panel opened over and goes home on its screen. Press twice. Anything not saved in it is lost.", Group.WAYFINDER),
        // ── Android quick settings
        "wifi" to Info(Icons.Rounded.Wifi, "Wi-Fi", "Turns Wi-Fi on or off.", Group.ANDROID),
        "bt" to Info(Icons.Rounded.Bluetooth, "Bluetooth", "Turns Bluetooth on or off (wireless headphones, controllers…).", Group.ANDROID),
        "airplane" to Info(Icons.Rounded.AirplanemodeActive, "Airplane mode", "Turns Wi-Fi and Bluetooth off at once.", Group.ANDROID),
        "dnd" to Info(Icons.Rounded.DoNotDisturbOn, "Do not disturb", "Silences notification sounds and pop-ups. Games, music and alarms still play.", Group.ANDROID),
        "rotate" to Info(Icons.Rounded.ScreenRotation, "Auto-rotate", "Lets apps turn when you turn the Thor. Off: apps stay the way they are.", Group.ANDROID),
        "location" to Info(Icons.Rounded.LocationOn, "Location", "Lets apps know where you are (maps, weather…).", Group.ANDROID),
        "saver" to Info(Icons.Rounded.BatterySaver, "Battery saver", "Android's battery saver: slows background activity to last longer. Android doesn't allow it while charging.", Group.ANDROID),
        "dark" to Info(Icons.Rounded.Contrast, "Dark theme", "Switches Android (and the apps that follow it) to dark colours.", Group.ANDROID),
        "night" to Info(Icons.Rounded.Nightlight, "Night light", "Tints the screens warm (less blue light): easier on the eyes at night.", Group.ANDROID),
        "dim" to Info(Icons.Rounded.BrightnessLow, "Extra dim", "Makes the screens dimmer than the brightness slider's lowest setting, for dark rooms.", Group.ANDROID),
        "invert" to Info(Icons.Rounded.InvertColors, "Colour inversion", "Inverts every colour on screen (an accessibility feature).", Group.ANDROID),
        "record" to Info(Icons.Rounded.FiberManualRecord, "Screen record", "Records a video of the top screen: 3 minutes and no sound, or with the game's sound if chosen. Press again to stop; sound and folder: ${Say.path(NavCards.SCREENSHOTS)}.", Group.ANDROID),
        "hotspot" to Info(Icons.Rounded.WifiTethering, "Hotspot", "Opens Android's hotspot settings, to share this device's internet.", Group.ANDROID),
        "cast" to Info(Icons.Rounded.Cast, "Cast", "Opens Android's cast settings, to show the screen on a TV.", Group.ANDROID),
        // ── Thor (AYN's drawer and quick settings)
        "perf" to Info(Icons.Rounded.Speed, "Performance", "How hard the chip may work: Standard, Medium or High (each press moves to the next). Higher = smoother games, more heat and battery.", Group.THOR),
        // 1.5-beta4 (GitHub #156, H25 b): offered only with ClusterTune installed (offered); never in DEFAULT
        "clustertune" to Info(Icons.Rounded.Memory, "ClusterTune", "Shows ClusterTune's profile; a press lists its profiles to pick one. Needs ClusterTune 1.5 or later, and Wayfinder allowed in its App access.", Group.THOR),
        "fan" to Info(Icons.Rounded.Air, "Fan", "Fan behaviour: Quiet, Smart (follows the temperature), Sports (always strong) or Custom (your own curve). Each press picks the next. If Pulse is installed, Pulse sets it.", Group.THOR),
        "gyro" to Info(Icons.Rounded.ScreenRotation, "Gyro", "The game's gyro on or off (set it up in ${Say.path(NavCards.GC_GYRO)}).", Group.WAYFINDER),
        // 1.5-beta4 (item 8, H9 i a): the "aynmouse" id (stored, never renamed) is Wayfinder's Mouse mode now, the tile
        // people reach for (GitHub #155); AYN's own keeps a tile of its own, "aynvmouse"
        "aynmouse" to Info(Icons.Rounded.Mouse, "Mouse mode", "A pointer any controller moves: left stick moves it, right stick scrolls, ${ThorButton.R2.printed} clicks, ${ThorButton.L2.printed} right clicks. Hold ${ThorButton.L3.printed} + ${ThorButton.R3.printed} to turn it on or off. On a TV too.", Group.WAYFINDER),
        "aynvmouse" to Info(Icons.Rounded.Mouse, "AYN's mouse mode", "AYN's virtual mouse on or off: once on, click a stick (L3 / R3) and it moves a pointer. Only the Thor's own sticks move it.", Group.THOR),
        "fancurve" to Info(Icons.Rounded.Thermostat, "Fan curve", "Opens AYN's fan-curve editor: how fast the fan spins at each temperature. The Custom fan mode follows it.", Group.THOR),
        "hz" to Info(Icons.Rounded.Refresh, "Refresh rate", "Screen refresh rate: 60 Hz saves battery, 120 Hz is smoother. Each press switches between a fixed 60 Hz and 120 Hz. If Pulse is installed, Pulse sets it.", Group.THOR),
        "style" to Info(Icons.Rounded.SportsEsports, "Face buttons", "Nintendo (as printed), Xbox (A at the bottom) or PlayStation (✕ at the bottom) for every app: the same setting as ${Nav.place(HubPage.THOR)}. One game differently: Game controls.", Group.THOR),
        "trigger" to Info(Icons.Rounded.Gamepad, "L2 / R2 mode", "How L2 / R2 talk to games: Analog (how far you press), Digital (on/off, like a button) or Both.", Group.THOR),
        "landscape" to Info(Icons.Rounded.ScreenLockLandscape, "Force landscape", "Forces every app sideways, even ones made for phones held upright.", Group.THOR),
        "vibration" to Info(Icons.Rounded.Vibration, "Vibration", "Turns rumble and system vibration on or off.", Group.THOR),
        "bypass" to Info(Icons.Rounded.ElectricalServices, "Direct power", "When plugged in, runs the Thor straight from the charger instead of charging the battery, so the battery rests.", Group.THOR),
        "limit80" to Info(Icons.Rounded.Battery5Bar, "80 % charge limit", "Stops charging at 80 %: the battery wears out more slowly.", Group.THOR),
    )
    val DEFAULT = listOf("perf", "fan", "hz", "fps", "lock", "shot", "deck", "controls", "recents", "pairs")
    /** 1.5.1 (panel polish B2): the tiles that show a mode, not an on / off state ([PanelTile.mode]). */
    val MODE_TILES = setOf("perf", "fan", "hz")

    /** The "App pairs" tile's popup (open / save pairs without leaving the panel). */
    var pairsOpen by androidx.compose.runtime.mutableStateOf(false)
    /** Build 18 (GitHub #71): the "Screenshot" tile's popup — which screen, this time (the combo never asks). */
    var shotAskOpen by androidx.compose.runtime.mutableStateOf(false)
    /** Build 18 (GitHub #83): the two-press tile pressed once (its id; null: none) — a second press within 3 s acts. "Turn
     *  Wayfinder off", and (review, as H8 / E1) "Close background apps": one tile asks at a time. */
    var asking by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    /** Build 18 (E3, pF15): "The counter shows over games" was said in this panel. */
    @Volatile private var fpsTold = false
    /** D-13: the Screens card's "Shows" level the Frame rate tile found when it turned the counter on: its last press (off)
     *  brings it back. Forgotten when "Shows" is chosen on Screens ([forgetFpsLevel]). Kept across panels. */
    @Volatile private var fpsLevelKept: Int? = null
    fun forgetFpsLevel() { fpsLevelKept = null }
    private var askGen = 0
    /** What was changed in this panel ("perf" / "fan" / "hz"): "Keep for <game>" saves only those
     *  (keeping all three pinned an adaptive 60–120 Hz user to a fixed 120 Hz — review 2026-09-25). */
    val touched = androidx.compose.runtime.mutableStateListOf<String>()
    /** Bumps on every change: a second change after "Keep" can be kept too. */
    var touchCount by androidx.compose.runtime.mutableIntStateOf(0)
    fun touch(what: String) { if (what !in touched) touched.add(what); touchCount++ }
    /** 1.3 (GitHub #25): the bottom screen changed from the panel — which closes it (the panel lives on
     *  that screen), so the NEXT panel for the same app still offers "Keep for <game>" (10 min). */
    @Volatile private var bottomApp: String? = null
    @Volatile private var bottomAt = 0L
    fun touchBottom() {
        touch("bottomoff"); bottomApp = ForegroundAppService.panelApp(); bottomAt = android.os.SystemClock.elapsedRealtime()
    }
    /** 1.5.1 (final review): this panel opening's "Close this app" target (screen, app), read once in [startPanel]: the tile's
     *  name and its close use it (no window read in each [tiles] build, and never one app named while another closes). */
    @Volatile var closeTarget: Pair<Int, String>? = null
        private set
    /** A new panel: forget what the last one changed, except a recent bottom-screen change for [app]. 1.5.1 (final review):
     *  [target] = [ForegroundAppService.panelTarget], read once here ([closeTarget]); [app] is its app. */
    fun startPanel(target: Pair<Int, String>?) {
        val app = target?.second
        closeTarget = target
        touched.clear(); touchCount = 0
        // build 18: a panel closed with a popup open (the AYN button, a tap beside it) opens the next time without it
        pairsOpen = false; shotAskOpen = false; asking = null; fpsTold = false
        if (app != null && app == bottomApp && android.os.SystemClock.elapsedRealtime() - bottomAt < 10 * 60_000L) {
            touched.add("bottomoff"); touchCount = 1
        }
    }
    /** Kept (or "Use my usual"): nothing left to offer. */
    fun bottomKept() { bottomApp = null }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_panel", Context.MODE_PRIVATE)
    fun chosen(ctx: Context): List<String> {
        val p = prefs(ctx)
        val saved = p.getString("tiles", null)?.split(',')?.filter { it in CATALOG || isOpenTile(it) } ?: return DEFAULT
        // New Wayfinder tiles reach panels saved before them — once (a removed tile stays removed).
        if (!p.getBoolean("offered_controls", false)) {
            p.edit().putBoolean("offered_controls", true).apply()
            if ("controls" !in saved) {
                val at = saved.indexOf("deck").let { if (it < 0) saved.size else it + 1 }
                return saved.toMutableList().apply { add(at, "controls") }.also { save(ctx, it) }
            }
        }
        return saved
    }
    fun save(ctx: Context, ids: List<String>) = prefs(ctx).edit().putString("tiles", ids.joinToString(",")).apply()

    /** 1.5-beta3 (panel rework): why a shortcut can't act now; null = it can. The new panel draws it dimmed and a
     *  press says this (it no longer disappears: what you arrange is what shows). Same cases as [allowed]. */
    fun blocked(id: String, layout: ScreenLayout = uiLayout()): String? = ShortcutReasons.of(id, Features.deck, Features.gameControls, layout, uiPanel())
        ?: ShortcutReasons.clusterTune(id, ClusterTune.gate)

    /** 1.5-beta4 (GitHub #156): what Arrange's Add offers. The ClusterTune tile only with ClusterTune installed (a placed one
     *  stays, dimmed with its reason, if ClusterTune goes away: no pref rewritten). */
    fun offered(ctx: Context, id: String): Boolean = id != "clustertune" || ClusterTuneRules.offered(Tuners.clusterTune(ctx))

    /** GitHub #153: the screens as the panel draws them ([ForegroundAppService.screensForUi], Compose state: a TV plugged in
     *  draws the panel again); before the service read them, two screens (as before #153). */
    /** 1.5.1 (disc): an app's name for the "Close this app" tile (its package when Android can't say). */
    private fun appLabel(ctx: Context, pkg: String): String =
        runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    fun uiLayout(): ScreenLayout =ForegroundAppService.screensForUi?.layout ?: ScreenLayout.TWO
    /** GitHub #153: the device has its own bottom panel, lit or not, as the panel draws it; before the service read the screens, yes. */
    fun uiPanel(): Boolean = ForegroundAppService.screensForUi?.let { it.panelBottom != null } ?: true

    /** 1.4: a tile of a part turned off (Features) isn't shown. GitHub #153: on the old panel, nor a two-screen tile without the
     *  two screens (the new panel dims them instead, [blocked]). */
    fun allowed(id: String, layout: ScreenLayout = uiLayout()): Boolean = when (id) {
        "deck" -> Features.deck && layout == ScreenLayout.TWO
        "controls", "gyro" -> Features.gameControls
        // 1.5-beta2 (GitHub #139): on a TV or monitor the bottom screen stays dark (Dock), so its tile isn't shown. GitHub #153:
        // nor with one screen, and so the other two-screen tiles
        "bottomoff", "swap", "lock", "pairs" -> layout == ScreenLayout.TWO
        "clustertune" -> ClusterTuneRules.reason(ClusterTune.gate) == null
        else -> true
    }

    /**
     * The live tiles. [close] closes the panel; [after] closes it and then runs something
     * (actions that need the screen); [refresh] re-reads the tile values after a delay
     * (root writes are applied a moment later).
     */
    fun tiles(ctx: Context, close: () -> Unit, after: (Long, () -> Unit) -> Unit, refresh: (Long) -> Unit): Map<String, PanelTile> {
        val cr = ctx.contentResolver
        // Hidden keys an app may not read (Android 12+ throws for them — e.g. extra dim)
        // are read through root instead, cached, and the tiles refresh when it answers.
        val reread = { refresh(0) }
        fun sys(k: String, d: Int) = runCatching { Settings.System.getInt(cr, k, d) }.getOrElse { QuickSettings.rootInt("system", k, d, reread) }
        fun glob(k: String, d: Int) = runCatching { Settings.Global.getInt(cr, k, d) }.getOrElse { QuickSettings.rootInt("global", k, d, reread) }
        fun sec(k: String, d: Int) = runCatching { Settings.Secure.getInt(cr, k, d) }.getOrElse { QuickSettings.rootInt("secure", k, d, reread) }
        fun ic(id: String) = CATALOG.getValue(id).icon
        fun open(page: String) { openWayfinder(ctx, page); close() }
        fun openSettings(action: String) { after(250) { QuickSettings.openSettings(ctx, action) } }
        fun onOff(on: Boolean) = if (on) "On" else "Off"
        /** Build 18 (E2, V03): a tile, named as in the catalog (Arrange, the description card) — never a label of its own.
         *  [disabled] (E3, pF16): dimmed; a press says why instead of acting. */
        fun tile(id: String, value: String?, on: Boolean, disabled: Boolean = false, action: () -> Unit) =
            PanelTile(ic(id), CATALOG.getValue(id).name, value, on, disabled = disabled, mode = id in MODE_TILES, action = action)
        /** Build 18 (GitHub #83; review: H8 / E1 — nothing that closes apps or turns Wayfinder off on one press): the first
         *  press asks ("Press again", 3 s), the second closes the panel and runs [act] [delay] ms later. */
        fun twoPress(id: String, delay: Long, act: () -> Unit) = (asking == id).let { asked ->
            tile(id, if (asked) "Press again" else null, asked) {
                if (asking == id) { asking = null; after(delay, act) }
                else { asking = id; val mine = ++askGen; ForegroundAppService.later(3000) { if (askGen == mine) asking = null } } } }
        /** A root switch tile: shows On/Off, writes [cmd] (on/off), re-reads. */
        fun switch(id: String, on: Boolean, cmd: (Boolean) -> String) =
            tile(id, onOff(on), on) { QuickSettings.exec(cmd(!on)); refresh(500); refresh(1500) }

        val perf = sys("performance_mode", 0)
        val fan = sys("fan_mode", 4)
        val hz = runCatching { Settings.System.getFloat(cr, "peak_refresh_rate", 60f) }.getOrDefault(60f)
        val bottomOff = ForegroundAppService.screenMode() == 1
        val keptOn = ForegroundAppService.isSecondKeptAwake()
        val wifiOn = runCatching { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled }.getOrDefault(false)
        val pm = ctx.getSystemService(PowerManager::class.java)
        val night = ctx.getSystemService(UiModeManager::class.java)?.nightMode == UiModeManager.MODE_NIGHT_YES
        val style = sys("temp_abxy_layout_mode", 1)
        ButtonNames.init(ctx)                                   // the PlayStation part of the Thor's style (thor_face_ps)
        val trig = sys("trigger_input_mode", 2)
        val lightsOff = LightSettings.global.mode == LightMode.OFF
        return mapOf(
            // ── Wayfinder
            // with ClusterTune / Pulse: the tile names it and changes nothing (AYN's Medium / High would pin the CPU at
            // the tuner's limits) — compatibility first
            "perf" to Tuners.installed(ctx).let { t -> tile("perf", t ?: PerfMode.ofAyn(perf)?.label ?: "…", perf > 0 && t == null) {
                // H26 a: as before, plus a pointer to the ClusterTune tile when ClusterTune 1.5 or later answers
                if (t != null) Overlays.pill(PerfWords.tunerPill(t, ClusterTune.apiSeen), Overlays.panelOrigin())
                else {
                    // AYN may also move the fan (Standard → Quiet): refresh again once it has.
                    touch("perf"); QuickSettings.cyclePerformance(ctx); refresh(350); refresh(2000)
                } } },
            // D-13: with Pulse (it sets the fan and the refresh rate), the Fan and Refresh rate tiles stand down like Performance
            "fan" to Tuners.ownsFanAndHz(ctx).let { pulse ->
                tile("fan", if (pulse) "Pulse" else FanMode.values().firstOrNull { it.value == fan }?.label ?: "Custom", fan != 4 && !pulse) {
                    if (pulse) Overlays.pill(Tuners.leftToPulse("the fan"), Overlays.panelOrigin())
                    else { touch("fan"); QuickSettings.cycleFan(ctx); refresh(350) } } },
            // 1.5-beta4 (GitHub #156): ClusterTune's profile, read on its worker (no call here, none before the first press);
            // dimmed with a reason when it can't act; a press opens the list ([ClusterTune.press])
            "clustertune" to ClusterTune.gateNow(ctx).let { g -> ClusterTuneRules.value(g, ClusterTune.state).let { (v, lit) ->
                tile("clustertune", v, lit, disabled = ClusterTuneRules.reason(g) != null) {
                    ClusterTuneRules.reason(g)?.let { Overlays.pill(it, Overlays.panelOrigin()) }
                        ?: ClusterTune.press(ctx) { Overlays.pill(it, Overlays.panelOrigin()) } } } },
            "fancurve" to tile("fancurve", null, false) { after(300) { QuickSettings.openFanCurve(ctx) } },
            "gyro" to (GyroEngine.configuredForCurrent != null).let { set ->
                val on = set && !GyroEngine.pausedByUser
                // build 18 (E3 addendum, V06): not set up = dimmed, a press says where to set it up
                tile("gyro", if (!set) "Not set up" else onOff(on), on, disabled = !set) {
                    if (!set) Overlays.pill("Set up the gyro in ${Say.path(NavCards.GC_GYRO)}", Overlays.panelOrigin())
                    else { ActionRegistry.perform(ThorAction.GYRO_TOGGLE); refresh(300) } } },
            // 1.5-beta4 (item 8): Wayfinder's Mouse mode (the panel closes first: it would pause it), and AYN's on its own tile
            "aynmouse" to tile("aynmouse", onOff(MouseMode.on), MouseMode.on) { after(300) { ActionRegistry.perform(ThorAction.MOUSE) } },
            "aynvmouse" to sys("global_gamepad_to_mouse_mode", 0).let { m ->
                tile("aynvmouse", onOff(m == 1), m == 1) { after(300) { ActionRegistry.perform(ThorAction.AYN_MOUSE) } } },
            "hz" to Tuners.ownsFanAndHz(ctx).let { pulse ->
                tile("hz", if (pulse) "Pulse" else "${hz.toInt()} Hz", hz > 90f && !pulse) {
                    if (pulse) Overlays.pill(Tuners.leftToPulse("the refresh rate"), Overlays.panelOrigin())
                    else { touch("hz"); QuickSettings.toggleRefresh(ctx); refresh(350) } } },
            // 1.3: Off → Frame rate → + battery → Everything (the extra stats were hard to find). Build 18 (E3, pF15): the
            // Screens card's words ("FPS" / "+ temps" were cryptic)
            "fps" to tile("fps", PanelRules.fpsValue(AppSettings.fpsCounter, AppSettings.fpsLevel), AppSettings.fpsCounter) {
                val turnsOn = !AppSettings.fpsCounter
                // D-13: the same steps; the last one (off) brings back the "Shows" level Screens had (it was set to Frame rate)
                val p = PanelRules.fpsTilePress(AppSettings.fpsCounter, AppSettings.fpsLevel, fpsLevelKept)
                fpsLevelKept = p.kept
                AppSettings.setFpsLevelTo(p.level)
                if (p.on != AppSettings.fpsCounter) AppSettings.setFpsCounterOn(p.on)
                ForegroundAppService.reapplyFps(); refresh(0)
                // the counter never shows over Wayfinder: turned on with the Hub or the panel on the top screen, say where it
                // shows — once a panel
                if (turnsOn && !fpsTold && (MainActivity.hubOn(android.view.Display.DEFAULT_DISPLAY) ||
                        QuickPanelWindow.displayId == android.view.Display.DEFAULT_DISPLAY)) {
                    fpsTold = true; Overlays.pill("The counter shows over games", Overlays.panelOrigin())
                } },
            "lock" to tile("lock", PanelRules.lockValue(AppSettings.focusLockEnabled, AppSettings.focusSticky, AppSettings.focusLockTop),
                AppSettings.focusLockEnabled || AppSettings.focusSticky) {
                // Applied when the panel closes (the panel itself has the controller now).
                when {
                    // "Stays where sent": the tile only flips the screen — never "Off" while the
                    // mode keeps sticking (release test 2026-09-24)
                    AppSettings.focusSticky -> AppSettings.setFocusLock(true, top = !(AppSettings.focusLockEnabled && AppSettings.focusLockTop))
                    !AppSettings.focusLockEnabled -> AppSettings.setFocusLock(true, top = true)
                    AppSettings.focusLockTop -> AppSettings.setFocusLock(true, top = false)
                    else -> AppSettings.setFocusLock(false)
                }; refresh(0) },
            // build 18 (GitHub #71): asks which screen (its popup opens on the usual one: A then A as before)
            // b3zc W17: one screen, "This screen" (not "Both")
            "shot" to tile("shot", PanelRules.shotValue(AppSettings.shotTarget.label, uiLayout()), false) { shotAskOpen = true },
            "deck" to tile("deck", null, false) { after(400) { ActionRegistry.perform(ThorAction.KEYBOARD) } },
            "controls" to tile("controls", null, false) { after(400) { ActionRegistry.perform(ThorAction.GAME_CONTROLS) } },
            "recents" to tile("recents", null, false) { after(400) { ActionRegistry.perform(ThorAction.RECENTS) } },
            // build 18 review: two presses, as Recents' close all (H8) and the bottom sheet's button (E1) — the combo stays one
            "clear" to twoPress("clear", 400) { ActionRegistry.perform(ThorAction.CLEAR_BACKGROUND) },
            // 1.5.1 (disc): GitHub D165, two presses like "clear", but the close runs BEFORE the panel closes (not twoPress: its
            // `after` closes it first, and closeCurrentApp then reads the panel's app from panelReturnTo while it is open: it
            // closes the panel itself and says "Closed X"). Nothing under the panel: dimmed, a press says so
            // 1.5.1 (final review): one target read once per opening (closeTarget, startPanel): the name shown is the app closed
            "closeapp" to closeTarget.let { target ->
                val asked = asking == "closeapp"
                if (target == null) tile("closeapp", "Nothing open", false, disabled = true) {
                    Overlays.pill("Nothing to close on this screen", Overlays.panelOrigin()) }
                else tile("closeapp", if (asked) "Press again" else appLabel(ctx, target.second), asked) {
                    if (asking == "closeapp") { asking = null; ForegroundAppService.closePanelApp(target) }
                    else { asking = "closeapp"; val mine = ++askGen; ForegroundAppService.later(3000) { if (askGen == mine) asking = null } } } },
            "swap" to tile("swap", null, false) { after(400) { ActionRegistry.perform(ThorAction.SWAP_OR_SEND) } },
            "bottomoff" to tile("bottomoff", if (bottomOff) "Off" else "On", bottomOff) {
                touchBottom()   // 1.3 (GitHub #25): "Keep for <game>" remembers it
                // Turning it off closes the panel first (it lives on that screen).
                if (!bottomOff) after(300) { ForegroundAppService.setScreenMode(1) } else { ForegroundAppService.setScreenMode(0); refresh(300) } },
            "sleep" to tile("sleep", null, false) { after(300) { ActionRegistry.perform(ThorAction.SLEEP) } },
            "poweroff" to twoPress("poweroff", 300) { ForegroundAppService.powerOff() },
            "guide" to tile("guide", null, false) { after(400) { ActionRegistry.perform(ThorAction.GUIDE) } },
            "keepon" to tile("keepon", onOff(keptOn), keptOn) {
                ActionRegistry.perform(ThorAction.TOGGLE_KEEP_AWAKE); refresh(300) },
            "boost" to tile("boost", if (SpeakerTune.boost == 0) "Off" else "+${SpeakerTune.boost} dB", SpeakerTune.boost > 0) {
                SpeakerTune.setVolumeBoost(when (SpeakerTune.boost) { 0 -> BOOST_TILE_STEPS[0]; BOOST_TILE_STEPS[0] -> BOOST_TILE_STEPS[1]; else -> 0 }); refresh(0) },
            "speaker" to tile("speaker", onOff(SpeakerTune.enabled), SpeakerTune.enabled) {
                SpeakerTune.setOn(!SpeakerTune.enabled); refresh(0) },
            // build 18 (E3 addendum, V06): with the fix off it's dimmed and says so (it turned the fix on: another tile's job)
            "speakereq" to tile("speakereq",
                if (!SpeakerTune.enabled) "Fix is off" else if (SpeakerTune.eqOn) "On" else "Off", SpeakerTune.enabled && SpeakerTune.eqOn,
                disabled = !SpeakerTune.enabled) {
                if (!SpeakerTune.enabled) Overlays.pill("Turn on the speaker sound fix first", Overlays.panelOrigin())
                else { SpeakerTune.setEq(!SpeakerTune.eqOn); refresh(0) } },
            "lights" to tile("lights", null, false) { open(HubPage.LIGHTS) },
            "lightsonoff" to tile("lightsonoff", if (lightsOff) "Off" else "On", !lightsOff) {
                QuickSettings.toggleStickLights(ctx); refresh(0) },
            "hub" to tile("hub", null, false) { open(HubPage.HOME) },
            // build 18 (GitHub #83): two presses — the first one asks (3 s), the second closes the panel and turns Wayfinder off.
            // Review: the verb is the name ("Wayfinder off" read as a state), what it turns off the value
            // build 18 (E2, V03): named "Turn Wayfinder off" as in Arrange (the verb stays in the name); the value only asks
            "wfoff" to twoPress("wfoff", 300) { ActionRegistry.perform(ThorAction.WAYFINDER_OFF) },
            "pairs" to tile("pairs", if (Layouts.pairs.isEmpty()) "None yet" else "${Layouts.pairs.size} saved", false) {
                pairsOpen = true },
            // ── Android
            "wifi" to switch("wifi", wifiOn) { "cmd wifi set-wifi-enabled ${if (it) "enabled" else "disabled"}" },
            "bt" to switch("bt", glob("bluetooth_on", 0) == 1) { "cmd bluetooth_manager ${if (it) "enable" else "disable"}" },
            "airplane" to switch("airplane", glob("airplane_mode_on", 0) == 1) { "cmd connectivity airplane-mode ${if (it) "enable" else "disable"}" },
            "dnd" to switch("dnd", glob("zen_mode", 0) != 0) { "cmd notification set_dnd ${if (it) "priority" else "off"}" },
            "rotate" to switch("rotate", sys("accelerometer_rotation", 0) == 1) { "settings put system accelerometer_rotation ${if (it) 1 else 0}" },
            "location" to switch("location", sec("location_mode", 0) != 0) { "cmd location set-location-enabled $it" },
            // build 18 (E3, pF16): dimmed while charging, and a press says why (it did nothing)
            "saver" to (if (QuickSettings.plugged(ctx) && pm?.isPowerSaveMode != true)
                tile("saver", "Not while charging", false, disabled = true) {
                    Overlays.pill("Android doesn't allow Battery saver while charging", Overlays.panelOrigin()) }
            else switch("saver", pm?.isPowerSaveMode == true) { "cmd power set-mode ${if (it) 1 else 0}" }),
            "dark" to switch("dark", night) { "cmd uimode night ${if (it) "yes" else "no"}" },
            "night" to switch("night", sec("night_display_activated", 0) == 1) { "settings put secure night_display_activated ${if (it) 1 else 0}" },
            "dim" to switch("dim", sec("reduce_bright_colors_activated", 0) == 1) { "settings put secure reduce_bright_colors_activated ${if (it) 1 else 0}" },
            "invert" to switch("invert", sec("accessibility_display_inversion_enabled", 0) == 1) { "settings put secure accessibility_display_inversion_enabled ${if (it) 1 else 0}" },
            "record" to tile("record", if (ScreenRecorder.busy) "Recording" else null, ScreenRecorder.busy) {
                if (ScreenRecorder.busy) { ScreenRecorder.stopAny(); refresh(0) } else after(400) { ScreenRecorder.startedByCombo = false; ScreenRecorder.start() } },
            "hotspot" to tile("hotspot", null, false) { openSettings("android.settings.TETHER_SETTINGS") },
            "cast" to tile("cast", null, false) { openSettings(Settings.ACTION_CAST_SETTINGS) },
            // ── Thor
            // dev build 15 (WP2): the Thor's face style, three ways — the Controller page's setter (the names follow at once)
            "style" to (if (style == 0 && ButtonNames.thorPs) FaceStyle.PLAYSTATION else if (style == 0) FaceStyle.XBOX else FaceStyle.NINTENDO).let { cur ->
                tile("style", if (style == 2) "AYN's controller off" else cur.label, style == 0) {
                    ButtonNames.setThorStyle(ctx, if (style == 2) FaceStyle.NINTENDO else cur.next()); refresh(500) } },
            "trigger" to tile("trigger", when (trig) { 0 -> "Analog"; 1 -> "Digital"; else -> "Both" }, trig != 2) {
                QuickSettings.exec("settings put system trigger_input_mode ${(trig + 1) % 3}"); refresh(500) },
            "landscape" to switch("landscape", sys("force_landscape", 0) == 1) { "settings put system force_landscape ${if (it) 1 else 0}" },
            "vibration" to switch("vibration", sys("vibrate_on", 1) == 1) { "settings put system vibrate_on ${if (it) 1 else 0}" },
            // through Charging: AYN's node is checked (and written if its settings app didn't)
            "bypass" to sys("is_charging_separation", 0).let { v -> tile("bypass", onOff(v == 1), v == 1) {
                Charging.set(ctx, direct = v != 1); refresh(500); refresh(2500) } },
            "limit80" to sys("percent_80_charge_limit", 0).let { v -> tile("limit80", onOff(v == 1), v == 1) {
                Charging.set(ctx, limit = v != 1); refresh(500); refresh(2500) } },
        ) + chosen(ctx).filter { it !in CATALOG }.mapNotNull { id ->
            // 1.4 (Reddit): the "Open…" tiles — the panel closes first so the app lands on the game's screen (b18p, #107: or on
            // its own, its "Opens on" — ForegroundAppService.open decides). b19 (V02): a page tile opens as Stick lights does,
            // while the panel still knows what it was opened over (the page is marked: one B goes back to the app)
            info(ctx, id)?.let { i -> id to PanelTile(i.icon, i.name, null, false, i.pkg) {
                if (id.startsWith("page:")) open(id.removePrefix("page:")) else after(250) { ForegroundAppService.open(id) } } }
        }
    }
}

/** 1.5-beta3 (panel rework): what the Performance widget may write. Pure (PerfWidgetTest). */
internal object PerfWidgetRules {
    /** The fan modes the widget offers, in its order (never Off: one press too many must never stop the fan mid-game). */
    val FANS = listOf(FanMode.QUIET, FanMode.SMART, FanMode.SPORTS, FanMode.CUSTOM)

    /** The performance level to write when [level] is picked at [cur]; null = nothing (the same, or not a level). */
    fun performanceWrite(cur: Int, level: Int): Int? = level.takeIf { PerfMode.ofAyn(it) != null && it != cur }

    /** The fan mode to write for [mode]; null = refused (Off, or not a mode the widget offers). */
    fun fanWrite(mode: Int): Int? = mode.takeIf { m -> FANS.any { it.value == m } }

    /** A on the Fan part: the next of [FANS] after [cur] (an unknown or Off fan goes to the first). */
    fun nextFan(cur: Int): Int = FANS[(FANS.indexOfFirst { it.value == cur } + 1) % FANS.size].value
}

/** 1.5-beta3 (panel rework): the words of [PanelShortcuts.blocked], one place (the help reads them). */
internal object ShortcutReasons {
    /** Why [id] can't act now, from the parts that decide it ([deck]: Keyboard & mouse on, [gameControls] on, [layout] the
     *  screens: GitHub #153, the two-screen shortcuts with one screen or on a TV; [panel]: the device has its own bottom panel,
     *  so a TV never makes it "the bottom screen" on a device with none); null = it can. Pure (ShortcutBlockedTest). */
    fun of(id: String, deck: Boolean, gameControls: Boolean, layout: ScreenLayout, panel: Boolean = true): String? {
        val tv = layout == ScreenLayout.DOCKED
        val two = layout == ScreenLayout.TWO
        return when (id) {
            "deck" -> if (!deck) deckOff() else if (two) null else if (tv) ScreenWords.TV_KEYS_MOUSE else ScreenWords.ONE_KEYS_MOUSE
            "controls", "gyro" -> if (gameControls) null else controlsOff()
            "bottomoff" -> if (two) null else if (tv && panel) BOTTOM_DOCKED else ScreenWords.ONE_BOTTOM
            "swap" -> if (two) null else if (tv) ScreenWords.TV_MOVE else ScreenWords.ONE_MOVE
            "lock" -> if (two) null else if (tv) ScreenWords.TV_CONTROLLER else ScreenWords.ONE_CONTROLLER
            "pairs" -> if (two) null else ScreenWords.PAIRS
            else -> null
        }
    }
    /** b3zc W16: a tile dimmed for the screens ([why] one of [ScreenWords]' lines or [BOTTOM_DOCKED]) shows why as its value,
     *  short: "On a TV" docked on a device with its own bottom panel, else "Needs two screens" (as the Widgets' Screen modes
     *  row). Dimmed for anything else (a part off), or not dimmed: null, its own value. Pure. */
    fun tileValue(why: String?, layout: ScreenLayout, panel: Boolean = true): String? = when {
        why == null || layout == ScreenLayout.TWO -> null
        why !in ScreenWords.ALL && why != BOTTOM_DOCKED -> null
        layout == ScreenLayout.DOCKED && panel -> ON_A_TV
        else -> ScreenWords.NEEDS_TWO
    }
    /** 1.5-beta4 (GitHub #156): the ClusterTune tile's reason, [ClusterTuneRules.reason] of where it stands ([g]); null for
     *  every other tile. */
    fun clusterTune(id: String, g: ClusterTuneRules.Gate): String? = if (id == "clustertune") ClusterTuneRules.reason(g) else null
    const val ON_A_TV = "On a TV"
    fun deckOff(): String = "Keyboard & mouse is off. Turn it on in ${Nav.place(HubPage.FEATURES)}."
    fun controlsOff(): String = "Game controls are off. Turn them on in ${Nav.place(HubPage.FEATURES)}."
    const val BOTTOM_DOCKED = "On a TV or monitor the bottom screen stays dark."
}

/** Build 18 (E3, pF16): [disabled] — it can't act now (Battery saver while charging…): drawn dimmed, its [action] says why.
 *  1.5.1 (panel polish B2, Shortcut tiles): [mode] = a tile that shows a mode, not an on / off state (Performance,
 *  Fan, Refresh rate: [PanelShortcuts.MODE_TILES]): in a cell its icon stays neutral, no well, its value in textSecondary. */
class PanelTile(val icon: ImageVector, val label: String, val value: String?, val on: Boolean, val pkg: String? = null,
                val disabled: Boolean = false, val mode: Boolean = false, val action: () -> Unit)

/** Build 18 (E3): the quick panel's pure rules (JVM tests: PanelRulesTest). */
internal object PanelRules {
    /** The frame-rate counter's levels, in the Screens card's words (Hub.kt's "Shows" choice; glossary). */
    val FPS_LEVELS = listOf("Frame rate", "Frame rate + battery", "Everything")
    /** The frame-rate tile's value: "Off", else the level's name. b3y (T22): the first level is "Rate only" on the tile (the
     *  tile is named Frame rate: "Frame rate / Frame rate" repeated it); Screens keeps its own words. */
    /** b3zc W17: the Screenshot tile's value: the usual screen's name ([label]); one screen "This screen" (it read "Both"). */
    fun shotValue(label: String, layout: ScreenLayout): String = if (layout == ScreenLayout.ONE) THIS_SCREEN else label
    const val THIS_SCREEN = "This screen"
    fun fpsValue(on: Boolean, level: Int): String = if (!on) "Off" else level.coerceIn(0, FPS_LEVELS.lastIndex).let { i -> if (i == 0) FPS_RATE_ONLY else FPS_LEVELS[i] }
    const val FPS_RATE_ONLY = "Rate only"

    /** D-13: what one press of the Frame rate tile leaves: the counter [on], its [level], and the Screens level [kept] for
     *  the end of the cycle. */
    data class FpsPress(val on: Boolean, val level: Int, val kept: Int?)
    /** Off → Frame rate (keeping the level Screens had), + battery, Everything, then off with the kept level back. */
    fun fpsTilePress(on: Boolean, level: Int, kept: Int?): FpsPress = when {
        !on -> FpsPress(true, 0, level.coerceIn(0, FPS_LEVELS.lastIndex))
        // review fix: the counter turned on from Screens keeps its level too (it was written back as Frame rate)
        level < FPS_LEVELS.lastIndex -> FpsPress(true, level + 1, kept ?: level)
        else -> FpsPress(false, kept ?: level, null)
    }

    /** Build 18 (E10, V16): the Controller lock tile's value — the screen first, then "stays" in the "stays where you send it"
     *  mode (B5's phrase family; was "Stays on top screen"): "Top screen · stays"; a plain lock "Top screen"; "Unlocked" /
     *  "Off" as before. */
    fun lockValue(lock: Boolean, sticky: Boolean, top: Boolean): String = when {
        !lock -> if (sticky) "Unlocked" else "Off"
        else -> (if (top) "Top screen" else "Bottom screen") + if (sticky) " · stays" else ""
    }

    /** 1.5-beta2 (GitHub #139): where the quick panel opens. [asked] wins. Docked on a TV or monitor: the TV's own screen
     *  [ctl] when there is one ([ctlExternal]: an app runs there, [tv]), else the top screen [primary], the one a TV mirrors
     *  (the Thor's bottom screen is dark then, never woken for it). Undocked: the bottom screen [second], as before; none: the top. */
    fun place(asked: Int?, docked: Boolean, second: Int?, ctl: Int, ctlExternal: Boolean, primary: Int): Int = when {
        asked != null -> asked
        docked -> if (ctlExternal) ctl else primary
        else -> second ?: primary
    }

    /** 1.5-beta2 (GitHub #139, review R2): docked, the TV screen the panel opens on — of the TVs that show an app of their own
     *  ([own]: extended, not mirroring the top screen), the controller's [ctl] first, else the first one; none: null (the top
     *  screen, which a mirroring TV shows). A TV's own screen counts by what runs there, not by where the focus last was: a
     *  game started on the TV from its own launcher counts, a mirroring TV never gets a window (it would stop mirroring). */
    fun tv(ctl: Int, own: List<Int>): Int? = own.firstOrNull { it == ctl } ?: own.firstOrNull()

    /** 1.5-beta2 (GitHub #139): docked, the panel always takes the controller (nobody touches a TV). */
    fun takes(setting: Boolean, docked: Boolean): Boolean = setting || docked

    /** 1.5-beta3 (PNL-015): the panel lights its first card when it opens only when it [takes] the controller. Touch-only, the
     *  D-pad stays the game's: a ring on "Both screens on" said the panel had it. */
    fun focusOnOpen(takes: Boolean): Boolean = takes

    /** 1.5-beta2 (GitHub #139): screen mode [mode] blanks the panel's own screen, so the panel closes first: 1 (top only) as
     *  before; 2 (bottom only) when the panel is on the top screen. */
    fun closesFirst(mode: Int, panelOnTop: Boolean): Boolean = mode == 1 || (mode == 2 && panelOnTop)

    /** pF07: what "Keep for <game>" may keep — the changes made in this panel ([touched]: "perf", "fan", "hz", "bottomoff")
     *  whose value now differs from the one the app had when the panel opened ([start]); 60 → 120 → 60 Hz keeps nothing. The
     *  bottom screen is kept as touched (changing it closes the panel: the next one remembers it). */
    fun keepable(touched: List<String>, perf: Int, fan: Int, peakHz: Float, startPerf: Int, startFan: Int, startPeakHz: Float): List<String> =
        touched.filter { what ->
            when (what) {
                "perf" -> perf != startPerf
                "fan" -> fan != startFan
                "hz" -> (peakHz > 90f) != (startPeakHz > 90f)
                else -> true
            }
        }
}

object QuickSettings {
    fun exec(cmd: String) = Thread { PServiceBridge.exec(cmd) }.apply { isDaemon = true }.start()

    private val rootCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val rootAsking = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** A settings value the app can't read itself: last known via root (asks again each time). */
    fun rootInt(ns: String, key: String, default: Int, changed: () -> Unit): Int {
        val id = "$ns/$key"
        if (rootAsking.add(id)) Thread {
            val v = PServiceBridge.exec("settings get $ns $key")?.trim()?.toIntOrNull() ?: default
            rootAsking.remove(id)
            if (rootCache.put(id, v) != v) changed()
        }.apply { isDaemon = true }.start()
        return rootCache[id] ?: default
    }

    fun cyclePerformance(ctx: Context) {
        val cur = Settings.System.getInt(ctx.contentResolver, "performance_mode", 0)
        val fan = Settings.System.getInt(ctx.contentResolver, "fan_mode", -1)
        val next = (cur + 1) % 3
        exec("settings put system performance_mode $next; setprop persist.vendor.debug.mode $next")
        PerfProfiles.keepFanAcross(ctx, cur, fan, next)   // 1.5-beta3 dfix (PNL-151): AYN's link moved the fan, each level's back
    }

    /** 1.5-beta3 (panel rework): the Performance widget picks [level] (0 Standard, 1 Medium, 2 High), written as
     *  [cyclePerformance] writes it, with the fan each level had kept ([PerfProfiles.keepFanAcross]). Nothing when unchanged. */
    fun setPerformance(ctx: Context, level: Int) {
        val cur = Settings.System.getInt(ctx.contentResolver, "performance_mode", 0)
        val fan = Settings.System.getInt(ctx.contentResolver, "fan_mode", -1)
        val next = PerfWidgetRules.performanceWrite(cur, level) ?: return
        exec("settings put system performance_mode $next; setprop persist.vendor.debug.mode $next")
        PerfProfiles.keepFanAcross(ctx, cur, fan, next)
    }

    /** 1.5-beta3: the Performance widget picks a fan [mode]: never Off (only Quiet, Smart, Sports, Custom). */
    fun setFan(ctx: Context, mode: Int) {
        val next = PerfWidgetRules.fanWrite(mode) ?: return
        PerfProfiles.markOwn(next)
        exec("settings put system fan_mode $next")
    }

    /** 1.5-beta3: the Performance widget's refresh rate, a fixed 120 Hz ([hz120]) or 60 Hz, as [toggleRefresh]. */
    fun setRefresh(ctx: Context, hz120: Boolean) {
        val hz = if (hz120) "120.0" else "60.0"
        exec("settings put system min_refresh_rate $hz; settings put system peak_refresh_rate $hz")
    }

    fun cycleFan(ctx: Context) {
        // Quiet → Smart → Sports → Custom → Quiet: one tap too many must never turn the fan OFF
        // mid-game (Off stays in AYN's own settings for whoever really wants it).
        val order = listOf(FanMode.QUIET, FanMode.SMART, FanMode.SPORTS, FanMode.CUSTOM).map { it.value }
        val cur = Settings.System.getInt(ctx.contentResolver, "fan_mode", 4)
        val next = order[(order.indexOf(cur).coerceAtLeast(-1) + 1) % order.size]
        PerfProfiles.markOwn(next)
        exec("settings put system fan_mode $next")
    }

    /** AYN's fan-curve editor (exported), on the top screen. fix round b4i: started as every other app Wayfinder starts on a
     *  screen ([MainActivity.startOtherApp]: Wayfinder's own windows there step aside). */
    fun openFanCurve(ctx: Context) {
        if (!MainActivity.startOtherApp(ctx, Intent("action_fan_temp_control_curve_config"), ForegroundAppService.mainScreenNow()))
            Overlays.pill("AYN's fan curve isn't on this device", Overlays.panelOrigin())
    }

    fun toggleRefresh(ctx: Context) {
        val hz = if (Settings.System.getFloat(ctx.contentResolver, "peak_refresh_rate", 60f) > 90f) "60.0" else "120.0"
        exec("settings put system min_refresh_rate $hz; settings put system peak_refresh_rate $hz")
    }

    /**
     * AYN's three controller styles are written as three keys (as AYN's own tile does):
     * Xbox = mode 0 + flip_button_layout; Standard = mode 1. Mode 2 ("Ban On Use", AYN's
     * virtual pad off) is left out on purpose: from a panel driven by the controller it
     * could leave you without one. From it, a tap goes back to Standard.
     * dev build 15 (WP2): written as the one chosen, through [ButtonNames.setThorStyle] (the tile, the Controller page).
     */
    fun setControllerStyle(xbox: Boolean) {
        exec("settings put system temp_abxy_layout_mode ${if (xbox) 0 else 1}; " +
            "settings put system flip_button_layout ${if (xbox) 1 else 0}; " +
            "settings put system no_create_gamepad_button_layout 0")
    }

    /** Off ↔ the lighting you had before (AYN's default if none). */
    fun toggleStickLights(ctx: Context) {
        LightSettings.init(ctx)
        val prefs = ctx.getSharedPreferences("thor_panel", Context.MODE_PRIVATE)
        val cur = LightSettings.global
        val next = if (cur.mode == LightMode.OFF) LightSettings.backFromOff(cur, prefs.getString("lights_before_off", null))
        else { prefs.edit().putString("lights_before_off", cur.toJson().toString()).apply(); cur.copy(mode = LightMode.OFF) }
        LightSettings.setGlobalProfile(next)
        StickLights.apply(ctx, next)
    }

    fun plugged(ctx: Context): Boolean = runCatching {
        val b = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (b?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }.getOrDefault(false)

    /** A system settings page, on the top screen (where there's room for it). fix round b4i: started as every other app
     *  Wayfinder starts on a screen ([MainActivity.startOtherApp]). */
    fun openSettings(ctx: Context, action: String) {
        // GitHub #153: on the screen the user sees (a TV with its own content hides display 0); two screens: the top, as before
        val d = ForegroundAppService.mainScreenNow()
        if (!MainActivity.startOtherApp(ctx, Intent(action), d)) MainActivity.startOtherApp(ctx, Intent(Settings.ACTION_WIRELESS_SETTINGS), d)
    }
}

/**
 * Screen record (the quick-settings one needs SystemUI's dialog): Android's own
 * `screenrecord`, run as root in the background — top screen, 3 minutes max, no sound.
 * Saved to the folder chosen on Screens (build 18, GitHub #98: Movies/Wayfinder, or Pictures/Screenshots with the
 * screenshots) and handed to the media scanner so galleries see it.
 */
object ScreenRecorder {
    /** Android's screenrecord stops by itself after this; 1.5-beta3 step H0: a named constant, so the help text reads it (never typed). */
    const val LIMIT_MS = 180_000L
    /** b18g (WI-6b, g2): Compose state — the quick panel's tile reads it, so it redraws when [finished] clears it. It was a plain
     *  field: stopped from the tile, the tile still said "Recording" (its redraw came before [finished], 1.2 s later), and so
     *  did a panel open when the 3 minutes ran out. */
    var recording by androidx.compose.runtime.mutableStateOf(false)
        private set
    /** b18g (WI-6b): stop() asked, the file not saved yet — a second press in that 1.2 s scans and says "Saved" only once.
     *  b18h (review): for [STOP_GUARD_MS] at most ([stoppingAt]). [finished] is posted on the service's handler, and a
     *  service destroyed in that window drops it (its onDestroy clears the handler): the recorder outlives it, and the tile
     *  stayed on "Recording" for good, every press refused. A press after that stops and saves again. */
    private var stopping = false
    private var stoppingAt = 0L
    private const val STOP_GUARD_MS = 2500L
    private var file = ""
    private var savedLabel = ""
    private var startedAt = 0L

    /** 1.5-beta3 (F20): either recording is on (the root one, or the one with sound: [SoundRecorder]); the tile and the
     *  combo read this. */
    val busy: Boolean get() = recording || SoundRecorder.active

    /** The tile's and the combo's press: stop what runs, else start. b3za (SCR-201): [byCombo] = a combo's press (the action):
     *  its start pill says the same combo stops it, not the quick panel. */
    fun toggle(byCombo: Boolean = false) { if (busy) stopAny() else { startedByCombo = byCombo; start() } }
    /** b3za (SCR-201): the recording running now was started by a combo (its pills' words). */
    @Volatile var startedByCombo = false

    /** Stop whichever recording runs (the one with sound goes through its own steps and saves itself). */
    fun stopAny() { if (SoundRecorder.active) SoundRecorder.stop(RecordStop.BUTTON) else stop() }

    /** 1.5-beta3 (F20): Screens' Sound = Game sound goes to [SoundRecorder] (Android asks first); Off (the default) is
     *  today's recording, exactly ([startRoot]). */
    fun start() {
        if (recording) return
        if (SoundRecorder.wanted()) { if (!SoundRecorder.active) SoundRecorder.press(); return }
        startRoot()
    }

    /** Today's recording: root `screenrecord`, top screen, 3 minutes, no sound. [pill]: said in place of the usual line (the
     *  recorder with sound falling back: no permission, or its encoder didn't start). */
    fun startRoot(pill: String? = null) {
        if (recording) return
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        // one of two constant folders (never a typed path: it goes into a root shell line); kept for this recording, so a
        // change while it runs can't break stop(), its pkill pattern or the scan
        val f = AppSettings.recordFolder
        val dir = "/sdcard/${f.rel}"
        file = "$dir/Wayfinder_$stamp.mp4"; savedLabel = f.label
        recording = true; startedAt = android.os.SystemClock.uptimeMillis()
        QuickSettings.exec("mkdir -p $dir; nohup screenrecord --time-limit ${LIMIT_MS / 1000} $file >/dev/null 2>&1 &")
        Overlays.pill(pill ?: if (startedByCombo) RecordWords.STARTED_COMBO else "● Recording the top screen with no sound (to add sound: ${Say.path(NavCards.SCREENSHOTS)}). Stop it from the quick panel", Overlays.panelOrigin())
        val mine = startedAt
        ForegroundAppService.later(181_000) { if (recording && !stopping && startedAt == mine) finished() }
    }

    fun stop() {
        val now = android.os.SystemClock.uptimeMillis()
        if (!recording || (stopping && now - stoppingAt < STOP_GUARD_MS)) return
        stopping = true; stoppingAt = now
        // Only OUR recording (its file name is unique) — never someone else's screenrecord.
        // "[s]creenrecord": the shell running pkill has the pattern in its own command line and
        // would match (and kill) itself; the bracket stops the regex matching its own text.
        QuickSettings.exec("pkill -INT -f '[s]creenrecord .*${file.substringAfterLast('/')}'")
        ForegroundAppService.later(1200) { finished() }
    }

    private fun finished() {
        recording = false; stopping = false
        QuickSettings.exec("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://$file")
        Overlays.pill("Saved to $savedLabel", CueOrigin.System)          // 3 minutes later: nobody pressed anything
    }
}

package app.wayfinder

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.File

/**
 * App side of the input layer. Ships `wfpad` (fx/wfpad.c, built by
 * tools/build_wfpad.sh) from the assets to the app's files, asks the root helper's [PadLayer]
 * to run it, and tells it the profile of the app that has the controller.
 *
 * On by default with a master switch; holding Home + Back 5 s turns it
 * off (and the switch with it) — handled inside wfpad, so it works even if the app hangs.
 */
object PadLayerCtl {
    private const val TAG = "ThorPadLayer"
    private const val KEY = "input_layer"
    private var prefs: SharedPreferences? = null

    /** The layer should run NOW (the mode and the app with the controller decide — [follow]). */
    @Volatile var wanted = true
        private set

    /** 1.5-beta2 (RetroArch's lost port): with Nowhere, the layer runs on after its app set to On was left for a
     *  launcher or the Hub, but plays raw (no Game controls, gyro or combo gate of that app) until an app is in front again.
     *  A copy made again is a new device to Android, and an emulator that holds the old one (RetroArch) put the Thor on player
     *  2 and ignored its D-pad until it was restarted ([LayerRules.holds]). */
    @Volatile var holding = false
        private set

    /** 1.4 (2026-09-30): where the layer runs. Build 18 (C10, VD-20 / V16): "Games you set up" (one voice — the app
     *  speaks to you; it was "Only games I set up"). Stored by [name]: the label changes nothing saved. */
    enum class Mode(val label: String) { EVERYWHERE("Everywhere"), SET_UP("Games you set up"), NOWHERE("Nowhere") }
    @Volatile var mode = Mode.EVERYWHERE
        private set
    private const val MODE_KEY = "layer_mode"
    private const val BEFORE_OFF_KEY = "layer_mode_before_off"
    /** The layer is running: our copy IS the pad. Shortcuts then read the events withheld from
     *  the game ([InputMonitor.gatedListener]) and nothing needs the [AnalogShield].
     *  b19 fix (H1a, F4): Compose state (any thread), so a screen that reads it follows it. It was a plain field: after a
     *  wfpad restart Keyboard & mouse's "Use the controller here" stayed dimmed with the layer back on (nothing redrew it). */
    private val activeState = androidx.compose.runtime.mutableStateOf(false)
    var active: Boolean
        get() = activeState.value
        private set(v) { activeState.value = v }
    @Volatile var lastStatus: String = "off"
    /** The copy's controller number from the last "on …" status (0 = unknown). */
    @Volatile var controllerNumber: Int = 0
    /** 1.4 (GitHub #39): the layer runs in compatibility mode (AYN's pad didn't restart; it keeps #1, hidden). */
    @Volatile var compatMode = false
        private set
    /** Called (any thread) when Home + Back turned the layer off. */
    @Volatile var onEmergencyOff: (() -> Unit)? = null
    /** The helper gave up on the layer by itself (it keeps failing): tell the user, don't just
     *  leave them without the layer's features. It retries at the next helper start. */
    @Volatile var onLayerFailed: ((String) -> Unit)? = null
    /** Why the layer last gave up ("" = it didn't), for Help & status (GitHub #39). */
    @Volatile var failReason: String = ""
    @Volatile private var profile = ""
    /** 1.5-beta3 D-10 review: the profile last given to wfpad ([setProfile]), read by ButtonEngine (the combos' hold:
     *  [ChordHoldRules.gameKeeps]). */
    val currentProfile: String get() = profile
    /** The face-button layout forced for the current app: 'n' (as printed), 'x' (Xbox), or
     *  null = AYN's own setting. Keys from the copy are read through it ([ButtonEngine]). */
    @Volatile var layoutOverride: Char? = null
        private set

    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("thor_settings", Context.MODE_PRIVATE)
        prefs = p
        // 1.4: the old on / off switch becomes Everywhere / Nowhere; an update keeps Everywhere; a new install starts
        // with "Only games I set up" (the Thor's own controller everywhere else)
        mode = when {
            p.contains(MODE_KEY) -> runCatching { Mode.valueOf(p.getString(MODE_KEY, null)!!) }.getOrDefault(Mode.EVERYWHERE)
            p.contains(KEY) -> if (p.getBoolean(KEY, true)) Mode.EVERYWHERE else Mode.NOWHERE
            AppSettings.isUpdate(ctx) -> Mode.EVERYWHERE
            else -> Mode.SET_UP
        }
        p.edit().putString(MODE_KEY, mode.name).apply()
        wanted = mode == Mode.EVERYWHERE    // Only games I set up: off until such an app has the controller
    }

    fun setMode(ctx: Context, m: Mode) {
        init(ctx)
        appliedOwn = true   // 1.5.1 (review): before wanted is written, so a kept "on" read meanwhile is not adopted over it
        // 1.4: turned off → remember what it was, for "Turn on" (the Features switch, Help & status, the tour)
        if (m == Mode.NOWHERE && mode != Mode.NOWHERE) prefs?.edit()?.putString(BEFORE_OFF_KEY, mode.name)?.apply()
        mode = m
        prefs?.edit()?.putString(MODE_KEY, m.name)?.apply()
        // 1.5-beta2 (big test t3, F8): Nowhere picked away from the app set to On (the Hub, a launcher): off now
        wanted = LayerRules.keep(m, need(lastApp) ?: (m == Mode.EVERYWHERE), leftApp); holding = false
        apply(ctx)
    }

    /** 1.5-beta2 (big test t3, F8): some app is set to "Game controls in this app: On" — with Nowhere it still gets them there
     *  (the Controller page's card says so, never "Off"). */
    fun appsOwnOn(): Boolean = AppConfigStore.configured().any { AppConfigStore.get(it).layer == true }

    /** This app has Game controls of its own (buttons, gyro, macros, face buttons) — or one of its games has. */
    fun isSetUp(pkg: String): Boolean {
        fun r(x: PadRemap?) = x != null && !x.isEmpty
        val c = AppConfigStore.get(pkg)
        return c.face != null || r(c.remap) || GameProfiles.forApp(pkg).any { (_, g) -> g.face != null || r(g.remap) }
    }

    /** What [pkg] wants: true on, false off, null = it doesn't mind (the layer stays as it is). [neutral]: a launcher,
     *  Wayfinder itself or nothing — never flips "Only games I set up" (a hop through them on the way). */
    fun need(pkg: String?, neutral: Boolean = pkg == null, overlay: Boolean = false): Boolean? {
        pkg?.let { AppConfigStore.get(it).layer }?.let { return it }
        // Wayfinder's own pages (Game controls over a game), system overlays: never a reason to flip it (any mode)
        if (overlay) return null
        return when (mode) {
            Mode.EVERYWHERE -> true
            Mode.NOWHERE -> false
            // 1.4 (review): any other app turns it off again — the Thor's own controller everywhere else
            Mode.SET_UP -> if (pkg != null && isSetUp(pkg)) true else if (neutral) null else false
        }
    }

    /** The layer runs for [pkg] (for the pages: "these changes do nothing"). */
    fun runsFor(pkg: String?): Boolean = need(pkg) ?: wanted

    @Volatile private var lastApp: String? = null
    @Volatile private var candidate: Boolean? = null
    @Volatile private var candidateSince = 0L
    /** 1.5-beta2 (big test t3, F8): the controller left its app for a launcher or a Wayfinder page that isn't Game controls
     *  ([follow]'s [left]: the service's last tick). */
    @Volatile private var leftApp = false
    /** 1.5-beta2 (review of F8): the service's ticks in a row that said [leftApp] ([LayerRules.leaving]). */
    @Volatile private var leftTicks = 0

    /** The app with the controller now (the service's tick, twice a second): the layer starts / stops for it once
     *  it has stayed 1.5 s — a swap, Recents or a launcher on the way never flips it. Each flip changes the
     *  controller for a moment (on ≈ 0.6 s, off ≈ 1.6 s, measured 2026-09-30).
     *  1.5-beta2 (big test t3, F8): [left] = the controller left its app (a launcher, or a Wayfinder page
     *  that isn't Game controls). With Nowhere, Game controls run only for an app set to On and stop at once when it is left:
     *  they ran on over Cocoon and the Hub until another app had been in front 1.5 s. */
    fun follow(ctx: Context, pkg: String?, neutral: Boolean = pkg == null, overlay: Boolean = false, left: Boolean = false) {
        if (pkg != null && !neutral && !overlay) lastApp = pkg
        leftApp = left
        // 1.5-beta4 (item 8): Mouse mode on: the layer runs, never held raw, whatever the mode says ([mouseMode])
        if (MouseMode.on) { leftTicks = 0; holding = false; candidate = null; if (!wanted) { wanted = true; apply(ctx) }; return }
        leftTicks = if (left) (leftTicks + 1).coerceAtMost(LayerRules.LEFT_TICKS) else 0
        val want = need(pkg, neutral, overlay)
        // 1.5-beta2 (review of F8): left on two ticks in a row (a tick read during a moment on the way), and not for an app in
        // front that is set to On itself (a frontend). 1.5-beta2: no longer stopped there, held: the same copy plays
        // raw over the launcher or the Hub, and the app's Game controls are back when it is (no new device for its emulator)
        val held = LayerRules.holds(mode, wanted, LayerRules.leaving(leftTicks, want))
        if (held != holding) Log.w(TAG, "input layer ${if (held) "held raw" else "back to its app"} (${mode.name})")   // no app names
        holding = held
        if (held) { candidate = null; return }
        // 1.5.1 (review): where it heads, pure ([KeptCopyRules.toward]); nothing to change: no flip pending
        val to = KeptCopyRules.toward(want, wanted, held) ?: run { candidate = null; return }
        val now = android.os.SystemClock.uptimeMillis()
        if (candidate != to) { candidate = to; candidateSince = now; return }
        if (now - candidateSince < 1500) return
        candidate = null
        wanted = to
        Log.w(TAG, "input layer ${if (to) "on" else "off"} (${mode.name})")   // no app names in the log
        apply(ctx)
    }

    /** 1.5-beta4 (item 8, H9): what the layer was before Mouse mode asked for it (null: Mouse mode is off). */
    @Volatile private var beforeMouse: Boolean? = null
    /** 1.5-beta4 (item 8): Mouse mode [on] needs the layer wherever "Where Game controls work" says (Everywhere, Games you set
     *  up, Nowhere): on at once, no 1.5 s settle, never held raw over a launcher or the Hub ([follow]). Off ([end]): what the
     *  mode wants for the last app when [end] says so ([MouseModeRules.layerAfter]); the tick's [follow] then goes on. */
    fun mouseMode(ctx: Context, on: Boolean, end: MouseModeRules.End = MouseModeRules.End.TURNED_OFF) {
        init(ctx)
        candidate = null
        if (on) {
            appliedOwn = true   // 1.5.1 (review): before wanted is read or written (no adopt in between)
            if (beforeMouse == null) beforeMouse = wanted
            holding = false; leftTicks = 0
            if (!wanted) { wanted = true; apply(ctx) }
            return
        }
        // review of Batch 3: what the mode wants for the app the controller was last on (a set-up game reached in Mouse mode
        // keeps its copy), as [resumeAfterOff] re-derives it, not the snapshot of when Mouse mode was turned on
        val w = MouseModeRules.layerAfter(beforeMouse, wanted, end, need(lastApp), leftNowhere = mode == Mode.NOWHERE && leftApp)
        beforeMouse = null
        if (w != wanted) { wanted = w; Log.w(TAG, "input layer ${if (w) "on" else "off"} (Mouse mode ended)"); apply(ctx) }
    }

    /** Right away for [pkg] (its layer setting or its Game controls just changed on a page) — if it's the app
     *  the controller was last on (Game controls over the game); any other app waits until it's in front. */
    fun nowFor(ctx: Context, pkg: String) {
        if (pkg != lastApp) return
        // 1.5-beta2 (big test t3, F8): set to On from the Hub with Nowhere: it starts when that app has the controller again
        if (holding) return   // 1.5-beta2: held over a launcher or the Hub: settled when that app has the controller again
        val want = need(pkg)?.let { LayerRules.keep(mode, it, leftApp) } ?: return
        if (want != wanted) { wanted = want; candidate = null; apply(ctx) }
    }

    /** Per app: true on, false off, null automatic — applied at once. */
    fun setForApp(ctx: Context, pkg: String, on: Boolean?) {
        AppConfigStore.update(pkg) { it.copy(layer = on) }
        nowFor(ctx, pkg)
    }

    /** The binary checked in this process (it only changes with an app update = a new process). */
    @Volatile private var binaryChecked: String? = null
    private fun binary(ctx: Context): String? = binaryChecked?.takeIf { File(it).canExecute() } ?: binaryCheck(ctx)?.also { binaryChecked = it }
    private fun binaryCheck(ctx: Context): String? = runCatching {
        val f = File(ctx.filesDir, "wfpad")
        val bytes = ctx.assets.open("fx/wfpad").use { it.readBytes() }
        if (!f.exists() || !f.readBytes().contentEquals(bytes)) f.writeBytes(bytes)
        // Owner only (0700): the helper runs it as root and checks nobody else can write it.
        f.setReadable(false, false); f.setWritable(false, false); f.setExecutable(false, false)
        f.setReadable(true, true); f.setWritable(true, true); f.setExecutable(true, true)
        // 1.3.2 (GitHub #39): make sure it really is 0700 (the helper refuses anything else)
        runCatching {
            val mode = android.system.Os.stat(f.absolutePath).st_mode and "7777".toInt(8)
            if (mode != "700".toInt(8)) { Log.w(TAG, "wfpad mode ${Integer.toOctalString(mode)} → 0700"); android.system.Os.chmod(f.absolutePath, "700".toInt(8)) }
        }
        f.absolutePath
    }.onFailure { Log.w(TAG, "binary: $it") }.getOrNull()

    /** The old master switch: on = Everywhere, off = Nowhere. */
    fun set(ctx: Context, on: Boolean) {
        // 1.4: "Turn on" / "try again" keeps the chosen mode (Only games I set up stays); from Nowhere → Everywhere
        init(ctx)
        if (on && mode != Mode.NOWHERE) { apply(ctx); return }
        val before = prefs?.getString(BEFORE_OFF_KEY, null)?.let { runCatching { Mode.valueOf(it) }.getOrNull() }
        setMode(ctx, if (on) (before?.takeIf { it != Mode.NOWHERE } ?: Mode.EVERYWHERE) else Mode.NOWHERE)
    }

    /** (Re)send the wanted state — also called when the helper (re)connects. */
    fun apply(ctx: Context) {
        init(ctx)
        appliedOwn = true   // 1.5.1 (review): this process said what it wants (setMode, follow's flips, Mouse mode come here)
        if (wanted) binary(ctx)?.let {
            InputMonitor.send("G name ${if (ExtPadsCtl.thorNamed(ctx)) 1 else 0}")   // before "G on": one start
            InputMonitor.send("G on")   // the helper finds the binary itself
            // 1.5.1 (ram-b): not an empty map before this process read the app in front ([MapRules.sendAtApply]): a helper that
            // kept the controller through Wayfinder's restart would lose the game's controls until the next tick
            if (MapRules.sendAtApply(profile, profileKnown)) InputMonitor.send("G map $profile")
            GyroEngine.resync()
        } else InputMonitor.send("G off")
    }

    /** Build 18 (GitHub #83): "Turn Wayfinder off" — the layer stops now (AYN's own controller comes back, no copy left)
     *  and the mode is kept: the next service's [follow] turns it on again once an app that wants it has the controller. */
    fun pauseForOff(ctx: Context) {
        init(ctx)
        appliedOwn = true   // 1.5.1 (review): first, before wanted is written
        wanted = false; holding = false; candidate = null; pausedForOff = true
        InputMonitor.send("G off")
        Log.w(TAG, "input layer off (Wayfinder turned off)")
    }
    @Volatile private var pausedForOff = false
    /** b3za (O-Y5): the layer is paused by "Turn off" ([pauseForOff]); the service stops about 1.5 s later. Help's subtitle
     *  counts this as fine, so it turns with the service row, not before it. */
    val offPaused: Boolean get() = pausedForOff

    /** Build 18 (review): Wayfinder on again in the same process after [pauseForOff] (or its turning off refused): the layer
     *  wants what the mode and the last app say, as [setMode] does — over Wayfinder's own pages [follow] leaves it as it is,
     *  and the Hub said "Off — game controls paused". [send]: tell the helper now (else its connect does). */
    fun resumeAfterOff(ctx: Context, send: Boolean = false) {
        if (!pausedForOff) return
        init(ctx)
        pausedForOff = false
        wanted = LayerRules.keep(mode, need(lastApp) ?: (mode == Mode.EVERYWHERE), leftApp); holding = false; candidate = null   // 1.5-beta2 (F8)
        if (send) apply(ctx)
    }

    /** b19 (H1a): Keyboard & mouse holds the controller ([on]) or gives it back: wfpad's gate held by the app ("G h", fx/wfpad.c
     *  "h"), renewed every 2 s by its holder ([app.wayfinder.deck.DeckHold]); wfpad gives it back by itself after 6 s without a
     *  renewal. A hold only while the layer runs. 1.5-beta3 step M (F5): [by] = who holds it, Keyboard & mouse or the AYN
     *  button held ([AynGate]); one wfpad hold for both, so a give-back goes out only when nobody holds it any more
     *  ([HoldRules.line]; Keyboard & mouse alone: every give-back goes out, as before). */
    fun hold(on: Boolean, by: Holder = Holder.DECK) {
        val line = synchronized(holders) { HoldRules.line(holders, on, by, active) } ?: return
        InputMonitor.send(line)
    }
    /** 1.5-beta3 step M (F5): who holds the controller through wfpad's one hold. */
    enum class Holder { DECK, AYN }
    private val holders: MutableSet<Holder> = java.util.EnumSet.noneOf(Holder::class.java)
    /** b19 (H1a): a wfpad started or stopped ([app.wayfinder.deck.DeckHoldRules.layerReset]): a hold went with the one that had
     *  it (a new one starts with none). Any thread. */
    @Volatile var onHoldGone: (() -> Unit)? = null

    /** 1.5.1 (ram-b): this process has read the app in front once ([setProfile]). */
    @Volatile private var profileKnown = false

    /** 1.5.1 (review): this process has sent a layer state of its own ([apply], [pauseForOff]) or wfpad stopped it
     *  (emergency-off). Until then an "on" status is a copy kept by the helper through Wayfinder's restart ([KeptCopyRules]). */
    @Volatile private var appliedOwn = false
    /** 1.5.1 (review): [appliedOwn], read only. The helper's connect sends this process's state again when it has one: a
     *  "G off" lost while no helper was connected would leave the kept copy playing. A new process (false) sends nothing. */
    val ownState: Boolean get() = appliedOwn

    /** The next [setProfile] is sent even if unchanged (1.3). */
    @Volatile private var forceNext = false
    fun forgetProfile() { forceNext = true }

    /** The profile of the app that has the controller (tokens of fx/wfmap.h `wf_parse`;
     *  "" = no change to the pad). Sent only when it changes. */
    fun setProfile(spec: String): Boolean {
        // 1.5.1 (ram-b): the first one of this process always goes ([MapRules]), an empty one too
        val first = !profileKnown; profileKnown = true
        if (spec == profile && !forceNext && !first) return false
        forceNext = false
        profile = spec
        layoutOverride = FaceRules.layoutOf(spec)                // dev build 15 (WP2): the one parser (the helper's too)
        if (wanted) InputMonitor.send("G map $spec")
        if (BuildConfig.DEBUG) Log.d(TAG, "profile: $spec")
        return true
    }

    fun onStatus(line: String) {
        lastStatus = line
        Log.i(TAG, line)
        // b19 (H1a); 1.5-beta3 step M (F5): a new wfpad starts with no hold, whoever held the last one
        if (app.wayfinder.deck.DeckHoldRules.layerReset(line)) { synchronized(holders) { holders.clear() }; onHoldGone?.invoke() }
        when {
            line.startsWith("on ") -> {
                active = true; failReason = ""
                controllerNumber = Regex("controller #(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                compatMode = line.contains("compatibility mode")
                // 1.5.1 (review): a copy the helper kept through Wayfinder's restart (ram-b) is adopted as running, so the tick's
                // follow() turns it off for an app that doesn't want it (or holds it raw with Nowhere) and setProfile() sends the
                // app in front's map. Left at "not wanted", it played the last game's swaps and turbo in every app.
                if (KeptCopyRules.adopt(line, appliedOwn, wanted, pausedForOff)) { wanted = true; candidate = null }
            }
            line == "emergency-off" -> {
                // 1.5-beta4 (item 8): Mouse mode ends with it, before a tick could ask for the layer again (the service lets go
                // of the pointer in [onEmergencyOff])
                MouseMode.dropForEmergency(); beforeMouse = null
                if (mode != Mode.NOWHERE) prefs?.edit()?.putString(BEFORE_OFF_KEY, mode.name)?.apply()
                active = false; wanted = false; holding = false; mode = Mode.NOWHERE; appliedOwn = true   // 1.5.1 (review): never adopted after
                prefs?.edit()?.putString(MODE_KEY, Mode.NOWHERE.name)?.apply()
                onEmergencyOff?.invoke()
            }
            line.startsWith("error") && (line.endsWith("layer off") || line.contains("not-trusted")) -> {
                active = false
                failReason = line.removePrefix("error ").removeSuffix(" — layer off")
                onLayerFailed?.invoke(failReason)
            }
            line == "off" || line.startsWith("stopped") || line.startsWith("error") -> active = false
        }
    }
}

/**
 * 1.5-beta3 step M (F5): wfpad's one hold ("h", fx/wfmap.h wf_hold) shared by its holders, Keyboard & mouse and the AYN button
 * held ([AynGate]). Pure (AynGateTest).
 */
internal object HoldRules {
    /** The line for [by] asking for the hold ([on]) or giving it back, [holders] updated: a hold only while the layer runs
     *  ([active]; null = nothing sent, nothing kept), each ask sent (a renewal too); a give-back only once nobody holds it.
     *  Keyboard & mouse alone: exactly b19's lines. */
    fun line(holders: MutableSet<PadLayerCtl.Holder>, on: Boolean, by: PadLayerCtl.Holder, active: Boolean): String? {
        if (on) { if (!active) return null; holders += by; return "G h 1" }
        holders -= by
        return if (holders.isEmpty()) "G h 0" else null
    }
}

/**
 * 1.5-beta2 (big test t3, F8): "Where Game controls work: Nowhere" and an app set to "Game controls in this
 * app: On". That app's setting wins while it has the controller; leaving it (a launcher, or a Wayfinder page that isn't Game
 * controls) stops them at once. Before, they ran on over Cocoon and the Hub (the card said Off) until another app had been
 * in front 1.5 s. Everywhere and Games you set up are as before (a hop through a launcher never flips them). Pure
 * (NowhereLeaveTest).
 */
internal object LayerRules {
    /** 1.5-beta2 (RetroArch's lost port; was "stopsNow"): running ([on]) with Nowhere while the controller [left] its
     *  app: held, the same copy playing raw ([PadLayerCtl.holding]), instead of stopped. Stopping made a new copy at the
     *  return, a new device to Android, and RetroArch kept player 1 on the old one. */
    fun holds(mode: PadLayerCtl.Mode, on: Boolean, left: Boolean): Boolean = on && mode == PadLayerCtl.Mode.NOWHERE && left

    /** The layer for an app's answer [want] (its own setting, else the mode's) with [mode], the controller having [left] that
     *  app or not: off with Nowhere once it is left, else [want]. */
    fun keep(mode: PadLayerCtl.Mode, want: Boolean, left: Boolean): Boolean = want && !(mode == PadLayerCtl.Mode.NOWHERE && left)

    /** The service's "left its app": a launcher has the controller ([launcher]), or Wayfinder's own window does ([wayfinder])
     *  without Game controls open over the game ([controlsOpen]: the page about that app, not leaving it). */
    fun left(launcher: Boolean, wayfinder: Boolean, controlsOpen: Boolean): Boolean = launcher || (wayfinder && !controlsOpen)

    /** 1.5-beta2 (review of F8): the ticks in a row that must say [left] before the layer stops (2 = about 0.5 s, still at
     *  once for a hand): one tick can land on a moment on the way (Wayfinder's helper window during a move, Recents before
     *  its event). */
    const val LEFT_TICKS = 2

    /** 1.5-beta2 (review of F8): the service's ticks say "left" [ticks] times in a row and the app in front doesn't want Game
     *  controls itself ([want], [PadLayerCtl.need]: true = set to On, a frontend that is also a launcher). */
    fun leaving(ticks: Int, want: Boolean?): Boolean = ticks >= LEFT_TICKS && want != true

    /** 1.5-beta2 (review of F8): the service's "left" at a tick: [left] unless a move (swap / send) or Recents is on the
     *  way ([passing]): Recents is the launcher's and Wayfinder's helper window is on top during a move, neither leaves. */
    fun leftNow(passing: Boolean, launcher: Boolean, wayfinder: Boolean, controlsOpen: Boolean): Boolean =
        !passing && left(launcher, wayfinder, controlsOpen)
}

/** 1.5.1 (ram-b): the profile line at [PadLayerCtl.apply]. A new Wayfinder process knows no profile yet (""), and a root helper
 *  that kept the controller through its restart (HelperGraceRules) still plays the game's: an empty "G map" then would drop the
 *  game's controls until the next tick. Sent only once the app in front was read ([known]) or when it is not empty. A fresh
 *  helper starts with no profile anyway. Pure (HelperGraceRulesTest). */
internal object MapRules {
    fun sendAtApply(profile: String, known: Boolean): Boolean = known || profile.isNotEmpty()
}

/** 1.5.1 (review, ram-b): a new Wayfinder process starts with the layer "not wanted" under Games you set up or Nowhere, and
 *  the helper connect only applies a wanted layer. A helper that kept wfpad through the restart then reports "on" with the
 *  last game's map, and follow() never turned it off (the app's "off" equalled "not wanted"). Not torn down at the connect
 *  either: back in that same game the kept copy is the point of ram-b. Pure (PadLayerKeptCopyTest). */
internal object KeptCopyRules {
    /** Adopt the [status] "on ..." as running: this process sent no state of its own yet ([applied]), doesn't want the layer
     *  ([wanted]) and isn't paused by "Turn off" ([pausedForOff]). */
    fun adopt(status: String, applied: Boolean, wanted: Boolean, pausedForOff: Boolean): Boolean =
        status.startsWith("on ") && !applied && !wanted && !pausedForOff

    /** Where [PadLayerCtl.follow] heads (after its 1.5 s): the app's answer [want] when it differs from [wanted] and the copy
     *  isn't held raw ([held]); null = stays as it is. */
    fun toward(want: Boolean?, wanted: Boolean, held: Boolean): Boolean? = if (held || want == null || want == wanted) null else want
}

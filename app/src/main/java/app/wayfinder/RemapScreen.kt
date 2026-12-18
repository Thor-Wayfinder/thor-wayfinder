package app.wayfinder

import android.util.Log
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import app.wayfinder.ui.Icon
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import app.wayfinder.ui.CapsText
import app.wayfinder.ui.NameText
import app.wayfinder.ui.WordSense
import app.wayfinder.ui.tr
import app.wayfinder.ui.TypingNow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.wayfinder.ui.AuroraSpan
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.OpenModal
import app.wayfinder.ui.GlyphText
import app.wayfinder.ui.LocalHeaderPreview
import app.wayfinder.ui.LocalPadLook
import app.wayfinder.ui.appendButton
import app.wayfinder.ui.currentLook
import app.wayfinder.ui.rememberButtonInline
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassScreen
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.BackLayer
import app.wayfinder.ui.GlassSheet
import app.wayfinder.ui.rememberBackPress
import app.wayfinder.ui.requestAfterLayout
import app.wayfinder.ui.arrivalTo
import app.wayfinder.ui.ReturnFocus
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.BackPill
import app.wayfinder.ui.BackPillDefaults
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.Caption
import app.wayfinder.ui.ConfirmButton
import app.wayfinder.ui.EmptyState
import app.wayfinder.ui.FieldLabel
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlassButtonDefaults
import app.wayfinder.ui.GlassListRow
import app.wayfinder.ui.GlassNotice
import app.wayfinder.ui.GlassOption
import app.wayfinder.ui.GlassSwitchRow
import app.wayfinder.ui.KeyHint
import app.wayfinder.ui.ModalHeader
import app.wayfinder.ui.NoticeKind
import app.wayfinder.ui.Radii
import app.wayfinder.ui.RowEnd
import app.wayfinder.ui.SectionHeader
import app.wayfinder.ui.Stepper
import app.wayfinder.ui.keyHintWide
import app.wayfinder.ui.modalDim
import app.wayfinder.ui.modalSurface
import app.wayfinder.ui.rememberConfirmState
import app.wayfinder.ui.HelpAsk
import app.wayfinder.ui.HoldButton
import app.wayfinder.ui.HeaderStyle
import app.wayfinder.ui.LocalEntryFocus
import app.wayfinder.ui.LocalHeaderStyle
import app.wayfinder.ui.LocalHelpHost
import app.wayfinder.ui.ResetHold
import app.wayfinder.ui.helpKey
import app.wayfinder.ui.rememberResetHold
import app.wayfinder.ui.recess
import app.wayfinder.ui.selectedFill
import app.wayfinder.ui.scrollFade
import app.wayfinder.ui.TIGHT_PAD_DP
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Input layer, phase 2b — "Buttons for <app>". dev build 16 (WP6): Game controls — ONE
 * page for every controller: the same header, controller tabs, status chip, drawing,
 * legend and More on every tab; only whose drawing, names and controls change.
 * ONE thing to navigate: the controller of the tab, centred (dev build 16, WP5: any controller's
 * drawing — PadArt.kt / PadArtCanvas.kt). The D-pad moves between controls (or
 * touch one); A opens that control's popup: what it becomes — Controller (it listens for the
 * button you press), Keyboard, Mouse, Actions — and what it does when held (normal, turbo,
 * toggle). L1 / R1 switch the popup's tabs, B closes; on the drawing L1 / R1 the controller. 1.5-beta3 b3zb (2026-11-29):
 * Y opens help everywhere, X held for GameKeys.RESET_HOLD_MS resets (a ring fills, haptics), a short X switches nothing. Everything applies only while the app has the controller.
 * Critic round 2 applied (one focus style, tabs look like tabs, "when held" at the bottom,
 * an inspector in the drawing's empty screen, hints hidden while listening).
 */

/** 1.5-beta3 step G (phase 1, PanelSlot): [wide] = shown over the drawing on the top screen (rows of many choices), the
 *  others beside it ([PanelSlotRules.host]). The names are the debug log's (`popup=BIND`). */
private enum class Popup(val wide: Boolean = false) { BIND, DPAD, GYRO, PADGYRO, CHANGES, PRESETS(true), CHORDS(true), APPS, PERF(true), MORE(true), PART, OWN }

/** 1.5-beta3 b3zb: the open popup as Game controls' keys see it ([GameKeys.Panel]: what X held resets, which sheet Y opens). */
private fun Popup?.panel(): GameKeys.Panel = when (this) {
    null -> GameKeys.Panel.NONE
    Popup.BIND -> GameKeys.Panel.BUTTON
    Popup.DPAD -> GameKeys.Panel.DPAD
    Popup.GYRO -> GameKeys.Panel.GYRO
    Popup.PADGYRO -> GameKeys.Panel.MOTION
    Popup.PART -> GameKeys.Panel.PART
    Popup.CHANGES -> GameKeys.Panel.CHANGES
    Popup.MORE -> GameKeys.Panel.SETTINGS
    Popup.PERF -> GameKeys.Panel.PERF
    Popup.PRESETS -> GameKeys.Panel.PRESETS
    Popup.CHORDS -> GameKeys.Panel.CHORDS
    Popup.APPS -> GameKeys.Panel.WHICH
    Popup.OWN -> GameKeys.Panel.OWN
}

/** Short words for tags and chips, in the Thor's names (dev build 16, WP5: [short] with a look — FaceStyles.kt). */
internal fun RemapTarget.short(): String = short(ButtonNames.thorLook)

/** dev build 16 (WP6): how much of the header fits — measured, not a fixed width (critique §5). Each step leaves out the
 *  least needed: the app icon, then Back's words (its arrow and glyph stay), then Performance (into Game settings, with
 *  narrower face pills) — the bottom screen; build 18 round 2 (MORE-12): last, Game settings' words (its gear stays, the
 *  words its description), as the bar's "App settings" does. */
private enum class HeaderFit { FULL, NO_ICON, NO_BACK_WORDS, COMPACT, SETTINGS_ICON }

/** Build 18 round 2 (MORE-12): the header button's name — the popup's title and every path to it say the same
 *  (NavCards' section; "More" was the Hub page's name too). */
private val GAME_SETTINGS: String get() = NavCards.GC_PLAYER1.section!!

/** Game controls on a screen of its own — dev build 17 (WP11): a controller's every-game editor (its page's "Edit its own
 *  controls"); a game's or an app's page is [GamePage], Game controls its first section. */
@Composable
fun RemapScreen(myDisplayId: Int, pkg: String, onBack: () -> Unit, inGame: Boolean = false,
                onSwitchApp: (String) -> Unit = {}, onAllApps: () -> Unit = {},
                /** dev build 16 (WP6): the controller that opened the page (the intent's pad=) — its tab, kept for the session */
                openedBy: String? = null,
                /** where Back goes when it isn't the game or Games ("Back to DualSense": a controller's every-game editor) */
                backTo: String? = null) {
    GlassScreen(span = if (myDisplayId == 0) AuroraSpan.TOP else AuroraSpan.BOTTOM) {
        GameControls(myDisplayId, pkg, onBack, inGame, onSwitchApp, onAllApps, openedBy, backTo)
    }
}

/**
 * Game controls — dev build 17 (WP11): the page's body, apart from its screen: [RemapScreen] puts it on one, [GamePage] makes
 * it the first section of a game's page. [initialFocus]: the drawing takes the controller when the page opens (a game's
 * page opening on its app settings: no); [onPopupOpen]: a popup opens / closes (the page scrolls up and holds still);
 * [toApp]: a button to the app's settings below (null: none — a controller's every-game editor); [openPage]: a Hub page
 * from a popup (Performance's Stick lights; null in a game — it says where instead: K13). Build 18 (GC12, T18-02 / gd-D27):
 * [perfAsk] bumped = open Performance (the app settings' "Performance and screen" and in-game "Stick lights" rows); review
 * (GC12): [perfBack] gives the focus back to the row that asked when it closes (false: it's gone — the drawing). Device pass
 * (P1-3): [returnTo] = the row the page comes back to ([app.wayfinder.ui.ReturnFocus]) — one of the header's popup openers
 * ([GameTabRules.Opener]: Which game? › All apps › Back) has the focus, not the drawing.
 */
@Composable
internal fun GameControls(myDisplayId: Int, pkg: String, onBack: () -> Unit, inGame: Boolean = false,
                          onSwitchApp: (String) -> Unit = {}, onAllApps: () -> Unit = {}, openedBy: String? = null,
                          backTo: String? = null, initialFocus: Boolean = true, onPopupOpen: (Boolean) -> Unit = {},
                          toApp: (() -> Unit)? = null, openPage: ((String) -> Unit)? = null, perfAsk: Int = 0,
                          perfBack: (suspend () -> Boolean)? = null, returnTo: String? = null,
                          toAppLights: Boolean = false, perfAtLights: Boolean = false) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    PadProfiles.init(ctx); ButtonNames.init(ctx)
    // D-7: the touch-spot picker never outlives the page (it ate the next tap on the game)
    DisposableEffect(Unit) { onDispose { TouchTaps.pageGone() } }
    val v = AppConfigStore.version.intValue + PadProfiles.version.intValue + ExtPadsCtl.version.intValue
    // pkg = an app, or a game profile (`<pkg>#<game>`, GameProfiles) — or one controller's own controls there
    // (`<that>@<controller>`): that controller's tab alone. dev build 16 (WP6): its page's "Edit its own controls" opens
    // `*@<controller>`, its every-game editor
    val fixedPad = if (PadProfiles.isPad(pkg)) PadProfiles.padOf(pkg).takeIf { GameTabRules.padKeyOk(it) } else null
    val baseKey = if (PadProfiles.isPad(pkg)) PadProfiles.baseOf(pkg) else pkg
    val everyEditor = baseKey == PadProfiles.EVERY
    if (everyEditor && fixedPad == null) { LaunchedEffect(Unit) { onBack() }; return }   // "*" is no app
    val appPkg = GameProfiles.pkgOf(baseKey)
    // b3z (O-Y1): a game profile Changes just left plain (removed, kept for the page) is still this page's game: the header kept
    // its name and "this game only" (it read "<app> · all its games" while the next change still went to the game)
    val game = remember(v, baseKey) { GameProfiles.forPage(baseKey) }
    // dev build 16 (WP6): the controllers' tabs and the one shown. The controller wanted is kept for the session — not keyed
    // on the page: a late game detection or the title switcher keeps the tab — and changed only by the user (L1 / R1, the
    // tab row). One that left shows the Thor's tab, and comes back to its own if it reconnects (unless the user acted there)
    var tabWant by rememberSaveable { mutableStateOf(fixedPad ?: openedBy?.takeIf { GameTabRules.padKeyOk(it) }) }
    val tabs = ControlsRouter(fixedPad, v)
    val shown = GameTabRules.shown(tabs.map { it.key }, tabWant)
    val tab = tabs.firstOrNull { it.key == shown } ?: tabs.first()
    val padKey = tab.key
    // callbacks (captures, popups) outlive a recomposition: what they edit is read NOW
    val padNow by rememberUpdatedState(padKey)
    val baseNow by rememberUpdatedState(baseKey)
    // the drawing and names of the shown tab's controller (dev build 16, WP5); its motion pill and own parts (WP6)
    val tabArt = rememberTabArt(padKey, padGyro = padKey != null && PadControls.hasGyro(padKey), parts = true)
    val art = tabArt.art
    val look = tabArt.look
    // what the shown tab plays and draws: the Thor's tab the page itself; a controller's tab [PadControls.tab] — the
    // engine's very answer (its own, else a copy of what it uses: the Thor's controls dimmed, or plain)
    val padTab = remember(v, baseKey, padKey) { padKey?.let { PadControls.tab(ctx, baseKey, it) } }
    val cfg = remember(v, baseKey, padKey) { padTab?.shown ?: Profiles.get(baseKey) }
    val remap = cfg.remap ?: PadRemap()
    val borrowed = padTab?.source == PadSource.Thor
    // the own entry a first change (or "Make its own") made in this session, and from what: the chip says "made from …"
    var madeHere by remember { mutableStateOf<Pair<String, PadSource>?>(null) }
    val app by produceState<AppEntry?>(null, appPkg) {
        value = withContext(Dispatchers.IO) { runCatching {
            val pm = ctx.packageManager; val ai = pm.getApplicationInfo(appPkg, 0)
            AppEntry(pkg, pm.getApplicationLabel(ai).toString(),
                runCatching { pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap() }.getOrNull(), GameApps.isGame(ai, appPkg))
        }.getOrNull() }
    }
    val appLabel = if (everyEditor) "every game" else app?.label ?: appPkg
    val label = game?.title ?: appLabel
    // build 18 (GC6, T18-01): Game controls in this app as the page says it — a game not set up yet in "Games you set up" is
    // PENDING (its first change starts them), never "off" in red; a controller's every-game editor has no app
    val layerState = if (everyEditor) LayerState.ON
        else GameTabRules.layer(PadLayerCtl.mode, AppConfigStore.get(appPkg).layer, PadLayerCtl.isSetUp(appPkg))
    // Share = a file with this profile's controller mapping (never its Wayfinder actions), in Download/Wayfinder — see
    // ProfileShare. A controller's tab shares its own controls (none of its own: nothing to share)
    val shareKey = if (padKey == null) baseKey else padTab?.editKey
    // dev build 16 review (WP6-3): the key chosen when the sheet opened — the tab changing under it (the controller left)
    // re-pointed it to the Thor's controls; the sheet also closes with the tab (below)
    var sharingKey by remember { mutableStateOf<String?>(null) }
    val sharing = sharingKey != null
    sharingKey?.let { sk -> ShareChoice(label, onSave = {
        sharingKey = null
        val f = ProfileShare.export(ctx, sk)
        val saved = f != null && ProfileShare.save(ctx, f.first, f.second)
        Overlays.pill(if (saved && f != null) "Saved in Download / Wayfinder: ${f.first}"
            else "The file couldn't be saved", CueOrigin.Window(myDisplayId), done = saved)
    }, onSend = {
        sharingKey = null
        val f = ProfileShare.export(ctx, sk)
        val title = "Send these controls"     // 1.5.1 (D#128): its own line, so the template has it (ProfileShare.send looks it up)
        if (f == null || !ProfileShare.send(ctx, f.first, f.second, title)) Overlays.pill("Couldn't open the share menu", CueOrigin.Window(myDisplayId))
    }) { sharingKey = null } }
    // critique m4: once the user acts on the tab shown (an edit, a popup, a pill), it is the one wanted — a controller
    // reconnecting doesn't pull the page away from it
    fun claim() { if (fixedPad == null && tabWant != padNow) tabWant = padNow }
    /** The own entry in force for [pad] here (its own at the page's level, its app's or every game's), null = none. */
    fun editKey(pad: String) = (PadControls.resolve(ctx, baseNow, pad) as? PadSource.Own)?.key
    /** The stored profile NOW (capture callbacks outlive a recomposition): what the shown tab draws. */
    fun fresh(): PadRemap = (padNow?.let { PadControls.tab(ctx, baseNow, it).shown } ?: Profiles.get(baseNow)).remap ?: PadRemap()
    /** What a copy of [t]'s controls is made from — critique m3: the Thor's reach it only where the input layer runs; where
     *  it is off for the app the copy is its plain buttons, and the words say so. */
    fun copiedFrom(t: PadTab): PadSource =
        if (t.source == PadSource.Thor && t.base != PadProfiles.EVERY && PadLayerCtl.need(GameProfiles.pkgOf(t.base)) == false) PadSource.Plain else t.source
    /** dev build 16 (WP6, D3, critique B5): the entry a change on [pad]'s tab goes to — its own in force, else made now at
     *  the page's level from what the tab drew ([PadControls.ownForEdit]); one kept switched off there is kept aside
     *  (thor_padprof_prev), and the pill says where to bring it back. */
    fun ensureOwn(pad: String): String {
        val before = PadControls.tab(ctx, baseNow, pad)
        // build 18 (GC1, decision H4): a copy of the Thor's made here by itself (no own ones kept off at this level) carries
        // its mark — "Use the Thor's again" deletes it while only its face differs
        val auto = before.editKey == null && !before.switchedOff && copiedFrom(before) == PadSource.Thor
        val k = PadControls.ownForEdit(ctx, baseNow, pad, madeFrom = if (auto) MadeFrom.THOR else null)
        if (before.editKey == null) {
            val from = copiedFrom(before)
            madeHere = k to from
            val name = padNameOf(pad)
            Overlays.pill(if (before.switchedOff) GameWords.replacedKeptOff(name, label, from, appLabel)
                else GameWords.madeByEdit(name, label, from, appLabel), CueOrigin.Window(myDisplayId))
        }
        return k
    }
    // 1.4: a change is a set-up game — the layer starts for it right away ("Only games I set up"). dev build 16 (WP6, D3):
    // a controller's tab without its own draws what it uses; its first REAL change makes its own — the Thor's never change
    // from a controller's tab, and a press that changes nothing makes nothing (S1)
    fun save(r: PadRemap) {
        claim()
        val pad = padNow
        val k = if (pad == null) baseNow else {
            if (r == fresh() && editKey(pad) == null) return
            ensureOwn(pad)
        }
        Profiles.update(k) { it.copy(remap = r.takeIf { !r.isEmpty }) }
        if (!everyEditor) PadLayerCtl.nowFor(ctx, appPkg)
    }

    // dev build 16 (WP5): the selection is a part's identity — kept across drawings (tabs), resolved on this one. Build 18
    // (GC4, G17): a tab opens on its confirm button (✕ on a DualSense, A on the Thor) until the user moves the selection
    val confirmId = art.ctlFor(Vocab.menuPos(ThorButton.A, look))?.id ?: art.first
    var selId by remember { mutableStateOf(confirmId) }
    var selMoved by remember { mutableStateOf(false) }
    LaunchedEffect(confirmId) { if (!selMoved) selId = confirmId }
    val sel = art.resolve(selId)
    // 1.3: the D-pad direction being edited (its page opens the same editor as a button)
    var dirSel by remember { mutableStateOf<ThorButton?>(null) }
    var popup by remember { mutableStateOf<Popup?>(null) }
    // 1.5-beta3 step G (phase 2, study W2): a button's panel is level 1 (null); a kind's picker or Trigger feel level 2
    var bindPick by remember { mutableStateOf<BindPick?>(null) }
    // the picker B just came back from: the panel's focus lands on the kind strip (or the Trigger feel row), not its first row
    var bindBack by remember { mutableStateOf<BindPick?>(null) }
    // 1.5-beta3 step G (phase 3, study W3, W6, W8): a part's level 2 that isn't a kind's picker (a stick's click, feel or
    // directions; the gyro's More feel; the button a controller's own part becomes), and the one B just came back from
    var partPage by remember { mutableStateOf<PartPage?>(null) }
    var partBack by remember { mutableStateOf<PartPage?>(null) }
    // a macro's editor (level 2): its selected step and its "+ Key" keyboard (level 3, wide on the top screen), kept here: the
    // panel moving between the side and the wide slot composes the picker again
    val macroUi = remember { MacroUi() }
    var kbPage by remember { mutableStateOf(0) }
    var listening by remember { mutableStateOf(false) }
    var mapFocused by remember { mutableStateOf(false) }
    // dev build 16 (WP6): where the controller is — the tab row (L1 / R1 work there too), the header (no shortcut there)
    var onTabs by remember { mutableStateOf(false) }
    var onHeader by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf<String?>(null) }
    // build 18 (GC10, gd-D16): a popup's "nothing changed to reset" (its Reset button is gone), in its header for 2.5 s
    var resetNote by remember { mutableStateOf<String?>(null) }
    // b3zc W12: L1 / R1 stepped the D-pad page's whole D-pad (a count; its choice takes the ring)
    var dpadStepped by remember { mutableStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    // 1.5-beta3 b3zb (2026-11-29): a reset is held, not pressed twice — X held for GameKeys.RESET_HOLD_MS (the drawing's
    // part, a panel's Reset, the D-pad page's Reset all four, Changes' Reset all), or the Reset button held (touch, A). One
    // hold for the page: its ring is drawn around what it resets ([GameKeys.Hold]), its line says to keep holding
    val resetHold = rememberResetHold(GameKeys.RESET_HOLD_MS, GameKeys.RING_EMPTY_MS)
    // X (not the Reset button) started the hold: the line names X ("Keep holding X to reset A")
    var xHeld by remember { mutableStateOf(false) }
    // dev build 16 review (THOR-2): Performance opened from More (the compact header, the bottom screen) — B / its Back go
    // back to More, like Chords and Presets
    var perfFromMore by remember { mutableStateOf(false) }
    // 1.5-beta3 step G (phase 4, study W12): Changes opened from Game settings' "Changes · Put all back" row — B (and Put all
    // back) go back to Game settings, one level, like Chords and Presets; its Reset all is held (b3zb: X, or the button)
    var changesFromMore by remember { mutableStateOf(false) }
    // phase 3: which output a long / double press button's tabs edit (0 = its press, 1 = the 2nd
    // action); macro recording; a new chord's two buttons
    var slot by remember { mutableStateOf(0) }
    var recording by remember { mutableStateOf(false) }
    var chordListen by remember { mutableStateOf(false) }
    // 1.5-beta3 step G (phase 6, study W2d): a touch button's spot picked with the stick — the crosshair is up on the game's
    // screen; the capture below takes A (sets) and B / Home (cancel) meanwhile, the window feeds it the stick (TouchTaps)
    var stickPicking by remember { mutableStateOf(false) }
    var chordPair by remember { mutableStateOf(listOf<ThorButton>()) }
    // 1.5-beta2 (Q11): the shift button pressed for a new chord (refused); its line stays until the next new chord
    var chordRefused by remember { mutableStateOf<ThorButton?>(null) }
    val recDown = remember { HashMap<ThorButton, Long>() }
    var recLastUp by remember { mutableStateOf(0L) }
    val mapFocus = remember { FocusRequester() }
    val popupFirst = remember { FocusRequester() }
    // build 18 (GC2, G03): a popup closed gives the focus back to the header control that opened it — the title (Which
    // game?), Performance, More, the changes count; null = the drawing (a part's popup: its part stays selected)
    val titleFocus = remember { FocusRequester() }
    val perfFocus = remember { FocusRequester() }
    val moreFocus = remember { FocusRequester() }
    val changesFocus = remember { FocusRequester() }
    // b3zb (gc_words 3b): the status line's "Which controls ›" (its panel closed, the focus comes back to it)
    val whichFocus = remember { FocusRequester() }
    // device pass (P1-3): the openers by id ([GameTabRules.Opener]) — back on the page from a popup's row that left it (Which
    // game? › All apps), its opener is the first to get the focus (the hand-back below), not the drawing
    val openers = remember { mapOf(GameTabRules.Opener.TITLE to titleFocus, GameTabRules.Opener.PERF to perfFocus,
        GameTabRules.Opener.MORE to moreFocus, GameTabRules.Opener.CHANGES to changesFocus) }
    var opener by remember { mutableStateOf(if (initialFocus) GameTabRules.openerOf(returnTo)?.let { openers[it] } else null) }
    /** Device pass (P1-3): a popup's row leaves for another page (Which game? › All apps) — Back comes back to the popup's
     *  opener (the row is gone with the popup): its id is the row the Hub records. Called before the row's page opens.
     *  b18r3 (review): EVERY popup row that leaves the page calls it (Performance's "Colours and brightness ›" didn't — Back
     *  then took the Hub's guess for a page no row opened, Nav.rowTo). [asked]: the popup's own header control, for a popup
     *  no header control opened (Performance asked by the app settings' row below, [perfAsk]). */
    fun leavingFromPopup(asked: GameTabRules.Opener? = null) {
        (openers.entries.firstOrNull { it.value === opener }?.key ?: asked)?.let { ReturnFocus.clicked = it.id }
    }
    // review (GC12): the open Performance was asked by a row of the app settings below ([perfAsk]) — closed, back to it
    val perfAsked = remember { booleanArrayOf(false) }
    // build 18 (GC2, G04): the D-pad direction whose editor went back to the D-pad popup — it opens on that direction
    var lastDir by remember { mutableStateOf<ThorButton?>(null) }
    // build 18 (GC3): "Change a button" picked a part — the drawing takes the focus (bumped from the capture's thread)
    var pickFocus by remember { mutableIntStateOf(0) }
    val open = popup != null
    // 1.5-beta4 (O-Y-1): an open panel is in the window's ModalFocus (the focus falling out of the window comes back to it)
    OpenModal(popupFirst, open)
    // 1.5-beta3 step G (phase 1, PanelSlot): a touch on the drawing switched the side panel to another part: its first row gets the controller
    var panelAsk by remember { mutableIntStateOf(0) }
    // dev build 16 (WP7): the drawing (or the popup's first control) once laid out — no fixed delay. dev build 17 (WP11): only
    // when the page opens on it (a game's page may open on its app settings). Device pass (P1-3): not when it comes back to a
    // popup's opener (the hand-back below gives it the focus, the drawing if it's gone)
    LaunchedEffect(Unit) { if (initialFocus && opener == null) mapFocus.requestAfterLayout() }
    // dev build 17 (WP11): a game's page — the controller is here (the page or a popup), a popup or the Share sheet was open on
    // the last run, or the page opens on the drawing: the hand-back below is ours. Else (the controller in the app settings
    // below) a controller leaving (the tab changes) never pulls the focus up from there
    val hosted = toApp != null
    val gcFocus = remember { booleanArrayOf(false) }
    val focusRuns = remember { booleanArrayOf(true, false, false) }          // first run · a popup was open · Share was open
    // after a popup, a bind tab, a keyboard page — and dev build 16 (WP6): after a tab switch, the drawing has the controller.
    // dev build 16 (WP7): not while the Share sheet is open (it has it); when it closes, the drawing again (its opener, More's
    // Share row, closed with More)
    LaunchedEffect(popup, bindPick, kbPage, padKey, sharing) {
        val ours = !hosted || (if (focusRuns[0]) initialFocus else gcFocus[0] || popup != null || focusRuns[1] || focusRuns[2])
        focusRuns[0] = false; focusRuns[1] = popup != null; focusRuns[2] = sharing
        // review (GC12): Performance asked by an app settings row, now closed — back to that row ([perfBack]); else forgotten
        val back = perfBack?.takeIf { perfAsked[0] && popup == null && !sharing }
        if (popup != Popup.PERF) perfAsked[0] = false
        if (!ours) return@LaunchedEffect
        if (popup != null) popupFirst.requestAfterLayout()
        else if (!sharing) {
            // build 18 (GC2): back to what opened it — the drawing when that's gone (the changes count after removing all).
            // Device pass (P1-3): the popup's focus left with it, so this request comes into the page from outside — the
            // page's arrival rule (the drawing) stands aside for it ([arrivalTo]) and it lands on its first try; true only
            // when the opener HOLDS the focus (A: requestAfterLayout), else the drawing
            val o = opener; opener = null
            if (back != null && back()) return@LaunchedEffect
            // b18r3 (review): Performance isn't in a compact header (it is in Game settings) — back from Stick lights (the
            // Hub's way back names Performance, Nav.rowTo) lands on Game settings, the way to it there
            if (o == null || !(o.requestAfterLayout() || (o === perfFocus && moreFocus.requestAfterLayout()))) mapFocus.requestAfterLayout()
        }
    }
    LaunchedEffect(pickFocus) { if (pickFocus > 0) mapFocus.requestAfterLayout() }
    LaunchedEffect(panelAsk) { if (panelAsk > 0 && popup != null) popupFirst.requestAfterLayout() }
    // 1.5-beta3 step G (phase 3): a part's level 2 opened or closed (B): its first row, or back on the row that opened it
    LaunchedEffect(partPage) { if (popup != null) popupFirst.requestAfterLayout() }
    // build 18 (GC12, T18-02 / gd-D27): the app settings below asked for Performance (review GC12: back to the row that asked
    // when it closes — [perfBack]); a count asked before this composition is never replayed
    var perfSeen by remember { mutableIntStateOf(perfAsk) }
    // 1.5-beta4 (b4l): asked by the in-game Stick lights row ([perfAtLights]), Performance opens on its Stick lights choice
    var perfLights by remember { mutableStateOf(false) }
    LaunchedEffect(perfAsk) {
        if (perfAsk > perfSeen) { perfSeen = perfAsk; opener = null; perfFromMore = false; perfAsked[0] = true; perfLights = perfAtLights; popup = Popup.PERF }
    }
    LaunchedEffect(open) { onPopupOpen(open) }
    LaunchedEffect(live) { if (live != null) { delay(2500); live = null } }
    // b3zb: a hold is for what was selected when it started (another part, panel or tab: let go, nothing reset)
    LaunchedEffect(selId, dirSel, popup, padKey) { resetHold.release(); xHeld = false; resetNote = null }
    // and when the window loses the keys while X is down (the quick panel, a screen switch): its release would never come, so
    // the hold ends here (nothing is reset); a touch never changes this
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) { if (!windowFocused) { resetHold.release(); xHeld = false } }
    LaunchedEffect(resetNote) { if (resetNote != null) { delay(2500); resetNote = null } }
    // 1.5-beta3 step G (phase 2): a macro's editor starts fresh when its picker opens (no step picked, no keyboard)
    LaunchedEffect(popup, bindPick, dirSel, selId) { if (popup != Popup.BIND || bindPick != BindPick.MACRO) macroUi.reset() }
    LaunchedEffect(popup) {
        if (popup != null) claim()
        if (popup != Popup.BIND) dirSel = null
        // 1.5-beta3 step G (phase 3): a part's level 2 belongs to the panel that opened it
        if (popup != Popup.BIND && popup != Popup.GYRO && popup != Popup.PART) { partPage = null; partBack = null }
        // 1.4 (review): Chords / the bind popup closed (to More too) — no capture left running, no half-picked pair
        if (popup != Popup.BIND && popup != Popup.GYRO) { listening = false; recording = false }
        if (popup != Popup.CHORDS) { chordListen = false; chordPair = emptyList(); chordRefused = null }
    }
    // dev build 16 (WP6): the shown controller changed under an open popup or a capture (it left; the helper restarted) —
    // closed, so no change ever goes to another controller than the one whose tab was open
    LaunchedEffect(padKey) {
        popup = null; picking = false; listening = false; recording = false; chordListen = false
        resetHold.release(); slot = 0; dirSel = null; live = null
        opener = null; perfAsked[0] = false                      // build 18 (GC2): after a tab switch, the drawing
        sharingKey = null                                        // dev build 16 review (WP6-3): the Share sheet too
    }
    if (BuildConfig.DEBUG) {
        // the S7 device tests read these (no UI dump: it kills accessibility overlays)
        // where the controller really is (behind a popup nothing may have it: the popup's own rows are "popup")
        val at = when { mapFocused -> "drawing"; onTabs -> "tabs"; onHeader -> "header"; open -> "popup"; else -> "other" }
        LaunchedEffect(padKey, at) {
            Log.d("ThorGameControls", "tab=${padKey ?: "thor"} name=${tab.name} docked=${ExtPadsCtl.seatPad()?.name ?: "-"} focus=$at")
        }
        LaunchedEffect(popup) { Log.d("ThorGameControls", "popup=${popup ?: "none"}") }
    }

    // Face buttons. dev build 15 (WP2): positions only — a stored PlayStation is the Xbox positions. The usual one: the
    // Thor's tab AYN's style now (state: the tile may change it meanwhile), picking it = following all apps; a controller's
    // tab the positions it has in this game without a face of its own here (its page's face; like the Thor's = the Thor's
    // for this game). dev build 16 (WP6, critique G1): a controller's tab offered Usual · Nintendo · Xbox — build 18 (GC8):
    // every tab offers Usual and the other style only (an explicit face equal to the usual one shows as Usual)
    val usualXbox = padKey?.let { ExtPadsCtl.usualXbox(it, baseKey) } ?: ButtonNames.aynXbox
    val usual = if (usualXbox) FaceStyle.XBOX else FaceStyle.NINTENDO
    // a borrowed tab has no face of its own (its copy of the Thor's never carries the Thor's face for this game)
    val ownFace = cfg.face
    val effective = ownFace?.let { if (it.xboxPositions) FaceStyle.XBOX else FaceStyle.NINTENDO } ?: usual
    val facePs = look.names == FaceStyle.PLAYSTATION
    // build 18 (GC8, gd-D03 / FTU-12): every tab offers Usual (this game without a face of its own) and the one style whose
    // positions differ; an own face equal to the usual one shows as Usual (nothing is written until a pick)
    val faceChoices = GameTabRules.faceOptions(usual, tab.kind)
    val faceUsual = ownFace == null || ownFace.xboxPositions == usual.xboxPositions
    fun setFace(f: FaceStyle?) {
        claim()
        val pad = padNow ?: run {
            val n = f?.let { x -> GameTabRules.thorFace(x, usual) }
            if (n != Profiles.get(baseNow).face) Profiles.update(baseNow) { it.copy(face = n) }
            return
        }
        if (f == PadControls.tab(ctx, baseNow, pad).shown.face) return               // S1: nothing changed, nothing made
        Profiles.update(ensureOwn(pad)) { it.copy(face = f) }
    }
    /** GC8: "Usual" picked — this game's face of its own goes (the Thor's tab: its profile's; a controller's: its own). */
    fun clearFace() = setFace(null)
    // (1.5-beta3 b3zb, 2026-11-29: X on the drawing no longer switches the face buttons: the header's pills do)
    /** What the popup's tabs pick: the control's press, or its long / double press output. */
    fun bind(src: ThorButton, t: RemapTarget?) {
        val r = fresh()
        if (slot == 2 && r.shift != null && src != r.shift) save(r.copy(shifted = if (t == null) r.shifted - src else r.shifted + (src to t)))
        else if (slot == 1 && r.fire[src]?.hasAlt == true) save(r.copy(alt = if (t == null) r.alt - src else r.alt + (src to t)))
        else save(r.copy(buttons = if (t == null || t == RemapTarget.Button(src)) r.buttons - src else r.buttons + (src to t)))
    }
    /** What Y's reset leaves of the controls (null: the motion aims, reset elsewhere). dev build 16 review (WP6-2 /
     *  THOR-1): the D-pad on the drawing resets too — its four directions (their jobs, turbo / toggle, second and shifted
     *  jobs, a controller's own part job on them) and its swap with the left stick; Y promised it and did nothing. */
    fun resetOf(r: PadRemap): PadRemap? {
        fun clear(x: PadRemap, b: ThorButton): PadRemap {
            val y = x.copy(buttons = x.buttons - b, fire = x.fire - b, alt = x.alt - b, shifted = x.shifted - b)
            // a controller's own part job on it (its reader's) goes too
            return PadRemap.outCode(b)?.let { c -> y.withPart(c, null).withPartFire(c, null) } ?: y
        }
        return when (val s = sel.src) {
            ArtSrc.Gyro, ArtSrc.PadGyro -> null
            is ArtSrc.Part -> r.withPart(s.code, null).withPartFire(s.code, null)
            ArtSrc.Dpad -> dirSel?.let { clear(r, it) } ?: PadRemap.DIRS.fold(r) { x, b -> clear(x, b) }.withDpad(0)
            else -> (dirSel ?: sel.btn)?.let { clear(r, it) } ?: r
        }
    }
    fun resetSel() {
        when (sel.src) {
            // dev build 17 (D10): the Thor's gyro only from its own tab (a controller's controls can't hold it)
            ArtSrc.Gyro -> if (padNow == null) save(remap.copy(gyro = GyroSettings()))
            ArtSrc.PadGyro -> padNow?.let { ExtPadsCtl.setGyroFor(ctx, it, baseNow, null) }            // back to its usual aim
            else -> resetOf(remap)?.let { if (it != remap) save(it) }
        }
        slot = 0
    }
    /** dev build 16 review (WP6-2 / THOR-1): on the drawing, Y on a part with nothing to reset asks nothing (it said "Press Y
     *  again to reset" and the second Y changed nothing) — the legend says so instead. The popups keep their two presses. */
    /** Build 18 (GC10, gd-D16): the selected control (a D-pad direction being edited too) has nothing Y / Reset would undo —
     *  the drawing's legend and the popups' Reset button read it ([nothingToReset] on the drawing). */
    fun nothingHere() = when (sel.src) {
        // build 18 (GC4, G09): the motions too — the Thor's gyro as it starts (and nothing of it on a controller's tab: Y does
        // nothing there); a controller's motion aim with no aim of this game's own (every game: its page's, off)
        ArtSrc.Gyro -> padNow != null || remap.gyro == GyroSettings()
        ArtSrc.PadGyro -> padNow?.let { p ->
            if (baseNow == PadProfiles.EVERY) ExtPadsCtl.gyro(ctx, p) == ExtPadsCtl.Gyro() else ExtPadsCtl.gyroAt(ctx, p, baseNow) == null } ?: true
        else -> resetOf(remap) == remap
    }
    // build 18 (GC10, gd-D16): a popup's reset with nothing to reset says so too (its Reset button is gone)
    fun sayNothingToReset() {
        live = GameSettingsRules.nothingToPutBack(dirSel?.spoken(look) ?: sel.title(look))   // the Reset words (2026-11-25)
        if (open) resetNote = live                                  // a popup says it where its Reset would be
    }
    // 1.5-beta3 step G (phase 4, study W12): a controller's tab with nothing of its own has nothing to put back (it says so)
    val nothingOwnHere = padTab != null && padTab.editKey == null
    /** The D-pad page's changed directions (what its Reset all four removes: their jobs and how they fire). */
    fun dpadChanged(): List<ThorButton> = PadRemap.DIRS.filter { remap.buttons.containsKey(it) || remap.fire.containsKey(it) }
    fun resetFour() {
        val changed = dpadChanged().toSet()
        save(remap.copy(buttons = remap.buttons - changed, fire = remap.fire - changed, alt = remap.alt - changed))
    }
    /** 1.5-beta3 b3zb: hold [h] has something to reset (the legend offers X only then; else X says there is nothing). */
    fun canReset(h: GameKeys.Hold): Boolean = when (h) {
        GameKeys.Hold.PART -> !nothingHere()
        GameKeys.Hold.DPAD_ALL -> dpadChanged().isNotEmpty()
        GameKeys.Hold.ALL -> GameSettingsRules.canPutAllBack(remap.isEmpty, nothingOwnHere)
    }
    /** Step G review fix: the reset key does something here (the legend offers it only then): closed, the part has something
     *  to reset; open, the panel's own (a part's Reset, the D-pad's Reset all four with a direction changed, Changes' Reset
     *  all). b3zb: X held (was Y twice). */
    fun xActs(): Boolean = GameKeys.holdOf(popup.panel(), true)?.let { canReset(it) } == true
    /** What hold [h] names in its line ("Keep holding X to reset A"). */
    fun holdWords(h: GameKeys.Hold): String = when (h) {
        GameKeys.Hold.PART -> dirSel?.spoken(look) ?: sel.title(look)
        GameKeys.Hold.DPAD_ALL -> GameKeys.ALL_FOUR
        GameKeys.Hold.ALL -> GameKeys.ALL_CHANGES
    }
    /** The line while a hold fills (null: nothing held). */
    val holdLine = (resetHold.held as? GameKeys.Hold)?.let { h -> GameKeys.keepHolding(if (xHeld) Say.menu(ThorButton.X) else null, holdWords(h)) }
    /** Put all back (Changes, first; was Game settings › Reset all): every change of these controls goes, the same write as
     *  before; then back one level (Game settings when it opened Changes, else the page). */
    // b3y (T29, O-R4-2): a save from Changes (a row's Remove, Put all back) that leaves this game's profile plain removes it
    // at once (its app's tile said "1 game set up"); the page keeps reading it until a next change brings it back
    fun dropIfPlainHere() { if (padNow == null && GameProfiles.isGame(baseNow)) GameProfiles.removeIfPlain(baseNow, keepForPage = true) }
    fun saveFromChanges(r: PadRemap) { save(r); dropIfPlainHere() }
    fun putAllBack() {
        save(PadRemap())
        dropIfPlainHere()
        popup = if (GameSettingsRules.changesBackToSettings(changesFromMore)) Popup.MORE else null
    }
    /** 1.5-beta3 b3zb: what hold [h] resets when it reaches its end (the same writes as the old second press). */
    fun resetFor(h: GameKeys.Hold): () -> Unit = when (h) {
        GameKeys.Hold.PART -> { { resetSel() } }
        GameKeys.Hold.DPAD_ALL -> { { resetFour() } }
        GameKeys.Hold.ALL -> { { putAllBack() } }
    }
    /** X pressed where it resets ([GameKeys.onX]): the ring starts (nothing to reset: the line says so). */
    fun pressX(h: GameKeys.Hold, capturing: Boolean) {
        when (GameKeys.onX(popup.panel(), mapFocused, canReset(h), capturing)) {
            GameKeys.XAct.HOLD -> { xHeld = true; resetNote = null; resetHold.start(h, resetFor(h)) }
            GameKeys.XAct.NOTHING_TO_RESET -> when (h) {
                GameKeys.Hold.PART -> sayNothingToReset()
                GameKeys.Hold.DPAD_ALL -> { resetNote = DpadWhole.NOTHING_TO_RESET }
                GameKeys.Hold.ALL -> {}                                 // Changes says itself that nothing changed
            }
            GameKeys.XAct.PASS -> {}
        }
    }
    /** A Reset button let go early (touch or A): the line under the drawing says to hold it. */
    // b3zc W11: in a panel, also beside its Reset for 2.5 s (the header's note slot): the bottom line was far from the finger
    fun holdIt(h: GameKeys.Hold) { live = GameKeys.holdToReset(holdWords(h)); if (open) resetNote = live }
    SideEffect { resetHold.onShort = { w -> (w as? GameKeys.Hold)?.let { holdIt(it) } } }
    /** Opens part [id]'s editor (critique M6: the touched one, not the selection of the frame before). False: it has none
     *  here (the Thor's gyro on a controller's tab). */
    /** Part [id]'s panel, or null when it has none here (step G review: the side slot's preview shows the same panel). */
    fun popupFor(id: ArtId): Popup? = when (art.resolve(id).src) {
        ArtSrc.Dpad -> Popup.DPAD
        // dev build 17 (D10): the Thor's gyro only on its own tab: a controller's controls can't hold it (PadRules.forPad
        // drops it — saved there, it vanished)
        ArtSrc.Gyro -> Popup.GYRO.takeIf { padNow == null }
        is ArtSrc.Btn -> Popup.BIND
        ArtSrc.PadGyro -> Popup.PADGYRO.takeIf { padNow?.let { PadControls.hasGyro(it) } == true }      // D10
        // 1.5-beta3 step G (phase 3, study W8, Q7): its own panel, like a button's (was Game settings › Its other buttons)
        is ArtSrc.Part -> Popup.PART
    }
    fun openSel(id: ArtId = selId): Boolean {
        val p = popupFor(id) ?: return false
        // build 18 (GC2): a part's popup gives the focus back to the drawing; the D-pad's opens on Up
        opener = null; lastDir = null
        dirSel = null; popup = p; bindPick = null; bindBack = null; slot = 0; partPage = null; partBack = null
        return true
    }
    /** L1 / R1, the tab row: another controller's tab (the drawing gets the controller: the effect above). */
    fun switchTo(k: String?) { if (fixedPad == null) tabWant = k }

    // "Find a control by pressing it" (map) and "Listen for a button" (popup): the next press
    // is captured (ButtonEngine swallows it, its release too). Home cancels listening.
    DisposableEffect(picking, listening, recording, chordListen, stickPicking) {
        if (!picking && !listening && !recording && !chordListen && !stickPicking) return@DisposableEffect onDispose { }
        ForegroundAppService.startCapture { b, down ->
            if (stickPicking) {                                  // phase 6: the crosshair's A and B; every other press nothing
                if (down) when (StickPickRules.press(b, ButtonNames.menuPos(ThorButton.A), ButtonNames.menuPos(ThorButton.B))) {
                    StickPickRules.Press.SET -> TouchTaps.stickSet()
                    StickPickRules.Press.CANCEL -> TouchTaps.stickCancel()
                    StickPickRules.Press.NONE -> {}
                }
                return@startCapture
            }
            if (recording) {                                     // a macro: presses + timing, appended
                val src = dirSel ?: art.resolve(selId).btn ?: return@startCapture
                if (b == ThorButton.HOME) { if (down) recording = false; return@startCapture }
                if (b.isFlick || b == ThorButton.BACK || b !in PadRemap.OUTPUTS) return@startCapture
                val now = android.os.SystemClock.uptimeMillis()
                val r = fresh()
                val cur = (if (slot == 2 && r.shift != null) r.shifted[src] else if (slot == 1 && r.fire[src]?.hasAlt == true) r.alt[src] else r.buttons[src]) as? RemapTarget.Macro
                val steps = cur?.steps.orEmpty()
                if (down) {
                    recDown[b] = now
                    // the pause before this press belongs to the step before it
                    if (steps.isNotEmpty() && recLastUp > 0)
                        bind(src, RemapTarget.Macro(steps.dropLast(1) + steps.last().copy(gap = (now - recLastUp).toInt().coerceIn(0, 5000)), cur!!.repeat, cur.armed))
                } else {
                    val t0 = recDown.remove(b) ?: return@startCapture
                    val n = steps + MacroStep(RemapTarget.Button(b), (now - t0).toInt().coerceIn(10, 5000), 60)
                    bind(src, RemapTarget.Macro(n.take(MacroStep.MAX), cur?.repeat ?: false, cur?.armed ?: true))
                    recLastUp = now
                    if (n.size >= MacroStep.MAX) recording = false
                }
                return@startCapture
            }
            if (!down) return@startCapture
            if (chordListen) {                                   // a new chord's two buttons
                if (b == ThorButton.HOME) { chordListen = false; chordPair = emptyList() }
                // 1.5-beta2 (Q11): never the shift button (its chord could never fire): refused, the popup says why
                else if (ShiftRules.refusedInChord(b, fresh().shift)) chordRefused = b
                else if (b in PadRemap.BUTTONS && b !in chordPair) { chordPair = chordPair + b; if (chordPair.size == 2) chordListen = false }
                return@startCapture
            }
            if (picking) {
                // build 18 (GC3, G08): Home cancels (the capture has it: it never goes home) — the focus stays on the pill;
                // the control pressed is selected AND focused (A then opens it)
                if (b == ThorButton.HOME) { picking = false; return@startCapture }
                art.ctlFor(b)?.let { selId = it.id; selMoved = true; picking = false; if (!b.isDpad) pickFocus++ }
                // 1.3: a D-pad direction opens that direction's editor straight away
                if (b.isDpad) { opener = null; dirSel = b; bindPick = null; bindBack = null; slot = 0; popup = Popup.BIND }
            } else if (listening && art.resolve(selId).src == ArtSrc.Gyro) {        // the gyro's on / off button
                // dev build 17 (D10): only on the Thor's own tab (its gyro)
                if (b == ThorButton.HOME || padNow != null) listening = false
                else if (b in GyroSettings.BUTTONS) { save(remap.copy(gyro = remap.gyro.copy(button = b))); listening = false }
            } else if (listening) {
                val src = dirSel ?: art.resolve(selId).btn
                when {
                    b == ThorButton.HOME -> listening = false
                    src == null || b.isFlick -> {}
                    b == ThorButton.BACK -> { bind(src, RemapTarget.Action(ThorAction.BACK)); listening = false }
                    else -> { bind(src, RemapTarget.Button(b)); listening = false }
                }
            }
        }
        // 1.5-beta4 (fix round): only this capture ends with it (another page's teardown no longer ends this one: stopCapture)
        val mine = ForegroundAppService.currentCapture()
        onDispose { ForegroundAppService.stopCapture(mine) }
    }
    // 1.5-beta4 (fix round, pass B: Home cancelled the listening row and ALSO went home): each of these says "Home cancels".
    // Run out by itself, a Home pressed right after is still that cancel (GameKeys.HOME_GRACE_MS), never a trip home
    fun ranOut(what: String) {
        ForegroundAppService.guardHome(GameKeys.HOME_GRACE_MS)
        if (BuildConfig.DEBUG) Log.d("ThorGameControls", "$what ran out: a Home within ${GameKeys.HOME_GRACE_MS} ms only cancels")
    }
    LaunchedEffect(picking) { if (picking) { delay(6000); picking = false; ranOut("picking") } }
    LaunchedEffect(listening) { if (listening) { delay(GameKeys.LISTEN_MS); listening = false; ranOut("listening") } }
    LaunchedEffect(recording) { if (recording) { recLastUp = 0L; recDown.clear(); delay(GameKeys.RECORD_MS); recording = false } }
    LaunchedEffect(chordListen) { if (chordListen) { chordPair = emptyList(); chordRefused = null; delay(GameKeys.LISTEN_MS); chordListen = false; ranOut("chord_listening") } }

    /** Everything behind the popup is out of the controller's reach while it's open. */
    val behind = Modifier.focusProperties { canFocus = !open }
    // a controller's motion aim here (the Nintendo kinds, D10): its pill on the drawing
    val padGyro = padKey?.takeIf { PadControls.hasGyro(it) }?.let { ExtPadsCtl.gyroFor(ctx, it, baseKey) }
    val gyroPill = padGyro?.let { GyroPill(it.stick != 0, if (it.stick != 0) "Motion → ${GameWords.motion(it)}" else "Motion · off") }
    // What the drawing's empty screen says about the selected control (dev build 16, WP5: in the tab's names, no hints;
    // WP6: borrowed → where it comes from; b3zb: X held → to keep holding it)
    val inspector = inspectorText(sel, remap, look, gyroPill, tabArt, tab.name).let { (a, b) ->
        a to when {
            holdLine != null && resetHold.held == GameKeys.Hold.PART -> holdLine
            borrowed && sel.src != ArtSrc.PadGyro -> listOf(b, "Same as the Thor's · a change gives it its own").filter { it.isNotEmpty() }.joinToString("   ·   ")
            else -> b
        }
    }
    val hand = ButtonNames.handLook
    // the Back pill: the same path as B — a popup open closes first (dev build 16, WP7)
    val backPress = rememberBackPress(onBack)
    // the header measured itself compact (the bottom screen): More then has Performance too (S8)
    var headerCompact by remember { mutableStateOf(false) }
    val moreCtx = MoreCtx(baseKey, appPkg, appLabel, label, everyEditor, tab, padTab)
    /** 1.5-beta3 b3zb (gc_words 3b): a "Which controls ›" choice picked — the very writes the status chip's pills made (its
     *  own here, or what switching it off leaves), then back to the drawing. */
    fun pickControls(a: ChipAction) {
        val t = padTab ?: return
        claim()
        val name = tab.name
        when (a) {
            ChipAction.MAKE_OWN, ChipAction.ONLY_FOR -> {
                val cameBack = t.switchedOff
                val k = PadControls.makeOwn(ctx, baseKey, t.pad)
                madeHere = if (cameBack) null else k to copiedFrom(t)
                Overlays.pill(GameWords.madeOwn(name, label, cameBack), CueOrigin.Window(myDisplayId), done = true)
            }
            // D7: kept, switched off — what comes back is in the choice's own words. Build 18 (GC1, decision H4): a copy made
            // here from the Thor's by itself, only its face changed, is deleted instead
            ChipAction.USE_BELOW -> t.editKey?.let { k ->
                if (PadControls.useBelow(ctx, k, baseKey, t.below)) {
                    madeHere = null
                    Overlays.pill(GameWords.backToThors(name, t.shown.face != null), CueOrigin.Window(myDisplayId), done = true)
                } else Overlays.pill(GameWords.switchedOff(name, label), CueOrigin.Window(myDisplayId), done = true)
            }
        }
        popup = null
    }
    // ── 1.5-beta3 b3zb (2026-11-29, D-11 amended): Y is help everywhere in Game controls, as on the Hub. The focused
    // control's own sheet first (its helpKey); else, here, the open panel's at its level, else the drawing's selected part's,
    // else the page's (GameKeys.sheets: the first one that has a sheet). The press arms, the release opens (the sheet ignores
    // a release it didn't see); a capture swallows it (the preview above). B closes the sheet back here (HelpSheets) ──
    val helpHost = LocalHelpHost.current
    val helpEntry = LocalEntryFocus.current
    val yArmed = remember { booleanArrayOf(false) }
    val stickShown = dirSel == null && (sel.btn == ThorButton.L3 || sel.btn == ThorButton.R3)
    fun partKind(): GameKeys.Part = when (val s = sel.src) {
        ArtSrc.Dpad -> GameKeys.Part.DPAD
        ArtSrc.Gyro -> GameKeys.Part.GYRO
        ArtSrc.PadGyro -> GameKeys.Part.MOTION
        is ArtSrc.Part -> GameKeys.Part.PART
        is ArtSrc.Btn -> if (s.b == ThorButton.L3 || s.b == ThorButton.R3) GameKeys.Part.STICK else GameKeys.Part.BUTTON
    }
    /** The sheet the open panel shows its "?" for (null: none yet, or no panel open). */
    val panelHelp = if (popup == null || helpHost == null) null
        else GameKeys.firstShipped(listOf(GameKeys.panelSheet(popup.panel(), stickShown, bindPick, partPage)), HelpText::has)
    /** The sheet Y opens here when no focused control takes it (null: none has a sheet yet: Y does nothing). */
    fun helpHere(): String? = if (helpHost == null) null else GameKeys.firstShipped(
        GameKeys.sheets(popup.panel(), partKind().takeIf { mapFocused }, stickShown, bindPick, partPage), HelpText::has)
    fun onHelpKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val n = e.nativeKeyEvent
        if (ButtonEngine.menuButton(n) != ThorButton.Y || TypingNow.fields > 0) return false
        if (GameKeys.onY(picking || listening || recording || chordListen || stickPicking) == GameKeys.YAct.NOTHING) return true
        val id = helpHere() ?: return false
        when (e.type) {
            KeyEventType.KeyDown -> { if (n.repeatCount == 0) yArmed[0] = true }
            KeyEventType.KeyUp -> {
                val go = yArmed[0] && !n.isCanceled
                yArmed[0] = false
                // b3zb review: help opened while X is held ends that hold (X's release goes to the sheet): nothing is reset
                if (go && xHeld) { xHeld = false; resetHold.release() }
                // the drawing draws its own focus (not a FocusableGlass the window remembers): the sheet gives it back by name
                if (go) helpHost?.show(HelpAsk(id, null, null, byTouch = false, returnTo = if (popup == null && mapFocused) mapFocus else null,
                    entry = helpEntry, look = look))
            }
            else -> {}
        }
        return true
    }

    CompositionLocalProvider(LocalPadLook provides look) {
      // 1.5-beta3 step G (phase 1): measured, so the page knows at once whether the panel fits beside the drawing
      // b3zb review: the keys leaving the page while X is held (Y's help sheet, anything that takes the focus): X's release
      // would never come here, so the hold ends now (nothing is reset)
      BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged {
            // 1.5-beta4 (O-Y-1 probe): debug builds only, the release drops it (BuildConfig.DEBUG false)
            if (BuildConfig.DEBUG) android.util.Log.d("WfFocus", "page hasFocus=${it.hasFocus} popup=$popup")
            gcFocus[0] = it.hasFocus
            if (!it.hasFocus && xHeld) { xHeld = false; resetHold.release() }
        }.onPreviewKeyEvent { e ->
            if (BuildConfig.DEBUG) android.util.Log.d("WfFocus", "page key ${e.key} ${e.type} popup=$popup mapFocused=$mapFocused")
            // while a press is being captured (listening, recording, a chord) nothing navigates:
            // the D-pad reaches the screen as well (Android makes keys of its HAT inside the app)
            // (step G review fix: the crosshair too: it takes the HAT and the stick, a pad's D-pad keys moved the panel behind it)
            if (listening || recording || chordListen || stickPicking) return@onPreviewKeyEvent true
            val n = e.nativeKeyEvent
            val b = ButtonEngine.menuButton(n)
            val capturing = picking || listening || recording || chordListen
            // 1.5-beta3 b3zb (2026-11-29): X HELD resets where it resets (the drawing with the controller, a part's panel,
            // the D-pad page, Changes: GameKeys.holdOf): its press starts the ring, its release before the end cancels. A short
            // X does nothing else. (Y is help: it goes on to the focused control and the page's onKeyEvent below.)
            // X let go: whatever is open now (a Reset all that went back to Game settings), its hold ends here
            if (b == ThorButton.X && e.type == KeyEventType.KeyUp && xHeld) { xHeld = false; resetHold.release(); return@onPreviewKeyEvent true }
            val xHold = if (b == ThorButton.X) GameKeys.holdOf(popup.panel(), mapFocused) else null
            if (xHold != null) {
                if (e.type == KeyEventType.KeyDown && n.repeatCount == 0) pressX(xHold, capturing)
                return@onPreviewKeyEvent true
            }
            // (B closes the popup through its BackLayer below — on B's release, like every Back — dev build 16, WP7)
            // 1.3: the D-pad's page — press a direction to change it, L1 / R1 to step the whole D-pad
            if (popup == Popup.DPAD) {
                val d = when (n.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> ThorButton.UP; KeyEvent.KEYCODE_DPAD_DOWN -> ThorButton.DOWN
                    KeyEvent.KEYCODE_DPAD_LEFT -> ThorButton.LEFT; KeyEvent.KEYCODE_DPAD_RIGHT -> ThorButton.RIGHT
                    else -> null
                }
                if (d != null) {
                    if (e.type == KeyEventType.KeyDown && n.repeatCount == 0) { dirSel = d; bindPick = null; bindBack = null; slot = 0; popup = Popup.BIND }
                    return@onPreviewKeyEvent true
                }
                // 1.5-beta3 (GAME_CONTROLS_STUDY step 0): the D-pad's whole choice is one value (as usual / swapped with the
                // left stick / also moves it), reachable without touch. b3zb: L1 / R1 step it back and
                // on (was X; they were swallowed and unused here), as a button's panel steps its kinds; X held resets all four
                if (b == ThorButton.L1 || b == ThorButton.R1) {
                    if (e.type == KeyEventType.KeyDown && n.repeatCount == 0) {
                        save(remap.withDpad(if (b == ThorButton.R1) DpadWhole.next(remap.dpadMode) else DpadWhole.prev(remap.dpadMode)))
                        dpadStepped++                                   // b3zc W12: the choice takes the ring
                    }
                    return@onPreviewKeyEvent true
                }
            }
            if (e.type != KeyEventType.KeyDown || n.repeatCount > 0) return@onPreviewKeyEvent false
            if (open) when (b) {
                ThorButton.L1, ThorButton.R1 -> {
                    // 1.5-beta3 step G (phase 2, W2): the previous / next kind's picker, from the panel or a picker (the old
                    // tabs' keys): from the panel itself the step starts at the kind the button is now
                    if (popup == Popup.BIND && !recording) {
                        // 1.5-beta3 step G (phase 3, W3): on a stick's page they are its click's kinds: its click's panel opens
                        val stickNow = dirSel == null && (sel.btn == ThorButton.L3 || sel.btn == ThorButton.R3)
                        if (stickNow && partPage != PartPage.CLICK) { partPage = PartPanelRules.pageForKinds(true, partPage); partBack = null }
                        val cur = (dirSel ?: sel.btn)?.let { ButtonPanelRules.edited(fresh(), it, slot) }
                        bindPick = ButtonPanelRules.step(bindPick, cur, b == ThorButton.R1); bindBack = null; listening = false
                    }
                    return@onPreviewKeyEvent true
                }
                ThorButton.L2, ThorButton.R2 -> {        // the keyboard's two pages
                    if (popup == Popup.BIND && bindPick == BindPick.KEY) { kbPage = if (b == ThorButton.R2) 1 else 0; return@onPreviewKeyEvent true }
                    // a macro's "+ Key" keyboard: its two pages the same way
                    if (popup == Popup.BIND && bindPick == BindPick.MACRO && macroUi.addingKey) { macroUi.keyPage = if (b == ThorButton.R2) 1 else 0; return@onPreviewKeyEvent true }
                    return@onPreviewKeyEvent false
                }
                // (b3zb: Y passes on to the focused control: it is help in every panel now, GameKeys.onY; it reset them)
                else -> return@onPreviewKeyEvent false
            }
            // dev build 16 (WP6, D9): L1 / R1 anywhere on the page (b3y T09); never a shortcut behind a pill. b3zb: X and Y are no
            // shortcuts any more (X held resets, above; Y is help)
            if (b == null || !GameTabRules.shortcut(b, mapFocused, onTabs, open, capturing, tabs.size)) {
                // the drawing: what a press does here (L1 / R1 too while there is one tab); not the help key (b3zb)
                if (mapFocused && b != null && b in PadRemap.BUTTONS && b != ThorButton.Y)
                    live = "Pressed ${b.label(look)}: $label gets ${(remap.buttons[b] ?: RemapTarget.Button(b)).short(look)}"
                return@onPreviewKeyEvent false
            }
            when (b) {
                ThorButton.L1, ThorButton.R1 -> switchTo(GameTabRules.step(tabs.map { it.key }, padKey, if (b == ThorButton.R1) 1 else -1))
                else -> {}
            }
            true
        }.onKeyEvent { e -> onHelpKey(e) }) {
        // 1.5-beta3 step G (phase 1, PanelSlot, study G1): the page inside its margins is wide enough (the top screen) for the
        // panel beside the drawing; an open popup shows there, or over the drawing for the wide ones (a button's Keyboard tab
        // too: a keyboard needs the width), or as before over the whole page (the bottom screen, until its mini drawing)
        val side = PanelSlotRules.sideFits((maxWidth - 40.dp).value)
        // 1.5-beta4 (b4l): the bottom row's room (the page's 20 dp margins, the panel's 14 dp padding), to measure its buttons
        val bottomRowW = maxWidth - 40.dp - 28.dp
        val bottomTm = rememberTextMeasurer()
        val bottomDensity = LocalDensity.current
        // 1.5-beta3 step G (phase 5, study W1-B2 / G7, mockup 7b): the bottom screen opens a part's panel beside a mini drawing
        val miniFits = PanelSlotRules.miniFits((maxWidth - 40.dp).value)
        val host = PanelSlotRules.host(side, popup?.wide == true || (popup == Popup.BIND && ButtonPanelRules.wide(bindPick, macroUi.addingKey)), miniFits)
        // 1.5-beta4 (O-Y-1, a device trace): the page moved to the other screen with a panel open (any panel: they share
        // the slot) lays the panel out in another slot (beside the drawing / beside the mini drawing): its focused row went
        // with the old one and nothing gave the focus back while it stayed open (Y and the D-pad reached the window, no row).
        // The new slot's first row takes it once laid out, when nothing on the page has it (WindowRoot's ModalFocus is the
        // net for every other panel and sheet)
        LaunchedEffect(host) {
            if (popup == null) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
            if (!GameKeys.refocusPanel(popup != null, gcFocus[0])) return@LaunchedEffect
            val ok = popupFirst.requestAfterLayout()
            if (BuildConfig.DEBUG) android.util.Log.d("WfFocus", "panel slot $host, page had no focus: first row ${if (ok) "focused" else "not attached"} popup=$popup")
        }
        // the drawing shrinks to the mini drawing while that panel is open (the same drawing: its focus and touches kept)
        val small = open && host == PanelHost.MINI
        // study 5.1: while a press is captured a touch on the drawing selects nothing
        val capturingNow = picking || listening || recording || chordListen || stickPicking
        val focusManager = LocalFocusManager.current
        // B closes one level, whichever host shows the popup: the D-pad direction's editor goes back to the D-pad, Chords /
        // Presets to More (1.4: opened from More)
        // 1.5-beta3 step G (phase 2): inside a button's panel too — a macro's "+ Key" back to its macro, a picker back to the panel
        val popupBack: () -> Unit = { when {
            popup == Popup.BIND && bindPick == BindPick.MACRO && macroUi.addingKey -> macroUi.addingKey = false
            popup == Popup.BIND && bindPick != null -> { bindBack = bindPick; bindPick = null; listening = false; recording = false }
            // 1.5-beta3 step G (phase 3): a part's own level 2 (a stick's click, feel, directions; More feel; Another button)
            partPage != null -> { partBack = partPage; partPage = null; listening = false; recording = false }
            else -> popup = when {
                popup == Popup.BIND && dirSel != null -> { lastDir = dirSel; Popup.DPAD }            // build 18 (GC2, G04)
                popup == Popup.CHORDS || popup == Popup.PRESETS -> Popup.MORE
                popup == Popup.PERF && perfFromMore -> Popup.MORE
                // 1.5-beta3 step G (phase 4, W12): Changes opened from Game settings' row
                popup == Popup.CHANGES && GameSettingsRules.changesBackToSettings(changesFromMore) -> Popup.MORE
                else -> null }
        } }
        // the popups themselves, unchanged: one body for the three hosts
        val popupBody: @Composable () -> Unit = {
                    when (popup) {
                        Popup.BIND -> BindPopup(sel, look, remap, bindPick, bindBack, kbPage, { kbPage = it }, listening, popupFirst,
                            slot = slot, onSlot = { slot = it }, recording = recording, onRecord = { recording = !recording },
                            onPick = { bindPick = it; bindBack = null; listening = false; recording = false }, back = popupBack,
                            onListen = { listening = !listening },
                            setTarget = { t -> (dirSel ?: sel.btn)?.let { bind(it, t) } }, save = ::save, resetHold = resetHold, reset = ::resetSel,
                            close = { if (dirSel != null) lastDir = dirSel; popup = if (dirSel != null) Popup.DPAD else null },
                            dir = dirSel, stickPad = tab.takeIf { it.key != null }, canReset = !nothingHere(), note = resetNote, macroUi = macroUi,
                            page = partPage, pageBack = partBack,
                            onPartPage = { partPage = it; partBack = null; bindPick = null; bindBack = null; listening = false },
                            stickUp = stickPicking, onStick = { stickPicking = it })
                        Popup.APPS -> AppsPanel(baseKey, appLabel, popupFirst, onPick = { popup = null; if (it != baseKey) onSwitchApp(it) },
                            onAll = { leavingFromPopup(); popup = null; onAllApps() }) { popup = null }
                        Popup.CHORDS -> ChordsPanel(remap, popupFirst, chordListen, chordPair, chordRefused, onListen = { chordListen = !chordListen },
                            onDone = { chordPair = emptyList(); chordListen = false }, save = ::save) { popup = Popup.MORE }
                        Popup.DPAD -> DpadPopup(remap, popupFirst, ::save, focusDir = lastDir, note = resetNote,
                            resetHold = resetHold, onResetFour = ::resetFour, help = helpHere() != null, wholeStepped = dpadStepped,
                            beside = host == PanelHost.SIDE,
                            onEdit = { d -> dirSel = d; bindPick = null; bindBack = null; slot = 0; popup = Popup.BIND }) { popup = null }
                        // build 18 (GC6): the gyro's notice reads the page's layer state — a game not set up yet isn't "off"
                        Popup.GYRO -> GyroPopup(remap.gyro, listening, popupFirst, layerState != LayerState.OFF, onListen = { listening = !listening },
                            set = { save(remap.copy(gyro = it)) }, resetHold = resetHold, reset = ::resetSel, pkg = baseKey,
                            canReset = !nothingHere(), note = resetNote, close = { popup = null },
                            page = partPage, pageBack = partBack, onPage = { partPage = it; partBack = null; listening = false }, back = popupBack)
                        // 1.5-beta3 step G (phase 3, study W8): a controller's own part (SL, SR, a Home given to the game)
                        Popup.PART -> (sel.src as? ArtSrc.Part)?.let { p ->
                            PartPopup(p.code, sel.title(look), look, remap, partPage, popupFirst, ::save,
                                onPage = { partPage = it; partBack = null }, back = popupBack, close = { popup = null }) {
                                ResetOrNote(false, !nothingHere(), resetNote, ::resetSel, resetHold, popupFirst)
                            }
                        }
                        Popup.PADGYRO -> padKey?.let { k -> PadGyroPopup(k, tab.name, baseKey, label, popupFirst, resetHold, ::resetSel,
                            canReset = !nothingHere(), note = resetNote) { popup = null } }
                        // 1.5-beta3 b3zb (gc_words 3b): which controls this controller plays here, every kind in one list
                        Popup.OWN -> padTab?.let { t ->
                            WhichControlsPanel(GameTabRules.whichControls(t, everyEditor, appLabel, label,
                                Say.path(NavCards.PAD_GAMES, name = tab.name)), tab.name, popupFirst, ::pickControls) { popup = null }
                        }
                        // 1.5-beta3 step G (phase 4, W12): Put all back first (was Game settings › Reset all), B one level
                        Popup.CHANGES -> ChangesPanel(remap, popupFirst, ::saveFromChanges, tab.name, padKey != null,
                            nothingOwn = padTab?.takeIf { nothingOwnHere }?.let { GameWords.nothingOwn("reset", it.source) },
                            resetHold = resetHold, fromMore = changesFromMore, onPutAllBack = ::putAllBack) { popup = if (changesFromMore) Popup.MORE else null }
                        Popup.PRESETS -> PresetsPanel(baseKey, remap, popupFirst, ::save, { setFace(FaceStyle.XBOX) }) { popup = Popup.MORE }
                        Popup.PERF -> PerfPanel(baseKey, label, appPkg, appLabel, popupFirst,
                            openPage?.let { o -> { leavingFromPopup(GameTabRules.Opener.PERF); o(HubPage.lightsFor(baseKey)) } },
                            fromMore = perfFromMore, atLights = perfLights && !perfFromMore) {
                            popup = if (perfFromMore) Popup.MORE else null }
                        // 1.5-beta3 step G (phase 4, W9): three groups (two columns over the drawing on the top screen); Put all
                        // back moved to Changes (its row here opens it), Its other buttons to each part's own panel (W8)
                        Popup.MORE -> MorePanel(remap, popupFirst, moreCtx, GameSettingsRules.twoColumns(host, side),
                            onPerf = { perfFromMore = true; perfLights = false; popup = Popup.PERF }, onPresets = { popup = Popup.PRESETS },
                            onShare = {
                                popup = null
                                if (shareKey == null || ProfileShare.export(ctx, shareKey) == null) Overlays.pill("Nothing to share yet: make a change first", CueOrigin.Window(myDisplayId))
                                else sharingKey = shareKey
                            }, onChanges = { changesFromMore = true; popup = Popup.CHANGES },
                            onShift = { b -> save(remap.copy(shift = b, shifted = if (b == null) emptyMap() else remap.shifted - b)) },
                            onChords = { popup = Popup.CHORDS },
                            onRemove = { k ->
                                PadControls.remove(k); popup = null
                                Overlays.pill(GameWords.removed(tab.name, label), CueOrigin.Window(myDisplayId))
                                if (everyEditor) onBack()                     // its page reads "Like the Thor's" again
                            },
                            onBringBack = { k -> if (PadControls.bringBack(k)) Overlays.pill(GameWords.broughtBack(tab.name, label), CueOrigin.Window(myDisplayId), done = true); popup = null }) { popup = null }
                        null -> {}
                    }
        }
        // step G review fix (mockup 7b, study W1-T "SIDE PANEL (preview)"): the side slot shows the selected part's real panel
        // while the drawing has the controller, read only (PanelPreview: nothing in it can take the focus or a touch): its level
        // 1 with nothing open, nothing listening, every callback idle; `preview` skips the panels' side effects (the touch
        // picker's pageGone, the gyro's live reading)
        val previewFirst = remember { FocusRequester() }
        val previewHold = rememberResetHold(GameKeys.RESET_HOLD_MS, GameKeys.RING_EMPTY_MS)
        val previewMacro = remember { MacroUi() }
        val previewBody: @Composable (Popup?) -> Unit = { p ->
            when (p) {
                Popup.BIND -> BindPopup(sel, look, remap, null, null, 0, {}, false, previewFirst, slot = 0, onSlot = {}, recording = false,
                    onRecord = {}, onPick = {}, back = {}, onListen = {}, setTarget = {}, save = {}, resetHold = previewHold, reset = {},
                    close = {}, stickPad = tab.takeIf { it.key != null }, canReset = !nothingHere(), macroUi = previewMacro, preview = true)
                Popup.DPAD -> DpadPopup(remap, previewFirst, {}, resetHold = previewHold, beside = side, onEdit = {}) {}
                Popup.GYRO -> GyroPopup(remap.gyro, false, previewFirst, layerState != LayerState.OFF, onListen = {}, set = {},
                    resetHold = previewHold, reset = {}, pkg = baseKey, canReset = !nothingHere(), close = {}, preview = true)
                Popup.PART -> (sel.src as? ArtSrc.Part)?.let { pt ->
                    PartPopup(pt.code, sel.title(look), look, remap, null, previewFirst, {}, onPage = {}, back = {}, close = {}) {
                        ResetOrNote(false, !nothingHere(), null, {}, previewHold, previewFirst)
                    }
                }
                Popup.PADGYRO -> padKey?.let { k -> PadGyroPopup(k, tab.name, baseKey, label, previewFirst, previewHold, {}, canReset = !nothingHere()) {} }
                else -> {}
            }
        }
        // dev build 16 (WP6, uinav 2/8): focus coming into the page from nowhere (the first press, after a touch) lands on the
        // drawing — never on Back (an A then left the page). Device pass (P1-3): an arrival rule ([arrivalTo]) — a closed
        // popup's request for its opener isn't sent to the drawing (it was: Compose asks this `enter` for it too)
        @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
        // 1.5-beta4 (O-Y-1): with a panel open the arrival is its first row (the drawing behind it can't take the focus:
        // `behind`): a D-pad press with nothing focused (the panel's row gone with its old slot) went nowhere ("not taken")
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)
            .focusProperties { enter = { arrivalTo(GameKeys.arrival(popup != null, popupFirst, mapFocus)) } }.focusGroup()) {
            // ── header: Back, the game (the switcher, on every tab), face buttons, Performance, More ──
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tm = rememberTextMeasurer()
                val density = LocalDensity.current
                val ty = MaterialTheme.typography
                val gamey = app?.isGame != false || game != null || GameProfiles.forApp(appPkg).isNotEmpty() || GameProfiles.runningIn(appPkg) != null
                val backText = GameTabRules.backLabel(inGame, gamey, appLabel, backTo)
                // build 18 (GC9, gd-D04 / FTU-13): the title is the name alone — its ⌄ is an icon after it, never cut by the
                // ellipsis (the typed "  ▾" was); the fit measures the name + the icon
                val titleText = if (everyEditor) "Every game" else label
                val titleIcon = if (everyEditor) 0.dp else 26.dp
                val hasIcon = app?.icon != null && !everyEditor
                // dev build 17 (WP8): the hand's Back button in the pill — a word on a sideways Joy-Con (a capsule, measured)
                val backHint = Say.menu(ThorButton.B)
                // build 18 (GC8, gd-D05): the face pills are one width on every tab — what the widest words any tab here can
                // show need (both usuals, in each tab's names), so L1 / R1 never reflow the header
                val faceNames = tabs.map { t -> (t.key?.let { ExtPadsCtl.padLook(it) } ?: ButtonNames.thorLook).names == FaceStyle.PLAYSTATION }
                    .distinct().sorted()
                val xHint = Say.menu(ThorButton.X)
                // build 18 round 2 (MORE-12): the button is named as its popup and the paths ("More" was the Hub page's too)
                val settingsText = "$GAME_SETTINGS  ›"
                val compactFace = 168.dp
                // b3zc W01: the scope line under the name, in one place (the fit measures its wide words, the header draws it)
                val scopeText: (Boolean) -> String = { small -> when {
                    everyEditor -> "Only on ${tab.name}, wherever a game has none of its own for it"
                    // b3za: compact, the scope without the app's name (it is in the title's place): it was cut
                    game != null -> if (small) "This game only" else "$appLabel · this game only"
                    // b3zb (gc_words 1.1): the scope switch's words (Which game?'s row says the same); compact as b3za, no app name
                    GameProfiles.runningIn(appPkg) != null -> if (small) "All its games · Just this game? Switch" else "${GameSettingsRules.allOf(appLabel)} · Just this game? Switch"
                    inGame -> if (app?.isGame != false || GameProfiles.forApp(appPkg).isNotEmpty()) "Not this game? Switch" else "Not this app? Switch"
                    // build 18 (GC4, G16); b3zb: names it. b3zc (review): compact as b3za's U11, no app name (it is the title)
                    else -> if (small) "Only while it has the controller" else "Only while $appLabel has the controller"
                } }
                val wideScope = scopeText(false)
                val (wideFace, fit) = remember(maxWidth, backText, backHint, titleText, wideScope, faceNames, xHint, hasIcon, everyEditor, density) {
                    fun w(s: String, st: TextStyle): Dp = with(density) { tm.measure(tr(s), st, maxLines = 1).size.width.toDp() }
                    val words = w(backText, ty.labelLarge) + 6.dp
                    val hintStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    val hintW = if (keyHintWide(backHint)) w(backHint, hintStyle) + 18.dp else BackPillDefaults.HINT
                    // the face block: the X hint, 6 dp, two equal segments (the widest word + the tight cell's padding), 6 dp
                    // between them — the panel's 4 dp padding a side is the + 8 below
                    val faceWord = faceNames.flatMap { GameTabRules.faceLabelsAll(it) }.maxOf { w(it, ty.labelMedium) }
                    val xW = if (keyHintWide(xHint)) w(xHint, hintStyle) + 18.dp else BackPillDefaults.HINT
                    val face = xW + 6.dp + (faceWord + (TIGHT_PAD_DP * 2).dp) * 2 + 6.dp
                    // Back (paddings, arrow, glyph + its words) · the title (readable: up to 150 dp of it) · Performance over Game
                    // settings · the face pills; 12 dp between
                    val backW = BackPillDefaults.CHROME + hintW
                    // b3zc W01: the title box is the name (+ its ⌄) or the scope line under it, the wider, up to
                    // GameTabRules.TITLE_ROOM_MAX_DP: the header drops the icon, then Back's words, before it cuts either
                    val nameW = w(titleText, ty.headlineSmall.copy(fontWeight = FontWeight.SemiBold)) + titleIcon
                    val titleW = GameTabRules.titleRoomDp(nameW.value, w(wideScope, ty.bodySmall).value).dp
                    // compact: the name and the scope may take 2 lines, so the name counts as before (up to 150 dp)
                    val compactTitleW = minOf(nameW, 150.dp) + 24.dp
                    val settingsW = w(settingsText, ty.labelLarge)
                    val chromeW = GlassButtonDefaults.chromeWidth(ButtonSize.COMPACT)
                    // b3zb (gc_words 3a): one Performance door, Game settings' row — the header has Game settings alone
                    val need = backW + words + titleW + (settingsW + chromeW) + (face + 8.dp) + 36.dp
                    // compact: no Back words, Game settings alone (Performance is inside it), the narrow face pills
                    val compactNeed = backW + compactTitleW + (settingsW + chromeW) + (compactFace + 8.dp) + 36.dp
                    // b3zc (U11): compact, the name shrinks to fit down to GameTabRules.COMPACT_TITLE_MIN_SP; where even that
                    // doesn't fit beside Game settings' words ("Donkey Kong…" on the bottom screen), the gear gives it the room
                    val titleMinW = w(titleText, ty.titleLarge.copy(fontSize = GameTabRules.COMPACT_TITLE_MIN_SP.sp, fontWeight = FontWeight.SemiBold)) + titleIcon + 24.dp
                    val compactTitleRoom = maxWidth - (compactNeed - compactTitleW)
                    face to when {
                        hasIcon && need + 50.dp <= maxWidth -> HeaderFit.FULL
                        need <= maxWidth -> HeaderFit.NO_ICON
                        need - words <= maxWidth -> HeaderFit.NO_BACK_WORDS
                        compactNeed <= maxWidth && GameTabRules.compactTitleFits(compactTitleRoom.value, titleMinW.value) -> HeaderFit.COMPACT
                        else -> HeaderFit.SETTINGS_ICON
                    }
                }
                val compact = fit >= HeaderFit.COMPACT
                Row(Modifier.fillMaxWidth().onFocusChanged { onHeader = it.hasFocus }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BackPill(backPress, behind, label = if (fit <= HeaderFit.NO_ICON) backText else null, contentDescription = backText)
                    if (fit == HeaderFit.FULL) app?.icon?.let { Image(it, null, Modifier.size(38.dp).clip(CircleShape)) }
                    // the name switches to another app or game (wrong one picked, or a game's own profile) — on every tab, the
                    // tab kept; a controller's every-game editor has nothing to switch (not focusable, H). dev build 17 (theme H):
                    // there it isn't a control at all — plain text, no press feedback on a title that does nothing
                    Box(Modifier.weight(1f)) {
                        val title: @Composable () -> Unit = {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                // the page's name small, the app / game big: "Game controls · <name>" didn't fit
                                // 1.5.1 (D#128): the English as written, looked up, then in capitals (CapsText)
                                CapsText(if (everyEditor) "${tab.name}: its own controls" else "Game controls",
                                    color = if (everyEditor) g.accent else g.textTertiary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                // build 18 (GC9, gd-D04): the name, then ⌄ — the ellipsis cuts the name, never the mark
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // b3za (Z4 g-header): compact (the bottom screen), a size smaller: "Donkey Ko…" was cut. b3zc
                                    // (U11): and lowered to fit on its line, down to COMPACT_TITLE_MIN_SP, before any "…"
                                    val compactTitle = MaterialTheme.typography.titleLarge
                                    val titleSp = remember(titleText, compact) { mutableStateOf(compactTitle.fontSize.value) }
                                    Text(titleText, Modifier.weight(1f, fill = false), color = g.textPrimary,
                                        style = if (compact) compactTitle.copy(fontSize = titleSp.value.sp) else MaterialTheme.typography.headlineSmall,
                                        // b3zc W01: compact (and the gear step), 2 lines before any "…"
                                        fontWeight = FontWeight.SemiBold, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { r -> if (compact) {
                                            val next = GameTabRules.compactTitleSp(titleSp.value, r.multiParagraph.intrinsics.maxIntrinsicWidth,
                                                r.layoutInput.constraints.maxWidth.toFloat())
                                            if (next < titleSp.value) titleSp.value = next
                                        } })
                                    if (!everyEditor) Icon(Icons.Rounded.ExpandMore, null, tint = g.accent, modifier = Modifier.padding(start = 4.dp).size(22.dp))
                                }
                                // the scope line (scopeText, above); b3zc W01: compact, 2 lines before any "…"
                                // 1.5-beta4 (R11, 2026-12-03): in the secondary text colour (the accent read at 3.1 : 1 on Glass Dark's frost)
                                Text(scopeText(compact), color = g.textSecondary, style = MaterialTheme.typography.bodySmall,
                                    maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (everyEditor) title()
                        else FocusableGlass(onClick = { opener = titleFocus; popup = Popup.APPS }, radius = Radii.Row,
                            modifier = Modifier.focusProperties { canFocus = !open }.helpKey(GameKeys.Sheet.PAGE), focusRequester = titleFocus) { title() }
                    }
                    // face buttons for this game, on this tab. Build 18 (GC8, gd-D03 / FTU-12): "Usual (<its usual>)" and the other
                    // style on every tab — the value is in the pill, so the caption under it went
                    val faceW = if (compact) compactFace else wideFace
                    val usualName = GameTabRules.faceUsualName(usual, facePs)
                    // b3zb (gc_words 1.1): a small "Face buttons" over the pills where the header has room (not the compact one)
                    GameFacePills(faceChoices, if (faceUsual) FaceChoice.AUTO else faceChoices[1],
                        { c -> GameTabRules.faceLabel(c, usualName, facePs, compact) }, focusable = !open, width = faceW,
                        caption = if (compact) null else GameTabRules.FACE_CAPTION) { c ->
                        if (c == FaceChoice.AUTO) clearFace() else setFace(GameTabRules.padFace(c))
                    }
                    // Performance over Game settings (WP6: moved up here, the same on every tab); compact: Performance is in Game
                    // settings; build 18 round 2 (MORE-12): where even its words don't fit, the gear alone, its words the description
                    // b3zb: one Performance door — Game settings' Performance row (the compact
                    // header already had it there alone); a way back that names Performance (Stick lights) lands on Game settings
                    Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val gear = fit == HeaderFit.SETTINGS_ICON
                        GlassButton(if (gear) "" else settingsText, { opener = moreFocus; popup = Popup.MORE }, behind.fillMaxWidth().helpKey(GameKeys.Sheet.SETTINGS),
                            size = ButtonSize.COMPACT, icon = if (gear) Icons.Rounded.Settings else null, iconDescription = GAME_SETTINGS,
                            focusRequester = moreFocus)
                    }
                }
                SideEffect { headerCompact = compact }
            }
            Spacer(Modifier.height(8.dp))
            // ── the controllers: underlined tabs, each with its kind and whose controls it plays (build 18, GC9: "Own" ·
            // "Thor's" · "Plain"); L1 / R1 switch them (D9) from here or the drawing. Out of reach behind a popup ──
            if (tabs.size > 1) {
                val tabFocus = remember(tabs.size) { List(tabs.size) { FocusRequester() } }
                // review fix (2026-11-25): the focused stop by what it is (a tab's key or the chip), its number worked out at
                // key time, so a controller connecting or leaving in front of it does not leave a stale number
                var tabStop by remember { mutableStateOf<String?>(GameTabRules.NO_STOP) }
                // 1.5-beta3 (2026-11-25, option C): the changes count at the row's end, one more stop for Left / Right
                val chipHere = GameTabRules.changesInTabs(tabs.size) && remap.changes > 0
                // review fix (2026-11-25): measured like the header; where the tabs would get too narrow (the bottom screen),
                // "Controls for" goes first, then the chip says only its count
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                val rowTm = rememberTextMeasurer()
                val rowDensity = LocalDensity.current
                val rowTy = MaterialTheme.typography
                val l1Hint = "◀ " + ThorButton.L1.label(hand)
                val r1Hint = ThorButton.R1.label(hand) + " ▶"
                val tabsFit = remember(maxWidth, tabs.size, chipHere, remap.changes, l1Hint, r1Hint, rowDensity) {
                    fun w(s: String, st: TextStyle): Float = with(rowDensity) { rowTm.measure(tr(s), st, maxLines = 1).size.width.toDp().value }
                    val hintStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    val chrome = GlassButtonDefaults.chromeWidth(ButtonSize.COMPACT).value
                    GameTabRules.tabsFit(maxWidth.value, tabs.size, w(l1Hint, hintStyle) + w(r1Hint, hintStyle) + 36f,
                        w("Controls for", rowTy.labelLarge),
                        if (chipHere) w(GameTabRules.changesChip(remap.changes), rowTy.labelLarge) + chrome else 0f,
                        if (chipHere) w(GameTabRules.changesChip(remap.changes, short = true), rowTy.labelLarge) + chrome else 0f, 6f)
                }
                val shortChip = tabsFit == GameTabRules.TabsFit.SHORT_CHIP
                Row(Modifier.fillMaxWidth().onFocusChanged { onTabs = it.hasFocus }
                    // Left / Right step by index (Compose's own search skipped tabs sideways, build 14); nothing past the ends
                    .onKeyEvent { e ->
                        val dir = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onKeyEvent false }
                        val tabAt = GameTabRules.stopIndex(tabStop, tabs.map { it.key })
                        if (e.type == KeyEventType.KeyDown) GameTabRules.rowStep(tabAt, dir, tabs.size, chipHere)
                            ?.let { i -> tabFocus.getOrNull(i) ?: changesFocus }?.let { runCatching { it.requestFocus() } }
                        true
                    },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tabsFit == GameTabRules.TabsFit.FULL)
                        Text("Controls for", color = g.textSecondary, style = MaterialTheme.typography.labelLarge)
                    KeyHint(l1Hint, wide = true)
                    tabs.forEachIndexed { i, t ->
                        key(t.key) {
                            val tArt = rememberTabArt(t.key, parts = false)
                            val mark = t.key?.let { k -> remember(v, baseKey, k) { PadControls.tab(ctx, baseKey, k).mark } }
                            ControllerTabItem(t, tArt.art, t.key == padKey, mark, behind.weight(1f).helpKey(GameKeys.Sheet.TABS).onFocusChanged { if (it.isFocused) tabStop = t.key },
                                tabFocus[i]) { switchTo(t.key) }
                        }
                    }
                    KeyHint(r1Hint, wide = true)
                    // the same Changes (opener gc-open:changes: closed, the focus comes back here); the bottom line's count
                    // goes (GameTabRules.changesInTabs)
                    if (chipHere) GlassButton(GameTabRules.changesChip(remap.changes, short = shortChip),
                        { opener = changesFocus; changesFromMore = false; popup = Popup.CHANGES },
                        behind.onFocusChanged { if (it.isFocused) tabStop = GameTabRules.CHIP_STOP }
                            .helpKey(GameKeys.Sheet.CHANGES).then(if (shortChip) Modifier.semantics { contentDescription = tr(GameTabRules.changesChipSays(remap.changes)) } else Modifier),
                        size = ButtonSize.COMPACT, focusRequester = changesFocus)
                }
                }
                Spacer(Modifier.height(6.dp))
            }
            // ── whose controls this controller plays here: PadControls.tab, the very answer the engine sends. Not on the Thor's
            // tab (docked: one line about the controller playing as the Thor's) ──
            // build 18 (GC6): the chip keeps the engine's answer (a borrowed controller really plays plain buttons until the
            // app is set up); the notices below read [layerState]
            val playsPlain = !everyEditor && PadLayerCtl.need(appPkg) == false
            val layerOff = !everyEditor && layerState == LayerState.OFF
            val chip = padTab?.let { GameTabRules.chip(it, everyEditor, madeHere?.takeIf { m -> m.first == it.editKey }?.second, appLabel,
                label, tab.away, playsPlain) }
            // b3zc W14: "Which controls ›" is shown: Up from the drawing's top edge goes to it (the search skipped it for the tabs)
            val whichShown = chip?.pills?.isNotEmpty() == true
            if (padTab != null && chip != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlyphText(chip.text, Modifier.weight(1f), color = g.textSecondary, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // 1.5-beta3 b3zb (gc_words 3b): one "Which controls ›" in place of the pills; its panel lists every kind,
                    // the pill's action on the one it leads to (pickControls: the same writes)
                    if (chip.pills.isNotEmpty()) GlassButton(GameWords.WHICH_CONTROLS + "  ›", { opener = whichFocus; popup = Popup.OWN },
                        behind.helpKey(GameKeys.Sheet.OWN), size = ButtonSize.COMPACT, focusRequester = whichFocus)
                }
                Spacer(Modifier.height(6.dp))
            } else ExtPadsCtl.seatPad()?.let { d ->                   // dev build 18f: docked, or by its switch
                GlyphText(GameWords.seatLine(d.name, ExtPadsCtl.seatDocked), Modifier.padding(horizontal = 6.dp), color = g.textSecondary,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
            }
            // the input layer off for the app: the Thor's controls do nothing there — on the Thor's tab and a controller's using
            // them (its own or plain buttons run in its reader whatever the layer); not in a controller's every-game editor
            if (layerOff && (padKey == null || borrowed)) {
                // dev build 17 (WP8): a danger notice with its button (out of reach behind a popup). WP9: "Game controls" (glossary)
                GlassNotice(if (padKey == null) "Game controls are off in $appLabel, so these changes do nothing now."
                    else "Game controls are off in $appLabel, so ${tab.name} plays its plain buttons.",
                    NoticeKind.DANGER, Modifier.fillMaxWidth(), action = "Turn it on for $appLabel",
                    onAction = { PadLayerCtl.setForApp(ctx, appPkg, true) }, actionModifier = behind.helpKey(GameKeys.Sheet.LAYER))
                Spacer(Modifier.height(8.dp))
            }
            // build 18 (GC6, T18-01 / FTU-02): a game not set up yet in "Games you set up" — a calm line, no red, no button: the
            // first change on the Thor's tab sets it up and starts Game controls (a controller's own change doesn't: its copy
            // runs in its reader, so its tab says where the change that starts them is made)
            if (layerState == LayerState.PENDING && (padKey == null || borrowed)) {
                GlassNotice(if (padKey == null) "Your first change turns Game controls on for $appLabel."
                    else "A change on the Thor's tab turns Game controls on for $appLabel.", NoticeKind.INFO, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            // ── the controller, centred: the only thing to navigate ──
            // 1.5-beta3 step G (phase 1, PanelSlot): on the top screen the drawing's pane, and beside it the side slot (W1-T):
            // the open popup there (a part's, Changes, Which game?), else a live preview of the selected part; the wide popups
            // cover both under the same header. The bottom screen as before (the drawing full width, the popup over the page)
            GlassPanel(Modifier.fillMaxSize(), radius = Radii.Panel, strong = true) {
              Box(Modifier.fillMaxSize()) {
                // a near-solid wash inside the panel: the wallpaper showing through made pills look focused
                Column(Modifier.fillMaxSize().background(g.wash, RoundedCornerShape(Radii.Panel)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                    // build 18 (GC11, gd-D02): this game's face positions aren't the ones printed on the controller — a note by its
                    // face buttons says which one confirms (the drawing stays the physical controller; a pad of unknown print: none)
                    val printedXbox = if (tab.kind == ControllerKind.THOR) false else tab.kind.print?.xboxPositions
                    val faceNote = if (everyEditor || printedXbox == null || effective.xboxPositions == printedXbox) null
                        else GameWords.facePositions(if (effective.xboxPositions && facePs) FaceStyle.PLAYSTATION else effective, look)
                    // study 5.1: a touch while a press is captured selects nothing; a touch with the side panel open switches it
                    // to the touched part; on the top screen Right off the drawing's right edge opens the selected part's panel
                    // 1.5-beta3 step G (phase 5): a touch finds the part where this mode draws it (centred, or the mini drawing)
                    val drawnIn = if (small) art.frame else ArtLabels.view(art)
                    val drawingInput = Modifier
                            .then(if (whichShown) Modifier.focusProperties { up = whichFocus } else Modifier)
                            .onFocusChanged { mapFocused = it.isFocused }
                            .padArtInput(art, selId, mapFocus, enabled = !open, onSelect = { selId = it; selMoved = true },
                                onOpen = { id ->
                                    val switch = PanelSlotRules.tap(capturingNow, open, host) == PanelSlotRules.Tap.SWITCH
                                    if (openSel(id)) { if (switch) panelAsk++ } else if (switch) popup = null
                                },
                                taps = !capturingNow,
                                onEdge = { dx, dy, repeat -> when (PanelSlotRules.edge(side, open, capturingNow, dx, dy, repeat)) {
                                    PanelSlotRules.Edge.ON -> false; PanelSlotRules.Edge.HOLD -> true; PanelSlotRules.Edge.OPEN -> openSel() } },
                                box = drawnIn)
                    // 1.5-beta3 step G (phase 5, G6 / G7): each change written beside its part, the drawing centred; the mini
                    // drawing (the selected part ringed, no words) beside the bottom screen's panel
                    val drawing: @Composable (Modifier) -> Unit = { m ->
                        PadArtCanvas(art, m,
                            remap = remap, sel = sel.id, focused = mapFocused && !open, inspector = inspector.takeIf { !small }, gyro = gyroPill,
                            // b3za (Z4 g123): the face note is the caption under the drawing now (it was tiny, outside it)
                            borrowed = borrowed, faint = tabArt.faint, look = look, faceNote = null,
                            // b3zb: X held on the drawing (no panel open): the selected part's ring fills
                            holdRing = { if (open) 0f else resetHold.ring(GameKeys.Hold.PART) },
                            mode = if (small) ArtMode.MINI else ArtMode.ON_BUTTON)
                    }
                    // a part's panel beside the drawing (the top screen) or the mini drawing (the bottom screen): study 5.1, a
                    // focus group: it enters on its first row; Left with nothing further left in it goes back to the drawing (the
                    // panel closes, as B); the rest stays in it
                    val sidePanel: @Composable () -> Unit = {
                        BackLayer(onBack = popupBack) {
                            Box(Modifier.fillMaxSize().modalSurface(g, RoundedCornerShape(Radii.Modal))
                                .onKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionLeft) return@onKeyEvent false
                                    if (PanelSlotRules.exit(host, PanelSlotRules.Dir.LEFT) != PanelSlotRules.Exit.TO_DRAWING) return@onKeyEvent false
                                    if (!focusManager.moveFocus(FocusDirection.Left) && PanelSlotRules.leftCloses(e.nativeKeyEvent.repeatCount > 0)) { opener = null; popup = null }
                                    true
                                }
                                .focusProperties { enter = { arrivalTo(popupFirst) } }.focusGroup()
                                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                                // b3zb (T10): beside the drawing the panel's title has a line of its own; its "?" in the header
                                CompositionLocalProvider(LocalHeaderStyle provides HeaderStyle(titleFirst = true, help = panelHelp)) { popupBody() }
                            }
                        }
                    }
                    if (side) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        drawing(drawingInput.weight(PanelSlotRules.DRAWING_WEIGHT).fillMaxHeight())
                        Box(Modifier.weight(PanelSlotRules.PANEL_WEIGHT).fillMaxHeight()) {
                            if (open && host == PanelHost.SIDE) sidePanel()
                            else {
                                // the selected part's panel, read only (review fix: the real panel; its title and hint cached for
                                // TalkBack and the line under it); a touch on it opens it, as A (not while a press is captured)
                                val a = Say.key(Vocab.menuPos(ThorButton.A, hand))
                                val stick = sel.btn == ThorButton.L3 || sel.btn == ThorButton.R3
                                val preview = remember(sel.id, inspector, look, a) {
                                    PanelSlotRules.preview(sel.title(look), (sel.src is ArtSrc.Btn && !stick) || sel.src is ArtSrc.Part, inspector, a)
                                }
                                PanelPreview(preview, mapFocus, Modifier.fillMaxSize(), onOpen = { if (!capturingNow) openSel() }) {
                                    // b3za (Z5-S5): no Close (B) in the preview's header: one B there left the page
                                    androidx.compose.runtime.CompositionLocalProvider(LocalHeaderPreview provides true) {
                                        previewBody(popupFor(selId))
                                    }
                                }
                            }
                        }
                    } else Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        // 1.5-beta3 step G (phase 5, study W1-B / W1-B2, mockup 7b): the bottom screen draws the drawing full width
                        // as before; a part's panel opens beside it and the drawing becomes the mini drawing (at the top, its
                        // shape kept); Game settings, Performance, Presets, Chords and a keyboard open in the wide slot under
                        // the header (step G review fix; they were the pop-up over the page)
                        drawing(if (small) drawingInput.weight(PanelSlotRules.MINI_WEIGHT).aspectRatio(art.frame.w / art.frame.h)
                            else drawingInput.weight(1f).fillMaxHeight())
                        if (small) Box(Modifier.weight(PanelSlotRules.MINI_PANEL_WEIGHT).fillMaxHeight()) { sidePanel() }
                    }
                    // b3za (Z4 g123): this game's face positions, a caption line under the drawing (bodySmall), not on it
                    if (faceNote != null && !small) GlyphText(faceNote, Modifier.padding(top = 4.dp), color = g.textSecondary,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // dev build 16 (WP6): what to press — the controller in hand's buttons, drawn (S4)
                        val legendStyle = MaterialTheme.typography.bodySmall
                        // build 18 (GC3): the Home that cancels, as the controller in hand's badge (any press is captured)
                        // b3zb: while a reset is held, the line says to keep holding (the ring is on what it resets)
                        if (holdLine != null || live != null || picking) HandGlyphText(holdLine ?: live ?: "Press the control you want · ${Say.key(ThorButton.HOME)} cancels",
                            Modifier.weight(1f), color = g.accent, style = legendStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else {
                            val inline = rememberButtonInline(legendStyle, look = hand)
                            // dev build 16 review (THOR-1): no "reset" offered where it would do nothing
                            // 1.5-beta3 step G (phase 4): "put back", the word of every Put back (was "reset"). Review fix: the
                            // panel's own keys while one is open beside it (PanelSlotRules.legend)
                            val legend = PanelSlotRules.legend(open, popup == Popup.BIND && !recording, xActs(), helpHere() != null, tabs.size)
                            val hints = buildAnnotatedString {
                                legend.forEachIndexed { i, h ->
                                    // b3zc W03: " · " (3 spaces a side lost "X reset · Y help" on the bottom screen)
                                    if (i > 0) append(PanelSlotRules.HINT_JOIN)
                                    // b3zb: "Hold X reset" (the hold's word before its badge)
                                    PanelSlotRules.hintLead(h).takeIf { it.isNotEmpty() }?.let { append(tr(it)) }
                                    when (h) {
                                        PanelSlotRules.Hint.A_OPENS -> appendButton(Vocab.menuPos(ThorButton.A, hand), hand)
                                        PanelSlotRules.Hint.B_BACK -> appendButton(Vocab.menuPos(ThorButton.B, hand), hand)
                                        PanelSlotRules.Hint.X_RESET -> appendButton(Vocab.menuPos(ThorButton.X, hand), hand)
                                        PanelSlotRules.Hint.Y_HELP -> appendButton(Vocab.menuPos(ThorButton.Y, hand), hand)
                                        PanelSlotRules.Hint.L1R1_KIND, PanelSlotRules.Hint.L1R1_CONTROLLER -> { appendButton(ThorButton.L1, hand); appendButton(ThorButton.R1, hand) }
                                    }
                                    append(tr(PanelSlotRules.hintWords(h)))
                                }
                                // build 18 (GC11, gd-D20): the Thor's "back edge" sentence is a note on its drawing now
                            }
                            // b3zc W03: the bottom screen (no room for the side panel) may take 2 lines before any "…"
                            Text(hints, Modifier.weight(1f), color = g.textSecondary, style = legendStyle, maxLines = PanelSlotRules.legendLines(side),
                                overflow = TextOverflow.Ellipsis, inlineContent = inline)
                        }
                        // 1.4: change a button; the count when there is one (More is in the header since dev build 16)
                        // 1.5-beta3 step G (phase 1): touched while the side panel is open beside the drawing, it closes first
                        val changeText = if (picking) "Cancel" else "Change a button"
                        GlassButton(changeText, { if (open) popup = null; picking = !picking }, behind.helpKey(GameKeys.Sheet.PAGE), size = ButtonSize.COMPACT)
                        // dev build 17 (WP11, D11): a game's page — its app settings, below (the D-pad down goes there too).
                        // 1.5-beta4 (b4l, 2026-12-04): its words on both screens (the bottom one showed the arrow alone,
                        // and "App settings" didn't say the lights were there): GamePageRules.doorWords
                        val doorText = if (toApp != null) GamePageRules.doorWords(toAppLights) else null
                        // 1.5-beta3 (2026-11-25, option C): here only without a tabs row (the Thor alone); else at its end.
                        // b4l: where the door's words leave the hints too little room (the bottom screen), the count alone
                        val changesHere = remap.changes > 0 && !GameTabRules.changesInTabs(tabs.size)
                        val changesText = if (remap.changes == 1) "1 change  ›" else "${remap.changes} changes  ›"
                        val shortChanges = changesHere && doorText != null && run {
                            val ls = MaterialTheme.typography.labelLarge
                            fun w(s: String): Float = with(bottomDensity) { bottomTm.measure(tr(s), ls, maxLines = 1).size.width.toDp().value }
                            val chrome = GlassButtonDefaults.chromeWidth(ButtonSize.COMPACT).value
                            // Change a button · the door (its 18 dp arrow + 6) · the 8 dp gaps; the row is inside the panel's 14 dp a side
                            GamePageRules.shortChanges(bottomRowW.value, w(changeText) + chrome + w(doorText) + chrome + 24f + 8f * 3,
                                w(changesText) + chrome)
                        }
                        if (changesHere) GlassButton(if (shortChanges) GameTabRules.changesChip(remap.changes, short = true) else changesText,
                            { opener = changesFocus; changesFromMore = false; popup = Popup.CHANGES },
                            behind.helpKey(GameKeys.Sheet.CHANGES).then(if (shortChanges) Modifier.semantics { contentDescription = tr(GameTabRules.changesChipSays(remap.changes)) } else Modifier),
                            size = ButtonSize.COMPACT, focusRequester = changesFocus)
                        if (toApp != null && doorText != null)
                            GlassButton(doorText, { toApp() }, behind.helpKey(GameKeys.Sheet.PAGE), size = ButtonSize.COMPACT,
                                icon = Icons.Rounded.ExpandMore, iconDescription = doorText)
                    }
                }
                // 1.5-beta3 step G (phase 1): the wide slot (Game settings, Performance, Presets, Chords, a keyboard) over the
                // drawing, under the same header; a touch on it never reaches the drawing under it
                if (open && host == PanelHost.WIDE) BackLayer(onBack = popupBack) {
                    Box(Modifier.fillMaxSize().background(g.wash, RoundedCornerShape(Radii.Panel))
                        .modalSurface(g, RoundedCornerShape(Radii.Panel))
                        .pointerInput(Unit) { detectTapGestures { } }
                        .focusProperties { enter = { arrivalTo(popupFirst) } }.focusGroup()
                        .padding(horizontal = 16.dp, vertical = 12.dp)) {
                        CompositionLocalProvider(LocalHeaderStyle provides HeaderStyle(help = panelHelp)) { popupBody() }
                    }
                }
              }
            }
        }
        // ── the popup, over the whole screen ── dev build 16 (WP7): a layer — B (on its release) closes it, deeper than the
        // page (Game controls never finishes on a popup's B), and a list open in it closes first. 1.5-beta3 step G (phase 1):
        // here only where the panel doesn't fit beside the drawing (the bottom screen); else the slot above shows it. Phase 5:
        // on the bottom screen only the wide ones (a part's panel opens beside the mini drawing). Review fix: only a window too
        // narrow for the mini drawing now (the bottom screen's wide ones take the wide slot)
        if (open && host == PanelHost.MODAL) BackLayer(onBack = popupBack) {
            // (step G review fix: a tap on the dim goes back one level, as B; it closed every level at once)
            Box(Modifier.fillMaxSize().background(g.modalDim).pointerInput(Unit) { detectTapGestures { popupBack() } },
                contentAlignment = Alignment.Center) {
                // dev build 17 (WP8): the one popup surface (the sheets' too)
                Box(Modifier.fillMaxWidth(0.86f).fillMaxHeight(0.93f)
                    .modalSurface(g, RoundedCornerShape(Radii.Modal))
                    .pointerInput(Unit) { detectTapGestures { } }       // taps inside don't close it
                    .padding(horizontal = 16.dp, vertical = 12.dp)) {
                    CompositionLocalProvider(LocalHeaderStyle provides HeaderStyle(help = panelHelp)) { popupBody() }
                }
            }
        }
      }
    }
}

// ── the popup ─────────────────────────────────────────────────────────────

/**
 * A button's panel (1.5-beta3 step G, phase 2; mockup 7b). Level 1 ([open] null): what it
 * becomes now (header), the slot strip (a 2nd job or a Shift button), "Press the new button", the six kinds as pictures (A on
 * one opens its picker, L1 / R1 step through them from anywhere in the panel, as the old tabs did), how it fires as five
 * timing pictures, and on L2 / R2 "Trigger feel". A stick's page keeps its stick rows above its click's (study phase 3
 * rebuilds it). Level 2 ([open]): one kind's picker, or Trigger feel; B goes back to level 1 ([back]). Every value is
 * written as before (the old tabs' code, moved).
 */
@Composable
private fun BindPopup(
    sel: ArtCtl, look: PadLook, remap: PadRemap, open: BindPick?, cameBack: BindPick?, kbPage: Int, onPage: (Int) -> Unit, listening: Boolean,
    first: FocusRequester, slot: Int, onSlot: (Int) -> Unit, recording: Boolean, onRecord: () -> Unit,
    onPick: (BindPick) -> Unit, back: () -> Unit, onListen: () -> Unit, setTarget: (RemapTarget?) -> Unit, save: (PadRemap) -> Unit,
    resetHold: ResetHold, reset: () -> Unit, close: () -> Unit, dir: ThorButton? = null, stickPad: TabPad? = null,
    /** build 18 (GC10, gd-D16): something to reset (else no Put back button: [note] says Y found nothing) */
    canReset: Boolean = true, note: String? = null, macroUi: MacroUi = remember { MacroUi() },
    /** 1.5-beta3 step G (phase 3): a stick's level 2 ([PartPage.CLICK], STICK_FEEL, DIRECTIONS) and the one B came back from */
    page: PartPage? = null, pageBack: PartPage? = null, onPartPage: (PartPage) -> Unit = {},
    /** phase 6 (study W2d): the Touch picker's crosshair is up, and its page's state ([onStick]) */
    stickUp: Boolean = false, onStick: (Boolean) -> Unit = {}, preview: Boolean = false,
) {
    val g = LocalGlass.current
    // D-7: nor the button's popup that asked for it (review: not the side slot's read-only preview, it asks for nothing)
    if (!preview) DisposableEffect(Unit) { onDispose { TouchTaps.pageGone() } }
    val src = dir ?: sel.btn ?: return
    // 1.3: a D-pad direction edits like a button ("D-pad down becomes"). dev build 16 (WP6): in the tab's names
    val title = dir?.spoken(look)?.replaceFirstChar { it.uppercase() } ?: sel.title(look)   // a sentence start the lookup re-cases (L10n.Catalogue.recased)
    val fire = remap.fire[src] ?: Fire.NORMAL
    val onAlt = fire.hasAlt && slot == 1
    // the Shift layer is for buttons (while it's held the D-pad goes to Wayfinder as an axis, not presses)
    val shiftBtn = remap.shift?.takeIf { it != src && !src.isDpad }
    val onShift = shiftBtn != null && slot == 2
    val cur = ButtonPanelRules.edited(remap, src, slot)
    val stick = src == ThorButton.L3 || src == ThorButton.R3
    // a picker's title names the click of a stick ("R3 click becomes a key"; review fix: 5 words at most), else the button
    val part = ButtonPanelRules.pickerPart(stick, src.label(look), title)
    // while listening, only the listening matters: everything else fades, the hints go
    val rest = if (listening) Modifier.alpha(.35f) else Modifier
    // 1.5-beta3 step G (phase 3, study W3): a stick's panel says what the stick does, its one extra row; its feel, its
    // directions and its click are one row each (level 2). Its click's panel is the button panel below, as a direction's
    if (PartPanelRules.showsStick(stick, page)) {
        val side = if (src == ThorButton.L3) 0 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // (step G review: the mockup's title, "Right stick"; its click's row names R3)
            if (page == null) ModalHeader(PadRemap.STICK_NAMES[side], close, closeVisible = !listening,
                status = PartPanelRules.stickNow(if (side == 0) remap.jobL else remap.jobR, remap.asOtherName(side)),
                leading = { Spacer(Modifier.width(0.dp)) }) { ResetOrNote(listening, canReset, note, reset, resetHold, first) }
            else ModalHeader(PartPanelRules.stickPageTitle(PadRemap.STICK_NAMES[side], page), back, closeLabel = "Back",
                closeVisible = !listening, leading = { Spacer(Modifier.width(0.dp)) }) { ResetOrNote(listening, canReset, note, reset, resetHold, first) }
            val scroll = rememberScrollState()
            Column(Modifier.weight(1f, fill = false).scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward)
                .verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StickRows(src, remap, look, page, pageBack, first, save, stickPad, onPartPage)
            }
        }
        return
    }
    if (open != null) {
        // ── level 2: a kind's picker, or Trigger feel; Back (B) goes back to the button's panel ──
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalHeader(ButtonPanelRules.pickerTitle(part, open), back, closeLabel = "Back", closeVisible = !listening,
                leading = { Spacer(Modifier.width(0.dp)) }) {
                ResetOrNote(listening, canReset, note, reset, resetHold, first)
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (open) {
                    BindPick.BUTTON -> BadgePicker(src, cur, look, listening, first, onListen, setTarget,
                        guide = slot == 0 && src in PadRemap.GUIDE_SOURCES)   // 1.5-beta4 (H12 a): the press only, never A or B
                    BindPick.KEY -> Box(rest) { KeyboardTab(cur, kbPage, first, onPage, setTarget) }
                    BindPick.MOUSE -> Box(rest) { MousePicker(cur, first, setTarget) }
                    BindPick.TOUCH -> Box(rest) { TouchPicker(cur, first, setTarget, stickUp, onStick) }
                    BindPick.ACTION -> Box(rest) { ActionPicker((cur as? RemapTarget.Action)?.a, first) { setTarget(RemapTarget.Action(it)) } }
                    BindPick.MACRO -> MacroTab(cur, first, recording, onRecord, setTarget, macroUi)
                    // W4 (phase 2: today's rows, moved under one row of the panel; study phase 3 adds the travel bar)
                    BindPick.TRIGGER_FEEL -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Caption("Both triggers, in this game.")
                        GlassSwitchRow("All-or-nothing (no half press)", remap.digitalTriggers, { save(remap.copy(digitalTriggers = it)) },
                            Modifier.fillMaxWidth(), compact = true, focusRequester = first)
                        // phase 3 (study W4, G5): the travel bar, its start and full marks; it follows the rows
                        TriggerTravelPicture(remap.trigStart, remap.trigFull, remap.digitalTriggers)
                        if (!remap.digitalTriggers) TriggerRangeRows(remap) { save(it) }
                    }
                }
            }
        }
        return
    }
    // ── level 1: the button's panel ──
    // (a stick's click's panel too: its stick's rows are a level up since phase 3)
    val firstAt = ButtonPanelRules.firstAt(cameBack, false)
    val scroll = rememberScrollState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // dev build 17 (WP8): Close on the left with the hand's Back button; Put back (Y, or it, asks twice, dev build 16 S7)
        // build 18 (GC4, G15): "Back" for a D-pad direction's editor (B goes back to the D-pad popup), else "Close"
        // build 18 (GC10, ps-F13): the edited button once, in the title; Put back only with something to put back (gd-D16)
        // phase 3 (study W3): a stick's click is "Its click (R3) becomes", a level under its stick: Back (B) goes back to it
        ModalHeader(if (onShift) ButtonPanelRules.shiftTitle(part, shiftBtn!!.spoken(look)) else if (onAlt) ButtonPanelRules.altTitle(part, fire)
            else if (stick) PartPanelRules.clickTitle(src.label(look)) else "$title becomes", if (stick) back else close,
            closeLabel = if (dir != null || stick) "Back" else "Close", closeVisible = !listening,
            status = if (onAlt || onShift) "Now: ${cur?.short(look) ?: "nothing yet"}" else "Now: ${ButtonPanelRules.nowWords(cur?.short(look), remap.fire[src])}",
            leading = { Spacer(Modifier.width(0.dp)) }) {
            ResetOrNote(listening, canReset, note, reset, resetHold, first)
        }
        // 1.5-beta3 step M (polish): 6 dp between the rows (was 8): with the two picture rows on one line each, the panel fits
        // the top screen's side slot down to How it fires' names (they were cut at its bottom)
        Column(Modifier.weight(1f, fill = false).scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(ButtonPanelRules.ROW_GAP_DP.dp)) {
            // a long / double press button has two outputs: which one the panel edits (mockup W2: "Press: B", "Hold: Map")
            if (fire.hasAlt || shiftBtn != null) {
                val main = remap.buttons[src]?.short(look) ?: src.label(look)
                // the visible slots: its press, its 2nd action, its Shift layer (hold-to-shift: the same pickers)
                val slots = listOfNotNull(0, 1.takeIf { fire.hasAlt }, 2.takeIf { shiftBtn != null })
                GlassSegmentedControl(slots.map { s -> ButtonPanelRules.slotWords(s, fire, shiftBtn?.spoken(look), when (s) {
                    0 -> main
                    1 -> remap.alt[src]?.short(look) ?: "pick it"
                    else -> remap.shifted[src]?.short(look) ?: "pick it"
                }) }, slots.indexOf(slot), rest.fillMaxWidth(), collapse = false, captions = slots.map { s -> when (s) {
                    // b3zb (gc_words 1.3): players don't count ms; "layer" is jargon
                    0 -> "a quick press"
                    1 -> if (fire == Fire.LONG) "a long press" else "two quick presses"
                    else -> "with the Shift button"
                } }) { onSlot(slots[it]) }
            }
            // the big one: it listens (Home cancels, the Thor's Back gives Android Back)
            ListenRow("Press the new button", src, look, listening, Modifier.fillMaxWidth(),
                if (firstAt == ButtonPanelRules.First.LISTEN) first else null, onListen)
            // G2: what it becomes, six pictures; the filled one is what it is now. A opens that kind's picker; L1 / R1 too
            Row(rest, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("Becomes", Modifier.weight(1f))
                if (!listening) {
                    KeyHint(ThorButton.L1.label(ButtonNames.handLook) + " ‹", wide = true)
                    KeyHint("› " + ThorButton.R1.label(ButtonNames.handLook), wide = true)
                }
            }
            GlassSegmentedControl(ButtonPanelRules.KINDS.map { it.word }, ButtonPanelRules.KINDS.indexOf(ButtonPanelRules.kindOf(cur)),
                rest.fillMaxWidth(), collapse = false, focusRequester = if (firstAt == ButtonPanelRules.First.STRIP) first else null,
                pictures = picturesOf(ButtonPanelRules.KINDS.size) { i, s -> KindPicture(ButtonPanelRules.KINDS[i], s) }, oneLine = true) {
                onPick(ButtonPanelRules.KINDS[it])
            }
            // G3: how it fires, as timing pictures, on every kind (a key or a macro plays it too, as before on the Controller tab)
            FieldLabel(if (stick) "Its click fires" else "How it fires", rest)
            // 1.5-beta2 (Q11): the shift button's own page offers One press and Twice only ([ShiftRules.fires])
            val fires = Fire.values().filter { it in ShiftRules.fires(src == remap.shift) }
            // step M (polish): the names on one line ("One press", "Twice: 2nd" wrapped and were cut at the panel's bottom)
            GlassSegmentedControl(fires.map { it.label }, fires.indexOf(fire), rest.fillMaxWidth(), collapse = false,
                pictures = picturesOf(fires.size) { i, s -> FirePicture(fires[i], s) }, oneLine = true) { i ->
                val f = fires[i]
                save(remap.copy(fire = if (f == Fire.NORMAL) remap.fire - src else remap.fire + (src to f),
                    alt = if (f.hasAlt) remap.alt else remap.alt - src))
                onSlot(if (f.hasAlt) 1 else 0)
            }
            // 1.5-beta2 (Q11): why only two, and a way it fires that it no longer offers (set before it became the shift)
            if (src == remap.shift) Caption(ShiftRules.firesLine(remap.fire[src]), rest)
            // W4: the triggers' feel, one row (L2 / R2 only; both triggers, as before)
            if (src == ThorButton.L2 || src == ThorButton.R2) OpenRow(BindPick.TRIGGER_FEEL.word,
                if (remap.digitalTriggers) "all-or-nothing" else "starts at ${remap.trigStart} %, full at ${remap.trigFull} %", rest,
                if (firstAt == ButtonPanelRules.First.TRIGGERS) first else null) { onPick(BindPick.TRIGGER_FEEL) }
        }
    }
}

/** A stick's panel (1.5-beta3 step G, phase 3, study W3, W3a, W3b; mockup 7b): level 1 ([page] null) says what the stick does
 *  (six pictures), its one extra row, then "Stick feel ›" and "Its click (R3) ›"; level 2 is its feel (deadzone, full at,
 *  response, its inverts and swap) or the buttons its four directions press. b19 (GitHub #96): while this stick works as the
 *  other one, its inverts and swap do nothing: hidden (its shape stays, its drift is its own). On the other stick's feel a
 *  line says its inverts apply to both. Swap on ends the merge. Same stored values as the 1.3 page's rows. */
@Composable
private fun StickRows(src: ThorButton, remap: PadRemap, look: PadLook, page: PartPage?, back: PartPage?, first: FocusRequester,
                      save: (PadRemap) -> Unit, stickPad: TabPad?, onPage: (PartPage) -> Unit) {
    val side = if (src == ThorButton.L3) 0 else 1
    val j = if (side == 0) remap.jobL else remap.jobR
    when (page) {
        // ── W3a: the stick's feel ──
        PartPage.STICK_FEEL -> {
            if (side == 0) {
                StickShapeRows(remap.stickL, stickPad, first) { save(remap.copy(stickL = it)) }
                if (!remap.asOther(0)) {
                    GlassSwitchRow("Invert up / down", remap.invertLeftY, { save(remap.copy(invertLeftY = it)) }, Modifier.fillMaxWidth(), compact = true)
                    GlassSwitchRow("Invert left / right", remap.invertLeftX, { save(remap.copy(invertLeftX = it)) }, Modifier.fillMaxWidth(), compact = true)
                    GlassSwitchRow("Swap with the right stick", remap.swapSticks, { save(remap.withSwap(it)) }, Modifier.fillMaxWidth(), compact = true)
                }
                if (remap.asOther(1)) Caption("The right stick also moves the game's left stick: these inverts apply to both.")
            } else {
                StickShapeRows(remap.stickR, stickPad, first) { save(remap.copy(stickR = it)) }
                if (!remap.asOther(1)) {
                    GlassSwitchRow("Invert up / down", remap.invertRightY, { save(remap.copy(invertRightY = it)) }, Modifier.fillMaxWidth(), compact = true)
                    GlassSwitchRow("Invert left / right", remap.invertRightX, { save(remap.copy(invertRightX = it)) }, Modifier.fillMaxWidth(), compact = true)
                    GlassSwitchRow("Swap with the left stick", remap.swapSticks, { save(remap.withSwap(it)) }, Modifier.fillMaxWidth(), compact = true)
                }
                if (remap.asOther(0)) Caption("The left stick also moves the game's right stick: these inverts apply to both.")
            }
        }
        // ── W3b: the buttons its four directions press ──
        PartPage.DIRECTIONS -> DirectionRows(j, look, first) { save(remap.withStickJob(side, it)) }
        // ── W3: the stick's panel ──
        else -> {
            val at = PartPanelRules.stickFirst(back)
            val dirFocus = if (at == PartPanelRules.StickFirst.DIRECTIONS) first else null
            StickJobRows(remap, side, if (at == PartPanelRules.StickFirst.JOB) first else null, save, dirFocus) { onPage(PartPage.DIRECTIONS) }
            val inverted = if (side == 0) remap.invertLeftX || remap.invertLeftY else remap.invertRightX || remap.invertRightY
            OpenRow(PartPage.STICK_FEEL.word, PartPanelRules.feelWords(if (side == 0) remap.stickL else remap.stickR, inverted, remap.swapSticks),
                Modifier.helpKey(GameKeys.Sheet.STICK_FEEL), focus = if (at == PartPanelRules.StickFirst.FEEL) first else null) { onPage(PartPage.STICK_FEEL) }
            // its click: what it becomes now (and how it fires), its own panel a level down
            val click = remap.buttons[src]?.short(look) ?: "as usual"
            OpenRow("Its click (${src.label(look)})", click + (remap.fire[src]?.let { " · ${it.word}" } ?: ""),
                focus = if (at == PartPanelRules.StickFirst.CLICK) first else null) { onPage(PartPage.CLICK) }
            // build 18 (GC4): 20 words at most (PageWordsTest) — "the one set below if bigger" is the deadzone row's own line
            // b3zb (gc_words 1.4): no number, no jargon
            if (!j.isDefault) Caption("The game no longer sees this stick. Small moves near the middle are ignored, so drift does nothing.")
        }
    }
}

/** W3b (GitHub D#133): the stick's circle with the button each way presses, then each way's choice of the 12 buttons as
 *  badges (in the tab's names and Button colours), the focus on Up's. */
@Composable
private fun DirectionRows(j: StickJob, look: PadLook, first: FocusRequester, set: (StickJob) -> Unit) {
    val bs = j.buttons ?: return
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { StickDirectionsPicture(bs, look) }
    val names = StickJob.DIR_BUTTONS.map { it.printed }
    for ((i, dir) in listOf("Up", "Down", "Left", "Right").withIndex()) {
        GlassSegmentedControl(names, StickJob.DIR_BUTTONS.indexOf(bs[i]).coerceAtLeast(0), Modifier.fillMaxWidth(), label = dir,
            collapse = false, columns = 6, focusRequester = if (i == 0) first else null,
            pictures = picturesOf(names.size) { n, s -> BadgePicture(StickJob.DIR_BUTTONS[n], look, s) }) { n ->
            set(j.copy(buttons = bs.toMutableList().also { it[i] = StickJob.DIR_BUTTONS[n] }))
        }
    }
    Caption("Pushed past half way, the stick presses that button; diagonals press two.")
}

/**
 * 1.3 — the D-pad's page, laid out as the D-pad itself (a list of four rows wasn't ergonomic).
 * Each arm says what that direction does; PRESS the direction on the D-pad to change it (RemapScreen's
 * key handler), or touch it. 1.5-beta3 step G (phase 3, study W5, mockup 7b): stacked for the panel beside the drawing — the
 * cross (one line an arm), the whole D-pad as three pictures, Reset all four, the hint line; the D-pad's presses open a
 * direction, so a change of the whole D-pad by key brings its choice into view. b3zb (2026-11-29): L1 / R1 step the
 * whole D-pad (was X), X held resets all four (was Y twice), Y is help.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)   // b3zd W12: bringIntoViewRequester
@Composable
private fun DpadPopup(remap: PadRemap, first: FocusRequester, save: (PadRemap) -> Unit, focusDir: ThorButton? = null,
                      /** D-9: what X just said ("D-pad: nothing to reset"), in the header for 2.5 s */
                      note: String? = null,
                      /** b3zb: the page's hold (X held, or Reset all four held) and what it resets ([onResetFour]) */
                      resetHold: ResetHold, onResetFour: () -> Unit = {},
                      /** b3zb: the help key opens a sheet here (the hint line says it) */
                      help: Boolean = false,
                      /** b3zc W12: L1 / R1 stepped the whole D-pad (a count): its choice takes the ring (it stayed on ↑, out of view) */
                      wholeStepped: Int = 0,
                      /** b4c device pass (R6): shown beside the drawing (the top screen's side slot): only there may its title fold */
                      beside: Boolean = false,
                      onEdit: (ThorButton) -> Unit, onClose: () -> Unit) {
    val g = LocalGlass.current
    // build 18 (GC2, G04): [first] on the direction whose editor just closed ([focusDir]), else Up
    fun firstOn(d: ThorButton) = first.takeIf { d == (focusDir ?: ThorButton.UP) }
    val scroll = rememberScrollState()
    val wholeFocus = remember { FocusRequester() }
    val wholeView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var wholeIn by remember { mutableStateOf(false) }
    // b3ze W12: L1 / R1 ask the row for the ring only from outside it (from the cross: its enter lands on the choice). With the
    // ring inside, the row moves it to the new choice itself; a second request here went to Compose's position pick one frame
    // later and took the ring back to "Swapped" while the check moved ([PartPanelRules.dpadStepAsksTheRow])
    LaunchedEffect(wholeStepped) {
        if (wholeStepped <= 0) return@LaunchedEffect
        val inRow = wholeIn                                   // read at the key, before any move
        val asks = PartPanelRules.dpadStepAsksTheRow(inRow)
        android.util.Log.w("ThorW12", "step $wholeStepped mode=${remap.dpadMode} inRow=$inRow -> ${if (asks) "ask the row" else "the row moves it"}")
        if (asks) wholeFocus.requestAfterLayout()
    }
    // b3zd W12: the whole row in view once the ring is in it. b3ze W12: and after each L1 / R1 (one scroll, the last one: the
    // old scroll to the page's end and the option's own bring pulled the page apart and cut "stick too"), a frame after the
    // option's own bring (this rect holds it), with room past the edge fade ([PartPanelRules.dpadRowMarginPx])
    val rowBox = remember { intArrayOf(0, 0) }
    val viewH = remember { intArrayOf(0) }
    val titleH = remember { intArrayOf(0) }
    val density = LocalDensity.current
    // 1.5-beta4 (R6, H18 b): no room for the title with the row (the top screen's side panel): it folds into the hint
    // line, which already says "L1 R1 whole D-pad". Once folded it stays for this opening ([PartPanelRules.dpadTitleFolds])
    // b4c device pass (R6): only [beside] the drawing; the bottom screen's panel keeps it (the bring below keeps it in view)
    var titleFolded by remember { mutableStateOf(false) }
    val foldCheck = {
        if (!titleFolded && with(density) { PartPanelRules.dpadTitleFolds(rowBox[1], titleH[0] + 8.dp.roundToPx(), viewH[0],
                app.wayfinder.ui.FOCUS_VIEW_MARGIN.toPx(), beside) }) titleFolded = true
    }
    LaunchedEffect(wholeIn, remap.dpadMode) {
        if (!wholeIn) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        // b3zf W12: the page's bring is the only one for the row (its options bring nothing themselves: LocalOwnFocusBring
        // below): a stop of the full view's height when the row and its margins don't fit (the top screen's side panel)
        // R6: a folded title is no title (its last height stays in titleH)
        val (top, bottom) = with(density) { PartPanelRules.dpadRowBring(rowBox[1], if (titleFolded) 0 else titleH[0] + 8.dp.roundToPx(), viewH[0],
            app.wayfinder.ui.FOCUS_VIEW_MARGIN.toPx(), 16.dp.toPx().toInt()) }
        runCatching { wholeView.bringIntoView(androidx.compose.ui.geometry.Rect(0f, top, rowBox[0].toFloat(), bottom)) }
    }
    // R6: the page's own size comes after its parts' (the view, the title, the row), so the fold reads them all
    Column(Modifier.onSizeChanged { foldCheck() }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // dev build 17 (WP8): Close on the left; the popup opens on the Up arm ([first]). Build 18 (GC4, G15 / gd-D18): "Close"
        // (it is a top popup: B closes it), the short subtitle
        ModalHeader("D-pad", onClose, subtitle = "Press a direction to change it.", status = note)
        Column(Modifier.weight(1f, fill = false).onSizeChanged { viewH[0] = it.height }
            .scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward)
            // b3zf W12: room under the last row for the focus ring (it was clipped flat at the page's end)
            .verticalScroll(scroll).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // the cross (build 18, gd-D18: its arms alone — the empty middle keeps its shape, no typed ✚)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Spacer(Modifier.weight(1f)); DirArm(ThorButton.UP, remap, Modifier.weight(1f), firstOn(ThorButton.UP)) { onEdit(it) }; Spacer(Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DirArm(ThorButton.LEFT, remap, Modifier.weight(1f), firstOn(ThorButton.LEFT)) { onEdit(it) }
                    Spacer(Modifier.weight(1f))
                    DirArm(ThorButton.RIGHT, remap, Modifier.weight(1f), firstOn(ThorButton.RIGHT)) { onEdit(it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Spacer(Modifier.weight(1f)); DirArm(ThorButton.DOWN, remap, Modifier.weight(1f), firstOn(ThorButton.DOWN)) { onEdit(it) }; Spacer(Modifier.weight(1f))
                }
            }
            // the whole D-pad (b3zb: L1 / R1 step it, was X). 1.5-beta4 (R6): folded into the hint line where it can't show
            if (!titleFolded) Row(Modifier.onSizeChanged { titleH[0] = it.height }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel("The whole D-pad", Modifier.weight(1f))
                KeyHint("${ThorButton.L1.label(ButtonNames.handLook)} ${ThorButton.R1.label(ButtonNames.handLook)}", wide = true)
            }
            // 1.5-beta3 (GitHub D#132, GAME_CONTROLS_STUDY step 0): one choice over the one stored value; X cycles it. Phase 3
            // (study W5): three pictures, the cross alone, the cross and the stick trading places, the cross with the stick
            // b3zb (gc_words 1.5): its captions say with what ("Swapped" alone didn't; they were never passed)
            // b3zc W12: its captions on up to 2 lines ("with the left st…" was cut); L1 / R1 bring the ring here
            // b3zd W12: the ring coming into the row brings the whole row into view (the focused option alone did: the taller
            // "Also the stick" stayed cut at the panel's edge on the top screen)
            // b3zf W12: its options leave the bring to the page (above): an option's own, with 24 dp past its top, came after
            // the page's on L1 to "As usual" and moved the page ~20 px, "stick too" under the bottom fade
            androidx.compose.runtime.CompositionLocalProvider(app.wayfinder.ui.LocalOwnFocusBring provides false) {
            GlassSegmentedControl(DpadWhole.LABELS, remap.dpadMode, Modifier.fillMaxWidth().bringIntoViewRequester(wholeView)
                .onSizeChanged { rowBox[0] = it.width; rowBox[1] = it.height }
                .onFocusChanged { wholeIn = it.hasFocus }, collapse = false, captions = DpadWhole.CAPTIONS,
                pictures = picturesOf(DpadWhole.LABELS.size) { i, s -> DpadWholePicture(i, s) }, focusRequester = wholeFocus,
                captionLines = DpadWhole.CAPTION_LINES) {
                save(remap.withDpad(it))
            }
            }
            val changed = PadRemap.DIRS.filter { remap.buttons.containsKey(it) || remap.fire.containsKey(it) }
            // dev build 17 (WP8): it removes up to four changes. 1.5-beta3 b3zb (2026-11-29): held (X anywhere on this
            // page, or the button: touch, A) for GameKeys.RESET_HOLD_MS, the ring around its X badge fills (was Y twice)
            if (changed.isNotEmpty()) HoldButton("Reset all four", resetHold, GameKeys.Hold.DPAD_ALL, onResetFour,
                { resetHold.short(GameKeys.Hold.DPAD_ALL) }, Modifier.fillMaxWidth())
        }
        // build 18 (GC4, G14): the hand's buttons drawn as badges (A7 tokens); B goes back to the drawing (one level)
        // b3zc W12: one line, lowered to fit ([app.wayfinder.ui.oneLineSp], as U29's touch line): it wrapped between "Y" and "help"
        val hintStyle = MaterialTheme.typography.labelMedium
        val hintSp = remember(help) { mutableStateOf(hintStyle.fontSize.value) }
        HandGlyphText(PartPanelRules.dpadHint(Say.key(ThorButton.L1), Say.key(ThorButton.R1), Say.keyMenu(ThorButton.Y).takeIf { help }, Say.keyMenu(ThorButton.B)),
            color = g.textTertiary, style = hintStyle.copy(fontSize = hintSp.value.sp), maxLines = PartPanelRules.DPAD_HINT_LINES, overflow = TextOverflow.Ellipsis,
            onTextLayout = { r ->
                val next = app.wayfinder.ui.oneLineSp(hintSp.value, r.multiParagraph.intrinsics.maxIntrinsicWidth, r.layoutInput.constraints.maxWidth.toFloat())
                if (next < hintSp.value) hintSp.value = next
            })
    }
}

/** One arm of the D-pad page: its arrow and what it does now, one line (accent = changed); its name is TalkBack's. */
@Composable
private fun DirArm(d: ThorButton, remap: PadRemap, modifier: Modifier, focus: FocusRequester? = null, onEdit: (ThorButton) -> Unit) {
    val g = LocalGlass.current
    val t = remap.buttons[d]; val f = remap.fire[d]
    val on = t != null || f != null
    val arrow = when (d) { ThorButton.UP -> "↑"; ThorButton.DOWN -> "↓"; ThorButton.LEFT -> "←"; else -> "→" }
    val name = when (d) { ThorButton.UP -> "Up"; ThorButton.DOWN -> "Down"; ThorButton.LEFT -> "Left"; else -> "Right" }
    val does = ButtonPanelRules.nowWords(t?.short(currentLook()), f)
    // dev build 17 (WP8): the filled arm is a "changed" mark (a status, like the drawing's tags) — not the selected look
    FocusableGlass(onClick = { onEdit(d) }, radius = Radii.Row, modifier = modifier.semantics { contentDescription = tr(name) + ": " + tr(does) },
        focusRequester = focus) {
        Row(Modifier.fillMaxWidth().height(44.dp).then(if (on) Modifier.padding(2.dp).background(g.accent, RoundedCornerShape(Radii.inset(Radii.Row))) else Modifier)
            // 1.5-beta3 (O-SA3): room for "← as usual" on the bottom screen's narrow panel
            .padding(horizontal = PartPanelRules.DIR_ARM_PAD_DP.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PartPanelRules.DIR_ARM_GAP_DP.dp, Alignment.CenterHorizontally)) {
            Text(arrow, color = if (on) g.onAccent else g.textPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            GlyphText(does, color = if (on) g.onAccent.copy(alpha = .9f) else g.textSecondary,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 1.3 — a stick's job: itself, or the mouse / wheel / 4 keys (Wayfinder plays it; the game sees it centred). b19 (GitHub
 *  #96): or the other stick ("Like left" on the right stick's page, [side] 1): both sticks then move that one of the game's,
 *  the one pushed further wins ([PadRemap.withAsOther]). 1.5-beta3 step G (phase 3, study W3, Q8): six pictures in the
 *  order Stick, Mouse, Scroll, Flick, Like the other, 4 directions; with 4 directions › Buttons, "Directions ›" ([onDirections]). */
@Composable
private fun StickJobRows(remap: PadRemap, side: Int, first: FocusRequester? = null, save: (PadRemap) -> Unit,
                         dirFocus: FocusRequester? = null, onDirections: () -> Unit = {}) {
    FieldLabel("What the stick does")
    val j = if (side == 0) remap.jobL else remap.jobR
    val set = { job: StickJob -> save(remap.withStickJob(side, job)) }
    val other = if (side == 1) "left" else "right"
    val merged = remap.asOther(side)
    val jobs = PartPanelRules.JOBS
    val now = PartPanelRules.jobOf(j, merged)
    GlassSegmentedControl(jobs.map { PartPanelRules.jobWord(it, side) }, jobs.indexOf(now), Modifier.fillMaxWidth(), collapse = false,
        // b3za (Z4-F3): the names on one line, as How it fires (step M): "4 directions" read "4 direct…", "Like left" wrapped.
        // b3zc (U07): six cells in a side panel left "4 directi…" cut even at the smallest size: two rows of three
        columns = PartPanelRules.JOB_COLUMNS,
        focusRequester = first, pictures = picturesOf(jobs.size) { i, s -> StickJobPicture(jobs[i], s) }, oneLine = true) { i ->
        when (val u = PartPanelRules.useOf(jobs[i])) {
            null -> save(remap.withAsOther(side, true))
            StickUse.STICK -> set(StickJob())
            else -> set(j.copy(use = u))
        }
    }
    PartPanelRules.jobLine(now)?.let { Caption(it) }
    when (j.use) {
        // b18h: Pointer speed is one name and one scale (Say.POINTER_SPEED; the trackpad's is the same curve, PointerSpeed)
        StickUse.MOUSE, StickUse.SCROLL -> Stepper(if (j.use == StickUse.MOUSE) Say.POINTER_SPEED else "Scroll speed", "${j.speed}",
            { set(j.copy(speed = (j.speed - 1).coerceAtLeast(1))) }, { set(j.copy(speed = (j.speed + 1).coerceAtMost(10))) })
        // 1.5-beta3 (GitHub D#133): or four controller buttons, one per direction (phase 3: on their own page, W3b)
        StickUse.KEYS -> {
            GlassSegmentedControl(listOf("Arrow keys", "W A S D", "Buttons"), if (j.buttons != null) 2 else if (j.wasd) 1 else 0, Modifier.fillMaxWidth().helpKey(GameKeys.Sheet.STICK_KEYS),
                collapse = false, captions = listOf("↑ ↓ ← →", "PC games", "you pick")) {
                set(if (it == 2) j.copy(buttons = j.buttons ?: StickJob.FACE) else j.copy(wasd = it == 1, buttons = null))
            }
            j.buttons?.let { bs -> OpenRow(PartPage.DIRECTIONS.word, PartPanelRules.directionsWords(bs), focus = dirFocus, onClick = onDirections) }
        }
        // 1.5-beta3 (GitHub D#117): flick stick
        StickUse.FLICK -> {
            // b3zb (gc_words 1.4): px means nothing to a player; the line says how to set it. Slice 4: its help key opens the
            // stick's sheet at Flick
            Box(Modifier.helpKey(GameKeys.Sheet.FLICK)) {
                Stepper("Full turn", "${j.turn}", { set(j.copy(turn = StickJob.TURN_STEPS.lastOrNull { it < j.turn } ?: j.turn)) }) {
                    set(j.copy(turn = StickJob.TURN_STEPS.firstOrNull { it > j.turn } ?: j.turn)) }
            }
            Caption("Set it so one circle of the stick turns you all the way round.")
            Caption("Point the stick to turn that way at once; rotate it to keep turning. For games aimed with the mouse.")
        }
        StickUse.STICK -> {}
    }
    // b19 (GitHub #96): the game's other stick rests (a game that also uses it loses it: the caption says where it goes)
    if (merged) Caption("Both sticks move the game's $other stick; the one pushed further wins. Invert it on the $other stick's feel.")
}

@Composable
private fun ActionPicker(current: ThorAction?, first: FocusRequester, onPick: (ThorAction) -> Unit) {
    // build 18: not "Nothing" (a combo's action) — a button's own "Nothing" is on the Controller tab. Nor "Turn Wayfinder off"
    // (review): one press of a game button, no second press to confirm
    val actions = ThorAction.values().filter { ActionRegistry.isImplemented(it) && it != ThorAction.BACK && it != ThorAction.OPEN &&
        it != ThorAction.NOTHING && it != ThorAction.WAYFINDER_OFF }
    // 1.5-beta3 step G (phase 2, study W2e / R10): in Add a combo's groups ([comboGroupsOf]), one column, title and line; the
    // focus on the current one (else the first)
    val groups = remember { comboGroupsOf(actions) }
    val target = current?.takeIf { it in actions } ?: groups.firstOrNull()?.second?.firstOrNull()
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for ((group, list) in groups) {
            SectionHeader(group)
            // dev build 17 (WP8): an option with its line, text on the left
            for (a in list) GlassOption(a.title, a == current, { onPick(a) }, Modifier.fillMaxWidth(), caption = a.description,
                align = Alignment.Start, focusRequester = if (a == target) first else null)
        }
    }
}

/** dev build 16 (WP6): [name] = the tab's controller ([pad]: a connected one — its own parts listed too, no Thor gyro). */
/** Changes (study W12, mockup 7b's "Changes · Put all back"): Reset all first ([onPutAllBack]; b3zb: held, the button or X,
 *  the page's [resetHold]; a controller's tab with nothing of its own says so instead: [nothingOwn]), then one row per change
 *  (a second press removes it). [fromMore]: opened from Game settings, B goes back there ("Back"). */
@Composable
private fun ChangesPanel(remap: PadRemap, first: FocusRequester, save: (PadRemap) -> Unit, name: String, pad: Boolean,
                         nothingOwn: String?, resetHold: ResetHold, fromMore: Boolean, onPutAllBack: () -> Unit, onClose: () -> Unit) {
    val look = currentLook()
    // D-pass INP-070: a removed row's place keeps the ring (the next change, or the one before when it was the last)
    // b3y (T11, R2 F3): the popup's [first] is the first change row's (it opened on Put all back, one Up above it now)
    val keep = remember(first) { ChangeFocus(first) }
    LaunchedEffect(remap) { keep.refocus() }
    @Composable fun row(text: String, onRemove: () -> Unit) = keep.next().let { (i, fr) -> ChangeRow(text, fr) { keep.removed = i; onRemove() } }
    // build 18 (GC10, gd-D11): the popup fades at an edge with more beyond
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // dev build 17 (WP8, critique F7): the popup opens on its first change — on Back only when it has none
        // build 18 (GC4, G15): a top popup — "Close". Phase 4: titled with its count ("3 changes"); "Back" when B goes back to
        // Game settings
        ModalHeader(GameSettingsRules.changesTitle(remap.changes), onClose, closeLabel = if (fromMore) "Back" else "Close",
            closeFocus = first.takeIf { remap.isEmpty })
        keep.begin()
        if (remap.isEmpty) EmptyState(GameWords.nothingChanged(name, pad))
        else Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // 1.5-beta3 step G (phase 4, W12): Put all back, first (today's Game settings › Reset all: the same write)
        if (nothingOwn != null) Caption(nothingOwn)
        else HoldButton(GameSettingsRules.PUT_ALL_BACK, resetHold, GameKeys.Hold.ALL, onPutAllBack, { resetHold.short(GameKeys.Hold.ALL) },
            Modifier.fillMaxWidth())
        remap.buttons.forEach { (b, t) -> row("${b.label(look)}  →  ${t.short(look)}") { save(remap.copy(buttons = remap.buttons - b)) } }
        remap.fire.forEach { (b, f) -> row("${b.label(look)}: ${f.word}") { save(remap.copy(fire = remap.fire - b)) } }
        // a controller's own parts (SL / SR, its Home going to the game) and how its reader fires them
        remap.pads.forEach { (c, d) -> row("${partName(c, look)}  →  ${remap.partTarget(c)?.short(look) ?: PadRemap.partWord(d, look)}") { save(remap.withPart(c, null)) } }
        remap.padFire.forEach { (c, _) -> remap.partFire(c)?.let { f -> row("${partName(c, look)}: ${f.word}") { save(remap.withPartFire(c, null)) } } }
        if (remap.swapSticks) row("Sticks swapped") { save(remap.copy(swapSticks = false)) }
        // b19 (GitHub #96): "Right stick  →  Left stick" (its remove: each stick its own again)
        for (side in 0..1) remap.asOtherName(side)?.let { to -> row("${PadRemap.STICK_NAMES[side]}  →  $to") { save(remap.withAsOther(side, false)) } }
        if (remap.invertLeftY) row("Left stick inverted") { save(remap.copy(invertLeftY = false)) }
        if (remap.invertRightY) row("Right stick inverted") { save(remap.copy(invertRightY = false)) }
        if (remap.invertLeftX) row("Left stick: left / right inverted") { save(remap.copy(invertLeftX = false)) }
        if (remap.invertRightX) row("Right stick: left / right inverted") { save(remap.copy(invertRightX = false)) }
        if (remap.dpadStick) row("D-pad ↔ left stick") { save(remap.withDpad(0)) }
        if (remap.dpadAlso) row("D-pad also moves the left stick") { save(remap.withDpad(0)) }       // 1.5-beta3 (D#132)
        if (remap.digitalTriggers) row("Triggers all-or-nothing") { save(remap.copy(digitalTriggers = false)) }
        if (!pad && remap.gyro.isOn) row("Gyro: ${remap.gyro.summary()}") { save(remap.copy(gyro = GyroSettings())) }
        fun shape(s: StickShape) = listOfNotNull("deadzone ${s.dead} %".takeIf { s.dead != 0 }, "full at ${s.full} %".takeIf { s.full != 100 },
            listOf("", "precise centre", "fast")[s.curve.coerceIn(0, 2)].ifEmpty { null }).joinToString(" · ")
        if (!remap.jobL.isDefault) row("Left stick  →  ${remap.jobL.summary}") { save(remap.copy(jobL = StickJob())) }
        if (!remap.jobR.isDefault) row("Right stick  →  ${remap.jobR.summary}") { save(remap.copy(jobR = StickJob())) }
        if (!remap.stickL.isDefault) row("Left stick: ${shape(remap.stickL)}") { save(remap.copy(stickL = StickShape())) }
        if (!remap.stickR.isDefault) row("Right stick: ${shape(remap.stickR)}") { save(remap.copy(stickR = StickShape())) }
        if (remap.trigRanged) row("Triggers: starts at ${remap.trigStart} %, full at ${remap.trigFull} %") { save(remap.copy(trigStart = 0, trigFull = 100)) }
        remap.shift?.let { sh ->
            row("Shift button: ${sh.spoken(look)}") { save(remap.copy(shift = null, shifted = emptyMap())) }
            remap.shifted.forEach { (b, t) -> row("${sh.spoken(look)} held + ${b.spoken(look)}  →  ${t.short(look)}") { save(remap.copy(shifted = remap.shifted - b)) } }
        }
        // b3zb (gc_words 1.7): the second job's row in the panel titles' words ("A held", "A pressed twice")
        remap.alt.forEach { (b, t) -> row("${ButtonPanelRules.altTitle(b.label(look), remap.fire[b] ?: Fire.LONG)}  →  ${t.short(look)}") { save(remap.copy(alt = remap.alt - b)) } }
        remap.chords.forEach { c -> row("${c.a.label(look)} + ${c.b.label(look)}  →  ${c.target.short(look)}") { save(remap.copy(chords = remap.chords - c)) } }
        }
        keep.end()
    }
}

/** D-pass INP-070 (pure, JVM test): after a change row is removed ([removed], its place among the rows), the row that keeps
 *  the ring among the [left] rows drawn now: the one in its place, the one before when it was the last; -1 = none left (the
 *  header's Close has it). Two changes, one removed: the popup had no ring and Up / Down did nothing. */
object ChangeRows {
    fun focusAfterRemove(removed: Int, left: Int): Int = if (left <= 0 || removed < 0) -1 else minOf(removed, left - 1)
    /** b3y (T11, R4): the last row was removed ([removed] ≥ 0, none [left]): the header's Close takes the ring (asked for:
     *  nothing did, so no ring showed). */
    fun closeAfterRemove(removed: Int, left: Int): Boolean = removed >= 0 && left <= 0
}

/** D-pass INP-144 / 145 (pure, JVM test): what the macro tab's step editor puts side by side in [widthDp]. The top screen's
 *  popup (about 300 dp) squeezed the two steppers (no names, a "+" a few dp wide) and cut the Add row ("+ L…", "Cle…"). */
data class MacroFit(val steppersSideBySide: Boolean, val buttonsPerRow: Int) {
    companion object {
        /** A [Stepper]: its name ("Then wait") + − (46) + value (54) + "+" (46) and its 6 dp gaps. */
        const val STEPPER_DP = 72 + 46 + 54 + 46 + 3 * 6
        /** The gap between the two steppers. */
        const val STEPPER_GAP_DP = 12
        /** A compact button's longest words here ("+ Right click", "Remove step") and its 10 dp sides. */
        const val BUTTON_DP = 112
        const val GAP_DP = 6
        /** "Add" before its buttons (the narrow layout's second row is indented as much). */
        const val ADD_LABEL_DP = 40
        /** Earlier, Later, Remove step. */
        const val STEP_BUTTONS = 3
        /** + Key, + Left click, + Right click, Clear all. */
        const val ADD_BUTTONS = 4

        fun of(widthDp: Float): MacroFit = MacroFit(
            steppersSideBySide = widthDp >= 2 * STEPPER_DP + STEPPER_GAP_DP,
            buttonsPerRow = ((widthDp - ADD_LABEL_DP) / (BUTTON_DP + GAP_DP)).toInt().coerceAtLeast(1))
    }
}

/** The change rows' focus by their place, counted on each draw ([begin], [next] per row, [end]): [ChangeRows]. */
private class ChangeFocus(private val first: FocusRequester) {
    /** b3y (T11): the first row's is the popup's [first]; with no row left, [first] is the header's Close ([ChangesPanel]). */
    private val reqs = arrayListOf(first)
    private var drawing = 0
    private var drawn = 0
    /** The place of the row just removed (its second press), -1 = none. */
    var removed = -1
    fun begin() { drawing = 0 }
    fun next(): Pair<Int, FocusRequester> { val i = drawing++; while (reqs.size <= i) reqs += FocusRequester(); return i to reqs[i] }
    fun end() { drawn = drawing }
    suspend fun refocus() {
        val r = removed.also { removed = -1 }
        val t = ChangeRows.focusAfterRemove(r, drawn)
        if (t >= 0) reqs[t].requestAfterLayout()
        else if (ChangeRows.closeAfterRemove(r, drawn)) first.requestAfterLayout()
    }
}

@Composable
private fun PresetsPanel(pkg: String, remap: PadRemap, first: FocusRequester, save: (PadRemap) -> Unit, xboxFace: () -> Unit, onClose: () -> Unit) {
    // dev build 16 (WP6): the buttons as the tab's controller calls them (RetroArch's "Hold Create + R1" on a DualSense)
    val words = GameWords.presets(currentLook())
    val others = remember { AppConfigStore.configured().filter { it != pkg && AppConfigStore.get(it).remap != null } }
    // build 18 (GC10, gd-D11): the popup fades at an edge with more beyond
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // dev build 17 (WP8, critique F7): Back on the left; the popup opens on its first preset
        ModalHeader("Presets", onClose, closeLabel = "Back")
        // was "Swap A ↔ B and X ↔ Y" as four remaps: the same thing as the face-button switch,
        // under a second name — now it IS that switch (naming pass 2026-09-25)
        GlassButton(words.face, { xboxFace(); onClose() }, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT, focusRequester = first)
        GlassButton("Swap the sticks", { save(remap.withSwap(true)); onClose() }, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
        // round 8: emulator hotkeys — only what each emulator does BY DEFAULT on
        // Android (researched with sources 2026-09-25: RetroArch's keyboard table; the others only open
        // their menu with Back). Chords: Select held + a button; those two wait 60 ms before the game.
        val app = GameProfiles.pkgOf(pkg)
        if (app.startsWith("com.retroarch")) {
            FieldLabel("RetroArch hotkeys: RetroArch's own default keys, nothing to set up in RetroArch")
            GlassButton(words.retroArch, {
                save(remap.copy(shift = ThorButton.SELECT, shifted = remap.shifted + EmuPresets.retroArch)); onClose()
            }, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
            Caption(words.retroArchNote)
        } else if (EmuPresets.menuByBack.any { app.startsWith(it) }) {
            FieldLabel("Emulator menu")
            GlassButton(words.emuMenu, {
                save(remap.copy(shift = ThorButton.SELECT, shifted = remap.shifted + (ThorButton.START to EmuPresets.menuTarget))); onClose()
            }, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
            Caption("This emulator has no default save, load or fast-forward keys: set them in its own settings, on any button.")
        }
        GlassButton("Triggers all-or-nothing", { save(remap.copy(digitalTriggers = true)); onClose() }, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
        // 1.3: browsers and apps with a cursor (GitHub #9)
        FieldLabel("Web browsing and apps with a cursor")
        GlassButton(words.web, {
            // B → Android Back: Firefox keeps the pad's B for the web's gamepad API, so B did nothing there (1.3 test)
            // b19 (GitHub #96): both sticks get a job, so a merge from either ends ([PadRemap.withStickJob])
            save(remap.withStickJob(0, StickJob(StickUse.MOUSE)).withStickJob(1, StickJob(StickUse.SCROLL)).copy(
                buttons = remap.buttons + (ThorButton.A to RemapTarget.Mouse(0)) + (ThorButton.X to RemapTarget.Mouse(1)) +
                    (ThorButton.B to RemapTarget.Action(ThorAction.BACK)))); onClose()
        }, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
        Caption("The D-pad still moves between links. While Wayfinder Keyboard is open, the controller types and these changes pause.")
        if (others.isNotEmpty()) {
            FieldLabel("Copy from another app")
            val pm = LocalContext.current.packageManager
            others.forEach { o -> key(o) {
                val name = remember(o) { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(o, 0)).toString() }.getOrDefault(o) }
                val text = "$name  ·  ${(AppConfigStore.get(o).remap?.changes ?: 0).let { if (it == 1) "1 change" else "$it changes" }}"
                val copy = { AppConfigStore.get(o).remap?.let { save(it) }; onClose() }
                // dev build 17 (WP8): over changes of its own, it replaces them — two presses
                if (remap.isEmpty) GlassButton(text, copy, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
                else ConfirmButton(text, "Press again to replace your ${remap.changes} changes", copy, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
            } }
        } else EmptyState("Copy from another app: none has changes yet.")
    }
}



// ── the gyro popup ─────────────────────────────────────────────

private val VSCALE_STEPS = listOf(.5f, .6f, .7f, .8f, .9f, 1f, 1.1f, 1.2f, 1.3f, 1.4f, 1.5f)
private val DZ_STEPS = listOf(0, 5, 10, 15, 20, 25, 30, 40)

private fun <T : Comparable<T>> List<T>.step(cur: T, up: Boolean): T {
    val i = indexOfFirst { it >= cur }.let { if (it < 0) size - 1 else it }
    return this[(if (up) (if (this[i] > cur) i else i + 1) else i - 1).coerceIn(0, size - 1)]
}

/** The Thor's gyro (1.5-beta3 step G, phase 3, study W6, W6a; mockup 7b). Level 1 ([page] null): the live dot, what it moves
 *  and when it works as pictures (its button, the chosen one's sentence), Speed and Steadiness up front, "More feel ›",
 *  Calibrate. Level 2 ([PartPage.GYRO_FEEL], "More feel"): up / down speed and invert, left / right comes from, the still
 *  zone, the game's stick deadzone. The live preview runs on both levels. Same stored values ([GyroSettings]). */
@Composable
private fun GyroPopup(gyro: GyroSettings, listening: Boolean, first: FocusRequester, layerOn: Boolean,
                      onListen: () -> Unit, set: (GyroSettings) -> Unit, resetHold: ResetHold, reset: () -> Unit, pkg: String? = null,
                      canReset: Boolean = true, note: String? = null, close: () -> Unit,
                      page: PartPage? = null, pageBack: PartPage? = null, onPage: (PartPage) -> Unit = {}, back: () -> Unit = close,
                      /** step G review: the side slot's read-only preview (no live reading: the engine is left alone) */
                      preview: Boolean = false) {
    val g = LocalGlass.current
    val rest = if (listening) Modifier.alpha(.35f) else Modifier
    // live preview: the engine reads the gyro for these settings while the popup is open (sends nothing)
    var liveX by remember { mutableStateOf(0f) }; var liveY by remember { mutableStateOf(0f) }; var liveOn by remember { mutableStateOf(false) }
    var calib by remember { mutableStateOf<String?>(null) }
    if (!preview) DisposableEffect(gyro) {
        GyroEngine.onLive = { x, y, on -> liveX = x; liveY = y; liveOn = on }
        GyroEngine.setPreview(gyro)
        onDispose { GyroEngine.setPreview(null); GyroEngine.onLive = null }
    }
    val scroll = rememberScrollState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // dev build 17 (WP8): Close on the left; Reset shares Y's two presses
        if (page == PartPage.GYRO_FEEL) ModalHeader(PartPanelRules.GYRO_FEEL_TITLE, back, closeLabel = "Back", closeVisible = !listening,
            leading = { Spacer(Modifier.width(0.dp)) }) { ResetOrNote(listening, canReset, note, reset, resetHold, first) }
        else ModalHeader(NavCards.GC_GYRO.title, close, closeVisible = !listening, status = "Now: ${gyro.summary()}", leading = {
            Box(Modifier.size(32.dp).border(2.5.dp, g.accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.ScreenRotation, null, tint = g.accent, modifier = Modifier.size(18.dp))
            }
        }) {
            ResetOrNote(listening, canReset, note, reset, resetHold, first)          // build 18 (GC10, gd-D16)
        }
        // dev build 17 (WP11): its two places from the registry (one was dead: the card left More options)
        if (!layerOn) GlassNotice("Gyro needs Game controls on here: ${Say.path(NavCards.GC_APP_LAYER, from = NavPages.GAME)}, or " +
            "${Say.path(NavCards.LAYER, inWayfinder = true)}.", NoticeKind.DANGER, Modifier.fillMaxWidth())
        // the live dot (mockup W6: in the panel, under its header): move the Thor
        if (gyro.isOn) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.size(40.dp).background(g.recess.copy(alpha = .05f), RoundedCornerShape(Radii.Chip))) {
                val c = Offset(size.width / 2, size.height / 2)
                drawCircle(g.accent.copy(alpha = .25f), size.width * .42f, c, style = Stroke(2f))
                drawCircle(if (liveOn) g.accent else g.textTertiary, 5f * density,
                    Offset(c.x + liveX * size.width * .42f, c.y + liveY * size.height * .42f))
            }
            Text(PartPanelRules.liveWords(liveOn, gyro), color = if (liveOn) g.accent else g.textSecondary,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f, fill = false).scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward)
            .verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (page == PartPage.GYRO_FEEL) {
                // ── W6a: More feel ──
                Column(Modifier.focusRequester(first).then(rest), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (gyro.mode != GyroMode.LEFT_STICK) {
                        Stepper("Up / down speed", "×${"%.1f".format(gyro.vScale)}", { set(gyro.copy(vScale = VSCALE_STEPS.step(gyro.vScale, false))) }) {
                            set(gyro.copy(vScale = VSCALE_STEPS.step(gyro.vScale, true))) }
                        GlassSwitchRow("Invert up / down", gyro.invertY, { set(gyro.copy(invertY = it)) }, Modifier.fillMaxWidth(), compact = true)
                    }
                    FieldLabel("Left / right comes from")
                    GlassSegmentedControl(GyroAxis.values().map { it.label }, gyro.axis.ordinal, Modifier.fillMaxWidth(), collapse = false,
                        captions = GyroAxis.values().map { it.caption },
                        pictures = picturesOf(GyroAxis.values().size) { i, s -> GyroAxisPicture(GyroAxis.values()[i], s) }) {
                        set(gyro.copy(axis = GyroAxis.values()[it])) }
                    // 1.5-beta3 (GitHub D#117): a still zone: a Thor held still never moves the aim
                    Stepper("Still zone", if (gyro.stillZone == 0) "Off" else "${gyro.stillZone} °/s",
                        { set(gyro.copy(stillZone = (gyro.stillZone - 1).coerceAtLeast(0))) }) { set(gyro.copy(stillZone = (gyro.stillZone + 1).coerceAtMost(5))) }
                    if (gyro.stillZone > 0) Caption("Turning slower than this moves nothing, so the aim stays put while you hold still.")
                    if (gyro.mode != GyroMode.MOUSE) {
                        Stepper("Game's stick deadzone", "${gyro.gameDeadzone} %", { set(gyro.copy(gameDeadzone = DZ_STEPS.step(gyro.gameDeadzone, false))) }) {
                            set(gyro.copy(gameDeadzone = DZ_STEPS.step(gyro.gameDeadzone, true))) }
                        // b3zb (gc_words 1.6): it had no explanation
                        Caption("Most games ignore small stick moves: this jumps over them, so small turns still count.")
                        // 1.5.1 (the owner's ask: big motions to aim): off by default
                        GlassSegmentedControl(GyroSettings.CURVES, gyro.curve, Modifier.fillMaxWidth(), collapse = false,
                            label = "Game's stick curve") { set(gyro.copy(curve = it)) }
                        Caption("Many games slow small stick moves: this makes up for it, so small turns move the camera more.")
                    }
                }
            } else {
            // ── W6: what it moves, when it works, how it feels ──
            val onFeel = PartPanelRules.gyroFirstOnFeel(pageBack) && gyro.isOn
            FieldLabel("What it moves")
            GlassSegmentedControl(GyroMode.values().map { it.label }, gyro.mode.ordinal, rest.fillMaxWidth(), collapse = false,
                focusRequester = if (onFeel) null else first,
                pictures = picturesOf(GyroMode.values().size) { i, s -> GyroModePicture(GyroMode.values()[i], s) }) {
                set(gyro.copy(mode = GyroMode.values()[it])) }
            // build 18 (GC10, gd-D17): a sentence — "Off: the game reads the gyro itself, or nothing."
            Text("${gyro.mode.label}: ${gyro.mode.caption}.", color = g.textSecondary, style = MaterialTheme.typography.labelSmall)
            if (gyro.isOn) {
                FieldLabel("When it works")
                // seven pictures, one word or two under each (the chosen one's sentence below says it whole); two rows when narrow
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val ons = GyroOn.values()
                    GlassSegmentedControl(ons.map { PartPanelRules.whenWord(it) }, gyro.on.ordinal, rest.fillMaxWidth().helpKey(GameKeys.Sheet.GYRO_WHEN), collapse = false,
                        columns = if (maxWidth >= 448.dp) ons.size else 4,
                        pictures = picturesOf(ons.size) { i, s -> GyroOnPicture(ons[i], s) }) { i ->
                        val o = ons[i]
                        val b = if (o.trigger && gyro.button != ThorButton.L2 && gyro.button != ThorButton.R2) ThorButton.L2 else gyro.button
                        set(gyro.copy(on = o, button = b))
                    }
                }
                if (gyro.on.usesButton) {
                    if (gyro.on.trigger) {
                        val trig = listOf(ThorButton.L2, ThorButton.R2)
                        GlassSegmentedControl(trig.map { it.label }, trig.indexOf(gyro.button), Modifier.fillMaxWidth(), collapse = false,
                            label = "Trigger") { set(gyro.copy(button = trig[it])) }
                    } else {
                        // step G review fix (mockup 7b, study W6 "Button [L2][R2][L1][R1]"): one row, its listen pill then the four
                        // usual buttons (it took two rows: a press more to Speed and Steadiness); listening, the pill takes the row
                        val btns = listOf(ThorButton.L2, ThorButton.R2, ThorButton.L1, ThorButton.R1)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FocusableGlass(onClick = onListen, radius = Radii.Chip,
                                modifier = (if (listening) Modifier.weight(1f) else Modifier).semantics {
                                    contentDescription = tr(PartPanelRules.gyroButtonSpoken(gyro.button.label, listening)) }) {
                                Row(Modifier.then(if (listening) Modifier.fillMaxWidth().background(g.accent, RoundedCornerShape(Radii.Chip)) else Modifier)
                                    .padding(horizontal = 10.dp, vertical = 6.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                                    HandGlyphText(if (listening) "Press it… · ${Say.key(ThorButton.HOME)} cancels" else PartPanelRules.gyroButtonPill(gyro.button.label),
                                        color = if (listening) g.onAccent else g.textPrimary,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                                }
                            }
                            if (!listening) GlassSegmentedControl(btns.map { it.label }, btns.indexOf(gyro.button), Modifier.weight(1f), collapse = false) {
                                set(gyro.copy(button = btns[it])) }
                        }
                    }
                }
                GlyphText(when (gyro.on) {
                    GyroOn.ALWAYS -> "On as soon as the game has the controller."
                    GyroOn.HOLD -> "On while ${gyro.button.label} is held: it still does its usual job."
                    GyroOn.TOGGLE -> "Each press of ${gyro.button.label} turns it on or off (a short buzz)."
                    GyroOn.OFF_WHILE_HOLD -> "On, and off while ${gyro.button.label} is held (to re-centre your hands)."
                    GyroOn.TRIGGER_FULL -> "On while ${gyro.button.label} is pulled all the way: aim down sights, then fine-aim."
                    GyroOn.TRIGGER_HALF -> "On from a light pull of ${gyro.button.label}."
                    GyroOn.TOUCH -> "On while a finger rests on either screen: rest a thumb on the bottom screen to aim."
                // dev build 16 (theme F): the tab's names, this game's own combos ([pkg]; the every-game editor: the usual ones)
                } + (Say.combo(ThorAction.KEYBOARD, currentLook(), pkg?.takeIf { it != "*" })
                    ?.let { "  $it (Keyboard & mouse panel) can switch it off for this game." } ?: ""),
                    color = g.textSecondary, style = MaterialTheme.typography.labelSmall)
                // b3zb (slice 4): Speed, Steadiness and Calibrate open the sheet at Speed and steadiness; More gyro feel at its own
                Column(rest.helpKey(GameKeys.Sheet.GYRO_FEEL), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Stepper("Speed", "×${"%.1f".format(gyro.sens)}", { set(gyro.copy(sens = GyroSettings.SENS_STEPS.step(gyro.sens, false))) }) {
                        set(gyro.copy(sens = GyroSettings.SENS_STEPS.step(gyro.sens, true))) }
                    FieldLabel("Steadiness (hand shake)")
                    // 1.5-beta4 (D#128 P4): "Light" here is the light steadiness, not the light theme (its own entry)
                    WordSense(L10n.STEADINESS) {
                        GlassSegmentedControl(PartPanelRules.STEADY, gyro.steady, Modifier.fillMaxWidth(), collapse = false,
                            pictures = picturesOf(PartPanelRules.STEADY.size) { i, s -> SteadyPicture(i, s) }) {
                            set(gyro.copy(steady = it)) }
                    }
                    // W6a: the rarer feel, one row further
                    OpenRow(PartPage.GYRO_FEEL.word, PartPanelRules.gyroFeelWords(gyro), Modifier.helpKey(GameKeys.Sheet.GYRO_MORE), focus = if (onFeel) first else null) {
                        onPage(PartPage.GYRO_FEEL) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(calib ?: "Drifting? Put the Thor down and calibrate.", Modifier.weight(1f), color = g.textSecondary,
                            style = MaterialTheme.typography.labelSmall)
                        GlassButton(if (calib == "Hold still…") "…" else "Calibrate", {
                            calib = "Hold still…"
                            GyroEngine.calibrateNow { ok -> calib = if (ok) "Calibrated." else "It moved: try again on a table." }
                        }, size = ButtonSize.COMPACT)
                    }
                }
            }
            }
        }
    }
}

// ── the keyboard tab ─────────────────

/** Legacy single key + meta → the keys it stands for (modifiers first). */
private fun RemapTarget.Key.asCodes(): List<Int> = buildList {
    if (meta and KeyEvent.META_CTRL_ON != 0) add(KeyEvent.KEYCODE_CTRL_LEFT)
    if (meta and KeyEvent.META_ALT_ON != 0) add(KeyEvent.KEYCODE_ALT_LEFT)
    if (meta and KeyEvent.META_SHIFT_ON != 0) add(KeyEvent.KEYCODE_SHIFT_LEFT)
    add(code)
}

private fun kc(name: String) = KeyEvent.keyCodeFromString("KEYCODE_$name")
private val ARROWS = setOf("↑", "↓", "←", "→")

@Composable
private fun KeyboardTab(cur: RemapTarget?, page: Int, first: FocusRequester, onPage: (Int) -> Unit, setTarget: (RemapTarget?) -> Unit) {
    val g = LocalGlass.current
    val keys: List<Int> = when (cur) { is RemapTarget.Keys -> cur.codes; is RemapTarget.Key -> cur.asCodes(); else -> emptyList() }
    fun set(list: List<Int>) = setTarget(if (list.isEmpty()) null else RemapTarget.Keys(list, (cur as? RemapTarget.Keys)?.inOrder == true))
    val toggle: (Int) -> Unit = { code -> set(if (code in keys) keys - code else (keys + code).take(RemapTarget.MAX_KEYS)) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // the chosen keys, in order. dev build 17 (review WP8-1): at least 30 dp, not exactly — the segmented pair's cells
        // need 36 (a fixed 30 cut the lower third of "Together" / "One after another")
        Row(Modifier.heightIn(min = 30.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Keys", color = g.textSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp))
            // b3zb (gc_words 1.3): the limit, and the two ways said in the line (no contradiction)
            if (keys.isEmpty()) Text("Pick up to ${RemapTarget.MAX_KEYS} keys. Together: held at once, like Ctrl + C. One after another: typed in order.",
                color = g.textSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            keys.forEachIndexed { i, c ->
                if (i > 0) Text("+", color = g.textSecondary, fontWeight = FontWeight.Bold)
                KeyChip(i + 1, RemapTarget.keyName(c),
                    onMove = { set(keys.toMutableList().apply { removeAt(i); add(if (i > 0) i - 1 else size, c) }) },
                    onRemove = { set(keys - c) })
            }
            if (keys.isNotEmpty()) Spacer(Modifier.weight(1f))          // b3zb: the line above takes the room while it shows
            if (keys.size > 1) Text("A on a chip: move it · × removes", color = g.textSecondary, style = MaterialTheme.typography.labelSmall)
            val inOrder = (cur as? RemapTarget.Keys)?.inOrder == true
            // dev build 17 (WP8): one segmented pair (equal widths, the corner check)
            GlassSegmentedControl(listOf("Together", "One after another"), if (inOrder) 1 else 0, Modifier.width(280.dp), collapse = false,
                tight = true) { if (keys.isNotEmpty()) setTarget(RemapTarget.Keys(keys, it == 1)) }
        }
        // the two pages: L2 / R2
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            KeyHint("◀ " + ThorButton.L2.label(ButtonNames.handLook), wide = true)
            GlassSegmentedControl(listOf("Main keyboard", "Arrows, nav & numpad"), page, Modifier.width(340.dp), collapse = false,
                tight = true) { onPage(it) }
            KeyHint(ThorButton.R2.label(ButtonNames.handLook) + " ▶", wide = true)
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(g.recess, RoundedCornerShape(Radii.Control)).padding(6.dp)) {
            if (page == 0) MainKeys(keys, first, toggle) else NavKeys(keys, first, toggle)
        }
    }
}

@Composable
private fun KeyChip(n: Int, name: String, onMove: () -> Unit, onRemove: () -> Unit) {
    val g = LocalGlass.current
    Row(Modifier.background(g.accent, RoundedCornerShape(Radii.Control)), verticalAlignment = Alignment.CenterVertically) {
        FocusableGlass(onClick = onMove, radius = Radii.Control) {
            Row(Modifier.background(g.accent).padding(start = 4.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(18.dp).background(g.onAccent.copy(alpha = .28f), CircleShape), contentAlignment = Alignment.Center) {
                    Text("$n", color = g.onAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                NameText(name, color = g.onAccent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)   // 1.5-beta4 (D#128 P4)
            }
        }
        // (×: one key, added back with one press — not a two-press delete)
        FocusableGlass(onClick = onRemove, radius = Radii.Control) {
            Text("×", color = g.onAccent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.background(g.accent).padding(horizontal = 7.dp, vertical = 3.dp))
        }
    }
}

/** One key: [w] = its width in key units; chosen keys are filled with their order number. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.KeyCap(label: String, code: Int?, keys: List<Int>, w: Float = 1f,
                                                                focus: FocusRequester? = null, onClick: (Int) -> Unit) {
    val g = LocalGlass.current
    if (code == null) { Spacer(Modifier.weight(w)); return }
    val i = keys.indexOf(code)
    // dev build 17 (WP8): a chosen key = the selected fill; its order number is its mark (no check)
    FocusableGlass(onClick = { onClick(code) }, radius = Radii.KeyCap, modifier = Modifier.weight(w).fillMaxHeight(), focusRequester = focus) {
        Box(Modifier.fillMaxSize().then(if (i >= 0) Modifier.selectedFill(g, RoundedCornerShape(Radii.KeyCap)) else Modifier),
            contentAlignment = Alignment.Center) {
            // 1.5-beta4 (D#128 P4, H6 a): a key's name as printed on it, in every language
            NameText(label, color = if (i >= 0) g.onAccent else g.textPrimary, fontSize = if (label in ARROWS) 18.sp else if (label.length > 4) 10.sp else 12.sp,
                fontWeight = if (i >= 0) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            if (i >= 0) Text("${i + 1}", color = g.onAccent, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp))
        }
    }
}

@Composable
private fun KeyRow(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)

@Composable
private fun MainKeys(keys: List<Int>, first: FocusRequester, t: (Int) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val r = Modifier.weight(1f)
        KeyRow(r) {
            KeyCap("Esc", kc("ESCAPE"), keys, focus = first, onClick = t); KeyCap("", null, keys, .5f, onClick = t)
            for (i in 1..12) {
                KeyCap("F$i", kc("F$i"), keys, onClick = t)
                if (i == 4 || i == 8) KeyCap("", null, keys, .3f, onClick = t)
            }
        }
        KeyRow(r) {
            KeyCap("`", kc("GRAVE"), keys, onClick = t)
            for (d in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")) KeyCap(d, kc(d), keys, onClick = t)
            KeyCap("-", kc("MINUS"), keys, onClick = t); KeyCap("=", kc("EQUALS"), keys, onClick = t)
            KeyCap("⌫ Bksp", kc("DEL"), keys, 2f, onClick = t)
        }
        KeyRow(r) {
            KeyCap("Tab", kc("TAB"), keys, 1.5f, onClick = t)
            for (c in "QWERTYUIOP") KeyCap("$c", kc("$c"), keys, onClick = t)
            KeyCap("[", kc("LEFT_BRACKET"), keys, onClick = t); KeyCap("]", kc("RIGHT_BRACKET"), keys, onClick = t)
            KeyCap("\\", kc("BACKSLASH"), keys, 1.5f, onClick = t)
        }
        KeyRow(r) {
            KeyCap("Caps", kc("CAPS_LOCK"), keys, 1.75f, onClick = t)
            for (c in "ASDFGHJKL") KeyCap("$c", kc("$c"), keys, onClick = t)
            KeyCap(";", kc("SEMICOLON"), keys, onClick = t); KeyCap("'", kc("APOSTROPHE"), keys, onClick = t)
            KeyCap("Enter", kc("ENTER"), keys, 2.25f, onClick = t)
        }
        KeyRow(r) {
            KeyCap("Shift", kc("SHIFT_LEFT"), keys, 2.25f, onClick = t)
            for (c in "ZXCVBNM") KeyCap("$c", kc("$c"), keys, onClick = t)
            KeyCap(",", kc("COMMA"), keys, onClick = t); KeyCap(".", kc("PERIOD"), keys, onClick = t); KeyCap("/", kc("SLASH"), keys, onClick = t)
            KeyCap("Shift", kc("SHIFT_RIGHT"), keys, 2.75f, onClick = t)
        }
        KeyRow(r) {
            KeyCap("Ctrl", kc("CTRL_LEFT"), keys, 1.5f, onClick = t); KeyCap("Win", kc("META_LEFT"), keys, 1.25f, onClick = t)
            KeyCap("Alt", kc("ALT_LEFT"), keys, 1.25f, onClick = t); KeyCap("Space", kc("SPACE"), keys, 6.25f, onClick = t)
            KeyCap("Alt", kc("ALT_RIGHT"), keys, 1.25f, onClick = t); KeyCap("Win", kc("META_RIGHT"), keys, 1.25f, onClick = t)
            KeyCap("Menu", kc("MENU"), keys, 1.25f, onClick = t); KeyCap("Ctrl", kc("CTRL_RIGHT"), keys, 1.5f, onClick = t)
        }
    }
}

@Composable
private fun NavKeys(keys: List<Int>, first: FocusRequester, t: (Int) -> Unit) {
    val g = LocalGlass.current
    @Composable fun Cap(text: String) = Text(text, color = g.textSecondary, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        // arrows & navigation
        Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Cap("Arrows & navigation")
            val r = Modifier.weight(1f)
            KeyRow(r) { KeyCap("PrtSc", kc("SYSRQ"), keys, focus = first, onClick = t); KeyCap("ScrLk", kc("SCROLL_LOCK"), keys, onClick = t); KeyCap("Pause", kc("BREAK"), keys, onClick = t) }
            KeyRow(r) { KeyCap("Ins", kc("INSERT"), keys, onClick = t); KeyCap("Home", kc("MOVE_HOME"), keys, onClick = t); KeyCap("PgUp", kc("PAGE_UP"), keys, onClick = t) }
            KeyRow(r) { KeyCap("Del", kc("FORWARD_DEL"), keys, onClick = t); KeyCap("End", kc("MOVE_END"), keys, onClick = t); KeyCap("PgDn", kc("PAGE_DOWN"), keys, onClick = t) }
            KeyRow(r) { KeyCap("", null, keys, onClick = t); KeyCap("↑", kc("DPAD_UP"), keys, onClick = t); KeyCap("", null, keys, onClick = t) }
            KeyRow(r) { KeyCap("←", kc("DPAD_LEFT"), keys, onClick = t); KeyCap("↓", kc("DPAD_DOWN"), keys, onClick = t); KeyCap("→", kc("DPAD_RIGHT"), keys, onClick = t) }
        }
        // numpad: + and Enter two keys tall, 0 two keys wide
        Column(Modifier.weight(4f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Cap("Numpad")
            Row(Modifier.weight(5f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val r = Modifier.weight(1f)
                    KeyRow(r) { KeyCap("NumLk", kc("NUM_LOCK"), keys, onClick = t); KeyCap("/", kc("NUMPAD_DIVIDE"), keys, onClick = t); KeyCap("*", kc("NUMPAD_MULTIPLY"), keys, onClick = t) }
                    KeyRow(r) { for (d in 7..9) KeyCap("$d", kc("NUMPAD_$d"), keys, onClick = t) }
                    KeyRow(r) { for (d in 4..6) KeyCap("$d", kc("NUMPAD_$d"), keys, onClick = t) }
                    KeyRow(r) { for (d in 1..3) KeyCap("$d", kc("NUMPAD_$d"), keys, onClick = t) }
                    KeyRow(r) { KeyCap("0", kc("NUMPAD_0"), keys, 2f, onClick = t); KeyCap(".", kc("NUMPAD_DOT"), keys, onClick = t) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    KeyRow(Modifier.weight(1f)) { KeyCap("−", kc("NUMPAD_SUBTRACT"), keys, onClick = t) }
                    KeyRow(Modifier.weight(2f)) { KeyCap("+", kc("NUMPAD_ADD"), keys, onClick = t) }
                    KeyRow(Modifier.weight(2f)) { KeyCap("Enter", kc("NUMPAD_ENTER"), keys, onClick = t) }
                }
            }
        }
        // media & web
        Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Cap("Media & web")
            val r = Modifier.weight(1f)
            KeyRow(r) { KeyCap("Vol −", kc("VOLUME_DOWN"), keys, onClick = t); KeyCap("Vol +", kc("VOLUME_UP"), keys, onClick = t); KeyCap("Mute", kc("VOLUME_MUTE"), keys, onClick = t) }
            KeyRow(r) { KeyCap("Prev", kc("MEDIA_PREVIOUS"), keys, onClick = t); KeyCap("Play", kc("MEDIA_PLAY_PAUSE"), keys, onClick = t); KeyCap("Next", kc("MEDIA_NEXT"), keys, onClick = t) }
            KeyRow(r) { KeyCap("Stop", kc("MEDIA_STOP"), keys, onClick = t); KeyCap("Web ◀", kc("BACK"), keys, onClick = t); KeyCap("Web ▶", kc("FORWARD"), keys, onClick = t) }
            Spacer(Modifier.weight(2f))
        }
    }
}

// ── the macro tab (phase 3) ─────────────────────────────────────────

private val HOLD_STEPS = listOf(10, 20, 30, 40, 50, 60, 80, 100, 120, 150, 200, 250, 300, 400, 500, 750, 1000, 1500, 2000, 3000, 5000)
private val GAP_STEPS = listOf(0) + HOLD_STEPS

private fun MacroStep.name(look: PadLook): String = when (val o = out) {
    is RemapTarget.Button -> o.b.spoken(look)
    is RemapTarget.Key -> "Key " + RemapTarget.keyName(o.code)                     // b3zb (gc_words 1.2): no emoji tags
    is RemapTarget.Mouse -> RemapTarget.MOUSE_NAMES.getOrElse(o.b) { "Mouse" }
    else -> "?"
}

/** 1.5-beta3 step G (phase 2): a macro editor's own state, kept by the page — its "+ Key" keyboard shows in the wide slot on the
 *  top screen, so the editor is composed again there (and back): the step picked and the keyboard's page stay. */
internal class MacroUi {
    var selStep by mutableStateOf(-1)
    var addingKey by mutableStateOf(false)
    var keyPage by mutableStateOf(0)
    fun reset() { selStep = -1; addingKey = false; keyPage = 0 }
}

@Composable
private fun MacroTab(cur: RemapTarget?, first: FocusRequester, recording: Boolean, onRecord: () -> Unit, setTarget: (RemapTarget?) -> Unit,
                     ui: MacroUi) {
    val g = LocalGlass.current
    val m = cur as? RemapTarget.Macro
    val steps = m?.steps ?: emptyList()
    val repeat = m?.repeat ?: false
    var selStep by ui::selStep
    var addingKey by ui::addingKey
    var keyPage by ui::keyPage
    // editing keeps an imported macro off: only the switch below turns it on
    fun set(list: List<MacroStep>, rep: Boolean = repeat) =
        setTarget(if (list.isEmpty()) null else RemapTarget.Macro(list.take(MacroStep.MAX), rep, m?.armed ?: true))
    LaunchedEffect(addingKey, keyPage) { first.requestAfterLayout() }
    if (addingKey) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add a key to the macro", color = g.textPrimary, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                GlassSegmentedControl(listOf("Main keyboard", "Arrows, nav & numpad"), keyPage, Modifier.width(340.dp), collapse = false,
                    tight = true) { keyPage = it }
                GlassButton("Cancel", { addingKey = false }, size = ButtonSize.COMPACT)
            }
            Box(Modifier.fillMaxWidth().weight(1f).background(g.recess, RoundedCornerShape(Radii.Control)).padding(6.dp)) {
                val add: (Int) -> Unit = { code -> set(steps + MacroStep(RemapTarget.Key(code))); selStep = steps.size; addingKey = false }
                if (keyPage == 0) MainKeys(emptyList(), first, add) else NavKeys(emptyList(), first, add)
            }
        }
        return
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // An imported macro arrives OFF: it plays nothing until the user has looked at its steps
        if (m != null && !m.armed) FocusableGlass(onClick = { setTarget(m.copy(armed = true)) }, radius = Radii.Row, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("This macro came from a shared file: it's off", color = g.textPrimary,
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Check its steps below, then turn it on.", color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
                }
                Text("Turn it on", color = g.accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                KeyHint(ThorButton.A)
            }
        }
        // record: presses and their timing, added at the end
        FocusableGlass(onClick = onRecord, radius = Radii.Row, modifier = Modifier.fillMaxWidth(), focusRequester = first) {
            Row(Modifier.fillMaxWidth().then(if (recording) Modifier.background(g.danger, RoundedCornerShape(Radii.Row)) else Modifier)
                .padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                Text("●", color = if (recording) g.onAccent else g.danger, fontSize = 18.sp)
                if (recording) HandGlyphText("Recording: press the buttons, timing is kept  ·  ${Say.key(ThorButton.HOME)} stops",
                    color = g.onAccent, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                else {
                    Text(if (steps.isEmpty()) "Record with the controller" else "Record more (added at the end)", color = g.textPrimary,
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    KeyHint(ThorButton.A)
                }
            }
        }
        val rest = if (recording) Modifier.alpha(.35f) else Modifier
        // the steps, in order
        // b3y (T10, R2 F2): no steps: the line outside the scrolling row, so it wraps in the popup's width (in the row it had no
        // width bound and was cut mid-word)
        if (steps.isEmpty()) Box(rest.fillMaxWidth()) { EmptyState("No steps yet: record them, or add keys and clicks below.") }
        else Row(rest.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            steps.forEachIndexed { i, s ->
                if (i > 0) Text("›", color = g.textSecondary)
                // dev build 17 (WP8): a step is an option (the one being edited: fill + a corner check)
                GlassOption("${i + 1} · ${s.name(currentLook())}", i == selStep, { selStep = if (selStep == i) -1 else i },
                    caption = "${s.hold} ms" + if (s.gap > 0) " · wait ${s.gap}" else "", tight = true)
            }
        }
        // D-pass INP-144 / 145: a narrow popup (the top screen's) stacks what side by side was squeezed — the two steppers
        // lost their names and "+", the Add row cut its labels ("+ L…", "Cle…") — [MacroFit]
        BoxWithConstraints(rest.fillMaxWidth()) {
        val fit = MacroFit.of(maxWidth.value)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // the selected step
        if (selStep in steps.indices) {
            val s = steps[selStep]
            fun put(n: MacroStep) = set(steps.toMutableList().also { it[selStep] = n })
            @Composable fun held() = Stepper("Held", "${s.hold} ms", { put(s.copy(hold = HOLD_STEPS.step(s.hold, false))) }) {
                put(s.copy(hold = HOLD_STEPS.step(s.hold, true))) }
            @Composable fun wait() = Stepper("Then wait", "${s.gap} ms", { put(s.copy(gap = GAP_STEPS.step(s.gap, false))) }) {
                put(s.copy(gap = GAP_STEPS.step(s.gap, true))) }
            if (fit.steppersSideBySide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { held() }
                Box(Modifier.weight(1f)) { wait() }
            } else { held(); wait() }
            @Composable fun RowScope.earlier() = GlassButton("◀ Earlier", { if (selStep > 0) { set(steps.toMutableList().apply { add(selStep - 1, removeAt(selStep)) }); selStep-- } },
                Modifier.weight(1f), size = ButtonSize.COMPACT)
            @Composable fun RowScope.later() = GlassButton("Later ▶", { if (selStep < steps.size - 1) { set(steps.toMutableList().apply { add(selStep + 1, removeAt(selStep)) }); selStep++ } },
                Modifier.weight(1f), size = ButtonSize.COMPACT)
            // dev build 17 (WP8): deletes a recorded step — two presses. Review WP8-3: the confirmation is for THIS step
            // (another picked within the 3 s: it asks again)
            val removeAsk = rememberConfirmState(selStep)
            @Composable fun RowScope.remove() = ConfirmButton("Remove step", "Press again", { set(steps.filterIndexed { i, _ -> i != selStep }); selStep = -1 },
                Modifier.weight(1f), size = ButtonSize.COMPACT, state = removeAsk)
            if (fit.buttonsPerRow >= MacroFit.STEP_BUTTONS) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { earlier(); later(); remove() }
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { earlier(); later() }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { remove() }
            }
        }
        @Composable fun RowScope.addKey() = GlassButton("+ Key", { addingKey = true }, Modifier.weight(1f), size = ButtonSize.COMPACT)
        @Composable fun RowScope.left() = GlassButton("+ Left click", { set(steps + MacroStep(RemapTarget.Mouse(0))) }, Modifier.weight(1f), size = ButtonSize.COMPACT)
        @Composable fun RowScope.right() = GlassButton("+ Right click", { set(steps + MacroStep(RemapTarget.Mouse(1))) }, Modifier.weight(1f), size = ButtonSize.COMPACT)
        @Composable fun RowScope.clear() = ConfirmButton("Clear all", "Press again", { set(emptyList()); selStep = -1 }, Modifier.weight(1f), size = ButtonSize.COMPACT)
        if (fit.buttonsPerRow >= MacroFit.ADD_BUTTONS) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel("Add", Modifier.width(MacroFit.ADD_LABEL_DP.dp))
            addKey(); left(); right(); clear()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("Add", Modifier.width(MacroFit.ADD_LABEL_DP.dp))
                addKey(); left()
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.width(MacroFit.ADD_LABEL_DP.dp))
                right(); clear()
            }
        }
        }
        }
        GlassSegmentedControl(listOf("Once per press", "Repeats while held"), if (repeat) 1 else 0, rest.fillMaxWidth(), collapse = false,
            captions = listOf("plays to the end", "stops when released")) { if (steps.isNotEmpty()) set(steps, it == 1) }
        val total = steps.sumOf { it.hold + it.gap }
        // build 18 (GC4, VD-10 rule): the Home and Back that stop it named on this tab's controller (badges)
        // b3zb (gc_words 1.3): two lines, so it fits the side panel
        GlyphText("${steps.size} / ${MacroStep.MAX} steps · ${"%.1f".format(total / 1000f)} s · " +
            "${Say.key(ThorButton.HOME)} or ${Say.key(ThorButton.BACK)} stops it",
            color = g.textSecondary, style = MaterialTheme.typography.labelSmall)
        Caption("Macros can break online games' rules: use them offline.")
    }
}

// ── which game (Game controls opened from a game) ─────────────────────

@Composable
private fun AppsPanel(current: String, appLabel: String, first: FocusRequester, onPick: (String) -> Unit, onAll: () -> Unit, onClose: () -> Unit) {
    val v = AppConfigStore.version.intValue
    val appPkg = GameProfiles.pkgOf(current)
    val onScreens = remember { ForegroundAppService.screenGames() }
    // build 18 (GC4, G11): only apps you can open (a launcher entry) — a system package with controls of its own (Google Play
    // services) is left out of the list; its controls are kept
    val pm = LocalContext.current.packageManager
    val others = remember { AppConfigStore.configured().filter { it !in onScreens && AppConfigStore.get(it).let { c -> c.remap != null || c.face != null } &&
        runCatching { pm.getLaunchIntentForPackage(it) != null }.getOrDefault(false) } }
    val games = remember(v) { GameProfiles.forApp(appPkg) }
    val running = GameProfiles.runningIn(appPkg)
    // build 18 (GC10, gd-D11): the popup fades at an edge with more beyond
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // build 18 (GC4, G15): a top popup — "Close"
        ModalHeader("Which game?", onClose)
        // 1.5-beta3 step G (phase 4, study W11): the scope first, as two pictures — all of the app (its icon) or just this game
        // (a cartridge): today's "<app>: all its games" row and the game's own row side by side. Only with a game to offer
        // (the one shown, else the one playing now with controls of its own); else the app's row stays in the list below
        val scope = GameSettingsRules.scope(current, appPkg, games.map { it.first to it.second.title },
            running?.let { GameProfiles.key(appPkg, it.game) })
        // dev build 17 (WP8, critique F7): the popup opens on its first content, not on Back (phase 4: the scope, on its choice)
        Column(if (scope == null) Modifier.focusRequester(first) else Modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (scope != null) {
            FieldLabel(GameSettingsRules.SCOPE_LABEL)
            GlassSegmentedControl(GameSettingsRules.scopeWords(appLabel, scope.gameTitle), scope.current, Modifier.fillMaxWidth(),
                collapse = false, focusRequester = first, pictures = picturesOf(2) { i, s -> ScopePicture(appPkg, i == 1, s) }) { i ->
                onPick(GameSettingsRules.scopePick(scope, i))
            }
        }
        // per-game profiles of this app (Mario Kart ≠ Zelda in the same Dolphin)
        if (running != null || games.isNotEmpty()) {
            FieldLabel("Games in $appLabel: each can have its own controls")
            if (running != null && games.none { it.first == GameProfiles.key(appPkg, running.game) })
                // b3zb (gc_words 1.10): a shorter label, what it starts from under it (GameProfiles.create copies the app's)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    GlassButton("+  Controls just for ${running.title}", {
                        onPick(GameProfiles.create(appPkg, running.game, running.title))
                    }, size = ButtonSize.COMPACT)
                    Caption("Starts as a copy of $appLabel's")
                }
            // b3zb (gc_words 1.10): the scope switch's and the header's words
            if (scope == null) AppRow(appPkg, current == appPkg, title = GameSettingsRules.allOf(appLabel)) { onPick(appPkg) }
            games.forEach { (k, gp) -> key(k) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f)) {
                        AppRow(appPkg, current == k, title = gp.title + if (running?.let { GameProfiles.key(appPkg, it.game) } == k) "   · playing now" else "",
                            changes = gp.remap?.changes ?: 0) { onPick(k) }
                    }
                    // dev build 17 (WP8): one ConfirmButton per game (its own two presses)
                    ConfirmButton("Delete", "Press again to delete", { if (current == k) onPick(appPkg); GameProfiles.remove(k) },
                        size = ButtonSize.COMPACT)
                }
            } }
        }
        FieldLabel("On the screens now")
        if (onScreens.isEmpty()) EmptyState("No app on the screens.")
        // this app is already listed above with its games
        onScreens.filter { it != appPkg || (running == null && games.isEmpty()) }.forEach { p -> AppRow(p, p == current) { onPick(GameProfiles.activeKey(p)) } }
        if (others.isNotEmpty()) {
            FieldLabel("Other apps with Game controls")
            others.forEach { AppRow(it, it == current) { onPick(it) } }
        }
        // build 18 (GC4, gd-D26): a row that opens Games, like the list above it — not a button of another kind
        GlassListRow("All apps", icon = Icons.Rounded.Apps, end = RowEnd.CHEVRON, onClick = onAll)
        }
    }
}

/** 1.5-beta3 b3zb: "Which controls ›", one place for what the status chip's pills
 *  did. Every kind a controller can play here, the one it plays now marked; a choice this page can make is a row (its action:
 *  [onPick], the chip's very writes); the others are set for every game on its page, and their line says where. Opens on its
 *  first row; B closes it back to the button. */
@Composable
private fun WhichControlsPanel(choices: List<WhichChoice>, name: String, first: FocusRequester, onPick: (ChipAction) -> Unit,
                               onClose: () -> Unit) {
    val g = LocalGlass.current
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModalHeader("${GameWords.WHICH_CONTROLS} · $name", onClose)
        Column(Modifier.focusRequester(first), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in choices) key(c.kind) {
                val act = c.action
                when {
                    c.now -> GlassListRow(c.label, value = "Now", onClick = onClose)
                    act != null -> GlassListRow(c.label, value = c.note, onClick = { onPick(act) })
                    else -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(c.label, color = g.textTertiary, style = MaterialTheme.typography.bodyLarge)
                        c.note?.let { Caption(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(pkg: String, current: Boolean, title: String? = null, changes: Int? = null, onClick: () -> Unit) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val entry by produceState<AppEntry?>(null, pkg) {
        value = withContext(Dispatchers.IO) { runCatching {
            val pm = ctx.packageManager; val ai = pm.getApplicationInfo(pkg, 0)
            AppEntry(pkg, pm.getApplicationLabel(ai).toString(), runCatching { pm.getApplicationIcon(ai).toBitmap(72, 72).asImageBitmap() }.getOrNull())
        }.getOrNull() }
    }
    FocusableGlass(onClick = onClick, radius = Radii.Chip, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            entry?.icon?.let { Image(it, null, Modifier.size(30.dp).clip(CircleShape)) }
            Text(title ?: entry?.label ?: pkg, color = g.textPrimary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            val n = changes ?: AppConfigStore.get(pkg).remap?.changes
            Text(if (current) "Showing" else if (n != null && n > 0) (if (n == 1) "1 change" else "$n changes") else "",
                color = if (current) g.accent else g.textSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

// ── chords: two buttons together (phase 3) ────────────────────────────────────

@Composable
private fun ChordsPanel(remap: PadRemap, first: FocusRequester, listening: Boolean, pair: List<ThorButton>, refused: ThorButton?,
                        onListen: () -> Unit, onDone: () -> Unit, save: (PadRemap) -> Unit, onClose: () -> Unit) {
    val g = LocalGlass.current
    val look = currentLook()
    fun add(t: RemapTarget) {
        val a = pair[0]; val b = pair[1]
        save(remap.copy(chords = remap.chords.filterNot { it.has(a) && it.has(b) } + Chord(a, b, t))); onDone()
    }
    // build 18 (GC10, gd-D11): it scrolls (six chords and a new one's buttons don't fit), and fades at an edge with more beyond
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModalHeader("Chords: two buttons pressed together", onClose, closeLabel = "Back")
        // build 18 (GC4): 20 words at most (PageWordsTest)
        Caption("Press two buttons together for something else (${Say.btn(ThorButton.L3, look)} + ${Say.btn(ThorButton.R3, look)} → " +
            "${Say.btn(ThorButton.SELECT, look)}). Those two then reach the game ${ExtEngine.CHORD_MS} ms late.")
        // dev build 17 (WP8, critique F7): the popup opens on its first chord (or "+ New chord"), not on Back
        Column(Modifier.focusRequester(first), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 1.5-beta2 (Q11): one with the shift button (made before it became the shift) says it isn't played
        remap.chords.forEach { c -> ChangeRow("${c.a.label(look)} + ${c.b.label(look)}   →   ${c.target.short(look)}" +
            (if (ShiftRules.chordOff(c, remap.shift)) "   ·   " + ShiftRules.chordOffWords(remap.shift!!.spoken(look)) else "")) { save(remap.copy(chords = remap.chords - c)) } }
        if (pair.size == 2) {
            // the "+ New chord" button that had focus is gone now: focus goes to the first output
            // (nothing had it — the controller had to find its way back, review 2026-09-25)
            val outFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { outFocus.requestAfterLayout() }
            FieldLabel("${pair[0].label(look)} + ${pair[1].label(look)} does…")
            // actions, not choices: buttons
            PadRemap.OUTPUTS.chunked(8).forEachIndexed { ri, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEachIndexed { bi, b -> GlassButton(b.spoken(look), { add(RemapTarget.Button(b)) }, Modifier.weight(1f),
                        size = ButtonSize.COMPACT, focusRequester = if (ri == 0 && bi == 0) outFocus else null) }
                    repeat(8 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            FieldLabel("Or a Wayfinder action")
            Box(Modifier.fillMaxWidth().height(150.dp)) { ActionPicker(null, remember { FocusRequester() }) { add(RemapTarget.Action(it)) } }
            GlassButton("Cancel", { onDone() }, size = ButtonSize.COMPACT)
        } else if (remap.chords.size < PadRemap.MAX_CHORDS) {
            FocusableGlass(onClick = onListen, radius = Radii.Row, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().then(if (listening) Modifier.background(g.accent, RoundedCornerShape(Radii.Row)) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.Center) {
                    HandGlyphText(if (listening) "Press the two buttons…  ${pair.joinToString(" + ") { it.label(look) }}   ·   ${Say.key(ThorButton.HOME)} cancels"
                        else "+ New chord: press two buttons", color = if (listening) g.onAccent else g.textPrimary,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        } else Text("${PadRemap.MAX_CHORDS} chords at most: remove one to add another.", color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
        // 1.5-beta2 (Q11): the shift button was pressed for the new chord: refused, why
        if (refused != null && pair.size < 2) Caption(ShiftRules.refusedLine(refused.spoken(look)))
        }
    }
}

// ── small parts ──────────────────────────────────────────────────────────

/** Build 18 (GC3, GC4): a line whose button tokens ([Say.key] / [Say.keyMenu]) are the controller in hand's — what cancels a
 *  capture (any controller's press is captured), the popups' own keys — drawn as its badges whatever tab is shown. */
@Composable
private fun HandGlyphText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle,
                          maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip,
                          onTextLayout: ((androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null) =
    CompositionLocalProvider(LocalPadLook provides ButtonNames.handLook) {
        GlyphText(text, modifier, color = color, style = style, maxLines = maxLines, overflow = overflow, onTextLayout = onTextLayout)
    }

/** The side slot's live preview (step G review fix; mockup 7b, study W1-T): the selected part's real panel ([body], its
 *  level 1), read only, then the hint line ("A or ▶: change it"). Nothing in it can take the focus: it is a group that never
 *  lets the focus in (every way in, a D-pad move or a request, lands on the drawing: [previewEnter]); no touch reaches its
 *  rows (a layer over them takes it: [onOpen], as A); TalkBack hears it as one thing, its title and hint. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PanelPreview(p: PanelSlotRules.Preview, drawing: FocusRequester, modifier: Modifier, onOpen: () -> Unit,
                         body: @Composable () -> Unit) {
    val g = LocalGlass.current
    Column(modifier.modalSurface(g, RoundedCornerShape(Radii.Modal))
        .clearAndSetSemantics { contentDescription = tr(p.title) + ". " + tr(p.hint); onClick { onOpen(); true } }
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().focusProperties { enter = { previewEnter(drawing) } }.focusGroup()) {
            // 1.5-beta3 step M (polish): the whole panel, drawn smaller when it is taller than the room (it was cut at the
            // bottom: How it fires' names), never under PanelSlotRules.PREVIEW_MIN_SCALE
            Box(Modifier.fitDown()) { body() }
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onOpen() } })
        }
        HandGlyphText(p.hint, color = g.accent, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Step M (polish): [PanelPreview]'s body at its own height, scaled down to the room it has ([PanelSlotRules.previewScale]),
 *  from the top, centred; measured with up to 1 / PREVIEW_MIN_SCALE of the room (its rows that scroll stop there). */
private fun Modifier.fitDown(): Modifier = layout { m, c ->
    if (!c.hasBoundedHeight) { val p = m.measure(c); return@layout layout(p.width, p.height) { p.place(0, 0) } }
    val room = c.maxHeight
    val p = m.measure(c.copy(minHeight = 0, maxHeight = (room / PanelSlotRules.PREVIEW_MIN_SCALE).toInt()))
    val s = PanelSlotRules.previewScale(p.height, room)
    layout(p.width, minOf(room, p.height).coerceAtLeast(c.minHeight)) {
        p.placeWithLayer(0, 0) { scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f) }
    }
}

/** The preview's way in: always the drawing (nothing inside may hold the focus; not [arrivalTo]: no request inside it is
 *  ever ours to let through). */
private fun previewEnter(drawing: FocusRequester): FocusRequester = drawing

/** Build 18 (GC10, gd-D16): a popup header's Reset only when there is something to reset — else, after an X, the line
 *  saying there was nothing ([note]). Nothing while it listens. Review (GC10): Reset holding the focus when it goes (it reset
 *  it all) hands it to the popup's first control ([fallback]) — the focus never goes nowhere (the next A did nothing); a
 *  reset with the focus elsewhere moves nothing. 1.5-beta3 b3zb (2026-11-29): held, not pressed twice — X held
 *  anywhere in the panel, or the button held (touch, A) for GameKeys.RESET_HOLD_MS; the ring around its X badge fills. */
@Composable
private fun ResetOrNote(listening: Boolean, canReset: Boolean, note: String?, reset: () -> Unit, resetHold: ResetHold,
                        fallback: FocusRequester) {
    val g = LocalGlass.current
    // Reset has the focus — kept when it loses it only by leaving (nothing left to reset: [canReset] is already false then)
    var had by remember { mutableStateOf(false) }
    val can by rememberUpdatedState(canReset)
    LaunchedEffect(canReset) { if (!canReset && had) { had = false; fallback.requestAfterLayout() } }
    // b3zc W11: a tap's "Hold the button to reset …" shows near Reset for 2.5 s ([note]). b3zd W11: on the header's own line
    // under its buttons ([app.wayfinder.ui.LocalHeaderNote]): beside Reset it pushed Reset out of its line while it showed
    val noteLine = app.wayfinder.ui.LocalHeaderNote.current
    val under = GameKeys.noteUnderHeader(listening, canReset, note)
    SideEffect { noteLine?.value = under }
    DisposableEffect(noteLine) { onDispose { noteLine?.value = null } }
    if (listening) return
    // 1.5-beta3 (2026-11-25): "Reset" again (step G phase 2 had said "Put back")
    if (canReset) HoldButton("Reset", resetHold, GameKeys.Hold.PART, reset, { resetHold.short(GameKeys.Hold.PART) },
        Modifier.onFocusChanged { if (it.hasFocus || can) had = it.hasFocus })
    else if (note != null) Text(note, color = g.accent, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Share: a file in Download/Wayfinder, or Android's share menu (Discord, mail, Drive…). */
@Composable
private fun ShareChoice(title: String, onSave: () -> Unit, onSend: () -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    // dev build 16 (WP7): an in-window sheet (was a Dialog window). dev build 17 (WP8): Cancel in the header, on the left
    GlassSheet(onDismiss = onClose, modifier = Modifier.fillMaxWidth(0.55f), first = first) {
        ModalHeader("Share the controls for $title", onClose, closeLabel = "Cancel",
            subtitle = "Only these controls go in the file, never Wayfinder's combos.")
        GlassButton("Save to Download / Wayfinder", onSave, Modifier.fillMaxWidth(), focusRequester = first)
        GlassButton("Send with another app…", onSend, Modifier.fillMaxWidth())
    }
}

/** A change (Changes, Chords): the whole row removes it — dev build 17 (WP8): with two presses (it deletes what the user
 *  made), the second within 3 s. */
@Composable
private fun ChangeRow(text: String, focus: FocusRequester? = null, onRemove: () -> Unit) {
    val g = LocalGlass.current
    // review WP8-3: the rows are drawn in plain loops — one removed, the next takes its place: a pending confirmation is
    // the change's (its text), never handed on
    val ask = rememberConfirmState(text)
    FocusableGlass(onClick = { ask.press(onRemove) }, radius = Radii.Chip,
        modifier = Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphText(text, Modifier.weight(1f), color = g.textPrimary, style = MaterialTheme.typography.labelLarge)
            Text(if (ask.asked) "Press again to remove" else "Remove", color = if (ask.asked) g.danger else g.accent,
                style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * Round 8 (2026-09-25): this app's — or this game's — own performance, fan, refresh rate and stick
 * lights, changed in game where you feel them (Home + X). "Usual" = for a game, what its app uses;
 * for an app, the user's own setting. Applied while it runs; the user's own values come back after.
 * dev build 17 (WP11, rule 7): Stick lights is the lights' full editor ([openLights]: opens it on [key]; null in a game:
 * where it is, in words). Review WP11-INGAME-LIGHTS-PATH: their mode is picked here too, as before ([appLabel]: the app's
 * name, for the way to a game's own).
 */
@Composable
private fun PerfPanel(key: String, label: String, appPkg: String, appLabel: String, first: FocusRequester, openLights: (() -> Unit)?,
                      fromMore: Boolean = false, atLights: Boolean = false, onClose: () -> Unit) {
    val v = AppConfigStore.version.intValue
    val cfg = remember(v, key) { Profiles.get(key) }
    // 1.5-beta4 (b4l): opened by a Stick lights row, the popup's first focus is that choice (scrolled into view), not Performance
    val lightsFirst = atLights && Features.lights
    val isGame = GameProfiles.isGame(key)
    fun set(change: (AppConfig) -> AppConfig) {
        app.wayfinder.lights.StickLights.holdAlert()           // 1.5-beta4 (D#154): a lights pick shows, the alert waits
        Profiles.update(key, change); ForegroundAppService.reapplyPerf(); ForegroundAppService.reapplyLights()
    }
    // what lights it gets without its own: a game its app's own, else the user's
    val usualLights = (if (isGame) AppConfigStore.get(appPkg).lights else null) ?: app.wayfinder.lights.LightSettings.global
    // dev build 17 (WP9): "Usual (<value>)" — what it gets without its own: a game its app's, else your own AYN settings
    // (read only: the ones kept while an app's are applied, else the current ones)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val mine = remember(v) { PerfProfiles.usual(ctx) }
    val appCfg = if (isGame) AppConfigStore.get(appPkg) else null
    val usualPerf = (appCfg?.perf ?: mine.perf)?.label
    val usualFan = (appCfg?.fan ?: mine.fan)?.label
    val usualHz = (appCfg?.hz ?: mine.hz)?.let { "$it Hz" }
    val usualSecond = when (appCfg?.second) { SecondScreenPolicy.KEEP_ON -> "keep on"; SecondScreenPolicy.BLANK -> "off"; else -> "no change" }   // b3zb (1.9)
    val usualFps = if (appCfg?.fps ?: AppSettings.fpsCounter) "shown" else "hidden"
    // build 18 (GC10, gd-D11): the popup fades at an edge with more beyond
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // build 18 (GC4, G15): "Back" only when B goes back to More (the bottom screen's compact header opens it there)
        // build 18 (GC10, FTU-21): named as the button that opens it ("Performance ›") and NavCards.GC_LIGHTS' section
        ModalHeader("Performance · $label", onClose, closeLabel = if (fromMore) "Back" else "Close")
        // build 18 (GC4, gd-D12): an app's "Usual" is what the quick panel is set to
        // GitHub #150: a home screen app's own values count only with no app open on either screen
        val homeApp = remember(appPkg) { !isGame && appPkg in homeApps(ctx) }
        // b3zb (gc_words 1.9): no "="
        Caption(if (isGame) "Only while this game runs. Usual: what its app uses, or your own setting."
            else if (homeApp) HomeScreenWords.perf(label)
            else "While $label is on a screen. Usual: what the quick panel is set to.")
        // QA2: ClusterTune / Pulse installed → what they manage isn't offered here (compatibility first)
        // 1.5.1 (review of #170): read once per open; the CPU holder can change any time now, and a row must not vanish under the focus
        val tuner = remember(appPkg) { Tuners.installed(ctx) }
        if (tuner != null) Caption(Tuners.note(tuner))
        // dev build 17 (WP8, critique F7): the popup opens on its first choice, not on Back
        Column(if (lightsFirst) Modifier else Modifier.focusRequester(first), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // build 18 (GC4, G18 / gd-D12): plain labels; each row's first cell is "Usual (<value>)" — the value in one place
        if (tuner == null) {
        FieldLabel("Performance")
        PerfRow(listOf(Say.usual(usualPerf)) + PerfMode.ayn.map { it.label }, if (cfg.perf == null) 0 else PerfMode.ayn.indexOf(cfg.perf).let { if (it < 0) -1 else it + 1 }) { i ->
            set { it.copy(perf = if (i == 0) null else PerfMode.ayn[i - 1]) } }
        }
        if (tuner != "Pulse") {
        FieldLabel("Fan")
        PerfRow(listOf(Say.usual(usualFan)) + FanMode.values().map { it.label }, (cfg.fan?.ordinal ?: -1) + 1, Modifier.helpKey(GameKeys.Sheet.FAN)) { i ->
            set { it.copy(fan = if (i == 0) null else FanMode.values()[i - 1]) } }
        FieldLabel("Refresh rate")
        PerfRow(listOf(Say.usual(usualHz), "60 Hz", "120 Hz"), when (cfg.hz) { 60 -> 1; 120 -> 2; else -> 0 }, Modifier.helpKey(GameKeys.Sheet.HZ)) { i ->
            set { it.copy(hz = when (i) { 1 -> 60; 2 -> 120; else -> null }) } }
        }
        // 1.3 (GitHub #25, #22): the bottom screen and the frame-rate counter, per game too
        // build 18 (GC12, gd-D25): the title names it — the label doesn't repeat it
        FieldLabel("Bottom screen while $label is on top")                // b3zb (gc_words 1.9): names it
        PerfRow(listOf(Say.usual(usualSecond), "Keep on", "Off"), cfg.second.ordinal, Modifier.helpKey(GameKeys.Sheet.BOTTOM)) { i ->
            set { it.copy(second = SecondScreenPolicy.values()[i]) }; ForegroundAppService.reapplyPolicy() }
        FieldLabel("Frame-rate counter")
        PerfRow(listOf(Say.usual(usualFps), "Shown", "Hidden"), when (cfg.fps) { true -> 1; false -> 2; null -> 0 }, Modifier.helpKey(GameKeys.Sheet.FPS)) { i ->
            set { it.copy(fps = when (i) { 1 -> true; 2 -> false; else -> null }) }; ForegroundAppService.reapplyFps() }
        // dev build 17 (WP11, rule 7): Stick lights is the lights' full editor (colours, brightness) — the way there out of a
        // game. Review WP11-INGAME-LIGHTS-PATH: their mode is picked here again, as in build 16 (Game
        // controls' popups keep editing what they edited — in a game no Hub page opens, and a game's own lights had no
        // other way). The same field LightsPage writes; a mode picked here keeps the colours (its own, else what it gets)
        if (Features.lights) {
            val modes = listOf(app.wayfinder.lights.LightMode.OFF, app.wayfinder.lights.LightMode.STATIC, app.wayfinder.lights.LightMode.BREATHING,
                app.wayfinder.lights.LightMode.SPECTRUM, app.wayfinder.lights.LightMode.SCREEN, app.wayfinder.lights.LightMode.AYN)
            val base = cfg.lights ?: usualLights
            // build 18 (GC12, gd-D27 / T18-05): a game's own lights ("— this game"; its page has "— all of <app>" too)
            FieldLabel(if (isGame) "${NavCards.GC_LIGHTS.title}: this game" else NavCards.GC_LIGHTS.title)
            PerfRow(listOf(Say.usual(usualLights.mode.label)) + modes.map { if (it == app.wayfinder.lights.LightMode.SCREEN) "Screen" else it.label },
                cfg.lights?.let { l -> modes.indexOf(l.mode).let { if (it < 0) -1 else it + 1 } } ?: 0,
                Modifier.helpKey(NavCards.GC_LIGHTS.id).then(if (lightsFirst) Modifier.focusRequester(first) else Modifier)) { i ->
                set { it.copy(lights = if (i == 0) null else base.copy(mode = modes[i - 1])) } }
            if (openLights != null) GlassButton("Colours and brightness  ›", openLights, Modifier.fillMaxWidth(), size = ButtonSize.COMPACT)
            // in a game: where they are — a game's own through its app's tile, then its title's list (no tile of its own)
            else Caption("Colours and brightness: ${Say.path(NavCards.GC_LIGHTS, name = appLabel, inWayfinder = true)}" +
                (if (isGame) ", with $label picked in “$appLabel”." else "."))
        }
        }
        Caption("Two apps open: the higher performance, fan and refresh rate win.")          // b3zb (1.9): it is the max
    }
}

/** Build 18 (GC4, G18 / gd-D12): one Performance row — one rhythm on the popup: smaller cells only for a row whose options
 *  can't have 120 dp each (it was by count: Fan and Stick lights small, the others not). */
@Composable
private fun PerfRow(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    // b3zb (slice 4): [modifier] carries the row's help key (its section of the Performance sheet)
    BoxWithConstraints(Modifier.fillMaxWidth().then(modifier)) {
        GlassSegmentedControl(options, selected, Modifier.fillMaxWidth(), collapse = false, tight = 120.dp * options.size > maxWidth,
            onSelect = onSelect)
    }
}

/** Round 8 — a stick's shape, in steps (controller-friendly). "Every game" = the all-games value
 *  from the Thor's Test page (dev build 17: its page's "Test it"). */
@Composable
internal fun StickShapeRows(s: StickShape, pad: TabPad? = null, first: FocusRequester? = null, set: (StickShape) -> Unit) {
    val dz = (listOf(0, 4, 6, 8, 10, 12, 15, 20, 25) + s.dead).distinct().sorted()
    // review WP9-6: on a connected controller's tab, its own every-game deadzone (measured on its Test it) is what "Usual"
    // gets when it has one ([ExtRules.withPadDeadzone]) — not docked: playing as the Thor's, the Thor's apply
    @Suppress("UNUSED_VARIABLE") val v = ExtPadsCtl.version.intValue
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val padKey = pad?.key?.takeIf { !pad.docked && ExtPadsCtl.seatPad()?.key != it }       // (dev build 18f: by its switch too)
    val own = padKey?.let { ExtPadsCtl.padSticks(ctx, it) }
    val (l, r) = own ?: (AppSettings.stickDefaults.stickL.dead to AppSettings.stickDefaults.stickR.dead)
    val thors = Say.path(NavCards.TEST_IT, name = NavPages.title(HubPage.THOR))
    val its = pad?.let { Say.path(NavCards.TEST_IT, name = it.name) }
    // b3zb (gc_words 1.4): plainer, no "="
    Caption("Deadzone: ignores small moves near the middle, so a drifting stick stays still.")
    Caption(when {
        own != null -> "Usual: its own, $l % left, $r % right, from $its."
        padKey != null -> "Usual: every game's, $l % left, $r % right, from $thors; its own in $its."
        else -> "Usual: every game's, $l % left, $r % right, from $thors."
    })
    // 1.5-beta3 step G (phase 3, study W3a, G5): pictures beside the numbers — the ignored middle grows, the full ring
    // shrinks, the response curves; nine deadzones in two rows (the side panel is narrow)
    GlassSegmentedControl(dz.map { if (it == 0) Say.usual(null) else "$it %" }, dz.indexOf(s.dead).coerceAtLeast(0), Modifier.fillMaxWidth(),
        collapse = false, columns = (dz.size + 1) / 2, focusRequester = first,
        pictures = picturesOf(dz.size) { i, sel -> DeadzonePicture(dz[i], sel) }) { set(s.copy(dead = dz[it])) }
    val full = (listOf(100, 95, 90, 85, 80) + s.full).distinct().sortedDescending()
    FieldLabel("Full at: full speed before the edge, for a stick that never gets there")
    GlassSegmentedControl(full.map { "$it %" }, full.indexOf(s.full).coerceAtLeast(0), Modifier.fillMaxWidth(), collapse = false,
        pictures = picturesOf(full.size) { i, sel -> FullAtPicture(full[i], sel) }) {
        set(s.copy(full = full[it])) }
    FieldLabel("Response")
    GlassSegmentedControl(PartPanelRules.CURVES, s.curve, Modifier.fillMaxWidth(), collapse = false, captions = PartPanelRules.CURVE_CAPTIONS,
        pictures = picturesOf(PartPanelRules.CURVES.size) { i, sel -> CurvePicture(i, sel) }) { set(s.copy(curve = it)) }
}

/** Round 8 — both triggers' range: nothing below the start, a full pull from the end. */
@Composable
internal fun TriggerRangeRows(r: PadRemap, set: (PadRemap) -> Unit) {
    val start = (listOf(0, 5, 10, 20, 30) + r.trigStart).distinct().sorted()
    val end = (listOf(100, 90, 80, 70, 60) + r.trigFull).distinct().sortedDescending()
    FieldLabel("Starts at: a light touch does nothing")
    GlassSegmentedControl(start.map { if (it == 0) "0 %" else "$it %" }, start.indexOf(r.trigStart).coerceAtLeast(0), Modifier.fillMaxWidth(),
        collapse = false) { set(r.copy(trigStart = start[it])) }
    FieldLabel("Full at: a short pull is enough")
    GlassSegmentedControl(end.map { "$it %" }, end.indexOf(r.trigFull).coerceAtLeast(0), Modifier.fillMaxWidth(), collapse = false) {
        set(r.copy(trigFull = end[it])) }
}

/** Round 8 — emulator presets built only from verified DEFAULTS. */
private object EmuPresets {
    private fun keys(code: Int) = RemapTarget.Keys(listOf(code))
    /** The Shift layer (hold Select) — RetroArch's default keyboard hotkeys. */
    val retroArch = mapOf(
        ThorButton.R1 to keys(android.view.KeyEvent.KEYCODE_F2),       // save state
        ThorButton.L1 to keys(android.view.KeyEvent.KEYCODE_F4),       // load state
        ThorButton.R2 to keys(android.view.KeyEvent.KEYCODE_SPACE),    // fast-forward (toggle)
        ThorButton.START to keys(android.view.KeyEvent.KEYCODE_F1),    // menu
    )
    /** PPSSPP, Dolphin, melonDS, Azahar / Citra / Lime3DS, Lemuroid: Back opens the menu by default. */
    val menuByBack = listOf("org.ppsspp", "org.dolphinemu", "me.magnum.melon", "org.azahar", "org.citra", "io.github.lime3ds", "com.swordfish.lemuroid")
    val menuTarget: RemapTarget = RemapTarget.Action(ThorAction.BACK)
}

/** A connected controller's name from its key (connected now, else from the key itself). */
internal fun padNameOf(key: String): String =
    ExtPadsCtl.pads.values.firstOrNull { it.key == key }?.name ?: if (key == ExtPads.PAIR_KEY) "Joy-Con pair" else key.substringAfter('-').replace('_', ' ').trim()

/**
 * Game controls for every controller (2026-10-03; dev build 16, WP6): the tabs — the Thor, then each connected
 * controller by player ([ExtPadsCtl.byPlayer], one sort order); a page opened on one controller's own controls
 * ([fixedPad]: its every-game editor) has its tab alone, connected or not. Nothing else: RemapScreen draws every tab the
 * same way, from [PadControls.tab] — the engine's very answer. (PadUsesThors, the card a controller's tab showed instead
 * of the editor, is gone: its Player 1 row is in Game settings (the game's section), its "Give it its own controls" the chip's pill.)
 */
@Composable
private fun ControlsRouter(fixedPad: String?, @Suppress("UNUSED_PARAMETER") v: Int): List<TabPad> {
    @Suppress("UNUSED_VARIABLE") val pv = ExtPadsCtl.version.intValue
    val docked = ExtPadsCtl.seatPad()?.key                                 // dev build 18f: docked, or by its switch
    fun of(p: ExtPadsCtl.Pad) = TabPad(p.key, p.name, p.kind, p.number, p.node.removePrefix("hidraw").toIntOrNull() ?: 999, p.away, p.key == docked)
    if (fixedPad != null) return listOf(ExtPadsCtl.pads.values.firstOrNull { it.key == fixedPad }?.let(::of)
        ?: TabPad(fixedPad, padNameOf(fixedPad), ControllerKind.ofKey(fixedPad)))
    return listOf(TabPad(null, "The Thor", ControllerKind.THOR)) + ExtPadsCtl.byPlayer().map(::of)
}

/** dev build 16 (WP6): what More needs about the page and its tab. [compact]: the header left Performance out (here
 *  then); [parts]: the drawing's parts only a connected controller has (SL / SR, its Home going to the game);
 *  1.5-beta3 step G (phase 3, study W8): a part opens its own panel now (Popup.PART); these rows stay a second way in. */
private class MoreCtx(val baseKey: String, val appPkg: String, val appLabel: String, val label: String, val everyEditor: Boolean,
                      val tab: TabPad, val padTab: PadTab?)

/** A controller's own part's name ([PadRemap.pads] codes) in [look]'s names. */
private fun partName(code: Int, look: PadLook): String = PadRemap.BY_CODE[code]?.let { if (it.isDpad) it.spoken(look) else it.label(look) }
    ?: when (code) { PadRemap.HOME_CODE -> Vocab.name(ThorButton.HOME, look); 0x132 -> "SL"; 0x135 -> "SR"; else -> "?" }

/** "Game settings ›" (build 18 round 2, MORE-12: was "More ›"; the compact header's gear): the less frequent things, off
 *  the drawing (the owner chose the "after" mockup, 2026-09-26). 1.5-beta3 step G (phase 4, study W9, mockup 7b): three groups
 *  under plain headers, "<game> (this game)" (Performance, Player 1), "All of <app>" (Game controls in this app, When it
 *  moves) and "These controls" (the shift button, Chords, Presets, Share, Changes · Put all back, and on a controller's tab
 *  Remove / Bring back); [twoColumns] on the top screen (the first two groups left, these controls right), else one column
 *  in that order. Put all back is in Changes (its row opens it: [onChanges]); a controller's other buttons each have their
 *  own panel on the drawing (W8). A controller's every-game editor has no game or app groups (its page owns them). */
@Composable
private fun MorePanel(remap: PadRemap, first: FocusRequester, m: MoreCtx, twoColumns: Boolean, onPerf: () -> Unit, onPresets: () -> Unit,
                      onShare: () -> Unit, onChanges: () -> Unit, onShift: (ThorButton?) -> Unit, onChords: () -> Unit,
                      onRemove: (String) -> Unit, onBringBack: (String) -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val look = currentLook()
    val v = AppConfigStore.version.intValue + PadProfiles.version.intValue + ExtPadsCtl.version.intValue
    val t = m.padTab
    // a controller's tab with nothing of its own: nothing to share or put back (it uses the Thor's, or its plain buttons)
    val nothingOwn = t != null && t.editKey == null
    // build 18 (GC10, gd-D11): the popup fades at an edge with more beyond
    val scroll = rememberScrollState()
    // b3y (T12, R2 F5): side by side, Right from Performance goes to the Shift button's chips (the right column starts with
    // a label: they were out of the Right search's reach, so Right did nothing)
    val shiftReq = remember { FocusRequester() }
    // b3zc W13: on the Thor, Right from Performance still did nothing (the right column was reached only from the cards' last
    // cell): the row itself takes Right to the right column's first row, as a choice's `down` does (GlassSegmentedControl)
    val toShift = if (GameSettingsRules.rightToShift(twoColumns, m.everyEditor)) Modifier.focusProperties { right = shiftReq }
        .onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight && runCatching { shiftReq.requestFocus() }.isSuccess }
        else Modifier
    // ── this game, then all of its app (a controller's every-game editor has none: its page owns that) ──
    val gameAndApp: @Composable () -> Unit = {
        // build 18 (GC10, gd-D14): the section names say the scope — a game's own (its name, "(this game)": mockup 7b), then
        // all of its app; an app's settings under its name alone
        val isGame = GameProfiles.isGame(m.baseKey)
        SectionHeader(GameSettingsRules.thisGame(if (isGame) m.label else m.appLabel, isGame))
        // build 18 (GC10, FTU-21): named as the header's button and the popup's title. Phase 4 (mockup 7b, study Q11): on every
        // screen, with its value (it was the compact header's only); the header's Performance › stays (one of its three doors)
        val perfValue = remember(v, m.baseKey) {
            val own = Profiles.get(m.baseKey).perf
            val usual = (if (isGame) AppConfigStore.get(m.appPkg).perf else null) ?: PerfProfiles.usual(ctx).perf
            GameSettingsRules.perfValue(own?.label, usual?.label, Tuners.installed(ctx) != null)
        }
        GlassListRow("Performance", toShift.helpKey(GameKeys.Sheet.PERF), value = perfValue, end = RowEnd.CHEVRON, onClick = onPerf)
        // player 1 while this game (or app) has the controller — a game profile's own, else its app's, else the usual order
        // (dev build 16, WP6: moved here from the controller tab's card)
        val own1 = if (isGame) GameProfiles.get(m.baseKey)?.extFirst else AppConfigStore.get(m.baseKey).extFirst
        if (ExtPadsCtl.pads.isNotEmpty() || own1 != null) {
            // dev build 17: the registry's name. Build 18 (GC12, gd-D25): the section above names the game
            FieldLabel(NavCards.GC_PLAYER1.title)
            val usualConnected = ExtPadsCtl.orderFor(ctx, if (isGame) m.appPkg else null)
            // phase 4 (study B5, mockup 7b): each choice with the controller that would be player 1, its P1 badge
            val pad = connectedFamily()
            val families = listOf(if (usualConnected) pad else PicFamily.THOR, pad, PicFamily.THOR)
            GlassSegmentedControl(GameSettingsRules.playerOne(usualConnected), GameSettingsRules.playerOneIndex(own1),
                Modifier.fillMaxWidth().helpKey(NavCards.GC_PLAYER1.id), collapse = false, pictures = picturesOf(3) { i, s -> PlayerOnePicture(families[i], s) }) { i ->
                val v1 = GameSettingsRules.playerOneOf(i)
                if (isGame) GameProfiles.get(m.baseKey)?.let { GameProfiles.set(m.baseKey, it.copy(extFirst = v1)) }
                else AppConfigStore.update(m.baseKey) { it.copy(extFirst = v1) }
            }
            // dev build 15 (C5): a running game keeps its controllers — the order changes at its next start
            // b3zb (gc_words 1.8): shorter, and true for an app too
            Caption("Usual: from ${Say.path(NavCards.ORDER)}. It changes the next time it starts.")
        }
        // dev build 17 (theme G, D10): a controller without motion of its own, the Thor's gyro on for this game — it stays the
        // Thor's (what the Thor's gyro follows: the game's controls, else its app's)
        if (m.padTab != null && !m.tab.kind.gyro && PadControls.thorConfigFor(m.baseKey).remap?.gyro?.isOn == true)
            Caption(GameWords.thorMotionStays(m.tab.name))
        // build 18 (GC10, gd-D14): a game's page — what follows is all of its app's
        if (isGame) SectionHeader(GameSettingsRules.allOf(m.appLabel))
        // 1.4 (GitHub #60): the input layer for this app — Off gives it the Thor's own controller. dev build 16 (WP4): keyed
        // on the app, never "*"
        // dev build 17 (WP11): its name is the registry's — the paths to it say the same (its caption names the app)
        FieldLabel(NavCards.GC_APP_LAYER.title)
        val layer = AppConfigStore.get(m.appPkg).layer
        // dev build 17 (WP9): an inherited value is "Usual (<value>)" — what the setting for every app gives this one
        val usualLayer = when (PadLayerCtl.mode) {
            PadLayerCtl.Mode.EVERYWHERE -> true; PadLayerCtl.Mode.NOWHERE -> false; PadLayerCtl.Mode.SET_UP -> PadLayerCtl.isSetUp(m.appPkg) }
        GlassSegmentedControl(listOf(Say.usual(if (usualLayer) "on" else "off"), "On", "Off"), when (layer) { null -> 0; true -> 1; false -> 2 }, Modifier.fillMaxWidth().helpKey(NavCards.GC_APP_LAYER.id),
            collapse = false) { i -> PadLayerCtl.setForApp(ctx, m.appPkg, when (i) { 1 -> true; 2 -> false; else -> null }) }
        Caption(when (layer) {
            false -> "Off: ${m.appLabel} reads the Thor's buttons directly, for a game that ignores Game controls. Nothing here works then."
            true -> "On for ${m.appLabel}, whatever the setting for other apps."
            null -> "Usual: ${PadLayerCtl.mode.label.lowercase()} (${Say.path(NavCards.LAYER)})."   // the lookup finds the label by its capital (L10n.Catalogue.recased)
        })
        // 1.4: per game — the controller goes with it when it's moved (hold Back), or stays
        // build 18 (GC12, gd-D25): the section names it. b3zb (gc_words 1.8 and 3d): the registry's name, paired with
        // the app settings' "When the app moves" (each line names the other's place)
        FieldLabel(NavCards.GC_MOVE.title)
        val follow = AppConfigStore.get(m.appPkg).followMove
        // review WP9-2: what it inherits, as the service decides it — Always top / bottom: it stays, whatever the
        // (kept, hidden) "Follows a game you move" switch says
        val lockedPut = AppSettings.focusLockEnabled && !AppSettings.focusSticky
        val usualFollow = !lockedPut && AppSettings.focusFollowsMove
        // phase 4 (study B3, mockup 7b): each choice as the mini Thor, the game moved up and the controller gone with it or not
        // b3zc W13: the names on one line at one size that fits ("Usual (goes with" was cut under its picture)
        GlassSegmentedControl(listOf(Say.usual(if (usualFollow) "goes with it" else "stays"), "Goes with it", "Stays"),
            when (follow) { null -> 0; true -> 1; false -> 2 }, Modifier.fillMaxWidth().helpKey(NavCards.GC_MOVE.id), collapse = false, oneLine = true,
            pictures = picturesOf(3) { i, s -> MovePicture(GameSettingsRules.moveFollows(i, usualFollow), s) }) { i ->
            AppConfigStore.update(m.appPkg) { it.copy(followMove = when (i) { 1 -> true; 2 -> false; else -> null }) } }
        Caption(when {
            lockedPut -> "The controller is set to Always top / bottom (${Say.path(NavCards.WHICH_SCREEN)}): it stays."
            follow == null -> "Usual: " + (if (AppSettings.focusFollowsMove) "it goes with it" else "it stays") + " (${Say.path(NavCards.WHICH_SCREEN)})."
            follow -> "Move or swap ${m.appLabel} (hold Back): the controller goes to its new screen."
            else -> "The controller stays on its screen when ${m.appLabel} moves."
        })
        Caption("Whether ${m.appLabel} keeps running or reopens there: ${Say.path(NavCards.APP_MOVE, from = NavPages.GAME)}.")
    }
    // ── these controls ──
    val theseControls: @Composable () -> Unit = {
        SectionHeader(NavCards.GC_BRING_BACK.section!!.substringAfterLast(Nav.SEP))   // (the pills send here by that name: B5's Bring back)
        // hold-to-shift: opt-in, off by default (2026-09-26). Phase 4 (mockup 7b): first, its choices as badges
        FieldLabel(GameSettingsRules.SHIFT_LABEL)
        val opts = listOf<ThorButton?>(null) + PadRemap.SHIFTS
        GlassSegmentedControl(opts.map { it?.spoken(look) ?: "Off" }, opts.indexOf(remap.shift).coerceAtLeast(0), Modifier.fillMaxWidth().helpKey(GameKeys.Sheet.SHIFT),
            collapse = false, focusRequester = shiftReq, pictures = picturesOf(opts.size) { i, s -> ShiftPicture(opts[i], look, s) }) { onShift(opts[it]) }
        // 1.5-beta2 (Q11): alone, its own job when it has one (b19: Wayfinder plays it), else its tap, late (review: the
        // whole line from ShiftRules, 20 words at most)
        Caption(if (remap.shift == null) "Off: every button works as usual." else ShiftRules.caption(remap.shift, remap, look))
        // build 18 (GC10, gd-D13): rows that open a popup — the name, its value, the chevron at the right edge (centred buttons
        // with "›" mid-label and the description in parentheses read as something else)
        GlassListRow("Chords", Modifier.helpKey(GameKeys.Sheet.CHORDS), value = GameSettingsRules.chordsValue(remap.chords.size), end = RowEnd.CHEVRON, onClick = onChords)
        GlassListRow("Presets", Modifier.helpKey(GameKeys.Sheet.PRESETS), value = GameSettingsRules.PRESETS_VALUE, end = RowEnd.CHEVRON, onClick = onPresets)
        if (!m.everyEditor) {
            if (nothingOwn) Caption(GameWords.nothingOwn("share", t!!.source))
            else GlassListRow("Share these controls", Modifier.helpKey(GameKeys.Sheet.SHARE), end = RowEnd.CHEVRON, onClick = onShare)
        }
        // phase 4 (study W12, mockup 7b): Put all back lives in Changes (first there, two presses); this row opens it
        GlassListRow(GameSettingsRules.CHANGES_ROW, value = GameSettingsRules.changesValue(remap.changes), modifier = Modifier.helpKey(GameKeys.Sheet.CHANGES),
            end = RowEnd.CHEVRON, onClick = onChanges)
        // a controller's own controls at this page's level: Remove (two presses; kept for Bring back) — D7's other half, the
        // chip's "Use the Thor's again" only switches them off
        if (t != null) {
            val pageKey = PadProfiles.key(m.baseKey, t.pad)
            if (PadProfiles.has(pageKey)) ConfirmButton("Remove its own controls for ${m.label}", "Press again to remove them", { onRemove(pageKey) },
                Modifier.fillMaxWidth().helpKey(NavCards.GC_BRING_BACK.id), size = ButtonSize.COMPACT)
            // critique B5: what a change or Remove replaced here is kept — never a silent store. dev build 16 review (WP4-1):
            // several kept: each press brings the next earlier one (what was there goes last in the line)
            val kept = PadControls.keptCount(pageKey)
            // b3zb (gc_words 1.8): a row with its value, as on the controller's page (the "=" went)
            if (kept > 0) GlassListRow("${NavCards.GC_BRING_BACK.title} its earlier controls", Modifier.helpKey(NavCards.GC_BRING_BACK.id),
                value = if (kept > 1) "$kept kept · each press goes one back" else "1 kept") { onBringBack(pageKey) }
        }
    }
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // build 18 (GC4, G15 + MORE-12): a top popup — "Close"; titled as the paths and the header's button name it (NavCards'
        // section "Game settings")
        ModalHeader(GAME_SETTINGS, onClose)
        // dev build 17 (WP8, critique F7): the popup opens on its first control, not on Back
        if (twoColumns && !m.everyEditor) Row(Modifier.focusRequester(first), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { gameAndApp() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { theseControls() }
        } else Column(Modifier.focusRequester(first), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!m.everyEditor) gameAndApp()
            theseControls()
        }
    }
}

/** dev build 15 (WP2): Game controls' face buttons for this game — positions only, through the one [FaceStyleControl]; X
 *  switches them (on the drawing). Behind an open popup it's out of the controller's reach. Build 18 (GC8): every tab's
 *  "Usual (<its usual>)" | the other style ([GameTabRules.faceOptions]) — [labelOf] names them, [width] narrower in a compact
 *  header, else one width on every tab. */
@Composable
private fun GameFacePills(choices: List<FaceChoice>, selected: FaceChoice, labelOf: (FaceChoice) -> String, focusable: Boolean,
                          width: Dp = 200.dp, caption: String? = null, onPick: (FaceChoice) -> Unit) {
    // b3zb (gc_words 1.1): nothing said what the pills are — a small caption over them where there is room ([caption])
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    if (caption != null) Text(caption, Modifier.padding(start = 6.dp), color = LocalGlass.current.textTertiary,
        style = MaterialTheme.typography.labelSmall, maxLines = 1)
    // build 18 (GC8, gd-D03): [width] = the hint and the pills (+ the panel's 4 dp padding a side); the X / □ shortcut sits 6 dp
    // left of the group — it was glued to the last segment and read as one of its words
    // b3zb (2026-11-29): no X badge any more (X is reset now: the pills alone switch the face buttons); Y: their sheet
    Row(Modifier.width(width + 8.dp).helpKey(GameKeys.Sheet.FACE), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassPanel(Modifier.weight(1f), radius = Radii.Row, strong = true) {
            Box(Modifier.padding(4.dp)) {
                FaceStyleControl(choices, selected, labelOf, Modifier.fillMaxWidth(), itemsFocusable = focusable, compact = true, onPick = onPick)
            }
        }
    }
    }
}

/** dev build 16 (WP6): one controller's tab — a small drawing of its kind, its name, whose controls it plays ([mark]: build 18,
 *  GC9 — "Own" · "Thor's" · "Plain" on a hairline capsule, never ● ○ –), the underline as the old popup tabs had. */
@Composable
private fun ControllerTabItem(t: TabPad, art: PadArt, active: Boolean, mark: String?, modifier: Modifier, focus: FocusRequester, onClick: () -> Unit) {
    val g = LocalGlass.current
    // build 18 (GC9, gd-D07): its icon ([PadArt.iconPath]: the Thor's clamshell, a pad's body)
    val icon = remember(art.iconPath) { androidx.compose.ui.graphics.vector.PathParser().parsePathString(art.iconPath).toPath() }
    FocusableGlass(onClick = onClick, radius = Radii.Chip, modifier = modifier, focusRequester = focus) {
        Column(Modifier.fillMaxWidth().padding(top = 7.dp, start = 6.dp, end = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val ink = if (active) g.accent else g.textSecondary
                Canvas(Modifier.size(20.dp, 14.dp)) {
                    val p = icon
                    val b = p.getBounds()
                    if (b.width <= 0f || b.height <= 0f) return@Canvas
                    val k = minOf(size.width / b.width, size.height / b.height)
                    withTransform({
                        translate((size.width - b.width * k) / 2 - b.left * k, (size.height - b.height * k) / 2 - b.top * k)
                        scale(k, k, Offset.Zero)
                    }) { drawPath(p, ink, style = Stroke(1.5.dp.toPx() / k)) }
                }
                Text(t.name + if (t.away) " · away" else "", color = ink, style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                mark?.let {
                    Text(it, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        modifier = Modifier.border(1.dp, g.textTertiary.copy(alpha = .5f), CircleShape).padding(horizontal = 7.dp, vertical = 1.dp))
                }
            }
            Box(Modifier.padding(top = 5.dp).width(56.dp).height(4.dp)
                .background(if (active) g.accent else Color.Transparent, RoundedCornerShape(Radii.Hairline)))
        }
    }
}

/** dev build 16 (WP6, critique M4, D10): a controller's motion aim in this game — its page's (Usual), or its own here
 *  (ExtPadsCtl.gyroFor / setGyroFor: the controller's, like its face — never part of its controls). A controller's
 *  every-game editor edits its page's value. Y / Reset (two presses) = back to Usual. Nintendo kinds only. */
@Composable
private fun PadGyroPopup(pad: String, name: String, base: String, label: String, first: FocusRequester, resetHold: ResetHold,
                         reset: () -> Unit, canReset: Boolean = true, note: String? = null, close: () -> Unit) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val v = ExtPadsCtl.version.intValue
    val every = base == PadProfiles.EVERY
    val page = ExtPadsCtl.gyro(ctx, pad)
    val here = ExtPadsCtl.gyroAt(ctx, pad, base)
    fun set(n: ExtPadsCtl.Gyro?) = ExtPadsCtl.setGyroFor(ctx, pad, base, n)
    // build 18 (GC10, gd-D11): the popup fades at an edge with more beyond
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // dev build 17 (WP8): Close on the left; Reset shares Y's two presses
        ModalHeader("Motion aim · $name", close, status = "Now: ${GameWords.motion(here ?: page)}",
            subtitle = "Turn and tilt $name to aim. ${MotionWords.SET_DOWN}",          // b3zb: 20 words
            leading = {
                Box(Modifier.size(32.dp).border(2.5.dp, g.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ScreenRotation, null, tint = g.accent, modifier = Modifier.size(18.dp))
                }
            }) { ResetOrNote(false, canReset, note, reset, resetHold, first) }        // build 18 (GC10, gd-D16)
        Box(Modifier.focusRequester(first)) {
            if (every) PadMotionRows(page, pictures = true) { set(it) }
            else GlassSegmentedControl(listOf("Usual (its page: ${GameWords.motion(page)})", "For $label"), if (here == null) 0 else 1,
                Modifier.fillMaxWidth(), collapse = false) { i ->
                if (i == 0) set(null) else if (here == null) set(page)             // starts as its page's aim
            }
        }
        if (!every) {
            if (here != null) PadMotionRows(here, pictures = true) { set(it) }
            else Caption("Its page's motion aim works here (${Nav.place(NavPages.CONTROLLER_PAGE, name)}).")
        }
    }
}

/** dev build 16 (WP6): a controller's motion aim — its page's card (Controller → it) and Game controls' motion popup (one
 *  game's own). */
@Composable
internal fun PadMotionRows(gy: ExtPadsCtl.Gyro, pictures: Boolean = false, set: (ExtPadsCtl.Gyro) -> Unit) {
    val g = LocalGlass.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 1.5-beta3 step G (phase 3, study W7): Game controls' motion aim draws the stick and the directions ([pictures])
        GlassSegmentedControl(listOf("Off", "Left stick", "Right stick"), gy.stick, Modifier.fillMaxWidth(),
            pictures = if (pictures) picturesOf(3) { i, s -> MotionStickPicture(i, s) } else null) { i ->
            set(ExtPadsCtl.Gyro(i, gy.sens, gy.flags))
        }
        // b3zb (gc_words 1.6 and 3c): the gyro's words, in one list here, on its page's card and in pad:motion
        if (gy.stick != 0) {
            Text("Speed ${gy.sens}", color = g.textSecondary, style = MaterialTheme.typography.bodyMedium)
            // 1.5.1: up to GYRO_MAX (was 50), the constants rather than the numbers
            val span = (ExtPadsCtl.GYRO_MAX - ExtPadsCtl.GYRO_MIN).toFloat()
            app.wayfinder.ui.GlassSlider((gy.sens - ExtPadsCtl.GYRO_MIN) / span, step = 1f / span) { f ->
                val n = (ExtPadsCtl.GYRO_MIN + Math.round(f * span)).coerceIn(ExtPadsCtl.GYRO_MIN, ExtPadsCtl.GYRO_MAX)
                if (n != gy.sens) set(ExtPadsCtl.Gyro(gy.stick, n, gy.flags))
            }
            GlassSegmentedControl(MotionWords.INVERT, gy.flags and 3,
                Modifier.fillMaxWidth(), label = MotionWords.INVERT_LABEL, collapse = if (pictures) false else null,
                pictures = if (pictures) picturesOf(4) { i, s -> MotionDirPicture(i, s) } else null) { i -> set(ExtPadsCtl.Gyro(gy.stick, gy.sens, (gy.flags and 4) or i)) }
            GlassSegmentedControl(MotionWords.TURN, if (gy.flags and 4 != 0) 1 else 0,
                Modifier.fillMaxWidth(), label = MotionWords.TURN_LABEL) { i -> set(ExtPadsCtl.Gyro(gy.stick, gy.sens, (gy.flags and 3) or (if (i == 1) 4 else 0))) }
        }
    }
}

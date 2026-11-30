package app.wayfinder

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 1.4 (2026-09-30) — Wayfinder's parts, each on or off: the Features page, the tour's
 * first question ("What do you want Wayfinder for?") and the one-time "choose your setup" card after an update.
 *
 * Screen switching is always on (moving and swapping apps, Recents, Home on each screen, the controller between the
 * screens, app pairs). Turning a part off hides it in Wayfinder and stops it — its combos are kept, not deleted, and
 * come back with it. Some parts ARE an existing setting (the quick panel = the AYN button's own switch; Game controls
 * = the input layer's "where it runs"); the others are stored here.
 *
 * An update never changes anything: every part stays on until the user chooses.
 */
object Features {
    private var prefs: SharedPreferences? = null

    /** Combos beyond screen switching (screenshots, brightness, Game controls, Keyboard & mouse…). */
    var moreCombos by mutableStateOf(true)
        private set
    /** Keyboard & mouse (Home + Y): keys, a trackpad and the game's guide on the other screen. */
    var deck by mutableStateOf(true)
        private set
    /** Stick lights: Wayfinder's effects (off = AYN's own lights, untouched). */
    var lights by mutableStateOf(true)
        private set
    /** The setup question was answered (the tour, or the card after an update). */
    var asked by mutableStateOf(true)
        private set

    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("thor_settings", Context.MODE_PRIVATE)
        prefs = p
        moreCombos = p.getBoolean("feat_combos", true)
        deck = p.getBoolean("feat_deck", true)
        lights = p.getBoolean("feat_lights", true)
        asked = p.getBoolean("setup_asked", false)
        // 1.5-beta3 review fix (D-1): beta2 kept the sheet and the layer whenever the layer was on and never cleared them, so
        // an update can find a stale kept value that Everything would bring back. Once: dropped unless this is "Just
        // switching screens" now (then it is that press's own value). PadLayerCtl may not be read yet: its stored mode.
        if (!p.getBoolean(KEPT_CHECKED, false)) {
            val layerOn = p.getString("layer_mode", null).let { it != null && it != PadLayerCtl.Mode.NOWHERE.name }
            val e = p.edit()
            if (dropKeptAtUpdate(listOf(moreCombos, AppSettings.aynButtonOurs, layerOn, deck, lights)))
                e.remove(SHEET_BEFORE).remove("lite_layer_before")
            e.putBoolean(KEPT_CHECKED, true).apply()
        }
    }

    /** Pure (FeaturesPresetTest): the one-time check at update drops a kept value unless every part is off now ([on], in
     *  [parts] order): only "Just switching screens" keeps one. */
    fun dropKeptAtUpdate(on: List<Boolean>): Boolean = presetOf(on) != Preset.JUST_SCREENS
    private const val KEPT_CHECKED = "lite_kept_checked"

    fun enableMoreCombos(on: Boolean) { moreCombos = on; save("feat_combos", on); ControlsStore.version.intValue++ }
    fun enableDeck(on: Boolean) { deck = on; save("feat_deck", on); ControlsStore.version.intValue++ }
    fun enableLights(ctx: Context, on: Boolean) {
        lights = on; save("feat_lights", on)
        ForegroundAppService.reapplyLights()
    }
    fun markAsked() { asked = true; save("setup_asked", true) }
    private fun save(k: String, v: Boolean) { prefs?.edit()?.putBoolean(k, v)?.apply() }

    /** The actions of screen switching — the combos that stay when "more combos" is off. */
    val SCREEN_ACTIONS = setOf(
        ThorAction.BACK, ThorAction.RECENTS, ThorAction.CLEAR_BACKGROUND, ThorAction.SWAP_OR_SEND,
        ThorAction.FOCUS_SWITCH_UP, ThorAction.FOCUS_SWITCH_DOWN, ThorAction.FOCUS_LOCK_TOGGLE,
        ThorAction.HOME_TOP, ThorAction.HOME_BOTTOM, ThorAction.HOME_BOTH, ThorAction.HOME_HERE,
        ThorAction.CLOSE_APP, ThorAction.CLOSE_OTHER, ThorAction.OPEN, ThorAction.TOGGLE_SECOND_SCREEN,
        ThorAction.TOGGLE_TOP_SCREEN, ThorAction.NOTHING,   // build 18 (GitHub #91, #81)
    )

    /** A combo's action is in use with the parts on now. */
    fun allows(a: ThorAction): Boolean = when {
        a == ThorAction.KEYBOARD -> deck && moreCombos
        a == ThorAction.QUICK_MENU -> AppSettings.aynButtonOurs || moreCombos
        // 1.5-beta2 (review of big test t3, F8): with Nowhere, an app set to On still runs Game controls (its setting
        // wins), so Home + X and the gyro toggle work while they run there
        a == ThorAction.GAME_CONTROLS || a == ThorAction.GYRO_TOGGLE ->
            (PadLayerCtl.mode != PadLayerCtl.Mode.NOWHERE || (PadLayerCtl.wanted && !PadLayerCtl.holding)) && moreCombos
        a in SCREEN_ACTIONS -> true
        else -> moreCombos
    }

    /** Game controls (the input layer) are on somewhere. */
    val gameControls: Boolean get() = PadLayerCtl.mode != PadLayerCtl.Mode.NOWHERE

    /** Build 18 (B10, MORE-04): the setup the parts make now — the Features page and the tour draw it selected. */
    enum class Preset { JUST_SCREENS, EVERYTHING, MIXED }
    /** Pure (JVM test): [on] = each part on or off — every one on is "Everything", none "Just switching screens". */
    fun presetOf(on: List<Boolean>): Preset = when {
        on.all { it } -> Preset.EVERYTHING
        on.none { it } -> Preset.JUST_SCREENS
        else -> Preset.MIXED
    }
    /** The parts "Just switching screens" turns off: more combos, the quick panel, Game controls, Keyboard & mouse, stick lights. */
    fun parts(): List<Boolean> = listOf(moreCombos, AppSettings.aynButtonOurs, gameControls, deck, lights)
    fun preset(): Preset = presetOf(parts())
    /** How many of the [parts] are on ("turns off 5 parts"). */
    fun partsOn(): Int = parts().count { it }

    /** "Just switching screens": the core only — the AYN button stays AYN's, no input layer, no Keyboard & mouse,
     *  no Wayfinder lights, no "Your controls" sheet. */
    fun justScreens(ctx: Context) {
        // what "Everything" puts back later
        if (PadLayerCtl.mode != PadLayerCtl.Mode.NOWHERE)
            prefs?.edit()?.putString("lite_layer_before", PadLayerCtl.mode.name)?.apply()
        // 1.5-beta3 (D-1, HUB-093): the combos sheet as it was, kept once (a second press must not keep its own "off")
        val p = prefs
        if (p != null && saveSheetBefore(p.contains(SHEET_BEFORE))) p.edit().putBoolean(SHEET_BEFORE, AppSettings.controlsSheet).apply()
        enableMoreCombos(false); enableDeck(false); enableLights(ctx, false)
        AppSettings.setAynButtonOursOn(false)
        PadLayerCtl.setMode(ctx, PadLayerCtl.Mode.NOWHERE)
        AppSettings.setControlsSheetOn(false)
        markAsked()
    }

    /** "Everything": every part on; the input layer in the games you set up (or as it was, if it was on). */
    fun everything(ctx: Context) {
        enableMoreCombos(true); enableDeck(true); enableLights(ctx, true)
        AppSettings.setAynButtonOursOn(true)
        // 1.5-beta3 (D-1, HUB-093): the sheet comes back only from "Just switching screens" (its kept value); else it stays
        // as it is ("Where Wayfinder opens: Top screen" stayed Top screen, it became "Top, combos below")
        val p = prefs
        val kept = p?.takeIf { it.contains(SHEET_BEFORE) }?.getBoolean(SHEET_BEFORE, true)
        AppSettings.setControlsSheetOn(sheetAfterEverything(kept, AppSettings.controlsSheet))
        if (PadLayerCtl.mode == PadLayerCtl.Mode.NOWHERE) {
            val before = runCatching { PadLayerCtl.Mode.valueOf(prefs?.getString("lite_layer_before", null)!!) }.getOrNull()
            PadLayerCtl.setMode(ctx, before ?: PadLayerCtl.Mode.SET_UP)
        }
        // what "Just switching screens" kept is used: gone, so a later Everything changes nothing it didn't turn off
        p?.edit()?.remove(SHEET_BEFORE)?.remove("lite_layer_before")?.apply()
        markAsked()
    }

    /** 1.5-beta3 (D-1): the combos sheet as "Just switching screens" found it (thor_settings; cleared by [everything] and by a
     *  choice on Screens › Where Wayfinder opens: [sheetChosen]). */
    private const val SHEET_BEFORE = "lite_sheet_before"

    /** Pure (FeaturesPresetTest): "Just switching screens" keeps the sheet's value only when none is kept yet ([alreadyKept]):
     *  a second press finds it off already, and must not keep that. */
    fun saveSheetBefore(alreadyKept: Boolean): Boolean = !alreadyKept

    /** Pure (FeaturesPresetTest): the sheet after "Everything": the value "Just switching screens" kept ([kept]), else as it
     *  is now ([now]): Everything never turns on a sheet nobody turned off. */
    fun sheetAfterEverything(kept: Boolean?, now: Boolean): Boolean = kept ?: now

    /** 1.5-beta3 (D-1): the user chose the sheet on Screens (Where Wayfinder opens, the Hints card): their choice wins over
     *  what "Just switching screens" kept. */
    fun sheetChosen() { prefs?.edit()?.remove(SHEET_BEFORE)?.apply() }

    /** Pure (FeaturesPresetTest, D-5): "Just switching screens" asks before it acts ("Press again to turn off N parts") unless
     *  that is the setup already (nothing to turn off). The Features page, the tour and the Hub's setup card all ask. */
    fun screensAsks(current: Preset): Boolean = current != Preset.JUST_SCREENS
}

package app.wayfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.AynGlyph
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassSheet
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.SectionHeader
import app.wayfinder.ui.HelpMark
import app.wayfinder.ui.helpKey
import app.wayfinder.ui.helpScope

/**
 * Hub → Quick panel: the AYN button's panel — whether the button opens it, and its
 * shortcuts in the same home-screen-style grid as the panel's own edit mode (✎).
 */
@Composable
fun PanelShortcutsPage(myDisplayId: Int, onBack: () -> Unit, go: (String) -> Unit) =
    SubPage(myDisplayId, NavPages.title(HubPage.PANEL), if (PanelPages.ON) PanelHubWords.SUBTITLE
        else "What the AYN button opens: modes, brightness, volume, stats, shortcuts", onBack) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        // build 18 (C7, pF23): what the switch does now, in a short line (24 words, both states, before)
        SettingCard(
            NavCards.PANEL_AYN,
            if (AppSettings.aynButtonOurs) "On: AYN opens Wayfinder's panel; press it again or ${Say.keyMenu(ThorButton.B)} to close. Nothing of AYN's is changed either way."
            else "Off: AYN opens AYN's drawer. Turn it on to open Wayfinder's quick panel instead.",
            checked = AppSettings.aynButtonOurs, onChecked = { AppSettings.setAynButtonOursOn(it) },
        )
        // 1.5-beta3 (C6): the AYN button's tap, hold and double tap have one place, Combos — one row to them here (they were
        // drawn on both pages). Undo: Simplify.C6 = false
        if (AppSettings.aynButtonOurs) {
            if (Simplify.C6) app.wayfinder.ui.GlassListRow("Tap, hold and double tap", value = "on ${NavPages.title(HubPage.CONTROLS)} · tap: ${AppSettings.aynTap.title}",
                id = "panel:ayn_rows", end = app.wayfinder.ui.RowEnd.CHEVRON) {
                app.wayfinder.ui.ReturnFocus.pending = "ayn:tap"         // Combos opens on the AYN section (comboLanding keeps it)
                go(HubPage.CONTROLS)
            }
            else AynButtonChoices()
        }
        // 1.5-beta3 (panel rework): the two switches together, then the one way to the panel's pages: Arrange on the
        // panel itself (no copy of the panel here, no preview: nothing to drift). Today's page stays behind PanelPages.ON = false
        if (PanelPages.ON) {
            PanelTakesCard()
            PanelArrangeCard(myDisplayId)
        } else {
            // 1.5-beta3 (M6, GitHub #72): the panel's cards (Details, Media…) from here too — the same editor as the panel's
            // Arrange. Undo: Simplify.M6 = false
            if (Simplify.M6) {
                androidx.compose.runtime.remember { PanelCards.load(ctx) }
                SectionHeader(NavCards.PANEL_CARDS.title, help = NavCards.PANEL_CARDS.id)
                // 1.5-beta3 (step P): the panel's own Arrange, a small copy of the panel (its width): drag and drop, the tray under
                // the line. Round 8's list stays behind PanelArrange.DRAG = false
                if (PanelArrange.DRAG) {
                    // review fix (step P): the controller's keys said here too (no banner on this page). "Lowest" is said under the
                    // Frame rate card (the editor's, both places)
                    app.wayfinder.ui.Caption("Your panel as it opens. Hold a card and drag it; drop it under the line to take it off.")
                    app.wayfinder.ui.Caption(ArrangeHelp.hub())
                    androidx.compose.runtime.CompositionLocalProvider(LocalPanelStats provides rememberPanelStats()) {
                        // 1.5-beta3 step H0: the help button on a card here opens the section's sheet (a card with sizes keeps it for Size)
                        Box(Modifier.widthIn(max = 560.dp).helpScope(NavCards.PANEL_CARDS.id)) {
                            ArrangeCards({ id -> ArrangeFace(id, {}, hub = true) }, focusId = NavCards.PANEL_CARDS.id, banner = false)
                        }
                    }
                } else {
                    app.wayfinder.ui.Caption("Which cards the panel shows, top to bottom. Details and Media are off at first.")
                    Box(Modifier.fillMaxWidth().helpScope(NavCards.PANEL_CARDS.id)) { CardsEditor(title = null) }
                }
            }
            SectionHeader("Shortcuts", help = "panel:shortcuts")
            // build 18 (C10, V18): plain words (the grid's own title and help line are E2's)
            app.wayfinder.ui.Caption("You can also change them in the panel (Arrange).")
            // 1.5-beta3 step H0: the grid's cells keep the help button for Remove (they take it first); the rest of the editor opens
            // the section's sheet
            Box(Modifier.fillMaxWidth().helpScope("panel:shortcuts")) { ShortcutGridEditor(columns = 4, cellHeight = 72.dp) }
            // 1.5-beta3 (F9): out of its one-card fold
            // 1.3 (GitHub #31)
            PanelTakesCard()
        }
        // dev build 17 (WP11): App pairs are on Screens (screen switching: there with the quick panel off too)
    }

/** 1.3 (GitHub #31): the panel takes the controller (its switch; 1.5-beta3, F9: out of its one-card fold). Both pages draw it:
 *  the new one beside the AYN button's switch, today's after the shortcut editor. */
@Composable
private fun PanelTakesCard() {
    SettingCard(
        NavCards.PANEL_TAKES,
        if (AppSettings.panelTakesController) "On: the D-pad and ${Say.menu(ThorButton.A)} move around the panel, ${Say.menu(ThorButton.B)} closes it. The game gets the controller back when it closes."
        else "Off: the panel is touch-only and the game keeps the controller while it's open. The AYN button or its × closes it. On a TV or monitor it takes the controller anyway.",
        checked = AppSettings.panelTakesController, onChecked = { AppSettings.setPanelTakesControllerOn(it) },
    )
    // 1.5.1 (disc): GitHub D165, a Home tap on a controller or docked opens the panel (on by default); drawn right after it on both pages
    val home = Say.btn(ThorButton.HOME)
    SettingCard(
        NavCards.PANEL_TV_HOME,
        if (AppSettings.tvHomePanel) "On: a tap of $home on a connected controller, or docked on a TV, opens the panel. A second tap goes home. ${Say.hold(home, cap = true)} for your combos as usual."
        else "Off: $home goes home",
        checked = AppSettings.tvHomePanel, onChecked = { AppSettings.setTvHomePanelOn(it) },
    )
}

/** 1.5-beta3 (panel rework): the card that leads to the panel's pages. Arrange on the panel opens the quick panel in
 *  Arrange (the panel itself, exactly as it looks); Show me how opens it on its guided tour; Reset the panel (two presses)
 *  brings back the default pages, widgets and shortcuts. Without Wayfinder's service the panel can't open: the two buttons
 *  are dimmed and say why (the caption, and a pill on a press). A Search hit lands on the card's first control (its group). */
@Composable
private fun PanelArrangeCard(myDisplayId: Int) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val live = ForegroundAppService.isRunning
    SettingCard(NavCards.PANEL_ARRANGE, PanelHubWords.CARD_LINE) {
        if (!live) app.wayfinder.ui.Caption(PanelHubWords.serviceOff())
        val why = { Overlays.pill(PanelHubWords.serviceOff(), CueOrigin.Window(myDisplayId)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            app.wayfinder.ui.GlassButton(PanelHubWords.ARRANGE, { ForegroundAppService.openQuickPanel(PanelHubRules.startOf(PanelHubRules.Button.ARRANGE)) },
                kind = app.wayfinder.ui.ButtonKind.PRIMARY, enabled = live, onDisabledClick = why)
            app.wayfinder.ui.GlassButton(PanelHubWords.SHOW_ME, { ForegroundAppService.openQuickPanel(PanelHubRules.startOf(PanelHubRules.Button.TOUR)) },
                kind = app.wayfinder.ui.ButtonKind.QUIET, enabled = live, onDisabledClick = why)
        }
        app.wayfinder.ui.ConfirmButton(PanelHubWords.RESET, PanelHubWords.RESET_ASK, { PanelPages.reset(ctx) },
            size = app.wayfinder.ui.ButtonSize.COMPACT)
    }
}

/** 1.5-beta3 (panel rework): the Quick panel page's own words, in one place (HubPanelPageTest reads them: plain, no
 *  dash, the glossary's). */
internal object PanelHubWords {
    const val SUBTITLE = "What the AYN button opens: pages of widgets and shortcuts"
    const val CARD_LINE = "Pages of widgets and shortcuts. You change them on the panel itself, exactly as it looks."
    const val ARRANGE = "Arrange on the panel"
    const val SHOW_ME = "Show me how"
    const val RESET = "Reset the panel"
    const val RESET_ASK = "Press again to reset the panel"
    /** Without Wayfinder's service the panel can't open (its place from the registry, never typed). */
    fun serviceOff(): String = "Wayfinder's service is off: turn it on in ${Nav.place(HubPage.HELP)}."
}

/** 1.5-beta3 (panel rework): what each of the card's buttons asks the panel for (pure: HubPanelPageTest). */
internal object PanelHubRules {
    enum class Button { ARRANGE, TOUR }
    fun startOf(b: Button): PanelStart = when (b) {
        Button.ARRANGE -> PanelStart.ARRANGE
        Button.TOUR -> PanelStart.TOUR
    }
}

/** 1.3 — what a tap and a hold on the AYN button do (Reddit: holding it used to turn a screen off).
 *  Also on the Combos page (1.3.1), where [canFocus] follows that page's modal rule. Build 18 (C4, CTL-06 / VD-08): each a
 *  row like a combo row (its action, its line, the AYN chip); A opens the one action picker in a sheet, on the current
 *  choice; B closes it and the focus is back on the row (the sheet's opener). */
@Composable
internal fun AynButtonChoices(canFocus: Boolean = true) {
    // every action but Open, Back and — build 18 (review) — "Turn Wayfinder off" (one press, no second press to confirm: a
    // combo's two buttons, the tile's two presses). Build 18 (C4 addendum, FTU-11): the tap never offers AYN's drawer — the
    // switch "AYN button opens the panel" gives it (one editor); a tap already on it stays (nothing written)
    val all = ThorAction.values().filter { ActionRegistry.isImplemented(it) && it != ThorAction.OPEN && it != ThorAction.BACK &&
        it != ThorAction.WAYFINDER_OFF }
    var open by remember { mutableStateOf<String?>(null) }
    val focus = Modifier.focusProperties { this.canFocus = canFocus }
    val tap = AppSettings.aynTap
    val hold = AppSettings.aynHold
    AynSlotRow(false, tap.title,
        if (tap == ThorAction.AYN_DRAWER) "The same as turning off “${NavCards.PANEL_AYN.title}”" else tap.description,
        "ayn:tap", focus) { open = "tap" }
    AynSlotRow(true, hold?.title ?: SAME_AS_TAP.first, hold?.description ?: SAME_AS_TAP.second, "ayn:hold", focus) { open = "hold" }
    // 1.5-beta2 (Q8, GitHub #51): a double tap, none by default; its line says what setting one costs the tap (set: only that,
    // the title names the action; review: the action's line too went over 20 words). b2d pass (polish): its id is its card's,
    // the row Search opens Combos on
    val double = AppSettings.aynDouble
    // 1.5.1 (D#128): a sentence start the lookup re-cases (L10n.Catalogue.recased)
    AynSlotRow(false, double?.title ?: NO_DOUBLE.first, if (double != null) DOUBLE_WAIT.replaceFirstChar { c -> c.uppercase() }
        else "When this is set, $DOUBLE_WAIT", id = NavCards.AYN_DOUBLE.id, modifier = focus, double = true) { open = "double" }
    val which = open ?: return
    val first = remember(which) { FocusRequester() }
    GlassSheet(onDismiss = { open = null }, modifier = Modifier.fillMaxWidth(0.7f).fillMaxHeight(0.86f), first = first, contentPadding = 0.dp) {
        val isHold = which == "hold"
        val isDouble = which == "double"
        // 1.5-beta2 (Q8): the double tap never offers "Nothing" (no double tap is its own first choice)
        ActionPicker(if (isHold) "Pick what a hold does" else if (isDouble) "Pick what a double tap does" else "Pick what a tap does",
            if (isHold) all else if (isDouble) all - ThorAction.NOTHING else all - ThorAction.AYN_DRAWER,
            current = if (isHold) hold else if (isDouble) double else tap, onCancel = { open = null },
            extraFirst = if (isHold) SAME_AS_TAP else if (isDouble) NO_DOUBLE else null,
            leading = { AynGlyph(isHold, 26.dp, double = isDouble) }, focus = first) { a ->
            if (isHold) AppSettings.chooseAynHold(a) else if (isDouble) AppSettings.chooseAynDouble(a) else a?.let { AppSettings.chooseAynTap(it) }
            open = null
        }
    }
}

/** The AYN hold's first choice: no action of its own. */
private val SAME_AS_TAP = "Same as a tap" to "Holding it does what a tap does, when you let go"

/** 1.5-beta2 (Q8, GitHub #51): the AYN double tap's first choice (the default): none, a tap stays instant. */
private val NO_DOUBLE = "No double tap" to "A single tap acts at once"
/** 1.5-beta2 (Q8): what a set double tap costs a single tap, from the engine's own window ([AynTaps.DOUBLE_MS]: "0.3 s"). */
private val DOUBLE_WAIT = "a single tap waits ${AynTaps.DOUBLE_MS / 1000.0} s to see if a second one comes"

/** Build 18 (C4): one AYN slot, drawn like a combo row — the action and its line, the AYN chip ([hold]: its hold's;
 *  1.5-beta2, Q8: [double], its double tap's). */
@Composable
private fun AynSlotRow(hold: Boolean, title: String, line: String, id: String, modifier: Modifier, double: Boolean = false, onClick: () -> Unit) {
    val g = LocalGlass.current
    // 1.5-beta3 step H0: each a ROW of HelpText under its own id (ayn:tap, ayn:hold, ayn:double): its "?" and the help button
    FocusableGlass(onClick = onClick, modifier = Modifier.fillMaxWidth().then(modifier).helpKey(id, title, line), radius = Radii.Card, focusId = id) { focused ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = g.textPrimary, style = MaterialTheme.typography.bodyLarge)
                Text(line, color = g.textTertiary, style = MaterialTheme.typography.bodySmall)
            }
            HelpMark(id, title, line, focused = focused, returnId = id)
            GlassPanel(radius = Radii.Control, strong = true) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { AynGlyph(hold, 26.dp, double = double) }
            }
        }
    }
}

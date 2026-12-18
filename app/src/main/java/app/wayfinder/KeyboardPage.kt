package app.wayfinder

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwapHoriz
import app.wayfinder.ui.Icon
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.wayfinder.keyboard.ALL_LAYOUTS
import app.wayfinder.keyboard.KbLayout
import app.wayfinder.keyboard.KeyboardControlsLegend
import app.wayfinder.keyboard.KeyboardPlacement
import app.wayfinder.keyboard.KeyboardSettings
import app.wayfinder.keyboard.ThorKeyboardService
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassActionButton
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.SectionHeader
import app.wayfinder.ui.Radii
import app.wayfinder.ui.FieldLabel
import app.wayfinder.ui.KeyLook
import app.wayfinder.ui.TokenArgb
import app.wayfinder.ui.focusId
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import app.wayfinder.ui.reportingFocusRequester
import app.wayfinder.ui.requestAfterLayout
import kotlinx.coroutines.launch
import app.wayfinder.ui.helpKey
import app.wayfinder.ui.helpScope

/** Is the Thor Keyboard switched on in Android's keyboard list / the one in use? */
enum class KeyboardState { OFF, ENABLED, ACTIVE }

fun keyboardState(ctx: Context): KeyboardState {
    val imm = ctx.getSystemService(InputMethodManager::class.java)
    val enabled = imm.enabledInputMethodList.any { it.packageName == ctx.packageName }
    val current = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
    return when {
        current.startsWith(ctx.packageName + "/") -> KeyboardState.ACTIVE
        enabled -> KeyboardState.ENABLED
        else -> KeyboardState.OFF
    }
}

/** The Hub tile's line. Build 18 (B22, FTU-16): it says Keyboard & mouse is here too (while that part is on). */
fun keyboardSummary(ctx: Context): String = when (keyboardState(ctx)) {
    KeyboardState.OFF -> "Press to turn on"
    KeyboardState.ENABLED -> "Ready · not in use"
    KeyboardState.ACTIVE -> "On · " + KeyboardSettings.layoutIds.size.let { if (it == 1) "1 language" else "$it languages" }
} + if (Features.deck) " · Keyboard & mouse" else ""

/**
 * Keyboard page. Setup is two taps and Android's own (it insists the user OKs any
 * new keyboard, since a keyboard sees what you type — no app may skip that): switch
 * it on in the list, then pick it. Gboard can stay installed; nothing to disable.
 */
@Composable
fun KeyboardPage(myDisplayId: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    KeyboardSettings.init(ctx)
    // Re-read the state whenever we come back from Android's keyboard screens.
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
    val state = remember(tick) { keyboardState(ctx) }

    SubPage(myDisplayId, NavPages.title(HubPage.KEYBOARD), "Type with touch or the controller, on the other screen or the same one", onBack) {
        // 1.5-beta3 H0 review: its header carries the setup button's sheet "?" (touch); the help button works on the button
        SectionHeader("Wayfinder Keyboard", help = "keyboard:setup")
        when (state) {
            KeyboardState.OFF -> GlassActionButton(
                "Turn on Wayfinder Keyboard", Icons.Rounded.Keyboard, Modifier.fillMaxWidth().helpScope("keyboard:setup"),
                subtitle = "One press: your old keyboard stays available",
            ) { Setup.useKeyboard(ctx); ForegroundAppService.later(1500) { tick++ } }
            KeyboardState.ENABLED -> GlassActionButton(
                "Use Wayfinder Keyboard", Icons.Rounded.SwapHoriz, Modifier.fillMaxWidth().helpScope("keyboard:setup"),
                subtitle = "One press: your old keyboard stays available",
            ) { Setup.useKeyboard(ctx); ForegroundAppService.later(1500) { tick++ } }
            KeyboardState.ACTIVE -> GlassActionButton(
                "Wayfinder Keyboard is on", Icons.Rounded.CheckCircle, Modifier.fillMaxWidth().helpScope("keyboard:setup"),
                subtitle = "Press to switch keyboards",
            ) { ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        }

        // build 18 (B3): the registry's cards (Search opens the page on them)
        // GitHub #153: with one screen or on a TV the keys open where you type: the line says why (the choice is kept).
        // b3zc W04: and the choice is dimmed and out of reach (it was live); nothing is written
        val kbGreyed = Screens.forUi(LocalContext.current).let { ScreenWords.greyed(it.layout, panel = it.panelBottom != null) }
        SettingCard(
            NavCards.KB_WHERE,
            kbGreyed ?: if (KeyboardSettings.placement == KeyboardPlacement.OTHER_SCREEN)
                "With a text box on the top screen, the keyboard fills the bottom one: the game keeps the top."
            else "Always at the bottom of the screen you're typing on, like a phone",
        ) {
            GlassSegmentedControl(listOf("Bottom screen", "Same screen"), KeyboardSettings.placement.ordinal,
                Modifier.fillMaxWidth().greyedOut(kbGreyed != null), itemsFocusable = kbGreyed == null) {
                if (kbGreyed == null) KeyboardSettings.setPlacementMode(KeyboardPlacement.values()[it])
            }
        }

        // 1.5.1 (GitHub #169): half-screen keys with one screen or a TV, on by default. Always live: it is the one-screen and TV choice
        SettingCard(NavCards.KB_COMPACT, Say.compactKeysLine(KeyboardSettings.compactKeys),
            checked = KeyboardSettings.compactKeys, onChecked = { KeyboardSettings.chooseCompactKeys(it) })

        // b18i (D3, GitHub #99; 2026-10-10): the thin keyboard window on the typing screen — on (1.4's) by default
        SettingCard(NavCards.KB_BAR, Say.thinBarLine(KeyboardSettings.thinBar),
            checked = KeyboardSettings.thinBar, onChecked = { KeyboardSettings.chooseThinBar(it) },
            // 1.5.1 (kb, GitHub #160): what the bar says, while it is on: Full (the default), Short or Empty
            body = barHintsBody(KeyboardSettings.thinBar))

        // 1.3 (GitHub #11). 1.5-beta3 (C5): where the controller's keys are shown, behind its "?" (the Hub's legend is cut)
        SettingCard(NavCards.KB_DPAD,
            short = if (KeyboardSettings.dpadKeys) "On: the D-pad moves between keys, the left stick moves the text cursor"
                else "Off: the left stick picks keys, the D-pad moves the text cursor",
            more = "The keyboard shows what each button does: its ${app.wayfinder.keyboard.KeyboardWords.BUTTONS} key, or click the left stick.",
            checked = KeyboardSettings.dpadKeys, onChecked = { KeyboardSettings.chooseDpadKeys(it) })

        // 1.5-beta2 (Q7, GitHub D#125 / #106): off by default
        SettingCard(NavCards.KB_NUMBERS,
            if (KeyboardSettings.numberRow) "On: a row of numbers from 1 to 0 above the letters"
            else "Off: the numbers are on ?123, or hold a key of the top row",
            checked = KeyboardSettings.numberRow, onChecked = { KeyboardSettings.chooseNumberRow(it) })

        // 1.5-beta4 (batch 7, swipe typing, GitHub D#123; H14 i): on by default. Its line says where it works
        SettingCard(NavCards.KB_SWIPE,
            short = if (KeyboardSettings.swipe) "On: slide a finger across the letters to type a word"
                else "Off: the keys type one letter at a time",
            more = "Not in Japanese, Chinese, Korean, Ukrainian, Arabic or Hebrew. Other words show above the keys: tap one to swap.",
            checked = KeyboardSettings.swipe, onChecked = { KeyboardSettings.chooseSwipe(it) })
        SettingCard(NavCards.KB_SWIPE_BLOCK,
            if (KeyboardSettings.swipeBlock) "On: swipe never offers swear words"
            else "Off: a swear word only when your swipe matches it best",
            checked = KeyboardSettings.swipeBlock, onChecked = { KeyboardSettings.chooseSwipeBlock(it) })

        // 1.5-beta3 (step L, as approved: keystyle2 = pictures, kbscope = both, seeth = 60any):
        // how the keys of both keyboards look — three pictures, the key colours, See-through keys
        KeyLookCard()

        SectionHeader("Languages · ${KeyboardSettings.layoutIds.size} on", help = "keyboard:languages")
        app.wayfinder.ui.Caption("The globe key switches between them.")
        // On first, in their switching order; then the rest.
        val on = KeyboardSettings.layoutIds.mapNotNull { id -> ALL_LAYOUTS.firstOrNull { it.id == id } }
        val off = ALL_LAYOUTS.filter { it.id !in KeyboardSettings.layoutIds }
        // 1.4: your languages; the others behind one row (like "Add a combo")
        // 1.5-beta3 step H0: the section's help button on any language tile
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().helpScope("keyboard:languages"),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            for (row in on.chunked(3)) LanguageRow(row)
            if (off.isNotEmpty()) MoreOptions("${off.size} more", title = "Add a language") { for (row in off.chunked(3)) LanguageRow(row) }
        }

        // build 18 (B22, FTU-16): Keyboard & mouse in sight, before More options (behind it, the page didn't show it was here;
        // its section has its own header). 1.5-beta3 (F10): its own fold, named after it
        DeckEditorSection()

        // 1.4: behind one row. 1.5-beta3 (C5): cut — the keyboard shows the same legend (its Buttons key, or L3); the D-pad
        // card's "?" says so. Undo: Simplify.C5 = false
        if (!Simplify.C5) MoreOptions("the controller's keys") {
        SectionHeader("With the controller")
        // review KB2: the legend's key by its label on the keyboard (was "?")
        app.wayfinder.ui.Caption("Also on the keyboard: the ${app.wayfinder.keyboard.KeyboardWords.BUTTONS} key, or click the left stick.")
        GlassPanel(Modifier.fillMaxWidth(), radius = Radii.Card) {
            KeyboardControlsLegend(Modifier.fillMaxWidth().padding(16.dp).height(300.dp), big = false)
        }
        }
    }
}

/** 1.5.1 (kb): the thin bar card's body: the choice while the bar is on, nothing while it is off. */
private fun barHintsBody(on: Boolean): (@Composable () -> Unit)? = if (on) BAR_HINTS_BODY else null
private val BAR_HINTS_BODY: @Composable () -> Unit = { BarHintsChoice() }

/** 1.5.1 (kb, GitHub #160): Keep a thin bar's "what it says" choice and its line. A function of its own (the Compose
 *  compiler's StackOverflow on nested lambdas). */
@Composable
private fun BarHintsChoice() {
    androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        GlassSegmentedControl(Say.BAR_HINTS, KeyboardSettings.barHints, Modifier.fillMaxWidth()) { KeyboardSettings.chooseBarHints(it) }
        app.wayfinder.ui.Caption(Say.barHintsLine(KeyboardSettings.barHints))
    }
}

/** 1.5-beta3 (step L): Keyboard › How the keys look — Glass, Plain (the default since D-27) or Black keys, each a picture of
 *  real keys in the colours chosen below; then the key colours (Wayfinder's, the sets, Your own…) and See-through keys.
 *  Nothing here follows another page: what the picture shows is what both keyboards draw. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)   // focusProperties' enter (dfix D3), as KeyColoursRow's
@Composable
private fun KeyLookCard() {
    val k = KeyboardSettings.keyLook()
    SettingCard(NavCards.KB_LOOK, when (k.style) {
        KeyLook.PLAIN -> "Plain: solid keys with no gloss, on Wayfinder Keyboard and Keyboard & mouse"
        KeyLook.BLACK -> "Black keys: black on black for OLED screens, on both keyboards"
        else -> "Glass: see-through keys with a gloss, on Wayfinder Keyboard and Keyboard & mouse"
    }) {
        // 1.5-beta3 dfix (D3 finding): a card link or Search lands on the chosen look, as every other choice does (it ringed Glass)
        val picks = remember { List(KeyLook.STYLES.size) { FocusRequester() } }
        Row(Modifier.fillMaxWidth().focusProperties { enter = { picks.getOrNull(k.style) ?: FocusRequester.Default } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KeyLook.STYLES.forEachIndexed { i, name ->
                app.wayfinder.ui.PictureOption(name, k.style == i, { KeyboardSettings.chooseKeyStyle(i) }, Modifier.weight(1f).focusRequester(picks[i])) {
                    app.wayfinder.ui.KeyStrip(app.wayfinder.ui.keyColours(k.copy(style = i, clear = 0)))
                }
            }
        }
        // 1.5-beta3 step H0: the two rows are INSETs of How the keys look (the help button opens its sheet at them)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().helpKey(NavCards.KB_COLOURS.id)) {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                KeyColoursRow(k, focusId = NavCards.KB_COLOURS.id)
                if (k.colours == KeyLook.OWN) OwnKeyColours(k)
            }
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().helpKey(NavCards.KB_CLEAR.id)) {
            KeyClearRow(k, focusId = NavCards.KB_CLEAR.id)
        }
    }
}

/** The key colours: Wayfinder's (the plain Wayfinder blue, D-26: the first), the colour sets, Your own… [focusId]: the row's
 *  id (Search's "Key colours"). Review fix: the blue set is left out (Wayfinder's already shows it: two tiles drew the same
 *  keys), unless it is the saved choice, so a saved choice never disappears. */
@Composable
private fun KeyColoursRow(k: KeyLook, focusId: String) {
    val sets = app.wayfinder.ui.ColourSets.all.filter { it.id != app.wayfinder.ui.ColourSets.BLUE || it.id == k.colours }
    val choices = listOf(KeyLook.APP to "Wayfinder's") + sets.map { it.id to it.name } + (KeyLook.OWN to "Your own…")
    Column(Modifier.fillMaxWidth().focusId(focusId).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(NavCards.KB_COLOURS.title)
        for (row in choices.chunked(4)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((id, name) in row) {
                app.wayfinder.ui.PictureOption(name, k.colours == id, { KeyboardSettings.chooseKeyColours(id) }, Modifier.weight(1f)) {
                    if (id == KeyLook.OWN) app.wayfinder.ui.OwnKeySwatch(k) else app.wayfinder.ui.KeySwatch(k.copy(colours = id, clear = 0))
                }
            }
            repeat(4 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Your own key colours: keys, letters, accent (Black keys keep their black: letters and accent only), a fix when the letters
 *  can't be read on the keys, and a reset (two presses). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)   // focusProperties' enter, as Hub's CustomColorPickers
@Composable
private fun OwnKeyColours(k: KeyLook) {
    val black = k.style == KeyLook.BLACK
    val keys = k.ownKeyFace                               // review fix: from ui/ (Black keys' black lives there)
    // review fix: as Your own colours (Hub's CustomColorPickers): Down into the pickers lands on the first shown (B11), and
    // "Fix the letter colour" hands the focus to the Letters picker it changed (its notice goes with it: not left on nothing)
    val first = remember { FocusRequester() }
    val lettersPick = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (TokenArgb.contrast(k.own[1] or 0xFF000000, keys) < 4.5)
        app.wayfinder.ui.GlassNotice("Letters are hard to read on these keys, so the keyboard shows them in white or black.",
            app.wayfinder.ui.NoticeKind.WARN, Modifier.fillMaxWidth(), action = "Fix the letter colour",
            onAction = { KeyboardSettings.setKeyColour(1, TokenArgb.keyLetters(keys, k.own[1]).toInt()); scope.launch { lettersPick.requestAfterLayout() } })
    else if (TokenArgb.contrast(k.own[2] or 0xFF000000, keys) < 3.0)
        app.wayfinder.ui.GlassNotice("The accent is close to the keys: Enter and Shift look like the other keys.",
            app.wayfinder.ui.NoticeKind.INFO, Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth().focusProperties { enter = { app.wayfinder.ui.arrivalTo(if (black) lettersPick else first) } }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        KeyLook.OWN_NAMES.forEachIndexed { i, name ->
            if (i == 0 && black) return@forEachIndexed
            ColorPick(name, k.own[i].toInt(), Modifier.weight(1f).then(when (i) {
                0 -> Modifier.focusRequester(first).focusGroup()
                1 -> Modifier.reportingFocusRequester(lettersPick).focusGroup()   // says whether it holds the focus
                else -> Modifier
            })) { KeyboardSettings.setKeyColour(i, it) }
        }
    }
    app.wayfinder.ui.ConfirmButton("Reset key colours", "Press again to reset the three colours",
        { KeyLook.OWN_DEFAULTS.forEachIndexed { i, c -> KeyboardSettings.setKeyColour(i, c.toInt()) } },
        size = app.wayfinder.ui.ButtonSize.COMPACT)
}

/** See-through keys, 0-60 % in steps of 5 (seeth = 60any, kbname): with any colours; the letters and the
 *  controller's ring stay solid (KeyLookTest checks them over a white, a black and a grey game). [focusId]: Search's. */
@Composable
private fun KeyClearRow(k: KeyLook, focusId: String) {
    Column(Modifier.fillMaxWidth().focusId(focusId).focusGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LevelRow(null, NavCards.KB_CLEAR.title, compact = false, value = "${k.clear} %", pos = k.clear / TokenArgb.CLEAR_MAX.toFloat(),
            step = TokenArgb.CLEAR_STEP.toFloat() / TokenArgb.CLEAR_MAX, iconSlot = false) { KeyboardSettings.chooseKeyClear(Math.round(it * TokenArgb.CLEAR_MAX / TokenArgb.CLEAR_STEP.toFloat()) * TokenArgb.CLEAR_STEP) }
        app.wayfinder.ui.Caption(if (k.clear == 0) "Off: the keys cover the game behind them"
            else "On: the game shows through, the letters and the controller's ring stay solid")
    }
}

@Composable
private fun LanguageRow(row: List<KbLayout>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (l in row) LanguageTile(l, Modifier.weight(1f))
        repeat(3 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun LanguageTile(l: KbLayout, modifier: Modifier) {
    val g = LocalGlass.current
    val checked = l.id in KeyboardSettings.layoutIds
    FocusableGlass(onClick = {
        KeyboardSettings.toggleLayout(l.id)
        ThorKeyboardService.instance?.kb?.setLayouts(KeyboardSettings.layoutIds, KeyboardSettings.currentId)
    }, modifier = modifier, radius = Radii.Row) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                tint = if (checked) g.accent else g.textTertiary, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(l.name, color = g.textPrimary, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                // 1.5.1: the first keys only; the "new" tag of ja, zh and ko came off (H28 a: until 1.5 stable)
                Text(l.rows[0].take(6).joinToString("").uppercase(l.locale),
                    color = g.textTertiary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

package app.wayfinder

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.focusGroup
import app.wayfinder.ui.focusId
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.TouchApp
import app.wayfinder.ui.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.wayfinder.deck.CustomKey
import app.wayfinder.deck.DeckSettings
import app.wayfinder.deck.DeckShown
import app.wayfinder.deck.PointerSpeed
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.glassSurface
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.SectionHeader
import app.wayfinder.ui.helpScope

/**
 * "My pad" editor (Hub → Keyboard): the user's own input-deck buttons. Each one either
 * types a text snippet or presses a key combo written the natural way ("Ctrl+S", "F5",
 * "Alt+Enter"). Lives in the Hub because typing needs a focusable window — the deck
 * itself never takes focus from the game.
 * 1.5.1 (GitHub #168): the keys can also be PRESSED, on a keyboard or on Keyboard & mouse (its F-keys arrive here as
 * keyboard keys): the field takes the keys [KeyCapture] names and writes them as [keyPressText] (F4 types nothing, so
 * typing "F4" was the only way). Typing the names still works.
 */
@Composable
fun ColumnScope.DeckEditorSection() {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    DeckSettings.init(ctx)

    // dev build 16 (theme F): its combo as the controller in hand says it. 1.5-beta3 (F10): a fold named after it (not "More
    // options": build 18's FTU-16 took it out of one because that name hid it), its combo first on the row
    val combo = Say.combo(ThorAction.KEYBOARD, app.wayfinder.ui.currentLook())?.let { "$it in any game" }
    MoreOptions(combo, title = NavCards.KB_DECK.title, id = NavCards.KB_DECK.id, cards = listOf(NavCards.KB_PADS, NavCards.KB_SHOWN, NavCards.KB_SPEED, NavCards.KB_EDGE, NavCards.KB_MYPAD)) {
    SettingCard(
        NavCards.KB_PADS,
        if (DeckSettings.autoPick) "RetroArch gets the emulator keys, video apps the video pad, streaming apps the trackpad. Your own choice in an app is remembered."
        else "Always opens on the last pad you used",
        checked = DeckSettings.autoPick, onChecked = { DeckSettings.setAutoPickOn(it) },
    )
    // 1.5-beta3 (F14, GitHub #65): which pads and trackpad modes the deck shows (all by default; one of each always stays)
    PadsShownCard()
    // b18h (GitHub #49 "a tad too sensitive", #99): the trackpad's Pointer speed, Mouse and Touch — 5 = the speed it always
    // had; the deck has the same stepper beside its pad. Not Direct (the pad is the game's screen, 1:1)
    // 1.5-beta4 (item 8): Mouse mode's stick moves at it too (MouseMode.remap)
    SettingCard(NavCards.KB_SPEED, "How far the pointer goes for a finger on the trackpad, in Mouse and Touch, and in Mouse mode") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            app.wayfinder.ui.Stepper(Say.POINTER_SCALE, "${DeckSettings.pointerSpeed}",
                { DeckSettings.choosePointerSpeed(PointerSpeed.step(DeckSettings.pointerSpeed, faster = false)) },
                { DeckSettings.choosePointerSpeed(PointerSpeed.step(DeckSettings.pointerSpeed, faster = true)) })
            // 1.5.1 (panel): GitHub #166, where the deck's plus and minus sit: on the right (default), on the left, or off
            val side = DeckSettings.speedSide
            app.wayfinder.ui.FieldLabel("Plus and minus buttons")
            GlassSegmentedControl(listOf("On the right", "On the left", "Off"), side.ordinal, Modifier.fillMaxWidth()) {
                DeckSettings.chooseSpeedSide(PointerSpeed.Side.values()[it])
            }
            if (side == PointerSpeed.Side.OFF) app.wayfinder.ui.Caption("Off: the speed changes only here.")
        }
    }
    // 1.5.1 (disc): GitHub D164, a one-finger scroll strip along the trackpad's right edge (Mouse only, off by default)
    SettingCard(NavCards.KB_EDGE,
        if (DeckSettings.edgeScroll) "On: in Mouse, drag a finger up or down along the trackpad's right edge to scroll, like a mouse wheel"
        else "Off: two fingers scroll",
        checked = DeckSettings.edgeScroll, onChecked = { DeckSettings.setEdgeScrollOn(it) })

    SectionHeader("Your own buttons · My pad", help = NavCards.KB_MYPAD.id)
    GlassPanel(Modifier.fillMaxWidth().helpScope(NavCards.KB_MYPAD.id).focusId(id = NavCards.KB_MYPAD.id).focusGroup(), radius = app.wayfinder.ui.Radii.Card) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Buttons you make for Keyboard & mouse: each one types a text you save, or presses a key " +
                "combo a PC game or app needs: Ctrl+Z, F5 quick save, Alt+Enter…",
                color = g.textSecondary, style = MaterialTheme.typography.bodyMedium)
            // F14: hidden from the deck, My pad is still made and kept here
            if (!app.wayfinder.deck.DeckShown.shows(app.wayfinder.deck.PAD_CUSTOM, DeckSettings.hiddenPads))
                app.wayfinder.ui.Caption("My pad is hidden on Keyboard & mouse. Show it again in Which pads show.")
            if (DeckSettings.custom.isEmpty()) {
                app.wayfinder.ui.Caption("Nothing yet. Start from an example:")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // (Ctrl = META_CTRL_ON | META_CTRL_LEFT_ON; Alt = META_ALT_ON | META_ALT_LEFT_ON.)
                    for (ex in listOf(CustomKey("Undo", code = android.view.KeyEvent.KEYCODE_Z, meta = 0x3000),
                        CustomKey("Quick save", code = android.view.KeyEvent.KEYCODE_F5),
                        CustomKey("Full screen", code = android.view.KeyEvent.KEYCODE_ENTER, meta = 0x12),
                        CustomKey("gg", text = "gg"))) {
                        app.wayfinder.ui.GlassButton("+ ${ex.label}", { DeckSettings.setCustomKeys(DeckSettings.custom + ex) },
                            kind = app.wayfinder.ui.ButtonKind.PRIMARY, size = app.wayfinder.ui.ButtonSize.COMPACT)
                    }
                }
            }
            for ((i, k) in DeckSettings.custom.withIndex()) CustomKeyRow(k) {
                DeckSettings.setCustomKeys(DeckSettings.custom.filterIndexed { j, _ -> j != i })
            }
            AddCustomKey { DeckSettings.setCustomKeys(DeckSettings.custom + it) }
        }
    }
    }
}

/** 1.5-beta3 (F14, GitHub #65): Keyboard › Keyboard & mouse for games › Which pads show. A tile per pad (in the tabs'
 *  order) and per trackpad mode: A (or a tap) hides it or shows it again. Hidden ones stay listed here, one press away; the
 *  last pad (mode) shown can't be hidden, and the card says so. Nothing hidden = today's deck. */
@Composable
private fun PadsShownCard() {
    val hidden = DeckSettings.hiddenPads
    val modesHidden = DeckSettings.hiddenModes
    val shown = DeckShown.shownPads(hidden)
    val names = (app.wayfinder.deck.BUILT_IN_PADS + DeckSettings.customPad()).associate { it.id to it.name }
    var note by remember { mutableStateOf<String?>(null) }
    SettingCard(NavCards.KB_SHOWN,
        short = if (shown.size == DeckShown.PADS.size) "All pads show. Press one to hide its tab on Keyboard & mouse."
            else "${shown.size} of ${DeckShown.PADS.size} pads show. Press a hidden one to show it again.",
        more = "A hidden pad leaves the tabs, and switching pads skips it. Its apps open on a shown pad.") {
        // 1.5-beta3 (D3): as many tiles a row as fit their names (4 on the top screen, 2 on the bottom: 4 cut them to "Nu…")
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = shownTileColumns(maxWidth.value)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in DeckShown.PADS.chunked(cols)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SHOWN_TILE_GAP_DP.dp)) {
            for (id in row) ShownTile(names[id] ?: id, app.wayfinder.deck.padIcon(id), id in shown, Modifier.weight(1f)) {
                note = if (DeckSettings.togglePadShown(id)) null else "At least one pad stays shown."
            }
            repeat(cols - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
        }
        app.wayfinder.ui.FieldLabel("Trackpad modes")
        for (row in DeckShown.Mode.values().toList().chunked(cols)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SHOWN_TILE_GAP_DP.dp)) {
            for (m in row) ShownTile(m.word, modeIcon(m), m in DeckShown.shownModes(modesHidden), Modifier.weight(1f)) {
                note = if (DeckSettings.toggleModeShown(m)) null else "At least one trackpad mode stays shown."
            }
            repeat(cols - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
        }
        }
        }
        app.wayfinder.ui.Caption(note ?: if (DeckShown.oneMode(modesHidden)) "The trackpad stays in its one mode."
            else "The mode button on the trackpad steps through the shown modes.")
    }
}

/** 1.5-beta3 (D3): a "Which pads show" tile's narrowest width (dp): its icon, a name like "Emulator" in full, its check. */
internal const val SHOWN_TILE_MIN_DP = 156
internal const val SHOWN_TILE_GAP_DP = 8
internal const val SHOWN_TILE_MAX_COLUMNS = 4

/** How many "Which pads show" tiles a row of [widthDp] holds: at most [SHOWN_TILE_MAX_COLUMNS], at least 1. */
internal fun shownTileColumns(widthDp: Float): Int =
    ((widthDp + SHOWN_TILE_GAP_DP) / (SHOWN_TILE_MIN_DP + SHOWN_TILE_GAP_DP)).toInt().coerceIn(1, SHOWN_TILE_MAX_COLUMNS)

/** The mode's icon, as the deck's mode button draws it. */
private fun modeIcon(m: DeckShown.Mode): androidx.compose.ui.graphics.vector.ImageVector = when (m) {
    DeckShown.Mode.MOUSE -> Icons.Rounded.Mouse
    DeckShown.Mode.TOUCH -> Icons.Rounded.TouchApp
    DeckShown.Mode.DIRECT -> Icons.Rounded.Swipe
}

/** A pad's (a mode's) tile: its icon and name, a check while it shows. One focus look (FocusableGlass); TalkBack hears its
 *  name and "shown" / "hidden", a switch. */
@Composable
private fun ShownTile(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, modifier: Modifier,
                      onClick: () -> Unit) {
    val g = LocalGlass.current
    app.wayfinder.ui.FocusableGlass(onClick = onClick, modifier = modifier.semantics(mergeDescendants = true) {
            stateDescription = app.wayfinder.ui.tr(if (on) "shown" else "hidden"); role = Role.Switch },
        radius = app.wayfinder.ui.Radii.Row, role = app.wayfinder.ui.FocusRole.SWITCH) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = if (on) g.accent else g.textTertiary, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = if (on) g.textPrimary else g.textSecondary, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(if (on) "Shown" else "Hidden", color = g.textTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                tint = if (on) g.accent else g.textTertiary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun CustomKeyRow(k: CustomKey, onDelete: () -> Unit) {
    val g = LocalGlass.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(k.label, color = g.textPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(if (k.text != null) "Types: ${k.text}" else "Presses: ${comboLabel(k.code, k.meta)}",
                color = g.textTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        // dev build 17 (WP8): deletes a key the user made — two presses
        // review WP8-3: the confirmation is this key's (a plain loop: one deleted, the next takes its place — not armed)
        app.wayfinder.ui.ConfirmButton("", "Press again to delete", onDelete, size = app.wayfinder.ui.ButtonSize.COMPACT,
            icon = Icons.Rounded.Delete, iconDescription = "Delete", state = app.wayfinder.ui.rememberConfirmState(k))
    }
}

@Composable
private fun AddCustomKey(onAdd: (CustomKey) -> Unit) {
    val g = LocalGlass.current
    var kind by remember { mutableIntStateOf(0) }   // 0 = text, 1 = keys
    var label by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // 1.5.1 (GitHub #168): "Presses keys" takes a pressed key (F4, Ctrl+S); its repeats and its release are ours too
    val held = remember { intArrayOf(0) }
    val pressKeys: ((androidx.compose.ui.input.key.KeyEvent, Boolean) -> Boolean)? = if (kind == 1) { e, editing ->
        val n = e.nativeKeyEvent
        if (n.action == KeyEvent.ACTION_DOWN && n.repeatCount == 0 && KeyCapture.takes(n.keyCode, n.metaState, editing, fromPad(n))) {
            value = keyPressText(n.keyCode, n.metaState)!!; error = null; held[0] = n.keyCode; true
        } else if (held[0] != 0 && n.keyCode == held[0]) {
            if (n.action == KeyEvent.ACTION_UP) held[0] = 0; true
        } else false
    } else null
    GlassSegmentedControl(listOf("Types text", "Presses keys"), kind, Modifier.fillMaxWidth()) { kind = it; error = null }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        EditField("Button name", label, Modifier.weight(1f)) { label = it }
        EditField(if (kind == 0) "Text to type" else "Press or type keys: Ctrl+S, F5", value, Modifier.weight(2f), pressKeys) { value = it }
        app.wayfinder.ui.GlassButton("Add", {
            val name = label.trim().ifEmpty { value.trim().take(12) }
            if (value.isBlank()) { error = "Type what the button should do"; return@GlassButton }
            val key = if (kind == 0) CustomKey(name, text = value) else parseCombo(value)?.let { (code, meta) ->
                CustomKey(name, code = code, meta = meta)
            }
            if (key == null) { error = "Didn't recognise “$value”: press the keys, or type Ctrl+S, Alt+Enter, F5, Esc"; return@GlassButton }
            onAdd(key); label = ""; value = ""; error = null
        }, icon = Icons.Rounded.Add)
    }
    if (kind == 1) app.wayfinder.ui.Caption("Press the keys on a keyboard or on Keyboard & mouse, or type their names.")
    error?.let { Text(it, color = g.danger, style = MaterialTheme.typography.bodySmall) }
}

/** A text field the controller can reach: the D-pad passes over it, A starts typing (QA2 — it was an EditText the
 *  D-pad skipped). */
@Composable
private fun EditField(hint: String, value: String, modifier: Modifier,
                      onKeyPress: ((androidx.compose.ui.input.key.KeyEvent, Boolean) -> Boolean)? = null, onChange: (String) -> Unit) {
    val g = LocalGlass.current
    app.wayfinder.ui.ControllerTextField(value, onChange, modifier, onKeyPress = onKeyPress,
        textStyle = androidx.compose.ui.text.TextStyle(color = g.textPrimary, fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp)),
        placeholder = hint, surface = Modifier.glassSurface(g, androidx.compose.foundation.shape.RoundedCornerShape(app.wayfinder.ui.Radii.Control), raised = false),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp))
}

private val MOD_WORDS = mapOf(
    "ctrl" to (KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON), "control" to (KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON),
    "alt" to (KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON),
    "shift" to (KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON),
    "win" to (KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON), "meta" to (KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON),
    "cmd" to (KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON),
)

private val KEY_WORDS = mapOf(
    "esc" to KeyEvent.KEYCODE_ESCAPE, "escape" to KeyEvent.KEYCODE_ESCAPE, "enter" to KeyEvent.KEYCODE_ENTER,
    "return" to KeyEvent.KEYCODE_ENTER, "tab" to KeyEvent.KEYCODE_TAB, "space" to KeyEvent.KEYCODE_SPACE,
    "backspace" to KeyEvent.KEYCODE_DEL, "del" to KeyEvent.KEYCODE_FORWARD_DEL, "delete" to KeyEvent.KEYCODE_FORWARD_DEL,
    "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN, "left" to KeyEvent.KEYCODE_DPAD_LEFT,
    "right" to KeyEvent.KEYCODE_DPAD_RIGHT, "home" to KeyEvent.KEYCODE_MOVE_HOME, "end" to KeyEvent.KEYCODE_MOVE_END,
    "pgup" to KeyEvent.KEYCODE_PAGE_UP, "pageup" to KeyEvent.KEYCODE_PAGE_UP, "pgdn" to KeyEvent.KEYCODE_PAGE_DOWN,
    "pagedown" to KeyEvent.KEYCODE_PAGE_DOWN, "ins" to KeyEvent.KEYCODE_INSERT, "insert" to KeyEvent.KEYCODE_INSERT,
    "-" to KeyEvent.KEYCODE_MINUS, "=" to KeyEvent.KEYCODE_EQUALS, "[" to KeyEvent.KEYCODE_LEFT_BRACKET,
    "]" to KeyEvent.KEYCODE_RIGHT_BRACKET, ";" to KeyEvent.KEYCODE_SEMICOLON, "'" to KeyEvent.KEYCODE_APOSTROPHE,
    "," to KeyEvent.KEYCODE_COMMA, "." to KeyEvent.KEYCODE_PERIOD, "/" to KeyEvent.KEYCODE_SLASH, "`" to KeyEvent.KEYCODE_GRAVE,
)

/** "Ctrl+Shift+S" → (KEYCODE_S, ctrl|shift). Null if the key isn't recognised. */
fun parseCombo(s: String): Pair<Int, Int>? {
    val parts = s.trim().split('+').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return null
    var meta = 0
    for (p in parts.dropLast(1)) meta = meta or (MOD_WORDS[p.lowercase()] ?: return null)
    val key = parts.last().lowercase()
    val code = KEY_WORDS[key]
        ?: Regex("f([1-9]|1[0-2])").matchEntire(key)?.let { KeyEvent.KEYCODE_F1 + it.groupValues[1].toInt() - 1 }
        // 1.5.1: A-Z and 0-9 counted from KEYCODE_A / KEYCODE_0 (both runs are in order); was keyCodeFromString
        ?: key.singleOrNull()?.let { c -> when (c) {
            in 'a'..'z' -> KeyEvent.KEYCODE_A + (c - 'a')
            in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0')
            else -> null
        } }
    return if (code == null || code == KeyEvent.KEYCODE_UNKNOWN) null else code to meta
}

/** A controller's key, never a keyboard's (its A, its D-pad): those still move and press in the page. */
private fun fromPad(e: KeyEvent) = e.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD) ||
    e.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK) || e.isFromSource(android.view.InputDevice.SOURCE_DPAD) ||
    KeyEvent.isGamepadButton(e.keyCode)

/** 1.5.1 (GitHub #168): each named key's one written name (the inverse of [KEY_WORDS], read back by [parseCombo]). */
private val KEY_NAMES = mapOf(
    KeyEvent.KEYCODE_ESCAPE to "Esc", KeyEvent.KEYCODE_ENTER to "Enter", KeyEvent.KEYCODE_TAB to "Tab",
    KeyEvent.KEYCODE_SPACE to "Space", KeyEvent.KEYCODE_DEL to "Backspace", KeyEvent.KEYCODE_FORWARD_DEL to "Delete",
    KeyEvent.KEYCODE_DPAD_UP to "Up", KeyEvent.KEYCODE_DPAD_DOWN to "Down", KeyEvent.KEYCODE_DPAD_LEFT to "Left",
    KeyEvent.KEYCODE_DPAD_RIGHT to "Right", KeyEvent.KEYCODE_MOVE_HOME to "Home", KeyEvent.KEYCODE_MOVE_END to "End",
    KeyEvent.KEYCODE_PAGE_UP to "PgUp", KeyEvent.KEYCODE_PAGE_DOWN to "PgDn", KeyEvent.KEYCODE_INSERT to "Insert",
    KeyEvent.KEYCODE_MINUS to "-", KeyEvent.KEYCODE_EQUALS to "=", KeyEvent.KEYCODE_LEFT_BRACKET to "[",
    KeyEvent.KEYCODE_RIGHT_BRACKET to "]", KeyEvent.KEYCODE_SEMICOLON to ";", KeyEvent.KEYCODE_APOSTROPHE to "'",
    KeyEvent.KEYCODE_COMMA to ",", KeyEvent.KEYCODE_PERIOD to ".", KeyEvent.KEYCODE_SLASH to "/", KeyEvent.KEYCODE_GRAVE to "`",
)

/** 1.5.1 (GitHub #168): a pressed key's own name (F4, A, 7, Esc...), or null (a modifier alone, a controller's, numpad, media). */
private fun keyName(code: Int): String? = KEY_NAMES[code] ?: when (code) {
    in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F${code - KeyEvent.KEYCODE_F1 + 1}"
    in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (code - KeyEvent.KEYCODE_A)).toString()
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0' + (code - KeyEvent.KEYCODE_0)).toString()
    else -> null
}

/** 1.5.1 (GitHub #168): a pressed key written the way [parseCombo] reads it: modifiers first (Ctrl, Alt, Shift, Win),
 *  then the key ("Alt+F4"). Null for a key with no name here: a modifier alone (we wait for the real key), a controller's
 *  button, the numpad, media keys. */
fun keyPressText(code: Int, meta: Int): String? {
    val key = keyName(code) ?: return null
    return buildList {
        if (meta and KeyEvent.META_CTRL_ON != 0) add("Ctrl")
        if (meta and KeyEvent.META_ALT_ON != 0) add("Alt")
        if (meta and KeyEvent.META_SHIFT_ON != 0) add("Shift")
        if (meta and KeyEvent.META_META_ON != 0) add("Win")
        add(key)
    }.joinToString("+")
}

/** 1.5.1 (GitHub #168): which pressed keys the "Presses keys" field takes as the binding. A key that has no other use
 *  there: F1-F12 and anything with Ctrl, Alt or Win, any time; while typing also Esc, Tab, Insert, Delete, Home, End,
 *  PgUp, PgDn and the arrows (they would only move the cursor). Never letters, digits, punctuation, Space, Enter or
 *  Backspace: typing the name still works, and Enter still starts and ends the typing. Not typing, Esc and the arrows
 *  stay Back and the page's moves (a keyboard is never trapped). A controller's keys never. */
internal object KeyCapture {
    private val WHILE_TYPING = setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_INSERT,
        KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP,
        KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT)

    fun takes(code: Int, meta: Int, editing: Boolean, fromPad: Boolean): Boolean {
        if (fromPad || keyPressText(code, meta) == null) return false
        if (code in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12) return true
        if (meta and (KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON or KeyEvent.META_META_ON) != 0) return true
        return editing && code in WHILE_TYPING
    }
}

fun comboLabel(code: Int, meta: Int): String = buildList {
    if (meta and KeyEvent.META_CTRL_ON != 0) add("Ctrl")
    if (meta and KeyEvent.META_ALT_ON != 0) add("Alt")
    if (meta and KeyEvent.META_SHIFT_ON != 0) add("Shift")
    if (meta and KeyEvent.META_META_ON != 0) add("Win")
    add(KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").lowercase().replaceFirstChar { it.uppercase() })
}.joinToString("+")

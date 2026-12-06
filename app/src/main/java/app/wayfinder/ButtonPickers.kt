package app.wayfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.Caption
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlassOption
import app.wayfinder.ui.WordSense
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.GlassSwitchRow
import app.wayfinder.ui.GlyphText
import app.wayfinder.ui.KeyHint
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.LocalPadLook
import app.wayfinder.ui.Radii
import app.wayfinder.ui.scrollFade

/*
 * 1.5-beta3 step G, phase 2: the button panel's own choices. The Key and
 * Macro pickers are the old tabs as they were (RemapScreen.kt's KeyboardTab and MacroTab), the Action picker its grouped
 * list (RemapScreen.kt's ActionPicker): only the pages around them changed. Every choice writes what the old tabs wrote.
 */

/** "Press the new button" (the panel's first row) and the Button picker's "Press it": the next press is what the button
 *  becomes (the page's capture: Home cancels, the Thor's Back gives Android Back, 8 s). The words while it listens are in
 *  the hand's names. */
@Composable
internal fun ListenRow(text: String, src: ThorButton, look: PadLook, listening: Boolean, modifier: Modifier = Modifier,
                       focus: FocusRequester? = null, onListen: () -> Unit) {
    val g = LocalGlass.current
    FocusableGlass(onClick = onListen, radius = Radii.Row, modifier = modifier, focusRequester = focus) {
        Row(Modifier.fillMaxWidth().then(if (listening) Modifier.background(g.accent, RoundedCornerShape(Radii.Row)) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            if (listening) CompositionLocalProvider(LocalPadLook provides ButtonNames.handLook) {
                GlyphText("Listening: press the button ${src.label(look)} should become  ·  ${Say.key(ThorButton.HOME)} cancels",
                    color = g.onAccent, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            } else {
                KeyHint(ThorButton.A)
                Text(text, color = g.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** W2a (study G4): another button. The tab's controller laid flat as badges where it has them ([ButtonPanelRules.BADGE_ROWS]),
 *  in its names and Button colours; Android Back and Nothing under them. "Several at once" keeps its rule (up to 4, pressed
 *  together); the button's own badge is "(default)" to TalkBack. The focus starts on the current one. */
@Composable
internal fun BadgePicker(src: ThorButton, cur: RemapTarget?, look: PadLook, listening: Boolean, first: FocusRequester,
                         onListen: () -> Unit, setTarget: (RemapTarget?) -> Unit, guide: Boolean = false) {
    val rest = if (listening) Modifier.alpha(.35f) else Modifier
    // several at once (Select + Start): the badges then toggle buttons in and out
    var multi by remember(src) { mutableStateOf(cur is RemapTarget.Buttons) }
    val list = (cur as? RemapTarget.Buttons)?.bs ?: listOf((cur as? RemapTarget.Button)?.b ?: src)
    fun pick(b: ThorButton) {
        if (!multi) { setTarget(RemapTarget.Button(b)); return }
        val n = if (b in list) list - b else (list + b).take(4)
        setTarget(when (n.size) { 0 -> RemapTarget.None; 1 -> RemapTarget.Button(n[0]); else -> RemapTarget.Buttons(n) })
    }
    fun isOn(b: ThorButton) = if (multi) b in list && cur != RemapTarget.None else (cur as? RemapTarget.Button)?.b == b || (cur == null && b == src)
    val back = (cur as? RemapTarget.Action)?.a == ThorAction.BACK
    // the focus starts on the current choice (the first one on), else on "Press it"
    val firstOn = ButtonPanelRules.BADGE_ROWS.flatten().map { it.first }.firstOrNull { isOn(it) }
    val onAny = firstOn != null || back || cur == RemapTarget.None || cur == RemapTarget.Guide
    val scroll = rememberScrollState()
    Column(Modifier.scrollFade(top = scroll.canScrollBackward, bottom = scroll.canScrollForward).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ListenRow("Press it", src, look, listening, Modifier.weight(1f), if (onAny) null else first, onListen)
            // while it listens its words need the row (the switch comes back after)
            if (!listening) GlassSwitchRow("Several at once", multi, { on ->
                multi = on
                if (!on && cur is RemapTarget.Buttons) setTarget(RemapTarget.Button(cur.bs.first()))
            }, Modifier.width(196.dp), compact = true)
        }
        if (multi) Caption("Pick up to 4: pressed together.", rest)
        Column(rest, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in ButtonPanelRules.BADGE_ROWS) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((b, span) in ButtonPanelRules.badgeSlots(row)) {
                    if (b == null) Spacer(Modifier.weight(span.toFloat()))
                    // 1.5-beta4 (D#128 P4): TalkBack says the button's name as printed ("Options", "LB")
                    else WordSense(L10n.NAME) { GlassOption(if (b == src) "${b.label(look)} (default)" else b.label(look), isOn(b), { pick(b) },
                        Modifier.weight(span.toFloat()), tight = true, focusRequester = if (b == firstOn) first else null,
                        picture = { BadgePicture(b, look, isOn(b)) }, showText = false) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                GlassOption("Android Back", back, { setTarget(RemapTarget.Action(ThorAction.BACK)) }, Modifier.weight(3f), tight = true,
                    focusRequester = if (firstOn == null && back) first else null)
                // 1.5-beta4 (H12 a): the Guide button (Xbox / PS), held as long as this button is: its press only, never A or B
                if (guide || cur == RemapTarget.Guide) GlassOption("Guide (Xbox / PS)", cur == RemapTarget.Guide, { setTarget(RemapTarget.Guide) },
                    Modifier.weight(3f), tight = true, focusRequester = if (firstOn == null && cur == RemapTarget.Guide) first else null)
                else Spacer(Modifier.weight(3f))
                GlassOption("Nothing", cur == RemapTarget.None, { setTarget(RemapTarget.None) }, Modifier.weight(3f), tight = true,
                    focusRequester = if (firstOn == null && cur == RemapTarget.None) first else null)
            }
            if (cur == RemapTarget.Guide) Caption("A game that ignores it gets Home.")
        }
    }
}

/** W2c: a mouse button or the wheel, each a mouse with that part lit, in a mouse's order (Left, Middle, Right; the wheel). */
@Composable
internal fun MousePicker(cur: RemapTarget?, first: FocusRequester, setTarget: (RemapTarget?) -> Unit) {
    val order = ButtonPanelRules.MOUSE_ORDER
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassSegmentedControl(order.map { RemapTarget.MOUSE_NAMES[it] }, order.indexOf((cur as? RemapTarget.Mouse)?.b ?: -1),
            Modifier.fillMaxWidth(), collapse = false, columns = 3, focusRequester = first,
            pictures = picturesOf(order.size) { i, s -> MousePicture(ButtonPanelRules.mousePart(order[i]), s) }) {
            setTarget(RemapTarget.Mouse(order[it]))
        }
        Caption("For PC games (GameNative) and apps with a cursor.")
    }
}

/** W2d (GitHub D#116): a finger on the game's screen, for games without controller support. The small copy of the screen
 *  shows the spot; one touch on the game's own screen sets it (TouchTaps' see-through layer, as before). 1.5-beta3 step G
 *  (phase 6, open question 6, mockup 7b): or with the stick, behind its own switch ([StickPickRules.ON]): a crosshair on the
 *  game's screen, the stick moves it, A sets, B cancels ([stickUp] while it is up; [onStick] tells the page, whose capture
 *  takes A and B meanwhile). The tap way is unchanged. */
@Composable
internal fun TouchPicker(cur: RemapTarget?, first: FocusRequester, setTarget: (RemapTarget?) -> Unit, stickUp: Boolean = false,
                         onStick: (Boolean) -> Unit = {}) {
    val touch = cur as? RemapTarget.Touch
    val pageScreen = androidx.compose.ui.platform.LocalView.current.display?.displayId ?: 0
    // neither way's layer outlives its picker (B back to the panel, L1 / R1 to another kind, a touch switching the panel, the
    // popup closed): nothing set. Step G review fix: pageGone, not only the crosshair (stickGone): the tap way's layer stayed
    // up to 20 s and the next tap on the game set this button to Touch after the user had left the picker (D-7's class)
    DisposableEffect(Unit) { onDispose { TouchTaps.pageGone() } }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TouchScreenPicture(touch?.let { ButtonPanelRules.spot(it) })
        GlassButton(if (touch == null) "Pick it with a touch" else "Pick it again with a touch", onClick = {
            TouchTaps.pick(ForegroundAppService.gameScreen(pageScreen)) { x, y -> setTarget(RemapTarget.Touch(x, y)) }
        }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.TouchApp, focusRequester = first)
        if (StickPickRules.ON) {
            val set = Say.menu(ThorButton.A); val back = Say.menu(ThorButton.B)
            GlassButton(StickPickRules.row(set), onClick = {
                onStick(true)
                TouchTaps.pickWithStick(ForegroundAppService.gameScreen(pageScreen), StickPickRules.start(touch), set, back,
                    done = { x, y -> setTarget(RemapTarget.Touch(x, y)) }) { onStick(false) }
            }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.GpsFixed)
            if (stickUp) Caption(StickPickRules.pageLine(set, back))
        }
        Caption("One touch at a time: a second touch button lifts the first.")
    }
}

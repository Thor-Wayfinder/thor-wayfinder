package app.wayfinder.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.wayfinder.HelpText
import app.wayfinder.ThorButton

/*
 * 1.5-beta3 step H0: the "?" of a card, a row or a section, and the help
 * button that opens the same sheet from the controller. Nothing opens by itself (rule 4) and the "?" is never a focus stop
 * (rule 5): touch taps it; the controller presses the help button (the menu's Y job, its badge drawn in the "?"'s place while
 * the controller drives and the card has the focus) on any control of the card. One rule for the key: the focused control's
 * own entry first (an inset row: its section), else the nearest card or section around it ([helpKey] bubbles); a control
 * that uses the button itself takes it first (the Quick panel page's grids), and a text field being typed in never gives it
 * up ([TypingNow]). Only on the Hub's pages ([LocalHelpHost], D-11): Test it and the setup wizard keep it. 1.5-beta3 b3zb
 * (D-11 amended): Game controls too, over a game included (its page's own fallback: app.wayfinder.GameKeys.sheets).
 */

/** What a "?" or the help button asks: entry [id] (an INSET: its card's sheet, scrolled to it), the [title] drawn on the card
 *  (a title with a name in it: "What PS does"), the card's own [words] (a placeholder's sheet shows them until step H1), how
 *  it was opened ([byTouch]) and the control to give the focus back to (null = the one focused when it opened). 1.5-beta3
 *  step H1: [look], the names the card speaks ([LocalPadLook] where it is drawn: a controller's page speaks that
 *  controller's), so its sheet speaks them too (null: the window's). H0 review: [entry], the page's [EntryFocus] (a "See
 *  also" link to a card on the same page focuses it there). */
class HelpAsk(val id: String, val title: String?, val words: String?, val byTouch: Boolean, val returnTo: FocusRequester?,
              val entry: EntryFocus? = null, val look: app.wayfinder.PadLook? = null)

/** The Hub window's open sheet (HelpSheet.kt draws it). [close] with handOff (a "See also" link): the link moves the focus,
 *  so the sheet gives none back and the page may bring the card it lands on into view ([handedOff], H0 review). */
class HelpHost {
    var open by mutableStateOf<HelpAsk?>(null)
        private set
    var handedOff = false
        private set
    fun show(ask: HelpAsk) { HelpQuiet.mark(); handedOff = false; open = ask }
    fun close(handOff: Boolean = false) { if (!handOff) HelpQuiet.mark(); handedOff = handOff; open = null }
    /** 1.5-beta3 b3y (T03, HUB-275): a jump within the page (a "See also" link or a Help Fix row to a card on the same page)
     *  armed it with the card the user came from: B goes back there once ([HelpSheets]' layer), then it is gone. A new host
     *  per page, so it never outlives its page. */
    var jumpBack by mutableStateOf<JumpBack?>(null)
}

/** b3y (T03): where B goes back to after a jump within the page: [id] in [entry] (a card or row id), else [requester] (the
 *  control the sheet was opened from). b3z (T03 again): [requester] first when there is one (the very control the user was
 *  on), then [id]. */
class JumpBack(val entry: EntryFocus?, val id: String?, val requester: FocusRequester?)

/** b3y (T03): pure (B3yPassTest). The card a same-page jump comes back to: [from] (the card or row the user was on), never
 *  the jump's own target [to] (nothing to come back to then), never none. */
internal object JumpBackRules {
    fun from(from: String?, to: String): String? = from?.takeIf { it.isNotBlank() && it != to }
    /** b3z (T03, HUB-275 on b3y): the id that finds the control a sheet was opened from, on its page: its card's id ([cardId],
     *  a NavCard sheet), else the key every control carrying sheet [askId] registers ([HelpFocus.key], [helpKey]). A help-only
     *  sheet ("thor:face": the Thor's Face buttons) had no id, so its "See also" jump had nothing to come back to (the first B
     *  did nothing) and Back from another page landed on that page's first control. */
    fun source(cardId: String?, askId: String): String = cardId ?: HelpFocus.key(askId)
    /** b3z review (T03): where Back from another page comes back to: a NavCard sheet's card ([cardId], as [source]); a
     *  help-only sheet's opener by its own id ([ownId], the control the sheet was opened from: "+ An app pair", not the
     *  first control that shares the sheet's key), else the sheet's key. */
    fun back(cardId: String?, ownId: String?, askId: String): String =
        cardId ?: ownId?.takeIf { it.isNotBlank() && !it.startsWith(HelpFocus.PREFIX) } ?: HelpFocus.key(askId)
}

/** The sheets of the page being drawn: provided on the Hub's pages only (D-11). None = no "?" and no help button. */
val LocalHelpHost = staticCompositionLocalOf<HelpHost?> { null }

/** While a sheet opens and closes, the focus going to it and coming back brings nothing into view: the page doesn't move. */
object HelpQuiet {
    @Volatile private var until = 0L
    fun mark() { until = android.os.SystemClock.uptimeMillis() + QUIET_MS }
    fun now(): Boolean = android.os.SystemClock.uptimeMillis() < until
    private const val QUIET_MS = 800L
}

/** Debug builds (`--es help <id>`): the sheet to open as soon as its card, row or section is drawn.
 *  H0 review: the "?" alone (a section drawn only as a header) opens it too ([OpenWhenDrawn]: the key's or the mark's,
 *  whichever is drawn first). */
object HelpDebug {
    var pending by mutableStateOf<String?>(null)   // Compose state: a page already drawn opens it too
    /** [open] once [id] is drawn while it is [pending] (two frames: the page's own entry focus first). */
    @Composable
    internal fun OpenWhenDrawn(id: String, open: () -> Unit) {
        if (pending == id) LaunchedEffect(id) {
            withFrameNanos { }; withFrameNanos { }
            if (pending == id) { pending = null; open() }
        }
    }
}

/** Text fields being typed in right now ([ControllerTextField]): the help button types there (a keyboard's own key), it
 *  never opens a sheet. */
object TypingNow { @Volatile var fields = 0 }

/** dfix4 (O-QGB1): a Search result found in a help-only sheet ("Restore from a file… · in its help") lands on the control
 *  that carries that sheet, as a card's result lands on its card. Every [helpKey] registers its control on its page under
 *  [key] of its help id, beside the control's own id (the Restore row is "restore", its sheet "help:restore"). Several
 *  controls carry one sheet (a section's rows): the first one holds the key ([focusIdFirst]). */
object HelpFocus {
    const val PREFIX = "help-key:"
    fun key(helpId: String): String = PREFIX + helpId
}

/** [id] opens a sheet here: the page has sheets and the registry has an entry. */
@Composable
fun helpOn(id: String?): Boolean = id != null && LocalHelpHost.current != null && HelpText.has(id)

/**
 * The help button on this control or group (a card, a list row, an inset row, a section: [helpScope]) opens entry [id]'s
 * sheet: pressed and released here (the press arms, the release opens). No entry, or no sheets on this page: nothing (the key
 * goes on). TalkBack gets a custom action "More about this".
 */
fun Modifier.helpKey(id: String?, title: String? = null, words: String? = null): Modifier = if (id == null) this else composed {
    val host = LocalHelpHost.current
    if (host == null || !HelpText.has(id)) return@composed this
    val armed = remember { booleanArrayOf(false) }
    val t by rememberUpdatedState(title)
    val w by rememberUpdatedState(words)
    val look = LocalPadLook.current
    val page = LocalEntryFocus.current
    val open = { host.show(HelpAsk(id, t, w, byTouch = false, returnTo = null, entry = page, look = look)) }
    // debug builds: `--es help <id>` opens it once it is drawn (two frames: the page's own entry focus first)
    HelpDebug.OpenWhenDrawn(id, open)
    // dfix4 (O-QGB1): a Search result found in this sheet lands here ([HelpFocus]); review: on the first control that carries it
    this.focusIdFirst(HelpFocus.key(id))
        .onFocusChanged { if (!it.hasFocus) armed[0] = false }
        .onKeyEvent { e ->
            if (e.key != Key.ButtonY || TypingNow.fields > 0) return@onKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> { if (e.nativeKeyEvent.repeatCount == 0) armed[0] = true; true }
                KeyEventType.KeyUp -> { val go = armed[0] && !e.nativeKeyEvent.isCanceled; armed[0] = false; if (go) open(); true }
                else -> false
            }
        }
        .semantics { customActions = listOf(CustomAccessibilityAction(tr("More about this")) { open(); true }) }
}

/** A section's help button ([helpKey] on the group of its controls): any control in it without an entry of its own. */
fun Modifier.helpScope(id: String?, title: String? = null): Modifier = helpKey(id, title)

/** The slot the "?" sits in: a sideways Joy-Con's help button is a word ("left button"), so while that hand drives every
 *  slot takes the wider size (constant: nothing re-wraps as the focus moves). H0 review: the hand's look, the one the badge
 *  ([KeyHint]) is drawn in, not the page's (the Thor's page, another controller's page). */
@Composable
private fun slotWidth(): androidx.compose.ui.unit.Dp = if (app.wayfinder.ButtonNames.handLook.sideways) WIDE_SLOT_DP.dp else MARK_DP.dp

/**
 * The "?" of entry [id] (touch: a tap opens its sheet; never focusable; a thin ring, no fill). While the controller drives and its card has the
 * focus ([focused]), the hand's help button in its place: the button that opens it. [returnId]: the card's focus id on the
 * page (a sheet opened by touch gives the focus back there, never to an older control further away).
 */
@Composable
fun HelpMark(id: String, title: String?, words: String?, focused: Boolean, returnId: String? = null, modifier: Modifier = Modifier) {
    val host = LocalHelpHost.current ?: return
    if (!HelpText.has(id)) return
    val g = LocalGlass.current
    val entry = LocalEntryFocus.current
    val t by rememberUpdatedState(title)
    val w by rememberUpdatedState(words)
    val look = LocalPadLook.current
    val tap = { host.show(HelpAsk(id, t, w, byTouch = true, returnTo = returnId?.let { entry?.ids?.get(it) }, entry = entry, look = look)) }
    // H0 review: the touch handler is made once (pointerInput(Unit)): it calls the latest tap, in the names in hand now
    val tapNow by rememberUpdatedState(tap)
    HelpDebug.OpenWhenDrawn(id, tap)
    val badge = focused && !InputMode.lastWasTouch
    Box(modifier.padding(start = 8.dp).width(slotWidth()).height(MARK_DP.dp)
        .pointerInput(Unit) { detectTapGestures { tapNow() } }
        .semantics {
            role = Role.Button
            contentDescription = tr("More about") + " " + tr(t ?: HelpText.entries[id]?.title.orEmpty())
            onClick { tapNow(); true }
        }, contentAlignment = Alignment.Center) {
        // b3y (T44, O-R3-1): the help button's badge as every face badge (Button colours: Y green under Thor rainbow, a pick
        // under Your own), in the hand's names as KeyHint was; it stayed the accent blue
        if (badge) ButtonGlyph(app.wayfinder.ButtonNames.menuPos(ThorButton.Y), KEYHINT_DP.dp, look = app.wayfinder.ButtonNames.handLook)
        // the minimal look (2026-11-25): a quiet ring, no fill and no glow; the ring in the tertiary text (3 : 1 in
        // Plain, 4.5 : 1 in High contrast), the "?" in the cards' secondary text (4.5 : 1, 7 : 1): it reads on a card over the
        // base in every look. Glass Dark over a bright aurora blob is weaker (ring about 2.3 : 1), as is card text: a device check
        else Box(Modifier.size(RING_DP.dp).border(RING_LINE_DP.dp, g.textTertiary, CircleShape), contentAlignment = Alignment.Center) {
            Text("?", color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** The "?"'s slot (dp): the help button's badge (22 dp) is drawn in the same slot, so nothing moves when it swaps in. Touch:
 *  Compose widens a pointer target this small to the 48 dp minimum touch size. */
private const val MARK_DP = 26
/** The "?" ring (dp), centred in its slot (the minimal look: was a 26 dp filled disc). */
private const val RING_DP = 20
/** b3y (T44): the help badge's size (dp), KeyHint's. */
private const val KEYHINT_DP = 22
/** The ring's line (dp). */
private const val RING_LINE_DP = 1
/** A sideways Joy-Con's slot (dp): its badge is a word. */
private const val WIDE_SLOT_DP = 96

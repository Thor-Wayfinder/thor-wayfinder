package app.wayfinder

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.GlassListRow
import app.wayfinder.ui.GlassSheet
import app.wayfinder.ui.GlyphText
import app.wayfinder.ui.HelpAsk
import app.wayfinder.ui.HelpHost
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.LocalHelpHost
import app.wayfinder.ui.ModalHeader
import app.wayfinder.ui.RowEnd
import app.wayfinder.ui.currentLook
import app.wayfinder.ui.scrollFade
import kotlinx.coroutines.launch

/*
 * 1.5-beta3 step H0 (HELP_SHEET_PLAN phase 0): the "?" sheet: a GlassSheet (scrim, B closes it, the D-pad stays in it, the
 * focus goes back to the control that opened it) with the card's title, its text (HelpText, in the hand's names) and its
 * INSET sections, and at most two "See also" links at the end. Bigger than a popup: 94 % of a narrow window (the bottom
 * screen), else 70 % up to 600 dp; at most 86 % of the window's height, the text scrolls. The controller: it opens on Close;
 * Up and Down scroll the text by 60 % of its height, the links take the focus only once the end shows (b3za: a sheet with a
 * link: Down from Close goes straight to the first one, brought into view; Up on Close still scrolls back); B, the help button
 * and Close close it. Built from ui/ pieces only, so Glass, Plain and High contrast reach it.
 * The minimal look (2026-11-25): more room, the sections and "See also" set apart by space
 * and one calm title style (no line, no box, no capitals), the links without their accent icon (the focus keeps the accent).
 */

/** The Hub's pages draw [content] with their sheets ([LocalHelpHost]) and the one open on top. [go]: a "See also" link opens
 *  its page (null: path text only). D-11: never on Test it or the tour (MainActivity / HubNavHost leave it out there); b3zb:
 *  Game controls over a game has its sheets too. Review fix (H0 review): one host per [page], so a sheet never outlives its page (a combo, a quick
 *  panel tile or a deep link that changes the page from outside the sheet closes it). */
@Composable
internal fun HelpSheets(page: String, go: ((String) -> Unit)?, content: @Composable () -> Unit) {
    val host = remember(page) { HelpHost() }
    // a "See also" link to a card on this page: the fold that holds it opens (MoreOptions), then nothing keeps asking
    val here = NavTarget.here
    LaunchedEffect(here) { if (here != null) { repeat(HERE_FRAMES) { withFrameNanos { } }; if (NavTarget.here == here) NavTarget.here = null } }
    CompositionLocalProvider(LocalHelpHost provides host) {
        content()
        // b3y (T03, HUB-275): after a jump within the page, B goes back to the card the user came from, once (a popup or
        // sheet opened since is newer or deeper, and closes first)
        val jb = host.jumpBack
        app.wayfinder.ui.BackLayer(enabled = jb != null, onBack = {
            host.jumpBack = null
            // b3z (T03 on b3y): the control the sheet was opened from first (the user's very place), else its id on the page;
            // the b3y order asked the id only, and a help-only sheet has none: that B did nothing
            val r = jb?.requester
            val id = jb?.id
            if ((r == null || !app.wayfinder.ui.tryFocus(r)) && id != null) jb?.entry?.request(id)
        })
        // b3zb (Game controls' Y): the sheet is the innermost Back layer, whatever the page has open under it (a Game controls
        // panel is a deeper layer than this host): B closes the sheet first, back to the panel, never the panel or the game
        // over a game no Hub page opens (K13): its "See also" are places, as text (HelpPages.linksOpen)
        val links = go.takeIf { HelpPages.linksOpen(page) }
        host.open?.let { CompositionLocalProvider(app.wayfinder.ui.LocalBackDepth provides HELP_BACK_DEPTH) { HelpSheet(it, host, links) } }
    }
}

/** b3zb: the help sheet's Back depth (above any page's layers; the panel tour's is [TOUR_BACK_DEPTH], never open with it). */
internal const val HELP_BACK_DEPTH = 1_100

/** The paragraphs entry [e] shows for [ask]: its text in [look]'s names; a placeholder (step H1 writes it) shows the card's own
 *  words, so nothing it said is lost meanwhile. 1.5-beta4 (D#128 P2): in the app's language already (looked up before the
 *  tokens went in), so the sheet draws them as they are ([GlyphText]'s `translated`). */
private fun parasOf(e: Help, ask: HelpAsk, look: PadLook): List<String> =
    if (!e.placeholder) HelpText.render(e.id, look, tr = { app.wayfinder.ui.tr(it) })
    else listOfNotNull(ask.words?.takeIf { e.id == ask.id && it.isNotBlank() }?.let { app.wayfinder.ui.tr(it) })

@Composable
private fun HelpSheet(ask: HelpAsk, host: HelpHost, go: ((String) -> Unit)?) {
    val sheet = HelpText.sheetOf(ask.id) ?: run { LaunchedEffect(ask) { host.close() }; return }
    val g = LocalGlass.current
    // step H1: in the names of the card it was opened from (a controller's page: that controller's)
    val look = ask.look ?: currentLook()
    val title = (if (ask.id == sheet.id) ask.title else null) ?: sheet.title
    val section = ask.id.takeIf { it != sheet.id }
    val close = remember(host) { { host.close() } }
    // b3z (T03): the control it was opened from (the one focused then, as GlassSheet's own opener; touch: its card's only), for
    // a "See also" jump within the page to come back to
    val mem = app.wayfinder.ui.LocalFocusMemory.current
    val opener = remember(ask) { ask.returnTo ?: mem?.last?.takeIf { !ask.byTouch } }
    val closeReq = remember { FocusRequester() }
    // b3za (Z3 "Where Wayfinder opens"): Down from Close goes straight to the first "See also" link, brought into view; the
    // first Down only scrolled and the ring stayed on Close, so A closed the sheet. A sheet with no link scrolls as before
    val firstLink = remember { FocusRequester() }
    val hasLink = go != null && seeAlsoCards(sheet).any { Nav.canGo(it) }
    val conf = LocalConfiguration.current
    val width = if (conf.screenWidthDp < NARROW_DP) Modifier.fillMaxWidth(NARROW_SHARE)
        else Modifier.width(minOf(conf.screenWidthDp * WIDE_SHARE, MAX_WIDTH_DP).dp)
    GlassSheet(onDismiss = close, modifier = width.heightIn(max = (conf.screenHeightDp * HEIGHT_SHARE).dp).semantics { paneTitle = title },
        first = closeReq, contentPadding = PAD_DP.dp, returnTo = ask.returnTo, giveBack = !ask.byTouch || ask.returnTo != null,
        keepFocus = { host.handedOff }) {
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        var closeHas by remember { mutableStateOf(false) }
        var yArmed by remember { mutableStateOf(false) }
        var viewport by remember { mutableIntStateOf(0) }
        val tops = remember { mutableStateMapOf<String, Int>() }
        // an INSET's row opened it: its section at the top of the text
        val at = section?.let { tops[it] }
        LaunchedEffect(section, at) { if (at != null) scroll.scrollTo(at) }
        Column(Modifier.onKeyEvent { e ->
            when {
                e.key == Key.ButtonY -> {
                    if (e.type == KeyEventType.KeyDown) yArmed = true
                    else if (e.type == KeyEventType.KeyUp && yArmed) { yArmed = false; close() }
                    true
                }
                closeHas && hasLink && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown -> {
                    runCatching { firstLink.requestFocus() }.isSuccess
                }
                closeHas && e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp) -> {
                    val down = e.key == Key.DirectionDown
                    val can = if (down) scroll.canScrollForward else scroll.canScrollBackward
                    // the end shows: Down goes on to the links (the focus moves), Up has nothing above Close
                    if (can) scope.launch { scroll.animateScrollBy((if (down) 1 else -1) * viewport * SCROLL_SHARE) }
                    can || !down
                }
                else -> false
            }
        }, verticalArrangement = Arrangement.spacedBy(HEADER_GAP_DP.dp)) {
            Box(Modifier.onFocusChanged { closeHas = it.hasFocus }) { ModalHeader(title, close, closeFocus = closeReq) }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().onSizeChanged { viewport = it.height }
                .scrollFade(scroll.canScrollBackward, scroll.canScrollForward).verticalScroll(scroll)
                // 1.5-beta3 dfix (H-GH F2): room under the last "See also" link for its focus ring and halo (the scroll cut them)
                .padding(bottom = RING_ROOM_DP.dp),
                verticalArrangement = Arrangement.spacedBy(PARA_GAP_DP.dp)) {
                for (p in parasOf(sheet, ask, look)) GlyphText(p, color = g.textSecondary, style = MaterialTheme.typography.bodyMedium, translated = true)
                for (s in HelpText.sections(sheet.id)) {
                    // the minimal look: a section is space and a calm title, no line or box (the top is read before its space)
                    // review fix: the title's gap under the title only; its paragraphs keep the sheet's own rhythm (PARA_GAP_DP)
                    Column(Modifier.onPlaced { tops[s.id] = it.positionInParent().y.toInt() }.padding(top = SECTION_TOP_DP.dp)) {
                        SheetTitle(s.title)
                        Column(Modifier.padding(top = TITLE_GAP_DP.dp), verticalArrangement = Arrangement.spacedBy(PARA_GAP_DP.dp)) {
                            for (p in parasOf(s, ask, look)) GlyphText(p, color = g.textSecondary, style = MaterialTheme.typography.bodyMedium, translated = true)
                        }
                    }
                }
                SeeAlso(sheet, ask, host, go, opener, firstLink)
            }
        }
    }
}

/** The sheet's "See also" (at most 2, HELP_OVERHAUL_PLAN question 5): a link opens its card's page and Back comes back to the
 *  card the sheet was opened from; where no page can open (a game), the place as text. Review fix (H0 review): a card on the
 *  page already shown opens in place (its fold opens, the focus goes to it: no page change takes the link's target then); a
 *  link hands the focus on, so the sheet gives none back to the control that opened it. */
@Composable
private fun SeeAlso(sheet: Help, ask: HelpAsk, host: HelpHost, go: ((String) -> Unit)?, opener: FocusRequester?,
                    firstLink: FocusRequester? = null) {
    val cards = seeAlsoCards(sheet)
    if (cards.isEmpty()) return
    // the minimal look: "See also" titled as the sections are (no capitals, no spaced letters), the links plain rows with
    // their chevron (no accent icon): the accent is left to the focus
    Column(Modifier.padding(top = SECTION_TOP_DP.dp), verticalArrangement = Arrangement.spacedBy(LINK_GAP_DP.dp)) {
    SheetTitle(SEE_ALSO)
    val first = cards.firstOrNull { go != null && Nav.canGo(it) }
    for (c in cards) {
        if (go != null && Nav.canGo(c)) GlassListRow(Say.path(c),
            if (c == first && firstLink != null) Modifier.focusRequester(firstLink) else Modifier, id = "help-link:${c.id}", end = RowEnd.CHEVRON) {
            host.close(handOff = true)
            val to = navTarget(c) ?: return@GlassListRow
            if (to == app.wayfinder.ui.ReturnFocus.shown) {
                // on this page: its fold opens and the card takes the focus. b3y (T03, HUB-275): B comes back to the card
                // the sheet was opened from (was: nothing to come back to, so B left the page)
                app.wayfinder.ui.ReturnFocus.clicked = null
                // b3z (T03 on b3y): a help-only sheet (the Thor's Face buttons) comes back by its key, and first to its opener
                host.jumpBack = app.wayfinder.ui.JumpBack(ask.entry, app.wayfinder.ui.JumpBackRules.from(app.wayfinder.ui.JumpBackRules.source(NavCards.byId(sheet.id)?.id, ask.id), c.id), opener)
                NavTarget.here = c.id
                ask.entry?.request(c.id)
            } else {
                // Back from the page it opens comes back to the card whose sheet this was. b3z (T03): a help-only sheet by its
                // help key (the control that carries it); it kept the link's own id, which isn't on this page, so Back landed on
                // the page's first control. b3z review: by the opener's own id first (the key is the first sharer's, so a
                // sheet opened from "+ An app pair" came back to "+ An app")
                app.wayfinder.ui.ReturnFocus.clicked = app.wayfinder.ui.JumpBackRules.back(NavCards.byId(sheet.id)?.id, ask.entry?.idOf(opener), ask.id)
                go(to)
            }
        }
        else app.wayfinder.ui.Caption(Say.path(c))
    }
    }
}

/** The sheet's "See also" cards shown now (no Simplify-hidden card, none its page doesn't draw). */
private fun seeAlsoCards(sheet: Help) = sheet.seeAlso.mapNotNull { NavCards.byId(it) }.filter { it !in simplifyHidden && CardVisibility.shown(it) }

/** A section's title and "See also" in the sheet (one style, the minimal look): the card text's size, a heading for TalkBack. */
@Composable
private fun SheetTitle(text: String) =
    GlyphText(text, Modifier.semantics { heading() }, color = LocalGlass.current.textPrimary, style = MaterialTheme.typography.titleSmall)

/** The sheet's sizes (HELP_SHEET_PLAN "Both screens"): under [NARROW_DP] wide (the bottom screen), [NARROW_SHARE] of it; else
 *  [WIDE_SHARE] up to [MAX_WIDTH_DP]; [HEIGHT_SHARE] of the height at most; one press scrolls [SCROLL_SHARE] of the text's view. */
private const val NARROW_DP = 600
private const val NARROW_SHARE = 0.94f
private const val WIDE_SHARE = 0.7f
private const val MAX_WIDTH_DP = 600f
private const val HEIGHT_SHARE = 0.86f
private const val SCROLL_SHARE = 0.6f
private const val SEE_ALSO = "See also"
/** The minimal look's room (dp, 2026-11-25; before: the sheet's 22 padding, 10 between everything, 4 under a title, the
 *  links 10 apart under an uppercase "SEE ALSO"): [PAD_DP] around the text, [HEADER_GAP_DP] under the header, [PARA_GAP_DP]
 *  between paragraphs, [SECTION_TOP_DP] more above a section or "See also", [TITLE_GAP_DP] under a title, [LINK_GAP_DP]
 *  between the links. */
private const val PAD_DP = 24
private const val HEADER_GAP_DP = 14
private const val PARA_GAP_DP = 12
private const val SECTION_TOP_DP = 6
private const val TITLE_GAP_DP = 6
private const val LINK_GAP_DP = 10
/** 1.5-beta3 dfix (H-GH F2): room (dp) under the sheet's text, inside its scroll: the last link's focus ring (2 dp out) and halo
 *  (10 dp blur), brought into view with it, are drawn whole above the scroll's edge. */
internal const val RING_ROOM_DP = 16
/** Frames a same-page link's fold has to open before [NavTarget.here] is let go. */
private const val HERE_FRAMES = 5

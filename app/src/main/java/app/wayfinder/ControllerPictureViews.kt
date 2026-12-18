package app.wayfinder

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.ButtonGlyph
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii

/*
 * 1.5-beta3 step C: the Controller pages' pictures as composables, over the pure data and
 * rules (PadPictures.kt, ControllerPictures.kt). None of them takes the focus: each sits inside a row or an option that
 * already has it (no new D-pad stop, one focus look: nothing here is drawn in the focus ring's colour), and says itself to
 * TalkBack with the words beside it. In a selected option they are drawn for its accent fill ([selected]).
 */

/** A controller's picture on the current theme, by family (remembered per theme; [selected]: on a selected option's fill), at
 *  a mark's size (What games see's slots, the controller beside the Thor): the Thor's icon (photo redraw), the others theirs. */
@Composable
internal fun rememberPadPicture(family: PicFamily, selected: Boolean = false): PadPicture {
    val t = rememberPicTheme(selected)
    return remember(family, t) { PadPictures.small(family, t) }
}

/** A connected controller's picture: by its kind and product id (a DualShock 4 is not drawn as a DualSense). */
internal fun picFamilyOf(pad: ExtPadsCtl.Pad): PicFamily =
    PicFamily.of(pad.kind, pad.pid.toIntOrNull(16) ?: ControllerKind.pidOfKey(pad.key))

/** The player badge: "P2" on the accent (P2 → P1 while a new order waits); on a selected fill the other way round. */
@Composable
internal fun PlayerBadge(text: String, selected: Boolean = false) {
    val g = LocalGlass.current
    Text(text, color = if (selected) g.accent else g.onAccent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        maxLines = 1, modifier = Modifier.background(if (selected) g.onAccent else g.accent, RoundedCornerShape(Radii.Hairline * 3))
            .padding(horizontal = 5.dp, vertical = 1.dp))
}

/**
 * V1 (study B2): a controller's own outline at a fixed width (the names beside it line up), with its state: away = the
 * outline dashed and faint, playing as the Thor's = a small clamshell on it, docked = a small screen. [talk]: what TalkBack
 * says of the whole mark (null: nothing, the mark around it says it).
 */
@Composable
internal fun PadOutline(family: PicFamily, away: Boolean = false, state: PadMarkRules.State = PadMarkRules.State.FREE,
                        selected: Boolean = false, pictureWidth: Int = 40, talk: String? = null, inside: PicFamily? = null) {
    val t = rememberPicTheme(selected)
    val pic = remember(family, t, away) { PadPictures.small(family, t).let { if (away) PadPictures.dashed(it) else it } }
    val mark = remember(state, t) { PadMarkRules.stateMark(state, t) }
    val inner = inside?.let { rememberPadPicture(it, selected) }
    // 1.5.1 (D#128): the mark's words are a list joined by ", " (PadMarkRules.talk): piece by piece
    Row(Modifier.clearAndSetSemantics { if (talk != null) contentDescription = app.wayfinder.ui.trSpoken(talk) }.alpha(if (away) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            PadPictureView(pic, Modifier.width(pictureWidth.dp).height((pictureWidth * 0.72f).dp), talk = null)
            mark?.let { PadPictureView(it, Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 3.dp).width(17.dp).height(13.dp), talk = null) }
        }
        // V12: the Thor's option while a controller plays as it — that controller, small, beside the Thor (V7's "inside")
        inner?.let { PadPictureView(it, Modifier.width((pictureWidth * 0.62f).dp).height((pictureWidth * 0.45f).dp), talk = null) }
    }
}

/** V1: the player badge and the battery, after a row's name (the mockup's order); silent (the outline says them). */
@Composable
internal fun PadBadges(no: ControllerRules.PlayerNo?, battery: Int = -1, charging: Boolean = false, selected: Boolean = false) {
    val t = rememberPicTheme(selected)
    val bat = remember(battery, charging, t) { if (battery >= 0) PadMarkRules.battery(battery, charging, t) else null }
    val badge = no?.let { PadMarkRules.badge(it) }
    if (badge == null && bat == null) return
    Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        badge?.let { PlayerBadge(it, selected) }
        bat?.let { PadPictureView(it, Modifier.width(24.dp).height(11.dp), talk = null) }
    }
}

/**
 * V12: a controller's whole mark in one place (Test it's chooser): its outline, its player badge, its battery. [no] the player
 * number ([ExtPadsCtl.playerNo]: null or 0 = none to say), [battery] 0..4 (-1 unknown), [away] dashed and faint, [inside] a
 * controller playing as this one (the Thor's).
 */
@Composable
internal fun PadMark(family: PicFamily, no: ControllerRules.PlayerNo?, battery: Int = -1, charging: Boolean = false,
                     away: Boolean = false, pictureWidth: Int = 40, state: PadMarkRules.State = PadMarkRules.State.FREE,
                     selected: Boolean = false, inside: PicFamily? = null) {
    val n = no ?: ControllerRules.PlayerNo(0)
    val talk = listOfNotNull(PadMarkRules.talk(family, n, battery, charging, away, state), inside?.let { "played by ${it.talk}" }).joinToString(", ")
    Row(Modifier.clearAndSetSemantics { contentDescription = app.wayfinder.ui.trSpoken(talk) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PadOutline(family, away, state, selected, pictureWidth, inside = inside)
        PadBadges(n, battery, charging, selected)
    }
}

/** A connected controller's state mark now (docked, or playing as the Thor's by its switch). */
internal fun padState(pad: ExtPadsCtl.Pad): PadMarkRules.State =
    PadMarkRules.state(pad.key, ExtPadsCtl.seatPad()?.key, ExtPadsCtl.dockedPad()?.key)

/** What TalkBack says of a connected controller's mark (its row's leading picture). */
internal fun padMarkTalk(ctx: Context, pad: ExtPadsCtl.Pad): String =
    PadMarkRules.talk(picFamilyOf(pad), ExtPadsCtl.playerNo(ctx, pad), pad.battery, pad.charging, pad.away, padState(pad))

/** A connected controller's outline (a row's leading picture), from its live state. */
@Composable
internal fun PadOutlineOf(ctx: Context, pad: ExtPadsCtl.Pad) =
    PadOutline(picFamilyOf(pad), pad.away, padState(pad), talk = padMarkTalk(ctx, pad))

/** A connected controller's badge and battery (after its row's name), from its live state. */
@Composable
internal fun PadBadgesOf(ctx: Context, pad: ExtPadsCtl.Pad) =
    PadBadges(ExtPadsCtl.playerNo(ctx, pad), pad.battery, pad.charging)

/** A connected controller's whole mark (Test it's chooser), from its live state. */
@Composable
internal fun PadMarkOf(ctx: Context, pad: ExtPadsCtl.Pad, pictureWidth: Int = 40, selected: Boolean = false) =
    PadMark(picFamilyOf(pad), ExtPadsCtl.playerNo(ctx, pad), pad.battery, pad.charging, pad.away, pictureWidth, padState(pad), selected)

/** What a face choice's small mark says (study V2): Automatic its "auto", Like the Thor a tiny Thor. */
enum class DiamondMark { AUTO, THOR }

/**
 * V2: the four face buttons in [look]'s names and colours (Button colours, #134), the one that confirms ringed in the accent
 * (on a selected tile, the colour on the accent): never the focus ring's colour (one focus look). [mark]: a small "auto" or
 * a tiny Thor at its top left.
 */
@Composable
internal fun FaceDiamondPicture(look: PadLook, badge: androidx.compose.ui.unit.Dp = 20.dp, selected: Boolean = false,
                                mark: DiamondMark? = null) {
    val g = LocalGlass.current
    val d = remember(look) { FaceDiamond.of(look) }
    val ring = badge + 6.dp
    val ringColour = if (selected) g.onAccent else g.accent
    // 1.5-beta3 step G (phase 1): on a selected option's accent fill each badge sits on the card's own disc, ringed so it
    // reads on the fill ([faceOnFill]): its letter or mark was chosen for that disc (Y and B faded on the accent)
    val hc = app.wayfinder.ui.LocalLook.current?.let { it.plain && it.highContrast } == true
    val onFill = if (selected) remember(g, hc) { faceOnFill(g, hc) } else null
    Box(Modifier.size(ring * 3).clearAndSetSemantics { contentDescription = app.wayfinder.ui.tr(d.talk) }) {
        val at = mapOf(ThorButton.X to Alignment.TopCenter, ThorButton.Y to Alignment.CenterStart,
            ThorButton.A to Alignment.CenterEnd, ThorButton.B to Alignment.BottomCenter)
        for (p in FaceDiamond.POSITIONS) Box(Modifier.align(at.getValue(p)).size(ring)
            .then(if (p == d.confirm) Modifier.border(2.5.dp, ringColour, CircleShape) else Modifier),
            contentAlignment = Alignment.Center) {
            if (onFill == null) ButtonGlyph(p, badge, look = look)
            else Box(Modifier.size(badge + 2.dp).background(Color(onFill.edge), CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size(badge).background(Color(onFill.under), CircleShape), contentAlignment = Alignment.Center) {
                    ButtonGlyph(p, badge, look = look)
                }
            }
        }
        when (mark) {
            DiamondMark.AUTO -> Text("auto", color = if (selected) g.onAccent else g.textSecondary, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, modifier = Modifier.align(Alignment.TopStart)
                    .border(1.dp, if (selected) g.onAccent else g.textTertiary, RoundedCornerShape(Radii.Hairline * 3))
                    .padding(horizontal = 3.dp))
            DiamondMark.THOR -> {
                val t = rememberPicTheme(selected)
                val thor = remember(t) { PadMarkRules.stateMark(PadMarkRules.State.SEATED, t) }
                thor?.let { PadPictureView(it, Modifier.align(Alignment.TopStart).width(20.dp).height(15.dp), talk = null) }
            }
            null -> {}
        }
    }
}

/** V3: the mini Thor of a "Which screen has the controller" choice ([ScreenModeRules] index). */
@Composable
internal fun MiniThorPicture(mode: Int, selected: Boolean = false) {
    val t = rememberPicTheme(selected)
    val pic = remember(mode, t) { MiniThor.picture(mode, t) }
    // the tile's width (four tiles share a card on the bottom screen), 64 dp high: the canvas fits it, centred
    PadPictureView(pic, Modifier.fillMaxWidth().height(64.dp))
}

/**
 * Study B6 (step C review, mockups 5): a switch's Off / On pictures side by side under its words, the current one full, the
 * other faint, each with its word. Not focusable: the switch row keeps the focus; [talk] what TalkBack says of the pair.
 */
@Composable
internal fun OffOnPictures(on: Boolean, talk: String, off: @Composable () -> Unit, onPic: @Composable () -> Unit) {
    val g = LocalGlass.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { contentDescription = app.wayfinder.ui.tr(talk) },
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        for ((word, pic, now) in listOf(Triple("Off", off, !on), Triple("On", onPic, on)))
            Column(Modifier.weight(1f).alpha(if (now) 1f else 0.4f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                pic()
                Text(word, color = if (now) g.textPrimary else g.textSecondary, style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (now) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
    }
}

/** "Follows a game you move" Off / On ([MiniThor.follow]). */
@Composable
internal fun FollowPictures(on: Boolean) {
    val t = rememberPicTheme()
    val off = remember(t) { MiniThor.follow(false, t) }
    val onP = remember(t) { MiniThor.follow(true, t) }
    OffOnPictures(on, "${MiniThor.followTalk(false)}. ${MiniThor.followTalk(true)}",
        off = { PadPictureView(off, Modifier.fillMaxWidth().height(48.dp), talk = null) },
        onPic = { PadPictureView(onP, Modifier.fillMaxWidth().height(48.dp), talk = null) })
}

/** "Names as printed" Off / On: the Thor's style [style] with its names following it, and as printed. */
@Composable
internal fun NamesAsPrintedPictures(on: Boolean, style: FaceStyle) {
    val off = FaceDiamond.thorLook(style, false)
    val onL = FaceDiamond.thorLook(style, true)
    OffOnPictures(on, "Off: ${FaceDiamond.of(off).talk}. On: ${FaceDiamond.of(onL).talk}",
        off = { FaceDiamondPicture(off, 18.dp) }, onPic = { FaceDiamondPicture(onL, 18.dp) })
}

/** V4: what its Home button does on a tap and a hold, for role [i] (Home / Game + combos / Game only), its own badge on top. */
@Composable
internal fun HomeRolePictureView(i: Int, look: PadLook, selected: Boolean) {
    val g = LocalGlass.current
    val home = Vocab.name(ThorButton.HOME, look)
    val ink = if (selected) g.onAccent else g.textSecondary
    val key = if (selected) g.onAccent else g.accent
    Column(Modifier.clearAndSetSemantics { contentDescription = app.wayfinder.ui.tr(HomeRolePicture.talk(home, i)) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ButtonGlyph(ThorButton.HOME, 24.dp, look = look)
        for ((word, rest) in listOf("Tap" to HomeRolePicture.tapWords(i), "Hold" to HomeRolePicture.holdWords(i)))
            Text(buildAnnotatedString {
                withStyle(SpanStyle(color = key, fontWeight = FontWeight.Bold)) { append(app.wayfinder.ui.tr(word)) }
                append("  "); append(app.wayfinder.ui.tr(rest))
            }, color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** V5: the controller with its Home, Back and AYN jobs written on the buttons that hold them (GitHub #137): [tags] from
 *  [PadPictures.jobTags] (the row passes no picture when there are none). 180 dp high: the tags' words 12 dp and more. */
@Composable
internal fun JobsPicture(family: PicFamily, tags: List<PicTag>) {
    val t = rememberPicTheme()
    val pic = remember(family, tags, t) { PadPictures.withTags(PadPictures.of(family, t), tags, t) }
    PadPictureView(pic, Modifier.fillMaxWidth().height(JOBS_PICTURE_DP.dp))
}
/** The Home, Back and AYN drawing's height (step C review: 120 dp drew its tags' words at 5.6 to 6.6 dp). */
internal const val JOBS_PICTURE_DP = 180

/** V7: what games see — a slot per player, left to right, the page's own marked in the accent (never the focus ring's
 *  colour), one away faint. Not focusable: the card or section it is in has the focus. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GamesSeeStrip(slots: List<GamesSeeRules.Slot>, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    val talk = GamesSeeRules.talk(slots)
    FlowRow(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = app.wayfinder.ui.tr(talk) },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (s in slots) {
            val shape = RoundedCornerShape(Radii.Chip)
            Row(Modifier.alpha(if (s.kept) 0.5f else 1f)
                .then(if (s.mine) Modifier.background(g.accent.copy(alpha = 0.14f), shape) else Modifier)
                .border(if (s.mine) 2.dp else 1.dp, if (s.mine) g.accent else g.textTertiary.copy(alpha = .5f), shape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                PadPictureView(rememberPadPicture(s.family), Modifier.width(28.dp).height(20.dp), talk = null)
                s.inside?.let { PadPictureView(rememberPadPicture(it), Modifier.width(20.dp).height(14.dp), talk = null) }
                s.badge?.let { PlayerBadge(it) }
                Text(s.name + if (s.kept) " (kept)" else "", color = g.textPrimary, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** V7's slots now, from the live controllers ([current]: the page's controller, "thor" or its key). Every number is
 *  [ExtPadsCtl.playerNo]'s, with what it becomes while a new order waits (the rows' "P3 → P2"). */
internal fun gamesSeeNow(ctx: Context, current: String?): List<GamesSeeRules.Slot> {
    val pads = ExtPadsCtl.byPlayer()
    val seat = ExtPadsCtl.seatPad()
    val thorNo = if (pads.isEmpty()) ControllerRules.PlayerNo(0) else ExtPadsCtl.playerNo(ctx, null)
    return GamesSeeRules.slots(ExtPadsCtl.copyName(), thorNo.now, pads.map { p ->
        val no = ExtPadsCtl.playerNo(ctx, p)
        GamesSeeRules.In(p.key, ExtPadsCtl.shownName(p), no.now, picFamilyOf(p), seat?.key == p.key, p.away, no.after)
    }, current, thorNo.after)
}

/** A picture per option for [androidx.compose.ui] choices ([app.wayfinder.ui.GlassSegmentedControl]'s `pictures`): option i's,
 *  given whether it is the chosen one. */
internal fun picturesOf(n: Int, f: @Composable (i: Int, selected: Boolean) -> Unit): List<@Composable (Boolean) -> Unit> =
    List<@Composable (Boolean) -> Unit>(n) { i -> @Composable { sel: Boolean -> f(i, sel) } }

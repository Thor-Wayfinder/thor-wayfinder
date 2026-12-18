package app.wayfinder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 1.5.1 (panel polish B2): the quick panel's controls inside a card, two looks only.
 *  - Choose-one sets (Performance level, Fan, Refresh rate, Screen modes): [PanelSegments], one fill-only track, each segment
 *    its own focus stop; the selected one an accent fill at 85 % with its label and a 16 dp check in the ink that reads on it.
 *  - Binary switches (Sound's parts, on / off tiles): [PanelToggleLook] / [PanelToggle]: On = an accent icon, "On" in the
 *    STATE role in the accent, an accent well (22 % Glass, 24 % Plain); Off = a textSecondary icon, "Off" as a caption.
 * Status text is never a pill: a status that must stay pressable is a [PanelTextAction] (no fill, the focus ring only).
 * Every piece is an inner control ([FocusableGlass] inner: fill only, no stroke, the ring inset). Colours only from the theme.
 */

/** An inner control's fill in this window's look (the track of [PanelSegments]): the grid's inner token. */
@Composable
internal fun panelInnerFill(): Color {
    val g = LocalGlass.current
    val tintDark = LocalPanelSurface.current?.tint == PanelGlassTint.DARK && g.dark && !g.plain
    return if (g.plain) Color(TokenArgb.panelInnerPlain(g.dark, TokenArgb.of(g.base.toArgb())))
        else Color(TokenArgb.panelInnerGlass(g.dark, tintDark))
}

/**
 * A choose-one set as ONE fill-only track ([PanelLook.SEGMENT] tall, radius [Radii.KeyCap]), its [labels] (whole catalogue
 * entries) in equal segments, each its own focus stop (A or a tap = [onSelect]). The [selected] one: the accent at
 * [PanelLook.SELECTED_ALPHA], its label and a 16 dp check in [chipInk]; the others: textPrimary on the track, a 1 dp divider
 * (the track's colour) between two unselected neighbours. [glyph] = a 20 dp picture before a label (Screen modes' screens),
 * drawn in the label's colour; [spoken] = what TalkBack reads for each (the long names), else the label. [selected] out of
 * range = none selected (a mode the set does not hold). [check] false = no check in the selected one (review fix: a segment
 * too narrow for its label and the check, Performance a row high, cut "Standard" at every font scale; the accent fill and
 * TalkBack's "selected" still say it).
 */
@Composable
internal fun PanelSegments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
                           height: Dp = PanelLook.SEGMENT, spoken: List<String>? = null, check: Boolean = true,
                           glyph: (@Composable (index: Int, tint: Color) -> Unit)? = null) {
    val g = LocalGlass.current
    val shape = RoundedCornerShape(Radii.KeyCap)
    val track = panelInnerFill()
    val n = labels.size
    val line = g.track
    Row(modifier.fillMaxWidth().height(height).background(track, shape).drawBehind {
        if (n < 2) return@drawBehind
        val w = PanelLook.DIVIDER.toPx()
        val inset = PanelLook.DIVIDER_INSET.toPx().coerceAtMost(size.height / 4f)
        val each = size.width / n
        for (i in 1 until n) if (i - 1 != selected && i != selected)
            drawRect(line, Offset(each * i - w / 2f, inset), Size(w, size.height - 2 * inset))
    }) {
        for (i in 0 until n) {
            val on = i == selected
            val ink = if (on) g.chipInk else g.textPrimary
            val talk = spoken?.getOrNull(i) ?: labels[i]
            FocusableGlass(onClick = { onSelect(i) }, radius = Radii.KeyCap, inner = true,
                fill = if (on) g.accent.copy(alpha = PanelLook.SELECTED_ALPHA) else Color.Transparent,
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).fillMaxHeight().semantics { this.selected = on; contentDescription = tr(talk) }) {
                Row(Modifier.padding(horizontal = SEGMENT_PAD), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    if (glyph != null) { glyph(i, ink); Spacer(Modifier.width(GLYPH_GAP)) }
                    PanelText(labels[i], TextRole.VALUE, ink, Modifier.weight(1f, fill = false))
                    if (on && check) {
                        Spacer(Modifier.width(CHECK_GAP))
                        Icon(Icons.Rounded.Check, null, tint = ink, modifier = Modifier.size(PanelLook.CHECK))
                    }
                }
            }
        }
    }
}

private val SEGMENT_PAD = 6.dp
private val GLYPH_GAP = 6.dp
private val CHECK_GAP = 4.dp

/** The binary On look, for the toggles and the on / off tiles. Pure colour rules over the theme. */
internal object PanelToggleLook {
    const val ON = "On"
    const val OFF = "Off"
    /** The well under an On control (none Off). */
    fun well(g: GlassColors, on: Boolean): Color =
        if (on) g.accent.copy(alpha = if (g.plain) PanelLook.ON_WELL_PLAIN else PanelLook.ON_WELL_GLASS) else Color.Unspecified
    /** Its icon: the accent On, textSecondary Off. */
    fun icon(g: GlassColors, on: Boolean): Color = if (on) g.accent else g.textSecondary
}

/**
 * A binary switch inside a card (Sound's parts): an inner control (an inner [PanelBlock]: its two lines centred in it): line A =
 * the 20 dp [icon] and the [name] (Body, one line, "…"), line B = "On" (the STATE role in the accent) or "Off" (a caption).
 * Disabled ([reason] not null): no well, the name in textSecondary, the icon in textTertiary with the slash, the reason on
 * line B in textTertiary; A then does [onClick] too (the caller says why).
 */
@Composable
internal fun PanelToggle(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
                         reason: String? = null) {
    val g = LocalGlass.current
    val off = reason != null
    val lit = on && !off
    FocusableGlass(onClick = onClick, modifier = modifier, radius = Radii.KeyCap, inner = true,
        fill = if (lit) PanelToggleLook.well(g, true) else Color.Unspecified) {
        PanelBlock(Modifier.padding(horizontal = TOGGLE_PAD), inner = true, lineB = {
            when {
                off -> PanelText(reason!!, TextRole.CAPTION, g.textTertiary)
                lit -> PanelText(PanelToggleLook.ON, TextRole.STATE, g.accent)
                else -> PanelText(PanelToggleLook.OFF, TextRole.CAPTION, g.textTertiary)
            }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tint = if (off) g.textTertiary else PanelToggleLook.icon(g, lit)
                Icon(icon, null, tint = tint, modifier = Modifier.size(PanelLook.SLOT_ICON).slashed(off, tint))
                Spacer(Modifier.width(GLYPH_GAP))
                PanelText(name, TextRole.BODY, if (off) g.textSecondary else g.textPrimary, Modifier.weight(1f, fill = false))
            }
        }
    }
}

private val TOGGLE_PAD = 8.dp

/**
 * A pressable status or text action (never a pill): a focusable row with NO fill, the focus ring only, holding
 * [text] (one line, "…") in [color]: "All pairs ›", "ClusterTune manages the CPU". A or a tap = [onClick].
 * 1.5.1 (panel polish round 2, A7): [role] = its text's role (Body; "All pairs ›" a Kicker, quieter than its title);
 * [edge] = the control is moved out by its own padding (start-aligned to the left, end-aligned to the right) so its TEXT sits on
 * the content's edge, in line with the text around it (it started 6 dp in); the hit area keeps its size and the focus ring
 * may reach into the card's padding. 1.5.1 (panel polish round 2, B8): [end] = it sits at the right end of its row (a title
 * row's status: "All pairs ›") without filling it: [edge] moves it to the right, so its text ends on the content's edge.
 */
@Composable
internal fun PanelTextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = LocalGlass.current.textPrimary,
                             align: TextAlign = TextAlign.Start, role: TextRole = TextRole.BODY, edge: Boolean = true, end: Boolean = false) {
    val shift = if (!edge) 0.dp else if (end || align == TextAlign.End || align == TextAlign.Right) ACTION_PAD else -ACTION_PAD
    FocusableGlass(onClick = onClick, modifier = if (shift == 0.dp) modifier else modifier.offset(x = shift), radius = Radii.KeyCap,
        inner = true, fill = Color.Transparent, contentAlignment = Alignment.CenterStart) {
        PanelText(text, role, color, Modifier.padding(horizontal = ACTION_PAD, vertical = ACTION_PAD_V), align = align)
    }
}

private val ACTION_PAD = 6.dp
private val ACTION_PAD_V = 4.dp

/** Which screens a Screen modes glyph lights. */
internal enum class ScreenLit { BOTH, TOP, BOTTOM }

/**
 * Screen modes' picture (our own drawing): two stacked rounded screens, [lit] filled in [color], the other outlined in it.
 * [PanelLook.SLOT_ICON] square by default. One cached draw.
 */
@Composable
internal fun PanelScreenGlyph(lit: ScreenLit, color: Color, modifier: Modifier = Modifier) {
    Spacer(modifier.size(PanelLook.SLOT_ICON).drawWithCache {
        val stroke = GLYPH_STROKE.toPx()
        val gap = GLYPH_SCREEN_GAP.toPx()
        val w = size.width * GLYPH_WIDTH
        val h = (size.height - gap - stroke) / 2f
        val x = (size.width - w) / 2f
        val r = CornerRadius(GLYPH_RADIUS.toPx())
        val line = Stroke(stroke)
        val top = Offset(x, stroke / 2f)
        val bottom = Offset(x, stroke / 2f + h + gap)
        val sz = Size(w, h)
        val topOn = lit != ScreenLit.BOTTOM
        val bottomOn = lit != ScreenLit.TOP
        onDrawBehind {
            if (topOn) drawRoundRect(color, top, sz, r) else drawRoundRect(color, top, sz, r, style = line)
            if (bottomOn) drawRoundRect(color, bottom, sz, r) else drawRoundRect(color, bottom, sz, r, style = line)
        }
    })
}

private val GLYPH_STROKE = 1.5.dp
private val GLYPH_SCREEN_GAP = 2.dp
private val GLYPH_RADIUS = 2.dp
private const val GLYPH_WIDTH = 0.8f

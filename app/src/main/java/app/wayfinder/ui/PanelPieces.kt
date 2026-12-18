package app.wayfinder.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Panel v2 (phase B) pieces: the text fit rule ("fit ladder": one rule for every text slot of
 * the panel, so a long translation never gets silently cut), the measures and text styles of the new look,
 * and the shared pieces the widgets are drawn with: [PanelText], [PanelHero], [Bar], [Ring], [Pips],
 * [PanelSlots], [PanelTitleRow], the empty, loading and disabled states. Colours only from the theme ([LocalGlass]).
 * Composition stays light (the page change composes the arriving page in one frame): every piece is ONE layout node or one
 * draw, no SubcomposeLayout, no allocation in a draw lambda, one shared [TextMeasurer] per panel ([PanelLookProvider]).
 */

/** A text role of the panel and its floor: the smallest it may shrink to, as a share of its size at font scale 1. */
internal enum class TextRole(val floor: Float, val number: Boolean) {
    /** 28 sp hero number, down to 20 sp. */
    HERO(20f / 28f, true),
    /** 36 sp large hero number, down to 28 sp. */
    HERO_LARGE(28f / 36f, true),
    VALUE(0.80f, true),
    BODY(0.85f, false),
    /** 12 sp kicker and 11 sp caption are the smallest text of the panel: they never get smaller than at font scale 1. */
    KICKER(1f, false),
    CAPTION(1f, false),
    /** 1.5.1 (panel polish B2): a 20 sp number (the Details strip's slots, the 2x2 cells), down to 16 sp. */
    NUMBER(0.80f, true),
    /** 12 sp Medium in a state's colour: "Low", "Very low", "Charging", "Hot", "Warm", "Muted", "On", "CPU · hot". Never
     *  smaller (a state read at a glance). */
    STATE(1f, false),
    /** The 1x1 ring's number: 13 sp Medium, tabular, in the 36 dp ring's hole. */
    RING(0.80f, true);

    /** The least scale at [fontScale]: the floor is absolute (sp at font scale 1), as today's floor / fontScale. */
    fun minScale(fontScale: Float): Float = (floor / fontScale.coerceAtLeast(0.01f)).coerceAtMost(1f)
}

/** How many lines a slot may take (from the text fit height limits). */
internal object FitBudget {
    /** A caption under a hero in a one-row widget (32 + 4 + 16 of 59 dp). */
    const val CAPTION_UNDER_HERO = 1
    /** A Toggles button name (24 + 2 + 2 x 14 dp lines). */
    const val TOGGLE_NAME = 2
    /** Two-row captions and empty lines. */
    const val TWO_ROW = 2
    /** Sheet body: Add status lines, Options labels. */
    const val SHEET = 2
}

/** What the ladder chose. [candidate]: index into the candidates; [scale]: of the role's size at this font scale; [lines]:
 *  1 or 2; [ending]: how the text ends when it still does not fit at the floor. */
internal data class Fit(val candidate: Int, val scale: Float, val lines: Int, val ending: Fit.Ending) {
    enum class Ending { NONE, ELLIPSIS, CLIP }
}

/**
 * The fit ladder. [widths]: each candidate's one-line width at full size and this font scale, longest first (each is a
 * whole catalogue entry: the long text, then its short form). [room]: the slot's width. [lines]: the slot's budget.
 * [wraps]: whether candidate i fits in [lines] lines at a scale (the caller measures it with hyphens on; null = no
 * wrapping possible).
 *
 * Text roles: 1. the first candidate that fits at full size on one line; 2. with a budget of 2, the first candidate that
 * fits on two lines at full size (a whole long text on two lines beats a shrunk short form); 3. the last one shrunk on
 * one line down to the floor; 4. with a budget of 2, the last one on two lines, shrunk step by step to the floor; 5. "…"
 * (the full text stays in TalkBack and the sheet title).
 * Number roles (Hero, Value): each candidate (with its unit, then the number only) shrinks to the floor before the next
 * one; never "…": at the floor the last one clips (a test pins that the Thor never gets there).
 * Phase B: [number] = the number path (default: the role's). A WORD shown in a number's slot (the fan's mode, "idle",
 * "On") passes false: it takes the text ladder and ends in "…", never clipped mid-letter.
 */
internal object TextFit {
    /** The two-line search steps down from full size by this much. */
    const val STEP = 0.05f

    /** 1.5.1 (panel polish round 4, D): [twoFirst] (with [lines] >= 2 and [wraps]) walks the candidates in order, each on
     *  one line then on two at full size, before any shrink or "…": a named text on two lines ("Frame rate shows when a
     *  game is open") beats a shorter one on one line that loses the noun. False: the one-line pass first (as before). */
    fun fit(widths: List<Float>, room: Float, role: TextRole, fontScale: Float = 1f, lines: Int = 1,
            number: Boolean = role.number, floor: Float? = null, twoFirst: Boolean = false,
            wraps: ((candidate: Int, scale: Float) -> Boolean)? = null): Fit {
        require(widths.isNotEmpty()) { "no candidate" }
        if (twoFirst && !number && lines >= 2 && wraps != null) widths.forEachIndexed { i, w ->
            if (w <= room) return Fit(i, 1f, 1, Fit.Ending.NONE)
            if (wraps(i, 1f)) return Fit(i, 1f, 2, Fit.Ending.NONE)
        }
        val min = minScale(role, fontScale, floor)
        fun shrink(w: Float): Float? = when {
            w <= room -> 1f
            room / w >= min -> room / w
            else -> null
        }
        if (number) {
            widths.forEachIndexed { i, w -> shrink(w)?.let { return Fit(i, it, 1, Fit.Ending.NONE) } }
            return Fit(widths.lastIndex, min, 1, Fit.Ending.CLIP)
        }
        widths.forEachIndexed { i, w -> if (w <= room) return Fit(i, 1f, 1, Fit.Ending.NONE) }
        val last = widths.lastIndex
        val two = lines >= 2 && wraps != null
        if (two) widths.indices.forEach { i -> if (wraps!!(i, 1f)) return Fit(i, 1f, 2, Fit.Ending.NONE) }
        shrink(widths[last])?.let { return Fit(last, it, 1, Fit.Ending.NONE) }
        if (two) {
            var s = 1f - STEP
            while (s > min + 1e-4f) {
                if (wraps!!(last, s)) return Fit(last, s, 2, Fit.Ending.NONE)
                s -= STEP
            }
            if (wraps!!(last, min)) return Fit(last, min, 2, Fit.Ending.NONE)
            return Fit(last, min, 2, Fit.Ending.ELLIPSIS)
        }
        return Fit(last, min, 1, Fit.Ending.ELLIPSIS)
    }

    /** Phase B review: the number path's [fit] (chosen on the widest value) holds a value [shown] wide at full size: it
     *  never clips, and the value fits at that scale. Else the slot takes the text ladder ("…"): a long mixed value
     *  ("38° · 3 h 10 min left") or a word in a 110 dp slot is never cut mid-letter. Pure. */
    fun holds(fit: Fit, shown: Float, room: Float): Boolean =
        fit.ending != Fit.Ending.CLIP && shown * fit.scale <= room + HOLD_SLACK

    /** Rounding between a measure at full size and one at a scale (px). */
    const val HOLD_SLACK = 0.5f

    /** 1.5.1 (panel polish round 2, A1): the least scale at [fontScale]: [floor] when given (a share of the size at font
     *  scale 1: 1 = never smaller than at font scale 1), else the role's. Pure. */
    fun minScale(role: TextRole, fontScale: Float, floor: Float? = null): Float =
        floor?.let { (it / fontScale.coerceAtLeast(0.01f)).coerceAtMost(1f) } ?: role.minScale(fontScale)

    /**
     * 1.5.1 (panel polish round 2, A1, rule R1): siblings (one card's equal slots, one row of tiles) share ONE scale: the
     * smallest one-line fit of the group's [widths] (each at full size, all in the same [room]), never under the floor
     * ([minScale]). A member still too wide at it ends in "…" (see [groupFit]). Pure (PanelTextFitTest).
     */
    fun groupScale(widths: List<Float>, room: Float, role: TextRole, fontScale: Float = 1f, floor: Float? = null): Float {
        val min = minScale(role, fontScale, floor)
        var s = 1f
        for (w in widths) if (w > room && w > 0f) s = minOf(s, room / w)
        return maxOf(s, min)
    }

    /** 1.5.1 (round-3 review, finding 1): a content-weighted row's ONE scale for its names: the smallest of each name's own
     *  room over its full-size width ([rooms] and [widths] in the same order and unit), never above 1; a name of no width
     *  (none) is left out. The floor is applied by the reader ([minScale]): every tile of the row draws at the same size, a
     *  name still too wide at it ends in "…". Pure (PanelPolishRound3Test). */
    fun rowScale(rooms: List<Float>, widths: List<Float>): Float {
        var s = 1f
        for (i in widths.indices) { val w = widths[i]; val r = rooms.getOrElse(i) { 0f }; if (w > 0f) s = minOf(s, (r / w).coerceAtLeast(0f)) }
        return s
    }

    /** One member of a group ([groupScale] = [scale]): drawn at that scale on one line, "…" when [width] still does not fit. */
    fun groupFit(width: Float, room: Float, scale: Float): Fit =
        Fit(0, scale, 1, if (width * scale > room + HOLD_SLACK) Fit.Ending.ELLIPSIS else Fit.Ending.NONE)
}

// ── Phase B: the new look's measures, styles and pieces ─────────────────

/** Phase B measures, in one place (SourceRulesTest allows dp in ui/). */
internal object PanelLook {
    /** Every widget, every size (tiles keep their 4 / 4). */
    val PAD_H = 12.dp
    val PAD_V = 8.dp
    /** Inner gaps: between columns, between lines, after the title row. */
    val COL_GAP = 8.dp
    val LINE_GAP = 4.dp
    val AFTER_TITLE = 6.dp
    val TITLE_ROW = 16.dp
    val TITLE_ICON = 16.dp
    val EMPTY_ICON = 20.dp
    val TILE_ICON = 20.dp
    /** A level bar. */
    val BAR = 4.dp
    /** The 1x1 ring (1.5.1 panel polish B2: 36 dp, its number only inside), the gap under it (36 + 2 + a 14 dp
     *  caption = 52 of 59 dp), its stroke. */
    val RING_SMALL = 36.dp
    val RING_GAP = 2.dp
    val RING_STROKE_SMALL = 4.dp
    const val RING_SWEEP = 270f
    const val RING_START = 135f
    /** A controller's battery: [PIPS] dots of [PIP], [PIP_GAP] apart. */
    val PIP = 6.dp
    val PIP_GAP = 3.dp
    const val PIPS = 4
    /** A slot divider (Levels' halves, a row's slots): 1 dp, inset 8 dp at the top and the bottom. */
    val DIVIDER = 1.dp
    val DIVIDER_INSET = 8.dp
    val LEGEND_DOT = 8.dp
    /** The Temperatures 4x2 graphs (121 dp under its title row). */
    val SPARK_TALL = 40.dp
    /** #15 (built per recommendation, awaiting a decision): the grid's focus grows this much at most (today's 12 dp crosses the
     *  8 dp gap) and a pressed card scales to [PRESS_SCALE]. */
    val FOCUS_GROW_GRID = 4.dp
    const val PRESS_SCALE = 0.98f
    /** A Half row's right column (a graph, a bar, pips): this share of the width. */
    const val PICTURE_PART = 0.4f
    /** Disabled: the icon and the label at this alpha (the card and the reason stay opaque). */
    const val DIM = 0.5f
    /** #13: a level at or under [LOW] % is low (warn), at or under [VERY_LOW] % very low (danger). */
    const val LOW = 30
    const val VERY_LOW = 15
    /** [PanelSlots] holds this many at most (1.5.1 panel polish B2: 6, the Details strip). */
    const val MAX_SLOTS = 6

    // ── 1.5.1 (panel polish B2) ──
    /** The one-row block ([PanelBlock]): line A (the hero line), a gap, line B (the caption line), then the bar zone (a gap and
     *  a [BAR]): 32 + 4 + 16 = 52, + 3 + 4 = 59 dp. */
    val LINE_A = 32.dp
    val LINE_B = 16.dp
    val BAR_GAP = 3.dp
    /** The 1x1 ring's caption line (36 + 2 + 14 = 52 of 59 dp). */
    val RING_CAPTION = 14.dp
    /** Plain in the grid: no card stroke, no inner stroke; the focus ring is the only outline (item 23). High contrast keeps
     *  its outlines. Revertible: false = today's outlines. */
    const val PLAIN_NO_STROKE = true
    /** Choose-one sets ([PanelSegments]): the track's height, the selected segment's check, its fill's alpha. */
    val SEGMENT = 40.dp
    val CHECK = 16.dp
    const val SELECTED_ALPHA = 0.85f
    /** A binary On ([PanelToggle]): the accent well under it (Glass, Plain). */
    const val ON_WELL_GLASS = 0.22f
    const val ON_WELL_PLAIN = 0.24f
    /** A slot's icon (Sound's parts, Controllers' type), a charging bolt after a hero, the gap before it. */
    val SLOT_ICON = 20.dp
    val BOLT = 16.dp
    val BOLT_GAP = 4.dp
    /** The disabled look's slash (1.7): its width. */
    val SLASH = 1.5.dp
    /** Loading placeholders (1.7): a hero, a value, a caption. */
    val PH_HERO_W = 44.dp
    val PH_HERO_H = 24.dp
    val PH_VALUE_W = 40.dp
    val PH_VALUE_H = 16.dp
    val PH_CAPTION_W = 60.dp
    val PH_CAPTION_H = 10.dp
    /** A graph's frame (empty, loading): the wash's alpha (12 %) and corner. */
    const val FRAME_WASH = 0.12f
    val FRAME_RADIUS = 6.dp
    /** The loading gate (1.7): placeholders show after [GATE_SHOW_MS] (from the panel's opening); a hero still loading
     *  [GATE_GIVE_UP_MS] after it first showed (its own clock: a page visited late waits its own 5 s) says "No reading". */
    const val GATE_SHOW_MS = 300L
    const val GATE_GIVE_UP_MS = 5000L
    /** An inner control's block ([PanelBlock] inner): the gap between its two lines, the pair centred in the control. */
    val INNER_GAP = 2.dp
    /** An empty battery's dot ([Pips] at 0): a ring this wide. */
    val PIP_RING = 1.5.dp
}

/** 1.5.1 (panel polish B2): a widget's state, chosen from its data. LOADING never shows empty or alert text. */
internal enum class PanelState { LOADING, EMPTY, READY;
    companion object {
        /** Not read yet = LOADING; read but nothing to show = EMPTY; else READY. Pure. */
        fun of(read: Boolean, empty: Boolean): PanelState = when { !read -> LOADING; empty -> EMPTY; else -> READY }
    }
}

/** 1.5.1 (panel polish B2): the panel's ONE loading gate: [phase] goes HIDDEN, then SHOWN 300 ms after the panel
 *  opened ([PanelLookProvider]'s one LaunchedEffect). Read only while drawing (a placeholder redraws, nothing recomposes).
 *  [givesUp]: a hero still loading says "No reading" 5 s after IT first showed ([rememberGaveUp]: its own clock, review fix:
 *  one 5 s per opening flashed "No reading" on every page first visited later, its first read still on the way). The debug
 *  gallery provides it already open (SHOWN) and never giving up. */
internal class PanelGate(start: Int, val givesUp: Boolean = true) {
    val phase: MutableIntState = mutableIntStateOf(start)
    companion object {
        const val HIDDEN = 0
        const val SHOWN = 1
    }
}

/** Whether a hero placeholder composed now has waited its [PanelLook.GATE_GIVE_UP_MS] (its own clock, from its first
 *  composition): one effect per placeholder still loading, gone with it. Never under no gate (the Hub) or one that never
 *  gives up (the gallery). */
@Composable
internal fun rememberGaveUp(gate: PanelGate?): Boolean {
    if (gate == null || !gate.givesUp) return false
    val gave = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(PanelLook.GATE_GIVE_UP_MS); gave.value = true }
    return gave.value
}

/** The panel's gate; null outside the grid (the Hub, the Add list): placeholders show at once, and never give up. */
internal val LocalPanelGate = staticCompositionLocalOf<PanelGate?> { null }

/** 1.5.1 (panel polish B2, decision b): heat. Normal = the text colour; warm = warn; hot = danger. The thresholds are
 *  constants (revertible; today's 60/75 made a normal 61-71° GPU amber): the CPU and the GPU warm at 80°, hot at
 *  90°; the battery warm at 42°, hot at 46°. Pure (PanelColourRulesTest). */
internal object HeatRules {
    const val CHIP_WARM = 80f
    const val CHIP_HOT = 90f
    const val BATTERY_WARM = 42f
    const val BATTERY_HOT = 46f

    /** 0 normal, 1 warm, 2 hot; null = not read. */
    fun level(t: Float?, warm: Float, hot: Float): Int? = t?.let { if (it < warm) 0 else if (it < hot) 1 else 2 }
    fun chip(t: Float?): Int? = level(t, CHIP_WARM, CHIP_HOT)
    fun battery(t: Float?): Int? = level(t, BATTERY_WARM, BATTERY_HOT)
}

/** 1.5.1 (panel polish B2): a graph's fixed scale. Pure (PanelColourRulesTest). */
internal object GraphScale {
    /** The frame rate's: floor = the lower of (the lowest x 0.9) and half the refresh rate; ceiling = the higher of the
     *  refresh rate x [FPS_HEADROOM] and the peak. 1.5.1 (panel polish round 2, A10): the dashed refresh line sits a little
     *  under the top (about 4 dp in a 52 dp box), never on the series' top pixels (a steady 60 drew over it). [refresh] null
     *  or 0 = 60. */
    fun fps(low: Int?, refresh: Int?, peak: Int?): Pair<Float, Float> {
        val r = ((refresh ?: 0).takeIf { it > 0 } ?: 60).toFloat()
        val floor = minOf((low ?: Int.MAX_VALUE).toFloat() * 0.9f, r / 2f)
        val ceiling = maxOf(r * FPS_HEADROOM, (peak ?: 0).toFloat())
        return floor to ceiling
    }
    const val FPS_HEADROOM = 1.08f

    /** 1.5.1 (panel polish round 2, A10): temperatures from [lo] to [hi] (the lines' own) with [TEMP_MARGIN]° each side, at
     *  least [TEMP_SPAN]° high, centred on them (a flat 58° no longer fills the box edge to edge). Pure. */
    fun temps(lo: Float, hi: Float): Pair<Float, Float> {
        var a = lo - TEMP_MARGIN
        var b = hi + TEMP_MARGIN
        if (b - a < TEMP_SPAN) { val mid = (a + b) / 2f; a = mid - TEMP_SPAN / 2f; b = mid + TEMP_SPAN / 2f }
        return a to b
    }
    const val TEMP_MARGIN = 3f
    const val TEMP_SPAN = 12f

    /** Load: fixed, 0 to 100 %. */
    val LOAD = 0f to 100f
}

/**
 * The panel's text styles by role. Line heights are FIXED in dp (lineHeight = (dp / fontScale).sp),
 * so a row never grows at font scale 1.1; the glyphs still follow the font scale (CappedFontScale caps it at 1.1). Never in
 * capitals (TextCaseTest). Colours are not in the style: hero and value textPrimary, kicker and body textSecondary, caption
 * textTertiary, passed by the caller.
 */
internal object PanelType {
    /** Each role's (size sp, line height dp). Index = [TextRole.ordinal]. */
    private val SIZES = arrayOf(28f to 32f, 36f to 40f, 16f to 20f, 14f to 18f, 12f to 16f, 11f to 16f,
        20f to 24f, 12f to 16f, 13f to 16f)
    private var lastScale = Float.NaN
    private var last: Array<TextStyle>? = null

    /** The styles at [fontScale] (one cached array for the last font scale; the UI thread only). Pure. */
    fun styles(fontScale: Float): Array<TextStyle> {
        last?.let { if (fontScale == lastScale) return it }
        val fs = fontScale.coerceAtLeast(0.01f)
        val centre = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
        val out = Array(TextRole.entries.size) { i ->
            val role = TextRole.entries[i]
            val (size, line) = SIZES[i]
            val weight = when (role) {
                TextRole.HERO, TextRole.HERO_LARGE, TextRole.VALUE, TextRole.NUMBER -> FontWeight.SemiBold
                TextRole.KICKER, TextRole.CAPTION, TextRole.STATE, TextRole.RING -> FontWeight.Medium
                TextRole.BODY -> FontWeight.Normal
            }
            val spacing = when (role) {
                TextRole.KICKER, TextRole.STATE -> 0.4f; TextRole.CAPTION -> 0.5f; TextRole.BODY -> 0.25f; else -> 0f
            }
            TextStyle(fontSize = size.sp, lineHeight = (line / fs).sp, fontWeight = weight, letterSpacing = spacing.sp,
                fontFeatureSettings = if (role.number) "tnum" else null, lineHeightStyle = centre)
        }
        last = out; lastScale = fontScale
        return out
    }

    /** [role]'s style at this composition's font scale. */
    @Composable
    fun style(role: TextRole): TextStyle = styles(LocalDensity.current.fontScale)[role.ordinal]

    /** [role]'s line height in dp (fixed, any font scale). */
    fun lineDp(role: TextRole): Float = SIZES[role.ordinal].second
}

/** One TextMeasurer per panel (the perf rule); null = each [PanelText] remembers its own (the debug gallery, the Hub). */
internal val LocalPanelMeasurer = staticCompositionLocalOf<TextMeasurer?> { null }

/** 1.5.1 (panel polish round 3, item 6): the panel's measurer, else one of the caller's own (once per widget, never per
 *  text): for a widget that measures its slots' needs. */
@Composable
internal fun rememberPanelMeasurer(): TextMeasurer = LocalPanelMeasurer.current ?: rememberTextMeasurer(cacheSize = 8)

/**
 * The grid's look (#15) and its shared measurer. Called ONCE per panel, around the page area's content (the page change and
 * the pinned Details layer), never per page or per cell: per page it would miss the pinned Details and make a new, cold
 * measurer on every page change (two at once during the fade). [press] = the press veil on (off while arranging).
 * Reverting #15 = deleting the [LocalFocusGrowMax] and [LocalPressFeedback] provides.
 */
@Composable
internal fun PanelLookProvider(press: Boolean, gateOpen: Boolean = false, content: @Composable () -> Unit) {
    val m = rememberTextMeasurer(cacheSize = 64)
    // 1.5.1 (panel polish B2): the grid's surface rule (the Glass tint: LIGHT but in the debug gallery; Plain
    // without strokes unless High contrast), the one loading gate (300 ms; each hero's own 5 s: [rememberGaveUp]; [gateOpen]:
    // the gallery's, already SHOWN and never giving up), and on the DARK tint the tertiary text raised to the secondary (it
    // read too faint on the darker fill)
    val tint = LocalPanelGlassTint.current
    val hc = LocalLook.current?.highContrast == true
    val g = LocalGlass.current
    val surface = remember(tint, hc, g) { PanelSurface(tint, hc, g) }
    val gate = remember(gateOpen) { PanelGate(if (gateOpen) PanelGate.SHOWN else PanelGate.HIDDEN, givesUp = !gateOpen) }
    if (!gateOpen) LaunchedEffect(gate) {
        kotlinx.coroutines.delay(PanelLook.GATE_SHOW_MS)
        gate.phase.intValue = PanelGate.SHOWN
    }
    val darkTint = tint == PanelGlassTint.DARK && g.dark && !g.plain
    // 1.5.1 (panel polish round 2, A5): on the DARK tint the tertiary is white at 62 % (it was the secondary: the two roles
    // read alike)
    val glass = remember(g, darkTint) { if (darkTint) g.copy(textTertiary = Color(TokenArgb.PANEL_TINT_TERTIARY)) else g }
    CompositionLocalProvider(LocalFocusGrowMax provides PanelLook.FOCUS_GROW_GRID, LocalPressFeedback provides press,
        LocalPanelMeasurer provides m, LocalPanelSurface provides surface, LocalPanelGate provides gate, LocalGlass provides glass,
        content = content)
}

/** The shared measurer only (no focus or press change): the Add list's previews, one per sheet. */
@Composable
internal fun PanelMeasurerProvider(content: @Composable () -> Unit) {
    val m = rememberTextMeasurer(cacheSize = 32)
    CompositionLocalProvider(LocalPanelMeasurer provides m, content = content)
}

/** [PanelText]'s last measure, kept on its node (plain fields: drawing reads them, nothing recomposes). Made again when the
 *  role, the line budget, the alignment, the width rule, the measurer or the sense change (phase B review: a cached
 *  2-line fit kept after the budget fell to 1 pushed a two-press tile's "Press again" out of the tile). */
private class PanelTextFit {
    var room = -1
    var fontScale = 0f
    var gen = -1
    var candidates: List<String>? = null
    var widest: String? = null
    /** 1.5.1 (panel polish round 2, A1): the group it was fitted with, and that group's shared scale (NaN: not yet). */
    var group: List<String>? = null
    var groupScale = Float.NaN
    /** The number path's fit, chosen on [widest] (null: none, or the text ladder). */
    var number: Fit? = null
    /** The card's shared hero scale it was made at ([HeroShare]; 1 = none). */
    var cap = 1f
    var l: TextLayoutResult? = null
    /** What the last draw drew (null: never drawn yet, so a first layout needs no redraw). */
    var drawn: TextLayoutResult? = null
    var clip = false
    var x = 0f
    var y = 0f
}

/** [base] shrunk by [scale], aligned [align], ready for [two] lines (hyphens, paragraph breaks). */
private fun scaled(base: TextStyle, scale: Float, align: TextAlign, two: Boolean, balanced: Boolean = false): TextStyle =
    if (scale == 1f && align == TextAlign.Start && !two) base
    // 1.5.1 (panel polish round 4, B): [balanced] two lines (a seat's name): the lines evened out, never one word alone
    else if (two && balanced) base.copy(fontSize = base.fontSize * scale, letterSpacing = base.letterSpacing * scale, textAlign = align,
        hyphens = Hyphens.None, lineBreak = LineBreak.Heading)
    else base.copy(fontSize = base.fontSize * scale, letterSpacing = base.letterSpacing * scale, textAlign = align,
        hyphens = if (two) Hyphens.Auto else Hyphens.None, lineBreak = if (two) LineBreak.Paragraph else LineBreak.Simple)

/**
 * The fit ladder on screen. [candidates] = whole catalogue entries in English, longest first
 * (each goes through tr). [widest] (numbers only) = the widest value this slot can show: the fit is chosen on it, so the
 * number never jumps. The number path holds only while the value shown fits at that scale ([TextFit.holds]); else (the
 * widest would clip at the floor, or a word or a longer value is shown) the candidates take the text ladder and end in
 * "…": never clipped mid-letter. Null [widest] = the text ladder.
 * ONE layout node: measured in the layout phase, cached by (width, candidates, font scale, language), drawn with drawText;
 * a new layout of the same size redraws it ([redraw]: the layout phase alone would not). Width = the room with
 * [fillWidth] or an [align] other than Start, else the text's own. TalkBack reads the first candidate.
 * Reports FirstBaseline and LastBaseline (a hero's unit aligns on it).
 * 1.5.1 (panel polish B2): [unitColor] (a number role: HERO, HERO_LARGE, NUMBER) = the reading's unit runs drawn smaller in
 * that colour ([unitText]; "°" stays in the number); a number role under [PanelSlots] with a widest shares the card's one
 * hero scale ([HeroShare]: never larger than the smallest fitted hero of the card). A single line taller than a tight slot
 * (the ring's 14 dp caption) stays centred on it.
 */
@Composable
internal fun PanelText(
    candidates: List<String>, role: TextRole, color: Color, modifier: Modifier = Modifier,
    lines: Int = 1, widest: String? = null, align: TextAlign = TextAlign.Start, fillWidth: Boolean = false,
    unitColor: Color = Color.Unspecified, floor: Float? = null, group: List<String>? = null, twoFirst: Boolean = false,
    balanced: Boolean = false,
) {
    val measurer = LocalPanelMeasurer.current ?: rememberTextMeasurer(cacheSize = 8)
    val sense = LocalWordSense.current
    val units = UnitRuns.styles(role) && unitColor != Color.Unspecified
    val share = if (role.number && widest != null) LocalHeroShare.current else null
    // 1.5.1 (round-3 review, finding 1): a group under a content-weighted row ([PanelWeightedRow] with its [fixed]) takes the
    // row's ONE scale; each tile's own room no longer holds every sibling's name (the tiles differ in width)
    val row = if (group != null) LocalRowShare.current else null
    // 1.5.1 (panel polish round 2, A3): a state's words and a reading's number in the grid take the panel's ink (lighter on a
    // dark side where the colour read under 4.5 : 1); its unit runs keep their textSecondary
    // 1.5.1 (panel polish round 4, F): NUMBER is large too (an alert's number at 3 : 1 reads louder); good news (positive)
    // keeps the 4.5 : 1 ink at every role ([TokenArgb.POSITIVE_SMALL_INK]), so an alert always outshouts Charging
    val glassNow = LocalGlass.current
    val ink = if (role in INKED) panelInk(glassNow, color, LocalPanelSurface.current != null,
        large = role in LARGE_INK && !(TokenArgb.POSITIVE_SMALL_INK && color == glassNow.positive)) else color
    val kept = remember(role, lines, align, fillWidth, measurer, sense, units, twoFirst, balanced) { PanelTextFit() }
    val redraw = remember { mutableIntStateOf(0) }
    val talk = candidates.firstOrNull().orEmpty()
    val policy = remember(candidates, role, lines, widest, align, fillWidth, measurer, sense, unitColor, share, floor, group, row, twoFirst, balanced) {
        MeasurePolicy { _, c ->
            val room = if (c.hasBoundedWidth) c.maxWidth else Constraints.Infinity
            val gen = LangState.gen.intValue
            val fs = fontScale
            val cap = share?.scale?.floatValue ?: row?.scale?.floatValue ?: 1f
            val base = PanelType.styles(fs)[role.ordinal]
            val bounded = if (c.hasBoundedWidth) Constraints(maxWidth = c.maxWidth) else Constraints()
            fun txt(s: String) = unitText(s, role, unitColor, units)
            val same = kept.room == room && kept.fontScale == fs && kept.gen == gen && kept.l != null
            if (!same || kept.candidates != candidates || kept.widest != widest || kept.cap != cap || kept.group != group) {
                var made: TextLayoutResult? = null
                if (group != null && candidates.isNotEmpty() && c.hasBoundedWidth) {
                    // 1.5.1 (panel polish round 2, A1, R1): the siblings' ONE scale, measured here (each sibling finds the same
                    // on its own: no shared state); kept while the group, the room, the font scale and the language hold
                    if (row != null) kept.groupScale = maxOf(minOf(cap, 1f), TextFit.minScale(role, fs, floor))
                    else if (!same || kept.group != group || kept.groupScale.isNaN()) {
                        val ws = group.map { t -> measurer.measure(txt(tr(t, sense)), base, maxLines = 1, softWrap = false, density = this).size.width.toFloat() }
                        kept.groupScale = TextFit.groupScale(ws, room.toFloat(), role, fs, floor)
                    }
                    val s = kept.groupScale
                    val full = measurer.measure(txt(tr(candidates.first(), sense)), base, maxLines = 1, softWrap = false, density = this).size.width.toFloat()
                    val f = TextFit.groupFit(full, room.toFloat(), s)
                    made = measurer.measure(txt(tr(candidates.first(), sense)), scaled(base, s, align, false),
                        overflow = if (f.ending == Fit.Ending.ELLIPSIS) TextOverflow.Ellipsis else TextOverflow.Clip, softWrap = false,
                        maxLines = 1, constraints = bounded, density = this)
                } else if (widest != null && candidates.isNotEmpty()) {
                    // the number path: the fit chosen once on the widest value (every value reuses its scale)
                    if (!same || kept.widest != widest || kept.number == null) {
                        val w = measurer.measure(txt(tr(widest, sense)), base, maxLines = 1, softWrap = false, density = this).size.width.toFloat()
                        kept.number = TextFit.fit(listOf(w), room.toFloat(), role, fs, 1, number = true)
                    }
                    val full = measurer.measure(txt(tr(candidates.first(), sense)), base, maxLines = 1, softWrap = false, density = this).size.width.toFloat()
                    val nf = kept.number!!
                    if (TextFit.holds(nf, full, room.toFloat()))
                        made = measurer.measure(txt(tr(candidates.first(), sense)), scaled(base, minOf(nf.scale, cap), align, false), maxLines = 1, softWrap = false, density = this)
                } else kept.number = null
                if (made == null) {
                    // the text ladder: the first candidate that fits, then shrink, then two lines, then "…"
                    val widths = candidates.map { t -> measurer.measure(txt(tr(t, sense)), base, maxLines = 1, softWrap = false, density = this).size.width.toFloat() }
                    val wraps: ((Int, Float) -> Boolean)? = if (lines >= 2 && c.hasBoundedWidth) { i, s ->
                        !measurer.measure(txt(tr(candidates[i], sense)), scaled(base, s, align, true, balanced), maxLines = 2, constraints = bounded, density = this).hasVisualOverflow
                    } else null
                    val f = if (candidates.isEmpty()) Fit(0, 1f, 1, Fit.Ending.NONE)
                        else TextFit.fit(widths, room.toFloat(), role, fs, lines, number = false, wraps = wraps, floor = floor, twoFirst = twoFirst)
                    val ell = f.ending == Fit.Ending.ELLIPSIS
                    val st = scaled(base, f.scale, align, f.lines > 1, balanced)
                    made = measurer.measure(txt(tr(candidates.getOrElse(f.candidate) { "" }, sense)), st, overflow = if (ell) TextOverflow.Ellipsis else TextOverflow.Clip, softWrap = f.lines > 1, maxLines = f.lines, constraints = bounded, density = this)
                }
                kept.l = made; kept.candidates = candidates; kept.widest = widest; kept.cap = cap; kept.group = group
                if (kept.drawn != null) redraw.intValue++
            }
            kept.room = room; kept.fontScale = fs; kept.gen = gen
            val l = kept.l!!
            val wide = (fillWidth || align != TextAlign.Start) && c.hasBoundedWidth
            val w = (if (wide) c.maxWidth else minOf(l.size.width, room)).coerceIn(c.minWidth, c.maxWidth)
            val h = l.size.height.coerceIn(c.minHeight, c.maxHeight)
            val clip = l.size.width > w
            val x = when (align) {
                TextAlign.Center -> (w - l.size.width) / 2f
                TextAlign.End, TextAlign.Right -> (w - l.size.width).toFloat()
                else -> 0f
            }.coerceAtLeast(0f)
            // 1.5.1 (panel polish B2): one line in a slot shorter than its line (the ring's 14 dp caption) stays centred on it
            val y = ((h - l.size.height) / 2f).let { if (l.lineCount == 1) it else it.coerceAtLeast(0f) }
            if (clip != kept.clip || x != kept.x || y != kept.y) { kept.clip = clip; kept.x = x; kept.y = y; if (kept.drawn != null) redraw.intValue++ }
            layout(w, h, mapOf(FirstBaseline to (y + l.firstBaseline).roundToInt(), LastBaseline to (y + l.lastBaseline).roundToInt())) {}
        }
    }
    Layout(modifier.semantics { contentDescription = tr(talk, sense) }.drawBehind {
        if (redraw.intValue < 0) return@drawBehind                       // read: a new layout of the same size redraws
        val l = kept.l ?: return@drawBehind
        kept.drawn = l
        if (kept.clip) clipRect(0f, -size.height, size.width, size.height * 2f) { drawText(l, color = ink, topLeft = Offset(kept.x, kept.y)) }
        else drawText(l, color = ink, topLeft = Offset(kept.x, kept.y))
    }, policy)
}

/** One text ([text] is one whole catalogue entry): [PanelText] with that one candidate. */
@Composable
internal fun PanelText(text: String, role: TextRole, color: Color, modifier: Modifier = Modifier,
                       lines: Int = 1, widest: String? = null, align: TextAlign = TextAlign.Start, fillWidth: Boolean = false,
                       unitColor: Color = Color.Unspecified, floor: Float? = null, group: List<String>? = null, twoFirst: Boolean = false,
                       balanced: Boolean = false) {
    val one = remember(text) { listOf(text) }
    PanelText(one, role, color, modifier, lines, widest, align, fillWidth, unitColor, floor, group, twoFirst, balanced)
}

/** 1.5.1 (panel polish round 2, A3): the roles whose colour is a state's or a reading's (drawn through [panelInk]). */
private val INKED = setOf(TextRole.STATE, TextRole.HERO, TextRole.HERO_LARGE, TextRole.NUMBER, TextRole.RING)

/** 1.5.1 (panel polish round 3, item 3; round 4, F): the roles drawn as large text (3 : 1 ink): the heroes and, round 4, the
 *  2x2 cells' NUMBER (20 sp SemiBold). To revert NUMBER alone, take it out of this set. */
internal val LARGE_INK = setOf(TextRole.HERO, TextRole.HERO_LARGE, TextRole.NUMBER)

/** 1.5.1 (panel polish round 2, A3): [color] as coloured text in the grid ([grid]): on a dark side, lightened until it reads
 *  at 4.5 : 1 on the lightest card patch ([TokenArgb.panelInk]; any look: Glass light, the DARK tint, Plain); textPrimary and
 *  every colour that reads already come back unchanged; outside the grid, or on a light side, [color] itself. Marks (bars,
 *  rings, dots, wells, lines) never take it. Pure but for the cache. */
internal fun panelInk(g: GlassColors, color: Color, grid: Boolean = true, large: Boolean = false): Color {
    if (!grid || !g.dark || !color.isSpecified) return color
    val c = TokenArgb.of(color.toArgb())
    // 1.5.1 (panel polish round 3, item 3): a hero (28 or 36 sp) is large text: 3 : 1 ([TokenArgb.INK_TARGET_LARGE])
    val out = TokenArgb.panelInk(c, true, large)
    return if (out == c) color else Color(out)
}

/** 1.5.1 (panel polish B2): a card's ONE hero scale. [PanelSlots] (with a widest) sets it in its measure, on the
 *  card's widest hero in one slot's width, before its slots are measured; every number [PanelText] with a widest under it is
 *  drawn no larger (a state: a slot whose number was measured before a change is measured again). */
internal class HeroShare {
    val scale: MutableFloatState = mutableFloatStateOf(1f)
}

internal val LocalHeroShare = staticCompositionLocalOf<HeroShare?> { null }

/** 1.5.1 (round-3 review, finding 1): a content-weighted row's ONE name scale ([TextFit.rowScale]), set by [PanelWeightedRow]
 *  in its measure before its tiles are measured; a grouped [PanelText] under it draws at it (its floor kept). Null = none
 *  (the group finds its scale in its own room, as with equal tiles). */
internal val LocalRowShare = staticCompositionLocalOf<HeroShare?> { null }

/**
 * 1.5.1 (panel polish B2): a reading as ONE text in ONE [PanelText] node: [reading] is the finished text of a whole
 * catalogue template ("58°", "64 %", "−9.6 W", "212 GB", "1 h 23 min", "58 FPS"), its unit runs drawn small in textSecondary,
 * "°" inline at the hero's size in [color]. [widest] = the widest reading of this slot, its unit included ("100°", "100 %",
 * "−19.9 W"): the fit is chosen on it (and the card's [HeroShare] under [PanelSlots]). [word] = a word in the number's slot
 * (the fan's mode, "Idle", "Charging"): Body text in the hero's line ([HERO_WORD_QUIET]), [words] its whole entries longest
 * first (else [reading] alone), no widest, no unit styling. [trailing] = a 16 dp icon after the
 * reading (the charging bolt) in [trailingColor]. A null [reading] (not read yet) = the hero placeholder ([PanelLoading]);
 * still null 5 s after it first showed ([rememberGaveUp]): "No reading", a caption in textTertiary in the hero's line, laid
 * out like any text (it fits its slot, "…" else; centred where the slot centres it).
 */
/** 1.5.1 (device pass): a word in a number's slot is Body text in the hero's line, never the hero's style. Set false to
 *  revert (the word at the hero's size). */
internal const val HERO_WORD_QUIET = true

@Composable
internal fun PanelHero(reading: String?, color: Color, widest: String, modifier: Modifier = Modifier,
                       role: TextRole = TextRole.HERO, word: Boolean = false, trailing: ImageVector? = null,
                       trailingColor: Color = color, words: List<String>? = null) {
    val g = LocalGlass.current
    if (reading == null) {
        if (rememberGaveUp(LocalPanelGate.current)) Box(modifier.height(PanelType.lineDp(role).dp), contentAlignment = Alignment.CenterStart) {
            PanelText(NO_READING, TextRole.CAPTION, g.textTertiary)
        }
        else PanelLoading(role, PanelLook.PH_HERO_W, modifier)
        return
    }
    // 1.5.1 (device pass, Details 4x1: "No game" at the hero's size): a word never takes the hero / number style. It is
    // Body text in [color] in the hero's line (its height kept, so nothing jumps when a number comes), as "No reading" is
    if (word && HERO_WORD_QUIET) {
        Row(modifier.height(PanelType.lineDp(role).dp), verticalAlignment = Alignment.CenterVertically) {
            PanelText(words ?: listOf(reading), TextRole.BODY, color, if (trailing == null) Modifier else Modifier.weight(1f, fill = false))
            if (trailing != null) {
                Spacer(Modifier.width(PanelLook.BOLT_GAP))
                Icon(trailing, null, tint = trailingColor, modifier = Modifier.size(PanelLook.BOLT))
            }
        }
        return
    }
    val unit = if (word) Color.Unspecified else g.textSecondary
    if (trailing == null) PanelText(reading, role, color, modifier, widest = if (word) null else widest, unitColor = unit)
    else Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        PanelText(reading, role, color, Modifier.weight(1f, fill = false), widest = if (word) null else widest, unitColor = unit)
        Spacer(Modifier.width(PanelLook.BOLT_GAP))
        Icon(trailing, null, tint = trailingColor, modifier = Modifier.size(PanelLook.BOLT))
    }
}

/** A level bar: a capsule on the track, filled to [fraction] (null: the track only). One draw, no children. */
@Composable
internal fun Bar(fraction: Float?, color: Color, modifier: Modifier = Modifier, height: Dp = PanelLook.BAR) {
    val g = LocalGlass.current
    val f = PanelPieceRules.share(fraction)
    Spacer(modifier.fillMaxWidth().height(height).drawBehind {
        val r = CornerRadius(size.height / 2f)
        drawRoundRect(g.track, cornerRadius = r)
        if (f > 0f) drawRoundRect(color, size = Size(size.width * f, size.height), cornerRadius = r)
    })
}

/** A 270° ring (from 135°), [stroke] wide, on the track. One draw. [centre] = what sits in the hole (the number only:
 *  the hole of the 36 dp ring is 28 dp; the unit goes in the caption). */
@Composable
internal fun Ring(fraction: Float?, color: Color, modifier: Modifier = Modifier, stroke: Dp = PanelLook.RING_STROKE_SMALL,
                  centre: (@Composable () -> Unit)? = null) {
    val g = LocalGlass.current
    val sweep = PanelPieceRules.ringSweep(fraction)
    Box(modifier.drawWithCache {
        val w = stroke.toPx()
        val line = Stroke(w, cap = StrokeCap.Round)
        val tl = Offset(w / 2f, w / 2f)
        val sz = Size(size.width - w, size.height - w)
        onDrawBehind {
            drawArc(g.track, PanelLook.RING_START, PanelLook.RING_SWEEP, false, tl, sz, style = line)
            if (sweep > 0f) drawArc(color, PanelLook.RING_START, sweep, false, tl, sz, style = line)
        }
    }, contentAlignment = Alignment.Center) { centre?.invoke() }
}

/** The Small (1x1) ring cell (1.5.1 panel polish B2): a 36 dp ring with [number] only inside (13 sp Medium,
 *  tabular: the RING role), a 2 dp gap, ONE caption line of 14 dp (36 + 2 + 14 = 52 of 59 dp). A null [number] = the
 *  placeholder in the hole. */
@Composable
internal fun RingCell(fraction: Float?, number: String?, widest: String, caption: List<String>, color: Color) {
    val g = LocalGlass.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Ring(fraction, color, Modifier.size(PanelLook.RING_SMALL)) {
            if (number == null) PanelLoading(TextRole.RING, RING_LOADING)
            else PanelText(number, TextRole.RING, g.textPrimary, Modifier.width(RING_HOLE), widest = widest, align = TextAlign.Center)
        }
        Spacer(Modifier.height(PanelLook.RING_GAP))
        if (caption.isNotEmpty()) PanelText(caption, TextRole.CAPTION, g.textTertiary, Modifier.height(PanelLook.RING_CAPTION),
            align = TextAlign.Center, fillWidth = true)
    }
}

/** The 36 dp ring's hole (36 - 2 x 4 dp of stroke), its placeholder. */
private val RING_HOLE = 28.dp
private val RING_LOADING = 20.dp

/** [level] of [max] dots lit (6 dp, 3 dp apart) in [color]; level < 0 = not read: nothing drawn. At 0 the first dot still
 *  takes [color] (#13's danger: the empty level shows red, not four grey dots), as a ring ([PanelPieceRules.pipHollow]:
 *  review fix, an empty battery and one at 1 of 4 both showed one coloured dot, told apart by colour alone). One draw. */
@Composable
internal fun Pips(level: Int, color: Color, modifier: Modifier = Modifier, max: Int = PanelLook.PIPS) {
    val g = LocalGlass.current
    val lit = PanelPieceRules.pipsLit(level, max)
    Spacer(modifier.size(width = PanelLook.PIP * max + PanelLook.PIP_GAP * (max - 1), height = PanelLook.PIP).drawBehind {
        if (level < 0) return@drawBehind
        val d = PanelLook.PIP.toPx()
        val step = d + PanelLook.PIP_GAP.toPx()
        val ring = PanelLook.PIP_RING.toPx()
        for (i in 0 until max) {
            val at = Offset(d / 2f + i * step, d / 2f)
            if (PanelPieceRules.pipHollow(i, level)) drawCircle(color, (d - ring) / 2f, at, style = Stroke(ring))
            else drawCircle(if (PanelPieceRules.pipColoured(i, level, max)) color else g.track, d / 2f, at)
        }
    })
}

/** #13, 1.5.1 (panel polish B2, decision b): a level's colour, in this order: not read (null) = textTertiary; plugged or
 *  charging = positive (charging beats low: a low battery on its charger is never red); at or under [PanelLook.VERY_LOW]
 *  danger; at or under [PanelLook.LOW] warn; else [normal] (a number: textPrimary; a readout bar: textSecondary, neutral, it is
 *  not a slider). Colour is never the only signal: the caption says it too. Pure. */
internal fun levelColour(g: GlassColors, pct: Int?, charging: Boolean, normal: Color): Color = when {
    pct == null -> g.textTertiary
    charging -> g.positive
    pct <= PanelLook.VERY_LOW -> g.danger
    pct <= PanelLook.LOW -> g.warn
    else -> normal
}

/** 1.5.1 (panel polish B2): free storage's colour: under [STORAGE_DANGER] of the total danger, under [STORAGE_LOW]
 *  warn, else [normal] (neutral); unknown (no total) = [normal]. Pure (PanelColourRulesTest). */
internal fun storageColour(g: GlassColors, free: Float?, total: Float?, normal: Color): Color = when (storageLevel(free, total)) {
    2 -> g.danger; 1 -> g.warn; else -> normal
}

/** Free storage's alert level: 0 normal (or unknown), 1 low (under 10 % of the total free), 2 very low (under 5 %). Pure. */
internal fun storageLevel(free: Float?, total: Float?): Int {
    if (free == null || total == null || total <= 0f) return 0
    val share = free / total
    return when { share < STORAGE_DANGER -> 2; share < STORAGE_LOW -> 1; else -> 0 }
}

internal const val STORAGE_LOW = 0.10f
internal const val STORAGE_DANGER = 0.05f

/** The title row: a 16 dp icon, the name (Kicker, one line, "…"), an optional [status] at the right. 16 dp tall, then the
 *  6 dp gap. */
@Composable
internal fun PanelTitleRow(icon: ImageVector, title: String, status: (@Composable () -> Unit)? = null) {
    val g = LocalGlass.current
    Row(Modifier.fillMaxWidth().padding(bottom = PanelLook.AFTER_TITLE).height(PanelLook.TITLE_ROW),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TITLE_GAP)) {
        Icon(icon, null, tint = g.textSecondary, modifier = Modifier.size(PanelLook.TITLE_ICON))
        PanelText(title, TextRole.KICKER, g.textSecondary, Modifier.weight(1f))
        status?.invoke()
    }
}

private val TITLE_GAP = 6.dp

/** The one-row block's two reference baselines in px, at this font scale and density: the "0" of the HERO style in its 32 dp
 *  line, the "0" of the CAPTION style in its 16 dp line. Measured once per font scale (one cached pair; the UI
 *  thread only) with the panel's measurer. */
private object BlockBaselines {
    private var scale = Float.NaN
    private var dens = Float.NaN
    private var hero = 0
    private var caption = 0

    fun of(m: TextMeasurer, d: androidx.compose.ui.unit.Density): IntArray {
        if (d.fontScale != scale || d.density != dens) {
            val st = PanelType.styles(d.fontScale)
            hero = m.measure(BASELINE_PROBE, st[TextRole.HERO.ordinal], maxLines = 1, softWrap = false, density = d).firstBaseline.roundToInt()
            caption = m.measure(BASELINE_PROBE, st[TextRole.CAPTION.ordinal], maxLines = 1, softWrap = false, density = d).firstBaseline.roundToInt()
            scale = d.fontScale; dens = d.density
        }
        return intArrayOf(hero, caption)
    }
}

/**
 * 1.5.1 (panel polish B2): the one-row block, ONE layout node. Anchored at the top (never centred
 * by its own line count): line A (32 dp, the hero line), 4 dp, line B (16 dp, the caption line), then, with a [bar], the bar
 * zone (3 dp, a 4 dp bar). Whatever is on line A that has a first baseline (a hero, a Value, a Body, a row holding one) sits
 * with it on the hero's reference baseline; line B on the caption's: first and second baselines line up across every one-row
 * card of a row. Something without a baseline (a picture) is centred in its line. [centred]: each line centred across (1x1
 * cards and tiles only); else left-aligned. The block takes the full width it is given.
 * Review fixes (phase B2): [inner] = the block inside a filled inner control of its height (Sound's switches, Performance's
 * row-high parts): the two lines' own heights, [PanelLook.INNER_GAP] apart, centred as a pair in it (on the card's baselines
 * the text sat at the well's bottom edge, its descenders 1.6 dp above it). [pictureA] = line A is a picture holding a small
 * text (Controllers' badges and dots): centred in its line, never on the hero's baseline (it sat 4 dp low).
 */
@Composable
internal fun PanelBlock(modifier: Modifier = Modifier, centred: Boolean = false, lineB: (@Composable () -> Unit)? = null,
                        bar: (@Composable () -> Unit)? = null, inner: Boolean = false, pictureA: Boolean = false,
                        lineA: @Composable () -> Unit) {
    val measurer = LocalPanelMeasurer.current ?: rememberTextMeasurer(cacheSize = 4)
    Layout(contents = listOf(lineA, lineB ?: {}, bar ?: {}), modifier = modifier) { (a, b, z), c ->
        val ref = BlockBaselines.of(measurer, this)
        val lineA = PanelLook.LINE_A.roundToPx()
        val lineBh = PanelLook.LINE_B.roundToPx()
        val gap = PanelLook.LINE_GAP.roundToPx()
        val barTop = lineA + gap + lineBh + PanelLook.BAR_GAP.roundToPx()
        val room = Constraints(maxWidth = if (c.hasBoundedWidth) c.maxWidth else Constraints.Infinity)
        val pa = a.map { it.measure(room.copy(maxHeight = lineA)) }
        val pb = b.map { it.measure(room.copy(maxHeight = lineBh)) }
        val pz = z.map { it.measure(room.copy(maxHeight = PanelLook.BAR.roundToPx())) }
        val w = if (c.hasBoundedWidth) c.maxWidth else maxOf(pa.maxOfOrNull { it.width } ?: 0, pb.maxOfOrNull { it.width } ?: 0)
        val tall = if (pz.isNotEmpty()) barTop + PanelLook.BAR.roundToPx() else lineA + gap + lineBh
        val h = tall.coerceIn(c.minHeight, c.maxHeight)
        fun x(p: Placeable) = if (centred) (w - p.width) / 2 else 0
        fun y(p: Placeable, top: Int, line: Int, base: Int): Int {
            val fb = p[FirstBaseline]
            return if (fb == androidx.compose.ui.layout.AlignmentLine.Unspecified) top + (line - p.height) / 2 else top + base - fb
        }
        if (inner) {
            val ha = pa.maxOfOrNull { it.height } ?: 0
            val hb = pb.maxOfOrNull { it.height } ?: 0
            val ig = if (pb.isEmpty() || pa.isEmpty()) 0 else PanelLook.INNER_GAP.roundToPx()
            val top = ((h - ha - ig - hb) / 2).coerceAtLeast(0)
            return@Layout layout(w.coerceIn(c.minWidth, c.maxWidth), h) {
                pa.forEach { it.place(x(it), top + (ha - it.height) / 2) }
                pb.forEach { it.place(x(it), top + ha + ig + (hb - it.height) / 2) }
            }
        }
        layout(w.coerceIn(c.minWidth, c.maxWidth), h) {
            pa.forEach { it.place(x(it), if (pictureA) (lineA - it.height) / 2 else y(it, 0, lineA, ref[0])) }
            pb.forEach { it.place(x(it), y(it, lineA + gap, lineBh, ref[1])) }
            pz.forEach { it.place(x(it), barTop) }
        }
    }
}

/** Up to [PanelLook.MAX_SLOTS] equal slots, 8 dp apart, a 1 dp divider (the track, inset 8 dp) in each gap. ONE layout
 *  node; the dividers are drawn behind it. 1.5.1 (panel polish B2): each slot is anchored at the top and left-aligned (a
 *  [PanelBlock] in each lines up); with [widest] (the card's widest hero, its unit included, in [role]), every hero under it
 *  shares ONE scale: the one that fits [widest] in a slot ([HeroShare]). [filled] = how many slots hold something (a short
 *  last row of a grid keeps its columns): no divider after the last of them. */
/**
 * 1.5.1 (panel polish round 3, item 6a): slots weighted by what they hold. [needs] = each slot's need, [total] = the room
 * (the gaps taken out), [min] = a slot's least width when the room is short. Every need within an equal share: equal widths
 * (the look before); the needs fit together: each its need plus an equal share of what is left; else water-filled from the
 * smallest need up (each at most what is left over the slots left), so the longest name gets the rest; there an empty slot
 * (a need of 0) gets nothing. Widths in the needs' order. Pure (PanelPolishRound3Test).
 */
internal object SlotSplit {
    /** Set false to revert to equal slots everywhere ([PanelSlots]' needs and [PanelWeightedRow] ignored). */
    const val BY_CONTENT = true
    val MIN = 64.dp

    fun widths(needs: List<Float>, total: Float, min: Float): List<Float> {
        val n = needs.size
        if (n == 0) return emptyList()
        val equal = total / n
        if (needs.all { it <= equal }) return List(n) { equal }
        val sum = needs.sum()
        if (sum <= total) { val extra = (total - sum) / n; return needs.map { it + extra } }
        val out = FloatArray(n)
        var remaining = total
        var left = n
        for (i in needs.indices.sortedBy { needs[it] }) {
            // round-3 review (finding 6): an empty slot (no need) takes nothing when the room is short, never [min]
            val w = if (needs[i] <= 0f) 0f else minOf(maxOf(needs[i], min), remaining / left).coerceAtLeast(0f)
            out[i] = w; remaining -= w; left--
        }
        return out.toList()
    }

    /** 1.5.1 (panel polish round 4, B): the needs to split by: every slot on one line ([one]) when they fit [total]
     *  together; else the slots that can take two lines ([two] smaller than [one]) take them one by one, the longest
     *  one-line need first, until the needs fit; still too long: every such slot on two lines ([widths] then water-fills,
     *  a name ends in "…" as before). A slot whose [two] is not smaller (a low seat: one line under its word) never swaps.
     *  Pure (PanelPolishRound4Test). */
    fun pick(one: List<Float>, two: List<Float>, total: Float): List<Float> {
        if (one.sum() <= total || two.size != one.size) return one
        val out = one.toMutableList()
        for (i in one.indices.filter { two[it] < one[it] }.sortedByDescending { one[it] }) {
            out[i] = two[i]
            if (out.sum() <= total) return out
        }
        return out
    }

    /** 1.5.1 (panel polish round 4, B): [ws] (px) as whole pixels that add up to [room]: each rounded UP (a one-line need
     *  never wraps by a pixel), the excess taken back one pixel at a time from the slot with the most room over its [needs]
     *  (px). Pure (PanelPolishRound4Test). */
    fun wholePx(ws: List<Float>, needs: List<Float>, room: Int): IntArray {
        val out = IntArray(ws.size) { kotlin.math.ceil(ws[it] - 1e-3f).toInt().coerceAtLeast(0) }
        var over = out.sum() - room
        while (over > 0) {
            var k = -1; var best = Float.NEGATIVE_INFINITY
            for (i in out.indices) { val slack = out[i] - needs.getOrElse(i) { 0f }; if (out[i] > 0 && slack > best) { best = slack; k = i } }
            if (k < 0) break
            out[k]--; over--
        }
        if (over < 0 && out.isNotEmpty()) out[out.lastIndex] += -over
        return out
    }
}

/** 1.5.1 (panel polish round 3, item 6d): children side by side in ONE layout node, [gap] apart, their widths from [SlotSplit]
 *  on [needs] (equal when [SlotSplit.BY_CONTENT] is off or the needs do not match the children); each child its own height
 *  (the row as tall as the tallest). App pairs' rows of tiles.
 *  Round-3 review (finding 1): [fixed] = the part of each need that is not its name (icons, padding): the row then sets its
 *  names' ONE scale ([TextFit.rowScale] over each tile's room for its name; [LocalRowShare]) before its tiles are measured,
 *  so a short name in a narrow tile never draws smaller than the long one beside it (at font scale 1.1 they did). Null, or
 *  the widths not weighted: none (equal tiles share a scale by themselves). */
@Composable
internal fun PanelWeightedRow(needs: List<Dp>, gap: Dp, modifier: Modifier = Modifier, fixed: Dp? = null, content: @Composable () -> Unit) {
    val share = remember { HeroShare() }
    val weighted = fixed != null && SlotSplit.BY_CONTENT
    Layout({ CompositionLocalProvider(LocalRowShare provides (if (weighted) share else null), content = content) }, modifier) { ms, c ->
        val total = if (c.hasBoundedWidth) c.maxWidth else 0
        val g = gap.roundToPx()
        val room = (total - g * (ms.size - 1)).coerceAtLeast(0)
        val ws = slotWidths(needs, ms.size, room, this)
        if (weighted && needs.size == ms.size) {
            val f = fixed!!.toPx()
            val s = TextFit.rowScale(ws.map { it - f }, needs.map { it.toPx() - f })
            if (share.scale.floatValue != s) share.scale.floatValue = s
        }
        val ps = ms.mapIndexed { i, m -> m.measure(androidx.compose.ui.unit.Constraints(minWidth = ws[i], maxWidth = ws[i], maxHeight = c.maxHeight)) }
        val h = (ps.maxOfOrNull { it.height } ?: 0).coerceIn(c.minHeight, c.maxHeight)
        layout(total, h) {
            var x = 0
            ps.forEach { p -> p.place(x, 0); x += p.width + g }
        }
    }
}

/** [count] slot widths in px over [room] px: [SlotSplit] on [needs] (dp), else equal; the last slot takes the rounding.
 *  1.5.1 (panel polish round 4, B): with [tight] (each slot's need on two lines), [SlotSplit.pick] first (one line while
 *  the needs fit), and every width a whole pixel rounded up ([SlotSplit.wholePx]). */
private fun slotWidths(needs: List<Dp>?, count: Int, room: Int, d: androidx.compose.ui.unit.Density, tight: List<Dp>? = null): IntArray {
    val n = count.coerceAtLeast(1)
    if (!SlotSplit.BY_CONTENT || needs == null || needs.size != count) return IntArray(count) { room / n }
    val px = with(d) { needs.map { it.toPx() } }
    val used = if (tight != null && tight.size == count) SlotSplit.pick(px, with(d) { tight.map { it.toPx() } }, room.toFloat()) else px
    val ws = with(d) { SlotSplit.widths(used, room.toFloat(), SlotSplit.MIN.toPx()) }
    return SlotSplit.wholePx(ws, used, room)
}

@Composable
internal fun PanelSlots(count: Int, modifier: Modifier = Modifier, filled: Int = count, widest: String? = null,
                        role: TextRole = TextRole.HERO, needs: List<Dp>? = null, tight: List<Dp>? = null,
                        slot: @Composable (Int) -> Unit) {
    val g = LocalGlass.current
    val n = count.coerceIn(1, PanelLook.MAX_SLOTS)
    val lines = (filled.coerceIn(1, n) - 1)
    val xs = remember { FloatArray(PanelLook.MAX_SLOTS) }
    val share = remember { HeroShare() }
    val measurer = LocalPanelMeasurer.current ?: rememberTextMeasurer(cacheSize = 4)
    val sense = LocalWordSense.current
    val unit = g.textSecondary
    Layout(content = {
        CompositionLocalProvider(LocalHeroShare provides (if (widest != null) share else null)) { repeat(n) { i -> Box { slot(i) } } }
    }, modifier = modifier.drawBehind {
        val inset = PanelLook.DIVIDER_INSET.toPx()
        val w = PanelLook.DIVIDER.toPx()
        if (size.height > 2 * inset) for (i in 0 until lines) drawRect(g.track, Offset(xs[i] - w / 2f, inset), Size(w, size.height - 2 * inset))
    }) { ms, c ->
        val gap = PanelLook.COL_GAP.roundToPx()
        val total = if (c.hasBoundedWidth) c.maxWidth else 0
        val each = ((total - gap * (ms.size - 1)) / ms.size.coerceAtLeast(1)).coerceAtLeast(0)
        // 1.5.1 (panel polish round 3, item 6b): with [needs], slots weighted by content ([SlotSplit]); null = equal (as before)
        // 1.5.1 (panel polish round 4, B): with [tight], one line first ([SlotSplit.pick])
        val ws = if (needs != null && SlotSplit.BY_CONTENT) slotWidths(needs, ms.size, (total - gap * (ms.size - 1)).coerceAtLeast(0), this, tight)
            else IntArray(ms.size) { each }
        if (widest != null) {
            @Suppress("UNUSED_VARIABLE") val gen = LangState.gen.intValue      // a new language: measured again
            val st = PanelType.styles(fontScale)[role.ordinal]
            val wide = measurer.measure(unitText(tr(widest, sense), role, unit, UnitRuns.styles(role)), st, maxLines = 1, softWrap = false, density = this).size.width.toFloat()
            // the card's one hero scale fits the narrowest slot
            val s = TextFit.fit(listOf(wide), (ws.minOrNull() ?: each).toFloat(), role, fontScale, 1, number = true).scale
            if (share.scale.floatValue != s) share.scale.floatValue = s
        }
        val ps = ms.mapIndexed { i, m -> m.measure(androidx.compose.ui.unit.Constraints(minWidth = ws[i], maxWidth = ws[i], maxHeight = c.maxHeight)) }
        val h = (ps.maxOfOrNull { it.height } ?: 0).coerceIn(c.minHeight, c.maxHeight)
        layout(total, h) {
            var x = 0
            ps.forEachIndexed { i, p ->
                if (i > 0) xs[i - 1] = x - gap / 2f
                p.place(x, 0)
                x += p.width + gap
            }
        }
    }
}

/** Empty: a 20 dp muted icon and one text (Body, textTertiary; [lines] 1 in a one-row widget, 2 in a two-row one). The card
 *  stays fully visible. 1.5.1 (panel polish B2): [icon] null = the text alone; [centred] = centred across (a 1x1, a frame). */
@Composable
internal fun PanelEmpty(icon: ImageVector?, text: String, lines: Int = 1, modifier: Modifier = Modifier, centred: Boolean = false) {
    val one = remember(text) { listOf(text) }
    PanelEmpty(icon, one, lines, modifier, centred)
}

/** [PanelEmpty] with its text's candidates (whole entries, longest first: the long text, then its short form). */
@Composable
internal fun PanelEmpty(icon: ImageVector?, candidates: List<String>, lines: Int = 1, modifier: Modifier = Modifier,
                        centred: Boolean = false) {
    val g = LocalGlass.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centred) Arrangement.spacedBy(PanelLook.COL_GAP, Alignment.CenterHorizontally) else Arrangement.spacedBy(PanelLook.COL_GAP)) {
        if (icon != null) Icon(icon, null, tint = g.textTertiary, modifier = Modifier.size(PanelLook.EMPTY_ICON))
        // 1.5.1 (panel polish round 4, D): with two lines, the named text on two lines before a shorter one on one line
        PanelText(candidates, TextRole.BODY, g.textTertiary, Modifier.weight(1f, fill = !centred), lines = lines,
            align = if (centred) TextAlign.Center else TextAlign.Start, twoFirst = lines >= 2)
    }
}

/**
 * 1.5.1 (panel polish B2): a graph's frame, so nothing jumps between states. 1.5.1 (panel polish round 2, A8,
 * rule R4): EMPTY = no wash, a 1 dp hairline of the track along its bottom, [message] (whole entries, longest first) centred
 * in it on one line (Body, textTertiary); LOADING ([loading]) = the 12 % wash, after the panel's 300 ms gate. Never a dashed
 * line (it promised a reading). One draw and at most one text.
 */
@Composable
internal fun PanelGraphFrame(modifier: Modifier = Modifier, loading: Boolean = false, message: List<String>? = null) {
    val g = LocalGlass.current
    val gate = if (loading) LocalPanelGate.current else null
    val wash = g.textPrimary.copy(alpha = PanelLook.FRAME_WASH)
    val hair = g.track
    Box(modifier.drawWithCache {
        val r = CornerRadius(PanelLook.FRAME_RADIUS.toPx())
        val line = FRAME_LINE.toPx()
        onDrawBehind {
            if (loading) {
                if (gate != null && gate.phase.intValue == PanelGate.HIDDEN) return@onDrawBehind
                drawRoundRect(wash, cornerRadius = r)
            } else drawRect(hair, Offset(0f, size.height - line), Size(size.width, line))
        }
    }, contentAlignment = Alignment.Center) {
        if (message != null && !loading) PanelText(message, TextRole.BODY, g.textTertiary, Modifier.padding(horizontal = PanelLook.COL_GAP),
            align = TextAlign.Center, fillWidth = true)
    }
}

private val FRAME_LINE = 1.dp

/** A standing divider between two parts of one card (Brightness and volume's halves): 1 dp of the track, inset 8 dp at the
 *  top and the bottom. One draw. */
@Composable
internal fun PanelDivider(modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    Spacer(modifier.fillMaxHeight().width(PanelLook.DIVIDER).drawBehind {
        val inset = PanelLook.DIVIDER_INSET.toPx()
        if (size.height > 2 * inset) drawRect(g.track, Offset(0f, inset), Size(size.width, size.height - 2 * inset))
    })
}

/** A legend's mark: an 8 dp dot of [color] (the Temperatures graphs' CPU and GPU). One draw. */
@Composable
internal fun LegendDot(color: Color) {
    Spacer(Modifier.size(PanelLook.LEGEND_DOT).drawBehind { drawCircle(color) })
}

/** 1.5.1 (panel polish B2): a placeholder's bar for [role]: a hero 44 x 24 dp, a value or number 40 x 16 dp, a
 *  caption (any other line) 60 x 10 dp. Pure. */
internal fun placeholderDp(role: TextRole): Pair<Float, Float> = when (role) {
    TextRole.HERO, TextRole.HERO_LARGE -> PanelLook.PH_HERO_W.value to PanelLook.PH_HERO_H.value
    TextRole.VALUE, TextRole.NUMBER, TextRole.RING -> PanelLook.PH_VALUE_W.value to PanelLook.PH_VALUE_H.value
    else -> PanelLook.PH_CAPTION_W.value to PanelLook.PH_CAPTION_H.value
}

/**
 * Loading: a still rounded bar on the track, sized by its role ([placeholderDp]; at most [width] wide), centred in the line
 * the text will take ([role]'s line height, [width] wide): nothing jumps when the reading comes. 1.5.1 (panel polish B2):
 * drawn only after the panel's 300 ms gate ([LocalPanelGate]). The gate is read while drawing: nothing recomposes. No
 * shimmer, no animation. (A hero still loading after its own 5 s says "No reading": [PanelHero], a text laid out in its slot.)
 */
@Composable
internal fun PanelLoading(role: TextRole, width: Dp, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    val line = PanelType.lineDp(role).dp
    val gate = LocalPanelGate.current
    val (bw, bh) = placeholderDp(role)
    Spacer(modifier.size(width, line).drawWithCache {
        val phase = gate?.phase?.intValue ?: PanelGate.SHOWN
        val w = minOf(bw.dp.toPx(), size.width)
        val h = bh.dp.toPx()
        onDrawBehind {
            if (phase != PanelGate.HIDDEN) drawRoundRect(g.track, Offset(0f, (size.height - h) / 2f), Size(w, h), CornerRadius(h / 2f))
        }
    })
}

/** What a hero still loading 5 s after it first showed says. */
internal const val NO_READING = "No reading"
/** A digit measured for the roles' first baselines ([PanelBlock]), never drawn. */
private const val BASELINE_PROBE = "0"

/** Disabled: [PanelLook.DIM] on what it is put on (the icon, the label). Never on a reason text (High contrast: colour and
 *  alpha are never the only signal). 1.5.1 (panel polish B2): the grid's disabled look is [slashed] (no alpha); this stays
 *  only for the pieces not moved to it yet. */
internal fun Modifier.dimmed(on: Boolean): Modifier = if (on) graphicsLayer { alpha = PanelLook.DIM } else this

/** 1.5.1 (panel polish B2): the disabled look's slash badge on an icon: a [PanelLook.SLASH] diagonal in [color]
 *  (the icon's textTertiary), our own drawing over it. No alpha: the card and the reason stay opaque (50 % fell to about 2 : 1
 *  over a bright game). One cached draw. */
internal fun Modifier.slashed(on: Boolean, color: Color): Modifier = if (!on) this else drawWithCache {
    val w = PanelLook.SLASH.toPx()
    val a = Offset(size.width * SLASH_FROM, size.height * SLASH_FROM)
    val b = Offset(size.width * (1f - SLASH_FROM), size.height * (1f - SLASH_FROM))
    onDrawWithContent { drawContent(); drawLine(color, a, b, w, StrokeCap.Round) }
}

private const val SLASH_FROM = 0.12f

/** The widget padding: 12 dp at the sides, 8 dp at the top and the bottom. */
internal fun Modifier.panelPadding(): Modifier = padding(horizontal = PanelLook.PAD_H, vertical = PanelLook.PAD_V)

/** The pieces' pure rules (PanelPiecesTest). */
internal object PanelPieceRules {
    /** A fraction for drawing: 0..1, NaN or null = 0. */
    fun share(fraction: Float?): Float = fraction?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0f
    /** The ring's sweep, 0..270°. */
    fun ringSweep(fraction: Float?): Float = share(fraction) * PanelLook.RING_SWEEP
    /** The pips lit: not read (< 0) = none; at most [max]. */
    fun pipsLit(level: Int, max: Int = PanelLook.PIPS): Int = level.coerceIn(0, max)
    /** Phase B review: dot [i] takes the level's colour: one of the lit ones, or the first at an empty level (0: the
     *  danger colour shows); never for a level not read (< 0). */
    fun pipColoured(i: Int, level: Int, max: Int = PanelLook.PIPS): Boolean =
        level >= 0 && (i < pipsLit(level, max) || (level == 0 && i == 0))
    /** Review fix (phase B2): at an empty level (0) its one coloured dot is a ring, a shape apart from 1 of 4's full dot. */
    fun pipHollow(i: Int, level: Int): Boolean = level == 0 && i == 0
}

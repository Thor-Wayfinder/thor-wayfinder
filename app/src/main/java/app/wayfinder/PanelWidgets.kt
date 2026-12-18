package app.wayfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassSegmentedControl
import app.wayfinder.ui.GlassSheet
import app.wayfinder.ui.GlassSwitchRow
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Sparkline
import app.wayfinder.ui.heatColour
import app.wayfinder.ui.levelColour
import app.wayfinder.ui.rateColour
import app.wayfinder.ui.rateLevel
import app.wayfinder.ui.requestAfterLayout
import app.wayfinder.ui.GlassColors
import app.wayfinder.ui.PanelEmpty
import app.wayfinder.ui.PanelHero
import app.wayfinder.ui.PanelLoading
import app.wayfinder.ui.PanelLook
import app.wayfinder.ui.PanelSlots
import app.wayfinder.ui.PanelText
import app.wayfinder.ui.PanelTitleRow
import app.wayfinder.ui.RingCell
import app.wayfinder.ui.TextRole
import app.wayfinder.ui.panelPadding
import app.wayfinder.ui.GraphScale
import app.wayfinder.ui.PanelGraphFrame
import app.wayfinder.ui.WASH_FPS
import app.wayfinder.ui.SparkBucket
import app.wayfinder.ui.storageColour
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign

/*
 * 1.5-beta3 (step P): the quick panel's widgets, built from the shared ui/ pieces and tokens only
 * (Plain-ready): the Details card you choose (Small / Full / Large), the Frame rate card (Small / Full), the Details sheet
 * (the last 10 minutes and the readouts' picker), and the readouts the header shares (moved here from QuickPanelWindow.kt).
 * Each card is focusable in the panel (phase 3): A on Details opens its sheet, A on Frame rate turns the counter on or off.
 */

/** The panel's one sampler ([PanelStats]), provided by the panel's body and the Hub's Quick panel page. */
internal val LocalPanelStats = staticCompositionLocalOf<PanelStats?> { null }

/** A [PanelStats] that runs while this composition lives. */
@Composable
internal fun rememberPanelStats(): PanelStats {
    val ctx = LocalContext.current
    val stats = remember { PanelStats(ctx.applicationContext) }
    LaunchedEffect(stats) { stats.run() }
    return stats
}

/** 1.5-beta3 final review: the hardware numbers ([PanelStats.snap]) are read while this shows them ([on]); every reader
 *  of them calls it ([PanelStats.useHardware]), so a page with none costs only the clock. */
@Composable
internal fun UseHardware(stats: PanelStats, on: Boolean = true) {
    DisposableEffect(stats, on) { if (on) stats.useHardware(true); onDispose { if (on) stats.useHardware(false) } }
}

/** A card that A opens or acts on ([onClick] null: a still card, as in Arrange). [spoken] = what TalkBack reads. 1.5-beta3
 *  (panel rework): [modifier] sizes it (a cell of the new panel: [cellModifier], the whole cell). */
@Composable
private fun CardShell(onClick: (() -> Unit)?, spoken: String, modifier: Modifier = Modifier.fillMaxWidth(), content: @Composable () -> Unit) {
    val m = modifier.semantics { contentDescription = app.wayfinder.ui.tr(spoken) }
    if (onClick == null) GlassPanel(m, radius = Radii.Card) { content() }
    else FocusableGlass(onClick = onClick, modifier = m, radius = Radii.Card, strong = false) { content() }
}

/** 1.5-beta3: in a cell ([cell] not null) a widget fills it; in the old panel it is as wide as the column. */
internal fun cellModifier(cell: CellSize?): Modifier = if (cell != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth()

/** 1.5-beta3: in a cell, [content] fills it; in the old panel drawn as it was. 1.5.1 (phase B): in a cell, the
 *  one widget padding (12 / 8). 1.5.1 (panel polish B2): anchored at the top padding (never centred by its own line
 *  count), left-aligned; centred across only in a 1x1. */
@Composable
internal fun InCell(cell: CellSize?, content: @Composable () -> Unit) {
    if (cell == null) content()
    else Box(Modifier.fillMaxSize().panelPadding(), contentAlignment = if (cell == CellSize.S1x1) Alignment.TopCenter else Alignment.TopStart) { content() }
}

// ── Details ──────────────────────────────────────────────────────────────

/** Round 8 widget, 1.5-beta3 (step P): the readouts you choose ([PanelCards.details], absent = today's six), at the card's size:
 *  Full = today's rows of three, Small = one line, Large = the first three, big and coloured by heat. [open] = A / a tap opens
 *  the Details sheet (null in Arrange). */
@Composable
internal fun DetailsCard(open: (() -> Unit)?) {
    val stats = LocalPanelStats.current ?: return
    UseHardware(stats)
    val sample = LocalWidgetSample.current          // the debug gallery's fixed values; null = live (always, in the panel)
    val items = sample?.detailsItems ?: PanelCards.details.toList()
    @Suppress("UNUSED_VARIABLE") val tick = PanelFps.tick.intValue          // a new frame-rate look: read again
    val r = stats.readings(if ("fps" in items) sample?.fps ?: PanelFps.view() else null)
    // 1.5-beta3 (panel rework): in a cell its size picks what it shows ([DetailsShapes]); null = the old panel's card
    val cell = LocalCellSize.current
    val shape = DetailsShapes.of(cell, PanelCards.sizeOf("details"), if (cell == null) CardSize.FULL else sample?.detailsLook ?: PanelPages.detailsLook(), items)
    val shown = shape.items
    // 1.5.1: the slower reads (the charger, the draw, the fan, storage) only when a readout it shows needs
    // them (they ran for any Details, even one of temperatures and load only), as the Top row does
    val read = if (cell == null) items else shown
    UseSlowReadsFor(stats, read)
    val refresh = if (cell != null && "fps" in shown) rememberRefresh() else null
    CardShell(open, "Details: " + DetailsText.spoken(read, r), cellModifier(cell)) {
        InCell(cell) {
            // 1.5.1 (phase B): in a cell, the new look; the old panel's card as it was
            if (cell != null) DetailsInCell(shape, r, cell, refresh)
            else when (shape.kind) {
                DetailsShapes.Kind.LINE -> FitLine(shown.map { id -> (DetailsItems.NAMES[id] ?: id).let { n -> n to DetailsText.short(id, r, shown).removePrefix(n) } })
                DetailsShapes.Kind.BIG -> DetailsLarge(shown, r)
                DetailsShapes.Kind.ROWS -> shown.chunked(shape.perRow).let { rows ->
                    ReadoutRows(rows.map { row -> row.map { (DetailsItems.NAMES[it] ?: it) to DetailsText.value(it, r, shown) } },
                        widest = rows.map { row -> row.map { DetailsText.widest(it) } })
                }
            }
        }
    }
}

/**
 * 1.5-beta3 (panel rework): what Details shows at its size. Pure (PanelWidgetsMoreTest). Not in a cell ([cell] null):
 * the old card's sizes ([old]: Small one line, Large the first [DetailsItems.LARGE_COUNT] big, Full rows of three). In a cell:
 * Small the first readout big, Half row the first two big, Full row by its [look] (Big numbers or One line), Square rows of
 * two (up to [SQUARE_MAX]), Large rows of three (up to [LARGE_MAX]).
 */
internal object DetailsShapes {
    enum class Kind { LINE, BIG, ROWS }
    data class Shape(val kind: Kind, val items: List<String>, val perRow: Int = ROW_OF_LARGE)
    const val SQUARE_MAX = 6
    /** 1.5.1 (panel polish B2): Large holds 3 x 2 cells (was 9 in 3 rows of 36 dp: too tight). */
    const val LARGE_MAX = 6
    /** 1.5.1 (panel polish B2): a Full row's Big numbers show the first four (was three); its One line holds six slots. */
    const val BIG_ROW = 4
    const val LINE_MAX = app.wayfinder.ui.PanelLook.MAX_SLOTS
    const val ROW_OF_SQUARE = 2
    const val ROW_OF_LARGE = 3

    fun of(cell: CellSize?, old: CardSize, look: CardSize, items: List<String>): Shape = when {
        cell == null -> when (old) {
            CardSize.SMALL -> Shape(Kind.LINE, items)
            CardSize.LARGE -> Shape(Kind.BIG, items.take(DetailsItems.LARGE_COUNT))
            CardSize.FULL -> Shape(Kind.ROWS, items, ROW_OF_LARGE)
        }
        cell.h >= 2 && cell.w >= PanelGridRules.COLS -> Shape(Kind.ROWS, items.take(LARGE_MAX), ROW_OF_LARGE)
        cell.h >= 2 -> Shape(Kind.ROWS, items.take(SQUARE_MAX), ROW_OF_SQUARE)
        cell.w >= PanelGridRules.COLS -> if (look == CardSize.LARGE) Shape(Kind.BIG, items.take(BIG_ROW)) else Shape(Kind.LINE, items.take(LINE_MAX))
        else -> Shape(Kind.BIG, items.take(cell.w.coerceAtLeast(1)))
    }
}

/**
 * 1.5.1 (phase B; panel polish B2): Details in a cell, every readout drawn by its ONE
 * formatter ([DetailsText.hero] over [DetailsText.heroCaption]), its units small, coloured only when it alerts. Small: a ring
 * for a share (battery, usage, fan: chosen by the readout, so it never flips) or the hero, centred; Half and Full rows (Big
 * numbers): heroes in slots, one hero scale; Full row "One line": six slots of a 20 sp number over its name, 1 dp dividers;
 * Square: the title row, then 2 x 3 cells (a number over a 14 dp caption, 38 dp, rows 3 dp apart); Large: the title row,
 * then 3 x 2 cells (a hero, 2 dp, its caption: 50 dp, rows 8 dp apart), anchored under the title. Reads nothing itself.
 */
@Composable
private fun DetailsInCell(shape: DetailsShapes.Shape, r: PanelReadings, cell: CellSize, refresh: Int?) {
    val shown = shape.items
    if (shown.isEmpty()) return
    val widest = remember(shown) { DetailsText.widestOf(shown) }
    when (shape.kind) {
        DetailsShapes.Kind.LINE -> PanelSlots(shown.size, Modifier.fillMaxWidth(), widest = widest, role = TextRole.NUMBER) { i ->
            DetailsStripSlot(shown[i], r, refresh)
        }
        DetailsShapes.Kind.BIG -> if (cell.w == 1) DetailsSmall(shown.first(), r, refresh)
            else PanelSlots(shown.size, Modifier.fillMaxWidth(), widest = widest) { i -> DetailsHero(shown[i], r, refresh) }
        DetailsShapes.Kind.ROWS -> Column(Modifier.fillMaxSize()) {
            PanelTitleRow(widgetIcon("details"), WidgetCatalog.ALL.getValue("details").title)
            val square = shape.perRow == DetailsShapes.ROW_OF_SQUARE
            // 1.5.1 (panel polish round 2, A11): the Large's spare height split evenly (above row 1, between, under row 2)
            // instead of all of it under the grid; the Square has none to spare (22 + 3 x 38 + 2 x 3 = 142 of 143 dp)
            Column(if (square) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = if (square) Arrangement.spacedBy(DETAILS_ROW_GAP) else Arrangement.SpaceEvenly) {
                for (row in shown.chunked(shape.perRow)) PanelSlots(shape.perRow, Modifier.fillMaxWidth(), filled = row.size, widest = widest,
                    role = if (square) TextRole.NUMBER else TextRole.HERO) { i ->
                    row.getOrNull(i)?.let { if (square) DetailsCell(it, r, refresh, TextRole.NUMBER) else DetailsCell(it, r, refresh, TextRole.HERO) }
                }
            }
        }
    }
}

/** 3 dp between the Square's rows (three cells of 38 dp under the title row: 22 + 114 + 6 = 142 of 143 dp). */
private val DETAILS_ROW_GAP = 3.dp
/** The Square's caption line (a 14 dp line under its 24 dp number); the Large's gap under its hero. */
private val DETAILS_CAPTION_SMALL = 14.dp
private val DETAILS_HERO_GAP = 2.dp

/** Details' Small: a 36 dp ring with the share in it for a share ([DetailsText.ring]), else the hero centred over its caption.
 *  The ring is a readout: neutral unless it alerts (the battery's level rules: charging green, low amber, very low red). */
@Composable
private fun DetailsSmall(id: String, r: PanelReadings, refresh: Int?) {
    val g = LocalGlass.current
    if (!DetailsText.ring(id, r)) { DetailsHero(id, r, refresh, centred = true); return }
    val pct = DetailsText.percent(id, r)
    val caption = DetailsText.caption(id, r, ring = true)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        RingCell(pct?.let { it / 100f }, if (DetailsText.waiting(id, r)) null else pct?.toString() ?: "…", DetailsText.widestNumber(id).substringBefore(' '),
            caption, detailsColour(g, id, r, g.textSecondary, refresh))
    }
}

/** A readout's hero ([DetailsText.hero]: one reading, coloured only when it alerts) over its caption ([DetailsText.heroCaption]:
 *  its name with its second values, or the alert in words) in ONE block. */
@Composable
private fun DetailsHero(id: String, r: PanelReadings, refresh: Int?, centred: Boolean = false) {
    val g = LocalGlass.current
    val h = DetailsText.hero(id, r)
    val caption = DetailsText.heroCaption(id, r, refresh)
    HeroBlock(if (DetailsText.waiting(id, r)) null else h.text, detailsColour(g, id, r, g.textPrimary, refresh), DetailsText.widestNumber(id),
        caption, word = h.word, centred = centred, words = h.forms)
}

/** The One line strip's slot (75 dp): a 20 sp number (its units small) on line A, its name on line B, or its alert in words
 *  ("CPU · hot", "Battery low", "Storage low"). */
@Composable
private fun DetailsStripSlot(id: String, r: PanelReadings, refresh: Int?) {
    val g = LocalGlass.current
    val h = DetailsText.hero(id, r)
    HeroBlock(if (DetailsText.waiting(id, r)) null else h.text, detailsColour(g, id, r, g.textPrimary, refresh), DetailsText.widestNumber(id),
        DetailsText.nameCaption(id, r, refresh), word = h.word, role = TextRole.NUMBER, words = h.forms)
}

/** A Details cell two rows high, left-aligned: [role] NUMBER (the Square: a 24 dp number over a 14 dp caption) or HERO (the
 *  Large: a 32 dp hero, 2 dp, a 16 dp caption). */
@Composable
private fun DetailsCell(id: String, r: PanelReadings, refresh: Int?, role: TextRole) {
    val g = LocalGlass.current
    val h = DetailsText.hero(id, r)
    val waiting = DetailsText.waiting(id, r)
    // 1.5.1 (panel polish round 2, A11): the Square's cells too say their second values when they fit ("CPU · 34 % load",
    // longest first), not the bare name
    val caption = DetailsText.heroCaption(id, r, refresh)
    val small = role == TextRole.NUMBER
    Column(Modifier.fillMaxWidth()) {
        PanelHero(if (waiting) null else h.text, detailsColour(g, id, r, g.textPrimary, refresh), DetailsText.widestNumber(id), role = role, word = h.word, words = h.forms)
        if (!small) Spacer(Modifier.height(DETAILS_HERO_GAP))
        val line = if (small) Modifier.height(DETAILS_CAPTION_SMALL) else Modifier
        if (waiting) PanelLoading(TextRole.CAPTION, PanelLook.PH_CAPTION_W, line)
        else PanelText(caption.forms, if (caption.tone == Tone.PLAIN) TextRole.CAPTION else TextRole.STATE, toneColour(g, caption.tone), line)
    }
}

/** A readout's colour, only for an alert (decision b): the frame rate against the screen's [refresh] rate; the
 *  battery's charge by its level (charging green first, then 15 % danger, 30 % warn); storage under 10 % / 5 % free; heat for
 *  CPU, GPU (80 / 90°); "No game" and "Idle" in textTertiary; else [normal] (the text colour; a ring: neutral). */
private fun detailsColour(g: GlassColors, id: String, r: PanelReadings, normal: Color, refresh: Int?): Color = when (id) {
    "fps" -> r.fps?.takeIf { it.game }?.now?.let { rateColour(g, it, refresh) } ?: g.textTertiary
    "battery" -> levelColour(g, r.snap?.battery, r.plugged, normal)
    "storage" -> storageColour(g, r.storage?.inside, r.storage?.insideTotal, normal)
    "cpu", "gpu" -> DetailsText.heat(id, r)?.takeIf { it > 0 }?.let { heatColour(g, it) } ?: normal
    else -> normal
}

/** 1.5.1 (panel polish B2): the screen's refresh rate the frame rate is judged against, read ONCE per
 *  opening (the widget's composition): peak_refresh_rate above 90 = 120 Hz, else 60; the debug gallery's fixed one. */
@Composable
internal fun rememberRefresh(): Int {
    val sample = LocalWidgetSample.current
    val ctx = LocalContext.current
    return sample?.refresh ?: remember {
        PanelRefresh.of(runCatching { android.provider.Settings.System.getFloat(ctx.contentResolver, "peak_refresh_rate", 60f) }.getOrNull())
    }
}

/** The refresh rate's rule (pure; PanelWidgetsMoreTest): above [PerfWords.HZ_SPLIT] = 120 Hz, else 60 (unread: 60). */
internal object PanelRefresh {
    fun of(peak: Float?): Int = if ((peak ?: 0f) > PerfWords.HZ_SPLIT) 120 else 60
}

/** Large: three columns, a big number coloured by heat (tokens), its name and a second value under it (D#112: "more clear").
 *  The old panel's card (1.5.1: a cell draws [DetailsInCell]). */
@Composable
private fun DetailsLarge(items: List<String>, r: PanelReadings) {
    val g = LocalGlass.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (id in items) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val colour = if (id == "fps") r.fps?.now?.let { rateColour(g, it) } ?: g.textPrimary else heatColour(g, DetailsText.heat(id, r))
            Text(DetailsText.big(id, r), color = colour, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            Text(DetailsText.under(id, r), color = g.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Small: one line of (name, value) pairs, shrunk together to fit (no smaller than the header's readable floor). */
@Composable
private fun FitLine(parts: List<Pair<String, String>>) {
    val g = LocalGlass.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        val gap = 12f
        val total = parts.sumOf { with(density) { measurer.measure(app.wayfinder.ui.tr(it.first) + it.second, style).size.width.toDp().value.toDouble() } }.toFloat()
        val fit = if (total <= 0f) 1f else (maxWidth.value - gap * (parts.size - 1).coerceAtLeast(0)) / total
        val scale = fit.coerceIn((0.72f / density.fontScale).coerceAtMost(0.72f), 1f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for ((name, value) in parts) {
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = g.textSecondary)) { append(app.wayfinder.ui.tr(name)) }
                    withStyle(SpanStyle(color = g.textPrimary, fontWeight = FontWeight.SemiBold)) { append(value) }
                }, style = style.copy(fontSize = style.fontSize * scale), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            }
        }
    }
}

/**
 * Build 18 (GitHub #89): rows of [Readout]s at one size — the size at which the widest row of [widest] (each readout's widest
 * value, so nothing jumps when a value changes) fits; with large text it shrinks, no smaller than the header's readable
 * floor (then a value clips). 1.5-beta3 (step P): moved here from QuickPanelWindow.kt, unchanged.
 */
@Composable
internal fun ReadoutRows(rows: List<List<Pair<String, String>>>, widest: List<List<String>>) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelMedium      // build 18 (E3, pF25): was labelSmall
    val valueStyle = MaterialTheme.typography.labelLarge
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp)) {
        val gap = 10f   // breathing room between readouts, dp
        fun widthOf(label: String, value: String): Float = with(density) {
            maxOf(measurer.measure(app.wayfinder.ui.tr(label), labelStyle).size.width, measurer.measure(value, valueStyle).size.width).toDp().value
        }
        val fit = rows.indices.minOf { r ->
            val total = rows[r].indices.sumOf { i -> widthOf(rows[r][i].first, widest[r].getOrElse(i) { rows[r][i].second }).toDouble() }.toFloat()
            (maxWidth.value - gap * rows[r].size) / total
        }
        val scale = fit.coerceIn((0.72f / density.fontScale).coerceAtMost(0.72f), 1f)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in rows) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (k, value) -> Readout(k, value, scale) }
            }
        }
    }
}

/** A readout: its name over its value (the header's and the Details card's). Moved here from QuickPanelWindow.kt, unchanged. */
@Composable
internal fun Readout(label: String, value: String, scale: Float = 1f) {
    val g = LocalGlass.current
    // build 18 (E3, pF25): the captions were tiny and faint (labelSmall, tertiary)
    val small = MaterialTheme.typography.labelMedium
    val large = MaterialTheme.typography.labelLarge
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = g.textSecondary, style = small.copy(fontSize = small.fontSize * scale), maxLines = 1, softWrap = false)
        Text(value.ifEmpty { "…" }, color = g.textPrimary, style = large.copy(fontSize = large.fontSize * scale), maxLines = 1,
            softWrap = false, overflow = TextOverflow.Clip)
    }
}

// ── Frame rate ───────────────────────────────────────────────────────────

/** 1.5-beta3 (step P, idea 1): the frame rate of the app the panel opened over: Full = the big number, "average 59 · lowest
 *  48" and the minute's graph; Small = one line. "No game" over the Hub or a launcher. [toggle] = A / a tap turns the counter
 *  over the game on or off (null in Arrange). */
@Composable
internal fun FpsCard(toggle: (() -> Unit)?) {
    val g = LocalGlass.current
    @Suppress("UNUSED_VARIABLE") val tick = PanelFps.tick.intValue
    val sample = LocalWidgetSample.current          // the debug gallery's fixed values; null = live (always, in the panel)
    val v = sample?.fps ?: if (QuickPanelWindow.isOpen) PanelFps.view() else FpsView.NONE
    val counter = if (AppSettings.fpsCounter) "counter on" else "counter off"
    // review fix (step P): under the line in Arrange nothing counts it (only a shown card asks): not "No game" over a game
    val waiting = QuickPanelWindow.isOpen && !v.game && PanelCards.cards.none { it.first == "fps" && it.second } && sample == null
    val spoken = "Frame rate: ${if (waiting) PanelFpsRules.WAITING else PanelFpsRules.small(v)}. ${PanelFpsRules.span(v)}, $counter" +
        if (v.lowest != null) ". ${PanelFpsRules.LOWEST_HELP}" else ""
    // 1.5-beta3 (panel rework): in a cell, a Half row is its Small look, a Full row its Full look
    val cell = LocalCellSize.current
    // 1.5.1 (panel polish B2): in a cell the counter's state is no longer written on the card: A turns it
    // on or off and a pill says which (the counter's tile keeps showing it; TalkBack still reads it and the span)
    val act: (() -> Unit)? = if (cell == null) toggle else toggle?.let { t -> {
        t(); Overlays.pill(PanelFpsRules.toggled(AppSettings.fpsCounter), Overlays.panelOrigin(), done = true)
    } }
    val refresh = if (cell != null) rememberRefresh() else 60
    CardShell(act, spoken, cellModifier(cell)) { InCell(cell) {
        val size = FpsShape.of(cell, PanelCards.sizeOf("fps"))
        // 1.5.1 (phase B): in a cell, the new look; the old panel's card as it was (its FPS a word of its own too)
        if (cell != null) { FpsInCell(v, waiting, refresh, small = size == CardSize.SMALL); return@InCell }
        if (size == CardSize.SMALL) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (waiting) PanelFpsRules.WAITING else PanelFpsRules.small(v), color = v.now?.let { rateColour(g, it) } ?: g.textSecondary, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(counter, color = g.textTertiary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            return@InCell
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // review fix (step P): half the card for the words (a fixed 150 dp cut them), the other half for the graph
            Column(Modifier.weight(1f)) {
                val big = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold)
                when {
                    waiting -> Text("Not counting", color = g.textSecondary, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    !v.game -> Text("No game", color = g.textSecondary, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    v.now == null -> Text("Counting…", color = g.textSecondary, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    // 1.5.1 (device pass): a word never at the number's size
                    v.now == 0 -> Text("Idle", color = g.textTertiary, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    // 1.5.1 (phase B): the number and "FPS" as two texts (a styled text skipped the lookup: "FPS" never translated)
                    else -> Row {
                        Text("${v.now}", color = rateColour(g, v.now), style = big, maxLines = 1, modifier = Modifier.alignByBaseline())
                        Text("FPS", color = rateColour(g, v.now), style = MaterialTheme.typography.labelLarge, maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp).alignByBaseline())
                    }
                }
                val line = if (waiting) PanelFpsRules.WAITING else if (!v.game) "Over a game, its frame rate" else PanelFpsRules.line(v)
                if (line.isNotEmpty()) Text(line, color = g.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    softWrap = false, overflow = TextOverflow.Ellipsis)
                if (v.game) Text(PanelFpsRules.span(v), color = g.textTertiary,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                val peak = v.points.filterNotNull().maxOrNull() ?: 60f
                Sparkline(v.points, rateColour(g, v.average ?: v.now ?: 0).takeIf { v.game && (v.average ?: v.now ?: 0) > 0 } ?: g.textTertiary,
                    Modifier.fillMaxWidth().height(44.dp), min = 0f, max = maxOf(60f, peak) * 1.05f)
                // the counter's state under the graph (it was in the caption, which it cut)
                Text(counter, color = g.textTertiary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    } }
}

/**
 * 1.5.1 (phase B): Frame rate in a cell. Left: the number and "FPS" over "average 59 · lowest 48" (or its
 * short form); right (a Half row: 40 %): the minute's graph over the counter's state (a Full row: and how long the minute is).
 * The empty states: "No game", the tray's "Not counting", "Counting…" with a loading bar, "Idle".
 */
@Composable
private fun FpsInCell(v: FpsView, waiting: Boolean, refresh: Int, small: Boolean) {
    val g = LocalGlass.current
    // review fix (phase B2, decision b: colour never the only signal): a slow frame rate (its hero in warn or danger) says it
    // in its caption ("Frame rate · low"), else the average and the lowest
    val level = if (v.game) v.now?.let { rateLevel(it, refresh) } ?: 0 else 0
    val line = remember(v.average, v.lowest, level) {
        PanelFpsRules.alert(level) ?: Caption(listOfNotNull(PanelFpsRules.line(v).ifEmpty { null }, PanelFpsRules.shortLine(v)))
    }
    // the graph's fixed scale: from min(lowest x 0.9, half the refresh rate) to max(refresh rate, peak): the dashed
    // refresh line sits on the top edge; its colour by the minute's average (the text colour while it keeps up)
    val scale = remember(v.points, v.lowest, refresh) {
        val pts = v.points.filterNotNull()
        GraphScale.fps(v.lowest ?: pts.minOrNull()?.toInt(), refresh, pts.maxOrNull()?.toInt())
    }
    val avg = v.average ?: v.now ?: 0
    val colour = if (v.game && avg > 0) rateColour(g, avg, refresh) else g.textTertiary
    // 1.5.1 (panel polish B2): the words' block (a Half row 60 %, a Full row 150 dp), the graph over the
    // whole 52 dp block beside it (8 / 16 dp apart); no span or counter state on the card (TalkBack reads them)
    // 1.5.1 (panel polish round 2, A12, rules R4 / R5): no game = the one empty look (its icon and "Shows when a game is open",
    // centred in the card's height) beside an empty frame (a hairline, no dashed line: it promised a reading); the tray's
    // "Not counting" the same; loading = the placeholders and the loading wash; the minute's line in buckets of its lowest
    // (a stutter survives the merge), the refresh rate's dashed line clear of its top
    // 1.5.1 (panel polish round 3, item 9): waiting or no game = ONE empty block across the whole card (no split, no frame:
    // its hairline sat under nothing)
    if (waiting || !v.game) {
        EmptyBlock(widgetIcon("fps"), if (waiting) FPS_WAITING else FPS_EMPTY)
        return
    }
    Row(Modifier.fillMaxWidth()) {
        Box(if (small) Modifier.weight(1f) else Modifier.width(WidgetDims.FPS_WORDS)) {
            when {
                v.now == null -> HeroBlock(null, g.textPrimary, FPS_WIDEST, line)
                v.now == 0 -> HeroBlock(DetailsText.IDLE, g.textTertiary, FPS_WIDEST, line, word = true)
                else -> HeroBlock("${v.now} FPS", rateColour(g, v.now, refresh), FPS_WIDEST, line)
            }
        }
        Spacer(Modifier.width(if (small) PanelLook.COL_GAP else WidgetDims.TEMPS_GRAPH_GAP))
        val box = Modifier.weight(if (small) WidgetDims.PICTURE_WEIGHT else 1f).height(FPS_GRAPH)
        when {
            v.now == null -> PanelGraphFrame(box, loading = true)
            else -> Sparkline(v.points, colour, box, min = scale.first, max = scale.second, refLine = refresh.toFloat(), washAlpha = WASH_FPS,
                bucket = SparkBucket.MIN)
        }
    }
}

/** The tray's Frame rate (nothing counts it yet), then its short form. */
private val FPS_WAITING = listOf(PanelFpsRules.WAITING, "Not counting")
/** 1.5.1 (panel polish round 2, R5): the one wording of a readout that needs a game, then its short form (no final period). */
internal val NEEDS_GAME = listOf("Shows when a game is open", "Needs a game")
/** 1.5.1 (panel polish round 3, item 9): Frame rate with no game, across its whole card: the readout named, then
 *  [NEEDS_GAME]'s forms (up to two lines, the ladder picks the form). */
internal val FPS_EMPTY = listOf("Frame rate shows when a game is open", "Shows when a game is open", "Needs a game")
private const val FPS_WIDEST = "120 FPS"
/** The graph takes the whole one-row block (32 + 4 + 16 dp). */
private val FPS_GRAPH = 52.dp

/** 1.5-beta3 (panel rework): the Frame rate card's look. Not in a cell: the card's own size ([old]); in a cell, narrower
 *  than a full row = Small, a full row = Full. Pure (PanelWidgetsMoreTest). */
internal object FpsShape {
    fun of(cell: CellSize?, old: CardSize): CardSize = when {
        cell == null -> old
        cell.w < PanelGridRules.COLS -> CardSize.SMALL
        else -> CardSize.FULL
    }
}

/** 1.5-beta3 (panel rework): the Details sheet's rules and words in the new panel. Pure (PanelWidgetsMoreTest). */
internal object DetailsWords {
    const val HISTORY_BY_TEMPS = "On while Temperatures is on your panel."
    /** b3y (T41): the widget's size shows [shown] (null: not on the panel) of the [on] readouts turned on: said when fewer
     *  (Full row with Big numbers showed 3 of 6 and nothing said why). */
    fun sizeLimit(shown: Int?, on: Int): String? = shown?.takeIf { it in 1 until on }?.let { "This size shows $it: make it bigger for more." }
    /** The history switch shows On and stays so: the new panel is on and Temperatures is placed. */
    fun historyByTemps(pagesOn: Boolean, tempsPlaced: Boolean): Boolean = pagesOn && tempsPlaced
    /** The readouts' picker shows the card's Size only in the old panel (the new one sizes it in Arrange). */
    fun pickerHasSize(pagesOn: Boolean): Boolean = !pagesOn
}

/** A on the Frame rate card: the counter over the game on or off (as the Frame rate tile's first and last press). */
internal fun toggleFpsCounter() {
    if (AppSettings.fpsCounter) { AppSettings.setFpsCounterOn(false); AppSettings.setFpsLevelTo(0) }
    else { AppSettings.setFpsLevelTo(0); AppSettings.setFpsCounterOn(true) }
    ForegroundAppService.reapplyFps()
}

// ── the Details sheet: the last 10 minutes, the readouts ─────────────────

/** A on Details: its sheet. The 10-minute history (its switch, then the graphs) and the way to the readouts' picker; [choose]
 *  true = it opens on the picker (Arrange's "Choose…"). */
@Composable
internal fun DetailsSheet(choose: Boolean, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    var picking by remember { mutableStateOf(choose) }
    // the button that switched parts is gone: the focus goes to the new part's first control
    val switched = remember { booleanArrayOf(false) }
    LaunchedEffect(picking) { if (switched[0]) first.requestAfterLayout(); switched[0] = true }
    GlassSheet(onDismiss = onDismiss, modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f), first = first) {
        app.wayfinder.ui.ModalHeader(if (picking) "Details: what it shows" else "Details", onClose = onDismiss)
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (picking) DetailsPicker(first) { picking = false }
            else HistoryPart(first) { picking = true }
        }
    }
}

@Composable
private fun HistoryPart(first: FocusRequester, choose: () -> Unit) {
    val ctx = LocalContext.current
    // 1.5-beta3 (panel rework): Temperatures on the panel keeps the history on; the switch shows it, a press says why
    val byTemps = DetailsWords.historyByTemps(PanelPages.ON, PanelPages.hasKind("temps"))
    if (byTemps) GlassSwitchRow("Keep the last 10 minutes", true, { Overlays.pill(DetailsWords.HISTORY_BY_TEMPS, Overlays.panelOrigin()) },
        explanation = DetailsWords.HISTORY_BY_TEMPS, focusRequester = first)
    else GlassSwitchRow("Keep the last 10 minutes", PanelCards.history, { PanelCards.setHistory(ctx, it) },
        explanation = if (PanelCards.history) "On: a reading every 5 seconds while a game is in front, kept in memory only."
            else "Off: nothing is kept. On, it reads every 5 seconds while a game is in front.", focusRequester = first)
    if (PanelCards.history || byTemps) HistoryGraphs()
    GlassButton("Choose what it shows…", choose, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT)
}

/** 1.5-beta3 (step P, phase 4): the last 10 minutes as graphs (tokens only): temperatures, load, power, fan, and the frame rate
 *  when the counter counted it. */
@Composable
private fun HistoryGraphs() {
    val g = LocalGlass.current
    @Suppress("UNUSED_VARIABLE") val tick = PanelHistory.tick.intValue
    val pts = PanelHistory.points()
    if (pts.none { it != null }) {
        app.wayfinder.ui.Caption("Nothing yet: it starts with a game in front.")
        return
    }
    fun f(v: Float?, unit: String) = v?.let { "%.0f%s".format(it, unit) } ?: "…"
    data class G(val title: String, val unit: String, val a: List<Float?>, val b: List<Float?>?, val min: Float?, val max: Float?)
    val graphs = listOfNotNull(
        G("CPU and GPU temperature", "°", HistoryRing.line(pts) { it.cpuTemp }, HistoryRing.line(pts) { it.gpuTemp }, null, null),
        G("CPU and GPU load", " %", HistoryRing.line(pts) { it.cpuLoad?.toFloat() }, HistoryRing.line(pts) { it.gpuLoad?.toFloat() }, 0f, 100f),
        G("Power", " W", HistoryRing.line(pts) { it.watts }, null, 0f, null),
        G("Fan", " %", HistoryRing.line(pts) { it.fanPct?.toFloat() }, null, 0f, 100f),
        HistoryRing.line(pts) { it.fps?.toFloat() }.takeIf { l -> l.any { it != null } }?.let { G("Frame rate", " FPS", it, null, 0f, null) },
    )
    for (gr in graphs) GlassPanel(Modifier.fillMaxWidth(), radius = Radii.Card) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val all = gr.a + (gr.b ?: emptyList())
            val range = HistoryRing.range(all)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(gr.title, color = g.textPrimary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(range?.let { "${f(it.first, gr.unit)} to ${f(it.second, gr.unit)}" } ?: "…", color = g.textSecondary,
                    style = MaterialTheme.typography.labelMedium)
            }
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                val lo = gr.min ?: range?.first?.minus(2f); val hi = gr.max ?: range?.second?.plus(2f)
                Sparkline(gr.a, g.accent, Modifier.fillMaxWidth().height(44.dp), min = lo, max = hi)
                gr.b?.let { Sparkline(it, g.warn, Modifier.fillMaxWidth().height(44.dp), min = lo, max = hi) }
            }
            if (gr.b != null) Text("CPU in the accent colour, GPU in amber", color = g.textTertiary, style = MaterialTheme.typography.labelSmall)
        }
    }
    app.wayfinder.ui.Caption("10 minutes ago on the left, now on the right.")
}

/** The readouts' picker: one switch per readout, Up / Down for the shown ones, the card's size, "Back to the default". */
@Composable
private fun DetailsPicker(first: FocusRequester, back: () -> Unit) {
    val ctx = LocalContext.current
    val items = PanelCards.details.toList()
    val size = PanelCards.sizeOf("details")
    val sizes = PanelCardRules.SIZES.getValue("details")
    // 1.5-beta3 (panel rework): in the new panel the size is Arrange's (its options): no Size here
    if (DetailsWords.pickerHasSize(PanelPages.ON))
        GlassSegmentedControl(sizes.map { it.label }, sizes.indexOf(size), Modifier.fillMaxWidth(), collapse = false, label = "Size") { i ->
            while (PanelCards.sizeOf("details") != sizes[i]) PanelCards.cycleSize(ctx, "details") ?: break
        }
    // b3y (T41): the new panel's Details shows as many as its cell's size and look allow: said when that is fewer than are on
    val cell = if (PanelPages.ON) PanelPages.layout.all().firstOrNull { !it.isShortcut && it.name == "details" } else null
    val shown = cell?.let { DetailsShapes.of(it.size, size, PanelPages.detailsLook(), items).items.size }
    app.wayfinder.ui.Caption(if (size == CardSize.LARGE && DetailsWords.pickerHasSize(PanelPages.ON)) "Large shows the first three, big."
        else "Shown in this order, left to right." + (DetailsWords.sizeLimit(shown, items.size)?.let { " $it" } ?: ""))
    val order = items + DetailsItems.NAMES.keys.filter { it !in items }
    for ((i, id) in order.withIndex()) androidx.compose.runtime.key(id) {
        val on = id in items
        val upFocus = remember { FocusRequester() }
        val downFocus = remember { FocusRequester() }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassSwitchRow(DetailsItems.NAMES.getValue(id), on, { PanelCards.setDetails(ctx, DetailsItems.toggle(items, id)) },
                Modifier.weight(1f), explanation = DetailsItems.LINES[id], compact = true,
                focusRequester = if (i == 0) first else null)
            if (on) {
                val at = items.indexOf(id)
                // review fix (step P), as round 8's CardRow (build 18 E10, V15): a move onto an end first puts the controller on
                // the other button (the pressed one turns unfocusable under the press: the focus was lost)
                GlassButton("Up", {
                    if (DetailsItems.landsOnEnd(items, id, -1)) runCatching { downFocus.requestFocus() }
                    PanelCards.setDetails(ctx, DetailsItems.move(items, id, -1))
                }, Modifier.focusProperties { canFocus = at > 0 }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT,
                    focusRequester = upFocus, enabled = at > 0)
                GlassButton("Down", {
                    if (DetailsItems.landsOnEnd(items, id, +1)) runCatching { upFocus.requestFocus() }
                    PanelCards.setDetails(ctx, DetailsItems.move(items, id, +1))
                }, Modifier.focusProperties { canFocus = at < items.lastIndex }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT,
                    focusRequester = downFocus, enabled = at < items.lastIndex)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        app.wayfinder.ui.ConfirmButton("Back to the default", "Press again to reset the readouts",
            { PanelCards.setDetails(ctx, DetailsItems.DEFAULT) }, size = ButtonSize.COMPACT)
        GlassButton("The last 10 minutes", back, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT)
    }
}

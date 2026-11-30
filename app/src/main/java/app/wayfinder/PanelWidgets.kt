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
import app.wayfinder.ui.rateColour
import app.wayfinder.ui.requestAfterLayout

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
 *  (panel rework, SPEC 11.3): [modifier] sizes it (a cell of the new panel: [cellModifier], the whole cell). */
@Composable
private fun CardShell(onClick: (() -> Unit)?, spoken: String, modifier: Modifier = Modifier.fillMaxWidth(), content: @Composable () -> Unit) {
    val m = modifier.semantics { contentDescription = app.wayfinder.ui.tr(spoken) }
    if (onClick == null) GlassPanel(m, radius = Radii.Card) { content() }
    else FocusableGlass(onClick = onClick, modifier = m, radius = Radii.Card, strong = false) { content() }
}

/** 1.5-beta3 (SPEC 4.1): in a cell ([cell] not null) a widget fills it; in the old panel it is as wide as the column. */
internal fun cellModifier(cell: CellSize?): Modifier = if (cell != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth()

/** 1.5-beta3 (SPEC 4.1): in a cell, [content] is centred vertically in it; in the old panel drawn as it was. */
@Composable
internal fun InCell(cell: CellSize?, content: @Composable () -> Unit) {
    if (cell == null) content()
    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { content() }
}

// ── Details ──────────────────────────────────────────────────────────────

/** Round 8 widget, 1.5-beta3 (step P): the readouts you choose ([PanelCards.details], absent = today's six), at the card's size:
 *  Full = today's rows of three, Small = one line, Large = the first three, big and coloured by heat. [open] = A / a tap opens
 *  the Details sheet (null in Arrange). */
@Composable
internal fun DetailsCard(open: (() -> Unit)?) {
    val stats = LocalPanelStats.current ?: return
    DisposableEffect(stats) { stats.use(true); onDispose { stats.use(false) } }
    UseHardware(stats)
    val items = PanelCards.details.toList()
    @Suppress("UNUSED_VARIABLE") val tick = PanelFps.tick.intValue          // a new frame-rate look: read again
    val r = stats.readings(if ("fps" in items) PanelFps.view() else null)
    // 1.5-beta3 (panel rework, SPEC 4.2): in a cell its size picks what it shows ([DetailsShapes]); null = the old panel's card
    val cell = LocalCellSize.current
    val shape = DetailsShapes.of(cell, PanelCards.sizeOf("details"), if (cell == null) CardSize.FULL else PanelPages.detailsLook(), items)
    val shown = shape.items
    CardShell(open, "Details: " + DetailsText.spoken(if (cell == null) items else shown, r), cellModifier(cell)) {
        InCell(cell) {
            when (shape.kind) {
                DetailsShapes.Kind.LINE -> FitLine(shown.map { id -> (DetailsItems.NAMES[id] ?: id).let { n -> n to DetailsText.short(id, r, shown).removePrefix(n) } })
                DetailsShapes.Kind.BIG -> DetailsLarge(shown, r, tight = cell != null)
                DetailsShapes.Kind.ROWS -> shown.chunked(shape.perRow).let { rows ->
                    ReadoutRows(rows.map { row -> row.map { (DetailsItems.NAMES[it] ?: it) to DetailsText.value(it, r, shown) } },
                        widest = rows.map { row -> row.map { DetailsText.widest(it) } })
                }
            }
        }
    }
}

/**
 * 1.5-beta3 (panel rework, SPEC 4.2): what Details shows at its size. Pure (PanelWidgetsMoreTest). Not in a cell ([cell] null):
 * the old card's sizes ([old]: Small one line, Large the first [DetailsItems.LARGE_COUNT] big, Full rows of three). In a cell:
 * Small the first readout big, Half row the first two big, Full row by its [look] (Big numbers or One line), Square rows of
 * two (up to [SQUARE_MAX]), Large rows of three (up to [LARGE_MAX]).
 */
internal object DetailsShapes {
    enum class Kind { LINE, BIG, ROWS }
    data class Shape(val kind: Kind, val items: List<String>, val perRow: Int = ROW_OF_LARGE)
    const val SQUARE_MAX = 6
    const val LARGE_MAX = 9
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
        cell.w >= PanelGridRules.COLS -> if (look == CardSize.LARGE) Shape(Kind.BIG, items.take(DetailsItems.LARGE_COUNT)) else Shape(Kind.LINE, items)
        else -> Shape(Kind.BIG, items.take(cell.w.coerceAtLeast(1)))
    }
}

/** Large: three columns, a big number coloured by heat (tokens), its name and a second value under it (D#112: "more clear").
 *  1.5-beta3 (SPEC 4.2): [tight] = in a cell of the new panel (a smaller vertical margin: the cell's height is fixed). */
@Composable
private fun DetailsLarge(items: List<String>, r: PanelReadings, tight: Boolean = false) {
    val g = LocalGlass.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (tight) 4.dp else 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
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
    val v = if (QuickPanelWindow.isOpen) PanelFps.view() else FpsView.NONE
    val counter = if (AppSettings.fpsCounter) "counter on" else "counter off"
    // review fix (step P): under the line in Arrange nothing counts it (only a shown card asks): not "No game" over a game
    val waiting = QuickPanelWindow.isOpen && !v.game && PanelCards.cards.none { it.first == "fps" && it.second }
    val spoken = "Frame rate: ${if (waiting) PanelFpsRules.WAITING else PanelFpsRules.small(v)}. ${PanelFpsRules.span(v)}, $counter" +
        if (v.lowest != null) ". ${PanelFpsRules.LOWEST_HELP}" else ""
    // 1.5-beta3 (panel rework, SPEC 4.2): in a cell, a Half row is its Small look, a Full row its Full look
    val cell = LocalCellSize.current
    CardShell(toggle, spoken, cellModifier(cell)) { InCell(cell) {
        val size = FpsShape.of(cell, PanelCards.sizeOf("fps"))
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
                    v.now == 0 -> Text("Idle", color = g.textTertiary, style = big, maxLines = 1)
                    else -> Text(buildAnnotatedString {
                        append("${v.now}")
                        withStyle(SpanStyle(fontSize = MaterialTheme.typography.labelLarge.fontSize)) { append(" FPS") }
                    }, color = rateColour(g, v.now), style = big, maxLines = 1)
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

/** 1.5-beta3 (panel rework, SPEC 4.2): the Frame rate card's look. Not in a cell: the card's own size ([old]); in a cell, narrower
 *  than a full row = Small, a full row = Full. Pure (PanelWidgetsMoreTest). */
internal object FpsShape {
    fun of(cell: CellSize?, old: CardSize): CardSize = when {
        cell == null -> old
        cell.w < PanelGridRules.COLS -> CardSize.SMALL
        else -> CardSize.FULL
    }
}

/** 1.5-beta3 (panel rework, SPEC 4.2): the Details sheet's rules and words in the new panel. Pure (PanelWidgetsMoreTest). */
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
    // 1.5-beta3 (panel rework, SPEC 4.2): Temperatures on the panel keeps the history on; the switch shows it, a press says why
    val byTemps = DetailsWords.historyByTemps(PanelPages.ON, PanelPages.onPanel(PanelCell.WIDGET + "temps"))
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
    // 1.5-beta3 (panel rework, SPEC 4.2): in the new panel the size is Arrange's (its options): no Size here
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

package app.wayfinder

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.unit.Dp
import app.wayfinder.ui.PanelToggleLook
import app.wayfinder.ui.slashed
import app.wayfinder.ui.track
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.Icon
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Sparkline
import app.wayfinder.ui.heatColour
import app.wayfinder.ui.panelPadding
import app.wayfinder.ui.Bar
import app.wayfinder.ui.LegendDot
import app.wayfinder.ui.PanelEmpty
import app.wayfinder.ui.PanelHero
import app.wayfinder.ui.PanelLook
import app.wayfinder.ui.PanelSlots
import app.wayfinder.ui.PanelText
import app.wayfinder.ui.PanelTitleRow
import app.wayfinder.ui.TextRole
import app.wayfinder.ui.dimmed
import app.wayfinder.ui.levelColour
import app.wayfinder.ui.PanelDivider
import app.wayfinder.ui.Pips
import app.wayfinder.ui.GlassColors
import app.wayfinder.ui.HeatRules
import app.wayfinder.ui.PanelBlock
import app.wayfinder.ui.PanelGraphFrame
import app.wayfinder.ui.PanelLoading
import app.wayfinder.ui.LocalPanelGate
import app.wayfinder.ui.rememberGaveUp
import app.wayfinder.ui.PanelSegments
import app.wayfinder.ui.PanelTextAction
import app.wayfinder.ui.storageColour
import app.wayfinder.ui.storageLevel
import app.wayfinder.ui.seriesB
import app.wayfinder.ui.GraphScale
import app.wayfinder.ui.rateLevel
import app.wayfinder.ui.rateColour
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints

/*
 * 1.5-beta3 (panel rework): the quick panel's new widgets, and the old Brightness and volume card as a widget. Built
 * from the shared ui/ pieces and tokens only (Glass, Plain and High contrast need no code of their own). Every widget reads the
 * panel's ONE sampler ([LocalPanelStats]); a slower read runs only while the widget shows ([PanelStats.use]); only the page in
 * view is drawn, so a widget on another page, or the panel closed, costs nothing. While the panel arranges
 * ([LocalArranging]) a widget stays live but does nothing and its own controls are out of the controller's reach (the cell's
 * layer takes the keys). The words and the rules are pure objects at the end (PanelWidgetsMoreTest, PanelSessionTest).
 */

/** Draws a widget of the catalog that is not one of the old cards at [size]. Unknown [name]: nothing. */
@Composable
internal fun PanelWidgetBody(name: String, size: CellSize, env: WidgetEnv) {
    when (name) {
        "brightness" -> LevelHalf(brightness = true, size = size, modifier = Modifier.fillMaxSize())
        "volume" -> LevelHalf(brightness = false, size = size, modifier = Modifier.fillMaxSize())
        "levels" -> LevelsWidget(size)
        "battery" -> BatteryWidget(size, env)
        "temps" -> TempsWidget(size, env)
        "pads" -> ControllersWidget(size, env)
        "pairs" -> PairsWidget(size, env)
        "perf" -> PerfWidget(size, env)
        "sound" -> SoundWidget(env)
        "session" -> SessionWidget(size)
        "storage" -> StorageWidget(size)
        else -> {}
    }
}

// ── the shared shell ─────────────────────────────────────────────────────

/** Arranging: the widget's own controls are out of the controller's reach (a group it can't enter: the cell's layer has the
 *  keys). Live values, no focus inside. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun inert(arranging: Boolean): Modifier =
    Modifier.focusProperties { enter = { if (arranging) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup()

/** A widget without controls of its own: one stop whose A does [onClick] (null: display only, not a stop), filling its cell.
 *  [spoken] = what TalkBack reads. 1.5.1 (phase B): the one padding (12 / 8); [title] = the title row above the content
 *  (PanelLayoutRules.showsTitle says which). 1.5.1 (panel polish B2): the content anchored at the top ([ShellBody]). */
@Composable
private fun WidgetShell(onClick: (() -> Unit)?, spoken: String, title: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val arranging = LocalArranging.current
    // 1.5.1 (D#128): what TalkBack reads is a list joined by ", " ("Battery 80 %, charging"): piece by piece
    val m = Modifier.fillMaxSize().semantics { contentDescription = app.wayfinder.ui.trSpoken(spoken) }
    val body: @Composable () -> Unit = { ShellBody(title, content) }
    if (onClick == null || arranging) GlassPanel(m, radius = Radii.Card) { body() }
    else FocusableGlass(onClick = onClick, modifier = m, radius = Radii.Card, strong = false) { body() }
}

/** A widget with controls of its own (sliders, chips, buttons): a still glass filling its cell; its controls are reached as
 *  usual, never while arranging. 1.5.1 (phase B): the one padding, and an optional [title] row as [WidgetShell]'s. */
@Composable
private fun ControlsShell(title: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val arranging = LocalArranging.current
    GlassPanel(Modifier.fillMaxSize(), radius = Radii.Card) {
        Box(Modifier.fillMaxSize().then(inert(arranging))) { ShellBody(title, content) }
    }
}

/** The shells' inside: the widget padding, the title row (if any) at the top, the content under it. 1.5.1 (panel polish B2):
 *  the content is anchored at the top (right under the title row, or at the 8 dp padding), never
 *  centred by its own line count, so first baselines line up across a row; left-aligned, centred across only in a 1x1. */
@Composable
private fun ShellBody(title: (@Composable () -> Unit)?, content: @Composable () -> Unit) {
    val at = if (LocalCellSize.current == CellSize.S1x1) Alignment.TopCenter else Alignment.TopStart
    if (title == null) Box(Modifier.fillMaxSize().panelPadding(), contentAlignment = at) { content() }
    else Column(Modifier.fillMaxSize().panelPadding()) {
        title()
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = at) { content() }
    }
}

/** The slower reads (the charger, the draw, storage) while this widget shows. */
@Composable
private fun UseSlowReads(stats: PanelStats) {
    DisposableEffect(stats) { stats.use(true); onDispose { stats.use(false) } }
}

/** Opens a Hub page from the panel (the Battery page, the Controller page), then closes the panel. */
private fun openPage(ctx: Context, page: String, env: WidgetEnv) { PanelShortcuts.openWayfinder(ctx, page); env.close() }

// ── 1.5.1 (panel polish B2): the one-row slots of the step-2 widgets ─────

/** A caption's colour by its tone: plain = textTertiary; warn, danger, positive (charging). */
internal fun toneColour(g: GlassColors, tone: Tone): Color = when (tone) {
    Tone.PLAIN -> g.textTertiary; Tone.WARN -> g.warn; Tone.DANGER -> g.danger; Tone.GOOD -> g.positive
}

/**
 * 1.5.1 (panel polish B2): a hero over its caption in ONE [PanelBlock]: line A the reading ([PanelHero]: one
 * text, its units small, "°" inline; null = not read yet: the placeholders, no text), line B the caption (whole entries,
 * longest first; a toned one in the STATE role and its colour). [centred] for a 1x1 only. [bar] = the bar zone under it.
 */
@Composable
internal fun HeroBlock(reading: String?, colour: Color, widest: String, caption: Caption, modifier: Modifier = Modifier,
                       word: Boolean = false, trailing: ImageVector? = null, trailingColour: Color = colour,
                       centred: Boolean = false, role: TextRole = TextRole.HERO, words: List<String>? = null,
                       bar: (@Composable () -> Unit)? = null) {
    val g = LocalGlass.current
    // a hero that gave up ("No reading", its own 5 s) leaves no caption placeholder under it
    val gaveUp = if (reading == null) rememberGaveUp(LocalPanelGate.current) else false
    PanelBlock(modifier.fillMaxWidth(), centred = centred, bar = bar, lineB = {
        when {
            reading == null -> if (!gaveUp) PanelLoading(TextRole.CAPTION, PanelLook.PH_CAPTION_W)
            caption.forms.isNotEmpty() -> PanelText(caption.forms, if (caption.tone == Tone.PLAIN) TextRole.CAPTION else TextRole.STATE,
                toneColour(g, caption.tone), align = if (centred) TextAlign.Center else TextAlign.Start, fillWidth = centred)
        }
    }) { PanelHero(reading, colour, widest, role = role, word = word, trailing = trailing, trailingColor = trailingColour, words = words) }
}

/** A Value (line A, its fit on [widest]) over a caption (line B) in ONE [PanelBlock]; [end] = both right-aligned (a Half row's
 *  right column: on the hero's baseline). [value] null = not read yet (a placeholder). */
@Composable
internal fun ValueBlock(value: String?, colour: Color, caption: Caption, modifier: Modifier = Modifier, widest: String? = null,
                        end: Boolean = false, word: Boolean = false) {
    val g = LocalGlass.current
    val align = if (end) TextAlign.End else TextAlign.Start
    PanelBlock(modifier.fillMaxWidth(), lineB = {
        when {
            value == null -> Box(Modifier.fillMaxWidth(), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
                PanelLoading(TextRole.CAPTION, PanelLook.PH_CAPTION_W) }
            caption.forms.isNotEmpty() -> PanelText(caption.forms, if (caption.tone == Tone.PLAIN) TextRole.CAPTION else TextRole.STATE,
                toneColour(g, caption.tone), align = align, fillWidth = end)
        }
    }) {
        if (value == null) Box(Modifier.fillMaxWidth(), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
            PanelLoading(TextRole.VALUE, PanelLook.PH_VALUE_W) }
        // 1.5.1 (panel polish round 2, A2): a reading's units small in textSecondary ("9.6 W", "−10 %/h"); a word as it is
        else PanelText(value, TextRole.VALUE, colour, widest = if (word) null else widest, align = align, fillWidth = end,
            unitColor = if (word) Color.Unspecified else g.textSecondary)
    }
}

/** An empty widget: its 20 dp icon and its text (Body, textTertiary, up to two lines). 1.5.1 (panel polish round 2, A8, rule
 *  R4): the one empty look, centred in the card's height (it sat on line A, at the top, with one line: four different empty
 *  looks). */
@Composable
internal fun EmptyBlock(icon: ImageVector?, forms: List<String>, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
        PanelEmpty(icon, forms, lines = 2, modifier = Modifier.fillMaxWidth())
    }
}

// ── Brightness, Volume, Brightness and volume ────────────────────────────

/** Brightness and volume side by side: the two halves of the old card. A row high: each half its Both slider, its
 *  expand button opens the level sheet; two rows high: each half shows Both, Top and Bottom. 1.5.1 (phase B): ONE card, its
 *  halves split by a divider (the track, inset 8 dp); each half has its own title row, the widget none (two rows high:
 *  22 + 120 would be 142 of 142 dp). */
@Composable
internal fun LevelsWidget(size: CellSize) {
    GlassPanel(Modifier.fillMaxSize(), radius = Radii.Card) {
        Row(Modifier.fillMaxSize()) {
            LevelHalf(brightness = true, size = size, modifier = Modifier.weight(1f).fillMaxHeight(), card = false)
            PanelDivider()
            LevelHalf(brightness = false, size = size, modifier = Modifier.weight(1f).fillMaxHeight(), card = false)
        }
    }
}

/** One level widget (Brightness or Volume): its title and its sliders, as the old card's half. 1.5.1 (phase B): the one
 *  padding (12 / 8) and the title row (its widget's icon and name, as the Add list's), then the sliders: 16 + 6 + 30 = 52
 *  of 59 dp a row high, 16 + 6 + 3 x 30 + 2 x 4 = 120 of 142 two rows high. [card] false = a half of [LevelsWidget]'s one
 *  card (it draws the card). 1.5.1 (panel polish B2): the sliders in the panel's look (`panel = true`: no "Both" label
 *  a row high, "Mixed", a neutral expand button; 16 + 6 + 30 = 52 of 59 dp, 22 + 3 x 36 + 2 x 6 = 142 of 143 dp two rows
 *  high), anchored at the top; Volume's icon is the muted speaker while the volume is at 0. */
@Composable
private fun LevelHalf(brightness: Boolean, size: CellSize, modifier: Modifier, card: Boolean = true) {
    val arranging = LocalArranging.current
    val oneRow = size.h == 1
    val kind = if (brightness) "brightness" else "volume"
    val title = WidgetCatalog.ALL.getValue(kind).title
    val header: @Composable (Boolean) -> Unit = { muted -> PanelTitleRow(levelIcon(kind, muted), title) }
    val body: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().then(inert(arranging)).panelPadding()) {
            if (brightness) BrightnessSliders(compact = true, sideExit = true, foldSheet = oneRow, collapsible = oneRow, panel = true, header = header)
            else VolumeSliders(compact = true, sideExit = true, foldSheet = oneRow, collapsible = oneRow, panel = true, header = header)
        }
    }
    if (card) GlassPanel(modifier, radius = Radii.Card) { body() } else Box(modifier) { body() }
}

/** A level widget's title icon: its own ([widgetIcon]); Volume at 0 the muted speaker. Pure. */
internal fun levelIcon(kind: String, muted: Boolean): ImageVector =
    if (kind == "volume" && muted) Icons.Rounded.VolumeOff else widgetIcon(kind)

// ── Battery ──────────────────────────────────────────────────────────────

@Composable
private fun BatteryWidget(size: CellSize, env: WidgetEnv) {
    val stats = LocalPanelStats.current ?: return
    UseSlowReads(stats)
    UseHardware(stats)
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val plug = stats.plug
    val pct = stats.snap?.battery
    val plugged = plug?.plugged == true
    val big = BatteryWords.big(pct)
    val under = BatteryWords.under(plugged, plug?.phrase, stats.hoursLeft)
    val extra = BatteryWords.extra(stats.watts, plug?.limit == true, plug?.direct == true)
    // 1.5.1 (panel polish B2, decision b): the level as ONE reading ("64 %"), coloured only for an alert:
    // plugged in green with a bolt after it (charging beats low), 30 % warn, 15 % danger, else the text colour; the caption
    // says it in words; the bar neutral (a readout, not a slider) unless it alerts
    val reading = if (stats.snap == null) null else pct?.let { "$it %" } ?: "…"
    val hero = levelColour(g, pct, plugged, g.textPrimary)
    val bar = levelColour(g, pct, plugged, g.textSecondary)
    val bolt = if (plugged) Icons.Rounded.Bolt else null
    val heat = HeatRules.battery(stats.snap?.batteryTemp)
    val temp = stats.snap?.batteryTemp?.let { BatteryWords.deg(it) }
    // the slower reads (the charger, the draw) come a moment after the hardware: placeholders until then
    val slow = plug != null
    val watts = if (!slow) null else BatteryWords.watts(stats.watts) ?: "…"
    val fullIn = BatteryWords.fullIn(plugged, stats.fullInMs)
    WidgetShell({ openPage(ctx, HubPage.BATTERY, env) }, BatteryWords.spoken(big, under, extra)) {
        if (size.w < PanelGridRules.COLS) {
            // a Half row: the level over its caption (149 dp: the caption's ladder), the draw over the temperature in a fixed
            // 72 dp column at the right (1.5.1 panel polish round 2, A14: it took 40 % and cut the caption), the bar under both
            val caption = remember(pct, plugged, plug?.phrase, stats.hoursLeft, stats.fullInMs) {
                BatteryWords.levelCaption(pct, plugged, plug?.phrase, stats.hoursLeft, stats.fullInMs)
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PanelLook.COL_GAP)) {
                    HeroBlock(reading, hero, BatteryWords.WIDEST_PCT, caption, Modifier.weight(1f), word = reading == "…",
                        trailing = bolt, trailingColour = g.positive)
                    ValueBlock(watts, g.textPrimary, BatteryWords.tempCaption(temp, heat, short = true), Modifier.width(WidgetDims.RIGHT_COL),
                        widest = BatteryWords.WIDEST_W, end = true, word = watts == "…")
                }
                Spacer(Modifier.height(PanelLook.BAR_GAP))
                Bar(pct?.let { it / 100f }, bar)
            }
        }
        else {
            // a Full row: the level (its bar under it), the time left (plugged in: the time to full, or where the 80 % limit
            // stops it; neither known: no slot, never a word in a number's place), the draw, the temperature; one hero scale
            // round-2 review (finding 4): until the slower reads come (the charger unknown) the time slot is a placeholder in
            // the four-slot row, never "…"; three slots only once the charger is known
            val second = BatteryWords.secondSlot(plugged, fullIn != null, plug?.limit == true, pct)
            val left = when {
                reading == null || !slow -> null
                second == BatteryWords.Second.FULL_IN -> fullIn
                second == BatteryWords.Second.STOPS_AT -> BatteryWords.limitLevel()
                else -> stats.hoursLeft?.let { durationWords(it) } ?: "…"
            }
            val slots = remember(second) {
                if (second == BatteryWords.Second.NONE) listOf(0, 2, 3) else listOf(0, 1, 2, 3)
            }
            PanelSlots(slots.size, Modifier.fillMaxWidth(), widest = if (slots.size == 4) BatteryWords.WIDEST_TIME else BatteryWords.WIDEST_W) { i ->
                when (slots[i]) {
                    0 -> HeroBlock(reading, hero, BatteryWords.WIDEST_PCT, BatteryWords.levelCaption(pct, plugged, plug?.phrase, null),
                        word = reading == "…", trailing = bolt, trailingColour = g.positive) { Bar(pct?.let { it / 100f }, bar) }
                    1 -> HeroBlock(left, g.textPrimary, BatteryWords.WIDEST_TIME, Caption(listOf(BatteryWords.secondCaption(second))),
                        word = left == "…")
                    2 -> HeroBlock(watts, g.textPrimary, BatteryWords.WIDEST_W, BatteryWords.powerCaption(plug?.limit == true, plug?.direct == true),
                        word = watts == "…")
                    else -> HeroBlock(if (stats.snap == null) null else temp ?: "…", heatColour(g, heat), BatteryWords.WIDEST_DEG,
                        BatteryWords.tempCaption(temp, heat, short = false), word = temp == null)
                }
            }
        }
    }
}

// ── Temperatures ─────────────────────────────────────────────────────────

@Composable
private fun TempsWidget(size: CellSize, env: WidgetEnv) {
    val stats = LocalPanelStats.current ?: return
    UseHardware(stats)
    val g = LocalGlass.current
    val arranging = LocalArranging.current
    val r = stats.readings(null)
    val tick = PanelHistory.tick.intValue
    val sample = LocalWidgetSample.current
    val full = size.w >= PanelGridRules.COLS
    // phase B review: the history's lines are made once per reading (or per 5 s slot, as the points age), not on every
    // 1 s recomposition: no list built in composition while nothing changed
    val slot = android.os.SystemClock.uptimeMillis() / PanelHistory.EVERY_MS
    val pts = remember(tick, slot, full, sample) { if (full) sample?.history ?: PanelHistory.points() else emptyList() }
    val any = remember(pts) { TempsWords.hasPoints(pts) }
    val cpuLine = remember(pts, size.h) { if (full && size.h == 1) HistoryRing.line(pts) { it.cpuTemp } else emptyList() }
    val cpuScale = remember(cpuLine) { HistoryRing.range(cpuLine)?.let { GraphScale.temps(it.first, it.second) } }
    val graphs = remember(pts, size.h) { if (full && size.h >= 2) TempsWords.graphLines(pts) else emptyList() }
    val spoken = TempsWords.spoken(DetailsText.big("cpu", r), DetailsText.big("gpu", r), DetailsText.under("battery", r)) +
        if (full && any) ", " + TempsWords.SPAN else ""
    val loading = r.snap == null
    // 1.5.1 (panel polish B2): two rows high, the title row; 1.5.1 (panel polish round 2, A13): with the
    // battery's temperature at its right (a caption; warm or hot in its state's words and colour)
    val title: (@Composable () -> Unit)? = if (PanelLayoutRules.showsTitle("temps", size)) {
        { PanelTitleRow(widgetIcon("temps"), WidgetCatalog.ALL.getValue("temps").title) { TempsBatteryStatus(r) } }
    } else null
    WidgetShell(env.openDetails.takeUnless { arranging }, spoken, title) {
        when {
            // a Half row: CPU, GPU and the battery, each a number over its name, one hero scale
            size.w < PanelGridRules.COLS -> PanelSlots(TempsWords.ALL.size, Modifier.fillMaxWidth(), widest = TempsWords.WIDEST) { i -> TempSlot(TempsWords.ALL[i], r) }
            // a row high: the three numbers (60 %), 16 dp, the CPU's last 10 minutes as a block (40 %): the graph on line A,
            // its legend on line B; no history yet: the empty frame with "Shows when a game is open"; loading: the loading
            // wash and a caption placeholder
            size.h == 1 -> Row(Modifier.fillMaxWidth()) {
                PanelSlots(TempsWords.ALL.size, Modifier.weight(1f), widest = TempsWords.WIDEST) { i -> TempSlot(TempsWords.ALL[i], r) }
                Spacer(Modifier.width(WidgetDims.TEMPS_GRAPH_GAP))
                // round-2 review (finding 2): line A is always a picture (the frame, the loading wash or the graph): centred in
                // its line, never on the hero's baseline (the empty frame's message passed its baseline up: 5 dp lower)
                PanelBlock(Modifier.weight(WidgetDims.PICTURE_WEIGHT), pictureA = true, lineB = {
                    if (loading) PanelLoading(TextRole.CAPTION, PanelLook.PH_CAPTION_W)
                    else if (any) Row(verticalAlignment = Alignment.CenterVertically) {
                        LegendDot(g.accent); Spacer(Modifier.width(PanelLook.LINE_GAP))
                        PanelText(TempsWords.CPU_GRAPH, TextRole.CAPTION, g.textTertiary)
                    }
                }) {
                    val box = Modifier.fillMaxWidth().height(PanelLook.LINE_A)
                    when {
                        loading -> PanelGraphFrame(box, loading = true)
                        !any -> PanelGraphFrame(box, message = NEEDS_GAME)
                        else -> Sparkline(cpuLine, g.accent, box, min = cpuScale?.first, max = cpuScale?.second)
                    }
                }
            }
            // two rows high (1.5.1 panel polish round 2, A13): two 54 dp bands, 8 dp apart (22 + 54 + 8 + 54 = 138 of 143 dp):
            // the temperatures (CPU, GPU: a hero over its legend) beside their graph, then the loads (a number over its legend)
            // beside theirs; no history: ONE empty frame over both graph areas; loading: one loading frame
            else -> Row(Modifier.fillMaxWidth()) {
                Column(Modifier.width(WidgetDims.TEMPS_LEFT)) {
                    PanelSlots(TempsWords.BIG.size, Modifier.fillMaxWidth().height(WidgetDims.TEMPS_BAND), widest = TempsWords.WIDEST) { i ->
                        val id = TempsWords.BIG[i]
                        val h = TempsWords.hero(id, r)
                        TempsBandSlot(if (loading) null else h.text, heatColour(g, DetailsText.heat(id, r)), TempsWords.WIDEST,
                            TempsWords.caption(id, r), if (i == 0) g.accent else g.seriesB, TextRole.HERO, word = h.word)
                    }
                    Spacer(Modifier.height(PanelLook.COL_GAP))
                    PanelSlots(TempsWords.BIG.size, Modifier.fillMaxWidth().height(WidgetDims.TEMPS_BAND), widest = TempsWords.WIDEST_LOAD,
                        role = TextRole.NUMBER) { i ->
                        val load = if (i == 0) r.snap?.cpuLoad else r.snap?.gpuLoad
                        TempsBandSlot(if (loading) null else load?.let { "$it %" } ?: "…", g.textPrimary, TempsWords.WIDEST_LOAD,
                            Caption(listOf(TempsWords.LOADS[i])), if (i == 0) g.accent else g.seriesB, TextRole.NUMBER, word = load == null)
                    }
                }
                Spacer(Modifier.width(WidgetDims.TEMPS_GRAPH_GAP))
                Column(Modifier.weight(1f)) {
                    val temp = graphs.getOrNull(0)
                    val load = graphs.getOrNull(1)
                    if (loading || !any || temp == null || load == null) {
                        PanelGraphFrame(Modifier.fillMaxWidth().height(WidgetDims.TEMPS_BAND * 2 + PanelLook.COL_GAP), loading = loading,
                            message = if (loading) null else NEEDS_GAME)
                    } else {
                        for ((i, line) in listOf(temp, load).withIndex()) {
                            if (i > 0) Spacer(Modifier.height(PanelLook.COL_GAP))
                            val box = Modifier.fillMaxWidth().height(WidgetDims.TEMPS_BAND)
                            Box(box) {
                                Sparkline(line.a, g.accent, box, min = line.lo, max = line.hi)
                                Sparkline(line.b, g.seriesB, box, min = line.lo, max = line.hi, washAlpha = 0f)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A temperature: its reading (coloured only when warm or hot) over its name, or the state in words ("CPU · hot"). The
 *  placeholders until the sampler first read. */
@Composable
private fun TempSlot(id: String, r: PanelReadings) {
    val g = LocalGlass.current
    val h = TempsWords.hero(id, r)
    val caption = remember(id, r.snap?.cpuTemp, r.snap?.gpuTemp, r.snap?.batteryTemp) { TempsWords.caption(id, r) }
    HeroBlock(if (r.snap == null) null else h.text, heatColour(g, DetailsText.heat(id, r)), TempsWords.WIDEST, caption, word = h.word)
}

/** 1.5.1 (panel polish round 2, A13): a Temperatures two-row band's slot: [reading] ([role]: a hero or a load's number) over
 *  its legend (the series' dot in [dot], 4 dp, its name; warm or hot: the state in words, "CPU · hot"). Null = loading. */
@Composable
private fun TempsBandSlot(reading: String?, colour: Color, widest: String, caption: Caption, dot: Color, role: TextRole, word: Boolean) {
    val g = LocalGlass.current
    PanelBlock(Modifier.fillMaxWidth(), lineB = {
        if (reading == null) PanelLoading(TextRole.CAPTION, PanelLook.PH_CAPTION_W)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            LegendDot(dot); Spacer(Modifier.width(PanelLook.LINE_GAP))
            PanelText(caption.forms, if (caption.tone == Tone.PLAIN) TextRole.CAPTION else TextRole.STATE,
                if (caption.tone == Tone.PLAIN) g.textSecondary else toneColour(g, caption.tone))
        }
    }) { PanelHero(reading, colour, widest, role = role, word = word) }
}

/** Temperatures two rows high, its title row's status: the battery's temperature ("Battery 38°", a caption in textSecondary;
 *  warm or hot: "Battery 43° · warm" in the STATE role and its colour); loading: a caption placeholder. */
@Composable
private fun TempsBatteryStatus(r: PanelReadings) {
    val g = LocalGlass.current
    if (r.snap == null) { PanelLoading(TextRole.CAPTION, PanelLook.PH_CAPTION_W); return }
    val battery = remember(r.snap.batteryTemp) { TempsWords.batteryValue(r) }
    PanelText(battery.forms, if (battery.tone == Tone.PLAIN) TextRole.CAPTION else TextRole.STATE,
        if (battery.tone == Tone.PLAIN) g.textSecondary else toneColour(g, battery.tone))
}

// ── Controllers ──────────────────────────────────────────────────────────

/**
 * Controllers. 1.5.1 (panel polish B2): a Full row = up to [ControllerWords.SLOTS] slots, each its player's badge
 * (a neutral disc with the number; none yet: no badge), its type (the Thor's own controls or a controller), its battery
 * dots at the right (0 to 4 as the controller reports: the first dot red at 0, amber at 1), the name under it on up to two
 * lines (20 + 3 + 36 = 59 dp); the controller lock only when it is on, in a free slot ("Locked to top"). A Half row = up
 * to four [badge, dots] groups over "Player 1: … · 3 connected" (or "3 connected"). TalkBack reads each controller and its
 * battery in words.
 * 1.5.1 (panel polish round 2, B7): a Full row's line A is one left-aligned run (badge, 4 dp, type icon, 6 dp, dots: the dots
 * beside their own player, never at the far right next to the next one), each slot ending 4 dp before its divider; a
 * controller at 1 or 0 of 4 says it in words under a one-line name ("Battery low" warn, "Battery empty" danger: never by
 * colour alone, decision b); the lock in Body on the names' line. A Half row: [badge, dots] groups 3 dp inside, 8 dp
 * between (four fit 229 dp: PanelWidgetsMoreTest), its caption the emptiest controller's battery in words when one is low.
 */
@Composable
private fun ControllersWidget(size: CellSize, env: WidgetEnv) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    @Suppress("UNUSED_VARIABLE") val v = ExtPadsCtl.version.intValue
    val seats = LocalWidgetSample.current?.seats ?: run {          // the debug gallery's fixed seats; null = live
        val pads = ExtPadsCtl.byPlayer().filter { !it.away }
        val thorNo = if (pads.isEmpty()) 1 else ExtPadsCtl.playerNo(ctx, null).now
        listOf(ControllerWords.Seat(thorNo, NavPages.title(HubPage.THOR), -1, builtIn = true)) +
            pads.map { ControllerWords.Seat(ExtPadsCtl.playerNo(ctx, it).now, it.name, it.battery) }
    }
    val lockTop = AppSettings.focusLockTop
    val lock = if (AppSettings.focusLockEnabled) ControllerWords.locked(lockTop) else null
    val full = size.w >= PanelGridRules.COLS
    val shown = remember(seats) { ControllerWords.sorted(seats).take(ControllerWords.SLOTS) }
    val lockSlot = full && lock != null && shown.size < ControllerWords.SLOTS
    // 1.5.1 (panel polish round 2, B7): the emptiest controller at 1 or 0 of 4, said in words (TalkBack too)
    val low = remember(seats) { ControllerWords.lowSeat(seats) }
    val spoken = ControllerWords.lines(seats, ControllerWords.SLOTS) + listOfNotNull(lock, low?.let { ControllerWords.lowLine(it) })
    val seatNeeds = rememberSeatNeeds(shown, lock, lockSlot)
    // round-2 review (finding 3): joined by ", " (the D#128 convention: trSpoken translates each piece, "Player {1}: battery
    // low" included; a ". " join went whole to one pattern and was never translated)
    WidgetShell({ openPage(ctx, HubPage.CONTROLLER, env) }, spoken.joinToString(", ")) {
        if (!full) PanelBlock(Modifier.fillMaxWidth(), pictureA = true, lineB = {
            if (low != null) PanelText(ControllerWords.lowLine(low), TextRole.STATE, toneColour(g, ControllerWords.lowTone(low.battery)))
            else PanelText(ControllerWords.halfLine(seats), TextRole.CAPTION, g.textTertiary)
        }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.SEAT_GROUP_GAP)) {
                for (s in shown) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.SEAT_INNER_GAP)) {
                    SeatBadge(s.number)
                    if (ControllerWords.pips(s.battery) >= 0) SeatPips(s.battery)
                    else Icon(ControllerWords.icon(s), null, tint = g.textSecondary, modifier = Modifier.size(PanelLook.SLOT_ICON))
                }
            }
        }
        // 1.5.1 (panel polish round 3, item 6c): the slots weighted by what they hold (a long name gets the room a short one
        // leaves; equal when every one fits its share)
        // 1.5.1 (panel polish round 4, B): each slot's one-line need first, its two-line need only when the row is short
        else PanelSlots(ControllerWords.SLOTS, Modifier.fillMaxWidth(), filled = shown.size + if (lockSlot) 1 else 0,
            needs = seatNeeds.one, tight = seatNeeds.two) { i ->
            val s = shown.getOrNull(i)
            if (s != null) SeatSlot(s)
            else if (lockSlot && i == shown.size) Column(Modifier.padding(end = WidgetDims.SEAT_END)) {
                Box(Modifier.height(WidgetDims.SEAT_LINE_A), contentAlignment = Alignment.CenterStart) {
                    Icon(Icons.Rounded.Lock, null, tint = g.textSecondary, modifier = Modifier.size(PanelLook.SLOT_ICON))
                }
                Spacer(Modifier.height(WidgetDims.SEAT_LINE_GAP))
                PanelText(lock!!, TextRole.BODY, g.textPrimary, lines = 2, balanced = true)
            }
        }
    }
}

/** 1.5.1 (panel polish round 3, item 6): text widths in dp in the panel's roles, measured with the panel's measurer ([tr]'d,
 *  one line, as [PanelText] draws them). Made inside a remember only ([rememberNeeds]). */
private class PanelNeeds(private val m: androidx.compose.ui.text.TextMeasurer, private val d: androidx.compose.ui.unit.Density,
                         private val sense: String?) {
    private val st = app.wayfinder.ui.PanelType.styles(d.fontScale)
    /** [s] translated, on one line. */
    fun text(s: String, role: TextRole): Float =
        m.measure(app.wayfinder.ui.tr(s, sense), st[role.ordinal], maxLines = 1, softWrap = false, density = d).size.width / d.density
    /** Round-3 review (finding 3): the least width [s] translated takes on two lines, broken between its words
     *  ([ArrangeRowFit.twoLines]: each word measured; between two words of a line the space the whole one-line name gives
     *  them); never under its widest word (it replaces the widest word or half the one-line width, which under-measured
     *  "DualSense Wireless Controller"). */
    fun twoLines(s: String, role: TextRole): Float {
        val words = app.wayfinder.ui.tr(s, sense).split(' ').filter { it.isNotEmpty() }.map { m.measure(it, st[role.ordinal], maxLines = 1, softWrap = false, density = d).size.width / d.density }
        val space = if (words.size > 1) ((text(s, role) - words.sum()) / (words.size - 1)).coerceAtLeast(0f) else 0f
        return maxOf(ArrangeRowFit.twoLines(words, space), words.maxOrNull() ?: 0f)
    }
}

/** [block]'s needs, measured once per [key], font scale, density, language and sense (the perf rule: never per frame). */
@Composable
private fun rememberNeeds(key: Any?, block: (PanelNeeds) -> List<Dp>): List<Dp> {
    val m = app.wayfinder.ui.rememberPanelMeasurer()
    val d = androidx.compose.ui.platform.LocalDensity.current
    val sense = app.wayfinder.ui.LocalWordSense.current
    val gen = app.wayfinder.ui.LangState.gen.intValue
    return remember(key, d, gen, sense, m) { block(PanelNeeds(m, d, sense)) }
}

/** 1.5.1 (panel polish round 3, item 6c): a Full row of Controllers' slot needs (dp): a seat = the wider of its line A run
 *  (badge, type icon, dots) and its words (low: its one-line name or its low word; else a two-line name: the least width
 *  that holds it on two lines, [PanelNeeds.twoLines]; round-3 review, finding 3: half its one-line width under-measured
 *  "DualSense Wireless Controller"), then [WidgetDims.SEAT_END]; the lock = its icon or its two-line words; an empty slot
 *  nothing. 1.5.1 (panel polish round 4, B): [SeatNeeds.one] = the same with every name and the lock on ONE line (a low
 *  seat's is the same in both), [SeatNeeds.two] = the two-line needs above: the row takes one line while it fits
 *  ([app.wayfinder.ui.SlotSplit.pick]). */
@Composable
private fun rememberSeatNeeds(shown: List<ControllerWords.Seat>, lock: String?, lockSlot: Boolean): SeatNeeds {
    val both = rememberNeeds(Triple(shown, lock, lockSlot)) { n ->
        val dots = PanelLook.PIP.value * PanelLook.PIPS + PanelLook.PIP_GAP.value * (PanelLook.PIPS - 1)
        val one = ArrayList<Dp>(ControllerWords.SLOTS); val two = ArrayList<Dp>(ControllerWords.SLOTS)
        for (i in 0 until ControllerWords.SLOTS) {
            val s = shown.getOrNull(i)
            when {
                s != null -> {
                    val lineA = (if (s.number > 0) WidgetDims.SEAT_BADGE.value + WidgetDims.SEAT_BADGE_GAP.value else 0f) +
                        PanelLook.SLOT_ICON.value + (if (ControllerWords.pips(s.battery) >= 0) WidgetDims.ICON_GAP.value + dots else 0f)
                    val low = ControllerWords.lowWord(s)
                    val flat = if (low != null) maxOf(n.text(s.name, TextRole.BODY), n.text(low, TextRole.STATE)) else n.text(s.name, TextRole.BODY)
                    val words = if (low != null) flat else n.twoLines(s.name, TextRole.BODY)
                    one += (maxOf(lineA, flat) + WidgetDims.SEAT_END.value).dp
                    two += (maxOf(lineA, words) + WidgetDims.SEAT_END.value).dp
                }
                lockSlot && lock != null && i == shown.size -> {
                    one += (maxOf(PanelLook.SLOT_ICON.value, n.text(lock, TextRole.BODY)) + WidgetDims.SEAT_END.value).dp
                    two += (maxOf(PanelLook.SLOT_ICON.value, n.twoLines(lock, TextRole.BODY)) +
                        WidgetDims.SEAT_END.value).dp
                }
                else -> { one += 0.dp; two += 0.dp }
            }
        }
        one + two
    }
    return remember(both) { SeatNeeds(both.subList(0, ControllerWords.SLOTS), both.subList(ControllerWords.SLOTS, both.size)) }
}

/** 1.5.1 (panel polish round 4, B): a Full row's slot needs (dp), each slot on one line ([one]) and on two ([two]). */
private class SeatNeeds(val one: List<Dp>, val two: List<Dp>)

/** A Full row's controller: line A one left-aligned run (its badge, 4 dp, its type icon, 6 dp, its battery dots); then its
 *  name on two lines, or, at 1 or 0 of 4, on one line over "Battery low" / "Battery empty" (STATE, warn / danger). The slot
 *  ends [WidgetDims.SEAT_END] before its divider. */
@Composable
private fun SeatSlot(s: ControllerWords.Seat) {
    val g = LocalGlass.current
    val lowWord = ControllerWords.lowWord(s)
    Column(Modifier.padding(end = WidgetDims.SEAT_END)) {
        Row(Modifier.fillMaxWidth().height(WidgetDims.SEAT_LINE_A), verticalAlignment = Alignment.CenterVertically) {
            if (s.number > 0) { SeatBadge(s.number); Spacer(Modifier.width(WidgetDims.SEAT_BADGE_GAP)) }
            Icon(ControllerWords.icon(s), null, tint = g.textSecondary, modifier = Modifier.size(PanelLook.SLOT_ICON))
            if (ControllerWords.pips(s.battery) >= 0) { Spacer(Modifier.width(WidgetDims.ICON_GAP)); SeatPips(s.battery) }
        }
        Spacer(Modifier.height(WidgetDims.SEAT_LINE_GAP))
        // round-2 review (finding 5, R1): the names of a row's slots never shrink one by one ("…" at full size)
        if (lowWord == null) PanelText(s.name, TextRole.BODY, g.textPrimary, lines = 2, floor = 1f, balanced = true)
        else {
            PanelText(s.name, TextRole.BODY, g.textPrimary, floor = 1f)
            PanelText(lowWord, TextRole.STATE, toneColour(g, ControllerWords.lowTone(s.battery)))
        }
    }
}

/** A player's number on a neutral disc (the track); none yet (0): nothing (never "-"). The caller puts the gap after it. */
@Composable
private fun SeatBadge(number: Int) {
    if (number <= 0) return
    val g = LocalGlass.current
    Box(Modifier.size(WidgetDims.SEAT_BADGE).background(g.track, CircleShape), contentAlignment = Alignment.Center) {
        PanelText(number.toString(), TextRole.KICKER, g.textPrimary, align = TextAlign.Center, fillWidth = true)
    }
}

/** A controller's battery as pips ([ControllerWords.pips]; not read: nothing), coloured by its level (#13): 0 the first
 *  dot in danger, 1 warn, 2 to 4 the text colour (colour only for an alert). */
@Composable
private fun SeatPips(battery: Int) {
    val g = LocalGlass.current
    Pips(ControllerWords.pips(battery), levelColour(g, ControllerWords.percent(battery), false, g.textPrimary))
}

// ── App pairs ────────────────────────────────────────────────────────────

/**
 * App pairs. 1.5.1 (panel polish B2): the title row at both sizes, "All pairs ›" at its right (a text action: no
 * fill, the focus ring only). A row high up to three pair tiles (inner controls, 37 dp: the two apps' icons overlapping, then
 * the name). Filled in order, no holes.
 * 1.5.1 (panel polish round 2, B8): the tiles of a row share its width (1 or 2 pairs: wider tiles); two rows high 1 to 3
 * pairs make ONE row of tiles the full 118 dp tall (32 dp icons over the name), 4 to 6 two rows of 56 dp, the top one the
 * larger half (4 = 2 + 2, 5 = 3 + 2, 6 = 3 + 3: [PairsWords.rows]): no holes. A row's names share one size, never smaller
 * than at font scale 1 ("…"). An app that is gone or not set: a rounded square with its initial ([PairAppIcon]). "All pairs ›"
 * is a quiet Kicker whose text ends on the content's edge. None saved: no "All pairs ›", no second pairs icon (the title row
 * has it); a row high "No app pairs yet" and Save these two (a fill-only inner control); two rows high a centred block that
 * says what a pair is, then the button.
 */
@Composable
private fun PairsWidget(size: CellSize, env: WidgetEnv) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val arranging = LocalArranging.current
    // the debug gallery's fixed names and apps (its buttons do nothing); null = the saved pairs, named live
    val gallery = LocalWidgetSample.current
    val sample = gallery?.pairs
    val pairs = sample?.indices?.map { i -> gallery.pairApps?.getOrNull(i).let { AppPair(i.toLong(), it?.first, it?.second) } } ?: Layouts.pairs.toList()
    val shown = pairs.take(PairsWords.cap(size))
    val names = remember(shown, sample) { shown.map { p -> sample?.getOrNull(p.id.toInt()) ?: PanelShortcuts.info(ctx, "pair:${p.id}")?.name ?: "?" } }
    val save = { if (!arranging && sample == null) env.openPairs() }
    val title: (@Composable () -> Unit)? = if (PanelLayoutRules.showsTitle("pairs", size)) {
        { PanelTitleRow(widgetIcon("pairs"), WidgetCatalog.ALL.getValue("pairs").title, if (shown.isEmpty()) null else ({
            // taller than the 16 dp title row: centred on it (into the padding above and the 6 dp gap under it)
            PanelTextAction(PairsWords.MORE, { if (!arranging && sample == null) env.openPairs() },
                Modifier.wrapContentHeight(unbounded = true), color = g.textSecondary, role = TextRole.KICKER, end = true)
        })) }
    } else null
    ControlsShell(title) {
        if (shown.isEmpty()) {
            if (size.h >= 2) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                PanelText(PairsWords.NONE, TextRole.BODY, g.textSecondary, align = TextAlign.Center, fillWidth = true)
                Spacer(Modifier.height(WidgetDims.ROW_GAP.dp))
                PanelText(PairsWords.WHAT, TextRole.CAPTION, g.textTertiary, lines = 2, align = TextAlign.Center, fillWidth = true)
                Spacer(Modifier.height(WidgetDims.GAP.dp))
                PairsSave(save)
            }
            else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.GAP.dp)) {
                PanelEmpty(null, PairsWords.NONE, modifier = Modifier.weight(1f))
                PairsSave(save, Modifier.wrapContentHeight(unbounded = true))
            }
        }
        else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WidgetDims.PAIR_ROW_GAP)) {
            val rows = PairsWords.rows(shown.size, size.h >= 2)
            val big = size.h >= 2 && rows.size == 1
            val look = if (big) PairLook.BIG else if (size.h >= 2) PairLook.TALL else PairLook.ROW
            // 1.5.1 (panel polish round 3, item 6d): each tile's need (its name, and a row high its icons, then its padding):
            // a long name gets the room its neighbours leave ([app.wayfinder.ui.SlotSplit]; equal when all fit their share)
            // round-3 review (finding 1): [fixed] = a tile's part that is not its name; the row gives its names ONE scale
            val fixed = (if (look == PairLook.ROW) PanelLook.SLOT_ICON.value * 2 - WidgetDims.PAIR_OVERLAP.value + WidgetDims.ICON_GAP.value else 0f) +
                2 * WidgetDims.PART_PAD.value
            val needs = rememberNeeds(names to look) { n -> names.map { (fixed + n.text(it, TextRole.BODY)).dp } }
            var from = 0
            for (count in rows) {
                val row = shown.subList(from, from + count)
                val rowNames = names.subList(from, from + count)
                val rowNeeds = needs.subList(from, from + count)
                from += count
                app.wayfinder.ui.PanelWeightedRow(rowNeeds, WidgetDims.GAP.dp, Modifier.fillMaxWidth(), fixed = fixed.dp) {
                    row.forEachIndexed { i, p ->
                        val h = when { big -> WidgetDims.PAIR_AREA; size.h >= 2 -> WidgetDims.PAIR_TALL; else -> WidgetDims.PAIR_ROW }
                        PairTile(rowNames[i], rowNames, p.top, p.bottom, look, Modifier.height(h)) {
                            if (!arranging && sample == null) env.after(PairsWords.OPEN_MS) { ForegroundAppService.open("pair:" + p.id) }
                        }
                    }
                }
            }
        }
    }
}

/** App pairs' Save these two: a fill-only inner control (40 dp, Body), A = [onClick] (the pairs' own sheet, as before). */
@Composable
private fun PairsSave(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    FocusableGlass(onClick = onClick, modifier = modifier.height(WidgetDims.PAIR_BUTTON), radius = Radii.KeyCap, inner = true,
        contentAlignment = Alignment.Center) {
        PanelText(PairsWords.SAVE, TextRole.BODY, g.textPrimary, Modifier.padding(horizontal = WidgetDims.SLOT_PAD))
    }
}

/** A pair tile's look: a row high (20 dp icons before the name), two rows high (24 dp over it), one full-height row (32 dp). */
private enum class PairLook { ROW, TALL, BIG }

/** One pair as an inner control: the two apps' icons overlapping (a row high before the name; else over it, centred), the
 *  name in Body (one line, "…", the size its row's [names] share, never under font scale 1's). */
@Composable
private fun PairTile(name: String, names: List<String>, top: String?, bottom: String?, look: PairLook, modifier: Modifier, onClick: () -> Unit) {
    val g = LocalGlass.current
    FocusableGlass(onClick = onClick, modifier = modifier, radius = Radii.KeyCap, inner = true, contentAlignment = Alignment.Center) {
        if (look != PairLook.ROW) Column(Modifier.fillMaxWidth().padding(horizontal = WidgetDims.PART_PAD), horizontalAlignment = Alignment.CenterHorizontally) {
            if (look == PairLook.BIG) PairIcons(top, bottom, WidgetDims.PAIR_ICON_BIG, WidgetDims.PAIR_OVERLAP_BIG)
            else PairIcons(top, bottom, WidgetDims.PAIR_ICON_TALL, WidgetDims.PAIR_OVERLAP_TALL)
            Spacer(Modifier.height(if (look == PairLook.BIG) WidgetDims.GAP.dp else WidgetDims.ROW_GAP.dp))
            PanelText(name, TextRole.BODY, g.textPrimary, align = TextAlign.Center, fillWidth = true, floor = 1f, group = names)
        }
        // round-2 review (finding 8): centred, as the TALL and BIG looks (one pair a row high stretches to 474 dp)
        else Row(Modifier.fillMaxWidth().padding(horizontal = WidgetDims.PART_PAD), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            PairIcons(top, bottom, PanelLook.SLOT_ICON, WidgetDims.PAIR_OVERLAP)
            Spacer(Modifier.width(WidgetDims.ICON_GAP))
            PanelText(name, TextRole.BODY, g.textPrimary, Modifier.weight(1f, fill = false), floor = 1f, group = names)
        }
    }
}

/** A pair's two app icons, the bottom screen's overlapping the top screen's by [overlap]. */
@Composable
private fun PairIcons(top: String?, bottom: String?, size: Dp, overlap: Dp) {
    Box(Modifier.size(width = size * 2 - overlap, height = size)) {
        PairAppIcon(top, size)
        Box(Modifier.offset(x = size - overlap)) { PairAppIcon(bottom, size) }
    }
}

/** 1.5.1 (panel polish round 2, B8): one app of a pair: its icon; an app whose icon can't be read: a fallback with its label's
 *  initial (Value, textSecondary). Read once per app. 1.5.1 (panel polish round 3, item 6e): the fallback is a circle of the
 *  track, the size of a real icon; an app unknown, not set or uninstalled (no initial): the Apps glyph at 60 % in
 *  textSecondary inside it (the blank square read as a hole). */
@Composable
private fun PairAppIcon(pkg: String?, size: Dp) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val icon = remember(pkg) { pkg?.let { p -> runCatching { ctx.packageManager.getApplicationIcon(p).toBitmap(PairsWords.ICON_PX, PairsWords.ICON_PX).asImageBitmap() }.getOrNull() } }
    if (icon != null) { Image(icon, null, Modifier.size(size)); return }
    val initial = remember(pkg) { pkg?.let { p -> runCatching { PairsWords.initial(ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString()) }.getOrNull() } }
    Box(Modifier.size(size).background(g.track, CircleShape), contentAlignment = Alignment.Center) {
        if (initial != null) PanelText(initial, TextRole.VALUE, g.textSecondary, align = TextAlign.Center, fillWidth = true)
        else Icon(Icons.Rounded.Apps, null, tint = g.textSecondary, modifier = Modifier.size(size * PairsWords.GLYPH_SHARE))
    }
}

// ── Performance ──────────────────────────────────────────────────────────

@Composable
private fun PerfWidget(size: CellSize, env: WidgetEnv) {
    val ctx = LocalContext.current
    val arranging = LocalArranging.current
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    val cr = ctx.contentResolver
    val perf = runCatching { Settings.System.getInt(cr, "performance_mode", 0) }.getOrDefault(0)
    val fan = runCatching { Settings.System.getInt(cr, "fan_mode", FanMode.SMART.value) }.getOrDefault(FanMode.SMART.value)
    val hz120 = runCatching { Settings.System.getFloat(cr, "peak_refresh_rate", 60f) }.getOrDefault(60f) > PerfWords.HZ_SPLIT
    // 1.5.1 (panel polish round 2, A19): the debug gallery's stand-in tuner (or none) when it sets one; else the live read
    val gallery = LocalWidgetSample.current
    val tuner = remember { if (gallery?.tunerSet == true) gallery.tuner else Tuners.installed(ctx) }
    val pulse = tuner == "Pulse"
    // root writes land a moment later: read again, as the tiles do (AYN may also move the fan after a performance change)
    fun again(vararg ms: Long) { for (m in ms) { env.refresh(m); ForegroundAppService.later(m) { tick++ } } }
    fun pill(s: String) = Overlays.pill(s, Overlays.panelOrigin())
    val pickPerf: (Int) -> Unit = { level ->
        if (!arranging) {
            if (tuner != null) pill(PerfWords.tunerPill(tuner, ClusterTune.apiSeen))
            else { PanelShortcuts.touch("perf"); QuickSettings.setPerformance(ctx, level); again(PerfWords.REREAD_MS, PerfWords.FAN_REREAD_MS) }
        }
    }
    val pickFan: (Int) -> Unit = { mode ->
        if (!arranging) {
            if (pulse) pill(Tuners.leftToPulse("the fan"))
            else { PanelShortcuts.touch("fan"); QuickSettings.setFan(ctx, mode); again(PerfWords.REREAD_MS) }
        }
    }
    val pickHz: (Boolean) -> Unit = { on ->
        if (!arranging) {
            if (pulse) pill(Tuners.leftToPulse("the refresh rate"))
            else { PanelShortcuts.touch("hz"); QuickSettings.setRefresh(ctx, on); again(PerfWords.REREAD_MS) }
        }
    }
    val levels = PerfMode.ayn
    val fanNow = FanMode.values().firstOrNull { it.value == fan }?.label ?: FanMode.CUSTOM.label
    // 1.5.1 (panel polish B2): no title row (its rows name themselves: "Performance" was said twice);
    // the choose-one sets as one fill-only track each ([PanelSegments]: the selected one in the accent with a check); a tuner's
    // part is a pressable text row (no pill), its press saying why as before
    val title: (@Composable () -> Unit)? = if (PanelLayoutRules.showsTitle("perf", size)) {
        { PanelTitleRow(widgetIcon("perf"), WidgetCatalog.ALL.getValue("perf").title) }
    } else null
    val perfLabels = remember { levels.map { it.label } }
    val fanLabels = remember { PerfWidgetRules.FANS.map { it.label } }
    val hzLabels = remember { listOf(PerfWords.hz(false), PerfWords.hz(true)) }
    ControlsShell(title) {
        if (size.h >= 2) PerfRows(PerfWords.ROWS) { i ->
            // two rows high: three labelled rows (the label column as wide as its widest label), each a 40 dp track
            when (i) {
                0 -> if (tuner != null) PanelTextAction(PerfWords.tunerLine(tuner), { pickPerf(perf) }, Modifier.fillMaxSize())
                    else PanelSegments(perfLabels, levels.indexOfFirst { it.value == perf }, { pickPerf(levels[it].value) })
                1 -> if (pulse) PanelTextAction(PerfWords.PULSE_SETS, { pickFan(fan) }, Modifier.fillMaxSize())
                    else PanelSegments(fanLabels, PerfWidgetRules.FANS.indexOfFirst { it.value == fan }, { pickFan(PerfWidgetRules.FANS[it].value) })
                else -> if (pulse) PanelTextAction(PerfWords.PULSE_SETS, { pickHz(hz120) }, Modifier.fillMaxSize())
                    else PanelSegments(hzLabels, if (hz120) 1 else 0, { pickHz(it == 1) })
            }
        }
        else Row(Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(PanelLook.COL_GAP)) {
            // a row high: the performance levels' track; Fan: its mode, A the next (never Off); Refresh rate: A switches.
            // 1.5.1 (panel polish round 2, B1 / B2): each inner control the content's full height (59 dp); with a tuner, THREE
            // equal parts (its name over "Performance", A its pill as before; Fan; Refresh rate), their values one size
            val fanValue = if (pulse) PerfWords.PULSE else fanNow
            val hzValue = if (pulse) PerfWords.PULSE else PerfWords.hz(hz120)
            if (tuner != null) {
                val values = remember(tuner, fanValue, hzValue) { listOf(tuner, fanValue, hzValue) }
                PerfSlot(tuner, PerfWords.PERFORMANCE, Modifier.weight(1f), values) { pickPerf(perf) }
                PerfSlot(fanValue, PerfWords.FAN, Modifier.weight(1f), values) { pickFan(PerfWidgetRules.nextFan(fan)) }
                PerfSlot(hzValue, PerfWords.REFRESH, Modifier.weight(1f), values) { pickHz(!hz120) }
            } else {
                // review fix (phase B2): no check here: a third of this track (about 83 dp) cut "Standard" with it
                PanelSegments(perfLabels, levels.indexOfFirst { it.value == perf }, { pickPerf(levels[it].value) },
                    Modifier.weight(WidgetDims.PERF_TRACK_WEIGHT).fillMaxHeight(), check = false)
                PerfSlot(fanValue, PerfWords.FAN, Modifier.weight(1f)) { pickFan(PerfWidgetRules.nextFan(fan)) }
                PerfSlot(hzValue, PerfWords.REFRESH, Modifier.weight(1f)) { pickHz(!hz120) }
            }
        }
    }
}

/** Performance two rows high: [labels] (Kicker, textSecondary) in a column as wide as the widest of them (at most
 *  [WidgetDims.PERF_LABEL_MAX]), 8 dp, then [row] i on a [PanelLook.SEGMENT] track; rows 8 dp apart, anchored at the top. ONE layout
 *  node (no subcomposition): the labels are measured once, the tracks take the rest. */
@Composable
private fun PerfRows(labels: List<String>, row: @Composable (Int) -> Unit) {
    val g = LocalGlass.current
    Layout(contents = listOf({ for (l in labels) PanelText(l, TextRole.KICKER, g.textSecondary) }, { for (i in labels.indices) Box { row(i) } }),
        modifier = Modifier.fillMaxWidth()) { (ls, rs), c ->
        val gap = PanelLook.COL_GAP.roundToPx()
        val track = PanelLook.SEGMENT.roundToPx()
        val step = track + PanelLook.COL_GAP.roundToPx()
        val total = if (c.hasBoundedWidth) c.maxWidth else 0
        val pl = ls.map { it.measure(Constraints(maxWidth = WidgetDims.PERF_LABEL_MAX.roundToPx(), maxHeight = track)) }
        val lw = pl.maxOfOrNull { it.width } ?: 0
        val rw = (total - lw - gap).coerceAtLeast(0)
        val pr = rs.map { it.measure(Constraints.fixed(rw, track)) }
        val h = (step * labels.size - PanelLook.COL_GAP.roundToPx()).coerceIn(c.minHeight, c.maxHeight)
        layout(total, h) {
            for (i in labels.indices) {
                val y = i * step
                pl.getOrNull(i)?.let { it.place(0, y + (track - it.height) / 2) }
                pr.getOrNull(i)?.place(lw + gap, y)
            }
        }
    }
}

/** A row-high Performance part: its value (Value) over its name (caption) as an inner control, the two lines centred in it
 *  (an inner [PanelBlock]), A = [onClick]. 1.5.1 (panel polish round 2, B1 / B2): the content's full height, the pair
 *  centred in it; [group] = the row's values, one size for all of them (R1), then "…". */
@Composable
private fun PerfSlot(value: String, name: String, modifier: Modifier, group: List<String>? = null, onClick: () -> Unit) {
    val g = LocalGlass.current
    FocusableGlass(onClick = onClick, modifier = modifier.fillMaxHeight(), radius = Radii.KeyCap, inner = true, contentAlignment = Alignment.CenterStart) {
        PanelBlock(Modifier.padding(horizontal = WidgetDims.SLOT_PAD), inner = true, lineB = { PanelText(name, TextRole.CAPTION, g.textTertiary) }) {
            PanelText(value, TextRole.VALUE, g.textPrimary, group = group)
        }
    }
}

// ── Sound ────────────────────────────────────────────────────────────────

/**
 * Sound (a row high). 1.5.1 (panel polish B2): four equal slots: where the sound goes (a readout, not a stop: its
 * 20 dp icon and Value over "Sound"), then the three switches as inner controls ([SoundPart], the On look), each
 * the one-row block's 52 dp. 1.5.1 (panel polish round 2, B1 / B6): the four the content's full height (59 dp), the readout
 * its output's name in Body over "Sound", no icon.
 */
@Composable
private fun SoundWidget(env: WidgetEnv) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val arranging = LocalArranging.current
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    val refresh: (Long) -> Unit = { ms -> env.refresh(ms); ForegroundAppService.later(ms) { tick++ } }
    // the very tiles of the Speaker sound fix, Speaker EQ and Volume boost: the same values, the same actions (the page's
    // one map when it has one: final review)
    val all = LocalPageTiles.current?.takeIf { m -> SoundWords.TILES.all { it in m } } ?: PanelShortcuts.tiles(ctx, env.close, env.after, refresh)
    val out = remember(tick) { runCatching { HeadphoneEq.now(ctx) }.getOrNull() }
    ControlsShell {
        Row(Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(PanelLook.COL_GAP)) {
            // its two lines centred like the switches' beside it (inner blocks), so the four slots read as one line. 1.5.1
            // (panel polish round 2, B1 / B6): the content's full height; where the sound goes in Body over "Sound", no icon
            // (the speaker read as the Speaker sound fix switch beside it)
            PanelBlock(Modifier.weight(1f).fillMaxHeight(), inner = true, lineB = { PanelText(SoundWords.TITLE, TextRole.CAPTION, g.textTertiary) }) {
                PanelText(SoundWords.output(out), TextRole.BODY, g.textPrimary)
            }
            for (id in SoundWords.TILES) {
                val t = all[id]
                if (t == null) Spacer(Modifier.weight(1f))
                else SoundPart(t, SoundWords.names(id, t.label), Modifier.weight(1f)) { if (!arranging) t.action() }
            }
        }
    }
}

/**
 * One switch of Sound (the binary look, its tile's own value): an inner control the one-row block's height. Line A
 * its 20 dp icon and [names] (Body, one line, a shorter whole entry, then "…"); line B its value: On (or "+6 dB") in the
 * STATE role in the accent over an accent well; off its value as a tertiary caption. Disabled: the icon slashed in
 * textTertiary, the name in textSecondary, its reason on line B; A then says why (the tile's action).
 */
@Composable
private fun SoundPart(t: PanelTile, names: List<String>, modifier: Modifier, onClick: () -> Unit) {
    val g = LocalGlass.current
    val off = t.disabled
    val lit = t.on && !off
    // 1.5.1 (panel polish round 2, B1): the content's full height, the two lines centred in it
    FocusableGlass(onClick = onClick, modifier = modifier.fillMaxHeight(), radius = Radii.KeyCap, inner = true,
        fill = if (lit) PanelToggleLook.well(g, true) else Color.Unspecified, contentAlignment = Alignment.CenterStart) {
        PanelBlock(Modifier.padding(horizontal = WidgetDims.PART_PAD), inner = true, lineB = {
            when {
                off -> PanelText(t.value.orEmpty(), TextRole.CAPTION, g.textTertiary)
                lit -> PanelText(t.value ?: PanelToggleLook.ON, TextRole.STATE, g.accent)
                else -> PanelText(t.value ?: PanelToggleLook.OFF, TextRole.CAPTION, g.textTertiary)
            }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tint = if (off) g.textTertiary else PanelToggleLook.icon(g, lit)
                Icon(t.icon, null, tint = tint, modifier = Modifier.size(PanelLook.SLOT_ICON).slashed(off, tint))
                Spacer(Modifier.width(WidgetDims.ICON_GAP))
                // round-2 review (finding 5, R1): the three switches' names never shrink one by one: a shorter whole entry,
                // then "…" at full size
                PanelText(names, TextRole.BODY, if (off) g.textSecondary else g.textPrimary, Modifier.weight(1f, fill = false), floor = 1f)
            }
        }
    }
}

// ── This session, Storage (display only) ─────────────────────────────────

@Composable
private fun SessionWidget(size: CellSize) {
    val stats = LocalPanelStats.current ?: return
    val g = LocalGlass.current
    @Suppress("UNUSED_VARIABLE") val second = stats.time          // the panel's clock: drawn again every second
    val sample = LocalWidgetSample.current          // the debug gallery's fixed session; null = live
    val app = remember { if (sample != null) sample.app else ForegroundAppService.panelApp() }
    val start = if (sample != null) sample.session else PanelSession.of(app)
    UseHardware(stats, on = start != null)   // the battery used (1.5.1: shown at both sizes)
    val ms = start?.let { SystemClock.elapsedRealtime() - it.atMs }
    val length = ms?.let { SessionWords.length(it) }
    val used = start?.battery?.let { from -> stats.snap?.battery?.let { to -> to - from } }
    val battery = start?.let { SessionWords.battery(it.battery, stats.snap?.battery) }
    val spoken = listOfNotNull(SessionWords.TITLE, length ?: SessionWords.NONE.first(), battery).joinToString(", ")
    // 1.5.1 (panel polish round 3, item 10): until the first read, the battery and the rate are placeholders. Round-3 review
    // (finding 2): only a slot that shows a reading after the read waits for it ([SessionWords.waits]: the battery known at
    // the start; the rate also from 5 minutes on); the average never waits (it is the frame rate's, not this read's)
    val reading = stats.snap == null
    val waitUsed = SessionWords.waits(reading, start?.battery, ms ?: 0L)
    val waitRate = SessionWords.waits(reading, start?.battery, ms ?: 0L, rate = true)
    val full = size.w >= PanelGridRules.COLS
    val refresh = if (full && length != null) rememberRefresh() else null
    WidgetShell(null, spoken) {
        // 1.5.1 (panel polish B2, decision c): the length as the hero ("1 h 23 min", h and min small).
        // 1.5.1 (panel polish round 2, A16): a Half row: "This session · battery −14 %" under it and the rate per hour in a
        // fixed 72 dp column at the right; a Full row: four slots, the length, the battery ("−14 %" over "Battery"), the rate
        // per hour (after 5 minutes), the average frame rate (it alerts as Frame rate does: "Average · low"). Nothing in
        // front: the one empty look
        if (length == null || ms == null) EmptyBlock(widgetIcon("session"), SessionWords.NONE)
        else if (!full) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PanelLook.COL_GAP)) {
            HeroBlock(length, g.textPrimary, SessionWords.WIDEST, SessionWords.caption(used), Modifier.weight(1f))
            val rate = SessionWords.perHour(used, ms)
            if (waitRate) ValueBlock(null, g.textPrimary, Caption(SessionWords.RATE_CAPTION), Modifier.width(WidgetDims.RIGHT_COL), end = true)
            else if (rate != null) ValueBlock(SessionWords.rate(rate), g.textPrimary, Caption(SessionWords.RATE_CAPTION),
                Modifier.width(WidgetDims.RIGHT_COL), widest = SessionWords.WIDEST_RATE, end = true)
        }
        else {
            val avg = (sample?.fps ?: if (QuickPanelWindow.isOpen) PanelFps.view() else FpsView.NONE).takeIf { it.game }?.average
            val rate = SessionWords.perHour(used, ms)
            PanelSlots(4, Modifier.fillMaxWidth(), widest = SessionWords.WIDEST) { i ->
                when (i) {
                    0 -> HeroBlock(length, g.textPrimary, SessionWords.WIDEST, Caption(listOf(SessionWords.TITLE)))
                    1 -> if (waitUsed) HeroBlock(null, g.textPrimary, SessionWords.WIDEST_USED, Caption(listOf(SessionWords.BATTERY)))
                        else if (used != null) HeroBlock(SessionWords.used(used), g.textPrimary, SessionWords.WIDEST_USED, Caption(listOf(SessionWords.BATTERY)))
                    2 -> if (waitRate) HeroBlock(null, g.textPrimary, SessionWords.WIDEST_RATE, Caption(SessionWords.RATE_CAPTION))
                        else if (rate != null) HeroBlock(SessionWords.rate(rate), g.textPrimary, SessionWords.WIDEST_RATE, Caption(SessionWords.RATE_CAPTION))
                    else -> if (avg != null) {
                        val level = rateLevel(avg, refresh)
                        HeroBlock("$avg FPS", if (level >= 2) rateColour(g, avg, refresh) else g.textPrimary,
                            SessionWords.WIDEST_FPS, SessionWords.averageCaption(level))
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageWidget(size: CellSize) {
    val stats = LocalPanelStats.current ?: return
    UseSlowReads(stats)
    val g = LocalGlass.current
    val s = stats.storage
    val line = StorageWords.line(s)
    // 1.5.1 (panel polish B2): the free space as ONE reading ("212 GB") over a caption with its noun ("Storage
    // free", the card at a Half row); under 10 % of the total free it warns (amber, under 5 % red) and says "Storage low".
    // 1.5.1 (panel polish round 2, A15): a Half row adds the total in a fixed 72 dp column and a bar of the FREE share (as
    // its hero, and as Battery's bar: short = running out); the total unknown: no column, no bar. Placeholders until read
    val reading = if (s == null) null else StorageWords.reading(s) ?: "…"
    val level = storageLevel(s?.inside, s?.insideTotal)
    val hero = storageColour(g, s?.inside, s?.insideTotal, g.textPrimary)
    // phase B review: keyed by the width too (a resize in Arrange keeps this composition)
    val caption = remember(s, size.w) { StorageWords.caption(s, small = size.w == 1) }
    val total = s?.insideTotal
    WidgetShell(null, "Storage: $line") {
        if (size.w == 1) HeroBlock(reading, hero, StorageWords.WIDEST, caption, word = reading == "…", centred = true)
        else if (s != null && total == null) HeroBlock(reading, hero, StorageWords.WIDEST, caption, word = reading == "…")
        else Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PanelLook.COL_GAP)) {
                HeroBlock(reading, hero, StorageWords.WIDEST, caption, Modifier.weight(1f), word = reading == "…")
                ValueBlock(if (s == null) null else total?.let { "${StorageWords.gb(it)} GB" } ?: "…", g.textPrimary,
                    Caption(listOf(StorageWords.TOTAL)), Modifier.width(WidgetDims.RIGHT_COL), widest = StorageWords.WIDEST,
                    end = true, word = total == null)
            }
            Spacer(Modifier.height(PanelLook.BAR_GAP))
            Bar(StorageWords.free(s), if (level > 0) hero else g.textSecondary)
        }
    }
}

// ── the numbers and the words (pure: PanelWidgetsMoreTest) ──────────────

/** The widgets' measures (dp, ms, fractions) in one place. */
internal object WidgetDims {
    /** 1.5.1 (phase B): 8 dp between columns, 4 dp between lines. The widget padding and the
     *  title row's gaps are PanelLook's ([app.wayfinder.ui.panelPadding] draws it). */
    const val GAP = 8
    const val ROW_GAP = 4
    /** A Half row's picture column (a graph, a bar) as a weight beside the words' weight of 1 (its share: PICTURE_PART). */
    const val PICTURE_WEIGHT = app.wayfinder.ui.PanelLook.PICTURE_PART / (1f - app.wayfinder.ui.PanelLook.PICTURE_PART)
    // ── 1.5.1 (panel polish B2) ──
    /** Temperatures a row high: the gap before its graph block; two rows high: a graph's kicker line and its graph (14 + 26),
     *  the gap after a hero, after the legend. */
    val TEMPS_GRAPH_GAP = 16.dp
    /** 1.5.1 (panel polish round 2, A13): two rows high, a band's height (a hero over its legend beside its graph; two bands
     *  8 dp apart: 22 + 54 + 8 + 54 = 138 of 143 dp) and the numbers' column (two slots; the graphs take the rest). */
    val TEMPS_BAND = 54.dp
    val TEMPS_LEFT = 150.dp
    /** 1.5.1 (panel polish round 2, A14 to A16): a Half row's right column (Battery's draw, Storage's total, This session's
     *  rate): fixed, so the caption beside it keeps its room (149 dp of 229). */
    val RIGHT_COL = 72.dp
    /** Performance: a row high, the levels' share of the row (1.5.1 panel polish round 2, B1: the track and the parts fill
     *  the content's height, 59 dp: the 52 dp PERF_ROW is gone); two rows high, its label column at most. */
    const val PERF_TRACK_WEIGHT = 2.2f
    val PERF_LABEL_MAX = 88.dp
    /** An inner control's side padding (Performance's Fan and Refresh rate a row high, This app's settings' button). */
    val SLOT_PAD = 10.dp
    /** Frame rate a Full row high: its words' column (the graph takes the rest, 16 dp after it). */
    val FPS_WORDS = 150.dp
    // ── 1.5.1 (panel polish B2, step 3) ──
    /** An icon's gap before its text; an inner control's side padding (Sound's switches, a pair's tile). */
    val ICON_GAP = 6.dp
    val PART_PAD = 8.dp
    /** Controllers: a Full row's line A (the badge, the type icon, the dots) and the gap before the name's two lines
     *  (20 + 3 + 2 x 18 = 59 dp); the player's badge and its gap; a Half row's gap between two [badge, dots] groups
     *  (4 x (18 + 4 + 33) + 3 x 3 = 229 dp). */
    val SEAT_LINE_A = 20.dp
    val SEAT_LINE_GAP = 3.dp
    val SEAT_BADGE = 18.dp
    val SEAT_BADGE_GAP = 4.dp
    /** 1.5.1 (panel polish round 2, B7): a Half row's group, [badge, dots] [SEAT_INNER_GAP] apart, the groups [SEAT_GROUP_GAP]
     *  apart (the Thor 18 + 3 + 20 and three controllers 18 + 3 + 33, 3 x 8 between: 227 of 229 dp); a Full row's slot ends
     *  [SEAT_END] before its divider (the dots never touch it). */
    val SEAT_INNER_GAP = 3.dp
    val SEAT_GROUP_GAP = 8.dp
    val SEAT_END = 4.dp
    /** App pairs: a tile a row high (22 + 37 = 59 dp), two rows high (22 + 56 + 6 + 56 = 140 of 143 dp) and the gap between
     *  its rows; the apps' icons two rows high (a row high: 20 dp) and how much they overlap. 1.5.1 (panel polish round 2,
     *  B8): two rows high with 1 to 3 pairs, ONE row of tiles the whole [PAIR_AREA] (56 + 6 + 56) with 32 dp icons; Save
     *  these two's height. */
    val PAIR_ROW = 37.dp
    val PAIR_TALL = 56.dp
    val PAIR_ROW_GAP = 6.dp
    val PAIR_AREA = 118.dp
    val PAIR_ICON_TALL = 24.dp
    val PAIR_ICON_BIG = 32.dp
    val PAIR_OVERLAP = 6.dp
    val PAIR_OVERLAP_TALL = 8.dp
    val PAIR_OVERLAP_BIG = 10.dp
    val PAIR_BUTTON = 40.dp
}

internal object BatteryWords {
    fun big(level: Int?): String = level?.let { "$it %" } ?: "…"
    /** Unplugged: the time left at this draw ("3 h 10 min left"); plugged: the charger's phrase ("charging", "full"…). */
    fun under(plugged: Boolean, phrase: String?, hoursLeft: Float?): String =
        if (plugged) phrase ?: "charging" else hoursLeft?.let { "${durationWords(it)} left" } ?: "…"
    /** A full row adds what it draws (the 10 s average, as Details and the top row) and the charging switches that are on. */
    fun extra(watts: Float?, limit: Boolean, direct: Boolean): List<String> = listOfNotNull(watts(watts)) + switches(limit, direct)
    /** What it draws: "5.1 W"; null = not read. */
    fun watts(w: Float?): String? = w?.let { "%.1f W".format(it) }
    /** The charging switches that are on. */
    fun switches(limit: Boolean, direct: Boolean): List<String> = listOfNotNull(LIMIT.takeIf { limit }, DIRECT.takeIf { direct })
    /** 1.5.1 (#13): the level said in words: at or under 15 % "Very low", at or under 30 % "Low", else none. The colour is
     *  never the only signal ([caption] says it). */
    fun levelWord(pct: Int?): String? = when {
        pct == null -> null
        pct <= app.wayfinder.ui.PanelLook.VERY_LOW -> VERY_LOW
        pct <= app.wayfinder.ui.PanelLook.LOW -> LOW
        else -> null
    }
    /** 1.5.1 (panel polish B2, decision b): the caption under the battery's level, longest first, and
     *  its tone, in this order: plugged in = the charger's word in green (charging beats low: "Charging", "Full", "Resting",
     *  "80 % limit"); at or under 15 % very low (danger), 30 % low (warn); else the time left. 1.5.1 (panel polish round 2,
     *  A11): every duration says what it is ("left", "full in": "Battery · 3 h 12 min" read as a length):
     *  charging "Charging · full in 1 h 5 min" ([fullInMs] known), "Charging". 1.5.1 (panel polish round 3, item 4): every
     *  form keeps its noun and its "left" (the last form a word alone): normal "Battery · 3 h 12 min left", "3 h 12 min left",
     *  "Battery"; low "Battery low · 1 h 5 min left", "Battery low", "Low"; very low "Battery very low · 1 h 5 min left",
     *  "Battery very low", "Very low". Pure (PanelWidgetsMoreTest, PanelPolishRound3Test). */
    fun levelCaption(pct: Int?, plugged: Boolean, phrase: String?, hoursLeft: Float?, fullInMs: Long? = null): Caption {
        val word = levelWord(pct)
        val left = hoursLeft?.let { durationWords(it) }
        // 1.5.1 (panel polish round 4, E): the whole hours (floored, never more than is left) keep the noun one step longer
        val hours = hoursLeft?.let { wholeHours(it) }
        return when {
            plugged -> chargerWord(phrase).let { w ->
                Caption(listOfNotNull(if (w == CHARGING) fullIn(true, fullInMs)?.let { "Charging · full in $it" } else null, w), Tone.GOOD)
            }
            word == VERY_LOW -> Caption(listOfNotNull(left?.let { "Battery very low · $it left" }, hours?.let { "Battery very low · $it left" },
                BATTERY_VERY_LOW, VERY_LOW), Tone.DANGER)
            word == LOW -> Caption(listOfNotNull(left?.let { "Battery low · $it left" }, hours?.let { "Battery low · $it left" },
                BATTERY_LOW, LOW), Tone.WARN)
            else -> Caption(listOfNotNull(left?.let { "Battery · $it left" }, hours?.let { "Battery · $it left" }, left?.let { "$it left" }, BATTERY))
        }
    }

    /** 1.5.1 (panel polish round 4, E): the time left in whole hours, floored ("3 h" for 3 h 12 min: it never promises more
     *  than is left), for a caption's middle step; null when it would say the same as the full time (whole hours already)
     *  or under an hour. [HOURS_FORM] off: none. Pure (PanelPolishRound4Test). */
    fun wholeHours(hoursLeft: Float): String? {
        if (!HOURS_FORM) return null
        val m = (hoursLeft * 60).toInt().coerceAtLeast(0)
        return if (m < 60 || m % 60 == 0) null else durationWords((m / 60).toFloat())
    }

    /** Revert switch (round 4, E, awaiting a decision): false = no whole-hours step (the round-3 ladders). */
    const val HOURS_FORM = true

    /** Details' battery caption: [levelCaption]'s order, then the temperature warm or hot ("Battery · warm"), else the time
     *  left and the temperature ("Battery · 3 h 12 min left · 38°", "Battery · 3 h 12 min left", "3 h 12 min left",
     *  "Battery"; no time: "Battery · 38°", "Battery"). Pure. */
    fun heroCaption(pct: Int?, plugged: Boolean, phrase: String?, hoursLeft: Float?, temp: String?, heat: Int?,
                    fullInMs: Long? = null): Caption {
        val level = levelCaption(pct, plugged, phrase, hoursLeft, fullInMs)
        if (level.tone != Tone.PLAIN) return level
        if (heat != null && heat > 0) return DetailsText.heatCaption("battery", heat)
        val left = hoursLeft?.let { durationWords(it) }
        val hours = hoursLeft?.let { wholeHours(it) }
        return Caption(listOfNotNull(if (left != null && temp != null) "Battery · $left left · $temp" else null,
            left?.let { "Battery · $it left" }, hours?.let { "Battery · $it left" }, left?.let { "$it left" },
            if (left == null) temp?.let { "Battery · $it" } else null, BATTERY))
    }

    /** 1.5.1 (panel polish round 2, A14): the time to full in words ("1 h 5 min") while [plugged] and Android knows it
     *  ([ms], a minute or more); null else, or with the read turned off ([SHOW_FULL_IN]). Pure. */
    fun fullIn(plugged: Boolean, ms: Long?): String? =
        if (!SHOW_FULL_IN || !plugged || ms == null || ms < 60_000L) null else durationWords(ms / 3_600_000f)

    /** What a Full row's second slot shows (A14: never a word in a number's place). */
    enum class Second { TIME_LEFT, FULL_IN, STOPS_AT, NONE }

    /** Unplugged: the time left; plugged in: the time to full when known, else the 80 % limit's stop while under it, else
     *  none (the row shows three slots). Pure (PanelWidgetsMoreTest). */
    fun secondSlot(plugged: Boolean, fullInKnown: Boolean, limit: Boolean, pct: Int?): Second = when {
        !plugged -> Second.TIME_LEFT
        fullInKnown -> Second.FULL_IN
        limit && pct != null && pct < LIMIT_PCT -> Second.STOPS_AT
        else -> Second.NONE
    }

    /** The second slot's caption. */
    fun secondCaption(s: Second): String = when (s) {
        Second.FULL_IN -> UNTIL_FULL
        Second.STOPS_AT -> STOPS_AT
        else -> DetailsText.TIME_LEFT
    }

    /** The 80 % limit's level as a reading ("80 %"). */
    fun limitLevel(): String = "$LIMIT_PCT %"

    /** Revert switch (A14, awaiting a decision): false = no time-to-full read (no new read; plugged in, the Full row shows where
     *  the 80 % limit stops or three slots, the captions say "Charging"). */
    const val SHOW_FULL_IN = true
    const val LIMIT_PCT = 80
    const val UNTIL_FULL = "Until full"
    const val STOPS_AT = "Stops at"

    /** The charger's phrase as a word that starts a line ("charging" = "Charging", "full" = "Full", "resting" = "Resting");
     *  "80 % limit" as it is; unknown = "Charging". Pure. */
    fun chargerWord(phrase: String?): String = when (phrase) {
        null, "charging" -> CHARGING
        "full" -> "Full"
        "resting" -> "Resting"
        else -> phrase
    }

    /** The draw's caption: "Power", with a charging switch that is on ("Power · 80 % limit", "Power · Direct power"). Pure. */
    fun powerCaption(limit: Boolean, direct: Boolean): Caption = Caption(listOfNotNull(
        if (limit) "Power · 80 % limit" else null, if (direct) "Power · Direct power" else null, "Power"))

    /** The battery's temperature caption ([short]: a Half row's right column, under the draw: the reading itself, "38°" or
     *  "38° · warm"; a Full row's slot: its name, "Temperature" or "Temperature · warm"). Pure. */
    fun tempCaption(temp: String?, heat: Int?, short: Boolean): Caption {
        val lv = heat ?: 0
        return if (short) when {
            temp == null -> Caption(emptyList())
            lv >= 2 -> Caption(listOf("$temp · hot", DetailsText.HOT), Tone.DANGER)
            lv == 1 -> Caption(listOf("$temp · warm", DetailsText.WARM), Tone.WARN)
            else -> Caption(listOf(temp))
        } else if (lv > 0) DetailsText.heatCaption("temp", lv) else Caption(listOf(TEMPERATURE))
    }

    /** A temperature as one reading ("38°"). */
    fun deg(t: Float): String { val n = "%.0f".format(t); return "$n°" }

    const val BATTERY = "Battery"
    const val CHARGING = "Charging"
    const val CHARGER = "Charger"
    const val TEMPERATURE = "Temperature"
    /** The widest readings (one hero scale per card). */
    const val WIDEST_PCT = "100 %"
    const val WIDEST_W = "19.9 W"
    const val WIDEST_DEG = "100°"
    const val WIDEST_TIME = "23 h 59 min"
    fun spoken(big: String, under: String, extra: List<String>): String = (listOf("Battery $big", under) + extra).joinToString(", ")
    const val LIMIT = "80 % limit"
    const val DIRECT = "Direct power"
    const val LOW = "Low"
    const val VERY_LOW = "Very low"
    const val BATTERY_LOW = "Battery low"
    const val BATTERY_VERY_LOW = "Battery very low"
}

internal object TempsWords {
    /** The two big numbers. */
    val BIG = listOf("cpu", "gpu")
    /** 1.5.1 (phase B): a row's three numbers: CPU, GPU and the battery. */
    val ALL = listOf("cpu", "gpu", "battery")
    /** 1.5.1 (panel polish B2): the widest temperature (one hero scale per card). */
    const val WIDEST = "100°"
    /** A row high: the CPU graph's legend. */
    const val CPU_GRAPH = "CPU temp · 10 min"
    /** 1.5.1 (panel polish round 2, A13): two rows high, the loads' names and widest number (the graphs' kickers are gone:
     *  what the graphs span is said by TalkBack, [SPAN]). */
    val LOADS = listOf("CPU load", "GPU load")
    const val WIDEST_LOAD = "100 %"
    const val SPAN = "Graphs of the last 10 minutes"
    /** A temperature as ONE reading ("58°"); the battery's is its temperature (not its charge). */
    fun hero(id: String, r: PanelReadings): DetailsText.Hero =
        if (id == "battery") r.snap?.batteryTemp?.let { DetailsText.Hero(BatteryWords.deg(it), false) } ?: DetailsText.Hero("…", true)
        else DetailsText.hero(id, r)
    /** 1.5.1 (panel polish B2): a slot's caption: its name, or warm or hot in words ("CPU · hot", then "Hot"). Pure. */
    fun caption(id: String, r: PanelReadings): Caption =
        DetailsText.heat(id, r)?.takeIf { it > 0 }?.let { DetailsText.heatCaption(id, it) } ?: Caption(listOf(DetailsItems.NAMES[id] ?: id))
    /** Two rows high, the battery's temperature at the right of the heroes ("Battery 38°"; warm or hot: "Battery 43° · warm",
     *  then "43° · warm", in the state's colour). Pure. */
    fun batteryValue(r: PanelReadings): Caption {
        val t = batteryTemp(r)
        return when (DetailsText.heat("battery", r)) {
            2 -> Caption(listOf("Battery $t · hot", "$t · hot"), Tone.DANGER)
            1 -> Caption(listOf("Battery $t · warm", "$t · warm"), Tone.WARN)
            else -> Caption(listOf(batteryLine(r)))
        }
    }
    fun hasPoints(points: List<HistoryPoint?>): Boolean = points.any { it != null }
    fun batteryTemp(r: PanelReadings): String = r.snap?.batteryTemp?.let { BatteryWords.deg(it) } ?: "…"
    /** 1.5.1 (phase B): the battery's temperature as one line ("Battery 34°", the entry "Battery {1}"). */
    fun batteryLine(r: PanelReadings): String = "Battery ${batteryTemp(r)}"
    fun spoken(cpu: String, gpu: String, battery: String): String = "Temperatures: CPU $cpu, GPU $gpu, $battery"
    /** Two rows high: the graphs, each a pair of lines (CPU, GPU). */
    fun graphs(): List<Pair<String, (HistoryPoint) -> Pair<Float?, Float?>>> = listOf(
        "Temperature" to { p -> p.cpuTemp to p.gpuTemp },
        "Load" to { p -> p.cpuLoad?.toFloat() to p.gpuLoad?.toFloat() },
    )

    /** One overlaid graph of the two rows high widget: its [name], the CPU's line [a], the GPU's [b], one shared range
     *  ([lo], [hi]; null = no point). 1.5.1 (panel polish round 2, A10): the temperatures on [GraphScale.temps] (3° each side,
     *  at least 12° high), the loads on 0 to 100 %. */
    class GraphLines(val name: String, val a: List<Float?>, val b: List<Float?>, val lo: Float?, val hi: Float?)

    /** Phase B review: [graphs]' lines from [pts], made once per reading (remembered by the widget). Pure. */
    fun graphLines(pts: List<HistoryPoint?>): List<GraphLines> = graphs().mapIndexed { i, (name, pick) ->
        val a = HistoryRing.line(pts) { pick(it).first }; val b = HistoryRing.line(pts) { pick(it).second }
        val range = HistoryRing.range(a + b)
        val scale = if (i == 0) range?.let { GraphScale.temps(it.first, it.second) } else range?.let { GraphScale.LOAD }
        GraphLines(name, a, b, scale?.first, scale?.second)
    }
}

internal object ControllerWords {
    /** A controller as the widget lists it: its player [number] (0 = none yet), its [name], its [battery] 0 to [BATTERY_MAX]
     *  (-1 = not read). */
    data class Seat(val number: Int, val name: String, val battery: Int,
                    /** 1.5.1 (panel polish B2): the Thor's own controls (its built-in icon), not a connected controller. */
                    val builtIn: Boolean = false)
    /** The battery steps a connected controller reports (ExtPads: 0 to 4). */
    const val BATTERY_MAX = 4
    /** Full row: this many controllers, then the lock. */
    const val LINES = 2

    /** 1.5.1 (phase B): a Full row's controllers (a slot each). 1.5.1 (panel polish B2): four slots of 116 dp; the lock
     *  takes a free one only (with four controllers its tile says it); a Half row shows up to four [badge, dots] groups. */
    const val SLOTS = 4

    /** 1.5.1 (panel polish B2): the controller lock while it is on (the widget says nothing of it off; "stays" is the
     *  Controller page's). */
    fun locked(top: Boolean): String = if (top) "Locked to top" else "Locked to bottom"
    /** A Half row's line: player 1 and how many are connected (the Thor's own controls count), then the count alone.
     *  Whole entries, longest first. */
    fun halfLine(seats: List<Seat>): List<String> {
        val n = seats.size
        val count = if (n == 1) "1 connected" else "$n connected"
        val p1 = first(seats)?.name ?: return listOf(count)
        return listOf(if (n == 1) "Player 1: $p1 · 1 connected" else "Player 1: $p1 · $n connected", count)
    }
    /** Its type: the Thor's own controls or a connected controller (by the seat, never by a device list). */
    fun icon(s: Seat): ImageVector = if (s.builtIn) Icons.Rounded.Gamepad else Icons.Rounded.SportsEsports

    /** Player 1, or the first listed when nobody is player 1 yet; null = none. */
    fun first(seats: List<Seat>): Seat? = seats.firstOrNull { it.number == 1 } ?: seats.firstOrNull()
    fun player1(seats: List<Seat>): String = "Player 1: " + first(seats)?.name.orEmpty()
    fun count(n: Int): String = if (n == 1) "1 controller" else "$n controllers"
    /** By player number, none yet last. */
    fun sorted(seats: List<Seat>): List<Seat> = seats.sortedBy { if (it.number > 0) it.number else Int.MAX_VALUE }
    /** A controller's name with its player number: "1 Thor", "Joy-Con" (no number yet). */
    fun name(s: Seat): String = (if (s.number > 0) "${s.number} " else "") + s.name
    /** By player number (none yet last): "1 Thor", "2 DualSense · battery 3 of 4". */
    fun lines(seats: List<Seat>, max: Int = LINES): List<String> =
        sorted(seats).take(max).map { s ->
            listOfNotNull(name(s), s.battery.takeIf { it in 0..BATTERY_MAX }?.let { "battery $it of $BATTERY_MAX" }).joinToString(" · ")
        }
    /** 1.5.1 (phase B): the pips lit for a battery step; a step outside 0 to [BATTERY_MAX] is not read (-1: no pips), as
     *  [lines] says nothing of it. */
    fun pips(battery: Int): Int = if (battery in 0..BATTERY_MAX) battery else -1
    /** The step as a level for its colour (#13: 1 of 4 = 25 % warns, 0 = danger: the first pip red); null = not read. */
    fun percent(battery: Int): Int? = if (battery in 0..BATTERY_MAX) battery * 100 / BATTERY_MAX else null

    // ── 1.5.1 (panel polish round 2, B7, decision b): a low controller in words, never by colour alone ──
    /** At or under this step a controller's battery is low (1 of 4 warn, 0 danger, as its dots). */
    const val LOW_STEP = 1
    /** The emptiest controller at [LOW_STEP] or under (the lowest step first, then by player number); the Thor's own
     *  controls never (it is the console's battery); null = none low. */
    fun lowSeat(seats: List<Seat>): Seat? = seats.filter { !it.builtIn && it.battery in 0..LOW_STEP }
        .minWithOrNull(compareBy<Seat>({ it.battery }, { if (it.number > 0) it.number else Int.MAX_VALUE }))
    /** A Half row's caption for [s]: "Player 2: battery low" / "Player 2: battery empty"; no number yet: its name. */
    fun lowLine(s: Seat): String = when {
        s.number > 0 && s.battery == 0 -> "Player ${s.number}: battery empty"
        s.number > 0 -> "Player ${s.number}: battery low"
        s.battery == 0 -> "${s.name}: battery empty"
        else -> "${s.name}: battery low"
    }
    /** A Full row slot's state line for [s]: "Battery low", "Battery empty"; null = not low (or the Thor's own). */
    fun lowWord(s: Seat): String? = if (s.builtIn) null else when (s.battery) { 0 -> "Battery empty"; 1 -> "Battery low"; else -> null }
    /** Its colour: 0 danger, else warn. */
    fun lowTone(battery: Int): Tone = if (battery <= 0) Tone.DANGER else Tone.WARN
}

internal object PairsWords {
    const val NONE = "No app pairs yet"
    const val SAVE = "Save these two"
    /** 1.5.1 (panel polish B2): the title row's text action (opens the pairs; it was an "All pairs" button after the pairs). */
    const val MORE = "All pairs ›"
    /** A row of pair buttons. */
    const val PER_ROW = 3
    /** The panel closes first, then the pair opens (the tile's way). */
    const val OPEN_MS = 250L
    /** How many pairs a size shows: a row high 3, two rows 6. */
    fun cap(size: CellSize): Int = PER_ROW * size.h.coerceIn(1, 2)
    /** 1.5.1 (panel polish round 2, B8): how [n] pairs are split in rows, each row's tiles sharing its width: one row (a row
     *  high, or up to [PER_ROW] two rows high: the tiles the full height), else two, the top the larger half (4 = 2 + 2,
     *  5 = 3 + 2, 6 = 3 + 3). None: no row. Pure. */
    fun rows(n: Int, twoRows: Boolean): List<Int> = when {
        n <= 0 -> emptyList()
        !twoRows || n <= PER_ROW -> listOf(n.coerceAtMost(PER_ROW))
        else -> (n.coerceAtMost(PER_ROW * 2)).let { listOf((it + 1) / 2, it / 2) }
    }
    /** Two rows high with none saved: what a pair is (under "No app pairs yet"). */
    const val WHAT = "Save the two apps on your screens as a pair to open them together"
    /** An app icon read at this many pixels. */
    const val ICON_PX = 96
    /** 1.5.1 (panel polish round 3, item 6e): the Apps glyph's share of a fallback circle with no initial. */
    const val GLYPH_SHARE = 0.6f
    /** An app's initial for the fallback circle: its label's first letter or digit, as the label writes it (a name: never
     *  re-cased); none: null. Pure. */
    fun initial(label: String): String? = label.firstOrNull { it.isLetterOrDigit() }?.toString()
}

internal object PerfWords {
    /** Above this a peak refresh rate reads as 120 Hz (as the tile). */
    const val HZ_SPLIT = 90f
    /** Read again after a change (root writes land later), and once more for the fan AYN may move. */
    const val REREAD_MS = 350L
    const val FAN_REREAD_MS = 2000L
    fun hz(hz120: Boolean): String = if (hz120) "120 Hz" else "60 Hz"
    fun tunerLine(tuner: String): String = if (tuner == Tuners.OTHER) OTHER_LINE else "$tuner manages the CPU"
    /** 1.5-beta4 (H26 a): [ctTile] ClusterTune 1.5 or later answers: the pill points to the ClusterTune tile. */
    fun tunerPill(tuner: String, ctTile: Boolean = false): String = tunerPillBase(tuner).let { base ->
        if (ctTile && tuner == "ClusterTune") "$base. $CT_POINTER" else base }
    private fun tunerPillBase(tuner: String): String =
        if (tuner == Tuners.OTHER) OTHER_PILL else "$tuner manages the CPU: Wayfinder leaves performance to it"
    /** 1.5.1 (GitHub #170): no known tuner, but another app holds the CPU limits ([Tuners.OTHER]): whole texts of their own. */
    const val OTHER_LINE = "Another app limits the CPU"
    const val OTHER_PILL = "Another app limits the CPU: Wayfinder leaves performance to it"
    const val CT_POINTER = "Add the ClusterTune tile to switch its profiles"
    /** 1.5.1 (panel polish B2): the rows two rows high (each names its track), the parts a row high, and
     *  what a part Pulse owns says (its press says why, as before). */
    val ROWS = listOf("Performance", "Fan", "Refresh rate")
    /** 1.5.1 (panel polish round 2, B2): a row high with a tuner, its part's caption under the tuner's name. */
    const val PERFORMANCE = "Performance"
    const val FAN = "Fan"
    const val REFRESH = "Refresh rate"
    const val PULSE = "Pulse"
    const val PULSE_SETS = "Pulse sets it"
}

internal object SoundWords {
    /** The tiles the widget shows as its three parts, in order. */
    val TILES = listOf("speaker", "speakereq", "boost")
    /** Where the sound goes now: the speakers, headphones (wired or USB), Bluetooth. */
    fun output(out: HeadphoneEq.Out?): String = when (out) {
        null -> "Speakers"
        HeadphoneEq.Out.BT -> "Bluetooth"
        else -> "Headphones"
    }
    /** 1.5.1 (panel polish B2): the caption under the output (the widget's name), and a switch's names, longest first (its
     *  tile's name, then a shorter whole entry where there is one: "Speaker sound fix" is wider than a slot). 1.5.1 (panel
     *  polish round 2, B6): the output's icon is gone. */
    const val TITLE = "Sound"
    fun names(id: String, label: String): List<String> = listOfNotNull(label, SHORT[id]?.takeIf { it != label })
    private val SHORT = mapOf("speaker" to "Speaker fix", "boost" to "Boost")
}

internal object SessionWords {
    const val TITLE = "This session"
    /** Nothing in front: what starts a session, then its short form (TalkBack reads the first). 1.5.1 (panel polish round 3,
     *  item 10: it was "No game or app in front"). */
    val NONE = listOf("This session starts with a game or app", "No game or app open")
    /** The widest length the hero shows (its fit is chosen on it). */
    const val WIDEST = "23 h 59 min"
    fun length(ms: Long): String = durationWords(ms.coerceAtLeast(0L) / 3_600_000f)
    /** "Battery 82 % to 64 %"; null when either end is unknown. */
    fun battery(from: Int?, to: Int?): String? = if (from == null || to == null) null else "Battery $from % to $to %"

    // ── 1.5.1 (panel polish B2, decision c; panel polish round 2, A16) ──
    const val BATTERY = "Battery"
    /** 1.5.1 (panel polish round 3, item 10): the rate's caption says what it is a rate of ("Per hour" alone at 1.1 had no
     *  noun), then the noun alone. */
    val RATE_CAPTION = listOf("Battery per hour", "Battery")
    const val AVERAGE = "Average"
    /** The widest readings of its slots (one hero scale per card). */
    const val WIDEST_USED = "−100 %"
    const val WIDEST_RATE = "−100 %/h"
    const val WIDEST_FPS = "120 FPS"
    /** The rate per hour shows from this much play on (before, a minute's change read as a huge rate). */
    const val PER_HOUR_FROM_MS = 5 * 60_000L
    /** 1.5.1 (round-3 review, finding 2): a slot's placeholder while the panel's first read is pending ([reading]), only when
     *  that slot shows a reading after it: the battery used needs the battery at the session's start ([startBattery]); the
     *  [rate] also [PER_HOUR_FROM_MS] of play ([ms]). Else the slot is as after the read (a placeholder that vanished promised
     *  a reading that never came). Pure (PanelPolishRound3Test). */
    fun waits(reading: Boolean, startBattery: Int?, ms: Long, rate: Boolean = false): Boolean =
        reading && startBattery != null && (!rate || ms >= PER_HOUR_FROM_MS)

    /** [n] with its sign: the minus sign (U+2212) or a plus; 0 alone. Pure. */
    fun signed(n: Int): String = when { n < 0 -> "−${-n}"; n > 0 -> "+$n"; else -> "0" }
    /** The battery used as a reading ("−14 %", "+5 %" while charging). */
    fun used(n: Int): String = "${signed(n)} %"
    /** The rate per hour as a reading ("−10 %/h"). */
    fun rate(n: Int): String = "${signed(n)} %/h"
    /** The battery used per hour of play: [used] ÷ the hours of [ms], rounded; null before [PER_HOUR_FROM_MS] or with the
     *  battery unknown. No new read (the session's start and the level now). Pure (PanelSessionTest). */
    fun perHour(used: Int?, ms: Long): Int? =
        if (used == null || ms < PER_HOUR_FROM_MS) null else kotlin.math.round(used / (ms / 3_600_000f)).toInt()
    /** A Half row's caption: "This session · battery −14 %" (1.5.1 panel polish round 2, A16: the noun said); the battery
     *  unknown: "This session". Pure. */
    fun caption(used: Int?): Caption = Caption(listOfNotNull(used?.let { "This session · battery ${used(it)}" }, TITLE))
    /** A Full row's average frame rate's caption by its [level] ([app.wayfinder.ui.rateLevel] against the refresh rate):
     *  "Average"; slow, in words and its state's colour ("Average · low", "Average · very low"). Pure (PanelSessionTest). */
    fun averageCaption(level: Int): Caption = when (level) {
        2 -> Caption(listOf("Average · low"), Tone.WARN)
        3 -> Caption(listOf("Average · very low"), Tone.DANGER)
        else -> Caption(listOf(AVERAGE))
    }
}

internal object StorageWords {
    /** 1.5.1 (panel polish B2): the widest reading the hero shows (one hero scale per card). */
    const val WIDEST = "999 GB"
    const val TOTAL = "Total"
    const val LOW = "Storage low"
    fun big(s: StorageFree?): String = s?.inside?.let { "%.0f GB".format(it) } ?: "…"
    /** 1.5.1 (phase B): a size in whole GB, the number alone ("112"). */
    fun gb(x: Float): String = "%.0f".format(x)
    /** 1.5.1 (panel polish B2): the free space inside as ONE reading ("212 GB"); null = not known. */
    fun reading(s: StorageFree?): String? = s?.inside?.let { "${gb(it)} GB" }
    /** "112 GB free · card 400 GB" (1.5.1: templates, "{1} GB free" and "card {1} GB", so the pieces reach the catalogue). */
    fun line(s: StorageFree?): String = listOfNotNull(s?.inside?.let { "${gb(it)} GB free" },
        s?.card?.let { "card ${gb(it)} GB" }).joinToString(" · ")
    /** 1.5.1 (panel polish B2): the caption with its noun: "Storage free · card 87 GB", "Storage free" ([small],
     *  a 1x1: "Storage free", then "Free"); under 10 % of the total free: "Storage low" in the state's colour. Pure. */
    fun caption(s: StorageFree?, small: Boolean = false): Caption {
        val level = app.wayfinder.ui.storageLevel(s?.inside, s?.insideTotal)
        if (level > 0) return Caption(listOf(LOW), Tone.of(level))
        return if (small) Caption(listOf("Storage free", "Free"))
            else Caption(listOfNotNull(s?.card?.let { "Storage free · card ${gb(it)} GB" }, "Storage free"))
    }
    /** 1.5.1 (panel polish round 2, A15): the FREE share of the inside's total (the bar, as the hero says free space); null
     *  = the total unknown. Pure. */
    fun free(s: StorageFree?): Float? {
        val free = s?.inside ?: return null
        val total = s.insideTotal?.takeIf { it > 0f } ?: return null
        return (free / total).coerceIn(0f, 1f)
    }
}

// ── This session's clock ─────────────────────────────────────────────────

/** How long the app in front has been on a screen, and the battery when it came (This session). The service calls
 *  [seen] on every change of what is on the screens (main thread); memory only. */
internal object PanelSession {
    data class Start(val atMs: Long, val battery: Int?)
    @Volatile private var entries: Map<String, PanelSessionRules.Entry> = emptyMap()

    /** The service, on every change of what is on the screens (main thread). */
    fun seen(onScreens: Set<String>, nowMs: Long, battery: Int?) { entries = PanelSessionRules.update(entries, onScreens, nowMs, battery) }

    /** [pkg]'s session while it is on a screen; null = none (nothing in front, or not seen yet). */
    fun of(pkg: String?): Start? = PanelSessionRules.of(entries, pkg)
}

/** The pure core of [PanelSession] (PanelSessionTest). */
internal object PanelSessionRules {
    /** Gone longer than this, a package's session starts over (a trip to Recents doesn't reset it). */
    const val GAP_MS = 300_000L

    /** A package's session: its [startMs] and the [battery] then; [goneMs] = when it left the screens (null = on one now). */
    data class Entry(val startMs: Long, val battery: Int?, val goneMs: Long? = null)

    fun update(entries: Map<String, Entry>, onScreens: Set<String>, nowMs: Long, battery: Int?): Map<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        for (p in onScreens) {
            val e = entries[p]
            out[p] = when {
                e == null -> Entry(nowMs, battery)
                e.goneMs == null -> e
                nowMs - e.goneMs <= GAP_MS -> e.copy(goneMs = null)          // back within the gap: the same session
                else -> Entry(nowMs, battery)
            }
        }
        for ((p, e) in entries) if (p !in onScreens) {
            val gone = e.goneMs ?: nowMs
            if (nowMs - gone <= GAP_MS) out[p] = e.copy(goneMs = gone)      // kept a while (Recents, a popup), then dropped
        }
        return out
    }

    fun of(entries: Map<String, Entry>, pkg: String?): PanelSession.Start? =
        pkg?.let { entries[it] }?.takeIf { it.goneMs == null }?.let { PanelSession.Start(it.startMs, it.battery) }
}

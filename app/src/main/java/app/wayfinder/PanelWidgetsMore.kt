package app.wayfinder

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.Icon
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Sparkline
import app.wayfinder.ui.Text
import app.wayfinder.ui.heatColour

/*
 * 1.5-beta3 (panel rework, spec 4): the quick panel's new widgets, and the old Brightness and volume card as a widget. Built
 * from the shared ui/ pieces and tokens only (Glass, Plain and High contrast need no code of their own). Every widget reads the
 * panel's ONE sampler ([LocalPanelStats]); a slower read runs only while the widget shows ([PanelStats.use]); only the page in
 * view is drawn, so a widget on another page, or the panel closed, costs nothing. While the panel arranges
 * ([LocalArranging]) a widget stays live but does nothing and its own controls are out of the controller's reach (the cell's
 * layer takes the keys). The words and the rules are pure objects at the end (PanelWidgetsMoreTest, PanelSessionTest).
 */

/** Draws a widget of the catalog that is not one of the old cards (SPEC 4.3) at [size]. Unknown [name]: nothing. */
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

/** A widget without controls of its own: one stop whose A does [onClick] (null: display only, not a stop), filling its cell,
 *  its content centred vertically. [spoken] = what TalkBack reads. */
@Composable
private fun WidgetShell(onClick: (() -> Unit)?, spoken: String, content: @Composable () -> Unit) {
    val arranging = LocalArranging.current
    val m = Modifier.fillMaxSize().semantics { contentDescription = app.wayfinder.ui.tr(spoken) }
    val body: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().padding(horizontal = WidgetDims.PAD_H.dp, vertical = WidgetDims.PAD_V.dp),
            contentAlignment = Alignment.CenterStart) { content() }
    }
    if (onClick == null || arranging) GlassPanel(m, radius = Radii.Card) { body() }
    else FocusableGlass(onClick = onClick, modifier = m, radius = Radii.Card, strong = false) { body() }
}

/** A widget with controls of its own (sliders, chips, buttons): a still glass filling its cell; its controls are reached as
 *  usual, never while arranging. */
@Composable
private fun ControlsShell(content: @Composable () -> Unit) {
    val arranging = LocalArranging.current
    GlassPanel(Modifier.fillMaxSize(), radius = Radii.Card) {
        Box(Modifier.fillMaxSize().then(inert(arranging)).padding(horizontal = WidgetDims.PAD_H.dp, vertical = WidgetDims.PAD_V.dp),
            contentAlignment = Alignment.CenterStart) { content() }
    }
}

/** One line of text that shrinks to fit its width (no smaller than the panel's readable floor, [WidgetDims.FIT_FLOOR]), then
 *  clips: a text never wraps out of its cell. */
@Composable
private fun FitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, align: TextAlign? = null) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val w = with(density) { measurer.measure(app.wayfinder.ui.tr(text), style).size.width.toDp().value }
        val floor = (WidgetDims.FIT_FLOOR / density.fontScale).coerceAtMost(WidgetDims.FIT_FLOOR)
        val scale = if (w <= 0f) 1f else (maxWidth.value / w).coerceIn(floor, 1f)
        Text(text, color = color, style = style.copy(fontSize = style.fontSize * scale), maxLines = 1, softWrap = false,
            overflow = TextOverflow.Clip, textAlign = align, modifier = Modifier.fillMaxWidth())
    }
}

/** A big number over its small line (Battery, Temperatures, Storage, This session). */
@Composable
private fun BigOver(big: String, under: String?, colour: Color, modifier: Modifier = Modifier, small: String? = null,
                    bigStyle: TextStyle = MaterialTheme.typography.headlineSmall) {
    val g = LocalGlass.current
    Column(modifier) {
        if (small != null) FitText(small, MaterialTheme.typography.labelMedium, g.textSecondary)
        FitText(big, bigStyle.copy(fontWeight = FontWeight.SemiBold), colour)
        if (under != null) FitText(under, MaterialTheme.typography.labelMedium, g.textSecondary)
    }
}

/** The slower reads (the charger, the draw, storage) while this widget shows. */
@Composable
private fun UseSlowReads(stats: PanelStats) {
    DisposableEffect(stats) { stats.use(true); onDispose { stats.use(false) } }
}

/** Opens a Hub page from the panel (the Battery page, the Controller page), then closes the panel. */
private fun openPage(ctx: Context, page: String, env: WidgetEnv) { PanelShortcuts.openWayfinder(ctx, page); env.close() }

// ── Brightness, Volume, Brightness and volume ────────────────────────────

/** Brightness and volume side by side (SPEC 4.2): the two halves of the old card. A row high: each half its Both slider, its
 *  expand button opens the level sheet; two rows high: each half shows Both, Top and Bottom. */
@Composable
internal fun LevelsWidget(size: CellSize) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(PanelDims.GAP_DP.dp)) {
        LevelHalf(brightness = true, size = size, modifier = Modifier.weight(1f).fillMaxHeight())
        LevelHalf(brightness = false, size = size, modifier = Modifier.weight(1f).fillMaxHeight())
    }
}

/** One level widget (Brightness or Volume): its title and its sliders, as the old card's half. */
@Composable
private fun LevelHalf(brightness: Boolean, size: CellSize, modifier: Modifier) {
    val g = LocalGlass.current
    val arranging = LocalArranging.current
    val oneRow = size.h == 1
    GlassPanel(modifier, radius = Radii.Card) {
        Column(Modifier.fillMaxSize().then(inert(arranging)).padding(horizontal = WidgetDims.LEVEL_PAD_H.dp, vertical = WidgetDims.LEVEL_PAD_V.dp),
            verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (brightness) Icons.Rounded.LightMode else Icons.Rounded.VolumeUp, null, tint = g.accent,
                    modifier = Modifier.size(WidgetDims.TITLE_ICON.dp))
                Text(if (brightness) "Brightness" else "Volume", color = g.textPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            if (brightness) BrightnessSliders(compact = true, sideExit = true, foldSheet = oneRow, collapsible = oneRow)
            else VolumeSliders(compact = true, sideExit = true, foldSheet = oneRow, collapsible = oneRow)
        }
    }
}

// ── Battery ──────────────────────────────────────────────────────────────

@Composable
private fun BatteryWidget(size: CellSize, env: WidgetEnv) {
    val stats = LocalPanelStats.current ?: return
    UseSlowReads(stats)
    UseHardware(stats)
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val plug = stats.plug
    val big = BatteryWords.big(stats.snap?.battery)
    val under = BatteryWords.under(plug?.plugged == true, plug?.phrase, stats.hoursLeft)
    val extra = BatteryWords.extra(stats.watts, plug?.limit == true, plug?.direct == true)
    WidgetShell({ openPage(ctx, HubPage.BATTERY, env) }, BatteryWords.spoken(big, under, extra)) {
        if (size.w < PanelGridRules.COLS) BigOver(big, under, g.textPrimary, Modifier.fillMaxWidth())
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WidgetDims.GAP.dp)) {
            BigOver(big, under, g.textPrimary, Modifier.weight(1f))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                for (line in extra) FitText(line, MaterialTheme.typography.labelLarge, g.textSecondary, align = TextAlign.End)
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
    @Suppress("UNUSED_VARIABLE") val tick = PanelHistory.tick.intValue
    val pts = if (size.w >= PanelGridRules.COLS) PanelHistory.points() else emptyList()
    val any = TempsWords.hasPoints(pts)
    val spoken = TempsWords.spoken(DetailsText.big("cpu", r), DetailsText.big("gpu", r), DetailsText.under("battery", r))
    WidgetShell(env.openDetails.takeUnless { arranging }, spoken) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WidgetDims.GAP.dp)) {
                for (id in TempsWords.BIG) BigOver(DetailsText.big(id, r), DetailsItems.NAMES[id] ?: id,
                    heatColour(g, DetailsText.heat(id, r)), Modifier.weight(1f))
                // a Half row: the battery small beside the two big numbers
                if (size.w < PanelGridRules.COLS) BigOver(TempsWords.batteryTemp(r), DetailsItems.NAMES["battery"],
                    heatColour(g, DetailsText.heat("battery", r)), Modifier.weight(1f), bigStyle = MaterialTheme.typography.titleMedium)
                else {
                    BigOver(TempsWords.batteryTemp(r), DetailsItems.NAMES["battery"], heatColour(g, DetailsText.heat("battery", r)), Modifier.weight(1f))
                    // a row high: the CPU's last 10 minutes beside the numbers
                    if (size.h == 1) Box(Modifier.weight(2f).height(WidgetDims.GRAPH.dp), contentAlignment = Alignment.CenterStart) {
                        if (!any) FitText(TempsWords.EMPTY, MaterialTheme.typography.labelMedium, g.textTertiary)
                        else Sparkline(HistoryRing.line(pts) { it.cpuTemp }, g.accent, Modifier.fillMaxWidth().height(WidgetDims.GRAPH.dp))
                    }
                }
            }
            // two rows high: the temperature and load graphs (CPU in the accent, GPU in amber), as the Details sheet's
            if (size.h >= 2 && size.w >= PanelGridRules.COLS) {
                if (!any) FitText(TempsWords.EMPTY, MaterialTheme.typography.labelMedium, g.textTertiary)
                else for ((title, pick) in TempsWords.graphs()) {
                    val a = HistoryRing.line(pts) { pick(it).first }; val b = HistoryRing.line(pts) { pick(it).second }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.GAP.dp)) {
                        Text(title, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            modifier = Modifier.width(WidgetDims.GRAPH_LABEL.dp))
                        Box(Modifier.weight(1f).height(WidgetDims.GRAPH_SMALL.dp)) {
                            val range = HistoryRing.range(a + b)
                            val lo = range?.first?.minus(2f); val hi = range?.second?.plus(2f)
                            Sparkline(a, g.accent, Modifier.fillMaxWidth().height(WidgetDims.GRAPH_SMALL.dp), min = lo, max = hi)
                            Sparkline(b, g.warn, Modifier.fillMaxWidth().height(WidgetDims.GRAPH_SMALL.dp), min = lo, max = hi)
                        }
                    }
                }
            }
        }
    }
}

// ── Controllers ──────────────────────────────────────────────────────────

@Composable
private fun ControllersWidget(size: CellSize, env: WidgetEnv) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    @Suppress("UNUSED_VARIABLE") val v = ExtPadsCtl.version.intValue
    val pads = ExtPadsCtl.byPlayer().filter { !it.away }
    val thorNo = if (pads.isEmpty()) 1 else ExtPadsCtl.playerNo(ctx, null).now
    val seats = listOf(ControllerWords.Seat(thorNo, NavPages.title(HubPage.THOR), -1)) +
        pads.map { ControllerWords.Seat(ExtPadsCtl.playerNo(ctx, it).now, it.name, it.battery) }
    val lock = "Controller lock: " + PanelRules.lockValue(AppSettings.focusLockEnabled, AppSettings.focusSticky, AppSettings.focusLockTop)
    val lines = if (size.w < PanelGridRules.COLS) listOf(ControllerWords.player1(seats), ControllerWords.count(seats.size))
        else ControllerWords.lines(seats) + lock
    WidgetShell({ openPage(ctx, HubPage.CONTROLLER, env) }, lines.joinToString(". ")) {
        Column(Modifier.fillMaxWidth()) {
            lines.forEachIndexed { i, l ->
                FitText(l, if (i == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                    if (i == 0) g.textPrimary else g.textSecondary)
            }
        }
    }
}

// ── App pairs ────────────────────────────────────────────────────────────

@Composable
private fun PairsWidget(size: CellSize, env: WidgetEnv) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val arranging = LocalArranging.current
    val pairs = Layouts.pairs.toList()
    val shown = pairs.take(PairsWords.cap(size))
    ControlsShell {
        if (shown.isEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WidgetDims.GAP.dp)) {
            Text(PairsWords.NONE, color = g.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            GlassButton(PairsWords.SAVE, { if (!arranging) env.openPairs() }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT)
        }
        else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
            val rows = shown.chunked(PairsWords.PER_ROW)
            rows.forEachIndexed { i, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
                    for (p in row) {
                        val name = PanelShortcuts.info(ctx, "pair:${p.id}")?.name ?: "?"
                        GlassButton(name, { if (!arranging) env.after(PairsWords.OPEN_MS) { ForegroundAppService.open("pair:" + p.id) } },
                            Modifier.weight(1f), kind = ButtonKind.QUIET, size = ButtonSize.COMPACT)
                    }
                    // "All pairs" ends the last row (a short row keeps the others' width)
                    if (i == rows.lastIndex) {
                        repeat(PairsWords.PER_ROW - row.size) { Box(Modifier.weight(1f)) }
                        GlassButton(PairsWords.ALL, { if (!arranging) env.openPairs() }, Modifier.weight(1f), kind = ButtonKind.QUIET,
                            size = ButtonSize.COMPACT)
                    } else Box(Modifier.weight(1f))
                }
            }
        }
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
    val tuner = remember { Tuners.installed(ctx) }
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
    ControlsShell {
        if (size.h >= 2) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
            PartRow("Performance") {
                if (tuner != null) PartChip(PerfWords.tunerLine(tuner), null, false, Modifier.weight(1f).height(WidgetDims.CHIP_ROW.dp)) { pickPerf(perf) }
                else for (m in levels) PartChip(m.label, null, m.value == perf, Modifier.weight(1f).height(WidgetDims.CHIP_ROW.dp)) { pickPerf(m.value) }
            }
            PartRow("Fan") {
                if (pulse) PartChip("Pulse", null, false, Modifier.weight(1f).height(WidgetDims.CHIP_ROW.dp)) { pickFan(fan) }
                else for (m in PerfWidgetRules.FANS) PartChip(m.label, null, m.value == fan, Modifier.weight(1f).height(WidgetDims.CHIP_ROW.dp)) { pickFan(m.value) }
            }
            PartRow("Refresh rate") {
                if (pulse) PartChip("Pulse", null, false, Modifier.weight(1f).height(WidgetDims.CHIP_ROW.dp)) { pickHz(hz120) }
                else for (on in listOf(false, true)) PartChip(PerfWords.hz(on), null, on == hz120, Modifier.weight(1f).height(WidgetDims.CHIP_ROW.dp)) { pickHz(on) }
            }
        }
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
            // Performance: its three levels; Fan: its value, A the next (never Off); Refresh rate: A switches
            if (tuner != null) PartChip("Performance", PerfWords.tunerLine(tuner), false, Modifier.weight(3f)) { pickPerf(perf) }
            else for (m in levels) PartChip(m.label, if (m.value == perf) "Performance" else null, m.value == perf, Modifier.weight(1f)) { pickPerf(m.value) }
            PartChip("Fan", if (pulse) "Pulse" else fanNow, !pulse && fan != FanMode.SMART.value, Modifier.weight(1f)) {
                pickFan(PerfWidgetRules.nextFan(fan)) }
            PartChip("Refresh rate", if (pulse) "Pulse" else PerfWords.hz(hz120), !pulse && hz120, Modifier.weight(1f)) { pickHz(!hz120) }
        }
    }
}

/** A labelled row of the Performance widget two rows high: its name, then its choices. */
@Composable
private fun PartRow(title: String, choices: @Composable RowScope.() -> Unit) {
    val g = LocalGlass.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
        Text(title, color = g.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(WidgetDims.PART_LABEL.dp))
        choices()
    }
}

/** One part a press acts on (a level, the fan, the refresh rate, a sound switch): its name, its value under it; [on] = washed
 *  with the accent, as an on tile; [dim] = it can't act now (its press says why). */
@Composable
private fun PartChip(label: String, value: String?, on: Boolean, modifier: Modifier, icon: ImageVector? = null, pkg: String? = null,
                     dim: Boolean = false, onClick: () -> Unit) {
    val g = LocalGlass.current
    FocusableGlass(onClick = onClick, modifier = modifier.fillMaxHeight(), radius = Radii.Row, strong = false,
        well = if (on) g.accent.copy(alpha = WidgetDims.ON_WELL) else Color.Unspecified) {
        Column(Modifier.fillMaxSize().alpha(if (dim) WidgetDims.DIM else 1f).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) TileIcon(icon, pkg, if (on) g.accent else g.textSecondary, WidgetDims.CHIP_ICON.dp)
            FitText(label, MaterialTheme.typography.labelMedium, g.textPrimary, align = TextAlign.Center)
            if (value != null) FitText(value, MaterialTheme.typography.labelSmall.copy(fontWeight = if (on) FontWeight.SemiBold else null),
                g.textSecondary, align = TextAlign.Center)
        }
    }
}

// ── Sound ────────────────────────────────────────────────────────────────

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
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.ROW_GAP.dp)) {
            Column(Modifier.weight(1f)) {
                FitText("Sound", MaterialTheme.typography.labelLarge, g.textPrimary)
                FitText(SoundWords.output(out), MaterialTheme.typography.labelMedium, g.textSecondary)
            }
            for (id in SoundWords.TILES) all[id]?.let { t ->
                PartChip(t.label, t.value, t.on, Modifier.weight(1f), icon = t.icon, pkg = t.pkg, dim = t.disabled) { if (!arranging) t.action() }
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
    val app = remember { ForegroundAppService.panelApp() }
    val start = PanelSession.of(app)
    UseHardware(stats, on = size.w >= PanelGridRules.COLS && start != null)   // the battery used, at Full row
    val length = start?.let { SessionWords.length(SystemClock.elapsedRealtime() - it.atMs) }
    val battery = if (size.w >= PanelGridRules.COLS) start?.let { SessionWords.battery(it.battery, stats.snap?.battery) } else null
    val spoken = listOfNotNull(SessionWords.TITLE, length ?: SessionWords.NONE, battery).joinToString(", ")
    WidgetShell(null, spoken) {
        if (length == null) Column {
            FitText(SessionWords.TITLE, MaterialTheme.typography.labelMedium, g.textSecondary)
            FitText(SessionWords.NONE, MaterialTheme.typography.bodyMedium, g.textTertiary)
        }
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetDims.GAP.dp)) {
            BigOver(length, null, g.textPrimary, Modifier.weight(1f), small = SessionWords.TITLE, bigStyle = MaterialTheme.typography.titleLarge)
            if (battery != null) FitText(battery, MaterialTheme.typography.labelLarge, g.textSecondary, Modifier.weight(1f), align = TextAlign.End)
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
    WidgetShell(null, "Storage: $line") {
        if (size.w == 1) BigOver(StorageWords.big(s), StorageWords.FREE, g.textPrimary, Modifier.fillMaxWidth())
        else BigOver(StorageWords.big(s), line.takeIf { it.isNotEmpty() }?.let { StorageWords.under(s) }, g.textPrimary,
            Modifier.fillMaxWidth(), small = "Storage", bigStyle = MaterialTheme.typography.titleLarge)
    }
}

// ── the numbers and the words (pure: PanelWidgetsMoreTest) ──────────────

/** The widgets' measures (dp, ms, fractions) in one place. */
internal object WidgetDims {
    const val PAD_H = 12
    const val PAD_V = 6
    const val LEVEL_PAD_H = 10
    const val LEVEL_PAD_V = 4
    const val GAP = 10
    const val ROW_GAP = 6
    const val TITLE_ICON = 18
    const val CHIP_ICON = 18
    /** A choice of the Performance widget two rows high (three rows of them fit its cell). */
    const val CHIP_ROW = 36
    const val GRAPH = 40
    const val GRAPH_SMALL = 30
    const val GRAPH_LABEL = 84
    const val PART_LABEL = 96
    /** Text shrinks to this much of its size to fit, then clips (the panel's readable floor, as the Details card). */
    const val FIT_FLOOR = 0.72f
    /** An on part: the accent under its glass, as an on tile. */
    const val ON_WELL = 0.14f
    /** A part that can't act now, dimmed as a dimmed tile. */
    const val DIM = 0.5f
}

internal object BatteryWords {
    fun big(level: Int?): String = level?.let { "$it %" } ?: "…"
    /** Unplugged: the time left at this draw ("3 h 10 min left"); plugged: the charger's phrase ("charging", "full"…). */
    fun under(plugged: Boolean, phrase: String?, hoursLeft: Float?): String =
        if (plugged) phrase ?: "charging" else hoursLeft?.let { "${durationWords(it)} left" } ?: "…"
    /** A full row adds what it draws (the 10 s average, as Details and the top row) and the charging switches that are on. */
    fun extra(watts: Float?, limit: Boolean, direct: Boolean): List<String> = listOfNotNull(
        watts?.let { "%.1f W".format(it) }, LIMIT.takeIf { limit }, DIRECT.takeIf { direct })
    fun spoken(big: String, under: String, extra: List<String>): String = (listOf("Battery $big", under) + extra).joinToString(", ")
    const val LIMIT = "80 % limit"
    const val DIRECT = "Direct power"
}

internal object TempsWords {
    const val EMPTY = "Graphs start with a game in front."
    /** The two big numbers. */
    val BIG = listOf("cpu", "gpu")
    fun hasPoints(points: List<HistoryPoint?>): Boolean = points.any { it != null }
    fun batteryTemp(r: PanelReadings): String = r.snap?.batteryTemp?.let { "%.0f°".format(it) } ?: "…"
    fun spoken(cpu: String, gpu: String, battery: String): String = "Temperatures: CPU $cpu, GPU $gpu, $battery"
    /** Two rows high: the graphs, each a pair of lines (CPU, GPU). */
    fun graphs(): List<Pair<String, (HistoryPoint) -> Pair<Float?, Float?>>> = listOf(
        "Temperature" to { p -> p.cpuTemp to p.gpuTemp },
        "Load" to { p -> p.cpuLoad?.toFloat() to p.gpuLoad?.toFloat() },
    )
}

internal object ControllerWords {
    /** A controller as the widget lists it: its player [number] (0 = none yet), its [name], its [battery] 0 to [BATTERY_MAX]
     *  (-1 = not read). */
    data class Seat(val number: Int, val name: String, val battery: Int)
    /** The battery steps a connected controller reports (ExtPads: 0 to 4). */
    const val BATTERY_MAX = 4
    /** Full row: this many controllers, then the lock. */
    const val LINES = 2

    fun player1(seats: List<Seat>): String = "Player 1: " + (seats.firstOrNull { it.number == 1 } ?: seats.firstOrNull())?.name.orEmpty()
    fun count(n: Int): String = if (n == 1) "1 controller" else "$n controllers"
    /** By player number (none yet last): "1 Thor", "2 DualSense · battery 3 of 4". */
    fun lines(seats: List<Seat>, max: Int = LINES): List<String> =
        seats.sortedBy { if (it.number > 0) it.number else Int.MAX_VALUE }.take(max).map { s ->
            listOfNotNull((if (s.number > 0) "${s.number} " else "") + s.name,
                s.battery.takeIf { it in 0..BATTERY_MAX }?.let { "battery $it of $BATTERY_MAX" }).joinToString(" · ")
        }
}

internal object PairsWords {
    const val NONE = "No app pairs yet"
    const val SAVE = "Save these two"
    const val ALL = "All pairs"
    /** A row of pair buttons. */
    const val PER_ROW = 3
    /** The panel closes first, then the pair opens (the tile's way). */
    const val OPEN_MS = 250L
    /** How many pairs a size shows: a row high 3, two rows 6. */
    fun cap(size: CellSize): Int = PER_ROW * size.h.coerceIn(1, 2)
}

internal object PerfWords {
    /** Above this a peak refresh rate reads as 120 Hz (as the tile). */
    const val HZ_SPLIT = 90f
    /** Read again after a change (root writes land later), and once more for the fan AYN may move. */
    const val REREAD_MS = 350L
    const val FAN_REREAD_MS = 2000L
    fun hz(hz120: Boolean): String = if (hz120) "120 Hz" else "60 Hz"
    fun tunerLine(tuner: String): String = "$tuner manages the CPU"
    /** 1.5-beta4 (H26 a): [ctTile] ClusterTune 1.5 or later answers: the pill points to the ClusterTune tile. */
    fun tunerPill(tuner: String, ctTile: Boolean = false): String = tunerPillBase(tuner).let { base ->
        if (ctTile && tuner == "ClusterTune") "$base. $CT_POINTER" else base }
    private fun tunerPillBase(tuner: String): String = "$tuner manages the CPU: Wayfinder leaves performance to it"
    const val CT_POINTER = "Add the ClusterTune tile to switch its profiles"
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
}

internal object SessionWords {
    const val TITLE = "This session"
    const val NONE = "No game or app in front"
    fun length(ms: Long): String = durationWords(ms.coerceAtLeast(0L) / 3_600_000f)
    /** "Battery 82 % to 64 %"; null when either end is unknown. */
    fun battery(from: Int?, to: Int?): String? = if (from == null || to == null) null else "Battery $from % to $to %"
}

internal object StorageWords {
    const val FREE = "free"
    fun big(s: StorageFree?): String = s?.inside?.let { "%.0f GB".format(it) } ?: "…"
    /** "112 GB free · card 400 GB". */
    fun line(s: StorageFree?): String = listOfNotNull(s?.inside?.let { "%.0f GB free".format(it) },
        s?.card?.let { "card %.0f GB".format(it) }).joinToString(" · ")
    /** Under the big number at a Half row: "free", and the card. */
    fun under(s: StorageFree?): String = listOfNotNull(FREE, s?.card?.let { "card %.0f GB".format(it) }).joinToString(" · ")
}

// ── This session's clock ─────────────────────────────────────────────────

/** How long the app in front has been on a screen, and the battery when it came (SPEC 4.3, This session). The service calls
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

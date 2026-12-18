package app.wayfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.focus.focusTarget
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AppSettingsAlt
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.modalDim
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlassSwitchRow
import app.wayfinder.ui.Icon
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.ReleaseGate
import app.wayfinder.ui.Text
import app.wayfinder.ui.focusIndicator
import app.wayfinder.ui.modalSurface
import app.wayfinder.ui.reportingFocusRequester
import app.wayfinder.ui.requestAfterLayout
import kotlinx.coroutines.delay

/*
 * 1.5-beta3 (panel rework): Arrange is the panel itself, same page, same size, live values. Added over the grid
 * and nothing else (slightly minimal: one accent, no outlines on placed widgets): a small round minus at each widget's
 * corner, a faint outline with a plus on each free cell, the lifted widget a little bigger with the accent outline. Every
 * change saves at once; only a lift is a working copy (B puts it back). This file: those layers, the Add list, a widget's
 * options and the Top row options.
 */

/** Where a small sheet goes on the bottom screen (pure, ArrangeTouchTest). */
internal object PanelPlaceRules {
    /** The sheet goes to the half of the panel away from its widget: at the top when the widget is in the lower half. */
    fun sheetAtTop(targetTop: Float, targetBottom: Float, height: Float): Boolean = (targetTop + targetBottom) / 2f > height / 2f
}

/** A touch drag in Arrange, pure (ArrangeTouchTest). */
internal object ArrangeTouchRules {
    /** The top-left a finger at ([x], [y]) (grid px) asks for: its cell minus where the widget was grabbed ([grabCol],
     *  [grabRow], in cells), kept in bounds for [size]. */
    fun target(x: Float, y: Float, cellW: Float, cellH: Float, gap: Float, grabCol: Int, grabRow: Int, size: CellSize): Pair<Int, Int> {
        val col = kotlin.math.floor(x / (cellW + gap)).toInt() - grabCol
        val row = kotlin.math.floor(y / (cellH + gap)).toInt() - grabRow
        return col.coerceIn(0, PanelGridRules.COLS - size.w) to row.coerceIn(0, PanelGridRules.ROWS - size.h)
    }

    /** The cell of a widget that [at] (px from its top-left) falls in, kept inside its [size]. */
    fun grab(at: Float, cell: Float, gap: Float, span: Int): Int = kotlin.math.floor(at / (cell + gap)).toInt().coerceIn(0, span - 1)

    /** The page edge a finger at [x] holds: -1 left, +1 right, 0 none ([edge] px from either side of [width]). */
    fun edge(x: Float, width: Float, edge: Float): Int = when {
        x <= edge -> -1
        x >= width - edge -> 1
        else -> 0
    }

    /** A carry is due once the finger has held that edge for [PanelDims.EDGE_HOLD_MS] (it must have left the edges since
     *  the lift: a widget picked up at the edge doesn't fly off by itself). */
    fun carryDue(heldSinceMs: Long?, nowMs: Long, leftEdges: Boolean): Boolean =
        leftEdges && heldSinceMs != null && nowMs - heldSinceMs >= PanelDims.EDGE_HOLD_MS
}

/** A touch drag going on: the widget, its page as it was when the drag began, where it was grabbed, the finger (grid px),
 *  the preview ([PanelGridRules.move] from [base], never from a preview: it never flickers). */
internal data class ArrangeDrag(
    val id: String, val page: Int, val base: PanelPage, val blocked: Set<Int>, val grab: Offset, val grabCol: Int, val grabRow: Int,
    val finger: Offset, val preview: PanelPage?, val edge: Int = 0, val leftEdges: Boolean = false,
)

/** 1.5.1 (device pass): Up on an Arrange stop of the first [row] with nothing lifted: taken ([toName] on the press), so
 *  the page in view's name gets the focus, never the + above a Full row. False = not taken (the D-pad's search). */
internal fun upFirstRow(e: androidx.compose.ui.input.key.KeyEvent, k: ArrangeKeys.Key, row: Int, ui: PanelUi, toName: (() -> Unit)?): Boolean {
    if (k != ArrangeKeys.Key.UP || toName == null || ui.lift != null || !PanelGridRules.arrangeUpToName(row)) return false
    if (e.type == KeyEventType.KeyDown) toName()
    return true
}

/** The lifted widget's scale. */
internal const val LIFT_SCALE = 1.03f

/** A cell's title in words: the widget's (the catalog's), or the shortcut's name. */
internal fun cellTitle(ctx: android.content.Context, cell: PanelCell): String =
    if (cell.isShortcut) PanelShortcuts.info(ctx, cell.name)?.name ?: cell.name
    else WidgetCatalog.ALL[cell.kind]?.title ?: PanelWords.NOT_IN_VERSION

/** Arrange's key in Compose's terms ([ArrangeKeys.Key]); null = not one of Arrange's. */
internal fun arrangeKey(k: Key): ArrangeKeys.Key? = when (k) {
    Key.ButtonA, Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> ArrangeKeys.Key.A
    Key.ButtonX -> ArrangeKeys.Key.X
    Key.ButtonY -> ArrangeKeys.Key.Y
    Key.DirectionUp -> ArrangeKeys.Key.UP
    Key.DirectionDown -> ArrangeKeys.Key.DOWN
    Key.DirectionLeft -> ArrangeKeys.Key.LEFT
    Key.DirectionRight -> ArrangeKeys.Key.RIGHT
    else -> null
}

/**
 * One widget or shortcut in Arrange: drawn as it looks (live, inert), ONE focusable layer on top that takes A, the D-pad,
 * X, Y and the touch (as today's ArrangeCell), the minus at its corner. Lifted: a little bigger, the accent outline.
 */
@Composable
internal fun ArrangeCellLayer(cell: PanelCell, page: Int, ui: PanelUi, arrange: ArrangeActions, req: FocusRequester,
                              targets: HashMap<String, LayoutCoordinates>, pinned: Boolean, geo: GridGeo?, widthPx: Float,
                              upToName: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val gate = remember { ReleaseGate() }
    val mem = app.wayfinder.ui.LocalFocusMemory.current
    val lifted = ui.lift?.id == cell.id
    // final review: a drag's every move changes ui.drag; a cell reads only whether it is the one dragged (and its layer reads
    // the finger at draw time), so the other cells are not built again at each move
    val dragging by remember(cell.id) { derivedStateOf { ui.drag?.id == cell.id } }
    val up = lifted || dragging
    val shape = RoundedCornerShape(Radii.Card)
    val title = remember(cell.id) { cellTitle(ctx, cell) }
    val now by rememberUpdatedState(cell)
    val act by rememberUpdatedState(arrange)
    val hasOptions = ArrangeKeys.hasOptions(cell.id)
    val edgePx = with(density) { PanelDims.EDGE_DP.dp.toPx() }
    // b3w (device pass V, C3): carried by L1 / R1 the lifted widget is a new node on the new page, and the focus went with
    // the old page's node (the D-pad then moved the focus, A dropped nothing). It asks for it back through a requester of
    // its own (the shared one still said "focused" for the old node), again while it has it not, for a page's change or two
    val own = remember { FocusRequester() }
    var holds by remember { mutableStateOf(false) }
    val sheets = app.wayfinder.ui.LocalSheetHost.current
    val claim = ArrangeKeys.claimsFocus(lifted, inView = page == PanelPages.page, holds = holds,
        sheetUp = ui.sheetOpen || sheets?.sheets?.isNotEmpty() == true)
    LaunchedEffect(claim) {
        if (!claim) return@LaunchedEffect
        val until = android.os.SystemClock.uptimeMillis() + PanelDims.LIFT_CLAIM_MS
        while (!own.requestAfterLayout() && android.os.SystemClock.uptimeMillis() < until) { /* a frame each try */ }
    }

    fun onKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val k = arrangeKey(e.key) ?: return false
        val isLifted = ui.lift?.id == cell.id
        // 1.5.1 (device pass): Up from the first row = the page in view's name, nothing lifted ([PanelGridRules.arrangeUpToName])
        if (upFirstRow(e, k, cell.row, ui, upToName)) return true
        if (k == ArrangeKeys.Key.A) return gate.onKey(e) {
            when {
                pinned -> act.options(cell.id)            // a pinned Details: A opens its options (On every page off moves it)
                isLifted -> act.drop()
                ui.lift == null -> act.lift(cell.id)
            }
        }
        return when (val a = ArrangeKeys.act(k, isLifted, onFreeCell = false, hasOptions = hasOptions || pinned)) {
            is ArrangeKeys.Act.Step -> { if (e.type == KeyEventType.KeyDown) act.step(cell.id, a.dCol, a.dRow); true }
            ArrangeKeys.Act.Options -> { if (e.type == KeyEventType.KeyUp) act.options(cell.id); true }
            ArrangeKeys.Act.Remove -> { if (e.type == KeyEventType.KeyUp && ui.lift == null) act.remove(cell.id); true }
            else -> false
        }
    }

    // the edge carry by touch: held at a page edge for EDGE_HOLD_MS, the widget goes to that side's page
    val edgeSide by remember(cell.id) { derivedStateOf { ui.drag?.takeIf { it.id == cell.id && it.leftEdges }?.edge ?: 0 } }
    LaunchedEffect(edgeSide) {
        if (edgeSide == 0) return@LaunchedEffect
        val since = android.os.SystemClock.uptimeMillis()
        delay(PanelDims.EDGE_HOLD_MS)
        val d = ui.drag
        if (d != null && d.id == now.id && d.edge == edgeSide &&
            ArrangeTouchRules.carryDue(since, android.os.SystemClock.uptimeMillis(), d.leftEdges)) {
            ui.drag = null
            act.carryTouch(d.id, edgeSide)
        }
    }

    Box(Modifier.fillMaxSize()
        .graphicsLayer {
            val drag = ui.drag?.takeIf { it.id == cell.id }
            if (drag != null && geo != null) {
                translationX = drag.finger.x - drag.grab.x - geo.x(cell.col)
                translationY = drag.finger.y - drag.grab.y - geo.y(cell.row)
            }
            val s = if (up) LIFT_SCALE else 1f; scaleX = s; scaleY = s
        }
        .onGloballyPositioned { targets["cell:" + cell.id] = it }
        .reportingFocusRequester(req)
        .reportingFocusRequester(own)
        .focusIndicator(shape)
        .onFocusChanged { holds = it.isFocused; if (it.isFocused) { ui.focused = cell.id; mem?.last = req } else gate.armed = false }
        .onKeyEvent { onKey(it) }
        .semantics {
            contentDescription = app.wayfinder.ui.tr(title)
            if (up) stateDescription = app.wayfinder.ui.tr(PanelWords.LIFTED)
            customActions = arrangeActions(cell, pinned, act)
        }
        .focusTarget()
        .drawWithContent {
            drawContent()
            if (up) drawRoundRect(g.accent, cornerRadius = CornerRadius(Radii.Card.toPx()), style = Stroke(2.dp.toPx()))
        }) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) { content() }
        // the touch (the widget's own controls never get one here): tap = its options, hold = lift and drag
        Box(Modifier.matchParentSize()
            .pointerInput(cell.id) { detectTapGestures(onTap = { act.options(now.id) }) }
            .pointerInput(cell.id, geo, pinned) {
                if (pinned || geo == null) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        val base = PanelPages.layout.pages.getOrNull(page) ?: return@detectDragGesturesAfterLongPress
                        val c = now
                        ui.lift = null; ui.working = null
                        val finger = Offset(geo.x(c.col) + at.x, geo.y(c.row) + at.y)
                        ui.drag = ArrangeDrag(c.id, page, base, PanelGridRules.blocked(PanelPages.layout), at,
                            ArrangeTouchRules.grab(at.x, geo.cellW, geo.gap, c.size.w), ArrangeTouchRules.grab(at.y, geo.cellH, geo.gap, c.size.h),
                            finger, null, ArrangeTouchRules.edge(finger.x, widthPx, edgePx), leftEdges = false)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        val d = ui.drag ?: return@detectDragGesturesAfterLongPress
                        val f = d.finger + amount
                        val (col, row) = ArrangeTouchRules.target(f.x, f.y, geo.cellW, geo.cellH, geo.gap, d.grabCol, d.grabRow, now.size)
                        val edge = ArrangeTouchRules.edge(f.x, widthPx, edgePx)
                        ui.drag = d.copy(finger = f, preview = PanelGridRules.move(d.base, d.id, col, row, d.blocked), edge = edge,
                            leftEdges = d.leftEdges || edge == 0)
                    },
                    onDragEnd = {
                        val d = ui.drag
                        ui.drag = null
                        // a drag that can't be placed snaps back
                        if (d?.preview != null && d.preview != d.base) act.place(d.page, d.preview)
                    },
                    onDragCancel = { ui.drag = null },
                )
            })
        if (!up) MinusBadge(Modifier.align(Alignment.TopEnd)) { act.remove(now.id) }
    }
}

/** TalkBack: a cell's moves in Arrange as actions (each saved at once, as today's arrangeActions). */
private fun arrangeActions(cell: PanelCell, pinned: Boolean, act: ArrangeActions): List<CustomAccessibilityAction> {
    val moves = if (pinned) emptyList() else listOf(
        CustomAccessibilityAction("Move up") { act.stepNow(cell.id, 0, -1); true },
        CustomAccessibilityAction("Move down") { act.stepNow(cell.id, 0, 1); true },
        CustomAccessibilityAction("Move left") { act.stepNow(cell.id, -1, 0); true },
        CustomAccessibilityAction("Move right") { act.stepNow(cell.id, 1, 0); true },
        // final review: these carry the widget; the page row's own actions turn the page
        CustomAccessibilityAction(PanelWords.MOVE_NEXT_PAGE) { act.carryTouch(cell.id, 1); true },
        CustomAccessibilityAction(PanelWords.MOVE_PREVIOUS_PAGE) { act.carryTouch(cell.id, -1); true },
    )
    return moves + listOf(
        CustomAccessibilityAction(PanelWords.REMOVE) { act.remove(cell.id); true },
        CustomAccessibilityAction("Options") { act.options(cell.id); true },
    )
}

/** The small round minus at a widget's corner (touch: removes it; the controller's way is Y). */
@Composable
private fun MinusBadge(modifier: Modifier, onRemove: () -> Unit) {
    val g = LocalGlass.current
    val tap by rememberUpdatedState(onRemove)
    // final review: drawn 22 dp, touched over BADGE_HIT_DP from the corner (a miss on the small circle opened the options)
    Box(modifier.size(BADGE_HIT_DP.dp).pointerInput(Unit) { detectTapGestures { tap() } }
        .semantics { contentDescription = app.wayfinder.ui.tr(PanelWords.REMOVE); onClick { tap(); true } }) {
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(BADGE_DP.dp).background(g.surfaceModal, CircleShape)
            .border(1.dp, g.textTertiary.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Remove, null, tint = g.textPrimary, modifier = Modifier.size(14.dp))
        }
    }
}

private const val BADGE_DP = 22
/** The minus's touch area from the widget's corner (the drawn circle is [BADGE_DP]). */
private const val BADGE_HIT_DP = 40
/** A free cell's faint outline (and the New page sheet's map of a page). */
internal const val FREE_ALPHA = 0.45f

/** A free cell in Arrange: a faint outline with a plus in its middle; A or a tap = the Add list for this spot. */
@Composable
internal fun FreeCellLayer(spot: Spot, ui: PanelUi, arrange: ArrangeActions, req: FocusRequester, targets: HashMap<String, LayoutCoordinates>,
                           upToName: (() -> Unit)? = null) {
    val g = LocalGlass.current
    val act by rememberUpdatedState(arrange)
    val up by rememberUpdatedState(upToName)
    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { targets[spot.key] = it }
        .onKeyEvent { e -> arrangeKey(e.key)?.let { k -> upFirstRow(e, k, spot.row, ui, up) } ?: false }
        .onFocusChanged { if (it.isFocused) ui.focused = spot.key }
        .pickable(req, PanelWords.ADD_HERE) { if (ui.lift == null) act.add(spot) }
        .drawBehind {
            drawRoundRect(g.textTertiary.copy(alpha = FREE_ALPHA), cornerRadius = CornerRadius(Radii.Card.toPx()), style = Stroke(1.dp.toPx()))
        }, contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Add, null, tint = g.textTertiary, modifier = Modifier.size(22.dp))
    }
}

/** One focus stop that A (on its release) or a tap picks: a free cell, a choice of the Add list drawn at its real size
 *  ([touch] false: the tap is a layer's drawn over what it holds). */
@Composable
private fun Modifier.pickable(req: FocusRequester?, spoken: String, touch: Boolean = true, onPick: () -> Unit): Modifier {
    val gate = remember { ReleaseGate() }
    val pick by rememberUpdatedState(onPick)
    val shape = RoundedCornerShape(Radii.Card)
    return this
        .then(if (req != null) Modifier.reportingFocusRequester(req) else Modifier)
        .focusIndicator(shape)
        .onFocusChanged { if (!it.isFocused) gate.armed = false }
        .onKeyEvent { gate.onKey(it) { pick() } }
        .semantics { contentDescription = app.wayfinder.ui.tr(spoken); onClick { pick(); true } }
        // 1.5.1 (GitHub #153): focusable, not a bare focus target: it keeps its lazy row while focused. The bottom screen's
        // Add page dropped the row the D-pad moved to (built only for the focus search), the focus went with it, the list
        // never scrolled and the next press landed on the panel behind the page
        .focusable()
        .then(if (touch) Modifier.pointerInput(Unit) { detectTapGestures { pick() } } else Modifier)
}

/** Arrange's sheets: the Add list, a widget's options, the Top row options, New page and Page options (1.5.1, custom
 *  pages). [sideArea] = the top screen's side area. */
@Composable
internal fun ArrangeSheets(ui: PanelUi, layout: PanelLayout, page: Int, blocked: Set<Int>, sideArea: Boolean, close: () -> Unit,
                           stats: PanelStats, onAdded: () -> Unit, draw: @Composable (PanelCell) -> Unit) {
    val spot = ui.addAt
    val options = ui.options
    // final review: the bottom screen's Add page draws its shortcuts from ONE tile map (each built its own whole map)
    val tiles = rememberPanelTiles(close, need = spot != null && !sideArea)
    CompositionLocalProvider(LocalPageTiles provides tiles) {
        when {
            spot != null -> AddList(ui, layout, page, spot, blocked, sideArea, onAdded, draw)
            // b3x: under Details' "What it shows…" sheet the options wait (not drawn: that sheet's B is the only one)
            options != null -> if (!ui.choose) OptionsSheet(ui, layout, page, options, sideArea, onAdded)
            ui.topRow -> TopRowSheet(ui, sideArea)
            // 1.5.1 (custom pages): the page row's two sheets (PanelPageSheets.kt)
            ui.newPage -> NewPageSheet(ui, layout, sideArea)
            ui.pageMenu != null -> PageOptionsSheet(ui, layout, ui.pageMenu!!, sideArea,
                typing = PageSheetRules.typing(QuickPanelWindow.takes, QuickPanelWindow.typePlace))
        }
    }
    @Suppress("UNUSED_EXPRESSION") stats
}

/**
 * A sheet of Arrange: in the top screen's side area (beside the panel), or on the bottom screen over the half away from its
 * widget ([atTop]) or a full page ([full], the Add list). B or a touch beside it closes it; the D-pad stays in it.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ArrangeSheetFrame(side: Boolean, atTop: Boolean, full: Boolean, onDismiss: () -> Unit, first: FocusRequester?,
                              dim: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val g = LocalGlass.current
    // 1.5.1 (panel polish round 3, item 2): [dim] (the page sheets only) = the panel's modal dim under the page row, so the
    // sheet stands off the widgets behind it and the row stays bright (a rename shows on it live). Not beside the panel (the
    // top screen's side area) and not for Options or the top row (they preview what they change). Revert: drop the two
    // `dim = true` call sites (PanelPageSheets.kt)
    val dimTop = if (dim && !side) PanelSheetDim.topDp else null
    val shape = RoundedCornerShape(Radii.Modal)
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(Unit) { first?.requestAfterLayout() }
    // 1.5.1 (GitHub #153): open in the window's [ModalFocus], by its group (its first may be a lazy row gone by then): the
    // focus falling out of the window while it shows comes back into the sheet, not to the panel behind it
    val enter = remember { FocusRequester() }
    app.wayfinder.ui.OpenModal(enter)
    app.wayfinder.ui.BackLayer(onBack = { dismiss() }) {
        Box(Modifier.fillMaxSize()
            .then(if (dimTop == null) Modifier else Modifier.drawBehind {
                val top = dimTop.dp.toPx()
                if (size.height > top) drawRect(g.modalDim, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(size.width, size.height - top))
            })
            .pointerInput(Unit) { detectTapGestures { dismiss() } },
            contentAlignment = when { side -> Alignment.Center; full -> Alignment.TopCenter; atTop -> Alignment.TopCenter; else -> Alignment.BottomCenter }) {
            Column(Modifier
                .then(if (full || side) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                .padding(if (side) 12.dp else 8.dp)
                .pointerInput(Unit) { detectTapGestures { } }                      // a tap on the sheet isn't "beside it"
                .focusRequester(enter)                                              // 1.5.1 (GitHub #153): [OpenModal]
                .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()  // the panel behind is out of reach
                .modalSurface(g, shape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

/** 1.5.1 (panel polish round 3, item 2): where a page sheet's dim starts (dp from the panel's top): under the padding, the
 *  page row and half the gap under it. Pure. */
internal object PanelSheetDim {
    val topDp: Float get() = (PanelGeometry.PAD_V + PanelDims.PAGE_ROW_DP + PanelDims.GAP_DP / 2).toFloat()
}

/** A widget's icon for the Add list's rows and (phase B) its title row (shortcuts have their catalog's). 1.5.1: one icon per widget
 *  (Frame rate had Details' and This app's settings had Controllers'; AddIconsTest). */
internal fun widgetIcon(name: String): ImageVector = when (name) {
    "details" -> Icons.Rounded.Insights
    "perf" -> Icons.Rounded.Speed
    "battery" -> Icons.Rounded.BatteryStd
    "temps" -> Icons.Rounded.Thermostat
    "fps" -> Icons.AutoMirrored.Rounded.ShowChart
    "now" -> Icons.Rounded.AppSettingsAlt
    "screens" -> Icons.Rounded.ViewAgenda
    "brightness" -> Icons.Rounded.LightMode       // 1.5.1 (panel polish B2): a sun (still unique in the Add list)
    "volume" -> Icons.Rounded.VolumeUp
    "levels" -> Icons.Rounded.Tune
    "media" -> Icons.Rounded.MusicNote
    "sound" -> Icons.Rounded.GraphicEq
    "pads" -> Icons.Rounded.SportsEsports
    "pairs" -> Icons.Rounded.Dashboard
    "session" -> Icons.Rounded.Timer
    "storage" -> Icons.Rounded.SdStorage
    else -> Icons.Rounded.Apps
}

/** The "A shortcut that opens…" kinds: OpenPicker's (ControlsScreen.kt) and their names. */
private val OPEN_KINDS = listOf("app" to PanelWords.AN_APP, "pair" to PanelWords.A_PAIR, "page" to PanelWords.A_PAGE)

/** One section of the Add list: its title and its choices (placed where they would go). */
private class AddSection(val title: String, val cells: List<PanelCell>)

/** The Add list's sections: Widgets, then the shortcuts by group in the catalog's order. */
internal fun addSections(choices: List<PanelCell>): List<Pair<String, List<PanelCell>>> {
    val widgets = choices.filterNot { it.isShortcut }
    val groups = PanelShortcuts.Group.values().filter { it != PanelShortcuts.Group.OPEN }.map { gr ->
        PanelWords.shortcuts(gr) to choices.filter { it.isShortcut && PanelShortcuts.CATALOG[it.name]?.group == gr }
    }
    return (listOf(PanelWords.WIDGETS to widgets) + groups).filter { it.second.isNotEmpty() }
}

/**
 * Add: only what fits on this free spot, each widget once at the size it would take. On the top screen a list
 * beside the panel, the focused choice drawn live at its real size in the hole; on the bottom screen a full page, each
 * choice drawn live at its real size. A or a tap places it (saved), the list closes, the focus is on the new one.
 */
@Composable
private fun AddList(ui: PanelUi, layout: PanelLayout, page: Int, spot: Spot, blocked: Set<Int>, sideArea: Boolean,
                    onAdded: () -> Unit, draw: @Composable (PanelCell) -> Unit) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    var picking by remember { mutableStateOf<String?>(null) }
    val choices = remember(layout, page, spot) {
        PanelGridRules.addable(layout, page, spot.col, spot.row, PanelShortcuts.CATALOG.keys.filter { PanelShortcuts.offered(ctx, it) })
    }
    val sections = remember(choices) { addSections(choices).map { AddSection(it.first, it.second) } }
    fun dismiss() { ui.addAt = null; ui.preview = null; ui.focusTo = spot.key }
    fun place(cell: PanelCell) {
        val l = PanelPages.layout
        val p = l.pages.getOrNull(page) ?: return
        val next = PanelGridRules.add(p, cell, PanelGridRules.blocked(l))
        if (next == null) { panelPill(PanelWords.NO_ROOM); return }
        PanelPages.set(ctx, PanelGridRules.withPage(l, page, next))
        ui.addAt = null; ui.preview = null; ui.focusTo = cell.id
        onAdded()
    }
    val kind = picking
    ArrangeSheetFrame(side = sideArea, atTop = false, full = true, onDismiss = { if (picking != null) picking = null else dismiss() },
        first = if (kind == null) first else null) {
        if (kind != null) {
            // today's "Open…" picker, reused as is
            Box(Modifier.fillMaxWidth().weight(1f)) {
                OpenPicker(kind, onCancel = { picking = null }) { id ->
                    picking = null
                    if (!PanelPages.onPanel(PanelCell.SHORTCUT + id)) place(PanelCell.shortcut(id, spot.col, spot.row))
                    else dismiss()
                }
            }
            return@ArrangeSheetFrame
        }
        // b3z (O-Y6): the controller's way out named beside the title (the bottom screen's full page covers the key line)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PanelWords.ADD_HERE, Modifier.weight(1f), color = g.textPrimary, style = MaterialTheme.typography.titleMedium)
            PanelWords.addKeys(app.wayfinder.ui.InputMode.lastWasTouch)?.let {
                app.wayfinder.ui.GlyphText(it, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        // final review: a lazy list, so only the rows on screen are built (the bottom screen's every choice is live)
        val items = remember(sections, sideArea) { AddItems.of(sections.map { s -> s.title to s.cells.map { it.size.w } }, sideArea) }
        val firstAt = items.indexOfFirst { it.focusable }
        // 1.5.1 (phase B): the live previews share one text measurer (one per sheet, never per row or per cell)
        app.wayfinder.ui.PanelMeasurerProvider {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (choices.isEmpty()) item(key = "nothing") {
                Text(PanelWords.NOTHING_FITS, color = g.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            itemsIndexed(items, key = { _, it -> it.key }) { i, it ->
                val req = if (i == firstAt) first else null
                val cellsOf = sections.getOrNull(it.section)?.cells.orEmpty()
                when (it.kind) {
                    AddItems.Kind.TITLE -> Text(sections[it.section].title, color = g.textSecondary,
                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    AddItems.Kind.ROW -> cellsOf.getOrNull(it.at.first())?.let { c ->
                        AddRow(ctx, c, req, onFocus = { ui.preview = c }) { place(c) }
                    }
                    AddItems.Kind.REAL -> AddRealRow(it.at.mapNotNull { k -> cellsOf.getOrNull(k) }, req, draw) { c -> place(c) }
                    AddItems.Kind.OPENS -> Text(PanelWords.OPENS, color = g.textSecondary, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 6.dp))
                    AddItems.Kind.OPEN -> OPEN_KINDS.getOrNull(it.at.first())?.let { (k, name) ->
                        FocusableGlass(onClick = { picking = k }, modifier = Modifier.fillMaxWidth(), radius = Radii.Control, focusRequester = req) {
                            Text(name, color = g.textPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                        }
                    }
                }
            }
        }
        }
    }
}

/** The Add list's rows (pure, ArrangeTouchTest): per section its title, then a row per choice (the top screen's list) or a
 *  row of real-size choices ([AddFlow.rows], the bottom screen's page), then "A shortcut that opens…" and its kinds. */
internal object AddItems {
    enum class Kind { TITLE, ROW, REAL, OPENS, OPEN }
    /** [section] = the section's index ([at] = its choices' indexes there; for [Kind.OPEN] the kind's index). */
    data class Item(val kind: Kind, val section: Int, val at: List<Int>) {
        val focusable: Boolean get() = kind == Kind.ROW || kind == Kind.REAL || kind == Kind.OPEN
        val key: String get() = "${kind.name}:$section:${at.joinToString(",")}"
    }

    /** [sections] = each section's title and its choices' widths (cells). */
    fun of(sections: List<Pair<String, List<Int>>>, list: Boolean): List<Item> {
        val out = ArrayList<Item>()
        sections.forEachIndexed { s, (_, widths) ->
            out += Item(Kind.TITLE, s, emptyList())
            if (list) widths.indices.forEach { out += Item(Kind.ROW, s, listOf(it)) }
            else AddFlow.rows(widths).forEach { out += Item(Kind.REAL, s, it) }
        }
        out += Item(Kind.OPENS, -1, emptyList())
        OPEN_KINDS.indices.forEach { out += Item(Kind.OPEN, -1, listOf(it)) }
        return out
    }
}

/** A row of the top screen's Add list: its icon, its title, its line (2 lines at most; TalkBack reads it all). */
@Composable
private fun AddRow(ctx: android.content.Context, cell: PanelCell, req: FocusRequester?, onFocus: () -> Unit, onPick: () -> Unit) {
    val g = LocalGlass.current
    val info = if (cell.isShortcut) PanelShortcuts.info(ctx, cell.name) else null
    val spec = if (cell.isShortcut) null else WidgetCatalog.ALL[cell.kind]
    val why = if (cell.isShortcut) PanelShortcuts.blocked(cell.name) else null
    val title = info?.name ?: spec?.title ?: cell.name
    val line = why ?: info?.what ?: spec?.line ?: ""
    FocusableGlass(onClick = onPick, modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() }
        .semantics { contentDescription = app.wayfinder.ui.tr(title) + ". " + app.wayfinder.ui.tr(line) },
        radius = Radii.Control, focusRequester = req) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).alpha(if (why != null) NOTICE_DIM else 1f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (info != null) TileIcon(info.icon, info.pkg, g.textSecondary, 22.dp)
            else Icon(widgetIcon(cell.kind), null, tint = g.textSecondary, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = g.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (line.isNotEmpty()) Text(line, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private const val NOTICE_DIM = 0.55f

/** One row of the bottom screen's Add page: each choice live at its real size (cells of the panel's size, 4 columns), its
 *  title under. The choice is drawn under a touch layer that takes A and every touch (final review: the pick sat on the
 *  parent, so the widget under the finger acted: a tap on Sleep put the Thor to sleep, a drag on Brightness changed it). */
@Composable
private fun AddRealRow(cells: List<PanelCell>, first: FocusRequester?, draw: @Composable (PanelCell) -> Unit, onPick: (PanelCell) -> Unit) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = PanelDims.GAP_DP.dp
        val cellW = (maxWidth - gap * (PanelGridRules.COLS - 1)) / PanelGridRules.COLS
        val cellH = PanelGeometry.cellHeightDp(PANEL_HEIGHT_DP.toFloat()).dp
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            cells.forEachIndexed { i, c ->
                val w: Dp = cellW * c.size.w + gap * (c.size.w - 1)
                val h: Dp = cellH * c.size.h + gap * (c.size.h - 1)
                val title = remember(c.id) { cellTitle(ctx, c) }
                val pick by rememberUpdatedState { onPick(c) }
                Column(Modifier.width(w), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // the focus stop holds the choice (its own controls stay out of reach); the touch is the layer's on top
                    Box(Modifier.width(w).height(h).pickable(if (i == 0) first else null, title, touch = false) { pick() }) {
                        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                            CompositionLocalProvider(LocalCellSize provides c.size, LocalArranging provides true) { draw(c) }
                        }
                        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { pick() } })
                    }
                    Text(title, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The bottom screen's height (dp) the Add page's cells are sized for: the Thor's bottom screen. */
private const val PANEL_HEIGHT_DP = 468

/** The Add page's rows: choices in order, as many as fit a row of 4 cells (pure, ArrangeTouchTest). */
internal object AddFlow {
    fun rows(widths: List<Int>): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var row = ArrayList<Int>(); var used = 0
        widths.forEachIndexed { i, w ->
            if (used + w > PanelGridRules.COLS && row.isNotEmpty()) { out += row; row = ArrayList(); used = 0 }
            row += i; used += w
        }
        if (row.isNotEmpty()) out += row
        return out
    }
}

/**
 * A widget's options: its title and line, Size (the sizes that don't fit this page dimmed), Details' look, readouts
 * and On every page, Remove. On the top screen beside the panel; on the bottom screen at the half away from the widget.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsSheet(ui: PanelUi, layout: PanelLayout, page: Int, id: String, sideArea: Boolean, onRemoved: () -> Unit) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    val found = layout.find(id)
    if (found == null) { LaunchedEffect(Unit) { ui.options = null }; return }
    val (where, cell) = found
    val pinned = where < 0
    val spec = if (cell.isShortcut) null else WidgetCatalog.ALL[cell.kind]
    val info = if (cell.isShortcut) PanelShortcuts.info(ctx, cell.name) else null
    fun dismiss() { ui.options = null; ui.backToOptions = false; ui.focusTo = id }
    // b3x: back from "What it shows…": the focus on that button again
    val back = ui.backToOptions
    val atTop = PanelPlaceRules.sheetAtTop(cell.row.toFloat(), (cell.row + cell.size.h).toFloat(), PanelGridRules.ROWS.toFloat())
    ArrangeSheetFrame(side = sideArea, atTop = atTop, full = false, onDismiss = { dismiss() }, first = first) {
        Text(info?.name ?: spec?.title ?: (if (cell.isShortcut) cell.name else PanelWords.NOT_IN_VERSION), color = g.textPrimary,
            style = MaterialTheme.typography.titleMedium)
        (info?.what ?: spec?.line)?.let { Text(it, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
        val sizes = WidgetCatalog.sizes(id)
        var firstUsed = false
        if (sizes.size > 1 && !pinned) {
            val p = layout.pages.getOrNull(page)
            val fit = p?.let { PanelGridRules.sizesThatFit(it, id, sizes, PanelGridRules.blocked(layout)) }.orEmpty()
            Text(PanelWords.SIZE, color = g.textSecondary, style = MaterialTheme.typography.labelLarge)
            // final review: the sizes wrap (Details' five didn't fit the top screen's side area in one row)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in sizes) {
                    val req = if (!back && !firstUsed && s == cell.size) first.also { firstUsed = true } else null
                    GlassButton(PanelWords.sizeName(s), {
                        val pg = PanelPages.layout.pages.getOrNull(page) ?: return@GlassButton
                        val next = PanelGridRules.resize(pg, id, s, PanelGridRules.blocked(PanelPages.layout))
                        if (next == null) panelPill(PanelWords.NO_ROOM_SIZE)
                        else PanelPages.set(ctx, PanelGridRules.withPage(PanelPages.layout, page, next))
                    }, kind = if (s == cell.size) ButtonKind.PRIMARY else ButtonKind.QUIET, size = ButtonSize.COMPACT,
                        focusRequester = req, enabled = s == cell.size || s in fit,
                        onDisabledClick = { panelPill(PanelWords.NO_ROOM_SIZE) })
                }
            }
            if (sizes.any { it != cell.size && it !in fit }) Text(PanelWords.NO_ROOM_SIZE, color = g.textTertiary, style = MaterialTheme.typography.labelSmall)
        }
        if (cell.id == PanelGridRules.DETAILS) {
            if (cell.size == CellSize.S4x1) {
                Text(PanelWords.LOOK, color = g.textSecondary, style = MaterialTheme.typography.labelLarge)
                val look = PanelPages.detailsLook()
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassButton(PanelWords.BIG, { PanelPages.setDetailsLook(ctx, CardSize.LARGE) },
                        kind = if (look == CardSize.LARGE) ButtonKind.PRIMARY else ButtonKind.QUIET, size = ButtonSize.COMPACT)
                    GlassButton(PanelWords.ONE_LINE, { PanelPages.setDetailsLook(ctx, CardSize.SMALL) },
                        kind = if (look == CardSize.SMALL) ButtonKind.PRIMARY else ButtonKind.QUIET, size = ButtonSize.COMPACT)
                }
            }
            GlassButton(PanelWords.WHAT_IT_SHOWS, { ui.choose = true }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT,
                focusRequester = if (!firstUsed) first.also { firstUsed = true } else null)
            GlassSwitchRow(PanelWords.EVERY_PAGE, pinned, { on ->
                val pageIdx = if (pinned) page else where
                val next = PanelGridRules.pin(PanelPages.layout, pageIdx, on)
                if (next == null) panelPill(if (on) PanelWords.NO_ROOM_EVERY else PanelWords.NO_ROOM)
                else PanelPages.set(ctx, next)
            }, explanation = if (pinned) PanelWords.EVERY_ON else PanelWords.EVERY_OFF, compact = true)
        }
        GlassButton(PanelWords.REMOVE, {
            val l = PanelPages.layout
            val at = l.find(id)?.second
            PanelPages.set(ctx, PanelGridRules.remove(l, id))
            ui.options = null; ui.focusTo = at?.let { Spot(it.col, it.row).key }; onRemoved()
        }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT, focusRequester = if (!firstUsed) first else null)
    }
}

/** The Top row options: the clock, and up to [PanelDims.MAX_ROW_NUMBERS] numbers at the top. */
@Composable
private fun TopRowSheet(ui: PanelUi, sideArea: Boolean) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    ArrangeSheetFrame(side = sideArea, atTop = false, full = false, onDismiss = { ui.topRow = false; ui.focusTo = FOCUS_HEADER }, first = first) {
        Text(PanelWords.TOP_ROW, color = g.textPrimary, style = MaterialTheme.typography.titleMedium)
        val clock = PanelPages.rowClock
        GlassSwitchRow(PanelWords.CLOCK, clock, { PanelPages.setRowClock(ctx, it) },
            explanation = if (clock) PanelWords.CLOCK_ON else PanelWords.CLOCK_OFF, compact = true, focusRequester = first)
        Text(PanelWords.NUMBERS, color = g.textSecondary, style = MaterialTheme.typography.labelLarge)
        Column(Modifier.heightIn(max = TOP_ROW_LIST_DP.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val ids = PanelPages.rowNumbers
            for ((id, name) in DetailsItems.NAMES) {
                val on = id in ids
                val full = !on && !TopRowRules.canAdd(ids)
                Box(Modifier.alpha(if (full) NOTICE_DIM else 1f)) {
                    GlassSwitchRow(name, on, { want ->
                        when {
                            !want -> PanelPages.setRowNumbers(ctx, ids - id)
                            TopRowRules.canAdd(ids) -> PanelPages.setRowNumbers(ctx, ids + id)
                            else -> panelPill(PanelWords.TWO_AT_MOST)
                        }
                    }, explanation = if (full) PanelWords.TWO_AT_MOST else DetailsItems.LINES[id], compact = true)
                }
            }
        }
    }
}

/** How tall the Top row options' readout list can be before it scrolls (dp). */
private const val TOP_ROW_LIST_DP = 260

/** The numbers at the top (pure). */
internal object TopRowRules {
    fun canAdd(ids: List<String>): Boolean = ids.size < PanelDims.MAX_ROW_NUMBERS
}

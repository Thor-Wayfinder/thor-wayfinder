package app.wayfinder

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import app.wayfinder.ui.Icon
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.requestAfterLayout
import app.wayfinder.ui.glassSurface
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.Radii
import app.wayfinder.ui.focusIndicator
import app.wayfinder.ui.modalSurface
import kotlin.math.roundToInt

/** Build 18 (E2, pF12): where the host's header ends, in window px (null: not known) — the floating description card never
 *  covers it. The panel's edit mode gives its header row; elsewhere (the Hub's page) [HEADER_DEFAULT] from the window's top. */
internal val LocalHeaderBottom = androidx.compose.runtime.compositionLocalOf<() -> Int?> { { null } }
private val HEADER_DEFAULT = 140.dp

/**
 * The quick panel's shortcuts, arranged like a home screen: the chosen tiles in a grid
 * (long-press and drag one anywhere — the others make room; "−" removes), then
 * everything else to add ("+"). Controller: A picks a tile up, the D-pad moves it, A (or
 * B) puts it down, Y removes it. Used in the panel's own edit mode and in the Hub.
 */
@Composable
fun ShortcutGridEditor(columns: Int = 4, cellHeight: Dp = 72.dp) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    var chosen by remember { mutableStateOf(PanelShortcuts.chosen(ctx)) }
    fun save(l: List<String>) { chosen = l; PanelShortcuts.save(ctx, l) }
    var selected by remember { mutableStateOf<String?>(null) }   // tapped / focused: its description shows
    // 1.4 (Reddit): picking what a new "Open…" tile opens — the combos' picker, in place of the grid
    var picking by remember { mutableStateOf<String?>(null) }
    val pickButtons = remember { HashMap<String, androidx.compose.ui.focus.FocusRequester>() }
    var pickedFrom by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(picking) {
        val from = pickedFrom
        if (picking == null && from != null) { pickButtons[from]?.requestAfterLayout(); pickedFrom = null }
    }
    picking?.let { kind ->
        // dev build 16 (WP7): a layer — B closes the picker (inside the panel's edit mode: the picker first)
        app.wayfinder.ui.BackLayer(onBack = { picking = null }) {
        Box(Modifier.fillMaxWidth().height(if (kind == "app") 520.dp else 420.dp)) {
            OpenPicker(kind, onCancel = { picking = null }) { arg -> picking = null; if (arg !in chosen) save(chosen + arg) }
        }
        }
        return
    }
    // where each tile is on screen (window y of its centre) — read while placing the card
    val tileY = remember { HashMap<String, Float>() }
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    val headerEnd = LocalHeaderBottom.current
    val headerDefault = with(LocalDensity.current) { HEADER_DEFAULT.roundToPx() }
    val halfCell = with(LocalDensity.current) { cellHeight.toPx() / 2f }
    // 1.3: the description only floats while its tile is on screen, and the controller leaving the
    // tiles clears it — it stayed over the settings rows above (AYN tap / hold) otherwise
    val screenH = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx() }
    var selOnScreen by remember { mutableStateOf(true) }
    var hadFocus by remember { mutableStateOf(false) }
    val pick: (String) -> Unit = { selected = it; selOnScreen = true }
    val place: (String, Float) -> Unit = { id, y -> tileY[id] = y; if (id == selected) selOnScreen = y in 0f..screenH }
    Column(Modifier.onFocusChanged { if (hadFocus && !it.hasFocus) selected = null; hadFocus = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The description floats over the page — at the top of the list it was off-screen as
        // soon as you'd scrolled down to a tile. It goes to the edge AWAY from the selected tile
        // and is solid: at the bottom, see-through, it covered the very tile the controller was
        // on and its text ran into the tiles behind (review 2026-09-25).
        // the hint stays in the page (taking it away made the grid jump up under the finger). Build 18 (E2, pF12 / pF13): one
        // line — the keys while a controller drives (A7 badges, the hand's), the touch gestures after a touch; the card that
        // floats over the page says the rest
        ArrangeLegend()
        if (selected != null && selOnScreen) androidx.compose.ui.window.Popup(
            popupPositionProvider = object : androidx.compose.ui.window.PopupPositionProvider {
                override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                                               layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                                               popupContentSize: androidx.compose.ui.unit.IntSize): IntOffset {
                    val y = tileY[selected] ?: 0f
                    // build 18 (E2, pF12): never over the header (it covered Done, × and the page's Back): just above the tile
                    // when it fits below the header, else at the bottom — whichever leaves the tile uncovered
                    val headerY = (headerEnd() ?: headerDefault) + margin
                    val aboveY = (y - halfCell - margin - popupContentSize.height).toInt()
                    val belowY = windowSize.height - popupContentSize.height - margin
                    val aboveFits = aboveY >= headerY
                    val belowFits = belowY >= y + halfCell + margin
                    val low = y > windowSize.height / 2f
                    val at = when {
                        low && aboveFits -> aboveY
                        belowFits -> belowY
                        aboveFits -> aboveY
                        else -> maxOf(headerY, if (low) aboveY else belowY)
                    }
                    return IntOffset((windowSize.width - popupContentSize.width) / 2, at)
                }
            },
            properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
            // dev build 17 (WP8): the one popup surface
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                .modalSurface(g, RoundedCornerShape(Radii.Modal))) {
                DescriptionCard(selected, inPanel = selected in chosen,
                    add = { id -> save(chosen + id) }, remove = { id -> save(chosen - id) })
            }
        }
        Text("In the panel (${chosen.size})", color = g.textSecondary, style = MaterialTheme.typography.bodyMedium)   // build 18 (E2, pF13)
        ChosenGrid(chosen, columns, cellHeight, reorder = { save(it) }, remove = { save(chosen - it) }, select = pick,
            placed = place)
        if (chosen.isEmpty()) Text("Empty: add some below.", color = g.textTertiary, style = MaterialTheme.typography.bodyMedium)
        for (group in PanelShortcuts.Group.values()) {
            val rest = PanelShortcuts.CATALOG.filter { it.value.group == group && it.key !in chosen && PanelShortcuts.offered(ctx, it.key) }.keys.toList()
            if (rest.isEmpty()) continue
            Text("Add: ${group.title}", color = g.textPrimary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
            AvailableGrid(rest, columns, cellHeight, add = { save(chosen + it) }, select = pick,
                placed = place)
        }
        Text("Add: a tile that opens…", color = g.textPrimary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((kind, label) in listOf("app" to "An app", "pair" to "An app pair", "page" to "A Wayfinder page"))
                GlassButton("+ $label", { pickedFrom = kind; picking = kind }, kind = ButtonKind.PRIMARY,
                    focusRequester = pickButtons.getOrPut(kind) { androidx.compose.ui.focus.FocusRequester() })
        }
        // build 18 (E2, pF10): two presses — one wiped the user's own set
        app.wayfinder.ui.ConfirmButton("Back to the default set", "Press again to reset the shortcuts", { save(PanelShortcuts.DEFAULT) })
    }
}

/** Build 18 (E2, pF13): Arrange's help in one line — the controller's keys as badges, or after a touch the gestures. Review:
 *  B "drop" (it was "cancel"): every move is saved as it happens, B only puts the lifted tile down where it is now. */
@Composable
private fun ArrangeLegend() {
    val g = LocalGlass.current
    val text = if (app.wayfinder.ui.InputMode.lastWasTouch) "Hold and drag to move · − removes · + adds"
        else "${Say.keyMenu(ThorButton.A)} lift / drop · ◀▶▲▼ move · ${Say.keyMenu(ThorButton.Y)} remove · ${Say.keyMenu(ThorButton.B)} drop"
    app.wayfinder.ui.GlyphText(text, color = g.textTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

/** 1.5-beta3 (PNL-198): where a D-pad press takes a lifted tile in the panel's shortcut grid. */
internal object LiftedMove {
    enum class Dir { LEFT, RIGHT, UP, DOWN }

    /** The tile at [here] of [size] in [columns] moved one step [dir]: its new index, [here] at a side edge (nothing to do),
     *  or null: Up from the top row or Down from the last row leaves the grid, and the tile is put down where it is (it
     *  stayed lifted under the focus that left, and the next Down moved it). Down into a short last row: its last place. */
    fun target(here: Int, size: Int, columns: Int, dir: Dir): Int? {
        val cols = columns.coerceAtLeast(1)
        val lastRow = (size - 1).coerceAtLeast(0) / cols
        return when (dir) {
            Dir.LEFT -> (here - 1).coerceAtLeast(0)
            Dir.RIGHT -> (here + 1).coerceAtMost(size - 1)
            Dir.UP -> (here - cols).takeIf { it >= 0 }
            Dir.DOWN -> if (here / cols >= lastRow) null else (here + cols).coerceAtMost(size - 1)
        }
    }
}

/** A tile's icon — an app tile shows the app's own (1.4). */
@Composable
internal fun TileIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, pkg: String?, tint: androidx.compose.ui.graphics.Color, size: Dp) {
    val bmp = rememberAppIcon(pkg)
    TileIcon(icon, bmp, tint, size)
}

/** [TileIcon] from an app icon the caller already holds ([rememberAppIcon]); null: [icon]. 1.5.1 (album art, review finding
 *  6): the Media card's cover loads its app's icon once for both of its looks. */
@Composable
internal fun TileIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, bmp: androidx.compose.ui.graphics.ImageBitmap?,
                      tint: androidx.compose.ui.graphics.Color, size: Dp) {
    if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.size(size))
    else Icon(icon, null, tint = tint, modifier = Modifier.size(size))
}

/** An app's icon at 96 x 96 px, made once per package ([pkg] null or not installed: null). 1.5.1 (album art): out of
 *  [TileIcon], so the Media card's cover badge reuses it. */
@Composable
internal fun rememberAppIcon(pkg: String?): androidx.compose.ui.graphics.ImageBitmap? {
    val ctx = LocalContext.current
    return remember(pkg) {
        pkg?.let { p -> runCatching { ctx.packageManager.getApplicationIcon(p).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
}

/** What the selected tile does, with the matching Add / Remove — so touch users can read it too. */
@Composable
private fun DescriptionCard(id: String?, inPanel: Boolean, add: (String) -> Unit, remove: (String) -> Unit) {
    val g = LocalGlass.current
    val info = id?.let { PanelShortcuts.info(LocalContext.current, it) }
    app.wayfinder.ui.GlassPanel(Modifier.fillMaxWidth(), radius = Radii.Card) {
        Row(Modifier.fillMaxWidth().height(86.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (info == null) return@Row   // build 18 (E2, pF12): the static help is Arrange's one-line legend now
            TileIcon(info.icon, info.pkg, g.accent, 30.dp)
            Column(Modifier.weight(1f)) {
                Text(info.name + "  ·  " + info.group.title, color = g.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                app.wayfinder.ui.GlyphText(info.what + if (inPanel) "  ${Say.menu(ThorButton.A)} picks it up to move it (D-pad, then ${Say.menu(ThorButton.A)})." else "",
                    color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            }
            // Touch: this button. Controller: the button named on it, pressed on the tile — the card
            // can't take focus (it would pull the controller off the tiles), so it says which one.
            GlassButton(if (inPanel) "Remove  ·  ${Say.menu(ThorButton.Y)}" else "Add  ·  ${Say.menu(ThorButton.A)}", { if (inPanel) remove(id) else add(id) },
                kind = if (inPanel) ButtonKind.QUIET else ButtonKind.PRIMARY, size = ButtonSize.COMPACT)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ChosenGrid(
    ids: List<String>, columns: Int, cellHeight: Dp,
    reorder: (List<String>) -> Unit, remove: (String) -> Unit, select: (String) -> Unit,
    placed: (String, Float) -> Unit,
) {
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.roundToPx() }
    val cellH = with(density) { cellHeight.roundToPx() }
    var width by remember { mutableIntStateOf(0) }
    val cellW = if (width == 0) 0 else (width - gap * (columns - 1)) / columns
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var moving by remember { mutableStateOf<String?>(null) }   // picked up with the controller
    // Y removes the focused tile: focus goes to its neighbour (it vanished with the tile — the
    // controller was left with nothing selected, review 2026-09-25)
    val requesters = remember { HashMap<String, androidx.compose.ui.focus.FocusRequester>() }
    var focusNext by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(focusNext) {
        val n = focusNext ?: return@LaunchedEffect
        requesters[n]?.requestAfterLayout(); focusNext = null
    }
    val latestIds by rememberUpdatedState(ids)
    val latestReorder by rememberUpdatedState(reorder)
    // build 18 (E2, pF09): B with a tile lifted puts it down in place — a layer deeper than the panel's edit mode (whose own
    // layer took B first and left edit mode, the focus lost off screen); the tile's own B branch is gone
    app.wayfinder.ui.BackLayer(enabled = moving != null, onBack = { moving = null })
    fun slot(i: Int) = IntOffset((i % columns) * (cellW + gap), (i / columns) * (cellH + gap))
    fun move(id: String, to: Int) {
        val cur = latestIds.indexOf(id)
        val t = to.coerceIn(0, latestIds.size - 1)
        if (cur >= 0 && t != cur) latestReorder(latestIds.toMutableList().apply { add(t, removeAt(cur)) })
    }
    fun dragTo(id: String) {
        // The slot under the dragged tile's centre.
        val cx = dragPos.x + cellW / 2f; val cy = dragPos.y + cellH / 2f
        val col = (cx / (cellW + gap)).toInt().coerceIn(0, columns - 1)
        val row = (cy / (cellH + gap)).toInt().coerceAtLeast(0)
        move(id, row * columns + col)
    }
    val rows = ((ids.size + columns - 1) / columns).coerceAtLeast(1)
    val height = with(density) { (rows * (cellH + gap) - gap).toDp() }
    // build 18 (E2, pF26): Down into the grid lands on its first tile (the tiles are placed by offset: the search picked the
    // third); from below, the nearest one as before
    val firstId = ids.firstOrNull()
    Box(Modifier.fillMaxWidth().height(height).onSizeChanged { width = it.width }
        // a lifted tile is put down when the focus leaves the grid (a touch elsewhere): B then means what it says there
        .onFocusChanged { if (!it.hasFocus) moving = null }
        .focusProperties {
            enter = { dir -> if (dir == androidx.compose.ui.focus.FocusDirection.Down) firstId?.let { requesters[it] } ?: androidx.compose.ui.focus.FocusRequester.Default
                else androidx.compose.ui.focus.FocusRequester.Default }
        }
        .focusGroup()) {
        if (cellW == 0) return@Box
        ids.forEachIndexed { i, id ->
            key(id) {
                val dragged = dragId == id
                val pos by animateIntOffsetAsState(slot(i), spring(dampingRatio = 0.8f, stiffness = 500f), label = "slot")
                val at = if (dragged) IntOffset(dragPos.x.roundToInt(), dragPos.y.roundToInt()) else pos
                val tap = Modifier.pointerInput(id) { detectTapGestures { select(id) } }
                val touch = Modifier.pointerInput(id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragId = id; select(id); dragPos = Offset(pos.x.toFloat(), pos.y.toFloat()) },
                        onDrag = { change, amount -> change.consume(); dragPos += amount; dragTo(id) },
                        onDragEnd = { dragId = null },
                        onDragCancel = { dragId = null },
                    )
                }
                // dev build 16 (WP7): A picks up / puts down on a release whose press came here (both halves taken)
                val gate = remember { app.wayfinder.ui.ReleaseGate() }
                val keys = Modifier.onFocusChanged { if (!it.isFocused) gate.armed = false }.onKeyEvent { e ->
                    val here = latestIds.indexOf(id)
                    when {
                        app.wayfinder.ui.ReleaseGate.isSelect(e) -> gate.onKey(e) { moving = if (moving == id) null else id }
                        e.type == KeyEventType.KeyUp && e.key == Key.ButtonY -> {
                            focusNext = latestIds.getOrNull(here + 1) ?: latestIds.getOrNull(here - 1)
                            moving = null; remove(id); true }
                        moving == id && e.type == KeyEventType.KeyDown -> {
                            val dir = when (e.key) {
                                Key.DirectionLeft -> LiftedMove.Dir.LEFT
                                Key.DirectionRight -> LiftedMove.Dir.RIGHT
                                Key.DirectionUp -> LiftedMove.Dir.UP
                                Key.DirectionDown -> LiftedMove.Dir.DOWN
                                else -> null
                            }
                            if (dir == null) false
                            else when (val to = LiftedMove.target(here, latestIds.size, columns, dir)) {
                                // 1.5-beta3 (PNL-198): out of the grid: put down where it is, the key goes on (the focus leaves)
                                null -> { moving = null; false }
                                else -> { move(id, to); true }
                            }
                        }
                        else -> false
                    }
                }
                val req = requesters.getOrPut(id) { androidx.compose.ui.focus.FocusRequester() }
                EditorCell(id, Modifier.focusRequester(req).offset { at }.width(with(density) { cellW.toDp() }).height(cellHeight)
                    .zIndex(if (dragged || moving == id) 1f else 0f).then(tap).then(touch).then(keys),
                    lifted = dragged || moving == id, badge = "−", onBadge = { remove(id) },
                    onFocus = { f -> if (f) select(id) }, placed = { placed(id, it) })
            }
        }
    }
}

@Composable
private fun AvailableGrid(ids: List<String>, columns: Int, cellHeight: Dp, add: (String) -> Unit, select: (String) -> Unit,
                          placed: (String, Float) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { id ->
                    val gate = remember(id) { app.wayfinder.ui.ReleaseGate() }   // dev build 16 (WP7): a release seen here
                    EditorCell(id, Modifier.weight(1f).height(cellHeight)
                        .onFocusChanged { if (!it.isFocused) gate.armed = false }
                        .onKeyEvent { e -> gate.onKey(e) { add(id) } }
                        .pointerInput(id) { detectTapGestures { select(id) } },
                        lifted = false, badge = "+", onBadge = { add(id) },
                        onFocus = { f -> if (f) select(id) }, dim = true, placed = { placed(id, it) })
                }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** One tile as the panel shows it, plus a corner badge (− / +). */
@Composable
private fun EditorCell(id: String, modifier: Modifier, lifted: Boolean, badge: String, onBadge: () -> Unit,
                       onFocus: (Boolean) -> Unit, dim: Boolean = false, placed: (Float) -> Unit = {}) {
    val g = LocalGlass.current
    val info = PanelShortcuts.info(LocalContext.current, id) ?: return
    var focused by remember { mutableStateOf(false) }
    // 1.5-beta3 H0 review: its own requester, so a help sheet opened on it gives the focus back here (the window's memory)
    val own = remember { androidx.compose.ui.focus.FocusRequester() }
    val mem = app.wayfinder.ui.LocalFocusMemory.current
    // A tile added / removed with the controller: the focus stays in this slot, which now shows
    // ANOTHER tile — no focus change, so say it again (the card kept describing the old tile)
    androidx.compose.runtime.LaunchedEffect(id) { if (focused) onFocus(true) }
    // dev build 17 (WP8): focus = the one look (focusIndicator, its 1.035); a lifted tile keeps its own lift on top (1.08 in
    // all) and its raised frost — no border of its own
    val scale by animateFloatAsState(if (lifted) 1.08f / 1.035f else 1f, spring(dampingRatio = 0.6f), label = "lift")
    val shape = RoundedCornerShape(Radii.Row)
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }
        .onGloballyPositioned { placed(it.positionInWindow().y + it.size.height / 2f) }   // not clipped: off screen = off screen
        .focusIndicator(shape)
        .focusRequester(own)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) mem?.last = own; onFocus(it.isFocused) }
        .focusable()
        .glassSurface(g, shape, raised = focused || lifted)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            TileIcon(info.icon, info.pkg, if (dim) g.textTertiary else g.accent, 20.dp)
            Text(info.name, color = if (dim) g.textSecondary else g.textPrimary, style = MaterialTheme.typography.labelMedium,
                maxLines = 2, textAlign = TextAlign.Center)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).background(if (badge == "+") g.accent else g.textTertiary.copy(alpha = 0.55f), CircleShape)
            .pointerInput(id) { detectTapGestures { onBadge() } }, contentAlignment = Alignment.Center) {
            Text(badge, color = g.onAccent, style = MaterialTheme.typography.labelLarge)
        }
    }
}

package app.wayfinder

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.ReleaseGate
import app.wayfinder.ui.accentFill
import app.wayfinder.ui.focusId
import app.wayfinder.ui.focusIndicator
import app.wayfinder.ui.reportingFocusRequester
import app.wayfinder.ui.requestAfterLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 1.5-beta3 (step P, the owner: "arrange it by drag and drop like a home screen"; the approved mockup page v6 section 7
 * "Arranging"): the quick panel's cards arranged as the REAL panel. Each card is drawn as it looks; the cards not on the panel
 * wait in a tray under a line, drawn as they would look, dimmed.
 *
 * - **Touch:** hold a card (a long press) to lift it, drag it, the others make room; let go to drop it. Dropped under the line
 *   it leaves the panel; a tray card dragged above the line joins it.
 * - **Controller:** A picks up the focused card (a tray card comes onto the panel, at its end), the D-pad moves it (across the
 *   line too), A drops it, B puts it back where it was. Y (or its Size button) cycles its size where it has sizes; Details has
 *   "Choose…" for its readouts.
 * - **TalkBack:** each card's actions: Move up, Move down, Add to the panel / Take off the panel, Next size, Choose the readouts.
 *
 * The same editor in the panel's Arrange and on the Hub's Quick panel page (M6's cards editor became this). Nothing is saved
 * until a card is dropped; the `cards` key keeps its format ([PanelCardRules]).
 */
internal object PanelArrange {
    /** true = this drag-and-drop editor; false = round 8's list (a switch, Up and Down per card: [CardsEditor], kept). */
    const val DRAG = true
}

/**
 * 1.5-beta3 (T-A, PNL-320): the editor's rows, top to bottom, in ONE list: the panel's cards, the line, the tray's cards.
 * They are drawn by one loop with one `key(row)` call, so a card crossing the line is the same keyed group moved, never a
 * new one: a key is told apart by its call site too, and with two loops (the panel's, the tray's) a card that crossed was
 * built again at the other loop and its touch drag was cancelled (a tray card dragged up dropped at the line, nothing
 * saved). Pure (Last2FixesTest).
 */
internal object PanelRows {
    /** The line's row key: never a card's id (card ids have no ':'). */
    const val LINE = "arrange:line"

    /** [order] as the editor draws it ([PanelCardRules.normalize]): the shown cards' ids, [LINE], the hidden ones'. */
    fun of(order: List<Pair<String, Boolean>>): List<String> {
        val n = PanelCardRules.normalize(order)
        return n.filter { it.second }.map { it.first } + LINE + n.filterNot { it.second }.map { it.first }
    }

    /** Row [r] of [rows] (a card's row) is on the panel: above the line. */
    fun shown(rows: List<String>, r: Int): Boolean = r < rows.indexOf(LINE)

    /** Row [r]'s place among the cards (the line not counted): 0 = the first card, on the panel or the tray's first. */
    fun cardIndex(rows: List<String>, r: Int): Int = if (shown(rows, r)) r else r - 1
}

/**
 * [face] draws card [id] as it looks (inert: the editor takes the touch and the controller). [focusId] = the first card's id on
 * a Hub page (Search lands there). [small] = the Hub's small copy (no banner of its own: the page says it).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArrangeCards(face: @Composable (String) -> Unit, focusId: String? = null, banner: Boolean = true) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val gapPx = with(density) { 7.dp.toPx() }
    val scope = rememberCoroutineScope()

    // what is shown: the controller's working order while a card is lifted, the finger's preview while one is dragged
    var working by remember { mutableStateOf<List<Pair<String, Boolean>>?>(null) }
    var lifted by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<List<Pair<String, Boolean>>?>(null) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var choose by remember { mutableStateOf(false) }
    val saved = PanelCardRules.normalize(PanelCards.cards.toList())
    val order = working ?: preview ?: saved
    val latestOrder by rememberUpdatedState(order)

    // where everything is (the editor's own coordinates: they don't move when the page scrolls)
    val cells = remember { HashMap<String, LayoutCoordinates>() }
    val reqs = remember { HashMap<String, FocusRequester>() }
    val brings = remember { HashMap<String, BringIntoViewRequester>() }
    var editor by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var line by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun topOf(id: String): Float? {
        val e = editor ?: return null
        val c = cells[id]?.takeIf { it.isAttached && e.isAttached } ?: return null
        return e.localPositionOf(c, androidx.compose.ui.geometry.Offset.Zero).y
    }
    fun lineTop(): Float? {
        val e = editor ?: return null
        val l = line?.takeIf { it.isAttached && e.isAttached } ?: return null
        return e.localPositionOf(l, androidx.compose.ui.geometry.Offset.Zero).y
    }
    fun editorRoot(): Float = editor?.takeIf { it.isAttached }?.positionInRoot()?.y ?: 0f

    // the finger (root y), and what was measured as the drag began
    val fingerRoot = remember { mutableFloatStateOf(0f) }
    val grab = remember { mutableFloatStateOf(0f) }
    var start by remember { mutableStateOf<DragStart?>(null) }
    fun fingerInEditor() = fingerRoot.floatValue - editorRoot()
    fun retarget() {
        val s = start ?: return
        val id = dragId ?: return
        val (shown, index) = PanelCardRules.target(fingerInEditor(), id, s.base, s.tops, s.heights, s.line, gapPx)
        val next = PanelCardRules.drop(s.base, id, shown, index)
        if (next != preview) preview = next
    }
    fun save(list: List<Pair<String, Boolean>>) = PanelCards.setAll(ctx, PanelCardRules.normalize(list))

    // controller: A picks up / drops, B puts back (a layer deeper than Arrange's own: B leaves Arrange only with nothing lifted)
    fun pickUp(id: String) {
        val now = latestOrder
        val c = now.firstOrNull { it.first == id } ?: return
        working = if (c.second) now else PanelCardRules.drop(now, id, true, Int.MAX_VALUE)
        lifted = id
    }
    fun dropLifted() { working?.let { save(it) }; working = null; lifted = null }
    app.wayfinder.ui.BackLayer(enabled = lifted != null, onBack = { working = null; lifted = null })
    // the lifted card stays in view and keeps the focus as it moves (across the line it is laid out again)
    LaunchedEffect(working, lifted) {
        val id = lifted ?: return@LaunchedEffect
        reqs[id]?.requestAfterLayout()
        brings[id]?.bringIntoView()
    }
    // touch: while a card is dragged the page follows it near an edge (the card's drawn place brought into view)
    LaunchedEffect(dragId) {
        val id = dragId ?: return@LaunchedEffect
        while (dragId == id) {
            val top = topOf(id); val c = cells[id]
            if (top != null && c != null && c.isAttached) {
                val dy = fingerInEditor() - grab.floatValue - top
                brings[id]?.bringIntoView(Rect(0f, dy, c.size.width.toFloat(), dy + c.size.height))
                retarget()
            }
            delay(60)
        }
    }

    Column(Modifier.fillMaxWidth().onGloballyPositioned { editor = it },
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (banner) ArrangeBanner(lifted != null)
        val tray = order.filterNot { it.second }
        // review fix (step P): the card's key is at the CALL site (the one loop below: T-A, PNL-320). Inside this local
        // composable it was matched by position: a card that changed place was built again, its drag gesture cancelled
        @Composable
        fun cell(i: Int, id: String, shown: Boolean) {
            val req = reqs.getOrPut(id) { FocusRequester() }
            val bring = brings.getOrPut(id) { BringIntoViewRequester() }
            val dragging = dragId == id
            val up = lifted == id || dragging
            Column(Modifier
                .onGloballyPositioned { cells[id] = it }
                .bringIntoViewRequester(bring)
                // the gap it lands in, while a finger holds it (drawn at its place, under the lifted card: the mockup's gap)
                .drawBehind {
                    if (dragging) {
                        val r = androidx.compose.ui.geometry.CornerRadius(Radii.Card.toPx())
                        drawRoundRect(g.accent.copy(alpha = 0.10f), cornerRadius = r)
                        drawRoundRect(g.accent, cornerRadius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()))))
                    }
                }
                .zIndex(if (up) 1f else 0f)
                .graphicsLayer {
                    if (dragging) { val t = topOf(id); if (t != null) translationY = fingerInEditor() - grab.floatValue - t }
                    val s = if (up) 1.03f else 1f; scaleX = s; scaleY = s
                    if (up) { shadowElevation = 14.dp.toPx(); shape = RoundedCornerShape(Radii.Card); clip = false }
                },
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // review fix: the first cell, on the panel or (every card under the line) the tray's first: Search lands on it
                ArrangeCell(id, shown, up, focusId.takeIf { i == 0 }, req,
                    movable = shown && dragId == null && lifted == null,
                    actions = arrangeActions(ctx, id, shown, latestOrder, { save(it) }, { choose = true }),
                    onKey = { e ->
                        val gate = e.second
                        val k = e.first
                        when {
                            ReleaseGate.isSelect(k) -> gate.onKey(k) { if (lifted == id) dropLifted() else pickUp(id) }
                            // review fix: Y only on a card that has sizes (else it goes on: the Hub page's own Y)
                            k.key == Key.ButtonY && PanelCardRules.SIZES[id] != null -> { if (k.type == KeyEventType.KeyUp) PanelCards.cycleSize(ctx, id); true }
                            lifted == id && k.type == KeyEventType.KeyDown && (k.key == Key.DirectionUp || k.key == Key.DirectionDown) -> {
                                working = PanelCardRules.step(working ?: latestOrder, id, if (k.key == Key.DirectionUp) -1 else 1); true
                            }
                            lifted == id && (k.key == Key.DirectionLeft || k.key == Key.DirectionRight) -> true
                            else -> false
                        }
                    },
                    touch = Modifier.pointerInput(id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { at ->
                                val tops = latestOrder.mapNotNull { c -> topOf(c.first)?.let { c.first to it } }.toMap()
                                val heights = latestOrder.mapNotNull { c -> cells[c.first]?.let { c.first to it.size.height.toFloat() } }.toMap()
                                start = DragStart(latestOrder, tops, heights, lineTop() ?: Float.MAX_VALUE)
                                grab.floatValue = at.y
                                fingerRoot.floatValue = editorRoot() + (tops[id] ?: 0f) + at.y
                                lifted = null; working = null; preview = latestOrder; dragId = id
                            },
                            onDrag = { change, amount -> change.consume(); fingerRoot.floatValue += amount.y; retarget() },
                            onDragEnd = { preview?.let { save(it) }; dragId = null; preview = null; start = null },
                            onDragCancel = { dragId = null; preview = null; start = null },
                        )
                    }) {
                    Box(Modifier.alpha(if (shown || up) 1f else 0.55f)) { face(id) }
                }
                CardButtons(id) { choose = true }
            }
        }
        // 1.5-beta3 (T-A, PNL-320): the panel's cards, the line and the tray's cards in ONE loop, one key call ([PanelRows]):
        // a card dragged across the line is moved, not built again (two loops cancelled its drag at the line)
        val rows = PanelRows.of(order)
        rows.forEachIndexed { r, row -> key(row) {
            if (row == PanelRows.LINE) {
                // the line: under it, the cards that are not on the panel (dashed, as the mockup's tray line)
                Column(Modifier.fillMaxWidth().onGloballyPositioned { line = it }.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().height(1.dp).drawBehind {
                        drawLine(g.textTertiary.copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(0f, size.height / 2),
                            androidx.compose.ui.geometry.Offset(size.width, size.height / 2), strokeWidth = size.height,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                    })
                    Text(if (tray.isEmpty()) "Every card is on your panel. Drag one below this line to take it off."
                        else "Not on your panel: drag one up to add it.", color = g.textTertiary, style = MaterialTheme.typography.labelMedium)
                }
            } else cell(PanelRows.cardIndex(rows, r), row, PanelRows.shown(rows, r))
        } }
        // build 18 (E2, pF10): two presses, and after the list
        app.wayfinder.ui.ConfirmButton("Back to the default", "Press again to reset the cards", { PanelCards.reset(ctx) },
            size = ButtonSize.COMPACT)
    }
    if (choose) DetailsSheet(choose = true) { choose = false; scope.launch { reqs["details"]?.requestAfterLayout() } }
}

/** What a touch drag measured as it began. */
private class DragStart(val base: List<Pair<String, Boolean>>, val tops: Map<String, Float>, val heights: Map<String, Float>, val line: Float)

/** "Arranging your panel" and the one line of help (the controller's keys, or after a touch the gestures). */
@Composable
private fun ArrangeBanner(lifted: Boolean) {
    val g = LocalGlass.current
    val text = ArrangeHelp.line(app.wayfinder.ui.InputMode.lastWasTouch, lifted)
    Column(Modifier.fillMaxWidth().background(g.accentFill(), RoundedCornerShape(Radii.Card)).padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Arranging your panel", color = g.onAccent, style = MaterialTheme.typography.labelLarge)
        app.wayfinder.ui.GlyphText(text, color = g.onAccent, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** The editor's help line (the banner's; the Hub page shows it as a caption). Review fix (step P): with nothing lifted B
 *  leaves Arrange ("B done", the mockup's), with a card lifted it puts the card back ("B cancel": 2026-11-25, no
 *  "put back" words). */
internal object ArrangeHelp {
    fun line(touch: Boolean, lifted: Boolean): String =
        if (touch) "Hold a card and drag it · drop it under the line to take it off"
        else "${Say.keyMenu(ThorButton.A)} ${if (lifted) "drop" else "pick up"} · ▲▼ move · " +
            "${Say.keyMenu(ThorButton.B)} ${if (lifted) "cancel" else "done"} · ${Say.keyMenu(ThorButton.Y)} size"

    /** The Hub page's controller line (no banner there): the keys in words. */
    fun hub(): String = "With a controller: ${Say.menu(ThorButton.A)} picks up, the D-pad moves, ${Say.menu(ThorButton.A)} drops, " +
        "${Say.menu(ThorButton.B)} cancels a move, ${Say.menu(ThorButton.Y)} changes the size."
}

/** One card in the editor: focusable as a whole (its own controls are out of reach: a focusable target is one stop for the
 *  D-pad), the one focus look, the touch layer on top (the card's own controls never get a touch here). */
@Composable
private fun ArrangeCell(id: String, shown: Boolean, up: Boolean, focusId: String?, req: FocusRequester,
                        movable: Boolean, actions: List<CustomAccessibilityAction>,
                        onKey: (Pair<androidx.compose.ui.input.key.KeyEvent, ReleaseGate>) -> Boolean,
                        touch: Modifier, content: @Composable () -> Unit) {
    val g = LocalGlass.current
    val gate = remember { ReleaseGate() }
    val shape = RoundedCornerShape(Radii.Card)
    val name = PanelCards.NAMES[id] ?: id
    val mem = app.wayfinder.ui.LocalFocusMemory.current     // 1.5-beta3 H0 review: a help sheet gives the focus back here
    Box(Modifier.fillMaxWidth()
        .then(if (focusId != null) Modifier.focusId(focusId) else Modifier)
        .reportingFocusRequester(req)
        .focusIndicator(shape)
        .onFocusChanged { if (it.isFocused) mem?.last = req; if (!it.isFocused) gate.armed = false }
        .onKeyEvent { onKey(it to gate) }
        .semantics {
            contentDescription = app.wayfinder.ui.tr(name) + ", " + app.wayfinder.ui.tr(if (up) "picked up" else if (shown) "on your panel" else "not on your panel")
            customActions = actions
        }
        .focusable()
        // review fix (step P): the mockup's faint dashed outline on each card of the panel, "this one moves" (tokens only)
        .drawWithContent {
            drawContent()
            if (movable) drawRoundRect(g.accent.copy(alpha = 0.45f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(Radii.Card.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))))
        }) {
        Box(Modifier.clearAndSetSemantics { }) { content() }
        Box(Modifier.matchParentSize().then(touch))
    }
}

/** TalkBack: the card's moves as actions (each saved at once). */
private fun arrangeActions(ctx: android.content.Context, id: String, shown: Boolean, order: List<Pair<String, Boolean>>, save: (List<Pair<String, Boolean>>) -> Unit,
                           choose: () -> Unit): List<CustomAccessibilityAction> {
    val n = PanelCardRules.normalize(order)
    val i = n.indexOfFirst { it.first == id }
    return listOfNotNull(
        CustomAccessibilityAction("Move up") { save(PanelCardRules.step(n, id, -1)); true }.takeIf { i > 0 },
        CustomAccessibilityAction("Move down") { save(PanelCardRules.step(n, id, +1)); true }.takeIf { i in 0 until n.lastIndex },
        CustomAccessibilityAction(if (shown) "Take off the panel" else "Add to the panel") {
            save(PanelCardRules.drop(n, id, !shown, if (shown) 0 else Int.MAX_VALUE)); true },
        PanelCardRules.SIZES[id]?.let { CustomAccessibilityAction("Next size") { PanelCards.cycleSize(ctx, id); true } },
        CustomAccessibilityAction("Choose the readouts") { choose(); true }.takeIf { id == "details" },
    )
}

/** Under a card that has sizes: its Size button (Y does the same), and "Choose…" under Details. */
@Composable
private fun CardButtons(id: String, choose: () -> Unit) {
    val ctx = LocalContext.current
    val sizes = PanelCardRules.SIZES[id] ?: return
    // review fix (step P): what "lowest" means, under the Frame rate card (plan rule 5)
    if (id == "fps") Text(PanelFpsRules.LOWEST_HELP, color = LocalGlass.current.textTertiary, style = MaterialTheme.typography.labelSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        if (sizes.size > 1) GlassButton("Size: ${PanelCards.sizeOf(id).label}", { PanelCards.cycleSize(ctx, id) },
            kind = ButtonKind.QUIET, size = ButtonSize.COMPACT)
        if (id == "details") GlassButton("Choose…", choose, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT)
    }
}

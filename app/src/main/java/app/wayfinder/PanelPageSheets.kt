package app.wayfinder

import androidx.compose.foundation.background
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.ConfirmButton
import app.wayfinder.ui.ConfirmState
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.GlyphText
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Text
import app.wayfinder.ui.UserText
import app.wayfinder.ui.fillSubtle
import app.wayfinder.ui.rememberConfirmState

/*
 * 1.5.1 (custom pages, 2026-12-14 night): the page row's two sheets in Arrange. New page (the + after the names): an
 * empty page, or Game stats / Battery / Media and sound with only widgets that are not on the panel yet. Page options (A on
 * the page in view's name, X on any name, a tap or a long press): its name (Automatic, the short list, or one typed), Move
 * left / right, Delete page. The rules are PanelPageEdit.kt's; the words PanelWords' and PageNames'. Each sheet is a frame
 * ([ArrangeSheetFrame]) around a body of pure inputs (the debug gallery draws the bodies).
 */

/** The custom pages' switches and where a name can be typed (pure). */
object PageSheetRules {
    /** Typing a name inside the panel (an accessibility overlay window: the keyboard, B and the controller's way back are a
     *  device check). False = the short list only: the one line to roll back. */
    const val TYPE_IN_PANEL = true
    /** Review F1 (awaiting the device): typing on the panel's own screen too (the top screen's sheet, one screen). A keyboard
     *  WINDOW there opens on that same screen, where its window layer is below this accessibility overlay's. True
     *  once a device shows the keys over the panel there. */
    const val TYPE_ON_SHARED_SCREEN = false

    /** Where a keyboard window for a field in the panel shows: on the other, lit screen (the bottom screen's panel: display
     *  0, the top screen, over the game), on the panel's own screen (the top screen's sheet), or nowhere the user looks (a
     *  TV's panel: display 0, dark or not the TV). */
    enum class TypePlace { OTHER_SCREEN, SAME_SCREEN, TV }

    /** The panel's [TypePlace]: [tv] its screen is a TV or monitor, [sheet] its side-sheet form, [onTop] on display 0,
     *  [topLit] the top screen lit ([Dock.topLit]). */
    fun typePlace(tv: Boolean, sheet: Boolean, onTop: Boolean, topLit: Boolean): TypePlace = when {
        tv -> TypePlace.TV
        sheet || onTop -> TypePlace.SAME_SCREEN
        topLit -> TypePlace.OTHER_SCREEN
        else -> TypePlace.TV
    }

    /** What Page options shows in the typed name's place. */
    enum class Typing { FIELD, NEEDS_CONTROLLER, NONE }

    /** [takes] = the panel takes the controller ([QuickPanelWindow.takes]). The field only where the keys can be seen; the
     *  "needs the controller" line only when that is the reason (review F5: never when a switch is off). */
    fun typing(takes: Boolean, place: TypePlace, inPanel: Boolean = TYPE_IN_PANEL, shared: Boolean = TYPE_ON_SHARED_SCREEN): Typing = when {
        !inPanel || place == TypePlace.TV -> Typing.NONE
        place == TypePlace.SAME_SCREEN && !shared -> Typing.NONE
        !takes -> Typing.NEEDS_CONTROLLER
        else -> Typing.FIELD
    }
}

/** The New page sheet's templates, in its order. */
private val TEMPLATE_ORDER = listOf(PageTemplates.Template.EMPTY, PageTemplates.Template.STATS, PageTemplates.Template.BATTERY,
    PageTemplates.Template.MEDIA)

/** One row of New page: its template, what it would place, its line, whether it would place anything, and its whole shape
 *  ([PageTemplates.shape]: a dimmed row's grey map). */
private class TemplateChoice(val t: PageTemplates.Template, val cells: List<PanelCell>, val line: String, val offered: Boolean,
                             val shape: List<PanelCell>)

/** 1.5.1 (panel polish round 4, H): New page's rows, the offered ones first, then the ones that would place nothing,
 *  each group in its own order (a stable partition). Pure (PanelPolishRound4Test). */
internal object TemplateOrder {
    /** Set false to revert (the rows in [TEMPLATE_ORDER] whatever they offer). */
    const val OFFERED_FIRST = true
    fun <T> offeredFirst(rows: List<T>, offered: (T) -> Boolean): List<T> =
        if (!OFFERED_FIRST) rows else rows.partition(offered).let { (on, off) -> on + off }
}

/** New page (the + in Arrange's page row): pick a start, the page is added at the end and shown, the focus on its first
 *  widget (or its first free spot: A there lists what fits). B or a tap beside it: back to the +. */
@Composable
internal fun NewPageSheet(ui: PanelUi, layout: PanelLayout, sideArea: Boolean) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    ArrangeSheetFrame(side = sideArea, atTop = false, full = false, onDismiss = { ui.newPage = false; ui.focusTo = FOCUS_NEW_PAGE },
        first = first, dim = true) {
        NewPageBody(layout, app.wayfinder.ui.InputMode.lastWasTouch, first) { t ->
            val made = PanelPageRules.newPage(PanelPages.layout, t)
            if (made == null) panelPill(PanelWords.FOUR_PAGES)
            else {
                PanelPages.set(ctx, made.first)
                PanelPages.setPage(ctx, made.second)
                ui.newPage = false
                ui.focusTo = PanelPageRules.firstFocus(made.first, made.second)
            }
        }
    }
}

/** New page's content (no frame): its title and keys, its line, a row per template with a map of what it places. A row
 *  that would place nothing stays a stop: dimmed title, "Already on your panel", A says so. */
@Composable
internal fun ColumnScope.NewPageBody(layout: PanelLayout, touch: Boolean, first: FocusRequester?, onPick: (PageTemplates.Template) -> Unit) {
    val g = LocalGlass.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(PanelWords.NEW_PAGE, Modifier.weight(1f), color = g.textPrimary, style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        PanelWords.addKeys(touch)?.let { GlyphText(it, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
    }
    Text(PanelWords.NEW_PAGE_LINE, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2,
        overflow = TextOverflow.Ellipsis)
    // computed once per change of the panel (the sheet is composed only while open)
    // 1.5.1 (panel polish round 4, H): a row that would place nothing goes after the offered ones (each part in its order)
    val choices = remember(layout) {
        TemplateOrder.offeredFirst(TEMPLATE_ORDER.map { t ->
            val cells = PageTemplates.cells(layout, t)
            val offered = t == PageTemplates.Template.EMPTY || cells.isNotEmpty()
            TemplateChoice(t, cells, PageTemplates.line(layout, t), offered, if (offered) emptyList() else PageTemplates.shape(layout, t))
        }) { it.offered }
    }
    val pinned = layout.pinned
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(SHEET_GAP_DP.dp)) {
        choices.forEachIndexed { k, c ->
            TemplateRow(c, pinned, if (k == 0) first else null) { if (c.offered) onPick(c.t) else panelPill(PanelWords.NOTHING_NEW) }
        }
    }
}

@Composable
private fun TemplateRow(c: TemplateChoice, pinned: PanelCell?, req: FocusRequester?, onPick: () -> Unit) {
    val g = LocalGlass.current
    // 1.5.1 (panel polish round 3, item 7): a list row, not a button: fill only ([FocusableGlass] inner), only the focus ring
    // drawn as an outline; a row that would place nothing: its title and its line both tertiary (the title was fainter than
    // its line), its map the template's shape in grey
    FocusableGlass(onClick = onPick, modifier = Modifier.fillMaxWidth()
        .semantics { contentDescription = app.wayfinder.ui.tr(c.t.title) + ". " + app.wayfinder.ui.tr(c.line) },
        radius = Radii.Control, focusRequester = req, inner = true) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PageMiniMap(if (c.offered) c.cells else c.shape, pinned, c.offered)
            Column(Modifier.weight(1f)) {
                Text(c.t.title, color = if (c.offered) g.textPrimary else g.textTertiary, style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.line, color = if (c.offered) g.textSecondary else g.textTertiary, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A page's map in small (the New page sheet): the 4 x 5 grid in 8 dp cells, the pinned Details' rect filled faint, each
 *  widget one block over its span. One drawBehind, no node per cell. 1.5.1 (panel polish round 3, item 7): filled, no
 *  strokes: the free cells a faint fill of the tertiary, the widgets the accent ([offered]) or, for a row that would place
 *  nothing, the template's shape in the tertiary. */
@Composable
internal fun PageMiniMap(cells: List<PanelCell>, pinned: PanelCell?, offered: Boolean = true) {
    val g = LocalGlass.current
    val taken = remember(cells, pinned) {
        BooleanArray(PanelGridRules.CELLS).also { t ->
            pinned?.let { p -> PanelGridRules.indexes(p.col, p.row, p.size).forEach { t[it] = true } }
            cells.forEach { c -> PanelGridRules.indexes(c.col, c.row, c.size).forEach { t[it] = true } }
        }
    }
    val free = g.textTertiary.copy(alpha = MAP_FREE_ALPHA)
    val pin = g.textTertiary.copy(alpha = MAP_PINNED_ALPHA)
    val fill = if (offered) g.accent.copy(alpha = MAP_FILL_ALPHA) else g.textTertiary.copy(alpha = MAP_OFF_ALPHA)
    Box(Modifier.size(MAP_W_DP.dp, MAP_H_DP.dp).drawBehind {
        val cell = MAP_CELL_DP.dp.toPx(); val gap = MAP_GAP_DP.dp.toPx()
        val r = CornerRadius(Radii.Hairline.toPx())
        fun x(c: Int) = c * (cell + gap)
        fun y(row: Int) = row * (cell + gap)
        fun w(n: Int) = n * cell + (n - 1) * gap
        for (i in 0 until PanelGridRules.CELLS) if (!taken[i]) {
            val c = i % PanelGridRules.COLS; val row = i / PanelGridRules.COLS
            drawRoundRect(free, Offset(x(c), y(row)), Size(cell, cell), r)
        }
        pinned?.let { p -> drawRoundRect(pin, Offset(x(p.col), y(p.row)), Size(w(p.size.w), w(p.size.h)), r) }
        for (c in cells) drawRoundRect(fill, Offset(x(c.col), y(c.row)), Size(w(c.size.w), w(c.size.h)), r)
    })
}

/** Page options of page [i]: its name (Automatic, the short list, one typed), Move left / right, Delete page. Every change
 *  is saved at once and shows on the page row behind (Arrange saves as you go); a typed name is saved on ↵, when the sheet
 *  closes (B, a tap beside it) and when the panel closes with it open. [typing]: the field, the line that says why not, or
 *  neither ([PageSheetRules.typing]). */
@Composable
internal fun PageOptionsSheet(ui: PanelUi, layout: PanelLayout, i: Int, sideArea: Boolean, typing: PageSheetRules.Typing) {
    val canType = typing == PageSheetRules.Typing.FIELD
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    val gate = remember { FocusRequester() }
    val page = layout.pages.getOrNull(i)
    if (page == null) { LaunchedEffect(Unit) { ui.pageMenu = null }; return }
    val label = remember(layout.pages, i) { PageNames.label(layout, i) }
    var typed by remember(i) { mutableStateOf(if (label.typed) label.text else "") }
    val pageNow by rememberUpdatedState(page)
    val confirm = rememberConfirmState(i)
    // the typed name saved on page [i], if it is still the page this sheet shows (the panel closed with the sheet open and
    // an empty page went before it: nothing is renamed)
    fun saveTyped() {
        val key = PageNameCodec.encode(typed) ?: return
        val l = PanelPages.layout
        val p = l.pages.getOrNull(i) ?: return
        if (p != pageNow || p.name == key) return
        PanelPages.set(ctx, PanelPageRules.rename(l, i, key))
    }
    fun name(key: String) {
        typed = ""
        val l = PanelPages.layout
        val next = PanelPageRules.rename(l, i, key)
        if (next != l) PanelPages.set(ctx, next)
    }
    val save by rememberUpdatedState({ saveTyped() })
    DisposableEffect(i) { onDispose { save() } }
    val typedName = PageNameCodec.isTyped(page.name)
    ArrangeSheetFrame(side = sideArea, atTop = false, full = false,
        onDismiss = { saveTyped(); ui.pageMenu = null; ui.focusTo = FOCUS_TAB + i }, first = if (typedName && canType) gate else first,
        dim = true) {
        PageOptionsBody(label, page.name, i, layout.pages.size, typing, app.wayfinder.ui.InputMode.lastWasTouch, typed,
            onTyped = { typed = it }, first = first, gate = gate, confirm = confirm,
            onName = { name(it) }, onAuto = { name(PanelPageRules.automaticKey(PanelPages.layout, i)) }, onSubmit = { saveTyped() },
            onMove = { dir ->
                saveTyped()
                PanelPageRules.movePage(PanelPages.layout, i, dir)?.let { (l, to) ->
                    ui.pageCutAt = android.os.SystemClock.uptimeMillis()
                    PanelPages.set(ctx, l); PanelPages.setPage(ctx, to); ui.pageMenu = to
                }
            },
            onDelete = {
                typed = ""
                PanelPageRules.deletePage(PanelPages.layout, i)?.let { (l, at) ->
                    ui.pageCutAt = android.os.SystemClock.uptimeMillis()
                    PanelPages.set(ctx, l); PanelPages.setPage(ctx, at)
                    ui.pageMenu = null; ui.focusTo = PanelPageRules.firstFocus(l, at)
                }
            })
    }
}

/**
 * Page options' content (no frame), from pure inputs: [label] and [name] = the page's name as drawn and as stored, [index]
 * of [count]. The current name's chip is the selected one (Automatic for an automatic name, none for a typed one). [first]
 * = the selected chip's (else Automatic's); [gate] = the field's, the first stop when the name is typed. D-pad order
 * (1.5.1 panel polish round 3, item 8): the field, the chips, Move left, Move right, Delete page. 1.5.1 (panel polish
 * round 4, G): the page's name in the title row unless typed, the "Name" kicker over the name group, the chips in
 * balanced rows, Down from their last row to the first button that acts.
 */
@Composable
internal fun ColumnScope.PageOptionsBody(label: PageNames.PageLabel, name: String, index: Int, count: Int, typing: PageSheetRules.Typing,
                                         touch: Boolean, typed: String, onTyped: (String) -> Unit, first: FocusRequester?,
                                         gate: FocusRequester?, confirm: ConfirmState, onName: (String) -> Unit, onAuto: () -> Unit,
                                         onSubmit: () -> Unit, onMove: (Int) -> Unit, onDelete: () -> Unit) {
    val g = LocalGlass.current
    val title = MaterialTheme.typography.titleMedium
    // 1.5.1 (panel polish round 3, item 8): titled "Page options" (the name showed three times: the title, a "Name" label and
    // the field); without the field, the page's name after it, quieter; with the field, the field carries it
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CHIP_GAP_DP.dp)) {
        Text(PanelWords.PAGE_OPTIONS, color = g.textPrimary, style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val small = MaterialTheme.typography.bodyMedium
        // 1.5.1 (panel polish round 4, G1): the name whenever it is not typed (with the field too: an automatic name left
        // the sheet never naming its page); a typed name is in the field. Round-4 review (finding 4b): hidden too while a new
        // name is being typed (the old automatic name sat beside a field that said "Racing")
        if (typing != PageSheetRules.Typing.FIELD || (!label.typed && typed.isEmpty())) {
            if (label.typed) UserText(label.text, Modifier.weight(1f), color = g.textSecondary, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text(label.text, Modifier.weight(1f), color = g.textSecondary, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else Spacer(Modifier.weight(1f))
        PanelWords.addKeys(touch)?.let { GlyphText(it, color = g.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
    }
    val typedName = PageNameCodec.isTyped(name)
    val auto = name in PageNames.KEYS_15 || name == PageNames.OWN
    // 1.5.1 (panel polish round 4, G2): the name group under a "Name" kicker (the chips had no label): the kicker, 4 dp, the
    // field first (its edit glyph inside, at its end), or the line that says why there is none, then the chips
    val moveLeft = remember { FocusRequester() }
    val moveRight = remember { FocusRequester() }
    val delete = remember { FocusRequester() }
    // G4: Down from the chips' last row goes to the first button that acts (Move left, Move right, else Delete page): it
    // landed on Delete from the right-hand chips
    val down = when { index > 0 -> moveLeft; index < count - 1 -> moveRight; else -> delete }
    Column(verticalArrangement = Arrangement.spacedBy(NAME_KICKER_GAP_DP.dp)) {
        app.wayfinder.ui.PanelText(PanelWords.NAME, app.wayfinder.ui.TextRole.KICKER, g.textSecondary)
        if (typing == PageSheetRules.Typing.FIELD) Box(Modifier.fillMaxWidth()) {
            app.wayfinder.ui.ControllerTextField(typed, { onTyped(PageNameCodec.capInput(it)) }, Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = g.textPrimary), placeholder = PanelWords.TYPE_NAME,
                surface = Modifier.background(g.fillSubtle, RoundedCornerShape(Radii.Control)), selectAllOnStart = true,
                onSubmit = onSubmit, gateFocus = gate, focusId = FOCUS_NAME_FIELD)
            app.wayfinder.ui.Icon(androidx.compose.material.icons.Icons.Rounded.Edit, null, tint = g.textSecondary,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = FIELD_GLYPH_END_DP.dp).size(FIELD_GLYPH_DP.dp))
        }
        else if (typing == PageSheetRules.Typing.NEEDS_CONTROLLER) Text(PanelWords.TYPE_NEEDS, color = g.textTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        else NameChips(name, auto, typedName, first, down, onAuto, onName)
    }
    if (typing == PageSheetRules.Typing.FIELD || typing == PageSheetRules.Typing.NEEDS_CONTROLLER)
        NameChips(name, auto, typedName, first, down, onAuto, onName)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CHIP_GAP_DP.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassButton(PanelWords.MOVE_LEFT, { onMove(-1) }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT, enabled = index > 0,
            focusRequester = moveLeft)
        GlassButton(PanelWords.MOVE_RIGHT, { onMove(1) }, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT, enabled = index < count - 1,
            focusRequester = moveRight)
        Spacer(Modifier.weight(1f))
        if (count > 1) ConfirmButton(PanelWords.DELETE_PAGE, PanelWords.DELETE_ASK, onDelete, size = ButtonSize.COMPACT, state = confirm,
            focusRequester = delete)
        else GlassButton(PanelWords.DELETE_PAGE, {}, kind = ButtonKind.QUIET, size = ButtonSize.COMPACT, enabled = false,
            onDisabledClick = { panelPill(PanelWords.ONE_PAGE) }, focusRequester = delete)
    }
    // 1.5.1 (panel polish round 3, item 8): under Delete page, at the row's end; only when there is a page to delete
    if (count > 1) Text(PanelWords.DELETE_LINE, Modifier.fillMaxWidth(), color = g.textTertiary, style = MaterialTheme.typography.bodySmall,
        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End)
}

/** 1.5.1 (panel polish round 4, G3 / G4): the name chips (Automatic, then the short list) in balanced rows
 *  ([BalancedChips]: 4 + 3, never one chip alone on a row); Down from the last row goes to [downTo] (from a row above,
 *  to the row under it, as before). */
@Composable
private fun NameChips(name: String, auto: Boolean, typedName: Boolean, first: FocusRequester?, downTo: FocusRequester,
                      onAuto: () -> Unit, onName: (String) -> Unit) {
    val rowOf = remember { IntArray(PageNames.PRESETS.size + 1) }
    val rows = remember { intArrayOf(1) }
    // read at focus-search time: the row each chip was laid out in (the layout fills [rowOf])
    fun Modifier.downFrom(i: Int) = focusProperties { if (rowOf[i] == rows[0] - 1) down = downTo }
    BalancedChips(CHIP_GAP_DP.dp, rowOf, rows) {
        GlassButton(PanelWords.AUTO_NAME, onAuto, Modifier.downFrom(0), kind = if (auto) ButtonKind.PRIMARY else ButtonKind.QUIET,
            size = ButtonSize.COMPACT, focusRequester = if (auto || typedName || name !in PageNames.PRESETS) first else null)
        PageNames.PRESETS.forEachIndexed { k, key ->
            GlassButton(PageNames.presetTitle(key) ?: key, { onName(key) }, Modifier.downFrom(k + 1),
                kind = if (name == key) ButtonKind.PRIMARY else ButtonKind.QUIET, size = ButtonSize.COMPACT,
                focusRequester = if (name == key) first else null)
        }
    }
}

/** 1.5.1 (panel polish round 4, G3): chips in rows [gap] apart, ONE layout node: each measured once at its own width; as
 *  many rows as greedy packing takes, the chips shared evenly between them ([balancedRows]). [rowOf] = each chip's row and
 *  [rows] = the row count, written by the layout (read by the focus rules). */
@Composable
private fun BalancedChips(gap: androidx.compose.ui.unit.Dp, rowOf: IntArray, rows: IntArray, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { ms, c ->
        val room = if (c.hasBoundedWidth) c.maxWidth else Int.MAX_VALUE
        val g = gap.roundToPx()
        val ps = ms.map { it.measure(androidx.compose.ui.unit.Constraints(maxWidth = room)) }
        val counts = PageChipRows.balancedRows(ps.map { it.width.toFloat() }, room.toFloat(), g.toFloat())
        val rowH = ArrayList<Int>(counts.size)
        var k = 0
        counts.forEachIndexed { r, n ->
            var h = 0
            repeat(n) { if (k < ps.size) { h = maxOf(h, ps[k].height); if (k < rowOf.size) rowOf[k] = r; k++ } }
            rowH += h
        }
        rows[0] = counts.size
        val w = if (c.hasBoundedWidth) c.maxWidth else counts.indices.maxOfOrNull { r ->
            val from = counts.take(r).sum(); ps.subList(from, from + counts[r]).sumOf { it.width } + g * (counts[r] - 1) } ?: 0
        val h = rowH.sum() + g * (rowH.size - 1).coerceAtLeast(0)
        layout(w, h) {
            var i = 0; var y = 0
            counts.forEachIndexed { r, n ->
                var x = 0
                repeat(n) { val p = ps[i++]; p.place(x, y + (rowH[r] - p.height) / 2); x += p.width + g }
                y += rowH[r] + g
            }
        }
    }
}

/** 1.5.1 (panel polish round 4, G3): Page options' chip rows (pure). */
internal object PageChipRows {
    /** How many chips go on each row: greedy packing's row count L; with more than one row, the n chips spread over the L
     *  rows (n / L each, the first n % L rows one more: 7 on three rows = 3 + 2 + 2) when every row then fits [room] ([gap]
     *  between two chips), else greedy's own rows. Empty for none. Pure (PanelPolishRound4Test). Round-4 review (finding 2):
     *  it filled ceil(n / L) from the front, which left one chip alone on the last row at three rows (7 = 3 + 3 + 1). */
    fun balancedRows(widths: List<Float>, room: Float, gap: Float): List<Int> {
        if (widths.isEmpty()) return emptyList()
        val greedy = ArrayList<Int>()
        var x = 0f; var n = 0
        for (w in widths) {
            if (n > 0 && x + gap + w > room) { greedy += n; n = 0; x = 0f }
            x = if (n == 0) w else x + gap + w; n++
        }
        greedy += n
        val lines = greedy.size
        if (lines <= 1) return greedy
        val base = widths.size / lines
        val extra = widths.size % lines
        val even = ArrayList<Int>(lines)
        var at = 0
        for (r in 0 until lines) {
            val take = base + if (r < extra) 1 else 0
            if (take == 0) return greedy
            val row = widths.subList(at, at + take)
            if (row.sum() + gap * (take - 1) > room) return greedy
            even += take; at += take
        }
        return even
    }
}

/** The field's id on the page (Back comes back to it). */
private const val FOCUS_NAME_FIELD = "page:name"
private const val SHEET_GAP_DP = 8
private const val CHIP_GAP_DP = 6
/** 1.5.1 (panel polish round 4, G2): between the "Name" kicker and the field (or the chips). */
private const val NAME_KICKER_GAP_DP = 4
/** 1.5.1 (panel polish round 3, item 8): the name field's edit glyph and its room from the field's right edge. */
private const val FIELD_GLYPH_DP = 20
private const val FIELD_GLYPH_END_DP = 12
/** The New page sheet's page map: 4 x 5 cells of 8 dp with 2 dp gaps (38 x 48 dp). */
private const val MAP_CELL_DP = 8
private const val MAP_GAP_DP = 2
private const val MAP_W_DP = PanelGridRules.COLS * MAP_CELL_DP + (PanelGridRules.COLS - 1) * MAP_GAP_DP
private const val MAP_H_DP = PanelGridRules.ROWS * MAP_CELL_DP + (PanelGridRules.ROWS - 1) * MAP_GAP_DP
private const val MAP_PINNED_ALPHA = 0.25f
/** 1.5.1 (panel polish round 3, item 7): the map's fills, no strokes: a widget (the accent), a free cell and a dimmed
 *  row's shape (the tertiary). 1.5.1 (panel polish round 4, H): the offered maps at 85 % of the accent and the dimmed
 *  shape at 24 % of the tertiary (0.55 and 0.45: the dimmed map was the brightest picture of the sheet). */
private const val MAP_FILL_ALPHA = 0.85f
private const val MAP_FREE_ALPHA = 0.16f
private const val MAP_OFF_ALPHA = 0.24f

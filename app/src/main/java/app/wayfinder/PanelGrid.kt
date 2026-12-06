package app.wayfinder

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassScreen
import app.wayfinder.ui.GlyphText
import app.wayfinder.ui.Icon
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Text
import app.wayfinder.ui.requestAfterLayout
import kotlinx.coroutines.delay

/*
 * 1.5-beta3 (panel rework; 2026-11-28: "it needs to be simple"): the quick panel as pages that fit one
 * screen. Each page is a grid of 4 x 5 whole cells that never scrolls; L1 / R1, a swipe or a page name change the page, and
 * it opens on the page you left. Arrange is the panel itself (PanelArrangeInPlace.kt); the guide runs over it
 * (PanelTutorial.kt). Today's panel stays whole behind PanelPages.ON (QuickPanelWindow.kt).
 */

/** The panel's spacing (dp), and the grid's cell sizes from the window (pure, PanelGridTest). */
internal object PanelGeometry {
    const val PAD_H = 12
    const val PAD_V = 8

    /** A cell's height on a window [windowDp] tall: the page area (the window less the padding, the page row and its gap)
     *  shared by [PanelGridRules.ROWS] rows and their gaps, never under [PanelDims.MIN_ROW_DP]. */
    fun cellHeightDp(windowDp: Float): Float {
        val area = windowDp - 2 * PAD_V - PanelDims.PAGE_ROW_DP - PanelDims.GAP_DP
        return rowHeight(area)
    }

    /** A cell's height in a page area [areaDp] tall. */
    fun rowHeight(areaDp: Float): Float =
        ((areaDp - (PanelGridRules.ROWS - 1) * PanelDims.GAP_DP) / PanelGridRules.ROWS).coerceAtLeast(PanelDims.MIN_ROW_DP.toFloat())

    /** A cell's width on a window [windowDp] wide. */
    fun cellWidthDp(windowDp: Float): Float =
        (windowDp - 2 * PAD_H - (PanelGridRules.COLS - 1) * PanelDims.GAP_DP) / PanelGridRules.COLS
}

/** The panel's own words (SPEC 12): plain, short, no dash. */
internal object PanelWords {
    const val ARRANGE = "Arrange"
    const val DONE = "Done"
    const val SHOW_ME = "Show me how"
    const val EMPTY_PAGE = "Nothing here yet: press Arrange to add some."
    const val NO_ROOM = "No room on this page"
    const val NO_ROOM_OTHERS = "No room on the other pages"
    const val FOUR_PAGES = "Four pages at most"
    const val NO_ROOM_EVERY = "No room for it on every page"
    const val ADD_HERE = "Add here"
    const val WIDGETS = "Widgets"
    const val OPENS = "A shortcut that opens…"
    const val AN_APP = "An app"
    const val A_PAIR = "An app pair"
    const val A_PAGE = "A Wayfinder page"
    const val NOTHING_FITS = "Nothing else fits here. Make room first, or remove one."
    const val SIZE = "Size"
    const val NO_ROOM_SIZE = "No room for that size on this page"
    const val LOOK = "Look"
    const val BIG = "Big numbers"
    const val ONE_LINE = "One line"
    const val WHAT_IT_SHOWS = "What it shows…"
    const val EVERY_PAGE = "On every page"
    const val EVERY_ON = "On: it stays in the same place on every page."
    const val EVERY_OFF = "Off: it is on this page only."
    const val REMOVE = "Remove"
    const val TOP_ROW = "Top row"
    const val CLOCK = "Clock"
    const val CLOCK_ON = "On: the time at the top of the panel."
    const val CLOCK_OFF = "Off: no clock at the top."
    const val NUMBERS = "Numbers at the top"
    const val TWO_AT_MOST = "Two at most: turn one off first"
    const val SCREENS = "Screen modes"
    const val DOCKED_SCREENS = "On a TV or monitor, Dock has the screens"
    // b3za (PNL-194): shorter, so it no longer wraps "+ adds" beside the clock
    const val TOUCH_LINE = "Hold to move · tap for size · − / + remove, add"

    /** "Shortcuts: Wayfinder" and so on, a section of the Add list. */
    fun shortcuts(group: PanelShortcuts.Group): String = "Shortcuts: " + group.title

    /** A size in words (the grid's sizes are code only). */
    fun sizeName(s: CellSize): String = when (s) {
        CellSize.S1x1 -> "Small"
        CellSize.S2x1 -> "Half row"
        CellSize.S4x1 -> "Full row"
        CellSize.S2x2 -> "Square"
        CellSize.S4x2 -> "Large"
        else -> s.key
    }

    /** "page 2 of 2", what TalkBack says after a page's name. */
    fun pageOf(index: Int, count: Int): String = "page ${index + 1} of $count"

    const val NEXT_PAGE = "Next page"
    const val PREVIOUS_PAGE = "Previous page"
    const val MOVE_NEXT_PAGE = "Move to the next page"
    const val MOVE_PREVIOUS_PAGE = "Move to the previous page"
    const val LIFTED = "lifted"

    /** Between two groups of the key line. */
    const val KEY_SEP = " · "

    /** b3x: the key line's groups, each drawn whole (the line wraps between them, never inside one). */
    fun keyParts(line: String): List<String> = line.split(KEY_SEP).filter { it.isNotBlank() }

    /** 1.5-beta3 b3zb (T39): a slider's keys in the panel ([app.wayfinder.ui.SliderAdjust]): A to start adjusting it, then
     *  the keys while it is adjusted. */
    fun adjustKeys(adjusting: Boolean): String =
        if (adjusting) "◀▶ adjust · ${Say.keyMenu(ThorButton.A)} or ${Say.keyMenu(ThorButton.B)} done" else "${Say.keyMenu(ThorButton.A)} adjust"

    /** b3z (O-Y6): the Add list's keys beside its title, for the controller (touch: none; a tap beside it closes it). */
    fun addKeys(touch: Boolean): String? = if (touch) null else "${Say.keyMenu(ThorButton.B)} close"

    /** Arrange's one line of keys (SPEC 3.2): after a touch the gestures; lifted, the move keys; on an empty spot, add; in
     *  the page row ([onCell] false), only B. */
    fun keyLine(touch: Boolean, lifted: Boolean, onFree: Boolean, hasOptions: Boolean, onCell: Boolean = true): String = when {
        touch -> TOUCH_LINE
        lifted -> "${Say.keyMenu(ThorButton.A)} drop · ◀▶▲▼ move · ${Say.key(ThorButton.L1)} ${Say.key(ThorButton.R1)} page · " +
            "${Say.keyMenu(ThorButton.B)} cancel"
        !onCell -> "${Say.keyMenu(ThorButton.B)} done"
        onFree -> "${Say.keyMenu(ThorButton.A)} add here · ${Say.keyMenu(ThorButton.B)} done"
        else -> "${Say.keyMenu(ThorButton.A)} lift · " + (if (hasOptions) "${Say.keyMenu(ThorButton.X)} size · " else "") +
            "${Say.keyMenu(ThorButton.Y)} remove · ${Say.keyMenu(ThorButton.B)} done"
    }
}

/** Arrange's one key rule (SPEC 3.2): what a key does, from what is under the focus. Pure (ArrangeKeysTest). */
internal object ArrangeKeys {
    enum class Key { A, B, X, Y, L1, R1, UP, DOWN, LEFT, RIGHT }
    sealed interface Act {
        object Lift : Act; object Drop : Act; object Cancel : Act; object Done : Act; object Options : Act
        object Remove : Act; object Add : Act; object None : Act
        data class Step(val dCol: Int, val dRow: Int) : Act
        data class Carry(val dir: Int) : Act
        data class Page(val dir: Int) : Act
    }

    /** [lifted]: something is lifted (the focus is on it); [onFreeCell]: the focus is on an empty spot; [hasOptions]: the
     *  widget under the focus has more than one size, or options of its own. None = not taken (the D-pad moves the focus). */
    fun act(key: Key, lifted: Boolean, onFreeCell: Boolean, hasOptions: Boolean): Act {
        if (lifted) return when (key) {
            Key.A -> Act.Drop
            Key.B -> Act.Cancel
            Key.UP -> Act.Step(0, -1)
            Key.DOWN -> Act.Step(0, 1)
            Key.LEFT -> Act.Step(-1, 0)
            Key.RIGHT -> Act.Step(1, 0)
            Key.L1 -> Act.Carry(-1)
            Key.R1 -> Act.Carry(1)
            Key.X, Key.Y -> Act.None
        }
        return when (key) {
            Key.A -> if (onFreeCell) Act.Add else Act.Lift
            Key.B -> Act.Done
            Key.X -> if (!onFreeCell && hasOptions) Act.Options else Act.None
            Key.Y -> if (onFreeCell) Act.None else Act.Remove
            Key.L1 -> Act.Page(-1)
            Key.R1 -> Act.Page(1)
            Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT -> Act.None
        }
    }

    /** b3w (device pass V, C3): A while a widget is lifted drops it, wherever the focus is: the window takes it, as it takes
     *  L1 / R1 (after a carry the focus could be lost with the old page, and A dropped nothing). Not under a sheet: its A. */
    fun windowTakesA(lifted: Boolean, sheetUp: Boolean): Boolean = lifted && !sheetUp

    /** b3w: the lifted widget holds the focus (the D-pad steps it, A drops it). It asks for it while it has it not (carried
     *  by L1 / R1 it is a new node on the new page), only on the page in view (a page sliding out never takes it back),
     *  unless a sheet is over the panel. */
    fun claimsFocus(lifted: Boolean, inView: Boolean, holds: Boolean, sheetUp: Boolean): Boolean =
        lifted && inView && !holds && !sheetUp

    /** A widget has options worth X: more than one size, or Details (its look, readouts, On every page). */
    fun hasOptions(cellId: String): Boolean = WidgetCatalog.sizes(cellId).size > 1 || cellId == DETAILS_ID

    const val DETAILS_ID = "w.details"
}

/** The page row's names, or the page in view's name and a dot per page (pure). */
internal object PageRowFit {
    /** Every page name fits in [room] (their [widths] and a [gap] between each two). */
    fun showNames(room: Float, widths: List<Float>, gap: Float): Boolean =
        widths.sum() + gap * (widths.size - 1).coerceAtLeast(0) <= room
}

/** A swipe on the page area (pure). */
internal object PanelSwipeRules {
    /** -1 = the previous page (a swipe to the right), +1 = the next one, 0 = none: a page change at [PanelDims.SWIPE_DP] or
     *  at [PanelDims.SWIPE_VELOCITY_DPS] in the drag's own direction. */
    fun page(dxDp: Float, vxDps: Float): Int {
        if (dxDp == 0f) return 0
        val dir = if (dxDp < 0) 1 else -1
        val far = kotlin.math.abs(dxDp) >= PanelDims.SWIPE_DP
        val fast = kotlin.math.abs(vxDps) >= PanelDims.SWIPE_VELOCITY_DPS && (vxDps < 0) == (dxDp < 0)
        return if (far || fast) dir else 0
    }
}

/** Where a cell is in the grid (its layout id). */
private data class GridSpot(val col: Int, val row: Int, val w: Int, val h: Int)

/** The grid's measures in px (from the page area). */
internal class GridGeo(val cellW: Float, val cellH: Float, val gap: Float) {
    fun x(col: Int) = col * (cellW + gap)
    fun y(row: Int) = row * (cellH + gap)
    fun w(size: CellSize) = size.w * cellW + (size.w - 1) * gap
    fun h(size: CellSize) = size.h * cellH + (size.h - 1) * gap
}

/** A free spot of a page (Arrange's "+" and the Add list's hole). */
internal data class Spot(val col: Int, val row: Int) { val key: String get() = "free:$col,$row" }

/** What a controller lift holds: the widget, the page it was on and the panel before it (B puts it back). */
internal data class Lift(val id: String, val page: Int, val before: PanelLayout)

/** The paged panel's state for one opening (Compose state). */
internal class PanelUi {
    var arranging by mutableStateOf(false)
    var lift by mutableStateOf<Lift?>(null)
    var working by mutableStateOf<PanelLayout?>(null)
    var addAt by mutableStateOf<Spot?>(null)
    var options by mutableStateOf<String?>(null)
    var topRow by mutableStateOf(false)
    var details by mutableStateOf(false)
    var choose by mutableStateOf(false)
    /** b3x: Details' "What it shows…" sheet, opened from its options, was closed: the options show again, the focus on that
     *  button. The options stay [options] (not drawn) while it is open: B closes the top sheet only. */
    var backToOptions by mutableStateOf(false)
    /** The Add list's focused choice, drawn in the hole on the panel. */
    var preview by mutableStateOf<PanelCell?>(null)
    /** The key of the cell to focus after the next layout. */
    var focusTo by mutableStateOf<String?>(null)
    /** The key of the cell that has the focus (null = none, or the page row). */
    var focused by mutableStateOf<String?>(null)
    var inRow by mutableStateOf(false)
    /** A touch drag going on. */
    var drag by mutableStateOf<ArrangeDrag?>(null)
    val sheetOpen: Boolean get() = addAt != null || options != null || topRow || details || choose ||
        PanelShortcuts.pairsOpen || PanelShortcuts.shotAskOpen || ClusterTune.listOpen
}

/**
 * The new panel (SPEC 2): the page row, then the page in view (only its widgets are composed), the pinned Details over the
 * page area, the sheets, Arrange's layers, the guide last.
 */
@Composable
internal fun PagedPanel(first: FocusRequester, header: FocusRequester, close: () -> Unit, takes: Boolean, sheet: Boolean) {
    val ctx = LocalContext.current
    val g = LocalGlass.current
    val ui = remember { PanelUi() }
    // final review: a sheet a widget opens (the level sheet, Details, the pairs, the screenshot's: the window's GlassSheets)
    // counts as open too, for L1 / R1 and the guide's B
    val host = app.wayfinder.ui.LocalSheetHost.current
    fun sheetUp(): Boolean = ui.sheetOpen || host?.sheets?.isNotEmpty() == true
    // the guide (SPEC 10): seen once finished or left
    val tour = remember { PanelTourState(onSeen = { PanelTour.markSeen(ctx) }) }
    val touch = app.wayfinder.ui.InputMode.lastWasTouch || !takes
    // the panel's ONE sampler (SPEC 2.1), for the page row, every widget and the Add list
    val stats = rememberPanelStats()
    val saved = PanelPages.layout
    val layout = ui.working ?: saved
    val pageCount = layout.pages.size
    val page = PanelPages.page.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val blocked = PanelGridRules.blocked(layout)
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(key: String) = reqs.getOrPut(key) { FocusRequester() }
    val targets = remember { HashMap<String, LayoutCoordinates>() }
    val overGame = remember { ForegroundAppService.panelApp()?.let { GameApps.isGame(ctx, it) } == true }

    fun pill(text: String) = panelPill(text)
    fun save(next: PanelLayout) { if (next != PanelPages.layout) PanelPages.set(ctx, next) }
    fun goPage(i: Int) {
        if (i !in 0 until pageCount || i == page) return
        PanelPages.setPage(ctx, i)
        tour.note(PanelTourRules.Event.PAGE)
        if (!ui.inRow) ui.focusTo = FOCUS_FIRST
    }
    fun startArrange() {
        if (ui.arranging) return
        ui.arranging = true
        tour.note(PanelTourRules.Event.ARRANGE)
        // b3x (device pass W, guide step 3): the cell in focus becomes Arrange's layer (a new node): the focus stays on it.
        // b3zc W09: from the header's Arrange (it becomes Done) the first cell, as after a page change (the ring sat on Done)
        ui.focusTo = PanelFocusRules.arrangeFocus(ui.focused, ui.inRow)
    }
    fun cancelLift() {
        val l = ui.lift ?: return
        ui.working = null; ui.lift = null
        if (l.page != page) PanelPages.setPage(ctx, l.page)
        ui.focusTo = l.id
    }
    fun done() {
        cancelLift()
        ui.addAt = null; ui.options = null; ui.topRow = false; ui.preview = null
        // b3x: the store's one rule, also run when the panel closes in Arrange (and at every load)
        PanelPages.dropEmptyPages(ctx)
        ui.arranging = false
        tour.note(PanelTourRules.Event.DONE)
        ui.focusTo = FOCUS_HEADER
    }
    val arrange = ArrangeActions(
        lift = { id -> val now = PanelPages.layout; ui.lift = Lift(id, page, now); ui.working = now; ui.focusTo = id },
        drop = {
            val w = ui.working; val l = ui.lift
            ui.working = null; ui.lift = null
            if (w != null && l != null) { if (w != l.before) { save(w); tour.note(PanelTourRules.Event.MOVE) } }
            // b3x: the focus stays on the dropped widget
            if (l != null) ui.focusTo = l.id
        },
        cancel = { cancelLift() },
        step = { id, dc, dr ->
            val w = ui.working ?: saved
            val p = w.pages.getOrNull(page)
            val moved = p?.let { PanelGridRules.step(it, id, dc, dr, PanelGridRules.blocked(w)) }
            if (moved == null) pill(PanelWords.NO_ROOM) else ui.working = PanelGridRules.withPage(w, page, moved)
        },
        carry = { id, dir ->
            val w = ui.working ?: saved
            val c = PanelGridRules.carry(w, page, id, dir)
            when {
                c != null -> {
                    ui.working = c.layout
                    // final review: the page in view follows the working copy (a carry past the last page made a new one)
                    if (c.page != page) PanelPages.setPage(ctx, c.page, c.layout.pages.size)
                    ui.focusTo = id
                }
                dir > 0 && page + 1 >= w.pages.size && w.pages.size >= PanelGridRules.MAX_PAGES -> pill(PanelWords.FOUR_PAGES)
                dir < 0 && page == 0 -> {}
                else -> pill(PanelWords.NO_ROOM_OTHERS)
            }
        },
        remove = { id ->
            val now = PanelPages.layout
            val at = now.find(id)?.second
            save(PanelGridRules.remove(now, id))
            tour.note(PanelTourRules.Event.ADD_REMOVE)
            ui.focusTo = at?.let { Spot(it.col, it.row).key } ?: FOCUS_FIRST
        },
        // one of Arrange's sheets at a time (final review: on the top screen a hidden one queued behind the other)
        options = { id -> ui.addAt = null; ui.preview = null; ui.topRow = false; ui.backToOptions = false; ui.options = id },
        add = { spot -> ui.options = null; ui.topRow = false; ui.addAt = spot },
        page = { dir -> goPage(page + dir) },
        done = { done() },
        place = { p, next ->
            val l = PanelPages.layout
            if (p in l.pages.indices) { save(PanelGridRules.withPage(l, p, next)); tour.note(PanelTourRules.Event.MOVE) }
        },
        carryTouch = { id, dir ->
            val l = PanelPages.layout
            val from = l.find(id)?.first ?: page
            val c = if (from < 0) null else PanelGridRules.carry(l, from, id, dir)
            when {
                c != null -> {
                    save(c.layout); tour.note(PanelTourRules.Event.MOVE)
                    PanelPages.setPage(ctx, c.page.coerceIn(0, c.layout.pages.lastIndex)); ui.focusTo = id
                }
                dir > 0 && from + 1 >= l.pages.size && l.pages.size >= PanelGridRules.MAX_PAGES -> pill(PanelWords.FOUR_PAGES)
                dir < 0 && from == 0 -> {}
                else -> pill(PanelWords.NO_ROOM_OTHERS)
            }
        },
        stepNow = { id, dc, dr ->
            val l = PanelPages.layout
            val p = l.find(id)?.first ?: -1
            val moved = if (p < 0) null else PanelGridRules.step(l.pages[p], id, dc, dr, PanelGridRules.blocked(l))
            if (moved == null || p < 0) pill(PanelWords.NO_ROOM) else { save(PanelGridRules.withPage(l, p, moved)); tour.note(PanelTourRules.Event.MOVE) }
        },
    )

    // the Hub's buttons (SPEC 2.6): at the opening, and while open
    val start = remember { QuickPanelWindow.takeStart() }
    LaunchedEffect(Unit) {
        when (start) {
            PanelStart.ARRANGE -> startArrange()
            else -> {}
        }
        // the guide (SPEC 10.2): asked, or the first openings on no game
        if (PanelPages.ON) when (val s = PanelTourRules.atOpen(PanelTour.seen(ctx), start == PanelStart.TOUR, overGame, PanelTour.starts(ctx))) {
            // b3x (device pass V, O-V4): only a run the guide started by itself counts toward the cap (Show me how is free)
            PanelTourRules.Start.RUN -> { if (PanelTourRules.counts(s, asked = start == PanelStart.TOUR)) PanelTour.countStart(ctx); tour.begin() }
            // final review: an offer is not counted (three openings over games used up the guide before it ever ran)
            PanelTourRules.Start.OFFER -> tour.offered = true
            PanelTourRules.Start.NONE -> {}
        }
    }
    val asked = QuickPanelWindow.request
    LaunchedEffect(asked) {
        when (asked) {
            PanelStart.ARRANGE -> startArrange()
            PanelStart.TOUR -> tour.begin()       // asked: never counted (PanelTourRules.counts)
            else -> {}
        }
        if (asked != null) QuickPanelWindow.request = null
    }

    // L1 / R1 (SPEC 2.4) and Start (SPEC 10.4), read by the window before its own handling
    val shoulder by rememberUpdatedState<(Int) -> Boolean>({ dir ->
        when {
            sheetUp() -> false
            ui.lift != null -> { arrange.carry(ui.lift!!.id, dir); true }
            else -> { goPage(page + dir); true }
        }
    })
    val startKey by rememberUpdatedState<() -> Boolean>({ if (tour.running) { tourNext(tour, ui, ::startArrange, ::done); true } else false })
    // b3w (device pass V, C3): A with a widget lifted drops it wherever the focus is ([go]: its release, else only "taken")
    val dropKey by rememberUpdatedState<(Boolean) -> Boolean>({ go ->
        ArrangeKeys.windowTakesA(ui.lift != null, sheetUp()).also { if (it && go) arrange.drop() } })
    // a swipe on the page area (SPEC 2.4): in Arrange too while nothing is lifted or dragged (a touch's only plain way across);
    // read when it ends (its gesture outlives this composition's page)
    val swipe by rememberUpdatedState<(Int) -> Unit>({ dir ->
        if (!sheetUp() && (!ui.arranging || (ui.lift == null && ui.drag == null))) goPage(page + dir) })
    DisposableEffect(Unit) {
        PanelKeys.shoulder = { shoulder(it) }
        PanelKeys.start = { startKey() }
        PanelKeys.drop = { dropKey(it) }
        onDispose {
            PanelKeys.shoulder = null; PanelKeys.start = null; PanelKeys.drop = null
            // closed with something lifted: its page is remembered (a carry's new page is never saved)
            ui.lift?.let { PanelPages.setPage(ctx, it.page) }
            // b3x (device pass W): closed in Arrange (the AYN button, Home, the screen off, the service stopping): Arrange ends
            // as at Done, the empty pages go (a carry back left one: it came back as "Page 3" with nothing on it)
            if (ui.arranging) PanelPages.dropEmptyPages(ctx)
        }
    }

    // the focus (SPEC 2.4): at the opening (only when it takes the controller), after a page change, after Done
    val cells = layout.pages.getOrNull(page)?.cells.orEmpty()
    val firstKey = PanelFocusRules.firstStop(cells) { it.isShortcut || it.name !in WidgetCatalog.DISPLAY_ONLY }
    LaunchedEffect(Unit) {
        if (PanelRules.focusOnOpen(takes)) {
            val f = firstKey?.let { req(it) }
            if (f == null || !f.requestAfterLayout()) header.requestAfterLayout()
        }
    }
    // b3x (device pass W, I2 / C8): the ask is cleared AFTER its request (ShortcutGridEditor's way). Cleared first, that
    // write changed this effect's key: the next frame restarted it and cancelled the request before it ran, so after a page
    // change, Done from a cell, a cancelled carry or an Add the focus stayed on a node that then left (no ring; A only gave
    // the window's fallback focus to the first cell). A page change during the request asks again on the new page
    LaunchedEffect(ui.focusTo, page) {
        val k = ui.focusTo ?: return@LaunchedEffect
        if (PanelRules.focusOnOpen(takes) || !app.wayfinder.ui.InputMode.lastWasTouch) {
            val target = when (k) {
                FOCUS_HEADER -> header
                FOCUS_FIRST -> (if (ui.arranging) PanelFocusRules.firstStop(cells) { true } else firstKey)?.let { req(it) }
                else -> req(k)
            }
            if (target == null || !target.requestAfterLayout()) header.requestAfterLayout()
        }
        if (ui.focusTo == k) ui.focusTo = null
    }

    // the top screen's side area (SPEC 2.5): the window spans the screen while side content shows
    val sideWanted = sheet && (ui.addAt != null || (ui.options != null && !ui.choose) || ui.topRow || tour.running)
    // final review: on the top screen the side content waits for the wide window (it flashed in the panel for a frame);
    // drawn in the panel only on the bottom screen, or when the window couldn't be widened
    var wideFailed by remember { mutableStateOf(false) }
    LaunchedEffect(sideWanted) { wideFailed = !QuickPanelWindow.setWide(sideWanted) && sideWanted }
    DisposableEffect(Unit) { onDispose { QuickPanelWindow.setWide(false) } }
    // 1.5-beta4 (GitHub #156): ClusterTune's first answer never opens its list over a sheet or while arranging
    DisposableEffect(ui) {
        val busy = { sheetUp() || ui.arranging }
        ClusterTune.panelBusy = busy
        onDispose { if (ClusterTune.panelBusy === busy) ClusterTune.panelBusy = null }
    }
    val wide = sheet && QuickPanelWindow.wide
    val inPanel = !sheet || (wideFailed && !wide)

    CompositionLocalProvider(LocalPanelStats provides stats, LocalPanelSheet provides sheet) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideW = (maxWidth - QuickPanelWindow.SHEET_DP.dp).coerceAtLeast(0.dp)
        // the panel: the whole window, or (wide) its right 540 dp; one call site, so nothing in it is built again
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().then(if (wide) Modifier.width(QuickPanelWindow.SHEET_DP.dp) else Modifier.fillMaxWidth())) {
        GlassScreen(span = app.wayfinder.ui.AuroraSpan.BOTTOM) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { targets[TARGET_ROOT] = it }) {
            Column(Modifier.fillMaxSize().padding(horizontal = PanelGeometry.PAD_H.dp, vertical = PanelGeometry.PAD_V.dp),
                verticalArrangement = Arrangement.spacedBy(PanelDims.GAP_DP.dp)) {
                // final review: in the page row no cell has the focus (the key line and the guide's ring then say the row's)
                Box(Modifier.fillMaxWidth().height(PanelDims.PAGE_ROW_DP.dp).onFocusChanged {
                    ui.inRow = it.hasFocus; if (it.hasFocus) ui.focused = null }) {
                    PanelPageRow(layout, page, ui, takes, touch, header, close, stats,
                        // a page name tapped beside the top screen's Add list or options: they are this page's, they close
                        onPage = { if (it != page) { ui.addAt = null; ui.preview = null; ui.options = null }; goPage(it) },
                        onArrange = { if (ui.arranging) done() else startArrange() },
                        onTopRow = { ui.addAt = null; ui.options = null; ui.preview = null; ui.topRow = true },
                        chip = tour.offered && !tour.running, onChip = { tour.offered = false; tour.begin() }, targets = targets)
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)
                    .onGloballyPositioned { targets[TARGET_PAGE] = it }
                    .pageSwipe { swipe(it) }) {
                    val density = LocalDensity.current
                    val geo = with(density) {
                        val gap = PanelDims.GAP_DP.dp.toPx()
                        GridGeo((maxWidth.toPx() - gap * (PanelGridRules.COLS - 1)) / PanelGridRules.COLS,
                            PanelGeometry.rowHeight(maxHeight.value).dp.toPx(), gap)
                    }
                    val widthPx = with(density) { maxWidth.toPx() }
                    AnimatedContent(page, label = "page", transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        slideInHorizontally(tween(PanelDims.PAGE_ANIM_MS)) { it / 5 * dir } togetherWith
                            slideOutHorizontally(tween(PanelDims.PAGE_ANIM_MS)) { -it / 5 * dir }
                    }) { p ->
                        val shown = (ui.working ?: PanelPages.layout).let { l -> l.pages.getOrNull(p) }
                        if (shown != null) PageGrid(shown, p, geo, widthPx, ui, arrange, blocked, close, ::req, targets, tour, header)
                    }
                    // Details "On every page": drawn over the page area, still while pages slide
                    layout.pinned?.let { pin ->
                        GridLayer(geo) {
                            key(pin.id) {
                                Box(Modifier.layoutId(GridSpot(pin.col, pin.row, pin.size.w, pin.size.h))) {
                                    PanelCellView(pin, page, ui, arrange, close, ::req, targets, pinned = true, header = header)
                                }
                            }
                        }
                    }
                }
            }
            // the sheets, as today's panel (SPEC 2.1)
            if (ui.details) DetailsSheet(choose = false) { ui.details = false }
            // b3x (device passes V / W): opened from Details' options, it closes back to them (B closes the top sheet only)
            if (ui.choose) DetailsSheet(choose = true) { ui.choose = false; if (ui.options == null) ui.focusTo = ArrangeKeys.DETAILS_ID else ui.backToOptions = true }
            if (PanelShortcuts.pairsOpen) PanelPairsDialog(close) { PanelShortcuts.pairsOpen = false }
            if (PanelShortcuts.shotAskOpen) PanelShotSheet(close) { PanelShortcuts.shotAskOpen = false }
            // 1.5-beta4 (GitHub #156): the ClusterTune tile's list
            if (ClusterTune.listOpen) PanelClusterTuneSheet { ClusterTune.listOpen = false }
            // Arrange (SPEC 3): B leaves it; with something lifted B puts it back (a layer deeper)
            app.wayfinder.ui.BackLayer(enabled = ui.arranging, onBack = { done() }) {
                app.wayfinder.ui.BackLayer(enabled = ui.lift != null, onBack = { cancelLift() }) {
                    if (inPanel) ArrangeSheets(ui, layout, page, blocked, sideArea = false, close = close, stats = stats,
                        onAdded = { tour.note(PanelTourRules.Event.ADD_REMOVE) }, draw = { c -> PanelCellBody(c, close, ui) })
                }
            }
            // the guide, last: its card and its target's ring, its B layer above all of the panel's (SPEC 10)
            if (tour.running && inPanel && ui.addAt == null && ui.options == null && !ui.topRow) PanelTourLayer(tour, layout, ui, sheetSide = false, touch = touch, targets = targets,
                onNext = { tourNext(tour, ui, ::startArrange, ::done) }, onLeave = { tourLeave(tour, ui, ::cancelLift, ::done) })
            if (PanelTourRules.ringShown(tour.running, sheetOpen = ui.addAt != null || ui.options != null || ui.topRow)) PanelTourRing(tour, ui, targets)
        }
        }
        }
        // the side area of the top screen (wide): the Add list, the options, the Top row options or the guide's card
        if (wide) Box(Modifier.align(Alignment.CenterStart).width(sideW).fillMaxHeight()) {
            app.wayfinder.ui.BackLayer(enabled = ui.arranging, onBack = { done() }) {
                app.wayfinder.ui.BackLayer(enabled = ui.lift != null, onBack = { cancelLift() }) {
                    ArrangeSheets(ui, layout, page, blocked, sideArea = true, close = close, stats = stats,
                        onAdded = { tour.note(PanelTourRules.Event.ADD_REMOVE) }, draw = { c -> PanelCellBody(c, close, ui) })
                }
            }
            if (tour.running && ui.addAt == null && ui.options == null && !ui.topRow) PanelTourLayer(tour, layout, ui, sheetSide = true, touch = touch,
                targets = targets, onNext = { tourNext(tour, ui, ::startArrange, ::done) },
                onLeave = { tourLeave(tour, ui, ::cancelLift, ::done) })
        }
    }
    }
    // the guide's B: above every layer of the panel (a depth no sheet reaches), but only on the bare panel or Arrange (final
    // review: a B meant to cancel a lift or close a sheet ended the guide; those take it first, as anywhere else)
    if (tour.running) CompositionLocalProvider(app.wayfinder.ui.LocalBackDepth provides TOUR_BACK_DEPTH) {
        app.wayfinder.ui.BackLayer(enabled = ui.lift == null && !sheetUp(), onBack = { tourLeave(tour, ui, ::cancelLift, ::done) })
    }
    @Suppress("UNUSED_EXPRESSION") first
}

/** Focus keys that are not cells. */
internal const val FOCUS_HEADER = "focus:header"
internal const val FOCUS_FIRST = "focus:first"
/** The guide's targets: the page names, Arrange (Done in Arrange), the page area, the panel's root. */
internal const val TARGET_NAMES = "target:names"
internal const val TARGET_ARRANGE = "target:arrange"
internal const val TARGET_PAGE = "target:page"
internal const val TARGET_ROOT = "target:root"
/** The guide's Back layer: deeper than any sheet the panel opens. */
internal const val TOUR_BACK_DEPTH = 1_000

/** The guide's Next: the Arrange step turns Arrange on itself; the last step ends Arrange and the guide. */
private fun tourNext(tour: PanelTourState, ui: PanelUi, startArrange: () -> Unit, done: () -> Unit) {
    when (tour.current()) {
        PanelTourRules.Step.ARRANGE -> { if (!ui.arranging) startArrange(); tour.advance() }
        PanelTourRules.Step.DONE -> { if (ui.arranging) done() else tour.finish() }
        else -> tour.advance()
    }
}

/** B or Leave: the guide ends (seen), a lifted widget goes back, Arrange stays as it is (the last step: ends it, its task). */
private fun tourLeave(tour: PanelTourState, ui: PanelUi, cancelLift: () -> Unit, done: () -> Unit) {
    val last = tour.current() == PanelTourRules.Step.DONE
    cancelLift()
    ui.addAt = null; ui.options = null; ui.topRow = false; ui.preview = null
    tour.finish()
    if (last && ui.arranging) done()
}

/** The actions Arrange's layers call (one place for the rules, SPEC 3.2). */
internal class ArrangeActions(
    val lift: (String) -> Unit,
    val drop: () -> Unit,
    val cancel: () -> Unit,
    /** A lifted widget one cell over (the working copy). */
    val step: (String, Int, Int) -> Unit,
    /** A lifted widget to the page before / after (the working copy). */
    val carry: (String, Int) -> Unit,
    val remove: (String) -> Unit,
    val options: (String) -> Unit,
    val add: (Spot) -> Unit,
    val page: (Int) -> Unit,
    val done: () -> Unit,
    /** A touch drop: page [Int] as the preview shows it (saved). */
    val place: (Int, PanelPage) -> Unit,
    /** A widget carried by touch (the edge hold) or TalkBack: saved at once, the page follows. */
    val carryTouch: (String, Int) -> Unit,
    /** TalkBack's moves: one cell over, saved at once. */
    val stepNow: (String, Int, Int) -> Unit,
)

/** A horizontal swipe on the page area that no child took (a slider keeps its own drags): the page before or after. */
private fun Modifier.pageSwipe(onPage: (Int) -> Unit): Modifier = this.pointerInput(Unit) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var swiping = false
        var taken = false
        var last = down.position
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Final)
            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
            if (!ch.pressed) { last = ch.position; break }
            if (!swiping && ch.isConsumed) { taken = true }
            tracker.addPosition(ch.uptimeMillis, ch.position)
            last = ch.position
            val d = ch.position - down.position
            if (!taken && !swiping && kotlin.math.abs(d.x) > slop && kotlin.math.abs(d.x) > kotlin.math.abs(d.y)) swiping = true
            // swiping: the move is the page's (a tile under the finger no longer takes the tap)
            if (swiping) ch.consume()
        }
        if (swiping && !taken) {
            val dxDp = (last.x - down.position.x) / density
            val vxDps = tracker.calculateVelocity().x / density
            val dir = PanelSwipeRules.page(dxDp, vxDps)
            if (dir != 0) onPage(dir)
        }
    }
}

/** A grid of whole cells: each child carries its [GridSpot] as its layout id. */
@Composable
private fun GridLayer(geo: GridGeo, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, c ->
        val placed = measurables.map { m ->
            val s = m.layoutId as GridSpot
            val w = (s.w * geo.cellW + (s.w - 1) * geo.gap).toInt().coerceAtLeast(0)
            val h = (s.h * geo.cellH + (s.h - 1) * geo.gap).toInt().coerceAtLeast(0)
            m.measure(androidx.compose.ui.unit.Constraints.fixed(w, h)) to s
        }
        layout(c.maxWidth, c.maxHeight) {
            placed.forEach { (p, s) -> p.place(geo.x(s.col).toInt(), geo.y(s.row).toInt()) }
        }
    }
}

/** One page: its cells (keyed by id: a moved one is the same node), Arrange's free spots, the Add list's hole preview. */
@Composable
private fun PageGrid(pageData: PanelPage, p: Int, geo: GridGeo, widthPx: Float, ui: PanelUi, arrange: ArrangeActions,
                     blocked: Set<Int>, close: () -> Unit, req: (String) -> FocusRequester,
                     targets: HashMap<String, LayoutCoordinates>, tour: PanelTourState, header: FocusRequester? = null) {
    val g = LocalGlass.current
    // final review: a drag's every move changes ui.drag; only what it changes here is read (the preview when its target
    // changes, the dragged id at its start and end), so the page is not built again at each move
    val dragPreview by remember(p) { derivedStateOf { ui.drag?.takeIf { it.page == p }?.preview } }
    val dragId by remember { derivedStateOf { ui.drag?.id } }
    val cells = (dragPreview ?: pageData).cells
    // the page's one tile map (today's TilesGrid closure): only when it has shortcuts (or the Add list's hole shows one)
    val tiles = rememberPanelTiles(close, need = pageData.cells.any { it.isShortcut } || ui.preview?.isShortcut == true)
    CompositionLocalProvider(LocalPageTiles provides tiles) {
    Box(Modifier.fillMaxSize()) {
        if (!ui.arranging && cells.isEmpty() && pageData.cells.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(PanelWords.EMPTY_PAGE, color = g.textTertiary, style = MaterialTheme.typography.bodyMedium)
        }
        GridLayer(geo) {
            if (ui.arranging) {
                val free = PanelGridRules.free(PanelPage(pageData.name, cells), blocked)
                val hole = ui.preview?.takeIf { ui.addAt != null }
                for (i in free.indices) if (free[i]) {
                    val spot = Spot(i % PanelGridRules.COLS, i / PanelGridRules.COLS)
                    if (hole != null && hole.covers(spot.col, spot.row)) continue
                    key(spot.key) {
                        Box(Modifier.layoutId(GridSpot(spot.col, spot.row, 1, 1))) {
                            FreeCellLayer(spot, ui, arrange, req(spot.key), targets)
                        }
                    }
                }
                // the Add list's focused choice, live at its real size in the hole (inert: a touch layer over it takes every
                // touch, as a cell's in Arrange; final review: a tap on a Sleep or Wi-Fi preview acted)
                if (hole != null) key("preview:" + hole.id) {
                    Box(Modifier.layoutId(GridSpot(hole.col, hole.row, hole.size.w, hole.size.h)).alpha(PREVIEW_ALPHA)) {
                        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                            CompositionLocalProvider(LocalCellSize provides hole.size, LocalArranging provides true) {
                                PanelCellBody(hole, close, ui)
                            }
                        }
                        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
                    }
                }
            }
            for (c in cells) key(c.id) {
                Box(Modifier.layoutId(GridSpot(c.col, c.row, c.size.w, c.size.h))
                    .zIndex(if (ui.lift?.id == c.id || dragId == c.id) 1f else 0f)) {
                    PanelCellView(c, p, ui, arrange, close, req, targets, pinned = false, geo = geo, widthPx = widthPx, tour = tour, header = header)
                }
            }
        }
    }
    }
}

/** How strongly the Add list's preview shows in its hole. */
private const val PREVIEW_ALPHA = 0.85f

/** One cell: the widget or shortcut as it looks; in Arrange its one focusable layer on top (PanelArrangeInPlace.kt). */
@Composable
private fun PanelCellView(cell: PanelCell, page: Int, ui: PanelUi, arrange: ArrangeActions, close: () -> Unit,
                          req: (String) -> FocusRequester, targets: HashMap<String, LayoutCoordinates>, pinned: Boolean,
                          geo: GridGeo? = null, widthPx: Float = 0f, tour: PanelTourState? = null, header: FocusRequester? = null) {
    CompositionLocalProvider(LocalCellSize provides cell.size, LocalArranging provides ui.arranging) {
        // b3y (T05): Up out of a first-row cell lands on Arrange (the header requester) on every page; Up inside a tall cell
        // (a control above in the same widget) stays Compose's own. Focus changes are synchronous, so nothing moves on screen
        val fm = androidx.compose.ui.platform.LocalFocusManager.current
        var inside by remember { mutableStateOf(false) }
        if (ui.arranging) ArrangeCellLayer(cell, page, ui, arrange, req(cell.id), targets, pinned, geo, widthPx) {
            PanelCellBody(cell, close, ui)
        }
        else Box(Modifier.fillMaxSize()
            // (onKeyEvent: after the cell's own controls, so one that uses Up itself keeps it)
            .onKeyEvent { e ->
                if (header == null || cell.row != 0 || e.key != androidx.compose.ui.input.key.Key.DirectionUp) return@onKeyEvent false
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                if (PanelGridRules.upToHeader(cell.row, leftCell = !inside)) runCatching { header.requestFocus() }
                true
            }
            .onFocusChanged { inside = it.hasFocus; if (it.hasFocus) ui.focused = cell.id }
            .onGloballyPositioned { targets["cell:" + cell.id] = it }
            .focusRequester(req(cell.id)).focusGroup()) {
            PanelCellBody(cell, close, ui)
        }
    }
    @Suppress("UNUSED_EXPRESSION") tour
}

/**
 * What a cell draws (SPEC 2.2): a shortcut's tile (dimmed with its reason when it can't act now), the old cards in their
 * cells, every other widget by [PanelWidgetBody]. Inert while arranging (the cell's layer takes the keys and the touch).
 */
@Composable
internal fun PanelCellBody(cell: PanelCell, close: () -> Unit, ui: PanelUi) {
    val ctx = LocalContext.current
    val arranging = LocalArranging.current
    val fill = Modifier.fillMaxSize()
    var tick by remember { mutableIntStateOf(0) }
    val after: (Long, () -> Unit) -> Unit = { ms, block -> close(); ForegroundAppService.later(ms, block) }
    val refresh: (Long) -> Unit = { ms -> ForegroundAppService.later(ms) { tick++ } }
    if (cell.isShortcut) {
        @Suppress("UNUSED_EXPRESSION") tick
        // the page's one map; a cell drawn elsewhere (the Add list, the pinned layer) reads its own
        val t = (LocalPageTiles.current ?: PanelShortcuts.tiles(ctx, close, after, refresh))[cell.name] ?: return
        val why = PanelShortcuts.blocked(cell.name)
        // b3zc W16: dimmed for the screens, its value says why ("Needs two screens", "On a TV"), not "Top screen · stays"
        val shown = if (why == null) t else PanelTile(t.icon, t.label,
            ShortcutReasons.tileValue(why, PanelShortcuts.uiLayout(), PanelShortcuts.uiPanel()) ?: t.value, t.on, t.pkg, disabled = true,
            action = { panelPill(why) })
        TileView(shown, fill)
        return
    }
    val screens = remember { FocusRequester() }
    when (cell.name) {
        "now" -> NowPlaying(showEmpty = true, modifier = fill)
        // 1.5-beta2 (GitHub #139): on a TV or monitor the Thor's screens are Dock's: dimmed, a press says why
        // GitHub #153: with one screen too (a dock that leaves both screens lit keeps it: two screens beside the TV)
        "screens" -> PanelShortcuts.uiLayout().let { layout ->
            if (layout == ScreenLayout.TWO) ScreenModeCard(screens, close, modifier = fill)
            else (if (layout == ScreenLayout.ONE) ScreenWords.NEEDS_TWO else PanelWords.DOCKED_SCREENS).let { why ->
                FocusableGlass(onClick = { panelPill(why) }, modifier = fill, radius = Radii.Card, strong = false) {
                    CellNoticeBody(PanelWords.SCREENS, why)
                }
            }
        }
        "media" -> MediaCard(live = !arranging, modifier = fill)
        "details" -> DetailsCard(open = { ui.details = true }.takeUnless { arranging })
        "fps" -> FpsCard((::toggleFpsCounter).takeUnless { arranging })
        "levels" -> LevelsWidget(cell.size)
        else -> PanelWidgetBody(cell.name, cell.size, WidgetEnv(close = close, after = after, refresh = refresh,
            openDetails = { ui.details = true }, openPairs = { PanelShortcuts.pairsOpen = true }))
    }
}

/** A cell that has nothing of its own to show now: its name and a line, dimmed. */
@Composable
internal fun CellNotice(title: String, line: String, modifier: Modifier = Modifier.fillMaxSize()) {
    GlassPanel(modifier, radius = Radii.Card) { CellNoticeBody(title, line) }
}

@Composable
private fun CellNoticeBody(title: String, line: String) {
    val g = LocalGlass.current
    Column(Modifier.fillMaxSize().alpha(NOTICE_ALPHA).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
        Text(title, color = g.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(line, color = g.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private const val NOTICE_ALPHA = 0.6f

/**
 * The page row (SPEC 2.3), with every duty of today's header: the page names (or the name and dots), L1 / R1 badges while a
 * controller drives, the numbers at the top, the clock, Arrange (the focus fallback), the compass and close. In Arrange:
 * the names, the key line, the clock as a chip (the Top row options) and Done.
 */
@Composable
private fun PanelPageRow(layout: PanelLayout, page: Int, ui: PanelUi, takes: Boolean, touch: Boolean, header: FocusRequester,
                         close: () -> Unit, stats: PanelStats, onPage: (Int) -> Unit, onArrange: () -> Unit,
                         onTopRow: () -> Unit, chip: Boolean, onChip: () -> Unit,
                         targets: HashMap<String, LayoutCoordinates>) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val arranging = ui.arranging
    val pad = !app.wayfinder.ui.InputMode.lastWasTouch && takes
    val count = layout.pages.size
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pad) GlyphText(Say.key(ThorButton.L1), color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
        // the names take as much room as the key line in Arrange (final review: at 0.6 two names fell to dots there); TalkBack
        // turns the page from here
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { targets[TARGET_NAMES] = it }
            .semantics {
                if (count > 1) customActions = listOfNotNull(
                    CustomAccessibilityAction(PanelWords.NEXT_PAGE) { onPage(page + 1); true }.takeIf { page + 1 < count },
                    CustomAccessibilityAction(PanelWords.PREVIOUS_PAGE) { onPage(page - 1); true }.takeIf { page > 0 })
            },
            contentAlignment = Alignment.CenterStart) {
            PageNamesRow(layout, page, maxWidth.value, onPage)
        }
        if (pad) GlyphText(Say.key(ThorButton.R1), color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
        // Arrange's key line, read here (a focus move draws only this row again); the panel's touch (final review: a panel
        // that doesn't take the controller never named its keys)
        if (arranging) KeyLine(PanelWords.keyLine(touch, ui.lift != null, ui.focused?.startsWith("free:") == true,
                ui.focused?.let { ArrangeKeys.hasOptions(it) } == true, onCell = ui.focused != null || ui.lift != null),
            Modifier.weight(1f), whole = touch)
        // 1.5-beta3 b3zb (T39): while a slider is adjusted (after A), its keys in the numbers' place
        else if (app.wayfinder.ui.LocalSliderAdjust.current?.on == true) KeyLine(PanelWords.adjustKeys(adjusting = true), Modifier.weight(1f))
        else TopNumbers(stats)
        if (chip && !arranging) FocusableGlass(onClick = onChip, radius = Radii.Chip, strong = false) {
            Text(PanelWords.SHOW_ME, color = g.accent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
        }
        else if (arranging) FocusableGlass(onClick = onTopRow, radius = Radii.Chip, strong = false,
            modifier = Modifier.semantics { contentDescription = app.wayfinder.ui.tr(PanelWords.TOP_ROW) + ": " + stats.time }) {
            Text(if (PanelPages.rowClock) stats.time.ifEmpty { PanelWords.CLOCK } else PanelWords.TOP_ROW, color = g.textPrimary,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
        }
        else if (PanelPages.rowClock) Text(stats.time, color = g.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        // Arrange / Done: one button, the focus fallback (the header requester)
        Box(Modifier.onGloballyPositioned { targets[TARGET_ARRANGE] = it }) {
            FocusableGlass(onClick = onArrange, radius = Radii.Control, focusRequester = header) {
                if (arranging) Text(PanelWords.DONE, color = g.accent, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                else Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Edit, null, tint = g.textSecondary, modifier = Modifier.size(20.dp))
                    Text(PanelWords.ARRANGE, color = g.textSecondary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        // the compass and close step aside while arranging (B and the AYN button still close)
        if (!arranging) {
            FocusableGlass(onClick = { PanelShortcuts.openWayfinder(ctx); close() }, radius = Radii.Control) {
                Icon(Icons.Rounded.Explore, "Open Wayfinder", tint = g.textSecondary, modifier = Modifier.padding(6.dp).size(22.dp))
            }
            FocusableGlass(onClick = close, radius = Radii.Control) {
                Icon(Icons.Rounded.Close, "Close", tint = g.textSecondary, modifier = Modifier.padding(6.dp).size(22.dp))
            }
        }
    }
}

/**
 * b3x (device passes V / W): Arrange's key line in its groups ("‹A› lift", "‹B› done"…), each kept whole, wrapping to a
 * second line (on one line the bottom screen cut "‹B› done" off with "…"; the top screen's panel is as wide). Two lines of
 * labelSmall fit the page row at the panel's capped font scale. Translated whole first (the template is one entry).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun KeyLine(line: String, modifier: Modifier, whole: Boolean = false) {
    val g = LocalGlass.current
    val style = MaterialTheme.typography.labelSmall
    // b3zc (U29): the touch line (words only, no badges) is one text with its "·" on ONE line, lowered to fit its room
    // (oneLineSp): as groups it wrapped beside the clock and its gaps read as plain spaces
    if (whole) {
        val sp = remember(line) { mutableStateOf(style.fontSize.value) }
        Text(line, modifier.heightIn(max = PanelDims.PAGE_ROW_DP.dp), color = g.textSecondary,
            style = style.copy(fontSize = sp.value.sp), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            onTextLayout = { r ->
                val next = app.wayfinder.ui.oneLineSp(sp.value, r.multiParagraph.intrinsics.maxIntrinsicWidth, r.layoutInput.constraints.maxWidth.toFloat())
                if (next < sp.value) sp.value = next
            })
        return
    }
    androidx.compose.foundation.layout.FlowRow(modifier.heightIn(max = PanelDims.PAGE_ROW_DP.dp).clipToBounds(),
        horizontalArrangement = Arrangement.spacedBy(KEY_GAP_DP.dp)) {
        for (part in PanelWords.keyParts(app.wayfinder.ui.tr(line)))
            GlyphText(part, color = g.textSecondary, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The room between two groups of the key line (they had " · " between them on one line). */
private const val KEY_GAP_DP = 10

/** One tab per page when they fit ([PageRowFit]), else the page in view's name and a dot per page. */
@Composable
private fun PageNamesRow(layout: PanelLayout, page: Int, room: Float, onPage: (Int) -> Unit) {
    val g = LocalGlass.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val names = layout.pages.indices.map { PageNames.title(layout, it) }
    val widths = names.map { n -> with(density) { measurer.measure(app.wayfinder.ui.tr(n), style).size.width.toDp().value } + TAB_PAD_DP * 2 }
    if (names.size <= 1 || PageRowFit.showNames(room, widths, TAB_GAP_DP.toFloat())) {
        Row(horizontalArrangement = Arrangement.spacedBy(TAB_GAP_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            names.forEachIndexed { i, n -> PageTab(n, i == page, i, names.size) { onPage(i) } }
        }
    }
    // the name and a dot per page: ONE button, a tap or A goes to the next page (after the last, the first). Final review:
    // it was plain text, so a touch had no page to tap
    else FocusableGlass(onClick = { onPage((page + 1) % names.size) }, radius = Radii.Chip, strong = false,
        modifier = Modifier.semantics {
            contentDescription = app.wayfinder.ui.tr(names.getOrElse(page) { "" }) + ", " + app.wayfinder.ui.tr(PanelWords.pageOf(page, names.size))
        }) {
        Row(Modifier.clearAndSetSemantics { }.padding(horizontal = TAB_PAD_DP.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(names.getOrElse(page) { "" }, color = g.textPrimary, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            names.indices.forEach { k ->
                Box(Modifier.size(if (k == page) 8.dp else 6.dp).background(if (k == page) g.accent else g.textTertiary.copy(alpha = 0.5f), CircleShape))
            }
        }
    }
}

private const val TAB_PAD_DP = 8
private const val TAB_GAP_DP = 2

/** A page's name: the page in view in the text colour with an accent underline, the others secondary. A or a tap opens it. */
@Composable
private fun PageTab(name: String, current: Boolean, index: Int, count: Int, onClick: () -> Unit) {
    val g = LocalGlass.current
    // TalkBack: which page is in view, and where each is
    FocusableGlass(onClick = onClick, radius = Radii.Chip, strong = false, modifier = Modifier.semantics {
        selected = current
        contentDescription = app.wayfinder.ui.tr(name) + ", " + app.wayfinder.ui.tr(PanelWords.pageOf(index, count))
    }) {
        Text(name, color = if (current) g.textPrimary else g.textSecondary, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            modifier = Modifier.padding(horizontal = TAB_PAD_DP.dp, vertical = 6.dp).drawWithContent {
                drawContent()
                if (current) drawRoundRect(g.accent, topLeft = Offset(0f, size.height - 2.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(size.width, 2.dp.toPx()), cornerRadius = CornerRadius(1.dp.toPx()))
            })
    }
}

/** The numbers at the top (0 to [PanelDims.MAX_ROW_NUMBERS]): ONE power number, the 10 s average (PanelStats.watts). */
@Composable
private fun TopNumbers(stats: PanelStats) {
    val g = LocalGlass.current
    val ids = PanelPages.rowNumbers
    if (ids.isEmpty()) return
    UseHardware(stats)
    val slow = ids.any { it in SLOW_READS }
    DisposableEffect(slow) { if (slow) stats.use(true); onDispose { if (slow) stats.use(false) } }
    @Suppress("UNUSED_VARIABLE") val tick = PanelFps.tick.intValue
    val r = stats.readings(if ("fps" in ids) PanelFps.view() else null)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (id in ids) {
            val name = DetailsItems.NAMES[id] ?: id
            Text(name, color = g.textSecondary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Text(DetailsText.short(id, r, ids).removePrefix(name).trim(), color = g.textPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** The readouts that need the slower reads while they show (the charger, the draw, the fan, storage). */
internal val SLOW_READS = setOf("battery", "power", "time", "fan", "storage")

/** The ring around the guide's target (the accent: SPEC 10.1). b3y (T40): dashed and thinner than the focus ring
 *  ([PanelTourRules.RING_DP]), so the guide's mark and the controller's focus never read as two focus rings. */
@Composable
internal fun RingOver(rect: Rect?) {
    val g = LocalGlass.current
    if (rect == null) return
    Box(Modifier.fillMaxSize().drawWithContent {
        drawContent()
        val w = (if (AppSettings.highContrastOn()) PanelTourRules.RING_HC_DP else PanelTourRules.RING_DP).dp.toPx()
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(PanelTourRules.DASH_DP.dp.toPx(), PanelTourRules.GAP_DP.dp.toPx()))
        drawRoundRect(g.accent, topLeft = Offset(rect.left - w, rect.top - w), size = androidx.compose.ui.geometry.Size(rect.width + 2 * w, rect.height + 2 * w),
            cornerRadius = CornerRadius(Radii.Card.toPx()), style = Stroke(w, pathEffect = dash))
    })
}

/** A cell's look while lifted: its accent outline (no shadow in Plain). */
internal fun liftedShape() = RoundedCornerShape(Radii.Card)

/** The page in view's live tiles: ONE map a page (today's TilesGrid closure), read again after a tap. */
internal val LocalPageTiles = androidx.compose.runtime.compositionLocalOf<Map<String, PanelTile>?> { null }

/**
 * The live tiles as ONE map (today's TilesGrid closure), held in state: built again only after a tap's refresh, or when a
 * state it reads changes; null when not [need]ed. Final review: it was built in composition, so again at every recomposition
 * of its page (a drag's every move), each build some forty Settings and system reads on the main thread.
 */
@Composable
internal fun rememberPanelTiles(close: () -> Unit, need: Boolean): Map<String, PanelTile>? {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val closeNow by rememberUpdatedState(close)
    val tiles by remember(tick, need) {
        derivedStateOf {
            if (!need) null
            else PanelShortcuts.tiles(ctx, { closeNow() }, { ms, block -> closeNow(); ForegroundAppService.later(ms, block) },
                { ms -> ForegroundAppService.later(ms) { tick++ } })
        }
    }
    return tiles
}

/** The guide's ring: 2 dp; High contrast: its focus ring's weight. */

/** The new panel's one pill: what can't be done here and why ("No room on this page", a shortcut's reason). Never a
 *  confirmation (PillGateTest): every change shows on the panel itself. */
internal fun panelPill(text: String) = Overlays.pill(text, Overlays.panelOrigin())

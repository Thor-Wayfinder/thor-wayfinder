package app.wayfinder

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.graphics.vector.ImageVector
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.PanelLook
import app.wayfinder.ui.PanelLookProvider
import app.wayfinder.ui.PanelText
import app.wayfinder.ui.PanelTitleRow
import app.wayfinder.ui.TextRole
import app.wayfinder.ui.panelPadding
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Text
import app.wayfinder.ui.requestAfterLayout
import kotlinx.coroutines.flow.first
import androidx.compose.ui.focus.focusProperties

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

/** The panel's own words: plain, short, no dash. */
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
    /** 1.5.1 (options): a widget a newer Wayfinder put on the panel; this version keeps it but can't draw it. */
    const val NOT_IN_VERSION = "Not in this version"
    // b3za (PNL-194): shorter, so it no longer wraps "+ adds" beside the clock
    const val TOUCH_LINE = "Hold to move · tap for size · − / + remove, add"

    // 1.5.1 (custom pages): the New page sheet and Page options (PanelPageSheets.kt, PanelPageEdit.kt)
    const val NEW_PAGE = "New page"
    // 1.5.1 (panel polish round 3, item 7): what the templates do (it said what they do not: "Widgets already on the panel
    // stay where they are.")
    /** 1.5.1 (panel polish round 4, H): New page's line under its title ("Each one adds only widgets that are not on your
     *  panel yet." before). */
    const val NEW_PAGE_LINE = "Widgets already on your panel are left out."
    /** 1.5.1 (panel polish round 4, G2): Page options' kicker over the name group. */
    const val NAME = "Name"
    const val T_EMPTY = "Empty page"
    const val T_EMPTY_LINE = "Add widgets and shortcuts to it yourself."
    const val T_STATS = "Game stats"
    const val T_BATTERY = "Battery"
    const val T_MEDIA = "Media and sound"
    const val NOTHING_NEW = "Already on your panel"
    const val PAGE_OPTIONS = "Page options"
    // 1.5.1 (panel polish round 3, item 8): "Automatic name" wrapped Favourites alone onto a second row at 0.85
    const val AUTO_NAME = "Automatic"
    const val TYPE_NAME = "Type a name"
    const val TYPE_NEEDS = "Typing a name needs the panel to take the controller."
    /** The same entries as a cell's TalkBack moves. */
    const val MOVE_LEFT = "Move left"
    const val MOVE_RIGHT = "Move right"
    const val DELETE_PAGE = "Delete page"
    const val DELETE_ASK = "Press again to delete the page"
    // 1.5.1 (panel polish round 3, item 8): under Delete page, only with more than one page
    const val DELETE_LINE = "Its widgets and shortcuts go back to the Add list."
    const val ONE_PAGE = "The panel keeps at least one page"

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

    /** Arrange's one line of keys: after a touch the gestures; lifted, the move keys; on an empty spot, add; in
     *  the page row ([onCell] false), what A and X do on its [row] stop (1.5.1, custom pages), else only B. */
    fun keyLine(touch: Boolean, lifted: Boolean, onFree: Boolean, hasOptions: Boolean, onCell: Boolean = true,
                row: RowStop = RowStop.NONE): String = when {
        touch -> TOUCH_LINE
        // 1.5.1 (panel polish round 4, A1): B sits in the Done button ([ArrangeRowFit.B_IN_DONE]); no line repeats "B done"
        // (lifted keeps "B cancel": B cancels the lift there, Done does not). Each line is its own whole text.
        ArrangeRowFit.B_IN_DONE && !lifted -> when {
            !onCell -> when (row) {
                RowStop.TAB_HERE -> "${Say.keyMenu(ThorButton.A)} page options"
                RowStop.TAB_OTHER -> "${Say.keyMenu(ThorButton.A)} go to page · ${Say.keyMenu(ThorButton.X)} page options"
                RowStop.NEW_PAGE -> "${Say.keyMenu(ThorButton.A)} new page"
                RowStop.NONE -> ""
            }
            onFree -> "${Say.keyMenu(ThorButton.A)} add here"
            hasOptions -> "${Say.keyMenu(ThorButton.A)} lift · ${Say.keyMenu(ThorButton.X)} size · ${Say.keyMenu(ThorButton.Y)} remove"
            else -> "${Say.keyMenu(ThorButton.A)} lift · ${Say.keyMenu(ThorButton.Y)} remove"
        }
        lifted -> "${Say.keyMenu(ThorButton.A)} drop · ◀▶▲▼ move · ${Say.key(ThorButton.L1)} ${Say.key(ThorButton.R1)} page · " +
            "${Say.keyMenu(ThorButton.B)} cancel"
        !onCell -> when (row) {
            RowStop.TAB_HERE -> "${Say.keyMenu(ThorButton.A)} page options · ${Say.keyMenu(ThorButton.B)} done"
            RowStop.TAB_OTHER -> "${Say.keyMenu(ThorButton.A)} go to page · ${Say.keyMenu(ThorButton.X)} page options · ${Say.keyMenu(ThorButton.B)} done"
            RowStop.NEW_PAGE -> "${Say.keyMenu(ThorButton.A)} new page · ${Say.keyMenu(ThorButton.B)} done"
            RowStop.NONE -> "${Say.keyMenu(ThorButton.B)} done"
        }
        onFree -> "${Say.keyMenu(ThorButton.A)} add here · ${Say.keyMenu(ThorButton.B)} done"
        else -> "${Say.keyMenu(ThorButton.A)} lift · " + (if (hasOptions) "${Say.keyMenu(ThorButton.X)} size · " else "") +
            "${Say.keyMenu(ThorButton.Y)} remove · ${Say.keyMenu(ThorButton.B)} done"
    }
}

/** Arrange's one key rule: what a key does, from what is under the focus. Pure (ArrangeKeysTest). */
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

    /** 1.5.1 (custom pages): what a key does on the page row. */
    enum class RowAct { SHOW, OPTIONS, NEW_PAGE, FULL, NONE }

    /** On the page row's [stop]: outside Arrange A on a name shows its page (today's); in Arrange A on the page in view's
     *  name or X on any name opens Page options (another page's: it is shown first), A on another name shows it, A on the
     *  + opens New page ([canAdd] false: four pages already). Y and the others do nothing there. */
    fun rowAct(key: Key, stop: RowStop, arranging: Boolean, canAdd: Boolean): RowAct {
        val onTab = stop == RowStop.TAB_HERE || stop == RowStop.TAB_OTHER
        if (!arranging) return if (key == Key.A && onTab) RowAct.SHOW else RowAct.NONE
        return when (stop) {
            RowStop.TAB_HERE -> if (key == Key.A || key == Key.X) RowAct.OPTIONS else RowAct.NONE
            RowStop.TAB_OTHER -> when (key) { Key.A -> RowAct.SHOW; Key.X -> RowAct.OPTIONS; else -> RowAct.NONE }
            RowStop.NEW_PAGE -> if (key == Key.A) (if (canAdd) RowAct.NEW_PAGE else RowAct.FULL) else RowAct.NONE
            RowStop.NONE -> RowAct.NONE
        }
    }
}

/** 1.5.1 (custom pages): which stop of the page row has the focus (the key line says its keys): the page in view's name,
 *  another page's name, the + (New page), or none of those. */
internal enum class RowStop { NONE, TAB_HERE, TAB_OTHER, NEW_PAGE }

/**
 * 1.5.1 (panel polish round 3, item 1): Arrange's page row gives the names first. The key line takes only the room its
 * widest line needs on two lines ([twoLines] over every line it can show with a controller, so the room never changes
 * while the focus moves and the names never flip to dots under it), never more than half of the row ([keyWidth]: the names
 * are never worse off than with the even split). Pure (PanelPolishRound3Test).
 */
internal object ArrangeRowFit {
    /** Set false to revert to the even split (the key line half of the row). */
    const val NAMES_FIRST = true
    /** 1.5.1 (panel polish round 4, A1): B is drawn in the Done button (its badge) and the key lines drop their "B done"
     *  group. Set false to revert (the round-3 lines, Done in words only). */
    const val B_IN_DONE = true
    /** Round-4 review (finding 1): B's badge on Done is SHOWN only while B means Done: no lift (B cancels it, its key line
     *  says so) and no sheet open (B closes it; the row stays bright beside the sheet's own "B close"). Its room is kept
     *  either way (drawn at alpha 0), so Done's width and the names' room never change. Set false to show it always. */
    const val BADGE_ONLY_WHEN_DONE = true

    /** Whether B's badge on Done is shown now ([BADGE_ONLY_WHEN_DONE]): nothing [lifted] and no [sheetOpen]. Pure. */
    fun doneBadgeShown(lifted: Boolean, sheetOpen: Boolean): Boolean = !BADGE_ONLY_WHEN_DONE || (!lifted && !sheetOpen)
    /** 1.5.1 (panel polish round 4, A2): the key line's room is measured per mode: lifted (only the lifted line) or not (the
     *  browse lines), so the lifted line no longer costs the names their room while browsing. The names may change only on a
     *  lift or a drop (which the user starts), never under a moving focus. Set false to revert to one width for both (the
     *  round-3 union). */
    const val LIFT_OWN_WIDTH = true
    /** Room left in the key line past its measured need (dp): rounding, a font's hinting. */
    const val KEY_SLACK_DP = 8f
    /** Between the names (and R1) and the key line (dp), as the row's own gap. */
    const val GAP_DP = 8

    /** The least width (in the parts' unit) that lays [parts] out on at most two lines, [gap] between two parts of a line:
     *  the smallest, over each split k (1..n; n = one line), of the wider of its two lines. Greedy packing at that width
     *  then takes at most two lines. 0 for none. */
    fun twoLines(parts: List<Float>, gap: Float): Float {
        val n = parts.size
        if (n == 0) return 0f
        var best = Float.MAX_VALUE
        for (k in 1..n) {
            val a = parts.subList(0, k).sum() + gap * (k - 1)
            val b = if (k == n) 0f else parts.subList(k, n).sum() + gap * (n - k - 1)
            best = minOf(best, maxOf(a, b))
        }
        return best
    }

    /** The key line's width (dp): its [need] and [KEY_SLACK_DP], at most half of the [total]. */
    fun keyWidth(need: Float, total: Float): Float = minOf(need + KEY_SLACK_DP, total / 2f)

    /** 1.5.1 (device pass: three pages fell to the name and dots with room to spare, at font 1.0): while browsing, the key
     *  line gives its room to the page names when they would fall to dots beside it but fit without it ([keysShown]). It
     *  is kept while something is lifted (its move keys and "B cancel"). Set false to revert (the key line always shown). */
    const val KEYS_GIVE_WAY = true
    /** Room (dp) the names must have to spare before the key line gives way: a pixel's rounding never leaves both the key
     *  line hidden and the names in dots. */
    const val FIT_SLACK_DP = 2f
    /** Between the names part and R1 (dp), the names part's own gap. */
    const val ROW_GAP_DP = 8f

    /** What Arrange's names part needs (dp), measured as it draws: each name's tab ([tabs], its padding included) with
     *  [tabGap] between two, the + and its gap ([plus], 0 at four pages), then R1's badge ([r1], null by touch) after the
     *  row's gap. Pure. */
    fun namesNeed(tabs: List<Float>, tabGap: Float, plus: Float, r1: Float?): Float =
        tabs.sum() + tabGap * (tabs.size - 1).coerceAtLeast(0) + plus + (r1?.let { it + ROW_GAP_DP } ?: 0f)

    /** Whether the key line shows (all in dp): [names] = [namesNeed], [total] = the room of the names part and the key line
     *  together, [keyW] = the key line's width ([keyWidth]). Names first, dots last: the key line stays when the names fit
     *  beside it; it gives way while browsing ([KEYS_GIVE_WAY], not [lifted], more than one of [pages]) when they fit only
     *  without it; when they fit not even then it stays (the name and dots beside it). By [touch] it always stays: the touch
     *  line is the only place the touch gestures are named, and nothing by touch brings it back (no lift). Fitting beside it
     *  also keeps [FIT_SLACK_DP] to spare, so a borderline fit gives way rather than fall to dots on a pixel. Pure. */
    fun keysShown(names: Float, total: Float, keyW: Float, pages: Int, lifted: Boolean, touch: Boolean = false): Boolean {
        if (!KEYS_GIVE_WAY || lifted || touch || pages <= 1) return true
        if (names + FIT_SLACK_DP <= total - keyW - GAP_DP) return true
        return names + FIT_SLACK_DP > total
    }

    /** Every key line Arrange shows with a controller: lifted, on a free spot, on a widget with and without options, and
     *  on each of the page row's stops. */
    fun padLines(): List<String> = padLines(true) + padLines(false)

    /** 1.5.1 (panel polish round 4, A2): the key lines of one mode: [lifted], only the lifted line; else a free spot, a
     *  widget with and without options, and every stop of the page row. */
    fun padLines(lifted: Boolean): List<String> = if (lifted) listOf(PanelWords.keyLine(false, lifted = true, onFree = false, hasOptions = false))
        else listOf(
            PanelWords.keyLine(false, lifted = false, onFree = true, hasOptions = false),
            PanelWords.keyLine(false, lifted = false, onFree = false, hasOptions = true),
            PanelWords.keyLine(false, lifted = false, onFree = false, hasOptions = false),
        ) + RowStop.values().map { PanelWords.keyLine(false, lifted = false, onFree = false, hasOptions = false, onCell = false, row = it) }
}

/** 1.5.1 (panel polish round 3, item 1c): the room (dp) Arrange's key line needs: with a controller the widest of
 *  [ArrangeRowFit.padLines] on two lines (each group measured as [KeyLine] draws it, badges included:
 *  [app.wayfinder.ui.glyphTextWidth]); by touch the touch line on one line (then at most half the row, as before). Measured
 *  once per font scale, density, language and input. */
@Composable
internal fun rememberArrangeKeyNeed(touch: Boolean, lifted: Boolean = false): Float {
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val density = LocalDensity.current
    val gen = app.wayfinder.ui.LangState.gen.intValue
    val sense = app.wayfinder.ui.LocalWordSense.current
    val look = app.wayfinder.ui.currentLook()
    val style = MaterialTheme.typography.labelSmall
    // 1.5.1 (panel polish round 4, A2): both modes measured once (browse, lifted); the one for the mode in use returned
    val both = remember(density, gen, sense, look, style, touch) {
        if (touch) (measurer.measure(app.wayfinder.ui.tr(PanelWords.TOUCH_LINE, sense), style, maxLines = 1, softWrap = false,
            density = density).size.width / density.density).let { w -> floatArrayOf(w, w) }
        else {
            fun need(lines: List<String>): Float = lines.maxOfOrNull { line ->
                ArrangeRowFit.twoLines(PanelWords.keyParts(app.wayfinder.ui.tr(line)).map {
                    app.wayfinder.ui.glyphTextWidth(measurer, it, style, density, look, sense)
                }, KEY_GAP_DP.toFloat())
            } ?: 0f
            if (ArrangeRowFit.LIFT_OWN_WIDTH) floatArrayOf(need(ArrangeRowFit.padLines(false)), need(ArrangeRowFit.padLines(true)))
            else ArrangeRowFit.padLines().let { all -> need(all).let { w -> floatArrayOf(w, w) } }
        }
    }
    return if (lifted) both[1] else both[0]
}

/** 1.5.1 (panel polish round 3, item 1d): Arrange's page row between L1 and the clock chip, ONE layout node: [names] (the
 *  names, the +, R1) then [keys] (the key line) at the end, the key line exactly [ArrangeRowFit.keyWidth] of [need] (half
 *  with [ArrangeRowFit.NAMES_FIRST] off), the names the rest. Both centred in the row's height. 1.5.1 (device pass): when
 *  the names ([namesNeed], [rememberArrangeNamesNeed]) fit only without it, the key line is not placed and the names get
 *  the whole room ([ArrangeRowFit.keysShown]; 0 = never; never by [touch]). */
@Composable
internal fun ArrangeRowSplit(need: Float, modifier: Modifier, namesNeed: Float = 0f, pages: Int = 1, lifted: Boolean = false,
                             touch: Boolean = false, names: @Composable () -> Unit, keys: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(contents = listOf(names, keys), modifier = modifier) { (n, k), c ->
        val total = if (c.hasBoundedWidth) c.maxWidth else 0
        val keyFull = (if (ArrangeRowFit.NAMES_FIRST) kotlin.math.round(ArrangeRowFit.keyWidth(need, total / density) * density).toInt() else total / 2)
            .coerceIn(0, total)
        val shown = ArrangeRowFit.keysShown(namesNeed, total / density, keyFull / density, pages, lifted, touch)
        val gap = if (shown) ArrangeRowFit.GAP_DP.dp.roundToPx() else 0
        val keyW = if (shown) keyFull else 0
        val tall = if (c.hasBoundedHeight) c.maxHeight else androidx.compose.ui.unit.Constraints.Infinity
        val pk = if (!shown) emptyList() else k.map { it.measure(androidx.compose.ui.unit.Constraints(minWidth = keyW, maxWidth = keyW, maxHeight = tall)) }
        val nw = (total - keyW - gap).coerceAtLeast(0)
        val pn = n.map { it.measure(androidx.compose.ui.unit.Constraints(minWidth = nw, maxWidth = nw, maxHeight = tall)) }
        val h = if (c.hasBoundedHeight) c.maxHeight else (pn + pk).maxOfOrNull { it.height } ?: 0
        layout(total, h) {
            pn.forEach { it.place(0, (h - it.height) / 2) }
            pk.forEach { it.place(total - keyW, (h - it.height) / 2) }
        }
    }
}

/** 1.5.1 (device pass): what Arrange's names part needs (dp, [ArrangeRowFit.namesNeed]), measured as [PageNamesRow] and
 *  R1's [GlyphText] draw them: once per pages, font scale, density, language and input. */
@Composable
internal fun rememberArrangeNamesNeed(layout: PanelLayout, canAdd: Boolean, pad: Boolean): Float {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val density = LocalDensity.current
    val gen = app.wayfinder.ui.LangState.gen.intValue
    val sense = app.wayfinder.ui.LocalWordSense.current
    val look = app.wayfinder.ui.currentLook()
    val tab = MaterialTheme.typography.labelLarge
    val badge = MaterialTheme.typography.labelMedium
    return remember(layout.pages, density, gen, sense, look, tab, badge, canAdd, pad) {
        val labels = layout.pages.indices.map { PageNames.label(layout, it) }
        ArrangeRowFit.namesNeed(pageTabWidths(labels, measurer, tab, density), TAB_GAP_DP.toFloat(),
            plus = if (canAdd) (PLUS_DP + PLUS_GAP_DP).toFloat() else 0f,
            r1 = if (pad) app.wayfinder.ui.glyphTextWidth(measurer, Say.key(ThorButton.R1), badge, density, look, sense) else null)
    }
}

/** Each page name's tab width (dp): its text as drawn (a typed name as typed, a key's word translated) and its padding. */
private fun pageTabWidths(labels: List<PageNames.PageLabel>, measurer: androidx.compose.ui.text.TextMeasurer,
                          style: androidx.compose.ui.text.TextStyle, density: androidx.compose.ui.unit.Density): List<Float> =
    labels.map { l -> with(density) { measurer.measure(if (l.typed) l.text else app.wayfinder.ui.tr(l.text), style).size.width.toDp().value } + TAB_PAD_DP * 2 }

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
    /** 1.5.1 (custom pages): the New page sheet is open. */
    var newPage by mutableStateOf(false)
    /** 1.5.1 (custom pages): Page options of this page index are open. */
    var pageMenu by mutableStateOf<Int?>(null)
    /** 1.5.1 (custom pages): the page row's stop that has the focus (the key line). */
    var rowStop by mutableStateOf(RowStop.NONE)
    /** Review F6: when Page options last moved or deleted a page (uptime ms; a plain value, read as a page leaves). */
    var pageCutAt = 0L
    /** One of the page's two sheets is open. */
    val pageSheet: Boolean get() = newPage || pageMenu != null
    val sheetOpen: Boolean get() = addAt != null || options != null || topRow || details || choose ||
        PanelShortcuts.pairsOpen || PanelShortcuts.shotAskOpen || ClusterTune.listOpen || newPage || pageMenu != null
}

/**
 * The new panel: the page row, then the page in view (only its widgets are composed), the pinned Details over the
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
    // the guide: seen once finished or left
    val tour = remember { PanelTourState(onSeen = { PanelTour.markSeen(ctx) }) }
    val touch = app.wayfinder.ui.InputMode.lastWasTouch || !takes
    // the panel's ONE sampler, for the page row, every widget and the Add list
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
        ui.newPage = false; ui.pageMenu = null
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
        options = { id -> ui.addAt = null; ui.preview = null; ui.topRow = false; ui.newPage = false; ui.pageMenu = null; ui.backToOptions = false; ui.options = id },
        add = { spot -> ui.options = null; ui.topRow = false; ui.newPage = false; ui.pageMenu = null; ui.addAt = spot },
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
    /** Review F3: a widget lifted lands where it is (as A would) before a page sheet opens. False = a touch drag is going
     *  on: nothing opens. */
    fun settleLift(): Boolean {
        if (ui.drag != null) return false
        if (ui.lift != null) { arrange.drop(); ui.focusTo = null }
        return true
    }

    // the Hub's buttons: at the opening, and while open
    val start = remember { QuickPanelWindow.takeStart() }
    LaunchedEffect(Unit) {
        when (start) {
            PanelStart.ARRANGE -> startArrange()
            else -> {}
        }
        // the guide: asked, or the first openings on no game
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

    // L1 / R1 and Start, read by the window before its own handling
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
    // a swipe on the page area: in Arrange too while nothing is lifted or dragged (a touch's only plain way across);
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

    // the focus: at the opening (only when it takes the controller), after a page change, after Done
    val cells = layout.pages.getOrNull(page)?.cells.orEmpty()
    val firstKey = PanelFocusRules.firstStop(cells, PanelFocusRules::isStop)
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

    // the top screen's side area: the window spans the screen while side content shows
    val sideWanted = sheet && (ui.addAt != null || (ui.options != null && !ui.choose) || ui.topRow || tour.running || ui.pageSheet)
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
                    ui.inRow = it.hasFocus; if (it.hasFocus) ui.focused = null; if (!it.hasFocus) ui.rowStop = RowStop.NONE }) {
                    PanelPageRow(layout, page, ui, takes, touch, header, close, stats,
                        // a page name tapped beside the top screen's Add list or options: they are this page's, they close
                        onPage = { if (it != page) { ui.addAt = null; ui.preview = null; ui.options = null; ui.newPage = false; ui.pageMenu = null }; goPage(it) },
                        onArrange = { if (ui.arranging) done() else startArrange() },
                        onTopRow = { ui.addAt = null; ui.options = null; ui.preview = null; ui.newPage = false; ui.pageMenu = null; ui.topRow = true },
                        chip = tour.offered && !tour.running, onChip = { tour.offered = false; tour.begin() }, targets = targets,
                        // 1.5.1 (custom pages): the page's name opens Page options (another page's: shown first), the + New page
                        req = ::req,
                        // review F3: a widget lifted (a controller lift, then a touch here) lands where it is first; the sheets
                        // write the saved panel, and its drop would then have saved the lift's older copy over them
                        onOptions = { i -> if (!settleLift()) return@PanelPageRow; if (i != page) goPage(i); ui.addAt = null; ui.preview = null; ui.options = null; ui.topRow = false; ui.newPage = false; ui.pageMenu = i },
                        onNewPage = { if (!settleLift()) return@PanelPageRow; ui.addAt = null; ui.preview = null; ui.options = null; ui.topRow = false; ui.pageMenu = null; ui.newPage = true })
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
                    // 1.5.1 (GitHub, 2026-12-14: the two pages showed over one another for a moment): a fade-through
                    // (PanelDims.PAGE_OUT_MS), the same in Glass and Plain; the change's box clips the nudge while it runs.
                    // Review: back to a page still fading out, it comes back at once (its wait froze it half seen)
                    val clock = remember { PageChangeClock() }
                    // 1.5.1 (phase B): the grid's look, ONCE for the page change and the pinned layer: the 4 dp focus grow and
                    // the press veil (#15, awaiting a decision; no press while arranging) and the one shared text measurer
                    PanelLookProvider(press = !ui.arranging) {
                    AnimatedContent(page, label = "page", transitionSpec = {
                        val dir = PageChange.dir(initialState, targetState)
                        val back = clock.backInTime(initialState, targetState, android.os.SystemClock.uptimeMillis())
                        PageChange.enter(dir, wait = !back) togetherWith PageChange.exit(dir)
                    }) { p ->
                        val live = (ui.working ?: PanelPages.layout).let { l -> l.pages.getOrNull(p) }
                        // review F6: the page that leaves is the page that was seen. Read by its index, a Move or a Delete
                        // showed the page now at that index (the neighbour, the page after) fading out. A plain holder,
                        // written while this slot is the page in view
                        val seen = remember { arrayOfNulls<PanelPage>(1) }
                        @OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
                        val leaving = transition.targetState == EnterExitState.PostExit
                        val shown = if (PanelPageRules.leavesAsSeen(leaving, android.os.SystemClock.uptimeMillis(), ui.pageCutAt)) seen[0] ?: live
                            else live.also { if (!leaving) seen[0] = it }
                        // where this page is in the change, for a widget's costly read (the Media card's root read)
                        @OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
                        val motion = remember(transition) {
                            PageMotion(leaving = { transition.targetState == EnterExitState.PostExit },
                                entering = { transition.targetState == EnterExitState.Visible && transition.currentState != EnterExitState.Visible })
                        }
                        if (shown != null) CompositionLocalProvider(LocalPageMotion provides motion) {
                            PageGrid(shown, p, geo, widthPx, ui, arrange, blocked, close, ::req, targets, tour, header)
                        }
                    }
                    // Details "On every page": drawn over the page area, still while pages change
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
            }
            // the sheets, as today's panel
            if (ui.details) DetailsSheet(choose = false) { ui.details = false }
            // b3x (device passes V / W): opened from Details' options, it closes back to them (B closes the top sheet only)
            if (ui.choose) DetailsSheet(choose = true) { ui.choose = false; if (ui.options == null) ui.focusTo = ArrangeKeys.DETAILS_ID else ui.backToOptions = true }
            if (PanelShortcuts.pairsOpen) PanelPairsDialog(close) { PanelShortcuts.pairsOpen = false }
            if (PanelShortcuts.shotAskOpen) PanelShotSheet(close) { PanelShortcuts.shotAskOpen = false }
            // 1.5-beta4 (GitHub #156): the ClusterTune tile's list
            if (ClusterTune.listOpen) PanelClusterTuneSheet { ClusterTune.listOpen = false }
            // Arrange: B leaves it; with something lifted B puts it back (a layer deeper)
            app.wayfinder.ui.BackLayer(enabled = ui.arranging, onBack = { done() }) {
                app.wayfinder.ui.BackLayer(enabled = ui.lift != null, onBack = { cancelLift() }) {
                    if (inPanel) ArrangeSheets(ui, layout, page, blocked, sideArea = false, close = close, stats = stats,
                        onAdded = { tour.note(PanelTourRules.Event.ADD_REMOVE) }, draw = { c -> PanelCellBody(c, close, ui) })
                }
            }
            // the guide, last: its card and its target's ring, its B layer above all of the panel's
            if (tour.running && inPanel && ui.addAt == null && ui.options == null && !ui.topRow && !ui.pageSheet) PanelTourLayer(tour, layout, ui, sheetSide = false, touch = touch, targets = targets,
                onNext = { tourNext(tour, ui, ::startArrange, ::done) }, onLeave = { tourLeave(tour, ui, ::cancelLift, ::done) })
            if (PanelTourRules.ringShown(tour.running, sheetOpen = ui.addAt != null || ui.options != null || ui.topRow || ui.pageSheet)) PanelTourRing(tour, ui, targets)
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
            if (tour.running && ui.addAt == null && ui.options == null && !ui.topRow && !ui.pageSheet) PanelTourLayer(tour, layout, ui, sheetSide = true, touch = touch,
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
    ui.newPage = false; ui.pageMenu = null
    tour.finish()
    if (last && ui.arranging) done()
}

/** The actions Arrange's layers call (one place for the rules). */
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
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)   // focusProperties' enter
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
    // review (1.5.1): the going page stays drawn (unseen after its fade) until the change ends, a twelfth of the width from
    // the new one. The D-pad's search took its cells (a ring on nothing, then the node left), and Arrange's free spots share
    // their keys ("c,r") on both pages. While it goes: no shared requester, nothing in it takes the focus
    val motion = LocalPageMotion.current
    val leaving by remember(motion) { derivedStateOf { motion != null && motion.leaving() } }
    val ownReqs = remember { HashMap<String, FocusRequester>() }
    fun reach(k: String): FocusRequester = if (leaving) ownReqs.getOrPut(k) { FocusRequester() } else req(k)
    val unreachable = Modifier.focusProperties { if (leaving) { canFocus = false; enter = { FocusRequester.Cancel } } }
    // the page's one tile map (today's TilesGrid closure): only when it has shortcuts (or the Add list's hole shows one);
    // review (1.5.1): built once the page lands, never for a page only passed through
    val landed by rememberPageLanded(motion)
    val tiles = rememberPanelTiles(close, need = landed && (pageData.cells.any { it.isShortcut } || ui.preview?.isShortcut == true))
    CompositionLocalProvider(LocalPageTiles provides (if (landed) tiles else NO_TILES_YET)) {
    Box(Modifier.fillMaxSize().stillWhileChanging(motion)) {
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
                        Box(Modifier.layoutId(GridSpot(spot.col, spot.row, 1, 1)).then(unreachable)) {
                            FreeCellLayer(spot, ui, arrange, reach(spot.key), targets,
                                upToName = { focusPageName(reach(FOCUS_TAB + p), header) })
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
                    .zIndex(if (ui.lift?.id == c.id || dragId == c.id) 1f else 0f).then(unreachable)) {
                    PanelCellView(c, p, ui, arrange, close, ::reach, targets, pinned = false, geo = geo, widthPx = widthPx, tour = tour, header = header)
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
        // 1.5.1 (device pass; was b3y T05: Arrange): in Arrange Up from the first row lands on the page in view's name
        // ([PanelGridRules.arrangeUpToName]); outside it Compose's search moves first and only a landing on ANOTHER page's
        // name goes on to the page in view's ([PanelGridRules.upToPageName], review follow-up: Arrange, the compass, Close
        // and "Show me" stay reachable). Up inside a tall cell stays Compose's own. Focus changes are synchronous (the row
        // stop is set by then), so nothing moves on screen
        val fm = androidx.compose.ui.platform.LocalFocusManager.current
        var inside by remember { mutableStateOf(false) }
        if (ui.arranging) ArrangeCellLayer(cell, page, ui, arrange, req(cell.id), targets, pinned, geo, widthPx,
            upToName = { focusPageName(req(FOCUS_TAB + page), header) }) {
            PanelCellBody(cell, close, ui)
        }
        else Box(Modifier.fillMaxSize()
            // (onKeyEvent: after the cell's own controls, so one that uses Up itself keeps it)
            .onKeyEvent { e ->
                if (header == null || e.key != androidx.compose.ui.input.key.Key.DirectionUp) return@onKeyEvent false
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                if (PanelGridRules.upToPageName(leftCell = !inside, inRow = ui.inRow, stop = ui.rowStop)) focusPageName(req(FOCUS_TAB + page), header)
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

/** 1.5.1 (device pass): the page in view's name takes the focus ([name], "tab:N": a tab, or the name-and-dots button);
 *  else Arrange / Done, the page row's fallback ([header]). */
internal fun focusPageName(name: FocusRequester, header: FocusRequester?) {
    if (!app.wayfinder.ui.tryFocus(name)) header?.let { h -> runCatching { h.requestFocus() } }
}

/**
 * What a cell draws: a shortcut's tile (dimmed with its reason when it can't act now), the old cards in their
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
    // 1.5.1 (options): a newer build's widget (its kind is not in this version's catalog): kept where it is, said so
    // round-2 review (finding 6): no icon (this build has none for that kind: the generic one said nothing, and it took 22 dp
    // from the name: "Not in this version" in French ended in "…" in a 1x1)
    if (cell.kind !in WidgetCatalog.ALL) { CellNotice(PanelWords.NOT_IN_VERSION, ""); return }
    val screens = remember { FocusRequester() }
    when (cell.kind) {
        "now" -> NowPlaying(showEmpty = true, modifier = fill)
        // 1.5-beta2 (GitHub #139): on a TV or monitor the Thor's screens are Dock's: dimmed, a press says why
        // GitHub #153: with one screen too (a dock that leaves both screens lit keeps it: two screens beside the TV)
        "screens" -> sampled(LocalWidgetSample.current, { it.screens }) { PanelShortcuts.uiLayout() }.let { layout ->
            if (layout == ScreenLayout.TWO) ScreensCard { ScreenModeCard(screens, close, modifier = fill) }
            else (if (layout == ScreenLayout.ONE) ScreenWords.NEEDS_TWO else PanelWords.DOCKED_SCREENS).let { why ->
                FocusableGlass(onClick = { panelPill(why) }, modifier = fill, radius = Radii.Card, strong = false) {
                    CellNoticeBody(PanelWords.SCREENS, why, widgetIcon("screens"))
                }
            }
        }
        "media" -> MediaCard(live = !arranging, modifier = fill)
        "details" -> DetailsCard(open = { ui.details = true }.takeUnless { arranging })
        "fps" -> FpsCard((::toggleFpsCounter).takeUnless { arranging })
        "levels" -> LevelsWidget(cell.size)
        else -> PanelWidgetBody(cell.kind, cell.size, WidgetEnv(close = close, after = after, refresh = refresh,
            openDetails = { ui.details = true }, openPairs = { PanelShortcuts.pairsOpen = true }))
    }
}

/** 1.5.1 (phase B): Screen modes in a card of the panel's look. The name is the widget's own ("Screen
 *  modes", as in the Add list and the docked notice). 1.5.1 (panel polish B2): the left title column is gone: the
 *  title row (its icon and name), then [content] (the modes' one track, 37 dp: 22 + 37 = 59 dp) across the card. */
@Composable
private fun ScreensCard(content: @Composable () -> Unit) {
    GlassPanel(Modifier.fillMaxSize(), radius = Radii.Card) {
        Column(Modifier.fillMaxSize().panelPadding()) {
            PanelTitleRow(widgetIcon("screens"), PanelWords.SCREENS)
            content()
        }
    }
}

/** A cell that has nothing of its own to show now: its name and a line. 1.5.1 (panel polish round 2, B9): [icon] = the
 *  widget's own, beside its name (as its title row's: the notice no longer loses it). */
@Composable
internal fun CellNotice(title: String, line: String, modifier: Modifier = Modifier.fillMaxSize(), icon: ImageVector? = null) {
    GlassPanel(modifier, radius = Radii.Card) { CellNoticeBody(title, line, icon) }
}

/** 1.5.1 (phase B): the notice's look, the disabled state: the name (Kicker; two lines when there
 *  is no line: "Not in this version" does not fit a 1x1's 98 dp) over the reason (Body, two lines). 16 + 4 + 2 x 18 = 56 of
 *  59 dp. 1.5.1 (panel polish B2): no 0.5 alpha (it fell to about 2 : 1 over a bright game): the name in
 *  textSecondary, the reason in textTertiary, anchored at the top padding; the card stays opaque. */
@Composable
private fun CellNoticeBody(title: String, line: String, icon: ImageVector? = null) {
    val g = LocalGlass.current
    Column(Modifier.fillMaxSize().panelPadding(), verticalArrangement = Arrangement.spacedBy(PanelLook.LINE_GAP)) {
        // 1.5.1 (panel polish round 2, B9): its icon (16 dp, textSecondary) on the name's line, 6 dp before it, as a title row
        if (icon == null) PanelText(title, TextRole.KICKER, g.textSecondary, lines = if (line.isEmpty()) 2 else 1)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = g.textSecondary, modifier = Modifier.size(PanelLook.TITLE_ICON))
            Spacer(Modifier.width(NOTICE_ICON_GAP))
            PanelText(title, TextRole.KICKER, g.textSecondary, Modifier.weight(1f), lines = if (line.isEmpty()) 2 else 1)
        }
        if (line.isNotEmpty()) PanelText(line, TextRole.BODY, g.textTertiary, lines = 2)
    }
}

/** A notice's gap between its icon and its name (the title row's). */
private val NOTICE_ICON_GAP = 6.dp

/**
 * The page row, with every duty of today's header: the page names (or the name and dots), L1 / R1 badges while a
 * controller drives, the numbers at the top, the clock, Arrange (the focus fallback), the compass and close. In Arrange:
 * the names, the key line, the clock as a chip (the Top row options) and Done.
 */
@Composable
private fun PanelPageRow(layout: PanelLayout, page: Int, ui: PanelUi, takes: Boolean, touch: Boolean, header: FocusRequester,
                         close: () -> Unit, stats: PanelStats, onPage: (Int) -> Unit, onArrange: () -> Unit,
                         onTopRow: () -> Unit, chip: Boolean, onChip: () -> Unit,
                         targets: HashMap<String, LayoutCoordinates>, req: ((String) -> FocusRequester)? = null,
                         onOptions: ((Int) -> Unit)? = null, onNewPage: (() -> Unit)? = null) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    val arranging = ui.arranging
    val pad = !app.wayfinder.ui.InputMode.lastWasTouch && takes
    val count = layout.pages.size
    val canAdd = PanelPageRules.canAdd(layout)
    // the names (TalkBack turns the page from here); 1.5.1 (panel polish round 3, item 1): in Arrange they come first, the key
    // line takes only what its widest line needs on two lines ([ArrangeRowSplit]; at three pages they fell to dots, every font)
    val names: @Composable (Modifier) -> Unit = { m -> BoxWithConstraints(m.fillMaxHeight().onGloballyPositioned { targets[TARGET_NAMES] = it }
            .semantics {
                // 1.5.1 (custom pages): in Arrange also Page options (the page in view's) and New page
                val acts = listOfNotNull(
                    CustomAccessibilityAction(PanelWords.NEXT_PAGE) { onPage(page + 1); true }.takeIf { page + 1 < count },
                    CustomAccessibilityAction(PanelWords.PREVIOUS_PAGE) { onPage(page - 1); true }.takeIf { page > 0 },
                    CustomAccessibilityAction(PanelWords.PAGE_OPTIONS) { onOptions?.invoke(page); true }.takeIf { arranging && onOptions != null },
                    CustomAccessibilityAction(PanelWords.NEW_PAGE) { onNewPage?.invoke(); true }.takeIf { arranging && onNewPage != null && canAdd })
                if (acts.isNotEmpty()) customActions = acts
            },
            contentAlignment = Alignment.CenterStart) {
            // 1.5.1 (custom pages): in Arrange the + (New page) right after the names; the names get the room left
            // 1.5.1 (panel polish round 4, A3): no + at four pages (Page options and the pill say why), its room to the names
            val room = maxWidth.value - if (arranging && canAdd) (PLUS_DP + PLUS_GAP_DP).toFloat() else 0f
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) {
                    PageNamesRow(layout, page, room, onPage, arranging, onOptions, req, onStop = { ui.rowStop = it })
                }
                if (arranging && canAdd) {
                    Spacer(Modifier.width(PLUS_GAP_DP.dp))
                    NewPageChip(canAdd, req?.invoke(FOCUS_NEW_PAGE), onStop = { ui.rowStop = it }) { onNewPage?.invoke() }
                }
            }
        } }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pad) GlyphText(Say.key(ThorButton.L1), color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
        if (arranging) {
            // Arrange's key line, read here (a focus move draws only this row again); the panel's touch (final review: a panel
            // that doesn't take the controller never named its keys)
            val need = rememberArrangeKeyNeed(touch, lifted = ui.lift != null)
            // 1.5.1 (device pass): names first, dots last: the key line gives way while browsing when they fit only without it
            val namesNeed = rememberArrangeNamesNeed(layout, canAdd, pad)
            ArrangeRowSplit(need, Modifier.weight(1f).fillMaxHeight(), namesNeed = namesNeed, pages = count, lifted = ui.lift != null, touch = touch, names = {
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names(Modifier.weight(1f))
                    if (pad) GlyphText(Say.key(ThorButton.R1), color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
                }
            }) {
                KeyLine(PanelWords.keyLine(touch, ui.lift != null, ui.focused?.startsWith("free:") == true,
                    ui.focused?.let { ArrangeKeys.hasOptions(it) } == true, onCell = ui.focused != null || ui.lift != null, row = ui.rowStop),
                    Modifier, whole = touch, end = true)
            }
        } else {
            names(Modifier.weight(1f))
            if (pad) GlyphText(Say.key(ThorButton.R1), color = g.textSecondary, style = MaterialTheme.typography.labelMedium)
            // 1.5-beta3 b3zb (T39): while a slider is adjusted (after A), its keys in the numbers' place
            if (app.wayfinder.ui.LocalSliderAdjust.current?.on == true) KeyLine(PanelWords.adjustKeys(adjusting = true), Modifier.weight(1f))
            else TopNumbers(stats)
        }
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
                if (arranging) DoneLabel(badge = ArrangeRowFit.B_IN_DONE && !touch,
                    shown = ArrangeRowFit.doneBadgeShown(lifted = ui.lift != null, sheetOpen = ui.sheetOpen))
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
 * 1.5.1 (panel polish round 3, item 1e): internal, so the debug gallery draws this very line.
 * Round-3 review (finding 7): [end] = its groups end-aligned (Arrange's page row: the line's box is as wide as its widest
 * line, a short "‹B› done" sat at its start, a gap before the clock chip). Revert: drop the two `end = true` call sites.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun KeyLine(line: String, modifier: Modifier, whole: Boolean = false, end: Boolean = false) {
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
        horizontalArrangement = if (end) Arrangement.spacedBy(KEY_GAP_DP.dp, Alignment.End) else Arrangement.spacedBy(KEY_GAP_DP.dp)) {
        for (part in PanelWords.keyParts(app.wayfinder.ui.tr(line)))
            GlyphText(part, color = g.textSecondary, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 1.5.1 (panel polish round 4, A1): Arrange's Done, in the primary text colour (it read as a link in the accent); with a
 *  controller ([badge]) B's badge before the word, kept out of TalkBack (it says "Done" only). Round-4 review (finding 1):
 *  [shown] false (a lift, or a sheet open: B does something else there) keeps the badge's room but draws it at alpha 0. */
@Composable
internal fun DoneLabel(badge: Boolean, shown: Boolean = true) {
    val g = LocalGlass.current
    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (badge) GlyphText(Say.keyMenu(ThorButton.B), color = g.textSecondary, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.clearAndSetSemantics {}.alpha(if (shown) 1f else 0f))
        Text(PanelWords.DONE, color = g.textPrimary, style = MaterialTheme.typography.labelLarge)
    }
}

/** The room between two groups of the key line (they had " · " between them on one line). */
private const val KEY_GAP_DP = 10

/** One tab per page when they fit ([PageRowFit]), else the page in view's name and a dot per page. 1.5.1 (custom pages): a
 *  typed name is drawn as typed (never looked up); in Arrange ([arranging]) a name opens Page options ([onOptions]: A on the
 *  page in view's, X on any, a long press), the dots turn the page by touch, and [onStop] says which stop has the focus
 *  (the key line). [req] = the panel's focus requesters ("tab:N"). */
@Composable
internal fun PageNamesRow(layout: PanelLayout, page: Int, room: Float, onPage: (Int) -> Unit, arranging: Boolean = false,
                          onOptions: ((Int) -> Unit)? = null, req: ((String) -> FocusRequester)? = null,
                          onStop: ((RowStop) -> Unit)? = null) {
    val g = LocalGlass.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    // decoded once per change of the pages (a typed name's base64), not at every recomposition
    val names = remember(layout.pages) { layout.pages.indices.map { PageNames.label(layout, it) } }
    val widths = pageTabWidths(names, measurer, style, density)
    val opts = onOptions.takeIf { arranging }
    if (names.size <= 1 || PageRowFit.showNames(room, widths, TAB_GAP_DP.toFloat())) {
        Row(horizontalArrangement = Arrangement.spacedBy(TAB_GAP_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            names.forEachIndexed { i, n ->
                PageTab(n, i == page, i, names.size, arranging, opts, req?.invoke(FOCUS_TAB + i), onStop) { onPage(i) }
            }
        }
    }
    // 1.5.1 (custom pages): in Arrange the name is ONE button (A, X or a tap: Page options of the page in view); the dots
    // beside it turn the page by touch (L1 / R1 and the swipe too)
    else if (arranging) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DOTS_GAP_DP.dp)) {
        val here = names.getOrElse(page) { PageNames.PageLabel("", false) }
        val open by rememberUpdatedState({ opts?.invoke(page); Unit })
        val had = remember { booleanArrayOf(false) }
        FocusableGlass(onClick = { open() }, radius = Radii.Chip, strong = false, focusRequester = req?.invoke(FOCUS_TAB + page),
            modifier = Modifier.weight(1f, fill = false).rowStop(RowStop.TAB_HERE, onStop, had)
                .onKeyEvent { e -> rowKeyX(e, ArrangeKeys.rowAct(ArrangeKeys.Key.X, RowStop.TAB_HERE, true, true)) { open() } }
                .semantics {
                    contentDescription = app.wayfinder.ui.tr(PanelWords.pageOf(page, names.size)).let { of -> (if (here.typed) here.text else app.wayfinder.ui.tr(here.text)) + ", " + of }
                }) {
            PageName(here, g.textPrimary, style, Modifier.clearAndSetSemantics { }.padding(horizontal = TAB_PAD_DP.dp, vertical = 6.dp))
        }
        Row(Modifier.clearAndSetSemantics { }.pointerInput(page, names.size) { detectTapGestures { onPage((page + 1) % names.size) } }
            .padding(horizontal = 4.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(DOTS_GAP_DP.dp),
            verticalAlignment = Alignment.CenterVertically) {
            names.indices.forEach { k ->
                Box(Modifier.size(if (k == page) 8.dp else 6.dp).background(if (k == page) g.accent else g.textTertiary.copy(alpha = 0.5f), CircleShape))
            }
        }
    }
    // the name and a dot per page: ONE button, a tap or A goes to the next page (after the last, the first). Final review:
    // it was plain text, so a touch had no page to tap
    else FocusableGlass(onClick = { onPage((page + 1) % names.size) }, radius = Radii.Chip, strong = false,
        focusRequester = req?.invoke(FOCUS_TAB + page),
        modifier = Modifier.semantics {
            val here = names.getOrElse(page) { PageNames.PageLabel("", false) }
            contentDescription = app.wayfinder.ui.tr(PanelWords.pageOf(page, names.size)).let { of -> (if (here.typed) here.text else app.wayfinder.ui.tr(here.text)) + ", " + of }
        }) {
        Row(Modifier.clearAndSetSemantics { }.padding(horizontal = TAB_PAD_DP.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(DOTS_GAP_DP.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PageName(names.getOrElse(page) { PageNames.PageLabel("", false) }, g.textPrimary, style, Modifier.weight(1f, fill = false))
            names.indices.forEach { k ->
                Box(Modifier.size(if (k == page) 8.dp else 6.dp).background(if (k == page) g.accent else g.textTertiary.copy(alpha = 0.5f), CircleShape))
            }
        }
    }
}

private const val TAB_PAD_DP = 8
private const val TAB_GAP_DP = 2
private const val DOTS_GAP_DP = 6
/** 1.5.1 (custom pages): the + (New page) in Arrange's page row, and its gap after the names (dp). */
internal const val PLUS_DP = 32
internal const val PLUS_GAP_DP = 4
/** 1.5.1 (custom pages): the focus keys of the page row's names ("tab:N") and of its +. */
internal const val FOCUS_TAB = "tab:"
internal const val FOCUS_NEW_PAGE = "row:new"

/** A page's name as drawn: a typed one as typed ([app.wayfinder.ui.UserText], never looked up: a typed "Done" stays
 *  "Done"), a key's word translated. */
@Composable
private fun PageName(l: PageNames.PageLabel, color: androidx.compose.ui.graphics.Color, style: androidx.compose.ui.text.TextStyle,
                     modifier: Modifier = Modifier) {
    if (l.typed) app.wayfinder.ui.UserText(l.text, modifier, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    else Text(l.text, modifier, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** 1.5.1 (custom pages): this stop of the page row tells [onStop] when it gains the focus, and NONE when it loses it (a
 *  stop that never had it says nothing: a node newly attached reports "not focused" once). */
private fun Modifier.rowStop(stop: RowStop, onStop: ((RowStop) -> Unit)?, had: BooleanArray): Modifier =
    if (onStop == null) this else this.onFocusChanged {
        if (it.isFocused) { had[0] = true; onStop(stop) }
        else if (had[0]) { had[0] = false; onStop(RowStop.NONE) }
    }

/** X on a page row's stop: taken (on its release [act] runs) when the row's rule says Page options. */
private fun rowKeyX(e: androidx.compose.ui.input.key.KeyEvent, a: ArrangeKeys.RowAct, act: () -> Unit): Boolean {
    if (e.key != androidx.compose.ui.input.key.Key.ButtonX || a != ArrangeKeys.RowAct.OPTIONS) return false
    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) act()
    return true
}

/** A page's name: the page in view in the text colour with an accent underline, the others secondary. A or a tap opens it.
 *  1.5.1 (custom pages): in Arrange A or a tap on the page in view's name, X on any name or a long press opens Page
 *  options ([onOptions], [ArrangeKeys.rowAct]); a typed name drawn as typed. */
@Composable
private fun PageTab(label: PageNames.PageLabel, current: Boolean, index: Int, count: Int, arranging: Boolean,
                    onOptions: ((Int) -> Unit)?, focusRequester: FocusRequester?, onStop: ((RowStop) -> Unit)?, onClick: () -> Unit) {
    val g = LocalGlass.current
    val stop = if (current) RowStop.TAB_HERE else RowStop.TAB_OTHER
    val opts by rememberUpdatedState(onOptions)
    val show by rememberUpdatedState(onClick)
    val a = ArrangeKeys.rowAct(ArrangeKeys.Key.A, stop, arranging && onOptions != null, true)
    val press: () -> Unit = { if (a == ArrangeKeys.RowAct.OPTIONS) opts?.invoke(index) else show() }
    val pressNow by rememberUpdatedState(press)
    val had = remember { booleanArrayOf(false) }
    // review F4: the page changed under the focused name (A on another name, L1 / R1): its stop changed with it, and a focus
    // callback is not run again for that, so the key line is told here
    val stopNow by rememberUpdatedState(onStop)
    LaunchedEffect(stop) { if (had[0]) stopNow?.invoke(stop) }
    // TalkBack: which page is in view, and where each is
    FocusableGlass(onClick = press, radius = Radii.Chip, strong = false, focusRequester = focusRequester,
        modifier = Modifier.rowStop(stop, onStop, had)
            .onKeyEvent { e -> rowKeyX(e, ArrangeKeys.rowAct(ArrangeKeys.Key.X, stop, arranging && onOptions != null, true)) { opts?.invoke(index) } }
            .semantics {
                selected = current
                contentDescription = app.wayfinder.ui.tr(PanelWords.pageOf(index, count)).let { of -> (if (label.typed) label.text else app.wayfinder.ui.tr(label.text)) + ", " + of }
            }) {
        // in Arrange the touch is this box's: a tap as A, a long press Page options (the button's own tap then never runs)
        Box(if (arranging && onOptions != null) Modifier.pointerInput(index) {
            detectTapGestures(onTap = { pressNow() }, onLongPress = { opts?.invoke(index) })
        } else Modifier) {
            PageName(label, if (current) g.textPrimary else g.textSecondary, MaterialTheme.typography.labelLarge,
                Modifier.padding(horizontal = TAB_PAD_DP.dp, vertical = 6.dp).drawWithContent {
                    drawContent()
                    if (current) drawRoundRect(g.accent, topLeft = Offset(0f, size.height - 2.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width, 2.dp.toPx()), cornerRadius = CornerRadius(1.dp.toPx()))
                })
        }
    }
}

/** 1.5.1 (custom pages): the + after the page names in Arrange: A or a tap opens New page; at four pages it is dimmed
 *  (the tertiary colour, never an alpha) and says why. */
@Composable
internal fun NewPageChip(enabled: Boolean, focusRequester: FocusRequester?, onStop: ((RowStop) -> Unit)?, onClick: () -> Unit) {
    val g = LocalGlass.current
    val go by rememberUpdatedState(onClick)
    val had = remember { booleanArrayOf(false) }
    FocusableGlass(onClick = {
        if (ArrangeKeys.rowAct(ArrangeKeys.Key.A, RowStop.NEW_PAGE, true, enabled) == ArrangeKeys.RowAct.NEW_PAGE) go()
        else panelPill(PanelWords.FOUR_PAGES)
    }, radius = Radii.Chip, strong = false, focusRequester = focusRequester, contentAlignment = Alignment.Center,
        modifier = Modifier.size(PLUS_DP.dp).rowStop(RowStop.NEW_PAGE, onStop, had)) {
        Icon(Icons.Rounded.Add, PanelWords.NEW_PAGE, tint = if (enabled) g.textSecondary else g.textTertiary, modifier = Modifier.size(20.dp))
    }
}

/** The numbers at the top (0 to [PanelDims.MAX_ROW_NUMBERS]): ONE power number, the 10 s average (PanelStats.watts). */
@Composable
private fun TopNumbers(stats: PanelStats) {
    val g = LocalGlass.current
    val ids = PanelPages.rowNumbers
    if (ids.isEmpty()) return
    UseHardware(stats)
    UseSlowReadsFor(stats, ids)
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

/** 1.5.1: any of [ids] needs the slower reads ([SLOW_READS]). Pure (PanelPageChangeTest). */
internal fun needsSlowReads(ids: Collection<String>): Boolean = ids.any { it in SLOW_READS }

/** The slower reads run while this shows readouts [ids] that need them (the Top row, Details); none needed, none asked. */
@Composable
internal fun UseSlowReadsFor(stats: PanelStats, ids: Collection<String>) {
    val slow = needsSlowReads(ids)
    DisposableEffect(stats, slow) { if (slow) stats.use(true); onDispose { if (slow) stats.use(false) } }
}

/** The ring around the guide's target (the accent). b3y (T40): dashed and thinner than the focus ring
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

/** 1.5.1 (GitHub, 2026-12-14: on a page change the two pages showed over one another): the page change, a
 *  fade-through. The old page fades out in [PanelDims.PAGE_OUT_MS]; the new one waits exactly that long, invisible, then
 *  fades in over [PanelDims.PAGE_IN_MS]: never two pages at once, in Glass (see-through cards) or Plain. Both move a
 *  [PanelDims.PAGE_NUDGE_PARTS]th of the width the way the pages go, so "next" and "previous" still read. Android's
 *  animation scale applies (off = a cut). */
internal object PageChange {
    /** 1 = to a later page (the new one comes from the right), -1 = to an earlier one. Pure (PanelPageChangeTest). */
    fun dir(from: Int, to: Int): Int = if (to > from) 1 else -1

    /** The nudge in px for a page [width] px wide, [dir] as [dir]. Pure. */
    fun nudge(width: Int, dir: Int): Int = width / PanelDims.PAGE_NUDGE_PARTS * dir

    /** The new page: waits the old one's fade out, then fades and nudges in. [wait] false: the page is still on screen
     *  (going back to it while it fades out, [backInTime]): it rises again at once, from where it was. */
    fun enter(dir: Int, wait: Boolean = true): EnterTransition {
        val after = if (wait) PanelDims.PAGE_OUT_MS else 0
        return fadeIn(tween(PanelDims.PAGE_IN_MS, delayMillis = after, easing = LinearOutSlowInEasing)) +
            slideInHorizontally(tween(PanelDims.PAGE_IN_MS, delayMillis = after, easing = LinearOutSlowInEasing)) { nudge(it, dir) }
    }

    /** Review (1.5.1): this change [from] -> [to] at [now] goes back to the page the last change ([lastFrom] -> [lastTo] at
     *  [lastAt]) left, while that page is still fading out: it is still drawn, so it needs no wait (the page it leaves for
     *  had not started to show). Pure (PanelPageChangeTest). */
    fun backInTime(lastFrom: Int, lastTo: Int, lastAt: Long, from: Int, to: Int, now: Long): Boolean =
        lastFrom >= 0 && to == lastFrom && from == lastTo && now - lastAt < PanelDims.PAGE_OUT_MS

    /** Whether a page is between two places: coming or going (touch waits: [stillWhileChanging]). */
    fun unsettled(m: PageMotion?): Boolean = m != null && (m.entering() || m.leaving())

    /** The old page: fades and nudges out at once, gone before the new one shows. */
    fun exit(dir: Int): ExitTransition =
        fadeOut(tween(PanelDims.PAGE_OUT_MS, easing = FastOutLinearInEasing)) +
            slideOutHorizontally(tween(PanelDims.PAGE_OUT_MS, easing = FastOutLinearInEasing)) { -nudge(it, dir) }
}

/** The last page change, for [PageChange.backInTime]. AnimatedContent may ask its transitionSpec more than once for one
 *  change: the same change gives the same answer (kept with it). */
internal class PageChangeClock {
    private var from = -1
    private var to = -1
    private var at = 0L
    private var back = false

    fun backInTime(from: Int, to: Int, now: Long): Boolean {
        if (from == this.from && to == this.to) return back
        back = PageChange.backInTime(this.from, this.to, this.at, from, to, now)
        this.from = from; this.to = to; this.at = now
        return back
    }
}

/**
 * Review (1.5.1): the coming page is placed over the going one, and waits [PanelDims.PAGE_OUT_MS] unseen: a touch that
 * starts while a page is between two places acts on nothing (a tile not yet seen took it). Its press and its lift are
 * taken here; its moves are left alone, so a swipe still turns the page ([pageSwipe]).
 */
private fun Modifier.stillWhileChanging(motion: PageMotion?): Modifier =
    if (motion == null) this else this.pointerInput(motion) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!PageChange.unsettled(motion)) return@awaitEachGesture
            down.consume()
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.forEach { if (!it.pressed && it.previousPressed) it.consume() }
                if (e.changes.none { it.pressed }) break
            }
        }
    }

/**
 * Review (1.5.1): false while this page waits out the old page's fade (and while it goes, if it never showed), then true
 * for good. A page only passed through (L1 / R1 twice) so never builds its shortcut map. The animation scale applies: when
 * the change ends sooner (scale off = a cut), so does the wait.
 */
@Composable
private fun rememberPageLanded(motion: PageMotion?): androidx.compose.runtime.State<Boolean> {
    val landed = remember(motion) { mutableStateOf(motion == null || !motion.entering()) }
    LaunchedEffect(motion) {
        if (landed.value || motion == null) return@LaunchedEffect
        kotlinx.coroutines.withTimeoutOrNull(PanelDims.PAGE_OUT_MS.toLong()) {
            androidx.compose.runtime.snapshotFlow { motion.entering() }.first { !it }
        }
        androidx.compose.runtime.snapshotFlow { motion.leaving() }.first { !it }
        landed.value = true
    }
    return landed
}

/** A coming page's tiles before it lands: none drawn yet (it is unseen), and no cell builds a map of its own. */
private val NO_TILES_YET = emptyMap<String, PanelTile>()

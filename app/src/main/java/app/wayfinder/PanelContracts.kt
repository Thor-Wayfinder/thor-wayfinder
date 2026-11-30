package app.wayfinder

import androidx.compose.runtime.compositionLocalOf

/** 1.5-beta3 (panel rework, spec 1.1): a widget's size in grid cells, [w] columns by [h] rows. */
data class CellSize(val w: Int, val h: Int) {
    val key: String get() = "${w}x$h"
    companion object {
        val S1x1 = CellSize(1, 1); val S2x1 = CellSize(2, 1); val S4x1 = CellSize(4, 1)
        val S2x2 = CellSize(2, 2); val S4x2 = CellSize(4, 2)
        val ALL = listOf(S1x1, S2x1, S4x1, S2x2, S4x2)
        fun of(key: String?): CellSize? = ALL.firstOrNull { it.key == key }
    }
}

/** 1.5-beta3 (panel rework): the panel's numbers in one place (dp, ms); the help texts read them. */
internal object PanelDims {
    const val PAGE_ROW_DP = 36
    const val GAP_DP = 8
    const val MIN_ROW_DP = 60
    const val SIDE_DP = 292
    const val PAGE_ANIM_MS = 200
    /** b3w (device pass V, C3): how long a lifted widget keeps asking for the focus it lost (a page's slide, twice). */
    const val LIFT_CLAIM_MS = 2L * PAGE_ANIM_MS
    const val SWIPE_DP = 56
    const val SWIPE_VELOCITY_DPS = 600
    const val EDGE_DP = 24
    const val EDGE_HOLD_MS = 500L
    const val MAX_ROW_NUMBERS = 2
    const val TOUR_ADVANCE_MS = 600L
    const val TOUR_OFFER_MAX = 3
    const val TOUR_CARD_MAX_DP = 460
}

/** How the next panel opening starts (the Hub's buttons). */
enum class PanelStart { NORMAL, ARRANGE, TOUR }

/** What a widget drawn in the grid gets from the panel (panel rework). */
internal class WidgetEnv(
    /** Closes the panel. */
    val close: () -> Unit,
    /** Closes the panel, then runs [block] after [ms] (an action that needs the screen). */
    val after: (ms: Long, block: () -> Unit) -> Unit,
    /** Reads the values again after [ms] (root writes land a moment later). */
    val refresh: (ms: Long) -> Unit,
    /** Opens the Details sheet (its last 10 minutes). */
    val openDetails: () -> Unit,
    /** Opens the App pairs dialog. */
    val openPairs: () -> Unit,
)

/** The size of the widget being drawn; null = not in the grid (the old panel). */
internal val LocalCellSize = compositionLocalOf<CellSize?> { null }

/** True while the panel arranges: widgets live but inert (no action, no focusable children). */
internal val LocalArranging = compositionLocalOf { false }

/** True on the top screen's side sheet (the 540 dp form); false full screen. */
internal val LocalPanelSheet = compositionLocalOf { false }

package app.wayfinder

import androidx.compose.runtime.compositionLocalOf
import kotlin.math.roundToInt

/** 1.5-beta3 (panel rework): a widget's size in grid cells, [w] columns by [h] rows. */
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
    /** 1.5.1 (GitHub, 2026-12-14: on a page change the two pages showed over one another, both moved only a fifth
     *  of the width and neither faded). A fade-through: the old page fades out in [PAGE_OUT_MS], and only then the new one
     *  fades in over [PAGE_IN_MS], so the two are never drawn together (Glass cards are see-through; a late first frame
     *  of the new page hides in its wait too). Both move [PAGE_NUDGE_PARTS]th of the width the way the pages go. */
    const val PAGE_OUT_MS = 80
    /** The new page's fade in, after its wait of [PAGE_OUT_MS] (see [PAGE_OUT_MS]). */
    const val PAGE_IN_MS = 140
    /** The nudge of a page change: the page width ÷ this, in the swipe's direction (the slide was a fifth). */
    const val PAGE_NUDGE_PARTS = 12
    /** A whole page change: the old page's fade out, then the new one's fade in. */
    const val PAGE_ANIM_MS = PAGE_OUT_MS + PAGE_IN_MS
    /** b3w (device pass V, C3): how long a lifted widget keeps asking for the focus it lost (a page's change, twice). */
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

/** 1.5.1 (page fade-through): where a page is in a page change. Both read the change's own state, so they are right at the
 *  moment they are called (a widget's loop asks before each costly read). */
internal class PageMotion(
    /** The page is going: fading out, or waiting to be dropped at the change's end. */
    val leaving: () -> Boolean,
    /** The page is coming: still in its wait or its fade in. */
    val entering: () -> Boolean,
)

/** The page change the drawn widget's page is in; null = not in a paged panel (the old panel, the Add list's preview). */
internal val LocalPageMotion = compositionLocalOf<PageMotion?> { null }

/** True while the panel arranges: widgets live but inert (no action, no focusable children). */
internal val LocalArranging = compositionLocalOf { false }

/** True on the top screen's side sheet (the 540 dp form); false full screen. */
internal val LocalPanelSheet = compositionLocalOf { false }

/** The debug widget gallery's fixed values (app/src/debug): what the widgets show instead of their live reads, so every
 *  widget draws the same at every size in Glass and Plain. Provided only there, never in src/main (SourceRulesTest): the
 *  panel and a release build always see null and read live as before. A null field = that state's empty value (no game,
 *  no app in front, nothing playing), not a live read; [screens] null = the live layout. */
internal data class WidgetSample(
    val fps: FpsView, val history: List<HistoryPoint?>, val seats: List<ControllerWords.Seat>, val pairs: List<String>,
    val session: PanelSession.Start?, val app: String?, val media: MediaNow.Live?, val mediaInfo: MediaSeek.Info?,
    val screens: ScreenLayout?, val detailsItems: List<String>, val detailsLook: CardSize,
    /** Brightness per screen (0..1, display id to level) and volume (top, bottom, 0..15): the sliders read nothing live. */
    val levels: Map<Int, Float>? = null, val volume: Pair<Int, Int>? = null,
    /** 1.5.1 (panel polish B2): the screen's refresh rate (Hz) the frame rate is judged against; the app in front's label
     *  (This app's settings). Null = the live read. */
    val refresh: Int? = null, val appLabel: String? = null,
    /** 1.5.1 (panel polish round 2, A19): the loading state (the sampler not read yet, a game in front: placeholders, never an
     *  empty text); App pairs' two apps per pair (null = the live pairs' apps; an app null = the fallback); This app's
     *  settings' state ([NowSample]); Performance's tuner ([tunerSet] true: [tuner] is the stand-in, null = none). */
    val loading: Boolean = false,
    val pairApps: List<Pair<String?, String?>>? = null,
    val now: NowSample? = null,
    val tunerSet: Boolean = false, val tuner: String? = null,
    /** 1.5.1 (album art): the Media card's cover (the gallery's own drawn picture); null = none (the app's icon). */
    val mediaCover: androidx.compose.ui.graphics.ImageBitmap? = null,
)

/** 1.5.1 (panel polish round 2, A19): This app's settings in the gallery: nothing of its own to keep ([BARE]), changed and
 *  keepable ([KEEP]), its own already ([OWN]); [own] and [eff] = stand-in texts for where they come from and what is in
 *  effect. */
internal data class NowSample(val state: State, val own: String? = null, val eff: List<String> = emptyList()) {
    enum class State { BARE, KEEP, OWN }
}

/** The gallery's fixed values ([WidgetSample]); null everywhere but the debug gallery. */
internal val LocalWidgetSample = androidx.compose.runtime.staticCompositionLocalOf<WidgetSample?> { null }

/** The seam's one rule: the gallery's fixed value when there is a sample and it has one, else the live read ([live] is
 *  then the only thing called; with no sample, always: the panel never has one). */
internal inline fun <T : Any> sampled(sample: WidgetSample?, pick: (WidgetSample) -> T?, live: () -> T): T =
    sample?.let(pick) ?: live()

/** 1.5.1 (#10): on a TV's own display the panel is drawn at the Thor's size: its short side is
 *  [PANEL_DP] tall, like the Thor's screens (a 1080p TV: 369 dpi, 832 x 468 dp). Pure (PanelScaleTest). */
internal object PanelScale {
    const val PANEL_DP = 468f

    /** The panel's density (dpi) on a screen whose short side is [shortSidePx]: [nativeDpi] but on a TV ([tv]). */
    fun densityDpi(shortSidePx: Int, nativeDpi: Int, tv: Boolean): Int =
        if (!tv || shortSidePx <= 0) nativeDpi else (shortSidePx * 160f / PANEL_DP).roundToInt().coerceAtLeast(1)

    /** [px] in dp at [dpi] (as Android's configuration counts screen dp: rounded down). */
    fun dp(px: Int, dpi: Int): Int = (px * 160f / dpi.coerceAtLeast(1)).toInt()
}

/** 1.5.1 (phase B): which widgets draw a title row in their shell (pure; PanelPiecesTest). */
internal object PanelLayoutRules {
    /** Brightness and volume draw their own (LevelHalf, at every size); Brightness and volume's two halves carry theirs. */
    private val OWN_TITLE = setOf("levels", "brightness", "volume")
    /** 1.5.1 (panel polish B2, PLAN 1): two rows high, the widgets whose content needs its name above it. */
    private val TWO_ROW_TITLE = setOf("details", "temps", "pads", "pairs")
    /** One row high: App pairs (its "All pairs" action) and Screen modes (its left title column is gone). */
    private val ONE_ROW_TITLE = setOf("pairs", "screens")

    /** 1.5.1 (panel polish B2): the final table. Performance never (its rows name themselves: the title said "Performance"
     *  twice); the level widgets never (their own); two rows high [TWO_ROW_TITLE]; one row high [ONE_ROW_TITLE] (a hero's
     *  caption carries its noun; Media's keys are 40 dp: 16 + 6 + 40 > 59). */
    fun showsTitle(kind: String, size: CellSize): Boolean = when {
        kind in OWN_TITLE || kind == "perf" -> false
        size.h >= 2 -> kind in TWO_ROW_TITLE
        else -> kind in ONE_ROW_TITLE
    }
}

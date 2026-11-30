package app.wayfinder

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.wayfinder.ui.ButtonKind
import app.wayfinder.ui.ButtonSize
import app.wayfinder.ui.GlassButton
import app.wayfinder.ui.modalSurface
import app.wayfinder.ui.GlyphText
import app.wayfinder.ui.Icon
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.Radii
import app.wayfinder.ui.Text
import kotlinx.coroutines.delay

/*
 * 1.5-beta3 (panel rework; 2026-11-28: "it needs to be simple, maybe a guided tutorial would be good?"):
 * the quick panel's short guide. A few steps over the REAL panel: a small card says what to do, the target is ringed, the
 * user does it and the card goes on by itself. Same look as the welcome tour (Tutorial.kt's TourCard: a strong glass of
 * Radii.Large, the 44 dp accent circle, the title, the body, a ticked task line, the dots), no new style. No scrim: the
 * panel stays usable. B leaves at any step, Start goes on; touch has Next and Leave. Never over a game unasked.
 */

/** The guide's memory, in `thor_panel` (backed up whole): seen once finished or left, and how many times it started. */
internal object PanelTour {
    const val SEEN = PanelPages.KEY_TOUR_SEEN
    const val OFFERS = PanelPages.KEY_TOUR_OFFERS
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_panel", Context.MODE_PRIVATE)
    fun seen(ctx: Context): Boolean = prefs(ctx).getBoolean(SEEN, false)
    fun markSeen(ctx: Context) = prefs(ctx).edit().putBoolean(SEEN, true).apply()
    fun starts(ctx: Context): Int = prefs(ctx).getInt(OFFERS, 0)
    /** One more start: a run the guide began by itself (an offer over a game and a run asked for are not counted:
     *  PanelTourRules.counts); the new count. */
    fun countStart(ctx: Context): Int {
        val n = starts(ctx) + 1
        prefs(ctx).edit().putInt(OFFERS, n).apply()
        return n
    }
}

/** The guide's pure rules (PanelTourTest). */
internal object PanelTourRules {
    enum class Start { RUN, OFFER, NONE }
    enum class Step { PAGES, ARRANGE, MOVE, ADD, DONE }
    /** What the panel tells the guide: a page changed, Arrange turned on, a widget moved, one added or removed, Done. */
    enum class Event { PAGE, ARRANGE, MOVE, ADD_REMOVE, DONE }

    /** b3z (O-Y6): the guide's ring shows with its card only: not while the Add list, a widget's options or the Top row options
     *  are open ([sheetOpen]). The free cell's dashed ring stayed drawn over the bottom screen's Add page (on its "Gyro"). */
    fun ringShown(running: Boolean, sheetOpen: Boolean): Boolean = running && !sheetOpen

    /** At a panel opening: [asked] (the Hub's Show me how, the chip) runs it; seen, or run [PanelDims.TOUR_OFFER_MAX] times
     *  ([starts] counts the runs only: an offer is free, final review), never again by itself; over a game only offered (the
     *  chip), it runs at the next opening on no game. */
    fun atOpen(seen: Boolean, asked: Boolean, overGame: Boolean, starts: Int): Start = when {
        asked -> Start.RUN
        seen || starts >= PanelDims.TOUR_OFFER_MAX -> Start.NONE
        overGame -> Start.OFFER
        else -> Start.RUN
    }

    /** b3x (device pass V, O-V4): what counts toward [PanelDims.TOUR_OFFER_MAX]: only a run the guide started by itself (an
     *  offer over a game is free, final review; a run the user asked for, Show me how or the chip, is free too: asking
     *  again never uses up the guide's own starts). */
    fun counts(start: Start, asked: Boolean): Boolean = start == Start.RUN && !asked

    /** The steps, in order: always the five (one page only: the first has no task, [task]; the words follow [touch]). */
    @Suppress("UNUSED_PARAMETER")
    fun steps(pages: Int, touch: Boolean): List<Step> = Step.values().toList()

    /** [e] does [step]'s task (one page only: the first step has none). */
    fun ticks(step: Step, e: Event, pages: Int): Boolean = when (step) {
        Step.PAGES -> pages > 1 && e == Event.PAGE
        Step.ARRANGE -> e == Event.ARRANGE
        Step.MOVE -> e == Event.MOVE
        Step.ADD -> e == Event.ADD_REMOVE
        Step.DONE -> e == Event.DONE
    }

    /** Arrange left before the guide's last step: back to its Arrange step (the next steps happen in Arrange). */
    fun afterDone(step: Step): Step = if (step == Step.MOVE || step == Step.ADD) Step.ARRANGE else step

    /** On the bottom screen the card sits over the half of the panel away from its target. */
    fun cardAtTop(targetTop: Float, targetBottom: Float, height: Float): Boolean = (targetTop + targetBottom) / 2f > height / 2f

    /** b3y (T40): the last step (Done, at the top) also keeps the card off the widget just added ([newTop] / [newBottom], the
     *  focused cell; null: none known): in the lower half, the card goes to the top, under its target ([cardBelowTarget]). */
    fun cardAtTopLast(targetTop: Float, targetBottom: Float, newTop: Float?, newBottom: Float?, height: Float): Boolean =
        if (newTop != null && newBottom != null) (newTop + newBottom) / 2f > height / 2f else cardAtTop(targetTop, targetBottom, height)
    /** The card at the top with its target in the top half too: it starts under the target (it covered Done). */
    fun cardBelowTarget(atTop: Boolean, targetTop: Float, targetBottom: Float, height: Float): Boolean =
        atTop && (targetTop + targetBottom) / 2f <= height / 2f

    /** b3y (T40): the guide's ring (dp): thinner than the focus ring (2 dp) and dashed, [DASH_DP] on, [GAP_DP] off. */
    const val RING_DP = 1.5f
    const val RING_HC_DP = 2.5f
    const val DASH_DP = 6f
    const val GAP_DP = 4f
}

/** The guide's words (SPEC 10.3), exact: the hand's buttons for a controller, the gestures after a touch. No dash. */
internal object PanelTourWords {
    const val NEXT = "Next ›"
    const val LEAVE = "Leave"

    fun title(s: PanelTourRules.Step): String = when (s) {
        PanelTourRules.Step.PAGES -> "Your panel has pages"
        PanelTourRules.Step.ARRANGE -> "Arrange it right here"
        PanelTourRules.Step.MOVE -> "Move one"
        PanelTourRules.Step.ADD -> "Add or remove"
        PanelTourRules.Step.DONE -> "That's it"
    }

    fun body(s: PanelTourRules.Step, pages: Int, touch: Boolean): String = when (s) {
        PanelTourRules.Step.PAGES -> when {
            pages <= 1 -> "Nothing scrolls now: everything fits on one page."
            touch -> "Nothing scrolls now. Swipe, or tap a page name."
            else -> "Nothing scrolls now. ${Say.key(ThorButton.L1)} and ${Say.key(ThorButton.R1)} change the page."
        }
        PanelTourRules.Step.ARRANGE -> "Arrange changes the panel as it looks. Everything saves as you go."
        PanelTourRules.Step.MOVE -> if (touch) "Hold one and drag it. The others make room."
            else "${Say.keyMenu(ThorButton.A)} lifts the one you are on, the D-pad moves it, ${Say.keyMenu(ThorButton.A)} drops it. The others make room."
        PanelTourRules.Step.ADD -> if (touch) "Tap an empty spot to see what fits. The minus removes one."
            else "${Say.keyMenu(ThorButton.A)} on an empty spot shows what fits there. ${Say.keyMenu(ThorButton.Y)} removes the one you are on: it waits in that list."
        PanelTourRules.Step.DONE -> if (touch) "Tap one for its size. Tap Done when you are done."
            else "${Say.keyMenu(ThorButton.X)} changes a size. ${Say.keyMenu(ThorButton.B)} when you are done."
    }

    /** The step's task (ticked when done); null = none (one page only). */
    fun task(s: PanelTourRules.Step, pages: Int): String? = when (s) {
        PanelTourRules.Step.PAGES -> if (pages > 1) "Go to another page" else null
        PanelTourRules.Step.ARRANGE -> "Press Arrange"
        PanelTourRules.Step.MOVE -> "Move one"
        PanelTourRules.Step.ADD -> "Add or remove one"
        PanelTourRules.Step.DONE -> "Leave Arrange"
    }

    /** The controller's footer line: Start goes on, B leaves. */
    fun footer(): String = "${Say.key(ThorButton.START)} next · ${Say.keyMenu(ThorButton.B)} leave"

    fun icon(s: PanelTourRules.Step): ImageVector = when (s) {
        PanelTourRules.Step.PAGES -> Icons.Rounded.Layers
        PanelTourRules.Step.ARRANGE -> Icons.Rounded.Edit
        PanelTourRules.Step.MOVE -> Icons.Rounded.OpenWith
        PanelTourRules.Step.ADD -> Icons.Rounded.AddCircleOutline
        PanelTourRules.Step.DONE -> Icons.Rounded.CheckCircle
    }
}

/** The guide while the panel is open (Compose state). [onSeen] marks it seen (finished or left). */
internal class PanelTourState(private val onSeen: () -> Unit = {}) {
    var running by mutableStateOf(false)
        private set
    var index by mutableIntStateOf(0)
        private set
    var ticked by mutableStateOf(false)
        private set
    /** Over a game this opening: the Top row's "Show me how" chip instead of the guide. */
    var offered by mutableStateOf(false)
    /** The panel's page count, for the first step's task. */
    var pages = 1
    val steps = PanelTourRules.steps(1, false)

    fun begin() { running = true; index = 0; ticked = false; offered = false }
    fun current(): PanelTourRules.Step? = if (running) steps.getOrNull(index) else null

    /** Something happened on the panel: the step's task ticks (the card goes on by itself, [PanelDims.TOUR_ADVANCE_MS]). */
    fun note(e: PanelTourRules.Event) {
        val s = current() ?: return
        if (e == PanelTourRules.Event.DONE && s != PanelTourRules.Step.DONE) {
            val back = PanelTourRules.afterDone(s)
            if (back != s) { index = steps.indexOf(back); ticked = false }
            return
        }
        if (!ticked && PanelTourRules.ticks(s, e, pages)) ticked = true
    }

    fun advance() { if (index < steps.lastIndex) { index++; ticked = false } else finish() }

    /** Finished or left: seen, for good. */
    fun finish() {
        if (!running) return
        running = false; ticked = false
        onSeen()
    }
}

/** The guide's card (and its timing): beside the panel on the top screen ([sheetSide]), else over the half of the panel
 *  away from its target. No scrim. */
@Composable
internal fun PanelTourLayer(tour: PanelTourState, layout: PanelLayout, ui: PanelUi, sheetSide: Boolean, touch: Boolean,
                            targets: HashMap<String, LayoutCoordinates>, onNext: () -> Unit, onLeave: () -> Unit) {
    val step = tour.current() ?: return
    tour.pages = layout.pages.size
    // a step whose task is done goes on by itself; the Arrange step finds Arrange already on
    LaunchedEffect(tour.index, ui.arranging) {
        if (step == PanelTourRules.Step.ARRANGE && ui.arranging) tour.note(PanelTourRules.Event.ARRANGE)
    }
    LaunchedEffect(tour.ticked, tour.index) {
        if (!tour.ticked) return@LaunchedEffect
        delay(PanelDims.TOUR_ADVANCE_MS)
        if (tour.current() == PanelTourRules.Step.DONE) tour.finish() else tour.advance()
    }
    if (sheetSide) {
        Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            PanelTourCard(tour, step, layout.pages.size, touch, onNext, onLeave)
        }
        return
    }
    val rect = tourTarget(step, ui, targets)
    val root = targets[TARGET_ROOT]?.takeIf { it.isAttached }
    val h = root?.size?.height?.toFloat() ?: 0f
    // b3y (T40): the last step keeps the card off the widget just added (the focused cell), under Done when at the top
    val added = if (step == PanelTourRules.Step.DONE && root != null) ui.focused?.takeIf { !it.startsWith("free:") }
        ?.let { targets["cell:$it"] }?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it) } else null
    val atTop = rect != null && root != null && (if (step == PanelTourRules.Step.DONE)
        PanelTourRules.cardAtTopLast(rect.top, rect.bottom, added?.top, added?.bottom, h) else PanelTourRules.cardAtTop(rect.top, rect.bottom, h))
    val below = rect != null && PanelTourRules.cardBelowTarget(atTop, rect.top, rect.bottom, h)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val topRoom = if (below && rect != null) with(density) { rect.bottom.toDp() } else 0.dp
    Box(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp, top = 12.dp + topRoom),
        contentAlignment = if (atTop) Alignment.TopCenter else Alignment.BottomCenter) {
        Box(Modifier.widthIn(max = PanelDims.TOUR_CARD_MAX_DP.dp)) { PanelTourCard(tour, step, layout.pages.size, touch, onNext, onLeave) }
    }
}

/** The ring around the guide's target, over the panel (read again a few times a second while the guide runs). */
@Composable
internal fun PanelTourRing(tour: PanelTourState, ui: PanelUi, targets: HashMap<String, LayoutCoordinates>) {
    val step = tour.current() ?: return
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(RING_EVERY_MS); frame++ } }
    @Suppress("UNUSED_EXPRESSION") frame
    RingOver(tourTarget(step, ui, targets))
}

private const val RING_EVERY_MS = 250L

/** Where the step's target is, in the panel's root coordinates: the page names, Arrange (Done in Arrange), the cell in
 *  focus, a free spot. */
private fun tourTarget(step: PanelTourRules.Step, ui: PanelUi, targets: HashMap<String, LayoutCoordinates>): Rect? {
    val root = targets[TARGET_ROOT]?.takeIf { it.isAttached } ?: return null
    fun at(k: String?): Rect? = k?.let { targets[it] }?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it) }
    val focusedCell = ui.focused?.let { if (it.startsWith("free:")) it else "cell:$it" }
    val anyCell = targets.entries.firstOrNull { it.key.startsWith("cell:") && it.value.isAttached }?.key
    val anyFree = targets.entries.firstOrNull { it.key.startsWith("free:") && it.value.isAttached }?.key
    return when (step) {
        PanelTourRules.Step.PAGES -> at(TARGET_NAMES)
        PanelTourRules.Step.ARRANGE, PanelTourRules.Step.DONE -> at(TARGET_ARRANGE)
        PanelTourRules.Step.MOVE -> at(focusedCell?.takeIf { it.startsWith("cell:") }) ?: at(anyCell)
        PanelTourRules.Step.ADD -> at(anyFree) ?: at(focusedCell) ?: at(anyCell)
    }
}

/** The card: Tutorial.kt's TourCard layout in the panel's size (the same tokens), on a sheet's card (b3w). */
@Composable
private fun PanelTourCard(tour: PanelTourState, step: PanelTourRules.Step, pages: Int, touch: Boolean, onNext: () -> Unit, onLeave: () -> Unit) {
    val g = LocalGlass.current
    val task = PanelTourWords.task(step, pages)
    // final review: a tap on the card is the card's (it went to the tile or widget under it: a shortcut launched)
    // b3w (device pass V, I3): the card sits over the panel's own cards, so it is a sheet's card (opaque, as Arrange's
    // sheets): the glass card let the cards under it show through in Glass Dark, its words and buttons unreadable
    Box(Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.semantics {
        liveRegion = LiveRegionMode.Polite
        customActions = listOf(CustomAccessibilityAction(PanelTourWords.NEXT) { onNext(); true },
            CustomAccessibilityAction(PanelTourWords.LEAVE) { onLeave(); true })
    }.modalSurface(g, RoundedCornerShape(Radii.Large))) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).background(g.accent.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(PanelTourWords.icon(step), null, tint = g.accent, modifier = Modifier.size(24.dp))
                }
                Text(PanelTourWords.title(step), color = g.textPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            GlyphText(PanelTourWords.body(step, pages, touch), color = g.textSecondary, style = MaterialTheme.typography.bodyMedium)
            if (task != null) {
                val done = tour.ticked
                Row(Modifier.fillMaxWidth().background(g.accent.copy(alpha = if (done) 0.05f else 0.10f), RoundedCornerShape(Radii.Row))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                        tint = if (done) g.positive else g.textTertiary, modifier = Modifier.size(22.dp))
                    Text(task, color = g.textPrimary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    repeat(tour.steps.size) { k ->
                        Box(Modifier.padding(3.dp).size(if (k == tour.index) 8.dp else 6.dp)
                            .background(if (k == tour.index) g.accent else g.textTertiary.copy(alpha = 0.4f), CircleShape))
                    }
                }
                // the controller stays on the panel: touch's buttons are not focus stops
                if (touch) {
                    GlassButton(PanelTourWords.LEAVE, onLeave, Modifier.focusProperties { canFocus = false }, kind = ButtonKind.QUIET,
                        size = ButtonSize.COMPACT)
                    GlassButton(PanelTourWords.NEXT, onNext, Modifier.focusProperties { canFocus = false }, kind = ButtonKind.PRIMARY,
                        size = ButtonSize.COMPACT)
                } else GlyphText(PanelTourWords.footer(), color = g.textTertiary, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

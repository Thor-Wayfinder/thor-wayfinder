package app.wayfinder.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import app.wayfinder.ui.Icon
import app.wayfinder.ui.Text
import app.wayfinder.ui.UserText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wayfinder.ThorButton
import app.wayfinder.ui.ButtonGlyph
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.ScreenIcon
import app.wayfinder.ui.accentFill
import app.wayfinder.ui.glassBevel
import app.wayfinder.ui.keyRing
import app.wayfinder.ui.Radii
import app.wayfinder.ui.fillChip
import app.wayfinder.ui.fillSubtle
import app.wayfinder.ui.fillWell
import app.wayfinder.ui.keyFill
import app.wayfinder.ui.pressVeil
import app.wayfinder.ui.surfaceOverlay
import app.wayfinder.ui.surfaceSolid
import app.wayfinder.ui.boardWords
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Thor Keyboard, shared by both hosts:
 *  - [overlay] = true: it owns a whole screen (the text field is on the OTHER screen),
 *    so the top bar shows a live preview of what you're typing;
 *  - false: a normal keyboard at the bottom of the same screen.
 *  1.5.1 (GitHub #169): [compact], an overlay on half a screen (the field's own screen, one screen or a TV): the preview
 *  line and the overlay's look, with the keyboard window's sizes (the big ones were cramped in half a screen).
 */
/** The field's text on either side of the cursor. */
data class Preview(val before: String, val after: String)

@Composable
fun ThorKeyboardPanel(
    kb: KeyboardController,
    overlay: Boolean,
    preview: Preview,
    modifier: Modifier = Modifier,
    onHide: () -> Unit,
    /** The move button's words, [KeyboardWords.move]: "Move up" / "Move down" (build 18, KB2) — null = no other screen. */
    moveLabel: String?,
    onMove: () -> Unit,
    compact: Boolean = false,
) = androidx.compose.runtime.CompositionLocalProvider(app.wayfinder.ui.LocalPadLook provides app.wayfinder.ButtonNames.handLook) {
    // dev build 15 (WP2): the badges name the buttons of the controller in hand (IME and overlay alike), as menuSwap
    // picks them
    val g = LocalGlass.current
    // 1.5-beta2: no dead space between keys, like other keyboards. The gaps (6 dp between keys, 6 / 8 dp between
    // rows) and the board's margins belong to the keys' touch areas: half a gap on each side, the whole margin at an edge
    // ([KeyGeometry], review R4: the edges took no touch). Each key draws its face that far in, so the faces are the size
    // and place they were (review R3: wide keys too)
    // 1.5.1 (GitHub #169): the big sizes for an overlay on a whole screen only; half-screen keys take the window's
    val big = overlay && !compact
    val rowGap = keyInset(big) * 2
    Column(
        modifier
            // The overlay has the system blur behind it; the IME window doesn't — so
            // it gets a nearly opaque base, or the app's text shows through the keys.
            .background(if (overlay) g.surfaceOverlay else g.surfaceSolid)
            .padding(top = 6.dp),
    ) {
        Box(Modifier.padding(horizontal = BOARD_SIDE)) { TopBar(kb, overlay, big, preview, onHide, moveLabel, onMove) }
        // 1.5-beta3 (step K): on the other screen the top bar keeps the preview (what is being composed drawn at
        // the cursor, underlined), so a composing layout's candidates get a row of their own under it, there while the
        // layout is in use (the keys don't jump when typing starts). In the keyboard window the top bar shows them.
        // 1.5-beta4 (Korean): no row for an engine with no candidates: its syllable shows in the preview at the cursor
        if (overlay && kb.candidatesRow())
            Box(Modifier.padding(horizontal = BOARD_SIDE).padding(top = rowGap).fillMaxWidth().height(if (big) CAND_ROW_BIG else CAND_ROW)) {
                if (kb.isComposing()) CandidateRow(kb, big = big, Modifier.fillMaxSize())
            }
        if (kb.helpOpen) {
            // review fix (step L): on a plate while the keys are see-through (boardWords: its words are on the board)
            // step K: one more line while composing
            KeyboardControlsLegend(composing = kb.isComposing(), spaceConverts = kb.composer?.spaceConverts == true,
                candidates = kb.composer?.offersCandidates != false, clipPage = kb.xOnClip(),   // 1.5.1 (final review): X's line only when X deletes a clip
                modifier = Modifier.fillMaxWidth().weight(1f)
                .padding(start = BOARD_SIDE, end = BOARD_SIDE, top = rowGap, bottom = BOARD_BOTTOM).boardWords(g), big = big)
        } else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            KeyRows(kb, big, maxWidth.value, maxHeight.value)
        }
    }
}

/** 1.5-beta2 (no dead space, review R3 / R4): the key rows filling [width] x [height] dp, every touch area against its
 *  neighbours and the board's edges ([KeyGeometry]), each face inset by its share of the old gaps and margins. A function of
 *  its own: one more lambda level in the panel risks the Compose compiler's StackOverflow (see [KeyboardControlsLegend]). */
@Composable
private fun KeyRows(kb: KeyboardController, overlay: Boolean, width: Float, height: Float) {
    // fix round b4i (review): the keys run left to right whatever the system's language, as every keyboard's do (an
    // Arabic or Hebrew system mirrored the rows: q drawn on the right, while swipe's board ([KeyGeometry.glideBoard]) and
    // the controller's ←/→ count from the left). A held key's options still run the system's way ([KeyCap]'s optionsRtl:
    // the top bar's row is not mirrored back)
    val optionsRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        KeyGrid(kb, overlay, width, height, optionsRtl)
    }
}

/** [KeyRows]' grid, left to right. A function of its own (the Compose compiler's StackOverflow on nested lambdas). */
@Composable
private fun KeyGrid(kb: KeyboardController, overlay: Boolean, width: Float, height: Float, optionsRtl: Boolean) {
    val inset = keyInset(overlay)
    val rowGap = inset * 2
    val rows = kb.rows()
    // 1.5.1 (kb, GitHub #160): the clipboard page keeps a row's room for each text not copied yet, above its bottom row, so its
    // rows keep a steady height ([ClipRows.spare]); with nothing copied that room says so
    val spare = ClipRows.spare(kb.page == Page.CLIPBOARD, rows.size)
    // 1.5-beta2 (Q7): the number row a little lower than the letters (the same-screen keyboard grows for it)
    val touched = if (spare > 0) KeyGeometry.touch(List(rows.size - 1) { 1f } + spare.toFloat() + 1f, height,
        gap = rowGap.value, start = rowGap.value, end = BOARD_BOTTOM.value)
    else KeyGeometry.touch(rows.indices.map { r -> if (r == 0 && kb.numberRowShown()) 0.8f else 1f }, height,
        gap = rowGap.value, start = rowGap.value, end = BOARD_BOTTOM.value)
    val heights = if (spare > 0) touched.dropLast(2) + touched.last() else touched
    val spareHeight = if (spare > 0) touched[touched.size - 2] else 0f
    // 1.5-beta4 (batch 7, swipe typing): the glide layer over the keys ([glideInput]); its trail is drawn over them
    val trail = remember { GlideTrail() }
    Column(Modifier.fillMaxSize().glideInput(kb, overlay, trail, LocalGlass.current.accent)) {
        rows.forEachIndexed { r, row ->
            if (spare > 0 && r == rows.lastIndex) ClipSpare(empty = rows.size == 1, Modifier.fillMaxWidth().weight(spareHeight.coerceAtLeast(0.01f)))
            val widths = KeyGeometry.touch(row.map { it.weight }, width, gap = KEY_SIDE.value * 2, start = BOARD_SIDE.value, end = BOARD_SIDE.value)
            Row(Modifier.fillMaxWidth().weight(heights[r].coerceAtLeast(0.01f))) {
                row.forEachIndexed { c, key ->
                    val face = PaddingValues(start = if (c == 0) BOARD_SIDE else KEY_SIDE, top = if (r == 0) rowGap else inset,
                        end = if (c == row.lastIndex) BOARD_SIDE else KEY_SIDE, bottom = if (r == rows.lastIndex) BOARD_BOTTOM else inset)
                    KeyCap(kb, key, r, c, focused = kb.focus == r to c, big = overlay, face = face, optionsRtl = optionsRtl,
                        modifier = Modifier.weight(widths[c].coerceAtLeast(0.01f)).fillMaxHeight())
                }
            }
        }
    }
}

/** 1.5.1 (kb, GitHub #160): the clipboard page's room for the texts not copied yet; [empty] (nothing copied): it says so. A
 *  function of its own (the Compose compiler's StackOverflow on nested lambdas). */
@Composable
private fun ClipSpare(empty: Boolean, modifier: Modifier) {
    Box(modifier.padding(horizontal = BOARD_SIDE), contentAlignment = Alignment.Center) {
        if (empty) Text(KeyboardWords.CLIP_EMPTY, color = LocalGlass.current.textTertiary, fontSize = 16.sp, maxLines = 2)
    }
}

/** 1.5.1 (kb): the clipboard page's spare rows, pure (KeyboardQolTest): on that page ([clipPage]) with [rows] rows (the texts
 *  and the bottom row), a row's room for each text short of [ClipHistory.MAX]. */
internal object ClipRows {
    fun spare(clipPage: Boolean, rows: Int): Int = if (!clipPage) 0 else (ClipHistory.MAX - (rows - 1)).coerceAtLeast(0)
}

/** 1.5-beta4 (batch 7, swipe typing, GitHub D#123; G3): the finger's path while it glides, for its
 *  trail (Compose state: a new point redraws). */
internal class GlideTrail {
    val points = ArrayList<androidx.compose.ui.geometry.Offset>()
    var version by mutableIntStateOf(0)
        private set
    fun add(p: androidx.compose.ui.geometry.Offset) { points += p; if (points.size > TRAIL_POINTS) points.removeAt(0); version++ }
    fun clear() { if (points.isNotEmpty()) { points.clear(); version++ } }
}

/** G3: the trail's last points (the older ones fade, then go). */
private const val TRAIL_POINTS = 64

/** G3: a glide over the key rows, read in the Initial pass so the keys see each event after it. A finger that went down on a
 *  letter and slides across keys before the long-press time ([KeyboardRules.glideStarts]) glides: from then on its events
 *  are consumed (the key it started on types nothing: a consumed event cancels its press), its path is kept and drawn in the
 *  accent, and at the lift the path is decoded ([KeyboardController.glideEnd]). Anything else is left to the keys as before:
 *  a tap, a hold and its sideways slide (the accents), Space and Backspace, a start on a digit or the bottom row. */
private fun Modifier.glideInput(kb: KeyboardController, overlay: Boolean, trail: GlideTrail, color: Color): Modifier =
    pointerInput(kb, overlay) { glideGestures(kb, overlay, trail) }
        .drawWithContent { drawContent(); drawTrail(trail, color, 6.dp.toPx()) }

/** G3: [glideInput]'s gesture. A function of its own (the Compose compiler's StackOverflow on nested lambdas). */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.glideGestures(kb: KeyboardController, overlay: Boolean, trail: GlideTrail) {
    val initial = androidx.compose.ui.input.pointer.PointerEventPass.Initial
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = initial)
        if (!kb.canGlide()) return@awaitEachGesture
        val d = density
        val board = KeyGeometry.glideBoard(kb.rows(), kb.numberRowShown(), overlay, kb.layout.rows.flatten(), size.width / d, size.height / d)
        val start = board.keyAt(down.position.x / d, down.position.y / d)
        if (start < 0) return@awaitEachGesture
        val path = ArrayList<androidx.compose.ui.geometry.Offset>()
        path += down.position
        val longMs = viewConfiguration.longPressTimeoutMillis
        var gliding = false
        try {
            while (true) {
                val ev = awaitPointerEvent(initial)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                path += c.position
                if (!gliding) {
                    if (!c.pressed) break                                       // a tap: the key's own
                    val held = c.uptimeMillis - down.uptimeMillis
                    val left = board.keyAt(c.position.x / d, c.position.y / d) != start
                    if (!KeyboardRules.glideStarts((c.position - down.position).getDistance() / d, board.keyW, held, longMs, left)) {
                        if (held >= longMs) break                               // a hold: the key's own (its accents)
                        continue
                    }
                    gliding = true
                    kb.glideBegin()
                    for (p in path) trail.add(p)
                } else trail.add(c.position)
                c.consume()
                if (!c.pressed) {
                    kb.glideEnd(FloatArray(path.size * 2) { i -> (if (i % 2 == 0) path[i / 2].x else path[i / 2].y) / d }, board)
                    break
                }
            }
        } finally { trail.clear() }
    }
}

/** G3: the trail, 6 dp, its older part fainter. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTrail(trail: GlideTrail, color: Color, width: Float) {
    if (trail.version < 0) return                                               // read: a new point redraws
    val p = trail.points
    for (i in 1 until p.size) drawLine(color.copy(alpha = 0.25f + 0.65f * i / p.size), p[i - 1], p[i], width,
        androidx.compose.ui.graphics.StrokeCap.Round)
}

/** 1.5-beta2 (no dead space, review R3 / R4): the touch areas along one line of keys (a row across, or the rows down), in dp.
 *  The faces share by [weights] what was theirs before: [length] less the [gap] between faces and the margins before the
 *  first face ([start]) and after the last one ([end]). Each touch area = its face, half a gap on each inner side and the
 *  whole margin on an edge side: they add up to [length], nothing on the board is outside a key. Pure (KeyboardTouchGapTest). */
internal object KeyGeometry {
    fun touch(weights: List<Float>, length: Float, gap: Float, start: Float, end: Float): List<Float> {
        val n = weights.size
        if (n == 0) return emptyList()
        val sum = weights.sum()
        if (sum <= 0f) return List(n) { length / n }
        val faces = (length - start - end - gap * (n - 1)).coerceAtLeast(0f)
        return weights.mapIndexed { i, w -> w / sum * faces + (if (i == 0) start else gap / 2) + (if (i == n - 1) end else gap / 2) }
    }

    /** 1.5-beta4 (batch 7, swipe typing): the letters page's letter keys ([letters]: the layout's rows, flattened) on a board
     *  of [width] x [height] dp, laid out as [KeyRows] does (the same [touch] calls, the number row's 0.8 when it shows), for
     *  the glide decoder. [rows] = [KeyboardController.rows] of the letters page. Pure (GlideDecoderTest). */
    fun glideBoard(rows: List<List<KeySpec>>, numberRow: Boolean, overlay: Boolean, letters: List<String>, width: Float, height: Float): GlideBoard {
        val rowGap = keyInset(overlay).value * 2
        val heights = touch(rows.indices.map { r -> if (r == 0 && numberRow) 0.8f else 1f }, height, gap = rowGap, start = rowGap, end = BOARD_BOTTOM.value)
        val first = if (numberRow) 1 else 0
        val want = letters.toHashSet()
        val keys = ArrayList<String>(); val l = ArrayList<Float>(); val t = ArrayList<Float>(); val r = ArrayList<Float>(); val b = ArrayList<Float>()
        var y = 0f
        rows.forEachIndexed { ri, row ->
            val widths = touch(row.map { it.weight }, width, gap = KEY_SIDE.value * 2, start = BOARD_SIDE.value, end = BOARD_SIDE.value)
            var x = 0f
            row.forEachIndexed { c, key ->
                if (ri in first..first + 2 && key.kind == KeyKind.CHAR && key.text in want) {
                    keys += key.text; l += x; t += y; r += x + widths[c]; b += y + heights[ri]
                }
                x += widths[c]
            }
            y += heights[ri]
        }
        return GlideBoard(keys, l.toFloatArray(), t.toFloatArray(), r.toFloatArray(), b.toFloatArray())
    }
}

@Composable
private fun TopBar(kb: KeyboardController, overlay: Boolean, big: Boolean, preview: Preview, onHide: () -> Unit, moveLabel: String?, onMove: () -> Unit) {
    val g = LocalGlass.current
    // [overlay]: the preview line; [big] (1.5.1, GitHub #169): the overlay's big sizes (not on half a screen: 48 dp, the
    // preview line's text still fits)
    Row(
        Modifier.fillMaxWidth().height(if (big) 64.dp else if (overlay) 48.dp else 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val popup = kb.popup
        // 1.5.1 (kb, GitHub #160): the copied texts are a page of their own now (Page.CLIPBOARD), no strip here
        if (popup != null) {
            // Accents for the held key — tap one (or ←/→ + A with the controller). Build 18 review (KB4): the row scrolls and
            // the lit option is scrolled into sight — beside the bar's buttons the bottom screen has room for about three
            // boxes, and the ones past them were squeezed to nothing (unseen, untappable, picked blind).
            val box = if (big) 56.dp else 40.dp
            val gap = 6.dp
            val accScroll = remember(popup) { androidx.compose.foundation.ScrollState(0) }
            var viewW by remember { androidx.compose.runtime.mutableIntStateOf(0) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.LaunchedEffect(popup, kb.popupIndex, viewW) {
                if (viewW <= 0) return@LaunchedEffect
                val boxPx = with(density) { box.roundToPx() }
                val left = kb.popupIndex * (boxPx + with(density) { gap.roundToPx() })
                val to = when {
                    left < accScroll.value -> left
                    left + boxPx > accScroll.value + viewW -> left + boxPx - viewW
                    else -> return@LaunchedEffect
                }
                accScroll.animateScrollTo(to)
            }
            Row(Modifier.weight(1f).onSizeChanged { viewW = it.width }.horizontalScroll(accScroll),
                horizontalArrangement = Arrangement.spacedBy(gap)) {
                popup.second.forEachIndexed { i, opt ->
                    val sel = i == kb.popupIndex
                    Box(
                        Modifier.size(box).clip(RoundedCornerShape(Radii.KeyCap))
                            .background(if (sel) g.accent else g.fillChip)
                            .pointerInput(opt) { detectTapGestures { kb.choosePopup(opt) } },
                        contentAlignment = Alignment.Center,
                    ) { UserText(opt, color = if (sel) g.onAccent else g.textPrimary, fontSize = if (big) 26.sp else 20.sp) }
                }
                Box(Modifier.size(box).boardWords(g, pad = false).pointerInput(Unit) { detectTapGestures { kb.choosePopup(null) } },
                    contentAlignment = Alignment.Center) { Text("×", color = g.textSecondary, fontSize = 18.sp) }
            }
        } else if (kb.glidedWord != null && kb.glideAlts.isNotEmpty()) {
            // 1.5-beta4 (swipe typing, H14 iii): the glided word and the others it could be, until the next key: a tap on one
            // puts it in its place. In the keyboard window's empty slot; on the other screen in place of the preview line
            GlideRow(kb, big, Modifier.weight(1f).fillMaxHeight())
        } else if (overlay) {
            // What you're typing on the other screen, right here. b3za (seeth rule): see-through keys keep the typed text on a
            // solid backing (the board's colour, full alpha), as the labels and the ring: the page behind showed through it
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(Radii.Control))
                    .background(previewBacking(g))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) { PreviewLine(preview, kb.composing) }
        // step K: in the keyboard window, the candidates (first box: what is being composed) while composing
        } else if (kb.isComposing()) CandidateRow(kb, big = false, Modifier.weight(1f).fillMaxHeight())
        else Spacer(Modifier.weight(1f))
        // build 18 (KB2): the legend's key says what it opens ("?" read as a question); the move button says what it does,
        // with the screen it sends the keys to (ScreenIcon — "▲ Top screen" read as PlayStation's △ and as a status)
        // b18n (N3-ui 1): the controller lights them too (Up from the top key row, KeyboardController.BAR) — A presses the lit one
        val lit = kb.focusedBar()
        BarButton(Icons.Rounded.SportsEsports, KeyboardWords.BUTTONS, { kb.toggleHelp() }, badge = if (kb.padActive) ThorButton.L3 else null,
            lit = lit == BarKey.BUTTONS)
        if (moveLabel != null) BarButton(null, moveLabel, onMove, screenTop = moveLabel == KeyboardWords.MOVE_UP, lit = lit == BarKey.MOVE)
        BarButton(Icons.Rounded.KeyboardHide, null, onHide, badge = if (kb.padActive) app.wayfinder.ButtonEngine.menuSwap(ThorButton.B) else null,
            lit = lit == BarKey.HIDE)
    }
}

/**
 * The overlay's preview of the field: its text around the cursor, or the placeholder. Build 18 (KB2): the placeholder
 * fits ("Types into the top screen" was cut to "Types into the top" beside the button badges) and a long text keeps its
 * end and the cursor in sight — the start is cut instead of the cursor.
 */
@Composable
private fun PreviewLine(preview: Preview, composing: String = "") {
    val g = LocalGlass.current
    if (preview.before.isEmpty() && preview.after.isEmpty() && composing.isEmpty()) {
        Text(KeyboardWords.TYPE_HERE, color = g.textTertiary, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val shownAfter = if (preview.after.length > 24) preview.after.take(24) + "…" else preview.after
    // b3za (KBD-072): a "…" is drawn before the text when it is wider than its room (measured, not counted: a 34-letter rule
    // put the "…" inside the part clipped away, about 16 letters fit), so a cut start always shows
    var boxW by remember { mutableIntStateOf(0) }
    var textW by remember { mutableIntStateOf(0) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (PreviewRules.cut(textW, boxW)) UserText("…", color = g.textSecondary, fontSize = 22.sp, maxLines = 1, softWrap = false)
        // the text before the cursor ends at the cursor: wider than its room, it is cut on the left. Step K: what is being
        // composed (not in the field yet) is drawn at the cursor, underlined, as phones draw it in the field
        Box(Modifier.weight(1f, fill = false).clipToBounds().onSizeChanged { boxW = it.width }, contentAlignment = Alignment.CenterEnd) {
            UserText(composedLine(preview.before, composing, g.accent),
                Modifier.wrapContentWidth(Alignment.End, unbounded = true).onSizeChanged { textW = it.width },
                color = g.textPrimary, fontSize = 22.sp, maxLines = 1, softWrap = false)
        }
        Text("▏", color = g.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        UserText(shownAfter, Modifier.widthIn(max = 160.dp), color = g.textSecondary, fontSize = 22.sp, maxLines = 1,
            softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

/** b3za (seeth rule): the overlay's preview well: its usual fill, or with see-through keys the board's colour, opaque. */
internal fun previewBacking(g: app.wayfinder.ui.GlassColors): Color =
    if (g.surfaces.clear > 0f) g.surfaces.surfaceSolid.copy(alpha = 1f) else g.fillWell

/** b3za (KBD-072): the preview's text before the cursor, measured: wider ([textW]) than its box ([boxW]) = cut on the left. */
internal object PreviewRules {
    fun cut(textW: Int, boxW: Int): Boolean = boxW > 0 && textW > boxW
}

/** Step K: the text before the cursor, then what is being composed, underlined (in [mark]'s colour). */
private fun composedLine(before: String, composing: String, mark: Color): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        append(before)
        if (composing.isNotEmpty()) {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = mark, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
            append(composing)
            pop()
        }
    }

/** 1.5-beta3 (step K): the candidates row while composing, as the long-press options row draws its boxes
 *  (the lit one in the accent and scrolled into sight, a tap puts one in). First box: what is being composed (put in as
 *  typed); then what it can become. With the number row on, 1 to 9 on the first nine (its keys pick them). The
 *  controller's ring is on the lit box while the row itself is lit (Up from the top key row, [KeyboardController.CANDS]). */
@Composable
private fun CandidateRow(kb: KeyboardController, big: Boolean, modifier: Modifier) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val cands = kb.cands
    val lit = kb.candIndex
    val ringed = kb.focus?.first == KeyboardController.CANDS
    val numbers = kb.numberRowShown()
    androidx.compose.runtime.LaunchedEffect(lit, cands) {
        val item = lit + 1                                             // item 0 is the composing box
        val info = state.layoutInfo
        val v = info.visibleItemsInfo.firstOrNull { it.index == item }
        val whole = v != null && v.offset >= info.viewportStartOffset && v.offset + v.size <= info.viewportEndOffset
        if (!whole) state.animateScrollToItem(item)
    }
    androidx.compose.foundation.lazy.LazyRow(modifier, state = state, horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        item { CandBox(kb, -1, kb.composing, lit == -1, ringed && lit == -1, big, null, typed = true) }
        items(cands.size) { i ->
            CandBox(kb, i, cands[i].text, lit == i, ringed && lit == i, big, if (numbers && i < 9) "${i + 1}" else null, typed = false)
        }
    }
}

/** One box of [CandidateRow]: [i] = its candidate (-1 = the composing box, [typed]: drawn underlined). A function of its own:
 *  one more lambda level in the row risks the Compose compiler's StackOverflow (see [KeyboardControlsLegend]). */
@Composable
private fun CandBox(kb: KeyboardController, i: Int, text: String, lit: Boolean, ring: Boolean, big: Boolean, number: String?, typed: Boolean) {
    val g = LocalGlass.current
    val shape = RoundedCornerShape(Radii.KeyCap)
    Box(
        Modifier.height(if (big) CAND_ROW_BIG else 34.dp).widthIn(min = if (big) 52.dp else 36.dp).clip(shape)
            .background(if (lit) g.accent else g.fillChip)
            .keyRing(g, shape, ring)
            .pointerInput(i, text) { detectTapGestures { kb.tapCand(i) } }
            .semantics { contentDescription = text }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        UserText(text, color = if (lit) g.onAccent else g.textPrimary, fontSize = if (big) 24.sp else 18.sp, maxLines = 1,
            textDecoration = if (typed) androidx.compose.ui.text.style.TextDecoration.Underline else null)
        if (number != null) Text(number, color = if (lit) g.onAccent else g.textTertiary, fontSize = if (big) 12.sp else 9.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp))
    }
}

/** 1.5-beta4 (swipe typing, H14 iii): the glided word (lit) and the other words it could be, as the candidates row draws its
 *  boxes; a tap on another puts it in place of the glided word ([KeyboardController.tapGlideAlt]). */
@Composable
private fun GlideRow(kb: KeyboardController, big: Boolean, modifier: Modifier) {
    Row(modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        GlideBox(kb, -1, kb.glidedWord.orEmpty(), big)
        kb.glideAlts.forEachIndexed { i, w -> GlideBox(kb, i, w, big) }
    }
}

/** One box of [GlideRow]: [i] = its word in [KeyboardController.glideAlts] (-1 = the glided word, lit). A function of its
 *  own (the Compose compiler's StackOverflow on nested lambdas). */
@Composable
private fun GlideBox(kb: KeyboardController, i: Int, text: String, big: Boolean) {
    val g = LocalGlass.current
    val shape = RoundedCornerShape(Radii.KeyCap)
    val lit = i < 0
    Box(
        Modifier.height(if (big) CAND_ROW_BIG else 34.dp).widthIn(min = if (big) 52.dp else 36.dp).clip(shape)
            .background(if (lit) g.accent else g.fillChip)
            .pointerInput(i, text) { detectTapGestures { kb.tapGlideAlt(i) } }
            .semantics { contentDescription = text }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { UserText(text, color = if (lit) g.onAccent else g.textPrimary, fontSize = if (big) 24.sp else 18.sp, maxLines = 1) }
}

/** Step K: the height of the candidates row on the other screen (and of its boxes). */
private val CAND_ROW_BIG = 52.dp
/** 1.5.1 (GitHub #169): the candidates' own row on half-screen keys, the window's box height. */
private val CAND_ROW = 34.dp

/** A top-bar button: a badge (the controller's button for it), an icon or — [screenTop] set — the two screens with the
 *  one it sends the keys to filled (ui.ScreenIcon), and its words. b18n (N3-ui 1): [lit] = the controller's highlight is on
 *  it — the keys' ring ([KeyCap]'s). */
@Composable
private fun BarButton(icon: ImageVector?, label: String?, onClick: () -> Unit, badge: ThorButton? = null, screenTop: Boolean? = null,
                      lit: Boolean = false) {
    val g = LocalGlass.current
    val click by androidx.compose.runtime.rememberUpdatedState(onClick)   // the tap handler is installed once
    val shape = RoundedCornerShape(Radii.Chip)
    Row(
        Modifier.fillMaxHeight().clip(shape)
            .background(g.fillSubtle)
            .keyRing(g, shape, lit, rim = false)
            .pointerInput(Unit) { detectTapGestures { click() } }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (badge != null) ButtonGlyph(badge, size = 20.dp)
        if (screenTop != null) ScreenIcon(screenTop, size = 22.dp)
        if (icon != null) Icon(icon, label, tint = g.textSecondary, modifier = Modifier.size(22.dp))
        if (label != null) Text(label, color = g.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun KeyCap(kb: KeyboardController, key: KeySpec, row: Int, col: Int, focused: Boolean, big: Boolean, face: PaddingValues,
                   optionsRtl: Boolean, modifier: Modifier) {
    val g = LocalGlass.current
    val view = LocalView.current
    var pressed by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lift by animateFloatAsState(if (pressed) 1f else 0f, label = "press")
    val functional = key.kind != KeyKind.CHAR && key.kind != KeyKind.SPACE
    val accentKey = key.kind == KeyKind.ENTER ||
        (key.kind == KeyKind.SHIFT && kb.shiftOn())                       // 1.5-beta2 (Q2): L2 held too
    val rtl = optionsRtl                                                    // fix round b4i: the options row's way
    val shape = RoundedCornerShape(if (big) Radii.Control else Radii.KeyCap)
    val fill = if (accentKey) g.accentFill(vertical = true) else g.keyFill(functional)
    val tap: () -> Unit = {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        kb.press(key)
    }
    // 1.5-beta2 (no dead space): the outer box is the touch area (the key's share of the gaps), the inner one the face
    Box(
        modifier
            .pointerInput(key, kb.page, kb.layoutIndex, row, col, rtl) {
                if (key.kind == KeyKind.BACKSPACE) {
                    // Hold to repeat.
                    awaitEachGesture {
                        awaitFirstDown()
                        pressed = true; tap()
                        // 1.5-beta2 (GitHub #129, review): a repeat only once the field has had the last one (repeatReady),
                        // at the field's speed: a slow field doesn't pile up deletes that go on after the key is let go
                        val repeat = scope.launch { delay(420); while (true) { if (kb.repeatReady()) kb.press(key); delay(55) } }
                        // finally: a page / layout change mid-hold cancels this gesture — the repeat
                        // kept deleting every 55 ms (review 2026-09-25)
                        try { waitForUpOrCancellation() } finally { repeat.cancel(); pressed = false }
                    }
                } else if (key.kind == KeyKind.SPACE) {
                    // 1.3 (Reddit): hold Space and slide = move the text cursor, like Gboard. A tap types a
                    // space; a long press without sliding still switches the language.
                    val step = 14.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        pressed = true
                        var moved = 0; var sliding = false; var longDone = false
                        val t0 = down.uptimeMillis
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                val dx = c.position.x - down.position.x
                                if (!sliding && kotlin.math.abs(dx) > step) sliding = true
                                if (sliding) {
                                    val want = (dx / step).toInt()
                                    if (want != moved) { kb.slideCursor(want - moved); moved = want }
                                    c.consume()
                                } else if (!longDone && c.uptimeMillis - t0 > 500) {
                                    longDone = true
                                    if (kb.openPopup(key)) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) else kb.nextLayout()
                                }
                            }
                        } finally { pressed = false }
                        if (!sliding && !longDone) tap()
                    }
                } else if (key.kind == KeyKind.CHAR) {
                    // 1.5-beta2 (Q6, GitHub D#127): hold a key and let go = its first option (the top row's digit, else the
                    // hint drawn on it); slide sideways while holding to light another (the options run along the top bar).
                    // A tap types the key as before; held, a key with no options types nothing, as before. The options were
                    // picked by a second tap: a slide now (the bar's boxes still take a tap if the hold was cut short). The
                    // controller's hold A, then A, is unchanged (KeyboardController.controllerLongPress).
                    val step = 28.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        pressed = true
                        try {
                            var gone = false
                            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                waitForUpOrCancellation().also { if (it == null) gone = true }
                            }
                            if (up != null) { up.consume(); tap(); return@awaitEachGesture }
                            if (gone || !kb.openPopup(key, row, col)) return@awaitEachGesture
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            val count = kb.popup?.second?.size ?: 0
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) { c.consume(); kb.chooseLit(); break }
                                val want = KeyboardRules.slidePick(c.position.x - down.position.x, step, count, rtl)
                                if (want != kb.popupIndex) kb.movePopup(want - kb.popupIndex)
                                c.consume()
                            }
                        } finally { pressed = false }
                    }
                } else detectTapGestures(
                    onPress = { pressed = true; tryAwaitRelease(); pressed = false },
                    onLongPress = {
                        if (kb.openPopup(key, row, col)) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        else if (key.kind == KeyKind.SPACE) kb.nextLayout()
                    },
                    onTap = { tap() },
                )
            },
    ) { Box(
        Modifier
            .fillMaxSize()
            .padding(face)                         // its share of the old gaps and margins ([KeyRows])
            .graphicsLayer { val s = 1f + 0.06f * lift; scaleX = s; scaleY = s }
            .clip(shape)
            .background(fill, shape)
            .then(if (pressed) Modifier.background(g.pressVeil, shape) else Modifier)
            .glassBevel(g, shape)
            .keyRing(g, shape, focused),
        contentAlignment = Alignment.Center,
    ) {
        val fg = if (accentKey) g.onAccent else g.textPrimary
        val size = if (big) 30.sp else 22.sp
        when (key.kind) {
            KeyKind.CHAR -> {
                UserText(kb.display(key), color = fg, fontSize = size)
                // The hint: the top row's digit by position, else the language's first accent — a long-press offers it first.
                kb.hint(key, row, col)?.let { hint ->
                    Text(hint, color = g.textTertiary, fontSize = if (big) 13.sp else 10.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 6.dp))
                }
            }
            KeyKind.SPACE -> Text(kb.layout.name, color = g.textTertiary, fontSize = if (big) 17.sp else 14.sp, maxLines = 1)
            KeyKind.SHIFT -> Icon(
                if (kb.shift == Shift.LOCKED) Icons.Rounded.KeyboardCapslock else Icons.Rounded.KeyboardArrowUp,
                "Shift", tint = fg, modifier = Modifier.size(if (big) 34.dp else 26.dp),
            )
            KeyKind.BACKSPACE -> Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete", tint = fg, modifier = Modifier.size(if (big) 30.dp else 24.dp))
            KeyKind.ENTER -> Icon(
                when (kb.enterAction) {
                    EnterAction.SEARCH -> Icons.Rounded.Search
                    EnterAction.SEND -> Icons.AutoMirrored.Rounded.Send
                    EnterAction.GO, EnterAction.NEXT -> Icons.AutoMirrored.Rounded.ArrowForward
                    EnterAction.DONE -> Icons.Rounded.Check
                    EnterAction.NEWLINE -> Icons.AutoMirrored.Rounded.KeyboardReturn
                },
                "Enter", tint = fg, modifier = Modifier.size(if (big) 30.dp else 24.dp),
            )
            KeyKind.GLOBE -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Language, "Language", tint = fg, modifier = Modifier.size(if (big) 24.dp else 20.dp))
                Text(kb.layout.short, color = g.textSecondary, fontSize = if (big) 12.sp else 10.sp, fontWeight = FontWeight.SemiBold)
            }
            KeyKind.TO_SYMBOLS -> Text("?123", color = fg, fontSize = if (big) 20.sp else 16.sp)
            KeyKind.TO_SYMBOLS_2 -> Text("=\\<", color = fg, fontSize = if (big) 20.sp else 16.sp)
            KeyKind.TO_LETTERS -> Text("ABC", color = fg, fontSize = if (big) 20.sp else 16.sp)
            // 1.3.2 (GitHub #48)
            KeyKind.TO_EMOJI -> Text("🙂", fontSize = if (big) 24.sp else 19.sp)
            KeyKind.EMOJI_NEXT -> Text(EMOJI_GROUPS[(kb.emojiGroup + 1) % EMOJI_GROUPS.size].first + " ›", color = fg, fontSize = if (big) 20.sp else 16.sp)
            // 1.3.2 (GitHub #45): dim until something was copied
            KeyKind.CLIPBOARD -> Icon(Icons.Rounded.ContentPaste, "Clipboard",
                tint = if (ClipHistory.items.isEmpty()) g.textTertiary else fg, modifier = Modifier.size(if (big) 28.dp else 22.dp))
            // 1.5.1 (kb, GitHub #160): a copied text (never translated: UserText), left-aligned on two lines, and its ×
            KeyKind.CLIP_ITEM -> Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                UserText(ClipHistory.preview(key.text, max = 90), color = fg, fontSize = if (big) 20.sp else 16.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            KeyKind.CLIP_DELETE -> Icon(Icons.Rounded.Close, "Delete", tint = fg, modifier = Modifier.size(if (big) 28.dp else 22.dp))
        }
        // With the controller in use, each special key shows the button that does it.
        // 1.5.1 (kb, device pass 2026-12-13): a copied text lit, X deletes it: its × keeps X's badge, Backspace's goes (one X)
        if (kb.padActive) padButtonFor(key.kind, litRow = kb.focus?.first == row, xOnClip = key.kind == KeyKind.BACKSPACE && kb.xOnClip())?.let { app.wayfinder.ButtonEngine.menuSwap(it) }?.let { b ->
            Box(Modifier.align(Alignment.BottomStart).padding(start = 4.dp, bottom = 4.dp)) {
                ButtonGlyph(b, size = if (big) 22.dp else 16.dp)
            }
        }
    } }
}

/** 1.5-beta2 (no dead space): half the old 6 dp gap between keys; the face is drawn this far inside the touch area. */
private val KEY_SIDE = 3.dp
/** Review R4: the board's old side margin, now the edge keys' (their faces this far from the edge, as before). */
private val BOARD_SIDE = 8.dp
/** Review R4: the board's old margin under the last row, now that row's. */
private val BOARD_BOTTOM = 6.dp
/** Half the old gap between rows: 8 dp on the overlay, 6 dp in the IME window. */
private fun keyInset(big: Boolean) = if (big) 4.dp else 3.dp

/** 1.5.1 (kb): [litRow] = the key's row is lit: the clipboard page's × shows X on that row only (X deletes the lit text).
 *  1.5.1 (kb, device pass 2026-12-13): [xOnClip] = X deletes the lit copied text now ([KeyboardController.xOnClip]): the
 *  Backspace key shows no X then (it showed two X badges); on the bottom row X is Backspace and its badge shows. */
private fun padButtonFor(kind: KeyKind, litRow: Boolean = false, xOnClip: Boolean = false): ThorButton? = when (kind) {
    KeyKind.CLIP_DELETE -> if (litRow) ThorButton.X else null
    KeyKind.BACKSPACE -> if (xOnClip) null else ThorButton.X
    KeyKind.SPACE -> ThorButton.Y
    KeyKind.SHIFT -> ThorButton.L2
    KeyKind.ENTER -> ThorButton.START
    KeyKind.GLOBE -> ThorButton.SELECT
    KeyKind.TO_SYMBOLS, KeyKind.TO_LETTERS -> ThorButton.R2
    else -> null
}

/** One legend line. (A concrete type on purpose: a list of nested generic pairs made the
 *  Kotlin compiler's type inference explode — builds hung for minutes.) */
private class LegendItem(val buttons: List<ThorButton>, val text: String)

private fun legend(composing: Boolean, spaceConverts: Boolean, candidates: Boolean = true, clipPage: Boolean = false): List<LegendItem> = listOf(
    LegendItem(listOf(ThorButton.L3), if (KeyboardSettings.dpadKeys) "Left stick: move the text cursor · click it: this help"
        else "Left stick: pick a key · click it: this help"),
    LegendItem(listOf(ThorButton.A), "Type the key · hold for accents"),
    LegendItem(listOf(ThorButton.LEFT, ThorButton.RIGHT), if (KeyboardSettings.dpadKeys) "D-pad: pick a key" else "D-pad: move the text cursor"),
    LegendItem(listOf(ThorButton.B), "Close the keyboard (Back too)"),
    LegendItem(listOf(ThorButton.X), if (clipPage) KeyboardWords.CLIP_DELETE else "Delete"),     // 1.5.1 (kb): the clipboard page's X
    LegendItem(listOf(ThorButton.Y), "Space"),
    LegendItem(listOf(ThorButton.L2), "Shift (hold for capitals, twice: caps lock)"),      // 1.5-beta2 (Q2)
    LegendItem(listOf(ThorButton.R2), "Symbols ↔ letters"),
    LegendItem(listOf(ThorButton.L1, ThorButton.R1), "Jump a word left / right"),
    LegendItem(listOf(ThorButton.START), "Enter"),
    LegendItem(listOf(ThorButton.SELECT), "Next language"),
) + (if (!composing) emptyList() else listOf(composingLine(spaceConverts, candidates)))

/** 1.5-beta3 (step K): the legend's line while composing. Japanese: Y converts and steps, Start puts the lit
 *  one in; Chinese: Y puts the lit one in. 1.5-beta4 (Korean, no candidates): X takes back one part of the syllable. */
private fun composingLine(spaceConverts: Boolean, candidates: Boolean = true): LegendItem =
    if (!candidates) LegendItem(listOf(ThorButton.X), "Delete one part of the syllable")
    else if (spaceConverts) LegendItem(listOf(ThorButton.L1, ThorButton.R1),
        "Choose a word (${app.wayfinder.Say.menu(ThorButton.Y)} too) · ${app.wayfinder.Say.menu(ThorButton.START)}: put it in")
    else LegendItem(listOf(ThorButton.L1, ThorButton.R1), "Choose a word · ${app.wayfinder.Say.menu(ThorButton.Y)}: put it in")

/**
 * Every controller control of the keyboard, with the real button glyphs. Shared with
 * the Hub. Kept flat on purpose: nested forEach → Row → forEach lambdas here sent the
 * Compose compiler's target inference into a StackOverflow (builds "hung" for minutes).
 */
@Composable
fun KeyboardControlsLegend(modifier: Modifier = Modifier, big: Boolean = true, composing: Boolean = false, spaceConverts: Boolean = false,
                           candidates: Boolean = true, clipPage: Boolean = false) {
    val items = legend(composing, spaceConverts, candidates, clipPage)             // step K: one more line while composing; 1.5.1 (kb): X
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LegendColumn(items.subList(0, 6), big, Modifier.weight(1f).fillMaxHeight())
        LegendColumn(items.subList(6, items.size), big, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun LegendColumn(items: List<LegendItem>, big: Boolean, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.SpaceEvenly) {
        for (item in items) LegendLine(item, big)
    }
}

@Composable
private fun LegendLine(item: LegendItem, big: Boolean) {
    val g = LocalGlass.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in item.buttons) ButtonGlyph(app.wayfinder.ButtonEngine.menuSwap(b), size = if (big) 30.dp else 24.dp)
        Text(item.text, color = g.textPrimary, fontSize = if (big) 17.sp else 14.sp, maxLines = 2)
    }
}

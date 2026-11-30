package app.wayfinder

import kotlin.math.abs
import kotlin.math.hypot

/*
 * 1.5-beta3 step G, phase 5 (study G6 and G7; mockups 7 "Game controls over a game" and 7b's bottom
 * screen): two more ways PadArtCanvas draws a drawing.
 *  - ON_BUTTON (G6): Game controls writes each change tight beside its part with a short solid line (no dotted leader), the
 *    drawing centred in its view with room on both sides. The words are
 *    `tagText`'s, unchanged; the parts' geometry and their TagSpots stay as they were (PadArtTest): a TagSpot is where a label
 *    falls back to when no spot beside its part is clear.
 *  - MINI (G7): the bottom screen's small drawing beside an open panel: the drawing alone, the selected part ringed, no
 *    words of the changes, never focusable.
 * Pure Kotlin: the JVM tests place every drawing's labels (ArtLabelsTest).
 */

/** How [PadArtCanvas] draws a drawing. */
enum class ArtMode {
    /** the changes as tags at their [TagSpot]s with dotted leaders, the view [ArtView.VIEW] (before step G phase 5) */
    TAGS,
    /** G6: each change written tight beside its part, a short solid line, the drawing centred ([ArtLabels.view]) */
    ON_BUTTON,
    /** G7: the drawing alone ([PadArt.frame]), the selected part ringed, no words of the changes (the bottom screen's mini
     *  drawing beside an open panel) */
    MINI,
}

object ArtLabels {
    /** Room for the labels on each side of the drawing (design units): mockup 7's view (-170 to 1650 around the Thor) a
     *  little wider, so a label such as "→ B · rapid" fits beside the Thor's A. */
    const val GUTTER = 215f
    /** From a part's edge to its label. */
    const val GAP = 12f
    /** A label's padding (its text starts 16 in), as the tags'. */
    const val PAD = 32f
    /** A label's widest (its text ellipsized past it), as a tag's usual widest. */
    const val MAX_W = 330f
    /** A text's width estimated per character, times its size (PadArtTest's estimate). */
    const val CHAR = .56f

    /** The view of [art] in this mode: centred on the drawing, [GUTTER] beside it each side, never narrower than
     *  [ArtView.VIEW] (a controller's drawing keeps today's size), the same height. */
    fun view(art: PadArt): ArtBox {
        val v = ArtView.VIEW
        val w = maxOf(v.w, art.frame.w + 2 * GUTTER)
        return ArtBox(art.frame.x + art.frame.w / 2 - w / 2, v.y, w, v.h)
    }

    private fun sq(x: Float, y: Float, r: Float) = ArtBox(x - r, y - r, 2 * r, 2 * r)
    /** A line of text's box, its width estimated ([CHAR]). */
    fun textBox(cx: Float, cy: Float, chars: Int, size: Float): ArtBox {
        val w = chars * size * CHAR
        return ArtBox(cx - w / 2, cy - size / 2 - 4f, w, size + 8f)
    }

    /** A round part's radius as drawn (its well, its recess), null for the others (shoulders, rails, the motion pill). */
    fun radius(c: ArtCtl): Float? = when (val s = c.shape) {
        is ArtShape.Face -> s.rd + 4f
        is ArtShape.Small -> s.rd + 4f
        is ArtShape.Stick -> s.well
        is ArtShape.Cross -> s.recess
        is ArtShape.Four -> s.d + s.rb + 8f
        else -> null
    }

    /** What part [c] covers when drawn. */
    fun bounds(c: ArtCtl): ArtBox = radius(c)?.let { sq(c.x, c.y, it) } ?: when (val s = c.shape) {
        ArtShape.Bumper -> ArtBox(c.x - 98f, c.y - 26f, 196f, 52f)
        ArtShape.Trigger -> ArtBox(c.x - 98f, c.y - 47f, 196f, 73f)
        is ArtShape.Rail -> ArtBox(c.x - s.w / 2 - 3f, c.y - s.h / 2 - 3f, s.w + 6f, s.h + 6f)
        else -> { val h = c.hit ?: ArtPt(175f, 45f); ArtBox(c.x - h.x, c.y - h.y, 2 * h.x, 2 * h.y) }
    }

    /** What a part writes beside itself: a small button's name (the Thor's "Select"), a rail's SL / SR. */
    fun nameBox(c: ArtCtl): ArtBox? = when (val s = c.shape) {
        is ArtShape.Small -> s.label?.let { textBox(it.x, it.y, 7, s.labelSize) }
        is ArtShape.Rail -> textBox(c.x + if (c.x < 890f) 34f else -34f, c.y, 2, 30f)
        else -> null
    }

    /** A path's box (absolute M / L / Q / C numbers, as every drawing's touchpad). */
    fun pathBox(d: String): ArtBox {
        val n = Regex("-?[0-9]+(\\.[0-9]+)?").findAll(d).map { it.value.toFloat() }.toList()
        val xs = n.filterIndexed { i, _ -> i % 2 == 0 }; val ys = n.filterIndexed { i, _ -> i % 2 == 1 }
        return ArtBox(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
    }

    /** What the drawing's other pieces cover (a label never sits on them): a key that stays with Wayfinder and its name, a
     *  plain key, Capture, Mute, a rail, the touchpad. The hinge, the Thor's screen and a cluster's well are free. */
    fun bounds(p: ArtPart): List<ArtBox> {
        val name = p.label?.let { textBox(p.labelAt?.x ?: p.x, p.labelAt?.y ?: (p.y + 62f), it.length, p.labelSize) }
        return when (p.kind) {
            PartKind.HINGE, PartKind.SCREEN, PartKind.RECESS -> emptyList()
            PartKind.KEY, PartKind.WAYFINDER -> listOfNotNull(sq(p.x, p.y, p.r + 4f), name)
            PartKind.MUTE, PartKind.RAIL -> listOfNotNull(ArtBox(p.x - p.w / 2, p.y - p.h / 2, p.w, p.h), name)
            PartKind.CAPTURE -> listOf(ArtBox(p.x - p.w / 2, p.y - p.w / 2, p.w, p.w))
            PartKind.TOUCHPAD -> listOfNotNull(p.d?.let { pathBox(it) }, name)
        }
    }

    /** A note's box (its width estimated, [CHAR]). */
    fun noteBox(n: ArtNote): ArtBox = textBox(n.x, n.y, n.text.length, n.size)

    /** The inspector's width in this mode: within the Thor's screen (the canvas ellipsizes its lines there), else its own. */
    fun inspectorWidth(art: PadArt): Float =
        art.parts.firstOrNull { it.kind == PartKind.SCREEN }?.w?.let { minOf(it, art.inspector.maxW) } ?: art.inspector.maxW

    /** The inspector's two lines at their widest in this mode: fixed, so a label never moves while the selection walks. */
    fun inspectorBoxes(art: PadArt): List<ArtBox> {
        val ib = art.inspector; val w = inspectorWidth(art)
        return listOf(ArtBox(ib.x - w / 2, ib.y1 - 40f, w, 80f), ArtBox(ib.x - w / 2, ib.y2 - 22f, w, 44f))
    }

    /** Everything a label keeps off besides the parts: the other pieces, the notes, the inspector. */
    fun fixed(art: PadArt): List<ArtBox> = art.parts.flatMap { bounds(it) } + art.notes.map { noteBox(it) } + inspectorBoxes(art)

    fun ArtBox.inside(o: ArtBox) = o.x >= x - .01f && o.r <= r + .01f && o.y >= y - .01f && o.b <= b + .01f

    /** Whether segment [p]–[q] passes through [box] (Liang–Barsky). */
    fun crosses(p: ArtPt, q: ArtPt, box: ArtBox): Boolean {
        var t0 = 0f; var t1 = 1f
        val dx = q.x - p.x; val dy = q.y - p.y
        for ((pp, qq) in listOf(-dx to p.x - box.x, dx to box.r - p.x, -dy to p.y - box.y, dy to box.b - p.y)) {
            if (pp == 0f) { if (qq < 0f) return false; continue }
            val t = qq / pp
            if (pp < 0f) { if (t > t1) return false; if (t > t0) t0 = t } else { if (t < t0) return false; if (t < t1) t1 = t }
        }
        return t1 - t0 > 1e-4f
    }

    /** The short solid line from part [c]'s edge to its label [box]: empty when they touch. */
    fun line(c: ArtCtl, box: ArtBox): List<ArtPt> {
        val q = ArtPt(c.x.coerceIn(box.x, box.r), c.y.coerceIn(box.y, box.b))
        val d = hypot(q.x - c.x, q.y - c.y)
        val start = radius(c)?.let { r -> if (d <= r) q else ArtPt(c.x + (q.x - c.x) * r / d, c.y + (q.y - c.y) * r / d) }
            ?: bounds(c).let { b -> ArtPt(q.x.coerceIn(b.x, b.r), q.y.coerceIn(b.y, b.b)) }
        return if (hypot(q.x - start.x, q.y - start.y) < 4f) emptyList() else listOf(start, q)
    }

    /** The spots beside part [c] for a label [w] wide, [gap] from its edge, the first that is clear wins: beside it outward
     *  (away from the drawing's middle [cx]) then inward at its height, the same a little higher or lower, then under and
     *  over it; a part in the middle (a controller's Home) tries under and over first. */
    fun candidates(c: ArtCtl, w: Float, cx: Float, gap: Float = GAP): List<ArtBox> {
        val b = bounds(c); val h = TAG_H
        val out = if (c.x >= cx) 1 else -1
        fun side(dir: Int, dy: Float) = ArtBox(if (dir > 0) b.r + gap else b.x - gap - w, c.y - h / 2 + dy, w, h)
        val under = listOf(ArtBox(c.x - w / 2, b.b + gap, w, h), ArtBox(c.x - w / 2, b.y - gap - h, w, h))
        val n = .6f * h
        val sides = listOf(0f, -n, n, -2 * n, 2 * n).flatMap { dy -> listOf(side(out, dy), side(-out, dy)) }
        return if (abs(c.x - cx) < 60f) under + sides else sides + under
    }

    /** The second ring of spots: a line as long as mockup 7's (about 70 units), for a part whose near spots are taken. */
    const val FAR = 70f

    /** A placed label: its box, its line (empty: it touches its part), [tight] = beside its part (else its TagSpot). */
    data class Label(val id: ArtId, val box: ArtBox, val line: List<ArtPt>, val tight: Boolean)

    /** Each of [items] (a part and its label's width, padding included) placed in turn: the first spot beside it ([GAP], then
     *  [FAR] away) that lies in [view], clear of every part, every other piece, the notes, the inspector, [extra] (the face
     *  note, the motion pill as drawn) and the labels placed before, its line crossing none of them; else its TagSpot (as the
     *  tags always were), kept inside the view. The TagSpots are taken first (their boxes and leaders), so a label beside
     *  its part never sits on one or on its leader. */
    fun place(art: PadArt, items: List<Pair<ArtCtl, Float>>, view: ArtBox, extra: List<ArtBox> = emptyList()): List<Label> {
        var spots = emptySet<ArtId>()
        repeat(4) {
            val l = pass(art, items, view, extra, spots)
            val more = l.filter { !it.tight }.map { it.id }.toSet()
            if (more == spots) return l
            spots = spots + more
        }
        return pass(art, items, view, extra, spots)
    }

    private fun pass(art: PadArt, items: List<Pair<ArtCtl, Float>>, view: ArtBox, extra: List<ArtBox>, spots: Set<ArtId>): List<Label> {
        val cx = art.frame.x + art.frame.w / 2
        val own = art.ctls.associate { it.id to listOfNotNull(bounds(it), nameBox(it)) }
        val rest = fixed(art) + extra
        val taken = items.filter { it.first.id in spots }.associate { (c, w) ->
            c.id to spot(c, w.coerceIn(TAG_H, MAX_W), view).let { s -> Label(c.id, s, c.leader(s), false) } }
        val placed = ArrayList<Label>()
        for ((c, w0) in items) {
            val t = taken[c.id]
            if (t != null) { placed += t; continue }
            val w = w0.coerceIn(TAG_H, MAX_W)
            val mine = own[c.id] ?: listOf(bounds(c))
            val others = art.ctls.filter { it.id != c.id }.flatMap { own.getValue(it.id) } + rest + placed.map { it.box } +
                taken.values.map { it.box }
            val leaders = taken.values.flatMap { it.line.zipWithNext() }
            fun clear(b: ArtBox, l: List<ArtPt>) = view.inside(b) && (mine + others).none { it.overlaps(b) } &&
                leaders.none { (p, q) -> crosses(p, q, b) } && l.zipWithNext().none { (p, q) -> others.any { crosses(p, q, it) } }
            val beside = (candidates(c, w, cx) + candidates(c, w, cx, FAR)).firstOrNull { clear(it, line(c, it)) }
            placed += if (beside != null) Label(c.id, beside, line(c, beside), true)
                else spot(c, w, view).let { s -> Label(c.id, s, c.leader(s), false) }
        }
        return placed
    }

    /** Part [c]'s TagSpot for a label [w] wide, inside [view] (narrowed at the view's edge: its text then ellipsized). */
    fun spot(c: ArtCtl, w: Float, view: ArtBox): ArtBox {
        val t = c.tagBox(w)
        val x0 = t.x.coerceAtLeast(view.x); val x1 = t.r.coerceAtMost(view.r)
        val y = t.y.coerceIn(view.y, view.b - t.h)
        return ArtBox(x0, y, (x1 - x0).coerceAtLeast(TAG_H), t.h)
    }

    /** The face-positions note's lines at most in this mode (narrower beside the drawing: one more than its spot's 4), and a
     *  line's height (its text 30 units). */
    const val NOTE_LINES = 5
    const val NOTE_LINE = 36f

    /** The face-positions note's box in this view: its spot when it lies in the view; else as wide as the room beside the
     *  drawing on its side (its words wrap to up to [NOTE_LINES] lines); moved up or down (then a little inward) until it is clear of the
     *  parts, the other pieces, the notes, the inspector and [extra]. */
    fun faceNoteBox(art: PadArt, view: ArtBox, extra: List<ArtBox> = emptyList()): ArtBox? {
        val f = art.faceNote ?: return null
        val blocks = art.ctls.flatMap { listOfNotNull(bounds(it), nameBox(it)) } + fixed(art) + extra
        val right = f.x + f.w / 2 >= art.frame.x + art.frame.w / 2
        val starts = if (view.inside(f)) listOf(f) else {
            val h = maxOf(f.h, NOTE_LINES * NOTE_LINE)
            val room = if (right) ArtBox(art.frame.r + 8f, f.y, view.r - 8f - art.frame.r - 8f, h)
                else ArtBox(view.x + 8f, f.y, art.frame.x - 8f - view.x - 8f, h)
            listOf(room, ArtBox(f.x.coerceIn(view.x, view.r - f.w), f.y, f.w, f.h))
        }
        val inward = if (right) -1f else 1f
        val dys = (0..40).flatMap { listOf(it * 10f, -it * 10f) }.distinct()
        val tries = starts.flatMap { s -> listOf(0f, 40f, 80f).flatMap { dx -> dys.map { dy -> ArtBox(s.x + inward * dx, s.y + dy, s.w, s.h) } } }
        return tries.firstOrNull { b -> view.inside(b) && blocks.none { it.overlaps(b) } } ?: starts.last().let { it.copy(y = it.y.coerceIn(view.y, view.b - it.h)) }
    }
}

package app.wayfinder.deck

/**
 * 1.5-beta3 (F14, GitHub #65): which pads and which trackpad modes Keyboard & mouse shows. Pure (PadsShownTest).
 *
 * Stored in `thor_deck` as two NEW keys, ids joined by commas: [KEY_PADS] (the hidden pads) and [KEY_MODES] (the hidden
 * trackpad modes). Absent or empty = every pad and every mode shows: today's deck. At least one pad and one mode always
 * show: a stored set that would hide them all counts as nothing hidden. Nothing else is rewritten: an app's remembered pad
 * and the stored trackpad mode are kept, so a pad or a mode shown again comes back as it was.
 */
object DeckShown {
    const val KEY_PADS = "pads_hidden"
    const val KEY_MODES = "modes_hidden"

    /** Every pad the deck can show, in its tabs' order (the built-in ones, then My pad). The Guide is not a pad: always there. */
    val PADS: List<String> = BUILT_IN_PADS.map { it.id } + PAD_CUSTOM

    /** The trackpad's modes, in the mode tab's cycle (Mouse, Touch, Direct, Mouse…). */
    enum class Mode(val id: String, val word: String) { MOUSE("mouse", "Mouse"), TOUCH("touch", "Touch"), DIRECT("direct", "Direct") }

    fun parse(s: String?): Set<String> = s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
    /** The key's text, in the pads' (modes') own order; "" = nothing hidden (the key is then removed). */
    fun formatPads(hidden: Set<String>): String = PADS.filter { it in hidden }.joinToString(",")
    fun formatModes(hidden: Set<String>): String = Mode.values().filter { it.id in hidden }.joinToString(",") { it.id }

    // ── pads ──

    /** The hidden pads that count: known ones only, and never every one. */
    fun hiddenPads(stored: Set<String>): Set<String> {
        val h = PADS.filter { it in stored }.toSet()
        return if (h.size >= PADS.size) emptySet() else h
    }

    /** The pads shown, in the tabs' order (never empty). */
    fun shownPads(stored: Set<String>): List<String> = hiddenPads(stored).let { h -> PADS.filter { it !in h } }

    /** [id]'s tab shows (the Guide always does; an unknown id does: nothing hides it). */
    fun shows(id: String, stored: Set<String>): Boolean = id !in hiddenPads(stored)

    /** [id] may be hidden: it shows and another pad shows too. */
    fun canHide(id: String, stored: Set<String>): Boolean = id in PADS && shows(id, stored) && shownPads(stored).size > 1

    /** The hidden set after a press on [id]'s tile: shown again, or hidden; unchanged when it is the last pad shown. */
    fun togglePad(id: String, stored: Set<String>): Set<String> {
        val h = hiddenPads(stored)
        return when {
            id in h -> h - id
            canHide(id, stored) -> h + id
            else -> h
        }
    }

    /** The pad the deck opens on: [want] (an app's pad, its guess, or the last one) when it shows, the Guide too; else [last]
     *  when it is a shown pad; else the first shown pad. An app's remembered pad is kept for when it shows again. */
    fun open(want: String, last: String, stored: Set<String>): String {
        if (want == PAD_GUIDE) return want
        val shown = shownPads(stored)
        return when {
            want in shown -> want
            last in shown -> last
            else -> shown.first()
        }
    }

    /** The pad open now was hidden (the Keyboard page changed while the deck is up): the pad to show instead, or null when
     *  [cur] still shows (or is the Guide). */
    fun away(cur: String, last: String, stored: Set<String>): String? =
        if (cur == PAD_GUIDE || shows(cur, stored)) null else open(cur, last, stored)

    /** L1 / R1's strip: the shown pads, then the Guide. */
    fun tabs(stored: Set<String>): List<String> = shownPads(stored) + PAD_GUIDE

    /** L1 / R1 ([dir] -1 / +1) from [cur], round the strip of [tabs] (a pad not on it counts as the first, as before). */
    fun step(cur: String, dir: Int, stored: Set<String>): String {
        val ids = tabs(stored)
        val i = ids.indexOf(cur).coerceAtLeast(0)
        return ids[(i + dir).mod(ids.size)]
    }

    // ── trackpad modes ──

    /** The mode stored as Wayfinder always has ([DeckSettings.touchMode], [DeckSettings.directTouch]): Direct only under Touch. */
    fun modeOf(touch: Boolean, direct: Boolean): Mode = when { !touch -> Mode.MOUSE; direct -> Mode.DIRECT; else -> Mode.TOUCH }

    /** The hidden modes that count: never every one. */
    fun hiddenModes(stored: Set<String>): Set<Mode> {
        val h = Mode.values().filter { it.id in stored }.toSet()
        return if (h.size >= Mode.values().size) emptySet() else h
    }

    fun shownModes(stored: Set<String>): List<Mode> = hiddenModes(stored).let { h -> Mode.values().filter { it !in h } }

    fun canHideMode(m: Mode, stored: Set<String>): Boolean = m in shownModes(stored) && shownModes(stored).size > 1

    /** The hidden set (ids) after a press on [m]'s tile; unchanged when it is the last mode shown. */
    fun toggleMode(m: Mode, stored: Set<String>): Set<String> {
        val h = hiddenModes(stored)
        val next = when {
            m in h -> h - m
            canHideMode(m, stored) -> h + m
            else -> h
        }
        return next.map { it.id }.toSet()
    }

    /** The mode the trackpad works in: the [stored] one when it shows, else the next shown one round the cycle. */
    fun effective(stored: Mode, hidden: Set<String>): Mode {
        val shown = shownModes(hidden)
        if (stored in shown) return stored
        val all = Mode.values()
        return (1 until all.size).map { all[(stored.ordinal + it) % all.size] }.first { it in shown }
    }

    /** The mode tab's press: the next shown mode after [cur] round the cycle; [cur] when it is the only one shown. */
    fun next(cur: Mode, hidden: Set<String>): Mode {
        val shown = shownModes(hidden)
        val all = Mode.values()
        return (1..all.size).map { all[(cur.ordinal + it) % all.size] }.first { it in shown }
    }

    /** The mode tab can't change anything: one mode shows. */
    fun oneMode(hidden: Set<String>): Boolean = shownModes(hidden).size == 1

    /** Review fix (step M): the mode tab's press from [cur] (the deck's effective mode): the next shown one, or null when one
     *  mode shows (the tab is greyed: nothing is written, the stored mode stays as it was for when the others show again). */
    fun tabPress(cur: Mode, hidden: Set<String>): Mode? = if (oneMode(hidden)) null else next(cur, hidden)
}

package app.wayfinder

/**
 * 1.5-beta3 step M (F4, GitHub D#123 / #104; D-21's leftover): the order of your combos. Pure (ComboOrderTest).
 *
 * One order for the Combos page, the list while you hold Home / Back / AYN, and Your combos on the bottom screen (the page's
 * "Change the order" sets it). Until you arrange it, all three sort by the first, then the second button, as the page always
 * did ([usual]). 1.5-beta3 (LAST_fixes): the list and the sheet kept the stored order until then ([ControlsStore.listed]).
 *
 * - **Ids**: an action's combo is its action's name (an edit of its buttons keeps its place); an Open combo is "open:" and its
 *   buttons ([tid]), renamed when its buttons change ([rename]).
 * - **Stored**: `combo_order` in thor_settings, the ids joined by commas. Absent = today's order. A backup carries it (the whole
 *   thor_settings); beta2 never reads it. `bindings_v1` keeps its shape: arranging never rewrites it.
 * - **Groups**: the Home and Back combos first, then the Open combos (the page's two sections), each in its own order.
 */
object ComboOrder {
    const val KEY = "combo_order"

    /** A combo's id in the order. */
    fun id(b: Binding): String = if (b.action == ThorAction.OPEN) OPEN_ID + tid(b.trigger) else b.action.name
    /** An Open combo's buttons as text ("HOME+R1:TAP", "+BACK:HOLD"). */
    fun tid(t: Trigger): String = "${t.modifier?.name ?: ""}+${t.button.name}:${t.press.name}"
    const val OPEN_ID = "open:"
    fun isOpen(id: String) = id.startsWith(OPEN_ID)

    /** The stored text: null (absent) = today's order. Blank entries and repeats are dropped. */
    fun parse(s: String?): List<String>? = s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
    fun format(ids: List<String>): String = ids.joinToString(",")

    /** Today's page order: each action's combo by its first button's place in [ThorButton], then the second (a press of one
     *  button alone first), then the action's place (Back's own presses); then the Open combos as stored. */
    fun usual(all: List<Binding>): List<String> {
        val acts = all.filter { it.action != ThorAction.OPEN }.sortedWith(compareBy(
            { (it.trigger.modifier ?: it.trigger.button).ordinal },
            { if (it.trigger.modifier == null) -1 else it.trigger.button.ordinal },
            { it.action.ordinal }))
        return (acts + all.filter { it.action == ThorAction.OPEN }).map(::id).distinct()
    }

    /** The order everything follows: [usual] while nothing is [stored]; else, in each group, the stored ids that still exist,
     *  then the group's others (a new combo) in [usual]'s order. Home and Back combos first, Open combos after. */
    fun full(all: List<Binding>, stored: List<String>?): List<String> {
        val u = usual(all)
        if (stored == null) return u
        fun group(open: Boolean): List<String> {
            val have = u.filter { isOpen(it) == open }
            val kept = stored.filter { isOpen(it) == open && it in have }
            return kept + have.filter { it !in kept }
        }
        return group(false) + group(true)
    }

    /** [list] (any bindings: the held list's, the sheet's, one app's) in [full]'s order; the ones it doesn't know (an app's own
     *  combo) keep their order, after. */
    fun sort(list: List<Binding>, full: List<String>): List<Binding> {
        val at = HashMap<String, Int>().apply { full.forEachIndexed { i, s -> putIfAbsent(s, i) } }
        return list.withIndex().sortedWith(compareBy({ at[id(it.value)] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
    }

    /** Review fix (step M): an order the editor holds ([held]: a combo picked up, a finger's drag) while the combos are [ids],
     *  or null when its combos are no longer those (a Reset, a part hidden, a combo gone meanwhile): the editor then drops it
     *  and draws [ids]. */
    fun held(held: List<String>?, ids: List<String>): List<String>? =
        held?.takeIf { it.size == ids.size && it.toSet() == ids.toSet() }

    /** The controller's D-pad with a combo picked up: one step up ([dir] < 0) or down; at an end it stays. */
    fun step(ids: List<String>, id: String, dir: Int): List<String> {
        val i = ids.indexOf(id)
        val j = if (dir < 0) i - 1 else i + 1
        if (i < 0 || j !in ids.indices) return ids
        return ids.toMutableList().apply { add(j, removeAt(i)) }
    }

    /** [id] dropped at [index] among the others. */
    fun moveTo(ids: List<String>, id: String, index: Int): List<String> {
        if (id !in ids) return ids
        val rest = ids.filter { it != id }.toMutableList()
        rest.add(index.coerceIn(0, rest.size), id)
        return rest
    }

    /** Where a finger at [y] drops [id] (touch): its index among the others, measured as the list stood when the drag began
     *  ([tops] / [heights] by id, [gap] between rows) with the dragged row taken out, so the answer never flickers as the
     *  others make room (the quick panel's Arrange, [PanelCardRules.target], without its tray). */
    fun target(y: Float, id: String, ids: List<String>, tops: Map<String, Float>, heights: Map<String, Float>, gap: Float): Int {
        val top = tops[id] ?: return ids.indexOf(id).coerceAtLeast(0)
        val lift = (heights[id] ?: 0f) + gap
        fun adj(v: Float) = if (v > top) v - lift else v
        val mids = ids.filter { it != id }.mapNotNull { c -> tops[c]?.let { adj(it) + (heights[c] ?: 0f) / 2f } }
        return PanelCardRules.dropIndex(y, mids)
    }

    /** [group]'s new order put back into [full]: its ids take the places its ids held (the others, a combo hidden with its
     *  part in Features, keep theirs); an id [full] lacks goes at the end. */
    fun within(full: List<String>, group: List<String>): List<String> {
        val set = group.toSet()
        val next = group.filter { it in full }.iterator()
        return full.map { if (it in set && next.hasNext()) next.next() else it } + group.filter { it !in full }
    }

    /** An Open combo's buttons changed: its id follows ([from] to [to]); another combo that had [to] is gone. */
    fun rename(stored: List<String>?, from: String, to: String): List<String>? =
        stored?.filter { it != to || it == from }?.map { if (it == from) to else it }?.distinct()

    /** D-21: [new] replaces the bindings [old] picks, IN PLACE (an edit kept its combo where it was: it went to the end of
     *  the list and the sheet); whatever else used its buttons is unbound; none to replace = added at the end. */
    fun replace(list: List<Binding>, old: (Binding) -> Boolean, new: Binding): List<Binding> {
        val kept = list.filter { old(it) || it.trigger != new.trigger }
        val i = kept.indexOfFirst(old)
        if (i < 0) return kept + new
        return kept.filterIndexed { j, b -> j == i || !old(b) }.map { if (old(it)) new else it }
    }
}

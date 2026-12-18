package app.wayfinder

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/*
 * 1.5-beta3 (quick panel rework): the panel as pages that fit one screen.
 *
 * Every page is a grid of [PanelGridRules.COLS] x [PanelGridRules.ROWS] whole cells (never scrolls). A cell holds a widget
 * (`w.<name>`, [WidgetCatalog]) or a shortcut (`s.<tile id>`, always one cell). Each id is on the panel at most once. Stored
 * in thor_panel as `pages` ([PanelPagesCodec]); the old keys (`cards`, `tiles`, `card_sizes`) keep their exact shapes and are
 * written on every save too ([PanelMigration.toFlat]), so beta2 and older beta3 builds read a newer backup sanely. Absent
 * `pages` = the panel is built from the old keys ([PanelMigration.fromFlat]): nothing anyone had is lost.
 *
 * The rules are pure objects (PanelGridRulesTest, PanelPagesCodecTest, PanelMigrationTest); [PanelPages] is the store.
 */

/** One thing on a page: a widget or a shortcut, its top-left [col] / [row] and its [size]. 1.5.1 (panel v2, options): [opts]
 *  = this instance's own options ([WidgetOptsCodec]; empty = every default, today's look), moved with the cell by every rule
 *  (they all `copy` it). */
data class PanelCell(val id: String, val col: Int, val row: Int, val size: CellSize, val opts: Map<String, String> = emptyMap()) {
    val isShortcut: Boolean get() = id.startsWith(SHORTCUT)
    /** The widget's name or the shortcut's tile id (a copy's with its `~n`: what the id says, for the old keys' rules). */
    val name: String get() = id.drop(PREFIX_LENGTH)
    /** 1.5.1: what the cell IS: a widget's kind (its catalog name, without a copy's `~n`), or the shortcut's tile id. */
    val kind: String get() = if (isShortcut) name else PanelIds.kind(id)
    /** 1.5.1: 1 = the first instance (today's id), 2 to 99 = a copy (`w.<kind>~<n>`). */
    val copyNo: Int get() = if (isShortcut) 1 else PanelIds.copyNo(id)
    fun covers(c: Int, r: Int): Boolean = c >= col && c < col + size.w && r >= row && r < row + size.h
    companion object {
        const val WIDGET = "w."
        const val SHORTCUT = "s."
        private const val PREFIX_LENGTH = 2
        fun widget(name: String, col: Int, row: Int, size: CellSize): PanelCell = PanelCell(WIDGET + name, col, row, size)
        fun shortcut(tile: String, col: Int, row: Int): PanelCell = PanelCell(SHORTCUT + tile, col, row, CellSize.S1x1)
    }
}

/** One screenful: its name key ([PageNames]) and its cells (kept in reading order). */
data class PanelPage(val name: String, val cells: List<PanelCell>)

/** 1.5.1 (panel v2, options): a widget instance's id. The first instance keeps today's `w.<kind>`; a copy is `w.<kind>~<n>`,
 *  n 2 to 99. `~` is in no kind, page name or separator of `pages`, so `pages` stays `v1` (1.5 drops a copy's cell alone). */
object PanelIds {
    private val WIDGET_ID = Regex("w\\.([a-z0-9_]{1,24})(~([2-9]|[1-9][0-9]))?")
    private const val COPY = '~'

    /** A widget id of the grammar (any kind, known or not). */
    fun validWidget(id: String): Boolean = WIDGET_ID.matches(id)
    /** The kind of a widget id (`w.temps~2` = temps); not one of the grammar: the text after `w.`. */
    fun kind(id: String): String = WIDGET_ID.matchEntire(id)?.groupValues?.get(1) ?: id.removePrefix(PanelCell.WIDGET)
    fun copyNo(id: String): Int = WIDGET_ID.matchEntire(id)?.groupValues?.get(3)?.toIntOrNull() ?: 1
    /** The id of copy [n] of [kind] (n = 1: the first instance's own id). */
    fun of(kind: String, n: Int = 1): String = PanelCell.WIDGET + kind + if (n <= 1) "" else "$COPY$n"
    /** Hidden from 1.5 (it dropped these cells): a copy, or a kind 1.5 did not have ([WidgetCatalog.WIDGETS_15]). */
    fun hiddenFrom15(id: String): Boolean = id.startsWith(PanelCell.WIDGET) && (copyNo(id) > 1 || kind(id) !in WidgetCatalog.WIDGETS_15)
}

/** The pages in order, and [pinned]: Details "On every page" (in no page's list; its cells are taken on every page).
 *  1.5.1 (options): [away] = the options of instances that are not placed (no room when they came back from an older build:
 *  Add offers them again with their options); [extra] = the stored options file's members this build doesn't know, as
 *  their raw JSON text, written back unchanged ([WidgetOptsCodec]). */
data class PanelLayout(val pages: List<PanelPage>, val pinned: PanelCell? = null,
                       val away: Map<String, Map<String, String>> = emptyMap(), val extra: Map<String, String> = emptyMap()) {
    /** Page index and cell of [id] (-1 = pinned); null = not on the panel. */
    fun find(id: String): Pair<Int, PanelCell>? {
        pinned?.let { if (it.id == id) return -1 to it }
        pages.forEachIndexed { i, p -> p.cells.firstOrNull { it.id == id }?.let { return i to it } }
        return null
    }
    /** Pinned first, then each page's cells in reading order. */
    fun all(): List<PanelCell> = listOfNotNull(pinned) + pages.flatMap { PanelGridRules.readingOrder(it.cells) }
}

/** A carried widget's new layout and the page it landed on. */
data class Carry(val layout: PanelLayout, val page: Int)

/** A widget of the catalog: [title] and [line] are its words in Add and its options. [copies] = Add may place a second
 *  instance (phase F; none yet). It only gates MAKING copies: a stored copy of any kind is read and drawn by its kind. */
data class WidgetSpec(val name: String, val title: String, val line: String, val sizes: List<CellSize>, val default: CellSize,
                      val copies: Boolean = false)

/** Every widget the panel can hold, in the Add list's order. Pure data. */
object WidgetCatalog {
    private val S1 = CellSize.S1x1; private val H = CellSize.S2x1; private val F = CellSize.S4x1
    private val SQ = CellSize.S2x2; private val L = CellSize.S4x2

    val ALL: Map<String, WidgetSpec> = listOf(
        WidgetSpec("details", "Details", "Temperatures, clocks, power, fan, memory", listOf(S1, H, F, SQ, L), F),
        WidgetSpec("perf", "Performance", "Performance, fan and refresh rate", listOf(F, L), F),
        WidgetSpec("battery", "Battery", "Charge, time left, what it draws", listOf(H, F), H),
        WidgetSpec("temps", "Temperatures", "CPU, GPU and battery, with the last 10 minutes", listOf(H, F, L), F),
        WidgetSpec("fps", "Frame rate", "Average, lowest, graph", listOf(H, F), F),
        WidgetSpec("now", "This app's settings", "Over a game: its own performance, fan and refresh rate", listOf(H, F), H),
        WidgetSpec("screens", "Screen modes", "Both screens, top only or bottom only", listOf(F), F),
        WidgetSpec("brightness", "Brightness", "Both screens, or each one", listOf(H, SQ), H),
        WidgetSpec("volume", "Volume", "Both screens, or each one", listOf(H, SQ), H),
        WidgetSpec("levels", "Brightness and volume", "Both side by side", listOf(F, L), F),
        WidgetSpec("media", "Media", "What's playing", listOf(H, F), F),
        WidgetSpec("sound", "Sound", "Speaker fix, EQ and volume boost", listOf(F), F),
        WidgetSpec("pads", "Controllers", "Who is player 1, batteries", listOf(H, F), F),
        WidgetSpec("pairs", "App pairs", "Your pairs: one press opens both", listOf(F, L), F),
        WidgetSpec("session", "This session", "How long you have played, battery used", listOf(H, F), H),
        WidgetSpec("storage", "Storage", "Free space inside and on the card", listOf(S1, H), H),
    ).associateBy { it.name }

    /** 1.5.1 (options): the 16 widget names 1.5 knows, frozen (as [OLD_CARDS] is for beta2): a cell of another kind, or a
     *  copy, is one 1.5 dropped, never one its user removed ([PanelMigration.restoreHidden]). Never edit. */
    val WIDGETS_15: Set<String> = setOf("details", "perf", "battery", "temps", "fps", "now", "screens", "brightness", "volume",
        "levels", "media", "sound", "pads", "pairs", "session", "storage")

    /** The ids beta2 knows as cards: their `cards` entries keep being written. */
    val OLD_CARDS: Set<String> = setOf("now", "screens", "levels", "details", "media", "fps")
    /** No action: not a controller stop outside Arrange. */
    val DISPLAY_ONLY: Set<String> = setOf("session", "storage")
    /** A shortcut's only size. */
    val SHORTCUT_SIZES: List<CellSize> = listOf(CellSize.S1x1)

    /** The sizes of a cell id: a shortcut [SHORTCUT_SIZES]; a widget its kind's (a copy's too); an unknown one none (a
     *  newer build's widget keeps the size it has). */
    fun sizes(cellId: String): List<CellSize> = when {
        cellId.startsWith(PanelCell.SHORTCUT) -> SHORTCUT_SIZES
        cellId.startsWith(PanelCell.WIDGET) -> ALL[PanelIds.kind(cellId)]?.sizes ?: emptyList()
        else -> emptyList()
    }
}

/**
 * A page's name: a KEY (translated where it is drawn, so it follows a language change; no escaping), or (1.5.1, custom
 * pages) one the user typed, stored as `c.` + base64url ([PageNameCodec]) and drawn as typed, never looked up. The keys of
 * 1.5 ([KEYS_15]) are the automatic names; [OWN] is an asked-for page with no name of its own ("Page N"); the presets are
 * the New page sheet's and Page options' short list. 1.5 reads any name it doesn't know as "page": "Page N", the cells kept.
 */
object PageNames {
    const val WIDGETS = "widgets"; const val SHORTCUTS = "shortcuts"; const val MORE = "more"; const val PAGE = "page"
    /** 1.5.1 (custom pages): a page asked for (New page's Empty page, or an emptied page named automatically): "Page N",
     *  never dropped for being empty. */
    const val OWN = "own"
    const val GAME = "game"; const val STATS = "stats"; const val MEDIA = "media"; const val BATTERY = "battery"
    const val TOOLS = "tools"; const val FAVOURITES = "favourites"
    /** The short list of names (Page options), in its order. */
    val PRESETS: List<String> = listOf(GAME, STATS, MEDIA, BATTERY, TOOLS, FAVOURITES)
    /** 1.5's names, frozen (Downgrade15Test's codec reads exactly these). Never edit. */
    val KEYS_15: Set<String> = setOf(WIDGETS, SHORTCUTS, MORE, PAGE)
    val KEYS: Set<String> = KEYS_15 + OWN + PRESETS
    /** The names whose page goes when nothing is on it (at Done and at every load): the automatic ones. A page asked for
     *  or named stays. */
    val DROPPED_WHEN_EMPTY: Set<String> = KEYS_15

    fun keptEmpty(name: String): Boolean = name !in DROPPED_WHEN_EMPTY

    /** A stored name as this build keeps it: a key; a typed name in its one stored form (decoded and encoded again); else
     *  "page" (1.5's rule for a name it doesn't know). */
    fun readKey(raw: String): String = when {
        raw in KEYS -> raw
        PageNameCodec.isTyped(raw) -> PageNameCodec.decode(raw)?.let { PageNameCodec.encode(it) } ?: PAGE
        else -> PAGE
    }

    /** A page's name as drawn: [typed] = the user's own text (drawn as it is, never translated). */
    data class PageLabel(val text: String, val typed: Boolean)

    /** "Widgets", "Shortcuts" (the k-th one "Shortcuts k"), "More", the presets ("Stats 2"), "Page N" (N = [index] + 1);
     *  a typed name as typed (no number: two pages may share it). */
    fun label(layout: PanelLayout, index: Int): PageLabel {
        val page = layout.pages.getOrNull(index) ?: return PageLabel("Page ${index + 1}", false)
        if (PageNameCodec.isTyped(page.name)) {
            return PageNameCodec.decode(page.name)?.let { PageLabel(it, true) } ?: PageLabel("Page ${index + 1}", false)
        }
        val k = layout.pages.take(index + 1).count { it.name == page.name }
        fun nth(word: String) = if (k <= 1) word else "$word $k"
        val word = presetTitle(page.name)
        return PageLabel(if (word != null) nth(word) else "Page ${index + 1}", false)
    }

    /** [label]'s text. */
    fun title(layout: PanelLayout, index: Int): String = label(layout, index).text

    /** A name key's word without its number (the sheets' chips); null = a key with no word of its own ("Page N"). */
    fun presetTitle(key: String): String? = when (key) {
        WIDGETS -> "Widgets"
        SHORTCUTS -> "Shortcuts"
        MORE -> "More"
        GAME -> "Game"
        STATS -> "Stats"
        MEDIA -> "Media"
        BATTERY -> "Battery"
        TOOLS -> "Tools"
        FAVOURITES -> "Favourites"
        else -> null
    }
}

/** The grid's pure rules. Cell index = `row * COLS + col`. Every function returns a new value. */
object PanelGridRules {
    const val COLS = 4; const val ROWS = 5; const val MAX_PAGES = 4; const val MAX_PAGES_STORED = 6

    /** 1.5.1 (device pass; was b3y T05's "Up lands on Arrange"): outside Arrange the D-pad's own search runs first (a
     *  control above in the same widget keeps it). Review follow-up: only when it left the cell ([leftCell]) for ANOTHER
     *  page's name in the page row ([inRow], [stop] read right after the move: [RowStop.TAB_OTHER]) does the focus go on to
     *  the page in view's name, so Up never opens another page by surprise. Anything else the search found above stays
     *  reachable with Up: the page in view's name, Arrange, the compass, Close, the tour's "Show me", a cell above.
     *  (Arrange keeps its own rule: [arrangeUpToName].) */
    internal fun upToPageName(leftCell: Boolean, inRow: Boolean, stop: RowStop): Boolean =
        leftCell && inRow && stop == RowStop.TAB_OTHER

    /** 1.5.1 (device pass): in Arrange every stop is ONE focus target and the grid is full of stops (a free spot is one), so
     *  Up from a stop of the first [row] goes straight to the page in view's name (the search took the + above a Full row,
     *  and A then opened New page by surprise); below it the search finds the stop above. */
    fun arrangeUpToName(row: Int): Boolean = row == 0
    /** Cells on one page. */
    const val CELLS = COLS * ROWS

    fun inBounds(col: Int, row: Int, size: CellSize): Boolean =
        col >= 0 && row >= 0 && col + size.w <= COLS && row + size.h <= ROWS

    /** The indexes a rect covers (in bounds only). */
    internal fun indexes(col: Int, row: Int, size: CellSize): List<Int> =
        (row until row + size.h).flatMap { r -> (col until col + size.w).map { c -> r * COLS + c } }.filter { it in 0 until CELLS }

    private fun indexes(c: PanelCell) = indexes(c.col, c.row, c.size)

    fun blocked(layout: PanelLayout): Set<Int> = layout.pinned?.let { indexes(it).toSet() } ?: emptySet()

    fun free(page: PanelPage, blocked: Set<Int>, except: String? = null): BooleanArray {
        val f = BooleanArray(CELLS) { it !in blocked }
        for (c in page.cells) if (c.id != except) for (i in indexes(c)) f[i] = false
        return f
    }

    /** In bounds and every covered index free in [f] (true = free). */
    internal fun fitsFree(f: BooleanArray, col: Int, row: Int, size: CellSize): Boolean =
        inBounds(col, row, size) && indexes(col, row, size).all { f[it] }

    internal fun mark(f: BooleanArray, c: PanelCell) { for (i in indexes(c)) f[i] = false }

    fun fits(page: PanelPage, col: Int, row: Int, size: CellSize, blocked: Set<Int>, except: String? = null): Boolean =
        inBounds(col, row, size) && fitsFree(free(page, blocked, except), col, row, size)

    /** By top row, then left column. */
    fun readingOrder(cells: List<PanelCell>): List<PanelCell> = cells.sortedWith(compareBy<PanelCell>({ it.row }, { it.col }))

    /** Every top-left, in reading order. */
    private val spots: List<Pair<Int, Int>> = (0 until ROWS).flatMap { r -> (0 until COLS).map { c -> c to r } }

    fun firstFree(page: PanelPage, size: CellSize, blocked: Set<Int>): Pair<Int, Int>? {
        val f = free(page, blocked)
        return spots.firstOrNull { (c, r) -> fitsFree(f, c, r, size) }
    }

    /** Of the places where [size] fits AND covers cell ([col], [row]): the top-most, then left-most. */
    fun placeCovering(page: PanelPage, col: Int, row: Int, size: CellSize, blocked: Set<Int>): Pair<Int, Int>? {
        val f = free(page, blocked)
        for (r in row - size.h + 1..row) for (c in col - size.w + 1..col) if (fitsFree(f, c, r, size)) return c to r
        return null
    }

    private fun overlaps(a: PanelCell, b: PanelCell): Boolean =
        a.col < b.col + b.size.w && b.col < a.col + a.size.w && a.row < b.row + b.size.h && b.row < a.row + a.size.h

    /** The free place in [f] nearest to [c]'s top-left (Manhattan distance, ties in reading order). */
    private fun nearest(f: BooleanArray, c: PanelCell): Pair<Int, Int>? =
        spots.filter { (x, y) -> fitsFree(f, x, y, c.size) }.minByOrNull { (x, y) -> Math.abs(x - c.col) + Math.abs(y - c.row) }

    /**
     * The make-room rule (M1 to M5): [incoming] goes at its rect on [page]; the cells it overlaps go first to their
     * place shifted by [delta] (a neighbour swaps places), else to the nearest free place. Null = no room (nothing changes).
     */
    private fun makeRoom(page: PanelPage, incoming: PanelCell, blocked: Set<Int>, delta: Pair<Int, Int>?): PanelPage? {
        if (!inBounds(incoming.col, incoming.row, incoming.size)) return null
        if (indexes(incoming).any { it in blocked }) return null
        val rest = page.cells.filter { it.id != incoming.id }
        val displaced = readingOrder(rest.filter { overlaps(it, incoming) })
        val keep = rest.filter { r -> displaced.none { it.id == r.id } }
        val f = BooleanArray(CELLS) { it !in blocked }
        keep.forEach { mark(f, it) }
        mark(f, incoming)
        val placed = ArrayList<PanelCell>()
        for (d in displaced) {
            val shifted = delta?.let { (dc, dr) -> (d.col + dc to d.row + dr).takeIf { (c, r) -> fitsFree(f, c, r, d.size) } }
            val (c, r) = shifted ?: nearest(f, d) ?: return null
            val moved = d.copy(col = c, row = r)
            mark(f, moved)
            placed += moved
        }
        return PanelPage(page.name, readingOrder(keep + placed + incoming))
    }

    /** [id] to ([col], [row]) on its page; the others make room (never to another page). Null = refused. */
    fun move(page: PanelPage, id: String, col: Int, row: Int, blocked: Set<Int>): PanelPage? {
        val cur = page.cells.firstOrNull { it.id == id } ?: return null
        if (cur.col == col && cur.row == row) return page
        return makeRoom(page, cur.copy(col = col, row = row), blocked, (cur.col - col) to (cur.row - row))
    }

    /** [move] one cell over; out of bounds = null. */
    fun step(page: PanelPage, id: String, dCol: Int, dRow: Int, blocked: Set<Int>): PanelPage? {
        val cur = page.cells.firstOrNull { it.id == id } ?: return null
        return move(page, id, cur.col + dCol, cur.row + dRow, blocked)
    }

    /** [id] at [size] (one of its sizes): anchored at its top-left, moved left / up the least to stay in bounds; the others it
     *  now overlaps go to the nearest free place. Null = no room. */
    fun resize(page: PanelPage, id: String, size: CellSize, blocked: Set<Int>): PanelPage? {
        val cur = page.cells.firstOrNull { it.id == id } ?: return null
        if (size !in WidgetCatalog.sizes(id)) return null
        if (size == cur.size) return page
        val col = minOf(cur.col, COLS - size.w).coerceAtLeast(0)
        val row = minOf(cur.row, ROWS - size.h).coerceAtLeast(0)
        return makeRoom(page, cur.copy(col = col, row = row, size = size), blocked, null)
    }

    /** The sizes [resize] would accept (the options list the others dimmed). */
    fun sizesThatFit(page: PanelPage, id: String, sizes: List<CellSize>, blocked: Set<Int>): List<CellSize> {
        val cur = page.cells.firstOrNull { it.id == id } ?: return emptyList()
        return sizes.filter { it == cur.size || resize(page, id, it, blocked) != null }
    }

    /** Only onto free cells (Add never makes room); null = not free, or [cell] is already on the page. */
    fun add(page: PanelPage, cell: PanelCell, blocked: Set<Int>): PanelPage? {
        if (page.cells.any { it.id == cell.id }) return null
        if (!fits(page, cell.col, cell.row, cell.size, blocked)) return null
        return PanelPage(page.name, readingOrder(page.cells + cell))
    }

    /** From its page, or from [PanelLayout.pinned]. */
    fun remove(layout: PanelLayout, id: String): PanelLayout {
        if (layout.pinned?.id == id) return layout.copy(pinned = null)
        return layout.copy(pages = layout.pages.map { p ->
            if (p.cells.any { it.id == id }) PanelPage(p.name, p.cells.filter { it.id != id }) else p
        })
    }

    /** [id] from page [from] to the next page in [dir] (-1 / +1): the same top-left if it fits, else the first free place;
     *  no room: the page after that, never making room. Past the last page: a new page while there are fewer than
     *  [MAX_PAGES]. Null = refused (nothing changes). */
    fun carry(layout: PanelLayout, from: Int, id: String, dir: Int): Carry? {
        if (dir == 0) return null
        val src = layout.pages.getOrNull(from) ?: return null
        val cell = src.cells.firstOrNull { it.id == id } ?: return null
        val blocked = blocked(layout)
        val pages = layout.pages.toMutableList()
        pages[from] = PanelPage(src.name, src.cells.filter { it.id != id })
        var j = from + dir
        while (j >= 0) {
            if (j == pages.size) {
                if (pages.size >= MAX_PAGES) return null
                pages += PanelPage(PageNames.PAGE, emptyList())
            }
            if (j > pages.lastIndex) return null
            val p = pages[j]
            val at = if (fits(p, cell.col, cell.row, cell.size, blocked)) cell.col to cell.row else firstFree(p, cell.size, blocked)
            if (at != null) {
                pages[j] = PanelPage(p.name, readingOrder(p.cells + cell.copy(col = at.first, row = at.second)))
                return Carry(layout.copy(pages = pages), j)
            }
            j += dir
        }
        return null
    }

    /** At Done: pages with no cells removed (the pinned one does not count), never the last one; [now] remapped to the same
     *  page, else the nearest earlier kept page, else 0. 1.5.1 (custom pages): only pages of an automatic name go (a carry's
     *  "page", an emptied Widgets...); one asked for or named stays ([PageNames.keptEmpty]). */
    fun dropEmpty(layout: PanelLayout, now: Int): Pair<PanelLayout, Int> {
        if (layout.pages.isEmpty()) return layout to 0
        val keep = layout.pages.indices.filter { layout.pages[it].cells.isNotEmpty() || PageNames.keptEmpty(layout.pages[it].name) }
            .ifEmpty { listOf(now.coerceIn(0, layout.pages.lastIndex)) }
        val at = keep.indexOf(now).takeIf { it >= 0 } ?: keep.indexOfLast { it < now }.takeIf { it >= 0 } ?: 0
        return layout.copy(pages = keep.map { layout.pages[it] }) to at
    }

    /** What Add lists for the free cell ([col], [row]) of page [page], placed: every catalog widget not on the panel at its
     *  default if a place covering the cell fits it, else at the largest of its sizes that does; then every shortcut of
     *  [shortcuts] not on the panel at the cell, one cell. 1.5.1 (options): a widget with options in [PanelLayout.away] (it
     *  came back from an older build with no room) is offered with them; an away copy of a known kind after the others. */
    fun addable(layout: PanelLayout, page: Int, col: Int, row: Int, shortcuts: List<String>): List<PanelCell> {
        val pg = layout.pages.getOrNull(page) ?: return emptyList()
        val blocked = blocked(layout)
        val on = layout.all().map { it.id }.toSet()
        val out = ArrayList<PanelCell>()
        fun offer(id: String, spec: WidgetSpec) {
            val tries = listOf(spec.default) + spec.sizes.filter { it != spec.default }.sortedByDescending { it.w * it.h }
            for (s in tries) {
                val at = placeCovering(pg, col, row, s, blocked) ?: continue
                out += PanelCell(id, at.first, at.second, s, layout.away[id].orEmpty())
                break
            }
        }
        for (spec in WidgetCatalog.ALL.values) if (PanelIds.of(spec.name) !in on) offer(PanelIds.of(spec.name), spec)
        for (id in layout.away.keys.sorted()) {
            if (id in on || !PanelIds.validWidget(id) || PanelIds.copyNo(id) <= 1) continue
            WidgetCatalog.ALL[PanelIds.kind(id)]?.let { offer(id, it) }
        }
        if (fits(pg, col, row, CellSize.S1x1, blocked)) {
            for (t in shortcuts.distinct()) if (PanelCell.SHORTCUT + t !in on) out += PanelCell.shortcut(t, col, row)
        }
        return out
    }

    /** Details "On every page". On: Details must be on [page]; its rect is made free on every other page (the others there
     *  go to the nearest free place); then it moves to [PanelLayout.pinned]. Off: the pinned one goes onto [page] at the
     *  same rect (making room), else the first free place. Null = no room. */
    fun pin(layout: PanelLayout, page: Int, on: Boolean): PanelLayout? {
        val p = layout.pages.getOrNull(page) ?: return null
        if (on) {
            if (layout.pinned != null) return null
            val d = p.cells.firstOrNull { it.id == DETAILS } ?: return null
            val pages = layout.pages.toMutableList()
            pages[page] = PanelPage(p.name, p.cells.filter { it.id != DETAILS })
            for (i in pages.indices) if (i != page) {
                val cleared = makeRoom(pages[i], d, emptySet(), null) ?: return null
                pages[i] = PanelPage(cleared.name, cleared.cells.filter { it.id != DETAILS })
            }
            return layout.copy(pages = pages, pinned = d)
        }
        val pin = layout.pinned ?: return null
        val placed = makeRoom(p, pin, emptySet(), null)
            ?: firstFree(p, pin.size, emptySet())?.let { (c, r) -> add(p, pin.copy(col = c, row = r), emptySet()) }
            ?: return null
        return withPage(layout, page, placed).copy(pinned = null)
    }

    /** Replace page [i] (a helper for the UI's results). */
    fun withPage(layout: PanelLayout, i: Int, page: PanelPage): PanelLayout =
        if (i !in layout.pages.indices) layout else layout.copy(pages = layout.pages.toMutableList().apply { this[i] = page })

    /** The only widget that can be pinned. */
    const val DETAILS = "w.details"
}

/** The first controller stop of a page. */
object PanelFocusRules {
    /** b3zc W09: where the ring goes as Arrange starts: the focused cell ([focused], not in the header row [inRow]) stays
     *  focused; from the header (its Arrange button becomes Done) the first cell ([FOCUS_FIRST]), as after a page change. */
    fun arrangeFocus(focused: String?, inRow: Boolean): String = focused?.takeIf { !inRow } ?: FOCUS_FIRST
    /** The first cell in reading order that is a stop; null = none (the focus goes to Arrange). */
    fun firstStop(cells: List<PanelCell>, stop: (PanelCell) -> Boolean): String? =
        PanelGridRules.readingOrder(cells).firstOrNull(stop)?.id

    /** The house's stops: every shortcut, every widget but [WidgetCatalog.DISPLAY_ONLY] (by kind: a copy too); a newer
     *  build's widget ("Not in this version") is display only. */
    fun isStop(cell: PanelCell): Boolean =
        cell.isShortcut || (cell.kind in WidgetCatalog.ALL && cell.kind !in WidgetCatalog.DISPLAY_ONLY)
}

/**
 * The `pages` key: `v1;*=w.details@0041;widgets=w.media@0141,w.now@0241;shortcuts=s.perf@0011`. A cell is
 * `<id>@<col><row><w><h>`, split on the LAST `@`. Reading drops what it can't use, never fails. 1.5.1 (custom pages): a page
 * name is a key ([PageNames.KEYS]) or a typed name `c.<base64url>` ([PageNameCodec]); anything else reads as "page".
 */
object PanelPagesCodec {
    const val VERSION = "v1"
    private const val PINNED = "*="
    private const val DIGITS = 4

    private fun cellText(c: PanelCell) = "${c.id}@${c.col}${c.row}${c.size.w}${c.size.h}"

    fun format(layout: PanelLayout): String = buildString {
        append(VERSION)
        layout.pinned?.let { append(';').append(PINNED).append(cellText(it)) }
        for (p in layout.pages) {
            append(';').append(p.name).append('=')
            append(PanelGridRules.readingOrder(p.cells).joinToString(",") { cellText(it) })
        }
    }

    private fun cellOf(t: String): PanelCell? {
        val at = t.lastIndexOf('@')
        if (at <= 0) return null
        val id = t.substring(0, at)
        val d = t.substring(at + 1)
        if (d.length != DIGITS || !d.all { it in '0'..'9' }) return null
        if (id.length <= 2 || !(id.startsWith(PanelCell.WIDGET) || id.startsWith(PanelCell.SHORTCUT))) return null
        // 1.5.1: a widget id is of the grammar ([PanelIds]): a kind, or a copy `~2` to `~99`
        if (id.startsWith(PanelCell.WIDGET) && !PanelIds.validWidget(id)) return null
        return PanelCell(id, d[0] - '0', d[1] - '0', CellSize(d[2] - '0', d[3] - '0'))
    }

    /** [c] as it may stay where [f] says what is free: an invalid shortcut dropped; a widget at a size it doesn't have takes
     *  its default if that fits there; out of bounds or overlapping = dropped. 1.5.1 (options): a widget of a kind this build
     *  doesn't have ([knownWidget] false: a newer build's) is KEPT at its own rect and size, drawn "Not in this version",
     *  and written back as it was. A copy is read by its kind. */
    private fun accept(c: PanelCell, f: BooleanArray, knownWidget: (String) -> Boolean, validShortcut: (String) -> Boolean): PanelCell? {
        val sized = if (c.isShortcut) {
            if (!validShortcut(c.name)) return null
            if (c.size in WidgetCatalog.SHORTCUT_SIZES) c else c.copy(size = CellSize.S1x1)
        } else {
            val spec = WidgetCatalog.ALL[c.kind]?.takeIf { knownWidget(c.kind) }
            if (spec == null) c.takeIf { it.size.w >= 1 && it.size.h >= 1 }
            else if (c.size in spec.sizes) c else c.copy(size = spec.default)
        } ?: return null
        return sized.takeIf { PanelGridRules.fitsFree(f, it.col, it.row, it.size) }
    }

    fun parse(s: String?, knownWidget: (String) -> Boolean, validShortcut: (String) -> Boolean): PanelLayout? {
        if (s == null) return null
        val tokens = s.split(';')
        if (tokens.firstOrNull() != VERSION) return null
        val seen = HashSet<String>()
        val all = BooleanArray(PanelGridRules.CELLS) { true }
        val pinned = tokens.drop(1).firstOrNull { it.startsWith(PINNED) }?.let { cellOf(it.substring(PINNED.length)) }
            ?.takeIf { it.id == PanelGridRules.DETAILS }?.let { accept(it, all, knownWidget, validShortcut) }
        val blocked = pinned?.let { PanelGridRules.indexes(it.col, it.row, it.size).toSet() } ?: emptySet()
        pinned?.let { seen += it.id }
        val pages = ArrayList<PanelPage>()
        for (t in tokens.drop(1)) {
            if (t.isEmpty() || t.startsWith(PINNED)) continue
            val eq = t.indexOf('=')
            if (eq <= 0) continue
            if (pages.size >= PanelGridRules.MAX_PAGES_STORED) break
            val name = PageNames.readKey(t.substring(0, eq))
            val f = BooleanArray(PanelGridRules.CELLS) { it !in blocked }
            val cells = ArrayList<PanelCell>()
            for (e in t.substring(eq + 1).split(',')) {
                if (e.isEmpty()) continue
                val c = cellOf(e) ?: continue
                if (c.id in seen) continue
                val ok = accept(c, f, knownWidget, validShortcut) ?: continue
                seen += ok.id
                PanelGridRules.mark(f, ok)
                cells += ok
            }
            pages += PanelPage(name, PanelGridRules.readingOrder(cells))
        }
        if (pages.isEmpty()) return null
        return PanelLayout(pages, pinned)
    }
}

/** From the old flat keys to pages and back. Pure. */
object PanelMigration {
    data class Flat(val cards: String, val tiles: String?, val cardSizes: String?)
    /** What [resolve] made of the stored keys: the layout, Details' look, and whether it was built from the flat keys. */
    data class Resolved(val layout: PanelLayout, val detailsLook: CardSize, val rebuilt: Boolean)

    /** Shortcuts on one migrated Shortcuts page. */
    const val SHORTCUTS_PER_PAGE = PanelGridRules.CELLS
    private const val TILES = "tiles"
    private const val DETAILS = "details"

    /** An old card size to a grid size: Details Small / Large = Full row (One line / Big numbers), Full = Large (rows of
     *  three); Media and Frame rate Small = Half row, Full = Full row; the others their default. */
    fun gridSizeOf(name: String, s: CardSize): CellSize = when (name) {
        DETAILS -> if (s == CardSize.FULL) CellSize.S4x2 else CellSize.S4x1
        "media", "fps" -> if (s == CardSize.SMALL) CellSize.S2x1 else CellSize.S4x1
        // 1.5.1 (panel polish B2): This app's settings is added at a Half row now, but the old card (a full row) and the first
        // layout stay a Full row: the first layout's text is what 1.5's Reset writes ([optsOnLoad] tells a reset by it)
        "now" -> CellSize.S4x1
        else -> WidgetCatalog.ALL[name]?.default ?: CellSize.S4x1
    }

    /** A grid size back to the old card size (what `card_sizes` says, what the old composables read). */
    fun cardSizeOf(name: String, size: CellSize, detailsLook: CardSize): CardSize = when (name) {
        DETAILS -> when (size) {
            CellSize.S4x1 -> if (detailsLook == CardSize.SMALL) CardSize.SMALL else CardSize.LARGE
            CellSize.S1x1, CellSize.S2x1 -> CardSize.LARGE
            else -> CardSize.FULL
        }
        "media", "fps" -> if (size == CellSize.S2x1) CardSize.SMALL else CardSize.FULL
        else -> CardSize.FULL
    }

    /** Details' look from `card_sizes`: One line (Small) or Big numbers (Large; also when it says nothing). */
    fun lookOf(sizes: Map<String, CardSize>): CardSize = if (sizes[DETAILS] == CardSize.SMALL) CardSize.SMALL else CardSize.LARGE

    /** The panel built from the old keys. Never drops anything. */
    fun fromFlat(cards: List<Pair<String, Boolean>>, tiles: List<String>, sizes: Map<String, CardSize>): PanelLayout {
        val shown = cards.filter { it.second }.map { it.first }.distinct()
        val widgetPages = mutableListOf(PanelPage(PageNames.WIDGETS, emptyList()))
        fun place(name: String, size: CellSize) {
            for (i in widgetPages.indices) {
                val p = widgetPages[i]
                val at = PanelGridRules.firstFree(p, size, emptySet()) ?: continue
                widgetPages[i] = PanelPage(p.name, PanelGridRules.readingOrder(p.cells + PanelCell.widget(name, at.first, at.second, size)))
                return
            }
            widgetPages += PanelPage(PageNames.MORE, listOf(PanelCell.widget(name, 0, 0, size)))
        }
        // Details hidden: it takes the old top bar's place, so nobody loses the numbers (One line, at the top)
        if (DETAILS !in shown) place(DETAILS, CellSize.S4x1)
        for (n in shown) if (n != TILES && n in WidgetCatalog.ALL) place(n, gridSizeOf(n, PanelCardRules.sizeOf(n, sizes)))
        val shortcutPages = if (TILES in shown) tiles.distinct().chunked(SHORTCUTS_PER_PAGE).map { chunk ->
            PanelPage(PageNames.SHORTCUTS, chunk.mapIndexed { i, t ->
                PanelCell.shortcut(t, i % PanelGridRules.COLS, i / PanelGridRules.COLS) })
        } else emptyList()
        val tilesFirst = shown.firstOrNull() == TILES
        return PanelLayout(if (tilesFirst) shortcutPages + widgetPages else widgetPages + shortcutPages)
    }

    /** The old keys a save writes beside `pages`: beta2's exact `cards` shape; `tiles` null = left as it is. */
    fun toFlat(layout: PanelLayout, detailsLook: CardSize): Flat {
        val listed = LinkedHashMap<String, Boolean>()
        val tiles = ArrayList<String>()
        for (c in layout.all()) {
            if (c.isShortcut) { if (TILES !in listed) listed[TILES] = true; tiles += c.name }
            else if (c.name in WidgetCatalog.OLD_CARDS && c.name !in listed) listed[c.name] = true
        }
        for (n in PanelCards.NAMES.keys) if (n !in listed) listed[n] = false
        val sizes = LinkedHashMap<String, CardSize>()
        for (n in PanelCardRules.SIZES.keys) {
            val cell = layout.find(PanelCell.WIDGET + n)?.second ?: continue
            val s = cardSizeOf(n, cell.size, detailsLook)
            if (s != CardSize.FULL) sizes[n] = s
        }
        return Flat(PanelCardRules.formatCards(listed.map { it.key to it.value }), tiles.takeIf { it.isNotEmpty() }?.joinToString(","),
            PanelCardRules.formatSizes(sizes).ifEmpty { null })
    }

    private fun shownOf(cardsKey: String?): List<String> =
        PanelCardRules.parseCards(cardsKey, PanelCards.NAMES.keys, PanelCards.DEFAULT).filter { it.second }.map { it.first }

    /** An older build changed the panel since `pages` was written (or Game controls' tile was offered): what [toFlat] would
     *  write differs from the stored flat keys. [tilesKey] = the shortcut list as read (`PanelShortcuts.chosen`, valid ids).
     *  Only the shown cards' order, the tiles and the sizes of the cards on the panel count. */
    fun stale(stored: PanelLayout, detailsLook: CardSize, cardsKey: String?, tilesKey: String?, sizesKey: String?): Boolean {
        val flat = toFlat(stored, detailsLook)
        if (shownOf(flat.cards) != shownOf(cardsKey)) return true
        if (flat.tiles != null && flat.tiles != tilesKey) return true
        val a = PanelCardRules.parseSizes(flat.cardSizes)
        val b = PanelCardRules.parseSizes(sizesKey)
        return PanelCardRules.SIZES.keys.any { n ->
            stored.find(PanelCell.WIDGET + n) != null && PanelCardRules.sizeOf(n, a) != PanelCardRules.sizeOf(n, b)
        }
    }

    /** After a downgrade-and-back: rebuilt from the flat keys, then each new-only widget of [stored] put back on
     *  the page of the same index at its rect if free, else the first free place there, else the first page with room, else
     *  it leaves the panel (Add lists it again). The pinned Details is kept if it is shown and its rect is free everywhere. */
    fun reconcile(stored: PanelLayout, cards: List<Pair<String, Boolean>>, tiles: List<String>, sizes: Map<String, CardSize>): PanelLayout {
        var out = fromFlat(cards, tiles, sizes)
        val pin = stored.pinned
        if (pin != null && cards.any { it.first == DETAILS && it.second }) {
            val without = PanelGridRules.remove(out, pin.id)
            val rect = PanelGridRules.indexes(pin.col, pin.row, pin.size)
            if (without.pages.all { p -> PanelGridRules.free(p, emptySet()).let { f -> rect.all { f[it] } } }) out = without.copy(pinned = pin)
        }
        stored.pages.forEachIndexed { i, page ->
            for (c in page.cells) {
                if (c.isShortcut || c.name in WidgetCatalog.OLD_CARDS || out.find(c.id) != null) continue
                placeBack(out, i, c)?.let { out = it }
            }
        }
        return out
    }

    /** [c] put back as [reconcile] does: on page [i] at its rect if free, else the first free place there, else the first
     *  page with room. Null = no room anywhere. */
    private fun placeBack(out: PanelLayout, i: Int, c: PanelCell): PanelLayout? {
        val blocked = PanelGridRules.blocked(out)
        val same = out.pages.getOrNull(i)
        val at: Pair<Int, PanelCell> = when {
            same != null && PanelGridRules.fits(same, c.col, c.row, c.size, blocked) -> i to c
            same != null -> PanelGridRules.firstFree(same, c.size, blocked)?.let { (x, y) -> i to c.copy(col = x, row = y) }
            else -> null
        } ?: out.pages.indices.firstNotNullOfOrNull { j ->
            PanelGridRules.firstFree(out.pages[j], c.size, blocked)?.let { (x, y) -> j to c.copy(col = x, row = y) }
        } ?: return null
        val p = out.pages[at.first]
        return PanelGridRules.withPage(out, at.first, PanelPage(p.name, PanelGridRules.readingOrder(p.cells + at.second)))
    }

    /**
     * 1.5.1 (custom pages): the names back after 1.5. 1.5 read a name it doesn't know (typed, a preset, own) as "page" and
     * saved it so. Each such page of [now] gets back the name of the [prior] page it shares the MOST widgets and shortcuts
     * with, pairs taken by that count (ties: the lower page of [now], then the lower prior page), each page once. A prior
     * "page" competes too (it keeps the plain name). Review F7: matched by index, a page 1.5 emptied and dropped gave its name
     * to the page that took one of its widgets ([Racing: b] + [Stats: c1, c2] became [page: c1, c2, b], named Racing).
     */
    internal fun namesBack(now: PanelLayout, prior: PanelLayout): PanelLayout {
        fun readAsPage(name: String) = name == PageNames.PAGE || name !in PageNames.KEYS_15
        data class Pair3(val out: Int, val prior: Int, val shared: Int)
        val pairs = ArrayList<Pair3>()
        now.pages.forEachIndexed { o, here ->
            if (here.name != PageNames.PAGE) return@forEachIndexed
            val ids = here.cells.mapTo(HashSet()) { it.id }
            prior.pages.forEachIndexed { k, was ->
                if (!readAsPage(was.name)) return@forEachIndexed
                val n = was.cells.count { it.id in ids }
                if (n > 0) pairs += Pair3(o, k, n)
            }
        }
        pairs.sortWith(compareByDescending<Pair3> { it.shared }.thenBy { it.out }.thenBy { it.prior })
        var out = now
        val usedOut = HashSet<Int>(); val usedPrior = HashSet<Int>()
        for (m in pairs) {
            if (m.out in usedOut || m.prior in usedPrior) continue
            usedOut += m.out; usedPrior += m.prior
            val name = prior.pages[m.prior].name
            if (name != PageNames.PAGE) out = PanelGridRules.withPage(out, m.out, out.pages[m.out].copy(name = name))
        }
        return out
    }

    /**
     * 1.5.1 (options): the round trip through 1.5. [now] = the panel as loaded (options attached, [PanelLayout.away] = every
     * stored entry not placed); [prior] = the `pages` 1.5.1 last wrote (the options file's copy, options attached). For each
     * widget of [prior] that is no longer on the panel: one 1.5 could not see ([PanelIds.hiddenFrom15]: a copy, a newer kind)
     * comes back with its options as [reconcile] puts things back (no room: its entry stays in `away`, Add offers it); one
     * 1.5 knew was removed there, so its entry goes.
     */
    fun restoreHidden(now: PanelLayout, prior: PanelLayout?): PanelLayout {
        prior ?: return now
        var out = namesBack(now, prior)
        val away = LinkedHashMap(now.away)
        // A prior page survived 1.5 when something on it is still on the panel; one that held nothing 1.5 could see (or
        // only what was removed there) looked empty to 1.5, which removed it, wherever it was: the pages after it moved up
        // one. [kept] = the surviving prior pages so far, [added] = the pages put back so far.
        var kept = 0
        var added = 0
        prior.pages.forEach { page ->
            val survived = page.cells.any { now.find(it.id) != null }
            var at = kept + added
            var made = survived
            for (c in page.cells) {
                if (c.isShortcut || out.find(c.id) != null) continue
                if (!PanelIds.hiddenFrom15(c.id)) { away.remove(c.id); continue }
                // the removed page comes back at its own place (four pages at most; else its widgets go where there is room)
                if (!made && out.pages.size < PanelGridRules.MAX_PAGES) {
                    at = at.coerceAtMost(out.pages.size)
                    out = out.copy(pages = out.pages.subList(0, at) + PanelPage(page.name, emptyList()) + out.pages.subList(at, out.pages.size))
                    added++
                    made = true
                }
                val placed = placeBack(out, at, c.copy(opts = away[c.id] ?: c.opts))
                if (placed != null) { out = placed; away.remove(c.id) } else away[c.id] = away[c.id] ?: c.opts
            }
            if (survived) kept++
        }
        return out.copy(away = away)
    }

    /** What `pages` 1.5's Reset writes (and 1.5.1's: the first layout, [fromFlat] of the default cards and shortcuts). */
    fun freshPagesText(): String = PanelPagesCodec.format(fromFlat(PanelCards.DEFAULT, PanelShortcuts.DEFAULT, emptyMap()))

    /**
     * The options file as a load uses it, and whether an older build rewrote `pages` since (then [restoreHidden] runs and the
     * panel is saved once). 1.5's Reset rewrites `pages` to [freshPages] but can't remove `widget_opts`, a key it doesn't
     * know: that file is read as none, so the reset holds (the copies and newer kinds it had don't come back). Known limit:
     * a 1.5 panel arranged by hand into exactly the first layout reads as a reset too.
     */
    fun optsOnLoad(opts: WidgetOptsFile, pagesKey: String?, freshPages: String): Pair<WidgetOptsFile, Boolean> {
        val repair = opts.pages != null && opts.pages != pagesKey
        return (if (repair && pagesKey == freshPages) WidgetOptsFile() else opts) to repair
    }

    /** What the store loads: `pages` as stored, rebuilt when an older build changed the flat keys since, or the
     *  migration when there is no `pages`. [tiles] = the valid shortcut list as read. Details' look: from `card_sizes`, or One
     *  line when the panel is built from cards that hide Details (it takes the old top bar's place). */
    fun resolve(pagesKey: String?, cards: List<Pair<String, Boolean>>, tiles: List<String>, sizes: Map<String, CardSize>,
                cardsKey: String?, sizesKey: String?, knownWidget: (String) -> Boolean, validShortcut: (String) -> Boolean): Resolved {
        val look = lookOf(sizes)
        val builtLook = if (cards.none { it.first == DETAILS && it.second }) CardSize.SMALL else look
        val stored = PanelPagesCodec.parse(pagesKey, knownWidget, validShortcut)
            ?: return Resolved(fromFlat(cards, tiles, sizes), builtLook, true)
        if (!stale(stored, look, cardsKey, tiles.joinToString(","), sizesKey)) return Resolved(stored, look, false)
        return Resolved(reconcile(stored, cards, tiles, sizes), builtLook, true)
    }
}

/** The store's other pure rules. */
object PanelPagesRules {
    /** The frame rate helper is wanted: the Frame rate widget on any page, or Details on the panel with Frame rate among its
     *  readouts, or Frame rate among the numbers at the top. */
    fun wantsFps(layout: PanelLayout, details: List<String>, rowNumbers: List<String>): Boolean =
        hasKind(layout, FPS) ||
            (layout.find(PanelGridRules.DETAILS) != null && FPS in details) || FPS in rowNumbers

    /** b3x (device pass W): the panel as loaded: no page with nothing on it (never the last one), the page in view [pageNow]
     *  (out of range = the first) remapped as Done remaps it. The same layout (equal) when nothing went. */
    fun healed(layout: PanelLayout, pageNow: Int): Pair<PanelLayout, Int> {
        val now = pageNow.takeIf { it in layout.pages.indices } ?: 0
        val (kept, at) = PanelGridRules.dropEmpty(layout, now)
        return (if (kept.pages.size == layout.pages.size) layout else kept) to at
    }

    /** The 10-minute history: the Details sheet's switch, or Temperatures on any page. */
    fun historyWanted(historySwitch: Boolean, layout: PanelLayout): Boolean =
        historySwitch || hasKind(layout, TEMPS)

    /** 1.5.1: a widget of [kind] on the panel, the first instance or a copy. */
    fun hasKind(layout: PanelLayout, kind: String): Boolean = layout.all().any { !it.isShortcut && it.kind == kind }

    /** Known [DetailsItems] ids, once each, at most [PanelDims.MAX_ROW_NUMBERS]. */
    fun parseRowNumbers(s: String?): List<String> =
        s?.split(',')?.filter { it in DetailsItems.NAMES }?.distinct()?.take(PanelDims.MAX_ROW_NUMBERS) ?: emptyList()

    /** Null = none (the key is removed). */
    fun formatRowNumbers(ids: List<String>): String? =
        ids.filter { it in DetailsItems.NAMES }.distinct().take(PanelDims.MAX_ROW_NUMBERS).takeIf { it.isNotEmpty() }?.joinToString(",")

    private const val FPS = "fps"
    private const val TEMPS = "temps"
}

/** The panel's pages: Android + Compose state. Everything lives in thor_panel (backed up whole). */
object PanelPages {
    /** The new panel (true) or today's (false: one line to roll back). */
    const val ON = true

    const val KEY_PAGES = "pages"
    const val KEY_PAGE_NOW = "page_now"
    const val KEY_ROW_CLOCK = "row_clock"
    const val KEY_ROW_NUMBERS = "row_numbers"
    const val KEY_TOUR_SEEN = "panel_tour_seen"
    const val KEY_TOUR_OFFERS = "panel_tour_offers"
    /** Details' look (One line or Big numbers) whatever its size: `card_sizes` holds it only at Full row (final review). */
    const val KEY_DETAILS_LOOK = "details_look"
    /** 1.5.1 (panel v2): every widget instance's options, JSON ([WidgetOptsCodec]); absent = every default (today's look).
     *  Created by the first save, in the same edit as `pages`, or by a load that heals the panel (an empty page, a round
     *  trip through 1.5: [load] saves the healed panel once); a load with nothing to heal writes nothing. */
    const val KEY_WIDGET_OPTS = "widget_opts"
    /** Every key the new panel added to thor_panel; each is optional (absent = today's panel). */
    val KEYS: List<String> = listOf(KEY_PAGES, KEY_PAGE_NOW, KEY_ROW_CLOCK, KEY_ROW_NUMBERS, KEY_TOUR_SEEN, KEY_TOUR_OFFERS,
        KEY_DETAILS_LOOK, KEY_WIDGET_OPTS)

    private const val FILE = "thor_panel"
    private const val CARDS = "cards"
    private const val TILES = "tiles"
    private const val CARD_SIZES = "card_sizes"

    var layout by mutableStateOf(PanelLayout(emptyList()))
        private set
    /** The page in view. */
    var page by mutableIntStateOf(0)
        private set
    var rowClock by mutableStateOf(true)
        private set
    var rowNumbers by mutableStateOf<List<String>>(emptyList())
        private set
    private var look by mutableStateOf(CardSize.LARGE)

    /** The 10-minute history is wanted (its switch, or Temperatures on the panel). */
    val historyWanted: Boolean get() = PanelPagesRules.historyWanted(PanelCards.history, layout)

    /** [load] ran: the store speaks for the panel (else the old cards do). */
    internal val loaded: Boolean get() = layout.pages.isNotEmpty()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** A widget id the catalog knows. */
    internal fun knownWidget(name: String): Boolean = name in WidgetCatalog.ALL
    /** A shortcut that can be on the panel: a catalog tile, or an "Open…" tile whose app or pair still exists. */
    internal fun validShortcut(id: String): Boolean = id in PanelShortcuts.CATALOG || PanelShortcuts.isOpenTile(id)

    /** As [validShortcut], and an "Open…" app shortcut's app is still installed (final review: an uninstalled app's
     *  shortcut stayed on its page as an invisible hole; the load drops it, the next save cleans it). */
    internal fun shortcutHere(ctx: Context, id: String): Boolean = validShortcut(id) &&
        (!OpenTargets.isApp(id) || runCatching { ctx.packageManager.getApplicationInfo(OpenTargets.appPkg(id), 0) }.isSuccess)

    fun load(ctx: Context) {
        PanelCards.load(ctx)
        val p = prefs(ctx)
        val valid: (String) -> Boolean = { shortcutHere(ctx, it) }
        val tiles = PanelShortcuts.chosen(ctx).filter(valid)
        val pagesKey = p.getString(KEY_PAGES, null)
        val r = PanelMigration.resolve(pagesKey, PanelCards.cards.toList(), tiles, PanelCards.sizes.toMap(),
            p.getString(CARDS, null), p.getString(CARD_SIZES, null), ::knownWidget, valid)
        // 1.5.1 (options): each instance's options on its cell; `pages` rewritten by an older build since (1.5 drops copies and
        // newer kinds): those come back, and the result is saved once (then the copy in the options file matches again).
        // A Reset on 1.5 left the options key behind: it is read as none ([PanelMigration.optsOnLoad])
        val (opts, repair) = PanelMigration.optsOnLoad(WidgetOptsCodec.parse(p.getString(KEY_WIDGET_OPTS, null)), pagesKey,
            PanelMigration.freshPagesText())
        val prior = if (repair) PanelPagesCodec.parse(opts.pages, ::knownWidget) { true }?.let { WidgetOptsCodec.attach(it, opts) } else null
        val start = PanelMigration.restoreHidden(WidgetOptsCodec.attach(r.layout, opts), prior)
        // Details' look: `card_sizes` says it at Full row (an older build may have changed it); at any other size its own key
        val atFullRow = start.find(PanelGridRules.DETAILS)?.second?.size == CellSize.S4x1
        look = if (r.rebuilt || atFullRow) r.detailsLook else lookOf(p.getString(KEY_DETAILS_LOOK, null)) ?: r.detailsLook
        // b3x (device pass W): an empty page never outlives Arrange; one saved by an older build (closed in Arrange after a
        // carry back: "Page 3, Nothing here yet") goes here, and the healed panel is written back
        val storedPage = p.getInt(KEY_PAGE_NOW, 0)
        val (healed, at) = PanelPagesRules.healed(start, storedPage)
        layout = healed
        page = at
        rowClock = p.getBoolean(KEY_ROW_CLOCK, true)
        rowNumbers = PanelPagesRules.parseRowNumbers(p.getString(KEY_ROW_NUMBERS, null))
        mirror(PanelMigration.toFlat(healed, look))
        PanelFps.wanted = PanelPagesRules.wantsFps(layout, PanelCards.details, rowNumbers)
        if (healed != start || repair) {
            set(ctx, healed)
            if (at != storedPage) p.edit().putInt(KEY_PAGE_NOW, at).apply()
        }
    }

    /** b3x (device pass W): Arrange's end (Done, B, the guide's last step, and the panel closed while arranging, by any way):
     *  the pages with nothing on them go ([PanelGridRules.dropEmpty]), the page in view remapped to the same page, else
     *  the nearest earlier one. Saved only when a page went. */
    fun dropEmptyPages(ctx: Context) {
        if (!loaded) return
        val (next, now) = PanelGridRules.dropEmpty(layout, page)
        if (next == layout) return
        set(ctx, next)
        setPage(ctx, now)
    }

    /** The old composables read the cards and their sizes: kept equal to the flat keys. */
    private fun mirror(flat: PanelMigration.Flat) {
        val cards = PanelCardRules.parseCards(flat.cards, PanelCards.NAMES.keys, PanelCards.DEFAULT)
        if (PanelCards.cards.toList() != cards) { PanelCards.cards.clear(); PanelCards.cards.addAll(cards) }
        val sizes = PanelCardRules.parseSizes(flat.cardSizes)
        if (PanelCards.sizes.toMap() != sizes) { PanelCards.sizes.clear(); PanelCards.sizes.putAll(sizes) }
    }

    /** Saves [next]: `pages`, the options ([KEY_WIDGET_OPTS]) and the old keys in one edit; then the mirrors, the frame rate
     *  helper, the history ring. An instance placed again leaves [PanelLayout.away] (removed later, its options go too). */
    fun set(ctx: Context, nextIn: PanelLayout) {
        if (nextIn.pages.isEmpty()) return
        val placed = nextIn.all().map { it.id }.toSet()
        val next = if (nextIn.away.keys.none { it in placed }) nextIn else nextIn.copy(away = nextIn.away.filterKeys { it !in placed })
        val history = historyWanted
        val flat = PanelMigration.toFlat(next, look)
        // final review: the page in view kept in range is remembered too (else the next opening fell back to the first page)
        val clamped = page.coerceIn(0, next.pages.lastIndex)
        val pagesText = PanelPagesCodec.format(next)
        prefs(ctx).edit().apply {
            putString(KEY_PAGES, pagesText)
            putString(KEY_WIDGET_OPTS, WidgetOptsCodec.format(pagesText, next))
            putString(CARDS, flat.cards)
            flat.tiles?.let { putString(TILES, it) }
            if (flat.cardSizes == null) remove(CARD_SIZES) else putString(CARD_SIZES, flat.cardSizes)
            putString(KEY_DETAILS_LOOK, lookKey(look))
            if (clamped != page) putInt(KEY_PAGE_NOW, clamped)
        }.apply()
        layout = next
        page = clamped
        mirror(flat)
        fpsCheck()
        if (historyWanted != history) PanelHistory.apply(ctx.applicationContext, historyWanted)
    }

    /** A card or a readout that shows the frame rate came or went: the service asks the helper again. */
    internal fun fpsCheck() {
        if (!loaded) return
        val want = PanelPagesRules.wantsFps(layout, PanelCards.details, rowNumbers)
        if (want != PanelFps.wanted) { PanelFps.wanted = want; ForegroundAppService.panelFpsChanged() }
    }

    /** The page in view, remembered between openings. [count] = the pages there are (a lift's working copy may have one
     *  more than the saved panel: the page a carry made). */
    fun setPage(ctx: Context, i: Int, count: Int = layout.pages.size) {
        val at = i.coerceIn(0, (count - 1).coerceAtLeast(0))
        if (at == page) return
        page = at
        prefs(ctx).edit().putInt(KEY_PAGE_NOW, at).apply()
    }

    fun setRowClock(ctx: Context, on: Boolean) {
        rowClock = on
        prefs(ctx).edit().putBoolean(KEY_ROW_CLOCK, on).apply()
    }

    fun setRowNumbers(ctx: Context, ids: List<String>) {
        val s = PanelPagesRules.formatRowNumbers(ids)
        rowNumbers = PanelPagesRules.parseRowNumbers(s)
        prefs(ctx).edit().apply { if (s == null) remove(KEY_ROW_NUMBERS) else putString(KEY_ROW_NUMBERS, s) }.apply()
        fpsCheck()
    }

    /** The first layout (a fresh install's), saved; also the cards' and the shortcuts' defaults, and the top row's. */
    fun reset(ctx: Context) {
        PanelCards.reset(ctx)
        PanelShortcuts.save(ctx, PanelShortcuts.DEFAULT)
        prefs(ctx).edit().remove(KEY_PAGE_NOW).remove(KEY_ROW_CLOCK).remove(KEY_ROW_NUMBERS).remove(KEY_DETAILS_LOOK)
            .remove(KEY_WIDGET_OPTS).apply()
        page = 0; rowClock = true; rowNumbers = emptyList()
        look = CardSize.SMALL
        set(ctx, PanelMigration.fromFlat(PanelCards.cards.toList(), PanelShortcuts.DEFAULT, emptyMap()))
    }

    fun widgetSize(name: String): CellSize? = layout.find(PanelCell.WIDGET + name)?.second?.size
    fun onPanel(cellId: String): Boolean = layout.find(cellId) != null
    /** 1.5.1: a widget of [kind] on the panel (a copy too). */
    fun hasKind(kind: String): Boolean = PanelPagesRules.hasKind(layout, kind)

    /** Details' look at Full row: One line ([CardSize.SMALL]) or Big numbers ([CardSize.LARGE]). */
    fun detailsLook(): CardSize = look

    fun setDetailsLook(ctx: Context, look: CardSize) {
        val l = if (look == CardSize.SMALL) CardSize.SMALL else CardSize.LARGE
        if (l == this.look) return
        this.look = l
        if (loaded) set(ctx, layout)
    }

    private const val LOOK_ONE_LINE = "small"
    private const val LOOK_BIG = "large"
    /** [KEY_DETAILS_LOOK]'s value: One line or Big numbers. */
    internal fun lookKey(l: CardSize): String = if (l == CardSize.SMALL) LOOK_ONE_LINE else LOOK_BIG
    /** [KEY_DETAILS_LOOK] read back; null = absent or unknown (then `card_sizes` says, as before the key). */
    internal fun lookOf(s: String?): CardSize? = when (s) { LOOK_ONE_LINE -> CardSize.SMALL; LOOK_BIG -> CardSize.LARGE; else -> null }
}

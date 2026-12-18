package app.wayfinder

/*
 * 1.5.1 (custom pages, 2026-12-14 night: "maybe a user can also add a custom page too"; its implementation spec of
 * 2026-12-15): the pure rules of a page of your own. A new page (empty, or started from a template
 * of widgets that are not on the panel yet), a page's name (a key, or one the user types, stored as `c.` + base64url), its
 * place and its deletion. No Compose and no words here: the words are PanelWords' (PanelGrid.kt) and PageNames'
 * (PanelPages.kt). CustomPagesTest, Downgrade15Test, PanelBackupKeysTest.
 */

/**
 * A page name the user typed, in the `pages` key's page-name slot: `c.` + base64url (no padding) of its UTF-8. Only
 * `A-Za-z0-9-_` and the `.`: never `;`, `=` or `,`, so the `pages` grammar is untouched. 1.5 (and anything else that does
 * not know the form) reads it as an unknown name: "Page N", the cells kept.
 */
object PageNameCodec {
    const val PREFIX = "c."
    /** Unicode code points (an emoji is 1; a family of three joined is 5). */
    const val MAX = 16
    /** 16 code points of at most 4 bytes = 64 bytes = 86 base64 characters. */
    private val TOKEN = Regex("c\\.[A-Za-z0-9_-]{2,86}")
    private const val ZWJ = 0x200D

    fun isTyped(key: String): Boolean = key.startsWith(PREFIX)

    private fun bidi(cp: Int): Boolean = cp == 0x061C || cp == 0x200E || cp == 0x200F || cp in 0x202A..0x202E || cp in 0x2066..0x2069

    /** Never in a name: control characters, a lone surrogate, line and paragraph separators, the bidi controls. The joiner
     *  (ZWJ), the emoji variation selector and code points this JDK does not know yet (newer emoji) stay. */
    private fun dropped(cp: Int): Boolean {
        val t = Character.getType(cp)
        return t == Character.CONTROL.toInt() || t == Character.SURROGATE.toInt() || t == Character.LINE_SEPARATOR.toInt() ||
            t == Character.PARAGRAPH_SEPARATOR.toInt() || bidi(cp)
    }

    private fun space(cp: Int): Boolean = Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == NEL
    /** The next-line control (Java counts it as no space). */
    private const val NEL = 0x85

    /** Review F8: draws nothing on its own: a format character (the zero-width space, the word joiner, ZWJ), a variation
     *  selector, the combining grapheme joiner, the Hangul fillers, the braille blank. A name of only these (and spaces)
     *  is no name. */
    private fun invisible(cp: Int): Boolean = Character.getType(cp) == Character.FORMAT.toInt() || cp == 0x034F ||
        cp in 0x180B..0x180F || cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF ||
        cp == 0x115F || cp == 0x1160 || cp == 0x3164 || cp == 0xFFA0 || cp == 0x2800

    /** The name shows something: at least one code point that is neither a space nor [invisible]. */
    private fun visible(s: String): Boolean = codePoints(s).any { !space(it) && !invisible(it) }

    private fun codePoints(s: String): List<Int> {
        val out = ArrayList<Int>(s.length)
        var i = 0
        while (i < s.length) { val cp = s.codePointAt(i); out += cp; i += Character.charCount(cp) }
        return out
    }

    private fun text(cps: List<Int>): String = buildString { cps.forEach { appendCodePoint(it) } }

    /** Live, as the user types: what can never be in a name left out, at most [MAX] code points (never half a pair). Spaces
     *  are kept as typed ([clean] tidies them at the end). */
    fun capInput(raw: String): String = text(codePoints(raw).map { if (space(it) && dropped(it)) ' '.code else it }
        .filterNot { dropped(it) }.take(MAX))

    /** The name as stored: what can never be in a name left out, each run of spaces one space, trimmed, at most [MAX] code
     *  points, no joiner or space left at its end. */
    fun clean(raw: String): String {
        val out = ArrayList<Int>()
        for (cp in codePoints(raw)) {
            // review F8: a space first (a tab, a line break between two words is one space, never dropped: "RacingGames")
            if (space(cp)) { if (out.isNotEmpty() && out.last() != ' '.code) out += ' '.code; continue }
            if (dropped(cp)) continue
            out += cp
        }
        var cps: List<Int> = out.take(MAX)
        while (cps.isNotEmpty() && (cps.last() == ' '.code || cps.last() == ZWJ)) cps = cps.dropLast(1)
        return text(cps)
    }

    /** The stored form of a typed name; null = nothing left once cleaned. */
    fun encode(raw: String): String? {
        val c = clean(raw)
        if (c.isBlank() || !visible(c)) return null
        return PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(c.toByteArray(Charsets.UTF_8))
    }

    /** The name a stored form holds; null = not one this build wrote (not the grammar, not base64url, not UTF-8, or not a
     *  clean name): the page reads as "Page N". */
    fun decode(token: String): String? {
        if (!TOKEN.matches(token)) return null
        val bytes = runCatching { java.util.Base64.getUrlDecoder().decode(token.substring(PREFIX.length)) }.getOrNull() ?: return null
        val s = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull() ?: return null
        return s.takeIf { it.isNotEmpty() && clean(it) == it && visible(it) }
    }
}

/** A new page's start (the New page sheet): an empty page, or one with a few widgets that are not on the panel yet. */
object PageTemplates {
    private val S2x1 = CellSize.S2x1; private val S4x1 = CellSize.S4x1; private val S4x2 = CellSize.S4x2

    /** [key] = the new page's name key; [kinds] = the widgets it tries, in order, each at its size (else its others). */
    enum class Template(val key: String, val title: String, val kinds: List<Pair<String, CellSize>>) {
        EMPTY(PageNames.OWN, PanelWords.T_EMPTY, emptyList()),
        STATS(PageNames.STATS, PanelWords.T_STATS, listOf("fps" to S4x1, "temps" to S4x2, "perf" to S4x1, "session" to S2x1)),
        BATTERY(PageNames.BATTERY, PanelWords.T_BATTERY, listOf("battery" to S4x1, "session" to S4x1, "perf" to S4x1, "storage" to S2x1)),
        MEDIA(PageNames.MEDIA, PanelWords.T_MEDIA, listOf("media" to S4x1, "sound" to S4x1, "levels" to S4x1)),
    }

    /** Widgets that show the same thing: one on the panel keeps the other out of a template. */
    val FAMILY: Map<String, Set<String>> = mapOf("levels" to setOf("brightness", "volume"), "brightness" to setOf("levels"),
        "volume" to setOf("levels"))

    /**
     * The template's widgets placed on a new page: each kind that is not on the panel (a copy counts), none of its [FAMILY]
     * on the panel or already placed here, at its size, else its other sizes largest first; at the first free place (the
     * pinned Details' rect is taken), never making room. One that fits nowhere is left out (Add offers it). Its options if
     * it came back from an older build with no room ([PanelLayout.away]).
     */
    fun cells(layout: PanelLayout, t: Template): List<PanelCell> {
        val blocked = PanelGridRules.blocked(layout)
        var page = PanelPage(t.key, emptyList())
        val placed = HashSet<String>()
        for ((kind, size) in t.kinds) {
            val spec = WidgetCatalog.ALL[kind] ?: continue
            if (PanelPagesRules.hasKind(layout, kind)) continue
            if (FAMILY[kind].orEmpty().any { PanelPagesRules.hasKind(layout, it) || it in placed }) continue
            val id = PanelIds.of(kind)
            val tries = listOf(size).filter { it in spec.sizes } + spec.sizes.filter { it != size }.sortedByDescending { it.w * it.h }
            for (s in tries) {
                val at = PanelGridRules.firstFree(page, s, blocked) ?: continue
                val next = PanelGridRules.add(page, PanelCell(id, at.first, at.second, s, layout.away[id].orEmpty()), blocked) ?: continue
                page = next
                placed += kind
                break
            }
        }
        return page.cells
    }

    /** 1.5.1 (panel polish round 3, item 7): the template's whole shape, as on a panel that has none of its widgets (the same
     *  pinned rect taken): what a dimmed row's map shows in grey (its map was empty). */
    fun shape(layout: PanelLayout, t: Template): List<PanelCell> = cells(layout.copy(pages = emptyList()), t)

    /** The sheet's line under a template: what it puts on the page (the widgets' names), or why nothing. */
    fun line(layout: PanelLayout, t: Template): String {
        if (t == Template.EMPTY) return PanelWords.T_EMPTY_LINE
        val c = cells(layout, t)
        if (c.isEmpty()) return PanelWords.NOTHING_NEW
        return c.mapNotNull { WidgetCatalog.ALL[it.kind]?.title }.joinToString(PanelWords.KEY_SEP)
    }

    /** A template that would put something on the page (Empty always). */
    fun offered(layout: PanelLayout, t: Template): Boolean = t == Template.EMPTY || cells(layout, t).isNotEmpty()
}

/** A page's own actions (Arrange's page row and its two sheets). Every function returns a new value. */
object PanelPageRules {
    /** A new page from [t] at the END; with it, its index. Null = four pages already. */
    fun newPage(layout: PanelLayout, t: PageTemplates.Template): Pair<PanelLayout, Int>? {
        if (!canAdd(layout)) return null
        val page = PanelPage(t.key, PageTemplates.cells(layout, t))
        return layout.copy(pages = layout.pages + page) to layout.pages.size
    }

    /** Page [from] one place over ([dir] -1 / +1), with its index now. Null = at that edge. The pinned Details, the cells
     *  and the options are unchanged (the pinned rect is taken on every page). */
    fun movePage(layout: PanelLayout, from: Int, dir: Int): Pair<PanelLayout, Int>? {
        val to = from + dir
        if (dir == 0 || from !in layout.pages.indices || to !in layout.pages.indices) return null
        val pages = layout.pages.toMutableList()
        pages[from] = layout.pages[to]; pages[to] = layout.pages[from]
        return layout.copy(pages = pages) to to
    }

    /** Review F6: how long after a Move or a Delete ([cutAt], uptime ms) the page that leaves is drawn as it was seen. */
    const val CUT_MS = 1000L

    /** Review F6: the page change's leaving page ([leaving]) is drawn as last seen, not read by its index, right after a
     *  Move or a Delete ([cutAt]; 0 = none yet): that index then holds another page. Any other change reads it live (a
     *  carried widget is not drawn twice). */
    fun leavesAsSeen(leaving: Boolean, now: Long, cutAt: Long): Boolean = leaving && cutAt > 0 && now - cutAt in 0..CUT_MS

    /** Page [i] gone, with the page in view then (the one before it, else the first). What was on it leaves the panel, its
     *  options too (as Remove): Add offers it again. Null = the last page (the panel keeps one). */
    fun deletePage(layout: PanelLayout, i: Int): Pair<PanelLayout, Int>? {
        if (layout.pages.size <= 1 || i !in layout.pages.indices) return null
        return layout.copy(pages = layout.pages.filterIndexed { k, _ -> k != i }) to (i - 1).coerceAtLeast(0)
    }

    /** Page [i] named [key]: a name key ([PageNames.KEYS]) or a typed name's stored form ([PageNameCodec.encode]); anything
     *  else changes nothing. */
    fun rename(layout: PanelLayout, i: Int, key: String): PanelLayout {
        val p = layout.pages.getOrNull(i) ?: return layout
        val ok = key in PageNames.KEYS || (PageNameCodec.isTyped(key) && PageNameCodec.decode(key)?.let { PageNameCodec.encode(it) } == key)
        if (!ok || p.name == key) return layout
        return PanelGridRules.withPage(layout, i, p.copy(name = key))
    }

    /** "Automatic name": shortcuts only = Shortcuts; a widget and no other page named Widgets = Widgets; nothing on it = a
     *  page of your own ("Page N", still kept: it was asked for or named); else "Page N". */
    fun automaticKey(layout: PanelLayout, i: Int): String {
        val p = layout.pages.getOrNull(i) ?: return PageNames.PAGE
        return when {
            p.cells.isEmpty() -> PageNames.OWN
            p.cells.all { it.isShortcut } -> PageNames.SHORTCUTS
            layout.pages.withIndex().none { (k, o) -> k != i && o.name == PageNames.WIDGETS } -> PageNames.WIDGETS
            else -> PageNames.PAGE
        }
    }

    /** Where the focus goes on page [i] after it is made or shown by its sheet: its first cell in reading order, else its
     *  first free spot, else the page row. */
    fun firstFocus(layout: PanelLayout, i: Int): String {
        val p = layout.pages.getOrNull(i) ?: return FOCUS_HEADER
        PanelGridRules.readingOrder(p.cells).firstOrNull()?.let { return it.id }
        return PanelGridRules.firstFree(p, CellSize.S1x1, PanelGridRules.blocked(layout))?.let { Spot(it.first, it.second).key } ?: FOCUS_HEADER
    }

    /** Fewer than [PanelGridRules.MAX_PAGES]. */
    fun canAdd(layout: PanelLayout): Boolean = layout.pages.size < PanelGridRules.MAX_PAGES
}

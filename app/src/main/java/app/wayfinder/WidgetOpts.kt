package app.wayfinder

/*
 * 1.5.1 (panel v2, options): every widget instance's own options, in ONE flexible place: the
 * thor_panel key `widget_opts` ([PanelPages.KEY_WIDGET_OPTS]), a JSON text beside `pages`:
 *
 *   {"v":1,"pages":"v1;widgets=w.details@0041,w.temps~2@0121","w":{"w.temps~2":{"style":"ring","title":"GPU"}},"x":...}
 *
 * - `v`: informational. Every reader treats any v the same way and keeps what it does not understand. A build that must
 *   change a meaning uses a NEW key name, never a new `v`.
 * - `pages`: the exact `pages` text written in the same edit. A different `pages` on load = an older build rewrote it (1.5
 *   drops copies and newer kinds): [PanelMigration.restoreHidden] puts those back.
 * - `w`: instance id ([PanelIds]) to options; keys and values are strings (booleans "1" / "0", enums lowercase ids, lists
 *   comma-joined ids, `title` the user's own text). An absent key = its default = today's behaviour; the writer leaves out
 *   a known option at its default and an empty map.
 * - Any other member: kept as its raw JSON text and written back unchanged (a newer build's).
 *
 * FROZEN for every build from the first one that ships this key: inside `w`, an entry is an object of string values, keys
 * of [KEY]'s grammar, at most [MAX_KEYS] keys, values at most [MAX_VALUE] ([MAX_TITLE] for `title`), ids of [validInstance].
 * Anything else inside `w` (a non-string value, a key or value out of the limits, an entry that is not an object, a `w` that
 * is not an object) is dropped by every reader and so LOST at its next save: a newer build that needs more (numbers,
 * lists, longer text) puts it in a NEW top-level member, which every reader keeps raw. Only an unknown option key within
 * the grammar, an unknown widget kind's entry and unknown top-level members survive an older build.
 *
 * Reading never fails: not JSON = no options; a bad entry (a key or a value out of the limits) is dropped on its own. The
 * writer is deterministic (fixed member order, ids and keys sorted) so backups and tests are stable. Pure: no Android, no
 * org.json (its member order is a HashMap's).
 *
 * Legacy-backed options ([LEGACY]): 1.5 reads Details' readouts (`details_items`), look (`details_look`, `card_sizes`) and
 * pin (`*=` in `pages`). For the FIRST Details those keys stay the only truth: the writer never derives them into `w`, a
 * reader ignores such entries there (and keeps them). A copy keeps its own in `w`. The 10-minute history stays the global
 * `history` switch and the level cards' `levels_open_*` stay a fold state: neither is a widget option.
 */

/** The options file as read: [pages] = its copy of `pages` (null = none), [w] = sanitized entries, [extra] = unknown members
 *  (raw JSON text). */
data class WidgetOptsFile(val pages: String? = null, val w: Map<String, Map<String, String>> = emptyMap(),
                          val extra: Map<String, String> = emptyMap())

object WidgetOptsCodec {
    const val VERSION = 1
    const val MAX_INSTANCES = 64
    const val MAX_KEYS = 16
    const val MAX_VALUE = 120
    const val MAX_TITLE = 40
    const val TITLE = "title"
    const val TITLE_ON = "title_on"
    const val STYLE = "style"
    /** The Style row's values (Auto = today's look). */
    val STYLES: List<String> = listOf("auto", "number", "ring", "bar", "graph")

    private val KEY = Regex("[a-z][a-z0-9_]{0,23}")
    private const val MAX_ID = 128
    private const val MAX_DEPTH = 32

    /** Every widget's shared options at their default (absent = this). */
    val SHARED_DEFAULTS: Map<String, String> = mapOf(STYLE to "auto", TITLE_ON to "1")
    /** A kind's own options at their default; each phase adds its rows here (C to F). */
    val DEFAULTS: Map<String, Map<String, String>> = emptyMap()
    /** Options the first instance of a kind keeps in 1.5's own keys, never in `w`. */
    val LEGACY: Map<String, Set<String>> = mapOf("details" to setOf("items", "look", "pin"))

    fun defaultOf(kind: String, key: String): String? = DEFAULTS[kind]?.get(key) ?: SHARED_DEFAULTS[key]

    // ── the limits ──────────────────────────────────────────────────────────

    /** An instance id an entry may have: a widget id of the grammar (any kind), or a shortcut id. */
    fun validInstance(id: String): Boolean = id.length <= MAX_ID && (PanelIds.validWidget(id) ||
        (id.startsWith(PanelCell.SHORTCUT) && id.length > 2 && id.none { it.isISOControl() }))

    /** One option as it may be kept: null = dropped (the key out of the grammar, the value too long). Control characters
     *  are stripped from the value. */
    fun cleanValue(key: String, value: String): String? {
        if (!KEY.matches(key)) return null
        val v = value.filterNot { it.isISOControl() }
        return v.takeIf { it.length <= (if (key == TITLE) MAX_TITLE else MAX_VALUE) }
    }

    /** One instance's options within the limits, sorted, at most [MAX_KEYS] (the first ones by key). */
    fun clean(opts: Map<String, String>): Map<String, String> {
        val out = java.util.TreeMap<String, String>()
        for ((k, v) in opts.entries.sortedBy { it.key }) {
            if (out.size >= MAX_KEYS) break
            cleanValue(k, v)?.let { out[k] = it }
        }
        return out
    }

    /** What the writer keeps of an instance's options: within the limits, a known option at its default left out. */
    fun stored(id: String, opts: Map<String, String>): Map<String, String> {
        val kind = if (id.startsWith(PanelCell.WIDGET)) PanelIds.kind(id) else ""
        return clean(opts).filter { (k, v) -> defaultOf(kind, k) != v }
    }

    /** The options a widget is drawn with: the first instance's legacy-backed keys are not read from `w` (1.5's keys are). */
    fun effective(cell: PanelCell): Map<String, String> {
        if (cell.isShortcut || cell.copyNo > 1) return cell.opts
        val legacy = LEGACY[cell.kind] ?: return cell.opts
        return cell.opts.filterKeys { it !in legacy }
    }

    // ── reading ─────────────────────────────────────────────────────────────

    /** [s] read; never throws: null, not JSON or not an object = no options. */
    fun parse(s: String?): WidgetOptsFile {
        if (s.isNullOrBlank()) return WidgetOptsFile()
        return try { JsonReader(s).top() } catch (e: IllegalArgumentException) { WidgetOptsFile() }
    }

    /** [layout] with each cell's options from [file] (by id) and the entries of instances not placed in
     *  [PanelLayout.away]; [file]'s unknown members in [PanelLayout.extra]. */
    fun attach(layout: PanelLayout, file: WidgetOptsFile): PanelLayout {
        if (file.w.isEmpty() && file.extra.isEmpty()) return layout
        fun on(c: PanelCell) = file.w[c.id]?.let { c.copy(opts = it) } ?: c
        val l = layout.copy(pages = layout.pages.map { p -> PanelPage(p.name, p.cells.map(::on)) }, pinned = layout.pinned?.let(::on))
        val placed = l.all().map { it.id }.toSet()
        return l.copy(away = layout.away + file.w.filterKeys { it !in placed }, extra = file.extra)
    }

    // ── writing ─────────────────────────────────────────────────────────────

    /** The file for [layout] saved with `pages` = [pagesText]: placed instances' options (empty left out), then the away
     *  ones (kept even empty: they say the instance exists), at most [MAX_INSTANCES] (placed first); the unknown members. */
    fun format(pagesText: String, layout: PanelLayout): String {
        val w = java.util.TreeMap<String, Map<String, String>>()
        for (c in layout.all()) {
            if (w.size >= MAX_INSTANCES) break
            if (!validInstance(c.id)) continue
            stored(c.id, c.opts).takeIf { it.isNotEmpty() }?.let { w[c.id] = it }
        }
        for ((id, o) in layout.away.entries.sortedBy { it.key }) {
            if (w.size >= MAX_INSTANCES) break
            if (id in w || !validInstance(id) || layout.find(id) != null) continue
            w[id] = stored(id, o)
        }
        return formatFile(pagesText, w, layout.extra)
    }

    /** The text of a file: `v`, `pages`, `w` (ids and keys sorted), then [extra] (sorted by name, raw). */
    fun formatFile(pagesText: String?, w: Map<String, Map<String, String>>, extra: Map<String, String>): String = buildString {
        // the member names through [quote] (a JSON wire text, never shown)
        append('{').append(quote("v")).append(':').append(VERSION)
        if (pagesText != null) append(',').append(quote("pages")).append(':').append(quote(pagesText))
        append(',').append(quote("w")).append(":{")
        w.entries.sortedBy { it.key }.forEachIndexed { i, (id, o) ->
            if (i > 0) append(',')
            append(quote(id)).append(":{")
            o.entries.sortedBy { it.key }.forEachIndexed { j, (k, v) ->
                if (j > 0) append(',')
                append(quote(k)).append(':').append(quote(v))
            }
            append('}')
        }
        append('}')
        for ((k, raw) in extra.entries.sortedBy { it.key }) {
            if (k in KNOWN) continue
            append(',').append(quote(k)).append(':').append(raw)
        }
        append('}')
    }

    private val KNOWN = setOf("v", "pages", "w")

    /** [s] as a JSON string. */
    fun quote(s: String): String = buildString {
        append('"')
        for (ch in s) when {
            ch == '"' -> append("\\\"")
            ch == '\\' -> append("\\\\")
            ch == '\n' -> append("\\n")
            ch == '\r' -> append("\\r")
            ch == '\t' -> append("\\t")
            ch < ' ' || ch == ' ' || ch == ' ' -> append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", ch.code))
            else -> append(ch)
        }
        append('"')
    }

    /** A small strict JSON reader: the top object's members, a member's raw text kept for the ones this build doesn't know. */
    private class JsonReader(val s: String) {
        var i = 0

        fun fail(): Nothing = throw IllegalArgumentException("not JSON at $i")
        fun ws() { while (i < s.length && s[i].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) i++ }
        fun expect(c: Char) { ws(); if (i >= s.length || s[i] != c) fail(); i++ }
        fun peek(): Char { ws(); if (i >= s.length) fail(); return s[i] }

        fun top(): WidgetOptsFile {
            var pages: String? = null
            var w: Map<String, Map<String, String>> = emptyMap()
            val extra = LinkedHashMap<String, String>()
            val seen = HashSet<String>()
            members(0) { k ->
                val first = seen.add(k)
                when (k) {
                    "pages" -> { val raw = value(1); if (first) pages = stringOf(raw) }
                    "w" -> { val start = i; ws(); if (peek() == '{') { val m = instances(); if (first) w = m } else { i = start; value(1) } }
                    "v" -> value(1)
                    else -> { val raw = value(1); if (first) extra[k] = raw }
                }
            }
            ws(); if (i != s.length) fail()
            return WidgetOptsFile(pages, w, extra)
        }

        /** The members of an object at [depth]: [each] reads the value after the key. */
        fun members(depth: Int, each: (String) -> Unit) {
            if (depth > MAX_DEPTH) fail()
            expect('{')
            if (peek() == '}') { i++; return }
            while (true) {
                ws(); if (peek() != '"') fail()
                val k = string()
                expect(':')
                each(k)
                when (peek()) { ',' -> i++; '}' -> { i++; return }; else -> fail() }
            }
        }

        fun instances(): Map<String, Map<String, String>> {
            val out = java.util.TreeMap<String, Map<String, String>>()
            members(1) { id ->
                ws()
                if (peek() != '{' || id in out || !validInstance(id)) { value(2); return@members }
                val o = LinkedHashMap<String, String>()
                members(2) { k ->
                    ws()
                    if (peek() == '"') { val v = string(); if (k !in o) o[k] = v } else value(3)
                }
                out[id] = clean(o)
            }
            return if (out.size <= MAX_INSTANCES) out else out.entries.take(MAX_INSTANCES).associate { it.key to it.value }
        }

        /** Any value, checked, as its raw text. */
        fun value(depth: Int): String {
            if (depth > MAX_DEPTH) fail()
            ws()
            val start = i
            when (peek()) {
                '{' -> members(depth) { value(depth + 1) }
                '[' -> {
                    i++
                    if (peek() == ']') i++ else while (true) {
                        value(depth + 1)
                        when (peek()) { ',' -> i++; ']' -> { i++; break }; else -> fail() }
                    }
                }
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                else -> number()
            }
            return s.substring(start, i)
        }

        fun literal(word: String) { if (!s.startsWith(word, i)) fail(); i += word.length }

        fun number() {
            val m = NUMBER.find(s, i)?.takeIf { it.range.first == i && it.value.isNotEmpty() } ?: fail()
            i += m.value.length
        }

        fun string(): String {
            if (s[i] != '"') fail()
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail()
                val c = s[i++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> {
                        if (i >= s.length) fail()
                        when (s[i++]) {
                            '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000c'); 'n' -> b.append('\n')
                            'r' -> b.append('\r'); 't' -> b.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail()
                                b.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail()); i += 4
                            }
                            else -> fail()
                        }
                    }
                    c < ' ' -> fail()
                    else -> b.append(c)
                }
            }
        }

        /** A raw JSON string value's text, read back. */
        fun stringOf(raw: String): String? = if (raw.startsWith("\"")) JsonReader(raw).string() else null

        companion object { val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?") }
    }
}

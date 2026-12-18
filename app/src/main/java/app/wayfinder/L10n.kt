package app.wayfinder

/*
 * 1.5-beta3 step K (F28, GitHub D#128): the app in other languages. Pure Kotlin (L10nTest).
 *
 * The English texts stay where they are in the code: a text is translated when it is SHOWN, at the few places every text
 * passes through (ui.Text / ui.Icon, ui.GlyphText, ui.measureMarked, Overlays' cues, the notifications), keyed by the English
 * itself. The translations are gettext PO files (assets/lang/<tag>.po, the English is the msgid), made from the template
 * wayfinder.pot (made from the code by a build script). English (no catalogue) returns its input: nothing changes for anyone
 * until a language is picked (AppLanguage), and a text no entry matches stays English, never broken.
 *
 * - An entry may be a pattern: "Saved to {1}", "{1} apps on the top screen". It matches the finished English text, the
 *   values it captures are looked up too, and the translation puts them back where it wants them ({1}, {2}: numbered, so
 *   a translation can change the word order). A translation can choose a form by a number: {1, plural, one{# app} other{# apps}}
 *   (the language's rules: [PluralRules], from CLDR's plural rules).
 * - A list made with " · " (or a path made with " › ") that matches no entry is translated piece by piece (a list, not a
 *   sentence).
 * - Button names and "Wayfinder" are never translated ([L10n.KEPT]); a translation must keep them ([PoCheck]).
 * - Bad entries are dropped before use ([PoCheck]: placeholders, links, control and bidi characters, scripts): a bad file
 *   can't break the app, it shows English where it is wrong.
 */

/** One entry of a PO file: [id] the English (msgid), [strs] its translation (msgstr, or msgstr[n] with [idPlural]). */
class PoEntry(
    val id: String, val strs: List<String>, val ctxt: String? = null, val idPlural: String? = null,
    val fuzzy: Boolean = false, val refs: List<String> = emptyList(), val notes: List<String> = emptyList(),
) {
    val str: String get() = strs.firstOrNull().orEmpty()
    /** Has a translation to use: not fuzzy (a changed English the translator hasn't seen), every form filled. */
    val translated: Boolean get() = !fuzzy && strs.isNotEmpty() && strs.all { it.isNotEmpty() }
}

/** The gettext PO format, our own reader and writer: msgctxt, msgid, msgid_plural, msgstr, msgstr[n], comments, UTF-8. */
object Po {
    class Problem(val line: Int, val why: String)
    class File(val entries: List<PoEntry>, val header: Map<String, String>, val problems: List<Problem>)

    private class Builder {
        var ctxt: StringBuilder? = null; var id: StringBuilder? = null; var pl: StringBuilder? = null
        val strs = java.util.TreeMap<Int, StringBuilder>()
        var fuzzy = false; val refs = ArrayList<String>(); val notes = ArrayList<String>()
        val started get() = ctxt != null || id != null || strs.isNotEmpty()
    }

    fun parse(text: String): File {
        val entries = ArrayList<PoEntry>(); val problems = ArrayList<Problem>()
        var b = Builder()
        var field: StringBuilder? = null
        fun flush(line: Int) {
            if (b.started) {
                val id = b.id
                if (id == null) problems += Problem(line, "an entry without msgid")
                else if (b.strs.isEmpty()) problems += Problem(line, "an entry without msgstr")
                else {
                    val n = b.strs.lastKey() + 1
                    entries += PoEntry(id.toString(), (0 until n).map { b.strs[it]?.toString().orEmpty() }, b.ctxt?.toString(),
                        b.pl?.toString(), b.fuzzy, b.refs.toList(), b.notes.toList())
                }
            }
            b = Builder(); field = null
        }
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").split('\n')
        for ((i, raw) in lines.withIndex()) {
            val no = i + 1
            val line = raw.trim()
            when {
                line.isEmpty() -> { if (b.strs.isNotEmpty()) flush(no); field = null }
                line.startsWith("#~") || line.startsWith("#|") -> {}            // obsolete / previous: not used
                line.startsWith("#") -> {
                    if (b.strs.isNotEmpty()) flush(no)
                    when {
                        line.startsWith("#,") -> if (line.substring(2).split(',').any { it.trim() == "fuzzy" }) b.fuzzy = true
                        line.startsWith("#:") -> b.refs += line.substring(2).trim()
                        line.startsWith("#.") -> b.notes += line.substring(2).trim()
                        else -> {}                                               // a translator's comment
                    }
                    field = null
                }
                line.startsWith("\"") -> {
                    val f = field
                    if (f == null) problems += Problem(no, "a string outside an entry") else unquote(line, no, problems)?.let { f.append(it) }
                }
                else -> {
                    val sp = line.indexOf(' ').let { if (it < 0) line.length else it }
                    val key = line.substring(0, sp); val rest = line.substring(sp).trim()
                    val value = unquote(rest, no, problems) ?: ""
                    when {
                        key == "msgctxt" -> { if (b.strs.isNotEmpty() || b.id != null) flush(no); b.ctxt = StringBuilder(value); field = b.ctxt }
                        key == "msgid" -> { if (b.strs.isNotEmpty() || b.id != null) flush(no); b.id = StringBuilder(value); field = b.id }
                        key == "msgid_plural" -> { b.pl = StringBuilder(value); field = b.pl }
                        key == "msgstr" -> { val s = StringBuilder(value); b.strs[0] = s; field = s }
                        key.startsWith("msgstr[") && key.endsWith("]") -> {
                            val n = key.substring(7, key.length - 1).toIntOrNull()
                            if (n == null || n !in 0..5) { problems += Problem(no, "a bad plural index: $key"); field = null }
                            else { val s = StringBuilder(value); b.strs[n] = s; field = s }
                        }
                        else -> { problems += Problem(no, "unknown keyword: $key"); field = null }
                    }
                }
            }
        }
        flush(lines.size)
        val head = entries.firstOrNull { it.id.isEmpty() && it.ctxt == null }
        val header = head?.str?.split('\n')?.mapNotNull { l ->
            val c = l.indexOf(':'); if (c <= 0) null else l.substring(0, c).trim() to l.substring(c + 1).trim()
        }?.toMap() ?: emptyMap()
        return File(entries.filter { it !== head }, header, problems)
    }

    /** A quoted PO string's text; null (and a problem) when it isn't one. */
    private fun unquote(s: String, line: Int, problems: MutableList<Problem>): String? {
        if (s.length < 2 || !s.startsWith("\"") || !s.endsWith("\"")) { problems += Problem(line, "not a quoted string"); return null }
        val out = StringBuilder(); var i = 1
        while (i < s.length - 1) {
            val c = s[i]
            if (c == '\\') {
                when (val e = s.getOrNull(i + 1)) {
                    'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r')
                    '"' -> out.append('"'); '\\' -> out.append('\\')
                    else -> { problems += Problem(line, "an unknown escape: \\$e"); return null }
                }
                i += 2; continue
            }
            if (c == '"') { problems += Problem(line, "a quote inside a string"); return null }
            out.append(c); i++
        }
        return out.toString()
    }

    /** [s] as a PO string, quoted. */
    fun quote(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t")
        .replace("\r", "\\r") + "\""

    /** A PO / POT file: [header] lines first (as msgstr ""), then each entry with its notes and references. */
    fun write(header: List<Pair<String, String>>, entries: List<PoEntry>): String {
        val sb = StringBuilder()
        sb.append("msgid ").append(quote("")).append("\nmsgstr ").append(quote("")).append('\n')
        for ((k, v) in header) sb.append(quote("$k: $v\n")).append('\n')
        for (e in entries) {
            sb.append('\n')
            for (n in e.notes) sb.append("#. ").append(n).append('\n')
            for (r in e.refs) sb.append("#: ").append(r).append('\n')
            if (e.fuzzy) sb.append("#, fuzzy\n")
            e.ctxt?.let { sb.append("msgctxt ").append(quote(it)).append('\n') }
            sb.append("msgid ").append(quote(e.id)).append('\n')
            if (e.idPlural != null) {
                sb.append("msgid_plural ").append(quote(e.idPlural)).append('\n')
                val n = maxOf(e.strs.size, 2)
                for (k in 0 until n) sb.append("msgstr[").append(k).append("] ").append(quote(e.strs.getOrNull(k).orEmpty())).append('\n')
            } else sb.append("msgstr ").append(quote(e.str)).append('\n')
        }
        return sb.toString()
    }
}

/**
 * CLDR's plural categories for the languages a translation may come in (the rules of CLDR's plurals.xml, Unicode License
 * v3: assets/THIRD_PARTY_NOTICES.txt), for whole numbers, written by us. Chinese and Japanese have one form ("other").
 */
object PluralRules {
    /** [lang]'s categories in CLDR's order (zero, one, two, few, many, other): a PO's msgstr[n] follow it. */
    fun forms(lang: String): List<String> = when (base(lang)) {
        "ja", "zh", "ko", "vi", "th", "id", "ms", "lo", "my", "km" -> listOf("other")
        "ru", "uk", "be", "pl" -> listOf("one", "few", "many", "other")
        "cs", "sk" -> listOf("one", "few", "many", "other")
        "fr", "es", "it", "pt", "ca" -> listOf("one", "many", "other")
        "ar" -> listOf("zero", "one", "two", "few", "many", "other")
        "he" -> listOf("one", "two", "other")
        "ro" -> listOf("one", "few", "other")
        "lt" -> listOf("one", "few", "many", "other")
        "lv" -> listOf("zero", "one", "other")
        else -> listOf("one", "other")
    }

    /** The category of the whole number [n] in [lang]. */
    fun category(lang: String, n: Long): String {
        val a = if (n < 0) -n else n
        val m10 = a % 10; val m100 = a % 100
        val million = a != 0L && a % 1_000_000 == 0L
        return when (base(lang)) {
            "ja", "zh", "ko", "vi", "th", "id", "ms", "lo", "my", "km" -> "other"
            "ru", "uk", "be" -> when {
                m10 == 1L && m100 != 11L -> "one"
                m10 in 2..4 && m100 !in 12..14 -> "few"
                else -> "many"
            }
            "pl" -> when {
                a == 1L -> "one"
                m10 in 2..4 && m100 !in 12..14 -> "few"
                else -> "many"
            }
            "cs", "sk" -> when (a) { 1L -> "one"; in 2..4 -> "few"; else -> "other" }
            "fr" -> when { a == 0L || a == 1L -> "one"; million -> "many"; else -> "other" }
            "pt" -> if (lang.replace('_', '-').equals("pt-PT", true)) when { a == 1L -> "one"; million -> "many"; else -> "other" }
                else when { a == 0L || a == 1L -> "one"; million -> "many"; else -> "other" }
            "es", "it", "ca" -> when { a == 1L -> "one"; million -> "many"; else -> "other" }
            "ar" -> when {
                a == 0L -> "zero"; a == 1L -> "one"; a == 2L -> "two"
                m100 in 3..10 -> "few"; m100 in 11..99 -> "many"; else -> "other"
            }
            "he" -> when (a) { 1L -> "one"; 2L -> "two"; else -> "other" }
            "ro" -> when { a == 1L -> "one"; a == 0L || m100 in 2..19 -> "few"; else -> "other" }
            "lt" -> when {
                m10 == 1L && m100 !in 11..19 -> "one"
                m10 in 2..9 && m100 !in 11..19 -> "few"
                else -> "other"
            }
            "lv" -> when { m10 == 0L || m100 in 11..19 -> "zero"; m10 == 1L && m100 != 11L -> "one"; else -> "other" }
            else -> if (a == 1L) "one" else "other"
        }
    }

    /** The msgstr[n] to use for [n] in [lang] ([forms]' position of its category). */
    fun index(lang: String, n: Long): Int = forms(lang).indexOf(category(lang, n)).coerceAtLeast(0)

    private fun base(lang: String) = lang.replace('_', '-').substringBefore('-').lowercase()
}

/** The checks every translation passes before it is used; a bad entry is dropped, never shown. */
object PoCheck {
    class Finding(val id: String, val what: String, val warning: Boolean = false) {
        override fun toString() = (if (warning) "warning: " else "error: ") + "$what: “${id.take(80)}”"
    }

    /** {1}, {2}: a pattern's values. */
    val PLACEHOLDER = Regex("\\{(\\d+)\\}")
    private val PLACEHOLDER_USE = Regex("\\{(\\d+)(?:\\s*,\\s*plural\\s*,|\\})")
    private val URL = Regex("(?i)\\b(?:https?://|www\\.)\\S+")
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+")
    private val PHONE = Regex("\\d[\\d ()-]{6,}\\d")
    private val MARKUP = Regex("<\\s*/?\\s*[A-Za-z][^>]*>")
    private val LATIN_WORD = Regex("[A-Za-z][A-Za-z0-9'+-]*")
    /** Names a translation keeps as they are, when the English has them. */
    val KEPT_IN_TEXT = listOf("Wayfinder", "AYN", "L1", "R1", "L2", "R2", "L3", "R3")
    /** 1.5-beta4 (D#128 F7): [KEPT_IN_TEXT] as whole words, compiled once (not per entry at every start). */
    private val KEPT_RX = KEPT_IN_TEXT.map { it to Regex("\\b${Regex.escape(it)}\\b") }
    /** 1.5-beta4 (D#128 P2): a help text's tokens (HelpText reads them AFTER the lookup, so a translation keeps each one). */
    val HELP_TOKEN = Regex("\\{(btn|hold|menu|key|keymenu|combo|path|place|n|s|min|h):([A-Za-z0-9_.:*-]+)\\}|\\{emergency\\}|\\{ifhome\\}")

    fun bidi(c: Char) = c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'
    fun control(c: Char) = (c < ' ' && c != '\n' && c != '\t') || c in '\u007F'..'\u009F'

    /** Every problem of [e] translated into [lang]; [known] = the template's msgids (null: not checked). */
    fun check(lang: String, e: PoEntry, known: Set<String>? = null): List<Finding> {
        val out = ArrayList<Finding>()
        val id = e.id
        if (known != null && id !in known) out += Finding(id, "not in the template (the English changed or went)", warning = true)
        if (L10n.isKept(id)) out += Finding(id, "a name that is never translated")
        // 1.5.1 (D#128): a lower-case word the app shows alone or in a list ("full", "low": [L10n.WORDS]) is a text
        if (isIdentifier(id) && id !in L10n.WORDS) out += Finding(id, "an identifier, not a text")
        for ((k, s) in e.strs.withIndex()) {
            val english = if (k == 0 || e.idPlural == null) id else e.idPlural
            out += checkText(lang, english, s)
        }
        return out
    }

    /** The checks of one translated text [s] against its [english]. */
    fun checkText(lang: String, english: String, s: String): List<Finding> {
        if (s.isEmpty()) return emptyList()
        val out = ArrayList<Finding>()
        val want = PLACEHOLDER.findAll(english).map { it.groupValues[1] }.toList()
        val have = PLACEHOLDER_USE.findAll(s).map { it.groupValues[1] }.toList()
        if (want.sorted() != have.sorted() || have.toSet().size != have.size)
            out += Finding(english, "the values {n} differ from the English (each once): ${want.sorted()} vs ${have.sorted()}")
        if (s.any { bidi(it) }) out += Finding(english, "a bidi override or isolate character")
        if (s.any { control(it) }) out += Finding(english, "a control character")
        if ('\n' in s && '\n' !in english) out += Finding(english, "a line break the English doesn't have")
        for ((rx, what) in listOf(URL to "a link", EMAIL to "an e-mail address", PHONE to "a phone number", MARKUP to "markup")) {
            val en = rx.findAll(english).map { it.value }.toSet()
            if (rx.findAll(s).any { it.value !in en }) out += Finding(english, "$what the English doesn't have")
        }
        for ((k, rx) in KEPT_RX) if (k in english && rx.containsMatchIn(english) && k !in s)
            out += Finding(english, "“$k” must stay as it is")
        if (Say.KEY_OPEN in english) {
            if (KEY_TOKEN.findAll(english).map { it.value }.toList().sorted() != KEY_TOKEN.findAll(s).map { it.value }.toList().sorted())
                out += Finding(english, "a button token changed")
        }
        // 1.5-beta4 (D#128 P2): a help text's tokens ({btn:HOME}, {combo:…}, {emergency}, {ifhome}) each kept once, none added
        if ('{' in english || '{' in s) {
            if (HELP_TOKEN.findAll(english).map { it.value }.toList().sorted() != HELP_TOKEN.findAll(s).map { it.value }.toList().sorted())
                out += Finding(english, "a help token changed (keep each {kind:…} as it is, once)")
        }
        val script = script(lang)
        if (script != null) {
            val englishWords = wordForms(english)
            val bare = PLACEHOLDER_USE.replace(s, " ")
            // 1.5-beta4 (D#128 P1): a character the English itself has (› ‹ ⏩ é) is allowed
            for (ch in bare) if (!script(ch) && !common(ch) && ch !in english) {
                out += Finding(english, "a character outside the language's script: '$ch' (U+%04X)".format(ch.code)); break
            }
            LATIN_WORD.findAll(bare).map { it.value }.firstOrNull { it.lowercase() !in englishWords && it != "plural" && it !in PLURAL_WORDS }
                ?.let { out += Finding(english, "a Latin word the English doesn't have: $it") }
        }
        if (width(s) > 1.5 * width(english) + 2) out += Finding(english, "much wider than the English (${width(s)} vs ${width(english)})", warning = true)
        return out
    }
    private val PLURAL_WORDS = setOf("zero", "one", "two", "few", "many", "other")
    private val KEY_TOKEN = Regex("${Say.KEY_OPEN}[A-Z0-9_]+${Say.KEY_CLOSE}")

    /**
     * 1.5-beta4 (D#128 P1): the Latin words a translation may keep from [english], lower case: each word, and its forms the
     * English grammar added that another language drops: without a possessive ("Thor's" → thor), without a plural s / es
     * ("DACs" → dac, "cookies" → cookie; not "ss", a stem of 3 letters or more), and each part of a hyphenated word
     * ("V-shape" → v, shape). A word the English doesn't have in any form still fails.
     */
    fun wordForms(english: String): Set<String> {
        val out = HashSet<String>()
        fun add(w: String) {
            if (w.isEmpty()) return
            out += w
            if (w.length >= 4 && w.endsWith("s") && !w.endsWith("ss")) out += w.dropLast(1)
            if (w.length >= 5 && w.endsWith("es") && !w.endsWith("ses")) out += w.dropLast(2)
        }
        for (m in LATIN_WORD.findAll(english)) {
            val w = m.value.lowercase()
            val bare = when {
                w.endsWith("'s") -> w.dropLast(2)
                w.endsWith("'") -> w.dropLast(1)
                else -> w
            }
            add(w); add(bare)
            if ('-' in bare) for (part in bare.split('-')) add(part)
        }
        return out
    }

    /** The characters a CJK translation may use besides the common ones; null = any (a Latin-script language). */
    private fun script(lang: String): ((Char) -> Boolean)? = when (lang.replace('_', '-').substringBefore('-').lowercase()) {
        "zh" -> { c -> han(c) || cjkPunct(c) }
        "ja" -> { c -> han(c) || cjkPunct(c) || c in '\u3040'..'\u30FF' || c in '\u31F0'..'\u31FF' || c in '\uFF66'..'\uFF9F' }
        else -> null
    }
    private fun han(c: Char) = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF' || Character.isSurrogate(c)
    private fun cjkPunct(c: Char) = c in '\u3000'..'\u303F' || c in '\uFF00'..'\uFF65' || c in '\u2010'..'\u2027' || c == '\u00B7'
    /** Digits, ASCII punctuation and letters (Latin words are checked apart), spaces, the arrows and marks the English uses. */
    private fun common(c: Char) = c.code < 0x7F || c == '\u00A0' || c in '\u2190'..'\u21FF' || c in '\u2022'..'\u2026' ||
        c == Say.KEY_OPEN || c == Say.KEY_CLOSE || c in '\u00B0'..'\u00BF' || c == '\u00D7' || c == '\u2212' || c in '\u2700'..'\u27BF' ||
        c in '\u25A0'..'\u25FF'

    /** Display width: a CJK character counts 2. */
    fun width(s: String): Int {
        var w = 0
        for (c in s) w += if (c.code >= 0x1100 && (han(c) || cjkPunct(c) || c in '\u3040'..'\u30FF' || c in '\uAC00'..'\uD7AF')) 2 else 1
        return w
    }

    /** Not a text (SourceScan.isIdentifier's rule): no space, lower case / digits / _ only, or a route or key shape. */
    fun isIdentifier(s: String): Boolean = ' ' !in s && (Regex("^[a-z0-9_]+$").matches(s) || s.any { it in ":./#@*<>" })

    /** Review of step K (privacy 4): a .po's X-Language-Name, shown on More › Language and kept untranslated app-wide, is
     *  usable: one short line, no bidi or control character, no link, e-mail, phone or markup, and not one of the app's own
     *  texts ([ids]: the file's msgids; such a name would keep that text English everywhere). Else the locale's own name. */
    fun nameOk(name: String, ids: Set<String>): Boolean = name.isNotBlank() && name.length <= 40 && name == name.trim() &&
        name.none { bidi(it) || control(it) || it.isWhitespace() && it != ' ' } && name !in ids &&
        listOf(URL, EMAIL, PHONE, MARKUP).none { it.containsMatchIn(name) }

    /** The entries of [entries] fit to use: translated, no error, and in the template when [known] is given (an entry whose
     *  English changed or went is reported and left out). */
    fun accepted(lang: String, entries: List<PoEntry>, known: Set<String>? = null): List<PoEntry> =
        entries.filter { e -> e.translated && (known == null || e.id in known) && check(lang, e, known).none { !it.warning } }
}

/** One pattern entry: "Saved to {1}" → its translation, matched against a finished English text. */
internal class PoPattern(val english: String, val translated: String) {
    /** The literal pieces around the values (one more than the values). */
    val pieces: List<String>
    /** The value numbers in the English's order. */
    val order: List<Int>
    val literal: Int
    val regex: Regex
    /** A whole word of a piece, to find the pattern by ([Catalogue]'s index); null = tried for every text. */
    val key: String?

    init {
        val p = ArrayList<String>(); val o = ArrayList<Int>(); var last = 0
        for (m in PoCheck.PLACEHOLDER.findAll(english)) { p += english.substring(last, m.range.first); o += m.groupValues[1].toInt(); last = m.range.last + 1 }
        p += english.substring(last)
        pieces = p; order = o; literal = p.sumOf { it.length }
        regex = Regex(p.joinToString("(.*?)") { if (it.isEmpty()) "" else Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL)
        key = p.withIndex().firstNotNullOfOrNull { (i, piece) ->
            WORD.findAll(piece).firstOrNull { w ->
                (i == 0 || w.range.first > 0) && (i == p.lastIndex || w.range.last < piece.length - 1)
            }?.value
        }
    }

    /** 1.5-beta4 (D#128 F5): a value and one word ("{1} seconds", "{1} left"): it never takes a list or a path as its value
     *  ("Controller › Where Game controls work" is not "{1} work"); such a text is translated piece by piece instead. */
    val short: Boolean = order.size == 1 && WORD.matches(pieces.joinToString("").trim())

    /** The values [text] holds by number, or null when it doesn't match. */
    fun match(text: String): Map<Int, String>? {
        // (the separator is looked for in the whole text: "Controller {1}" would take "› Where…" as its value)
        if (short && Catalogue.LIST_SEP.containsMatchIn(text) && !Catalogue.LIST_SEP.containsMatchIn(english)) return null
        val m = regex.matchEntire(text) ?: return null
        return order.withIndex().associate { (i, n) -> n to m.groupValues[i + 1] }
    }

    companion object { val WORD = Regex("[\\p{L}\\p{N}]+") }
}

/** A language's translations, ready to look up: exact texts, patterns (indexed by a word), a cache of finished texts. */
class Catalogue(val lang: String, entries: List<PoEntry>) {
    /** 1.5.1 (D#128): the language's own rules for capitals (Turkish "i" → "İ"). */
    val locale: java.util.Locale = java.util.Locale.forLanguageTag(lang)
    private val exact = HashMap<String, String>()
    private val inContext = HashMap<String, String>()
    private val plurals = HashMap<String, List<String>>()
    private val byWord = HashMap<String, MutableList<PoPattern>>()
    private val anyText = ArrayList<PoPattern>()
    /** How many translations it holds. */
    val count: Int
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = this.size > CACHE
    }
    /** How many texts the cache holds (only translated ones: tests). */
    internal val cached: Int get() = synchronized(cache) { cache.size }

    init {
        var n = 0
        for (e in entries) {
            if (!e.translated) continue
            n++
            when {
                e.ctxt != null -> inContext[e.ctxt + '\u0004' + e.id] = e.str
                e.idPlural != null -> plurals[e.id] = e.strs
                PoCheck.PLACEHOLDER.containsMatchIn(e.id) -> {
                    val p = PoPattern(e.id, e.str)
                    if (p.key != null) byWord.getOrPut(p.key) { ArrayList() } += p else anyText += p
                }
                else -> exact[e.id] = e.str
            }
        }
        count = n
        for (l in byWord.values) l.sortByDescending { it.literal }
        anyText.sortByDescending { it.literal }
    }

    fun translate(text: String): String {
        // 1.5-beta4 (D#128 P4): names joined ("Ctrl+C", "Home + Options") are never a word of their own
        if (text.isEmpty() || L10n.isKept(text) || L10n.isNameCombo(text)) return text
        exact[text]?.let { return it }
        synchronized(cache) { cache[text] }?.let { return it }
        val r = pattern(text, 0) ?: list(text) ?: recased(text, 0) ?: text
        // review of step K (privacy 1): only a text that found a translation is kept; any other text (one that isn't the
        // app's words) is never held here
        if (r != text) synchronized(cache) { cache[text] = r }
        return r
    }

    /** [text] in [context] (a msgctxt entry first); 1.5-beta4 (D#128 P4): [L10n.NAME] keeps a name as printed, any other text
     *  is looked up as usual. */
    fun inContext(context: String, text: String): String =
        if (context == L10n.NAME) (if (L10n.isName(text)) text else translate(text))
        else inContext[context + '\u0004' + text] ?: translate(text)

    /** [one] / [other] chosen by [n] (an entry with msgid_plural), or English's choice. */
    fun plural(n: Long, one: String, other: String): String {
        val forms = plurals[one] ?: return translate(if (n == 1L) one else other)
        return (forms.getOrNull(PluralRules.index(lang, n)) ?: forms.last()).replace("{1}", n.toString())
    }

    /** 1.5-beta4 (D#128 F8): a value that is a list or a path ("2 steps · repeats", "Controller › Battery") piece by piece. */
    private fun value(v: String, depth: Int): String =
        // 1.5-beta4 (D#128 P4): a name in a finished text ("Pressed Options", "Key Next") stays as printed
        if (L10n.isKept(v) || L10n.isName(v)) v
        else exact[v] ?: (if (depth < 2) pattern(v, depth + 1) ?: list(v, depth + 1) ?: recased(v, depth + 1) else null) ?: v

    /** [holding]: only a pattern whose English holds it (1.5.1, [spoken]: a sentence with commas, not a list's piece). */
    private fun pattern(text: String, depth: Int, holding: String? = null): String? {
        val words = PoPattern.WORD.findAll(text).map { it.value }.toSet()
        var best: PoPattern? = null; var vals: Map<Int, String>? = null
        fun consider(p: PoPattern) {
            if (holding != null && holding !in p.english) return
            if (best != null && best!!.literal >= p.literal) return
            p.match(text)?.let { best = p; vals = it }
        }
        for (w in words) byWord[w]?.forEach(::consider)
        anyText.forEach(::consider)
        val p = best ?: return null
        val raw = vals!!
        return Formats.format(p.translated, raw.mapValues { value(it.value, depth) }, raw, lang)
    }

    /** "speaker fix · linked volume": each piece on its own, when one of them has an entry. 1.5-beta4 (D#128 F8): a path
     *  ("Controller › Where Game controls work") too, wherever it shows; each separator stays where it was. */
    private fun list(text: String, depth: Int = 1): String? {
        val seps = LIST_SEP.findAll(text).map { it.value }.toList()
        if (seps.isEmpty()) return null
        val parts = LIST_SEP.split(text)
        var changed = false
        val out = StringBuilder()
        for ((i, piece) in parts.withIndex()) {
            // 1.5-beta4 (D#128 P4): a name as a piece ("Ctrl › Next": keys typed in order) stays as printed
            if (L10n.isName(piece)) { out.append(piece); seps.getOrNull(i)?.let { out.append(it) }; continue }
            val own = exact[piece] ?: pattern(piece, depth)
            // 1.5-beta4 (D#128 P3): a piece the code adds with its separator (" · repeats", " · off": a lower-case word alone
            // is no entry) is found with it; its translation then holds the separator
            val withSep = if (own == null && i > 0) (seps[i - 1] + piece).let { exact[it] ?: pattern(it, depth) } else null
            // 1.5.1 (D#128): else the piece by its other first letter ("plain" → "Plain", [recased]); a last piece cut short
            // ("help…", NavPaths.moreValue) without its "…", the "…" put back
            val other = if (own == null && withSep == null) recased(piece, depth) ?: (if (i == parts.lastIndex && piece.length > 1 && piece.endsWith("…"))
                piece.dropLast(1).let { p -> exact[p] ?: pattern(p, depth) ?: recased(p, depth) }?.let { "$it…" } else null) else null
            if (withSep != null) { out.setLength(out.length - seps[i - 1].length); out.append(withSep); changed = true }
            else { val got = own ?: other; out.append(got ?: piece); if (got != null) changed = true }
            seps.getOrNull(i)?.let { out.append(it) }
        }
        return if (changed) out.toString() else null
    }

    /**
     * 1.5.1 (D#128): [text] found by its first letter in the other case, when nothing else matched. A text the code
     * capitalised after building it ("Hold Home + Back for 3 seconds" → "hold {1} for {2}") gets its translation with a
     * capital (the language's own: [locale]); a label the code put in lower case ("top" in "Opens on the top screen", a
     * list's "plain") gets the capitalised entry's translation AS WRITTEN: a translation is never lowered (a German noun
     * keeps its capital). A word whose capitalised entry means something else has its own lower-case entry ([L10n.WORDS]),
     * found first. Only texts that start with a Latin letter (the English), never a kept name.
     */
    private fun recased(text: String, depth: Int): String? {
        val c = text.firstOrNull() ?: return null
        if (c !in 'a'..'z' && c !in 'A'..'Z' || text.length > RECASE_MAX) return null
        val up = c in 'A'..'Z'
        val other = (if (up) c.lowercaseChar() else c.uppercaseChar()) + text.substring(1)
        if (L10n.isKept(other) || L10n.isName(other)) return null
        val found = exact[other] ?: pattern(other, depth) ?: (if (depth < 2) list(other, depth + 1) else null) ?: return null
        return if (up) found.replaceFirstChar { it.titlecase(locale) } else found
    }

    /**
     * 1.5.1 (D#128): what TalkBack says, made of pieces joined by ", " ("The Thor, player 1, battery full, charging"):
     * an entry for the whole text first (exact, or a pattern that has the separator in its own English: "Temperatures: CPU
     * {1}, GPU {2}, {3}"), else each piece on its own ([translate]), joined as they were. A pattern without the separator
     * never takes the whole text: "battery {1}" would take "full, charging" as its value.
     */
    fun spoken(text: String, sep: String = ", "): String {
        if (sep !in text) return translate(text)
        exact[text]?.let { return it }
        if (L10n.isKept(text)) return text
        pattern(text, 0, holding = sep)?.let { return it }
        return text.split(sep).joinToString(sep) { translate(it) }
    }

    companion object {
        /** What joins a list's pieces (" · ") or a path's steps (" › "); 1.5.1 (D#128): also after a no-break space
         *  (an app's summary, AppProfilesScreen: its "·" never starts a line). */
        val LIST_SEP = Regex("[ \u00A0][·›] ")
        /** 1.5.1 (D#128): longer texts are never looked up by their other first letter (a user's text, a log). */
        const val RECASE_MAX = 200
        const val CACHE = 1024
        /** [po]'s translations into [lang], the bad entries dropped ([PoCheck]). */
        fun of(lang: String, po: String, known: Set<String>? = null): Catalogue = Catalogue(lang, PoCheck.accepted(lang, Po.parse(po).entries, known))
    }
}

/** A translation's values put back: {1}, and {1, plural, one{# app} other{# apps}} (# = the number). */
internal object Formats {
    fun format(s: String, values: Map<Int, String>, raw: Map<Int, String>, lang: String): String {
        if ('{' !in s) return s
        val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '{') { out.append(c); i++; continue }
            val end = close(s, i)
            if (end < 0) { out.append(s, i, s.length); break }
            out.append(part(s.substring(i + 1, end), values, raw, lang) ?: s.substring(i, end + 1))
            i = end + 1
        }
        return out.toString()
    }

    /** Where the brace opened at [open] closes (nested braces counted); -1 = never. */
    private fun close(s: String, open: Int): Int {
        var d = 0
        for (j in open until s.length) { if (s[j] == '{') d++ else if (s[j] == '}') { d--; if (d == 0) return j } }
        return -1
    }

    private fun part(inner: String, values: Map<Int, String>, raw: Map<Int, String>, lang: String): String? {
        inner.trim().toIntOrNull()?.let { return values[it] }
        val m = Regex("^\\s*(\\d+)\\s*,\\s*plural\\s*,(.*)$", RegexOption.DOT_MATCHES_ALL).find(inner) ?: return null
        val n = m.groupValues[1].toInt()
        val number = raw[n]?.trim()?.replace(",", "")?.toLongOrNull()
        val branches = HashMap<String, String>()
        val body = m.groupValues[2]; var i = 0
        while (i < body.length) {
            while (i < body.length && body[i].isWhitespace()) i++
            val nameStart = i
            while (i < body.length && body[i] != '{' && !body[i].isWhitespace()) i++
            val name = body.substring(nameStart, i)
            while (i < body.length && body[i].isWhitespace()) i++
            if (i >= body.length || body[i] != '{') break
            val end = close(body, i)
            if (end < 0) break
            branches[name] = body.substring(i + 1, end)
            i = end + 1
        }
        val pick = number?.let { branches["=$it"] ?: branches[PluralRules.category(lang, it)] } ?: branches["other"] ?: return null
        return format(pick.replace("#", raw[n]?.trim().orEmpty()), values, raw, lang)
    }
}

/** The language Wayfinder's texts are shown in: English (no catalogue) until a language is picked (AppLanguage). */
object L10n {
    const val ENGLISH = "en"
    /** English's own name in the language list (never translated: each language is listed in its own name). */
    const val ENGLISH_NAME = "English"
    @Volatile private var cat: Catalogue? = null
    /** Called after the language changed (ui.LangState: every text redraws). */
    @Volatile var onChange: (() -> Unit)? = null

    /** Never translated: the buttons' printed names and "Wayfinder"; plus each language's own name. */
    val KEPT: Set<String> = setOf("A", "B", "X", "Y", "L1", "R1", "L2", "R2", "L3", "R3", "Home", "Back", "AYN", "Start", "Select",
        "Wayfinder", ENGLISH_NAME)
    @Volatile private var keptNames: Set<String> = emptySet()
    fun isKept(s: String) = s in KEPT || s in keptNames
    /** The languages' own names ("English", "简体中文"): shown as they are, whatever the language. */
    fun keepNames(names: Collection<String>) { keptNames = names.toSet() }

    /**
     * 1.5-beta4 (D#128 P4, H6 a): other controllers' button names and keyboard key names as printed ("Options",
     * "Square", "Next", "Delete", "Esc"), like [KEPT]'s A, B and Home: never translated where they are drawn as names (a
     * badge, a key cap, a key in a button's mapping: the [NAME] sense, ui.NameText) nor inside a finished text (a pattern's
     * value, a list's piece, names joined by "+" or " › "). The same word drawn alone anywhere else is the ordinary word
     * ("Delete" a button, "Square" a panel size): its entry translates it, no context needed. NamesTest: every name the code
     * makes is here, in [KEPT] or one character.
     */
    val NAMES: Set<String> = setOf(
        // other controllers' buttons (Vocab.name, the badges, PlayStation's marks read aloud)
        "PS", "Xbox", "Capture", "Options", "Create", "Share", "View", "Menu", "Mute", "Cross", "Circle", "Square", "Triangle",
        "SL", "SR", "LB", "RB", "LT", "RT", "ZL", "ZR", "LS", "RS", "L", "R", "−", "+",
        // keyboard keys (RemapTarget's names, the key picker's caps, the deck's PC keys and numpad)
        "Esc", "Enter", "Space", "Tab", "Backspace", "⌫ Bksp", "⌫", "Delete", "Del", "Ins", "End", "PgUp", "PgDn", "Ctrl", "Shift",
        "Alt", "Win", "Caps", "PrtSc", "ScrLk", "Pause", "NumLk", "Num", "Num /", "Num *", "Num −", "Num +", "Num .", "Num Enter",
        "Vol −", "Vol +", "Prev", "Play", "Next", "Stop", "Web ◀", "Web ▶",
    ) + (1..12).map { "F$it" } + (0..9).map { "Num $it" }
    /** The sense a drawing path gives a name ([t] with a context, ui.NameText): a name in [NAMES] stays as printed, any other
     *  text is looked up as usual. Not a translator's context (no msgctxt entry: never in [CONTEXTS]). */
    const val NAME = "name"
    private val NAME_JOIN = Regex(" ?\\+ ?| › ")
    /** [s] is a name as printed ([NAMES]) or names joined ([isNameCombo]). */
    fun isName(s: String): Boolean = s in NAMES || isNameCombo(s)
    /** Names joined by "+" or " › " ("Ctrl+C", "Home + Options", "Ctrl › Next"): each part a name, a kept name or one
     *  character. Never an ordinary word, so never looked up. */
    fun isNameCombo(s: String): Boolean {
        if ('+' !in s && '›' !in s) return false
        val parts = s.split(NAME_JOIN)
        return parts.size > 1 && parts.all { p -> p in NAMES || isKept(p) || (p.length == 1 && !p[0].isWhitespace()) }
    }

    /** 1.5-beta4 (D#128 P4): a context the template doesn't give (PotExtractor writes one msgctxt entry per word). */
    const val STEADINESS = "gyro steadiness"
    /**
     * 1.5-beta4 (D#128 P4): the words with two meanings, by the context their drawing path gives ([t] with a context,
     * ui.WordSense): "Light" is the light theme, and in [STEADINESS] the gyro's light steadiness. Each is one msgctxt entry in
     * the template (with [CONTEXT_NOTES]' note); a word not given its context is its plain entry. Keep it short: a name
     * is never here ([NAMES]).
     */
    val CONTEXTS: Map<String, Set<String>> = mapOf(STEADINESS to setOf("Light"))
    /** What each context means, for the translator (the template's note). */
    val CONTEXT_NOTES: Map<String, String> = mapOf(STEADINESS to "the gyro's steadiness: Off, Light, Strong, Most (not the light theme)")

    val language: String get() = cat?.lang ?: ENGLISH
    val english: Boolean get() = cat == null

    /** [text] in the language picked; English: [text] itself. */
    fun t(text: String): String = cat?.translate(text) ?: text
    /** 1.5.1 (D#128): TalkBack's words joined by ", " piece by piece ([Catalogue.spoken]); English: [text] itself. */
    fun tSpoken(text: String): String = cat?.spoken(text) ?: text

    /** 1.5.1 (D#128): the language's rules for capitals (English: [java.util.Locale.ENGLISH]). */
    val locale: java.util.Locale get() = cat?.locale ?: java.util.Locale.ENGLISH
    /** 1.5.1 (D#128): [s] (a text already looked up) in capitals, by the language's rules: a section header, the Hub's strip.
     *  Capitals come AFTER the lookup: the English entry is "Battery", never "BATTERY". */
    fun upper(s: String): String = s.uppercase(locale)

    /**
     * 1.5.1 (D#128): the lower-case words the app shows alone, as a value or as a list's piece ("100 % · full", "battery
     * low", "Effect: breathing" is found by its capital instead): each has its own entry in the template (PotExtractor,
     * with [WORDS_NOTE]), because its capitalised entry means something else ("Low", a level) or there is none
     * ("Full" alone is no text). A translation is never lowered by the app: the word a list shows in lower case is
     * translated as it reads there. Keep it to words the app really shows (LangPotTest.assembledTextsReachTheTemplate).
     */
    val WORDS: Set<String> = setOf("full", "charging", "resting", "empty", "low", "half", "good", "docked", "twice", "inverted",
        "double-tap", "triple-tap", "free", "idle", "none")
    /** What the template says of a [WORDS] entry. */
    const val WORDS_NOTE = "a lower-case word the app puts into a longer text or a list (“100 % · full”); translate it as it reads there"
    /**
     * 1.5.1 (phase B): the units the quick panel draws alone beside a number, as their own text ("58" then "FPS", "212" then
     * "GB"): an acronym is never a text to the template's extractor, so each has its entry here (PotExtractor, with
     * [UNITS_NOTE]). French writes "Go" for "GB". Symbols without letters ("%", "°") and "W" need none. Phase B review: a
     * value with its unit ("{1} FPS", "{1} GB", "{1} / {2} GB") is a text of its own too (PotExtractor's isText), so the
     * unit also translates inside a longer value ("Storage 112 GB").
     */
    val UNITS: Set<String> = setOf("FPS", "GB")
    /** What the template says of a [UNITS] entry. */
    const val UNITS_NOTE = "a unit shown alone beside a number; keep it as short (about 4 letters)"
    /** A short word with two meanings ("Off" a state, "Off" a button): the entry with [context] first. */
    fun t(text: String, context: String): String = cat?.inContext(context, text) ?: text
    /** [one] or [other] by [n], in the language's own forms when an entry has them. */
    fun plural(n: Long, one: String, other: String): String = cat?.plural(n, one, other) ?: if (n == 1L) one else other

    /** The catalogue to use; null = English. */
    fun use(c: Catalogue?) {
        if (c === cat) return
        cat = c
        onChange?.invoke()
    }
}

/** Which language a stored choice means (pure, AppLanguageTest): Android's per-app language is the one source of truth. */
object LangRules {
    /** A PO's language tag from its file name ("zh-Hans.po"); null = not a translation file. */
    fun tagOf(file: String): String? = file.takeIf { it.endsWith(".po") }?.removeSuffix(".po")
        ?.takeIf { Regex("^[a-z]{2,3}(-[A-Za-z0-9]{2,8})*$").matches(it) }

    /** Does the locale [tag] (the app's language, "zh-CN") mean the shipped language [shipped] ("zh-Hans")? */
    fun matches(tag: String, shipped: String): Boolean {
        val t = norm(tag); val s = norm(shipped)
        if (t.equals(s, true)) return true
        val tl = t.split('-'); val sl = s.split('-')
        if (!tl[0].equals(sl[0], true)) return false
        if (sl.size == 1) return true                                   // "fr" ships: fr-CA means it
        if (tl[0].equals("zh", true)) return chineseScript(tl) == chineseScript(sl)
        return tl.drop(1).any { it.equals(sl[1], true) }
    }

    private fun norm(t: String) = t.replace('_', '-')
    /** Hans or Hant: by the script, else by the region (TW, HK, MO write Traditional). */
    private fun chineseScript(parts: List<String>): String {
        parts.drop(1).firstOrNull { it.length == 4 }?.let { return it.lowercase() }
        return if (parts.drop(1).any { it.uppercase() in setOf("TW", "HK", "MO") }) "hant" else "hans"
    }

    /**
     * The language to show for the app's own language list [appTags] (Android's per-app language, empty = none picked):
     * the first shipped one it means; null = English. The DEVICE's language is never read: a Thor in Chinese shows English
     * until a language is picked (step K default: nothing changes on an update).
     */
    fun choose(appTags: List<String>, shipped: Collection<String>): String? {
        for (t in appTags) {
            if (t.isBlank()) continue
            if (norm(t).substringBefore('-').equals("en", true)) return null
            shipped.firstOrNull { matches(t, it) }?.let { return it }
        }
        return null
    }

    /** "(partial)" below this share of the template translated. */
    const val FULL = 0.95f
}

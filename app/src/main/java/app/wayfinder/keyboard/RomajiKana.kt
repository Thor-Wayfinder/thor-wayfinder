package app.wayfinder.keyboard

/**
 * 1.5-beta3 (step K, F11, GitHub D#148): Japanese typed in romaji, shown as hiragana as it is typed, with kanji, katakana
 * and the letters as candidates.
 *
 * The romaji table is Wayfinder's own, written from the published romanisation conventions (Hepburn, Kunrei / ISO 3602
 * and the usual "wapuro" typing habits): both spellings where they differ (shi / si, chi / ti, tsu / tu, fu / hu, ji / zi,
 * sha / sya, cha / tya / cya, ja / jya / zya), small kana by x or l (xa ぁ, xtu っ), a doubled consonant gives っ (never n),
 * ん by "nn", "n'", n before a consonant other than y, and a last n when the buffer is converted or sent; loanword kana
 * (fa, thi, dhi, twu, vu, she, che, je); "-" gives ー. No IME's table was copied.
 *
 * The buffer is the romaji as typed ([input]); the kana are worked out from it each time (a few dozen letters at most),
 * so Backspace, a partial pick and "the letters as typed" all read one string.
 *
 * Conversion is one segment at a time ([candidates]): the words whose reading is the whole buffer, then the
 * whole buffer's single kanji, then the words of the longest leading part that has any (a pick leaves the rest composing),
 * then (when the whole buffer has no single kanji) those of the longest leading part that has some, then the katakana and
 * the letters as typed, always last. [dict] is null until the data has loaded
 * ([ImeData]): kana, katakana and the letters only until then.
 */
class RomajiKana(private val dict: () -> JaDict? = { null }) : Composer {

    /** One kana (or a letter kept as typed) and the romaji it came from. */
    class Unit(val kana: String, val romaji: String)

    /** The units and the romaji not yet a kana ([final]: a last "n" is ん, any other letter is kept as a letter). */
    class Parse(val units: List<Unit>, val pending: String) {
        val kana: String get() = units.joinToString("") { it.kana }
    }

    private var input = ""

    override val spaceConverts: Boolean get() = true

    override fun type(ch: String): Boolean {
        if (ch.length != 1) return false
        val c = ch[0].lowercaseChar()
        val ok = c in 'a'..'z' || c == '-' || c == 'ー' || (c == '\'' && parse(input).pending == "n")
        if (!ok) return false
        input += if (c == 'ー') '-' else c
        return true
    }

    override fun backspace(): Boolean {
        if (input.isEmpty()) return false
        val p = parse(input)
        input = if (p.pending.isNotEmpty()) input.dropLast(1) else input.dropLast(p.units.last().romaji.length)
        return true
    }

    override val shown: String get() = parse(input).let { it.kana + it.pending }

    /** The reading the conversion uses: every unit as a kana (a last "n" = ん). */
    fun reading(): String = parse(input, final = true).kana

    /** The romaji as typed (the last candidate). */
    fun typed(): String = input

    override fun raw(): String = reading()

    override fun clear() { input = "" }

    override fun pick(c: Cand): String {
        val units = parse(input, final = true).units
        var used = 0; var k = 0
        while (k < units.size && used < c.consumes) { used += units[k].kana.length; k++ }
        input = units.drop(k).joinToString("") { it.romaji }
        return c.text
    }

    override fun candidates(max: Int): List<Cand> {
        val p = parse(input, final = true)
        val reading = p.kana
        if (reading.isEmpty()) return emptyList()
        // leading parts that end between two kana as typed (きゃ is never cut after き)
        val bounds = ArrayList<Int>()
        var at = 0
        for (u in p.units) { at += u.kana.length; bounds += at }
        val out = LinkedHashSet<Cand>()
        val d = dict()
        if (d != null) {
            for (w in d.words(reading)) out += Cand(w, reading.length)
            // review (language 4): the single kanji of the WHOLE reading before the words of a shorter part (かさ: 笠 傘
            // before the words of か); when the whole has none, the single kanji of the longest leading part that has some
            val whole = d.kanji(reading)
            for (k in whole) out += Cand(k, reading.length)
            for (len in bounds.asReversed()) {
                if (len >= reading.length) continue
                // 1.5.1: the leading part's own order (no end-of-text charge: yonda gives 読ん before 四)
                val ws = d.leadingWords(reading.substring(0, len))
                if (ws.isNotEmpty()) { for (w in ws) out += Cand(w, len); break }
            }
            if (whole.isEmpty()) for (len in bounds.asReversed()) {
                if (len >= reading.length) continue
                val ks = d.kanji(reading.substring(0, len))
                if (ks.isNotEmpty()) { for (k in ks) out += Cand(k, len); break }
            }
        }
        // the katakana and the letters as typed, always last and always there (no mode to learn)
        val tail = listOf(Cand(katakana(reading), reading.length), Cand(input, reading.length)).distinct()
        val room = (max - tail.size).coerceAtLeast(0)
        return out.filter { it !in tail }.take(room) + tail
    }

    companion object {
        /** Hiragana to katakana (ぁ to ゖ, ゔ included); anything else as it is. */
        fun katakana(s: String): String = buildString(s.length) {
            for (ch in s) append(if (ch in 'ぁ'..'ゖ') ch + 0x60 else ch)
        }

        private const val VOWELS = "aiueo"
        private const val SMALL = "ぁぃぅぇぉ"

        /** The romaji table (Wayfinder's own, from the conventions above). */
        val TABLE: Map<String, String> = buildMap {
            fun row(c: String, kana: String) { VOWELS.forEachIndexed { i, v -> val k = kana.split(' ')[i]; if (k != "-") put(c + v, k) } }
            row("", "あ い う え お")
            row("k", "か き く け こ"); row("g", "が ぎ ぐ げ ご")
            row("s", "さ し す せ そ"); row("z", "ざ じ ず ぜ ぞ")
            row("t", "た ち つ て と"); row("d", "だ ぢ づ で ど")
            row("n", "な に ぬ ね の"); row("h", "は ひ ふ へ ほ")
            row("b", "ば び ぶ べ ぼ"); row("p", "ぱ ぴ ぷ ぺ ぽ")
            row("m", "ま み む め も"); row("r", "ら り る れ ろ")
            row("y", "や い ゆ いぇ よ"); row("w", "わ うぃ う うぇ を")
            row("v", "ゔぁ ゔぃ ゔ ゔぇ ゔぉ"); row("f", "ふぁ ふぃ ふ ふぇ ふぉ")
            row("c", "か し く せ こ"); row("q", "くぁ くぃ く くぇ くぉ")
            row("kw", "くぁ くぃ くぅ くぇ くぉ"); row("gw", "ぐぁ ぐぃ ぐぅ ぐぇ ぐぉ")     // review (language 6), as Mozc
            row("j", "じゃ じ じゅ じぇ じょ")
            row("x", "ぁ ぃ ぅ ぇ ぉ"); row("l", "ぁ ぃ ぅ ぇ ぉ")
            // y-combos: consonant + y + vowel = its i-kana + a small ゃ ぃ ゅ ぇ ょ
            val iKana = mapOf("k" to "き", "g" to "ぎ", "s" to "し", "z" to "じ", "t" to "ち", "c" to "ち", "d" to "ぢ",
                "n" to "に", "h" to "ひ", "b" to "び", "p" to "ぴ", "m" to "み", "r" to "り", "j" to "じ", "f" to "ふ", "v" to "ゔ")
            val ySmall = listOf("ゃ", "ぃ", "ゅ", "ぇ", "ょ")
            for ((c, i) in iKana) VOWELS.forEachIndexed { n, v -> put(c + "y" + v, i + ySmall[n]) }
            // Hepburn: sh, ch (+ i = し, ち; + the others = the y-combo)
            for ((c, i) in mapOf("sh" to "し", "ch" to "ち")) VOWELS.forEachIndexed { n, v -> put(c + v, if (v == 'i') i else i + ySmall[n]) }
            put("shi", "し"); put("chi", "ち"); put("tsu", "つ"); put("fu", "ふ")
            // ts + a i e o = つぁ つぃ つぇ つぉ; th / dh = てぃ でぃ and their y-combos; tw / dw + u
            VOWELS.forEachIndexed { n, v -> if (v != 'u') put("ts$v", "つ" + SMALL[n]) }
            VOWELS.forEachIndexed { n, v -> put("th$v", "て" + (if (v == 'i') "ぃ" else ySmall[n])); put("dh$v", "で" + (if (v == 'i') "ぃ" else ySmall[n])) }
            put("twu", "とぅ"); put("dwu", "どぅ")
            // small kana
            for (p in listOf("x", "l")) {
                put("${p}ya", "ゃ"); put("${p}yu", "ゅ"); put("${p}yo", "ょ"); put("${p}yi", "ぃ"); put("${p}ye", "ぇ")
                put("${p}tu", "っ"); put("${p}tsu", "っ"); put("${p}wa", "ゎ"); put("${p}ka", "ゕ"); put("${p}ke", "ゖ")
            }
            // ん
            put("nn", "ん"); put("xn", "ん")
        }

        /** Every strict leading part of a key: more letters can still make a kana. */
        private val PREFIXES: Set<String> = buildSet { for (k in TABLE.keys) for (i in 1 until k.length) add(k.substring(0, i)) }

        private const val DOUBLES = "bcdfghjklmpqrstvwxyz"     // a doubled consonant gives っ (never n)

        /**
         * The romaji [s] as kana units, left to right: a key as soon as no longer key can follow; っ for a doubled consonant
         * (and "tc", as in tcha); ん for n before a consonant other than y; "n'" = ん; "-" = ー; a letter no kana starts
         * with is kept as a letter. [final]: what is still waiting is resolved too (the last n = ん, a key that could have
         * grown = that key, any other letter kept).
         */
        fun parse(s: String, final: Boolean = false): Parse {
            val units = ArrayList<Unit>()
            var p = ""
            fun emit(kana: String, romaji: String) { units += Unit(kana, romaji) }
            fun settle(last: Boolean) {
                while (p.isNotEmpty()) {
                    val exact = TABLE[p]
                    val longer = p in PREFIXES
                    if (exact != null && (!longer || last)) { emit(exact, p); p = ""; return }
                    if (longer && !last) return                                   // more letters can still make a kana
                    // nothing starts like this (or the buffer ends here): its first letter decides, the rest is read again
                    val a = p[0]; val b = p.getOrNull(1)
                    when {
                        a == 'n' && b != 'y' && (b != null || last) -> emit("ん", "n")
                        b != null && a == b && a in DOUBLES -> emit("っ", a.toString())
                        a == 't' && b == 'c' -> emit("っ", "t")
                        else -> emit(a.toString(), a.toString())                  // a letter no kana starts with: kept
                    }
                    p = p.drop(1)
                }
            }
            for (ch in s) {
                when {
                    ch == '\'' && p == "n" -> { emit("ん", "n'"); p = "" }
                    ch == '-' -> { settle(true); emit("ー", "-") }
                    ch == '\'' -> { settle(true); emit("'", "'") }
                    else -> { p += ch; settle(false) }
                }
            }
            if (final) settle(true)
            return Parse(units, p)
        }
    }
}

package app.wayfinder.keyboard

/**
 * 1.5-beta4 (GitHub D#158): Korean typed on the 2-set (Dubeolsik) layout. Each syllable is built as its letters (jamo) are
 * typed and goes to the field the moment the next one starts ([sent]); only the syllable being typed stays in the keyboard.
 * No dictionary, no candidates: Space and Enter send the syllable and then act as usual ([passThrough]).
 *
 * Wayfinder's own code, written from the rules of the Unicode Standard, chapter 3, section 3.12 "Conjoining Jamo Behavior"
 * (https://www.unicode.org/versions/latest/): a syllable is U+AC00 + (L x 21 + V) x 28 + T, with 19 initials (L), 21
 * medials (V) and 27 finals (T 1 to 27; 0 = none). The keys carry Hangul Compatibility Jamo (U+3131 to U+3163, chart
 * https://www.unicode.org/charts/PDF/U3130.pdf); their L / V / T index comes from the tables below (in the order of the
 * Unicode code charts), not from the formula. No IME's tables or code were copied.
 *
 * Rules: a vowel joins the vowel before it when they make one of the 7 compound vowels (ㅗ+ㅏ = ㅘ ...); a consonant after a
 * vowel becomes the final when it can be one (ㄸ ㅃ ㅉ never are), and joins the final before it when they make one of the
 * 11 clusters (ㄹ+ㄱ = ㄺ ...); a vowel after a final takes it as its initial: a cluster splits (값 + ㅏ = 갑사), a single
 * final moves whole (있 + ㅓ = 이써). Two consonants never double by repeat (ㄱ then ㄱ = ㄱㄱ: Shift gives ㄲ).
 *
 * The syllable is kept as the keys typed for it and worked out again from them, so Backspace takes back one key (one part:
 * 뷁 = ㅂㅜㅔㄹㄱ → 뷀 → 붸 → 부 → ㅂ → nothing). A syllable already sent is never reopened: the field's Backspace deletes it
 * whole. Nothing typed is stored or learned.
 */
class Hangul2Set : Composer {
    private val keys = ArrayList<Char>()
    private var syl = Syl()
    private val done = StringBuilder()

    /** The syllable in progress: its initial, its vowel (maybe compound), its final (maybe a cluster); null = not there. */
    private class Syl(var cho: Char? = null, var jung: Char? = null, var jong: Char? = null) {
        val empty: Boolean get() = cho == null && jung == null && jong == null
        fun text(): String = when {
            cho != null && jung != null -> syllable(cho!!, jung!!, jong).toString()
            cho != null -> cho.toString()
            jung != null -> jung.toString()
            else -> ""
        }
    }

    override val spaceConverts: Boolean get() = false
    override val passThrough: Boolean get() = true
    override val offersCandidates: Boolean get() = false

    override fun type(ch: String): Boolean {
        done.setLength(0)
        if (ch.length != 1) return false
        val c = ch[0]
        if (!isConsonant(c) && !isVowel(c)) return false
        val out = feed(syl, c)
        if (out != null) {
            // a new syllable started: the finished one goes out, the new one's keys are what it holds now
            done.append(out.first)
            keys.clear(); keys.addAll(out.second)
            syl = replay(keys)
        } else keys += c
        return true
    }

    /** One key into [s]: null = it joined [s] (changed in place); else (text finished, the new syllable's keys). */
    private fun feed(s: Syl, c: Char): Pair<String, List<Char>>? {
        if (isConsonant(c)) {
            when {
                s.empty -> { s.cho = c; return null }
                s.jung == null -> return s.text() to listOf(c)                     // a lone initial: sent as a jamo
                s.cho == null -> return s.text() to listOf(c)                      // a lone vowel: sent as it is
                s.jong == null -> { if (c in FINALS) { s.jong = c; return null }; return s.text() to listOf(c) }
                else -> {
                    val cl = CLUSTERS[pair(s.jong!!, c)]
                    if (cl != null) { s.jong = cl; return null }
                    return s.text() to listOf(c)
                }
            }
        }
        // a vowel
        when {
            s.empty -> { s.jung = c; return null }
            s.jung == null -> { s.jung = c; return null }                          // initial + vowel
            s.jong == null -> {
                val cv = COMPOUNDS[pair(s.jung!!, c)]
                if (cv != null) { s.jung = cv; return null }
                return s.text() to listOf(c)
            }
            else -> {
                // the final moves to the new syllable: a cluster's second part, or the whole single final
                val jong = s.jong!!
                val split = SPLIT[jong]
                val sentText = syllable(s.cho!!, s.jung!!, split?.first).toString()
                return sentText to listOf(split?.second ?: jong, c)
            }
        }
    }

    private fun replay(ks: List<Char>): Syl {
        val s = Syl()
        for (k in ks) check(feed(s, k) == null)              // the keys of one syllable never make two
        return s
    }

    /** The text the last [type] finished (the syllable before), read once: the caller sends it right after [type]. */
    override fun sent(): String = done.toString().also { done.setLength(0) }

    override fun backspace(): Boolean {
        if (keys.isEmpty()) return false
        keys.removeAt(keys.lastIndex)
        syl = replay(keys)
        return true
    }

    override val shown: String get() = syl.text()

    override fun candidates(max: Int): List<Cand> = emptyList()

    override fun pick(c: Cand): String { clear(); return c.text }

    override fun raw(): String = syl.text()

    override fun clear() { keys.clear(); syl = Syl(); done.setLength(0) }

    companion object {
        /** The 19 initials (L), in the Unicode order, as compatibility jamo. */
        const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        /** The 21 medials (V), in the Unicode order (the compatibility jamo U+314F to U+3163 run in the same order). */
        const val MEDIALS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        /** The 27 finals (T 1 to 27), in the Unicode order. ㄸ ㅃ ㅉ are never finals. */
        const val FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
        const val BASE = 0xAC00
        const val COUNT = 19 * 21 * 28

        private fun pair(a: Char, b: Char) = "$a$b"
        /** The 7 compound vowels. */
        val COMPOUNDS: Map<String, Char> = mapOf("ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ')
        /** The 11 final clusters. */
        val CLUSTERS: Map<String, Char> = mapOf("ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
            "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ')
        private val SPLIT: Map<Char, Pair<Char, Char>> = CLUSTERS.entries.associate { (k, v) -> v to (k[0] to k[1]) }

        fun isConsonant(c: Char) = c in INITIALS
        fun isVowel(c: Char) = c in MEDIALS

        /** The syllable of [cho] + [jung] (+ [jong], null = none): U+AC00 + (L x 21 + V) x 28 + T. */
        fun syllable(cho: Char, jung: Char, jong: Char?): Char {
            val l = INITIALS.indexOf(cho); val v = MEDIALS.indexOf(jung)
            val t = if (jong == null) 0 else FINALS.indexOf(jong) + 1
            require(l >= 0 && v >= 0 && t >= 0) { "not a syllable: $cho $jung $jong" }
            return (BASE + (l * 21 + v) * 28 + t).toChar()
        }

        /** A syllable's (initial, vowel, final or null), the formula read back; null = not a precomposed syllable. */
        fun parts(s: Char): Triple<Char, Char, Char?>? {
            val i = s.code - BASE
            if (i < 0 || i >= COUNT) return null
            val t = i % 28
            return Triple(INITIALS[i / (21 * 28)], MEDIALS[(i % (21 * 28)) / 28], if (t == 0) null else FINALS[t - 1])
        }

        /** The keys that type a jamo: a compound vowel or a cluster is two, any other one (ㄲ ㅆ ㅒ ㅖ by Shift) one. */
        fun keysOf(j: Char): List<Char> =
            (COMPOUNDS.entries.firstOrNull { it.value == j } ?: CLUSTERS.entries.firstOrNull { it.value == j })?.key?.toList() ?: listOf(j)
    }
}

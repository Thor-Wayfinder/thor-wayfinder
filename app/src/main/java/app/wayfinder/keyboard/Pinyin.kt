package app.wayfinder.keyboard

/**
 * 1.5-beta3 (step K part 2, F12, GitHub D#124 / D#128): Chinese (Simplified) typed in pinyin, without tones (the
 * design). The letters typed stay in the keyboard's buffer ([Composer]); the candidates row shows words and characters
 * of the data ([ZhDict]: Unihan readings, Google Books Ngram ranks); a pick sends the Chinese text.
 *
 * - The buffer is letters (ü typed as v, or as ü from a key's hold) and the apostrophes typed. It is cut into syllables
 *   by the longest match against [SYLLABLES] (the Hanyu Pinyin table, written here from the published scheme and
 *   checked against every reading of the data), with backtracking: "xian" is xian, "xi'an" (an apostrophe forces a cut)
 *   is xi + an; when two cuts are as good ("fangan": fang + an, fan + gan), both are looked up.
 * - Initials are enough: a piece may be the start of a syllable ("zg" finds 中国, "nh" 你好; "zhongg" is zhong + g).
 *   "lue" / "nue" are lüe / nüe (review). The ranks are a book corpus's (Google Books Ngram), so Wayfinder's own list
 *   of everyday words comes first (zh_everyday.txt: "zhidao" 知道 before 指导, "nh" 你好 first).
 * - The order ([candidates]): the words that are the whole buffer (most used first; those that match exactly before
 *   those whose last syllable was only begun), then the words of a leading part (longest first; a pick leaves the rest
 *   composing), then the single characters of the first syllable, then the letters as typed, always last.
 * - A word's pinyin is its characters' usual readings (no phrase dictionary; [ZhDict]): 银行 is yin + (xing or hang), so
 *   "yinhang" finds it, and so does "yinxing" (beside 银杏, by use). Said plainly to testers.
 *
 * Nothing typed is stored or learned. [dict] is null until the data has loaded ([ImeData]): the letters only until then.
 */
class Pinyin(private val dict: () -> ZhDict? = { null }) : Composer {

    /**
     * One piece of the buffer, [start] until [end] (positions in the buffer as typed): a whole syllable ([full]), the
     * start of one (an initial: "z", "zh", "zho"), or not pinyin at all (![valid]: a letter no syllable starts with).
     */
    class Piece(val text: String, val full: Boolean, val valid: Boolean, val start: Int, val end: Int) {
        /** A reading [syl] can be this piece: a whole syllable is that syllable (or, [loose], the start of a longer one:
         *  the last piece while it is being typed); the start of one is the start of [syl]. */
        fun matches(syl: String, loose: Boolean): Boolean =
            valid && (if (full && !loose) syl == text else syl.startsWith(text))
        override fun toString(): String = text
    }

    private var input = ""

    override val spaceConverts: Boolean get() = false

    override fun type(ch: String): Boolean {
        if (ch.length != 1) return false
        val c = ch[0].lowercaseChar()
        when {
            c in 'a'..'z' -> input += c
            c == 'ü' -> input += 'v'
            c == '\'' && input.isNotEmpty() -> if (!input.endsWith('\'')) input += c     // a second one: nothing more
            else -> return false
        }
        return true
    }

    override fun backspace(): Boolean {
        if (input.isEmpty()) return false
        input = input.dropLast(1)
        return true
    }

    /** The letters cut into syllables, an apostrophe between two ("zhong'guo"; lü shown with its ü). */
    override val shown: String get() {
        if (input.isEmpty()) return ""
        val pieces = segments(input).first()
        return pieces.joinToString("'") { if (it.valid) it.text.replace('v', 'ü') else it.text } +
            (if (input.endsWith('\'')) "'" else "")
    }

    /** The letters as typed (the last candidate, and Start's "as typed"). */
    override fun raw(): String = input

    override fun clear() { input = "" }

    override fun pick(c: Cand): String {
        input = input.substring(c.consumes.coerceIn(0, input.length)).trimStart('\'')
        return c.text
    }

    override fun candidates(max: Int): List<Cand> {
        if (input.isEmpty()) return emptyList()
        val segs = segments(input)
        val out = LinkedHashMap<String, Cand>()
        fun add(text: String, consumes: Int) { if (text !in out) out[text] = Cand(text, consumes) }
        val d = dict()
        if (d != null) {
            // the words of the first k pieces of every cut, merged by rank (most used first)
            fun words(k: Int, looseLast: Boolean) {
                val found = ArrayList<Pair<Int, Int>>()                 // (rank, what it consumes)
                for (s in segs) if (s.size >= k) for (r in d.words(s.subList(0, k), looseLast)) found += r to s[k - 1].end
                for ((r, n) in found.sortedBy { it.first }) add(d.word(r), n)
            }
            val n = segs.maxOf { it.size }                              // the best cuts are all as long
            // the whole buffer: exact first, then with its last syllable only begun ("zhonggu": 中国)
            words(n, looseLast = false); words(n, looseLast = true)
            // a leading part (longest first): a pick leaves the rest composing
            for (k in (n - 1) downTo 2) words(k, looseLast = false)
            // the single characters of the first piece (of each cut)
            for (first in segs.map { it.first() }.distinctBy { it.text })
                for (ch in d.chars(first, max)) add(ch, first.end)
        }
        // the letters as typed, always last and always there
        val tail = Cand(input, input.length)
        out.remove(tail.text)
        return out.values.take((max - 1).coerceAtLeast(0)) + tail
    }

    companion object {
        /**
         * The syllables of the Hanyu Pinyin table without tones, ü as v (lv, nv, lve, nve), as Wayfinder types them:
         * written from the published scheme, and checked against the data (KeyboardPinyinTest: every reading of
         * zh_chars is one of these, and each of these is a reading of some character). Not here: the interjections
         * m, n, ng, hm, hng and ê, which the data script drops (a lone n would cut "nh" into n + h wrongly), and eng,
         * which no standard character reads (411 syllables).
         */
        val SYLLABLES: List<String> = (
            "a ai an ang ao " +
            "ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu " +
            "ca cai can cang cao ce cen ceng ci cong cou cu cuan cui cun cuo " +
            "cha chai chan chang chao che chen cheng chi chong chou chu chua chuai chuan chuang chui chun chuo " +
            "da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan dui dun duo " +
            "e ei en er " +
            "fa fan fang fei fen feng fo fou fu " +
            "ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo " +
            "ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo " +
            "ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun " +
            "ka kai kan kang kao ke kei ken keng kong kou ku kua kuai kuan kuang kui kun kuo " +
            "la lai lan lang lao le lei len leng li lia lian liang liao lie lin ling liu lo long lou lu luan lun luo lv lve " +
            "ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu " +
            "na nai nan nang nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nuan nun nuo nv nve " +
            "o ou " +
            "pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu " +
            "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun " +
            "ran rang rao re ren reng ri rong rou ru ruan rui run ruo " +
            "sa sai san sang sao se sen seng si song sou su suan sui sun suo " +
            "sha shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang shui shun shuo " +
            "ta tai tan tang tao te tei teng ti tian tiao tie ting tong tou tu tuan tui tun tuo " +
            "wa wai wan wang wei wen weng wo wu " +
            "xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun " +
            "ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun " +
            "za zai zan zang zao ze zei zen zeng zi zong zou zu zuan zui zun zuo " +
            "zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo"
            ).split(' ').filter { it.isNotEmpty() }.sorted()

        private val FULL: Set<String> = SYLLABLES.toHashSet()
        /** Every start of a syllable (the syllables included). */
        private val STARTS: Set<String> = buildSet { for (s in SYLLABLES) for (i in 1..s.length) add(s.substring(0, i)) }
        private const val LONGEST = 6                                 // zhuang, chuang, shuang
        /** At most this many equally good cuts are looked up. */
        private const val MAX_CUTS = 8

        /** The number of syllable [s] in [SYLLABLES] (sorted), or -1. */
        fun syllableId(s: String): Int { val i = SYLLABLES.binarySearch(s); return if (i < 0) -1 else i }

        /**
         * The best ways to cut [input] (letters and apostrophes) into pieces, the first one the one shown: an apostrophe
         * always cuts; within a run of letters, the fewest letters that are not pinyin, then the fewest pieces that are
         * only the start of a syllable, then the fewest pieces. Equally good cuts are all kept (at most [MAX_CUTS]), the
         * one with the longest first piece first. Never empty for a non-empty [input].
         */
        fun segments(input: String): List<List<Piece>> {
            var cuts: List<List<Piece>> = listOf(emptyList())
            var at = 0
            for (run in input.split('\'')) {
                if (run.isNotEmpty()) {
                    val best = runCuts(run, at)
                    cuts = cuts.flatMap { c -> best.map { c + it } }.take(MAX_CUTS)
                }
                at += run.length + 1
            }
            return cuts
        }

        private class Cost(val bad: Int, val part: Int, val pieces: Int) : Comparable<Cost> {
            override fun compareTo(other: Cost): Int = compareValuesBy(this, other, { it.bad }, { it.part }, { it.pieces })
            operator fun plus(p: Piece) = Cost(bad + (if (p.valid) 0 else 1), part + (if (p.valid && !p.full) 1 else 0), pieces + 1)
        }

        /** The best cuts of one run of letters, [offset] its position in the buffer (from the end back, so each position's
         *  best cuts of what follows are known). */
        private fun runCuts(run: String, offset: Int): List<List<Piece>> {
            val n = run.length
            val cost = arrayOfNulls<Cost>(n + 1)
            val ways = arrayOfNulls<List<List<Piece>>>(n + 1)
            cost[n] = Cost(0, 0, 0); ways[n] = listOf(emptyList())
            for (i in n - 1 downTo 0) {
                var best: Cost? = null
                val found = ArrayList<List<Piece>>()
                for (len in minOf(LONGEST, n - i) downTo 1) {
                    val t = run.substring(i, i + len)
                    val piece = when {
                        // review (language 2): "lue" / "nue" are lüe / nüe, as every pinyin keyboard takes them (zhanlue 战略)
                        t == "lue" || t == "nue" -> Piece(t.replace('u', 'v'), full = true, valid = true, start = offset + i, end = offset + i + len)
                        t in FULL -> Piece(t, full = true, valid = true, start = offset + i, end = offset + i + len)
                        t in STARTS -> Piece(t, full = false, valid = true, start = offset + i, end = offset + i + len)
                        len == 1 -> Piece(t, full = false, valid = false, start = offset + i, end = offset + i + 1)
                        else -> null
                    } ?: continue
                    val c = cost[i + len]!! + piece
                    val cmp = best?.let { c.compareTo(it) } ?: -1
                    if (cmp < 0) { best = c; found.clear() }
                    if (cmp <= 0) for (w in ways[i + len]!!) if (found.size < MAX_CUTS) found += listOf(piece) + w
                }
                cost[i] = best; ways[i] = found
            }
            return ways[0]!!
        }
    }
}

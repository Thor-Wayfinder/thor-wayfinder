package app.wayfinder.keyboard

import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * 1.5-beta3 (step K): a sorted "key TAB value" table, as the data script writes them (the .tsv.gz files of assets/ime),
 * packed into one String and three IntArrays of offsets: a few MB of heap for 50,000 entries, not 50,000 objects. Keys are
 * found by binary search in Java's String order (UTF-16 code units, the order the data script sorts by). Pure JVM.
 */
class SortedTable private constructor(private val text: String, private val starts: IntArray, private val tabs: IntArray,
                                      private val ends: IntArray) {
    val size: Int get() = starts.size

    fun key(i: Int): String = text.substring(starts[i], tabs[i])
    fun value(i: Int): String = text.substring(tabs[i] + 1, ends[i])

    /** The entry of [key], or -1. */
    fun find(key: String): Int {
        var lo = 0; var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareKey(mid, key)
            if (c == 0) return mid
            if (c < 0) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    /** The values of [key] (space-separated in the file), or none. */
    fun get(key: String): List<String> {
        val i = find(key)
        return if (i < 0) emptyList() else value(i).split(' ').filter { it.isNotEmpty() }
    }

    /** Entry [i]'s key against [key], as String.compareTo, without a substring. */
    private fun compareKey(i: Int, key: String): Int {
        val s = starts[i]; val n = tabs[i] - s
        val m = minOf(n, key.length)
        for (k in 0 until m) {
            val d = text[s + k] - key[k]
            if (d != 0) return d
        }
        return n - key.length
    }

    companion object {
        /** Lines "key TAB value"; a line with no tab is skipped. */
        fun parse(text: String): SortedTable {
            val starts = IntArrayList(); val tabs = IntArrayList(); val ends = IntArrayList()
            var at = 0
            while (at < text.length) {
                var end = text.indexOf('\n', at)
                if (end < 0) end = text.length
                val tab = text.indexOf('\t', at)
                if (tab in at until end) { starts.add(at); tabs.add(tab); ends.add(end) }
                at = end + 1
            }
            return SortedTable(text, starts.toArray(), tabs.toArray(), ends.toArray())
        }

        /** A table from [input], gzip'd (the repository's file) or plain (the APK's: the Android build stores a .gz asset
         *  unpacked, its name without ".gz", [ImeData]); told apart by gzip's first two bytes. The stream is closed. */
        fun read(input: InputStream): SortedTable = parse(readText(input))

        /** A data file's text from [input], gzip'd or plain (as [read]; step K part 2: the Chinese files too). Closed. */
        fun readText(input: InputStream): String {
            val bytes = input.use { it.readBytes() }
            val gz = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
            val raw = if (gz) GZIPInputStream(bytes.inputStream()).use { it.readBytes() } else bytes
            return String(raw, Charsets.UTF_8)
        }
    }

    internal class IntArrayList {
        private var a = IntArray(1024); private var n = 0
        fun add(v: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }
        fun toArray(): IntArray = a.copyOf(n)
    }
}

/** F11's data: Mozc's words with kanji by reading ([words], lowest cost first) and its single kanji ([kanji]).
 *  1.5.1: a line of ja_words may carry a second order after a second tab ("reading TAB words TAB words"), the order for
 *  the reading as the LEADING part of a longer one ([leadingWords]): it does not end the text, so Mozc's end-of-text
 *  charges are left out (yonda finds 読ん before 四; the reading alone keeps 四 first). The same words, another order. */
class JaDict(private val wordTable: SortedTable, private val kanjiTable: SortedTable) {
    /** The words of [reading] typed as the whole text. */
    fun words(reading: String): List<String> = column(reading, lead = false)
    /** The words of [reading] as the start of a longer reading (the second order when the line has one). */
    fun leadingWords(reading: String): List<String> = column(reading, lead = true)
    fun kanji(reading: String): List<String> = kanjiTable.get(reading)

    private fun column(reading: String, lead: Boolean): List<String> {
        val i = wordTable.find(reading)
        if (i < 0) return emptyList()
        val v = wordTable.value(i)
        val tab = v.indexOf('\t')
        val part = if (tab < 0) v else if (lead) v.substring(tab + 1) else v.substring(0, tab)
        return part.split(' ').filter { it.isNotEmpty() }
    }
}

/**
 * 1.5-beta3 (step K part 2, F12): the Chinese data. [chars] are the 8,105 characters of the 2013
 * standard list (Unihan kTGH) with their toneless pinyin readings (Unihan), the most used first (Google Books Ngram
 * counts): the line order of `zh_chars.tsv` is the rank, "char TAB usual readings[,other readings]". [words] are the
 * 50,000 most used words (Ngram), one per line, the most used first. Nothing is stored per word but its rank.
 *
 * Packed as [SortedTable] is: the words in one String with an IntArray of offsets; the characters as IntArrays (code
 * points by rank, and sorted for the lookup); the readings as syllable numbers ([Pinyin.SYLLABLES]) in one ShortArray.
 * A word is found by the first letters of its syllables (by design: "Words are indexed by their initials string so
 * this is a lookup, not a scan"): [index] holds (the letters' number shl 20) or the word's rank, sorted, built once when
 * the data loads. A word with a character of several readings (行 xing, hang) is under each of its first-letter strings.
 *
 * Words match on their characters' USUAL readings only (kMandarin, kTGHZ2013: today's standard readings, polyphones
 * included); the other readings (kXHC1983, kHanyuPinyin: older or rarer ones) only let a single character be found, after
 * the usual ones ([chars]). With every reading, "youxi" put 叹息 before 有戏 and "ss" put 以上 among the first words.
 */
class ZhDict private constructor(
    private val cps: IntArray,                 // rank → code point
    private val sortedCps: IntArray,           // code points, sorted
    private val sortedRank: IntArray,          // their rank
    private val readStart: IntArray,           // rank → its first reading in [reads] (size + 1 entries)
    private val mainEnd: IntArray,             // rank → the end of its main readings (the minor ones follow, review)
    private val usualEnd: IntArray,            // rank → the end of its usual readings (main + minor)
    private val reads: ShortArray,             // syllable numbers ([Pinyin.SYLLABLES])
    private val wordText: String,
    private val wordStart: IntArray,           // rank → its start in [wordText] (size + 1 entries)
    private val index: LongArray,
) {
    val charCount: Int get() = cps.size
    val wordCount: Int get() = wordStart.size - 1

    fun char(rank: Int): String = String(Character.toChars(cps[rank]))
    fun word(rank: Int): String = wordText.substring(wordStart[rank], wordStart[rank + 1] - 1)

    /** The rank of the character [cp], or -1 (not one of the standard characters). */
    fun rankOf(cp: Int): Int {
        val i = java.util.Arrays.binarySearch(sortedCps, cp)
        return if (i < 0) -1 else sortedRank[i]
    }

    /** Character [rank]'s readings: the usual ones ([usual]) or the others. */
    fun readings(rank: Int, usual: Boolean = true): List<String> =
        (if (usual) readStart[rank] until usualEnd[rank] else usualEnd[rank] until readStart[rank + 1]).map { Pinyin.SYLLABLES[reads[it].toInt()] }

    /** Character [rank] can be [p] in a word ([loose]: a whole syllable also as the start of a longer one): one of its
     *  usual readings. */
    private fun charMatches(rank: Int, p: Pinyin.Piece, loose: Boolean): Boolean {
        for (i in readStart[rank] until usualEnd[rank]) if (p.matches(Pinyin.SYLLABLES[reads[i].toInt()], loose)) return true
        return false
    }

    /** The ranks of the words of exactly [pieces].size characters whose characters can be the [pieces], most used first;
     *  [looseLast]: the last piece as the start of a syllable too ("zhonggu" finds 中国). */
    fun words(pieces: List<Pinyin.Piece>, looseLast: Boolean): List<Int> {
        if (pieces.size < 2 || pieces.size > MAX_WORD || pieces.any { !it.valid }) return emptyList()
        var key = 0L
        for (p in pieces) key = key * 27 + (p.text[0] - 'a' + 1)
        val lo = lowerBound(key shl 20); val hi = lowerBound((key + 1) shl 20)
        val out = ArrayList<Int>()
        for (e in lo until hi) {
            val rank = (index[e] and 0xFFFFF).toInt()
            val end = wordStart[rank + 1] - 1
            var ok = true; var at = wordStart[rank]; var k = 0
            while (ok && at < end) {
                val cp = wordText.codePointAt(at)
                val r = rankOf(cp)
                ok = r >= 0 && k < pieces.size && charMatches(r, pieces[k], looseLast && k == pieces.lastIndex)
                at += Character.charCount(cp); k++
            }
            if (ok && k == pieces.size) out += rank
        }
        return out
    }

    /** The characters that can be [p] alone, most used first: those with it among their main readings, then among their
     *  minor ones (review, language 1: a reading under 5 % of the character's uses, kHanyuPinlu: "kuai" gives 快 块
     *  before 会), then among their other readings only. Each character once, in its best tier. At most [max]. */
    fun chars(p: Pinyin.Piece, max: Int = 60): List<String> {
        if (!p.valid) return emptyList()
        val out = ArrayList<String>()
        for (tier in 0..2) for (r in cps.indices) {
            if (out.size >= max) return out
            var best = 3
            for (i in readStart[r] until readStart[r + 1]) {
                if (!p.matches(Pinyin.SYLLABLES[reads[i].toInt()], false)) continue
                val t = if (i < mainEnd[r]) 0 else if (i < usualEnd[r]) 1 else 2
                if (t < best) best = t
            }
            if (best == tier) out += char(r)
        }
        return out
    }

    /** Character [rank]'s minor readings (review, language 1): usual ones (they make words), after the main ones alone. */
    fun minorReadings(rank: Int): List<String> = (mainEnd[rank] until usualEnd[rank]).map { Pinyin.SYLLABLES[reads[it].toInt()] }

    private fun lowerBound(v: Long): Int {
        var lo = 0; var hi = index.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (index[mid] < v) lo = mid + 1 else hi = mid }
        return lo
    }

    companion object {
        /** The longest word indexed (characters): 27^8 first-letter numbers still fit beside a 20-bit rank. */
        const val MAX_WORD = 8
        /** A word with several polyphones goes under at most this many first-letter strings. */
        private const val MAX_KEYS = 16

        /** The data from the texts of `zh_chars.tsv` and `zh_words.tsv` ([SortedTable.readText]). */
        fun parse(charsText: String, wordsText: String): ZhDict {
            val cps = SortedTable.IntArrayList(); val starts = SortedTable.IntArrayList(); val usualEnds = SortedTable.IntArrayList()
            val mainEnds = SortedTable.IntArrayList()
            var reads = ShortArray(16384); var nReads = 0
            for (line in charsText.split('\n')) {
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val cp = line.codePointAt(0)
                if (Character.charCount(cp) != tab) continue
                cps.add(cp); starts.add(nReads)
                // "main[;minor][,other]" (review: the minor usual readings after a ";")
                val parts = line.substring(tab + 1).split(',')
                for ((n, part) in parts.withIndex()) {
                    for ((m, tier) in part.split(';').withIndex()) {
                        for (s in tier.split(' ')) {
                            val id = Pinyin.syllableId(s)
                            if (id < 0) continue
                            if (nReads == reads.size) reads = reads.copyOf(nReads * 2)
                            reads[nReads++] = id.toShort()
                        }
                        if (n == 0 && m == 0) mainEnds.add(nReads)
                    }
                    if (n == 0) usualEnds.add(nReads)
                }
            }
            starts.add(nReads)
            val cpArr = cps.toArray()
            val order = cpArr.indices.sortedBy { cpArr[it] }
            val sortedCps = IntArray(order.size) { cpArr[order[it]] }
            val sortedRank = IntArray(order.size) { order[it] }
            // the words: one String, "\n" after each, their offsets by rank
            val text = StringBuilder(wordsText.length); val wStarts = SortedTable.IntArrayList()
            for (w in wordsText.split('\n')) { val t = w.trim(); if (t.isEmpty()) continue; wStarts.add(text.length); text.append(t).append('\n') }
            wStarts.add(text.length)
            val d = ZhDict(cpArr, sortedCps, sortedRank, starts.toArray(), mainEnds.toArray(), usualEnds.toArray(), reads.copyOf(nReads),
                text.toString(), wStarts.toArray(), LongArray(0))
            return d.withIndex()
        }
    }

    /** This data with its first-letters index built (once, at load; no object per word: a few arrays). */
    private fun withIndex(): ZhDict {
        // each character's usual first letters, as bits (a = bit 0)
        val firsts = IntArray(charCount) { r ->
            var m = 0
            for (i in readStart[r] until usualEnd[r]) m = m or (1 shl (Pinyin.SYLLABLES[reads[i].toInt()][0] - 'a'))
            m
        }
        var entries = LongArray(wordCount + wordCount / 4 + 16); var n = 0
        val keys = LongArray(MAX_KEYS); val next = LongArray(MAX_KEYS)
        for (rank in 0 until wordCount) {
            var kc = 1; keys[0] = 0L
            var len = 0; var at = wordStart[rank]; val end = wordStart[rank + 1] - 1; var ok = true
            while (at < end) {
                val cp = wordText.codePointAt(at); at += Character.charCount(cp); len++
                val r = rankOf(cp)
                val m = if (r < 0) 0 else firsts[r]
                if (m == 0 || len > MAX_WORD) { ok = false; break }
                var nc = 0
                for (k in 0 until kc) for (b in 0 until 26) if ((m shr b) and 1 == 1 && nc < MAX_KEYS) next[nc++] = keys[k] * 27 + (b + 1)
                System.arraycopy(next, 0, keys, 0, nc); kc = nc
            }
            if (!ok || len < 2) continue
            for (k in 0 until kc) {
                if (n == entries.size) entries = entries.copyOf(n * 2)
                entries[n++] = (keys[k] shl 20) or rank.toLong()
            }
        }
        val idx = entries.copyOf(n); idx.sort()
        return ZhDict(cps, sortedCps, sortedRank, readStart, mainEnd, usualEnd, reads, wordText, wordStart, idx)
    }
}

/**
 * Step K: the typing data, read lazily from the APK's assets, never downloaded. Loaded on a thread of its
 * own the first time a composing layout is the one in use ([want]), released when no composing layout is on any more
 * ([keep]). Until it has loaded, the engines offer what needs no data (kana, katakana, the letters). Part 2: the same for
 * the Chinese data ([zh]), each engine's data on its own.
 */
object ImeData {
    /** The names in the APK. The repository holds them gzip'd (`ja_words.tsv.gz`): the Android build stores a
     *  .gz asset unpacked (deflated in the APK, as small) and drops ".gz" from its name, so the keyboard opens this name, or
     *  the .gz one if a build ever keeps it ([SortedTable.read] reads either). */
    const val JA_WORDS = "ja_words.tsv"
    const val JA_KANJI = "ja_kanji.tsv"
    /** Part 2 (F12): the Chinese files, the same way. */
    const val ZH_CHARS = "zh_chars.tsv"
    const val ZH_WORDS = "zh_words.tsv"

    /** Opens a file of assets/ime by name: the keyboard service sets it (its AssetManager); null = no data (JVM tests). */
    @Volatile var open: ((String) -> InputStream)? = null
    /** Told when a load has finished (the keyboard service: its candidates are worked out again, on the main thread). */
    @Volatile var loaded: (() -> Unit)? = null

    @Volatile private var ja: JaDict? = null
    @Volatile private var zh: ZhDict? = null
    /** The engines whose data is loading now. */
    private val loading = HashSet<String>()
    /** The engines of the layouts that are on ([keep]); data for another is dropped, a load that ends after is not kept. */
    private var kept: Set<String> = emptySet()

    fun ja(): JaDict? = ja
    fun zh(): ZhDict? = zh

    /** The layouts on now use [engines] (the keyboard's language list): the data of any other engine is let go. */
    @Synchronized fun keep(engines: Set<String>) {
        kept = engines
        if (Composers.JA !in engines) ja = null
        if (Composers.ZH !in engines) zh = null
    }

    /** [engine]'s layout is the one in use: its data is loaded if it isn't yet (once; on a thread of its own). */
    @Synchronized fun want(engine: String) {
        val have = when (engine) { Composers.JA -> ja != null; Composers.ZH -> zh != null; else -> return }
        if (have || engine in loading || engine !in kept) return
        val opener = open ?: return
        loading += engine
        Thread({
            val d: Any? = runCatching {
                if (engine == Composers.JA) JaDict(SortedTable.read(opener(JA_WORDS)), SortedTable.read(opener(JA_KANJI)))
                else ZhDict.parse(SortedTable.readText(opener(ZH_CHARS)), SortedTable.readText(opener(ZH_WORDS)))
            }.onFailure { android.util.Log.w("ThorKeyboard", "$engine data: ${it.message}") }.getOrNull()
            synchronized(this) {
                loading -= engine
                if (d != null && engine in kept) { if (d is JaDict) ja = d else if (d is ZhDict) zh = d }
            }
            if (d != null) loaded?.invoke()
        }, "WfImeData").apply { isDaemon = true; start() }
    }

    /** JVM tests: data in place (or none), as if loaded. */
    @Synchronized fun setForTest(engines: Set<String>, ja: JaDict?, zh: ZhDict? = null) {
        kept = engines; this.ja = ja; this.zh = zh; loading.clear()
    }
}

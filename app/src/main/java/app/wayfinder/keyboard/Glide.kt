package app.wayfinder.keyboard

import java.io.InputStream
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * 1.5-beta4 (batch 7, swipe typing, GitHub D#123; G2): the letter keys a glide is
 * read over. [keys] are the letters page's three letter rows in their order (the layout's [KbLayout.rows], flattened: the
 * order [GlideLexicon] numbers them in), each with its touch area in dp of the key board, as [KeyRows] lays them out
 * ([KeyGeometry.glideBoard]: the same [KeyGeometry.touch] calls). Pure JVM.
 */
class GlideBoard(
    val keys: List<String>,
    private val left: FloatArray, private val top: FloatArray, private val right: FloatArray, private val bottom: FloatArray,
) {
    /** A letter key's usual touch size, the unit a glide is measured in: the median width and the median height. */
    val keyW: Float = median(FloatArray(keys.size) { right[it] - left[it] })
    val keyH: Float = median(FloatArray(keys.size) { bottom[it] - top[it] })

    /** Key [i]'s centre, in key sizes ([keyW] across, [keyH] down). */
    fun cx(i: Int): Float = (left[i] + right[i]) / 2f / keyW
    fun cy(i: Int): Float = (top[i] + bottom[i]) / 2f / keyH

    /** The letter key whose touch area holds ([x], [y]) dp, or -1 (a digit, Shift, Space, the bar: no glide starts there). */
    fun keyAt(x: Float, y: Float): Int {
        for (i in keys.indices) if (x >= left[i] && x < right[i] && y >= top[i] && y < bottom[i]) return i
        return -1
    }

    private companion object {
        fun median(a: FloatArray): Float = if (a.isEmpty()) 1f else a.sorted()[a.size / 2].coerceAtLeast(1f)
    }
}

/**
 * G2: one word list read for one layout: each word as the keys a finger passes over (its letters' keys in order, a key
 * pressed twice in a row once: "hello" is h-e-l-o; an accented letter on the key whose hold gives it: "été" is e-t-e; ' and -
 * on no key: "don't" is d-o-n-t), grouped by first and last key so a glide scores only the words that start and end near
 * its ends. A word of one key, or with a letter no key of the layout gives, is left out. Built once, off the main thread.
 */
class GlideLexicon(val list: WordList, layout: KbLayout) {
    /** The layout's letter keys, the order [GlideBoard.keys] has them in. */
    val keyTexts: List<String> = layout.rows.flatten()
    private val seqs: ByteArray
    private val seqStart: IntArray                 // rank → its keys in [seqs] (size + 1 entries; a word left out: none)
    private val buckets: HashMap<Int, IntArray>    // first key * 64 + last key → the ranks, most used first

    init {
        require(keyTexts.size < 64) { "too many keys" }
        val keyOf = HashMap<Int, Int>()
        keyTexts.forEachIndexed { i, t -> t.lowercase().singleOrNull()?.let { keyOf.putIfAbsent(it.code, i) } }
        keyTexts.forEachIndexed { i, t ->
            for (a in layout.alternatesFor(t)) a.lowercase().singleOrNull()?.takeIf { it.isLetter() }?.let { keyOf.putIfAbsent(it.code, i) }
        }
        val out = java.io.ByteArrayOutputStream(list.size * 6)
        val starts = IntArray(list.size + 1)
        val byEnds = HashMap<Int, SortedTable.IntArrayList>()
        val one = ByteArray(48)
        for (r in 0 until list.size) {
            starts[r] = out.size()
            val w = list.word(r)
            var n = 0; var ok = true; var last = -1
            for (ch in w) {
                if (ch == '\'' || ch == '’' || ch == '-') continue
                val k = keyOf[ch.code]
                if (k == null) { ok = false; break }
                if (k != last && n < one.size) { one[n++] = k.toByte(); last = k }
            }
            if (!ok || n < 2) continue
            out.write(one, 0, n)
            byEnds.getOrPut(one[0] * 64 + one[n - 1]) { SortedTable.IntArrayList() }.add(r)
        }
        starts[list.size] = out.size()
        seqs = out.toByteArray(); seqStart = starts
        buckets = HashMap<Int, IntArray>().also { m -> byEnds.forEach { (k, v) -> m[k] = v.toArray() } }
    }

    /** The words of first key [first] and last key [last], most used first. */
    fun bucket(first: Int, last: Int): IntArray? = buckets[first * 64 + last]
    /** Word [rank]'s keys: [keyCount] of them, the [k]th by [key]. */
    fun keyCount(rank: Int): Int = seqStart[rank + 1] - seqStart[rank]
    fun key(rank: Int, k: Int): Int = seqs[seqStart[rank] + k].toInt()
}

/**
 * G2: our own glide decoder (the published idea of reading a gesture against each word's ideal path through the key
 * centres; no other keyboard's code). All distances in key sizes ([GlideBoard.keyW] across, [GlideBoard.keyH] down):
 *  1. the path resampled to [POINTS] points evenly along its length;
 *  2. the words whose first key is near where the finger went down and whose last key is near where it lifted (the
 *     [GlideLexicon] buckets: a few hundred words scored, not 49,000), of about the path's length, and each of whose keys
 *     the path passes near, in order ([NEAR]);
 *  3. each scored by shape and place: the mean distance between the path and the word's ideal path (both resampled the
 *     same way), with the distance from each of its keys to the path; then the list's rank (how common the word is)
 *     added, so a common word wins a near tie;
 *  4. the best [RESULTS], best first.
 * Offensive words ("o" in the list): left out while Block offensive words is on; else offered only when the glide matches
 * one best (the best place and shape of all the words scored, and the best overall): never as another word. Slurs are not
 * in the lists at all (tools/wordlists/build_wordlists.py removes them), so a glide over one gives the nearest clean word.
 * A decode stops at its [budgetMs] with the best so far. Pure JVM.
 */
object GlideDecoder {
    /** Points a path and each word's ideal path are resampled to. */
    const val POINTS = 40
    /** The most words a glide gives: the one put in and the others the top bar shows. */
    const val RESULTS = 5
    /** How near (key sizes) the path must pass each inner key of a word. */
    const val NEAR = 1.0f
    /** The time a decode may take (ms): past it, the best so far. */
    const val BUDGET_MS = 60L
    /** The keys a glide may start or end on: the nearest one, and any within this much farther (key sizes). */
    private const val END_SLACK = 0.75f
    private const val END_MAX = 1.6f
    /** The score's weights (calibrated on GlideDecoderTest's synthetic paths): the spread of a finger's path around a word's
     *  ideal one ([sigma], key sizes), the weight of the keys' own distances to the path ([keyFit]) and of how common the word
     *  is ([rank], per unit of ln rank). */
    data class Tuning(val sigma: Float = 0.4f, val keyFit: Float = 1.0f, val rank: Float = 0.25f)

    /** A path drawn by the finger: x, y pairs in dp of the board ([GlideBoard]). */
    fun decode(path: FloatArray, board: GlideBoard, lexicons: List<GlideLexicon>, blockOffensive: Boolean,
               budgetMs: Long = BUDGET_MS, now: () -> Long = { System.nanoTime() / 1_000_000L }, tuning: Tuning = Tuning()): List<String> {
        val n0 = path.size / 2
        if (n0 < 2 || board.keys.isEmpty()) return emptyList()
        val xs = FloatArray(n0) { path[2 * it] / board.keyW }
        val ys = FloatArray(n0) { path[2 * it + 1] / board.keyH }
        val px = FloatArray(POINTS); val py = FloatArray(POINTS)
        val length = resample(xs, ys, n0, px, py)
        if (length < 0.5f) return emptyList()
        val kx = FloatArray(board.keys.size) { board.cx(it) }
        val ky = FloatArray(board.keys.size) { board.cy(it) }
        val starts = near(kx, ky, px[0], py[0])
        val ends = near(kx, ky, px[POINTS - 1], py[POINTS - 1])
        val t0 = now()
        val best = Best(RESULTS + 3)
        var bestGeo = Float.MAX_VALUE
        val wx = FloatArray(POINTS); val wy = FloatArray(POINTS)
        val cx = FloatArray(48); val cy = FloatArray(48)
        var scored = 0
        // the board's keys by the lexicon's numbers (the same order; a board drawn without a key: never matched)
        val boardOf = HashMap<String, Int>().also { m -> board.keys.forEachIndexed { i, t -> m.putIfAbsent(t, i) } }
        outer@ for (lex in lexicons) {
            val map = IntArray(lex.keyTexts.size) { boardOf[lex.keyTexts[it]] ?: -1 }
            val rev = IntArray(board.keys.size) { -1 }.also { r -> map.forEachIndexed { li, bi -> if (bi >= 0) r[bi] = li } }
            for (s in starts) for (e in ends) {
                val ls = rev[s]; val le = rev[e]
                if (ls < 0 || le < 0) continue
                val ranks = lex.bucket(ls, le) ?: continue
                for (rank in ranks) {
                    if (++scored and 63 == 0 && now() - t0 > budgetMs) break@outer
                    val off = lex.list.isOffensive(rank)
                    if (off && blockOffensive) continue
                    val m = lex.keyCount(rank)
                    var ideal = 0f
                    for (k in 0 until m) {
                        val b = map[lex.key(rank, k)]
                        if (b < 0) { ideal = -1f; break }
                        cx[k] = kx[b]; cy[k] = ky[b]
                        if (k > 0) ideal += dist(cx[k - 1], cy[k - 1], cx[k], cy[k])
                    }
                    if (ideal < 0f) continue
                    if (length < 0.6f * ideal - 1f || length > 1.6f * ideal + 2f) continue
                    // each key passed near, in order
                    var at = 0; var fit = dist(px[0], py[0], cx[0], cy[0]) + dist(px[POINTS - 1], py[POINTS - 1], cx[m - 1], cy[m - 1])
                    var ok = true
                    for (k in 1 until m - 1) {
                        var j = at
                        while (j < POINTS && dist(px[j], py[j], cx[k], cy[k]) > NEAR) j++
                        if (j == POINTS) { ok = false; break }
                        var d = dist(px[j], py[j], cx[k], cy[k])
                        while (j + 1 < POINTS) { val d2 = dist(px[j + 1], py[j + 1], cx[k], cy[k]); if (d2 > d) break; d = d2; j++ }
                        fit += d; at = j
                    }
                    if (!ok) continue
                    fit /= m
                    resample(cx, cy, m, wx, wy)
                    var loc = 0f
                    for (i in 0 until POINTS) loc += dist(px[i], py[i], wx[i], wy[i])
                    loc /= POINTS
                    val geo = loc + tuning.keyFit * fit
                    if (geo < bestGeo) bestGeo = geo
                    val g = geo / tuning.sigma
                    best.offer(lex.list.word(rank), 0.5f * g * g + tuning.rank * ln(rank + 2f), geo, off)
                }
            }
        }
        return best.words(bestGeo)
    }

    /** The keys a glide's end at ([x], [y]) may be on: the nearest, and those within [END_SLACK] more (at most [END_MAX]). */
    private fun near(kx: FloatArray, ky: FloatArray, x: Float, y: Float): List<Int> {
        val d = FloatArray(kx.size) { dist(x, y, kx[it], ky[it]) }
        val min = d.minOrNull() ?: return emptyList()
        val lim = maxOf(min, minOf(min + END_SLACK, END_MAX))
        return d.indices.filter { d[it] <= lim }.sortedBy { d[it] }
    }

    /** [n] points ([xs], [ys]) resampled to [POINTS] points evenly along their length, into ([ox], [oy]); the length. */
    internal fun resample(xs: FloatArray, ys: FloatArray, n: Int, ox: FloatArray, oy: FloatArray): Float {
        var total = 0f
        for (i in 1 until n) total += dist(xs[i - 1], ys[i - 1], xs[i], ys[i])
        if (total <= 0f) { ox.fill(xs[0]); oy.fill(ys[0]); return 0f }
        val step = total / (POINTS - 1)
        ox[0] = xs[0]; oy[0] = ys[0]
        var out = 1; var i = 1; var walked = 0f
        var x0 = xs[0]; var y0 = ys[0]
        while (out < POINTS - 1 && i < n) {
            val seg = dist(x0, y0, xs[i], ys[i])
            val want = step * out - walked
            if (seg >= want && seg > 0f) {
                val f = want / seg
                x0 += (xs[i] - x0) * f; y0 += (ys[i] - y0) * f
                walked += want
                ox[out] = x0; oy[out] = y0; out++
            } else { walked += seg; x0 = xs[i]; y0 = ys[i]; i++ }
        }
        while (out < POINTS) { ox[out] = xs[n - 1]; oy[out] = ys[n - 1]; out++ }
        return total
    }

    private fun dist(x0: Float, y0: Float, x1: Float, y1: Float): Float { val dx = x1 - x0; val dy = y1 - y0; return sqrt(dx * dx + dy * dy) }

    /** The best few scored, lowest cost first; a word met twice (Svenska / Suomi's two lists) keeps its best. */
    private class Best(val size: Int) {
        private val words = ArrayList<String>(); private val cost = ArrayList<Float>()
        private val geo = ArrayList<Float>(); private val off = ArrayList<Boolean>()
        fun offer(w: String, c: Float, g: Float, o: Boolean) {
            val had = words.indexOf(w)
            if (had >= 0) { if (cost[had] <= c) return; remove(had) }
            if (words.size == size && c >= cost.last()) return
            var at = cost.size
            while (at > 0 && cost[at - 1] > c) at--
            words.add(at, w); cost.add(at, c); geo.add(at, g); off.add(at, o)
            if (words.size > size) remove(words.size - 1)
        }
        private fun remove(i: Int) { words.removeAt(i); cost.removeAt(i); geo.removeAt(i); off.removeAt(i) }
        /** The words, best first; an offensive word only first and only as the best match of all ([bestGeo]). */
        fun words(bestGeo: Float): List<String> = words.indices
            .filter { !off[it] || (it == 0 && geo[it] <= bestGeo) }
            .map { words[it] }.take(RESULTS)
    }
}

/**
 * G1 / G2: the word lists swipe typing reads (assets/ime, [WordList]), read off the main thread when a glide starts on a
 * layout (a few hundred ms the first time) and kept for that layout only: another layout's lists are let go. Nothing typed
 * is stored or learned.
 */
object GlideData {
    /** Opens a file of assets/ime by name (the keyboard service sets it, as [ImeData.open]); null = no data (JVM tests). */
    @Volatile var open: ((String) -> InputStream)? = null

    private val lists = HashMap<String, WordList>()
    private val lexicons = HashMap<String, GlideLexicon>()
    private var forTest = false

    /** [layout]'s lexicons (one per list, [WordList.listsFor]), read when missing: call off the main thread. The others go. */
    @Synchronized fun lexicons(layout: KbLayout): List<GlideLexicon> {
        val langs = WordList.listsFor(layout.id)
        if (!forTest) {
            lists.keys.retainAll(langs.toSet())
            lexicons.keys.retainAll(langs.map { "${layout.id}/$it" }.toSet())
        }
        return langs.mapNotNull { lang ->
            lexicons.getOrPut("${layout.id}/$lang") {
                val wl = lists[lang] ?: open?.let { o ->
                    runCatching { WordList.read(o(WordList.asset(lang))) }
                        .onFailure { android.util.Log.w("ThorKeyboard", "word list $lang: ${it.message}") }.getOrNull()
                }?.also { lists[lang] = it } ?: return@mapNotNull null
                GlideLexicon(wl, layout)
            }
        }
    }

    /** The keyboard goes: the lists with it. */
    @Synchronized fun drop() { if (!forTest) { lists.clear(); lexicons.clear() } }

    /** JVM tests: lists in place, as if read, and kept. */
    @Synchronized fun setForTest(byLang: Map<String, WordList>) {
        forTest = true; lists.clear(); lexicons.clear(); lists.putAll(byLang)
    }
}

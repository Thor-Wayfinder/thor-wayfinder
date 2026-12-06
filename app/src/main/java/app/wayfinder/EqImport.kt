package app.wayfinder

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * 1.5-beta4 item 16 (GitHub D#113, H17): an equalizer read from a file the user picks. Pure (no Android; EqImportTest).
 * The format is told by what the file holds, never by its name:
 * - GraphicEQ (AutoEQ's GraphicEQ.txt, Equalizer APO, JamesDSP's GraphicEQ string): `GraphicEQ: 20 -3.1; 21 -3.0; …`,
 *   (Hz, dB) points taken as they are.
 * - ParametricEQ (AutoEQ's ParametricEQ.txt and FixedBandEQ.txt, Equalizer APO): `Preamp: -6.2 dB` and
 *   `Filter 1: ON PK Fc 105 Hz Gain 6.0 dB Q 0.70` lines. Peaks and shelves are summed in dB (our own code for the
 *   public RBJ Audio EQ Cookbook formulas) and sampled every 1/[GRID_PER_OCTAVE] octave. Other filter types (low and high
 *   pass, notch...) and OFF lines are skipped and counted. With both in one file (an Equalizer APO config), they add up.
 *   A JamesDSP parametric string (`PEQ: f g q type; …`) on a line of its own reads the same way.
 * - A JamesDSP preset (RootlessJamesDSP, both flavors): a plain tar of `dsp_*.xml` (Android SharedPreferences files),
 *   `metadata` and maybe `liveprog`. Only its EQ is carried: the Equalizer (`eq_bands`, 15 frequencies then 15 gains),
 *   the GraphicEQ (`geq_nodes`) and the parametric EQ (`peq_bands`), each when its switch is on, summed in dB. The other
 *   modules that were on are named ([Result.notCarried]). The tar is read in memory by our own small reader: size caps,
 *   only names `dsp_<letters>.xml` at the top (no folder, no `..`, no link), nothing written anywhere.
 *
 * Only numbers come out: no text of the file is kept or shown. [fit] keeps the file's values (moved only when they go
 * past the editor's range) and limits them to it; [encode] / [decode] are how HeadphoneEq stores it (`hpeq_<OUT>_fine`).
 */
object EqImport {
    /** The longest text read (characters; AutoEQ's files are about 2 000). */
    const val MAX_CHARS = 64 * 1024
    /** The most GraphicEQ points and filters taken: more is refused, not cut. */
    const val MAX_POINTS = 1024
    const val MAX_FILTERS = 100
    /** Frequencies outside this range are dropped (Hz). */
    const val F_MIN = 10f
    const val F_MAX = 24_000f
    /** Gains are cut to ± this before anything else (dB). */
    const val GAIN_CAP_DB = 30f
    /** Filter Q is kept inside this range. */
    const val Q_MIN = 0.1f
    const val Q_MAX = 20f
    /** A shelf with no Q (`LS`, `HS`): the usual 0.707. */
    const val SHELF_Q = 0.7071f
    /** The filters are evaluated as at this sample rate (Hz). */
    const val SAMPLE_RATE = 48_000.0
    /** Where a parametric EQ is sampled: 20 Hz to 20 kHz, this many points an octave. */
    const val GRID_LO = 20f
    const val GRID_HI = 20_000f
    const val GRID_PER_OCTAVE = 12

    /** The most bytes a picked file may have (a JamesDSP preset is about 20 KB): more is refused before anything is read. */
    const val MAX_FILE_BYTES = 2 * 1024 * 1024
    /** A text file's cap in bytes (UTF-16 takes two a character). */
    const val MAX_TEXT_BYTES = 2 * MAX_CHARS
    /** One tar entry's cap: a bigger entry is skipped, never read. */
    const val MAX_ENTRY_BYTES = 256 * 1024
    /** The most tar headers looked at (a preset has about 20). */
    const val MAX_ENTRIES = 128
    /** JamesDSP's Equalizer string: at most this many bands. */
    const val MAX_EQ_BANDS = 64
    /** What HeadphoneEq keeps of an import: at most this many points (more: resampled on [grid]). */
    const val FINE_MAX = 512
    /** A stored curve's string is never longer than this (characters). */
    const val FINE_MAX_CHARS = 16 * 1024
    /** The file name shown under the curve: at most this many characters. */
    const val NAME_MAX = 40

    data class Point(val hz: Float, val db: Float)
    enum class Kind { GRAPHIC, PARAMETRIC, BOTH, JAMESDSP }
    /** TOO_BIG: over a cap. NO_EQ: nothing usable (a JamesDSP preset with its EQ off too). TOO_MANY: more points or filters
     *  than taken. DAMAGED: a preset cut short or broken. BACKUP (fix round b4i): a gzip file, such as JamesDSP's full
     *  backup (`.tar.gz`, megabytes, its EQ inside its app's own folders): told by its first two bytes, never read further. */
    enum class Problem { TOO_BIG, NO_EQ, TOO_MANY, DAMAGED, BACKUP }
    enum class Type { PEAK, LOW_SHELF, HIGH_SHELF }
    data class Filter(val type: Type, val hz: Float, val db: Float, val q: Float)
    /** A JamesDSP module that isn't carried (named on the card when it was on), with its switch's key. */
    enum class Module(val key: String) {
        BASS("bass_enable"), CONVOLVER("convolver_enable"), STEREO_WIDE("stereowide_enable"), REVERB("reverb_enable"),
        COMPANDER("compander_enable"), LIVEPROG("liveprog_enable"), CROSSFEED("bs2b_crossfeed_enable"), TUBE("tube_enable"),
        DDC("ddc_enable"), OUTPUT_GAIN("output_postgain"),
    }

    /**
     * What came out of a file. [points]: sorted, one per frequency (empty with a [problem]). [preampDb]: the file's
     * Preamp lines summed, within ±[GAIN_CAP_DB] (null: none; it only moves the loudness). [skipped]: points, filters or
     * lines not used. [limited]: gains cut to ±[GAIN_CAP_DB]. [notCarried]: a JamesDSP preset's other modules that were on.
     * [otherScopes]: an Equalizer APO config's EQ lines left out because they are for other channels or devices.
     */
    data class Result(
        val kind: Kind?, val points: List<Point>, val filters: List<Filter> = emptyList(), val preampDb: Float? = null,
        val skipped: Int = 0, val limited: Int = 0, val problem: Problem? = null, val notCarried: List<Module> = emptyList(),
        val otherScopes: Int = 0,
    )

    private val NUM = """[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?"""
    private val NUMBER = Regex("^$NUM$")
    private val GRAPHIC = Regex("""^GraphicEQ\s*:(.*)$""", RegexOption.IGNORE_CASE)
    private val PEQ = Regex("""^PEQ\s*:(.*)$""", RegexOption.IGNORE_CASE)
    private val FILTER = Regex("""^Filter\s*\d*\s*:\s*(ON|OFF)\b\s*(\S*)(.*)$""", RegexOption.IGNORE_CASE)
    private val CHANNEL = Regex("""^Channel\s*:(.*)$""", RegexOption.IGNORE_CASE)
    private val DEVICE = Regex("""^Device\s*:(.*)$""", RegexOption.IGNORE_CASE)
    private val PREAMP = Regex("""^Preamp\s*:\s*($NUM)\s*dB\b""", RegexOption.IGNORE_CASE)
    private val FC = Regex("""\bFc\s+($NUM)\s*Hz\b""", RegexOption.IGNORE_CASE)
    private val GAIN = Regex("""\bGain\s+($NUM)\s*dB\b""", RegexOption.IGNORE_CASE)
    private val Q = Regex("""\bQ\s+($NUM)""", RegexOption.IGNORE_CASE)
    private val BW = Regex("""\bBW\s+Oct\s+($NUM)""", RegexOption.IGNORE_CASE)
    private val PEAKS = setOf("PK", "PEQ", "MODAL")
    private val LOW_SHELVES = setOf("LS", "LSC", "LSQ")
    private val HIGH_SHELVES = setOf("HS", "HSC", "HSQ")
    private val SPACES = Regex("""\s+""")

    /** fix round b4i: a gzip file starts with these two bytes (1f 8b). */
    fun gzip(b: ByteArray): Boolean = b.size >= 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()

    /** fix round b4i: a picked file read from [s]: a gzip file is told by its first two bytes and read no
     *  further ([Problem.BACKUP]: a JamesDSP backup said "too big"); anything else up to [MAX_FILE_BYTES] (more: TOO_BIG),
     *  then [readFile]. The stream is the caller's to close. */
    fun readFrom(s: java.io.InputStream): Result {
        val head = ByteArray(2)
        var n = 0
        while (n < head.size) { val r = s.read(head, n, head.size - n); if (r < 0) break; n += r }
        if (gzip(head.copyOf(n))) return Result(null, emptyList(), problem = Problem.BACKUP)
        val out = java.io.ByteArrayOutputStream(); out.write(head, 0, n)
        val chunk = ByteArray(8192)
        while (out.size() <= MAX_FILE_BYTES) { val r = s.read(chunk); if (r < 0) break; out.write(chunk, 0, r) }
        if (out.size() > MAX_FILE_BYTES) return Result(null, emptyList(), problem = Problem.TOO_BIG)
        return readFile(out.toByteArray())
    }

    /** A picked file's EQ: a JamesDSP preset (a tar) or a text file, whichever it holds. */
    fun readFile(bytes: ByteArray): Result {
        if (gzip(bytes)) return Result(null, emptyList(), problem = Problem.BACKUP)
        if (bytes.size > MAX_FILE_BYTES) return Result(null, emptyList(), problem = Problem.TOO_BIG)
        if (Tar.isTar(bytes)) return readPreset(bytes)
        if (bytes.size > MAX_TEXT_BYTES) return Result(null, emptyList(), problem = Problem.TOO_BIG)
        return read(textOf(bytes))
    }

    /** UTF-8, or UTF-16 with its byte order mark (Windows editors save Equalizer APO configs that way). */
    private fun textOf(b: ByteArray): String = when {
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        else -> String(b, Charsets.UTF_8)
    }

    /** The EQ in [text], whichever format it is. */
    fun read(text: String): Result {
        if (text.length > MAX_CHARS) return Result(null, emptyList(), problem = Problem.TOO_BIG)
        var skipped = 0
        var limited = 0
        var graphic: List<Point>? = null
        val filters = ArrayList<Filter>()
        var preamp: Float? = null
        var sawFilters = false
        // 1.5-beta4 (review): Equalizer APO's `Channel:` and `Device:` lines (null: all). What applies to every channel of
        // every device is taken, plus the first narrower section with EQ in it (the first channel, or the first device);
        // the other sections are left out and counted, never added on top
        var channel: String? = null
        var device: String? = null
        var first: Pair<String?, String?>? = null
        var others = 0
        for (raw in text.removePrefix("﻿").lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val ch = CHANNEL.find(line)
            if (ch != null) { channel = channelScope(ch.groupValues[1]); continue }
            val dev = DEVICE.find(line)
            if (dev != null) { device = deviceScope(dev.groupValues[1]); continue }
            if ((channel != null || device != null) && listOf(GRAPHIC, PEQ, PREAMP, FILTER).any { it.containsMatchIn(line) }) {
                val here = device to channel
                if (first == null) first = here
                if (here != first) { others++; continue }
            }
            GRAPHIC.find(line)?.let { m ->
                if (graphic != null) { skipped++; return@let }        // a second GraphicEQ line: not taken
                val g = graphicPoints(m.groupValues[1]) ?: return Result(Kind.GRAPHIC, emptyList(), problem = Problem.TOO_MANY)
                graphic = g.points; skipped += g.skipped; limited += g.limited
            } ?: PEQ.find(line)?.let { m ->
                sawFilters = true
                val p = peqFilters(m.groupValues[1]) ?: return Result(Kind.PARAMETRIC, emptyList(), problem = Problem.TOO_MANY)
                filters += p.filters; skipped += p.skipped; limited += p.limited
                if (filters.size > MAX_FILTERS) return Result(Kind.PARAMETRIC, emptyList(), problem = Problem.TOO_MANY)
            } ?: PREAMP.find(line)?.let { m ->
                m.groupValues[1].toDouble().toFloat().takeIf { it.isFinite() }
                    ?.let { preamp = ((preamp ?: 0f) + it).coerceIn(-GAIN_CAP_DB, GAIN_CAP_DB) }   // fix round b4f (review): it plays now
            } ?: FILTER.find(line)?.let { m ->
                sawFilters = true
                val f = filterOf(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                if (f == null) { skipped++; return@let }
                if (abs(f.db) > GAIN_CAP_DB) limited++
                filters += f.copy(db = f.db.coerceIn(-GAIN_CAP_DB, GAIN_CAP_DB))
                if (filters.size > MAX_FILTERS) return Result(Kind.PARAMETRIC, emptyList(), problem = Problem.TOO_MANY)
            }
        }
        val g = graphic
        val kind = when {
            g != null && sawFilters -> Kind.BOTH
            g != null -> Kind.GRAPHIC
            sawFilters -> Kind.PARAMETRIC
            else -> return Result(null, emptyList(), preampDb = preamp, problem = Problem.NO_EQ)
        }
        val curves = listOfNotNull(g?.takeIf { it.isNotEmpty() })
        if (curves.isEmpty() && filters.isEmpty()) return Result(kind, emptyList(), preampDb = preamp, skipped = skipped, limited = limited, problem = Problem.NO_EQ)
        val sum = combine(curves, filters)
        return Result(kind, sum.points, filters, preamp, skipped, limited + sum.limited, otherScopes = others)
    }

    /** A `Channel:` selection: null when it covers every channel the Thor plays (`all`, or both of a stereo pair: L and R,
     *  or 1 and 2), else the channels it names, in one spelling. */
    private fun channelScope(sel: String): String? {
        val names = sel.trim().split(SPACES).filter { it.isNotEmpty() }.map { it.uppercase() }
            .map { when (it) { "1" -> "L"; "2" -> "R"; else -> it } }.toSortedSet()
        return if (names.isEmpty() || "ALL" in names || ("L" in names && "R" in names)) null else names.joinToString(" ")
    }
    /** A `Device:` selection: null for every device (`all`, or nothing), else the selection as written (case aside). */
    private fun deviceScope(sel: String): String? =
        sel.trim().replace(SPACES, " ").takeUnless { it.isEmpty() || it.equals("all", ignoreCase = true) }?.lowercase()

    private class Sum(val points: List<Point>, val limited: Int)

    /** [curves] (each read between its points, [gainAt]) and [filters] added in dB. One curve alone stays as it is; else
     *  the sum is taken at every curve's points, plus the [grid] when there are filters. Cut to ±[GAIN_CAP_DB]. */
    private fun combine(curves: List<List<Point>>, filters: List<Filter>): Sum {
        if (filters.isEmpty() && curves.size == 1) return Sum(curves[0], 0)
        var limited = 0
        val at = (curves.flatMap { c -> c.map { it.hz } } + (if (filters.isNotEmpty()) grid() else emptyList())).toSortedSet()
        val points = at.map { hz ->
            val db = curves.sumOf { gainAt(it, hz).toDouble() }.toFloat() + responseDb(filters, hz.toDouble()).toFloat()
            if (abs(db) > GAIN_CAP_DB) limited++
            Point(hz, db.coerceIn(-GAIN_CAP_DB, GAIN_CAP_DB))
        }
        return Sum(points, limited)
    }

    private class Graphic(val points: List<Point>, val skipped: Int, val limited: Int)

    /** The `f g; f g; …` part of a GraphicEQ line (null: more than [MAX_POINTS] points). */
    private fun graphicPoints(body: String): Graphic? {
        val pairs = body.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (pairs.size > MAX_POINTS) return null
        val byHz = java.util.TreeMap<Float, Float>()
        var skipped = 0
        var limited = 0
        for (p in pairs) {
            val pair = pairOf(p)
            if (pair == null) { skipped++; continue }
            val (hz, db) = pair
            if (hz < F_MIN || hz > F_MAX) { skipped++; continue }
            if (abs(db) > GAIN_CAP_DB) limited++
            if (byHz.put(hz, db.coerceIn(-GAIN_CAP_DB, GAIN_CAP_DB)) != null) skipped++       // the same frequency again: the last one
        }
        return Graphic(byHz.map { (hz, db) -> Point(hz, db) }, skipped, limited)
    }

    /** "20 -3.1", "20, -3.1", "20,-3.1" or "20 -3,1" (a decimal comma) as two finite numbers. */
    private fun pairOf(s: String): Pair<Float, Float>? {
        val t = s.split(SPACES).map { it.trim(',') }.filter { it.isNotEmpty() }
        val two = when {
            t.size == 2 -> t
            t.size == 1 && t[0].count { it == ',' } == 1 -> t[0].split(',')
            else -> return null
        }
        val hz = number(two[0].replace(',', '.')) ?: return null
        val db = number(two[1].replace(',', '.')) ?: return null
        return hz to db
    }

    private fun number(s: String): Float? = if (NUMBER.matches(s)) s.toDouble().toFloat().takeIf { it.isFinite() } else null

    /** One `Filter` line's filter, or null when it isn't used (OFF, another type, a missing or bad number). */
    private fun filterOf(state: String, typeWord: String, rest: String): Filter? {
        if (!state.equals("ON", ignoreCase = true)) return null
        val type = typeWord.uppercase().let {
            when (it) {
                in PEAKS -> Type.PEAK
                in LOW_SHELVES -> Type.LOW_SHELF
                in HIGH_SHELVES -> Type.HIGH_SHELF
                else -> return null
            }
        }
        val hz = FC.find(rest)?.let { number(it.groupValues[1]) } ?: return null
        val db = GAIN.find(rest)?.let { number(it.groupValues[1]) } ?: return null
        val q = Q.find(rest)?.let { number(it.groupValues[1]) ?: return null }
            ?: BW.find(rest)?.let { m -> number(m.groupValues[1])?.takeIf { it > 0f && hz > 0f && hz < SAMPLE_RATE / 2 }?.let { qOfBandwidth(it, hz) } ?: return null }
            ?: if (type == Type.PEAK) return null else SHELF_Q
        return filterIn(type, hz, db, q)
    }

    /** A filter inside the ranges (null: a frequency or Q it can't have). The gain is not cut here. */
    private fun filterIn(type: Type, hz: Float, db: Float, q: Float): Filter? {
        if (hz < F_MIN || hz >= SAMPLE_RATE / 2 || hz > F_MAX) return null
        if (!(q > 0f) || !q.isFinite()) return null
        return Filter(type, hz, db, q.coerceIn(Q_MIN, Q_MAX))
    }

    private class Peq(val filters: List<Filter>, val skipped: Int, val limited: Int)

    /** JamesDSP's parametric string (`PEQ: f g q type; …`, type 0 peak, 1 low shelf, 2 high shelf; another number reads
     *  as a peak, as JamesDSP reads it). Null: more than [MAX_FILTERS]. */
    private fun peqFilters(body: String): Peq? {
        val bands = body.replace(Regex("""PEQ\s*:""", RegexOption.IGNORE_CASE), " ").split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (bands.size > MAX_FILTERS) return null
        val out = ArrayList<Filter>()
        var skipped = 0
        var limited = 0
        for (b in bands) {
            val t = b.split(SPACES)
            val f = if (t.size < 4) null else {
                val hz = number(t[0]); val db = number(t[1]); val q = number(t[2]); val code = t[3].toIntOrNull()
                if (hz == null || db == null || q == null || code == null) null
                else filterIn(when (code) { 1 -> Type.LOW_SHELF; 2 -> Type.HIGH_SHELF; else -> Type.PEAK }, hz, db, q)
            }
            if (f == null) { skipped++; continue }
            if (abs(f.db) > GAIN_CAP_DB) limited++
            out += f.copy(db = f.db.coerceIn(-GAIN_CAP_DB, GAIN_CAP_DB))
        }
        return Peq(out, skipped, limited)
    }

    /** JamesDSP's Equalizer string: n frequencies then n gains, `;` between them. Null: not that shape. */
    private fun eqBands(s: String): Graphic? {
        val v = s.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (v.size < 2 || v.size % 2 != 0 || v.size > 2 * MAX_EQ_BANDS) return null
        val n = v.size / 2
        return graphicPoints((0 until n).joinToString(";") { "${v[it]} ${v[n + it]}" })
    }

    /** A bandwidth in octaves as a Q (the cookbook's digital relation). */
    private fun qOfBandwidth(octaves: Float, hz: Float): Float {
        val w0 = 2 * PI * hz / SAMPLE_RATE
        return (1.0 / (2 * sinh(ln(2.0) / 2 * octaves * w0 / sin(w0)))).toFloat()
    }

    // ── a JamesDSP preset ──

    /** A preset's EQ (the bytes of its tar). */
    fun readPreset(bytes: ByteArray): Result {
        val tar = Tar.read(bytes)
        tar.problem?.let { return Result(Kind.JAMESDSP, emptyList(), problem = it) }
        val prefs = HashMap<String, String>()
        for (e in tar.entries) prefs.putAll(Prefs.read(String(e.data, Charsets.UTF_8)))
        return fromPrefs(prefs)
    }

    /** The EQ of a preset's settings ([prefs]: every `dsp_*.xml` merged, key to value as written). */
    fun fromPrefs(prefs: Map<String, String>): Result {
        fun on(key: String) = prefs[key]?.trim().equals("true", ignoreCase = true)
        val notCarried = Module.values().filter { m ->
            if (m == Module.OUTPUT_GAIN) prefs[m.key]?.trim()?.toFloatOrNull()?.let { it.isFinite() && abs(it) >= 0.05f } == true
            else on(m.key)
        }
        var skipped = 0
        var limited = 0
        val curves = ArrayList<List<Point>>()
        val filters = ArrayList<Filter>()
        var any = false
        if (on("eq_enable")) prefs["eq_bands"]?.let { s ->
            any = true
            val g = eqBands(s)
            if (g == null) skipped++ else { if (g.points.isNotEmpty()) curves += g.points; skipped += g.skipped; limited += g.limited }
        }
        if (on("geq_enable")) prefs["geq_nodes"]?.let { s ->
            any = true
            val g = graphicPoints(s.replace(Regex("""GraphicEQ\s*:""", RegexOption.IGNORE_CASE), " ").replace('\n', ' '))
                ?: return Result(Kind.JAMESDSP, emptyList(), problem = Problem.TOO_MANY, notCarried = notCarried)
            if (g.points.isNotEmpty()) curves += g.points
            skipped += g.skipped; limited += g.limited
        }
        if (on("peq_enable")) prefs["peq_bands"]?.let { s ->
            any = true
            val p = peqFilters(s.replace('\n', ' ')) ?: return Result(Kind.JAMESDSP, emptyList(), problem = Problem.TOO_MANY, notCarried = notCarried)
            filters += p.filters; skipped += p.skipped; limited += p.limited
        }
        if (!any || (curves.isEmpty() && filters.isEmpty()))
            return Result(Kind.JAMESDSP, emptyList(), skipped = skipped, limited = limited, problem = Problem.NO_EQ, notCarried = notCarried)
        val sum = combine(curves, filters)
        return Result(Kind.JAMESDSP, sum.points, filters, null, skipped, limited + sum.limited, notCarried = notCarried)
    }

    /**
     * Our own small reader for a plain (uncompressed) tar, in memory. Only regular files named `dsp_<letters>.xml` (an
     * optional leading `./`, nothing else: no folder, no `..`, no absolute path) come out, each at most [MAX_ENTRY_BYTES];
     * every other entry (metadata, liveprog, folders, links, long-name and pax records) is stepped over. Nothing is ever
     * written to disk. A header that doesn't add up, or data that runs past the end: [Problem.DAMAGED].
     */
    object Tar {
        const val BLOCK = 512
        class Entry(val name: String, val data: ByteArray)
        class Read(val entries: List<Entry>, val problem: Problem? = null, val stepped: Int = 0)
        private val WANTED = Regex("""^(?:\./)?dsp_[A-Za-z0-9_]{1,64}\.xml$""")

        /** True when [b] starts with a tar header whose checksum adds up. */
        fun isTar(b: ByteArray): Boolean = b.size >= BLOCK && !zero(b, 0) && sumOk(b, 0)

        /** The wanted entries of [b] (see [Tar]). */
        fun read(b: ByteArray): Read {
            if (b.size > MAX_FILE_BYTES) return Read(emptyList(), Problem.TOO_BIG)
            val out = ArrayList<Entry>()
            var stepped = 0
            var pos = 0
            var headers = 0
            while (true) {
                if (pos == b.size) break                                    // no end blocks: the end of the file ends it
                if (pos + BLOCK > b.size) return Read(emptyList(), Problem.DAMAGED)
                if (zero(b, pos)) break                                     // the end
                if (!sumOk(b, pos)) return Read(emptyList(), Problem.DAMAGED)
                if (++headers > MAX_ENTRIES) return Read(emptyList(), Problem.TOO_MANY)
                val size = octal(b, pos + 124, 12) ?: return Read(emptyList(), Problem.DAMAGED)
                val start = pos + BLOCK
                if (size > b.size - start) return Read(emptyList(), Problem.DAMAGED)
                val type = b[pos + 156].toInt().toChar()
                val name = name(b, pos)
                val regular = type == '0' || type == '\u0000' || type == '7'
                if (regular && WANTED.matches(name) && size <= MAX_ENTRY_BYTES) out += Entry(name.removePrefix("./"), b.copyOfRange(start, start + size.toInt()))
                else stepped++
                pos = start + ((size + BLOCK - 1) / BLOCK * BLOCK).toInt()
                if (pos > b.size) return Read(emptyList(), Problem.DAMAGED)
            }
            return Read(out, null, stepped)
        }

        private fun zero(b: ByteArray, at: Int): Boolean { for (i in at until at + BLOCK) if (b[i] != 0.toByte()) return false; return true }

        /** The header's checksum: its bytes summed with the checksum field as spaces (unsigned, or signed as old tars did). */
        private fun sumOk(b: ByteArray, at: Int): Boolean {
            val want = octal(b, at + 148, 8) ?: return false
            var u = 0L; var s = 0L
            for (i in 0 until BLOCK) {
                val v = if (i in 148 until 156) 0x20 else b[at + i].toInt()
                u += v and 0xFF; s += v
            }
            return want == u || want == s
        }

        /** An octal number field (NUL or space padded). Null: anything else (the base-256 form included: too big here). */
        private fun octal(b: ByteArray, at: Int, len: Int): Long? {
            var v = 0L; var digits = 0; var ended = false
            for (i in at until at + len) {
                val c = b[i].toInt()
                when {
                    c == 0 || c == ' '.code -> { if (digits > 0) ended = true }
                    c in '0'.code..'7'.code -> { if (ended) return null; v = v * 8 + (c - '0'.code); digits++ }
                    else -> return null
                }
            }
            return if (digits == 0) 0L else v
        }

        /** The entry's name: ustar's prefix + "/" + name, each up to its NUL. */
        private fun name(b: ByteArray, at: Int): String {
            fun field(from: Int, len: Int): String {
                var end = from; while (end < from + len && b[end] != 0.toByte()) end++
                return String(b, from, end - from, Charsets.ISO_8859_1)
            }
            val n = field(at, 100)
            val ustar = String(b, at + 257, 5, Charsets.ISO_8859_1) == "ustar"
            val prefix = if (ustar) field(at + 345, 155) else ""
            return if (prefix.isEmpty()) n else "$prefix/$n"
        }
    }

    /**
     * An Android SharedPreferences file's values, read by our own small scanner (never an XML parser: no DOCTYPE, no
     * entity of the file's own is ever expanded; only the five XML ones and numeric ones are). `<boolean|int|long|float
     * name="k" value="v" />` and `<string name="k">text</string>`; anything else is not read.
     */
    object Prefs {
        private val ITEM = Regex(
            """<(boolean|int|long|float)\s+name="([A-Za-z0-9_]{1,64})"\s+value="([^"<>]{0,64})"\s*/>|<string\s+name="([A-Za-z0-9_]{1,64})"\s*>([^<]*)</string>""")
        private val REF = Regex("""&(lt|gt|amp|quot|apos|#\d{1,6}|#x[0-9A-Fa-f]{1,5});""")

        fun read(xml: String): Map<String, String> {
            if (xml.length > MAX_ENTRY_BYTES) return emptyMap()
            val out = HashMap<String, String>()
            for (m in ITEM.findAll(xml)) {
                if (m.groupValues[2].isNotEmpty()) out[m.groupValues[2]] = unescape(m.groupValues[3])
                else out[m.groupValues[4]] = unescape(m.groupValues[5])
            }
            return out
        }

        private fun unescape(s: String): String = if ('&' !in s) s else REF.replace(s) { m ->
            when (val r = m.groupValues[1]) {
                "lt" -> "<"; "gt" -> ">"; "amp" -> "&"; "quot" -> "\""; "apos" -> "'"
                else -> (if (r.startsWith("#x")) r.drop(2).toIntOrNull(16) else r.drop(1).toIntOrNull())
                    ?.takeIf { it in 0x20..0xFFFF && it !in 0xD800..0xDFFF }?.toChar()?.toString() ?: ""
            }
        }
    }

    // ── fitting it to the editor, and storing it ──

    /** An import made ready for the editor: [points] as the file has them (moved only to fit, then limited), [shiftDb] the
     *  offset added (0 when it fits), [limited] the points that were still outside the range. */
    data class Fitted(val points: List<Point>, val shiftDb: Float, val limited: Int)

    /**
     * [points] for an editor of ±[range] dB. fix round b4f (device pass B, 2026-12-03): kept at the file's own values when
     * they fit (the curve was centred on 0 dB, and the test file drew 2.5 dB above its filters); the level the curve plays
     * at is a separate preamp (HeadphoneEq.importPreamp). A curve that goes past the range is moved just enough to fit
     * ([shiftDb]); one wider than the range is centred on its span (20 Hz to 20 kHz) and only what is still outside ±[range]
     * is limited. More than [FINE_MAX] points: resampled on the [grid] first.
     */
    fun fit(points: List<Point>, range: Float): Fitted {
        require(points.isNotEmpty())
        val p = if (points.size > FINE_MAX) grid().map { Point(it, gainAt(points, it)) } else points
        val heard = p.filter { it.hz in GRID_LO..GRID_HI }.ifEmpty { p }
        val hi = heard.maxOf { it.db }; val lo = heard.minOf { it.db }
        val shift = fitShift(hi, lo, range)
        var limited = 0
        val out = p.map { q ->
            val v = q.db + shift
            if (v > range + 1e-4f || v < -range - 1e-4f) limited++
            Point(q.hz, v.coerceIn(-range, range))
        }
        return Fitted(out, shift, limited)
    }

    /** The offset [fit] adds to a curve whose heard span is [lo] .. [hi]: none when it fits ±[range]; past one end, just
     *  enough to bring it in; wider than the range, centred (in tenths of a dB, as before). */
    fun fitShift(hi: Float, lo: Float, range: Float): Float = when {
        hi - lo > 2 * range -> Math.round(-(hi + lo) / 2f * 10f) / 10f
        hi > range -> range - hi
        lo < -range -> -range - lo
        else -> 0f
    }

    /** The editor's points (one an octave, at [hz]) read off [fine]: on the curve, in tenths of a dB. */
    fun handles(fine: List<Point>, hz: List<Float>, range: Float): List<Float> =
        hz.map { (Math.round(gainAt(fine, it) * 10f) / 10f).coerceIn(-range, range) }

    /** [points] as stored: `Hz:dB,Hz:dB,…`, two decimals. 1.5-beta4 (review): a point whose frequency rounds to the one
     *  before it (or below) is left out, so what is stored always reads back ([decode] wants them strictly rising). */
    fun encode(points: List<Point>): String {
        val out = ArrayList<String>(points.size)
        var last = Double.NEGATIVE_INFINITY
        for (p in points) {
            val hz = Math.round(p.hz * 100.0) / 100.0
            if (hz <= last) continue
            last = hz
            out += "$hz:${r2(p.db)}"
        }
        return out.joinToString(",")
    }
    private fun r2(v: Float): String = (Math.round(v * 100.0) / 100.0).toString()

    /** A stored curve back (null: anything not as [encode] writes it, out of range, unsorted or too long). */
    fun decode(s: String?, range: Float): List<Point>? {
        if (s.isNullOrEmpty() || s.length > FINE_MAX_CHARS) return null
        val parts = s.split(',')
        if (parts.size > FINE_MAX) return null
        val out = ArrayList<Point>(parts.size)
        for (p in parts) {
            val i = p.indexOf(':'); if (i <= 0) return null
            val hz = number(p.substring(0, i)) ?: return null
            val db = number(p.substring(i + 1)) ?: return null
            if (hz < F_MIN || hz > F_MAX || abs(db) > range + 0.01f) return null
            if (out.isNotEmpty() && hz <= out.last().hz) return null
            out += Point(hz, db.coerceIn(-range, range))
        }
        return out
    }

    /** A file name fit to show: no control or direction characters, at most [NAME_MAX] characters (null: nothing left). */
    fun cleanName(raw: String?): String? {
        val s = raw?.filter { c ->
            val t = Character.getType(c)
            t != Character.CONTROL.toInt() && t != Character.FORMAT.toInt() && t != Character.SURROGATE.toInt() &&
                t != Character.PRIVATE_USE.toInt() && t != Character.UNASSIGNED.toInt()
        }?.trim()
        if (s.isNullOrEmpty()) return null
        return if (s.length <= NAME_MAX) s else s.take(NAME_MAX - 1).trimEnd() + "…"
    }

    // ── the maths ──

    /** The 1/[GRID_PER_OCTAVE] octave points from [GRID_LO] to [GRID_HI]. */
    fun grid(): List<Float> {
        val n = ceil(log2(GRID_HI / GRID_LO) * GRID_PER_OCTAVE).toInt()
        return (0..n).map { i -> (GRID_LO * 2f.pow(i.toFloat() / GRID_PER_OCTAVE)).coerceAtMost(GRID_HI) }.distinct()
    }

    /** All [filters] at [hz], in dB. */
    fun responseDb(filters: List<Filter>, hz: Double): Double = filters.sumOf { filterDb(it, hz) }

    /** One filter's gain at [hz], in dB: the cookbook's biquad, its magnitude on the unit circle. */
    fun filterDb(f: Filter, hz: Double): Double {
        val a = 10.0.pow(f.db / 40.0)
        val w0 = 2 * PI * f.hz / SAMPLE_RATE
        val cw = cos(w0)
        val alpha = sin(w0) / (2 * f.q)
        val sa = 2 * sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (f.type) {
            Type.PEAK -> {
                b0 = 1 + alpha * a; b1 = -2 * cw; b2 = 1 - alpha * a
                a0 = 1 + alpha / a; a1 = -2 * cw; a2 = 1 - alpha / a
            }
            Type.LOW_SHELF -> {
                b0 = a * ((a + 1) - (a - 1) * cw + sa); b1 = 2 * a * ((a - 1) - (a + 1) * cw); b2 = a * ((a + 1) - (a - 1) * cw - sa)
                a0 = (a + 1) + (a - 1) * cw + sa; a1 = -2 * ((a - 1) + (a + 1) * cw); a2 = (a + 1) + (a - 1) * cw - sa
            }
            Type.HIGH_SHELF -> {
                b0 = a * ((a + 1) + (a - 1) * cw + sa); b1 = -2 * a * ((a - 1) + (a + 1) * cw); b2 = a * ((a + 1) + (a - 1) * cw - sa)
                a0 = (a + 1) - (a - 1) * cw + sa; a1 = 2 * ((a - 1) - (a + 1) * cw); a2 = (a + 1) - (a - 1) * cw - sa
            }
        }
        val w = 2 * PI * hz / SAMPLE_RATE
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2)
        val dr = a0 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
        return 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
    }

    /** [points] at [hz]: a straight line between points on a log frequency scale, flat beyond the ends. */
    fun gainAt(points: List<Point>, hz: Float): Float {
        if (hz <= points.first().hz) return points.first().db
        if (hz >= points.last().hz) return points.last().db
        val i = points.indexOfFirst { it.hz >= hz }
        val p0 = points[i - 1]; val p1 = points[i]
        val t = (ln(hz) - ln(p0.hz)) / (ln(p1.hz) - ln(p0.hz))
        return p0.db + t * (p1.db - p0.db)
    }
}

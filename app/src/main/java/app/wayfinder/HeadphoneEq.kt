package app.wayfinder

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.exp
import kotlin.math.ln

/**
 * 1.4 (Reddit): an equalizer for what's plugged in — wired headphones, USB audio (headsets, DACs) and Bluetooth each
 * have their own (off until chosen). Android's own DynamicsProcessing on the output mix (session 0), like the speaker
 * fix — which only plays on the speakers, so the two never stack. It follows the output: the one connected last is
 * the one Android plays to. Driven by [SpeakerTune.apply] (the device changes, the watchdog, the volume boost).
 *
 * 1.5-beta4 item 16 (GitHub D#113, H17): an EQ imported from a file ([EqImport]) becomes that output's Custom with its
 * full detail: `hpeq_<OUT>_fine` (the curve, [EqImport.encode]) and `hpeq_<OUT>_fine_name` (the file's name), plus the
 * ten points read off it in `hpeq_<OUT>_custom` (the handles). It plays while Custom is chosen; choosing a preset keeps it
 * for later. Dragging a point turns it back into a ten-point Custom, starting from those handles ([edit]).
 */
object HeadphoneEq {
    private const val TAG = "ThorHeadphoneEq"

    enum class Out(val title: String) { WIRED("Wired"), USB("USB"), BT("Bluetooth") }

    /** The ten bands' centres (Hz). */
    val FREQS = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    /** 1.5-beta3 step H1: how far a band goes up or down (dB; the curve and the help text read it). */
    const val RANGE_DB = 12f
    /** The choices, in order; "Custom" is the user's own ten bands. */
    val PRESETS: List<Pair<String, List<Float>?>> = listOf(
        "Off" to null,
        "More bass" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
        "Warm" to listOf(3f, 3f, 2f, 1f, 0f, 0f, -1f, -1f, -2f, -2f),
        "Clear voices" to listOf(-2f, -1f, 0f, 0f, 1f, 2f, 3f, 3f, 2f, 1f),
        "V-shape" to listOf(5f, 4f, 2f, 0f, -2f, -2f, 0f, 2f, 4f, 4f),
        "Custom" to null,
    )
    const val CUSTOM = 5
    private const val BANDS = 40
    private const val LIMIT_DB = -0.1f

    /** Bumped on every change — the Sound page recomposes from it. */
    var version by mutableIntStateOf(0)
        private set
    /** The output playing now (null: the speakers, or HDMI) — for the page. */
    var playing by mutableStateOf<Out?>(null)
        private set

    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("thor_audio", Context.MODE_PRIVATE) }
    fun init(ctx: Context) { if (!::app.isInitialized) app = ctx.applicationContext }

    fun preset(o: Out): Int = if (!::app.isInitialized) 0 else prefs.getInt("hpeq_${o.name}", 0).coerceIn(0, PRESETS.size - 1)
    fun custom(o: Out): List<Float> = prefs.getString("hpeq_${o.name}_custom", null)?.split(',')
        ?.mapNotNull { it.toFloatOrNull()?.coerceIn(-RANGE_DB, RANGE_DB) }?.takeIf { it.size == FREQS.size } ?: List(FREQS.size) { 0f }
    fun gains(o: Out): List<Float>? = if (preset(o) == CUSTOM) custom(o) else PRESETS[preset(o)].second

    /** The ten points' frequencies as the curve places them (31.25 Hz, then an octave each). */
    val HANDLE_HZ: List<Float> = FREQS.indices.map { 31.25f * (1 shl it) }
    /** The imported curve that plays (null: none, or another preset chosen). */
    fun fine(o: Out): List<EqImport.Point>? = if (!::app.isInitialized || preset(o) != CUSTOM) null else stored(o)
    private fun stored(o: Out): List<EqImport.Point>? = EqImport.decode(prefs.getString("hpeq_${o.name}_fine", null), RANGE_DB)
    /** The imported file's name, shown under the curve while it plays. */
    fun importedName(o: Out): String? = if (fine(o) == null) null else prefs.getString("hpeq_${o.name}_fine_name", null)
    /** fix round b4f: the file's Preamp line as it applies to the stored curve (null: the file had none). */
    private fun filePre(o: Out): Float? =
        if (prefs.contains("hpeq_${o.name}_fine_pre")) prefs.getFloat("hpeq_${o.name}_fine_pre", 0f).takeIf { it.isFinite() } else null
    /** fix round b4f (device pass B): the level an imported curve plays at, shown under it ([preampFor]); null: no import plays. */
    fun importPreamp(o: Out): Float? { val f = fine(o) ?: return null; return preampFor(bandGains(custom(o), f), filePre(o)) }
    /** fix round b4f: the curve is stored and drawn at the file's values; the level is this preamp, apart from it: the
     *  headroom for the highest band (as every curve gets, so it doesn't clip), or the file's own Preamp when that is lower.
     *  Never above 0 dB. */
    internal fun preampFor(bands: List<Float>, filePre: Float?): Float {
        val p = minOf(-(bands.maxOrNull() ?: 0f).coerceAtLeast(0f), filePre ?: 0f)
        return if (p == 0f) 0f else p   // no "-0"
    }
    /** fix round b4f (review): the file's Preamp as stored, on the curve moved by the fit's [shiftDb]. A file with none
     *  counts as 0 dB once the fit moved it up: it plays at its own level, not [shiftDb] louder (moved down, the headroom
     *  already brings it back). Null: nothing to store. */
    internal fun storedPreamp(filePre: Float?, shiftDb: Float): Float? = when {
        filePre != null && filePre.isFinite() -> filePre - shiftDb
        shiftDb > 0f -> -shiftDb
        else -> null
    }

    /** What the file picker offers: text (AutoEQ, Equalizer APO), a tar (a JamesDSP preset), and files of no known type.
     *  fix round b4i: and gzip, never imported, only so a JamesDSP backup (`.tar.gz`) can be picked and
     *  told apart ([EqImport.Problem.BACKUP]: save a preset in JamesDSP instead). */
    val PICK_TYPES = arrayOf("text/plain", "application/x-tar", "application/octet-stream", "application/gzip", "application/x-gzip")

    /** Read a picked file (off the main thread): its EQ and its name. */
    fun readPicked(ctx: Context, uri: android.net.Uri): Pair<EqImport.Result, String?> {
        val name = runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        // fix round b4i: through EqImport.readFrom (gzip told at its first two bytes, the same size cap)
        val r = runCatching { ctx.contentResolver.openInputStream(uri)?.use { EqImport.readFrom(it) } }.getOrNull()
        return (r ?: EqImport.Result(null, emptyList(), problem = EqImport.Problem.TOO_BIG)) to name
    }

    /** [r] (a file read with no problem) becomes [o]'s Custom, chosen and playing. Null: nothing usable, nothing changed. */
    fun importTo(o: Out, r: EqImport.Result, name: String?): EqImport.Fitted? {
        if (r.problem != null || r.points.isEmpty()) return null
        val f = EqImport.fit(r.points, RANGE_DB)
        // 1.5-beta4 (review): only a curve that reads back is stored (encode drops points its rounding would merge); the
        // handles are read off what was stored, so they sit on the curve that plays
        val text = EqImport.encode(f.points)
        val kept = EqImport.decode(text, RANGE_DB)?.takeIf { it.isNotEmpty() } ?: return null
        prefs.edit().putString("hpeq_${o.name}_fine", text)
            .apply { EqImport.cleanName(name)?.let { putString("hpeq_${o.name}_fine_name", it) } ?: remove("hpeq_${o.name}_fine_name") }
            // fix round b4f: the file's Preamp, on the stored curve (moved by the fit's shift, if any; review: none = 0 dB)
            .apply { storedPreamp(r.preampDb, f.shiftDb)?.let { putFloat("hpeq_${o.name}_fine_pre", it) } ?: remove("hpeq_${o.name}_fine_pre") }
            .putString("hpeq_${o.name}_custom", EqImport.handles(kept, HANDLE_HZ, RANGE_DB).joinToString(","))
            .putInt("hpeq_${o.name}", CUSTOM).apply()
        changed()
        return f
    }

    fun choose(o: Out, i: Int) {
        // Custom starts from the preset it replaces, so a small change is a small change
        if (i == CUSTOM && !prefs.contains("hpeq_${o.name}_custom")) gains(o)?.let { saveCustom(o, it) }
        prefs.edit().putInt("hpeq_${o.name}", i).apply(); changed()
    }
    /** One point moved: the curve shown (a preset, or flat when Off) becomes the Custom one, with that change. */
    fun edit(o: Out, band: Int, db: Float) {
        val base = gains(o) ?: List(FREQS.size) { 0f }
        saveCustom(o, base.toMutableList().apply { this[band] = db.coerceIn(-RANGE_DB, RANGE_DB) })
        // 1.5-beta4 item 16: shaping an imported curve makes it a ten-point Custom again (from its handles)
        prefs.edit().putInt("hpeq_${o.name}", CUSTOM).remove("hpeq_${o.name}_fine").remove("hpeq_${o.name}_fine_name")
            .remove("hpeq_${o.name}_fine_pre").apply(); changed()
    }
    private fun saveCustom(o: Out, g: List<Float>) = prefs.edit().putString("hpeq_${o.name}_custom", g.joinToString(",")).apply()
    private fun changed() { version++; SpeakerTune.apply() }

    // ── which output ────────────────────────────────────────────────────
    private fun kindOf(type: Int): Out? = when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> Out.WIRED
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> Out.USB
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> Out.BT
        else -> null
    }
    @Volatile private var lastAdded: Out? = null
    /** From the device callback: Android plays to the removable output connected last. */
    fun noteAdded(added: Array<out AudioDeviceInfo>?) {
        added?.filter { it.isSink }?.mapNotNull { kindOf(it.type) }?.lastOrNull()?.let { lastAdded = it }
    }
    /** The external output playing now, or null (the speakers — or HDMI, which isn't ours to tune). */
    fun now(ctx: Context): Out? {
        val outs = ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (outs.any { it.type == AudioDeviceInfo.TYPE_HDMI }) return null
        val kinds = outs.mapNotNull { kindOf(it.type) }.toSet()
        return lastAdded?.takeIf { it in kinds } ?: listOf(Out.USB, Out.WIRED, Out.BT).firstOrNull { it in kinds }
    }

    // ── the effect ──────────────────────────────────────────────────────
    private var fx: DynamicsProcessing? = null
    private var fxKey = ""

    /** Play [out]'s EQ (null: none) with [boost] dB carried; called under SpeakerTune's lock. Returns true if it plays. */
    fun sync(out: Out?, boost: Int): Boolean {
        if (::app.isInitialized) playing = out
        val g = out?.let { gains(it) }
        if (g == null) { release(); return false }
        // 1.5-beta4 item 16: an imported curve plays as it is, sampled at the bands' centres
        val fine = fine(out)
        val bands = bandGains(g, fine)
        val pre = if (fine != null) preampFor(bands, filePre(out)) else null   // fix round b4f: an import's own preamp
        val key = "$out ${g.joinToString(",")}${if (fine != null) " f" + fine.hashCode() + " p" + pre else ""} $boost"
        if (fx != null && key == fxKey) return true
        fun eqOf(): DynamicsProcessing.Eq = DynamicsProcessing.Eq(true, true, BANDS).also { eq ->
            for (i in 0 until BANDS) eq.setBand(i, DynamicsProcessing.EqBand(true, freqAt((i + 1f) / BANDS), bands[i]))
        }
        // headroom for the boosted bands (the limiter only catches what's left), plus the volume boost; an import: its preamp
        val top = g.maxOrNull() ?: 0f
        val gain = boost + (pre ?: -top.coerceAtLeast(0f))
        // 1.4 (review): the same output and boost (a curve being dragged) → into the running effect, no dropout
        val running = fx
        if (running != null && fxKey.startsWith("$out ") && fxKey.endsWith(" $boost") &&
            runCatching { running.setPreEqAllChannelsTo(eqOf()); running.setInputGainAllChannelsTo(gain) }.isSuccess) {
            fxKey = key; return true
        }
        release()
        fx = runCatching {
            val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, BANDS, false, 0, false, 0, true).setPreferredFrameDuration(10f).build()
            cfg.setPreEqAllChannelsTo(eqOf())
            cfg.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 500f, 10f, LIMIT_DB, 0f))
            cfg.setInputGainAllChannelsTo(gain)
            DynamicsProcessing(Int.MAX_VALUE, 0, cfg).also { it.enabled = true }
        }.onFailure { Log.w(TAG, "headphone EQ: $it") }.getOrNull()
        fxKey = if (fx != null) key else ""
        Log.i(TAG, "EQ for ${out.title}: ${if (fx != null) "on" else "FAILED"}")
        return fx != null
    }

    private fun release() { fx?.let { runCatching { it.enabled = false; it.release() } }; fx = null; fxKey = "" }

    /** The audio server dropped it (restart): the watchdog rebuilds. */
    fun dead(): Boolean = fx != null && !runCatching { fx!!.enabled && fx!!.hasControl() }.getOrDefault(false)
    fun drop() = release()
    /** Carrying the volume boost right now (for the boost's status line). */
    fun active(): Boolean = fx != null
    fun hasControl(): Boolean = fx?.let { runCatching { it.hasControl() }.getOrDefault(false) } ?: false

    private fun freqAt(t: Float): Float = exp(ln(25f) + t * (ln(20000f) - ln(25f)))

    /**
     * 1.5-beta4 (review): what the [BANDS] bands play, as the curve draws an import. Android's DynamicsProcessing pre-EQ
     * (AOSP libdynproc, DPFrequency) gives every frequency up to a band's cutoff, its upper edge, that band's gain: steps,
     * no blending between bands. [bands] as [bandGains] makes them; [from] .. [to] in points ([pointAt]). The corners of
     * that staircase, left to right (the first band from [from], the last one on to [to]).
     */
    internal fun playedSteps(bands: List<Float>, from: Float, to: Float): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(2 * BANDS + 2)
        var left = from
        for (i in 0 until BANDS) {
            val right = if (i == BANDS - 1) to else pointAt(freqAt((i + 1f) / BANDS)).coerceIn(from, to)
            if (right > left) { out += left to bands[i]; out += right to bands[i]; left = right }
        }
        return out
    }
    /** The gain [playedSteps] draws at [hz] (the first band whose cutoff is at or above it; past the last: the last). */
    internal fun playedAt(bands: List<Float>, hz: Float): Float =
        bands[(0 until BANDS).firstOrNull { hz <= freqAt((it + 1f) / BANDS) } ?: (BANDS - 1)]

    /** The [BANDS] gains that play: [fine] read at each band's centre when there is one, else the ten points' [curve]. */
    internal fun bandGains(g: List<Float>, fine: List<EqImport.Point>?): List<Float> = (0 until BANDS).map { i ->
        val c = kotlin.math.sqrt(freqAt(i.toFloat() / BANDS) * freqAt((i + 1f) / BANDS))
        if (fine != null) EqImport.gainAt(fine, c) else curve(g, pointAt(c))
    }

    /** A frequency as a position among the points (they're an octave apart: 0 = 31 Hz … 9 = 16 kHz). */
    private fun pointAt(f: Float): Float = ln(f / 31.25f) / ln(2f)

    /** The curve at [t] (in points): a smooth line through them that never overshoots (monotone cubic — a raised
     *  point doesn't dip its neighbours), flat beyond the ends. The same curve the EQ page draws. */
    fun curve(g: List<Float>, t: Float): Float {
        val last = g.size - 1
        if (t <= 0f) return g.first()
        if (t >= last) return g.last()
        val d = FloatArray(last) { g[it + 1] - g[it] }
        val m = FloatArray(g.size) { k -> if (k == 0 || k == last || d[k - 1] * d[k] <= 0f) 0f else (d[k - 1] + d[k]) / 2f }
        for (k in 0 until last) {
            if (d[k] == 0f) { m[k] = 0f; m[k + 1] = 0f; continue }
            val a = m[k] / d[k]; val b = m[k + 1] / d[k]; val s = a * a + b * b
            if (s > 9f) { val r = 3f / kotlin.math.sqrt(s); m[k] = r * a * d[k]; m[k + 1] = r * b * d[k] }
        }
        val i = t.toInt(); val u = t - i
        val h00 = 2 * u * u * u - 3 * u * u + 1; val h10 = u * u * u - 2 * u * u + u
        val h01 = -2 * u * u * u + 3 * u * u; val h11 = u * u * u - u * u
        return h00 * g[i] + h10 * m[i] + h01 * g[i + 1] + h11 * m[i + 1]
    }
}

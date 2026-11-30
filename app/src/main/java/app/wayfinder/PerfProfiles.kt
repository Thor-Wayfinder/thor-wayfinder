package app.wayfinder

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.util.concurrent.Executors

/** AYN's performance modes (`persist.vendor.debug.mode`). Ordered by demand: the most demanding of the apps on screen
 *  wins. Stored by name (an unknown name — an older Eco level — reads back as "Usual"). */
enum class PerfMode(val value: Int, val label: String) {
    STANDARD(0, "Standard"), MEDIUM(1, "Medium"), HIGH(2, "High");
    companion object {
        val ayn = listOf(STANDARD, MEDIUM, HIGH)
        /** AYN's own mode for a performance_mode value. */
        fun ofAyn(v: Int) = ayn.firstOrNull { it.value == v }
    }
}

/** AYN's fan modes (`Settings.System fan_mode`). */
enum class FanMode(val value: Int, val label: String) { OFF(0, "Off"), QUIET(1, "Quiet"), SMART(4, "Smart"), SPORTS(5, "Sports"),
    /** 1.3: AYN's own curve (Settings → fan speed control curve; opened by the "Fan curve" tile). */
    CUSTOM(6, "Custom") }

/**
 * Per-app performance and fan. The apps on screen can ask for their own performance /
 * fan mode (two apps: the most demanding request wins); leaving puts back the user's own AYN
 * settings ([baseline], remembered in prefs in case we die mid-game).
 *
 * How AYN applies them (verified on a Thor, 2026-09-23):
 *  - performance: prop `persist.vendor.debug.mode` 0/1/2 (CPU / GPU minimum clocks).
 *    AYN's game assistant re-sets it from `performance_mode` on every app change, so
 *    we write both (and again shortly after, to win that race).
 *  - fan: `settings put system fan_mode` — AYN's settings app drives the fan from it.
 */
object PerfProfiles {
    private const val TAG = "ThorPerf"
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var active: Triple<Int?, Int?, Int?> = Triple(null, null, null)   // what we applied (perf, fan, Hz)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_perf", Context.MODE_PRIVATE)

    /** dev build 17 (WP9): the user's own AYN settings — what "Usual (<value>)" is for an app without its own (Game controls'
     *  Performance popup): the ones remembered while an app's are applied ([apply]'s base_*), else the current ones. Reads
     *  only; null = not known. */
    data class Usual(val perf: PerfMode?, val fan: FanMode?, val hz: Int?)
    fun usual(ctx: Context): Usual {
        val p = prefs(ctx); val cr = ctx.contentResolver
        fun sys(k: String) = runCatching { Settings.System.getInt(cr, k) }.getOrNull()
        val perf = (p.getInt("base_perf", -1).takeIf { it >= 0 } ?: sys("performance_mode"))?.let { PerfMode.ofAyn(it) }
        val fan = (p.getInt("base_fan", -1).takeIf { it >= 0 } ?: sys("fan_mode"))?.let { v -> FanMode.values().firstOrNull { it.value == v } }
        val hz = (if (p.contains("base_peak")) p.getFloat("base_peak", 60f)
            else runCatching { Settings.System.getFloat(cr, "peak_refresh_rate") }.getOrNull())?.toInt()?.takeIf { it > 0 }
        return Usual(perf, fan, hz)
    }

    /** A fan value we're writing ourselves (profiles, the fan tile), and until when — [keepCustomFan]
     *  leaves exactly that change alone (AYN's own Smart / Quiet after a performance change is not it). */
    @Volatile private var ownFan = -1
    @Volatile private var ownUntil = 0L
    fun markOwn(fan: Int) { ownFan = fan; ownUntil = SystemClock.uptimeMillis() + 4000 }

    @Volatile private var watching = false
    private var lastFan = -1; private var lastPerf = -1; private var perfAt = 0L

    /**
     * 1.3 (GitHub #10): AYN's "quick set performance and fan" link drops a Custom fan (its curve) to
     * Smart / Quiet whenever performance changes — from any tile, ours or AYN's. Custom is put
     * back: set again after the change it holds (verified 2026-09-27: High → fan 4; 6 again → kept,
     * the fan follows the curve). Once per process.
     */
    fun keepCustomFan(ctx: Context) {
        if (watching) return
        watching = true
        val cr = ctx.applicationContext.contentResolver
        fun read(k: String) = runCatching { Settings.System.getInt(cr, k) }.getOrDefault(-1)
        lastFan = read("fan_mode"); lastPerf = read("performance_mode")
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                val now = SystemClock.uptimeMillis()
                val perf = read("performance_mode"); val fan = read("fan_mode")
                if (perf != lastPerf) { lastPerf = perf; perfAt = now }
                if (fan == lastFan) return
                val was = lastFan; lastFan = fan
                val ours = fan == ownFan && now < ownUntil
                if (was == FanMode.CUSTOM.value && fan != FanMode.CUSTOM.value && now - perfAt < 3000 && !ours) {
                    Log.i(TAG, "performance change dropped the Custom fan ($fan) → Custom again")
                    worker.execute { Thread.sleep(300); PServiceBridge.exec("settings put system fan_mode ${FanMode.CUSTOM.value}") }
                }
            }
        }
        // b19 (SECURITY.md): never a log as a lambda's RESULT. R8 drops a Log.v/d/i only when nothing uses what it
        // returns, and runCatching keeps its block's last value (1.5-beta1 shipped this one); onSuccess's is discarded.
        runCatching {
            cr.registerContentObserver(Settings.System.getUriFor("fan_mode"), false, obs)
            cr.registerContentObserver(Settings.System.getUriFor("performance_mode"), false, obs)
        }.onSuccess { Log.i(TAG, "keeping a Custom fan (fan=$lastFan perf=$lastPerf)") }
            .onFailure { Log.w(TAG, "can't watch the fan: $it") }
    }

    /** 1.5-beta3 dfix (PNL-151): the fan each performance level had when the quick panel's Performance tile left it. */
    private val fanByPerf = FanByPerf(FanByPerf.KEEP_MS)

    /** 1.5-beta3 dfix (PNL-151): the quick panel's Performance tile moved [from] → [to] with the fan on [fanBefore]. AYN's own
     *  link then sets the fan for the new level (Smart at Medium and High, Quiet at Standard): a round trip Standard → Medium →
     *  High → Standard left the owner's Smart fan on Quiet, and only a Custom fan was put back ([keepCustomFan]). Each level gets
     *  back the fan it had when the tile left it, once AYN has reacted; a level not left by the tile yet keeps AYN's. */
    fun keepFanAcross(ctx: Context, from: Int, fanBefore: Int, to: Int) {
        val now = SystemClock.uptimeMillis()
        if (fanBefore >= 0) fanByPerf.left(from, fanBefore, now)
        val want = fanByPerf.fanFor(to, now) ?: return
        if (Tuners.ownsFanAndHz(ctx)) return   // Pulse drives the fan: never written by us (D-13)
        val cr = ctx.applicationContext.contentResolver
        worker.execute {
            Thread.sleep(FanByPerf.AYN_REACTS_MS)
            repeat(FanByPerf.TRIES) {
                if (Settings.System.getInt(cr, "performance_mode", -1) != to) return@execute   // moved on meanwhile
                if (Settings.System.getInt(cr, "fan_mode", -1) == want) return@execute
                markOwn(want)
                PServiceBridge.exec("settings put system fan_mode $want")
                Log.i(TAG, "performance $from → $to: the fan this level had ($want) again")
                Thread.sleep(FanByPerf.RETRY_MS)
            }
        }
    }

    /** Something else changed the mode behind our back (the lid heat guard): apply again next time. */
    fun forget() { active = Triple(-1, -1, -1) }

    /** "Keep for this game" in the panel: the values from BEFORE the user changed them there are
     *  their usual ones — remembered now if no override has recorded them yet. */
    fun setBaselineIfMissing(ctx: Context, perf: Int, fan: Int, minHz: Float, peakHz: Float) = worker.execute {
        val p = prefs(ctx)
        if (!p.contains("base_perf")) p.edit().putInt("base_perf", perf).putInt("base_fan", fan).commit()
        if (!p.contains("base_peak")) p.edit().putFloat("base_min", minHz).putFloat("base_peak", peakHz).commit()
    }

    /** Apply [perf]/[fan]/[hz] (null = the user's own setting). Off the main thread. */
    fun apply(ctx: Context, perf: PerfMode?, fan: FanMode?, hz: Int? = null) {
        val want = Triple(perf?.value, fan?.value, hz)
        if (want == active) return
        active = want
        worker.execute {
            val p = prefs(ctx)
            val cr = ctx.contentResolver
            // ClusterTune / Pulse installed: never write performance (AYN's Medium / High raise the CPU floors above
            // the tuner's limits); with Pulse not the fan or the refresh rate either — not even "back to the usual"
            val tuner = Tuners.installed(ctx)
            val pulse = tuner == "Pulse"
            // Remember the user's own values the moment an override starts.
            // Both, even for a performance-only override: AYN's perf→fan link can move the fan.
            if ((want.first != null || want.second != null) && !p.contains("base_perf"))
                p.edit().putInt("base_perf", Settings.System.getInt(cr, "performance_mode", 0))
                    .putInt("base_fan", Settings.System.getInt(cr, "fan_mode", 4)).commit()
            // with a tuner, the user's mode is only put back if the mode in force is one WE set (before the tuner came)
            val ours = p.getBoolean("perf_ours", false)
            if (tuner != null && !ours) p.edit().remove("base_perf").apply()
            if (pulse) p.edit().remove("base_fan").remove("base_min").remove("base_peak").apply()
            // refresh rate: its own baseline (min and peak: "adaptive" is min 60 / peak 120)
            if (want.third != null && !pulse && !p.contains("base_peak"))
                p.edit().putFloat("base_min", runCatching { Settings.System.getFloat(cr, "min_refresh_rate", 60f) }.getOrDefault(60f))
                    .putFloat("base_peak", runCatching { Settings.System.getFloat(cr, "peak_refresh_rate", 60f) }.getOrDefault(60f)).commit()
            if (want.third != null && !pulse) PServiceBridge.exec("settings put system min_refresh_rate ${want.third}.0; settings put system peak_refresh_rate ${want.third}.0")
            else if (p.contains("base_peak")) {
                PServiceBridge.exec("settings put system min_refresh_rate ${p.getFloat("base_min", 60f)}; settings put system peak_refresh_rate ${p.getFloat("base_peak", 60f)}")
                p.edit().remove("base_min").remove("base_peak").apply()
            }
            val perfV = if (tuner != null) (if (ours) p.getInt("base_perf", -1).takeIf { it >= 0 } else null)
                else want.first ?: p.getInt("base_perf", -1).takeIf { it >= 0 }
            val fanV = if (pulse) null else want.second ?: p.getInt("base_fan", -1).takeIf { it >= 0 }
            // AYN links them: the performance SETTING changing to Standard makes AYN set the
            // fan to Quiet (its "quick set performance and fan" option, on by default —
            // verified 2026-09-23). So performance first, let AYN react, THEN the fan, and
            // check the fan stuck.
            val perfChanges = perfV != null && Settings.System.getInt(cr, "performance_mode", -1) != perfV
            perfV?.let { PServiceBridge.exec("settings put system performance_mode $it; setprop persist.vendor.debug.mode $it") }
            if (perfV != null || tuner != null) p.edit().putBoolean("perf_ours", tuner == null && want.first != null).apply()
            if (tuner != null && ours) p.edit().remove("base_perf").apply()
            if (fanV != null) {
                if (perfChanges) Thread.sleep(1200)
                repeat(3) {
                    if (Settings.System.getInt(cr, "fan_mode", -1) == fanV) return@repeat
                    markOwn(fanV)   // ours: not "AYN dropped the Custom fan"
                    PServiceBridge.exec("settings put system fan_mode $fanV")
                    Thread.sleep(700)
                }
            }
            if (want.first == null && want.second == null) p.edit().remove("base_perf").remove("base_fan").apply()
            Log.d(TAG, "applied perf=${want.first ?: "user($perfV)"} fan=${want.second ?: "user($fanV)"} hz=${want.third ?: "user"}")
            // AYN's assistant re-applies its own performance value on app changes.
            val wantPerf = want.first
            if (wantPerf != null && tuner == null) {
                Thread.sleep(1500)
                if (active == want) PServiceBridge.exec("setprop persist.vendor.debug.mode $wantPerf")
            }
        }
    }

    /** Service start: undo a leftover override (we may have died mid-game). */
    fun restoreIfLeftOver(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("base_perf") || p.contains("base_fan") || p.contains("base_peak")) { forget(); apply(ctx, null, null, null) }
    }
}

/** 1.5-beta3 dfix (PNL-151): the fan ([FanMode] value) each performance level had when the quick panel's tile left it, for a
 *  while ([keepMs]): the tile's round trip gives each level its fan back, whatever AYN's link set meanwhile. Pure
 *  (DfixOverlaysTest). */
internal class FanByPerf(private val keepMs: Long) {
    private val at = HashMap<Int, Pair<Int, Long>>()
    /** The tile left level [perf] at [now] with the fan on [fan]. */
    @Synchronized fun left(perf: Int, fan: Int, now: Long) { at[perf] = fan to now }
    /** The fan level [perf] had, if the tile left it less than [keepMs] ago; null: AYN's choice stays. */
    @Synchronized fun fanFor(perf: Int, now: Long): Int? = at[perf]?.takeIf { now - it.second in 0..keepMs }?.first

    companion object {
        /** A round trip of the tile (three presses, maybe a look at the game between them) fits well within this. */
        const val KEEP_MS = 5 * 60_000L
        /** AYN's link sets its fan this long after the level changes (PerfProfiles.apply waits 1.2 s for the same). */
        const val AYN_REACTS_MS = 1500L
        const val TRIES = 3
        const val RETRY_MS = 700L
    }
}

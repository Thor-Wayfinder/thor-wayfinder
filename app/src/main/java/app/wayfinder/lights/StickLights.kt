package app.wayfinder.lights

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.Settings
import android.system.Os
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import kotlin.math.PI

/** What the stick lights do. AYN = leave AYN's own setting alone (the default). Build 18 (B19, MORE-D13): its label "AYN's own"
 *  (was "AYN default"; stored by its name, so nothing stored changes). */
enum class LightMode(val label: String) {
    AYN("AYN's own"), OFF("Off"), STATIC("Colour"), BREATHING("Breathing"),
    STROBE("Strobe"), SPECTRUM("Spectrum"), SCREEN("Screen colour"),
}

/**
 * A stick-light profile. [left]/[right] are colours (ARGB); [speed] scales animation
 * (0.5 slow · 1 normal · 2 fast); [brightness] 0..1.
 */
data class LightProfile(
    val mode: LightMode = LightMode.AYN,
    val left: Int = 0xFF2BE0D8.toInt(),
    val right: Int = 0xFF2BE0D8.toInt(),
    val speed: Float = 1f,
    val brightness: Float = 1f,
    /** 1.3 (GitHub #15): Screen colour — each stick its own side (left ring = left half, right = right half). */
    val split: Boolean = false,
    /** 1.3 (GitHub #33): Screen colour from 0 the controller's screen · 1 the top screen · 2 the bottom screen. */
    val screenFrom: Int = 0,
    /** 1.4 (Reddit): dim and brighten with the screens ([brightness] = with the screens at full). 1.5-beta4 (b4l,
     *  2026-12-04): on for a profile made from the defaults (a new install: [LightSettings.read] with nothing stored); a
     *  stored profile keeps its own ("follow" is always written; one stored before 1.4, without it, reads off: [fromJson]). */
    val followScreen: Boolean = true,
    /** Build 18 (GitHub #82): Spectrum — both rings the same hue as it cycles (false: opposite hues). */
    val together: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("mode", mode.name).put("left", left).put("right", right)
        .put("speed", speed.toDouble()).put("brightness", brightness.toDouble()).put("split", split).put("from", screenFrom)
        .put("follow", followScreen).put("together", together)

    companion object {
        fun fromJson(o: JSONObject?): LightProfile? = o?.let {
            runCatching {
                LightProfile(
                    LightMode.valueOf(it.optString("mode", "AYN")), it.optInt("left", 0xFF2BE0D8.toInt()),
                    it.optInt("right", 0xFF2BE0D8.toInt()), it.optDouble("speed", 1.0).toFloat(),
                    it.optDouble("brightness", 1.0).toFloat(), it.optBoolean("split", false), it.optInt("from", 0).coerceIn(0, 2),
                    it.optBoolean("follow", false), it.optBoolean("together", false),   // (no "follow": stored before 1.4, off)
                )
            }.getOrNull()
        }
    }
}

/**
 * b18p (GitHub #109): the stick lights' nodes Wayfinder drives — the stock Thor's SN3112 drivers, one per ring — and the rule
 * that says they're there (pure: StickLightsTest). LineageOS's Thor build drives the rings through other nodes
 * (`/sys/class/leds/left:stick:0..3`, …): the LED class's backend (LedLights.kt), looked for only when these aren't there.
 */
internal object LightNodes {
    val SIDES = listOf("/sys/class/sn3112l/led", "/sys/class/sn3112r/led")
    /** Each ring's brightness node exists (a stock Thor has both; before b18p only the left one was looked for). */
    fun present(exists: (String) -> Boolean): Boolean = SIDES.all { exists("$it/brightness") }
}

/**
 * b18p (GitHub #109, LED class): what drives the rings — (a) the stock Thor's SN3112 nodes (StickLights' code, as it was) or
 * (b) the standard LED class's stick LEDs ([LedWriter]). Lights thread only.
 */
private interface RingBackend {
    /** The left ring [left], the right one [right] (ARGB), at [level] 0..1. */
    fun write(left: Int, right: Int, level: Float)
    /** The rings on (the next write sends everything) or off. */
    fun enable(on: Boolean)
    /** "AYN's own": the system's own lights back. */
    fun restore(ctx: Context)
    /** The nodes whose write times show a write by the system after a wake. */
    val watched: List<File>
    /** An effect's frame, in ms. */
    val frameMs: Long
}

/**
 * Drives the Thor's stick RGB rings. They're SN3112 LED drivers exposed in sysfs,
 * world-writable: `enable` takes "1"/"0", `brightness` takes "1-R:G:B" (zone 1 = the
 * ring). So no root is needed. Effects run on their own thread at ~30 fps; "Screen
 * colour" follows the average colour of the game's screen a few times a second
 * (sampled by [screenSampler], supplied by the service). AYN mode puts back exactly
 * what AYN's own settings say, and Wayfinder then stays out of the way.
 * b18p (GitHub #109, LED class): without the SN3112 nodes, the standard LED class's stick LEDs (LineageOS's Thor build) —
 * written directly when the system lets the app, else the page says they're locked (no root path: a root command per frame
 * isn't acceptable).
 */
object StickLights {
    /** Follow the screens' brightness: how often the rings read it; 1.5-beta3 step H0 (HELP_OVERHAUL_PLAN 2.4): a named constant, so the help text reads it (never typed). */
    const val FOLLOW_MS = 2_000L
    private const val TAG = "ThorLights"
    private val SIDES = LightNodes.SIDES

    // b18p (GitHub #109): made on the first apply with the rings' nodes there — a system without them never starts it
    private val thread by lazy { HandlerThread("ThorLights").apply { start() } }
    private val h by lazy { Handler(thread.looper) }
    @Volatile private var profile: LightProfile = LightProfile()
    @Volatile private var touched = false          // have we changed the LEDs since AYN last set them?
    private var start = 0L
    @Volatile private var screenColor: Int = Color.WHITE

    /** The game's screen colour — (whole screen, left half, right half) — or null (set by the service). */
    @Volatile var screenSampler: (() -> IntArray?)? = null
    /** Which screen the Screen colour comes from (the profile's [LightProfile.screenFrom]). */
    val screenFrom: Int get() = profile.screenFrom
    /** Called when Screen colour stops (the service stops its sampler). */
    @Volatile var screenStop: (() -> Unit)? = null
    /** What the rings fade toward (the latest screen colour); [screenColor] is what they show. */
    @Volatile private var screenTarget: Int = Color.WHITE
    /** The right ring's, when each stick follows its own side ([LightProfile.split]). */
    @Volatile private var screenTargetR: Int = Color.WHITE
    @Volatile private var screenColorR: Int = Color.WHITE

    // ── b18p (GitHub #109, LED class): what drives the rings ──────────
    /** (a) the stock Thor's SN3112 nodes: the code below, as it was ([sn3112Write], [sn3112Enable], [sn3112Restore]). */
    private val sn3112 = object : RingBackend {
        override fun write(left: Int, right: Int, level: Float) = sn3112Write(left, right, level)
        override fun enable(on: Boolean) = sn3112Enable(on)
        override fun restore(ctx: Context) = sn3112Restore(ctx)
        override val watched: List<File> get() = NODES
        override val frameMs: Long get() = 33L
    }
    /** What drives the rings: [sn3112], or (b) the LED class's [leds] ([ledBackend]). */
    @Volatile private var backend: RingBackend = sn3112
    @Volatile private var leds: LedWriter? = null
    /** The LED class refused a write once: the next look doesn't count on writing it. */
    @Volatile private var ledDirectRefused = false
    /** LED writes failed in a row (a value the nodes didn't take): ten stop the effects, as a node gone does. */
    private var ledFails = 0
    /** The rings were found but this system doesn't let Wayfinder change them (the LED class, not writable by the app). The
     *  page says so; Compose state, so an open page follows a first write refused. */
    var locked by mutableStateOf(false)
        private set

    /**
     * b18p (GitHub #109): the rings' nodes are there and Wayfinder may drive them ([detect]). Without them no effect runs and
     * nothing is written — no lights thread, no frames, no screen sampling — and Stick lights says so ([locked]: found but
     * locked). Looked for when first asked, on [recheck] (the page, on open), and again on each apply or wake while missing
     * (a few file checks).
     */
    @Volatile var available: Boolean = detect()
        private set

    /** b18p (#109): look for the rings' nodes now; true = there (and Wayfinder may drive them). */
    fun recheck(): Boolean {
        val now = detect()
        if (now != available) Log.i(TAG, if (now) "stick-light nodes found" else if (locked) "stick lights locked: effects off"
            else "no stick-light nodes: effects off")
        available = now
        return now
    }

    /**
     * b18p (GitHub #109, LED class): which backend drives the rings ([LightBackends.pick]) — the SN3112 nodes first, untouched;
     * else the LED class's stick LEDs ([LedScan]): written directly when the app may ([LightBackends.writable]), else found
     * but [locked]. A writer already driving the same LEDs is kept (its "before" copy with it). True = the rings can be driven.
     */
    private fun detect(): Boolean {
        if (LightNodes.present { File(it).exists() }) {
            backend = sn3112; leds = null
            if (locked) locked = false
            return true
        }
        val rings = LedScan.find(File(LedNames.ROOT))
        val kind = LightBackends.pick(false, rings, LightBackends.writable(rings) && !ledDirectRefused)
        val lock = kind == LightBackends.Kind.LEDS_LOCKED
        if (locked != lock) locked = lock
        if (kind != LightBackends.Kind.LEDS) { backend = sn3112; leds = null; return false }
        val cur = leds
        if (cur == null || cur.rings != rings || cur.refused) {
            val w = LedWriter(rings, LedFiles)
            leds = w; backend = ledBackend(w)
            Log.i(TAG, "stick LEDs (${rings[0].size} + ${rings[1].size}): written directly")
        }
        return true
    }

    /** (b) the LED class's stick LEDs: `enable` off = every LED dark, on = the next write sends everything. */
    private fun ledBackend(w: LedWriter) = object : RingBackend {
        override fun write(left: Int, right: Int, level: Float) = done(w, w.write(left, right, level))
        override fun enable(on: Boolean) {
            if (on) w.forget() else done(w, w.off())
            ringsOn = on
        }
        override fun restore(ctx: Context) {
            done(w, w.restore()); ringsOn = null
            Log.d(TAG, "restored the system's lights")
        }
        override val watched: List<File> get() = w.files
        override val frameMs: Long get() = 33L
    }

    /** After an LED write (lights thread): our write's time; or every loop stopped — a node gone, or the writes refused. */
    private fun done(w: LedWriter, r: LedIo.Result) {
        if (w.directRefused) ledDirectRefused = true
        if (r != LedIo.Result.FAILED) ledFails = 0
        when (r) {
            LedIo.Result.OK -> ours(w.files)
            LedIo.Result.SAME -> {}
            LedIo.Result.GONE -> { w.forget(); gone() }
            LedIo.Result.REFUSED -> {
                gone("stick LEDs found, but this system doesn't let Wayfinder write them: effects off")
                locked = true
            }
            LedIo.Result.FAILED -> if (++ledFails >= 10) { ledFails = 0; w.forget(); gone("stick LEDs don't take Wayfinder's writes: effects off") }
        }
    }

    /** Screen off: stop animating (no LED writes while the Thor sleeps). */
    fun pause() {
        if (!available) return                         // b18p (#109): nothing runs without the nodes
        h.post {
            h.removeCallbacks(frame); h.removeCallbacks(sample); h.removeCallbacks(follow); h.removeCallbacks(watchAyn)
            h.removeCallbacks(blinkTick)               // 1.5-beta4 (D#154): the alert writes nothing while the Thor sleeps
            h.removeCallbacks(syncTick)                // 1.5-beta4: AYN's keys are never written asleep (AYN would light the rings)
            paused = true; ringsOn = null; watchUntil = 0L
        }
    }

    /** Screen on again: pick the effect back up. */
    fun resume(ctx: Context) {
        if (!available && !recheck()) { paused = false; return }   // b18p (#109): nothing to pick up — the next apply, if they come
        h.post { resumeNow(ctx) }
    }

    private fun resumeNow(ctx: Context) {
        if (!paused) return
        paused = false
        ringsOn = null
        syncSent = null                 // 1.5-beta4: AYN's keys looked at again once the look settles (changed in AYN's settings?)
        // build 18 (GitHub #64): ours again as soon as a node shows a write that isn't ours (AYN's, at wake), not 1.5 s later.
        // 1.5-beta4 (D#154): and during the low battery alert, whatever the profile (AYN's own included). 1.5-beta4 (12-04h):
        // every mode but AYN's own (Screen colour holding still wrote nothing until 1.5 s), started before our writes so they
        // are known as ours
        val p = wanted ?: profile
        if (p.mode != LightMode.AYN || blink.running) watchFor(RingWatch.WAKE_MS)
        reapply(ctx)
        // 1.5-beta4 (D#154): every wake begins with a burst
        h.post { if (blink.running && !paused) showAlert(blink.wake(SystemClock.uptimeMillis())) }
        // 1.4 (GitHub #64): AYN's own software writes the rings when the Thor wakes (after us, sometimes) — ours again
        // (build 18: the fallback, if the nodes' times don't tell)
        h.postDelayed({ if (!paused && (profile.mode != LightMode.AYN || blink.running)) reapply(ctx) }, 1500)
        h.postDelayed({ if (!paused && (profile.mode != LightMode.AYN || blink.running)) reapply(ctx) }, 4000)
    }

    /** Write the current profile again, whatever we think the LEDs show. */
    private fun reapply(ctx: Context) {
        val p = wanted ?: profile        // build 18: a change still on its way is the current one
        profile = p.copy(speed = -1f)   // never equal: a fresh apply
        ringsOn = null                  // and `enable` written again (it also forgets what the rings were last sent)
        // AYN mode: AYN's lights are put back only if Wayfinder had changed them (review: untouched stays untouched)
        if (p.mode != LightMode.AYN) touched = true
        apply(ctx, p)
        // 1.5-beta4 (D#154): the alert on top shows again, its timing kept (AYN's write at wake hid it)
        if (blink.running) h.post { if (alertShowing()) showAlert(blink.rewrite(SystemClock.uptimeMillis())) }
    }
    @Volatile private var paused = false

    /**
     * Build 18 (GitHub #64): the profile last asked for. The lights thread applies only the latest — a wheel steered by
     * the stick asks every frame, and one runnable per ask had the thread walk through old colours behind the stick.
     */
    @Volatile private var wanted: LightProfile? = null
    /** Build 18: what `enable` was last set to by us (null = unknown: written again). Lights thread only. */
    private var ringsOn: Boolean? = null

    private val applyLatest = Runnable {
        val p = wanted ?: return@Runnable
        val ctx = appCtx ?: return@Runnable
        // 1.5-beta4 (D#154): the process ended during an alert: the rings are put back once, AYN's own included
        if (!stateRead) { stateRead = true; if (alertWroteBefore(ctx)) { touched = true; profile = profile.copy(speed = -1f); if (!blink.running) alertWrote(false) } }
        // 1.5-beta4: AYN's keys still hold Wayfinder's look (the process ended while it drove the rings): AYN's own puts them back
        if (p.mode == LightMode.AYN && !touched && aynKept(ctx)) { touched = true; profile = profile.copy(speed = -1f) }
        if (paused) { profile = p; return@Runnable }   // applied on resume
        // 1.5-beta4 (D#154): the alert on top: what's wanted is kept and shows at its end (an app or game change included)
        if (alertShowing()) { profile = p; touched = true; takeOver(); return@Runnable }
        if (p == profile && touched) return@Runnable
        profile = p
        h.removeCallbacks(frame); h.removeCallbacks(sample); h.removeCallbacks(follow)
        if (p.followScreen) h.post(follow)
        if (p.mode != LightMode.SCREEN) screenStop?.invoke()
        start = SystemClock.uptimeMillis()
        when (p.mode) {
            LightMode.AYN -> if (touched) { restoreAyn(ctx); touched = false }
            LightMode.OFF -> { enable(false); touched = true }      // always written: it's what ends AYN's flash at wake
            LightMode.STATIC -> { if (ringsOn != true) enable(true); write(p.left, p.right, lvl(p)); touched = true }
            else -> {
                enable(true); touched = true
                if (p.mode == LightMode.SCREEN) h.post(sample)
                h.post(frame)
            }
        }
        if (p.mode != LightMode.AYN) syncSoon()                    // 1.5-beta4: AYN's keys follow once the look settles
    }

    /** Apply [asked] (animations keep running until another profile or AYN mode). */
    fun apply(ctx: Context, asked: LightProfile) {
        // 1.4: stick lights turned off in Features = AYN's own lights, untouched
        val p = if (app.wayfinder.Features.lights) asked else LightProfile(mode = LightMode.AYN)
        appCtx = ctx.applicationContext
        wanted = p
        if (!available && !recheck()) return   // b18p (GitHub #109): no rings' nodes — nothing runs or writes (kept for if they come)
        h.removeCallbacks(applyLatest); h.post(applyLatest)   // latest wins
    }

    // ── animation ───────────────────────────────────────────────────────
    private val frame = object : Runnable {
        override fun run() {
            if (!available) return                     // b18p (#109): the nodes went — the loop ends
            val p = profile
            val t = (SystemClock.uptimeMillis() - start) / 1000f * p.speed
            when (p.mode) {
                LightMode.BREATHING -> {
                    val k = (0.5f - 0.5f * kotlin.math.cos(2 * PI.toFloat() * t / 3f)).coerceIn(0.03f, 1f)
                    write(p.left, p.right, lvl(p) * k)
                }
                LightMode.STROBE -> {
                    val on = ((t * 4f).toInt() % 2) == 0
                    write(p.left, p.right, if (on) lvl(p) else 0f)
                }
                LightMode.SPECTRUM -> {
                    val hue = (t * 60f) % 360f
                    write(hsv(hue), hsv(if (p.together) hue else (hue + 180f) % 360f), lvl(p))   // build 18 (GitHub #82)
                }
                LightMode.SCREEN -> {
                    // Glide toward the latest screen colour (~0.1 s time constant at 30 fps):
                    // smooth, but close behind the picture.
                    screenColor = blend(screenColor, screenTarget, 0.28f)
                    screenColorR = blend(screenColorR, screenTargetR, 0.28f)
                    write(screenColor, if (p.split) screenColorR else screenColor, lvl(p))
                }
                else -> return
            }
            h.postDelayed(this, backend.frameMs)
        }
    }

    private val sample = object : Runnable {
        override fun run() {
            if (!available || profile.mode != LightMode.SCREEN) return     // b18p (#109): no nodes, no screen sampling
            screenSampler?.invoke()?.takeIf { it.size >= 3 }?.let { c ->
                if (profile.split) { screenTarget = vivid(c[1]); screenTargetR = vivid(c[2]) }
                else { screenTarget = vivid(c[0]); screenTargetR = screenTarget }
            }
            h.postDelayed(this, 60)   // the root sampler streams ~12 colours/s (fallback: a11y, ~3/s)
        }
    }

    // ── 1.4 (Reddit): follow the screens' brightness ─────────────────────
    @Volatile private var appCtx: Context? = null
    /** The brighter lit screen's level, on the eye's scale (0.05..1). */
    @Volatile private var screenFactor = 1f
    private fun lvl(p: LightProfile) = if (p.followScreen) p.brightness * screenFactor else p.brightness

    /** Every 2 s: the screens' levels (the root input helper answers in milliseconds). */
    private val follow = object : Runnable {
        override fun run() {
            val p = profile; val ctx = appCtx ?: return
            if (paused || !p.followScreen || p.mode == LightMode.AYN || p.mode == LightMode.OFF) return
            val ids = listOf(0) + listOfNotNull(app.wayfinder.ForegroundAppService.bottomDisplayId)   // D-18: never a TV
            app.wayfinder.ScreenLevels.readAsync(ctx, ids) { m -> h.post {
                // a screen Wayfinder turned off doesn't count (1 = bottom off, 2 = top off)
                val off = when (app.wayfinder.ForegroundAppService.screenMode()) { 1 -> ids.drop(1); 2 -> listOf(0); else -> emptyList() }
                val f = (m.filterKeys { it !in off }.values.maxOrNull()?.let { kotlin.math.sqrt(it) } ?: return@post).coerceIn(0.05f, 1f)
                if (kotlin.math.abs(f - screenFactor) < 0.01f) return@post
                screenFactor = f
                Log.i(TAG, "rings follow the screens: ${(f * 100).toInt()} %")
                val now = profile
                if (!paused && now.followScreen && now.mode == LightMode.STATIC && !alertShowing()) write(now.left, now.right, lvl(now))
                if (!paused && now.followScreen) syncSoon()        // 1.5-beta4: AYN's keys at the new level too
            } }
            h.postDelayed(this, FOLLOW_MS)
        }
    }

    // ── build 18 (GitHub #64): AYN's write at wake, seen in the nodes' times ──
    private val NODES = SIDES.flatMap { listOf(File(it, "enable"), File(it, "brightness")) }
    /** 1.5-beta4 (12-04h): each watched node's write time last known (ours, or one already answered), in ns. A wall-clock
     *  compare ("newer than our last write + 50 ms") missed AYN's write at wake: Android's java.io File.lastModified()
     *  keeps whole seconds (its stat's st_mtime), so a write in the same second as ours looked old (the 12-04f probe: 1
     *  wake in 3, the rings bright until the 1.5 s rewrite; another caught only as AYN's second write crossed into the
     *  next second). Os.stat's st_mtim keeps the kernel's tick (4 ms). Lights thread only. */
    private val seenAt = HashMap<String, Long>()
    private var watchUntil = 0L
    private var watchFixes = 0

    /** A node's last write time in ns, to the kernel's tick (0 = not there). */
    private fun writtenAt(f: File): Long =
        runCatching { Os.stat(f.path).st_mtim.let { it.tv_sec * 1_000_000_000L + it.tv_nsec } }.getOrDefault(0L)

    private fun watching() = watchUntil != 0L && SystemClock.uptimeMillis() <= watchUntil

    /** Watch the rings' nodes [ms] more: a watch already running is extended (what it knows kept), else every node's time
     *  now is the start. */
    private fun watchFor(ms: Long) {
        if (!watching()) { seenAt.clear(); backend.watched.forEach { seenAt[it.path] = writtenAt(it) }; watchFixes = 0 }
        watchUntil = maxOf(watchUntil, SystemClock.uptimeMillis() + ms)
        h.removeCallbacks(watchAyn); h.postDelayed(watchAyn, RingWatch.POLL_MS)
    }

    /** Our own writes to [files]: their new times are ours (looked at only while watching). */
    private fun ours(files: List<File>) { if (watching()) files.forEach { seenAt[it.path] = writtenAt(it) } }

    /**
     * Every 50 ms for 6 s after a wake, and around a write of AYN's keys ([syncTick]): a node whose write time moved and
     * isn't ours is AYN's software setting its own lights, so ours go back at once (PLAN_1.4 AD: the times move on each
     * write). Rules: RingWatch. Debug builds log each decision ("watch …", stripped from release builds with the others).
     */
    private val watchAyn = object : Runnable {
        override fun run() {
            val ctx = appCtx ?: return
            val times = backend.watched.associate { it.path to writtenAt(it) }   // b18p (#109, LED class): its nodes
            val moved = RingWatch.moved(seenAt, times)
            times.forEach { (k, t) -> seenAt.putIfAbsent(k, t) }
            val now = SystemClock.uptimeMillis()
            val d = RingWatch.decide(now, watchUntil, paused, profile.mode == LightMode.AYN, blink.running, moved.isNotEmpty(), watchFixes)
            if (app.wayfinder.BuildConfig.DEBUG) Log.d(TAG, "watch $d ${profile.mode} left ${watchUntil - now} ms, fixes $watchFixes, written [${moved.joinToString { it.removePrefix("/sys/class/") }}]")
            when (d) {
                RingWatch.Decision.STOP, RingWatch.Decision.ENOUGH -> { watchUntil = 0L; return }   // ENOUGH: the fixed rewrites carry on
                RingWatch.Decision.FIX -> {
                    moved.forEach { seenAt[it] = times.getValue(it) }
                    watchFixes++
                    Log.i(TAG, "rings written after us: ours again")
                    ringsBack(ctx)
                }
                RingWatch.Decision.WAIT -> {}
            }
            h.postDelayed(this, RingWatch.POLL_MS)
        }
    }

    /** Someone else wrote the rings: Off, Colour and the alert written again at once; an effect's next frame sends
     *  everything (its loop runs on). */
    private fun ringsBack(ctx: Context) {
        val mode = profile.mode
        if (mode == LightMode.OFF || mode == LightMode.STATIC || mode == LightMode.AYN || blink.running) reapply(ctx) else enable(true)
    }

    // ── 1.5-beta4 (12-04h): AYN's keys kept equal to the rings' look (AynSync.kt, platform notes §5) ──
    /** The keys last handed to the sync thread (the same look isn't sent again). Lights thread only. */
    private var syncSent: Map<String, String>? = null
    /** One root command at a time, never on the lights thread (a `settings put` takes a few hundred ms). */
    private val syncer by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "ThorLightsSync").apply { isDaemon = true } }
    }

    /** AYN's keys follow the look once it holds still ([AynSync.SETTLE_MS]); the stock rings only (AYN's app drives them). */
    private fun syncSoon() {
        if (backend !== sn3112) return
        h.removeCallbacks(syncTick); h.postDelayed(syncTick, AynSync.SETTLE_MS)
    }

    /** What AYN's keys should hold for [p] now; null = AYN's own lights. Effects: the colours chosen (Spectrum: its first
     *  frame), shown for one frame when AYN writes at the wake. */
    private fun syncTarget(p: LightProfile): Map<String, String>? {
        val l = lvl(p)
        return when (p.mode) {
            LightMode.AYN -> null
            LightMode.OFF -> AynSync.target(true, 0, 0, 0f)
            LightMode.STATIC -> AynSync.target(false, p.left, p.right, AynSync.level(false, l))
            LightMode.SPECTRUM -> AynSync.target(false, hsv(0f), hsv(if (p.together) 0f else 180f), AynSync.level(true, l))
            else -> AynSync.target(false, p.left, p.right, AynSync.level(true, l))
        }
    }

    /** Screen on only: a change of AYN's keys makes AYN write the rings at once, asleep too (it would light them). */
    private val syncTick = Runnable {
        val ctx = appCtx ?: return@Runnable
        if (!available || paused || backend !== sn3112 || alertShowing()) return@Runnable   // the alert's end applies again
        val target = syncTarget(profile) ?: return@Runnable
        if (target == syncSent) return@Runnable
        syncSent = target
        watchFor(RingWatch.SYNC_MS)                    // AYN's write after each key: ours again at once
        syncer.execute { syncKeys(ctx, target) }
    }

    /** Sync thread: AYN's own values kept aside the first time, then only the keys that differ written (root). */
    private fun syncKeys(ctx: Context, target: Map<String, String>) {
        if (!app.wayfinder.PServiceBridge.isAvailable()) return
        val st = ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE)
        val current = readAyn(ctx) ?: return
        val step = AynSync.step(current, AynSync.fromJson(st.getString(AYN_SAVED, null)), AynSync.fromJson(st.getString(AYN_SYNCED, null)), target)
        step.saved?.let { st.edit().putString(AYN_SAVED, AynSync.toJson(it)).commit() }
        if (step.writes.isEmpty()) { if (step.saved != null) st.edit().putString(AYN_SYNCED, AynSync.toJson(current)).commit(); return }
        val ok = app.wayfinder.PServiceBridge.exec(AynSync.command(step.writes)) != null
        val after = readAyn(ctx)
        if (after != null) st.edit().putString(AYN_SYNCED, AynSync.toJson(after)).commit()
        Log.i(TAG, "AYN's light settings follow ours: ${step.writes.joinToString { it.first }}${if (ok) "" else " (failed)"}")
        h.post { afterSync() }
    }

    /** Sync thread: "AYN's own" again: AYN's values back where Wayfinder changed them, then nothing kept. */
    private fun restoreKeys(ctx: Context) {
        val st = ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE)
        val saved = AynSync.fromJson(st.getString(AYN_SAVED, null)) ?: return
        if (!app.wayfinder.PServiceBridge.isAvailable()) return             // kept: put back at the next "AYN's own"
        val current = readAyn(ctx) ?: return
        val synced = AynSync.fromJson(st.getString(AYN_SYNCED, null))
        val writes = AynSync.restore(current, saved, synced)
        if (writes.isNotEmpty()) {
            // the bridge's answer is the command's output, failed or not: the keys read again say whether AYN's values are back
            if (app.wayfinder.PServiceBridge.exec(AynSync.command(writes)) == null) return
            val after = readAyn(ctx)
            if (after == null || !AynSync.restored(after, saved, synced)) {
                Log.w(TAG, "AYN's light settings not back yet: kept for the next time")
                h.post { afterSync() }; return
            }
        }
        st.edit().remove(AYN_SAVED).remove(AYN_SYNCED).commit()
        Log.i(TAG, "AYN's light settings back")
        if (writes.isNotEmpty()) h.post { afterSync() }
    }

    /** A key write done (AYN writes the rings): asleep meanwhile = the rings off again (now, and twice more as AYN's write may
     *  come late); else a short watch. */
    private fun afterSync() {
        if (paused) { darkAsleep.run(); h.postDelayed(darkAsleep, 300); h.postDelayed(darkAsleep, 1_000); return }
        watchFor(RingWatch.AFTER_SYNC_MS)
    }
    private val darkAsleep = Runnable { if (paused && available) enable(false) }

    /** AYN's three keys now (null = absent); null = they can't be read (the app's own read first, then root). */
    private fun readAyn(ctx: Context): Map<String, String?>? =
        runCatching { AynKeys.ALL.associateWith { Settings.System.getString(ctx.contentResolver, it) } }.getOrNull()
            ?: runCatching { AynKeys.ALL.associateWith { k -> AynSync.fromShell(app.wayfinder.PServiceBridge.exec("settings get system $k") ?: error("no root")) } }.getOrNull()

    /** AYN's own look: the values kept aside while Wayfinder's look is in AYN's keys, else the keys (the app's read only); a
     *  key changed in AYN's settings since Wayfinder's last write is AYN's new value (keys not read: the kept values). */
    private fun aynOwn(ctx: Context): Map<String, String?> {
        val keys = runCatching { AynKeys.ALL.associateWith { Settings.System.getString(ctx.contentResolver, it) } }.getOrNull()
        val st = runCatching { ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE) }.getOrNull()
        val kept = AynSync.fromJson(st?.getString(AYN_SAVED, null))
        val synced = if (keys == null) null else AynSync.fromJson(st?.getString(AYN_SYNCED, null))
        return AynSync.aynLook(keys ?: AynKeys.ALL.associateWith { null }, kept, synced)
    }

    /** AYN's keys hold Wayfinder's look (its own values are kept aside). */
    private fun aynKept(ctx: Context): Boolean =
        runCatching { ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE).contains(AYN_SAVED) }.getOrDefault(false)

    /** AYN's own values kept aside (null = none: AYN's keys are AYN's). UpgradePathTest reads it after an update. */
    internal fun aynSaved(ctx: Context): Map<String, String?>? =
        AynSync.fromJson(ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE).getString(AYN_SAVED, null))

    /** In thor_lights_state (never in a backup: a restore keeps this Thor's own AYN values): AYN's values kept aside, and
     *  what AYN's keys held after Wayfinder's last write. */
    private const val AYN_SAVED = "ayn_saved"
    private const val AYN_SYNCED = "ayn_synced"

    // ── 1.5-beta4 item 14 (GitHub D#154): the low battery alert, on top of whatever the rings show ──
    /** What the alert shows, as a clock (LightAlert.kt). Never a profile: nothing stores it (apps, games, the panel's
     *  "Lights on/off" keep `wanted`, which shows at its end). Lights thread only. */
    private val blink = AlertBlink()
    /** The alert's pure red: clean on the SN3112 (a UI red came out pink, see [drive]). */
    private const val ALERT_RED = 0xFFFF0000.toInt()
    /** "The alert wrote the rings" is kept in a file of its own (thor_lights_state, never in a backup) until they're put back. */
    private var stateRead = false
    private var stateSet = false

    /** The alert shows now (running, not held for the user's own lights). Lights thread. */
    private fun alertShowing(): Boolean = blink.running && !blink.holding(SystemClock.uptimeMillis())

    /** The battery is low (the service's LowBatteryRule): the rings blink red until [alertOff]. Never with Features › Stick
     *  lights off, nor without the rings' nodes; also on rings the user or AYN turned off. */
    fun alertOn(ctx: Context) {
        if (!app.wayfinder.Features.lights) return
        appCtx = ctx.applicationContext
        if (!available && !recheck()) return
        h.post {
            if (blink.running || !app.wayfinder.Features.lights) return@post
            Log.i(TAG, "low battery: the rings blink red")
            val s = blink.start(SystemClock.uptimeMillis())
            if (paused) return@post                    // a burst at the wake (resumeNow)
            takeOver(); showAlert(s)
        }
    }

    /** The alert ends (plugged in, the level back up, the switch or Stick lights off): the user's lights come back, once. */
    fun alertOff() {
        if (!available) return
        h.post { endAlert() }
    }

    /** The user picks lights (a lights page open, its previews, Game controls' lights pick): the alert waits for
     *  [LightAlert.HOLD_MS] so the choice shows, then comes back by itself. */
    fun holdAlert() {
        if (!available) return
        h.post {
            if (!blink.running) return@post
            val s = blink.hold(SystemClock.uptimeMillis())
            h.removeCallbacks(blinkTick)
            putBack()
            if (s.nextMs >= 0) h.postDelayed(blinkTick, s.nextMs)
        }
    }

    /** Lights thread: the effects' loops stop while the alert shows (Screen colour's sampling too). */
    private fun takeOver() {
        h.removeCallbacks(frame); h.removeCallbacks(sample); h.removeCallbacks(follow)
        if (profile.mode == LightMode.SCREEN) screenStop?.invoke()
        touched = true
    }

    private val blinkTick = Runnable {
        if (!available || paused || !blink.running) return@Runnable
        if (!app.wayfinder.Features.lights) { endAlert(); return@Runnable }   // Stick lights turned off in Features: no alert
        val now = SystemClock.uptimeMillis()
        val held = blink.holding(now)
        val s = blink.step(now)
        if (!held) takeOver()
        showAlert(s)
    }

    /** Write [s] (the Strobe way: `enable 1` once, red at the alert's level, then level 0) and ask again when it says. */
    private fun showAlert(s: AlertBlink.Step) {
        when (s.write) {
            AlertBlink.Write.RED -> {
                if (ringsOn != true) enable(true)
                write(ALERT_RED, ALERT_RED, alertLevel())
                appCtx?.let { if (!stateSet) alertWrote(true, it) }
            }
            AlertBlink.Write.DARK -> { if (ringsOn != true) enable(true); write(ALERT_RED, ALERT_RED, 0f) }
            null -> {}
        }
        h.removeCallbacks(blinkTick)
        if (s.nextMs >= 0) h.postDelayed(blinkTick, maxOf(1L, s.nextMs))
    }

    /** Full red; the follow factor when the lights underneath follow the screens; under AYN's own, AYN's brightness but at
     *  least [LightAlert.ALERT_MIN]. */
    private fun alertLevel(): Float {
        val p = profile
        val ayn = p.mode == LightMode.AYN
        val aynLevel = if (!ayn) null else appCtx?.let { c -> aynOwn(c)[AynKeys.PERCENT]?.trim()?.toFloatOrNull() }   // 1.5-beta4: AYN's own, not ours
        return LightAlert.level(ayn, aynLevel, if (!ayn && p.followScreen) screenFactor else null)
    }

    /** Lights thread: the alert ends; when it wrote the rings, what's wanted is applied once, whatever they show. */
    private fun endAlert() {
        h.removeCallbacks(blinkTick)
        if (blink.stop()) {
            if (wanted == null) wanted = LightProfile()            // nothing asked yet: AYN's own
            Log.i(TAG, "low battery alert over: the lights back")
            putBack()
        }
        appCtx?.let { if (stateSet) alertWrote(false, it) }
    }

    /** Lights thread: the rings back to what's wanted, written whatever we think they show (AYN's own: restored). */
    private fun putBack() {
        profile = (wanted ?: profile).copy(speed = -1f)
        ringsOn = null; touched = true
        applyLatest.run()
    }

    private fun alertWroteBefore(ctx: Context): Boolean =
        runCatching { ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE).getBoolean("alert_wrote", false) }.getOrDefault(false)
    private fun alertWrote(on: Boolean, ctx: Context? = appCtx) {
        stateSet = on
        ctx ?: return
        runCatching { ctx.getSharedPreferences(LIGHTS_STATE, Context.MODE_PRIVATE).edit().putBoolean("alert_wrote", on).apply() }
    }
    /** Runtime state, never in a backup (Backup.FILES): what the alert left on the rings. */
    private const val LIGHTS_STATE = "thor_lights_state"

    // ── sysfs ───────────────────────────────────────────────────────────
    private var lastWritten = arrayOf("", "")

    /** b18p (GitHub #109, LED class): the rings' writes go to the [backend] — the stock Thor's: the three below. */
    private fun write(left: Int, right: Int, level: Float) = backend.write(left, right, level)
    private fun enable(on: Boolean) = backend.enable(on)
    private fun restoreAyn(ctx: Context) = backend.restore(ctx)

    private fun sn3112Write(left: Int, right: Int, level: Float) {
        listOf(left, right).forEachIndexed { i, c ->
            val s = drive(c, level).joinToString(":", prefix = "1-")
            if (s != lastWritten[i]) {
                put("${SIDES[i]}/brightness", s); lastWritten[i] = s
                if (i == 0 && app.wayfinder.BuildConfig.DEBUG && profile.mode == LightMode.SCREEN) Log.v(TAG, "led $s")
            }
        }
    }

    private fun sn3112Enable(on: Boolean) {
        SIDES.forEach { put("$it/enable", if (on) "1" else "0") }
        lastWritten = arrayOf("", ""); ringsOn = on
    }

    /**
     * Screen colour → LED drive. On the Thor's rings even small green/blue values glow
     * visibly: a UI red (255,59,48) came out pink, still pinkish at gamma 2.2, while a pure
     * 255:0:0 is a clean red (2026-09-23). So: gamma 2.8, and channels that end up
     * nearly dark are switched fully off.
     */
    // "nearly dark" is measured against the brightest channel (it was 6/255 at any level, so a dim setting — 1 %, GitHub #44
    // — switched every channel off); a channel that stays on keeps at least one step, so the rings still glow at 1 %.
    // 1.5-beta4 (12-04h): the same arithmetic as before, now in one place (LedMath.rgb), which AYN's keys are matched to
    // (AynSync.keys)
    private fun drive(c: Int, level: Float): List<Int> = LedMath.rgb(c, 255, level).toList()

    private fun put(path: String, value: String) {
        if (!available) return                         // b18p (GitHub #109)
        try { File(path).writeText(value); if (watchUntil != 0L) ours(listOf(File(path))) }
        catch (e: Exception) {
            // b18p (#109): the node isn't there (gone, or never was) — every effect stops at once, said once; any other
            // failure (a refused write) is logged as before
            if (!File(path).exists()) gone() else Log.w(TAG, "write $path: ${e.message}")
        }
    }

    /** b18p (GitHub #109): a ring's node went missing while Wayfinder drove the rings (lights thread) — the frames, the screen
     *  sampling, the wake watch and the screens' levels stop; nothing more is written until [recheck] finds them again. */
    private fun gone(why: String = "no stick-light nodes: effects off") {
        if (!available) return
        available = false
        h.removeCallbacks(applyLatest); h.removeCallbacks(frame); h.removeCallbacks(sample); h.removeCallbacks(follow)
        h.removeCallbacks(watchAyn); h.removeCallbacks(blinkTick); h.removeCallbacks(syncTick); watchUntil = 0L
        screenStop?.invoke()
        ringsOn = null; lastWritten = arrayOf("", ""); profile = profile.copy(speed = -1f)   // a fresh apply if they come back
        Log.i(TAG, why)
    }

    /** Exactly what AYN's own settings say (the state we leave the lights in). 1.5-beta4 (12-04h): written as AYN writes
     *  them (its colour × its level, no gamma: [AynFormula]), its defaults when a key is absent (off, #2BE0D8, 50 %); AYN's
     *  values kept aside while its keys held Wayfinder's look are the ones shown, and put back in its keys. */
    private fun sn3112Restore(ctx: Context) {
        h.removeCallbacks(syncTick); syncSent = null
        val look = aynOwn(ctx)
        val enabled = (look[AynKeys.ENABLED] ?: "0,0").split(",")
        val colors = (look[AynKeys.COLOUR] ?: "#2BE0D8,#2BE0D8").split(",")
        val level = AynFormula.percent(look[AynKeys.PERCENT])
        SIDES.forEachIndexed { i, side -> put("$side/enable", enabled.getOrElse(i) { "0" }.trim()) }
        lastWritten = arrayOf("", ""); ringsOn = null
        val l = runCatching { Color.parseColor(colors[0].trim()) }.getOrDefault(0xFF2BE0D8.toInt())
        val r = runCatching { Color.parseColor(colors.getOrElse(1) { colors[0] }.trim()) }.getOrDefault(l)
        listOf(l, r).forEachIndexed { i, c -> put("${SIDES[i]}/brightness", AynFormula.node(c, level)) }
        if (aynKept(ctx)) syncer.execute { restoreKeys(ctx) }
        Log.d(TAG, "restored AYN lights")
    }

    // ── colour helpers ──────────────────────────────────────────────────
    private fun hsv(h: Float) = Color.HSVToColor(floatArrayOf(h, 1f, 1f))

    /** Screen colours are often dull; push saturation/value so the ring actually shows it. */
    private fun vivid(c: Int): Int {
        val hsv = FloatArray(3); Color.colorToHSV(c, hsv)
        hsv[1] = (hsv[1] * 1.6f).coerceAtMost(1f); hsv[2] = (0.35f + hsv[2]).coerceAtMost(1f)
        return Color.HSVToColor(hsv)
    }

    private fun blend(a: Int, b: Int, k: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt(),
    )
}

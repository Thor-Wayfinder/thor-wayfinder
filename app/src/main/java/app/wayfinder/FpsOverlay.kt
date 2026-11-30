package app.wayfinder

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView

/**
 * FPS counter pill: a small, untouchable overlay in the top-left corner of a screen.
 * Green ≥ 55, amber ≥ 28, red below; grey "idle" when nothing was drawn. Numbers come from [FpsSampler] via the root helper.
 * Build 18 (GitHub #86): three text sizes and a compact style; its look is in the companion, which the Hub's preview reads too.
 */
class FpsOverlay(private val service: android.accessibilityservice.AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private var wm: WindowManager? = null
    private var shownOn = -1

    private var corner = -1
    private var size = -1
    private var compact = false
    private var at = -1 to -1
    private var level = -1

    /** [corner]: 0 top-left · 1 top-right · 2 bottom-left · 3 bottom-right · 4 anywhere (1.5-beta3, GitHub D#118: [atX] % across,
     *  [atY] % down; the pill's own size kept inside the screen). [size]: 0 small · 1 normal · 2 large;
     *  [compact]: square, tight, flush in the corner. D-12: [level] (what it shows) sizes the widest text Anywhere keeps
     *  inside, so a new level places it again. */
    fun show(displayId: Int, corner: Int = 0, size: Int = 1, compact: Boolean = false, atX: Int = 50, atY: Int = 0,
             level: Int = AppSettings.fpsLevel) = main.post {
        val pos = if (corner == 4) atX to atY else -1 to -1
        val lvl = if (corner == 4) level else -1
        if (view != null && shownOn == displayId && this.corner == corner && this.size == size && this.compact == compact && at == pos &&
            this.level == lvl) return@post
        hideNow()
        // 1.5-beta3 dfix2 (F1): the counter never takes Wayfinder down; a counter that could not be built is logged, not shown
        try { build(displayId, corner, size, compact, pos, level, lvl) } catch (e: Exception) { Log.w(TAG, "fps counter on $displayId: $e") }
    }

    /** [show]'s window: built and added. 1.5-beta3 dfix2 (F1, SCR-104 / PNL-257..259): Anywhere measures a probe pill of its
     *  own ([pill]), never the counter. A measured TextView has a layout, and its next text reads its LayoutParams, which a
     *  window's view gets only at addView: the counter's "… FPS" set after its own measure threw (NullPointerException in
     *  TextView.checkForRelayout) and killed Wayfinder when Corner = Anywhere was picked over a game. */
    private fun build(displayId: Int, corner: Int, size: Int, compact: Boolean, pos: Pair<Int, Int>, level: Int, lvl: Int) {
        val display = service.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return
        val ctx = service.createDisplayContext(display)
        val w = ctx.getSystemService(WindowManager::class.java)
        val dp = ctx.resources.displayMetrics.density
        val (mx, my) = marginDp(corner, compact)
        val tv = pill(ctx, size, compact, WAITING)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (corner == 4) {
                // D-12: the widest it gets at this level, with its real separators ([widestSample]: the readings as
                // Extras writes them), keeps it inside at 100 % (the old sample was narrower than "Everything")
                // dfix2 (F1): on a probe with the counter's look, so the counter itself is first measured in its window
                val probe = pill(ctx, size, compact, widestSample(level, compact))
                probe.measure(0, 0)     // 0 = MeasureSpec UNSPECIFIED both ways: its own size
                // the screen's real size (ScreenSize: never displayMetrics, which follows the focused screen)
                val real = ScreenSize.real(service, displayId)
                val sw = real?.x ?: 1920; val sh = real?.y ?: 1080
                gravity = Gravity.TOP or Gravity.START
                val (ax, ay) = anywhereAt(sw, sh, probe.measuredWidth, probe.measuredHeight, pos.first, pos.second)
                x = ax; y = ay
            } else {
                gravity = (if (corner >= 2) Gravity.BOTTOM else Gravity.TOP) or (if (corner % 2 == 1) Gravity.END else Gravity.START)
                x = (mx * dp).toInt()
                y = (my * dp).toInt()
            }
        }
        try {
            if (displayId in aside) tv.visibility = android.view.View.INVISIBLE   // b3y (T21): a held list is up there
            w.addView(tv, lp); view = tv; wm = w; shownOn = displayId; live += this
            this.corner = corner; this.size = size; this.compact = compact; this.at = pos; this.level = lvl
        } catch (_: Exception) {}
    }

    /** The counter's pill on [ctx] reading [words]: the one shown, and Anywhere's probe ([build]), so both look the same.
     *  dfix2 (F1): with LayoutParams from the start (addView puts the window's in their place), so a text set in any order,
     *  measured or not, always finds some. */
    private fun pill(ctx: Context, size: Int, compact: Boolean, words: CharSequence): TextView {
        val dp = ctx.resources.displayMetrics.density
        val (padH, padV) = padDp(compact)
        return TextView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            text = words
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp(size))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            setPadding((padH * dp).toInt(), (padV * dp).toInt(), (padH * dp).toInt(), (padV * dp).toInt())
            background = GradientDrawable().apply { cornerRadius = radiusDp(compact)?.let { it * dp } ?: 999f; setColor(PILL) }
        }
    }

    fun update(fps: Int) = main.post {
        val v = view ?: return@post
        if (fps < 0) return@post
        // 0 = the app drew nothing this second (a menu at rest) — not a problem, so grey.
        val head = if (fps == 0) "idle" else "$fps FPS"
        val colour = rateColour(fps)
        // round 8 levels: + battery (%, watts) · + temperatures — the extras in white, the rate in its colour
        val extra = Extras.text(service, AppSettings.fpsLevel, compact)
        v.text = android.text.SpannableString(head + extra).apply {
            setSpan(android.text.style.ForegroundColorSpan(colour), 0, head.length, 0)
            if (extra.isNotEmpty()) setSpan(android.text.style.ForegroundColorSpan(READINGS), head.length, head.length + extra.length, 0)
        }
    }

    /** One hardware reading a second, shared by both screens' counters (no root: kernel files). */
    private object Extras {
        private var stats: HwStats? = null
        private var at = 0L
        private var last = ""
        private var lastLevel = -1
        private var lastCompact = false
        fun text(ctx: android.content.Context, level: Int, compact: Boolean): String {
            if (level == 0) return ""
            val now = android.os.SystemClock.uptimeMillis()
            if (now - at < 800 && level == lastLevel && compact == lastCompact) return last
            val s = (stats ?: HwStats(ctx.applicationContext).also { stats = it }).sample()
            val parts = parts(level, s.battery, s.watts, s.charging, s.cpuTemp, s.gpuTemp)
            at = now; lastLevel = level; lastCompact = compact
            last = readings(parts, compact)
            return last
        }
    }

    fun hide() = main.post { hideNow() }

    private fun hideNow() {
        val v = view ?: return
        try { wm?.removeView(v) } catch (_: Exception) {}
        view = null; wm = null; shownOn = -1; corner = -1; size = -1; level = -1
        live -= this
    }

    /** Build 18 (GitHub #86): the counter's look — the overlay and the Hub's preview (Screens) both read it here, so they
     *  never differ. Normal and not compact = the look before build 18. */
    companion object {
        private const val TAG = "ThorFps"
        /** b3y (T21): the counters on screen, and the screens where a held list is up ([stepAside]). Main thread. */
        private val live = HashSet<FpsOverlay>()
        private val aside = HashSet<Int>()
        /** b3y (T21, pure): a cue of [kind] puts the counter aside on its screen while it shows: a held list (the combo
         *  list, the shift list, Recents' list) has its title where the counter sits; a pill or a tip is short and stays clear. */
        fun asideFor(kind: CueKind): Boolean = kind == CueKind.HELD
        /** b3y (T21): a held list shows ([on]) or went on [display]: the counter there steps aside (hidden, not removed: its
         *  place and its numbers stay) and comes back. Called by the cue host ([FocusCue]) on the main thread. */
        fun stepAsideNone() { for (d in aside.toList()) stepAside(d, false) }
        fun stepAside(display: Int, on: Boolean) {
            if (if (on) !aside.add(display) else !aside.remove(display)) return
            for (o in live) if (o.shownOn == display) o.view?.visibility = if (on) android.view.View.INVISIBLE else android.view.View.VISIBLE
        }
        /** What the counter reads before its first number. */
        const val WAITING = "… FPS"
        /** The text size, sp: 0 small · 1 normal · 2 large. */
        fun textSp(size: Int): Float = when (size) { 0 -> 11f; 2 -> 16f; else -> 13f }
        /** The padding (sides, top and bottom), dp. */
        fun padDp(compact: Boolean): Pair<Int, Int> = if (compact) 5 to 1 else 10 to 4
        /** The corner radius, dp; null = a pill (round ends). */
        fun radiusDp(compact: Boolean): Int? = if (compact) 3 else null
        /** From the screen's side, and from its top / bottom edge, dp: at the top it stays below the status bar; compact sits
         *  flush in the corner. */
        fun marginDp(corner: Int, compact: Boolean): Pair<Int, Int> = if (compact) 2 to 2 else 10 to (if (corner >= 2) 10 else 30)
        /** What comes after the rate: "  ·  87 %  ·  CPU 52°" ("" = nothing); compact = single spaces. */
        fun readings(parts: List<String>, compact: Boolean): String {
            val sep = if (compact) " · " else "  ·  "
            return if (parts.isEmpty()) "" else sep + parts.joinToString(sep)
        }
        /** The readings after the rate at [level] (1: battery and its watts, 2: + CPU / GPU temperatures), as the counter
         *  writes them: one rule for the counter and [widestSample]. */
        fun parts(level: Int, battery: Int?, watts: Float?, charging: Boolean, cpu: Float?, gpu: Float?): List<String> {
            val out = mutableListOf<String>()
            if (level <= 0) return out
            battery?.let { b -> out += "$b %" + (watts?.takeIf { it > 0.05f }?.let { w -> " " + (if (charging) "+" else "−") + "%.1f W".format(w) } ?: "") }
            if (level >= 2) {
                cpu?.let { out += "CPU ${it.toInt()}°" }
                gpu?.let { out += "GPU ${it.toInt()}°" }
            }
            return out
        }
        /** D-12: the widest text the counter shows at [level]: "120 FPS", a full battery drawing 19.9 W, 100° on both chips. */
        fun widestSample(level: Int, compact: Boolean): String =
            "120 FPS" + readings(parts(level, 100, 19.9f, false, 100f, 100f), compact)
        /** D-12: Anywhere's place, pixels from the top-left: [xPct] / [yPct] % of the room the pill leaves ([w] × [h] on a
         *  [sw] × [sh] screen), so at 100 % its far edge is the screen's; a pill wider than the screen starts at 0. */
        fun anywhereAt(sw: Int, sh: Int, w: Int, h: Int, xPct: Int, yPct: Int): Pair<Int, Int> =
            ((sw - w).coerceAtLeast(0) * xPct.coerceIn(0, 100) / 100f).toInt() to ((sh - h).coerceAtLeast(0) * yPct.coerceIn(0, 100) / 100f).toInt()
        /** D-12: the Hub's preview draws Anywhere at the same share of its well: a bias of -1 (start) to 1 (end). */
        fun bias(pct: Int): Float = pct.coerceIn(0, 100) / 50f - 1f
        /** The colours (ARGB): the pill, the readings after the rate. */
        val PILL = 0x99000000.toInt()
        val READINGS = 0xFFEDEDED.toInt()
        /** The rate's colour: green ≥ 55, amber ≥ 28, red below; grey for idle (0). */
        fun rateColour(fps: Int): Int = when {
            fps == 0 -> 0xFFBBBBBB.toInt(); fps >= 55 -> 0xFF7CFFA0.toInt(); fps >= 28 -> 0xFFFFD166.toInt(); else -> 0xFFFF7B7B.toInt()
        }
    }
}

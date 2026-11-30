package app.wayfinder

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * 1.5-beta3 (GitHub D#116): gamepad-to-touch. A button set to [RemapTarget.Touch] holds a finger on the game's screen at
 * its spot while the button is held (Android's accessibility gestures, as the deck's Touch pad does). One finger at a
 * time: Android ends the last gesture when a new one starts, so a second touch button lifts the first. [pick] asks the
 * user for the spot: one tap on the game's screen. 1.5-beta3 step G (phase 6, study W2d): [pickWithStick] is the second
 * way, a crosshair moved by the stick ([StickPickRules]); the tap way is unchanged.
 */
object TouchTaps {
    private const val TAG = "ThorTouchTaps"
    private val main = Handler(Looper.getMainLooper())
    @Volatile var service: AccessibilityService? = null

    private var stroke: GestureDescription.StrokeDescription? = null
    private var at: Triple<Float, Float, Int>? = null

    /** The spot, permille of the screen ([x], [y] 0..1000) → pixels on [displayId]. */
    private fun px(svc: AccessibilityService, displayId: Int, x: Int, y: Int): Pair<Float, Float> {
        val real = ScreenSize.real(svc, displayId)
        val w = (real?.x ?: 1920).toFloat(); val h = (real?.y ?: 1080).toFloat()
        return (x / 1000f * (w - 1)) to (y / 1000f * (h - 1))
    }

    /** Down: a finger at the spot, kept down. Up: lifted. Any thread. */
    fun finger(x: Int, y: Int, down: Boolean, displayId: Int) = main.post {
        val svc = service ?: return@post
        if (down) {
            stroke?.let { lift() }
            val (fx, fy) = px(svc, displayId, x, y)
            val s = GestureDescription.StrokeDescription(Path().apply { moveTo(fx, fy) }, 0, 30, true)
            stroke = s; at = Triple(fx, fy, displayId)
            dispatch(svc, s, displayId)
        } else lift()
    }

    private fun lift() {
        val s = stroke ?: return
        val (fx, fy, d) = at ?: return
        stroke = null; at = null
        val svc = service ?: return
        runCatching { dispatch(svc, s.continueStroke(Path().apply { moveTo(fx, fy) }, 0, 30, false), d) }
    }

    private fun dispatch(svc: AccessibilityService, s: GestureDescription.StrokeDescription, displayId: Int) {
        runCatching {
            svc.dispatchGesture(GestureDescription.Builder().addStroke(s).setDisplayId(displayId).build(), null, null)
        }.onFailure { Log.w(TAG, "touch: $it") }
    }

    /** All fingers up (Game controls stop, the service goes). */
    fun reset() = main.post { lift() }

    // ── picking the spot ──
    private var picker: Pair<android.view.WindowManager, FrameLayout>? = null
    /** D-7: each [pick] and each [pageGone] counts one; a pick posted before its page went finds a newer count and draws
     *  nothing (the page's dispose can run before the posted pick). */
    @Volatile private var asks = 0

    /** A see-through layer on [displayId] (the game's screen): the next tap there is the spot ([done] with x, y in permille),
     *  nothing reaches the game. It goes by itself after 20 s ([done] not called), and with the page or popup that asked
     *  ([pageGone], D-7: it ate the next tap on the game after Game controls closed). Any thread. */
    fun pick(displayId: Int, done: (Int, Int) -> Unit) = (++asks).let { mine -> main.post {
        close()
        if (asks != mine) return@post
        val svc = service ?: return@post
        val d = svc.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return@post
        val ctx = svc.createDisplayContext(d)
        val wm = ctx.getSystemService(android.view.WindowManager::class.java)
        val real = ScreenSize.real(svc, displayId)
        val w = (real?.x ?: 1920).toFloat(); val h = (real?.y ?: 1080).toFloat()
        val root = FrameLayout(ctx).apply {
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            addView(TextView(ctx).apply {
                text = L10n.t(PICK_HINT); setTextColor(Color.WHITE); textSize = 18f
                setBackgroundColor(Color.argb(170, 0, 0, 0)); setPadding(32, 20, 32, 20)
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER })
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    val px = (ev.rawX / w * 1000).toInt().coerceIn(0, 1000); val py = (ev.rawY / h * 1000).toInt().coerceIn(0, 1000)
                    close(); done(px, py)
                }
                true
            }
        }
        val lp = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching { wm.addView(root, lp); picker = wm to root }.onFailure { Log.w(TAG, "picker: $it") }
        main.postDelayed({ if (picker?.second === root) close() }, PICK_MS)
    } }

    /** Every picker goes: the tap's, and the stick's (its page hears it ended). */
    fun close() { picker?.let { (wm, v) -> runCatching { wm.removeView(v) } }; picker = null; endStick(null) }

    /** D-7: the page (or the button's popup) that asked for a spot is gone: the picker goes too, and a pick still on its way
     *  draws nothing. Any thread. */
    fun pageGone() { asks++; if (Looper.myLooper() == Looper.getMainLooper()) close() else main.post { close() } }

    const val PICK_HINT = "Tap where this button should touch the screen"
    const val PICK_MS = 20_000L

    // ── picking the spot with the stick (1.5-beta3 step G, phase 6, study W2d; behind StickPickRules.ON) ──
    /** The crosshair up on a game's screen: where it is (permille), how fast it moves (each controller's push), what A
     *  does ([done]) and who hears it end ([ended]: set, cancelled, timed out, or its page gone). Main thread only. */
    private class Stick(val wm: android.view.WindowManager, val root: FrameLayout, val mark: Crosshair, val hint: TextView,
                        val w: Float, val h: Float, var x: Float, var y: Float, val done: (Int, Int) -> Unit, val ended: () -> Unit) {
        val pushes = HashMap<Int, Pair<Float, Float>>()
        var vx = 0f; var vy = 0f; var last = 0L; var hintTop = true
    }
    private var stick: Stick? = null
    /** Step G review fix: the newest stick pick's count. A second pick closes the crosshair already up (or finds its own count
     *  outdated when two were asked at once): that older one ending says nothing, else its page's capture stopped while the
     *  newer crosshair was up (A no longer set it). Every other way out (A, B, the time, a tap pick, the page) still says it. */
    @Volatile private var stickAsk = 0
    /** [ended] said only while pick [mine] is the newest stick pick ([stickAsk]). Pure (StickPickTest). */
    internal fun endedIfNewest(mine: Int, ended: () -> Unit): () -> Unit = { if (stickAsk == mine) ended() }

    /** The crosshair: a ring and four ticks, dark under light, readable over any game (a plain overlay View, no theme). */
    private class Crosshair(ctx: android.content.Context) : View(ctx) {
        var cx = 0f; var cy = 0f
        private val d = ctx.resources.displayMetrics.density
        private val under = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6 * d; color = Color.argb(200, 0, 0, 0); strokeCap = Paint.Cap.ROUND }
        private val over = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
        override fun onDraw(c: Canvas) {
            val r = 18 * d; val gap = 6 * d; val len = 30 * d
            for (p in listOf(under, over)) {
                c.drawCircle(cx, cy, r, p)
                c.drawLine(cx - len, cy, cx - gap, cy, p); c.drawLine(cx + gap, cy, cx + len, cy, p)
                c.drawLine(cx, cy - len, cx, cy - gap, p); c.drawLine(cx, cy + gap, cx, cy + len, p)
                c.drawPoint(cx, cy, p)
            }
        }
    }

    /** The stick's way ([StickPickRules]): a crosshair on [displayId] (the game's screen), starting at [from] (permille);
     *  the page's window feeds it the stick ([stickMotion]), the page's capture A ([stickSet]) and B ([stickCancel]). A tap
     *  on that screen sets the spot too (as [pick]). [done] gets the spot (x, y in permille, the tap's); [ended] runs once
     *  however it ends, also when it could not show (no service, no screen) and with its page ([pageGone], D-7). [set] /
     *  [back] = the hand's names of the confirm and back buttons, for its hint. Any thread. */
    fun pickWithStick(displayId: Int, from: Pair<Float, Float>, set: String, back: String, done: (Int, Int) -> Unit,
                      ended: () -> Unit) = (++asks).let { mine -> stickAsk = mine; val end = endedIfNewest(mine, ended); main.post {
        close()
        if (asks != mine) { end(); return@post }
        val svc = service ?: run { end(); return@post }
        val d = svc.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: run { end(); return@post }
        val ctx = svc.createDisplayContext(d)
        val wm = ctx.getSystemService(android.view.WindowManager::class.java)
        val real = ScreenSize.real(svc, displayId)
        val w = (real?.x ?: 1920).toFloat(); val h = (real?.y ?: 1080).toFloat()
        val mark = Crosshair(ctx)
        val hint = TextView(ctx).apply {
            text = L10n.t(StickPickRules.hint(set, back)); setTextColor(Color.WHITE); textSize = 18f
            setBackgroundColor(Color.argb(170, 0, 0, 0)); setPadding(32, 20, 32, 20)
        }
        val root = FrameLayout(ctx).apply {
            setBackgroundColor(Color.argb(60, 0, 0, 0))
            addView(mark, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(hint, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                .apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; topMargin = 48; bottomMargin = 48 })
        }
        val st = Stick(wm, root, mark, hint, w, h, from.first, from.second, done, end)
        root.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN && stick === st) {
                st.x = (ev.rawX / w * 1000).coerceIn(0f, 1000f); st.y = (ev.rawY / h * 1000).coerceIn(0f, 1000f)
                stickSetNow()
            }
            true
        }
        val lp = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        if (runCatching { wm.addView(root, lp) }.onFailure { Log.w(TAG, "stick picker: $it") }.isFailure) { end(); return@post }
        stick = st
        place(st)
        main.postDelayed(idle, StickPickRules.IDLE_MS)
    } }

    /** The crosshair drawn where it is, the hint out of its way. */
    private fun place(st: Stick) {
        val (px, py) = StickPickRules.px(st.x, st.y, st.w, st.h)
        st.mark.cx = px; st.mark.cy = py; st.mark.invalidate()
        val top = StickPickRules.hintOnTop(st.y)
        if (top != st.hintTop) {
            st.hintTop = top
            (st.hint.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.gravity = (if (top) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL; st.hint.layoutParams = it }
        }
    }

    private val idle = Runnable { endStick(null) }
    private val tick = object : Runnable {
        override fun run() {
            val st = stick ?: return
            val now = android.os.SystemClock.uptimeMillis()
            val (x, y) = StickPickRules.step(st.x, st.y, st.vx, st.vy, now - st.last)
            st.last = now; st.x = x; st.y = y
            place(st)
            if (st.vx != 0f || st.vy != 0f) main.postDelayed(this, StickPickRules.FRAME_MS)
        }
    }

    /** A controller's move reaching the page's window (MainActivity, before its stick-to-D-pad adapter). True = the
     *  crosshair took it (the page's focus doesn't move meanwhile); false = no crosshair up, or not a controller's move.
     *  Main thread. */
    fun stickMotion(e: MotionEvent): Boolean {
        val st = stick ?: return false
        if (e.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK || e.action != MotionEvent.ACTION_MOVE) return false
        st.pushes[e.deviceId] = StickPickRules.velocity(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
            e.getAxisValue(MotionEvent.AXIS_HAT_X), e.getAxisValue(MotionEvent.AXIS_HAT_Y))
        val (vx, vy) = StickPickRules.strongest(st.pushes.values)
        val was = st.vx != 0f || st.vy != 0f
        st.vx = vx; st.vy = vy
        if (vx != 0f || vy != 0f) {
            main.removeCallbacks(idle); main.postDelayed(idle, StickPickRules.IDLE_MS)
            if (!was) { st.last = android.os.SystemClock.uptimeMillis(); main.removeCallbacks(tick); main.post(tick) }
        }
        return true
    }

    /** A (the page's capture): the spot is where the crosshair is. Any thread. */
    fun stickSet() { main.post { stickSetNow() } }
    private fun stickSetNow() {
        val st = stick ?: return
        val (x, y) = StickPickRules.spot(st.x, st.y)
        if (BuildConfig.DEBUG) Log.d(TAG, "stick pick: set $x $y")
        endStick { st.done(x, y) }
    }
    /** B, Home or Back (the page's capture): nothing set. Any thread. */
    fun stickCancel() { main.post { endStick(null) } }
    /** Its picker left (the Touch picker went): the crosshair goes too, nothing set. Any thread. */
    fun stickGone() { if (Looper.myLooper() == Looper.getMainLooper()) endStick(null) else main.post { endStick(null) } }

    /** The crosshair goes; [then] (A's spot) before its page hears it ended. */
    private fun endStick(then: (() -> Unit)?) {
        val st = stick ?: return
        stick = null
        main.removeCallbacks(tick); main.removeCallbacks(idle)
        runCatching { st.wm.removeView(st.root) }
        then?.invoke()
        st.ended()
    }
}

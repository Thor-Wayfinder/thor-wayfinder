package app.wayfinder

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Blanks a screen with a fullscreen opaque BLACK overlay instead of a true panel
 * power-off (SurfaceControl.setDisplayPowerMode is re-asserted by the display
 * controller). On the Thor's OLED screens black pixels are effectively off, so
 * this saves battery like a real blank — while the app underneath keeps running.
 * Tapping the blanked screen wakes it. Used by the blank toggle, the idle auto-off and the per-app bottom-screen rule.
 *
 * 1.5-beta3 (bottom_black, REPORT M1 / M2; the owner: "there should be always a way for the user to turn it back on like double
 * tapping it"): a double tap anywhere on a cover always wakes it, in every mode ([WakeTaps]); with one touch waking it
 * ("Wake with a double tap" off) the double tap's second tap is caught ([WakeCatch]). The covers live on their OWN thread:
 * a stalled main thread no longer leaves a black screen that takes every touch and never wakes. Every cover goes when the
 * service unbinds, is destroyed or crashes ([removeEverywhere]) and when its screen goes ([forget]).
 */
class DisplayBlanker(private val service: AccessibilityService) {

    companion object {
        private const val TAG = "ThorBlank"
        /** Wake with a double tap: the second tap within this; 1.5-beta3 step H0 (HELP_OVERHAUL_PLAN 2.4): a named constant, so the help text reads it (never typed). */
        const val SECOND_TAP_MS = 400L

        /** bottom_black M2: the covers' own thread (adds, removes, touches), one per process: never the main thread. */
        private val coverThread: HandlerThread by lazy { HandlerThread("ThorBlank").apply { isDaemon = true; start() } }

        /** Every live blanker of this process (a rebind makes a new service before the old one's onDestroy). */
        private val live = java.util.Collections.newSetFromMap(java.util.WeakHashMap<DisplayBlanker, Boolean>())

        /** The crash path ([ForegroundAppService]'s uncaught-exception handler) and the service's end: every cover of every
         *  blanker goes, waited for up to [waitMs] (the covers' thread does it, so a dead main thread can't keep one up). */
        fun removeEverywhere(waitMs: Long) {
            val all = synchronized(live) { live.toList() }
            for (b in all) b.removeAll(waitMs)
        }
    }

    private class Blank(val wm: WindowManager, val root: View, val lp: WindowManager.LayoutParams)

    /** The screens blanked (wanted): set at once by [blank], whatever thread asks; the window follows on [own]. The value
     *  is the ask's number, so an add that comes after a [wake] of the same screen does nothing. */
    private val want = ConcurrentHashMap<Int, Long>()
    private val asks = AtomicLong()
    /** The windows up ([own] thread only writes). */
    private val views = ConcurrentHashMap<Int, Blank>()
    /** The see-through catchers left by a one-touch wake ([WakeCatch]). */
    private val catchers = ConcurrentHashMap<Int, Blank>()
    private val awake = ConcurrentHashMap<Int, Blank>()   // keep-awake holder overlays
    private val main = Handler(Looper.getMainLooper())
    private val own = Handler(coverThread.looper)

    init { synchronized(live) { live.add(this) } }

    fun isBlanked(displayId: Int): Boolean = want.containsKey(displayId)
    /** The screens blanked now. */
    fun blanked(): Set<Int> = want.keys.toSet()

    // ── keep-awake: a tiny transparent overlay with FLAG_KEEP_SCREEN_ON ──
    fun isKeptAwake(displayId: Int): Boolean = awake.containsKey(displayId)

    fun toggleKeepAwake(displayId: Int) {
        if (isKeptAwake(displayId)) {
            val a = awake.remove(displayId) ?: return
            runOnMain { try { a.wm.removeView(a.root) } catch (_: Exception) {} }
            Log.d(TAG, "keep-awake OFF display $displayId")
        } else {
            runOnMain {
                if (awake.containsKey(displayId)) return@runOnMain
                val display = service.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return@runOnMain
                try {
                    val dctx = service.createDisplayContext(display)
                    val wm = dctx.getSystemService(WindowManager::class.java)
                    val v = View(dctx)
                    val lp = WindowManager.LayoutParams(
                        1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                        PixelFormat.TRANSLUCENT
                    ).apply { gravity = Gravity.TOP or Gravity.START }
                    wm.addView(v, lp)
                    awake[displayId] = Blank(wm, v, lp)
                    Log.d(TAG, "keep-awake ON display $displayId")
                } catch (e: Exception) { Log.w(TAG, "keep-awake $displayId failed: ${e.message}") }
            }
        }
    }

    fun toggle(displayId: Int, why: ScreenLog.Why = ScreenLog.Why.OTHER) { if (isBlanked(displayId)) wake(displayId, why) else blank(displayId, why) }

    /** 1.5 (GitHub #159): why each cover was asked for, for the Screen log line when its window lands (and the app of an app
     *  rule's). Set by [blank], read on [own]. */
    private val whys = ConcurrentHashMap<Int, Pair<ScreenLog.Why, String?>>()

    /** 1.4: when each screen last woke (the auto-off timer counts from it too). */
    private val wokeAt = ConcurrentHashMap<Int, Long>()
    fun wokeAt(displayId: Int): Long = wokeAt[displayId] ?: 0L
    /** 1.4: a screen just went dark (the service moves the controller off it). Called on the main thread. */
    @Volatile var onBlanked: ((Int) -> Unit)? = null
    /** 1.4: a screen woke. Called on the main thread (at once when [wake] is called there). */
    @Volatile var onWoken: ((Int) -> Unit)? = null

    fun blank(displayId: Int, why: ScreenLog.Why = ScreenLog.Why.OTHER, app: String? = null) {
        val ask = asks.incrementAndGet()
        if (want.putIfAbsent(displayId, ask) != null) return
        whys[displayId] = why to app
        onOwn {
            if (want[displayId] != ask || views.containsKey(displayId)) return@onOwn
            dropCatcher(displayId)
            val display = service.getSystemService(DisplayManager::class.java).getDisplay(displayId)
            if (display == null) { want.remove(displayId, ask); return@onOwn }
            // GitHub #153: never on a TV or monitor (it would black out the TV), whoever asks. Slice 7d-2: a plugged-in screen
            // that is the second screen (a dual screen add-on) is the bottom screen, and is covered as the Thor's is
            if (!ScreenRules.mayBlank(ScreenRules.classify(SecondDisplay.facts(display), Dock.fakeDock(), false, android.view.Display.DEFAULT_DISPLAY),
                    displayId, ForegroundAppService.screens)) {
                want.remove(displayId, ask); Log.w(TAG, "blank $displayId: a TV or monitor, never blanked"); ScreenLog.coverRefusedTv(displayId); return@onOwn
            }
            try {
                val dctx = service.createDisplayContext(display)
                val wm = dctx.getSystemService(WindowManager::class.java)
                val taps = WakeTaps()
                val root = FrameLayout(dctx).apply {
                    setBackgroundColor(Color.BLACK)
                    // A faint hint that fades out; the whole surface wakes on tap.
                    addView(TextView(dctx).apply {
                        text = L10n.t(if (AppSettings.wakeDoubleTap) "Tap twice to wake" else "Tap to wake"); setTextColor(0x66FFFFFF); textSize = 14f
                    }, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                    ).apply { gravity = Gravity.CENTER })
                    // Wake on the first touch-down anywhere (more reliable than a click) — or, with "double tap to
                    // wake" (1.4, GitHub #54), on a second tap. A double tap wakes it in every mode. Every touch is kept
                    // from the app below.
                    setOnTouchListener { v, ev ->
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> when (taps.down(ev.eventTime, AppSettings.wakeDoubleTap)) {
                                WakeTaps.Act.WAKE -> wakeByTouch(displayId, catchSecond = !AppSettings.wakeDoubleTap)
                                WakeTaps.Act.HINT -> {
                                    // the hint comes back for a moment: "tap twice"
                                    (v as? FrameLayout)?.getChildAt(0)?.animate()?.alpha(1f)?.setDuration(120)
                                        ?.withEndAction { v.postDelayed({ v.getChildAt(0)?.animate()?.alpha(0f)?.setDuration(600)?.start() }, 1200) }?.start()
                                }
                                WakeTaps.Act.NONE -> {}
                            }
                            MotionEvent.ACTION_UP -> taps.up(ev.eventTime)
                        }
                        true
                    }
                    postDelayed({ getChildAt(0)?.animate()?.alpha(0f)?.setDuration(600)?.start() }, 1800)
                }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    // Focusable-off but TOUCHABLE so a tap wakes it.
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.OPAQUE
                ).apply { gravity = Gravity.TOP or Gravity.START }
                wm.addView(root, lp)
                views[displayId] = Blank(wm, root, lp)
                // woken while it was being added: it goes at once
                if (want[displayId] != ask) { views.remove(displayId)?.let { gone(it) }; return@onOwn }
                Log.d(TAG, "blanked display $displayId")
                (whys[displayId] ?: (ScreenLog.Why.OTHER to null)).let { (w, a) -> ScreenLog.cover(displayId, true, w, a) }
                main.post { onBlanked?.invoke(displayId) }
            } catch (e: Exception) {
                want.remove(displayId, ask)
                Log.w(TAG, "blank $displayId failed: ${e.message}")
            }
        }
    }

    /** Dock (main thread): blank [displayId] and say whether its window is up, waiting up to [waitMs] for it. */
    fun blankAndWait(displayId: Int, waitMs: Long, why: ScreenLog.Why = ScreenLog.Why.OTHER): Boolean {
        blank(displayId, why)
        val done = CountDownLatch(1)
        onOwn { done.countDown() }                      // queued after the add
        runCatching { done.await(waitMs, TimeUnit.MILLISECONDS) }
        return isBlanked(displayId)
    }

    fun wake(displayId: Int, why: ScreenLog.Why = ScreenLog.Why.OTHER) {
        want.remove(displayId) ?: return
        wokeAt[displayId] = android.os.SystemClock.uptimeMillis()
        ScreenLog.cover(displayId, false, why)
        onOwn { views.remove(displayId)?.let { gone(it) } }
        if (Looper.myLooper() == Looper.getMainLooper()) onWoken?.invoke(displayId) else main.post { onWoken?.invoke(displayId) }
        Log.d(TAG, "woke display $displayId")
    }

    /** A touch on the cover woke it (its own thread). [catchSecond]: one touch woke it, so the window stays a moment as a
     *  see-through layer that takes the double tap's second tap ([WakeCatch]). */
    private fun wakeByTouch(displayId: Int, catchSecond: Boolean) {
        val b = views[displayId]
        if (!catchSecond || b == null) { wake(displayId, ScreenLog.Why.TAP); return }
        views.remove(displayId)                          // [wake]'s removal then finds nothing: this window is the catcher
        wake(displayId, ScreenLog.Why.TAP)
        b.root.setBackgroundColor(Color.TRANSPARENT)
        (b.root as? FrameLayout)?.removeAllViews()
        b.lp.format = PixelFormat.TRANSLUCENT
        runCatching { b.wm.updateViewLayout(b.root, b.lp) }.onFailure { Log.w(TAG, "catcher $displayId: ${it.message}"); gone(b); return }
        catchers[displayId] = b
        var downs = 1
        val end = Runnable { if (catchers.remove(displayId, b)) gone(b) }
        val cap = Runnable { if (catchers.remove(displayId, b)) gone(b) }
        b.root.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downs++; own.removeCallbacks(end) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { own.removeCallbacks(end); own.postDelayed(end, WakeCatch.afterLift(downs)) }
            }
            true
        }
        own.postDelayed(cap, WakeCatch.MAX_MS)
    }

    private fun dropCatcher(displayId: Int) { catchers.remove(displayId)?.let { gone(it) } }

    /** Its window off the screen (the covers' thread). */
    private fun gone(b: Blank) { try { b.wm.removeViewImmediate(b.root) } catch (_: Exception) {} }

    fun wakeAll(why: ScreenLog.Why = ScreenLog.Why.OTHER) {
        want.keys.toList().forEach { wake(it, why) }
        awake.keys.toList().forEach { toggleKeepAwake(it) }
        onOwn { catchers.keys.toList().forEach { dropCatcher(it) } }
    }

    /** The service's end or a crash: every cover and catcher goes now (no callbacks: the service is going), waited for up
     *  to [waitMs] when asked from another thread. */
    fun removeAll(waitMs: Long) {
        want.size.takeIf { it > 0 }?.let { ScreenLog.coversRemoved(it) }
        want.clear()
        val done = CountDownLatch(1)
        onOwn {
            views.keys.toList().forEach { d -> views.remove(d)?.let { gone(it) } }
            catchers.keys.toList().forEach { dropCatcher(it) }
            done.countDown()
        }
        if (Looper.myLooper() != coverThread.looper) runCatching { done.await(waitMs, TimeUnit.MILLISECONDS) }
    }

    /** The screens changed: [displayId] is gone (its window went with it): forgotten, so it never reads as blanked. */
    fun forget(displayId: Int) {
        if (want.remove(displayId) != null) ScreenLog.coverForgotten(displayId)
        onOwn { views.remove(displayId)?.let { gone(it) }; dropCatcher(displayId) }
    }

    private fun onOwn(block: () -> Unit) {
        if (Looper.myLooper() == coverThread.looper) block() else own.post(block)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}

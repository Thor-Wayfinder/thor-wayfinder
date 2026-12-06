package app.wayfinder

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 1.5-beta4 (GitHub #152, H11 a): a game's rumble on the Thor also rumbles the controller playing as the Thor's (docked,
 * or seated by its switch). Root helper side: Android's vibrator service says when the Thor's vibrator turns on and off
 * (IVibratorManagerService.registerVibratorStateListener, uid 0 has ACCESS_VIBRATOR_STATE); an "on" still on after
 * [RumbleRules.MIN_MS] (a tap's haptic is shorter) goes to that controller ([ExtPads.rumble]: wfhid "r <strong> <weak>",
 * which stops by itself after 1 s without news), said again every [RumbleRules.REFRESH_MS]; an "off" stops it. The Thor
 * rumbles too ("Vibration" off drops a game's rumble before it is played, so mirroring it can't replace the Thor's).
 * The listener is a plain Binder answering the one-way onVibrating(boolean) call: no hidden class is extended.
 */
internal object RumbleMirror {
    private const val TAG = "ThorRumble"
    private const val DESC = "android.os.IVibratorStateListener"
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "ThorRumble").apply { isDaemon = true } }
    @Volatile private var on = false
    private val gen = AtomicInteger()

    private val listener = object : Binder() {
        init { attachInterface(null, DESC) }
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(DESC)
            state(data.readInt() != 0)
            return true
        }
    }

    /** At the helper's start: listen to every vibrator of the Thor. Nothing found: no mirror (logged). */
    fun start() {
        runCatching {
            val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, "vibrator_manager") as? IBinder ?: run { Log.w(TAG, "no vibrator_manager"); return }
            val svc = Class.forName("android.os.IVibratorManagerService\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, b) ?: return
            val lc = Class.forName("android.os.IVibratorStateListener")
            val lst = Class.forName("android.os.IVibratorStateListener\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, listener) ?: return
            val ids = svc.javaClass.getMethod("getVibratorIds").invoke(svc) as? IntArray ?: return
            val reg = svc.javaClass.getMethod("registerVibratorStateListener", Int::class.javaPrimitiveType, lc)
            ids.forEach { id -> runCatching { reg.invoke(svc, id, lst) }.onSuccess { Log.i(TAG, "vibrator $id: listening $it") }.onFailure { Log.w(TAG, "vibrator $id: $it") } }
        }.onFailure { Log.w(TAG, "start: $it") }
    }

    private fun state(v: Boolean) {
        val g = gen.incrementAndGet()
        on = v
        if (!v) { runCatching { ExtPads.rumble(false) }; return }
        timer.schedule(Runnable { tick(g) }, RumbleRules.MIN_MS, TimeUnit.MILLISECONDS)
    }

    private fun tick(g: Int) {
        if (gen.get() != g || !on) return
        runCatching { ExtPads.rumble(true) }
        timer.schedule(Runnable { tick(g) }, RumbleRules.REFRESH_MS, TimeUnit.MILLISECONDS)
    }
}

/** 1.5-beta4 (#152): the mirror's numbers and who gets it. */
internal object RumbleRules {
    /** An "on" this short is a haptic tap (Wayfinder's own are 25 and 50 ms), not a game's rumble. */
    const val MIN_MS = 80L
    /** Said again this often while on: wfhid stops a mirror by itself 1 s after the last word (HX_MIRROR_MS). */
    const val REFRESH_MS = 500L
    /** The controller's motors, both (wfhid "r", 0..65535): a fixed, medium strength. */
    const val STRENGTH = 32767

    /** Who rumbles: docked, the controller playing as the Thor's (else the seat); undocked, the seat (by its switch). The
     *  caller passes only one that is here and playing; none = nobody. */
    fun <T> pick(docked: Boolean, dock: T?, seat: T?): T? = if (docked) dock ?: seat else seat
}

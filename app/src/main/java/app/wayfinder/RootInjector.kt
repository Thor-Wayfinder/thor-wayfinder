package app.wayfinder

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import app.wayfinder.deck.KeysDevice
import app.wayfinder.deck.KeysRoute
import java.io.OutputStream

/**
 * Input deck — runs INSIDE the root input helper ([InputMonitorTool], uid 0), fed
 * one command per line by the app over the helper's socket:
 *
 *   K <keyCode> <1=down|0=up> <metaState> <displayId>   inject a key (no fake hardware:
 *        a virtual-keyboard key event, like `input keyevent`, but without a JVM per key)
 *   K <keyCode> <1|0> <metaState> <displayId> 1   Keyboard & mouse's key: from Wayfinder Keys when it can (below)
 *   KS                   Keyboard & mouse opened: make Wayfinder Keys (once; kept for the helper's life)
 *   M <dx> <dy>          move the mouse (relative)
 *   B <0|1|2> <1|0>      mouse button left/right/middle down/up
 *   W <vertical> <horizontal>   scroll wheel
 *   R                    release the mouse (the virtual mouse device goes away)
 *   N 158 <1|0>          1.5-beta4: Back on the Thor's own pad (AYN's node), the input layer off ([thorBack]);
 *                        no node: Android's Back instead, and "N -" back to the app (its replay window ends)
 *   I <seq> <pkg> <tag>  1.5.1: the Media card's cover ([MediaArtReader]): "I <seq> <tag> <webp base64>" or "I <seq> - <why>"
 *
 * Keys are injected, not typed through a virtual keyboard DEVICE on purpose: an
 * alphabetic keyboard device makes Android believe a physical keyboard is attached —
 * on-screen keyboards hide and some games restart on that configuration change.
 * The mouse IS a real virtual device (Android's own `uinput` tool): only a real
 * pointer device gets the system cursor and true relative motion (DOSBox, PC games).
 * It exists only while the trackpad is used, and disappears with [release].
 *
 * 1.5-beta3 (KBD-147): Keyboard & mouse's keys ("K … 1") come from "Wayfinder Keys" when they can, a keyboard device of
 * our own that Android does NOT take for a physical keyboard (no Q key: [app.wayfinder.deck.KeysDevice] has the rules and
 * the why). "KS" makes it (Keyboard & mouse opened); anything it can't carry is injected as above.
 */
object RootInjector {
    private const val TAG = "ThorInject"

    private val injectMethod by lazy {
        val imClass = Class.forName("android.hardware.input.InputManager")
        val im = imClass.getMethod("getInstance").invoke(null)
        val m = imClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        im to m
    }
    private val setDisplayId by lazy {
        runCatching { InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType) }.getOrNull()
    }

    fun handle(line: String) {
        val p = line.trim().split(' ')
        when (p.firstOrNull()) {
            // 1.5-beta3 (KBD-147): a 6th word "1" = Keyboard & mouse's key, which may come from Wayfinder Keys ([KeysDevice])
            "K" -> key(p[1].toInt(), p[2] == "1", p.getOrNull(3)?.toInt() ?: 0, p.getOrNull(4)?.toInt() ?: -1, p.getOrNull(5) == "1")
            "KS" -> keysStart()   // Keyboard & mouse opened: Wayfinder Keys made now, if not yet (kept for the helper's life)
            "M" -> mouse(intArrayOf(2, 0, p[1].toInt(), 2, 1, p[2].toInt()))
            // 1.5-beta4 (E1): a button up never makes the Trackpad ([MouseDeviceRules]): the device that had the press took it away
            "B" -> if (MouseDeviceRules.writes("B", p[2] == "1", uinput?.isAlive == true))
                mouse(intArrayOf(1, 272 + p[1].toInt().coerceIn(0, 2), if (p[2] == "1") 1 else 0))
            "W" -> mouse(intArrayOf(2, 8, p[1].toInt(), 2, 6, p.getOrNull(2)?.toInt() ?: 0))
            "R" -> release()      // the mouse only (the FPS counter / screen colour keep running)
            "L" -> ScreenBrightness.set(p[1].toInt(), p[2].toFloat())   // L <displayId> <0..1>
            // Q <displayId…> → "B <id> <0..1>" each: the brightness sliders' first read, in ms
            // instead of a root process per screen (the drawer's slider appeared ~0.5 s late).
            "Q" -> p.drop(1).mapNotNull { it.toIntOrNull() }.forEach { d ->
                ScreenBrightness.get(d)?.let { FpsSampler.send?.invoke("B $d $it\n") }
            }
            // F <top pkg|-> <bottom pkg|-> [<keep top 0|1> <keep bottom 0|1>] [<detail top 0|1> <detail bottom 0|1>]  (FPS counter;
            // b18j: a slot kept on one surface; 1.5-beta3 step P: a slot's frame gaps for the panel's Frame rate card)
            "F" -> FpsSampler.watch(p.getOrNull(1), p.getOrNull(2), p.getOrNull(3) == "1", p.getOrNull(4) == "1",
                p.getOrNull(5) == "1", p.getOrNull(6) == "1")
            "A" -> AmbientSampler.watch(p.getOrNull(1))                  // A <physical display id> | A -  (screen colour)
            "G" -> PadLayer.command(p)                                   // G on <wfpad path> | G off  (input layer)
            "S" -> { PadLayer.setScreen(p.getOrNull(1) == "1"); ExtPads.screenOn = p.getOrNull(1) == "1" }   // S 1 | S 0  (GitHub #40)
            "E" -> ExtPads.command(ExtRules.eWords(line))                // E on | off | map | learn | center  (external controllers)
            // D <pkg> → "D <pkg> [<game-id> <title>]": which game it runs (per-game profiles);
            // off the command thread (it may copy a database), one at a time
            "D" -> p.getOrNull(1)?.let { pkg -> detector.execute { FpsSampler.send?.invoke(GameDetector.answer(pkg) + "\n") } }
            // N 158 <1|0>: 1.5-beta4 (Reddit, Back as Guide) a plain Back on the Thor's own pad, the input layer off ([thorBack])
            "N" -> if (p.getOrNull(1) == "158") thorBack(p.getOrNull(2) == "1")
            // I <seq> <pkg> <tag>: 1.5.1 (album art) the Media card's cover, read on MediaArtReader's own thread (latest wins)
            "I" -> MediaArtReader.request(p)
        }
    }

    // ── the Thor's Back on its own pad (1.5-beta4) ──────────────────────
    // A Back the app handed on after holding the Thor's Back for a gesture: written into AYN's pad node, as the hardware's
    // press is, so the app in front gets it from the Thor's controller (a gamepad), not from Android's virtual keyboard.
    // Only KEY_BACK, only while the input layer is off (the copy carries it then: "G p"). No node: Android's Back injected
    // here instead, never nothing. Its release goes where its press went. Command thread only (and [exit]).
    private var backNode: String? = null
    private var backInjected = false

    private fun thorBack(down: Boolean) {
        if (down) {
            if (backNode != null || backInjected) thorBack(false)         // a press still down (its release lost): let go first
            val node = PadLayer.aynNode()
            if (node != null && padKey(node, ThorInput.KEY_BACK, 1)) { backNode = node; return }
            backInjected = true
            key(KeyEvent.KEYCODE_BACK, true, 0, -1)
            // 1.5-beta4 review: tell the app, its replay window ends (this Back never comes back as the Thor's)
            FpsSampler.send?.invoke("N -\n")
        } else {
            backNode?.let { n -> backNode = null; padKey(n, ThorInput.KEY_BACK, 0); return }
            if (backInjected) { backInjected = false; key(KeyEvent.KEYCODE_BACK, false, 0, -1) }
        }
    }

    /** One key frame (EV_KEY + SYN_REPORT, 64-bit input_event) written into evdev [node]; false = not written. */
    private fun padKey(node: String, code: Int, value: Int): Boolean = runCatching {
        val b = java.nio.ByteBuffer.allocate(48).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putLong(0).putLong(0).putShort(ThorInput.EV_KEY.toShort()).putShort(code.toShort()).putInt(value)
        b.putLong(0).putLong(0).putShort(0).putShort(0).putInt(0)                         // EV_SYN / SYN_REPORT
        java.io.FileOutputStream(node, true).use { it.write(b.array()) }
        if (BuildConfig.DEBUG) Log.d(TAG, "Thor's pad: key $code $value → $node")
        true
    }.getOrElse { Log.w(TAG, "Thor's pad: write failed (${it.javaClass.simpleName})"); false }

    private val detector = java.util.concurrent.Executors.newSingleThreadExecutor()

    // ── keys ────────────────────────────────────────────────────────────
    private val downTimes = HashMap<Int, Long>()

    private fun key(code: Int, down: Boolean, meta: Int, displayId: Int, deck: Boolean = false) {
        if (deck && keysKey(code, down, meta, displayId)) return
        val now = SystemClock.uptimeMillis()
        val downTime = if (down) now.also { downTimes[code] = it } else downTimes.remove(code) ?: now
        val ev = KeyEvent(
            downTime, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0, meta,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        if (displayId >= 0) runCatching { setDisplayId?.invoke(ev, displayId) }
        val (im, m) = injectMethod
        runCatching { m.invoke(im, ev, 0 /* INJECT_INPUT_EVENT_MODE_ASYNC */) }
            .onSuccess { if (down && BuildConfig.DEBUG) Log.d(TAG, "key $code → display $displayId") }
            .onFailure { Log.w(TAG, if (BuildConfig.DEBUG) "inject key $code: ${it.cause ?: it}" else "inject key failed: ${(it.cause ?: it).javaClass.simpleName}") }
    }

    // ── keys: Wayfinder Keys (1.5-beta3, KBD-147: the rules and the why in [KeysDevice]) ──
    // A keyboard device of our own (Android's `uinput` tool, as the mouse): made when Keyboard & mouse first opens ("KS"),
    // kept until the helper ends (its stdin closes: the tool removes it, and the kernel lets go of every key still down).
    @Volatile private var keysProc: Process? = null
    @Volatile private var keysOut: OutputStream? = null
    @Volatile private var keysReady = false
    @Volatile private var keysStarting = false
    private var keysStarts = 0
    /** 1.5.1 (ram-b): a new Wayfinder took up the link after a grace (InputMonitorTool): Wayfinder Keys may be made again
     *  (its starts were counted for this helper's life, and the grace's exit closed it). */
    fun resetStarts() { keysStarts = 0 }
    /** Which way each of the deck's keys went ([KeysRoute]). Command thread only. */
    private val keysRoute = KeysRoute()

    private fun keysStart() {
        if (keysStarting || keysProc?.isAlive == true || keysStarts >= KeysDevice.MAX_STARTS) return
        keysStarts++; keysStarting = true; keysReady = false
        Thread {
            var proc: Process? = null
            try {
                proc = ProcessBuilder("/system/bin/uinput", "-").redirectErrorStream(true).start()
                val out = proc.outputStream
                out.write((KeysDevice.registerLine() + "\n").toByteArray()); out.flush()
                val p = proc
                Thread { runCatching { p.inputStream.copyTo(OutputStream.nullOutputStream()) } }.apply { isDaemon = true; start() }
                keysProc = proc; keysOut = out
                // Android's view of it decides: a plain keyboard, still there a moment later, or closed (the keys stay injected)
                val until = SystemClock.uptimeMillis() + KeysDevice.START_WAIT_MS
                var why = "not listed"
                while (SystemClock.uptimeMillis() < until && proc.isAlive) {
                    Thread.sleep(KeysDevice.POLL_MS)
                    val d = keysListed() ?: continue
                    KeysDevice.refused(d.sources, d.keyboardType)?.let { why = it } ?: run {
                        Thread.sleep(KeysDevice.SETTLE_MS)
                        if (keysListed() != null) { keysReady = true; Log.i(TAG, "Wayfinder Keys up (Android id ${d.id})"); return@Thread }
                        why = "taken away"
                    }
                    break
                }
                Log.w(TAG, "Wayfinder Keys not used ($why): Keyboard & mouse's keys stay injected")
                keysStarts = KeysDevice.MAX_STARTS          // a refused device is never made again this run
                keysClose()
            } catch (e: Exception) {
                Log.w(TAG, "Wayfinder Keys: ${e.javaClass.simpleName}"); if (proc != null) keysClose()
            } finally { keysStarting = false }
        }.apply { isDaemon = true; start() }
    }

    private fun keysClose() {
        keysReady = false
        runCatching { keysOut?.close() }
        runCatching { keysProc?.destroy() }
        keysProc = null; keysOut = null
    }

    /** Wayfinder Keys as Android lists it now (asked fresh, not a cached list), or null. */
    private fun keysListed(): InputDevice? = runCatching {
        val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "input")
        val iim = Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", android.os.IBinder::class.java).invoke(null, b)!!
        val ids = iim.javaClass.getMethod("getInputDeviceIds").invoke(iim) as IntArray
        val get = iim.javaClass.getMethod("getInputDevice", Int::class.javaPrimitiveType)
        ids.asSequence().mapNotNull { get.invoke(iim, it) as? InputDevice }
            .firstOrNull { KeysDevice.isOurs(it.name, it.vendorId, it.productId) }
    }.getOrNull()

    /** Android's focused screen now (where a device's keys go), read live; null = unknown (the key is injected). */
    private val focusedRootTask by lazy {
        runCatching {
            val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "activity_task")
            val atm = Class.forName("android.app.IActivityTaskManager\$Stub")
                .getMethod("asInterface", android.os.IBinder::class.java).invoke(null, b)!!
            atm to atm.javaClass.getMethod("getFocusedRootTaskInfo")
        }.getOrNull()
    }
    private fun focusedDisplay(): Int? {
        val (atm, m) = focusedRootTask ?: return null
        return runCatching { m.invoke(atm)?.let { it.javaClass.getField("displayId").getInt(it) } }.getOrNull()
    }
    /** 1.5-beta4 (O-Y-2): Android's focused screen and task now (display id, task id), read live; null = unknown. The hello's
     *  watch after a lock write ([ExtPads], [HelloRules.moved]). */
    internal fun focusedTask(): Pair<Int, Int>? {
        val (atm, m) = focusedRootTask ?: return null
        return runCatching { m.invoke(atm)?.let { it.javaClass.getField("displayId").getInt(it) to it.javaClass.getField("taskId").getInt(it) } }.getOrNull()
    }

    private fun prop(key: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
    }.getOrNull()

    /** Keyboard & mouse's key [code]: true = it went (or its press went) to Wayfinder Keys; false = inject it. */
    private fun keysKey(code: Int, down: Boolean, meta: Int, displayId: Int): Boolean {
        val alive = keysReady && keysProc?.isAlive == true
        if (keysReady && !alive) { Log.w(TAG, "Wayfinder Keys went away: the keys are injected"); keysClose() }
        // not made yet (a helper started while the deck was open missed its "KS"): made now, this key injected
        if (down && !alive) keysStart()
        if (!down) return when (keysRoute.release(code, alive)) {
            KeysRoute.Up.INJECT -> false
            KeysRoute.Up.DEVICE -> { keysWrite(code, false); true }
            KeysRoute.Up.NOTHING -> true        // the device went away and let go of it itself
        }
        // Android's focused screen and AYN's lock, read now (only for a key the device carries)
        val carried = alive && KeysDevice.scanOf(code) != null
        val focused = if (carried) focusedDisplay() else null
        val lock = if (carried) prop(KeysDevice.LOCK_PROP) else null
        val via = keysRoute.press(code, meta, displayId, alive, focused, lock, carried && BuildConfig.DEBUG && prop(KeysDevice.TRUST_LOCK_PROP) == "1")
        // one log line each time the way changes (for the device check), never one per key
        if (carried && via != keysLastVia) {
            keysLastVia = via
            Log.i(TAG, if (via) "Keyboard & mouse keys: Wayfinder Keys" else "Keyboard & mouse keys: injected (game $displayId, focused $focused, lock $lock)")
        }
        if (!via) return false
        if (!keysWrite(code, true)) { keysRoute.failed(code); return false }
        return true
    }
    private var keysLastVia: Boolean? = null

    private fun keysWrite(code: Int, down: Boolean): Boolean {
        val scan = KeysDevice.scanOf(code) ?: return false
        val out = keysOut ?: return false
        return try {
            out.write((KeysDevice.keyLine(scan, down) + "\n").toByteArray()); out.flush()
            if (down && BuildConfig.DEBUG) Log.d(TAG, "key $code → Wayfinder Keys")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Wayfinder Keys write: ${e.javaClass.simpleName}"); keysClose(); false
        }
    }

    // ── mouse (virtual uinput device) ───────────────────────────────────
    private var uinput: Process? = null
    private var uinputIn: OutputStream? = null
    /** How the Trackpad's tool starts (MouseGoneTest gives its own, to count the devices made). */
    internal var startUinput: () -> Process = { ProcessBuilder("/system/bin/uinput", "-").redirectErrorStream(true).start() }

    private fun ensureMouse(): OutputStream? {
        uinputIn?.let { if (uinput?.isAlive == true) return it }
        return try {
            val proc = startUinput()
            val out = proc.outputStream
            // EV_KEY(1) + EV_REL(2); BTN_LEFT/RIGHT/MIDDLE; REL_X, REL_Y, REL_HWHEEL, REL_WHEEL.
            out.write((
                """{"id":1,"command":"register","name":"Wayfinder Trackpad","vid":6969,"pid":2,"bus":"usb",""" +
                    """"configuration":[{"type":100,"data":[1,2]},{"type":101,"data":[272,273,274]},""" +
                    """{"type":102,"data":[0,1,6,8]}]}""" + "\n"
                ).toByteArray())
            out.flush()
            // Drain the tool's output so it never blocks on a full pipe.
            Thread { runCatching { proc.inputStream.copyTo(OutputStream.nullOutputStream()) } }.apply { isDaemon = true; start() }
            uinput = proc; uinputIn = out
            Thread.sleep(150)   // let the device register before the first event
            Log.i(TAG, "virtual mouse up")
            out
        } catch (e: Exception) {
            Log.w(TAG, "uinput mouse: ${e.message}"); null
        }
    }

    private fun mouse(events: IntArray) {
        val out = ensureMouse() ?: return
        val list = ArrayList<Int>(events.size + 3)
        events.forEach { list.add(it) }
        list.add(0); list.add(0); list.add(0)   // SYN_REPORT
        try {
            out.write(("""{"id":1,"command":"inject","events":[${list.joinToString(",")}]}""" + "\n").toByteArray())
            out.flush()
        } catch (e: Exception) {
            Log.w(TAG, "mouse write: ${e.message}"); release()
        }
    }

    fun release() {
        runCatching { uinputIn?.close() }
        runCatching { uinput?.destroy() }
        uinput = null; uinputIn = null
        Log.i(TAG, "virtual mouse released")
    }

    /** The app side went away (InputMonitorTool's "app socket closed"): the mouse AND Wayfinder Keys go at once, so the
     *  kernel lets go of any key still held on it now, not when the helper halts after its uninstall check (dfix3 review:
     *  up to 6 s of a held key, with the device's auto-repeat). "R" stays the mouse only. */
    fun exit() {
        if (backNode != null || backInjected) thorBack(false)   // 1.5-beta4: never a Back left down on the Thor's pad
        release()
        keysClose()
        Log.i(TAG, "Wayfinder Keys closed: the app side went away")
    }
}

/**
 * 1.5-beta4 (E1, 2026-12-04): which mouse lines may make the "Wayfinder Trackpad" when none is alive. Mouse mode's end at
 * sleep with the right trigger held sent "R" (the device went, the press with it), then the held click's "B 0 0": that up
 * made a new Trackpad, which stayed until the next "R". A press, a move or a wheel notch may make it; a button up never
 * does (nothing is down on a new device). Pure (MouseGoneTest).
 */
internal object MouseDeviceRules {
    /** [cmd] ("M", "B" or "W", [down] for "B") may make the device when none is there. */
    fun makes(cmd: String, down: Boolean): Boolean = cmd != "B" || down
    /** The line is written at all: on the live device ([alive]), or one it may make. */
    fun writes(cmd: String, down: Boolean, alive: Boolean): Boolean = alive || makes(cmd, down)
}

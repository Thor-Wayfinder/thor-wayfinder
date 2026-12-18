package app.wayfinder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sleep & standby. While the screen is off, turn off what drains the battery for
 * nothing (Wi-Fi, Bluetooth, a VPN, the audio DSP, file sync) and put back ONLY what we
 * turned off when it wakes; measure every sleep; keep the Thor asleep with its lid
 * closed. Everything goes through public commands (root `cmd wifi …`,
 * `cmd bluetooth_manager …`, `input keyevent KEYCODE_SLEEP`) or each app's own
 * documented automation intent.
 */
object SleepSettings {
    private lateinit var prefs: android.content.SharedPreferences
    val version = mutableIntStateOf(0)

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.applicationContext.getSharedPreferences("thor_sleep", Context.MODE_PRIVATE)
        otherSleepApp = findOtherSleepApp(ctx)
    }

    /** Another app that manages sleep / the lid is installed → ours stays hands-off by
     *  default (two apps toggling radios or forcing sleep would fight). Found by label or
     *  package name; never shown by name. */
    var otherSleepApp: String? = null
        private set

    private fun findOtherSleepApp(ctx: Context): String? = runCatching {
        val pm = ctx.packageManager
        pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }
            .firstOrNull { ai ->
                ai.packageName != ctx.packageName && (ai.packageName.contains("sleepmanager", true) ||
                    pm.getApplicationLabel(ai).toString().replace(" ", "").contains("sleepmanager", true))
            }?.packageName
    }.getOrNull()

    private fun b(k: String, d: Boolean) = if (::prefs.isInitialized) prefs.getBoolean(k, d) else d
    private fun i(k: String, d: Int) = if (::prefs.isInitialized) prefs.getInt(k, d) else d
    fun set(k: String, v: Boolean) { prefs.edit().putBoolean(k, v).apply(); version.intValue++ }
    fun set(k: String, v: Int) { prefs.edit().putInt(k, v).apply(); version.intValue++ }

    val enabled get() = b("enabled", false)
    val wifi get() = b("wifi", true)
    val bluetooth get() = b("bluetooth", false)       // off by default: controllers / earbuds
    val tailscale get() = b("tailscale", true)
    val jamesDsp get() = b("jamesdsp", false)
    val syncthing get() = b("syncthing", true)
    /** Seconds after screen-off before acting. */
    val graceSec get() = i("grace", GRACE_DEFAULT)
    /** Only below/above: 0 = no battery condition; else only when battery ≤ this %. */
    val maxBattery get() = i("max_battery", 0)
    val notCharging get() = b("not_charging", false)
    val batterySaverOnly get() = b("saver_only", false)
    /** Schedule: -1 = always; else hours [from, to) (wrapping past midnight). */
    val fromHour get() = i("from_hour", -1)
    val toHour get() = i("to_hour", 7)
    val lidProtection get() = b("lid", otherSleepApp == null)
    val pauseOnLid get() = b("lid_pause", true)
    /** 1.5-beta3 (GitHub D#149): a lid close that comes with the charger is a magnetic cable's magnet ([LidMagnet]). Off by default. */
    val lidMagnet get() = b("lid_magnet", false)
    /** 1.5-beta3 (GitHub D#149): the engine follows [lidMagnet] (the card's switch, or a restore that clears the file). */
    fun listen(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) { prefs.registerOnSharedPreferenceChangeListener(l) }
    fun unlisten(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    val sleepOnDisplayGone get() = b("display_gone", false)
    /** 1.5-beta4 (2026-12-05): the Wi-Fi scanner guard ([WifiScanGuard]); on by default, works with Sleep actions off. */
    val wifiGuard get() = b("wifi_guard", true)
    // 1.5-beta2 (big test t2, 2026-10-26): "Lid closed: Direct power off" (Q3) is removed before release: AYN's own
    // settings app already charges the battery whenever the screen sleeps. A test build's
    // "lid_direct" key may stay in thor_sleep (and in its backups): nothing reads it, restoring it changes nothing.

    val GRACE_OPTIONS = listOf(0, 5, 10, 60, 300, 600, 1800)
    /** 1.5-beta3 step H1: the wait before the sleep actions at first (s; the help text reads it). */
    const val GRACE_DEFAULT = 10
    fun graceLabel(s: Int) = when { s == 0 -> "Now"; s < 60 -> "$s s"; else -> "${s / 60} min" }
}

/** One measured sleep. */
data class SleepSession(val end: Long, val durMs: Long, val pctDrop: Float, val mAh: Int?, val deepPct: Int) {
    fun toJson() = JSONObject().put("end", end).put("dur", durMs).put("drop", pctDrop.toDouble()).put("mah", mAh ?: -1).put("deep", deepPct)
    val drainPerHour get() = if (durMs > 0) pctDrop / (durMs / 3_600_000f) else 0f
    companion object {
        fun fromJson(o: JSONObject) = SleepSession(o.getLong("end"), o.getLong("dur"), o.getDouble("drop").toFloat(),
            o.getInt("mah").takeIf { it >= 0 }, o.getInt("deep"))
    }
}

/** 1.5-beta3 (D-15, GSL-094): JamesDSP's two apps — the Sleep card shows for either, and the engine acts on the ones of them
 *  installed and running (it acted only on `james.dsp`: with the rootless one nothing turned off). Pure (SleepJamesDspTest). */
object SleepRules {
    /** JamesDSP (root) and Rootless JamesDSP: both answer the rootless app's SET_POWER_STATE broadcast. */
    val JAMESDSP = listOf("james.dsp", "me.timschneeberger.rootlessjamesdsp")
    /** The card is drawn: one of them is installed. */
    fun dspCard(installed: (String) -> Boolean): Boolean = JAMESDSP.any(installed)
    /** What going to sleep turns off: each one installed and running (only what runs: waking must not start one). */
    fun dspToTurnOff(installed: (String) -> Boolean, running: (String) -> Boolean): List<String> =
        JAMESDSP.filter { installed(it) && running(it) }
    /** What "did" records for [pkg] (woken: only that one back on). */
    fun dspDid(pkg: String): String = "jamesdsp:$pkg"
    /** The packages a "did" entry turns back on: its own one; an older record ("jamesdsp", before 1.5-beta3) every one installed. */
    fun dspToWake(did: String, installed: (String) -> Boolean): List<String> = when {
        did == "jamesdsp" -> JAMESDSP.filter(installed)
        did.startsWith("jamesdsp:") -> listOf(did.removePrefix("jamesdsp:")).filter { it in JAMESDSP && installed(it) }
        else -> emptyList()
    }

    /** 1.5-beta4 (2026-12-05, the Wi-Fi scanner hang): what Sleep's Wi-Fi item does at sleep. */
    enum class WifiAct { NOTHING, TURN_OFF }
    /** Wi-Fi on → turned off (and back on at the wake), in airplane mode too: Wi-Fi turned back on under airplane mode
     *  (wifi_on=2) used to be left alone, and its 35-minute scans asleep fed Android's scanner hang (WifiScanGuard). Off →
     *  nothing. [airplane] no longer changes the answer (kept so the rule says so). */
    fun wifiAction(@Suppress("UNUSED_PARAMETER") airplane: Boolean, wifiOn: Boolean): WifiAct =
        if (wifiOn) WifiAct.TURN_OFF else WifiAct.NOTHING
}

object SleepEngine {
    private const val TAG = "ThorSleep"
    private const val ACTION_ALARM = "app.wayfinder.SLEEP_ALARM"
    internal const val MIN_STATS_MS = 3 * 3_600_000L   // only long sleeps count for drain figures
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { app.getSharedPreferences("thor_sleep_state", Context.MODE_PRIVATE) }
    private var wakeLock: PowerManager.WakeLock? = null
    /** 1.5-beta3 (GitHub D#149): the lid as Wayfinder counts it (main thread): the sensor's, except a close that came with the
     *  charger while "Magnetic charging cable" is on ([LidMagnet]). The lid guard and the screen-on sleep read this. */
    private val magnet = LidMagnet()
    val lidClosed: Boolean get() = magnet.closed
    /** 1.5-beta2 (Q3 review; kept when the lid card went, big test t2): lid events seen ([onLid], main thread): the start's
     *  `dumpsys window` probe counts only if none came while it ran (a newer event's [lidClosed] wins: the lid guard's). */
    @Volatile private var lidEvents = 0
    /** 1.5-beta3 (GitHub D#149): keeps the CPU up through a [LidMagnet] wait (a handler post doesn't wake a suspended CPU).
     *  Its own lock, not reference counted (each wait acquires it again), never [wakeLock] (the screen-on releases that). */
    private var magnetWake: PowerManager.WakeLock? = null
    internal const val MAGNET_WAKE_MARGIN_MS = 500L
    /** The charger is watched (only while the option is on: off, no receiver at all). */
    private var watchingPlug = false
    private var started = false

    // ── lifecycle ────────────────────────────────────────────────────────
    fun start(ctx: Context) {
        if (started) return
        app = ctx.applicationContext
        SleepSettings.init(app)
        app.registerReceiver(alarmReceiver, IntentFilter(ACTION_ALARM), Context.RECEIVER_NOT_EXPORTED)
        app.getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, main)
        refreshExternal()
        // Exact alarms for the 1–30 min delays: special access, granted through the root
        // bridge (plug and play — no trip to "Alarms & reminders").
        if (!app.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
            Thread { PServiceBridge.exec("appops set ${app.packageName} SCHEDULE_EXACT_ALARM allow") }.start()
        // 1.5-beta3 (GitHub D#149): the charger watch first (the probe reads its plug), then the option's changes
        SleepSettings.listen(prefsListener)
        syncMagnet()
        // `dumpsys window` lists a lid state per display policy (LID_ABSENT, LID_OPEN…).
        // 1.5-beta2 (Q3 review): a lid event while the probe runs is newer than what it read: the probe's lid state is dropped
        // 1.5-beta3 (GitHub D#149): the check and the result on the main thread, where every lid event lands (no race)
        val seen = lidEvents
        Thread {
            val closed = PServiceBridge.exec("dumpsys window | grep -c mLidState=LID_CLOSED")?.trim()?.toIntOrNull()?.let { it > 0 }
            main.post { if (lidEvents == seen) applyLid(magnet.probe(closed == true, SleepSettings.lidMagnet)) }
        }.start()
        started = true
        // A sleep that was running when we died (the battery ran out overnight, a reboot): with
        // the screen already on no screen-on comes — put the radios back now (review 2026-09-25)
        if (prefs.getBoolean("asleep", false) && app.getSystemService(PowerManager::class.java).isInteractive)
            Thread { log("Started while marked asleep: waking up"); wakeUp() }.start()
    }

    // ── screen off / on (from the service's screen receiver) ─────────────
    fun onScreenOff() {
        if (!started) return
        beginSession()
        if (!SleepSettings.enabled) return
        val why = blockReason()
        if (why != null) { log("Screen off, no sleep actions: $why"); return }
        val g = SleepSettings.graceSec
        if (g <= 30) {
            // Short grace: hold a partial wake lock so it runs before the CPU suspends.
            wakeLock = app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Wayfinder:sleep").apply { acquire((g + 20) * 1000L) }
            main.postDelayed(goToSleep, g * 1000L)
        } else {
            // Exact: an inexact alarm may land up to ~75 % late ("1 min" became 1 min 42 s).
            val am = app.getSystemService(AlarmManager::class.java)
            val at = SystemClock.elapsedRealtime() + g * 1000L
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent())
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent())
        }
        log("Screen off: sleep actions in ${SleepSettings.graceLabel(g)}")
    }

    fun onScreenOn() {
        if (!started) return
        main.removeCallbacks(goToSleep)
        runCatching { app.getSystemService(AlarmManager::class.java).cancel(alarmIntent()) }
        releaseWakeLock()
        endSession()
        if (prefs.getBoolean("asleep", false)) Thread { wakeUp() }.start()
        maybeLidSleep("screen turned on")
    }

    // ── lid (hall sensor, from the root input helper) ────────────────────
    fun onLid(closed: Boolean) {
        lidEvents++                                     // 1.5-beta2 (Q3 review): the start's probe is older now
        log(if (closed) "Lid closed" else "Lid opened")   // the sensor, as it reads
        ScreenLog.lid(closed)                            // 1.5 (GitHub #159): the Screen log too
        // 1.5-beta3 (GitHub D#149): LidMagnet says whether this close or open counts (off: every event, as before)
        applyLid(magnet.onLid(closed, SystemClock.elapsedRealtime(), SleepSettings.lidMagnet))
    }

    /** What a lid close or open does: [onLid]'s body until 1.5-beta3, moved as it was (nothing cut); [LidMagnet] says when. */
    private fun lidActs(closed: Boolean) {
        main.removeCallbacks(lidGuard); guardTries = 0; hotLogged = false
        if (!closed && hotDropped) {
            hotDropped = false
            val mode = Settings.System.getInt(app.contentResolver, "performance_mode", 0).coerceIn(0, 2)
            // 1.5.1 (review of #170): put back exactly what the drop wrote, whatever holds the CPU now (a holder can appear while the
            // lid is closed: the user's own AYN value back is no fight, perf_ours does the same under a tuner)
            if (hotWrote) Thread { PServiceBridge.exec("setprop persist.vendor.debug.mode $mode") }.start()
            hotWrote = false
            PerfProfiles.forget(); ForegroundAppService.reapplyPolicy()   // a game's own mode comes back too
            log("Lid opened: performance back to normal")
        }
        if (!closed) return
        if (SleepSettings.pauseOnLid && !externalDisplay()) pauseMedia()
        main.postDelayed({ maybeLidSleep("lid closed") }, 1500)
        main.postDelayed(lidGuard, GUARD_MS)
    }

    // ── 1.5-beta3 (GitHub D#149): Magnetic charging cable ───────────────
    /** Runs a [LidMagnet] step (main thread): its log line, the body it names, then its wait (a tick and a wake lock) or none. */
    private fun applyLid(s: LidMagnet.Step) {
        s.why?.let { log(it) }
        when (s.act) {
            LidMagnet.Act.CLOSE -> lidActs(true)
            LidMagnet.Act.OPEN -> lidActs(false)
            LidMagnet.Act.NONE -> {}
        }
        main.removeCallbacks(magnetTick)
        val at = s.at
        if (magnet.waiting && at != null) {
            main.postDelayed(magnetTick, (at - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            runCatching {
                val wl = magnetWake ?: app.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Wayfinder:lidMagnet").also { it.setReferenceCounted(false); magnetWake = it }
                wl.acquire(LidMagnet.WINDOW_MS + MAGNET_WAKE_MARGIN_MS)
            }
        } else runCatching { magnetWake?.takeIf { it.isHeld }?.release() }
    }

    private val magnetTick = Runnable { applyLid(magnet.onTimer(SystemClock.elapsedRealtime())) }

    /** The charger, watched only while the option is on: acts (and logs) only when "plugged" changes. */
    private val plugReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i == null || isInitialStickyBroadcast) return
            val p = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (p == magnet.plugged) return
            log(if (p) "Charger connected" else "Charger unplugged")
            applyLid(magnet.onPlug(p, SystemClock.elapsedRealtime(), SleepSettings.lidMagnet))
        }
    }

    /** Any change in thor_sleep (the switch; a restore clears the file first, key null): [syncMagnet] sorts it out. Held
     *  here, strongly (Android keeps these listeners weakly). */
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> syncMagnet() }

    /** The watch follows the option (idempotent): on → watch the charger, its plug now (no time: long ago), then
     *  [LidMagnet.setOn]; off → stop watching, the lid as its sensor reads it. */
    private fun syncMagnet() {
        val on = SleepSettings.lidMagnet
        if (on == watchingPlug) return
        watchingPlug = on
        if (on) {
            val sticky = runCatching {
                app.registerReceiver(plugReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, main, Context.RECEIVER_NOT_EXPORTED)
            }.getOrNull()
            magnet.knowPlugged((sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
            applyLid(magnet.setOn(true))
        } else {
            runCatching { app.unregisterReceiver(plugReceiver) }
            applyLid(magnet.setOn(false))
        }
    }

    private fun pauseMedia() {
        val am = app.getSystemService(android.media.AudioManager::class.java)
        if (!am.isMusicActive) return
        for (a in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(a, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE))
        log("Lid closed: paused what was playing")
    }

    // ── lid guard: airtight in a case ─────────────────────────────────────
    // A single "go to sleep" isn't enough: an app can hold the screen on, a key press can
    // land again, and a Thor awake in a closed case burns its OLED and cooks. While the lid
    // is closed (and not docked) this checks every few seconds: screen on → sleep again
    // (after 3 misses, the power key); running hot → stop the music, performance Standard.
    /** 1.5-beta3 step H1: internal, so the help text reads them (never typed); [LID_TRIES] wakes, then the power key. */
    internal const val GUARD_MS = 5_000L
    internal const val HOT_C = 45f
    internal const val LID_TRIES = 3
    private var guardTries = 0
    private var hotLogged = false
    /** The heat guard dropped performance: undone when the lid opens (it stayed at Standard —
     *  a persist prop, even across a reboot — review 2026-09-25). */
    @Volatile private var hotDropped = false
    /** 1.5.1: the drop really wrote the prop (no CPU holder then): only then does the lid's opening write it back. */
    @Volatile private var hotWrote = false
    private val lidGuard: Runnable = object : Runnable {
        override fun run() {
            if (!lidClosed || !SleepSettings.lidProtection) return
            if (externalDisplay()) { main.postDelayed(this, GUARD_MS * 4); return }
            val pm = app.getSystemService(PowerManager::class.java)
            if (pm.isInteractive) {
                guardTries++
                val key = if (guardTries > LID_TRIES) "KEYCODE_POWER" else "KEYCODE_SLEEP"
                log("Lid guard: screen still on in the case (try $guardTries). $key")
                Thread { PServiceBridge.exec("input keyevent $key") }.start()
            } else guardTries = 0
            val t = batteryTempC()
            if (t != null && t >= HOT_C) {
                if (!hotLogged) {
                    // Once per hot spell. Only the PROP (what acts): writing the performance
                    // SETTING to Standard makes AYN drop the fan to Quiet — less cooling (§2).
                    log("Lid guard: ${"%.1f".format(t)} °C in the case. Stopping the music, performance to Standard")
                    hotLogged = true
                    pauseMedia()
                    hotDropped = true
                    // with ClusterTune / Pulse, or any app holding the CPU limits, the CPU is theirs: the music still stops
                    if (Tuners.installed(app) == null) { hotWrote = true; Thread { PServiceBridge.exec("setprop persist.vendor.debug.mode 0") }.start() }
                }
            } else if (t != null && t < HOT_C - 3) hotLogged = false
            // (Runs only while the CPU is awake — asleep, nothing heats up. 1.5-beta4: except Android's stuck Wi-Fi scanner on
            // a plugged-in Thor, awake with its screens off: WifiScanGuard's own tick watches that.)
            main.postDelayed(this, GUARD_MS)
        }
    }

    private fun batteryTempC(): Float? = runCatching {
        app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.div(10f)
    }.getOrNull()

    /** Screen on with the lid closed (a controller press, a notification, the power
     *  button in a bag…) → back to sleep — unless docked on an external display. */
    private fun maybeLidSleep(why: String) {
        if (!SleepSettings.lidProtection || !lidClosed) return
        if (externalDisplay()) { log("Lid closed but an external display is connected: staying awake (docked)"); return }
        main.postDelayed({
            val pm = app.getSystemService(PowerManager::class.java)
            if (lidClosed && pm.isInteractive) {
                log("Screen on with the lid closed ($why): back to sleep")
                Thread { PServiceBridge.exec("input keyevent KEYCODE_SLEEP") }.start()
            }
        }, 1200)
    }

    // A removed display can't be inspected any more → remember the external ones.
    private val externalIds = java.util.Collections.synchronizedSet(HashSet<Int>())

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { refreshExternal() }
        override fun onDisplayChanged(id: Int) {}
        override fun onDisplayRemoved(id: Int) {
            val wasExternal = externalIds.remove(id)
            if (!wasExternal) return
            log("External display disconnected")
            if (SleepSettings.sleepOnDisplayGone && externalIds.isEmpty()) {
                log("…going to sleep (setting on)")
                Thread { PServiceBridge.exec("input keyevent KEYCODE_SLEEP") }.start()
            }
        }
    }

    /** The external monitors / docks now, as [ScreenRules.classify] counts them ([Dock]'s rule: its display type, the panels'
     *  names only when the type can't be read). Never the simulated display: the fake dock must not put the device to sleep
     *  when it is removed. GitHub #153: a public virtual display (scrcpy) no longer counts. */
    private fun refreshExternal() {
        // slice 7d-2 (GitHub #153): the TVs as the screens read them ([Screens.tvs]): a plugged-in screen that is the second
        // screen (a dual screen add-on) is no TV, so it doesn't keep a closed lid awake nor sleep the device when it goes
        Screens.tvs(app.getSystemService(DisplayManager::class.java).displays, fakeDock = false).forEach { externalIds.add(it) }
    }

    private fun externalDisplay(): Boolean { refreshExternal(); return externalIds.isNotEmpty() }

    // ── conditions ───────────────────────────────────────────────────────
    private fun blockReason(): String? {
        val bm = app.getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (SleepSettings.maxBattery in 1 until 100 && pct > SleepSettings.maxBattery) return "battery $pct % > ${SleepSettings.maxBattery} %"
        if (SleepSettings.notCharging && bm.isCharging) return "charging"
        if (SleepSettings.batterySaverOnly && !app.getSystemService(PowerManager::class.java).isPowerSaveMode) return "Battery Saver is off"
        val from = SleepSettings.fromHour
        if (from >= 0) {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val to = SleepSettings.toHour
            val inWindow = if (from <= to) h in from until to else h >= from || h < to
            if (!inWindow) return "outside the schedule (${from}:00 to ${to}:00)"
        }
        if (externalDisplay()) return "docked on an external display"
        return null
    }

    // ── the actions ──────────────────────────────────────────────────────
    private val goToSleep = Runnable { Thread { sleepActions(); releaseWakeLock() }.start() }

    private val alarmReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (app.getSystemService(PowerManager::class.java).isInteractive) return
            val wl = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Wayfinder:sleepAlarm")
            wl.acquire(20_000)
            Thread { try { sleepActions() } finally { wl.release() } }.start()
        }
    }

    private fun alarmIntent() = PendingIntent.getBroadcast(app, 7, Intent(ACTION_ALARM).setPackage(app.packageName),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun releaseWakeLock() { runCatching { wakeLock?.takeIf { it.isHeld }?.release() }; wakeLock = null }

    @Synchronized private fun sleepActions() {
        if (app.getSystemService(PowerManager::class.java).isInteractive) return   // woke during the grace
        val did = mutableListOf<String>()
        val cr = app.contentResolver
        if (SleepSettings.wifi) {
            val on = app.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled
            // 1.5-beta4: in airplane mode too (SleepRules.wifiAction); waking turns it back on with the same command
            val airplane = Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            when (SleepRules.wifiAction(airplane, on)) {
                SleepRules.WifiAct.NOTHING -> log("Wi-Fi: already off, nothing to do")
                SleepRules.WifiAct.TURN_OFF -> {
                    PServiceBridge.exec("cmd wifi set-wifi-enabled disabled")
                    did += "wifi"   // recorded even if slow to confirm: it can go off late, and must come back
                    if (waitFor { !app.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled }) log("Wi-Fi: turned off")
                    else log("Wi-Fi: turning off not confirmed yet")
                }
            }
        }
        if (SleepSettings.bluetooth) {
            if (Settings.Global.getInt(cr, "bluetooth_on", 0) == 0) log("Bluetooth: already off, nothing to do")
            else {
                PServiceBridge.exec("cmd bluetooth_manager disable")
                did += "bt"
                if (waitFor { Settings.Global.getInt(cr, "bluetooth_on", 1) == 0 }) log("Bluetooth: turned off")
                else log("Bluetooth: turning off not confirmed yet")
            }
        }
        if (SleepSettings.tailscale && installed(TAILSCALE)) {
            if (!vpnActive()) log("Tailscale: not connected, nothing to do")
            else {
                sendTailscale(false)
                if (waitFor(6000) { !vpnActive() }) { did += "tailscale"; log("Tailscale: disconnected") }
                else log("Tailscale: disconnect FAILED (its intent didn't work)")
            }
        }
        // (Not while Wayfinder's speaker fix is on: it has the DSP app paused already — turning
        // it "back on" at wake would stack two EQs.)
        // only what is RUNNING: waking used to start them even when the user had them off (review)
        if (SleepSettings.jamesDsp && !SpeakerTune.enabled) for (p in SleepRules.dspToTurnOff(::installed, ::running)) {
            sendJamesDsp(false, listOf(p)); did += SleepRules.dspDid(p); log("JamesDSP ($p): turned off")
        }
        if (SleepSettings.syncthing) SYNCTHING.filter { installed(it) && running(it) }.forEach { p ->
            app.sendBroadcast(Intent("$p.action.STOP").setPackage(p)); did += "sync:$p"; log("Syncthing ($p): stop sent")
        }
        // MERGE with what an earlier, interrupted run recorded (else a radio it turned off is
        // "already off" now and would never come back), and commit before looking at the screen.
        val before = prefs.getString("did", "").orEmpty().split(',').filter { it.isNotBlank() }
        prefs.edit().putBoolean("asleep", true).putString("did", (before + did).distinct().joinToString(",")).commit()
        // Woken while we were at it (the actions take up to ~12 s): undo right away — the
        // screen-on handler already ran and found nothing to restore.
        if (app.getSystemService(PowerManager::class.java).isInteractive) { log("Woke up during the sleep actions: undoing"); wakeUp() }
    }

    private fun running(pkg: String): Boolean =
        Shell.isPkg(pkg) && !PServiceBridge.exec("pidof $pkg").isNullOrBlank()

    private fun wakeUp() {
        val did = prefs.getString("did", "").orEmpty().split(',').filter { it.isNotBlank() }
        prefs.edit().putBoolean("asleep", false).remove("did").apply()
        if (did.isEmpty()) return
        for (d in did) when {
            d == "wifi" -> { PServiceBridge.exec("cmd wifi set-wifi-enabled enabled"); log("Wi-Fi: back on") }
            d == "bt" -> { PServiceBridge.exec("cmd bluetooth_manager enable"); log("Bluetooth: back on") }
            d == "tailscale" -> {
                // Only once there's a network to reconnect over.
                waitFor(15_000) { networkUp() }
                sendTailscale(true)
                log(if (waitFor(8000) { vpnActive() }) "Tailscale: reconnected" else "Tailscale: reconnect sent (not confirmed)")
            }
            d == "jamesdsp" || d.startsWith("jamesdsp:") -> { sendJamesDsp(true, SleepRules.dspToWake(d, ::installed)); log("JamesDSP: back on") }
            d.startsWith("sync:") -> {
                val p = d.removePrefix("sync:")
                waitFor(15_000) { networkUp() }
                app.sendBroadcast(Intent("$p.action.START").setPackage(p)); log("Syncthing ($p): start sent")
            }
        }
    }

    // ── integrations (each app's own public automation intent) ───────────
    private const val TAILSCALE = "com.tailscale.ipn"
    private const val JAMESDSP = "james.dsp"
    private val SYNCTHING = listOf("com.nutomic.syncthingandroid", "com.github.catfriend1.syncthingandroid")

    private fun sendTailscale(connect: Boolean) = app.sendBroadcast(
        Intent(if (connect) "com.tailscale.ipn.CONNECT_VPN" else "com.tailscale.ipn.DISCONNECT_VPN")
            .setClassName(TAILSCALE, "com.tailscale.ipn.IPNReceiver"))

    private fun sendJamesDsp(on: Boolean) = sendJamesDsp(on, SleepRules.JAMESDSP.filter { installed(it) })

    /** 1.5-beta3 (D-15): to [to] only (the ones that were running). */
    private fun sendJamesDsp(on: Boolean, to: List<String>) {
        val action = "me.timschneeberger.rootlessjamesdsp.SET_POWER_STATE"
        for (p in to) app.sendBroadcast(Intent(action).setPackage(p).putExtra("rootlessjamesdsp.enabled", on))
    }

    private fun installed(p: String) = runCatching { app.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false)

    private fun vpnActive(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    private fun networkUp(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun waitFor(ms: Long = 3000, ok: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (runCatching(ok).getOrDefault(false)) return true; Thread.sleep(200) }
        return runCatching(ok).getOrDefault(false)
    }

    // ── measuring sleeps ─────────────────────────────────────────────────
    private fun battery(): Pair<Float, Int?> {
        val bm = app.getSystemService(BatteryManager::class.java)
        val uAh = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).takeIf { it > 0 }
        val full = fullCapacityUah()
        val pct = if (uAh != null && full != null) 100f * uAh / full else bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toFloat()
        return pct to uAh
    }

    /** Learned full-charge capacity (µAh), else the design capacity. */
    fun fullCapacityUah(): Long? = listOf("charge_full", "charge_full_design").firstNotNullOfOrNull {
        runCatching { java.io.File("/sys/class/power_supply/battery/$it").readText().trim().toLong() }.getOrNull()?.takeIf { v -> v > 0 }
    }

    private fun beginSession() {
        val (pct, uAh) = battery()
        prefs.edit().putLong("s_real", SystemClock.elapsedRealtime()).putLong("s_up", SystemClock.uptimeMillis())
            .putFloat("s_pct", pct).putLong("s_uah", uAh?.toLong() ?: -1)
            .putBoolean("s_charging", app.getSystemService(BatteryManager::class.java).isCharging).apply()
    }

    private fun endSession() {
        val r0 = prefs.getLong("s_real", -1)
        if (r0 < 0) return
        val dur = SystemClock.elapsedRealtime() - r0
        val upDur = SystemClock.uptimeMillis() - prefs.getLong("s_up", 0)
        val charging = prefs.getBoolean("s_charging", false) || app.getSystemService(BatteryManager::class.java).isCharging
        prefs.edit().remove("s_real").apply()
        if (dur < SESSION_MIN_MS || charging || upDur < 0) return            // too short, or on the charger
        val (pct, uAh) = battery()
        val u0 = prefs.getLong("s_uah", -1)
        val s = SleepSession(
            end = System.currentTimeMillis(), durMs = dur,
            pctDrop = (prefs.getFloat("s_pct", pct) - pct).coerceAtLeast(0f),
            mAh = if (u0 > 0 && uAh != null) ((u0 - uAh) / 1000).toInt().coerceAtLeast(0) else null,
            deepPct = (100 * (dur - upDur) / dur).toInt().coerceIn(0, 100),
        )
        val list = sessions().toMutableList().apply { add(0, s) }.take(60)
        prefs.edit().putString("sessions", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
        log("Slept ${fmtDur(dur)}: −${"%.1f".format(s.pctDrop)} %${s.mAh?.let { " ($it mAh)" } ?: ""}, deep sleep ${s.deepPct} %")
        SleepSettings.version.intValue++
    }

    fun sessions(): List<SleepSession> = runCatching {
        val a = JSONArray(prefs.getString("sessions", "[]"))
        (0 until a.length()).map { SleepSession.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    /** The days the Standby panel's figures cover; 1.5-beta3 step H0: a named constant, so the help text reads it (never typed). */
    const val STATS_DAYS = 7
    /** 1.5-beta3 step H1: a sleep shorter than this isn't recorded (the help text reads it). */
    internal const val SESSION_MIN_MS = 60_000L
    /** Long sleeps of the last [STATS_DAYS] days (the ones drain figures use). */
    fun qualifying(): List<SleepSession> {
        val since = System.currentTimeMillis() - STATS_DAYS * 86_400_000L
        return sessions().filter { it.durMs >= MIN_STATS_MS && it.end >= since }
    }

    fun fmtDur(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }

    // ── activity log ─────────────────────────────────────────────────────
    fun log(msg: String) {
        Log.d(TAG, msg)
        if (!::app.isInitialized) return
        val t = java.text.SimpleDateFormat("dd MMM HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val a = runCatching { JSONArray(prefs.getString("log", "[]")) }.getOrDefault(JSONArray())
        val out = JSONArray().put("$t  $msg")
        for (i in 0 until minOf(a.length(), 79)) out.put(a.getString(i))
        prefs.edit().putString("log", out.toString()).apply()
        SleepSettings.version.intValue++
    }

    fun logLines(): List<String> = runCatching {
        val a = JSONArray(prefs.getString("log", "[]")); (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())
}

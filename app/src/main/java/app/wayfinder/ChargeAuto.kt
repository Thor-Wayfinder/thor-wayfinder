package app.wayfinder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/*
 * 1.5.1 (disc): GitHub D163, "Rest the battery by itself" (Battery page). AYN's Direct power (Charging.kt) turned on and off by
 * a simple rule: plugged in at or above a level, or while a game is open (the level as a floor). Off by default: nothing
 * changes for anyone who never picks it. No sleep rule (AYN's settings app charges the battery whenever the screen sleeps,
 * whatever Direct power says; decided 2026-10-26: "no sleep-time or lid-time charging"), no power-draw
 * rule (the draw on the charger is approximate and moves every second: it would flap). Writes only through Charging.set
 * (AYN's setting, then its node checked): the node alone would be put back from the setting at the next wake.
 */

/** 1.5.1 (disc): the rule, pure (DirectAutoRulesTest). */
object DirectAutoRules {
    enum class Mode(val key: String) { OFF("off"), LEVEL("level"), PLAYING("playing") }
    val LEVELS = listOf(20, 40, 60, 80)
    const val DEFAULT_LEVEL = 60
    /** Once Wayfinder turned it on, it stays on down to the level minus this (no on / off at every percent). */
    const val SLACK = 3

    /** A stored key: unknown or absent = [Mode.OFF]. */
    fun mode(key: String?): Mode = Mode.values().firstOrNull { it.key == key } ?: Mode.OFF
    /** A stored level: one of [LEVELS], else the default. */
    fun level(n: Int?): Int = n?.takeIf { it in LEVELS } ?: DEFAULT_LEVEL

    /** Should Direct power be on now? [holding]: Wayfinder holds it on (the slack applies). */
    fun wants(mode: Mode, plugged: Boolean, level: Int?, playing: Boolean, at: Int, holding: Boolean): Boolean =
        mode != Mode.OFF && plugged && level != null && (mode == Mode.LEVEL || playing) && level >= (if (holding) at - SLACK else at)

    enum class Step { NONE, TURN_ON, GIVE_BACK, LET_GO }
    /** [held]: Wayfinder turned it on and holds it. [stoodDown]: turned off by hand while held, nothing until the unplug. */
    data class State(val held: Boolean, val stoodDown: Boolean)

    /** What to do now, and the state after it. [on]: AYN's setting now. A user's own On (not held) is never touched. */
    fun step(want: Boolean, on: Boolean, plugged: Boolean, awake: Boolean, s: State): Pair<Step, State> = when {
        !plugged -> when {
            s.held && on -> Step.GIVE_BACK to State(held = false, stoodDown = false)
            s.held -> Step.LET_GO to State(held = false, stoodDown = false)
            else -> Step.NONE to s.copy(stoodDown = false)
        }
        !awake -> Step.NONE to s
        s.stoodDown -> Step.NONE to s
        s.held && !on -> Step.LET_GO to State(held = false, stoodDown = true)
        want && !on && !s.held -> Step.TURN_ON to s.copy(held = true)
        !want && s.held && on -> Step.GIVE_BACK to s.copy(held = false)
        else -> Step.NONE to s
    }

    /** 1.5.1 (final review): the option set to Off ends a stand-down (the battery isn't watched then, so no unplug would
     *  end it): a later pick starts afresh, not "off by hand" for a hand change days old. */
    fun forMode(mode: Mode, s: State): State = if (mode == Mode.OFF && s.stoodDown) s.copy(stoodDown = false) else s

    /** 1.5.1 (final review): after a TURN_ON write. [took]: AYN's setting reads On now. Not taken (no root bridge): nothing is
     *  held, and it is no hand change (no stand-down, no "off by hand"). */
    fun afterTurnOn(took: Boolean, s: State): State = if (!took && s.held) s.copy(held = false) else s

    // the words (pills and the card); plain, no dashes (DirectAutoRulesTest)
    fun onLevel(n: Int) = "Direct power on at $n %: the battery rests"
    const val ON_PLAYING = "Direct power on while you play: the battery rests"
    const val BACK = "The battery charges again"
    val MODE_LABELS = listOf("Off", "At a level", "While playing")
    const val LEVEL_LABEL = "From this level"
    const val STOOD_DOWN = " · Off by hand until you unplug"

    fun cardLine(mode: Mode, at: Int, stoodDown: Boolean): String = when (mode) {
        Mode.OFF -> "Off: only the switch above turns it on"
        Mode.LEVEL -> "On at $at % and above while plugged in: charging stops there and the battery rests"
        Mode.PLAYING -> "While a game is open and plugged in, from $at %: the battery rests and stays cooler"
    } + (if (stoodDown && mode != Mode.OFF) STOOD_DOWN else "")
}

/**
 * 1.5.1 (disc): the runtime. Started by the service ([start] beside SleepEngine), stopped with it ([stop]: gives Direct power
 * back if it holds it). Settings in thor_settings (backed up): `direct_auto`, `direct_auto_at`. Its held mark in its OWN file
 * "charge_auto" (not in Backup.FILES, like Dock's "dock"): a restore never carries a stale hold. Watches the battery only while
 * the option is on or it holds Direct power; a 15 s look while plugged in with While playing (a game opening or closing).
 */
object DirectAuto {
    private const val TAG = "ThorDirectAuto"
    private const val POLL_MS = 15_000L
    const val FILE = "charge_auto"

    /** A game open on a lit screen (the service sets it: its own game check). */
    @Volatile var playing: () -> Boolean = { false }

    /** Compose state (the Battery cards read it). */
    var held by mutableStateOf(false)
        private set
    var stoodDown by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var settings: SharedPreferences? = null
    private var marks: SharedPreferences? = null
    private var watching = false
    private var polling = false
    /** A write in flight (Charging.set takes up to 2 s): no tick reads AYN's setting meanwhile (it would look "off by hand"). */
    @Volatile private var writing = false
    /** 1.5.1 (final review): the write in flight is a TURN_ON (its setting may still read Off), and [stop] came meanwhile:
     *  that On is given back once it lands. Main thread. */
    private var turningOn = false
    private var giveBackAfter = false
    /** 1.5.1 (final review): a TURN_ON that didn't take (no root bridge): no retry at every battery change until the unplug. */
    private var failed = false

    fun start(ctx: Context) {
        if (app != null) return
        val a = ctx.applicationContext
        app = a
        settings = a.getSharedPreferences("thor_settings", Context.MODE_PRIVATE).also { it.registerOnSharedPreferenceChangeListener(prefsListener) }
        marks = a.getSharedPreferences(FILE, Context.MODE_PRIVATE).also {
            held = it.getBoolean("held", false); stoodDown = it.getBoolean("stood_down", false)
        }
        tick()
    }

    /** The service is going (or Wayfinder turned off): stop watching; Direct power back as it was if Wayfinder holds it. */
    fun stop() {
        val a = app ?: return
        main.removeCallbacks(poll); polling = false
        if (watching) { runCatching { a.unregisterReceiver(batteryReceiver) }; watching = false }
        settings?.unregisterOnSharedPreferenceChangeListener(prefsListener)
        when {
            // 1.5.1 (final review): a TURN_ON still being written (Charging.set waits behind any other write, up to 2 s): AYN's
            // setting may still read Off here; it is given back once it lands (write's callback), never left on unheld
            turningOn -> { Log.i(TAG, "Wayfinder stops: Direct power given back once its write lands"); giveBackAfter = true }
            held && Charging.directOn(a) -> { Log.i(TAG, "Wayfinder stops: Direct power given back"); giveBack(a) }
        }
        failed = false
        save(DirectAutoRules.State(held = false, stoodDown = false))
        playing = { false }
        app = null; settings = null; marks = null
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { if (i != null && !isInitialStickyBroadcast) tick() }
    }

    /** Held strongly (Android keeps these listeners weakly). Only its two keys (and a restore's clear: key null). */
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
        if (k == null || k == "direct_auto" || k == "direct_auto_at") main.post { tick() }
    }

    private val poll = Runnable { polling = false; tick() }

    /** Main thread. Reads the option, the charger and the screen, runs one [DirectAutoRules.step]. */
    fun tick() {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { tick() }; return }
        val a = app ?: return
        val st = settings ?: return
        if (writing) return
        val mode = DirectAutoRules.mode(st.getString("direct_auto", null))
        val at = DirectAutoRules.level(st.getInt("direct_auto_at", DirectAutoRules.DEFAULT_LEVEL))
        val n = Charging.now(a)
        val awake = runCatching { a.getSystemService(PowerManager::class.java).isInteractive }.getOrDefault(true)
        val game = mode == DirectAutoRules.Mode.PLAYING && n.plugged && awake && runCatching { playing() }.getOrDefault(false)
        if (!n.plugged) failed = false              // 1.5.1 (final review): a failed On is tried again after an unplug
        val want = DirectAutoRules.wants(mode, n.plugged, n.level, game, at, held) && !failed
        val (step, raw) = DirectAutoRules.step(want, n.direct, n.plugged, awake, DirectAutoRules.State(held, stoodDown))
        val next = DirectAutoRules.forMode(mode, raw)   // 1.5.1 (final review): Off ends a stand-down (no unplug is seen then)
        when (step) {
            DirectAutoRules.Step.TURN_ON -> {
                Log.i(TAG, "Direct power on: $mode, battery ${n.level} %, level $at")
                // 1.5.1 (final review): the pill once the write took (no root bridge: nothing changed, nothing said)
                write(a, true) {
                    // 1.5.1 (disc, review): never `done`: a change of AYN's setting the user didn't just make always shows
                    Overlays.pill(if (mode == DirectAutoRules.Mode.PLAYING) DirectAutoRules.ON_PLAYING else DirectAutoRules.onLevel(at),
                        CueOrigin.System, group = "direct_auto")
                }
            }
            DirectAutoRules.Step.GIVE_BACK -> {
                Log.i(TAG, "Direct power given back: $mode, plugged ${n.plugged}, battery ${n.level} %, game $game")
                write(a, false)
                if (n.plugged) Overlays.pill(DirectAutoRules.BACK, CueOrigin.System, group = "direct_auto")
            }
            DirectAutoRules.Step.LET_GO -> Log.i(TAG, if (raw.stoodDown) "Direct power turned off by hand: standing down until unplugged"
                else "Unplugged after a hand change: nothing held")
            DirectAutoRules.Step.NONE -> {}
        }
        if (next != DirectAutoRules.State(held, stoodDown)) save(next)
        follow(a, mode, n.plugged)
    }

    /** [landed]: a TURN_ON took (AYN's setting reads On), main thread. */
    private fun write(a: Context, on: Boolean, landed: () -> Unit = {}) {
        writing = true; turningOn = on
        Charging.set(a, direct = on) {
            val took = !on || Charging.directOn(a)  // 1.5.1 (final review): read back (no root bridge = the setting unchanged)
            main.post {
                writing = false; turningOn = false
                // 1.5.1 (final review): stop() came while this On was in flight: give it back now that it landed
                if (on && giveBackAfter) { giveBackAfter = false; giveBack(a); return@post }
                if (on && app != null) {
                    val s = DirectAutoRules.State(held, stoodDown)
                    val after = DirectAutoRules.afterTurnOn(took, s)
                    // 1.5.1 (final review): not taken is no hand change: nothing held, no stand-down, quiet until the unplug
                    if (took) landed() else { Log.w(TAG, "Direct power didn't turn on (root bridge?): nothing held until unplugged"); failed = true }
                    if (after != s) save(after)
                }
                tick()
            }
        }
    }

    /** Direct power back to Off (a quick restart's first tick waits for it: else it reads a stale On as the user's own). */
    private fun giveBack(a: Context) {
        writing = true
        Charging.set(a, direct = false) { main.post { writing = false; tick() } }
    }

    private fun save(s: DirectAutoRules.State) {
        held = s.held; stoodDown = s.stoodDown
        marks?.edit()?.putBoolean("held", s.held)?.putBoolean("stood_down", s.stoodDown)?.apply()
    }

    /** The battery watched while the option is on or a hold is out (an unplug gives it back); the poll for While playing. */
    private fun follow(a: Context, mode: DirectAutoRules.Mode, plugged: Boolean) {
        val watch = mode != DirectAutoRules.Mode.OFF || held
        if (watch != watching) {
            watching = watch
            if (watch) runCatching { a.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, main, Context.RECEIVER_NOT_EXPORTED) }
            else runCatching { a.unregisterReceiver(batteryReceiver) }
        }
        val wantPoll = plugged && mode == DirectAutoRules.Mode.PLAYING
        if (wantPoll && !polling) { polling = true; main.postDelayed(poll, POLL_MS) }
        else if (!wantPoll && polling) { main.removeCallbacks(poll); polling = false }
    }
}

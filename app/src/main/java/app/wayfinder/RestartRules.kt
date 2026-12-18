package app.wayfinder

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context

/**
 * 1.5.1 (ram-b): a lighter, staggered start (RAM guard tier B1). AYN's memory killer closes apps at adj 50 and up after a
 * 70 ms stall, and Wayfinder sits at adj 100: on 12-06 it was closed 9 times in 15 s, each restart stacking its cold start
 * on a game's load. Every start defers three non-essential starts (linked volume, the Wi-Fi scan guard, the speaker fix)
 * by [STAGGER_MS]; after repeated memory closes it defers them longer (a "light start"), doubling up to [QUIET_MAX_MS].
 * Pure: [StartGuard] reads Android's exit reasons and the saved state. Nothing on the system changes.
 */
internal object RestartRules {
    const val WINDOW_MS = 60_000L
    const val SOON_AFTER_START_MS = 20_000L
    const val QUIET_MS = 30_000L
    const val QUIET_MAX_MS = 120_000L
    const val CALM_RESET_MS = 600_000L
    const val STAGGER_MS = 3_000L
    const val FUTURE_SLACK_MS = 5_000L

    /** One earlier exit of Wayfinder's process: when (wall clock, as Android stamps it) and whether it was a memory close. */
    data class Exit(val atMs: Long, val lowMemory: Boolean)
    /** Saved between starts: the end of the last light start, its level (1 = 30 s), the last start (all wall clock). */
    data class State(val quietUntil: Long = 0L, val level: Int = 0, val lastStart: Long = 0L)
    /** [quiet]: a light start; [deferMs]: when the deferred starts run; [kills]: memory closes in the last minute. */
    data class Start(val quiet: Boolean, val deferMs: Long, val kills: Int, val state: State)

    fun quietLength(level: Int): Long = minOf(QUIET_MS shl (level.coerceIn(1, 8) - 1), QUIET_MAX_MS)

    fun decide(exits: List<Exit>, prev: State, now: Long): Start {
        // a clock that went back: stamps after now are not trusted
        val mem = exits.filter { it.lowMemory && it.atMs <= now + FUTURE_SLACK_MS }
        val lastStart = prev.lastStart.takeIf { it in 1..now }
        val kills = mem.count { it.atMs in (now - WINDOW_MS)..(now + FUTURE_SLACK_MS) }
        // only a memory close since the last start counts as new (a rebind in the same process, or a restart for another
        // reason, finds the same old exits: that is no new close)
        val fresh = mem.filter { lastStart == null || it.atMs > lastStart }
        val soon = lastStart != null && fresh.any { it.atMs - lastStart < SOON_AFTER_START_MS }
        val quiet = fresh.isNotEmpty() && (kills >= 2 || soon)
        if (!quiet) return Start(false, STAGGER_MS, kills, prev.copy(lastStart = now))
        val endOk = prev.quietUntil in 1..(now + QUIET_MAX_MS)
        val level = if (endOk && prev.level >= 1 && now - prev.quietUntil < CALM_RESET_MS) prev.level + 1 else 1
        val len = quietLength(level)
        return Start(true, maxOf(len, STAGGER_MS), kills, State(now + len, level.coerceAtMost(8), now))
    }
}

/** 1.5.1 (ram-b): [RestartRules] fed from Android (the exit reasons of Wayfinder's own process) and its saved state. */
internal object StartGuard {
    private const val FILE = "thor_start"

    fun begin(ctx: Context): RestartRules.Start {
        val now = System.currentTimeMillis()   // exit stamps are wall clock
        val exits = runCatching {
            ctx.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(ctx.packageName, 0, 16)
                .filter { it.processName == ctx.packageName }
                .map { RestartRules.Exit(it.timestamp, it.reason == ApplicationExitInfo.REASON_LOW_MEMORY) }
        }.getOrDefault(emptyList())
        val p = runCatching { ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE) }.getOrNull()
        val prev = p?.let { RestartRules.State(it.getLong("quiet_until", 0L), it.getInt("quiet_level", 0), it.getLong("last_start", 0L)) }
            ?: RestartRules.State()
        val start = RestartRules.decide(exits, prev, now)
        runCatching {
            p?.edit()?.putLong("quiet_until", start.state.quietUntil)?.putInt("quiet_level", start.state.level)
                ?.putLong("last_start", start.state.lastStart)?.apply()
        }
        return start
    }
}

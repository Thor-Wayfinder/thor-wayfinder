package app.wayfinder

import android.content.Context
import android.os.SystemClock

/**
 * 1.4 — another CPU / GPU tuner on the Thor. ClusterTune and Pulse set the clocks themselves (through AYN's system
 * service too) and have their own per-app profiles. When one is installed, compatibility comes first: Wayfinder writes
 * nothing that touches the CPU — no per-game AYN performance mode, and the quick panel's Performance tile steps aside
 * (AYN's Medium / High raise the minimum speeds above the tuner's limits: the clusters would sit pinned at them, hot).
 * Wayfinder never writes clocks or the GPU itself. With Pulse (it also sets the fan and the refresh rate), the per-game
 * fan and refresh rate stand down too. Nothing is deleted: the choices come back if the tuner is uninstalled.
 *
 * 1.5.1 (GitHub #170): the same for ANY app that holds the CPU limits, by what it does rather than by its name: a CPU
 * policy's `scaling_max_freq` with no write bit for anyone ([CpuHoldRules]). ClusterTune and Pulse chmod it 0444 so AYN's
 * service can't put the stock maxima back; Thor Guard counts a node without a write bit as "another app holds the clocks".
 * Stock modes are 0660 (policy0) and 0664 (policy3, policy7); Wayfinder never chmods them, so it never trips this itself.
 * Then [installed] says [OTHER] and every place that steps aside for a tuner does so (fan and refresh rate still work).
 */
object Tuners {
    private val KNOWN = linkedMapOf("com.aure.clustertune" to "ClusterTune", "com.kei.pulse" to "Pulse")
    /** 1.5.1 (GitHub #170): no known tuner installed, but another app holds the CPU limits ([CpuHoldRules.held]). */
    const val OTHER = "Another app"
    @Volatile private var cached: String? = null
    @Volatile private var cachedKnown: String? = null
    @Volatile private var at = -1_000_000L

    private fun refresh(ctx: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - at > 5_000) {
            val k = KNOWN.entries.firstOrNull { (pkg, _) ->
                runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).enabled }.getOrDefault(false)
            }?.value
            cachedKnown = k
            cached = k ?: OTHER.takeIf { limitsHeld() }
            at = now
        }
    }

    /** Who has the CPU: the tuner installed on this Thor ("ClusterTune" / "Pulse"), else [OTHER] when another app holds
     *  the CPU limits, or null. Every step-aside path reads this. Cached a few seconds. */
    fun installed(ctx: Context): String? { refresh(ctx); return cached }

    /** Only a known tuner installed ("ClusterTune" / "Pulse"), never [OTHER]: for what is about that app itself. */
    fun known(ctx: Context): String? { refresh(ctx); return cachedKnown }

    /** 1.5.1 (GitHub #170): a policy's top-speed node has no write bit (a missing or unreadable one counts as not held). */
    private fun limitsHeld(): Boolean = CpuHoldRules.held(POLICIES.map { p ->
        runCatching { android.system.Os.stat("/sys/devices/system/cpu/cpufreq/policy$p/scaling_max_freq").st_mode }.getOrNull()
    })

    /** 1.5-beta4 (GitHub #156): ClusterTune is installed (with Pulse too: [KNOWN] checks ClusterTune first). */
    fun clusterTune(ctx: Context) = installed(ctx) == "ClusterTune"

    /** Pulse also sets the fan mode and the refresh rate: then those stand down too. */
    fun ownsFanAndHz(ctx: Context) = installed(ctx) == "Pulse"
    /** D-13: the quick panel's Fan / Refresh rate tile pressed with Pulse installed ([what]: "the fan"). */
    fun leftToPulse(what: String) = "Pulse manages $what, so Wayfinder leaves it alone"

    /** One line where performance would be. */
    fun note(name: String) = if (name == OTHER) OTHER_NOTE else if (name == "Pulse") "Pulse is installed: it manages the CPU, GPU, fan and refresh rate, so " +
        "Wayfinder's per-game performance, fan and refresh rate are off: the two never fight. Use Pulse for those."
        else "$name is installed: it manages the CPU, so Wayfinder's per-game performance is off. The two never fight. " +
        "Use $name's own settings; fan and refresh rate here still work."

    /** 1.5.1 (GitHub #170): [note] when another app holds the CPU limits. */
    const val OTHER_NOTE = "Another app limits the CPU, so Wayfinder's per-game performance is off: the two never fight. " +
        "Fan and refresh rate here still work."

    private val POLICIES = intArrayOf(0, 3, 7)
    /** The CPU's top speeds in force now (kHz, small · middle · big), whoever set them; null when unreadable. */
    fun cpuLimitsNow(): List<Int>? = POLICIES.map {
        val f = "/sys/devices/system/cpu/cpufreq/policy$it/scaling_max_freq"
        runCatching { java.io.File(f).readText().trim().toInt() }.getOrNull()
            // after a boot policy0's node can be 0660 (unreadable for apps): ask the system service
            ?: PServiceBridge.exec("cat $f")?.trim()?.toIntOrNull() ?: return null
    }

    /** The CPU's own top speeds (kHz), to tell "usual" from "limited". */
    fun cpuMaxima(): List<Int>? = POLICIES.map {
        runCatching { java.io.File("/sys/devices/system/cpu/cpufreq/policy$it/cpuinfo_max_freq").readText().trim().toInt() }
            .getOrNull() ?: return null
    }
}

/**
 * 1.5.1 (GitHub #170): "the CPU limits are held by another app". A tuner that caps the clocks chmods the policy's
 * `scaling_max_freq` 0444 (no write bit for anyone) so AYN's service can't rewrite it; the stock node always has one
 * (0660 policy0, 0664 policy3 / policy7). Pure.
 */
object CpuHoldRules {
    /** The write bits of owner, group and others (0222). */
    const val WRITE_BITS = 0b010_010_010
    /** [modes]: each policy node's st_mode, null when missing or unreadable (never counts). */
    fun held(modes: List<Int?>): Boolean = modes.any { it != null && (it and WRITE_BITS) == 0 }
}

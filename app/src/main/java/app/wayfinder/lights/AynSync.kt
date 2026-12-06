package app.wayfinder.lights

import org.json.JSONObject

/*
 * 1.5-beta4 (2026-12-04: the rings came on bright at each wake, then dropped to Wayfinder's level). Facts from AYN's
 * com.odin.settings (its dex read on a desk, platform notes §5): at SCREEN_ON it waits 500 ms, then reads its three keys
 * again from Settings.System (nothing kept in memory) and writes the rings ONCE: `enable` from joystick_light_enabled, then
 * `brightness` "1-R:G:B" = each channel of joystick_led_light_picker_color × led_light_brightness_percent, as a float, cut to
 * a whole number (no gamma). At SCREEN_OFF it writes `enable` "0" on both rings (its built-in default, not the key). A
 * ContentObserver on the three keys, kept for the whole life of its process, writes the rings the same way at every change
 * of one of them, screen on or OFF.
 *
 * So while Wayfinder drives the rings, AYN's keys are kept equal to what Wayfinder shows (AYN's wake write then shows the
 * same look), written while the screen is on only (a change asleep would light the rings); AYN's own values are kept aside
 * once and put back with "AYN's own". Pure: AynSyncTest.
 */

/** AYN's stick-light keys (Settings.System). Written in the order [AynSync.order] gives. */
internal object AynKeys {
    const val COLOUR = "joystick_led_light_picker_color"
    const val PERCENT = "led_light_brightness_percent"
    const val ENABLED = "joystick_light_enabled"
    val ALL = listOf(COLOUR, PERCENT, ENABLED)
}

/** AYN's own arithmetic, as its code does it. */
internal object AynFormula {
    /** One channel (0..255) at [pct]: `(int) ((float) channel * pct)`. */
    fun channel(c: Int, pct: Float): Int = (c.toFloat() * pct).toInt()

    /** The `brightness` text AYN writes for [argb] at [pct] ("1-R:G:B", zone 1). */
    fun node(argb: Int, pct: Float): String =
        "1-${channel((argb shr 16) and 0xFF, pct)}:${channel((argb shr 8) and 0xFF, pct)}:${channel(argb and 0xFF, pct)}"

    /** led_light_brightness_percent as AYN reads it (getFloat: absent or not a number = its default 0.5). */
    fun percent(text: String?): Float = text?.trim()?.toFloatOrNull() ?: 0.5f
}

/** Which keys to write, and how AYN's own values are kept and put back. */
internal object AynSync {
    /** How long a look must hold before AYN's keys follow it (each change is a root command and one write by AYN). */
    const val SETTLE_MS = 1_000L
    /** Effects: their level as AYN's keys hold it, in steps of 5 % (it shows for one frame at the wake). */
    private const val EFFECT_STEP = 20f

    /** What Wayfinder's rings show for [argb] at [level], channel by channel ("R:G:B" of its own write, 0..255). */
    fun shown(argb: Int, level: Float): IntArray = LedMath.rgb(argb, 255, level)

    /**
     * A colour key and a percent key that make AYN write exactly [left] and [right] (each [shown]'s three channels). The
     * percent is [level] to the hundredth (rounded, else rounded up when a full channel can't be reached), so AYN's own
     * page shows Wayfinder's brightness; each channel is the brightest value AYN scales to the same number. When neither
     * can be, 1.0 and the shown values themselves. Pure.
     */
    fun keys(left: IntArray, right: IntArray, level: Float): Pair<String, String> {
        val lv = level.coerceIn(0f, 1f) * 100f
        for (pct in listOf(Math.round(lv) / 100f, kotlin.math.ceil(lv) / 100f).map { it.coerceIn(0.01f, 1f) }.distinct()) {
            val l = solve(left, pct) ?: continue
            val r = solve(right, pct) ?: continue
            return "${hex(l)},${hex(r)}" to pct.toString()
        }
        return "${hex(left)},${hex(right)}" to 1.0f.toString()
    }

    /** Each channel's brightest value that AYN's formula takes to [want] at [pct] (0 stays 0); null = one can't be. */
    private fun solve(want: IntArray, pct: Float): IntArray? {
        val out = IntArray(3)
        for (i in 0..2) {
            val w = want[i]
            out[i] = if (w == 0) 0 else (255 downTo 1).firstOrNull { AynFormula.channel(it, pct) == w } ?: return null
        }
        return out
    }

    private fun hex(c: IntArray) = String.format(java.util.Locale.ROOT, "#ff%02x%02x%02x", c[0], c[1], c[2])

    /** The level AYN's keys follow: Colour's exactly; an effect's in steps of 5 % (a follow-the-screens step doesn't make
     *  a write by AYN in the middle of the effect each time). */
    fun level(effect: Boolean, level: Float): Float =
        if (!effect) level else (Math.round(level.coerceIn(0f, 1f) * EFFECT_STEP) / EFFECT_STEP)

    /**
     * The keys for a look: [off] = both rings off ("0,0"; the colour and the level left as they are); else [left] and [right]
     * (ARGB) at [level], both rings on. AYN's own lights ([LightMode.AYN]) have none: the caller puts AYN's values back.
     */
    fun target(off: Boolean, left: Int, right: Int, level: Float): Map<String, String> {
        if (off) return mapOf(AynKeys.ENABLED to "0,0")
        val (c, p) = keys(shown(left, level), shown(right, level), level)
        return mapOf(AynKeys.COLOUR to c, AynKeys.PERCENT to p, AynKeys.ENABLED to "1,1")
    }

    /** One sync: AYN's values to keep aside ([saved], null = unchanged), the writes, and what the keys should hold after them
     *  (the caller stores what they really hold, read again: a write that failed is never taken for AYN's own change). */
    data class Step(val saved: Map<String, String?>?, val writes: List<Pair<String, String>>, val synced: Map<String, String?>)

    /**
     * [current] = the keys now (null = absent), [saved] = AYN's values kept aside (null = none yet), [synced] = what the keys
     * held after Wayfinder's last write. AYN's values are kept the first time; a key changed since Wayfinder's last write
     * (in AYN's own settings) is AYN's new value and is kept instead. Only keys that differ are written.
     */
    fun step(current: Map<String, String?>, saved: Map<String, String?>?, synced: Map<String, String?>?,
             target: Map<String, String>): Step {
        val keep = when {
            saved == null -> AynKeys.ALL.associateWith { current[it] }
            synced == null -> null
            else -> {
                val changed = AynKeys.ALL.filter { synced.containsKey(it) && current[it] != synced[it] }
                if (changed.isEmpty()) null else saved + changed.associateWith { current[it] }
            }
        }
        val writes = order(current, AynKeys.ALL.mapNotNull { k -> target[k]?.takeIf { it != current[k] && safe(it) }?.let { k to it } })
        return Step(keep, writes, AynKeys.ALL.associateWith { k -> writes.firstOrNull { it.first == k }?.second ?: current[k] })
    }

    /** A key changed since Wayfinder's last write ([synced]): AYN's own already (changed in AYN's settings). */
    private fun theirs(k: String, current: Map<String, String?>, synced: Map<String, String?>?): Boolean =
        synced != null && synced.containsKey(k) && current[k] != synced[k]

    /**
     * "AYN's own" again: the writes that put AYN's values back (null value = the key deleted, as before Wayfinder). A key
     * changed since Wayfinder's last write is AYN's own already (changed in AYN's settings) and stays; nothing kept = nothing.
     */
    fun restore(current: Map<String, String?>, saved: Map<String, String?>?, synced: Map<String, String?>?): List<Pair<String, String?>> {
        saved ?: return emptyList()
        return order(current, AynKeys.ALL.mapNotNull { k ->
            val want = saved[k]
            if (theirs(k, current, synced) || current[k] == want || (want != null && !safe(want))) null else k to want
        })
    }

    /** The keys read again after a put back ([after]): all of AYN's values are back (nothing left to write). A command that
     *  went through the root bridge can still have failed (its output comes back either way): only this says it's done. */
    fun restored(after: Map<String, String?>, saved: Map<String, String?>?, synced: Map<String, String?>?): Boolean =
        restore(after, saved, synced).isEmpty()

    /**
     * The order of the writes. Each `settings` command is its own process (~0.3 s apart) and AYN writes the rings at every key
     * change from all three keys, so each step in between shows on the rings: the order makes every one of them no brighter
     * than the look before or the look after. The level down before the colour (the old colour at the new level), else the
     * colour first (the new colour at the old level); rings turned off first, rings turned on last (off until then).
     */
    fun <V : String?> order(current: Map<String, String?>, writes: List<Pair<String, V>>): List<Pair<String, V>> {
        fun get(k: String) = writes.firstOrNull { it.first == k }
        val en = get(AynKeys.ENABLED); val colour = get(AynKeys.COLOUR); val pct = get(AynKeys.PERCENT)
        val down = pct != null && AynFormula.percent(pct.second) < AynFormula.percent(current[AynKeys.PERCENT])
        val middle = if (down) listOfNotNull(pct, colour) else listOfNotNull(colour, pct)
        en ?: return middle
        val lit = lit(current[AynKeys.ENABLED]); val turnsOn = lit(en.second).withIndex().any { (i, on) -> on && !lit[i] }
        return if (turnsOn) middle + en else listOf(en) + middle
    }

    /** Each ring on for AYN's joystick_light_enabled ("1,1"; absent = its default "0,0"; a ring not given = off). */
    fun lit(enabled: String?): List<Boolean> = (enabled ?: "0,0").split(",").let { p ->
        List(2) { i -> p.getOrNull(i)?.trim()?.toIntOrNull()?.let { it != 0 } ?: false }
    }

    /** What the rings show with AYN's own values back: [saved] over [current] (AYN's key read when nothing was kept), except
     *  a key changed in AYN's settings since Wayfinder's last write ([synced]): AYN's new value, as [restore] leaves it. */
    fun aynLook(current: Map<String, String?>, saved: Map<String, String?>?, synced: Map<String, String?>? = null): Map<String, String?> =
        AynKeys.ALL.associateWith { k -> if (saved != null && saved.containsKey(k) && !theirs(k, current, synced)) saved[k] else current[k] }

    /** A value safe in a root shell: a colour, a number or a pair ("#ff0000ff,#ff0000ff", "0.24", "1,1"), nothing else. */
    fun safe(v: String): Boolean = v.length in 1..64 && v.all { it.isLetterOrDigit() && it.code < 128 || it in "#.,-" }

    /** One root shell line for [writes] (each value in single quotes: a '#' would start a comment). */
    fun command(writes: List<Pair<String, String?>>): String = writes.joinToString("; ") { (k, v) ->
        if (v == null) "settings delete system $k" else "settings put system $k '$v'"
    }

    /** `settings get system` prints "null" for a key that isn't there. */
    fun fromShell(out: String?): String? = out?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    // ── stored in thor_lights_state (runtime, never in a backup: a restore keeps this Thor's AYN values) ──

    fun toJson(m: Map<String, String?>): String = JSONObject().also { o ->
        AynKeys.ALL.forEach { k -> if (m.containsKey(k)) o.put(k, m[k] ?: JSONObject.NULL) }
    }.toString()

    fun fromJson(s: String?): Map<String, String?>? {
        val o = runCatching { JSONObject(s ?: return null) }.getOrNull() ?: return null
        return AynKeys.ALL.filter { o.has(it) }.associateWith { k -> if (o.isNull(k)) null else o.optString(k) }
    }
}

/**
 * Build 18 (GitHub #64), 1.5-beta4: a write to the rings by someone else (AYN's, at the wake or after a sync of its keys),
 * seen in the nodes' write times. Each node's time is compared to the last one known (Wayfinder's own write, or one already
 * answered): any change is someone else's. Pure: AynSyncTest.
 */
internal object RingWatch {
    /** How often the nodes are looked at. */
    const val POLL_MS = 50L
    /** After a wake. */
    const val WAKE_MS = 6_000L
    /** After a write of AYN's keys (AYN writes the rings on each change): from the moment it's sent, then once it's done. */
    const val SYNC_MS = 4_000L
    const val AFTER_SYNC_MS = 1_500L
    /** Answers per watch (a node that keeps changing: the fixed rewrites carry on). */
    const val MAX_FIXES = 6

    /** The nodes whose time moved since [seen] (a node not known yet doesn't count: it is known from now on). */
    fun moved(seen: Map<String, Long>, now: Map<String, Long>): List<String> =
        now.filter { (k, t) -> seen[k]?.let { it != t } == true }.keys.toList()

    enum class Decision { WAIT, FIX, STOP, ENOUGH }

    /** What the watch does now: stop (asleep, past [until], or AYN's own lights with no alert), answer a write, or look
     *  again. */
    fun decide(now: Long, until: Long, paused: Boolean, ayn: Boolean, alert: Boolean, moved: Boolean, fixes: Int): Decision = when {
        paused || now > until || (ayn && !alert) -> Decision.STOP
        moved && fixes >= MAX_FIXES -> Decision.ENOUGH
        moved -> Decision.FIX
        else -> Decision.WAIT
    }
}

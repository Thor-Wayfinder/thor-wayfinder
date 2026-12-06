package app.wayfinder.lights

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * The global stick-light profile (apps can override it in Games).
 * Plug and play: the default is AYN's own lighting, untouched, until the user picks.
 */
object LightSettings {
    private lateinit var prefs: SharedPreferences

    var global by mutableStateOf(LightProfile())
        private set

    /** 1.5-beta4 item 14 (GitHub D#154): "Blink on low battery". Keys "low_on" and "low_level" in thor_lights (backed
     *  up); absent = on at [LightAlert.LOW_DEFAULT] for everyone, existing users included (H16 i). Never in a profile. */
    var lowOn by mutableStateOf(LightAlert.ON_DEFAULT)
        private set
    var lowLevel by mutableStateOf(LightAlert.LOW_DEFAULT)
        private set
    /** Told when the switch or the level changes (the service checks the battery again). */
    @Volatile var onLowChanged: (() -> Unit)? = null

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("thor_lights", Context.MODE_PRIVATE)
        val stored = prefs.getString("global", null)
        // b4l review: nothing stored is a new user only when no app or game has lights of its own either (an older version
        // stored those without "global"); decided once and stored, so it never changes at a later start
        global = first(stored, stored == null && listOf("thor_apps", "thor_games").any { f ->
            setBefore(ctx.applicationContext.getSharedPreferences(f, Context.MODE_PRIVATE).all.values) })
        if (stored == null) prefs.edit().putString("global", global.toJson().toString()).apply()
        lowOn = prefs.getBoolean("low_on", LightAlert.ON_DEFAULT)
        lowLevel = LightAlert.choice(prefs.getInt("low_level", LightAlert.LOW_DEFAULT))
    }

    /** The global profile from what "global" holds: nothing stored (a new install, or a backup from a Thor that never set
     *  lights) = the defaults, "Follow the screens' brightness" on included (1.5-beta4, b4l); a stored profile as it was
     *  stored, its "follow" kept (false stays false after an update or a restore); unreadable = the defaults. */
    fun read(stored: String?): LightProfile = stored?.let { s -> runCatching { LightProfile.fromJson(JSONObject(s)) }.getOrNull() }
        ?: LightProfile()

    /** b4l review: the global profile at a start. Stored: [read]. Nothing stored: the defaults, with "Follow the screens'
     *  brightness" off when an older version stored lights for an app or a game ([setBefore]): that user had it off, and
     *  each app's or game's own lights start as a copy of these. */
    fun first(stored: String?, setBefore: Boolean): LightProfile =
        if (stored != null) read(stored) else LightProfile(followScreen = !setBefore)

    /** b4l review: whether any of these stored configs (thor_apps, thor_games: one JSON object each) has its own "lights". */
    fun setBefore(configs: Collection<Any?>): Boolean = configs.any { v ->
        (v as? String)?.let { runCatching { JSONObject(it).optJSONObject("lights") != null }.getOrDefault(false) } == true }

    /** b4l review: the quick panel's Stick lights tile, from Off: the lighting kept when it went off ([kept]); none kept
     *  (or Off): AYN's own, "Follow the screens' brightness" as it was ([cur]'s, never reset by the tile). */
    fun backFromOff(cur: LightProfile, kept: String?): LightProfile =
        kept?.let { runCatching { LightProfile.fromJson(JSONObject(it)) }.getOrNull() }?.takeIf { it.mode != LightMode.OFF }
            ?: LightProfile(followScreen = cur.followScreen)

    fun chooseLowOn(on: Boolean) {
        lowOn = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("low_on", on).apply()
        onLowChanged?.invoke()
    }

    fun chooseLowLevel(pct: Int) {
        lowLevel = LightAlert.choice(pct)
        if (::prefs.isInitialized) prefs.edit().putInt("low_level", lowLevel).apply()
        onLowChanged?.invoke()
    }

    fun setGlobalProfile(p: LightProfile) {
        global = p
        prefs.edit().putString("global", p.toJson().toString()).apply()
    }
}

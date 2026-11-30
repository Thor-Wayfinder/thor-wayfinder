package app.wayfinder.keyboard

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Where the keyboard appears when the text field is on the top screen. */
enum class KeyboardPlacement(val label: String) { OTHER_SCREEN("Bottom screen"), SAME_SCREEN("Same screen") }

/**
 * Keyboard preferences. Plug and play: until the user picks, the languages come from
 * the device's own language list (plus English) and the keyboard opens on the bottom
 * screen whenever the text field is on the top one.
 */
object KeyboardSettings {
    private lateinit var prefs: SharedPreferences

    var layoutIds by mutableStateOf(listOf("en_US"))
        private set
    var currentId by mutableStateOf<String?>(null)
        private set
    var placement by mutableStateOf(KeyboardPlacement.OTHER_SCREEN)
        private set
    /** 1.3 (GitHub #11): the D-pad picks the keys and the left stick moves the text cursor (default: the other way). */
    var dpadKeys by mutableStateOf(false)
        private set
    /** b18i (D3, GitHub #99; 2026-10-10): with the keys on the other screen, a thin keyboard window stays on the typing
     *  screen (1.4's, the default) — some games need one: Eden's name boxes take the text the moment no keyboard window is
     *  visible. Off = 1.3's: no window there, so no AYN black keyboard bar either, but those games submit at once. */
    var thinBar by mutableStateOf(true)
        private set
    /** 1.5-beta2 (Q7, GitHub D#125 / #106): a row of numbers above the letters (off by default; the top row's digit hints
     *  go while it shows). */
    var numberRow by mutableStateOf(false)
        private set
    /** 1.5-beta3 (step L; keystyle2 = pictures, kbscope = both, seeth = 60any): how the keys of
     *  Wayfinder Keyboard and Keyboard & mouse look — [keyStyle] Glass / Plain (the default, the owner D-27: kb_style absent =
     *  Plain, for a new install and an update alike) / Black keys ([app.wayfinder.ui.KeyLook]); [keyColours] "app"
     *  (Wayfinder's: the plain Wayfinder blue, D-26; the default), a colour set's id, or "own" with [keyOwn] (keys, letters,
     *  accent); [keyClear] "See-through keys", 0-60 %. In thor_keyboard: backups carry them. */
    var keyStyle by mutableStateOf(app.wayfinder.ui.KeyLook.DEFAULT_STYLE)
        private set
    var keyColours by mutableStateOf(app.wayfinder.ui.KeyLook.APP)
        private set
    var keyOwn by mutableStateOf(app.wayfinder.ui.KeyLook.OWN_DEFAULTS)
        private set
    var keyClear by mutableStateOf(0)
        private set

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("thor_keyboard", Context.MODE_PRIVATE)
        val saved = prefs.getString("layouts", null)?.split(',')?.filter { layoutById(it) != null }
        layoutIds = saved?.ifEmpty { null } ?: defaultLayoutIds(deviceLocales(ctx), newInstall = newInstall(ctx))
        currentId = prefs.getString("current", null)
        placement = runCatching { KeyboardPlacement.valueOf(prefs.getString("placement", null) ?: "") }
            .getOrDefault(KeyboardPlacement.OTHER_SCREEN)
        dpadKeys = prefs.getBoolean("dpad_keys", false)
        thinBar = prefs.getBoolean("thin_bar", true)            // b18i (D3): a new key, absent = on (today's)
        numberRow = prefs.getBoolean("number_row", false)       // 1.5-beta2 (Q7): a new key, absent = off
        // 1.5-beta3 (step L): new keys; absent = Plain (D-27), Wayfinder's colours, 0 %
        keyStyle = prefs.getInt("kb_style", app.wayfinder.ui.KeyLook.DEFAULT_STYLE).coerceIn(0, 2)
        keyColours = prefs.getString("kb_colours", null) ?: app.wayfinder.ui.KeyLook.APP
        keyOwn = app.wayfinder.ui.KeyLook.OWN_DEFAULTS.mapIndexed { i, d ->
            if (prefs.contains("kb_c$i")) app.wayfinder.ui.TokenArgb.of(prefs.getInt("kb_c$i", 0)) or 0xFF000000 else d }
        keyClear = prefs.getInt("kb_clear", 0).coerceIn(0, app.wayfinder.ui.TokenArgb.CLEAR_MAX)
    }

    /**
     * 1.5-beta3 (step K): the DEVICE's languages, in the user's order, for the default layouts. Not the
     * app's resources: once Wayfinder has a language of its own (F28, Android's per-app language), those give the app's
     * language, and a Thor in Japanese with Wayfinder in English would get no Japanese keys. Android 13: LocaleManager's
     * system locales; before it, the system resources (no per-app language there).
     */
    fun deviceLocales(ctx: Context): List<java.util.Locale> {
        val list = if (android.os.Build.VERSION.SDK_INT >= 33)
            runCatching { ctx.getSystemService(android.app.LocaleManager::class.java)?.systemLocales }.getOrNull()
        else null
        val l = list ?: android.content.res.Resources.getSystem().configuration.locales
        return (0 until l.size()).map { l[it] }
    }

    /** Review (rules 1): a new install, decided at the first start of this release and kept ([newLayoutsInDefaults]). */
    private fun newInstall(ctx: Context): Boolean {
        val key = "new_layouts_default"
        val stored = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
        val info = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val v = newLayoutsInDefaults(stored, info?.firstInstallTime ?: 0L, info?.lastUpdateTime ?: 0L)
        if (stored == null) prefs.edit().putBoolean(key, v).apply()
        return v
    }

    /** 1.5-beta3 (step L): what the keyboards' theme reads ([app.wayfinder.ui.KeyboardLook]); state, so they follow live. */
    fun keyLook(): app.wayfinder.ui.KeyLook = app.wayfinder.ui.KeyLook(keyStyle, keyColours, keyOwn, keyClear)

    fun chooseKeyStyle(style: Int) {
        keyStyle = style.coerceIn(0, 2)
        if (::prefs.isInitialized) prefs.edit().putInt("kb_style", keyStyle).apply()
    }

    /** "app", a colour set's id or "own" (an unknown id reads as Wayfinder blue: ColourSets.byId). */
    fun chooseKeyColours(id: String) {
        keyColours = id
        if (::prefs.isInitialized) prefs.edit().putString("kb_colours", id).apply()
    }

    /** One of Your own key colours: 0 keys, 1 letters, 2 accent (made opaque). */
    fun setKeyColour(which: Int, argb: Int) {
        if (which !in 0..2) return
        val c = app.wayfinder.ui.TokenArgb.of(argb) or 0xFF000000
        keyOwn = keyOwn.toMutableList().also { it[which] = c }
        if (::prefs.isInitialized) prefs.edit().putInt("kb_c$which", c.toInt()).apply()
    }

    /** "See-through keys", in steps of 5 %, 0-60. */
    fun chooseKeyClear(percent: Int) {
        keyClear = percent.coerceIn(0, app.wayfinder.ui.TokenArgb.CLEAR_MAX)
        if (::prefs.isInitialized) prefs.edit().putInt("kb_clear", keyClear).apply()
    }

    /** Q7: Keyboard's "Number row above the letters" switch — the keys redraw at once (Compose state). */
    fun chooseNumberRow(on: Boolean) {
        numberRow = on
        prefs.edit().putBoolean("number_row", on).apply()
    }

    fun chooseDpadKeys(on: Boolean) {
        dpadKeys = on
        prefs.edit().putBoolean("dpad_keys", on).apply()
    }

    /** b18i (D3): Keyboard's "Keep a thin bar" switch — read at the next keyboard opening ([ThorKeyboardService]). */
    fun chooseThinBar(on: Boolean) {
        thinBar = on
        prefs.edit().putBoolean("thin_bar", on).apply()
    }

    fun setLayouts(ids: List<String>) {
        layoutIds = ids.ifEmpty { listOf("en_US") }
        prefs.edit().putString("layouts", layoutIds.joinToString(",")).apply()
    }

    fun toggleLayout(id: String) =
        setLayouts(if (id in layoutIds) layoutIds - id else layoutIds + id)

    fun setCurrent(id: String) {
        currentId = id
        prefs.edit().putString("current", id).apply()
    }

    fun setPlacementMode(p: KeyboardPlacement) {
        placement = p
        prefs.edit().putString("placement", p.name).apply()
    }
}

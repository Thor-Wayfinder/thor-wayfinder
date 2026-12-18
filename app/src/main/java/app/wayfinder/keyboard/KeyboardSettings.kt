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
    /** 1.5.1 (kb, GitHub #160): what the thin bar says, while it is on: 0 Full (where the keys are and what the buttons do,
     *  the default: "bar_hints" absent = 0, for a new install and an update alike), 1 Short (where the keys are, on a lower
     *  bar), 2 Empty (the bar stays for the games that need it, with nothing on it). In thor_keyboard: backups carry it. */
    var barHints by mutableStateOf(0)
        private set
    /** 1.5.1 (GitHub #169): "Half-screen keys": with one screen or docked on a TV, the keys open on half the screen the user
     *  sees, over the app, with the preview line (on by default: "compact_keys" absent = on). Off: the keyboard window there,
     *  as before. A field on a TV keeps its half-screen keys either way. Read at the next opening. In thor_keyboard: backups
     *  carry it. */
    var compactKeys by mutableStateOf(true)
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
    /** 1.5-beta4 (batch 7, swipe typing, GitHub D#123; H14 i): slide a finger across the letters to type a word. On
     *  by default, for a new install and an update alike ("swipe" absent = on): a tap is still a tap. In thor_keyboard:
     *  backups carry it. */
    var swipe by mutableStateOf(true)
        private set
    /** 1.5-beta4 (batch 7): swipe offers no offensive word while on (the default, "swipe_block" absent = on); off, one only
     *  when a glide matches it best. Slurs never, whatever this says: they are not in the lists ([WordList]). */
    var swipeBlock by mutableStateOf(true)
        private set

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("thor_keyboard", Context.MODE_PRIVATE)
        val saved = prefs.getString("layouts", null)?.split(',')?.filter { layoutById(it) != null }
        layoutIds = saved?.ifEmpty { null } ?: defaultLayoutIds(deviceLocales(ctx), installSince = installSince(ctx))
        currentId = prefs.getString("current", null)
        placement = runCatching { KeyboardPlacement.valueOf(prefs.getString("placement", null) ?: "") }
            .getOrDefault(KeyboardPlacement.OTHER_SCREEN)
        dpadKeys = prefs.getBoolean("dpad_keys", false)
        thinBar = prefs.getBoolean("thin_bar", true)            // b18i (D3): a new key, absent = on (today's)
        barHints = prefs.getInt("bar_hints", 0).coerceIn(0, 2)   // 1.5.1 (kb): a new key, absent = Full (today's)
        compactKeys = prefs.getBoolean("compact_keys", true)     // 1.5.1 (GitHub #169): a new key, absent = on
        numberRow = prefs.getBoolean("number_row", false)       // 1.5-beta2 (Q7): a new key, absent = off
        // 1.5-beta3 (step L): new keys; absent = Plain (D-27), Wayfinder's colours, 0 %
        keyStyle = prefs.getInt("kb_style", app.wayfinder.ui.KeyLook.DEFAULT_STYLE).coerceIn(0, 2)
        keyColours = prefs.getString("kb_colours", null) ?: app.wayfinder.ui.KeyLook.APP
        keyOwn = app.wayfinder.ui.KeyLook.OWN_DEFAULTS.mapIndexed { i, d ->
            if (prefs.contains("kb_c$i")) app.wayfinder.ui.TokenArgb.of(prefs.getInt("kb_c$i", 0)) or 0xFF000000 else d }
        keyClear = prefs.getInt("kb_clear", 0).coerceIn(0, app.wayfinder.ui.TokenArgb.CLEAR_MAX)
        swipe = prefs.getBoolean("swipe", true)                 // 1.5-beta4 (batch 7): new keys, absent = on
        swipeBlock = prefs.getBoolean("swipe_block", true)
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

    /** 1.5-beta4 (K4): the release this install was new in, decided once when the defaults are first needed and kept
     *  ([installSinceOf]): "install_since" first; else 1.5-beta3's "new_layouts_default", read and left as it is (a backup
     *  restored clears the file first, so a 1.5-beta3 backup brings its own answer back); else Android's install times. */
    fun installSince(ctx: Context): Int {
        val stored = if (prefs.contains("install_since")) prefs.getInt("install_since", 0) else null
        val old = if (stored == null && prefs.contains("new_layouts_default")) prefs.getBoolean("new_layouts_default", false) else null
        val info = if (stored == null && old == null) runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull() else null
        val v = installSinceOf(stored, old, info?.firstInstallTime ?: 0L, info?.lastUpdateTime ?: 0L)
        if (stored == null) prefs.edit().putInt("install_since", v).apply()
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

    /** 1.5-beta4 (batch 7): Keyboard's "Swipe to type" switch: the next glide follows it at once. */
    fun chooseSwipe(on: Boolean) {
        swipe = on
        prefs.edit().putBoolean("swipe", on).apply()
    }

    /** 1.5-beta4 (batch 7): Keyboard's "Block offensive words" switch. */
    fun chooseSwipeBlock(on: Boolean) {
        swipeBlock = on
        prefs.edit().putBoolean("swipe_block", on).apply()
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

    /** 1.5.1 (kb, GitHub #160): Keyboard's "What the thin bar says": Full / Short / Empty, redrawn at once (Compose state). */
    fun chooseBarHints(i: Int) {
        barHints = i.coerceIn(0, 2)
        if (::prefs.isInitialized) prefs.edit().putInt("bar_hints", barHints).apply()
    }

    /** 1.5.1 (GitHub #169): Keyboard's "Half-screen keys". */
    fun chooseCompactKeys(on: Boolean) {
        compactKeys = on
        if (::prefs.isInitialized) prefs.edit().putBoolean("compact_keys", on).apply()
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

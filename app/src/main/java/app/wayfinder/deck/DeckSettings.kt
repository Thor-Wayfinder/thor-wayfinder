package app.wayfinder.deck

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** One button of the user's own pad: types [text], or presses [code] with [meta]. */
data class CustomKey(val label: String, val text: String? = null, val code: Int = 0, val meta: Int = 0) {
    fun toJson() = JSONObject().put("label", label).put("text", text).put("code", code).put("meta", meta)
    fun toDeckKey() = DeckKey(label, code = code, text = text, meta = meta,
        caption = text?.let { if (it.length > 14) it.take(14) + "…" else it } ?: app.wayfinder.comboLabel(code, meta))

    companion object {
        fun fromJson(o: JSONObject) = CustomKey(
            o.getString("label"), o.optString("text").takeIf { o.has("text") && !o.isNull("text") && it.isNotEmpty() },
            o.optInt("code"), o.optInt("meta"),
        )
    }
}

/**
 * Input-deck preferences. Plug and play: by default the deck opens on the pad that
 * fits the app in front ([recommendedPad]); switching pads in an app remembers that
 * choice for that app. [autoPick] off = always open the last pad used.
 */
object DeckSettings {
    private lateinit var prefs: SharedPreferences

    var autoPick by mutableStateOf(true)
        private set
    var lastPad by mutableStateOf(PAD_PC)
        private set
    var custom by mutableStateOf(listOf<CustomKey>())
        private set
    /** 1.3 (GitHub #26): the PC keys in their Simple layout ([PC_SIMPLE]). */
    var simpleKeys by mutableStateOf(false)
        private set
    /** 1.3 (GitHub #36): the trackpad sends finger touches (a pointer on the game's screen), not a mouse.
     *  1.5-beta3 (F14): the mode the deck works in: the stored one ([storedTouch], [storedDirect]) unless it is hidden, then
     *  the next shown one ([DeckShown.effective]); with nothing hidden, exactly the stored values (as before). */
    var touchMode by mutableStateOf(false)
        private set
    /** 1.4 (GitHub #65): Touch mode as Direct — the pad maps onto the game's screen, one finger touches / swipes there. */
    var directTouch by mutableStateOf(false)
        private set
    /** 1.5-beta3 (F14): what `touch_mode` / `direct_touch` hold (never rewritten by hiding a mode). */
    private var storedTouch = false
    private var storedDirect = false
    fun chooseDirect(on: Boolean) { storedDirect = on; prefs.edit().putBoolean("direct_touch", on).apply(); applyModes() }
    /** Build 18 (GitHub #65): Direct shows the pointer on the game's screen; off = touches only, nothing drawn over the game. */
    var directPointer by mutableStateOf(true)
        private set
    fun chooseDirectPointer(on: Boolean) { directPointer = on; prefs.edit().putBoolean("direct_pointer", on).apply() }
    /** b18h (GitHub #49, #99): how far the trackpad moves the pointer in Mouse and Touch, 1–10 ([PointerSpeed]; not Direct).
     *  A new key: absent = [PointerSpeed.DEFAULT], the speed before it. The deck reads it at each gesture's start. */
    var pointerSpeed by mutableStateOf(PointerSpeed.DEFAULT)
        private set
    fun choosePointerSpeed(s: Int) { pointerSpeed = PointerSpeed.clamp(s); prefs.edit().putInt("pointer_speed", pointerSpeed).apply() }
    /** 1.5.1 (panel): GitHub #166, the deck's plus and minus column on the right (default), on the left, or off
     *  ([PointerSpeed.Side]). New key `speed_side`: absent = on the right, as before; choosing the right removes it. */
    var speedSide by mutableStateOf(PointerSpeed.Side.RIGHT)
        private set
    fun chooseSpeedSide(s: PointerSpeed.Side) { speedSide = s; write("speed_side", if (s == PointerSpeed.Side.RIGHT) "" else s.key) }
    /** 1.5.1 (disc): GitHub D164, the trackpad's scroll strip along its right edge (Mouse only; [EdgeScroll]). New key
     *  `edge_scroll`: absent = off, the pad as before. The deck reads it at each gesture's start. */
    var edgeScroll by mutableStateOf(false)
        private set
    fun setEdgeScrollOn(on: Boolean) { edgeScroll = on; prefs.edit().putBoolean("edge_scroll", on).apply() }
    private val perApp = HashMap<String, String>()

    /** 1.5-beta3 (F14, GitHub #65): the pads hidden from the deck's tabs and the trackpad modes left out of its mode tab
     *  ([DeckShown]; new keys `pads_hidden`, `modes_hidden`: absent = all shown, as before). */
    var hiddenPads by mutableStateOf(emptySet<String>())
        private set
    var hiddenModes by mutableStateOf(emptySet<String>())
        private set

    /** A press on [id]'s tile (Keyboard › Which pads show): hidden or shown again; false = refused (the last pad shown). */
    fun togglePadShown(id: String): Boolean {
        if (DeckShown.shows(id, hiddenPads) && !DeckShown.canHide(id, hiddenPads)) return false
        hiddenPads = DeckShown.togglePad(id, hiddenPads)
        write(DeckShown.KEY_PADS, DeckShown.formatPads(hiddenPads))
        return true
    }

    /** A press on [m]'s tile; false = refused (the last mode shown). The stored mode is kept: hidden, the next shown works. */
    fun toggleModeShown(m: DeckShown.Mode): Boolean {
        if (m in DeckShown.shownModes(hiddenModes) && !DeckShown.canHideMode(m, hiddenModes)) return false
        hiddenModes = DeckShown.toggleMode(m, hiddenModes)
        write(DeckShown.KEY_MODES, DeckShown.formatModes(hiddenModes))
        applyModes()
        return true
    }

    /** "" removes the key: nothing hidden reads as today's deck. */
    private fun write(key: String, value: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().apply { if (value.isEmpty()) remove(key) else putString(key, value) }.apply()
    }

    /** The mode tab's press ([DeckShown.next]): both stored values written, as the cycle always set them. */
    fun chooseMode(m: DeckShown.Mode) {
        storedTouch = m != DeckShown.Mode.MOUSE; storedDirect = m == DeckShown.Mode.DIRECT
        prefs.edit().putBoolean("touch_mode", storedTouch).putBoolean("direct_touch", storedDirect).apply()
        applyModes()
    }

    /** [touchMode] / [directTouch] from the stored mode and the hidden ones. */
    private fun applyModes() {
        val stored = DeckShown.modeOf(storedTouch, storedDirect)
        val m = DeckShown.effective(stored, hiddenModes)
        if (m == stored) { touchMode = storedTouch; directTouch = storedDirect }
        else { touchMode = m != DeckShown.Mode.MOUSE; directTouch = m == DeckShown.Mode.DIRECT }
    }

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("thor_deck", Context.MODE_PRIVATE)
        autoPick = prefs.getBoolean("auto_pick", true)
        simpleKeys = prefs.getBoolean("simple_keys", false)
        storedTouch = prefs.getBoolean("touch_mode", false)
        storedDirect = prefs.getBoolean("direct_touch", false)
        // 1.5-beta3 (F14): new keys, absent = nothing hidden
        hiddenPads = DeckShown.parse(runCatching { prefs.getString(DeckShown.KEY_PADS, null) }.getOrNull())
        hiddenModes = DeckShown.parse(runCatching { prefs.getString(DeckShown.KEY_MODES, null) }.getOrNull())
        applyModes()
        directPointer = prefs.getBoolean("direct_pointer", true)
        pointerSpeed = PointerSpeed.clamp(runCatching { prefs.getInt("pointer_speed", PointerSpeed.DEFAULT) }.getOrDefault(PointerSpeed.DEFAULT))
        speedSide = PointerSpeed.Side.of(runCatching { prefs.getString("speed_side", null) }.getOrNull())   // 1.5.1 (panel): #166
        edgeScroll = prefs.getBoolean("edge_scroll", false)                                             // 1.5.1 (disc): D164
        lastPad = prefs.getString("last_pad", PAD_PC) ?: PAD_PC
        runCatching {
            val o = JSONObject(prefs.getString("per_app", "{}") ?: "{}")
            o.keys().forEach { perApp[it] = o.getString(it) }
        }
        custom = runCatching {
            val a = JSONArray(prefs.getString("custom", "[]") ?: "[]")
            (0 until a.length()).map { CustomKey.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    /** The pad to open for [pkg]. 1.5-beta3 (F14): a shown one ([DeckShown.open]): an app whose pad is hidden opens on the
     *  last pad used, or the first shown; its own pad is remembered for when it shows again. */
    fun padFor(ctx: Context, pkg: String?): String = DeckShown.open(wanted(ctx, pkg), lastPad, hiddenPads)

    /** The pad [pkg] would open on with every pad shown (as before F14). */
    private fun wanted(ctx: Context, pkg: String?): String {
        if (!autoPick) return lastPad
        pkg?.let { perApp[it] }?.let { return it }
        val category = pkg?.let { runCatching { ctx.packageManager.getApplicationInfo(it, 0).category }.getOrNull() }
        return recommendedPad(pkg, category)
    }

    /** The user picked [padId] while [pkg] was in front. */
    fun choose(pkg: String?, padId: String) {
        lastPad = padId
        if (pkg != null) perApp[pkg] = padId
        prefs.edit().putString("last_pad", padId)
            .putString("per_app", JSONObject(perApp as Map<*, *>).toString()).apply()
    }

    fun setAutoPickOn(on: Boolean) { autoPick = on; prefs.edit().putBoolean("auto_pick", on).apply() }

    fun chooseSimpleKeys(on: Boolean) { simpleKeys = on; prefs.edit().putBoolean("simple_keys", on).apply() }
    fun chooseTouchMode(on: Boolean) { storedTouch = on; prefs.edit().putBoolean("touch_mode", on).apply(); applyModes() }

    fun setCustomKeys(keys: List<CustomKey>) {
        custom = keys
        prefs.edit().putString("custom", JSONArray(keys.map { it.toJson() }).toString()).apply()
    }

    /** A fixed grid (4 wide, at least 3 rows) so a few buttons stay button-sized; blanks stay empty. */
    fun customPad(): DeckPad {
        if (custom.isEmpty()) return DeckPad(PAD_CUSTOM, "My pad", emptyList())
        val keys = custom.map { it.toDeckKey() }
        val cells = maxOf(12, (keys.size + 3) / 4 * 4)
        val grid = (keys + List(cells - keys.size) { DeckKey("") }).chunked(4)
        return DeckPad(PAD_CUSTOM, "My pad", grid)
    }
}

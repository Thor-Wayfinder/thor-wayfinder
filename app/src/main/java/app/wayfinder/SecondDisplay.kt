package app.wayfinder

import android.view.Display
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * 1.5-beta3 (D-18, test plan SCR-083 / SCR-120 / SCR-219 / SCR-220, HUB-230): "the bottom screen" is the Thor's own second
 * screen. It used to be the first display that isn't the top one, which can be a TV or monitor when docked: Where Wayfinder
 * opens, swaps, screenshots, the frame-rate counter and the bottom screen's actions could land on the TV.
 *
 * The rule, read from Android and never from a device's own ids:
 * - a built-in screen is a display of type INTERNAL (the hidden `Display.getType()`; AYN's "Screen-2" is INTERNAL with
 *   FLAG_PRESENTATION, a TV on the dock is EXTERNAL, Android's simulated display OVERLAY, a virtual one VIRTUAL);
 * - when the type can't be read, the panels' names, as [Dock.isExternal] reads them ("Built-in…", "Screen-2");
 * - a private or invalid display is never the built-in second screen;
 * - no built-in second screen in the list: none. GitHub #153: the old fallback (the first display that isn't the top one)
 *   made a TV, the simulated display or the Retroid add-on "the bottom screen" of a one-panel device. [Screens] has the
 *   whole picture (one screen, two, or on a TV). Slice 7d-2: the add-on is the second screen again through [Screens]
 *   ([ExternalIs], by its size or the user's choice), never through this pick.
 * Pure (SecondDisplayTest) but for [facts] / [of], which read a [Display].
 */
object SecondDisplay {
    /** android.view.Display's hidden TYPE_INTERNAL (TYPE_EXTERNAL = 2, TYPE_WIFI = 3, TYPE_OVERLAY = 4, TYPE_VIRTUAL = 5). */
    const val TYPE_INTERNAL = 1
    const val TYPE_UNKNOWN = 0

    /** What the rule reads of one display; [type] null = it couldn't be read. [inches]: slice 7d-2 (GitHub #153), its diagonal
     *  when its dpi is believable ([ScreenRules.inches]), else null (unknown: a TV, on the safe side). */
    data class Facts(val id: Int, val type: Int?, val name: String, val private: Boolean = false, val valid: Boolean = true,
                     val inches: Double? = null)

    /** One of the device's own panels. */
    fun builtIn(f: Facts): Boolean {
        if (!f.valid || f.private) return false
        val t = f.type
        if (t != null && t != TYPE_UNKNOWN) return t == TYPE_INTERNAL
        return f.name.startsWith("Built-in", true) || f.name.equals("Screen-2", true)
    }

    /** The device's own bottom panel among [all] (in Android's order), [top] left out: the first built-in one, else none. */
    fun pick(all: List<Facts>, top: Int): Int? {
        val others = all.filter { it.id != top }
        return others.firstOrNull { builtIn(it) }?.id
    }

    /** [d] as the rule reads it. Any thread. */
    fun facts(d: Display): Facts = Facts(
        id = d.displayId,
        type = runCatching { HiddenApiBypass.invoke(Display::class.java, d, "getType") as? Int }.getOrNull(),
        name = d.name.orEmpty(),
        private = (d.flags and Display.FLAG_PRIVATE) != 0,
        valid = d.isValid,
        // its size as the screen gives it (EDID through the display driver; Android makes a dpi up when it gives none)
        inches = runCatching {
            val m = android.util.DisplayMetrics().also { @Suppress("DEPRECATION") d.getRealMetrics(it) }
            ScreenRules.inches(m.widthPixels, m.heightPixels, m.xdpi, m.ydpi)
        }.getOrNull())

    /** The device's own bottom panel among [displays] (DisplayManager.getDisplays()); null with one panel. The feature view
     *  (no bottom screen while docked with the bottom dark) is [Screens.of]'s `second`. */
    fun of(displays: Array<Display>, top: Int = Display.DEFAULT_DISPLAY): Int? = pick(displays.map { facts(it) }, top)
}

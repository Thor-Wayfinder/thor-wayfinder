package app.wayfinder

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 1.5-beta3 (step P): ONE sampler for the quick panel. The header (every second) and the Details
 * card (every 2 s) each kept their own [HwStats], so each kept its own CPU-load delta and the two could disagree. Now one
 * [HwStats] a second feeds both; the Details card's extra reads (the charger, the draw averaged over 10 s, the energy left, the
 * fan's mode) run every 2 s and only while something shows them ([use]); storage is read once, when first shown.
 * Lives while the panel (or the Hub's Quick panel page) is open: no new background cost.
 */
class PanelStats(private val ctx: Context) {
    private val hw = HwStats(ctx)
    private val power = PowerAverage()

    var snap by mutableStateOf<HwSnapshot?>(null)
        private set
    var time by mutableStateOf("")
        private set
    var plug by mutableStateOf<Charging.Now?>(null)
        private set
    var watts by mutableStateOf<Float?>(null)
        private set
    var hoursLeft by mutableStateOf<Float?>(null)
        private set
    var fanMode by mutableStateOf<Int?>(null)
        private set
    var storage by mutableStateOf<StorageFree?>(null)
        private set
    /** How many cards show the slower readings now (Details): 0 = they are not read. */
    private val users = mutableIntStateOf(0)
    /** 1.5-beta3 final review: how many show the hardware numbers ([snap]) now: 0 = the hardware is not read (a page of
     *  shortcuts, no numbers at the top: only the clock ticks). */
    private val readers = mutableIntStateOf(0)

    fun use(on: Boolean) { users.intValue = (users.intValue + if (on) 1 else -1).coerceAtLeast(0) }
    fun useHardware(on: Boolean) { readers.intValue = (readers.intValue + if (on) 1 else -1).coerceAtLeast(0) }

    /** The loop (a LaunchedEffect of the panel): every second the clock and, while something shows them, the hardware; every
     *  2 s the rest while a card shows it. */
    suspend fun run() {
        var n = 0
        while (true) {
            time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
            if (readers.intValue > 0) snap = withContext(Dispatchers.IO) { hw.sample() }
            if (users.intValue > 0 && n % 2 == 0) slow()
            n++
            // a second; less when the first reader comes (a page with numbers, shown while the hardware was not read)
            val read = readers.intValue > 0
            if (read) delay(1000)
            else kotlinx.coroutines.withTimeoutOrNull(1000) { androidx.compose.runtime.snapshotFlow { readers.intValue > 0 }.first { it } }
        }
    }

    private suspend fun slow() {
        // the Battery page's way (BatteryPage NowCard): what the Thor draws, averaged, and the energy left ÷ that draw
        val now = withContext(Dispatchers.IO) { Charging.now(ctx) }
        val w = withContext(Dispatchers.IO) { Charging.drawWatts(ctx) }
        watts = power.add(now.plugged, w)
        plug = now
        val e = if (!now.plugged) withContext(Dispatchers.IO) { Charging.energyWh() } else null
        hoursLeft = PowerAverage.hoursLeft(e, watts)
        fanMode = withContext(Dispatchers.IO) { runCatching { Settings.System.getInt(ctx.contentResolver, "fan_mode") }.getOrNull() }
        if (storage == null) storage = withContext(Dispatchers.IO) { StorageFree.read(ctx) }
    }

    /** What the Details card shows now. */
    fun readings(fps: FpsView?): PanelReadings =
        PanelReadings(snap, fanMode, plug?.plugged == true, plug?.phrase, watts, hoursLeft, storage, fps)
}

/** 1.5-beta3 (step P): the draw averaged over the last 5 reads (10 s); a plug in or out starts a new average. Pure (PanelStatsTest). */
class PowerAverage(private val size: Int = 5) {
    private val samples = ArrayDeque<Float>()
    private var plugged: Boolean? = null

    /** One read ([w] null = unreadable: the average starts over). Returns the average, null when none. */
    fun add(plugged: Boolean, w: Float?): Float? {
        if (plugged != this.plugged) samples.clear()
        this.plugged = plugged
        if (w == null) samples.clear() else { samples.addLast(w); if (samples.size > size) samples.removeFirst() }
        return samples.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    companion object {
        /** The hours left: the energy ÷ the draw, above 0.3 W (below, the number means nothing). */
        fun hoursLeft(energyWh: Float?, watts: Float?): Float? =
            if (energyWh == null || watts == null || watts <= 0.3f) null else energyWh / watts
    }
}

/** 1.5-beta3 (step P): free space, inside and on a memory card (GB; null = none or unreadable). Read once a panel opening. */
data class StorageFree(val inside: Float?, val card: Float?) {
    companion object {
        fun read(ctx: Context): StorageFree {
            fun free(f: java.io.File?): Float? = f?.let { runCatching { android.os.StatFs(it.path).availableBytes / 1e9f }.getOrNull() }
            val card = runCatching {
                ctx.getExternalFilesDirs(null).drop(1).firstOrNull { it != null && android.os.Environment.isExternalStorageRemovable(it) }
            }.getOrNull()
            return StorageFree(free(android.os.Environment.getDataDirectory()), free(card))
        }
    }
}

/** D-14: [h] hours in words: "2 h 5 min", and under an hour only the minutes ("45 min", never "0 h 45 min"). */
internal fun durationWords(h: Float): String {
    val m = (h * 60).toInt().coerceAtLeast(0)
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}

/** 1.5-beta3 (step P): everything the Details card can show, as read now. */
data class PanelReadings(
    val snap: HwSnapshot?, val fanMode: Int?, val plugged: Boolean, val plugPhrase: String?, val watts: Float?,
    val hoursLeft: Float?, val storage: StorageFree?, val fps: FpsView?,
)

/**
 * 1.5-beta3 (step P): the Details card's words, readout by readout ([DetailsItems] ids). Pure
 * (DetailsCardTest). Full = today's two rows of three ([value]); Small = one line ([short]); Large = big numbers in three
 * columns ([big] over [under]), coloured by heat ([heat]: 0 cool, 1 warm, 2 hot, null = no colour).
 */
object DetailsText {
    private fun deg(t: Float?) = t?.let { "%.0f°".format(it) }
    private fun hours(h: Float) = durationWords(h)
    private fun fanWord(m: Int?) = m?.let { mode -> FanMode.values().firstOrNull { it.value == mode }?.label ?: "Custom" }

    /** Full: a readout's value as today's card wrote it (CPU "3.2 GHz · 61°"…). Battery leaves its time left to "Time left"
     *  when that readout is on too ([items]). */
    fun value(id: String, r: PanelReadings, items: List<String> = DetailsItems.DEFAULT): String {
        val v = r.snap
        return when (id) {
            "cpu" -> listOfNotNull(v?.cpuGhz?.let { "%.1f GHz".format(it) }, deg(v?.cpuTemp)).joinToString(" · ")
            "gpu" -> listOfNotNull(v?.gpuMhz?.let { "$it MHz" }, deg(v?.gpuTemp)).joinToString(" · ")
            "fan" -> listOfNotNull(fanWord(r.fanMode), v?.fanPct?.let { "$it %" }).joinToString(" · ")
            "battery" -> listOfNotNull(deg(v?.batteryTemp),
                if (r.plugged) r.plugPhrase ?: "charging"
                else if ("time" in items) null else r.hoursLeft?.let { "${hours(it)} left" }).joinToString(" · ")
            "power" -> r.watts?.let { "%.1f W".format(it) } ?: ""
            "ram" -> v?.ramUsedGb?.let { u -> "%.1f / %.0f GB".format(u, v.ramTotalGb ?: 0f) } ?: ""
            "usage" -> listOfNotNull(v?.cpuLoad?.let { "CPU $it %" }, v?.gpuLoad?.let { "GPU $it %" }).joinToString(" · ")
            "time" -> if (r.plugged) r.plugPhrase ?: "charging" else r.hoursLeft?.let { hours(it) } ?: ""
            "storage" -> listOfNotNull(r.storage?.inside?.let { "%.0f GB free".format(it) },
                r.storage?.card?.let { "card %.0f GB".format(it) }).joinToString(" · ")
            "fps" -> fps(r.fps)
            else -> ""
        }
    }

    private fun fps(f: FpsView?): String = when {
        f == null || !f.game -> "No game"
        f.now == null -> ""
        f.now == 0 -> "idle"
        else -> "${f.now} FPS"
    }

    /** Each readout's widest value, so nothing jumps when one changes (the card's one text size). */
    fun widest(id: String): String = when (id) {
        "cpu" -> "3.2 GHz · 99°"; "gpu" -> "680 MHz · 99°"; "fan" -> "Custom · 100 %"; "battery" -> "45° · 23 h 59 min left"
        "power" -> "19.9 W"; "ram" -> "15.9 / 16 GB"; "usage" -> "CPU 100 % · GPU 100 %"; "time" -> "23 h 59 min"
        "storage" -> "999 GB free · card 999 GB"; "fps" -> "120 FPS"; else -> ""
    }

    /** Small: "CPU 52°", "Fan 40 %", "Battery 64 % · 3 h 10 left" — the readout's name and its shortest value. */
    fun short(id: String, r: PanelReadings, items: List<String> = DetailsItems.DEFAULT): String {
        val v = r.snap
        val s = when (id) {
            "cpu" -> deg(v?.cpuTemp); "gpu" -> deg(v?.gpuTemp)
            "fan" -> v?.fanPct?.let { "$it %" } ?: fanWord(r.fanMode)
            "battery" -> listOfNotNull(v?.battery?.let { "$it %" },
                if (r.plugged || "time" in items) null else r.hoursLeft?.let { "${it.toInt()} h ${((it % 1) * 60).toInt()} left" })
                .joinToString(" · ").ifEmpty { null }
            "time" -> if (r.plugged) r.plugPhrase ?: "charging" else r.hoursLeft?.let { "${it.toInt()} h ${((it % 1) * 60).toInt()}" }
            "power" -> r.watts?.let { "%.1f W".format(it) }
            "ram" -> v?.ramUsedGb?.let { "%.1f GB".format(it) }
            "usage" -> v?.cpuLoad?.let { "$it %" }
            "storage" -> r.storage?.inside?.let { "%.0f GB".format(it) }
            "fps" -> r.fps.let { f -> if (f == null || !f.game) "none" else f.now?.let { if (it == 0) "idle" else "$it" } }
            else -> null
        }
        return "${DetailsItems.NAMES[id] ?: id} ${s ?: "…"}"
    }

    /** Large: the big number. */
    fun big(id: String, r: PanelReadings): String {
        val v = r.snap
        return when (id) {
            "cpu" -> deg(v?.cpuTemp); "gpu" -> deg(v?.gpuTemp)
            "fan" -> v?.fanPct?.let { "$it %" } ?: fanWord(r.fanMode)
            "battery" -> v?.battery?.let { "$it %" }
            "power" -> r.watts?.let { "%.1f W".format(it) }
            "ram" -> v?.ramUsedGb?.let { "%.1f GB".format(it) }
            "usage" -> v?.cpuLoad?.let { "$it %" }
            "time" -> if (r.plugged) "On" else r.hoursLeft?.let { "${it.toInt()} h ${((it % 1) * 60).toInt()}" }
            "storage" -> r.storage?.inside?.let { "%.0f GB".format(it) }
            "fps" -> r.fps?.takeIf { it.game }?.now?.let { if (it == 0) "idle" else "$it" }
            else -> null
        } ?: "…"
    }

    /** Large: the line under the big number ("CPU · 34 %", "Fan · Smart"). */
    fun under(id: String, r: PanelReadings): String {
        val v = r.snap
        val name = DetailsItems.NAMES[id] ?: id
        val extra = when (id) {
            "cpu" -> v?.cpuLoad?.let { "$it %" }; "gpu" -> v?.gpuLoad?.let { "$it %" }
            "fan" -> fanWord(r.fanMode)
            "battery" -> deg(v?.batteryTemp)
            "ram" -> v?.ramTotalGb?.let { "of %.0f GB".format(it) }
            "usage" -> v?.gpuLoad?.let { "GPU $it %" }
            "time" -> if (r.plugged) r.plugPhrase ?: "charging" else null
            "storage" -> "free"
            "fps" -> "FPS"
            else -> null
        }
        return if (id == "usage") "CPU" + (extra?.let { " · $it" } ?: "") else listOfNotNull(name, extra).joinToString(" · ")
    }

    /** How hot a Large readout is: CPU / GPU under 60° cool, under 75° warm, else hot; the battery under 40° / 45°. Null = no
     *  heat colour (the text colour). The frame rate takes the counter's colours instead ([app.wayfinder.ui.rateColour]). */
    fun heat(id: String, r: PanelReadings): Int? {
        val v = r.snap
        fun level(t: Float?, warm: Float, hot: Float) = t?.let { if (it < warm) 0 else if (it < hot) 1 else 2 }
        return when (id) {
            "cpu" -> level(v?.cpuTemp, 60f, 75f)
            "gpu" -> level(v?.gpuTemp, 60f, 75f)
            "battery" -> level(v?.batteryTemp, 40f, 45f)
            else -> null
        }
    }

    /** Rounded for a TalkBack reading of the whole card: "CPU 3.2 GHz · 61°, GPU …". */
    fun spoken(items: List<String>, r: PanelReadings): String =
        items.joinToString(", ") { "${DetailsItems.NAMES[it] ?: it} ${value(it, r, items).ifEmpty { "unknown" }}" }
}

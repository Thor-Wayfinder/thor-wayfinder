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
    /** 1.5.1 (panel polish round 2, A14): the time to full (ms) while plugged in ([BatteryManager.computeChargeTimeRemaining],
     *  no permission), read with the slower reads; null = unplugged or Android does not know (-1). */
    var fullInMs by mutableStateOf<Long?>(null)
        private set
    /** How many cards show the slower readings now (Details): 0 = they are not read. */
    private val users = mutableIntStateOf(0)
    /** 1.5-beta3 final review: how many show the hardware numbers ([snap]) now: 0 = the hardware is not read (a page of
     *  shortcuts, no numbers at the top: only the clock ticks). */
    private val readers = mutableIntStateOf(0)

    /** When the slower reads last stopped (0 = running, or never ran). */
    private var pausedAt = 0L

    fun use(on: Boolean) {
        val before = users.intValue
        users.intValue = (before + if (on) 1 else -1).coerceAtLeast(0)
        val now = android.os.SystemClock.uptimeMillis()
        // review (1.5.1): Details now asks only when a readout needs them, so they stop more often; the draw's average
        // held reads from before the stop (minutes old) and mixed them in for its 10 s. A pause past one average starts over
        if (before > 0 && users.intValue == 0) pausedAt = now
        if (before == 0 && users.intValue > 0) { if (PowerAverage.staleAfter(pausedAt, now)) power.reset(); pausedAt = 0L }
    }
    /** The debug widget gallery only (app/src/debug): fixed values, on a sampler whose [run] never starts. Nothing in
     *  src/main calls it (a release build still has it: the keep rule in proguard-rules.pro). */
    internal fun pin(snap: HwSnapshot?, time: String, plug: Charging.Now?, watts: Float?, hoursLeft: Float?, fanMode: Int?,
                     storage: StorageFree?, fullInMs: Long? = null) {
        this.snap = snap; this.time = time; this.plug = plug; this.watts = watts; this.hoursLeft = hoursLeft
        this.fanMode = fanMode; this.storage = storage; this.fullInMs = fullInMs
    }
    fun useHardware(on: Boolean) { readers.intValue = (readers.intValue + if (on) 1 else -1).coerceAtLeast(0) }

    /** The loop (a LaunchedEffect of the panel): every second the clock and, while something shows them, the hardware; every
     *  2 s the rest while a card shows it. */
    suspend fun run() {
        var n = 0
        while (true) {
            time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
            if (readers.intValue > 0) snap = withContext(Dispatchers.IO) { hw.sample() }
            // round-2 review (finding 4): the first slower read comes on the next tick, not up to 2 s later
            if (users.intValue > 0 && (n % 2 == 0 || plug == null)) slow()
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
        fullInMs = if (now.plugged && BatteryWords.SHOW_FULL_IN) withContext(Dispatchers.IO) { chargeTimeLeft() } else null
        fanMode = withContext(Dispatchers.IO) { runCatching { Settings.System.getInt(ctx.contentResolver, "fan_mode") }.getOrNull() }
        if (storage == null) storage = withContext(Dispatchers.IO) { StorageFree.read(ctx) }
    }

    /** Android's own guess of the time to full (API 28+, no permission); -1 or an error = null. */
    private fun chargeTimeLeft(): Long? = runCatching {
        ctx.getSystemService(android.os.BatteryManager::class.java)?.computeChargeTimeRemaining()
    }.getOrNull()?.takeIf { it > 0L }

    /** What the Details card shows now. */
    fun readings(fps: FpsView?): PanelReadings =
        PanelReadings(snap, fanMode, plug?.plugged == true, plug?.phrase, watts, hoursLeft, storage, fps, fullInMs, slowRead = plug != null)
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

    /** Forgets every read: the next one starts a new average. */
    fun reset() { samples.clear(); plugged = null }

    companion object {
        /** One average's span: 5 reads, one each 2 s. */
        const val SPAN_MS = 10_000L

        /** Review (1.5.1): the reads stopped at [pausedAt] (0 = they did not) are older than one average at [now]. Pure. */
        fun staleAfter(pausedAt: Long, now: Long): Boolean = pausedAt > 0L && now - pausedAt >= SPAN_MS

        /** The hours left: the energy ÷ the draw, above 0.3 W (below, the number means nothing). */
        fun hoursLeft(energyWh: Float?, watts: Float?): Float? =
            if (energyWh == null || watts == null || watts <= 0.3f) null else energyWh / watts
    }
}

/** 1.5-beta3 (step P): free space, inside and on a memory card (GB; null = none or unreadable). Read once a panel opening.
 *  1.5.1 (panel polish B2): [insideTotal] = the inside storage's size (GB, the same StatFs call; null = unread), so a low
 *  free share can warn (under 10 % amber, under 5 % red) and Storage 2x1 can show the total. */
data class StorageFree(val inside: Float?, val card: Float?, val insideTotal: Float? = null) {
    companion object {
        fun read(ctx: Context): StorageFree {
            fun stat(f: java.io.File?): android.os.StatFs? = f?.let { runCatching { android.os.StatFs(it.path) }.getOrNull() }
            val card = runCatching {
                ctx.getExternalFilesDirs(null).drop(1).firstOrNull { it != null && android.os.Environment.isExternalStorageRemovable(it) }
            }.getOrNull()
            val inside = stat(android.os.Environment.getDataDirectory())
            return StorageFree(inside?.availableBytes?.let { it / 1e9f }, stat(card)?.availableBytes?.let { it / 1e9f },
                inside?.totalBytes?.let { it / 1e9f })
        }
    }
}

/** D-14: [h] hours in words: "2 h 5 min", and under an hour only the minutes ("45 min", never "0 h 45 min"). 1.5.1 (panel
 *  polish B2, #19): whole hours alone ("4 h", the entry "{1} h"; "4 h 0 min" read as a typo). */
internal fun durationWords(h: Float): String {
    val m = (h * 60).toInt().coerceAtLeast(0)
    return when {
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}

/** 1.5.1 (panel polish B2): how a caption under a reading speaks: plain (textTertiary), or a state's colour (the STATE
 *  role: warm or low = warn, hot or very low = danger, charging = positive). Colour is never the only signal: a toned caption
 *  says it in words too. */
enum class Tone { PLAIN, WARN, DANGER, GOOD;
    companion object {
        /** A heat or alert level (0 / null normal, 1 warn, 2 danger) as a tone. */
        fun of(level: Int?): Tone = when (level) { 1 -> WARN; 2 -> DANGER; else -> PLAIN }
    }
}

/** 1.5.1 (panel polish B2): a caption's whole entries, longest first (the fit ladder takes the first that fits), and its tone. */
data class Caption(val forms: List<String>, val tone: Tone = Tone.PLAIN)

/** 1.5-beta3 (step P): everything the Details card can show, as read now. */
data class PanelReadings(
    val snap: HwSnapshot?, val fanMode: Int?, val plugged: Boolean, val plugPhrase: String?, val watts: Float?,
    val hoursLeft: Float?, val storage: StorageFree?, val fps: FpsView?,
    /** 1.5.1 (panel polish round 2, A14): the time to full while plugged in (ms); null = unknown. */
    val fullInMs: Long? = null,
    /** Round-2 review (finding 4): the slower reads (the charger, the draw, the time left or to full) have come at least
     *  once; false = [plugged], [watts], [hoursLeft] and [fullInMs] are not known yet (placeholders, never "…"). */
    val slowRead: Boolean = true,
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
            // phase B review: units in templates ("{1} / {2} GB", "{1} FPS", "{1} GB"), so "GB" and "FPS" translate here too
            "ram" -> v?.ramUsedGb?.let { u -> "${gb1(u)} / ${StorageWords.gb(v.ramTotalGb ?: 0f)} GB" } ?: ""
            "usage" -> listOfNotNull(v?.cpuLoad?.let { "CPU $it %" }, v?.gpuLoad?.let { "GPU $it %" }).joinToString(" · ")
            "time" -> if (r.plugged) r.plugPhrase ?: "charging" else r.hoursLeft?.let { hours(it) } ?: ""
            // 1.5.1 (phase B): templates ("{1} GB free", "card {1} GB"), so the pieces reach the catalogue; the same words
            "storage" -> listOfNotNull(r.storage?.inside?.let { "${StorageWords.gb(it)} GB free" },
                r.storage?.card?.let { "card ${StorageWords.gb(it)} GB" }).joinToString(" · ")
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
            "ram" -> v?.ramUsedGb?.let { "${gb1(it)} GB" }
            "usage" -> v?.cpuLoad?.let { "$it %" }
            "storage" -> r.storage?.inside?.let { "${StorageWords.gb(it)} GB" }
            "fps" -> r.fps.let { f -> if (f == null || !f.game) "none" else f.now?.let { if (it == 0) "idle" else "$it" } }
            else -> null
        }
        // 1.5.1 (phase B): each readout's name and value as one template ("Fan {1}", "Usage {1}"): the one-line Details of
        // the new panel draws the joined line whole, so each piece is a whole catalogue entry (the same words as before)
        val x = s ?: "…"
        return when (id) {
            "cpu" -> "CPU $x"; "gpu" -> "GPU $x"; "fan" -> "Fan $x"; "battery" -> "Battery $x"; "power" -> "Power $x"
            "ram" -> "RAM $x"; "usage" -> "Usage $x"; "time" -> "Time left $x"; "storage" -> "Storage $x"; "fps" -> "Frame rate $x"
            else -> "${DetailsItems.NAMES[id] ?: id} $x"
        }
    }

    /** Large: the big number. */
    fun big(id: String, r: PanelReadings): String {
        val v = r.snap
        return when (id) {
            "cpu" -> deg(v?.cpuTemp); "gpu" -> deg(v?.gpuTemp)
            "fan" -> v?.fanPct?.let { "$it %" } ?: fanWord(r.fanMode)
            "battery" -> v?.battery?.let { "$it %" }
            "power" -> r.watts?.let { "%.1f W".format(it) }
            "ram" -> v?.ramUsedGb?.let { "${gb1(it)} GB" }
            "usage" -> v?.cpuLoad?.let { "$it %" }
            "time" -> if (r.plugged) "On" else r.hoursLeft?.let { "${it.toInt()} h ${((it % 1) * 60).toInt()}" }
            "storage" -> r.storage?.inside?.let { "${StorageWords.gb(it)} GB" }
            "fps" -> r.fps?.takeIf { it.game }?.now?.let { if (it == 0) "idle" else "$it" }
            else -> null
        } ?: "…"
    }

    /** Large: the line under the big number ("CPU · 34 %", "Fan · Smart"). */
    fun under(id: String, r: PanelReadings): String {
        val name = DetailsItems.NAMES[id] ?: id
        val extra = extra(id, r)
        return if (id == "usage") "CPU" + (extra?.let { " · $it" } ?: "") else listOfNotNull(name, extra).joinToString(" · ")
    }

    /** [under]'s second value ("34 %", "Smart", "of 11 GB"); null = none. */
    private fun extra(id: String, r: PanelReadings): String? {
        val v = r.snap
        return when (id) {
            "cpu" -> v?.cpuLoad?.let { "$it %" }; "gpu" -> v?.gpuLoad?.let { "$it %" }
            "fan" -> fanWord(r.fanMode)
            "battery" -> deg(v?.batteryTemp)
            "ram" -> v?.ramTotalGb?.let { "of ${StorageWords.gb(it)} GB" }
            "usage" -> v?.gpuLoad?.let { "GPU $it %" }
            "time" -> if (r.plugged) r.plugPhrase ?: "charging" else null
            "storage" -> "free"
            "fps" -> "FPS"
            else -> null
        }
    }

    /** One decimal ("5.1"): RAM in GB. */
    private fun gb1(x: Float): String = "%.1f".format(x)

    /**
     * Phase B review: the caption under a Details number in a cell, as whole entries, longest first (the fit ladder takes
     * the first that fits): the readout's name with its second value ([under]: "CPU · 34 %", "Time left · charging",
     * "RAM · of 11 GB"), then the name alone. [ring] (the 1x1 ring, which holds the number only): the unit joins the name
     * ([RING_NAMES]: "Battery %", "Fan %", "CPU %"). The battery's charge says Low or Very low in every candidate (#13:
     * the colour is never the only signal). Pure.
     */
    fun caption(id: String, r: PanelReadings, ring: Boolean = false): List<String> {
        val name = if (ring) RING_NAMES[id] ?: (DetailsItems.NAMES[id] ?: id) else DetailsItems.NAMES[id] ?: id
        if (id == "battery") {
            // 1.5.1 (panel polish B2, decision b): charging beats low (the ring is green): the charger's word, never "Low"
            val low = if (r.plugged) BatteryWords.chargerWord(r.plugPhrase) else BatteryWords.levelWord(r.snap?.battery)
            val temp = deg(r.snap?.batteryTemp)
            return listOfNotNull(listOfNotNull(name, low, temp).joinToString(" · "), listOfNotNull(name, low).joinToString(" · "), low ?: name)
                .distinct()
        }
        // the fan's mode is already the hero when its speed can't be read: not said twice
        val extra = if (id == "fan" && r.snap?.fanPct == null) null else extra(id, r)
        val long = if (id == "usage" && !ring) under(id, r) else listOfNotNull(name, extra).joinToString(" · ")
        return listOf(long, name).distinct()
    }

    /** The 1x1 ring's names: the unit the ring leaves out. */
    val RING_NAMES = mapOf("battery" to "Battery %", "fan" to "Fan %", "usage" to "CPU %")

    /** Phase B review: the 1x1 cell draws [id] as a ring: a share ([isPercent]) that is read, or not read yet (a loading
     *  bar in the hole). A share this Thor can't read (the fan's speed may stay unknown) shows its word instead (the fan's
     *  mode: [hero]), never an empty ring with "…". Pure. */
    fun ring(id: String, r: PanelReadings): Boolean = isPercent(id) && (waiting(id, r) || percent(id, r) != null)

    /** Phase B review: a Details value two rows high as whole entries, longest first: the value, then its first piece
     *  alone when it is a list ("112 GB free · card 400 GB", then "112 GB free"). Pure. */
    fun valueForms(id: String, r: PanelReadings, items: List<String> = DetailsItems.DEFAULT): List<String> {
        val v = value(id, r, items).ifEmpty { "…" }
        val first = v.substringBefore(" · ")
        return if (first != v) listOf(v, first) else listOf(v)
    }

    /** 1.5.1 (panel polish B2, #24): a hero's reading as ONE text from its whole template ("58°", "64 %", "9.6 W",
     *  "7.4 GB", "3 h 12 min", "58 FPS"; the unit drawn small by the hero, "°" inline); [word] = a word in the number's place
     *  (the fan's mode, "Idle", the charger's word, "…": the text ladder, no unit). 1.5.1 (device pass, Details 4x1): a word
     *  is never drawn in the hero's style ([app.wayfinder.ui.PanelHero]: the Body role in the hero's line); [forms] = its
     *  whole entries, longest first (a readout with no game: [NEEDS_GAME], rule R5). */
    data class Hero(val text: String, val word: Boolean, val forms: List<String> = listOf(text))

    /** The hero of [id], ONE formatter per readout (#24): every size and widget that shows it draws this. */
    fun hero(id: String, r: PanelReadings): Hero {
        val v = r.snap
        fun num(t: String?) = t?.let { Hero(it, false) }
        val h = when (id) {
            "cpu" -> num(v?.cpuTemp?.let { "${deg0(it)}°" })
            "gpu" -> num(v?.gpuTemp?.let { "${deg0(it)}°" })
            "fan" -> num(v?.fanPct?.let { "$it %" }) ?: fanWord(r.fanMode)?.let { Hero(it, true) }
            "battery" -> num(v?.battery?.let { "$it %" })
            // the Thor's draw (sign-free: Charging.drawWatts is what it draws, on the charger too, not the battery's flow)
            "power" -> num(r.watts?.let { "%.1f W".format(it) })
            "ram" -> num(v?.ramUsedGb?.let { "${gb1(it)} GB" })
            "usage" -> num(v?.cpuLoad?.let { "$it %" })
            // 1.5.1 (panel polish round 2, A11): plugged in, the time to full when Android knows it, else the charger's word
            "time" -> if (r.plugged) fullIn(r)?.let { Hero(it, false) } ?: Hero(BatteryWords.chargerWord(r.plugPhrase), true)
                else num(r.hoursLeft?.let { durationWords(it) })
            "storage" -> num(r.storage?.inside?.let { "${StorageWords.gb(it)} GB" })
            "fps" -> r.fps.let { f ->
                // 1.5.1 (device pass): no game = the panel's one wording (R5), quiet in the hero's line ("No game" was drawn
                // at the hero's size); the caption names the readout ("Frame rate")
                if (f == null || !f.game) Hero(NEEDS_GAME.last(), true, NEEDS_GAME)
                else f.now?.let { if (it == 0) Hero(IDLE, true) else Hero("$it FPS", false) }
            }
            else -> null
        }
        return h ?: Hero("…", true)
    }

    private fun deg0(t: Float): String = "%.0f".format(t)

    /** The time to full as words ("1 h 5 min"); null = unknown, or the read turned off ([BatteryWords.SHOW_FULL_IN]). */
    private fun fullIn(r: PanelReadings): String? = BatteryWords.fullIn(r.plugged, r.fullInMs)

    /** The widest reading [hero] can show for [id], its unit included (its fit is chosen on it, so the number never jumps). */
    fun widestNumber(id: String): String = when (id) {
        "cpu", "gpu" -> "100°"; "power" -> "19.9 W"; "ram" -> "15.9 GB"; "time" -> "23 h 59 min"; "storage" -> "999 GB"
        "fps" -> "120 FPS"; else -> "100 %"
    }

    /** The widest of [ids]' readings (a card's one hero scale is chosen on it: [app.wayfinder.ui.PanelSlots]). Pure. */
    fun widestOf(ids: List<String>): String = ids.map { widestNumber(it) }.maxByOrNull { it.length } ?: "100 %"

    /** 1.5.1 (panel polish B2, Details): the caption under [id]'s hero, longest first, and its tone. Warm or hot: the
     *  state in words ("CPU · warm", then "Warm"); the battery low ("Battery low") or plugged in (the charger's word, green:
     *  charging beats low); storage low ("Storage low"); else the name with its second values ("CPU · 2.8 GHz · 34 % load",
     *  "CPU · 34 % load", "CPU"). Pure (DetailsCardTest). */
    fun heroCaption(id: String, r: PanelReadings, refresh: Int? = null): Caption {
        val v = r.snap
        if (id == "cpu" || id == "gpu") heat(id, r)?.takeIf { it > 0 }?.let { lv -> return heatCaption(id, lv) }
        // review fix (phase B2, decision b): a slow frame rate says it too ([refresh]: the screen's rate it is judged against)
        if (id == "fps") r.fps?.takeIf { it.game }?.now?.let { PanelFpsRules.alert(app.wayfinder.ui.rateLevel(it, refresh)) }?.let { return it }
        return when (id) {
            "cpu" -> Caption(listOfNotNull(
                if (v?.cpuGhz != null && v.cpuLoad != null) "CPU · ${gb1(v.cpuGhz)} GHz · ${v.cpuLoad} % load" else null,
                v?.cpuLoad?.let { "CPU · $it % load" }, "CPU"))
            "gpu" -> Caption(listOfNotNull(
                if (v?.gpuMhz != null && v.gpuLoad != null) "GPU · ${v.gpuMhz} MHz · ${v.gpuLoad} % load" else null,
                v?.gpuLoad?.let { "GPU · $it % load" }, "GPU"))
            // the fan's mode is the hero when its speed can't be read: not said twice
            "fan" -> Caption(listOfNotNull(if (v?.fanPct != null) fanWord(r.fanMode)?.let { "Fan · $it" } else null, "Fan"))
            "battery" -> BatteryWords.heroCaption(v?.battery, r.plugged, r.plugPhrase, r.hoursLeft, v?.batteryTemp?.let { BatteryWords.deg(it) },
                heat("battery", r), r.fullInMs)
            "power" -> Caption(listOf("Power"))
            // 1.5.1 (panel polish round 2, A11): the noun first ("RAM · of 16 GB used" read backwards)
            "ram" -> Caption(listOfNotNull(v?.ramTotalGb?.let { "RAM used · of ${StorageWords.gb(it)} GB" }, RAM_USED))
            "usage" -> Caption(listOfNotNull(v?.gpuLoad?.let { "CPU load · GPU $it %" }, "CPU load"))
            "time" -> Caption(listOf(if (r.plugged) (if (fullIn(r) != null) BatteryWords.UNTIL_FULL else BatteryWords.CHARGER) else TIME_LEFT))
            "storage" -> StorageWords.caption(r.storage)
            "fps" -> Caption(listOfNotNull(r.fps?.takeIf { it.game }?.average?.let { "Frame rate · avg $it" }, "Frame rate"))
            else -> Caption(listOf(DetailsItems.NAMES[id] ?: id))
        }
    }

    /** The short caption (a narrow slot: the One line strip, the Square's cells): the alert in words when there is one, else
     *  the readout's bare name ([heroCaption]'s last form: "CPU", "CPU load", "Storage free", "Charger"…). Pure. */
    fun nameCaption(id: String, r: PanelReadings, refresh: Int? = null): Caption {
        val full = heroCaption(id, r, refresh)
        return if (full.tone != Tone.PLAIN) full else Caption(listOf(full.forms.last()))
    }

    /** A warm or hot reading's caption ([lv] 1 warm, 2 hot): "CPU · warm" / "CPU · hot", then "Warm" / "Hot". Pure. */
    fun heatCaption(id: String, lv: Int): Caption {
        val hot = lv >= 2
        val long = when (id) {
            "cpu" -> if (hot) "CPU · hot" else "CPU · warm"
            "gpu" -> if (hot) "GPU · hot" else "GPU · warm"
            "battery" -> if (hot) "Battery · hot" else "Battery · warm"
            else -> if (hot) "Temperature · hot" else "Temperature · warm"
        }
        return Caption(listOf(long, if (hot) HOT else WARM), Tone.of(lv))
    }

    const val TIME_LEFT = "Time left"
    const val RAM_USED = "RAM used"
    const val IDLE = "Idle"
    const val WARM = "Warm"
    const val HOT = "Hot"

    /** A readout drawn as a ring at the Small size (a share of 100), chosen by [id] only: the Small cell never flips
     *  between a ring and a number when a value is missing. */
    fun isPercent(id: String): Boolean = id == "battery" || id == "usage" || id == "fan"

    /** The ring's value (0 to 100); null = not known (the track only). */
    fun percent(id: String, r: PanelReadings): Int? = when (id) {
        "battery" -> r.snap?.battery; "usage" -> r.snap?.cpuLoad; "fan" -> r.snap?.fanPct
        else -> null
    }?.coerceIn(0, 100)

    /** The sampler has not read [id]'s source yet (a loading bar in its place). 1.5.1 (panel polish round 2, A11): the draw,
     *  the time left and the frame rate too until the sampler's first read ("…" flashed in their slot on every opening); a
     *  value still missing after it (unknown on this device) keeps its "…". Round-2 review (finding 4): the draw and the
     *  time wait for the slower reads too (a page with Details opened after one without: the hardware read, the charger
     *  not yet, "…" for up to 2 s). */
    fun waiting(id: String, r: PanelReadings): Boolean = when (id) {
        "storage" -> r.storage == null
        "power", "time" -> r.snap == null || !r.slowRead
        else -> r.snap == null
    }

    /** How hot a readout is: 0 normal, 1 warm, 2 hot. 1.5.1 (panel polish B2, decision b): the thresholds are
     *  [app.wayfinder.ui.HeatRules]' (the CPU and the GPU warm at 80°, hot at 90°; the battery 42° / 46°: today's 60 / 75 made
     *  a normal gaming GPU amber). Null = no heat colour (the text colour). The frame rate takes its own rule instead
     *  ([app.wayfinder.ui.rateColour]). */
    fun heat(id: String, r: PanelReadings): Int? {
        val v = r.snap
        return when (id) {
            "cpu" -> app.wayfinder.ui.HeatRules.chip(v?.cpuTemp)
            "gpu" -> app.wayfinder.ui.HeatRules.chip(v?.gpuTemp)
            "battery" -> app.wayfinder.ui.HeatRules.battery(v?.batteryTemp)
            else -> null
        }
    }

    /** Rounded for a TalkBack reading of the whole card: "CPU 3.2 GHz · 61°, GPU …". */
    fun spoken(items: List<String>, r: PanelReadings): String =
        items.joinToString(", ") { "${DetailsItems.NAMES[it] ?: it} ${value(it, r, items).ifEmpty { "unknown" }}" }
}

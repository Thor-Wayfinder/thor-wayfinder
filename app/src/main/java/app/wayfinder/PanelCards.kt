package app.wayfinder

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Round 8 (2026-09-25): the quick panel's cards — which ones show, in which order — arranged in its
 * edit mode (the pencil), next to the shortcut tiles. Two are widgets you add: live details
 * (temperatures, clocks, battery time left; build 18: power, fan, memory) and media controls. Stored in thor_panel as
 * `id:1,id:0,…` (1 = shown); unknown ids are dropped, missing ones added hidden at the end. Build 18 (E10, V04): "now" is named
 * "This app's settings" (its id kept) — "Now playing" sat under the media card's "Nothing playing".
 * 1.5-beta3 (step P): a Frame rate card (`fps`, hidden by default), each card's size in its own
 * key `card_sizes` and the Details card's readouts in `details_items` (never inside `cards`: beta2's parser needs exactly
 * `id:on`, a third field would reset everyone's cards after a restore on an older build), and the 10-minute history switch
 * `history` (off by default). Absent keys = today's look. The rules are pure ([PanelCardRules], [DetailsItems]: JVM tests).
 */
object PanelCards {
    val NAMES = linkedMapOf(
        "now" to "This app's settings", "screens" to "Screen modes", "levels" to "Brightness and volume",
        "details" to "Details: temperatures, clocks, power, fan, memory", "media" to "Media: what's playing",
        "tiles" to "Shortcuts",
        // 1.5-beta3 (step P): the new card (no em dash in new words)
        "fps" to "Frame rate: average, lowest, graph",
    )
    /** 1.5-beta3 (panel rework): internal, so the pages' migration parses `cards` as [load] does. */
    internal val DEFAULT = listOf("now" to true, "screens" to true, "levels" to true, "details" to false, "media" to false, "tiles" to true,
        "fps" to false)

    /** (id, shown) in order — Compose-observable. */
    val cards = mutableStateListOf<Pair<String, Boolean>>()
    /** 1.5-beta3 (step P): each card's size where the user picked one (absent = [CardSize.FULL], today's look). */
    val sizes = mutableStateMapOf<String, CardSize>()
    /** 1.5-beta3 (step P): the Details card's readouts, in order ([DetailsItems.DEFAULT] = today's six). */
    val details = mutableStateListOf<String>().apply { addAll(DetailsItems.DEFAULT) }
    /** 1.5-beta3 (step P): keep the last 10 minutes of the hardware readings while a game is in front (off by default). */
    var history by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_panel", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        cards.clear()
        cards.addAll(PanelCardRules.parseCards(p.getString("cards", null), NAMES.keys, DEFAULT))
        sizes.clear(); sizes.putAll(PanelCardRules.parseSizes(p.getString("card_sizes", null)))
        details.clear(); details.addAll(DetailsItems.parse(p.getString("details_items", null)))
        history = p.getBoolean("history", false)
        PanelFps.wanted = PanelCardRules.wantsFps(cards, details)
    }

    private fun save(ctx: Context) {
        prefs(ctx).edit().putString("cards", PanelCardRules.formatCards(cards)).apply()
        changed()
    }

    /** A card or a readout that shows the frame rate came or went: the service asks the helper again (step P). */
    private fun changed() {
        // 1.5-beta3 (panel rework, SPEC 1.9): the pages decide (a widget on any page, Details' readouts, the top row)
        if (PanelPages.ON && PanelPages.loaded) { PanelPages.fpsCheck(); return }
        val want = PanelCardRules.wantsFps(cards, details)
        if (want != PanelFps.wanted) { PanelFps.wanted = want; ForegroundAppService.panelFpsChanged() }
    }

    fun toggle(ctx: Context, id: String) {
        val i = cards.indexOfFirst { it.first == id }.takeIf { it >= 0 } ?: return
        cards[i] = id to !cards[i].second; save(ctx)
    }
    fun move(ctx: Context, id: String, by: Int) {
        val i = cards.indexOfFirst { it.first == id }.takeIf { it >= 0 } ?: return
        val j = (i + by).coerceIn(0, cards.lastIndex)
        if (i == j) return
        val c = cards.removeAt(i); cards.add(j, c); save(ctx)
    }
    fun reset(ctx: Context) { cards.clear(); cards.addAll(DEFAULT); save(ctx) }

    /** 1.5-beta3 (step P): the whole arrangement at once (the drag-and-drop editor), in the same `cards` format. */
    fun setAll(ctx: Context, list: List<Pair<String, Boolean>>) {
        if (list == cards.toList()) return
        cards.clear(); cards.addAll(list); save(ctx)
    }

    /** 1.5-beta3 (step P): the card's size ([CardSize.FULL] when none was picked or the card has none). */
    fun sizeOf(id: String): CardSize = if (PanelPages.ON && PanelPages.loaded) {
        // 1.5-beta3 (panel rework, SPEC 1.9): the widget's grid size in the old words; not on the panel = Full
        PanelPages.widgetSize(id)?.let { PanelMigration.cardSizeOf(id, it, PanelPages.detailsLook()) } ?: CardSize.FULL
    } else PanelCardRules.sizeOf(id, sizes)

    /** 1.5-beta3 (step P): the next size of a card that has sizes (Y or its Size button); null = it has none. */
    fun cycleSize(ctx: Context, id: String): CardSize? {
        val next = PanelCardRules.nextSize(id, sizeOf(id)) ?: return null
        if (next == CardSize.FULL) sizes.remove(id) else sizes[id] = next
        val s = PanelCardRules.formatSizes(sizes)
        prefs(ctx).edit().apply { if (s.isEmpty()) remove("card_sizes") else putString("card_sizes", s) }.apply()
        return next
    }

    /** 1.5-beta3 (step P): the Details card's readouts (today's six = the key removed). */
    fun setDetails(ctx: Context, items: List<String>) {
        val clean = DetailsItems.clean(items)
        details.clear(); details.addAll(clean)
        val s = DetailsItems.format(clean)
        prefs(ctx).edit().apply { if (s == null) remove("details_items") else putString("details_items", s) }.apply()
        changed()
    }

    fun setHistory(ctx: Context, on: Boolean) {
        history = on
        prefs(ctx).edit().putBoolean("history", on).apply()
        // 1.5-beta3 (panel rework): Temperatures on any page keeps the ring on too
        PanelHistory.apply(ctx.applicationContext,
            if (PanelPages.ON && PanelPages.loaded) PanelPagesRules.historyWanted(on, PanelPages.layout) else on)
    }

    /** The service reads the switch without the panel ever having opened (it starts the ring at boot). */
    fun historyOn(ctx: Context): Boolean = prefs(ctx).getBoolean("history", false)

    /** 1.5-beta3 (panel rework, SPEC 1.9): the ring is wanted: the switch, or Temperatures on any page (read from the prefs,
     *  no Compose: the service at boot). */
    fun historyWanted(ctx: Context): Boolean = historyOn(ctx) || (PanelPages.ON && PanelPagesCodec.parse(
        prefs(ctx).getString(PanelPages.KEY_PAGES, null), { it in WidgetCatalog.ALL }, { true })
        ?.let { PanelPagesRules.historyWanted(false, it) } == true)
}

/** 1.5-beta3 (step P): a card's size. Small = one line, Full = today's look, Large = big numbers (Details only). */
enum class CardSize(val key: String, val label: String) {
    SMALL("small", "Small"), FULL("full", "Full"), LARGE("large", "Large");
    companion object { fun of(key: String?): CardSize? = values().firstOrNull { it.key == key } }
}

/** 1.5-beta3 (step P): the pure rules of the panel's cards (PanelArrangeTest). */
object PanelCardRules {
    /** Which cards have sizes, and in which order Y walks them. */
    val SIZES: Map<String, List<CardSize>> = mapOf(
        "details" to listOf(CardSize.SMALL, CardSize.FULL, CardSize.LARGE),
        "fps" to listOf(CardSize.SMALL, CardSize.FULL),
        "media" to listOf(CardSize.SMALL, CardSize.FULL),
    )

    /** `cards` as beta2 reads it: `id:1,id:0,…`; unknown ids dropped, missing ones added hidden at the end; nothing or
     *  nothing valid = [default]. Unchanged from round 8 (only moved here, so a test reads it). */
    fun parseCards(s: String?, known: Collection<String>, default: List<Pair<String, Boolean>>): List<Pair<String, Boolean>> {
        val parsed = s?.split(',')?.mapNotNull { e ->
            val (id, on) = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            (id to (on == "1")).takeIf { id in known }
        }?.distinctBy { it.first } ?: default
        return parsed + default.filter { d -> parsed.none { it.first == d.first } }.map { it.first to false }
    }

    fun formatCards(list: List<Pair<String, Boolean>>): String = list.joinToString(",") { "${it.first}:${if (it.second) 1 else 0}" }

    /** `card_sizes` = `details:small,fps:full`: a card without sizes, a size it doesn't have, or a bad entry is dropped. */
    fun parseSizes(s: String?): Map<String, CardSize> = s?.split(',')?.mapNotNull { e ->
        val parts = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        val size = CardSize.of(parts[1]) ?: return@mapNotNull null
        (parts[0] to size).takeIf { SIZES[parts[0]]?.contains(size) == true }
    }?.toMap() ?: emptyMap()

    fun formatSizes(m: Map<String, CardSize>): String =
        m.entries.filter { SIZES[it.key]?.contains(it.value) == true }.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.key}" }

    fun sizeOf(id: String, m: Map<String, CardSize>): CardSize = m[id]?.takeIf { SIZES[id]?.contains(it) == true } ?: CardSize.FULL

    fun nextSize(id: String, now: CardSize): CardSize? {
        val all = SIZES[id] ?: return null
        return all[(all.indexOf(now).coerceAtLeast(0) + 1) % all.size]
    }

    /** A card or a readout that shows the frame rate is on: the Frame rate card shown, or Details shown with Frame rate. */
    fun wantsFps(cards: List<Pair<String, Boolean>>, details: List<String>): Boolean =
        cards.any { it.first == "fps" && it.second } || (cards.any { it.first == "details" && it.second } && "fps" in details)

    /** The editor's order: the shown cards (in their order), then the hidden ones (the tray, in their order). */
    fun normalize(list: List<Pair<String, Boolean>>): List<Pair<String, Boolean>> = list.filter { it.second } + list.filterNot { it.second }

    /** The controller's D-pad with a card picked up: one step up ([dir] < 0) or down, across the line between the panel and
     *  the tray (down from the last shown card hides it, at the tray's top; up from the tray's first shows it, at the end). */
    fun step(list: List<Pair<String, Boolean>>, id: String, dir: Int): List<Pair<String, Boolean>> {
        val n = normalize(list)
        val i = n.indexOfFirst { it.first == id }.takeIf { it >= 0 } ?: return n
        val shown = n.count { it.second }
        val c = n[i]
        return when {
            dir < 0 && c.second && i == 0 -> n
            dir > 0 && !c.second && i == n.lastIndex -> n
            dir > 0 && c.second && i == shown - 1 -> n.toMutableList().apply { this[i] = c.first to false }
            dir < 0 && !c.second && i == shown -> n.toMutableList().apply { this[i] = c.first to true }
            else -> n.toMutableList().apply { val j = if (dir < 0) i - 1 else i + 1; add(j, removeAt(i)) }
        }
    }

    /** A card dropped by touch: on the panel ([shown]) or in the tray, at [index] among the others there. */
    fun drop(list: List<Pair<String, Boolean>>, id: String, shown: Boolean, index: Int): List<Pair<String, Boolean>> {
        val n = normalize(list)
        if (n.none { it.first == id }) return n
        val rest = n.filter { it.first != id }
        val panel = rest.filter { it.second }.toMutableList()
        val tray = rest.filterNot { it.second }.toMutableList()
        if (shown) panel.add(index.coerceIn(0, panel.size), id to true) else tray.add(index.coerceIn(0, tray.size), id to false)
        return panel + tray
    }

    /** Where a finger at [y] drops: the line's y splits the panel from the tray; among the others, the first whose middle is
     *  below the finger. [mids] = the other cards' middles of that side, top to bottom. */
    fun dropIndex(y: Float, mids: List<Float>): Int = mids.indexOfFirst { y < it }.let { if (it < 0) mids.size else it }

    /** Where the finger at [y] drops [id] (touch): (on the panel?, index among the others there). Measured as the editor stood
     *  when the drag began ([tops] / [heights] by id, [lineY] = the line's top, [gap] between cards), with the dragged card
     *  taken out: the cards below it move up by its height, so the answer never flickers as the others make room. */
    fun target(y: Float, id: String, list: List<Pair<String, Boolean>>, tops: Map<String, Float>, heights: Map<String, Float>,
               lineY: Float, gap: Float): Pair<Boolean, Int> {
        val n = normalize(list)
        val top = tops[id] ?: return (n.firstOrNull { it.first == id }?.second ?: true) to 0
        val lift = (heights[id] ?: 0f) + gap
        fun adj(v: Float) = if (v > top) v - lift else v
        val line = adj(lineY)
        val shown = y < line
        val mids = n.filter { it.first != id && it.second == shown }.mapNotNull { c ->
            tops[c.first]?.let { adj(it) + (heights[c.first] ?: 0f) / 2f }
        }
        return shown to dropIndex(y, mids)
    }
}

/** 1.5-beta3 (step P): the Details card's readouts. Pure (DetailsCardTest). */
object DetailsItems {
    val NAMES = linkedMapOf(
        "cpu" to "CPU", "gpu" to "GPU", "fan" to "Fan", "battery" to "Battery", "power" to "Power", "ram" to "RAM",
        "usage" to "Usage", "time" to "Time left", "storage" to "Storage", "fps" to "Frame rate",
    )
    /** What each readout shows, for the picker (one line each, 20 words or fewer). */
    val LINES = mapOf(
        "cpu" to "Clock and temperature", "gpu" to "Clock and temperature", "fan" to "Its mode and how hard it runs",
        "battery" to "Temperature, and the time left or the charger", "power" to "What the Thor draws now",
        "ram" to "Memory used of all", "usage" to "CPU and GPU load", "time" to "Battery time left at this draw",
        "storage" to "Free space inside, and on the card", "fps" to "The app's frame rate, while the panel is open",
    )
    /** Today's six (absent `details_items`). */
    val DEFAULT = listOf("cpu", "gpu", "fan", "battery", "power", "ram")
    /** Large shows the first three, big. */
    const val LARGE_COUNT = 3

    /** Known ids only, once each; none left = [DEFAULT] (the card never shows nothing). */
    fun clean(items: List<String>): List<String> = items.filter { it in NAMES }.distinct().ifEmpty { DEFAULT }

    fun parse(s: String?): List<String> = if (s.isNullOrBlank()) DEFAULT else clean(s.split(','))

    /** The key's value; null = [DEFAULT] (the key is removed). */
    fun format(items: List<String>): String? = clean(items).takeIf { it != DEFAULT }?.joinToString(",")

    /** Turn one on (at the end) or off (never the last one). */
    fun toggle(items: List<String>, id: String): List<String> =
        if (id in items) (items - id).ifEmpty { items } else clean(items + id)

    fun move(items: List<String>, id: String, by: Int): List<String> {
        val i = items.indexOf(id).takeIf { it >= 0 } ?: return items
        val j = (i + by).coerceIn(0, items.lastIndex)
        return if (i == j) items else items.toMutableList().apply { add(j, removeAt(i)) }
    }

    /** Review fix (step P): [id] moved by [by] lands on the list's first or last place (its button there turns unfocusable:
     *  the picker first moves the controller to the other one, as round 8's CardRow does). */
    fun landsOnEnd(items: List<String>, id: String, by: Int): Boolean {
        val i = items.indexOf(id).takeIf { it >= 0 } ?: return false
        val j = (i + by).coerceIn(0, items.lastIndex)
        return j != i && (j == 0 || j == items.lastIndex)
    }
}

/** What's playing, from Android's media sessions (root `dumpsys`: no notification access needed). */
object MediaNow {
    data class Now(val app: String, val title: String, val artist: String?, val playing: Boolean)

    /** The active session: playing first, else the most recent paused one. Off the main thread. */
    fun read(): Now? = PServiceBridge.exec(DUMP)?.let { parse(it) }

    // pservice returns ONE line of output: the lines are joined on the device with a record
    // separator (0x1e), split here. Titles are media metadata — any app's text: a tab or newline in
    // one could forge a "package=" line (security review 2026-09-25). So: a separator titles don't
    // carry (any 0x1e inside a title is deleted first — pass-2 review), the exact shape of each
    // line (6-space indent), and a real package name.
    private const val DUMP = "dumpsys media_session | tr -d '\\036' | grep -E '^      (package=|state=PlaybackState|metadata:)' | tr '\\n' '\\036'"

    /** [read]'s parse of [DUMP]'s one line (pure: MediaNothingTest). */
    fun parse(out: String): Now? {
        var pkg: String? = null; var state = -1; var desc: String? = null
        val found = mutableListOf<Now>()
        fun flush() {
            val p = pkg; val d = desc
            if (p != null && d != null && d != "null" && (state == 2 || state == 3)) {
                val parts = d.split(", ")
                found += Now(p, parts[0], parts.getOrNull(1)?.takeIf { it.isNotBlank() && it != "null" }, state == 3)
            }
            pkg = null; state = -1; desc = null
        }
        val pkgLine = Regex("^ {6}package=([A-Za-z0-9_.]+)$")
        val stateLine = Regex("^ {6}state=PlaybackState \\{state=(\\d+),")
        val metaLine = Regex("^ {6}metadata: size=\\d+, description=(.*)$")
        for (l in out.split('\u001e')) {
            pkgLine.find(l)?.let { m -> flush(); pkg = m.groupValues[1].takeIf { Shell.isPkg(it) }; return@let }
                ?: stateLine.find(l)?.let { m -> state = m.groupValues[1].toIntOrNull() ?: -1 }
                ?: metaLine.find(l)?.let { m -> desc = m.groupValues[1] }
        }
        flush()
        return found.firstOrNull { it.playing } ?: found.firstOrNull()
    }

    /** Previous / play-pause / next to the active session. Android's media-key route went to the
     *  Bluetooth session on the Thor (Spotify didn't react — test 2026-09-25): root `cmd media_session
     *  dispatch` reaches the playing app; the plain media key only if the root bridge is missing. */
    fun key(ctx: Context, code: Int) = Thread { send(ctx, code) }.apply { isDaemon = true }.start()

    private fun send(ctx: Context, code: Int) {
        val verb = when (code) { KeyEvent.KEYCODE_MEDIA_NEXT -> "next"; KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"; else -> "play-pause" }
        if (PServiceBridge.exec("cmd media_session dispatch $verb") == null) {
            val am = ctx.getSystemService(AudioManager::class.java)
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    /** D-21: a combo's media action (Play / pause, Next, Previous): [key]'s press, then, when no player is there a moment
     *  later, [nothing] (the press reached nobody: the combo said nothing). Without the root bridge nothing can be read: no
     *  word. Any thread. */
    fun press(ctx: Context, code: Int, nothing: () -> Unit) = Thread {
        send(ctx, code)
        runCatching { Thread.sleep(SETTLE_MS) }
        if (nothingPlaying(PServiceBridge.exec(DUMP))) nothing()
    }.apply { isDaemon = true }.start()
    /** [raw]: [DUMP]'s line, null = not readable (no bridge): only a read with no player at all is "nothing playing".
     *  Review fix: read from the `package=` and `state=` lines alone (metadata ignored). A player that is starting or
     *  changing track reports buffering (6), connecting (8) or skipping (9, 10) at that moment: it is there. Only no
     *  session, or none in a state other than none (0), stopped (1) or error (7), is "nothing playing". [parse] stays
     *  the panel card's read. */
    fun nothingPlaying(raw: String?): Boolean {
        if (raw == null) return false
        var pkg: String? = null
        var live = false
        val pkgLine = Regex("^ {6}package=([A-Za-z0-9_.]+)$")
        val stateLine = Regex("^ {6}state=PlaybackState \\{state=(\\d+),")
        for (l in raw.split('\u001e')) {
            pkgLine.find(l)?.let { m -> pkg = m.groupValues[1].takeIf { Shell.isPkg(it) }; return@let }
                ?: stateLine.find(l)?.let { m ->
                    val st = m.groupValues[1].toIntOrNull() ?: -1
                    if (pkg != null && st >= 0 && st !in IDLE_STATES) live = true
                }
        }
        return !live
    }
    /** PlaybackState's none, stopped and error: no player to reach. */
    private val IDLE_STATES = setOf(0, 1, 7)
    private const val SETTLE_MS = 700L
    /** Its pill: something went wrong for the press, so it shows with confirmations off too. */
    const val NOTHING_PLAYING = "Nothing playing"
}

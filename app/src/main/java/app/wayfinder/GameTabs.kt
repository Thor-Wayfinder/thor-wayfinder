package app.wayfinder

/*
 * dev build 16 (WP6): Game controls' tabs — the rules, apart from the page (pure Kotlin: app/src/test loads it). One page
 * for every controller: which tabs in which order, which one shows, what each one's
 * status chip says and offers, when the shortcuts work, which controller an intent may name. What a controller plays is
 * never worked out here: it comes from WP4's resolver ([PadControls.tab], [PadRules]). The sentences are in [GameWords]
 * (Words.kt since dev build 17, WP9: every word in one file).
 */

/** One controller as the tab row needs it (the Thor: [key] null). [slot] = its hidraw number (ties in the player order);
 *  [docked]: it plays as the Thor's controller now. */
data class TabPad(val key: String?, val name: String, val kind: ControllerKind, val number: Int = 0, val slot: Int = -1,
                  val away: Boolean = false, val docked: Boolean = false)

/** What a chip pill does: "Make its own" / "Its own for <page> again" ([PadControls.makeOwn]), "Only for <game>" (the
 *  same, over its app's or every-game own), "Use the Thor's again" … ([PadControls.useBelow], D7: kept, switched off —
 *  build 18, GC1: an untouched copy the page made from the Thor's is deleted instead, [GameTabRules.useThorsAgain]). */
enum class ChipAction { MAKE_OWN, ONLY_FOR, USE_BELOW }
data class ChipPill(val action: ChipAction, val label: String)
/** A pad tab's status chip: its line and its pills. */
data class Chip(val text: String, val pills: List<ChipPill>)

/** 1.5-beta3 b3zb: the kinds of controls a controller can play on a page, as
 *  "Which controls ›" lists them: the Thor's, its own just for this page, its own for all of the app (a game's page only),
 *  its own for every game, its plain buttons. */
enum class WhichKind { THOR, OWN_HERE, OWN_APP, OWN_EVERY, PLAIN }
/** One choice of "Which controls ›": [now] what it plays here; [action] what picking it does here (the chip's pill, the
 *  very same writes), null = not from this page ([note] says where: its page sets it for every game); [note] a short line. */
data class WhichChoice(val kind: WhichKind, val label: String, val now: Boolean, val action: ChipAction?, val note: String?)

/** Build 18 (GC6, T18-01): Game controls for an app as the page tells it — on, off, or off until its first change (a game not
 *  set up yet in "Games you set up": that change sets it up and starts them). */
enum class LayerState { ON, PENDING, OFF }

object GameTabRules {
    /** b3zc (U11): the compact header's game name (the bottom screen) is lowered to fit its line down to this size (sp). */
    const val COMPACT_TITLE_MIN_SP = 16f
    /** The compact header keeps Game settings' words while the name fits at [COMPACT_TITLE_MIN_SP] ([minTitleDp], its ⌄ and
     *  paddings in) in the room left for it ([roomDp]); else the gear alone gives it that room (HeaderFit.SETTINGS_ICON). */
    fun compactTitleFits(roomDp: Float, minTitleDp: Float): Boolean = minTitleDp <= roomDp
    /** b3zc W01: the widest the header's title box is counted (dp, its paddings out). */
    const val TITLE_ROOM_MAX_DP = 300f
    /** b3zc W01: the room the header's fit counts for the title box: the name (+ its ⌄, [nameDp]) or the scope line under it
     *  ([scopeDp]), the wider, up to [TITLE_ROOM_MAX_DP], + its 24 dp of paddings. Counting the scope too makes the header
     *  drop the icon, then Back's words, before it cuts the scope line ("Only while SmartTube has the c…"). */
    fun titleRoomDp(nameDp: Float, scopeDp: Float): Float = minOf(maxOf(nameDp, scopeDp), TITLE_ROOM_MAX_DP) + 24f
    /** The size (sp) at which a name [needPx] wide at [sp] fits [roomPx]: [sp] when it fits, else smaller in steps of 0.5,
     *  never under [COMPACT_TITLE_MIN_SP] (below it the name ends in "…"). */
    fun compactTitleSp(sp: Float, needPx: Float, roomPx: Float): Float {
        if (needPx <= roomPx || needPx <= 0f || roomPx <= 0f) return sp
        return (kotlin.math.floor(sp * roomPx / needPx * 2f) / 2f).coerceIn(minOf(COMPACT_TITLE_MIN_SP, sp), sp)
    }
    /** The controllers by player number (none yet = last), then by slot, numerically (hidraw10 after hidraw9); two with
     *  one key (identical, no serial: ExtRules) are one tab — the first. The Thor's tab goes before them (the page). */
    fun <T> order(items: List<T>, number: (T) -> Int, slot: (T) -> Int, key: (T) -> String): List<T> =
        items.sortedWith(compareBy<T>({ number(it).takeIf { n -> n > 0 } ?: Int.MAX_VALUE }, { slot(it) })).distinctBy(key)

    /** L1 ([dir] −1) / R1 (+1): the next tab, round. [current] not listed: the first (R1) or the last (L1). */
    fun step(keys: List<String?>, current: String?, dir: Int): String? {
        if (keys.isEmpty()) return current
        val i = keys.indexOf(current)
        if (i < 0) return if (dir > 0) keys.first() else keys.last()
        return keys[Math.floorMod(i + dir, keys.size)]
    }

    /** The tab shown: [want] while it is listed, else the Thor's (null). [want] itself is kept by the page: the controller
     *  that opened it comes back to its tab when it reconnects in the session. */
    fun shown(keys: List<String?>, want: String?): String? = want?.takeIf { it in keys }

    /** D9 (+ WP6 S6 / S7): a shortcut works only where it means something — L1 / R1 (switch tabs) anywhere on the page
     *  (b3y T09, R2 F1: the header too, as the legend "L1 R1 controller" says; they act on no pill), X / Y (face buttons,
     *  reset) on the drawing only; never behind a popup or while a press is captured. False = the page's own handling (a
     *  header pill pressed: nothing done behind it). [onTabs] is kept for the callers. */
    /** 1.5-beta3 b3zb (2026-11-29): X and Y are no shortcuts here any more: Y is help
     *  everywhere (the focused control's sheet, ui/HelpMark.kt), X held resets ([GameKeys.onX], read before this), and a
     *  short X switches nothing (the face buttons are the header's pills). */
    @Suppress("UNUSED_PARAMETER")
    fun shortcut(b: ThorButton, onDrawing: Boolean, onTabs: Boolean, popup: Boolean, capturing: Boolean, tabs: Int): Boolean = when (b) {
        ThorButton.L1, ThorButton.R1 -> !popup && !capturing && tabs > 1
        else -> false
    }

    // ── 1.5-beta3 (2026-11-25, option C): Changes at the end of the controller tabs row ──

    /** Where the changes count opens Changes from: the end of the tabs row when there is one ([tabs] > 1, two controllers or
     *  more), else the bottom line as before (the Thor alone). Game settings keeps its own row either way. */
    fun changesInTabs(tabs: Int): Boolean = tabs > 1

    /** The count on the tabs row: "Changes · 3 ›" (the bottom line keeps "3 changes ›"); [short] (a narrow row, [tabsFit]):
     *  "3 ›", read out as [changesChipSays]. */
    fun changesChip(n: Int, short: Boolean = false): String = if (short) "$n  ›" else "Changes · $n  ›"

    /** What TalkBack reads for the short chip: "Changes, 3". */
    fun changesChipSays(n: Int): String = "Changes, $n"

    /** Review fix (2026-11-25): which stop of the tabs row has the focus, kept by what it is and not by its number (a
     *  controller that connects or leaves in front of it moves its number): a tab's key (the Thor's: null), [CHIP_STOP], or
     *  [NO_STOP]. Never a controller key (those are [ExtRules.KEY]). */
    const val CHIP_STOP = "\u0000changes"
    const val NO_STOP = "\u0000none"

    /** The index [rowStep] takes, worked out when the key is pressed: the chip is after the tabs ([keys].size); a tab that
     *  went, or no stop yet: -1 (so [rowStep] steps from the first tab). */
    fun stopIndex(stop: String?, keys: List<String?>): Int = when (stop) {
        CHIP_STOP -> keys.size
        NO_STOP -> -1
        else -> keys.indexOf(stop)
    }

    /** Review fix (2026-11-25): how the tabs row fits a narrow screen (the bottom one), measured like the header. */
    enum class TabsFit { FULL, NO_LABEL, SHORT_CHIP }

    /** The least a tab keeps: its icon, its mark and a few letters of its name. */
    const val TAB_MIN_DP = 110f

    /** Each of [tabs] keeps [minTab] dp at least: first "Controls for" goes ([label]), then the chip gets short ([chipFull]
     *  → [chipShort]; 0 = no chip, then never [TabsFit.SHORT_CHIP]). [hints]: both L1 / R1 hints; [gap] between items. */
    fun tabsFit(width: Float, tabs: Int, hints: Float, label: Float, chipFull: Float, chipShort: Float, gap: Float,
                minTab: Float = TAB_MIN_DP): TabsFit {
        val chip = chipFull > 0f
        fun left(withLabel: Boolean, chipW: Float): Float {
            val items = tabs + 2 + (if (withLabel) 1 else 0) + (if (chip) 1 else 0)
            return width - hints - (if (withLabel) label else 0f) - chipW - gap * (items - 1)
        }
        val need = minTab * tabs
        return when {
            left(true, chipFull) >= need -> TabsFit.FULL
            !chip || left(false, chipFull) >= need -> TabsFit.NO_LABEL
            else -> TabsFit.SHORT_CHIP
        }
    }

    /** Left / Right on the tabs row, by index (Compose's own search skipped tabs sideways, build 14): the tabs are 0 until
     *  [tabs], the Changes chip ([chip]: shown there) is [tabs]; nothing past the ends (null). [at] the focused one, an
     *  unknown one (-1, or a chip just gone) steps from the first tab. */
    fun rowStep(at: Int, dir: Int, tabs: Int, chip: Boolean): Int? {
        val n = tabs + if (chip) 1 else 0
        val from = if (at in 0 until n) at else 0
        return (from + dir).takeIf { it in 0 until n }
    }

    /** The intent's pad=<key> (any app can send an intent): a controller key as ExtPads makes them (critique M13). */
    fun padKeyOk(k: String?): Boolean = k != null && ExtRules.KEY.matches(k)

    /** D7: "Use the Thor's again" … is offered only for own controls at the page's own level (an app's or every game's
     *  are switched off from their own page — from a game, "Only for <game>" instead). */
    fun canUseBelow(src: PadSource, base: String) = src is PadSource.Own && src.level == PadRules.levelOf(base)

    /** Build 18 (GC1, decision H4): own controls [copy] still are the Thor's controls [thorsNow] — they differ at most in
     *  their face pick (and the mark of who made them). Compared as a pad profile is stored ([PadRules.forPad], its JSON). */
    fun untouched(copy: AppConfig, thorsNow: AppConfig): Boolean {
        fun bare(c: AppConfig) = AppConfig.fromJson(PadRules.forPad(c).copy(face = null, madeFrom = null).toJson())
        return bare(copy) == bare(thorsNow)
    }

    /** Build 18 (GC1, decision H4): "Use the Thor's again" on own entry [key] — a copy the page made from the Thor's by itself
     *  ([MadeFrom.THOR]) and [untouched] since is deleted, with no Bring back entry (true); any other is switched off and
     *  kept (D7, false). [thorsNow]: the Thor's controls there now ([PadControls.thorsCopy]). */
    fun useThorsAgain(s: PadStore, key: String, thorsNow: AppConfig): Boolean {
        val c = s.json(key)?.let { AppConfig.fromJson(it) } ?: return false
        if (c.madeFrom == MadeFrom.THOR && untouched(c, thorsNow)) { s.write(key, null, off = false); return true }
        PadRules.setEnabled(s, key, false)
        return false
    }

    /**
     * A pad tab's status chip — [t] is [PadControls.tab]'s answer, the engine's very one. [everyEditor]: the controller's
     * every-game editor (its page owns the mode: no pills); [madeFrom]: what an edit in this session made its own from;
     * [label]: the page (the game, the app, "every game"); [layerOff]: the input layer is off for the app (critique m3:
     * the Thor's controls don't reach it there).
     */
    fun chip(t: PadTab, everyEditor: Boolean, madeFrom: PadSource?, appLabel: String, label: String,
             away: Boolean = false, layerOff: Boolean = false): Chip {
        val src = t.source
        val pills = ArrayList<ChipPill>()
        val again = ChipPill(ChipAction.MAKE_OWN, GameWords.ownAgain(label))
        val text = when (src) {
            PadSource.Thor, PadSource.Plain -> {
                pills += if (t.switchedOff) again else ChipPill(ChipAction.MAKE_OWN, "Give it its own controls")
                (if (src == PadSource.Thor) GameWords.usesThors(appLabel, layerOff) else "Plain buttons") +
                    (if (t.switchedOff) " · its own for $label are kept (off)" else "")
            }
            is PadSource.Own -> {
                val atPage = src.level == PadRules.levelOf(t.base)
                if (atPage) t.below?.let { pills += ChipPill(ChipAction.USE_BELOW, GameWords.useBelow(it, appLabel)) }
                else pills += if (t.switchedOff) again else ChipPill(ChipAction.ONLY_FOR, "Just for $label")
                "Its own · " + GameWords.where(src.level, appLabel) +
                    (if (atPage) madeFrom?.let { " (copied from ${GameWords.from(it, appLabel)})" } ?: "" else "")
            }
        }
        // dev build 18f: by its switch (undocked), these apply when that's off. b3zb (gc_words 1.1): which "that", and the
        // player place (not its settings: those are kept anyway)
        val line = (if (!t.docked) "" else if (t.seated) "Plays as the Thor's controller now. These work when its switch is off · "
            else "Docked, it plays as the Thor's controller. These work when undocked · ") + text +
            (if (away) " · away (its player place is kept)" else "")
        return Chip(line, if (everyEditor) emptyList() else pills)
    }

    /** What [src] is as a "Which controls ›" kind on a page at [level]. */
    fun whichKind(src: PadSource, level: PadLevel): WhichKind = when (src) {
        PadSource.Thor -> WhichKind.THOR
        PadSource.Plain -> WhichKind.PLAIN
        is PadSource.Own -> when {
            src.level == level -> WhichKind.OWN_HERE
            src.level == PadLevel.APP -> WhichKind.OWN_APP
            else -> WhichKind.OWN_EVERY
        }
    }

    /**
     * 1.5-beta3 b3zb: one "Which controls ›" in place of the status chip's
     * pills, no function cut — the chip's one pill ([chip]: Give it its own controls, Just for, its own again, Use the
     * Thor's again …) is the choice it leads to, with the same action; what it plays now is marked; the others are set for
     * every game on the controller's page ([padPath]: that card's path), so they say so. Its own for all of the app shows
     * only on a game's page, and only where it plays it or a pick leads to it. The every-game editor has none (its page owns
     * the mode). [label]: the page (a game, an app, "every game").
     */
    fun whichControls(t: PadTab, everyEditor: Boolean, appLabel: String, label: String, padPath: String): List<WhichChoice> {
        if (everyEditor) return emptyList()
        val level = PadRules.levelOf(t.base)
        val now = whichKind(t.source, level)
        val pill = chip(t, false, null, appLabel, label).pills.firstOrNull()
        val target = when (pill?.action) {
            null -> null
            ChipAction.MAKE_OWN, ChipAction.ONLY_FOR -> WhichKind.OWN_HERE
            ChipAction.USE_BELOW -> t.below?.let { whichKind(it, level) }
        }
        val kinds = WhichKind.values().filter { k ->
            when (k) {
                WhichKind.OWN_APP -> level == PadLevel.GAME && (now == k || target == k)
                WhichKind.OWN_EVERY -> level != PadLevel.EVERY
                else -> true
            }
        }
        return kinds.map { k ->
            val act = pill?.action?.takeIf { target == k && now != k }
            val note = when {
                now == k -> null
                act == ChipAction.MAKE_OWN && t.switchedOff -> "Comes back as you left it"
                act == ChipAction.MAKE_OWN || act == ChipAction.ONLY_FOR -> "Starts as a copy of what it plays now"
                act != null -> null
                k == WhichKind.OWN_HERE || k == WhichKind.OWN_APP -> null
                else -> "For every game, on $padPath"
            }
            WhichChoice(k, whichLabel(k, appLabel, label), now == k, act, note)
        }
    }

    /** A "Which controls ›" choice's name. */
    fun whichLabel(k: WhichKind, appLabel: String, label: String): String = when (k) {
        WhichKind.THOR -> "The Thor's controls"
        WhichKind.OWN_HERE -> "Its own, just for $label"
        WhichKind.OWN_APP -> "Its own, for ${GameWords.where(PadLevel.APP, appLabel)}"
        WhichKind.OWN_EVERY -> "Its own, for every game"
        WhichKind.PLAIN -> "Plain buttons"
    }

    /** critique G1: a pad tab's face pick — Usual (its page's face: null) or an explicit one, stored even when it is the
     *  usual one (an explicit choice never falls back silently). PlayStation = the Xbox positions. */
    fun padFace(c: FaceChoice): FaceStyle? = when (c) {
        FaceChoice.NINTENDO -> FaceStyle.NINTENDO
        FaceChoice.XBOX, FaceChoice.PLAYSTATION -> FaceStyle.XBOX
        else -> null
    }
    /** The Thor's tab, as before: picking the one all apps use = following all apps (null). */
    fun thorFace(f: FaceStyle, usual: FaceStyle): FaceStyle? = f.takeIf { it.xboxPositions != usual.xboxPositions }

    /** Build 18 (GC8, gd-D03 / FTU-12): the face pills of every tab — Usual (this game without a face of its own: [usual]'s
     *  positions), then the one style whose positions differ ([kind]: a PlayStation controller's is named PlayStation). Two
     *  pills never give the same positions (a DualSense offered "PlayStation" beside its usual PlayStation). */
    fun faceOptions(usual: FaceStyle, kind: ControllerKind): List<FaceChoice> =
        listOf(FaceChoice.AUTO, if (usual.xboxPositions) FaceChoice.NINTENDO
            else if (kind == ControllerKind.PLAYSTATION) FaceChoice.PLAYSTATION else FaceChoice.XBOX)

    /** The usual face's name in a tab's names ([ps]: PlayStation's — the Xbox positions are called PlayStation). */
    fun faceUsualName(usual: FaceStyle, ps: Boolean): String =
        if (usual.xboxPositions) (if (ps) FaceStyle.PLAYSTATION.label else FaceStyle.XBOX.label) else FaceStyle.NINTENDO.label

    /** A face pill's words: "Usual (Nintendo)" ([compact], the bottom screen's header: "Usual" — no room), "Nintendo", "Xbox" /
     *  "PlayStation" ([ps] names; compact "PS"). */
    fun faceLabel(c: FaceChoice, usualName: String, ps: Boolean, compact: Boolean): String = when (c) {
        FaceChoice.AUTO -> Say.usual(if (compact) null else usualName)
        FaceChoice.NINTENDO -> FaceStyle.NINTENDO.label
        else -> if (ps) (if (compact) "PS" else FaceStyle.PLAYSTATION.label) else FaceStyle.XBOX.label
    }

    /** 1.5-beta3 b3zb (gc_words 1.1): the small caption over the face pills (the full header only). */
    const val FACE_CAPTION = "Face buttons"

    /** Every word a tab's face pills can show in [ps] names (both usuals): the header measures the widest, so the pills keep
     *  one width on every tab (gd-D05: L1 / R1 never reflow the header). */
    fun faceLabelsAll(ps: Boolean): List<String> = listOf(FaceStyle.NINTENDO, FaceStyle.XBOX).flatMap { u ->
        faceOptions(u, ControllerKind.THOR).map { faceLabel(it, faceUsualName(u, ps), ps, compact = false) }
    }

    /** Build 18 (GC6, T18-01): Game controls in an app — its own setting ([appLayer]: true on, false off) first, else the mode;
     *  "Games you set up" on an app not set up yet ([setUp]) is PENDING: its first change sets it up and turns them on (it
     *  said "Game controls are off", in red). The engine's own answer stays [PadLayerCtl.need]. */
    fun layer(mode: PadLayerCtl.Mode, appLayer: Boolean?, setUp: Boolean): LayerState = when {
        appLayer == false -> LayerState.OFF
        appLayer == true -> LayerState.ON
        mode == PadLayerCtl.Mode.NOWHERE -> LayerState.OFF
        mode == PadLayerCtl.Mode.EVERYWHERE -> LayerState.ON
        setUp -> LayerState.ON
        else -> LayerState.PENDING
    }

    /** Where Back goes, in words: [backTo] (a controller's every-game editor: "Back to DualSense"), the game, its app, Games
     *  (dev build 17, theme H: "Back to Games" — it said "Games", like a title). */
    fun backLabel(inGame: Boolean, gamey: Boolean, appLabel: String, backTo: String?): String =
        backTo ?: if (!inGame) "Back to Games" else if (gamey) "Back to game" else "Back to $appLabel"

    /** Device pass (P1-3): the header controls a popup opens from — the title (Which game?), Performance, Game settings, the
     *  changes count. A popup closed gives the focus back to its opener (GC2); a popup's row that leaves the page (Which
     *  game? › All apps) records its opener's [id] as the row the Hub comes back to ([app.wayfinder.ui.ReturnFocus]), the
     *  row itself being gone with the popup: back on the page, the opener has the focus. Ids, never words; never a "game:"
     *  row ([GamePageRules.ROW_PREFIX]): the page opens on Game controls. b18r3 (review): Performance › "Colours and
     *  brightness ›" too (Stick lights) — and [PERF] is the way back from a Stick lights no row opened ([Nav.rowTo]). */
    enum class Opener(val id: String) { TITLE("gc-open:title"), PERF("gc-open:perf"), MORE("gc-open:more"), CHANGES("gc-open:changes") }

    /** The opener [returnTo] (the row the page comes back to) names, null = none of them (a row, a page, nothing). */
    fun openerOf(returnTo: String?): Opener? = Opener.values().firstOrNull { it.id == returnTo }
}

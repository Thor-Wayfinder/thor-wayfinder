package app.wayfinder

/**
 * dev build 16 (theme F): one way to say a combo — built from the live binding, in the names of one controller ([PadLook]).
 * No text types "Home + X": it asks here (SourceRulesTest fails on a typed button letter).
 * dev build 17 (WP9): every word that depends on a controller, a combo or a place — a menu key ([Say.menu]), a button
 * ([Say.btn]), the held lists' title, the emergency off, an inherited value ([Say.usual]), a place ([Say.path]) — and
 * the glossary's names (one name per thing). SourceRulesTest keeps typed buttons, combos and paths and the glossary's
 * "Never" words out of the app's strings. The sentences of Game controls ([GameWords]) and of the controller pages
 * ([CtlWords]) are here too.
 */
object Say {
    /** [action]'s trigger where [pkg] has the controller (an app or a game's key: its own combos, else the usual ones);
     *  null = no combo, or its part is off ([Features.allows]). */
    fun trigger(action: ThorAction, pkg: String? = null): Trigger? =
        (if (pkg != null) ControlsStore.effectiveTriggerFor(GameProfiles.pkgOf(pkg), action) else ControlsStore.triggerFor(action))
            ?.takeIf { Features.allows(action) }

    /** "Home + X", "PS + △", "Xbox button + Y", "Capture + top button", "Select + Start (hold) + X" — in [look]'s names (the
     *  controller in hand unless said); null = no combo. */
    fun combo(action: ThorAction, look: PadLook = ButtonNames.handLook, pkg: String? = null): String? =
        trigger(action, pkg)?.let { of(it, look) }

    /** Pure (JVM test): a trigger in [look]'s names. */
    fun of(t: Trigger, look: PadLook): String = t.label(look)

    /** The connect pill (pure): "DualSense ready · player 2 · PS + △ Game controls" — no player yet / no combo: left out. */
    fun ready(name: String, player: Int, combo: String?): String =
        listOfNotNull("$name ready", "player $player".takeIf { player > 0 }, combo?.let { "$it Game controls" }).joinToString(" · ")
    /** dev build 18f: the connect pill of one that plays as the Thor's controller by its switch (pure): "DualSense ready ·
     *  plays as the Thor's controller · PS + △ Game controls" — [combo] in its names at the Thor's positions
     *  ([ButtonNames.lookOfSrc] 0: its presses come through the copy); none: left out. */
    fun readySeat(name: String, combo: String?): String =
        listOfNotNull("$name ready", "plays as the Thor's controller", combo?.let { "$it Game controls" }).joinToString(" · ")

    // ── dev build 17 (theme G, D4): a controller's Back and AYN button ──

    /** Where a controller's Back or AYN button is: a button of its own ([Own.name]: "touchpad click"), Home + Select /
     *  Home + Start standing in ([StandIn.t]), or none. */
    sealed class Spare {
        data class Own(val name: String) : Spare()
        data class StandIn(val t: Trigger) : Spare()
        object None : Spare()
    }
    /** "touchpad click", "Home + Select" in [look]'s names; null = none. */
    fun spare(s: Spare, look: PadLook): String? = when (s) {
        is Spare.Own -> s.name
        is Spare.StandIn -> of(s.t, look)
        Spare.None -> null
    }
    /** The controller page's row: "Back: touchpad click · AYN button: Mute" / "Back: Home + − · AYN button: Home + +" /
     *  "Back: none · AYN button: Capture + −" / "None yet — set them up". */
    fun spares(back: Spare, ayn: Spare, look: PadLook): String {
        val b = spare(back, look); val a = spare(ayn, look)
        if (b == null && a == null) return "None yet: set them up"
        return "Back: ${b ?: "none"} · AYN button: ${a ?: "none"}"
    }
    /** The hold-Home list's lines for the stand-ins, in [look]'s names: (its Select, "Back") and (its Start, [aynJob]: what
     *  its AYN button's tap does, as the list says actions). */
    internal fun standInLines(s: ExtRules.StandIns, look: PadLook, aynJob: String): List<Pair<String, String>> = listOfNotNull(
        (ThorButton.SELECT.spoken(look) to "Back").takeIf { s.back },
        (ThorButton.START.spoken(look) to aynJob).takeIf { s.ayn },
    )
    /** dev build 18f (review, pure): what pressing the touchpad does, for the touchpad card — "stays its Back" only when its
     *  Back IS the touchpad's press ([clickIsBack]: [ExtPadsCtl.backIsTouchClick]); else what its own setup gives it, never
     *  tied to its Back's name. [cap]: a sentence's start. */
    fun touchPress(clickIsBack: Boolean, cap: Boolean = false): String =
        (if (cap) "Pressing" else "pressing") + " the touchpad " + if (clickIsBack) "stays its Back" else "does what you set it to"
    /** dev build 18f (review, pure): the touchpad card's lines — (short, more). On: what a finger does; "more" the press
     *  ([touchPress]) and, when its Back is elsewhere, where ([back]: [spare]'s words, null = none). Off: no pointer, and the
     *  press. */
    fun touchpadLines(on: Boolean, clickIsBack: Boolean, back: String?): Pair<String, String?> =
        if (on) "On: a finger moves Android's pointer, a light tap clicks, two fingers scroll." to
            ("${touchPress(clickIsBack, cap = true)}." + if (clickIsBack) "" else " Its Back: ${back ?: "none"}.")
        else "Off: no pointer. ${touchPress(clickIsBack, cap = true)}." to null
    /** "PS + touchpad click": its Home and its own Back button ([back]: its name; null = "Back") — its controls-off hold. */
    fun homeAndBack(look: PadLook, back: String?): String =
        "${ThorButton.HOME.spoken(look)} + ${back ?: ThorButton.BACK.spoken(look)}"

    // ── dev build 17 (WP9): a menu key, a button, a held list, the emergency off, a usual value, a place ──

    /** The button doing menu job [job] (A confirm · B back · X · Y) on [look]'s controller — the controller in hand unless
     *  said: "✕" confirms on a DualSense, "A" on the Thor whatever its style (its positions are AYN's). */
    fun menu(job: ThorButton, look: PadLook = ButtonNames.handLook): String = Vocab.name(Vocab.menuPos(job, look), look)

    /** Position [b]'s name on [look]'s controller: "△", "Y", "top button", "Capture", "PS". */
    fun btn(b: ThorButton, look: PadLook = ButtonNames.handLook): String = Vocab.name(b, look)

    /** Review WP9-5: the Home that opens Wayfinder's combos, in [look]'s names, then [then] (" + a button") — but the
     *  Thor's Home "on the Thor" when the controller in hand gives its Home to the game ("Its Home is the Thor's" off:
     *  holding its own does nothing of Wayfinder's — as ControllerPage's Game controls line). */
    fun comboHome(ctx: android.content.Context, look: PadLook = ButtonNames.handLook, then: String = ""): String {
        @Suppress("UNUSED_VARIABLE") val v = ExtPadsCtl.version.intValue        // the switch changed: the words follow
        // b18n (N3-ui 3): the hand's controller while it is connected — away, the Thor is in hand (as ButtonNames.lookOfSrc)
        val key = ButtonNames.handSrc.takeIf { it > 0 }?.let { ExtPadsCtl.liveKeyOfSrc(it) }
        return if (key != null && !ExtPadsCtl.homeIsThors(ctx, key)) "${btn(ThorButton.HOME, ButtonNames.thorLook)}$then on the Thor"
            else "${btn(ThorButton.HOME, look)}$then"
    }

    // ── build 18 device pass (C): "hold" said once ──
    /** The mark of a name that only acts held: a Home-less controller's Home is "Select + Start (hold)" ([Vocab.name]) — a
     *  tap of its Select + Start is never Home. */
    const val HELD = " (hold)"
    /** [name] where the words around it already say it is held ("hold …", "Keep … held", "Home + Back for 5 seconds"):
     *  without its "(hold)" — "Select + Start", never "hold Select + Start (hold)". The one rule: every sentence that holds a
     *  button whose name can carry the mark asks here ([hold], [keepHeld], [emergencyCombo], [CtlWords]; ControllerRulesTest
     *  keeps the others out of the source). */
    fun heldName(name: String): String = name.removeSuffix(HELD)
    /** [name] only acts held ([HELD]): a Home-less controller's Select + Start. */
    fun heldOnly(name: String): Boolean = name.endsWith(HELD)
    /** "hold PS", "hold Select + Start" ([heldName]); [cap]: "Hold …" (a sentence's start). */
    fun hold(name: String, cap: Boolean = false): String = (if (cap) "Hold " else "hold ") + heldName(name)

    /** A held list's title: "Keep PS held and press:" — a Home-less controller's "Select + Start" without its "(hold)". */
    fun keepHeld(b: ThorButton, look: PadLook): String = "Keep ${heldName(b.spoken(look))} held and press:"

    /** Game controls' emergency off is the input layer's (wfpad: the Home and Back of the controller it reads — the Thor's,
     *  or a docked controller playing as it; critique F1 / K11): "Home + Back" in [look]'s names, [back] = that docked
     *  controller's own Back ("touchpad click"). A connected controller's own 5-second hold (theme G) is [GameWords.muted]'s,
     *  never this. */
    fun emergencyCombo(look: PadLook, back: String? = null): String =
        "${heldName(ThorButton.HOME.spoken(look))} + ${back ?: ThorButton.BACK.spoken(look)}"
    /** 1.5-beta3 step H0: a named constant, so the help text reads it (never typed): how long the emergency combo is held (PadLayer's own hold; the words below read it). */
    const val EMERGENCY_MS = 5_000L
    /** 1.5-beta3 step H0: a named constant, so the help text reads it (never typed) (N5): [ms] as a reader says it: "0.5 seconds", "1 second", "10 seconds" (one decimal at most);
     *  a whole number of minutes from 60 seconds on reads in minutes ([minutes]). */
    fun seconds(ms: Long): String {
        if (ms >= 60_000L && ms % 60_000L == 0L) return minutes(ms)
        val tenths = Math.round(ms / 100.0)
        val n = if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
        return if (n == "1") "1 second" else "$n seconds"
    }
    /** [ms] in minutes, one decimal at most: "1 minute", "30 minutes", "2.5 minutes" (N5). */
    fun minutes(ms: Long): String {
        val tenths = Math.round(ms / 6_000.0)
        val n = if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
        return if (n == "1") "1 minute" else "$n minutes"
    }
    /** 1.5-beta3 step H1: [ms] in hours, one decimal at most: "1 hour", "3 hours" (a help text's `{h:…}`). */
    fun hours(ms: Long): String {
        val tenths = Math.round(ms / 360_000.0)
        val n = if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
        return if (n == "1") "1 hour" else "$n hours"
    }
    /** "hold Home + Back for 5 seconds" ([emergencyCombo]). */
    fun emergencyOff(look: PadLook, back: String? = null): String = "hold ${emergencyCombo(look, back)} for ${seconds(EMERGENCY_MS)}"
    /** [emergencyCombo] now: the Thor's names, or the docked controller's (its own Back's name when it has one). dev build
     *  18f: one playing as the Thor's by its switch (merged: the Thor's own Home + Back still work) — [emergencySeat]. */
    fun emergencyCombo(ctx: android.content.Context): String {
        val docked = ExtPadsCtl.dockedPad()
        // b18n (N3-ui 3): its own Home + Back only while it is connected — away, the Thor's names (as [ButtonNames.lookOfSrc] 0)
        if (docked == null) ExtPadsCtl.seatPadHere()?.let { seat ->
            return emergencySeat(ButtonNames.thorLook, ButtonNames.lookOfSrc(0), (ExtPadsCtl.spares(ctx, seat).back as? Spare.Own)?.name)
        }
        return emergencyCombo(ButtonNames.lookOfSrc(0), docked?.let { (ExtPadsCtl.spares(ctx, it).back as? Spare.Own)?.name })
    }
    /** dev build 18f (pure): the emergency off while a controller plays as the Thor's by its switch — wfpad reads both, so
     *  the Thor's Home + Back ([thor]'s names) "on the Thor", or its own Home + its own Back ([seat]'s names, [back] its Back's
     *  name: "touchpad click"); without a Back of its own (Home + Select stands in: the input layer never sees a Back held
     *  there) the Thor's only. */
    fun emergencySeat(thor: PadLook, seat: PadLook, back: String?): String =
        "${emergencyCombo(thor)} on the Thor" + (back?.let { " or ${emergencyCombo(seat, it)}" } ?: "")
    /** Review WP9-4: docked with a controller that has no Back of its own (Home + Select stands in for it — in the app:
     *  the input layer never sees a Back held), no Home + Back exists there — what works: the Thor's own, once undocked
     *  (the input layer reads the Thor again). [thor]: the Thor's names. */
    fun emergencyOffUndocked(thor: PadLook): String = "unplug the TV or monitor, then hold ${emergencyCombo(thor)} on the Thor for ${seconds(EMERGENCY_MS)}"
    /** [emergencyOff] now (as [emergencyCombo]); docked with a controller without a Back: [emergencyOffUndocked]. */
    fun emergencyOff(ctx: android.content.Context): String {
        val docked = ExtPadsCtl.dockedPad()
        if (docked != null && ExtPadsCtl.spares(ctx, docked).back !is Spare.Own) return emergencyOffUndocked(ButtonNames.thorLook)
        return "hold ${emergencyCombo(ctx)} for ${seconds(EMERGENCY_MS)}"
    }

    /** An inherited value (glossary: "Usual (<value>)"): "Usual (Balanced)"; null = "Usual" alone — a row too narrow for
     *  the value (the line above it says it). */
    fun usual(value: String?): String = if (value.isNullOrBlank()) "Usual" else "Usual ($value)"

    /** A place in Wayfinder: "Controller › Where Game controls work" ([Nav.path]: the one registry, NavPaths.kt). */
    fun path(card: NavCard, name: String? = null, from: String? = null, inWayfinder: Boolean = false): String =
        Nav.path(card, name, from, inWayfinder)

    /** 1.4 (§10.3): a card's explanation → its first sentence (or what comes before " — "), and the rest (behind its "?").
     *  dev build 17 (WP9): moved here from Hub.kt's splitExplanation, unchanged (PageWordsTest measures the first part). */
    fun split(s: String): Pair<String, String?> {
        if (s.length <= 72) return s to null
        // (end of the short line, start of the rest) — the earliest one wins
        val cuts = mutableListOf<Pair<Int, Int>>()
        Regex("""(?<!e\.g|i\.e|etc)\.\s""").findAll(s).map { it.range.first }.firstOrNull { it in 18..110 }
            ?.let { cuts += (it + 1) to (it + 2) }
        Regex(" — ").findAll(s).map { it.range.first }.firstOrNull { it in 12..95 }?.let { cuts += it to (it + 3) }
        val p = s.lastIndexOf(" (")
        if (p in 25..100 && s.trimEnd('.').endsWith(")") && s.indexOf(')', p) == s.trimEnd('.').length - 1) cuts += p to (p + 2)
        val (end, rest) = cuts.minByOrNull { it.first } ?: return s to null
        val more = s.substring(rest).trim().let { if (s.getOrNull(rest - 1) == '(') it.trimEnd('.').removeSuffix(")") else it }
            .replaceFirstChar { it.uppercase() }
        if (more.isBlank()) return s to null
        var first = s.substring(0, end).trimEnd()
        var extra = more
        // a "(…)" aside in a still-long line joins the rest
        val a = first.indexOf(" ("); val b = first.indexOf(')', a + 2)
        if (first.length > 64 && a > 20 && b > a) {
            extra = first.substring(a + 2, b).replaceFirstChar { it.uppercase() } + ". " + extra
            first = (first.substring(0, a) + first.substring(b + 1)).trimEnd()
        }
        return first to extra
    }

    // ── build 18 (A7): a button inside a text, drawn as its badge ──

    /** A button token's marks: [key] builds them, ui.GlyphText draws the button they hold as its badge, [plain] turns them
     *  back into the button's name. Never typed in a text (SourceRulesTest): a token comes from here. */
    const val KEY_OPEN = '⟦'
    const val KEY_CLOSE = '⟧'
    private val KEY_TOKEN = Regex("${Regex.escape(KEY_OPEN.toString())}([A-Z0-9_]+)${Regex.escape(KEY_CLOSE.toString())}")

    /** Position [b] as a token in a text ("Hold ${Say.keyMenu(ThorButton.B, look)} to leave"): GlyphText draws its badge
     *  in the names of the page or window showing it (ui.LocalPadLook: the controller in hand, a controller's own page).
     *  [look] never changes the token — it is there so a call reads like [btn]; a menu job's position is [keyMenu]'s. */
    @Suppress("UNUSED_PARAMETER")
    fun key(b: ThorButton, look: PadLook? = null): String = "$KEY_OPEN${b.name}$KEY_CLOSE"

    /** The button doing menu job [job] (A confirm · B back · X · Y) on [look]'s controller, as a token ([menu] in words). */
    fun keyMenu(job: ThorButton, look: PadLook = ButtonNames.handLook): String = key(Vocab.menuPos(job, look), look)

    /** [s] cut into its words and its buttons, in order: (text, null) or (the token's name, its button). An unknown name
     *  stays words (its name, without the marks). */
    fun keyParts(s: String): List<Pair<String, ThorButton?>> {
        if (KEY_OPEN !in s) return listOf(s to null)
        val out = ArrayList<Pair<String, ThorButton?>>()
        var at = 0
        for (m in KEY_TOKEN.findAll(s)) {
            if (m.range.first > at) out += s.substring(at, m.range.first) to null
            val name = m.groupValues[1]
            out += name to ThorButton.values().firstOrNull { it.name == name }
            at = m.range.last + 1
        }
        if (at < s.length) out += s.substring(at) to null
        return out
    }

    /** [s] with each token as its button's name on [look] ("○" for the Back job on a DualSense, "B" on the Thor) — for
     *  what can't draw a badge: the overlays' View text ([Overlays] converts what it gets), descriptions, logs. */
    fun plain(s: String, look: PadLook): String =
        if (KEY_OPEN !in s) s else keyParts(s).joinToString("") { (t, b) -> if (b != null) Vocab.name(b, look) else t }

    // ── build 18 (B4, B5): how an action is done; where the controller goes ──

    /** Every way [action] is done now, in [look]'s names: its combo, the AYN button's tap or hold (while the AYN button is
     *  Wayfinder's), the 3-finger gesture for the bottom screen — "AYN hold · 3-finger tap"; null = nothing does it (D6:
     *  Search said "No combo yet" while AYN hold turned the bottom screen off). */
    fun howTo(action: ThorAction, look: PadLook = ButtonNames.handLook): String? = howToOf(
        ControlsStore.triggerFor(action), look,
        aynTap = AppSettings.aynButtonOurs && AppSettings.aynTap == action,
        aynHold = AppSettings.aynButtonOurs && AppSettings.aynHold == action,
        gesture = AppSettings.gestureBlankMode.takeIf { action == ThorAction.TOGGLE_SECOND_SCREEN },
        aynDouble = AppSettings.aynButtonOurs && AppSettings.aynDouble == action)   // 1.5-beta2 (Q8)

    /** Pure ([howTo], SearchIndexTest): [trigger] its combo, [aynTap] / [aynHold] the AYN button's, [gesture] the 3 fingers.
     *  1.5-beta2 (Q8, GitHub #51): [aynDouble] its double tap ("AYN double-tap"). */
    fun howToOf(trigger: Trigger?, look: PadLook, aynTap: Boolean = false, aynHold: Boolean = false, gesture: BlankGesture? = null,
                aynDouble: Boolean = false): String? =
        listOfNotNull(
            trigger?.let { of(it, look) },
            btn(ThorButton.AYN, look).takeIf { aynTap },
            "${btn(ThorButton.AYN, look)} hold".takeIf { aynHold },
            "${btn(ThorButton.AYN, look)} ${Press.DOUBLE_TAP.label}".takeIf { aynDouble },
            when (gesture) { BlankGesture.TAP -> "3-finger tap"; BlankGesture.SWIPE -> "3-finger swipe down"; else -> null },
        ).joinToString(" · ").ifEmpty { null }

    /** Where the controller goes, in the strip's and the combos sheet's words (D10: one wording): "follows touch", "follows
     *  touch until sent", "stays where you send it", "always on the top screen", "always on the bottom screen". */
    fun controllerMode(): String = controllerMode(AppSettings.focusLockEnabled, AppSettings.focusSticky, AppSettings.focusLockTop)

    /** Pure ([controllerMode]): "Stays where sent" works by locking the controller where it's sent — [sticky] first. */
    fun controllerMode(lock: Boolean, sticky: Boolean, top: Boolean): String = when {
        !lock -> if (sticky) "follows touch until sent" else "follows touch"
        sticky -> "stays where you send it"
        top -> "always on the top screen"
        else -> "always on the bottom screen"
    }

    // ── b18h (GitHub #49, #99): Pointer speed — one name and one scale for every pointer moved by an amount ──
    /** How far a pointer goes for a move, a number 1–10 (5 = the speed it always had): Keyboard & mouse's trackpad in Mouse
     *  and Touch (Keyboard's card [NavCards.KB_SPEED], the deck's stepper) and a stick set to Mouse in Game controls
     *  (glossary). Never "Usual" or "Default": it is not a value taken from a wider setting. */
    const val POINTER_SPEED = "Pointer speed"
    /** The Hub stepper's words beside the number: the scale's two ends. */
    const val POINTER_SCALE = "1 slowest · 10 fastest"
    /** The deck stepper's + and −, for a screen reader. */
    const val FASTER = "Faster"
    const val SLOWER = "Slower"

    // ── b18i (D3, GitHub #99; 2026-10-10): Keyboard's thin bar ──
    /** The thin keyboard window Wayfinder Keyboard keeps on the typing screen while its keys are on the other one — its
     *  switch's title (the requested "Keep a thin bar on the typing screen (some games need it)": the title keeps the 5-word rule,
     *  its line says the rest). */
    const val THIN_BAR = "Keep a thin bar"
    /** 1.5.1 (GitHub #169): Keyboard's switch for the half-screen keys with one screen or a TV. */
    const val COMPACT_KEYS = "Half-screen keys"
    /** Its switch's line, both states ([app.wayfinder.keyboard.KeyboardSettings.compactKeys]). */
    fun compactKeysLine(on: Boolean): String =
        if (on) "On: with one screen or a TV, the keys take half the screen you see, with your text above them"
        else "Off: the keyboard opens like a phone's, and the app moves up above it. A text box on a TV keeps its half-screen keys"
    /** Its switch's line, both states (the shown part ≤ 20 words, the rest behind "?" — KeyboardBarTest). Off = 1.3's: no
     *  keyboard window on the typing screen, so no AYN black keyboard bar, but some games (Eden's name boxes) submit at once. */
    fun thinBarLine(on: Boolean): String =
        if (on) "On: a thin bar stays on the typing screen (some games need it). It shows while the keys are on the other " +
            "screen; Android draws its black keyboard bar under it, and no app can hide that one."
        else "Off: no thin bar, so no black keyboard bar from Android either, but some games take the text at once. " +
            "Eden's name boxes, for one, send an empty name before you type."

    /** 1.5.1 (kb, GitHub #160): what the thin bar says ([app.wayfinder.keyboard.KeyboardSettings.barHints]): its choice's
     *  options and the line under them, each state. */
    val BAR_HINTS = listOf("Full", "Short", "Empty")
    fun barHintsLine(i: Int): String = when (i) {
        1 -> "Short: only where the keys are, on a lower bar"
        2 -> "Empty: the bar stays for the games that need it, with nothing on it"
        else -> "Full: where the keys are and what the buttons do"
    }
}

/** dev build 16 (WP6): the sentences of Game controls' tabs — one place (dev build 17, WP9: moved here from GameTabs.kt). A
 *  pad's tab never says "back edge", "moving the Thor" or "the Thor sends" (PadTabWordsTest). */
/** 1.5-beta3 b3zb: a controller's motion aim in the gyro's words (Speed,
 *  Invert), one list for its rows (Game controls and its page's card: PadMotionRows), its card's line and Game controls'
 *  subtitle; the pad:motion sheet says the same. Same stored flags (bits 0-1 invert, bit 2 turning aims up / down). */
object MotionWords {
    const val INVERT_LABEL = "Invert"
    val INVERT = listOf("Off", "Left / right", "Up / down", "Both")
    const val TURN_LABEL = "Turning it aims"
    val TURN = listOf("Left / right", "Up / down")
    const val SET_DOWN = "After you choose, set it down for a second so it finds its centre."
}

object GameWords {
    fun usesThors(appLabel: String, layerOff: Boolean) =
        "Uses the Thor's controls" + if (layerOff) ". Game controls are off in $appLabel: plain buttons now" else ""
    /** Build 18 (GC12, gd-D25): inside the chip's sentence the app's short name ([appShort]). */
    fun where(level: PadLevel, appLabel: String) = when (level) {
        PadLevel.GAME -> "this game"; PadLevel.APP -> "all of ${appShort(appLabel)}"; PadLevel.EVERY -> "every game"
    }
    /** What own controls were copied from (a copy of what it used). b3zb (gc_words 1.1): "controls", not "ones". */
    fun from(src: PadSource, appLabel: String) = when (src) {
        PadSource.Thor -> "the Thor's"; PadSource.Plain -> "plain buttons"
        is PadSource.Own -> if (src.level == PadLevel.EVERY) "its every-game controls" else "its $appLabel controls"
    }
    /** D7's pill: says what comes back ([PadTab.below]). */
    fun useBelow(below: PadSource, appLabel: String) = when (below) {
        PadSource.Thor -> "Use the Thor's again"; PadSource.Plain -> "Plain buttons again"
        is PadSource.Own -> if (below.level == PadLevel.EVERY) "Use its every-game controls" else "Use its $appLabel controls"
    }
    /** b3zb (gc_words 3b): the button that replaced the chip's pills, and its panel's title. */
    const val WHICH_CONTROLS = "Which controls"
    fun ownAgain(label: String) = "Its own for $label again"

    // ── pills (Overlays.pill) ──
    /** The first change on a tab without its own made them (D3). Build 18 (GC1, decision H4): made from the Thor's, the pill
     *  says how to undo it — the chip's [useBelow] pill. */
    fun madeByEdit(pad: String, label: String, from: PadSource, appLabel: String) =
        if (from == PadSource.Thor) "$pad: its own controls for $label now. To undo it: $WHICH_CONTROLS, then The Thor's controls"
        else "$pad: its own controls for $label now (copied from ${from(from, appLabel)})"
    /** Build 18 (GC1): "Use the Thor's again" deleted a copy made from the Thor's by itself ([face]: it had a face pick). */
    fun backToThors(pad: String, face: Boolean) =
        "$pad: back to the Thor's controls" + if (face) " (its face pick is gone)" else ""
    /** critique B5: that first change replaced its own ones kept switched off — kept, and where to bring them back. */
    fun replacedKeptOff(pad: String, label: String, from: PadSource, appLabel: String) =
        "$pad: new controls for $label (from ${from(from, appLabel)}). Your earlier ones are kept: " +
            Say.path(NavCards.GC_BRING_BACK, from = NavPages.GAME)
    fun madeOwn(pad: String, label: String, cameBack: Boolean) =
        if (cameBack) "$pad: its own controls for $label again, as you left them"
        else "$pad: its own controls for $label (a copy of what it used). The Thor's are unchanged"
    fun switchedOff(pad: String, label: String) = "$pad: its own controls for $label are kept, switched off"
    /** [undo]: where its Bring back is — Game controls' (the default), or "below" on the controller's own page. */
    fun removed(pad: String, label: String, undo: String = Say.path(NavCards.GC_BRING_BACK, from = NavPages.GAME)) =
        "$pad: its own controls for $label removed. $undo undoes it"
    fun broughtBack(pad: String, label: String) = "$pad: its earlier controls for $label are back"
    /** b18i (D1, option C): Game controls closed, and the game stopped drawing while the page was open and hasn't started
     *  again since — it paused itself (covered by the page, Eden and GameNative pause) and waits for you in its own menu. */
    const val PAUSED_ITSELF = "The game paused itself: resume it in the game"
    /** D-21: Home held in an app whose combos are off: the list's two lines, [home] / [back] in the hand's names. */
    fun combosOff(app: String, home: String, back: String) = listOf("Wayfinder's button combos are off in $app",
        "$home and $back work as usual here. To change it, open Wayfinder, then Games, then $app.")

    // ── the page ──
    fun dockedLine(pad: String) = "$pad plays as the Thor's controller while docked"
    /** dev build 18f: the Thor's tab — who plays as the Thor's controller now: docked ([dockedLine]) or by its switch. */
    fun seatLine(pad: String, docked: Boolean) = if (docked) dockedLine(pad) else "$pad plays as the Thor's controller"
    /** dev build 18f: the pill when another controller takes over as the Thor's controller (the first one went). */
    fun seatNow(pad: String) = "$pad now plays as the Thor's controller"
    /** dev build 18f: undocked, the docked controller still plays as the Thor's by its switch. */
    fun undockedSeat(pad: String) = "Undocked: $pad still plays as the Thor's controller, and the Thor's own buttons work too"
    /** b3zb (gc_words 1.7): plainer; the same on every tab (the parameters kept for the callers). */
    @Suppress("UNUSED_PARAMETER")
    fun nothingChanged(name: String, pad: Boolean) = "Nothing changed: every control works as usual."
    fun nothingOwn(what: String, src: PadSource) =
        "Nothing of its own to $what: " + if (src == PadSource.Plain) "it plays its plain buttons." else "it uses the Thor's controls."
    // ── dev build 17 (theme G) ──
    /** G7 (D10): a PlayStation / Xbox / other tab, the Thor's gyro on for that game — it stays the Thor's. */
    fun thorMotionStays(pad: String) = "Motion: the Thor's gyro stays on the Thor. $pad's own motion isn't read yet"
    /** G4: its Home + Back held 5 s ([combo]: "PS + touchpad click") — its own controls off until its page turns them on. */
    fun muted(pad: String, combo: String) =
        "$pad: Wayfinder's controls off ($combo held). It plays its own buttons. Its page turns them back on."

    /** A controller's motion aim in words (its tab's pill, its popup). */
    fun motion(g: ExtPadsCtl.Gyro) = when (g.stick) { 1 -> "left stick"; 2 -> "right stick"; else -> "off" } +
        if (g.stick != 0) " · ×${g.sens}" else ""

    /** The presets' button names on [look]'s controller (RetroArch's "Hold Create + R1" on a DualSense, "View + RB" on an
     *  Xbox pad). The emulator hotkeys and the web preset stay on the same POSITIONS whatever they are called. */
    class PresetWords(val face: String, val retroArch: String, val retroArchNote: String, val emuMenu: String, val web: String)
    fun presets(look: PadLook): PresetWords {
        fun n(b: ThorButton) = Vocab.name(b, look)
        val sel = n(ThorButton.SELECT)
        return PresetWords(
            face = if (look.names == FaceStyle.PLAYSTATION) "PlayStation face buttons (${n(ThorButton.B)} at the bottom)"
                else "Xbox face buttons (A at the bottom)",
            retroArch = "Hold $sel + ${n(ThorButton.R1)}: save · + ${n(ThorButton.L1)}: load · + ${n(ThorButton.R2)}: fast-forward · " +
                "+ ${n(ThorButton.START)}: menu",
            retroArchNote = "Turns on the Shift button ($sel) for this app. $sel alone still reaches RetroArch. Save and load use the " +
                "current state slot (F6 / F7 on Keyboard & mouse's Emulator pad change it).",
            emuMenu = "Hold $sel + ${n(ThorButton.START)}: the emulator's menu",
            web = "Left stick: mouse · right stick: scroll · ${n(ThorButton.A)}: click · ${n(ThorButton.X)}: right click · ${n(ThorButton.B)}: back",
        )
    }

    // ── build 18 (GC9, GC11, GC12) ──
    /** GC9 (gd-D06, ps-F5, FTU-03): whose controls a controller's tab plays, in a word — never ● ○ – (○ beside a PlayStation
     *  name read as "press Circle"). */
    fun tabMark(src: PadSource) = when (src) { is PadSource.Own -> "Own"; PadSource.Thor -> "Thor's"; PadSource.Plain -> "Plain" }
    /** GC12 (gd-D25): an app's name inside a sentence — one trailing " (…)" left out ("RetroArch (AArch64)" → "RetroArch");
     *  titles keep the whole name. */
    fun appShort(label: String): String {
        val t = label.trimEnd()
        if (!t.endsWith(")")) return label
        val open = t.lastIndexOf(" (")
        return if (open > 0) t.substring(0, open).trimEnd() else label
    }
    /** GC11 (gd-D02): the drawing's note when this game's face positions aren't the ones printed on the controller —
     *  "Xbox positions for this game: B confirms" ([look] with those positions: the drawing's names, the physical button). */
    fun facePositions(style: FaceStyle, look: PadLook) =
        "${style.label} positions for this game: ${Say.menu(ThorButton.A, look.copy(xbox = style.xboxPositions))} confirms"
}

/** dev build 17 (theme H): the controller pages' words (WP9: moved here from ControllerRules.kt). */
object CtlWords {
    val TITLES = mapOf(CtlSection.FACE to "Face buttons", CtlSection.TEST to "Sticks and deadzone",
        CtlSection.IN_GAMES to "In games", CtlSection.HOME to "Home and combos", CtlSection.MOTION to "Motion",
        CtlSection.SETUP to "When it's read wrong", CtlSection.ABOUT to "What games see",
        CtlSection.MORE to "More options")                                  // 1.5-beta3 (F3): the Thor's fold, no header

    private fun player(n: Int) = n.takeIf { it > 0 }?.let { "player $it" }

    /** b3y (T24): the Player order card's strip is what games see now (the rows below are the order you want): it says so,
     *  and a row's controller that is away but kept says that too. With a pad away the card read "Player 1 WFT DualSense"
     *  under a chip "P1 Odin Controller": two player 1s on one card. */
    const val GAMES_SEE_NOW = "Games see now:"
    fun keptMark(away: Boolean): String = if (away) " · away, kept" else ""
    /** b3y (T25): the TV switch's Off line (the order below may put a controller first). */
    const val TV_OFF = "Off: docked or not, the player order below stays."
    /** b3z (Y pass): the page of a controller that isn't connected (its own, or a link's to one never here): its title and
     *  why. It said "Controller gone" with "Not connected (…)" under it, gone for a controller that never came. */
    const val NOT_CONNECTED = "Controller not connected"
    const val NOT_CONNECTED_WHY = "Turned off, out of battery or out of range"

    /** dev build 18f2 (device test t2 BUG-1): what a player number becomes once the game a new order waits for closes —
     *  "after RetroArch closes: player 1" ([ControllerRules.PlayerNo.after]; [app] the game's name). Null: no change. */
    fun afterClose(app: String?, n: Int): String? = if (n > 0 && app != null) "after $app closes: player $n" else null
    /** The order card's row while a new order waits: what games see this moment — "now player 2" (null: the same). */
    fun nowPlayer(now: Int, row: Int): String? = if (now > 0 && now != row) "now player $now" else null
    /** b18n (N3-ui 3, b18w w1): an away controller's row on the Controller list — its kept place, "away · player 2 kept"
     *  ([now] from [ExtPadsCtl.playerNo], as its page says it), then [after] ([afterClose]); no place: as before. */
    fun awayRow(now: Int, after: String? = null, keep: KeepPlace = KeepPlace.MINUTES): String =
        if (now > 0) listOfNotNull("away · player $now kept", after).joinToString(" · ") else "away: ${keptFor(keep)}"

    // ── 1.5-beta3 b3zb (T16, 2026-11-29): Keep a player's place — every line that says how long follows the choice ──
    /** The card's choices, in [KeepPlace]'s order (the first reads [ExtPads.IDLE_MS]: never typed). */
    val KEEP_CHOICES: List<String> get() = listOf(Say.minutes(ExtPads.IDLE_MS), "Until the game closes", "Don't keep it")
    /** The card's line: what happens now. */
    fun keepLine(keep: KeepPlace): String = when (keep) {
        KeepPlace.MINUTES -> "A controller that goes off keeps its player place for ${Say.minutes(ExtPads.IDLE_MS)}."
        // b3zb review: and its bound (a game that looks alive for ever never keeps it for ever), never typed
        KeepPlace.GAME -> "A controller that goes off keeps its player place until the game it played closes, ${Say.hours(ExtPads.GAME_KEEP_MS)} at most."
        KeepPlace.NONE -> "A controller that goes off gives up its player place at once."
    }
    /** An away controller's place, as its row and its page say it ("its place is kept 30 minutes"). */
    fun keptFor(keep: KeepPlace): String = when (keep) {
        KeepPlace.MINUTES -> "its place is kept ${Say.minutes(ExtPads.IDLE_MS)}"
        KeepPlace.GAME -> "its place is kept until the game closes"
        KeepPlace.NONE -> "its place is not kept"
    }
    /** A controller's page, what games see: after "Emulators remember a controller by its id and place". */
    fun keepsBoth(keep: KeepPlace): String = when (keep) {
        KeepPlace.MINUTES -> "Wayfinder keeps both, also while it's off for a while (${Say.minutes(ExtPads.IDLE_MS)})."
        KeepPlace.GAME -> "Wayfinder keeps both, also while it's off, until the game closes."
        KeepPlace.NONE -> "Wayfinder keeps its id, but its place goes when it's off."
    }
    /** The player order card: what a controller that comes back gets (after "A controller you connect later goes last;"). */
    fun orderComesBack(keep: KeepPlace): String = when (keep) {
        KeepPlace.MINUTES -> "each keeps its place when it comes back within ${Say.minutes(ExtPads.IDLE_MS)}."
        KeepPlace.GAME -> "each keeps its place when it comes back before the game closes."
        KeepPlace.NONE -> "one that goes off gets a new place when it comes back."
    }
    /** Help's "An emulator lost a controller": after its first sentence. */
    fun keptFix(keep: KeepPlace): String = when (keep) {
        KeepPlace.MINUTES -> "Wayfinder keeps both: a controller off for less than ${Say.minutes(ExtPads.IDLE_MS)}, or reconnected, keeps its place."
        KeepPlace.GAME -> "Wayfinder keeps both: a controller that goes off keeps its place until the game closes."
        KeepPlace.NONE -> "Wayfinder keeps its id, but a controller that goes off loses its place: ${Say.path(NavCards.KEEP_PLACE)}."
    }

    /** dev build 18f: the "Its buttons in games" card's first words for one playing as the Thor's controller by its switch
     *  (its choice stays editable: it applies when the switch is off, as docked). */
    const val seatGames = "It plays as the Thor's controller now: the Thor's controls apply."
    /** The player order card with nothing to order (fewer than two rows). dev build 18f (review): [seated] — the one connected
     *  plays as the Thor's controller (it is the Thor's row), so another one is needed. */
    fun orderNone(seated: Boolean): String =
        if (seated) "Connect another controller to choose who is player 1." else "Connect a controller to choose who is player 1."
    /** b18m (2026-10-11): "New controllers play as Thor's" (Settings for every controller) — what it does now ([on]);
     *  after " — " its "?" ([Say.split]). Never "mapping" (the glossary's Never column): "setting up again", as the seat's. */
    fun seatNew(on: Boolean): String =
        if (on) "On: a controller you connect for the first time plays as the Thor's controller. Games keep seeing only " +
            "the Thor's, so nothing needs setting up again. One connected before keeps its own switch, on its page."
        else "Off: a new controller is its own player."
    /** 1.5-beta2 (GitHub #102): Help & status › Troubleshooting's "A game sees two controllers" answer. Some games list
     *  AYN's hidden controller beside Wayfinder's copy (they skip Android's enabled check) and keep a player by Android's
     *  id for it, so their player 1 can be the silent one; choosing the copy there fixes it (the reporter's swap did).
     *  (b2: words only then; impl102 below takes it out of Android's list.) [name]
     *  the name option's path (with it on, the copy is told apart). Its first sentence shows on the card. b2 (review): the
     *  name option's own cost, as its card says it (it is off by default for that), and that it turns off again; "Buttons
     *  act twice" is a question of its own again, its row opening Where Game controls work (Hub.kt).
     *  1.5-beta2 (GitHub #102, impl102): the input layer now takes AYN's pad out of Android's list while it runs (PadPark,
     *  fx/wfpark.h), so games see one Odin Controller; a game that saved AYN's as its player 1 may still show two (the
     *  layer could not set it aside) or none as player 1 (GameNative keeps a player's slot for a controller it knew):
     *  choosing the copy once fixes it for good. Repair (review): the card shows the first sentence only, so it is what to
     *  do (it said "games list only Wayfinder's copy" under "A game sees two controllers": it denied what the user sees, and
     *  the layer can't set AYN's pad aside every time: docked, refused); the fact comes second, with "usually". */
    fun twoListed(name: String): String =
        "If a game shows two controllers, or nothing as its player 1, choose Wayfinder's copy as its player 1 once. " +
            "While Game controls run, games usually list only Wayfinder's copy of the controller, not AYN's. To tell them apart, turn on $name: " +
            "the copy then shows as “Odin Controller (Wayfinder)”. While it is on, some emulators may ask you to set up " +
            "their buttons again. You can turn it off again after."

    // ── build 18 round 2 (C9): a connected controller's Home, said by what it does ──
    // [home] is Vocab.name(ThorButton.HOME, its look): its own name ("PS", "Xbox button", "Capture"), the plain "Home" (a
    // Switch Pro, a right Joy-Con, a Joy-Con pair, an unknown controller), or a Home-less one's "Select + Start (hold)".
    /** [home] without a Home-less controller's "(hold)": "Select + Start" ([Say.heldName], the one rule). */
    private fun bare(home: String) = Say.heldName(home)
    /** A Home-less controller's Select + Start held: it is never a tap (ButtonEngine's `synthHome`), so it never goes home
     *  on its own — it is held, for the combos. */
    private fun standIn(home: String) = Say.heldOnly(home)
    /** A Home named "Home" said "Home: Home" / "Home works as Home": it says what it does instead. */
    private fun plainHome(home: String) = bare(home) == ThorButton.HOME.printed

    /** Its Home switch's title, 5 words at most: "PS works as Home", "Select + Start works as Home"; a Home named Home —
     *  "Home works as the Thor's". */
    fun homeTitle(home: String): String = bare(home).let { if (plainHome(home)) "$it works as the Thor's" else "$it works as Home" }
    /** Its Home switch's line: on, what a press and a hold do ([combos]: " (PS + △: Game controls, …)" or ""); off, where
     *  it goes. */
    fun homeLine(home: String, on: Boolean, combos: String): String = when {
        !on -> "Off: ${bare(home)} goes to the game (emulators' menu)."
        standIn(home) -> "${Say.hold(home, cap = true)} for your combos$combos."
        else -> "${bare(home)} goes home; hold it for your combos$combos."
    }
    /** The status header's Home part: "PS: Home, hold for combos"; a Home named Home — "Home: goes home, hold for combos";
     *  a Home-less controller's — "hold Select + Start: your combos" (device pass C: it is only held, never Home on its own,
     *  and "hold" is said once — as the Thor's "hold Home: your combos"). */
    private fun homeStatus(home: String, ours: Boolean, tap: Boolean = false): String = when {
        !ours -> "${bare(home)} goes to the game"
        standIn(home) -> "${Say.hold(home)}: your combos"
        tap -> "$home: tap for the game, hold for combos"                          // b19 (H7): Game + combos
        plainHome(home) -> "$home: goes home, hold for combos"
        else -> "$home: Home, hold for combos"
    }

    // ── b19 (H7, ps-F9): a controller with a Home button of its own has three choices, not the switch ──
    /** Its choices, in [ExtRules.HomeRole]'s order: today's switch on, the new one, today's switch off. */
    val HOME_ROLES = listOf("Home", "Game + combos", "Game only")
    /** A line for each choice while the controller is on it (GlassSegmentedControl's hints). */
    val HOME_ROLE_HINTS = listOf("a tap goes home, hold it for your combos", "a tap goes to the game, hold it for your combos",
        "every press goes to the game, no combos on it")
    /** Its card's title, 5 words at most ("What PS does"): "What Capture does", "What Home does"; a name that ends in
     *  "button" takes "the" ("What the Xbox button does"). */
    fun roleTitle(home: String): String = bare(home).let { "What ${if (it.endsWith(" button")) "the $it" else it} does" }
    /** Its card's line, what a tap and a hold do now ([combos] as [homeLine]'s: " (PS + △: Game controls, …)" or ""). */
    internal fun roleLine(home: String, role: ExtRules.HomeRole, combos: String): String = when (role) {
        ExtRules.HomeRole.HOME -> homeLine(home, on = true, combos = combos)
        ExtRules.HomeRole.SPLIT -> "A tap goes to the game (emulators' menu); ${Say.hold(home)} for your combos$combos."
        ExtRules.HomeRole.GAME -> "${bare(home)} goes to the game (emulators' menu). Your combos stay on the Thor's Home."
    }
    /** Its card's "?": why the combos need one of the first two, and Android's own fallback (AOSP's Generic.kcm turns a
     *  MODE nobody reads into HOME). */
    const val ROLE_MORE = "Wayfinder's combos need Home or Game + combos; the Thor's own Home always works. If the game " +
        "doesn't use this button, Android takes a tap as Home."
    /** Game + combos while it plays as the Thor's controller (docked or by its switch): its Home is the Thor's Home then. */
    const val roleSeat = "It plays as the Thor's controller now: a tap goes home, as on the Thor."

    /** Theme H's status header: "player 2 · PS: Home, hold for combos · touchpad click: Back · PS + △: Game controls" —
     *  its Home, Back and Game controls in its own symbols; docked, as the Thor's controller. Build 18 (C9, VD-27 / ps-F8):
     *  what its buttons do, not whose they are ("Handled by Wayfinder", "PS: Wayfinder's Home" said nothing to do); the Thor
     *  alone has no player ([CtlStatus.player] 0: the page passes it so). */
    fun status(s: CtlStatus): String = when (s.state) {
        CtlState.THOR ->
            if (s.docked) "Docked: ${s.dockedName ?: "a controller"} plays as the Thor's controller. The Thor's buttons are off until you undock"
            // dev build 18f: a controller playing as it by its switch ([CtlStatus.seated], [CtlStatus.dockedName] which one)
            else listOfNotNull("The Thor's own controller", player(s.player), s.after?.takeIf { s.player > 0 },
                s.dockedName?.takeIf { s.seated }?.let { "$it plays as it too" },
                s.gameControls?.let { "$it: Game controls" }, "${Say.hold(s.home ?: "Home")}: your combos").joinToString(" · ")
        CtlState.STARTING -> "Starting…"
        CtlState.AWAY -> listOfNotNull("Away: " + keptFor(s.keep), player(s.player), s.after?.takeIf { s.player > 0 }).joinToString(" · ")
        CtlState.HANDLED -> listOfNotNull(
            // dev build 18f: by its switch — the copy's number (2 or later with "Connected controllers first"), not always 1
            if (s.docked) "docked: plays as the Thor's controller, player 1"
            else if (s.seated) "plays as the Thor's controller" + (player(s.player)?.let { ", $it" } ?: "")
            else player(s.player),
            // dev build 18f2: while a new order waits for a game, what that number becomes
            s.after?.takeIf { s.player > 0 && !s.docked },
            s.home?.let { homeStatus(it, s.homeOurs, s.homeTap) },
            s.back?.let { "$it: Back" },
            s.gameControls?.let { it + (if (s.gcOnThor) " on the Thor" else "") + ": Game controls" }).joinToString(" · ")
    }
}

/** b18p (GitHub #109): Stick lights' words when Wayfinder can't drive the rings (StickLightsTest) — moved here from
 *  LightsPage.kt. None found (no nodes), or found but this system doesn't let Wayfinder change them (the LED class, not
 *  writable by the app: [app.wayfinder.lights.StickLights.locked]). Glossary: "Stick lights Wayfinder can't drive". */
internal object LightsWords {
    const val NOT_FOUND_TITLE = "No stick lights found"
    const val NOT_FOUND = "Wayfinder can't find the stick lights' controls on this system, so its light effects are off. " +
        "Your system's own light settings aren't affected."
    const val NOT_FOUND_ROW = "Not found on this system"
    const val LOCKED_TITLE = "Can't change the stick lights"
    const val LOCKED = "Stick lights found, but this system doesn't let Wayfinder change them. " +
        "Your system's own light settings aren't affected."
    const val LOCKED_ROW = "This system doesn't let Wayfinder change them"
}

/** 1.5-beta4 item 14 (GitHub D#154): the Stick lights page's low battery card (the global page only). */
internal object LowBatteryWords {
    const val HEADER = "Alerts"
    /** The card's line: on, with the level ([pct], the setting); off. */
    fun line(on: Boolean, pct: Int): String =
        if (on) "At $pct % or less, the rings blink red until you plug in." else "Off: the rings stay as you set them."
    /** The level row's name. */
    const val LEVEL = "At or below"
    /** One level as its choice reads ("15 %"). */
    fun choice(pct: Int): String = "$pct %"
}

/** 1.5-beta4 item 16 (GitHub D#113, H17): Headphones & Bluetooth EQ's import, from Android's file picker only ([EqImport]). */
internal object EqImportWords {
    const val BUTTON = "Import…"
    /** The line under the curve while an imported EQ plays ([name]: its file's, when the picker gave one). */
    fun from(name: String?): String = if (name != null) "Imported from $name." else "Imported from a file."
    /** fix round b4f (device pass B): [from] with the level the curve plays at ([level]: [levelOf]), apart from the curve,
     *  which shows the file's own values. */
    fun from(name: String?, level: String): String =
        if (name != null) "Imported from $name. Preamp $level." else "Imported from a file. Preamp $level."
    /** A preamp as shown: one decimal, never "-0". The unit stays out of the texts above (the template skips "dB"). */
    fun levelOf(db: Float): String = String.format(java.util.Locale.ROOT, "%.1f", if (kotlin.math.abs(db) < 0.05f) 0f else db) + " dB"
    /** Said once, right after an import: a JamesDSP preset's other modules that were on. */
    fun notCarried(names: List<String>): String = "Not carried: ${names.joinToString(", ")}."
    /** 1.5-beta4 (review): in [notCarried], an Equalizer APO config's lines for other channels or devices. */
    const val OTHER_SCOPES = "EQ for other channels or devices"
    /** Said once, right after an import: points still past the editor's range (±12 dB) once the curve was moved to fit. The
     *  range isn't typed here: the template leaves out any text with "dB" in it (PotExtractor reads it as code). */
    const val LIMITED = "Some points were out of range and were limited."
    /** fix round b4i: [LIMITED] when points were cut: past the file cap (a -32 dB point, [limitedInFile]) or
     *  past the editor's range once moved to fit ([limitedByFit]); null when none were. */
    fun limited(limitedInFile: Int, limitedByFit: Int): String? = if (limitedInFile > 0 || limitedByFit > 0) LIMITED else null
    fun module(m: EqImport.Module): String = when (m) {
        EqImport.Module.BASS -> "bass boost"
        EqImport.Module.CONVOLVER -> "convolver"
        EqImport.Module.STEREO_WIDE -> "stereo widening"
        EqImport.Module.REVERB -> "reverb"
        EqImport.Module.COMPANDER -> "compander"
        EqImport.Module.LIVEPROG -> "LiveProg"
        EqImport.Module.CROSSFEED -> "crossfeed"
        EqImport.Module.TUBE -> "tube"
        EqImport.Module.DDC -> "DDC"
        EqImport.Module.OUTPUT_GAIN -> "output gain"
    }
    /** Why a file wasn't imported ([preset]: it was a JamesDSP preset). Nothing changed. */
    fun problem(p: EqImport.Problem, preset: Boolean): String = when (p) {
        EqImport.Problem.TOO_BIG -> "This file is too big, or it can't be read."
        EqImport.Problem.NO_EQ -> if (preset) "This JamesDSP preset has no EQ turned on." else "This file has no EQ Wayfinder can read."
        EqImport.Problem.TOO_MANY -> "This EQ has more points than Wayfinder takes."
        EqImport.Problem.DAMAGED -> "This preset file is damaged or cut short."
        // fix round b4i: a gzip file (JamesDSP's full backup is one)
        EqImport.Problem.BACKUP -> "This is a backup, not a preset. In JamesDSP, save a preset and pick that file."
    }
}

/** b19 (H1a): Keyboard & mouse with the controller ([app.wayfinder.deck.DeckHold]) — its words, the buttons in the names of
 *  the controller it holds (the Thor's, or one playing as it: [ButtonNames.lookOfSrc] 0). */
internal object DeckWords {
    /** The footer's chip that gives it the controller. */
    const val USE = "Use the controller here"
    /** The header while it holds the controller: "B back to the game · Home + Y closes" ([back]: the button doing Back's job,
     *  [combo]: Keyboard & mouse's combo, null = none). */
    fun heldHeader(back: String, combo: String?): String = "$back back to the game" + (combo?.let { " · $it closes" } ?: "")
    /** The pill as it takes the controller ([back] as in [heldHeader]). */
    fun took(back: String): String = "Keyboard & mouse has the controller. $back gives it back"
    /** The pill when the controller went back by itself (Game controls stopped or started again). */
    const val BACK_WITH_GAME = "The controller is back with the game"
    /** Why it can't take the controller: [appName] the app its keys go to, [name] the controller that asked. */
    fun cant(why: app.wayfinder.deck.DeckHoldRules.CantHold, appName: String?, name: String?): String = when (why) {
        app.wayfinder.deck.DeckHoldRules.CantHold.GUIDE -> "The guide is touch-only"
        app.wayfinder.deck.DeckHoldRules.CantHold.OWN_PLAYER ->
            "${name ?: "That controller"} stays with the game. The Thor's controller drives Keyboard & mouse"
        app.wayfinder.deck.DeckHoldRules.CantHold.WAYFINDER -> "Wayfinder already works with the controller"
        // b2 (review): no app name (a launcher there: "Sending to: the other screen") says the same place as the footer
        app.wayfinder.deck.DeckHoldRules.CantHold.LAYER_OFF -> "Game controls are off ${appName?.let { "in $it" } ?: "on the other screen"}, so Keyboard & mouse stays touch-only"
    }
}

/** 1.5-beta2 (GitHub #134): Appearance's Button colours — its choices, in [app.wayfinder.ui.ButtonColours]' order, and the
 *  card's line for each (what it does now). */
internal object ButtonColourWords {
    /** The choices in mode order (the index IS the mode id: 1.5-beta3 adds Thor rainbow 4th, [app.wayfinder.ui.ButtonColours.THOR]). */
    val CHOICES = listOf("Coloured", "One colour", "Your own", "Thor rainbow")
    /** The card's line while [mode] is chosen (the first sentence shown, the rest behind "?"). */
    fun line(mode: Int): String = when (mode) {
        app.wayfinder.ui.ButtonColours.ONE -> "Face buttons in the text colour, like the other buttons."
        // 1.5-beta4 (item 15, H15): and one colour for each group of the other buttons
        app.wayfinder.ui.ButtonColours.OWN -> "Pick a colour for each face button, and for each group of the others. " +
            "A face colour goes with its letter or mark, wherever the button names put it. " +
            "The other buttons go by place, on every controller."
        app.wayfinder.ui.ButtonColours.THOR -> "Face buttons in the Thor's own colours: A red, B yellow, X blue, Y green, as printed."
        else -> "Face buttons in colour, as on an Xbox or PlayStation controller."
    }
    const val RESET = "Reset button colours"
    /** 1.5-beta4 (item 15, H15): one Reset for all eight (the face buttons' and the groups'). */
    const val RESET_CONFIRM = "Press again to reset every button's colour"
    /** 1.5-beta4 (item 15, H15): Your own's two-way switch, four pickers at a time. */
    val TABS = listOf("Face buttons", "Other buttons")
    /** 1.5-beta4 (item 15): the groups' names, in [Vocab.GROUP_ORDER]'s order. */
    val GROUPS = listOf("Shoulders", "Sticks", "D-pad", "Middle buttons")
}

/** b3y (T27, pure: B3yPassTest): the Guide's words that depend on the Thor's state. */
object GuideWords {
    const val AIRPLANE = "Airplane mode is on: turn it off to load the guide."
    /** Airplane mode is on (Settings.Global; false when it can't be read). */
    fun airplaneOn(ctx: android.content.Context): Boolean =
        runCatching { android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }.getOrDefault(false)
    /** Why the guide page couldn't load: airplane mode when it is on (it asked to check the Wi-Fi), else the network.
     *  [offline]: the Guide's own line about pinned pages (the deck's tab has none). */
    fun couldNotLoad(airplane: Boolean, offline: Boolean): String = if (airplane) AIRPLANE else
        "Check the Thor's Wi-Fi: some networks need you to sign in on a login page first." +
            if (offline) " A pinned page opens offline once it has loaded here." else ""
    /** The notes' placeholder: a detected game's ([game]), else the app's (RetroArch's menu with no game loaded). */
    fun notesPlaceholder(game: Boolean, a: String): String =
        if (game) "Notes for this game: quests, codes, where you left off… ($a to write)" else "Notes for this app: codes, tips, where you left off… ($a to write)"
}


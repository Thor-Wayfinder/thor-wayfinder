package app.wayfinder

/**
 * 1.5-beta3 D-10 (recorded on the Thor 2026-11-25): a combo whose
 * first button is a game button, L1 + R2 or R3 + a flick. The key filter hides the combo's second button (its key), never an
 * analog pull or a stick. Before, AnalogShield's 1 px focus window took the joystick's motion while L1 was held: the game lost
 * its window focus for as long as L1 was held (RetroArch paused, every other press went to that window). Now:
 *
 *  - never the shield for a game button ([ChordRules.shields]);
 *  - with Game controls on, the input layer holds back only what those combos take second and the key filter can't hide (L2 /
 *    R2, key and pull; a flicked stick), while the modifier is held: fx/wfmap.h wf_chord_follow, told by the "cm" tokens of the
 *    profile ([tokens], sent with it by the service's tick: a change of combos, of the app in front or of its own combos goes
 *    out within the tick). They come back as "J" lines, so the combo still fires (ButtonEngine.onGated, the gated flicks);
 *    the modifier and every other control keep reaching the game. A connected controller's reader runs the same engine and
 *    gets the same tokens ([withGameCombos], ExtPads.tellProfile);
 *  - with Game controls off, the pull or the stick reaches the game; the combo editor says so ([note]).
 *
 * Pure (ChordHoldTest).
 */
internal object ChordHoldRules {
    /** fx/wfmap.h WF_CH_*: what a modifier holds back. */
    const val L2 = 1
    const val R2 = 2
    const val LS = 4
    const val RS = 8
    /** The profile token's name: `cm<code>=<units>` (fx/wfmap.h wf_parse). */
    const val TOKEN = "cm"

    /** What [b] as a combo's second button needs held back: L2 / R2, a flick's stick; 0 = nothing (the key filter hides it, or
     *  it is the D-pad: the D-pad press still reaches the game, as the editor says). */
    fun unit(b: ThorButton): Int = when {
        b == ThorButton.L2 -> L2
        b == ThorButton.R2 -> R2
        b.name.startsWith("LS_") -> LS
        b.name.startsWith("RS_") -> RS
        else -> 0
    }

    /** A modifier the layer holds back for: a game button or a D-pad direction (what the copy shows). Not Home / Back (their
     *  gate holds everything), not the AYN button (no pad key: its own hold, F5's [AynGate]). */
    fun holdsFor(m: ThorButton?): Boolean = m != null && !m.isSystem && m != ThorButton.AYN && PadRemap.outCode(m) != null

    /** The table from the combos in force ([bindings], ControlsStore.effective for the app in front): each modifier's engine
     *  code (fx/wfmap.h printed codes, PadRemap.outCode) → its units. Sorted by code. */
    fun table(bindings: List<Binding>): Map<Int, Int> {
        val t = java.util.TreeMap<Int, Int>()
        for (b in bindings) {
            val m = b.trigger.modifier ?: continue
            val u = unit(b.trigger.button)
            if (u == 0 || !holdsFor(m)) continue
            val code = PadRemap.outCode(m) ?: continue
            t[code] = (t[code] ?: 0) or u
        }
        return t
    }

    /** The table as profile tokens ("cm0x136=2 cm0x13e=8"); "" = none. */
    fun tokens(bindings: List<Binding>): String = table(bindings).entries.joinToString(" ") { (c, u) -> "${TOKEN}0x${c.toString(16)}=$u" }

    /** A controller's spec ([spec], ExtPads.tellProfile: its own controls, plain buttons or the game's) with the game's combo
     *  tokens ([game]: the Thor's profile, where the service put them), unless it says some itself: combos are Wayfinder's,
     *  the same on every controller, like "bg=1" ([FaceRules.withGameBack]). */
    fun withGameCombos(spec: String, game: String): String {
        val own = spec.split(' ').filter { it.isNotEmpty() }
        if (own.any { it.startsWith(TOKEN) }) return spec
        val cms = game.split(' ').filter { it.startsWith(TOKEN) }
        return if (cms.isEmpty()) spec else (own + cms).joinToString(" ")
    }

    /** A press of [b] withheld from the game ("J" line) while a modifier in [held] holds it back: the combos' hold explains
     *  it, not a Home / Back down at the reader (build 18's #81 rule, [ChordRules.withheldForHome]). */
    fun heldBack(b: ThorButton, held: Collection<ThorButton>, bindings: List<Binding>): Boolean =
        unit(b) != 0 && held.any { m -> holdsFor(m) && bindings.any { it.trigger.modifier == m && it.trigger.button == b } }

    /**
     * 1.5-beta3 D-10 review: does a key [b] (L2 / R2) the copy shows while [m] is held belong to the game? With the Thor's
     * profile [spec] holding [b] back under [m] (its "cm" token), a press of it the input layer held back never reaches the
     * copy (it comes as a "J" line, [ButtonEngine.onGated]); one that does is a trigger in use as [m] went down, which the
     * layer leaves to the game (fx/wfmap.h wf_chord_follow). Firing the combo from it swallowed the game's click (R2 held as
     * throttle, then L1, then the click). False when the copy's [b] could come from anything the layer doesn't hold: no
     * physical trigger sent as [b], another button sent to [b], or the D-pad swapped with the left stick (`dl=1`) for a
     * D-pad modifier. Pure.
     */
    fun gameKeeps(spec: String, m: ThorButton, b: ThorButton): Boolean {
        val u = unit(b)
        if (u != L2 && u != R2 || !holdsFor(m)) return false
        val mc = PadRemap.outCode(m) ?: return false
        val bc = PadRemap.outCode(b) ?: return false
        val toks = spec.split(' ').filter { it.isNotEmpty() }
        fun num(v: String): Int? = runCatching { Integer.decode(v) }.getOrNull()
        val held = toks.firstOrNull { it.startsWith(TOKEN) && it.substringBefore('=').removePrefix(TOKEN).let(::num) == mc }
            ?.substringAfter('=')?.let(::num) ?: 0
        if ((held and u) == 0) return false
        if (mc in DPAD_CODES && toks.any { it == "dl=1" }) return false
        val jobs = HashMap<Int, Int>()
        for (t in toks) if (t.startsWith("k")) {
            val src = num(t.substringBefore('=').removePrefix("k")) ?: continue
            jobs[src] = num(t.substringAfter('=')) ?: continue
        }
        fun job(src: Int) = jobs[src]?.takeIf { it != 0 } ?: src
        if (jobs.any { (src, d) -> src != BTN_L2 && src != BTN_R2 && d == bc }) return false
        return job(BTN_L2) == bc || job(BTN_R2) == bc
    }
    private const val BTN_L2 = 0x138
    private const val BTN_R2 = 0x139
    private val DPAD_CODES = 0x220..0x223

    /** The combo editor's note for "[mod] + [b]" ([mod] a game button or a D-pad direction, [btn] [b]'s name): the modifier
     *  reaches the game, the second button doesn't; a pull or a stick only while Game controls hold it back (a flick: its
     *  whole stick, while [mod] is held). */
    fun note(mod: String, b: ThorButton, btn: String): String {
        val first = "$mod still reaches the game; $btn is hidden from it."
        return when (unit(b)) {
            L2, R2 -> "$first With Game controls off, $btn's pull still reaches the game."
            // 1.5-beta3 D-10 review: the whole stick is held back while the modifier is held (every way, small pushes too)
            LS -> "$mod still reaches the game; the left stick is hidden from it while $mod is held. With Game controls off, the stick still moves the game."
            RS -> "$mod still reaches the game; the right stick is hidden from it while $mod is held. With Game controls off, the stick still moves the game."
            else -> first
        }
    }
}

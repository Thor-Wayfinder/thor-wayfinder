package app.wayfinder.ui

/**
 * dev build 17 (WP8): the theme tokens' values as ARGB, per theme — [glassColorsFor] turns them into Colors, the JVM tests
 * read them here (no Compose class on the test classpath). ARGB as Long: 0xFFFF453A doesn't fit an Int literal; an Int
 * colour (AppSettings) is `toLong() and 0xFFFFFFFFL`.
 */
internal object TokenArgb {
    /** Red for what deletes: #FF453A reads on dark glass (5.9 : 1 on #06070F), #D64545 on light (4.0 : 1 on #F3F4FA). */
    fun danger(dark: Boolean): Long = if (dark) 0xFFFF453A else 0xFFD64545

    /** The amber of warnings (dots, tints, the notice's icon) — the one already used on dark glass. */
    const val WARN = 0xFFE0A63A

    /** dev build 17 (WP8, the lead's open point): warning TEXT and marks — on light glass the amber read at 2 : 1; a darker
     *  amber there (5.2 : 1 on #F3F4FA). Tints keep [WARN]. */
    fun warn(dark: Boolean): Long = if (dark) WARN else 0xFF8F5B00

    /** A popup's or sheet's card: opaque, no frost. [card] = "Your own colours"' card (its RGB). Build 18 (A12): alpha 0xFF
     *  everywhere (was F5 / FA / F7 — the page's words showed through the New pair sheet's headings). */
    fun surfaceModal(dark: Boolean, card: Long? = null, base: Long = blueBase(dark)): Long =
        card?.let { (it and 0x00FFFFFFL) or 0xFF000000 } ?: onBase(if (dark) 0xFF1C1E26 else 0xFFF4F5FA, dark, base)   // 1.5-beta3: [base]

    /** The wash inside Game controls' drawing panel (the wallpaper showing through made pills look focused). */
    fun wash(dark: Boolean, card: Long? = null, base: Long = blueBase(dark)): Long =
        card?.let { (it and 0x00FFFFFFL) or 0x99000000 } ?: onBase(if (dark) 0x9E1B1E26 else 0x80FFFFFF, dark, base)   // 1.5-beta3: [base]

    /** Text and marks on an accent fill: white, or near-black on a light accent ("Your own colours"). */
    fun onAccent(accent: Long): Long = if (luminance(accent) > 0.5) 0xFF0A0C14 else 0xFFFFFFFF

    /** Build 18 (A1): how far the light theme's focus ring is darkened from the accent toward #0A0C14 — 0.75 reads at 3 : 1
     *  against the accent and against the selected fill's accent → accent2 middle (the spec's 0.45 gave 2.3 : 1; TokensTest). */
    const val LIGHT_RING_DARKEN = 0.75

    /**
     * Build 18 (A1): the focus ring — it must read on a selected option's accent fill and on the card. Dark and black: white
     * (0xF2FFFFFF — the most any colour gets against their #3D9BFF accent: 2.9 : 1, and 3 : 1 against the selected fill's
     * accent → accent2 gradient); light: the accent darkened toward #0A0C14 ([LIGHT_RING_DARKEN]); "Your own colours"
     * ([card] given): their [text] or the colour on the accent, whichever reads better against BOTH the accent and the card.
     */
    fun focusRing(dark: Boolean, accent: Long, text: Long, card: Long? = null): Long {
        if (card != null) return betterRing(onAccent(accent), text, accent, card)
        return if (dark) 0xF2FFFFFF else mix(accent, 0xFF0A0C14, LIGHT_RING_DARKEN)
    }

    /** [on] or [text], whichever reads better against BOTH [accent] and [card], opaque ([focusRing]'s rule for a card). */
    private fun betterRing(on: Long, text: Long, accent: Long, card: Long): Long {
        fun worst(c: Long) = minOf(contrast(c, accent), contrast(c, card))
        return (if (worst(on) > worst(text)) on else text) or 0xFF000000
    }

    /** 1.5-beta3 (token pass): text and marks on a colour SET's accent: white or #0A0C14, whichever
     *  reads better against it (white on an orange #FF8A3D read at 2.35 : 1). Wayfinder blue and Your own colours keep
     *  [onAccent] (white up to luminance 0.5: white on #3D9BFF, pinned by TokensTest.textOnTheAccent). */
    fun onAccentByContrast(accent: Long): Long =
        if (contrast(0xFF0A0C14, accent) > contrast(0xFFFFFFFF, accent)) 0xFF0A0C14 else 0xFFFFFFFF

    /** 1.5-beta4 (R11): what a selected option's words need on both ends of its fill (small text: WCAG's 4.5 : 1). */
    const val CHIP_INK_MIN = 4.5

    /** 1.5-beta4 (R11, 2026-12-03, "chip words by contrast"): the words on a SELECTED option's fill, the [accent] to
     *  [accent2] gradient: [onAccent] when it reads at [CHIP_INK_MIN] on both ends (every colour set), else white or
     *  #0A0C14 only when that one DOES read at [CHIP_INK_MIN] on both ends (white on Wayfinder blue's dark #3D9BFF read at
     *  about 3 : 1; #0A0C14 reads 5.9). A swap that still falls short is no swap: Glass Light's blue keeps white (3.65 : 1,
     *  dark words would read 3.86 on #5E5CE6), as does Your own colours' red #E53935 (4.23, dark 4.47). Review fix
     *  2026-12-03; the looks it changes are pinned in OtherButtonColoursTest. */
    fun chipInk(onAccent: Long, accent: Long, accent2: Long): Long {
        fun worst(c: Long) = minOf(contrast(c, accent), contrast(c, accent2))
        if (worst(onAccent) >= CHIP_INK_MIN) return onAccent
        return listOf(0xFFFFFFFF, 0xFF0A0C14).filter { it != onAccent && worst(it) >= CHIP_INK_MIN }.maxByOrNull { worst(it) }
            ?: onAccent
    }

    /** 1.5-beta3 (token pass, R3): a colour set's focus ring: [focusRing]'s rule for a given card, with [onAccentByContrast]
     *  (the set's [text] or the colour on its accent, whichever reads better against both the [accent] and the [card]); a
     *  fixed white read at 1.4-2.4 : 1 on yellow, cyan, green and orange accents. Wayfinder blue keeps [focusRing]. */
    fun focusRingByContrast(accent: Long, text: Long, card: Long): Long = betterRing(onAccentByContrast(accent), text, accent, card)

    /** Build 18 (A3): an unselected option's opaque base under its glass — the app or the aurora behind no longer tints it
     *  (a blue button behind read as half-selected). [card] = "Your own colours"' card (alpha 0xC7). */
    fun optionWell(dark: Boolean, card: Long? = null, base: Long = blueBase(dark)): Long =
        card?.let { (it and 0x00FFFFFFL) or 0xC7000000 } ?: onBase(if (dark) 0xB31B1E26 else 0xC7FFFFFF, dark, base)   // 1.5-beta3: [base]

    /** Build 18 (A23, MORE-D31): what went right ("All set", "working ✓", a done step) — a green that reads on the card:
     *  #1E8E3E on light glass (#30D158 read at 2 : 1 there), #30D158 on the dark themes; "Your own colours" ([card]): the
     *  one of the two that contrasts more with their card. */
    fun positive(dark: Boolean, card: Long? = null): Long {
        if (card != null) return if (contrast(POSITIVE_LIGHT, card) > contrast(POSITIVE_DARK, card)) POSITIVE_LIGHT else POSITIVE_DARK
        return if (dark) POSITIVE_DARK else POSITIVE_LIGHT
    }
    const val POSITIVE_LIGHT = 0xFF1E8E3E
    const val POSITIVE_DARK = 0xFF30D158

    /** Build 18 (A24, MORE-D01): the least alpha, from [from] up in steps of 0.04 (1.0 at most), at which [text] over [card]
     *  reads on [card] at [target] : 1 — "Your own colours"' secondary (4.5) and tertiary (3.0) text; 1.0 when even the full
     *  colour doesn't reach it. */
    fun minAlpha(text: Long, card: Long, target: Double, from: Double): Double {
        var a = from.coerceIn(0.0, 1.0)
        while (a < 1.0) {
            if (contrast(mix(card, text, a), card) >= target) return a
            a = minOf(1.0, Math.round((a + 0.04) * 100) / 100.0)
        }
        return 1.0
    }

    /** b3za (GSL-203): a colour set's accent as text on a dark side's card ([card]): the accent moved toward white, in steps of
     *  0.05, until it reads at [target] : 1 (the sets' dark accents were picked dim for the white ring around them, and read
     *  at 1.7 : 1 as a button's words over the glass). The accent itself when it reads already. Wayfinder blue never asks. */
    fun inkOn(accent: Long, card: Long, target: Double = 4.5): Long {
        var t = 0.0
        while (t < 1.0) {
            val c = mix(accent, 0xFFFFFFFF, t)
            if (contrast(c, card) >= target) return c
            t = Math.round((t + 0.05) * 100) / 100.0
        }
        return 0xFFFFFFFF
    }

    /** [a] moved [t] (0–1) of the way to [b], per channel; opaque. */
    fun mix(a: Long, b: Long, t: Double): Long {
        fun ch(s: Int): Long { val x = (a shr s) and 0xFF; val y = (b shr s) and 0xFF; return Math.round(x + (y - x) * t).coerceIn(0, 255) }
        return 0xFF000000 or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The dim behind popups and sheets. */
    const val MODAL_DIM = 0x99000000

    // ── 1.5.1 (panel polish B2, spec changes 1, 3, 4, 23): the quick panel grid's own surfaces ──
    /** The DARK Glass tint (2026-12-14 "see both first": a gallery-only candidate, the panel keeps today's light veil
     *  until one is picked): a flat dark fill under the blur, no bevel, a solid rim. Delete with [PanelGlassTint.DARK] if we keep
     *  the light one. */
    const val PANEL_TINT = 0xFF0E1216
    const val PANEL_TINT_ALPHA = 0.58
    /** Raised (focused) card on the DARK tint. */
    const val PANEL_TINT_RAISED = 0.66
    /** The DARK tint's 1 dp rim: white at 14 %. */
    const val PANEL_TINT_RIM = 0x24FFFFFF

    /** The DARK tint's card colour as seen over an opaque [behind] (the contrast rule's reference backdrops). */
    fun panelTintOver(behind: Long, raised: Boolean = false): Long =
        over(behind or 0xFF000000, PANEL_TINT, if (raised) PANEL_TINT_RAISED else PANEL_TINT_ALPHA)

    /** An inner control's fill inside a Glass card of the grid (segments, toggles, buttons): white at 8 % (7 % on the DARK
     *  tint) on a dark side, black at 5 % on a light one. Fill only: no stroke, no lens, no bevel. */
    fun panelInnerGlass(dark: Boolean, tintDark: Boolean): Long = when {
        !dark -> 0x0D000000
        tintDark -> 0x12FFFFFF
        else -> 0x14FFFFFF
    }

    /** An inner control's fill inside a Plain card of the grid: one step lighter than the card on a dark side (about
     *  #2A2F34 on blue's base), the page's base on a light side (a well in the white card). Opaque. */
    fun panelInnerPlain(dark: Boolean, base: Long): Long =
        if (dark) mix(base or 0xFF000000, 0xFFFFFFFF, 0.15) else base or 0xFF000000

    // ── 1.5.1 (panel polish round 2, A3 / A5): the grid's ink and the DARK tint's tertiary ──
    /** The lightest card patch measured under the light veil on a dark side (75, 95, 91): coloured text in the grid must read
     *  at 4.5 : 1 on it. */
    const val PANEL_INK_REF = 0xFF4B5F5B
    /** On the DARK tint, the tertiary text: white at 62 % (it was raised to the secondary, so the two roles read alike). */
    const val PANEL_TINT_TERTIARY = 0x9EFFFFFF
    private val inkCache = HashMap<Long, Long>()

    /** A coloured text in the quick panel's grid ([c]: a state's or a reading's colour): on a [dark] side it is moved toward
     *  white until it reads at 4.5 : 1 on [PANEL_INK_REF] ([inkOn]); a colour that reads already, and every colour on a light
     *  side, comes back unchanged (its alpha kept). Marks (bars, rings, dots, wells, lines) never take it. Cached by colour
     *  (the UI thread only). */
    fun panelInk(c: Long, dark: Boolean, large: Boolean = false): Long {
        if (!dark) return c
        val cache = if (large) inkCacheLarge else inkCache
        cache[c]?.let { return it }
        val target = if (large) INK_TARGET_LARGE else INK_TARGET
        val opaque = c or 0xFF000000
        val out = if (contrast(opaque, PANEL_INK_REF) >= target) c
            else (inkOn(opaque, PANEL_INK_REF, target) and 0xFFFFFF) or (c and 0xFF000000)
        if (cache.size < 64) cache[c] = out
        return out
    }
    const val INK_TARGET = 4.5
    /** 1.5.1 (panel polish round 3, item 3): the ink's target for the big readings (HERO 28 sp, HERO_LARGE 36 sp: WCAG large
     *  text, 3 : 1 is AA there), so an alert's number keeps its red (danger #FF8F89, was the pale #FFC7C4 at 4.5). The STATE
     *  and RING roles stay at [INK_TARGET]. Round 4 (F) gives NUMBER this ink too ([POSITIVE_SMALL_INK]); NUMBER (20 sp
     *  SemiBold, down to 16 sp) is NOT WCAG large text (24 px, or 18.66 px bold), so 3 : 1 there is under AA: the alert is
     *  carried in words by its STATE caption at 4.5 : 1 (awaiting a decision). Set it to 4.5 to revert. */
    const val INK_TARGET_LARGE = 3.0
    private val inkCacheLarge = HashMap<Long, Long>()
    /** 1.5.1 (panel polish round 4, F): good news (the positive colour: Charging, On) keeps the 4.5 : 1 ink at every role,
     *  heroes included, while an alert's number (danger, warn) takes the 3 : 1 ink at HERO, HERO_LARGE and, round 4,
     *  NUMBER (not WCAG large text: under AA there, see [INK_TARGET_LARGE]): the alert is always the louder colour
     *  (#30D158 out-saturated the pale #FF8F89). Every alert is also said in
     *  words in a STATE caption at 4.5 : 1; the number's colour is the glance cue. Set false to revert (positive large at
     *  heroes and NUMBER too). */
    const val POSITIVE_SMALL_INK = true

    /** The second graph series (GPU beside the accent's CPU): a violet no state uses (never positive, warn or danger; Plain's
     *  accent2 is the accent, so accent2 cannot be it). */
    fun seriesB(dark: Boolean): Long = if (dark) 0xFFBF5AF2 else 0xFF8944AB

    /** 1.5-beta3 (token pass): Wayfinder blue's two bases. The greys below ([surfaceModal], [wash], [optionWell], the boards,
     *  the light track) were drawn for them, and GlassScreen's frost over the live blur was them. */
    const val BLUE_DARK_BASE = 0xFF06070F
    const val BLUE_LIGHT_BASE = 0xFFF3F4FA
    fun blueBase(dark: Boolean): Long = if (dark) BLUE_DARK_BASE else BLUE_LIGHT_BASE

    /** 1.5-beta3 (token pass): [grey], drawn for Wayfinder blue's [dark] or light base, on [base]
     *  instead: each channel moved by [base] minus blue's base (kept within 0-255), alpha kept. Blue's own base gives [grey]
     *  back byte for byte (today's look unchanged, TokensGoldenTest); a colour set's sheets and wells take its hue. */
    fun onBase(grey: Long, dark: Boolean, base: Long): Long {
        val blue = blueBase(dark)
        fun ch(s: Int): Long = (((grey shr s) and 0xFF) + ((base shr s) and 0xFF) - ((blue shr s) and 0xFF)).coerceIn(0, 255)
        return (grey and 0xFF000000) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 1.5-beta3 (token pass, R1 / R2): the keyboard overlay's and the deck's board (see-through) and the IME's (nearly
     *  opaque), on [base]: blue's 0x990A0C14 / 0x99E9ECF4 and their F2 twins (were GlassColors.surfaceOverlay / surfaceSolid). */
    fun surfaceOverlay(dark: Boolean, base: Long = blueBase(dark)): Long = onBase(if (dark) 0x990A0C14 else 0x99E9ECF4, dark, base)
    fun surfaceSolid(dark: Boolean, base: Long = blueBase(dark)): Long = onBase(if (dark) 0xF20A0C14 else 0xF2E9ECF4, dark, base)

    /** 1.5-beta3 (token pass, R2): the frost over the live blur ("What's behind", the default backdrop): the base itself,
     *  opaque (GlassScreen's 0xFF06070F / 0xFFF3F4FA were blue's two bases). */
    fun frost(base: Long): Long = base or 0xFF000000

    /** 1.5-beta3 (token pass): a slider's empty track: white at 15 % on dark glass (neutral), a navy at 12 % on light glass
     *  (0x1F28306A, drawn for blue's base: it follows [base]). Were ColorControls' literals. */
    fun track(dark: Boolean, base: Long = blueBase(dark)): Long = if (dark) 0x26FFFFFFL else onBase(0x1F28306AL, false, base)

    // ── 1.5-beta3 (step L): the Plain look and its High contrast ──
    /** Plain's outline against the base (WCAG's non-text 3 : 1: a card keeps its edge on a light base). */
    const val PLAIN_OUTLINE = 3.0
    /** High contrast: the outline against the base AND the card, the secondary and the tertiary text on both. */
    const val HC_OUTLINE = 4.5
    const val HC_SECONDARY = 7.0
    const val HC_TERTIARY = 4.5

    /** Plain's base: a dark one as it is; a light one a touch darker (white cards on #F3F4FA had an 8 % edge). */
    fun plainBase(dark: Boolean, base: Long): Long = if (dark) base or 0xFF000000 else mix(base, 0xFF000000, 0.05)

    /** Plain's card on [base], opaque: white mixed into a dark base, plain white on a light one. Black's is #171717. */
    fun plainCard(dark: Boolean, base: Long): Long = if (dark) mix(base, 0xFFFFFFFF, 0.09) else 0xFFFFFFFF

    /** A raised (focused) plain card: a step lighter on dark, a step toward the base on light. */
    fun plainCardRaised(dark: Boolean, base: Long): Long = if (dark) mix(base, 0xFFFFFFFF, 0.15) else mix(0xFFFFFFFF, base, 0.4)

    /** The opaque outline: [text] mixed into [base] by the least amount (steps of 0.02) that reads at [target] : 1 against the
     *  base ([both]: and against the [card] too); the text itself when nothing less does. */
    fun outline(text: Long, base: Long, card: Long, target: Double, both: Boolean): Long {
        var a = 0.0
        while (a < 1.0) {
            val c = mix(base, text, a)
            if (contrast(c, base) >= target && (!both || contrast(c, card) >= target)) return c
            a = minOf(1.0, Math.round((a + 0.02) * 100) / 100.0)
        }
        return text or 0xFF000000
    }

    /** The least alpha of [text] (from [from] up) that reads at [target] : 1 on the plain [card] AND on the [base] around it. */
    fun plainTextAlpha(text: Long, card: Long, base: Long, target: Double, from: Double): Double =
        maxOf(minAlpha(text, card, target, from), minAlpha(text, base, target, from))

    /** [argb]'s colour at [alpha] (0-1). */
    fun withAlpha(argb: Long, alpha: Double): Long =
        (Math.round(alpha.coerceIn(0.0, 1.0) * 255) shl 24) or (argb and 0x00FFFFFFL)

    /** Plain's key faces on the opaque [board]: [0] a letter key, [1] a function key (Shift, Enter, the bar's), [2] a key held
     *  down. Dark: steps of white mixed in; light: white letters on the board, function keys and the press a step darker. */
    fun plainKeys(dark: Boolean, board: Long): List<Long> =
        if (dark) listOf(mix(board, 0xFFFFFFFF, 0.16), mix(board, 0xFFFFFFFF, 0.08), mix(board, 0xFFFFFFFF, 0.30))
        else listOf(0xFFFFFFFF, mix(board, 0xFF000000, 0.06), mix(board, 0xFF000000, 0.16))

    /** The hue of [argb] in degrees (0-360; a grey: 0). */
    fun hue(argb: Long): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0; val g = ((argb shr 8) and 0xFF) / 255.0; val b = (argb and 0xFF) / 255.0
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        if (d == 0.0) return 0.0
        val h = when (max) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
        return if (h < 0) h + 360 else h
    }

    /** How far apart two hues are, 0-180 degrees. */
    fun hueDistance(a: Long, b: Long): Double { val d = Math.abs(hue(a) - hue(b)) % 360; return if (d > 180) 360 - d else d }

    // ── 1.5-beta3 (step L): the keyboards' own colours and "See-through keys" ──
    /** See-through keys: at most 60 %. */
    const val CLEAR_MAX = 60
    /** See-through keys' step (%); 1.5-beta3 step H0: a named constant, so the help text reads it (never typed). */
    const val CLEAR_STEP = 5
    /** What a see-through key's labels and ring must read against: the game behind at its worst (white,
     *  black, a mid grey — the worst for white and black labels alike — and the three saturated primaries). */
    val BEHIND = listOf(0xFFFFFFFF, 0xFF000000, 0xFF777777, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF)

    /** [over] at [alpha] (0-1) drawn on the opaque [under]: the colour you see. */
    fun over(under: Long, over: Long, alpha: Double): Long = mix(under, over, alpha.coerceIn(0.0, 1.0))

    /** The least alpha (steps of 0.02) of a key face [face] (opaque) at which [label] (opaque, drawn at [labelAlpha]) reads
     *  at [target] : 1 over the face drawn on each of [behind] — a see-through key's floor: its labels stay readable whatever
     *  the game shows. */
    fun faceFloor(label: Long, face: Long, target: Double, behind: List<Long> = BEHIND, labelAlpha: Double = 1.0): Double {
        // a margin over [target]: the alpha is drawn in 1/255 steps (a 4.5 found at 0.62 read 4.48 once drawn)
        val want = target + 0.1
        var a = 0.0
        while (a < 1.0) {
            if (behind.all { val seen = over(it, face, a); contrast(over(seen, label, labelAlpha), seen) >= want }) return a
            a = minOf(1.0, Math.round((a + 0.02) * 100) / 100.0)
        }
        return 1.0
    }

    /** The edge drawn inside a see-through keyboard's controller ring: black or white, whichever stands out more from [ring]. */
    fun ringEdge(ring: Long): Long = if (contrast(ring, 0xFF000000) >= contrast(ring, 0xFFFFFFFF)) 0xFF000000 else 0xFFFFFFFF

    /** The letters on a key of the user's own colour [keys]: their pick [letters] when it reads at 4.5 : 1, else white or
     *  #0A0C14, whichever reads better — or pure black on a mid tone where neither reaches 4.5 (white or black always does:
     *  4.58 : 1 at worst). The keyboard is never unreadable; the page offers the fix. */
    fun keyLetters(keys: Long, letters: Long): Long {
        if (contrast(letters, keys) >= 4.5) return letters or 0xFF000000
        val ink = if (contrast(0xFFFFFFFF, keys) >= contrast(0xFF0A0C14, keys)) 0xFFFFFFFF else 0xFF0A0C14
        if (contrast(ink, keys) >= 4.5) return ink
        return if (contrast(0xFFFFFFFF, keys) >= contrast(0xFF000000, keys)) 0xFFFFFFFF else 0xFF000000
    }

    /** WCAG relative luminance (sRGB → linear), alpha ignored. */
    fun luminance(argb: Long): Double {
        fun lin(c: Long): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin((argb shr 16) and 0xFF) + 0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }

    /** WCAG contrast ratio, (L1 + 0.05) / (L2 + 0.05) with the lighter first. */
    fun contrast(a: Long, b: Long): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** Build 18 (A9): the first of [candidates] that reads on [on] at [target] : 1 (WCAG contrast), else the one that reads
     *  best — a face badge's letter ([app.wayfinder.ui.ButtonGlyph]'s ink). [candidates] must not be empty. */
    fun readableIndex(candidates: List<Long>, on: Long, target: Double): Int {
        val first = candidates.indexOfFirst { contrast(it, on) >= target }
        return if (first >= 0) first else candidates.indices.maxByOrNull { contrast(candidates[it], on) } ?: 0
    }

    /** An Int colour (AppSettings) as this object's Long. */
    fun of(argb: Int): Long = argb.toLong() and 0xFFFFFFFFL

    /** 1.5-beta2 (GitHub #134): the face buttons' built-in colours, slot 0-3 = the Xbox-way letter A B X Y — an Xbox pad's
     *  (green, red, blue, yellow) and PlayStation's marks' (1.4, GitHub #50: ✕ ○ □ △ in the same slots). Were ControlGlyphs'
     *  FACE / PS_FACE literals, unchanged. */
    val FACE_XBOX = listOf(0xFF34C759, 0xFFFF453A, 0xFF0A84FF, 0xFFFFD60A)
    val FACE_PS = listOf(0xFF6F9FE6, 0xFFFF5A5F, 0xFFE38AC8, 0xFF3DDC97)

    /** 1.5-beta3 (panel rework): "Thor rainbow", the Thor's own plastic by its PRINTED letter, slots A B X Y: A red,
     *  B yellow, X blue, Y green. The four tested hues of [FACE_XBOX], reassigned (they already read on every look). */
    val FACE_THOR = listOf(0xFFFF453A, 0xFFFFD60A, 0xFF0A84FF, 0xFF34C759)

    /** 1.5-beta4 (item 15): where a group's wheel starts on Button colours' Other buttons before its first pick (a mid grey;
     *  the badges stay neutral until a pick). */
    const val GROUP_START = 0xFF8E8E93

    /** 1.5-beta3 (panel rework): the printed letter's slot of a badge in slot [slot] (the Xbox-way letter it shows). [swap] =
     *  the Thor named the Xbox or PlayStation way (A at the bottom, where B is printed): A and B trade, X and Y trade.
     *  Else (Nintendo names = as printed, any other controller) the slot itself. */
    fun thorSlot(slot: Int, swap: Boolean): Int = if (!swap) slot else when (slot) { 0 -> 1; 1 -> 0; 2 -> 3; 3 -> 2; else -> slot }

    /** 1.5-beta2 (GitHub #134): the colour of face slot [slot] (0-3, [FACE_XBOX]'s order) as Button colours says — [mode]
     *  [ButtonColours.COLOURED] (or anything unknown): the built-in one ([ps]: PlayStation's); [ButtonColours.ONE]: null, the
     *  badge takes the other buttons' neutral look; [ButtonColours.OWN]: the pick in [own] (made opaque), else the built-in.
     *  1.5-beta3 (panel rework): [ButtonColours.THOR]: [FACE_THOR] by the printed letter ([thorSlot], [printedSwap]), marks too. */
    fun faceColour(slot: Int, ps: Boolean, mode: Int, own: List<Long?>, printedSwap: Boolean = false): Long? {
        val built = (if (ps) FACE_PS else FACE_XBOX).getOrNull(slot) ?: return null
        return when (mode) {
            ButtonColours.ONE -> null
            ButtonColours.OWN -> own.getOrNull(slot)?.let { it or 0xFF000000 } ?: built
            ButtonColours.THOR -> FACE_THOR[thorSlot(slot, printedSwap)]
            else -> built
        }
    }

    /** 1.5-beta3 (panel rework): Thor rainbow trades the letters' slots ([thorSlot]) only for the Thor's own buttons named with
     *  A at the bottom: [thor] = the badge is one of the Thor's buttons, [nintendoNames] = they are named as printed. Any
     *  other mode, controller or name: by letter, as the other sets. */
    fun printedSwap(mode: Int, thor: Boolean, nintendoNames: Boolean): Boolean = mode == ButtonColours.THOR && thor && !nintendoNames

    /** 1.5-beta2 (GitHub #134): the least contrast a picked colour's rim needs against the card to be its badge's edge (the
     *  built-in colours all have more: the yellow Y on Light is about 1.3); under it the badge takes the neutral rim. */
    const val FACE_RIM_MIN = 1.2

    /** 1.5-beta2 (GitHub #134): a picked colour [c] keeps its own rim on card [under] ([FACE_RIM_MIN]). */
    fun faceRimReads(c: Long, under: Long): Boolean = contrast(c, under) >= FACE_RIM_MIN

    /** 1.5-beta2 (GitHub #134, review F1): the least contrast a picked colour's letter needs on a controller drawing's face
     *  disc (WCAG's 3 : 1 for large text and shapes); under it the drawing's own ink is used. */
    const val FACE_LETTER_MIN = 3.0

    /** 1.5-beta2 (GitHub #134, review F1): letter colour [letter] reads on the drawing's face disc [disc]. */
    fun faceLetterReads(letter: Long, disc: Long): Boolean = contrast(letter, disc) >= FACE_LETTER_MIN
}

/**
 * 1.5-beta2 (GitHub #134): Appearance's "Button colours" — the face buttons' badges [COLOURED] (the default, as before), in
 * [ONE] colour (the other buttons' neutral chip and the text colour) or in [OWN] colours: [own] = the picks for A B X Y (the
 * Xbox-way letters; a PlayStation mark takes its letter's slot), null = as Coloured. A colour goes with its letter or mark,
 * wherever the names put it. A data class: the theme ([GlassColors.faces]) compares it by value.
 * 1.5-beta3 (panel rework): [THOR] = Thor rainbow, by the printed letter on the Thor; [printedSwap] = the controller in hand is the
 * Thor named with A at the bottom ([TokenArgb.printedSwap]); a badge drawn for a known controller asks [forLook].
 */
data class ButtonColours(val mode: Int = COLOURED, val own: List<Long?> = NONE, val printedSwap: Boolean = false,
                         /** 1.5-beta4 (item 15, H15): Your own's picks for the other buttons' groups (app.wayfinder.Vocab.GROUP_ORDER:
                          *  shoulders, sticks, D-pad, middle), null = neutral as before. Read only under [OWN]. */
                         val others: List<Long?> = NONE) {
    /** Slot [slot]'s colour ([TokenArgb.faceColour]); null = One colour. */
    fun colour(slot: Int, ps: Boolean): Long? = TokenArgb.faceColour(slot, ps, mode, own, printedSwap)
    /** Slot [slot] has a colour of the user's own (only then may its rim give way: [TokenArgb.faceRimReads]). */
    fun picked(slot: Int): Boolean = mode == OWN && own.getOrNull(slot) != null
    /** 1.5-beta4 (item 15): group [group]'s colour (opaque), only under Your own with a pick; null = the neutral chip, as
     *  before (Coloured, One colour and Thor rainbow never colour the other buttons). */
    fun other(group: Int): Long? = if (mode != OWN) null else others.getOrNull(group)?.let { it or 0xFF000000 }
    /** 1.5-beta3 (panel rework): these colours for a badge of [look]'s controller (the page's or the hand's): Thor rainbow swaps
     *  only on the Thor named with A at the bottom. Any other mode: this, unchanged. */
    fun forLook(look: app.wayfinder.PadLook): ButtonColours = if (mode != THOR) this else
        TokenArgb.printedSwap(mode, look.kind == app.wayfinder.ControllerKind.THOR && !look.sideways,
            look.names == app.wayfinder.FaceStyle.NINTENDO).let { if (it == printedSwap) this else copy(printedSwap = it) }

    companion object {
        const val COLOURED = 0
        const val ONE = 1
        const val OWN = 2
        /** 1.5-beta3 (panel rework): Thor rainbow (A red, B yellow, X blue, Y green, as printed on the Thor). */
        const val THOR = 3
        /** The highest mode id (the loads' coerceIn). */
        const val LAST = THOR
        val NONE: List<Long?> = listOf(null, null, null, null)
    }
}

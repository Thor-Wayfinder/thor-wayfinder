package app.wayfinder

import app.wayfinder.PadArtPalette as C
import app.wayfinder.ui.TokenArgb

/*
 * 1.5-beta3 step C: the pure rules behind the Controller pages' pictures — which screen has
 * the controller (V3, the mini Thor), the face buttons' diamond (V2), what a Home button's tap and hold do (V4), the pad
 * mark's player badge and battery (V1, V12), and what games see (V7). The pages draw what these say; the JVM tests pin them
 * (ControllerPicturesTest). Nothing here reads or writes a setting: the pages keep their stored keys and defaults.
 */

/** V3: "Which screen has the controller", its four choices over the three prefs that stay as they are (focus_sticky,
 *  focus_lock, focus_lock_top). Moved here from Hub.kt's card, the same mapping (release test 2026-09-24: "Stays where you
 *  send it" locks the controller wherever it's sent, and must still read as itself). */
object ScreenModeRules {
    val LABELS = listOf("Follows touch", "Stays where you send it", "Always top", "Always bottom")
    /** The choice the prefs make: sticky → 1, locked → 2 (top) / 3 (bottom), else 0. */
    fun index(sticky: Boolean, locked: Boolean, top: Boolean): Int = when { sticky -> 1; locked -> if (top) 2 else 3; else -> 0 }
    /** What picking [i] writes: (lock on, sticky on, lock on top; null = the lock's screen left as it is). */
    fun pick(i: Int): Triple<Boolean, Boolean, Boolean?> = when (i) {
        0 -> Triple(false, false, null)
        1 -> Triple(false, true, null)
        2 -> Triple(true, false, true)
        else -> Triple(true, false, false)
    }
}

/** V3's picture: the Thor open, the lid and the base the same width, the big top screen; the screen that has the controller
 *  lit with the controller on it, and a mark: a finger (follows touch), a pin (stays where you send it), a lock.
 *  Photo redraw (2026-11-25): the real proportions (the bottom screen wider
 *  than tall, half the width; the base the taller), the two dots at the sticks' places, and the GREY edition's body. */
object MiniThor {
    /** The lid and the base: the same width, the top screen big, the bottom one 1240 : 1080 and half as wide. */
    val LID = PicBox(0f, 0f, 160f, 92f)
    val BASE = PicBox(0f, 98f, 160f, 102f)
    val TOP_SCREEN = PicBox(6f, 6f, 148f, 80f)
    val BOTTOM_SCREEN = PicBox(39f, 113f, 82f, 72f)
    /** The screens' dark glass (the grey edition's, the big Thor's THOR_GLASS), 2 units round each: port review, the lit
     *  screen on the light grey frame was 1.45 : 1 on a selected tile, on the glass it keeps 3 : 1 in every look. */
    val TOP_GLASS = PicBox(4f, 4f, 152f, 84f)
    val BOTTOM_GLASS = PicBox(37f, 111f, 86f, 76f)
    /** The badge sits on the Thor's right edge, clear of its buttons, and the box keeps the Thor centred (its margins equal
     *  both sides: the owner, "the Thor drawing centred"). */
    private const val BADGE_X = 176f
    private const val BADGE_R = 28f
    val BOX = PicBox(-48f, -8f, 256f, 216f)
    /** The badge's height beside the bottom screen. */
    private const val BOTTOM_CY = 146f

    enum class Mark { FINGER, PIN, LOCK }

    /** [mode] = [ScreenModeRules] index. */
    fun picture(mode: Int, t: PicTheme): PadPicture {
        val top = mode == 1 || mode == 2
        val mark = when (mode) { 0 -> Mark.FINGER; 1 -> Mark.PIN; else -> Mark.LOCK }
        val frame = TokenArgb.mix(t.card or 0xFF000000, t.text or 0xFF000000, if (t.dark) 0.10 else 0.04)
        val edge = t.text or 0xFF000000
        val lit = t.accent or 0xFF000000
        val s = ArrayList<PicShape>()
        frameAndScreens(s, t, frame, edge, lit, topLit = top)
        padOn(s, top, lit)
        val cy = if (top) 46f else BOTTOM_CY
        badge(s, t, cy)
        s += markShapes(mark, BADGE_X, cy)
        return PadPicture(PicFamily.THOR, BOX, s, talk(mode),
            named = mapOf("lid" to LID, "base" to BASE, "topScreen" to TOP_SCREEN, "bottomScreen" to BOTTOM_SCREEN, "badge" to
                PicBox(BADGE_X - BADGE_R, cy - BADGE_R, 2 * BADGE_R, 2 * BADGE_R)))
    }

    /** The lid and the base with their screens ([topLit]: the top one lit, else the bottom one), the base's two dots.
     *  Photo redraw: the frame is the grey edition's body (the Thor picture's; [frame] kept for the callers), its edge the
     *  theme's text (4.5 : 1 on the card), the dots the grey edition's sticks, each screen in the grey edition's dark glass. */
    @Suppress("UNUSED_PARAMETER")
    private fun frameAndScreens(s: MutableList<PicShape>, t: PicTheme, frame: Long, edge: Long, lit: Long, topLit: Boolean) {
        fun screen(b: PicBox, on: Boolean, rx: Float) = PicShape.RectS(b.x, b.y, b.w, b.h, rx, PicPaint.Solid(if (on) lit else t.screenOff))
        val grey = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_TOP), PicStop(1f, C.THOR_BOTTOM)))
        fun glass(b: PicBox) = PicShape.RectS(b.x, b.y, b.w, b.h, 6f, PicPaint.Solid(C.THOR_GLASS))
        s += PicShape.RectS(LID.x, LID.y, LID.w, LID.h, 9f, grey, edge, 5f, rim = true)
        s += glass(TOP_GLASS)
        s += screen(TOP_SCREEN, topLit, 4f)
        s += PicShape.RectS(BASE.x, BASE.y, BASE.w, BASE.h, 12f, grey, edge, 5f, rim = true)
        s += glass(BOTTOM_GLASS)
        s += screen(BOTTOM_SCREEN, !topLit, 4f)
        s += PicShape.CircleS(20f, 134f, 8f, PicPaint.Solid(C.THOR_CAP_MID))
        s += PicShape.CircleS(138f, 166f, 8f, PicPaint.Solid(C.THOR_CAP_MID))
    }

    /** The controller (a pad's front: a rounded body and two sticks) on the top or the bottom screen, whose colour is
     *  [under]: white, the dark screen's colour or the near-black edge, whichever reads best on it (white on Wayfinder
     *  blue's dark #3D9BFF is 2.9 : 1). */
    private fun padOn(s: MutableList<PicShape>, top: Boolean, under: Long) {
        val pad = listOf(C.PRINT_WHITE, C.SCREEN_OFF, C.EDGE_DARK).firstOrNull { TokenArgb.contrast(it, under) >= 3.0 } ?: C.EDGE_DARK
        if (top) { s += PicShape.RectS(56f, 32.8f, 48f, 26.4f, 12f, PicPaint.Solid(pad)); s += eyes(68f, 92f, 46f, 4.32f, under) }
        else { s += PicShape.RectS(60f, 138f, 40f, 22f, 10f, PicPaint.Solid(pad)); s += eyes(70f, 90f, 149f, 3.6f, under) }
    }

    /** The yellow badge on the Thor's right edge at [cy], its gap from the frame in the card's colour; edged on a light card
     *  and on a selected fill (the yellow on an accent can be under 2 : 1). */
    private fun badge(s: MutableList<PicShape>, t: PicTheme, cy: Float) {
        s += PicShape.CircleS(BADGE_X, cy, BADGE_R + 4f, PicPaint.Solid(t.card or 0xFF000000))
        val edged = !t.dark || t.selected
        s += PicShape.CircleS(BADGE_X, cy, BADGE_R, PicPaint.Solid(C.MARK), if (edged) C.markLine(t) else null, if (edged) 2.5f else 0f)
    }

    /**
     * Step C review (mockups 5, study V3): "Follows a game you move" Off / On. A game moved to the top screen (the lit one, an
     * up arrow on the badge); [on] the controller went with it, else it stayed on the bottom screen.
     */
    fun follow(on: Boolean, t: PicTheme): PadPicture {
        val frame = TokenArgb.mix(t.card or 0xFF000000, t.text or 0xFF000000, if (t.dark) 0.10 else 0.04)
        val edge = t.text or 0xFF000000
        val lit = t.accent or 0xFF000000
        val s = ArrayList<PicShape>()
        frameAndScreens(s, t, frame, edge, lit, topLit = true)
        padOn(s, on, if (on) lit else t.screenOff)
        badge(s, t, 46f)
        val ink = PicPaint.Solid(C.MARK_INK)
        s += PicShape.PathS("M${PadPictures.fmt(BADGE_X)} 30 L${PadPictures.fmt(BADGE_X + 13f)} 46 L${PadPictures.fmt(BADGE_X - 13f)} 46 Z", ink)
        s += PicShape.RectS(BADGE_X - 4.5f, 45f, 9f, 18f, 2f, ink)
        return PadPicture(PicFamily.THOR, BOX, s, followTalk(on),
            named = mapOf("lid" to LID, "base" to BASE, "topScreen" to TOP_SCREEN, "bottomScreen" to BOTTOM_SCREEN))
    }
    fun followTalk(on: Boolean) = if (on) "On: a game you move takes the controller with it"
        else "Off: a game moves, the controller stays on its screen"
    private fun eyes(x1: Float, x2: Float, y: Float, r: Float, c: Long) =
        listOf(PicShape.CircleS(x1, y, r, PicPaint.Solid(c)), PicShape.CircleS(x2, y, r, PicPaint.Solid(c)))

    /** The badge's mark around ([x], [cy]) (the approved mockup's shapes, at 0.93 of their size). */
    private fun markShapes(m: Mark, x: Float, cy: Float): List<PicShape> {
        val ink = PicPaint.Solid(C.MARK_INK)
        return when (m) {
            Mark.FINGER -> listOf(PicShape.RectS(x - 5.3f, cy - 15f, 10.6f, 26.6f, 5.3f, ink), PicShape.RectS(x - 13.3f, cy + .7f, 26.6f, 18.1f, 7.2f, ink))
            Mark.PIN -> listOf(PicShape.CircleS(x, cy - 5.4f, 10.2f, ink), PicShape.LineS(x, cy + 1.9f, x, cy + 20f, C.MARK_INK, 4.8f))
            Mark.LOCK -> listOf(PicShape.PathS("M${PadPictures.fmt(x - 10.9f)} ${PadPictures.fmt(cy + 1.9f)} L${PadPictures.fmt(x - 10.9f)} ${PadPictures.fmt(cy - 6.6f)} " +
                    "A10.9 10.9 0 0 1 ${PadPictures.fmt(x + 10.9f)} ${PadPictures.fmt(cy - 6.6f)} L${PadPictures.fmt(x + 10.9f)} ${PadPictures.fmt(cy + 1.9f)}",
                    null, C.MARK_INK, 4.8f),
                PicShape.RectS(x - 15.7f, cy + .7f, 31.4f, 21.8f, 3.6f, ink))
        }
    }

    /** What TalkBack says of each choice's picture. */
    fun talk(mode: Int): String = when (mode) {
        0 -> "The Thor: the controller goes to the screen you touch"
        1 -> "The Thor: the controller stays on the screen you send it to"
        2 -> "The Thor: the controller locked on the top screen"
        else -> "The Thor: the controller locked on the bottom screen"
    }
}

/** V1 / V12: a controller's mark beside its name — its picture, its player badge, its battery. */
object PadMarkRules {
    val BATTERY_WORDS = listOf("empty", "low", "half", "good", "full")
    /** The badge: "P2", or "P2 → P1" while a new order waits for a game; null = no number to say (the Thor alone, not
     *  numbered yet). The numbers are [ExtPadsCtl.playerNo]'s, the one source (b18f2 BUG-1). */
    fun badge(no: ControllerRules.PlayerNo): String? = no.now.takeIf { it > 0 }?.let { n ->
        "P$n" + (no.after.takeIf { it > 0 && it != n }?.let { " → P$it" } ?: "") }
    /** Bars lit for battery [level] 0..4 (-1 unknown: no battery drawn). */
    fun bars(level: Int): Int = level.coerceIn(0, 4)
    /** What TalkBack says of the mark: its kind, its player ("player 3, player 2 next" while an order waits), plays as the
     *  Thor's or docked, its battery. */
    fun talk(family: PicFamily, no: ControllerRules.PlayerNo, battery: Int, charging: Boolean, away: Boolean,
             state: State = State.FREE): String =
        // (a sentence start: the lookup finds "a DualSense" by its other first letter, L10n.Catalogue.recased)
        listOfNotNull(family.talk.replaceFirstChar { it.uppercase() },
            // 1.5.1 (D#128): each piece a whole text (TalkBack's lookup takes the list piece by piece, ui.trSpoken)
            no.now.takeIf { it > 0 }?.let { if (away) "player $it kept" else "player $it" },
            no.now.takeIf { it > 0 }?.let { n -> no.after.takeIf { a -> a > 0 && a != n }?.let { a -> "player $a next" } },
            state.words,
            battery.takeIf { it >= 0 }?.let { batteryTalk(BATTERY_WORDS[it.coerceIn(0, 4)], charging) }).joinToString(", ")

    /** "battery low" / "battery low, charging": whole texts (1.5.1, D#128: one entry each, its word one of L10n.WORDS). */
    fun batteryTalk(w: String, charging: Boolean): String = if (charging) "battery $w, charging" else "battery $w"

    /** Study B2's state marks beside the outline (away: the outline dashed). */
    enum class State(val words: String?) { FREE(null), SEATED("plays as the Thor's"), DOCKED("docked") }
    /** A controller's state from the seat: docked (dockedPad), else playing as the Thor's (seatPad), else free. */
    fun state(key: String, seatKey: String?, dockKey: String?): State = when (key) {
        dockKey -> State.DOCKED
        seatKey -> State.SEATED
        else -> State.FREE
    }

    /** The small marks (100 × 76 units) on a controller's outline: a card-coloured backing, its edge, and in it the Thor's
     *  clamshell (plays as the Thor's: lid and base the same width, the lid taller) or a screen on its stand (docked). */
    fun stateMark(state: State, t: PicTheme): PadPicture? {
        if (state == State.FREE) return null
        val ink = t.text or 0xFF000000
        val s = ArrayList<PicShape>()
        s += PicShape.RectS(3f, 3f, 94f, 70f, 16f, PicPaint.Solid(t.card or 0xFF000000), C.rim(t), 6f)
        if (state == State.SEATED) {
            // the lid an outline (its big screen), the base solid, air between them (at 17 dp an outlined pair fused)
            s += PicShape.RectS(20f, 12f, 60f, 32f, 6f, null, ink, 7f)
            s += PicShape.RectS(20f, 55f, 60f, 11f, 4f, PicPaint.Solid(ink))
        } else {
            s += PicShape.RectS(16f, 12f, 68f, 40f, 5f, null, ink, 6f)
            s += PicShape.LineS(50f, 52f, 50f, 62f, ink, 6f)
            s += PicShape.LineS(34f, 64f, 66f, 64f, ink, 6f)
        }
        return PadPicture(null, PicBox(0f, 0f, 100f, 76f), s, state.words ?: "")
    }

    /** The battery as a picture (56 × 24 units, the mockup's): an outline, a nub, 4 bars; low in the warning colour, empty
     *  in the danger colour; a bolt while charging. */
    fun battery(level: Int, charging: Boolean, t: PicTheme): PadPicture {
        val outline = t.dim or 0xFF000000
        val n = bars(level)
        // on a selected fill (Test it's chooser): the edge's colour (the red and green read under 2 : 1 on some accents);
        // the bars and the words still say it
        val fill = when {
            t.selected -> t.text or 0xFF000000
            n <= 0 -> TokenArgb.danger(t.dark)
            n == 1 -> TokenArgb.warn(t.dark)
            else -> TokenArgb.positive(t.dark, t.card or 0xFF000000)
        }
        val s = ArrayList<PicShape>()
        s += PicShape.RectS(1.5f, 1.5f, 48f, 21f, 4f, null, if (n <= 0) fill else outline, 2.5f)
        s += PicShape.RectS(51f, 8f, 4f, 8f, 1f, PicPaint.Solid(if (n <= 0) fill else outline))
        for (i in 0 until 4) s += PicShape.RectS(6f + 11f * i, 5f, 8f, 14f, 1.5f,
            PicPaint.Solid(if (i < n) fill else TokenArgb.withAlpha(t.text or 0xFF000000, 0.18)))
        if (charging) s += PicShape.PathS("M30 2 L18 13 L26 13 L22 22 L35 10 L27 10 Z", PicPaint.Solid(t.text or 0xFF000000), t.card or 0xFF000000, 1.5f)
        return PadPicture(null, PicBox(0f, 0f, 56f, 24f), s, batteryTalk(BATTERY_WORDS[n], charging))
    }
}

/** V2: the face buttons as a diamond, top / left / right / bottom, in a choice's names, the one that confirms ringed. */
object FaceDiamond {
    /** The positions in the diamond's order: X top, Y left, A right, B bottom (ThorButton positions). */
    val POSITIONS = listOf(ThorButton.X, ThorButton.Y, ThorButton.A, ThorButton.B)
    private val PLACES = listOf("top", "left", "right", "bottom")
    /** [sideways]: a single Joy-Con held sideways, its buttons named by where they are (no letters to say). */
    class Diamond(val names: List<String>, val confirm: ThorButton, val sideways: Boolean = false) {
        /** What TalkBack says: "top X, left Y, right A, bottom B; right confirms"; PlayStation's marks by their names
         *  ("top Triangle", ui.FaceMark.spoken: TalkBack read "white up-pointing triangle"); sideways only the places. */
        val talk: String get() {
            val where = PLACES[POSITIONS.indexOf(confirm)]
            if (sideways) return "Buttons named by place; the $where one confirms"
            return PLACES.zip(names).joinToString(", ") { (p, n) -> "$p ${spoken(n)}" } + "; $where confirms"
        }
    }
    /** A name as TalkBack should say it: a PlayStation mark by its name, else the name. */
    fun spoken(name: String): String = name.singleOrNull()?.let { app.wayfinder.ui.FaceMark.ofSymbol(it)?.spoken } ?: name
    fun of(look: PadLook): Diamond = Diamond(POSITIONS.map { Vocab.name(it, look) }, Vocab.menuPos(ThorButton.A, look), look.sideways)
    /** The Thor's style [s] (Names as printed [asPrinted]): its names at AYN's positions for that style. */
    fun thorLook(s: FaceStyle, asPrinted: Boolean): PadLook = Vocab.thorLook(s != FaceStyle.NINTENDO, s == FaceStyle.PLAYSTATION, asPrinted)
    /** A controller's [choice] on [kind] ([base] its own look, [thor] the Thor's style now): its print at the positions the
     *  choice gives (as PadFaceCard words it); like the Thor's: the Thor's positions. */
    fun padLook(choice: FaceChoice, kind: ControllerKind, base: PadLook, thor: FaceStyle): PadLook {
        val style = FaceRules.style(choice, kind) ?: thor
        return base.copy(names = kind.print ?: style, xbox = style.xboxPositions)
    }
}

/** V4: what a Home button of its own does on a tap and on a hold, for each of the three choices ([CtlWords.HOME_ROLES]). */
object HomeRolePicture {
    /** (a tap goes to the game, a hold goes to the game) for role [i]: Home, Game + combos, Game only. */
    fun of(i: Int): Pair<Boolean, Boolean> = when (i) { 0 -> false to false; 1 -> true to false; else -> true to true }
    fun tapWords(i: Int) = if (of(i).first) "to the game" else "goes Home"
    fun holdWords(i: Int) = if (of(i).second) "to the game" else "your combos"
    /** What TalkBack says of the picture. */
    fun talk(home: String, i: Int) = "$home: tap ${tapWords(i)}, hold ${holdWords(i)}"
}

/** V7: what games see — the players left to right, each with the name games list; a controller that plays as the Thor's
 *  drawn inside the Thor's slot; one away kept dim; the page's own slot ringed. Every number is [ExtPadsCtl.playerNo]'s. */
object GamesSeeRules {
    /** [after]: its number once a new order a game waits for is applied (0 = the same; ControllerRules.PlayerNo.after). */
    data class In(val key: String, val name: String, val player: Int, val family: PicFamily, val asThors: Boolean, val away: Boolean,
                  val after: Int = 0)
    data class Slot(val key: String, val name: String, val player: Int, val family: PicFamily, val inside: PicFamily?,
                    val mine: Boolean, val kept: Boolean, val after: Int = 0) {
        /** Its badge, the rows' ("P3 → P2" while an order waits: PadMarkRules.badge); null = no number to say. */
        val badge: String? get() = PadMarkRules.badge(ControllerRules.PlayerNo(player, after))
    }
    /** [thorName] the name games list for the Thor's controller (ExtPadsCtl.copyName), [thorPlayer] its number (0 alone, or
     *  docked: the Thor's row has none then), [thorAfter] its number after a waiting order, [pads] the connected and kept
     *  ones, [current] the page's controller ("thor" or its key; null = none ringed). A pad playing as the Thor's (by its
     *  switch, or docked) is drawn inside the Thor's slot; docked, that slot takes the docked pad's number (step C review:
     *  docked, the strip dropped player 1 and put the Thor's slot last while the rows said "player 1"). */
    fun slots(thorName: String, thorPlayer: Int, pads: List<In>, current: String?, thorAfter: Int = 0): List<Slot> {
        val seated = pads.firstOrNull { it.asThors && !it.away }
        val (no, after) = if (thorPlayer <= 0 && seated != null && seated.player > 0) seated.player to seated.after else thorPlayer to thorAfter
        val thor = Slot(HubPage.THOR, thorName, no, PicFamily.THOR, seated?.family,
            mine = current == HubPage.THOR || (seated != null && current == seated.key), kept = false, after = after)
        val own = pads.filter { it !== seated }.map { Slot(it.key, it.name, it.player, it.family, null, current == it.key, it.away, it.after) }
        return (listOf(thor) + own).sortedWith(compareBy({ if (it.player > 0) it.player else Int.MAX_VALUE }, { if (it.key == HubPage.THOR) 0 else 1 }))
    }
    /** What TalkBack says of the strip. */
    fun talk(slots: List<Slot>): String = "What games see: " + slots.joinToString("; ") { s ->
        listOfNotNull(s.player.takeIf { it > 0 }?.let { "player $it" + (s.after.takeIf { a -> a > 0 && a != it }?.let { a -> ", player $a next" } ?: "") },
            s.name, s.inside?.let { "played by ${it.talk}" }, "kept while it's away".takeIf { s.kept }).joinToString(", ")
    }
}

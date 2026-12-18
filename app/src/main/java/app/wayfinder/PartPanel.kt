package app.wayfinder

/*
 * 1.5-beta3 step G, phase 3 (mockup 7b):
 * the panels of a stick, the triggers, the D-pad, the gyro, a controller's motion aim and a controller's own parts. Level 1
 * says what the part does as pictures, with its one extra row; anything rarer is one row further ("Stick feel ›", "Its
 * click ›", "Directions ›", "More feel ›", "Another button ›"). Same stored values as before: only the pages changed. Pure
 * (PartPanelTest); the views are RemapScreen.kt (StickRows, StickJobRows, DpadPopup, GyroPopup, PadMotionRows) and
 * PartPanels.kt (the part's panel, the rows that open a page), the pictures PartPanelPictures.kt.
 */

/** Level 2 of a part's panel that isn't one of a button's kinds ([BindPick]): a stick's click (the button panel for it), its
 *  feel, the buttons its four directions press; the gyro's More feel; the button a controller's own part becomes. */
enum class PartPage(val word: String) {
    CLICK("Its click"), STICK_FEEL("Stick feel"), DIRECTIONS("Directions"), GYRO_FEEL("More gyro feel"), PART_BUTTON("Another button")
}

object PartPanelRules {
    // ── W3: what the stick does ────────────────────────────────────────────────────────────────────────────────────

    /** A stick's six jobs, in the order of study question 8 (Mouse one press nearer): itself, the mouse, the wheel, a flick
     *  stick, the other stick (b19, GitHub #96), four directions (arrow keys, W A S D or buttons: GitHub D#133). */
    enum class Job { STICK, MOUSE, SCROLL, FLICK, OTHER, DIRECTIONS }

    val JOBS: List<Job> = Job.values().toList()
    /** b3zc (U07): the six jobs in rows of this many (one row of six cut "4 directions" in the top screen's side panel). */
    const val JOB_COLUMNS = 3

    /** The job a stick has now: working as the other stick wins (the stored merge), else its [StickJob.use]. */
    fun jobOf(j: StickJob, merged: Boolean): Job = if (merged) Job.OTHER else when (j.use) {
        StickUse.STICK -> Job.STICK
        StickUse.MOUSE -> Job.MOUSE
        StickUse.SCROLL -> Job.SCROLL
        StickUse.FLICK -> Job.FLICK
        StickUse.KEYS -> Job.DIRECTIONS
    }

    /** The stored use a job writes (null: the other stick, a merge, [PadRemap.withAsOther]). */
    fun useOf(job: Job): StickUse? = when (job) {
        Job.STICK -> StickUse.STICK
        Job.MOUSE -> StickUse.MOUSE
        Job.SCROLL -> StickUse.SCROLL
        Job.FLICK -> StickUse.FLICK
        Job.OTHER -> null
        Job.DIRECTIONS -> StickUse.KEYS
    }

    /** One word under each picture (mockup 7b): "Like left" on the right stick's panel ([side] 1), "Like right" on the left's. */
    fun jobWord(job: Job, side: Int): String = when (job) {
        Job.STICK -> "Stick"
        Job.MOUSE -> "Mouse"
        Job.SCROLL -> "Scroll"
        Job.FLICK -> "Flick"
        Job.OTHER -> if (side == 1) "Like left" else "Like right"
        Job.DIRECTIONS -> "4 directions"
    }

    /** The chosen job's sentence under the pictures (the old cells' captions, said once). The other stick has its own line. */
    fun jobLine(job: Job): String? = when (job) {
        Job.STICK -> "Stick: as usual."
        Job.MOUSE -> "Mouse: the stick moves the pointer."
        Job.SCROLL -> "Scroll: the stick turns the mouse wheel."
        Job.FLICK -> null                                // its own two lines (Full turn, how it turns)
        Job.OTHER -> null                                // the merge line says it
        Job.DIRECTIONS -> "4 directions: arrow keys, W A S D, or four buttons."
    }

    /** The panel's "Now:" (mockup: "Now: Mouse · 5"). [other]: the other stick's name while it works as that one. */
    fun stickNow(j: StickJob, other: String?): String = "Now: " + when {
        other != null -> "like the ${other.lowercase()}"   // the lookup finds the label by its capital (L10n.Catalogue.recased)
        else -> when (j.use) {
            StickUse.STICK -> "as usual"
            StickUse.MOUSE -> "Mouse · ${j.speed}"
            StickUse.SCROLL -> "Scroll · ${j.speed}"
            StickUse.FLICK -> "Flick"
            StickUse.KEYS -> j.buttons?.joinToString(" ") { it.printed } ?: if (j.wasd) "W A S D" else "arrow keys"
        }
    }

    /** "Stick feel ›"'s value (mockup: "usual deadzone · linear"). */
    fun feelWords(s: StickShape, inverted: Boolean, swapped: Boolean): String = listOfNotNull(
        if (s.dead == 0) "usual deadzone" else "deadzone ${s.dead} %",
        "full at ${s.full} %".takeIf { s.full != 100 },
        CURVES[s.curve.coerceIn(0, 2)].lowercase(),   // the lookup finds the label by its capital (L10n.Catalogue.recased)
        "inverted".takeIf { inverted },
        "swapped".takeIf { swapped },
    ).joinToString(" · ")

    /** "Directions ›"'s value: the four buttons in the order up, down, left, right. */
    fun directionsWords(bs: List<ThorButton>): String = bs.joinToString(" ") { it.printed }

    /** The stick's response choices (the engine's curves, fx/wfmap.h wf_shape: t, t², √t). */
    val CURVES = listOf("Linear", "Precise centre", "Fast")
    /** b3zb (gc_words 1.4): each curve explained in place. */
    val CURVE_CAPTIONS = listOf("even", "slow near the middle", "a small push goes far")

    /** A response curve's output for a push [x] (0 to 1), as the engine bends it. */
    fun curve(c: Int, x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return when (c) { 1 -> t * t; 2 -> kotlin.math.sqrt(t); else -> t }
    }

    /** The deadzone ring's radius, a fraction of the stick's circle (the largest choice, 25 %, a third of it: the ring stays
     *  inside, and a bigger one looks bigger). */
    fun deadRing(dead: Int): Float = (dead.coerceIn(0, 30) / 100f) * 1.33f

    /** Where the stick panel's first focus lands: its job choice; back from a page, the row that opened it. */
    enum class StickFirst { JOB, DIRECTIONS, FEEL, CLICK }

    fun stickFirst(back: PartPage?): StickFirst = when (back) {
        PartPage.DIRECTIONS -> StickFirst.DIRECTIONS
        PartPage.STICK_FEEL -> StickFirst.FEEL
        PartPage.CLICK -> StickFirst.CLICK
        else -> StickFirst.JOB
    }

    /** A stick's level 2 title ([stick]: "Right stick"): its feel, its directions. */
    fun stickPageTitle(stick: String, p: PartPage): String = when (p) {
        PartPage.STICK_FEEL -> "$stick feel"
        PartPage.DIRECTIONS -> "$stick directions"
        else -> stick
    }

    /** The click's panel title ("Its click (R3) becomes": study W3). */
    fun clickTitle(click: String): String = "Its click ($click) becomes"

    /** The gyro's button row (W6, one row since the step G review): its listen pill names the button now ("Button: L2 ›",
     *  A listens for any other), the four usual ones follow as badges; TalkBack hears what A does. */
    fun gyroButtonPill(button: String): String = "Button: $button ›"
    fun gyroButtonSpoken(button: String, listening: Boolean): String =
        if (listening) "Press the button for the gyro" else "Button: $button. Press to pick another"

    /** What a stick's panel shows now: the stick's own rows ([PartPage] null, its feel or its directions), or its click's
     *  button panel (the click's level 1 and its kinds' pickers). Every other part shows its button panel. */
    fun showsStick(stick: Boolean, page: PartPage?): Boolean = stick && page != PartPage.CLICK

    /** L1 / R1 on a stick's page (the click's kinds, as the old tabs did from anywhere in its page): they open the click. */
    fun pageForKinds(stick: Boolean, page: PartPage?): PartPage? = if (stick) PartPage.CLICK else page

    // ── W4: the trigger's travel ───────────────────────────────────────────────────────────────────────────────────

    /** The travel bar's line, as (pull, what the game gets), both 0 to 1: nothing before Starts at, all from Full at; with
     *  All-or-nothing, nothing then all at once (a click). */
    fun travel(start: Int, full: Int, digital: Boolean): List<Pair<Float, Float>> {
        if (digital) return listOf(0f to 0f, .5f to 0f, .5f to 1f, 1f to 1f)
        val s = start.coerceIn(0, 99) / 100f
        val f = full.coerceIn(start + 1, 100) / 100f
        return listOf(0f to 0f, s to 0f, f to 1f, 1f to 1f)
    }

    // ── W5: the whole D-pad ────────────────────────────────────────────────────────────────────────────────────────

    /** The three pictures of the whole D-pad (the one stored mode, [DpadWhole]): the D-pad alone; it and the left stick
     *  trading places; the D-pad with the stick moving too. What each draws: the cross, the stick, an arrow between. */
    enum class DpadArrow { NONE, SWAP, ALSO }

    fun dpadArrow(mode: Int): DpadArrow = when (mode) { 1 -> DpadArrow.SWAP; 2 -> DpadArrow.ALSO; else -> DpadArrow.NONE }

    /** The D-pad panel's hint line (mockup W5; the hand's badges are drawn where the words name them). 1.5-beta3 b3zb
     *  (2026-11-29): the whole D-pad steps with [l1] / [r1] (was X), [y] opens its help; X held resets
     *  all four (said on that button's own badge). [y] null: no help line yet (no sheet to open). b3zd W12: joined as the
     *  panel's legend is ([PanelSlotRules.HINT_JOIN], W03): with 3 spaces a side "back" went alone to a 2nd line on the bottom
     *  screen even at the smallest size. */
    fun dpadHint(l1: String, r1: String, y: String?, b: String): String =
        listOfNotNull("◀▶▲▼ change", "$l1 $r1 whole D-pad", y?.let { "$it help" }, "$b back").joinToString(PanelSlotRules.HINT_JOIN)
    /** 1.5-beta3 (O-SA3): the hint line's lines at most. On the bottom screen's narrow panel it was cut ("· ⓑ ba…"); it
     *  wraps there now, and stays one line wherever it fits. b3zc W12: one line, lowered to fit first (it wrapped between
     *  "Y" and "help"): the second line only under the smallest size. */
    const val DPAD_HINT_LINES = 2

    /** b3ze W12: L1 / R1 on the D-pad page ask the whole row for the ring only when the ring is outside it ([ringInRow] false:
     *  from the cross, the row's enter lands on the choice). Inside, the row moves it itself (GlassSegmentedControl's choice
     *  rule); a request on the row from inside goes to Compose 1.6's position pick (from the row's top left, the focus scale
     *  counted), not to the choice: the ring went back to "Swapped" while the check moved. */
    fun dpadStepAsksTheRow(ringInRow: Boolean): Boolean = !ringInRow

    /** 1.5-beta4 (R6, H18 b): the title line "The whole D-pad · L1 R1" folds into the hint line (which already says
     *  "L1 R1 whole D-pad") when the panel has no room for it with the row ([dpadRowBring]'s first tier: [titlePx] + [rowPx]
     *  + [wide] each side within [viewPx]): the top screen's side panel, where it was scrolled out of view whenever the ring
     *  was in the row. Not measured yet (0): it stays. Decided once a page opening (RemapScreen keeps it folded): without the
     *  title the page may fit again, and it would come and go. b4c device pass (R6): only [beside] the drawing (the
     *  top screen's side panel, PanelHost.SIDE); the bottom screen's panel keeps its title (the release checklist's R6 row),
     *  [dpadRowBring] keeps it in view there when it can. Pure. */
    fun dpadTitleFolds(rowPx: Int, titlePx: Int, viewPx: Int, wide: Float, beside: Boolean): Boolean =
        beside && viewPx > 0 && rowPx > 0 && titlePx > 0 && titlePx + rowPx + 2 * wide > viewPx

    /** b3zf W12: the part of the page brought into view with the whole row, from its top to its bottom, in px from the row's
     *  top ([rowPx] tall; [titlePx]: its title line and the gap above the row). With room past both 16 dp edge fades ([wide]
     *  each side, FOCUS_VIEW_MARGIN): the title and the row, else the row alone. Not even that (the top screen's side panel,
     *  b3ze: the row's own margin went to 0 and the page stopped wherever the option's own bring left it, "stick too" under
     *  the bottom fade): exactly the view's height ([viewPx]), ending [narrow] (the fade's 16 dp, whole px) below the row, so
     *  every L1 / R1 stops the page at the same place with the row's bottom clear. Not measured yet (0): the row and [wide].
     *  (b4c device pass, R6) A shown title ([titlePx] > 0; a folded one is passed as 0) with no room for both wide margins,
     *  but room for the fade's [narrow] each side: the title and the row, the title [narrow] or more under the view's top,
     *  the row's bottom up to [wide] clear of it (at least [narrow], as the last tier). The bottom screen's panel: its title
     *  stays in view with the ring in the row. Pure. */
    fun dpadRowBring(rowPx: Int, titlePx: Int, viewPx: Int, wide: Float, narrow: Int): Pair<Float, Float> = when {
        viewPx <= 0 || rowPx <= 0 -> -wide to rowPx + wide
        titlePx + rowPx + 2 * wide <= viewPx -> -(titlePx + wide) to rowPx + wide
        titlePx > 0 && titlePx + rowPx + 2 * narrow <= viewPx -> {
            val left = viewPx - titlePx - rowPx
            val below = minOf(wide, (left - narrow).toFloat())
            -(titlePx + left - below) to rowPx + below
        }
        rowPx + 2 * wide <= viewPx -> -wide to rowPx + wide
        else -> {
            val below = minOf(narrow, viewPx - rowPx).coerceAtLeast(0)
            (rowPx + below - viewPx).toFloat() to (rowPx + below).toFloat()
        }
    }

    /** 1.5-beta3 (O-SA3): an arm of the cross, in dp: its side padding and the gap between its arrow and its words (were 8
     *  and 6). On the bottom screen (2.3 px a dp) a side arm is about 186 px wide, and "← as usual" read "← as us…": the
     *  side arrows are wider than ↑ and ↓ (about 29 px against 17), and the words were 4 px short ([dirArmRoom]). */
    const val DIR_ARM_PAD_DP = 6
    const val DIR_ARM_GAP_DP = 4

    /** The room an arm [armPx] wide (at [density] px a dp) leaves its arrow and its words, in px. */
    fun dirArmRoom(armPx: Float, density: Float): Float = armPx - (2 * DIR_ARM_PAD_DP + DIR_ARM_GAP_DP) * density

    // ── W6: the gyro ───────────────────────────────────────────────────────────────────────────────────────────────

    /** "When it works" in one word or two under each picture (mockup 7b); the chosen one's sentence says it whole. */
    fun whenWord(o: GyroOn): String = when (o) {
        // b3zb (gc_words 1.6): plainer; its sentence already says "a light pull"
        GyroOn.ALWAYS -> "Always"
        GyroOn.HOLD -> "While held"
        GyroOn.TOGGLE -> "Press on/off"
        GyroOn.OFF_WHILE_HOLD -> "Off while held"
        GyroOn.TRIGGER_FULL -> "Full pull"
        GyroOn.TRIGGER_HALF -> "Light pull"
        GyroOn.TOUCH -> "Touching screen"
    }

    /** Steadiness (hand shake) as four pictures: a shaky line calming down. */
    val STEADY = listOf("Off", "Light", "Strong", "Most")

    /** How much a steadiness picture's line still shakes (0 to 1). */
    fun shake(level: Int): Float = when (level.coerceIn(0, 3)) { 0 -> 1f; 1 -> .55f; 2 -> .25f; else -> 0f }

    /** "More feel ›"'s value (mockup: "still zone off"): up / down speed when it isn't the usual, the still zone. */
    fun gyroFeelWords(g: GyroSettings): String = listOfNotNull(
        "up / down ×${"%.1f".format(java.util.Locale.ROOT, g.vScale)}".takeIf { g.vScale != 1f && g.mode != GyroMode.LEFT_STICK },
        "inverted".takeIf { g.invertY && g.mode != GyroMode.LEFT_STICK },
        g.axis.label.lowercase().takeIf { g.axis != GyroAxis.BOTH },   // the lookup finds the label by its capital (L10n.Catalogue.recased)
        // 1.5.1: the game's stick curve, stick modes only, when it isn't off
        "curve ${GyroSettings.CURVES[g.curve.coerceIn(0, 2)].lowercase()}".takeIf { g.curve != 0 && g.mode != GyroMode.MOUSE },   // the lookup finds the label by its capital (L10n.Catalogue.recased)
        if (g.stillZone == 0) "still zone off" else "still zone ${g.stillZone} °/s",
    ).joinToString(" · ")

    /** The live line (the panel's dot): working, or what it waits for. */
    fun liveWords(on: Boolean, g: GyroSettings): String =
        if (on) "Working: move the Thor" else "Waiting for ${if (g.on.usesButton) g.button.label else "the gyro"}"

    /** The gyro's level 2 title. */
    const val GYRO_FEEL_TITLE = "More gyro feel"

    /** Where the gyro panel's first focus lands: What it moves; back from More feel, its row. */
    fun gyroFirstOnFeel(back: PartPage?): Boolean = back == PartPage.GYRO_FEEL

    // ── W7: a controller's motion aim ──────────────────────────────────────────────────────────────────────────────

    /** The motion aim's direction cells (the stored low two bits): normal, left-right reversed, up-down reversed, both. */
    fun reversed(flags: Int): Pair<Boolean, Boolean> = ((flags and 1) != 0) to ((flags and 2) != 0)

    // ── W8: a controller's own part ────────────────────────────────────────────────────────────────────────────────

    /** What a controller's own part (SL, SR, a Home given to the game) can become, as its panel's first choice. */
    enum class PartChoice { ITSELF, BUTTON, NOTHING, OTHER_PART }

    /** The choice its stored value is ([PadRemap.part]: null itself, 0xffff nothing, a button's code, else another part's). */
    fun partChoice(cur: Int?): PartChoice = when {
        cur == null -> PartChoice.ITSELF
        cur == 0xffff -> PartChoice.NOTHING
        PadRemap.BY_CODE[cur] != null -> PartChoice.BUTTON
        else -> PartChoice.OTHER_PART
    }

    /** The button it becomes, when it is one. */
    fun partButton(cur: Int?): ThorButton? = cur?.let { PadRemap.BY_CODE[it] }

    /** A part fires as the old rows offered (stored 0 normally, 1 turbo, 2 toggle): One press, Rapid, Stays on. */
    val PART_FIRES = listOf(Fire.NORMAL, Fire.TURBO, Fire.TOGGLE)

    fun partFireIndex(f: Fire?): Int = when (f) { Fire.TURBO -> 1; Fire.TOGGLE -> 2; else -> 0 }

    /** The panel's title ("SR becomes") and its level 2. */
    fun partTitle(part: String): String = "$part becomes"
    fun partPickTitle(part: String): String = "$part becomes another button"

    /** The badges a part may become: the Thor's buttons and the D-pad ([PadRemap.OUTPUTS]), laid flat as the button panel's. */
    fun partBadges(): List<List<Pair<ThorButton, Int>>> =
        ButtonPanelRules.BADGE_ROWS.map { r -> r.filter { it.first in PadRemap.OUTPUTS } }.filter { it.isNotEmpty() }
}

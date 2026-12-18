package app.wayfinder

/*
 * 1.5-beta3 step G, phase 2 (W2, G2, G3, G4, W2a to W2f): a
 * button's panel. Level 1 says what the button becomes: "Press the new button", the six kinds as pictures (Button, Key,
 * Mouse, Touch, Action, Macro; L1 / R1 step through them as the old tabs did), how it fires as five timing pictures, and
 * on L2 / R2 a "Trigger feel" row. Level 2 is one kind's picker (or the trigger feel); level 3 only a macro's "+ Key".
 * Same stored values as before: only the pages changed. Pure (ButtonPanelTest); the views are ButtonPickers.kt and
 * ButtonPanelPictures.kt, the host RemapScreen.kt's BindPopup.
 */

/** Level 2 of a button's panel: one kind's picker (the first six, the kind strip's order), or Trigger feel (L2 / R2). */
enum class BindPick(val word: String) {
    BUTTON("Button"), KEY("Key"), MOUSE("Mouse"), TOUCH("Touch"), ACTION("Action"), MACRO("Macro"), TRIGGER_FEEL("Trigger feel");

    /** One of the six kinds a button can become (the strip), not a feel page. */
    val isKind: Boolean get() = this != TRIGGER_FEEL
}

object ButtonPanelRules {
    /** The kind strip, in its order (study G2). */
    val KINDS: List<BindPick> = BindPick.values().filter { it.isKind }

    /** The kind a target is (the strip's filled picture): a button or several, Nothing and Android Back are the Button
     *  picker's; a key or several the keyboard's; Back is the one action the Button picker offers (the Action picker
     *  leaves it out, as before). Nothing set: the button as usual, a Button. */
    fun kindOf(t: RemapTarget?): BindPick = when (t) {
        null, RemapTarget.None, RemapTarget.Guide, is RemapTarget.Button, is RemapTarget.Buttons -> BindPick.BUTTON
        is RemapTarget.Key, is RemapTarget.Keys -> BindPick.KEY
        is RemapTarget.Mouse -> BindPick.MOUSE
        is RemapTarget.Touch -> BindPick.TOUCH
        is RemapTarget.Action -> if (t.a == ThorAction.BACK) BindPick.BUTTON else BindPick.ACTION
        is RemapTarget.Macro -> BindPick.MACRO
    }

    /** L1 / R1 in the panel: the previous / next kind's picker, wrapping (the old tabs' keys). From the panel itself (or
     *  Trigger feel) the step starts at the kind the button is now: from a plain button R1 opens Key, L1 Macro. */
    fun step(open: BindPick?, cur: RemapTarget?, forward: Boolean): BindPick {
        val from = open?.takeIf { it.isKind } ?: kindOf(cur)
        val i = KINDS.indexOf(from)
        return KINDS[(i + if (forward) 1 else KINDS.size - 1) % KINDS.size]
    }

    /** What the panel edits (the slot strip's choice): the button's press, its 2nd job (Hold / Twice), or its job with the
     *  Shift button held. The same reading as before (BindPopup's). */
    fun edited(r: PadRemap, src: ThorButton, slot: Int): RemapTarget? {
        val fire = r.fire[src] ?: Fire.NORMAL
        val shiftBtn = r.shift?.takeIf { it != src && !src.isDpad }
        return when {
            shiftBtn != null && slot == 2 -> r.shifted[src]
            fire.hasAlt && slot == 1 -> r.alt[src]
            else -> r.buttons[src]
        }
    }

    /** A picker's title (the study's words; the strip's one word is the kind). [part]: the button's name in the tab's names,
     *  two words at most ([pickerPart]): every title then stays within 5 words (step G review fix: "D-pad down does a
     *  Wayfinder action" and "Its click (R3) becomes a mouse button" were 6 and 7). */
    fun pickerTitle(part: String, p: BindPick): String = when (p) {
        BindPick.BUTTON -> "$part becomes another button"
        BindPick.KEY -> "$part becomes a key"
        BindPick.MOUSE -> "$part: a mouse button"
        BindPick.TOUCH -> "$part touches the screen"
        BindPick.ACTION -> "$part: a Wayfinder action"
        BindPick.MACRO -> "$part plays a macro"
        BindPick.TRIGGER_FEEL -> "Trigger feel"                 // b3zb: as the row
    }

    /** The name a button's titles use: a stick's click is "R3 click" (its panel's own title keeps "Its click (R3) becomes"),
     *  a D-pad direction "D-pad down", any other button its name ([title]). Step G review fix (titles within 5 words). */
    fun pickerPart(stick: Boolean, click: String, title: String): String = if (stick) "$click click" else title

    /** What a button does now, its fire with it (mockup 7b "Now: B · Rapid"; step G review fix: the panel's "Now" left the
     *  fire out, and a button only set to rapid read "as usual"). [job]: what it becomes ([RemapTarget.short]), null = as
     *  usual; [fire]: how it fires, null or One press = said nothing. The D-pad's arms say it the same way. */
    fun nowWords(job: String?, fire: Fire?): String {
        val f = fire?.takeIf { it != Fire.NORMAL }
        return when {
            job == null && f != null -> f.word.replaceFirstChar { it.uppercase() }   // a sentence start the lookup re-cases ("Rapid")
            job == null -> "as usual"
            f != null -> "$job · ${f.word}"
            else -> job
        }
    }

    /** The panel's title while it edits the job with the Shift button ([shift]) held: "X (Select held)", the slot's own words
     *  (step G review fix: "X with Select held" went over 5 words with a sideways Joy-Con's two-word names). */
    fun shiftTitle(part: String, shift: String): String = "$part ($shift held)"

    /** The panel's title while it edits a 2nd job ([f] Hold: 2nd or Twice: 2nd). */
    fun altTitle(part: String, f: Fire): String = if (f == Fire.LONG) "$part held" else "$part pressed twice"

    /** The slot strip's words (mockup W2: "Press: B", "Hold: Map", "Select held: -"). [job]: what that slot does now. */
    fun slotWords(slot: Int, fire: Fire, shiftName: String?, job: String): String = when (slot) {
        0 -> "Press: $job"
        // 1.5.1 (D#128): whole texts ("{1}: {2}" alone has no words to translate); only the 2nd jobs' fires come here
        1 -> when (fire) {
            Fire.DOUBLE -> "Twice: $job"
            Fire.LONG -> "Hold: $job"
            else -> "${fire.word.replaceFirstChar { it.uppercase() }}: $job"
        }
        else -> "$shiftName held: $job"
    }

    /** Over the drawing on the top screen (the wide slot): a keyboard needs the width, the Key picker's and a macro's
     *  "+ Key" (study W2b, W2f level 3). */
    fun wide(open: BindPick?, macroKey: Boolean): Boolean = open == BindPick.KEY || (open == BindPick.MACRO && macroKey)

    /** Where the panel's first focus lands: its first row; back from a kind's picker, the kind strip (on the kind the button
     *  is now); back from Trigger feel, its row (B goes back one level and the focus with it). */
    enum class First { LISTEN, STICK, STRIP, TRIGGERS }

    fun firstAt(back: BindPick?, stick: Boolean): First = when {
        back == BindPick.TRIGGER_FEEL -> First.TRIGGERS
        back != null -> First.STRIP
        stick -> First.STICK
        else -> First.LISTEN
    }

    /** 1.5-beta3 step M (polish): the gap (dp) between the button panel's rows (was 8; with the one-line picture rows the
     *  panel fits the top screen's side slot). */
    const val ROW_GAP_DP = 6

    // ── G3: the fire pictures ─────────────────────────────────────────────────────────────────────────────────────

    /** A fire picture's line, as points in a unit box (x 0 to 1 left to right; y 1 = released, 0 = pressed): one pulse,
     *  a pulse train, a step held on, a long press, two presses. Hold: 2nd and Twice: 2nd carry a small "2" ([second]). */
    fun wave(f: Fire): List<Pair<Float, Float>> {
        fun pulses(vararg at: Pair<Float, Float>): List<Pair<Float, Float>> =
            listOf(0f to 1f) + at.flatMap { (a, b) -> listOf(a to 1f, a to 0f, b to 0f, b to 1f) } + listOf(1f to 1f)
        return when (f) {
            Fire.NORMAL -> pulses(.32f to .58f)
            Fire.TURBO -> pulses(.1f to .2f, .28f to .38f, .46f to .56f, .64f to .74f)
            Fire.TOGGLE -> pulses(.14f to .86f)
            Fire.LONG -> pulses(.14f to .7f)
            Fire.DOUBLE -> pulses(.12f to .26f, .36f to .5f)
        }
    }

    /** The "2" of a fire that gives the button a 2nd job. */
    fun second(f: Fire): Boolean = f.hasAlt

    // ── G4: the badge picker ──────────────────────────────────────────────────────────────────────────────────────

    /** The badge picker's columns (a controller laid flat: shoulders on top, Select / Start, the left stick, the D-pad's
     *  cross, the face diamond, the right stick). */
    const val BADGE_COLUMNS = 9

    /** Its rows: each button with its first column. The face positions are the drawing's (X top, Y left, A right, B bottom:
     *  ThorButton names the place), named and coloured as the tab's controller prints them. */
    val BADGE_ROWS: List<List<Pair<ThorButton, Int>>> = listOf(
        listOf(ThorButton.L2 to 0, ThorButton.L1 to 1, ThorButton.R1 to 7, ThorButton.R2 to 8),
        listOf(ThorButton.SELECT to 0, ThorButton.START to 7),
        listOf(ThorButton.UP to 2, ThorButton.X to 6),
        listOf(ThorButton.L3 to 0, ThorButton.LEFT to 1, ThorButton.RIGHT to 3, ThorButton.Y to 5, ThorButton.A to 7, ThorButton.R3 to 8),
        listOf(ThorButton.DOWN to 2, ThorButton.B to 6),
    )

    /** Select and Start take two columns (their words), the rest one. */
    fun badgeSpan(b: ThorButton): Int = if (b == ThorButton.SELECT || b == ThorButton.START) 2 else 1

    /** One row as the view lays it out, left to right: a button and its columns, or an empty column (null, 1). */
    fun badgeSlots(row: List<Pair<ThorButton, Int>>): List<Pair<ThorButton?, Int>> {
        val out = ArrayList<Pair<ThorButton?, Int>>()
        var col = 0
        for ((b, at) in row.sortedBy { it.second }) {
            while (col < at) { out += null to 1; col++ }
            out += b to badgeSpan(b); col += badgeSpan(b)
        }
        while (col < BADGE_COLUMNS) { out += null to 1; col++ }
        return out
    }

    // ── W2c: the mouse picker ─────────────────────────────────────────────────────────────────────────────────────

    /** The mouse's choices as a mouse reads, left to right then the wheel: Left, Middle, Right, Wheel up, Wheel down (the
     *  stored numbers, [RemapTarget.MOUSE_NAMES]' order: 0 left, 1 right, 2 middle, 3 up, 4 down). */
    val MOUSE_ORDER: List<Int> = listOf(0, 2, 1, 3, 4)

    /** What a mouse picture lights: a button (left / middle / right) or the wheel with its way. */
    enum class MousePart { LEFT, MIDDLE, RIGHT, WHEEL_UP, WHEEL_DOWN }

    fun mousePart(b: Int): MousePart = when (b) {
        0 -> MousePart.LEFT; 1 -> MousePart.RIGHT; 2 -> MousePart.MIDDLE; 3 -> MousePart.WHEEL_UP; else -> MousePart.WHEEL_DOWN
    }

    // ── W2d: the touch picker ─────────────────────────────────────────────────────────────────────────────────────

    /** Where the spot sits on the small copy of the game's screen (fractions of its width and height). */
    fun spot(t: RemapTarget.Touch): Pair<Float, Float> = (t.x / 1000f).coerceIn(0f, 1f) to (t.y / 1000f).coerceIn(0f, 1f)
}

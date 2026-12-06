package app.wayfinder.keyboard

/**
 * 1.5-beta3 (step K): a composing engine of Wayfinder Keyboard, one per language that needs
 * one (F11 Japanese: [RomajiKana]; F12 Chinese: pinyin). The letters typed go into a buffer that lives in the KEYBOARD,
 * not in the app's field: the candidates row shows what it can become, and a pick sends finished text with the field's
 * plain commit ([KeySink.commit]), the path every app already handles. Nothing here touches Android (JVM tests).
 *
 * Nothing typed is stored or learned: the buffer is gone once it is sent.
 */
interface Composer {
    /** [ch] goes into the buffer. False = not for this engine (a digit, a symbol): the caller sends the buffer as typed,
     *  then types [ch] as usual. */
    fun type(ch: String): Boolean
    /** Deletes the last thing typed into the buffer. False = the buffer is empty: the normal Backspace runs. */
    fun backspace(): Boolean
    /** What the strip shows while composing (kana as typed, the letters not yet a kana kept as letters). */
    val shown: String
    /** What the buffer can become, the most likely first; each one uses the first [Cand.consumes] characters of the
     *  buffer's reading, the rest stays composing (a sentence is converted piece by piece). */
    fun candidates(max: Int = 50): List<Cand>
    /** The text to send for [c]; the part of the buffer it did not use stays. */
    fun pick(c: Cand): String
    /** The buffer as typed (kana for Japanese), for "send it as it is": the caller then [clear]s. */
    fun raw(): String
    fun clear()
    /** Space (Y) converts: the first press lights the first candidate, each next one the next (Japanese). False: Space
     *  sends the lit candidate, the first one lit from the start (Chinese). */
    val spaceConverts: Boolean
    val isEmpty: Boolean get() = shown.isEmpty()
    /** 1.5-beta4 (Korean, D#158): text the last [type] finished (the syllable before the one just begun), read once: the
     *  caller sends it to the field right after [type]. Japanese and Chinese finish text only by a pick: never any. */
    fun sent(): String = ""
    /** 1.5-beta4 (Korean): Space and Enter send the buffer as typed, then act as usual (a space; the field's action, Send
     *  sends). False: Japanese's and Chinese's rules (Space converts or puts the lit one in, Enter sends no Enter). */
    val passThrough: Boolean get() = false
    /** 1.5-beta4 (Korean): the engine has candidates to choose from: the candidates row is a stop for the controller and
     *  L1 / R1 move its lit one. False (Korean): L1 / R1 jump a word (the buffer sent first) and Up goes to the bar. */
    val offersCandidates: Boolean get() = true
}

/** One thing the buffer can become: [text], using the first [consumes] characters of the buffer's reading. */
data class Cand(val text: String, val consumes: Int)

/** Step K: the composing engines by [KbLayout.engine] id, and their rules that need no Android (ComposerTest). */
object Composers {
    const val JA = "ja-romaji"
    /** Step K part 2 (F12): Chinese (Simplified) typed in pinyin ([Pinyin]). */
    const val ZH = "zh-pinyin"
    /** 1.5-beta4 (D#158): Korean on the 2-set layout ([Hangul2Set]), no data. */
    const val KO = "ko-2set"

    /** The engine of a layout ([KbLayout.engine]); null = a plain layout (every one of the 17 before step K). */
    fun of(engine: String?): Composer? = when (engine) {
        JA -> RomajiKana { ImeData.ja() }
        ZH -> Pinyin { ImeData.zh() }
        KO -> Hangul2Set()
        else -> null
    }

    /** A field the engine types into: text, not a password of any kind (a PIN, a web or a visible password: the letters
     *  go straight in, by design), not numbers, a phone, a date. A box with no input type (a game's or a
     *  terminal's own view) gets the letters straight in too. */
    fun composes(inputType: Int?): Boolean {
        val t = inputType ?: return false
        if ((t and android.text.InputType.TYPE_MASK_CLASS) != android.text.InputType.TYPE_CLASS_TEXT) return false
        val v = t and android.text.InputType.TYPE_MASK_VARIATION
        return v != android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            v != android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            v != android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    }

    /** The number row's digit [d] while composing: the candidate it picks (1 to 9 = the first nine; the usual Chinese IME
     *  habit), or -1 (0, or no such candidate: the digit is typed as usual). */
    fun digitPick(d: Char, count: Int): Int = if (d in '1'..'9' && d - '1' < count) d - '1' else -1

    /** The lit candidate after a step of [delta] (L1 / R1, Y on Japanese) from [index] over [count]: -1 = the composing box
     *  (what was typed) when [fromNone] (Japanese: nothing converted yet), else 0 is the lowest. [wrap]: Y's steps go round
     *  (past the last, back to what was typed); L1 / R1 stop at the ends. */
    fun step(index: Int, delta: Int, count: Int, fromNone: Boolean, wrap: Boolean): Int {
        if (count <= 0) return -1
        val lowest = if (fromNone) -1 else 0
        val n = index + delta
        if (!wrap) return n.coerceIn(lowest, count - 1)
        val span = count - lowest
        return ((n - lowest) % span + span) % span + lowest
    }
}

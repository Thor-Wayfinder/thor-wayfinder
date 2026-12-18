package app.wayfinder.keyboard

import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/** Where the keyboard's output goes (the IME's InputConnection: [FieldSink], 1.5-beta2 (GitHub #129): never asked on the
 *  main thread). */
interface KeySink {
    fun commit(text: String)
    fun deleteBackward()
    fun enter()
    fun moveCursor(delta: Int)
    /** Should the next letter be capitalised (sentence start, per the field's caps mode)? */
    fun autoCapitalize(): Boolean
    fun textBeforeCursor(n: Int): String
    /** b18p (GitHub #108): [autoCapitalize]'s answer, handed to [answer] — at once here. A sink that asks its field off the
     *  main thread answers later, on the main thread. */
    fun capsLater(answer: (Boolean) -> Unit) = answer(autoCapitalize())
    /** b18p (#108): a space, with the double-space rule ([KeyboardRules.doubleSpace]: "word␣" + space → "word. "). A sink
     *  that asks its field off the main thread does it there. */
    fun space() {
        if (KeyboardRules.doubleSpace(textBeforeCursor(2))) { deleteBackward(); commit(". ") } else commit(" ")
    }
    /** 1.5-beta2 (GitHub #129, review): the field has not had all that was sent or asked yet (a held Backspace waits for it,
     *  [KeyboardController.repeatReady]). A sink that sends at once is never busy. */
    fun busy(): Boolean = false
    /** fix round b4h (D#158): the next cursor key (a word jump, an arrow) waits until the field has taken
     *  the text just sent: a field that applies its text a frame later (Wayfinder's own Search, a Compose box) moved its
     *  cursor on the old text, so L1 after a Korean syllable sent it but didn't jump. A sink that sends at once: nothing. */
    fun settle() {}
    /** 1.5-beta4 (batch 7, swipe typing): a glided [word], a space before it when [spaceFirst] (the last thing typed was a
     *  glide) or when the text before the cursor wants one ([KeyboardRules.glideSpace]). A sink that asks its field off the
     *  main thread reads it there. */
    fun glide(word: String, spaceFirst: Boolean) {
        commit(if (KeyboardRules.glideSpace(textBeforeCursor(1), spaceFirst)) " $word" else word)
    }
    /** fix round b4i (review): a glided word's capital when its space comes first: the text before the cursor ends a
     *  sentence with no space after it ("hello." + a glide = "hello. World"; [KeyboardRules.sentenceEnd]) in a box that
     *  wants sentence capitals. [answer] here at once; a sink that asks its field off the main thread answers later, on
     *  the main thread. */
    fun glideCapsLater(answer: (Boolean) -> Unit) = answer(autoCapitalize() && KeyboardRules.sentenceEnd(textBeforeCursor(1)))
    /** Swipe typing: the glided word [old] becomes [text] (another word picked in the top bar; "" = Backspace right after a
     *  glide), only while the text before the cursor still ends with [old]. Else [text] is typed where the cursor is (an
     *  empty [text]: one character back, as Backspace). */
    fun replaceLast(old: String, text: String) {
        if (old.isNotEmpty() && textBeforeCursor(old.length) == old) {
            repeat(old.codePointCount(0, old.length)) { deleteBackward() }
            if (text.isNotEmpty()) commit(text)
        } else if (text.isEmpty()) deleteBackward() else commit(text)
    }
}

/** 1.5.1 (kb, GitHub #160): [CLIP_ITEM] / [CLIP_DELETE] = a copied text of the clipboard page and its delete key ([KeySpec.text]
 *  carries the text). */
enum class KeyKind { CHAR, SHIFT, BACKSPACE, SPACE, ENTER, GLOBE, TO_SYMBOLS, TO_SYMBOLS_2, TO_LETTERS, CLIPBOARD, TO_EMOJI, EMOJI_NEXT,
    CLIP_ITEM, CLIP_DELETE }

data class KeySpec(val kind: KeyKind, val text: String = "", val weight: Float = 1f)

enum class Shift { OFF, ONCE, LOCKED }
/** 1.5.1 (kb, GitHub #160): [CLIPBOARD] = the last copied texts as a page of their own (was a strip in the top bar). */
enum class Page { LETTERS, SYMBOLS, SYMBOLS_2, EMOJI, CLIPBOARD }

/** b18n (N3-ui 1): the top bar's buttons, in their order on it — the controller lights them as it lights keys
 *  ([KeyboardController.BAR]). */
enum class BarKey { BUTTONS, MOVE, HIDE }

/** How the Enter key looks/acts for the current field. */
enum class EnterAction { NEWLINE, GO, SEARCH, SEND, NEXT, DONE }

/**
 * The field's own Enter, as other Android keyboards read it: only IME_FLAG_NO_ENTER_ACTION means "a new line".
 * A multi-line field may still ask for an action — a Compose search box that isn't singleLine says MULTI_LINE +
 * Search, Gboard shows Search, and ours typed a new line (build 18, GitHub #94). TextView multi-line fields set
 * the flag themselves, so they still get the new line.
 */
internal fun enterActionOf(imeOptions: Int): EnterAction =
    if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) EnterAction.NEWLINE
    else when (imeOptions and EditorInfo.IME_MASK_ACTION) {
        EditorInfo.IME_ACTION_GO -> EnterAction.GO
        EditorInfo.IME_ACTION_SEARCH -> EnterAction.SEARCH
        EditorInfo.IME_ACTION_SEND -> EnterAction.SEND
        EditorInfo.IME_ACTION_NEXT -> EnterAction.NEXT
        EditorInfo.IME_ACTION_DONE -> EnterAction.DONE
        else -> EnterAction.NEWLINE
    }

/**
 * The keyboard's state and behaviour, shared by every host (the IME window on the
 * same screen, or the overlay on the other screen). Compose reads the state directly.
 *
 * Controller (big-picture style): left stick = pick a key, D-pad = text cursor,
 * A = press, B = close, X = backspace, Y = space, L2 = shift, R2 = symbols,
 * L1/R1 = jump a word, Start = enter, Select = next language.
 * Holding A on a key opens its accents (then left/right + A picks one).
 * 1.5-beta2 (Q2, GitHub D#127): L2 held = Shift held ([shiftDown] / [shiftUp]); a tap is Shift as before.
 */
class KeyboardController(private val sink: () -> KeySink?) {

    var layouts by mutableStateOf(listOf(ALL_LAYOUTS.first()))
        private set
    var layoutIndex by mutableIntStateOf(0)
        private set
    val layout: KbLayout get() = layouts[layoutIndex.coerceIn(0, layouts.lastIndex)]

    var page by mutableStateOf(Page.LETTERS)
        private set
    var shift by mutableStateOf(Shift.OFF)
        private set
    /** 1.3.2 (GitHub #48): which emoji group the emoji page shows. */
    var emojiGroup by mutableIntStateOf(0)
        private set
    var enterAction by mutableStateOf(EnterAction.NEWLINE)

    /** Controller highlight (row, col) — null until the controller is used. Row [BAR]: the top bar's button col ([barKeys]). */
    var focus by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    companion object {
        /**
         * b18n (N3-ui 1, b18v #9): [focus]'s row for the top bar. Up from the top key row lights its buttons — Buttons, the move
         * button, the hide button ([barKeys]) — ←/→ steps along them, Down comes back to the key it left, A presses the lit
         * one ([onBar]). "Move up" / "Move down" has no button of its own (the legend has L3, the hide button B): the picker
         * stopped at the top key row and it couldn't be reached with the controller.
         */
        const val BAR = -1
        /** 1.5-beta3 (step K): [focus]'s row for the candidates row, while composing: Up from the top key row
         *  lights it first (←/→ = the lit candidate, A puts it in), Up again the bar's buttons, Down back to the key it left. */
        const val CANDS = -2
        /** 1.5.1 (kb, device pass 2026-12-13): the row kept for A ([armed], the #61 moves) when the copied text A went down on
         *  left the list before A came up ([followClips]): that A types nothing, never the text that slid into its row. */
        const val GONE = -3
    }
    /** The top bar shows its move button (another screen is there) — the host says, as it draws the bar. */
    var canMove: () -> Boolean = { false }
    /** A lit bar button pressed with A: the host does what its tap does (the legend: [toggleHelp] here). */
    var onBar: ((BarKey) -> Unit)? = null
    /** 1.5-beta2 (Q7, GitHub D#125 / #106): Keyboard's "Number row above the letters" is on — the host says
     *  ([KeyboardSettings.numberRow]). */
    var numberRowOn: () -> Boolean = { false }
    /** Q7: the letters page has the number row as its row 0 (its letters start at row 1). The other pages never: the
     *  symbols page's top row already is the digits. */
    fun numberRowShown(): Boolean = page == Page.LETTERS && numberRowOn()
    /** The top bar's buttons, in their order on it. */
    fun barKeys(): List<BarKey> = if (canMove()) listOf(BarKey.BUTTONS, BarKey.MOVE, BarKey.HIDE) else listOf(BarKey.BUTTONS, BarKey.HIDE)
    /** The lit bar button; null = a key (or nothing) is lit. */
    fun focusedBar(): BarKey? = focus?.takeIf { it.first == BAR }?.let { barKeys().getOrNull(it.second) }
    /** The column of the top key row Up left for the bar — Down comes back to it. */
    private var barFrom = 0
    private fun pressBar(k: BarKey) { if (k == BarKey.BUTTONS) toggleHelp() else onBar?.invoke(k) }
    /** Open long-press popup: the key and its options, and the highlighted option. */
    var popup by mutableStateOf<Pair<KeySpec, List<String>>?>(null)
        private set
    var popupIndex by mutableIntStateOf(0)
        private set

    /** The controller is being used → keys show their button badges. */
    var padActive by mutableStateOf(false)
        private set
    /** The controls legend is open (the Buttons key, or L3). */
    var helpOpen by mutableStateOf(false)
        private set

    fun notePad() { padActive = true }
    fun toggleHelp() { helpOpen = !helpOpen }

    /** Bumped on every edit so hosts can refresh their text preview. */
    var edits by mutableIntStateOf(0)
        private set

    fun setLayouts(ids: List<String>, currentId: String?) {
        val list = ids.mapNotNull { layoutById(it) }.ifEmpty { listOf(ALL_LAYOUTS.first()) }
        val was = layout
        layouts = list
        layoutIndex = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        // step K: the data of an engine no layout uses any more is let go
        ImeData.keep(list.mapNotNull { it.engine }.toSet())
        engineFollowsLayout()
        if (layout.id != was.id) shiftFollowsLayout(was.cased)              // 1.5-beta4 (Korean, review): as at the globe
        if (layout.id != was.id) endGlide()                                 // swipe
    }

    // ── 1.5-beta3 (step K): the composing engine ─────────────────────────────────────
    /** The current layout's engine ([KbLayout.engine]), or null. The buffer lives here, not in the field. */
    var composer: Composer? = null
        private set
    private var composerEngine: String? = null
    /** What is being composed ([Composer.shown]), "" = nothing: the candidates row shows only then. */
    var composing by mutableStateOf("")
        private set
    /** What it can become ([Composer.candidates]). */
    var cands by mutableStateOf<List<Cand>>(emptyList())
        private set
    /** The lit candidate; -1 = the composing box (what was typed: Japanese before Space converts). */
    var candIndex by mutableIntStateOf(-1)
        private set
    /** The field takes composing ([Composers.composes]: not a password, not numbers): the host says at each field's start.
     *  Off, the letters go straight in, as on any other layout. */
    var composeAllowed by mutableStateOf(true)
    /** The engine in use for this field, or null (none, or the field doesn't compose). */
    private fun engine(): Composer? = composer?.takeIf { composeAllowed }
    /** Something is being composed: the candidates row shows, L1 / R1 move its lit candidate. */
    fun isComposing(): Boolean = composing.isNotEmpty()
    /** 1.5-beta4 (Korean): the candidates row is a stop for the controller and L1 / R1 move its lit one: something is
     *  composing on an engine with candidates ([Composer.offersCandidates]; Korean has none). */
    fun candsInUse(): Boolean = isComposing() && composer?.offersCandidates != false
    /** 1.5-beta4 (Korean): the other screen keeps a row for the candidates under its top bar: a layout whose engine has
     *  some, in a box that composes (Korean's syllable shows in the preview at the cursor only: no row that stays empty). */
    fun candidatesRow(): Boolean = layout.engine != null && composeAllowed && composer?.offersCandidates != false

    /** The layout changed: its engine (the old one's buffer is sent first, [finishComposing]); the same engine is kept
     *  with its buffer (a new field's setLayouts). Its data is asked for ([ImeData.want]). */
    private fun engineFollowsLayout() {
        val want = layout.engine
        if (want == null) {
            if (composer != null) { finishComposing(); composer = null; composerEngine = null; showComposing() }
            return
        }
        if (composer == null || composerEngine != want) {
            finishComposing(); composer = Composers.of(want); composerEngine = want; showComposing()
        }
        ImeData.want(want)
    }

    /** The buffer changed (or the data came): the strip, the candidates and the lit one follow: the first (Chinese) or
     *  none (Japanese, until Space converts). A lit candidates row with the buffer gone: back to the key it was left from. */
    fun showComposing() {
        val c = composer
        composing = c?.shown.orEmpty()
        cands = if (c == null || c.isEmpty) emptyList() else c.candidates()
        candIndex = if (c == null || c.spaceConverts || cands.isEmpty()) -1 else 0
        if (!candsInUse() && focus?.first == CANDS) focus = 0 to barFrom.coerceIn(0, rows()[0].lastIndex)
        edits++
    }

    /** Sends the buffer as typed ([Composer.raw]) and empties it: B, leaving the field, the keys closing, another layout,
     *  a password field, a key the engine doesn't take. Nothing typed is ever lost. */
    fun finishComposing() {
        val c = composer ?: return
        if (c.isEmpty) return
        val t = c.raw(); c.clear()
        sink()?.commit(t)
        showComposing()
        afterEdit()
    }

    /** Review (correctness 1): empties the buffer WITHOUT sending it: another box took the field's place on the same view
     *  ([ThorKeyboardService.onStartInput]); its letters belong to the box that went, never to the new one. */
    fun dropComposing() {
        val c = composer ?: return
        if (c.isEmpty) return
        c.clear()
        showComposing()
    }

    /** Sends [cand] (the part of the buffer it doesn't use stays composing). */
    private fun putIn(cand: Cand) {
        val c = composer ?: return
        val t = c.pick(cand)
        sink()?.commit(t)
        showComposing()
        afterEdit()
    }

    /** Touch: a tap on the candidates row's box [i] (-1 = the composing box: what was typed). */
    fun tapCand(i: Int) { if (i < 0) finishComposing() else cands.getOrNull(i)?.let { putIn(it) } }

    /** 1.5-beta4 (Korean): L1 / R1: true = the lit candidate moved ([candsInUse]); false = the caller jumps a word, with
     *  what was composing sent first (Korean's syllable, never eaten: L1 / R1 used to go to [moveCand] while composing,
     *  which does nothing with no candidates). */
    fun candStep(delta: Int): Boolean {
        if (candsInUse()) { moveCand(delta); return true }
        sendBeforeMove()
        return false
    }

    /** fix round b4h (D#158, H29 a): a cursor move (L1 / R1's word jump, an arrow, the slide) with something composing:
     *  the buffer goes in as typed, then the move waits until the field has it ([KeySink.settle]), so the cursor moves
     *  from after the syllable, as with nothing composing. Nothing composing: the move goes at once, as before. */
    fun sendBeforeMove() {
        endGlide()                                                          // swipe: a cursor move ends a glide's turn
        if (composer?.isEmpty != false) return
        finishComposing()
        sink()?.settle()
    }

    /** L1 / R1 (and ←/→ on a lit candidates row): the lit candidate moves, the row scrolls; it stops at the ends. */
    fun moveCand(delta: Int) {
        val c = composer ?: return
        if (cands.isEmpty()) return
        candIndex = Composers.step(candIndex, delta, cands.size, fromNone = c.spaceConverts, wrap = false)
    }

    /** The lit candidate goes in (the composing box lit: what was typed). */
    fun litIn() = tapCand(candIndex)

    /** A key's text while composing ([press]): true = handled here. The number row's 1 to 9 pick candidates; after a
     *  conversion (Japanese: Space lit a candidate) the lit one goes in first; a letter the engine takes goes into the
     *  buffer; anything else sends the buffer as typed first and is then typed as usual (false). */
    private fun composeKey(c: Composer, text: String): Boolean {
        if (!c.isEmpty && page == Page.LETTERS && numberRowShown() && text.length == 1) {
            val i = Composers.digitPick(text[0], cands.size)
            if (i >= 0) { putIn(cands[i]); return true }
        }
        if (c.spaceConverts && candIndex >= 0) cands.getOrNull(candIndex)?.let { putIn(it) }
        if (c.type(text)) { typedIn(c); return true }
        finishComposing()
        return false
    }

    /** 1.5-beta4 (Korean): [c] took a key (or a held option): the text it finished goes to the field first
     *  ([Composer.sent]: the syllable before the one just begun), then the strip follows. Japanese and Chinese: nothing sent. */
    private fun typedIn(c: Composer) {
        val done = c.sent()
        if (done.isNotEmpty()) sink()?.commit(done)
        showComposing()
        if (done.isNotEmpty()) afterEdit()
    }

    /** Space / Enter / Backspace while composing ([press]): true = handled here. */
    private fun composeControl(c: Composer, kind: KeyKind): Boolean {
        if (c.isEmpty) return false
        // 1.5-beta4 (Korean, H29 a): Space and Enter send the syllable, then act as usual (a space; the field's
        // action: Send sends). Backspace stays the engine's (one part back)
        if (c.passThrough && (kind == KeyKind.SPACE || kind == KeyKind.ENTER)) { finishComposing(); return false }
        when (kind) {
            // Japanese: Space converts, then lights the next (round to what was typed); Chinese: the lit one goes in
            KeyKind.SPACE -> if (c.spaceConverts) candIndex = Composers.step(candIndex, 1, cands.size, fromNone = true, wrap = true) else litIn()
            // Enter / Start: what is lit goes in (Japanese after a conversion), else what was typed; no Enter is sent
            KeyKind.ENTER -> if (c.spaceConverts && candIndex >= 0) litIn() else finishComposing()
            KeyKind.BACKSPACE -> { c.backspace(); showComposing() }
            else -> return false
        }
        return true
    }

    // ── 1.5-beta4 (batch 7, swipe typing, GitHub D#123, H14) ─────────────────
    /** Keyboard's "Swipe to type" is on ([KeyboardSettings.swipe], on by default): the host says. */
    var swipeOn: () -> Boolean = { false }
    /** Keyboard's "Block offensive words" is on ([KeyboardSettings.swipeBlock], on by default). */
    var blockOffensive: () -> Boolean = { true }
    /** Runs a decode off the main thread (the service: one worker thread); JVM tests: at once. */
    var glideWork: (Runnable) -> Unit = { it.run() }
    /** Runs a block on the main thread (the decode's answer). */
    var toMain: (Runnable) -> Unit = { it.run() }
    /** The glided word as it went in, while it is the last thing typed (H14 ii: Backspace deletes it whole; a word picked in
     *  the top bar takes its place). Null: anything else was typed since. */
    var glidedWord by mutableStateOf<String?>(null)
        private set
    /** H14 iii: the other words the glide could be, shown in the top bar until the next key. */
    var glideAlts by mutableStateOf<List<String>>(emptyList())
        private set
    /** A glide went in last: the next letter typed gets a space first, punctuation none (as phone keyboards do). */
    private var spaceNext = false
    /** fix round b4i (review): where the field's cursor was once the glide (or a word picked in the top bar) went in: -1 =
     *  its move not seen yet ([selectionMoved] takes the next one), -2 = no glide's turn. Any other move (a tap in the
     *  field, the app's own Send emptying it) ends the glide's turn. */
    private var glideCursor = -2
    /** fix round b4i (review): the box answered that a glided word starts a sentence here ([KeySink.glideCapsLater], asked
     *  at the glide's start): its first letter a capital. */
    private var glideSentence = false
    private var glideCapsAsks = 0
    /** Bumped by every key: a decode that ends after one is dropped (its word would land after what was typed since). */
    private var glideSeq = 0

    /** A glide may start now: the switch on, a layout that glides with a word list ([KeyboardRules.glideLayout]), the
     *  letters page with no options open, a box that takes words ([composeAllowed]: not a password, a number, a phone or
     *  a date box). */
    fun canGlide(): Boolean = swipeOn() && composeAllowed && page == Page.LETTERS && popup == null && KeyboardRules.glideLayout(layout)

    /** The finger started a glide: the layout's word lists are read now if they aren't yet (off the main thread). */
    fun glideBegin() {
        val l = layout
        glideWork(Runnable { GlideData.lexicons(l) })
        // fix round b4i (review): a sentence's end with no space after it ("hello.|"): the field's own caps answer is no
        // there, the glide's space comes first, so the box is asked as if it were there
        val asked = ++glideCapsAsks
        glideSentence = false
        sink()?.glideCapsLater { caps -> if (asked == glideCapsAsks) glideSentence = caps }
    }

    /** The glide ended: [path] (x, y pairs, dp of [board]) is decoded off the main thread; its words go in on the main
     *  thread ([glided]) unless a key came meanwhile. */
    fun glideEnd(path: FloatArray, board: GlideBoard) {
        val seq = ++glideSeq
        val l = layout
        val block = blockOffensive()
        glideWork(Runnable {
            val words = runCatching { GlideDecoder.decode(path, board, GlideData.lexicons(l), block) }.getOrDefault(emptyList())
            toMain(Runnable { if (seq == glideSeq && layout.id == l.id) glided(words) })
        })
    }

    /** The decoder's [words], best first: the first goes in (with its space, [KeySink.glide]; capitals from Shift, caps lock
     *  or the box's sentence start), the others wait in the top bar. Nothing found: nothing typed. */
    fun glided(words: List<String>) {
        val s = sink() ?: return
        if (words.isEmpty()) return
        val form = KeyboardRules.glideCase(shiftOn() || glideSentence, shift == Shift.LOCKED)
        val shown = words.map { KeyboardRules.cased(it, form, layout.locale) }.distinct()
        s.glide(shown[0], spaceNext)
        if (shift == Shift.ONCE) shift = Shift.OFF
        if (shiftHeld) shiftUsed = true
        glidedWord = shown[0]; glideAlts = shown.drop(1); spaceNext = true; glideCursor = -1
        afterEdit()
    }

    /** A tap on another word in the top bar ([i] of [glideAlts]): it takes the glided word's place; the one it replaced takes
     *  its place in the bar. */
    fun tapGlideAlt(i: Int) {
        val old = glidedWord ?: return
        val w = glideAlts.getOrNull(i) ?: return
        sink()?.replaceLast(old, w)
        glideAlts = glideAlts.toMutableList().also { it[i] = old }
        glidedWord = w; glideCursor = -1
        afterEdit()
    }

    /** fix round b4i (review): the field's selection is now [start] to [end] (the service's onUpdateSelection). The first
     *  move after a glide (or a word picked in the top bar) is its own: kept as the glide's place. Any other (a tap in the
     *  field, a selection, the app emptying the box after its own Send) ends the glide's turn: no pending space, no word
     *  to replace, the top bar's words go. Repeats of the same place change nothing. */
    fun selectionMoved(start: Int, end: Int) {
        if (glideCursor == -2) return
        if (start != end) { endGlide(); return }
        if (glideCursor == -1) glideCursor = start
        else if (start != glideCursor) endGlide()
    }

    /** A key (or a cursor move, another field, the keys closing) came after a glide: the top bar's words go, Backspace is
     *  one character again, the next letter gets no space; the decode still running is dropped. */
    private fun endGlide() {
        glideSeq++
        if (glidedWord != null) glidedWord = null
        if (glideAlts.isNotEmpty()) glideAlts = emptyList()
        spaceNext = false
        glideCursor = -2
    }

    /** The key grid of the current page. */
    fun rows(): List<List<KeySpec>> {
        val l = layout
        fun chars(r: List<String>) = r.map { KeySpec(KeyKind.CHAR, it.replace("\$CUR", l.currency)) }
        val bottom = listOf(
            KeySpec(if (page == Page.LETTERS) KeyKind.TO_SYMBOLS else KeyKind.TO_LETTERS, weight = 1.5f),
            KeySpec(KeyKind.GLOBE),
            KeySpec(KeyKind.CLIPBOARD),      // 1.3.2 (GitHub #45)
            KeySpec(KeyKind.TO_EMOJI),       // 1.3.2 (GitHub #48)
            KeySpec(KeyKind.CHAR, l.comma),                                 // step K: the layout's (Arabic ،, Japanese 、)
            KeySpec(KeyKind.SPACE, weight = 5f),
            KeySpec(KeyKind.CHAR, l.fullStop),
            KeySpec(KeyKind.ENTER, weight = 1.5f),
        )
        return when (page) {
            Page.LETTERS -> {
                val r = l.rows
                // Q7: the number row (the symbols page's digits) above the letters while Keyboard's switch is on
                (if (numberRowShown()) listOf(chars(SYMBOLS_1[0])) else emptyList()) +
                listOf(chars(r[0]), chars(r[1])) +
                    listOf(
                        (if (l.hasShift) listOf(KeySpec(KeyKind.SHIFT, weight = 1.5f)) else emptyList()) +
                            chars(r[2]) + KeySpec(KeyKind.BACKSPACE, weight = 1.5f)
                    ) + listOf(bottom)
            }
            Page.SYMBOLS -> listOf(chars(SYMBOLS_1[0]), chars(SYMBOLS_1[1]),
                listOf(KeySpec(KeyKind.TO_SYMBOLS_2, weight = 1.5f)) + chars(SYMBOLS_1[2]) + KeySpec(KeyKind.BACKSPACE, weight = 1.5f), bottom)
            Page.SYMBOLS_2 -> listOf(chars(SYMBOLS_2[0]), chars(SYMBOLS_2[1]),
                listOf(KeySpec(KeyKind.TO_SYMBOLS, weight = 1.5f)) + chars(SYMBOLS_2[2]) + KeySpec(KeyKind.BACKSPACE, weight = 1.5f), bottom)
            // 1.3.2 (GitHub #48): three rows of emoji, then ABC · the next group · space · delete
            Page.EMOJI -> {
                val g = EMOJI_GROUPS[emojiGroup.coerceIn(0, EMOJI_GROUPS.lastIndex)].second
                g.map { r -> r.map { KeySpec(KeyKind.CHAR, it) } } + listOf(listOf(
                    KeySpec(KeyKind.TO_LETTERS, weight = 1.5f), KeySpec(KeyKind.EMOJI_NEXT, weight = 1.5f),
                    KeySpec(KeyKind.SPACE, weight = 5f), KeySpec(KeyKind.BACKSPACE, weight = 1.5f), KeySpec(KeyKind.ENTER, weight = 1.5f)))
            }
            // 1.5.1 (kb, GitHub #160): one row per copied text (newest first: A pastes it, its × or X deletes it from the list),
            // then ABC · space · delete · enter. No copied text: the bottom row only (the page draws a line for it)
            Page.CLIPBOARD -> ClipHistory.items.toList().map { listOf(KeySpec(KeyKind.CLIP_ITEM, it, 8f), KeySpec(KeyKind.CLIP_DELETE, it, 1.5f)) } +
                listOf(listOf(KeySpec(KeyKind.TO_LETTERS, weight = 1.5f), KeySpec(KeyKind.SPACE, weight = 5f),
                    KeySpec(KeyKind.BACKSPACE, weight = 1.5f), KeySpec(KeyKind.ENTER, weight = 1.5f)))
        }
    }

    /** What a CHAR key types right now (shift + the layout's casing rules, e.g. Turkish i → İ). */
    fun display(key: KeySpec): String =
        if (key.kind == KeyKind.CHAR && page == Page.LETTERS && shiftOn()) upper(key.text) else key.text

    /** The letters are capitals now: Shift on, or held (Q2: L2 down, [shiftHeld]). The Shift key is drawn on too. */
    fun shiftOn(): Boolean = shift != Shift.OFF || shiftHeld

    // ── pressing ─────────────────────────────────────────────────────────
    /** 1.3: Space held and slid — the text cursor moves ([delta] characters). */
    fun slideCursor(delta: Int) { if (delta != 0) { sendBeforeMove(); sink()?.moveCursor(delta) } }   // step K: the buffer first

    /** 1.5-beta2 (GitHub #129, review): a held key's next repeat may go (Backspace held, KeyboardUi): only once the field has
     *  had the previous one. The typing goes out on its own thread now, so without this a slow field (Chrome loading a page)
     *  queued 18 deletes a second, and the text went on disappearing after the key was let go. */
    fun repeatReady(): Boolean = sink()?.busy() != true

    fun press(key: KeySpec) {
        val s = sink() ?: return
        if (shiftHeld && key.kind != KeyKind.SHIFT) shiftUsed = true          // Q2: L2's release is a hold's then
        // 1.5-beta4 (swipe typing): a key ends a glide's turn (the top bar's words go). Not Shift: it types nothing (the word
        // still comes, its capital follows Shift, the next letter keeps its space)
        val glidedWas = glidedWord; val spaceFirst = spaceNext
        if (key.kind != KeyKind.SHIFT) endGlide()
        // step K: a composing layout's keys go to its engine first
        engine()?.let { c ->
            if (key.kind == KeyKind.CHAR && composeKey(c, display(key))) { if (shift == Shift.ONCE) shift = Shift.OFF; return }
            if (composeControl(c, key.kind)) return
        }
        when (key.kind) {
            KeyKind.CHAR -> {
                val t = display(key)
                s.commit(if (spaceFirst && KeyboardRules.spaceBeforeTap(t)) " $t" else t)   // swipe: a letter after a glide
                if (shift == Shift.ONCE) shift = Shift.OFF
                // Punctuation ends a symbols run, like every phone keyboard.
                if (page != Page.LETTERS && key.text in listOf("'", "\"") ) toPage(Page.LETTERS)     // 1.5-beta2 (Q7, review): the lit key kept (toPage)
                afterEdit()
            }
            KeyKind.SPACE -> {
                // Double space → ". " (and a capital next) — b18p (GitHub #108): the sink's, which may ask its field off the
                // main thread
                s.space()
                if (page != Page.LETTERS && page != Page.EMOJI) toPage(Page.LETTERS)     // 1.5-beta2 (Q7, review): the lit key kept (toPage)
                afterEdit()
            }
            // swipe (H14 ii): right after a glide, its whole word
            KeyKind.BACKSPACE -> { if (glidedWas != null) s.replaceLast(glidedWas, "") else s.deleteBackward(); afterEdit() }
            KeyKind.ENTER -> { s.enter(); afterEdit() }
            KeyKind.SHIFT -> shift = when (shift) {
                Shift.OFF -> Shift.ONCE
                Shift.ONCE -> if (System.currentTimeMillis() - lastShiftTap < 400) Shift.LOCKED else Shift.OFF
                Shift.LOCKED -> Shift.OFF
            }.also { lastShiftTap = System.currentTimeMillis(); shiftTaps++ }
            KeyKind.GLOBE -> nextLayout()
            KeyKind.TO_SYMBOLS -> toPage(Page.SYMBOLS)
            KeyKind.TO_SYMBOLS_2 -> toPage(Page.SYMBOLS_2)
            KeyKind.TO_LETTERS -> toPage(Page.LETTERS)
            // 1.3.2 (GitHub #45): the last copied texts in the strip above — pick one to paste it
            KeyKind.TO_EMOJI -> toPage(Page.EMOJI)
            KeyKind.EMOJI_NEXT -> { emojiGroup = (emojiGroup + 1) % EMOJI_GROUPS.size; clampFocus() }
            // 1.5.1 (kb, GitHub #160): the clipboard page (also with nothing copied: it says so). With the controller, the newest
            // text is lit, so A pastes it and Up from the bottom row doesn't land on the oldest
            KeyKind.CLIPBOARD -> {
                ClipHistory.read()
                toPage(Page.CLIPBOARD)
                if (focus != null && ClipHistory.items.isNotEmpty()) focus = 0 to 0
            }
            // 1.5.1 (kb): a copied text pasted, then back to the letters (typing usually goes on)
            KeyKind.CLIP_ITEM -> {
                finishComposing()
                s.commit(key.text)
                toPage(Page.LETTERS)
                afterEdit()
            }
            KeyKind.CLIP_DELETE -> deleteClip(key.text)
        }
    }

    /** 1.5.1 (kb, GitHub #160): X. On the clipboard page with a copied text (or its ×) lit: that text goes from the list
     *  (Wayfinder's list only, never the system clipboard). Anything else: Backspace, as before. */
    fun xPress() {
        keepFocusInGrid(readClip = true)
        val k = focusedKey()
        if (xOnClip()) {
            notePad(); deleteClip(k!!.text)
        } else press(KeySpec(KeyKind.BACKSPACE))
    }

    /** 1.5.1 (kb, device pass 2026-12-13): X deletes the lit copied text now ([xPress]): the clipboard page, no accents open,
     *  a copied text or its × lit. Else X is Backspace. The Backspace key shows X's badge only then (KeyboardUi). */
    fun xOnClip(): Boolean = KeyboardRules.xDeletesClip(page, focusedKey()?.kind, popup != null)

    /** 1.5.1 (kb): [text] off the clipboard list; a lit row stays where it was, so the next text slides up under the light
     *  ([KeyboardRules.afterClipDelete]); the last one gone, the bottom row is lit. 1.5.1 (kb, device pass 2026-12-13): the
     *  light moves as for any change of the list ([followClips]: the same rule). */
    private fun deleteClip(text: String) {
        if (text !in ClipHistory.items) return
        followClips()                                                       // the light placed for the list as it is now
        ClipHistory.remove(text)
        followClips()
    }

    /** 1.5.1 (kb, device pass 2026-12-13): the clipboard list the page's light was last placed for ([followClips]). */
    private var clipsLaidOut: List<String> = emptyList()

    /** 1.5.1 (kb, device pass 2026-12-13): the clipboard list changed (a copy made while the page is open, X, the system
     *  clipboard cleared, an hour gone): the page's rows are the list's (rows()), and its light follows
     *  ([KeyboardRules.clipRowAfterChange]): on the same text wherever it went, else by the delete's rule; the bottom row
     *  stays the bottom row, on the same key. What A went down on and the moves kept for it (#61) follow the text itself
     *  ([KeyboardRules.clipRowKept]), so A still types the key that was lit when it went down; if that text left the list,
     *  that A types nothing ([GONE]), never the text that slid into its row. ClipHistory calls it after each change
     *  ([ClipHistory.onChange], the service wires it); keys and steps call it too ([keepFocusInGrid]). Another page: the
     *  list is only noted. */
    fun followClips() {
        val now = ClipHistory.items.toList()
        val was = clipsLaidOut
        if (now == was) return
        clipsLaidOut = now
        if (page != Page.CLIPBOARD) return
        val grid = rows()
        fun at(r: Int, p: Pair<Int, Int>): Pair<Int, Int> = r.coerceIn(0, grid.lastIndex).let { it to p.second.coerceIn(0, grid[it].lastIndex) }
        // the light: by the delete's rule when its text went (it must stay on a key)
        fun moved(p: Pair<Int, Int>): Pair<Int, Int> =
            if (p.first < 0) p else at(KeyboardRules.clipRowAfterChange(p.first, was, now), p)   // the bar, the candidates row: not the list's
        // what A went down on: the same text, else nothing
        fun kept(p: Pair<Int, Int>): Pair<Int, Int> =
            if (p.first < 0) p else KeyboardRules.clipRowKept(p.first, was, now)?.let { at(it, p) } ?: (GONE to 0)
        focus?.let { focus = moved(it) }
        armed?.let { (pg, p) -> if (pg == Page.CLIPBOARD) armed = pg to kept(p) }
        for (i in moves.indices) {
            val m = moves[i]
            val p = m.third
            if (m.second == Page.CLIPBOARD && p != null) moves[i] = Triple(m.first, m.second, kept(p))
        }
    }

    /** 1.5.1 (kb): the clipboard list can shrink under the light without a key (the system clipboard cleared, an hour gone,
     *  the deck's own list): a lit row or key that is no longer there is brought back into the grid before it is read.
     *  1.5.1 (kb, device pass 2026-12-13): the light follows the list ([followClips]). For A and X ([readClip]) on the
     *  clipboard page the clipboard is read first (a copy the listener didn't tell, as the clipboard key does); never for a
     *  step: a held direction would read the whole clip (a binder call, maybe an HTML parse) on every repeat. */
    private fun keepFocusInGrid(readClip: Boolean = false) {
        if (readClip && page == Page.CLIPBOARD) ClipHistory.read()
        followClips()
        val f = focus ?: return
        if (f.first < 0) return
        val grid = rows()
        if (f.first > grid.lastIndex || f.second > grid[f.first].lastIndex) clampFocus()
    }
    private var lastShiftTap = 0L

    /** Q7: another page, the lit key kept by its row counted from the bottom ([clampFocus]: the number row's letters page
     *  has a row more than the others). */
    private fun toPage(p: Page) { val n = rows().size; page = p; clampFocus(n); clipsLaidOut = ClipHistory.items.toList() }   // 1.5.1 (kb)

    fun nextLayout() {
        endGlide()                                                          // swipe
        finishComposing()                                                   // step K: the buffer goes in as typed first
        val n = rows().size
        val was = layout
        if (layouts.size > 1) layoutIndex = (layoutIndex + 1) % layouts.size
        page = Page.LETTERS; clampFocus(n)
        engineFollowsLayout()
        if (layout !== was) shiftFollowsLayout(was.cased)
        onLayoutChanged?.invoke(layout.id)
    }

    /** 1.5-beta4 (Korean, review): the layout changed under a Shift. Into a layout with no capitals, a Shift left from the
     *  last one is dropped, caps lock too (Korean's Shift doubles a jamo: an English sentence-start Shift typed ㄲ for ㄱ).
     *  From one into a cased layout: dropped too, and the field's sentence-start capitals asked again. Cased to cased: kept. */
    private fun shiftFollowsLayout(wasCased: Boolean) {
        if (!layout.cased) shift = Shift.OFF
        else if (!wasCased) { shift = Shift.OFF; afterEdit() }
    }

    // ── 1.5-beta2 (Q2, GitHub D#127): L2 held = Shift held, while the controller drives the keys ──
    /** L2 is down: the letters are capitals until it comes up ([shiftUp]), the Shift key drawn on ([shiftOn]). */
    var shiftHeld by mutableStateOf(false)
        private set
    private var shiftDownAt = 0L
    /** A key typed while L2 is down: its release is a hold's, however short. */
    private var shiftUsed = false

    /** L2 pressed at [at] (the event's uptime ms). Nothing changes yet: a tap is told at the release. */
    fun shiftDown(at: Long) { shiftHeld = true; shiftDownAt = at; shiftUsed = false }

    /** L2 let go at [at]. A tap ([KeyboardRules.shiftTap]) is the Shift key's (once, twice quickly = caps lock, again =
     *  off); a hold leaves Shift as it is: the letters typed meanwhile were capitals. */
    fun shiftUp(at: Long) {
        if (!shiftHeld) return
        shiftHeld = false
        if (KeyboardRules.shiftTap(at - shiftDownAt, shiftUsed)) press(KeySpec(KeyKind.SHIFT))
    }
    var onLayoutChanged: ((String) -> Unit)? = null

    /** Field (re)started or text changed: sentence-start capitals, unless caps lock. */
    fun afterEdit() {
        edits++
        if (shift == Shift.LOCKED || !layout.cased) return
        val s = sink() ?: run { shift = Shift.OFF; return }
        // b18p (GitHub #108): the answer may come later (a field of Wayfinder's own process is asked off the main thread) —
        // then it counts only if nothing changed meanwhile: a newer edit asks again, a Shift tap is the user's own
        val asked = edits; val taps = shiftTaps
        s.capsLater { caps ->
            if (edits == asked && shiftTaps == taps && shift != Shift.LOCKED && layout.cased) shift = if (caps) Shift.ONCE else Shift.OFF
        }
    }
    /** b18p (#108): Shift taps so far — a caps answer asked before one is dropped. */
    private var shiftTaps = 0

    fun reset() {
        endGlide()                                                          // swipe: a new field
        toPage(Page.LETTERS); popup = null                                  // 1.5-beta2 (Q7, review): the lit key kept (toPage)
        shiftHeld = false                                                   // Q2: a new field, L2's release not ours
        // 1.5-beta2 (GitHub #129, review): off, not the previous field's: the new field's caps answer comes a moment later
        // (asked off the main thread), and a letter typed before it took the old field's Shift
        shift = Shift.OFF
        afterEdit()
    }

    // ── long-press accents ───────────────────────────────────────────────
    /** The long-press options of [key] at ([row], [col]) (build 18, KB4: the top row's digit comes by position — only on
     *  the letters page; -1 = no position, no digit). */
    fun alternates(key: KeySpec, row: Int = -1, col: Int = -1): List<String> {
        if (key.kind != KeyKind.CHAR) return emptyList()
        val letters = page == Page.LETTERS
        val alts = layout.alternatesFor(key.text, if (letters) digitRow(row) else -1, col)
        return if (letters && shiftOn()) alts.map { upper(it) } else alts
    }

    /** Q7: [row] for the top row's digit ([topRowDigit]) — none (-1) while the number row shows: the digits are on it. */
    private fun digitRow(row: Int): Int = if (numberRowShown()) -1 else row

    /** Upper case for this layout — but ß stays ß (no capital in normal use; "SS" is two letters). 1.5-beta4 (Korean): the
     *  layout's own Shift map first ([KbLayout.shiftKeys]: ㄱ gives ㄲ). */
    private fun upper(s: String) = layout.shiftKeys[s] ?: if (s == "ß") s else s.uppercase(layout.locale)

    /** The small hint on [key] at ([row], [col]) of the letters page (KB4: the top row reads 1…0 by position). */
    fun hint(key: KeySpec, row: Int, col: Int): String? {
        if (key.kind != KeyKind.CHAR || page != Page.LETTERS) return null
        val h = layout.hintFor(key.text, digitRow(row), col) ?: return null
        return if (shiftOn()) upper(h) else h
    }

    fun openPopup(key: KeySpec, row: Int = -1, col: Int = -1): Boolean {
        val alts = alternates(key, row, col)
        if (alts.isEmpty()) return false
        popup = key to alts; popupIndex = 0
        return true
    }

    fun choosePopup(option: String?) {
        popup = null
        if (option == null) return
        if (shiftHeld) shiftUsed = true                                     // Q2
        val spaceFirst = spaceNext; endGlide()                              // swipe: as a key ([press])
        // step K: an option the engine takes goes into the buffer (Japanese ー); any other sends the buffer first
        // 1.5-beta4 (Korean): a held option (ㄲ from the hold of ㄱ) goes through the engine like a key: the syllable it
        // finished is sent ([typedIn]), and Shift once is used up
        engine()?.let { c -> if (c.type(option)) { typedIn(c); if (shift == Shift.ONCE) shift = Shift.OFF; return }; finishComposing() }
        sink()?.commit(if (spaceFirst && KeyboardRules.spaceBeforeTap(option)) " $option" else option)
        if (shift == Shift.ONCE) shift = Shift.OFF
        afterEdit()
    }

    fun movePopup(delta: Int) { popup?.let { popupIndex = (popupIndex + delta).coerceIn(0, it.second.lastIndex) } }

    /** 1.5-beta2 (Q6, GitHub D#127): the held key let go — the lit option is typed (the first one if the finger didn't
     *  slide: the top row's digit, else the key's hint). */
    fun chooseLit() { popup?.let { (_, opts) -> choosePopup(opts.getOrNull(popupIndex)) } }

    // ── controller ───────────────────────────────────────────────────────
    /** D-pad / stick step. dx, dy ∈ {-1, 0, 1}. */
    fun moveFocus(dx: Int, dy: Int, at: Long = android.os.SystemClock.uptimeMillis()) {
        padActive = true
        keepFocusInGrid()                                                   // 1.5.1 (kb): the clipboard list may have shrunk
        if (popup != null) { if (dx != 0) movePopup(dx) ; if (dy > 0) choosePopup(null); return }
        val grid = rows()
        val before = focus
        val (r0, c0) = focus ?: run { focus = defaultFocus(grid); return }
        if (r0 == BAR) {
            // b18n (N3-ui 1): on the top bar — ←/→ along its buttons (wrapping, as a key row), Down back to the key it left
            // (step K: Down to the candidates row while composing)
            val bar = barKeys()
            if (dy > 0) focus = if (candsInUse()) CANDS to 0 else 0 to barFrom.coerceIn(0, grid[0].lastIndex)
            else if (dx != 0) focus = BAR to ((c0 + dx) % bar.size + bar.size) % bar.size
        } else if (r0 == CANDS) {
            // step K: ←/→ = the lit candidate, Up = the bar's buttons, Down = the key it was left from
            if (dy < 0) focus = BAR to 0
            else if (dy > 0) focus = 0 to barFrom.coerceIn(0, grid[0].lastIndex)
            else if (dx != 0) moveCand(dx)
        } else if (dy < 0 && r0 == 0) {
            // b18n (N3-ui 1): Up from the top key row: the bar; step K: the candidates row first while composing
            barFrom = c0; focus = if (candsInUse()) CANDS to 0 else BAR to 0
        } else if (dy != 0) {
            val r1 = (r0 + dy).coerceIn(0, grid.lastIndex)
            if (r1 != r0) focus = r1 to nearestColumn(grid[r0], c0, grid[r1])
        } else if (dx != 0) {
            val row = grid[r0]
            focus = r0 to ((c0 + dx) % row.size + row.size) % row.size   // wrap around
        }
        if (focus != before) { moves.addLast(Triple(at, page, before)); while (moves.size > 8) moves.removeFirst() }
    }

    fun focusedKey(): KeySpec? = focus?.let { (r, c) -> rows().getOrNull(r)?.getOrNull(c) }

    /** 1.4 (GitHub #61): typing fast, A then a quick D-pad move typed the NEXT key — the key was read when A came
     *  back up. Now the key is the one that had the focus when A went down: each move keeps the focus it left and
     *  when (the input's own time), so even a move handled before A's down (A comes a longer way) is undone. */
    private val moves = ArrayDeque<Triple<Long, Page, Pair<Int, Int>?>>()
    private var armed: Pair<Page, Pair<Int, Int>>? = null
    fun controllerArm(downAt: Long) {
        armed = null
        // Q2: A went down with L2 held — its key is a capital even if L2 comes up first (a roll: L2, A, L2 up, A up)
        armedCaps = shiftHeld
        if (shiftHeld) shiftUsed = true
        if (popup != null) return
        // the focus at downAt = what the first move made after it left behind (else the focus now)
        val m = moves.firstOrNull { it.first > downAt }
        val f = if (m != null) m.third?.let { m.second to it } else focus?.let { page to it }
        armed = f
    }

    fun controllerPress() {
        popup?.let { (_, opts) -> choosePopup(opts[popupIndex]); return }
        keepFocusInGrid(readClip = true)                                    // 1.5.1 (kb): the clipboard list may have shrunk
        val a = armed; armed = null
        // the focus when A went down (#61); the bar's buttons are on every page
        val at = a?.takeIf { it.first == page || it.second.first == BAR || it.second.first == CANDS }?.second
        // 1.5.1 (kb, device pass 2026-12-13): the copied text A went down on left the list meanwhile: nothing typed
        if (at?.first == GONE) { armedCaps = false; return }
        // b18n (N3-ui 1): a lit bar button does what its tap does
        (at ?: focus)?.takeIf { it.first == BAR }?.let { f -> barKeys().getOrNull(f.second)?.let { pressBar(it) }; return }
        // step K: on the lit candidates row, A puts the lit candidate in (the composing box lit: what was typed)
        if ((at ?: focus)?.first == CANDS) {
            if (candsInUse()) litIn() else focus = 0 to barFrom.coerceIn(0, rows()[0].lastIndex)
            return
        }
        val k = at?.let { rows().getOrNull(it.first)?.getOrNull(it.second) }
            ?: focusedKey() ?: run { focus = defaultFocus(rows()); return }
        val caps = armedCaps; armedCaps = false
        if (caps && !shiftHeld) { shiftHeld = true; press(k); shiftHeld = false } else press(k)
    }
    /** Q2: L2 was held when A went down ([controllerArm]). */
    private var armedCaps = false

    fun controllerLongPress() { val (r, c) = focus ?: return; focusedKey()?.let { openPopup(it, r, c) } }

    /** Build 18 (KB1): the keyboard opened from a controller — a key is lit (the middle one) and the badges show, so the
     *  first press types instead of only lighting a key. A key lit already stays where it is. */
    fun lightKey() {
        padActive = true
        if (focus == null && popup == null) focus = defaultFocus(rows())
    }

    // Q2: the keys closed with L2 down — its release goes nowhere, so Shift held ends here
    fun dismissFocus() { focus = null; popup = null; padActive = false; helpOpen = false; shiftHeld = false; endGlide() }

    /** The middle key of the middle letter row (Q7: the number row above doesn't move it). */
    private fun defaultFocus(grid: List<List<KeySpec>>): Pair<Int, Int> {
        val top = if (numberRowShown()) 1 else 0
        return ((grid.size - top) / 2 - 1).coerceAtLeast(0).let { it + top }.coerceAtMost(grid.lastIndex).let { r -> r to grid[r].size / 2 }
    }

    /** The lit key kept in the grid shown now. [fromRows]: the rows the page had before a change (Q7) — a row keeps its
     *  place counted from the bottom, so the bottom row stays the bottom row (and Shift's row Shift's) between the letters
     *  with the number row and a page without one. The same row count: as before. */
    private fun clampFocus(fromRows: Int = rows().size) {
        val f = focus ?: return
        if (f.first == BAR) { focus = BAR to f.second.coerceIn(0, barKeys().lastIndex); return }   // b18n: the bar stays lit
        if (f.first == CANDS) { if (!candsInUse()) focus = 0 to barFrom.coerceIn(0, rows()[0].lastIndex); return }   // step K
        val grid = rows()
        val r = (f.first + grid.size - fromRows).coerceIn(0, grid.lastIndex)
        focus = r to f.second.coerceIn(0, grid[r].lastIndex)
    }

    /** Column in [to] whose centre is closest to key [c] of [from] (rows differ in width). b19 (H1a): the one rule
     *  ([WeightedRows.nearest]), shared with Keyboard & mouse's controller. */
    private fun nearestColumn(from: List<KeySpec>, c: Int, to: List<KeySpec>): Int =
        WeightedRows.nearest(from.map { it.weight }, c, to.map { it.weight })
}

/** b19 (H1a): moving up or down between two rows of keys of different widths (pure): Wayfinder Keyboard's and Keyboard &
 *  mouse's controller move the same way (KeyboardMoveTest, DeckNavTest). */
object WeightedRows {
    /** The cell of the row weighted [to] whose centre is closest to cell [c] of the row weighted [from] (each row spread over
     *  the same width, a cell as wide as its weight). */
    fun nearest(from: List<Float>, c: Int, to: List<Float>): Int {
        fun centres(row: List<Float>): List<Float> {
            val total = row.sumOf { it.toDouble() }.toFloat()
            var x = 0f
            return row.map { w -> val mid = (x + w / 2f) / total; x += w; mid }
        }
        val target = centres(from)[c.coerceIn(0, from.lastIndex)]
        return centres(to).withIndex().minByOrNull { abs(it.value - target) }!!.index
    }
}

/** Build 18: the keyboard's rules that need no Android (KeyboardHintTest). */
internal object KeyboardRules {
    /** KB1: a controller key pressed this recently opened the field (A0's InputMode feeds the time; the keyboard's own
     *  presses too, [countsAsPadPress]). */
    const val PAD_OPEN_MS = 1500L

    /** KB1: light a key on open — a controller key was pressed in the last [PAD_OPEN_MS] (uptime ms; 0 = never) and no
     *  touch came after it (the Hub knows its touches; another app's tap is only told by the time). */
    fun openedByPad(now: Long, lastPadKeyAt: Long, touchSince: Boolean): Boolean =
        !touchSince && lastPadKeyAt > 0L && now - lastPadKeyAt in 0 until PAD_OPEN_MS

    /** KB1 (build 18 review): a press the keyboard takes is a controller press for InputMode too — every one but Back (the
     *  navigation bar's Back is no controller). The keyboard eats its presses before the engines feed InputMode, and Start
     *  on a Next field opens the next field from one of them: without it, that field came up unlit. */
    fun countsAsPadPress(keyCode: Int): Boolean = keyCode != android.view.KeyEvent.KEYCODE_BACK

    /** Double space → ". ": the two characters before the cursor are a letter or digit, then a space. */
    fun doubleSpace(before: CharSequence): Boolean = before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()

    // ── 1.5-beta4 (batch 7, swipe typing, GitHub D#123) ──
    /** A glide starts (G3): the finger that went down on a letter left its key ([leftKey]) and has moved more than
     *  [GLIDE_START] of a key's width ([dist], [keyW], the same unit) before the long-press time ([heldMs] < [longPressMs]).
     *  A tap, a hold then a slide (the accent pick) and a sloppy tap that stays near its key are not glides. */
    fun glideStarts(dist: Float, keyW: Float, heldMs: Long, longPressMs: Long, leftKey: Boolean): Boolean =
        heldMs < longPressMs && leftKey && dist > GLIDE_START * keyW
    /** G3: how far (key widths) a finger must slide for a glide. */
    const val GLIDE_START = 0.6f

    /** G4 / H14 (v): the layouts swipe types on: [KbLayout.glides] (no engine: not Japanese, Chinese or Korean; not Arabic
     *  or Hebrew) with a word list ([WordList.listsFor]: not Ukrainian yet). */
    fun glideLayout(l: KbLayout): Boolean = l.glides && WordList.listsFor(l.id).isNotEmpty()

    /** G4: a glided word gets a space first when the text before the cursor ([before], its end) ends a word: not at the start,
     *  not after a space or a new line, not after an opening bracket or quote, an apostrophe (l'homme), a hyphen, a slash,
     *  @ or #. Right after a glide ([afterGlide]: the glided word ends there, po') it does after any character, but still
     *  never at the start or after a space (fix round b4i, review: the app's own Send emptied the box, and the next glide
     *  began with a space). */
    fun glideSpace(before: CharSequence, afterGlide: Boolean = false): Boolean {
        val c = before.lastOrNull() ?: return false
        return !c.isWhitespace() && (afterGlide || c !in NO_SPACE_AFTER)
    }

    /** fix round b4i (review): [before] (its end) closes a sentence with no space after it ("hello." "why?" "no!"): a word
     *  glided there gets its space first and starts the next sentence. */
    fun sentenceEnd(before: CharSequence): Boolean = before.lastOrNull()?.let { it in ".?!…" } == true
    private const val NO_SPACE_AFTER = "([{<«‹“‘„\"'’¿¡/@#-_"

    /** G4: after a glide, a tapped [text] gets a space first when it starts a word (a letter, a digit, an opening bracket);
     *  punctuation goes right after the word ("hello." not "hello ."). */
    fun spaceBeforeTap(text: String): Boolean {
        val c = text.firstOrNull() ?: return false
        return c.isLetterOrDigit() || c in "([{«¿¡"
    }

    /** G4: the glided word's capitals: none, the first ([shiftOn]: Shift once or held, the box's sentence start) or all
     *  ([locked]: caps lock). */
    enum class GlideCase { LOWER, FIRST, ALL }
    fun glideCase(shiftOn: Boolean, locked: Boolean): GlideCase = if (locked) GlideCase.ALL else if (shiftOn) GlideCase.FIRST else GlideCase.LOWER

    /** [word] (lower case, as the lists have it) in [form], [locale]'s way (Turkish i to İ). English "i" and "i'm" are
     *  always "I" and "I'm", as every English keyboard types them. */
    fun cased(word: String, form: GlideCase, locale: java.util.Locale): String = when {
        form == GlideCase.ALL -> word.uppercase(locale)
        form == GlideCase.FIRST || (locale.language == "en" && (word == "i" || word.startsWith("i'"))) ->
            word.substring(0, 1).uppercase(locale) + word.substring(1)
        else -> word
    }

    // b18p (GitHub #108) sent only a field of Wayfinder's own process off the main thread (offMain). 1.5-beta2 (GitHub #129):
    // every app's field is, so the rule is gone: [FieldSink] sends and asks on the typing thread for all of them.

    /** b19 (1.5-beta1 device pass F1): the keys go to the other screen when the keyboard is asked for. [moved], the move
     *  button's choice for this field, wins on either screen (true: there; false: the field's screen). No move yet:
     *  "Where it opens" ([placementOther] = Bottom screen) for a field on the top screen. Never without [otherScreen].
     *  1.5-beta4 (T3, H3 a): no move yet and a TV shows the field's screen ([tvShowsField], [tvMirrors]: a TV with the
     *  bottom screen lit beside it): the keys open on the field's screen, so the TV shows them ("Bottom screen" put them on
     *  the bottom panel and the TV showed only the thin bar). The move button still sends them down, kept for the field. */
    fun keysOnOther(moved: Boolean?, placementOther: Boolean, fieldOnTop: Boolean, otherScreen: Boolean, tvShowsField: Boolean = false): Boolean =
        otherScreen && (moved ?: (placementOther && fieldOnTop && !tvShowsField))

    /** 1.5-beta4 (T3): a TV shows the field's screen: the field is on the top screen [top] (the one Android mirrors on a screen
     *  with nothing of its own) and one of [tvs] shows no app of its own ([ownApps]: an app's window is on it; read only with a
     *  TV and a field on the top). */
    fun tvMirrors(field: Int, top: Int, tvs: List<Int>, ownApps: (Int) -> Boolean): Boolean =
        field == top && tvs.any { !ownApps(it) }

    /** 1.5-beta2 (GitHub #144): docked, the TV shows the top screen and the bottom one is dark (AYN's black cover, or
     *  Wayfinder's dock blank): "Bottom screen" put the keys where nobody could see or touch them. GitHub #153: the screen the
     *  keys can go to from a field on [field] is the other one of the device's two screens, the top [top] and the bottom
     *  [second] ([app.wayfinder.ScreenState.second]): from the field's own screen, so a field on the bottom gets the top. None
     *  with one screen or docked with the bottom dark ([layout] not TWO), and none for a field on any other display: never a
     *  private or virtual one (a recording's), never a TV. A dock that leaves both screens lit keeps its two (decision Q1). */
    fun otherScreen(field: Int, layout: app.wayfinder.ScreenLayout, top: Int, second: Int?): Int? = when {
        layout != app.wayfinder.ScreenLayout.TWO || second == null || second == top -> null
        field == top -> second
        field == second -> top
        else -> null
    }

    /** GitHub #153: the part of the field's own screen (a TV) the keys take as an overlay, as the keyboard window's height. */
    const val FIELD_KEYS_PART = 0.5f

    /** GitHub #153: the screen the keys open on as an overlay (no keyboard window there: the bottom screen's path), null = in the
     *  keyboard window on the field's own screen. A field on a TV ([field] one of [tvs]): on the TV itself, as the bottom
     *  screen's keys are (Android would put the keyboard window on the device's own screen, out of sight). Else the other
     *  screen [other] when the keys go there ([wantOther], [keysOnOther]). 1.5.1 (GitHub #169): [compact], the half-screen keys
     *  on the field's own screen with no second screen ([compactKeys]): there, as an overlay too. */
    fun keysScreen(field: Int, layout: app.wayfinder.ScreenLayout, tvs: List<Int>, other: Int?, wantOther: Boolean, compact: Boolean = false): Int? = when {
        field in tvKeys(layout, tvs) -> field
        wantOther -> other
        compact -> field
        else -> null
    }

    /** 1.5.1 (GitHub #169): where on the field's screen the half-screen keys go. [FULL]: the whole screen (keys on the other
     *  screen, or keys a TV refused); [LOWER] / [UPPER]: that half of the field's own screen. */
    enum class KeysArea { FULL, LOWER, UPPER }

    /** 1.5.1 (GitHub #169): the keys open as half-screen keys on the field's own screen ([keysScreen]'s [compact]): Keyboard's
     *  "Half-screen keys" [on] (the default), no second screen ([layout] ONE or DOCKED), and the field on the screen the user
     *  sees ([main], [app.wayfinder.ScreenRules.mainScreen]: with a TV that mirrors the top screen, the top). A field on a TV
     *  ([tvs]) has its own path (its keys are there anyway). A field on a dark top screen while a TV shows its own content
     *  keeps the keyboard window (a known limit). Two screens: never (the other screen's path, as before). */
    fun compactKeys(on: Boolean, field: Int, layout: app.wayfinder.ScreenLayout, tvs: List<Int>, main: Int): Boolean =
        on && layout != app.wayfinder.ScreenLayout.TWO && field !in tvs && field == main

    /** 1.5.1 (GitHub #169): the half of the field's screen the keys take on it. The lower half ([FIELD_KEYS_PART] of the
     *  screen's height [screenH]), unless the text box ([fieldTop], [fieldBottom], from accessibility, in the screen's
     *  pixels) sits wholly in that lower half: then the upper half, so the box stays in sight. Unknown (a game draws its own
     *  box), or a box across the middle: the lower half (the preview line shows the text anyway). */
    fun keysArea(fieldTop: Int?, fieldBottom: Int?, screenH: Int?): KeysArea {
        if (fieldTop == null || fieldBottom == null || screenH == null || screenH <= 0) return KeysArea.LOWER
        val lowerFrom = screenH * (1 - FIELD_KEYS_PART)
        return if (fieldBottom > lowerFrom && fieldTop >= lowerFrom) KeysArea.UPPER else KeysArea.LOWER
    }

    /** 1.5.1 (GitHub #169, review): [keysArea]'s read lands after the keys went up in the lower half (it runs off the main
     *  thread). They move to the half [read] only while they are still half-screen keys on the field's own screen ([onField]
     *  up, on [shownOn] == [field], in [shown] LOWER or UPPER, not FULL) and the half differs. */
    fun areaMoves(onField: Boolean, shownOn: Int?, field: Int, shown: KeysArea, read: KeysArea): Boolean =
        onField && shownOn == field && shown != KeysArea.FULL && read != KeysArea.FULL && read != shown

    /** 1.5.1 (review): the field the half was chosen for ([areaFor], a [fieldKey]) after a start of the input. Compose windows
     *  and WebView / Chrome pages give every box the same view (the same [fieldKey]), and going to another box there is a
     *  restart with no end of the input: a start that reads the box's place again ([reread], [areaReread]) drops it, so the
     *  half is chosen again from the box's place ([areaUntilRead] keeps the shown half meanwhile), and the keys never cover
     *  it. Otherwise kept. */
    fun areaAfterStart(areaFor: String?, reread: Boolean): String? = if (reread) null else areaFor

    /** 1.5.1 (review): a start reads its box's place again when it is a new field ([newField]), and also on ANY start while
     *  the keys are up on the field's screen ([keysUpOnField]): two boxes of a Compose window or of a Chrome / WebView page
     *  can look the same ([FieldSink.sameEditor]: one id, same options), so going to the next one is a "same box" restart.
     *  A real restart of the same box reads the same place, and [areaMoves] moves nothing then: no jump. */
    fun areaReread(newField: Boolean, keysUpOnField: Boolean): Boolean = newField || keysUpOnField

    /** 1.5.1 (review): the half the keys take while a box's place is being read ([areaMoves] corrects it once it lands). The
     *  half already shown ([shown]) while the keys are up as half-screen keys on that screen ([keysUpThere]): no LOWER then
     *  UPPER flicker and no window built twice. Else the lower half. */
    fun areaUntilRead(keysUpThere: Boolean, shown: KeysArea?): KeysArea =
        if (keysUpThere && shown != null && shown != KeysArea.FULL) shown else KeysArea.LOWER

    /** 1.5.1 (review): a new box started with half-screen keys already up on its screen ([keysOnField]) and no show request
     *  since ([askedSince]) nor a half chosen meanwhile ([areaChosen]): its place is read anyway, so the keys move away from
     *  it if needed. With a show request, that request chooses (never twice). */
    fun areaWithoutShow(keysOnField: Boolean, askedSince: Boolean, areaChosen: Boolean): Boolean =
        keysOnField && !askedSince && !areaChosen

    /** 1.5.1 (GitHub #169): the keys' overlay is kept out of screenshots for a [password] box, except when a TV mirrors its
     *  screen ([mirroredOnTv]): Android draws a secure window black on a mirror that isn't a secure screen, so the keys were
     *  black on the TV. The preview line still shows the password masked. */
    fun secureKeys(password: Boolean, mirroredOnTv: Boolean): Boolean = password && !mirroredOnTv

    /** 1.5.1 (GitHub #169): the thin keyboard window stays up beside the keys ([KeyboardSettings.thinBar], Eden and the yuzu
     *  family submit when no keyboard window shows). Keys on the other screen: as before. Keys on the field's own screen
     *  ([onField]): only on the device's top screen ([keysOnTop]: Android puts the keyboard window there, under the keys;
     *  for a field on a TV it would go to the top screen, out of sight). Never beside keys a TV refused ([ownUp]). */
    fun stripWithKeys(thinBar: Boolean, onField: Boolean, keysOnTop: Boolean, ownUp: Boolean): Boolean =
        thinBar && !ownUp && (!onField || keysOnTop)

    /** 1.5-beta4 (T1, T2): the TVs among [tvs] whose fields get their keys on the TV itself ([keysScreen]). Every TV, whatever
     *  the [layout] (H4 a, 2026-12-03): docked, and beside a lit bottom screen too (a TV showing its own apps, With a
     *  TV plugged in = Top, or AYN's option 0). Android puts the keyboard window for any field on a TV on the top screen
     *  (display 0's IME policy is the only LOCAL one), so the keyboard window drew nothing a TV user could see. */
    @Suppress("UNUSED_PARAMETER")
    fun tvKeys(layout: app.wayfinder.ScreenLayout, tvs: List<Int>): List<Int> = tvs

    /** 1.5-beta4 (T1, T6): the field's screen [display] and how it was found ([how], for the log). */
    data class FieldScreen(val display: Int, val how: FieldFrom)
    /** 1.5-beta4 (T6): where [fieldScreen] found the field's screen. */
    enum class FieldFrom { TEXT_BOX, OWN_WINDOW, TV_APP, TV_UNLISTED, KEYBOARD_WINDOW, FOCUS, TOP }

    /** 1.5-beta4 (fix round, K2): the field asking for keys is in Wayfinder's own process: its input binding's pid ([clientPid],
     *  null: no binding) is this one's ([myPid]). Its screen is then the one of Wayfinder's window with the focus. */
    fun ownClient(clientPid: Int?, myPid: Int): Boolean = clientPid != null && clientPid == myPid

    /** Fix round 12-03f: the screen of Wayfinder's own window that holds the field, from the screens of its focused windows
     *  ([displays]). Each screen keeps its own focused window on the Thor, so the Hub on one screen and the guide on the
     *  other can both have the focus: one screen among them, that one; several, the focus model's ([focus]) when it is one
     *  of them; else null, and the next sources decide (as before the fix round), never whichever window came first. */
    fun ownScreen(displays: List<Int>, focus: Int?): Int? {
        val d = displays.distinct()
        return when {
            d.size == 1 -> d[0]
            focus != null && focus in d -> focus
            else -> null
        }
    }

    /**
     * 1.5-beta4 (T1, GitHub #153): the screen of the field asking for keys. In order: the screen of the app's focused text box
     * as accessibility reads it ([editor]); with a TV that gets its own keys ([tvs], [tvKeys]), that TV when Wayfinder's
     * focus model ([focus]: Android's focused screen, the one the keyboard serves) is on it and an app's focused window is
     * there ([focusedApp], read only then); the keyboard window's own screen ([imeWindow]); the focus model; the top screen
     * ([top]). Why the TV step: a game, an emulator or a Unity box has no text box accessibility can see, and Android puts
     * the keyboard window for a field on a TV on the top screen, so the keyboard window's screen said "the top" for every
     * such field. Why the focus model and not the first screen with a focused app window: accessibility flags a focused
     * window on every screen, and the top screen (display 0, listed first) nearly always has one. Without a TV the order
     * is the one before (KeyboardTvTest).
     * 1.5-beta4 (fix round, K2 / K3 on the fake dock): accessibility may list no window at all for a screen (the
     * fake dock's simulated display: no `mWindowsForAccessibilityObserver` for it in the window dump), so neither the text box
     * nor the TV's focused app could ever be read there and the keyboard window's screen (the top) won: keys "shown" nowhere.
     * Two sources that don't need its list, the old path kept after them: [own], the screen of Wayfinder's own focused window
     * when the field is in Wayfinder's process ([ownClient]: the IME's input binding says whose field it is); and a TV the focus
     * model is on that accessibility doesn't list ([listed] false, read only then): Android serves the keyboard to the
     * focused screen's field, and nothing there can be checked ([FieldFrom.TV_UNLISTED]). A listed TV still needs an app's
     * focused window there, as before.
     */
    fun fieldScreen(editor: Int?, tvs: List<Int>, focusedApp: (Int) -> Boolean, imeWindow: Int?, focus: Int?, top: Int,
                    own: Int? = null, listed: (Int) -> Boolean = { true }): FieldScreen {
        if (editor != null) return FieldScreen(editor, FieldFrom.TEXT_BOX)
        if (own != null) return FieldScreen(own, FieldFrom.OWN_WINDOW)
        if (focus != null && focus in tvs) {
            if (!listed(focus)) return FieldScreen(focus, FieldFrom.TV_UNLISTED)
            if (focusedApp(focus)) return FieldScreen(focus, FieldFrom.TV_APP)
        }
        if (imeWindow != null) return FieldScreen(imeWindow, FieldFrom.KEYBOARD_WINDOW)
        if (focus != null) return FieldScreen(focus, FieldFrom.FOCUS)
        return FieldScreen(top, FieldFrom.TOP)
    }

    /** 1.5-beta4 (T4): what became of an overlay asked for ([KeyboardOverlay.show]): up; refused for want of a window token;
     *  no such screen; refused otherwise; no accessibility service to draw it. */
    enum class OverlayResult { UP, NO_TOKEN, NO_DISPLAY, FAILED, NO_SERVICE }
    /** WindowManager's words when a screen has no window token for the overlay. */
    private val NO_TOKEN_MESSAGE = Regex("token null is not valid")

    /** 1.5-beta4 (T4): an overlay WindowManager refused, from its message. "token null is not valid": the screen has no window
     *  token for accessibility (AOSP gives none to a simulated display, TYPE_OVERLAY: the fake dock). Anything else: refused. */
    fun overlayRefusal(message: String?): OverlayResult =
        if (message != null && NO_TOKEN_MESSAGE.containsMatchIn(message)) OverlayResult.NO_TOKEN else OverlayResult.FAILED

    /** 1.5-beta4 (T4, H2 a): the device's own lit screen for keys a TV refused (no overlay there): the top screen
     *  [top] when lit ([topLit], as far as Dock knows), else the bottom screen when lit ([second]: the bottom screen features
     *  use, [app.wayfinder.ScreenState.second], non-null only while it is lit beside the TV), else none: the keys close. The
     *  keyboard window is never the answer: Android puts a TV field's on the top screen, dark or not, and with no preview
     *  of the field. */
    fun refusedTvScreen(topLit: Boolean, top: Int, second: Int?): Int? = if (topLit) top else second

    /** 1.5-beta4 (T4): the keys meant for a TV field and refused there: full size on the device's own lit screen with the
     *  preview line and no move ([OWN_SCREEN], [refusedTvScreen]), or closed ([CLOSE]: no own screen lit, or refused there
     *  too), so they never count as up with nothing drawn (the pad would go to keys nobody sees, until B). */
    enum class TvRefusal { OWN_SCREEN, CLOSE }
    fun afterTvRefusal(ownUp: Boolean): TvRefusal = if (ownUp) TvRefusal.OWN_SCREEN else TvRefusal.CLOSE
    /** Review (batch 1): where the refusal's pill goes: the device's own screen the keys were tried on ([own], up there or
     *  refused there too), never a TV ([tvs]): the TV refused the keys' overlay, and Wayfinder's pills are the same kind of
     *  overlay (FocusCue), so it refuses the pill too and nothing shows. No own screen lit: null, no pill can show anywhere
     *  (the show request's log line says own=null). */
    fun refusalPillScreen(own: Int?, tvs: Collection<Int>): Int? = own?.takeIf { it !in tvs }

    /** 1.5-beta4 (T4): the one-time pill of keys a TV refused, per field ([fieldKey]: the app's and the box's ids; null =
     *  unknown, said every time): said when the field is not the one it was last said for ([saidFor]). */
    fun saysRefusal(fieldKey: String?, saidFor: String?): Boolean = fieldKey == null || fieldKey != saidFor
    fun fieldKey(packageName: String?, fieldId: Int): String? = packageName?.let { "$it/$fieldId" }

    /** 1.5-beta4 (T6): what a show request did, for its log line: the keyboard window asked for ([at] null), the overlay up
     *  ([up]), or refused and then on the device's own screen, closed or the keyboard window ([afterRefusal], null = not a TV
     *  field's: the window). */
    enum class ShowOutcome { IN_IME, OVERLAY, REFUSED_THEN_OWN_SCREEN, REFUSED_THEN_CLOSED, REFUSED_THEN_KEYBOARD_WINDOW }
    fun showOutcome(at: Int?, up: Boolean, afterRefusal: TvRefusal?): ShowOutcome = when {
        at == null -> ShowOutcome.IN_IME
        up -> ShowOutcome.OVERLAY
        afterRefusal == TvRefusal.OWN_SCREEN -> ShowOutcome.REFUSED_THEN_OWN_SCREEN
        afterRefusal == TvRefusal.CLOSE -> ShowOutcome.REFUSED_THEN_CLOSED
        else -> ShowOutcome.REFUSED_THEN_KEYBOARD_WINDOW
    }

    /** 1.5-beta2 (Q2): a hold of a controller button on the keys (ms) — A's accents ([ThorKeyboardService]), L2's Shift
     *  (here and on Keyboard & mouse, [app.wayfinder.deck.DeckState.shiftLet]). */
    const val HOLD_MS = 450L

    /** Q2 (GitHub D#127): L2 let go [heldMs] after its press, [used] = a key typed meanwhile. A tap (today's Shift: once,
     *  twice quickly = caps lock) is a press shorter than [HOLD_MS] with nothing typed; anything else was Shift held. */
    fun shiftTap(heldMs: Long, used: Boolean): Boolean = !used && heldMs < HOLD_MS

    /** 1.5-beta2 (Q6, GitHub D#127): a key held, its options open, the finger slid [dx] px from where it went down: the option
     *  lit of [count], one more each [step] px the way the options run ([rtl]: right to left), the first one where it was
     *  held (and back past it). */
    fun slidePick(dx: Float, step: Float, count: Int, rtl: Boolean = false): Int =
        if (count <= 0 || step <= 0f) 0 else ((if (rtl) -dx else dx) / step).toInt().coerceIn(0, count - 1)

    /** 1.5-beta2 (big test t7): a start of the input is a new field (the letters page, Shift off, the lit row kept:
     *  [KeyboardController.reset]) unless the app restarted the same box ([sameBox]: a restart, [FieldSink.sameEditor])
     *  while its keys stayed up. [keysClosed]: the keys closed since they last showed. Compose gives every box of a window
     *  one view and the same editor, so a box of Wayfinder's own opened after another came as a restart of the same box
     *  and kept the last box's page (symbols stayed symbols). Chrome's restart of the box being typed in (GitHub #129)
     *  keeps its keys up, and its page with them. */
    fun newField(sameBox: Boolean, keysClosed: Boolean): Boolean = !sameBox || keysClosed

    /** 1.5-beta2 (big test t8): the field's input type asks for text (any class but none). */
    fun typesText(inputType: Int?): Boolean =
        inputType != null && (inputType and android.text.InputType.TYPE_MASK_CLASS) != android.text.InputType.TYPE_NULL

    /** 1.5-beta2 (big test t8): the app's box went while the keys stay up: the input starts again on nothing to type
     *  into ([nowText] false) on the same view of the same app ([sameView]; review: another view that takes typing itself,
     *  a terminal's or a remote desktop's, is not a box that went) right after a box ([wasText]), and the keys are on the other
     *  screen ([keysAway]: an overlay, not the keyboard window). An app hides the keyboard through its window's insets
     *  (Compose does), which see only a keyboard WINDOW on that screen: with Keyboard's "Keep a thin bar" off there is none,
     *  so that hide reached nobody and the keys stayed up with the controller. A game whose view starts with no box (input
     *  type none) is not a box that went.
     *  1.5.1 (device pass 2026-12-13): with the thin bar on too ([keysAwayFor]). Wayfinder's own Search opened by an intent
     *  got a restart as type none on the same view ~300 ms after the keys showed and the keys saw no hide (which way is not
     *  proven: the window's View focus dropped while the box kept its ring, or the box's own hide lost on the way), and they
     *  stayed up with Enter as "new line" and A typing nothing. The thin bar only keeps a keyboard WINDOW up for the apps
     *  that watch it; the box is gone either way. The close still waits LEAVE_SETTLE_MS and is skipped by a new start or a
     *  show request (an app hopping to its next box, a game or terminal view that asks for the keys itself). */
    fun fieldGone(wasText: Boolean, nowText: Boolean, sameView: Boolean, keysAway: Boolean): Boolean =
        wasText && !nowText && sameView && keysAway

    /** 1.5.1 (device pass 2026-12-13, review): [fieldGone]'s keysAway. The keys on the other screen ([overlayUp]); with the
     *  thin bar off ([thinBar] false) as in 1.5-beta2, with it on only for a restart of the input ([restarting]: the logged
     *  dead start was one). A newly focused window of the same app (a Compose Dialog or focusable Popup, fieldId -1 like
     *  every Compose window) starts as a first connection: with the thin bar on it keeps the keys and their window, as in 1.5. */
    /** 1.5.1 (device pass 2026-12-13, cold Search open): the keys count as up for [keysAwayFor] when they are ([overlayUp]) or
     *  when a hide took them down [HIDDEN_GRACE_MS] or less before ([hiddenAt], uptime ms, 0 = none): the box's own hide can
     *  come just before its dead restart, and Android's show right after it then put the keys back up on nothing. */
    fun keysWereUp(overlayUp: Boolean, now: Long, hiddenAt: Long): Boolean =
        overlayUp || (hiddenAt > 0L && now - hiddenAt in 0L..HIDDEN_GRACE_MS)
    const val HIDDEN_GRACE_MS = 500L

    fun keysAwayFor(overlayUp: Boolean, thinBar: Boolean, restarting: Boolean): Boolean =
        overlayUp && (!thinBar || restarting)


    /** 1.5-beta2 (gv2 F2, h_diag A): a show of the keys right after a box went ([fieldGone]: [boxWent]) on what has nothing to
     *  type into ([typesNow] false) is Android's, not the app's: the app's hide reached nobody, so Android still counts the
     *  keys up and shows them again on the input that replaced the box (ATTACH_NEW_INPUT). Counted as a request, it stopped
     *  both closes of the box gone (the keys stayed up with the controller). A next box that types text still counts. */
    fun carriedOver(boxWent: Boolean, typesNow: Boolean): Boolean = boxWent && !typesNow

    /** 1.5-beta2 (gv2 F2): Start's done / go / search / send ([action]) closes the keys when they are on the other screen
     *  ([keysOnOther]), with "Keep a thin bar" on (1.4's, Eden) and off (no keyboard window on the box's screen: the app's
     *  own hide reached nobody). New line and next keep them. On the box's screen the app hides them itself, as before. */
    fun closesOnAction(keysOnOther: Boolean, action: EnterAction): Boolean =
        keysOnOther && action != EnterAction.NEWLINE && action != EnterAction.NEXT

    // ── 1.5.1 (kb, GitHub #160): keyboard QoL ──
    /** A held left stick or D-pad keeps moving: a step at once, the next after [HELD_FIRST_MS], then one each [HELD_EVERY_MS]
     *  (the Hub's and Keyboard & mouse's own repeat: ui.PadNav, deck.DeckHoldRules). */
    const val HELD_FIRST_MS = 400L
    const val HELD_EVERY_MS = 120L
    /** The stick's push that starts a step, the one under which it is let go, and how far a new direction must beat the held
     *  one to take over (without it a diagonal would flip between two directions every frame). */
    const val STICK_ON = 0.6f
    const val STICK_OFF = 0.3f
    const val STICK_SWITCH = 0.2f

    /** The direction the left stick at ([x], [y]) holds now, [held] = the one it held (null: none). Pure. */
    fun stickDir(x: Float, y: Float, held: Pair<Int, Int>?): Pair<Int, Int>? {
        val ax = abs(x); val ay = abs(y)
        val mag = maxOf(ax, ay)
        if (mag < STICK_OFF) return null
        val dominant = if (ax > ay) (if (x > 0) 1 else -1) to 0 else 0 to (if (y > 0) 1 else -1)
        val fresh = if (mag > STICK_ON) dominant else null
        if (held == null) return fresh
        val along = held.first * x + held.second * y                         // the stick's part along the held direction
        if (along < STICK_OFF) return fresh                                  // let go, or flicked the other way
        if (dominant != held && mag > STICK_ON && mag - along > STICK_SWITCH) return dominant
        return held
    }

    /** The D-pad's (a HAT axis on the Thor) direction from its two axes: vertical wins, as in the Hub's menus. Pure. */
    fun hatDir(hx: Int, hy: Int): Pair<Int, Int>? = when {
        hy != 0 -> 0 to hy.coerceIn(-1, 1)
        hx != 0 -> hx.coerceIn(-1, 1) to 0
        else -> null
    }

    /** A held direction keeps repeating, unless its step closed the accents ([popupBefore] open, [popupAfter] closed: Down
     *  closes them, and the repeat would then walk down the keys). */
    fun keepsRepeating(popupBefore: Boolean, popupAfter: Boolean): Boolean = !(popupBefore && !popupAfter)

    /** 1.5.1 (final review): [dir] is still the push whose step ended the repeat ([blocked], [keepsRepeating] false): it does
     *  nothing until the input lets go (null) or changes to another direction. Pure. */
    fun stillBlocked(dir: Pair<Int, Int>?, blocked: Pair<Int, Int>?): Boolean = blocked != null && dir == blocked

    /** The clipboard page's lit row after the copied text of row [deleted] went ([left] texts are left; the bottom row's index
     *  is then [left]): the next text slides up under the light; the last text gone, the bottom row. A light below the row
     *  that went moves up with its row; above it, it stays. Pure. */
    fun afterClipDelete(row: Int, deleted: Int, left: Int): Int = when {
        row < deleted -> row
        row == deleted -> if (left == 0) 0 else minOf(row, left - 1)
        else -> row - 1
    }

    /** 1.5.1 (kb, device pass 2026-12-13): the clipboard page's lit [row] after its list went from [was] to [now] (newest
     *  first; a text's row is its index, the bottom row's is the list's size): the bottom row stays the bottom row; a text
     *  still there keeps the light wherever it went (a new copy pushes it down a row); the lit text gone, the delete's rule
     *  ([afterClipDelete]: the next text slides up under the light, the last one gone the bottom row). Pure. */
    fun clipRowAfterChange(row: Int, was: List<String>, now: List<String>): Int {
        if (row >= was.size) return now.size
        val i = now.indexOf(was[row])
        return if (i >= 0) i else afterClipDelete(row, row, now.size)
    }

    /** 1.5.1 (kb, device pass 2026-12-13): as [clipRowAfterChange], for the key A went down on (#61): the bottom row stays the
     *  bottom row, a text still there is followed; the text gone, null (that A types nothing: never another text, never
     *  a bottom-row key that wasn't lit). Pure. */
    fun clipRowKept(row: Int, was: List<String>, now: List<String>): Int? {
        if (row >= was.size) return now.size
        return now.indexOf(was[row]).takeIf { it >= 0 }
    }

    /** 1.5.1 (kb, GitHub #160): X deletes the lit copied text: on the clipboard [page], no accents open ([popupOpen]), a copied
     *  text or its × lit ([lit]). Else X is Backspace, and only then does the Backspace key show X's badge (one X badge, on
     *  the key X acts on). Pure. */
    fun xDeletesClip(page: Page, lit: KeyKind?, popupOpen: Boolean): Boolean =
        page == Page.CLIPBOARD && !popupOpen && (lit == KeyKind.CLIP_ITEM || lit == KeyKind.CLIP_DELETE)

    /** The thin bar's height (dp) for Keyboard's "What the thin bar says" [barHints] ([KeyboardSettings.barHints]): 0 Full
     *  (34, as before), 1 Short (24), 2 Empty (1: never 0, the keyboard window must stay up for the games that watch it). */
    fun stripHeightDp(barHints: Int): Int = when (barHints) { 1 -> 24; 2 -> 1; else -> 34 }

    /** What the "Show the keyboard" combo does: Wayfinder Keyboard not the keyboard in use ([service] false), the keys up
     *  ([visible]: the same combo hides them), a text box to type in ([box]), or none. */
    enum class ComboAsk { CLOSE, SHOW, NOT_IN_USE, NO_BOX }
    fun comboAsk(service: Boolean, visible: Boolean, box: Boolean): ComboAsk = when {
        !service -> ComboAsk.NOT_IN_USE
        visible -> ComboAsk.CLOSE
        box -> ComboAsk.SHOW
        else -> ComboAsk.NO_BOX
    }
}

/** Build 18: the keyboard's own words (the move button, its keys, the typing line). GLOSSARY lines are the lead's. */
internal object KeyboardWords {
    /** KB2: the move button says what it does — the screen it sends the keys to is drawn beside it (ui.ScreenIcon). */
    const val MOVE_UP = "Move up"
    const val MOVE_DOWN = "Move down"
    fun move(toTop: Boolean): String = if (toTop) MOVE_UP else MOVE_DOWN

    /** KB2: the key that opens the controls legend (was "?"), and the empty preview's placeholder. */
    const val BUTTONS = "Buttons"
    const val TYPE_HERE = "Type here"

    /** 1.5-beta4 (T4, H2 a): keys a TV refused, shown on the device's own screen instead (once per field), or closed
     *  because no screen of its own is lit. */
    const val TV_KEYS_HERE = "The TV can't show the keys, so they're here"
    const val TV_NO_KEYS = "The TV can't show the keys"

    /** KB1 (decision H2): what picks the keys — the left stick, or the D-pad when Keyboard's switch says so (GitHub #11). */
    fun pickWith(dpadKeys: Boolean): String = if (dpadKeys) "D-pad" else "Left stick"

    /** KB3: the field's own Enter in words (b18r0 WI-1's action). */
    fun enterWord(a: EnterAction): String = when (a) {
        EnterAction.SEARCH -> "search"
        EnterAction.GO -> "go"
        EnterAction.SEND -> "send"
        EnterAction.NEXT -> "next"
        EnterAction.DONE -> "done"
        EnterAction.NEWLINE -> "new line"
    }

    /**
     * KB1 + KB3: the line on the field's screen while the keys are on the other one ("strip" mode) — where the keys are,
     * what picks them, then Start and the Back job as button tokens (A7: drawn as the hand's badges; GlyphText), each
     * with what it does. No "↵": the Enter key isn't on this screen. B "close", as the first-time tip and the Buttons
     * legend say it.
     */
    fun strip(screen: String, dpadKeys: Boolean, enter: EnterAction, look: app.wayfinder.PadLook): String =
        "Typing on the $screen · ${pickWith(dpadKeys)}: pick a key · " +                // b3zb: no emoji tag (rule 16)
            "${app.wayfinder.Say.key(app.wayfinder.ThorButton.START)} ${enterWord(enter)} · " +
            "${app.wayfinder.Say.keyMenu(app.wayfinder.ThorButton.B, look)} close"

    /** 1.5.1 (kb, GitHub #160): the thin bar's line for Keyboard's "What the thin bar says" ([KeyboardSettings.barHints]):
     *  0 Full ([strip], as before), 1 Short (where the keys are only, the full line's first piece), 2 Empty. */
    fun stripFor(barHints: Int, screen: String, dpadKeys: Boolean, enter: EnterAction, look: app.wayfinder.PadLook): String = when (barHints) {
        1 -> "Typing on the $screen"
        2 -> ""
        else -> strip(screen, dpadKeys, enter, look)
    }

    /** 1.5.1 (kb): the clipboard page with nothing copied (the deck's clipboard row says the same: one line to translate). */
    const val CLIP_EMPTY = "Nothing copied yet: copy some text and it shows here."
    /** 1.5.1 (kb): the clipboard page's legend line for X. */
    const val CLIP_DELETE = "Delete the lit text"
    /** 1.5.1 (kb): the "Show the keyboard" combo's pills: no box to type in; Wayfinder Keyboard isn't the keyboard in use
     *  ([place]: where to turn it on). */
    const val NO_BOX = "No text box to type in"
    fun notInUse(place: String): String = "This combo needs Wayfinder Keyboard as your keyboard ($place)"
}

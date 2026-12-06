package app.wayfinder

import android.view.KeyEvent
import org.json.JSONObject

/**
 * Input layer, phase 2 — what one app's controls become.
 * Buttons are PRINTED buttons (as on the Thor), whatever AYN's layout. Home and Back are never
 * remapped (plan §9, decision 3). Turned into the mapping engine's tokens by [engineTokens]
 * (fx/wfmap.h `wf_parse`); keyboard keys and Wayfinder actions are done by the app ("X" lines).
 */
sealed class RemapTarget {
    /** Another button of the pad (or a D-pad direction: [ThorButton.UP]…[ThorButton.RIGHT]). */
    data class Button(val b: ThorButton) : RemapTarget()
    object None : RemapTarget()
    /** 1.5-beta4 (H12 a): the Guide button (Xbox / PS) on the game's pad, held as long as the button is: Home's code
     *  (wfmap `k<src>=316`). Offered on [PadRemap.GUIDE_SOURCES] only (never A or B: a way out of every menu). An older app
     *  reads the token as nothing known and drops it. */
    object Guide : RemapTarget()
    /** A keyboard key (Android keycode + meta state: Ctrl / Alt / Shift). */
    data class Key(val code: Int, val meta: Int = 0) : RemapTarget()
    data class Action(val a: ThorAction) : RemapTarget()
    /** Several keyboard keys, in order (Ctrl + Shift + Esc): pressed in that order, held
     *  together, released in reverse — or, [inOrder], typed one after another. Modifiers are
     *  real keys here (Ctrl, Shift, Alt, Win). */
    data class Keys(val codes: List<Int>, val inOrder: Boolean = false) : RemapTarget()
    /** Several pad buttons at once (Select + Start) — Wayfinder's virtual presses (wfpad "p"). */
    data class Buttons(val bs: List<ThorButton>) : RemapTarget()
    /** A macro: steps played in order, once per press or again and again while held.
     *  [armed] false = kept but not played: an IMPORTED macro stays off until the user has
     *  looked at its steps and turned it on (2026-09-25). */
    data class Macro(val steps: List<MacroStep>, val repeat: Boolean = false, val armed: Boolean = true) : RemapTarget()
    /** A mouse button (0 left, 1 right, 2 middle) or the wheel (3 up, 4 down) — the input
     *  deck's virtual mouse. */
    data class Mouse(val b: Int) : RemapTarget()
    /** 1.5-beta3 (GitHub D#116): a finger on the game's screen at [x], [y] (permille of its width and height), held while the
     *  button is ([TouchTaps]): for games without controller support. One finger at a time. */
    data class Touch(val x: Int, val y: Int) : RemapTarget()

    fun label(): String = when (this) {
        is Button -> b.spoken
        None -> "Nothing"
        Guide -> "Guide (Xbox / PS)"
        is Key -> keyLabel(code, meta)
        is Keys -> codes.joinToString(if (inOrder) " › " else " + ") { keyName(it) }
        is Buttons -> bs.joinToString(" + ") { it.spoken }
        // 1.5-beta4 (D#128 P3): whole words, no English "s" put on in the sentence; a list, translated piece by piece
        is Macro -> listOf("Macro", if (steps.size == 1) "1 step" else "${steps.size} steps").joinToString(" · ") +
            (if (repeat) " · repeats" else "") + (if (!armed) " · off" else "")
        is Action -> a.title
        is Mouse -> MOUSE_NAMES.getOrElse(b) { "Mouse" }
        is Touch -> "Touch the screen (${x / 10} %, ${y / 10} %)"
    }

    fun token(): String = when (this) {
        is Button -> "btn:${b.name}"
        None -> "none"
        Guide -> "guide"
        is Key -> "key:$code:$meta"
        is Keys -> (if (inOrder) "keyseq:" else "keys:") + codes.joinToString(",")
        is Buttons -> "btns:" + bs.joinToString(",") { it.name }
        is Macro -> "macro:${if (repeat) 1 else 0}:" + steps.joinToString(";") { it.token() } + (if (armed) "" else ":off")
        is Action -> "act:${a.name}"
        is Mouse -> "mouse:$b"
        is Touch -> "touch:$x:$y"
    }

    companion object {
        fun fromToken(t: String): RemapTarget? = runCatching {
            val p = t.split(':')
            when (p[0]) {
                "btn" -> Button(ThorButton.valueOf(p[1]))
                "none" -> None
                "guide" -> Guide
                "key" -> Key(p[1].toInt(), p.getOrNull(2)?.toInt() ?: 0)
                "keys", "keyseq" -> p[1].split(',').mapNotNull { it.toIntOrNull() }.filter { it in 1..400 }.take(6)
                    .takeIf { it.isNotEmpty() }?.let { Keys(it, inOrder = p[0] == "keyseq") }
                "btns" -> p[1].split(',').mapNotNull { n -> runCatching { ThorButton.valueOf(n) }.getOrNull() }
                    .filter { it in PadRemap.OUTPUTS }.distinct().take(4).takeIf { it.isNotEmpty() }?.let { Buttons(it) }
                "macro" -> p.getOrElse(2) { "" }.split(';').mapNotNull { MacroStep.fromToken(it) }.take(MacroStep.MAX)
                    .takeIf { it.isNotEmpty() }?.let { Macro(it, p[1] == "1", armed = p.getOrNull(3) != "off") }
                "act" -> Action(ThorAction.valueOf(p[1]))
                "mouse" -> p[1].toInt().takeIf { it in 0..4 }?.let { Mouse(it) }
                "touch" -> Touch(p[1].toInt().coerceIn(0, 1000), p[2].toInt().coerceIn(0, 1000))     // 1.5-beta3 (D#116)
                else -> null
            }
        }.getOrNull()

        fun keyLabel(code: Int, meta: Int): String {
            val mods = buildList {
                if (meta and KeyEvent.META_CTRL_ON != 0) add("Ctrl")
                if (meta and KeyEvent.META_ALT_ON != 0) add("Alt")
                if (meta and KeyEvent.META_SHIFT_ON != 0) add("Shift")
            }
            val name = KEY_NAMES[code] ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").lowercase()
                .replaceFirstChar { it.uppercase() }
            return (mods + name).joinToString("+")
        }

        /** A key's short name (the keyboard tab's labels). */
        fun keyName(code: Int): String = KEY_NAMES[code] ?: EXTRA_NAMES[code]
            ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").lowercase().replaceFirstChar { it.uppercase() }

        private val EXTRA_NAMES = mapOf(
            KeyEvent.KEYCODE_CTRL_LEFT to "Ctrl", KeyEvent.KEYCODE_CTRL_RIGHT to "Ctrl", KeyEvent.KEYCODE_SHIFT_LEFT to "Shift",
            KeyEvent.KEYCODE_SHIFT_RIGHT to "Shift", KeyEvent.KEYCODE_ALT_LEFT to "Alt", KeyEvent.KEYCODE_ALT_RIGHT to "Alt",
            KeyEvent.KEYCODE_META_LEFT to "Win", KeyEvent.KEYCODE_META_RIGHT to "Win", KeyEvent.KEYCODE_MENU to "Menu",
            KeyEvent.KEYCODE_CAPS_LOCK to "Caps", KeyEvent.KEYCODE_GRAVE to "`", KeyEvent.KEYCODE_MINUS to "-",
            KeyEvent.KEYCODE_EQUALS to "=", KeyEvent.KEYCODE_LEFT_BRACKET to "[", KeyEvent.KEYCODE_RIGHT_BRACKET to "]",
            KeyEvent.KEYCODE_BACKSLASH to "\\", KeyEvent.KEYCODE_SEMICOLON to ";", KeyEvent.KEYCODE_APOSTROPHE to "'",
            KeyEvent.KEYCODE_COMMA to ",", KeyEvent.KEYCODE_PERIOD to ".", KeyEvent.KEYCODE_SLASH to "/",
            KeyEvent.KEYCODE_SYSRQ to "PrtSc", KeyEvent.KEYCODE_SCROLL_LOCK to "ScrLk", KeyEvent.KEYCODE_BREAK to "Pause",
            KeyEvent.KEYCODE_INSERT to "Ins", KeyEvent.KEYCODE_NUM_LOCK to "NumLk",
            KeyEvent.KEYCODE_NUMPAD_DIVIDE to "Num /", KeyEvent.KEYCODE_NUMPAD_MULTIPLY to "Num *", KeyEvent.KEYCODE_NUMPAD_SUBTRACT to "Num −",
            KeyEvent.KEYCODE_NUMPAD_ADD to "Num +", KeyEvent.KEYCODE_NUMPAD_ENTER to "Num Enter", KeyEvent.KEYCODE_NUMPAD_DOT to "Num .",
            KeyEvent.KEYCODE_VOLUME_DOWN to "Vol −", KeyEvent.KEYCODE_VOLUME_UP to "Vol +", KeyEvent.KEYCODE_VOLUME_MUTE to "Mute",
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to "Prev", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "Play", KeyEvent.KEYCODE_MEDIA_NEXT to "Next",
            KeyEvent.KEYCODE_MEDIA_STOP to "Stop", KeyEvent.KEYCODE_BACK to "Web ◀", KeyEvent.KEYCODE_FORWARD to "Web ▶",
        ) + (0..9).associate { (KeyEvent.KEYCODE_NUMPAD_0 + it) to "Num $it" }

        /** The meta state a modifier key adds while it's held. */
        fun metaOf(code: Int): Int = when (code) {
            KeyEvent.KEYCODE_CTRL_LEFT -> KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
            KeyEvent.KEYCODE_CTRL_RIGHT -> KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_RIGHT_ON
            KeyEvent.KEYCODE_SHIFT_LEFT -> KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
            KeyEvent.KEYCODE_SHIFT_RIGHT -> KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_RIGHT_ON
            KeyEvent.KEYCODE_ALT_LEFT -> KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
            KeyEvent.KEYCODE_ALT_RIGHT -> KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON
            KeyEvent.KEYCODE_META_LEFT -> KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
            KeyEvent.KEYCODE_META_RIGHT -> KeyEvent.META_META_ON or KeyEvent.META_META_RIGHT_ON
            else -> 0
        }

        val MOUSE_NAMES = listOf("Left click", "Right click", "Middle click", "Wheel up", "Wheel down")
        /** 1.5-beta3 b3zb (gc_words 1.3, 2.3): the most keys one button presses (the key picker's limit; its line says it). */
        const val MAX_KEYS = 6

        /** Short names for the keys offered in the picker. */
        val KEY_NAMES = mapOf(
            KeyEvent.KEYCODE_ESCAPE to "Esc", KeyEvent.KEYCODE_ENTER to "Enter", KeyEvent.KEYCODE_SPACE to "Space",
            KeyEvent.KEYCODE_TAB to "Tab", KeyEvent.KEYCODE_DEL to "Backspace", KeyEvent.KEYCODE_FORWARD_DEL to "Delete",
            KeyEvent.KEYCODE_DPAD_UP to "↑", KeyEvent.KEYCODE_DPAD_DOWN to "↓", KeyEvent.KEYCODE_DPAD_LEFT to "←",
            KeyEvent.KEYCODE_DPAD_RIGHT to "→", KeyEvent.KEYCODE_PAGE_UP to "PgUp", KeyEvent.KEYCODE_PAGE_DOWN to "PgDn",
            KeyEvent.KEYCODE_MOVE_HOME to "Home", KeyEvent.KEYCODE_MOVE_END to "End",
        ) + (1..12).associate { (KeyEvent.KEYCODE_F1 + it - 1) to "F$it" } +
            ('A'..'Z').associate { (KeyEvent.KEYCODE_A + (it - 'A')) to it.toString() } +
            (0..9).associate { (KeyEvent.KEYCODE_0 + it) to it.toString() }
    }
}

/** How a button fires (ordinal = the engine's value, fx/wfmap.h `fire`, for the first three).
 *  Long / double press give the button a second output ([PadRemap.alt]) — done by the app. Stored by its name (never
 *  [label]). 1.5-beta3 step G (phase 2, study Q12, mockup 7b): the public names are the button panel's pictures' words
 *  (were Normal / Turbo / Toggle / Long press / Double press); [word] is the name inside a sentence or a tag. */
enum class Fire(val label: String, val word: String) {
    NORMAL("One press", "one press"), TURBO("Rapid", "rapid"), TOGGLE("Stays on", "stays on"), LONG("Hold: 2nd", "hold"),
    DOUBLE("Twice: 2nd", "twice");
    val hasAlt get() = this == LONG || this == DOUBLE
}

/** One step of a macro: an output held for [hold] ms, then a [gap] ms pause. */
data class MacroStep(val out: RemapTarget, val hold: Int = 60, val gap: Int = 60) {
    fun token(): String = when (out) {
        is RemapTarget.Button -> "p.${out.b.name}"
        is RemapTarget.Key -> "k.${out.code}"
        is RemapTarget.Mouse -> "m.${out.b}"
        else -> "p.A"
    } + ".$hold.$gap"
    companion object {
        const val MAX = 20
        /** A step's output: a pad button (D-pad too), one keyboard key or a mouse button. */
        fun fromToken(t: String): MacroStep? = runCatching {
            val p = t.split('.')
            val out = when (p[0]) {
                "p" -> RemapTarget.Button(ThorButton.valueOf(p[1]).takeIf { it in PadRemap.OUTPUTS }!!)
                "k" -> RemapTarget.Key(p[1].toInt().takeIf { it in 1..400 }!!)
                "m" -> RemapTarget.Mouse(p[1].toInt().takeIf { it in 0..2 }!!)
                else -> null
            } ?: return null
            MacroStep(out, p[2].toInt().coerceIn(10, 5000), p[3].toInt().coerceIn(0, 5000))
        }.getOrNull()
    }
}

/** Two buttons pressed together → [target] (neither reaches the game while it's held). */
data class Chord(val a: ThorButton, val b: ThorButton, val target: RemapTarget) {
    fun has(x: ThorButton) = x == a || x == b
}

/** 1.3 — what a stick does for this app: itself, or it's Wayfinder's (fx/wfmap.h `apl` / `apr`, the
 *  game then sees it centred): the mouse pointer, the mouse wheel, or 4 keys. */
enum class StickUse(val label: String, val caption: String) {
    STICK("Stick", "as usual"), MOUSE("Mouse", "moves the pointer"), SCROLL("Scroll", "the mouse wheel"), KEYS("4 keys", "arrows or W A S D"),
    /** 1.5-beta3 (GitHub D#117): flick stick, for games aimed with the mouse: point the stick and the view turns that way at
     *  once; rotate it to keep turning. [StickJob.turn] = the mouse travel of one full turn in that game. */
    FLICK("Flick", "point to turn")
}

/** 1.3 — a stick's job. [speed] 1..10 (mouse, scroll); [wasd] = W A S D instead of the arrow keys. The
 *  stick's own shape (deadzone, full at, response) applies, with a deadzone of at least 10 %. 1.5-beta3 (GitHub D#133):
 *  [buttons], with [StickUse.KEYS]: the four directions press these controller buttons instead of keys (up, down, left,
 *  right; [DIR_BUTTONS] only), the same thresholds. */
data class StickJob(val use: StickUse = StickUse.STICK, val speed: Int = 5, val wasd: Boolean = false,
                    val buttons: List<ThorButton>? = null, val turn: Int = FLICK_TURN) {
    val isDefault get() = use == StickUse.STICK
    val summary: String get() = when (use) {
        // b3zb (gc_words 1.2): words, no emoji tags (SourceRulesTest rule 16)
        StickUse.STICK -> "Stick"; StickUse.MOUSE -> "Mouse"; StickUse.SCROLL -> "Scroll"
        StickUse.KEYS -> buttons?.joinToString(" ") { it.printed } ?: if (wasd) "W A S D" else "Arrow keys"
        StickUse.FLICK -> "Flick"
    }
    fun toJson(): JSONObject = JSONObject().put("u", use.name).put("s", speed).put("k", wasd)
        .apply { buttons?.let { put("b", it.joinToString(",") { b -> b.name }) } }    // 1.5-beta3 (D#133): an older app ignores it
        .apply { if (turn != FLICK_TURN) put("t", turn) }                             // 1.5-beta3 (D#117)
    companion object {
        /** 1.5-beta3 (GitHub D#133): what a direction may press: the face buttons, the shoulders, the triggers, the stick
         *  clicks, Start and Select (never Home, Back or the AYN button). */
        val DIR_BUTTONS = listOf(ThorButton.A, ThorButton.B, ThorButton.X, ThorButton.Y, ThorButton.L1, ThorButton.R1,
            ThorButton.L2, ThorButton.R2, ThorButton.L3, ThorButton.R3, ThorButton.START, ThorButton.SELECT)
        /** 1.5-beta3 (GitHub D#117): flick stick's full turn, mouse pixels (many PC games: 3600 at their default speed). */
        const val FLICK_TURN = 3600
        val TURN_STEPS = listOf(600, 900, 1200, 1800, 2400, 3000, 3600, 4800, 6000, 7200, 9000, 12000, 16000, 20000)
        /** The first pick: where the face buttons sit (up Y, down A, left X, right B). */
        val FACE = listOf(ThorButton.Y, ThorButton.A, ThorButton.X, ThorButton.B)
        fun buttonsOf(s: String?): List<ThorButton>? = s?.split(',')?.mapNotNull { n -> runCatching { ThorButton.valueOf(n) }.getOrNull()?.takeIf { it in DIR_BUTTONS } }
            ?.takeIf { it.size == 4 }
        fun fromJson(o: JSONObject?): StickJob = o?.let {
            StickJob(runCatching { StickUse.valueOf(it.optString("u")) }.getOrDefault(StickUse.STICK), it.optInt("s", 5).coerceIn(1, 10), it.optBoolean("k"),
                buttonsOf(it.optString("b", "").takeIf { s -> s.isNotEmpty() }), it.optInt("t", FLICK_TURN).coerceIn(300, 40000))
        }?.takeIf { !it.isDefault } ?: StickJob()
    }
}

/** b19 (GitHub #96): both sticks move one of the game's sticks (fx/wfmap.h `ms=1|2`): [LEFT] = the right stick also works as
 *  the left one (both move the game's left stick, the one pushed further wins; the game's right stick rests), [RIGHT] the
 *  mirror. [wire] = the engine's value. Opt-in per game, on the stick's page ("What the stick does"). */
enum class StickMerge(val wire: Int) {
    NONE(0), LEFT(1), RIGHT(2);
    companion object {
        /** The merge stick [side] (0 left, 1 right) makes when it works as the other one: the right one as the left ([LEFT]). */
        fun from(side: Int) = if (side == 1) LEFT else RIGHT
        /** The engine's value read back (files, backups): anything but 1 or 2 = [NONE]. */
        fun ofWire(n: Int) = values().firstOrNull { it != NONE && it.wire == n } ?: NONE
    }
}

/** Round 8: a stick's shape. [dead] % inner deadzone (0..30, hides drift), [full] % where full
 *  deflection is reached (70..100), [curve] 0 linear · 1 precise centre · 2 fast. Values clamped on
 *  read: they also come from shared files and backups. */
data class StickShape(val dead: Int = 0, val full: Int = 100, val curve: Int = 0) {
    val isDefault get() = this == StickShape()
    fun toJson(): JSONObject = JSONObject().put("d", dead).put("o", full).put("c", curve)
    fun tokens(side: String): List<String> = buildList {
        if (dead != 0) add("dz$side=${dead.coerceIn(0, 30)}")
        if (full != 100) add("oz$side=${full.coerceIn(70, 100)}")
        if (curve != 0) add("cv$side=${curve.coerceIn(0, 2)}")
    }
    companion object {
        fun fromJson(o: JSONObject?): StickShape = o?.let {
            StickShape(it.optInt("d", 0).coerceIn(0, 30), it.optInt("o", 100).coerceIn(70, 100), it.optInt("c", 0).coerceIn(0, 2))
        } ?: StickShape()
    }
}

data class PadRemap(
    val buttons: Map<ThorButton, RemapTarget> = emptyMap(),
    val swapSticks: Boolean = false,
    val invertLeftY: Boolean = false,
    val invertRightY: Boolean = false,
    /** D-pad drives the left stick and the left stick the D-pad. */
    val dpadStick: Boolean = false,
    /** L2 / R2 are all-or-nothing (full press as soon as they click). */
    val digitalTriggers: Boolean = false,
    /** How a button fires (what it becomes stays in [buttons]); missing = normal. */
    val fire: Map<ThorButton, Fire> = emptyMap(),
    /** Turbo presses per second ([PadRemap.TURBO_HZ] at first). */
    val turboHz: Int = PadRemap.TURBO_HZ,
    /** Gyro as mouse / stick (the app's [GyroEngine]; the stick through wfpad "g"). */
    val gyro: GyroSettings = GyroSettings(),
    /** The second output of a long / double press button ([fire]). */
    val alt: Map<ThorButton, RemapTarget> = emptyMap(),
    /** Button pairs pressed together (max [MAX_CHORDS]). */
    val chords: List<Chord> = emptyList(),
    /** Round 8 — each PHYSICAL stick's shape (drift deadzone, full at, response) and the triggers'
     *  range, done in wfpad (fx/wfmap.h `wf_shape`). Default = untouched (or the all-games default). */
    val stickL: StickShape = StickShape(),
    val stickR: StickShape = StickShape(),
    val trigStart: Int = 0,
    val trigFull: Int = 100,
    /** Hold-to-shift (§6l): this button, held, gives the others their [shifted] job; null = none (default). */
    val shift: ThorButton? = null,
    val shifted: Map<ThorButton, RemapTarget> = emptyMap(),
    /** 1.3 — each PHYSICAL stick's job: itself (default), or the mouse / wheel / 4 keys (Wayfinder plays it). */
    val jobL: StickJob = StickJob(),
    val jobR: StickJob = StickJob(),
    /** 1.3 (GitHub #19): left / right inverted (old camera controls). */
    val invertLeftX: Boolean = false,
    val invertRightX: Boolean = false,
    /** dev build 16 (WP4): a connected controller's parts by evdev code → evdev code (0xffff nothing) where the part or what
     *  it becomes isn't one of the Thor's buttons (Home 0x13c, SL 0x132, SR 0x135) — run by its reader as written
     *  (`k0x132=0x13c`). Only in a controller's own controls ([PadProfiles]); the Thor's are [forThor]-stripped. A Thor
     *  button with a Thor target stays in [buttons] (the drawing and the bind popup edit it there). Codes, not targets: no
     *  [ThorButton] exists for SL / SR, and the app's engine plays only the Thor's codes (ExtEngine.handle). */
    val pads: Map<Int, Int> = emptyMap(),
    /** How such a part — or a D-pad direction its reader fires (the older own controls) — fires: 1 turbo · 2 toggle. */
    val padFire: Map<Int, Int> = emptyMap(),
    /** b19 (GitHub #96): both sticks move one of the game's sticks ([StickMerge]). Never with [swapSticks] (`sw` means nothing
     *  then): [withAsOther], [withStickJob], [withSwap] and [fromJson] keep them apart. */
    val bothSticks: StickMerge = StickMerge.NONE,
    /** 1.5-beta3 (GitHub D#132): the D-pad ALSO moves the game's left stick (it wins while pressed); the left stick stays the
     *  left stick and the D-pad rests for the game (`dl=2`). Never with [dpadStick] (the swap): [withDpad] keeps them apart. */
    val dpadAlso: Boolean = false,
    /** 1.5-beta4 (Mouse mode, 2026-12-03: the triggers click): a trigger whose job is Wayfinder's is pressed by its pull
     *  too, with hysteresis (`tp=1`, fx/wfmap.h `wf_pull_ext`): AYN's "Analog" L2 / R2 send no key. Mouse mode's controls only
     *  ([MouseModeRules.remap]): never stored, never on a page ([toJson] and [changes] leave it out). */
    val trigPull: Boolean = false,
) {
    val isEmpty get() = this == PadRemap()
    val trigRanged get() = trigStart != 0 || trigFull != 100
    val changes: Int get() = (buttons.keys + fire.keys).size + chords.size +
        listOf(swapSticks, invertLeftY, invertRightY, dpadStick, dpadAlso, digitalTriggers, gyro.isOn,
            !stickL.isDefault, !stickR.isDefault, trigRanged, shift != null, !jobL.isDefault, !jobR.isDefault,
            invertLeftX, invertRightX, bothSticks != StickMerge.NONE).count { it } +
            (if (shift != null) shifted.size else 0) +
            pads.size + padFire.keys.count { BY_CODE[it]?.let { b -> b in fire } != true }

    // ── dev build 16 (WP4): a controller's own parts (WP5's drawing, WP6's rows read and write them here) ──
    /** What pad part [code] becomes in [pads] (a code; 0xffff nothing) — null = not there: itself, or a Thor button's job in
     *  [buttons]. */
    fun part(code: Int): Int? = pads[code]
    /** [part] as a target the pages can name: a Thor button or D-pad direction (Home too), [RemapTarget.None] — null =
     *  itself, or SL / SR (no [ThorButton]: [part] says which). */
    fun partTarget(code: Int): RemapTarget? = pads[code]?.let { d ->
        when {
            d == 0xffff -> RemapTarget.None
            BY_CODE[d] != null -> RemapTarget.Button(BY_CODE.getValue(d))
            d == HOME_CODE -> RemapTarget.Button(ThorButton.HOME)
            else -> null
        }
    }
    /** How pad part [code] fires in [padFire] (turbo / toggle) — null = normally, or a Thor button's [fire]. */
    fun partFire(code: Int): Fire? = when (padFire[code]) { 1 -> Fire.TURBO; 2 -> Fire.TOGGLE; else -> null }
    /** Part [code] becomes [dest] (null or itself = itself): a Thor button becoming a Thor button (or nothing) goes to
     *  [buttons], anything else to [pads] — the other map's entry for it is cleared. Codes not a controller's: unchanged. */
    fun withPart(code: Int, dest: Int?): PadRemap {
        if (code !in PAD_CODES || (dest != null && dest != 0xffff && dest !in PAD_CODES)) return this
        val b = BY_CODE[code]
        val d = dest?.takeIf { it != code }
        val inButtons = b != null && d != null && (d == 0xffff || BY_CODE[d] != null)
        val t: RemapTarget? = if (!inButtons) null else if (d == 0xffff) RemapTarget.None else RemapTarget.Button(BY_CODE.getValue(d!!))
        return copy(
            buttons = when { b == null -> buttons; t != null -> buttons + (b to t); else -> buttons - b },
            pads = if (d == null || inButtons) pads - code else pads + (code to d))
    }
    /** How part [code] fires (1 turbo · 2 toggle · null normally): a Thor button (not the D-pad) in [fire], anything else in
     *  [padFire] (its reader fires it). */
    fun withPartFire(code: Int, f: Int?): PadRemap {
        if (code !in PAD_CODES) return this
        val v = f?.takeIf { it in 1..2 }
        val b = BY_CODE[code]?.takeIf { !it.isDpad }
        return if (b != null) copy(fire = if (v == null) fire - b else fire + (b to Fire.values()[v]), padFire = padFire - code)
        else copy(padFire = if (v == null) padFire - code else padFire + (code to v))
    }
    /** The Thor's controls: no controller part in them (wfpad would refuse the whole profile: the Thor's pad has no SL). */
    fun forThor() = if (pads.isEmpty() && padFire.isEmpty()) this else copy(pads = emptyMap(), padFire = emptyMap())
    /** A controller's own controls: no Thor gyro in them (its motion aim is its own, ExtPadsCtl.gyroFor). */
    fun forPad() = if (gyro == GyroSettings()) this else copy(gyro = GyroSettings())

    // ── b19 (GitHub #96): a stick that also works as the other one. The page calls only these (one choice per stick) ──
    /** Stick [side] (0 left, 1 right) also moves the other one's game stick ([bothSticks] comes from it). */
    fun asOther(side: Int): Boolean = bothSticks != StickMerge.NONE && bothSticks == StickMerge.from(side)
    /** Its page's choice "Left stick" (the right one's page; "Right stick" on the left one's). On: [bothSticks] from [side], that
     *  stick's job back to Stick (it is the game's again), no swap; a merge from the other stick is replaced. Off: no merge
     *  from it. */
    fun withAsOther(side: Int, on: Boolean): PadRemap = when {
        on -> (if (side == 0) copy(jobL = StickJob()) else copy(jobR = StickJob())).copy(bothSticks = StickMerge.from(side), swapSticks = false)
        asOther(side) -> copy(bothSticks = StickMerge.NONE)
        else -> this
    }
    /** Stick [side]'s job (Stick, Mouse, Scroll, 4 keys): any of them ends a merge that came from this stick; one from the
     *  other stick stays (the left stick as the mouse while the right one walks). */
    fun withStickJob(side: Int, job: StickJob): PadRemap {
        val r = if (side == 0) copy(jobL = job) else copy(jobR = job)
        return if (asOther(side)) r.copy(bothSticks = StickMerge.NONE) else r
    }
    /** 1.5-beta3 (GitHub D#132): the D-pad's one choice: 0 itself · 1 swapped with the left stick · 2 also the left stick. */
    val dpadMode: Int get() = if (dpadStick) 1 else if (dpadAlso) 2 else 0
    fun withDpad(mode: Int): PadRemap = copy(dpadStick = mode == 1, dpadAlso = mode == 2)
    /** "Swap with the … stick" and the Swap preset: on ends a merge. */
    fun withSwap(on: Boolean): PadRemap = copy(swapSticks = on, bothSticks = if (on) StickMerge.NONE else bothSticks)
    /** The game stick stick [side] moves as its page names it ("Left stick" for the right one), null = none. */
    fun asOtherName(side: Int): String? = if (asOther(side)) STICK_NAMES[1 - side] else null

    /** b19: the chords that can fire. Not one with the [shift] button: pressing it opens its gate (its partner under it is its
     *  Shift layer's), and its partner first refuses its press. Kept in [chords] (the user's list; ExtEngine's chord ids stay
     *  its indexes there), only not played: its buttons aren't the app's for it, so the shift's lone tap stays the copy's own
     *  and its partner reaches the game at once. */
    val liveChords: List<Chord> get() = shift?.let { sh -> chords.filterNot { it.has(sh) } } ?: chords

    /** This button is played by the app (ExtEngine): a target the engine can't do alone, a
     *  long / double press, or a chord member ([liveChords]). The engine sends its presses as "X" lines. */
    fun byApp(src: ThorButton): Boolean {
        val t = buttons[src]
        return (t != null && t !is RemapTarget.Button && t != RemapTarget.None && t != RemapTarget.Guide) ||
            fire[src]?.hasAlt == true || liveChords.any { it.has(src) } ||
            (src.isDpad && fire[src] != null)          // 1.3: a D-pad direction's turbo / toggle: the app does it
    }

    fun toJson(): JSONObject = JSONObject()
        .put("b", JSONObject().apply { buttons.forEach { (k, v) -> put(k.name, v.token()) } })
        .put("sw", swapSticks).put("il", invertLeftY).put("ir", invertRightY)
        .put("dl", dpadStick).put("td", digitalTriggers).put("xl", invertLeftX).put("xr", invertRightX)
        .put("f", JSONObject().apply { fire.forEach { (k, v) -> put(k.name, v.name) } })
        .put("tr", turboHz)
        .apply { if (gyro != GyroSettings()) put("g", gyro.toJson()) }
        .apply { if (alt.isNotEmpty()) put("a", JSONObject().apply { alt.forEach { (k, v) -> put(k.name, v.token()) } }) }
        .apply { if (chords.isNotEmpty()) put("c", org.json.JSONArray().apply {
            chords.forEach { put(JSONObject().put("a", it.a.name).put("b", it.b.name).put("t", it.target.token())) } }) }
        .apply { if (!stickL.isDefault) put("sl", stickL.toJson()); if (!stickR.isDefault) put("sr", stickR.toJson()) }
        .apply { if (trigRanged) put("ts", trigStart).put("tf", trigFull) }
        .apply { shift?.let { put("sh", it.name) }; if (shifted.isNotEmpty()) put("shl", JSONObject().apply { shifted.forEach { (k, v) -> put(k.name, v.token()) } }) }
        .apply { if (!jobL.isDefault) put("jl", jobL.toJson()); if (!jobR.isDefault) put("jr", jobR.toJson()) }
        .apply { if (bothSticks != StickMerge.NONE) put("ms", bothSticks.wire) }      // b19 (#96): an older app ignores it
        .apply { if (dpadAlso && !dpadStick) put("da", true) }                       // 1.5-beta3 (D#132): an older app ignores it
        .apply { if (pads.isNotEmpty()) put("pk", JSONObject().apply { pads.forEach { (k, v) -> put("0x${k.toString(16)}", v) } }) }
        .apply { if (padFire.isNotEmpty()) put("pf", JSONObject().apply { padFire.forEach { (k, v) -> put("0x${k.toString(16)}", v) } }) }

    /** Tokens for the mapping engine (fx/wfmap.h `wf_parse`). */
    fun engineTokens(): String = buildList {
        for (src in SOURCES) {
            val s = outCode(src) ?: continue
            val t = buttons[src]
            val d = when {
                byApp(src) -> 0xfffe
                t is RemapTarget.Button -> if (t.b.isDpad) DPAD[t.b] else CODE[t.b]
                t == RemapTarget.None -> 0xffff
                t == RemapTarget.Guide -> HOME_CODE                      // 1.5-beta4 (H12 a): the engine holds MODE on the copy
                else -> null
            } ?: continue
            add("k0x${s.toString(16)}=$d")
        }
        // dev build 16 (WP4): a controller's parts that aren't the Thor's, as written (a Thor button's job in [buttons] wins)
        for ((s, d) in pads.toSortedMap()) if (BY_CODE[s]?.let { it in buttons } != true) add("k0x${s.toString(16)}=0x${d.toString(16)}")
        // turbo / toggle on what the game gets (the app's buttons: the app does it — "X" lines)
        for ((src, f) in fire) {
            if (byApp(src) || f.hasAlt || src.isDpad) continue
            CODE[src]?.let { add("f0x${it.toString(16)}=${f.ordinal}") }
        }
        for ((s, f) in padFire.toSortedMap()) if (BY_CODE[s]?.let { fire.containsKey(it) } != true) add("f0x${s.toString(16)}=$f")
        if ((fire.isNotEmpty() || padFire.isNotEmpty()) && turboHz != TURBO_HZ) add("tr=${turboHz.coerceIn(2, 30)}")
        // b19 (GitHub #96): both sticks on one, in the swap's place (never both: `sw` means nothing with `ms`)
        if (bothSticks != StickMerge.NONE) add("ms=${bothSticks.wire}") else if (swapSticks) add("sw=1")
        if (dpadStick) add("dl=1") else if (dpadAlso) add("dl=2")      // 1.5-beta3 (GitHub D#132)
        if (invertLeftY) add("il=1")
        if (invertRightY) add("ir=1")
        if (invertLeftX) add("xl=1")
        if (invertRightX) add("xr=1")
        if (digitalTriggers) add("td=1")
        addAll(stickL.tokens("l")); addAll(stickR.tokens("r"))
        if (trigRanged) { add("tlo=${trigStart.coerceIn(0, 50)}"); add("thi=${trigFull.coerceIn(50, 100)}") }
        shift?.let { b -> CODE[b]?.let { add("sh=0x${it.toString(16)}") } }
        if (!jobL.isDefault) add("apl=1")
        if (!jobR.isDefault) add("apr=1")
        if (trigPull) add("tp=1")                                        // 1.5-beta4: Mouse mode's triggers (wfpad and wfhid ship with it)
    }.joinToString(" ")

    companion object {
        /** The pad's buttons that can be remapped (not Home / Back). */
        val BUTTONS = listOf(
            ThorButton.A, ThorButton.B, ThorButton.X, ThorButton.Y, ThorButton.L1, ThorButton.R1,
            ThorButton.L2, ThorButton.R2, ThorButton.L3, ThorButton.R3, ThorButton.SELECT, ThorButton.START,
        )
        /** 1.3: the D-pad's directions, each remappable on its own (GitHub #9: browsing). */
        val DIRS = listOf(ThorButton.UP, ThorButton.DOWN, ThorButton.LEFT, ThorButton.RIGHT)
        /** Everything that can be remapped: the buttons and the D-pad's directions. */
        val SOURCES = BUTTONS + DIRS
        /** 1.5-beta4 (H12 a): the buttons that may be the Guide: all but A and B (the way out of every menu stays). */
        val GUIDE_SOURCES = BUTTONS - ThorButton.A - ThorButton.B
        /** Printed button → the pad's evdev code in Nintendo ("Odin") numbering (fx/wfmap.h). */
        val CODE = mapOf(
            ThorButton.A to 0x130, ThorButton.B to 0x131, ThorButton.X to 0x133, ThorButton.Y to 0x134,
            ThorButton.L1 to 0x136, ThorButton.R1 to 0x137, ThorButton.L2 to 0x138, ThorButton.R2 to 0x139,
            ThorButton.SELECT to 0x13a, ThorButton.START to 0x13b, ThorButton.L3 to 0x13d, ThorButton.R3 to 0x13e,
        )
        val DPAD = mapOf(ThorButton.UP to 0x220, ThorButton.DOWN to 0x221, ThorButton.LEFT to 0x222, ThorButton.RIGHT to 0x223)
        /** What Wayfinder can press on the game's pad (combos, macros): the buttons + D-pad. */
        val OUTPUTS = BUTTONS + DIRS
        const val MAX_CHORDS = 4
        /** 1.5-beta3 b3zb (gc_words 2.3): Rapid's presses a second at first (the engine's [turboHz]; the help text says it). */
        const val TURBO_HZ = 12
        /** The buttons that can be the shift button (ones games rarely need held). */
        val SHIFTS = listOf(ThorButton.SELECT, ThorButton.START, ThorButton.L3, ThorButton.R3)
        /** The sticks' names on screen, [0] left, [1] right (b19, #96: the choice that makes one work as the other). */
        val STICK_NAMES = listOf("Left stick", "Right stick")
        /** A button's or D-pad direction's (0x220..0x223) code in the engine: what wfpad's virtual presses
         *  take (`p <code> <0|1>`), and a source's id. */
        fun outCode(b: ThorButton): Int? = CODE[b] ?: DPAD[b]
        val BY_CODE = (CODE + DPAD).entries.associate { (k, v) -> v to k }
        /** dev build 16 (WP4): a controller's parts that aren't the Thor's buttons — Home, SL, SR (evdev codes). */
        const val HOME_CODE = 0x13c
        val PAD_PARTS = mapOf(HOME_CODE to "HO", 0x132 to "SL", 0x135 to "SR")
        /** 1.5-beta3 b3zb (gc_words 1.7): a controller's part [d] as the drawing, its tags and Changes name it, in [look]'s
         *  names: its Home is the controller's own (Home, PS, Xbox button…, as the panel's title), never "HO". */
        fun partWord(d: Int, look: PadLook): String =
            if (d == HOME_CODE) Vocab.name(ThorButton.HOME, look.copy(home = null)) else PAD_PARTS[d] ?: "?"
        /** Every part a controller's own controls can name ([pads], [padFire]): the Thor's buttons, the D-pad, [PAD_PARTS]. */
        val PAD_CODES: Set<Int> = (CODE.values + DPAD.values + PAD_PARTS.keys).toSet()

        fun fromJson(o: JSONObject?): PadRemap? {
            o ?: return null
            val b = o.optJSONObject("b")
            val buttons = buildMap {
                b?.keys()?.forEach { k ->
                    val src = runCatching { ThorButton.valueOf(k) }.getOrNull() ?: return@forEach
                    if (src !in SOURCES) return@forEach
                    RemapTarget.fromToken(b.getString(k))?.takeIf { it != RemapTarget.Guide || src in GUIDE_SOURCES }?.let { put(src, it) }
                }
            }
            val f = o.optJSONObject("f")
            val fire = buildMap {
                f?.keys()?.forEach { k ->
                    val src = runCatching { ThorButton.valueOf(k) }.getOrNull() ?: return@forEach
                    val v = runCatching { Fire.valueOf(f.getString(k)) }.getOrNull() ?: return@forEach
                    if (src in SOURCES && v != Fire.NORMAL) put(src, v)
                }
            }
            val a = o.optJSONObject("a")
            val alt = buildMap {
                a?.keys()?.forEach { k ->
                    val src = runCatching { ThorButton.valueOf(k) }.getOrNull() ?: return@forEach
                    if (src in SOURCES && fire[src]?.hasAlt == true) RemapTarget.fromToken(a.getString(k))?.takeIf { it != RemapTarget.Guide }?.let { put(src, it) }
                }
            }
            val c = o.optJSONArray("c")
            val chords = (0 until (c?.length() ?: 0)).mapNotNull { i ->
                val j = c!!.optJSONObject(i) ?: return@mapNotNull null
                val x = runCatching { ThorButton.valueOf(j.getString("a")) }.getOrNull()
                val y = runCatching { ThorButton.valueOf(j.getString("b")) }.getOrNull()
                val t = RemapTarget.fromToken(j.optString("t"))?.takeIf { it != RemapTarget.Guide }
                if (x == null || y == null || t == null || x == y || x !in BUTTONS || y !in BUTTONS) null else Chord(x, y, t)
            }.take(MAX_CHORDS)
            val jl = StickJob.fromJson(o.optJSONObject("jl")); val jr = StickJob.fromJson(o.optJSONObject("jr"))
            // b19 (GitHub #96): a merge only from a stick that is the game's (a shared or hand-edited file can hold both), and
            // never with the swap
            val ms = StickMerge.ofWire(o.optInt("ms", 0))
                .takeIf { it == StickMerge.NONE || (if (it == StickMerge.LEFT) jr else jl).isDefault } ?: StickMerge.NONE
            return PadRemap(buttons, o.optBoolean("sw") && ms == StickMerge.NONE, o.optBoolean("il"), o.optBoolean("ir"),
                o.optBoolean("dl"), o.optBoolean("td"), fire, o.optInt("tr", TURBO_HZ).coerceIn(2, 30),
                GyroSettings.fromJson(o.optJSONObject("g")) ?: GyroSettings(), alt, chords,
                StickShape.fromJson(o.optJSONObject("sl")), StickShape.fromJson(o.optJSONObject("sr")),
                o.optInt("ts", 0).coerceIn(0, 50), o.optInt("tf", 100).coerceIn(50, 100),
                shift = runCatching { ThorButton.valueOf(o.optString("sh")) }.getOrNull()?.takeIf { it in SHIFTS },
                shifted = o.optJSONObject("shl")?.let { m -> buildMap {
                    m.keys().forEach { k ->
                        val src = runCatching { ThorButton.valueOf(k) }.getOrNull() ?: return@forEach
                        if (src in BUTTONS) RemapTarget.fromToken(m.getString(k))?.takeIf { it != RemapTarget.Guide }?.let { put(src, it) }
                    } } } ?: emptyMap(),
                jobL = jl, jobR = jr,
                invertLeftX = o.optBoolean("xl"), invertRightX = o.optBoolean("xr"),
                // dev build 16 (WP4): a controller's parts — only valid ones (values also come from files)
                pads = codes(o.optJSONObject("pk")) { s, d -> s in PAD_CODES && (d in PAD_CODES || d == 0xffff) && s != d },
                padFire = codes(o.optJSONObject("pf")) { s, f -> s in PAD_CODES && f in 1..2 },
                bothSticks = ms,
                dpadAlso = o.optBoolean("da") && !o.optBoolean("dl")).takeIf { !it.isEmpty }
        }
        /** "0x…" keys → int values, kept where [ok]. */
        private fun codes(j: JSONObject?, ok: (Int, Int) -> Boolean): Map<Int, Int> = buildMap {
            j?.keys()?.forEach { k ->
                val c = k.takeIf { it.startsWith("0x") }?.drop(2)?.toIntOrNull(16) ?: return@forEach
                val v = j.optInt(k, -1)
                if (ok(c, v)) put(c, v)
            }
        }
    }
}

/** 1.5-beta3 (GitHub D#132, GAME_CONTROLS_STUDY step 0): the D-pad page's "whole D-pad" choice over [PadRemap.dpadMode]
 *  (0 as usual · 1 swapped with the left stick · 2 also moves the left stick) and its "Reset all four". Pure (Beta3SmallTest).
 *  On that page every D-pad press opens a direction, so the shoulder buttons step the choice and X held resets the four.
 *  1.5-beta3 b3zb (2026-11-29): the whole D-pad moved from X to L1 / R1 ([prev] / [next]);
 *  Reset all four is X held ([GameKeys.RESET_HOLD_MS], was Y twice). */
object DpadWhole {
    val LABELS = listOf("As usual", "Swapped", "Also the stick")
    val CAPTIONS = listOf("the D-pad", "with the left stick", "moves the left stick too")
    /** b3zc W12: the captions' lines at most ("with the left st…", "moves the left…" were cut at one). */
    const val CAPTION_LINES = 2
    /** R1: the next choice, round. */
    fun next(mode: Int): Int = (mode.coerceIn(0, 2) + 1) % 3
    /** L1: the choice before, round. */
    fun prev(mode: Int): Int = (mode.coerceIn(0, 2) + 2) % 3

    /** Its words, in the page's header (Game controls' "‹part›: nothing to reset" and "Keep holding X to reset ‹part›":
     *  1.5-beta3, 2026-11-25: the Reset words again; step G phase 4 had said "put back"). */
    const val NOTHING_TO_RESET = "D-pad: nothing to reset"
    /** The line while X is held: "Keep holding X to reset all four". */
    fun askAgain(x: String) = GameKeys.keepHolding(x, GameKeys.ALL_FOUR)
}

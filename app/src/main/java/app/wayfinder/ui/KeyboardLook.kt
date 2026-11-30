package app.wayfinder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Check
import app.wayfinder.ui.Icon
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 1.5-beta3 (step L, themes Part B as the owner revised it: keystyle2 = pictures, kbscope = both,
 * seeth = 60any, kbname = "See-through keys", dot = accent): the keyboards' own look. Wayfinder Keyboard (the IME and its
 * overlay) and Keyboard & mouse (not its Guide) draw with the colours [KeyboardLook] provides as LocalGlass inside their window
 * only; the rest of the app keeps the app's. Everything is built from the same tokens ([glassColorsFor], [TokenArgb]), so the
 * contrast rules hold by construction and are JVM-tested (KeyLookTest).
 * The owner, 2026-11-24 night: "Wayfinder's" key colours are the plain Wayfinder blue, always (never the
 * app's colour set, its Black or its own colours: those are one tap away, as a set, Black keys or Your own…), and the keys are
 * Plain by default for everyone: the Plain tile is picked before anyone chooses, and keys nobody chose turn flat on the
 * update. Glass and Black keys stay one tap away. Glass keys in Wayfinder blue on a Glass app in Wayfinder blue give back
 * the app's own colours untouched (the same object).
 */

/**
 * How the keys look: [style] [GLASS] / [PLAIN] (the default, D-27) / [BLACK] keys; [colours] [APP] ("Wayfinder's": the plain
 * Wayfinder blue, D-26), a [ColourSets] id, or [OWN] with [own] = keys, letters, accent (ARGB); [clear] = "See-through keys"
 * in % (0-[TokenArgb.CLEAR_MAX]). Nothing follows another page: the Glass tile draws glass keys whatever the app's Style.
 */
data class KeyLook(val style: Int = DEFAULT_STYLE, val colours: String = APP, val own: List<Long> = OWN_DEFAULTS, val clear: Int = 0) {
    /** Review fix (step L): the colour of a letter key with Your own key colours (opaque): black with Black keys (they keep
     *  their black), else the picked keys. The Keyboard page's "Letters are hard to read" check reads it from here. */
    val ownKeyFace: Long get() = if (style == BLACK) BLACK_FACE else own[0] or 0xFF000000
    companion object {
        /** Black keys' board and keys: pure black (OLED). */
        const val BLACK_FACE = 0xFF000000
        const val GLASS = 0
        const val PLAIN = 1
        const val BLACK = 2
        /** 1.5-beta3 (D-27): Plain keys until someone picks a tile (kb_style absent: a new install, and an update whose
         *  user never chose; a choice is stored and kept). */
        const val DEFAULT_STYLE = PLAIN
        const val APP = "app"
        const val OWN = "own"
        /** Your own key colours at first: slate keys, white letters, Wayfinder's blue accent. */
        val OWN_DEFAULTS: List<Long> = listOf(0xFF2A2F40, 0xFFFFFFFF, 0xFF3D9BFF)
        /** The three pictures' names, in [style]'s order. */
        val STYLES = listOf("Glass", "Plain", "Black keys")
        /** Your own key colours' pickers, in [own]'s order. */
        val OWN_NAMES = listOf("Keys", "Letters", "Accent")
    }
}

/** [app] (the window's [Look]) and its [appColours] as the keyboards draw them with [k]. Glass keys in Wayfinder's colours
 *  over a Glass app in Wayfinder blue (no Black, no own colours) give [appColours] back as they are (the same object). */
fun keyboardColoursFor(app: Look, appColours: GlassColors, k: KeyLook): GlassColors {
    val clear = k.clear.coerceIn(0, TokenArgb.CLEAR_MAX)
    if (k.style == KeyLook.GLASS && k.colours == KeyLook.APP && clear == 0 && appIsWayfinderBlue(app)) return appColours
    val black = k.style == KeyLook.BLACK
    val plain = k.style != KeyLook.GLASS
    val own = k.colours == KeyLook.OWN
    // 1.5-beta3 (D-26): Wayfinder's = the plain Wayfinder blue (also under Your own key colours: their keys, its greys)
    val set = if (k.colours == KeyLook.APP || own) ColourSet.WAYFINDER_BLUE else ColourSets.byId(k.colours)
    var g = glassColorsFor(app.copy(
        // the app's Black theme is not the keys' (Black keys are their own tile); light or dark follows the window
        dark = app.dark || black, black = black,
        custom = null,
        colours = set, plain = plain, highContrast = plain && app.highContrast,
    ))
    if (black) g = blackKeys(g)
    // the opaque faces the keys are drawn with: a letter key, a function key (see-through needs them as colours)
    val board = opaque(g.surfaces.surfaceSolid)
    var faces: Pair<Long, Long> = when {
        black -> KeyLook.BLACK_FACE to KeyLook.BLACK_FACE
        plain -> TokenArgb.plainKeys(g.dark, board).let { it[0] to it[1] }
        else -> TokenArgb.over(board, 0xFFFFFFFF, if (g.dark) 0.25 else 0.90) to TokenArgb.over(board, 0xFFFFFFFF, if (g.dark) 0.12 else 0.40)
    }
    if (own && !black) {
        g = ownKeys(g, k.own[0], k.own[1], k.own[2], plain)
        faces = k.own[0] or 0xFF000000 to ownFunctionKey(k.own[0] or 0xFF000000, opaque(g.surfaces.surfaceSolid), opaque(g.textPrimary))
    } else {
        val letters = if (own) k.own[1] else null
        val accent = if (own) k.own[2] else null
        if (letters != null || accent != null) g = recolour(g, faces.first, letters, accent)
    }
    if (clear > 0) g = seeThrough(g, clear / 100.0, translucent = !plain && !own, faces = faces)
    return g
}

/** The app draws in the plain Wayfinder blue: Glass, a built-in theme that is not Black, no colour set, no own colours (its
 *  colours are then the keys' Wayfinder's, as they are). */
private fun appIsWayfinderBlue(app: Look): Boolean =
    !app.plain && !app.black && app.custom == null && app.colours == ColourSet.WAYFINDER_BLUE

private fun opaque(c: Color): Long = TokenArgb.of(c.toArgb()) or 0xFF000000
private fun solid(c: Long) = Brush.verticalGradient(listOf(Color(c), Color(c)))

/** Black keys: pure black board and keys (OLED), the edge of a key the faint text line ([keyEdge]), a press one grey step. */
private fun blackKeys(g: GlassColors): GlassColors = g.copy(
    base = Color.Black,
    surfaces = g.surfaces.copy(
        surfaceOverlay = Color.Black, surfaceSolid = Color.Black,
        keyFill = solid(KeyLook.BLACK_FACE), keyFillFunctional = solid(KeyLook.BLACK_FACE), keyPressed = solid(0xFF333333),
        pressVeil = Color(0x33FFFFFF),
    ),
)

/** The letters ([letters], made readable on [face]: [TokenArgb.keyLetters]) and the accent ([accent]: its text and the ring by
 *  contrast) of a built keyboard; null = as it was. */
private fun recolour(g: GlassColors, face: Long, letters: Long?, accent: Long?): GlassColors {
    val text = letters?.let { TokenArgb.keyLetters(face, it) } ?: opaque(g.textPrimary)
    val acc = accent?.let { it or 0xFF000000 } ?: opaque(g.accent)
    return g.copy(
        textPrimary = if (letters != null) Color(text) else g.textPrimary,
        textSecondary = if (letters != null) Color(TokenArgb.withAlpha(text, TokenArgb.minAlpha(text, face, 4.5, 0.82))) else g.textSecondary,
        textTertiary = if (letters != null) Color(TokenArgb.withAlpha(text, TokenArgb.minAlpha(text, face, 3.0, 0.58))) else g.textTertiary,
        accent = if (accent != null) Color(acc) else g.accent,
        accent2 = if (accent != null) Color(acc) else g.accent2,
        onAccent = if (accent != null) Color(TokenArgb.onAccentByContrast(acc)) else g.onAccent,
        focusRing = Color(TokenArgb.focusRingByContrast(acc, text, face)),
    )
}

/** Your own key colours: keys [keys], letters [letters] (readable on the keys, [TokenArgb.keyLetters]), accent [accent]; the
 *  board a darker step of the keys, the function keys between the two; Glass keeps a gloss, Plain ([plain]) is solid. */
private fun ownKeys(g: GlassColors, keys: Long, letters: Long, accent: Long, plain: Boolean): GlassColors {
    val k = keys or 0xFF000000
    val a = accent or 0xFF000000
    val light = TokenArgb.luminance(k) > 0.5
    val board = TokenArgb.mix(k, 0xFF000000, if (light) 0.12 else 0.4)
    val text = TokenArgb.keyLetters(k, letters)
    // the function keys a step toward the board, as far as their labels (the letters' colour) still read at 4.5 : 1
    val fn = ownFunctionKey(k, board, text)
    fun alphaOn(target: Double, from: Double) = maxOf(TokenArgb.minAlpha(text, k, target, from), TokenArgb.minAlpha(text, fn, target, from))
    return g.copy(
        dark = !light, base = Color(board), panel = Color(k),
        rimTop = Color(TokenArgb.withAlpha(text, 0.22)), rimBottom = Color(TokenArgb.withAlpha(text, 0.08)),
        textPrimary = Color(text),
        textSecondary = Color(TokenArgb.withAlpha(text, alphaOn(4.5, 0.82))),
        textTertiary = Color(TokenArgb.withAlpha(text, alphaOn(3.0, 0.58))),
        accent = Color(a), accent2 = Color(a),
        onAccent = Color(TokenArgb.onAccentByContrast(a)),
        focusRing = Color(TokenArgb.focusRingByContrast(a, text, k)),
        surfaces = g.surfaces.copy(
            surfaceOverlay = Color(TokenArgb.withAlpha(board, if (plain) 1.0 else 0.85)),
            surfaceSolid = Color(TokenArgb.withAlpha(board, if (plain) 1.0 else 0.95)),
            fillSubtle = Color(fn), fillWell = Color(TokenArgb.mix(board, k, 0.5)), fillChip = Color(k),
            keyFill = if (plain) solid(k) else Brush.verticalGradient(listOf(Color(k), Color(TokenArgb.mix(k, board, 0.25)))),
            keyFillFunctional = if (plain) solid(fn) else Brush.verticalGradient(listOf(Color(fn), Color(TokenArgb.mix(fn, board, 0.25)))),
            keyPressed = solid(TokenArgb.mix(k, text, 0.25)),
            pressVeil = Color(TokenArgb.withAlpha(text, 0.2)),
            glyphChip = Color(if (light) 0x1A000000 else 0x33FFFFFF), glyphRim = Color(if (light) 0x40000000 else 0x66FFFFFF),
        ),
    )
}

/** Your own colours' function key: [keys] moved toward [board] by 45 %, or less (to 0: the key colour) until [text] reads on it
 *  at 4.5 : 1. */
internal fun ownFunctionKey(keys: Long, board: Long, text: Long): Long =
    (45 downTo 0 step 5).map { TokenArgb.mix(keys, board, it / 100.0) }.first { TokenArgb.contrast(text, it) >= 4.5 || it == keys }

/**
 * "See-through keys" at [clear] (0-0.6): the board lets that much more of the game through ([GlassSurfaces.surfaceOverlay] and
 * surfaceSolid's alpha × (1 − clear)); the key faces, the bar's buttons, the wells and the chips become plates of their own
 * colour ([faces]: a letter key's, a function key's; one flat colour) whose alpha drops as much, but never below the floor at which their
 * labels read at 4.5 : 1 over the game at its worst ([TokenArgb.faceFloor] over [TokenArgb.BEHIND] seen through the board).
 * The labels, the accent keys and the controller's ring stay solid; the ring gets an inner edge ([litRing]) and, where it
 * would not read on a plate (3 : 1), it is the letters' colour.
 */
private fun seeThrough(g: GlassColors, clear: Double, translucent: Boolean, faces: Pair<Long, Long>): GlassColors {
    val s = g.surfaces
    val board = opaque(s.surfaceSolid)
    val boardAlpha0 = s.surfaceOverlay.alpha.toDouble()
    val boardAlpha = boardAlpha0 * (1 - clear)
    val behind = TokenArgb.BEHIND.map { TokenArgb.over(it, board, boardAlpha) }
    val text = opaque(g.textPrimary)
    val (faceL, faceF) = faces
    // how much of a key face covered the game before (glass: a translucent face on the translucent board)
    fun cover(faceAlpha: Double) = if (translucent) 1 - (1 - boardAlpha0) * (1 - faceAlpha) else 1.0
    fun plate(face: Long, label: Long, cover: Double) = maxOf(cover * (1 - clear), TokenArgb.faceFloor(label, face, 4.5, behind))
    val aL = plate(faceL, text, cover(if (g.dark) 0.25 else 0.90))
    val aF = plate(faceF, text, cover(if (g.dark) 0.12 else 0.40))
    // the bar's buttons, wells and chips: their words are the secondary text
    // review fix (step L): and the hints in them (the overlay's "Type here"), the tertiary text, at its 3 : 1
    val aFill = maxOf(aF, TokenArgb.faceFloor(opaque(g.textSecondary), faceF, 4.5, behind, labelAlpha = g.textSecondary.alpha.toDouble()),
        TokenArgb.faceFloor(opaque(g.textTertiary), faceF, 3.0, behind, labelAlpha = g.textTertiary.alpha.toDouble()))
    // review fix (step L): the plate behind the words drawn straight on the board ([boardWords]): a function key's colour (the
    // words are the keys' text: they read on it by construction; the board's own colour did not for every own colour), as much
    // of it as the words need over the game at its worst: the wells' floor, and the primary text's 4.5 : 1
    val aWords = maxOf(aFill, TokenArgb.faceFloor(text, faceF, 4.5, behind))
    fun c(x: Long, a: Double) = Color(TokenArgb.withAlpha(x, a))
    // a plate of one colour (a gloss toward the board could take a label under its 4.5 : 1)
    fun face(x: Long, a: Double) = Brush.verticalGradient(listOf(c(x, a), c(x, a)))
    val ring = opaque(g.focusRing)
    val ringReads = behind.all { TokenArgb.contrast(ring, TokenArgb.over(it, faceL, aL)) >= 3.0 && TokenArgb.contrast(ring, TokenArgb.over(it, faceF, aF)) >= 3.0 }
    return g.copy(
        focusRing = if (ringReads) g.focusRing else Color(text),
        surfaces = s.copy(
            surfaceOverlay = s.surfaceOverlay.copy(alpha = boardAlpha.toFloat()),
            surfaceSolid = s.surfaceSolid.copy(alpha = (s.surfaceSolid.alpha * (1 - clear)).toFloat()),
            keyFill = face(faceL, aL), keyFillFunctional = face(faceF, aF),
            keyPressed = solid(TokenArgb.withAlpha(TokenArgb.mix(faceL, text, 0.2), aL)),
            fillSubtle = c(faceF, aFill), fillWell = c(faceF, aFill), fillChip = c(faceL, aL),
            clear = clear.toFloat(),
            wordPlate = c(faceF, aWords),
        ),
    )
}

/** Review fix (step L): words drawn straight on a keyboard's board (the controls legend, the deck's header and footer lines,
 *  its hints) get a plate while the keyboard is see-through ([GlassSurfaces.wordPlate]: they read at 4.5 : 1, the tertiary at
 *  3 : 1, over any game); at 0 % nothing changes. [pad] false: the plate only (a box of a fixed size). */
fun Modifier.boardWords(g: GlassColors, pad: Boolean = true): Modifier {
    val plate = g.surfaces.wordPlate
    if (g.surfaces.clear <= 0f || plate == Color.Unspecified) return this
    val shape = RoundedCornerShape(Radii.Chip)
    return background(plate, shape).then(if (pad) Modifier.padding(horizontal = 8.dp, vertical = 2.dp) else Modifier)
}

/** The app's colours inside a keyboard window ([KeyboardLook]'s), for what keeps them there (the deck's Guide tab). */
val LocalAppGlass = staticCompositionLocalOf<GlassColors?> { null }

/** The keyboards' theme root: inside [ThorGlassTheme] of Wayfinder Keyboard (IME, overlay) and Keyboard & mouse, the window's
 *  colours as "How the keys look" sets them ([enabled] false: the app's — the deck's Guide window). Read in composition: a
 *  change on the Keyboard page reaches an open keyboard at once. */
@Composable
fun KeyboardLook(enabled: Boolean = true, content: @Composable () -> Unit) {
    val appColours = LocalGlass.current
    val look = LocalLook.current
    if (!enabled || look == null) content()
    else {
        app.wayfinder.keyboard.KeyboardSettings.init(androidx.compose.ui.platform.LocalContext.current)
        val k = app.wayfinder.keyboard.KeyboardSettings.keyLook()
        val g = remember(look, appColours, k) { keyboardColoursFor(look, appColours, k) }
        CompositionLocalProvider(LocalGlass provides g, LocalAppGlass provides appColours, content = content)
    }
}

/** The app's colours again inside a keyboard window (the deck's Guide tab: a reading surface, not keys). */
@Composable
fun AppLook(content: @Composable () -> Unit) {
    val app = LocalAppGlass.current
    if (app == null) content() else CompositionLocalProvider(LocalGlass provides app, content = content)
}

/** Review fix (step L): the deck's Guide tab on the app's own board, opaque: its words and chips are in the app's colours
 *  ([AppLook]), and the keys' board behind them can be black, the user's key colour or see-through. [keys]: the keyboard's
 *  colours; when they are the app's (the default) nothing is drawn, as before. */
fun Modifier.appBoard(keys: GlassColors): Modifier = composed {
    val app = LocalAppGlass.current ?: LocalGlass.current
    if (app === keys) Modifier
    else Modifier.background(app.surfaceSolid.copy(alpha = 1f), RoundedCornerShape(Radii.Control)).clip(RoundedCornerShape(Radii.Control))
}

/** The keyboards' look outside Compose (the deck's pointer dot, the windows' blur flag). */
object KeyLooks {
    /** The colours a keyboard window on [ctx]'s display draws with. */
    fun resolve(ctx: android.content.Context): GlassColors {
        app.wayfinder.keyboard.KeyboardSettings.init(ctx)
        val look = GlassTokens.look(GlassTokens.isDark(ctx))
        return keyboardColoursFor(look, glassColorsFor(look), app.wayfinder.keyboard.KeyboardSettings.keyLook())
    }
    /** Review fix (step L): what [resolve] builds from now (the keys' look and the app's): equal = the same colours. A window
     *  outside Compose (the pointer dot) compares it to redraw when the look changes while it shows. */
    fun key(ctx: android.content.Context): Any {
        app.wayfinder.keyboard.KeyboardSettings.init(ctx)
        return app.wayfinder.keyboard.KeyboardSettings.keyLook() to GlassTokens.look(GlassTokens.isDark(ctx))
    }
    /** The keyboard windows ask the system to blur what's behind them only with Glass keys (Plain and Black keys draw no
     *  glass: "the three overlay windows skip window blur"). */
    fun blurs(ctx: android.content.Context): Boolean {
        app.wayfinder.keyboard.KeyboardSettings.init(ctx)
        return app.wayfinder.keyboard.KeyboardSettings.keyStyle == KeyLook.GLASS
    }
    /** Review fix (step L): [blurs] for a window that may be the deck's Guide window ([guideOnly]: the app's look, so the
     *  app's Style: Glass blurs, Plain doesn't). State reads: a window watches it (snapshotFlow) and follows a change. */
    fun blurs(ctx: android.content.Context, guideOnly: Boolean): Boolean = if (guideOnly) !app.wayfinder.AppSettings.plainLook else blurs(ctx)
}

// ── the pictures the Appearance and Keyboard pages pick from ──

/**
 * A choice drawn as a picture with its name under it (Appearance › Colour set, Keyboard › How the keys look): the option's
 * look ([GlassOption]'s: an opaque well, selected = the accent fill and a corner check, the one focus look), reachable with
 * the controller like any option.
 */
@Composable
fun PictureOption(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, focusId: String? = null,
                  picture: @Composable () -> Unit) {
    val g = LocalGlass.current
    val shape = RoundedCornerShape(Radii.Control)
    FocusableGlass(onClick = onClick, modifier = modifier, radius = Radii.Control, focusId = focusId,
        contentAlignment = Alignment.Center, well = if (selected) Color.Unspecified else g.optionWell, role = FocusRole.OPTION) {
        Box(Modifier.fillMaxWidth().then(if (selected) Modifier.selectedFill(g, shape) else Modifier), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                picture()
                Text(name, color = if (selected) g.onAccent else g.textSecondary, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected) Icon(androidx.compose.material.icons.Icons.Rounded.Check, null, tint = g.onAccent,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 6.dp).size(14.dp))
        }
    }
}

/** A colour swatch: a disc of [base] with a dot of [dot] in its middle, a faint ring so a disc the page's colour still shows. */
@Composable
fun ColourSwatch(base: Color, dot: Brush, modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    Box(modifier.size(40.dp).clip(CircleShape).background(base, CircleShape).border(1.5.dp, g.textPrimary.copy(alpha = 0.3f), CircleShape),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(dot, CircleShape))
    }
}

/** A colour set's swatch in the current theme: its base (black in Black) and its accent to accent2. */
@Composable
fun SetSwatch(set: ColourSet) {
    val look = LocalLook.current
    val dark = look?.dark ?: LocalGlass.current.dark
    val side = if (dark) set.dark else set.light
    ColourSwatch(if (look?.black == true) Color.Black else Color(side.base),
        Brush.linearGradient(listOf(Color(side.accent), Color(side.accent2))))
}

/** "Your own…": a colour wheel's ring of hues on [base]. */
@Composable
fun OwnSwatch(base: Color) = ColourSwatch(base, Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan,
    Color.Blue, Color.Magenta, Color.Red)))

/** "Your own…" key colours' swatch: the picked keys with the ring of hues. */
@Composable
fun OwnKeySwatch(k: KeyLook) = OwnSwatch(Color(k.own[0] or 0xFF000000))

/** A keyboard look's swatch: its board and its accent. */
@Composable
fun KeySwatch(k: KeyLook) {
    val g = keyColours(k)
    ColourSwatch(g.surfaceSolid.copy(alpha = 1f), g.accentFill())
}

/** The colours [k] gives the keyboards, from this window's theme (the Keyboard page's pictures). */
@Composable
fun keyColours(k: KeyLook): GlassColors {
    val app = LocalGlass.current
    val look = LocalLook.current ?: return app
    return remember(look, app, k) { keyboardColoursFor(look, app, k) }
}

/**
 * A strip of real keys as the keyboards draw them with [g] ([KeyLook]'s picture): q and w on their faces, Enter in the accent —
 * the same fills, bevel and edge as Wayfinder Keyboard's keys (keyFill, glassBevel, keyRing, accentFill), on the board.
 */
@Composable
fun KeyStrip(g: GlassColors, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radii.KeyCap)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.Chip)).background(g.surfaceSolid.copy(alpha = 1f)).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (label in listOf("q", "w")) Box(Modifier.weight(1f).height(34.dp).clip(shape).background(g.keyFill(false), shape)
            .glassBevel(g, shape).keyRing(g, shape, lit = false), contentAlignment = Alignment.Center) {
            Text(label, color = g.textPrimary, fontSize = 16.sp)
        }
        Box(Modifier.weight(1.7f).height(34.dp).clip(shape).background(g.accentFill(vertical = true), shape).glassBevel(g, shape),
            contentAlignment = Alignment.Center) {
            Text("Enter", color = g.onAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

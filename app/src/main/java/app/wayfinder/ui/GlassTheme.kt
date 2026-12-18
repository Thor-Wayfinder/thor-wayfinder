package app.wayfinder.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Thor Wayfinder "glass" design system. Glass only reads as glass when there is
 * something colourful BEHIND it, so the look is built from:
 *   - an "aurora" backdrop: large saturated colour blobs drifting slowly across a
 *     virtual canvas that spans BOTH screens (see [GlassScreen]);
 *   - genuinely translucent panels that let the aurora through, with a faint
 *     top-lit frost gradient;
 *   - a specular rim: a diagonal hairline, bright at the top-left, fading out;
 *   - a soft accent halo on the focused element.
 * One source of truth for tokens.
 */
object Glass {
    val Accent = Color(0xFF0A84FF)        // iOS system blue
    val Accent2 = Color(0xFF5E5CE6)       // iOS indigo (for gradients/glow)
    /** Build 18 (A23): only for Views without the tokens — Compose reads [GlassColors.positive] (it reads on light glass). */
    val Positive = Color(0xFF30D158)
    // dev build 17 (WP8): danger / warn are the theme's (g.danger / g.warn), the radii [Radii]'s roles
}

/** dev build 17 (WP8): corner radii by role — a page never writes its own number (SourceRulesTest rule 5). */
object Radii {
    val Hairline = 2.dp   // underlines (popup tabs, controller tabs)
    val KeyCap = 10.dp    // a key or key-sized cell: Wayfinder keyboard, Game controls' key picker, the Test page's buttons
    val Chip = 12.dp      // compact buttons and chips in dense places (GlassButton COMPACT, popup tabs, lists in popups)
    val Control = 14.dp   // a control: option / segment, choice row, text field, notice, inner switch row, GlassButton REGULAR
    val Row = 16.dp       // a page-level pill or row: Back pill, GlassListRow, header pill groups, listen / record buttons
    val Card = 18.dp      // a setting card, a quick-panel card, an app row
    val Action = 20.dp    // GlassActionButton tiles
    val Tile = 22.dp      // the Hub's small tiles and strip, the combo capture card
    val Panel = 24.dp     // a panel (GlassPanel / FocusableGlass default), Game controls' drawing panel
    val Modal = 24.dp     // popups and sheets
    val Large = 26.dp     // the Hub's menu cards, the tour card
    val Swatch = 24.dp    // a colour swatch's round glass (half its 48 dp)
    /** A fill drawn [by] inside a rounded element (DirArm's changed fill): its radius. */
    fun inset(outer: Dp, by: Dp = 2.dp) = outer - by
}

/** dev build 17 (WP8): a mark drawn ON a colour that isn't the theme's (a colour swatch's check): black on a light one, else white. */
fun inkOn(argb: Int): Color = if (TokenArgb.luminance(TokenArgb.of(argb)) > 0.5) Color.Black else Color.White

/** dev build 17 (WP8): app icons drawn rounded-square (28 / 40 / 44 dp). */
val AppIconShape = RoundedCornerShape(percent = 25)
/** dev build 17 (WP8): bars and capsules (the Test page's trigger bars, the slider). */
val CapsuleShape = RoundedCornerShape(percent = 50)
/** dev build 17 (WP8): the hex field's colour square (22 dp -> 6, 40 dp -> 11). */
val SwatchPreviewShape = RoundedCornerShape(percent = 27)

data class GlassColors(
    val dark: Boolean,
    val base: Color,               // backdrop base under the aurora
    val blobs: List<Color>,        // aurora colours
    val blobAlpha: Float,
    val scrim: Brush,              // gentle legibility wash over the aurora
    val panelFill: Brush,          // translucent frost, lit from the top
    val panelFillFocused: Brush,   // brighter frost for focused/raised
    val panel: Color,              // flat fallback (dots, etc.)
    val rimTop: Color,             // specular edge, top-left
    val rimBottom: Color,          // specular edge, bottom-right
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accent2: Color,
    // dev build 17 (WP8): what pages wrote as literals (values: TokenArgb)
    val danger: Color,             // what deletes
    val warn: Color,               // warning text and marks
    val surfaceModal: Color,       // a popup's / sheet's card
    val wash: Color,               // Game controls' drawing panel
    val onAccent: Color,           // text and marks on an accent fill
    // build 18 (A1 / A3)
    val focusRing: Color,          // the focus ring, readable on a selected (accent) fill and on the card
    val optionWell: Color,         // an unselected option's opaque base under its glass
    // build 18 (A23)
    val positive: Color,           // what went right ("All set", "working ✓"): a green that reads on the card
    // 1.5-beta3 (token pass): the boards, fills, key faces and frost, once extension values of [dark]
    val surfaces: GlassSurfaces,
    // 1.5-beta2 (GitHub #134): Appearance's Button colours — the face buttons' badges (ControlGlyphs' faceBadge)
    val faces: ButtonColours = ButtonColours(),
    // 1.5-beta3 (Plain look): no glass — solid cards and a solid 1 dp outline, no lens, no
    // light bevel, no gloss on a selected fill (glassSurface, modalSurface, selectedFill and the keys read it)
    val plain: Boolean = false,
    // 1.5-beta3 (Plain look, existing problem 3): the light bevel (glassLight) is drawn — off in Plain and in Your own
    // colours, which promised "no glass" but kept the bevel while Light refraction was on
    val bevel: Boolean = true,
    // b3za (GSL-203): a colour set's accent as a button's words on a dark side ([accentInk]); null = the accent itself
    val inkOverride: Color? = null,
    // b3zc (U05, the owner's option b): the built-in Glass looks. A PRIMARY button there reads in [textPrimary] with the accent as
    // its ring ([primaryInk], [primaryRing]): over a bright wallpaper the frost is light and no accent word read. Plain and
    // Your own colours: false (their accent words stay, the owner's Plain Black reads 6.24 : 1)
    val glassPrimary: Boolean = false,
)

/** b3za (GSL-203): the accent as words on a card (a PRIMARY button's label): the accent, except a colour set's on a dark side,
 *  moved toward white until it reads at 4.5 : 1 on the dark card ([TokenArgb.inkOn]). Wayfinder blue and Your own colours:
 *  the accent, as before. Fills, rings and marks keep [GlassColors.accent]. */
val GlassColors.accentInk: Color get() = inkOverride ?: accent

/** b3zc (U05, option b): a PRIMARY button's words. A Glass look: the look's primary text (white on a dark side) with the
 *  accent on the ring ([primaryRing]); Plain and Your own colours: [accentInk], as before. */
val GlassColors.primaryInk: Color get() = if (glassPrimary) textPrimary else accentInk
/** b3zc (U05): a PRIMARY button's ring, [PRIMARY_RING] wide: the accent on a Glass look; null (none) elsewhere. */
val GlassColors.primaryRing: Color? get() = if (glassPrimary) accent else null
/** b3zc W08 (the owner's option b, for DANGER buttons): a DANGER button's words. A Glass look: the look's primary text (the red
 *  words read 2.1 : 1 on Glass Dark's frost), the danger colour going on its ring ([dangerRing]); Plain and Your own
 *  colours: [GlassColors.danger], as before (the owner's Plain Black reads 5.05 : 1). */
val GlassColors.dangerInk: Color get() = if (glassPrimary) textPrimary else danger
/** b3zc W08: a DANGER button's ring, [PRIMARY_RING] wide: the danger colour on a Glass look; null (none) elsewhere. */
val GlassColors.dangerRing: Color? get() = if (glassPrimary) danger else null
/** b3zc (U05): the width of [primaryRing]. */
val PRIMARY_RING = 2.dp

// dev build 17 (WP8): the derived tokens. 1.5-beta3 (token pass): they were computed here from
// [GlassColors.dark] alone with fixed literals, so a window could not give its own (keyboard colours) and a colour set could
// not move them; now they are [GlassColors.surfaces], filled by [glassColorsFor] with the same values, and these accessors
// keep every page's g.surfaceOverlay, g.keyFill(…) as it was.
/** The dim behind popups and sheets. */
val GlassColors.modalDim: Color get() = Color(TokenArgb.MODAL_DIM)
/** 1.5-beta4 (R11, 2026-12-03): the words and check on a SELECTED option's fill ([selectedFill]), by contrast
 *  ([TokenArgb.chipInk]): [GlassColors.onAccent] wherever it reads, else white or #0A0C14 only when that one reads at
 *  4.5 : 1 (Wayfinder blue in Dark and Black, white read at 2.9 : 1; Plain Light's flat #0A84FF, white 3.65, dark 5.35).
 *  Glass Light's blue keeps white: on its gradient dark words would read 3.86, no better. */
val GlassColors.chipInk: Color get() =
    Color(TokenArgb.chipInk(TokenArgb.of(onAccent.toArgb()), TokenArgb.of(accent.toArgb()), TokenArgb.of(accent2.toArgb())))
/** Keyboard overlay and input deck base. */
val GlassColors.surfaceOverlay: Color get() = surfaces.surfaceOverlay
/** The IME's base; the guide's "couldn't load" screens. */
val GlassColors.surfaceSolid: Color get() = surfaces.surfaceSolid
/** Keyboard bar buttons, deck chips (unselected). */
val GlassColors.fillSubtle: Color get() = surfaces.fillSubtle
/** Keyboard preview well, deck wells, the deck guide's notes box. */
val GlassColors.fillWell: Color get() = surfaces.fillWell
/** Keyboard popup choices, the deck's small keys / stick-mouse button off. */
val GlassColors.fillChip: Color get() = surfaces.fillChip
/** A key's face (the keyboard, the deck) — [functional]: the dimmer keys (Shift, Enter, the bar's). */
fun GlassColors.keyFill(functional: Boolean): Brush = if (functional) surfaces.keyFillFunctional else surfaces.keyFill
/** A key held down (the deck). */
val GlassColors.keyPressed: Brush get() = surfaces.keyPressed
/** The keyboard's key press flash. */
val GlassColors.pressVeil: Color get() = surfaces.pressVeil
/** A sunk well (Game controls' key picker, the gyro's live box). */
val GlassColors.recess: Color get() = surfaces.recess
/** A warning notice's tint: the bright amber, whatever [GlassColors.warn] is for text. */
internal val GlassColors.warnWash: Color get() = surfaces.warnWash
/** 1.5-beta2 (GitHub #134): a neutral button badge's chip and rim (shoulders, sticks, system buttons, the D-pad, the AYN chip;
 *  the face buttons in "One colour") — ControlGlyphs' literals, unchanged. */
internal val GlassColors.glyphChip: Color get() = surfaces.glyphChip
internal val GlassColors.glyphRim: Color get() = surfaces.glyphRim
/** 1.5-beta3 (token pass, R2): the frost over the live blur ("What's behind", GlassScreen), opaque: GlassScreen sets its alpha. */
internal val GlassColors.frost: Color get() = surfaces.frost
/** 1.5-beta3 (token pass): a slider's empty track (it must read on light glass too: white on white vanished). */
internal val GlassColors.track: Color get() = surfaces.track
/** 1.5.1 (panel polish B2, spec change 3): a graph's second series (the GPU beside the accent's CPU): a violet no state
 *  uses ([TokenArgb.seriesB]). */
val GlassColors.seriesB: Color get() = Color(TokenArgb.seriesB(dark))

/**
 * 1.5-beta3 (token pass): the tokens a window may give its own (the keyboards' colours
 * too) and a colour set moves with its base, held in [GlassColors] as one value. [surfacesFor] fills them; for
 * Wayfinder blue they are exactly the extension tokens' values of before (TokensGoldenTest).
 */
data class GlassSurfaces(
    val surfaceOverlay: Color,      // the keyboard overlay's and the deck's board (see-through)
    val surfaceSolid: Color,        // the IME's board; the guide's "couldn't load" screens
    val fillSubtle: Color,
    val fillWell: Color,
    val fillChip: Color,
    val keyFill: Brush,             // a letter key's face
    val keyFillFunctional: Brush,   // the dimmer keys (Shift, Enter, the bar's)
    val keyPressed: Brush,
    val pressVeil: Color,
    val recess: Color,
    val warnWash: Color,
    val glyphChip: Color,
    val glyphRim: Color,
    val frost: Color,               // the frost over the live blur, opaque
    val track: Color,               // a slider's empty track
    // 1.5-beta3 ("See-through keys"): how see-through a keyboard window was made (0-0.6; the app: 0). Above
    // 0 the controller's ring gets a contrasting inner edge (keyRing, litRing): the game shows through around it
    val clear: Float = 0f,
    // review fix (step L): behind the words drawn straight on a see-through keyboard's board (the controls legend, the deck's
    // header and footer lines, its hints): the board's colour at the alpha those words still read at over any game
    // ([boardWords]). Unspecified (no plate) when nothing is see-through
    val wordPlate: Color = Color.Unspecified,
)

/** 1.5-beta3 (token pass): the [GlassSurfaces] of a [dark] or light side whose base is [base]. The white and black at fixed
 *  alphas are neutral (they read on any colour) and stay as they were; the boards, the frost and the light track were drawn
 *  for Wayfinder blue's base and follow [base] ([TokenArgb.onBase]: blue's base gives them back byte for byte). */
private fun surfacesFor(dark: Boolean, base: Long) = GlassSurfaces(
    surfaceOverlay = Color(TokenArgb.surfaceOverlay(dark, base)),
    surfaceSolid = Color(TokenArgb.surfaceSolid(dark, base)),
    fillSubtle = if (dark) Color(0x1FFFFFFF) else Color(0x66FFFFFF),
    fillWell = if (dark) Color(0x26FFFFFF) else Color(0x80FFFFFF),
    fillChip = if (dark) Color(0x33FFFFFF) else Color(0x99FFFFFF),
    keyFill = Brush.verticalGradient(if (dark) listOf(Color(0x40FFFFFF), Color(0x26FFFFFF)) else listOf(Color(0xE6FFFFFF), Color(0xB3FFFFFF))),
    keyFillFunctional = Brush.verticalGradient(
        if (dark) listOf(Color(0x1FFFFFFF), Color(0x14FFFFFF)) else listOf(Color(0x66FFFFFF), Color(0x40FFFFFF))),
    keyPressed = Brush.linearGradient(listOf(Color(0x66FFFFFF), Color(0x40FFFFFF))),
    pressVeil = Color(0x33FFFFFF),
    recess = Color.Black.copy(alpha = 0.035f),
    warnWash = Color(TokenArgb.WARN).copy(alpha = if (dark) 0.22f else 0.35f),
    glyphChip = if (dark) Color(0x33FFFFFF) else Color(0x1A000000),
    glyphRim = if (dark) Color(0x66FFFFFF) else Color(0x40000000),
    frost = Color(TokenArgb.frost(base)),
    track = Color(TokenArgb.track(dark, base)),
)

val LocalGlass = staticCompositionLocalOf<GlassColors> { error("GlassColors not provided") }

/** 1.5-beta3 (step L): the [Look] the window's [LocalGlass] was built from ([ThorGlassTheme]); null outside a theme. */
val LocalLook = staticCompositionLocalOf<Look?> { null }

/**
 * True when the window behind us is being blurred live by the system (real glass
 * over the user's own background). [GlassScreen] then draws only a legibility tint
 * instead of the opaque aurora.
 */
val LocalRealGlass = androidx.compose.runtime.compositionLocalOf { false }

private val GlassType = Typography(
    headlineMedium = Typography().headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleMedium = Typography().titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = Typography().bodyLarge.copy(fontSize = 16.sp),
    labelLarge = Typography().labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
)

/** [this] with [other] mixed in by [amount] (0–1). */
private fun Color.compositeOverSelf(other: Color, amount: Float) = Color(
    red + (other.red - red) * amount, green + (other.green - green) * amount, blue + (other.blue - blue) * amount, alpha)

/** 1.4 (GitHub #66): for fixed-size surfaces (overlays) — the font size follows Android's setting up to 1.1×. */
@Composable
fun CappedFontScale(max: Float = 1.1f, content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    if (d.fontScale <= max) content()
    else CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
        androidx.compose.ui.unit.Density(d.density, max), content = content)
}

/** dev build 17 (WP8): "Your own colours" (AppSettings.customColours): background, cards, text, accent (ARGB). */
class CustomColours(val bg: Int, val card: Int, val text: Int, val accent: Int)

/** 1.5-beta3 (token pass): one side (dark or light) of a [ColourSet]: what the side's theme is built from (ARGB). */
data class SetSide(val base: Long, val blobs: List<Long>, val accent: Long, val accent2: Long)

/**
 * 1.5-beta3 (token pass): the app's colours, a dark and a light side; Black keeps its black and
 * takes the dark side's accent. [id]: its stable name in the settings and backups ("colour_set"); [name]: its words on the
 * Colour set card. The sets are [ColourSets.all] (Appearance › Colour set, 1.5-beta3 step L).
 */
data class ColourSet(val dark: SetSide, val light: SetSide, val id: String = "", val name: String = "") {
    companion object {
        /** Today's colours, the default (TokensGoldenTest freezes what they give). */
        val WAYFINDER_BLUE = ColourSet(
            dark = SetSide(
                base = TokenArgb.BLUE_DARK_BASE,
                blobs = listOf(
                    0xFF2F5BFF, // electric blue
                    0xFF8A3FFC, // violet
                    0xFFFF3D8B, // pink
                    0xFF00C2B8, // teal
                    0xFFFF8A3D, // amber
                ),
                accent = 0xFF3D9BFF, accent2 = 0xFF8A7BFF,
            ),
            light = SetSide(
                base = TokenArgb.BLUE_LIGHT_BASE,
                blobs = listOf(
                    0xFF4F86FF, // blue
                    0xFFB07CFF, // lilac
                    0xFFFF7EB6, // rose
                    0xFF3FDCCB, // mint
                    0xFFFFB45C, // apricot
                ),
                accent = 0xFF0A84FF, accent2 = 0xFF5E5CE6,   // Glass.Accent, Glass.Accent2
            ),
            id = ColourSets.BLUE, name = "Blue",
        )
    }
}

/**
 * 1.5-beta3 (step L; the owner's sets: blue, violet, ember, forest,
 * ocean). Each side's accent sits where the contrast rules hold (ColourSetsTest): on a dark side bright enough for dark text
 * on it (4.5 : 1) and dim enough for the white ring around it (3 : 1); on a light side dark enough for white text on it and
 * for reading as text on its pale base (3.3 : 1). Forest's accent is a teal, away from the green of "All set".
 */
object ColourSets {
    const val BLUE = "blue"
    val VIOLET = ColourSet(
        dark = SetSide(0xFF0C0816, listOf(0xFF7B3FFC, 0xFFC03FFC, 0xFFFF3DA8, 0xFF4F46E5, 0xFF9F7AEA), 0xFF9F7AEA, 0xFFB77BE6),
        light = SetSide(0xFFF5F2FB, listOf(0xFFB07CFF, 0xFFE09CFF, 0xFFFF9EC8, 0xFF8B9CFF, 0xFFC9A8FF), 0xFF7C3AED, 0xFF9333EA),
        id = "violet", name = "Violet")
    val EMBER = ColourSet(
        dark = SetSide(0xFF0E0A08, listOf(0xFFFF6A2B, 0xFFE0443A, 0xFFFFB13D, 0xFFB8326B, 0xFFFF8A3D), 0xFFDD6B20, 0xFFD9603A),
        light = SetSide(0xFFFBF4EA, listOf(0xFFFF9A5C, 0xFFFF7A6B, 0xFFFFC46B, 0xFFE88AA0, 0xFFFFB45C), 0xFFC2410C, 0xFFB8361C),
        id = "ember", name = "Ember")
    val FOREST = ColourSet(
        dark = SetSide(0xFF070D0B, listOf(0xFF1F9D6A, 0xFF00C2A8, 0xFF5FB83A, 0xFF138A8A, 0xFF2F7D4F), 0xFF148F80, 0xFF199275),
        light = SetSide(0xFFF1F5F1, listOf(0xFF6FD3A0, 0xFF5FE0CB, 0xFFA8DC7A, 0xFF7CC9C9, 0xFF9BD8A8), 0xFF0E7C6E, 0xFF0E7B65),
        id = "forest", name = "Forest")
    val OCEAN = ColourSet(
        dark = SetSide(0xFF050C10, listOf(0xFF0096C7, 0xFF00C2D8, 0xFF2F5BFF, 0xFF00B3A1, 0xFF3DA5FF), 0xFF0E8FB5, 0xFF2A86D0),
        light = SetSide(0xFFEEF6F8, listOf(0xFF5FC8F0, 0xFF6FE6F0, 0xFF7FA0FF, 0xFF5FE0CB, 0xFF8FD0FF), 0xFF0A6F99, 0xFF1C66B5),
        id = "ocean", name = "Ocean")
    /** In the card's order: today's first (the default). */
    val all: List<ColourSet> get() = listOf(ColourSet.WAYFINDER_BLUE, VIOLET, EMBER, FOREST, OCEAN)
    /** The set saved as [id]; an unknown or missing id (a backup from a newer version, a typo) is Wayfinder blue. */
    fun byId(id: String?): ColourSet = all.firstOrNull { it.id == id } ?: ColourSet.WAYFINDER_BLUE
}

/**
 * 1.5-beta3 (token pass): everything a window's colours are built from, in one value: [dark] (the
 * theme's light or dark), [black] (Black: dark only), [custom] ("Your own colours", null: off), [faces] (Button colours) and
 * [colours] (the colour set, today's by default). The next inputs (a chosen set, Plain) join here, not as more arguments.
 */
data class Look(
    val dark: Boolean,
    val black: Boolean = false,
    val custom: CustomColours? = null,
    val faces: ButtonColours = ButtonColours(),
    val colours: ColourSet = ColourSet.WAYFINDER_BLUE,
    // 1.5-beta3 (step L): Appearance › Style › Plain, and its High contrast (only with Plain)
    val plain: Boolean = false,
    val highContrast: Boolean = false,
)

/** dev build 17 (WP8): the theme's colours from its inputs — the composable theme and (WP10) the overlays read this one
 *  answer. [Look.custom] = "Your own colours" (null: off). 1.5-beta2 (GitHub #134): [Look.faces] = Button colours (any theme).
 *  1.5-beta3 (token pass): one [Look]; the set's sides give the bases, blobs and accents, the greys follow the base. */
fun glassColorsFor(look: Look): GlassColors {
    // 1.5-beta3 (D-22, GSL-164): Your own colours ignore the colour set (a set left chosen gave the boards, the fills and the
    // keys its base): with them, every grey is Wayfinder blue's, as before the sets
    val set = if (look.custom != null) ColourSet.WAYFINDER_BLUE else look.colours; val d = set.dark; val l = set.light
    // 1.5-beta3 (token pass, R3 / R4): Wayfinder blue keeps today's text-on-accent and ring rules (TokensTest pins white on
    // #3D9BFF and the white ring); a set's are chosen by contrast against its accent and its card (the panel over the base)
    val todays = set == ColourSet.WAYFINDER_BLUE
    fun onAccent(accent: Long) = Color(if (todays) TokenArgb.onAccent(accent) else TokenArgb.onAccentByContrast(accent))
    fun ring(dark: Boolean, accent: Long, text: Long, panel: Long, base: Long) = Color(
        if (todays) TokenArgb.focusRing(dark, accent, text)
        else TokenArgb.focusRingByContrast(accent, text, TokenArgb.mix(base, panel or 0xFF000000, ((panel shr 24) and 0xFF) / 255.0)))
    // b3za (GSL-203): a set's words in its accent on a dark side's card (the panel over the base), as the ring reads its card
    fun ink(accent: Long, panel: Long, base: Long): Color? = if (todays) null
        else Color(TokenArgb.inkOn(accent, TokenArgb.mix(base, panel or 0xFF000000, ((panel shr 24) and 0xFF) / 255.0)))
    val themed = if (look.black) {
        // 1.3: pure black (OLED) — no aurora, frost a touch lighter so the panels still read. 1.5-beta3 (token pass): its greys
        // are the dark side's (as they were: the sheet, the well, the board of Dark). Step L: Wayfinder
        // blue's dark greys whatever the set, so in Black a set changes only the accent
        val grey = TokenArgb.BLUE_DARK_BASE
        GlassColors(
            dark = true,
            base = Color.Black,
            blobs = listOf(Color.Black),
            blobAlpha = 0f,
            scrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
            panelFill = Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x14FFFFFF))),
            panelFillFocused = Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x24FFFFFF))),
            panel = Color(0x1FFFFFFF),
            rimTop = Color(0x66FFFFFF),
            rimBottom = Color(0x1FFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xD1FFFFFF),
            textTertiary = Color(0x94FFFFFF),
            accent = Color(d.accent), accent2 = Color(d.accent2),
            danger = Color(TokenArgb.danger(true)), warn = Color(TokenArgb.warn(true)),
            surfaceModal = Color(TokenArgb.surfaceModal(true, base = grey)), wash = Color(TokenArgb.wash(true, base = grey)),
            onAccent = onAccent(d.accent),
            focusRing = ring(true, d.accent, 0xFFFFFFFF, 0x1FFFFFFF, 0xFF000000),
            inkOverride = ink(d.accent, 0x1FFFFFFF, 0xFF000000),
            glassPrimary = true,   // b3zc (U05): a Glass look (plainOf and Your own colours set it off)
            optionWell = Color(TokenArgb.optionWell(true, base = grey)),
            positive = Color(TokenArgb.positive(true)),
            surfaces = surfacesFor(true, grey),
        )
    } else if (look.dark) {
        GlassColors(
            dark = true,
            base = Color(d.base),
            blobs = d.blobs.map { Color(it) },
            blobAlpha = 0.60f,
            scrim = Brush.verticalGradient(listOf(Color(0x14000000), Color(0x40000000))),
            panelFill = Brush.verticalGradient(listOf(Color(0x26FFFFFF), Color(0x0FFFFFFF))),
            panelFillFocused = Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x1FFFFFFF))),
            panel = Color(0x1FFFFFFF),
            rimTop = Color(0x99FFFFFF),
            rimBottom = Color(0x29FFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xD1FFFFFF),
            textTertiary = Color(0x94FFFFFF),
            accent = Color(d.accent), accent2 = Color(d.accent2),
            danger = Color(TokenArgb.danger(true)), warn = Color(TokenArgb.warn(true)),
            surfaceModal = Color(TokenArgb.surfaceModal(true, base = d.base)), wash = Color(TokenArgb.wash(true, base = d.base)),
            onAccent = onAccent(d.accent),
            focusRing = ring(true, d.accent, 0xFFFFFFFF, 0x1FFFFFFF, d.base),
            inkOverride = ink(d.accent, 0x1FFFFFFF, d.base),
            glassPrimary = true,   // b3zc (U05): a Glass look (plainOf and Your own colours set it off)
            optionWell = Color(TokenArgb.optionWell(true, base = d.base)),
            positive = Color(TokenArgb.positive(true)),
            surfaces = surfacesFor(true, d.base),
        )
    } else {
        GlassColors(
            dark = false,
            base = Color(l.base),
            blobs = l.blobs.map { Color(it) },
            blobAlpha = 0.72f,
            scrim = Brush.verticalGradient(listOf(Color(0x0AFFFFFF), Color(0x1FFFFFFF))),
            panelFill = Brush.verticalGradient(listOf(Color(0x73FFFFFF), Color(0x38FFFFFF))),
            panelFillFocused = Brush.verticalGradient(listOf(Color(0xB3FFFFFF), Color(0x73FFFFFF))),
            panel = Color(0x73FFFFFF),
            // build 18 (A4): the rim 50 % stronger on light glass (was F2 / 4D) — cards keep an edge over a white app
            rimTop = Color(0xFFFFFFFF),
            rimBottom = Color(0x73FFFFFF),
            textPrimary = Color(0xFF0A0C14),
            textSecondary = Color(0xC7000000),
            textTertiary = Color(0x8A000000),
            accent = Color(l.accent), accent2 = Color(l.accent2),
            danger = Color(TokenArgb.danger(false)), warn = Color(TokenArgb.warn(false)),
            surfaceModal = Color(TokenArgb.surfaceModal(false, base = l.base)), wash = Color(TokenArgb.wash(false, base = l.base)),
            onAccent = onAccent(l.accent),
            focusRing = ring(false, l.accent, 0xFF0A0C14, 0x73FFFFFF, l.base),
            glassPrimary = true,   // b3zc (U05): a Glass look (plainOf and Your own colours set it off)
            optionWell = Color(TokenArgb.optionWell(false, base = l.base)),
            positive = Color(TokenArgb.positive(false)),
            surfaces = surfacesFor(false, l.base),
        )
    }
    // 1.4 (GitHub #24): your own colours — flat: solid background and cards, no aurora. 1.5-beta3 (step L): then Plain
    val custom = look.custom ?: return plainOf(themed.copy(faces = look.faces), look, themed.base)
    val bg = Color(custom.bg); val card = Color(custom.card); val text = Color(custom.text); val acc = Color(custom.accent)
    val lightBg = bg.luminance() > 0.5f
    val cardArgb = TokenArgb.of(custom.card)
    return themed.copy(
        dark = !lightBg, base = bg, blobs = listOf(bg), blobAlpha = 0f,
        scrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
        panelFill = Brush.verticalGradient(listOf(card, card)),
        panelFillFocused = Brush.verticalGradient(listOf(card.copy(alpha = 1f).compositeOverSelf(text, 0.10f), card.compositeOverSelf(text, 0.06f))),
        panel = card, rimTop = text.copy(alpha = 0.22f), rimBottom = text.copy(alpha = 0.08f),
        // build 18 (A24, MORE-D01): the secondary / tertiary text no fainter than reads on their card (4.5 / 3 : 1) — at a
        // fixed 0.82 / 0.58 the captions vanished on a low-contrast pair (blue text on cyan cards)
        textPrimary = text,
        textSecondary = text.copy(alpha = TokenArgb.minAlpha(TokenArgb.of(custom.text), cardArgb, 4.5, 0.82).toFloat()),
        textTertiary = text.copy(alpha = TokenArgb.minAlpha(TokenArgb.of(custom.text), cardArgb, 3.0, 0.58).toFloat()),
        accent = acc, accent2 = acc.compositeOverSelf(Color(0xFF8A7BFF), 0.35f), inkOverride = null,   // b3za: theirs
        glassPrimary = false,   // b3zc (U05): their accent words, as before (flat cards, no frost)
        // dev build 17 (WP8): red and amber follow the background's light or dark; the popup card and the wash are the card's
        danger = Color(TokenArgb.danger(!lightBg)), warn = Color(TokenArgb.warn(!lightBg)),
        surfaceModal = Color(TokenArgb.surfaceModal(!lightBg, cardArgb)), wash = Color(TokenArgb.wash(!lightBg, cardArgb)),
        onAccent = Color(TokenArgb.onAccent(TokenArgb.of(custom.accent))),
        // build 18 (A1 / A3): the ring reads on their accent and card; the unselected option's base is their card
        focusRing = Color(TokenArgb.focusRing(!lightBg, TokenArgb.of(custom.accent), TokenArgb.of(custom.text), cardArgb)),
        optionWell = Color(TokenArgb.optionWell(!lightBg, cardArgb)),
        positive = Color(TokenArgb.positive(!lightBg, cardArgb)),       // build 18 (A23): the green that reads on their card
        // 1.5-beta3 (token pass): the boards, fills and keys follow their background's light or dark, as the extension tokens did
        surfaces = surfacesFor(!lightBg, (if (lightBg) l else d).base),
        faces = look.faces,
        // 1.5-beta3 (step L, Plain look problem 3): fully flat — no light bevel (it drew while Light refraction was on,
        // a switch this theme hides)
        bevel = false,
    ).let { plainOf(it, look, null) }
}

/**
 * 1.5-beta3 (step L): [g] in the Plain look when [Look.plain] (else [g] as it is). Plain
 * removes decoration only: no aurora (blobAlpha 0, no scrim), solid cards ([TokenArgb.plainCard]) on a touch darker light
 * base, one solid outline that reads against the base (3 : 1), the secondary and tertiary text no fainter than 4.5 and 3 : 1,
 * accent2 = the accent (every gradient flat), opaque keyboard boards and solid keys. The focus ring, the text on the accent,
 * the reds, ambers and greens stay (a set's ring is chosen again on the plain card). [themeBase]: the built-in theme's base
 * (null: Your own colours, whose colours all stay theirs: only the gloss, the gradient and the bevel go).
 * High contrast ([Look.highContrast], only with Plain): the strongest text and outlines — secondary 7 : 1, tertiary 4.5 : 1,
 * the outline 4.5 : 1 against the base and the card (PlainLookTest).
 */
private fun plainOf(g: GlassColors, look: Look, themeBase: Color?): GlassColors {
    if (!look.plain) return g
    val hc = look.highContrast
    val text = TokenArgb.of(g.textPrimary.toArgb()) or 0xFF000000
    if (themeBase == null) {
        // Your own colours: theirs stay; a flat accent, solid keys, opaque boards; High contrast raises the text and the edge
        val card = TokenArgb.of(g.panel.toArgb()) or 0xFF000000
        val base = TokenArgb.of(g.base.toArgb()) or 0xFF000000
        val rim = if (hc) Color(TokenArgb.outline(text, base, card, TokenArgb.HC_OUTLINE, both = true)) else g.rimTop
        return g.copy(
            accent2 = g.accent, plain = true, bevel = false, glassPrimary = false, rimTop = rim, rimBottom = rim,
            textSecondary = if (!hc) g.textSecondary
                else Color(TokenArgb.withAlpha(text, TokenArgb.plainTextAlpha(text, card, base, TokenArgb.HC_SECONDARY, 0.92))),
            textTertiary = if (!hc) g.textTertiary
                else Color(TokenArgb.withAlpha(text, TokenArgb.plainTextAlpha(text, card, base, TokenArgb.HC_TERTIARY, 0.80))),
            surfaces = plainSurfaces(g.surfaces, g.dark),
        )
    }
    val dark = g.dark
    val base = TokenArgb.plainBase(dark, TokenArgb.of(themeBase.toArgb()))
    val card = TokenArgb.plainCard(dark, base)
    val raised = TokenArgb.plainCardRaised(dark, base)
    val rim = Color(TokenArgb.outline(text, base, card, if (hc) TokenArgb.HC_OUTLINE else TokenArgb.PLAIN_OUTLINE, both = hc))
    val secondary = TokenArgb.plainTextAlpha(text, card, base, if (hc) TokenArgb.HC_SECONDARY else 4.5, if (hc) 0.92 else 0.86)
    val tertiary = TokenArgb.plainTextAlpha(text, card, base, if (hc) TokenArgb.HC_TERTIARY else 3.0, if (hc) 0.80 else 0.66)
    val todays = look.colours == ColourSet.WAYFINDER_BLUE
    return g.copy(
        base = Color(base), blobs = listOf(Color(base)), blobAlpha = 0f,
        scrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
        panelFill = Brush.verticalGradient(listOf(Color(card), Color(card))),
        panelFillFocused = Brush.verticalGradient(listOf(Color(raised), Color(raised))),
        panel = Color(card), rimTop = rim, rimBottom = rim,
        textSecondary = Color(TokenArgb.withAlpha(text, secondary)),
        textTertiary = Color(TokenArgb.withAlpha(text, tertiary)),
        accent2 = g.accent,
        // Wayfinder blue keeps its ring rule (it reads on the plain card too: PlainLookTest); a set's is chosen on the plain card
        focusRing = if (todays) g.focusRing
            else Color(TokenArgb.focusRingByContrast(TokenArgb.of(g.accent.toArgb()), text, card)),
        optionWell = Color(card),
        plain = true, bevel = false, glassPrimary = false,   // b3zc (U05): Plain keeps its accent words
        surfaces = plainSurfaces(g.surfaces, dark),
    )
}

/** Plain's boards and keys (1.5-beta3, step L): the boards opaque (no blur behind them any more: the game showed sharp through
 *  the 60 % board), the key faces solid tones of the board ([TokenArgb.plainKeys]), the press a solid step (on a light key a
 *  darker one: the white veil never showed there). The neutral fills stay. */
internal fun plainSurfaces(s: GlassSurfaces, dark: Boolean): GlassSurfaces {
    val board = TokenArgb.of(s.surfaceSolid.toArgb()) or 0xFF000000
    val k = TokenArgb.plainKeys(dark, board)
    fun solid(c: Long) = Brush.verticalGradient(listOf(Color(c), Color(c)))
    return s.copy(
        surfaceOverlay = Color(board), surfaceSolid = Color(board),
        keyFill = solid(k[0]), keyFillFunctional = solid(k[1]), keyPressed = solid(k[2]),
        pressVeil = Color(if (dark) 0x33FFFFFF else 0x1F000000),
    )
}

/** dev build 17 (WP10, critique K5): the theme outside Compose — the overlays (FocusCue), the deck and the keyboard read
 *  the same answer [ThorGlassTheme] provides ([glassColorsFor]). */
object GlassTokens {
    /** Dark? The theme setting, else the system's night mode on [ctx] (a display context for an overlay). */
    fun isDark(ctx: android.content.Context): Boolean = when (app.wayfinder.AppSettings.themeMode) {
        app.wayfinder.ThemeMode.DARK, app.wayfinder.ThemeMode.BLACK -> true
        app.wayfinder.ThemeMode.LIGHT -> false
        app.wayfinder.ThemeMode.SYSTEM -> (ctx.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    /** 1.5-beta3 (token pass): the theme's inputs ([Look]) for a [dark] or light window, from the settings: the one place
     *  [resolve] and [ThorGlassTheme] read them (state: a composition that calls this follows a change live). */
    fun look(dark: Boolean): Look = Look(dark, dark && app.wayfinder.AppSettings.themeMode == app.wayfinder.ThemeMode.BLACK,
        app.wayfinder.AppSettings.customColours(), app.wayfinder.AppSettings.buttonColours(),   // 1.5-beta2 (GitHub #134)
        // 1.5-beta3 (step L): the colour set, Plain and its High contrast
        app.wayfinder.AppSettings.colourSet(), app.wayfinder.AppSettings.plainLook, app.wayfinder.AppSettings.highContrastOn())
    /** The colours a Wayfinder window on [ctx]'s display draws with — black and "Your own colours" included. */
    fun resolve(ctx: android.content.Context): GlassColors = isDark(ctx).let { glassColorsFor(look(it)) }
}

@Composable
fun ThorGlassTheme(dark: Boolean, content: @Composable () -> Unit) {
    // dev build 17 (WP8): one builder (glassColorsFor) — WP10's overlays read the same answer
    val colors = glassColorsFor(GlassTokens.look(dark))   // 1.5-beta3 (token pass): one Look (Button colours, Black, own colours)
    val scheme = if (colors.dark)
        darkColorScheme(primary = colors.accent, background = colors.base, surface = Color(0xFF161B3A))
    else
        lightColorScheme(primary = colors.accent, background = colors.base, surface = Color(0xFFEAF0FF))

    // 1.5-beta3 (step L): and the inputs it was built from (the keyboards build theirs from them: KeyboardLook)
    CompositionLocalProvider(LocalGlass provides colors, LocalLook provides GlassTokens.look(dark)) {
        MaterialTheme(colorScheme = scheme, typography = GlassType, content = content)
    }
}

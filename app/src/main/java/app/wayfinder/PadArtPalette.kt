package app.wayfinder

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import app.wayfinder.ui.TokenArgb

/*
 * 1.5-beta3 step C (the owner: "controllers must look like their real-life counterparts"): the ONE
 * file that holds the controllers' real colours (their plastic, their buttons' print, the Thor's screen) and the marks drawn
 * on them (the yellow job tags of the approved mockups). Everything else in a picture is the theme's ([PicTheme], built from
 * the glass tokens): the outline that keeps a body readable on the card, the mini Thor's frame and lit screen, the battery.
 * Values are ARGB, from the photo redraws the owner approved (2026-11-25: the _new.svg files,
 * their review; before them a drawing script). Pure Kotlin: the JVM tests read it (ControllerPicturesTest;
 * SourceRulesTest keeps colour literals of the pictures in this file).
 */

/** The theme a picture is drawn on, as ARGB: [card] the opaque card under it (the panel over the base), [text] the primary
 *  text, [dim] the secondary text, [accent] / [onAccent], [dark] its mode, [highContrast] Plain's High contrast. */
data class PicTheme(val dark: Boolean, val card: Long, val text: Long, val dim: Long, val accent: Long, val onAccent: Long,
                    val highContrast: Boolean = false,
                    /** Step C review (rules 3): on a selected option's accent fill, its two ends (accent, accent2) — null on a
                     *  card. The picture is then drawn for that fill: [card] its middle, [text] the edge that reads on both ends. */
                    val fill: Pair<Long, Long>? = null,
                    /** The dark (unlit) screen of the mini Thor ([PadArtPalette.SCREEN_OFF]). */
                    val screenOff: Long = PadArtPalette.SCREEN_OFF) {
    /** How far an outline must stand off the card: 3 : 1 (a picture's edge), 4.5 : 1 with High contrast. */
    val edgeTarget: Double get() = if (highContrast) 4.5 else 3.0
    /** Drawn on a selected option's fill ([fill]). */
    val selected: Boolean get() = fill != null

    /**
     * Step C review (rules 3): this theme on a selected option's fill (GlassOption's selectedFill: the accent to accent2):
     * the edge is near-black or white, whichever reads better on BOTH ends (a right Joy-Con's blue body on the blue accent
     * kept its shape only by its edge); the mini Thor's lit screen white and the unlit one dark, as on a card.
     */
    fun onFill(accent1: Long, accent2: Long): PicTheme {
        val a = accent1 or 0xFF000000; val b = accent2 or 0xFF000000
        val mid = TokenArgb.mix(a, b, 0.5)
        fun worst(c: Long) = minOf(TokenArgb.contrast(c, a), TokenArgb.contrast(c, b))
        val edge = if (worst(PadArtPalette.EDGE_DARK) >= worst(PadArtPalette.PRINT_WHITE)) PadArtPalette.EDGE_DARK else PadArtPalette.PRINT_WHITE
        val darkFill = edge == PadArtPalette.PRINT_WHITE
        // the mini Thor's lit screen stays white and the unlit one dark on any fill: the lit one keeps reading as lit
        return PicTheme(darkFill, mid, edge, edge, PadArtPalette.PRINT_WHITE, PadArtPalette.SCREEN_OFF, highContrast, a to b)
    }
}

object PadArtPalette {
    // ── the Xbox Series, carbon black (xbox_new.svg); the generic pad (generic_new.svg) and Robot White
    //    (xbox-white_new.svg) share its parts ──
    const val GENERIC_BOTTOM = 0xFF1E1F23; const val GENERIC_BUMPER_BOTTOM = 0xFF313338
    const val GENERIC_BUMPER_TOP = 0xFF4C4F56; const val GENERIC_GUIDE_EDGE = 0x24FFFFFFL
    const val GENERIC_PRINT = 0xFFE8E8E8; const val GENERIC_TOP = 0xFF3A3C42; const val XBOX_A = 0xFF4CC46A
    const val XBOX_B = 0xFFEF5B5B; const val XBOX_BOTTOM = 0xFF141519; const val XBOX_BUMPER_BOTTOM = 0xFF2A2C31
    const val XBOX_BUMPER_TOP = 0xFF43464D; const val XBOX_CROSS_BOTTOM = 0xFF2F3238; const val XBOX_CROSS_TOP = 0xFF3A3D44
    const val XBOX_CUP_GAP = 0xFF0C0D10; const val XBOX_CUP_HI = 0xFF4A4E58; const val XBOX_CUP_LO = 0xFF2A2D34
    const val XBOX_DISH_IN = 0xFF0C0D10; const val XBOX_DISH_OUT = 0xFF1C1D22; const val XBOX_GAP = 0xFF060708
    const val XBOX_GUIDE_HI = 0xFFECEEF1; const val XBOX_GUIDE_LO = 0xFFC4C7CD; const val XBOX_GUIDE_MID = 0xFFE6E7EA
    const val XBOX_GUIDE_RIM = 0xFF8A8D94; const val XBOX_GUIDE_SHADE = 0x21000000L; const val XBOX_KEY_HI = 0xFF2A2C32
    const val XBOX_KEY_LO = 0xFF0D0E11; const val XBOX_PRINT = 0xFFC9CED6; const val XBOX_RING_HI = 0xFF2E3038
    const val XBOX_RING_LO = 0xFF121317; const val XBOX_TOP = 0xFF2B2D33; const val XBOX_WELL = 0xFF08090B
    const val XBOX_WHITE_BOTTOM = 0xFFD3D6DC; const val XBOX_WHITE_BUMPER_BOTTOM = 0xFFC4C8CF
    const val XBOX_WHITE_BUMPER_TOP = 0xFFE6E8EC; const val XBOX_WHITE_TOP = 0xFFF4F5F7; const val XBOX_X = 0xFF4D8DFF
    const val XBOX_Y = 0xFFF2C94C
    // ── the DualSense, white (dualsense_new_coloursyms.svg): the body, the black plate down the grips, its light bars,
    //    the wedge D-pad ──
    const val DS_ARROWS = 0xFF80858D; const val DS_BOTTOM = 0xFFD5D9DF; const val DS_CREATE = 0xFFF3F4F6
    const val DS_EDGE = 0xFF8F949C; const val DS_GRILLE = 0xFF0B0C0F; const val DS_KEYS = 0xFFECEEF1
    const val DS_L1 = 0xFFD5D9DF; const val DS_LIGHTBAR = 0xFF4AA3FF; const val DS_LIP = 0xFFC9CDD4
    const val DS_MUTE = 0xFFC9CDD3; const val DS_PAD = 0xFFE9EBEE; const val DS_PLATE_BOTTOM = 0xFF1C1D22
    const val DS_PLATE_TOP = 0xFF2A2C32; const val DS_PS_EDGE = 0x38FFFFFFL; const val DS_PS_MARK = 0xFF9AA0A8
    const val DS_STICK_CAP = 0xFF15171C; const val DS_STICK_DISH = 0xFF0D0E12; const val DS_STICK_HI = 0xFF3E424C
    const val DS_STICK_KNURL = 0xFF50545D; const val DS_STICK_LO = 0xFF0E1014; const val DS_STICK_MID = 0xFF1A1C22
    const val DS_TOP = 0xFFFAFBFC
    // ── the DualShock 4, second model, jet black (dualshock4_new.svg): the pods, the stick housings, the touchpad and
    //    its light bar ──
    const val DS4_ARROWS = 0xFF6D717A; const val DS4_BOTTOM = 0xFF141519; const val DS4_BUMPER_BOTTOM = 0xFF202227
    const val DS4_BUMPER_TOP = 0xFF36383E; const val DS4_CAP_HI = 0xFF40444F; const val DS4_CAP_LO = 0xFF0D0E12
    const val DS4_CAP_MID = 0xFF1B1D23; const val DS4_GRILLE = 0xFF08090B; const val DS4_HOUSING_HI = 0xFF2C2F36
    const val DS4_HOUSING_LO = 0xFF15161A; const val DS4_KEY_EDGE = 0x8C000000; const val DS4_KEY_HI = 0xFF262930
    const val DS4_KEY_LO = 0xFF0F1013; const val DS4_PAD = 0xFF1D1F24; const val DS4_PAD_EDGE = 0x80000000
    const val DS4_POD_EDGE = 0x12FFFFFFL; const val DS4_POD_IN = 0xFF1C1E23; const val DS4_POD_OUT = 0xFF25272D
    const val DS4_SHARE = 0xFF0E0F12; const val DS4_SHARE_EDGE = 0x14FFFFFFL; const val DS4_TOP = 0xFF2B2D33
    // ── the Switch Pro Controller, black (pro_new.svg): matte grips, the smoke face shell, L and R ──
    const val PRO_ARROWS = 0x8CFFFFFF; const val PRO_BAND = 0xFF2C2E33; const val PRO_BEZEL = 0x24FFFFFFL
    const val PRO_CAPTURE_DIMPLE = 0xFF8A8E98; const val PRO_DISH = 0x1F000000L; const val PRO_DISH_EDGE = 0x59000000L
    const val PRO_GRIP_BOTTOM = 0xFF2B2D32; const val PRO_GRIP_TOP = 0xFF393B40; const val PRO_HOME_RING = 0xFF16181C
    const val PRO_HOME_RING_EDGE = 0xFF7D828C; const val PRO_KEY = 0xFF0E0F12; const val PRO_KEY_EDGE = 0x2EFFFFFFL
    const val PRO_PRINT = 0xFFF2F2F2; const val PRO_SEAM = 0x29FFFFFFL; const val PRO_SHEEN = 0x17FFFFFFL
    const val PRO_SMALL_RING = 0x4C000000L; const val PRO_SMALL_RING_EDGE = 0x1FFFFFFFL
    const val PRO_SMOKE_BOTTOM = 0xFF32343A; const val PRO_SMOKE_TOP = 0xFF3D3F45; const val PRO_SYM = 0xFFC9CCD2
    const val PRO_WELL = 0xFF0B0C0F
    // ── the Joy-Cons: neon blue left, neon red right (joycons_new.svg); a lone one's rail, SL / SR, player lights, sync
    //    (joycon_l_new.svg, joycon_r_new.svg); JC_RAIL_KEY is step C's rail key (PadPictures.rail, kept) ──
    const val JC_BLUE_BOTTOM = 0xFF06A5D3; const val JC_BLUE_TOP = 0xFF30C3EE; const val JC_CAPTURE_RING = 0xFF4A4E57
    const val JC_HOME_RING = 0xFFA3A6BA; const val JC_KEY = 0xFF1D1F25; const val JC_LIGHT_OFF = 0xFF3A3D45
    const val JC_LIGHT_ON = 0xFF38B54A; const val JC_PRINT = 0xFFE8E8EA; const val JC_RAIL = 0xFF17191E
    const val JC_RAIL_KEY = 0xFF5A5E68; const val JC_RED_BOTTOM = 0xFFE7311F; const val JC_RED_TOP = 0xFFFF5442
    const val JC_SHOULDER = 0xFF2A2C32; const val JC_SYNC = 0xFF2C2F36
    // ── the AYN Thor, GREY edition (the owner: thor_grey_option.svg; its icon and the mini Thors the same): the light grey
    //    body, its coloured face buttons, the lit top screen ──
    const val THOR_A = 0xFFC8282E; const val THOR_B = 0xFFE9B824; const val THOR_BARREL_HI = 0xFFE2DBD4
    const val THOR_BARREL_LO = 0xFFB9B0A7; const val THOR_BARREL_MID = 0xFFCFC7BF; const val THOR_BOTTOM = 0xFFC6BDB4
    const val THOR_CAP_EDGE = 0x8C000000; const val THOR_CAP_HI = 0xFF8A898F; const val THOR_CAP_LO = 0xFF47464B
    const val THOR_CAP_MID = 0xFF5E5D63; const val THOR_CUP_EDGE = 0x24FFFFFFL; const val THOR_CUP_IN = 0xFF6D6C72
    const val THOR_CUP_OUT = 0xFF4E4D52; const val THOR_DISH = 0xFFCFC7BF; const val THOR_DISH_EDGE = 0x1A000000L
    const val THOR_DPAD = 0xFF57534F; const val THOR_FACE_EDGE = 0x59FFFFFFL; const val THOR_GLARE = 0x1FFFFFFFL
    const val THOR_GLASS = 0xFF06070A; const val THOR_KEY_EDGE = 0x40000000L; const val THOR_MARK = 0xFF8E877F
    const val THOR_OFF_FROM = 0xFF151A26; const val THOR_OFF_TO = 0xFF0B0D14; const val THOR_SCREEN_FROM = 0xFF3A6FD8
    const val THOR_SCREEN_TO = 0xFF7A4FE0; const val THOR_SEAM = 0x2E000000L; const val THOR_SLIT = 0xFF2A2420
    const val THOR_SMALL_KEY = 0xFF5D5B5F; const val THOR_STICK_LIGHT = 0x8CFFFFFF; const val THOR_STRIP_BOTTOM = 0xFFC2B9B0
    const val THOR_STRIP_TOP = 0xFFD6CEC6; const val THOR_TOP = 0xFFDCD5CD; const val THOR_X = 0xFF2340B0
    const val THOR_Y = 0xFF1F7A45
    // ── PlayStation's marks, in their colours on the DualSense and the DualShock 4 ──
    const val PS_CIRCLE = 0xFFE65A5A; const val PS_CROSS = 0xFF4F8FE8; const val PS_SQUARE = 0xFFD67CC8
    const val PS_TRIANGLE = 0xFF2FB38A
    // ── the sticks (the set's recipe: a well, the cap, a thin ridge, a concave cup) and shared parts (STICK_LINE and
    //    SHEEN: step C's stick and sheen, PadPictures' kept helpers) ──
    const val DPAD_EDGE = 0x73000000L; const val KEY_EDGE = 0x66000000L; const val PRINT_WHITE = 0xFFFFFFFF
    const val SHEEN = 0x59FFFFFFL; const val SHEEN_END = 0x00FFFFFFL; const val STICK_CUP_HI = 0xFF25282F
    const val STICK_CUP_LO = 0xFF131418; const val STICK_HI = 0xFF4A4F5C; const val STICK_LINE = 0x1FFFFFFFL
    const val STICK_LO = 0xFF0E1014; const val STICK_MID = 0xFF1D2027; const val STICK_RIDGE = 0x1AFFFFFFL
    const val STICK_RING = 0xFF0B0C10

    /** The mini Thor's dark (unlit) screen (the theme's [PicTheme.screenOff]). */
    const val SCREEN_OFF = 0xFF0D1019
    /** The near-black edge of a picture on a light selected fill (the app's text on an accent, ui.TokenArgb.onAccent). */
    const val EDGE_DARK = 0xFF0A0C14

    // ── the marks drawn on a picture (the approved mockups' yellow): a job's tag, the mini Thor's badge ──
    const val MARK = 0xFFFFD166; const val MARK_INK = 0xFF1A1A12
    /** The mark's leader and its edge on a light card (the yellow alone is 1.4 : 1 on white). */
    const val MARK_LINE_LIGHT = 0xFF8A5A00

    /** The body's outline on [t]'s card: the text mixed into the card until it stands off it ([PicTheme.edgeTarget]) —
     *  a black Xbox on a dark card and a white DualSense on a light one both keep their shape. */
    fun rim(t: PicTheme): Long = if (t.selected) t.text else
        TokenArgb.outline(t.text or 0xFF000000, t.card or 0xFF000000, t.card or 0xFF000000, t.edgeTarget, false)
    /** The yellow mark's leader line and edge on [t]'s card (on a selected fill: the dark ink, the yellow's own). */
    fun markLine(t: PicTheme): Long = if (t.selected) MARK_INK else if (t.dark) MARK else MARK_LINE_LIGHT
}

/** The picture theme of the glass colours [g] ([highContrast]: Plain's High contrast): the card is the opaque panel over the
 *  base (the badges' "under"), the dim text composited on it. Pure: the JVM tests build it from glassColorsFor. */
internal fun picThemeOf(g: app.wayfinder.ui.GlassColors, highContrast: Boolean = false, selected: Boolean = false): PicTheme {
    fun argb(c: Color): Long = c.toArgbLong()
    val card = g.panel.compositeOverOpaque(g.base)
    val t = PicTheme(g.dark, argb(card), argb(g.textPrimary.compositeOverOpaque(card)), argb(g.textSecondary.compositeOverOpaque(card)),
        argb(g.accent.compositeOverOpaque(card)), argb(g.onAccent.compositeOverOpaque(g.accent.compositeOverOpaque(card))), highContrast)
    // a selected option's fill: the accent to accent2 over the option's well (Plain: the accent alone)
    return if (!selected) t else t.onFill(t.accent, argb((if (g.plain) g.accent else g.accent2).compositeOverOpaque(card)))
}
private fun Color.compositeOverOpaque(under: Color) = compositeOver(under.copy(alpha = 1f)).copy(alpha = 1f)
private fun Color.toArgbLong(): Long = toArgb().toLong() and 0xFFFFFFFFL

/**
 * 1.5-beta3 step G (phase 1, from step C's notes): the face badges of a SELECTED option (its accent fill, Face buttons:
 * every app, Nintendo picked). A badge's disc is its colour at 26 % over the card, and its letter or mark is chosen for that
 * disc (faceBadge / faceInk, by contrast); on the accent fill the disc took the accent under it and Y and B faded. On a
 * selected option each badge sits on an opaque disc of the card ([under]: the very disc its letter was chosen for) inside a
 * thin ring that reads on both ends of the fill ([edge]: the pictures' own edge there, [PicTheme.onFill]).
 */
internal data class FaceOnFill(val under: Long, val edge: Long)

internal fun faceOnFill(g: app.wayfinder.ui.GlassColors, highContrast: Boolean = false): FaceOnFill =
    FaceOnFill(picThemeOf(g, highContrast).card, PadArtPalette.rim(picThemeOf(g, highContrast, selected = true)))

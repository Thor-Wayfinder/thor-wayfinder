package app.wayfinder.ui

import android.graphics.PixelFormat
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * 1.5-beta3 (Plain look, phase 0): the glass that the keyboards, the deck, the Guide's chips and the View cues used to draw
 * by hand, in one place. The Plain look (phase 2) changes these and nothing outside ui/. SourceRulesTest.glassOnlyInUi keeps
 * it that way. Phase 0 draws exactly what the hand-drawn versions drew (no visible change).
 */

/** The accent fill: a selected tab or chip, a latched deck key, Enter and Shift on. Accent to accent2 corner to corner, or
 *  top to bottom with [vertical] (Wayfinder Keyboard's accent keys). */
fun GlassColors.accentFill(vertical: Boolean = false): Brush =
    if (vertical) Brush.verticalGradient(listOf(accent, accent2)) else Brush.linearGradient(listOf(accent, accent2))

/** The glass rim: a hairline bright at the top-left, clear at [clearAt], faint at the bottom-right. [topAlpha]: the top
 *  colour's alpha instead of the theme's (keys: 0.7). */
fun Modifier.glassRim(g: GlassColors, shape: Shape, clearAt: Float = 0.42f, topAlpha: Float? = null, width: Dp = 1.dp): Modifier =
    if (g.plain) border(width, g.keyEdge, shape)          // 1.5-beta3 (step L): Plain's key edge, solid and faint
    else border(
        width,
        Brush.linearGradient(0f to (if (topAlpha == null) g.rimTop else g.rimTop.copy(alpha = topAlpha)), clearAt to Color.Transparent, 1f to g.rimBottom),
        shape,
    )

/** 1.5-beta3 (step L): a key's edge in the Plain look: the text colour at 16 % — faint on a plain key, and what shows a black
 *  key on a black board (Black keys: #292929, the mockup's edge). Not the card outline (3 : 1 on every key was a grid). */
val GlassColors.keyEdge: Color get() = textPrimary.copy(alpha = 0.16f)

/** [litRing] in the window's colours ([LocalGlass]): the deck's lit cells (its litRim). */
fun Modifier.litRing(color: Color, shape: Shape): Modifier = composed { litRing(LocalGlass.current, color, shape) }

/** 1.5-beta3 (step L): the controller's ring on a keyboard: 2.5 dp of [GlassColors.focusRing] (it
 *  was the accent gradient: it vanished on Enter and on Shift while on, which are that gradient), with a 1 dp edge inside it
 *  ([TokenArgb.ringEdge]) while the keyboard is see-through ([GlassSurfaces.clear]): the game behind can be any colour. */
fun Modifier.litRing(g: GlassColors, color: Color, shape: Shape): Modifier =
    // review fix (step L): the ring is the OUTER node, so it is drawn last (a border draws its content, then its stroke): the
    // 3.5 dp edge first, the 2.5 dp ring over it, 1 dp of edge left showing inside. The other order hid the ring under its edge
    if (g.surfaces.clear > 0f) border(2.5.dp, color, shape).border(3.5.dp, Color(TokenArgb.ringEdge(TokenArgb.of(color.toArgb()))), shape)
    else border(2.5.dp, color, shape)

/** Wayfinder Keyboard's edge for a key or a bar button: the controller's lit one gets the 2.5 dp ring ([litRing]: since
 *  1.5-beta3 step L the solid focus ring, in Glass too), the others the glass rim ([rim]: keys yes, bar buttons none). */
fun Modifier.keyRing(g: GlassColors, shape: Shape, lit: Boolean, rim: Boolean = true): Modifier = when {
    lit -> litRing(g, g.focusRing, shape)                 // 1.5-beta3 (step L): the solid ring, in Glass too
    rim -> glassRim(g, shape, clearAt = 0.5f, topAlpha = 0.7f)
    else -> this
}

/** The light bevel on a key or a small control (the keyboards, the deck, the touchpad well): [glassLight] in the theme's
 *  light. Goes after the fill and before the rim and the focus or lit ring. */
fun Modifier.glassBevel(g: GlassColors, shape: Shape): Modifier = glassLight(shape, g.dark, on = g.bevel)   // 1.5-beta3: not in Plain / own colours

/** The glass rim for Android View cues (pills, tips, held tables): the same colours as [glassRim], 1.2 dp, clear at 0.45. */
fun glassRimDrawable(g: GlassColors, radius: Float, dp: Float): android.graphics.drawable.Drawable =
    RimDrawable(radius, dp, g.rimTop.toArgb(), g.rimBottom.toArgb(), solid = g.plain)

/** 1.5-beta3 (step L): the frost of an Android View cue (a pill, a tip, a held table) — the panel colour lit from the top, or
 *  in the Plain look one flat colour (FocusCue). */
fun glassFrostDrawable(g: GlassColors, radius: Float): android.graphics.drawable.Drawable =
    android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = radius
        orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
        colors = intArrayOf(g.panel.toArgb(), (if (g.plain) g.panel else g.panel.copy(alpha = g.panel.alpha * 0.4f)).toArgb())
    }

/** Specular rim: a hairline that's bright at the top-left ([top]) and fades toward the bottom-right ([bottom]). Dev build
 *  17 (WP10): the theme's rim colours. Moved here from FocusCue in 1.5-beta3. Step L: [solid] = the Plain look's outline. */
private class RimDrawable(private val radius: Float, private val dp: Float, private val top: Int, private val bottom: Int,
                          private val solid: Boolean = false) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.2f * dp
    }
    override fun draw(c: android.graphics.Canvas) {
        val b = bounds
        if (solid) { paint.shader = null; paint.color = top }
        else paint.shader = android.graphics.LinearGradient(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(top, top and 0x00FFFFFF, bottom),
            floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP,
        )
        val h = paint.strokeWidth / 2
        val r = minOf(radius, b.height() / 2f)
        c.drawRoundRect(b.left + h, b.top + h, b.right - h, b.bottom - h, r, r, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

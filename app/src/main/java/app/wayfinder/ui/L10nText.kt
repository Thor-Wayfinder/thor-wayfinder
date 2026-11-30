package app.wayfinder.ui

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/*
 * 1.5-beta3 step K (F28): the app's own Text and Icon. Every file imports these instead of material3's (the
 * call sites are unchanged: same names, same parameters), so every text on a page and every icon's TalkBack words reach
 * app.wayfinder.L10n at draw time. English (no language picked) is the text itself: nothing changes. LangSinkTest checks no
 * file draws material3's Text or Icon directly.
 */

/** The language's generation: read where a text is drawn, so every text redraws when the language changes. */
object LangState {
    val gen = mutableIntStateOf(0)
    fun bump() { gen.intValue++ }
}

/** [text] in the app's language (English: [text]); drawn inside a composable, it redraws when the language changes. */
fun tr(text: String): String {
    gen()
    return app.wayfinder.L10n.t(text)
}

/** Same as [tr] for an optional text (an icon's TalkBack words). */
fun trOrNull(text: String?): String? = text?.let { tr(it) }

private fun gen() = LangState.gen.intValue

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(tr(text), modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing,
    textDecoration, textAlign, lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style)

/** A styled text: translated when it is one plain run (no styles, no badges); a styled one is built from words its maker
 *  translates itself (LangSinkTest lists them). */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(
    if (text.spanStyles.isEmpty() && text.paragraphStyles.isEmpty() && inlineContent.isEmpty()) AnnotatedString(tr(text.text)) else text,
    modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign, lineHeight, overflow,
    softWrap, maxLines, minLines, inlineContent, onTextLayout, style)

/**
 * Review of step K (correctness 5, privacy 1): text that is not Wayfinder's own words, drawn as it is, never looked up in
 * a translation: what the user types (the keyboard's preview, what is being composed, the candidates), the clipboard's
 * items, the keys' characters. Through [Text] a typed "Stop" would show as a translation's word while "Stop" goes into the
 * field, and every keystroke's text would pass through the lookup. LangSinkTest lists where it is used.
 */
@Composable
fun UserText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textDecoration: TextDecoration? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(text, modifier, color, fontSize, fontWeight = fontWeight, textDecoration = textDecoration,
    overflow = overflow, softWrap = softWrap, maxLines = maxLines, style = style)

/** [UserText] for a styled text (the preview line with what is being composed underlined). */
@Composable
fun UserText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textDecoration: TextDecoration? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(text, modifier, color, fontSize, fontWeight = fontWeight, textDecoration = textDecoration,
    overflow = overflow, softWrap = softWrap, maxLines = maxLines, style = style)

@Composable
fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(imageVector, trOrNull(contentDescription), modifier, tint)

@Composable
fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(painter, trOrNull(contentDescription), modifier, tint)

@Composable
fun Icon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(bitmap, trOrNull(contentDescription), modifier, tint)

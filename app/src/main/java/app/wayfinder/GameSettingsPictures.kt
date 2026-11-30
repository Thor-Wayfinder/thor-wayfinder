package app.wayfinder

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.SdCard
import app.wayfinder.ui.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.wayfinder.ui.LocalGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * 1.5-beta3 step G, phase 4 (mockup 7b "Game settings"): the pictures of Game settings
 * and Which game?. None takes the focus or a touch: each sits in an option that has it, whose words TalkBack reads (the
 * pictures say nothing of their own). Colours from the theme only (the controllers' drawings: PadPictures, step C).
 */

/** Player 1 (study B5): the P1 badge and the controller that would be player 1 (the Thor, or a connected one's drawing). */
@Composable
internal fun PlayerOnePicture(family: PicFamily, selected: Boolean) {
    Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        PadOutline(family, selected = selected, pictureWidth = 40)
        PlayerBadge("P1", selected)
    }
}

/** The family a connected controller would be drawn as (the first by player number), else an Xbox-like one. */
internal fun connectedFamily(): PicFamily = ExtPadsCtl.byPlayer().firstOrNull()?.let { picFamilyOf(it) } ?: PicFamily.GENERIC

/** When it moves to the other screen (study B3): the mini Thor, a game moved to the top screen, the controller gone with it
 *  ([follows]) or left on the bottom screen ([MiniThor.follow], step C). */
@Composable
internal fun MovePicture(follows: Boolean, selected: Boolean) {
    val t = rememberPicTheme(selected)
    val pic = remember(follows, t) { MiniThor.follow(follows, t) }
    PadPictureView(pic, Modifier.fillMaxWidth().height(44.dp), talk = null)
}

/** The shift button's choice: Off (a crossed circle), else the button's own badge in the page's names. */
@Composable
internal fun ShiftPicture(b: ThorButton?, look: PadLook, selected: Boolean) {
    val g = LocalGlass.current
    if (b == null) Icon(Icons.Rounded.Block, null, Modifier.size(22.dp), tint = if (selected) g.onAccent else g.textSecondary)
    else BadgePicture(b, look, selected)
}

/** Which game?'s scope (W11): all of the app (its icon) or just one game (a cartridge). */
@Composable
internal fun ScopePicture(appPkg: String, game: Boolean, selected: Boolean) {
    val g = LocalGlass.current
    val tint = if (selected) g.onAccent else g.textPrimary
    Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (game) Icon(Icons.Rounded.SdCard, null, Modifier.size(28.dp), tint = tint)
        else {
            val icon = rememberAppIcon(appPkg)
            if (icon != null) Image(icon, null, Modifier.size(28.dp).clip(CircleShape))
            else Icon(Icons.Rounded.Apps, null, Modifier.size(28.dp), tint = tint)
        }
    }
}

/** An app's icon, loaded off the main thread (null until it is, or when the app has none). */
@Composable
private fun rememberAppIcon(pkg: String): ImageBitmap? {
    val ctx = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) { runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(72, 72).asImageBitmap()
        }.getOrNull() }
    }
    return icon
}

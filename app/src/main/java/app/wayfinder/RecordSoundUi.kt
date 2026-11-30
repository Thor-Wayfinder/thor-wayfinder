package app.wayfinder

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import app.wayfinder.ui.helpKey
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.wayfinder.ui.Caption
import app.wayfinder.ui.GlassSegmentedControl

/**
 * 1.5-beta3 step K, part 3 (F20, GitHub D#119): the Screenshots card's "Sound" choice, under "Screen recordings". Off (the
 * default) = today's recording; Game sound asks Android's audio permission the first time (refused: it stays Off, said so),
 * then each recording asks Android's own question. Its lines: what Game sound records, that apps can refuse (silent), and
 * that the microphone is never recorded.
 */
@Composable
internal fun RecordSoundChoice(myDisplayId: Int) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) AppSettings.chooseRecordSound(RecordSound.GAME)
        else Overlays.pill(RecordWords.MIC_REFUSED, CueOrigin.Window(myDisplayId))
    }
    // 1.5-beta3 step H0: an INSET of Screenshots (the help button opens its sheet at Sound)
    GlassSegmentedControl(RecordSound.values().map { it.label }, AppSettings.recordSound.ordinal, Modifier.fillMaxWidth().helpKey("screens:record_sound"),
        label = RecordWords.SOUND_LABEL, hints = HelpFlags.optionHints(listOf(RecordWords.HINT_OFF, RecordWords.HINT_GAME))) { i ->
        val s = RecordSound.values()[i]
        if (s == RecordSound.GAME && ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            ask.launch(android.Manifest.permission.RECORD_AUDIO)
        else AppSettings.chooseRecordSound(s)
    }
    if (AppSettings.recordSound == RecordSound.GAME) {
        Caption(RecordWords.LINE_GAME)
        Caption(RecordWords.LINE_MIC)
    } else if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        // review (privacy 3): back to Off, the permission stays until the user removes it (Android's revokeSelfPermissionOnKill
        // waits for the app's process to end, which the accessibility service keeps running, then kills it): said where
        Caption(RecordWords.LINE_MIC_LEFT)
    }
}

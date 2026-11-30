package app.wayfinder

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 1.5-beta3 step K, part 3 (F20, GitHub D#119): the screen recording with the game's sound. [ScreenRecorder] comes here when
 * Screens › Screenshots › Sound is Game sound; Off never reaches this object (today's root recording, unchanged).
 *
 * The steps ([RecordMachine], RecordRules.kt): a press asks Android ([RecordConsentActivity], every recording: nothing is
 * kept for the next one, and there is no way to skip the question); yes starts [RecordService] (foreground, its
 * notification with Stop) with that answer, which goes nowhere else; the stops come back here and go to the service, which
 * saves the file and says so. Main thread only (the service's handler, the Hub, the activity).
 */
object SoundRecorder {
    private const val TAG = "SoundRecorder"
    /** How long a stop waits for a service that isn't up yet. */
    private const val SERVICE_WAIT_MS = 1_000L
    private val machine = RecordMachine()
    private val main = Handler(Looper.getMainLooper())

    /** Compose state: the quick panel's tile and the Hub read it. */
    var state by mutableStateOf(RecordMachine.State.IDLE)
        private set
    /** Asking, recording or saving: the tile says "Recording", a press stops (or gives up the question). */
    val active: Boolean get() = state.let { it == RecordMachine.State.ASKING || it == RecordMachine.State.RECORDING || it == RecordMachine.State.STOPPING }

    @Volatile private var appCtx: Context? = null
    /** The folder chosen when the recording started (a change meanwhile doesn't move it), and the app on the top screen then. */
    private var folder = RecordFolder.MOVIES
    private var recorded: String? = null
    private var goneCheck: Runnable? = null

    /** The service's context (onServiceConnected): recording needs Wayfinder running. */
    fun attach(ctx: Context) { appCtx = ctx.applicationContext }

    /** Game sound chosen. */
    fun wanted(): Boolean = AppSettings.recordSound == RecordSound.GAME

    /** Android lets Wayfinder record other apps' sound (RECORD_AUDIO, the "microphone" permission; the microphone itself is
     *  never recorded: [RecordEncoder] reads only the playback capture). */
    fun micOk(c: Context): Boolean = c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Free bytes on the shared storage (-1 unknown). */
    fun freeBytes(): Long = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(-1L)

    private fun now() = SystemClock.uptimeMillis()

    /** The tile or the combo (Game sound chosen). */
    fun press() {
        val c = appCtx ?: return
        run(machine.press(micOk(c), freeBytes(), now(), notifSeen(c)))
    }

    /** Review (privacy 2): Wayfinder's notifications allowed and the recording's channel not blocked ([RecordRules.notificationSeen]). */
    fun notifSeen(c: Context): Boolean = runCatching {
        val nm = c.getSystemService(android.app.NotificationManager::class.java)
        RecordRules.notificationSeen(nm.areNotificationsEnabled(), nm.getNotificationChannel(RecordService.CHANNEL_ID)?.importance)
    }.getOrDefault(false)

    /** Any stop (the tile, the combo, the notification, the screen off, the app gone, Android, storage, an error). */
    fun stop(why: RecordStop, s: Int = machine.session) = run(machine.stop(s, why, now()))

    /** The screens went off: what was recorded is saved (a capture of a dark screen is no use); a question up is given up. */
    fun screenOff() { if (active) stop(RecordStop.SCREEN_OFF) }

    /**
     * The apps on the screens changed. The app on the top screen when the recording started on neither screen for
     * [RecordRules.APP_GONE_MS]: it stops. Moved to the other screen, under Recents, or Home and back quickly: it goes on.
     */
    fun appsChanged(onScreens: Collection<String>) {
        if (state != RecordMachine.State.RECORDING || !RecordRules.appGone(recorded, onScreens)) return
        if (goneCheck != null) return
        val s = machine.session
        val r = Runnable {
            goneCheck = null
            if (machine.session == s && RecordRules.appGone(recorded, ForegroundAppService.displayApps.values.toList())) stop(RecordStop.APP_GONE, s)
        }
        goneCheck = r
        main.postDelayed(r, RecordRules.APP_GONE_MS)
    }

    /** Android's question answered (from [RecordConsentActivity], for [s]). Yes: the service starts with the answer, which is
     *  handed straight to it and kept nowhere here. */
    fun answer(activity: Activity, s: Int, code: Int, data: Intent?) {
        val effects = machine.answer(s, code == Activity.RESULT_OK && data != null, now())
        val go = effects.filterIsInstance<RecordMachine.Effect.StartCapture>().firstOrNull()
        if (go != null) {
            folder = AppSettings.recordFolder
            val started = runCatching {
                activity.startForegroundService(Intent(activity, RecordService::class.java).setAction(RecordService.ACTION_START)
                    .putExtra(RecordService.EXTRA_CODE, code).putExtra(RecordService.EXTRA_DATA, data)
                    .putExtra(RecordService.EXTRA_SESSION, go.session).putExtra(RecordService.EXTRA_FOLDER, folder.name))
            }.onFailure { Log.w(TAG, "the recording service didn't start", it) }.isSuccess
            run(effects)
            if (!started) startFailed(go.session)
            return
        }
        run(effects)
    }

    /** The service runs and the encoder writes ([s]). */
    fun captureStarted(s: Int) {
        if (s != machine.session || machine.state != RecordMachine.State.RECORDING) return
        Overlays.pill(if (ScreenRecorder.startedByCombo) RecordWords.STARTED_SOUND_COMBO else RecordWords.STARTED, Overlays.panelOrigin())   // b3za (SCR-201)
    }

    /** The service for [s] came up: still wanted (not stopped or given up meanwhile)? */
    fun expects(s: Int): Boolean = s == machine.session && machine.state == RecordMachine.State.RECORDING

    fun startFailed(s: Int) = run(machine.startFailed(s, now()))
    fun saved(s: Int, why: RecordStop, heard: Boolean) = run(machine.saved(s, why, heard, folder.label, now()))
    fun saveFailed(s: Int, why: RecordStop) = run(machine.saveFailed(s, why, now()))

    private fun run(effects: List<RecordMachine.Effect>) {
        for (e in effects) when (e) {
            is RecordMachine.Effect.Ask -> ask(e.session)
            is RecordMachine.Effect.StartCapture -> {}        // [answer] starts the service with Android's answer
            is RecordMachine.Effect.StopCapture -> {
                // the service not up yet (a stop right after the yes): once more a moment later, then nothing was recorded
                val svc = RecordService.current
                if (svc != null) svc.finish(e.session, e.why)
                else main.postDelayed({ RecordService.current?.finish(e.session, e.why) ?: saveFailed(e.session, e.why) }, SERVICE_WAIT_MS)
            }
            is RecordMachine.Effect.StartRoot -> ScreenRecorder.startRoot(e.pill)
            is RecordMachine.Effect.Pill -> Overlays.pill(e.text, CueOrigin.System)
        }
        state = machine.state
        if (state != RecordMachine.State.RECORDING) goneCheck?.let { main.removeCallbacks(it); goneCheck = null }
    }

    /** Android's question, on the top screen (the one recorded). */
    private fun ask(s: Int) {
        val c = appCtx ?: return
        recorded = ForegroundAppService.displayApps[0]
        val opts = ActivityOptions.makeBasic().apply { launchDisplayId = 0 }
        runCatching {
            c.startActivity(Intent(c, RecordConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(RecordService.EXTRA_SESSION, s), opts.toBundle())
        }.onFailure { Log.w(TAG, "Android's question didn't open", it); main.post { run(machine.stop(s, RecordStop.ERROR, now())) } }
    }
}

/**
 * Android's own question before a recording with sound ("Start recording or casting with Wayfinder?"), every time: an empty,
 * see-through activity on the top screen that asks and hands the answer to [SoundRecorder]. Never a cached answer (one
 * capture per recording, as Android 14 requires of apps that target it), never skipped.
 */
class RecordConsentActivity : Activity() {
    private var session = 0
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = intent.getIntExtra(RecordService.EXTRA_SESSION, 0)
        if (savedInstanceState != null) return                       // the question is still up (Android brought us back)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        runCatching { startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST) }.onFailure {
            answered = true
            SoundRecorder.answer(this, session, RESULT_CANCELED, null)
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST || answered) return
        answered = true
        SoundRecorder.answer(this, session, resultCode, data)
        finish()
    }

    override fun onDestroy() {
        // gone with no answer (Back, the task closed): a no
        if (!answered && isFinishing) { answered = true; SoundRecorder.answer(this, session, RESULT_CANCELED, null) }
        super.onDestroy()
    }

    private companion object { const val REQUEST = 1 }
}

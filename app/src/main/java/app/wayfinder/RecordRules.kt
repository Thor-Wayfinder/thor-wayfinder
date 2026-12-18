package app.wayfinder

/**
 * 1.5-beta3 step K, part 3 (F20, GitHub D#119 / #88): screen recording with the game's sound, the rules. Pure Kotlin, no
 * Android types: RecordSoundTest loads it. [SoundRecorder] (the Android side) drives [RecordMachine] and does what its
 * effects say; [RecordService] holds the recording; [RecordEncoder] uses [TimeLine], [AudioClock], [MuxGate] and
 * [SilenceMeter].
 *
 * What it is:
 *  - Screens › Screenshots › "Sound": Off (the default: today's root `screenrecord`, top screen, 3 minutes, no sound, exactly
 *    as before) or Game sound (Android's screen capture of the top screen + the sound apps let others record, made into one
 *    MP4 in the app; no time limit).
 *  - Android's own question every time (one capture per recording, never kept for later). There is NO way to skip it: no
 *    app op, no root switch.
 *  - The microphone is never recorded: RECORD_AUDIO is only the permission Android asks for the sound of other apps.
 *  - Stops: the tile, the combo, the notification's Stop, the screen going off, the recorded app gone from both screens,
 *    Android ending the capture (its status bar), storage almost full. Every stop saves what was recorded.
 *  - Apps that refuse to be recorded give silence (as with Android's own recorder): the line says so, and a recording with no
 *    sound at all says so when it is saved.
 */
enum class RecordSound(val label: String) {
    OFF("Off"), GAME("Game sound");
    companion object {
        /** The stored value (pref `record_sound`, in thor_settings: a backup carries it): unknown or missing = Off. */
        fun of(stored: String?): RecordSound = values().firstOrNull { it.name == stored } ?: OFF
    }
}

/** Why a recording with sound stopped (each one's words: [RecordWords.saved]). */
enum class RecordStop { BUTTON, SCREEN_OFF, APP_GONE, ANDROID_ENDED, STORAGE_FULL, ERROR }

object RecordRules {
    /** The pref of the Sound choice (thor_settings). */
    const val PREF_SOUND = "record_sound"
    /** Free space a recording with sound needs to start, and the floor that stops it (both on the shared storage). */
    const val START_MIN_BYTES = 300L * 1024 * 1024
    const val STOP_BELOW_BYTES = 150L * 1024 * 1024
    /** How often the free space is read while recording. */
    const val SPACE_CHECK_MS = 5_000L
    /** The recorded app off both screens for this long: the recording stops (a quick Home and back, Recents, a swap don't). */
    const val APP_GONE_MS = 4_000L
    /** A stop that never came back (the service gone in between): after this, a press starts afresh. */
    const val STOP_STUCK_MS = 15_000L

    const val FPS = 60
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 2
    const val AUDIO_BITRATE = 192_000
    /** Video bit rate: about 16 Mbit/s for the Thor's 1920 × 1080 at 60 frames a second, 4 to 20 Mbit/s. */
    fun videoBitrate(w: Int, h: Int, fps: Int = FPS): Int =
        (w.toLong() * h * fps / 8).coerceIn(4_000_000L, 20_000_000L).toInt()

    /** The encoder's size: the screen's, even (H.264 needs it); a screen not known yet (0) gives 1920 × 1080. */
    fun videoSize(w: Int, h: Int): Pair<Int, Int> =
        if (w <= 0 || h <= 0) 1920 to 1080 else (w and 1.inv()).coerceAtLeast(2) to (h and 1.inv()).coerceAtLeast(2)

    /** The file's name, as the root recording names it ("Wayfinder_20261125_143000.mp4"). */
    fun fileName(stamp: String): String = "Wayfinder_$stamp.mp4"

    /** The folder for MediaStore (RELATIVE_PATH): the one chosen on the Screenshots card, ending with "/". */
    fun relativePath(f: RecordFolder): String = f.rel + "/"

    fun canStart(freeBytes: Long): Boolean = freeBytes < 0 || freeBytes >= START_MIN_BYTES
    /** [freeBytes] < 0 = unknown (never stops for that). */
    fun spaceLow(freeBytes: Long): Boolean = freeBytes in 0 until STOP_BELOW_BYTES

    /** Review (privacy 2): a recording with sound needs its notification seen (its Stop, and Android's own sign that the
     *  screen is captured): Wayfinder's notifications allowed and the "Screen recording" channel not blocked ([channel] null
     *  = not made yet, made at the start with a low importance). Android's IMPORTANCE_NONE = 0. */
    fun notificationSeen(enabled: Boolean, channel: Int?): Boolean = enabled && channel != 0

    /** The app recorded (on the top screen at the start) is on neither screen now. No app at the start: never. */
    fun appGone(recorded: String?, onScreens: Collection<String>): Boolean = recorded != null && recorded !in onScreens

    /** The usages Android's own recorder captures (SystemUI's ScreenInternalAudioRecorder, Android 13): media, game,
     *  unknown. Voice chat, calls, notifications, alarms and system sounds are never in the file. Android's own constants:
     *  AudioAttributes.USAGE_MEDIA = 1, USAGE_GAME = 14, USAGE_UNKNOWN = 0 (RecordSoundTest checks them). */
    val USAGES = intArrayOf(1, 14, 0)
}

/**
 * The recorder with sound, step by step: IDLE, ASKING (Android's question up), RECORDING, STOPPING, then SAVED or FAILED
 * (both idle again for the next press). Each event returns what to do ([Effect]); a stale one (an earlier recording's, or
 * one that doesn't fit the state) does nothing. [session] numbers the recordings: the service and the question's answer
 * carry it.
 */
class RecordMachine {
    enum class State { IDLE, ASKING, RECORDING, STOPPING, SAVED, FAILED }

    sealed class Effect {
        /** Ask Android (createScreenCaptureIntent), for [session]. */
        data class Ask(val session: Int) : Effect()
        /** Start the capture with the answer just given (the service, the encoder). */
        data class StartCapture(val session: Int) : Effect()
        /** Stop the capture and save it. */
        data class StopCapture(val session: Int, val why: RecordStop) : Effect()
        /** Today's root recording (no sound), with [pill] in place of its usual one. */
        data class StartRoot(val pill: String) : Effect()
        data class Pill(val text: String) : Effect()
    }

    var state = State.IDLE
        private set
    var session = 0
        private set
    private var since = 0L

    val active: Boolean get() = state == State.ASKING || state == State.RECORDING || state == State.STOPPING

    private fun go(s: State, now: Long) { state = s; since = now }

    /**
     * The tile, the combo (Game sound chosen). [micOk]: Android lets Wayfinder record other apps' sound (RECORD_AUDIO);
     * [freeBytes]: free space now (< 0 unknown). While recording it stops; while asking it gives up the question (its late
     * answer starts nothing); while stopping it waits (one save), unless that stop never came back ([RecordRules.STOP_STUCK_MS]).
     */
    fun press(micOk: Boolean, freeBytes: Long, now: Long, notifSeen: Boolean = true): List<Effect> = when (state) {
        State.RECORDING -> stop(session, RecordStop.BUTTON, now)
        State.ASKING -> { go(State.IDLE, now); emptyList() }
        State.STOPPING -> if (now - since >= RecordRules.STOP_STUCK_MS) begin(micOk, freeBytes, now, notifSeen) else emptyList()
        else -> begin(micOk, freeBytes, now, notifSeen)
    }

    private fun begin(micOk: Boolean, freeBytes: Long, now: Long, notifSeen: Boolean): List<Effect> {
        if (!RecordRules.canStart(freeBytes)) { go(State.FAILED, now); return listOf(Effect.Pill(RecordWords.NO_SPACE)) }
        // the permission went (Android's settings): today's recording, said so
        if (!micOk) { go(State.IDLE, now); return listOf(Effect.StartRoot(RecordWords.NO_MIC)) }
        // review (privacy 2): no recording with sound the user can't see (its notification blocked): today's one, said so
        if (!notifSeen) { go(State.IDLE, now); return listOf(Effect.StartRoot(RecordWords.NO_NOTIF)) }
        session++
        go(State.ASKING, now)
        return listOf(Effect.Ask(session))
    }

    /** Android's question answered for [s]: yes starts the capture; no (or the question gone) records nothing. */
    fun answer(s: Int, granted: Boolean, now: Long): List<Effect> {
        if (s != session || state != State.ASKING) return emptyList()
        if (!granted) { go(State.IDLE, now); return listOf(Effect.Pill(RecordWords.REFUSED)) }
        go(State.RECORDING, now)
        return listOf(Effect.StartCapture(s))
    }

    /** The capture couldn't start (the encoder, the file): the user said yes to a recording, so today's one, without sound. */
    fun startFailed(s: Int, now: Long): List<Effect> {
        if (s != session || state != State.RECORDING) return emptyList()
        go(State.FAILED, now)
        return listOf(Effect.StartRoot(RecordWords.START_FAILED))
    }

    /** A stop from anywhere (the tile, the combo, the notification, the screen off, the app gone, Android, storage). Asking
     *  and the screen going off: the question is given up. */
    fun stop(s: Int, why: RecordStop, now: Long): List<Effect> {
        if (s != session) return emptyList()
        return when (state) {
            State.RECORDING -> { go(State.STOPPING, now); listOf(Effect.StopCapture(s, why)) }
            State.ASKING -> { go(State.IDLE, now); emptyList() }
            else -> emptyList()
        }
    }

    /** The file of [s] is saved ([heard]: some sound was in it), in [folder] (its label). */
    fun saved(s: Int, why: RecordStop, heard: Boolean, folder: String, now: Long): List<Effect> {
        if (s != session || (state != State.STOPPING && state != State.RECORDING)) return emptyList()
        go(State.SAVED, now)
        return listOf(Effect.Pill(RecordWords.saved(why, folder, heard)))
    }

    /** The file of [s] couldn't be saved (nothing was recorded, or the storage failed). */
    fun saveFailed(s: Int, why: RecordStop, now: Long): List<Effect> {
        if (s != session || (state != State.STOPPING && state != State.RECORDING)) return emptyList()
        go(State.FAILED, now)
        return listOf(Effect.Pill(if (why == RecordStop.STORAGE_FULL) RecordWords.FULL_NOT_SAVED else RecordWords.NOT_SAVED))
    }
}

/** The recorder's words (pills, the notification, the Screenshots card). No em dash; 20 words at most a line. */
object RecordWords {
    const val SOUND_LABEL = "Sound"
    const val HINT_OFF = "today's recording: top screen, up to 3 minutes, no sound"
    const val HINT_GAME = "the top screen with the game's sound, no time limit. Android asks each time"
    /** Under the choice while Game sound is on. */
    const val LINE_GAME = "Android asks before each recording. Apps can refuse to be recorded: their sound stays silent, as with Android's own recorder."
    const val LINE_MIC = "Android calls this the microphone permission. Wayfinder never records the microphone, only the sound apps play."
    /** Under the choice while Off with the permission still allowed (review, privacy 3). */
    const val LINE_MIC_LEFT = "The audio permission is still allowed. Android's Settings, under Apps, Wayfinder, Permissions, can remove it."
    const val ASK_MIC = "Allow the audio permission to record the game's sound"
    const val MIC_REFUSED = "Sound stays off: the audio permission wasn't allowed"
    const val STARTED = "● Recording the top screen with sound: stop it from the quick panel or the notification"
    /** b3za (SCR-201): started by a combo: the same combo stops it (the quick panel and the notification too). */
    const val STARTED_COMBO = "● Recording the top screen with no sound: the same combo stops it"
    const val STARTED_SOUND_COMBO = "● Recording the top screen with sound: the same combo stops it"
    const val NO_MIC = "● Recording without sound: the audio permission is off. Stop it from the quick panel"
    const val NO_NOTIF = "● Recording without sound: Wayfinder's notifications are off. Stop it from the quick panel"
    const val START_FAILED = "● Recording without sound: the sound recorder couldn't start. Stop it from the quick panel"
    const val REFUSED = "Not recording: Android's question wasn't allowed"
    const val NO_SPACE = "Not recording: less than 300 MB free"
    const val NOT_SAVED = "The recording couldn't be saved"
    const val FULL_NOT_SAVED = "The recording couldn't be saved: the storage is full"
    const val SILENT = "No sound was recorded: the app may refuse to be recorded."
    const val NOTIF_TITLE = "Recording the top screen"
    const val NOTIF_TEXT = "With the game's sound. Stop saves it."
    const val NOTIF_STOP = "Stop"
    const val CHANNEL = "Screen recording"

    fun saved(why: RecordStop, folder: String, heard: Boolean): String {
        val head = when (why) {
            RecordStop.BUTTON, RecordStop.ERROR -> ""
            RecordStop.SCREEN_OFF -> "Recording stopped as the screen went off. "
            RecordStop.APP_GONE -> "Recording stopped: the app closed. "
            RecordStop.ANDROID_ENDED -> "Recording stopped from Android's status bar. "
            RecordStop.STORAGE_FULL -> "Recording stopped: storage almost full. "
        }
        return head + "Saved to $folder" + (if (heard) "" else ". $SILENT")
    }
}

/**
 * One clock for both tracks: times in microseconds of the same monotonic clock (the screen's frames and the
 * sound both read System.nanoTime's), made to start at the first video frame. Audio from before that frame is dropped (the
 * file starts with a picture); each track's times only go up.
 */
class TimeLine {
    private var base = -1L
    private var lastVideo = -1L
    private var lastAudio = -1L
    val started: Boolean get() = base >= 0

    /** A video frame at [us]: its time in the file. */
    fun video(us: Long): Long {
        if (base < 0) base = us
        val t = (us - base).coerceAtLeast(0)
        val out = if (t <= lastVideo) lastVideo + 1 else t
        lastVideo = out
        return out
    }

    /** An audio buffer at [us]: its time in the file, or null (before the first frame: dropped). */
    fun audio(us: Long): Long? {
        if (base < 0 || us < base) return null
        val t = us - base
        val out = if (t <= lastAudio) lastAudio + 1 else t
        lastAudio = out
        return out
    }
}

/** The sound's times: the first read's time minus what it held, then counted by samples (no drift from read jitter). */
class AudioClock(private val rate: Int) {
    private var startUs = -1L
    private var frames = 0L

    /** [n] frames (a frame = one sample per channel) just read at [nowUs]: the time of the first of them. */
    fun next(n: Int, nowUs: Long): Long {
        if (startUs < 0) startUs = nowUs - n * 1_000_000L / rate
        val t = startUs + frames * 1_000_000L / rate
        frames += n
        return t
    }
}

/** True once any sample went over [threshold] (16-bit): a file with nothing over it is said "no sound was recorded". */
class SilenceMeter(private val threshold: Int = 64) {
    var heard = false
        private set
    fun feed(samples: ShortArray, n: Int) {
        if (heard) return
        for (i in 0 until n.coerceAtMost(samples.size)) {
            val v = samples[i].toInt()
            if (v > threshold || v < -threshold) { heard = true; return }
        }
    }
}

/**
 * Android's muxer takes samples only once every track is added and it is started; the sound's encoder is often ready before
 * the first video frame. Samples that come before are kept (at most [maxPending]; then the oldest go) and given back in order
 * once the last track is in.
 */
class MuxGate<T>(private val expected: Int, private val maxPending: Int = 512) {
    private var tracks = 0
    private val pending = ArrayDeque<Pair<Int, T>>()
    var dropped = 0
        private set
    val open: Boolean get() = tracks >= expected

    /** A track was added; true when this one opens the gate (start the muxer, then write [drain]). */
    fun added(): Boolean { tracks++; return tracks == expected }

    /** A sample for [track]: what to write now (nothing while closed). */
    fun offer(track: Int, s: T): List<Pair<Int, T>> {
        if (open) return listOf(track to s)
        pending.addLast(track to s)
        while (pending.size > maxPending) { pending.removeFirst(); dropped++ }
        return emptyList()
    }

    /** The samples kept while closed, in order (once). */
    fun drain(): List<Pair<Int, T>> = pending.toList().also { pending.clear() }
}

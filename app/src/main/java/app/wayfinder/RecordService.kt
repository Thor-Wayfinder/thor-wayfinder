package app.wayfinder

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 1.5-beta3 step K, part 3 (F20): the recording with sound, while it runs. A foreground service of type mediaProjection
 * (Android requires one for a screen capture), its notification with Stop. It takes Android's answer from
 * [RecordConsentActivity] (through [SoundRecorder.answer]) once, makes one capture of the top screen and one file, and ends.
 *
 * The file: MediaStore (Movies / Wayfinder or Pictures / Screenshots, the Screenshots card's choice), hidden from the gallery
 * while it is written (IS_PENDING) and shown once saved; nothing written = the entry is removed. Nothing leaves the Thor.
 */
class RecordService : Service() {
    companion object {
        const val ACTION_START = "app.wayfinder.record.START"
        const val ACTION_STOP = "app.wayfinder.record.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_SESSION = "session"
        const val EXTRA_FOLDER = "folder"
        const val CHANNEL_ID = "wayfinder_record"
        const val NOTIF_ID = 7301
        private const val TAG = "RecordService"

        /** The service while it records (the stops reach it here). */
        @Volatile var current: RecordService? = null
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    private var session = 0
    private var projection: MediaProjection? = null
    private var encoder: RecordEncoder? = null
    private var uri: Uri? = null
    private var pfd: ParcelFileDescriptor? = null
    private var finishing = false
    /** Review (privacy 2): the screens going off stop the recording here too, not only through the accessibility service
     *  (it can be turned off or end mid-recording; this service and its notification stay). */
    private var screenOff: android.content.BroadcastReceiver? = null

    private val endedByAndroid = object : MediaProjection.Callback() {
        override fun onStop() { main.post { SoundRecorder.stop(RecordStop.ANDROID_ENDED, session) } }
    }

    /** Storage almost full: stop and save what is there. */
    private val spaceTick = object : Runnable {
        override fun run() {
            if (RecordRules.spaceLow(SoundRecorder.freeBytes())) SoundRecorder.stop(RecordStop.STORAGE_FULL, session)
            else main.postDelayed(this, RecordRules.SPACE_CHECK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (current == null) begin(intent) else Log.w(TAG, "already recording")
            // the notification's Stop
            ACTION_STOP -> if (current === this) SoundRecorder.stop(RecordStop.BUTTON, session) else stopSelf()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(intent: Intent) {
        session = intent.getIntExtra(EXTRA_SESSION, 0)
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        @Suppress("DEPRECATION") val data: Intent? = intent.getParcelableExtra(EXTRA_DATA)
        val folder = runCatching { RecordFolder.valueOf(intent.getStringExtra(EXTRA_FOLDER) ?: "") }.getOrDefault(RecordFolder.MOVIES)
        // Android wants the foreground first (a service started with startForegroundService that stops before it is an error)
        if (runCatching { startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) }
                .onFailure { Log.w(TAG, "no foreground", it) }.isFailure) { SoundRecorder.startFailed(session); end(); return }
        // stopped (or given up) before this service came up: no capture is made from that answer
        if (!SoundRecorder.expects(session)) { end(); return }
        val ok = runCatching {
            current = this
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val p = mpm.getMediaProjection(code, data ?: error("no answer")) ?: error("no capture")
            projection = p
            p.registerCallback(endedByAndroid, main)
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, RecordRules.fileName(stamp))
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, RecordRules.relativePath(folder))
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val u = contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: error("no file")
            uri = u
            val fd = contentResolver.openFileDescriptor(u, "rw") ?: error("no file")
            pfd = fd
            // the top screen (display 0: the capture mirrors it on Android 13); its size from ScreenSize, as every size read
            val real = ScreenSize.real(this, 0)
            val (w, h) = RecordRules.videoSize(real?.x ?: 0, real?.y ?: 0)
            val e = RecordEncoder(p, fd.fileDescriptor, w, h, resources.configuration.densityDpi, SoundRecorder.micOk(this)) { t ->
                Log.w(TAG, "the recording stopped on an error", t)
                main.post { SoundRecorder.stop(RecordStop.ERROR, session) }
            }
            encoder = e
            e.start()
        }.onFailure { Log.w(TAG, "the recording didn't start", it) }.isSuccess
        if (!ok) {
            // review (correctness 4): encoders started before the failure (the video codec, the sound reader, the muxer)
            // are let go now, not left to the garbage collector while the root fallback starts its own
            runCatching { encoder?.stop() }; encoder = null
            release(saved = false)
            SoundRecorder.startFailed(session)
            end()
            return
        }
        SoundRecorder.captureStarted(session)
        main.postDelayed(spaceTick, RecordRules.SPACE_CHECK_MS)
        val s = session
        screenOff = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: Intent?) { SoundRecorder.stop(RecordStop.SCREEN_OFF, s) }
        }.also { r -> runCatching { registerReceiver(r, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)) } }
    }

    /** Stop [s] and save it (off the main thread: the encoders drain), then say so and end. One finish per recording. */
    fun finish(s: Int, why: RecordStop) {
        if (s != session || finishing) return
        finishing = true
        main.removeCallbacks(spaceTick)
        Thread {
            val r = runCatching { encoder?.stop() }.getOrNull()
            val wrote = r?.wrote == true
            val kept = release(saved = wrote)
            main.post {
                if (kept) SoundRecorder.saved(s, why, r?.heard == true) else SoundRecorder.saveFailed(s, why)
                end()
            }
        }.apply { isDaemon = true }.start()
    }

    /** The capture and the file let go; [saved]: the file is shown (else removed). True when the file was kept. */
    private fun release(saved: Boolean): Boolean {
        projection?.let { p -> runCatching { p.unregisterCallback(endedByAndroid) }; runCatching { p.stop() } }
        projection = null
        runCatching { pfd?.close() }; pfd = null
        val u = uri ?: return false
        uri = null
        return if (saved) runCatching {
            contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        }.isSuccess
        else { runCatching { contentResolver.delete(u, null, null) }; false }
    }

    private fun end() {
        screenOff?.let { r -> runCatching { unregisterReceiver(r) } }; screenOff = null
        if (current === this) current = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        // Android ended the service mid-recording: save what is there
        if (current === this && !finishing) {
            finishing = true
            main.removeCallbacks(spaceTick)
            val s = session
            val r = runCatching { encoder?.stop() }.getOrNull()
            val kept = release(saved = r?.wrote == true)
            if (kept) SoundRecorder.saved(s, RecordStop.ERROR, r?.heard == true) else SoundRecorder.saveFailed(s, RecordStop.ERROR)
            current = null
        }
        screenOff?.let { r -> runCatching { unregisterReceiver(r) } }; screenOff = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, RecordWords.CHANNEL, NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, RecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(L10n.t(RecordWords.NOTIF_TITLE))                   // 1.5-beta3 step K (F28): the app's language
            .setContentText(L10n.t(RecordWords.NOTIF_TEXT))
            .setOngoing(true)
            .setUsesChronometer(true).setWhen(System.currentTimeMillis()).setShowWhen(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, L10n.t(RecordWords.NOTIF_STOP), stop).build())
            .build()
    }
}

/**
 * The capture made into one MP4: the top screen through a virtual display into H.264 (MediaCodec), the sound apps let
 * others record (AudioPlaybackCaptureConfiguration: media, game, unknown, as Android's own recorder) into AAC, one clock for
 * both ([TimeLine], [AudioClock]), the muxer started once both tracks are in ([MuxGate]). [withSound] false: the picture
 * only. Never the microphone: the only AudioRecord here is built from the capture's configuration.
 */
class RecordEncoder(
    private val projection: MediaProjection, fd: FileDescriptor,
    private val w: Int, private val h: Int, private val dpi: Int,
    private val withSound: Boolean,
    private val onError: (Throwable) -> Unit,
) {
    class Result(val wrote: Boolean, val heard: Boolean)
    private class Sample(val data: ByteBuffer, val us: Long, val flags: Int)

    private val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val gate = MuxGate<Sample>(if (withSound) 2 else 1)
    private val time = TimeLine()
    private val meter = SilenceMeter()
    private val lock = Any()
    private val track = intArrayOf(-1, -1)             // the muxer's track of the video (0), of the sound (1)
    private var muxing = false
    private var wroteVideo = false
    @Volatile private var running = false

    private var video: MediaCodec? = null
    private var surface: Surface? = null
    private var display: VirtualDisplay? = null
    private var audio: MediaCodec? = null
    private var record: AudioRecord? = null
    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    @SuppressLint("MissingPermission")    // SoundRecorder.micOk said yes before withSound
    fun start() {
        val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, RecordRules.videoBitrate(w, h))
            setInteger(MediaFormat.KEY_FRAME_RATE, RecordRules.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)   // a still screen keeps its frames coming
        }
        val v = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        video = v
        v.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val s = v.createInputSurface()
        surface = s
        v.start()
        display = projection.createVirtualDisplay("Wayfinder recording", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, null)
        if (withSound) {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection).apply { RecordRules.USAGES.forEach { addMatchingUsage(it) } }.build()
            val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RecordRules.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val min = AudioRecord.getMinBufferSize(RecordRules.SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(maxOf(min * 2, PCM_SHORTS * 4))
                .setAudioPlaybackCaptureConfig(cfg).build()
            record = r
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RecordRules.SAMPLE_RATE, RecordRules.CHANNELS).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, RecordRules.AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PCM_SHORTS * 2)
            }
            val a = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            audio = a
            a.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            a.start()
            r.startRecording()
        }
        running = true
        videoThread = Thread({ guard { drainVideo(v) } }, "wf-rec-video").apply { start() }
        if (withSound) audioThread = Thread({ guard { soundLoop(record!!, audio!!) } }, "wf-rec-sound").apply { start() }
    }

    /** Stop both tracks, finish the file. [Result.wrote]: a playable file (at least one picture). */
    fun stop(): Result {
        running = false
        runCatching { video?.signalEndOfInputStream() }
        runCatching { audioThread?.join(JOIN_MS) }
        runCatching { videoThread?.join(JOIN_MS) }
        runCatching { display?.release() }
        runCatching { record?.stop() }; runCatching { record?.release() }
        runCatching { audio?.stop() }; runCatching { audio?.release() }
        runCatching { video?.stop() }; runCatching { video?.release() }
        runCatching { surface?.release() }
        val ok = synchronized(lock) { muxing && wroteVideo && runCatching { muxer.stop() }.isSuccess }
        runCatching { muxer.release() }
        return Result(ok, meter.heard)
    }

    private inline fun guard(block: () -> Unit) {
        try { block() } catch (t: Throwable) { if (running) { running = false; onError(t) } }
    }

    private fun drainVideo(v: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var deadline = Long.MAX_VALUE
        while (true) {
            if (!running && deadline == Long.MAX_VALUE) deadline = System.currentTimeMillis() + JOIN_MS
            if (System.currentTimeMillis() > deadline) break
            val i = v.dequeueOutputBuffer(info, 10_000)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> addTrack(0, v.outputFormat)
                i >= 0 -> {
                    val buf = v.getOutputBuffer(i)
                    if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) write(0, buf, info)
                    v.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
    }

    private fun soundLoop(r: AudioRecord, a: MediaCodec) {
        val pcm = ShortArray(PCM_SHORTS)
        val clock = AudioClock(RecordRules.SAMPLE_RATE)
        val info = MediaCodec.BufferInfo()
        var last = 0L
        while (running) {
            val n = r.read(pcm, 0, pcm.size)
            if (n < 0) error("sound read $n")
            if (n == 0) continue
            meter.feed(pcm, n)
            last = clock.next(n / RecordRules.CHANNELS, System.nanoTime() / 1000)
            val i = a.dequeueInputBuffer(10_000)
            if (i >= 0) {
                val b = a.getInputBuffer(i) ?: continue
                b.clear(); b.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, 0, n)
                a.queueInputBuffer(i, 0, n * 2, last, 0)
            }
            drainSound(a, info, 0)
        }
        // the end: one empty buffer marked as the last, then what the encoder still holds
        val i = a.dequeueInputBuffer(JOIN_MS * 1000)
        if (i >= 0) a.queueInputBuffer(i, 0, 0, last, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drainSound(a, info, JOIN_MS)
    }

    /** What the sound encoder has; [untilEndMs] > 0: wait for its last buffer (at most that long). */
    private fun drainSound(a: MediaCodec, info: MediaCodec.BufferInfo, untilEndMs: Long) {
        val deadline = System.currentTimeMillis() + untilEndMs
        while (true) {
            val i = a.dequeueOutputBuffer(info, if (untilEndMs > 0) 10_000 else 0)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> addTrack(1, a.outputFormat)
                i >= 0 -> {
                    val buf = a.getOutputBuffer(i)
                    if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) write(1, buf, info)
                    a.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                untilEndMs <= 0 || System.currentTimeMillis() > deadline -> return
            }
        }
    }

    private fun addTrack(kind: Int, f: MediaFormat) = synchronized(lock) {
        if (track[kind] >= 0) return@synchronized
        track[kind] = muxer.addTrack(f)
        if (gate.added()) {
            muxer.start(); muxing = true
            for ((k, s) in gate.drain()) put(k, s)
        }
    }

    private fun write(kind: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) = synchronized(lock) {
        val us = if (kind == 0) time.video(info.presentationTimeUs) else time.audio(info.presentationTimeUs) ?: return@synchronized
        buf.position(info.offset); buf.limit(info.offset + info.size)
        val copy = ByteBuffer.allocate(info.size).apply { put(buf); flip() }
        for ((k, s) in gate.offer(kind, Sample(copy, us, info.flags))) put(k, s)
    }

    private fun put(kind: Int, s: Sample) {
        val i = MediaCodec.BufferInfo().apply { set(0, s.data.remaining(), s.us, s.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) }
        muxer.writeSampleData(track[kind], s.data, i)
        if (kind == 0) wroteVideo = true
    }

    private companion object {
        /** 2048 stereo frames a read (about 43 ms). */
        const val PCM_SHORTS = 4096
        const val JOIN_MS = 3000L
    }
}

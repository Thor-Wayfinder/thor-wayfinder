package app.wayfinder

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadata
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 1.5.1 (album art): runs INSIDE the root input helper ([InputMonitorTool], uid 0). The Media card's cover: the picture the
 * player put in its session's metadata (album art, a video's thumbnail), read through [MediaSessionsRoot] (no notification
 * access to grant), cut to its centred square, made [MediaArtWire.SIDE] px at most, sent to the app as a WEBP on the
 * helper's own socket ([MediaArtWire]'s `I` lines). Nothing is written to the disk; the title is never sent nor logged (a
 * log says an exception's class only).
 *
 * `I <seq> <pkg> <tag>` ([RootInjector.handle]) is read on this reader's own thread (not the command thread: the mouse and
 * the keys run there), the latest request only. The session is the one the card shows ([MediaSeek.pick], as [MediaTool]
 * and MediaNow.recordFor pick it); its title must hash to the tag, else "stale" (the track changed since the card's read).
 * Only the metadata's bitmaps are read, never a picture's URI (that would open another app's files or the network as root).
 */
internal object MediaArtReader {
    private const val TAG = "ThorMediaArt"
    private val latest = AtomicInteger(0)
    @Volatile private var worker: ExecutorService? = null

    private fun worker(): ExecutorService = worker ?: synchronized(this) {
        worker ?: Executors.newSingleThreadExecutor { r -> Thread(r, "wf-media-art").apply { isDaemon = true } }.also { worker = it }
    }

    /** `I <seq> <pkg> <tag>` (the line's words): queued; a later request makes the earlier ones skip. */
    fun request(p: List<String>) {
        val r = MediaArtWire.parseRequest(p) ?: return
        latest.set(r.seq)
        worker().execute {
            if (r.seq != latest.get()) return@execute               // the latest request wins
            val line = try { answer(r) } catch (t: Throwable) {
                Log.w(TAG, "cover: ${t.javaClass.simpleName}"); MediaArtWire.missLine(r.seq, MediaArtWire.ERR)
            }
            FpsSampler.send?.invoke(line + "\n")                    // no link (the grace): dropped, the app asks again
        }
    }

    private fun answer(r: MediaArtWire.Request): String {
        fun miss(reason: String): String {
            if (BuildConfig.DEBUG) Log.d(TAG, "cover: $reason")
            return MediaArtWire.missLine(r.seq, reason)
        }
        val es = MediaSessionsRoot.list()
        if (es.isNullOrEmpty()) return miss(MediaArtWire.NOSESSION)
        try {
            // the card's session: "really plays" by its rule (MediaSeek.plays), picked as MediaTool and the card's record pick it
            val now = SystemClock.elapsedRealtime()
            val sessions = es.map { e ->
                val st = e.state
                val state = st?.state ?: -1
                MediaSeek.Session(e.pkg, state, MediaSeek.plays(state, st?.playbackSpeed, st?.lastPositionUpdateTime, now),
                    MediaSeek.titled(runCatching { e.meta?.description?.title?.toString() }.getOrNull()))
            }
            val i = MediaSeek.pick(sessions, r.pkg) ?: return miss(MediaArtWire.NOSESSION)
            // a session of the card's app whose metadata could not be read: neither the pick nor the title is known. "err",
            // never "stale" (review, finding 3: the device pass must see the read failing, not a track change)
            if (es.any { it.pkg == r.pkg && it.metaFailed }) return miss(MediaArtWire.ERR)
            val meta = es[i].meta
            // the title as the card read it from the dump (its description, as the dump prints it): only its hash is compared
            val desc = runCatching { meta?.description?.toString() }.getOrNull()
            if (MediaArtWire.tag(MediaArtWire.dumpTitle(desc)) != r.tag) return miss(MediaArtWire.STALE)
            if (meta == null) return miss(MediaArtWire.NONE)
            return picture(meta, r, ::miss)
        } finally {
            release(es)
        }
    }

    /** Every bitmap of every session read (review, finding 4): each request unparcels the metadata of all sessions, and its
     *  description alone reads a picture of each; the helper lives for days, a parcelled bitmap holds its memory (ashmem)
     *  until it is recycled. Each request owns its fresh unparcel, so nothing else draws them. */
    private fun release(es: List<MediaSessionsRoot.Entry>) {
        for (e in es) {
            val meta = e.meta ?: continue
            for (k in MediaArtWire.KEYS) runCatching { meta.getBitmap(k)?.recycle() }
        }
    }

    /** The reply line with the picture, or a miss line ([miss]: none usable, a HARDWARE one only, too big). Every bitmap
     *  made here is recycled too. A HARDWARE bitmap is never read back here (review, finding 1): the readback starts a GPU
     *  context and its threads in this long-lived helper, or aborts natively where no catch reaches, killing the controller's
     *  remap mid-game; it is skipped ([MediaArtWire.usable]) and, alone, answered [MediaArtWire.HW]. */
    private fun picture(meta: MediaMetadata, r: MediaArtWire.Request, miss: (String) -> String): String {
        val touched = ArrayList<Bitmap>(4)
        try {
            val bitmaps = MediaArtWire.KEYS.map { k -> runCatching { meta.getBitmap(k) }.getOrNull()?.also { touched += it } }
            val found = bitmaps.map { b ->
                b?.let { MediaArtWire.Found(it.width, it.height, it.isRecycled, it.config == Bitmap.Config.HARDWARE) }
            }
            val k = MediaArtWire.pick(found) ?: return miss(MediaArtWire.missReason(found))
            val src = bitmaps[k]!!
            val sq = MediaArtWire.squareSrc(src.width, src.height)
            val side = MediaArtWire.target(sq[2] - sq[0])
            val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { touched += it }
            Canvas(out).drawBitmap(src, Rect(sq[0], sq[1], sq[2], sq[3]), Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
            val bytes = MediaArtWire.fitting({ q ->
                java.io.ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.WEBP_LOSSY, q, it) }.toByteArray()
            }, { it.size }) ?: return miss(MediaArtWire.BIG)
            return MediaArtWire.replyLine(r.seq, r.tag, java.util.Base64.getEncoder().encodeToString(bytes))
        } finally {
            for (b in touched) runCatching { b.recycle() }
        }
    }
}

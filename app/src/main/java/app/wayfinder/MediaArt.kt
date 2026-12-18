package app.wayfinder

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 1.5.1 (album art): the Media card's cover in the app. The card's read loop asks for the cover of the track it shows
 * ([want]); the root helper reads it from the player's session and sends it back on its socket ([MediaArtReader],
 * [MediaArtWire]); it is decoded here, off the main thread, and held in memory only: ONE picture (about 64 KB), never
 * written anywhere (no file, no preference, nothing in a backup), never logged. [cover] gives it only for the track it was
 * asked for, so a new track shows the app's icon until its own cover comes. No cover (the helper not running, a player
 * that shares none, a refused read): the app's icon, as before. [ON] = false turns it all off (the card is as before).
 */
internal object MediaArt {
    /** The one switch: false = no cover is ever asked for (the Media card shows the app's icon, as before 1.5.1's covers). */
    const val ON = true
    private const val TAG = "WfMediaArt"

    /** A cover and the track it was asked for ([MediaArtWire.key]). */
    class Art(val key: String, val image: ImageBitmap)

    private val art = mutableStateOf<Art?>(null)
    private val ask = MediaArtAsk()
    private val lock = Any()
    @Volatile private var worker: ExecutorService? = null

    private fun worker(): ExecutorService = worker ?: synchronized(lock) {
        worker ?: Executors.newSingleThreadExecutor { r -> Thread(r, "wf-cover").apply { isDaemon = true } }.also { worker = it }
    }

    /** The cover of the track [key] (MediaCard's `track`), or null: none here for that track. Read in composition. */
    fun cover(key: String?): ImageBitmap? = art.value.let { MediaArtWire.keyed(key, it?.key, it?.image) }

    /** The card shows [pkg]'s [title] (as the dump reads it): its cover is asked for when due ([MediaArtAsk]: at once, then at
     *  3 s and 10 s while none came, and once more at the next mark after a cover came new or changed, one request at a
     *  time), and only while the helper is connected (no try spent while it is not). Called by MediaCard's read loop only
     *  (MediaArtSourceTest). */
    fun want(pkg: String, title: String) {
        if (!ON || !Shell.isPkg(pkg)) return
        val key = MediaArtWire.key(pkg, title)
        val tag = MediaArtWire.tag(title)
        val seq = synchronized(lock) {
            ask.next(key, tag, SystemClock.elapsedRealtime(), art.value?.key == key, InputMonitor.connected)
        } ?: return
        MediaArtWire.requestLine(seq, pkg, tag)?.let { InputMonitor.send(it) }
    }

    /** Nothing plays: no cover, nothing asked. */
    fun clear() {
        synchronized(lock) { ask.clear() }
        if (art.value != null) art.value = null
    }

    /** A helper's `I` line (its words), on the socket's reader thread: checked here, decoded on [worker]. */
    fun onLine(p: List<String>) {
        val r = MediaArtWire.parseReply(p) ?: return
        val key = synchronized(lock) { ask.answer(r.seq, r.tag, r.b64?.let(MediaArtWire::sig)) } ?: return
        val b64 = r.b64 ?: run { if (BuildConfig.DEBUG) Log.d(TAG, "no cover: ${r.reason}"); return }
        worker().execute {
            val img = runCatching { decode(b64) }.getOrNull() ?: return@execute
            synchronized(lock) { if (ask.key == key) art.value = Art(key, img) }
        }
    }

    /** The WEBP in [b64], decoded in ARGB_8888 and ready to draw; null when over the caps ([MediaArtWire]) or not a picture. */
    private fun decode(b64: String): ImageBitmap? {
        val bytes = java.util.Base64.getDecoder().decode(b64)
        if (bytes.isEmpty() || bytes.size > MediaArtWire.MAX_DECODE_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (!MediaArtWire.sidesOk(bounds.outWidth, bounds.outHeight)) return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: return null
        bmp.prepareToDraw()
        return bmp.asImageBitmap().also { it.prepareToDraw() }
    }
}

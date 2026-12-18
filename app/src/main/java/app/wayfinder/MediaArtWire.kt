package app.wayfinder

/**
 * 1.5.1 (album art, 2026-12-15: "some app display album covers etc might be worth looking into and default to the app
 * logo in case"): the rules of the Media card's cover, pure Kotlin, used on both sides of the root helper's socket
 * (MediaArtWireTest, MediaArtRulesTest).
 *
 * The app asks the helper ([MediaArtReader], uid 0, inside [InputMonitorTool]) for the cover of the session the card shows,
 * on the helper's own socket, one line each way (no file, no backup, nothing on the disk):
 *   app to helper  `I <seq> <pkg> <tag>`
 *   helper to app  `I <seq> <tag> <base64 of a WEBP>`  or  `I <seq> - <reason>` ([REASONS])
 * [tag] is the hash of the title as the card read it from the dump ([dumpTitle]): the title itself never crosses the socket
 * (FpsWire.tag's way) and is never logged. The helper checks it against the session's own title, so a cover read after the
 * track changed is refused ("stale"), and the app shows a cover only for the track it was asked for ([keyed]).
 */
internal object MediaArtWire {
    /** The cover's side sent (px): a square, never bigger than its source. */
    const val SIDE = 128
    /** A bitmap smaller than this on a side is a placeholder (1 x 1 ones exist): skipped. */
    const val MIN_SIDE = 16
    /** A bitmap of more pixels than this is not read (a 4096 x 4096 one at most). */
    const val MAX_PIXELS = 16_777_216L
    /** The WEBP's size limit (bytes) before base64: over it at every [QUALITIES] = "big". */
    const val MAX_BYTES = 48 * 1024
    /** The WEBP qualities tried, in order. */
    val QUALITIES = listOf(80, 60)
    /** The app's caps on a reply: the base64's length, the bytes it decodes to, a decoded side. */
    const val MAX_B64 = 90_000
    const val MAX_DECODE_BYTES = 64 * 1024
    const val MAX_DECODE_SIDE = 256
    /** A request with no answer after this long is given up (the helper went mid-read): the next due try may go. */
    const val PENDING_MS = 4_000L
    /** When each try of one track goes, after its first sent ask (ms): players often set the title before the picture. A
     *  cover already here is asked again at the next mark only when the last try brought it new or changed ([MediaArtAsk]):
     *  a player that sets the new title before the new picture gave the last track's one at once (review, finding 2). */
    val ASK_AT = listOf(0L, 3_000L, 10_000L)

    const val NONE = "none"; const val STALE = "stale"; const val NOSESSION = "nosession"; const val BIG = "big"; const val ERR = "err"
    /** Only a HARDWARE bitmap was there: not read back inside the helper (review, finding 1: a readback starts a GPU context,
     *  or aborts natively, in the process that drives the controller), so the card keeps the app's icon. Awaiting a decision. */
    const val HW = "hw"
    /** The reasons a reply may carry instead of a picture. */
    val REASONS = setOf(NONE, STALE, NOSESSION, BIG, ERR, HW)

    /** MediaMetadata's picture keys, in the order read: the art, the album's art, the display icon (YouTube's thumbnail). */
    val KEYS = listOf("android.media.metadata.ART", "android.media.metadata.ALBUM_ART", "android.media.metadata.DISPLAY_ICON")

    private val SEQ = Regex("^[1-9][0-9]{0,9}$")
    private val TAG = Regex("^[0-9a-f]{1,8}$")
    private val B64 = Regex("^[A-Za-z0-9+/]+={0,2}$")

    /** The card's key for a track (MediaCard's `track`): its app and its title. */
    fun key(pkg: String, title: String): String = pkg + "\u0000" + title

    /** The hash of a title as sent ([Integer.toHexString] of its hashCode: 1 to 8 hex digits). */
    fun tag(title: String): String = Integer.toHexString(title.hashCode())

    /** The title the card reads out of the dump for a session whose description prints as [desc] (MediaDescription's
     *  "title, subtitle, description", as `dumpsys media_session` prints it): the dump's record separator deleted, the line up
     *  to its first line break (the grep reads lines), MediaNow's own pattern over it (Java's `.` and `$`: a line with another
     *  line terminator inside reads nothing), then the part before the first ", "; blank or "null" = "" (no title). */
    fun dumpTitle(desc: String?): String {
        if (desc == null) return ""
        val line = desc.replace("\u001e", "").substringBefore('\n')
        val d = WHOLE.find(line)?.groupValues?.get(1) ?: return ""
        if (d == "null") return ""
        val t = d.split(", ")[0]
        return if (t.isBlank() || t == "null") "" else t
    }
    private val WHOLE = Regex("^(.*)$")

    /** One request. */
    data class Request(val seq: Int, val pkg: String, val tag: String)

    /** `I <seq> <pkg> <tag>`; null when a part is not of its shape. */
    fun requestLine(seq: Int, pkg: String, tag: String): String? =
        if (seq >= 1 && Shell.isPkg(pkg) && TAG.matches(tag)) "I $seq $pkg $tag" else null

    /** A request's words (the line split on ' '); null unless exactly `I <seq> <pkg> <tag>` of those shapes. */
    fun parseRequest(p: List<String>): Request? {
        if (p.size != 4 || p[0] != "I" || !SEQ.matches(p[1]) || !Shell.isPkg(p[2]) || !TAG.matches(p[3])) return null
        val seq = p[1].toIntOrNull()?.takeIf { it >= 1 } ?: return null
        return Request(seq, p[2], p[3])
    }

    /** A reply: the picture ([b64] of a WEBP) for [tag], or [reason] ([REASONS]) instead. */
    data class Reply(val seq: Int, val tag: String?, val b64: String?, val reason: String?)

    /** `I <seq> <tag> <b64>` (one line, its "\n" added by the sender). */
    fun replyLine(seq: Int, tag: String, b64: String): String = "I $seq $tag $b64"
    /** `I <seq> - <reason>`. */
    fun missLine(seq: Int, reason: String): String = "I $seq - $reason"

    /** A reply's words; null unless exactly 4 words of those shapes, the base64 at most [MAX_B64] characters. */
    fun parseReply(p: List<String>): Reply? {
        if (p.size != 4 || p[0] != "I" || !SEQ.matches(p[1])) return null
        val seq = p[1].toIntOrNull()?.takeIf { it >= 1 } ?: return null
        if (p[2] == "-") return if (p[3] in REASONS) Reply(seq, null, null, p[3]) else null
        if (!TAG.matches(p[2]) || p[3].length > MAX_B64 || p[3].length % 4 != 0 || !B64.matches(p[3])) return null
        return Reply(seq, p[2], p[3], null)
    }

    /** A bitmap found under one of [KEYS]: its size, whether it was recycled, whether it is a HARDWARE one (GPU memory: its
     *  pixels are only readable through a GPU context, never made in the helper). */
    data class Found(val w: Int, val h: Int, val recycled: Boolean, val hardware: Boolean = false)

    /** Worth reading: there, not recycled, not [Found.hardware], at least [MIN_SIDE] on its short side, at most [MAX_PIXELS]. */
    fun usable(f: Found?): Boolean = f != null && !f.hardware && sized(f)
    private fun sized(f: Found): Boolean = !f.recycled && minOf(f.w, f.h) >= MIN_SIDE && f.w.toLong() * f.h <= MAX_PIXELS

    /** Of the bitmaps under [KEYS] (in that order, null = none), the index of the first [usable] one; null = none. */
    fun pick(found: List<Found?>): Int? = found.indexOfFirst(::usable).takeIf { it >= 0 }

    /** Why nothing was [pick]ed: [HW] when a HARDWARE bitmap would have been usable, else [NONE]. */
    fun missReason(found: List<Found?>): String = if (found.any { it != null && it.hardware && sized(it) }) HW else NONE

    /** A reflective call's [result] as a [cls] value: failed = it threw (a missing method included) or gave another type; a
     *  null it gave is not a failure (no metadata yet). The helper answers [ERR] for a failed read, never "stale" (review,
     *  finding 3: a swallowed getMetadata failure read as a track change on the device pass). */
    class Typed<T>(val value: T?, val failed: Boolean)
    fun <T : Any> typed(result: Result<Any?>, cls: Class<T>): Typed<T> {
        val v = result.getOrNull()
        return when {
            result.isFailure -> Typed(null, true)
            v == null -> Typed(null, false)
            cls.isInstance(v) -> Typed(cls.cast(v), false)
            else -> Typed(null, true)
        }
    }

    /** A short hash of a picture's base64 (the app compares a confirmation with the cover it has, [MediaArtAsk.answer]). */
    fun sig(b64: String): Int = b64.hashCode()

    /** The centred square of a [w] x [h] picture: left, top, right, bottom (a 16:9 thumbnail's middle, as Android's own media
     *  controls crop it). */
    fun squareSrc(w: Int, h: Int): IntArray {
        val s = minOf(w, h)
        val l = (w - s) / 2; val t = (h - s) / 2
        return intArrayOf(l, t, l + s, t + s)
    }

    /** The side sent for a square of side [s]: [SIDE], or less for a smaller source (never scaled up). */
    fun target(s: Int): Int = minOf(SIDE, s)

    /** The first of [QUALITIES] whose [encode] fits [MAX_BYTES] ([size] of it); null = too big at every quality. */
    fun <T> fitting(encode: (Int) -> T, size: (T) -> Int): T? {
        for (q in QUALITIES) { val b = encode(q); if (size(b) <= MAX_BYTES) return b }
        return null
    }

    /** A decoded picture's sides the app takes. */
    fun sidesOk(w: Int, h: Int): Boolean = w in 1..MAX_DECODE_SIDE && h in 1..MAX_DECODE_SIDE

    /** Try number [tries] + 1 of a track is due [sinceFirst] ms after its first ask ([ASK_AT]); never after the last. */
    fun askAgain(tries: Int, sinceFirst: Long): Boolean = tries in ASK_AT.indices && sinceFirst >= ASK_AT[tries]

    /** [value] when it was made for [key] ([have]); else null: a new track never shows the last one's cover. */
    fun <T> keyed(key: String?, have: String?, value: T?): T? = if (key != null && key == have) value else null
}

/**
 * 1.5.1 (album art): what the app asks and when ([MediaArt]'s state, pure: MediaArtRulesTest). One track at a time (its
 * [MediaArtWire.key]): up to [MediaArtWire.ASK_AT]'s tries, one request in flight (given up after
 * [MediaArtWire.PENDING_MS]), a reply taken only for the request in flight (its seq, and its tag for a picture).
 */
internal class MediaArtAsk(seed: Int = kotlin.random.Random.nextInt(1, 1 shl 30)) {
    var key: String? = null; private set
    private var tries = 0
    private var firstAt = 0L
    /** Seeded at random (review, finding 8): after a Wayfinder restart with the helper kept, the old process's late reply
     *  must not answer the new one's first request (a "- <reason>" reply has no tag to check). */
    private var seq = seed
    private var pending = 0
    private var pendingTag: String? = null
    private var sentAt = 0L
    /** The last picture taken for [key] ([MediaArtWire.sig]) and whether the last try brought it new or changed: then the
     *  next mark confirms it (review, finding 2). */
    private var sig: Int? = null
    private var fresh = false

    /** The seq to send for [key] ([tag]) at [now], or null: nothing to send ([cached]: its cover is here, unless the last
     *  try brought it new (a confirmation is due at the next mark); a request in flight; not due; no tries left; not
     *  [connected]: no try is spent, and the marks count from the first ask really sent (review, finding 5: a helper still
     *  reconnecting must not use up a track's tries)). */
    fun next(key: String, tag: String, now: Long, cached: Boolean, connected: Boolean): Int? {
        if (key != this.key) { this.key = key; tries = 0; firstAt = now; pending = 0; pendingTag = null; sig = null; fresh = false }
        if (cached && !fresh) return null
        if (pending != 0 && now - sentAt < MediaArtWire.PENDING_MS) return null
        pending = 0; pendingTag = null
        if (!connected) return null
        if (tries == 0) firstAt = now
        if (!MediaArtWire.askAgain(tries, now - firstAt)) return null
        tries++
        seq = if (seq >= Int.MAX_VALUE - 1) 1 else seq + 1
        pending = seq; pendingTag = tag; sentAt = now
        return seq
    }

    /** A reply for [seq] ([tag] null = a reason, no picture; [pictureSig] the picture's [MediaArtWire.sig]): the key it was
     *  asked for when it answers the request in flight (which it ends) and is worth acting on, else null (an old seq,
     *  another tag, nothing asked, or the very picture already taken: nothing to decode, no confirmation more). */
    fun answer(seq: Int, tag: String?, pictureSig: Int? = null): String? {
        if (pending == 0 || seq != pending || (tag != null && tag != pendingTag)) return null
        pending = 0; pendingTag = null
        if (tag == null || pictureSig == null) { fresh = false; return key }
        if (pictureSig == sig) { fresh = false; return null }
        sig = pictureSig; fresh = true
        return key
    }

    /** Nothing plays: nothing asked, nothing in flight. */
    fun clear() { key = null; tries = 0; pending = 0; pendingTag = null; sig = null; fresh = false }
}

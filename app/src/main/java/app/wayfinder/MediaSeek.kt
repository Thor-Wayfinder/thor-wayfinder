package app.wayfinder

/**
 * 1.5.1 (panel): GitHub #153 ask, the rules of the quick panel's Media card seek bar. Pure Kotlin (MediaSeekTest).
 *
 * The card reads what plays from root `dumpsys media_session` ([MediaNow]): the state line has the position, the time it
 * was set and the speed, but no track length, and `cmd media_session` has no seek. So the length and the seek go through a
 * root app_process tool ([MediaTool]) that talks to the session itself; it prints numbers only, never a title.
 *
 * The bar shows on the card's full size only, when the track's length is known (no live streams), and moves on its own
 * while playing ([positionAt], from the dump's position, time and speed: no extra root call). A seek is sent [COMMIT_MS]
 * after the last change (a drag or a held key sends one), and the bar keeps the value picked until the player reports it,
 * or for [HOLD_MS] at most ([shown]), so the 2 s read never snaps it back.
 */
object MediaSeek {
    /** PlaybackState.ACTION_SEEK_TO: the player says it can jump to a spot. */
    const val ACTION_SEEK_TO = 256L
    /** How long the bar keeps the value picked while the player has not reported it yet. */
    const val HOLD_MS = 3000L
    /** The quiet time after the last change before the seek is sent. */
    const val COMMIT_MS = 500L
    /** A step with the controller's Left / Right. */
    const val STEP_MS = 10_000L
    /** Below this cell height (dp) the bar takes the artist / app line's place (a one-row cell can be 60 dp). */
    const val TWO_LINES_DP = 84f

    /** [MediaTool]'s `info` answer: the track's length in ms (0 or less: not known) and the player's actions. */
    data class Info(val duration: Long, val actions: Long)

    private val INFO = Regex("^OK dur=(-?\\d{1,12}) actions=(\\d{1,19})$")

    /** [MediaTool]'s `info` line, of exactly that shape (anything else, an extra word, a second line: null). */
    fun parseInfo(line: String?): Info? {
        val m = INFO.matchEntire(line?.trim() ?: return null) ?: return null
        val dur = m.groupValues[1].toLongOrNull() ?: return null
        val actions = m.groupValues[2].toLongOrNull() ?: return null
        return Info(dur, actions)
    }

    /** The states of a player at work (as [MediaNow]'s card shows them playing). */
    private val PLAYING = setOf(3, 4, 5, 6, 8, 9, 10, 11)
    /** Of [PLAYING], the states that move the position (playing, fast forwarding, rewinding). */
    private val MOVING = setOf(3, 4, 5)

    /** 1.5.1 (final review): the card's rule for "really plays" ([MediaNow.reallyPlays] reads it), here so [MediaTool]
     *  picks the session the card shows: a [PLAYING] state plays when it moves (speed not 0) or, for the in-between states
     *  (buffering, connecting, skipping), when it was set in the last [MediaNow.FRESH_MS] ([now] and [updated] in
     *  elapsedRealtime ms). Not readable (no speed, no update time, no [now]): playing. */
    fun plays(state: Int, speed: Float?, updated: Long?, now: Long?): Boolean = when {
        state !in PLAYING -> false
        state in MOVING -> (speed ?: 1f).let { it > 0f || it < 0f }
        else -> now == null || updated == null || now - updated <= MediaNow.FRESH_MS
    }

    /** One session as [MediaTool] and the card read it: its app, its state, whether it really plays ([plays]) and whether it
     *  has a title (the dump's description starts with one). */
    data class Session(val pkg: String, val state: Int, val plays: Boolean, val titled: Boolean = true)

    /** Of the [sessions], the one of [pkg] the card shows ([MediaNow.parse]'s order, kept to [pkg]): one that really plays
     *  with a title, then one that really plays, then a titled one it shows as paused ([pausedLike]), then its first; null =
     *  none of [pkg]. Its index in [sessions]. 1.5.1 (final review): [MediaTool] and the card's record ([MediaNow.recordFor])
     *  both pick by it (the raw state counted as playing: a stale buffering session was read and seeked while the card
     *  showed another one). */
    fun pick(sessions: List<Session>, pkg: String): Int? {
        val mine = sessions.indices.filter { sessions[it].pkg == pkg }
        return mine.firstOrNull { sessions[it].plays && sessions[it].titled } ?: mine.firstOrNull { sessions[it].plays }
            ?: mine.firstOrNull { sessions[it].titled && pausedLike(sessions[it].state) } ?: mine.firstOrNull()
    }

    /** 1.5.1 (final review): a state the card can show as paused: paused (2), or a [PLAYING] state that does not really
     *  play. */
    fun pausedLike(state: Int): Boolean = state == 2 || state in PLAYING

    /** 1.5.1 (final review): a session's title as the card reads it, from its description ("title, subtitle, description"):
     *  there when its first part is neither blank nor "null". */
    fun titled(desc: String?): Boolean =
        desc?.takeIf { it != "null" }?.split(", ")?.get(0)?.let { it.isNotBlank() && it != "null" } == true

    /** The player can jump to a spot (its actions have [ACTION_SEEK_TO]). */
    fun canSeek(actions: Long?): Boolean = actions != null && actions and ACTION_SEEK_TO != 0L

    /** The position now: [pos] set at [updated], moved on at [speed] while [playing]; kept inside 0..[dur]. Unknown
     *  timing ([pos] null): 0. */
    fun positionAt(pos: Long?, updated: Long?, speed: Float?, playing: Boolean, now: Long, dur: Long): Long {
        val p = pos ?: return 0L
        val moved = if (playing && updated != null && speed != null && updated > 0) ((now - updated).coerceAtLeast(0L) * speed).toLong() else 0L
        val at = p + moved
        return if (dur > 0) at.coerceIn(0L, dur) else at.coerceAtLeast(0L)
    }

    /** The slider's step for [STEP_MS] on a track of [dur] ms (0..1), never more than a quarter (a clip under 40 s). 1.5.1
     *  (final review): the floor was 0.2 % of the track (14 s a step on a 2 h video): now [MIN_STEP], so a step is 10 s up
     *  to about 27 hours (Float holds it: the slider's value stays exact to well under a second there). */
    fun stepFraction(dur: Long): Float = if (dur <= 0) 0.25f else (STEP_MS.toFloat() / dur).coerceIn(MIN_STEP, 0.25f)
    /** 1.5.1 (final review): the smallest step fraction ([stepFraction]). */
    const val MIN_STEP = 1e-4f

    /** 1.5.1 (final review): what a seek's answer ([MediaTool] `seek`) means for the card. */
    enum class SeekResult { DONE, CANNOT_SEEK, FAILED }

    /** 1.5.1 (final review): [MediaTool]'s `seek` line: "OK" = done; exactly "ERR cannot seek" = the player has no seek (the
     *  card's "can't jump" pill, no bar for that track); anything else (no bridge, no answer, another ERR) = a failed try,
     *  the bar stays. */
    fun seekResult(line: String?): SeekResult = when (line?.trim()) {
        "OK" -> SeekResult.DONE
        "ERR cannot seek" -> SeekResult.CANNOT_SEEK
        else -> SeekResult.FAILED
    }

    /** The position (ms) a slider's [fraction] stands for. */
    fun toMs(fraction: Float, dur: Long): Long = if (dur <= 0) 0L else (fraction.coerceIn(0f, 1f) * dur).toLong().coerceIn(0L, dur)

    /** The slider's place (0..1) for [ms]. */
    fun toFraction(ms: Long, dur: Long): Float = if (dur <= 0) 0f else (ms.toFloat() / dur).coerceIn(0f, 1f)

    /** "m:ss", or "h:mm:ss" from one hour up. Digits only (nothing to translate). */
    fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0L) / 1000
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(java.util.Locale.ROOT, "%d:%02d", m, sec)
    }

    /** What the bar shows: the value picked ([pending], at [pendingAt]) while the player has not reported a position near
     *  it ([read]) and for [HOLD_MS] at most; else [read]. */
    fun shown(pending: Long?, pendingAt: Long, read: Long, now: Long): Long = when {
        pending == null -> read
        now - pendingAt > HOLD_MS -> read
        now - pendingAt > COMMIT_MS + 1000 && kotlin.math.abs(read - pending) < 2000 -> read
        else -> pending
    }

    /** 1.5.1 (review): when a track's length is read again, in ms after the track appeared on the card: players
     *  (Media3 / ExoPlayer while buffering) set the title a second or so before the length, so one read at the start left
     *  the bar hidden for the whole track. Each try is a root app_process call: 3 at most a track (as [MediaArtWire.ASK_AT]). */
    val LENGTH_RETRY_AT = listOf(2_000L, 5_000L, 10_000L)

    /** 1.5.1 (review): the wait (ms) before retry number [retries] + 1 of a track's length read ([MediaNow.info]),
     *  [sinceTrack] ms after the track appeared; null = no more tries: the length is known ([info]'s duration above 0) or
     *  the [LENGTH_RETRY_AT] tries are spent. A mark already past: 0 (read now). */
    fun lengthRetryWait(retries: Int, sinceTrack: Long, info: Info?): Long? = when {
        info != null && info.duration > 0 -> null
        retries !in LENGTH_RETRY_AT.indices -> null
        else -> (LENGTH_RETRY_AT[retries] - sinceTrack).coerceAtLeast(0L)
    }

    /** The bar is drawn: a known length, the card's full size, the live card (not Arrange's still copy). */
    fun showBar(dur: Long, small: Boolean, live: Boolean): Boolean = dur > 0 && !small && live

    /** In a cell [heightDp] tall (null: not in a cell, the card takes its own height), the bar takes the second line's place. */
    fun barReplacesSecondLine(heightDp: Float?): Boolean = heightDp != null && heightDp < TWO_LINES_DP
}

package app.wayfinder

import android.media.MediaMetadata

/**
 * 1.5.1 (panel): GitHub #153 ask, the Media card's seek bar. Entry point run in a bare VM via `app_process` as root
 * (uid 0), the same way as [RecentsTool]: `cmd media_session` has no seek and the dump has no track length, and a
 * MediaController needs notification access Wayfinder does not ask for. As root, the system's own media session service
 * answers (MEDIA_CONTENT_CONTROL), through its hidden binder interfaces, found by reflection.
 *
 * Invoked by [MediaNow.info] / [MediaNow.seek] as:
 *   ... app_process ... app.wayfinder.MediaTool info <pkg>        prints "OK dur=<ms> actions=<n>"
 *   ... app_process ... app.wayfinder.MediaTool seek <pkg> <ms>   prints "OK"
 * "ERR <reason>" otherwise (with the method shapes found, for a device check). Numbers only: never a title or an artist.
 * The session is [pkg]'s, picked by [MediaSeek.pick] (one that really plays first, by the card's rule). Not verified on a
 * device yet. 1.5.1 (album art): the sessions are read by [MediaSessionsRoot] (shared with the Media card's
 * cover, [MediaArtReader]); the lines printed are unchanged.
 */
object MediaTool {

    /** The package name the seek is sent as (the session sees it as its controller's; the call itself is uid 0). */
    private const val CALLER = "android"

    @JvmStatic
    fun main(args: Array<String>) {
        val verb = args.getOrNull(0)
        val pkg = args.getOrNull(1)
        if (verb != "info" && verb != "seek") return fail("usage: info <pkg> | seek <pkg> <ms>")
        if (!Shell.isPkg(pkg)) return fail("bad package")
        val ms = if (verb == "seek") args.getOrNull(2)?.takeIf { it.length in 1..12 && it.all(Char::isDigit) }?.toLongOrNull()
            ?: return fail("bad position") else 0L
        try {
            // 1.5.1 (album art): the sessions through MediaSessionsRoot, the one copy of the reflection (the Media card's
            // cover reads the same ones); its two known gaps print as they always did
            val listing = try { MediaSessionsRoot.read() } catch (u: MediaSessionsRoot.Unavailable) { return fail(u.reason) }
            val es = listing.entries
            if (es.isEmpty()) return fail("no sessions (${listing.tokens} tokens)")
            val states = es.map { it.state }
            // 1.5.1 (final review): each session's "really plays" by the card's rule (MediaSeek.plays: speed, update time, now
            // in elapsedRealtime as the dump's), so the session read and seeked is the one the card shows
            // (and its title read as the dump's description is: only whether there is one, never printed)
            val now = android.os.SystemClock.elapsedRealtime()
            val metas = es.map { it.meta }
            val sessions = es.mapIndexed { i, e ->
                val st = states[i]
                val state = st?.state ?: -1
                MediaSeek.Session(e.pkg, state,
                    MediaSeek.plays(state, st?.playbackSpeed, st?.lastPositionUpdateTime, now),
                    MediaSeek.titled(runCatching { metas[i]?.description?.title?.toString() }.getOrNull()))
            }
            val i = MediaSeek.pick(sessions, pkg!!) ?: return fail("no session of that app")
            val c = es[i].controller
            val actions = states[i]?.actions ?: 0L
            val dur = metas[i]?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (verb == "info") { println("OK dur=$dur actions=$actions"); return halt(0) }
            if (!MediaSeek.canSeek(actions)) return fail("cannot seek")
            val to = if (dur > 0) ms.coerceIn(0L, dur) else ms
            // seekTo(String packageName, long pos) on Android 13; a bare seekTo(long) is taken too
            val withCaller = c.javaClass.methods.firstOrNull { m ->
                m.name == "seekTo" && m.parameterTypes.contentEquals(arrayOf(String::class.java, Long::class.javaPrimitiveType))
            }
            val bare = c.javaClass.methods.firstOrNull { m -> m.name == "seekTo" && m.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType)) }
            when {
                withCaller != null -> withCaller.invoke(c, CALLER, to)
                bare != null -> bare.invoke(c, to)
                else -> return fail("seekTo not found; " + MediaSessionsRoot.sig(c, "seek"))
            }
            println("OK")
            halt(0)
        } catch (t: Throwable) {
            fail(MediaSessionsRoot.chain(t))
        }
    }

    private fun fail(reason: String) { println("ERR $reason"); halt(1) }

    private fun halt(code: Int) {
        System.out.flush(); System.err.flush(); Runtime.getRuntime().halt(code)
    }
}

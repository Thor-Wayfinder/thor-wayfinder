package app.wayfinder

import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.IBinder

/**
 * 1.5.1 (album art): the system's media sessions as root (uid 0) reads them, the ONE copy of that reflection, moved out of
 * [MediaTool] (which reads the seek bar's length and seeks with it) so [MediaArtReader] (the Media card's cover, inside
 * the root input helper) reads the very same sessions. No Context: a bare app_process VM has none, and MediaSessionManager
 * would need one; the media session service's hidden binder interface answers uid 0 (MEDIA_CONTENT_CONTROL) directly. Its
 * controllers give the state, the metadata (pictures included) and the package. Not verified on a device yet.
 */
internal object MediaSessionsRoot {
    /** One session: its app, its state and metadata (null when not readable) and its controller binder (for a seek).
     *  [metaFailed]: the metadata could not be read (getMetadata missing, throwing, or of another type), not "none set":
     *  the cover answers "err" for it, never "stale" (review, finding 3). */
    class Entry(val pkg: String, val state: PlaybackState?, val meta: MediaMetadata?, val controller: Any,
                val metaFailed: Boolean = false)

    /** The sessions found, and how many tokens the service listed. */
    class Listing(val entries: List<Entry>, val tokens: Int)

    /** The service or its listing call is not there: [reason] (MediaTool prints it as it always did). */
    class Unavailable(val reason: String) : Exception(reason)

    /** The sessions now. Throws [Unavailable] for a missing service or listing call, and whatever the reflection throws. */
    fun read(): Listing {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "media_session") as? IBinder
            ?: throw Unavailable("media_session unavailable")
        val mgr = Class.forName("android.media.session.ISessionManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
        val getSessions = mgr.javaClass.methods.firstOrNull { it.name == "getSessions" }
            ?: throw Unavailable("getSessions not found; " + sig(mgr, "Session"))
        // (ComponentName compName, int userId) on Android 13; a UserHandle in its place is handled too. No component:
        // the caller must hold MEDIA_CONTENT_CONTROL, which uid 0 does. User 0
        val gArgs = getSessions.parameterTypes.map { t ->
            when (t) {
                Int::class.javaPrimitiveType -> 0
                android.os.UserHandle::class.java -> android.os.UserHandle.getUserHandleForUid(0)
                else -> null
            }
        }.toTypedArray()
        val raw = getSessions.invoke(mgr, *gArgs)
        val tokens = when {
            raw is List<*> -> raw
            raw != null -> raw.javaClass.getMethod("getList").invoke(raw) as? List<*> ?: emptyList<Any?>()
            else -> emptyList<Any?>()
        }
        val controllers = tokens.mapNotNull { it?.let(::controllerOf) }
        return Listing(controllers.map { c ->
            val meta = MediaArtWire.typed(result(c, "getMetadata"), MediaMetadata::class.java)
            Entry(call(c, "getPackageName") as? String ?: "", call(c, "getPlaybackState") as? PlaybackState,
                meta.value, c, meta.failed)
        }, tokens.size)
    }

    /** [read]'s sessions; null when the service or its listing call is not there. Other failures are thrown. */
    fun list(): List<Entry>? = try { read().entries } catch (_: Unavailable) { null }

    /** A session token's controller binder (ISessionController): the hidden Token.getBinder(), else its field. */
    fun controllerOf(token: Any): Any? = runCatching {
        token.javaClass.methods.firstOrNull { it.name == "getBinder" && it.parameterTypes.isEmpty() }?.invoke(token)
            ?: token.javaClass.getDeclaredField("mBinder").apply { isAccessible = true }.get(token)
    }.getOrNull()

    /** A method of [obj] named [name] with no parameters, called; null when missing or failing. */
    fun call(obj: Any, name: String): Any? = result(obj, name).getOrNull()

    /** [call]'s outcome kept: a failure when the method is missing or throws. */
    fun result(obj: Any, name: String): Result<Any?> = runCatching {
        (obj.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }
            ?: throw NoSuchMethodException(name)).invoke(obj)
    }

    /** [obj]'s methods whose name has [needle], with their parameter types (for a device check's ERR line). */
    fun sig(obj: Any, needle: String): String =
        obj.javaClass.methods.filter { it.name.contains(needle) }.joinToString("; ") { m ->
            "${m.name}(${m.parameterTypes.joinToString(",") { it.simpleName }})"
        }

    /** A throwable and its causes, as one line. */
    fun chain(t: Throwable): String {
        val sb = StringBuilder(); var c: Throwable? = t
        while (c != null) { sb.append(c.javaClass.name).append(": ").append(c.message).append(" | "); c = c.cause }
        return sb.toString()
    }
}

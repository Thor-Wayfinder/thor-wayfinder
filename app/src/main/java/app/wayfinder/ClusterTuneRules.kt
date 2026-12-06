package app.wayfinder

import org.json.JSONObject

/**
 * 1.5-beta4 (GitHub #156, H25 b / H26 a): the ClusterTune tile's pure rules: what a reply from ClusterTune's app API
 * v1 means for the tile (its value, lit or not, dimmed and why), our own words for each documented code, the profiles'
 * order. Written from the API's public documentation (method names, keys and codes: the contract,
 * https://github.com/AurelioB/ClusterTune/wiki/API and /API-Methods); no code of ClusterTune's. Replies are untrusted:
 * unknown fields are ignored, an unknown code is a failure, ClusterTune's own `message` is never shown, names are capped.
 * JVM tests: ClusterTuneRulesTest. The calls themselves: [ClusterTune].
 */
internal object ClusterTuneRules {
    const val PKG = "com.aure.clustertune"
    const val AUTHORITY = "com.aure.clustertune.api"
    /** The API version we speak (sent as the Int extra "api_version": a later, incompatible ClusterTune fails clearly). */
    const val API_VERSION = 1
    const val LIST = "profile.list"
    const val APPLY = "profile.apply"
    const val STATE = "state.get"
    /** A profile name is shown as plain text, at most this long. */
    const val NAME_MAX = 40
    /** host_unavailable: one quiet retry after this long, then "Try again". */
    const val RETRY_MS = 3_000L
    /** The call that raises ClusterTune's question waits up to 60 s for the answer: a little more here. */
    const val ASK_TIMEOUT_MS = 65_000L
    /** Every other call. */
    const val TIMEOUT_MS = 10_000L
    /** The first press says where the question is only when the call has not answered by then (allowed already: no pill). */
    const val ASK_PILL_MS = 900L
    /** fix round b4h: ClusterTune opened for its question ([Ask.OPEN]): the call waits until it is in front
     *  on a screen, this long at most, then this much more (its window up: its question may open over it). */
    const val OPEN_WAIT_MS = 4_000L
    const val OPEN_SETTLE_MS = 500L

    /** Where the tile stands. UNKNOWN: not read yet (a moment after the panel opens). */
    enum class Gate { UNKNOWN, ABSENT, OLD, NOT_ASKED, WAITING, DENIED, NOT_SET_UP, READY }

    /** One reply, read from the Bundle's fields (`ok`, `code`, `data` as a JSON string). null data = none or unreadable. */
    class Reply(val ok: Boolean, val code: String, val data: String?)

    class Profile(val id: String, val name: String, val stock: Boolean)
    /** state.get: the applied profile (null: custom values, or Auto Tune), Auto Tune running, ClusterTune's own per-app
     *  setting in force (effective.source app / combined). */
    class State(val profileId: String?, val profileName: String?, val autoTune: Boolean, val forGame: Boolean)
    /** profile.list: [available] false = tuning can't run ([reason]); the profiles in ClusterTune's order, Stock last. */
    class Profiles(val available: Boolean, val reason: String?, val list: List<Profile>)

    /** The documented error codes (API v1). Anything else is unknown: a failure. */
    val CODES = setOf("access_denied", "access_pending", "invalid_argument", "unknown_method", "unsupported_version",
        "profile_not_found", "ambiguous_profile", "unsupported", "unavailable", "conflict", "apply_failed", "superseded",
        "persistence_failed", "operation_failed", "response_too_large")

    // ── words (ours; ClusterTune's message is never shown) ──
    const val NOT_INSTALLED = "ClusterTune isn't installed"
    const val NEEDS_15 = "Needs ClusterTune 1.5 or later"
    const val ALLOW = "Allow Wayfinder in ClusterTune: Settings › App access"
    const val ASKING = "Allow Wayfinder in ClusterTune's notification"
    /** fix round b4h: the question as a dialog of ClusterTune's ([Ask.IN_FRONT], [Ask.OPEN]): "Allow Wayfinder to control
     *  ClusterTune?" with Allow (seen on the Thor). */
    const val IN_FRONT = "Tap Allow when ClusterTune asks about Wayfinder"
    const val OPENING = "Opening ClusterTune: tap Allow when it asks about Wayfinder"
    /** No launcher entry to open ([Ask.OPEN] could not start it). */
    const val OPEN_IT = "Open ClusterTune once, then press again"
    /** fix round b4h: a question that got no answer (ClusterTune's 60 s, or ours): the tile reads "Tap to connect" again
     *  and the next press opens ClusterTune ([ask]). */
    const val NO_ANSWER = "No answer from ClusterTune. Press again to open it"
    /** A press while the first question waits (a notification or ClusterTune's own dialog: both are ClusterTune's). */
    const val WAITING_WORDS = "Waiting for your answer in ClusterTune"
    const val SET_UP = "Set up ClusterTune first"
    const val TRY_AGAIN = "ClusterTune didn't answer. Try again"
    const val BUSY = "ClusterTune is busy. Try again"
    const val GONE = "That profile is gone. Pick another"
    const val FAILED = "That didn't work"
    const val READING = "Reading ClusterTune's profiles…"
    const val NONE = "ClusterTune has no profiles to offer"
    const val FOR_GAME_LINE = "A ClusterTune setting for this game wins while it's on screen."
    const val AUTO_LINE = "Auto Tune is on: it picks the speeds."
    const val NOW = "Now"

    // ── the tile ──

    /** Not offered in Add without ClusterTune (a placed tile stays, dimmed). */
    fun offered(installed: Boolean): Boolean = installed

    /** The gate before any call: [installed] the package, [api] its provider resolves to [PKG], [asked] the tile was pressed
     *  once (never a call before). The answers of the calls move it on ([afterReply]). */
    fun gate(installed: Boolean, api: Boolean, asked: Boolean): Gate = when {
        !installed -> Gate.ABSENT
        !api -> Gate.OLD
        !asked -> Gate.NOT_ASKED
        else -> Gate.READY
    }

    /** Why the tile can't act now (it draws dimmed and a press says this); null = it can. */
    fun reason(g: Gate): String? = when (g) {
        Gate.ABSENT -> NOT_INSTALLED
        Gate.OLD -> NEEDS_15
        Gate.WAITING -> WAITING_WORDS
        Gate.DENIED -> ALLOW
        Gate.NOT_SET_UP -> SET_UP
        Gate.UNKNOWN, Gate.NOT_ASKED, Gate.READY -> null
    }

    /** The tile's second line and whether it is lit. */
    fun value(g: Gate, s: State?): Pair<String?, Boolean> = when (g) {
        Gate.UNKNOWN -> "…" to false
        Gate.ABSENT -> "Not installed" to false
        Gate.OLD -> "Needs 1.5" to false
        Gate.NOT_ASKED -> "Tap to connect" to false
        Gate.WAITING -> "Waiting" to false
        Gate.DENIED -> "Not allowed" to false
        Gate.NOT_SET_UP -> "Not set up" to false
        Gate.READY -> when {
            s == null -> null to false
            s.autoTune -> "Auto Tune" to true
            s.forGame -> "For this game" to true
            s.profileName != null -> s.profileName to (s.profileId != STOCK_ID)
            else -> "Custom" to true
        }
    }

    /** The list's one line above the profiles, only when it matters. */
    fun note(s: State?): String? = when {
        s == null -> null
        s.autoTune -> AUTO_LINE
        s.forGame -> FOR_GAME_LINE
        else -> null
    }

    // ── replies ──

    /** What a failed reply moves the gate to (null = it stays). */
    fun afterReply(r: Reply): Gate? = when {
        r.ok -> Gate.READY
        r.code == "access_denied" -> Gate.DENIED
        // fix round b4h: a question nobody answered never leaves the tile on "Waiting" (the press is forgotten with it)
        r.code == "access_pending" -> Gate.NOT_ASKED
        r.code == "unavailable" && unavailableReason(r) == "no_execution_method" -> Gate.NOT_SET_UP
        else -> null
    }

    /** One quiet retry: host_unavailable, on the first try only. */
    fun retry(r: Reply, attempt: Int): Boolean = !r.ok && attempt == 0 && r.code == "unavailable" && unavailableReason(r) == "host_unavailable"

    /** Our words for a failed reply (a pill); null for a success. Every documented code and anything else. */
    fun words(r: Reply): String? {
        if (r.ok) return null
        return when (r.code) {
            "access_denied" -> ALLOW
            "access_pending" -> NO_ANSWER
            "unavailable" -> when (unavailableReason(r)) {
                "no_execution_method" -> SET_UP
                "host_unavailable" -> TRY_AGAIN
                else -> FAILED                                // no_cpu_policies, or a reason we don't know
            }
            "conflict", "superseded" -> BUSY
            "profile_not_found" -> GONE
            TIMEOUT -> TRY_AGAIN
            else -> FAILED          // apply_failed, persistence_failed, operation_failed, unsupported, ambiguous_profile,
                                    // invalid_argument, unknown_method, unsupported_version, response_too_large, unknown
        }
    }

    // ── when Wayfinder calls (ClusterTune.kt) ──

    /** thor_clustertune (local, never in a backup): ClusterTune's first install time when the tile was first pressed.
     *  Absent = never pressed. Its approval is per install: a press on another install counts for nothing. */
    const val KEY_ASKED = "ct_asked_install"

    /** The press still counts: made with the ClusterTune installed now ([install] its first install time, null = gone). */
    fun stillAsked(stored: Long, install: Long?): Boolean = stored != 0L && install != null && stored == install

    /** A state read nobody pressed for met ClusterTune's question (access_pending) or no answer: it may be asking again
     *  (Wayfinder removed from its App access, its data cleared). The press is forgotten: no call until the next press.
     *  fix round b4h: a read a press asked for that meets an open question forgets it too (never left on "Waiting"). */
    fun forgetPress(r: Reply, byPress: Boolean): Boolean = !r.ok && (r.code == "access_pending" || (!byPress && r.code == TIMEOUT))

    /** fix round b4h: where the first press's question shows. ClusterTune opens its dialog only while it is
     *  on a screen (Android stops a background app's window), else it posts a notification, which it can't before it was
     *  opened once (Android 13: no POST_NOTIFICATIONS yet): then nothing shows and the call waits 60 s for nothing. */
    enum class Ask {
        /** ClusterTune is on the other screen (not the panel's): its own dialog shows there, the panel stays open. */
        IN_FRONT,
        /** Its notification. */
        NOTIFICATION,
        /** Wayfinder opens ClusterTune on the panel's screen first (the panel closes; if it was already there, the launch only
         *  brings it up), then asks: its dialog shows there. */
        OPEN,
    }

    /** [inFront] ClusterTune is on a screen; [onPanelScreen] on the panel's own screen; [canNotify] it may post notifications;
     *  [unanswered] a question asked before got no answer (a notification missed, a dialog hidden): this time ClusterTune
     *  opens, so the answer is always within reach ("Press again to open it" holds, whatever displayApps says).
     *  fix round b4h (review): on the panel's screen its dialog would sit under the panel (an accessibility overlay, full
     *  screen on the bottom): ClusterTune is opened there too (the panel closes, the launch brings it up). Only on the
     *  OTHER screen does the panel stay open beside its dialog. */
    fun ask(inFront: Boolean, onPanelScreen: Boolean, canNotify: Boolean, unanswered: Boolean): Ask = when {
        unanswered -> Ask.OPEN
        inFront && !onPanelScreen -> Ask.IN_FRONT
        inFront -> Ask.OPEN
        canNotify -> Ask.NOTIFICATION
        else -> Ask.OPEN
    }

    /** fix round b4h (review): only a question really left open (access_pending) makes the next first press open ClusterTune.
     *  A state read that was only slow (our timeout) forgets the press ([forgetPress]) but asks nothing of the next press:
     *  an allowed Wayfinder never gets ClusterTune opened over the game for a question that won't come. */
    fun leftUnanswered(r: Reply): Boolean = !r.ok && r.code == "access_pending"

    /** The pill for [a]: what the user sees next. OPEN's shows at once (an app opens); the others only if ClusterTune has
     *  not answered within [ASK_PILL_MS] (allowed already: no question, no pill). */
    fun askWords(a: Ask): String = when (a) {
        Ask.IN_FRONT -> IN_FRONT
        Ask.NOTIFICATION -> ASKING
        Ask.OPEN -> OPENING
    }

    /** The first press's call ended with no answer ([first]: ClusterTune's 60 s, or our timeout), or any press met a
     *  question still open (access_pending): the press is forgotten, the tile reads "Tap to connect" with [NO_ANSWER], and
     *  the next press asks again (by opening ClusterTune). Never left on "Waiting". */
    fun noAnswer(r: Reply, first: Boolean): Boolean = !r.ok && (r.code == "access_pending" || (first && r.code == TIMEOUT))

    /** fix round b4i (ClusterTune asked twice): where a question with no answer ([noAnswer]) is said. */
    enum class SayAt { PANEL, QUESTION_SCREEN, NOWHERE }
    /** On the panel it was pressed on, still open ([samePanel]). Else, when Wayfinder opened ClusterTune for the question
     *  ([opened], [Ask.OPEN]: the panel closed) and ClusterTune is still in front on that screen ([stillThere]), over it
     *  there: its dialog may still show after its 60 s, and an Allow given then did not count on the Thor (the next press
     *  asked again). Else nowhere (never over a game). */
    fun noAnswerAt(samePanel: Boolean, opened: Boolean, stillThere: Boolean): SayAt = when {
        samePanel -> SayAt.PANEL
        opened && stillThere -> SayAt.QUESTION_SCREEN
        else -> SayAt.NOWHERE
    }
    /** fix round b4i: [SayAt.QUESTION_SCREEN]'s words (no panel there to press "again" on). */
    const val STOPPED_WAITING = "ClusterTune stopped waiting for an answer. Press its tile again"

    /** A late answer is said (a pill) or opens the list only on the panel it was pressed on, still open. */
    fun samePanel(mine: Int, now: Int, open: Boolean): Boolean = mine == now && open

    /** profile_not_found: the list is read again. */
    fun rereadList(r: Reply): Boolean = !r.ok && r.code == "profile_not_found"

    /** Our own codes for what never reached ClusterTune: no answer in time, no provider (it went away), a reply we can't
     *  read. Never in [CODES]. */
    const val TIMEOUT = "wf_timeout"
    const val NO_PROVIDER = "wf_no_provider"
    const val UNREADABLE = "wf_unreadable"

    private fun obj(s: String?): JSONObject? = s?.let { runCatching { JSONObject(it) }.getOrNull() }
    /** A text field: null when missing, JSON null (Android's org.json reads that as "null") or empty. */
    private fun str(o: JSONObject, key: String): String? = if (!o.has(key) || o.isNull(key)) null else o.optString(key).ifEmpty { null }

    fun unavailableReason(r: Reply): String? = obj(r.data)?.let { str(it, "reason") ?: str(it, "unavailable_reason") }

    /** A name as shown: plain text, one line, at most [NAME_MAX] characters. */
    fun cap(name: String): String {
        val one = name.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim()
        return if (one.length <= NAME_MAX) one else one.take(NAME_MAX - 1).trimEnd() + "…"
    }

    const val STOCK_ID = "virtual_stock"

    /** profile.list's data, or null when unreadable. Stock (when listed) goes last; a profile without an id is left out. */
    fun profiles(data: String?): Profiles? {
        val o = obj(data) ?: return null
        val arr = o.optJSONArray("profiles") ?: return Profiles(o.optBoolean("available", false), str(o, "unavailable_reason"), emptyList())
        val all = ArrayList<Profile>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val id = str(p, "id") ?: continue
            val name = cap(str(p, "name") ?: id)
            all += Profile(id, name, id == STOCK_ID)
        }
        val (stock, rest) = all.partition { it.stock }
        return Profiles(o.optBoolean("available", true), str(o, "unavailable_reason"), rest + stock)
    }

    /** state.get's data, or null when unreadable. */
    fun state(data: String?): State? {
        val o = obj(data) ?: return null
        val p = o.optJSONObject("profile")
        val auto = o.optJSONObject("auto_tune")?.optBoolean("active", false) == true
        val src = o.optJSONObject("effective")?.let { str(it, "source") }
        return State(p?.let { str(it, "id") }, p?.let { str(it, "name") }?.let(::cap), auto,
            src == "app" || src == "combined")
    }

    /** The profile marked as applied in the list: by id, never by name (names are the user's and change). */
    fun applied(list: List<Profile>, s: State?): String? = s?.profileId?.takeIf { id -> list.any { it.id == id } }
}

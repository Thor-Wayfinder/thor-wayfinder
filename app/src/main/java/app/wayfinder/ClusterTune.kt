package app.wayfinder

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wayfinder.ClusterTuneRules.Gate
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * 1.5-beta4 (GitHub #156): Wayfinder's own small client for ClusterTune's app API v1 (a content provider,
 * `content://com.aure.clustertune.api`, `call` only), written from its public documentation; the rules are
 * [ClusterTuneRules].
 *
 * Safety:
 *  - no call before the tile was pressed once ([asked], local, never in a backup, tied to this ClusterTune install): the
 *    first call can wait 60 s for ClusterTune's question, which comes as a notification while a game shows (fix round b4h:
 *    or as ClusterTune's dialog, ClusterTune opened on the panel's screen first when it can't post one, [ClusterTuneRules.ask]);
 *  - no call unless the tile is on the panel ([onPanel]); a read nobody pressed for that meets ClusterTune's question again
 *    (access removed in its App access, its data cleared) forgets the press ([ClusterTuneRules.forgetPress]);
 *  - every call on one worker ([jobs]), one at a time, the Binder call itself on [calls] behind a timeout, never on the main
 *    or the accessibility thread; through an unstable client (a ClusterTune crash can't take Wayfinder down);
 *  - the provider must belong to [ClusterTuneRules.PKG] (another app can't stand in under the same authority);
 *  - we send only a method name, a profile id and the API version.
 * While a panel is open (and the tile, pressed once, is on it) a ContentObserver on the API's URI re-reads the state (observing
 * needs no approval; the notifications carry no data).
 */
internal object ClusterTune {
    private val BASE by lazy { Uri.parse("content://" + ClusterTuneRules.AUTHORITY) }
    private val jobs = Executors.newSingleThreadExecutor { Thread(it, "wf-clustertune").apply { isDaemon = true } }
    private val calls = Executors.newSingleThreadExecutor { Thread(it, "wf-clustertune-call").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Where the tile stands (Compose state: the tile and the list follow it). Set on the main thread only. */
    var gate by mutableStateOf(Gate.UNKNOWN)
        private set
    var state by mutableStateOf<ClusterTuneRules.State?>(null)
        private set
    /** The profiles last read (null: not read yet in this panel). */
    var profiles by mutableStateOf<ClusterTuneRules.Profiles?>(null)
        private set
    /** The tile's list (the popup), open. */
    var listOpen by mutableStateOf(false)
    /** ClusterTune 1.5 or later was found (its API answers here): the Performance tile and widget point to this tile (H26 a). */
    val apiSeen: Boolean get() = gate != Gate.UNKNOWN && gate != Gate.ABSENT && gate != Gate.OLD

    @Volatile private var app: Context? = null
    @Volatile private var panel = 0
    @Volatile private var checkedAt = -1_000_000L
    @Volatile private var busy = false
    /** The tile is on the panel (read on the main thread: [panelOpened], [gateNow], [press]). */
    @Volatile private var placed = false
    private var observer: ContentObserver? = null
    /** The panel's own "a sheet is open, or Arrange" (set by its composition while it shows; null = none). */
    @Volatile var panelBusy: (() -> Boolean)? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_clustertune", Context.MODE_PRIVATE)
    /** ClusterTune's first install time (a reinstall changes it); null = not installed. */
    private fun installTime(ctx: Context): Long? = runCatching {
        ctx.packageManager.getPackageInfo(ClusterTuneRules.PKG, 0).firstInstallTime }.getOrNull()
    /** The tile was pressed once with this ClusterTune install (then, and only then, Wayfinder calls ClusterTune; its own
     *  approval is per install). Absent = never. A stale press (ClusterTune removed or installed again) is forgotten. */
    fun asked(ctx: Context): Boolean {
        val at = prefs(ctx).getLong(ClusterTuneRules.KEY_ASKED, 0L)
        if (at == 0L) return false
        val still = ClusterTuneRules.stillAsked(at, installTime(ctx))
        if (!still) forget(ctx)
        return still
    }
    private fun setAsked(ctx: Context) = prefs(ctx).edit().putLong(ClusterTuneRules.KEY_ASKED, installTime(ctx) ?: 0L).apply()
    private fun forget(ctx: Context) = prefs(ctx).edit().remove(ClusterTuneRules.KEY_ASKED).apply()

    /** The ClusterTune tile is on the panel (main thread; not observed by a composition that reads it). */
    private fun onPanel(ctx: Context): Boolean = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
        if (PanelPages.ON) PanelPages.layout.find(PanelCell.SHORTCUT + TILE) != null else TILE in PanelShortcuts.chosen(ctx)
    }
    private const val TILE = "clustertune"

    private fun onMain(f: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) f() else main.post(f) }

    /** A panel opened (after its pages loaded): a fresh read of the gate (and of the state, if pressed once and the tile is on
     *  the panel) on the worker. */
    fun panelOpened(ctx: Context) {
        app = ctx.applicationContext
        panel++
        placed = onPanel(ctx)
        listOpen = false; profiles = null
        checkedAt = android.os.SystemClock.elapsedRealtime()
        if (Tuners.known(ctx) == null) { gate = Gate.ABSENT; state = null; return }
        work { refresh() }
    }

    /** The panel closed: no more observing. */
    fun panelClosed() {
        listOpen = false
        panelBusy = null
        val o = observer ?: return
        observer = null
        runCatching { app?.contentResolver?.unregisterContentObserver(o) }
    }

    /** The tile reads this (no call here): asks the worker for the gate when it is stale. */
    fun gateNow(ctx: Context): Gate {
        if (app == null) app = ctx.applicationContext
        placed = onPanel(ctx)
        if (android.os.SystemClock.elapsedRealtime() - checkedAt > 5_000 && !busy) {
            checkedAt = android.os.SystemClock.elapsedRealtime()
            work { refresh() }
        }
        return gate
    }

    /** ClusterTune 1.5 or later answers here (its provider resolves to its own package). A system call: on the worker. */
    private fun apiThere(ctx: Context): Boolean = runCatching {
        ctx.packageManager.resolveContentProvider(ClusterTuneRules.AUTHORITY, 0)?.packageName == ClusterTuneRules.PKG
    }.getOrDefault(false)

    /** Worker: the gate from what is installed, then (only if pressed once and the tile is on the panel) the state. */
    private fun refresh() {
        val ctx = app ?: return
        val installed = Tuners.known(ctx) != null && runCatching {
            ctx.packageManager.getApplicationInfo(ClusterTuneRules.PKG, 0).enabled }.getOrDefault(false)
        val g = ClusterTuneRules.gate(installed, installed && apiThere(ctx), asked(ctx))
        if (g != Gate.READY) { onMain { if (!(g == Gate.NOT_ASKED && gate == Gate.WAITING)) gate = g; state = null }; return }
        // pressed once before: the state (the label), and the observer while the panel is open; nothing without the tile
        if (!placed) { onMain { gate = g; state = null }; return }
        if (gate == Gate.WAITING && busy) return
        if (!readState(ctx, byPress = false)) return
        onMain { watch(ctx) }
    }

    private fun watch(ctx: Context) {
        if (observer != null || !QuickPanelWindow.isOpen) return
        val o = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                main.removeCallbacks(reread); main.postDelayed(reread, 300)
            }
        }
        if (runCatching { ctx.contentResolver.registerContentObserver(BASE, true, o) }.isSuccess) observer = o
    }
    private val reread = Runnable { app?.let { c -> work { if (placed && asked(c)) readState(c, byPress = false) } } }

    /** On the worker; whatever goes wrong there never reaches the app (an uncaught throw would end the service). */
    private fun work(block: () -> Unit) {
        runCatching { jobs.execute { runCatching(block) } }
    }

    /** Worker: state.get, into [state] and [gate]. [byPress]: a press asked for it. A read nobody pressed for that meets
     *  ClusterTune's question (or no answer) forgets the press: no more calls until the next one. False then. */
    private fun readState(ctx: Context, byPress: Boolean): Boolean {
        val r = call(ctx, ClusterTuneRules.STATE, null, ClusterTuneRules.TIMEOUT_MS)
        if (ClusterTuneRules.forgetPress(r, byPress)) {
            forget(ctx)
            // fix round b4h (review): a slow read is not a question left open (an allowed Wayfinder: no ClusterTune opened)
            if (ClusterTuneRules.leftUnanswered(r)) unanswered = true
            onMain { gate = Gate.NOT_ASKED; state = null; if (!busy) listOpen = false }
            return false
        }
        val s = if (r.ok) ClusterTuneRules.state(r.data) else null
        onMain {
            if (r.ok) { gate = Gate.READY; state = s }
            else when (r.code) {
                ClusterTuneRules.NO_PROVIDER -> { checkedAt = -1_000_000L; gate = Gate.OLD; state = null }
                // fix round b4h: a slow read leaves the tile as it was (it used to say "Waiting" with nothing to answer)
                ClusterTuneRules.TIMEOUT -> {}
                else -> ClusterTuneRules.afterReply(r)?.let { gate = it }
            }
        }
        return true
    }

    /** A press on the tile (the main thread). Dimmed cases never get here (the panel says why). */
    fun press(ctx: Context, pill: (String) -> Unit) {
        app = ctx.applicationContext
        if (busy) { pill(ClusterTuneRules.WAITING_WORDS); return }
        val first = !asked(ctx)
        if (first) setAsked(ctx)
        val mine = panel
        // fix round b4h: the panel's screen, where ClusterTune opens when it must ask there ([ClusterTuneRules.Ask.OPEN])
        val screen = QuickPanelWindow.displayId ?: ForegroundAppService.mainScreenNow()
        placed = true
        // what comes later is said only on the same panel, still open (never over the game once it closed)
        val say: (String) -> Unit = { w -> if (ClusterTuneRules.samePanel(mine, panel, QuickPanelWindow.isOpen)) pill(w) }
        busy = true
        if (first) gate = Gate.WAITING else listOpen = true
        work {
            try {
                if (!apiThere(ctx)) { onMain { listOpen = false; gate = if (Tuners.known(ctx) == null) Gate.ABSENT else Gate.OLD }; return@work }
                // fix round b4h: where the question will show, and the pill says that. A ClusterTune never
                // opened can't post its notification and Android stops its dialog from the background: nothing showed and
                // the tile sat on "Waiting". Then (or after a question nobody answered) ClusterTune opens first, then asks
                var opened = false
                if (first) {
                    // fix round b4h (review): on the panel's own screen its dialog would sit under the panel: opened there too
                    val how = ClusterTuneRules.ask(inFront(), inFrontOn(screen), canNotify(ctx), unanswered)
                    if (how == ClusterTuneRules.Ask.OPEN) {
                        if (!openForQuestion(ctx, screen, mine, pill)) {
                            forget(ctx)
                            onMain { gate = Gate.NOT_ASKED; say(ClusterTuneRules.OPEN_IT) }
                            return@work
                        }
                        opened = true
                        waitInFront()
                    } else {
                        // said only if ClusterTune has not answered by then (Wayfinder already allowed: no question, no pill)
                        val words = ClusterTuneRules.askWords(how)
                        main.postDelayed({ if (busy && gate == Gate.WAITING) say(words) }, ClusterTuneRules.ASK_PILL_MS)
                    }
                }
                // the list first: on the first press it is the call that raises ClusterTune's question (one per press)
                val r = call(ctx, ClusterTuneRules.LIST, null, if (first) ClusterTuneRules.ASK_TIMEOUT_MS else ClusterTuneRules.TIMEOUT_MS)
                val ps = if (r.ok) ClusterTuneRules.profiles(r.data) else null
                if (r.ok && ps != null) {
                    unanswered = false
                    onMain { gate = Gate.READY; profiles = ps }
                    val known = readState(ctx, byPress = true)
                    // the list opens after the first answer only if the same panel is still open with no other popup
                    if (first && known) onMain {
                        if (ClusterTuneRules.samePanel(mine, panel, QuickPanelWindow.isOpen) && !otherPopup()) {
                            listOpen = true
                            // 1.5.1 (device pass 2026-12-13): an Allow tapped on the other screen took the controller there
                            ForegroundAppService.panelFocusBack()
                        }
                        watch(ctx)
                    }
                } else if (ClusterTuneRules.noAnswer(r, first)) {
                    // fix round b4h: no answer (or a question still open): back to "Tap to connect", the next press asks
                    // again with ClusterTune opened; never left on "Waiting"
                    forget(ctx)
                    unanswered = true
                    onMain {
                        listOpen = false; gate = Gate.NOT_ASKED
                        // fix round b4i: opened for it, ClusterTune may still show its question, whose Allow no
                        // longer counts (its 60 s are over): said there, so the next press's question is not a surprise
                        when (ClusterTuneRules.noAnswerAt(ClusterTuneRules.samePanel(mine, panel, QuickPanelWindow.isOpen), opened, inFrontOn(screen))) {
                            ClusterTuneRules.SayAt.PANEL -> pill(ClusterTuneRules.NO_ANSWER)
                            ClusterTuneRules.SayAt.QUESTION_SCREEN -> Overlays.pill(ClusterTuneRules.STOPPED_WAITING, CueOrigin.Screen(screen))
                            ClusterTuneRules.SayAt.NOWHERE -> {}
                        }
                    }
                } else {
                    val bad = if (r.ok) ClusterTuneRules.Reply(false, ClusterTuneRules.UNREADABLE, null) else r
                    onMain {
                        listOpen = false
                        gate = when (bad.code) {
                            ClusterTuneRules.TIMEOUT -> gate
                            ClusterTuneRules.NO_PROVIDER -> Gate.OLD
                            else -> ClusterTuneRules.afterReply(bad) ?: Gate.READY
                        }
                        ClusterTuneRules.words(bad)?.let(say)
                    }
                }
            } finally { busy = false }
        }
    }

    /** fix round b4h: a question asked before got no answer (in memory; the press itself is forgotten): the next first press
     *  opens ClusterTune ([ClusterTuneRules.ask]). */
    @Volatile private var unanswered = false

    /** Worker: ClusterTune is on a screen now (its dialog can open). */
    private fun inFront(): Boolean = ForegroundAppService.displayApps.containsValue(ClusterTuneRules.PKG)
    /** Worker: ClusterTune is in front on [screen] (the panel's: its dialog would open under the panel). */
    private fun inFrontOn(screen: Int): Boolean = ForegroundAppService.displayApps[screen] == ClusterTuneRules.PKG

    /** Worker: ClusterTune may post its notification (Android 13 and later: POST_NOTIFICATIONS, granted once it was opened
     *  and allowed). A system call, no call to ClusterTune. */
    private fun canNotify(ctx: Context): Boolean = Build.VERSION.SDK_INT < 33 || runCatching {
        ctx.packageManager.checkPermission(Manifest.permission.POST_NOTIFICATIONS, ClusterTuneRules.PKG) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Worker: ClusterTune's own launch activity opened on [screen] (the panel's) for its question: the pill says so on the
     *  panel, then the panel closes (it would cover the dialog). Only while the same panel is still open (never over the game
     *  once it closed); false when it could not open (the caller says [ClusterTuneRules.OPEN_IT]). fix round b4i:
     *  through [MainActivity.startOtherApp], as every other app Wayfinder starts on a screen, and Wayfinder's own windows
     *  there step aside before the panel closes (its close shows the Hub's "Your combos" again: it sat over the dialog). */
    private fun openForQuestion(ctx: Context, screen: Int, mine: Int, pill: (String) -> Unit): Boolean {
        val launch = runCatching { ctx.packageManager.getLaunchIntentForPackage(ClusterTuneRules.PKG) }.getOrNull() ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val task = FutureTask<Boolean> {
            if (!ClusterTuneRules.samePanel(mine, panel, QuickPanelWindow.isOpen)) false
            else {
                pill(ClusterTuneRules.OPENING)
                MainActivity.sheetAside(screen)
                QuickPanelWindow.close()
                MainActivity.startOtherApp(ctx, launch, screen) || runCatching { ctx.startActivity(launch) }.isSuccess
            }
        }
        main.post(task)
        return runCatching { task.get(3, TimeUnit.SECONDS) }.getOrDefault(false)
    }

    /** Worker: until ClusterTune is in front on a screen ([ClusterTuneRules.OPEN_WAIT_MS] at most), then a moment more. */
    private fun waitInFront() {
        val until = android.os.SystemClock.elapsedRealtime() + ClusterTuneRules.OPEN_WAIT_MS
        while (!inFront() && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(100)
        Thread.sleep(ClusterTuneRules.OPEN_SETTLE_MS)
    }

    /** Another sheet is open on the panel (the pairs, the screenshot's, Add, a tile's options, Details, the top row...) or
     *  it is being arranged: the first answer never opens the list over it. */
    private fun otherPopup(): Boolean = PanelShortcuts.pairsOpen || PanelShortcuts.shotAskOpen || panelBusy?.invoke() == true

    /** A profile picked in the list (the main thread): profile.apply by its id, then the state again. */
    fun apply(ctx: Context, id: String, pill: (String) -> Unit) {
        listOpen = false
        if (busy) { pill(ClusterTuneRules.BUSY); return }
        val mine = panel
        val say: (String) -> Unit = { w -> if (ClusterTuneRules.samePanel(mine, panel, QuickPanelWindow.isOpen)) pill(w) }
        busy = true
        work {
            try {
                val r = call(ctx, ClusterTuneRules.APPLY, id, ClusterTuneRules.TIMEOUT_MS)
                if (ClusterTuneRules.rereadList(r)) {
                    val l = call(ctx, ClusterTuneRules.LIST, null, ClusterTuneRules.TIMEOUT_MS)
                    val ps = if (l.ok) ClusterTuneRules.profiles(l.data) else null
                    onMain { profiles = ps }
                }
                if (!r.ok) onMain { ClusterTuneRules.afterReply(r)?.let { gate = it }; ClusterTuneRules.words(r)?.let(say) }
                readState(ctx, byPress = true)
            } finally { busy = false }
        }
    }

    /**
     * Worker only: one call to ClusterTune, [timeout] ms at most; host_unavailable is tried once more after 3 s. Never
     * throws. The Binder call runs on [calls] (a stuck ClusterTune holds that thread, not this one: the next call waits
     * behind it within its own timeout).
     */
    private fun call(ctx: Context, method: String, arg: String?, timeout: Long): ClusterTuneRules.Reply {
        if (Looper.myLooper() == Looper.getMainLooper()) return ClusterTuneRules.Reply(false, ClusterTuneRules.UNREADABLE, null)
        var attempt = 0
        while (true) {
            if (!apiThere(ctx)) return ClusterTuneRules.Reply(false, ClusterTuneRules.NO_PROVIDER, null)
            val f: Future<ClusterTuneRules.Reply> = calls.submit<ClusterTuneRules.Reply> { binderCall(ctx, method, arg) }
            val r = runCatching { f.get(timeout, TimeUnit.MILLISECONDS) }.getOrElse {
                // given up: a call still queued behind a stuck one never runs later (a started Binder call can't be stopped)
                f.cancel(false)
                ClusterTuneRules.Reply(false, ClusterTuneRules.TIMEOUT, null)
            }
            if (!ClusterTuneRules.retry(r, attempt)) return r
            attempt++
            Thread.sleep(ClusterTuneRules.RETRY_MS)
        }
    }

    /** The Binder call itself ([calls] thread): the provider's `call`, read into a [ClusterTuneRules.Reply]. */
    private fun binderCall(ctx: Context, method: String, arg: String?): ClusterTuneRules.Reply {
        val none = ClusterTuneRules.Reply(false, ClusterTuneRules.NO_PROVIDER, null)
        val client = runCatching { ctx.contentResolver.acquireUnstableContentProviderClient(BASE) }.getOrNull() ?: return none
        return try {
            val extras = Bundle().apply { putInt("api_version", ClusterTuneRules.API_VERSION) }
            val b = client.call(method, arg, extras) ?: return ClusterTuneRules.Reply(false, ClusterTuneRules.UNREADABLE, null)
            val ok = b.getBoolean("ok", false)
            val code = b.getString("code") ?: if (ok) "ok" else ClusterTuneRules.UNREADABLE
            // a success must say "ok"; a code we don't know is a failure
            if (ok && code != "ok") ClusterTuneRules.Reply(false, ClusterTuneRules.UNREADABLE, null)
            else ClusterTuneRules.Reply(ok, code, b.getString("data"))
        } catch (e: IllegalArgumentException) { none          // gone, or not visible
        } catch (e: SecurityException) { none
        } catch (e: android.os.RemoteException) { none       // DeadObjectException: it died during the call
        } catch (e: RuntimeException) { ClusterTuneRules.Reply(false, ClusterTuneRules.UNREADABLE, null)
        } finally { runCatching { client.close() } }
    }
}

package app.wayfinder

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import app.wayfinder.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.wayfinder.ui.FocusableGlass
import app.wayfinder.ui.GlassPanel
import app.wayfinder.ui.GlassScreen
import app.wayfinder.ui.LocalGlass
import app.wayfinder.ui.ThorGlassTheme
import app.wayfinder.ui.surfaceSolid
import app.wayfinder.ui.Radii
import kotlinx.coroutines.delay

/**
 * Game companion: a page for the bottom screen while a game runs on top.
 *  - Guide: a browser that starts on a search for "<game> guide"; 📌 keeps the page
 *    you land on for that game (it opens there next time).
 *  - Notes: a notepad per game, saved as you type.
 * Opened automatically by the service when the game opens on top (Games →
 * "Bottom-screen companion"), or by hand from Games.
 */
class CompanionActivity : ComponentActivity() {

    private val pkg = mutableStateOf("")

    // dev build 14 (critic 2): a controller whose Home is the game's sends MODE — unhandled, Android made it Home
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_MODE) return true
        // b19 fix: the window's view has the focus before a key reaches it (ui.PadNav.focusForKey)
        app.wayfinder.ui.PadNav.focusForKey(findViewById<android.view.ViewGroup>(android.R.id.content)?.getChildAt(0), event)
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Volume keys here = the media volume (else Android picks the ring volume when nothing plays).
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        AppSettings.init(this)
        pkg.value = intent?.getStringExtra(EXTRA_PKG).orEmpty()
        takes = intent?.getBooleanExtra(EXTRA_TAKES, false) == true   // dfix (GSL-040)
        setContent {
            val dark = when (AppSettings.themeMode) {
                ThemeMode.DARK, ThemeMode.BLACK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            // dev build 15 (WP2): buttons named as on the controller in hand
            androidx.compose.runtime.CompositionLocalProvider(app.wayfinder.ui.LocalPadLook provides ButtonNames.handLook) {
                ThorGlassTheme(dark = dark) { CompanionScreen(pkg.value) { finish() } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PKG)?.let { pkg.value = it }
        takes = intent.getBooleanExtra(EXTRA_TAKES, false)
    }

    /** 1.5-beta3 dfix (GSL-040): opened by the user ("Open it now", [EXTRA_TAKES]): the controller comes here while it is in
     *  front, as for the Hub, and goes back when it is left. Opened from the bottom Hub, the Hub's stop gave it back to the lock
     *  (the top launcher) and AYN's lock came back on: the Guide couldn't be driven nor typed in. Opened beside a game on its
     *  own, it never takes it (the game keeps it). Main thread. */
    private var takes = false

    override fun onResume() {
        super.onResume()
        @Suppress("DEPRECATION") val d = window?.peekDecorView()?.display?.displayId ?: windowManager.defaultDisplay.displayId
        if (takes) ForegroundAppService.hubShown(d, System.identityHashCode(this))
    }

    /** 1.5-beta4 (fix round, K2): its notes field's screen, for Wayfinder Keyboard ([OwnWindows]). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        OwnWindows.focus(this, hasFocus)
    }

    /** b18p (GitHub #108): out of sight (closed, another app over it) — what the guide's sites set is written to disk. */
    override fun onStop() {
        super.onStop()
        GuideCache.keepCookies()
        // dfix (GSL-040): token-guarded, a no-op unless this window holds the controller (a Hub shown since took it over)
        ForegroundAppService.hubHidden(System.identityHashCode(this))
        // the Hub left open on the other screen is the Hub again for the service (its mark: the counter off over it)
        if (takes) MainActivity.announceHub()
    }

    companion object {
        const val EXTRA_PKG = "pkg"
        /** 1.5-beta3 dfix (GSL-040): a boolean extra, true = asked by the user: it takes the controller ([takes]). */
        const val EXTRA_TAKES = "takes"

        fun intent(ctx: Context, pkg: String): Intent = Intent(ctx, CompanionActivity::class.java)
            .putExtra(EXTRA_PKG, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

/** dfix2 (F5, R23b / R23c): where the controller is after a Guide opens. Starting an activity on a screen makes it Android's
 *  focused one. Pure (Dfix2LockFocusTest). */
internal object GuideRules {
    /** The hand-back waits this long after the start, so the focus read sees the Guide's screen in front. */
    const val SETTLE_MS = 150L

    /** The controller goes back to its screen [controller] after a Guide opened on [guideOn]. Not for a Guide that takes it
     *  ([takes]: "Open it now"), nor on the Guide's own screen. Not while AYN's top lock is armed ([aynTopLock]) with the
     *  controller on top: it routes the buttons to the top whatever Android's focus (the game kept the D-pad in R23b / R23c),
     *  and the focus probe there would take the game's window focus for a moment (#102 d), as [ForegroundAppService]
     *  HomeSteps.handBack says. Only where the real focus can be read ([canRead]): else a blind probe on the game. With no lock
     *  ("Follows your touch") the Guide beside a game took the buttons from it.
     *  dfix2 review: only for the Guide that opens by itself as the game arrives ([auto]): the hand-back's probe takes the
     *  game's window focus for a moment, which a Wine game reads as an alt-tab (#102 d). Harmless while the game is just
     *  coming up; a "Full page" asked mid-game never probes the game's screen, and there the Guide keeps the buttons until a
     *  touch on the game, as before this round. */
    fun handBack(takes: Boolean, auto: Boolean, guideOn: Int, controller: Int, aynTopLock: Boolean, canRead: Boolean): Boolean =
        !takes && auto && canRead && controller != guideOn && !(aynTopLock && controller == android.view.Display.DEFAULT_DISPLAY)
}

/** Per-game pinned page + notes (prefs "thor_companion"). The key is the app — or, inside an
 *  emulator, the running game ("pkg#game", from [GameProfiles]): each game its own page and notes
 *  (1.2; before, every game of one emulator shared them). */
object CompanionStore {
    /** Where [pkg]'s page and notes live right now: the detected game inside it, else the app. */
    fun keyFor(pkg: String): String = GameProfiles.runningIn(pkg)?.let { GameProfiles.key(pkg, it.game) } ?: pkg
    /** What to search for: the detected game's title, else the app's name. */
    fun titleFor(ctx: Context, pkg: String): String =
        GameProfiles.runningIn(pkg)?.title?.takeIf { it.isNotBlank() } ?: label(ctx, pkg)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_companion", Context.MODE_PRIVATE)
    fun url(ctx: Context, pkg: String): String? = prefs(ctx).getString("url:$pkg", null)
    fun pin(ctx: Context, pkg: String, url: String?) = prefs(ctx).edit().putString("url:$pkg", url).apply()
    fun notes(ctx: Context, pkg: String): String = prefs(ctx).getString("notes:$pkg", "").orEmpty()
    fun saveNotes(ctx: Context, pkg: String, text: String) = prefs(ctx).edit().putString("notes:$pkg", text).apply()

    fun label(ctx: Context, pkg: String): String = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** What the Guide searches for when nothing is pinned: the game's name and "guide" (b19, GitHub #108: it added "map",
     *  and many games have none; the search box on the page takes any other word). */
    internal fun searchQuery(game: String): String = "$game guide"
    fun searchUrl(game: String): String = "https://duckduckgo.com/?q=" + Uri.encode(searchQuery(game))
}

@Composable
private fun CompanionScreen(pkg: String, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val g = LocalGlass.current
    // the game inside an emulator, else the app — asked for when unknown (Wayfinder restarted mid-game:
    // the search said "Azahar map guide" instead of the game's name)
    var key by remember(pkg) { mutableStateOf(CompanionStore.keyFor(pkg)) }
    var game by remember(pkg) { mutableStateOf(CompanionStore.titleFor(ctx, pkg)) }
    LaunchedEffect(pkg) {
        if (key != pkg) return@LaunchedEffect
        GameProfiles.ask(pkg)   // the root helper answers in about a second
        repeat(10) {
            delay(400)
            val k = CompanionStore.keyFor(pkg)
            if (k != key) { key = k; game = CompanionStore.titleFor(ctx, pkg); return@LaunchedEffect }
        }
    }
    var tab by remember { mutableStateOf(0) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var pinned by remember(key) { mutableStateOf(CompanionStore.url(ctx, key)) }
    GlassScreen(span = app.wayfinder.ui.AuroraSpan.BOTTOM) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(game, color = g.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    modifier = Modifier.weight(1f).padding(start = 6.dp))
                BarButton(if (tab == 0) "● Guide" else "Guide") { tab = 0 }
                BarButton(if (tab == 1) "● Notes" else "Notes") { tab = 1 }
                if (tab == 0) {
                    BarButton("‹") { web?.let { if (it.canGoBack()) it.goBack() } }
                    val offline = GuideCache.isOffline(web)
                    BarButton(if (pinned != null && (pinned == web?.url || offline)) "📌 Pinned" else "📌 Pin") {
                        val w = web ?: return@BarButton
                        if (offline) return@BarButton   // the saved copy is showing: it IS the pinned page
                        val u = w.url ?: return@BarButton
                        val next = if (pinned == u) null else u
                        CompanionStore.pin(ctx, key, next); pinned = next
                        // pinned → an offline copy now (1.2); unpinned → the copy goes
                        if (next != null) GuideCache.save(ctx, key, w) else GuideCache.drop(ctx, key)
                    }
                }
                BarButton("×") { onClose() }
            }
            // a new WebView per game: the companion is reused when the game changes, and the old
            // one kept showing (and pinning) the previous game's page (review 2026-09-25)
            if (tab == 0) androidx.compose.runtime.key(key) { GuidePage(key, game, pinned) { web = it } }
            else NotesPage(key)
        }
    }
}

@Composable
private fun BarButton(text: String, onClick: () -> Unit) {
    FocusableGlass(onClick = onClick, radius = Radii.Control) {
        Text(text, color = LocalGlass.current.textPrimary, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GuidePage(pkg: String, game: String, pinned: String?, onWeb: (WebView) -> Unit) {
    val start = remember(pkg) { pinned ?: CompanionStore.searchUrl(game) }
    var failed by remember(pkg) { mutableStateOf(false) }
    var webRef by remember(pkg) { mutableStateOf<WebView?>(null) }
    val g = LocalGlass.current
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(Radii.Row))) {
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // the pinned page's offline copy, fallbacks and "can't load" (1.2, GuideCache)
                    GuideCache.setup(this, c, pkg, pinned, start) { failed = it }
                    webRef = this
                    onWeb(this)
                }
            },
            // b18p (GitHub #108): its cookies kept, then freed (Notes, another game, the page closed — it was never destroyed)
            onRelease = { GuideCache.release(it) },
            modifier = Modifier.fillMaxSize(),
        )
        if (failed) Column(Modifier.fillMaxSize().background(g.surfaceSolid).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.CenterVertically),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Text("The guide page couldn't load", color = g.textPrimary, style = MaterialTheme.typography.titleMedium)
            // b3y (T27): airplane mode says so (it asked to check the Wi-Fi); read when the failure shows
            val c = androidx.compose.ui.platform.LocalContext.current
            val airplane = remember(failed) { GuideWords.airplaneOn(c) }
            Text(GuideWords.couldNotLoad(airplane, offline = true), color = g.textSecondary, style = MaterialTheme.typography.bodyMedium)
            BarButton("Retry") { failed = false; webRef?.reload() }
        }
    }
}

@Composable
private fun NotesPage(pkg: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val g = LocalGlass.current
    var text by remember(pkg) { mutableStateOf(CompanionStore.notes(ctx, pkg)) }
    // saved as typed (apply() writes in the background): a 400 ms delay lost the last keystrokes
    // when the companion closed or the tab changed (review 2026-09-25)
    GlassPanel(Modifier.fillMaxSize(), radius = Radii.Row) {
        Box(Modifier.fillMaxSize().padding(14.dp)) {
            // the D-pad passes over it; A (or a tap) starts typing (QA2) — dev build 16 (theme F): named as the hand's confirm
            app.wayfinder.ui.ControllerTextField(text, { text = it; CompanionStore.saveNotes(ctx, pkg, it) }, Modifier.fillMaxSize(),
                textStyle = TextStyle(color = g.textPrimary, fontSize = 17.sp), singleLine = false,
                // b3y (T27): no game detected (RetroArch's menu): the app's notes
                placeholder = GuideWords.notesPlaceholder(GameProfiles.isGame(pkg), Say.menu(ThorButton.A)),
                // b19 (device pass d3): notes are sentences, so the keyboard starts each one with a capital (the search boxes
                // stay as they are)
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences))
        }
    }
}

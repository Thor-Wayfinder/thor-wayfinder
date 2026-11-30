package app.wayfinder

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-game profiles: Mario Kart and Zelda in the same Dolphin,
 * each with its own controls. A game profile holds what the controls page edits — face buttons
 * and the remap (buttons, gyro, macros, chords); everything else stays per app. It's stored under
 * `<pkg>#<game-id>` (the id from [GameDetector]); a game without one uses its app's profile.
 */
data class GameProfile(
    val title: String, val face: FaceStyle? = null, val remap: PadRemap? = null,
    // round 8 (2026-09-25): a game can also have its own performance, fan, refresh rate and stick
    // lights (null = its app's, else the user's) — edited in Game controls, or kept from the panel
    val perf: PerfMode? = null, val fan: FanMode? = null, val hz: Int? = null,
    val lights: app.wayfinder.lights.LightProfile? = null,
    /** 1.3 (GitHub #25): the bottom screen while this game is on top, and its frame-rate counter
     *  (null = its app's, else the usual). */
    val second: SecondScreenPolicy? = null,
    val fps: Boolean? = null,
    /** Controllers: player 1 while this game runs — true a connected controller, false the
     *  Thor, null = its app's choice. */
    val extFirst: Boolean? = null,
) {
    fun toJson(): String = JSONObject().put("title", title)
        .apply { face?.let { put("face", it.name) } }
        .apply { remap?.takeIf { !it.isEmpty }?.let { put("remap", it.toJson()) } }
        .apply { perf?.let { put("perf", it.name) }; fan?.let { put("fan", it.name) }; hz?.let { put("hz", it) } }
        .apply { lights?.let { put("lights", it.toJson()) } }
        .apply { second?.let { put("second", it.name) }; fps?.let { put("fps", it) } }
        .apply { extFirst?.let { put("extFirst", it) } }.toString()
    companion object {
        fun fromJson(s: String): GameProfile? = runCatching {
            val o = JSONObject(s)
            GameProfile(o.getString("title"), FaceStyle.parse(o.optString("face")),
                PadRemap.fromJson(o.optJSONObject("remap")),
                runCatching { PerfMode.valueOf(o.optString("perf")) }.getOrNull(),
                runCatching { FanMode.valueOf(o.optString("fan")) }.getOrNull(),
                o.optInt("hz", 0).takeIf { it == 60 || it == 120 },
                app.wayfinder.lights.LightProfile.fromJson(o.optJSONObject("lights")),
                runCatching { SecondScreenPolicy.valueOf(o.optString("second")) }.getOrNull()?.takeIf { it != SecondScreenPolicy.DEFAULT },
                if (o.has("fps")) o.optBoolean("fps") else null,
                if (o.has("extFirst")) o.optBoolean("extFirst") else null)
        }.getOrNull()
    }
}

object GameProfiles {
    private const val TAG = "ThorGames"
    private var prefs: SharedPreferences? = null
    private val cache = ConcurrentHashMap<String, GameProfile>()

    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = ctx.applicationContext.getSharedPreferences("thor_games", Context.MODE_PRIVATE).also { p ->
            p.all.forEach { (k, v) -> (v as? String)?.let { GameProfile.fromJson(it) }?.let { cache[k] = it } }
        }
    }

    fun key(pkg: String, game: String) = "$pkg#$game"
    fun isGame(key: String) = '#' in key
    fun pkgOf(key: String) = key.substringBefore('@').substringBefore('#')   // (a controller's own: "<key>@<controller>")
    fun get(key: String): GameProfile? = cache[key]
    /** This app's game profiles: key → profile. */
    fun forApp(pkg: String): List<Pair<String, GameProfile>> = cache.entries.filter { pkgOf(it.key) == pkg }
        .map { it.key to it.value }.sortedBy { it.second.title.lowercase() }

    fun set(key: String, p: GameProfile) {
        dropped.remove(key)
        cache[key] = p
        prefs?.edit()?.putString(key, p.toJson())?.apply()
        AppConfigStore.version.intValue++
    }
    fun remove(key: String) {
        cache.remove(key); prefs?.edit()?.remove(key)?.apply()
        AppConfigStore.version.intValue++
    }
    /** 1.3: [key]'s profile has nothing of its own left (its app's controls, no settings): removed. dev build 16 (WP4): a
     *  controller's own controls for the game no longer keep it — they play without it (the running game, X7), and a plain
     *  copy kept alive would freeze the Thor's controls for that game at the copy (its app's changes stop reaching it). */
    fun removeIfPlain(key: String, keepForPage: Boolean = false) {
        val p = cache[key] ?: return
        if (!plain(p, AppConfigStore.get(pkgOf(key)))) return
        if (keepForPage) dropped[key] = p
        remove(key)
    }
    /** Pure (B3yPassTest): [p] has nothing of its own beside its app's [a] (its app's controls and face, no setting). */
    fun plain(p: GameProfile, a: AppConfig): Boolean {
        fun r(x: PadRemap?) = x?.takeIf { !it.isEmpty }
        return p.perf == null && p.fan == null && p.hz == null && p.lights == null && p.second == null && p.fps == null && p.extFirst == null &&
            p.face == a.face && r(p.remap) == r(a.remap)
    }
    /** 1.5-beta3 b3y (T29, O-R4-2): a game profile Changes left plain goes at once ([removeIfPlain] with keepForPage), so its
     *  app's tile no longer says "1 game set up". The page still open on it reads it from here ([Profiles.get]) and a next
     *  change brings it back ([revive]): its edits are never lost (the b18i trap). Memory only; a [set] clears it. */
    private val dropped = ConcurrentHashMap<String, GameProfile>()
    fun dropped(key: String): GameProfile? = dropped[key]
    /** b3z (O-Y1): [key]'s profile for a page open on it: the saved one, else the one Changes just left plain ([dropped]). */
    fun forPage(key: String): GameProfile? = get(key) ?: dropped(key)
    fun revive(key: String): GameProfile? = dropped.remove(key)?.also { set(key, it) }
    /** 1.4: game profiles with nothing of their own (an untouched copy left when Game controls closed by a crash or
     *  an update) — removed at service start. */
    fun dropPlain() { cache.keys.toList().forEach { removeIfPlain(it) } }

    /** A new game profile: starts as a copy of its app's controls. */
    fun create(pkg: String, game: String, title: String): String {
        val k = key(pkg, game)
        if (!cache.containsKey(k)) AppConfigStore.get(pkg).let { set(k, GameProfile(title, it.face, it.remap)) }
        return k
    }

    // ── what's running (the root helper's answers to "D <pkg>") ──
    data class Running(val pkg: String, val game: String, val title: String)
    /** What each app runs, one entry per app: asking about another app (the quick panel's, a second
     *  app with game profiles) used to clear the one slot — a game on the other screen lost its own
     *  performance / Hz / lights while still playing (review 2026-09-25). Cleared by that app's own
     *  "no game" answer, or when it leaves the screens ([forgetExcept]). */
    private val running = ConcurrentHashMap<String, Running>()

    fun onDetected(pkg: String, game: String?, title: String?) {
        val r = if (game != null && title != null) Running(pkg, game, title) else null
        // dev build 15 (C5): a game starting — the player order may still change before it takes its controllers.
        // Review C-APP-1: not the same game seen again after its app left the screen (Home and back) — [starts]
        // outlives [forgetExcept]; the helper's own "no game" answer ends it (before the early return below)
        if (starts.onAnswer(pkg, r?.game)) startedAt[pkg] = android.os.SystemClock.uptimeMillis()
        val before = running[pkg]
        if (r == before) return
        if (r == null) running.remove(pkg) else running[pkg] = r
        Log.i(TAG, "running: ${r ?: "no game in $pkg"}")
        AppConfigStore.version.intValue++      // the controls page shows / offers the game
        ForegroundAppService.gameChanged()     // its own performance / Hz / lights, if any
    }
    /** Ask the helper which game [pkg] runs (the service's tick: on a switch, then now and then). */
    fun ask(pkg: String?) {
        if (pkg == null) return
        InputMonitor.send("D $pkg")
    }
    /** Apps no longer on a screen: whatever they ran is over. */
    fun forgetExcept(onScreens: Set<String>) {
        val gone = running.keys.filter { it !in onScreens }
        if (gone.isNotEmpty()) { gone.forEach { running.remove(it) }; AppConfigStore.version.intValue++ }
    }
    private val startedAt = ConcurrentHashMap<String, Long>()
    private val starts = GameStarts()
    /** When a game was last detected starting in [pkg] (uptime ms; 0 = never). */
    fun gameStartedAt(pkg: String): Long = startedAt[pkg] ?: 0L
    /** The detected game of [pkg], if it's running now. */
    fun runningIn(pkg: String): Running? = running[pkg]
    /** The profile the controls use for [pkg]: its game's, if the game has one, else the app's. */
    fun activeKey(pkg: String): String = runningIn(pkg)?.let { key(pkg, it.game) }?.takeIf { cache.containsKey(it) } ?: pkg
    /** dev build 16 (WP4, X7): the game running in [pkg] ("pkg#id"), whether the Thor has a profile for it or not — else
     *  [pkg]. What connected controllers' own controls are looked up by ([PadControls]). */
    fun runningKey(pkg: String): String = runningIn(pkg)?.let { key(pkg, it.game) } ?: pkg

    /** What applies to [pkg] now: each of its running game's own settings, else the app's. */
    fun effective(pkg: String): AppConfig {
        val app = AppConfigStore.get(pkg)
        val g = runningIn(pkg)?.let { cache[key(pkg, it.game)] } ?: return app
        return app.copy(perf = g.perf ?: app.perf, fan = g.fan ?: app.fan, hz = g.hz ?: app.hz, lights = g.lights ?: app.lights,
            second = g.second ?: app.second, fps = g.fps ?: app.fps)
    }
}

/** The controls page edits an app's profile or a game's (same fields: face + remap). */
object Profiles {
    fun get(key: String): AppConfig =
        if (PadProfiles.isPad(key)) PadProfiles.get(key)            // a connected controller's own controls
        else if (GameProfiles.isGame(key)) (GameProfiles.get(key) ?: GameProfiles.dropped(key))?.let {   // b3y (T29)
            AppConfig(face = it.face, remap = it.remap, perf = it.perf, fan = it.fan, hz = it.hz, lights = it.lights,
                second = it.second ?: SecondScreenPolicy.DEFAULT, fps = it.fps)
        } ?: AppConfig()
        else AppConfigStore.get(key)
    fun update(key: String, change: (AppConfig) -> AppConfig) {
        if (PadProfiles.isPad(key)) { PadProfiles.update(key, change); return }
        // dev build 16 (WP4): the Thor's controls never carry a controller's parts (wfpad would refuse the whole profile)
        fun thor(c: AppConfig) = c.remap?.let { r -> c.copy(remap = r.forThor().takeIf { !it.isEmpty }) } ?: c
        if (!GameProfiles.isGame(key)) { AppConfigStore.update(key) { thor(change(it)) }; return }
        val p = GameProfiles.get(key) ?: GameProfiles.revive(key) ?: return   // b3y (T29): one Changes just left plain comes back
        val c = thor(change(get(key)))
        GameProfiles.set(key, p.copy(face = c.face, remap = c.remap, perf = c.perf, fan = c.fan, hz = c.hz, lights = c.lights,
            second = c.second.takeIf { it != SecondScreenPolicy.DEFAULT }, fps = c.fps))
    }
}

/** Review C-APP-1 (dev build 15, C5): which of the helper's "D" answers are a game STARTING in an app — the game it
 *  last answered for that app, kept when the app leaves the screen (the order card's "a game just started" window must
 *  not open again when Eden comes back from Home with the same game running). The helper's "no game" answer for that
 *  app forgets it: that game started again later is a start. Pure (JVM unit test). */
internal class GameStarts {
    private val last = ConcurrentHashMap<String, String>()
    /** [game] null = "no game in [pkg]". True = a game started in [pkg]. */
    fun onAnswer(pkg: String, game: String?): Boolean {
        if (game == null) { last.remove(pkg); return false }
        return last.put(pkg, game) != game
    }
}

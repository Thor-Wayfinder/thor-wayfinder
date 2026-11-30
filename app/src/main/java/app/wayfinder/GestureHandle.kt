package app.wayfinder

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 1.5-beta3 (2026-11-27): "Keep the navigation bar hidden" also hides the gesture bar, the
 * small white bar at the bottom of the screens. No switch of its own.
 *
 * Platform facts: with gesture navigation (`navigation_mode` 2) and AYN's
 * `hide_nav_bar` 1 the navigation bar window is hidden, but SystemUI still shows its SecondaryHomeHandle window at times.
 * Its colour is SystemUI's `navigation_bar_home_handle_light_color` / `_dark_color`. Two overlays fabricated as root make
 * both colours clear (they are owned by com.android.shell: root's `cmd` runs as the shell there). SystemUI reads the colour
 * only when it builds the bar: enabling alone, a sleep / wake or `hide_nav_bar` 0 then 1 change nothing on screen; only a
 * SystemUI restart (or a restart of the Thor) does. So the bar goes at once only when the user turns the switch in the
 * Hub (SystemUI restarted: "the screens may flicker once"); set by the service on its own, with the user's agreement (a
 * backup restored, AYN's setting or gestures changed) it takes effect at the next restart of the Thor.
 *
 * Wanted = the switch on, the user's agreement, `hide_nav_bar` 1 and gestures. Anything else turns both overlays off, so a
 * navigation bar that shows has its gesture bar again. Overlays already in the wanted state (the device experiment left
 * them on) are left alone. Every root call runs on [worker], through [PServiceBridge], never on the main thread; nothing
 * without root.
 *
 * dfix3b (2026-11-27: "only after turning it on with a warning popup"): the agreement is `nav_handle_ok`
 * ([AppSettings.navHandleOk], absent = false), set only by the Hub's card when the user turns the switch on and picks
 * "Hide both bars" in its popup ("Only the navigation bar" sets it false). b3q review: the user's Off does NOT clear it;
 * [sync] does, once the switch is off and every disable was answered ([offDone]), so an Off that root did not answer is
 * tried again by the service's own look, as dfix3 did (P2). A full restore keeps this Thor's value, never the backup's
 * ([BackupRules.keptOnRestore], P1). Without it the service's own look does NOTHING ([acts]):
 * no overlay made, enabled or disabled, no root call at all. So a switch that was already on (the default, an update)
 * changes nothing until the user turns it off and on again, and overlays with our exact names the user never agreed to
 * here (the device experiment on the owner's Thor, or a test build that made them on its own) stay as they are until the user
 * turns the switch: his bar stays hidden, and his Off still turns them off (the user's own sync always acts).
 */
object GestureHandle {
    /** `Settings.Secure.navigation_mode` for gestures (0 = three buttons, 1 = two buttons). */
    const val NAV_GESTURAL = 2
    const val TARGET = "com.android.systemui"
    /** The owner of an overlay fabricated by root's `cmd` on this Thor (device experiment, 2026-11-27). */
    const val OWNER = "com.android.shell"
    /** `TypedValue.TYPE_INT_COLOR_ARGB8`, and the clear colour. */
    const val COLOR_TYPE = "0x1c"
    const val CLEAR = "0x00000000"
    /** How often the service looks again on its own (an app change or the screens on): a change waits for a restart anyway. */
    const val CHECK_MS = 60_000L
    /** A switch turned on and off quickly restarts SystemUI once, for the last value. */
    const val SETTLE_MS = 1_500L

    enum class Part(val overlay: String, val res: String) {
        LIGHT("wf_handle_light", "$TARGET:color/navigation_bar_home_handle_light_color"),
        DARK("wf_handle_dark", "$TARGET:color/navigation_bar_home_handle_dark_color");
        val id get() = "$OWNER:$overlay"
    }

    /** An overlay as `cmd overlay list` shows it: absent, `[ ]`, `[x]`, or `---` (dfix3 review: Android can't apply it now,
     *  for example after a system update; its enabled state is not shown). */
    enum class Has { MISSING, OFF, ON, NOT_READY }

    class Seen(val hideNavBar: Int?, val navMode: Int?, val parts: Map<Part, Has>)

    /** One line: AYN's setting, the navigation mode, then our overlays' lines of `cmd overlay list` (pservice returns
     *  only a command's first line, so the list is joined). */
    const val PROBE = "printf '%s %s ' \$(settings get global hide_nav_bar) \$(settings get secure navigation_mode); " +
        "cmd overlay list $TARGET | grep 'wf_handle_' | tr '\\n' ' '; echo"

    /** SystemUI's restart: Android starts it again by itself in a few seconds. */
    const val RESTART = "p=\$(pidof $TARGET) && kill \$p"

    /** [agreed] = [AppSettings.navHandleOk]: the user picked "Hide both bars" in the card's popup (dfix3b). */
    fun wanted(switchOn: Boolean, agreed: Boolean, hideNavBar: Int?, navMode: Int?): Boolean =
        switchOn && agreed && hideNavBar == 1 && navMode == NAV_GESTURAL

    /** Whether a sync may touch the overlays at all (dfix3b): the user's own switch always (on with or without the gesture
     *  bar, or off: as built), the service's own look only with the agreement. Without it, nothing: not even a disable of
     *  overlays with our names that are already there (left as they are until the user acts). */
    fun acts(fromUser: Boolean, agreed: Boolean): Boolean = fromUser || agreed

    private val listed = Regex("(\\[x]|\\[ ]|---)\\s+" + Regex.escape(OWNER) + ":(wf_handle_light|wf_handle_dark)\\b")

    /** [PROBE]'s line; null when root gave nothing back (then nothing is done). */
    fun parse(line: String?): Seen? {
        val t = line?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val words = t.split(Regex("\\s+"))
        val parts = Part.values().associateWith { Has.MISSING }.toMutableMap()
        for (m in listed.findAll(t)) {
            val p = Part.values().first { it.overlay == m.groupValues[2] }
            parts[p] = when (m.groupValues[1]) { "[x]" -> Has.ON; "---" -> Has.NOT_READY; else -> Has.OFF }
        }
        return Seen(words.getOrNull(0)?.toIntOrNull(), words.getOrNull(1)?.toIntOrNull(), parts)
    }

    fun fabricate(p: Part) = "cmd overlay fabricate --target $TARGET --name ${p.overlay} ${p.res} $COLOR_TYPE $CLEAR"
    fun enable(p: Part) = "cmd overlay enable ${p.id}"
    fun disable(p: Part) = "cmd overlay disable ${p.id}"
    fun lookup(p: Part) = "cmd overlay lookup $TARGET ${p.res}"

    /** What to run so the overlays match [want]: nothing already right is done again. One Android can't apply (`---`) is
     *  turned off when not wanted and left alone when wanted (no enable again every [CHECK_MS]). */
    fun commands(want: Boolean, parts: Map<Part, Has>): List<String> = Part.values().flatMap { p ->
        val has = parts[p] ?: Has.MISSING
        when {
            want && has == Has.MISSING -> listOf(fabricate(p), enable(p))
            want && has == Has.OFF -> listOf(enable(p))
            !want && (has == Has.ON || has == Has.NOT_READY) -> listOf(disable(p))
            else -> emptyList()
        }
    }

    /** SystemUI restarts only for the user's own switch in the Hub, never on the service's own: when the bar should be
     *  hidden (an overlay turned on by the service earlier waits for that), when it changed an overlay, or when one of
     *  ours exists at all (dfix3 review: SystemUI may still draw the clear colour of an overlay the service turned off
     *  silently, so turning the switch off brings the bar back even when this sync had nothing left to change). Only when
     *  none was ever made and none is wanted, nothing of ours can be on screen: no restart. b3q review (P3): that last
     *  "exists at all" needs [wasAgreed], the agreement as it was before the user's toggle (or any toggle it replaced):
     *  only with it can the service have turned one off silently. Never agreed since SystemUI last restarted (an Off over
     *  overlays left off, "Only the navigation bar", "Hide both bars" with AYN's setting off): no restart, no flicker the
     *  card or the help does not announce. */
    fun restartSystemUi(fromUser: Boolean, wasAgreed: Boolean, want: Boolean, cmds: List<String>, parts: Map<Part, Has>): Boolean =
        fromUser && (want || cmds.isNotEmpty() || (wasAgreed && parts.values.any { it != Has.MISSING }))

    /** b3q review (P2): the switch is off and root answered every command of this sync ([answered] of [cmds]): both are
     *  off, nothing left to watch ([cleanWhileOff]) and the agreement ends. A command root did not answer = tried again by
     *  the service's own look a minute later (with the agreement), never left hidden with the switch off. */
    fun offDone(switchOn: Boolean, cmds: Int, answered: Int): Boolean = !switchOn && answered == cmds

    /** Whether the service's own look runs now: only with the user's agreement (dfix3b, [acts]), at most every [CHECK_MS],
     *  only with root, not while the switch is off and the last look left both off, and never while the user's switch waits
     *  its [SETTLE_MS] (dfix3 review: the service's look would apply the user's change silently, with no SystemUI restart,
     *  just before the user's own sync). */
    fun pokeRuns(now: Long, lastCheck: Long, rootCached: Boolean, switchOn: Boolean, agreed: Boolean, cleanWhileOff: Boolean,
                 userPending: Boolean): Boolean =
        acts(fromUser = false, agreed = agreed) && !userPending && (lastCheck == 0L || now - lastCheck >= CHECK_MS) && rootCached &&
            !(!switchOn && cleanWhileOff)

    // ── runtime: off the main thread ─────────────────────────────────────

    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "wf-gesture-bar").apply { isDaemon = true } }
    @Volatile private var lastCheck = 0L
    /** The switch is off and both overlays are off: nothing to watch until the switch turns on. */
    @Volatile private var cleanWhileOff = false
    private val toggles = AtomicLong()
    /** The user's switch was turned and its sync has not run yet ([pokeRuns] waits for it). */
    private val userPending = AtomicBoolean(false)
    /** `---` said once per service start (it is looked at again every [CHECK_MS]). */
    @Volatile private var notReadySaid = false
    /** [switched]'s `wasAgreed`, ORed over the toggles a pending sync replaces; taken by the sync that runs. */
    private val agreedBefore = AtomicBoolean(false)
    /** The agreement is written on the main thread, like the card's own writes. */
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /** From [NavBarGuard.poke] (an app change, the screens on): at most every [CHECK_MS], only with root. */
    fun poke() {
        val now = android.os.SystemClock.uptimeMillis()
        if (!pokeRuns(now, lastCheck, PServiceBridge.cachedAvailable(), AppSettings.navGuard, AppSettings.navHandleOk, cleanWhileOff,
                userPending.get())) return
        lastCheck = now
        worker.execute { sync(fromUser = false) }
    }

    /** The card's switch turned by the user (Hub.kt NavBarCard, after its popup when turned on): applied a moment later,
     *  with SystemUI's restart. [wasAgreed] = [AppSettings.navHandleOk] read before the card changed anything (b3q P3). */
    fun switched(wasAgreed: Boolean) {
        if (wasAgreed) agreedBefore.set(true)
        val gen = toggles.incrementAndGet()
        userPending.set(true)
        worker.schedule({ if (gen == toggles.get()) try { sync(fromUser = true, wasAgreed = agreedBefore.getAndSet(false)) } finally { if (gen == toggles.get()) userPending.set(false) } }, SETTLE_MS, TimeUnit.MILLISECONDS)
    }

    private fun sync(fromUser: Boolean, wasAgreed: Boolean = false) {
        try {
            // dfix3b: no agreement and not the user's switch = no root call at all (overlays left as they are)
            val on = AppSettings.navGuard
            val ok = AppSettings.navHandleOk
            if (!acts(fromUser, ok)) return
            if (!PServiceBridge.isAvailable()) return
            val seen = parse(PServiceBridge.exec(PROBE)) ?: return
            val want = wanted(on, ok, seen.hideNavBar, seen.navMode)
            val cmds = commands(want, seen.parts)
            val answered = cmds.count { PServiceBridge.exec(it) != null }
            if (cmds.isNotEmpty()) android.util.Log.w("ThorNavBar", "gesture bar ${if (want) "hidden" else "shown"}: " +
                "${cmds.size} commands, colour now ${PServiceBridge.exec(lookup(Part.LIGHT))?.trim()}")
            if (want && !notReadySaid && seen.parts.values.any { it == Has.NOT_READY }) {
                notReadySaid = true
                android.util.Log.w("ThorNavBar", "gesture bar: Android can't apply our overlay now (---), left as it is")
            }
            if (restartSystemUi(fromUser, wasAgreed, want, cmds, seen.parts)) {
                android.util.Log.w("ThorNavBar", "gesture bar: SystemUI restarts so it shows the change")
                PServiceBridge.exec(RESTART)
            }
            val done = offDone(on, cmds.size, answered)
            cleanWhileOff = done
            // b3q (P2): the agreement ends only once the Off is done; not if the user turned it on again meanwhile
            if (done && ok) main.post { if (!AppSettings.navGuard) AppSettings.setNavHandleOkTo(false) }
        } catch (e: Exception) {
            android.util.Log.w("ThorNavBar", "gesture bar: ${e.message}")
        }
    }
}

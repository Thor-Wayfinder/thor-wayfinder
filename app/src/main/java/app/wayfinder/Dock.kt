package app.wayfinder

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * The Thor docked on a TV / monitor (an external display).
 *
 * - Controllers: a connected controller takes the Thor's place ([ExtPads] "E dock": its name, player 1, the Thor's
 *   own controller off) — an emulator set up for "Odin Controller" plays with it as it is. Undocked: all back.
 * - Screens: AYN's "turn off the screens when a monitor is plugged" (Settings.System `close_screen_when_output_video`)
 *   covers each built-in screen with a black window ("primaryScreenTopLayout") — the top one was seen staying lit. A
 *   few seconds after docking, a built-in screen that isn't covered has its PANEL powered off (SurfaceControl, as root:
 *   [DisplayPowerTool]) — not covered: a TV mirroring that screen would show a cover too. Re-checked every 20 s (Android
 *   may power it on again); undocking powers it back on. What was found is logged.
 * - 1.5-beta3 b3zb (GitHub #153, 2026-11-29): which screens go off is the user's [DockScreens] (Screens' With a TV
 *   plugged in). Both (the default) is the above, AYN's option deciding. Bottom: the top stays lit. Top: the top's panel is
 *   powered off and the bottom stays lit beside the TV (the layout keeps two screens); AYN's option is held at "0" for it
 *   ([ScreenRules.holdsAyn]) and its cover, if already up, lifted (b3zc: once per dock or new choice); AYN's "1" comes back
 *   about 1 s after undocking (b3zc), at a restart undocked, and when the choice changes.
 */
object Dock {
    private const val TAG = "ThorDock"
    @Volatile var docked = false
        private set
    /** 1.5-beta2 (GitHub #144, review R2): [docked] as Compose state (set with it, on the main thread: [update]). A screen that
     *  reads it is drawn again when a TV comes or goes: the keyboard's "Move" button stayed up, dead, after one was plugged. */
    private val dockedState = androidx.compose.runtime.mutableStateOf(false)
    val dockedForUi: Boolean get() = dockedState.value
    /** 1.5-beta4 (T4): what the last screens check turned off while docked ([ScreenRules.dockOff]; null: undocked or unread). */
    @Volatile private var offNow: ScreenRules.DockOff? = null
    /** 1.5-beta4 (T4): the top screen is lit as far as Dock knows: undocked, the fake dock (debug builds: it never powers the top
     *  off), or docked with a check that leaves the top on. Docked and not read yet: dark (the safe side, as [leftLit]). */
    fun topLit(): Boolean = !docked || fakeDock() || offNow?.top == false
    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())
    /** Built-in screens whose panel Wayfinder powered off because docking left them lit: display id → physical id. */
    private val ourOff = java.util.concurrent.ConcurrentHashMap<Int, String>()
    /** [ourOff] kept across an app restart (an update while docked): a panel it turned off is turned on again. */
    private fun saveOff(a: Context) = runCatching {
        a.getSharedPreferences("dock", Context.MODE_PRIVATE).edit()
            .putStringSet("off", ourOff.map { "${it.key}:${it.value}" }.toSet()).apply()
    }
    private fun leftover(a: Context) {
        // GitHub #153: AYN's screens-off option, held at "0" by Wayfinder before it restarted, back when undocked (docked, the
        // checks give it back if the choice no longer holds it)
        if (!docked) Thread { giveAynBack(a) }.apply { isDaemon = true }.start()
        val kept = runCatching { a.getSharedPreferences("dock", Context.MODE_PRIVATE).getStringSet("off", null) }.getOrNull() ?: return
        for (e in kept) { val id = e.substringBefore(':').toIntOrNull() ?: continue; ourOff[id] = e.substringAfter(':') }
        if (ourOff.isEmpty()) return
        Log.w(TAG, "screens: ${ourOff.keys} were turned off by Wayfinder before it restarted")
        if (!docked) wakeOurs(a)                                        // undocked meanwhile: on again now
    }
    /** …or blanked (the second screen): [DockBlanks], what Dock blanked ([ourBlanks]) and which of those blanks is still up. */
    private val dockBlanks = DockBlanks()
    private val ourBlanks: Set<Int> get() = dockBlanks.ours
    /** 1.5-beta3 (decision 3, SCR-083 / SCR-219): Dock's blank is still up on [id] (the service's bottom screen,
     *  [ForegroundAppService.secondDisplayId]); [blankedNow]: the blanker's own word. The bottom-screen actions leave it
     *  alone, since the 20 s re-check never blanks a screen of [ourBlanks] again. Undocked: never ([DockBlankRules]). */
    fun holdsBlank(id: Int?, blankedNow: (Int) -> Boolean): Boolean = dockBlanks.holds(docked, id, blankedNow)
    /** Final review (decision 3): a screen woke ([DisplayBlanker.onWoken]: a tap, the Hub, a swap, the end of Both screens
     *  dark…). If it was Dock's blank, that blank is gone: a later blank of the same screen (Bottom screen off / on, the
     *  idle timer) is the user's, never Dock's. Any thread. */
    fun blankWoken(id: Int) = dockBlanks.woken(id)

    /** An external monitor / dock: a TV or monitor as [ScreenRules.classify] counts it (its display type; the old name rule
     *  only when the type can't be read), the same rule as [Sleep] and the service's screens ([Screens]). GitHub #153: a public
     *  VIRTUAL display (scrcpy and the like) no longer counts as docked. Slice 7d-2: one display alone; [update] docks on
     *  [Screens.tvs], which also leaves out a plugged-in screen that is the second screen. */
    fun isExternal(d: android.view.Display): Boolean =
        // testing without a monitor (debug builds only): `setprop debug.wayfinder.fakedock 1` + Android's simulated
        // display (`settings put global overlay_display_devices 1280x720/240`) counts as one
        ScreenRules.classify(SecondDisplay.facts(d), fakeDock(), false, android.view.Display.DEFAULT_DISPLAY) == ScreenRules.Kind.EXTERNAL
    internal fun fakeDock(): Boolean = BuildConfig.DEBUG && runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "debug.wayfinder.fakedock") == "1"
    }.getOrDefault(false)

    /** GitHub #153: docked, the bottom panel stays lit beside the TV ([ScreenRules.dockBottomLit]: the user's [DockScreens], AYN's
     *  screens-off option, AYN's cover), so the device keeps its two screens. Worked out as soon as it docks, on its own thread,
     *  and again at each 20 s re-check; false until known and undocked (the safe side). A change asks the service to read the
     *  screens again. */
    @Volatile var leftLit = false
        private set
    /** The read in flight: a dock flap makes an earlier read moot. */
    private val litRead = java.util.concurrent.atomic.AtomicInteger()
    private fun readLeftLit(a: Context) {
        val n = litRead.incrementAndGet()
        Thread {
            val builtIn = panels(a)
            val choice = choiceOn(builtIn)
            val opt = aynOption(a, choice)
            val lit = ScreenRules.dockBottomLit(choice, opt, covered = if (choice == DockScreens.TOP) bottomCovered(builtIn) else false)
            main.post { if (docked && litRead.get() == n && lit != null) noteLeftLit(lit) }
        }.apply { isDaemon = true }.start()
    }
    /** Main thread. */
    private fun noteLeftLit(bottomLit: Boolean) {
        val lit = docked && bottomLit
        if (lit == leftLit) return
        leftLit = lit
        Log.w(TAG, "screens: " + (if (lit) "the bottom panel stays lit beside the TV" else "the bottom panel is off or unread"))
        ForegroundAppService.screensChanged()
    }

    private const val AYN_OPT = "close_screen_when_output_video"
    /** AYN's screens-off option as read now (null: unread), held at "0" first when [choice] wants it ([ScreenRules.holdsAyn]),
     *  given back when it no longer does. Its own thread. */
    private fun aynOption(a: Context, choice: DockScreens): String? {
        if (!ScreenRules.keepsAynOff(choice)) giveAynBack(a)
        val opt = PServiceBridge.exec("settings get system $AYN_OPT")?.trim()
        if (!ScreenRules.holdsAyn(choice, opt)) return opt
        // the mark first, then the write: a restart in between still gives "1" back ([leftover])
        aynHeld(a, true)
        if (PServiceBridge.exec("settings put system $AYN_OPT 0") == null) { aynHeld(a, false); return opt }
        Log.w(TAG, "screens: AYN's screens-off option held at 0 while the top screen is off (it was 1)")
        // review of 7d: undocked while this check ran (update()'s give-back may have gone by before this write): back once the
        // TV is gone long enough (b3zc)
        if (!docked) giveAynBackSoon(a)
        return "0"
    }
    /** The user's [DockScreens] on a device with a second panel of its own among [builtIn] ([panels]; the card asks it only
     *  there), else Both, the Thor's own way: a choice restored from a Thor's backup never turns a one-screen handheld's only
     *  screen off, nor holds AYN's option there. */
    private fun choiceOn(builtIn: List<Int>): DockScreens =
        if (builtIn.any { it != android.view.Display.DEFAULT_DISPLAY }) AppSettings.dockScreens else DockScreens.BOTH
    /** AYN's own "1" back (undocked, or a choice that doesn't turn the top off only). Only when Wayfinder holds it; the mark goes
     *  once the write went through. Its own thread. */
    private fun giveAynBack(a: Context) {
        if (!aynHeld(a)) return
        if (PServiceBridge.exec("settings put system $AYN_OPT 1") == null) { Log.w(TAG, "screens: AYN's screens-off option not given back yet"); return }
        aynHeld(a, false)
        Log.w(TAG, "screens: AYN's screens-off option given back (1)")
    }
    /** When the TV last went (uptime ms; 0: not in this run). 1.5 (GitHub #159): read by [AynModeWatch] (a grace after it). */
    @Volatile var undockedAt = 0L
        private set
    private val GIVE_BACK = Any()
    /** b3zc (the owner's calls 3): AYN's "1" back [ScreenRules.GIVE_BACK_MS] after the TV went ([ScreenRules.giveBackAt]), so AYN
     *  can't take it as if still docked and cover the bottom screen; skipped if docked again by then (the checks decide). The
     *  mark stays until the write went through: a Wayfinder that dies meanwhile gives it back at its next start ([leftover]).
     *  One pending at a time (the GIVE_BACK token). Any thread. */
    private fun giveAynBackSoon(a: Context) {
        main.post {
            main.removeCallbacksAndMessages(GIVE_BACK)
            main.postAtTime({ if (!docked) Thread { giveAynBack(a) }.apply { isDaemon = true }.start() }, GIVE_BACK,
                ScreenRules.giveBackAt(undockedAt, android.os.SystemClock.uptimeMillis()))
        }
    }
    /** Wayfinder holds AYN's option (kept across an app restart, in Dock's own file: never in a backup). */
    private fun aynHeld(a: Context): Boolean =
        runCatching { a.getSharedPreferences("dock", Context.MODE_PRIVATE).getBoolean("ayn_held", false) }.getOrDefault(false)
    private fun aynHeld(a: Context, on: Boolean) {
        runCatching { a.getSharedPreferences("dock", Context.MODE_PRIVATE).edit().putBoolean("ayn_held", on).commit() }
    }

    /** The device's own panels as [ScreenRules] counts them (a public virtual display is no panel: never blanked). */
    private fun panels(a: Context): List<Int> = a.getSystemService(DisplayManager::class.java).displays.filter {
        ScreenRules.classify(SecondDisplay.facts(it), fakeDock(), false, android.view.Display.DEFAULT_DISPLAY) == ScreenRules.Kind.BUILT_IN
    }.map { it.displayId }
    /** AYN's black cover on a bottom panel of [builtIn] now (`dumpsys window windows`, [ScreenRules.aynCovered]); null: the
     *  window list couldn't be read (not known, never "not covered"). */
    private fun bottomCovered(builtIn: List<Int>): Boolean? =
        PServiceBridge.exec("dumpsys window windows")?.let { ScreenRules.aynCovered(it) }?.let { c -> builtIn.any { it != 0 && it in c } }

    /** 1.5-beta3 b3zb (GitHub #153): the user picked another [DockScreens]. AYN's option goes back unless the new choice holds
     *  it, and the screens are checked now while docked (the 20 s loop goes on from there). Any thread. */
    fun choiceChanged() {
        val a = app ?: return
        main.post {
            if (!docked) { giveAynBackSoon(a); return@post }
            liftDue.set(true)                                           // b3zc: a new choice may lift AYN's cover once
            main.removeCallbacksAndMessages(RECHECK)
            checkScreens(a)
        }
    }

    /** Slice 7d-2 (GitHub #153): the user's [ExternalIs] changed: a plugged-in screen may be a TV now, or no longer one. Dock
     *  docks or undocks on it, and the service reads the screens again. Any thread. */
    fun externalChanged() {
        main.post { update() }
        ForegroundAppService.screensChanged()
    }

    fun start(ctx: Context) {
        if (app != null) { update(); return }
        val a = ctx.applicationContext
        app = a
        a.getSystemService(DisplayManager::class.java).registerDisplayListener(object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) { main.postDelayed({ update() }, 500) }
            override fun onDisplayRemoved(id: Int) { update() }
            override fun onDisplayChanged(id: Int) {}
        }, main)
        update()
        leftover(a)
    }

    private fun update() {
        val a = app ?: return
        // slice 7d-2: a TV or monitor, never a plugged-in screen that is the second screen ([ExternalIs], the dual screen add-on)
        val now = Screens.tvs(a.getSystemService(DisplayManager::class.java).displays).isNotEmpty()
        if (now == docked) return
        docked = now
        dockedState.value = now
        Log.w(TAG, if (now) "docked" else "undocked")
        if (now) ScreenLog.docked(Screens.tvs(a.getSystemService(DisplayManager::class.java).displays)) else ScreenLog.undocked()   // 1.5 (GitHub #159)
        ExtPadsCtl.setDocked(a, now)
        // #153: whether the dock leaves the bottom panel lit, read now (not after the 4 s below); undocked, forgotten, and AYN's
        // screens-off option given back if Wayfinder held it (the user's own setting, as before the TV came)
        // b3zc (the owner's calls 2 and 3): AYN's cover lifted once per dock; its option given back about 1 s after the TV went
        if (now) liftDue.set(true) else undockedAt = android.os.SystemClock.uptimeMillis()
        // 1.5 (fix 2026-12-06a, F1): AYN's bottom screen off left on while docked doesn't change at the undock (no observer
        // call): looked at once right after the undock's grace
        if (!now) AynModeWatch.check(AynModeWatch.Source.RECHECK, delayMs = AynOffRules.AFTER_UNDOCK_MS)
        if (now) readLeftLit(a) else { litRead.incrementAndGet(); noteLeftLit(false); giveAynBackSoon(a) }
        offNow = null                                           // 1.5-beta4 (T4): read again by the next check
        // one check loop at a time: every check is posted with the RECHECK token, so a dock flap cancels the earlier one
        main.removeCallbacksAndMessages(RECHECK)
        if (now) main.postAtTime({ checkScreens(a) }, RECHECK, android.os.SystemClock.uptimeMillis() + 4000) else wakeOurs(a)
    }

    /** Docked: the screens the user's [DockScreens] turns off ([ScreenRules.dockOff]) covered by AYN's black window, or ours. */
    private fun checkScreens(a: Context): Unit = screensCheck(a)
    private fun screensCheck(a: Context) { Thread {
        if (!docked) return@Thread
        // #153: the user's choice (Screens' With a TV plugged in) and AYN's option (held at "0" while the top screen is off)
        val builtIn = panels(a)
        val choice = choiceOn(builtIn)
        val opt = aynOption(a, choice)
        // the option or the choice changed while docked: the screens follow. Only a real read (null: the system service didn't
        // answer this time): a dock that left the bottom lit must not lose its two screens to one failed read
        if (choice != DockScreens.TOP) ScreenRules.dockBottomLit(choice, opt, covered = false).let { lit -> main.post { if (docked && lit != null) noteLeftLit(lit) } }
        // #153: Turn off both screens turns a panel off only when AYN's option reads exactly "1" (unread, missing or another
        // value: left as it is). Read again in 20 s, as after a check that turned panels off: an option unread for a moment
        // isn't the whole dock's answer
        val plan = ScreenRules.dockOff(choice, opt)
        offNow = plan                                           // 1.5-beta4 (T4, [topLit])
        if (plan == null) { Log.w(TAG, "screens: AYN's screens-off option reads ${opt ?: "nothing"}, left as they are"); recheckLater(a); return@Thread }
        val dm = a.getSystemService(DisplayManager::class.java)
        // the displays AYN covered: a "primaryScreenTopLayout" window, its display on the next lines (unread: none, as before;
        // the top screen choice then keeps the lit bottom it knew)
        var wins = PServiceBridge.exec("dumpsys window windows")
        var covered = ScreenRules.aynCovered(wins.orEmpty())
        // the top screen off, the bottom one lit beside the TV: AYN's cover on it (put up as the TV came, before its option was
        // held at "0") is lifted with AYN's own screen mode, both on, then read again (THOR_INPUT_MAP: that mode drives its cover).
        // Only for this choice: with both lit by AYN's own option, a cover is the user's own (AYN's screen off), left alone.
        // b3zc (the owner's calls 2): once per dock (or per new choice), at its first check: a bottom screen the user turns off
        // with AYN's own control while docked stays off
        // b3zc (review): taken only by a check that read the window list (a failed read can't see the cover: the next one lifts it)
        val firstCheck = ScreenRules.takesLift(choice, winsRead = wins != null) { liftDue.getAndSet(false) }
        if (ScreenRules.liftsCover(choice, builtIn.any { it != 0 && it in covered }, firstCheck)) {
            AynMode.bothOn(ScreenLog.Why.DOCK)                          // 1.5 (GitHub #159): the one writer, named in the Screen log
            Thread.sleep(LIFT_MS)
            wins = PServiceBridge.exec("dumpsys window windows")
            covered = ScreenRules.aynCovered(wins.orEmpty())
            Log.w(TAG, "screens: AYN's cover on the bottom screen " + if (builtIn.any { it != 0 && it in covered }) "stays" else "lifted")
            ScreenLog.dockLift(stays = builtIn.any { it != 0 && it in covered })
        }
        if (choice == DockScreens.TOP) ScreenRules.dockBottomLit(choice, opt, builtIn.any { it != 0 && it in covered }.takeIf { wins != null })
            .let { lit -> main.post { if (docked && lit != null) noteLeftLit(lit) } }
        // what the choice no longer turns off comes back (it changed while docked, or AYN's option went to "0")
        if (!plan.top || !plan.bottom) main.post { if (docked) wakeUnwanted(a, plan) }
        val bare = builtIn.filter { it !in covered && (if (it == 0) plan.top else plan.bottom) }
        // the panel's power as the kernel has it: the top screen is DSI-1, the second DSI-2
        fun panelOff(id: Int) = PServiceBridge.exec("cat /sys/class/drm/card0-DSI-${if (id == 0) 1 else 2}/dpms")?.trim() == "Off"
        val lit = bare.filter { !panelOff(it) && it !in ourBlanks }
        Log.w(TAG, "screens: AYN covered $covered of $builtIn" + if (lit.isEmpty()) "" else " — Wayfinder turns off $lit")
        if (!docked) return@Thread
        for (d in lit) {
            if (d != 0) {
                // the second screen ignores a panel power-off on this ROM (verified 2026-10-03): Wayfinder's black blank —
                // safe there (a TV mirrors the TOP screen, the default display)
                main.post { if (docked && ForegroundAppService.blankForDock(d)) dockBlanks.blanked(d) }   // still docked (main = update())
                continue
            }
            // #153: the fake dock (debug builds only) draws its TV on the top screen: it stays lit, the bottom's blank stays
            if (fakeDock()) { Log.w(TAG, "screens: fake dock, would power off $d"); continue }
            val phys = dm.getDisplay(d)?.let { ScreenCapture.physicalId(it) } ?: continue
            val r = PServiceBridge.runEntryPoint(a, "DisplayPowerTool", phys, "0")
            if (r?.startsWith("OK") == true) { ourOff[d] = phys; saveOff(a) } else Log.w(TAG, "screens: power off $d failed")
        }
        // undocked while this ran (wakeOurs already went by): what was just turned off comes back now
        if (!docked) { main.post { if (!docked) wakeOurs(a) }; return@Thread }   // (not if docked again meanwhile)
        // Android may power a panel on again (a wake-up, a screen-state change): check again while docked
        recheckLater(a)
    }.apply { isDaemon = true }.start() }

    private val RECHECK = Any()
    /** b3zc: the next [DockScreens.TOP] check may lift AYN's cover (set at each dock and each new choice, used by one check). */
    private val liftDue = java.util.concurrent.atomic.AtomicBoolean(false)
    /** How long AYN gets to take its cover down after its screen mode is set to both on, before it is read again. */
    private const val LIFT_MS = 500L

    /** Main thread, docked: what [plan] no longer turns off comes back on (the user's choice changed, or AYN's option went to
     *  "0"): the top panel Wayfinder powered off, the bottom screen's dock blank. Nothing of Wayfinder's there: nothing done. */
    private fun wakeUnwanted(a: Context, plan: ScreenRules.DockOff) {
        if (!plan.bottom) dockBlanks.clear().forEach { ForegroundAppService.wakeFromDock(it) }
        if (plan.top) return
        val phys = ourOff.remove(0) ?: return
        saveOff(a)
        Thread {
            val r = PServiceBridge.runEntryPoint(a, "DisplayPowerTool", phys, "2")
            Log.w(TAG, "screens: display 0 back on, the choice keeps it lit (${r?.take(2)})")
        }.apply { isDaemon = true }.start()
    }

    /** The next [screensCheck] in 20 s, while still docked (one loop: the RECHECK token). Any thread. */
    private fun recheckLater(a: Context) {
        main.post {
            if (!docked) return@post
            main.removeCallbacksAndMessages(RECHECK)
            main.postAtTime({ checkScreens(a) }, RECHECK, android.os.SystemClock.uptimeMillis() + 20_000)
        }
    }

    /** Undocked: every panel Wayfinder powered off is on again. */
    private fun wakeOurs(a: Context) {
        val blanks = dockBlanks.clear()
        if (blanks.isNotEmpty()) main.post { blanks.forEach { ForegroundAppService.wakeFromDock(it) } }
        val off = HashMap(ourOff); ourOff.clear(); saveOff(a)
        if (off.isEmpty()) return
        Thread {
            for ((d, phys) in off) {
                val r = PServiceBridge.runEntryPoint(a, "DisplayPowerTool", phys, "2")
                Log.w(TAG, "screens: display $d back on (${r?.take(2)})")
            }
        }.apply { isDaemon = true }.start()
    }
}

/** 1.5-beta3 (decision 3, SCR-083 / SCR-219): when Dock's blank of a screen is still up. Pure (ScreensDockTest). */
object DockBlankRules {
    /** [docked], Dock blanked [id] ([ours]) and that blank is still there ([blankedNow]: a tap may have woken it, and then the
     *  screen is the user's). Undocked it is always false: Dock blanks nothing then ([Dock] clears [ours] on undocking). */
    fun holds(docked: Boolean, ours: Set<Int>, id: Int?, blankedNow: (Int) -> Boolean): Boolean =
        docked && id != null && id in ours && blankedNow(id)
}

/**
 * 1.5-beta3 (decision 3, final review): what Dock blanked, in two sets. [ours]: every screen Dock blanked while docked (the
 * 20 s re-check skips them, so a screen woken by hand stays lit). [up]: those whose blank is still Dock's, with no wake since.
 * The guards read [up] ([holds]): with [ours] alone, a blank made after a tap woke Dock's (Bottom screen off / on, the idle
 * timer) counted as Dock's, and the next Bottom screen off / on said "Docked: …" and left it dark. Pure (ScreensDockTest).
 */
class DockBlanks {
    val ours: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val up: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Dock blanked [id]. */
    fun blanked(id: Int) { ours.add(id); up.add(id) }
    /** [id] woke, whatever woke it: its blank, if Dock's, is gone. [ours] keeps it (the re-check still skips it). */
    fun woken(id: Int) { up.remove(id) }
    /** [DockBlankRules.holds] with the blanks still up. */
    fun holds(docked: Boolean, id: Int?, blankedNow: (Int) -> Boolean): Boolean = DockBlankRules.holds(docked, up, id, blankedNow)
    /** Undocked: all forgotten; returns what Dock had blanked (to wake). */
    fun clear(): List<Int> { val was = ours.toList(); ours.clear(); up.clear(); return was }
}

package app.wayfinder

/**
 * 1.5-beta3 (D-17, test plan SCR-078 / SCR-079; GitHub D#146): "Both screens dark" as a pure state (BothDarkTest), the
 * service's (ForegroundAppService.toggleBothDark). The user's last choice wins, and one screen is never left dark:
 * - Stay awake pressed while dark: the wake lock stays held (the game must keep running), the press is what Stay awake will
 *   be when the screens come back ([toggleAwake]); the end used to put back the state from before, undoing the press.
 * - An app's own bottom-screen rule (Keep on, its default) and the idle timer wait while dark ([policyMayAct]): Keep on woke
 *   the bottom, which ended Both dark for both screens.
 * - Docked (decision 3, SCR-083): a bottom screen Dock had blanked before both went dark stays dark at the end
 *   ([bottomWasDock], [Dock.holdsBlank]); the end woke it and Dock's re-check never blanked it again.
 * Main thread only (the service's handler).
 */
class BothDark {
    /** Both screens are dark on purpose. */
    var on = false
        private set
    /** What Stay awake is when they come back. */
    private var awakeAfter = false
    /** The bottom screen was Dock's blank when both went dark (docked only): the end leaves it to Dock. */
    var bottomWasDock = false
        private set

    /** Both go dark; [awakeNow]: Stay awake's state now (what it goes back to); [bottomDock]: the bottom screen is Dock's
     *  blank now ([Dock.holdsBlank]; always false undocked). */
    fun start(awakeNow: Boolean, bottomDock: Boolean = false) { on = true; awakeAfter = awakeNow; bottomWasDock = bottomDock }

    /** Stay awake pressed while dark: the user's choice for after; returns it. */
    fun toggleAwake(): Boolean { awakeAfter = !awakeAfter; return awakeAfter }

    /** Both back: Stay awake as it is to be now. */
    fun end(): Boolean { on = false; return awakeAfter }

    /** An app's bottom-screen rule or the idle timer may change a screen: not while both are dark. */
    fun policyMayAct(): Boolean = !on
}

/** 1.5-beta3 (D-19, SCR-138): a swap or a send. Pure (BothDarkTest). */
object SwapRules {
    /** The screens to wake before the apps move: each screen an app moves to that is dark now ([blanked]), once. */
    fun toWake(targets: List<Int>, blanked: (Int) -> Boolean): List<Int> = targets.distinct().filter(blanked)
}

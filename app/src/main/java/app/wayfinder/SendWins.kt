package app.wayfinder

/**
 * 1.5-beta3 (swap_touch, 2026-11-28: "Home + up or down on the right joystick may sometimes make the touch inputs
 * reversed?"). Pure rules (SwapTouchTest), read by [ForegroundAppService].
 *
 * C6: a swap (Back held) saves where the controller was at its start and, once the apps have moved (1 to 2.5 s later), lets
 * the controller "go with its app" from that saved state. A Home + right stick send made during the move was silently
 * undone (4/4 on the Thor): the controller, and in "Stays where you send it" the lock, ended on the other screen. Now every
 * send bumps a counter; the swap reads it at its start and again before its follow and its put-back: a send made during
 * the move wins.
 *
 * C1, C3: an apply of the lock bumps its own counter; a top-lock retry or arming begun by an older apply stops.
 */
internal object SendWins {
    /** The user sent the controller since the swap read [genAtStart] (the counter is [genNow]). */
    fun sentDuring(genAtStart: Int, genNow: Int): Boolean = genAtStart != genNow

    /** The swap's "controller goes with its app" (and its put-back) still applies: no send of the user's since. */
    fun followAllowed(genAtStart: Int, genNow: Int): Boolean = !sentDuring(genAtStart, genNow)

    /** Where the controller belongs once a swap that did not follow is over: the lock's screen while the lock holds it (a send
     *  during the move already moved the lock); else the screen the user sent it to during the move; else where it was. */
    fun belongs(lockHolds: Boolean, lockTarget: Int, sentDuring: Boolean, sentTo: Int?, atStart: Int): Int = when {
        lockHolds -> lockTarget
        sentDuring && sentTo != null -> sentTo
        else -> atStart
    }

    /** The hint a queued swap starts from (where this one left the controller): none once the user sent it during the move,
     *  so that swap reads where it is now. */
    fun hintAfter(genAtStart: Int, genNow: Int, ctlAfter: Int?): Int? = if (sentDuring(genAtStart, genNow)) null else ctlAfter

    /** C1, C3: a top lock's retry or arming still belongs to the newest apply of the lock. */
    fun armStillCurrent(genAtStart: Int, genNow: Int): Boolean = genAtStart == genNow

    /** b3x review (C1): a dropped retry of an announced apply that had not said it yet still says it (vibration, pill) when the
     *  newer apply left the lock as it was ([onThen] / [targetThen] at the dropped one's start, [onNow] / [targetNow] now): the
     *  newer one may be an unannounced re-apply (the swap's put-back) and never says anything. A lock moved or turned off
     *  since is the newer apply's to say. */
    fun sayDropped(onThen: Boolean, onNow: Boolean, targetThen: Int, targetNow: Int): Boolean = onThen == onNow && targetThen == targetNow
}

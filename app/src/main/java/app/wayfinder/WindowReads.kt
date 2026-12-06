package app.wayfinder

/**
 * 1.5-beta4 (fix round b4f, GitHub #150 ANR loop): when the service may read the window list ([ForegroundAppService.windowsNow])
 * on the main thread. Pure (WindowReadRulesTest).
 *
 * The device (2026-12-03, b4e installed while the Thor slept): the service came back asleep and its main thread hung in
 * getWindowsOnAllDisplays (the #150 look at the homes, 1 s after the start) while system_server logged "wait for adding
 * window timeout". A service that has just connected has no window list from accessibility yet; the call waits for it, a
 * screen at a time, and none comes while the screens are off. Meanwhile the focus probe (the saved lock put back at the
 * start: a 6 px focusable window) got the window focus, its FocusEvent waited on the hung main thread, input gave up after
 * 5 s, and Android killed the process ("bg anr"). The service was bound again, did the same, and so on every 16 to 32 s
 * until the screen woke. Once the screens have been on since the start, the lists are there and a read answers at once
 * (asleep too: the screen-off steps read them, as every night before).
 */
internal object WindowReadRules {
    /** A read may go: not on the main thread (a worker may wait), the screens on, or on at least once since the start. */
    fun mayRead(onMain: Boolean, interactive: Boolean, onSinceStart: Boolean): Boolean = !onMain || interactive || onSinceStart

    /** GitHub #150's one look at the screens' homes after a start ([ForegroundAppService.seedLauncherFronts]). */
    enum class Seed { NOW, AT_WAKE, AT_UNLOCK, SOON }

    /** Asleep: at the wake (the home in front then is the one that counts). At the lock screen ([locked], review of fix
     *  round b4f): at the unlock, as Android lists no app window behind the lock screen (the look would find no home on any
     *  screen, and be spent). Wayfinder's own windows still coming (a focus probe, the lock's read before it): a little
     *  later, at most [SEED_TRIES] times, then the look goes anyway. */
    fun seed(interactive: Boolean, locked: Boolean, ownComing: Boolean, tries: Int): Seed = when {
        !interactive -> Seed.AT_WAKE
        locked -> Seed.AT_UNLOCK
        ownComing && tries < SEED_TRIES -> Seed.SOON
        else -> Seed.NOW
    }

    /** What a start asleep owes the wake (the homes' look, a held removal's look) goes at SCREEN_ON, or at the unlock
     *  (USER_PRESENT) when the lock screen shows: behind it no app window is listed, so the looks would decide nothing. */
    fun wakeLooksNow(locked: Boolean): Boolean = !locked
    const val SEED_RETRY_MS = 250L
    /** 8 x 250 ms: past a probe's own 1.5 s safety net. */
    const val SEED_TRIES = 8

    /** The saved lock put back at the start ([ForegroundAppService.applyFocusLock]): asleep, at the wake instead. Its focus
     *  probe can't move the focus with the screens off, and it is a focusable window waiting on the main thread. */
    fun lockAtStart(interactive: Boolean): Boolean = interactive
}

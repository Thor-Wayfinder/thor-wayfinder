package app.wayfinder

/*
 * 1.5-beta3 step H0 (phase 0): the "?" sheets'
 * registry. Every card a "?" (or the controller's help button) can open has an entry here; every card that opens nothing
 * says why in [HelpText.noSheet]. Pure Kotlin: HelpTextTest reads it, and the source rules read its literals (rule 9 Never
 * words, curly quotes, no em dash, no typed buttons or places). So: plain string literals only, never a raw string.
 *
 * A paragraph is ONE literal with tokens (F28: the extraction keys it by its English words); a token is resolved at draw
 * time in the names of the controller in hand ([HelpText.render]):
 *   {btn:HOME}        the button's name                   Say.btn
 *   {hold:HOME}       its name in a sentence that already holds it (a Home-less controller's "Select + Start", no
 *                     "(hold)": Say.heldName)
 *   {menu:A}          the button doing a menu job          Say.menu
 *   {key:SELECT}      the button as a badge                Say.key
 *   {keymenu:Y}       the menu job's button as a badge     Say.keyMenu
 *   {combo:SCREENSHOT} the combo set for a ThorAction, or "a combo you set in Combos" (none set), or "a combo that is off
 *                     now" (its part is off: setting one wouldn't help); two in a row that both have none ("{combo:A} and
 *                     {combo:B}") say it once: "the combos you set in Combos"
 *   {path:layer}      a card's place (its NavCard id)      Say.path
 *   {place:screens}   a page's place (its route)           Nav.place
 *   {emergency}       "hold … for 5 seconds"               Say.emergencyOff
 *   {ifhome}          before a sentence true only of a controller with a Home button of its own (stand-ins): a Home-less
 *                     controller's sheet leaves that sentence out
 *   {n:Obj.NAME}      a number from a named constant       NUMBERS
 *   {s:Obj.NAME} / {min:Obj.NAME} / {h:Obj.NAME}  a millisecond constant as seconds / minutes / hours (MILLIS, Say.seconds
 *                     / Say.minutes / Say.hours)
 *
 * H0 shipped the registry with placeholders ([TODO]); step H1 (2026-11-25) wrote every text from the four signed drafts in
 * the drafts folder (each read by a second reader against the code) and flipped [HELP_FINAL]: HelpTextTest now fails on a
 * placeholder, and its rules that need final words read every entry. A text that changes goes through the same rules.
 */

/** What an entry is. NONE, HIDDEN and LATER are not kinds of entry: they are [HelpText.noSheet]. */
enum class HelpKind {
    /** A setting card's sheet: its "?" (touch) and the help button on any control in the card. */
    CARD,
    /** A row inside a card ([Help.parent]): a section of that card's sheet. The help button on the row opens the card's sheet
     *  scrolled to it; the card's "?" opens it at the top. One "?" per card. */
    INSET,
    /** A list row's sheet (GlassListRow, StatusRow): a "?" at the row's end and the help button on the row. */
    ROW,
    /** A group of controls under a SectionHeader: a "?" after the header and the help button on any control of the group
     *  that has no entry of its own (`Modifier.helpScope`). */
    SECTION,
}

/**
 * One sheet. [id]: a NavCard's id, or a help-only id "page:thing" (never a NavCard id of another card, a route, a
 * `Nav.padRow` or `Nav.appTile` id). [title]: as drawn (an INSET: the row's drawn label, H-6). [paras]: one literal each, 1
 * to 4 sentences, tokens as above. [from]: what it was written from, re-read when one changes (tools/help_stale.sh):
 * "File.kt", "File.kt#symbol", "pref:key", "const:Obj.NAME" (a [HelpText.NUMBERS] key). [seeAlso]: NavCard ids, at most 2.
 * [parent]: an INSET's card. [page]: a help-only id's route (a kind of page: "extpad:*", "remap:*"); null for a NavCard's
 * entry (its card says where). [alsoOn]: the other routes or kinds of page that draw it too (1.5-beta3 b3zb: Game controls is
 * drawn on a game's page "remap:*", over a game "play:*" and in a controller's every-game editor "extpad:*"; a game's app
 * settings on "remap:*" and "play:*").
 */
data class Help(
    val id: String,
    val title: String,
    val kind: HelpKind,
    val paras: List<String>,
    val from: List<String>,
    val seeAlso: List<String> = emptyList(),
    val parent: String? = null,
    val page: String? = null,
    val alsoOn: List<String> = emptyList(),
) {
    /** Every page that draws it ([page] first; null for a NavCard's entry, whose card says where). */
    val pages: List<String> get() = listOfNotNull(page) + alsoOn
    /** Not written yet (step H1 replaces it). */
    val placeholder: Boolean get() = paras.isEmpty() || paras.any { it.startsWith(HelpText.TODO) }
}

object HelpText {
    /** A placeholder paragraph's start: the integrator replaces every one (HelpTextTest fails on one once [final]). */
    const val TODO = "TODO(H1)"
    /** Flipped to true by the integrator in step H1 once every placeholder is written: from then on HelpTextTest fails on a
     *  placeholder, and the rules that need final words (lengths, glossary, defaults said) read every entry. */
    const val HELP_FINAL = true
    /** [HELP_FINAL], or the JVM's `wayfinder.helpFinal` property (a test run can ask before the flip). */
    val final: Boolean get() = HELP_FINAL || System.getProperty("wayfinder.helpFinal") == "true"

    private val TODO_PARAS = listOf(TODO)

    /** A NavCard's entry (its id; its title unless the drawn label differs: an INSET row). 1.5-beta3 b3zb: [under], an INSET of
     *  a help-only card (Game controls' Stick lights, a row of the Performance sheet "gc:perf"). */
    private fun card(c: NavCard, vararg from: String, kind: HelpKind = HelpKind.CARD, parent: NavCard? = null,
                     title: String = c.title, seeAlso: List<String> = emptyList(), paras: List<String> = TODO_PARAS,
                     under: String? = null) =
        Help(c.id, title, kind, paras, from.toList(), seeAlso, parent?.id ?: under)

    /** A help-only entry: drawn with a title and no NavCard ([page]: its route, or a kind of page). b3zb: a game's page's
     *  entries are drawn over a game too ([alsoOn]: "play:*", the same GamePage). */
    private fun own(id: String, title: String, kind: HelpKind, page: String, vararg from: String, parent: String? = null,
                    seeAlso: List<String> = emptyList(), paras: List<String> = TODO_PARAS,
                    alsoOn: List<String> = if (page == GAME) listOf(PLAY) else emptyList()) =
        Help(id, title, kind, paras, from.toList(), seeAlso, parent, page, alsoOn)

    /** 1.5-beta3 b3zb: a Game controls sheet (GameKeys.Sheet's ids): drawn wherever Game controls is ([GAME_CONTROLS_PAGES]). */
    private fun gc(id: String, title: String, kind: HelpKind, vararg from: String, parent: String? = null,
                   seeAlso: List<String> = emptyList(), paras: List<String> = TODO_PARAS) =
        own(id, title, kind, GAME, *from, parent = parent, seeAlso = seeAlso, paras = paras, alsoOn = GAME_CONTROLS_PAGES.drop(1))

    private val C = HelpKind.CARD
    private val I = HelpKind.INSET
    private val R = HelpKind.ROW
    private val S = HelpKind.SECTION
    private const val PAD = NavPages.CONTROLLER_PAGE
    private const val GAME = NavPages.GAME
    /** Game controls over a game (HubPage.playFor): the same GamePage as [GAME]. */
    private const val PLAY = "play:*"
    /** Where Game controls is drawn: a game's page, over a game, a controller's every-game editor (ExtPadsPage). */
    val GAME_CONTROLS_PAGES: List<String> = listOf(GAME, PLAY, PAD)

    /** Every shipped sheet, by id (as the code is today). */
    val entries: Map<String, Help> = listOf(
        // ── 3.1 Controller ──
        card(NavCards.LAYER, "ControllerPage.kt", "ControllerPage.kt#GameControlsWhereCard", "PadLayerCtl.kt#init", "PadLayerCtl.kt#setMode", "PadLayerCtl.kt#need", "PadLayerCtl.kt#appsOwnOn", "PadLayerCtl.kt#isSetUp", "PadLayerCtl.kt#keep", "pref:layer_mode", "pref:layer_mode_before_off", "Words.kt#emergencyOff", seeAlso = listOf(NavCards.FEATURES_GC.id), paras = listOf(
            "Game controls give an app or a game its own buttons, sticks, gyro and macros, through Wayfinder's copy of the controller.",
            "Everywhere: every app gets them. Games you set up: only the apps and games you changed in Game controls. Nowhere: they do nothing. Whatever you pick, an app set to On in its own Game settings gets them while it has the controller, and one set to Off never does.",
            "Games you set up is the default on a new install; an update keeps what you had. If the controller acts strangely, {emergency}: Game controls turn off everywhere, as Nowhere. Pick Everywhere or Games you set up here to turn them back on.")),
        card(NavCards.GC_SCREEN, "ControllerPage.kt", "pref:controls_other_screen", "AppSettings.kt#controlsOtherScreen", "ForegroundAppService.kt#openGameControls", "ForegroundAppService.kt#ControlsPlace", "ForegroundAppService.kt#controlsShown", "ControllerPage.kt#GameControlsScreenCard", kind = I, parent = NavCards.LAYER, paras = listOf(
            "Where Game controls opens over a game ({combo:GAME_CONTROLS}). Off (the default): it opens on Wayfinder's screen. When that is the game's screen it covers the game, and some games (Eden, GameNative) pause until you resume them in the game.",
            "On: when the game is on one screen, Game controls opens on the other one and takes the controller there, so the game keeps running. Closing it gives the controller back to the game. It still opens where Wayfinder is with one screen, when docked, or when the other screen is off or covered by a two-screen game or Keyboard & mouse.")),
        card(NavCards.WHICH_SCREEN, "Hub.kt", "Hub.kt#ControllerScreenCard", "ControllerPictures.kt#ScreenModeRules", "pref:focus_sticky", "pref:focus_lock", "pref:focus_lock_top", "AppSettings.kt#thorTopLock", "ForegroundAppService.kt#focusAction", "ForegroundAppService.kt#toggleFocusLock", "ForegroundAppService.kt#applyFocusLock", "ForegroundAppService.kt#reassertBottomLock", "ForegroundAppService.kt#lockSuspended", "pref:panel_takes_controller", "Controls.kt#defaults", "ForegroundAppService.kt#lockTarget", "ScreenGate.kt#ONE_CONTROLLER", "ScreenGate.kt#TV_CONTROLLER", seeAlso = listOf(NavCards.WHERE_OPENS.id, NavCards.PANEL_TAKES.id), paras = listOf(
            "One controller, two screens: this picks which screen gets it. Follows touch: the screen you last touched. Stays where you send it (the default): it follows touch until you send it with {combo:FOCUS_SWITCH_UP} or {combo:FOCUS_SWITCH_DOWN}, then stays there.",
            "Always top and Always bottom: that screen, whatever you touch; the same combos move it. {combo:FOCUS_LOCK_TOGGLE} locks it where it is, or lets it follow touch again.",
            "Wayfinder and Game controls take it while open, and the quick panel while {path:panel:takes} is on. Hold {hold:HOME} to see where it is. If the Thor's own setting holds it on top, the card says so; a choice here takes over.",
            // GitHub #153: one screen and TV (ScreenGate: the send and lock combos refused; lockTarget: the screen the user sees)
            "With one screen or on a TV, it stays on the screen you see.")),
        own("screen:follow", "Follows a game you move", I, HubPage.CONTROLLER, "Hub.kt", "pref:focus_follows_move", "AppSettings.kt#focusFollowsMove", "AppSettings.kt#followsMove", "AppSettings.kt#isUpdate", parent = NavCards.WHICH_SCREEN.id, paras = listOf(
            "A game you move or swap takes the controller with it; Off, it stays on its screen. On is the default for a new install; an update keeps what you had. Each game can choose: {place:apps}, or {combo:GAME_CONTROLS} in the game.")),
        // ── 3.2 the Thor's page ──
        own("thor:face", "Face buttons: every app", C, HubPage.THOR, "FaceStyleControl.kt", "FaceStyleControl.kt#ThorFaceCard", "FaceStyleControl.kt#RING_LEGEND", "ButtonNames.kt#setThorStyle", "ButtonNames.kt#thorStyle", "pref:thor_face_ps", "ControllerPictures.kt#FaceDiamond", seeAlso = listOf(NavCards.NAMES_PRINTED.id), paras = listOf(
            "How the Thor's face buttons work in Wayfinder, Android and every game; in each picture the ringed button confirms. Nintendo: as printed, the right button confirms. Xbox: the bottom button confirms.",
            "PlayStation: the bottom button confirms, and Wayfinder names the buttons with PlayStation's marks, unless {path:printed} is on.",
            "This is AYN's own controller style: the quick panel's Face buttons tile changes the same setting, and AYN's drawer switches between the Nintendo and Xbox positions. One game differently: Game controls in that game ({combo:GAME_CONTROLS}).",
            "Connected PlayStation, Xbox and Nintendo controllers on Automatic keep their maker's layout; other controllers do as the Thor.")),
        card(NavCards.HOME_TWICE, "Hub.kt", "pref:prevent_press_home_accidentally", "Hub.kt#HomeTwiceCard", "Hub.kt#AynHomeWarning", "Tutorial.kt#SetupChecks", paras = listOf(
            "This is AYN's own protection against pressing Home by accident, the same setting as in the Thor's settings. On: the Thor holds back the first press of {btn:HOME}, so you press it twice to go home. Wayfinder never sees that first press, so your {btn:HOME} combos don't work and holding {hold:HOME} shows no list.",
            "Off: one press goes home and your combos work; Wayfinder's setup checks want it off. While it is on, Wayfinder's home and the Controller page show a notice that turns it off in one press.",
            "It is AYN's setting, so it stays as you set it, even without Wayfinder. Wayfinder changes it through the Thor's system service.")),
        card(NavCards.NAMES_PRINTED, "Hub.kt", "Hub.kt#NamesAsPrintedCard", "ButtonNames.kt#setAsPrinted", "pref:names_printed", "ButtonNames.kt#thorLook", "ControllerPictureViews.kt#NamesAsPrintedPictures", paras = listOf(
            "What Wayfinder calls the Thor's face buttons in its hints, pages and pop-ups. Off (the default): the names follow the face buttons, so with Xbox or PlayStation buttons each one is named as on those controllers. On: the letters printed on the Thor, whatever the style.",
            "Only the names change: each button does the same thing either way. With Nintendo buttons it changes nothing, since they already match the print, and the card shows no picture then.")),
        card(NavCards.THOR_NAME, "ControllerPage.kt", "ControllerPage.kt#ThorNameCard", "ExtPadsCtl.kt#thorNamed", "ExtPadsCtl.kt#setThorNamed", "ExtPadsCtl.kt#copyName", "pref:thor_named", "ExtRules.kt#WF_SUFFIX", seeAlso = listOf(NavCards.LAYER.id), paras = listOf(
            "While Game controls run, games get Wayfinder's copy of the Thor's controller, and AYN's own is usually set aside. Off (the default): games list the copy as “Odin Controller”, like AYN's. On: “Odin Controller (Wayfinder)”, so you can tell the two apart when a game still shows both.",
            "After a change, an emulator that saved your buttons under the other name may ask you to set them up again. It only acts while Game controls are on. The What games see card above shows the name.")),
        // ── 3.3 a controller's page ──
        own("pad:face", "Face buttons: every app", C, PAD, "FaceStyleControl.kt", "FaceStyleControl.kt#PadFaceCard", "ExtPadsCtl.kt#faceChoice", "ExtPadsCtl.kt#setFaceChoice", "pref:pface_", "FaceStyles.kt#ControllerKind", "ExtPadsCtl.kt#seatPad", "FaceStyles.kt#ownWhenDocked", paras = listOf(
            "Which of this controller's face buttons confirms and which goes back, in Wayfinder, Android and every game. Automatic (the default): its maker's layout, so PlayStation and Xbox controllers confirm with the bottom button and Nintendo ones with the right one. A controller Wayfinder doesn't know does as the Thor.",
            "Like the Thor: the Thor's style now, shown only where Automatic means something else. Nintendo, Xbox or PlayStation: that layout. It is remembered for this controller.",
            // 1.5-beta4 (item 6, H8): docked, its own explicit choice applies; undocked as the Thor's, the choice is greyed
            "On Automatic, a Nintendo controller still takes a game's own face buttons from Game controls. Docked, Nintendo, Xbox or PlayStation stays its own; Automatic follows the Thor's style. Undocked as the Thor's controller, the choice is greyed. The card says which button confirms.")),
        card(NavCards.PAD_GAMES, "ControllerPage.kt", "ControllerPage.kt#ControllerDetailPage", "PadControls.kt#Mode", "PadControls.kt#thorsCopy", "PadControls.kt#remove", "PadControls.kt#bringBack", "Words.kt#seatGames", paras = listOf(
            "What Game controls do on this controller. Like the Thor's (the default): each game's Game controls work on it too, wherever Game controls work. That is button changes, keys, macros, rapid fire, sticks as a mouse and stick shapes.",
            "Its own: one set of controls for every game, made with Edit its own controls. A game can still have its own for this controller, on its tab in that game's Game controls. Plain: each button is itself in every game.",
            "Switching never deletes its own controls. Remove its own controls asks twice, and Bring back its earlier controls undoes it. While it plays as the Thor's controller, the Thor's controls apply.")),
        own("pad:homerole", "What its Home button does", C, PAD, "ControllerPage.kt", "Words.kt#HOME_ROLES", "Words.kt#roleLine", "Words.kt#ROLE_MORE", "Words.kt#roleSeat", "ExtRules.kt#HomeRole", "ExtRules.kt#homeRole", "ExtRules.kt#homeTapToGame", "pref:homet_", "pref:homeg_", "const:ChordRules.GAME_TAP_MS", paras = listOf(
            "What this controller's {btn:HOME} button does. Home (the default): a tap goes home; hold it for your combos.",
            "Game + combos: a tap goes to the game as that button's press, for an emulator's menu. Over Wayfinder's own pages and in the tour, a tap still goes home. Hold it for your combos; held {s:ChordRules.GAME_TAP_MS} or more on its own, it sends nothing. Docked, or while it plays as the Thor's controller, a tap goes home, as on the Thor.",
            "Game only: every press goes to the game, and your combos stay on the Thor's Home button. If the game doesn't use this button, Android takes a tap as Home.")),
        own("pad:homeswitch", "Select + Start works as Home", C, PAD, "ControllerPage.kt", "Words.kt#homeTitle", "Words.kt#homeLine", "ExtPadsCtl.kt#homeIsThors", "ExtPadsCtl.kt#setHomeIsThors", "pref:homeg_", "ExtRules.kt#standIns", paras = listOf(
            "For a controller with no Home button of its own: {btn:SELECT} and {btn:START} held together stand in for the Thor's Home button. On (the default): held, they show your combos, so Wayfinder's combos work from this controller; they never go home on their own.",
            "Off: they go to the game, for an emulator's menu, and your combos stay on the Thor's Home button, which always works.")),
        card(NavCards.PAD_SPARES, "ExtPadsPage.kt", "ExtPadsPage.kt#PadSparesRows", "ExtPadsCtl.kt#spares", "ExtRules.kt#standIns", "ExtPadsPage.kt#WizardSteps", "Words.kt#muted", "const:Say.EMERGENCY_MS", kind = R, paras = listOf(
            "Which of this controller's buttons do the jobs of the Home button, the Back button and the AYN button. At first a spare button is Back: the touchpad click on PlayStation, Share on an Xbox Series, Capture on a Switch Pro or a Joy-Con pair. A DualSense's Mute is its AYN button.",
            "{ifhome}With no spare, while its Home is the Thor's, {btn:HOME} + {btn:SELECT} stands in for Back and {btn:HOME} + {btn:START} for the AYN button. Press the row, then the button for each job, or Not on it. The jobs trade buttons: give Back the button Home was on, and Home moves to Back's old one. A game button can't be taken.",
            "Holding its Home and Back for {s:Say.EMERGENCY_MS} turns Wayfinder's controls off on it until you press Turn its controls back on, here.")),
        card(NavCards.PAD_TOUCHPAD, "ControllerPage.kt", "ControllerPage.kt#PadTouchpadCard", "Words.kt#touchpadLines", "Words.kt#touchPress", "ExtPadsCtl.kt#touchPointer", "pref:tpoff_", "ExtPadsCtl.kt#backIsTouchClick", paras = listOf(
            "On (the default): a finger on the touchpad moves Android's pointer, a light tap clicks and two fingers scroll. Off: no pointer.",
            "Pressing the touchpad down is a button, not a click. It stays this controller's Back, unless you gave Back to another button: then it does what you set it to. It has no Pointer speed.")),
        own("pad:motion", "Aim with motion", C, PAD, "ControllerPage.kt", "RemapScreen.kt#PadMotionRows", "ExtPadsCtl.kt#Gyro", "ExtPadsCtl.kt#gyro", "ExtPadsCtl.kt#gyroAt", "pref:gyro_", "FaceStyles.kt#ControllerKind", "ControllerRules.kt#caps", "const:ExtPadsCtl.GYRO_MIN", "const:ExtPadsCtl.GYRO_MAX", "const:ExtPadsCtl.GYRO_DEFAULT", paras = listOf(
            "Turn and tilt this controller to move a stick, for aiming: Off (the default), Left stick or Right stick. Turning it aims left and right and tilting it aims up and down; Up / down under Turning it aims swaps the two.",
            "Speed, its sensitivity, goes from {n:ExtPadsCtl.GYRO_MIN} to {n:ExtPadsCtl.GYRO_MAX}, {n:ExtPadsCtl.GYRO_DEFAULT} at first. At full stick, the game's own camera speed is the limit. Invert: Off, Left / right, Up / down or Both. It works in every app and every game without an aim of its own; one game can have its own in Game controls.",
            "After you choose, set the controller down for a second so it finds its centre. Only Nintendo controllers have it here.")),
        own("pad:sideways", "Held sideways", C, PAD, "ControllerPage.kt", "ControllerPage.kt#ControllerDetailPage", "ExtPadsCtl.kt#sideways", "ExtPadsCtl.kt#setSideways", "pref:side_", "ExtPadsCtl.kt#saveMap", seeAlso = listOf(NavCards.COMBINE.id), paras = listOf(
            "For a single Joy-Con. Off (the default): held upright. On: held sideways as a small controller of its own. Its stick is the left stick, its four buttons are the face buttons, and SL and SR are the shoulders.",
            "Holding SL and SR together for a moment turns it sideways too. It is remembered for each Joy-Con, and each way of holding it keeps its own button setup.")),
        card(NavCards.PAD_SETUP, "ControllerPage.kt", "ExtPadsPage.kt#STEPS", "ExtPadsPage.kt#SetupWizard", "ExtPadsPage.kt#WizardHolds", "ExtPadsPage.kt#WizardSteps", "ExtPadsCtl.kt#saveMap", "const:WizardHolds.HOME_HOLD_MS", "const:WizardHolds.SKIP_HOLD_MS", "const:WizardHolds.PAUSE_MS", kind = R, paras = listOf(
            "For a controller whose buttons or sticks are read wrong. Wayfinder asks for each part its drawing shows, its Back and AYN button among them, and you press it on that controller. While you set it up, it drives nothing.",
            "Skip keeps a part as it is, Not on it says the controller has none, Save now keeps the rest as it is, and Cancel changes nothing. Hold a button you already set for {s:WizardHolds.SKIP_HOLD_MS} to answer Not on it. Where holding its {hold:HOME} for {s:WizardHolds.HOME_HOLD_MS} cancels, the setup says so.",
            "With no press for {min:WizardHolds.PAUSE_MS} it pauses and the controller works in games again; Continue goes on. Back to automatic buttons removes your setup.")),
        card(NavCards.PAD_SEAT, "ControllerPage.kt", "ControllerPage.kt#PadSeatCard", "ExtPadsCtl.kt#seatOn", "ExtPadsCtl.kt#setSeatOn", "pref:seat_", "ExtPadsCtl.kt#seatPad", "ExtPadsCtl.kt#shownName", "Words.kt#emergencySeat", "Words.kt#emergencyCombo", "const:Say.EMERGENCY_MS", seeAlso = listOf(NavCards.SEAT_NEW.id), paras = listOf(
            "Off (the default): this controller is its own player, under its own name. On: it drives the Thor's controller, so games see only the Thor's, and an emulator set up for the Thor plays with it as it is. The Thor's own buttons keep working too.",
            "It then uses the Thor's Game controls and face buttons, and it needs Game controls on in that app. With two controllers set to On, the first one connected plays as the Thor's; the card says which.",
            "Holding its {hold:HOME} and its own Back button for {s:Say.EMERGENCY_MS} then turns Game controls off for every controller. Without a Back button of its own, only the Thor's emergency off does it.")),
        // ── 3.4 Settings for every controller ──
        card(NavCards.HANDLES, "ExtPadsPage.kt", "ExtPadsPage.kt#ExtPadsPage", "ExtPadsCtl.kt#isOn", "ExtPadsCtl.kt#setOn", "pref:on", paras = listOf(
            "On (the default): Wayfinder reads each Bluetooth or USB controller itself, and games get a complete copy of it, with every button and stick. Each controller gets its own page, player place and Game controls.",
            "Off: AYN's system reads controllers again, and some parts get lost, like a Joy-Con's stick, a D-pad, the triggers, Start and Select. Turning it off asks you to press again. Your controllers' settings are kept for when you turn it back on.")),
        card(NavCards.ORDER, "ExtPadsPage.kt", "ExtPadsPage.kt#PlayerOrderCard", "ExtPadsCtl.kt#setOrder", "ExtPadsCtl.kt#orderListShown", "ExtPadsCtl.kt#applyOrderNow", "ControllerRules.kt#applyRow", "ControllerRules.kt#moveShown", "ExtPads.kt#idleMs", "ControllerPictureViews.kt#GamesSeeStrip", "const:ExtPads.IDLE_MS", seeAlso = listOf(NavCards.KEEP_PLACE.id), paras = listOf(
            "Which controller plays first, second and so on in every game. A change is made at once when no game runs. Otherwise it waits for the next game's start, or Apply now makes it now, though the game may lose its controllers.",
            "A controller you connect later goes last, or before the Thor when one is already above it. One that is off keeps its place for {min:ExtPads.IDLE_MS} by default. Putting the Thor after a controller needs Game controls on in that app.",
            "One app or game can put the Thor first or last: {path:gc:player1}. With a controller before the Thor, emulators see your controllers differently: set them up again in the emulator.")),
        // 1.5-beta3 b3zb (T16, 2026-11-29): its own sheet, linked from Player order's
        card(NavCards.KEEP_PLACE, "ExtPadsPage.kt", "ExtPadsPage.kt#KeepPlaceCard", "ExtPadsCtl.kt#keepPlace", "ExtPadsCtl.kt#setKeepPlace", "pref:keep_away", "ExtRules.kt#KeepPlace", "ExtRules.kt#awayGoes", "ExtPads.kt#dropAway", "ExtPads.kt#gameRuns", "Words.kt#keptFor", "const:ExtPads.IDLE_MS", "const:ExtPads.GAME_KEEP_MS", seeAlso = listOf(NavCards.ORDER.id), paras = listOf(
            "When a controller turns off, runs out of battery or goes out of range, games can keep counting it. The players after it keep their numbers, and an emulator finds it in the same place when it comes back.",
            "{min:ExtPads.IDLE_MS} (the default): its place is kept that long. Until the game closes: it is kept while the game you were playing when it left still runs, {h:ExtPads.GAME_KEEP_MS} at most; with no game running, it goes at once.",
            "Don't keep it: its place goes at once, and it gets a new place when it comes back, like a controller you connect later. Forget it, on its page, lets the place go now whatever you pick.")),
        card(NavCards.TV, "ExtPadsPage.kt", "ExtPadsPage.kt#ExtPadsPage", "ExtPadsCtl.kt#dockSwap", "ExtPadsCtl.kt#setDockSwap", "ExtPadsCtl.kt#setDocked", "pref:dock_swap", paras = listOf(
            "On (the default): when the Thor is docked to a TV or monitor, the controller you connect plays as the Thor's controller, as player 1. It takes the Thor's name and face buttons, its Home button works as the Thor's Home, and the Thor's own controller is off. An emulator set up for the Thor plays with it as it is.",
            "Unplugging the screen, or the controller going away, gives the Thor its controller back. Off: docked or not, the player order stays as you set it.")),
        card(NavCards.SEAT_NEW, "ExtPadsPage.kt", "Words.kt#seatNew", "ExtPadsCtl.kt#seatNew", "ExtPadsCtl.kt#setSeatNew", "pref:seat_new", "ExtRules.kt#seatAtFirstSight", paras = listOf(
            "Off (the default): a controller you connect for the first time is its own player. On: it starts with Plays as the Thor's controller on. Games keep seeing only the Thor's controller, and an emulator set up once for the Thor needs nothing again.",
            "It acts only the first time Wayfinder sees a controller: one connected before keeps its own switch, on its page. With two new ones, the first connected plays as the Thor's.")),
        card(NavCards.COMBINE, "ExtPadsPage.kt", "ExtPadsPage.kt#ExtPadsPage", "ExtPadsCtl.kt#combine", "ExtPadsCtl.kt#setCombine", "pref:combine", "ExtPads.kt#shoulder", "const:ExtPads.SHOULDER_MS", paras = listOf(
            "Off (the default): each Joy-Con is its own controller, and a single one can be held sideways (hold SL and SR for a moment, or on its page). On: a left and a right Joy-Con connected together make one controller, as on a Switch.",
            "Holding L on the left Joy-Con and R on the right one together for {s:ExtPads.SHOULDER_MS} turns this on too. Sideways Joy-Cons don't use L and R, so two players holding them never combine by accident.")),
        // ── 3.5 Combos ──
        own("ayn:tap", "AYN button tap", R, HubPage.CONTROLS, "PanelShortcutsPage.kt", "PanelShortcutsPage.kt#AynButtonChoices", "AppSettings.kt#aynTap", "pref:ayn_tap", "ForegroundAppService.kt#onAynButton", "const:AynTaps.DOUBLE_MS", seeAlso = listOf(NavCards.PANEL_AYN.id), paras = listOf(
            "What a short press of the AYN button does. The default is the quick panel. You can pick almost any action, like a screen off, a screenshot, music, the volume or home on one screen.",
            "Back, your Open combos and Turn Wayfinder off are not offered, and AYN's drawer comes from turning off {path:panel:ayn}. With a double tap set, a single tap waits {s:AynTaps.DOUBLE_MS} to see if a second one comes.")),
        own("ayn:hold", "AYN button hold", R, HubPage.CONTROLS, "PanelShortcutsPage.kt", "AppSettings.kt#aynHold", "pref:ayn_hold", "ForegroundAppService.kt#comboList", "const:ForegroundAppService.AYN_HOLD_MS", "const:ButtonEngine.AYN_COMBO_HOLD_MS", paras = listOf(
            "What holding the AYN button does. Same as a tap (the default): it does what a tap does when you let go. Pick an action and it runs while you still hold the button, after {s:ForegroundAppService.AYN_HOLD_MS}, with a short vibration.",
            "If you have combos that start with {btn:AYN}, it waits {s:ButtonEngine.AYN_COMBO_HOLD_MS} instead, so you have time for the combo, and the combo list ends with this action. After a hold, letting go does nothing more.")),
        card(NavCards.AYN_DOUBLE, "PanelShortcutsPage.kt", "AppSettings.kt#aynDouble", "pref:ayn_double", "ButtonEngine.kt#AynTaps", "PanelShortcutsPage.kt#NO_DOUBLE", "const:AynTaps.DOUBLE_MS", kind = R, paras = listOf(
            "What two quick taps of the AYN button do. No double tap (the default): a single tap acts at once. Once you pick an action, a single tap waits {s:AynTaps.DOUBLE_MS} to see if a second one comes, so the tap's action comes a little later.",
            "The double tap runs as you let go of the second tap. A hold or a combo on either press cancels it. Every action of the hold is offered except Nothing.")),
        card(NavCards.AYN_GATE, "ControlsScreen.kt", "AynGate.kt#AynGateRules", "AynGate.kt#AynGate", "pref:ayn_gate", "PadLayerCtl.kt#hold", "Controls.kt#ComboIdle", "const:AynGateRules.MAX_MS", paras = listOf(
            "Off (the default): while you hold {btn:AYN}, the game still gets your other presses. So {btn:AYN} + a stick works only with Game controls off, and that stick also moves the game. On: where Game controls run, the game gets nothing while {btn:AYN} is held. Then {btn:AYN} + a stick, a trigger or the D-pad is a combo the game never sees.",
            "It acts only for the Thor's own AYN button, or one playing as it, while {btn:AYN} has a combo in that app or one is being recorded. It does nothing while Keyboard & mouse has the controller. The game gets back what you held at the release, or after {s:AynGateRules.MAX_MS} at most.")),
        own("combos:ayn", "AYN button", S, HubPage.CONTROLS, "ControlsScreen.kt", "ControlsScreen.kt#ControlsScreen", "PanelShortcutsPage.kt#AynButtonChoices", "pref:ayn_button_ours", "ForegroundAppService.kt#padAyn", "ExtPadsCtl.kt#spares", "Controls.kt#ComboIdle", seeAlso = listOf(NavCards.PANEL_AYN.id), paras = listOf(
            "The AYN button never reaches the game. Its tap, its hold and its double tap can each run an action: the rows here set them. It can also start a combo: hold it and press another button; those combos are in the list below.",
            "None of this runs while {path:panel:ayn} is off: the button opens AYN's drawer then, and a combo that starts with it says it can't fire. A connected controller's own AYN button, like a DualSense's Mute, does the same. {ifhome}So does {btn:HOME} + {btn:START} standing in for one.")),
        own("combos:homeback", "Home and Back combos", S, HubPage.CONTROLS, "ControlsScreen.kt", "ControlsScreen.kt#ControlsScreen", "Controls.kt#defaults", "Controls.kt#resetDefaults", "Controls.kt#ComboIdle", "const:ButtonEngine.MULTI_TAP_MS", seeAlso = listOf(NavCards.COMBO_LIST.id), paras = listOf(
            "Your combos on {btn:HOME} or {btn:BACK}: a tap, double tap, triple tap or hold of the button alone, or the button held while you press a second one. They never reach the game. Only combos you have show here, those that start with {btn:AYN} too; a press you didn't set does its usual job.",
            "{btn:BACK} has a double and a triple tap at first, so a single {btn:BACK} waits {s:ButtonEngine.MULTI_TAP_MS} before it acts.",
            "Change the order sets the order of this list, of the list while you hold a button and of “Your combos”. Reset, at the top, brings back the default combos and their order and removes your Open with a combo ones; press it twice.")),
        own("combos:add", "Add a combo", S, HubPage.CONTROLS, "ControlsScreen.kt", "ControlsScreen.kt#CaptureCard", "ControlsScreen.kt#ActionPicker", "ControlsScreen.kt#COMBO_GROUPS", "Controls.kt#Press", "ChordHold.kt#note", "AynGate.kt#note", "const:ComboCapture.QUIET_MS", paras = listOf(
            "Pick an action ({btn:L1} and {btn:R1} jump between groups), then press its buttons. {btn:HOME} or {btn:BACK} alone: then choose Tap, Double-tap, Triple-tap or Hold. Two buttons: hold the first, press the second, let go, then choose how the second is pressed. The first can be any button, or {btn:AYN}; another alone is refused, and {menu:B} alone cancels.",
            "With a game button first, it still reaches the game and the second is hidden from it. A trigger's pull or a stick is held back only while Game controls run. To record a game button with a stick flick, turn Game controls off first.",
            "Saving takes the combo from any other action. With no press for {s:ComboCapture.QUIET_MS}, it stops listening.")),
        own("combos:open", "Open with a combo", S, HubPage.CONTROLS, "ControlsScreen.kt", "ControlsScreen.kt#ControlsScreen", "ControlsScreen.kt#OpenPicker", "ControlsScreen.kt#CaptureCard", "Controls.kt#bindOpen", seeAlso = listOf(NavCards.PAIRS.id), paras = listOf(
            "Your own combos that open something: + An app, + An app pair or + A Wayfinder page, then press its buttons. You can make several, each with its own combo.",
            "An app opens on the screen you choose: the controller's screen, the top or the bottom. With the controller's screen, an app set to open on one screen in {place:apps} opens there. A pair opens both apps, one on each screen. A page opens Wayfinder on that page, on the screen Wayfinder opens on, and one {menu:B} goes back to your app.")),
        own("combos:app", "Combos for one app", S, "controls:*", "ControlsScreen.kt", "ControlsScreen.kt#ControlsScreen", "ControlsScreen.kt#saveBinding", "ControlsScreen.kt#removeBinding", "ControlsScreen.kt#useGlobal", "Controls.kt#effective", paras = listOf(
            "These combos apply only while this app has the controller. Every action is listed; highlighted ones are this app's own.",
            "Change one and it replaces your usual combo with the same buttons or action, here only; a change also sets this app's {path:game:combos} to Custom. Remove one and those buttons do their usual job here. In a combo's editor, Use my usual combo takes back your usual one.",
            "Use my usual combos, at the top, clears every change for this app; press it twice.")),
        // ── 3.6 Screens ──
        card(NavCards.BRIGHTNESS, "Hub.kt", "LevelControls.kt#BrightnessSliders", "ScreenLevels.kt#snap", "ForegroundAppService.kt#stepBrightness", "const:ScreenLevels.STEP_PCT", "ScreenGate.kt#TV_BRIGHTNESS", paras = listOf(
            "Sets how bright each screen is. Both screens moves the two together and keeps the difference between them. Top screen and Bottom screen set one each. Levels go in steps of {n:ScreenLevels.STEP_PCT}, on a scale that looks even to the eye, from {n:ScreenLevels.STEP_PCT} to full.",
            "{combo:BRIGHTER} and {combo:DIMMER} change both screens by one step, and a pop-up shows the new levels while {path:hints:pills} is on. The sliders here follow those changes at once. The quick panel has the same sliders. It needs the Thor's system service.",
            // GitHub #153: on a TV with its own apps the brightness combos are refused (ScreenGate)
            "On a TV that shows its own apps, these combos say to use the TV's own brightness.")),
        card(NavCards.GESTURE, "Hub.kt", "ForegroundAppService.kt#installGestureListener", "DisplayBlanker.kt#blank", "pref:gesture_blank_mode", paras = listOf(
            "Turns the bottom screen off with three fingers. Tap (the default): a quick three-finger tap turns it off, and another turns it back on. Swipe down: a three-finger swipe down turns it off, and a swipe up turns it back on. Never: fingers do nothing here.",
            "Off means black: the app under it keeps running, and the black screen uses almost no power. A touch on the black screen also turns it back on, or two taps with {path:screens:wake2} on. A combo or the quick panel still turns it off and on.",
            "It also brings back a bottom screen AYN's own button turned off. It needs the Thor's system service, which reads the touches.")),
        card(NavCards.WAKE2, "Hub.kt", "DisplayBlanker.kt#blank", "pref:wake_double_tap", "ForegroundAppService.kt#checkIdle", "const:DisplayBlanker.SECOND_TAP_MS", paras = listOf(
            "Decides what turns a black screen back on. Off (the default): any touch on it. On: two taps within {s:DisplayBlanker.SECOND_TAP_MS}, anywhere on it. A single touch, like a thumb brushing the screen, does nothing, and the “Tap twice to wake” hint shows for a moment.",
            "Double tap a black bottom screen to turn it back on. That works with this on or off. It works on every screen Wayfinder turns black: the bottom screen, the top screen and Both screens dark, whatever turned it off. A combo or the quick panel still turns a screen back on at once, and so does the three-finger gesture on the bottom screen.")),
        card(NavCards.IDLE, "Hub.kt", "Simplify.kt#IdleChoice", "pref:idle_blank_enabled", "pref:idle_blank_seconds", "ForegroundAppService.kt#checkIdle", "ForegroundAppService.kt#policyApp", "const:IdleChoice.TIMES", paras = listOf(
            "Turns the bottom screen black after a time without use. When unused: Never (the default), or {n:IdleChoice.TIMES}. The time counts from the latest of the last touch on the bottom screen, its last wake and an app arriving there.",
            "It waits while the controller is on the bottom screen, while Wayfinder Keyboard is there or Keyboard & mouse is open, and while both screens are dark. It also waits while the top screen's app keeps the bottom screen on, set in its Performance in Game controls. With no app open, the top screen's home screen app counts too.",
            "A touch turns it back on, or two taps with {path:screens:wake2} on. It needs the Thor's system service, which reads the touches.")),
        card(NavCards.SCREENSHOTS, "Hub.kt", "Screenshotter.kt#capture", "ForegroundAppService.kt#takeScreenshot", "pref:shot_target", "pref:record_folder", "AppSettings.kt#RecordFolder", "PanelShortcuts.kt#ScreenRecorder", "ForegroundAppService.kt#mainScreen", paras = listOf(
            // GitHub #153: with one screen or on a TV the shot's top is the screen the user sees (takeScreenshot; capture's BOTTOM falls back to it)
            "Screenshots picks the screen {combo:SCREENSHOT} takes: Top screen (the default), Bottom screen, or Both (stacked), the top above the bottom. Both leaves out a screen that is off. The quick panel's Screenshot tile asks which screen each time. With one screen or on a TV, each choice takes the screen you see.",
            "Pictures go to Pictures / Screenshots, with a short white flash, and Wayfinder's pop-ups and the quick panel stay out of them.",
            "Screen recordings picks their folder: Movies / Wayfinder (the default) or With my screenshots. A recording takes the top screen only, even on a TV; {combo:RECORD_SCREEN} or the quick panel's Screen record tile starts and stops it.")),
        own("screens:record_sound", "Sound", I, HubPage.SCREENS, "RecordSoundUi.kt", "RecordRules.kt#RecordSound", "RecordSoundUi.kt#RecordSoundChoice", "PanelShortcuts.kt#ScreenRecorder", "pref:record_sound", "const:ScreenRecorder.LIMIT_MS", "const:RecordRules.START_MIN_MB", parent = NavCards.SCREENSHOTS.id, paras = listOf(
            "Sound: Off (the default) records the top screen, up to {min:ScreenRecorder.LIMIT_MS}, with no sound. Game sound adds the sound of games and videos, with no time limit. Picking it the first time asks for Android's audio permission; refused, Sound stays Off.",
            "With Game sound, Android asks before every recording. Wayfinder never records the microphone, only the sound apps play, and an app that refuses recording stays silent. A recording with sound needs {n:RecordRules.START_MIN_MB} free to start.",
            "It stops and saves when you stop it, the screen goes off, the recorded app leaves both screens, Android ends the capture, or storage runs low. Without the audio permission or Wayfinder's notifications, it records with no sound and says why.")),
        card(NavCards.COLOUR, "Hub.kt", "LevelControls.kt#SaturationSlider", "pref:saturation", "const:Saturation.MIN_PCT", "const:Saturation.MAX_PCT", "const:Saturation.STEP_PCT", "const:Saturation.SHIPPED_PCT", paras = listOf(
            "Sets how vivid both screens are, from {n:Saturation.MIN_PCT} to {n:Saturation.MAX_PCT} in steps of {n:Saturation.STEP_PCT}. {n:Saturation.SHIPPED_PCT} is the colour as shipped. The Thor's screens are strong out of the box, and a little lower often looks more natural. By default Wayfinder changes nothing until you move the slider.",
            "The Thor keeps the value itself, after a restart and even without Wayfinder. Some Thors return to their own value at a restart, so Wayfinder sets yours again soon after it starts. For the shipped colours after you uninstall Wayfinder, set {n:Saturation.SHIPPED_PCT} first. It needs the Thor's system service.")),
        card(NavCards.DND, "Hub.kt", "ForegroundAppService.kt#applyDnd", "GameApps.kt#isGame", "pref:dnd_while_playing", "ForegroundAppService.kt#appScreens", paras = listOf(
            "On: while a game is on either screen or on a TV, Wayfinder turns on Android's Do not disturb, priority only, so notifications stay quiet. When no game is left on the screens, it turns it off again. Off (the default): notifications behave as usual.",
            "A game is an app Android lists as a game, a known emulator or game app, or an app with games set up in Game controls. If Do not disturb was on already, Wayfinder leaves it alone and never turns it off. It needs the Thor's system service.")),
        card(NavCards.AWAKE, "Hub.kt", "ForegroundAppService.kt#setStayAwake", "pref:keep_bottom_on", "BothDark.kt#toggleAwake", paras = listOf(
            "On: the screens don't turn off on their own, for maps, videos or guides. Both screens share one power state, so this keeps the whole Thor awake, and the power button still puts it to sleep. It uses more battery while it is on. Off (the default): the screens follow Android's screen timeout.",
            "Wayfinder remembers the choice and turns it on again when it restarts. The quick panel's Stay awake tile and {combo:TOGGLE_KEEP_AWAKE} are the same switch. Pressed while both screens are dark, it takes effect when they come back.")),
        card(NavCards.FPS, "Hub.kt", "pref:fps_counter", "pref:fps_screens", "pref:fps_corner", "pref:fps_x", "pref:fps_y", "pref:fps_level", "pref:fps_size", "pref:fps_compact", "ForegroundAppService.kt#applyFps", "FpsOverlay.kt#update", "FpsOverlay.kt#stepAside", "const:AppSettings.FPS_STEP", paras = listOf(
            "Shows over the apps how many frames per second really reached the screen; “idle” means nothing was drawn in the last second. Off by default.",
            "Screen: Top screen, Bottom screen or Both. Corner: one of the four, or Anywhere, placed with Across and Down in steps of {n:AppSettings.FPS_STEP}. Shows: Frame rate, Frame rate + battery, or Everything, with the CPU and GPU temperatures. Size: Small, Normal or Large; Compact makes it a tight square.",
            "It never shows over Wayfinder, Game controls, the combo list or a home screen, rests while the screen is off, and needs the Thor's system service. An app or a game can show or hide it for itself in Game controls, Performance, even with this card off.")),
        card(NavCards.RESTORE, "Hub.kt", "Layouts.kt#recordLast", "pref:restore_on_boot", "ForegroundAppService.kt#maybeRestoreLayoutAtBoot", "const:BootRestore.WAIT_MS", "const:BootRestore.WINDOW_MS", "Screens.kt#recordsLast", paras = listOf(
            "On: after the Thor restarts, Wayfinder reopens the apps that were on the top and bottom screens. It notes which apps are on the screens as you use the Thor. It reopens them once per restart, about {s:BootRestore.WAIT_MS} after Wayfinder starts, so the Thor's own start-up apps settle first.",
            "It acts only in the first {min:BootRestore.WINDOW_MS} after the restart, so starting Wayfinder later reopens nothing. An app that is no longer installed is skipped. Off (the default): each screen starts on its home screen.",
            // GitHub #153: the restore and the notes need two screens (recordsLast, maybeRestoreLayoutAtBoot)
            "It needs two screens: with one screen or on a TV it reopens nothing, and it keeps what it noted on the two screens.")),
        card(NavCards.WHERE_OPENS, "Hub.kt", "Simplify.kt#WhereOpens", "Hub.kt#WhereOpensCard", "MainActivity.kt#relocateIfNeeded", "pref:hub_on_top", "pref:controls_sheet", "MainActivity.kt#hubScreen", "MainActivity.kt#showCompanion", "ScreenGate.kt#ScreenWords", seeAlso = listOf(NavCards.GC_SCREEN.id), paras = listOf(
            "Which screen Wayfinder opens on, and what the other screen shows while it is open. Top, combos below (the default): Wayfinder on the top screen, and “Your combos” fills the bottom screen with your combos and a button that closes background apps.",
            "Top screen: Wayfinder on top, and the bottom screen keeps what it shows. Bottom screen: Wayfinder on the bottom screen, so the top stays free for your game.",
            "Picking the other screen moves Wayfinder at once, and it opens again on this card. “Your combos” never covers the open quick panel or Game controls, and it shows only while Wayfinder is on. Game controls opens where Wayfinder is, unless {path:gc_screen} is on.",
            // GitHub #153: one screen and TV
            "With one screen, or docked with no bottom screen lit, Wayfinder opens on the screen you see, without “Your combos”. Two-screen features say why they can't act.")),
        // 1.5-beta3 b3zb (GitHub #153, 2026-11-29): written from DockScreens, ScreenRules.dockOff / dockBottomLit /
        // holdsAyn and Dock.aynOption / giveAynBack
        card(NavCards.DOCK_SCREENS, "Hub.kt", "Hub.kt#DockScreensCard", "Screens.kt#DockScreens", "Screens.kt#dockOff", "Screens.kt#dockBottomLit", "Screens.kt#holdsAyn", "Dock.kt#aynOption", "Dock.kt#giveAynBack", "ScreenGate.kt#DOCKED_BOTTOM", "pref:dock_screens", "Screens.kt#ExternalIs", "Screens.kt#addOn", "Screens.kt#fun inches(", "pref:external_is", "const:ScreenRules.SMALL_SCREEN_INCHES", paras = listOf(
            "Which of the Thor's own screens turn off while a TV or monitor is plugged in. Both screens (the default): both turn off and you play on the TV. With the Thor's own setting to turn them off with a monitor off, both stay on.",
            "Bottom screen: the top screen stays on beside the TV, and the bottom screen's actions say why they can't act.",
            "Top screen: its panel turns off but the TV still shows it, and the bottom screen stays on for two-screen games. Wayfinder keeps that setting off and turns it back on when you unplug. It needs the Thor's system service.",
            // slice 7d-2 (2026-11-29: "keep it somewhat working on retroid Dual screen handhelds"): written from
            // ExternalIs, ScreenRules.addOn / inches / SMALL_SCREEN_INCHES
            "A handheld with one screen asks what a plugged-in screen is. Decided for me (the default): a dual screen add-on, or any screen under {n:ScreenRules.SMALL_SCREEN_INCHES} that gives its size, is the second screen. A TV or monitor: never. A second screen: always.")),
        // 1.5-beta3 (2026-11-27): the gesture bar too, written from GestureHandle.kt (wanted, commands, restartSystemUi);
        // dfix3b: only after the card's popup (Hub.kt NavBarCard, GestureHandle.acts, nav_handle_ok)
        card(NavCards.NAVBAR, "Hub.kt", "Hub.kt#NavBarCard", "NavBarGuard.kt#poke", "GestureHandle.kt#wanted", "GestureHandle.kt#acts", "GestureHandle.kt#restartSystemUi", "pref:nav_guard", "pref:nav_handle_ok", "const:NavBarGuard.EVERY_MS", "const:NavBarGuard.MAX_USELESS", paras = listOf(
            "AYN's settings can hide Android's navigation bar, but it sometimes comes back. On (the default): when the top screen's bar still shows a moment later, Wayfinder writes AYN's setting again. It looks as apps change or the screens turn on, at most every {s:NavBarGuard.EVERY_MS}, and stops after {n:NavBarGuard.MAX_USELESS} useless tries until Wayfinder starts again.",
            "With gestures it can also hide the gesture bar, the small white bar at the bottom. Turning it on asks first: Hide both bars, or Only the navigation bar. With both, the screens may flicker once, and swiping up still works. If you were never asked, turn it off and on.",
            "After Hide both bars, a change to AYN's setting or gestures shows when the Thor restarts. Off: Wayfinder no longer hides either bar. Turn it off before you uninstall Wayfinder, or the gesture bar stays hidden. It needs the Thor's system service.")),
        // ── 3.7 App pairs ──
        own("pairs:page", "Open a pair from anywhere", C, HubPage.PAIRS, "Hub.kt", "Hub.kt#PairsPage", "Layouts.kt#add", "ForegroundAppService.kt#openPair", "ScreenGate.kt#PAIRS", seeAlso = listOf(NavCards.PANEL_AYN.id), paras = listOf(
            "An app pair opens two apps at once, each on its screen. New pair: pick an app for each screen, or leave one screen as it is, then Save pair.",
            "Press a pair to open it. An app already running moves to its screen without restarting, the others start there, and a screen that is off turns back on. An app that is no longer installed is skipped. Swap trades the pair's two screens, and Delete asks for a second press.",
            "The quick panel's App pairs tile opens a pair, or saves the two apps on the screens now. If the tile isn't there, add it with the panel's Arrange.",
            // GitHub #153: openPair refuses with one screen or on a TV (ScreenWords.PAIRS)
            "App pairs need two screens.")),
        // ── 3.8 Sound ──
        card(NavCards.VOLUME, "Hub.kt", "LevelControls.kt#VolumeSliders", "LinkedVolume.kt#setBoth", "ForegroundAppService.kt#stepVolume", seeAlso = listOf(NavCards.LINKED.id), paras = listOf(
            "The Thor has two volumes: Android's media volume for apps on the top screen, and AYN's bottom-screen level for apps on the bottom screen. Both screens moves the top one and keeps the bottom one at the same difference. Top screen and Bottom screen move one each, and Wayfinder remembers the new difference.",
            "When the two differ, a line says whether the bottom screen's apps play quieter or louder, and Same on both makes them equal.",
            "The volume buttons follow {path:sound:linked}, and the volume combos you set in {place:controls} work like Both screens. Setting the bottom screen's level needs the Thor's system service.")),
        card(NavCards.SPEAKER, "Hub.kt", "SpeakerTune.kt#setOn", "pref:speaker_tune", "pref:speaker_eq", "pref:stereo_width", "LevelControls.kt#StereoWidthSlider", "const:SpeakerTune.OUTPUT_GAIN_DB", "const:SpeakerTune.WIDTH_MAX", "const:SpeakerTune.WIDTH_DEFAULT", paras = listOf(
            "Makes the built-in speakers clearer, louder and wider: the community's Thor speaker tuning, EQ by Joey of Retro Handhelds. It adds {n:SpeakerTune.OUTPUT_GAIN_DB} with a limiter so it doesn't crackle, and a stereo widener. Off by default.",
            "It plays only on the speakers and pauses by itself while headphones, USB audio, Bluetooth or HDMI play. Turning Equalizer off (on by default) leaves only the widener, to hear the difference. Stereo width goes from Off up to {n:SpeakerTune.WIDTH_MAX}, {n:SpeakerTune.WIDTH_DEFAULT} by default.",
            "Turning it on pauses an equalizer app like JamesDSP: switch it back on yourself if you want it again. The widener needs the Thor's system service and restarts the Thor's audio once per restart, with a moment of silence.")),
        card(NavCards.HEADEQ, "Hub.kt", "HeadphoneEq.kt#Out", "HeadphoneEq.kt#importTo", "EqImport.kt#readFile", "const:HeadphoneEq.BANDS", "const:HeadphoneEq.LOW", "const:HeadphoneEq.HIGH", "const:HeadphoneEq.RANGE_DB", paras = listOf(
            "Wired (the headphone jack), USB (headsets and DACs) and Bluetooth each keep their own EQ, so it follows what you plug in. Editing picks the one to change; the one playing has a note mark.",
            "EQ picks a preset: Off (the default), More bass, Warm, Clear voices, V-shape or Custom. The curve has {n:HeadphoneEq.BANDS} points from {n:HeadphoneEq.LOW} to {n:HeadphoneEq.HIGH}, each up to {n:HeadphoneEq.RANGE_DB} up or down.",
            "Drag a point, or press {menu:A}, pick a point with left and right on the D-pad, move it with up and down, then press {menu:A} or {menu:B}. Changing a preset makes it Custom. It never plays on the speakers or over HDMI.",
            // 1.5-beta4 item 16 (GitHub D#113, H17)
            "Import… reads AutoEQ or Equalizer APO text files, and JamesDSP presets (only their EQ). It becomes this output's Custom; moving a point starts from it.")),
        card(NavCards.BOOST, "Hub.kt", "SpeakerTune.kt#BOOST_STEPS", "pref:volume_boost", "const:SpeakerTune.BOOST_STEPS", "const:PanelShortcuts.BOOST_TILE_STEPS", paras = listOf(
            "Makes everything louder than the maximum: {n:SpeakerTune.BOOST_STEPS}, with a limiter so it doesn't crackle. Off by default. It works on every output: the speakers, headphones and Bluetooth.",
            "With the speaker fix playing, the boost is added to the fix; with a headphones EQ, to that EQ. With headphones, start low: it goes past their usual maximum. The quick panel's Volume boost tile steps through {n:PanelShortcuts.BOOST_TILE_STEPS}, then Off.")),
        card(NavCards.LINKED, "Hub.kt", "LinkedVolume.kt#enabled", paras = listOf(
            "On (the default): the Thor's volume buttons turn both screens up and down together and keep the difference between them. At the top or the bottom of the range the bottom screen's level stops, and the difference comes back when you turn it the other way.",
            "Moving AYN's own bottom-screen slider sets a new difference. Off: the buttons only change the top screen, as the Thor does by itself; the Both screens slider still moves both. The bottom screen's level needs the Thor's system service.")),
        // ── 3.9 Appearance ──
        card(NavCards.THEME, "Hub.kt", "Hub.kt#AppearancePage", "AppSettings.kt#setCustomColorsOn", "AppSettings.kt#setMode", "pref:theme_mode", "pref:custom_colors", "ui/GlassTheme.kt#glassColorsFor", "MainActivity.kt#applyBackdrop", paras = listOf(
            "Theme sets the colours of every Wayfinder window: its pages, the quick panel and “Your combos”. System (the default) follows Android's light or dark mode. Light and Dark keep to one.",
            "Black puts dark cards on pure black, with no aurora and no blur behind them, so OLED screens show true black and use less power.",
            "Your colours is a flat look in colours you pick: no glass, no blur and no aurora. Picking it keeps your theme for later, and picking a theme again keeps your colours for later.")),
        card(NavCards.OWN_COLOURS, "Hub.kt", "Hub.kt#CustomColorPickers", "Hub.kt#readableText", "AppSettings.kt#CUSTOM_DEFAULTS", "AppSettings.kt#setCustomColor", "Hub.kt#ColourSetCard", kind = I, parent = NavCards.THEME, paras = listOf(
            "Shown while Theme is on Your colours. Background, Cards, Text and Accent each have a colour wheel and a colour code. They start as a dark background and cards, white text and a blue accent (the default).",
            "If the text is hard to read on your cards or your background, a notice offers Fix the text colour. It makes the text white or near-black, whichever reads better on your cards. Reset colours, pressed twice, brings back the colours it started with. Colour set is hidden meanwhile and doesn't apply.")),
        card(NavCards.COLOUR_SET, "Hub.kt", "Hub.kt#ColourSetCard", "ui/GlassTheme.kt#ColourSets", "ui/GlassTheme.kt#ColourSet", "AppSettings.kt#chooseColourSet", "pref:colour_set", "CardShown.kt#shown", "ui/KeyboardLook.kt#keyboardColoursFor", seeAlso = listOf(NavCards.KB_COLOURS.id), paras = listOf(
            "The colour sets are Blue, Wayfinder's own and the default, then Violet, Ember, Forest and Ocean. A set changes the background, the aurora and the accent, in a light and a dark version, so it follows System, Light and Dark.",
            "With Black the background stays black and only the accent changes. The text on the accent and the focus ring are picked to stay readable on every set. It works with Glass and Plain.",
            "The card is hidden while Theme is on Your colours. The keyboards' key colours are their own, on the Keyboard page.")),
        card(NavCards.STYLE, "Hub.kt", "Hub.kt#StyleCard", "AppSettings.kt#setPlainLookOn", "pref:plain_look", "MainActivity.kt#applyBackdrop", "ui/GlassTheme.kt#plainOf", "CardShown.kt#shown", "ui/KeyboardLook.kt#keyboardColoursFor", seeAlso = listOf(NavCards.KB_LOOK.id), paras = listOf(
            "Glass (the default) draws frosted glass over what's behind Wayfinder or over the aurora, with light on its edges. Plain draws solid cards with one thin outline: no blur, no gloss and no aurora, so text is easier to read and it uses less power. Plain works with every theme and colour set, Your colours too.",
            "While the look draws glass, the glass settings are rows of this card. With Black only Light refraction stays, since Black shows nothing behind Wayfinder; Your colours and Plain have no glass to tune. While Plain is on, this card holds High contrast.",
            "The keyboards keep a look of their own: {path:keyboard:look}.")),
        card(NavCards.HIGH_CONTRAST, "Hub.kt", "Hub.kt#StyleCard", "AppSettings.kt#highContrastOn", "pref:high_contrast", "ui/GlassTheme.kt#plainOf", "ui/KeyboardLook.kt#keyboardColoursFor", "ui/CueLook.kt#clearFor", kind = I, parent = NavCards.STYLE, paras = listOf(
            "Shown while Style is Plain. On: the grey text and the outlines get as strong as they can, so everything stands out from the cards and the background, for reading at a glance. Off (the default): Plain's usual text and outlines.",
            "With Your colours it keeps your colours and only strengthens the grey text and the outlines. Plain keys and Black keys on the keyboards follow it, and it keeps the held combo list solid whatever its See-through says. The switch keeps its place if you go back to Glass, but it only acts with Plain.")),
        card(NavCards.BACKDROP, "Hub.kt", "Hub.kt#StyleCard", "AppSettings.kt#setBackdropMode", "pref:backdrop", "MainActivity.kt#applyBackdrop", "ui/GlassComponents.kt#GlassScreen", "CardShown.kt#shown", kind = I, parent = NavCards.STYLE, title = "Backdrop", paras = listOf(
            "Backdrop (Glass backdrop in Search) is what the glass shows behind it. What's behind (the default) blurs the screen under Wayfinder, live: your wallpaper or the app under it. When Android has window blur off, the aurora shows instead. Aurora is Wayfinder's own drifting colours, one picture across both screens.",
            "Shown with Glass in System, Light and Dark; not with Black, Your colours or Plain. The quick panel doesn't follow this choice: it blurs what's under it only when it fills the bottom screen.")),
        card(NavCards.SEE_THROUGH, "Hub.kt", "LevelControls.kt#GlassLookSliders", "AppSettings.kt#setGlassLook", "pref:glass_clarity", "pref:glass_blur", "AppSettings.kt#glassBlurPx", "ui/GlassComponents.kt#realTint", kind = I, parent = NavCards.STYLE, title = "See-through", paras = listOf(
            "See-through (See-through glass in Search) has two sliders for the live glass of What's behind. Transparency is how much shows through the frost, and Blur is how soft it looks. Both are half way by default and move in small steps. They apply here, on “Your combos” and on the quick panel when it fills the bottom screen.",
            "With Aurora as the backdrop they change only the quick panel. Some frost always stays so the text reads: more when the blur is low, and more in the light theme. Shown with Glass, not with Black, Your colours or Plain.")),
        card(NavCards.REFRACTION, "Hub.kt", "Hub.kt#StyleCard", "AppSettings.kt#setRefractionOn", "pref:refraction", "ui/GlassLens.kt#supported", "CardShown.kt#shown", kind = I, parent = NavCards.STYLE, paras = listOf(
            "On (the default): the glass edges catch the light. With Aurora the glass also bends the colours behind its edges; with What's behind, what's behind stays live, so it is blurred, not bent. Off: plain frosted glass.",
            "It needs Android 13 or later and shows while the look draws glass. With Black it is the only glass setting left, since Black's edges still catch the light.")),
        card(NavCards.BUTTON_COLOURS, "Hub.kt", "ButtonColourPickers.kt#ButtonColoursBody", "Words.kt#ButtonColourWords", "AppSettings.kt#chooseButtonColours", "pref:button_colours", "ui/TokenArgb.kt#faceColour", "ui/TokenArgb.kt#FACE_THOR", "ui/TokenArgb.kt#thorSlot", "AppSettings.kt#setButtonGroupColour", "FaceStyles.kt#groupSlot", "ui/ControlGlyphs.kt#otherBadge", paras = listOf(
            "How Wayfinder colours the face buttons wherever it draws one as a badge, and on the controller drawings. Coloured (the default) uses the built-in colours: an Xbox controller's green, red, blue and yellow, on the Thor's letters too, and PlayStation's coloured marks. One colour draws them in the text colour, like the other buttons.",
            "Your own gives a colour wheel and colour code per face button, headed by that button as your controller names it. A colour goes with its letter or mark, wherever the names put it.",
            "Its Other buttons side colours the shoulders, sticks, D-pad and middle buttons, by place, on every controller. A group never picked looks as before. Reset button colours, pressed twice, resets them all.",
            "Thor rainbow colours them like the Thor's own buttons: red, yellow, blue and green, each by the letter printed on it, whatever names the face buttons use.")),
        card(NavCards.ANIMATE, "Hub.kt", "Hub.kt#AnimateCard", "pref:animate_moves", "ForegroundAppService.kt#performSwapOrSend", "ScreenCapture.kt#isAvailable", paras = listOf(
            "On (the default): a short slide plays when you move or swap an app to the other screen, so you see where it went. It waits until the app has really arrived. Off: apps change screens at once.",
            "It only changes how a move looks, never how the app moves, and it works with every look, Plain and Black included. It needs the Thor's system service, because it takes a picture of each screen first; without it, apps move with no slide. App pairs and an app's Opens on move without it.")),
        // ── 3.10 Hints & pop-ups ──
        card(NavCards.RECENTS_HINT, "Hub.kt", "Hub.kt#HintsPage", "ForegroundAppService.kt#recents", "AppSettings.kt#chooseRecentsHint", "pref:recents_hint", "pref:recents_hint_at", "const:Held.RECENTS", paras = listOf(
            "When Recent apps opens, a hint shows for up to {s:Held.RECENTS} what the buttons do there. The D-pad browses, {menu:A} opens, {menu:Y} or {menu:X} closes an app, {btn:SELECT} twice closes them all, {btn:START} goes home and {menu:B} goes back. The buttons are named as on the controller in your hand.",
            "Words (the default) spells them out in one line. Symbols is a slimmer line with icons. Off shows nothing, and the buttons work the same.",
            "Where puts it at the top (the default) or in a corner; the bottom corners sit above Recent apps' own row of buttons. Show it puts the real hint on this screen now, for its time.")),
        card(NavCards.COMBO_LIST, "Hub.kt", "Hub.kt#HintsPage", "Hub.kt#ComboListWords", "ButtonEngine.kt#hintDelay", "ButtonEngine.kt#ChordRules", "ForegroundAppService.kt#showChordHint", "ForegroundAppService.kt#postPreview", "ui/CueLook.kt#clearFor", "pref:chord_hint", "pref:combo_list_look", "pref:combo_list_clear", "const:ButtonEngine.HINT_MS", "const:ButtonEngine.LATER_MS", "const:TokenArgb.CLEAR_MAX", seeAlso = listOf(NavCards.COMBOS.id), paras = listOf(
            "While you hold {hold:HOME}, {btn:BACK} or {btn:AYN}, the combos you can press next show on the screen that has the controller. Let go after reading and the button does nothing.",
            "Soon (the default) shows the list after {s:ButtonEngine.HINT_MS}. Later waits {s:ButtonEngine.LATER_MS}, so quick combos never flash it, and it still comes before the button's own hold acts. Off shows no list; the combos still work, and the tour still shows it.",
            "Look: List (the default) is a table, Cards puts each combo on a card with its icon. See-through, none by default and up to {n:TokenArgb.CLEAR_MAX}, lets the game show through. With High contrast on, the list stays solid. Show it shows the list here.")),
        card(NavCards.COMBO_PILLS, "Hub.kt", "Overlays.kt#pill", "AppSettings.kt#chooseComboPills", "pref:combo_pills", "Hub.kt#BackupSection", paras = listOf(
            "On (the default): a short pop-up confirms what you did, wherever you did it: with a combo, on a Wayfinder page or on the quick panel. For example the new brightness or volume, a screenshot saved, the controller sent or locked, gyro on or off, an app closed or a backup saved.",
            "Off hides every one of those confirmations; a vibration still comes where there is one. A pop-up that says something went wrong, asks you something, says how to undo what you did, or brings news like a controller connecting always shows.")),
        // ── 3.11 Battery ──
        card(NavCards.LIMIT80, "Hub.kt", "Charging.kt#LIMIT_KEY", "pref:percent_80_charge_limit", paras = listOf(
            "On: the Thor stops charging when the battery reaches 80 %, so the battery wears out more slowly when the Thor lives on the charger. It doesn't bring a fuller battery down: plugged in above 80 %, it stays where it is until you use it. Off: it charges fully.",
            "This is AYN's own setting, the same one as in the Thor's settings and the quick panel's “80 % charge limit” tile. It stays as you set it, even without Wayfinder. Wayfinder changes it through the Thor's system service, checks that the Thor applied it, and applies it itself if not. The line under the title says what the charger is doing now.")),
        card(NavCards.DIRECT, "Hub.kt", "Charging.kt#DIRECT_KEY", "pref:is_charging_separation", "Sleep.kt#SleepSettings", seeAlso = listOf(NavCards.DIRECT_AUTO.id), paras = listOf(   // 1.5.1 (disc): its rule's card
            "On: while the Thor is plugged in, the charger runs it and the battery rests: it doesn't charge. Unplugged, nothing changes, and the Thor runs from its battery as usual. While the screen sleeps, AYN's software charges the battery anyway. Off: plugged in, the battery charges.",
            "This is AYN's own setting, the same one as in the Thor's settings and the quick panel's “Direct power” tile. It stays as you set it, even without Wayfinder. Wayfinder changes it through the Thor's system service, checks that the Thor applied it, and applies it itself if not.",
            "While the battery rests, Wayfinder's home and the quick panel say “resting”, and the Battery page says the battery rests.")),
        // 1.5.1 (disc): GitHub D163
        card(NavCards.DIRECT_AUTO, "Hub.kt", "ChargeAuto.kt#DirectAutoRules", "ChargeAuto.kt#DirectAuto", "Charging.kt#set", "pref:direct_auto", "pref:direct_auto_at", "const:DirectAutoRules.SLACK", seeAlso = listOf(NavCards.DIRECT.id), paras = listOf(
            "Off (the default): only you switch Direct power. At a level: plugged in, Wayfinder turns it on once the battery reaches your level, and the battery rests. While playing: the same, only while a game is open, to keep it cooler. Below the level, it charges first.",
            "Wayfinder turns off only what it turned on, when you unplug, the game closes or you pick Off. Once on, it stays on until the battery is {n:DirectAutoRules.SLACK} points under the level. Turned off by hand, it stays off until you unplug. Asleep, nothing changes: AYN charges the battery then anyway.",
            "The switch above shows On while it holds it. If you remove Wayfinder then, turn Direct power off in the Thor's settings.")),
        // ── 3.12 Sleep & standby ──
        own("sleep:actions", "Sleep actions", C, HubPage.SLEEP, "SleepPage.kt", "pref:enabled", "Sleep.kt#SleepEngine", "SleepPage.kt#SleepActionsCard", paras = listOf(
            "On: when the screen goes off, Wayfinder turns off what you pick below, to save battery while the Thor sleeps. That is Wi-Fi, Bluetooth, and Tailscale, JamesDSP or Syncthing when they are installed. It waits for the delay you pick, and acts only when every condition under More options applies.",
            "When the Thor wakes, it turns back on only what it turned off itself: something that was already off stays off. Off (the default): Wi-Fi, Bluetooth and sync stay as they are while it sleeps.",
            "It never acts while docked on an external display, and it needs the Thor's system service. With SleepManager installed, the page says so: use one app for sleep, not both.")),
        own("sleep:wifi", "Wi-Fi", C, HubPage.SLEEP, "SleepPage.kt", "pref:wifi", "Sleep.kt#sleepActions", paras = listOf(
            "On (the default): Wi-Fi is turned off while the Thor sleeps, and back on when it wakes, in airplane mode too. If Wi-Fi was already off, it stays off. Off: Wi-Fi stays on while it sleeps.")),
        own("sleep:bt", "Bluetooth", C, HubPage.SLEEP, "SleepPage.kt", "pref:bluetooth", "Sleep.kt#sleepActions", paras = listOf(
            "Off (the default): Bluetooth stays on while the Thor sleeps. On: it is turned off while the Thor sleeps, and back on when it wakes, if it was on. While Bluetooth is off, a Bluetooth controller or earbuds can't reach the Thor, so leave this off if you wake it with a Bluetooth controller.")),
        own("sleep:tailscale", "Tailscale", C, HubPage.SLEEP, "SleepPage.kt", "pref:tailscale", "Sleep.kt#sendTailscale", paras = listOf(
            "Shown when Tailscale is installed. On (the default): while the Thor sleeps, Wayfinder disconnects Tailscale if it was connected. When the Thor wakes, it waits for the network, then connects Tailscale again. Off: Tailscale stays connected.")),
        own("sleep:jamesdsp", "JamesDSP", C, HubPage.SLEEP, "SleepPage.kt", "pref:jamesdsp", "Sleep.kt#SleepRules", "SpeakerTune.kt#setOn", seeAlso = listOf(NavCards.SPEAKER.id), paras = listOf(
            "Shown when JamesDSP or Rootless JamesDSP is installed. On: while the Thor sleeps, Wayfinder turns off the ones that are running, and turns only those back on when it wakes. Off (the default): JamesDSP keeps running while it sleeps.",
            "It does nothing while {path:sound:speaker} is on, because the fix has paused JamesDSP already.")),
        own("sleep:syncthing", "Syncthing", C, HubPage.SLEEP, "SleepPage.kt", "pref:syncthing", "Sleep.kt#SYNCTHING", paras = listOf(
            "Shown when Syncthing is installed. On (the default): while the Thor sleeps, Wayfinder tells Syncthing to stop if it was running. When the Thor wakes and the network is back, it tells it to start again; Syncthing ignores this when it is set to always run. Off: Syncthing keeps syncing.")),
        own("sleep:delay", "After the screen goes off", C, HubPage.SLEEP, "SleepPage.kt", "Sleep.kt#SleepSettings", "const:SleepSettings.GRACE_CHOICES", "const:SleepSettings.GRACE_DEFAULT", paras = listOf(
            "How long Wayfinder waits after the screen goes off before it acts, so a quick look at the clock does nothing: {n:SleepSettings.GRACE_CHOICES}, {n:SleepSettings.GRACE_DEFAULT} by default. If the screen comes back on first, nothing happens.",
            "Short waits keep the Thor awake just long enough. Longer ones wake it on time with an exact alarm, which Wayfinder allows for itself through the Thor's system service. While docked on an external display, it never acts.")),
        card(NavCards.SLEEP_BATTERY, "SleepPage.kt", "pref:max_battery", "Sleep.kt#blockReason", paras = listOf(
            "Sleep actions run only when the battery is at or below the level you pick. Any (the default) means at every level. Use it to keep Wi-Fi on while the battery is still high. Every condition here must apply when the screen goes off.")),
        card(NavCards.SLEEP_CHARGING, "SleepPage.kt", "pref:not_charging", "Sleep.kt#blockReason", paras = listOf(
            "On: when the screen goes off while the Thor is charging, sleep actions don't run for that sleep, so Wi-Fi stays on at the charger. Off (the default): they run on the charger too.")),
        card(NavCards.SLEEP_SAVER, "SleepPage.kt", "pref:saver_only", "Sleep.kt#blockReason", paras = listOf(
            "On: sleep actions run only if Android's Battery Saver is on when the screen goes off. Off (the default): they run with or without Battery Saver.")),
        card(NavCards.SLEEP_HOURS, "SleepPage.kt", "pref:from_hour", "pref:to_hour", "Sleep.kt#blockReason", paras = listOf(
            "Sleep actions run only if the screen goes off inside the time window you pick, by the Thor's clock; a window can run past midnight. Any time (the default) means at every hour. Every condition here must apply.")),
        own("sleep:lid", "Stay asleep, lid closed", C, HubPage.SLEEP, "SleepPage.kt", "pref:lid", "Sleep.kt#lidGuard", "Sleep.kt#lidActs", "ForegroundAppService.kt#installGestureListener", "const:SleepEngine.GUARD_MS", "const:SleepEngine.LID_TRIES", "const:SleepEngine.HOT_C", paras = listOf(
            "On: if the Thor wakes in its closed case, from a button, the power key or a notification, Wayfinder sends it back to sleep. While the lid is closed it checks every {s:SleepEngine.GUARD_MS}, and after {n:SleepEngine.LID_TRIES} tries it uses the power key.",
            "If the battery reaches {n:SleepEngine.HOT_C} in the case, music stops and performance drops to Standard until the lid opens. With ClusterTune or Pulse installed, or another app limiting the CPU, only the music stops. Off: a Thor that wakes in its case stays awake.",
            "On by default, but off at first when SleepManager is installed. It never acts while docked on an external display, and it needs the lid sensor, read through the Thor's system service. With Magnetic charging cable on, a close that comes with the charger doesn't count.")),
        card(NavCards.LID_PAUSE, "SleepPage.kt", "pref:lid_pause", "Sleep.kt#onLid", "Sleep.kt#lidActs", "LidMagnet.kt", paras = listOf(
            "On (the default): closing the lid pauses music or a video that is playing, and it doesn't start again when you open the lid. Off: music and videos go on with the lid closed.",
            "It works even with Stay asleep, lid closed off, but not while docked on an external display. It needs the lid sensor, read through the Thor's system service. With Magnetic charging cable on, a close that comes with the charger doesn't count.")),
        // 1.5-beta3 (GitHub D#149): written from LidMagnet.kt and Sleep.kt (applyLid, syncMagnet); the (a) sentence of device check D0
        card(NavCards.LID_MAGNET, "SleepPage.kt", "Sleep.kt#applyLid", "LidMagnet.kt", "pref:lid_magnet", "const:LidMagnet.WINDOW_MS", paras = listOf(
            "Some magnetic charging cables put a magnet near the lid sensor, so the Thor thinks its lid closed. On: a close within {s:LidMagnet.WINDOW_MS} of the charger connecting, before or after, is ignored until you unplug. Off (the default): every close counts.",
            "Ignored means no pause, no sleep and no heat check. With no charger, a close counts after {s:LidMagnet.WINDOW_MS}, as does a lid still closed {s:LidMagnet.WINDOW_MS} after unplugging. Long after plugging in, a close counts at once.",
            "With the cable on, Wayfinder can't see the lid move: plug it in with the lid open. Android may still turn the screens off once as it clicks on. While the lid reads closed, the power button may not wake the Thor: unplug the cable or wake it another way. It needs the lid sensor, read through the Thor's system service.")),
        own("sleep:undock", "Sleep when undocked", C, HubPage.SLEEP, "SleepPage.kt", "pref:display_gone", "Sleep.kt#displayListener", paras = listOf(
            "On: unplugging the Thor from a dock or TV, its last external display, puts it to sleep like a press on the power button. Off (the default): it stays awake when you unplug it. It needs the Thor's system service.")),
        // 1.5-beta4 (2026-12-05): written from WifiScanGuard.kt (design A)
        card(NavCards.WIFI_GUARD, "SleepPage.kt", "SleepPage.kt#SleepWifiGuardCard", "pref:wifi_guard", "WifiScanGuard.kt#WifiScanRules", "WifiScanGuard.kt#WifiScanWatch", "WifiScanGuard.kt#restartReceiver", "const:WifiScanRules.TICK_MS", "const:WifiScanRules.FOLLOW_MS", paras = listOf(
            "Near some Wi-Fi 7 routers, a bug can leave Android's Wi-Fi scanner stuck. It then keeps one core busy and the Thor hot, even asleep, until the Thor restarts.",
            "On (the default): Wayfinder checks the scanner every minute while the Thor runs, screen off included, and when the screen comes on. If it looks busy, it checks again after {s:WifiScanRules.FOLLOW_MS}. If it stays stuck, Wayfinder moves it to a small core so the Thor stays cool, and a notification offers Restart, which fixes it. It never restarts the Thor by itself.",
            "Off: nothing is checked. It needs the Thor's system service, and what it did shows in the log on this page.")),
        own("sleep:stats", "Standby", S, HubPage.SLEEP, "SleepPage.kt", "Sleep.kt#SleepEngine", "const:SleepEngine.MIN_STATS_MS", "const:SleepEngine.STATS_DAYS", "const:SleepEngine.SESSION_MIN_MS", paras = listOf(
            "How fast the battery drains while the Thor sleeps. The last sleep shows how long it lasted, the battery it used and how much of it was deep sleep.",
            "The figures come from sleeps of {h:SleepEngine.MIN_STATS_MS} or more off the charger, in the last {n:SleepEngine.STATS_DAYS} days. They give the average drain per hour, how long a full battery would last asleep, and the best and the worst sleep. A sleep shorter than {min:SleepEngine.SESSION_MIN_MS}, or on the charger, isn't counted.",
            "The last line compares the battery's capacity now with its design. It measures with Sleep actions on or off.")),
        card(NavCards.SLEEP_LOG, "SleepPage.kt", "SleepPage.kt#SleepLogCard", "Sleep.kt#log", "Hub.kt#MoreOptions", paras = listOf(
            "A log of what Wayfinder did at each sleep and wake: what it turned off and back on, the lid, the dock and the heat in the case. The newest lines show here.",
            "Copy report copies the last sleeps and the whole log, ready to paste into a bug report. With Sleep actions off it shows on the page itself; with them on, it is under More options.")),
        own("sleep:credit", "Credit: SleepManager", C, HubPage.SLEEP, "SleepPage.kt", "SleepPage.kt#SleepCreditCard", paras = listOf(
            "The community's sleep app for the Thor: closed-lid protection, false-wake handling, the dock, turning Wi-Fi, Bluetooth, Tailscale, Syncthing and JamesDSP off while asleep, the conditions and delays, turning back on only what was on, and the standby statistics.",
            "Wayfinder's version is written from scratch: no SleepManager code was copied. If you want a dedicated sleep app, SleepManager does all this and more.")),
        // ── 3.13 Stick lights ──
        own("lights:effect", "Effect", S, HubPage.LIGHTS, "LightsPage.kt", "LightsPage.kt#LightsPage", "lights/StickLights.kt#LightMode", "lights/StickLights.kt#LightProfile", "lights/StickLights.kt#pause", "lights/StickLights.kt#restoreAyn", paras = listOf(
            "What the rings around the sticks do. AYN's own (the default) leaves AYN's lighting alone and gives AYN back its colours and brightness. Off turns the rings off. Colour is one steady colour, Breathing fades in and out, Strobe flashes and Spectrum cycles through the rainbow.",
            "Screen colour follows the colours on the screen; it reads the screen several times a second, so it costs a little more power. Every change shows on the sticks at once, and the effects stop while the screen is off.")),
        own("lights:together", "Rings in step", C, HubPage.LIGHTS, "LightsPage.kt", "LightsPage.kt#LightsPage", "lights/StickLights.kt#LightProfile", paras = listOf(
            "For Spectrum. On: both rings show the same colour as it cycles. Off (the default): the two rings show opposite colours of the rainbow.")),
        own("lights:same", "Same colour on both sticks", C, HubPage.LIGHTS, "LightsPage.kt", "LightsPage.kt#ColourChoice", "LightsPage.kt#ColourPicks", "LightsPage.kt#LightsPage", paras = listOf(
            "For Colour, Breathing and Strobe. On: one colour for both rings. Off: Left stick and Right stick appear; pick one, then its colour, and each ring keeps its own.",
            "It is on while both rings have the same colour, as they do at first. Turning it back on gives the right ring the left one's colour.")),
        own("lights:colour", "Colour", S, HubPage.LIGHTS, "LightsPage.kt", "LightsPage.kt#SwatchRows", "LightsPage.kt#WheelAndCode", "LightsPage.kt#WheelBesideCode", "ui/ColorControls.kt#ColorWheel", "ui/ColorControls.kt#HexColorField", "const:LightsPage.PALETTE", paras = listOf(
            "Pick one of the {n:LightsPage.PALETTE} colours made to look right on the rings, use the wheel, or type a colour code. With the wheel focused, point the right stick at a colour: its direction picks the colour, and how far you push makes it stronger.",
            "Or press {menu:A} on the wheel and steer with the D-pad or the left stick. Left and right go around the wheel, up makes the colour stronger and down paler. {menu:A} or {menu:B} finishes. The line under the wheel says what the buttons do now.")),
        card(NavCards.LIGHTS_FOLLOW, "LightsPage.kt", "LightsPage.kt#LightsBrightness", "lights/StickLights.kt#LightProfile", "lights/LightSettings.kt#read", "const:StickLights.FOLLOW_MS", paras = listOf(
            "Brightness sets how bright the rings are, from very dim to full, for every effect but AYN's own and Off. Follow the screens' brightness, on (the default on a new install): the rings dim and brighten with the screens, checked every {s:StickLights.FOLLOW_MS}. The slider then sets how bright they are with the screens at full.",
            "They follow the brighter screen; a screen Wayfinder turned off doesn't count. Off: the rings stay at the slider's brightness. An update keeps the choice you had.")),
        // 1.5-beta4 item 14 (GitHub D#154)
        card(NavCards.LIGHTS_LOW, "LightsPage.kt", "LightsPage.kt#LowBatteryCard", "Words.kt#LowBatteryWords", "lights/LightSettings.kt#chooseLowOn", "lights/LightSettings.kt#chooseLowLevel", "pref:low_on", "pref:low_level", "lights/LightAlert.kt#LowBatteryRule", "lights/LightAlert.kt#AlertBlink", "lights/StickLights.kt#alertOn", "lights/StickLights.kt#holdAlert", "ForegroundAppService.kt#lowWatch", "const:LightAlert.LOW_DEFAULT", "const:LightAlert.BURST_COUNT", "const:LightAlert.BURST_REST_MS", "const:LightAlert.HOLD_MS", paras = listOf(
            "On (the default, at {n:LightAlert.LOW_DEFAULT}): when the battery is at or below the level you pick and the Thor isn't plugged in, the stick rings blink red: {n:LightAlert.BURST_COUNT} blinks, then a {s:LightAlert.BURST_REST_MS} rest. Plugging in stops it, and your own lights come back as you set them, AYN's own included. Off: the rings stay as you set them.",
            "It shows while a screen is on, both screens dark included, and Do Not Disturb doesn't mute it. It lights rings you or AYN turned off too. It needs Stick lights on in Features and Wayfinder running.",
            "While you pick lights on a lights page, it waits {s:LightAlert.HOLD_MS} so you can see your choice.")),
        own("lights:split", "Each stick its own side", C, HubPage.LIGHTS, "LightsPage.kt", "LightsPage.kt#LightsColumn", "lights/StickLights.kt#LightProfile", paras = listOf(
            "For Screen colour. On: the left ring shows the colour of the left half of the screen, the right ring the right half. Off (the default): both rings show the main colour of the whole screen.")),
        own("lights:from", "Colour from", C, HubPage.LIGHTS, "LightsPage.kt", "LightsPage.kt#LightsColumn", "lights/StickLights.kt#LightProfile", paras = listOf(
            "For Screen colour: which screen the rings read. Controller's screen (the default) reads the screen that has the controller, so it changes when the controller does. Top screen or Bottom screen always reads that one, handy for a game whose bottom screen only shows menus.")),
        own("lights:usual", "Use my usual lights", C, "lights:*", "LightsPage.kt", "LightsPage.kt#LightsPage", "GamePage.kt#GameAppSections", paras = listOf(
            "On an app's or a game's own lights page. On (the default): it uses your usual lights. For an app, those are the lights set for every app. For a game inside an emulator, they are its emulator's own lights if it has some, else those for every app.",
            "Off: the effect and colours on this page are its own, used while it has the controller. Changes show on the sticks at once and are kept when you leave.")),
        // ── 3.14 Keyboard ──
        own("keyboard:setup", "Wayfinder Keyboard", S, HubPage.KEYBOARD, "KeyboardPage.kt", "KeyboardPage.kt#keyboardState", "KeyboardPage.kt#KeyboardPage", "Setup.kt#useKeyboard", "Setup.kt#viaRoot", paras = listOf(
            "Wayfinder Keyboard is an Android keyboard you use by touch or with the controller. Android lists it like any other keyboard: it types only once it is turned on and picked as the keyboard in use.",
            "This button says where it stands. Turn on Wayfinder Keyboard and Use Wayfinder Keyboard each do it in one press when Wayfinder can reach the Thor's system service; without it, Android's keyboard settings open so you can turn it on there. Your old keyboard stays installed.",
            "Once it is the keyboard in use, the button reads Wayfinder Keyboard is on, and a press opens Android's keyboard switcher.")),
        card(NavCards.KB_WHERE, "KeyboardPage.kt", "KeyboardPage.kt#KeyboardPage", "keyboard/KeyboardSettings.kt#placement", "pref:placement", "keyboard/KeyboardController.kt#keysOnOther", "keyboard/KeyboardController.kt#otherScreen", "keyboard/KeyboardController.kt#keysScreen", "keyboard/KeyboardController.kt#KeyboardWords", paras = listOf(
            "Where the keys open for a box on the top screen. Bottom screen, the default: the keys fill the bottom screen, so the game keeps the top one. A line above the keys shows the text around the cursor. Same screen: the keys open at the bottom of the screen you are typing on, like a phone.",
            "A box on the bottom screen gets its keys on that screen. The Move up or Move down button above the keys sends them to the other screen for that box only; the next box follows this setting again.",
            "One screen, or docked with the bottom screen off: the keys take half the screen you see, with no Move button.")),
        // 1.5.1 (GitHub #169)
        card(NavCards.KB_COMPACT, "KeyboardPage.kt", "Words.kt#compactKeysLine", "keyboard/KeyboardSettings.kt#compactKeys", "pref:compact_keys", "keyboard/KeyboardController.kt#compactKeys", "keyboard/KeyboardController.kt#keysArea", paras = listOf(
            "On by default. With one screen, or docked on a TV, the keys open on half the screen you see, over the app. A line above them shows the text around the cursor, and the controller works as on the bottom screen.",
            "When the text box is in the lower half, the keys open on the top half instead. Keep a thin bar still works there, for the games that need it.",
            "Off: the keyboard opens like a phone's and the app moves up above it. A text box on a TV keeps its half-screen keys either way. A change counts the next time the keys open.")),
        // 1.5.1 (kb, GitHub #160): what the thin bar says (Full / Short / Empty)
        card(NavCards.KB_BAR, "KeyboardPage.kt", "Words.kt#thinBarLine", "keyboard/KeyboardSettings.kt#thinBar", "pref:thin_bar", "keyboard/KeyboardSettings.kt#chooseThinBar", "keyboard/KeyboardController.kt#strip",
            "keyboard/KeyboardSettings.kt#barHints", "pref:bar_hints", "Words.kt#barHintsLine", paras = listOf(
            "This matters only while the keys are on the other screen. On, the default: a thin bar stays on the screen you are typing on. It says where the keys are, what picks a key, what {key:START} does in this box, and that {keymenu:B} closes.",
            "Some games need a keyboard on their own screen: Eden's name boxes, for one, take the text the moment none is showing. Android then draws its black keyboard bar under the thin bar, and no app can hide that one.",
            "Off: no thin bar and no black bar, but those games take an empty name before you type. A change counts the next time the keys open.",
            "What the thin bar says: Full, the default, shows the hints above. Short says only where the keys are, on a lower bar. Empty keeps the bar, with nothing on it.")),
        card(NavCards.KB_DPAD, "KeyboardPage.kt", "KeyboardPage.kt#KeyboardPage", "keyboard/KeyboardSettings.kt#dpadKeys", "pref:dpad_keys", "keyboard/KeyboardUi.kt#legend", "keyboard/KeyboardController.kt#KeyboardWords", "keyboard/KeyboardController.kt#shiftTap", paras = listOf(
            "Off, the default: the left stick picks a key and the D-pad moves the text cursor. On: the D-pad picks a key and the left stick moves the cursor.",
            "{menu:A} types the lit key; hold it for accents. {menu:B} closes the keyboard, {menu:X} deletes and {menu:Y} types a space. Hold {btn:L2} for capitals, or tap it twice for caps lock. {btn:R2} switches between symbols and letters, {btn:L1} and {btn:R1} jump a word, {btn:START} does the box's Enter, and {btn:SELECT} changes the language.",
            "Push up from the top row to reach the buttons above the keys. The keyboard shows this list too: press its Buttons key, or click the left stick.",
            // 1.5.1 (kb, GitHub #160)
            "Hold the stick or the D-pad to keep moving. On the clipboard page, {menu:A} pastes the lit text, {menu:X} deletes it from the list. A combo can open the keys: Show the keyboard.")),
        card(NavCards.KB_NUMBERS, "KeyboardPage.kt", "KeyboardPage.kt#KeyboardPage", "keyboard/KeyboardSettings.kt#numberRow", "pref:number_row", "keyboard/KeyboardSettings.kt#chooseNumberRow", "keyboard/KeyboardLayouts.kt#hintFor", paras = listOf(
            "Off, the default: the numbers are on the ?123 page. Or hold a key of the top row and let go to type the small digit on it. On: a row of keys from 1 to 0 sits above the letters, on the letters page only. The small digits on the top row go, and holding those keys gives their accents instead.",
            "On the same screen the keyboard is a little taller while this is on, so the letter keys keep their size. With the controller, the key lit when the keys open is still the middle one of the letters. Up from the number row reaches the buttons above the keys. A change shows at once.")),
        // 1.5-beta4 (batch 7, swipe typing, GitHub D#123; H14)
        card(NavCards.KB_SWIPE, "KeyboardPage.kt", "keyboard/KeyboardSettings.kt#swipe", "pref:swipe", "keyboard/KeyboardSettings.kt#chooseSwipe", "keyboard/KeyboardUi.kt#glideGestures", "keyboard/Glide.kt#GlideDecoder", "keyboard/KeyboardController.kt#glided", "keyboard/KeyboardController.kt#glideLayout", seeAlso = listOf(NavCards.KB_SWIPE_BLOCK.id), paras = listOf(
            "On, the default: slide a finger across the letters and the word goes in when you lift. A tap still types one letter, and holding a key still gives its accents. The controller types as before.",
            "Swiped words get their spaces by themselves, and punctuation goes right after the word. The other words your swipe could be show above the keys until the next key: tap one to put it in instead. Backspace right after a swipe deletes the whole word.",
            "Swipe reads a word list for each language and learns nothing. It is not in Japanese, Chinese, Korean, Ukrainian, Arabic or Hebrew, nor in password and number boxes.")),
        card(NavCards.KB_SWIPE_BLOCK, "KeyboardPage.kt", "keyboard/KeyboardSettings.kt#swipeBlock", "pref:swipe_block", "keyboard/KeyboardSettings.kt#chooseSwipeBlock", "keyboard/Glide.kt#decode", "keyboard/WordList.kt#parse", seeAlso = listOf(NavCards.KB_SWIPE.id), paras = listOf(
            "On, the default: swipe never offers a swear word, not even among the other words above the keys. Off: a swear word goes in only when your swipe matches it best, and never shows among the other words.",
            "Slurs never come from swipe, whatever this says. Typing letter by letter types any word, as before.")),
        card(NavCards.KB_LOOK, "KeyboardPage.kt", "KeyboardPage.kt#KeyLookCard", "keyboard/KeyboardSettings.kt#keyStyle", "pref:kb_style", "ui/KeyboardLook.kt#KeyLook", "ui/KeyboardLook.kt#keyboardColoursFor", "ui/KeyboardLook.kt#blurs", seeAlso = listOf(NavCards.STYLE.id), paras = listOf(
            "How the keys of Wayfinder Keyboard and Keyboard & mouse look; each picture shows real keys in your colours. Plain, the default (after an update too): solid keys with no gloss. Glass: see-through keys with a gloss; on the other screen and on Keyboard & mouse the game behind them is blurred, when Android allows it. Black keys: black keys on a black board for OLED screens, with only the letters and the accent in colour.",
            "Appearance's Style doesn't change the keys, but with the app on Plain and High contrast on, in {place:appearance}, Plain and Black keys get it too. Keyboard & mouse's Guide tab keeps the app's own look. A change reaches open keys at once.")),
        card(NavCards.KB_COLOURS, "KeyboardPage.kt", "KeyboardPage.kt#KeyColoursRow", "KeyboardPage.kt#OwnKeyColours", "keyboard/KeyboardSettings.kt#keyColours", "pref:kb_colours", "ui/KeyboardLook.kt#OWN_DEFAULTS", "ui/KeyboardLook.kt#keyboardColoursFor", "ui/TokenArgb.kt#keyLetters", kind = I, parent = NavCards.KB_LOOK, paras = listOf(
            "Wayfinder's, the default, is Wayfinder's own blue, whatever colours the app uses. Each colour set after it puts that set on the keys, light or dark with the theme; the blue set is left out, as Wayfinder's is that blue. Your own… gives three pickers: the keys, the letters, and the accent used by Enter and Shift. With Black keys the keys stay black and only the letters and the accent change.",
            "If the letters are hard to read on your keys, the keyboard shows them in white or black and offers Fix the letter colour. Reset key colours, pressed twice, brings back slate keys, white letters and the blue accent.")),
        card(NavCards.KB_CLEAR, "KeyboardPage.kt", "KeyboardPage.kt#KeyClearRow", "keyboard/KeyboardSettings.kt#keyClear", "pref:kb_clear", "ui/KeyboardLook.kt#seeThrough", "ui/TokenArgb.kt#faceFloor", "const:TokenArgb.CLEAR_MAX", "const:TokenArgb.CLEAR_STEP", kind = I, parent = NavCards.KB_LOOK, paras = listOf(
            "How much of the game shows through the keys, up to {n:TokenArgb.CLEAR_MAX}, in steps of {n:TokenArgb.CLEAR_STEP}. Off, the default: the keys cover the game behind them.",
            "The letters, Enter and Shift, and the controller's ring stay solid. Each key keeps enough of its colour for its letters to stay readable over a white, black or busy game. With Glass keys on the other screen and on Keyboard & mouse, what shows through is blurred; otherwise it is sharp. It works with any key colours on the other screen's keys and on Keyboard & mouse, but not on the Guide tab.")),
        own("keyboard:languages", "Languages", S, HubPage.KEYBOARD, "KeyboardPage.kt", "KeyboardPage.kt#LanguageTile", "keyboard/KeyboardSettings.kt#toggleLayout", "keyboard/KeyboardSettings.kt#setLayouts", "pref:layouts", "keyboard/KeyboardLayouts.kt#defaultLayoutIds", "keyboard/KeyboardLayouts.kt#installSinceOf", "pref:install_since", "keyboard/Hangul2Set.kt#Hangul2Set", "keyboard/KeyboardUi.kt#composingLine", "const:Layouts.ALL", seeAlso = listOf(NavCards.LANGUAGE.id), paras = listOf(
            "The languages Wayfinder Keyboard types, {n:Layouts.ALL} in all. The ones you use come first, in the order the globe key steps through them; press one to turn it off. Add a language lists the others.",
            "At first you get your device's languages plus English (US), Japanese, Chinese or Korean among them only on a new install. Change language with the globe key, {btn:SELECT}, or by holding Space.",
            "Japanese turns romaji into kana and Chinese turns pinyin into characters. {btn:L1} or {btn:R1} picks a word, and so does a digit of the number row while it shows. In Japanese {menu:Y} converts and {btn:START} puts the word in; in Chinese {menu:Y} puts it in.",
            "Korean builds each syllable as you type; Shift gives ㄲ ㄸ ㅃ ㅆ ㅉ ㅒ ㅖ. Not offered: Traditional Chinese, Indic and Vietnamese.")),
        card(NavCards.KB_PADS, "DeckEditor.kt", "DeckEditor.kt#DeckEditorSection", "deck/DeckSettings.kt#autoPick", "pref:auto_pick", "deck/DeckSettings.kt#padFor", "deck/DeckSettings.kt#choose", "pref:per_app", "pref:last_pad", "deck/DeckPads.kt#recommendedPad", "deck/DeckShown.kt#open", paras = listOf(
            "On, the default: Keyboard & mouse opens on the pad that fits the app in front. RetroArch gets the Emulator pad, streaming apps the Trackpad, PC emulators such as GameNative the PC keys, video apps the Video pad and music apps the Media pad; any other app goes by the kind it declares, else the PC keys. Pick another pad in an app and that app keeps your choice.",
            "Off: it always opens on the last pad you used; the choices made for each app are kept for when you turn it back on. Either way, a pad hidden in Which pads show is never opened: the last pad you used opens instead, or the first one shown.")),
        card(NavCards.KB_SHOWN, "DeckEditor.kt", "DeckEditor.kt#PadsShownCard", "deck/DeckShown.kt#togglePad", "deck/DeckShown.kt#open", "deck/DeckShown.kt#tabs", "deck/DeckShown.kt#next", "deck/DeckShown.kt#oneMode", "pref:pads_hidden", "pref:modes_hidden", paras = listOf(
            "Which pads and trackpad modes Keyboard & mouse shows: all of them, the default. Press a pad's tile to hide its tab, and again to show it. A hidden pad leaves the tabs and {btn:L1} and {btn:R1} skip it; an app that would open on it opens on the last pad you used, or the first one shown, and keeps its own pick for later. The Guide tab always stays.",
            "Trackpad modes work the same way: the trackpad's mode button steps through the ones shown, and with one left it stays in that mode. At least one pad and one mode always stay shown. While My pad is hidden, its buttons can still be made below.")),
        card(NavCards.KB_SPEED, "DeckEditor.kt", "DeckEditor.kt#DeckEditorSection", "deck/DeckSettings.kt#pointerSpeed", "pref:pointer_speed", "deck/PointerSpeed.kt#PointerSpeed", "const:PointerSpeed.MIN", "const:PointerSpeed.MAX", "const:PointerSpeed.DEFAULT", "MouseMode.kt#remap", "deck/DeckSettings.kt#speedSide", "pref:speed_side", paras = listOf(   // 1.5.1 (panel): GitHub #166, the buttons' side
            "How far the pointer moves for a finger on Keyboard & mouse's trackpad, in Mouse and Touch. {n:PointerSpeed.MIN} is the slowest and {n:PointerSpeed.MAX} the fastest; {n:PointerSpeed.DEFAULT}, the default, is the speed it always had. The plus and minus beside the trackpad change the same setting.",
            "The plus and minus buttons sit on the right of the trackpad, the default. On the left keeps them away from your right hand. Off removes them and gives the trackpad their room; the speed changes only here.",
            "Direct has no speed: there the trackpad is the game's screen, one to one. A stick set to Mouse in Game controls has its own Pointer speed, on the same scale. Mouse mode's pointer moves at this speed.")),
        // 1.5.1 (disc): GitHub D164
        card(NavCards.KB_EDGE, "DeckEditor.kt", "deck/InputDeck.kt#Trackpad", "deck/EdgeScroll.kt#EdgeScroll", "deck/DeckSettings.kt#edgeScroll", "pref:edge_scroll", paras = listOf(
            "On: in Mouse, the trackpad has a narrow strip along its right edge, marked with arrows. Drag a finger up or down in it to scroll, like a mouse wheel; a tap there still clicks. Two fingers still scroll anywhere.",
            "Off (the default): the whole trackpad moves the pointer. Touch and Direct have no strip.")),
        card(NavCards.KB_MYPAD, "DeckEditor.kt", "DeckEditor.kt#DeckEditorSection", "DeckEditor.kt#AddCustomKey", "DeckEditor.kt#parseCombo", "DeckEditor.kt#CustomKeyRow", "deck/DeckSettings.kt#custom", "pref:custom", "deck/VirtualInput.kt#type", "DeckEditor.kt#keyPressText", "DeckEditor.kt#KeyCapture", kind = S, paras = listOf(
            "Your own buttons for the My pad tab of Keyboard & mouse. Each one either types a text you save, or presses keys, like a PC game's quick save. Pick Types text or Presses keys, give it a name, then write the text, or press the keys on any keyboard. With none yet, examples are one press away.",
            "Write keys with a plus between them: Ctrl, Alt, Shift or Win, then one key, such as Esc, Enter, Tab, Space, an arrow, PgUp, F1 to F12, a letter or a digit (Ctrl+Z, Alt+Enter). A nameless button takes the start of what you wrote. Delete asks twice. A text skips the letters a PC keyboard can't type, such as é or emoji.")),
        // ── 3.15 Quick panel ──
        card(NavCards.PANEL_AYN, "PanelShortcutsPage.kt", "PanelShortcutsPage.kt#PanelShortcutsPage", "pref:ayn_button_ours", "pref:ayn_tap", "ForegroundAppService.kt#aynButtonKey", "ForegroundAppService.kt#padAyn", "ForegroundAppService.kt#onAynButton", "ForegroundAppService.kt#toggleQuickPanel", "PanelShortcuts.kt#place", "Features.kt#allows", seeAlso = listOf(NavCards.COMBOS.id, NavCards.FEATURES_PANEL.id), paras = listOf(
            "On, the default: a tap on the AYN button opens Wayfinder's quick panel, until you give the tap another action. It opens on the bottom screen, waking it if it is dark; docked, on the screen the TV shows. Close it with {btn:AYN}, its close button or, while it has the controller, {menu:B}.",
            "On, its tap, hold and double tap can each do an action you pick, and it starts AYN combos: see {path:combos}. A connected controller's AYN button, like a DualSense's Mute, does the same.",
            "Off: the AYN button opens AYN's drawer and none of that runs. A combo set to Quick panel still opens the panel while More combos is on, in {place:features}.")),
        card(NavCards.PANEL_TAKES, "PanelShortcutsPage.kt", "PanelShortcutsPage.kt#PanelShortcutsPage", "pref:panel_takes_controller", "QuickPanelWindow.kt#show", "PanelShortcuts.kt#takes", "ForegroundAppService.kt#toggleQuickPanel", "ForegroundAppService.kt#onQuickPanelClosed", paras = listOf(
            "On, the default: while the quick panel is open it has the controller. The D-pad and {menu:A} move around it and {menu:B} closes it. When it closes, the controller goes back where it was, and a controller lock comes back as it was, unless the panel's Controller lock shortcut changed it. When the panel is a sheet beside a game on the top screen, a tap beside it closes it too.",
            "Off: the panel is touch only. The game keeps the controller while it is open, and beside the top screen's sheet your taps reach the game. Close it with {btn:AYN} or its close button.",
            "Docked to a TV or monitor, the panel takes the controller either way.")),
        // 1.5.1 (disc): GitHub D165
        card(NavCards.PANEL_TV_HOME, "PanelShortcutsPage.kt", "ButtonEngine.kt#TvHomeRules", "ButtonEngine.kt#resolveTaps", "ForegroundAppService.kt#homeOpensPanel", "ForegroundAppService.kt#nativePress", "pref:tv_home_panel", "Dock.kt#docked", "ExtPadsCtl.kt#seatPadHere", "PanelShortcuts.kt#takes", paras = listOf(
            "On (the default): one tap of {btn:HOME} on a connected controller, like an Xbox or PS button, opens the quick panel, so there is no need to hold it. Docked on a TV or monitor, any tap of {btn:HOME} does it, and the panel shows on the TV. A tap with the panel open goes home, like a console's guide button.",
            "The Thor's own {btn:HOME} in your hands still goes home. Undocked, the panel must take the controller (the card above). A tap you set on Combos and a {btn:HOME} set to Game + combos still win, and holding {hold:HOME} still shows your combos. Off: it goes home.")),
        card(NavCards.PANEL_CARDS, "PanelShortcutsPage.kt", "PanelShortcutsPage.kt#PanelShortcutsPage", "PanelArrange.kt#ArrangeCards", "PanelArrange.kt#ArrangeHelp", "PanelCards.kt#NAMES", "PanelCards.kt#reset", "PanelCards.kt#SIZES", "pref:cards", "pref:card_sizes", "QuickPanelWindow.kt#ArrangeFace", kind = S, paras = listOf(
            "Which cards the quick panel shows, top to bottom: This app's settings, Screen modes, Brightness and volume, Details, Media, Shortcuts and Frame rate. Details, Media and Frame rate start under the line, off the panel.",
            "By touch, hold a card and drag it; drop it under the line to take it off, or drag one up to add it. With a controller, {menu:A} picks a card up, the D-pad moves it, {menu:A} drops it and {menu:B} cancels the move; {menu:Y} changes the size of Details, Media and Frame rate.",
            "Choose… under Details picks its readings. Back to the default asks twice. Each change is saved as you drop the card, and the panel's own Arrange edits the same cards.")),
        // 1.5-beta3 (panel rework): the panel's pages, arranged on the panel itself (PanelPages.ON)
        card(NavCards.PANEL_ARRANGE, "PanelShortcutsPage.kt", "PanelShortcutsPage.kt#PanelShortcutsPage", "PanelShortcutsPage.kt#PanelArrangeCard", "PanelPages.kt#PanelGridRules", "PanelPages.kt#PanelMigration", "PanelPages.kt#WidgetCatalog", "PanelGrid.kt#ArrangeKeys", "PanelGrid.kt#PanelPageRow", "PanelTutorial.kt#PanelTourRules", "pref:pages", "pref:page_now", "pref:row_clock", "pref:row_numbers", "pref:panel_tour_seen", "const:PanelGridRules.MAX_PAGES", "const:PanelDims.MAX_ROW_NUMBERS", "const:PanelDims.EDGE_HOLD_MS", "PanelPageEdit.kt#PageNameCodec", "PanelPageEdit.kt#PageTemplates", "PanelPageEdit.kt#PanelPageRules", "PanelPageSheets.kt#NewPageSheet", "PanelPageSheets.kt#PageOptionsSheet", seeAlso = listOf(NavCards.PANEL_AYN.id), paras = listOf(
            // 1.5.1 (custom pages): the + and Page options in the fourth paragraph; rewritten to stay under the word cap.
            // Panel polish round 4 (A4): X on any name, A on the page in view's, a long press (A on another name shows it)
            "The quick panel is pages that fit the screen: nothing scrolls. {btn:L1}, {btn:R1}, a swipe or a page name change the page.",
            "Arrange changes it in place and saves as you go. {menu:A} lifts one, the D-pad moves it, {menu:A} drops it: the others make room. {menu:B} puts it back.",
            "On an empty spot, {menu:A} lists what fits. {menu:Y} removes one; {menu:X} opens its size, and for Details On every page. By touch: hold and drag, tap for options.",
            "The + after the names adds a page, up to {n:PanelGridRules.MAX_PAGES}. {menu:X} on a page name ({menu:A} on this page's) or a long press renames, moves or deletes it. {btn:R1} carries a lifted one to the next page; by touch, hold it at the edge.",
            "The clock sets the top row: the clock and up to {n:PanelDims.MAX_ROW_NUMBERS} numbers. Show me how replays the guide; Reset the panel brings back the default.")),
        own("panel:shortcuts", "Shortcuts", S, HubPage.PANEL, "PanelShortcutsPage.kt", "ShortcutGridEditor.kt#ShortcutGridEditor", "ShortcutGridEditor.kt#ChosenGrid", "ShortcutGridEditor.kt#AvailableGrid", "ShortcutGridEditor.kt#ArrangeLegend", "ShortcutGridEditor.kt#DescriptionCard", "PanelShortcuts.kt#DEFAULT", "PanelShortcuts.kt#allowed", "PanelShortcuts.kt#blocked", "PanelPages.kt#PanelGridRules", "pref:tiles", "PanelShortcuts.kt#ShortcutReasons", "ScreenGate.kt#NEEDS_TWO", paras = listOf(
            "Shortcuts are one cell each, on any page of the quick panel. Add, move and remove them in Arrange, on the panel itself; A shortcut that opens… in its list adds one for an app, an app pair or a Wayfinder page.",
            "A shortcut that can't act now stays on its page, dimmed, and a press says why: its part is off in {place:features}, or it needs two screens.",
            // GitHub #153: ShortcutReasons.of with the layout (swap, lock, pairs, bottomoff, deck)
            "With one screen or on a TV, those are Move / swap apps, Controller lock, App pairs, Bottom screen and Keyboard & mouse. Unplug the TV and they work again.")),
        // ── 3.16 Features ──
        own("features:setup", "Two setups", S, HubPage.FEATURES, "Hub.kt", "Hub.kt#SetupChoice", "Features.kt#justScreens", "Features.kt#everything", "Features.kt#screensAsks", "Features.kt#sheetAfterEverything", "Features.kt#sheetChosen", "pref:lite_sheet_before", "pref:lite_layer_before", paras = listOf(
            "Each choice sets Wayfinder up in one press. Just switching screens keeps screen switching, which is always on, and turns every part below off: More combos, the quick panel, Game controls, Keyboard & mouse and Stick lights. It also stops “Your combos” on the bottom screen. When some parts are on, it asks for a second press first.",
            "Everything turns every part back on. Game controls go back to where they ran before, or to Games you set up. “Your combos” comes back only if Just switching screens turned it off, and a choice made since on {path:screens:opens} wins.",
            "Nothing is deleted either way.")),
        own("features:combos", "More combos", C, HubPage.FEATURES, "Hub.kt", "Features.kt#SCREEN_ACTIONS", "Features.kt#allows", "Features.kt#enableMoreCombos", "pref:feat_combos", paras = listOf(
            "On (the default): every combo you set works. Off: only the screen-switching combos work. They are Back, Recent apps, Close background apps, Move / swap apps, sending or locking the controller, Home on a screen, closing an app on either screen, turning the top or the bottom screen off and on, your Open combos, and Nothing. Both screens dark is not one of them.",
            "Your other combos are kept and come back when you turn it on. Game controls' and Keyboard & mouse's combos need it on. A combo set to Quick panel still works while {path:panel:ayn} is on.")),
        card(NavCards.FEATURES_PANEL, "Hub.kt", "Hub.kt#FeaturesPage", "AppSettings.kt#setAynButtonOursOn", "pref:ayn_button_ours", "Features.kt#justScreens", "Features.kt#everything", seeAlso = listOf(NavCards.PANEL_AYN.id), paras = listOf(
            "The quick panel is what the AYN button opens: brightness and volume, performance, the fan, live readings and your shortcuts. On (the default): a tap of the AYN button opens it. Off: the AYN button opens AYN's own drawer, as without Wayfinder.",
            "This card says which, and its row takes you to the one switch, {path:panel:ayn}. Just switching screens turns it off and Everything turns it back on.")),
        card(NavCards.FEATURES_GC, "Hub.kt", "Hub.kt#FeaturesPage", "PadLayerCtl.kt#appsOwnOn", "PadLayerCtl.kt#Mode", "Features.kt#gameControls", "Features.kt#justScreens", "Features.kt#everything", seeAlso = listOf(NavCards.LAYER.id), paras = listOf(
            "Game controls give each game its own buttons, sticks, gyro and macros, opened with {combo:GAME_CONTROLS} in a game. This card's row says where they work now: Everywhere, Games you set up, or Off when they work nowhere. It says Apps set to On when they work nowhere but an app has its own set to On.",
            "Press the row to change it at {path:layer}, its one place. A new install starts with Games you set up (the default); an update keeps its choice, or Everywhere from a version that had none. Just switching screens sets Nowhere; Everything brings back where they ran before, or Games you set up.")),
        own("features:deck", "Keyboard & mouse", C, HubPage.FEATURES, "Hub.kt", "Features.kt#enableDeck", "Features.kt#allows", "pref:feat_deck", "SearchIndex.kt#search", "Features.kt#justScreens", "ScreenGate.kt#TV_KEYS_MOUSE", "MouseMode.kt#MouseMode", "MouseMode.kt#MouseModeRules", "ButtonEngine.kt#clicksDown", seeAlso = listOf(NavCards.KB_PADS.id), paras = listOf(
            "Keyboard & mouse puts keys, a trackpad and the game's guide on the other screen, opened with {combo:KEYBOARD} in a game or with its quick panel tile. On (the default): its combo and its tile work; the combo also needs More combos on.",
            "Off: its combo does nothing, its tile is hidden and Search leaves its action out. Your pads, pointer speed and own buttons are kept, with their settings on {path:keyboard:deck}. Just switching screens turns it off and Everything turns it back on.",
            // GitHub #153: the deck needs the other screen (ScreenGate KEYBOARD, ShortcutReasons deck)
            // 1.5-beta4 (item 8, H9 iii a): there its combo turns Mouse mode on and off instead (ScreenGate's redirect)
            "It needs two screens. With one screen or on a TV, {combo:KEYBOARD} turns Mouse mode on and off instead. A USB or Bluetooth keyboard and mouse work as usual.",
            // 1.5-beta4 (2026-12-03): Mouse mode's controls and its stick-click hold
            "In Mouse mode {btn:R2} clicks (held, it drags) and {btn:L2} right clicks. Holding {btn:L3} and {btn:R3} for {s:MouseModeRules.HOLD_MS} turns it on or off on any controller; a tap stays the game's.")),
        own("features:lights", "Stick lights", C, HubPage.FEATURES, "Hub.kt", "Features.kt#enableLights", "pref:feat_lights", "CardShown.kt#pageShown", "GamePage.kt#GameAppSections", paras = listOf(
            "On (the default): Wayfinder drives the lights around the sticks, with its effects, its colours and each game's own lights. Off: Wayfinder leaves AYN's own lights alone, and Stick lights leaves the More page, Search and the games' pages. Your light settings are kept for when you turn it back on.")),
        // ── 3.17 Help & status ──
        card(NavCards.A11Y, "Hub.kt", "Hub.kt#HelpPage", "Setup.kt#enableService", "ForegroundAppService.kt#turnOff", "PadLayerCtl.kt#pauseForOff", kind = R, paras = listOf(
            "Wayfinder does its work inside Android's accessibility service: it sees which app is on each screen and reads the controller. While it runs, this row says working and a press opens Android's accessibility settings. While it is off, a press turns it back on through the Thor's system service, or opens Android's settings if that can't be reached.",
            "Turn off, pressed twice, is for a game that refuses to run beside an accessibility app. Wayfinder then stops Game controls, gives AYN's own controller back and turns its service off. Your settings stay, and this row turns it back on. After it is back on, an emulator left running may wait on the old controller: close it and open it again.")),
        own("help:setup", "Setup checks", S, HubPage.HELP, "Hub.kt", "Tutorial.kt#SetupChecks", "Tutorial.kt#setupAllOk", "Tutorial.kt#layerOk", "const:SetupCheckTimes.EVERY_MS", paras = listOf(
            "The same checks as the tour's Quick setup, read again every {s:SetupCheckTimes.EVERY_MS}. Each line says it is fine, or has a button that fixes it: Wayfinder's service, its status notification, Android's battery optimisation, {path:home2}, Wayfinder Keyboard, the Thor's system service and Game controls.",
            "Wayfinder Keyboard is optional: your own keyboard stays. Game controls count as fine while they run, while they wait for the games you set up, or when you chose Nowhere. If the system service stays out of reach after Check again, turn off “Force SELinux” in the Thor's settings, then restart the Thor.")),
        card(NavCards.HELP_ACCESS, "Hub.kt", "Hub.kt#HelpPage", "PServiceBridge.kt#isAvailable", kind = R, paras = listOf(
            "Moving apps quickly, brightness, sleep actions, Game controls and many other parts need system commands. Wayfinder runs them through the Thor's own system service, the one behind AYN's “Run Script as Root”, so no root is needed. Root or Shizuku count here too if you have them.",
            "Press the row to check again. If it stays unreachable, turn off “Force SELinux” in the Thor's settings, then restart the Thor; it is off out of the box.")),
        card(NavCards.HELP_LAYER, "Hub.kt", "Hub.kt#HelpPage", "PadLayerCtl.kt#set", kind = R, paras = listOf(
            "Game controls work through the input layer: a copy of the Thor's controller that Wayfinder gives to games in place of AYN's own, so it can change their buttons. This row shows its state.",
            "Working means games get the copy; compatibility mode means AYN's controller didn't restart and stays, hidden from games. “off: press to turn it on” means {path:layer} is set to Nowhere. “off for this app” means it doesn't run for the app that has the controller. Stopped gives the reason.",
            "A press on a stopped layer tries again, and from Nowhere it goes back to where it ran before, or Everywhere. For an app it is off for, a press changes nothing.")),
        own("help:others", "Other apps on this Thor", S, HubPage.HELP, "Hub.kt", "OtherApps.kt#detected", "OtherApps.kt#toWarn", "Tuners.kt#installed", "ClusterTune.kt#press", paras = listOf(
            "Shown only when another app does the same job as part of Wayfinder. Handled means Wayfinder steps aside by itself. With ClusterTune, or any app limiting the CPU, it leaves the CPU alone, and with Pulse also the GPU, the fan and the refresh rate. With SleepManager, its sleep actions and lid guard stay off unless you turn them on.",
            "With ClusterTune 1.5 or later, the quick panel's ClusterTune tile switches its profiles.",
            "Can conflict means both would act: Mjolnir on the Home button, BiFrost on the stick lights, OdinTools on performance and the fan. Listed only while active, not just installed, and BiFrost only while Stick lights isn't on AYN's own. Each row opens the page where you choose.")),
        own("help:black", "Bottom screen stays black", C, HubPage.HELP, "Hub.kt", "ForegroundAppService.kt#repairBottom", "ForegroundAppService.kt#toggleSecondScreen", "ForegroundAppService.kt#onRawDoubleTap", "BlackScreen.kt#BottomRepair", "AynModeWatch.kt#AynModeWatch", paras = listOf(
            "Double tap a black bottom screen to turn it back on. It works whatever made it black: Wayfinder's own blank, AYN's bottom screen off mode, its panel's power cut by another app or tool, or a brightness near zero. All but the first need the Thor's system service, which reads the touches. While {path:panel:ayn} is on, AYN's bottom screen off mode is undone as it comes on, unless you just chose it in AYN's drawer.",
            "Turn it back on does the same, touch or no touch, and a brightness near zero goes back to a low level you can see. Still dark? A pop-up on the top screen says to lock the Thor and wake it.",
            "“Bottom screen off / on” does the same while the screen is dark. If only one app stays black, move it to the top screen and back.")),
        // 1.5 (GitHub #159): the Screen log. 1.5.1 (ram-c): and what Android closed for memory (MemLog)
        card(NavCards.HELP_SCREEN_LOG, "Hub.kt", "Hub.kt#ScreenLogCard", "ScreenLog.kt#ScreenLog", "AynModeWatch.kt#AynModeWatch", "const:ScreenLogRules.MAX_LINES", "MemLog.kt#MemLog", paras = listOf(
            "What the screens did lately: sleep and wake, each screen going off and on, Wayfinder's own blank and why, AYN's own bottom screen off and what Wayfinder did about it. It keeps the last {n:ScreenLogRules.MAX_LINES} lines on this Thor. It never records what is on the screens, only the name of an app whose rule turned the bottom screen off.",
            "Copy report copies the Thor's model, Wayfinder's version, the settings that matter here and the whole log, ready to paste into a bug report. It can name apps you use, so read it before you post it.",
            "It also notes when Android closed Wayfinder, your game or your home app to free memory, and why, when the system log still says. Other apps closed this way are only counted. Copy report adds those of the past week.")),
        // 1.5.1 (ram-g): the Gentler memory killer. 1.5.1 (final review): the crash guard counts awake time from the user's turn-on
        card(NavCards.MEM_GUARD, "Hub.kt", "Hub.kt#MemGuardCard", "MemGuard.kt", "MemGuardRules.kt#PerfConfigEdit", "MemGuardRules.kt#MemGuardRules", "pref:on", "const:MemGuardRules.BOOT_DELAY_MS", "const:MemGuardRules.STABLE_MS", paras = listOf(
            "Android closes apps when memory looks short. On the Thor it acts after a tiny slowdown, so a loading game can close Wayfinder or your bottom screen app.",
            "On: Android waits ten times longer before closing an app, twice as long for the game in front. Wayfinder sets it at a quiet moment, never while an app opens, and again {min:MemGuardRules.BOOT_DELAY_MS} after each start of the Thor. Off (the default): nothing changes.",
            "If memory runs out, the Thor may freeze or restart instead. A restart within {min:MemGuardRules.STABLE_MS} of awake time after you turn it on turns this off.",
            "Nothing is written to the Thor: a restart undoes it, also after uninstalling Wayfinder. It needs the Thor's system service.",
            // 1.5.1: Thor Guard's Memory hash-checks the file this bind-mounts, then refuses (and ours would undo its edit)
            "It can't be used together with another memory tool, such as Thor Guard's Memory.")),
        card(NavCards.BACKUP, "Hub.kt", "Hub.kt#BackupSection", "Backup.kt#FILES", "Backup.kt#make", "ProfileShare.kt#save", "ProfileShare.kt#send", "const:Backup.MAX_BYTES", kind = R, paras = listOf(
            "Back up now saves one file in Download / Wayfinder, named with the date and time. Send a backup… makes the same file and hands it to another app, like Drive or mail.",
            "A backup holds your combos, app and game controls, your controllers' settings and their own controls, the quick panel, the keyboards, stick lights, app pairs, sound, sleep, your Guide notes and pins, and Wayfinder's other settings. It never holds what changes by itself, like the sleep state or the performance in use, nor what the Guide's sites saved.",
            "A file over {n:Backup.MAX_BYTES} is never made, since a restore couldn't read it.")),
        own("help:restore", "Restore from a file…", R, HubPage.HELP, "Hub.kt", "Hub.kt#RestoreDialog", "Backup.kt#read", "Backup.kt#restoreAll", "Backup.kt#restoreMappings", "Backup.kt#restartApp", "BackupRules.kt#keptOnRestore", paras = listOf(
            "Opens Android's file picker in Download / Wayfinder, then shows what the file holds before anything changes. The sheet opens on Cancel.",
            "A backup that this Wayfinder made on this Thor restores everything: what you have now is replaced, and Wayfinder restarts. Your automatic backups' choice and folder stay as they are, and so does what you picked for the gesture bar, but not the navigation bar switch.",
            "Any other file only gives back game controls, yours and your controllers' own: a file from another Thor, a reinstall, cleared data or an edited file. They are checked like a shared file: Wayfinder actions and system keys are removed, and macros come in switched off. Its combos and settings are never taken.")),
        card(NavCards.AUTO_BACKUP, "Hub.kt", "AutoBackup.kt#onScreenOff", "AutoBackup.kt#runNow", "AutoBackup.kt#due", "AutoBackup.kt#toRemove", "AutoBackup.kt#statusLine", "AutoBackup.kt#setFolder", "Hub.kt#BackupSection", "pref:auto_backup", "const:AutoBackup.KEEP", paras = listOf(
            "Saves the same file as Back up now into a folder you pick, Every day or Every week. The first time, Android's folder picker asks for the folder; the Folder row changes it later. Off (the default): you back up by hand.",
            "A backup that is due is made the next time the screen turns off, while Wayfinder runs. The last {n:AutoBackup.KEEP} automatic files are kept and older ones removed; files you saved yourself are never touched.",
            "The card says when the last one was made, or why it wasn't: the folder went away, or the backup is too big to restore. A cloud folder works only if your own sync app provides it.")),
        card(NavCards.UPDATES, "Hub.kt", "UpdateCheck.kt#check", "UpdateCheck.kt#setEnabled", "UpdateCheck.kt#newer", paras = listOf(
            "On (the default): at most once a day, when you open Wayfinder, it asks GitHub for the number of the latest release; nothing about you is sent. When a newer one is out, “Update available” shows next to Ready: press it to open the release page. Turning this on checks at once.",
            "A test version is told about the full release that follows it, never about another test version. Off: Wayfinder never checks, and new versions are on the GitHub page.")),
        card(NavCards.GUIDE_DATA, "Hub.kt", "GuideCache.kt#clearSiteData", "Hub.kt#HelpPage", kind = R, paras = listOf(
            "The Guide in Guide & notes is a small browser. Sites you open there can keep cookies, stored data and cached pages, in one store for every game. This removes all of it, so sites forget your sign-ins, cookie choices and checks.",
            "Your pinned pages, their offline copies and your notes stay. It asks for a second press first.")),
        card(NavCards.GUIDE_COPIES, "Hub.kt", "GuideCache.kt#copies", "GuideCache.kt#dropCopies", "Hub.kt#HelpPage", kind = R, paras = listOf(
            "A pinned Guide page keeps an offline copy, so it opens without the internet. This removes every copy to free space, after a second press; the row says how many there are, and with none a press does nothing.",
            "The pins and your notes stay, and each copy is saved again the next time its page loads online.")),
        // ── More › Language (1.5-beta3 step K, F28) ──
        card(NavCards.LANGUAGE, "Hub.kt", "Hub.kt#LanguagePage", "AppLanguage.kt#pick", "AppLanguage.kt#languages", paras = listOf(
            "The language of Wayfinder's own words. English (the default) stays until you pick another, whatever the Thor's own language is. Each language is listed in its own name; one marked Partial shows English where its words are missing.",
            "Android's Settings, under Apps, Wayfinder, Language, sets the same choice. The keyboards' typing languages are set on the Keyboard page.")),
        // ── 3.18 a game's or an app's page ──
        own("game:opens", "Opens on", C, GAME, "GamePage.kt", "GamePage.kt#GameAppSections", "AppConfigStore.kt#Route", "ForegroundAppService.kt#maybeRoute", paras = listOf(
            "The screen this app opens on when it starts. Any screen (the default) lets Android choose. Top or Bottom moves it there as it opens, from the launcher, a quick panel tile or a combo, and wakes that screen if Wayfinder had turned it off.",
            "If the app is already on a screen, it stays there, and moving it yourself later is not changed. Like every setting in this part of the page, it is the whole app's: on a game's page it applies to the whole emulator.")),
        card(NavCards.APP_COMBOS, "GamePage.kt", "AppConfigStore.kt#ButtonsMode", "Controls.kt#effective", "Controls.kt#backToGame", "ControlsScreen.kt#saveBinding", "ForegroundAppService.kt#combosOffApp", seeAlso = listOf(NavCards.COMBOS.id), paras = listOf(
            "Which Wayfinder combos work while this app has the controller. Usual (the default): your combos from {path:combos}. Custom: combos just for this app; picking it opens their editor, and Edit its combos opens it later.",
            "A combo set there replaces your usual one with the same buttons or the same action, and one removed there is free in this app only. Off: no Wayfinder combo here; {btn:HOME} and {btn:BACK} do what Android does, and holding {hold:HOME} says combos are off. The AYN button's tap, hold and double tap still work.",
            "It applies to the app on the screen that has the controller.")),
        own("game:guide", "Guide & notes", C, GAME, "GamePage.kt", "GamePage.kt#GameAppSections", "ForegroundAppService.kt#maybeOpenCompanion", "ForegroundAppService.kt#openCompanionNow", "ForegroundAppService.kt#openCompanion", "CompanionActivity.kt#keyFor", seeAlso = listOf(NavCards.GUIDE_DATA.id), paras = listOf(
            "When this app comes to the top screen, Guide & notes opens on the bottom screen. That screen must be free: on its home screen, not turned off and not used by the game itself. It holds a web guide for the game and your notes, kept per game inside an emulator. Off (the default): no guide beside it.",
            "Open it now opens it at once on the bottom screen, or on the top one when a two-screen game covers the bottom. The button is on Wayfinder's pages only, not in a game. Opening it needs the Thor's system service. The guide loads its pages from the internet.")),
        card(NavCards.APP_LIGHTS, "GamePage.kt", "GamePage.kt#GameAppSections", "HubRoutes.kt#lightsFor", "LightsPage.kt#LightsPage", kind = R, paras = listOf(
            "The stick lights this app uses, and the way to where they are set. On a game's page opened from Games, it opens the lights of the whole emulator. In a game, it opens Game controls' Performance, where you pick this game's own lights.",
            "Its value says what they are now: the effect set for it, or Usual with the effect it takes from your usual lights.")),
        card(NavCards.APP_MOVE, "GamePage.kt", "AppConfigStore.kt#reopensOnMove", "ForegroundAppService.kt#launchOnDisplay", paras = listOf(
            "What happens when you move or swap this app to the other screen. Keep running: it moves live and keeps its place. Reopen: it closes and opens again on the other screen, so its tabs and state reload; try it for an app that misbehaves after a move. The controller: {path:gc:move}.",
            "Automatic (the default): Reopen for Firefox and the browsers built on it, which can crash after a live move. Keep running for every other app; the choice says which. Reopening needs the Thor's system service. Only your own move or swap reopens: App pairs, Opens on and a combo that opens it move it live.")),
        // 1.5-beta3 b3zb: Game settings' half of "when the app moves"
        card(NavCards.GC_MOVE, "RemapScreen.kt#MorePanel", "AppConfigStore.kt#followMove", "AppSettings.kt#focusFollowsMove", paras = listOf(
            "When you move or swap this app to the other screen, does the controller follow it? Usual (the default) follows {path:screen}. Goes with it, or Stays. With the controller set to Always top or Always bottom, it stays.",
            "Whether the app keeps running or reopens there: {path:game:move}.")),
        card(NavCards.APP_BACK, "GamePage.kt", "GamePage.kt#GameAppSections", "Controls.kt#backToGame", "Controls.kt#effective", "RetroArchBack.kt#usesBack", "RetroArchBack.kt#holdsBack", paras = listOf(
            "Who gets the controller's {btn:BACK} in this app. Wayfinder: {btn:BACK} keeps its taps, hold and combos. The game: every {btn:BACK} goes to the app, held too, and no {btn:BACK} combos work here.",
            "Automatic (the default) gives it to RetroArch when RetroArch's own settings put something on {btn:BACK}, and to Wayfinder in every other app. The choice says which in brackets. While Game controls run, RetroArch gets it only when it holds {btn:BACK} itself, as a hotkey or a hold.",
            "{btn:BACK} pressed while you hold a game button reaches the app either way, for menus like RetroArch's. With Wayfinder, a single {btn:BACK} tap still reaches the app as a Back, unless a combo uses the tap.")),
        // ── Game controls (1.5-beta3 b3zb 2026-11-29): the sheets Y opens there (GameKeys'
        // rule: the focused row's, else the open panel's, else the drawing's part's, else the page's), on a game's page, over a
        // game and in a controller's every-game editor (gc(): GAME_CONTROLS_PAGES). Reset is X held (GameKeys.RESET_HOLD_MS) ──
        gc(GameKeys.Sheet.PAGE, "Game controls", C, "RemapScreen.kt", "RemapScreen.kt#GameControls", "PanelSlot.kt#legend", "GamePageRules.kt#doorWords", "GameKeys.kt#RESET_HOLD_MS", "const:GameKeys.RESET_HOLD_MS", seeAlso = listOf(NavCards.LAYER.id), paras = listOf(
            "Gives this game, or this whole app, its own buttons, sticks, gyro and macros while it has the controller. The drawing is the controller, with each change beside its part.",
            "Walk the drawing with the D-pad: {menu:A} opens a part, and {menu:Y} on any control explains it. To reset a part, hold {menu:X} for {s:GameKeys.RESET_HOLD_MS}: a ring fills, and letting go sooner cancels. In a panel, hold {menu:X} anywhere, or its Reset.",
            "With two controllers or more, {btn:L1} and {btn:R1} pick another one. Change a button finds a part when you press it; {btn:HOME} cancels. Except on a controller's own controls, the button under the drawing goes down to the app's own settings: Lights and more lands on its stick lights, More settings at their top.",
            "Nothing is changed at first (the default): every control works as usual. Changes do nothing where Game controls are off for this app.")),
        gc(GameKeys.Sheet.FACE, "Face buttons", C, "RemapScreen.kt#GameFacePills", "RemapScreen.kt#setFace", "GameTabs.kt#faceOptions", "GameTabs.kt#faceLabel", paras = listOf(
            "Which face button positions this game gets. Usual (the default) keeps the positions this controller has everywhere else. The other choice swaps them for this game only: Xbox when Usual is Nintendo, Nintendo when it is Xbox, PlayStation on a PlayStation controller.",
            "Only what the game reads changes; the names on the buttons stay. It needs Game controls on in this app. On a controller's tab, a pick gives that controller its own controls.")),
        gc(GameKeys.Sheet.TABS, "Controls for", R, "RemapScreen.kt#ControllerTabItem", "Words.kt#tabMark", "GameTabs.kt#order", "ExtRules.kt#KeepPlace", seeAlso = listOf(NavCards.ORDER.id, NavCards.KEEP_PLACE.id), paras = listOf(
            "With a controller connected, each one has a tab: the Thor first, then each controller by player. The word after a controller's name says whose controls it plays here.",
            "Thor's: the Thor's controls for this game. Own: controls of its own. Plain: its buttons as they are. Away: it went off; its controls are kept, and {path:keepplace} says how long it keeps its player place.")),
        gc(GameKeys.Sheet.OWN, "Which controls", R, "RemapScreen.kt#WhichControlsPanel", "GameTabs.kt#whichControls", "GameTabs.kt#chip", "GameTabs.kt#useThorsAgain", "Words.kt#madeByEdit", paras = listOf(
            "A controller plays the Thor's controls, its plain buttons or controls of its own; the line beside Which controls says which. Your first change on its tab gives it its own, copied from what it played.",
            "Which controls lists every kind, the one it plays now marked Now. Picking The Thor's controls again deletes a copy you never changed, and switches off and keeps one you did: picking its own again brings it back as you left it.",
            "Its own for every game and its plain buttons are set on the controller's own page. Use its own when one controller should play differently, like a second player's.")),
        // ── a part's panel ──
        gc(GameKeys.Sheet.BIND, "What a button becomes", C, "RemapScreen.kt#BindPopup", "ButtonPickers.kt#ListenRow", "ButtonPickers.kt#BadgePicker", "ButtonPanel.kt#BindPick", "const:GameKeys.LISTEN_MS", "const:GameKeys.RESET_HOLD_MS", paras = listOf(
            "What this button does in this game. Choose Press the new button, then within {s:GameKeys.LISTEN_MS} press the button it should become; {btn:HOME} cancels, and {btn:BACK} makes it Android's Back.",
            "Or pick a kind under Becomes, with {menu:A}, {btn:L1} or {btn:R1}: Button (another button, several at once, the Guide button (Xbox / PS) on any button but {btn:A} and {btn:B}, or Nothing), Key, Mouse, Touch, Action (a Wayfinder action) or Macro.",
            "As usual is the default. To reset it, hold {menu:X} anywhere in the panel, or its Reset, for {s:GameKeys.RESET_HOLD_MS}; letting go sooner cancels.")),
        gc(GameKeys.Sheet.FIRES, "How it fires", I, "RemapScreen.kt#BindPopup", "PadRemap.kt#Fire", "ShiftRules.kt#fires", "ExtEngine.kt#turboHz", "ExtEngine.kt#LONG_MS", "const:PadRemap.TURBO_HZ", "const:ExtEngine.LONG_MS", parent = GameKeys.Sheet.BIND, paras = listOf(
            "One press (the default): as you press it. Rapid: {n:PadRemap.TURBO_HZ} presses a second while you hold it. Stays on: one press turns it on, the next turns it off.",
            "Hold: 2nd: held for {s:ExtEngine.LONG_MS}, it does a second job. Twice: 2nd: two quick presses do a second job, so a single press waits a moment. The strip at the top of the panel picks which job you change. The Shift button offers only One press and Twice: 2nd.")),
        gc(GameKeys.Sheet.KEYS, "Key", C, "RemapScreen.kt#KeyboardTab", "RemapScreen.kt#KeyChip", "PadRemap.kt#MAX_KEYS", "const:RemapTarget.MAX_KEYS", paras = listOf(
            "The button presses keyboard keys, for PC games and apps that take a keyboard. Pick up to {n:RemapTarget.MAX_KEYS} keys; the × on a key takes it out.",
            "Together (the default): held at once, like Ctrl + C. One after another: typed in order. {btn:L2} and {btn:R2} switch between the keyboard's two pages.")),
        gc(GameKeys.Sheet.MOUSE, "Mouse", C, "ButtonPickers.kt#MousePicker", "PadRemap.kt#MOUSE_NAMES", "ButtonPanel.kt#MOUSE_ORDER", paras = listOf(
            "The button clicks or turns the mouse wheel: Left, Middle or Right click, Wheel up or Wheel down. For PC games, like the ones in GameNative, and apps with a cursor.")),
        gc(GameKeys.Sheet.TOUCH, "Touch", C, "ButtonPickers.kt#TouchPicker", "TouchTaps.kt#PICK_MS", "TouchTaps.kt#finger", "TouchStick.kt#StickPickRules", "const:TouchTaps.PICK_MS", paras = listOf(
            "The button puts a finger on the game's screen, for games without controller support. Holding the button keeps the finger down. One touch at a time: a second touch button lifts the first.",
            "Pick it with a touch: tap the spot on the game's screen within {s:TouchTaps.PICK_MS}. Or pick it with the stick: move the crosshair, {menu:A} sets it and {menu:B} cancels.")),
        gc(GameKeys.Sheet.ACTIONS, "Action", C, "RemapScreen.kt#ActionPicker", "RemapScreen.kt#comboGroupsOf", paras = listOf(
            "The button does a Wayfinder action instead of reaching the game, like a screenshot or moving an app to the other screen. The actions are grouped as in Add a combo, each with its line.")),
        gc(GameKeys.Sheet.MACRO, "Macro", C, "RemapScreen.kt#MacroTab", "PadRemap.kt#MacroStep", "const:GameKeys.RECORD_MS", "const:MacroStep.MAX", paras = listOf(
            "The button plays a series of presses with their timing. Record with the controller: press the buttons, {btn:HOME} stops, {s:GameKeys.RECORD_MS} at most. Or add keys and clicks one by one, up to {n:MacroStep.MAX} steps.",
            "Once per press (the default) plays to the end; Repeats while held stops when you let go. {btn:HOME} or {btn:BACK} stops a playing macro. A macro from a shared file stays off until you check its steps and turn it on.",
            "Macros can break online games' rules: use them offline.")),
        gc(GameKeys.Sheet.TRIGGERS, "Trigger feel", C, "RemapScreen.kt#BindPopup", "RemapScreen.kt#TriggerRangeRows", "PadRemap.kt#digitalTriggers", paras = listOf(
            "How {btn:L2} and {btn:R2} pull in this game, one setting for both. By default the whole pull counts. All-or-nothing: any pull is a full press, for games that want a button.",
            "Starts at: a light touch does nothing. Full at: a short pull is enough.")),
        gc(GameKeys.Sheet.STICK, "What the stick does", C, "RemapScreen.kt#StickJobRows", "RemapScreen.kt#StickRows", "PartPanel.kt#jobWord", "PadRemap.kt#StickJob", paras = listOf(
            "Stick (the default): as usual. Mouse: it moves the pointer, at its Pointer speed. Scroll: it turns the mouse wheel. Flick: it turns the view, in a game aimed with the mouse.",
            "Like left or Like right: it moves the game's other stick too, and the one pushed further wins. 4 directions: it presses keys or buttons.",
            "With anything but Stick, the game no longer sees this stick, and small moves near the middle are ignored, so drift does nothing. Its click and its feel have rows of their own.")),
        gc(GameKeys.Sheet.FLICK, "Flick", I, "RemapScreen.kt#StickJobRows", "PadRemap.kt#FLICK_TURN", "const:StickJob.FLICK_TURN", parent = GameKeys.Sheet.STICK, paras = listOf(
            "For PC games aimed with the mouse. Point the stick and the view turns that way at once; rotate it to keep turning.",
            "Full turn: set it so one circle of the stick turns you all the way round. It is {n:StickJob.FLICK_TURN} by default, right for many PC games at their own usual speed.")),
        gc(GameKeys.Sheet.STICK_KEYS, "4 directions", I, "RemapScreen.kt#StickJobRows", "RemapScreen.kt#DirectionRows", "PadRemap.kt#DIR_BUTTONS", parent = GameKeys.Sheet.STICK, paras = listOf(
            "The stick presses a key or a button each way: Arrow keys (the default), W A S D for PC games, or Buttons, where Directions picks a button for each way. Pushed past half way, it presses that way; a diagonal presses two.")),
        gc(GameKeys.Sheet.STICK_FEEL, "Stick feel", C, "RemapScreen.kt#StickShapeRows", "RemapScreen.kt#StickRows", "PartPanel.kt#CURVES", "PadRemap.kt#StickShape", paras = listOf(
            "Deadzone: small moves near the middle are ignored, so a drifting stick stays still. Usual (the default) is the deadzone every game gets, set on Test it; a controller with a deadzone of its own uses its own.",
            "Full at: full speed before the edge, for a stick that never gets there. Response: Linear is even, Precise centre is slow near the middle for fine aim, Fast goes far with a small push.",
            "Invert up / down or left / right, or Swap with the other stick, for games with odd camera controls.")),
        gc(GameKeys.Sheet.DPAD, "D-pad", C, "RemapScreen.kt#DpadPopup", "PadRemap.kt#DpadWhole", "PartPanel.kt#dpadHint", "const:GameKeys.RESET_HOLD_MS", paras = listOf(
            "Press a direction to change it, as a button's panel does; the others stay as usual.",
            "The whole D-pad, with {btn:L1} and {btn:R1}: As usual (the default). Swapped: the D-pad and the left stick trade places. Also the stick: the D-pad moves the left stick too.",
            "Hold {menu:X}, or Reset all four, for {s:GameKeys.RESET_HOLD_MS} to reset all four directions; letting go sooner cancels.")),
        card(NavCards.GC_GYRO, "RemapScreen.kt#GyroPopup", "Gyro.kt#GyroMode", "Gyro.kt#GyroSettings", "RemapScreen.kt#calibrateNow", paras = listOf(
            "Aim by moving the Thor, in this game. What it moves: Off (the default), Mouse for PC games and apps with a cursor, Right stick for the camera in most console games, Left stick for steering.",
            "The dot under the title shows whether it works now. It needs Game controls on in this app. Drifting? Put the Thor down on a table and Calibrate.")),
        gc(GameKeys.Sheet.GYRO_WHEN, "When it works", I, "RemapScreen.kt#GyroPopup", "PartPanel.kt#whenWord", "Gyro.kt#GyroOn", parent = NavCards.GC_GYRO.id, paras = listOf(
            "Always (the default): as soon as the game has the controller. While held: only while you hold a button, {btn:L2} at first; it still does its usual job. Press on/off: each press turns it on or off, with a short buzz. Off while held: hold it to re-centre your hands.",
            "Full pull or Light pull of {btn:L2} or {btn:R2}: for aiming down sights. Touching screen: while a finger rests on either screen.")),
        gc(GameKeys.Sheet.GYRO_FEEL, "Speed and steadiness", I, "RemapScreen.kt#GyroPopup", "PartPanel.kt#STEADY", "Gyro.kt#steady", "Gyro.kt#SENS_STEPS", "const:GyroSettings.SENS_MAX", parent = NavCards.GC_GYRO.id, paras = listOf(
            "Speed: how far a turn moves the aim, up to {n:GyroSettings.SENS_MAX}. In the stick modes a quick turn puts the stick all the way, and then the game's own camera speed is the limit: raise it in the game. Steadiness smooths shaky hands and keeps fast turns quick: Off, Light (the default), Strong or Most.")),
        gc(GameKeys.Sheet.GYRO_MORE, "More gyro feel", I, "RemapScreen.kt#GyroPopup", "Gyro.kt#GyroAxis", "Gyro.kt#stillZone", "Gyro.kt#gameDeadzone", "Gyro.kt#stickCurve", parent = NavCards.GC_GYRO.id, paras = listOf(
            "Up / down speed and Invert up / down, for Mouse and Right stick. Left / right comes from: Turn + tilt (the default), Turn, like a swivel chair, or Tilt, like a steering wheel.",
            "Still zone, off by default: turning slower than it moves nothing, so the aim stays put. Game's stick deadzone, for the stick modes: most games ignore small stick moves, and this jumps over them, so small turns still count. Game's stick curve, for the stick modes, off by default: many games slow small stick moves, and Mild or Steep makes up for it.")),
        gc(GameKeys.Sheet.MOTION, "Motion aim", C, "RemapScreen.kt#PadGyroPopup", "RemapScreen.kt#PadMotionRows", "Words.kt#MotionWords", paras = listOf(
            "This controller's own motion, turned into a stick for this game. Usual (the default) uses what its page sets; the other choice gives this game its own.",
            "Pick Off, Left stick or Right stick, then its Speed, Invert, and whether Turning it aims left and right or up and down. After you choose, set it down for a second so it finds its centre.")),
        gc(GameKeys.Sheet.PARTS, "Its own buttons", C, "PartPanels.kt#PartPopup", "PartPanel.kt#PART_FIRES", "PartPanel.kt#partChoice", paras = listOf(
            "The buttons only this controller has: SL and SR on a Joy-Con, or its {btn:HOME} when you gave it to the game. Itself (the default), Another button or Nothing.",
            "How it fires: One press, Rapid or Stays on, as on a button.")),
        gc(GameKeys.Sheet.CHANGES, "Changes", R, "RemapScreen.kt#ChangesPanel", "GameSettings.kt#PUT_ALL_BACK", "const:GameKeys.RESET_HOLD_MS", paras = listOf(
            "Every change on this tab, one row each; press a row twice to remove that change. The face buttons, Performance and motion aim are not in this list.",
            "Reset all removes them all: hold it, or {menu:X} anywhere in the panel, for {s:GameKeys.RESET_HOLD_MS}; letting go sooner cancels.")),
        // ── Game settings ──
        gc(GameKeys.Sheet.SETTINGS, "Game settings", S, "RemapScreen.kt#MorePanel", "GameSettings.kt#thisGame", paras = listOf(
            "The rarer settings, in groups. This game: Performance and who is player 1. All of the app: Game controls in this app and Controller when the app moves. These controls: the Shift button, Chords, Presets, Share these controls and Changes.",
            "A controller's tab adds Remove its own controls and Bring back. A controller's every-game editor has only that last group.")),
        card(NavCards.GC_PLAYER1, "RemapScreen.kt#MorePanel", "GameSettings.kt#playerOne", "ExtPadsCtl.kt#orderFor", seeAlso = listOf(NavCards.ORDER.id), paras = listOf(
            "Who is player 1 while this game or app has the controller. Usual (the default) follows {path:order}. A connected one or The Thor sets it here only.",
            "It changes the next time the game starts: a running game keeps its controllers. The row shows while a controller is connected.")),
        card(NavCards.GC_APP_LAYER, "RemapScreen.kt#MorePanel", "PadLayerCtl.kt#setForApp", "GameTabs.kt#layer", seeAlso = listOf(NavCards.LAYER.id), paras = listOf(
            "Usual (the default) follows {path:layer}. On: this app always gets Game controls. Off: it reads the Thor's buttons directly, for a game that ignores Game controls, and nothing in Game controls works there.",
            "It is the whole app's: in an emulator, every game in it. The notice shown while they are off turns it On in one press.")),
        gc(GameKeys.Sheet.SHIFT, "Shift button", C, "RemapScreen.kt#MorePanel", "ShiftRules.kt#caption", "ShiftRules.kt#fires", "PadRemap.kt#SHIFTS", paras = listOf(
            "One button that gives the others a second job: Off (the default), {btn:SELECT}, {btn:START}, {btn:L3} or {btn:R3}. While you hold it, only the jobs set for it work, each set in its button's panel, with the Shift button.",
            "Pressed alone, it reaches the game a little late, as you let go, or does its own job if you gave it one. It fires One press or Twice: 2nd only, and it can't be in a chord.")),
        gc(GameKeys.Sheet.CHORDS, "Chords", C, "RemapScreen.kt#ChordsPanel", "PadRemap.kt#MAX_CHORDS", "ShiftRules.kt#refusedInChord", "const:PadRemap.MAX_CHORDS", "const:GameKeys.LISTEN_MS", paras = listOf(
            "Two buttons pressed together do something else, like {btn:L3} and {btn:R3} together for {btn:SELECT}. New chord: press the two within {s:GameKeys.LISTEN_MS}, then pick a button or a Wayfinder action; {btn:HOME} cancels.",
            "Those two buttons reach the game a moment late, so a chord can be told from a single press. None at first (the default), up to {n:PadRemap.MAX_CHORDS}; press one twice to remove it. The Shift button can't be in one.")),
        gc(GameKeys.Sheet.PRESETS, "Presets", C, "RemapScreen.kt#PresetsPanel", "RemapScreen.kt#EmuPresets", "Words.kt#presets", paras = listOf(
            "Ready-made changes, applied at once; change any part afterwards. The other face buttons, Swap the sticks, Triggers all-or-nothing, and Web browsing and apps with a cursor.",
            "In RetroArch: its own default hotkeys (save, load, fast-forward, menu) with {btn:SELECT} held, which makes {btn:SELECT} the Shift button. In some other emulators: their menu with {btn:SELECT} and {btn:START}. Copy from another app takes that app's changes, after a second press when you have some.")),
        gc(GameKeys.Sheet.SHARE, "Share these controls", R, "RemapScreen.kt#ShareChoice", "ProfileShare.kt#strip", "ProfileShare.kt#SAFE_KEYS", paras = listOf(
            "Saves these controls in a file: in Download / Wayfinder, or sent with another app. Wayfinder's combos, its actions and system keys are never in it, and its macros arrive turned off.")),
        card(NavCards.GC_BRING_BACK, "RemapScreen.kt#MorePanel", "PadControls.kt#keptCount", "PadRules.kt#KEEP", "const:PadRules.KEEP", paras = listOf(
            "On a controller's tab, Remove its own controls (press it twice) deletes this controller's own controls here.",
            "What a change or Remove replaced is kept: Bring back its earlier controls returns it, each press one step further back, up to {n:PadRules.KEEP}.")),
        gc(GameKeys.Sheet.WHICH, "Which game?", C, "RemapScreen.kt#AppsPanel", "GameSettings.kt#scope", "GameProfiles.kt#create", paras = listOf(
            "Pick what you are changing. In an emulator, the choice for all of it sets every game, and a game can have controls just for it, used while it runs.",
            "Controls just for a game start as a copy of the app's; Delete (press it twice) removes them. The list also shows the apps on the screens and the other apps with Game controls, and All apps opens every app.")),
        // ── Performance ──
        gc(GameKeys.Sheet.PERF, "Performance", C, "RemapScreen.kt#PerfPanel", "PerfProfiles.kt#PerfMode", "ForegroundAppService.kt#applyPerf", "Tuners.kt#installed", seeAlso = listOf(NavCards.FPS.id), paras = listOf(
            "This app's or game's own performance while it is on a screen. Usual (the default): for an app, what the quick panel is set to; for a game, what its app uses. Your own settings come back after.",
            "Performance: Standard, Medium or High; higher is smoother and uses more battery. With two apps open, the higher performance, fan and refresh rate win. With ClusterTune or Pulse installed, or another app limiting the CPU, what they manage is not offered here.")),
        gc(GameKeys.Sheet.FAN, "Fan", I, "RemapScreen.kt#PerfPanel", "PerfProfiles.kt#FanMode", parent = GameKeys.Sheet.PERF, paras = listOf(
            "Usual (the default) keeps your fan setting, or its app's for a game. Off, Quiet, Smart, Sports, or Custom: AYN's own curve, set in the Thor's settings.")),
        gc(GameKeys.Sheet.HZ, "Refresh rate", I, "RemapScreen.kt#PerfPanel", "PerfProfiles.kt#Usual", parent = GameKeys.Sheet.PERF, paras = listOf(
            "Usual (the default) keeps your refresh rate, or its app's for a game. 120 Hz looks smoother in games that run fast and uses more battery than 60 Hz.")),
        gc(GameKeys.Sheet.BOTTOM, "Bottom screen", I, "RemapScreen.kt#PerfPanel", "ForegroundAppService.kt#onTopAppMaybeChanged", "AppConfigStore.kt#SecondScreenPolicy", parent = GameKeys.Sheet.PERF, paras = listOf(
            "The bottom screen while this app is on top. Usual (the default): no change, or its app's choice for a game. Keep on: it stays on, and the timer that turns it off waits. Off: it turns dark, to save battery, and comes back when you leave; it waits while Wayfinder is open on it.")),
        gc(GameKeys.Sheet.FPS, "Frame-rate counter", I, "RemapScreen.kt#PerfPanel", "AppSettings.kt#fpsCounter", "ForegroundAppService.kt#reapplyFps", parent = GameKeys.Sheet.PERF, paras = listOf(
            "Shows or hides the frame-rate counter for this app only. Usual (the default) follows {path:screens:fps}, or its app's choice for a game.")),
        card(NavCards.GC_LIGHTS, "RemapScreen.kt#PerfPanel", "StickLights.kt#LightMode", "LightsPage.kt#LightsPage", kind = I, under = GameKeys.Sheet.PERF, paras = listOf(
            "This game's or app's own stick lights. Usual (the default) takes your usual lights, or its app's for a game. Off, Colour, Breathing, Spectrum, Screen (the screen's colours) or AYN's own.",
            "Outside a game, Colours and brightness opens where the colours are set; in a game, the line under it says where.")),
        // ── a game's or an app's page (b3zb slice 4): Performance and screen ──
        own("game:perf", "Performance and screen", R, GAME, "GamePage.kt#perfSummary", "RemapScreen.kt#PerfPanel", paras = listOf(
            "The whole app's performance, fan, refresh rate, bottom screen and frame-rate counter, in one panel. Usual is what the quick panel is set to.",
            "A game inside it can have its own: in that game, Game settings, then Performance.")),
    ).associateBy { it.id }

    /** Ids that open nothing, each with its reason (NONE, HIDDEN, LATER): [HelpNotes]. */
    val noSheet: Map<String, String> get() = HelpNotes.noSheet
    /** Pages with no sheet at all, each with its reason (H-1): [HelpNotes]. */
    val noSheetPages: Map<String, String> get() = HelpNotes.noSheetPages
    /** An entry over 120 words (never 150), with its reason (N4). */
    val LONG_OK: Map<String, String> get() = HelpNotes.LONG_OK
    /** A setting's CARD or INSET entry that never says "default", with its reason (rule 6). */
    val NO_DEFAULT: Map<String, String> get() = HelpNotes.NO_DEFAULT
    /** Digits a text may type, each with its reason (everything else comes from a constant: {n:} {s:} {min:}). */
    val ALLOWED_NUMBERS: Map<String, String> get() = HelpNotes.ALLOWED_NUMBERS

    /** The named numbers as a text reads them ({n:Obj.NAME}). */
    val NUMBERS: Map<String, () -> String> = mapOf(
        "AutoBackup.KEEP" to { AutoBackup.KEEP.toString() },
        "ScreenLogRules.MAX_LINES" to { ScreenLogRules.MAX_LINES.toString() },          // 1.5 (GitHub #159)
        "DirectAutoRules.SLACK" to { DirectAutoRules.SLACK.toString() },          // 1.5.1 (disc)
        "Backup.MAX_BYTES" to { "${Backup.MAX_BYTES / (1024 * 1024)} MB" },
        "TokenArgb.CLEAR_MAX" to { "${app.wayfinder.ui.TokenArgb.CLEAR_MAX} %" },
        "TokenArgb.CLEAR_STEP" to { "${app.wayfinder.ui.TokenArgb.CLEAR_STEP} %" },
        "SpeakerTune.BOOST_MAX_DB" to { "${SpeakerTune.BOOST_STEPS.last()} dB" },
        "SpeakerTune.OUTPUT_GAIN_DB" to { "${trimmed(SpeakerTune.OUTPUT_GAIN_DB)} dB" },
        // step H1: as the Stereo width slider draws them ("3.0×")
        "SpeakerTune.WIDTH_MIN" to { width(SpeakerTune.WIDTH_MIN) },
        "SpeakerTune.WIDTH_MAX" to { width(SpeakerTune.WIDTH_MAX) },
        "SpeakerTune.WIDTH_DEFAULT" to { width(SpeakerTune.WIDTH_DEFAULT) },
        // step H1: the choices a text names one by one, as their controls draw them
        "SpeakerTune.BOOST_STEPS" to { orList(SpeakerTune.BOOST_STEPS.filter { it > 0 }.map { "+$it" }) + " dB" },
        "PanelShortcuts.BOOST_TILE_STEPS" to { PanelShortcuts.BOOST_TILE_STEPS.joinToString(" and ") { "+$it dB" } },
        "IdleChoice.TIMES" to { orList(IdleChoice.LABELS.drop(1)) },
        "SleepSettings.GRACE_CHOICES" to { orList(SleepSettings.GRACE_OPTIONS.map { SleepSettings.graceLabel(it) }) },
        "SleepSettings.GRACE_DEFAULT" to { SleepSettings.graceLabel(SleepSettings.GRACE_DEFAULT) },
        "RecordRules.START_MIN_MB" to { "${RecordRules.START_MIN_BYTES / (1024 * 1024)} MB" },
        "Saturation.SHIPPED_PCT" to { "${Saturation.SHIPPED_PCT} %" },
        "NavBarGuard.MAX_USELESS" to { NavBarGuard.MAX_USELESS.toString() },
        "ScreenRules.SMALL_SCREEN_INCHES" to { "${trimmed(ScreenRules.SMALL_SCREEN_INCHES.toFloat())} inches" },   // slice 7d-2
        "HeadphoneEq.LOW" to { hz(HeadphoneEq.FREQS.first()) },
        "HeadphoneEq.HIGH" to { hz(HeadphoneEq.FREQS.last()) },
        "HeadphoneEq.RANGE_DB" to { "${trimmed(HeadphoneEq.RANGE_DB)} dB" },
        "SleepEngine.LID_TRIES" to { SleepEngine.LID_TRIES.toString() },
        "SleepEngine.HOT_C" to { "${trimmed(SleepEngine.HOT_C)} °C" },
        "LightsPage.PALETTE" to { LIGHT_PALETTE_SIZE.toString() },
        "LightAlert.LOW_DEFAULT" to { "${app.wayfinder.lights.LightAlert.LOW_DEFAULT} %" },       // 1.5-beta4 (D#154)
        "LightAlert.BURST_COUNT" to { app.wayfinder.lights.LightAlert.BURST_COUNT.toString() },
        "AppSettings.FPS_STEP" to { "${AppSettings.FPS_STEP} %" },
        "HeadphoneEq.BANDS" to { HeadphoneEq.FREQS.size.toString() },
        "ScreenLevels.STEP_PCT" to { "${ScreenLevels.STEP_PCT} %" },
        "Saturation.MIN_PCT" to { "${Saturation.MIN_PCT} %" },
        "Saturation.MAX_PCT" to { "${Saturation.MAX_PCT} %" },
        "Saturation.STEP_PCT" to { "${Saturation.STEP_PCT} %" },
        "GyroSettings.SENS_MAX" to { "×" + trimmed(GyroSettings.SENS_MAX) },          // 1.5.1 (was ×4)
        "ExtPadsCtl.GYRO_MIN" to { ExtPadsCtl.GYRO_MIN.toString() },
        "ExtPadsCtl.GYRO_MAX" to { ExtPadsCtl.GYRO_MAX.toString() },
        "ExtPadsCtl.GYRO_DEFAULT" to { ExtPadsCtl.GYRO_DEFAULT.toString() },
        "PointerSpeed.MIN" to { app.wayfinder.deck.PointerSpeed.MIN.toString() },
        "PointerSpeed.MAX" to { app.wayfinder.deck.PointerSpeed.MAX.toString() },
        "PointerSpeed.DEFAULT" to { app.wayfinder.deck.PointerSpeed.DEFAULT.toString() },
        "SleepEngine.STATS_DAYS" to { SleepEngine.STATS_DAYS.toString() },
        "Layouts.ALL" to { app.wayfinder.keyboard.ALL_LAYOUTS.size.toString() },
        // 1.5-beta3 (panel rework): the quick panel's pages
        "PanelGridRules.MAX_PAGES" to { PanelGridRules.MAX_PAGES.toString() },
        "PanelDims.MAX_ROW_NUMBERS" to { PanelDims.MAX_ROW_NUMBERS.toString() },
        // 1.5-beta3 b3zb: Game controls' sheets
        "PadRemap.TURBO_HZ" to { PadRemap.TURBO_HZ.toString() },
        "RemapTarget.MAX_KEYS" to { RemapTarget.MAX_KEYS.toString() },
        "PadRemap.MAX_CHORDS" to { PadRemap.MAX_CHORDS.toString() },
        "MacroStep.MAX" to { MacroStep.MAX.toString() },
        "PadRules.KEEP" to { PadRules.KEEP.toString() },
        "StickJob.FLICK_TURN" to { StickJob.FLICK_TURN.toString() },
    )

    /** The millisecond constants a text reads as a time ({s:Obj.NAME} "0.5 seconds", {min:Obj.NAME} "30 minutes"). */
    val MILLIS: Map<String, () -> Long> = mapOf(
        "ButtonEngine.HINT_MS" to { ButtonEngine.HINT_MS },
        "ButtonEngine.LATER_MS" to { ButtonEngine.LATER_MS },
        "ButtonEngine.MULTI_TAP_MS" to { ButtonEngine.MULTI_TAP_MS },
        "ButtonEngine.AYN_COMBO_HOLD_MS" to { ButtonEngine.AYN_COMBO_HOLD_MS },
        "ChordRules.GAME_TAP_MS" to { ChordRules.GAME_TAP_MS },
        "AynTaps.DOUBLE_MS" to { AynTaps.DOUBLE_MS },
        "NavBarGuard.EVERY_MS" to { NavBarGuard.EVERY_MS },
        "Say.EMERGENCY_MS" to { Say.EMERGENCY_MS },
        "WizardHolds.HOME_HOLD_MS" to { WizardHolds.HOME_HOLD_MS },
        "ForegroundAppService.AYN_HOLD_MS" to { ForegroundAppService.AYN_HOLD_MS },
        "ExtPads.IDLE_MS" to { ExtPads.IDLE_MS },
        "ExtPads.GAME_KEEP_MS" to { ExtPads.GAME_KEEP_MS },
        "ExtPads.SHOULDER_MS" to { ExtPads.SHOULDER_MS },
        "SleepEngine.MIN_STATS_MS" to { SleepEngine.MIN_STATS_MS },
        "ComboCapture.QUIET_MS" to { ComboCapture.QUIET_MS },
        "SetupCheckTimes.EVERY_MS" to { SetupCheckTimes.EVERY_MS },
        "BootRestore.WAIT_MS" to { BootRestore.WAIT_MS },
        "BootRestore.WINDOW_MS" to { BootRestore.WINDOW_MS },
        "ScreenRecorder.LIMIT_MS" to { ScreenRecorder.LIMIT_MS },
        "DisplayBlanker.SECOND_TAP_MS" to { DisplayBlanker.SECOND_TAP_MS },
        "StickLights.FOLLOW_MS" to { app.wayfinder.lights.StickLights.FOLLOW_MS },
        "LightAlert.BURST_REST_MS" to { app.wayfinder.lights.LightAlert.BURST_REST_MS },            // 1.5-beta4 (D#154)
        "LightAlert.HOLD_MS" to { app.wayfinder.lights.LightAlert.HOLD_MS },
        "Held.RECENTS" to { Held.RECENTS.maxMs },
        // step H1
        "WizardHolds.SKIP_HOLD_MS" to { WizardHolds.SKIP_HOLD_MS },
        "WizardHolds.PAUSE_MS" to { WizardHolds.PAUSE_MS },
        "AynGateRules.MAX_MS" to { AynGateRules.MAX_MS },
        "SleepEngine.GUARD_MS" to { SleepEngine.GUARD_MS },
        "SleepEngine.SESSION_MIN_MS" to { SleepEngine.SESSION_MIN_MS },
        "LidMagnet.WINDOW_MS" to { LidMagnet.WINDOW_MS },                     // 1.5-beta3 (GitHub D#149)
        "PanelDims.EDGE_HOLD_MS" to { PanelDims.EDGE_HOLD_MS },               // 1.5-beta3 (panel rework)
        "GameKeys.RESET_HOLD_MS" to { GameKeys.RESET_HOLD_MS },               // 1.5-beta3 b3zb: Game controls' X held to reset
        // 1.5-beta3 b3zb: Game controls' sheets
        "GameKeys.LISTEN_MS" to { GameKeys.LISTEN_MS },
        "GameKeys.RECORD_MS" to { GameKeys.RECORD_MS },
        "ExtEngine.LONG_MS" to { ExtEngine.LONG_MS },
        "TouchTaps.PICK_MS" to { TouchTaps.PICK_MS },
        "MouseModeRules.HOLD_MS" to { MouseModeRules.HOLD_MS },                // 1.5-beta4 (2026-12-03): Mouse mode's hold
        "WifiScanRules.TICK_MS" to { WifiScanRules.TICK_MS },                  // 1.5-beta4 (the Wi-Fi scanner guard)
        "WifiScanRules.FOLLOW_MS" to { WifiScanRules.FOLLOW_MS },              // 1.5-beta4: its follow-up look
        "MemGuardRules.BOOT_DELAY_MS" to { MemGuardRules.BOOT_DELAY_MS },      // 1.5.1 (ram-g): the re-apply after a restart
        "MemGuardRules.STABLE_MS" to { MemGuardRules.STABLE_MS },              // 1.5.1 (ram-g): the crash guard's window
    )

    private fun trimmed(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()
    private fun width(f: Float): String = String.format(java.util.Locale.ROOT, "%.1f×", f)
    private fun hz(f: Int): String = if (f >= 1000) "${f / 1000} kHz" else "$f Hz"
    /** "a, b, c or d" (the choices of a list, said in a sentence). */
    private fun orList(items: List<String>): String =
        if (items.size <= 1) items.joinToString() else items.dropLast(1).joinToString(", ") + " or " + items.last()

    /** What a token looks like: `{kind:arg}`, or `{emergency}` (1.5-beta4: one definition, PoCheck's, which checks a
     *  translation keeps them). */
    val TOKEN = PoCheck.HELP_TOKEN

    /** The words for an action no combo is set for (never typed in a text: `{combo:…}` says it). H0 review: no brackets (one
     *  inside a sentence's brackets nested them). */
    val NO_COMBO: String get() = "a combo you set in ${NavPages.title(HubPage.CONTROLS)}"
    /** Two in a row with none ("{combo:A} and {combo:B}"): said once. */
    val NO_COMBOS: String get() = "the combos you set in ${NavPages.title(HubPage.CONTROLS)}"
    /** An action whose part is off now ([Features.allows]): a combo set in Combos wouldn't fire either. */
    const val COMBO_OFF = "a combo that is off now"
    const val COMBOS_OFF = "combos that are off now"

    /** The sheet's combo words for [a]: its combo in [look]'s names; set or not, its part off ([Features.allows]):
     *  [COMBO_OFF]; none: null ([NO_COMBO]). */
    fun liveCombo(a: ThorAction, look: PadLook): String? = Say.combo(a, look) ?: COMBO_OFF.takeIf { !Features.allows(a) }

    /** 1.5-beta4 (D#128 P2): the most letters a joiner between two combos has ("and", "or", "oder", 和, 或). */
    const val JOINER_MAX = 4

    /** Two combo tokens in a row: `{combo:A} and {combo:B}` (or "or"). 1.5-beta4 (D#128 P2): whatever the language, the
     *  joiner is a short word or none, no punctuation ("and", "or", "et", 和, 或): up to [JOINER_MAX] letters. */
    private val COMBO_PAIR = Regex("\\{combo:([A-Z0-9_]+)\\}(\\s*[\\p{L}\\p{N}]{0,$JOINER_MAX}\\s*)\\{combo:([A-Z0-9_]+)\\}")
    /** A sentence for controllers with a Home button of their own ([PadLook.noHome] false): the marker to its end.
     *  1.5-beta4 (D#128 P2): a sentence also ends at a full-width 。！？ (no space after it). */
    private val IF_HOME_SENTENCE = Regex("\\{ifhome\\}.*?([.!?](\\s+|$)|[。！？]\\s*)")
    /** What comes before a sentence's first word. */
    private val SENTENCE_START = Regex("(^|[.!?]\\s+|[。！？]\\s*)$")

    fun has(id: String?): Boolean = id != null && id in entries

    /** The INSET entries of card [id], in the registry's order (its sheet's sections). */
    fun sections(id: String): List<Help> = entries.values.filter { it.parent == id }

    /** The entry whose sheet opens for [id]: an INSET's card, else the entry itself. */
    fun sheetOf(id: String): Help? = entries[id]?.let { e -> e.parent?.let { entries[it] } ?: e }

    private fun button(name: String): ThorButton? = ThorButton.values().firstOrNull { it.name == name }
    private fun action(name: String): ThorAction? = ThorAction.values().firstOrNull { it.name == name }

    /** One token's words in [look]'s names; null = it names nothing (HelpTextTest: tokensResolve). [comboOf]: the combo set
     *  for an action (the user's; a test passes the defaults). */
    fun resolve(kind: String, arg: String, look: PadLook, comboOf: (ThorAction) -> String? = { liveCombo(it, look) }): String? = when (kind) {
        "btn" -> button(arg)?.let { Say.btn(it, look) }
        "hold" -> button(arg)?.let { Say.heldName(Say.btn(it, look)) }
        "menu" -> button(arg)?.let { Say.menu(it, look) }
        "key" -> button(arg)?.let { Say.key(it, look) }
        "keymenu" -> button(arg)?.let { Say.keyMenu(it, look) }
        "combo" -> action(arg)?.let { comboOf(it) ?: NO_COMBO }
        "path" -> NavCards.byId(arg)?.let { Say.path(it) }
        "place" -> arg.takeIf { it in NavPages.titles }?.let { Nav.place(it) }
        "n" -> NUMBERS[arg]?.invoke()
        "s" -> MILLIS[arg]?.invoke()?.let { Say.seconds(it) }
        "min" -> MILLIS[arg]?.invoke()?.let { Say.minutes(it) }
        "h" -> MILLIS[arg]?.invoke()?.let { Say.hours(it) }
        else -> null
    }

    /** [text] with its tokens resolved; a token that names nothing stays as typed (the test catches it). H0 review: a Home-less
     *  controller leaves out the `{ifhome}` sentences; two combos in a row with the same fallback say it once; a fallback that
     *  starts a sentence starts with a capital.
     *  1.5-beta4 (D#128 P2): in the app's language ([tr], L10n's lookup): the paragraph AS WRITTEN (tokens and all, what the
     *  template holds) is looked up first, then its tokens go in, each one's words looked up on their own (a combo's fallback,
     *  a button's words, a path piece by piece, a time). [key:…] tokens stay tokens (badges). English: [tr] gives the text
     *  itself, the same words as before. */
    fun renderText(text: String, look: PadLook, comboOf: (ThorAction) -> String? = { liveCombo(it, look) },
                   tr: (String) -> String = { L10n.t(it) }): String {
        val own = tr(text)
        val homed = (if (look.noHome) IF_HOME_SENTENCE.replace(own, "") else own).trimEnd()
        val paired = COMBO_PAIR.replace(homed) { m ->
            val one = resolve("combo", m.groupValues[1], look, comboOf)
            val two = resolve("combo", m.groupValues[3], look, comboOf)
            when {
                one == null || two == null -> m.value
                one == two && one == NO_COMBO -> atStart(homed, m.range.first, tr(NO_COMBOS))
                one == two && one == COMBO_OFF -> atStart(homed, m.range.first, tr(COMBOS_OFF))
                else -> atStart(homed, m.range.first, tr(one) + m.groupValues[2] + tr(two))
            }
        }
        return TOKEN.replace(paired) { m ->
            when (m.value) {
                "{emergency}" -> tr(Say.emergencyOff(look))
                "{ifhome}" -> ""
                else -> {
                    val kind = m.groupValues[1]
                    resolve(kind, m.groupValues[2], look, comboOf)?.let { if (kind in AS_IS) it else tr(it) }
                        ?.let { if (kind == "combo") atStart(paired, m.range.first, it) else it } ?: m.value
                }
            }
        }
    }

    /** Tokens whose words are not looked up: a button's badge token ([Say.key]) and a number. */
    private val AS_IS = setOf("key", "keymenu", "n")

    /** [words] put at [at] in [text]: a capital when they start a sentence (a combo's fallback: "a combo you set…"). */
    private fun atStart(text: String, at: Int, words: String): String =
        // 1.5.1 (D#128): [words] are in the app's language already: its capital by the language's rules (Turkish "i" → "İ")
        if (SENTENCE_START.containsMatchIn(text.substring(0, at))) words.replaceFirstChar { it.titlecase(L10n.locale) } else words

    /** Entry [id]'s paragraphs in [look]'s names (none: no such entry; a paragraph a Home-less controller leaves out whole:
     *  not there). */
    fun render(id: String, look: PadLook, comboOf: (ThorAction) -> String? = { liveCombo(it, look) },
               tr: (String) -> String = { L10n.t(it) }): List<String> =
        entries[id]?.paras?.map { renderText(it, look, comboOf, tr) }?.filter { it.isNotBlank() }.orEmpty()
}

/** 1.5-beta3 step H0: the option hints (a line that changes while an unselected option has
 *  the focus) break "nothing appears because the focus arrived"; the sheets say every option now. Off behind this one
 *  switch, the code kept: true brings them back. */
internal object HelpFlags {
    const val OPTION_HINTS = false
    /** [hints] while the option hints are on, else none. */
    fun optionHints(hints: List<String>): List<String>? = if (OPTION_HINTS) hints else null
}

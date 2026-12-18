package app.wayfinder

/*
 * dev build 17 (WP11, theme H; critique K1 / K2): every page's name and the cards a text points at — ONE registry, so a
 * help text, the tour or a pill can never name a page or a row differently from the page itself, nor send you to a place
 * that moved (the dead references of builds ≤ 16: "Controller → More options", "Other controllers"). A path is built from
 * [hubParent], the routes' own tree: a page moved there moves every path to it. Pure Kotlin (NavPathsTest). WP9 extends
 * it (its words, links that open a page on its card); there is no second registry.
 * dev build 17 (WP9): every card a text, a link or a search entry points at; a link opens its page on it (Hub.kt goTo:
 * More options opened, the card focused by its [NavCard.id]) — NavPathsTest fails when a card is no longer drawn.
 */

/** A card (a row, a switch, a setting) a text points at. [id]: its focus id on its page (a row's `id`, what a link will
 *  focus); [page]: the page drawing it — a route, or a kind of page: "extpad:*" (one controller's page, the Thor's too),
 *  [NavPages.GAME] (a game's page); [inMore]: behind its page's "More options" row (a step of the path); [section]: steps
 *  inside the page you must open first ("Game settings" in Game controls) — never a visual header. 1.5-beta3 (S3): [fold]
 *  = the name of the fold it is in when that fold is named after what it holds ("Keyboard & mouse for games", "Guide & notes
 *  data"); null = "More options". */
data class NavCard(val id: String, val page: String, val title: String, val inMore: Boolean = false, val section: String? = null,
                   val fold: String? = null)

object NavPages {
    /** A game's or an app's page — Games › <that app>: Game controls first, then its own settings (D11; "remap:<key>"). In a
     *  game the same page opens on Home + the top button. */
    const val GAME = "remap:*"
    /** One controller's page ("extpad:<key>"; the Thor's is [HubPage.THOR], the same template). */
    const val CONTROLLER_PAGE = "extpad:*"
    /** Page titles: the pages, their rows and every path read them here. */
    val titles: Map<String, String> = mapOf(
        HubPage.HOME to "Wayfinder", HubPage.SCREENS to "Screens", HubPage.SHOTS to "Screens", HubPage.CONTROLLER to "Controller",
        HubPage.THOR to "The Thor", HubPage.EXTPADS to "Settings for every controller", HubPage.PADTEST to "Test it",
        HubPage.CONTROLS to "Combos", HubPage.APPS to "Games", HubPage.APPEARANCE to "Appearance", HubPage.HELP to "Help & status",
        HubPage.SEARCH to "Search", HubPage.KEYBOARD to "Keyboard", HubPage.LIGHTS to "Stick lights", HubPage.PAIRS to "App pairs",
        HubPage.SLEEP to "Sleep & standby", HubPage.BATTERY to "Battery", HubPage.TOUR to "Tour", HubPage.PANEL to "Quick panel",
        HubPage.LICENSES to "Open-source licenses", HubPage.MORE to "More", HubPage.SOUND to "Sound", HubPage.HINTS to "Hints & pop-ups",
        HubPage.FEATURES to "Features", HubPage.LANGUAGE to "Language",
    )
    /** [page]'s title; a kind of page is named by [name] (the controller's, the app's) or in words. Build 18 (B23, MORE-D27):
     *  "your controller", "the game" — a path reads as a path ("Controller › your controller › Set up its buttons"; it read
     *  "Controller › the controller › …" and "Games › that app › …"). */
    fun title(page: String, name: String? = null): String = titles[page] ?: when (page) {
        CONTROLLER_PAGE -> name ?: "your controller"
        GAME -> name ?: "the game"
        else -> name ?: page
    }
}

object NavCards {
    /** 1.5-beta3 (F2): Help's fold for the Guide's two data rows (first: the cards below name it). */
    const val GUIDE_FOLD = "Guide & notes data"
    // ── Controller (the list: the controllers, then combos and Game controls, then the screen) ──
    /** Its row; the page it opens has the same title (glossary: the row and the page say the same). */
    val EVERY = NavCard("extpads", HubPage.CONTROLLER, NavPages.title(HubPage.EXTPADS))
    /** Its row opens the Combos page (1.5-beta3, C3: the only row to it; the controllers' pages had one each). */
    val COMBOS = NavCard("combos", HubPage.CONTROLLER, NavPages.title(HubPage.CONTROLS))
    /** The input layer's card — out of More options since dev build 17 (WP11). */
    val LAYER = NavCard("layer", HubPage.CONTROLLER, "Where Game controls work")
    /** b18i (D1, 2026-10-10): Game controls on the screen the game isn't on, so the game keeps running — under Where
     *  Game controls work. The card's words say Game controls; the title keeps the 5-word rule. */
    val GC_SCREEN = NavCard("gc_screen", HubPage.CONTROLLER, "Open on the other screen")   // 1.5-beta3 (M2): the inset row of LAYER
    val WHICH_SCREEN = NavCard("screen", HubPage.CONTROLLER, "Which screen has the controller")
    // ── the Thor's page (1.5-beta3, F3 / C7 fold: the three in its More options) ──
    val HOME_TWICE = NavCard("home2", HubPage.THOR, "Home needs two presses", inMore = true)
    val NAMES_PRINTED = NavCard("printed", HubPage.THOR, "Names as printed", inMore = true)
    /** Build 18 (C11, T18-10): the name games list for the Thor's controller — on its page (was "Settings for every controller"). */
    val THOR_NAME = NavCard("thor:name", HubPage.THOR, "Its name in games", inMore = true)
    // ── one controller's page (the template: the Thor's, each connected one's) ──
    val TEST_IT = NavCard("pad:test", NavPages.CONTROLLER_PAGE, "Test it")
    val PAD_GAMES = NavCard("pad:games", NavPages.CONTROLLER_PAGE, "Its buttons in games")
    val PAD_SETUP = NavCard("pad:wizard", NavPages.CONTROLLER_PAGE, "Set up its buttons")
    /** dev build 18f: a connected controller drives the Thor's copy (games see only the Thor's controller) — its page's
     *  What games see. */
    val PAD_SEAT = NavCard("pad:seat", NavPages.CONTROLLER_PAGE, "Plays as the Thor's controller")
    /** dev build 18f: a PlayStation controller's touchpad moves Android's pointer — its page's Home and combos. */
    val PAD_TOUCHPAD = NavCard("pad:touchpad", NavPages.CONTROLLER_PAGE, "Touchpad moves the pointer")
    // ── Settings for every controller ──
    val HANDLES = NavCard("handles", HubPage.EXTPADS, "Wayfinder handles controllers")
    val ORDER = NavCard("order", HubPage.EXTPADS, "Player order")
    /** 1.5-beta3 b3zb (T16, 2026-11-29): how long a controller that goes away keeps its player place, right under
     *  [ORDER]. Its full label, "Keep a player's place when a controller leaves" (8 words), cut to the 5-word title cap
     *  (NavPathsTest cardsAreWellFormed); its line and its sheet say the rest. */
    val KEEP_PLACE = NavCard("keepplace", HubPage.EXTPADS, "Keep a player's place")
    val TV = NavCard("tv", HubPage.EXTPADS, "On a TV or monitor")
    val COMBINE = NavCard("combine", HubPage.EXTPADS, "Combine Joy-Cons", inMore = true)              // 1.5-beta3 (F4)
    /** b18m: a controller connected for the first time starts with [PAD_SEAT] on (games keep seeing only the Thor's). Its full
     *  label, "New controllers play as the Thor's controller" (7 words), cut to the 5-word title cap (NavPathsTest
     *  cardsAreWellFormed); its On line says it whole: "… plays as the Thor's controller". */
    val SEAT_NEW = NavCard("seatnew", HubPage.EXTPADS, "New controllers play as Thor's", inMore = true)   // 1.5-beta3 (F4)
    // ── Screens (dev build 17, WP11: screen switching — there whatever the quick panel or Features) ──
    val PAIRS = NavCard("pairs", HubPage.SCREENS, NavPages.title(HubPage.PAIRS))
    val RESTORE = NavCard("screens:restore", HubPage.SCREENS, "Screens back after a restart", inMore = true)   // 1.5-beta3 (F7)
    /** Build 18 (GitHub #98): which screen a screenshot takes, and where screen recordings go. Build 18 (B7, pF24): out of
     *  More options — a section of its own. */
    val SCREENSHOTS = NavCard("screens:shots", HubPage.SCREENS, "Screenshots")
    // build 18 (B3, hF2 / D8): every card Search opens — the page opens on it (its More options too)
    val BRIGHTNESS = NavCard("screens:brightness", HubPage.SCREENS, "Brightness")
    val GESTURE = NavCard("screens:gesture", HubPage.SCREENS, "Off with 3 fingers")
    val WAKE2 = NavCard("screens:wake2", HubPage.SCREENS, "Wake with a double tap")
    val IDLE = NavCard("screens:idle", HubPage.SCREENS, "Off when unused")          // 1.5-beta3 (R5): was "Turn it off when unused"
    val COLOUR = NavCard("screens:colour", HubPage.SCREENS, "Colour", inMore = true)
    val DND = NavCard("screens:dnd", HubPage.SCREENS, "Do not disturb while playing", inMore = true)
    val AWAKE = NavCard("screens:awake", HubPage.SCREENS, "Stay awake", inMore = true)
    val FPS = NavCard("screens:fps", HubPage.SCREENS, "Show the frame rate", inMore = true)
    val NAVBAR = NavCard("screens:navbar", HubPage.SCREENS, "Keep the navigation bar hidden", inMore = true)
    /** 1.5-beta3 (M1): Appearance › Hub screen and Hints › Combos on the other screen as one card (the same two prefs). */
    val WHERE_OPENS = NavCard("screens:opens", HubPage.SCREENS, "Where Wayfinder opens", inMore = true)
    /** 1.5-beta3 b3zb (GitHub #153, 2026-11-29): which of the device's own screens turn off while a TV is plugged in
     *  ([DockScreens]). Its full label, "When a TV or monitor is plugged in" (8 words), cut to the 5-word title cap (NavPathsTest
     *  cardsAreWellFormed); its line and its sheet say the rest. Slice 7d-2: drawn on every device; without a second screen of its own
     *  ([CardShown.panels] false) it asks what a plugged-in screen is ([ExternalIs]). */
    val DOCK_SCREENS = NavCard("screens:dock", HubPage.SCREENS, "With a TV plugged in", inMore = true)
    /** 1.5-beta3 (F8): how a move looks — Appearance's More options (was Screens'; its id kept, links and Back find it). */
    val ANIMATE = NavCard("screens:animate", HubPage.APPEARANCE, "Animate apps moving between screens", inMore = true)
    // ── Sound ──
    val VOLUME = NavCard("sound:volume", HubPage.SOUND, "Volume")
    val SPEAKER = NavCard("sound:speaker", HubPage.SOUND, "Speaker sound fix")
    val HEADEQ = NavCard("sound:headeq", HubPage.SOUND, "Headphones & Bluetooth EQ")
    val BOOST = NavCard("sound:boost", HubPage.SOUND, "Volume boost", inMore = true)
    val LINKED = NavCard("sound:linked", HubPage.SOUND, "Volume buttons change both screens", inMore = true)
    // ── Appearance ──
    val THEME = NavCard("appearance:theme", HubPage.APPEARANCE, "Theme")
    val OWN_COLOURS = NavCard("appearance:own", HubPage.APPEARANCE, "Your own colours")
    val BUTTON_COLOURS = NavCard("appearance:buttons", HubPage.APPEARANCE, "Button colours")   // 1.5-beta2 (GitHub #134)
    /** 1.5-beta3 (step L; menu = plan): the colour sets, a card of their own right under Theme (hidden under Your
     *  colours). */
    val COLOUR_SET = NavCard("appearance:colours", HubPage.APPEARANCE, "Colour set")
    /** 1.5-beta3 (step L): Glass or Plain; the three glass settings are its rows (glassmove = style). */
    val STYLE = NavCard("appearance:style", HubPage.APPEARANCE, "Style")
    /** 1.5-beta3 (step L; hc = plain): a switch of Style, shown while Plain is on. */
    val HIGH_CONTRAST = NavCard("appearance:contrast", HubPage.APPEARANCE, "High contrast")
    // 1.5-beta3 (step L, glassmove = style): rows of the Style card (were in More options; ids kept, links and Search land there)
    val BACKDROP = NavCard("appearance:backdrop", HubPage.APPEARANCE, "Glass backdrop")
    val SEE_THROUGH = NavCard("appearance:see", HubPage.APPEARANCE, "See-through glass")
    val REFRACTION = NavCard("appearance:refraction", HubPage.APPEARANCE, "Light refraction")
    /** Drawn only while [Simplify.M1] is off (1.5-beta3: [WHERE_OPENS] in its place). */
    val HUB_SCREEN = NavCard("appearance:hub", HubPage.APPEARANCE, "Hub screen", inMore = true)
    // ── Hints, Battery, Sleep, Stick lights, Keyboard ──
    val RECENTS_HINT = NavCard("hints:recents", HubPage.HINTS, "Recent apps: the controller hint")
    val LIMIT80 = NavCard("battery:limit", HubPage.BATTERY, "Stop charging at 80 %")
    val DIRECT = NavCard("battery:direct", HubPage.BATTERY, "Direct power when plugged in")
    /** 1.5.1 (disc): GitHub D163, Direct power turned on by a rule (ChargeAuto.kt), right under DIRECT. */
    val DIRECT_AUTO = NavCard("battery:direct_auto", HubPage.BATTERY, "Rest the battery by itself")   // not "Direct …": "direct" finds the Direct power card first
    // 1.5-beta2 (big test t2, 2026-10-26): "Lid closed: Direct power off" (battery:lid_direct, Q3) removed before release
    val LID_PAUSE = NavCard("sleep:lidpause", HubPage.SLEEP, "Lid closed: pause media")
    val LID_MAGNET = NavCard("sleep:magnet", HubPage.SLEEP, "Magnetic charging cable")   // 1.5-beta3 (GitHub D#149)
    /** 1.5-beta4 (2026-12-05): Android's stuck Wi-Fi scanner ([WifiScanGuard]); always drawn. */
    val WIFI_GUARD = NavCard("sleep:wifiguard", HubPage.SLEEP, "Wi-Fi scanner guard")
    // 1.5-beta3 (F6): Sleep's conditions and its log, in its More options (the conditions only while Sleep actions is on)
    val SLEEP_BATTERY = NavCard("sleep:battery", HubPage.SLEEP, "Only below a battery level", inMore = true)
    val SLEEP_CHARGING = NavCard("sleep:charging", HubPage.SLEEP, "Only when not charging", inMore = true)
    val SLEEP_SAVER = NavCard("sleep:saver", HubPage.SLEEP, "Only in Battery Saver", inMore = true)
    val SLEEP_HOURS = NavCard("sleep:hours", HubPage.SLEEP, "Only at these hours", inMore = true)
    val SLEEP_LOG = NavCard("sleep:log", HubPage.SLEEP, "What it did", inMore = true)
    val LIGHTS_FOLLOW = NavCard("lights:follow", HubPage.LIGHTS, "Follow the screens' brightness")
    /** 1.5-beta4 item 14 (GitHub D#154): the stick rings blink red when the battery is low (the global page only). */
    val LIGHTS_LOW = NavCard("lights:lowbattery", HubPage.LIGHTS, "Blink on low battery")
    val KB_WHERE = NavCard("keyboard:where", HubPage.KEYBOARD, "Where it opens")
    val KB_DPAD = NavCard("keyboard:dpad", HubPage.KEYBOARD, "The D-pad picks the keys")
    /** 1.5-beta3 (F10): Keyboard & mouse's fold, named after it (its row: a link lands there; DeckEditor.kt). */
    val KB_DECK = NavCard("keyboard:deck", HubPage.KEYBOARD, "Keyboard & mouse for games")
    /** b18h (GitHub #49, #99): the trackpad's Pointer speed — Keyboard & mouse for games (DeckEditor.kt; 1.5-beta3, F10: its fold). */
    val KB_SPEED = NavCard("keyboard:pointer_speed", HubPage.KEYBOARD, Say.POINTER_SPEED, inMore = true, fold = KB_DECK.title)
    /** 1.5.1 (disc): GitHub D164, a one-finger scroll strip along the trackpad's right edge (deck/EdgeScroll.kt). */
    val KB_EDGE = NavCard("keyboard:edge_scroll", HubPage.KEYBOARD, "Scroll strip", inMore = true, fold = KB_DECK.title)
    val KB_PADS = NavCard("keyboard:pads", HubPage.KEYBOARD, "Each app's pad", inMore = true, fold = KB_DECK.title)
    val KB_MYPAD = NavCard("keyboard:my_pad", HubPage.KEYBOARD, "My pad", inMore = true, fold = KB_DECK.title)
    /** 1.5-beta3 (F14, GitHub #65): which pads and trackpad modes Keyboard & mouse shows (all by default; DeckEditor.kt). */
    val KB_SHOWN = NavCard("keyboard:pads_shown", HubPage.KEYBOARD, "Which pads show", inMore = true, fold = KB_DECK.title)
    /** b18i (D3, GitHub #99): the thin keyboard window on the typing screen (some games need it) — under Where it opens. */
    val KB_BAR = NavCard("keyboard:thin_bar", HubPage.KEYBOARD, Say.THIN_BAR)
    /** 1.5.1 (GitHub #169): half-screen keys with one screen or docked on a TV, on by default (KeyboardPage.kt). */
    val KB_COMPACT = NavCard("keyboard:compact", HubPage.KEYBOARD, Say.COMPACT_KEYS)
    /** 1.5-beta2 (Q7, GitHub D#125 / #106): a row of numbers above the letters, off by default (KeyboardPage.kt). */
    val KB_NUMBERS = NavCard("keyboard:number_row", HubPage.KEYBOARD, "Number row above the letters")
    /** 1.5-beta4 (batch 7, swipe typing, GitHub D#123; H14 i): slide across the letters to type a word, on by default. */
    val KB_SWIPE = NavCard("keyboard:swipe", HubPage.KEYBOARD, "Swipe to type")
    /** 1.5-beta4 (batch 7): swipe offers no offensive word while on (the default). */
    val KB_SWIPE_BLOCK = NavCard("keyboard:swipe_block", HubPage.KEYBOARD, "Block offensive words")
    /** 1.5-beta3 (step L; keystyle2 = pictures): the keys' look, three pictures (Glass, Plain,
     *  Black keys), with its two rows: the key colours and "See-through keys" (kbname). Both keyboards (kbscope = both). */
    val KB_LOOK = NavCard("keyboard:look", HubPage.KEYBOARD, "How the keys look")
    val KB_COLOURS = NavCard("keyboard:colours", HubPage.KEYBOARD, "Key colours")
    val KB_CLEAR = NavCard("keyboard:clear", HubPage.KEYBOARD, "See-through keys")
    // ── Help & status (under "System access": a header, not a step) ──
    val HELP_LAYER = NavCard("help:layer", HubPage.HELP, "Input layer")
    /** Build 18 (B11, MORE-05): the System access row (moving apps, brightness, audio, sleep) — Troubleshooting's fix opens it. */
    val HELP_ACCESS = NavCard("help:access", HubPage.HELP, "System access")
    /** 1.5 (GitHub #159): the Screen log card, under "Bottom screen stays black" (Hub.kt's ScreenLogCard). */
    val HELP_SCREEN_LOG = NavCard("help:screenlog", HubPage.HELP, "Screen log")
    /** 1.5.1 (ram-g): the Gentler memory killer, under the Screen log (Hub.kt's MemGuardCard, MemGuard.kt). */
    val MEM_GUARD = NavCard("help:memguard", HubPage.HELP, "Gentler memory killer")
    // build 18 (B3): Help's rows Search opens
    val UPDATES = NavCard("help:updates", HubPage.HELP, "Check for updates")
    val BACKUP = NavCard("help:backup", HubPage.HELP, "Back up now")
    val A11Y = NavCard("help:a11y", HubPage.HELP, "Accessibility service")
    /** b19 (I12): under Check for updates, two presses: what the Guide's sites saved, for every game (GuideCache.clearSiteData). */
    val GUIDE_DATA = NavCard("help:guide_data", HubPage.HELP, "Clear the Guide's site data", inMore = true, fold = GUIDE_FOLD)
    /** 1.5-beta2 (Q10): next to it, two presses: the pinned pages' offline copies (GuideCache.dropCopies; the pins stay). */
    val GUIDE_COPIES = NavCard("help:guide_copies", HubPage.HELP, "Remove the offline copies", inMore = true, fold = GUIDE_FOLD)
    // ── dev build 17 (WP9): the cards Help, Search and the Combos page point at ──
    val COMBO_LIST = NavCard("hints:list", HubPage.HINTS, "Combo list while holding")
    /** Drawn only while [Simplify.M1] is off (1.5-beta3: [WHERE_OPENS] in its place). */
    val YOUR_COMBOS = NavCard("hints:sheet", HubPage.HINTS, "Combos on the other screen")
    /** 1.5-beta3 (GitHub D#140): the pop-ups that confirm what you did (AppSettings.comboPills, pref `combo_pills`). D-4: was
     *  "Pop-ups after a combo"; Off hides every confirmation, wherever it comes from (Overlays.pill's `done`). */
    val COMBO_PILLS = NavCard("hints:pills", HubPage.HINTS, "Pop-ups that confirm what you did")
    /** 1.5-beta3: automatic backups to a folder the user picks (AutoBackup; off by default). */
    val AUTO_BACKUP = NavCard("help:autobackup", HubPage.HELP, "Automatic backups")
    val PANEL_AYN = NavCard("panel:ayn", HubPage.PANEL, "AYN button opens the panel")
    val PANEL_TAKES = NavCard("panel:takes", HubPage.PANEL, "The panel takes the controller")     // 1.5-beta3 (F9): no fold
    /** 1.5.1 (disc): GitHub D165, a Home tap (a connected controller's, or docked) opens the panel (ButtonEngine TvHomeRules). */
    val PANEL_TV_HOME = NavCard("panel:tv_home", HubPage.PANEL, "Home opens the panel")
    /** 1.5-beta3 (M6, step P): the panel's cards, arranged by drag and drop on the Quick panel page (the panel's own Arrange). */
    val PANEL_CARDS = NavCard("panel:cards", HubPage.PANEL, "Panel cards")
    /** 1.5-beta3 (panel rework): the Quick panel page's way to the panel's pages: Arrange on the panel, Show me
     *  how, Reset the panel. Drawn while [PanelPages.ON] ([PANEL_CARDS] then is not: [simplifyHidden] says which). */
    val PANEL_ARRANGE = NavCard("panel:arrange", HubPage.PANEL, "Arrange the panel")
    /** 1.5-beta2 (b2d pass, polish; Q8, GitHub #51): the AYN button's double tap row (Combos, under its tap and hold; the
     *  Quick panel page draws it too): Search lands on it (it landed on the tap row, two rows above). */
    val AYN_DOUBLE = NavCard("ayn:double", HubPage.CONTROLS, "AYN button double tap")
    /** 1.5-beta3 step M (F5, GitHub D#114 / #76): the AYN button held holds the controller back from the game (Combos, under
     *  the AYN button's rows; off by default): AYN + a stick works with Game controls on ([AynGate]). */
    val AYN_GATE = NavCard("ayn:gate", HubPage.CONTROLS, "AYN combos with sticks")
    /** Features' row for Game controls: its value, and the way to their one editor ([LAYER], rule 7). */
    val FEATURES_GC = NavCard("features:gc", HubPage.FEATURES, "Game controls")
    /** 1.5-beta3 (M3): Features' row for the quick panel: its value, and the way to its one switch ([PANEL_AYN]). */
    val FEATURES_PANEL = NavCard("features:panel", HubPage.FEATURES, "Quick panel")
    /** 1.5-beta3 step K (F28): the languages shipped, English first (More › Language). */
    val LANGUAGE = NavCard("language:list", HubPage.LANGUAGE, "Wayfinder's language")
    /** A connected controller's Back and AYN button (theme G's row on its page). 1.5-beta2 (GitHub #137): its Home too. */
    val PAD_SPARES = NavCard("pad:spares", NavPages.CONTROLLER_PAGE, "Home, Back and AYN buttons")
    // ── a game's page: its app's own settings, and Game controls' popups ──
    val APP_COMBOS = NavCard("game:combos", NavPages.GAME, "Wayfinder combos")
    val APP_LIGHTS = NavCard("game:lights", NavPages.GAME, "Stick lights")
    // 1.5-beta3 (F5): an app's two rare settings, in its page's More options (per-app values unchanged)
    // b3zb: "When the app moves", paired with Game settings' [GC_MOVE]
    val APP_MOVE = NavCard("game:move", NavPages.GAME, "When the app moves", inMore = true)
    val APP_BACK = NavCard("game:back", NavPages.GAME, "Back button", inMore = true)
    // build 18 (B11, MORE-12): Game controls' section is "Game settings" — "More" named the Hub page too
    val GC_PLAYER1 = NavCard("gc:player1", NavPages.GAME, "Player 1", section = "Game settings")
    val GC_APP_LAYER = NavCard("gc:layer", NavPages.GAME, "Game controls in this app", section = "Game settings")
    val GC_LIGHTS = NavCard("gc:lights", NavPages.GAME, "Stick lights", section = "Performance")
    /** 1.5-beta3 b3zb: does the controller follow this app to the other screen
     *  (was "When it moves to the other screen"); its line names [APP_MOVE]'s place, and that card's names this one. */
    val GC_MOVE = NavCard("gc:move", NavPages.GAME, "Controller when the app moves", section = "Game settings")
    /** What a controller's change or Remove replaced (D7 / critique B5): the pills send here. */
    val GC_BRING_BACK = NavCard("gc:bringback", NavPages.GAME, "Bring back", section = "Game settings › These controls")
    /** The Thor's gyro for a game (its pill on the drawing opens it). */
    val GC_GYRO = NavCard("gc:gyro", NavPages.GAME, "Gyro")

    val all: List<NavCard> = listOf(EVERY, COMBOS, LAYER, WHICH_SCREEN, HOME_TWICE, NAMES_PRINTED, TEST_IT, PAD_GAMES, PAD_SETUP,
        HANDLES, ORDER, TV, COMBINE, PAIRS, RESTORE, SCREENSHOTS, HELP_LAYER, COMBO_LIST, YOUR_COMBOS, PANEL_AYN, PANEL_TAKES, FEATURES_GC,
        PAD_SPARES, APP_COMBOS, APP_LIGHTS, GC_PLAYER1, GC_APP_LAYER, GC_LIGHTS, GC_BRING_BACK, GC_GYRO, GC_MOVE,
        // build 18 (B3)
        BRIGHTNESS, GESTURE, WAKE2, IDLE, COLOUR, DND, AWAKE, FPS, NAVBAR, ANIMATE, VOLUME, SPEAKER, HEADEQ, BOOST, LINKED,
        THEME, OWN_COLOURS, BUTTON_COLOURS, BACKDROP, SEE_THROUGH, REFRACTION, HUB_SCREEN, RECENTS_HINT, LIMIT80, DIRECT, LID_PAUSE, LIGHTS_FOLLOW,
        KB_WHERE, KB_DPAD, UPDATES, BACKUP, A11Y,
        HELP_ACCESS,                                                       // build 18 (B11)
        THOR_NAME,                                                         // build 18 (C11)
        PAD_SEAT, PAD_TOUCHPAD,                                            // dev build 18f
        KB_SPEED,                                                          // b18h
        GC_SCREEN,                                                         // b18i (D1)
        KB_BAR,                                                            // b18i (D3)
        KB_COMPACT,                                                        // 1.5.1 (#169)
        SEAT_NEW,                                                          // b18m
        KB_NUMBERS,                                                        // 1.5-beta2 (Q7)
        LIGHTS_LOW,                                                        // 1.5-beta4 (D#154)
        GUIDE_DATA,                                                        // b19 (I12)
        GUIDE_COPIES,                                                      // 1.5-beta2 (Q10)
        AYN_DOUBLE,                                                        // 1.5-beta2 (b2d pass, Q8)
        // 1.5-beta3 (simplify: M1, M3, F5, F6, F10; GitHub D#140)
        WHERE_OPENS, FEATURES_PANEL, APP_MOVE, APP_BACK, SLEEP_BATTERY, SLEEP_CHARGING, SLEEP_SAVER, SLEEP_HOURS, SLEEP_LOG,
        KB_DECK, KB_PADS, KB_MYPAD, COMBO_PILLS,
        AUTO_BACKUP,                                                       // 1.5-beta3
        COLOUR_SET, STYLE, HIGH_CONTRAST, KB_LOOK, KB_COLOURS, KB_CLEAR,  // 1.5-beta3 (step L)
        PANEL_CARDS,                                                       // 1.5-beta3 (step P)
        KB_SHOWN,                                                          // 1.5-beta3 (F14)
        AYN_GATE,                                                          // 1.5-beta3 (F5)
        LID_MAGNET,                                                        // 1.5-beta3 (GitHub D#149)
        LANGUAGE,                                                          // 1.5-beta3 step K (F28)
        PANEL_ARRANGE,                                                     // 1.5-beta3 (panel rework)
        KEEP_PLACE,                                                        // 1.5-beta3 b3zb (T16)
        DOCK_SCREENS,                                                      // 1.5-beta3 b3zb (GitHub #153)
        KB_SWIPE, KB_SWIPE_BLOCK,                                          // 1.5-beta4 (batch 7, D#123)
        HELP_SCREEN_LOG,                                                   // 1.5 (GitHub #159)
        WIFI_GUARD,                                                        // 1.5-beta4 (the Wi-Fi scanner hang)
        MEM_GUARD,                                                         // 1.5.1 (ram-g)
        DIRECT_AUTO, KB_EDGE, PANEL_TV_HOME)                               // 1.5.1 (disc)

    /** dev build 17 (WP9): a card by its id — a deep link's `card` extra (an unknown id: null, ignored). */
    fun byId(id: String?): NavCard? = all.firstOrNull { it.id == id }
}

object Nav {
    const val SEP = " › "
    /** A sample route of a kind of page ("extpad:*" → "extpad:x"): what [hubParent] knows. */
    private fun route(page: String) = if (page.endsWith(":*")) page.dropLast(1) + "x" else page

    /** The page chain from the top (Home left out), [hubParent] upward: "Battery", "Sleep & standby". A kind of page ends with
     *  [name] ("Controller", "DualSense"; "Games", "that app"). */
    fun chain(page: String, name: String? = null): List<String> =
        generateSequence(hubParent(route(page))) { hubParent(it) }.takeWhile { it != HubPage.HOME }.toList().reversed()
            .map { NavPages.title(it) } + NavPages.title(page, name)

    /** A page's place: "Battery › Sleep & standby", "Controller › DualSense". */
    fun place(page: String, name: String? = null, inWayfinder: Boolean = false): String =
        ((if (inWayfinder) listOf(NavPages.title(HubPage.HOME)) else emptyList()) + chain(page, name)).joinToString(SEP)

    /** A card's place: "Controller › Where Game controls work". [from] leaves out the chain up to that page (inside Game
     *  controls: "More › Player 1"); [inWayfinder] puts "Wayfinder ›" first (a pill over a game). */
    fun path(card: NavCard, name: String? = null, from: String? = null, inWayfinder: Boolean = false): String {
        // 1.5-beta3 (GSL-199, the one fold rule): the fold's step only while it is drawn as a fold (a fold of one card is
        // drawn in place: Appearance's Animate said "› More options ›" with no such row on the page)
        val all = chain(card.page, name) + listOfNotNull((card.fold ?: "More options").takeIf { CardVisibility.folded(card) }, card.section) + card.title
        val start = from?.let { chain(it, name) }?.takeIf { all.take(it.size) == it }?.size ?: 0
        return ((if (inWayfinder && start == 0) listOf(NavPages.title(HubPage.HOME)) else emptyList()) + all.drop(start)).joinToString(SEP)
    }

    /** A Hub page can be opened on it — a controller's page needs which one ([key]). dev build 17 (WP9): never a card of a
     *  game's page (Game controls' popups, its app's settings: in a game no Hub page opens, K13) — a path says where. */
    fun canGo(card: NavCard, key: String? = null): Boolean =
        card.section == null && (!card.page.endsWith(":*") || (card.page == NavPages.CONTROLLER_PAGE && key != null))

    /** b18r3 (B12, r1 BUG-2): the id of the row on [page]'s parent page ([hubParent]) that opens it — what Back from a page
     *  no row opened (a deep link, a quick panel tile, an "Open Wayfinder" target) focuses there (Hub.kt hubBack). The rows
     *  draw THIS id (their `id =`; NavPathsTest pins both ends), so the two can't drift: the Combos row is the registry's
     *  "combos" while its page is "controls" — Back from a deep-linked Combos landed on The Thor (the first row). A page whose
     *  row has its own name (the More rows, Battery's Sleep row, Help's licenses row) is its own id. The Test page of the
     *  controller in hand ("padtest") has no row of its own on the Controller page: The Thor's row, the way to a Test it.
     *  b18r3 (review): a game's or an app's own Stick lights ("lights:<key>") is opened on its page by Game controls'
     *  Performance ("Colours and brightness ›"): that header control ([GameTabRules.Opener.PERF] — the page opens on Game
     *  controls). Never the app settings' "Stick lights" row ("game:lights"): drawn only on a game's page (not on an app's,
     *  from the Hub) and opening its APP's lights — Back landed one screen down on "Opens on", or on the other editor's row. */
    fun rowTo(page: String): String = when {
        page == HubPage.CONTROLS -> NavCards.COMBOS.id
        page == HubPage.EXTPADS -> NavCards.EVERY.id
        page == HubPage.PAIRS -> NavCards.PAIRS.id
        page == HubPage.THOR || page == HubPage.PADTEST -> padRow(HubPage.THOR)
        page.startsWith("extpad:") -> padRow(page.removePrefix("extpad:"))
        page.startsWith("padtest:") -> NavCards.TEST_IT.id
        page.startsWith("controls:") -> NavCards.APP_COMBOS.id
        page.startsWith("lights:") -> GameTabRules.Opener.PERF.id
        page.startsWith("remap:") || page.startsWith("play:") -> appTile(GameProfiles.pkgOf(page.substringAfter(':')))
        else -> page
    }

    /** b18r3: a controller's row on the Controller page — the Thor's ([HubPage.THOR]) or one connected controller's (its key). */
    fun padRow(key: String): String = "pad:$key"

    /** b18r3: an app's tile on the Games page (a game of it opens its app's tile's page too). */
    fun appTile(pkg: String): String = "app:$pkg"

    /** Build 18 (B7 addendum, MORE-D18): a "More options" row's value — the titles of the cards inside, lower case, as many
     *  as fit [max] characters ("glass backdrop · see-through glass · light refraction · hub screen"), then "…". Built from
     *  the registry, so the row can't promise what isn't there. */
    fun moreValue(cards: List<NavCard>, max: Int = 70): String {
        val titles = cards.map { it.title.replaceFirstChar { c -> c.lowercase() } }    // review fix: names keep their capitals ("Wayfinder")
        val out = StringBuilder()
        for ((i, t) in titles.withIndex()) {
            val next = if (i == 0) t else " · $t"
            if (out.isNotEmpty() && out.length + next.length > max) return "$out…"
            out.append(next)
        }
        return out.toString()
    }
}

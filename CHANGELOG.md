# Changelog

## 1.5.1, December 2026

A small update to 1.5: fewer apps closed for memory during games, the keyboard and quick panel asks from GitHub, and
fixes. It installs over 1.5 and keeps your settings.

**New**
- **Pages of your own on the quick panel**: in Arrange, the + after the page names adds a page, up to four. Start it
  empty, or with Game stats, Battery or Media and sound: only widgets that are not on the panel yet go on it. Press A on
  the page's name (X on any page name, or tap it) to name the page from a short list (or, on the bottom screen, type up
  to 16 characters), move it left or right, or delete it. What was on a deleted page can be added again.
- **Gentler memory killer** (More › Help & status › If something's wrong, off): when a game loads, the Thor often closes
  Wayfinder and the bottom screen's home to free memory. On, Android waits longer before closing an app. It is set at a
  quiet moment (never while an app is opening), not in the first 5 minutes after a restart, and a restart undoes it. It
  is off because, when memory really runs out, the longer wait could freeze or restart the Thor. If the Thor restarts
  soon after you first turn it on, it turns itself off. The first time Android closes Wayfinder, your home or a game for
  memory, one silent notification offers it.
- **What Android closed for memory**: the Screen log now says when Android closed Wayfinder, your game or your home to
  free memory, and why. Other apps are only counted, never named. Copy report adds the past week.
- **Rest the battery by itself** (#163, Battery, off): plugged in, Wayfinder turns on Direct power once the battery
  reaches your level (20, 40, 60 or 80 %), always or only while you play, so the battery rests. Unplugged, it turns
  Direct power off again. It never touches a Direct power you turned on yourself.
- **Scroll strip** (#164, Keyboard › Keyboard & mouse for games, off): in Mouse, a one-finger drag along the trackpad's
  right edge scrolls like a mouse wheel.
- **Home opens the quick panel** (#165, Quick panel › Home opens the panel, on): a tap of Home on a connected
  controller (the Xbox or PS button), or docked on a TV, opens the quick panel, so there is no need to hold it. A second
  tap goes home. The Thor's own Home in your hands still goes home. And two tiles to add in Arrange: **Close this app**
  and **Power off** (press each twice).
- **Seek bar on the Media card** (#153): on Full size, when the player gives the track's length. Tap or drag it, or
  press A, then Left / Right to jump 10 seconds.
- **Album art on the Media card**: the Media card shows the album cover or video picture when the player shares one,
  with the app's icon on its corner; otherwise the app's icon, as before.
- **Plus and minus buttons** (#166): Keyboard & mouse for games › Pointer speed now puts the trackpad's plus and minus
  buttons On the right, On the left, or Off.
- **Show the keyboard** (#160): a combo action (Combos › Controller) that shows or hides Wayfinder Keyboard's keys for
  the text box in use. And Keyboard › Keep a thin bar now lets you pick what the bar says: Full, Short or Empty.
- **Half-screen keys on one screen or a TV** (#169, Keyboard, on): docked or with one screen, Wayfinder Keyboard opens on
  half of the screen you see, with a line that shows your text, and the same keys and buttons. If the text box is in the
  lower half, the keys go to the top. Turn off Half-screen keys for the usual keyboard.
- **Game's stick curve** (Game controls › Gyro › More gyro feel, off): many games turn the camera slowly for small stick
  moves. Mild or Steep makes up for it, so small turns of the Thor move the camera more.

**Changed**
- **The quick panel's widgets show when you press them**: a card or tile dims and shrinks a little while A or your
  finger is on it, and the focus no longer grows into the next widget.
- **Docked on a TV, the quick panel is drawn at the Thor's size**, so it looks like the top screen's panel.
- **Quick panel tiles match the widgets**: the same rounded corners, and every tile's name sits on the same line. A tile
  that can't act now shows its icon crossed out and says why, without fading. Performance, Fan and Refresh rate show
  their mode in grey; a tile that is on shows it in your accent colour.
- **A cleaner look for all the quick panel's widgets**: one card style, bigger numbers with small units ("58°", "64 %",
  "9.6 W", "1 h 23 min"), a small title on the taller widgets, and clearer empty and loading states. Widgets side by
  side line up their numbers and their captions. A long text now shows a shorter form before it is cut. Brightness and
  volume is one card with its two halves. Alert numbers read redder and stand out over good news, page names show in
  Arrange more often, also at larger font sizes, empty widgets say what they are, and the page sheets dim the panel
  behind them.
- **Colour only when something needs you**: normal readings are white. A temperature turns amber and then red only when
  it is really warm (CPU and GPU 80° and 90°, battery 42° and 46°), the frame rate when it falls well under the screen's
  refresh rate, storage under 10 % free. The words say it too ("CPU · hot", "Frame rate · low", "Storage low"), at every
  size. Warning words are drawn a little lighter so they stay easy to read over a bright game, and On shows clearly in
  every look, Plain too.
- **The Battery widget warns you**: its number turns amber at 30 % and red at 15 % and it says Low or Very low. While
  charging it is green and says Charging, even when low, and shows how long until it is full when Android knows it. The
  full-row Battery shows the level, time left, power and temperature side by side. The battery in Details does the same.
- **Temperatures, Frame rate, Details, Storage and This session show more at a glance**: Temperatures adds a 10-minute
  CPU graph in a full row; large, it shows CPU and GPU with bigger temperature and load graphs, the load as numbers and
  the battery's temperature next to the title. Frame rate shows "58 FPS" over the average and lowest with the screen's
  refresh rate as a dashed line, on a cleaner graph that still shows a single stutter, and A turns the on-game counter
  on or off ("Frame rate shown on the game"); Details shows 4 big numbers in a full row and up to 6 readouts as numbers
  over names; Storage adds the total and a bar that shows the free space; This session adds the battery used, the rate
  per hour and the average frame rate, which warns when it is low.
- **This app's settings fits in half a row** (its size when you add it): "Settings for" the game, where its settings
  come from, and a Keep or Use my usual button. The full row shows the Performance, Fan and Refresh rate in effect, and
  its button just says Keep. With nothing to keep, an arrow shows that A opens Wayfinder's Games page.
- **Performance** is one row per setting with its name, the chosen one lit with a check. In a full row its levels sit
  beside Fan and Refresh rate buttons. It says "Pulse sets it" when Pulse controls the fan and refresh rate.
- **Screen modes is one bar under its name**: Both, Top and Bottom, each with a small picture of the screens it
  lights, the chosen one with a check.
- **Brightness and Volume**: the slider takes the whole row, the value says Mixed when the two screens differ, and
  Volume's icon shows the speaker muted at 0. Brightness has a sun icon.
- **Media**: the playing app's icon opens it (the Open button is gone), and with nothing playing the widget just says
  so (only once it has looked: it no longer says so for a moment while music plays). The seek bar sits under the title in
  a full row, and the artist then shows beside the title.
- **Sound** shows where the sound goes, then the three switches side by side, each saying On or Off.
- **Controllers** shows each player's number and battery dots (amber at 1 of 4, a red ring at 0), with the name
  under it in a full row, and "Player 1: ... · 3 connected" in half a row. A controller's low battery is also said in
  words ("Battery low", "Player 2: battery empty"). The controller lock shows only while it is on ("Locked to top").
- **App pairs** shows each pair as a tile with its two apps' icons, and "All pairs ›" next to the title. The tiles fill
  the widget with no gaps, whatever the number of pairs, and with none saved it says what a pair is.
- **My pad keys by pressing them** (#168): in Presses keys, press the keys on a keyboard or on Keyboard & mouse (F4,
  Ctrl+S...) and they fill in. Typing their names still works.
- **Gyro Speed goes much higher**: up to ×10 on the Thor (was ×4) and up to 250 for a controller's Aim with motion (was
  50). When a quick turn puts the stick all the way, the game's own camera speed is the limit, so raise it in the game
  too.
- **The clipboard is a page of its own** on Wayfinder Keyboard (#160): the clipboard key opens it, newest text first. A
  pastes the lit text, X deletes it from Wayfinder's list (the system clipboard keeps it). A copy made while the page is
  open shows at once, and the light stays on the same text.
- **A held stick or D-pad keeps moving** on Wayfinder Keyboard (#160), on the keys or the text cursor.
- **Japanese word order**: the word suggestions now use Mozc's connection costs and its charge for a suffix typed alone,
  so the usual word comes first more often (辞書 before 自処, 橋 before 派し, 川 before 側, 無い before 内, 月 before 付き).
  A verb typed in full gets the verb first too: yonda gives 読ん before 四, omotta 思っ, itta 言っ.
- **The controller keeps working while Wayfinder restarts**: when Android closes Wayfinder, the controller, its button
  remaps and your external controllers carry on until it is back (up to 20 seconds). After repeated closings it also
  starts lighter, so it adds less to a game's load.
- **Japanese, Chinese and Korean** no longer say "new" in Keyboard › Add a language.
- **Screen record says when it has no sound** (#169): the default recording has no sound, and the message when it
  starts now says so and where to add it (Screens › Screenshots › Sound: Game sound).
- **ClusterTune tile** (#156): when the panel takes the controller and you tap Allow on the other screen, the controller
  now comes back to the panel's screen, on the profile list. When ClusterTune took a moment to send its profiles, the
  controller stayed on the tiles behind the list; it now goes to the list once the profiles are there.
- **Performance settings step aside when another app holds the CPU limits** (#170, such as Thor Guard), not only for
  ClusterTune and Pulse: no per-game performance, and the quick panel's Performance tile changes nothing, so the two
  never fight. Fan and refresh rate still work.

**Fixed**
- The Frame rate widget's FPS, Storage's free space and the one-line Details' names are now translated, and so are "GB"
  and "FPS" in Details' values, the Thor's name in the Controllers widget, and "none" and "idle".
- Wayfinder could freeze for a moment, and then miss or delay a button press, when the app in front was slow to answer.
  Its check of that app now runs in the background (#159).
- "When unused" could turn the bottom screen off under an app set to Keep on, when that app was on the bottom screen or
  covered it with its own screen (#161). Its Keep on now counts too. An app you open on the bottom screen, or one that
  starts showing its own screen there, now counts as use: the timer starts again, and if When unused had turned the
  bottom screen off, it comes back.
- Opening Search could leave Wayfinder Keyboard up but dead (Enter showed new line, A typed nothing). The keys now close
  by themselves when the box they were typing into goes away, with Keep a thin bar on or off: press A on the box to type
  again.
- The quick panel's Add page on the bottom screen did not scroll with the controller, and the focus could slip to the
  panel behind it (#153).
- In the quick panel's Arrange, three pages could show as one name and dots with room to spare. The page names now
  show whenever they fit; when they fit only that way, the controller key hints step aside while you browse (B is
  still on Done). By touch the touch hints always stay.
- Up from the quick panel's first row no longer lands on another page's name: it goes to the name of the page you are
  on, and Arrange, the compass and Close stay reachable. In Arrange it always lands on that name (it could land on the
  + and A then started a new page by surprise).
- With no game, Details' frame rate showed "No game" in big letters like a number. It now says it needs a game, in
  plain text, and a word in a number's place (the fan's mode, Idle, Charging, Muted) is never drawn as a big number.
- Changing page in the quick panel showed the two pages over one another for a moment. The old page now fades out
  first, then the new one fades in with a small shift toward where you are going. A D-pad press or a tap during the
  change no longer lands on the page you cannot see yet.
- Docked to a TV or glasses, the controller could stay on the bottom screen, which goes dark. It now moves to the main
  screen when you dock (#162).
- 8BitDo pads in DInput mode: Set up buttons skipped steps by itself (the pad's motion data was taken for presses), and
  Y showed as L1. Motion and maker data are now ignored, and 8BitDo pads get their printed button order (#167).
- A button set to Rapid now works as the first button of a combo (Rapid R2 + X): the combo fires every time, not only
  about half the time, and holding it shows its combos.
- Another app could block Wayfinder's combos and controller features by taking the name of its link to the system
  helper first. The name is now new and private each time Wayfinder starts. Also a few other small security fixes.
- In a translation, section headers, the Hub's status strip and some short words (a battery's "full", More's summary, a
  controller's battery for TalkBack) stayed in English (#128). They now follow the language.
- Texts with a unit in them (the Volume boost and Speaker fix texts, "+6 dB, with the speaker fix", the battery's
  "mAh now vs mAh design") were missing from the translation template, so they stayed in English. They can now be translated.
- With a headphones EQ on, the Volume boost line said "with the usb EQ" or "with the bluetooth EQ". It now reads "with
  the USB audio EQ" and "with the Bluetooth EQ", and can be translated.
- Wayfinder Keyboard on a TV could fill the whole TV after a password box, or after changing how the keys look. It stays
  on half the screen.

**Known limits**
- Gentler memory killer: after an uninstall it stays on until the Thor restarts.
- Gentler memory killer can't be used together with another memory tool, such as Thor Guard's Memory.
- Half-screen keys are not yet checked on a real TV. Docked with the TV showing its own apps, a text box on the dark top
  screen still gets the usual keyboard there.
- Home opens the quick panel: in an app with combos Off, Home still goes home. With a controller playing as the Thor's,
  the Thor's own Home tap opens the panel too.
- A backup or shared profile with a higher gyro Speed opens in an older Wayfinder at that version's top speed.
- Japanese: words are still scored one at a time (kanji gives 感じ before 漢字). A short reading typed alone can put a
  rarer or older form first, with the usual one close behind: jin 腎 before 人, koku 石 before 国, kon 根 before 今,
  satsu 册 before 冊, rai 來 before 来, nemu 睡 before 眠, yuku 征く before 行く, hiro 弘 before 広.
- The Media card's seek bar and its fix for Android 14 and later are not yet checked on a device. If a player can't be
  read, the bar stays hidden.
- Album art on the Media card and the quick panel on a real TV are not yet checked on a device.
- The other 1.5 limits below still apply (all but the Japanese and ClusterTune ones): Wayfinder Keyboard on a TV is
  still lightly tested, Mouse mode clicks as a mouse, swipe gives German nouns in lower case, More › Language lists
  English only, other apps' tiles can't go in the panel, and the two uninstall notes.

## 1.5, December 2026

The full release of 1.5. Below is what is new since 1.5-beta3. 1.5 also has everything in the 1.5-beta3, 1.5-beta2
and 1.5-beta1 entries below: coming from 1.4.1, all of it is new for you. The Download link and Wayfinder's update
notice now point to 1.5. It installs over 1.4.1 or a 1.5 beta and keeps your settings. Going back to 1.4.1 needs an
uninstall, and Wayfinder's settings go with it. Make a backup first (More › Help & status › Back up now): after a
reinstall, it brings back your game controls, but not your combos and settings.

**Before you install**
- **Coming from 1.4.1: update with no game running, then map your Bluetooth and USB controllers again in your
  emulators, once** (Eden, Dolphin…). Games now see each one as Wayfinder's controller ("… (Wayfinder)"). If your
  controllers misbehave, turn off Controller › Settings for every controller › "Wayfinder handles controllers": they
  then work as in 1.4.1.
- **Many settings moved since 1.4.1** to make the pages shorter. Nothing you set was reset, and Search finds every
  setting at its new place. The list is on the wiki:
  [Where things moved](https://github.com/Thor-Wayfinder/thor-wayfinder/wiki/Where-things-moved).
- **Wayfinder Keyboard's keys are flat (Plain) after the update from 1.4.1.** Keyboard › How the keys look brings Glass
  back, or picks Black keys.
- **Swipe to type is on after the update**, with Block offensive words. Keyboard › Swipe to type turns it off.
- **The stick lights blink red when the battery is low**, on at 15 % for everyone. Stick lights › Blink on low battery
  turns it off or picks another level.
- **The Wi-Fi scanner guard is on** (see New). Sleep & standby › Wi-Fi scanner guard turns it off.
- **The quick panel's Mouse mode tile is now Wayfinder's own Mouse mode** (see New). AYN's mouse mode has a tile of its
  own, "AYN's mouse mode", to add in the panel's Arrange, and a combo you set to AYN's mouse mode stays AYN's.

**New**
- **Swipe to type** (#123): on Wayfinder Keyboard, slide a finger across the letters and the word goes in when you lift.
  Swiped words get their spaces by themselves, none before a full stop. The other words it could be show above the keys
  until the next key: tap one to swap it in. Backspace right after a swipe deletes the whole word. A tap is still a tap,
  and the controller types as before. In every language with a word list (not Japanese, Chinese, Korean, Ukrainian,
  Arabic or Hebrew), never in a password or number box. It learns nothing, and the word lists are inside the app.
- **Block offensive words** (Keyboard, on): swipe hides swear words, English ones in other languages too. A few may
  still come up in some languages. Off, a swear word comes only when your swipe matches it best. Slurs are removed from
  swipe's word lists, in every language.
- **Mouse mode** (#155, #157, #111): a pointer any controller moves, also on a TV. The left stick moves it, the right
  stick scrolls, the right trigger clicks (held, it drags), the left trigger right clicks and B goes back. Hold both
  stick clicks for 2 seconds on any controller to turn it on or off; a quick press still goes to the game. The quick
  panel's Mouse mode tile, a combo set to Mouse mode, and Home + Y where Keyboard & mouse can't open (one screen, a TV)
  work too. Turning it on turns AYN's mouse mode off.
- **A Korean keyboard** (#158): Keyboard › Add a language › 한국어 (두벌식). The standard 2-set layout: syllables build as
  you type, Shift gives ㄲ ㄸ ㅃ ㅆ ㅉ ㅒ ㅖ, and Backspace takes back one part at a time. Space and Enter finish the
  syllable. Nothing to download.
- **A ClusterTune tile** (#156): quick panel › Arrange › add ClusterTune. It shows ClusterTune's profile, and a press
  lists its profiles to pick one. Needs ClusterTune 1.5 or later; the first time, ClusterTune asks if Wayfinder may use
  it. The Performance tile stays as before and points to the new tile.
- **Import an EQ** for headphones, USB audio or Bluetooth (#113): Sound › Headphones & Bluetooth EQ › Import… under the
  curve reads an AutoEQ or Equalizer APO file (GraphicEQ or ParametricEQ) or a JamesDSP preset (only its EQ), and it
  becomes that output's Custom. The curve shows it as it plays, in 40 steps. In an Equalizer APO file with parts for
  each channel or device, what applies to all is used, plus the first part. Moving a point carries on from it. Points
  that had to be limited are said, and a JamesDSP backup (.tar.gz) says to save a preset in JamesDSP instead. The
  speakers keep their own EQ.
- **The stick lights blink red when the battery is low** (#154): 3 blinks, then 30 seconds dark, until you plug in. It
  is on for everyone at 15 %, also if you update. Turn it off or pick 10, 15, 20 or 25 % in Stick lights, under Alerts.
- **Your own colours for every button**: More › Appearance › Button colours › Your own › Other buttons gives one colour
  each to the shoulders, the sticks, the D-pad and the middle buttons, the same on every controller. One Reset clears
  all eight colours.
- **Rumble on the controller** (#152): a game's rumble also rumbles the controller playing as the Thor's (docked, or
  with "Plays as the Thor's controller" on), at one medium strength. The Thor rumbles too.
- **Guide in Game controls** (#127): a button can hold the game's Guide button: Button › Guide (Xbox / PS), on any
  button but A, B and the D-pad. A game that ignores it gets Home.
- **Wi-Fi scanner guard** (Sleep & standby, on): near some Wi-Fi 7 routers, Android's Wi-Fi scanner on the Thor can get
  stuck and keep the Thor hot, even asleep. Wayfinder now spots it, moves it to a small core so the Thor stays cool, and
  offers a restart, which fixes it.
- **Screen log** (#159): More › Help & status › Screen log lists what the screens did lately: sleep and wake, each
  screen going off and on, Wayfinder's black screen and why, and AYN's own bottom screen off. Copy report copies it with
  the Thor's model and the settings that matter, ready to paste into a bug report. It stays on the Thor, is not in
  backups, and never records what is on the screens. It can name an app whose rule turned the bottom screen off.

**Changes**
- Sleep & standby's Wi-Fi option now also turns Wi-Fi off while asleep in airplane mode, when you turned Wi-Fi back on
  there. It comes back on when the Thor wakes.
- **A controller's own face buttons on a TV**: docked, a controller set to Nintendo, Xbox or PlayStation on its page
  keeps that choice in Wayfinder, Android and games, so a DualSense set to PlayStation confirms with ✕. Automatic and
  Like the Thor still follow the Thor. Undocked, while it plays as the Thor's controller, the choice is greyed and the
  Thor's face buttons apply.
- **Wayfinder Keyboard with a TV** (#144, #153): a text box on the TV gets its keys on the TV, also when the bottom
  screen stays lit beside it. With the TV showing the top screen, the keys open on the top screen so the TV shows them.
  If a TV can't show the keys, they open on the Thor's lit screen with a short note, and unplugging the TV with the
  keys up closes them, so the controller never types into keys nobody sees. Tried with a simulated TV only.
- **Translations** (#128): the "?" help texts, lists and Search can now be translated, and the names of buttons and keys
  (Options, Square, LB, Esc) stay as printed in every language. More › Language still lists English only.
- Always top or Always bottom picked while Wayfinder has the controller now says "Applies when you leave Wayfinder"
  (it only buzzed).
- After "Bottom screen only" or Top screen off moved the controller to the bottom screen, "Both screens on" (or a tap
  on the top screen) moves it back to the top, unless you sent it somewhere yourself since.
- Game controls on the top screen: the D-pad page's title no longer goes out of view beside the drawing; it is in the
  hint line there.
- Glass Dark: Game controls' line under the game's name is easier to read.
- The words on a chosen option are now dark where white was hard to read: Wayfinder blue in Dark and Black, Plain Light,
  and Your own colours with a mid-bright accent (a green, an orange, a mid blue). Glass Light and the other colour sets
  are unchanged.
- Open-source licenses now lists the word lists for swipe typing (FrequencyWords, CC BY-SA 4.0), the words they flag
  as offensive (LDNOOBW, CC BY 4.0) and the Android NDK's start-up code (BSD 2-Clause), with the licences in full. The
  keyboards' word files keep their own licences, and you may copy, change and share them under those.
- Game controls (Home + X): the button under the drawing now says where it goes, on both screens. "Lights and more"
  goes down to the stick lights, "More settings" where there are none.
- Stick lights › Follow the screens' brightness is on for a new install. An update keeps your choice.

**Fixes**
- AYN's own bottom screen off could leave the bottom screen black until the next AYN press (#159). While Wayfinder has
  the AYN button, it now turns the bottom screen back on as soon as AYN's bottom screen off comes on, within a second or
  two, unless you chose it in AYN's drawer just before. Docked to a TV, Wayfinder leaves it as it is, and an AYN press no
  longer turns it back on: it comes back on a few seconds after you unplug the TV.
- The Thor's Back now reaches apps as the controller's Back, the same as without Wayfinder. Where Game controls
  weren't running it was the on-screen Back, so a streaming app's "Back as Guide" opened the app's menu instead. Now
  "Back as Guide" works, and with it off, Back goes to the PC as the controller's Back.
- Some controllers on a USB receiver (8BitDo on its 2.4 GHz dongle) could start with both sticks stuck to one side until
  "Re-centre its sticks" or the next reconnect (#155). Wayfinder no longer takes a stick's centre from a first reading
  that can't be a stick at rest, and a stick that rests still away from its centre for about 1.5 seconds after it
  connects now takes that place as its centre by itself.
- The quick panel's Media card could show nothing while music played on Android 14 and later, though its buttons
  worked (#153). It now reads those versions too. A player Android still lists as busy with nothing playing shows the
  play button, not pause.
- After the controller moved between screens, RetroArch's menu could stop answering the Thor's D-pad. The Thor now stays
  RetroArch's player 1.
- In Game controls, moving to the other screen while a button's settings were open could leave Y and the D-pad doing
  nothing: the open panel now gets the controller back.
- In Game controls, Home pressed to cancel "Press the new button" could go to the home screen when the wait had just
  ended, or when another page closed under it.
- Started while the Thor slept (after an update, for one), Wayfinder could stop answering, again and again, until the
  screen came on.
- The stick lights could flash at full brightness for a moment when the Thor woke, then drop to your level.
  Wayfinder now keeps AYN's own light settings matching its lights, and puts them back when you pick AYN's own.
- An app Wayfinder opens on the bottom screen from the quick panel (AYN's fan curve, a settings page, ClusterTune) is no
  longer hidden under the Hub's "Your combos" sheet.
- A controller whose Home sits on a button known only by its number no longer shows that number ("button 11") in
  Keyboard & mouse's header: it says the controller's own Home name, or Home. If you moved Home to such a button
  yourself, it still says that button.

**Names that changed**
- Combos: "Mouse mode (AYN)" → "AYN's mouse mode". The quick panel's "Mouse mode" tile is Wayfinder's Mouse mode now.

**Known limits**
- Wayfinder Keyboard on a TV, and One screen and TV, are still lightly tested: tried with a simulated TV and a Thor
  acting as a one screen handheld, not yet on a real TV, an Odin 3 or a Retroid.
- The Media card's fix for Android 14 and later was checked against Android's printed output, not on such a device.
- Mouse mode clicks as a mouse: a game that only takes touches ignores its clicks. Android draws the pointer on the top
  screen only.
- Swipe to type: German nouns come in lower case (the word lists have no capitals).
- Japanese: the word suggestions use only part of Mozc's scoring, so a rare word or a verb fragment can come first
  (自処 before 辞書). A fix is planned for 1.5.1.
- ClusterTune tile: after you allow Wayfinder the first time, press the tile again to see the profiles.
- More › Language lists English only: no translation ships yet.
- Other apps' Quick Settings tiles can't go in the quick panel: Android doesn't let another app press them.
- Uninstalled while it runs the stick lights, Wayfinder leaves its last look in AYN's light settings. Pick AYN's
  own in Stick lights first, or set them again in the Thor's settings.
- With Hide both bars on, the gesture bar stays hidden after an uninstall. Turn the switch off first, or, after an
  uninstall: `adb shell cmd overlay disable com.android.shell:wf_handle_light`, then the same with `wf_handle_dark`,
  then restart the Thor.

## 1.5-beta3, November 2026 (pre-release)

A third test version of 1.5: everything below is new since 1.5-beta2. 1.4.1 stays the current release, and the
Download link and Wayfinder's update notice still point to it. Going back to 1.4.1 or an earlier beta needs an
uninstall, and Wayfinder's settings go with it. Make a backup first (More › Help & status › Back up now): after a
reinstall, it brings back your game controls, but not your combos and settings.

**Before you install**
- **Many settings moved** to make the pages shorter. Nothing you set was reset: every setting keeps its value. The
  list is under "Where things moved" below, and Search finds every setting at its new place.
- **Wayfinder Keyboard's keys are flat (Plain) after the update**, unless you picked a look before. Keyboard › How the
  keys look brings Glass back, or picks Black keys.
- **Keep the navigation bar hidden** can now hide the gesture bar too (see New). If you pick Hide both bars, turn the switch
  off again before you uninstall Wayfinder.

**New**
- **A Japanese keyboard** (#148): Keyboard › Add a language › 日本語 (ローマ字). Type in romaji, it shows as kana, and a
  row above the keys offers kanji, single kanji, katakana and the letters (L1 / R1 or Y to choose, Start or A to put it
  in, or a tap). The dictionary comes from Mozc and is inside the app: nothing goes online.
- **Chinese pinyin** (#124, #128): Keyboard › Add a language › 中文 (拼音). Pinyin without tones, the first letters are
  enough ("zg" for 中国), words and characters in a row above the keys. The data is inside the app too.
- **The "?" help sheets**: a card, a row or a section with more to say shows a short line and a "?". Touch the "?", or
  press Y (△ on a PlayStation controller) on it, to read the whole text, written from the code and in the names of the
  controller you hold. Search also finds words inside these texts ("in its help"). Wayfinder's pages and Game
  controls: Test it and the quick panel keep their Y.
- **A new look** (More › Appearance): Style, Glass as before or Plain (solid cards, no blur, easier to read, and it uses
  less power), with a High contrast switch under Plain. Colour set: Blue as before, Violet, Ember, Forest or Ocean.
  Glass backdrop, See-through glass and Light refraction are now in the Style card.
- **Keyboard looks** (Keyboard › How the keys look), for Wayfinder Keyboard and Keyboard & mouse: Glass, Plain or Black
  keys, Key colours (Wayfinder's blue, the colour sets or your own) and See-through keys, up to 60 %, so the game shows
  through while the letters stay readable.
- **Magnetic charging cable** (#149, Battery › Sleep & standby, off by default): when a magnetic cable makes the Thor
  think its lid closed, Wayfinder ignores the lid until you unplug. While the lid reads closed, the power button may not
  wake the Thor: unplug the cable or wake it another way.
- **The gesture bar** (Screens › More options › Keep the navigation bar hidden): turning the switch on now asks first,
  "Hide both bars" also hides the small white gesture bar, "Only the navigation bar" works as before. The screens may
  flicker once, and swiping up still works. Already on after the update? Turn it off and on to be asked.
- **Screen recording with sound** (#119, #88): Screens › Screenshots › Sound, Off as before or Game sound. Game sound
  records the top screen with the game's sound, after Android asks you each time. Apps that refuse to be recorded stay
  silent.
- **Controller pages with pictures**: each controller is drawn as it looks, with its player number and battery. Face
  buttons, which screen has the controller, what the PS button does and the Home, Back and AYN buttons are shown as
  pictures, and "What games see" shows who is player 1, 2, 3.
- **Game controls, rebuilt** (Home + X): on the top screen a part's settings open in a panel beside the drawing, which
  stays in view. A button "becomes" a Button, Key, Mouse, Touch, Action or Macro, and fires as One press, Rapid, Stays
  on, Hold: 2nd or Twice: 2nd. Sticks, triggers, the D-pad and the gyro have pictures, Changes lists every change with
  Reset all first, and each change is written beside its button.
- **New in Game controls**: a stick that presses buttons (#133), Flick for games aimed with the mouse (#117), a button
  that touches a spot on the screen, picked with a tap or with the stick (#116), a gyro Still zone (#117), and a D-pad
  that also moves the left stick (#132).
- **The quick panel**: a Frame rate card (average, lowest, the last minute's graph; add it in Arrange), Details shows
  what you choose (Usage, Time left, Storage and Frame rate are new) in three sizes, and its sheet can keep the last 10
  minutes as graphs. Arrange the panel's cards by drag and drop, in the panel or on Quick panel › Panel cards (#72). The
  Brightness and Volume cards remember if they were open (#136).
- **Combos**: Change the order (#123) puts your combos in the order you want, for the Combos page, the list while you
  hold Home and Your combos. The list while holding can be a table or cards, and see-through. AYN combos with sticks
  (#114, #76, off by default): AYN + a stick, a trigger or the D-pad can be a combo while Game controls run.
- **Music combos** (#135): Play / pause, Next track and Previous track, for a combo, the AYN button or a game button.
- **Keyboard & mouse**: Which pads show (#65) hides the pads and trackpad modes you never use.
- **Show the frame rate › Anywhere** (#118): put the counter anywhere on the screen.
- **More › Language** (#128): Wayfinder can now be translated. English only for now.
- **Pop-ups that confirm what you did** (#140, More › Hints & pop-ups): Off hides every confirmation, wherever it comes
  from. Pop-ups that say something went wrong or ask you something still show.
- **Both screens dark** (#146): a new action you can put on a combo. Both screens go black while the game keeps running
  and the Thor stays awake, for a long grind without burn-in. A double tap or the same combo brings them back. Your last
  choice wins, one screen is never left dark, and a swap or a send onto a dark screen wakes it first.
- **Double tap a black bottom screen to turn it back on.** It works whatever made it black (Wayfinder's own black
  screen, AYN's bottom screen off, another app) and whatever "Wake with a double tap" is set to.
- **One screen and TV** (#153): docked to a TV with the bottom screen dark, or on a handheld with one screen, Wayfinder
  uses only the screen you see. It opens there, without Your combos; the two-screen features say why they can't act,
  the bottom screen's settings are dimmed, and their quick panel shortcuts are dimmed and say why; Home on the top or
  both screens goes home on the screen you use; a game on the TV gets its performance settings and Do not disturb. A
  text box on the TV should get Wayfinder Keyboard on the TV, but that is untested so far. Unplug the TV and everything
  is as you set it. New and lightly tested: tried with a simulated TV and a Thor acting as a one screen handheld, not
  yet on a real TV, an Odin 3 or a Retroid.
- **With a TV plugged in** (Screens › More options): choose which screens turn off when docked: both (the default, as
  before), only the bottom one, or only the top one, so the bottom screen stays on beside the TV for two-screen games.
  With the top one, Wayfinder turns AYN's own setting off while docked and back on when you unplug. With a TV beside
  two lit screens, Top screen off and Both screens dark leave the top screen on, and turn it back on if it was off.
- **A plugged-in second screen**: on a handheld with one screen, a small add-on screen such as the Retroid Dual Screen
  add-on is the second screen again when it gives its size. Screens › More options › With a TV plugged in lets you say
  it is a TV or monitor, or a second screen, instead.
- **Help in Game controls**: Y explains the control, row or panel you are on, everywhere in Game controls and over a game
  too. A panel's header has a "?" for touch, and B goes back to Game controls.
- **Keep a player's place** (Controller › Settings for every controller): choose how long a controller that goes off
  keeps its player place: 30 minutes (as before, the default), until the game closes (12 hours at most), or not at all.
- **Automatic backups** (More › Help & status, under Back up and restore): Off (the default), Every day or Every week,
  into a folder you pick; the last 5 are kept, and the card says when the last one was made or why it failed. A full
  restore keeps this Thor's backup folder and what you picked for the gesture bar.

**Changes**
- **Shorter pages**: less used settings are behind one "More options" row per page, and a few cards became one (Where
  Wayfinder opens, Off when unused). See "Where things moved".
- **Keyboard & mouse types through a keyboard of its own**, "Wayfinder Keys", so RetroArch's keyboard hotkeys on the
  Emulator pad (Menu F1, Pause…) keep working. Held keys now repeat like a real keyboard's, and a Shift, Ctrl or Alt
  you hold or latch also applies to touches while it is down.
- **Which screen has the controller**: Always top or Always bottom picked in Wayfinder starts when you leave Wayfinder,
  so the page you are on keeps the controller until then.
- On the Glass look, a page's main buttons have white words and a ring in the accent colour, so they read over a bright
  wallpaper. Buttons that delete something, like Reset the panel, have white words and a red ring. Plain keeps its
  coloured words.
- Wayfinder's window opened by a link, the quick panel, a combo or Keyboard & mouse opens on the screen set in Where
  Wayfinder opens, or on the screen a link names, and keeps its page when the Dark theme changes.
- Search ranks the best match first ("dark" finds Theme, "popup" finds Pop-ups that confirm what you did), and a result
  found in a help text opens its page on that setting.
- The quick panel's Refresh rate and Frame rate tiles say what each press does. With Pulse installed, the Fan and
  Refresh rate tiles leave them to Pulse, as Performance did.
- Changing a combo's buttons keeps its place in the list, a music combo with nothing playing says "Nothing playing",
  and a combo that can't fire now says why on its row.
- No more long dashes in the app's texts: a value not read yet shows "…", ranges read "5 to 100 %".
- "Press again to …" buttons wait 5 seconds for the second press (it was 3).
- In "Pick its action" and the AYN button's pickers, L1 and R1 jump to the previous or next group of actions.
- The frame-rate counter steps aside while the list of your combos shows, so it never covers its title.
- In Game controls, L1 and R1 switch controllers from the header too, Changes opens on your first change, and Right from
  Performance (Game settings, top screen) reaches the Shift button.
- **Reset in Game controls is held**: hold X, or the Reset button, for 3 seconds. A ring fills and the Thor buzzes when
  it is done; let go sooner and nothing is reset. Y no longer resets.
- In Game controls, the face buttons switch on the header's Face buttons only, and L1 / R1 change The whole D-pad.
- Game controls' words are clearer, and Performance is in Game settings. A controller's Which controls › replaces its
  row of buttons. Motion aim says Speed, Invert and Turning it aims, and tags say "Key F2" instead of symbols.
- Keyboard & mouse: the tab names show for a few seconds when it opens and after L1 / R1, and on the tab the controller
  is on.
- Quick panel: press A on a slider to change it with left and right, then A or B. Moving over a slider no longer changes
  it.
- Docked, Wayfinder turns a screen off only when AYN's setting to turn the screens off is on (with both screens chosen).
  With it off, both screens stay on and Wayfinder keeps its two screens beside the TV.
- Your combos says which screen has the controller, as the Hub's strip does: "Controller: Top screen · stays where you
  send it".

**Fixes**
- A game's bottom screen set to Off from Game controls on the bottom screen covered the open page. The screen now turns
  off when you close Game controls.
- A game set to Keep on now wakes the bottom screen again when you come back to it from Wayfinder.
- After a help link to a setting on the same page, B goes back to where you were instead of leaving the page.
- In Game controls, a long title beside Close and Reset was cut with "…": it now has its own line, with Close and Reset under it.
- Removing a game's last change in Game controls no longer leaves it counted as set up.
- After you change where the controller goes in Wayfinder, with a button or a touch, the keyboard opens again in Search:
  the controller comes back to Wayfinder's window.
- Wayfinder Keyboard's preview shows "…" where the start of a long text is cut.
- Games on the bottom screen shows two columns.
- When the buttons you press for a combo are already used, the focus starts on Try again, so one press no longer moves the
  other combo.
- The focus no longer disappears after you delete the last app pair, or turn off AYN's "press Home twice" from its warning.
- The Back button's B badge uses your Button colours, like the other badges.
- A chosen option's check mark no longer covers the end of a long name.
- Keyboard & mouse with the controller: L1 and R1 come back to the key you left on each pad, the Guide's Retry gets the
  focus when its page can't load, and its messages no longer cover the header.
- A recording started with a combo now says the same combo stops it.
- With Wayfinder turned off, the bottom screen no longer shows Your combos.
- Help's "Turn it back on" no longer moves the controller to the bottom screen when the top one has it.
- **A home screen app's own settings were ignored** (#150): with no app open, the settings of Cocoon, iiSU or another
  launcher now count (bottom screen Keep on or Off, performance, fan, refresh rate, stick lights, combos, frame rate).
- The Performance tile left a Smart fan on Quiet after Standard, Medium, High and back: each level gets its fan back.
- "Stays where you send it" said "locked" after a send: it now says "Controller on the top screen", or that it is
  already there.
- A pop-up over Wayfinder's window covered the Ko-fi button: it sits at the bottom now.
- On the bottom screen the Hub's Search button was cut: it reads "Search" there, with the Ko-fi cup beside it.
- Search: "close this app" finds Close this app. Back from a result, the first key you type replaces the old search.
- After a touch on a choice, the controller's ring moves to the option you touched, so a card no longer shows two
  highlights.
- Keyboard & mouse on the bottom screen: "B back to the game" and "Sending to" share the line under the tabs, so they no
  longer cover the tabs' names, and a long app name shows whole on every tab.
- With "The panel takes the controller" off, the quick panel no longer shows a ring.
- Games: every game set up comes before the ones that are not, A to Z.
- "Open it now" on a game's page gives Guide & notes the controller. The Guide that opens by itself beside a game, with
  no lock, gives the buttons back to the game.
- "Your combos" no longer covers an app or Guide & notes that Wayfinder opens on the bottom screen, or the app you
  send the controller to with a combo.
- A second screenshot pressed while the first was still saving was lost with no word: it now says "Too soon after the
  last screenshot: try again".
- Sleep & standby's JamesDSP item works with Rootless JamesDSP too.
- "Everything" (More › Features) no longer turns Your combos back on when you had turned it off.
- Help & status › Input layer: while it works, A opens Controller › Where Game controls work (it did nothing).
- "Turn Wayfinder back on": the controller lands on the first card once it is back on.
- Details' battery and the Battery page say "45 min left" under an hour, and the volume pop-up reads in %.
- Docked to a TV, the "bottom screen" choices (Where Wayfinder opens, swaps, screenshots, the frame-rate counter) could
  pick the TV: they now always use the Thor's own bottom screen.
- A black bottom screen could look stuck: Wayfinder's black screen no longer covers the lock screen when the Thor wakes,
  never stays up after Wayfinder stops or restarts, and still wakes when Wayfinder is busy. Help's "Turn it back on" says
  when the screen still reads dark, and what to try then.
- Home + right stick could leave the controller on the other screen: when the stick sprang back after a hard flick, or
  when you sent it while a swap was still moving the apps. It now stays where you sent it.
- The Hub's "On the screens" could name the screens the wrong way round after the Hub moved to the other screen.
- Keyboard & mouse: changing tabs no longer leaves the light on the Emulator pad's Save or Load state key, where one
  stray A wrote over the game's state.
- Changing a combo's buttons: if the presses stop reaching the card, it says "Stopped listening. Try again." instead of
  still saying it listens while the combo runs its action.

**Where things moved** (old place → new place; every setting keeps its value)
- More › Appearance › More options › Hub screen, and More › Hints & pop-ups › Combos on the other screen → Screens ›
  More options › Where Wayfinder opens ("Top, combos below" is the old Combos on the other screen)
- Screens › Turn it off when unused (switch and timer) → Screens › Off when unused (Never, 15 s, 30 s, 1 min, 2 min)
- Screens › Screens back after a restart → Screens › More options › Screens back after a restart
- Screens › More options › Animate apps moving between screens → More › Appearance › Animate apps moving between screens
- Controller › Open on the other screen → inside Controller › Where Game controls work
- Controller › The Thor › Names as printed, Its name in games, Home needs two presses → Controller › The Thor › More
  options
- Controller › The Thor › Combos, and a controller's Combos → Controller › Combos (the rows are gone)
- Controller › The Thor › Games → the Games tile on Wayfinder's home
- Controller › your controller › When it's read wrong › Re-centre its sticks → Sticks and deadzone, right under Test it
- Controller › Settings for every controller › New controllers play as Thor's, Combine Joy-Cons → its More options
- Games › a game › When it changes screen, Back button → Games › a game › More options
- Battery › Sleep & standby › the four "Only…" conditions and What it did → Battery › Sleep & standby › More options
- Quick panel › the AYN button's tap, hold and double tap → Controller › Combos (Quick panel has one row that opens them)
- Quick panel › More options › The panel takes the controller → Quick panel › The panel takes the controller
- The panel's Arrange › Cards → drag and drop in the panel's Arrange, also on Quick panel › Panel cards
- More › Features › Quick panel (switch) → a row that opens Quick panel's AYN button switch
- Keyboard › Keyboard & mouse for games → a fold of the same name (press it to open)
- Keyboard › More options › the controller's keys → on the keyboard itself (its Buttons key, or click the left stick)
- More › Help & status › Screens right now → the status strip on Wayfinder's home
- More › Help & status › About › Combos → Controller › Combos
- More › Help & status › If something's wrong › the questions → behind one row, Questions and fixes
- More › Help & status › Clear the Guide's site data, Remove the offline copies → More › Help & status › Guide & notes
  data
- More › Appearance › More options › Glass backdrop, See-through glass, Light refraction → More › Appearance › Style
- Game controls: Reset all is first in Changes; Game settings is in three groups (this game, all of the app, these
  controls); a controller's SL, SR or Home given to the game has its own panel on the drawing; a stick's inverts, swap
  and deadzone are in its Stick feel; the gyro's finer settings are in More gyro feel.
- Game controls › the header's Performance › → Game settings › Performance

**Names that changed**
- Screens › "Turn it off when unused" → "Off when unused"; Stick lights › "Same colour on both sticks" → "Rings in step";
  Combos › "Your combos" (the section) → "Home and Back combos"; Hints & pop-ups › "Pop-ups after a combo" → "Pop-ups that
  confirm what you did".
- Game controls: How it fires "Normal, Turbo, Toggle, Long press, Double press" → "One press, Rapid, Stays on, Hold: 2nd,
  Twice: 2nd"; a button's tabs → "Button, Key, Mouse, Touch, Action, Macro"; "Listen for a button" → "Press the new
  button"; the D-pad's "Put all four back" → "Reset all four"; a stick's "4 keys" → "4 directions"; "More feel" →
  "More gyro feel"; motion aim's "Sensitivity" → "Speed"; "When it moves to the other screen" → "Controller when the
  app moves".
- Games: a game's "When it changes screen" → "When the app moves".

**Known limits**
- One screen and TV is new and lightly tested: tried with a simulated TV and a Thor acting as a one screen handheld, not
  yet on a real TV, an Odin 3 or a Retroid. Wayfinder Keyboard on a TV is untested so far.
- More › Language lists English only: no translation ships yet.
- Other apps' Quick Settings tiles can't go in the quick panel: Android doesn't let another app press them.
- With Hide both bars on, the gesture bar stays hidden after an uninstall. Turn the switch off first, or, after an
  uninstall: `adb shell cmd overlay disable com.android.shell:wf_handle_light`, then the same with `wf_handle_dark`,
  then restart the Thor.

## 1.5-beta2, November 2026 (pre-release)

A second test version of 1.5: everything below is new since 1.5-beta1. 1.4.1 stays the current release, and the
Download link and Wayfinder's update notice still point to it. Going back to 1.4.1 or 1.5-beta1 needs an uninstall, and
Wayfinder's settings go with it: make a backup first (More › Help & status › Back up now).

**New**
- **Keyboard & mouse with the controller**: turn on "Use the controller here" at the bottom of Keyboard & mouse, or send
  the controller toward its screen. The D-pad or the left stick picks a key, A presses it, X, Y, Start and Select are
  Backspace, Space, Enter and Esc, L1 and R1 change pads, and B or the same switch gives the controller back. The game
  keeps its screen and its controller the whole time. It needs Game controls on in that game.
- **A stick that works as the other one** (#96): in Game controls, open the right stick and pick Left stick under What
  the stick does. Both sticks then move the game's left stick and the one pushed further wins. The left stick has the
  same choice the other way. Off unless you pick it.
- **Guide button (Xbox / PS)**: a new action for a combo, a press of the Xbox or PS button for the game (Moonlight,
  Steam Link). A game that ignores it gets Home.
- **PS tap for the game**: a connected controller with a Home button of its own has a new choice on its page, "Game +
  combos". A tap goes to the game as its PS or Guide press, and holding it still shows your combos.
- **The AYN button's double tap** (#51): a third choice under its tap and hold, none by default. Once one is set, a
  single tap waits 0.3 s to see if a second one comes.
- **Button colours** (#134): Appearance › Button colours: Coloured (as before), One colour, or your own colours for A,
  B, X and Y.
- **Quick panel on the TV** (#139): docked, the quick panel opens on the screen the TV shows, from the AYN button or a combo set to Quick panel.
- Wayfinder Keyboard: hold L2 for capitals while the controller types (a tap is Shift, as before); "Number row above the
  letters" (Keyboard page, off by default); by touch, hold a key and let go to type its number or its first option.
- Help & status: "Clear the Guide's site data" removes what guide sites saved (sign-ins, cookie choices, site checks),
  and "Remove the offline copies" removes the offline copies of pinned pages. Your pinned pages and notes stay.
- Hints & pop-ups: a Show it button under "Recent apps" and "Combo list while holding" shows the hint where it will
  appear, for a few seconds.

**Changes**
- **One controller for games** (#102): while Game controls run, AYN's own controller is set aside, so apps that list
  every controller (GameNative) only see Wayfinder's copy and can't give AYN's a player slot. It comes back when Game
  controls stop.
- **The Thor's own controller setting is kept** (#145): a "Top" picked in the Thor's settings no longer goes back to
  Auto. Wayfinder only turns off a lock it turned on itself, or when you pick a screen in Wayfinder, and the Controller
  page says when the Thor's setting holds the controller.
- **Home, Back and AYN buttons** (#137): on a controller's page this row now asks for Home too, and the three can trade
  buttons (Back on the Xbox button puts Home on Share) instead of refusing. The pages name each button by what it is.
- **No dead space between keys**: a touch between two keys of Wayfinder Keyboard or Keyboard & mouse now types the
  nearer key, like other keyboards.
- **Where Game controls work: Nowhere**, with an app set to "Game controls in this app: On": that app keeps them, they
  stop as soon as you leave it, and the card no longer says Off while that app runs them.
- One B back from the quick panel's pages over a game (Stick lights, Wayfinder, an Open… page tile); its Back reads
  "Back to game". The same for a page an "Open Wayfinder" combo opens.
- Test it: PS, the touchpad click and Mute (on the Thor: Home, Back and AYN) only light up on the page, so every button
  can be tested. Hold B or Back for a second to leave.
- Backups now hold your controllers' settings and their own game controls. A backup made with 1.5-beta1 or earlier
  doesn't have them, so make a new one after updating. A backup from another Thor brings back your controllers' game
  controls; their settings only come back on the Thor that made it.
- Guide & notes: the first search is the game's name and "guide" (it added "map", #108). Notes start each sentence
  with a capital.
- The Battery strip shows the 80 % limit, full or resting while plugged in, and the Battery page says "on the charger"
  once.
- Mouse mode (AYN): its line says to turn it off with Home + Back (AYN takes the face buttons while it is on).
- Help & status › Troubleshooting: "RetroArch ignores the Thor's D-pad" (close RetroArch and open it again).
- Build: the Gradle download is checked against its official checksum, and build plugins come only from Google's and
  Maven Central's repositories.

**Fixes**
- **Wayfinder Keyboard crashing or freezing while typing in other apps** (#129): it now types and reads every app's box
  off the main thread.
- **Keys typing into the launcher instead of the game** (#142): with a game over a launcher, Keyboard & mouse and Guide
  & notes now go over the launcher and send to the game.
- **"Always bottom" touching the bottom screen** (#147): the tap that hands the controller back now waits while a finger
  is on the bottom screen, so it no longer cuts that touch short.
- **Home and the controls stopping until Wayfinder was restarted** (#145): the part of Wayfinder that reads the
  controller now starts again by itself if it stops.
- **Keyboard on a TV** (#144): docked, the keys open on the screen you are typing on.
- The first press after Game controls start is no longer lost now and then.
- Home + Back no longer sends an extra Back, and Home no longer stays held after AYN re-makes its controller.
- Wayfinder Keyboard: leaving a box closes the keys even with "Keep a thin bar" off, Start's done / go / search closes
  them when they are on the other screen, a new box opens on the letters page, and in Guide & notes one B then A opens
  the keys again.
- Recent apps: the controller works from the first press, B goes back to where you were, and opening it while an app
  moves waits for the move. Its hint names every button.
- With the controller locked to the top screen, the lock comes back after the quick panel closes over Wayfinder, and a
  send while Wayfinder is open is no longer undone.
- Keyboard: "Move up" from a box on the bottom screen keeps the keys on the top screen.
- A controller that isn't connected says "Controller gone" once, and its Test page doesn't test the Thor instead.
- Combos: a turbo button as the second button of a hold or double tap combo works. Game controls: a Shift button with a
  job of its own does it on a tap, and its page offers only the presses that can work.
- Speaker fix: the stereo widening could stay off until a restart after another audio tool was uninstalled.
- Giving a controller back puts its input node back in one step, with the same permissions as the Thor's own.
- Turning "Wayfinder handles controllers" off now removes the buttons layout files Wayfinder wrote for your controllers.
- An "Open Wayfinder" combo pressed with the game on the other screen no longer turns the controller lock on.
- Stick lights' brightness starts at 1 %, and a few setting lines that didn't match what the setting does were fixed.

## 1.5-beta1 — October 2026 (pre-release)

A test version of 1.5: everything below is new since 1.4.1. 1.4.1 stays the current release — the Download link and
Wayfinder's update notice still point to it.

**Before you install**
- **Don't go back to an older version after installing this one** unless you have to: Android installs 1.4.1 (or an
  older beta) only after an uninstall, and Wayfinder's settings go with it. Save a backup in 1.4.1 first (More › Help &
  status › Back up now): restored after a reinstall, it brings back your game controls — combos and other settings are
  set up again.
- **Wayfinder's update notice only tells you about full releases.** Testing the beta? Watch the
  [Releases](https://github.com/Thor-Wayfinder/thor-wayfinder/releases) page for the next one.
- **Map your Bluetooth / USB controllers again in your emulators, once** (Eden, Dolphin…): games now see each one as
  Wayfinder's controller ("… (Wayfinder)"). After that, a controller turned off for less than 30 minutes, or
  reconnected over Bluetooth or USB, keeps its place.
- Update with no game running: an update while a game runs can number the controllers differently until that game's
  next start.

**New: Bluetooth and USB controllers** (on by default — Controller › Settings for every controller › "Wayfinder handles
controllers")
- **Wayfinder reads each controller itself** — PlayStation (DualSense, DualShock 4), Xbox (over Bluetooth), Switch Pro,
  Joy-Cons and other gamepads — so games get every button and stick, and AYN's incomplete copy is taken away. Rumble
  too, and aim with motion on Nintendo controllers.
- **Every controller gets the Thor's buttons**: its Home is the Thor's Home (your combos), and it has a Back and an AYN
  button — a PlayStation controller's touchpad click and Mute, an Xbox Series pad's Share, a Switch Pro's or a Joy-Con
  pair's Capture; a controller without spare buttons uses Home + Select and Home + Start. "Back and AYN buttons" on its
  page changes them.
- **Controller is a list**: the Thor first, then each controller with its own page — face buttons, Test it (its own
  deadzone), its buttons in games, Home and combos, and a setup wizard for a button read wrong.
- **Face buttons**: PlayStation and Xbox controllers confirm with their bottom button (✕ / A), Nintendo ones with A on
  the right — in games too. "Like the Thor" on its page keeps the Thor's layout.
- **Player order** for every game, for an app or for one game. A change waits for the game's next start ("Apply now"
  does it at once — the game may lose its controllers).
- **"Plays as the Thor's controller"** (its page, off by default): it drives the Thor's controller, so games set up for
  the Thor (Eden's player 1) need no change, and the Thor's own buttons keep working alongside. **"New controllers play
  as Thor's"** (Settings for every controller, off by default) does it for every controller you connect for the first
  time.
- **PlayStation touchpad moves the pointer** (on by default, on its page): a light tap clicks, two fingers scroll;
  pressing the touchpad stays its Back.
- **On a TV or monitor** (on by default): docked, the controller you connect plays as the Thor's, as player 1.
- **Joy-Cons**: hold L on the left one and R on the right one for a second to make them one controller ("Combine
  Joy-Cons"); a single one can be held sideways (hold SL + SR).
- Holding a controller's Home + Back for 5 seconds turns its Wayfinder controls off (its plain buttons); its page turns
  them back on. Xbox LT / RT press L2 / R2, so Home + LT / RT and trigger changes work on them.

**Game controls for every controller**
- **Home + X on any controller** (PS + △ on a PlayStation one) opens Game controls on that controller's tab, with its
  own drawing and button names. The first change makes its own controls (the Thor's stay as they are); "Use the Thor's
  again" switches them off without deleting them; Remove asks twice; "Bring back" (Game settings › These controls)
  undoes it.
- A Games tile opens the game's page — Game controls first, its settings below; Home + X opens the same page. Game
  controls' "More ›" is now "Game settings ›".
- Controller › **"Open on the other screen"** (off by default): Game controls opens on the screen the game isn't on, so
  Eden and GameNative keep running. When a game paused itself under Game controls, a message says to resume it there.
- Eden: a game started from Eden's own list is recognised (its Game controls, performance and lights apply); a game an
  emulator names late (GameNative) still switches the page to it.

**Clearer, and easier with any controller**
- One focus highlight, clearly visible everywhere and in every theme; a chosen option is filled, with a check.
- Each controller's buttons are drawn and named as on it (PS, Create, touchpad click, Mute); page headers show what its
  buttons do on the focused control.
- Messages show on the controller's screen, follow the theme and never end up in a screenshot.
- Search: the D-pad reaches the field, every result opens its setting, and Back keeps your search.
- Appearance: one theme choice with Your colours, a warning when text gets hard to read, and a reset. Help & status
  shows the status first.
- **Asks before acting**: Recent apps' close all (Select, then Select again), Close background apps, Arrange's resets,
  deleting a change, a macro step, a chord or an app pair; Test it's Start / Select act only when held for a second.

**Fixed (GitHub issues)**
- Wayfinder Keyboard: ↵ and Start run the search in boxes like the Play Store's (#94). Keyboard › "Keep a thin bar" (on
  by default): turn it off to lose Android's black keyboard bar on the typing screen (#99).
- Home combos: Home and another button pressed at the same moment no longer go home, and holding a button (accelerate,
  say) then tapping Home goes home instead of making a combo (#81). New combo action "Nothing", for example on Home's
  tap (#81).
- New combo actions "Top screen off / on" (#91) and "Turn Wayfinder off", for games that refuse to run beside an
  accessibility app — one press in Wayfinder turns it back on (#83).
- Stick lights: after the lid or the power button, Off and Colour come back in about a tenth of a second, and the colour
  wheel follows the stick (#64); Spectrum can show the same colour on both sticks (#82).
- Keyboard & mouse: a "No pointer" tab in Direct (#65); Touch and Direct reach the whole top screen (#49); Pointer speed
  1 to 10 (#49, #99).
- Quick panel: the Details card shows the power drawn, the fan and the memory (#89, #87); the Screenshot shortcut asks
  which screen (#71).
- The frame-rate counter comes in three sizes and a compact style (#86). Screen recordings can be saved with your
  screenshots (#98).
- Back over a game: a game never gets one Back twice; locking or sending the controller no longer takes the game's
  focus; Recent apps opened right after a swap stays open (#102). A second swap pressed during the first is done right
  after it (#99).
- Home on both screens sends both screens home, wherever the controller is, and Home on the top screen no longer sends
  the bottom one home when the controller is down there (#97).
- A quick-panel tile, a combo that opens an app on "The controller's screen" and the Media card's Open follow the
  app's own "Opens on" (Top or Bottom), as Android's launcher does; if that app is already showing on a screen, it
  stays there (#107).
- Wayfinder Keyboard: typing in a Guide page (Guide & notes) no longer freezes Wayfinder for seconds. A pinned guide
  whose site answers with an error or a check page ("Just a moment…") keeps its offline copy (#108).
- Stick lights on a system without the Thor's own light controls: Wayfinder's light effects stay off and Stick lights
  says "No stick lights found". On LineageOS (or another system whose sticks have standard LED controls), Wayfinder
  drives the lights if your system lets Wayfinder change them — directly, without root; if it doesn't, Stick lights
  says "Can't change the stick lights". Not yet tried on such a system (#109).

**Also fixed**
- Select + Back (RetroArch's hotkey): Select stays held while Back is pressed. Turbo: holding a turbo button and tapping
  Home goes home; a combo with a turbo button fires once.
- After Recent apps and back, the game is still recognised (its performance, lights and Game controls).
- Appearance › Hub screen › Bottom no longer leaves Wayfinder hidden behind the launcher.
- The screen-record tile stops saying "Recording" once the file is saved.

## 1.4.1 — October 2026

**Fixed**
- **Wayfinder closed when you pressed ⌫ at the start of a text field** with the Wayfinder Keyboard (for example the hex
  code of your own colours). The same could close other apps' text fields: ⌫ with nothing before the cursor now does
  nothing.
- **Typing in a filled-in field started at the beginning** (a hex code typed before the old one): editing now starts at
  the end.
- **Colour saturation went back to 110 % after a restart** on some Thors: Wayfinder now puts your own value back once it
  has started.

## 1.4 — October 2026

**Simpler**
- **New: choose what Wayfinder is for** — "Just switching screens" (move and swap apps, Recents, Home on each screen;
  the AYN button stays AYN's, no game controls) or "Everything". Asked in the tour, and once on the Hub after the
  update. Change it any time in More → Features, part by part (combos, quick panel, game controls, keyboard & mouse,
  stick lights). Nothing is deleted, and updating changes none of your settings.
- **New Hub** — Screens · Controller · Games · Battery · Quick panel · Keyboard · More (sound, stick lights, appearance,
  hints & pop-ups, features, help); the Quick panel card only while the AYN button opens it. "App profiles" is now "Games".
- **Shorter pages** — each page shows its main settings; the rest are behind one "More options" row (search opens it
  for you). The keyboard shows your languages, the others behind "Add a language".
- **Combos page** — only the combos you have, in order of their first button; "+ Add a combo" lists the actions in groups. Pressing
  a combo shows it with Change and Remove.
- **Hints & pop-ups** (More) — turn off the "Your controls" sheet, the combo list you see while holding a button (or show it
  later), and the Recent apps hint.
- **One short line per setting** — the rest of the explanation is behind a small "?" (and shows while the controller is
  on the setting). Choices with many options are one row showing the current one; press it to pick another.
- **Game controls** — the bottom bar is "Change a button" and "More" (chords, presets, sharing, the Shift button, the
  input layer for this game, reset), plus your changes when there are some.
- **Back puts you where you were** — going back from a page selects the row you opened it from.

**New**
- **Swipes from the controller** — Swipe up / down / left / right on the controller's screen, for a combo or a game's
  button (YouTube Shorts, web pages, photos).
- **Battery** (a new Hub page) — what the Thor draws right now, the time left and the CPU's top speed in force, the
  charging switches (they moved here from Screens) and sleep & standby.
- **With ClusterTune or Pulse installed, Wayfinder steps aside**: no per-game performance from Wayfinder (with Pulse,
  no per-game fan and refresh rate either), and the quick panel's Performance tile shows the tuner's name and changes
  nothing — the two never fight over the CPU. The pages say so. (Lower CPU limits of Wayfinder's own were built and
  measured on a Thor: they saved too little to keep — 0 to 10 % — so ClusterTune is the app for that.)
- **Warnings for apps that do the same job** — Mjolnir (the Home button), BiFrost (the stick lights) or OdinTools
  (per-app performance and fan) active next to Wayfinder: the Hub says what can conflict and what to do, once. Help &
  status lists every such app found, handled or not.
- **Input layer: where it runs** — Everywhere, Only games I set up (new installs), or Nowhere; and per app
  Automatic / On / Off, for games that don't like the copied controller.
- **Home + X opens the game you're playing** (its own controls, a copy of the emulator's until you change something).
- **Two-button combos can be tapped twice, three times or held** — Home + B twice, Home + B held… each its own action.
- **New actions:** record the screen, close the other screen's app, AYN's own drawer (keep it on the AYN button's hold
  with the quick panel on its tap), Home on the controller's screen.
- **PlayStation button names** — ✕ ○ □ △ in every hint (Controller → More options → Button names).
- **Your own colours** — a flat look: background, cards, text and accent, on a colour wheel or as a hex code
  (More → Appearance).
- **Wake the bottom screen with a double tap** — a new option (Screens): a thumb brushing it doesn't wake it.
- **Stop charging at 80 % and direct power** — now on the new Battery page (they were only quick-panel tiles).
- **The controller goes with a game you move** — move or swap a game (hold Back) and the controller follows it to its
  new screen. Controller → "Goes with a game you move" (on for new installs), and per game: Games → the game, or
  Home + X → More ("Usual / Goes with it / Stays"). "Always top / bottom" keep the controller where they say.
- **Quick panel tiles that open an app, an app pair or a Wayfinder page** — Quick panel → Shortcuts → "Add — a tile
  that opens…". An app opens on the screen with the controller.
- **Headphones & Bluetooth EQ** (More → Sound) — wired headphones, USB audio and Bluetooth each get their own sound:
  a few presets, or shape the curve yourself (drag the points, or A then the D-pad). It follows what you plug in; the
  speaker fix still only plays on the speakers.
- **Stick lights can follow the screens' brightness** — the rings dim and brighten with the screens. A colour can also
  be typed as a hex code. "Screen colour" now reads the screen less often while the colour holds (it cost about
  0.4 W — measured), and its page says what it costs.
- **Fewer ads in the web guide** — well-known ad and tracking networks aren't loaded.
- **Gyro "While touching a screen"** — the gyro aims only while a finger rests on either screen.
- **Trackpad "Direct" mode** — Keyboard & mouse: the pad is the game's screen; touch, drag and swipe with one finger
  (the mode button goes Mouse → Touch → Direct).

**Fixed**
- RetroArch (and any game) with the input layer on: a short Back and Back with another button held (Select + Back =
  RetroArch's menu) reach the game as the controller's own Back, and hold Back still moves / swaps it.
- The on-screen keyboard typed the neighbouring key when you pressed A and moved quickly.
- Games that check the keyboard is open (Tomodachi Life in Eden) took an empty name at once and asked again for ever:
  a thin keyboard strip now stays on the game's screen while you type on the other one.
- Recent apps froze the second time it was opened from the same app.
- The quick panel's RAM reading disappeared after a second.
- The navigation bar flashed in apps: Wayfinder's "keep it hidden" check only looks at the top screen, confirms first
  and gives up if it doesn't help (and can be turned off: Screens → More options).
- "Input layer couldn't start (exit 4)" on a Thor whose controller style was never changed; Wayfinder moved to an SD card.
- AYN's stick mouse stayed on after a crash or an update (the pointer stuck on one screen).
- Home + X in an emulator that keeps several games open picked the wrong game.
- The bottom screen turned off at once when an app appeared on it (the timer counted from the last touch).
- The controller stayed on the bottom screen when it went dark — it moves to the top.
- Wayfinder could stay off after a restart: Android sometimes stops it while the Thor starts. Wayfinder now checks a
  minute later and turns itself back on.
- "Input layer couldn't start (exit 4)" on Thors where the controller doesn't restart: after two tries the layer starts
  another way, automatically (Help & status says "compatibility mode").
- RetroArch set to use Back held (hotkey enable, hold fast-forward) keeps Back as before with the input layer.
- Stick lights went back to AYN's colours after closing and opening the lid.
- With a larger font size, the combo list and the quick panel cut their text; the list now uses as many columns as fit
  (one on the bottom screen when needed).
- Screenshots no longer include the quick panel or Wayfinder's hints.
- "Controller to the top screen" sometimes did nothing while the top app showed its status bar.
- After sleeping with the quick panel open, the controller stayed on the bottom screen for a few seconds.
- A combo's own message ("Controller unlocked"…) vanished as soon as you let go of Home.
- The Recent apps controller hint sometimes didn't show.
- Two-button combos with the D-pad or a stick ignored "twice / three times / held".
- With the combo list turned off, a slow press of Home did nothing.
- Sending an app to the top screen could leave the controller on the bottom one (the home screen that opened there
  took it).
- **Everything reachable with the controller**: the "?" of a setting (it opens while the controller is on the card), the
  frame-rate card and every switch with settings under it, "+ Add a combo", "Open Game controls", "Import controls",
  the text fields (the D-pad passes over them; A types, B stops), your own Keyboard & mouse buttons, and text under a
  page's last button (Sleep & standby's log). Left and right no longer jump out of a page's settings; a row of choices
  is entered on the current one.
- "Stop charging at 80 %" said "the battery stops at 80 %" while it sat at 100 %: the limit stops charging, it doesn't
  bring a fuller battery down. The card and the Hub now say what the charger does right now ("80 % limit", "full",
  "on the charger"), and Wayfinder checks AYN applied the limit.
- "Test the controller": its title was under the status bar.
- With a large font, quick panel tiles cut their name ("Keyboard &"): it now shrinks to fit.
- A bottom screen left black by something else (another app, AYN's own bottom-off, a brightness at 0): "Bottom screen
  off / on" now brings it back instead of blanking it, and Help & status has "The bottom screen stays black (touch
  still works) → Fix now".
- The tour: the controller starts on the "What do you want Wayfinder for?" choices (A on Next skipped the question),
  and goes on to Next once the quick setup is all done (it stayed on a "Done ✓" that did nothing).

## 1.3.2 — September 2026

- **New: emoji in Wayfinder's keyboard** — a 🙂 key in the bottom row: five groups of emoji (the group key steps
  through them), ABC goes back.
- **Fixed:** the trackpad's Touch mode pointer stopped about 60 % across the game's screen.
- **Fixed:** the deck's Clipboard types the text when it can (so it works in games that ignore paste) and puts your own
  clipboard back after pasting; the clipboard list only keeps text (up to 20,000 characters), forgets clips after an
  hour, when Android clears its clipboard, or when you switch to another keyboard.
- **Changed:** holding the AYN button to read its combos now also says what keeps holding does (its hold action), and
  the list closes when that action runs.
- **Changed:** the Recent apps controller hint is one line of words along the top of the screen (it covered the
  middle card). "Symbols" keeps the shortest version.
- **Fixed:** the quick panel sometimes lost its see-through background on the bottom screen (it showed its own
  purple backdrop): Android handed it the top screen's size, so it drew itself as the top screen's side sheet.
- **Fixed:** "Input layer couldn't start (binary-not-trusted)" when Wayfinder runs in a second Android user or
  profile: its helper looked for its file in the first user's folder. If the layer still can't start, the message now
  says exactly why (file missing, owner, permissions).
- **Fixed:** Firefox (and Firefox-based browsers) crashed when you selected a word or opened a menu after being moved
  to the other screen. They now move by reopening there (your tabs come back). Per app: App profiles → "When it moves
  to the other screen: Automatic / Keep running / Reopen".
- **New: Home on the top screen / on the bottom screen / on both screens** — actions for a combo (Home tap, double,
  triple or hold…) or the AYN button, like a dual-screen launcher manager.
- **New: "Opens on"** for "Open an app" combos — the controller's screen, the top screen or the bottom screen.
- **New: a clipboard** — your last 5 copied texts: a clipboard key in Wayfinder's keyboard, and a Clipboard button in
  Keyboard & mouse (Home + Y) that pastes into the game's screen (accents and emoji included). Kept in memory only,
  never saved or sent; passwords are skipped. Needs Wayfinder Keyboard as your keyboard.

## 1.3.1 — September 2026

- **The AYN button's tap and hold are on the Combos page** (they were only under Quick panel), at the top, and a hold
  shows on the "Your controls" sheet — e.g. hold the AYN button = bottom screen off / on.
- **New: volume and brightness per screen as actions** — Louder / Quieter (both screens, keeping their difference), Top
  screen louder / quieter, Bottom screen louder / quieter, and Top / Bottom screen brighter / dimmer. Put them on a combo,
  the AYN button or a button's long press.
- **New:** stick lights go down to 1 % (they stopped at 5 %).
- **Fixed:** Home on the bottom screen did nothing when Wayfinder hadn't seen a launcher there yet — it now opens the
  launcher Android has for a second screen, or says so.
- **Fixed (controller):** after picking the AYN button's action, the controller is back on its row.
- **New:** the version number at the bottom of Help & status.
- **New: "Update available"** — once a day Wayfinder asks GitHub for the latest version number (nothing else is sent);
  a newer one shows as a small orange-dot pill next to Ready, and opens the release page. Off in Help & status.
- **New: the AYN button can start a combo** — hold it and press a button (AYN + X…), like Home and Back. Record it on the
  Combos page. Its own tap and hold still work when no combo is made.

## 1.3 — September 2026

- **Fixed:** the quick panel no longer pauses the game under it (WatermelonDS and other emulators paused, and their sound
  drifted out of sync), and closing it no longer sends a frontend (iiSU…) back to its home. It opening over a video on
  the bottom screen (YouTube…) no longer sends it into picture-in-picture either.
- **New:** over dual-screen games (melonDS, Azahar, Cemu…) the quick panel now opens on the bottom screen, over the
  game's second screen, like everywhere else (it was a side sheet on the top screen).
- **New:** "The panel takes the controller" (Quick panel settings) — off: the panel is touch-only and the game keeps the
  controller while it's open.
- **Fixed:** swapping screens never restarts a game: RetroArch launched from a frontend came back at its main menu. The
  game stays where it was, and a frontend that jumps in front of it after the swap is sent back behind.
- **Fixed:** swapping onto a screen that shows another app's second screen (NeoStation, a dual-screen game) hid the app
  under it — Wayfinder now says so instead.
- **New:** stick lights "Screen colour" can come from the top screen, the bottom screen or the controller's screen
  (a DS game's bottom screen is menus — keep the colours on the top one).
- **Fixed:** RetroArch — the controller's Back reaches RetroArch again (held too), so Back hotkeys and Back as the menu
  button work. Per app: App profiles → "Back button: Automatic / Wayfinder / The game"; Automatic gives Back to RetroArch
  when its configuration uses Back for a hotkey or the menu.
- **Fixed:** Bluetooth and USB controllers are left alone — the input layer only takes over the Thor's own controls, even
  when a pad is already connected when Wayfinder starts (the Thor's own buttons stopped working then).
- **Fixed:** less battery used in sleep — the input layer's background check (every 3 s, even asleep) now rests while
  the screens are off.
- **Fixed:** apps moved to the bottom screen played quieter: Wayfinder kept AYN's untouched bottom-screen level. Both
  screens now start at the same level, and the Volume card shows when they differ, with "Same on both".
- **Fixed:** the quick panel over a dual-screen game sometimes didn't take the controller (B went to the game).
- **New:** Help & status → System access shows the input layer's state, and why it stopped if it did; the "couldn't
  start" message says why too.
- **New: Touch mode for the trackpad** (Keyboard & mouse → Trackpad → "Mouse / Touch"): a pointer on the game's screen and
  real finger touches there — tap, hold and drag, two-finger swipe — for games that ignore a mouse. Remembered.
- **New: "Gyro on / off"** — an action (a combo, the AYN button, a button's long press in Game controls) and a quick-panel
  tile: pauses the game's gyro and turns it back on.
- **Fixed:** the CPU temperature reads the CPU clusters' sensors (it showed the hottest single-core spot, often 10 °C more).
- **Fixed:** a screenshot of both screens skips a screen that's off.
- **Fixed:** Android's navigation bar popping back up although it's hidden: Wayfinder hides it again.
- **Fixed:** the app-profile window scrolls (its last rows were off the screen).
- **Fixed (controller):** in Game controls, B right after closing a choice now leaves the page (it did nothing once);
  the D-pad on the controller drawing moves straight across (Left on Y reaches the left stick); back on the Hub's home,
  the card you opened has the focus again; "Close this app" from the quick panel closes the game it's about.
- **Fixed:** a Custom fan (AYN's curve) is kept when you change performance; Custom is now in the fan tile and per-app
  profiles, and a "Fan curve" tile opens AYN's curve editor.
- **Fixed:** with AYN's Xbox controller style, the keyboard and Recents confirm with the bottom button.
- **Fixed:** the switches under Sleep actions update straight away; the keyboard has `<` and `>`.
- **Faster:** moving the controller to the top screen answers as quickly as moving it to the bottom.
- **New: remap each D-pad direction** — up, down, left, right on their own: a key, a click, the mouse wheel, another button,
  a Wayfinder action. The D-pad's page is laid out as a D-pad: press a direction to change it.
- **New: a stick as the mouse, the scroll wheel or four keys** (arrows or W A S D), with a dead zone so a resting or drifting
  stick never moves anything. Plus a **Web browsing** preset (mouse, scroll, clicks, Back).
- **New: AYN button — tap and hold** can each do an action (e.g. hold = bottom screen off). Default unchanged.
- **New: Sleep** — an action and a quick-panel tile.
- **New: button names on screen** — Automatic (follows AYN's controller style) / As printed / Xbox, for every hint and badge.
- **New: Guide & notes** — an action and a tile: the game's guide on the other screen (over a dual-screen game's second
  screen too), or beside the game on a single-screen device.
- **New: a simpler keyboard in Keyboard & mouse** (letters, numbers and the usual keys), and a D-pad option in Wayfinder's
  keyboard (the D-pad picks keys). Hold Space and slide to move the text cursor.
- **New: Black theme** for OLED screens (pure black, no aurora or background blur).
- **New: volume boost** — +3 to +12 dB with a limiter, on every output; in Screens & power and as a tile.
- **New: invert a stick left / right.**
- **New: per app and per game** — the frame-rate counter (usual / shown / hidden) and the bottom screen off; "Keep for
  <game>" in the quick panel now remembers the bottom screen too. The Frame rate tile steps through FPS, + battery,
  + temperatures, hidden.
- **New: Mouse mode (AYN)** — an action for any combo and a tile.
- **New: stick lights "each stick its own side"** of the screen's colours.
- **New: the Recents controller hint** can be compact or off, in any corner.
- While Wayfinder's keyboard is open, the controller types: the app's Game controls pause until it closes.

## 1.2 — September 2026

- **New: a Guide tab in Keyboard & mouse (Home + Y)** — the game's guide page and your notes on the other screen,
  one combo away, in any game — even dual-screen ones (melonDS, Azahar, Cemu…). Pin a page, go back, or open the
  full Guide page to edit your notes.
- **Guides and notes per game:** inside an emulator, each game now has its own pinned page and notes (before,
  all the games of one emulator shared them), and the guide search uses the game's title.
- **Pinned guides work offline:** pinning a page saves a copy of it (refreshed whenever it loads online); with no
  connection, or if the site fails, the pinned guide opens from that copy.
- A guide page that can't load now says so (with Retry) instead of staying blank — e.g. on a Wi-Fi that needs a
  login page first.

## 1.1 — September 2026

- **New: "Close this app"** — an action for any combo or game button: closes the app on the screen that has
  the controller and goes home there, without Android's multitask view. (No combo by default — pick one.)
- **Fixed:** in dual-screen games (melonDS, Azahar, Cemu…) the AYN button's quick panel opened hidden under the
  game's bottom screen. It now opens as the top screen's side sheet over the game; the Guide no longer opens
  hidden there either.
- **Fixed:** the quick panel's top bar (CPU, GPU, RAM, Battery) overflowed with the default text size or a
  12-hour clock — "Battery" wrapped letter by letter or was cut off. Its text now shrinks to fit your text
  size and clock, so all four readouts stay (RAM steps aside only with the very largest text sizes).

## 1.0 — September 2026

A new app: **Wayfinder — For the AYN Thor** (package `app.wayfinder`). It replaces the beta "Thor Wayfinder"
(`com.thorwayfinder.app`) — **uninstall the beta first**; its settings don't carry over.

### New
- **Nothing to install besides the app**: uses the Thor's own system service — no root, Shizuku or computer; the tour
  sets up the rest. Apps move live
  between the screens (no restart, no duplicate), verified and retried; a glass slide animation.
- **The controller follows you**: send it with Home + right stick; it stays where sent (or follows touch, always
  top, always bottom). Home goes home on the screen that has the controller.
- **Combos** on Home and Back, all changeable, per app too; hold Home for a cheat sheet. Combos can open an app,
  an app pair or a Wayfinder page.
- **Input layer**: games see a clean copy of the controller (Home / Back combos never reach them), the controller stays player 1,
  emergency off (hold Home + Back 5 s).
- **Game controls** (Home + X): per app and per game — remaps, keyboard keys, mouse, turbo, toggle, long / double
  press, macros, chords, hold-to-Shift layer, gyro aiming, stick deadzone / curve / full-at, trigger range, face
  buttons, emulator presets, per-game performance / fan / refresh rate / lights. Share and import mappings safely.
- **Quick panel** (AYN button): per-screen brightness and volume, screen modes, performance, fan, refresh rate,
  live stats, 39 shortcut tiles, Now playing + Keep for this game, Details and Media widgets, arrangeable.
- **Keyboard & mouse** (Home + Y) on the other screen and **Wayfinder Keyboard** (17 languages, controller typing).
- **Recent apps** driven with the controller.
- **App profiles**: opens on, bottom-screen rule, performance, fan, refresh rate, combos, lights, Guide & notes.
- **App pairs**, restore the screens after a restart.
- **Test the controller**: drift measurement and a one-press deadzone.
- **Sleep & standby** (lid guard, sleep actions, standby stats), **speaker sound fix**, **stick lights**, **Do not
  disturb while playing**, **FPS counter** (+ battery, + temperatures), screenshots of one or both screens, screen
  recording, **backup and restore**.
- An interactive **tour** that sets everything up and teaches the combos by doing them.
- A "Recent apps can't open" warning with a one-press fix when a system reset leaves Android thinking the
  Thor's setup isn't finished.

### Security
Dedicated security review passes (AI-assisted) before release; findings fixed and re-tested on a Thor. See [SECURITY.md](SECURITY.md).

## 0.1 — beta (April 2026)
- Hold Back to move / swap apps between screens, double Back for Recents; Shizuku for live moves.

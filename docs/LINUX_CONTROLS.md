# DELOS for Linux: controller shortcuts during a stream

The pad's own state reaches the PC through SDL (`linux-desktop/src/native/sdl_controller.cpp`); the shortcuts below are decided on
the client, 1:1 with Android's `ControllerHandler` (issue #102). Code: `PadMenuButtons.kt`, `StreamInput.kt`, `StreamTouchSwipe.kt`; what must
go out in one packet (Home with another button, Select) in `sdl_controller.cpp`.

Controller battery reports follow the saved preference before forwarding starts;
the default is on. See [streaming settings parity](LINUX_STREAM_SETTINGS_PARITY.md)
for the native mapping and physical acceptance limits.

## Every pad (Android's rules)

| Input | Tap / short press | Hold |
| --- | --- | --- |
| Guide/Home | A short Guide pulse on the PC; never the stream menu (DELOS-android#320) | 300 ms: Task View (Win+Tab) |
| Guide/Home with another button, a trigger or a stick | Guide at once and before the other, until released (Guide + A) | |
| Guide/Home recorded as a button for the stream menu, or on a console's stream | Guide from the press until released | |
| Share (not a PlayStation pad's Mute, not the Steam Deck's "..." button, which is Steam's) | DELOS' own screenshot, with the camera's effect; it does not reach the PC, unless the player recorded it for the stream menu | |
| Select alone, of anything but a PlayStation pad (the touch controls too), while the PC runs a PlayStation controller for that player: it asked him for motion, and he was not announced as a Nintendo pad (Sunshine's Switch Pro pad asks too and has no touchpad) | The touchpad's press. With L1 it is Create, and L1 stays DELOS' until released | |
| Select + Start pressed together, or the player's extra stream menu button | Opens the stream menu, and closes it | |
| The device's own Back key (`KEYCODE_BACK`, not a pad's Select) on a PC | A short Guide pulse | 300 ms: Task View (Win+Tab) |
| The same on a console's stream | The console's own button, from the press until released | |
| Start, pressed twice quickly (second press within 200 ms of the first release, held 750 ms) | | Opens the stream menu |
| Start held 750 ms (with "Mouse emulation" on) | | Mouse emulation on or off |
| Start+Select on a pad without a Guide button | | Guide on the PC while both are held |

The PC makes a player's controller once and keeps it until he leaves, whoever plays him meanwhile. So the motion it asked for stays with the player number
and goes to the next pad that takes it, also when the PC asked before the pads were the stream's, as in a game that ran on. Of several
pads of one player ("Multiple controllers" off) one's motion plays, the one that plays already; as it leaves, the next takes over.
A stream started by touch has the PC's default controller, an XBOX one, and a DualSense that comes later plays that one, without its
gyroscope and touchpad until the next stream: player 1 is never taken away for it, as a game may pause then.

Back closes an open stream menu, hint or on-screen keyboard and sends nothing then. Start pressed alone always reaches the
PC as it is, and so does Select/View while the PC runs an XBOX or Nintendo controller for the player, and a PlayStation pad's Create always.

With "Multiple controllers" off all pads are player 1, as on Android: the PC gets the buttons of all of them and the touch controls together, of each stick
axis and trigger the one further from rest. A pad that is unplugged, or is the mouse, takes only what it held itself. Its touchpad's fingers lift with it,
and as the stream menu, the DELOS keyboard or another window takes the pads; one still down then is not sent until it comes down anew.

In mouse emulation the PC sees the pad at rest (Home held is Task View there too); A and B are the left and
right mouse buttons, the sticks move the mouse or scroll ("Analog stick for scrolling"), the D-pad scrolls a notch, X held moves a
fixed amount and Y doubles it.

## Steam Deck built-in controller (Valve 28de:1205)

The Steam button belongs to Steam (its menu and its chords such as Steam + X for the on-screen keyboard), so it reaches neither the
shell nor the PC (`PadInput`; until 1.7.2 it went to the PC as Guide and Steam + X opened the PC's Game Bar); a pad connected to the
Deck keeps its Guide. The four back buttons stand in for the shortcuts above. A press runs the shortcut; the back buttons never
reach the PC. The table is `PadMenuButtons.DECK_BACK_BUTTONS`. Outside a stream the shell hears R4 as the stream menu's key
(`ShellKeys.KEYCODE_DECK_R4`, which completes the tutorial's stream lesson on the Deck) and L4 as Guide (`PadMenuButtons.shellKey`).

| Back button | SDL | Stands in for |
| --- | --- | --- |
| R4 | PADDLE1 | Stream menu (Select + Start, double Start) |
| L4 | PADDLE2 | Guide on the PC while held (holding Guide, Start+Select) |
| R5 | PADDLE3 | Mouse emulation on or off (holding Start) |
| L5 | PADDLE4 | Task View, Win+Tab (holding Back) |

## Text from Steam's on-screen keyboard

A keyboard's keys reach the PC by their place on the keyboard, as in Moonlight: the PC's own layout decides what they type, and a game
reads them held (WASD). That stays so for every real keyboard: a PC's, a docked Steam Deck's USB or Bluetooth keyboard.

Steam's on-screen keyboard (Steam + X in Game Mode) has no places: gamescope's input method presses a key of its US keymap for a
character that keymap has (`@` is Shift+2, `2` the key 2) and, for any other, a key from evdev KEY_1 that a keymap of its own maps to
it for a moment (gamescope `src/ime.cpp`). By their place a Czech PC typed `ě` as `+`, `@` as `2` and `2` as `ě`. So while Steam's
keyboard is open, every character it types reaches the PC as UTF-8 text (`LiSendUtf8TextEvent`, typed as Unicode whatever the PC's
layout); Enter, Backspace, the arrows and a key with Ctrl, Alt or Meta held stay keys, and a key that went down as a key is released
as one.

gamescope tells the focused app (`GAMESCOPE_FOCUSED_APP`) on its first X server only. The Flatpak's sandbox lists just the games'
server, so DELOS always asks for `:0` too, and where no server tells the focused app the controllers count (`GamescopeFocus.of`).

DELOS knows the keyboard is open from gamescope: Steam's overlay window holds `STEAM_INPUT_FOCUS` 2 while its touch keyboard types
into the app beneath it (gamescope `src/steamcompmgr.cpp`; read on a Steam Deck, 0 closed and 2 open), read with DELOS's focus every
100 ms (`GamescopeFocus.steamKeyboard`, `SteamKeyboardRoot`). The HDR stream window (an SDL window) takes the text from SDL's text
input, which DELOS turns on only in gamescope, and drops the keys that typed it (`TypedKeys`, `StreamInput.onText`); the DELOS window
takes the character AWT gives the key (`LinuxKeyTranslator`, `HostKeys`). Limit: in Desktop Mode Steam's keyboard types through the
desktop's keymap and DELOS cannot tell it from a keyboard, so its keys go by their place there.

## Language under Steam

"System default" follows Steam's own interface language when Steam started DELOS (Game Mode, Big Picture, a Steam shortcut:
`SteamClient.running`), then the session's locale (`SteamLanguage`, `LinuxShell.appLanguage`): Game Mode in Czech on a desktop in
English shows DELOS in Czech. Steam sets no language variable for what it starts; the language is read from Steam's registry file,
`~/.steam/registry.vdf` (Registry/HKCU/Software/Valve/Steam/language, a Steamworks API language code such as `czech`), which the
Flatpak mounts read-only; a native install also reads Flathub Steam's copy. A language DELOS does not have, or no file, leaves the
session's locale.
A language chosen in Settings always wins.

## Motion

With "Gamepad motion sensors" on, a pad with a gyroscope or accelerometer (DualSense, DualShock 4, Switch Pro, the Deck with Steam
Input off) announces them to the PC, and SDL's readings go to the PC at the rate the PC asks for (at most 200 Hz), the gyroscope
through the shared `GyroSmoother` at the "Gyro smoothing" strength (`PadMotion.kt`).

## Razer Kishi V3 Pro / Pro XL rumble

SDL drives a wired Razer Kishi V3 Pro (1532:0724) or V3 Pro XL (1532:0729, 1532:0728) as a gamepad without rumble: the motors
sit on the pad's own haptics interface. When the PC's rumble is for a Kishi (`SdlController.padIds`), `RazerHapticsHidraw.kt`
plays it there instead, through the interface's hidraw node, with the frames and device rules shared with Android
(`RazerHaptics.java`, `RazerHapticsStream.java`; [RUMBLE.md](RUMBLE.md#razer-kishi-haptics)): the rumble feel and strength
apply, one 30 ms frame every 30 ms while it rumbles, a silent frame when it stops and at the end of the stream, nothing while
idle. The node belongs to root unless `70-delos-razer-kishi.rules` gives the logged-in user access (`TAG+="uaccess"`): the Arch
package installs it, `delos-installer.sh` offers it for the standard and Flatpak installs (one password prompt; `--kishi`), and
`install-user.sh` prints the command. Without the rule the pad keeps SDL's silent rumble and the log says why once. An
unplugged pad (also its own 15-minute sleep) is looked for again at most every two seconds while rumble arrives.

A Kishi V3 Pro or V3 Pro XL also plays DualSense haptics as Sensa HD frames ([RUMBLE.md](RUMBLE.md#razer-kishi-haptics), `SensaAnalyser.java`,
shared with Android): a PS5's haptics units (`NativeStream`'s console listener, `consoleHaptics`) go to
`RazerHapticsHidraw.waveform` (through `NativeStream.sensaWaveform`) before they are reduced to rumble. A PC's Vibepollo
waveform (0x5601) for a controller that is no wired DualSense goes there too (`NativeStream.onControllerHaptics`), and an
XL arrives with `LI_CCAP_HAPTICS_PCM` on a PC stream so the PC sends it. With an XL's node present, the Rumble feel row is left out of the PlayStation settings and the console
stream menu (`PsDesktopStreams.sensaPad`).

## Touchpads and the Steam Deck's trackpads

Only a PlayStation pad's touchpad is announced to the PC (PadArrival); its click is the pad's touchpad button and each finger a
touch contact on it. With "Touchpad as mouse" the first finger moves the PC's mouse instead (a full swipe across: 1200 pixels,
half that up and down) and the click is also the left mouse button. Any other pad's touchpad has no touchpad on the PC to go to,
so it always works as the mouse.

The Steam Deck's own controller follows the player's Steam Input layout when Steam starts DELOS with Steam Input on for it: its
sticks, triggers and buttons come from Steam's virtual pad, so a stick the layout turns into a mouse reaches the PC only as a
mouse. The back buttons, trackpads, motion sensors and rumble are always the real controller's, also when the layout gives them
another job. Started outside Steam, DELOS reads the real controller alone. `DELOS_STEAM_DECK_FORCE_REAL=1` does so everywhere
(for diagnosis).

The Steam Deck's trackpads (SDL 3's Steam Deck driver; SteamOS runs SDL 3 under sdl2-compat) work
as in Steam's desktop layout: the right trackpad is the mouse (a full swipe across: 1200 pixels each way, the pads are square)
and its click the left mouse button; the left trackpad is the wheel (a full swipe: six notches, finger up scrolls up) and its
click stays the pad's touchpad button. The Deck stays an Xbox pad on the PC. When Steam's desktop layout turns the same fingers
into a mouse as well (DELOS started outside Steam in Desktop Mode), the window's pointer motion and wheel are dropped while a
finger is on the trackpad and 100 ms after, so the PC gets each finger once.

Without a stream in Game Mode the trackpads drive DELOS's own pointer, wheel and clicks the same way. In Desktop Mode with DELOS
started by Steam, Steam applies DELOS's own layout (Steam Input off) while a DELOS window has the focus, so nothing else makes the
trackpads a mouse then: DELOS does (`DesktopTrackpadMouse`). The right trackpad moves the system pointer and clicks through X's
test extension, so it also leaves the window; the left trackpad scrolls DELOS as in Game Mode where the pointer is over DELOS and
other windows a notch at a time. Once another app has the focus, Steam's desktop layout drives the pointer again. DELOS also hears the left
trackpad's finger come and go and its spin stop (`PadEvent.WheelFinger`, the shared `WheelFinger`), so a swipe in the full-screen
media viewer ends at the lift and moves exactly one screenshot or video; the spin after it moves nothing there, while rows and
lists keep scrolling with it.

## PlayStation stream

A console stream takes the pads itself: `sdl_controller.cpp` hands the forwarded state, arrivals, touchpad contacts and motion to
the shared `PsConnection` (`PsPadSink`) instead of moonlight-common-c, and nothing goes out as a mouse or a battery report. The
button mapping is Android's, from the same code (`ps/PsConnection.kt`): a PlayStation pad keeps its own buttons (Select is Create);
any other pad, the Deck's built-in controller included, has Select as a touchpad click on a tap and Create while held (500 ms),
and Guide as the PS button. On the Deck, R4 opens the stream menu and L4 is Guide (the PS button); R5 (mouse emulation) and L5
(Task View) do nothing, as a console has no mouse and no Windows. Every pad's touchpad is the DualSense touchpad there, as on
Android: the Deck's left trackpad its left half and the right trackpad its right half, and both trackpads' clicks its click. The
touch screen is the DualSense touchpad when the PlayStation setting says so, else off.

Limits on DELOS for Linux:
- Senkusha cannot set "don't fragment" on a Java 17 runtime (the option needs Java 19), so the stream keeps the default packet
  size instead of the measured one.
- The stream menu's picture scale applies live in the DELOS window, not in the HDR stream window (it keeps the mode it opened with).
- Session park (#121, Android's PsSessionPark): minimising the window, or Steam's menus over DELOS in Game Mode for longer than
  10 s (LinuxInput.STEAM_PARK_MS: gamescope's focus cannot tell the Quick Access menu from the full Steam menu, and a short look at
  brightness must not end the stream), ends a console stream and keeps its session for 5 minutes. Coming back (the window shown, the
  focus back from Steam) opens it again at once; on another network, or with no packet within 2 s, a new session starts. A PC stream
  goes on in the background as before.
- Internet play (PlayStation settings, Network, Play over the internet) works as on Android (docs/PS_REMOTE_PLAY.md). Its sign-in
  is pairing's. The PSN tokens are sealed with AES-GCM under a key file readable by the user only (`psn_tokens.key`, SECURITY.md).
- PSN sign-in (#37): Sony's page opens in a window of DELOS (`LinuxPsSignIn`, an OpenJFX web view; Android's `PsSignInActivity`),
  which takes the code as soon as the page reaches Sony's redirect address and closes. In gamescope it is full screen and the DELOS
  window turns fully transparent meanwhile (`X11Opacity`, as for the HDR stream window). The pads work the page and reach nothing
  else: the D-pad (and the left stick) moves between its fields and buttons (Tab, Shift+Tab; left and right move in a field), A
  presses (Enter), B or Escape goes back in the page and then closes it, Y opens Steam's on-screen keyboard under Steam; in Game
  Mode the Steam Deck's trackpads move DELOS's pointer over the page and click (and the touch screen works). Closing the
  window cancels. The web view has no WebAuthn, so Sony offers no passkey there; its "Can't sign in with passkey" signs in by e-mail
  or QR code, and a password works. Without GTK 3, or without ALSA's `libasound.so.2` (JavaFX Media, which WebKit needs to load
  a page without crashing), the window cannot open; the sign-in then opens the browser and takes the redirect address from the
  clipboard (Sony's code lasts a few minutes), which Steam's Game Mode browser cannot give.

## Touch screen

A one-finger swipe up that starts in the band 18 % of the height above the bottom edge (not in the lowest 24 dp) and goes up by
12 % of the height, more up than sideways, opens the stream menu (Android's `StreamMenuSwipe`). Turned off in the settings, it still
works while no gamepad is connected: Linux has no Back gesture, so a player with only a touch screen would have no way to the menu.
Beside DELOS Geranos it begins in the controls' free middle instead ([gui/GERANOS.md](gui/GERANOS.md)).

## Input the PC does not allow

A PC that gives this device no permission for a kind of input (controller, touch, mouse, keyboard) ignores it. The first time the player uses
one in a stream, DELOS says so in a message (`InputPermissions`, the rule shared with Android in `InputPermissionWatch`).

## Remote Input

The PC's Remote Input entry makes the computer a controller of the PC, without a picture
([gui/START_AND_HOME.md](gui/START_AND_HOME.md#68-remote-input)). It works as on Android; what is particular to Linux:
- The message (`InputOnlyLayer`) lies in the DELOS window under the touch controls. No HDR stream window opens.
- The touch screen is a trackpad (natural) and the stream menu does not offer another mode. The mouse is captured as in every stream;
  released (Ctrl+Alt+Shift+Z), its position goes to the same place of the PC's screen.
- The stream menu has Resume, Keyboard, Touch (DELOS Geranos, on a touch screen), More and Disconnect.

## PC resolution scale

The stored resolution scale is passed unchanged to the PC launch request as
`scaleFactor`, matching Android `DelosStreamActivity.java:743`. Its supported
range is 20–200 percent and its default is 100 percent, matching Android
`preferences.xml`. The stream dimensions remain separate from this host setting.

## Preview 39 clipboard privacy integration

Carries [PR #15](https://github.com/DELOS-STREAM/DELOS-linux/pull/15) by
[@waspsoton](https://github.com/waspsoton) / ChatGPT (5119de26a) plus Codex's
458c5a4a6 redaction follow-up. Android StreamClipboardSync.java:179–187 is the
reference. Hide clipboard content adds the KDE password-manager hint `secret`
without changing the text. It is a manager hint, not access control. Exceptions,
causes and transferred text are not logged or appended to toasts. Seven synthetic
clipboard regressions pass; current KDE/Game Mode manager behavior and real
streaming remain pending. Shared SpecialKeys already honours clear-default;
fresh-context persistence tests cover clearing/restoring defaults with imports.

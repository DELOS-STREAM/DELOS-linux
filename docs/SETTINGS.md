# Settings

## Purpose

The Settings screen of the shell edits the same keys and value types as `app/src/main/res/xml/preferences.xml` and
adds its own native rows (`NativeSettings.kt`). This document specifies the tabs, the catalog that is read from the
XML, the impact chips, the help texts, the hidden settings and how settings belong to user profiles.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| Tabs, rows, search, help texts, impact chips | The look and motion of the screen: [GUI.md](GUI.md) |
| The settings catalog and the stores that write preferences | Overrides of one app: [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md) |
| Settings that need a touchscreen | What the stream settings do: [STREAM_QUALITY.md](STREAM_QUALITY.md) |
| User profiles and their storage | Languages and translated texts: [LOCALIZATION.md](LOCALIZATION.md) |

## Tabs

One screen (`SettingsScreen.kt`) shows the settings of a PC, a PlayStation (one file per model) and an XBOX. `SettingsLayout.kt` defines the tabs, the
sections and their order once, for every platform and for both XML-backed and native rows; `ControlsPages.kt` does it for the subpages of
Controls. Each platform shows the rows it has (`SettingScopes`, below); a section, a page or a tab without a row is not there. So a console has no Covers,
an XBOX has Account before About, and everything else stands in the same place on every platform. `PcSettings.kt`, `ps/ConsoleSettingsRows.kt` and `xbox/XboxSettingsRows.kt`
only make a platform's rows; `nativeSettings` makes those that are no stream setting. Where the player stands (tab, page, row) is kept per platform (`SettingsAt`).
Only Picture-in-Picture changes the global tab (Appearance → Display, in Displays); no preference key, label, default, value, dependency or
visibility rule changes.

| Tab | Contents |
| --- | --- |
| Stream | Aspect ratio (first; filters the resolutions), resolution, frame rate, bitrate, codec, HDR (under the codec), frame pacing, latency, Wi-Fi keep-alive; a console's bitrate and loss options, internet play (PS5), the cloud's server (XBOX) |
| Display | Scaling, orientation, display modes, variable refresh rate, virtual display, color range, DELOS Tide frame generation, Picture-in-Picture, remembered zoom and pan, and performance overlay |
| Audio | Channels, audio effects, playback on the PC and interface sounds |
| Controls | Seven subpages: [Controls](#controls) |
| Appearance | Theme (Auto, Light or Dark), wallpaper colors, backgrounds, interface size (Automatic or 80–120 %), animation and the remaining interface options |
| Covers | PC and SteamGridDB artwork, API key (with **Scan QR code** attached under it, and **Use your phone (QR code)** in the key dialog: the key is entered on a phone over the local network), automatic and bulk downloads, per-app artwork selection |
| Devices | Default PC, skipping the start screen, device management and pairing; **Add a console** on a console's side |
| Account (XBOX) | Subscription, hours left, kept covers, the signed-in account, signing out |
| About | Version, project information, welcome screen, language, diagnostics and project links |

**Aspect ratio** (`list_aspect_ratio`, `AspectRatios.kt`, owner 2026-12-01): Device native (default; the screen's largest
mode, labelled with its ratio, e.g. "Device native (16:9)"), 16:9, 16:10, 21:9, 32:9, 4:3, 3:2. It only filters the Video
resolution list (presets of that ratio, or the screen's shape at 360p–2160p plus the screen itself; within the decoder's
limit of a quarter more pixels than its 16:9 class) and, when changed, keeps the resolution if it fits else takes the one
of nearest height. The stream still sends `list_resolution`. Every size is even (`AspectRatios.even`, each side rounded down):
the screen's own size, a typed Custom resolution, a stored odd one and, last, what the stream asks for
(`PreferenceConfiguration.evenSide`); a PC's encoder often does not start at an odd size and PyroWave refuses one. Device rules (`normalize`) check a saved resolution against
every ratio, so loading never changes it; the unset default and a size the decoder cannot handle take a size the ratio offers (a
saved size the closest, `AspectRatios.closest`). A new profile leaves the resolution
unset, and the shell gives it the default below as it starts (`StreamSettingsStore.pickDefaultResolution`), so the first
stream uses the screen's own shape without Settings being opened; a chosen resolution stays. That default is one rule on every
platform (owner, 2026-12-13; `AspectRatios.defaultResolution`, DELOS for Apple `StreamResolution.forDisplay`, Linux through this
code): a phone or handheld gets the HD class in its shape (1280 × 720 on 16:9, 1600 × 720 on 20:9, 1280 × 800 on the Steam Deck);
a large screen gets its shape at 1080 lines, or its own size when it has fewer (1920 × 1080 on a TV or 16:9 monitor of any size,
1440 × 1080 on a 4:3 tablet, 1728 × 1080 on 16:10, 2580 × 1080 on a 3440 × 1440 monitor). Large (`AspectRatios.largeScreen`) is a
TV, else a smallest width of 600 dp or more, else a diagonal of 9 inches or more (Linux: the largest connected screen's EDID size),
else large; Apple: iPad, Apple TV and Mac. A tall screen's Device native list offers its 1080-line size too. A saved size the ratio does not offer
shows by its exact size with "(unavailable)". Global and per-app settings; not PlayStation (fixed 16:9 sizes).

**What the video decoder runs** (`DecoderLimits.kt`, DELOS-android#340; the rule: [DECODER_ERRATA.md](DECODER_ERRATA.md#what-delos-offers)):
Video frame rate leaves out the rates the decoder refuses at the chosen resolution, codec and HDR; Video resolution leaves out the sizes it
refuses at every rate, so a high frame rate never hides a large picture. With Automatic a mode counts when any codec runs it. The codec
and HDR rows keep all their choices. A mode nobody tried stays offered, PyroWave is not affected, and a row never ends up
empty. A saved value that is left out stays saved: `normalize` ignores these limits, the row shows it with "(unavailable)", and the
help of the four rows begins with why and what a stream starts with instead (`help_note_decoder`). Global, per-app and PlayStation settings.

**Camera cutout** (`list_display_cutout`, `CameraCutout.kt`, #166, a Discord request): **Whole screen** (`whole`, default)
or **Beside the cutout** (`beside`). Display → Picture, under Picture fit, in the global, per-app and PlayStation settings;
shown only on a screen that reports a display cutout (punch hole, notch). The stream window always lays out under the
cutout (Android 15 draws an app that targets it edge to edge anyway), so Whole screen places the picture on the whole
panel and the cutout hides a little of it. Beside the cutout gives the stream the screen minus the cutout's safe insets
(margins on the stream container, on whichever side the cutout is as the device turns); the band stays black. It also
changes the screen's own sizes: Native in Video resolution and the Device native aspect ratio become the panel without
the band in landscape, each side rounded down to a multiple of 8 for the encoders (2340 × 1080 with a 96 px punch hole
streams 2240 × 1080; `CameraCutout.freeSize`). Switching it moves a resolution of the native list to the new list's
of nearest height and keeps any other. A PlayStation stream keeps its fixed 16:9 sizes and only places the picture.

| Tab | Sections, in order |
|---|---|
| Stream | Video quality; Timing and decoding; Network |
| Display | Picture; Image enhancement; Refresh rate; Displays; Statistics |
| Audio | Stream audio; Interface |
| Controls | Seven subpages: [Controls](#controls) |
| Appearance | Theme and colors; Backgrounds; Ambient mode; Interface |
| Covers | SteamGridDB |
| Devices | Paired PCs; Startup |
| About | Delos; Updates; Diagnostics; Game data |

Video quality starts with resolution, frame rate, bitrate and codec; PyroWave's color detail follows the codec only while
PyroWave is selected, then HDR, **Test link** and **Use recommended bitrate**, then the custom resolution, frame rate and
bitrate editors in the same order, the metered bitrate and **Show all frame rates** (`checkbox_unlock_fps`, formerly
*Higher frame rates*). That switch adds the rates above the screen's own to Video frame rate, including 144, 165 and
240 FPS, so it adds choices on 120 Hz screens too. The screen's highest rate reads "Native (120 FPS)" in place of the preset with
the same rate, whichever it is (owner, 2026-12-30; a 59.94 Hz screen is a 60 one), on the consoles and in one app's settings too; a
console's resolution that is a size of this screen reads "Native (1920 × 1080)" as the PC's does (`SettingsCapabilities.named`). Display joins statistics position to visibility and compact mode.
Appearance separates colors, backgrounds and interface options. Devices places management/pairing before startup;
About places Debug Info and debug-only tools beside diagnostic logs rather than update controls.

L1/R1 switch tabs. Left/right adjust a choice or slider; A toggles, cycles or opens an editor/action.
Sliders also support tapping and dragging, and commit a drag when the finger is released.
Focus is handed to a stable, zero-size target before a tab's lazy list is replaced, then silently to
the new row. Clearing focus alone allows a scrolled list's focus search to re-enter through Stream.
The handoff gives the switch one sound/haptic response without an intermediate tab focus. The list
reserves space above the focused row for its section heading, including when returning to the top.
Unavailable dependencies remain visible, dimmed and searchable. Hardware-inapplicable controls are
hidden, following the classic screen. The description panel stays outside controller focus. Long
help automatically scrolls down and back up, with pauses and fading text edges. A finger can scroll at any time;
after release, automatic scrolling resumes after a pause. With Animations set to Reduced, only touch scrolls it.
A new selection resets it to the top.

Y opens search from settings; the hint bar also shows this shortcut. Search accepts typed text or
letters selected with the controller. Results span all tabs and selecting
one scrolls to and focuses the actual setting, including disabled dependencies.

**About → Diagnostics → Keep diagnostic logs** (native row `about_diag_logs`, Phosphor `notebook`, default on) switches the rolling on-device
log and the crash file on or off for this device (not per profile; stored as `diag_logs_enabled` in the default preferences, applied at once).
It is not a catalog setting and has no per-app override. What is logged, how it is scrubbed and shared: [DIAGNOSTICS.md](DIAGNOSTICS.md).
Under it stand Report a problem and Save the report (only with the report service), Share diagnostic log and Clear diagnostic logs.

**About → Debug info** (`pref_debug_info`) exists in debug builds only (owner, 2026-12-30). It also contains an opt-in [rumble laboratory](RUMBLE.md)
with profile-scoped translation parameters, fixed test patterns and a live amplitude readout.
Translation is off by default. The four presets chosen there are offered in the normal Controls tab as the
**Rumble feel** row (Original, Soft, Kick-start, Pulsing; Controls → Rumble, below *Enable Rumble*, hidden
without a vibration motor on Android, no per-app override). The row is not stored: it shows and applies the rumble
preset keys through `RumblePreferences` (see [RUMBLE.md](RUMBLE.md)) and reads Custom after Advanced edits.

- `checkbox_dualsense_usb` (Controls → Gamepad, default on, depends on `checkbox_usb_driver`, hidden without USB host): wired DualSense adaptive triggers and light bar; Android requests USB permission once, and off leaves Android in charge with simple rumble (no PC audio haptics).
- `list_audio_config` (Audio, default Stereo): Stereo, 5.1 surround, 7.1 surround or Auto. Auto (`auto`, `binding/audio/SurroundAuto.kt`) decides at the start of a PC stream: 7.1 when the output game sound goes to has at least eight channels (HDMI, USB, a receiver) or Android 13+'s spatializer is available, enabled and can spatialize PCM 7.1 with the stream's `USAGE_GAME` attributes; 5.1 for six channels or a spatializer that takes only 5.1; stereo otherwise, which keeps the low-latency stereo path. The choice holds for the whole stream; a later route change is downmixed by the system. PlayStation streams stay stereo (the console sends stereo). While the settings (global or per-game) are open, the Auto choice shows what it gives now in brackets, e.g. **Auto (7.1 · spatial audio)**, **Auto (5.1)**, **Auto (stereo)**, from the same rule (`SurroundAuto.current`), refreshed when an output is plugged in or out or spatial audio is switched on or off (`shell/settings/AutoAudioPreview.kt`). On the desktop the platform sets it (`DesktopAutoAudio`; DELOS for Linux: the default sink's channels).
- `checkbox_sound_on_device` (Audio, default on, hidden without USB host): with a wired DualSense, keep stream audio on the device speaker/headphones rather than the controller; volume keys adjust the stream volume.
- `checkbox_low_latency_audio` (Audio, default off): tries Android's low-latency output when stereo sound trails the picture on an HDMI TV box. Turn off **System equalizer** to use it. Surround audio, unavailable fast output and wired DualSense routing that keeps sound on the device use standard playback.
- `ui_dark` and `ui_theme` (Appearance → Theme and colors → Theme and the side menu's Theme: one value of the profile in `AppearanceStore`; default Auto, owner, 2026-12-28): **Auto**, **Light**, **Dark**, in this order (owner, 2026-12-27; `ThemeChoice`). Auto follows the system's dark / light mode (`SystemTheme`, fed by `DelosApplication` at its start and with every change of the configuration) and changes with it at once, also when the system switched while the app was in the background.
  - Default: a profile without a stored `ui_dark` is on Auto; one that holds Light or Dark keeps it after an update.
  - Stored: Light and Dark are `ui_dark` alone, as before Auto. Auto is `ui_theme` = `AUTO` beside it, and `ui_dark` keeps the last fixed theme: a version without Auto shows that one, and an unknown `ui_theme` of a newer version falls back to it.
  - A TV has no Auto, and a stored one is Dark. A TV user cannot change the mode: the settings of Android TV and Google TV have no row for it (AOSP `TvSettings` 14; the Google TV 14 emulator image, Display & Sound and Accessibility), the system locks it (`config_lockDayNightMode`), and the fixed value differs (AOSP's default is light, Google TV's image says dark). Android's guide names Settings → Display → Theme, which a TV's settings do not have ([dark theme](https://developer.android.com/develop/ui/views/theming/darktheme)), and builds TV interfaces from dark themes ([TV color system](https://developer.android.com/design/ui/tv/guides/styles/color-system)).
  - DELOS for Linux: the host reads the desktop's colour scheme and tells `SystemTheme.update` (shell-desktop). The first frame of an Auto profile waits for its first answer, at most until 300 ms after it was asked at the start, so a light desktop does not see DELOS dark first. The desktop may still answer after the interface shows; the theme then fades and the row offers Auto from then on. No answer, or Steam's Game Mode: no Auto, and a stored one is Dark.
- `ui_edge_blur` (Appearance → Interface, after Animations, and the PlayStation settings' Appearance → Interface: one value of the profile in `AppearanceStore`, a change in either row shows in the other; default Soft; no row on a TV): Off, Soft or Strong, the blur of an element's fading scroll edge (`settings/AppearanceStore.kt · EdgeBlur`, `ui/EdgeDissolve.kt`, `screens/NativeSettings.kt · edgeBlurValue`; owner, 2026-12-15). The row shows the words only; Soft is σ 8 and Strong σ 16 stage px at the fade's outer end. Always the plain fade on a TV, in Battery Saver, with Animations Reduced and below Android 12; the help names the last three (the TV has no row); DELOS for Linux also on Skiko's software renderer. Applied at once to every edge, including the stream menu's and the statistics'. Debug builds: `adb shell am start -S -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity --es debug_edge_blur OFF|SOFT|STRONG` sets it as the row does; `--ez debug_edge_blur_cost true` shows the cost line. Rule and drawing: [Design system](DESIGN_SYSTEM.md#effects).
- `ui_haptics` (Controls → Rumble, default on, app-wide in `AppearanceStore`): interface haptics. Every cue that buzzes has one of five feels (`CueHaptic`, `shell/ui/CueHaptics.kt`; owner, 2026-12-13), the same on both grips, rendered by each output as well as it can and differing in length, rhythm, pitch and envelope at once (owner, 2026-12-13: a bit stronger, and clearly different): a tick for moves, steps and menus (very short and sharp), a click for selections (a firm two-stage thunk), a soft click for going back (a long gentle low swell), a double for an error (two strong buzzes 200 ms apart, start to start) and a swipe for a tab switch (a longer sweep ramping up). A cue plays on the device (composed primitives on a proper haptic actuator, `primitivesFor`, else the system's touch feedback; on a plain rumble motor such as the Odin's motor pulses, `CueHaptics.buzzFor`: a tick 50 ms full, a click 70 ms full ringing on 40 ms at 44 %, a soft click a 160 ms swell 25-50-69-38 %, a double two full 70 ms pulses, a swipe a 130 ms ramp 38-63-82-100 %) and, on Android 12+, on every connected external game controller with a vibrator through `InputDevice.getVibratorManager()` (the same motor pulses), a wired DualSense's voice coils (`voiceCoilTones`: short tones, a gliding one for the swipe) and a wired Razer Kishi V3 Pro (XL) (`CueHaptics.kishiClicks`), whose haptics interface the cues hold while the shell or the stream menu is in front and the switch is on (`RazerHapticsOutput`, docs/RUMBLE.md). Toasts, undo, a controller coming or going and the end of a stream never buzz. Limit: a USB controller run by DELOS's own driver (`binding/input/driver`, e.g. a wired DualSense or Xbox pad with **Claim all USB devices**) is not an Android input device and belongs to the stream's `UsbDriverService`, which the shell does not bind, so it gets no interface haptics; built-in handheld controls are left to the device vibration. The desktop shell (DELOS for Linux) has no motor of its own: its cues go to the app's controllers (`CuePads`), and the Haptics rows (here and in the side menu) show only while one that can vibrate is connected (`uiHapticsAvailable`).

## Controls

Controls opens as a list of subpages (owner, 2026-12-31; the look and the way back: [gui/MENUS_AND_SETTINGS.md](gui/MENUS_AND_SETTINGS.md#subpages-of-controls)).
`ControlsPages.kt` gives every row one page; the settings of one app show the same pages without the app-wide rows.

| Page | Rows | Under Advanced |
|---|---|---|
| Gamepad | Stick dead zone, swap A/B and X/Y, USB driver, USB DualSense | Automatic detection, battery state, USB driver for every pad, Joy-Con fix |
| Rumble | Gamepad rumble, rumble feel, its strength, **Device rumble**, its strength, interface haptics | |
| Gyroscope | External gamepad gyroscope, **Device gyroscope**, gyro smoothing | Gyroscope on other gamepads |
| DELOS Geranos | The switch and, while it is on, its rows | The game's dead zone; rumble feel and device strength once more |
| Mouse and trackpad | Touchscreen: mode, **screen trackpad speed**, custom touch sensitivity, **touch sensitivity**, multi-touch gestures. Mouse and trackpad: remote desktop mouse, **trackpad speed**. Gamepad as mouse: the switch, the scrolling stick, the pad's touchpad | Sensitivity on the whole screen, recenter at the edge, local cursor, Back and Forward buttons, swap axes, drag and drop vibration and hold |
| Keyboard | On-screen keyboard, Physical keyboard, Send keys, Clipboard | Swipe and voice typing, QWERTY, generated key presses, hide the built-in keys, clipboard messages, hide the clipboard's content |
| Stream menu | Extra button, swipe up | |

A console has the same pages with the rows it uses: no Mouse and trackpad, in Keyboard only the system keyboard, and its own rows beside the shared ones
(PlayStation: USB DualSense, the touchscreen as a touchpad; both consoles: gyro aiming and its two axes).

**Merged rows.** The rows in bold replace two each. A speed has one value for every direction, kept under the key of the horizontal one
(`seekbar_trackpad_sensitivity_x`, `seekbar_touchpad_sensitivity_opacity`, `seekbar_touch_sensitivity_opacity_x`). `list_device_vibration` and `list_device_motion` are
`off`, `fallback` (where the gamepad cannot) or `always`. `ControlsMigration` carries over what an older version stored, at every start and in every place: the
default preferences, the profiles with their per-app overrides, the linked stream profiles and the consoles' files.

| Stored before | Becomes |
|---|---|
| A horizontal and a vertical speed | The horizontal one; a vertical one alone is dropped |
| `checkbox_vibrate_fallback` off / on | `list_device_vibration` `off` / `fallback` |
| `checkbox_enable_device_rumble` on, whatever the fallback | `always` (the device vibrated without the fallback as well) |
| `checkbox_gamepad_motion_fallback` off / on | `list_device_motion` `off` / `fallback` |
| `checkbox_force_device_motion` on | `always` with the fallback on, else `off` (it did nothing alone) |
| An app's override of one switch of a pair | The app's own choice, from that switch and the profile's other one |

A choice that is already stored wins, and the old keys are deleted, so a second run changes nothing.

## One value or one per platform

`SettingScopes` says for every row whether it is **global** (one value for PC, PlayStation and XBOX) or **own** (a value per platform), and which
platforms leave it out. Global is what belongs to the device (screens, camera cutout, benchmark limits, USB driver, detection of gamepads) or to the
player's habits (theme, interface size, statistics' size and corner, stream menu shortcuts, language); own is what shapes a platform's picture, sound and
game. **Every new row gets an entry there**; `SettingScopesTest` fails without one.

Global rows and a PC's own live in the user profile. A console's own live in its file (`ps_settings`, `ps_settings_ps4`, `xbox_settings`).
`PsPrefs.prefs`, `PsPrefs.forConsole` and `XboxPrefs.prefs` return a `ConsoleStorage` view of that file in which the global rows are read from and
written to the profile, so a console's stream, its menu and its settings see one value; nothing else opens those files for a setting.

An update changes nobody's stream. A console file without the mark `ui_shared_settings` (an older version's, also one restored from a backup) is
carried over when it is opened:

| In the console's file | Becomes |
|---|---|
| Camera cutout, benchmark limits, statistics size, automatic gamepad detection, Joy-Con fix, USB driver; the console's value (stored or default) equals every profile's | Removed: the profile's value counts |
| The same, but the console's value differs from any profile's | Kept in the file and used by that console until the row is changed on any platform; that change is the one value for all |
| USB driver for every gamepad | Removed: the driver always read it from the profile |
| `controller_rumble_intensity` | The profiles' value, which every stream used until now, as the console's own. Where the profiles differ it is not written: the console follows the playing profile until its row is changed there |

A PC app's own settings can still override a global row of the stream (statistics size, USB driver) as before.

**On the screen.** A badge behind the row's name says whose value it is: the platform's mark and name in a thin outline, or a globe and "Global". A page's
entry in Controls carries one or both. The help says it in a sentence under the name (`SettingsScopes`), the companion screen as well; the search
results have the badges too. One app's settings have none: every row there is the app's or its profile's. An app build with one platform shows none.

**Use it also for.** Holding A (touch: holding the row; also the Options button) opens the row's list. Under "Use 1080p also for" it names every
other place with a row of its own for it (`ScopeCopy`) and what that place holds: "PlayStation 4 · now 720p" gives it this value; "PC · 1080p" with
the check has it already; "PlayStation does not offer 1440p" is dimmed (a choice the platform does not list, a value past a slider's range, a
bitrate while that console picks it itself). An XBOX sends H.264 only: it has that codec already and is offered no other. With two or more to give it to,
"Use everywhere" comes first. A place is one file: the PC's profile, each PlayStation model, the XBOX. The models are two
places when both are paired or have settings already (`ScopeCopy.models`), else the one is "PlayStation". The toast has Undo, which restores every key it changed.
Rows of one meaning kept under different keys (`list_resolution` and `xbox_resolution`, the metered bitrate, sound on this device, USB DualSense) are one row for this.
The help of a row names no platform whose row this device hides.

## Console settings

Values are in `PsPrefs` and `XboxPrefs` ([above](#one-value-or-one-per-platform)). See [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md).

Automatic bitrate follows the fixed bitrate it replaces;
**Bitrate on metered networks** (`ps_metered_bitrate`, 2–50 Mbps, default 5) follows them, as the PC streams' metered
bitrate follows theirs: on a network Android (DELOS for Linux: NetworkManager) marks as metered a console stream asks for at most this, at home or over the
internet. **Automatic bitrate on metered networks** (`ps_metered_auto_bitrate`, default on) follows it: on a metered network
the console adapts the bitrate up to that cap; off holds the fixed bitrate, at most the cap. `ps_auto_bitrate` then decides only
on other networks. Stream → Internet play has **Play over the internet** (opt-in; on uses a PSN sign-in kept on this device,
sealed with the Android Keystore; the first time it opens Sony's sign-in, later it reuses the kept one, refreshed silently, and
asks again only when PSN refuses it; off keeps the sign-in), **Keep playing when Wi-Fi drops** (`ps_internet_handover`,
default off, usable only while internet play is on): a home stream that loses Wi-Fi continues through PSN, and **Sign out of
PSN** (shown while a sign-in is kept; after a confirmation it deletes the sign-in and turns internet play off). Both exist only where the platform has internet play (Android) and only in a PS5's settings.
Rumble and gyro dependents follow their parents. HDR sits in Stream → Video quality right under the codec.

The complete, unfiltered layout has only these intentional single-row sections: Stream → Cloud gaming (the server),
Audio → Interface (shell sounds) and three on the subpages of Controls (Physical keyboard, Clipboard, the gyroscope's Advanced). Conditional hardware filtering can leave a section with one row;
that never removes or hides the surviving setting. Native OSC opacity shares Mouse and touch, not a standalone section.
Covers keeps one complete SteamGridDB group; Devices keeps Paired devices then Startup; About keeps app information,
updates, diagnostic tools and provider credits separate. Every declared row occurs in exactly one section.

## Frame generation and Windows Back

- Display → **DELOS Tide** (`list_frame_generation`) carries a **BETA** badge and the Frame generation subtitle
  (`isBetaSetting`, `settingSubtitle`). The default is `"1"` (off); `"2"`, `"3"` and `"4"` select multipliers.
  It also supports per-app overrides. Behavior and limitations: [FRAME_GENERATION.md](FRAME_GENERATION.md).
  `SettingsImpact.impact` has no case for this key, so it shows no impact chips; this is not a measured zero cost.
- Controls → **Extra stream menu button** (`ui_stream_menu_buttons`): beside Select + Start, which always opens the menu. See
  [Controls](gui/CONTROLS_AND_TEXT.md).

## Catalog and stores

- `shell/settings/SettingsCatalog.kt` reads titles, summaries, defaults, dependencies, choices, types,
  ranges, units and action URLs directly from the existing XML, in the language of the resources it is
  given (it is rebuilt when the app language changes). The `list_languages` row (About → Delos) switches the
  language of the whole app, see `shell/settings/AppLanguage.kt`. How the catalog and the help texts are
  locale-aware: [LOCALIZATION.md](LOCALIZATION.md).
- `SettingsLayout.kt` is presentation metadata only: ordered tab/section/key lists shared by the catalog, native
  rows and injected link rows. The original XML category identities remain intact because capability filtering
  also uses them; XML controls are reordered within those identities without changing their attributes.
  `SettingsCatalog.all` keeps XML order, while `visible` uses presentation order. The screen merges native and
  catalog rows in the same presentation order before search and section grouping.
- `SettingsCapabilities.kt` contains the display, codec, HDR, sensors, USB, vibration, PiP and
  touchscreen rules ported from `StreamSettings`. Native and custom resolutions/frame rates are
  added to the original choices. Explicitly unavailable codec choices are omitted, and frame rates and resolutions the
  video decoders refuse (`decodable`).
- `StreamSettingsStore.kt` writes typed preferences. Each selected codec (Automatic, H.264, HEVC, AV1
  and PyroWave) remembers its own bitrate when the user switches away, and restores it on return.
  Hand edits change the current bitrate immediately; the codec's saved value updates only on exit.
  With no saved value, first use of PyroWave calculates its recommendation. First use of another
  ordinary codec preserves the current bitrate; leaving PyroWave for an ordinary codec without a
  saved value uses its normal resolution/FPS default in profile settings.
  Resolution/FPS/HDR/chroma changes while on PyroWave recalculate its recommendation; other codecs preserve
  their bitrate on those changes. Returning to PyroWave with a saved value restores it instead of
  recalculating just because the codec changed.
  Codec bitrate slots are private profile data, copied/deleted with the profile, never settings rows
  or effective stream values. For per-app settings they are isolated by profile, PC and app:
  inherited rates are never saved into app slots, and leaving PyroWave for an unsaved ordinary
  codec restores profile inheritance. See [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md).
  Custom numeric input rejects invalid and non-finite values before writing.
- `screens/SettingsScreen.kt`, `NativeSettings.kt` and `SettingsActions.kt` render the design system's
  rows, description panel, tab bar and search, and handle editing, reset, import/export and links.
  Resets run immediately and report a toast. Android's document picker handles file selection.
  When PyroWave is selected, the bitrate row and live help also show its recommended Mbps for the
  current resolution/FPS/effective chroma/HDR, independently of the chosen bitrate. SDR 4:4:4 uses
  its own regression coefficients; HDR uses the 4:2:0 recommendation even if 4:4:4 remains saved.
  Other codecs show the recommendation only when the PC can test the link or a result exists (docs/STREAM_QUALITY.md, "Ordinary codecs"). With a PC known, the hint also carries the reason and the age of the
  last link test (`Recommended: 225 Mbps · link tested at 340 Mbps`), and two rows follow the bitrate row in the
  Stream tab: **Test link** (starts the UDP probe through a cancellable portal; explains it when
  the PC cannot test) and **Use recommended bitrate** (fills the bitrate on the user's press; nothing else ever
  changes it). The PC is the one whose library is open, else the first paired one. The per-app bitrate row carries
  the same hint but no Test link. Method, thresholds and storage: [STREAM_QUALITY.md](STREAM_QUALITY.md#pyrowave-link-guidance-18).
- `list_pyrowave_chroma` (4:2:0 default / 4:4:4, Stream tab, also a per-app override) is shown only while the codec is
  PyroWave (hidden otherwise, in Settings and App settings); with HDR on its help notes that 4:2:0 is used. 4:4:4 adds `VIDEO_FORMAT_PYROWAVE_444` to the offer next to the 4:2:0 flag
  (`PyroWaveFormats`); the host picks, and the renderer follows the negotiated format. With HDR on, 4:4:4 is
  never offered (the P010 output is 4:2:0 only) and the stream uses 4:2:0.
- `list_sgsr_quality` (Display tab, also a per-app override, depends on `checkbox_sgsr`) has two modes; the stored
  values are **`pearl`** (DELOS Pearl, [PEARL.md](PEARL.md)) and **`sharpen`** (Sharpen only: no scaling, a
  contrast-adaptive sharpen pass at the stream's own resolution). `UpscalerMode` is the one definition of the
  values, labels and menu positions; any other stored value (the removed SGSR modes `standard`, `high`, `temporal`,
  `temporal-quality`, or a value from a newer build) reads as `pearl`. `seekbar_sgsr_sharpness` works in every mode and is the whole effect in Sharpen
  only. `list_sgsr_supersampling_level` is disabled in Sharpen only ("Not used by Sharpen only.") because that
  mode never scales. See [STREAM_QUALITY.md](STREAM_QUALITY.md#sharpen-only-mode).
- `list_pearl_net` (Neural model; Display tab under Supersampling quality, also a per-app override, depends on `checkbox_sgsr`)
  picks DELOS Pearl's neural network. `PearlNet` is the one definition of the stored values, the names (product
  names, never translated) and the weights each loads; today it has one model, **`nacre-1.2`** (Nacre 1.2). A stored
  value this build does not know reads as the default. The stream menu's upscaler page has the same row before Sharpness
  (live, kept with the other upscaler rows); see [PEARL.md](PEARL.md#nacre).
- The image enhancement rows follow the stream menu's Upscaler page (owner's variant D, 2026-12-14): `checkbox_sgsr`,
  `list_sgsr_quality`, then DELOS Pearl's own rows `list_sgsr_supersampling_level` and `list_pearl_net`, then
  `seekbar_sgsr_sharpness` (`SettingsLayout`). Settings keeps them as plain rows: its list has no
  group inside a section, so only the order matches the menu's inset group.

## Performance impact chips (issue #40)

`impact(key, values): SettingImpact?` in `shell/settings/SettingsImpact.kt` (pure, unit-tested in `SettingsImpactTest`)
returns the cost of a setting's **current value** as three levels (`NONE`, `LOW`, `MEDIUM`, `HIGH`): `gpu`, `latency`,
`network`. `SettingRow` draws them as chips on their own line above the title ([gui/MENUS_AND_SETTINGS.md](gui/MENUS_AND_SETTINGS.md#8-impact-chips)). The global settings screen passes
`impact(spec.key, values)` through `SettingsItem.impact`; the per-app screen can do the same with its effective values map.
Null means no chips (any other key, PyroWave chroma without PyroWave, supersampling with Sharpen only). With the upscaler off
its on/off, mode, sharpness and supersampling rows return all-`NONE` (dimmed chips). A level is a bucket, never a measurement.

- Sharpen only and the sharpness pass are about 0.31 ms: Low. DELOS Pearl is qualitative (Medium) until its Odin time is
  measured.
- Network uses one scale: below 50 Mbps Low, below 150 Medium, else High. The bitrate row uses its own value; PyroWave rows use the
  real `PyroWaveBitrate` recommendation (4:2:0 / 4:4:4 / HDR, resolution, FPS); ordinary codecs use LinkPolicy's judgment table
  (20 / 40 / 80 Mbps at 1080p / 1440p / 4K 60 FPS, doubled for HEVC and AV1, tripled for H.264, capped at 150), only at 60 FPS.
- Codec, HDR, frame pacing and the remaining GPU / latency levels are qualitative, taken from the help texts (for example Warp
  "requests twice the FPS", Smoothness "adds buffering and latency", PyroWave "needs a fast link and far higher bitrate").

| Setting | GPU | Latency | Network |
|---|---|---|---|
| Video resolution | 4K Medium, else Low | 4K Medium, else Low | recommended Mbps of the codec at 60 FPS; PyroWave real; otherwise Medium (720p Low) |
| Video frame rate | upscaler pass share of the frame (PyroWave without upscaler: 60 Medium, above High; else Low) | 60 FPS Medium, above Low | PyroWave High; 60 Low, above Medium |
| Video bitrate | none | 150 Mbps and up Medium, else Low | by Mbps |
| Video codec | PyroWave High, else Low | Low | PyroWave High, H.264 Medium, else Low |
| HDR | on: Low | none | on: Low, PyroWave High |
| PyroWave chroma | 4:4:4 (SDR) High, 4:2:0 Medium | Low | High |
| Frame pacing | Warp 2 High, Warp Medium, else Low | Lowest latency / Fast V-Sync / Warp Low, Balanced and FPS limit Medium, Smoothness High | Warp 2 High, Warp Medium, else none |
| Variable refresh rate | no chips | no chips | no chips |
| Upscaler on/off, mode | DELOS Pearl Medium, Sharpen only Low | Low | none |
| Upscaler sharpness | 0 none, else Low | 0 none, else Low | none |
| Supersampling quality | 2x Medium, 1.33x Low | Low | none |

## Motion rows and Gyro smoothing (#77)

The motion rows are on Controls → Gyroscope:

| Key | Row |
|---|---|
| `checkbox_gamepad_motion_sensors` | External gamepad gyroscope (was *Allow use of gamepad motion sensors*; Android 12+) |
| `checkbox_gamepad_motion_other_pads` | **Gyroscope on other gamepads**, default off: a pad that is not a PlayStation pad sends its motion sensors too, and the PC then sees it as a PlayStation pad ([CONTROLLER_STATE.md](CONTROLLER_STATE.md#the-announced-type-padarrival-2026-12-05)) |
| `list_device_motion` | **Device gyroscope**: Off (default), When the gamepad has none, Always ([Controls](#controls)) |
| `seekbar_gyro_smoothing` | **Gyro smoothing**, 0 to 100 %, default 0 = off |

Search still finds the rows by their old names (the English aliases in `SearchAliases`, `screens/SettingsSearchAliases.kt`, next to the localized `settings_search_alias_*` synonyms). All four
are per-app settings (App settings, Controls → Gyroscope), with the same hiding and
enabling rules evaluated on the app's effective values. Gyro smoothing is hidden where there is no motion source at all (below Android 12 without an
accelerometer or gyroscope feature; `SettingsCapabilities.motionHiddenKeys`) and disabled while both the external and the
built-in source are off (`gyroSourceEnabled`). The Settings screen is not open during a stream, so a change made there applies to the next stream. The stream menu's
More page has the same slider and applies at once (`PreferenceConfiguration.gyroSmoothing` is volatile and read by the
sensor threads) for this stream and keeps it automatically (`MenuAutoSave`, like the upscaler: about 500 ms after the last change, or when the menu closes or the stream ends) as this app's `seekbar_gyro_smoothing` override (`MenuSaveRule`, [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md#the-stream-menu-saves-to-the-running-app)). How it works and what it costs: [STREAM_QUALITY.md](STREAM_QUALITY.md#gyro-smoothing-77).

## Settings that need a touchscreen

The touch-mouse settings that issue #65 hid are visible again (handhelds have touchscreens):
Controls → Mouse and trackpad lists the touchscreen mode, absolute mouse mode, trackpad speeds and touch sensitivity, drag and drop,
axis swap and remembered zoom and pan; Controls → DELOS Geranos lists the touch gamepad ([gui/GERANOS.md](gui/GERANOS.md)). A touchscreen mode chosen in the stream menu applies at once and becomes the
saved touchscreen mode (there is no separate "Remember mouse mode" switch any more).

On a device without a touchscreen (Android TV; `PackageManager.FEATURE_TOUCHSCREEN`) the touch-only rows are hidden in
Settings, its search and App settings: the touchscreen mode, trackpad and touch sensitivity, axis swap, drag and drop,
multi-touch gestures, remembered zoom and pan, the vibration of the on-screen keys and hiding the built-in key combinations, and every row of the touch controls (`shell/settings/TouchOnlySettings.kt`, one
key set for both screens). Absolute mouse mode also steers a physical mouse and stays.

The key grid (special keys laid over the stream) and its settings are gone since 1.8.0 (owner, 2026-12-30); the Full keyboard and
Send keys do its work. `KeyGridRemoval` deletes what an older version stored for it at every start: `checkbox_enable_keyboard`,
`keyboard_axi_list`, `checkbox_enable_keyboard_square`, `seekbar_key_grid_opacity` and `checkbox_key_grid_free_stick` in the default
preferences, every profile with its per-game overrides and the linked stream profiles, and the files of the five layouts.

The full-keyboard settings keep their keys, defaults and texts; how the redesigned keyboard applies them (automatic fit, width and
height of the bar, alignment, opacity) is described in [gui/FULL_KEYBOARD.md](gui/FULL_KEYBOARD.md).

## User profiles

All shell and stream preferences are stored in `ui_profile_<user UUID>`. On first use, the existing
effective stream values and the XML defaults are snapshotted. A new user copies the current user's
preferences, including stream settings; later changes are independent.

`StreamProfileStore` projects the stream keys into a regular Artemis `SettingsProfile`, using the same
UUID and a name of `Delos · <user name>`. It activates this profile when the user changes. Consequently
`PreferenceConfiguration` and the stream still read through the existing `ProfilesManager` overlay.
The classic profile editor activities were removed. The linked profile data remains
the compatibility layer used by the stream; unrelated Artemis profile data is preserved.

`ProfileShortcuts` also gives each user a private copy of the imported key combinations. A new user copies them. Classic Artemis
profiles that are not linked to shell users keep their original storage.

## Help texts

Every
catalog setting and choice has authored help. The right panel explains the currently selected
choice, interactions, applicability and when changes take effect. Long text scrolls automatically
between both ends with edge fades; the title stays fixed. The panel does not accept focus or controller scrolling.
A finger can scroll it at any time (`AutoScrollingHelp`). With reduced motion it does not travel: it pages a view at a time,
each page resting as long as the travel over it would take, and goes back to the top after the end. The same help is used in the per-app settings.
Help texts are factual. A selected choice shows its own complete text (what the setting does, what the choice does, when to
pick it and the limits that apply), never followed by the setting's shared description; a setting without choices shows its
description (owner, 2026-12-01). There is no length budget: a longer text scrolls in the box. `SettingsHelpChoiceTest` checks
that every selectable value, native choices included, has its own text and that the shared description is not appended.
Settings apply on the next stream unless their text says otherwise.
Stream-menu actions and live controls have a right-hand panel too, including the native mouse-mode
page. Search includes choice descriptions. Preference keys and stored values are unchanged.

## Code map

| Path (under `app/src/main/java/com/limelight/shell/`) | Role |
|---|---|
| `settings/SettingsCatalog.kt` | Reads rows, defaults, dependencies and choices from `preferences.xml` |
| `settings/SettingsLayout.kt` | Android reference for tab, section and row presentation order (including native and link rows) |
| `settings/SettingsCapabilities.kt` | Which rows and choices the device offers |
| `settings/DecoderLimits.kt`, `settings/DecoderLimitsStore.kt` | The video modes the decoders run, their trials and stored results |
| `settings/StreamSettingsStore.kt` | Writes typed preferences; codec bitrate slots |
| `settings/SettingsImpact.kt`, `ui/ImpactChips.kt` | The impact levels and their chips |
| `settings/SettingsHelp.kt` | Help texts and their notes |
| `settings/KeyGridRemoval.kt` | Deletes what was stored for the key grid |
| `settings/TouchOnlySettings.kt` | The rows hidden on a device without a touchscreen |
| `data/Profiles.kt` (`ProfileStore`), `settings/StreamProfileStore.kt`, `settings/ProfileShortcuts.kt` | Profiles, their projection into a stream profile, their private key combinations |
| `screens/SettingsScreen.kt`, `screens/NativeSettings.kt`, `screens/SettingsActions.kt` | The screen, the native rows, actions |
| `screens/SettingsSearchAliases.kt` | Search synonyms |

## Verification

`ShellSettingsTest` pins section order in all eight tabs, visible-row layout coverage, parent-before-child order,
XML coverage, category assignment, numeric validation, nested dependencies,
device choices, copying/isolation/persistence of users, copying and clearing imported key combinations and the actual
`PreferenceConfiguration` reader. Run the unit tests, the debug build and lint as described in
[BUILDING.md](BUILDING.md):

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

A changed stream setting is verified in a real stream on a device: the performance overlay shows the
resolution and bitrate in effect. The emulator cannot run a stream; it is used for the shell's layouts only
([BUILDING.md](BUILDING.md#run-it)).

### Not verified

- No device run after 2026-10-28 is recorded in this document; rows and tabs added later (variable refresh rate,
  gyro smoothing, impact chips) have their records, where any exist, in the documents of those features.

## Related

- [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md), [GUI.md](GUI.md), [STREAM_QUALITY.md](STREAM_QUALITY.md), [RUMBLE.md](RUMBLE.md), [LOCALIZATION.md](LOCALIZATION.md).
- Issues [#40](https://github.com/DELOS-STREAM/DELOS-android/issues/40) (impact chips), [#65](https://github.com/DELOS-STREAM/DELOS-android/issues/65) (hidden settings), [#77](https://github.com/DELOS-STREAM/DELOS-android/issues/77) (gyro smoothing).

## Evidence (2026-10-23)

AYN Odin 2 Portal Max: the owner confirmed that a changed resolution was applied in a real stream. All eight
tabs, controller search/jump, the Y shortcut/hint, single feedback per tab switch and complete headings after
upward D-pad navigation were checked. The unit tests of that day (63) and lint (zero errors) passed.
The repeated tab-switch regression was checked over three complete cycles in both directions:
24 shoulder-button presses produced exactly 24 application vibrations.
The scrolled-list case was checked separately: six rows down in Stream then R1 to Display; six down
in Display then R1 to Audio; two down in Audio then L1 to Display; four down in Display then L1 to
Stream. Each switch produced exactly one application vibration.

## Evidence (2026-10-28)

AYN Odin 2 Portal Max: manual bitrate preservation was accepted by the owner. Profile and per-app
regressions passed, including inherited/custom bitrate and PyroWave resolution/FPS/HDR recalculation.
The build, the unit tests of that day (80) and lint (zero errors) passed.

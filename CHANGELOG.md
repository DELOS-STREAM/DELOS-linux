# Changelog

All notable changes to Delos are documented in this file, newest first.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and Delos adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html); what counts as its public API is declared in [docs/VERSIONING.md](docs/VERSIONING.md).

The 0.x versions are development versions, not published releases; 0.1.0 to 0.15.0 are reconstructed or tagged milestones of the history. 1.0.0 is the first public release.

What is not tested on real hardware, and the devices Delos is tested with: [docs/NOT_VERIFIED.md](docs/NOT_VERIFIED.md).

## [Unreleased]

### Added
- **Neural model on Linux:** A new Neural model setting, in Settings and on the stream menu's upscaler page, shows which neural network guides DELOS Pearl. Nacre 1.2 is the only one for now; new models will be added there to choose from.
- **Remove letterboxing:** With Ambient mode on, DELOS can cut off the black bars a game draws inside its own picture, such as in film-style cutscenes, and fill that space with the ambient background instead, in HDR streams too (not verified on Linux hardware yet).
- **Kishi V3 Pro XL feels DualSense haptics on Linux (not verified on Linux hardware yet):** On the Razer Kishi V3 Pro XL, a PS5 game's DualSense haptics now play as detailed vibration in both grips, with a deep rumble underneath, instead of plain rumble. Games on a PC through Vibepollo that use DualSense haptics play the same way. The Rumble feel choice is hidden for PlayStation streams while the XL is plugged in, because it does not apply.
- **Razer Kishi V3 Pro / Pro XL vibrate in DELOS on Linux (not verified on Linux hardware yet):** Plugged in by cable, these controllers now rumble in your games. The installer asks once to add the small device rule this needs. If the controller pauses after you change its own vibration strength, the rumble comes back when it wakes up.
- **Interface haptics on Linux (not verified on Linux hardware yet):** With a controller that can vibrate connected, it answers each action in its own way, the same in both hands, as on Android: a light tick when you move, a fuller click when you select, a soft one when you go back, a double tap on an error and a short sweep when you switch tabs. A wired Razer Kishi V3 Pro / Pro XL plays them as short clicks. Turn it off with Haptics in the side menu or Settings → Controls; the switch shows only while such a controller is connected.
- **DualSense haptics on Linux (not verified on Linux hardware yet):** A DualSense plugged in by cable plays a PC game's haptic effects on its own haptic motors when the PC sends them (Vibepollo), and the Haptic rumble feel turns ordinary rumble into haptic vibration, as on Android.
- **DELOS installer for Linux:** Download one file and double-click it: it offers the package that fits your system, installs it and can add DELOS to Steam with its artwork for Game Mode. Run it again to update or remove DELOS.
- **One Linux package for SteamOS and most systems:** The standard package brings its own video and encryption libraries, so it runs on the Steam Deck and other systems without missing libraries.
- **DELOS Pearl and DELOS Tide on Linux:** The upscaler, Sharpen only and frame generation now work in Linux streams too, in SDR and HDR, from Settings or the stream menu.
- **PlayStation internet play on Linux (not verified on a console yet):** Turn on Play over the internet to play your PS5 from anywhere through PSN. You sign in on Sony's page inside DELOS.
- **Removing DELOS on Linux signs it out of PSN:** The installer's remove option keeps your settings and paired consoles but deletes the PSN sign-in, so a reinstall asks you to sign in again for Play over the internet.
- **PlayStation streams wait in the background on Linux:** Minimise DELOS or stay in Steam's menu, and your PS5 session is kept for five minutes, so the game is back at once when you return.
- **Linux frame pacing:** Choose how DELOS presents frames in SDR streams; Lowest latency stays the default, with Balanced, Balanced with FPS limit, Smoothest video and Fast V-Sync too. PC streams can also use Phase lock once frame timing is on in Vibepollo.
- **Surround sound on Auto on Linux:** Auto asks the PC for 7.1 or 5.1 when your sound output has that many channels, and stereo otherwise. The setting and the statistics show what you get.
- **HDR only on HDR screens on Linux:** DELOS offers HDR only when your screen can show it, so an SDR monitor no longer gets an HDR stream it cannot show.
- **Stream statistics on Linux:** The new statistics work on Linux too, with the Compact notch over the game, and a PyroWave stream shows its decoding time.
- **Brightness, zoom and touch sensitivity on Linux:** On a built-in screen, such as the Steam Deck's, the stream menu's brightness slider sets the screen's brightness while you play. On touch screens you can pinch to zoom the picture of an SDR stream and set the touch sensitivity.
- **Diagnostic log saved to Downloads on Linux:** Share diagnostic log saves the log to your Downloads folder and opens the folder for you.
- **PlayStation internet play (not verified on a console yet):** Turn on Play over the internet in the PlayStation settings to play your PS5 from anywhere through PSN; both networks must allow a direct connection. On mobile data the stream keeps to a lower bitrate you can set, and an optional switch keeps a home stream going when Wi-Fi drops. (by [@Seth-0](https://github.com/Seth-0), [#193](https://github.com/DELOS-STREAM/DELOS-android/pull/193))
- **Internet play while pairing:** When you pair a PS5, tick Also play over the internet and the same Sony sign-in turns on internet play too, so you sign in only once.
- **Internet play at a glance:** With a PS5 paired, the PlayStation start screen shows under the greeting whether internet play is on, and where to turn it on when it is not.
- **Sign in to PSN once:** Turning Play over the internet off and on again no longer asks you to sign in. The sign-in stays on your device, encrypted, until you choose Sign out of PSN under the switch.
- **PlayStation automatic bitrate on mobile data:** A new switch lets the console adapt the bitrate on mobile data and hotspots while you keep a fixed bitrate at home. It never goes above your bitrate for metered networks.
- **Surround sound on Auto:** A new Auto choice for Surround sound streams 7.1 or 5.1 when your device can play it, such as a sound system or spatial audio, and stereo otherwise. The statistics show the sound you get.
- **DELOS Pearl upscaler:** The upscaler is now called DELOS Pearl, and its new Pearl mode replaces the old modes: it keeps edges, text and fine detail sharp while calming the blocks and noise of compression. Pearl and DELOS Tide get their own icons, and PyroWave streams keep the old upscaler for now.
- **Smoother DELOS Tide:** DELOS Tide now makes its extra frames between two real pictures instead of guessing ahead, so motion is much smoother for a slightly later picture. Fast camera turns and moving edges look cleaner too.
- **DELOS Tide beyond Snapdragon (not verified on such a device yet):** DELOS Tide now also works on devices with other graphics chips by working out the motion itself. If you have such a device, please tell us how it looks and runs.
- **Ambient mode:** The black bars around the game can show a soft background made from the game itself, blurred or glowing. Turn it on in Settings → Appearance or in the stream menu under More → Visuals.

### Changed
- **Faster HDR streams on Linux:** With DELOS Pearl and DELOS Tide off, each frame of an HDR stream is drawn about 2 ms sooner, because DELOS no longer prepares a copy that nothing uses.
- **Steam Deck trackpads on Linux:** The pointer moves smoothly and precisely, a firm press clicks as in Steam, and the left trackpad scrolls like a touch screen. In Game Mode the trackpads also work in DELOS itself.
- **DELOS Pearl and DELOS Tide only where they fit:** Settings now quickly tests your device's graphics chip and greys out DELOS Pearl or DELOS Tide when it can't keep up at your resolution and frame rate, and tells you why. DELOS Tide is also greyed out when the screen is too slow for extra frames, such as 60 fps on a 90 Hz screen. The test runs in the background right after start; each shows a yellow dot while it runs and then a green or red one, and the stream menu follows the same result. Unavailable settings are now shown fully grey.
- **Interface haptics with their own feel:** The handheld and your controllers now answer each action in its own way, the same in both hands: a short sharp tick when you move, a firm thunk when you select, a gentle low swell when you go back, a double buzz on an error and a rising sweep when you switch tabs. The feels are a bit stronger and clearly different from each other.
- **Tablet library layout:** On taller screens such as 4:3 tablets, the row of games now stays at the bottom of the screen and the game background grows to fill more of it, like on DELOS for Apple. ([#96](https://github.com/DELOS-STREAM/DELOS-android/issues/96), [#98](https://github.com/DELOS-STREAM/DELOS-android/issues/98))
- **Sharper default resolution on big screens:** Until you pick a resolution, tablets, TVs and computer monitors now stream at 1080p in their own shape. Phones and handhelds keep a lighter 720p size.
- **DELOS Pearl cleans compression ringing and flicker better:** Pearl now calms the ringing next to edges, keeps still parts of the picture steady from frame to frame, and with DELOS Tide on keeps fine detail across frames. A repeated frame shows the last picture again instead of being worked on twice.
- **Pearl's cleaner picture on Linux:** Linux streams get the same calmer edges, steadier still parts and kept detail with DELOS Tide, in SDR and HDR.
- **DELOS Pearl's new network, Nacre 1.2:** Pearl is now guided by Nacre 1.2, a refined version of our own small neural network. It sharpens edges a little less than before, with less halo around them, and keeps the fine texture of surfaces, on small and big screens alike.
- **Nacre on Linux:** DELOS Pearl on Linux is guided by Nacre 1.2 too, in SDR and HDR streams.
- **Even DELOS Tide frames on a slowing graphics chip:** When your device slows its graphics chip down during play, DELOS Tide shows its frames a moment later but evenly, instead of stuttering. A 60 fps game on a 120 Hz screen keeps its frames on time and never falls into that slower mode.
- **Lighter statistics:** The moving row of the Compact statistics now moves an even 30 times a second and rests in between instead of waking at every screen refresh, so watching the statistics takes less from your device while you play.
- **PlayStation bitrate unlock:** Unlock bitrate now goes up to 100 Mbit/s instead of 200, because a PS5 never sends more.
- **PlayStation resolution stays yours:** A PlayStation stream always keeps the resolution you picked instead of dropping to 720p after repeated connection drops.
- **No more "too heavy" message during a stream:** If your device drops frames with DELOS Pearl, supersampling or DELOS Tide, the help of those settings tells you afterwards what to lower.
- **DELOS Pearl and DELOS Tide together:** DELOS Tide runs more smoothly when Pearl supersamples the picture, and Pearl sharpens a little less on its own when a small stream plays on a small screen. Their help says plainly that both are made by the DELOS team.
- **Recently played on Android TV:** The DELOS row on the Android TV and Google TV home screen shows the last games you played on each PC, newest first, with their wide covers. Select one to start it.
- **Settings on the start screen:** Both sides of the start screen now have their own settings button, under your PCs or your consoles, and the side menu no longer has a settings item. These settings apply to every PC or every console.
- **PlayStation 4 and PlayStation 5:** PlayStation settings first ask which console, and each keeps its own settings; a PS4 only shows what it can stream. A PS4 is labelled PS4 on the start screen and has its own icon.
- **Stream statistics:** Full groups your readings around a frame-timing chart, and Compact is a slim notch at the top that keeps the key readings still and runs the rest past in a row you can swipe. Both stay visible in the stream menu where they fit and hide readings your stream cannot have.
- **Stream start:** The settings line in the tunnel now also says whether the stream is SDR or HDR.
- **Screenshot button:** It now sits just above the last tile of the stream menu and steps aside when something else needs the space.
- **Balanced and Smoothest video:** Balanced shows each new frame at the next screen refresh, so the picture reacts sooner. Smoothest video and Balanced with FPS limit no longer let a delay build up.
- **Android TV banner:** The DELOS tile on Android TV and NVIDIA Shield home screens shows the new artwork of the island at sunset.
- **Game trailers:** Games show only their Steam trailers, which start in the best quality and step down only if your connection cannot keep up.
- **Removing a PlayStation console:** Select Undo in the removal message to get your console back without pairing again.
- **TV remote:** The tutorial shows a remote control icon when you use a TV remote.
- **Xbox and other gamepads stay Xbox pads:** A gamepad that is not a PlayStation controller no longer sends its gyroscope by default, so the PC keeps its Xbox button prompts, sound and rumble. Turn on Settings → Controls → Gyroscope on other gamepads to use its gyroscope.
- **PlayStation frame pacing:** Phase lock is no longer offered for PlayStation streams, because a console cannot support it; if you had it chosen, the stream uses Lowest latency.

### Removed
- **Fewer stream notices:** DELOS no longer shows the note that the gamepad type may change because of motion sensor emulation.

### Fixed
- **PlayStation start without a black screen on Linux:** Starting a PS5 stream with HDR now goes straight from the PlayStation tab into the hyperspace tunnel, as on Android, instead of showing a black screen first.
- **Total latency in PlayStation streams on Linux:** The statistics now show the Total latency of a PS5 stream instead of a dash.
- **PSN sign-in in the Steam Deck's Game Mode:** Signing in to PSN to pair a PlayStation no longer ends on a black page. Sony's page now opens inside DELOS, and you can fill it in with the controller, the trackpads or the touch screen; the Steam keyboard comes up when you pick a text field. While Sony's page loads, DELOS shows its own loading screen on the PlayStation background instead of a blank page. Passkeys don't work there: choose Can't sign in with passkey to sign in with an e-mail or a QR code, or use your password. ([#37](https://github.com/DELOS-STREAM/DELOS-linux/issues/37))
- **DELOS Tide at 60 fps on a 90 Hz screen:** Tide no longer makes in-between frames that could never be shown in time, which made the picture stutter. A 60 fps game on a 90 Hz screen, such as the Steam Deck OLED's, now plays without them; 120 Hz and 30 fps games are unchanged.
- **DELOS Tide lighter when the stream is larger than the screen on Linux:** With a stream bigger than the window, such as 1080p on the Steam Deck, Tide now works at the window's size, which costs the graphics chip less.
- **HDR shortcut named right:** The stream menu's Send keys list now shows the HDR toggle as Win + Alt + B (HDR), which is what it sends, instead of ALT + B. ([#188](https://github.com/DELOS-STREAM/DELOS-android/issues/188))
- **Glow of focused buttons:** A focused pill-shaped button, such as Create profile or a dialog's buttons, now glows along its whole shape instead of showing a round blob in its middle.
- **Show hidden apps only where it helps:** The side menu no longer offers Show hidden apps on the start screen, where no games are shown. It appears once a PC's games are open and one of them is hidden.
- **Pressing a focused row:** The highlight around a focused settings row or list item now squeezes together with the row when you press it, instead of staying behind.
- **Tutorial on tall phones:** The "How do you play?" cards no longer cover Select and Skip the tutorial on phones with a long, narrow screen. The cards shrink a little when space is short, and the page keeps a clear gap above the buttons on every screen.
- **PlayStation bitrate on metered networks on Linux:** On a network your system marks as metered, a console stream now keeps to the bitrate for metered networks.
- **Cancelling a game start on Linux:** B while a game starts now stops the start at once, and the controller works in DELOS again right away.
- **HDR exit on the Steam Deck:** The glowing rings when you leave an HDR stream are smooth again, and no old picture flashes up as the stream closes.
- **DELOS for Linux on the Steam Deck:** After an update over an older version, streams start and the Deck's controls work again. When a library DELOS needs is missing, DELOS says so instead of freezing.
- **Linux streaming settings:** Full colour range and the PC resolution scale now reach the PC, View at top center places the picture, and turning off controller battery reports stops them.
- **Settings on Linux:** Switches that only work on Android phones and tablets, such as screen orientation and the Joy-Con fix, no longer show.
- **Debug info on Linux:** The first row now shows your Linux system and its release instead of Android, and Share diagnostic log says that it saves the log to your Downloads folder.
- **First stream on a new device:** A new install on a screen that is not 16:9, such as the Steam Deck's, now streams in the screen's own shape right away, instead of 16:9 at 1280 × 720.
- **PSN sign-in after pairing another account:** Pairing a PlayStation with a different PSN account now signs the old account out of PSN, so turning on internet play later never uses the old account.
- **Texts for every system:** Help texts that DELOS also shows on Linux no longer talk about Android: the mouse pointer setting is now called Local mouse pointer, and the language, clock, background and version texts speak of the system.
- **Settings lists at their ends:** Scrolling to the first or last row of any settings list now goes all the way, so the row and its glow are never half under the faded edge.
- **PC that no longer accepts this device:** When the PC refuses to start a game because it no longer knows this device's pairing, DELOS now says so and tells you to check the device in the host's web UI or pair again. ([#184](https://github.com/DELOS-STREAM/DELOS-android/issues/184))
- **Game info only opens on purpose:** Scrolling with a trackpad or mouse wheel over a game's cover no longer opens its game info; click the Game info label instead.
- **Full-screen viewer with a trackpad or mouse:** A trackpad swipe or a tilt of the mouse wheel now moves exactly one screenshot or video and stops at the first and last.
- **PlayStation sign-in:** Sony's sign-in page now fades in and out like the rest of DELOS instead of sliding in from the side.
- **PlayStation start:** The controller's B button cancels a PlayStation start again. Coming back to a stream after switching networks starts a fresh connection instead of dropping you to the console list.
- **Shorter diagnostic log for rumble:** Rumble no longer fills the diagnostic log, so the start of a stream stays in it.
- **Clipboard errors:** When sending or getting the clipboard fails, the message no longer shows technical details that could include the copied text. (Linux: by [@waspsoton](https://github.com/waspsoton), [#15](https://github.com/DELOS-STREAM/DELOS-linux/pull/15))
- **PlayStation sound setting:** Sound on this device no longer shows on devices that cannot take a USB controller, where it did nothing.
- **Controller after a game start:** When you cancel a start or come back from a stream and the game has moved in the row, the controller focus now lands on the screen instead of on nothing.
- **Mouse clicks from a controller:** A click held in mouse emulation is let go when the controller disconnects or mouse emulation is turned off, instead of staying pressed on the PC.
- **Total latency in the statistics:** The statistics now show the total latency plainly in every stream, including DELOS Tide's small delay, and the frame-time chart stays inside its box.
- **Sharpen only with DELOS Tide:** Turning the upscaler on or off in the stream menu while DELOS Tide is on now switches the sharpening at once.
- **DELOS Tide picture:** Characters the camera follows, the HUD and still objects no longer get dragged along with moving scenery. A 30 fps game that now and then misses a frame no longer makes the extra frames uneven.
- **Resolution on 16:10 screens:** On a Steam Deck or a 16:10 tablet the video resolution starts at the screen's own HD size, and the PlayStation settings offer the console's sizes instead of showing them as unavailable.
- **Quit confirmation:** Links that open a game without its title now show the name from the PC when available, or a generic confirmation.
- **Games started from a link:** A game started from a link or shortcut now opens with the DELOS tunnel instead of sliding in from the side.
- **Screenshots in HDR streams:** Taking a screenshot no longer fails in an HDR stream with sharpening or the upscaler on.
- **Switching the upscaler or frame generation:** Turning them on or off in the stream menu no longer makes the picture go black or flash for a moment.
- **Starting a game right after Quit game:** A game started while the previous one is still being quit waits until the quit is done, so the late quit can no longer close the new game. (by [@waspsoton](https://github.com/waspsoton))
- **Black stream:** A stream that connects but never shows a picture now ends after 10 seconds with a message instead of staying black. (by [@waspsoton](https://github.com/waspsoton))
- **Stream menu:** Keys and mouse buttons you hold when the stream menu opens are let go on the PC, so none stays stuck down. (by [@waspsoton](https://github.com/waspsoton))

## [1.6.3] - 2026-12-02
_Low-latency audio for TV boxes, the SteamGridDB key from your phone, update checks every time you open DELOS and a fast diagnostic log._

### Added
- **SteamGridDB key on a TV**: Scan a QR code with your phone and paste the key there instead of typing it on the TV (requested on Discord, [#157](https://github.com/DELOS-STREAM/DELOS-android/issues/157)).
- **Low-latency audio**: Turn it on in Audio settings if stereo sound lags behind the picture on a TV box connected over HDMI. Turn off System equalizer to use it; surround sound keeps normal playback. (based on [@olibols](https://github.com/olibols)'s Artemis pull request [#567](https://github.com/ClassicOldSong/moonlight-android/pull/567), [#161](https://github.com/DELOS-STREAM/DELOS-android/issues/161))

### Changed
- **Updates**: DELOS looks for a new version every time you open it and every 15 minutes while you are in its menus, not only once a day, so a new release shows up right away. It never checks during a stream.

### Fixed
- **Diagnostic log**: Preparing the log in Debug info could take minutes and look stuck on "Reading…", and Share did nothing in the meantime. It is now ready in a few seconds, a progress bar shows how far it is, and Share waits for it. (reported on Reddit by stratzilla)
- **Korean, Japanese and Chinese**: The streaming time under a game was cut off at the bottom. Its lines are now taller in these languages, so the whole text shows. (reported on Discord by LAMBO, [#164](https://github.com/DELOS-STREAM/DELOS-android/issues/164))

## [1.6.2] - 2026-12-02
_Starts again on Android 10 to 12._

### Fixed
- **Android 10 to 12**: DELOS closed right after its start screen on Android 10, 11 and 12. It opens again; the intro's wave effect needs Android 13, older devices show the intro without it. (reported on GitHub by [@KiriByte](https://github.com/KiriByte), [#160](https://github.com/DELOS-STREAM/DELOS-android/issues/160))

## [1.6.1] - 2026-12-01
_Your reports, fixed and polished._

### Added
- **Aspect ratio**: Pick the shape of your stream (16:9, 16:10, 21:9 and more). The resolution list then only shows sizes that fit it.

### Changed
- **Clearer settings help**: Every option now explains what it does and when to pick it, in all ten languages. ([#158](https://github.com/DELOS-STREAM/DELOS-android/issues/158))
- **TV remote buttons**: On a TV, the button hints show your remote's keys until you connect a controller. ([#151](https://github.com/DELOS-STREAM/DELOS-android/issues/151))
- **Small touches**: A Back hint in the library, units next to typed values (FPS, Mbps) and more room between tabs on TVs.

### Fixed
- **Stream menu on TVs**: Press Select + Start to open it, since the TV keeps the Guide button for itself. ([#154](https://github.com/DELOS-STREAM/DELOS-android/issues/154))
- **Touch at the bottom of the stream**: Taps near the bottom edge now reach your game. ([#159](https://github.com/DELOS-STREAM/DELOS-android/issues/159))
- **Ethernet**: TV boxes on a cable no longer show a crossed-out Wi-Fi icon. ([#156](https://github.com/DELOS-STREAM/DELOS-android/issues/156))
- **Android TV home screen**: The DELOS tile shows the DELOS banner instead of the old one. ([#155](https://github.com/DELOS-STREAM/DELOS-android/issues/155))
- **Library messages**: Clearer instructions when no PC is paired or the PC is offline. ([#106](https://github.com/DELOS-STREAM/DELOS-android/issues/106))

## [1.6.0] - 2026-11-30
_Android TV and Google TV: a smooth interface at 60 fps most of the time, a calmer TV look, a stream menu fitted to TVs, smoother 4K streams on MediaTek TVs and TV remote fixes._

### Changed
- **Smooth interface on TVs and TV boxes**: on a TV the library ran at a few frames per second. The library, game info, the menus, settings and loading a PC's library now run at 60 fps on the test TV. On Android TV and Google TV devices, menus and panels use dark plates instead of a live blur, soft glows, shadows and the focus sweep are left out, full-screen gradients and the background are drawn once and reused, and the game background changes without a cross-fade, with the neighbouring games' backgrounds prepared ahead. Everywhere, a screen where nothing moves no longer redraws, a focus move redraws only the covers that change, a key press asks the system for full speed, and artwork decodes at background priority.
- **TV look**: on a TV the background is a still Contour picture and only the palette can be changed; the background kind, the game background's blur and its opacity are fixed. Loading a PC's library and launching a game show one calm loader: a circle with an orbiting arc, the title and the connection status, on a dark shade of the palette.
- **TV remote Info key**: the Info key is left to the TV again (its picture and signal info) instead of opening the context menu.
- **Stream menu on TVs**: on a TV the stream menu leaves out what cannot work there: in More the touch rows (zoom, touch sensitivity, on-screen controls) and screen brightness; the More help no longer mentions them. The tiles and the More page are nearly solid, since a TV has no blur behind them, and soft shadows and glows are left out, so the menu and its More page move smoothly over a 4K stream. On every device the Upscaler and Frame generation tiles are left out where they cannot run (on a TV, and Frame generation in a PyroWave stream), and a device without a touchscreen hides the touch rows too.
- **PlayStation background on TVs**: on a TV the PlayStation background is still, like the PC one: its gradient, glows and two light lines without the dust. Switching between the PC and PlayStation tabs changes it at once instead of fading, so the switch stays smooth.

### Fixed
- **4K streams on MediaTek TVs**: the app asked a MediaTek decoder for its highest possible speed, which a TV's 4K decoder refused, so the stream ran without its low-latency settings and dropped about ten frames a second. The decoder is now asked for the stream's own frame rate. A decoder that refused every setting made the app retry forever and block the next stream; the attempts now end.
- **Focus ring on the start screen**: the gold ring between the PC and console circles jumped instead of gliding when you moved quickly, right after switching between the PC and PlayStation tabs, or while the circles were still rising. It now glides on every move and follows the circle while it moves.
- **No battery on TVs**: devices without a battery (TVs, TV boxes) showed an empty battery at 0 %. The indicator is now hidden there.
- **Joy-Con rumble on Switchroot**: on a Nintendo Switch running Switchroot (LineageOS), the system merges both Joy-Cons into one controller, which the 1.5.0 pair rule did not recognise, so a game that used mostly one motor still shook only one half. The merged controller now gets the stronger motor value on both halves too. Found, fixed and checked in games by [u/Ok_Sheepherder6658](https://www.reddit.com/user/Ok_Sheepherder6658/).
- **TV remotes that look like a joystick**: some Bluetooth TV remotes (for example TCL's) report a joystick for a single extra axis, so DELOS took them for a controller and ignored the TV remote keys: the remote could not open menus or finish the tutorial. A remote is now recognised by the missing stick. The red key now opens the side menu and the green key the right menu; on remotes whose menu key opens the TV's own menu (TCL), the blue key or holding OK opens the context menu.
- **TV remote in the tutorial**: the tutorial read a remote's keys before they became pad buttons, so the colour keys and holding OK did nothing in its lessons. It now gets them like the rest of the app.

## [1.5.0] - 2026-11-29
_Per-app settings for every stream setting, clearer and regrouped Settings, a tidier stream menu, interface haptics on controllers, and many fixes from community feedback._

### Added
- **Per-app settings for everything**: App settings now offer every setting of the Stream, Display, Audio and Controls tabs, with the same sections, order and rows as Settings; interface sounds and haptics, how the stream menu opens, the second-screen rows, "Use external display" and "Claim all USB devices" (they describe the device, not a game) stay app-wide. A stream-menu change (touch mode, on-screen controls, touch sensitivity, local cursor, statistics overlay, upscaler, frame generation, gyro smoothing, rumble feel and intensity) is now kept for the app that is running and shows as custom in its settings; main Settings stay as they were. On a PlayStation stream the statistics overlay is kept in the PlayStation settings. The Joy-Con fix switch now reaches the stream.
- **Stream menu categories**: More now opens category sub-pages ordered like Settings: Display, Controller, Input and PC on PC streams; Console, Display, Controller and Input on PlayStation. Empty categories stay hidden, and Back restores focus to the category or nested control that opened the page.
- **USB DualSense rumble as haptics**: on PC streams without native haptic waveforms, the Haptic rumble feel turns classic low/high motor rumble into left/right voice-coil waveforms on a wired DualSense, respecting rumble intensity and the USB haptics switch. Native PC haptics take over for the rest of the stream as soon as they arrive; PlayStation haptics, Bluetooth and other controllers keep their existing paths. With two wired DualSense controllers the first one owns the voice coils and the second keeps motor rumble, so each player feels their own rumble; a DualSense unplugged and plugged back in gets Haptic rumble again; and motors still running when Haptic takes over are stopped first, so they cannot keep going.
- **Interface haptics on controllers**: with interface haptics on, each interface cue (moving, selecting, going back, an error) now also gives a short pulse on every connected game controller that can vibrate (Android 12 or newer), besides the device's own vibration. Toasts and announcements stay silent as before. A USB controller that DELOS drives itself (Claim all USB devices, wired DualSense) is not reached.
- **Rumble on both Joy-Con halves**: when a left and a right Joy-Con play as one controller, each half now gets the stronger of the game's two motor values, so both hands feel the rumble; before, a game that used mostly one motor shook only one half. A single Joy-Con and other controllers are unchanged.
- **Swipe between PC and PlayStation**: on the start screen a finger can drag the PC and PlayStation pages sideways like the game info gallery. The pages follow the finger, the PlayStation background fades in with the drag and the colors and tab switch halfway; letting go settles on the nearer page, or on the one a quick flick points to. A row that scrolls sideways (more PCs than fit) keeps its own drag. L1, R1 and a tap on a tab work as before.
- **Picture scale on PlayStation streams**: the PlayStation stream menu's More page has a Video scale mode row (Fit, Fill, Stretch), under Display before Zoom. A change rescales the running picture at once and is saved for the next console stream.
- **Touch settings in Settings**: on a device with a touchscreen, Settings → Controls shows the touchscreen settings again: Mouse and touch has the touchscreen mode, trackpad and touch sensitivity, drag and drop and zoom memory, and a new On-screen controls section has the virtual gamepad options. Without a touchscreen (Android TV) these rows stay hidden, in Settings, search and App settings. A touchscreen mode picked in the stream menu now stays for the next streams; the separate "Remember mouse mode" switch is gone.
- **144, 165 and 240 FPS**: Video frame rate can offer 144, 165 and 240 FPS. Like 90 and 120, they appear above the screen's own refresh rate only with **Show all frame rates** on, so the switch now adds choices on 120 Hz screens too. A 144, 165 or 240 Hz screen keeps its own rate marked Native.

### Changed
- **Settings grouping**: all eight tabs now keep related settings together under localized sections, with rumble, motion, mouse, physical keyboard, on-screen keyboard, Send keys and clipboard separated in Controls and colors, backgrounds and interface options separated in Appearance. HDR sits in Stream → Video right under the codec (and PyroWave's color detail), Picture-in-Picture moves to Display → Displays, statistics controls share one section, and diagnostic tools sit together in About; PlayStation settings use the same headings with HDR under the codec on the Stream tab and observer PiP under Picture → Displays. Apart from the Video quality changes below, every setting keeps its name, key, default, stored value, dependency and visibility rules; Android is the grouping reference for the subsequent Apple port.
- **Video quality order**: Stream → Video quality starts with resolution, frame rate, bitrate and codec, then PyroWave's color detail, HDR (moved here from Display → Picture, also in App settings), Test link and Use recommended bitrate; the custom resolution, frame rate and bitrate follow in the same order, then the metered bitrate and the frame-rate switch. PyroWave's color row now shows only while PyroWave is the codec, in Settings and App settings. "Higher frame rates" is renamed **Show all frame rates**, and its description no longer speaks of 90 or 120 FPS only.

### Fixed
- **Focus rings enter with their controls**: the shared ring on PC and PlayStation start pages, settings lists, menus, profile choices and the full keyboard now follows the focused item's own entrance delay, fade and rise instead of appearing early. Settings rows bring in the whole control, including its focus plate; reduced motion adds no separate ring animation.
- **Circle labels**: the label under a focused circle on the start screen (PC and PlayStation), Devices and pairing sits further down, so the enlarged circle's ring no longer almost touches the text.
- **Console in use**: when the console refuses a stream because another device (PS Portal, the PS app or another DELOS) is using Remote Play, the error now says so and how to fix it. A crashed Remote Play and a Remote Play version DELOS does not support yet get their own explanation too (update the console's system software or DELOS).
- **Rumble intensity range**: rumble intensity now goes from 0 to 100 %; stronger settings could clip the motors and made the scale misleading.

## [1.4.1] - 2026-11-28
_Problem reports now include PlayStation streams, with the console's and the PSN account's details removed; broken pairing answers are refused; the second-screen stream page matches the stream menu._

### Fixed
- **PlayStation streams in problem reports**: the PlayStation stream wrote its messages (connection, reconnects, lost pictures, audio gaps, network test, background sessions) only to the system log, so a problem report from a console stream had nothing about it. They now go to the diagnostic log as well. Before anything is shared, the console's name, network address and MAC, its registration key and the PSN account ID are removed, the same way PC names and addresses are; the cleaning step did not know them before.
- **Broken registration answers refused**: when a console's answer during pairing carried a registration key, session key or MAC that was not valid hexadecimal text, DELOS read it as garbage bytes and stored the console anyway, so the console was in the list but its streams could not start. Pairing now stops with an error in that case, so it can be tried again.
- **Stream page on a second screen**: on dual-screen devices such as the AYN Thor, the stream page on the second screen still had the tiles of 1.3: no DELOS Tide tile, and on a PlayStation stream a Keyboard tile and Quit game. It now has the same tiles as the stream menu (on a PlayStation Brightness, Rest mode and the Create and microphone buttons under More) and a DELOS Tide page with the switch and 2×, 3× or 4×. Checked in the screen previews; not tested on a real dual-screen device.

## [1.4.0] - 2026-11-28
_PlayStation 5 streaming through Remote Play, DELOS Tide frame generation (beta), wired DualSense haptics and adaptive triggers, a new intro and tutorial, and a sound set made for DELOS._

### Added
- **PlayStation Remote Play** ([#25](https://github.com/DELOS-STREAM/DELOS-android/issues/25)): DELOS streams a PlayStation 5 on the home network. A new PC | PlayStation switch on the start screen opens the PlayStation side with its own blue look; pairing finds the console, signs in to PlayStation Network for the account and takes the 8-digit PIN the console shows. Tested on the AYN Odin with a PS5; a PS4 and play over the internet are not tested.
- **PlayStation streams**: a console stream runs in the same stream screen as a PC game, with HEVC up to 1080p at 60 fps, HDR where the display supports it, the upscaler, the statistics overlay and the stream menu (Brightness instead of Bitrate, Rest mode instead of Quit, Create on the More page). DELOS wakes a console from rest mode, finds it again when its address changed, and opens a new session by itself after ten seconds of silence.
- **Back into the stream** ([#121](https://github.com/DELOS-STREAM/DELOS-android/issues/121)): leaving a PlayStation stream for the home screen or another app keeps the session for five minutes. Opening DELOS again returns straight into the stream, without waking the console or the launch tunnel.
- **PlayStation settings**: PlayStation streams have settings of their own, so PC settings stay as they are: resolution, frame rate, codec, upscaler, audio buffer and more. The bitrate is automatic by default; a fixed bitrate goes from 2 to 50 Mbit/s, or to 200 Mbit/s once unlocked, on a slider coloured green, orange and red for the chosen resolution. Upscaler, supersampling and frame generation changed in the stream menu are kept for the next console stream.
- **PlayStation controls on a handheld**: with a controller that is not a PlayStation one, Select is the touchpad click and holding Back on the AYN Odin is Create; fingers on the screen act as the touchpad, which a setting turns off. Gyro aiming adds the device's turn to the right stick, always or while L2 is held, with a sensitivity for each axis; the stream menu's More page switches it and sets the sensitivities. The on-screen controls show a DualSense layout on a console stream.
- **Microphone on PlayStation** ([#124](https://github.com/DELOS-STREAM/DELOS-android/issues/124)): a PlayStation setting sends the device's microphone to the console for voice chat, after Android's microphone permission. The stream menu's More page mutes it.
- **Wired DualSense** ([#125](https://github.com/DELOS-STREAM/DELOS-android/issues/125)): a DualSense on USB plays haptics and adaptive trigger effects in PC and PlayStation streams. Android asks for the USB permission once and keeps it when "Always" is chosen; a switch in the PC and PlayStation settings turns this off, and another keeps the stream's sound on the device instead of the controller. DualSense speaker sound is not available over Remote Play.
- **Native DualSense haptics from Vibepollo** ([#139](https://github.com/DELOS-STREAM/DELOS-android/issues/139)): with a wired DualSense and a Vibepollo host that has the "DualSense USB audio and haptics" component installed, the game's own haptic waveform reaches the controller, as on a PlayStation, instead of plain rumble. Other hosts and controllers keep rumble. Tested in Returnal on the AYN Odin.
- **DualSense volume**: a wired DualSense's media volume is set to its maximum when DELOS starts, so its haptics and speaker are not left too weak by a low controller volume; DELOS's own level matching then sets the loudness.
- **Volume dial and DualSense level matching** ([#125](https://github.com/DELOS-STREAM/DELOS-android/issues/125)): hardware volume keys show a glass dial below the centre of the screen, with a spring-animated gold ring, output icon and 0–100% readout, instead of Android’s panel. With a USB DualSense, stream audio, interface sounds and the intro use automatic software level matching without changing the controller’s haptics. Overview trailers remain outside this audio path.
- **DELOS Tide frame generation (beta)**: between two pictures of the game DELOS shows generated ones, 2×, 3× or 4×, in PC and PlayStation streams, SDR and HDR. It is set in Settings, per game and on its own tile in the stream menu, and the statistics show the game's and the generated frame rate. It needs a graphics driver with frame extrapolation (Snapdragon) and can show warping on fast camera turns.
- **Beta label**: DELOS Tide and the upscaler carry a BETA badge in Settings and on their stream menu pages, in place of the earlier Experimental badge on DELOS Tide. Both work, but their picture and performance still depend on the device and the game.
- **Intro and controls tutorial**: the first launch opens with a short intro with its own sound: glowing dust gathers into the DELOS logo on black, bursts in a shockwave that opens the animated background, then "Your island. Your gateway to the world of gaming." Then you pick controller or touch and learn the controls in three short chapters (getting around, playing, PlayStation), each lesson on the real menus and waiting for the real button or gesture. It ends with "Let's start" to pair your first device; Settings › About › Replay the welcome plays it all again. Existing users see it once after updating.
- **Interface sounds**: DELOS has its own sound set of water drops and bubbles, made for it with the Csound synthesis system. Every action has its sound: moving, choosing, going back, opening, errors, switches, slider steps, tabs, tutorial lessons, undo and stream screenshots. New sounds also play when the context menu opens and closes, for info, warning and success messages, when a controller connects or disconnects, and when a stream starts or ends. Each sound has four slightly different versions picked at random, so repeated moves do not sound mechanical, and all sounds are matched to the same loudness.
- **Windows Back shortcuts**: an optional Controls setting makes a Back tap send Guide for Game Bar and a short hold (0.3 s) open Task View with Win+Tab. Guide still opens the stream menu on a tap and stays pressed on the PC while held; PlayStation streams keep their existing controls. The controller tutorial includes the same saved switch and adapts its Guide lessons when it is enabled.
- **Art for host utilities**: Desktop, Virtual Display, Remote Input, Remote Monitor, Steam Big Picture, Terminate, Resume, Disconnect, Playnite and Xbox entries of Sunshine, Apollo, Vibepollo, Vibeshine and their forks get DELOS's own bundled art. They are recognised by the host's fixed identifier or exact name and are never looked up online, so a utility no longer gets a random game's cover.
- **Network signal warning**: on a phone or tablet with a SIM, the status bar shows the cellular signal in four bars with the network's name (5G, LTE) left of Wi-Fi. When a stream would run over a weak signal (two bars or fewer) or there is no signal, or when the Wi-Fi link is unstable, a short line under the status bar says so and what to do; it goes away by itself when the connection is fine again. Devices without a modem, such as the AYN Odin, show no cellular bars. Not verified on real hardware yet: the cellular part needs a device with a SIM. (original idea and code by [@xoniq](https://github.com/xoniq), finished by [@Meitoncz](https://github.com/Meitoncz), [#134](https://github.com/DELOS-STREAM/DELOS-android/pull/134))
- **Stream screenshots**: the stream menu has a camera button at its top right; it saves a PNG of the game picture in Pictures/DELOS, without the menu or statistics. Pressing it sends a gentle wave from the button over the picture with a short flash and a few sparks, and the button turns into a check reading "Saved" once the picture is written. An HDR picture is converted to an ordinary image with its highlights softened, so it does not look washed out. Android's own screenshots still capture everything as before. (original idea and code by [@xoniq](https://github.com/xoniq), finished by [@Meitoncz](https://github.com/Meitoncz), [#136](https://github.com/DELOS-STREAM/DELOS-android/pull/136))
- **Android TV remotes**: on an Android TV or Google TV, a TV remote now operates DELOS without a controller or touch. Menu and Info open the context menu, Play/Pause is the right menu button, Channel or Page Up/Down step through the tabs, and the yellow and blue keys act as Y and X. On a remote without a Menu key, holding OK opens the context menu, and the tabs of the settings screens can be reached with the D-pad. The contributor reported remote navigation working on a RayNeo Pocket TV Pro (Android TV 14). Other devices are not affected. (by [@xoniq](https://github.com/xoniq), [#130](https://github.com/DELOS-STREAM/DELOS-android/pull/130))
- **Lighter look on Android TV**: the first profile created on an Android TV starts with the still background, no hero blur and reduced motion, because TV hardware is usually slower than a handheld. Every option can be turned back on in Settings → Appearance, and profiles that already exist keep their look. (by [@xoniq](https://github.com/xoniq), [#130](https://github.com/DELOS-STREAM/DELOS-android/pull/130))

### Changed
- **Stream menu**: the PC stream menu has a Frame generation tile; Brightness moved to the More page. Help texts in settings and in the stream menu can be scrolled with a finger and travel on after a pause.
- **Focus plate in settings**: the plate behind the focused settings row is frosted glass that blurs the background, like the top bar.
- **Stream end message**: the message after a stream that ended by itself names the PC or console.
- **Statistics colors**: high network delay, packet loss and low frame rates now color their numbers, in the compact statistics line and in the full statistics panel. The compact line stays at the top center, both keep their border. (original idea and code by [@xoniq](https://github.com/xoniq), finished by [@Meitoncz](https://github.com/Meitoncz), [#135](https://github.com/DELOS-STREAM/DELOS-android/pull/135))

### Fixed
- **Controller input on an external TV**: the handheld keeps input focus while the TV shows the stream and its menu. The same input route sends controller buttons and sticks to the host when the menu is closed and handles them locally when it is open. Not verified on real hardware yet.
- **Back on the PC dashboard**: Back on a PC's dashboard returns to the start screen.
- **Covers on wide, low screens**: home covers keep their 2:3 shape on wide stages lower than 1080.
- **Metadata pill**: the metadata pill no longer flashes when DELOS starts.
- **Double interface sounds**: in the stream menu, the keyboard over the stream and the trailer player, Android's own click played together with the DELOS sound. Only the DELOS sound plays now, and a sound in the stream menu is no longer cut short after the menu was opened again.
- **Smoother stream menu**: the focus ring's glow and the tiles' shadows were blurred again for every frame, and each focus move waited for its sound to start. Both are fixed: on the AYN Odin over a PlayStation stream the menu skips about a third as many screen refreshes while the focus moves. The menu still draws 60 frames a second over a stream.
- **One player per DualSense**: a DualSense that DELOS drives over USB no longer also appears as a second controller through Android, so Steam and games see a single DualSense.
- **PlayStation controllers in firmware copies**: controllers whose name says DualSense or DualShock but that report another maker, such as the built-in pad of some handhelds, get the PlayStation layout and glyphs.
- **Back from a TV stream**: leaving a stream shown on an external TV returns to DELOS on the handheld at once, without the window sliding in from the side.
- **Back from Settings on the PlayStation side**: Settings opened from the start screen's side menu return to the start screen, PC or PlayStation side, instead of a PC dashboard.

## [1.3.3] - 2026-11-24
_Virtual displays set up on the host work again with Vibepollo and Vibeshine._

### Fixed
- **Virtual display on Vibepollo and Vibeshine**: with "Use Virtual Display" off, DELOS told the host to stream the physical display, which overrode a host set to always stream on a virtual display, so games opened on the main monitor. DELOS now only asks for a virtual display when the switch is on and otherwise leaves the choice to the host. Checked against the Vibepollo and Vibeshine source; not yet tested on a Vibeshine host (reported by Reddit users).

## [1.3.2] - 2026-11-21
_A clearer update card that opens straight from Check now. 1.3.1 was skipped: its tag points at a commit that was never released._

### Changed
- **Update card**: the offer of a new version sits in the centre of the screen, wider, with a deep shadow and over a blur of what lies behind it, like the problem report card. Both cards slightly dim the screen behind them and lose the A and B icons on their buttons.
- **Check now**: when it finds a new version, the update card opens at once over Settings instead of waiting until you return to the home screen.

### Fixed
- **Update and problem cards** keep the D-pad on their buttons; before, a press could move the focus to the screen behind them.
- **Update card** shows the release's italic summary line without its Markdown underscores.

## [1.3.0] - 2026-11-21
_Game info with Steam trailers and a screenshot viewer, Phase lock frame pacing, a smoother interface on Android handhelds, and mouse, trackpad and keyboard everywhere._

### Added
- **Game info** ([#107](https://github.com/DELOS-STREAM/DELOS-android/issues/107)): press Down on a game (or swipe its cover up, tap the "Game info" chip, or scroll down over it with a mouse or trackpad) and the dashboard continues into a page about the game. The cover flies into the header next to the title, the critic and player ratings, the age rating, Play, App settings and your streaming time; below follow the summary and story, screenshots and trailers, details, links and similar games. The background blurs deeper as you scroll, and Back, Up or pulling the page down returns to the dashboard. The data and pictures load from IGDB and Steam, which see your IP address.
- **Steam trailers and screenshots** ([#112](https://github.com/DELOS-STREAM/DELOS-android/issues/112), [#117](https://github.com/DELOS-STREAM/DELOS-android/issues/117)): when a game is on Steam, its trailers play inside the app without ads and start at once, and its full-size screenshots replace IGDB's. Every trailer gets its own preview frame in the carousel. Games without Steam media fall back to YouTube and IGDB; nothing opens a browser or the YouTube app.
- **Screenshot and trailer viewer** ([#110](https://github.com/DELOS-STREAM/DELOS-android/issues/110)): a full-screen viewer with a glass dock: timeline, play/pause, 5 s back and forward, previous/next, sound and volume; on a screenshot, page dots. Swipe sideways with a finger or two fingers on a trackpad and the next item slides in; double-tap the left or right side to skip 5 s; L1/R1 browse with a controller. A tap shows or hides the dock, which hides by itself after 3 s while a video plays.
- **Phase lock** frame pacing ([#115](https://github.com/DELOS-STREAM/DELOS-android/issues/115)): each new frame is shown at the last moment that still makes the next screen refresh, so a frame that arrives a little late is not pushed a whole refresh back. It is listed first in frame pacing (hidden for PyroWave). Not yet measured on a device.
- **Side menu** ([#98](https://github.com/DELOS-STREAM/DELOS-android/issues/98)): its header shows the connected PC with a live status dot (online, streaming, connecting, asleep, offline) and a card with your total streaming time and your last stream.
- **Mouse and trackpad** across the app: hovering focuses an item without scrolling the page, a right click (or two-finger click) opens the item's menu, and the wheel scrolls lists and the library row.
- **Hardware keyboard**: every action has a key (arrows, Enter, Esc, Tab for the side menu, O for the menu, F for filter and search, [ and ] for tabs), shown in the hint bar.
- **Settings**: In Settings and the per-app settings, the right menu button (Start) on a choice or slider opens the full list of values or the slider, so a controller sees every option at once.

### Changed
- **Library filter**: each row (genres, themes, HDR…) takes several values at once. The library changes only when you confirm with "Show N apps", which counts the matching games as you pick.
- **Touch**: a tap on a cover only selects it and shows its background and info; a tap on the selected cover starts the game, so looking at a game never launches it by accident.
- **Navigation**: moving up or down goes to the first item of the next row and back to the item you came from. Focus rings and glows no longer touch the neighbouring item; spacing widened on many screens.
- **Glass**: see-through panels, badges and pills blur what lies behind them. Inside game info they are tinted instead, because the background there is blurred already and per-panel blur cost smoothness.
- **Press animation**: Buttons, covers and rows share one press animation that starts the moment you touch them.
- **Settings presentation**: Frame pacing and codec lists show the familiar choices first; the problem report card is centred and wider; the GPU impact chip shows a chip icon again.

### Fixed
- **Smoother interface** ([#113](https://github.com/DELOS-STREAM/DELOS-android/issues/113)): game info no longer blurs each panel separately over its animated background, and scrolling, focus moves and Settings do less work per frame. Measured on the AYN Odin 2: about 2 % stuttering frames instead of 15 %, with quieter fans.
- **SGSR 2** uses the previous frames again on moving pictures; before, a bug made it upscale most frames on their own. On the Odin no artifacts were seen; the gain in detail was not measured.
- **Cover gestures**: A cover swiped up is no longer cut off at the top and follows the finger; pulling game info down to close no longer makes the cover jump ([#109](https://github.com/DELOS-STREAM/DELOS-android/issues/109)).
- **Back navigation**: Back closes an open menu before the game info page behind it, and the side menu no longer opens over game info or the viewer.
- **Game info spacing**: Tags, age badges and links that wrap to a new line in game info keep their spacing ([#111](https://github.com/DELOS-STREAM/DELOS-android/issues/111)).

## [1.2.0] - 2026-11-17
_Touch everywhere, the last input decides the hints, new controller glyphs, Guide and Back for the stream menu, anchored on-screen controls; the project moves to the DELOS-STREAM organization._

### Added
- **Button hints** use the approved complete Xbox, DualSense, DualShock 4 and Joy-Con font glyphs, including menu buttons, shoulders, triggers, sticks, D-pad and Guide. Nintendo physical confirm/back stays south/east (B/A); unknown pads keep their existing labels. The fonts also include keyboard, mouse and trackpad symbols, used by the keyboard and mouse hints. No extra disc is drawn around a complete cap. Physical controller verification is pending ([#100](https://github.com/DELOS-STREAM/DELOS-android/issues/100)).
- **Touch** (issue [#92](https://github.com/DELOS-STREAM/DELOS-android/issues/92)): every choice row now has an option list: a card at the row with the current value checked and focused, a long list scrolls, a tap beside it closes it. It replaces the context menu of the first version. This covers all Settings tabs, the per-app settings, the side menu's Theme and Background, Debug info and the stream menu's Mode, Supersampling quality and Touchscreen mode; rows that were only toggles in disguise (Theme, Animations, Companion dimming, Default PC, Statistics position, the display rows) have one too.
- **Touch**: a tap on the focused slider row opens a popup with a ◀ and a ▶ button (hold to repeat, faster the longer it is held), the slider, and the value as a number to tap and type with the on-screen keyboard (the bitrate in Mbit/s); the value is validated, rounded to the slider's grid and clamped to its range. It works on every slider, also the stream menu's. The controller is unchanged. Covered by unit tests; tested on the AYN Odin 2 Portal Max (Android 13).
- **Touch**: the launch scene and the stream's loader have a small Cancel pill at the bottom, and every touch on them is blocked, so nothing underneath reacts.
- **Touch**: a swipe in from the left edge opens the side menu on the screens that have it; the panel, the scrim and the blur follow the finger (pulled past fully open the panel moves a little further, damped), and on release it opens past 40 % of its width or with a fast swipe, else it springs back. A swipe to the left on the open menu closes it the same way. With reduced motion the panel does not follow and a long enough swipe toggles it. With Android's gesture navigation a 200 dp band in the middle of the left edge is kept from Back for it; with 3-button navigation the whole edge works. The decisions are covered by unit tests; tested on the AYN Odin 2 Portal Max (Android 13).
- **On-screen controls opacity** ([#92](https://github.com/DELOS-STREAM/DELOS-android/issues/92), [#101](https://github.com/DELOS-STREAM/DELOS-android/issues/101)): a slider in Settings → Controls (on devices with a touchscreen) and on the stream menu's More page, where it changes the running on-screen controls at once. Both set the same value of the profile. Covered by unit tests; tested on the AYN Odin 2 Portal Max (Android 13).
- **Input hints**: The last input is the current input ([#103](https://github.com/DELOS-STREAM/DELOS-android/issues/103)): a touch, a mouse, a keyboard key or a controller's button or stick decides what the hints show, also with a controller connected (connecting or disconnecting a pad only changes which glyphs a controller gets; unplugging it brings back what was used before). With touch the hint bar and the stream menu keep only the main action with a tap symbol, with a mouse the same with the font's left-click cap, with a keyboard the font's Return, Esc and arrow key caps. Pills that a finger presses keep working, and their button glyph shows only for an input that has that button; the toast's Y only for a controller. The Cancel pill of the launch, the stream's loader and the portal (link test, waking a PC) shows while a finger, a mouse or a keyboard is the input and gives way with a controller, with a fade, a slight scale and slide (only a fade with reduced motion); the portal no longer needs a first tap to offer it. Covered by unit tests with event sequences; tested on the AYN Odin 2 Portal Max (Android 13).
- **Library filter**: Touch, mouse and keyboard: the library's Filter stays in the hint bar as a pill without a glyph, and a tap on it opens the filters like Y ([#103](https://github.com/DELOS-STREAM/DELOS-android/issues/103)); with a controller it is the Y hint again. Covered by a unit test; tested on the AYN Odin 2 Portal Max (Android 13).
- **Back button**: Touch, mouse and keyboard: a round back button at the left of the status bar, before DELOS, on every screen that can go back ([#103](https://github.com/DELOS-STREAM/DELOS-android/issues/103)). It does what B does and gives way with a controller, the brand gliding with it. Covered by a unit test; tested on the AYN Odin 2 Portal Max (Android 13).

### Changed
- **Project organization**: The project moved to the [DELOS-STREAM](https://github.com/DELOS-STREAM) organization and the repository is now `DELOS-STREAM/DELOS-android` ([#99](https://github.com/DELOS-STREAM/DELOS-android/issues/99)). The update check, About, the reports and every link point there; the old addresses redirect, so 1.0.0 and 1.1.0 still find this update.
- **Stream menu**: Guide/Home and Back during a stream ([#102](https://github.com/DELOS-STREAM/DELOS-android/issues/102)): a tap of the controller's Guide/Home button or of the device's built-in Back button opens the stream menu and sends nothing to the PC; a hold of half a second sends Guide to the PC (Steam overlay, Game Bar), pressed while the button is still held. L3 + R3 no longer opens the stream menu by default: your own stream menu buttons (Settings → Controls) stay, are none by default, keep a combination you recorded, and can be cleared (Not set). The Hold Back for Guide setting of 1.1.0 is removed, as a hold is now always Guide (a tap of Back no longer sends Back to the PC). Covered by unit tests; tested on the AYN Odin 2 Portal Max (Android 13).
- **Touch** (issue [#92](https://github.com/DELOS-STREAM/DELOS-android/issues/92)): the option list and the slider popup of settings rows are now the stream menu's popover card with its caret, grown out of the tapped row: vertically centred on it (never closer than 24 to the screen's edges), growing out of its caret to the right (the caret on the card's left edge, pointing into the row at its right part, left of the value; it flips to the left only when the right has no room), with the shell's real background blur under the card (the stream menu has no blur source and keeps the translucent glass), opening and closing like the stream menu's popover, without dimming. The slider popup is twice as wide with large touch targets: ◀ ▶ buttons of 96, a value field 88 high with its unit, a 96 high track. The controller is unchanged. Tested on the AYN Odin 2 Portal Max (Android 13).
- **Glass caret**: One caret for every glass card that points at something (the dashboard's context menu, the settings popover, the stream menu's popover, all four sides): the average of the two carets that were used (60 wide, 24 high, a slightly rounded base and tip), drawn by one function.

### Fixed
- **Touch context menus**: A long press on a cover of the library (and on any element with a context menu: PC circles, unpaired PCs, customized settings rows) opens its context menu by touch. It never worked: only a tap was handled, the menu opened by Start or X only (not a regression of the touch pull request). A tap is unchanged. Covered by a unit test; tested on the AYN Odin 2 Portal Max (Android 13).
- **Touch** on settings rows ([#92](https://github.com/DELOS-STREAM/DELOS-android/issues/92)): a first tap focuses a row and shows its help, a tap on the focused row changes it; the switch and a choice's arrows take their own taps (◀ goes back), and a focused choice row with several values lists them to pick from. Keys and the gamepad are unchanged. Tested by touch on a Galaxy Tab S9+ (Android 16). (by [@Mimir-apk](https://github.com/Mimir-apk), [#93](https://github.com/DELOS-STREAM/DELOS-android/pull/93))
- **Cancellation**: The link test (and waking a PC) can be cancelled by touch: a tap shows a Cancel button, and taps no longer reach the screen underneath. The link test was tested on a Galaxy Tab S9+ (Android 16); waking a PC was not tested. (by [@Mimir-apk](https://github.com/Mimir-apk), [#93](https://github.com/DELOS-STREAM/DELOS-android/pull/93))
- **In-app updates**: The update card no longer stays on Installing until the app restarts when Android's install prompt cannot be shown; the install ends as failed. Covered by a unit test; not reproduced on a device. (by [@Mimir-apk](https://github.com/Mimir-apk), [#93](https://github.com/DELOS-STREAM/DELOS-android/pull/93))
- **Launch cancellation**: Starting a game can be cancelled at any moment, by B and by touch, in every phase of the loader: before, B did nothing once the stream window had opened (and the first phase lasts under a second). Cancelling ends only the connection attempt and returns to the library; the game on the PC keeps running. Covered by unit tests; tested on the AYN Odin 2 Portal Max (Android 13).
- **Stream menu**: The stream menu's swipe up no longer starts at the very edge of the screen, where Android's gesture bar takes it: it starts in the bottom 18 % of the screen above the system's gesture strip. A tap outside the stream menu (above or beside the tiles) closes it; it never quits or disconnects and the tap does not reach the game.
- **On-screen controls**: Back, Guide, Start and the trackpad are centred again. An old layout that only repeated a default (stored by an earlier version, or by Artemis before it, for the screen size of that time) kept them left of the centre; it is dropped, and a layout saved by earlier versions is converted once. Layouts are now the same on every resolution and screen shape: only the controls you changed are stored, each against its side of the screen (the left edge, the right edge or, for the middle controls, the centre) in units of the screen's height, and the default layout is never stored. The controls are also laid out on the area they are drawn in rather than on the display size Android reports ([#101](https://github.com/DELOS-STREAM/DELOS-android/issues/101)).

### Removed
- **Guide shortcut**: The **Hold Back for Guide** setting of 1.1.0: a hold of Back (or of Guide) now always sends Guide, and a tap opens the stream menu ([#102](https://github.com/DELOS-STREAM/DELOS-android/issues/102)).
- **L3 + R3** as the default stream-menu buttons: the combination is empty by default and stays recordable in Settings → Controls (a recorded one, L3 + R3 included, is kept) ([#102](https://github.com/DELOS-STREAM/DELOS-android/issues/102)).

## [1.1.0] - 2026-11-16
_Hold Back for Guide and updated libraries._

### Added
- **Guide shortcut**: Hold Back for Guide (Settings → Controls, off by default): holding a gamepad's Back button for half a second sends Guide (the Xbox button) to the PC, for handhelds without a Guide button; a short press still sends Back, on release. Requested on Reddit ([#90](https://github.com/DELOS-STREAM/DELOS-android/issues/90)); tested in a stream on the AYN Odin 2 Portal Max.

### Security
- **Libraries** updated: BouncyCastle 1.87 (fixes in certificate and key parsing), OkHttp 5.5.1, jmDNS 3.6.5, Gson 2.15.0, Haze 2.1.0, and the build tool Gradle 9.9.1.

## [1.0.0] - 2026-11-16
_The first public release: console-style streaming client for Android handhelds with in-app updates and report upload._

Everything listed under 0.1.0 to 0.15.0 below is part of this release; this section lists what is new since 0.15.0.

### Added
- **In-app updates**: Delos checks the latest GitHub release once a day (Settings → About → Check for updates, on by default; Check now asks at once), shows a card on the start and home screens with the release notes, and on Update downloads the APK, checks its SHA-256 against the release's `SHA256SUMS.txt` and hands it to Android's installer. Nothing is installed without your yes and Android's prompt; Later hides the offer for 3 days. Not verified on a device.
- **Problem reports** with the log attached: in a build that has the Delos report service (`DELOS_REPORTS_URL`), "Report this problem" (the card, and a new "Report a problem" row in Debug info) uploads the cleaned log to a small Cloudflare Worker (`tools/report-worker/`) that keeps it for 30 days behind a link, and opens the GitHub draft with that link in it. "Save the log to Downloads instead" keeps the earlier behavior, and a failed upload falls back to it with a toast that names the reason. Nothing is sent before the user chooses. The service runs on Cloudflare; on 2026-11-16 a report from the AYN Odin 2 Portal Max uploaded its log and opened the GitHub draft with the link.

### Changed
- **Default appearance**: A new installation starts with the look chosen for DELOS: the Delos palette, the dark theme (also when the system is light), the Contour background, game colors and game backgrounds on (blur 5, opacity 80 %) and the interface at 100 %. Existing settings are kept.

### Security
- **Updater security**: The updater contacts only `api.github.com` (and the GitHub download host after you press Update), over HTTPS with redirects checked and a 250 MB limit; the downloaded file is deleted unless its SHA-256 matches the published checksum. See [docs/UPDATES.md](docs/UPDATES.md).
- **Report privacy**: A report log is cleaned twice before it is stored: on the device by the scrubber, and by the report service, which repeats the pattern rules (addresses, e-mail addresses, URL queries, ids, keys, tokens) and says how many matches it still changed. Anyone who has the link can read the log for 30 days; the service holds no credentials and keeps no address.

## [0.15.0] - 2026-11-15
_Streaming time, stream encryption readout, security hardening, updated delos-common-c._

### Added
- **Streaming time**: Delos counts how long each app was streamed, per profile and PC, and shows the total and when it was last streamed on the home screen ("0 hours" and "Never" before the first stream).
- **Stream encryption readout**: Debug info shows what the last stream encrypted (video, audio, control), and the full statistics panel has an "Encryption" row. It reports what the PC negotiated; nothing is enforced.
- **Library licenses**: The license texts of the bundled libraries are packaged in the APK. The app does not display them yet.

### Changed
- **Launch tunnel**: The launch tunnel weights the palette colors: the main color is stronger (×1.5), the second color stronger (×1.3) and the third color weaker (×0.5).
- **Text overflow**: Text that does not fit on one line (context menu titles and items, row values, app names) scrolls with a fading edge while it is focused instead of being cut off.
- **Translations**: The stream start warnings (HDR10, HEVC, AV1, PyroWave), the connection messages of a stream start, the mouse emulation and custom key messages and the service labels are translated into the ten languages; they were English only.

### Removed
- **Root build variant**: The unused "root" build variant with its input capture helper. It was never part of a build.

### Fixed
- **Stream cancellation**: Leaving a stream while it is still connecting (Home, lock, a lost surface) stops the connection; before, the next start could fail with "stream operation still running". Not verified on a device.
- **SteamGridDB**: A reply from SteamGridDB that is not its JSON (a Wi-Fi sign-in page, a maintenance page) no longer crashes the app while the library is open; it shows a message.
- **Stream profiles** are saved atomically: an interrupted save no longer loses every stream profile.
- **Stream callbacks**: A stream that starts before the previous one is fully closed keeps its back, menu and keyboard callbacks.
- **External display**: The control screen of an external-display stream no longer repeats its "no stream" message every 500 ms after it closed.
- **PyroWave**: a crash at the end of a 10-bit/HDR stream or on an HDR switch. Not verified on a device.
- **PyroWave**: release builds no longer send the stack-dump signal to a stalled video thread, which could deadlock it.
- **Native code**: failed allocations, thread attaches and lookups are handled instead of crashing the process. Not verified on a device.
- **SteamGridDB**: Release builds keep the class the SteamGridDB match file is read into; code shrinking could drop its fields.
- **Controllers**: A USB Xbox controller announces its buttons to the PC, and an Xbox One controller no longer reports the guide button as held until it is pressed once.
- **IPv6 addresses**: Adding a PC by an IPv6 address typed without brackets (`2001:db8::1`) uses the whole address instead of reading its last group as the port.
- **App list**: The app list of a PC appears with its first answer instead of one poll later.
- **Problem reports**: "Report this problem" opens the report form made for the app, which asks only for what the app cannot fill in.

### Security
- **External launches**: A launch from outside Delos (a shortcut made by another app, an intent of another app, an opened `.art` file) asks before it starts a game, opens a PC or sends Wake-on-LAN, like `art://launch` links. Launches that Delos makes itself are signed and start without a prompt.
- **Backup exclusions**: The pairing key, the client certificate and id, the PC database and the diagnostic logs are excluded from cloud backup and device-to-device transfer. A restored or transferred installation pairs with its PCs again.
- **Certificate pinning**: A paired PC is accepted only with its pinned certificate; a certificate that the system trusts no longer passes as well.
- **PC identity**: An unverified HTTP reply of a paired PC no longer changes its stored name, addresses or MAC address.
- **Host identifiers**: The id a host sends is validated before it names files or database rows; a host with an invalid id is not added.
- **SteamGridDB**: A game name in a SteamGridDB search is sent as one path segment, so a name with "/" cannot reach another endpoint with the user's API key.
- **Intent privacy**: Text that another app passes in an intent is no longer shown in the stream result overlay.
- **Streaming core**: delos-common-c, the streaming core, is updated with the changes of moonlight-common-c: replayed RTSP and control messages, STUN answers from the wrong address or with a bad length, oversized or malformed video frames, empty audio packets and ENet disconnects meant for another peer are rejected; a use-after-free of queued controller input and uninitialised bytes in the keep-alive ping are fixed. Not yet tested on a real stream.

## [0.14.0] - 2026-11-14

_Variable refresh rate, new palettes and avatars, UI sounds, rumble fixes._

### Added
- **Variable refresh rate** setting (Auto / On / Off). Unverified on real VRR hardware.
- **Palettes and avatars**: Eight colour palettes with dark muted backgrounds, and sixteen illustrated adult avatars (Owl, Hacker, Wolf and Dragon added).
- **UI sounds**: A UI sound set called Soft; UI sounds follow the media volume.
- **Hidden apps** shown through "Show hidden apps" carry an eye-slash badge.
- **Controller diagnostics**: Rumble and controller-state diagnostics.

### Changed
- **Animated hero**: The animated hero loops with a cross-fade and keeps a Gaussian blur.
- **App terminology**: A library entry is called an app, not a game, where it can be Desktop or a program.

### Fixed
- **Paired PCs**: An offline PC stays shown as paired.
- **Rumble diagnostics** no longer crash on Android 13.

### Removed
- **Gyro and vibrations**: The "Fix gyro handling and vibrations" setting: it did not help. The stuck rumble with gyro on is documented as a host DualSense emulation bug.

## [0.13.0] - 2026-11-12

_Screen shapes, dual screen with companion pages._

### Added
- **Screen shapes**: Layouts for other screen shapes: the shell adapts to the window size, with a debug shape simulator.
- **Dual-screen support**: a Main screen setting, and a companion screen with pages for every screen of the app. Tested on emulators only, not on a real Thor.
- **Companion dimming**: Idle dimming of the companion screen (Off, 1, 2, 5, 10 minutes).
- **Handheld displays**: Documentation of the target handhelds' displays.

### Changed
- **Shell layout**: The shell is landscape only and keeps clear of the display cutout.
- **Compact layouts** for the home row, settings tabs, artwork and the stream menu on small or square stages.
- **Menu placement**: The context menu and stream menu popover are placed on the real stage.

### Fixed
- **Home grid**: A very narrow stage (a square window) crashed the home grid.
- **Background coverage**: The hero and animated background cover every window shape.

### Removed
- **Home grid**: The Home grid layout; the row stays.

## [0.12.0] - 2026-11-10

_Localization in ten languages._

### Added
- **Ten languages**: the shell and the stream follow the Android per-app language, with settings search that understands each language.

### Changed
- **App language**: Help, shortcut and external-display screens follow the app language on Android 10 to 12.
- **Translation length**: The longest translations are shortened to fit their slots.

## [0.11.0] - 2026-11-10

_Stream defect fixes, bundled app art, diagnostics and problem reports._

### Added
- **Background diagnostics**: a rolling on-device log with personal data scrubbed, a device info block, and a problem report card offered on the next start after a crash or ANR, with a prefilled GitHub issue. "Keep diagnostic logs" switch in Settings > About.
- **Bundled app art**: Island-style hero art for the bundled apps (Desktop, Remote Input).

### Changed
- **Streaming activity**: The streaming activity is split into smaller parts and renamed DelosStreamActivity.
- **Refresh rate**: The stream plans for the refresh rate the display runs after the mode switch.
- **Launch links** and shortcuts poll the PC right away.
- **Icon audit**: every icon reviewed against its meaning.
- **Home rendering**: Less drawing work on the home screen: the focus glow is blurred once per shape, and the dimming behind a context menu no longer recomposes the tiles (the effect was not measured).

### Fixed
- **Text input**: Long text no longer gets stuck when typing into the stream.
- **Keyboard focus**: Keys held on the host are released when the stream loses focus.
- **Surface dimensions**: Surface size after turning the upscaler off, and the Picture-in-Picture aspect ratio.
- **Mac keyboard**: Right Alt as Command (Mac) shows the Command glyph.

## [0.10.0] - 2026-11-09

_Gyro smoothing, context menu redesign, Game activity refactor begins._

### Added
- **Gyro smoothing** (off by default), available per game and in the stream menu.
- **Contribution templates**: Issue forms, a pull request template and CONTRIBUTING.
- **Settings badges**: Impact chips and a custom-settings badge for games with their own settings.

### Changed
- **Gyro options** are named External gamepad gyroscope and Built-in device gyroscope.
- **Context menu**: The context menu is a glass card anchored to its element, with submenus and danger rows.
- **Upscaler settings**: Live upscaler changes in the stream menu are kept for the game automatically.
- **Dashboard spacing**: More dashboard spacing between covers.

## [0.9.0] - 2026-11-07

_Link guidance, latency work, SGSR verification, per-game settings redesign._

### Added
- **Link guidance**: test the link and get a recommended bitrate for PyroWave, H.264, HEVC and AV1, with a hint in the stream menu.
- **Latency statistics**: A latency section in the statistics and measurement logging.
- **Impact chips** (GPU, latency, network) next to settings rows.
- **Per-game settings** with a hero banner, reset with Undo and per-tab counts.

### Changed
- **SGSR** 1 and SGSR2-DV are checked against the official reference; the upscaler modes are renamed accordingly.
- **Stream scheduling**: Stream threads get higher priority and stay on the big cores; SGSR drops stale frames and limits the GPU work in flight (the effect on latency was not measured).
- **Supersampling** level 1 is labelled 1.33x.

### Fixed
- **Artwork loading** with animated tiles, takedown placeholders and temporary SteamGridDB failures.

## [0.8.0] - 2026-11-07

_Hero art, artwork page redesign, PyroWave 4:4:4, Sharpen only, settings motion._

### Added
- **Hero and artwork**: Tilting hero art on the home screen, and the artwork page redesigned with SteamGridDB filters and animated artwork.
- **PyroWave 4:4:4** as a manual chroma setting.
- **Sharpen only**: A Sharpen only upscaler mode.
- **Handheld settings**: Option to hide phone-oriented settings for the handheld-first phase.

### Changed
- **Settings motion**: The settings tabs, top menu and lists glide with one focus plate and calm scrolling.
- **Codec bitrates**: Separate bitrates per video codec; PyroWave bitrate follows the effective chroma.
- **Animated covers** play on the visible tiles.
- **PyroWave diagnostics** in the statistics panel.

### Fixed
- **Hero animation**: Hero flashes while an animation is released.
- **Metadata search** ranks console-only entries last instead of dropping them.

## [0.7.0] - 2026-11-04

_Illustrated avatars, quit and exit flow, launch transition._

### Added
- **Profile avatars**: Twelve illustrated profile avatars.
- **Launch transition**: A launch transition into the stream and a matching exit through the portal, with the animated background fading in.
- **Launch links** for ES-DE from the app context menu.

### Changed
- **Quitting apps**: Quitting an app waits until the PC has really quit it and reports the real result.
- **Upscaler sharpening**: The upscaler sharpens the stream when it is turned on.
- **Legacy cleanup**: Dead classic menu and asset paths removed; on-screen keyboards decoupled.
- **Product flavors**: The product flavor naming is dropped.

### Fixed
- **Poster access**: Exported poster reads are limited to the box-art cache.
- **Confirmations**: Ordinary confirmations that had no reason are removed.

## [0.6.0] - 2026-10-30

_Game metadata, library filters, HDR badges, launcher icon._

### Added
- **Metadata and filters**: Game metadata badges and library filters.
- **HDR badges**: Unverified HDR badges (HDR/SDR unverified) in the library.
- **PyroWave bitrate**: Live PyroWave bitrate recommendations.
- **Launcher icon**: A Delos ring-and-moon launcher icon.

### Changed
- **Codec bitrates**: Bitrates are remembered per codec and games inherit them.
- **Stream menu shortcut** sees gamepad buttons.
- **Help and filters**: Concise help panels and a polished filter modal.

### Fixed
- **Artwork refresh** after cancelling the picker.
- **Upscaler controls**: The supersampling row needing two presses and a black flash when the HDR PyroWave upscaler changed.
- **Per-game settings**: Per-game overrides for shortcuts, the PyroWave bitrate reset, a right-menu race and search.

## [0.5.0] - 2026-10-28

_Per-game settings, SGSR upscaling, external display, help panels, Phosphor icons._

### Added
- **Per-game settings**: Per-game stream and display settings.
- **Stream quality**: Live stream quality controls and SGSR upscaling, also on PyroWave, and native-resolution supersampling.
- **External display** support, including an HDR result.
- **Help panels** explaining settings and stream controls.

### Changed
- **Phosphor icons** replace the interface symbols.
- **Wi-Fi keep-alive**: The packet loss option is renamed Wi-Fi keep-alive.
- **Dashboard motion**: Dashboard logos and title motion polished.

## [0.4.0] - 2026-10-25

_PyroWave codec._

### Added
- **PyroWave**, a GPU wavelet codec, as a codec choice, with HDR10.
- **Statistics**: 1% low FPS and total latency.
- **Stream menu**: brightness for the stream.

### Changed
- **Bitrate slider** steps of 1 Mbps.

### Fixed
- **PyroWave**: A freeze with PyroWave.

## [0.3.0] - 2026-10-24

_Palettes, backgrounds, home row and on-screen controls polish._

### Added
- **Palettes and backgrounds**: Three-colour palettes, new animated backgrounds and game colours taken from the cover.
- **Battery and controls**: A battery charging ring and an on-screen controls preview.

### Changed
- **Home row** ordered by last played, with a springy wrap-around.
- **On-screen controls** in the Delos style.
- **Status bar** widths and gaps made steady.

## [0.2.0] - 2026-10-24

_Native Delos UI, profiles, settings, stream menu, SteamGridDB artwork._

### Added
- **Native Delos UI**: A native Delos UI in Kotlin and Compose: home with the PC's library, game launch, first-launch, pairing, devices and start screens.
- **Profiles** with their own settings and stream profiles, and native settings.
- **Stream menu**: The Delos stream menu and statistics panel, replacing the Artemis options.
- **SteamGridDB artwork**.
- **Appearance settings**: Colour palettes, clock format and battery indicator.

### Changed
- **Native UI**: The Delos UI is the only UI.
- **Frosted glass** for controls over the animated background.
- **Stream exit**: Leaving the stream through a portal back into home.

### Removed
- **Legacy settings**: Four settings that did nothing useful, and Moonlight and Artemis leftovers.

## [0.1.0] - 2026-10-23

_Fork baseline: Moonlight 12.2 merge, Android 10 minimum, dead-code removal, Delos branding._

### Added
- **Delos identity**, versioning, CI and English documentation.
- **Moonlight baseline**: Moonlight Android 12.2 merged, with moonlight-common-c at the Moonlight 12.2 pin.

### Changed
- **Android compatibility**: Android 10 is the minimum; modern platform APIs.
- **Frame pacing** respected and the decoder render loop cleaned up.
- **Feature labels**: HDR, full range, AV1 and clipboard sync are no longer labelled Experimental.
- **English text**: English comments, logging and branding.

### Removed
- **Dead-code removal**: SBS 3D, performance logging and other dead code.

[Unreleased]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.6.3...HEAD
[1.6.3]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.6.2...v1.6.3
[1.6.2]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.6.1...v1.6.2
[1.6.1]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.6.0...v1.6.1
[1.6.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.5.0...v1.6.0
[1.5.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.4.1...v1.5.0
[1.4.1]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.4.0...v1.4.1
[1.4.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.3.3...v1.4.0
[1.3.3]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.3.2...v1.3.3
[1.3.2]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.3.0...v1.3.2
[1.3.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.15.0...v1.0.0
[0.15.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.14.0...v0.15.0
[0.14.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.13.0...v0.14.0
[0.13.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.12.0...v0.13.0
[0.12.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.11.0...v0.12.0
[0.11.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.10.0...v0.11.0
[0.10.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.9.0...v0.10.0
[0.9.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/DELOS-STREAM/DELOS-android/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/DELOS-STREAM/DELOS-android/releases/tag/v0.1.0

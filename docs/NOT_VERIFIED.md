# Not verified on real hardware

## Purpose

What Delos does that has not been tested on a real device, and the devices and hosts it is tested with. The changelog and the
release pages link here instead of repeating it. Updated with every release ([VERSIONING.md](VERSIONING.md), release checklist line 3).

## Test setup

| Part | Tested with |
|---|---|
| Handheld | AYN Odin 2 Portal Max, Android 13 |
| TV | TCL Smart TV Pro, MediaTek with Mali-G52 GPU, Android 14, 4K panel |
| PC host | Vibepollo on Windows |
| Console | One PS5, one XBOX Series X |
| XBOX cloud gaming | One account with the Starter plan of Game Pass |

There is no recorded test with Apollo, Sunshine or a Linux host.

## Not verified

| Feature | Why not | Tested instead |
|---|---|---|
| Variable refresh rate | No VRR display available | Not tested |
| Layouts of dual-screen handhelds | The AYN Thor was used only for the brightness of an HDR stream so far | Emulators and the shape simulator |
| The View button of a controller on NVIDIA Shield TV | No device | Unit tests with the key codes of a reporter's log |
| The HDR setting on devices that report HEVC Main 10 without HDR10 | No such device | Unit tests |
| 1.7.4 as a whole on TVs, and streams on Wi-Fi 7 without the low-latency Wi-Fi mode | The changes were run on handhelds; no Wi-Fi 7 network here | The same changes in the development build on the AYN Odin 2, a stream on the AYN Thor; unit tests |
| Leaving out video modes the decoder cannot run, and stepping down in a refused start | Not yet run on the TV whose decoder refuses 4K at 120 fps | Unit tests with that TV's reported limits (`DecoderLimitsTest`, `DecoderLimitsStoreTest`) |
| DELOS Geranos and a gamepad that comes or goes during a stream: the time a USB takeover or a Bluetooth drop takes, player 1 in a game, the gyroscope of a gamepad that takes over | No device test yet | Unit tests of the rule, the count of gamepads and the packets to the PC |
| DELOS Geranos (touch controls, beta): the feel in games with their own camera acceleration or a large dead zone, and taking over the settings of the old on-screen gamepad on a player's device | Too few games and devices so far | Unit tests of the touch rules, of the layouts on six screen shapes and of the takeover (`GeranosTouchTest`, `GeranosMigrationTest`) |
| Quit game or Disconnect with the screen turned off right after | Not yet run on a device | Unit tests (`StreamLeavingTest`) |
| Starting another game while a stream runs in Picture-in-Picture or on a TV | Not yet run on a device | Unit tests (`StreamSwitchTest`) |
| Phase lock frame pacing | Its effect is not measured yet | Not tested |
| The cellular part of the network warning | No device with a SIM | Not tested |
| Android TV and Google TV devices other than the TCL TV | No device; low-power TV boxes (Amlogic class) not tested | The TCL TV above |
| Android TV remotes other than TCL's | No device | TCL remote; RayNeo Pocket TV Pro reported by a contributor |
| PlayStation streams from a PS4, keeping a home stream going when Wi-Fi drops, and the data a metered network uses | No PS4; no Wi-Fi drop or metered network test | PS5 on the local network and over the internet; unit tests with stand-ins for PSN and the network |
| PlayStation streams after the network fails for a few seconds: the picture that recovers, and a controller that stops vibrating | Not tried on a console | Unit tests with a stand-in for the console |
| Sound of a PlayStation or XBOX stream after the console starts its sound anew | No console was seen doing it | Unit test of the sound buffer |
| The microphone of a PlayStation stream: whether others hear it, and what the console does when it is muted and unmuted | Not tried with a second person in a party; the console gets the state as chiaki-ng sends it | Unit tests of the messages to the console |
| XBOX streams from a console other than the Series X, and cloud gaming with the other Game Pass plans (1440p with Ultimate) | One console, one account | The Series X and the cloud on the AYN Odin 2 |
| XBOX streams on 32-bit devices (many TVs) | No stream has run on one yet | The transport's own tests, built for 32-bit, on the AYN Odin 2 |
| The microphone in an XBOX stream | Not yet tried in a real session, from a console or from the cloud | The transport against a stand-in for the console on the same computer; unit tests with a stand-in for the service |
| The console microphone once Android no longer asks for its permission, or took it back | Not yet run on a device | Unit tests (`PsMicrophoneRowTest`) |
| PlayStation sign-in on a device without a WebView | No such device | Unit test (`PsSignInPageTest`) |
| The vibration of a wired Nintendo Switch Pro Controller that DELOS drives over USB | No such controller | Unit tests against the published table of its strengths (`SwitchProControllerTest`) |
| TalkBack, Switch Access and Voice Access in the interface, also switched on by a shortcut while DELOS is open beside a launcher's own accessibility service | Not run with them on a device since Compose's events are held back for services that only watch windows | Unit tests with stand-ins for the services (`QuietAccessibilityTest`); the sources of Compose 1.12 and Android |
| Joy-Con rumble and interface haptics | No Joy-Cons | Not tested |
| Low-latency audio (AAudio) actually lowering the delay | No device here grants a low-latency audio path; the TCL TV refuses it | On the TCL TV: the fallback to normal playback works |
| Android 10, 11 and 12 | No device on these versions | Start, intro, profile and tutorial on an Android 10 emulator (1.6.2) |
| Refusing Android's USB question for a wired DualSense, which Android then drives in the stream | Not yet run on a device | Unit tests (`UsbDriverServiceTest`, `PadSequencesTest`) |
| Two wired DualSense controllers at once | One controller | Not tested |
| Select + Start and the tutorial on a TV with a gamepad | No gamepad paired to the TV | Unit tests |
| The Android TV launcher banner | The TCL TV runs Google TV, which shows round app icons | Not tested |
| The TV home screen row of recently played games and its wide cards | Not yet run on a TV | Unit tests against a simulated TV provider and of the cards |
| The Ethernet icon in the status bar | The test devices are on Wi-Fi | Unit tests |
| DELOS Pearl and DELOS Tide on Android graphics chips other than Snapdragon's Adreno (MediaTek's Mali, Exynos, Google Tensor) | No such handheld or phone; the TCL TV (MediaTek, Mali) hides both | The same passes on the Android emulator, on the Mac's OpenGL against DELOS for Apple's Metal, and on the Steam Deck (DELOS for Linux, AMD) |
| Camera cutout: the stream picture beside a camera hole or notch | No test device has a cutout | The setting and the stream size on an emulator with a punch-hole overlay; unit tests |
| Razer Kishi V3 Pro (the non-XL model) and a Kishi's own sleep and wake | No such pad; the 15-minute sleep not waited out | The XL; unit tests of the frames and the echo watchdog |
| The welcome screen's prompt for the input the device has (TV remote, keyboard, touch only) | Added on release day, not yet seen on a device | Unit tests (`WelcomePromptTest`) |
| Controller Select on an Nvidia Shield TV | No Shield TV | Tested by the contributor on a Shield TV Pro with a PS4 controller and a GameSir G8+ |
| DELOS Tide's planned display times in HDR without Phase lock: even frames in a PS5 stream, especially at 30 fps | Not yet run in a PS5 stream | Unit tests (`TideDecisionsTest`, `TideAnchorPacerTest`) |
| Select where the PC runs a PlayStation controller, after another pad or the touch controls took the player over, and with the controller type fixed on the PC | Not yet run against a real PC | Unit tests (`SelectIsTouchpadTest`); when a host asks for motion was read in the source of Sunshine, Apollo, Vibepollo and Wolf |
| The gyroscope of a Bluetooth pad that drops and comes back beside a handheld's own controls | Not yet run on a device | Unit tests (`PadSequencesTest`) |
| The notice that the PC does not allow an input of this device | Not yet run against an Apollo or Vibepollo that withholds a permission | Unit tests with a local stand-in for the host (`InputPermissionTest`); the notice itself on an emulator |

## DELOS for Linux

The rows above are DELOS for Android's. DELOS for Linux shares its interface and stream core; this section adds what
is Linux-specific (state of 2026-12-16, release 1.7.0).

| Part | Tested with |
|---|---|
| Handheld | One Steam Deck OLED, SteamOS |
| PC host | Vibepollo on Windows |
| Console | One PS5 |

| Feature | Why not | Tested instead |
|---|---|---|
| Steam Deck LCD | No device | Not tested |
| Custom Steam Input layouts on the Steam Deck in the reporter's game, Petit Planet (#56) | Not played here | Returnal on a Steam Deck in Game Mode with a virtual mouse, every mouse report recorded on the PC |
| The sound that starts again in long streams (#57) | Not yet run on a Steam Deck | Unit and native tests; the full Linux test run |
| Arch, CachyOS and other distributions on desktop PCs, the Arch package and the Flatpak outside the Deck | No recorded test run for 1.7.0 | Builds and package checks in the Linux release workflow |
| NVIDIA graphics cards | No recorded test | Not tested |
| The in-app update of DELOS for Linux from 1.7.2, 1.7.3 or 1.7.4 on a real Steam Deck. Steps: in Desktop Mode install 1.7.4 with the installer, open it, press Update when the next release is out; DELOS must restart as the new version | Not run on a Steam Deck yet | The published packages in an ARM container with a runtime for ARM: their own update code installed a made-up 1.8.0 from inside the running DELOS, and the new one answered (without its picture) |
| Controllers in the Flatpak in Game Mode. Steps: install the Flatpak, add it to Steam, start it in Game Mode, move through the library with the pad, open Steam's menu (the pad must not move DELOS behind it) and close it | Not run on a Steam Deck yet | Two X servers, the first hidden from the folder as in the sandbox (`GamescopeFocus.start`), and `GamescopeFocusTest` |
| Lowest latency that holds the second of two pictures for the next refresh, SDR and HDR. Steps: Game Mode, limit 60, a 60 FPS stream, a slow camera pan for two minutes, Judder in the full statistics, against 1.7.4 and Moonlight; the same with HDR on an OLED and at 90 | No game yet; Moonlight was compared only by SteamOS's counter, and how even HDR looks was not measured | Steam Deck OLED in Game Mode with a moving test page, SDR at 60 and 90 Hz ([STREAM_QUALITY.md](STREAM_QUALITY.md#frame-pacing-on-linux)); HDR at 60 Hz ran without dropped frames; a simulated decoder, timer and display (`StreamPacingTest`, `PacedDrawsTest`) |
| Balanced frame pacing with the stream's cadence, in the DELOS window and the HDR window | Not yet run in a stream | Unit tests of the rule and of both windows' draw timing on a simulated clock (`RefreshFramePacingTest`, `StreamPacingTest`) |
| Warp Drive and Warp 2 above 240 FPS in total, and streams from screens above 240 Hz | No such run yet; no screen above 240 Hz | Unit tests of the request and the native limits |
| Streams wider than 4096 pixels (5120 × 1440) | No ultrawide screen | Unit tests of the request and the native limits |
| Interface haptics, DualSense haptics and Razer Kishi V3 Pro / Pro XL rumble and haptics on Linux | Not run on Linux hardware yet | The Android implementation on the AYN Odin |
| DELOS Tide's even frames for 30 fps games on 90 or 120 Hz screens on Linux | Not run in a stream on Linux hardware yet | Not tested |
| The PC's refusals (pairing, another device's session, a minimised game) and the retry while the PC wakes or unlocks, on Linux | Not run against a real PC yet | Unit tests with a stand-in PC |
| A PC that cannot encode HDR with HDR on: the SDR picture in the HDR stream window | No such PC | Unit tests of the request |
| Streaming over a VPN on Linux | Not run over a real tunnel yet | Unit tests with stand-ins for the kernel's interface facts |
| Remove letterboxing on Linux | Not run on Linux hardware yet | Not tested |
| Sound that comes back during a stream after the sound server restarts or its output stops ([DELOS-linux#57](https://github.com/DELOS-STREAM/DELOS-linux/issues/57)) | Not run against PipeWire or on a Steam Deck yet | The recovery against a made-up sound server (`audio_output_smoke.cpp`) on macOS |
| PC sound that catches up after a network stall on Linux | Not heard in a stream or on a Steam Deck yet | A replayed 80 ms and 40 ms stall and a clean stream on a simulated output (`StreamAudioCatchUpTest`), the output against a made-up sound server (`audio_output_smoke.cpp`), and the backlog the output reports with PipeWire 1.6 on a null sink (256 and 1024 samples a cycle) |
| Remote Input on Linux: controlling a PC without a picture, beside a running game | Not run against a real PC yet | Unit tests with a stand-in PC, and of the stream, its menu and its message |
| The Auto theme on a KDE Plasma, GNOME or other desktop and in the Flatpak, and its absence in Game Mode on a Steam Deck | Not run in a real session yet | In a Debian 13 container with a virtual X server: the first mode, a switch and a restarted portal with the portals of GNOME, GTK and KDE Plasma, and the interface itself with GNOME's and with a gamescope environment; unit tests, and tests on a D-Bus daemon with a mock portal |
| The PlayStation side in the light theme on a Steam Deck and in a desktop session: its look, its GPU cost and the PSN sign-in window's colour | Not run on Linux hardware yet | The real shell drawn without a window in both themes, with the Auto theme's change (`PsThemeShellTest`), and the background against the approved prototype (`PsVeilSceneTest`) |
| The six launch tunnels on Linux: how smooth they are, how long they compile the first time, and the change to an HDR stream's window when only the game's own settings turn HDR on (the classic tunnel takes over there) | Not run on a Steam Deck or a desktop's graphics card yet | Every tunnel in every side's colours drawn by Mesa's software OpenGL, looked at one by one (`LinuxTunnelRendererTest`) |
| The step down to fewer particles and to the calm scene on a slow computer, on Linux | No slow graphics card at hand | The shared rules (`TunnelBudgetTest`); the distance of the window's frames feeds them |
| The stream's arrival on Linux (wobble, blur, colour fringes for as long as the tunnel opens) over a real video, above all in the HDR window; and the sound that rises with the picture | Not run on a Steam Deck yet | The arrival over a detailed picture at 0.4 to 0.9 (`LinuxTunnelRendererTest`), the HDR window's steps (`HdrArrivalTest`), the gain on a stream's samples (`StreamAudioCatchUpTest`) |
| The controllers' Home (tap, hold, with another button), Share and Select as the touchpad's press on Linux, above all what Steam Input leaves of them; the message about input the PC does not allow | Not run on a Steam Deck or against a real PC yet | The rules on the native bridge's own code (`SdlControllerTest`), the timers (`PadMenuButtonsTest`), the message with made-up permissions (`InputPermissionsTest`) |
| Pacing by the rate a console really sends, on Linux | No console stream on Linux hardware since | A 30 fps stream under a setting of 60 on a simulated clock (`StreamPacingTest`) |
| DELOS Geranos on a Linux touch screen: the feel, the size in millimetres (from the screen's EDID) what a game gets, and controllers that come and go; also the size on a large touch monitor and a docked Steam Deck | Not run on a Steam Deck yet | Fingers, the mouse, the menu's swipe and the statistics' room in a scene without a window (`GeranosLayerTest`), the takeover (`GeranosMigrationDesktopTest`), a controller that comes and goes (`TouchControlsOnStreamTest`) |
| The microphone in a console stream on Linux: that it closes while another window or Steam's menu is in front and opens again after, and a headset that is unplugged | No console and no recording device where the tests run | A stand-in for the recorder (`PsMicrophoneTest`), the focus (`ConsoleFrontTest`); Java Sound's own source for how it ends a read |
| XBOX on Linux: the sign-in, a stream from a console, a game from the cloud, and the package's transport library on a Steam Deck | No account and no XBOX stream on Linux hardware yet | The transport against a stand-in for the console under the address sanitizer, its library loaded and making an offer, and the XBOX side opened from the release's jar without a window, all on Linux (ARM); the same code on the AYN Odin 2 |
| Signing out of XBOX when DELOS for Linux is removed from a real installation | Not run on one yet | The uninstallers against made-up home folders (`test-delos-installer.sh`, `test_install_user.py`) |
| A start on Linux while Steam's menu or another workspace is in front for longer than ten seconds | Not run on a Steam Deck yet | The limit counts only the time the window can draw in (`FirstFrameLimitTest`, `NativeStreamLinuxTest`) |
| A Linux computer whose graphics card cannot draw the decoder's pictures, on a desktop where nothing moves: the whole picture asked of the PC | No such computer at hand | A picture that is never drawn ends the start (`NativeStreamLinuxTest`) |
| Variable refresh rate | Not available on Linux | Not applicable |

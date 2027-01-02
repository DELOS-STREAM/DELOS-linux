# DELOS for Linux: maintainer handoff (read this first)

Updated 2026-12-13. For Lee ([@waspsoton](https://github.com/waspsoton)) and the agents (Codex) working with him. Read this
whole file before touching code, then [AGENTS.md](../AGENTS.md). The GitHub issues are the live state. This file explains
the system, the rules and how to work. Former tracking issue: [#4](https://github.com/DELOS-STREAM/DELOS-linux/issues/4) (closed).

**Status: ready for 1.7.0, now in testing.** `main` (`873891dd3`) is feature-complete for 1.7.0, the first public release
of DELOS for Linux, at parity with DELOS for Android and Apple wherever a technical limit does not stop it (the exceptions
are listed in [LINUX_STREAM_SETTINGS_PARITY.md](LINUX_STREAM_SETTINGS_PARITY.md) and [LINUX_UI_PARITY.md](LINUX_UI_PARITY.md)).
The week of 2026-12-14 is a **test week**; 1.7.0 is planned to go public the weekend after it, together with Android 1.7.0.
Until then: **no new features and no big changes.** Only fixes for problems found in testing, small and safe, each on its
own branch with its tests. No release, version or tag without the owner's word.

## What to do now: test 1.7.0

Test the installed `main` on real Linux systems, above all a desktop distribution other than SteamOS (Lee's machines are
the only non-Deck coverage we have). Report each problem as an issue in this repository. Most useful:
- **Install:** the DELOS installer and the portable archive on a current Arch/CachyOS and an older glibc system; the Arch
  package and the Flatpak from the release workflow; `check-native-deps.sh` must print PASS.
- **Streams on a desktop:** SDR and HDR on an HDR monitor and on an SDR monitor (HDR must not be offered there), every frame
  pacing mode, PyroWave, surround on Auto.
- **DELOS Pearl and DELOS Tide:** in SDR and HDR, switched on and off from the stream menu during a stream; Settings must
  grey them out with a reason on a GPU that cannot keep up (never seen on a really slow GPU yet).
- **Controllers:** pads with rumble, a wired DualSense (haptics), interface haptics, the Kishi V3 Pro/XL if you have one.
- **PlayStation:** local and over the internet, the PSN sign-in window on a desktop.
- Everything under "Not verified" in "Known leftovers" below.

## What changed on 2026-12-12 and 2026-12-13 (all on `main`)

Shared code came with real merges of DELOS-android `main`; the Linux side of each is listed.

**Picture**
- **GPU fit** (`53c69ea32` Android, `2e268b16c` Linux): a background benchmark in Settings greys out DELOS Pearl and/or Tide
  with a reason when the GPU cannot keep up at the chosen resolution and frame rate, and Tide when the display has no room for
  extra frames (60 fps on 90 Hz). A stream start drops greyed options. On Linux the HDR window's own cost per frame is recorded
  at the stream's end and counted for HDR streams. Since 2026-12-14 (Android `594fc86e1`) the device benchmark measures under
  full load with green, yellow and red (`LinuxGpuBenchmark.runAll`: 3 s warm-up, 1 s per pass, heat check; without fence sync
  it drains the GPU every 4 passes instead of keeping two in flight). Device run on the Steam Deck still open.
- **Neural model** (`18bc44239`, `0bda648ee`, `04d52d87d`): one net, "Nacre 1.2", in a Neural model row above Sharpness. The
  debug-only comparison switch (Nacre 2 faithful, gq1) is gone.
- **DELOS Tide**: plans `floor(ratio + 0.25)` steps, so 60 fps on 90 Hz gets none (`28d3912b9`); never waits when every
  refresh shows a step (`1da8fec7a`, `a70ccd99c`); runs at the window's size on Linux (`2a99a8860`); keeps its frames when the
  GPU slows down (`6e4391985`).
- **HDR window**: the per-pass render time in the log (`7fcac55e2`, `passes in 5 s` lines, section 4 "Logs"); the DELOS output's
  copy is skipped while Pearl, Sharpen only and Tide are all off (`873891dd3`): on the Deck OLED, 1280×800 HEVC HDR, the render
  time fell from 5.1–5.3 to 3.2 ms per frame. With Pearl on it is 12.1 ms (copy 2.9, GL 4.25, copy back 0.95), above 90 Hz's
  11.1 ms; replacing the presenter's four CPU waits with GPU-side synchronisation is the known next step, **after** 1.7.0.
- **Ambient mode: Remove letterboxing** (`5b397d0c5`, `b6cecd387`): the black bars a game draws inside its own picture are cut
  off and filled with the ambient background, in the HDR window too.

**Controllers and haptics**
- **Razer Kishi V3 Pro / Pro XL rumble** (`72828617c`, recovery after a stall `288d6eacd`), with a udev rule the installer offers.
- **Kishi XL Sensa HD**: PS5 and Vibepollo waveform haptics as detailed vibration plus a deep band (`07915a7a6`, `2a2adb9c1`);
  the stream menu hides Rumble feel then (`57dbd8a7c`).
- **Wired DualSense voice-coil haptics** (`49e3106aa`).
- **Five interface haptic feels** (tick, click, soft, double, swipe) on every controller that can vibrate (`70549d221`,
  `dcf7c6321`); a Kishi plays them as clicks (`7f9ddc907`).
- The gamepad type change toast is gone (`85442ee49`).

**PlayStation**
- **PSN sign-in on the Deck** in an OpenJFX window of DELOS ([#37](https://github.com/DELOS-STREAM/DELOS-linux/issues/37),
  closed): keeps the focus, loads behind DELOS's own loader with the DELOS mark, a finger presses the page, Steam's keyboard
  opens (`b19c5f562`, `0849600ca`, `eb99bec53`, `799d5ee11`); a desktop shows it in its own window (`b7cd08074`).
- The PS launch shows the tunnel instead of a black frame (`2eeedfcd8`); Total latency is shown for PS streams (`b1887ac76`).

**Other**
- Update checks at most once per 15 minutes (`83bdc088b`, `e43421121`); OpenSSL no longer runs SVE code on CPUs without it
  (`ce7965338`); the library row stays at the bottom on every stage height (`58915ad9f`); focus glow follows pill shapes
  (`1c907b45b`); default resolution of 1080 lines on large screens (`4ebffa44b`).

**How the owner's Deck measurements were made** (to repeat them): no build running on the Deck (CPU and GPU share 15 W);
DELOS started over SSH as a user unit with Steam's gamescope environment and `DISPLAY=:1`, `--fullscreen --ab-stream 40`, the
PC's Desktop app, HEVC (PyroWave has no HDR). The active settings come from `files/profiles/profiles.json`, which overwrites
the `ui_profile_*.json` file at start. Put every setting back afterwards.

## What changed since Preview 39 (2026-12-12)

All on `main`, from `5f6ad8201` (merge of PR #17, Android parity after Preview 39) to `5b6f0ace6`. Shared code came in
with real merges of DELOS-android `main` (`git merge android/main`), never as copied files.

**Fixes found on the Steam Deck**
- **Stale natives, ABI mismatch, silent freeze** ([#18](https://github.com/DELOS-STREAM/DELOS-linux/issues/18),
  `b283ee44f`, `25ade1cf0`). An install over Preview 32 kept an old `libmoonlight-common-c.so` in `~/.cache/delos/native`:
  `NativeLibraryBundle.loadMoonlightDependency` trusted the file beside the adapter, so `extract()`'s byte comparison never
  ran. Under it, the Preview 39 natives were built on a newer system (OpenSSL 4 `libcrypto.so.4`, `libavcodec.so.63`,
  `libavutil.so.61`, `libswscale.so.10`, libplacebo 387) than SteamOS 3.9.5 (`libcrypto.so.3`, `.62`, `.60`, `.9`, 360).
  A refused library was swallowed and `MoonBridge.init` then threw on the AWT thread at game start: A did nothing and the
  window froze. Now an adapter in the cache always takes the bundled core through `extract()`; a refused library is
  logged with the missing file and shown as an error toast; `libdelos-core-fallback.so` (libc only) supplies
  `MoonBridge.init` so the shell keeps working and a game start ends in "Couldn't start the stream";
  `package/linux/check-native-deps.sh` runs `ldd` on the packaged natives (packaged smoke, `install-user.sh`, release CI).
- **Steam Deck trackpads** ([#19](https://github.com/DELOS-STREAM/DELOS-linux/issues/19), `52e2109a4`, `f8ed66113`,
  `638a8d285`, `85888c79a`, `85b194794`, `88e68dc6a`): a native pointer in streams and in the shell (smoothing, haptics, the
  DELOS pointer in Game Mode), press by pressure, natural scrolling with a flywheel, scroll travel by swipe speed; the
  wheel's finger is reported to the shell (`EVENT_WHEEL_FINGER`), so the media viewer pages one item per swipe
  (`766829797`, `ced220f04`). Details in section 1, Input. Owner-checked on the Deck.
- **HDR exit specks and stripes** ([#12](https://github.com/DELOS-STREAM/DELOS-linux/issues/12), `0a92d3b9e`, `124d9a018`,
  `5bb3cee05`; Android `1456572c4`, `5cb00d4d7`). The interface dump showed Skia's Vulkan backend on the Deck's GPU (RADV)
  drawing gradients with exactly **3 or 4 intervals** wrong (8×8 blocks; 1, 2 and 5-11 intervals are fine; Skia's
  implicit flat intervals before a first stop above 0 and after a last stop below 1 count). The shared UI now keeps
  gradients off that program. A second cause: gamescope switched to the DELOS window as soon as it was mapped, showing its
  stale launch-tunnel picture for about 140 ms; the window now turns opaque for gamescope (`_NET_WM_WINDOW_OPACITY`) only
  once it draws the exit, and the shell keeps the exit cover through a resume while the portal arrives. Owner-checked on
  `8408410c0` (Game Mode, Disconnect and Quit app).
- **Cancel during the launch** ([#20](https://github.com/DELOS-STREAM/DELOS-linux/issues/20), `0d231467e`; Android
  `51b627dc5`): a cancelled start stops at its next step (no HDR window, pacing, PC request or connection after it), a
  stream that ends while the launch scene still shows pauses and resumes the shell, and a shell with no focused element
  gives the focus back to the screen's element (else the first one) before a D-pad press is handled. Owner-checked.

**Features**
- **DELOS Pearl and Sharpen** in the DELOS window for SDR streams (`531c4b667`; `LinuxPearl` is `Pearl.java` line for line
  on GL) and **DELOS Tide** with the shared own motion (`285e04bd3`, `TideShaders`/`TideFlow`, scheduled by the window's
  pacer); Tide at the display size and no Pearl for repeated frames (`41a85c529`).
- **Pearl and Tide in HDR streams** ([#29](https://github.com/DELOS-STREAM/DELOS-linux/issues/29),
  [#30](https://github.com/DELOS-STREAM/DELOS-linux/issues/30), `fa88f2eea`): the HDR window copies each frame into an
  RGBA16F texture (PQ code values, no tone mapping), lends it to the bridge's GL context as OPAQUE_FD memory, runs
  `LinuxDelosOutput` there and draws the result with the frame's colour and HDR metadata; `HdrFramePacer` plans Tide's
  steps. **HDR gating** in the same commit: HDR is offered only where a display shows it (section 2, Detection).
- **Frame budget note** (`52f917ac2`, Android `6237768fd`): `LinuxFrameBudgetMeter` counts due and missed pictures and
  Tide steps per combination; at the stream's end the verdicts go to `FrameBudgetStore` and the Settings rows show the
  note (replaces the overload toast; nothing shows during the stream).
- **Per-frame stream QP** (`b08d2b528`, Android `7b6e86674`): the bridge hands every assembled H.264/HEVC/AV1 frame to
  `onVideoUnit`; the shared `StreamQpParser` reads base QP and frame type into `PearlQuality.qp` (logged, not used by the
  passes yet; DELOS-android#116).
- **PlayStation**: internet play through PSN (`8918d98d2`; tokens sealed under a 0600 key file, see #31); the PSN sign-in
  in a window of DELOS (an OpenJFX web view, #37); the session kept for five minutes while DELOS is minimised
  or under Steam's menus for over 10 s, resumed when it comes back (`5040fdb29`, Android `PsSessionPark`); the metered
  bitrate applied to PS streams too, with Auto on metered networks (`cbea81f69`, `263c0b4e4`); the bitrate unlock capped
  at 100 Mbit/s (`c1bcbf926`).
- **Stream menu** (`46bc9bb80`, hooks Android `89ea2b011`): brightness of the built-in panel through logind
  `Session.SetBrightness` (restored at the stream's end, hidden without a backlight), Android's pan and zoom (`PanZoom`,
  SDR only), touch sensitivity (`StreamTouch`).
- **Diagnostics export** saved to the XDG Downloads folder with *Open folder* (Android `b76c720ce`).
- **Statistics**: the PyroWave backlog reading (`3aea84542`); every reading of
  [#16](https://github.com/DELOS-STREAM/DELOS-linux/issues/16) is now fed.
- **Release CI, installer, packages** ([#24](https://github.com/DELOS-STREAM/DELOS-linux/issues/24),
  [#25](https://github.com/DELOS-STREAM/DELOS-linux/issues/25), merge `73343bcd9`): the release workflow (tags
  `preview-*`/`v*` or by hand, publishes nothing) builds the portable archive in Steam Runtime 3 sniper with its own
  OpenSSL, FFmpeg and libplacebo (RUNPATH `$ORIGIN`), checks it in sniper's platform image, builds the Arch package and
  the Flatpak, and the DELOS installer with the Steam shortcut and its artwork plus `SHA256SUMS` (section 4).
  `4f584e363` links libpthread for glibc before 2.34; `5b6f0ace6` skips the Pearl/Tide GL tests below desktop GL 4.1
  (the sniper runner's software GL).
- [#10](https://github.com/DELOS-STREAM/DELOS-linux/issues/10) is closed: Material You is N/A on Linux (DELOS's own
  palette), Warp/Warp2 and VRR are N/A for this release (no frame-timeline or per-compositor VRR control from a client
  window; settings hidden). [#27](https://github.com/DELOS-STREAM/DELOS-linux/issues/27) closed as not planned,
  [#28](https://github.com/DELOS-STREAM/DELOS-linux/issues/28) fixed in the shared texts (Android `263c0b4e4`).

**Workflow: `main` only.** `main` is the one development line. Every change is a short branch from `main`, merged back
once its tests pass, then deleted; `linux-native` and `linux/real-shell` are history (do not push to them).

## Known leftovers (before a release)

- **Preview 39 copied Android code instead of merging it.** The Preview 39 line synced `app/` and `shell-desktop/` as
  copied files ([UPSTREAM_SYNC.md](../UPSTREAM_SYNC.md)), so the history does not show which Android commit each file
  came from, and the first real `git merge android/main` after it (2026-12-11, `71311aa0a`) hit conflicts in those
  files. Always merge; `git diff android/main -- app shell-desktop` must stay empty.
- **FFmpeg 6 or newer is required, with no guard.** The natives use FFmpeg 6 APIs (`AV_CODEC_FLAG_COPY_OPAQUE` in
  `ffmpeg_video_decoder.cpp`, `ch_layout` in `trailer_decoder.cpp`); an older FFmpeg fails at compile time with no clear
  message. Add a version check (CMake or `LIBAVCODEC_VERSION_MAJOR`) or document the minimum.
- **Per-frame JNI under a lock.** `cbVideoSubmit` (`moonlight_core_bridge.cpp`) holds `g_video_decoder_mutex` for the
  whole decode unit, including the per-frame Java callbacks (received frame, `onVideoUnit` for the stream QP). A slow
  Java side stalls the decode thread; move the callbacks out of the lock.
- **HDR zoom not offered.** Pan and zoom works in SDR only; the HDR stream window draws the picture natively and does not
  apply the zoom yet.
- **Two flaky draw-rate tests** in `NativeStreamLinuxTest`: `decodedFramesAreDrawnAsTheyArrive` and
  `pyroWaveFramesAreDrawnAsTheyArrive` fail intermittently on the Deck (drawn 73-91 of 360) on unchanged code; make their
  timing robust instead of retrying them.
- **PSN tokens and libsecret** ([#31](https://github.com/DELOS-STREAM/DELOS-linux/issues/31), open): keep the token key in
  a Secret Service keyring when one runs; the 0600 key file stays the fallback.
- **Not verified on devices:** a PS5 over the internet, Pearl/Tide switched on and off during a live stream (Pearl in a
  live HDR stream on the Deck runs, measured 2026-12-13), HDR gating on a desktop SDR or HDR monitor, the GPU fit's greyed
  rows on a really slow GPU, brightness/zoom/touch sensitivity on the Deck's screen, the export toast in a desktop session
  (see each commit's "Not verified").

## 0. Ten rules that matter most

1. **Android is the source of truth.** DELOS for Linux runs the Android shell itself. Features and fixes are designed and
   merged on [DELOS-android](https://github.com/DELOS-STREAM/DELOS-android) first, then ported here 1:1: same logic,
   names and numbers, with Android `File.kt:line` references. A Linux-specific design is allowed only where a technical
   limit makes a port impossible; record the limit in the issue and the docs.
2. **`app/` and `shell-desktop/` must equal Android `main`.** Change them only through a DELOS-android pull request,
   then merge Android `main` here (`git merge android/main`; `git diff android/main -- app shell-desktop` must be empty).
3. **Linux-only work** (the engine, windows, HDR presenter, packaging) lives in `linux-desktop/`, on a branch, with tests;
   as the repository's main maintainer you merge the finished branch into `main` yourself (no pull request needed).
4. **The player must never notice the platform plumbing.** A second window, layer or path (HDR, PyroWave) must look,
   move and perform exactly like the normal one. No flashes, no second entrance, no dimmer menu.
5. **One stream to the PC at a time.** Two agents streaming to the same PC break each other's results. Agree who has the
   PC before any test stream.
6. **End PC streams with Quit game, PlayStation streams with Disconnect** (never Rest mode). Stop DELOS on the Deck with
   SIGTERM, never `kill -9`.
7. **Measure, never guess.** Use A/B runs with moving content (TestUFO or Lee's moving fixture), same settings on both
   sides; unavailable numbers are recorded as missing, never as zero.
8. **Verify on the device.** A green build is not proof. Look at the real screen (screenshots), read the logs.
9. **Docs and changelog** change in the same commit as the behaviour. Changelog lines are short and plain, for players, in the shared [DELOS changelog](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md) under Linux.
10. **Credits:** work taken from a contributor credits them in the commit and the changelog line.

## 1. What DELOS for Linux is

DELOS for Linux runs the **Android shell itself** on Compose for Desktop and streams with **Android's own stream core**
in process (the same delos-common-c as Android).

| Part | What it is | Where |
|---|---|---|
| Shared shell | Android Kotlin/Compose sources compiled unchanged for the desktop (`shell-desktop/shared-sources.txt`, tests `shared-tests.txt`); desktop twins of Android-only files in `shell-desktop/src/main/kotlin`. | `app/`, `shell-desktop/` |
| Linux host | Window, fullscreen, settings store, discovery, pairing transport, the stream screen around the shared UI. | `linux-desktop/src/main/kotlin/com/limelight/desktop/` |
| Engine | In-process: Android's `MoonBridge` JNI and delos-common-c built for Linux. The Moonlight Qt worker is removed ([#6](https://github.com/DELOS-STREAM/DELOS-linux/issues/6)). | `linux-desktop/src/native/moonlight_core_bridge.cpp`, `streaming/NativeStream.kt` |
| Video (SDR) | FFmpeg, VA-API first, zero copy: VA surface → dma-buf → EGL image → GL planes the Compose stream screen draws (Lee's `6e0dc6de5`). CPU path as fallback. | `ffmpeg_video_decoder.cpp`, `va_surface_export.cpp`, `video_gl_frames.cpp` |
| Video (HDR) | **One HDR window** (SDL + Vulkan + libplacebo) for the whole HDR stream, from the launch tunnel to the exit. The interface is recorded as Skia pictures on the UI thread and replayed by the presenter thread, the only Vulkan user. DELOS Pearl and Tide run on RGBA16F copies of the frames through the bridge's GL context (`fa88f2eea`). | `hdr_presenter*.cpp`, `HdrStreamWindow.kt`, `HdrOverlayScene.kt`, `HdrEntrance.kt` |
| DELOS output (SDR) | DELOS Pearl, Sharpen and DELOS Tide inside the DELOS window's Skia draw, ported line for line from Android; the frame budget note from `LinuxFrameBudgetMeter`; the per-frame stream QP for Pearl. | `LinuxDelosOutput`, `LinuxPearl`, `LinuxTide*`, `DelosOutputPass` |
| PyroWave | Vulkan decode → GL zero copy, CPU fallback; an HDR stream's frames (HDR10 in 4:2:0, 16-bit planes) go to the HDR window as FFmpeg software frames the presenter uploads. | `pyrowave*`, `moonlight_core_bridge.cpp · presentPyroWaveHdr` |
| Frame pacing | One shared implementation for both presenters: Lowest latency (default; holds a picture for the next refresh when two meet), Balanced, Smoothest, Fast V-Sync, Phase lock (PC streams only, never PlayStation). | `StreamPacing`, `PacedDraws`, `WindowPacingMode.kt`, `LinuxPhaseLock.kt` |
| Audio | Opus → PulseAudio protocol (PipeWire works); stereo, 5.1 and 7.1 with stereo downmix; Auto asks for the default sink's channels (`SurroundAuto.kt`, the sink followed by `SystemVolume`); the statistics' Audio reading. A write waits at most 120 ms for room; an output on the default sink that the sound server ended, or that took nothing for 2 s, is opened again during the stream, and the log's `Audio:` line says so ([#57](https://github.com/DELOS-STREAM/DELOS-linux/issues/57)). A lost packet is concealed with one packet's length of sound (`samplesPerFrame`), as on Android. After a network stall the sound catches up as on Android: `StreamAudioCatchUp` puts the shared `AudioCatchUp` in front of every PC packet, with the sound that waits in the server's and the core's queue as its backlog ([STREAM_QUALITY.md](STREAM_QUALITY.md#network-input-and-audio-delay)). The UI thread reads the numbers without a lock: never put one around the renderer. | `linux_audio_renderer.cpp`, checked by `audio_output_smoke.cpp`; `StreamAudioCatchUpTest` |
| Input | Keyboard, mouse, SDL pads with rumble (a wired DualSense plays the PC's waveform haptics and the Haptic rumble feel on its voice coils: [RUMBLE.md](RUMBLE.md#wired-dualsense)); held keys released on focus loss and menu open. In the shell a held direction steps every 150 ms as on Android (`ShellKeyPath`, `HoldPace.STEP_MS`); sliders and a text field's cursor keep the 50 ms of `PadInput`. **Steam Deck:** R4 = stream menu (also closes it), L4 = Guide, R5 = mouse emulation, L5 = Task View. **Trackpads** ([#19](https://github.com/DELOS-STREAM/DELOS-linux/issues/19)): right = mouse (press = left click, hold = drag), left = wheel with natural scrolling, the content following the finger (press = right click); a touch never clicks. The pads have no switch: a press is the finger's pressure (SDL's touchpad pressure) rising to 0.08 and letting go below 0.045, measured against Steam's own click (`trackpadPressDown`, `pressTrackpads`, tested with recorded pressure in `deck-trackpad-pressure.txt`); the firmware's click bit (about 0.27) counts too. The finger is smoothed over about 35 ms, movement below 0.1 pad widths/s is ignored (the pads' jitter) and the speed is accelerated (mouse 0.35x to 1.25x of 1200 px per pad width, wheel 0.4x to 4.5x of ten notches); the wheel is a flywheel whose speed eases towards the finger's over 200 ms along its main axis only, takes the finger's speed on a flick and spins on after the lift, and a flick of the mouse rolls on as a trackball (`GlideFriction`, `driveFlywheel`, tested with recorded Deck samples in `deck-trackpad-probe.txt`); the Deck's own haptic command (`SDL_GameControllerSendEffect`, feature report 0xEA) ticks each wheel notch and every 80 px of pointer movement and clicks when a press goes down and when it comes up. In Game Mode the same trackpads drive the shell: `SdlController.setShellPointer` makes the native side send pointer, wheel and button events, which reach Compose as a mouse through `ComposeTouch`; Steam's own mouse from the same fingers is dropped, and `TrackpadCursor` draws the pointer (gamescope shows none), hidden 3 s after the last trackpad input or when another input kind takes over. Non-PS pads report as Steam/Xbox type with no motion by default (Vibepollo's DualSense emulation stole game audio); gyro is opt-in ("Gyroscope on other gamepads"). **Game Mode:** Steam's `SDL_GAMECONTROLLER_IGNORE_DEVICES` hides the Deck's own pad (28de:1205); DELOS removes it from the list and skips Steam Input's virtual copy, which has no back buttons. gamescope turns touches into a mouse unless its touch mode is Passthrough: while DELOS has gamescope's focus it writes `STEAM_TOUCH_CLICK_MODE` 4 on every root that holds a mode and gives the old mode back when it loses the focus or ends (`GamescopeTouchMode.kt`). | `streaming/StreamInput.kt`, `input/`, `sdl_controller.cpp`, `PadMenuButtons.kt` |
| Stream start (PC) | `StreamStart` asks a PC that does not answer again as Android does (two retries, 2 s apart, then a timeout; a blocked network ends it at once); Cancel ends the wait. A refusal (`StreamRefusedException`, 401) ends the start with Android's message as the result's sentence; a paired PC is never asked over plain HTTP. | `StreamStart.kt`, `LinuxGameStreamTransport.kt` |
| PlayStation | Remote Play through the shared `PsConnection`; internet play through PSN, session park/resume, metered bitrate. The PlayStation side follows the player's dark, light or Auto theme as on Android; its light background is `PsVeil`'s program run by Skia (`shell-desktop · PsVeilPainter.kt`). The launch loader and everything over the video stay dark. The PSN sign-in's loading screen and its window before Sony's page draws have the theme's PlayStation background (`LinuxPsSignIn.ground`). | `PsStreamHost.kt`, `LinuxPsSignIn.kt` |
| XBOX | The shared `XboxConnection` over `libdelos-xbox-transport.so` through the same stream window as PlayStation (`ConsoleConnection`): H.264 in SDR, never the HDR window. Its session cannot be kept, so it goes on in the background like a PC's. The sign-in is kept under `FileSeal`. | `XboxStreams.kt`, `XboxTransportLibrary.kt`, `NativeStream.connectXbox` |
| Launch tunnels | Android's six, in the window's OpenGL; the classic one where HDR may open its own window. | `LinuxTunnelRenderer.kt`, `shell-desktop · LaunchTunnelScene.kt` |
| Auto theme | Auto is the default: a profile without a stored theme is on it, dark until the desktop tells a mode and where it has none; one that holds Light or Dark keeps it. Android's Auto follows the desktop: `color-scheme` of the XDG Desktop Portal's settings (`org.freedesktop.appearance`), read at the start on a thread of its own and followed by its `SettingChanged` signal (GIO on a private session bus connection). Before its first frame an Auto profile waits for the first answer (a mode, no setting, a failure), at most until 300 ms after that thread's start, beside which the rest of the start runs (`settle`); a fixed theme, Game Mode and a session without a bus wait for nothing, and a later answer fades in. 1 is dark, 2 light, and 0 (no preference) light: GNOME stores and reports its Light style as 0, KDE Plasma reports 1 or 2 by its colours' lightness. Desktops on the GTK portal report GNOME's `color-scheme` setting, so one with a dark GTK theme but without that setting reports 0. Auto is offered once the portal answers; not in Game Mode (gamescope), without a portal, or where it has no such setting. A portal that restarts keeps the last mode and is asked again. | `LinuxSystemTheme.kt`, `nativeapi/GioSettingsPortal.kt`, `nativeapi/Gio.kt`; shared: `shell-desktop · SystemTheme.kt` |
| Other ports | Stats overlay (Full and Compact, all readings fed), Ambient mode, volume dial (libpulse), packet-loss prevention, stream screenshots (`$XDG_PICTURES_DIR/DELOS`, fallback `~/Pictures/DELOS`), stream-menu brightness (logind), pan and zoom (SDR), touch sensitivity, diagnostics export to Downloads. | shared code plus Linux producers |

Older documents (`PROJECT_STATE.md`, `HANDOVER.md`, `PORTING.md`, `BUGS.md`, `DECISIONS.md`) describe the earlier
preview line with its own UI and the worker. They are history; where they disagree, this file and the code win.

## 2. HDR in detail (the hardest part; read before touching it)

- **Detection.** HDR is offered only where a display shows it (`fa88f2eea`): gamescope's own HDR output, an output in HDR
  mode or with headroom (`wp_color_management`), an EDID listing PQ without colour management, or the Steam Deck OLED panel
  by its EDID; and the PC streams HEVC Main10 or AV1 10-bit. `DELOS_HDR=off` never offers it, `DELOS_HDR=force` forces it
  for tests.
- **One entrance.** The HDR window opens at launch at full size, stays transparent until KWin's open animation is over
  (`HdrReveal`), shows the launch tunnel, then the arrival, all in HDR. The DELOS window never draws the game (no SDR copy).
  `HdrEntrance` is one state machine (deciding → opening → connecting → arriving → live, or failed) with time limits.
- **Threads.** The UI thread only records Skia pictures; the presenter thread is the only Vulkan user and replays them
  (no lock-order deadlocks by construction). A watchdog thread ends a stream whose HDR window gets no frames, and logs
  where the UI thread is stuck.
- **Interface dump** ([#12](https://github.com/DELOS-STREAM/DELOS-linux/issues/12)). `DELOS_HDR_DUMP_INTERFACE=<directory>`
  saves every interface picture the HDR window gets, drawn again by Skia on the GPU (`-gpu.png`) and on the CPU (`-cpu.png`);
  the newest 120 pairs stay, so after a stream they show the exit portal's first phase. Diagnostics only: it reads back on the
  presenter thread.
- **No silent fallback.** A frame the HDR window refuses is counted and logged, never shown in the DELOS window.
- **Shader warm-up.** A `Warmer` draws every pass the window will need off screen before the reveal; compiled shaders are
  cached in `$XDG_CACHE_HOME/delos/hdr-shaders.cache`. First picture: 2–4 ms after the reveal (was about 210 ms).
- **Steam Deck OLED desktop = EDR only.** The panel's EDID declares only SDR, so KWin offers EDR, not HDR
  ([SteamOS#2353](https://github.com/ValveSoftware/SteamOS/issues/2353)). HDR stays available there (the video looks
  richer than SDR); the HDR help text says so. KWin maps the PQ window's peak to the screen's brightest, so the interface's
  white is 0.83 × stream peak × SDR white ÷ brightest (log line `the interface's white on this EDR desktop`), measured
  243–244/255 like SDR, with the video unchanged. Never cap the stream metadata: that made the video about 20 % less saturated.
- **Game Mode (gamescope)** shows full HDR: X11 surface with `ENABLE_GAMESCOPE_WSI=1` (set by DELOS when missing), the
  interface at gamescope's SDR white, the DELOS window hidden while the HDR window is up.
- **Compact stats pill.** The interface layer is transparent, so the presenter blurs the video under the pill itself:
  shell-desktop's `LocalBackdropBlur` reports the pill's rounded rectangle, blur and opacity (`DelosHdrEffect.pill*`).
- **PlayStation** frames never use `LiGetHdrMetadata` (that is the PC host's metadata).
- **Docs:** `linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md`, the HDR section.
- **Game Mode's frame limiter.** SteamOS's Mesa makes GL swaps wait for the display while the limiter is on (`GAMESCOPE_LIMITER_FILE`),
  even at swap interval 0. DELOS removes the variable from its process (`GamescopeLimiter.kt`): an SDR stream in Returnal at 90 Hz
  drew 82-88 of 90 frames with it and 89-90 without. gamescope 3.16's Vulkan layer reads the same variable, so without it
  the HDR stream window keeps its MAILBOX swapchain there; `PacedDraws` gives both windows one draw a refresh.
- **Game Mode input.** Steam hides the Deck's own pad from SDL (`SDL_GAMECONTROLLER_IGNORE_DEVICES`) and gives a virtual
  copy that follows the player's Steam Input layout but has no back buttons. DELOS joins the two into one pad
  (`Pad.steamCopy` in `sdl_controller.cpp`, issue #56): sticks, triggers and buttons from the copy; back buttons, trackpads,
  motion and rumble from the real pad. Only when Steam put the Deck on that list: outside Steam the copy can be silent,
  so the real pad is read alone. `DELOS_STEAM_DECK_FORCE_REAL=1` ignores the copy (diagnostics). gamescope's own focus
  (`GAMESCOPE_FOCUSED_APP`, `GamescopeFocus.kt`) decides whether DELOS takes the pads (not while Steam's menus are open)
  and keeps touches as touches (`STEAM_TOUCH_CLICK_MODE` Passthrough while DELOS has the focus, the old mode given back).
  Never run `gamescopectl <convar>` without a value to read it: on this gamescope a bool convar without a value is set
  to false (it turned HDR output off once).

## 3. Repository layout and branches

| Path | Owner | Rule |
|---|---|---|
| `app/`, `shell-desktop/` | DELOS-android | Equal to Android `main`; changes via DELOS-android pull requests. |
| `linux-desktop/` | DELOS-linux | Host, engine, HDR presenter, packaging, A/B tools. |
| `README.md`, `docs/HANDOFF_LEE.md`, `docs/LINUX_*.md`, `linux-desktop/package/linux/*.md` | DELOS-linux | Keep the Linux versions when merging Android `main`. |
| other `docs/` | mixed | Android docs arrive with merges. |

| Branch | Use |
|---|---|
| `main` | The only development line and the default branch (since 2026-12-06). Base new work on a short branch from it, merge the branch back when it is done and tested, then delete it. |
| `linux-native`, `linux/real-shell` | History: Preview 39 and the earlier line, merged into `main`; kept until the owner removes them. Do not push to them. |
| `lee/backend-fixes` | Lee's lifecycle and benchmark branch; reviewed and partly carried (section 8). |

Remote `android` = DELOS-android; its `main` is merged in regularly (`git merge android/main`). Branch names follow [Conventional Branch](https://conventionalbranch.org)
(`feature/…`, `bugfix/…`). Commits: Conventional Commits, a body explaining why, `Refs: DELOS-STREAM/DELOS-linux#N`.

## 4. Build and test

### On a Mac (compile and shared tests; no stream)

```sh
./gradlew -p shell-desktop test
cd linux-desktop && ./gradlew test -x buildNativeAdapters -x configureMoonlightCore -x buildMoonlightCore -x sdlVideoSmoke \
  -x videoPlacementSmoke -x streamLimitsSmoke \
  -Dorg.gradle.java.installations.paths=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
```

About 50 tests fail on macOS because the native library cannot load there; they pass on Linux.

### On Linux (full build)

JDK 17, CMake, a C/C++ toolchain, pkg-config, SDL2, FFmpeg dev libraries (`libavcodec`, `libavutil`, `libswscale`,
`libavformat`, `libswresample`), Opus, PulseAudio client libraries, OpenSSL, VA-API drivers, and for HDR libplacebo plus
the Vulkan headers and loader.

```sh
cd linux-desktop
./gradlew test createDistributable -PhdrSmokeWindow --console=plain --no-daemon --max-workers=2
bash package/linux/install-user.sh build/compose/binaries/main/app/delos-linux-preview
```

`-PhdrSmokeWindow` also runs the HDR window smoke test (needs a desktop session). It must pass every time.

`-PdelosDebug` makes a debug build (Android's debug build type): `BuildConfig.DEBUG` is true and `BUILD_TYPE` is `debug`, so the
shared debug paths run as in Android's debug build (the debug log level, verbose host logging, Debug info's **Trigger test crash**),
and it adds any debug-only rows of the stream menu (none today: the Pearl net comparison was removed) and, in Settings → About, "XBOX demo data"
with invented consoles and games (`src/debug`, `XboxTester`). Use it for test builds that need them; release packages and the release workflow never pass it.

Every build on Linux makes the XBOX transport (`tools/linux/build-xbox-transport-libs.sh`; needs git, Ninja and the network the first time) and
runs its C tests (`xboxTransportTest`). `releaseJarTest`, part of `test`, opens the XBOX side from the jar a release ships and checks that the
transport and its licences are in it.

### On the Steam Deck

SteamOS has a read-only root, so builds run in the distrobox container `delos-steamos` (never another container: a CMake
cache made in a different container breaks `build/native-build`; delete it then). Over SSH, start them as a user
unit so the window smoke test gets the desktop:

```sh
systemd-run --user --unit delos-build -E WAYLAND_DISPLAY=wayland-0 -E DISPLAY=:0 -E XDG_CURRENT_DESKTOP=KDE \
  bash -lc "distrobox enter delos-steamos -- bash -lc 'cd ~/delos-build/DELOS-linux-native/linux-desktop && \
  DELOS_PACKAGING_JDK=/usr/lib/jvm/java-25-openjdk-amd64 ./gradlew test createDistributable -PhdrSmokeWindow \
  --console=plain --no-daemon --max-workers=2' > ~/delos-build/build.log 2>&1"
```

Install only when DELOS is not running: `ps -eo args | grep -c '^/home/deck/.local/opt/delos-linux-preview/bin'` must be 0.
After a native change that does not take effect, remove `linux-desktop/build`, `.gradle-linux/native` and
`~/.cache/delos/native` and build again. A Gradle task that fails can leave an old distributable in place: check that
the build log says `BUILD SUCCESSFUL` before installing.

Before installing, check the natives **on SteamOS itself**, outside the container (the container's libraries are not the
system's): `bash package/linux/check-native-deps.sh build/compose/binaries/main/app/delos-linux-preview` must print
`PASS`. `install-user.sh` runs the same check and warns. A natives build made on a newer system (a current Arch or
CachyOS with OpenSSL 4 and a newer FFmpeg) needs `libcrypto.so.4` and newer `libavcodec`/`libavutil`/`libswscale`,
which SteamOS does not have: streaming and the controllers then fail ([#18](https://github.com/DELOS-STREAM/DELOS-linux/issues/18)).

### Native libraries at run time

The natives travel in the application JAR and are unpacked at every start to `~/.cache/delos/native/linux-x86_64`, each
compared byte for byte with the JAR's copy (`NativeLibraryBundle.extract`). An adapter unpacked there always takes the
bundled Moonlight core through the same comparison, never a file an older DELOS left in the cache ([#18](https://github.com/DELOS-STREAM/DELOS-linux/issues/18));
the build-tree paths (`build-linux/core`, `delos.*.library`) are for development only. A library the dynamic linker
refuses is logged with the missing file (`Native` lines, e.g. `libdelos-core-bridge.so needs libcrypto.so.4`) and shown as
an error toast for the stream core and the controllers; the trailers, the volume dial and HDR only switch off. Without the
stream core, `libdelos-core-fallback.so` (libc only) supplies MoonBridge's `init`, so the shell keeps working and a
game start ends in the stream's "Couldn't start the stream" result with the missing library as its details.

### Which package for which system

Release packages come from the [Linux release workflow](../.github/workflows/linux-release.yml), run for a `preview-*`/`v*`
tag or by hand; publishing stays manual ([RELEASE_PROCESS.md](../RELEASE_PROCESS.md#release-workflow-and-packages)). Players
install with the DELOS installer (`delos-installer.sh`, `DELOS-Installer.desktop`), which picks the package:

| Package | Built in | Libraries | For |
|---|---|---|---|
| Standard portable archive (`install-user.sh`) | Steam Runtime 3 "sniper" SDK container | Its own newest OpenSSL, FFmpeg (VA-API, dav1d) and libplacebo beside the natives (RUNPATH `$ORIGIN`, `tools/linux/build-bundled-natives.sh`); SDL2, PulseAudio, Opus, VA-API, Vulkan, X11/Wayland and GL from the system | SteamOS and every x86-64 distribution with glibc 2.31 or newer |
| Arch package (`package-arch.sh`) | `archlinux` container | The system's (pacman resolves them) | Arch, CachyOS, Manjaro, EndeavourOS |
| Flatpak (`package-flatpak.py`) | `archlinux` container, from the Arch build | Its own on the Freedesktop runtime | Any distribution with Flatpak |

The workflow fails when `check-native-deps.sh` finds a library missing for the portable archive in sniper's platform image
(the graphics stack, `libGLESv2.so.2`, comes from the host there). A local build (above) links the build system's own
libraries and fits only systems with the same versions; `check-native-deps.sh` on the target shows it.

### Logs

- App log: `~/.local/share/delos/files/diagnostics/diag-0.log` (`HDR window shown …` counter lines every 5 s).
- Native HDR lines (`[DELOS HDR] …`) go to the unit's journal: `journalctl --user --since -10min | grep "DELOS HDR"`. Every 5 s
  `passes in 5 s: …` splits the HDR window's render time per draw: `composeMs` (libplacebo's composition, Ambient mode's copy
  included) and the DELOS output's turns, each waiting for the GPU on the presenter's thread: `stageCopyMs` (the stream copy and
  the wait before GL reads it), `stageGlMs` (DELOS Pearl, Sharpen only or DELOS Tide with their `glFinish`) and `stageDeliverMs`
  (the result's copy back).

## 5. A/B method

- `delos-linux-preview --ab-stream <s> [--ab-menu] [--ab-pacing 0..5] [--app <name>]` streams one app (Desktop unless
  named), records `[A/B native] sample …` lines and ends with Quit game. `--ab-menu` opens and closes the menu in the
  second half; `--ab-pacing` picks the frame pacing mode (0 Lowest latency, 1 Balanced, 3 Smoothest, 4 Fast V-Sync,
  5 Phase lock). `DELOS_HDR=off` gives the SDR run of the same build.
- Moving content is required: TestUFO full screen on the PC, or Lee's 60 fps fixture in
  `linux-desktop/package/linux/benchmark/`. A static desktop sends fewer frames (capture on change) and measures nothing.
- Screenshots during a run: `spectacle -b -n -f -o <file>` as a user unit in the desktop session.
- Reference client: Moonlight Qt (Flatpak) with the same settings.

### Results, Steam Deck OLED, 2026-12-05 (TestUFO, 1280×720 at 90 Hz, menu toggled)

| Frame pacing | | drops | drawn fps | 1 % low | frame wait | render |
|---|---|---|---|---|---|---|
| Lowest latency | HDR | 8 | 89.7 | 34.4 | 0.11 ms | 3.30 ms |
| | SDR | 44 | 88.5 | 21.1 | 0.78 ms | 4.93 ms |
| Fast V-Sync | HDR | 10 | 88.9 | 34.9 | 3.46 ms | 1.38 ms |
| | SDR | 80 | 87.8 | 18.1 | 3.41 ms | 2.72 ms |
| Phase lock | HDR | 14 | 89.7 | 35.3 | 4.57 ms | 1.19 ms |
| | SDR | 448 | 73.3 | 7.9 | 2.14 ms | 3.91 ms |

HDR now beats the SDR path everywhere; the SDR path's Phase lock result is an open SDR problem. Earlier SDR results
against Moonlight Qt (2026-12-04) are in [#6](https://github.com/DELOS-STREAM/DELOS-linux/issues/6).

## 6. Test devices and the PC

- **Steam Deck OLED** (`ssh deck`, SteamOS): the main Linux test device. You may stop DELOS there with SIGTERM.
- **PC:** Windows with Vibepollo. Stream the "Desktop" app only; leave TestUFO full screen for A/B runs. One stream at a
  time.
- **PlayStation 5:** only with the owner; end with Disconnect.
- DELOS is in the Deck's Steam library as a non-Steam app with the final artwork; the DELOS installer adds the shortcut
  and its artwork ([#24](https://github.com/DELOS-STREAM/DELOS-linux/issues/24)).

## 7. Open work (check each issue's latest comments first)

| Issue | What |
|---|---|
| [#14](https://github.com/DELOS-STREAM/DELOS-linux/issues/14) | Deck checks: mouse capture under gamescope, Steam's on-screen keyboard characters, no double input in Desktop Mode, R3 interface language in Game Mode. |
| [#5](https://github.com/DELOS-STREAM/DELOS-linux/issues/5) | Packaging: the Arch package and Flatpak are built by the release workflow; AUR publication and Flatpak distribution remain. |
| [#31](https://github.com/DELOS-STREAM/DELOS-linux/issues/31) | PSN token key in a Secret Service keyring (libsecret) when one runs. |
| [#26](https://github.com/DELOS-STREAM/DELOS-linux/issues/26) | Port per-game aspect ratio from the WSGF database (after Android). |
| "Known leftovers" above | FFmpeg guard, JNI under the decoder lock, HDR zoom, the two flaky draw-rate tests. |
| [DELOS-android#116](https://github.com/DELOS-STREAM/DELOS-android/issues/116), [#170](https://github.com/DELOS-STREAM/DELOS-android/issues/170) | Pearl research (the stream QP is plumbed, not yet used) and desktop upscaler research. |
| [DELOS-android#176](https://github.com/DELOS-STREAM/DELOS-android/issues/176) | Parity sweep across Android, Apple and Linux. |

Not wanted on Linux: the companion screen.

## 8. What was taken from Lee's work

Every carried item credits Lee in its commit and changelog line (`(by [@waspsoton](https://github.com/waspsoton))`).

- From `linux-native`: delos-common-c built for Linux; the native connection and launch; pinned HTTPS and validated
  discovery; `FfmpegVideoDecoder` and the decoder ranking; **zero-copy VA-API → dma-buf → EGL** (`6e0dc6de5`) with the
  context-owning render thread (`77f1091b2`); the audio renderer lifecycle; SDL controller events and rumble; input
  forwarding; the diagnostics script.
- From `lee/backend-fixes`: stream admission until the previous one has stopped (`1deaa7049`); missing A/B numbers not
  recorded as zero (`10e0b6859`); the moving 60 fps fixture and manifest runner (`36cea7a71`, `345905df8`); a stream
  whose decoder never delivers fails (`fff4f5e68`); keys released when the menu opens (`d6e6cd37a`); slow stops logged
  (`5574807da`).
- Not carried: the worker IPC and service (the worker is removed).

## 9. Port workflow

1. Android first: design, owner decision, build and merge on DELOS-android.
2. Each Android change that matters elsewhere gets a port issue per platform; Linux port issues go to Lee.
3. Shared code changes only through DELOS-android; raise Linux needs there (a missing hook, a blocking Android import).
4. Linux-only work: branch, tests, merge into `main` (Lee merges, as the main maintainer).
5. Linux improvements that belong on every platform are listed on DELOS-android#176 and ported back.

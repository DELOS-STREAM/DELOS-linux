# DELOS for Linux: maintainer handoff (read this first)

Updated 2026-12-06. For Lee ([@waspsoton](https://github.com/waspsoton)) and the agents (Codex) working with him. Read this
whole file before touching code, then [AGENTS.md](../AGENTS.md). The GitHub issues are the live state. This file explains
the system, the rules and how to work. Tracking issue: [#4](https://github.com/DELOS-STREAM/DELOS-linux/issues/4).

**Status: not ready for release yet, but close.** The interface, the stream engine, HDR, Game Mode and the Steam Deck
controls work on the owner's Steam Deck OLED. What still stands before a first release: the open items of section 7
(above all the owner's desktop (KDE) check of the HDR window fixes, packaging
[#5](https://github.com/DELOS-STREAM/DELOS-linux/issues/5) and Steam setup
[#11](https://github.com/DELOS-STREAM/DELOS-linux/issues/11)). No release, version or tag without the owner's word.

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
9. **Docs and changelog** change in the same commit as the behaviour. Changelog lines are short and plain, for players.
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
| Video (HDR) | **One HDR window** (SDL + Vulkan + libplacebo) for the whole HDR stream, from the launch tunnel to the exit. The interface is recorded as Skia pictures on the UI thread and replayed by the presenter thread, the only Vulkan user. | `hdr_presenter*.cpp`, `HdrStreamWindow.kt`, `HdrOverlayScene.kt`, `HdrEntrance.kt` |
| PyroWave | Vulkan decode → GL zero copy, CPU fallback; SDR only (HDR is a follow-up). | `pyrowave*` |
| Frame pacing | One shared implementation for both presenters: Lowest latency (default), Balanced, Smoothest, Fast V-Sync, Phase lock (PC streams only, never PlayStation). | `StreamPacing`, `PacedDraws`, `WindowPacingMode.kt`, `LinuxPhaseLock.kt` |
| Audio | Opus → PulseAudio protocol (PipeWire works); stereo, 5.1 and 7.1 with stereo downmix; Auto asks for the default sink's channels (`SurroundAuto.kt`, the sink followed by `SystemVolume`); the statistics' Audio reading. | `linux_audio_renderer.cpp` |
| Input | Keyboard, mouse, SDL pads with rumble; held keys released on focus loss and menu open. **Steam Deck:** R4 = stream menu (also closes it), L4 = Guide, R5 = mouse emulation, L5 = Task View. **Trackpads** ([#19](https://github.com/DELOS-STREAM/DELOS-linux/issues/19)): right = mouse (press = left click, hold = drag), left = wheel with natural scrolling, the content following the finger (press = right click); a touch never clicks. The pads have no switch: a press is the finger's pressure (SDL's touchpad pressure) rising to 0.08 and letting go below 0.045, measured against Steam's own click (`trackpadPressDown`, `pressTrackpads`, tested with recorded pressure in `deck-trackpad-pressure.txt`); the firmware's click bit (about 0.27) counts too. The finger is smoothed over about 35 ms, movement below 0.1 pad widths/s is ignored (the pads' jitter) and the speed is accelerated (mouse 0.35x to 1.25x of 1200 px per pad width, wheel 0.4x to 4.5x of ten notches); the wheel is a flywheel whose speed eases towards the finger's over 200 ms along its main axis only, takes the finger's speed on a flick and spins on after the lift, and a flick of the mouse rolls on as a trackball (`GlideFriction`, `driveFlywheel`, tested with recorded Deck samples in `deck-trackpad-probe.txt`); the Deck's own haptic command (`SDL_GameControllerSendEffect`, feature report 0xEA) ticks each wheel notch and every 80 px of pointer movement and clicks when a press goes down and when it comes up. In Game Mode the same trackpads drive the shell: `SdlController.setShellPointer` makes the native side send pointer, wheel and button events, which reach Compose as a mouse through `ComposeTouch`; Steam's own mouse from the same fingers is dropped, and `TrackpadCursor` draws the pointer (gamescope shows none), hidden 3 s after the last trackpad input or when another input kind takes over. Non-PS pads report as Steam/Xbox type with no motion by default (Vibepollo's DualSense emulation stole game audio); gyro is opt-in ("Gyroscope on other gamepads"). **Game Mode:** Steam's `SDL_GAMECONTROLLER_IGNORE_DEVICES` hides the Deck's own pad (28de:1205); DELOS removes it from the list and skips Steam Input's virtual copy, which has no back buttons. gamescope turns touches into a mouse unless its touch mode is Passthrough: while DELOS has gamescope's focus it writes `STEAM_TOUCH_CLICK_MODE` 4 on every root that holds a mode and gives the old mode back when it loses the focus or ends (`GamescopeTouchMode.kt`). | `streaming/StreamInput.kt`, `input/`, `sdl_controller.cpp`, `PadMenuButtons.kt` |
| PlayStation | Remote Play through the shared `PsConnection`. | `PsStreamHost.kt` |
| Other ports | Stats overlay (Full and Compact, all 33 readings), Ambient mode, volume dial (libpulse), packet-loss prevention, stream screenshots (`$XDG_PICTURES_DIR/DELOS`, fallback `~/Pictures/DELOS`). | shared code plus Linux producers |

Older documents (`PROJECT_STATE.md`, `HANDOVER.md`, `PORTING.md`, `BUGS.md`, `DECISIONS.md`) describe the earlier
preview line with its own UI and the worker. They are history; where they disagree, this file and the code win.

## 2. HDR in detail (the hardest part; read before touching it)

- **Detection.** HDR is offered where the window's Vulkan surface lists HDR10 and the PC streams HEVC Main10 or AV1 10-bit.
  `DELOS_HDR=off` never offers it, `DELOS_HDR=force` forces it for tests.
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
- **Game Mode input.** Steam hides the Deck's own pad from SDL (`SDL_GAMECONTROLLER_IGNORE_DEVICES`); DELOS takes it off
  the list and skips Steam Input's virtual copy, which has no back buttons (`sdl_controller.cpp`). gamescope's own focus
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
| `main` | The development line and the default branch (since 2026-12-06). Base new work on a branch from it and merge the branch back when it is done and tested. |
| `linux-native`, `linux/real-shell` | The former development line, merged into `main`; kept until the owner removes them. Do not push to them. |
| `lee/backend-fixes` | Lee's lifecycle and benchmark branch; reviewed and partly carried (section 8). |

Remote `android` = DELOS-android; its `main` is merged in regularly (`git merge android/main`). Branch names follow [Conventional Branch](https://conventionalbranch.org)
(`feature/…`, `bugfix/…`). Commits: Conventional Commits, a body explaining why, `Refs: DELOS-STREAM/DELOS-linux#N`.

## 4. Build and test

### On a Mac (compile and shared tests; no stream)

```sh
./gradlew -p shell-desktop test
cd linux-desktop && ./gradlew test -x buildNativeAdapters -x configureMoonlightCore -x buildMoonlightCore -x sdlVideoSmoke \
  -Dorg.gradle.java.installations.paths=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
```

About 15 tests fail on macOS because the native library cannot load there; they pass on Linux.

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
- Native HDR lines (`[DELOS HDR] …`) go to the unit's journal: `journalctl --user --since -10min | grep "DELOS HDR"`.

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
- DELOS is in the Deck's Steam library as a non-Steam app with the final artwork (manual for now; automation is
  [#11](https://github.com/DELOS-STREAM/DELOS-linux/issues/11)).

## 7. Open work (check each issue's latest comments first)

| Issue | What |
|---|---|
| [#7](https://github.com/DELOS-STREAM/DELOS-linux/issues/7) | HDR: the owner's desktop (KDE) check of the HDR window fixes; PS5 in Game Mode; an HDR TV through the dock; PyroWave HDR. Game Mode verified 2026-12-06: Steam Deck back buttons, touch, audio, statistics trace, focus after a stream, Steam's menus. |
| [#10](https://github.com/DELOS-STREAM/DELOS-linux/issues/10) | Parity gaps from the 2026-12-05 item-by-item audit: backlight brightness, zoom and touch sensitivity, PS session parking, settings that do nothing on Linux (implement or hide), metered bitrate, Warp pacing, VRR, diagnostics share. |
| [#11](https://github.com/DELOS-STREAM/DELOS-linux/issues/11) | Add DELOS to Steam from the installer and settings, with cover, wide, hero and logo (`Delos-wt/steam-art`, final F2 set). |
| [#9](https://github.com/DELOS-STREAM/DELOS-linux/issues/9) | Screenshots: implemented; needs one verified save on the Deck. |
| [#5](https://github.com/DELOS-STREAM/DELOS-linux/issues/5) | Packaging: Arch package and Flatpak (Flatpak is the main route for SteamOS and Bazzite). |
| [#6](https://github.com/DELOS-STREAM/DELOS-linux/issues/6) | Engine: SDR path 1 % low, loss recovery, audio backlog guard. |
| [#8](https://github.com/DELOS-STREAM/DELOS-linux/issues/8), [#2](https://github.com/DELOS-STREAM/DELOS-linux/issues/2), [#3](https://github.com/DELOS-STREAM/DELOS-linux/issues/3) | Earlier parity and platform-layer work. |
| [DELOS-android#170](https://github.com/DELOS-STREAM/DELOS-android/issues/170) | Upscaling and frame generation on Linux wait for this research (a better PC algorithm first). |
| [DELOS-android#176](https://github.com/DELOS-STREAM/DELOS-android/issues/176) | Parity sweep across Android, Apple and Linux. |

Not wanted on Linux: on-screen touch controls, the companion screen.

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

# DELOS for Linux: maintainer handoff

## Purpose

This document hands DELOS for Linux to its maintainer, Lee ([@waspsoton](https://github.com/waspsoton)). It states what
the port is on branch `linux/real-shell` as of 2026-12-04, how it is built, tested and measured, what was taken from
Lee's branches, what is open, and how Android changes reach Linux. The rules for agents working in this repository
are in [AGENTS.md](../AGENTS.md). Tracking issue: [DELOS-linux#4](https://github.com/DELOS-STREAM/DELOS-linux/issues/4).

## 1. What DELOS for Linux is now

DELOS for Linux runs the **Android shell itself** on Compose for Desktop, and streams with **Android's own stream
core** in process. It is not a redesign and no longer a separate Linux UI.

| Part | What it is | Where |
|---|---|---|
| Shared shell | Android Kotlin/Compose sources compiled unchanged for the desktop. The list of shared files is `shell-desktop/shared-sources.txt` (tests: `shared-tests.txt`); desktop twins of Android-only files live in `shell-desktop/src/main/kotlin`. `python3 shell-desktop/grow.py` adds every file that builds. | `app/src/main/java/...`, `shell-desktop/` |
| Linux host | Window, fullscreen, settings store, discovery, pairing transport, the stream screen around the shared UI. | `linux-desktop/src/main/kotlin/com/limelight/desktop/` |
| Engine | In-process stream engine: Android's `MoonBridge` JNI and delos-common-c (the same core as Android), built for Linux; default engine. The Moonlight Qt worker remains selectable for A/B only (`--engine worker`) and is to be removed ([#6](https://github.com/DELOS-STREAM/DELOS-linux/issues/6)). | `linux-desktop/src/native/moonlight_core_bridge.cpp`, `linux_moonbridge.h`, `streaming/NativeStream.kt`, `streaming/StreamEngine.kt` |
| Video | FFmpeg decode with VA-API first. GPU frames stay on the GPU: **Lee's VA-API surface export** (`vaExportSurfaceHandle` → dma-buf → EGL image) feeds GL planes that the Compose stream screen draws; a CPU path is the fallback behind a capability chain. | `ffmpeg_video_decoder.cpp`, `va_surface_export.cpp`, `video_gl_frames.cpp`, `egl_dma_buf_renderer.cpp` |
| Pacing | Moonlight Qt's model: each frame is drawn on arrival, the newest decoded frame wins at each draw, the compositor latches it (`bf9f189de`, `05003d34f`). | `streaming/NativeStream.kt`, `streaming/StreamScreen.kt` |
| Arrival effect | The end of the shared launch tunnel poses the stream's picture as on Android (`ed04a530f`). | shared `StreamLoader.kt` + `StreamScreen.kt` |
| Trailers | Steam trailers in the overview viewer decode through the system FFmpeg, best quality first, stepping down on stalls. | `trailer_decoder.cpp`, `trailer_jni.cpp` |
| Input | Keyboard, mouse (absolute, wheel), SDL game controllers with arrival events and rumble; held keys and buttons are released on focus loss and when the stream menu opens; the shared touch and pad gestures (side menu, stream menu swipe). | `streaming/StreamInput.kt`, `input/`, `sdl_controller.cpp` |
| Audio | Opus → PulseAudio protocol (PipeWire works). | `linux_audio_renderer.cpp` |

Older Linux documents (`PROJECT_STATE.md`, `HANDOVER.md`, `PORTING.md`, `BUGS.md`, `DECISIONS.md`) describe the
`linux-native` preview line with its own UI and the worker. They are history; where they disagree with this document,
this document and the code on `linux/real-shell` are current.

## 2. Repository layout and branches

| Path | Owner | Rule |
|---|---|---|
| `app/` | DELOS-android | Must equal Android `main`. Change it only through a pull request to [DELOS-android](https://github.com/DELOS-STREAM/DELOS-android), then merge Android `main` here. |
| `shell-desktop/` | DELOS-android | The shared-source lists, twins and the desktop gate; changed with Android too. |
| `linux-desktop/` | DELOS-linux | The Linux host, engine, packaging, A/B tools. |
| `docs/` | mixed | Android docs arrive with merges; Linux docs: this file, `docs/LINUX_*.md`, `linux-desktop/package/linux/*.md`. |

| Branch | Use |
|---|---|
| `linux/real-shell` | Current development line: the shared shell plus the in-process engine. Base new work on it. |
| `linux-native` | The older preview line (own UI, worker by default; Previews up to 32). Not developed further. |
| `main` | Mirror of Android `main` for the fork. Never push to it. |
| `lee/backend-fixes` | Lee's lifecycle and benchmark branch; reviewed and partly carried (section 5). |
| `engine/moonbridge`, `deck/current` | Intermediate branches of the lead; merged into `linux/real-shell`. |

Work on a branch named per [Conventional Branch](https://conventionalbranch.org) (`feature/...`, `bugfix/...`) and open
a pull request into `linux/real-shell`.

## 3. Build and test

### On a Mac (compile and shared tests only; no stream)

```sh
./gradlew -p shell-desktop test            # the shared shell gate (also run by DELOS-android)
./linux-desktop/gradlew compileKotlin --console=plain
```

### On Linux (full build)

JDK 17, CMake, a C/C++ toolchain, pkg-config, SDL2, FFmpeg development libraries (`libavcodec`, `libavutil`,
`libswscale`, `libavformat`, `libswresample`), Opus, PulseAudio client libraries, OpenSSL and VA-API drivers.

```sh
./linux-desktop/gradlew test createDistributable --console=plain --no-daemon --max-workers=2 \
    -x buildMoonlightQtWorker -x verifyPinnedPreview27Worker
cd linux-desktop && bash package/linux/install-user.sh build/compose/binaries/main/app/delos-linux-preview
~/.local/opt/delos-linux-preview/bin/delos-linux-preview
```

The two `-x` options skip rebuilding and verifying the Moonlight Qt worker; drop them when the worker is needed for an
A/B. The diagnostic log is `~/.local/share/delos/files/diagnostics/diag-0.log`.

### On the Steam Deck

SteamOS has a read-only root, so the build runs in a distrobox container named `delos-steamos` (Debian/Ubuntu based,
with the packages above and OpenJDK 25 for packaging). The install and the run happen on the Deck itself:

```sh
cd ~/delos-build/DELOS-linux-native
git fetch --depth 80 origin linux/real-shell:refs/remotes/origin/linux/real-shell
git checkout -B linux/real-shell origin/linux/real-shell
distrobox enter delos-steamos -- bash -lc "cd ~/delos-build/DELOS-linux-native && \
  DELOS_PACKAGING_JDK=/usr/lib/jvm/java-25-openjdk-amd64 ./linux-desktop/gradlew test createDistributable \
  --console=plain --no-daemon --max-workers=2 -x buildMoonlightQtWorker -x verifyPinnedPreview27Worker"
cd linux-desktop && bash package/linux/install-user.sh build/compose/binaries/main/app/delos-linux-preview
```

Started from SSH, run the app as a user unit in the desktop session so it gets the display:

```sh
systemd-run --user --unit delos-shot -E WAYLAND_DISPLAY=wayland-0 -E DISPLAY=:0 -E XDG_CURRENT_DESKTOP=KDE \
  $HOME/.local/opt/delos-linux-preview/bin/delos-linux-preview
```

After a native change that does not seem to take effect, remove `build-linux`, `linux-desktop/build`,
`.gradle-linux/native` and `~/.cache/delos/native` and build again.

## 4. A/B method and results

### Method

- `delos-linux-preview --fullscreen --ab-stream <seconds> --engine native|worker [--app <name>]` streams one app (Desktop
  unless named), records `[A/B]` samples in the diagnostic log and ends with Quit game.
- `linux-desktop/package/linux/delos-ab-report.sh` shows the last native and worker summaries side by side;
  `delos-ab-report.sh run MANIFEST` runs rounds with the engine order turned every round and keeps the evidence in a
  private results directory (manifest example: `benchmark/ab-manifest.example`).
- Source: Lee's moving 60 FPS fixture in `linux-desktop/package/linux/benchmark/` (`make-moving-source.py`,
  `serve-moving-source.py`, `player.html`, `check-moving-source.py`; method in its
  [README](../linux-desktop/package/linux/benchmark/README.md)). A static Desktop measures the source, not the engine.
  TestUFO full screen on the PC was used for today's runs.
- Reference: official Moonlight Qt (Flatpak `com.moonlight_stream.Moonlight`) with the same settings, e.g.
  `flatpak run com.moonlight_stream.Moonlight stream <host> Desktop --resolution 1280x800 --fps 90 --bitrate 200000 --video-codec H.264 --display-mode fullscreen`,
  with its statistics overlay and the process CPU sampled with `top`.
- Rules (Lee's): no RDP/remote-desktop client or screen capture during a run, display awake, same settings and scene for
  both, long runs, unavailable numbers are recorded as missing, never as zero.

### Results, Steam Deck OLED, 2026-12-04

TestUFO, 1280x800 at 90 Hz, H.264, 200 Mbit/s, ended with Quit game. Full tables in the comments of
[#6](https://github.com/DELOS-STREAM/DELOS-linux/issues/6).

| Metric | Moonlight Qt | DELOS, CPU colour conversion | DELOS, zero copy | DELOS, zero copy + pacing |
|---|---|---|---|---|
| Received / drawn fps | 89.7 / 89.5 | 90 / 84–88 | 90 / 89.5 | 89.7 / 89.6 |
| Decode | 0.56 ms | ~10 ms | 0.53 ms | 0.54 ms |
| Frame queue / wait | 3.42 ms | ~8 ms | 10.7 ms (p95 12.1) | 0.26 ms (p95 0.34) |
| Render (draw → swap) | 1.58 ms | n/a | n/a | 3.47 ms |
| Drops in ~88 s | – | – | 43 | 10 |
| 1 % low avg | – | 38–44 | 51 | 53 (worst sample 7.4) |
| CPU | – | ~80 % | 29 % | 27 % |

Decode equals Moonlight's and the frame wait is below Moonlight's queue delay. Still behind: 1 % low dips and the
draw-to-swap time.

## 5. What was taken from Lee's work

Every carried item credits Lee in its commit and changelog line (`(by [@waspsoton](https://github.com/waspsoton))`).

From `linux-native` (engine foundation, kept):
- delos-common-c built for Linux from the Android submodule; the native connection, launch with `rikey`/`rikeyid`,
  input IV rule, `GfeVersion`/codec-mode fields, pinned HTTPS and validated discovery.
- `FfmpegVideoDecoder` (VA-API first, map before transfer, decoder mutex, counters), `LinuxGraphicsEngine` decoder
  ranking and overrides (`DELOS_VAAPI_DEVICE`, `DELOS_DRM_DEVICE_DIR`, `DELOS_VIDEO_PRESENTATION`).
- **Zero-copy VA-API → dma-buf → EGL** (`6e0dc6de5`) and the context-owning render thread (`77f1091b2`): the main speed
  asset; its surface export is the base of the GPU path that the DELOS stream screen now draws (`9852862a2`).
- `LinuxAudioRenderer` with its serialized lifecycle; SDL controller arrival events, rumble, multi-controller events;
  keyboard/mouse forwarding, wheel, release on focus loss; termination gate; idempotent close; native library bundle;
  diagnostics script.

From `lee/backend-fixes` (reviewed 2026-12-04):
- A new stream waits until the previous one has fully stopped (admission until reap; `1deaa7049`, Android `5d8f5b04a`).
- Unavailable A/B numbers are not recorded as zero (`10e0b6859`).
- The moving 60 FPS fixture and readiness gate (`36cea7a71`) and the manifest runner with rotated engine order (`345905df8`).
- A stream whose decoder never delivers a frame fails to start (`fff4f5e68`).
- Keys and mouse buttons held when the stream menu opens are let go (`d6e6cd37a`).
- A connection stop over 2 s is logged (`5574807da`).

Not carried: the worker IPC, the API 2 service, worker process ownership and worker patches; they end with the worker.

## 6. Open work

- [#6](https://github.com/DELOS-STREAM/DELOS-linux/issues/6) Engine by default, then remove the worker. Open in the
  stream path: the 1 % low dips and the draw-to-swap time above; loss recovery with reference-frame invalidation;
  thread priorities and an audio backlog guard; surround channel maps; AV1, HEVC Main10/HDR and 4:4:4; several pads with
  motion, touchpad, LED and adaptive triggers; relative mouse with pointer capture; the stats overlay; then deleting the
  worker, its submodule, patch, build tasks and packaging parts.
- [#5](https://github.com/DELOS-STREAM/DELOS-linux/issues/5) Packaging: Arch package and Flatpak.
- [#3](https://github.com/DELOS-STREAM/DELOS-linux/issues/3) Platform layer, more shared shell files.
- [#2](https://github.com/DELOS-STREAM/DELOS-linux/issues/2) Parity with the Mac app.
- [DELOS-android#176](https://github.com/DELOS-STREAM/DELOS-android/issues/176) Parity sweep: what Linux improved is
  brought back to Android and Apple.

Check each issue's latest comments before starting; the issue, not this list, is the live state.

## 7. Port workflow

1. **Android first.** A feature or fix is designed (prototypes, owner decision), built and merged on DELOS-android. Linux
   never redesigns; it ports the merged Android code 1:1: same logic, names and numbers, with Android `File.kt:line`
   references in the commit and the issue.
2. **Port issues.** Every Android change that matters to the other platforms gets a port issue per platform. Linux port
   issues are assigned to Lee; Apple stays with the lead.
3. **Shared code** (`app/`, `shell-desktop/`) changes only through a DELOS-android pull request. A Linux need in shared
   code (a missing hook, an Android import blocking a shared file) is raised there.
4. **Linux-only work** (engine, window, packaging) happens here, on a branch, with tests, in a pull request into
   `linux/real-shell`.
5. **Only where a technical limit prevents a port** is a Linux-specific solution designed; the limit is recorded in the
   issue and the docs.
6. **Parity sweep.** Linux improvements that belong on all platforms are listed in
   [DELOS-android#176](https://github.com/DELOS-STREAM/DELOS-android/issues/176) and ported back.

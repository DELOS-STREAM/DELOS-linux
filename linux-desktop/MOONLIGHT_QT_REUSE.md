# Moonlight Qt native streaming reuse investigation

## Reference reviewed

- Moonlight Qt tag `v6.2.0`, commit `de2467e433821664cdd2224aad8c89a625be1ad9`.
- Upstream license: GPL-3.0; the DELOS tree is GPL-3.0-or-later, so adaptation can
  be distributed under GPL-3.0-or-later while retaining Moonlight copyright and
  license notices and marking modified files. Any future binary distribution
  must ship the applicable Moonlight source/corresponding-source offer and notices.
- The Qt application is not a small decoder library: its session, SDL window,
  input, frame pacing, FFmpeg decoders, audio and renderers are integrated across
  the app target. Extracting only the renderer would recreate difficult window,
  thread, frame lifetime and session ownership boundaries.

## Reuse boundary

`MoonlightQtWorker` is the default streaming engine for Preview 24. Selecting a
real host app starts the bundled `delos-stream-worker` internally. A small
patch to the pinned upstream CLI adds worker mode: the Qt/QML window and
Moonlight dialogs stay hidden, while the established SDL window, FFmpeg
decoder, VA-API/EGL/DMA-BUF renderer, frame pacer, audio and input stack own the
gameplay session. DELOS retains its own screens and consumes explicit worker
error records from its private log. The old DELOS-native renderer remains
available with `DELOS_STREAM_ENGINE=native` as a rollback/diagnostic route.

The worker is built from the pinned v6.2.0 submodule plus
`native/moonlight-qt-delos-worker.patch`. The build script enforces at most two
jobs. The binary is bundled in the application JAR and extracted with
owner-only permissions into the XDG cache. No external Moonlight installation
or temporary source/build directory is needed at runtime; Qt and multimedia
libraries remain package dependencies.

The adapter creates a private temporary XDG settings profile containing the
existing DELOS client certificate, a PEM encoding of its existing private key,
the existing 16-digit client ID, the pinned GameStream server certificate, and
the selected real host application. Its settings directory is owner-only and
removed when the worker exits. The worker log is stored under
`$XDG_STATE_HOME/delos/moonlight-worker/` (or
`~/.local/state/delos/moonlight-worker/`); logs do not intentionally include
private keys or pairing secrets. No credentials are put in command arguments.
The subprocess uses the upstream launch/resume logic. DELOS verifies server
state and asks before quitting a different running game. Normal Disconnect
disables `quitAppAfter` and does not pass `--quit-after`, so the host game
remains running. Host discovery and artwork requests pause during the session.
Worker errors are reported in DELOS rather than Moonlight dialogs.

To override the bundled worker during development:

```sh
DELOS_MOONLIGHT_WORKER=/path/to/delos-stream-worker \
./linux-desktop/gradlew run --console=plain
```

The stream settings in DELOS are passed to the worker, including resolution,
frame rate, bitrate, fullscreen/windowed mode, H.264/HEVC, hardware/software
decoding, stereo/surround audio. Moonlight Qt v6.2.0 accepts hardware/software
decoder choices but does not expose the DELOS-specific automatic decoder list;
`AUTO` maps to Moonlight's `auto` choice; an explicit DELOS software preference
maps to Moonlight's `software` choice.

## Dependency findings

The reference build on this development host succeeded with at most two jobs.
The full Moonlight Qt target dynamically links Qt 6 Core, Gui, Qml, Quick,
QuickControls2, Network, Svg and DBus; SDL2/SDL2_ttf; FFmpeg libavcodec,
libavutil and libswscale; OpenSSL; Opus; and available platform graphics/audio
libraries. On the current Linux build, enabled optional components additionally
include VA-API (X11/Wayland/DRM), libdrm, EGL/GLES, Vulkan/libplacebo and Wayland
client integration. Exact runtime requirements depend on the build's detected
features. The tested executable in `/tmp/delos-moonlight-build/app/moonlight`
is research output only and is not committed or packaged.

The executable still contains upstream Qt/QML resources because the session
launcher depends on that application target. Worker mode hides its QML window
and bypasses dialogs; this is an internal process adaptation, not an extracted
decoder library. A slimmer target may reduce package size after physical DELOS
gameplay is verified.

## Verification status and limits

- Upstream Moonlight Qt v6.2.0 source compiled and linked on this host with the
  available native graphics/audio feature set using `make -j2 release`.
- DELOS adapter tests validate the generated command, host/application record,
  client identity fields, pinned certificate placement, fullscreen and decoder
  arguments. `./linux-desktop/gradlew test jar --console=plain --no-daemon
  --max-workers=1 --offline` passed; the SDL dummy renderer smoke passed 24/24.
- A user-provided earlier worker log records an approximately 68-second real
  1080p60 session with VA-API/EGL, audio and Xbox Elite input, with about 58.22
  reported render FPS. It used the opt-in worker. Preview 24 makes the bundled
  route default; repeat the DELOS-owned flow on CachyOS before acceptance.
- Hidden-QML behavior, failure recovery, no-repeat pairing, controller return,
  repeated sessions and packaged runtime dependencies require physical testing.
- AMD, NVIDIA, multi-GPU, X11, other Wayland compositors, and other distributions
  remain untested. This experiment does not claim broad hardware compatibility.

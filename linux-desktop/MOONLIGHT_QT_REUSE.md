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

`MoonlightQtWorker` is an experimental child-process adapter. When explicitly
enabled with `DELOS_STREAM_ENGINE=moonlight-qt`, selecting a real host app starts
the Moonlight Qt `stream` command in its own process. Moonlight then owns its
proven SDL window/context, FFmpeg decoder, VA-API/EGL/DMA-BUF renderer, frame
pacer, audio and remote controller lifecycle. DELOS continues to own host and
library UI, and hides its window while the child session is active. The child
exits after streaming (`--quit-after`), after which DELOS restores the library.
The normal DELOS native streaming path remains the default and rollback path
until physical testing verifies the worker end-to-end.

The adapter creates a private temporary XDG settings profile containing the
existing DELOS client certificate, a PEM encoding of its existing private key,
the existing 16-digit client ID, the pinned GameStream server certificate, and
the selected real host application. Its settings directory is owner-only and
removed when the worker exits. The worker log is stored under
`$XDG_STATE_HOME/delos/moonlight-worker/` (or
`~/.local/state/delos/moonlight-worker/`); logs do not intentionally include
private keys or pairing secrets. No credentials are put in command arguments.
The subprocess uses the upstream launch/resume logic, including confirmation
before quitting a different running game. Host and artwork discovery are
stopped/paused during the session.

Run the experiment from a graphical Linux session after building Moonlight Qt
v6.2.0 with its native dependencies:

```sh
DELOS_STREAM_ENGINE=moonlight-qt \
DELOS_MOONLIGHT_WORKER=/path/to/moonlight \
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

The reference's CLI still contains its Qt/QML shell and brings it up for
connection/error dialogs; it is therefore a process isolation experiment, not a
minimal-runtime solution. A release-quality design should build a DELOS-named
worker target from the licensed upstream session/renderer sources, remove the
unneeded Moonlight menus and settings UI, keep the process boundary, and package
the resulting worker plus its license/source notices. That source extraction
must preserve relevant per-file copyright notices, include Moonlight's GPL-3.0
license, retain third-party notices and be reviewed before public release.

## Verification status and limits

- Upstream Moonlight Qt v6.2.0 source compiled and linked on this host with the
  available native graphics/audio feature set using `make -j2 release`.
- DELOS adapter tests validate the generated command, host/application record,
  client identity fields, pinned certificate placement, fullscreen and decoder
  arguments. `./linux-desktop/gradlew test jar --console=plain --no-daemon
  --max-workers=1 --offline` passed; the SDL dummy renderer smoke passed 24/24.
- No child stream was started. Configuration compatibility with the actual
  Moonlight executable, remote launch, controller handoff, audio, video, teardown
  and the user's physical Sunshine host still require a controlled live test.
- Moonlight Qt's QML confirmation/progress surfaces appear in the child process;
  the DELOS screen is hidden during the native SDL session. Replacing those
  surfaces with a minimal DELOS worker UI is follow-up work, not yet implemented.
- AMD, NVIDIA, multi-GPU, X11, other Wayland compositors, and other distributions
  remain untested. This experiment does not claim broad hardware compatibility.

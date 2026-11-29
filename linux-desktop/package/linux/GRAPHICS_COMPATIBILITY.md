# Graphics compatibility status

This is a test matrix, not a universal compatibility claim. Hardware decode and
window presentation are separate paths; software decode can be combined with an
accelerated renderer and vice versa. H.264/HEVC VA-API is discovered and
initialized at runtime through FFmpeg. If it cannot initialize or produce
hardware frames, the decoder falls back to FFmpeg software decode. Optional
vendor APIs are not required dependencies.

Preview 23 corrects automatic routing and EGL context ownership for the
experimental Preview 22 VA-API NV12 to DRM PRIME/DMA-BUF/EGLImage/GLES
fullscreen presentation path. It is available only when runtime EGL reports the
required import interfaces and VA-API produces exportable NV12 surfaces. Frame
export/import is then validated on live frames; failure falls back to the
existing BGRA/Compose route. This path is not physically verified and BUG-010
remains open. Wayland SDL thread behavior, X11, AMD and NVIDIA are untested.

Preview 21 retains the experimental SDL2 fullscreen renderer path in parallel with
the Compose/Skia stream surface. It currently accepts copied BGRA frames, so it
does not yet avoid the decoder's YUV-to-RGB conversion. `sdl` selects native
presentation, `compare` renders identical decoded frames through SDL and Compose,
and unset uses Compose. SDL reports selected video driver/renderer, submitted,
rendered, skipped and failed frames. `--graphics-diagnostics --size 1920x1080
--fps 60` also runs a moving-frame benchmark for SDL drivers and records upload,
present-blocking, frame-jitter, local-latency and process-CPU measurements.
These are renderer-call metrics, not proof
of compositor or panel presentation. Window operations are confined to the SDL
owner thread, but the Linux Wayland/X11 event-thread behavior and SDL controller
event coexistence remain experimental and require physical validation.

| Platform/device | Decode status | Presentation status | Evidence |
|---|---|---|---|
| Intel HD/UHD, including HD 630 | The CachyOS test machine has Intel HD 630 only; Preview 17 reported VA-API mapping, though the selected DRM node is not recorded. Sustained visible playback remains unverified | Compose/Skia path receives images; physical display output under investigation; SDL path has only dummy-driver smoke coverage | Physical Preview 17 trace; BUG-010 open |
| Intel Arc | FFmpeg runtime VA-API config/device attempt | SDL/Compose capability inventory only | Not physically tested |
| AMD Radeon/APU | FFmpeg runtime VA-API config/device attempt | SDL/Compose capability inventory only | Not physically tested |
| NVIDIA GTX/RTX/workstation | Optional CUDA/NVDEC attempt if installed FFmpeg exposes codec config; software fallback | SDL/Compose capability inventory; no vendor lock-in | Not physically tested; no NVIDIA dependency bundled |
| Hybrid/multiple GPUs | Enumerates DRM render nodes; VA-API attempts each discovered node; other APIs use FFmpeg default device | No cross-GPU surface sharing claimed; BGRA conversion remains | Selection foundation, not physically tested |
| CPU-only software decode | H.264/HEVC forced-software sample tests pass | Compose software renderer is selectable through Skiko | Automated only |
| Wayland | KDE Wayland is the target; software/accelerated A/B live playback needed | Actual compositor presentation remains unverified | Partial physical test |
| X11 | Expected through Compose Desktop/Skiko | Not physically tested | Expected only |
| Virtual machine | Software decode expected; passthrough depends on the guest driver | Depends on Skiko/guest graphics support | Not tested |
| Steam Deck/handheld Linux | Software/VA-API expected when runtime exposes compatible support; ARM is outside this x86-64 package | Wayland/X11/SDL behavior unverified | Not tested |
| Vulkan Video/VDPAU/DRM decode | Optional FFmpeg config initialization attempt | No direct matching renderer integration claimed | Not tested |
| AV1 | Inventory may report FFmpeg decoder support; DELOS stream negotiation/decoder does not yet support AV1 | N/A | Not implemented for streaming |

Preview 21's automatic selection uses runtime FFmpeg configuration and device
creation, candidate transfer routes, and a request/inventory-matched SDL moving
frame benchmark. The selected decoder API and renderer are passed to live stream
startup. A hardware decoder still must initialize and produce frames; failed
hardware decoding falls back to software. If selected SDL initialization or
rendering fails, Compose remains active and SDL is disabled for that session.
This startup path is automated only; it does not establish physical presentation.

The Preview 19 physical test machine is Intel HD 630 only. The GTX 1050 Ti is
installed in a separate V AI server and is not evidence of local NVIDIA support.

`--graphics-diagnostics` reports distro, kernel, session type, DRM nodes,
device vendor/model/driver metadata, FFmpeg codec profiles/hardware configs,
SDL renderer formats, display server and monitor refresh rates. These are
enumerated capabilities, not proof of successful initialization. The `SKIKO_RENDER_API` value is the
requested Skiko mode, not confirmation of the active physical renderer. The
diagnostic overlay likewise reports frame content and Compose draw callbacks;
it cannot confirm that the compositor or display presented those pixels.

## A/B test controls

- Decoder: Settings → Stream → Decoder → Automatic or Software. Automatic
  attempts FFmpeg-exposed hardware configurations and safely falls back. The decoder diagnostics record
  requested and active backends separately.
- Renderer: launch with `SKIKO_RENDER_API=OPENGL` (accelerated request) or
  `SKIKO_RENDER_API=SOFTWARE` (software request). These values are supported by
  the bundled Skiko runtime. Compare the same host, game, resolution, bitrate
  and refresh rate. Capture the diagnostic overlay with
  `JAVA_TOOL_OPTIONS=-Ddelos.video.diagnosticOverlay=true`.
- Mutable-buffer isolation: add
  `-Ddelos.video.immutableFrames=true` to `JAVA_TOOL_OPTIONS`. This diagnostic
  makes an independent immutable copy for every decoded frame and is not a
  production performance mode.
- SDL comparison mode: launch with `DELOS_VIDEO_PRESENTATION=compare` to create
  the experimental SDL fullscreen output while Compose receives the same frames;
  use `DELOS_VIDEO_PRESENTATION=sdl` to bypass Compose frame delivery. The SDL
  output currently copies BGRA into a bounded queue, and window-close/focus and
  remote input behavior require physical testing. Restore default behavior by
  unsetting the variable. Do not compare CPU/GPU performance until the visible
  SDL path has been verified.
- Force SDL software rendering with `DELOS_SDL_RENDERER=software`; unset it for
  automatic accelerated-vsync then accelerated/software fallback. This only
  selects SDL's presentation backend. Select software video decoding separately
  in Settings → Stream → Decoder → Software.
- Preview 20 logs SDL render FPS, frame-interval jitter, local decode-to-render
  delay and process CPU. It cannot report GPU utilization portably; use the OS or
  available vendor monitor. Three degraded SDL windows trigger a one-way Compose
  fallback, without switching back during the active session.
- For a graphical-session capability and moving-frame run, use
  `./linux-desktop/gradlew run --args='--graphics-diagnostics --size 1920x1080 --fps 60' --console=plain`.
  `DELOS_VIDEO_PRESENTATION=compose` forces the temporary Compose presentation
  path, `DELOS_VIDEO_PRESENTATION=sdl` forces experimental SDL output, and
  `DELOS_VIDEO_PRESENTATION=compare` sends frames to both. Set
  `DELOS_SDL_RENDERER=software` to isolate SDL software presentation. Use the
  Stream settings decoder selector for Software versus Automatic decoding.
  These are diagnostic controls; compare the same live scene and confirm visible
  motion on the display before drawing performance conclusions.

Preview 21's analogue left-stick host-list navigation samples the current SDL
axis state each poll because SDL generally emits axis-motion only when values
change. It has a 360 ms initial hold and 125 ms repeat interval after crossing
the dead zone. Local navigation is separate from remote controller forwarding.

Generate the same moving H.264 sample and run it once with Automatic decoder
selection and once forced to software:

```sh
ffmpeg -hide_banner -loglevel error -f lavfi -i testsrc=size=1920x1080:rate=60 \
  -frames:v 180 -an -pix_fmt yuv420p -c:v libx264 -threads 1 -preset ultrafast \
  -f h264 /tmp/delos-moving.h264
./linux-desktop/gradlew run --args='--video-smoke h264 /tmp/delos-moving.h264' --console=plain
./linux-desktop/gradlew run --args='--video-smoke h264 /tmp/delos-moving.h264 --software' --console=plain
```

For live A/B, keep stream quality and game scene fixed, change Settings → Stream
→ Decoder between Automatic and Software, and launch a separate run with
`SKIKO_RENDER_API=OPENGL` or `SKIKO_RENDER_API=SOFTWARE`. The synthetic sample
checks decoded output and fallback only; it cannot verify the physical renderer
or game-stream presentation.

Retest one variable at a time, use a moving scene, and record physical visible
playback separately from decoded-frame and Compose draw counts.

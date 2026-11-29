# DELOS Linux graphics architecture

## Preview 20 status

The graphics architecture separates capability discovery, ranking, decode and
presentation. `LinuxGraphicsEngine` is a deterministic Kotlin model that ranks
decoder/renderer pairs only when codecs, known profiles, resolution bounds and
pixel formats are compatible. It considers measured FPS/latency when present,
then copies, acceleration and vsync. It does not prefer Vulkan by name. The
current runtime inventory supplies FFmpeg codec profiles and hardware
configurations, SDL video/render driver names, flags and texture formats,
DRM device/driver metadata, display server and reported monitor refresh rates.
Unknown capabilities stay unknown. The automatic plan printed by diagnostics
is advisory; the live decoder and SDL renderer still perform their own safe,
ordered runtime initialization and log each failure.

The live decoder discovers codec-supported FFmpeg hardware device configurations
and tries the available VA-API, CUDA/NVDEC, Vulkan, DRM and VDPAU APIs; only APIs
actually present in FFmpeg's codec configuration are attempted. VA-API devices
are discovered from render nodes at runtime. Other FFmpeg devices use default
device creation. If hardware initialization fails, software decoding remains
the final fallback. CUDA/NVDEC, Vulkan Video, DRM and VDPAU success has not been
physically verified. This is extensible FFmpeg API probing, not universal
backend support.

The native SDL presentation experiment is still BGRA-only. It uses a two-frame
latest-wins queue, copies frame bytes to avoid retaining FFmpeg/JNI buffers,
creates an accelerated-vsync SDL renderer when available, tries accelerated
without vsync next, then SDL software, and aspect-fits frames. UI-thread calls
own SDL window/event/render resources. If initialization or texture upload
fails, frame delivery falls back to Compose. After three consecutive five-second
windows below 85% of target FPS or above 50 ms local decode-to-render delay, it
performs a one-way fallback for that stream; it never cycles back while gameplay
is active.

The ranking types include VA-API, NVDEC, FFmpeg hardware, Vulkan, DRM, SDL,
Vulkan, OpenGL, OpenGL ES, EGL, DMA-BUF, software and Compose. Those types do not
claim each backend is integrated. SDL2 enumeration only discovers SDL renderer
drivers and their advertised texture formats; it does not enumerate raw EGL,
DMA-BUF or hardware-surface interoperability. Current BGRA conversion means
there is no direct hardware-surface sharing. VA-API profile/entrypoint and max
picture-size queries, zero-copy interop, AVFrame reference transfer to a native
YUV renderer, and user-selectable renderer settings remain roadmap work.

## Metrics and investigation

FFmpeg logs packet/decode-unit/frame counts and interval decode FPS. SDL logs
submitted/rendered/skipped frames, renderer FPS, mean frame-interval jitter,
local decode-to-render delay, texture errors and process CPU percentage. GPU
utilization is marked unavailable because there is no portable API spanning
Intel/AMD/NVIDIA and compositors. Use an installed vendor utility or desktop
monitor for GPU load; do not infer it from renderer selection.

The reported ~20 FPS Vulkan path and OpenGL initialization failure need a full
diagnostic trace to identify the exact selected device, renderer initialization
error and frame pacing. A matched live scene is required to compare Vulkan,
OpenGL, SDL accelerated and software presentation. The reported issue does not
establish that Vulkan is inherently slower or that the Intel GPU is the cause.

## Backend support matrix

| Backend/path | Preview 20 implementation | Current evidence |
|---|---|---|
| FFmpeg software H.264/HEVC | Implemented fallback | Automated sample tests |
| FFmpeg VA-API H.264/HEVC | Runtime discovery/init/map/transfer implemented | Past CachyOS log reported VA-API mapping; sustained visible playback unverified |
| FFmpeg CUDA/NVDEC | Optional runtime config/device attempt, no mandatory NVIDIA dependency | Not physically tested; FFmpeg build/driver dependent |
| FFmpeg Vulkan/DRM/VDPAU | Generic optional FFmpeg config/device attempt | Not physically tested |
| SDL accelerated/software | Experimental BGRA renderer, queue and one-way degraded fallback | Dummy-driver lifecycle smoke only |
| Compose/Skia | Compatibility renderer and fallback | Delivered/draw callbacks tested; visible motion not established |
| Vulkan/libplacebo, EGL, OpenGL ES, DMA-BUF direct path | Model/API slots only; no DELOS direct renderer integration | Not implemented/validated |

## Diagnostics and controlled tests

Run the inventory with `./linux-desktop/gradlew run --args='--graphics-diagnostics' --console=plain`.
For SDL/Compose simultaneous output, use
`DELOS_VIDEO_PRESENTATION=compare`; for SDL-only output use `sdl`. Force SDL
software presentation with `DELOS_SDL_RENDERER=software`; unset that variable
for accelerated-vsync/accelerated/software attempts. Force software decoding
with Settings → Stream → Decoder → Software. `SKIKO_RENDER_API=OPENGL` and
`SKIKO_RENDER_API=SOFTWARE` are requests to Skiko, not confirmation of the active
renderer. Return to automatic/default by clearing these overrides.

For comparable physical measurements, use the same Sunshine host, application,
moving scene, stream resolution, frame rate, bitrate, monitor and refresh rate.
Collect at least three five-second windows per mode. Record actual displayed
motion separately from decode and render counters, then note process CPU and
GPU utilization from system tools if available. First test Compose default,
then `compare`, then SDL-only; compare hardware decode with software decode as a
separate variable. Do not claim panel presentation from SDL/Compose draw calls.

## Public distribution roadmap

Keep graphics APIs optional unless they are already required by the selected
runtime. Distribute the JNI bridge and Moonlight core with the app; use the
distribution's FFmpeg, SDL and graphics-driver libraries, allowing the installed
driver stack to provide vendor acceleration. Flatpak will need carefully scoped
DRM render-node access and runtime extensions; AppImage must not bundle kernel
drivers or assume host VA-API/NVIDIA ABI compatibility. Debian/RPM/SteamOS
packaging should declare SDL/FFmpeg dependencies and leave GPU drivers to the
host. Before public distribution, publish source and license notices for all
bundled Moonlight, FFmpeg, SDL, Compose/Skia and DELOS components.

# Graphics compatibility status

This is a test matrix, not a universal compatibility claim. Hardware decode and
window presentation are separate paths; software decode can be combined with an
accelerated renderer and vice versa. H.264/HEVC VA-API is discovered and
initialized at runtime through FFmpeg. If it cannot initialize or produce
hardware frames, the decoder falls back to FFmpeg software decode. Optional
vendor APIs are not required dependencies.

| Platform/device | Decode status | Presentation status | Evidence |
|---|---|---|---|
| Intel HD/UHD, including HD 630 | A VA-API path physically initialized and mapped frames on CachyOS; the Preview 17 log does not identify which GPU device was selected, so HD 630 attribution and sustained visible playback remain unverified | Compose/Skia path receives images; physical display output under investigation | Physical Preview 17 trace; BUG-010 open |
| Intel Arc | Expected if installed FFmpeg/driver exposes matching VA-API codec/profile | Skiko-selected backend, not hardware-verified | Not tested |
| AMD Radeon/APU | Expected if FFmpeg VA-API exposes compatible codec/profile | Skiko-selected backend, not hardware-verified | Not tested |
| NVIDIA GTX/RTX/workstation | FFmpeg software fallback; NVDEC integration is not implemented | Skiko-selected backend, not hardware-verified | Not tested |
| Hybrid/multiple GPUs | Runtime enumerates available DRM render nodes and tries compatible VA-API devices; cross-GPU copies may occur | Actual presentation GPU is not reported by Compose today | Automated selection foundation only |
| CPU-only software decode | H.264/HEVC forced-software sample tests pass | Compose software renderer is selectable through Skiko | Automated only |
| Wayland | KDE Wayland is the target; software/accelerated A/B live playback needed | Actual compositor presentation remains unverified | Partial physical test |
| X11 | Expected through Compose Desktop/Skiko | Not physically tested | Expected only |
| Virtual machine | Software decode expected; passthrough depends on the guest driver | Depends on Skiko/guest graphics support | Not tested |
| AV1, Vulkan Video, NVDEC | Not implemented/advertised by this client | N/A | Future work |

`--graphics-diagnostics` reports distro, kernel, session type, DRM nodes and
device vendor/model/driver metadata. The `SKIKO_RENDER_API` value is the
requested Skiko mode, not confirmation of the active physical renderer. The
diagnostic overlay likewise reports frame content and Compose draw callbacks;
it cannot confirm that the compositor or display presented those pixels.

## A/B test controls

- Decoder: Settings → Stream → Decoder → Automatic or Software. Automatic
  requests runtime VA-API and safely falls back. The decoder diagnostics record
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

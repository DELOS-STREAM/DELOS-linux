# Linux backend hardware matrix

Dated 2026-12-02. Candidate support is not physical acceptance.
The [HD 630 procedure](HD630_BENCHMARK.md) is ready for operator review; no new
physical acceptance is established. [Parity requirements](INTERFACE_REVIEW.md)
cover the future API without advertising unimplemented features.

| Target | Preferred existing technology | Evidence | Physical acceptance required |
| --- | --- | --- | --- |
| Intel HD 630 | Moonlight FFmpeg VA-API with compatible EGL/DMA-BUF renderer | Historical maintainer Preview 25/26 gameplay confirmation; no new Phase 1 gameplay | Matched 1080p60 H264/HEVC baseline, actual renderer/decoder, sustained playback, audio, Xbox, normal/error return |
| Other Intel | Upstream VA-API | Candidate only | Codec/profile/bit-depth limits, surface import, multi-monitor |
| AMD | Upstream VA-API/Mesa | Candidate only | Driver codec availability, formats/modifiers, frame pacing, power |
| NVIDIA | Upstream NVDEC and compatible renderer/fallback | Candidate only | Proprietary-driver Wayland, hybrid GPU/cross-device behaviour, frame copies |
| Steam Deck LCD/OLED | Upstream AMD decode and display path | Candidate only | Desktop Mode and Gamescope separately, Steam Input duplication, refresh, dock, suspend/resume; HDR is disabled in current adapter |

The new capability API reports no verified hardware APIs until real-session
instrumentation can establish them. This does not disable upstream automatic
hardware decoding. H264/HEVC, SDR, automatic/software decode and stereo/surround are
the current adapter surface. AV1/HDR, verified zero-copy, live controls, detailed
statistics and worker IPC are not advertised as working.

Record receive/decode/render timings separately from panel presentation. Test
HDMI/USB/Bluetooth audio, device changes, underruns and drift; Xbox/PlayStation/Deck
controllers, hotplug, rumble, multiple controllers and focus transfer. No physical
hardware tests were performed in this development phase.

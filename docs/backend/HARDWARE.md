# Linux backend hardware matrix

Dated 2026-12-02. Candidate support is not physical acceptance.
The [HD 630 procedure](HD630_BENCHMARK.md) is ready for operator review; no new
physical acceptance is established. [Parity requirements](INTERFACE_REVIEW.md)
cover the future API without advertising unimplemented features.

| Target | Preferred existing technology | Evidence | Physical acceptance required |
| --- | --- | --- | --- |
| Intel HD 630 | Moonlight FFmpeg VA-API with compatible EGL/DMA-BUF renderer | Historical maintainer Preview 25/26 gameplay confirmation; no new physical gameplay acceptance | Matched 1080p60 H264/HEVC baseline, actual renderer/decoder, sustained playback, audio, Xbox, normal/error return |
| Other Intel | Upstream VA-API | Candidate only | Codec/profile/bit-depth limits, surface import, multi-monitor |
| AMD | Upstream VA-API/Mesa | Candidate only | Driver codec availability, formats/modifiers, frame pacing, power |
| NVIDIA | Upstream NVIDIA paths/fallback | Optional CUDA interop not compiled in this artifact; NVDEC unverified | Proprietary-driver Wayland, hybrid GPU/cross-device behaviour, frame copies |
| Steam Deck LCD/OLED | Upstream AMD decode and display path | Candidate only | Desktop Mode and Gamescope separately, Steam Input duplication, refresh, dock, suspend/resume; HDR is disabled in current adapter |

API 2 reports UNKNOWN hardware evidence before streaming, then native decoder,
renderer and hardwareDecode facts after initialization. These do not prove
zero-copy or panel latency. Experimental IPC/readiness, 1 Hz counters and input
ownership are implemented and offline-tested. No physical streaming test was
performed. H264/HEVC SDR, AUTO/SOFTWARE decode, default audio routing and 2/6/8
channels are accepted; AV1/HDR and host live bitrate/quit remain unsupported.
See [implementation](PHASE2_IMPLEMENTATION.md) for exact scope and ABI limitations.

Record receive/decode/render timings separately from panel presentation. Test
HDMI/USB/Bluetooth audio, device changes, underruns and drift; Xbox/PlayStation/Deck
controllers, hotplug, rumble, multiple controllers and focus transfer. No physical
hardware tests were performed in this development phase.

# Linux model integration contract

DELOS Pearl runs in Linux streams: `LinuxPearl` is Android's `Pearl.java` on the
DELOS window's GL, with Android's shader assets and its small trained net's
weights (`PearlNet`), in SDR and HDR streams; Sharpen only and DELOS Tide run
there too ([Pearl spec](PEARL.md)). This contract applies to any larger model
that would go beyond that net. Such a model's format is not chosen, and no new
inference runtime or training job is selected for Linux; the DELOS lead
coordinates its requirements before any integration.

## Pipeline boundary

The current engine is in process. SDR H.264/HEVC/AV1 goes through FFmpeg, with
VA-API surface export to dma-buf/EGL/GL when supported, and CPU planes as fallback.
PyroWave uses its native Vulkan decode and GL import, with a CPU fallback.
HDR uses the separate SDL/Vulkan/libplacebo presenter. The retired worker is not
an integration target. See [maintainer handoff](HANDOFF_LEE.md#1-what-delos-for-linux-is).

A model integration must define its place relative to decode, colour conversion,
scaling, sharpening, overlays and presentation. Keep source frames and overlays
separate. Preserve SDR range/matrix and HDR transfer function, primaries and
metadata. No compulsory GPU-to-CPU readback or additional unbounded frame queue.
Define ownership, synchronization, device-loss handling and teardown for imported
surfaces before enabling the path. An inference failure must return to the
existing picture path without disabling streaming or repeatedly retrying it.

## Required model information

Coordinate input/output shapes, supported scale factors, channel layout, colour
space, numerical range, precision, temporal state and reset behavior with the DELOS lead.
Also establish model/export format and version, operators, weights licensing,
memory budget, representative workloads, quality objective and latency budget.
Only then compare runtimes against the exported model, renderer interoperability,
packaging/license requirements and actual device support.

| Hardware | Compatibility requirement | Current inference evidence |
| --- | --- | --- |
| Intel, including HD 630 | Check actual device features, precision, memory and synchronization; preserve the existing VA-API/GL and CPU paths | No model inference measured |
| AMD | Check actual decode surface export and inference/presenter interoperability on the installed driver | No model inference measured |
| NVIDIA | Check actual decode/import interoperability and driver/runtime compatibility; no mandatory NVIDIA dependency for other devices | No model inference measured |

Vendor names do not establish feature support. Unsupported devices keep normal
stream rendering. Ship no new runtime dependency until the model and integration
have been agreed and validated. Adjustable quality, scaling and performance
choices must correspond to supported model variants or measured execution modes;
do not expose inert controls or silently reduce the stream's quality.

## Measurement contract

Use the same moving source, resolution, frame rate, bitrate, display refresh and
pacing for model off/on and the Moonlight Qt reference. Separate warm-up, cold
startup, steady play, menu interaction and fallback. Record receive/decode,
per-frame inference, queue wait, complete-to-present, frame interval distribution,
1% low, drops, CPU, peak memory and vendor GPU utilization with tool and sampling
interval. Record missing metrics as unavailable. Present estimates are distinct
from measured panel latency; input-to-photon needs external measurement.

Use aligned source frames and matching colour transforms for image-quality
comparison. Include text/HUD, edges, motion, dark scenes and SDR/HDR. Quantitative
image metrics complement visual review and do not replace it. Do not claim model
latency, quality or cross-vendor acceptance before the model exists and tests run.
Physical procedure: [Linux streaming acceptance](LINUX_STREAM_ACCEPTANCE.md).

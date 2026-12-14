# Preview 35 performance acceptance blocker

## Purpose

The maintainer physically tested Preview 35 on CachyOS/KDE Wayland, i5-7500 and
HD 630. Launch, Sunshine connection, 1080p gameplay and Xbox Elite Series 2 input
worked without obvious subjective issues. The reported performance discrepancy
against Moonlight blocks 1.7.0 acceptance. Preview 34/35 archives remain rollback
artifacts. No publication without explicit approval. HDR physical testing is
unavailable on the current SDR monitor.

| Reading | DELOS Preview 35 | Moonlight baseline |
| --- | --- | --- |
| Stream | 1920x1080 HEVC SDR, 60 Hz, target 10 Mbps | 1920x1080 HEVC; remaining settings need confirmation |
| Received | 45–48 FPS | 60.17–60.29 FPS |
| Drawn/rendered | 44–45 FPS | 60.17–60.29 FPS |
| Decode | 106.63–133.49 ms | 0.80–0.83 ms |
| Total | 147–182 ms | Not provided |
| Frame queue | 2.80–5.83 ms | 0.18–0.22 ms |
| Render + sync / rendering | 19.71–20.50 ms | 2.63 ms in first sample; boundaries differ |
| Reported loss | 25–26.98% | Network and network-jitter loss 0% |
| Ping | 1 ms | 1 ms |
| Decoder label | Requested=auto | Actual path needs independent confirmation |

## Evidence and definitions

The available application log has one recorded connection-start marker. Slow
samples report 43.8–52.5 received FPS, 48.6–130.6 ms combined decode and
16.3–21.6 ms hand-off. The final three samples recover to 60.0–60.1 received FPS,
0.37–0.54 ms decode, 8.22–8.73 ms hand-off and zero sequence gaps. This is a
change within the available log, not an established Preview 34/35 comparison.
The maintainer explicitly reports **No deliberate change / unsure** at recovery.
Do not attribute recovery to overlay closure, remote desktop or settings.
Overlay-on/off reproduction will happen later under controlled conditions.

Native decode totals use nanoseconds; StatsWindow divides the delta by timed
units and 1e6. No factor-of-1000 defect was found. The FFmpeg value includes
core enqueue through packet preparation and codec output, excluding separately
timed hand-off. Moonlight Qt's reference ffmpeg.cpp:2049 also starts at enqueue.
The new diagnostic counters separate enqueue/preparation from codec work; they
must be read in a matched run before assigning the 100+ ms to hardware decode.
PyroWave's work counter covers its existing push/conversion path and does not
claim an independently GPU-timed decode kernel.

Received is complete decode units submitted to the adapter, not packets arriving
at the NIC. Sequence gaps are accumulated there. Moonlight Qt ffmpeg.cpp:2127
uses the same positive frame-number-gap method and includes gaps in totalFrames;
DELOS loss = gaps/(submitted + gaps). Queue overflow, discontinuities and network
loss are not separated by this arithmetic. Render + sync here uses an estimated
next refresh; it is not directly equivalent to every Moonlight rendering metric.
The total latency's client time does not use that estimate: like Moonlight's
rendering time it runs from the complete frame (common-c enqueueTimeUs, the PS
frame's completion) to the return of the window's swap (SDR window: VA-API, CPU
and PyroWave GPU slot) or of the HDR presenter's swapchain submit, with no
refresh or compositor wait added (LinuxPresentTimes).
The Preview 38 decoder forwarded the latest submit's metadata for delayed or
reordered output. Preview 39 corrects that confirmed correlation defect using
FFmpeg-owned packet metadata (COPY_OPAQUE) through receive/flush. A software
H.264 B-frame fixture decoded/delivered 36 frames but retained only 34 distinct
identities before the fix; the corrected regression requires all 36, real output
reordering and matching timestamps. Auto/software H.264 and HEVC fixtures also
require unique identities. This corrects provenance, not the physical panel-time
estimate or all differences between clients' timing boundaries.

Confirmed telemetry defects: the overlay abbreviates the long request-first
backend string, and Decoded used delivered frames instead of decoder outputs.
Linux now supplies a short selected-backend label and records the actual FFmpeg
codec/backend in diagnostics. Actual outputs are counted before hand-off; raw
submitted/timed/decoded/delivered/GPU/drawn/skipped/gap totals remain distinct.
A changing hardware-frame count also caused a status JNI update every frame;
notifications now distinguish path changes and first hardware confirmation.
These corrections do not establish the cause of the physical slowdown.

## GPU-slot pressure defect

A real no-B-frame HEVC fixture at 1920x1080/60 forced the paced GPU-slot allocator
to refuse every frame. Before correction, 24 submitted/decoded frames generated
24 CPU slot requests, 24 successful hardware mappings and 24 CPU-path deliveries.
The regression failed as intended. The direct path returned "unsupported" when
its slots were only temporarily full, bypassing its capacity bound via CPU copy.
It now consumes that presentation drop and preserves unsupported-path fallback.
This is a conditional paced-slot defect, not evidence that this path caused the
maintainer's slow period or spontaneous recovery. Live pacing/mode transitions
must preserve the unpaced renderer's own slot choice as well.

The displayed Frame queue is decoded-availability to draw. Core enqueue wait is
a different, earlier queue included in Decode. A small displayed Frame queue
does not rule out a large wait before codec execution. The observed 20 ms hand-off
is a candidate service-time bottleneck, not a measurement of pure codec work.

## Linear GL import defect reproduced offline

The required-GPU HEVC regression submits 240 measured 1080p60 frames after an
independent warmup. Before the layout correction all 240 were delivered, but
only two stayed on the GPU; the assertion failed. Decode averaged 0.48 ms,
hand-off 9.44 ms and process CPU 75% in that synthetic measured run. Those are
automated fixture measurements, not physical playback or an explanation of the
maintainer's recovery. The existing pixel-readback gate correctly detected an
incorrect import and switched to CPU planes.

Reviewed prior local commit 8c1dc3a067bc34245bff1303fce29a0d6699074e,
which fixes the same mismatch by declaring linear texture tiling before memory
storage allocation. Carried only that correction, adapted to the current shared
import helper: non-dedicated imports are the linear VA-API exports; dedicated
Vulkan allocations retain their metadata path. No GPU whitelist, readback gate,
pixel tolerance or performance threshold is changed. Unsupported hardware still
has CPU fallback. Other GPU vendors and live-stream benefits remain unverified.

Installed Moonlight is 6.2.0 stable, KDE runtime 6.11. Reviewed the sibling
reference's exact v6.2.0 source rather than its newer checkout HEAD: its decode
boundary includes enqueue age, and its network-drop counter uses positive frame
number gaps. Host FFmpeg is 2:9.1-2.1, libva 2.24.1-1.1, intel-media-driver
26.3.5-1.1 and Mesa 3:26.3.1-5. These versions are observations, not equivalent
runtime dependencies or proof of identical live conditions.

## Intermittent recovery and Preview 39 diagnostics

Native GL fallback disables GPU delivery for the rest of that session. That
mechanism alone does not explain recovery within the one recorded connection.
Queue/scheduling pressure, overlay/remote desktop workload and decoder route
changes require matched evidence; none is assigned as the cause. Route-transition
messages now go to the normal diagnostic log as well as stderr. Configuration
samples retain the launch/host-confirmed requested bitrate, including metered
selection, rather than always printing the normal preference.

The recovery account remains **No deliberate change / unsure**. No physical
stream or uncontrolled host connection was started. The later matched matrix is
unchanged. Preview 38's delayed-output limitation is superseded by the proven
metadata correction above; physical acceptance remains blocked.

## Verification

Initial telemetry/counter/status regression run: 27 passed, no failures/skips,
5m 25s. Existing throughput and p95 limits are unchanged. Both preserved packages
separately decode the same synthetic 120-frame 1080p60 SDR HEVC input through
VA-API, deliver all 120 frames with no errors/drops, and pass software controls.
This establishes isolated packaged decoder functionality, not live selection,
streaming latency or overlay throughput. Whole-process CLI times include JVM
startup and copies and must not be presented as per-frame decode timings.

Final Preview 38 verification: `DELOS_TEST_REQUIRE_GPU_FRAMES=1` with the full
Linux suite and `writeLinuxTarChecksum`, offline, one worker, completed in
7m 20s. 663 total: 662 passed, one HDR-window skip, zero failures/errors. The
measured HEVC case decoded/delivered/drew 240 frames, all 240 GPU deliveries,
no CPU mappings/transfers, 0.56 ms combined decode, 0.65 ms hand-off,
2.53 ms availability-to-draw p95 and 24% process CPU. These are synthetic
fixture observations with independent warmup; no physical throughput or panel
latency claim follows. Preview 38 is a local unpublished diagnostic candidate;
Preview 36/37 are preserved intermediate builds. Android remains fe59c4a18.

Preview 39 full regression: 675 total / 674 passed / one HDR-window skip,
zero failures/errors, 9m 26s with required-GPU validation. Actual Compose pixel
placement and centered controls pass alongside the native/JVM geometry tests.
Both portable/Arch extracted runtime checks pass. Exact commands and the measured
HEVC sample belong in PORTING.md. These checks do not clear physical acceptance.

### Not verified

Equivalent live bitrate/FPS/pacing/scale/audio/fullscreen/source and remote desktop
conditions; actual live VA-API path; matched Preview 34/35 runs; overlay on/off
cost; the cause of spontaneous recovery; true network versus client drops;
HEVC GPU import/copy/presentation under the physical failing workload; physical
panel latency. No live stream started by the agent.
Use [controlled acceptance](LINUX_STREAM_ACCEPTANCE.md) after exclusive PC access
is agreed. Keep the blocker open until matched evidence explains and resolves it.

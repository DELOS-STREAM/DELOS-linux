# Native launch transition

## Purpose

When an app is launched, the shell's tunnel animation ends by revealing the first frames of the stream with a
short warp, zoom and blur that settle into the normal picture. This document specifies how each video path
renders that arrival, its timeline and time limits, who owns the output surface at each step, and what happens
when a step fails.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| The arrival of the stream picture on every rendering path | The tunnel animation of the shell and the launch loader: [gui/START_AND_HOME.md](gui/START_AND_HOME.md#6-launching-a-game) |
| Timeline, bounded waits, surface ownership, failure paths | The upscalers that the arrival reuses: [SGSR2_VIDEO.md](SGSR2_VIDEO.md), [STREAM_QUALITY.md](STREAM_QUALITY.md) |

## Reference and shell behavior

The effect was designed as an HTML prototype ("hyperspace, balanced") that is not part of this repository; the native constants in `shell/ui/HyperspaceConfig.kt` and the numbers in "Timeline, activation and bounded waits" below are the specification. The tunnel and stream image are distinct layers: the tunnel has the fixed-center lens of the reference, while only the real video image receives elastic warp, skew, zoom, mip blur and temporary RGB separation.

The shell side:

- `HyperspaceTravel` is integrated on the CPU; speed progress and the travel handoff are smoothed.
- `LaunchHandoff.reset()` is single-use.
- Launch parameters are inspected off the UI thread and without side effects.
- The window hands over from the shell through the exit cover to a flat color.
- Connection lines do not hold back a usable stream while their queue drains.
- The exit begins only once the stream runs (`LaunchFlow`, [START_AND_HOME.md 6.4](gui/START_AND_HOME.md#64-exit-and-stream-arrival)) and the arrival has shown a picture; nothing waits inside it (`LaunchOpening`).
- Reduced motion shows a static scene and a 500 ms fade.

## Native rendering paths

| Path | Arrival source and output | After completion |
| --- | --- | --- |
| MediaCodec direct, 8-bit SDR | Warm-only temporary `DelosOutput.createArrival`: decoder OES texture, RGB mip pyramid and final GLES pass into the actual SurfaceView window. The upscaler is not enabled. | Release EGL window ownership, return the same codec to its original surface using `setOutputSurface`, then remove temporary GL resources/worker. No codec restart on the healthy path. |
| MediaCodec direct, 10-bit SDR/HDR | Same temporary path using FP16 RGB, the existing `GL_EXT_YUV_target` P010 pack and fenced SurfaceControl output. Existing SDR/BT.2020-PQ dataspace, mastering/content metadata and child geometry are retained. | Return to the original direct codec output; keep the last HDR child picture during the bounded direct-frame handover window, then remove the child and GL resources. |
| Upscaler enabled, SDR/ten-bit/HDR | Reuse the existing GL context and reconstructed image. Arrival runs after the selected spatial/temporal reconstruction, preserving the existing upscaler configuration and supersampling. FP16/P010 is retained for ten-bit output. | Present the exact normal DELOS output identity path and delete arrival-only targets/programs/ticks. The existing DELOS output remains because it is the user's selected steady-state renderer. |
| PyroWave on the window (upscaler and DELOS Tide off), SDR/HDR | Arrival-only FP16 RGB conversion from the actual decoded planes, a live mip pyramid, and Vulkan arrival presentation. HDR retains existing PQ/RGB-HDR10 or GPU P010 packing/bridge, not an eight-bit conversion. | Present the original normal planar output and release transient arrival resources after their fence. |
| PyroWave in the DELOS output stage (upscaler or DELOS Tide on), SDR/HDR | PyroWave presents into the stage's decoder surface; the stage runs the arrival exactly as in the "Upscaler enabled" row. | As in the "Upscaler enabled" row. |

DELOS for Linux has the arrival on both of its outputs, with the same pose: `LaunchArrivalPass` (SkSL) in the DELOS window and the HDR stream
window's own pass (`HdrArrival`, `hdr_presenter.cpp`). SkSL cannot choose a mip level, so the blur there is a Gaussian of the same variance.

PlayStation feeds the shared MediaCodec renderer through `PsConnection`, so its arrival uses the
MediaCodec paths above rather than a separate console renderer. With [Tide](FRAME_GENERATION.md)
on, MediaCodec keeps the DELOS output even when upscaling is off. The combined arrival behavior for
PlayStation and Tide is not verified on a device in this document.

`LaunchArrival.writePose()` is the canonical CPU curve source. MediaCodec/DELOS output consume its six values directly; PyroWave passes the coherent tuple through JNI. Blur footprint sizing receives `MAX_BLUR_SOURCE_PIXELS` from Java, so native code does not maintain an independent magic blur cap. GL and Vulkan sampling adapt the same top-left image-space warp to their existing presentation coordinate systems; crop/rotation/SurfaceTexture transforms and the P010 vertical mapping are not replaced by the effect.

Each live image refreshes its RGB mip source when needed. The blur reads the mip level of its size, magnified with a cubic B-spline (four samples a level, two levels, three channels while the colours are apart): plain bilinear magnification showed the level's texels as squares of up to 16 pixels (owner, 2026-12-30). A repeated animation tick uses the last actual decoded image without re-decoding, advancing temporal history, rebuilding its mip pyramid, copying a CPU bitmap, or constructing per-frame Runnable/array objects.

## Timeline, activation and bounded waits

The normal exit clock is 1700 ms: initial 118% zoom and blur 20 source-pixel units; the picture springs from the moment the hole begins to open, at 0.36, to the end (`HyperspaceConfig.STREAM_SETTLE_START` = `OPENS_AT`; owner, 2026-12-30). The hole grows with the power 1.2 and the spring fades slowly, so its swings, the blur and the colour fringes are seen at every size of the hole; decay 4, spring damping 2.2, frequency 17, squish 0.10, spring zoom 0.025, spatial warp 70 source pixels, and RGB split peak control 9. The endpoint is exactly identity scale with zero skew, warp, blur and split.

| Event | Exit phase / budget |
| --- | --- |
| Resource preparation | Requested early during renderer setup; warm-only, no output takeover or continuous hidden full effect pass. |
| Actual output takeover/activation | Before the exit, at progress 0: with the first picture that will stay (PC, PlayStation), once the stream runs (XBOX, whose video starts again). |
| Readiness | An actual effected output frame before the exit begins; at most 500 ms after the stream runs, then the exit goes without the effect. |
| Rest | Once it has shown that frame the pass draws nothing on its own until opening 0.30 (`LaunchArrival.DRAWN_FROM`, `ARRIVAL_DRAWN_FROM` in the PyroWave renderer): the tunnel in front is opaque and needs the GPU. PyroWave still draws the stream's own frames. |
| Soft center aperture | Opening 0.36 to the end, the same in every tunnel (`shell/ui/HyperspaceConfig.kt`). |
| Identity request | Opening 1.0. |
| Loader completion wait | At most 1000 ms; then log and cancel the effect rather than retain the loader indefinitely. |
| Direct identity presentation policy | At most 400 ms before exceptional restoration proceeds. |
| Fresh direct-frame wait | At most 350 ms after the codec returns to its real surface. |

The exit is one linear run of 1700 ms. It had a checkpoint at 0.60 until 2026-12-29: an XBOX stream that started its video again held it there for 1.5 s, and the tunnel stood. Pictures that stop during the exit do not hold it; it lands on the last one. Neither connection nor decoder initialization waits for an animation timer.

The log has one line for each start, in ms after the connection: `Start: connected after 4210 ms, first picture +0, running +40, effect ready +64, opened +64, done +2272, full sound +2272, effect shown`. Its end says whether the effect took part: `shown`, `left out: <why>` or `ended with: <why>`. It is in logcat and in the app's own log.

A decoder that starts again before the exit (HDR metadata, another size) keeps the effect: a temporary output that closed with it is prepared again, once for each start (`LaunchArrivalBackend`), and the 500 ms count from the new start. Inside the exit nothing is prepared again.

On preparation/identity/direct timeout or graphics capability failure, `StreamSurfaceController.reportLaunchArrivalError()` logs the reason and requests cancellation; it does not show a long cosmetic toast or kill the live game. The native/controller paths recover direct presentation. This is an explicit failure path, not a claim that an unsupported effect combination rendered successfully. HDR is never quietly converted to SDR to make the transition work.

## Surface ownership and lifecycle

`DirectLaunchArrival` owns a lifecycle-only scheduled controller, not per-frame work. Its pure `LaunchArrivalHandover` policy covers warm/active/identity/direct/finished state, cancellation and monotonic deadlines.

1. The codec initially continues using its normal surface while the temporary pbuffer/OES/programs are prepared.
2. At late activation, redirect the codec to the temporary decoder SurfaceTexture **before** attaching EGL to its former output window.
3. Present the effected stream until identity. Before returning the codec, detach EGL from the output window; keep the temporary decoder surface valid until `setOutputSurface(real)` has completed.
4. A fresh direct callback must have PTS assigned after the surface switch and a render timestamp after it. A delayed old OES callback cannot prematurely remove the retained HDR child.
5. If no new direct frame arrives within 350 ms, close the temporary pipeline anyway. SDR retains its last valid window buffer; HDR removes the child and reveals the valid previous parent buffer. This bounded static-host fallback can expose an older retained parent image until the host produces another frame; it does not convert color space or leave the full temporary pipeline alive forever.
6. A driver exception during return to the real surface requests existing codec recovery while retaining producer lifetime safely. That exceptional recovery is distinct from the healthy no-restart handover.

Only the codec operation itself is serialized under its recovery monitor; potentially blocking EGL attach/detach barriers are outside the monitor, and `setRenderTarget()` does not wait on that monitor on the UI thread. Driver barriers still have finite Java waits; an actually hung graphics driver cannot be forcibly interrupted by this feature.

The ordinary MediaCodec first-presented listener is one-shot when timing metrics are disabled. It is re-enabled only for required recovery/handover windows. PyroWave exposes a native latched presented-frame flag rather than waiting for or consuming one-second statistics.

Stop, cancellation (`progress < 0`), decoder recovery, surface replacement and shader failure remove pending arrival callbacks and transient resources. Warm-only cancellation does not activate a pass. Single-use launch state is reset independently of graphics cleanup; the accepted shell return/snapshot behavior is unchanged.

## Static/low-FPS video and thread affinity

The DELOS output uses a cached Choreographer callback on its owning GL thread while arrival is active. Decoder callbacks latch new images separately; animation redraw uses the last valid source and does not call `updateTexImage()` as if a new decoder frame existed. Progress 1 can therefore display identity and signal completion without another host frame.

PyroWave uses an arrival-only native owning worker to keep Vulkan/P010 and the HDR GL bridge on a consistent thread while timed redraws are needed. Native submit remains synchronous, with no copied frame payload. Completion/cancel fences and releases the transient arrival resources, detaches the HDR EGL context and ends the worker even on a static host. The first subsequent normal submit acquires the context once and resumes the original inline path; there is no steady-state CV dispatch queue or arrival timer. JNI arrival controls/status use short lifetime/control locks, not a lock held across GPU waits. Destruction unregisters the handle and moves waiting/teardown off the UI thread while preserving callback lifetime.

A direct codec cannot populate a brand-new OES texture if the host supplies no frame at all after redirection (a PC desktop where nothing moves). There is no CPU screenshot substitute: after 500 ms the readiness cancellation restores the original valid direct picture and the exit goes without the effect. After the first OES latch, static-source animation no longer requires new decoded frames.

## Capabilities and device-only limits

Ten-bit arrival needs the existing renderable/filterable FP16 and GPU P010/HDR output prerequisites. Missing support latches a specific error; the CPU HDR fallback is not advertised as an arrival implementation. PyroWave preparation must precede first decoded submission, as enforced by setup ordering; a late request reports an error rather than migrating a current HDR EGL context from an unrelated thread.

Hardware frame pacing, codec-specific `setOutputSurface` behavior, HDR10/PQ metadata, ten-bit SDR, static-host return-frame retention, external-display crop/rotation, and cancellation/surface loss during each ownership phase need physical-device validation. No device run of this matrix is recorded in this document.

## Code map

| Path (under `app/src/main/java/com/limelight/`) | Role |
|---|---|
| `shell/ui/HyperspaceConfig.kt`, `shell/ui/HyperspaceTunnel.kt` | The constants and the tunnel of the shell |
| `shell/StreamLoader.kt` | The launch loader and the handoff to the stream |
| `binding/video/LaunchFlow.kt`, `shell/LaunchOpening.kt` | When the stream runs; the wait before the exit, the exit and its log line |
| `binding/video/LaunchArrival.java` | `writePose()`: the pose curve shared by all paths |
| `binding/video/LaunchArrivalHandover.java`, `binding/video/DirectLaunchArrival.java` | State, deadlines and the surface handover of the direct MediaCodec path |
| `binding/video/StreamSurfaceController.java` | `reportLaunchArrivalError()`: failure and cancellation |
| `app/src/main/jni/pyrowave-renderer/` | The PyroWave arrival passes |

## Verification

`LaunchFlowTest`, `LaunchOpeningTest`, `LaunchArrivalTest`, `LaunchArrivalHandoverTest`, `StreamSurfaceControllerTest` and `HyperspaceConfigTest` cover the
pose curve, the handover states and deadlines, the failure report and the constants.

### Not verified

- No device run of the matrix in "Capabilities and device-only limits" is recorded in this document.
- The takeover before the exit (2026-12-29) on a device: how long the effect takes to be ready on each path, and an HDR start.
- PlayStation arrival and arrival with DELOS Tide enabled, including their combination, are not verified.

## Related

- [GUI.md](GUI.md), [SGSR2_VIDEO.md](SGSR2_VIDEO.md), [STREAM_QUALITY.md](STREAM_QUALITY.md).
- Issue [#62](https://github.com/DELOS-STREAM/DELOS-android/issues/62).

## Evidence (2026-11-04)

Checks made when the native arrival was written, without a Gradle build, an APK or a device. They are a record of that day, not a statement about the current code:

- **52 pure JUnit tests passed** via Kotlin/JVM and javac: pose anchors/finite bounds/focus/blur cap of the reference; bounded handover state and cancellation/deadline cases; effective-settings no-write regressions; tunnel travel, stage/progress and aperture suites.
- The changed video Java classes, `StreamLoader.kt` and the streaming activity (then `Game.java`, now `DelosStreamActivity`) compiled against the Android SDK and the real AndroidX/Compose dependencies. This was not a full APK/D8/resource/manifest build.
- NDK arm64 C++ syntax checks passed for the renderer, YUV bridge and SGSR HDR output.
- Java-generated JNI declarations were checked against the native definitions; unsupported-ABI stubs were checked with the NDK's ARM target.
- All **13** native shaders compiled with the pinned NDK `glslc`; regenerated bytes matched `shaders_spv.h` of that day (SHA-256 `8ab203b84a39650ee327b22750c69fd10e03d787f67c36b6574b7ab4e48eaae7`).
- The GLES arrival fragment was exercised in headless WebGL2 after only adapting GLSL 3.10 declaration syntax to GLSL 3.00. Identity had zero channel error, warp changed 56,637 pixels of the synthetic coordinate/checker source, mip blur reduced checker variance, RGB path drew with GL error 0. This software-renderer shader smoke is not Android/HDR presentation or hardware-FPS proof.
- Two independent static reviews found no remaining demonstrated blocker/high regression in the Java/GL handover and native worker/HDR lifetime paths. Static review is not device evidence.

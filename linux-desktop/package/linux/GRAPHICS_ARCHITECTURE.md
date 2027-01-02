# DELOS Linux graphics architecture

## In-process engine: the video inside the DELOS window

The engine draws the stream inside DELOS's own window, under the stream's
overlays (menu with its blur, statistics, toasts, exit portal), so the video is
part of Skia's drawing. Two routes reach it, chosen per frame:

- **GPU frames (VA-API).** The decoded VA surface never reaches the CPU. VA
  video processing converts it (the frame's matrix and range, the same reading
  of the frame's colour as Lee's EGL renderer) into one of four RGBX surfaces;
  each surface is exported once as dma-buf with Lee's VA export
  (`va_surface_export.cpp`) and imported into the window's GL context
  (Skiko draws with GLX) with `GL_EXT_memory_object_fd`, then drawn by Skia as
  an adopted texture. Skiko's GL context and Skia context are found by
  reflection (`SkikoGlContext`). Before the first import into a context, a
  known picture goes through the same path and is read back; any mismatch,
  a missing extension, a window without GL or a failed conversion turns the
  route off for the session (`[DELOS GL frames]` log lines) and frames take the
  CPU route. `DELOS_VIDEO_GPU_FRAMES=0` turns it off for A/B runs.
- **CPU planes (everything else).** The decoder copies the picture's planes as
  they are into four Skia-owned planar 4:2:0 slots (NV12 is de-interleaved,
  rare formats go through swscale without colour change) and a Skia runtime
  shader makes the colour on the GPU. No swscale colour conversion, no BGRA.

Frame pacing: Lowest latency draws each frame as soon as it is decoded, one a
refresh. A frame that comes when its refresh has a picture already is held for
the next one, and a newer frame takes its place (`StreamPacing`; numbers in
`docs/STREAM_QUALITY.md`). Whatever else redraws the window (the mouse, the
statistics, an animation) waits for the next frame or the next refresh
(`PacedDraws`). Where the display's refreshes cannot be read, every frame is
drawn at once.

First frame: when the connection runs but no frame has come out of the decoder
10 s later (the connection's own first-frame budget), the start fails with
Android's result for a video decoder that could not start ("This device couldn't
start the video decoder."), instead of leaving the player in front of a black
stream. The connection's own watchdog covers only the network (no video traffic,
no complete frame). After Lee's (@waspsoton) NO_VIDEO readiness rule. A Remote
Input stream has no picture and stays: the bridge starts it without video
callbacks (`NativeMoonlightConnection.NO_PICTURE`), so the core drops the PC's
one black picture, opens no decoder and asks for no key frame.

Measurement: `NativeStreamLinuxTest.decodedFramesAreDrawnAtTheNextRefresh`
draws a 1280x800 90 fps clip at a 90 Hz refresh into an offscreen GLX context
(the kind Skiko's windows use) twice, GPU frames on and off, and prints decode
time, available-to-drawn latency, frame time (scene plus GPU) and process CPU.

## DELOS output: DELOS Pearl and Sharpen only

The upscaler of Android's DelosOutput stage, ported 1:1 (docs/PEARL.md is its specification; owner, 2026-12-12).

| Part | Where |
|---|---|
| The passes (Android's `Pearl.java`, line for line) | `binding/video/LinuxPearl.kt`, the net and the steps around it (docs/PEARL.md "Steps around the net": CDEF next to edges, still blend, detail carry, deband and grain at strength 0, the QP gate's scaling at exponent 0); the shaders are Android's assets `delos/pearl_*.frag` and `sharpen_only.frag`, unchanged except the version line (`LinuxGlPrograms`: `#version 430`, or `410` on macOS for checks) |
| The net, its bit-rate input, the CPU references | Nacre (`delos/nacre.json`, `NacreNet` format 3: the output-height input `on` = clamp(2 log2(outH / 1440), −2, 2) of `LinuxPearl`'s own output height, folded into layer 1's bias with the bit rate and the scale; strength 1), `PearlQuality`, `PearlFilter`, `PearlSteps`, shared with Android (`shell-desktop/shared-sources.txt`); the decode units' sizes come from the bridge (`onVideoFrameReceived(..., frameNumber, bytes)`, Android's `submitDecodeUnit`) |
| The stream's per-frame QP (docs/PEARL.md "Stream QP") | `StreamQp`, `StreamQpParser`, shared with Android; the bridge copies each assembled frame (PC and PlayStation streams, not PyroWave) into one reused Java array and calls `onVideoUnit(data, length)` (`reportUnitBytes`, Android's `submitDecodeUnit` `streamQp.add`) right after `onVideoFrameReceived` of the same unit; `LinuxDelosOutput.addPicture` reads it into `PearlQuality.qp` under the unit's presentation time (`queued` and `released` at once: both windows draw a frame with `timestampNs` = its presentation time × 1000, Android's render timestamp) and logs the 5 s summary. The stage finds the drawn picture's record with `StreamQp.drawn(timestampNs)`: the steps' mean Qstep and the near-empty test |
| The Neural model setting | DELOS Pearl's net is the shared Neural model setting (`list_pearl_net`, Android's `PearlNet`), today only Nacre 1.2 (owner, 2026-12-13; the debug-only comparison switch with Nacre 2 faithful and gq1 was removed, DELOS-android #274). The stream menu row is live in SDR and HDR: `LinuxDelosOutput.setPearlNet` makes a new `LinuxPearl` with the model and draws a repeat again; a stored model this build no longer has reads as the default. |
| The steps' per-picture inputs | `LinuxPearl.Frame` (Android's `Pearl.Frame`), filled in `LinuxDelosOutput.upscaled`: the mean and the picture's Qstep, and with DELOS Tide on its result's luma, a refinement as the same picture, and Tide's motion field (`LinuxTide.pearlMotion`, Tide.java's: `LinuxTideMotion`'s field the warp samples, scaled to stream pixels) |
| Reuse of a near-empty repeat | Without frame generation a frame whose decode unit is below a fifth of the 30-picture mean (`StreamQp.belowMean`) and whose picture did not change on the repeat test's grid (`LinuxPictureChange`, Android's `PictureChange`, which `LinuxTide.classify` uses too) shows the previous Pearl picture again |
| The stage: controls, sizes, status, GPU time | `binding/video/LinuxDelosOutput.kt` (MediaCodecDecoderRenderer's live controls, `DelosOutputDimensions`, `effectiveSharpness`, timer queries for the statistics' Upscaling row) |
| In the window's draw | `nativeapi/DelosOutputPass.kt`: the passes run in the DELOS window's GL (Skiko's context, `context.resetGLAll()` after), before Skia flushes the frame; Skia then draws the result into the picture's place with a bilinear resample (Android's `supersample_present.frag`). The result is copied into a texture of the window's own image (one GPU copy) so Skia never owns the stage's textures. 4:2:0 planes are turned into colour by Skia into a texture of the pass first |
| GL calls | `nativeapi/LinuxGl.kt` + `src/native/delos_gl.cpp` (entry points through `glXGetProcAddressARB`; a missing one turns the stage off) |
| In the HDR stream window | `nativeapi/HdrDelosOutput.kt` + `src/native/hdr_stage_gl.cpp` (the presenter's `DelosHdrStage`) + `StageLink` in `hdr_presenter.cpp`: the same stage, below |

The input is the picture as decoded: a VA-API or PyroWave GPU slot (its top row first) or the CPU planes. PyroWave streams run Pearl
here too (Android's PyroWave keeps SGSR 1 because its Vulkan renderer has no Pearl; on Linux its frames reach the same GL path).
The screenshot and Ambient mode read the picture as decoded. A stage error draws the picture directly and reports the upscaler
unavailable until it is switched again (Android's direct-output fallback).

**HDR streams (DELOS-linux#29).** The HDR stream window (below) runs the same stage, the same passes and constants, on the PQ code
values, as Android does (docs/PEARL.md "HDR"): ten-bit pictures in RGBA16F (`LinuxPearl(tenBit)`, the stage's own picture and the
display-size copy for Tide too), the net told the picture is HDR. While neither the upscaler nor frame generation runs, the presenter
asks the stage first (`DELOS_HDR_STAGE_IDLE`, `HdrDelosOutput.idle`) and skips the copy and its waits below; on the Steam Deck OLED
(1280×800 HEVC HDR) that copy and its wait cost 1.7–1.9 ms of every draw. The draw after one that ran the stage still runs it, so the
stage frees its frame generation in its own GL context. Otherwise the presenter's thread first copies each decoded frame at its own
size into an RGBA16F texture in the frame's own colour (libplacebo draws it with the same colour space on both sides, so the BT.2020
PQ code values stay PQ code values: only the planes become RGB, Android's stream copy). It lends that texture, a Vulkan image whose
memory is a dedicated allocation exported as OPAQUE_FD, to a GL context of the bridge's own on the same thread (a pbuffer on its own X
connection, the kind Skiko and the GL tests use; `GL_EXT_memory_object_fd`, the way PyroWave's Vulkan images reach the DELOS window):
held for the external queue family in the general layout once the GPU's work on it is done (`pl_vulkan_hold_ex`, a timeline
semaphore the presenter waits for), and taken back once GL has finished (`glFinish`). The stage's result is copied the same way into
a second RGBA16F image, which the window draws in the frame's place with the frame's colour space and HDR metadata and a bilinear
resample (Android's `supersample_present.frag`), so the swapchain's HDR10 colour and metadata are the plain path's. The presentation
size is the frame's size where the scale mode puts it, as the DELOS window's destination rectangle. A GL that runs on another GPU
(`GL_EXT_memory_object` device UUIDs), lacks the memory objects or cannot import the images makes the stage unavailable for the
stream (the menu says so, the frames are drawn directly); the effects (the menu's blur, the exit's zoom, the arrival, Ambient mode,
the Compact pill) work on the stage's picture, the screenshot on the frame as decoded. Not done: the warm-up (`Warmer`) does not
compile the stage's draw, so the first picture through it may wait for its shader once (libplacebo's cache keeps it from then on).

### Checks and cost

`LinuxPearlGlTest` runs the app's passes in an offscreen GL of the window's kind against `PearlFilter` (synthetic 256×144 picture,
three bit rates, Sharpness 0 and 100, both orientations): mean difference 0.24–0.26 code values, at most 9–13 at single edge pixels
(the app's 8-bit and half-float storage), and Sharpen only within one code value of `SharpenOnly`. With the HDR window's input
(RGBA16F, ten-bit PQ code values 0.1–0.8, the net's HDR flag): mean 0.48–0.57 ten-bit codes, single pixels up to 85 ten-bit codes
(0.083; SDR 0.055; 0.09–0.15 % of the values over 16 codes), every value inside 0–1; through `LinuxDelosOutput` a 203-nit and a 1000-nit patch stay within 1.1 and 1.3
ten-bit codes and a ramp keeps its ten-bit steps (362 levels across 384 pixels from 256 in the stream; 8 bits would leave about 100).

The steps around the net (`pearlsStepsOnTheDesktopGlFollowTheCpuReference`, Android's `check_glsl.py --steps` on the Steam Deck OLED,
2026-12-13): three pictures in a row (a picture; its right half moved 3 px, which a motion field says; a refinement of that one) with
mean Qstep 20 and DELOS Tide on, so the CDEF smoothing, the still blend and the detail carry all run, against `PearlSteps.frame` (the CPU
reference that Android's `PearlStepsTest` holds to the PyTorch steps within 2e-6): SDR mean 0.35–0.37 code values, single pixels up to
11; HDR (Sharpness 100) mean 0.55–0.59 ten-bit codes, single pixels up to 83; both orientations alike. The steps themselves changed
those pictures by 0.32–0.92 code values on average (HDR 0.38–1.84 ten-bit codes). `LinuxDelosOutputTest` checks that a unit's record
is found by its presentation time in nanoseconds, the windows' `timestampNs`.

The nets against PyTorch (`pearlOnTheDesktopGlFollowsThePyTorchGoldenPictures`, Steam Deck OLED, 2026-12-13): Android's
`NacreNetTest` golden pictures, the PyTorch Pearl at each case's bit rate, scale and output height, through `LinuxPearl`: Nacre
mean 0.34–0.44 code values with 8-bit stream pictures (single pixels up to 14) and 0.10 with half floats (up to 3.7); gq1, the
debug switch's old net, 0.29–0.32 (up to 9) and 0.09–0.11 (up to 1.9). With Nacre the earlier checks against the CPU reference
read 0.35 (SDR) and 0.48–0.53 ten-bit codes (HDR steps); the GPU times above are unchanged within 0.1 ms (Nacre's extra input
is folded into a bias).

`HdrDelosOutputTest` runs the whole HDR chain without a window (the presenter's stream copy, the bridge's GL, Pearl, the result back
in Vulkan, drawn into a BT.2020 PQ target) against the plain path on a P010 BT.2020 PQ frame with a host's HDR10 metadata: on the
Steam Deck OLED the 203-nit and 1000-nit patches are within 1.5 and 1.3 ten-bit codes of the plain path's (which shows them at PQ
0.5810 and 0.7523) and the ramp has 368 ten-bit levels (plain 348). `HdrStageWindowTest` (`-PhdrSmokeWindow`) runs the stream window
itself with the stream's pacing and the stage: a 30 fps 960×540 P010 PQ picture with Pearl and Tide 2× in gamescope's HDR session on
the Steam Deck OLED (2026-12-12; the container needs gamescope's WSI layer from the host, `VK_ADD_IMPLICIT_LAYER_PATH`): stream and
swapchain PQ, the stream's 1000-nit mastering metadata, Pearl at 1280×720 (GPU 1.7 ms), game 30.2 fps shown 60.4 fps, all 91
presented pictures PQ, render time (map to submit, the stage's copy and waits included) 7.8–9.7 ms a picture. A test program Steam
did not start is not gamescope's focused app, so the panel kept showing Steam (a gamescope screenshot shows that): the picture on the
panel itself was not seen.

GPU time on the Steam Deck OLED (Van Gogh, radeonsi, Mesa 26.2, OpenGL 4.6 compatibility), `LinuxPearlGpuTimeTest`
(`DELOS_PEARL_BENCH=1`, median of 200 frames, 2026-12-12):

| Stream → output | GPU | Wall time, GPU drained |
|---|---|---|
| 1280×720 → 1422×800 (720p filled to the panel's height) | 3.19 ms | 3.78 ms |
| 1280×720 → 1706×960 (720p at its own size, supersampled 4/3) | 3.44 ms | 4.01 ms |
| 1920×1080 → 1280×720 | 4.55 ms | 6.01 ms |
| 1920×1080 → 1422×800 | 4.80 ms | 6.23 ms |
| 1280×720 → 1920×1080 | 3.66 ms | 4.23 ms |
| 1920×1080 → 2752×1548 | 6.63 ms | 8.08 ms |

The stage's own per-pass split at 720p → 800p: deblock 0.49, net 0.55, mix and smooth 0.46, detail 0.49, upscale 1.08 ms. A 1080p
stream on the Deck costs most because Pearl works at the stream's size; at 60 fps (16.7 ms) every case fits, at 90 Hz the 1080p ones
take about a third of the frame.

With the steps on (the same bench, 2026-12-13, `LinuxPearlGpuTimeTest`'s second row per size: the quantiser known, Tide's carry
without motion on every frame, random pixels, so every block is an edge: the CDEF's worst case), against the same run without them:

| Stream → output | GPU without | GPU with the steps |
|---|---|---|
| 1280×720 → 1422×800 | 3.60 ms (a warm-up outlier; 3.19 above) | 3.21 ms |
| 1280×720 → 1706×960 | 2.77 ms | 3.41 ms |
| 1920×1080 → 1280×720 | 3.67 ms | 6.13 ms |
| 1920×1080 → 1422×800 | 3.79 ms | 6.22 ms |
| 1280×720 → 1920×1080 | 2.58 ms | 3.52 ms |
| 1920×1080 → 2752×1548 | 5.40 ms | 7.90 ms |
| HDR 1280×720 → 1422×800 | 2.55 ms | 3.59 ms |
| HDR 1920×1080 → 1422×800 | 4.81 ms | 7.39 ms |
| HDR 1280×720 → 1920×1080 | 2.94 ms | 4.08 ms |
| HDR 1920×1080 → 1920×1080 | 5.34 ms | 7.90 ms |

The smoothing pass with the CDEF costs most on the Deck (1080p: 1.81 ms against 0.39 without it; cells 0.25, directions 0.02), then
the carry (0.58 ms at 1080p, 0.75 in HDR); the change pass is 0.02 ms. On a real stream far fewer blocks are edges than on random
pixels (Android's Mac bench: 4.27 ms on a stream frame against 4.71 on noise). A 1080p stream with every step stays inside 60 Hz
(16.7 ms) but takes about two thirds of a 90 Hz refresh (11.1 ms) on its own.

HDR (the HDR window's RGBA16F PQ pictures, the same bench, 2026-12-12; this run's SDR numbers were 2.48 ms for 720p → 800p and
3.80 ms for 1080p → 800p):

| Stream → output, HDR | GPU | Wall time, GPU drained |
|---|---|---|
| 1280×720 → 1422×800 | 2.53 ms | 2.93 ms |
| 1920×1080 → 1422×800 | 4.84 ms | 5.31 ms |
| 1280×720 → 1920×1080 | 3.01 ms | 3.46 ms |
| 1920×1080 → 1920×1080 | 5.37 ms | 5.83 ms |

The half floats cost most in the stream-size passes (deblock, mix, smooth: 1080p → 800p 2.16 ms against 1.47 in SDR). The HDR window
adds the stream copy and two waits for the GPU on its own thread per new picture (not measured on their own).

## DELOS Tide

Frame generation after the DELOS output, Android's `Tide.java` ported 1:1 (docs/FRAME_GENERATION.md is its specification; owner,
2026-12-12). No desktop GL offers the Adreno driver's motion estimation (`GL_QCOM_motion_estimation`), so Linux always uses the
own motion that Android runs on every GPU without it: DELOS for Apple's pyramidal Lucas-Kanade flow, shared with Android.

| Part | Where |
|---|---|
| The pair, repeat test, plan and passes (Android's `Tide.java`, `TideCamera.java`) | `binding/video/LinuxTide.kt`, `LinuxTideCamera.kt`, with the shared `TideShaders`, `TideDecisions`, `TideCameraFit` |
| The own motion (Android's `TideMotion.java`) | `binding/video/LinuxTideMotion.kt`; its GLSL (`TideShaders.MOTION_*`), constants and CPU reference (`TideFlow`) are shared |
| The schedule | `LinuxDelosOutput.frame`: a new picture shows its first interpolated frame, each later draw the step whose refresh it lands in, counted from the refresh the picture showed on; `nextDrawNanos` plans the next draw just after the refresh before the step's own; the waiting anchor (Android's `TideAnchorPacer`, shared): each picture's work from its draw to the end of its anchor is read back from GL timestamp queries (`glQueryCounter`, on `System.nanoTime` through `GL_TIMESTAMP`), and when it would not end before the draw's refresh (the window's estimate, or the HDR presenter's MAILBOX refresh; none with a vsync swap) the picture's draw only prepares the pair and the anchor and every step follow 1 or 2 refreshes later; the draw right before the pair's own picture holds a new picture for a refresh. `prep=` in the `Frame generation:` log |
| In the window's draw | `DelosOutputPass` gives each draw its refresh (the window's present estimate, `LinuxPresentTimes.estimate`, while it swaps without vsync) and the display's period; `WindowFramePacer` redraws at the planned time and lets a draw with a due step start without waiting for a decoded frame (`PacedDraws.beforeDraw`) |
| In the HDR stream window (DELOS-linux#30) | The same stage on the window's RGBA16F PQ pictures (`HdrDelosOutput`, the DELOS output above): the pair keeps its source's format (Android's `Tide.java` reads it from the source texture), so the frames are made from the PQ code values in half floats with the same constants as on Android. `HdrFramePacer` gives the presenter the planned step times (`DELOS_HDR_PACE_DRAWN`) and answers a draw without a new picture but with a due step (`DELOS_HDR_PACE_BEGIN` −2), which then draws the last picture through the stage again; each draw's refresh is the MAILBOX refresh after it (`HdrFramePacer.presentAfter`) |
| Controls and statistics | `NativeStream`: the stream menu's Frame generation (`isFrameGenAvailable`, `setFrameGenMultiplier`) and the game / shown frame rates (`takeFrameGenRates`); `DesktopDecoders.frameGeneration` shows the Settings row where the DELOS output runs |

Differences from Android, each a technical limit or not ported: no driver extrapolation and no orientation pass (the own flow's
vectors have a known orientation);
the log-only vector statistics are not ported; the repeat test reads the full pictures (Android's `classify` before the upscaler and
Tide at the display size after a supersampling Pearl are not ported: Tide runs on Pearl's output at its internal size).

### Tide checks and cost

`LinuxTideGlTest` (offscreen GL of the window's kind): the own motion's passes against `TideFlow.Reference` on a 240×136 luma
moved by 2.5/−1.25, 13/6 and −20/9 px (Steam Deck: inner cells 0.007–0.058 luma px apart on average, 0–7 of 264 over 0.25 px),
and a 30 fps pan on a 120 Hz plan through `LinuxDelosOutput.render`: each picture's refresh shows the frame halfway to the
picture before, 0.28 of 255 off the true one (holding the picture: 12.9–13.1), and the next draw is planned just after the
following refresh for the picture itself. The same pan as an HDR window's RGBA16F picture of ten-bit PQ code values: the halfway
frame is 0.46–0.48 ten-bit codes off the true one (holding: 31.2–31.6), stays RGBA16F and inside 0–1, and the picture itself comes
back exactly.

GPU time on the Steam Deck OLED (Van Gogh, radeonsi, Mesa 26.2, OpenGL 4.6), `LinuxTideGpuTimeTest` (`DELOS_TIDE_BENCH=1`, a 30 fps
synthetic pan with 4× on a 120 Hz plan, median of 60 pairs, 2026-12-12):

| Picture (luma) | Own motion alone | First frame of a pair | Each further step |
|---|---|---|---|
| 1280×800 (640×400), slow pan / fast turn | 0.26 / 0.30 ms | 3.36 / 3.49 ms | 1.59 / 1.63 ms |
| 1920×1080 (960×536), slow pan / fast turn | 0.38 / 0.43 ms | 6.37 / 6.57 ms | 3.16 / 3.24 ms |
| HDR 1280×800 (640×400), slow pan / fast turn | 0.26 / 0.30 ms | 3.85 / 3.96 ms | 1.71 / 1.82 ms |
| HDR 1920×1080 (960×536), slow pan / fast turn | 0.38 / 0.43 ms | 7.24 / 7.57 ms | 3.34 / 3.53 ms |

The first frame of a pair includes the repeat test, both lumas, the motion, median, best of nine, still mask, dense field and the
frame. With Pearl in front (3.2 ms for 720p → 800p, 4.8 ms for 1080p → 800p) a game frame fits 60 Hz easily; at 90 Hz a 1080p
picture's first frame and Pearl take about 11 ms of the 11.1 ms refresh. The fast camera search did not start on the synthetic fast
turn (48 luma px per frame, beyond the flow's ±24 px reach: the flow's vectors stay under the search's trigger). The whole draw chain
(Pearl supersampling, Tide 2×, a 30 fps game in a 60 fps stream on 120 Hz, wall time with the GPU drained) takes for a new picture
7.9 ms at 800p and 14.2 ms at 1080p in SDR, 8.7 and 15.6 ms in HDR (the draw between two decoded frames 0.1 ms): at 1080p a new
picture needs more than one 120 Hz refresh in both. Not verified: a live stream with Tide on the Deck or a desktop.

## HDR streams: the HDR stream window (DELOS-linux#7)

An X11 window is never HDR on a Wayland desktop, and the DELOS window is one
(AWT on XWayland). An HDR stream therefore shows in a native window of its own,
full screen over the DELOS window, drawn by the HDR presenter
(`libdelos-hdr.so`, `hdr_presenter.cpp`; Moonlight Qt's Vulkan renderer
`plvk.cpp`, ported):

- **Start: the whole launch in the HDR window, one entrance.** With HDR on, the
  shell's own launch (its tunnel) stays in front of the DELOS window while the
  stream decides whether its window opens (the probe and the window, about
  0.2 s; `HdrEntrance`, `NativeStream.holdsShell`). The window opens at the
  display's full size before the launch asks the PC for HDR, with an HDR10
  swapchain from its first picture, and runs the stream's whole interface from
  then on: the loader and its tunnel (which go on from the shell's), the
  arrival, the menu. It shows at once but stays fully transparent (the
  swapchain is premultiplied) while the window manager opens it, so KWin's
  scale-in (200 ms times its animation speed, `HdrReveal`; GNOME about 350 ms;
  none in gamescope, where no clear frame is drawn either) runs on nothing
  visible; then it shows its content at once (`stream window shows its
  content … ms after it was shown`). Only then does the DELOS window turn
  black under it, and only then does the loader open onto the stream: the
  arrival (`LaunchArrival`'s pose, `kArrivalShader`) is drawn over the HDR
  picture, so the game appears once, already in HDR. The DELOS window never
  draws the game in an HDR stream, and no SDR copy of the frames is made. The
  entrance is bounded (`HdrEntrance`): a window that does not show its content
  within 2 s of the connection is taken as shown, and `HdrWatchdog` (its own
  timer thread, not the UI thread) ends a stream whose HDR window takes no
  frame or stops presenting, with a message. (Earlier previews ran the launch
  in the DELOS window over SDR copies and handed over: the game appeared
  twice.)
- **Cancel while the stream decides.** B then reaches the stream (it takes
  every key from its start), which cancels its loader. The start stops at its
  next step (`NativeStream.goOn`): no HDR window opens, no pacing, request to
  the PC, game launch or connection follows. The shell stayed resumed in front
  of the stream, so its lifecycle passes through paused and back to resumed
  (`ShellLifecycle`), as Android's shell activity does under a stream activity
  that finishes: the shell's return ends its launch scene and gives the focus
  to the started game, else to the screen's element. A D-pad press that still
  finds no element focused gives the focus back first (`ShellFocus`).
- **No compile on the screen.** libplacebo compiles a pass the first time it
  draws it (about 200 ms for the first picture on the Steam Deck, the same for
  the menu's first blur: 17 to 22 dropped frames). The `Warmer` draws, on a
  thread of its own and off the screen into a texture like the swapchain's,
  what the window is about to draw: the window without a picture while it is
  still clear (the reveal waits for it), and with the stream's first frame the
  picture plain, in the arrival, the exit's zoom, the menu's blur at every
  strength it animates through and Ambient mode. The window shows frames once
  that frame's warm-up is drawn (at most 1 s; until then the interface over
  black, as before the first frame). The compiled passes are kept in
  `$XDG_CACHE_HOME/delos/hdr-shaders.cache` (libplacebo's `pl_cache`), so a
  later stream finds them at once. The log shows `warm-up … done in … ms` and
  `its first picture went to the screen … ms after that (map, acquire,
  compose, submit)`.
- **Exit.** When the stream ends the HDR window keeps its last picture; once
  the DELOS window under it shows the shell again, it presents one fully
  transparent frame and hides, so KWin's close animation runs on nothing
  (gamescope has none). The exit's zoom and portal play in the HDR window
  before that.
- **The second window stays unseen.** KDE Plasma: the window asks the Plasma
  shell (`org_kde_plasma_surface`) to stay out of the task bar and the window
  switcher (`hdr_session.cpp`). gamescope shows one window of an app (the
  newest mapped one): while the HDR window shows, the DELOS window is hidden.
  At the end it comes back fully transparent (`_NET_WM_WINDOW_OPACITY` 0, no
  window gamescope shows or focuses), because a shown-again window still has
  the picture it was hidden with (the launch tunnel flashed for about 140 ms,
  DELOS-linux#12); when its fourth new picture starts (at most 500 ms), the
  earlier ones showing the exit's flat cover and arriving portal, it turns
  opaque and the HDR window leaves: the portal goes on from the HDR window's
  last, flat picture as on Android. The shell keeps that cover while the
  portal arrives, even as the window resumes again with each focus change.
  The stream counts as focused while either window has focus (150 ms
  settle), and clipboard sync follows that.
- **Window and surface.** SDL creates the window: a native Wayland window on a
  Wayland desktop (KDE, GNOME and the rest, through the Vulkan driver's
  colour-management support), an X11 window in gamescope (Steam Deck Game Mode,
  through gamescope's Vulkan layer; its Wayland path has no HDR yet). The layer
  is active only with `ENABLE_GAMESCOPE_WSI=1`: Steam sets it for what it
  starts, and DELOS sets it itself in gamescope where a launcher did not pass
  it on. `DELOS_HDR_VIDEO_DRIVER` overrides the choice. It opens on the display the
  DELOS window is on (the SDL display with the same bounds, else the one that
  holds the DELOS window's display's middle, else the first).
- **One SDL thread.** Every SDL call (the window, its events, the probe) runs on
  the controllers' thread (`SdlThread`, LinuxInput's poll), which pumps SDL's
  events; an event watch turns the window's events into the presenter's input
  queue and keeps its size. The presenter's own thread only renders (Vulkan and
  libplacebo). Rumble and controller forwarding call SDL's game controller
  functions from the stream's threads; SDL2 guards those with its joystick lock.
- **Detection.** HDR is offered only where the window's Vulkan surface lists
  `VK_COLOR_SPACE_HDR10_ST2084_EXT`, a display shows HDR, the GPU imports
  dma-bufs and VA-API decodes HEVC Main10 or AV1 10-bit. The settings show the
  HDR switch from the same probe (a hidden window at start); each HDR stream
  probes again before it starts. `DELOS_HDR=off` never offers HDR,
  `DELOS_HDR=force` takes a working presenter's surface as HDR10 (for tests
  where a hidden window lists less). The display (owner, 2026-12-12: no HDR
  where the display has none, as Android's `Display.getHdrCapabilities` and
  Apple's potential EDR decide; `DelosHdrSession::displayHdr`, the probe's
  `hdrDisplay=` part): gamescope's WSI layer lists HDR10 only while gamescope's
  output is HDR (`GAMESCOPE_HDR_OUTPUT_FEEDBACK`), so there the surface
  decides. KDE and GNOME list HDR10 for any output they can map PQ onto, an SDR
  monitor's too, so a desktop asks the compositor for each output's own colour
  (`wp_color_manager_v1.get_output`): an output in an HDR mode (PQ or HLG) or
  with room above its SDR white (its brightest over its SDR white above 1.05)
  offers HDR. Without colour management a connected display whose EDID lists
  PQ (the CTA-861 HDR static metadata block) does. The Steam Deck OLED's panel,
  known by its EDID as gamescope knows it (vendor VLV, product 0x3003 or
  0x3004), always offers it (below). Not seen: a desktop with an SDR or an HDR
  monitor (the Deck stayed in Game Mode).
- **EDR on the Steam Deck's desktop.** The Steam Deck OLED's panel EDID lists
  only the SDR transfer function (its HDR static metadata block: traditional
  gamma, 603.7 nits), so KWin offers no HDR mode for it, only EDR (extended
  range): [ValveSoftware/SteamOS#2353](https://github.com/ValveSoftware/SteamOS/issues/2353).
  gamescope (Game Mode) has its own Deck OLED profile and shows full HDR. KWin
  still lists HDR10 for the window and maps the PQ picture into the screen's
  range, which the owner judged richer than an SDR stream, so DELOS keeps HDR
  available there and the HDR setting's help says that the desktop offers only
  EDR and Game Mode full HDR. The window asks the compositor for its preferred
  image description (`wp_color_management_v1`, re-read when it changes, e.g. the
  brightness slider) and logs `the compositor's preferred colour for the stream
  window: transfer=… reference=… targetMax=… headroom=…` (Deck at full
  brightness: gamma 2.2, 200/200 nits, headroom 1.00). Capping the stream's
  metadata at that range brought the menu to SDR white but made libplacebo
  tone-map the picture about a fifth less saturated, so the metadata stays the
  stream's. KWin maps the PQ window's peak to the screen's brightest and
  compresses below it, so the interface's white at 203 nits showed at 184 of
  255 against SDR windows' 243. On such a desktop (an SDR preferred colour)
  the interface's white is therefore 0.83 × the stream's peak × SDR white ÷
  brightest, re-read each frame (`the interface's white on this EDR desktop:
  … nits`); measured on the Deck it shows at 243–244, as in SDR, and the video
  is unchanged. gamescope and real HDR outputs keep their own white.
- **The Compact pill's backdrop.** The interface layer is transparent over the
  presenter's video, so the pill's Skia backdrop filter would blur nothing.
  shell-desktop's `LocalBackdropBlur` reports the pill's rounded rectangle,
  blur and opacity instead (`DelosHdrEffect.pill*`), and the presenter draws
  the video under it small, blurred (with the menu's blur, as one Gaussian),
  cut to the rounded shape, as a layer under the interface, in the stream's
  colour.
- **Frames.** An HDR stream asks the PC for HEVC Main10 (or AV1 Main10 with AV1
  forced). The VA-API P010 frame goes to libplacebo as it is
  (`pl_map_avframe_ex`, its dma-buf), with the host's mastering and light-level
  metadata (`LiGetHdrMetadata`) attached unless the bitstream brought its own.
  libplacebo converts BT.2020 PQ into the swapchain's colour space, which
  follows the stream's (the host switching HDR on or off mid-stream): every
  frame of an HDR stream goes to the presenter, 8-bit and software-decoded ones
  too.
- **Pacing.** The Frame pacing setting paces an HDR stream exactly as an SDR
  one: `StreamPacing` (Lowest latency, Balanced, Smoothest, Fast V-Sync, Phase
  lock; consoles without Phase lock) is one implementation for both windows.
  The presenter keeps the decoded frames in four slots and asks it through the
  stream bridge (`HdrFramePacer`) which frame each draw shows and when the
  next draw is due. MAILBOX swapchain where the surface offers it (Wayland
  compositors, gamescope): the compositor shows the newest at its refresh, as
  the DELOS window's frames are, and `StreamPacing` gives it one frame a
  refresh, so none replaces another there; FIFO made every frame wait for the display
  and for a free image (about 12 ms on the Steam Deck). Elsewhere, or with
  `DELOS_HDR_PRESENT_MODE=fifo`, FIFO with one queued image (plvk.cpp's
  order). Every 5 s it logs
  `[DELOS HDR] counters presented=… dropped=… frameWaitMs=… renderMs=…
  interfacePictures=…` to stderr, and the diagnostic log gets `HDR window
  shown|hidden: received=+… presented=+… dropped=+… frameWaitMs=… renderMs=…
  interfaceFps=… interfaceAnimFps=… interfaceMs=… interfacePictures=+… causes:
  …` for the last 5 s (the interface's drawings per second overall and while
  it animates, their mean time, the pictures the window took, and the three
  snapshot states that changed before the most drawings, with their values
  now), with the HDR window's focus changes and, at the stream's end, how many
  stream pictures the DELOS window drew (0 in an HDR stream). Each presented
  frame's wait and render time and its present time feed the statistics panel
  and the A/B numbers as the DELOS window's drawing does (`avail->draw`,
  `draw`, 1 % low), with the presenter's received and presented counts as the
  incoming and rendering rates.
- **The stream's interface.** The very same stream layer as in an SDR stream
  (the loader and tunnel, menu, statistics, toasts, result, exit portal, the
  video's pointer) is composed with the DELOS window's composition locals and
  its dp size (`HdrOverlayScene`, `InterfaceScene`: Compose's canvas-layers
  scene drawn into any canvas) and drawn on the GPU: Skia's Vulkan backend on
  the presenter's own device and queue (`HdrInterfaceRenderer`,
  `DirectContext.makeVulkan`) draws straight into one of two interface
  pictures (libplacebo textures handed over with `pl_vulkan_hold_ex` and
  `pl_vulkan_release_ex`, timeline semaphores both ways). Only the presenter's
  thread uses the device: the interface's thread only says that a new picture
  waits, and the presenter calls the renderer between its frames, so the two
  threads never wait on each other's locks (they did, and froze). Nothing is
  drawn on the CPU, read back or uploaded. Skia's Vulkan gradients of exactly
  three or four intervals come out wrong in 8×8-pixel blocks on the Steam
  Deck's RADV (Mesa 26.2; DELOS-linux#12: the exit portal's specks), so the
  shared gradients the HDR window draws go through `blockSafeStops` (Android
  `ui/Art.kt`): five intervals, the same look.
  The window blends the newest picture over the video as plvk.cpp draws its
  overlays, in the colour the desktop shows SDR windows in: gamma 2.2 (KWin
  blends and shows sRGB content as gamma 2.2; the piecewise sRGB curve made the
  dark greys about half again as bright, a washed-out menu) with SDR white at
  203 nits (BT.2408). KWin maps PQ's 203 nits to its own SDR brightness, where
  it shows SDR windows' white, so the interface matches the desktop; HDR
  content above it follows the same slider (KWin's design), so a game can look
  brighter than on another device when the SDR brightness is above 203 nits.
  In gamescope the interface's white is the brightness gamescope shows SDR
  windows at (Steam's SDR content brightness on an external display, a third
  of 1000 nits on the Steam Deck OLED), as SDL reads it.
  The interface's clock (`InterfaceClock`) turns at the display's refresh rate
  and draws only when Compose has invalidations; the picture keeps running
  behind it. What the interface does to the video in the DELOS window the
  presenter does on the GPU, keeping the picture HDR: the menu's blur (the
  Gaussian Skia draws for the Compose blur, sigma 0.57735 r + 0.5: the whole
  window drawn at the size where the sigma is at most 2.5 pixels with
  libplacebo's anti-aliasing downscaler, blurred there by a separable
  Gaussian, then scaled back up; below sigma 0.75 none, so the menu's end
  leaves the exact picture), the exit's zoom and the launch's arrival (each
  change has a serial; the window reports the last one drawn over a picture,
  which makes the arrival ready and complete for the loader, `HdrArrival`). The
  window's keys take the DELOS window's way (the menu, the client's combos, the
  PC); its mouse and fingers go to the scene, except the captured mouse's
  relative motion, which goes straight to the stream; the controllers' buttons
  and the Steam Deck's back buttons follow the focused window, the DELOS window
  or the HDR one (the pads keep driving the PC either way).
- **Screenshots.** The presenter renders the last frame at its own size into an
  HDR10 RGBA16 target; Android's screenshot tone mapping (`ScreenshotPixels`,
  shared source) makes the SDR PNG.
- **SDR streams** are unchanged: the window is not opened, no frame takes it.
- **Ambient mode.** The presenter draws the fill of the bars itself (see Ambient
  mode below) as an SDR layer under the interface, in the interface's colour
  (gamma 2.2, white at 203 nits), from the picture mapped to SDR (reference
  white at SDR white, brighter light clipped), so the bars sit at SDR white's
  brightness next to the HDR picture.

Check: `./linux-desktop/gradlew hdrSmoke` (part of `test`) renders a P010 BT.2020
PQ test picture through the presenter's mapping and renderer without a window,
as uploaded planes and through a VA-API surface's dma-buf, and reads the values
back: PQ through an HDR10 target, the interface's white, black and a dark grey
(gamma 2.2) over it, the menu's blur (a smooth Gaussian over 1-pixel stripes,
the right value a sigma from an edge, the exact picture after it), the launch's
arrival in a window with bars (the picture in its place and in HDR, black bars,
its blur keeping a flat patch, no libplacebo errors), and Ambient mode's Blur
(SDR white) and Glow in the bars of a window twice the picture's height;
`-PhdrSmokeWindow` also shows the window: it must stay clear without an
interface picture and before its reveal time, then show its first picture
within a few milliseconds of the reveal (the warm-up), and present every frame
in PQ under a published interface picture and the menu's blur.
With `-PhdrSmokeWindow` the tests also run `HdrInterfacePacingTest`, which draws a
menu-like animation on the GPU into the HDR window by the interface's clock
and checks it keeps the display's pace (printing the old CPU raster path's
cost next to it). `delos-hdr-smoke --probe` prints what this session
offers. Build dependencies: libplacebo and the Vulkan headers and loader
(Ubuntu/Debian `libplacebo-dev libvulkan-dev`, Arch `libplacebo vulkan-headers`).

## Ambient mode (DELOS-android#174)

The bars around a fitted picture show a soft background made from the picture
(Settings → Appearance, More → Visuals), ported from Android's `AmbientRenderer`
with the shared `AmbientGeometry`, `AmbientGlow` and `AmbientSettings`, the same
constants and Android's shaders:

- **The DELOS window** (`AmbientPass`): in the video layer's own drawing, after
  the picture (so Remove letterboxing can draw over the game's own bars). The frame being drawn is drawn again into a small surface (either
  route: a GPU slot on the window's GL, or the 4:2:0 planes; without GL in Skia's
  CPU raster), at most every 33 ms and only a new frame, as Android's
  `PixelCopy` runs. Blur blurs that copy (Skia's Gaussian of Android's standard
  deviation) and draws it with `saturate(1.15)` and the opacity; Glow reads its
  copy back, steps `AmbientGlow` (`AmbientGlowFrames`; a copy equal to the last
  one moves nothing) and draws the light field at 1/4 of the window with
  Android's glow shader in SkSL, then blurs it. The menu's blur and the exit's
  zoom apply to the bars as to the picture.
- **The HDR stream window** (`HdrAmbient`, `hdr_presenter.cpp`, presenter API
  version 5 with the SDR pictures of the hand-off): the UI thread works out
  everything with the shared maths and hands it over as `DelosHdrAmbient` when
  it changed; the presenter copies the picture mapped to SDR as the SDR picture
  of the hand-off is, in the interface's colour (libplacebo), at the same pace,
  runs Android's blur, glow and composite shaders as libplacebo custom shaders
  and draws the result as an SDR overlay in the bars, under the interface.
  Glow's copy is read back asynchronously for the UI thread's
  `AmbientGlowFrames`, which starts from the DELOS window's glow at the
  hand-off. Differences: the colour lift is applied at the
  layer's size before it is scaled into the bars (Android: after), and while the
  exit zooms the picture the bars stay black; the menu's blur does not blur
  them.

**Remove letterboxing** (DELOS-android#289; DELOS for Apple's reference, Android's
port): in the DELOS window, every 100 ms from a new frame only, `AmbientPass` draws
the picture 32 pixels wide at its height and 32 tall at its width, reads them back
and hands each row's and column's brightest luma to the shared `LetterboxDetector`;
`LetterboxTrim` eases the cut over 560 ms (with Reduced motion, which the shell now
hands to the stream window as `LocalReducedMotion`, it jumps), and `StreamFrames`
draws on the window's frames while it moves. The fill goes around the kept part.
In the HDR stream window (presenter API version 11), `HdrAmbient` asks the
presenter for a readable copy of the whole picture at its on-screen size, capped at
640 × 360 (`DelosHdrAmbient.profileSize`); the presenter makes it at Ambient mode's
pace from a new frame, in the interface's colour as Glow's copy, and reads it back
asynchronously (`letterboxCopy`). Every 100 ms a new copy gives the same detector
both profiles (each row's and column's brightest of all its pixels: one copy
instead of Android's two thin ones), and the same trim eases the cut; the bars
(up to four rectangles: a cut on the other axis than the window's own bars),
Blur's crop and Glow's copy, viewport and bar sizes follow the kept part.
`HdrOverlayScene` runs at each display refresh, so the trim eases without new
frames.

The window reports the fill (`DesktopDecoders.ambientFill`), which shows the
rows. Checks: `AmbientPassTest` (Blur, Glow, the copy pace, in Skia's raster),
`HdrAmbientTest` (what the presenter is told) and `hdrSmoke` (the presenter's
Blur and Glow in the bars, Remove letterboxing's copy and its fill over the game's
own bars).

## Preview 24 streaming renderer ownership (history)

Removed on 2026-12-04 (DELOS-linux#6): the in-process engine above is the only
stream path, and no Moonlight Qt worker is bundled any more. From Preview 24 to
Preview 32 the default gameplay route delegated the complete session to the internally
bundled Moonlight Qt 6.2.0 worker. It used upstream FFmpeg decode, runtime
hardware decoder selection, SDL presentation/window ownership, EGL/DMA-BUF and
other available renderer implementations, frame pacing, audio and controller
forwarding. This supersedes the DELOS Compose/Skia video path for default live
sessions; that implementation remains available via `DELOS_STREAM_ENGINE=native`
for rollback and diagnostics. UI menus remain DELOS Compose. The upstream worker
is an adaptation of the Moonlight Qt application target with hidden QML UI, not
a standalone library extraction. CachyOS physical validation of the new default
packaged route is outstanding.

## Preview 23 status

Preview 23 uses a single automatic renderer-to-presentation mapping for startup
diagnostics, live Kotlin renderer setup, and JNI configuration. EGL probes now
release their temporary contexts explicitly. The stream EGL context is created
and initialized on the SDL window owner thread, detached, and then bound by a
dedicated native presentation worker. That worker consumes a bounded,
latest-frame queue and owns EGL/GLES imports and swaps; frame callbacks do not
invoke Compose/AWT per frame. Window creation/destruction stays on the UI owner.

The current selection establishes advertised/runtime-probed support, not a
successful stream import or acceptable sustained performance. Wayland physical
validation remains outstanding; BUG-010 remains open. Preview 22 is retained as
the rollback release.

## Preview 22 status

Preview 22 adds an experimental VA-API DMA-BUF presentation backend alongside
the previous SDL BGRA and Compose paths. For a candidate EGL renderer that
reports NV12 DMA-BUF import support, automatic selection can pair it with an
available VA-API decoder. On actual frames, DELOS exports VA surfaces as
composed DRM PRIME layers, passes format/plane offsets/strides/modifiers into
`eglCreateImageKHR`, samples the EGLImage with a GLES external texture, and
retains the AVFrame, exported FDs, EGLImage and fence until GPU use completes.
Unsupported layout/import/render operations reject the path; subsequent frames
return to BGRA/Compose. This reduces the CPU transfers and RGB conversion for
accepted frames, but is not yet measured or physically verified on the target.
EGL extension/format probing is only an advertised/initialized API check, not
proof of compatible VA driver exports. The bounded latest-frame queue is two
pending frames and four GPU in-flight frames. Runtime metrics report import,
queue-to-present, present blocking, rendered FPS, interval error and drops.

SDL window, context, EGLImage, GLES and swap operations are owned by the thread
that creates the SDL window (currently AWT's event thread). SDL swap interval is
requested at 1. Physical Wayland validation must check SDL's main-thread
constraints and whether compositor swaps stall the event thread. The renderer
is experimental and Compose remains the compatibility fallback. Avoid claiming
physical presentation from EGL initialization or GLES draw counters.

Moonlight Qt 6.2.0 was inspected at commit
`de2467e433821664cdd2224aad8c89a625be1ad9`. Its VAAPI/EGL implementation has
more mature export-format probing, separate/composed layer handling, EGLImage
management, texture color conversion, renderer recreation, pacing and display
event integration. DELOS uses it as an architectural reference; no Qt runtime
or source dependency is added. Moonlight Qt is GPL-3.0, compatible with DELOS's
GPL-3.0-or-later terms. Source: [renderer implementation](https://github.com/moonlight-stream/moonlight-qt/tree/v6.2.0/app/streaming/video/ffmpeg-renderers).

## Preview 21 status

Preview 21 carries the corrected selector into the live `LiStartConnection`
path. An SDL renderer that fails initialization or runtime rendering is stopped
once for that session while Compose remains the compatibility output. Decoder
startup continues through FFmpeg hardware candidates before software fallback.
Manual SDL/Compose and decoder overrides remain available for controlled A/B
testing. The selector does not claim that TTY or dummy-driver benchmarks
represent physical compositor presentation.

The graphics architecture separates capability discovery, ranking, decode and
presentation. `LinuxGraphicsEngine` ranks compatible decoder/renderer pairs
using explicit state for application support, FFmpeg codec configuration,
hardware-device availability, initialization, benchmark results and rejection
reasons. It does not discard a hardware decoder when its native surface format
differs from renderer texture formats: candidate paths include hardware-surface
sharing, transfer to NV12/YUV420P, swscale to BGRA, and native texture upload.
Possible transfer formats are marked as unvalidated until a decoder produces a
frame. Unknown profiles and maximum dimensions remain unknown. The inventory
also reports SDL render-driver formats, DRM device/driver metadata, display
server and monitor refresh rates.

The previous candidate defect had two causes. The bridge emitted
`AVCodecHWConfig.methods` as `0x2`, while Kotlin parsed the prefix as part of a
radix-16 number and treated valid hardware methods as unavailable. The ranking
also put estimated copies ahead of hardware validation, letting the software
path win ties. The parser now removes the prefix and requires the
`HW_DEVICE_CTX` bit; measured throughput, end-to-end latency, jitter and CPU
precede device validation/acceleration, with copy estimates only a final
tie-breaker. Software is selected when no usable hardware device is detected.
Low-throughput and unstable measured paths are rejected with a reason.

The selection is connected to live session startup. On application activation,
DELOS inventories codec/device capabilities, loads a matching cached renderer
benchmark if available, selects the best eligible pair, and passes the selected
hardware API and SDL renderer implementation to Moonlight/SDL. FFmpeg still
validates codec initialization and actual frame output and falls back safely;
Compose remains the renderer fallback until an SDL path has a passing benchmark.
User `DELOS_VIDEO_PRESENTATION` overrides remain explicit overrides.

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

SDL renderer enumeration is benchmarked with a moving BGRA pattern at the
requested resolution and frame rate. The report includes scheduled render FPS,
frame interval jitter, texture upload time, SDL present blocking time,
generated-to-present-call latency, process CPU, active vsync flags and
initialization/rejection errors. A successful hidden-window benchmark is not
proof that the compositor or physical display presented the image; it is a
renderer candidate test and is cached under the XDG cache directory, keyed by
stream request and runtime inventory. Raw EGL, DMA-BUF and hardware-surface
interoperability are not enumerated as working DELOS renderers. Current native
stream output remains BGRA conversion, with no direct decoder-surface sharing.
VA-API profile/entrypoint and max picture-size queries, zero-copy interop,
AVFrame reference transfer to a native YUV renderer, and user-selectable
renderer settings remain roadmap work.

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

Run inventory and benchmark with
`./linux-desktop/gradlew run --args='--graphics-diagnostics --size 1920x1080 --fps 60' --console=plain`.
`--graphics-benchmark` is an alias. Set the requested size/FPS to match the
stream. The benchmark creates a hidden SDL window and tests every render driver
available in the active display environment; a headless session reports SDL
initialization as rejected and cannot establish physical renderer support.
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

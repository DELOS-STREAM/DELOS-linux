# Frame generation (Tide)

## Purpose

Tide makes extra pictures between decoded pictures of a game. The UI calls it "DELOS Tide" and marks it beta.
This document specifies the shipped interpolation path with its two motion sources (the Adreno driver's motion
estimation and the own motion on every other GPU), the driver-extrapolation fallback, availability, settings,
persistence and statistics.

## Scope

Tide runs in the DELOS output stage for PC and [PlayStation streams](PS_REMOTE_PLAY.md), in SDR and HDR, with every codec:
PyroWave's Vulkan renderer presents into the same stage while Tide or the upscaler runs. [STREAM_QUALITY.md](STREAM_QUALITY.md) specifies decoding and frame pacing;
[PEARL.md](PEARL.md) specifies the upscaler. The earlier
[frame-generation research](VIDEO_FRAME_GENERATION_RESEARCH.md) is dated evidence, not the shipped specification.

## Behavior

1. With `GL_QCOM_motion_estimation` (`glTexEstimateMotionQCOM`), generation interpolates between the two newest distinct
   game pictures (#171; the owner chose it over extrapolation on 2026-12-10 and asked for no mode setting). A new
   picture's refresh shows the first frame between it and the picture before (`Tide.generateAnchor`); the
   following steps show the next times, and the picture itself comes as the last step. Each picture is therefore shown
   (1 − 1/steps) of a game frame interval later: 17 ms at 30 fps with 2×, 25 ms with 4×. This is a scheduling
   property, not a measured input-latency claim.
2. The interpolated frame (`INTERP`): the pair's field read where the newer picture's content comes from at τ (two
   fixed-point steps), the newer picture moved back by (1 − τ) of it, the older one forward by τ, blended τ : 1 − τ;
   where the still mask says the content stands still, the two pictures unmoved, blended the same way. Motion estimation
   uses half-size luma textures aligned to the driver block size. Tide bench, the device's own output on 59 Returnal
   30 → 60 cases: gain over holding 0.518 (extrapolation about 0.37), PSNR 31.8 dB; 1.2 ms per frame on the Odin.
   A driver with only `GL_QCOM_frame_extrapolation` (`glExtrapolateTex2DQCOM`) extrapolates past the newest picture
   instead, with the damping below. A GPU with neither extension interpolates with the own motion
   ([Own motion](#own-motion-non-adreno-gpus-2026-12-12)) instead of the driver's estimate.
3. The warp filters block vectors with a 3 × 3 vector median. Where supported, a second estimate pre-shifts the older luma
   using the preceding field's mean motion, clamped by `CAP_X`/`CAP_Y` (30/25 luma pixels). Each block keeps the candidate
   with the smaller image difference before the median pass. Unsupported optional passes are disabled independently;
   they do not change the way frames are made.
4. The cadence follows distinct game pictures, not every decoded frame. `TideDecisions.CELLS_X`/`CELLS_Y` define a
   64 × 36 difference grid. A picture repeats when changed cells do not exceed `MAX_CHANGED_CELLS` (`CELLS_X * CELLS_Y / 200`,
   about 0.5%). Immediately after a moving picture, a change below `REFINE_PERCENT` (35%) of that picture's changed-cell count is
   treated as a refinement. An exact repeat does not enter the input pair. Changed details replace the newest picture
   without advancing its cadence and are shown when no generated step takes that refresh. The test (`Tide.classify`) reads the
   decoded frame before the upscaler, so DELOS Pearl does not run for an exact repeat while the cached picture's sizes, mode,
   Sharpness and HDR state are unchanged.
5. The selected multiplier is an upper bound on pictures shown per game picture: 2× adds at most one generated picture,
   3× adds at most two and 4× adds at most three. `onRealFrame` smooths the game interval and bounds the plan by the
   available display refreshes. An interval more than a quarter off the smoothed one (a 30 fps game's missed frame, 50 ms
   instead of 33, or arrival jitter at 60 fps) is left out of the plan; two such intervals in a row that agree with each
   other are the game's new rate and the plan follows them at once (`TideDecisions.smoothInterval`). Every
   generated step uses the same real-picture pair; generated pictures never feed back into prediction. The first
   picture, a size/format change or a timestamp gap beyond `MAX_GAP_INTERVALS` resets the pair. With driver
   extrapolation, a clear slowdown reduces the extrapolation distance instead of predicting the full previous motion.
6. `DelosOutput` schedules generated pictures on its GL thread with `Choreographer`. Late steps or steps facing a busy
   GPU are skipped; the display retains its last image. SDR uses presentation timestamps. HDR uses the shared native
   presentation path with desired present times: with phase lock the frame's target refresh; without it (every
   PlayStation stream, a PC stream with another frame pacing), when Tide interpolates, a planned refresh on the game's grid
   (`DelosOutput.planHdrPicture`, 2026-12-14). That refresh is the first one a picture presented now reaches (the next
   callback vsync plus a generated frame's measured latency), held to the picture's slot (the previous picture's planned
   refresh plus its plan's refreshes) when it is early by up to one and a half refreshes or late by up to half a refresh; a
   later picture moves the grid to the refresh it reaches (`TideDecisions.pictureRefreshNs`). The anchor, the steps and the
   picture itself then go out with their own display times, as with phase lock. Presented as soon as possible instead, each
   anchor showed one or two refreshes after the callback the steps were counted from, depending on where in the refresh the
   network delivered the picture: a PS5 game at 30 fps with 2× on the Odin's 120 Hz showed only 47–72 % of its gaps at the
   even 2 refreshes, the rest at 1 and 3. Until a generated frame's latency is measured (the first pairs) or without
   interpolation, HDR presents as soon as possible and uses present-fence timing to place pictures on the game cadence: a
   picture whose first frame misses its slot on a plan that shows a frame on every refresh (60 fps at 2× on 120 Hz: the
   frame is made after the picture arrives, which with network jitter often crosses a refresh) is held one refresh more,
   moving the grid a refresh later so the following pictures arrive in time (`TideDecisions.heldSlotNs`); the
   `Frame generation` log counts the pictures held for the grid and the late ones that moved it.
   DELOS for Linux plans the same grid in every frame pacing mode, SDR and HDR (`LinuxDelosOutput.planPicture`,
   2026-12-14): its draws present as soon as possible, and with an estimate of the draw's refresh (the HDR presenter's,
   or the DELOS window's without vsync) an interpolated picture's anchor is shown on `TideDecisions.pictureRefreshNs`'s
   refresh. An early picture only prepares its pair and its anchor waits for the slot as the pair's step 0 (`held=` in the
   log), on top of the waiting anchor's own wait. `heldSlotNs` has no Linux use: Linux shows every interpolated picture through
   its anchor, and a picture that is not interpolated (one refresh per game frame) has nothing to keep on the grid.
   **The waiting anchor** (`TideAnchorPacer`, ported 1:1 from DELOS for Apple, 2026-12-13): the anchor needs all of a new
   picture's GPU work (Pearl, Tide's luma, the pair's motion, the frame) before the pair's next step, one refresh after the
   picture's display. A GPU that slows its clock down (the iPad Pro M5 at its floor: Pearl 3.5 → 13.5 ms) otherwise shows
   every anchor a refresh late while the picture's own step is on time, 1-3-1-3 refreshes. The pacer measures each picture's
   work (its draw to the end of its anchor's GPU fence, less the GPU's wait for a waiting anchor's refresh), and from the
   90th percentile of the last 16 asks the fewest refreshes (0 to 2) that leave 1 ms after it; a shorter wait needs 2 ms more.
   When the anchor waits, the draw only prepares the pair (nothing is shown), the anchor becomes the pair's step 0 and every
   step moves as far (`Tide.delayAnchor`), capped so the picture's own step lands at the latest on the next picture's refresh
   (`TideDecisions.maximumAnchorDelay`). A plan that shows a step at every refresh (60 fps at 2× or 30 fps at 4× on 120 Hz)
   never waits: the next picture's refresh would have to draw the last step too, so a picture a refresh early cut that step
   and one a refresh late left a refresh with nothing new. On the iPad at 60 fps that state also ran every GPU pass at about
   half speed and never ended (shown 57-82 of 120 against 98-115 without it, 2026-12-13). A new picture arriving while a
   waiting pair still has steps first sends them out for their own times, the pair's own picture always, so no picture is
   skipped. A GPU that keeps up never waits and nothing changes; an HDR picture without a planned display time keeps its
   timing. `prep=` in the `Frame generation:` log counts pictures prepared without their anchor.
7. `MediaCodecDecoderRenderer` requests a surface frame rate of the stream's target rate times the selected multiplier.
   This is a request, not a guarantee of a display mode or a measured output rate. The generation plan uses the display
   period and observed game-picture interval, so a repeated 30 fps game in a 60 fps stream does not become a 60 fps source.
8. Tide needs the `DelosOutput` stage. With the upscaler off, enabling Tide adds a sharpen-only pass-through stage
   at sharpness 0 and turning it off removes that stage again, both as a live stage switch without a decoder reset or
   IDR (`OutputStageSwitch`, see [STREAM_QUALITY.md](STREAM_QUALITY.md)): the picture stays on screen throughout. With
   a stage running, a new multiplier applies to it directly.
9. `MediaCodecDecoderRenderer.isFrameGenAvailable` checks that `DelosOutput.isSupported` succeeds, for MediaCodec and PyroWave alike.
   Settings and the stream menu therefore offer Tide on every GPU (not on TVs, `SettingsCapabilities`). `Tide.create`
   checks the current GL context: through native initialization at least one of the two QCOM extension strings and its
   loaded entry point selects the driver's way; without either, the own motion is used where the context has GLES 3.1
   and half-float render targets (GLES 3.2, `GL_EXT_color_buffer_half_float` or `GL_EXT_color_buffer_float`). Only a
   context without those keeps generation off. Without GLES 3.2 or `EXT`/`OES_copy_image` the pair's pictures are
   copied with a framebuffer blit instead of `glCopyImageSubData`. A runtime generation error (also a shader the driver rejects) closes the
   generator and disables generation for that stage; decoded pictures continue.
10. The statistics show the game's distinct-picture rate and the combined game-plus-generated rate, formatted as
    `game / shown FPS` by `StreamStats`. `DelosOutput.takeFrameGenRates` derives both from counter deltas; the first
    reading and an inactive generator return no rates. This is not a count of independently measured display scans.
    The periodic `Frame generation:` log also reports generated pictures, late/GPU-busy steps, repeated decoded frames,
    held pictures and vector diagnostics. A generation-only GPU-time row is not provided by this path.

### Source read and the still mask (#171, 2026-12-10)

1. The warp reads each output pixel's vector where its content comes from (`x + v(x)·t = p`, two fixed-point steps from
   `p − v(p)·t`), so the leading edge of a moving object advances with it.
2. Once per pair a still mask is drawn at the luma size (`STILL`, `STILL_SOFT`): where holding still explains the pair
   better than the field's vector (3 × 3 summed luma differences, by 2/255 per sample), the generated frame shows the
   newest picture unmoved. The driver's vectors never offer "no motion", so a character the camera follows, HUD elements
   and still objects next to moving scenery were dragged by their neighbours' motion.
3. Measured with the Tide bench on 178 cases from the Odin captures (Returnal at 60 fps, GTA 6 at 30 fps in a 60 fps
   stream, both HDR), the device's own output before and after: PSNR +0.3 to +0.5 dB, gain over holding equal or higher,
   still pixels changed by more than 4/255 down from 10.2–12.2 % to 8.7–11.1 %. Cost on the Odin (headless,
   `TideTimingInstrumentation`): the warp +0.2 ms per generated frame, the mask +0.7 ms per pair.
4. After the median each block keeps the best of its own and its eight neighbours' vectors on the pair (`BEST`, the
   [CHOOSE] test), and the still mask is a soft step (0 to 2/255 per sample). Device output on the same 178 cases: PSNR a
   further +0.07 to +0.26 dB, still pixels damaged −0.3 to −0.4 points, LPIPS better; +0.5 ms per pair.
5. What is left is mostly extrapolation's own limit: with the true next motion the gain over holding would be 0.62–0.71
   (today 0.38–0.50), and a perfect choice among the driver's nine nearby vectors would add only about +0.06 at edges.

### Dense field and fast camera turns (#171, 2026-12-10)

1. Interpolation reads a dense field at the luma size (`DENSE`): per texel, the vector among its block's and the eight
   neighbouring blocks' whose two samples agree best at τ, summed over the 3 × 3 texels around it, so vector edges follow
   the picture's edges inside a block. It is drawn once per pair and time (about +1.5 ms per pair on the Odin with 2×).
   Where the two samples clearly disagree (16 to 48 of 255 in luma: a double image, one sample hidden in its picture), the
   frame takes the sample nearer its own picture unmoved instead of the blend; at the rim of a character the camera orbits
   this fades the halo a little (bench: rim error −3 to −5 %), it does not remove it.
2. On a fast pair (`TideCamera`: the previous pair's field has a mean vector length of 20 luma px or more, or 15 % of its
   vectors at the driver's search edge), an own search of 32 × 32 luma px blocks over ±72 × ±56 luma px (1/8 size full
   search, refined at 1/4, 1/2 and the luma size, 64 samples per block from 1/4 on) gives the camera's motion: a robust
   homography fitted on the CPU to its 480 vectors (IRLS, falling back to affine, similarity and translation when a fit
   leaves the search's reach). Each block then keeps the camera's motion, the search's local vector or its own vector,
   whichever explains it as well as the best (the ladder), followed by the vector median. Slow pairs are unchanged.
3. Measured from the device's own output on 59 Returnal 30 → 60 cases at the skipped frame's true time (the game does not
   render its frames exactly halfway; at a real 30 fps base the midpoint is right): gain over holding 0.625 before,
   0.634 with the dense field (0.518 → 0.527 at the midpoint), 0.640 with the 3 × 3 cost and the double-image switch. On the bench's 99 fast pairs (Odin fields) the ladder
   lifts interpolation from 0.519 to 0.578 at the true time.
4. Cost on the Odin (headless): about 6–8 ms more on a fast pair, of which about 2.4 ms is the CPU fit in a debug build.

### Own motion (non-Adreno GPUs, 2026-12-12)

1. Owner decision (2026-12-12): Tide also runs on GPUs without the Adreno driver's motion estimation (Mali/MediaTek,
   Xclipse/Exynos, Tensor, PowerVR). `TideMotion` estimates the motion with DELOS for Apple's algorithm and constants
   (`MetalTide.swift` `TideMotion`, `TideShaders.metal` `tideLumaPyramid` and `tideFlow`) as GLES fragment passes
   (`TideShaders.MOTION_BLUR`, `MOTION_LEVEL`, `MOTION_FLOW`): per picture a luma pyramid (the LUMA pass's luma with a
   3 × 3 binomial filter, then three 2 × 2 means), per estimate a pyramidal Lucas-Kanade flow on an 8-pixel grid from the
   coarsest level (a ±3 texel block match there, ±24 luma px) to the luma size: one vector per 8 × 8 luma px block, the
   Odin driver's grid (120 × 67 for 1920 × 1080). Its vectors point where a block's content was in the older picture
   (`TideFlow.SIGN`), so there is no orientation pass and no driver extrapolation; every pass after it (pre-shift with a
   second estimate from the pre-shifted luma's pyramid, choice, vector median, best of nine, fast camera search, still
   mask, dense field, `INTERP`) is the one the Adreno path runs. The log names the way: `interpolation (own motion)`.
2. Adreno keeps the driver's way. Debug builds have a hidden switch to force the own motion there for comparison: the
   intent extra `tide_motion` = `own` (`driver` restores the default) on a start of the Delos UI, e.g.
   `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity -e tide_motion own`; it
   applies to the generators of that process (`TideMotionSwitch`). Release builds ignore it.
3. `TideFlow` (shared with DELOS for Linux, which always uses this way) holds the constants, the sizes and
   `TideFlow.Reference`, the passes' arithmetic on the CPU (8-bit pyramid, half-float vectors) that the GPU checks
   compare with.
4. Checked (2026-12-12), synthetic textured pictures moved by a known amount (2.5/−1.25, 13/6, −20/9 and 0.3/0.7
   luma px, luma 240 × 136 and 960 × 536):
   - The GL passes on the Mac's OpenGL 4.1 against DELOS for Apple's Metal kernels on the same luma: inner cells
     (three off each edge) differ by a median of 0.002–0.008 luma px, 0–3 % of them by more than 0.25 px (where a
     large motion leaves a flat cost valley); against `TideFlow.Reference` likewise. Metal averages its pyramid
     levels before rounding them to 8 bits, GL after: the small rest.
   - Android emulator (API 33, ANGLE on SwiftShader, GLES 3.1, no QCOM extension, no `copy_image`):
     `TideOwnMotionInstrumentation` passes; GL against the CPU reference within 0.25 luma px in all but 0–4 of 264
     inner cells; a 30 fps pan on a 120 Hz plan generates 3 steps per pair, its halfway frame is 0.28 of 255 off
     the true one (holding the picture: 12.9). The emulator's times are a CPU renderer's and say nothing about a GPU.
5. Not verified on a non-Adreno device: a real Mali, Xclipse or Tensor GPU may reject a shader or run slower; such a
   device's report decides what changes.

### Even steps, damping and the generated count (#172, 2026-12-06)

1. A multiplier that cannot spread its frames evenly over the refreshes of one game frame runs as the largest count that
   can, when one above 1 exists (`TideDecisions.steps`): 3x of a 30 fps game on a 120 Hz panel runs as 2x
   (refreshes 0 and 2) instead of 0, 1, 3. Without an even count (40 fps on 120 Hz) the multiplier stays.
2. Damping shortens a pair's steps only when its picture difference fell under half of the previous pair's, from the
   full way at half down to 60 % at no difference (`damping`); before, any pair under 70 % was damped down to 30 %.
3. The overlay's generated rate counts frames handed to the display (`Tide.countPresented`), not frames drawn.
4. The refreshes a game frame spans are its interval over the refresh period, rounded down unless within a quarter of the
   next whole count (`TideDecisions.refreshes`, 2026-12-13). 60 fps on a 90 Hz panel (1.5) is 1, so no frames are generated
   there: rounded up to 2, every pair planned a step the next picture always cut (Steam Deck: 503 late steps in 600 refreshes).
   60 fps on 120 Hz, 30 fps on 90 or 120 Hz and 24 fps on 120 Hz keep their whole counts; 60 fps on 144 Hz (2.4) and
   48 fps on 120 Hz (2.5) are 2.

### Cost with supersampling and repeated frames (2026-12-12)

1. With supersampling, Tide works on the picture at the display's size: Pearl's supersampled picture is resampled to the display
   once per picture (`DelosOutput.downscaleForGeneration`, the presentation pass), and the presentation then shows it and every
   generated frame unscaled. Before, the pair, the motion estimation's luma (half the picture's size) and every generated frame
   were at the supersampled size (1440p on a 1080p display: 1.8 times the pixels).
   A stream larger than the display is treated the same (2026-12-13): DELOS for Linux resamples the decoded picture, or Sharpen
   only's, to the window once per picture when Tide runs (`LinuxDelosOutput`; a 1080p stream on the Steam Deck's 1280 × 800 ran
   Tide on a 960 × 536 luma), and DELOS for Apple measures the motion at half the size the picture is shown at
   (`MetalTide.shown`). On Android, Pearl already draws at the display's size; with Sharpen only or Tide alone the surface has
   the stream's size and the compositor scales it, so Tide stays at the stream's size there.
2. A 30 fps game in a 60 fps stream decodes every picture twice. The repeat arrives on the refresh where the picture itself is
   shown as interpolation's last step; Pearl ran again for it before, and the GPU it held could make that step miss its refresh.
   The repeat test now runs before Pearl (item 4 above), on two small sample pictures of the grid (`CELLS_X`·4 × `CELLS_Y`·4).
3. Measured on the Odin before the change (`TideTimingInstrumentation` chain, headless, synthetic 1080p stream, 30 fps game in a
   60 fps stream, 2× at 120 Hz, 1080p → 1440p → 1080p, median ms with the GPU drained around each event): a new picture's refresh
   18.0 (SDR, slow pan), 26.4 (SDR, fast turn), 21.0 (HDR, slow pan), 28.8 (HDR, fast turn); the repeat's refresh, the repeat
   and the picture's step together, 7.2 (SDR) and 8.8 (HDR). The refresh lasts 8.33 ms.
4. DELOS for Linux has the same order (`LinuxTide.classify` before `LinuxPearl` in `LinuxDelosOutput`; the display-size copy is
   one bilinear pass, the same resample as the window's presentation; the picture's precision and HDR state are compared as
   Android's `renderedHdr`). Since 2026-12-12 it runs in HDR streams too (DELOS-linux#30): the HDR stream window's RGBA16F copy
   of the frame in PQ code values goes through the same stage, the pair keeps that format, and the window draws the result with the
   frame's colour and HDR metadata (`linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md`, DELOS Tide). Measured on the Steam
   Deck OLED (`LinuxTideGpuTimeTest` chain, `DELOS_TIDE_BENCH=1`, same synthetic stream, display = stream size with supersampling
   4/3, median wall ms with the GPU drained): a new picture 7.9 (1280×800) and 14.2 (1920×1080) in SDR, 8.7 and 15.6 in HDR; its
   repeat 0.5–0.7; slow pan and fast turn within 0.5 of each other.

### Frame budget note (2026-12-12)

No toast, popup or message appears during a stream when the DELOS output cannot keep up (the earlier "Upscaler is too heavy"
toast fired on an iPad that kept every frame). Instead each stream measures it and Settings says it afterwards, the same rule on
Android, DELOS for Linux and DELOS for Apple (`FrameBudget.java`):

1. Each statistics window of the output (about a second) gives the frames due, the stream's frames plus Tide's generated
   refreshes (shown, late and GPU-busy steps), and the frames missed: a stream frame dropped because the GPU was still busy
   (`FrameQueueStats.busySkipped`) and a generated refresh that came late or found the GPU busy (the "late" and "GPU busy"
   counts of the "Frame generation:" log line). Windows with fewer than 20 frames (a paused stream) do not count.
2. The windows are kept per combination: the output refresh rate the stream asks for (frame rate × Tide multiplier), the
   upscaler's mode or off, the supersampling level where the mode scales (else 0) and the Tide multiplier, for example
   `120hz-pearl-ss2-tide2`. A live change in the stream menu starts another combination.
3. At the end of the stream a combination measured for at least 30 s gets a verdict: more than 5 % of its frames missed is a
   miss, else it kept its budget. A miss is stored for the device (`FrameBudgetStore`, file `delos_frame_budget`, shared by all
   profiles and hosts) with whether supersampling ran; a kept budget removes it; a shorter run leaves the previous result.
4. While the settings shown (PC, per-app or PlayStation) form a combination with a stored miss, the help of the DELOS Pearl,
   supersampling and DELOS Tide rows ends with a note (`help_note_frame_budget_supersampling` when supersampling ran, else
   `help_note_frame_budget`): this device dropped frames with these settings last time, and what to lower.
5. The GPU time per frame is not part of the rule: it read above the refresh interval on a device that showed every frame.
   A GPU that really cannot keep up drops frames, and those are counted.

### GPU fit (2026-12-13; device benchmark and three levels 2026-12-14)

Settings measures whether DELOS Pearl and DELOS Tide fit this device's GPU: green fits, yellow is on the edge (it can run,
frames may drop), red does not fit and is greyed out (owner, 2026-12-13 and 2026-12-14). No device lists: the measured passes
decide on every device.

1. The device benchmark (`DeviceBenchmarkScreen`, prototype variant A): after the tutorial on the first launch (its end page
   then says "One last step" and offers Start the benchmark), as the first screen of a start when this benchmark revision
   has not run or been skipped yet (`GpuFit.REVISION`; we raise it when DELOS Pearl's or DELOS Tide's work changes enough to
   move the verdicts; an app update alone keeps the results), and from Settings → Display ("Run the device benchmark
   again"). Not on a TV. Its ring moves on once per measured size on `Motion.STEP_*` (each move runs to its end and rests),
   and fills completely before the result shows. The result is read for the profile's frame rate; L1 / R1 (or a tap) switch it to the
   other common rates the screen can show, without measuring again, and a red cell names the highest rate where it would fit. It measures the current profile's and both consoles' stream sizes, the
   resolution classes of the profile's aspect ratio from HD up to the display's lines (at least Full HD, at most 4K) in SDR,
   and Full HD in HDR when the display shows HDR (`DeviceBenchmark.plan`), about 15 to 30 s; B skips and stops it. The result
   shows per size DELOS Pearl, DELOS Tide alone and both together at the profile's frame rate, with the HDR line and whether
   the chip held its speed under sustained load.
2. The measurement (`GpuBenchmark`, a headless GL ES 3.1 context) loads the chip as a stream does: Pearl flat out for 1 s
   first so its clocks are up, then each pass back to back for 1 s (0.5 s for the presentation) with two queued and never
   drained in between, its cost the wall time per pass: Pearl's picture from the stream to its internal size with every
   step on, Tide's first frame of a pair (the new picture, motion estimation and its frame) and a further step at the
   display's size, and one presentation pass. A device benchmark keeps two speeds apart (owner, 2026-12-16: the fanless
   iPad Pro M5 halves its GPU speed after about 20 s flat out, and one factor over every cost turned the whole result red):
   - Full speed: before each size a 150 ms Pearl probe at the first size; while it is more than 10 % slower than the first
     probe, the chip rests in 1 s steps (20 s at most), so every size is measured at full speed. A rest of 5 s or more
     restarts the count of the hold below.
   - Sustained speed: after the sizes the chip holds Pearl at full load until its speed settles (until 25 s of load since
     the last rest, sooner once it is slower and two 1 s holds agree within 3 %), then the first size is measured again.
     Each pass's slow-down (`GpuFit.Slowdown`, 1 below 5 %) is kept beside the full-speed costs and applies to every size,
     also those Settings measures on their own later.
3. Sizes not in the device benchmark are measured on their own: four seconds after the app starts the current profile's
   and both consoles' sizes (`prewarmGpuFit`), and in Settings (PC, per-app or PlayStation) any other size once its values
   rest for 600 ms; while a size is being measured its rows show a pulsing yellow dot and the help a "Running the background
   benchmark…" pill.
   No benchmark runs while a stream runs, PC or PlayStation (`GpuBenchmarkGate`, owner 2026-12-14: its full load beside a
   stream made the picture stutter): it waits until the stream ended, and a stream that starts stops a running one before
   its next step; it is then measured again after the stream.
4. The costs are stored per set of sizes (stream, Pearl's internal size, display, SDR/HDR) with the display's landscape size
   and highest refresh rate (`GpuFitStore`, file `delos_gpu_fit`) until the benchmark revision changes; a device benchmark
   replaces earlier costs.
5. The rule (`GpuFit`): the work's share of a game frame (`1000 / fps` ms). Up to 80 % it fits (green), up to 100 % it is on
   the edge (yellow), above it does not fit (red). With a slow-down both speeds count: green when the work fits at the
   sustained speed, red only when it does not fit even at full speed, yellow between; the result's ms are at full speed. Pearl: the base (the presentation pass, or a larger per-frame cost that
   streams measured, as DELOS for Linux's HDR window without the DELOS output's own turns) plus one Pearl picture. Tide:
   the base on every refresh a game frame spans, Pearl's picture when Pearl runs, the first frame of the pair and every
   further step. Tide has no room when a game frame spans fewer than two refreshes (60 fps on 90 Hz).
6. Red Pearl greys out the upscaler switch and the Neural model row (the Mode row stays open for Sharpen only); red Tide or
   Tide without room greys out its row. Yellow stays open. A Pearl or Tide that is on and then turns red (a higher
   resolution, frame rate or supersampling) is turned off by Settings and the stream menu
   (`StreamSettingsStore.turnOffWhatDoesNotFit`, owner 2026-12-14); while Sharpen only is on, the Mode row cannot go back
   to a red Pearl (turn the upscaler off first). "Ignore benchmark limits" (`checkbox_ignore_gpu_fit`, off; Display →
   Image enhancement; hidden on a TV and where DELOS Pearl cannot run) unlocks red options: they keep their red dot but can
   be turned on, and a stream starts with them; Tide without room still does not run. Once measured, the rows always show
   the result: a green, yellow or red status dot before the value of DELOS Pearl, its supersampling (Pearl's verdict at the
   chosen level) and DELOS Tide, and at the top of the help a "Based on the device benchmark" pill with the same dot, then
   the result (`SettingsHelp.gpuFit`: `help_note_gpu_pearl_fits` / `_edge` / `help_note_gpu_pearl`,
   `help_note_gpu_tide_fits` / `_edge` / `help_note_gpu_tide`, `help_note_tide_no_room`), then the row's own help. The
   same in Settings, the PlayStation settings and a game's settings, for every codec including PyroWave.
7. The stream menu follows the same verdict (`StreamMenuHost.gpuVerdict`): its DELOS Pearl and DELOS Tide switches do
   not turn on what Settings greys out (on, they can go off), and their help adds the result.
8. A stream starts with what Settings shows: red Pearl or Tide does not run unless the limits are ignored
   (`GpuFitStore.applyTo` in `DelosStreamActivity.onCreate`). Until a measurement exists nothing is greyed out except Tide
   without room.

## Settings

`res/xml/preferences.xml`, `res/values/arrays.xml` and `PreferenceConfiguration.parseFrameGenMultiplier` define the
stored choices. Invalid or missing values read as off. There is no mode setting: interpolation is used wherever the
driver offers motion estimation.

| Key or control | Values | Default | Storage and effect |
|---|---|---|---|
| `list_frame_generation` | String `"1"` = off, `"2"` = 2×, `"3"` = 3×, `"4"` = 4× | `"1"` (off) | PC profile setting; `GameSettingsStore.KEYS` also allows a per-app override |
| Stream menu Frame generation | On/off and a 2×/3×/4× choice | On/off follows the stream; remembered choice starts at its enabled multiplier or 2× when off | Applies live through `StreamSurfaceController.setFrameGenMultiplier` |
| PlayStation `list_frame_generation` | Same string values | `"1"` (off) | Shared stream key in `PsPrefs.FILE` (`ps_settings`), separate from PC settings |

Persistence depends on the entry point:

| Entry point | Persistence |
|---|---|
| PC Settings | Saved in the active profile |
| PC per-app Settings | Saved as `list_frame_generation` in that app's `GameSettingsStore` overrides |
| PC stream menu | This stream only; `StreamMenu.GameHost.setFrameGenMultiplier` does not schedule a PC save |
| PlayStation Settings | Saved to `PsPrefs` for console streams, not per game |
| PlayStation stream menu | `frameGenSaveValues` writes only `list_frame_generation`; `MenuAutoSave` sends it to `StreamMenu.savePlayStation` after `DELAY_MS` (500 ms) or flushes it when the menu closes or the stream ends |

The same PlayStation menu save path preserves upscaler, sharpness and supersampling choices. Opening the menu without
changing a value does not write settings. These changes do not modify a PC profile.

## Code map

Paths are relative to `app/src/main/` unless otherwise stated.

| Path | Role |
|---|---|
| `java/com/limelight/binding/video/Tide.java` | Pair history, cadence plan, interpolation (driver extrapolation without motion estimation), vector processing and counters |
| `java/com/limelight/binding/video/TideDecisions.java` | The CPU decisions without a GL context: difference-grid reading, repeat and refinement, interval smoothing, steps and refresh offsets, damping (`MAX_GAP_INTERVALS` and the cell constants) |
| `java/com/limelight/binding/video/TideShaders.java` | The GLSL of `Tide` and `TideCamera`, apart from their GL calls; DELOS for Linux compiles it unchanged (`shell-desktop/shared-sources.txt`) |
| `java/com/limelight/binding/video/TideMotion.java` | The own motion's GL passes (luma pyramids, flow) on GPUs without the driver's motion estimation |
| `java/com/limelight/binding/video/TideFlow.java` | The own motion's constants, sizes and CPU reference (shared with DELOS for Linux) |
| `java/com/limelight/binding/video/TideMotionSwitch.kt` | Debug builds' hidden `tide_motion` switch forcing the own motion |
| `java/com/limelight/binding/video/FrameBudget.java` | The frame budget rule: combination key, per-stream tally and verdicts (shared with DELOS for Linux) |
| `java/com/limelight/shell/settings/FrameBudgetStore.kt` | The device's stored misses and the Settings note of the Pearl, supersampling and Tide rows |
| `java/com/limelight/binding/video/GpuFit.java`, `GpuBenchmark.java` | The GPU fit rule (shared with DELOS for Linux) and Android's benchmark of the real passes |
| `java/com/limelight/shell/settings/GpuFitStore.kt` | The device's measured costs per set of sizes, the Settings verdict and the stream-start rule |
| `java/com/limelight/binding/video/TideCamera.java`, `TideCameraFit.java` | The fast-camera search's GL passes; its constants and robust CPU fit (shared with DELOS for Linux like `TideDecisions`) |
| `jni/delos-output/tide_frame_generation.cpp` | Current-context QCOM capability probe, entry-point loading and JNI calls |
| `java/com/limelight/binding/video/DelosOutput.java` | GL-thread ownership, generated-step callbacks, SDR/HDR presentation, error handling and rate sampling |
| `java/com/limelight/binding/video/MediaCodecDecoderRenderer.java` | Stage creation, live multiplier, frame-rate request, availability and statistics forwarding |
| `java/com/limelight/binding/video/StreamSurfaceController.java` | Stream/menu-facing renderer access |
| `java/com/limelight/preferences/PreferenceConfiguration.java` | Default multiplier, stored-value parsing and preference read |
| `res/xml/preferences.xml`, `res/values/arrays.xml` | Preference key, default and values |
| `java/com/limelight/shell/settings/GameSettingsStore.kt` | Per-app key allowlist and overrides |
| `java/com/limelight/shell/settings/UpscalerSave.kt` | `frameGenSaveValues` stored-value encoding |
| `java/com/limelight/shell/settings/MenuAutoSave.kt` | Changed-setting debounce and flush |
| `java/com/limelight/shell/StreamMenu.kt`, `java/com/limelight/shell/StreamMenuRoot.kt` | Live controls, remembered multiplier choice and source-specific persistence |
| `java/com/limelight/shell/StreamStats.kt` | Game/shown FPS fields and formatting |
| `java/com/limelight/ps/PsPrefs.kt`, `java/com/limelight/shell/ps/ConsoleSettingsRows.kt` | Console settings file and picture-setting row |

## Verification

Existing tests that explicitly touch frame generation are listed below. They cover integration and UI policy, not
QCOM GPU output. Paths are relative to `app/src/test/java/com/limelight/`.

| Test | Coverage |
|---|---|
| `binding/video/FrameBudgetTest.java` | The frame budget rule: 5 % over 30 s, short runs, quiet windows, live changes, the combination key |
| `shell/settings/FrameBudgetNoteTest.kt` | The Settings note from fake measured streams: which rows, which combination, cleared by a later stream that kept the budget |
| `binding/video/StreamSurfaceControllerTest.java` — `frameGenerationNeedsADecoder` | Unavailable/default-off before a decoder exists; forwards availability, multiplier and live changes to a decoder |
| `shell/StreamMenuLayoutTest.kt` | Frame-generation page focus return, PlayStation dock caret placement and help-text layout |
| `shell/settings/SettingsHelpChoiceTest.kt` | Every frame-generation value has its own help text, shown without the shared description |
| `binding/video/TideDecisionsTest.java` | Repeat and refinement detection, interval smoothing and gap reset, steps per multiplier, refresh offsets, damping |
| `binding/video/TideFlowTest.java` | The own motion's CPU reference: sub-pixel and coarse-search motion recovered, still and flat pictures, luma sizes |

Headless GPU checks (debug build, `app/src/debug/`): `TideOwnMotionInstrumentation` runs the own motion's GL passes
against `TideFlow.Reference` and a synthetic 30 fps stream through `Tide` with the own motion (halfway frame against the
true one and against holding); `TideTimingInstrumentation` (`-e motion own` forces the own motion) times the passes:
`adb shell am instrument -w io.github.meitoncz.delos.debug/com.limelight.binding.video.TideOwnMotionInstrumentation`.

Device verification compares off, 2×, 3× and 4× on a supported driver with a distinct-picture source rate below the
panel refresh. The check records the source/game, device, Android and driver versions, SDR/HDR mode, statistics and
visible artifacts during pans, stops, HUD motion and cuts. Reopening the stream checks the source-specific persistence
in Settings above. These instructions do not record a completed device run.

### Not verified

- Devices/drivers beyond the recorded Odin observations; support on a different Snapdragon is not established by its name.
- The own motion on a real non-Adreno GPU (Mali, Xclipse, Tensor, PowerVR): shader acceptance, GPU time and picture
  quality there; a live stream with the own motion.
- A complete 2×/3×/4×, PC/PS, SDR/HDR visual and cadence matrix. The research records an HDR PS5 observation, not that matrix.
- Input-to-photon latency versus off, generation-only GPU-time percentiles, power use and sustained thermal behavior.
- Automated GPU correctness, repeat/refinement classification and generated-step scheduling coverage.
- The full per-app/profile/PlayStation persistence matrix on real hardware.

## Related

- [PlayStation Remote Play](PS_REMOTE_PLAY.md)
- [Stream quality](STREAM_QUALITY.md)
- [SGSR2-DV video upscaling](SGSR2_VIDEO.md)
- [Per-app settings](PER_APP_SETTINGS.md)
- [Frame-generation research](VIDEO_FRAME_GENERATION_RESEARCH.md)
- [1.4.0 changelog](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md#140---2026-11-28)

## Evidence (2026-11-22)

[VIDEO_FRAME_GENERATION_RESEARCH.md](VIDEO_FRAME_GENERATION_RESEARCH.md) records an owner observation on the
AYN Odin 2 Portal Max (Android 13, Adreno 740): PS5 GTA at 30 fps in a 60 fps HDR stream on a 120 Hz display.
The picture is judged smoother than generation off and reads as 60 most of the time with motion blur off.
Fast camera turns show warping. This is a subjective observation, not a latency or frame-rate measurement.

## Evidence (2026-11-23)

The same research records a 30 fps PS5 game on the Odin with vector-median filtering: `steps driver 0 warp 297`,
mean vector length 16.1 picture pixels, maximum 83.8 picture pixels, median changed 8.4% over 40 measured pairs.
The owner judges the picture better with the median. These are recorded log/visual observations, not a general
performance guarantee or acceptance of every predictor change described in the research.

## Evidence (2026-11-28)

The [1.4.0 changelog](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md#140---2026-11-28) records Tide as beta with 2×/3×/4× choices for PC and
PlayStation streams, SDR/HDR support and game/shown frame-rate statistics. It explicitly warns of warping on fast
camera turns. It does not record a new device measurement.

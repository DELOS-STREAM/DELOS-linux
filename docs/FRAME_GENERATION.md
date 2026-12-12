# Frame generation (Tide)

## Purpose

Tide makes extra pictures between decoded pictures of a game. The UI calls it "DELOS Tide" and marks it beta.
This document specifies the shipped interpolation path, the driver-extrapolation fallback, availability, settings,
persistence and statistics.

## Scope

Tide runs in the MediaCodec output stage for PC and [PlayStation streams](PS_REMOTE_PLAY.md), in SDR and HDR.
It does not run on PyroWave's Vulkan path. [STREAM_QUALITY.md](STREAM_QUALITY.md) specifies decoding and frame pacing;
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
   instead, with the damping below.
3. The warp filters block vectors with a 3 × 3 vector median. Where supported, a second estimate pre-shifts the older luma
   using the preceding field's mean motion, clamped by `CAP_X`/`CAP_Y` (30/25 luma pixels). Each block keeps the candidate
   with the smaller image difference before the median pass. Unsupported optional passes are disabled independently;
   they do not change the way frames are made.
4. The cadence follows distinct game pictures, not every decoded frame. `TideDecisions.CELLS_X`/`CELLS_Y` define a
   64 × 36 difference grid. A picture repeats when changed cells do not exceed `MAX_CHANGED_CELLS` (`CELLS_X * CELLS_Y / 200`,
   about 0.5%). Immediately after a moving picture, a change below `REFINE_PERCENT` (35%) of that picture's changed-cell count is
   treated as a refinement. An exact repeat does not enter the input pair. Changed details replace the newest picture
   without advancing its cadence and are shown when no generated step takes that refresh.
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
   presentation path and, when needed, present-fence timing to place pictures on the game cadence.
   With interpolation, a picture whose first frame misses its slot on the game's grid (the frame is made after the picture
   arrives, which with network jitter at 60 fps on 120 Hz often crosses a refresh) is held one refresh more, moving the grid
   a refresh later so the following pictures arrive in time; the `Frame generation` log counts these holds.
7. `MediaCodecDecoderRenderer` requests a surface frame rate of the stream's target rate times the selected multiplier.
   This is a request, not a guarantee of a display mode or a measured output rate. The generation plan uses the display
   period and observed game-picture interval, so a repeated 30 fps game in a 60 fps stream does not become a 60 fps source.
8. Tide needs the `DelosOutput` stage. With the upscaler off, enabling Tide adds a sharpen-only pass-through stage
   at sharpness 0 and turning it off removes that stage again, both as a live stage switch without a decoder reset or
   IDR (`OutputStageSwitch`, see [STREAM_QUALITY.md](STREAM_QUALITY.md)): the picture stays on screen throughout. With
   a stage running, a new multiplier applies to it directly.
9. `MediaCodecDecoderRenderer.isFrameGenAvailable` checks that PyroWave is inactive and `DelosOutput.isSupported` succeeds.
   This UI-level availability check does not prove driver-extension support. `Tide.create` checks the current
   GL context through native initialization: at least one of the two QCOM extension strings and its loaded entry point
   is required. Neither extension means generation stays off. A runtime generation error closes the generator and
   disables generation for that stage; decoded pictures continue.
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

### Even steps, damping and the generated count (#172, 2026-12-06)

1. A multiplier that cannot spread its frames evenly over the refreshes of one game frame runs as the largest count that
   can, when one above 1 exists (`TideDecisions.steps`): 3x of a 30 fps game on a 120 Hz panel runs as 2x
   (refreshes 0 and 2) instead of 0, 1, 3. Without an even count (40 fps on 120 Hz) the multiplier stays.
2. Damping shortens a pair's steps only when its picture difference fell under half of the previous pair's, from the
   full way at half down to 60 % at no difference (`damping`); before, any pair under 70 % was damped down to 30 %.
3. The overlay's generated rate counts frames handed to the display (`Tide.countPresented`), not frames drawn.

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
| `java/com/limelight/binding/video/TideCamera.java`, `TideCameraFit.java` | The fast-camera search's GL passes; its constants and robust CPU fit (shared with DELOS for Linux like `TideDecisions`) |
| `jni/pyrowave-renderer/sgsr_frame_generation.cpp` | Current-context QCOM capability probe, entry-point loading and JNI calls; the directory name does not imply PyroWave support |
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
| `java/com/limelight/ps/PsPrefs.kt`, `java/com/limelight/shell/ps/PsSettingsScreen.kt` | Console settings file and picture-setting row |

## Verification

Existing tests that explicitly touch frame generation are listed below. They cover integration and UI policy, not
QCOM GPU output. Paths are relative to `app/src/test/java/com/limelight/`.

| Test | Coverage |
|---|---|
| `binding/video/StreamSurfaceControllerTest.java` — `frameGenerationNeedsADecoder` | Unavailable/default-off before a decoder exists; forwards availability, multiplier and live changes to a decoder |
| `shell/StreamMenuLayoutTest.kt` | Frame-generation page focus return, PlayStation dock caret placement and help-text layout |
| `shell/settings/SettingsHelpChoiceTest.kt` | Every frame-generation value has its own help text, shown without the shared description |
| `binding/video/TideDecisionsTest.java` | Repeat and refinement detection, interval smoothing and gap reset, steps per multiplier, refresh offsets, damping |

Device verification compares off, 2×, 3× and 4× on a supported driver with a distinct-picture source rate below the
panel refresh. The check records the source/game, device, Android and driver versions, SDR/HDR mode, statistics and
visible artifacts during pans, stops, HUD motion and cuts. Reopening the stream checks the source-specific persistence
in Settings above. These instructions do not record a completed device run.

### Not verified

- Devices/drivers beyond the recorded Odin observations; support on a different Snapdragon is not established by its name.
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
- [1.4.0 changelog](../CHANGELOG.md#140---2026-11-28)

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

The [1.4.0 changelog](../CHANGELOG.md#140---2026-11-28) records Tide as beta with 2×/3×/4× choices for PC and
PlayStation streams, SDR/HDR support and game/shown frame-rate statistics. It explicitly warns of warping on fast
camera turns. It does not record a new device measurement.

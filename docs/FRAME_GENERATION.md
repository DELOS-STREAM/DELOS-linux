# Frame generation (Tide)

## Purpose

Tide predicts extra pictures between decoded pictures of a game. The UI calls it "DELOS Tide" and marks it beta.
This document specifies the shipped extrapolation paths, availability, settings, persistence and statistics.

## Scope

Tide runs in the MediaCodec/SGSR video path for PC and [PlayStation streams](PS_REMOTE_PLAY.md), in SDR and HDR.
It does not run on PyroWave's Vulkan path. [STREAM_QUALITY.md](STREAM_QUALITY.md) specifies decoding and frame pacing;
[SGSR2_VIDEO.md](SGSR2_VIDEO.md) specifies temporal upscaling. The earlier
[frame-generation research](VIDEO_FRAME_GENERATION_RESEARCH.md) is dated evidence, not the shipped specification.

## Behavior

1. Generation extrapolates from the two newest distinct game pictures. It does not wait for the next picture to
   interpolate between past and future inputs. This is a scheduling property, not a measured input-latency claim.
2. `FrameGenerator` supports two predictors:
   - Driver extrapolation through `GL_QCOM_frame_extrapolation` (`glExtrapolateTex2DQCOM`).
   - A warp of the newest picture along block vectors from `GL_QCOM_motion_estimation` (`glTexEstimateMotionQCOM`).
     Motion estimation uses half-size luma textures aligned to the driver block size. The warp samples the newest
     picture backward along the estimated motion.
   When both are available, every other sufficiently moving picture evaluates how each predictor would have predicted
   it from the preceding pair. Smoothed errors are relative to holding the previous picture. A predictor takes over only
   when its error beats the current one by the `FrameGenerator.SWITCH_PERCENT` threshold (90%). With only one extension,
   only that predictor is used.
3. The warp filters block vectors with a 3 × 3 vector median. Where supported, a second estimate pre-shifts the older luma
   using the preceding field's mean motion, clamped by `CAP_X`/`CAP_Y` (30/25 luma pixels). Each block keeps the candidate
   with the smaller image difference before the median pass. Unsupported optional passes are disabled independently;
   they do not enable a non-driver predictor.
4. The cadence follows distinct game pictures, not every decoded frame. `FrameGenerationDecisions.CELLS_X`/`CELLS_Y` define a
   64 × 36 difference grid. A picture repeats when changed cells do not exceed `MAX_CHANGED_CELLS` (`CELLS_X * CELLS_Y / 200`,
   about 0.5%). Immediately after a moving picture, a change below `REFINE_PERCENT` (35%) of that picture's changed-cell count is
   treated as a refinement. An exact repeat does not enter the input pair. Changed details replace the newest picture
   without advancing its cadence and are shown when no generated step takes that refresh.
5. The selected multiplier is an upper bound on pictures shown per game picture: 2× adds at most one generated picture,
   3× adds at most two and 4× adds at most three. `onRealFrame` smooths the game interval and bounds the plan by the
   available display refreshes. Every generated step uses the same real-picture pair; generated pictures never feed
   back into prediction. The first picture, a size/format change or a timestamp gap beyond `MAX_GAP_INTERVALS` resets
   the pair. A clear slowdown reduces extrapolation distance instead of predicting the full previous motion.
6. `SgsrRenderer` schedules generated pictures on its GL thread with `Choreographer`. Late steps or steps facing a busy
   GPU are skipped; the display retains its last image. SDR uses presentation timestamps. HDR uses the shared native
   presentation path and, when needed, present-fence timing to place pictures on the game cadence.
7. `MediaCodecDecoderRenderer` requests a surface frame rate of the stream's target rate times the selected multiplier.
   This is a request, not a guarantee of a display mode or a measured output rate. The generation plan uses the display
   period and observed game-picture interval, so a repeated 30 fps game in a 60 fps stream does not become a 60 fps source.
8. Tide needs the `SgsrRenderer` stage. With the upscaler off, enabling Tide adds a sharpen-only pass-through stage
   at sharpness 0 and turning it off removes that stage again, both as a live stage switch without a decoder reset or
   IDR (`OutputStageSwitch`, see [STREAM_QUALITY.md](STREAM_QUALITY.md)): the picture stays on screen throughout. With
   a stage running, a new multiplier applies to it directly.
9. `MediaCodecDecoderRenderer.isFrameGenAvailable` checks that PyroWave is inactive and `SgsrRenderer.isSupported` succeeds.
   This UI-level availability check does not prove driver-extension support. `FrameGenerator.create` checks the current
   GL context through native initialization: at least one of the two QCOM extension strings and its loaded entry point
   is required. Neither extension means generation stays off. A runtime generation error closes the generator and
   disables generation for that stage; decoded pictures continue.
10. The statistics show the game's distinct-picture rate and the combined game-plus-generated rate, formatted as
    `game / shown FPS` by `StreamStats`. `SgsrRenderer.takeFrameGenRates` derives both from counter deltas; the first
    reading and an inactive generator return no rates. This is not a count of independently measured display scans.
    The periodic `Frame generation:` log also reports generated pictures, late/GPU-busy steps, repeated decoded frames,
    held pictures and predictor/vector diagnostics. A generation-only GPU-time row is not provided by this path.

## Settings

`res/xml/preferences.xml`, `res/values/arrays.xml` and `PreferenceConfiguration.parseFrameGenMultiplier` define the
stored choices. Invalid or missing values read as off. No interpolation setting ships.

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
| `java/com/limelight/binding/video/FrameGenerator.java` | Pair history, cadence plan, driver/warp prediction, vector processing and counters |
| `java/com/limelight/binding/video/FrameGenerator.java` (`FrameGenerationDecisions`) | The CPU decisions without a GL context: difference-grid reading, repeat and refinement, interval smoothing, steps and refresh offsets, damping (`MAX_GAP_INTERVALS` and the cell constants) |
| `jni/pyrowave-renderer/sgsr_frame_generation.cpp` | Current-context QCOM capability probe, entry-point loading and JNI calls; the directory name does not imply PyroWave support |
| `java/com/limelight/binding/video/SgsrRenderer.java` | GL-thread ownership, generated-step callbacks, SDR/HDR presentation, error handling and rate sampling |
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
| `binding/video/FrameGenerationDecisionsTest.java` | Repeat and refinement detection, interval smoothing and gap reset, steps per multiplier, refresh offsets, damping |

Device verification compares off, 2×, 3× and 4× on a supported driver with a distinct-picture source rate below the
panel refresh. The check records the source/game, device, Android and driver versions, SDR/HDR mode, statistics and
visible artifacts during pans, stops, HUD motion and cuts. Reopening the stream checks the source-specific persistence
in Settings above. These instructions do not record a completed device run.

### Not verified

- Devices/drivers beyond the recorded Odin observations; support on a different Snapdragon is not established by its name.
- A complete 2×/3×/4×, PC/PS, SDR/HDR visual and cadence matrix. The research records an HDR PS5 observation, not that matrix.
- Input-to-photon latency versus off, generation-only GPU-time percentiles, power use and sustained thermal behavior.
- Automated GPU correctness, predictor selection, repeat/refinement classification and generated-step scheduling coverage.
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

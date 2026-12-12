# DELOS Pearl

## Purpose

DELOS Pearl is the upscaler (`list_sgsr_quality=pearl`, issue #116): DELOS's own edge-adaptive upscaler for stream
video. It removes the decoder's 8 px block grid, lifts the stream's fine texture and mid-sized local contrast while
leaving compression noise in flat areas alone, and enlarges the picture with sharp edges. The owner made it the one
upscaler under this name on 2026-12-06 (the SGSR 1 and SGSR2-DV modes were removed, Sharpen only stays), on 2026-12-11,
after the MetalFX study below, chose this design over the FSRCNNX network Pearl ran from 2026-12-06 (never released),
and the same day asked for a crisper base look with more texture (the clarity study below).

## Behavior

1. The feature is named **DELOS Pearl** everywhere (Settings row, stream menu page, statistics "Pearl"; the stream menu tile says "Upscaler", like Tide's tile),
   with "Upscaler" as the subtitle under the name like DELOS Tide's "Frame Generation"; settings search still finds
   it by "upscaler". Its Mode row offers **Pearl** and Sharpen only, with the Enabled switch, Sharpness and
   supersampling. A stored value of the removed SGSR modes reads as Pearl.
2. MediaCodec streams run it (`binding/video/Pearl.java`). PyroWave streams have no Vulkan version yet and upscale
   with their SGSR 1 (Normal) pass while Pearl is chosen.
3. Pearl has its own fixed look and always sharpens on its own (owner, 2026-12-06 and 2026-12-11): the detail step at
   the stream's size, behind a noise gate; no setting turns it off. The Sharpness setting (default 0) is a separate
   extra on top: it strengthens the detail step, linearly (see [Sharpness](#sharpness)); in Sharpen only it adds to
   that mode's own 50 % (`effectiveSharpness`: 50 + setting / 2). Without the upscaler (frame generation's
   pass-through) nothing is sharpened.
4. The help texts describe it in plain words: sharp upscaling that hides compression blocks.
5. The code is DELOS's own. The upscale follows the published idea of AMD FidelityFX Super Resolution 1's
   edge-adaptive 12-tap upscale, which the study measured to be what MetalFX Spatial runs; no third-party code or
   licence is involved.

## Pipeline

Three passes after the stream copy, each the GLSL twin of a step of `PearlFilter` (the CPU reference that documents the
constants; `PearlFilterTest` checks the shaders carry the same ones). All values stay in the stream's encoding (SDR gamma,
or HDR PQ/HLG code values), per colour channel.

| Pass | Size | What it does |
|---|---|---|
| Stream copy | stream | The decoder's picture resolved to a 2D texture (RGBA8; RGBA16F for ten-bit video), drawn upright: with the usual flipped SurfaceTexture transform the picture's top row is the texture's last row (`transform[5] < 0`), which the deblocking needs to find the grid |
| Deblock (`delos/pearl_deblock.frag`) | stream | At every 8 px block border (columns, then rows, counted from the picture's left and top) where the BT.709 luma step is below 0.06 and both sides are flat (below 0.012 to the next pixel), the two border pixels move towards each other by the H.264 in-loop filter's estimate, (4 (q0 − p0) + (p1 − q1)) / 8, at most 0.03. Luma decides, R, G and B move. Real edges, texture and steps off the grid stay. `glGenerateMipmap` then makes its mip levels 1 and 2 (2×2 box means; `GL_TEXTURE_MAX_LEVEL` 2) |
| Detail (`delos/pearl_detail.frag`) | stream | Sharpen only's contrast-adaptive filter (`SharpenOnly.channel`) on the deblocked picture at the strength the Sharpness setting picks (0.7 to 1.0, peak lobe 0.167 to 0.2), then the clarity lift: the result's luma minus the deblocked picture's mip level 2 read bilinearly (a 4 px local mean), d, adds c · d / (1 + \|d\| / 0.06) to R, G and B alike (c 0.3 to 0.45; never more than c · 0.06). Both are faded in by the noise gate: smoothstep from 1/255 to 6/255 of the five-pixel cross's BT.709 luma range, so flat-area noise, banding steps and mosquito are not lifted. Clamped to 0..1 |
| Upscale (`delos/pearl_upscale.frag`) | upscaler's internal size | Twelve source pixels around the target position's 2×2 quad. The gradient of a 0.5 R + G + 0.5 B luma, weighted bilinearly over the quad, gives the edge's direction; how steadily each quad pixel's neighbours step gives how much of an edge it is. The Lanczos-2-like kernel (two polynomial factors) narrows across the edge and lengthens along it as that grows, its negative lobe deepening; the result is clamped to the quad's range so this pass never rings. Straight into the DELOS output's internal picture |
| Presentation (`delos/supersample_present.frag`) | display | Bilinear resample of Pearl's picture (the downscale with supersampling); no sharpening of its own |

The output sizes and supersampling are the DELOS output's (`DelosOutputDimensions`). The stage's GPU time, read from
its frame fences, includes Pearl's passes: it is the statistics' "Upscaling" row and the overload detector's input.

Why the sharpening runs at the stream's size: a 5-pixel sharpen after a 1.4–2× upscale works on detail with a period
of about two output pixels, which the enlarged stream hardly has; at the stream's size the same filter lifts the
stream's own finest detail, and the upscale's clamp keeps it from ringing. The first version of this design (an
output-size limited sharpen at MetalFX's strength) therefore looked softer than Sharpen only and than the iPad's
MetalFX mode, although it measured as sharp on edges (clarity study, below).

### Sharpness

| Setting | Detail strength (`PearlFilter.detailStrength`) | Clarity (`PearlFilter.clarityAmount`) | Look in the clarity study (1080p 20 Mbps → 2752×1548) |
|---|---|---|---|
| 0 (default) | 0.7 (peak lobe 0.167) | 0.30 | Pearl's own look: as crisp as the iPad's MetalFX mode, half its flat-area noise, no block grid |
| 50 | 0.85 (peak lobe 0.184) | 0.375 | between |
| 100 | 1.0 (peak lobe 0.2, Sharpen only's full strength) | 0.45 | more texture than Sharpen only at 100 % with a third fewer flat-area artefacts and no block grid |

Both are linear in the setting: strength 0.7 + 0.3 × setting / 100, clarity 0.3 + 0.15 × setting / 100. Sharpen only's
peak lobe is 0.2 × √strength (`SharpenOnly.peak`).

### HDR

Ten-bit streams run the same passes on the PQ (or HLG) code values in RGBA16F textures, as the stream copy holds them;
the thresholds (0.06 and 0.012 for the deblocking, 1/255 to 6/255 for the gate, 0.06 for the clarity's knee) are
code-value steps there too. In the clarity study's PQ frames (the Returnal capture's PQ code values, re-encoded at 10
and 20 Mbps) Pearl sharpens relatively more than in SDR, not less: the PQ shadows of that content have about 1.5 times
the code-value contrast of their SDR tone mapping (mid-tones 1.0, highlights 0.6), so no separate HDR constants.

## Evidence (2026-12-11): the clarity study

Local research on the Mac (`build/sr-bench/out/pearl-clarity.md`, `build/sr-bench/metalfx/clarity.py`, not in git), on
the MetalFX study's stream frames: 14 clips (6 Returnal from a 92 Mbps capture, 8 tone-mapped YouTube game clips),
frames 80 and 81, encoded with the Mac's HEVC encoder (real-time CBR, no B-frames). The 1080p streams are upscaled to
2752×1548 (the iPad case) and 3840×2160; 720p 10 Mbps → 1080p has a true original. Measured against the uncompressed
original Lanczos-scaled to the output size:

- acutance: mean gradient on the original's strong edges, ratio to the original's;
- fine / middle band: mean |difference of Gaussians| (σ 0.7–1.5 and 1.5–3 output px) on textured pixels, ratio to the
  original's; texture kept: the fine band on low-contrast texture only (7×7 std 0.008–0.03);
- LPIPS: round trip (area back to the stream size) against the original;
- flat noise: RMS of method(decoded) − method(uncompressed) in flat areas, 1/255; visible artefacts: share of pixels
  whose difference, blurred by σ 1 px, exceeds 2.5/255 in flat areas and 6/255 elsewhere, %;
- block: the difference's step across the 8 px grid minus elsewhere, 1/255 (0 = no grid); flicker: RMS change of the
  difference between frames 80 and 81; halo: 99th percentile of the overshoot near edges above 60/255, % of the step.

1080p at 20 Mbps → 2752×1548:

| Method | Acutance | Fine band | Middle band | Texture kept | LPIPS | Flat noise | Visible flat / other | Block | Flicker | Halo |
|---|---|---|---|---|---|---|---|---|---|---|
| MetalFX | 1.07 | 1.11 | 1.05 | 1.10 | 0.062 | 1.36 | 1.11 / 0.21 | 0.163 | 2.83 | 20 |
| MetalFX + DELOS CAS 50 % (the iPad's MetalFX mode) | 1.24 | 1.29 | 1.12 | 1.40 | 0.066 | 2.32 | 1.85 / 0.53 | 0.268 | 4.80 | 37 |
| Sharpen only 100 % | 1.15 | 1.23 | 1.13 | 1.45 | 0.068 | 1.75 | 3.09 / 0.58 | 0.372 | 3.35 | 24 |
| First version, Sharpness 0 | 1.07 | 1.10 | 1.05 | 0.98 | 0.063 | 0.95 | 0.61 / 0.19 | −0.058 | 2.42 | 20 |
| First version, Sharpness 100 | 1.24 | 1.28 | 1.12 | 1.17 | 0.061 | 1.03 | 0.71 / 0.46 | −0.065 | 3.67 | 37 |
| **Pearl, Sharpness 0** | 1.24 | 1.36 | 1.21 | 1.36 | **0.059** | 1.10 | 1.14 / 0.80 | **−0.089** | 3.14 | 28 |
| **Pearl, Sharpness 100** | 1.41 | 1.61 | 1.35 | 1.76 | 0.072 | 1.27 | 1.70 / 2.01 | **−0.130** | 4.12 | 41 |

1080p at 10 Mbps → 2752×1548:

| Method | Acutance | Fine band | Middle band | Texture kept | LPIPS | Flat noise | Visible flat / other | Block | Flicker | Halo |
|---|---|---|---|---|---|---|---|---|---|---|
| MetalFX | 1.03 | 1.05 | 1.03 | 0.99 | 0.094 | 1.48 | 2.59 / 1.72 | 0.155 | 3.47 | 20 |
| The iPad's MetalFX mode | 1.20 | 1.23 | 1.09 | 1.27 | 0.095 | 2.39 | 3.55 / 2.79 | 0.258 | 5.46 | 37 |
| Sharpen only 100 % | 1.11 | 1.17 | 1.10 | 1.31 | 0.096 | 1.88 | 5.23 / 3.14 | 0.354 | 4.10 | 24 |
| First version, Sharpness 0 | 1.03 | 1.05 | 1.02 | 0.87 | 0.096 | 1.09 | 1.82 / 1.58 | −0.074 | 3.10 | 20 |
| **Pearl, Sharpness 0** | 1.20 | 1.29 | 1.18 | 1.20 | **0.090** | 1.23 | 2.51 / 3.71 | **−0.124** | 3.99 | 28 |
| **Pearl, Sharpness 100** | 1.35 | 1.53 | 1.31 | 1.55 | 0.099 | 1.40 | 3.20 / 6.38 | **−0.179** | 5.11 | 41 |

1080p at 20 Mbps → 3840×2160:

| Method | Acutance | Fine band | Middle band | Texture kept | LPIPS | Flat noise | Visible flat / other | Block | Flicker | Halo |
|---|---|---|---|---|---|---|---|---|---|---|
| MetalFX | 1.04 | 1.09 | 1.04 | 1.06 | 0.051 | 1.32 | 1.98 / 0.65 | 0.180 | 2.58 | 20 |
| The iPad's MetalFX mode | 1.16 | 1.25 | 1.10 | 1.32 | 0.062 | 2.13 | 2.75 / 1.16 | 0.254 | 4.19 | 34 |
| Sharpen only 100 % | 1.10 | 1.22 | 1.15 | 1.53 | 0.077 | 1.76 | 6.32 / 2.06 | 0.458 | 3.14 | 25 |
| **Pearl, Sharpness 0** | 1.24 | 1.46 | 1.29 | 1.57 | 0.064 | 1.23 | 2.77 / 2.95 | **0.015** | 3.13 | 34 |
| **Pearl, Sharpness 100** | 1.39 | 1.76 | 1.47 | 2.12 | 0.094 | 1.47 | 4.16 / 6.20 | **0.023** | 4.10 | 48 |

720p at 10 Mbps → 1080p (true original):

| Method | Acutance | Fine band | Middle band | Texture kept | LPIPS | Flat noise | Visible flat / other | Block | Flicker | Halo |
|---|---|---|---|---|---|---|---|---|---|---|
| MetalFX | 0.96 | 0.97 | 1.01 | 0.96 | 0.108 | 1.38 | 1.22 / 1.42 | 0.368 | 3.25 | 6 |
| The iPad's MetalFX mode | 1.13 | 1.14 | 1.08 | 1.23 | 0.149 | 2.32 | 1.99 / 2.00 | 0.506 | 5.34 | 19 |
| Sharpen only 100 % | 1.04 | 1.08 | 1.10 | 1.29 | 0.134 | 1.75 | 3.54 / 1.82 | 0.830 | 3.70 | 9 |
| **Pearl, Sharpness 0** | 1.14 | 1.23 | 1.18 | 1.21 | **0.102** | 1.11 | 1.19 / 2.50 | **0.074** | 3.79 | 14 |
| **Pearl, Sharpness 100** | 1.32 | 1.47 | 1.33 | 1.59 | 0.129 | 1.27 | 1.76 / 4.27 | **0.088** | 4.93 | 25 |

What it shows:

- No single stage of the first version removed much texture: against Sharpen only's base (bilinear), the edge-adaptive
  upscale keeps more (fine band 0.95 against 0.83); the deblocking costs 1.5 % of the low-contrast texture, the
  upscale's clamp 1 %, the noise gate 8 %. What Sharpen only has and the first version lacked is sharpening at the
  stream's size (middle band 1.13 against 1.05).
- Pearl at Sharpness 0 is as crisp as the iPad's MetalFX mode (acutance 1.24 both, more fine and middle band, 3 %
  less low-contrast texture) with half its flat-area noise, a third less flicker, a smaller halo, no block grid and
  the lowest LPIPS in the 20 Mbps table. Against MetalFX alone it is sharper on every band, with 20 % less
  flat-area noise and no grid.
- Pearl at Sharpness 100 keeps more texture than Sharpen only at 100 % (texture kept 1.76 against 1.45) with less
  flat-area noise (1.27 against 1.75), about half its visible flat-area artefacts and no grid.
- The price of the extra texture: the compression error inside textured areas is lifted with it ("visible other":
  0.80 % at Sharpness 0 against 0.21 % for MetalFX and 0.53 % for the iPad's MetalFX mode at 20 Mbps; 3.7 % against
  1.7 % and 2.8 % at 10 Mbps), more frame-to-frame change than MetalFX alone (3.14 against 2.83), and at 2× a higher
  LPIPS than MetalFX alone.
- Tide: in static textured areas the blend of two consecutive Pearl pictures keeps 99.7–99.8 % of a real picture's
  fine band for every method (MetalFX 99.8 %): the sharpened compression error is steady from frame to frame there,
  so generated frames do not visibly pulse against real ones [proxy: a plain blend, no motion].
- Variants measured and not taken (all in `out/pearl-clarity.md`): a lower or relative (Weber-like) gate and the
  mosquito guard (more texture only at the price of more flat noise, no better at equal noise; the guard changed
  nothing measurable), a stronger output-size sharpen, clarity at the output size (the same as at the stream size, at
  more cost), a stricter deblocking, and the same detail step with the first version's output-size sharpen kept
  (sharper edges, but more halo and flicker for less texture than a stronger detail step alone).

Cost: Mac (M6) GPU time over OpenGL 4.1 (`metalfx/pearl_gpu_time.py`, RGBA8): 1080p → 2752×1548 1.43 ms for the first
version against 1.34 ms now (deblock 0.47, detail 0.20, upscale 0.76), 1080p → 2160p 2.23 against 1.88 ms, 720p → 1080p
0.62 against 0.58 ms. The detail pass at the stream's size replaces the first version's sharpen pass at the output
size; the mip generation was not captured by the GL timer (two levels, a third of the stream's pixels).

### The port

- `PearlFilter` against the bench's torch port (`clarity.py`, exact reciprocals, float intermediates): deblocking
  identical, detail within 6e-8, upscale within 2.2e-3 (the bench's reciprocal floor differs in flat areas), on a 64×48
  random picture and a 128×96 crop of a 720p 5 Mbps frame, at 2× and 1.5×, Sharpness 0 and 100.
- The three shaders on the Mac's OpenGL 4.1 (`metalfx/pearl_glsl_check.py`: `moderngl`, version line replaced, textures
  clamped to the edge as in the app) against `PearlFilter`: deblocking within 7.5e-9, detail within 2.4e-7 (with the
  driver's own mip levels), upscale within 1.3e-4, on the same pictures. Picture sizes there are even down to mip
  level 2; how a driver averages odd sizes is its own choice (a fraction of a pixel of the 4 px mean).

## Evidence (2026-12-11): the MetalFX study

Local research on the Mac (`build/sr-bench/out/metalfx.md` and `build/sr-bench/metalfx/`, not in git): MetalFX Spatial
is FSR 1's two passes at sharpness 0.2 stops; a port reproduces it at 52.5–54 dB. On stream frames it passes on more
compression error than the FSRCNNX Pearl; the deblocking and the noise gate remove that. These rows are the first
version of this design (C2 = deblocking + edge-adaptive upscale + output-size limited sharpen behind the gate; C5 =
C2 + Sharpen only at 50 % behind the gate), measured with AMD's approximate reciprocals.

Returnal, 1080p at 10 Mbps → 2880×1620:

| Method | PSNR-Y | LPIPS | Acutance | Flat noise | Edge ring | Block | Flicker |
|---|---|---|---|---|---|---|---|
| Pearl with FSRCNNX (2026-12-06) | 38.34 | 0.1528 | 0.92 | 1.29 | 3.79 | 0.145 | 3.58 |
| MetalFX | 38.07 | 0.1368 | 0.97 | 1.67 | 4.72 | 0.309 | 4.31 |
| MetalFX + DELOS CAS 50 % (the iPad) | 37.80 | 0.1234 | 1.13 | 2.54 | 7.07 | 0.476 | 6.30 |
| C2 | 38.15 | 0.1500 | 0.96 | 1.29 | 4.51 | −0.058 | 3.90 |
| C5 | 38.02 | 0.1430 | 1.12 | 1.35 | 6.58 | −0.011 | 5.28 |

## Device checks (debug build, headless)

- GPU time: `adb shell am instrument -w io.github.meitoncz.delos.debug/com.limelight.binding.video.PearlGpuInstrumentation`
  reports median and p95 wall time per frame (`glFinish` after each) for 540p → 1080p, 720p → 1080p, 720p → 1440p and
  1080p → 1440p, at Sharpness 0 and 100.
- Output: push 8-bit RGB PNGs to `/sdcard/Android/data/io.github.meitoncz.delos.debug/files/pearl/in/`, run
  `adb shell am instrument -w [-e size 1920x1080] [-e sharpness 0,100] io.github.meitoncz.delos.debug/com.limelight.binding.video.PearlDumpInstrumentation`
  and pull `files/pearl/out/<name>_s<sharpness>.png` (default: twice the picture's size, Sharpness 0 and 100). The
  bench's counterpart is `clarity.pearl2(lr, H, W, s=0.7 + 0.3 * sharpness / 100, c=0.3 + 0.15 * sharpness / 100,
  cpos="stream", stops=None)` (its `q8` steps are the RGBA8 intermediates and output). The pictures are uploaded top
  row first, so the grid starts at the texture's first row there.

## History: the FSRCNNX Pearl (2026-12-06 to 2026-12-11)

Pearl first ran igv's pretrained FSRCNNX_x2_8-0-4-1 network on the luma. Offline on 30 held-out game screenshots
(stream-degraded with libx265 CRF 23) it had the best luma PSNR of the candidates then (720p → 1080p: FSRCNNX 35.80 dB,
XLSR 35.42, Lanczos 3 35.22, SGSR 2 34.84, SGSR 1 34.63, bilinear 34.22), at 4.3–11.9 ms per frame on the Odin. The
MetalFX study then showed it passing on compression artefacts that the deblocking and the noise gate remove, at a
fraction of the cost.

## Not verified

- Everything on a device: the Odin's output against the reference (`PearlDumpInstrumentation`), its GPU time
  (estimated about 1 ms at 1080p output on the Adreno 740 [INFERENCE: the Mac's times scaled by the Odin/Mac ratio of
  a sharpen pass]), `glGenerateMipmap` on RGBA16F there, a real stream's look and frame pacing.
- That every device's SurfaceTexture transform flips rows as the Odin's does; with an unflipped one the deblocking
  follows it (`transform[5]`), with a crop at the top the grid would be off [INFERENCE: decoders crop at the bottom].
- HDR on a device; the PQ measurements are the Returnal capture's code values at 8 bits, not a ten-bit stream.
- The encoder is the Mac's VideoToolbox HEVC, not a PS5's or a PC's; the owner's A/B of Pearl at Sharpness 0 and 100
  against the iPad's MetalFX mode and Sharpen only with a ~20 Mbps PS5 stream.

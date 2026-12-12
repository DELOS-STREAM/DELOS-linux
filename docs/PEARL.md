# DELOS Pearl

## Purpose

DELOS Pearl is the upscaler (`list_sgsr_quality=pearl`, issue #116): DELOS's own edge-adaptive upscaler for stream
video. It removes the decoder's 8 px block grid, lifts the stream's fine texture and mid-sized local contrast while
leaving compression noise in flat areas alone, and enlarges the picture with sharp edges. The owner made it the one
upscaler under this name on 2026-12-06 (the SGSR 1 and SGSR2-DV modes were removed, Sharpen only stays), on 2026-12-11,
after the MetalFX study below, chose this design over the FSRCNNX network Pearl ran from 2026-12-06 (never released),
and the same day asked for a crisper base look with more texture (the clarity study below), then picked the learned
version: a tiny trained network that steers the same filter per pixel ([The net](#the-net)).

## Behavior

1. The feature is named **DELOS Pearl** everywhere (Settings row, stream menu page, statistics "Pearl"; the stream menu tile says "Upscaler", like Tide's tile),
   with "Upscaler" as the subtitle under the name like DELOS Tide's "Frame Generation"; settings search still finds
   it by "upscaler". Its Mode row offers **Pearl** and Sharpen only, with the Enabled switch, Sharpness and
   supersampling. A stored value of the removed SGSR modes reads as Pearl.
2. MediaCodec streams run it (`binding/video/Pearl.java`). PyroWave streams have no Vulkan version yet and upscale
   with their SGSR 1 (Normal) pass while Pearl is chosen.
3. Pearl has its own look and always sharpens on its own (owner, 2026-12-06 and 2026-12-11): a tiny trained network
   (owner, 2026-12-11: run `g6r`) picks, for every part of the picture, how strongly Pearl deblocks, smooths, sharpens
   and lifts clarity there, behind a noise gate; no setting turns it off. The Sharpness setting (default 0) is a
   separate extra on top: it adds to the net's sharpen and clarity, linearly (see [Sharpness](#sharpness)); in Sharpen
   only it adds to that mode's own 50 % (`effectiveSharpness`: 50 + setting / 2). Without the upscaler (frame
   generation's pass-through) nothing is sharpened.
4. The help texts describe it in plain words: sharp upscaling that hides compression blocks.
5. The code is DELOS's own. The upscale follows the published idea of AMD FidelityFX Super Resolution 1's
   edge-adaptive 12-tap upscale, which the study measured to be what MetalFX Spatial runs; no third-party code or
   licence is involved.

## Pipeline

Seven passes after the stream copy, each the GLSL twin of a step of `PearlFilter` or `PearlNet` (the CPU references
that document the constants; `PearlFilterTest` checks the shaders carry the same ones, `PearlNetTest` checks the CPU
reference against the PyTorch Pearl the net was trained through). All values stay in the stream's encoding (SDR gamma,
or HDR PQ/HLG code values), per colour channel.

| Pass | Size | What it does |
|---|---|---|
| Stream copy | stream | The decoder's picture resolved to a 2D texture (RGBA8; RGBA16F for ten-bit video), drawn upright: with the usual flipped SurfaceTexture transform the picture's top row is the texture's last row (`transform[5] < 0`), which the deblocking needs to find the grid |
| Deblock (`delos/pearl_deblock.frag`) | stream | At every 8 px block border (columns, then rows, counted from the picture's left and top) where the BT.709 luma step is below 0.06 and both sides are flat (below 0.012 to the next pixel), the two border pixels move towards each other by the H.264 in-loop filter's estimate, (4 (q0 − p0) + (p1 − q1)) / 8, at most 0.03. Luma decides, R, G and B move. Real edges, texture and steps off the grid stay. `glGenerateMipmap` then makes its mip levels 1 and 2 (2×2 box means; `GL_TEXTURE_MAX_LEVEL` 2) for the net's features |
| Net (`delos/pearl_net_features.frag`, `pearl_net_context.frag`, `pearl_net_heads.frag`) | half the stream | [The net](#the-net): features of the deblocked picture's 2×2 blocks, three small layers, and nine raw outputs per half-size pixel into three RGBA16F textures (the parameter heads, the clarity head, the four residual heads). Written with the picture's top row first, whatever the stream copy's orientation |
| Smooth (`delos/pearl_smooth.frag`) | stream | The deblocked picture mixed into the stream picture by the net's deblock map k (0..2: x1 = stream + k (deblocked − stream)), then a 3×3 blur (1 2 1 × 1 2 1) of x1 mixed in by the net's smoothing map m (0..1). The maps are read bilinearly at each pixel's centre. `glGenerateMipmap` makes its mip levels 1 and 2 |
| Detail (`delos/pearl_detail.frag`) | stream | Sharpen only's contrast-adaptive filter on the smoothed picture at the net's strength s (0..1.4, peak lobe 0.2 · √s), then the clarity lift: the result's luma minus the smoothed picture's mip level 2 read bilinearly (a 4 px local mean), d, adds c · d / (1 + \|d\| / 0.06) to R, G and B alike (c from the net, 0..0.8; never more than c · 0.06). Both are faded in by the noise gate: smoothstep of the five-pixel cross's BT.709 luma range from 1/255 to 6/255, both thresholds scaled by the net's gate map (¼..4), so flat-area noise, banding steps and mosquito are not lifted. Then the net's residual (±6/255 per pixel) is added to R, G and B. Clamped to 0..1 |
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

The setting adds to the net's maps at every pixel: detail strength s + 0.3 × setting / 100 (capped at the net's own
bound 1.4, where the sharpen's denominator 1 + 4w stays above 0.05) and clarity c + 0.15 × setting / 100
(`PearlNet.SHARPNESS_DETAIL`, `SHARPNESS_CLARITY`): the same increments the fixed Pearl before the net had (0.7 → 1.0,
0.3 → 0.45), so the setting's range feels as before, now on top of a look that already varies across the picture. On
the held-out games the net's average maps are s 0.40 and c 0.72 (less finest-band sharpening, more mid-band clarity
than the fixed 0.7 and 0.3); at Sharpness 100 that is about s 0.70 and c 0.87. Sharpen only's peak lobe is
0.2 × √strength (`SharpenOnly.peak`); Pearl's own sharpen (`PearlFilter.sharpen`) lets the strength go past 1.

## The net

`PearlNet` (CPU reference), the three `pearl_net_*.frag` passes, and the weights file `assets/delos/pearl_net.json`.
At half the stream's size, per 2×2 block of the deblocked picture:

| Step | What |
|---|---|
| Features (10) | the block's four lumas minus their mean (×16), the mean, the largest five-pixel luma range in the block (×16), the block's mean \|luma − mip level 2\| (×16), whether the column and the row lie next to an 8 px grid border (index mod 4 is 0 or 3), the HDR flag (1 for HDR video) |
| Layer 1 | 1×1, 10 → 6 channels, ReLU (pass 1) |
| Layer 2 | depthwise 3×3 and 1×1, 6 → 6, ReLU (pass 2) |
| Layer 3 | depthwise 3×3 with its taps two pixels apart, ReLU, then the 1×1 heads, 6 → 9 (pass 3) |
| Heads | deblock k = 2 σ(z₀), smoothing m = σ(z₁), detail s = 1.4 σ(z₂), gate scale 4^tanh(z₃), clarity c = 0.8 σ(z₄), each read bilinearly at the stream pixel's centre before squeezing; residual 6/255 · tanh(z₅₊ᵢ) for pixel i of the block (top left first, row by row), read as is |

Every 3×3 repeats the edge pixel outside the picture. With all head weights at zero the net is the fixed Pearl it
replaced (k 1, m 0, s 0.7, gate 1, c 0.3, no residual). 291 weights; 258 multiply-adds per half-size pixel, 0.134 G
per 1080p frame. The net's textures are RGBA16F, so Pearl needs float colour buffers (OpenGL ES 3.2 or
`EXT_color_buffer_half_float`/`_float`; `Pearl` refuses to start without them).

It was trained on gameplay footage, encoded the way a game streaming host does (HEVC, low-latency CBR, 4:2:0) at
PlayStation- and PC-like rates, SDR and HDR, through a differentiable copy of Pearl (`tools/pearl/pearlnet.py`, the
ground truth of the CPU reference), against the clean picture: L1, LPIPS, band energy, a temporal term, and a term that
keeps the output's detail at least as strong as the original's where the original has texture.

### Weights and swapping the net

`tools/pearl/export_weights.py <checkpoint.pt>` (run with a Python that has PyTorch) writes the two generated files:

- `app/src/main/assets/delos/pearl_net.json`: the weights (`format` 1, `name`, `channels`, `features`, `residual`, and
  per layer `weight` [out][in] or [channel][ky · 3 + kx] and `bias`). `Pearl` turns it into the net shaders' GLSL
  constants when it starts (`PearlNet.glsl`, at the `// PEARL_NET_WEIGHTS` line), and `PearlNet.parse` refuses a file
  of another format or shape;
- `app/src/test/resources/pearl_golden.json`: two small synthetic pictures (SDR at Sharpness 0 with the output, HDR at
  Sharpness 100) run through the PyTorch Pearl with those weights: the raw heads, the detailed picture, the output.

A retrained net of the same layout (depth 3, up to 8 channels, with or without the residual heads) replaces Pearl's
net by running the tool and committing both files; no code changes. Then run `PearlNetTest` (CPU reference against
PyTorch) and `tools/pearl/check_glsl.py` (the shaders on the Mac's OpenGL against PyTorch); `PearlFilterTest`'s
behaviour tests (black stays black, flat stays flat, the block grid fades, the halo bound) must still pass. A
different layout needs the passes changed.

**The residual must be zero-mean.** The trained `g6r` residual lifted flat areas by an almost uniform 1.5–2.2 code
values, black included (0 → 1.8/255 in SDR, 1.5/255 in PQ), which would raise the black level (letterbox bars, OLED,
HDR blacks). The tool folds that offset out: each residual head's bias drops by the largest value it takes on flat
black (SDR and PQ) plus a margin of 0.01, so black gets a residual just below 0 and the detail pass's clamp keeps it at
exact black; the amounts are recorded in the file (`residualOffsetRemoved`, g6r: 0.326–0.330). What is left on flat
areas: SDR −0.07 to +0.29 code values (rising with the level), PQ −0.44 to −0.06. On the held-out games the folded net
differs from the trained one by 42.4–42.5 dB PSNR (a mean shift of −1.9 code values), its LPIPS is equal or lower (SDR
720p 10 Mbps → 1080p 0.0759 against 0.0766, 1080p 20 Mbps → 2752×1548 0.0615 against 0.0622; PQ 0.0700 against
0.0700 and 0.0570 against 0.0571), its PSNR against the original 0.9–1.2 dB higher in SDR and 0.9–1.2 dB lower in PQ
(36 frames per condition). A retrain should keep the residual
zero-mean in training (a loss on its mean) so the fold has nothing to take off.

### Cost

Mac (M6) GPU time over OpenGL 4.1 (`tools/pearl/check_glsl.py --time`, RGBA8 stream pictures, RGBA16F net textures,
median of 200 frames; the timer is noisy, best of two runs), against the fixed Pearl before the net (main at
f1ba78a8f): 1080p → 2752×1548 2.92 ms against 1.39 (deblock 0.41, net 0.19 + 0.18 + 0.23, smooth 0.45, detail 0.30,
upscale 0.90), 1080p → 2160p 4.24 against 2.13, 720p → 1080p 1.03 against 0.57. The net's three passes cost about
what the deblocking does; the smoothing pass is the largest addition (it reads the deblock map only next to the grid's
borders: away from them the deblocked picture is the stream picture).

### HDR

Ten-bit streams run the same passes on the PQ (or HLG) code values in RGBA16F textures, as the stream copy holds them;
the thresholds (0.06 and 0.012 for the deblocking, 1/255 to 6/255 for the gate, 0.06 for the clarity's knee) are
code-value steps there too. The net gets the HDR flag (the DELOS output's HDR state) and was trained on PQ code values
as well as SDR. In the clarity study's PQ frames (the Returnal capture's PQ code values, re-encoded at 10 and 20 Mbps)
the fixed Pearl sharpened relatively more than in SDR, not less: the PQ shadows of that content have about 1.5 times
the code-value contrast of their SDR tone mapping (mid-tones 1.0, highlights 0.6), so no separate HDR constants.

## Evidence (2026-12-11): the learned Pearl

Local research on the Mac and the DGX Spark (`build/sr-bench/out/pearl-net.md`, `build/pearl-net/`, not in git): 5
held-out games (dark neon city, racing HUD, 2D platformer, faces in the dark, foliage), 72 frames per condition, metrics
as in the clarity study below, against the clean master area-scaled to the output size, the trained (unfolded) `g6r`
net against the fixed Pearl at Sharpness 0 (S0) and MetalFX:

| Condition | LPIPS net / S0 / MetalFX | Acutance | Flat noise | Visible error in texture | Flicker | Halo p99 % |
|---|---|---|---|---|---|---|
| 1080p 10 Mbps → 2752×1548 | 0.079 / 0.090 / 0.102 | 1.26 / 1.22 / 1.08 | 1.04 / 1.21 / 1.65 | 5.24 / 4.82 / 2.94 | 3.57 / 3.70 / 3.50 | 21.6 / 19.7 / 12.4 |
| 1080p 20 Mbps → 2752×1548 | 0.060 / 0.072 / 0.081 | 1.30 / 1.26 / 1.11 | 0.79 / 0.98 / 1.48 | 1.06 / 0.93 / 0.40 | 2.55 / 2.74 / 2.76 | 21.6 / 19.7 / 12.4 |
| 1080p 100 Mbps → 2752×1548 | 0.046 / 0.068 / 0.080 | 1.33 / 1.29 / 1.14 | 0.48 / 0.68 / 1.23 | 0.00 / 0.00 / 0.00 | 1.25 / 1.50 / 1.85 | 21.6 / 19.7 / 12.4 |
| 720p 10 Mbps → 1080p | 0.077 / 0.079 / 0.082 | 1.25 / 1.22 / 1.05 | 0.92 / 1.13 / 1.55 | 2.64 / 2.40 / 1.08 | 3.41 / 3.60 / 3.34 | 20.9 / 19.1 / 11.4 |
| PQ 1080p 20 Mbps → 2752×1548 | 0.057 / 0.073 / 0.088 | 1.35 / 1.35 / 1.18 | 0.70 / 0.83 / 1.22 | 0.23 / 0.26 / 0.07 | 1.99 / 2.30 / 2.41 | 23.3 / 22.7 / 15.9 |
| Another encoder, 1080p 20 Mbps → 2752×1548 | 0.062 / 0.087 / 0.097 | 1.31 / 1.26 / 1.12 | 0.79 / 1.03 / 1.54 | 1.24 / 1.10 / 0.51 | 2.76 / 2.99 / 2.96 | 22.9 / 19.9 / 12.9 |

In words: a little sharper than S0, with 14–32 % less flat-area noise, less flicker and a lower LPIPS at every 1080p
rate; calmer on compression noise first, then more mid-band clarity instead of finest-band sharpening. The price:
halos 10 % above S0, slightly more visible error inside texture in SDR, a lighter deblocking than S0 (grid metric near
0 instead of negative, still far below MetalFX), and at near-clean rates it is not gentler than S0 (acutance +3 %).
The large LPIPS margins at the high output sizes are partly a reference effect (the high-resolution masters are soft);
on crisp references (720p → 1080p) it ties S0 and MetalFX on LPIPS while staying sharper and calmer.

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

### The port (fixed Pearl, 2026-12-11)

- `PearlFilter` against the bench's torch port (`clarity.py`, exact reciprocals, float intermediates): deblocking
  identical, detail within 6e-8, upscale within 2.2e-3 (the bench's reciprocal floor differs in flat areas), on a 64×48
  random picture and a 128×96 crop of a 720p 5 Mbps frame, at 2× and 1.5×, Sharpness 0 and 100.
- The three shaders on the Mac's OpenGL 4.1 (`metalfx/pearl_glsl_check.py`: `moderngl`, version line replaced, textures
  clamped to the edge as in the app) against `PearlFilter`: deblocking within 7.5e-9, detail within 2.4e-7 (with the
  driver's own mip levels), upscale within 1.3e-4, on the same pictures. Picture sizes there are even down to mip
  level 2; how a driver averages odd sizes is its own choice (a fraction of a pixel of the 4 px mean).

### The port of the net (2026-12-11)

- `PearlNetTest`: the CPU reference against the PyTorch Pearl (`tools/pearl/pearlnet.py`) on the golden pictures, raw
  heads, detailed picture and output each within 2e-4 (a twentieth of a code value).
- `tools/pearl/check_glsl.py`: the seven shaders on the Mac's OpenGL 4.1 with float textures against PyTorch: the golden
  pictures within 3.6e-7 (detailed) and 8.9e-6 (output); a 256×144 synthetic picture at 1.5× (SDR, Sharpness 0) and 2×
  (HDR, Sharpness 100), also stored upside down as the stream copy usually is: detailed within 0.001 code values,
  output within 0.05. Against `PearlFilter` directly (the same picture): detailed within 0.001, output within 0.006
  code values. With the app's storage (RGBA8 stream pictures, RGBA16F net) the GLSL differs from the float reference
  by 0.29–0.37 code values on average (at most 3–4 in the detailed picture, 8–9 in single output pixels where the
  upscale's edge analysis tips): almost all from the 8-bit pictures, as before the net; the half-float net textures
  alone account for 0.002 on average.
- Odd stream sizes: the half size rounds up and the last column (row) pairs with itself, in the shaders and the CPU
  reference alike (the PyTorch copy takes even sizes only); a flipped stream copy whose height is not a multiple of 4
  makes a different mip level 2 than the CPU reference's top-first one.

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
  CPU counterpart is `PearlFilter.run(picture, W, H, sharpness / 100, net, false)`, the PyTorch one
  `tools/pearl/pearlnet.py`'s `run(net, x, hdr, H, W, quant=True)` with the Sharpness added as `PearlNet.params` does
  (its `q8` steps are the RGBA8 intermediates and output). The pictures are uploaded top row first, so the grid starts
  at the texture's first row there.

## History: the FSRCNNX Pearl (2026-12-06 to 2026-12-11)

Pearl first ran igv's pretrained FSRCNNX_x2_8-0-4-1 network on the luma. Offline on 30 held-out game screenshots
(stream-degraded with libx265 CRF 23) it had the best luma PSNR of the candidates then (720p → 1080p: FSRCNNX 35.80 dB,
XLSR 35.42, Lanczos 3 35.22, SGSR 2 34.84, SGSR 1 34.63, bilinear 34.22), at 4.3–11.9 ms per frame on the Odin. The
MetalFX study then showed it passing on compression artefacts that the deblocking and the noise gate remove, at a
fraction of the cost.

## Not verified

- Everything on a device: the Odin's output against the reference (`PearlDumpInstrumentation`), its GPU time
  (about 2 ms at 1080p output on the Adreno 740 [INFERENCE: the fixed Pearl's estimated 1 ms times the Mac's ratio of
  2.1 with the net]), float colour buffers and `glGenerateMipmap` on RGBA16F there, a real stream's look and frame
  pacing.
- That every device's SurfaceTexture transform flips rows as the Odin's does; with an unflipped one the deblocking
  follows it (`transform[5]`), with a crop at the top the grid would be off [INFERENCE: decoders crop at the bottom].
- HDR on a device; the PQ measurements are code values at 8 bits, not a ten-bit stream.
- The net was trained with the clarity's local mean taken from the smoothed picture and runs that way; trained and
  measured with one seed.
- The owner's A/B of the learned Pearl at Sharpness 0 and 100 against the iPad's MetalFX mode and Sharpen only with a
  ~20 Mbps PS5 stream.

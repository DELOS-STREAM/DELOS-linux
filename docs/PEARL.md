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
   (net `gq1` since 2026-12-12, after the owner found `g6r` not sharp enough in places; his rule: never softer than
   `g6r` at stream rates up to 30 Mbps) picks, for every part of the picture, how strongly Pearl deblocks, smooths,
   sharpens and lifts clarity there, behind a noise gate; no setting turns it off. It also follows the stream's measured
   bit rate and the upscale's scale ([Bit rate and scale](#bit-rate-and-scale)): sharper on usual streams, gentler as
   the picture gets cleaner, and gentler on a small stream shown on a small screen
   ([Small streams on small screens](#small-streams-on-small-screens)). The Sharpness setting (default 0) is a separate extra on top: it adds to the net's sharpen
   and clarity, linearly (see [Sharpness](#sharpness)); in Sharpen only it adds to that mode's own 50 %
   (`effectiveSharpness`: 50 + setting / 2). Without the upscaler (frame generation's pass-through) nothing is
   sharpened.
4. The help texts describe it in plain words as the DELOS team's own upscaler: a small neural network the team trained
   adapts it to each part of the picture and to the stream's bitrate, so it cleans up compression and keeps texture sharp.
5. The code is DELOS's own. The upscale follows the published idea of AMD FidelityFX Super Resolution 1's
   edge-adaptive 12-tap upscale, which the study measured to be what MetalFX Spatial runs; no third-party code or
   licence is involved.

## Pipeline

Nine passes after the stream copy, each the GLSL twin of a step of `PearlFilter` or `PearlNet` (the CPU references
that document the constants; `PearlFilterTest` checks the shaders carry the same ones, `PearlNetTest` checks the CPU
reference against the PyTorch Pearl the net was trained through). All values stay in the stream's encoding (SDR gamma,
or HDR PQ/HLG code values), per colour channel.

| Pass | Size | What it does |
|---|---|---|
| Stream copy | stream | The decoder's picture resolved to a 2D texture (RGBA8; RGBA16F for ten-bit video), drawn upright: with the usual flipped SurfaceTexture transform the picture's top row is the texture's last row (`transform[5] < 0`), which the deblocking needs to find the grid |
| Deblock (`delos/pearl_deblock.frag`) | stream | At every 8 px block border (columns, then rows, counted from the picture's left and top) where the BT.709 luma step is below 0.06 and both sides are flat (below 0.012 to the next pixel), the two border pixels move towards each other by the H.264 in-loop filter's estimate, (4 (q0 − p0) + (p1 − q1)) / 8, at most 0.03. Luma decides, R, G and B move. Real edges, texture and steps off the grid stay. Every pixel runs the same code on the 4×4 window of its borders (a GPU wave always straddles the grid, so branches would make it run every path) |
| Mean (`delos/pearl_mean.frag`) | a quarter of the stream | The luma of mip level 2 (each texel the mean of the 4×4 block below it, an odd last row or column left out, as `PearlFilter.Mip`) in one pass of four bilinear reads at the corners of the block's 2×2 groups (weights of exactly ½), into R16F. Made of the deblocked picture for the net's features, and of the smoothed one for the clarity |
| Net (`delos/pearl_net_features.frag`, `pearl_net_context.frag`, `pearl_net_heads.frag`) | half the stream | [The net](#the-net): features of the deblocked picture's 2×2 blocks, three small layers, and nine raw outputs per half-size pixel into three textures (RGBA16F: the parameter heads and the four residual heads; R16F: the clarity head). Written with the picture's top row first, whatever the stream copy's orientation |
| Deblock mix (`delos/pearl_mix.frag`) | stream | The deblocked picture mixed into the stream picture by the net's deblock map k (0..2: x1 = stream + k (deblocked − stream)), read bilinearly at each pixel's centre, into RGB10_A2 (two bits more than the 8-bit pictures: the mix falls between code values; RGBA16F for ten-bit video). Off the grid's borders x1 is the stream picture |
| Smooth (`delos/pearl_smooth.frag`) | stream | A 3×3 blur (1 2 1 × 1 2 1) of x1 as four bilinear reads at the pixel's corners (each the mean of the 2×2 there), mixed in by the net's smoothing map m (0..1), read bilinearly at the pixel's centre. Mixing once per pixel in its own pass instead of in each of the blur's nine taps |
| Detail (`delos/pearl_detail.frag`) | stream | Sharpen only's contrast-adaptive filter on the smoothed picture at the net's strength s (0..1.4, peak lobe 0.2 · √s), then the clarity lift: the result's luma minus the smoothed picture's mean (mip level 2, read bilinearly: a 4 px local mean), d, adds c · d / (1 + \|d\| / 0.06) to R, G and B alike (c from the net, 0..0.8; never more than c · 0.06). The net's s, c and residual are first scaled by its strength k
([Small streams on small screens](#small-streams-on-small-screens)). Both are faded in by the noise gate: smoothstep of the five-pixel cross's BT.709 luma range from 1/255 to 6/255, both thresholds scaled by the net's gate map (¼..4), so flat-area noise, banding steps and mosquito are not lifted. Then the net's residual (±6/255 per pixel) is added to R, G and B. Clamped to 0..1 |
| Upscale (`delos/pearl_upscale.frag`) | upscaler's internal size | Twelve source pixels around the target position's 2×2 quad. The gradient of a 0.5 R + G + 0.5 B luma, weighted bilinearly over the quad, gives the edge's direction; how steadily each quad pixel's neighbours step gives how much of an edge it is. The Lanczos-2-like kernel (two polynomial factors) narrows across the edge and lengthens along it as that grows, its negative lobe deepening; the result is clamped to the quad's range so this pass never rings. The colours and the kernel's weights are half precision, the edge analysis full precision (below, [Cost](#cost)). Straight into the DELOS output's internal picture |
| Presentation (`delos/supersample_present.frag`) | display | Bilinear resample of Pearl's picture (the downscale with supersampling); no sharpening of its own |

The output sizes and supersampling are the DELOS output's (`DelosOutputDimensions`). The stage's GPU time, read from
its frame fences, includes Pearl's passes: it is the statistics' "Upscaling" row. Whether Pearl keeps its frame budget on a device is measured from dropped frames, not
from this time, and shown as a Settings note ([Frame budget note](FRAME_GENERATION.md#frame-budget-note-2026-12-12)).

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
a held-out frame the net's average maps at about 20 Mbps (0.17 bits per pixel) are s 0.58 and c 0.52 (more
finest-band sharpening and less mid-band clarity than `g6r`'s 0.40 and 0.72); at Sharpness 100 that is about s 0.88
and c 0.67. Sharpen only's peak lobe is 0.2 × √strength (`SharpenOnly.peak`); Pearl's own sharpen
(`PearlFilter.sharpen`) lets the strength go past 1.

### Small streams on small screens

The owner, 2026-12-12: at Sharpness 0 a 720p stream on the Odin's 1080p 7" screen looked a little over-sharpened,
a 1080p stream on the iPad (2752×1548) did not. Before the Sharpness setting adds to them, the net's detail strength s,
clarity c and residual are multiplied by the net's strength k (`PearlNet.strength`, the detail pass's `netStrength`
uniform, set once per frame); the deblocking, smoothing and gate maps are not touched:

k = 1 − (1 − 0.7) · (1 − a) · (1 − b), a = clamp((stream height − 720) / (1080 − 720), 0, 1),
b = clamp((display height − 1080) / (1440 − 1080), 0, 1)

The display height is the picture's presentation height, after any supersampling (what the player sees). So 720p or
less on a 1080p or smaller display runs at 0.7, a 1080p stream or a 1440p-or-larger display at exactly 1 (the maps
bit for bit as before), and both heights ramp linearly between (900p on 1080p: 0.85; 720p on 1260p: 0.85). The
constants (`SMALL_OUTPUT_STRENGTH` 0.7, `SMALL_STREAM_HEIGHT` 720, `FULL_STREAM_HEIGHT` 1080, `SMALL_OUTPUT_HEIGHT`
1080, `FULL_OUTPUT_HEIGHT` 1440) are the one set to tune. The net's own training and its golden pictures are at k 1;
the dump and GPU-time tools run at k 1.

## The net

`PearlNet` (CPU reference), the three `pearl_net_*.frag` passes, and the weights file `assets/delos/pearl_net.json`.
At half the stream's size, per 2×2 block of the deblocked picture:

| Step | What |
|---|---|
| Features (10) | the block's four lumas minus their mean (×16), the mean, the largest five-pixel luma range in the block (×16), the block's mean \|luma − mip level 2\| (×16), whether the column and the row lie next to an 8 px grid border (index mod 4 is 0 or 3), the HDR flag (1 for HDR video) |
| Frame inputs (2) | the stream's bit rate qn and the upscale's scale sn ([Bit rate and scale](#bit-rate-and-scale)), the same for every pixel of a frame |
| Layer 1 | 1×1, 12 → 6 channels, ReLU (pass 1). The two frame inputs fold into the bias once per frame on the CPU, b′[c] = b[c] + W[c][10] · qn + W[c][11] · sn (`PearlNet.l1Bias`, the features pass's `l1Bias` uniform), so per pixel the layer works on the ten features only |
| Layer 2 | depthwise 3×3 and 1×1, 6 → 6, ReLU (pass 2) |
| Layer 3 | depthwise 3×3 with its taps two pixels apart, ReLU, then the 1×1 heads, 6 → 9 (pass 3) |
| Heads | deblock k = 2 σ(z₀), smoothing m = σ(z₁), detail s = 1.4 σ(z₂), gate scale 4^tanh(z₃), clarity c = 0.8 σ(z₄), each read bilinearly at the stream pixel's centre before squeezing; residual 6/255 · tanh(z₅₊ᵢ) for pixel i of the block (top left first, row by row), read as is |

Every 3×3 repeats the edge pixel outside the picture. With all head weights at zero the net is the fixed Pearl it
replaced (k 1, m 0, s 0.7, gate 1, c 0.3, no residual). 303 weights; 258 multiply-adds per half-size pixel, 0.134 G
per 1080p frame (the frame inputs add none). The net's textures are RGBA16F, so Pearl needs float colour buffers
(OpenGL ES 3.2 or `EXT_color_buffer_half_float`/`_float`; `Pearl` refuses to start without them).

It was trained on gameplay footage, encoded the way a game streaming host does (HEVC and AV1 on NVENC, HEVC on
VideoToolbox; low-latency CBR, 4:2:0) at PlayStation- and PC-like rates and at near-clean ones, SDR and HDR (ten-bit
PQ), 540p/720p → 1080p and 1080p → 1548p/2160p, through a differentiable copy of Pearl (`tools/pearl/pearlnet.py`, the
ground truth of the CPU reference), against crisp clean pictures only (a per-tile crispness gate). `gq1` started from
`g6r` with the frame inputs at zero. Losses: L1, LPIPS, band energy, a temporal term; the output's detail at least as
strong as the original's where it has texture, and not much stronger; no out-of-phase detail; no halo beyond the
fixed Pearl's own overshoot; a zero-mean residual; and the owner's rule: edges never softer than the fixed Pearl or
`g6r`, texture never softer than the fixed Pearl, at stream rates.

### Bit rate and scale

The net's two frame inputs, as it was trained:

- **qn** = clamp((log₂ bpp + 3) / 3, −1.5, 1.5) (`PearlNet.qn`; 0.125 bits per pixel → 0, 1 → 1). bpp is measured
  by `PearlQuality`: the sizes of the last 30 decode units (`MediaCodecDecoderRenderer.submitDecodeUnit`, every frame,
  I-frames included; the units of one frame number, such as an IDR frame's parameter sets and picture, count as one
  frame), bpp = their bytes × 8 / (frames × stream width × height). It is measured, not the configured rate, because
  hosts send less than they are set to (CBR without filler) and the net learned the bits it really gets. Until the
  first frame arrives the configured rate stands in: bitrate / (fps × width × height). bpp is kept within 0.01..0.3
  (`PearlNet.Q_MIN_BPP`, `Q_MAX_BPP`) before the formula. The decoder thread updates it with every decode unit; the GL
  thread reads it once per frame (a volatile float); a step of the rate moves the maps gradually (see the evidence).
- **The 0.3 bpp cap.** 0.3 bpp is 37 Mbps at 1080p60, so PC streams at 100 or 200 Mbps run as at 37 Mbps: about the
  fixed Pearl's sharpness with less halo and noise. Uncapped, the net backs off further on near-clean pictures, to
  MetalFX-like softness (acutance 1.13–1.19 against the fixed Pearl's 1.33). One constant to change if the owner
  prefers that.
- **sn** = clamp((output height / stream height − 1.5) × 2, −1, 3) (`PearlNet.sn`), from Pearl's own output size
  (the upscaler's internal size), recomputed every frame: 1080p → 1548p −0.13, → 2160p 1. 1:1 and downscales were not
  trained and count as 1× (−1).

PyroWave streams do not run the net (see Behavior 2), so they have no bit-rate input.

### Stream QP

Every frame's quantiser, read from the bitstream the stream already carries (2026-12-12, #116): an input for Pearl's
steps and its net, not used by the filter yet. `StreamQpParser` reads the fields before the arithmetic-coded data, on
the decoder thread, from every decode unit (`MediaCodecDecoderRenderer.submitDecodeUnit`, which PlayStation streams
pass too); no decoder API is involved (Android's QP keys are for encoders only).

| Codec | Read | QP |
|---|---|---|
| H.264 | SPS, PPS, the first slice's header (`first_mb_in_slice` 0) up to `slice_qp_delta` (reference list changes, weights and marking skipped as coded); FMO streams (slice groups) are not read | 26 + `pic_init_qp_minus26` + `slice_qp_delta` |
| HEVC | SPS (with its short-term reference sets, also predicted ones), PPS, the first slice segment's header up to `slice_qp_delta` (a dependent segment is never the first) | 26 + `init_qp_minus26` + `slice_qp_delta` |
| AV1 | sequence header, the frame headers of each temporal unit up to `base_q_idx`; reference slots keep each frame's size and quantiser, so a hidden frame shown later (`show_existing_frame`) gets its own | `base_q_idx` |

`StreamQp` (owned by `PearlQuality`, so Pearl reaches it as `pearlQuality.qp()`) publishes per picture one volatile
long (`frame()`): whether the header was read, the QP, intra or inter (H.264 I/SI slices and IDR, HEVC I slices and
IRAP pictures, AV1 key and intra-only frames), a near-empty flag, a 12-bit picture counter and the unit's bytes. From
it:

- **Qstep** = 2^((QP − 4) / 6) for H.264 and HEVC, in 8-bit code values (a ten-bit stream's QP is on the same scale);
  AV1's quantiser table (`Ac_Qlookup`, 8-bit) / 8, which puts it on the HEVC scale (both reach about 228 at the top)
  [INFERENCE: the scale match, not measured against decoded error].
- **meanQstep()**: the geometric mean of the last 30 read pictures' Qstep (as `PearlQuality.FRAMES`), the stream's
  level without one picture's swing.
- **Near-empty**: an inter picture below 0.006 bits per pixel (`NEAR_EMPTY_BPP`, about 1.5 KB at 1080p): an unchanged
  picture or a repeated game frame that the encoder skips.

Unknown syntax, damage or a stream joined without its parameter sets gives an unread picture (only its size and
counter), never an exception; the next parameter sets or key frame recover. The value is the newest picture given to
the decoder, with the usual one-frame decoder queue the drawn one or the one after it. The decoder thread writes a
line to the diagnostic log every 5 s: `Stream QP 5.0 s: 300 pictures, QP min 22 avg 27.3 max 35, Qstep avg 9.12,
5 intra, 0 near-empty, 0 unread` (AV1: `base_q_idx`).

Limits: the slice's or frame's base QP only. Encoders with adaptive quantisation move QP per block around it
(`cu_qp_delta`, arithmetic-coded, not read); both NVENC and VideoToolbox do. A multi-slice picture reports its first
slice. With AV1's short reference signalling the frame size is taken from slot 0 (one size per stream).

Evidence (2026-12-12): `StreamQpTest` checks every frame's QP and type against FFmpeg's `trace_headers` on small
encodes (`app/src/test/resources/streamqp`: x264 CABAC/CAVLC/B-pyramid with MBAFF and weights, x265 8- and ten-bit
with slices, B-pyramid and weights, VideoToolbox H.264 and HEVC, SVT-AV1 low-delay and ten-bit with hidden frames),
damaged and noise units, and recovery. On the bench's 72 streams (HEVC on NVENC and VideoToolbox, H.264 on NVENC, AV1
on NVENC; 17,304 pictures) it matches the bench's reference parser (`build/sr-bench/pearl-steps/qp.py`, checked against
`trace_headers`) on every picture. There, per-frame Qstep predicted the decoded error far better than the measured bit
rate (correlation +0.91 against about 0); I-frames ran 9–12 QP above the P-frames on NVENC and 3 on VideoToolbox; in a
30 fps game in a 60 fps stream NVENC sent the repeated frames as refinements (QP −5) and VideoToolbox as skip frames of
about 1 KB. Cost on the Mac's JVM (M6, 1080p decode units of 19–38 KB): 0.10–0.16 µs per unit (only the NALs before
the first slice are scanned).

### Weights and swapping the net

`tools/pearl/export_weights.py <checkpoint.pt>` (run with a Python that has PyTorch) writes the two generated files:

- `app/src/main/assets/delos/pearl_net.json`: the weights (`format` 2, `name`, `channels`, `features` 12, `inputs`
  (the ten features' names, then `q` and `scale`), `residual`, the normalisations as text, `residualOffsetRemoved`, and
  per layer `weight` [out][in] or [channel][ky · 3 + kx] and `bias`; layer 1's rows have the 12 inputs' columns).
  `Pearl` turns it into the net shaders' GLSL constants when it starts (`PearlNet.glsl`, at the `// PEARL_NET_WEIGHTS`
  line; layer 1 without the frame inputs' columns and bias), and `PearlNet.parse` refuses a file of another format or
  shape, or whose last two inputs are not `q`, `scale`;
- `app/src/test/resources/pearl_golden.json`: three small synthetic pictures run through the PyTorch Pearl with those
  weights, each at its own bit rate and scale (SDR at 0.16 bpp, 1.5×; SDR at 1.2 bpp, 1.44×, beyond the app's cap on
  purpose; HDR at Sharpness 100, 0.08 bpp, 2×): the raw heads, the detailed picture, the output.

The tool takes a checkpoint trained with the frame inputs (`build/pearl-retrain/train2.py`, `cfg` `q` and `scale`)
or one of the older layout without them (`g6r`, `g1`), whose two columns are then zero. It refuses other extras
(the temporal input, the clarity knee head, another clarity bound). A retrained net of the same layout (depth 3, up to
8 channels, with or without the residual heads) replaces Pearl's net by running the tool and committing both files; no
code changes. Then run `PearlNetTest` (CPU reference against PyTorch) and `tools/pearl/check_glsl.py` (the shaders on
the Mac's OpenGL against PyTorch); `PearlFilterTest`'s behaviour tests (black stays black, flat stays flat, the block
grid fades, the halo bound, at the ends and the middle of the bit-rate range) must still pass. A different layout
needs the passes changed.

**The residual must be zero-mean.** The trained `g6r` residual lifted flat areas by an almost uniform 1.5–2.2 code
values, black included (0 → 1.8/255 in SDR, 1.5/255 in PQ), which would raise the black level (letterbox bars, OLED,
HDR blacks). The tool folds that offset out: each residual head's bias drops by the largest value it takes on flat
black (SDR and PQ, over 0.01–3 bpp and scales 1–3×) plus a margin of 0.01, so black gets a residual just below 0 and
the detail pass's clamp keeps it at exact black; the amounts are recorded in the file (`residualOffsetRemoved`).
`gq1` was trained with a zero-mean residual, so the fold takes off only 0.017–0.038 (`g6r`: 0.326–0.330). Before the
fold `gq1` lifts flat areas by at most 0.15 code values; after it, flat areas sit 0.07–0.21 code values below their
level in SDR and PQ, white included (SDR white 1.0 → 0.9992, which the 8-bit picture rounds back to 255), black exact.
The tool stops without writing if black does not stay black.

### Cost

Odin (Adreno 740), `PearlGpuInstrumentation` (2026-12-12, three rounds of each build in one session, the builds
alternating): the fixed Pearl before the net (f1ba78a8f), the learned Pearl as it first shipped (`gq1`, 64cd0e94a) and
the learned Pearl with the fast passes. Latency is the median wall time of a frame with the GPU drained after each
(Sharpness 0 and 100 alike), back to back the time per frame of 60 frames drained once (the GPU's throughput):

| Stream → output | Before the net: latency (back to back) | `gq1` | Fast passes |
|---|---|---|---|
| 540p → 1080p | 2.59 ms (1.77) | 3.92 ms (2.50) | 2.45 ms (1.79) |
| 720p → 1080p | 3.16 ms (2.18) | 4.89 ms (3.31) | 3.18 ms (2.37) |
| 720p → 1440p | 3.96 ms (2.90) | 5.64 ms (4.01) | 3.59 ms (2.96) |
| 1080p → 1440p | 5.44 ms (4.23) | 8.61 ms (6.62) | 5.42 ms (4.79) |

Each pass's GPU time (timer queries, median, Sharpness 0), `gq1` → fast passes; `glGenerateMipmap`'s work did not show
in the timer:

| Pass | 540p → 1080p | 720p → 1080p | 720p → 1440p | 1080p → 1440p |
|---|---|---|---|---|
| Deblock | 0.55 → 0.19 | 0.95 → 0.32 | 0.95 → 0.32 | 1.92 → 0.72 |
| Mean of the deblocked picture (mip levels before) | – → 0.03 | – → 0.06 | – → 0.06 | – → 0.14 |
| Net (features, context, heads) | 0.29 → 0.25 | 0.51 → 0.43 | 0.50 → 0.43 | 0.94 → 0.88 |
| Deblock mix and smooth (one pass before) | 0.30 → 0.20 | 0.50 → 0.38 | 0.50 → 0.39 | 1.02 → 0.90 |
| Mean of the smoothed picture (mip levels before) | – → 0.03 | – → 0.06 | – → 0.06 | – → 0.13 |
| Detail | 0.16 → 0.14 | 0.28 → 0.25 | 0.28 → 0.25 | 0.57 → 0.57 |
| Upscale | 0.99 → 0.76 | 0.99 → 0.76 | 1.77 → 1.34 | 1.60 → 1.36 |
| Sum | 2.28 → 1.60 | 3.23 → 2.27 | 4.01 → 2.85 | 6.06 → 4.69 |

Before the net the passes summed to 1.48, 1.91, 2.89 and 3.86 ms (deblock 0.49–1.92, detail 0.09–0.34, upscale
0.90–1.77). What made the learned Pearl as fast as the fixed one, each change kept only where the Odin's timer showed
it; the output stays within the checks below:

- The deblocking runs the same code for every pixel on the 4×4 window of its borders (16 reads, five border tests):
  the old per-pixel branches made every GPU wave run every path (a wave always straddles the 8 px grid). A version
  with `textureGather` (12 reads) and one with early exits for pixels off the borders were slower (0.90 and 0.93 ms
  against 0.80 at 1080p).
- The deblock mix runs once per pixel in its own pass instead of in each of the smoothing blur's nine taps, and the
  blur is four bilinear reads at the pixel's corners. The mix is stored as RGB10_A2 (0.53 + 0.36 ms at 1080p against
  0.58 + 0.43 with RGBA16F).
- The local means are one small pass each (four bilinear reads per texel at a quarter of the size) instead of
  `glGenerateMipmap`, into R16F; the net's clarity head is R16F too.
- The net's passes work on four channels at a time (vec4 weights built from the same constants): 10 % less.
- The upscale adds each tap's offset in the kernel's frame as multiples of two vectors (5 %), and keeps the colours
  and the kernel's weights in half precision (8 %; the edge analysis stays in full precision, see the pipeline).
  Fully half precision was 23 % faster but broke the edge analysis (its floors underflow: 70–160 code values in
  single output pixels); hardware-clamped offset reads (`textureLodOffset`) were 3 % slower than `texelFetch`.
- Each pass draws into its own framebuffer, attached once per stream size, and Pearl flushes the GPU's queue three
  times per frame (after the deblocking, the net and the smoothing): the driver spends 50–90 µs of CPU time per pass,
  and without the flushes the GPU started only once the whole frame was issued (latency 2.46–5.36 ms with two
  flushes, 3.19–6.47 with none, in single runs). Telling the driver that each pass overwrites its target
  (`glInvalidateFramebuffer`) changed nothing.

Mac (M6) GPU time over OpenGL 4.1 (`tools/pearl/check_glsl.py --time`, the app's storage, median of 200 frames, two
runs each in one session): 1080p → 2752×1548 2.79–2.85 ms against `gq1`'s 3.00–3.29, 1080p → 2160p 3.68–3.75 against
3.80–4.04, 720p → 1080p 0.95–0.97 against 1.13–1.15. Before the fast passes: against the fixed Pearl before the net
(main at f1ba78a8f): 1080p → 2752×1548 2.92 ms against 1.39 (deblock 0.41, net 0.19 + 0.18 + 0.23, smooth 0.45,
detail 0.30, upscale 0.90), 1080p → 2160p 4.24 against 2.13, 720p → 1080p 1.03 against 0.57; `gq1` (2026-12-12) ran the
same passes as `g6r` plus a six-float uniform per frame, the same within the timer's noise.

### HDR

Ten-bit streams run the same passes on the PQ (or HLG) code values in RGBA16F textures, as the stream copy holds them;
the thresholds (0.06 and 0.012 for the deblocking, 1/255 to 6/255 for the gate, 0.06 for the clarity's knee) are
code-value steps there too. The net gets the HDR flag (the DELOS output's HDR state) and was trained on PQ code values
as well as SDR. In the clarity study's PQ frames (the Returnal capture's PQ code values, re-encoded at 10 and 20 Mbps)
the fixed Pearl sharpened relatively more than in SDR, not less: the PQ shadows of that content have about 1.5 times
the code-value contrast of their SDR tone mapping (mid-tones 1.0, highlights 0.6), so no separate HDR constants.

DELOS for Linux runs Pearl in HDR streams the same way since 2026-12-12 (DELOS-linux#29): the HDR stream window copies each frame
into an RGBA16F texture of its PQ code values, the GL passes run on it with Pearl's ten-bit storage and the HDR flag, and the window
draws the result with the frame's colour and HDR metadata (`linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md`, DELOS output). On
the Steam Deck OLED the whole chain keeps 203-nit and 1000-nit patches within 1.5 ten-bit codes of the plain HDR path and a ramp's
ten-bit steps; GPU time 2.5 ms for 720p → 800p and 4.8 ms for 1080p → 800p (SDR 2.5 and 3.8 in the same run).

## Evidence (2026-12-12): the retrained net `gq1`

Local research on the Mac and the DGX Spark (`build/sr-bench/out/pearl-retrain.md`, `build/pearl-retrain/`, not in
git): 13 held-out clips of 9 games (the previous five plus a space RPG with HUD and faces, an open world with foliage
and water, a shooter's HUD text, and an 8K master as the crisp reference for 1548p/2160p), metrics as below, the
exported (folded) nets, Sharpness 0. Cells: **`gq1` / `g6r` / fixed Pearl S0 / MetalFX**.

| Condition | LPIPS | Acutance | Flat noise | Halo p99 % | Edges < 0.9 × `g6r` % |
|---|---|---|---|---|---|
| 1080p 10 Mbps → 2752×1548 | 0.102 / 0.087 / 0.097 / 0.109 | 1.29 / 1.27 / 1.24 / 1.08 | 1.23 / 1.04 / 1.23 / 1.67 | 24.2 / 22.3 / 21.3 / 13.3 | 0 / 0 / 1.4 / 75.2 |
| 1080p 20 Mbps → 2752×1548 | 0.081 / 0.065 / 0.078 / 0.087 | 1.33 / 1.32 / 1.29 / 1.12 | 0.98 / 0.80 / 1.00 / 1.51 | 23.2 / 22.3 / 21.3 / 13.3 | 0 / 0 / 1.2 / 76.0 |
| 1080p 30 Mbps → 2752×1548 | 0.070 / 0.058 / 0.073 / 0.082 | 1.34 / 1.34 / 1.30 / 1.13 | 0.85 / 0.70 / 0.90 / 1.43 | 22.5 / 22.3 / 21.3 / 13.3 | 0 / 0 / 1.2 / 76.2 |
| 1080p 100 Mbps, q at the 0.3 cap | 0.058 (`gq1`) | 1.323 (S0 1.328) | 0.61 | 20.5 (S0 21.3) | – |
| 720p 10 Mbps → 1080p (crisp) | 0.091 / 0.086 / 0.088 / 0.092 | 1.26 / 1.25 / 1.22 / 1.04 | 1.11 / 0.92 / 1.13 / 1.58 | 21.4 / 20.5 / 19.6 / 11.3 | 0 / 0 / 1.7 / 82.5 |
| 540p 6 Mbps → 1080p (crisp) | 0.127 / 0.125 / 0.124 / 0.124 | 1.17 / 1.15 / 1.13 / 0.91 | 1.37 / 1.16 / 1.38 / 1.57 | 20.6 / 19.6 / 18.5 / 7.6 | 0.1 / 0 / 2.1 / 89.8 |
| PQ 1080p 20 Mbps → 2752×1548 | 0.061 / 0.048 / 0.056 / 0.060 | 1.43 / 1.37 / 1.38 / 1.20 | 0.58 / 0.48 / 0.60 / 1.04 | 26.0 / 23.6 / 24.0 / 17.4 | 0 / 0 / 0.1 / 68.9 |
| AV1 1080p 20 Mbps → 2752×1548 | 0.072 / 0.062 / 0.069 / 0.078 | 1.35 / 1.34 / 1.31 / 1.13 | 0.95 / 0.78 / 0.97 / 1.47 | 23.1 / 22.4 / 21.3 / 13.3 | 0 / 0 / 1.1 / 76.7 |
| VideoToolbox 1080p 20 Mbps → 2752×1548 | 0.089 / 0.059 / 0.079 / 0.089 | 1.34 / 1.34 / 1.31 / 1.13 | 1.01 / 0.75 / 1.01 / 1.52 | 23.5 / 23.7 / 22.2 / 14.1 | 0 / 0 / 1.0 / 77.8 |

In words: the owner's rule holds on 13 of the 15 stream-rate rows (up to 30 Mbps; acutance equal to or above `g6r`'s,
no edge pixel below 0.9 × `g6r`), and the other two tie: 0.2 % below `g6r`'s mean acutance (1080p 30 Mbps,
VideoToolbox 20 Mbps) with 0 % of edges softer. Where `g6r` was softer than the fixed Pearl (small text and HUD, fine texture: 15–37 % of
textured pixels below 0.9 × S0), `gq1` is at 0.2–1.5 %. The price: flat-area noise between S0 and `g6r`, halos a
little above both (+9 % over S0 at 20 Mbps), and a worse LPIPS than `g6r` at stream rates (also on the crisp
reference). As the bit rate rises the net moves its maps gradually (largest change per 10 % rate step: s 0.033,
c 0.027 on a held-out frame; `PearlNetTest` checks below 0.05 on its golden picture, measured 0.035). On a synthetic
staircase of flat 8×8 blocks the net weighs deblocking against sharpening by the rate: at 0.16 bpp and Sharpness 0 the
steps stay at 81 % of the block step (`g6r`: below 75 %), at the bottom of the app's range (0.01 bpp) at 101 %, and
136 % at the top of the Sharpness setting; sharpening without the deblocking leaves 220–330 % (`PearlFilterTest`). On the
held-out games the visible error inside texture is a little above `g6r`'s (1080p 10 Mbps 5.41 against 5.07).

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
- `gq1` (2026-12-12): `PearlNetTest` on the three golden pictures (each at its bit rate and scale) within 2e-4;
  `check_glsl.py` with float textures: the golden pictures within 3.6e-7 (detailed) and 3.0e-5 (output); the 256×144
  picture at 0.01, 0.16 and 0.3 bpp, 1.5× SDR and 2× HDR, upright and upside down: detailed within 0.001 code values,
  output within 0.053. With the app's storage 0.27–0.30 code values on average (at most 2.3–4.4 detailed, 7–13 in
  single output pixels; `g6r` in the same run: 0.29–0.37, 3.0–4.2, 8.2–9.0). The exporter reproduces the research
  export (`build/pearl-retrain/export2.py`) exactly: the same weights, fold and golden file.
- Odd stream sizes: the half size rounds up and the last column (row) pairs with itself, in the shaders and the CPU
  reference alike (the PyTorch copy takes even sizes only); a flipped stream copy whose height is not a multiple of 4
  makes a different mip level 2 than the CPU reference's top-first one.
- The fast passes (2026-12-12): `check_glsl.py` with float textures as before (the golden pictures within 3.6e-7
  detailed and 3.0e-5 output; the 256×144 picture: detailed within 0.001 code values, output within 0.053). With the
  app's storage (now RGB10_A2 deblock mix and R16F means; the Mac ignores half precision) 0.265–0.290 code values on
  average against `gq1`'s 0.270–0.298 in the same run, at most 2.6–5.4 detailed (`gq1` 2.3–4.4) and 6.9–13.3 in single
  output pixels (`gq1` 7.2–13.3). On the Odin (`PearlDumpInstrumentation`, four stream frames at 540p, 720p and 1080p
  → 1440p, Sharpness 0 and 100, 0.16 bpp) against PyTorch's 8-bit output: 0.08–0.18 code values on average, at most
  15–28 in single pixels, `gq1` 0.09–0.19 and 15–28; the two builds differ by 0.05–0.09 on average.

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
  1080p → 1440p, at Sharpness 0 and 100; then, at Sharpness 0, the time per frame of 60 frames back to back, the CPU
  time to issue a frame (and each pass), and each pass's GPU time (GL_EXT_disjoint_timer_query, else `glFinish`
  around each pass).
- Output: push 8-bit RGB PNGs to `/sdcard/Android/data/io.github.meitoncz.delos.debug/files/pearl/in/`, run
  `adb shell am instrument -w [-e size 1920x1080] [-e sharpness 0,100] [-e bpp 0.16] io.github.meitoncz.delos.debug/com.limelight.binding.video.PearlDumpInstrumentation`
  and pull `files/pearl/out/<name>_s<sharpness>.png` (default: twice the picture's size, Sharpness 0 and 100, 0.16
  bits per pixel, kept within the app's 0.01..0.3). The CPU counterpart is
  `PearlFilter.run(picture, W, H, sharpness / 100, net, false, PearlQuality.normalised(bpp))`, the PyTorch one
  `tools/pearl/pearlnet.py`'s `run(net, x, hdr, H, W, bpp, quant=True)` with the Sharpness added as `PearlNet.params` does
  (its `q8` steps are the RGBA8 intermediates and output). The pictures are uploaded top row first, so the grid starts
  at the texture's first row there.

## History: the FSRCNNX Pearl (2026-12-06 to 2026-12-11)

Pearl first ran igv's pretrained FSRCNNX_x2_8-0-4-1 network on the luma. Offline on 30 held-out game screenshots
(stream-degraded with libx265 CRF 23) it had the best luma PSNR of the candidates then (720p → 1080p: FSRCNNX 35.80 dB,
XLSR 35.42, Lanczos 3 35.22, SGSR 2 34.84, SGSR 1 34.63, bilinear 34.22), at 4.3–11.9 ms per frame on the Odin. The
MetalFX study then showed it passing on compression artefacts that the deblocking and the noise gate remove, at a
fraction of the cost.

## Not verified

- A real stream's look and frame pacing on a device, and HDR (ten-bit) streams there: the Odin checks above ran
  headless on 8-bit pictures. The flushes' gain was measured headless; in a stream the frame's other passes share the
  queue [INFERENCE: the same gain, as the frame is issued the same way].
- That every device's SurfaceTexture transform flips rows as the Odin's does; with an unflipped one the deblocking
  follows it (`transform[5]`), with a crop at the top the grid would be off [INFERENCE: decoders crop at the bottom].
- HDR on a device; the PQ measurements are code values at 8 bits, not a ten-bit stream.
- The net was trained with the clarity's local mean taken from the smoothed picture and runs that way; trained and
  measured with one seed.
- The owner's A/B of the learned Pearl at Sharpness 0 and 100 against the iPad's MetalFX mode and Sharpen only with a
  ~20 Mbps PS5 stream, and of `gq1` against `g6r` (blind).
- `gq1` on a device: the bit-rate input from real decode units (hosts with an infinite GOP send rarer I-frames than the
  GOP of 120 frames trained with, so the 30-frame mean reads a little lower and the net sharpens a little more
  [INFERENCE]), and its GPU time (the same passes as `g6r` plus a six-float uniform).
- The 0.3 bpp cap's near-clean numbers are SDR only; PQ at 100/200 Mbps with the cap was not measured. `gq1` was
  trained and measured with one seed; the training footage is YouTube gameplay (local only).

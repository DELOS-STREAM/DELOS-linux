package com.limelight.binding.video;

/**
 * DELOS Pearl's steps around the net (#116, 2026-12-12; docs/PEARL.md "Steps"), measured on the steps bench
 * ({@code build/sr-bench/out/pearl-steps.md}): the CPU reference of the step shaders and the one place their constants
 * are explained. {@code tools/pearl/pearlsteps.py} is the PyTorch ground truth of the same arithmetic; PearlStepsTest
 * checks this class's behaviour and that the shaders carry its constants, {@code tools/pearl/check_glsl.py} the shaders
 * against PyTorch.
 *
 * <ul>
 *     <li>Reuse: a near-empty repeated frame ({@link StreamQp#belowMean}) whose picture did not change shows the
 *     previous Pearl picture again ({@link #PEARL_REUSE_NEAR_EMPTY}; DelosOutput).</li>
 *     <li>CDEF: next to edges, a constrained directional smoothing of the deblock mix ({@link #cdefCodes},
 *     {@link #smooth}) at a strength from the stream's mean quantiser.</li>
 *     <li>Still blend: where the deblocked picture's 4 px means did not change, half of the previous Pearl picture
 *     ({@link #still}).</li>
 *     <li>Detail carry: with DELOS Tide's motion, the previous Pearl picture's finest band where it holds more detail
 *     than the current one ({@link #carry}).</li>
 *     <li>Grain ({@link #grainSmear}, {@link #grain}) and deband ({@link #deband}): implemented, strength 0.</li>
 *     <li>QP gate scaling ({@link #qpScale}): implemented, exponent 0.</li>
 * </ul>
 *
 * <p>The quantiser input is {@link StreamQp#meanQstep} (8-bit code values; 0 while unknown, which turns every
 * quantiser-driven step off): a picture's own Qstep made the CDEF and the deband flicker on repeated frames, the
 * stream's level did not. Values stay in the stream's encoding (SDR gamma, PQ or HLG code values), 0..1, as in
 * {@link PearlFilter}; every picture is read top row first, outside it the edge pixel repeats.
 */
final class PearlSteps {
    /** The decoded picture's RMS error per quantiser step Q: SIGMA_Q_SCALE x Q ^ SIGMA_Q_POWER code values (bench fit). */
    static final float SIGMA_Q_SCALE = 0.4f, SIGMA_Q_POWER = 0.65f;

    /**
     * The deblocking limits and the gate's thresholds scale by clamp((Qstep / meanQstep) ^ PEARL_QP_GATE_EXP, 0.5, 2):
     * off. The bench (exponent 1 and 0.5) flattened texture where the QP was high (smeared share +5..+18 %) and made
     * the pair of a 30-in-60 picture pulse; kept for experiments.
     */
    static final float PEARL_QP_GATE_EXP = 0f;
    static final float QP_SCALE_MIN = 0.5f, QP_SCALE_MAX = 2f;

    /**
     * A near-empty repeated frame shows the previous Pearl picture again, when nothing that changes Pearl's look changed
     * and no sample of the repeat test's grid moved by {@link #REUSE_MAX_CHANGE} or more since the picture Pearl last
     * drew (bench: repeat flicker -80..-90 % on VideoToolbox's repeats, all passes saved on them).
     */
    static final boolean PEARL_REUSE_NEAR_EMPTY = true;
    static final float REUSE_MAX_CHANGE = 16f / 255f;

    /** CDEF's primary strength: CDEF_STRENGTH x sqrt(meanQstep / 16) code values, at most CDEF_MAX. */
    static final float CDEF_STRENGTH = 4f, CDEF_MAX = 15f;
    /** The secondary taps' strength, a share of the primary; AV1's damping. */
    static final float CDEF_SECONDARY = 0.25f, CDEF_DAMPING = 4f;
    /** Mixed in by smoothstep of the pixel's 5x5 luma range from CDEF_EDGE_LO to CDEF_EDGE_HI: next to edges only. */
    static final float CDEF_EDGE_LO = 0.08f, CDEF_EDGE_HI = 0.2f;
    /**
     * The direction block, and the apron around it whose range decides whether the block is near an edge at all (the
     * taps reach 2 px; the GPU reads the range in whole 4 px cells).
     */
    static final int CDEF_BLOCK = 8, CDEF_APRON = 4, CDEF_CELL = 4;
    /** AV1's eight directions, 22.5 degrees apart: the taps at distance 1 and 2 as dy, dx (picture rows down). */
    static final int[][] CDEF_DIRS = {{-1, 1, -2, 2}, {0, 1, -1, 2}, {0, 1, 0, 2}, {0, 1, 1, 2},
            {1, 1, 2, 2}, {1, 0, 2, 1}, {1, 0, 2, 0}, {1, 0, 2, -1}};

    /** The still blend: this much of the previous picture where the change stays below t, t = STILL_T sigma. */
    static final float STILL_BLEND = 0.5f, STILL_T = 0.75f;

    /**
     * The detail carry's weight (only with Tide's motion), its limit per pixel, the coarse bands' agreement threshold
     * (x sigma), and the fade of the history's fine-band energy over the current one's.
     */
    static final float CARRY_WEIGHT = 0.85f, CARRY_LIMIT = 8f / 255f, CARRY_AGREE = 1f;
    static final float CARRY_ENERGY_LO = 1.1f, CARRY_ENERGY_HI = 1.6f, CARRY_FLOOR = 1e-4f;

    /** Smear-targeted grain's amplitude (bench 1.5/255; off: the owner's eyes decide) and its detector's fades. */
    static final float GRAIN_AMPLITUDE = 0f;
    static final float GRAIN_MID_LO = 1.5f / 255f, GRAIN_MID_HI = 5f / 255f;
    static final float GRAIN_RATIO_LO = 0.35f, GRAIN_RATIO_HI = 0.75f;
    static final float GRAIN_EDGE_LO = 0.08f, GRAIN_EDGE_HI = 0.2f;
    static final float GRAIN_Q_MIN = 0.5f, GRAIN_Q_MAX = 1.5f;
    static final float GRAIN_DARK_LO = 0.03f, GRAIN_DARK_HI = 0.15f;
    static final float GRAIN_FLOOR = 1e-4f;
    static final int GRAIN_TILE = 64;

    /**
     * Deband's threshold: DEBAND_K x meanQstep / 16 code values within DEBAND_MIN..DEBAND_MAX (off: bench 3); the taps'
     * radius (8..16 px, then half) and the dither (+-0.5 code values), both a fixed pattern.
     */
    static final float DEBAND_K = 0f, DEBAND_MIN = 1f, DEBAND_MAX = 4f;
    static final float DEBAND_RADIUS = 8f, DEBAND_DITHER = 0.5f / 255f;

    private PearlSteps() {}

    // ---------------------------------------------------------------- per frame

    /** The error a quantiser step stands for, in code values 0..1; 0 while the stream's quantiser is unknown. */
    static float sigma(float meanQstep) {
        return meanQstep > 0f ? SIGMA_Q_SCALE * (float) Math.pow(meanQstep, SIGMA_Q_POWER) / 255f : 0f;
    }

    /** The per-frame scale of the deblocking limits and the gate ({@link #PEARL_QP_GATE_EXP}); 1 when off or unknown. */
    static float qpScale(float qstep, float meanQstep, float exponent) {
        if (exponent == 0f || qstep <= 0f || meanQstep <= 0f) return 1f;
        return Math.max(QP_SCALE_MIN, Math.min(QP_SCALE_MAX, (float) Math.pow(qstep / meanQstep, exponent)));
    }

    /** CDEF's primary strength in 8-bit code values at {@code k} ({@link #CDEF_STRENGTH}); 0: off. */
    static float cdefStrength(float meanQstep, float k) {
        return meanQstep > 0f ? Math.max(0f, Math.min(CDEF_MAX, k * (float) Math.sqrt(meanQstep / 16f))) : 0f;
    }

    /** Deband's threshold in code values 0..1 at {@code k} ({@link #DEBAND_K}); 0: off. */
    static float debandThreshold(float meanQstep, float k) {
        return k > 0f && meanQstep > 0f ? Math.max(DEBAND_MIN, Math.min(DEBAND_MAX, k * meanQstep / 16f)) / 255f : 0f;
    }

    /** The grain detector's quantiser term. */
    static float grainQ(float meanQstep) {
        return meanQstep > 0f ? Math.max(GRAIN_Q_MIN, Math.min(GRAIN_Q_MAX, meanQstep / 16f)) : GRAIN_Q_MIN;
    }

    /** GLSL's smoothstep. */
    static float smoothstep(float a, float b, float v) {
        float t = Math.max(0f, Math.min(1f, (v - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }

    // ---------------------------------------------------------------- the fixed patterns

    /** The steps' integer hash of a position and a salt (deband, grain): the same in the shaders and PyTorch. */
    static int hash(int x, int y, int salt) {
        int h = (x * 0x8DA6B343) ^ (y * 0xD8163841) ^ (salt * 0xCB1AB31F);
        h ^= h >>> 16;
        h *= 0x7FEB352D;
        h ^= h >>> 15;
        h *= 0x846CA68B;
        return h ^ (h >>> 16);
    }

    /** 0..1 (below 1) of a hash: its top 24 bits. */
    static float unit(int hash) { return (hash >>> 8) / 16777216f; }

    // ---------------------------------------------------------------- CDEF

    /**
     * Per 8x8 block of the deblock mix {@code x1} (from the picture's top left, the last ones partial; ceil(w / 8) x
     * ceil(h / 8), row by row): 0 where the block with a 4 px apron spans less than {@link #CDEF_EDGE_LO} of luma (no
     * pixel there can mix the filter in), else 1 + the block's direction ({@link #cdefDirection} of the block with the
     * apron's inner 2 px).
     */
    static int[] cdefCodes(PearlFilter.Picture x1) {
        int wb = (x1.width + CDEF_BLOCK - 1) / CDEF_BLOCK, hb = (x1.height + CDEF_BLOCK - 1) / CDEF_BLOCK;
        int[] codes = new int[wb * hb];
        int span = CDEF_BLOCK + 2 * CDEF_APRON;
        float[] window = new float[span * span];
        for (int by = 0; by < hb; by++)
            for (int bx = 0; bx < wb; bx++) {
                float lo = 1e9f, hi = -1e9f;
                for (int j = 0; j < span; j++)
                    for (int i = 0; i < span; i++) {
                        float l = x1.luma(bx * CDEF_BLOCK - CDEF_APRON + i, by * CDEF_BLOCK - CDEF_APRON + j);
                        window[j * span + i] = l;
                        lo = Math.min(lo, l);
                        hi = Math.max(hi, l);
                    }
                if (hi - lo >= CDEF_EDGE_LO) codes[by * wb + bx] = 1 + cdefDirection(window, span);
            }
        return codes;
    }

    /**
     * The direction (0..7, {@link #CDEF_DIRS}) of an 8x8 block, from a window of lumas ({@code span} square, row by row)
     * with the block in its middle: the lines along the block's structure. The block's structure tensor (sums of gx^2,
     * gy^2 and gx gy of each pixel's gradient at its upper left corner, from the 2x2 there) gives, in doubled angles,
     * the gradient's dominant orientation D = (Jxx - Jyy, 2 Jxy); the lines run across it, so the direction whose
     * doubled-angle vector lies closest to -D wins (the first on a tie: direction 0 on a flat block). A GPU pass does
     * this without the arrays of AV1's line-sum search, which cost the Mac's GPU 1.3 ms at 1080p; on the steps bench
     * the direction hardly mattered (the bench's search fell back to direction 0 everywhere and removed as much
     * ringing).
     */
    static int cdefDirection(float[] window, int span) {
        int o = (span - CDEF_BLOCK) / 2;
        float xx = 0f, yy = 0f, xy = 0f;
        for (int j = o; j < o + CDEF_BLOCK; j++)
            for (int i = o; i < o + CDEF_BLOCK; i++) {
                // The gradient at the pixel's upper left corner, from the 2x2 around it (x and y at the same place)
                float l = window[j * span + i], left = window[j * span + i - 1], up = window[(j - 1) * span + i];
                float diagonal = window[(j - 1) * span + i - 1];
                float gx = (l + up - left - diagonal) / 2f, gy = (l + left - up - diagonal) / 2f;
                xx += gx * gx;
                yy += gy * gy;
                xy += gx * gy;
            }
        float best = -Float.MAX_VALUE;
        int direction = 0;
        for (int k = 0; k < CDEF_DIRS.length; k++) {
            float dy = CDEF_DIRS[k][2], dx = CDEF_DIRS[k][3], n = dx * dx + dy * dy;
            float score = -((xx - yy) * (dx * dx - dy * dy) / n + 2f * xy * (2f * dx * dy) / n);
            if (score > best) {
                best = score;
                direction = k;
            }
        }
        return direction;
    }

    /** AV1's constrain in 8-bit code values: a difference {@code d} kept while small, faded out above strength {@code s}. */
    static float constrain(float d, float s) {
        if (s <= 0f) return 0f;
        float shift = Math.max(0f, CDEF_DAMPING - Math.getExponent(Math.max(s, 1f)));
        float a = Math.abs(d);
        return Math.signum(d) * Math.min(a, Math.max(0f, s - a / (float) Math.pow(2, shift)));
    }

    /**
     * The smoothing pass with the CDEF: each pixel of a flagged block filtered along the block's direction (primary taps
     * at distance 1 and 2, weights 4 and 2 of 16, at {@code strength}; secondary taps along the directions 45 degrees
     * either side, weights 2 and 1, at {@link #CDEF_SECONDARY} of it; each tap's difference constrained, the result
     * kept within the taps' range, per channel in 8-bit units) and mixed in by smoothstep of the luma range of the pixel
     * and its taps (all within its 5x5: the bench's 5x5 range, at half the reads); then
     * the net's 3x3 blur of {@code x1} by the smoothing map {@code m} ({@link PearlFilter#smooth}).
     */
    static PearlFilter.Picture smooth(PearlFilter.Picture x1, int[] codes, float strength, float[] m) {
        int w = x1.width, h = x1.height, wb = (w + CDEF_BLOCK - 1) / CDEF_BLOCK;
        PearlFilter.Picture out = new PearlFilter.Picture(w, h);
        float[] centre = new float[3];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int code = codes == null || strength <= 0f ? 0 : codes[(y / CDEF_BLOCK) * wb + x / CDEF_BLOCK];
                for (int c = 0; c < 3; c++) centre[c] = x1.at(c, x, y);
                if (code > 0) cdefPixel(x1, x, y, code - 1, strength, centre);
                for (int c = 0; c < 3; c++) {
                    float blur = 0f;
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++)
                            blur += x1.at(c, x + dx, y + dy) * (2 - Math.abs(dx)) * (2 - Math.abs(dy));
                    out.set(c, x, y, centre[c] + m[y * w + x] * (blur / 16f - centre[c]));
                }
            }
        return out;
    }

    /** One pixel's CDEF, mixed in by the luma range of the pixel and its twelve taps, into {@code rgb}. */
    private static void cdefPixel(PearlFilter.Picture x1, int x, int y, int k, float strength, float[] rgb) {
        int[] dirs = {k, k, (k + 2) % 8, (k + 2) % 8, (k + 6) % 8, (k + 6) % 8};
        int[] weights = {4, 2, 2, 1, 2, 1};
        float lo = x1.luma(x, y), hi = lo;
        for (int t = 0; t < dirs.length; t++) {
            int dy = CDEF_DIRS[dirs[t]][(t & 1) * 2], dx = CDEF_DIRS[dirs[t]][(t & 1) * 2 + 1];
            for (int sign = 1; sign >= -1; sign -= 2) {
                float l = x1.luma(x + sign * dx, y + sign * dy);
                lo = Math.min(lo, l);
                hi = Math.max(hi, l);
            }
        }
        float mix = smoothstep(CDEF_EDGE_LO, CDEF_EDGE_HI, hi - lo);
        if (mix <= 0f) return;
        float secondary = strength * CDEF_SECONDARY;
        for (int c = 0; c < 3; c++) {
            float e = x1.at(c, x, y) * 255f, sum = 0f, min = e, max = e;
            for (int t = 0; t < dirs.length; t++) {
                int dy = CDEF_DIRS[dirs[t]][(t & 1) * 2], dx = CDEF_DIRS[dirs[t]][(t & 1) * 2 + 1];
                float s = t < 2 ? strength : secondary;
                for (int sign = 1; sign >= -1; sign -= 2) {
                    float v = x1.at(c, x + sign * dx, y + sign * dy) * 255f;
                    sum += weights[t] * constrain(v - e, s);
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
            }
            float filtered = Math.max(min, Math.min(max, e + sum / 16f)) / 255f;
            rgb[c] += (filtered - rgb[c]) * mix;
        }
    }

    // ---------------------------------------------------------------- still blend

    /**
     * The change map at the 4 px means' size: per texel the largest |now - before| of the deblocked picture's means
     * ({@link PearlFilter.Mip} level 2) over its 3x3 (the edge repeated).
     */
    static float[] change(PearlFilter.Mip now, PearlFilter.Mip before) {
        int w = now.width, h = now.height;
        float[] out = new float[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                float most = 0f;
                for (int j = -1; j <= 1; j++)
                    for (int i = -1; i <= 1; i++) {
                        int k = Math.max(0, Math.min(h - 1, y + j)) * w + Math.max(0, Math.min(w - 1, x + i));
                        most = Math.max(most, Math.abs(now.luma[k] - before.luma[k]));
                    }
                out[y * w + x] = most;
            }
        return out;
    }

    /**
     * {@code xd} blended towards the previous Pearl picture {@code prev} by {@code blend} where the change map
     * ({@code cw} x {@code ch}, read bilinearly at the pixel's centre) stays below t, fading out up to 2t,
     * t = {@link #STILL_T} x {@link #sigma}.
     */
    static PearlFilter.Picture still(PearlFilter.Picture xd, PearlFilter.Picture prev, float[] change, int cw, int ch,
                                     float meanQstep, float blend) {
        float t = STILL_T * sigma(meanQstep);
        if (blend <= 0f || t <= 0f) return xd;
        PearlFilter.Picture out = new PearlFilter.Picture(xd.width, xd.height);
        for (int y = 0; y < xd.height; y++)
            for (int x = 0; x < xd.width; x++) {
                float d = PearlFilter.bilinear(change, cw, ch, (x + 0.5f) / xd.width, (y + 0.5f) / xd.height);
                float s = blend * (1f - smoothstep(t, 2f * t, d));
                for (int c = 0; c < 3; c++) out.set(c, x, y, xd.at(c, x, y) + s * (prev.at(c, x, y) - xd.at(c, x, y)));
            }
        return out;
    }

    // ---------------------------------------------------------------- detail carry

    /**
     * The detail carry: per pixel the previous Pearl picture's fine band at the pixel moved by its integer motion
     * ({@code vx}, {@code vy}: where the pixel's content was in {@code prev}, stream px), where it holds more detail
     * than the current picture's ({@code energy}: its 3x3's mean |luma - the 1 2 1 blur| over the current one's), the
     * coarse bands (the 1 2 1 blurs) agree within {@link #CARRY_AGREE} x sigma, and the noise gate ({@code gate}, the
     * detail pass's) is open; added to R, G and B, at most {@link #CARRY_LIMIT}.
     */
    static PearlFilter.Picture carry(PearlFilter.Picture xd, float[] gate, PearlFilter.Picture prev, int[] vx, int[] vy,
                                     float meanQstep, float weight) {
        float t = CARRY_AGREE * sigma(meanQstep);
        if (weight <= 0f || t <= 0f) return xd;
        int w = xd.width, h = xd.height;
        PearlFilter.Picture out = new PearlFilter.Picture(w, h);
        float[] cur = new float[3], before = new float[3];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                band(xd, x, y, cur);
                band(prev, x + vx[i], y + vy[i], before);
                float agree = 1f - smoothstep(t, 3f * t, Math.abs(cur[0] - before[0]));
                float energy = smoothstep(CARRY_ENERGY_LO, CARRY_ENERGY_HI, before[2] / (cur[2] + CARRY_FLOOR));
                float dl = Math.max(-CARRY_LIMIT, Math.min(CARRY_LIMIT, weight * agree * energy * gate[i] * (before[1] - cur[1])));
                for (int c = 0; c < 3; c++) out.set(c, x, y, Math.max(0f, Math.min(1f, xd.at(c, x, y) + dl)));
            }
        return out;
    }

    /** The 3x3 around (x, y), each read clamped: the 1 2 1 blur G, the fine band (centre - G), the mean |luma - G|. */
    private static void band(PearlFilter.Picture p, int x, int y, float[] out) {
        float[] v = new float[9];
        float g = 0f;
        for (int j = 0; j < 3; j++)
            for (int i = 0; i < 3; i++) {
                v[j * 3 + i] = p.luma(x + i - 1, y + j - 1);
                g += v[j * 3 + i] * (2 - Math.abs(i - 1)) * (2 - Math.abs(j - 1)) / 16f;
            }
        float e = 0f;
        for (float l : v) e += Math.abs(l - g);
        out[0] = g;
        out[1] = v[4] - g;
        out[2] = e / 9f;
    }

    // ---------------------------------------------------------------- deband

    /**
     * Deband of one pixel of {@code in} into {@code rgb}: two rounds of four taps at the pixel's fixed random angle
     * (radius 8..16 px, then half), read bilinearly; where every tap stays within {@code threshold} of the value so far
     * (per channel), the value becomes their mean; where the last round did and changed it (not on a perfectly flat
     * area: black stays black), the pixel's fixed dither is added.
     */
    static void deband(PearlFilter.Picture in, int x, int y, float threshold, float[] rgb) {
        for (int c = 0; c < 3; c++) rgb[c] = in.at(c, x, y);
        boolean moved = false;
        float[][] taps = new float[4][3];
        for (int round = 0; round < 2; round++) {
            float a = unit(hash(x, y, 2 * round + 1)) * (float) (2 * Math.PI);
            float r = (DEBAND_RADIUS + DEBAND_RADIUS * unit(hash(x, y, 2 * round + 2))) / (1 << round);
            float dx = r * (float) Math.cos(a), dy = r * (float) Math.sin(a);
            float[][] offsets = {{dx, dy}, {-dx, -dy}, {-dy, dx}, {dy, -dx}};
            float most = 0f;
            for (int t = 0; t < 4; t++)
                for (int c = 0; c < 3; c++) {
                    taps[t][c] = sample(in, c, x + offsets[t][0], y + offsets[t][1]);
                    most = Math.max(most, Math.abs(taps[t][c] - rgb[c]));
                }
            boolean ok = most < threshold;
            moved = ok && most > 0f;
            if (ok) for (int c = 0; c < 3; c++) rgb[c] = (taps[0][c] + taps[1][c] + taps[2][c] + taps[3][c]) / 4f;
        }
        if (moved) {
            float dither = (unit(hash(x, y, 5)) - unit(hash(x, y, 6))) * DEBAND_DITHER;
            for (int c = 0; c < 3; c++) rgb[c] += dither;
        }
    }

    /** A bilinear read of channel {@code c} at picture position (px, py) (pixel centres on integers), the edge repeated. */
    static float sample(PearlFilter.Picture p, int c, float px, float py) {
        int x = (int) Math.floor(px), y = (int) Math.floor(py);
        float ax = px - x, ay = py - y;
        float top = p.at(c, x, y) + (p.at(c, x + 1, y) - p.at(c, x, y)) * ax;
        float bottom = p.at(c, x, y + 1) + (p.at(c, x + 1, y + 1) - p.at(c, x, y + 1)) * ax;
        return top + (bottom - top) * ay;
    }

    // ---------------------------------------------------------------- grain

    /**
     * The smear map at half the stream's size (rounded up): per half-size pixel, from the 2x2 blocks of the final
     * picture's luma (mean m, mean |y - m|, range) over its 3x3: mid-sized structure (the mean |m - their mean|)
     * without a matching fine band (the mean of the blocks' |y - m|), away from edges (the 3x3's luma span), times the
     * quantiser term ({@link #grainQ}).
     */
    static float[] grainSmear(PearlFilter.Picture in, float meanQstep) {
        int hw = (in.width + 1) / 2, hh = (in.height + 1) / 2;
        float[] mean = new float[hw * hh], fine = new float[hw * hh], range = new float[hw * hh];
        for (int y = 0; y < hh; y++)
            for (int x = 0; x < hw; x++) {
                float a = in.luma(2 * x, 2 * y), b = in.luma(2 * x + 1, 2 * y), c = in.luma(2 * x, 2 * y + 1),
                        d = in.luma(2 * x + 1, 2 * y + 1);
                float m = (a + b + c + d) / 4f;
                int i = y * hw + x;
                mean[i] = m;
                fine[i] = (Math.abs(a - m) + Math.abs(b - m) + Math.abs(c - m) + Math.abs(d - m)) / 4f;
                range[i] = Math.max(Math.max(a, b), Math.max(c, d)) - Math.min(Math.min(a, b), Math.min(c, d));
            }
        float q = grainQ(meanQstep);
        float[] smear = new float[hw * hh];
        for (int y = 0; y < hh; y++)
            for (int x = 0; x < hw; x++) {
                float sum = 0f, f = 0f, lo = 1e9f, hi = -1e9f;
                for (int j = -1; j <= 1; j++)
                    for (int i = -1; i <= 1; i++) {
                        int k = Math.max(0, Math.min(hh - 1, y + j)) * hw + Math.max(0, Math.min(hw - 1, x + i));
                        sum += mean[k];
                        f += fine[k];
                        lo = Math.min(lo, mean[k] - range[k] / 2f);
                        hi = Math.max(hi, mean[k] + range[k] / 2f);
                    }
                float b = sum / 9f, mid = 0f;
                for (int j = -1; j <= 1; j++)
                    for (int i = -1; i <= 1; i++)
                        mid += Math.abs(mean[Math.max(0, Math.min(hh - 1, y + j)) * hw + Math.max(0, Math.min(hw - 1, x + i))] - b);
                mid /= 9f;
                smear[y * hw + x] = smoothstep(GRAIN_MID_LO, GRAIN_MID_HI, mid)
                        * (1f - smoothstep(GRAIN_RATIO_LO, GRAIN_RATIO_HI, f / 9f / (mid + GRAIN_FLOOR)))
                        * (1f - smoothstep(GRAIN_EDGE_LO, GRAIN_EDGE_HI, hi - lo)) * q;
            }
        return smear;
    }

    /**
     * The grain tile ({@link #GRAIN_TILE} square, row by row): white noise (Box-Muller of the hash) minus its 1 2 1 blur,
     * wrapping round, scaled to unit RMS: blue-ish, no flat-area blotches.
     */
    static float[] grainTile() {
        int n = GRAIN_TILE;
        float[] white = new float[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                float u1 = ((hash(x, y, 11) >>> 8) + 1f) / 16777217f, u2 = unit(hash(x, y, 12));
                white[y * n + x] = (float) (Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2));
            }
        float[] tile = new float[n * n];
        double energy = 0.0;
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                float blur = 0f;
                for (int j = -1; j <= 1; j++)
                    for (int i = -1; i <= 1; i++)
                        blur += white[((y + j + n) % n) * n + (x + i + n) % n] * (2 - Math.abs(i)) * (2 - Math.abs(j)) / 16f;
                tile[y * n + x] = white[y * n + x] - blur;
                energy += tile[y * n + x] * tile[y * n + x];
            }
        float scale = (float) (1.0 / Math.sqrt(energy / (n * n)));
        for (int i = 0; i < tile.length; i++) tile[i] *= scale;
        return tile;
    }

    /** The tile's offset (x, y) for Pearl's picture number {@code picture}: a new place every picture. */
    static int[] grainOffset(int picture) {
        return new int[]{hash(picture, picture, 13) & (GRAIN_TILE - 1), hash(picture, picture, 14) & (GRAIN_TILE - 1)};
    }

    /**
     * The grain at the output size: {@code amplitude} x the smear map ({@code hw} x {@code hh}, read bilinearly) x a
     * fade-in from dark (smoothstep of the pixel's luma) x the tile at the picture's offset, added to R, G and B.
     */
    static PearlFilter.Picture grain(PearlFilter.Picture out, float[] smear, int hw, int hh, float amplitude, int picture) {
        if (amplitude <= 0f) return out;
        float[] tile = grainTile();
        int[] offset = grainOffset(picture);
        PearlFilter.Picture result = new PearlFilter.Picture(out.width, out.height);
        for (int y = 0; y < out.height; y++)
            for (int x = 0; x < out.width; x++) {
                float s = PearlFilter.bilinear(smear, hw, hh, (x + 0.5f) / out.width, (y + 0.5f) / out.height);
                float n = tile[((y + offset[1]) & (GRAIN_TILE - 1)) * GRAIN_TILE + ((x + offset[0]) & (GRAIN_TILE - 1))];
                float g = amplitude * s * smoothstep(GRAIN_DARK_LO, GRAIN_DARK_HI, out.luma(x, y)) * n;
                for (int c = 0; c < 3; c++) result.set(c, x, y, Math.max(0f, Math.min(1f, out.at(c, x, y) + g)));
            }
        return result;
    }

    // ---------------------------------------------------------------- the whole picture

    /** What Pearl keeps from one picture to the next: its stream-size result and the deblocked picture's 4 px means. */
    static final class History {
        PearlFilter.Picture last;
        PearlFilter.Mip mean;
    }

    /** The steps' strengths: the constants in the app; the tests and checks vary them. */
    static final class Tuning {
        float cdef = CDEF_STRENGTH, still = STILL_BLEND, carry = CARRY_WEIGHT, grain = GRAIN_AMPLITUDE, deband = DEBAND_K,
                qpGateExp = PEARL_QP_GATE_EXP;
    }

    /**
     * One picture of DELOS Pearl with its steps, as Pearl.render draws it: the stream picture at the net's inputs and
     * strength (as {@link PearlFilter#run}), the stream's {@code meanQstep} and this picture's {@code qstep}; with the
     * previous picture's {@code history} (updated) and, for the carry, each pixel's integer motion {@code vx},
     * {@code vy} (null: no carry). {@code picture}: Pearl's picture number (the grain's offset).
     */
    static PearlFilter.Picture frame(PearlFilter.Picture stream, int outWidth, int outHeight, float sharpness,
                                     float strength, NacreNet net, boolean hdr, float qn, float meanQstep, float qstep,
                                     History history, int[] vx, int[] vy, int picture, Tuning tuning) {
        int w = stream.width, h = stream.height;
        float scale = qpScale(qstep, meanQstep, tuning.qpGateExp);
        PearlFilter.Picture deblocked = PearlFilter.deblock(stream, scale);
        float[][] z = net.heads(NacreNet.features(deblocked, hdr), NacreNet.half(w), NacreNet.half(h), qn,
                NacreNet.sn(outHeight, h), NacreNet.on(outHeight));
        PearlFilter.Params p = NacreNet.params(z, w, h, sharpness, strength);
        PearlFilter.Picture x1 = PearlFilter.mix(stream, deblocked, p);
        float cdef = cdefStrength(meanQstep, tuning.cdef);
        PearlFilter.Picture smoothed = smooth(x1, cdef > 0f ? cdefCodes(x1) : null, cdef, p.smooth);
        float[] gate = new float[w * h];
        PearlFilter.Picture xd = PearlFilter.detail(smoothed, p, scale, debandThreshold(meanQstep, tuning.deband), gate);
        PearlFilter.Mip mean = PearlFilter.Mip.of(deblocked, PearlFilter.CLARITY_LEVEL);
        if (history.last != null)
            xd = still(xd, history.last, change(mean, history.mean), mean.width, mean.height, meanQstep, tuning.still);
        if (vx != null && history.last != null) xd = carry(xd, gate, history.last, vx, vy, meanQstep, tuning.carry);
        history.last = xd;
        history.mean = mean;
        PearlFilter.Picture out = PearlFilter.upscale(xd, outWidth, outHeight);
        if (tuning.grain > 0f)
            out = grain(out, grainSmear(xd, meanQstep), (w + 1) / 2, (h + 1) / 2, tuning.grain, picture);
        return out;
    }
}

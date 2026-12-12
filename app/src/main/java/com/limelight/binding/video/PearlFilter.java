package com.limelight.binding.video;

/**
 * DELOS Pearl's steps as plain arithmetic (#116, owner 2026-12-11): the CPU reference of the GLES passes
 * {@code assets/delos/pearl_deblock.frag}, {@code pearl_smooth.frag}, {@code pearl_detail.frag} and
 * {@code pearl_upscale.frag} that {@link Pearl} runs, and the one place their constants are explained. Keep the shaders
 * and this class in step: PearlFilterTest checks that they carry the same constants. {@link NacreNet} is the reference
 * of the net passes that pick the steps' strengths per pixel ({@link Params}).
 *
 * <p>The upscale follows the published idea of FidelityFX Super Resolution 1's edge-adaptive upscale, which the local
 * MetalFX study of 2026-12-11 measured to be what MetalFX Spatial runs. Before it, at the stream's size: a light
 * deblocking of the decoder's 8 px block grid, mixed in as strongly as the net picks; a light 3x3 smoothing where the
 * net picks it; then the detail step: a contrast-adaptive sharpen and a clarity lift of mid-sized local contrast, both
 * behind a noise gate that leaves areas of very low contrast (noise, banding steps, mosquito) alone, and the net's own
 * small luma correction. Sharpening at the stream's size lifts the stream's own finest detail; a sharpen after the
 * upscale works on frequencies the enlarged picture hardly has (clarity study, 2026-12-11). The code is our own.
 *
 * <p>All values stay in the stream's encoding (SDR gamma, or the PQ/HLG code values of HDR video), 0..1, per colour
 * channel, as every presentation filter of the app does; the thresholds are code-value steps.
 */
final class PearlFilter {
    /** The decoder's block grid: borders between columns (rows) 8k-1 and 8k, counted from the picture's left (top). */
    static final int BLOCK = 8;
    /** A luma step across a block border at least this large is a real edge and stays. */
    static final float BLOCK_STEP = 0.06f;
    /** Both sides of a border must be smoother than this between the border pixel and the next one. */
    static final float BLOCK_FLAT = 0.012f;
    /** The most a border pixel moves towards the other side. */
    static final float BLOCK_SHIFT = 0.03f;

    /** Below this luma range of the five-pixel cross the detail step changes nothing ... */
    static final float GATE_LOW = 1f / 255f;
    /** ... above this it works in full; in between it fades in smoothly. */
    static final float GATE_HIGH = 6f / 255f;

    /** The upscale's kernel: its second lobe's term at no edge (reach sqrt 2) and on a clear edge (reach ~2.2). */
    static final float LOBE_FLAT = 0.5f;
    static final float LOBE_EDGE = 0.21f;
    /** The window term of the kernel, zero at distance 1 and 2: 25/16 (0.4 r^2 - 1)^2 - 9/16. */
    static final float WINDOW = 0.4f;
    /** A gradient shorter than this (squared) has no direction: the kernel stays round. */
    static final float DIRECTION_FLOOR = 1f / 32768f;
    /** Keeps the edge-length ratios finite where their divisor is 0 (the numerator is then 0 too). */
    static final float RATIO_FLOOR = 1e-6f;

    /** The clarity's local mean: this mip level of the smoothed picture (2x2 box averages, twice: a 4 px footprint). */
    static final int CLARITY_LEVEL = 2;
    /**
     * The clarity's soft limit: a luma difference d from the local mean lifts by amount x d / (1 + |d| / knee), linear
     * for texture, never more than amount x knee (at most 0.027 at Sharpness 100) on strong edges and HUD outlines.
     */
    static final float CLARITY_KNEE = 0.06f;

    /** BT.709 luma: what the deblocking and the noise gate judge. */
    static final float[] LUMA = {0.2126f, 0.7152f, 0.0722f};

    /** The twelve source pixels of the upscale around the 2x2 quad (0,0)..(1,1) the target position falls in. */
    static final int[][] TAPS = {{0, -1}, {1, -1}, {-1, 0}, {0, 0}, {1, 0}, {2, 0},
            {-1, 1}, {0, 1}, {1, 1}, {2, 1}, {0, 2}, {1, 2}};

    private PearlFilter() {}

    /** A picture of three colour planes, row by row from its top row. Reads outside it repeat the nearest edge pixel. */
    static final class Picture {
        final int width, height;
        final float[][] planes;

        Picture(int width, int height) {
            this.width = width;
            this.height = height;
            planes = new float[3][width * height];
        }

        float at(int channel, int x, int y) {
            x = Math.max(0, Math.min(width - 1, x));
            y = Math.max(0, Math.min(height - 1, y));
            return planes[channel][y * width + x];
        }

        void set(int channel, int x, int y, float value) { planes[channel][y * width + x] = value; }

        float luma(int x, int y) { return at(0, x, y) * LUMA[0] + at(1, x, y) * LUMA[1] + at(2, x, y) * LUMA[2]; }

        Picture copy() {
            Picture copy = new Picture(width, height);
            for (int c = 0; c < 3; c++) System.arraycopy(planes[c], 0, copy.planes[c], 0, planes[c].length);
            return copy;
        }
    }

    /**
     * Hermite fade from 0 to 1 between the gate's thresholds scaled by {@code scale} (the net's gate map), as GLSL's
     * smoothstep.
     */
    static float gate(float lumaRange, float scale) {
        float low = GATE_LOW * scale, high = GATE_HIGH * scale;
        float t = Math.max(0f, Math.min(1f, (lumaRange - low) / (high - low)));
        return t * t * (3f - 2f * t);
    }

    /**
     * Pearl's parameters at every stream pixel ({@link NacreNet#params} makes them from the net): how much of the
     * deblocking is mixed in (0..2, 1 = as {@link #deblock} has it), how much of the 3x3 smoothing (0..1), the sharpen's
     * strength, the noise gate's scale, the clarity amount, and the residual added to the result (null: none).
     */
    static final class Params {
        final int width, height;
        final float[] deblock, smooth, detail, gate, clarity, residual;

        Params(int width, int height, boolean withResidual) {
            this.width = width;
            this.height = height;
            int n = width * height;
            deblock = new float[n];
            smooth = new float[n];
            detail = new float[n];
            gate = new float[n];
            clarity = new float[n];
            residual = withResidual ? new float[n] : null;
        }

        /** The same parameters everywhere: full deblocking, no smoothing, the gate as its thresholds say, no residual. */
        static Params constant(int width, int height, float detail, float clarity) {
            Params p = new Params(width, height, false);
            java.util.Arrays.fill(p.deblock, 1f);
            java.util.Arrays.fill(p.detail, detail);
            java.util.Arrays.fill(p.gate, 1f);
            java.util.Arrays.fill(p.clarity, clarity);
            return p;
        }
    }

    // ---------------------------------------------------------------- step 1: deblocking, at the stream's size

    /**
     * Smooths the decoder's block borders: first every vertical border, then every horizontal one on that result. A
     * border is touched only where its luma step is small and both sides are flat (a block edge on smooth content, not
     * a real edge or texture); its two pixels then move towards each other by the H.264 in-loop filter's estimate of
     * the step, (4 (q0 - p0) + (p1 - q1)) / 8, at most {@link #BLOCK_SHIFT}. Luma decides, the three channels move.
     */
    static Picture deblock(Picture in) { return deblock(in, 1f); }

    /** {@link #deblock} with its three limits scaled by {@code scale} (PearlSteps.qpScale; 1 in the app). */
    static Picture deblock(Picture in, float scale) {
        Picture across = in.copy();
        for (int y = 0; y < in.height; y++)
            for (int border = BLOCK; border <= in.width - 2; border += BLOCK) smoothBorder(in, across, border, y, 1, 0, scale);
        Picture out = across.copy();
        for (int x = 0; x < in.width; x++)
            for (int border = BLOCK; border <= in.height - 2; border += BLOCK) smoothBorder(across, out, x, border, 0, 1, scale);
        return out;
    }

    /** One border: q0 at (x, y), p0 one step of (dx, dy) before it, p1 and q1 the next pixels out. */
    private static void smoothBorder(Picture src, Picture dst, int x, int y, int dx, int dy, float scale) {
        float lp1 = src.luma(x - 2 * dx, y - 2 * dy), lp0 = src.luma(x - dx, y - dy);
        float lq0 = src.luma(x, y), lq1 = src.luma(x + dx, y + dy);
        float step = BLOCK_STEP * scale, flat = BLOCK_FLAT * scale, most = BLOCK_SHIFT * scale;
        if (!(Math.abs(lp0 - lq0) < step && Math.abs(lp1 - lp0) < flat && Math.abs(lq1 - lq0) < flat))
            return;
        for (int c = 0; c < 3; c++) {
            float p1 = src.at(c, x - 2 * dx, y - 2 * dy), p0 = src.at(c, x - dx, y - dy);
            float q0 = src.at(c, x, y), q1 = src.at(c, x + dx, y + dy);
            float shift = Math.max(-most, Math.min(most, ((q0 - p0) * 4f + (p1 - q1)) / 8f));
            dst.set(c, x - dx, y - dy, p0 + shift);
            dst.set(c, x, y, q0 - shift);
        }
    }

    // ---------------------------------------------------------------- step 2: smoothing, at the stream's size

    /**
     * The deblocked picture mixed into the stream picture by the deblock map (x1 = stream + deblock (deblocked - stream)),
     * then a 3x3 blur (1 2 1 by 1 2 1, the edge repeated) of x1 mixed in by the smoothing map ({@link PearlSteps#smooth}
     * without its CDEF).
     */
    static Picture smooth(Picture stream, Picture deblocked, Params p) {
        return PearlSteps.smooth(mix(stream, deblocked, p), null, 0f, p.smooth);
    }

    /** The deblocked picture mixed into the stream picture by the deblock map: the deblock mix pass. */
    static Picture mix(Picture stream, Picture deblocked, Params p) {
        Picture mixed = new Picture(stream.width, stream.height);
        for (int c = 0; c < 3; c++)
            for (int i = 0; i < mixed.planes[c].length; i++)
                mixed.planes[c][i] = stream.planes[c][i] + p.deblock[i] * (deblocked.planes[c][i] - stream.planes[c][i]);
        return mixed;
    }

    // ---------------------------------------------------------------- step 3: detail, at the stream's size

    /**
     * Sharpen only's contrast-adaptive filter for one channel ({@link SharpenOnly#channel}), at a strength that may go
     * past Sharpen only's 1 (peak lobe 0.2 x sqrt strength), up to {@link NacreNet#DETAIL_MAX}.
     */
    static float sharpen(float e, float up, float left, float right, float down, float strength) {
        float mn = Math.min(Math.min(Math.min(left, e), Math.min(right, up)), down);
        float mx = Math.max(Math.max(Math.max(left, e), Math.max(right, up)), down);
        float w = -SharpenOnly.amplitude(mn, mx) * SharpenOnly.MAX_PEAK * (float) Math.sqrt(strength);
        return Math.max(0f, Math.min(1f, ((up + left + right + down) * w + e) / (1f + 4f * w)));
    }

    /**
     * Every pixel of the smoothed picture: the sharpen at the pixel's strength, then the clarity lift of its luma against
     * the local mean ({@link #clarityLift}, added to R, G and B alike), both faded in by the noise gate of the pixel's
     * cross at the pixel's gate scale, then the residual added to R, G and B; clamped to 0..1.
     */
    static Picture detail(Picture in, Params p) { return detail(in, p, 1f, 0f, null); }

    /**
     * {@link #detail} with the gate's thresholds scaled by {@code gateScale} (PearlSteps.qpScale), the gate's shut
     * share starting from the debanded pixel ({@link PearlSteps#deband} at {@code debandThreshold}; 0: none), and each
     * pixel's gate written to {@code gateOut} (null: not kept) for the detail carry.
     */
    static Picture detail(Picture in, Params p, float gateScale, float debandThreshold, float[] gateOut) {
        Mip mean = Mip.of(in, CLARITY_LEVEL);
        Picture out = new Picture(in.width, in.height);
        float[] rgb = new float[3], base = new float[3];
        for (int y = 0; y < in.height; y++) {
            for (int x = 0; x < in.width; x++) {
                int i = y * in.width + x;
                float g = gate(crossLumaRange(in, x, y), p.gate[i] * gateScale);
                if (gateOut != null) gateOut[i] = g;
                if (debandThreshold > 0f) PearlSteps.deband(in, x, y, debandThreshold, base);
                else for (int c = 0; c < 3; c++) base[c] = in.at(c, x, y);
                for (int c = 0; c < 3; c++) {
                    float e = in.at(c, x, y);
                    float cas = sharpen(e, in.at(c, x, y - 1), in.at(c, x - 1, y), in.at(c, x + 1, y),
                            in.at(c, x, y + 1), p.detail[i]);
                    rgb[c] = base[c] + (cas - base[c]) * g;
                }
                float luma = rgb[0] * LUMA[0] + rgb[1] * LUMA[1] + rgb[2] * LUMA[2];
                float lift = clarityLift(luma - mean.sample((x + 0.5f) / in.width, (y + 0.5f) / in.height), p.clarity[i]) * g;
                if (p.residual != null) lift += p.residual[i];
                for (int c = 0; c < 3; c++) out.set(c, x, y, Math.max(0f, Math.min(1f, rgb[c] + lift)));
            }
        }
        return out;
    }

    /** The clarity lift of a luma difference {@code diff} from the local mean: soft-limited by {@link #CLARITY_KNEE}. */
    static float clarityLift(float diff, float amount) {
        return amount * diff / (1f + Math.abs(diff) / CLARITY_KNEE);
    }

    /**
     * One mip level's luma, as Pearl's mean pass ({@code pearl_mean.frag}) makes it of the deblocked and the smoothed
     * picture: each level half the size of the last (rounded down, at least 1), each pixel the mean of the 2x2 below it
     * (an odd last row or column is left out), read bilinearly with the edge pixel repeated, as a linearly filtered
     * texture read gives it.
     */
    static final class Mip {
        final int width, height;
        final float[] luma;

        private Mip(int width, int height, float[] luma) {
            this.width = width;
            this.height = height;
            this.luma = luma;
        }

        static Mip of(Picture p, int level) {
            int w = p.width, h = p.height;
            float[] l = new float[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) l[y * w + x] = p.luma(x, y);
            for (int k = 0; k < level; k++) {
                int nw = Math.max(1, w / 2), nh = Math.max(1, h / 2);
                float[] n = new float[nw * nh];
                for (int y = 0; y < nh; y++) {
                    int y0 = Math.min(2 * y, h - 1), y1 = Math.min(2 * y + 1, h - 1);
                    for (int x = 0; x < nw; x++) {
                        int x0 = Math.min(2 * x, w - 1), x1 = Math.min(2 * x + 1, w - 1);
                        n[y * nw + x] = (l[y0 * w + x0] + l[y0 * w + x1] + l[y1 * w + x0] + l[y1 * w + x1]) * 0.25f;
                    }
                }
                w = nw;
                h = nh;
                l = n;
            }
            return new Mip(w, h, l);
        }

        /** Bilinear read at the normalised position (u, v), 0..1 across the picture. */
        float sample(float u, float v) { return bilinear(luma, width, height, u, v); }
    }

    /**
     * A bilinear read of a {@code w} x {@code h} plane at the normalised position (u, v), 0..1 across it, the edge
     * repeated outside, as a linearly filtered texture read clamped to its edge.
     */
    static float bilinear(float[] plane, int w, int h, float u, float v) {
        float sx = u * w - 0.5f, sy = v * h - 0.5f;
        int x = (int) Math.floor(sx), y = (int) Math.floor(sy);
        float ax = sx - x, ay = sy - y;
        int x0 = Math.max(0, Math.min(w - 1, x)), x1 = Math.max(0, Math.min(w - 1, x + 1));
        int y0 = Math.max(0, Math.min(h - 1, y)) * w, y1 = Math.max(0, Math.min(h - 1, y + 1)) * w;
        float top = plane[y0 + x0] + (plane[y0 + x1] - plane[y0 + x0]) * ax;
        float bottom = plane[y1 + x0] + (plane[y1 + x1] - plane[y1 + x0]) * ax;
        return top + (bottom - top) * ay;
    }

    // ---------------------------------------------------------------- step 4: edge-adaptive upscale

    /** The luma the upscale analyses: 0.5 R + G + 0.5 B (twice a rough luma, cheap and colour-blind enough). */
    static float analysisLuma(Picture p, int x, int y) {
        return p.at(0, x, y) * 0.5f + p.at(1, x, y) + p.at(2, x, y) * 0.5f;
    }

    /** Scales {@code in} to {@code outWidth} x {@code outHeight}, pixel centres on pixel centres. */
    static Picture upscale(Picture in, int outWidth, int outHeight) {
        Picture out = new Picture(outWidth, outHeight);
        float[] rgb = new float[3];
        for (int oy = 0; oy < outHeight; oy++) {
            for (int ox = 0; ox < outWidth; ox++) {
                upscalePixel(in, (ox + 0.5f) * in.width / outWidth - 0.5f, (oy + 0.5f) * in.height / outHeight - 0.5f, rgb);
                for (int c = 0; c < 3; c++) out.set(c, ox, oy, rgb[c]);
            }
        }
        return out;
    }

    /**
     * One target pixel at source position (sx, sy). The gradient of the analysis luma, weighted bilinearly over the 2x2
     * quad, gives the edge's direction; how consistently each quad pixel's neighbours step (a ramp, not a spike) gives how
     * much of an edge it is ("length", 0..1). The kernel is a Lanczos-2-like window of two polynomial factors over the
     * twelve taps, squeezed across the edge and stretched along it as the length grows, its negative lobe deepened with
     * it. The result is clamped to the quad's own range per channel, so the upscale itself never rings.
     */
    static void upscalePixel(Picture in, float sx, float sy, float[] rgb) {
        int bx = (int) Math.floor(sx), by = (int) Math.floor(sy);
        float ax = sx - bx, ay = sy - by;
        float[] l = new float[TAPS.length];
        for (int i = 0; i < TAPS.length; i++) l[i] = analysisLuma(in, bx + TAPS[i][0], by + TAPS[i][1]);
        // Quad pixels (0,0) (1,0) (0,1) (1,1) = taps 3, 4, 7, 8, each with its up, left, right and down taps
        float[] acc = new float[3]; // direction x, direction y, length
        analyse(acc, (1f - ax) * (1f - ay), l[0], l[2], l[3], l[4], l[7]);
        analyse(acc, ax * (1f - ay), l[1], l[3], l[4], l[5], l[8]);
        analyse(acc, (1f - ax) * ay, l[3], l[6], l[7], l[8], l[10]);
        analyse(acc, ax * ay, l[4], l[7], l[8], l[9], l[11]);
        float dirX = acc[0], dirY = acc[1];
        float d2 = dirX * dirX + dirY * dirY;
        if (d2 < DIRECTION_FLOOR) {
            dirX = 1f;
            dirY = 0f;
        } else {
            float inv = (float) (1.0 / Math.sqrt(d2));
            dirX *= inv;
            dirY *= inv;
        }
        float length = acc[2] * 0.5f;
        length *= length;
        // On an edge, distances across it grow (by up to sqrt 2 on a diagonal, where the 4x4 corner is nearer) and
        // distances along it shrink to half: the kernel narrows across the edge and lengthens along it
        float stretch = 1f / Math.max(Math.abs(dirX), Math.abs(dirY));
        float across = 1f + (stretch - 1f) * length, along = 1f - 0.5f * length;
        float lobe = LOBE_FLAT + (LOBE_EDGE - LOBE_FLAT) * length;
        float reach = 1f / lobe;
        float sr = 0f, sg = 0f, sb = 0f, total = 0f;
        for (int i = 0; i < TAPS.length; i++) {
            float offX = TAPS[i][0] - ax, offY = TAPS[i][1] - ay;
            float u = (offX * dirX + offY * dirY) * across;
            float v = (offX * -dirY + offY * dirX) * along;
            float w = weight(Math.min(u * u + v * v, reach), lobe);
            int x = bx + TAPS[i][0], y = by + TAPS[i][1];
            sr += in.at(0, x, y) * w;
            sg += in.at(1, x, y) * w;
            sb += in.at(2, x, y) * w;
            total += w;
        }
        float[] sums = {sr, sg, sb};
        for (int c = 0; c < 3; c++) {
            float f = in.at(c, bx, by), g = in.at(c, bx + 1, by), j = in.at(c, bx, by + 1), k = in.at(c, bx + 1, by + 1);
            float lo = Math.min(Math.min(f, g), Math.min(j, k)), hi = Math.max(Math.max(f, g), Math.max(j, k));
            rgb[c] = Math.max(lo, Math.min(hi, sums[c] / total));
        }
    }

    /** Adds one quad pixel's gradient and edge length, weighted by its bilinear weight {@code w}. */
    private static void analyse(float[] acc, float w, float up, float left, float centre, float right, float down) {
        float gx = right - left, gy = down - up;
        acc[0] += gx * w;
        acc[1] += gy * w;
        float ex = Math.min(1f, Math.abs(gx) / Math.max(Math.max(Math.abs(right - centre), Math.abs(centre - left)), RATIO_FLOOR));
        float ey = Math.min(1f, Math.abs(gy) / Math.max(Math.max(Math.abs(down - centre), Math.abs(centre - up)), RATIO_FLOOR));
        acc[2] += (ex * ex + ey * ey) * w;
    }

    /** The kernel at squared distance r2 (already capped at its reach): window (1 at 0, 0 at 1 and 2) times lobe term. */
    static float weight(float r2, float lobe) {
        float window = WINDOW * r2 - 1f;
        window = 25f / 16f * window * window - 9f / 16f;
        float shape = lobe * r2 - 1f;
        return window * shape * shape;
    }

    /** The luma range (max - min) of the pixel and its four neighbours: the noise gate's measure of contrast. */
    static float crossLumaRange(Picture p, int x, int y) {
        float e = p.luma(x, y), b = p.luma(x, y - 1), d = p.luma(x - 1, y), f = p.luma(x + 1, y), h = p.luma(x, y + 1);
        return Math.max(Math.max(Math.max(e, b), Math.max(d, f)), h) - Math.min(Math.min(Math.min(e, b), Math.min(d, f)), h);
    }

    /**
     * The whole of DELOS Pearl: deblock, the net's parameters (at the net's {@code strength}, {@link NacreNet#strength},
     * with the Sharpness setting, 0..1, on top), smoothing, detail, upscale to the target size. {@code hdr}: the stream is
     * HDR video (PQ code values). {@code qn}: the net's bit-rate input ({@link NacreNet#qn}); the scale and output-height
     * inputs follow from the sizes.
     */
    static Picture run(Picture stream, int outWidth, int outHeight, float sharpness, float strength, NacreNet net,
                       boolean hdr, float qn) {
        return upscale(detailed(stream, sharpness, strength, net, hdr, qn, NacreNet.sn(outHeight, stream.height),
                NacreNet.on(outHeight)),
                outWidth, outHeight);
    }

    /** Pearl up to the upscale: the detailed picture at the stream's size, the net at inputs {@code qn}, {@code sn}, {@code on}. */
    static Picture detailed(Picture stream, float sharpness, float strength, NacreNet net, boolean hdr, float qn, float sn,
                            float on) {
        Picture deblocked = deblock(stream);
        float[][] z = net.heads(NacreNet.features(deblocked, hdr), NacreNet.half(stream.width), NacreNet.half(stream.height),
                qn, sn, on);
        Params p = NacreNet.params(z, stream.width, stream.height, sharpness, strength);
        return detail(smooth(stream, deblocked, p), p);
    }
}

package com.limelight.binding.video;

import com.google.gson.Gson;

/**
 * Nacre, DELOS Pearl's net (#116, owner 2026-12-11; Nacre since 2026-12-13): a tiny network at half the stream's size that
 * picks, for every part of the picture, how strongly Pearl deblocks, smooths, sharpens and lifts clarity there, and a small
 * luma correction of its own. This class is the CPU reference of the three net passes ({@code pearl_net_features.frag},
 * {@code pearl_net_context.frag}, {@code pearl_net_heads.frag}) and of how the stream-size passes turn the net's outputs
 * into Pearl's parameters; {@link PearlFilter} runs the filter with them.
 *
 * <p>The weights are data: {@link #WEIGHTS}, written by {@code tools/pearl/export_weights.py} from a trained checkpoint,
 * is the only file that changes when the net is retrained. {@link #glsl} turns it into the shaders' constants when Pearl
 * starts. The PyTorch definition the net was trained with ({@code tools/pearl/pearlnet.py}) is the ground truth;
 * NacreNetTest checks this class against it.
 *
 * <p>Layout (pearlnet.PNet, depth 3): ten features per half-size pixel and three inputs constant over a frame (the
 * stream's bit rate {@link #qn}, the upscale's scale {@link #sn} and Pearl's output height {@link #on}), then a 1x1 layer
 * to {@link #channels} channels, a depthwise 3x3 and a 1x1 layer, a depthwise 3x3 with dilation 2, each followed by ReLU,
 * then the 1x1 heads. The constant inputs fold into layer 1's bias once per frame ({@link #l1Bias}), so the per-pixel work
 * is that of the ten features. Every 3x3 repeats the edge pixel outside the picture, as a texture read clamped to its edge.
 *
 * <p>Debug builds also carry Nacre 2's faithful variant ({@link #FAITHFUL_WEIGHTS}, format 3) and the previous net, gq1
 * ({@link #OLD_WEIGHTS}, format 2: no output-height input), for the stream menu's comparison switch ({@link PearlNetSwitch});
 * only gq1 keeps the small-output strength rule ({@link #strength}).
 */
final class NacreNet {
    /** The weights asset. */
    static final String WEIGHTS = "delos/nacre.json";
    /** The previous net, gq1, in debug builds only (app/src/debug/assets): the comparison switch's old net. */
    static final String OLD_WEIGHTS = "delos/pearl_net_gq1.json";
    /**
     * Nacre 2's faithful variant, in debug builds only (app/src/debug/assets): trained to the perceptual optimum against
     * the original (edges about as sharp as the original), for the comparison switch.
     */
    static final String FAITHFUL_WEIGHTS = "delos/nacre_faithful.json";
    /** The weights file's layout version, {@code export_weights.py}'s FORMAT. */
    static final int FORMAT = 3;
    /** gq1's layout: the inputs without the output height. */
    static final int OLD_FORMAT = 2;
    /** Features per half-size pixel: the 2x2 luma block minus its mean (4), the mean, range, detail, grid x, grid y, HDR. */
    static final int FEATURES = 10;
    /**
     * Layer 1's inputs: the FEATURES, then the bit rate, the scale and the output height (columns {@link #Q_INPUT},
     * {@link #SCALE_INPUT}, {@link #OUT_INPUT}); gq1 has no output height.
     */
    static final int INPUTS = FEATURES + 3;
    static final int Q_INPUT = FEATURES, SCALE_INPUT = FEATURES + 1, OUT_INPUT = FEATURES + 2;
    /** The names the weights file gives the last three inputs. */
    static final String Q_NAME = "q", SCALE_NAME = "scale", OUT_NAME = "out";
    /** The output height at which the output-height input is 0 ({@link #on}). */
    static final int OUT_REFERENCE_HEIGHT = 1440;
    /**
     * The bits per stream pixel the net is fed are kept within these. The cap: near-clean streams (PC streams at 100 or
     * 200 Mbps) run as at 0.3 bpp (37 Mbps at 1080p60), where the net sharpens like the fixed Pearl with less halo and
     * noise; above it, the net backs off towards a soft, very clean picture (docs/PEARL.md, "Bit rate and scale").
     */
    static final float Q_MIN_BPP = 0.01f, Q_MAX_BPP = 0.3f;
    /** The most channels the passes carry: two RGBA16F targets. */
    static final int MAX_CHANNELS = 8;
    /** Heads: deblock, smoothing, detail strength, gate scale, clarity; with the residual four more (one per 2x2 pixel). */
    static final int PARAMETERS = 5, RESIDUALS = 4;
    /** The features' range and detail measures and the block's luma differences are scaled by this. */
    static final float FEATURE_SCALE = 16f;
    /** The decoder's 8 px grid at half size: a half-size column (row) is a block border column (row) when its index mod 4 is 0 or 3. */
    static final int GRID = 4;

    /** The bounds of the parameter maps the heads are squeezed into (pearlnet.params_from). Deblock: 0..2 x Pearl's deblock. */
    static final float DEBLOCK_MAX = 2f;
    /** Smoothing (3x3 blur mixed in): 0..1. */
    static final float SMOOTH_MAX = 1f;
    /**
     * Detail strength (Sharpen only's filter, peak lobe 0.2 x sqrt strength): 0..1.4. Also the cap with the Sharpness
     * setting added: at 1.4 the filter's denominator 1 + 4 w stays above 0.05.
     */
    static final float DETAIL_MAX = 1.4f;
    /** The noise gate's thresholds scale by GATE_SCALE ^ tanh(head): 1/4 to 4 times 1..6 code values. */
    static final float GATE_SCALE = 4f;
    /** Clarity amount: 0..0.8. */
    static final float CLARITY_MAX = 0.8f;
    /** The net's own luma correction per stream pixel: within +-6 code values. */
    static final float RESIDUAL_MAX = 6f / 255f;
    /** The Sharpness setting (0..1) adds this much detail strength (capped at DETAIL_MAX) ... */
    static final float SHARPNESS_DETAIL = 0.3f;
    /** ... and this much clarity, on top of the net's maps: today's increments of the fixed Pearl it replaced. */
    static final float SHARPNESS_CLARITY = 0.15f;

    /**
     * gq1's own sharpening on a small picture (owner, 2026-12-12): a 720p stream shown at 1080p on a 7" screen looked a
     * little over-sharpened at Sharpness 0, a 1080p stream on a 1548p iPad did not. For gq1 only, {@link #strength} scales
     * the net's detail strength, clarity and residual by k before the Sharpness setting adds to them: k =
     * SMALL_OUTPUT_STRENGTH for a stream up to SMALL_STREAM_HEIGHT shown up to SMALL_OUTPUT_HEIGHT tall, 1 from
     * FULL_STREAM_HEIGHT or from FULL_OUTPUT_HEIGHT on, linear in each height between. Nacre learned its small-output
     * behaviour from its output-height input and always runs at 1.
     */
    static final float SMALL_OUTPUT_STRENGTH = 0.7f;
    static final int SMALL_STREAM_HEIGHT = 720, FULL_STREAM_HEIGHT = 1080;
    static final int SMALL_OUTPUT_HEIGHT = 1080, FULL_OUTPUT_HEIGHT = 1440;

    /** The line of the net shaders that {@link #glsl} replaces. */
    static final String MARKER = "// PEARL_NET_WEIGHTS";

    /** One layer: weight[out][in] (1x1) or weight[channel][ky * 3 + kx] (depthwise 3x3), bias[out]. */
    static final class Layer {
        float[][] weight;
        float[] bias;
    }

    int format;
    String name;
    int channels;
    int features;
    String[] inputs;
    boolean residual;
    Layer l1, dw2, pw2, dw3, head;

    /** Reads and checks a weights file: Nacre's format, or gq1's (the debug comparison switch). */
    static NacreNet parse(String json) {
        NacreNet net = new Gson().fromJson(json, NacreNet.class);
        if (net == null || (net.format != FORMAT && net.format != OLD_FORMAT))
            throw new IllegalArgumentException("Pearl net: unknown format");
        int inputs = net.inputs();
        if (net.features != inputs || net.channels < 1 || net.channels > MAX_CHANNELS)
            throw new IllegalArgumentException("Pearl net: " + net.features + " inputs, " + net.channels + " channels");
        if (net.inputs == null || net.inputs.length != inputs || !Q_NAME.equals(net.inputs[Q_INPUT])
                || !SCALE_NAME.equals(net.inputs[SCALE_INPUT])
                || (net.hasOut() && !OUT_NAME.equals(net.inputs[OUT_INPUT])))
            throw new IllegalArgumentException("Pearl net: the last inputs are not " + Q_NAME + ", " + SCALE_NAME
                    + (net.hasOut() ? ", " + OUT_NAME : ""));
        int c = net.channels;
        check(net.l1, c, inputs, "l1");
        check(net.dw2, c, 9, "dw2");
        check(net.pw2, c, c, "pw2");
        check(net.dw3, c, 9, "dw3");
        check(net.head, net.heads(), c, "head");
        return net;
    }

    /** Whether layer 1 has the output-height input (Nacre; gq1 has not). */
    boolean hasOut() { return format == FORMAT; }

    /** Layer 1's inputs in this file's format. */
    private int inputs() { return format == FORMAT ? INPUTS : INPUTS - 1; }

    private static void check(Layer layer, int out, int in, String name) {
        boolean ok = layer != null && layer.weight != null && layer.bias != null && layer.weight.length == out
                && layer.bias.length == out;
        if (ok) for (float[] row : layer.weight) ok &= row != null && row.length == in;
        if (!ok) throw new IllegalArgumentException("Pearl net: layer " + name + " is not " + out + "x" + in);
    }

    int heads() { return PARAMETERS + (residual ? RESIDUALS : 0); }

    /** The half size of a stream dimension: an odd last column (row) pairs with itself. */
    static int half(int size) { return (size + 1) / 2; }

    static float sigmoid(float z) { return (float) (1.0 / (1.0 + Math.exp(-z))); }

    /**
     * The bit-rate input for a stream of {@code bpp} bits per pixel (averaged over the last frames): 0 at 0.125 bpp, 1 at
     * 1 bpp, within -1.5..1.5. The caller keeps bpp within {@link #Q_MIN_BPP}..{@link #Q_MAX_BPP} (PearlQuality).
     */
    static float qn(float bpp) {
        float q = (float) ((Math.log(Math.max(bpp, 1e-4f)) / Math.log(2.0) + 3.0) / 3.0);
        return Math.max(-1.5f, Math.min(1.5f, q));
    }

    /** The scale input for an upscale from {@code streamHeight} to {@code outHeight}: 0 at 1.5x, 1 at 2x; 1:1 and downscales as 1x. */
    static float sn(int outHeight, int streamHeight) {
        return Math.max(-1f, Math.min(3f, ((float) outHeight / streamHeight - 1.5f) * 2f));
    }

    /**
     * The output-height input for Pearl's output {@code outHeight} pixels tall (the height {@link #sn} uses): 0 at 1440,
     * 2 log2(outHeight / 1440) within -2..2 (1080: -0.83, 2160: 1.17).
     */
    static float on(int outHeight) {
        float o = (float) (2.0 * Math.log((double) outHeight / OUT_REFERENCE_HEIGHT) / Math.log(2.0));
        return Math.max(-2f, Math.min(2f, o));
    }

    /**
     * The net's strength k for a stream of {@code streamHeight} shown {@code outputHeight} tall (the display's size, after
     * any supersampling). Nacre: 1. gq1: k = 1 - (1 - SMALL_OUTPUT_STRENGTH) (1 - a) (1 - b), with a = clamp((stream
     * height - 720) / (1080 - 720), 0, 1) and b = clamp((output height - 1080) / (1440 - 1080), 0, 1). 720p to 1080p:
     * 0.7; 1080p streams and outputs of 1440p or more: exactly 1.
     */
    float strength(int streamHeight, int outputHeight) {
        return hasOut() ? 1f : smallOutputStrength(streamHeight, outputHeight);
    }

    /** gq1's strength rule ({@link #strength}). */
    static float smallOutputStrength(int streamHeight, int outputHeight) {
        float a = ramp(streamHeight, SMALL_STREAM_HEIGHT, FULL_STREAM_HEIGHT);
        float b = ramp(outputHeight, SMALL_OUTPUT_HEIGHT, FULL_OUTPUT_HEIGHT);
        return 1f - (1f - SMALL_OUTPUT_STRENGTH) * (1f - a) * (1f - b);
    }

    private static float ramp(int value, int low, int high) {
        return Math.max(0f, Math.min(1f, (float) (value - low) / (high - low)));
    }

    /**
     * Layer 1's bias with the constant inputs folded in: {@code bias[c] + W[c][q] qn + W[c][scale] sn + W[c][out] on}
     * (gq1: without the last term), into {@code out}.
     */
    float[] l1Bias(float qn, float sn, float on, float[] out) {
        boolean withOut = hasOut();
        for (int c = 0; c < channels; c++) {
            float[] w = l1.weight[c];
            out[c] = l1.bias[c] + w[Q_INPUT] * qn + w[SCALE_INPUT] * sn + (withOut ? w[OUT_INPUT] * on : 0f);
        }
        return out;
    }

    // ---------------------------------------------------------------- the net, at half size

    /**
     * The features of the deblocked picture, FEATURES planes of half x half size: for the 2x2 block (top left first, row
     * by row), its luma minus the block's mean (x16, 4 planes), the mean, the largest five-pixel luma range in the block
     * (x16), the block's mean |luma - the clarity's local mean| (x16), whether the column and the row are next to an 8 px
     * block border, and the HDR flag.
     */
    static float[][] features(PearlFilter.Picture deblocked, boolean hdr) {
        int w = deblocked.width, h = deblocked.height, hw = half(w), hh = half(h);
        PearlFilter.Mip mean = PearlFilter.Mip.of(deblocked, PearlFilter.CLARITY_LEVEL);
        float[][] f = new float[FEATURES][hw * hh];
        float[] block = new float[4];
        for (int j = 0; j < hh; j++) {
            for (int i = 0; i < hw; i++) {
                float mu = 0f, range = 0f, detail = 0f;
                for (int k = 0; k < 4; k++) {
                    int x = Math.min(2 * i + (k & 1), w - 1), y = Math.min(2 * j + (k >> 1), h - 1);
                    block[k] = deblocked.luma(x, y);
                    mu += block[k] * 0.25f;
                    range = Math.max(range, PearlFilter.crossLumaRange(deblocked, x, y));
                    detail += Math.abs(block[k] - mean.sample((x + 0.5f) / w, (y + 0.5f) / h)) * 0.25f;
                }
                int p = j * hw + i;
                for (int k = 0; k < 4; k++) f[k][p] = (block[k] - mu) * FEATURE_SCALE;
                f[4][p] = mu;
                f[5][p] = range * FEATURE_SCALE;
                f[6][p] = detail * FEATURE_SCALE;
                f[7][p] = (i % GRID) % 3 == 0 ? 1f : 0f;
                f[8][p] = (j % GRID) % 3 == 0 ? 1f : 0f;
                f[9][p] = hdr ? 1f : 0f;
            }
        }
        return f;
    }

    /**
     * The net on the features of a {@code hw} x {@code hh} half-size picture at the bit-rate input {@code qn}, the scale
     * input {@code sn} and the output-height input {@code on}: heads() planes of raw head outputs.
     */
    float[][] heads(float[][] features, int hw, int hh, float qn, float sn, float on) {
        int n = hw * hh;
        float[] bias = l1Bias(qn, sn, on, new float[channels]);
        float[][] a = new float[channels][n];
        for (int p = 0; p < n; p++)
            for (int o = 0; o < channels; o++) {
                float v = bias[o];
                for (int k = 0; k < FEATURES; k++) v += l1.weight[o][k] * features[k][p];
                a[o][p] = Math.max(0f, v);
            }
        float[][] d = depthwise(a, dw2, hw, hh, 1);
        float[][] b = new float[channels][n];
        for (int p = 0; p < n; p++)
            for (int o = 0; o < channels; o++) {
                float v = pw2.bias[o];
                for (int k = 0; k < channels; k++) v += pw2.weight[o][k] * d[k][p];
                b[o][p] = Math.max(0f, v);
            }
        float[][] c = depthwise(b, dw3, hw, hh, 2);
        float[][] z = new float[heads()][n];
        for (int p = 0; p < n; p++)
            for (int o = 0; o < z.length; o++) {
                float v = head.bias[o];
                for (int k = 0; k < channels; k++) v += head.weight[o][k] * Math.max(0f, c[k][p]);
                z[o][p] = v;
            }
        return z;
    }

    /** A depthwise 3x3 with taps {@code dilation} apart, the edge repeated outside the picture. */
    private float[][] depthwise(float[][] in, Layer layer, int w, int h, int dilation) {
        float[][] out = new float[channels][w * h];
        for (int o = 0; o < channels; o++)
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++) {
                    float v = layer.bias[o];
                    for (int ky = 0; ky < 3; ky++) {
                        int sy = Math.max(0, Math.min(h - 1, y + (ky - 1) * dilation));
                        for (int kx = 0; kx < 3; kx++) {
                            int sx = Math.max(0, Math.min(w - 1, x + (kx - 1) * dilation));
                            v += layer.weight[o][ky * 3 + kx] * in[o][sy * w + sx];
                        }
                    }
                    out[o][y * w + x] = v;
                }
        return out;
    }

    // ---------------------------------------------------------------- the parameters, at the stream's size

    /**
     * Pearl's parameter maps for a {@code w} x {@code h} stream from the raw heads {@code z} at half size: the first five
     * heads are read bilinearly at every stream pixel's centre and squeezed into their bounds; the detail strength, the
     * clarity and the residual are scaled by the net's {@code strength} ({@link #strength}), then the Sharpness setting
     * ({@code sharpness}, 0..1) is added to the detail strength and the clarity; the residual heads are one per pixel of
     * each 2x2 block (top left first, row by row). Deblocking, smoothing and the gate are not scaled.
     */
    static PearlFilter.Params params(float[][] z, int w, int h, float sharpness, float strength) {
        int hw = half(w), hh = half(h);
        float t = Math.max(0f, Math.min(1f, sharpness));
        PearlFilter.Params p = new PearlFilter.Params(w, h, z.length > PARAMETERS);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float u = (x + 0.5f) / w, v = (y + 0.5f) / h;
                p.deblock[i] = DEBLOCK_MAX * sigmoid(PearlFilter.bilinear(z[0], hw, hh, u, v));
                p.smooth[i] = SMOOTH_MAX * sigmoid(PearlFilter.bilinear(z[1], hw, hh, u, v));
                p.detail[i] = Math.min(DETAIL_MAX,
                        strength * (DETAIL_MAX * sigmoid(PearlFilter.bilinear(z[2], hw, hh, u, v))) + SHARPNESS_DETAIL * t);
                p.gate[i] = (float) Math.pow(GATE_SCALE, Math.tanh(PearlFilter.bilinear(z[3], hw, hh, u, v)));
                p.clarity[i] = strength * (CLARITY_MAX * sigmoid(PearlFilter.bilinear(z[4], hw, hh, u, v)))
                        + SHARPNESS_CLARITY * t;
                if (p.residual != null)
                    p.residual[i] = strength
                            * (RESIDUAL_MAX * (float) Math.tanh(z[PARAMETERS + 2 * (y & 1) + (x & 1)][(y / 2) * hw + x / 2]));
            }
        return p;
    }

    // ---------------------------------------------------------------- the shaders' constants

    /**
     * The weights as GLSL constants, replacing {@link #MARKER} in the net shaders. Layer 1 gets the FEATURES columns of
     * its weight only: its bias, with the bit rate and the scale folded in, is the features pass's {@code l1Bias} uniform.
     */
    String glsl() {
        StringBuilder s = new StringBuilder();
        s.append("const int CHANNELS = ").append(channels).append(";\n");
        s.append("const int HEADS = ").append(heads()).append(";\n");
        float[][] l1Features = new float[channels][];
        for (int c = 0; c < channels; c++) l1Features[c] = java.util.Arrays.copyOf(l1.weight[c], FEATURES);
        array(s, "L1_WEIGHT", l1Features);
        array(s, "DW2_WEIGHT", dw2.weight);
        array(s, "DW2_BIAS", new float[][]{dw2.bias});
        array(s, "PW2_WEIGHT", pw2.weight);
        array(s, "PW2_BIAS", new float[][]{pw2.bias});
        array(s, "DW3_WEIGHT", dw3.weight);
        array(s, "DW3_BIAS", new float[][]{dw3.bias});
        array(s, "HEAD_WEIGHT", head.weight);
        array(s, "HEAD_BIAS", new float[][]{head.bias});
        return s.toString();
    }

    /** {@code const float NAME[n] = float[n](...);}, the rows one after the other. */
    private static void array(StringBuilder s, String name, float[][] rows) {
        int n = 0;
        for (float[] row : rows) n += row.length;
        s.append("const float ").append(name).append('[').append(n).append("] = float[").append(n).append("](");
        boolean first = true;
        for (float[] row : rows)
            for (float v : row) {
                if (!first) s.append(", ");
                first = false;
                // Shortest text that reads back as the same float; GLSL accepts the E exponent
                s.append(v);
            }
        s.append(");\n");
    }
}

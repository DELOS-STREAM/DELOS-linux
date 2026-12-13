package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.limelight.preferences.PearlNet;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Nacre 1.2, DELOS Pearl's net (NacreNet), and the whole CPU reference against the PyTorch Pearl the net was trained
 * through: the golden pictures {@code tools/pearl/export_weights.py} ran through {@code tools/pearl/pearlnet.py} with the
 * shipped weights, each at its bit rate, scale and output height.
 */
public class NacreNetTest {
    /** The CPU reference keeps to the PyTorch Pearl within this (a twentieth of a code value). */
    private static final float GOLDEN = 2e-4f;

    static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    static NacreNet shipped() throws IOException { return NacreNet.parse(read("src/main/assets/" + PearlNet.DEFAULT.weights())); }

    private static final class Golden {
        String net;
        Case[] cases;
    }

    private static final class Case {
        String name;
        int width, height, outWidth, outHeight;
        boolean hdr;
        float sharpness, bpp;
        /** Nacre's output-height input the PyTorch Pearl ran at. */
        @com.google.gson.annotations.SerializedName("outHeight_on")
        Float on;
        int[] input;
        float[][] heads;
        float[] detailed, output;
    }

    private static Golden golden(String file) throws IOException {
        return new Gson().fromJson(read("src/test/resources/" + file), Golden.class);
    }

    private static PearlFilter.Picture picture(Case c) {
        PearlFilter.Picture p = new PearlFilter.Picture(c.width, c.height);
        for (int i = 0; i < c.width * c.height; i++)
            for (int ch = 0; ch < 3; ch++) p.planes[ch][i] = c.input[i * 3 + ch] / 255f;
        return p;
    }

    /** The largest difference between a picture and interleaved RGB values. */
    private static float difference(PearlFilter.Picture p, float[] rgb) {
        float d = 0f;
        for (int i = 0; i < p.width * p.height; i++)
            for (int ch = 0; ch < 3; ch++) d = Math.max(d, Math.abs(p.planes[ch][i] - rgb[i * 3 + ch]));
        return d;
    }

    @Test
    public void theCpuReferenceIsThePyTorchPearl() throws IOException {
        checkGolden(shipped(), golden("nacre_golden.json"));
    }

    private static void checkGolden(NacreNet net, Golden golden) {
        assertEquals(net.name, golden.net);
        for (Case c : golden.cases) {
            PearlFilter.Picture stream = picture(c);
            // The golden bit rates go beyond the app's cap on purpose: the net itself is checked over its whole range
            float qn = NacreNet.qn(c.bpp), sn = NacreNet.sn(c.outHeight, c.height), on = NacreNet.on(c.outHeight);
            if (c.on != null) assertEquals(c.name, c.on, on, 1e-6f);
            float[][] z = net.heads(NacreNet.features(PearlFilter.deblock(stream), c.hdr),
                    NacreNet.half(c.width), NacreNet.half(c.height), qn, sn, on);
            float heads = 0f;
            for (int k = 0; k < z.length; k++)
                for (int i = 0; i < z[k].length; i++) heads = Math.max(heads, Math.abs(z[k][i] - c.heads[k][i]));
            assertTrue(c.name + " heads " + heads, heads < GOLDEN);
            PearlFilter.Picture detailed = PearlFilter.detailed(stream, c.sharpness, net, c.hdr, qn, sn, on);
            float detail = difference(detailed, c.detailed);
            assertTrue(c.name + " detailed " + detail, detail < GOLDEN);
            float output = difference(PearlFilter.run(stream, c.outWidth, c.outHeight, c.sharpness, net, c.hdr, qn),
                    c.output);
            assertTrue(c.name + " output " + output, output < GOLDEN);
        }
    }

    @Test
    public void theOutputHeightFoldsIntoLayerOnesBias() throws IOException {
        NacreNet net = shipped();
        float[] at1080 = net.l1Bias(0.2f, 0.5f, NacreNet.on(1080), new float[net.channels]);
        float[] at2160 = net.l1Bias(0.2f, 0.5f, NacreNet.on(2160), new float[net.channels]);
        for (int c = 0; c < net.channels; c++)
            assertEquals(net.l1.weight[c][NacreNet.OUT_INPUT] * (NacreNet.on(2160) - NacreNet.on(1080)),
                    at2160[c] - at1080[c], 1e-5f);
    }

    @Test
    public void theConstantInputsAreNormalisedAsTheNetWasTrained() {
        assertEquals(0f, NacreNet.qn(0.125f), 1e-6f);
        assertEquals(1f, NacreNet.qn(1f), 1e-6f);
        assertEquals(-1.5f, NacreNet.qn(0.001f), 0f);
        assertEquals(1.5f, NacreNet.qn(100f), 0f);
        // 1080p to 1620p is 1.5x, to 2160p 2x; 1:1 and downscales count as 1x
        assertEquals(0f, NacreNet.sn(1620, 1080), 1e-6f);
        assertEquals(1f, NacreNet.sn(2160, 1080), 1e-6f);
        assertEquals(-1f, NacreNet.sn(1080, 1080), 0f);
        assertEquals(-1f, NacreNet.sn(720, 1080), 0f);
        assertEquals(3f, NacreNet.sn(4320, 720), 0f);
        // The output height: 0 at 1440, the values the training used, within -2..2
        assertEquals(0f, NacreNet.on(1440), 0f);
        assertEquals(-0.830f, NacreNet.on(1080), 1e-3f);
        assertEquals(-0.526f, NacreNet.on(1200), 1e-3f);
        assertEquals(0.209f, NacreNet.on(1548), 1e-3f);
        assertEquals(1.170f, NacreNet.on(2160), 1e-3f);
        assertEquals(-2f, NacreNet.on(300), 0f);
        assertEquals(2f, NacreNet.on(8640), 0f);
    }

    /** The largest change of each parameter map between two sets of raw heads (the gate in its exponent, tanh). */
    private static float mapChange(float[][] a, float[][] b, int w, int h) {
        PearlFilter.Params p = NacreNet.params(a, w, h, 0f), q = NacreNet.params(b, w, h, 0f);
        float d = 0f;
        for (int i = 0; i < w * h; i++) {
            d = Math.max(d, Math.abs(p.deblock[i] - q.deblock[i]));
            d = Math.max(d, Math.abs(p.smooth[i] - q.smooth[i]));
            d = Math.max(d, Math.abs(p.detail[i] - q.detail[i]));
            d = Math.max(d, Math.abs(p.clarity[i] - q.clarity[i]));
            d = Math.max(d, (float) Math.abs(Math.log(p.gate[i] / q.gate[i]) / Math.log(NacreNet.GATE_SCALE)));
        }
        return d;
    }

    @Test
    public void aChangingBitRateMovesTheMapsGradually() throws IOException {
        // A still picture while the measured bit rate drifts in 10 % steps over the whole trained range: no step in the
        // look, each map moves by less than 0.05 per step
        NacreNet net = shipped();
        Case c = golden("nacre_golden.json").cases[0];
        float[][] features = NacreNet.features(PearlFilter.deblock(picture(c)), false);
        int hw = NacreNet.half(c.width), hh = NacreNet.half(c.height);
        float sn = NacreNet.sn(c.outHeight, c.height), on = NacreNet.on(c.outHeight), largest = 0f;
        float[][] previous = net.heads(features, hw, hh, NacreNet.qn(0.01f), sn, on);
        for (float bpp = 0.011f; bpp < 3f; bpp *= 1.1f) {
            float[][] z = net.heads(features, hw, hh, NacreNet.qn(bpp), sn, on);
            largest = Math.max(largest, mapChange(previous, z, c.width, c.height));
            previous = z;
        }
        assertTrue("largest change per step " + largest, largest < 0.05f);
    }

    @Test
    public void theShippedNetIsTheResidualNetOfSixChannels() throws IOException {
        NacreNet net = shipped();
        assertEquals(6, net.channels);
        assertTrue(net.residual);
        assertEquals(NacreNet.PARAMETERS + NacreNet.RESIDUALS, net.heads());
    }

    @Test
    public void aWeightsFileOfTheWrongShapeIsRefused() throws IOException {
        Gson gson = new Gson();
        JsonObject good = gson.fromJson(read("src/main/assets/" + PearlNet.DEFAULT.weights()), JsonObject.class);
        JsonObject format = good.deepCopy();
        format.addProperty("format", NacreNet.FORMAT + 1);
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(format.toString()));
        JsonObject wide = good.deepCopy();
        wide.addProperty("channels", NacreNet.MAX_CHANNELS + 1);
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(wide.toString()));
        // Heads for the residual net without the residual flag
        JsonObject flag = good.deepCopy();
        flag.addProperty("residual", false);
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(flag.toString()));
        JsonObject missing = good.deepCopy();
        missing.remove("dw3");
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(missing.toString()));
        // A net without the bit-rate, scale and output-height inputs, or with them in another order
        JsonObject inputs = good.deepCopy();
        inputs.remove("inputs");
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(inputs.toString()));
        JsonObject order = good.deepCopy();
        JsonArray names = order.getAsJsonArray("inputs");
        names.set(NacreNet.Q_INPUT, new JsonPrimitive(NacreNet.SCALE_NAME));
        names.set(NacreNet.SCALE_INPUT, new JsonPrimitive(NacreNet.Q_NAME));
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(order.toString()));
        JsonObject out = good.deepCopy();
        out.getAsJsonArray("inputs").set(NacreNet.OUT_INPUT, new JsonPrimitive("qp"));
        assertThrows(IllegalArgumentException.class, () -> NacreNet.parse(out.toString()));
    }

    @Test
    public void theShadersGetTheWeightsUnchanged() throws IOException {
        NacreNet net = shipped();
        String glsl = net.glsl();
        Matcher m = Pattern.compile("const float HEAD_WEIGHT\\[(\\d+)\\] = float\\[\\d+\\]\\(([^)]*)\\);").matcher(glsl);
        assertTrue(m.find());
        String[] values = m.group(2).split(", ");
        assertEquals(net.heads() * net.channels, Integer.parseInt(m.group(1)));
        assertEquals(net.heads() * net.channels, values.length);
        for (int o = 0; o < net.heads(); o++)
            for (int k = 0; k < net.channels; k++)
                assertEquals(net.head.weight[o][k], Float.parseFloat(values[o * net.channels + k]), 0f);
        assertTrue(glsl.contains("const int CHANNELS = 6;\n"));
        assertTrue(glsl.contains("const int HEADS = 9;\n"));
        // Layer 1 without the bit-rate, scale and output-height columns, its bias a uniform (l1Bias)
        Matcher l1 = Pattern.compile("const float L1_WEIGHT\\[(\\d+)\\] = float\\[\\d+\\]\\(([^)]*)\\);").matcher(glsl);
        assertTrue(l1.find());
        String[] l1Values = l1.group(2).split(", ");
        assertEquals(net.channels * NacreNet.FEATURES, l1Values.length);
        for (int o = 0; o < net.channels; o++)
            for (int k = 0; k < NacreNet.FEATURES; k++)
                assertEquals(net.l1.weight[o][k], Float.parseFloat(l1Values[o * NacreNet.FEATURES + k]), 0f);
        assertFalse(glsl.contains("L1_BIAS"));
    }

    @Test
    public void theSharpnessSettingAddsToTheNetsDetailAndClarity() {
        // Heads at 0 everywhere: detail strength 0.7, gate scale 1, clarity 0.4, residual 0
        float[][] z = new float[NacreNet.PARAMETERS + NacreNet.RESIDUALS][4];
        PearlFilter.Params s0 = NacreNet.params(z, 4, 4, 0f), s100 = NacreNet.params(z, 4, 4, 1f);
        assertEquals(1f, s0.deblock[5], 1e-6f);
        assertEquals(0.5f, s0.smooth[5], 1e-6f);
        assertEquals(0.7f, s0.detail[5], 1e-6f);
        assertEquals(1f, s0.gate[5], 1e-6f);
        assertEquals(0.4f, s0.clarity[5], 1e-6f);
        assertEquals(0f, s0.residual[5], 0f);
        assertEquals(0.7f + NacreNet.SHARPNESS_DETAIL, s100.detail[5], 1e-6f);
        assertEquals(0.4f + NacreNet.SHARPNESS_CLARITY, s100.clarity[5], 1e-6f);
        // Out of range settings count as their end
        assertEquals(s100.detail[5], NacreNet.params(z, 4, 4, 3f).detail[5], 0f);
        // The detail strength stays at its cap however strong the net and the setting
        z[2][0] = z[2][1] = z[2][2] = z[2][3] = 20f;
        assertEquals(NacreNet.DETAIL_MAX, NacreNet.params(z, 4, 4, 1f).detail[5], 1e-6f);
        // Without the residual heads there is no residual
        assertNull(NacreNet.params(new float[NacreNet.PARAMETERS][4], 4, 4, 0f).residual);
    }

    @Test
    public void theMapsAreTheNetsOwnBitForBit() {
        // Random heads: every map is exactly the net's head squeezed into its bounds, the Sharpness setting added on top
        java.util.Random random = new java.util.Random(116);
        float[][] z = new float[NacreNet.PARAMETERS + NacreNet.RESIDUALS][4];
        for (float[] head : z) for (int i = 0; i < head.length; i++) head[i] = 4f * random.nextFloat() - 2f;
        for (float sharpness : new float[]{0f, 0.5f, 1f}) {
            PearlFilter.Params p = NacreNet.params(z, 4, 4, sharpness);
            for (int y = 0; y < 4; y++)
                for (int x = 0; x < 4; x++) {
                    int i = y * 4 + x;
                    float u = (x + 0.5f) / 4, v = (y + 0.5f) / 4;
                    float detail = NacreNet.DETAIL_MAX * NacreNet.sigmoid(PearlFilter.bilinear(z[2], 2, 2, u, v));
                    assertEquals(Math.min(NacreNet.DETAIL_MAX, detail + NacreNet.SHARPNESS_DETAIL * sharpness), p.detail[i], 0f);
                    assertEquals(NacreNet.CLARITY_MAX * NacreNet.sigmoid(PearlFilter.bilinear(z[4], 2, 2, u, v))
                            + NacreNet.SHARPNESS_CLARITY * sharpness, p.clarity[i], 0f);
                    float r = z[NacreNet.PARAMETERS + 2 * (y & 1) + (x & 1)][(y / 2) * 2 + x / 2];
                    assertEquals(NacreNet.RESIDUAL_MAX * (float) Math.tanh(r), p.residual[i], 0f);
                }
        }
    }

    @Test
    public void theResidualIsOneHeadPerPixelOfTheBlock() {
        // A 4x2 stream: one row of two half-size pixels; the residual heads 5..8 are the block's pixels row by row
        float[][] z = new float[NacreNet.PARAMETERS + NacreNet.RESIDUALS][2];
        for (int k = 0; k < NacreNet.RESIDUALS; k++) {
            z[NacreNet.PARAMETERS + k][0] = 0.1f * (k + 1);
            z[NacreNet.PARAMETERS + k][1] = -0.1f * (k + 1);
        }
        PearlFilter.Params p = NacreNet.params(z, 4, 2, 0f);
        float[] expected = {0.1f, 0.2f, -0.1f, -0.2f, 0.3f, 0.4f, -0.3f, -0.4f};
        for (int i = 0; i < expected.length; i++)
            assertEquals(NacreNet.RESIDUAL_MAX * (float) Math.tanh(expected[i]), p.residual[i], 1e-7f);
    }
}

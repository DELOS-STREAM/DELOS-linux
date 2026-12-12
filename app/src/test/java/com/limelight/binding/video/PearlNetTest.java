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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * DELOS Pearl's net (PearlNet) and the whole CPU reference against the PyTorch Pearl the net was trained through: the
 * golden pictures {@code tools/pearl/export_weights.py} ran through {@code tools/pearl/pearlnet.py} with the shipped
 * weights, each at its bit rate and scale.
 */
public class PearlNetTest {
    /** The CPU reference keeps to the PyTorch Pearl within this (a twentieth of a code value). */
    private static final float GOLDEN = 2e-4f;

    static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    static PearlNet shipped() throws IOException { return PearlNet.parse(read("src/main/assets/" + PearlNet.WEIGHTS)); }

    private static final class Golden {
        String net;
        Case[] cases;
    }

    private static final class Case {
        String name;
        int width, height, outWidth, outHeight;
        boolean hdr;
        float sharpness, bpp;
        int[] input;
        float[][] heads;
        float[] detailed, output;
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
        PearlNet net = shipped();
        Golden golden = new Gson().fromJson(read("src/test/resources/pearl_golden.json"), Golden.class);
        assertEquals(net.name, golden.net);
        for (Case c : golden.cases) {
            PearlFilter.Picture stream = picture(c);
            // The golden bit rates go beyond the app's cap on purpose: the net itself is checked over its whole range
            float qn = PearlNet.qn(c.bpp), sn = PearlNet.sn(c.outHeight, c.height);
            float[][] z = net.heads(PearlNet.features(PearlFilter.deblock(stream), c.hdr),
                    PearlNet.half(c.width), PearlNet.half(c.height), qn, sn);
            float heads = 0f;
            for (int k = 0; k < z.length; k++)
                for (int i = 0; i < z[k].length; i++) heads = Math.max(heads, Math.abs(z[k][i] - c.heads[k][i]));
            assertTrue(c.name + " heads " + heads, heads < GOLDEN);
            PearlFilter.Picture detailed = PearlFilter.detailed(stream, c.sharpness, net, c.hdr, qn, sn);
            float detail = difference(detailed, c.detailed);
            assertTrue(c.name + " detailed " + detail, detail < GOLDEN);
            float output = difference(PearlFilter.run(stream, c.outWidth, c.outHeight, c.sharpness, net, c.hdr, qn), c.output);
            assertTrue(c.name + " output " + output, output < GOLDEN);
        }
    }

    @Test
    public void theBitRateAndScaleInputsAreNormalisedAsTheNetWasTrained() {
        assertEquals(0f, PearlNet.qn(0.125f), 1e-6f);
        assertEquals(1f, PearlNet.qn(1f), 1e-6f);
        assertEquals(-1.5f, PearlNet.qn(0.001f), 0f);
        assertEquals(1.5f, PearlNet.qn(100f), 0f);
        // 1080p to 1620p is 1.5x, to 2160p 2x; 1:1 and downscales count as 1x
        assertEquals(0f, PearlNet.sn(1620, 1080), 1e-6f);
        assertEquals(1f, PearlNet.sn(2160, 1080), 1e-6f);
        assertEquals(-1f, PearlNet.sn(1080, 1080), 0f);
        assertEquals(-1f, PearlNet.sn(720, 1080), 0f);
        assertEquals(3f, PearlNet.sn(4320, 720), 0f);
    }

    /** The largest change of each parameter map between two sets of raw heads (the gate in its exponent, tanh). */
    private static float mapChange(float[][] a, float[][] b, int w, int h) {
        PearlFilter.Params p = PearlNet.params(a, w, h, 0f), q = PearlNet.params(b, w, h, 0f);
        float d = 0f;
        for (int i = 0; i < w * h; i++) {
            d = Math.max(d, Math.abs(p.deblock[i] - q.deblock[i]));
            d = Math.max(d, Math.abs(p.smooth[i] - q.smooth[i]));
            d = Math.max(d, Math.abs(p.detail[i] - q.detail[i]));
            d = Math.max(d, Math.abs(p.clarity[i] - q.clarity[i]));
            d = Math.max(d, (float) Math.abs(Math.log(p.gate[i] / q.gate[i]) / Math.log(PearlNet.GATE_SCALE)));
        }
        return d;
    }

    @Test
    public void aChangingBitRateMovesTheMapsGradually() throws IOException {
        // A still picture while the measured bit rate drifts in 10 % steps over the whole trained range: no step in the
        // look, each map moves by less than 0.05 per step
        PearlNet net = shipped();
        Golden golden = new Gson().fromJson(read("src/test/resources/pearl_golden.json"), Golden.class);
        Case c = golden.cases[0];
        float[][] features = PearlNet.features(PearlFilter.deblock(picture(c)), false);
        int hw = PearlNet.half(c.width), hh = PearlNet.half(c.height);
        float sn = PearlNet.sn(c.outHeight, c.height), largest = 0f;
        float[][] previous = net.heads(features, hw, hh, PearlNet.qn(0.01f), sn);
        for (float bpp = 0.011f; bpp < 3f; bpp *= 1.1f) {
            float[][] z = net.heads(features, hw, hh, PearlNet.qn(bpp), sn);
            largest = Math.max(largest, mapChange(previous, z, c.width, c.height));
            previous = z;
        }
        assertTrue("largest change per step " + largest, largest < 0.05f);
    }

    @Test
    public void theShippedNetIsTheResidualNetOfSixChannels() throws IOException {
        PearlNet net = shipped();
        assertEquals(6, net.channels);
        assertTrue(net.residual);
        assertEquals(PearlNet.PARAMETERS + PearlNet.RESIDUALS, net.heads());
    }

    @Test
    public void aWeightsFileOfTheWrongShapeIsRefused() throws IOException {
        Gson gson = new Gson();
        JsonObject good = gson.fromJson(read("src/main/assets/" + PearlNet.WEIGHTS), JsonObject.class);
        JsonObject format = good.deepCopy();
        format.addProperty("format", PearlNet.FORMAT + 1);
        assertThrows(IllegalArgumentException.class, () -> PearlNet.parse(format.toString()));
        JsonObject wide = good.deepCopy();
        wide.addProperty("channels", PearlNet.MAX_CHANNELS + 1);
        assertThrows(IllegalArgumentException.class, () -> PearlNet.parse(wide.toString()));
        // Heads for the residual net without the residual flag
        JsonObject flag = good.deepCopy();
        flag.addProperty("residual", false);
        assertThrows(IllegalArgumentException.class, () -> PearlNet.parse(flag.toString()));
        JsonObject missing = good.deepCopy();
        missing.remove("dw3");
        assertThrows(IllegalArgumentException.class, () -> PearlNet.parse(missing.toString()));
        // A net without the bit-rate and scale inputs, or with them in another order
        JsonObject inputs = good.deepCopy();
        inputs.remove("inputs");
        assertThrows(IllegalArgumentException.class, () -> PearlNet.parse(inputs.toString()));
        JsonObject order = good.deepCopy();
        JsonArray names = order.getAsJsonArray("inputs");
        names.set(PearlNet.Q_INPUT, new JsonPrimitive(PearlNet.SCALE_NAME));
        names.set(PearlNet.SCALE_INPUT, new JsonPrimitive(PearlNet.Q_NAME));
        assertThrows(IllegalArgumentException.class, () -> PearlNet.parse(order.toString()));
    }

    @Test
    public void theShadersGetTheWeightsUnchanged() throws IOException {
        PearlNet net = shipped();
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
        // Layer 1 without the bit-rate and scale columns, its bias a uniform (l1Bias)
        Matcher l1 = Pattern.compile("const float L1_WEIGHT\\[(\\d+)\\] = float\\[\\d+\\]\\(([^)]*)\\);").matcher(glsl);
        assertTrue(l1.find());
        String[] l1Values = l1.group(2).split(", ");
        assertEquals(net.channels * PearlNet.FEATURES, l1Values.length);
        for (int o = 0; o < net.channels; o++)
            for (int k = 0; k < PearlNet.FEATURES; k++)
                assertEquals(net.l1.weight[o][k], Float.parseFloat(l1Values[o * PearlNet.FEATURES + k]), 0f);
        assertFalse(glsl.contains("L1_BIAS"));
    }

    @Test
    public void theSharpnessSettingAddsToTheNetsDetailAndClarity() {
        // Heads at 0 everywhere: detail strength 0.7, gate scale 1, clarity 0.4, residual 0
        float[][] z = new float[PearlNet.PARAMETERS + PearlNet.RESIDUALS][4];
        PearlFilter.Params s0 = PearlNet.params(z, 4, 4, 0f), s100 = PearlNet.params(z, 4, 4, 1f);
        assertEquals(1f, s0.deblock[5], 1e-6f);
        assertEquals(0.5f, s0.smooth[5], 1e-6f);
        assertEquals(0.7f, s0.detail[5], 1e-6f);
        assertEquals(1f, s0.gate[5], 1e-6f);
        assertEquals(0.4f, s0.clarity[5], 1e-6f);
        assertEquals(0f, s0.residual[5], 0f);
        assertEquals(0.7f + PearlNet.SHARPNESS_DETAIL, s100.detail[5], 1e-6f);
        assertEquals(0.4f + PearlNet.SHARPNESS_CLARITY, s100.clarity[5], 1e-6f);
        // Out of range settings count as their end
        assertEquals(s100.detail[5], PearlNet.params(z, 4, 4, 3f).detail[5], 0f);
        // The detail strength stays at its cap however strong the net and the setting
        z[2][0] = z[2][1] = z[2][2] = z[2][3] = 20f;
        assertEquals(PearlNet.DETAIL_MAX, PearlNet.params(z, 4, 4, 1f).detail[5], 1e-6f);
        // Without the residual heads there is no residual
        assertNull(PearlNet.params(new float[PearlNet.PARAMETERS][4], 4, 4, 0f).residual);
    }

    @Test
    public void theResidualIsOneHeadPerPixelOfTheBlock() {
        // A 4x2 stream: one row of two half-size pixels; the residual heads 5..8 are the block's pixels row by row
        float[][] z = new float[PearlNet.PARAMETERS + PearlNet.RESIDUALS][2];
        for (int k = 0; k < PearlNet.RESIDUALS; k++) {
            z[PearlNet.PARAMETERS + k][0] = 0.1f * (k + 1);
            z[PearlNet.PARAMETERS + k][1] = -0.1f * (k + 1);
        }
        PearlFilter.Params p = PearlNet.params(z, 4, 2, 0f);
        float[] expected = {0.1f, 0.2f, -0.1f, -0.2f, 0.3f, 0.4f, -0.3f, -0.4f};
        for (int i = 0; i < expected.length; i++)
            assertEquals(PearlNet.RESIDUAL_MAX * (float) Math.tanh(expected[i]), p.residual[i], 1e-7f);
    }
}

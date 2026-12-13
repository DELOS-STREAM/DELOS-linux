package com.limelight.binding.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/** DELOS Pearl's steps (PearlFilter, the CPU reference of the GLES passes) on small synthetic pictures. */
public class PearlFilterTest {
    private interface Shade { float at(int x, int y); }

    /** A grey picture: the same value in all three channels. */
    private static PearlFilter.Picture grey(int w, int h, Shade shade) {
        PearlFilter.Picture p = new PearlFilter.Picture(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int c = 0; c < 3; c++) p.set(c, x, y, shade.at(x, y));
        return p;
    }

    private static float largestStep(PearlFilter.Picture p) {
        float step = 0f;
        for (int y = 0; y < p.height; y++) for (int x = 0; x < p.width; x++) {
            if (x > 0) step = Math.max(step, Math.abs(p.at(1, x, y) - p.at(1, x - 1, y)));
            if (y > 0) step = Math.max(step, Math.abs(p.at(1, x, y) - p.at(1, x, y - 1)));
        }
        return step;
    }

    private static float largestStepAcross(PearlFilter.Picture p) {
        float step = 0f;
        for (int y = 0; y < p.height; y++) for (int x = 1; x < p.width; x++)
            step = Math.max(step, Math.abs(p.at(1, x, y) - p.at(1, x - 1, y)));
        return step;
    }

    private static float min(PearlFilter.Picture p) { float v = 1f; for (float f : p.planes[1]) v = Math.min(v, f); return v; }

    private static float max(PearlFilter.Picture p) { float v = 0f; for (float f : p.planes[1]) v = Math.max(v, f); return v; }

    /** Standard deviation of the green plane, a margin of {@code border} pixels left out. */
    private static float deviation(PearlFilter.Picture p, int border) {
        double sum = 0, squares = 0;
        int n = 0;
        for (int y = border; y < p.height - border; y++) for (int x = border; x < p.width - border; x++) {
            double v = p.at(1, x, y);
            sum += v;
            squares += v * v;
            n++;
        }
        double mean = sum / n;
        return (float) Math.sqrt(squares / n - mean * mean);
    }

    /** Pearl without its detail step: deblock and upscale only. */
    private static PearlFilter.Picture plain(PearlFilter.Picture in, int w, int h) {
        return PearlFilter.upscale(PearlFilter.deblock(in), w, h);
    }

    private static final NacreNet NET;

    static {
        try {
            NET = NacreNetTest.shipped();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The net's bit-rate input of a usual stream: 0.16 bits per pixel, 20 Mbps at 1080p60. */
    private static final float USUAL_QN = PearlQuality.normalised(0.16f);
    /** The ends and the middle of the bit-rate input's whole range (the app's cap keeps it at or below 0.42). */
    private static final float[] QNS = {-1.5f, 0f, 1.5f};
    /** The net's strength at both ends: a small stream on a small output, and full. */
    private static final float[] STRENGTHS = {NacreNet.SMALL_OUTPUT_STRENGTH, 1f};

    /** The whole of Pearl with the shipped net, on SDR video of the usual bit rate. */
    private static PearlFilter.Picture pearl(PearlFilter.Picture in, int w, int h, float sharpness) {
        return pearl(in, w, h, sharpness, USUAL_QN);
    }

    /** The whole of Pearl with the shipped net at full strength, on SDR video, the net's bit-rate input at {@code qn}. */
    private static PearlFilter.Picture pearl(PearlFilter.Picture in, int w, int h, float sharpness, float qn) {
        return pearl(in, w, h, sharpness, qn, 1f);
    }

    /**
     * The display height the small test pictures stand for: Nacre's output-height input is 0 there (NacreNet.on). Its
     * real output would be a few dozen pixels tall, the smallest screen it knows, where it backs off the most.
     */
    private static final int DISPLAY_HEIGHT = NacreNet.OUT_REFERENCE_HEIGHT;
    /**
     * Output heights from the smallest screen to the largest output Pearl draws (2160p supersampling; the export's
     * black-level fold covers 720-2160 and the bottom of the input's range).
     */
    private static final int[] DISPLAY_HEIGHTS = {300, DISPLAY_HEIGHT, 2160};

    /** The whole of Pearl with the shipped net at {@code strength}, on SDR video, the bit-rate input at {@code qn}. */
    private static PearlFilter.Picture pearl(PearlFilter.Picture in, int w, int h, float sharpness, float qn, float strength) {
        return pearl(in, w, h, sharpness, qn, strength, DISPLAY_HEIGHT);
    }

    /** As {@link #pearl(PearlFilter.Picture, int, int, float, float, float)}, the net told the output is {@code display} tall. */
    private static PearlFilter.Picture pearl(PearlFilter.Picture in, int w, int h, float sharpness, float qn, float strength,
                                             int display) {
        return PearlFilter.upscale(PearlFilter.detailed(in, sharpness, strength, NET, false, qn, NacreNet.sn(h, in.height),
                NacreNet.on(display)), w, h);
    }

    /** The detail step with the same strength and clarity everywhere (the fixed look before the net), no residual. */
    private static PearlFilter.Picture detail(PearlFilter.Picture in, float strength, float clarity) {
        return PearlFilter.detail(in, PearlFilter.Params.constant(in.width, in.height, strength, clarity));
    }

    /** Sharpen only's filter at full strength, without the gate, then Pearl's upscale: what the gate saves. */
    private static PearlFilter.Picture ungated(PearlFilter.Picture in, int w, int h) {
        PearlFilter.Picture sharp = new PearlFilter.Picture(in.width, in.height);
        for (int y = 0; y < in.height; y++) for (int x = 0; x < in.width; x++) for (int c = 0; c < 3; c++)
            sharp.set(c, x, y, SharpenOnly.channel(in.at(c, x, y), in.at(c, x, y - 1), in.at(c, x - 1, y),
                    in.at(c, x + 1, y), in.at(c, x, y + 1), 1f));
        return plain(sharp, w, h);
    }

    // ---------------------------------------------------------------- deblocking

    @Test
    public void theBlockGridOfASmoothGradientIsRemoved() {
        // Flat 8x8 blocks stepping 0.02 to the right and 0.015 down, as a starved encoder leaves a gradient
        PearlFilter.Picture blocky = grey(40, 40, (x, y) -> 0.3f + 0.02f * (x / 8) + 0.015f * (y / 8));
        // Each border's step is spread over its two pixels: 3/8, 2/8 and 3/8 of it
        assertEquals(0.02f * 3f / 8f, largestStep(PearlFilter.deblock(blocky)), 1e-6f);
        // Through the whole of Pearl (1.5x, both ends of the Sharpness setting, any bit rate) the steps stay below half of
        // what upscaling and sharpening the blocky picture without the deblocking leaves (over twice the block step). The
        // net weighs deblocking against sharpening by the bit rate: on a usual stream, at the default Sharpness, the steps
        // stay below 85 % of the block step; on a starved one it keeps more of the steps' contrast (up to 1.4 times the
        // step at the top of the Sharpness setting)
        for (float qn : QNS)
            for (float sharpness : new float[]{0f, 1f}) {
                float with = largestStepAcross(pearl(blocky, 60, 60, sharpness, qn));
                float without = largestStepAcross(PearlFilter.upscale(detail(blocky, 0.7f + 0.3f * sharpness,
                        0.3f + 0.15f * sharpness), 60, 60));
                assertTrue("qn " + qn + ", Sharpness " + sharpness + ": with " + with + ", without " + without,
                        with < without * 0.5f);
                assertTrue("without " + without, without > 0.02f * 1.5f);
            }
        float usual = largestStepAcross(pearl(blocky, 60, 60, 0f));
        assertTrue("usual bit rate, Sharpness 0: " + usual, usual < 0.02f * 0.85f);
    }

    @Test
    public void realEdgesTextureAndStepsOffTheGridAreLeftAlone() {
        // A real edge on the grid
        PearlFilter.Picture edge = grey(24, 16, (x, y) -> x < 8 ? 0.2f : 0.5f);
        assertArrayEquals(edge.planes[1], PearlFilter.deblock(edge).planes[1], 0f);
        // A small step on the grid with texture on one side
        PearlFilter.Picture textured = grey(24, 16, (x, y) -> x < 8 ? 0.3f + ((x & 1) == 0 ? 0.02f : 0f) : 0.32f);
        assertArrayEquals(textured.planes[1], PearlFilter.deblock(textured).planes[1], 0f);
        // A small step between two grid lines
        PearlFilter.Picture offGrid = grey(24, 16, (x, y) -> x < 5 ? 0.3f : 0.32f);
        assertArrayEquals(offGrid.planes[1], PearlFilter.deblock(offGrid).planes[1], 0f);
    }

    @Test
    public void theLargestBlockStepIsSpreadWithoutCrossingOver() {
        // Just below the edge threshold (0.059): each border pixel moves 3/8 of the step towards the other block, so the
        // two sides keep their order and the bright block's edge pixel stays the brighter one
        PearlFilter.Picture step = grey(16, 8, (x, y) -> x < 8 ? 0.4f : 0.459f);
        PearlFilter.Picture out = PearlFilter.deblock(step);
        assertEquals(0.4f + 0.059f * 3f / 8f, out.at(1, 7, 3), 1e-6f);
        assertEquals(0.459f - 0.059f * 3f / 8f, out.at(1, 8, 3), 1e-6f);
        // One more code value over the threshold and the step counts as a real edge
        PearlFilter.Picture edge = grey(16, 8, (x, y) -> x < 8 ? 0.4f : 0.4f + PearlFilter.BLOCK_STEP + 1f / 255f);
        assertArrayEquals(edge.planes[1], PearlFilter.deblock(edge).planes[1], 0f);
    }

    // ---------------------------------------------------------------- upscale

    @Test
    public void flatAreasStayFlatAtAnyScale() {
        // Flat stays flat (the net's maps barely vary on it, a quarter of a code value at most) and within a few tenths of
        // a code value of its level, at any bit rate, output height and the net's strength
        PearlFilter.Picture flat = grey(12, 10, (x, y) -> 0.37f);
        for (float strength : STRENGTHS)
            for (float qn : QNS)
                for (int display : DISPLAY_HEIGHTS)
                for (int[] size : new int[][]{{24, 20}, {18, 15}, {12, 10}, {31, 17}}) {
                    PearlFilter.Picture out = pearl(flat, size[0], size[1], 1f, qn, strength, display);
                    assertEquals(0.37f, min(out), 0.3f / 255f);
                    assertEquals(0.37f, max(out), 0.3f / 255f);
                    assertTrue("qn " + qn + ": " + (max(out) - min(out)) * 255f, max(out) - min(out) < 0.25f / 255f);
                }
    }

    @Test
    public void blackStaysBlackAndWhiteStaysWhite() {
        // The net's residual must not lift black (dark scenes, OLED), in SDR and HDR, at any bit rate and scale, nor dim
        // SDR white by more than a quarter of a code value (the residual's black-level fold leaves it a little below; the
        // 8-bit picture rounds it back to white), at the net's full and small-output strength and any output height
        PearlFilter.Picture dark = grey(24, 16, (x, y) -> 0f);
        for (float strength : STRENGTHS) {
            for (boolean hdr : new boolean[]{false, true})
                for (float qn : QNS)
                    for (int display : DISPLAY_HEIGHTS)
                    for (int[] size : new int[][]{{24, 16}, {36, 24}, {48, 32}})
                        for (float sharpness : new float[]{0f, 1f}) {
                            PearlFilter.Picture black = PearlFilter.upscale(PearlFilter.detailed(dark, sharpness, strength,
                                    NET, hdr, qn, NacreNet.sn(size[1], 16), NacreNet.on(display)), size[0], size[1]);
                            assertEquals(0f, max(black), 0f);
                        }
            for (float qn : QNS)
                for (int display : DISPLAY_HEIGHTS)
                    assertEquals(1f, min(pearl(grey(24, 16, (x, y) -> 1f), 36, 24, 0f, qn, strength, display)), 0.25f / 255f);
        }
    }

    @Test
    public void letterboxBarsStayBlack() {
        // Black bars above and below a picture: beyond the net's reach (8 px) from the picture they stay exact black
        PearlFilter.Picture box = grey(64, 48,
                (x, y) -> y < 16 || y >= 32 ? 0f : 0.4f + 0.2f * (float) (Math.sin(x / 3.0) * Math.cos(y / 2.0)));
        for (float strength : STRENGTHS)
            for (boolean hdr : new boolean[]{false, true})
                for (float qn : QNS) {
                    PearlFilter.Picture out = PearlFilter.detailed(box, 1f, strength, NET, hdr, qn, NacreNet.sn(72, 48),
                            NacreNet.on(72));
                    for (int y = 0; y < 48; y++)
                        if (y < 8 || y >= 40)
                            for (int x = 0; x < 64; x++) assertEquals(0f, out.at(1, x, y), 0f);
                }
    }

    // ---------------------------------------------------------------- detail

    @Test
    public void flatAreaNoiseIsBarelyRaised() {
        // Compression noise of up to two code values on flat grey, upscaled 2x
        Random random = new Random(116);
        PearlFilter.Picture noisy = grey(48, 48, (x, y) -> 0.5f + (random.nextFloat() * 2f - 1f) * 2f / 255f);
        float before = deviation(plain(noisy, 96, 96), 2);
        // Sharpen only's full-strength filter without the gate raises it by more than half; Pearl's gated detail step
        // adds at most half of what that adds, also at the top of the Sharpness setting
        float ungated = deviation(ungated(noisy, 96, 96), 2);
        assertTrue("ungated " + ungated / before, ungated > before * 1.5f);
        for (float sharpness : new float[]{0f, 1f}) {
            float pearl = deviation(pearl(noisy, 96, 96, sharpness), 2);
            assertTrue("Sharpness " + sharpness + ": " + pearl / before + " against " + ungated / before,
                    pearl - before < (ungated - before) * 0.5f);
        }
    }

    @Test
    public void lowContrastTextureGainsContrast() {
        // Fine texture of +-6 code values (a checker of 2 px squares, the stream's finest detail after compression),
        // upscaled 1.5x: the detail step lifts it, more towards the top of the setting
        PearlFilter.Picture texture = grey(48, 48, (x, y) -> 0.45f + (((x / 2) + (y / 2)) % 2 == 0 ? 6f : -6f) / 255f);
        float before = deviation(plain(texture, 72, 72), 3);
        float s0 = deviation(pearl(texture, 72, 72, 0f), 3);
        float s100 = deviation(pearl(texture, 72, 72, 1f), 3);
        assertTrue("Sharpness 0: " + s0 / before, s0 > before * 1.3f);
        assertTrue("Sharpness 100: " + s100 / s0, s100 > s0 * 1.08f);
    }

    @Test
    public void clarityLiftsMidSizedContrast() {
        // Soft blobs 8 px across, +-0.05: the clarity's 4 px local mean lifts them beyond what the 5-pixel sharpen does
        PearlFilter.Picture blobs = grey(64, 64,
                (x, y) -> 0.4f + 0.05f * (float) (Math.sin(x * Math.PI / 4) * Math.sin(y * Math.PI / 4)));
        float sharpenOnly = deviation(detail(blobs, 0.7f, 0f), 4);
        float withClarity = deviation(detail(blobs, 0.7f, 0.3f), 4);
        assertTrue("clarity " + withClarity / sharpenOnly, withClarity > sharpenOnly * 1.1f);
    }

    @Test
    public void theClarityLiftIsSoftLimited() {
        // Linear for the small differences of texture ...
        assertEquals(0.3f * 0.003f, PearlFilter.clarityLift(0.003f, 0.3f), 0.3f * 0.003f * 0.06f);
        // ... half way at the knee, and never more than amount x knee however large the edge
        assertEquals(0.3f * PearlFilter.CLARITY_KNEE / 2f, PearlFilter.clarityLift(PearlFilter.CLARITY_KNEE, 0.3f), 1e-7f);
        float most = NacreNet.CLARITY_MAX + NacreNet.SHARPNESS_CLARITY;
        for (float diff = -1f; diff <= 1f; diff += 0.01f)
            assertTrue(Math.abs(PearlFilter.clarityLift(diff, most)) < most * PearlFilter.CLARITY_KNEE);
    }

    @Test
    public void edgesAreSharpenedMoreTowardsTheTopOfTheSetting() {
        // A soft edge 0.2 -> 0.8 over five pixels, upscaled 2x: the steepest step grows with the sharpening
        PearlFilter.Picture soft = grey(24, 16, (x, y) -> x < 10 ? 0.2f : x >= 14 ? 0.8f : 0.2f + 0.6f * (x - 9) / 5f);
        float upscaled = largestStepAcross(plain(soft, 48, 32));
        float s0 = largestStepAcross(pearl(soft, 48, 32, 0f));
        float s100 = largestStepAcross(pearl(soft, 48, 32, 1f));
        assertTrue("Sharpness 0: " + s0 / upscaled, s0 > upscaled * 1.3f);
        assertTrue("Sharpness 100: " + s100 / s0, s100 > s0 * 1.05f);
        // Nacre 2 picks its sharpening by the same perceptual measure on every screen: the smallest one still gets it
        float small = largestStepAcross(pearl(soft, 48, 32, 0f, USUAL_QN, 1f, DISPLAY_HEIGHTS[0]));
        assertTrue("small screen: " + small / upscaled, small > upscaled * 1.1f);
    }

    @Test
    public void anImpulseGainsContrastWithAShallowRing() {
        // The detail step's own behaviour at fixed strengths (the net smooths an isolated one-pixel dot as noise): a 20 %
        // dot on mid grey, upscaled 2x
        PearlFilter.Picture dot = grey(16, 16, (x, y) -> x == 8 && y == 8 ? 0.7f : 0.5f);
        PearlFilter.Picture upscaled = plain(dot, 32, 32);
        PearlFilter.Picture s0 = PearlFilter.upscale(detail(PearlFilter.deblock(dot), 0.7f, 0.3f), 32, 32);
        PearlFilter.Picture s100 = PearlFilter.upscale(detail(PearlFilter.deblock(dot), 1f, 0.45f), 32, 32);
        assertTrue(max(s0) > max(upscaled) + 0.05f);
        assertTrue(max(s100) > max(s0) + 0.01f);
        // The dark ring around it stays a fraction of the dot: at most a quarter at the default, two fifths at the top
        assertTrue("Sharpness 0: " + (0.5f - min(s0)) / 0.2f, min(s0) > 0.5f - 0.2f * 0.25f);
        assertTrue("Sharpness 100: " + (0.5f - min(s100)) / 0.2f, min(s100) > 0.5f - 0.2f * 0.4f);
    }

    @Test
    public void theHaloOfAHardEdgeIsBounded() {
        // A hard edge 0.2 | 0.8 upscaled 2x: beyond each side Pearl overshoots no more than its sharpen at the net's
        // strongest (without the gate) plus the clarity's soft limit (amount x knee) and the residual's bound
        PearlFilter.Picture edge = grey(24, 16, (x, y) -> x < 12 ? 0.2f : 0.8f);
        PearlFilter.Picture sharp = new PearlFilter.Picture(edge.width, edge.height);
        for (int y = 0; y < edge.height; y++) for (int x = 0; x < edge.width; x++) for (int c = 0; c < 3; c++)
            sharp.set(c, x, y, PearlFilter.sharpen(edge.at(c, x, y), edge.at(c, x, y - 1), edge.at(c, x - 1, y),
                    edge.at(c, x + 1, y), edge.at(c, x, y + 1), NacreNet.DETAIL_MAX));
        PearlFilter.Picture strongest = plain(sharp, 48, 32);
        float cap = (NacreNet.CLARITY_MAX + NacreNet.SHARPNESS_CLARITY) * PearlFilter.CLARITY_KNEE + NacreNet.RESIDUAL_MAX;
        for (float qn : QNS)
            for (int i = 0; i < 2; i++) {
                PearlFilter.Picture pearl = pearl(edge, 48, 32, i, qn);
                String at = "Sharpness " + i + ", qn " + qn + ": ";
                assertTrue(at + (0.2f - min(pearl)) / 0.6f, min(pearl) >= min(strongest) - cap);
                assertTrue(at + (max(pearl) - 0.8f) / 0.6f, max(pearl) <= max(strongest) + cap);
            }
    }

    @Test
    public void anEdgeBetweenBlackAndWhiteGetsNoRingFromTheDetailStep() {
        // No room below black or above white: the sharpen and the clarity leave it as the plain upscale has it
        PearlFilter.Picture edge = grey(24, 16, (x, y) -> x < 12 ? 0f : 1f);
        PearlFilter.Picture upscaled = plain(edge, 48, 32);
        for (float strength : new float[]{0f, 0.7f, NacreNet.DETAIL_MAX})
            assertArrayEquals(upscaled.planes[1],
                    PearlFilter.upscale(detail(PearlFilter.deblock(edge), strength, 0.95f), 48, 32).planes[1], 0f);
    }

    @Test
    public void theGateOpensBetweenOneAndSixCodeValuesScaledByTheNet() {
        assertEquals(0f, PearlFilter.gate(0f, 1f), 0f);
        assertEquals(0f, PearlFilter.gate(1f / 255f, 1f), 0f);
        assertEquals(0.5f, PearlFilter.gate(3.5f / 255f, 1f), 1e-6f);
        assertEquals(1f, PearlFilter.gate(6f / 255f, 1f), 0f);
        assertEquals(1f, PearlFilter.gate(0.5f, 1f), 0f);
        // At gate scale 2 it opens between 2 and 12 code values
        assertEquals(0f, PearlFilter.gate(2f / 255f, 2f), 0f);
        assertEquals(0.5f, PearlFilter.gate(7f / 255f, 2f), 1e-6f);
        assertEquals(1f, PearlFilter.gate(12f / 255f, 2f), 0f);
    }

    @Test
    public void theClaritysLocalMeanIsTheBoxMipReadBilinearly() {
        // A 9x6 luma ramp: level 2 is 2x1 (sizes rounded down, the odd last column left out), each texel a 4x4 mean
        PearlFilter.Picture ramp = grey(9, 6, (x, y) -> 0.1f * x / 8f + 0.02f * y);
        PearlFilter.Mip mip = PearlFilter.Mip.of(ramp, 2);
        assertEquals(2, mip.width);
        assertEquals(1, mip.height);
        assertEquals(ramp.luma(0, 0) + (0.1f * 1.5f / 8f) + 0.02f * 1.5f, mip.luma[0], 1e-6f);
        // Half way between the two texels' centres the read is their mean; beyond the outer centres it repeats the edge
        assertEquals((mip.luma[0] + mip.luma[1]) / 2f, mip.sample(0.5f, 0.5f), 1e-6f);
        assertEquals(mip.luma[0], mip.sample(0.1f, 0.5f), 1e-6f);
    }

    // ---------------------------------------------------------------- the shaders

    private static final Pattern SCALAR = Pattern.compile("const\\s+(?:float|int)\\s+(\\w+)\\s*=\\s*([-0-9.eE]+)\\s*;");

    private static String shader(String asset) throws IOException {
        return new String(Files.readAllBytes(new File("src/main/assets", asset).toPath()), StandardCharsets.UTF_8);
    }

    private static Map<String, Float> constants(String source) {
        Map<String, Float> found = new HashMap<>();
        Matcher m = SCALAR.matcher(source);
        while (m.find()) found.put(m.group(1), Float.parseFloat(m.group(2)));
        return found;
    }

    private static void assertConstants(String asset, Map<String, Float> expected) throws IOException {
        Map<String, Float> found = constants(shader(asset));
        assertEquals(asset, expected.keySet(), found.keySet());
        for (Map.Entry<String, Float> e : expected.entrySet())
            assertEquals(asset + " " + e.getKey(), e.getValue(), found.get(e.getKey()), Math.ulp(e.getValue()));
    }

    private static void assertLuma(String asset) throws IOException {
        Matcher m = Pattern.compile("const vec3 LUMA = vec3\\(([0-9.]+), ([0-9.]+), ([0-9.]+)\\);").matcher(shader(asset));
        assertTrue(asset, m.find());
        for (int c = 0; c < 3; c++) assertEquals(asset, PearlFilter.LUMA[c], Float.parseFloat(m.group(c + 1)), 0f);
    }

    @Test
    public void theShadersCarryTheReferencesConstants() throws IOException {
        Map<String, Float> deblock = new HashMap<>();
        deblock.put("BLOCK", (float) PearlFilter.BLOCK);
        deblock.put("BLOCK_STEP", PearlFilter.BLOCK_STEP);
        deblock.put("BLOCK_FLAT", PearlFilter.BLOCK_FLAT);
        deblock.put("BLOCK_SHIFT", PearlFilter.BLOCK_SHIFT);
        assertConstants(Pearl.DEBLOCK, deblock);
        assertLuma(Pearl.DEBLOCK);

        Map<String, Float> upscale = new HashMap<>();
        upscale.put("LOBE_FLAT", PearlFilter.LOBE_FLAT);
        upscale.put("LOBE_EDGE", PearlFilter.LOBE_EDGE);
        upscale.put("WINDOW", PearlFilter.WINDOW);
        upscale.put("DIRECTION_FLOOR", PearlFilter.DIRECTION_FLOOR);
        upscale.put("RATIO_FLOOR", PearlFilter.RATIO_FLOOR);
        upscale.put("GRAIN_TILE", (float) PearlSteps.GRAIN_TILE);
        upscale.put("GRAIN_DARK_LO", PearlSteps.GRAIN_DARK_LO);
        upscale.put("GRAIN_DARK_HI", PearlSteps.GRAIN_DARK_HI);
        assertConstants(Pearl.UPSCALE, upscale);
        Matcher taps = Pattern.compile("TAPS\\[12\\] = ivec2\\[12\\]\\(([^;]*)\\);").matcher(shader(Pearl.UPSCALE));
        assertTrue(taps.find());
        Matcher tap = Pattern.compile("ivec2\\((-?\\d+), (-?\\d+)\\)").matcher(taps.group(1));
        for (int[] expected : PearlFilter.TAPS) {
            assertTrue(tap.find());
            assertArrayEquals(expected, new int[]{Integer.parseInt(tap.group(1)), Integer.parseInt(tap.group(2))});
        }

        Map<String, Float> detail = new HashMap<>();
        detail.put("GATE_LOW", PearlFilter.GATE_LOW);
        detail.put("GATE_HIGH", PearlFilter.GATE_HIGH);
        detail.put("MAX_PEAK", SharpenOnly.MAX_PEAK);
        detail.put("MIN_MAX", SharpenOnly.MIN_MAX);
        detail.put("CLARITY_KNEE", PearlFilter.CLARITY_KNEE);
        detail.put("DETAIL_MAX", NacreNet.DETAIL_MAX);
        detail.put("GATE_SCALE", NacreNet.GATE_SCALE);
        detail.put("CLARITY_MAX", NacreNet.CLARITY_MAX);
        detail.put("RESIDUAL_MAX", NacreNet.RESIDUAL_MAX);
        detail.put("SHARPNESS_DETAIL", NacreNet.SHARPNESS_DETAIL);
        detail.put("SHARPNESS_CLARITY", NacreNet.SHARPNESS_CLARITY);
        detail.put("DEBAND_RADIUS", PearlSteps.DEBAND_RADIUS);
        detail.put("DEBAND_DITHER", PearlSteps.DEBAND_DITHER);
        assertConstants(Pearl.DETAIL, detail);
        assertLuma(Pearl.DETAIL);

        assertConstants(Pearl.MIX, Collections.singletonMap("DEBLOCK_MAX", NacreNet.DEBLOCK_MAX));
        Map<String, Float> smooth = new HashMap<>();
        smooth.put("SMOOTH_MAX", NacreNet.SMOOTH_MAX);
        smooth.put("CDEF_BLOCK", (float) PearlSteps.CDEF_BLOCK);
        smooth.put("CDEF_SECONDARY", PearlSteps.CDEF_SECONDARY);
        smooth.put("CDEF_DAMPING", PearlSteps.CDEF_DAMPING);
        smooth.put("CDEF_EDGE_LO", PearlSteps.CDEF_EDGE_LO);
        smooth.put("CDEF_EDGE_HI", PearlSteps.CDEF_EDGE_HI);
        assertConstants(Pearl.SMOOTH, smooth);
        assertLuma(Pearl.SMOOTH);
        assertLuma(Pearl.UPSCALE);
        assertConstants(Pearl.MEAN, Collections.singletonMap("CLARITY_LEVEL", (float) PearlFilter.CLARITY_LEVEL));
        assertLuma(Pearl.MEAN);

        Map<String, Float> features = new HashMap<>();
        features.put("FEATURES", (float) NacreNet.FEATURES);
        features.put("FEATURE_SCALE", NacreNet.FEATURE_SCALE);
        features.put("GRID", (float) NacreNet.GRID);
        assertConstants(Pearl.NET_FEATURES, features);
        assertLuma(Pearl.NET_FEATURES);
        // The net shaders take their weights at the marker line
        for (String net : new String[]{Pearl.NET_FEATURES, Pearl.NET_CONTEXT, Pearl.NET_HEADS})
            assertTrue(net, shader(net).contains("\n" + NacreNet.MARKER + "\n"));
    }
}

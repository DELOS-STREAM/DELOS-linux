package com.limelight.binding.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * DELOS Pearl's steps around the net (PearlSteps, the CPU reference of the step shaders): their behaviour on small
 * synthetic pictures, the reference against PyTorch ({@code tools/pearl/pearlsteps.py}, through
 * {@code resources/pearl_steps_golden.json} from {@code tools/pearl/steps_golden.py}), and the shaders' constants.
 */
public class PearlStepsTest {
    private interface Shade { float at(int x, int y); }

    private static PearlFilter.Picture grey(int w, int h, Shade shade) {
        PearlFilter.Picture p = new PearlFilter.Picture(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int c = 0; c < 3; c++) p.set(c, x, y, shade.at(x, y));
        return p;
    }

    private static float[] constant(int n, float v) {
        float[] a = new float[n];
        java.util.Arrays.fill(a, v);
        return a;
    }

    /** The largest |a - b| of the green planes over the pixels where {@code where} holds. */
    private static float largestDifference(PearlFilter.Picture a, PearlFilter.Picture b, Shade where) {
        float most = 0f;
        for (int y = 0; y < a.height; y++)
            for (int x = 0; x < a.width; x++)
                if (where.at(x, y) > 0f) most = Math.max(most, Math.abs(a.at(1, x, y) - b.at(1, x, y)));
        return most;
    }

    /** RMS of the green plane's difference from its 3x3 mean over a region: the fine detail there. */
    private static float fineEnergy(PearlFilter.Picture p, int x0, int y0, int x1, int y1) {
        double sum = 0;
        int n = 0;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) {
                float mean = 0f;
                for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) mean += p.at(1, x + i, y + j) / 9f;
                sum += (p.at(1, x, y) - mean) * (p.at(1, x, y) - mean);
                n++;
            }
        return (float) Math.sqrt(sum / n);
    }

    // ---------------------------------------------------------------- per frame

    @Test
    public void everyQuantiserStepIsOffWhileTheQuantiserIsUnknown() {
        assertEquals(0f, PearlSteps.sigma(0f), 0f);
        assertEquals(0f, PearlSteps.cdefStrength(0f, PearlSteps.CDEF_STRENGTH), 0f);
        assertEquals(0f, PearlSteps.debandThreshold(0f, 3f), 0f);
        // At QP 28 (Qstep 16): sigma 0.4 x 16^0.65 = 2.43 code values, CDEF at 4, deband (when on) at k code values
        assertEquals(0.4f * (float) Math.pow(16, 0.65) / 255f, PearlSteps.sigma(16f), 1e-7f);
        assertEquals(4f, PearlSteps.cdefStrength(16f, PearlSteps.CDEF_STRENGTH), 1e-6f);
        assertEquals(PearlSteps.CDEF_MAX, PearlSteps.cdefStrength(1000f, PearlSteps.CDEF_STRENGTH), 0f);
        assertEquals(3f / 255f, PearlSteps.debandThreshold(16f, 3f), 1e-7f);
        assertEquals(PearlSteps.DEBAND_MAX / 255f, PearlSteps.debandThreshold(200f, 3f), 1e-7f);
        // Deband and grain ship off, the QP gate scaling too
        assertEquals(0f, PearlSteps.debandThreshold(16f, PearlSteps.DEBAND_K), 0f);
        assertEquals(0f, PearlSteps.GRAIN_AMPLITUDE, 0f);
        assertEquals(1f, PearlSteps.qpScale(40f, 10f, PearlSteps.PEARL_QP_GATE_EXP), 0f);
    }

    @Test
    public void theQpGateScaleFollowsThePicturesQuantiserWithinItsBounds() {
        assertEquals(1.5f, PearlSteps.qpScale(24f, 16f, 1f), 1e-6f);
        assertEquals(PearlSteps.QP_SCALE_MAX, PearlSteps.qpScale(64f, 16f, 1f), 0f);
        assertEquals(PearlSteps.QP_SCALE_MIN, PearlSteps.qpScale(4f, 16f, 1f), 0f);
        assertEquals((float) Math.sqrt(2.0), PearlSteps.qpScale(32f, 16f, 0.5f), 1e-6f);
        assertEquals(1f, PearlSteps.qpScale(0f, 16f, 1f), 0f); // the picture's quantiser unknown
        // The deblocking keeps a 0.07 step on the grid at scale 1 and smooths it at scale 1.5 (limit 0.09)
        PearlFilter.Picture step = grey(16, 8, (x, y) -> x < 8 ? 0.4f : 0.47f);
        assertArrayEquals(step.planes[1], PearlFilter.deblock(step, 1f).planes[1], 0f);
        assertTrue(PearlFilter.deblock(step, 1.5f).at(1, 7, 3) > 0.4f);
    }

    // ---------------------------------------------------------------- CDEF

    /** A block's 16 x 16 window of lumas (with the apron). */
    private static float[] block(Shade shade) {
        float[] b = new float[256];
        for (int r = 0; r < 16; r++) for (int c = 0; c < 16; c++) b[r * 16 + c] = shade.at(c, r) / 255f;
        return b;
    }

    @Test
    public void theDirectionFollowsTheLinesOfTheBlock() {
        // Lines along each direction: columns (6), rows (2), the diagonals rising (0) and falling (4) to the right
        assertEquals(6, PearlSteps.cdefDirection(block((x, y) -> x % 4 < 2 ? 200f : 60f), 16));
        assertEquals(2, PearlSteps.cdefDirection(block((x, y) -> y % 4 < 2 ? 200f : 60f), 16));
        assertEquals(0, PearlSteps.cdefDirection(block((x, y) -> (x + y) % 4 < 2 ? 200f : 60f), 16));
        assertEquals(4, PearlSteps.cdefDirection(block((x, y) -> (x - y + 16) % 4 < 2 ? 200f : 60f), 16));
        // A flat block ties everywhere: the first direction
        assertEquals(0, PearlSteps.cdefDirection(block((x, y) -> 128f), 16));
    }

    @Test
    public void onlyBlocksNearAnEdgeAreFlagged() {
        // An edge between columns 19 and 20: only the block of columns 16..23 holds it; the blocks beside it reach 19
        // and 20 with their 4 px apron, each on its side
        PearlFilter.Picture edge = grey(40, 16, (x, y) -> x < 20 ? 0.2f : 0.6f);
        int[] codes = PearlSteps.cdefCodes(edge);
        assertEquals(5 * 2, codes.length);
        for (int by = 0; by < 2; by++) {
            assertEquals(0, codes[by * 5]);
            assertEquals(0, codes[by * 5 + 1]); // columns 8..15, apron to 19: all dark
            assertEquals(1 + 6, codes[by * 5 + 2]); // the edge, vertical
            assertEquals(0, codes[by * 5 + 3]); // columns 24..31, apron from 20: all bright
            assertEquals(0, codes[by * 5 + 4]);
        }
        // A step of 0.07 (below CDEF_EDGE_LO) is no edge for the filter
        assertEquals(0, PearlSteps.cdefCodes(grey(16, 8, (x, y) -> x < 8 ? 0.3f : 0.37f))[0]);
    }

    @Test
    public void constrainKeepsSmallDifferencesAndDropsLargeOnes() {
        assertEquals(2f, PearlSteps.constrain(2f, 6f), 1e-6f);
        assertEquals(-2f, PearlSteps.constrain(-2f, 6f), 1e-6f);
        // Strength 6, damping 4: above about 6 code values the tap stops counting
        assertEquals(0f, PearlSteps.constrain(40f, 6f), 0f);
        assertEquals(0f, PearlSteps.constrain(5f, 0f), 0f);
    }

    @Test
    public void ringingNextToAnEdgeShrinksAndTextureAwayFromEdgesStays() {
        // A hard edge between columns 19 and 20 with mosquito noise of +-3 code values along it (columns 16..23, the
        // sign changing row by row), and fine texture of +-3 code values far from it (columns 32..47)
        Shade ideal = (x, y) -> x < 20 ? 0.25f : 0.65f;
        Shade shade = (x, y) -> {
            float v = ideal.at(x, y);
            if (x >= 16 && x < 24) v += (y % 2 == 0 ? 3f : -3f) / 255f;
            if (x >= 32) v += ((x / 2 + y / 2) % 2 == 0 ? 3f : -3f) / 255f;
            return v;
        };
        PearlFilter.Picture in = grey(48, 16, shade), clean = grey(48, 16, ideal);
        float[] m = constant(48 * 16, 0f);
        float strength = PearlSteps.cdefStrength(32f, PearlSteps.CDEF_STRENGTH);
        int[] codes = PearlSteps.cdefCodes(in);
        assertEquals(1 + 6, codes[2]); // the edge's block, vertical
        PearlFilter.Picture plain = PearlSteps.smooth(in, null, 0f, m);
        PearlFilter.Picture cdef = PearlSteps.smooth(in, codes, strength, m);
        assertArrayEquals(in.planes[1], plain.planes[1], 0f);
        // Within two pixels of the edge the noise drops to under a third
        Shade near = (x, y) -> x >= 18 && x < 22 && y >= 2 && y < 14 ? 1f : 0f;
        float before = largestDifference(in, clean, near), after = largestDifference(cdef, clean, near);
        assertEquals(3f / 255f, before, 1e-6f);
        assertTrue("ring " + after / before, after < before / 3f);
        // The texture far from the edge is untouched, the edge's step stays
        assertEquals(0f, largestDifference(in, cdef, (x, y) -> x >= 24 ? 1f : 0f), 0f);
        assertEquals(0.4f, cdef.at(1, 20, 8) - cdef.at(1, 19, 8), 0.01f);
        // Black stays black
        PearlFilter.Picture black = grey(24, 16, (x, y) -> 0f);
        assertArrayEquals(black.planes[1], PearlSteps.smooth(black, PearlSteps.cdefCodes(black), strength,
                constant(24 * 16, 0f)).planes[1], 0f);
    }

    // ---------------------------------------------------------------- still blend

    @Test
    public void aStillPictureIsBlendedWithThePreviousOneAndAMovedOneIsNot() {
        // The previous picture 3 code values darker everywhere; the right half of the new one moved (a step there)
        PearlFilter.Picture before = grey(32, 16, (x, y) -> 0.4f);
        PearlFilter.Picture now = grey(32, 16, (x, y) -> x >= 16 && y >= 8 ? 0.7f : 0.4f + 3f / 255f);
        PearlFilter.Picture shownBefore = grey(32, 16, (x, y) -> 0.4f);
        PearlFilter.Mip a = PearlFilter.Mip.of(now, 2), b = PearlFilter.Mip.of(before, 2);
        float[] change = PearlSteps.change(a, b);
        PearlFilter.Picture out = PearlSteps.still(now, shownBefore, change, a.width, a.height, 64f, PearlSteps.STILL_BLEND);
        // ...at Qstep 64 (t 4.4 code values) the 3 code values are still: half way to the previous picture
        assertEquals(0.4f + 1.5f / 255f, out.at(1, 2, 2), 1e-6f);
        // Next to the moved block nothing is blended
        assertEquals(0.7f, out.at(1, 24, 12), 1e-6f);
        // At Qstep 8 (2t 2.3 code values) the 3 code values are change: nothing is blended
        PearlFilter.Picture strict = PearlSteps.still(now, shownBefore, change, a.width, a.height, 8f, PearlSteps.STILL_BLEND);
        assertEquals(0.4f + 3f / 255f, strict.at(1, 2, 2), 1e-6f);
        // Without the quantiser, nothing either
        assertArrayEquals(now.planes[1], PearlSteps.still(now, shownBefore, change, a.width, a.height, 0f,
                PearlSteps.STILL_BLEND).planes[1], 0f);
    }

    // ---------------------------------------------------------------- detail carry

    /** Fine texture of +-amplitude code values (a 2 px checker) on mid grey, shifted right by {@code shift} px. */
    private static PearlFilter.Picture texture(int w, int h, float amplitude, int shift) {
        return grey(w, h, (x, y) -> 0.45f + ((((x - shift) / 2) + (y / 2)) % 2 == 0 ? amplitude : -amplitude) / 255f);
    }

    @Test
    public void theHistorysFinerDetailIsCarriedWhereItAgrees() {
        int w = 32, h = 16, n = w * h;
        PearlFilter.Picture sharp = texture(w, h, 6f, 0), soft = texture(w, h, 2f, 0);
        float[] open = constant(n, 1f), shut = constant(n, 0f);
        int[] zero = new int[n];
        float q = 20f;
        PearlFilter.Picture carried = PearlSteps.carry(soft, open, sharp, zero, zero, q, PearlSteps.CARRY_WEIGHT);
        float before = fineEnergy(soft, 2, 2, w - 2, h - 2), after = fineEnergy(carried, 2, 2, w - 2, h - 2);
        assertTrue("carried " + after / before, after > before * 1.5f);
        // Never more than CARRY_LIMIT per pixel
        assertTrue(largestDifference(soft, carried, (x, y) -> 1f) <= PearlSteps.CARRY_LIMIT + 1e-6f);
        // Nothing where the gate is shut, where the history has less detail, or without the quantiser
        assertArrayEquals(soft.planes[1], PearlSteps.carry(soft, shut, sharp, zero, zero, q, PearlSteps.CARRY_WEIGHT).planes[1], 0f);
        assertArrayEquals(sharp.planes[1], PearlSteps.carry(sharp, open, soft, zero, zero, q, PearlSteps.CARRY_WEIGHT).planes[1], 0f);
        assertArrayEquals(soft.planes[1], PearlSteps.carry(soft, open, sharp, zero, zero, 0f, PearlSteps.CARRY_WEIGHT).planes[1], 0f);
        // A different picture (the coarse bands disagree) carries nothing
        PearlFilter.Picture other = grey(w, h, (x, y) -> 0.6f + ((((x / 2) + (y / 2)) % 2 == 0 ? 6f : -6f) / 255f));
        assertArrayEquals(soft.planes[1], PearlSteps.carry(soft, open, other, zero, zero, q, PearlSteps.CARRY_WEIGHT).planes[1], 0f);
    }

    @Test
    public void theMotionLinesTheHistoryUp() {
        // The history is the sharp texture 2 px to the left of where it is now: with the motion (content was 2 px left,
        // vx -2) its detail is carried in phase; read in place it is in the opposite phase and lowers the detail
        int w = 32, h = 16, n = w * h;
        PearlFilter.Picture now = texture(w, h, 2f, 2), before = texture(w, h, 6f, 0);
        float[] open = constant(n, 1f);
        int[] left = constant2(n, -2), zero = new int[n];
        float base = fineEnergy(now, 4, 2, w - 4, h - 2);
        float aligned = fineEnergy(PearlSteps.carry(now, open, before, left, zero, 20f, PearlSteps.CARRY_WEIGHT), 4, 2, w - 4, h - 2);
        float misaligned = fineEnergy(PearlSteps.carry(now, open, before, zero, zero, 20f, PearlSteps.CARRY_WEIGHT), 4, 2, w - 4, h - 2);
        assertTrue("aligned " + aligned / base, aligned > base * 1.5f);
        assertTrue("misaligned " + misaligned / base, misaligned < aligned * 0.8f);
    }

    private static int[] constant2(int n, int v) {
        int[] a = new int[n];
        java.util.Arrays.fill(a, v);
        return a;
    }

    // ---------------------------------------------------------------- deband and grain

    @Test
    public void debandSmoothsBandingStepsAndLeavesTexture() {
        // Bands one code value high every 12 px, a strong checker on the right, black at the bottom
        PearlFilter.Picture bands = grey(96, 64, (x, y) -> y >= 40 ? 0f
                : x < 64 ? 0.3f + (x / 12) / 255f : ((x + y) % 2 == 0 ? 0.6f : 0.4f));
        float[] rgb = new float[3];
        float threshold = PearlSteps.debandThreshold(32f, 3f);
        // The band edge at column 24 (1 code value): the means of five columns either side, over rows 8..31
        float left = 0f, right = 0f;
        for (int y = 8; y < 32; y++)
            for (int i = 0; i < 5; i++) {
                PearlSteps.deband(bands, 19 + i, y, threshold, rgb);
                left += rgb[1] / 120f;
                PearlSteps.deband(bands, 24 + i, y, threshold, rgb);
                right += rgb[1] / 120f;
            }
        assertTrue("step " + (right - left) * 255f, (right - left) * 255f < 0.6f);
        for (int x = 70; x < 90; x++) {
            PearlSteps.deband(bands, x, 20, threshold, rgb);
            assertEquals(bands.at(1, x, 20), rgb[1], 0f);
        }
        // A perfectly flat area (black, beyond the taps' reach of anything else) gets no dither
        for (int x = 0; x < 96; x++) {
            PearlSteps.deband(bands, x, 60, threshold, rgb);
            assertEquals(0f, rgb[1], 0f);
        }
        // The pattern is fixed: the same pixel gives the same value every time
        float[] again = new float[3];
        PearlSteps.deband(bands, 30, 21, threshold, rgb);
        PearlSteps.deband(bands, 30, 21, threshold, again);
        assertArrayEquals(rgb, again, 0f);
    }

    @Test
    public void grainLandsOnSmearedTextureOnlyAndNotOnBlack() {
        // Left: flat; middle: soft blobs (mid-sized structure, no fine band); right: black
        PearlFilter.Picture p = grey(48, 16, (x, y) -> x < 16 ? 0.5f : x < 32
                ? 0.5f + 0.08f * (float) (Math.sin(x * Math.PI / 6) * Math.sin(y * Math.PI / 6)) : 0f);
        float[] smear = PearlSteps.grainSmear(p, 16f);
        PearlFilter.Picture out = PearlSteps.grain(p, smear, 24, 8, 3f / 255f, 7);
        assertEquals(0f, largestDifference(p, out, (x, y) -> x < 10 || x >= 38 ? 1f : 0f), 0f);
        assertTrue(largestDifference(p, out, (x, y) -> x >= 18 && x < 30 ? 1f : 0f) > 0.5f / 255f);
        assertArrayEquals(p.planes[1], PearlSteps.grain(p, smear, 24, 8, 0f, 7).planes[1], 0f);
        // The tile is unit RMS and its offset moves every picture
        double energy = 0;
        for (float v : PearlSteps.grainTile()) energy += v * v;
        assertEquals(1.0, Math.sqrt(energy / (PearlSteps.GRAIN_TILE * PearlSteps.GRAIN_TILE)), 1e-4);
        assertTrue(!java.util.Arrays.equals(PearlSteps.grainOffset(1), PearlSteps.grainOffset(2)));
    }

    // ---------------------------------------------------------------- the whole picture

    private static final PearlNet NET;

    static {
        try {
            NET = PearlNetTest.shipped();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void withoutTheQuantiserPearlIsAsBefore() {
        PearlFilter.Picture in = synthetic(7, 32, 24);
        PearlSteps.History history = new PearlSteps.History();
        float qn = PearlQuality.normalised(0.16f);
        for (int frame = 0; frame < 2; frame++) {
            PearlFilter.Picture steps = PearlSteps.frame(in, 48, 36, 0f, 1f, NET, false, qn, 0f, 0f, history,
                    new int[32 * 24], new int[32 * 24], frame, new PearlSteps.Tuning());
            assertArrayEquals(PearlFilter.run(in, 48, 36, 0f, 1f, NET, false, qn).planes[1], steps.planes[1], 0f);
        }
    }

    @Test
    public void blackStaysBlackAndFlatStaysFlatWithEveryStepOn() {
        PearlSteps.Tuning all = new PearlSteps.Tuning();
        all.grain = 1.5f / 255f;
        all.deband = 3f;
        all.qpGateExp = 1f;
        for (boolean hdr : new boolean[]{false, true})
            for (float level : new float[]{0f, 0.37f}) {
                PearlFilter.Picture in = grey(32, 16, (x, y) -> level);
                PearlSteps.History history = new PearlSteps.History();
                for (int frame = 0; frame < 3; frame++) {
                    PearlFilter.Picture out = PearlSteps.frame(in, 48, 24, 1f, 1f, NET, hdr, 0f, 20f, 28f, history,
                            new int[32 * 16], new int[32 * 16], frame, all);
                    for (float v : out.planes[1]) {
                        if (level == 0f) assertEquals(0f, v, 0f);
                        else assertEquals(level, v, 0.3f / 255f);
                    }
                }
            }
    }

    // ---------------------------------------------------------------- against PyTorch

    private static final float[] GAIN = {1f, 0.9f, 0.8f}, OFFSET = {0f, 0.03f, 0.05f};

    /** steps_golden.synthetic: an 8-bit picture with an edge, ringing, texture, a ramp and the hash's noise. */
    static PearlFilter.Picture synthetic(int seed, int w, int h) {
        PearlFilter.Picture p = new PearlFilter.Picture(w, h);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                double base = (x < 0.45 * w ? 0.25 : 0.7) + (Math.abs(x - 0.45 * w) < 4 ? 0.04 * Math.sin(x * 1.7) : 0.0);
                if (x > 0.7 * w && y > 0.3 * h) base += 0.03 * Math.sin(x * 2.1) * Math.cos(y * 1.3);
                base += 0.1 * y / h;
                for (int c = 0; c < 3; c++) {
                    double noise = (PearlSteps.unit(PearlSteps.hash(x, y, seed * 3 + c)) - 0.5) * 3 / 255;
                    double v = Math.min(Math.max(base * GAIN[c] + OFFSET[c] + noise, 0.0), 1.0);
                    p.set(c, x, y, (float) (Math.floor(v * 255 + 0.5) / 255));
                }
            }
        return p;
    }

    private static final class Golden {
        int width, height;
        int[] codes, grainOffset;
        int[][] hashes;
        float cdefStrength, meanQstep, debandThreshold;
        float[] smoothed, change, still, carry, deband, smear, grainTile, grained;
    }

    private static Golden golden() throws IOException {
        return new Gson().fromJson(new String(Files.readAllBytes(new File("src/test/resources/pearl_steps_golden.json")
                .toPath()), StandardCharsets.UTF_8), Golden.class);
    }

    private static void assertPicture(String what, float[] expected, PearlFilter.Picture actual, float tolerance) {
        int n = actual.width * actual.height;
        assertEquals(what, expected.length, 3 * n);
        float most = 0f;
        for (int c = 0; c < 3; c++) for (int i = 0; i < n; i++) most = Math.max(most, Math.abs(expected[c * n + i] - actual.planes[c][i]));
        assertTrue(what + ": " + most * 255f + " code values", most <= tolerance);
    }

    @Test
    public void theReferenceMatchesPyTorch() throws IOException {
        Golden g = golden();
        int w = g.width, h = g.height, n = w * h;
        for (int[] e : g.hashes) assertEquals(e[3], PearlSteps.hash(e[0], e[1], e[2]));
        PearlFilter.Picture x1 = synthetic(1, w, h);
        int[] codes = PearlSteps.cdefCodes(x1);
        assertArrayEquals(g.codes, codes);
        float[] m = new float[n];
        for (int i = 0; i < n; i++) m[i] = (float) (0.2 + 0.2 * Math.sin(i / 7.0));
        assertPicture("smoothed", g.smoothed, PearlSteps.smooth(x1, codes, g.cdefStrength, m), 2e-6f);

        PearlFilter.Picture before = synthetic(2, w, h), now = synthetic(2, w, h), right = synthetic(3, w, h);
        for (int c = 0; c < 3; c++) for (int y = 0; y < h; y++) for (int x = w / 2; x < w; x++) now.set(c, x, y, right.at(c, x, y));
        PearlFilter.Mip a = PearlFilter.Mip.of(now, 2), b = PearlFilter.Mip.of(before, 2);
        float[] change = PearlSteps.change(a, b);
        assertArrayEquals(g.change, change, 2e-6f);
        assertPicture("still", g.still, PearlSteps.still(now, before, change, a.width, a.height, g.meanQstep,
                PearlSteps.STILL_BLEND), 2e-6f);

        float[] gate = new float[n];
        int[] vx = new int[n], vy = new int[n];
        for (int i = 0; i < n; i++) {
            gate[i] = i % 5 / 4f;
            vx[i] = (i % w) / 8 % 3 - 1;
            vy[i] = (i / w) / 8 % 2;
        }
        assertPicture("carry", g.carry, PearlSteps.carry(synthetic(4, w, h), gate, synthetic(5, w, h), vx, vy,
                g.meanQstep, PearlSteps.CARRY_WEIGHT), 2e-6f);

        PearlFilter.Picture debanded = new PearlFilter.Picture(w, h);
        float[] rgb = new float[3];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                PearlSteps.deband(x1, x, y, g.debandThreshold, rgb);
                for (int c = 0; c < 3; c++) debanded.set(c, x, y, rgb[c]);
            }
        assertPicture("deband", g.deband, debanded, 1e-5f);

        PearlFilter.Picture fin = synthetic(6, w, h);
        float[] smear = PearlSteps.grainSmear(fin, g.meanQstep);
        assertArrayEquals(g.smear, smear, 2e-6f);
        float[] tile = PearlSteps.grainTile();
        for (int i = 0; i < g.grainTile.length; i++) assertEquals(g.grainTile[i], tile[i], 2e-5f);
        assertArrayEquals(g.grainOffset, PearlSteps.grainOffset(5));
        int bw = w * 3 / 2, bh = h * 3 / 2;
        PearlFilter.Picture big = new PearlFilter.Picture(bw, bh);
        for (int c = 0; c < 3; c++)
            for (int y = 0; y < bh; y++)
                for (int x = 0; x < bw; x++)
                    big.set(c, x, y, PearlFilter.bilinear(fin.planes[c], w, h, (x + 0.5f) / bw, (y + 0.5f) / bh));
        assertPicture("grain", g.grained, PearlSteps.grain(big, smear, (w + 1) / 2, (h + 1) / 2, 3f / 255f, 5), 2e-5f);
    }

    // ---------------------------------------------------------------- the shaders

    private static final Pattern SCALAR = Pattern.compile("const\\s+(?:float|int)\\s+(\\w+)\\s*=\\s*([-0-9.eE]+)\\s*;");

    private static String shader(String asset) throws IOException {
        return new String(Files.readAllBytes(new File("src/main/assets", asset).toPath()), StandardCharsets.UTF_8);
    }

    private static void assertConstants(String asset, Map<String, Float> expected) throws IOException {
        Map<String, Float> found = new HashMap<>();
        Matcher m = SCALAR.matcher(shader(asset));
        while (m.find()) found.put(m.group(1), Float.parseFloat(m.group(2)));
        assertEquals(asset, expected.keySet(), found.keySet());
        for (Map.Entry<String, Float> e : expected.entrySet())
            assertEquals(asset + " " + e.getKey(), e.getValue(), found.get(e.getKey()), Math.ulp(e.getValue()));
    }

    @Test
    public void theStepShadersCarryTheReferencesConstants() throws IOException {
        assertConstants(Pearl.CDEF_STATS, java.util.Collections.singletonMap("CDEF_CELL", (float) PearlSteps.CDEF_CELL));
        assertConstants(Pearl.CDEF_DIR, java.util.Collections.singletonMap("CDEF_EDGE_LO", PearlSteps.CDEF_EDGE_LO));
        // Two cells per block each way, the cells around the block its apron
        assertEquals(PearlSteps.CDEF_BLOCK, 2 * PearlSteps.CDEF_CELL);
        assertEquals(PearlSteps.CDEF_APRON, PearlSteps.CDEF_CELL);
        Matcher lines = Pattern.compile("LINES\\[8\\] = ivec2\\[8\\]\\(([^;]*)\\);").matcher(shader(Pearl.CDEF_DIR));
        assertTrue(lines.find());
        Matcher dirs = Pattern.compile("CDEF_DIRS\\[8\\] = ivec4\\[8\\]\\(([^;]*)\\);").matcher(shader(Pearl.SMOOTH));
        assertTrue(dirs.find());
        Matcher line = Pattern.compile("ivec2\\((-?\\d+), (-?\\d+)\\)").matcher(lines.group(1));
        Matcher dir = Pattern.compile("ivec4\\((-?\\d+), (-?\\d+), (-?\\d+), (-?\\d+)\\)").matcher(dirs.group(1));
        for (int[] expected : PearlSteps.CDEF_DIRS) {
            assertTrue(line.find());
            assertArrayEquals(new int[]{expected[2], expected[3]}, new int[]{Integer.parseInt(line.group(1)), Integer.parseInt(line.group(2))});
            assertTrue(dir.find());
            for (int k = 0; k < 4; k++) assertEquals(expected[k], Integer.parseInt(dir.group(k + 1)));
        }

        Map<String, Float> change = new HashMap<>();
        assertConstants(Pearl.CHANGE, change);

        Map<String, Float> carry = new HashMap<>();
        carry.put("CARRY_LIMIT", PearlSteps.CARRY_LIMIT);
        carry.put("CARRY_ENERGY_LO", PearlSteps.CARRY_ENERGY_LO);
        carry.put("CARRY_ENERGY_HI", PearlSteps.CARRY_ENERGY_HI);
        carry.put("CARRY_FLOOR", PearlSteps.CARRY_FLOOR);
        assertConstants(Pearl.CARRY, carry);

        assertConstants(Pearl.GRAIN_MEASURE, new HashMap<>());
        Map<String, Float> detect = new HashMap<>();
        detect.put("GRAIN_MID_LO", PearlSteps.GRAIN_MID_LO);
        detect.put("GRAIN_MID_HI", PearlSteps.GRAIN_MID_HI);
        detect.put("GRAIN_RATIO_LO", PearlSteps.GRAIN_RATIO_LO);
        detect.put("GRAIN_RATIO_HI", PearlSteps.GRAIN_RATIO_HI);
        detect.put("GRAIN_EDGE_LO", PearlSteps.GRAIN_EDGE_LO);
        detect.put("GRAIN_EDGE_HI", PearlSteps.GRAIN_EDGE_HI);
        detect.put("GRAIN_FLOOR", PearlSteps.GRAIN_FLOOR);
        assertConstants(Pearl.GRAIN_DETECT, detect);

        for (String asset : new String[]{Pearl.CDEF_STATS, Pearl.SMOOTH, Pearl.CARRY, Pearl.GRAIN_MEASURE, Pearl.DETAIL}) {
            Matcher luma = Pattern.compile("const vec3 LUMA = vec3\\(([0-9.]+), ([0-9.]+), ([0-9.]+)\\);").matcher(shader(asset));
            assertTrue(asset, luma.find());
            for (int c = 0; c < 3; c++) assertEquals(asset, PearlFilter.LUMA[c], Float.parseFloat(luma.group(c + 1)), 0f);
        }
        // Pearl compiles the deband's and the grain's code in at the options line only while they are on
        assertTrue(shader(Pearl.DETAIL).contains("\n" + Pearl.OPTIONS + " ") && shader(Pearl.DETAIL).contains("#ifdef PEARL_DEBAND"));
        assertTrue(shader(Pearl.UPSCALE).contains("\n" + Pearl.OPTIONS + " ") && shader(Pearl.UPSCALE).contains("#ifdef PEARL_GRAIN"));
        // The hash's multipliers are the reference's
        for (String asset : new String[]{Pearl.DETAIL})
            for (String k : new String[]{"0x8DA6B343u", "0xD8163841u", "0xCB1AB31Fu", "0x7FEB352Du", "0x846CA68Bu"})
                assertTrue(asset + " " + k, shader(asset).contains(k));
    }
}

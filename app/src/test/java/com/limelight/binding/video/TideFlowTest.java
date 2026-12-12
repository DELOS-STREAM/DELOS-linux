package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** DELOS Tide's own motion (TideFlow.Reference, the GPU passes' arithmetic): the vectors it finds on pictures with a known motion. */
public class TideFlowTest {
    private static final int W = 240, H = 136;

    /** The share of the inner cells (three cells off each edge) whose vector is within half a luma px of the content's motion. */
    private static float within(double dx, double dy, float[] field) {
        int cw = W / TideFlow.BLOCK, ch = H / TideFlow.BLOCK, good = 0, all = 0;
        for (int cy = 3; cy < ch - 3; cy++) {
            for (int cx = 3; cx < cw - 3; cx++) {
                // The vectors point where the content was in the older picture; Tide reads them with TideFlow.SIGN
                double ex = field[(cy * cw + cx) * 2] * TideFlow.SIGN - dx, ey = field[(cy * cw + cx) * 2 + 1] * TideFlow.SIGN - dy;
                all++;
                if (Math.hypot(ex, ey) < 0.5) good++;
            }
        }
        return good / (float) all;
    }

    /** The field from a picture to the same picture moved by [dx], [dy] luma px. */
    private static float[] estimate(double dx, double dy) {
        float[] older = new float[W * H], newer = new float[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                older[y * W + x] = TideFlow.Reference.r8(scene(x, y));
                newer[y * W + x] = TideFlow.Reference.r8(scene(x - dx, y - dy));
            }
        }
        return TideFlow.Reference.estimate(TideFlow.Reference.pyramid(newer, W, H), TideFlow.Reference.pyramid(older, W, H), W, H);
    }

    @Test
    public void followsASlowPanToAFractionOfAPixel() {
        assertEquals(1f, within(2.5, -1.25, estimate(2.5, -1.25)), 0f);
    }

    @Test
    public void followsMotionBeyondTheFineLevelsFromTheCoarseSearch() {
        assertTrue(within(13, 6, estimate(13, 6)) >= 0.95f);
        // Near the coarse search's reach (±24 luma px): most blocks still find it
        assertTrue(within(-20, 9, estimate(-20, 9)) >= 0.8f);
    }

    @Test
    public void aStillPictureHasNoMotion() {
        for (float v : estimate(0, 0)) assertEquals(0f, v, 0f);
    }

    @Test
    public void aFlatPictureKeepsNoMotion() {
        float[] flat = new float[W * H];
        java.util.Arrays.fill(flat, 0.5f);
        float[][] pyramid = TideFlow.Reference.pyramid(flat, W, H);
        for (float v : TideFlow.Reference.estimate(pyramid, pyramid, W, H)) assertEquals(0f, v, 0f);
    }

    @Test
    public void theLumaIsHalfThePictureInWholeBlocks() {
        // 1920 × 1080: the Odin driver's 960 × 536 luma and its 120 × 67 field
        assertEquals(960, TideFlow.lumaWidth(1920));
        assertEquals(536, TideFlow.lumaHeight(1080));
        assertEquals(67, TideFlow.lumaHeight(1080) / TideFlow.BLOCK);
        assertEquals(TideFlow.BLOCK, TideFlow.lumaWidth(10));
    }

    /** Smooth value noise at three scales (a textured scene with detail at every block). */
    private static float scene(double x, double y) {
        return 0.15f + 0.45f * noise(x, y, 9, 1) + 0.3f * noise(x, y, 4, 2) + 0.1f * noise(x, y, 23, 3);
    }

    private static float noise(double x, double y, int cell, int seed) {
        double fx = x / cell, fy = y / cell;
        int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
        double tx = fx - ix, ty = fy - iy;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        return (float) ((hash(ix, iy, seed) * (1 - tx) + hash(ix + 1, iy, seed) * tx) * (1 - ty)
                + (hash(ix, iy + 1, seed) * (1 - tx) + hash(ix + 1, iy + 1, seed) * tx) * ty);
    }

    private static double hash(int x, int y, int seed) {
        int n = x * 374761393 + y * 668265263 + seed * 1442695041;
        n = (n ^ (n >>> 13)) * 1274126177;
        n ^= n >>> 16;
        return (n & 1023) / 1023.0;
    }
}

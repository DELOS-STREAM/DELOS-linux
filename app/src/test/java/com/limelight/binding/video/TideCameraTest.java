package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class TideCameraTest {
    private static final double LW = 960, LH = 536;

    /** The search grid's block centres (32 luma px blocks, 30 × 16). */
    private static double[][] grid() {
        double[] x = new double[480], y = new double[480];
        for (int j = 0; j < 16; j++) for (int i = 0; i < 30; i++) { x[j * 30 + i] = (i + .5) * 32; y[j * 30 + i] = (j + .5) * 32; }
        return new double[][]{x, y};
    }

    /** A camera turning fast and rolling a little: a homography, its motion at the grid, a third of the vectors replaced by noise. */
    @Test
    public void recoversAFastTurnDespiteWrongVectors() {
        double[] truth = {0.995, -0.02, -0.07, 0.02, 0.995, 0.03, 0.01, -0.005};
        double[][] g = grid();
        double[] vx = new double[480], vy = new double[480], w = new double[480], v = new double[2];
        Random random = new Random(7);
        for (int i = 0; i < 480; i++) {
            TideCameraFit.motion(truth, g[0][i], g[1][i], LW, LH, v);
            boolean wrong = i % 3 == 0;
            vx[i] = wrong ? random.nextDouble() * 140 - 70 : v[0] + random.nextGaussian() * 0.5;
            vy[i] = wrong ? random.nextDouble() * 110 - 55 : v[1] + random.nextGaussian() * 0.5;
            w[i] = 0.5 + random.nextDouble() * 0.5;
        }
        double[] h = TideCameraFit.fitCamera(vx, vy, g[0], g[1], w, LW, LH);
        double[] got = new double[2];
        for (int i = 0; i < 480; i++) {
            TideCameraFit.motion(truth, g[0][i], g[1][i], LW, LH, v);
            TideCameraFit.motion(h, g[0][i], g[1][i], LW, LH, got);
            assertEquals(v[0], got[0], 1.0);
            assertEquals(v[1], got[1], 1.0);
        }
        TideCameraFit.motion(truth, LW / 2, LH / 2, LW, LH, v);
        assertTrue("the turn is beyond the driver's reach", Math.abs(v[0]) > TideCameraFit.CAP_X);
    }

    /** Vectors no model can explain within the search's reach (a scene cut): the fit falls back to a plain shift inside it. */
    @Test
    public void fallsBackToAShiftWithinReachOnNoise() {
        double[][] g = grid();
        double[] vx = new double[480], vy = new double[480], w = new double[480], got = new double[2];
        Random random = new Random(3);
        for (int i = 0; i < 480; i++) {
            vx[i] = (g[0][i] - LW / 2) * 0.6 + random.nextGaussian() * 40;
            vy[i] = (g[1][i] - LH / 2) * -0.6 + random.nextGaussian() * 40;
            w[i] = 1;
        }
        double[] h = TideCameraFit.fitCamera(vx, vy, g[0], g[1], w, LW, LH);
        for (int i = 0; i < 480; i++) {
            TideCameraFit.motion(h, g[0][i], g[1][i], LW, LH, got);
            assertTrue(Math.abs(got[0]) <= TideCameraFit.LIMIT_X && Math.abs(got[1]) <= TideCameraFit.LIMIT_Y);
        }
    }
}

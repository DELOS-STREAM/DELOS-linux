package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Supersampling only for native-size input that fits the GPU's limits, and the PyroWave present line in the stats. */
public class SgsrPlanLimitsTest {
    @Test public void supersamplingNeedsNativeInputAndRoomOnTheGpu() {
        assertTrue(SgsrDimensions.plan(1920, 1080, 1920, 1080, 16384, 1).isSupersampling());
        SgsrDimensions.Plan two = SgsrDimensions.plan(1920, 1080, 1920, 1080, 16384, 2);
        assertEquals(3840, two.internalWidth);
        assertFalse("too wide for the texture limit", SgsrDimensions.plan(1920, 1080, 1920, 1080, 2048, 2).isSupersampling());
        assertFalse("too tall for the texture limit", SgsrDimensions.plan(1080, 1920, 1080, 1920, 2500, 1).isSupersampling());
        assertFalse("upscaled input is not supersampled", SgsrDimensions.plan(1280, 720, 1920, 1080, 16384, 1).isSupersampling());
        assertFalse("width matches, height does not", SgsrDimensions.plan(1920, 720, 1920, 1080, 16384, 1).isSupersampling());
        assertFalse(SgsrDimensions.isNativeInput(1920, 720, 1920, 1080));
        assertFalse(SgsrDimensions.isNativeInput(1280, 1080, 1920, 1080));
        assertEquals(1, SgsrDimensions.pyramidSize(4, 5));
    }

    @Test public void presentInfoNamesEveryModeAndTransform() {
        assertEquals("present=none", PyroWavePresentInfo.describe(-1, 3, 1));
        assertEquals("present=none", PyroWavePresentInfo.describe(2, -1, 1));
        assertEquals("present=FIFO_RELAXED images=3 preTransform=mirror", PyroWavePresentInfo.describe(3, 3, 0x10));
        assertEquals("IMMEDIATE", PyroWavePresentInfo.presentModeName(0));
        assertEquals("mode9", PyroWavePresentInfo.presentModeName(9));
        assertEquals("rotate90", PyroWavePresentInfo.transformName(0x2));
        assertEquals("rotate180", PyroWavePresentInfo.transformName(0x4));
        assertEquals("rotate270", PyroWavePresentInfo.transformName(0x8));
        assertEquals("inherit", PyroWavePresentInfo.transformName(0x100));
        assertEquals("other(64)", PyroWavePresentInfo.transformName(0x40));
    }
}

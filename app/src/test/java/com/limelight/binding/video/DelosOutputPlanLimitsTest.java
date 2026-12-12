package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Supersampling only for native-size input that fits the GPU's limits, and the PyroWave present line in the stats. */
public class DelosOutputPlanLimitsTest {
    @Test public void supersamplingNeedsNativeInputAndRoomOnTheGpu() {
        assertTrue(DelosOutputDimensions.plan(1920, 1080, 1920, 1080, 16384, 1).isSupersampling());
        DelosOutputDimensions.Plan two = DelosOutputDimensions.plan(1920, 1080, 1920, 1080, 16384, 2);
        assertEquals(3840, two.internalWidth);
        assertFalse("too wide for the texture limit", DelosOutputDimensions.plan(1920, 1080, 1920, 1080, 2048, 2).isSupersampling());
        assertFalse("too tall for the texture limit", DelosOutputDimensions.plan(1080, 1920, 1080, 1920, 2500, 1).isSupersampling());
        assertFalse("upscaled input is not supersampled", DelosOutputDimensions.plan(1280, 720, 1920, 1080, 16384, 1).isSupersampling());
        assertFalse("width matches, height does not", DelosOutputDimensions.plan(1920, 720, 1920, 1080, 16384, 1).isSupersampling());
        assertFalse(DelosOutputDimensions.isNativeInput(1920, 720, 1920, 1080));
        assertFalse(DelosOutputDimensions.isNativeInput(1280, 1080, 1920, 1080));
        assertEquals(1, DelosOutputDimensions.pyramidSize(4, 5));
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

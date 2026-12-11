package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DelosOutputDimensionsTest {
    @Test
    public void native1080pLevelOneUses1440pInternalTarget() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(1920, 1080, 1920, 1080, 8192, 1);
        assertTrue(plan.isSupersampling());
        assertEquals(2560, plan.internalWidth);
        assertEquals(1440, plan.internalHeight);
    }

    @Test
    public void native1080pLevelTwoUses4kInternalTarget() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(1920, 1080, 1920, 1080, 8192, 2);
        assertTrue(plan.isSupersampling());
        assertEquals(3840, plan.internalWidth);
        assertEquals(2160, plan.internalHeight);
    }

    @Test
    public void onePixelAspectFitDifferenceStillUsesSupersampling() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(1920, 1080, 1920, 1079, 8192, 2);
        assertTrue(plan.isSupersampling());
        assertEquals(3840, plan.internalWidth);
        assertEquals(2156, plan.internalHeight);
    }

    @Test
    public void lowerResolutionUsesDisplaySizedUpscaling() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(1280, 720, 1920, 1080, 8192, 2);
        assertFalse(plan.isSupersampling());
        assertEquals(1920, plan.internalWidth);
        assertEquals(1080, plan.internalHeight);
    }

    @Test
    public void native4kNeverAttempts8k() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(3840, 2160, 3840, 2160, 16384, 2);
        assertFalse(plan.isSupersampling());
        assertEquals(3840, plan.internalWidth);
        assertEquals(2160, plan.internalHeight);
    }

    @Test
    public void gpuTextureLimitDisablesSupersampling() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(1920, 1080, 1920, 1080, 2048, 2);
        assertFalse(plan.isSupersampling());
    }

    // The native PyroWave planner follows the same rules, with the same constants passed in at creation
    @Test
    public void streamLargerThanDisplayIsNeverSupersampled() {
        DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(2560, 1440, 1920, 1080, 8192, 1);
        assertFalse(plan.isSupersampling());
        assertEquals(1920, plan.internalWidth);
        assertEquals(1080, plan.internalHeight);
    }

    @Test
    public void nativeToleranceIsInclusive() {
        assertTrue(DelosOutputDimensions.isNativeInput(1920, 1080, 1920 + DelosOutputDimensions.NATIVE_TOLERANCE, 1080));
        assertFalse(DelosOutputDimensions.isNativeInput(1920, 1080, 1920 + DelosOutputDimensions.NATIVE_TOLERANCE + 1, 1080));
    }

    // The flow reads each level through its own size: these must be the sizes GLES gives the mip levels
    @Test
    public void pyramidLevelsHalveRoundedDown() {
        int[] expected = {1079, 539, 269, 134};
        for (int level = 0; level < expected.length; level++) {
            assertEquals(expected[level], DelosOutputDimensions.pyramidSize(1079, level));
        }
        assertEquals(1, DelosOutputDimensions.pyramidSize(4, 3));
    }

    @Test
    public void flowGridCoversEveryPixelOfItsLevel() {
        int[] grid = {135, 68, 34, 17};
        int[] groups = {17, 9, 5, 3};
        for (int level = 0; level < grid.length; level++) {
            assertEquals(grid[level], DelosOutputDimensions.flowGrid(1080, level));
            assertEquals(groups[level], DelosOutputDimensions.flowGroups(1080, level));
            assertTrue(DelosOutputDimensions.flowGrid(1080, level) * 8 >= DelosOutputDimensions.pyramidSize(1080, level));
            assertTrue(DelosOutputDimensions.flowGroups(1080, level) * 8 >= DelosOutputDimensions.flowGrid(1080, level));
        }
        assertEquals(240, DelosOutputDimensions.flowGrid(1920, 0));
        assertEquals(30, DelosOutputDimensions.flowGroups(1920, 0));
    }
}

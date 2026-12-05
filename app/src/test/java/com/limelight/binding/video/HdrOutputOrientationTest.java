package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/**
 * The HDR layer's stored picture, modelled in normalized buffer coordinates (u right, v down, as Android reads a buffer): GL
 * writes clip-space y = -1 into the buffer's first row, the source texture coordinate p shows the upright picture's point
 * (p.x, 1 - p.y), and a layer transform applies its mirrors first, then the clockwise quarter turn.
 */
public class HdrOutputOrientationTest {
    // Corners and an asymmetric inner point of the upright picture
    private static final float[][] POINTS = {{0, 0}, {1, 0}, {0, 1}, {1, 1}, {0.2f, 0.7f}};

    @Test public void everyOrientationShowsTheUprightPicture() {
        assertUpright(HdrOutputOrientation.LEGACY);
        for (int rotation = 0; rotation < 4; rotation++) assertUpright(HdrOutputOrientation.forDisplayRotation(rotation));
    }

    @Test public void aTurnedPictureNeedsNoRotationOnThePanel() {
        for (int rotation = 0; rotation < 4; rotation++) {
            HdrOutputOrientation orientation = HdrOutputOrientation.forDisplayRotation(rotation);
            int display = rotation == 0 ? 0 : rotation == 1 ? HdrOutputOrientation.ROT_90
                    : rotation == 2 ? HdrOutputOrientation.ROT_180 : HdrOutputOrientation.ROT_270;
            for (float[] point : POINTS) {
                // The display turns the layer by its rotation after the layer's own transform: together nothing is left
                float[] panel = apply(display, apply(orientation.layerTransform, point));
                assertArrayEquals("rotation " + rotation, point, panel, 1e-6f);
            }
        }
    }

    @Test public void aQuarterTurnSwapsTheStoredSize() {
        assertEquals(false, HdrOutputOrientation.forDisplayRotation(0).swapped);
        assertEquals(true, HdrOutputOrientation.forDisplayRotation(1).swapped);
        assertEquals(false, HdrOutputOrientation.forDisplayRotation(2).swapped);
        assertEquals(true, HdrOutputOrientation.forDisplayRotation(3).swapped);
        assertEquals(false, HdrOutputOrientation.LEGACY.swapped);
        // The landscape stream on a portrait panel (the Odin: display at ROTATION_90) is stored in the panel's orientation
        assertEquals(HdrOutputOrientation.ROT_270, HdrOutputOrientation.forDisplayRotation(1).layerTransform);
    }

    private static void assertUpright(HdrOutputOrientation orientation) {
        for (float[] point : POINTS) {
            // Where GL stores the upright point (a, b), then where the layer transform puts that stored point
            float[] p = {point[0], 1 - point[1]};
            float[] clip = HdrOutputOrientation.position(orientation.vertexMapping, p[0] * 2 - 1, p[1] * 2 - 1);
            float[] stored = {(clip[0] + 1) / 2, (clip[1] + 1) / 2};
            float[] shown = apply(orientation.layerTransform, stored);
            assertArrayEquals("mapping " + orientation.vertexMapping, point, shown, 1e-6f);
        }
    }

    /** An ANativeWindow transform applied to a point: mirrors first, then the clockwise quarter turn. */
    private static float[] apply(int transform, float[] point) {
        float u = point[0], v = point[1];
        if ((transform & HdrOutputOrientation.MIRROR_HORIZONTAL) != 0) u = 1 - u;
        if ((transform & HdrOutputOrientation.MIRROR_VERTICAL) != 0) v = 1 - v;
        if ((transform & HdrOutputOrientation.ROT_90) != 0) {
            float turned = 1 - v;
            v = u;
            u = turned;
        }
        return new float[] {u, v};
    }
}

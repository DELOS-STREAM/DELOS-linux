package com.limelight.binding.video;

/**
 * How the HDR output stage (SgsrRenderer's P010 child layer) stores its picture. GL writes rows bottom-up, so drawn as GL draws
 * it the picture is stored mirrored, which the layer's MIRROR_VERTICAL transform undoes ({@link #LEGACY}); the display then
 * still has to rotate the layer by the display's rotation. On the Odin's Qualcomm display a linear P010 layer that needs rotating
 * is not rotated by the display hardware itself: the composer first sets up a helper engine (IWE) and SurfaceFlinger composes
 * the screen on the GPU for about half a second, with its own HDR tone mapping, a brightness flash whenever a stage appears.
 * Stored in the panel's own orientation the layer needs no rotation: the output passes draw the picture turned (the GL flip
 * folded in) and the layer transform undoes exactly the display's rotation. Every orientation shows the same upright picture;
 * only the hardware's work differs.
 */
final class HdrOutputOrientation {
    // ANativeWindow transforms (android/native_window.h): flips first, then the 90 degree clockwise rotation
    static final int IDENTITY = 0;
    static final int MIRROR_HORIZONTAL = 1;
    static final int MIRROR_VERTICAL = 2;
    static final int ROT_90 = 4;
    static final int ROT_180 = MIRROR_HORIZONTAL | MIRROR_VERTICAL;
    static final int ROT_270 = ROT_180 | ROT_90;

    /** The picture stored as GL draws it, for outputs whose passes draw unturned (the stream arrival's). */
    static final HdrOutputOrientation LEGACY = new HdrOutputOrientation(0, false, MIRROR_VERTICAL);

    /** The output passes' vertex mapping, UPSCALE_VERTEX's {@code orient} (see {@link #position}); 0 draws as GL does. */
    final int vertexMapping;
    /** Whether the stored picture is the upright one turned a quarter, its width and height swapped. */
    final boolean swapped;
    /** The layer transform that turns the stored picture upright. */
    final int layerTransform;

    private HdrOutputOrientation(int vertexMapping, boolean swapped, int layerTransform) {
        this.vertexMapping = vertexMapping;
        this.swapped = swapped;
        this.layerTransform = layerTransform;
    }

    /** Stored in the panel's orientation while the display is at {@code surfaceRotation} (Surface.ROTATION_0 to _270). */
    static HdrOutputOrientation forDisplayRotation(int surfaceRotation) {
        switch (surfaceRotation & 3) {
            case 1: return new HdrOutputOrientation(2, true, ROT_270);
            case 2: return new HdrOutputOrientation(3, false, ROT_180);
            case 3: return new HdrOutputOrientation(4, true, ROT_90);
            default: return new HdrOutputOrientation(1, false, IDENTITY);
        }
    }

    /** The GLSL of the mapping, in UPSCALE_VERTEX: {@code q} is the quad corner in clip space, {@code orient} the mapping. */
    static final String GLSL = "vec2 o=orient==1?vec2(q.x,-q.y):orient==2?q.yx:orient==3?vec2(-q.x,q.y):orient==4?-q.yx:q;";

    /** The clip-space position {@link #GLSL} gives the corner {@code (qx, qy)}, for the tests. */
    static float[] position(int mapping, float qx, float qy) {
        switch (mapping) {
            case 1: return new float[] {qx, -qy};
            case 2: return new float[] {qy, qx};
            case 3: return new float[] {-qx, qy};
            case 4: return new float[] {-qy, -qx};
            default: return new float[] {qx, qy};
        }
    }
}

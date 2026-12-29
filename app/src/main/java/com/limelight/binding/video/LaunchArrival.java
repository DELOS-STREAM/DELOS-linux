package com.limelight.binding.video;

import com.limelight.shell.ui.HyperspaceConfig;

/** Pure, allocation-free arrival pose shared by MediaCodec, DELOS output and PyroWave. */
public final class LaunchArrival {
    public static final int POSE_FLOATS = 6;
    public static final int SCALE_X = 0;
    public static final int SCALE_Y = 1;
    public static final int SKEW = 2;
    public static final int WARP = 3;
    public static final int BLUR = 4;
    public static final int CHROMATIC = 5;
    public static final int DURATION_MS = HyperspaceConfig.OPENING_MS;
    public static final float SETTLE_START = HyperspaceConfig.STREAM_SETTLE_START;
    /** From here on the pass draws in every frame; before, once it has shown a picture, it rests behind the opaque tunnel. */
    public static final float DRAWN_FROM = .30f;
    /** The longest a running stream waits for the pass before it opens without it. */
    public static final long READY_WAIT_MS = 500L;
    public static final long COMPLETE_WAIT_MS = 1000L;
    public static final float MAX_BLUR_SOURCE_PIXELS = HyperspaceConfig.STREAM_BLUR;

    private LaunchArrival() { }

    /** Keep the real image pass idle while the tunnel is entirely opaque. */
    static boolean rests(boolean shown, float opening) {
        return shown && opening < DRAWN_FROM;
    }

    /** Negative/inactive, invalid, and completed progress always produce the exact direct pose. */
    public static void writePose(float opening, float[] target) {
        if (!(opening >= 0f && opening < 1f)) {
            target[SCALE_X] = 1f;
            target[SCALE_Y] = 1f;
            target[SKEW] = 0f;
            target[WARP] = 0f;
            target[BLUR] = 0f;
            target[CHROMATIC] = 0f;
            return;
        }
        float x = unit((opening - SETTLE_START) / (1f - SETTLE_START));
        float end = unit((x - .80f) / .20f);
        float envelope = Math.max(0f, 1f - end * end * end * (end * (end * 6f - 15f) + 10f));
        float residual = (float) (Math.exp(-HyperspaceConfig.STREAM_DECAY * x)
                * (1f + HyperspaceConfig.STREAM_DECAY * x)) * envelope;
        float spring = (float) (Math.exp(-HyperspaceConfig.STREAM_SPRING_DAMPING * x)
                * Math.sin(HyperspaceConfig.STREAM_SPRING_FREQUENCY * x)) * envelope;
        float scale = 1f + (HyperspaceConfig.STREAM_INITIAL_ZOOM - 1f) * residual
                + HyperspaceConfig.STREAM_SPRING_ZOOM * spring;
        float stretch = 1f + HyperspaceConfig.STREAM_SQUISH * spring;
        target[SCALE_X] = scale * stretch;
        target[SCALE_Y] = scale / stretch;
        target[SKEW] = (float) Math.tan(spring * .55 * Math.PI / 180.0);
        target[WARP] = HyperspaceConfig.STREAM_WARP * spring;
        target[BLUR] = HyperspaceConfig.STREAM_BLUR * residual;
        target[CHROMATIC] = (float) (HyperspaceConfig.STREAM_CHROMATIC * Math.sin(Math.PI * x)
                * Math.exp(-1.2 * x)) * envelope;
    }


    private static float unit(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}

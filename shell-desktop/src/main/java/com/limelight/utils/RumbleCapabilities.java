package com.limelight.utils;

import com.limelight.shell.platform.Context;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/RumbleCapabilities.java. A PC has no built-in vibrator
 * (controllers rumble through the stream), so it reports none and no amplitude control.
 */
public final class RumbleCapabilities {
    private static final RumbleCapabilities NONE = new RumbleCapabilities(0, false);

    public final int vibratorCount;
    public final boolean amplitudeControl;

    public RumbleCapabilities(int vibratorCount, boolean amplitudeControl) {
        this.vibratorCount = vibratorCount;
        this.amplitudeControl = amplitudeControl;
    }

    /** Why a technique cannot run on a device; the screens turn it into a sentence (see {@code RumbleText.kt}). */
    public enum Unavailable {
        /** The vibrator has no amplitude control, which the pulse technique needs. */
        NO_AMPLITUDE_CONTROL
    }

    /** Why [technique] cannot run here, or null when it can. */
    public Unavailable unavailableReason(RumbleTechnique technique) {
        return unavailableReason(technique, amplitudeControl);
    }

    /** Why [technique] cannot run on a vibrator with or without amplitude control, or null when it can. */
    static Unavailable unavailableReason(RumbleTechnique technique, boolean amplitudeControl) {
        return technique.isPulse() && !amplitudeControl ? Unavailable.NO_AMPLITUDE_CONTROL : null;
    }

    public static RumbleCapabilities get(Context context) {
        return NONE;
    }
}

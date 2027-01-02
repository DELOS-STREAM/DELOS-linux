package com.limelight.binding.audio;

import java.util.function.BooleanSupplier;

final class AudioBackendChoice {
    private AudioBackendChoice() {}

    static boolean useAAudio(boolean enabled, int channels, boolean effects, int sdk, BooleanSupplier open) {
        return enabled && channels == 2 && !effects && sdk >= 26 && open.getAsBoolean();
    }

    /** What one decoded audio packet does on the AAudio path. */
    enum Step { WRITTEN, SKIPPED, FALL_BACK }

    /**
     * One packet on the AAudio path: skipped without [room] for it ({@link AudioBacklog#takes}), written to the ring, or back to
     * AudioTrack when the route changed (a USB DualSense the sound must stay off) or the AAudio stream failed.
     */
    static Step aaudioWrite(boolean forceAudioTrack, boolean room, BooleanSupplier write) {
        if (forceAudioTrack) return Step.FALL_BACK;
        if (!room) return Step.SKIPPED;
        return write.getAsBoolean() ? Step.WRITTEN : Step.FALL_BACK;
    }
}

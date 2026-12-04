package com.limelight.binding.audio;

import java.util.function.BooleanSupplier;

final class AudioBackendChoice {
    private AudioBackendChoice() {}

    static boolean useAAudio(boolean enabled, int channels, boolean effects, int sdk, BooleanSupplier open) {
        return enabled && channels == 2 && !effects && sdk >= 26 && open.getAsBoolean();
    }

    /** What one decoded audio packet does on the AAudio path. */
    enum Step { WRITTEN, SKIPPED, FALL_BACK }

    /** The most audio the stream may hold before a packet is skipped (the AudioTrack path's pending-audio guard). */
    static final int MAX_PENDING_MS = 40;

    /**
     * One packet on the AAudio path: skipped while the stream is already [MAX_PENDING_MS] ahead, written to the ring, or back to
     * AudioTrack when the route changed (a USB DualSense the sound must stay off) or the AAudio stream failed.
     */
    static Step aaudioWrite(boolean forceAudioTrack, int pendingMs, BooleanSupplier write) {
        if (forceAudioTrack) return Step.FALL_BACK;
        if (pendingMs >= MAX_PENDING_MS) return Step.SKIPPED;
        return write.getAsBoolean() ? Step.WRITTEN : Step.FALL_BACK;
    }
}

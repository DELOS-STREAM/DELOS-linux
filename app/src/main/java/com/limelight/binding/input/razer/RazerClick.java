package com.limelight.binding.input.razer;

import java.util.Arrays;

/**
 * One click of an interface cue: its frames ({@link RazerHaptics#clickFrames}), played back to back, and when the first plays,
 * in ms after the cue. Pure Java, shared with DELOS for Linux; DELOS for Apple has the same {@code RazerClick}.
 */
public final class RazerClick {
    public final long milliseconds;
    public final byte[][] frames;

    public RazerClick(long milliseconds, byte[][] frames) {
        this.milliseconds = milliseconds;
        this.frames = frames;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof RazerClick)) return false;
        RazerClick click = (RazerClick) other;
        return milliseconds == click.milliseconds && Arrays.deepEquals(frames, click.frames);
    }

    @Override
    public int hashCode() {
        return (int) (milliseconds ^ (milliseconds >>> 32)) * 31 + Arrays.deepHashCode(frames);
    }

    @Override
    public String toString() {
        return "RazerClick(" + milliseconds + " ms, " + frames.length + " frames)";
    }
}

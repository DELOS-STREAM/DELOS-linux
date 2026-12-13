package com.limelight.binding.input.razer;

/**
 * One keyframe of a Kishi haptics frame: a 6-bit amplitude code and a 7-bit frequency index ({@link RazerHaptics#hertz}).
 * Pure Java, shared with DELOS for Linux; DELOS for Apple has the same {@code RazerPair}.
 */
public final class RazerPair {
    /** Amplitude 0 at index 0: a keyframe that is not there. */
    public static final RazerPair SILENT = new RazerPair(0, 0);

    public final int amplitude;
    public final int frequency;

    public RazerPair(int amplitude, int frequency) {
        this.amplitude = amplitude;
        this.frequency = frequency;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof RazerPair)) return false;
        RazerPair pair = (RazerPair) other;
        return amplitude == pair.amplitude && frequency == pair.frequency;
    }

    @Override
    public int hashCode() {
        return amplitude * 131 + frequency;
    }

    @Override
    public String toString() {
        return "RazerPair(" + amplitude + ", " + frequency + ")";
    }
}

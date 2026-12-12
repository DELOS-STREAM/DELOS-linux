package com.limelight.binding.video;

import com.limelight.preferences.UpscalerMode;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Whether the DELOS output keeps its frame budget on this device with one combination of settings, from what streams measured
 * (owner, 2026-12-12: a note in Settings backed by evidence replaces the "too heavy" toast during the stream).
 *
 * The output reports one statistics window at a time (about a second): the frames it should have shown (the stream's frames,
 * plus DELOS Tide's generated refreshes) and those it missed (a frame dropped because the GPU was still busy, a generated
 * refresh that came too late or found the GPU busy). Windows with fewer than {@link #MIN_WINDOW_FRAMES} frames (a paused or
 * static stream) do not count. A combination that ran for at least {@link #MIN_SECONDS} in a stream gets a verdict: it missed
 * its budget when more than {@link #MISSED_SHARE} of its frames were missed, else it kept it. A shorter run gives no verdict,
 * so the previous one stays. The GPU time per frame is not part of the rule: it read above the frame period on devices that
 * showed every frame (the iPad's false toast, 2026-12-12); a GPU that really cannot keep up drops frames, which are counted.
 */
public final class FrameBudget {
    public static final float MIN_SECONDS = 30f;
    public static final float MISSED_SHARE = 0.05f;
    public static final int MIN_WINDOW_FRAMES = 20;

    private FrameBudget() {}

    /**
     * The combination's key: the output refresh rate the stream asks for ({@code fps} times DELOS Tide's {@code frameGenMultiplier}),
     * the upscaler's mode ("off" while it is off), the supersampling level where the mode scales (0 otherwise) and the Tide
     * multiplier, e.g. {@code 120hz-pearl-ss1-tide2}. Settings computes the same key from the stored values.
     */
    public static String combination(float fps, boolean upscaler, UpscalerMode mode, int supersamplingLevel, int frameGenMultiplier) {
        int tide = Math.max(1, Math.min(4, frameGenMultiplier));
        int hz = Math.round(Math.max(1f, fps) * tide);
        String upscale = upscaler ? mode.value() : "off";
        int level = upscaler && mode.scales() ? (supersamplingLevel >= 2 ? 2 : 1) : 0;
        return hz + "hz-" + upscale + "-ss" + level + "-tide" + tide;
    }

    /** A combination's result in one stream. */
    public static final class Verdict {
        /** Whether the output kept its budget. */
        public final boolean kept;
        /** Whether supersampling ran during the measured windows. */
        public final boolean supersampled;
        public final float seconds;
        /** Missed frames as a share of the expected ones. */
        public final float missedShare;

        public Verdict(boolean kept, boolean supersampled, float seconds, float missedShare) {
            this.kept = kept;
            this.supersampled = supersampled;
            this.seconds = seconds;
            this.missedShare = missedShare;
        }
    }

    /** One stream's measurements per combination. Thread-safe: the output's threads add, the stream's end reads. */
    public static final class Tally {
        private static final class Totals {
            float seconds;
            long expected, missed;
            boolean supersampled;
        }

        private final Map<String, Totals> totals = new LinkedHashMap<>();

        /** One statistics window of [seconds] with [expected] frames to show, [missed] of them not shown in time. */
        public synchronized void add(String combination, float seconds, int expected, int missed, boolean supersampled) {
            if (expected < MIN_WINDOW_FRAMES || seconds <= 0f) return;
            Totals t = totals.get(combination);
            if (t == null) totals.put(combination, t = new Totals());
            t.seconds += seconds;
            t.expected += expected;
            t.missed += Math.max(0, Math.min(missed, expected));
            t.supersampled |= supersampled;
        }

        /** The verdict of every combination measured for at least {@link #MIN_SECONDS}. */
        public synchronized Map<String, Verdict> verdicts() {
            Map<String, Verdict> verdicts = new LinkedHashMap<>();
            for (Map.Entry<String, Totals> entry : totals.entrySet()) {
                Totals t = entry.getValue();
                if (t.seconds < MIN_SECONDS) continue;
                float share = (float) t.missed / t.expected;
                verdicts.put(entry.getKey(), new Verdict(share <= MISSED_SHARE, t.supersampled, t.seconds, share));
            }
            return verdicts;
        }

        /** The log line of every measured combination. */
        public synchronized String describe() {
            StringBuilder line = new StringBuilder("Frame budget:");
            for (Map.Entry<String, Totals> entry : totals.entrySet()) {
                Totals t = entry.getValue();
                line.append(String.format(Locale.US, " %s %.0f s, %d of %d frames missed%s;", entry.getKey(), t.seconds, t.missed,
                        t.expected, t.supersampled ? " (supersampling)" : ""));
            }
            return line.toString();
        }
    }
}

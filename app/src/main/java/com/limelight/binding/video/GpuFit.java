package com.limelight.binding.video;

import java.util.Locale;

/**
 * Whether DELOS Pearl and DELOS Tide fit this device's frame budget (owner, 2026-12-13): a short benchmark of their real passes
 * at the stream's and the display's sizes ({@code GpuBenchmark} on Android, DELOS for Linux's and DELOS for Apple's twins) measures
 * what one picture costs, and Settings shows an option that does not fit greyed out with the reason. No device lists: the measured
 * passes decide on every device.
 *
 * The rule, per game frame (the stream's frame interval {@code 1000 / fps}): the work must take at most {@link #SHARE} of it, the
 * rest being decoding, presenting and the system's own work.
 * <ul>
 * <li>DELOS Pearl: the base (each shown frame's presentation) and one Pearl picture.</li>
 * <li>DELOS Tide: the base on every refresh the game frame spans, Pearl's picture when Pearl runs, the first generated frame of the
 * pair (the motion estimation with its frame) and every further step.</li>
 * </ul>
 * The base is the benchmark's presentation pass, or what streams measured on this device when that is more (DELOS for Linux's HDR
 * window, about 9-10 ms a frame on the Steam Deck).
 *
 * Tide has no room at all when a game frame spans fewer than two refreshes ({@link TideDecisions#refreshes}: 60 fps on 90 Hz).
 */
public final class GpuFit {
    /** The share of a game frame the measured work may take. */
    public static final float SHARE = 0.9f;

    private GpuFit() {}

    /** The sizes a benchmark runs at: the stream, Pearl's internal size (with its supersampling), the display; ten-bit (HDR). */
    public static final class Size {
        public final int streamWidth, streamHeight, internalWidth, internalHeight, outputWidth, outputHeight;
        public final boolean tenBit;

        public Size(int streamWidth, int streamHeight, int internalWidth, int internalHeight, int outputWidth, int outputHeight,
                    boolean tenBit) {
            this.streamWidth = streamWidth;
            this.streamHeight = streamHeight;
            this.internalWidth = internalWidth;
            this.internalHeight = internalHeight;
            this.outputWidth = outputWidth;
            this.outputHeight = outputHeight;
            this.tenBit = tenBit;
        }

        /**
         * The stream [streamWidth] × [streamHeight] on a display of [outputWidth] × [outputHeight] at Pearl's [supersamplingLevel]:
         * the internal size the DELOS output would draw ({@link DelosOutputDimensions#plan}).
         */
        public static Size of(int streamWidth, int streamHeight, int outputWidth, int outputHeight, int supersamplingLevel, boolean tenBit) {
            DelosOutputDimensions.Plan plan = DelosOutputDimensions.plan(streamWidth, streamHeight, outputWidth, outputHeight,
                    Integer.MAX_VALUE, supersamplingLevel);
            return new Size(streamWidth, streamHeight, plan.internalWidth, plan.internalHeight, plan.presentationWidth,
                    plan.presentationHeight, tenBit);
        }

        /** The stored result's key, e.g. {@code 1920x1080-2560x1440-1920x1080-hdr}. */
        public String key() {
            return streamWidth + "x" + streamHeight + "-" + internalWidth + "x" + internalHeight + "-" + outputWidth + "x" + outputHeight
                    + (tenBit ? "-hdr" : "-sdr");
        }
    }

    /** What one benchmark measured at one {@link Size}, the median milliseconds per pass; a negative Tide time: Tide cannot run. */
    public static final class Cost {
        public final float pearlMs, tideFirstMs, tideStepMs, presentMs;

        public Cost(float pearlMs, float tideFirstMs, float tideStepMs, float presentMs) {
            this.pearlMs = pearlMs;
            this.tideFirstMs = tideFirstMs;
            this.tideStepMs = tideStepMs;
            this.presentMs = presentMs;
        }

        public String encode() {
            return String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.3f", pearlMs, tideFirstMs, tideStepMs, presentMs);
        }

        /** The {@link #encode}d cost, or null when [text] is not one. */
        public static Cost decode(String text) {
            if (text == null) return null;
            String[] parts = text.split(",");
            if (parts.length != 4) return null;
            try {
                return new Cost(Float.parseFloat(parts[0]), Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3]));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override public String toString() {
            return String.format(Locale.ROOT, "Pearl %.2f ms, Tide first %.2f ms, step %.2f ms, present %.2f ms", pearlMs, tideFirstMs,
                    tideStepMs, presentMs);
        }
    }

    /** The refreshes of a [refreshHz] display one frame of a [fps] game spans ({@link TideDecisions#refreshes}). */
    public static int refreshes(float fps, float refreshHz) {
        if (fps <= 0f || refreshHz <= 0f) return 1;
        return TideDecisions.refreshes(Math.round(1e9 / fps), Math.round(1e9 / refreshHz));
    }

    /** Whether DELOS Tide has a refresh to fill: a [fps] game frame spans two refreshes or more of a [refreshHz] display. */
    public static boolean tideRoom(float fps, float refreshHz) {
        return refreshes(fps, refreshHz) >= 2;
    }

    /** Whether DELOS Pearl fits a [fps] game frame with [cost] and the measured [baseMs] of a shown frame. */
    public static boolean pearlFits(Cost cost, float baseMs, float fps) {
        return base(cost, baseMs) + cost.pearlMs <= SHARE * 1000f / fps;
    }

    /**
     * Whether DELOS Tide at [multiplier] fits a [fps] game frame on a [refreshHz] display with [cost] and the measured [baseMs] of a
     * shown frame, with DELOS Pearl's picture when [pearl] runs too. False without room or when Tide cannot run here.
     */
    public static boolean tideFits(Cost cost, float baseMs, float fps, float refreshHz, int multiplier, boolean pearl) {
        int refreshes = refreshes(fps, refreshHz);
        if (refreshes < 2 || cost.tideFirstMs < 0f) return false;
        int steps = TideDecisions.steps(refreshes, Math.max(2, multiplier));
        float work = base(cost, baseMs) * refreshes + (pearl ? cost.pearlMs : 0f) + cost.tideFirstMs
                + Math.max(0, steps - 2) * cost.tideStepMs;
        return work <= SHARE * 1000f / fps;
    }

    private static float base(Cost cost, float baseMs) {
        return Math.max(cost.presentMs, baseMs);
    }
}

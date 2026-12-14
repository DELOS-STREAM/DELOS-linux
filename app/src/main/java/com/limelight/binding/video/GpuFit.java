package com.limelight.binding.video;

import java.util.Locale;

/**
 * Whether DELOS Pearl and DELOS Tide fit this device's frame budget (owner, 2026-12-13; three levels 2026-12-14): a benchmark of
 * their real passes under full load at the stream's and the display's sizes ({@code GpuBenchmark} on Android, DELOS for Linux's and
 * DELOS for Apple's twins) measures what one picture costs. No device lists: the measured passes decide on every device.
 *
 * The rule, per game frame (the stream's frame interval {@code 1000 / fps}): the work's load ({@link #pearlLoad}, {@link #tideLoad})
 * is its share of that frame.
 * Up to {@link #FITS_LOAD} it fits (green), the rest being decoding, presenting and the system's own work; up to
 * {@link #LIMIT_LOAD} it is on the edge (yellow: it can run, frames may drop); above, the chip cannot finish it within a frame at
 * all (red: Settings greys the option out and turns it off unless the benchmark's limits are ignored).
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
    /** The share of a game frame the measured work may take and still fit (green). */
    public static final float FITS_LOAD = 0.8f;
    /** The share of a game frame above which the work does not fit at all (red); between the two it is on the edge (yellow). */
    public static final float LIMIT_LOAD = 1.0f;

    /** How well some work fits a game frame. */
    public enum Fit { FITS, EDGE, TOO_SLOW }

    /** The level of a [load] (the work's share of a game frame). */
    public static Fit fit(float load) {
        return load <= FITS_LOAD ? Fit.FITS : load <= LIMIT_LOAD ? Fit.EDGE : Fit.TOO_SLOW;
    }

    private GpuFit() {}

    /** What a step of a benchmark of several sizes is doing, for its progress. */
    public enum Step { WARMUP, PEARL, TIDE, PRESENT, HEAT }

    /**
     * The benchmark's revision (owner, 2026-12-14): results are kept across app updates and the device benchmark runs again only when
     * this changes, which we do when DELOS Pearl's or DELOS Tide's work changes enough to move the verdicts.
     */
    public static final int REVISION = 1;

    /**
     * The progress of a benchmark of several sizes: [step] starts at [size] ([index] of [count]); called on the benchmark's thread.
     * False stops the benchmark (it then has no result).
     */
    public interface Progress {
        boolean onStep(Step step, Size size, int index, int count);
    }

    /** The costs of a benchmark of several sizes by {@link Size#key} (a size that could not run is missing) and how much slower the warm chip was (≥ 1). */
    public static final class Result {
        public final java.util.Map<String, Cost> costs;
        public final float heat;

        public Result(java.util.Map<String, Cost> costs, float heat) {
            this.costs = costs;
            this.heat = heat;
        }
    }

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

    /**
     * What one benchmark measured at one {@link Size}: the milliseconds each pass takes under full load (its throughput with the
     * chip busy); a negative Tide time: Tide cannot run.
     */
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

    /** DELOS Pearl's share of a [fps] game frame with [cost] and the measured [baseMs] of a shown frame. */
    public static float pearlLoad(Cost cost, float baseMs, float fps) {
        return (base(cost, baseMs) + cost.pearlMs) * fps / 1000f;
    }

    /**
     * DELOS Tide's share at [multiplier] of a [fps] game frame on a [refreshHz] display with [cost] and the measured [baseMs] of a
     * shown frame, with DELOS Pearl's picture when [pearl] runs too. Infinite without room or when Tide cannot run here.
     */
    public static float tideLoad(Cost cost, float baseMs, float fps, float refreshHz, int multiplier, boolean pearl) {
        int refreshes = refreshes(fps, refreshHz);
        if (refreshes < 2 || cost.tideFirstMs < 0f) return Float.POSITIVE_INFINITY;
        int steps = TideDecisions.steps(refreshes, Math.max(2, multiplier));
        float work = base(cost, baseMs) * refreshes + (pearl ? cost.pearlMs : 0f) + cost.tideFirstMs
                + Math.max(0, steps - 2) * cost.tideStepMs;
        return work * fps / 1000f;
    }

    /** [cost] with every pass [factor] times slower: what a chip that slows down when warm takes (factor ≥ 1). */
    public static Cost slower(Cost cost, float factor) {
        float f = Math.max(1f, factor);
        return new Cost(cost.pearlMs * f, cost.tideFirstMs < 0f ? cost.tideFirstMs : cost.tideFirstMs * f,
                cost.tideStepMs < 0f ? cost.tideStepMs : cost.tideStepMs * f, cost.presentMs * f);
    }

    private static float base(Cost cost, float baseMs) {
        return Math.max(cost.presentMs, baseMs);
    }
}

package com.limelight.binding.input.razer;

/**
 * How strongly a Kishi V3 Pro XL's actuators answer per frequency, per channel: anchor frequencies with the relative level
 * there (dB, 0 = the channel's strongest point), interpolated linearly in dB over log frequency and held beyond the ends.
 * {@link SensaAnalyser} divides by it (weighted, at most {@link #maxGain}) so a frequency between the peaks is not lost.
 *
 * <p>The shipped table ({@link #MICROPHONE}) is a smoothed first guess from a microphone sweep (Mac, 2026-12-13): sound
 * overstates the high end and the room adds resonances, so only half of each difference is corrected ({@link #weight} 0.5)
 * and at most ×2. A table measured by feel replaces it whole, with {@link #weight} 1. Ported 1:1 from DELOS for Apple's
 * {@code SensaResponse} (SensaAnalyser.swift); pure Java, shared with DELOS for Linux.
 */
public final class SensaResponse {
    /** One anchor: the relative level in dB at a frequency. */
    public static final class Anchor {
        public final double hertz;
        public final double decibels;

        public Anchor(double hertz, double decibels) {
            this.hertz = hertz;
            this.decibels = decibels;
        }
    }

    /** Anchors per channel (0 = left, 1 = right), rising in frequency. */
    public final Anchor[][] channels;
    /** The share of each difference that is corrected. */
    public final double weight;
    /** The largest gain a correction applies. */
    public final double maxGain;

    public SensaResponse(Anchor[][] channels, double weight, double maxGain) {
        this.channels = channels;
        this.weight = weight;
        this.maxGain = maxGain;
    }

    /**
     * Microphone sweep M1 at amplitude 40, smoothed per band ({@code .gradle-agent/tasks/sensa-lab-result.md}, section 2);
     * 35 Hz was at the room's noise and is a guess.
     */
    public static final SensaResponse MICROPHONE = new SensaResponse(new Anchor[][]{
            {new Anchor(35, -10), new Anchor(50, -1.5), new Anchor(65, -4.5), new Anchor(80, -2), new Anchor(100, -5),
                    new Anchor(130, -3.5), new Anchor(170, -14), new Anchor(220, -21), new Anchor(300, -9.5), new Anchor(400, -20)},
            {new Anchor(35, -10), new Anchor(50, -5), new Anchor(65, -3), new Anchor(80, -4), new Anchor(100, -1),
                    new Anchor(130, -4), new Anchor(170, -16), new Anchor(220, -12), new Anchor(300, -1.5), new Anchor(400, -16.5)},
    }, 0.5, 2);

    /** The relative level of [channel] at [hertz]. */
    public double decibels(int channel, double hertz) {
        Anchor[] anchors = channels[channel];
        if (anchors.length == 0) return 0;
        Anchor first = anchors[0];
        Anchor last = anchors[anchors.length - 1];
        if (hertz <= first.hertz) return first.decibels;
        if (hertz >= last.hertz) return last.decibels;
        int upper = 0;
        while (anchors[upper].hertz < hertz) upper++;
        Anchor a = anchors[upper - 1];
        Anchor b = anchors[upper];
        double t = Math.log(hertz / a.hertz) / Math.log(b.hertz / a.hertz);
        return a.decibels + (b.decibels - a.decibels) * t;
    }

    /** The gain that evens out [channel]'s response at [hertz]. */
    public double gain(int channel, double hertz) {
        return Math.min(maxGain, Math.max(1, Math.pow(10, -decibels(channel, hertz) * weight / 20)));
    }

    /** The anchor frequency where [channel] is strongest between [from] and [to] Hz. */
    double strongest(int channel, double from, double to) {
        Anchor best = null;
        for (Anchor anchor : channels[channel]) {
            if (anchor.hertz < from || anchor.hertz > to) continue;
            if (best == null || anchor.decibels > best.decibels) best = anchor;
        }
        return best != null ? best.hertz : from;
    }
}

package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** DELOS Pearl's bit-rate input (PearlQuality): measured bits per pixel over the last frames, the configured rate before. */
public class PearlQualityTest {
    private static final int W = 1920, H = 1080;
    /** The bytes of a 1080p frame at {@code bpp} bits per pixel. */
    private static int bytes(double bpp) { return (int) Math.round(bpp * W * H / 8); }

    @Test
    public void theConfiguredRateStandsInBeforeTheFirstFrame() {
        // 20 Mbps at 1080p60 is 0.161 bits per pixel
        assertEquals(PearlNet.qn(20_000_000f / (60f * W * H)), new PearlQuality(W, H, 20_000, 60, StreamQpParser.CODEC_HEVC).qn(), 1e-6f);
        // A PC stream at 150 Mbps runs as at the cap
        assertEquals(PearlNet.qn(PearlNet.Q_MAX_BPP), new PearlQuality(W, H, 150_000, 60, StreamQpParser.CODEC_HEVC).qn(), 0f);
    }

    @Test
    public void theFirstFrameReplacesTheConfiguredRate() {
        // The host sends less than configured (CBR without filler): the net follows what arrives
        PearlQuality quality = new PearlQuality(W, H, 20_000, 60, StreamQpParser.CODEC_HEVC);
        quality.add(1, bytes(0.1));
        assertEquals(PearlNet.qn(0.1f), quality.qn(), 1e-4f);
    }

    @Test
    public void theBitsAreAveragedOverTheLastThirtyFrames() {
        PearlQuality quality = new PearlQuality(W, H, 20_000, 60, StreamQpParser.CODEC_HEVC);
        int frame = 1;
        for (int i = 0; i < PearlQuality.FRAMES; i++) quality.add(frame++, bytes(0.08));
        assertEquals(PearlNet.qn(0.08f), quality.qn(), 1e-4f);
        // Half of the window at twice the rate: the mean of the two
        for (int i = 0; i < PearlQuality.FRAMES / 2; i++) quality.add(frame++, bytes(0.16));
        assertEquals(PearlNet.qn(0.12f), quality.qn(), 1e-4f);
        // The older frames have left the window
        for (int i = 0; i < PearlQuality.FRAMES / 2; i++) quality.add(frame++, bytes(0.16));
        assertEquals(PearlNet.qn(0.16f), quality.qn(), 1e-4f);
    }

    @Test
    public void theUnitsOfOneFrameCountAsThatFrame() {
        // An IDR frame arrives as its parameter sets and its picture: one frame of their total size, not three frames
        PearlQuality quality = new PearlQuality(W, H, 20_000, 60, StreamQpParser.CODEC_HEVC);
        quality.add(1, 30);
        quality.add(1, 20);
        quality.add(1, bytes(0.2) - 50);
        assertEquals(PearlNet.qn(0.2f), quality.qn(), 1e-4f);
        quality.add(2, bytes(0.1));
        assertEquals(PearlNet.qn(0.15f), quality.qn(), 1e-4f);
    }

    @Test
    public void theBitRateIsKeptWithinTheNetsBounds() {
        PearlQuality starved = new PearlQuality(W, H, 20_000, 60, StreamQpParser.CODEC_HEVC);
        for (int frame = 1; frame <= PearlQuality.FRAMES; frame++) starved.add(frame, 100);
        assertEquals(PearlNet.qn(PearlNet.Q_MIN_BPP), starved.qn(), 0f);
        PearlQuality clean = new PearlQuality(W, H, 20_000, 60, StreamQpParser.CODEC_HEVC);
        for (int frame = 1; frame <= PearlQuality.FRAMES; frame++) clean.add(frame, bytes(2.0));
        assertEquals(PearlNet.qn(PearlNet.Q_MAX_BPP), clean.qn(), 0f);
    }
}

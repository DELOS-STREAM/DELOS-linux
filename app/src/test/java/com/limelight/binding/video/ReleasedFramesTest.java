package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ReleasedFramesTest {
    private static final long MS = 1_000_000L;

    @Test public void aDrawnFrameIsFoundByItsRenderTimestampOrItsPresentationTime() {
        ReleasedFrames frames = new ReleasedFrames();
        // Aimed at a refresh: the SurfaceTexture frame carries the render timestamp
        frames.released(10_000, 25 * MS);
        // Released without one: it carries its presentation time
        frames.released(20_000, 0);
        assertEquals(10 * MS, frames.completeNs(25 * MS));
        assertEquals(10 * MS, frames.completeNs(10 * MS));
        assertEquals(20 * MS, frames.completeNs(20 * MS));
        assertEquals(0L, frames.completeNs(33 * MS));
        assertEquals(0L, frames.completeNs(0));
    }

    @Test public void twoFramesAimedAtOneRefreshAreTheNewerOne() {
        ReleasedFrames frames = new ReleasedFrames();
        frames.released(10_000, 40 * MS);
        frames.released(20_000, 40 * MS);
        assertEquals(20 * MS, frames.completeNs(40 * MS));
    }

    @Test public void oldReleasesAreForgotten() {
        ReleasedFrames frames = new ReleasedFrames();
        frames.released(1_000, 0);
        for (int i = 2; i <= 40; i++) frames.released(i * 1_000L, 0);
        assertEquals(0L, frames.completeNs(MS));
        assertEquals(40 * MS, frames.completeNs(40 * MS));
    }
}

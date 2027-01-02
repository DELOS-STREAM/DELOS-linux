package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.*;

public class AbFramesTest {
    private static final long MS = 1_000_000L;

    @Test public void theFirstDrainOnlyStartsTheWindow() {
        AbFrames frames = new AbFrames();
        frames.onDecoded(0, 4 * MS);
        assertNull(frames.drain(10 * MS));
        AbFrames.Window window = frames.drain(1010 * MS);
        assertEquals(1000 * MS, window.durationNs);
        // What came before the window started is not in it
        assertEquals(0, window.decoded);
        assertNull(window.decode);
    }

    @Test public void decodeRunsFromTheDecodeUnitsEnqueueUntilTheFrameLeftTheCodec() {
        AbFrames frames = new AbFrames();
        frames.drain(0);
        frames.onDecoded(10 * MS, 14 * MS);
        frames.onDecoded(30 * MS, 32 * MS);
        // A frame whose times are unknown is counted, not measured
        frames.onDecoded(0, -1);
        AbFrames.Window window = frames.drain(1000 * MS);
        assertEquals(3, window.decoded);
        assertEquals(3f, window.decode.avgMs, 1e-4f);
        assertEquals(2, window.decode.count);
    }

    @Test public void theFrameWaitEndsAtTheReleaseOrAtALaterRenderTimestamp() {
        AbFrames frames = new AbFrames();
        frames.drain(0);
        // Released at once (timestamp 0: as soon as possible)
        frames.onReleased(1, 14 * MS, 15 * MS, 15 * MS + MS / 2, 0);
        // Released at once but aimed at a refresh 8 ms later: the frame waits in the display, which counts
        frames.onReleased(2, 20 * MS, 20 * MS, 21 * MS, 28 * MS);
        AbFrames.Window window = frames.drain(1000 * MS);
        assertEquals(2, window.released);
        assertEquals(4.5f, window.frameWait.avgMs, 1e-4f);
        assertEquals(8f, window.frameWait.p95Ms, 1e-4f);
        assertEquals(0.75f, window.handOff.avgMs, 1e-4f);
        // No presentation reported: unavailable, not zero
        assertNull(window.present);
        assertNull(window.toPresent);
    }

    @Test public void aPresentationEndsTheFrameAndCountsTheReplacedOnesBeforeIt() {
        AbFrames frames = new AbFrames();
        frames.drain(0);
        frames.onReleased(1, 14 * MS, 15 * MS, 15 * MS, 15 * MS);
        frames.onReleased(2, 20 * MS, 20 * MS, 21 * MS, 28 * MS);
        frames.onSkipped();
        frames.onPresented(2, 36 * MS);
        // A presentation the window never released is ignored
        frames.onPresented(99, 40 * MS);
        AbFrames.Window window = frames.drain(1000 * MS);
        assertEquals(1, window.presented);
        assertEquals(1, window.unshown);
        assertEquals(1, window.skipped);
        assertEquals(8f, window.present.avgMs, 1e-4f);
        assertEquals(16f, window.toPresent.avgMs, 1e-4f);
        assertEquals(2, frames.droppedTotal());
    }

    @Test public void theClientTimeRunsFromTheCompleteFrameUntilItsReleaseReturned() {
        AbFrames frames = new AbFrames();
        frames.drain(0);
        // Complete at 10 ms (its PTS), released 15 to 16 ms and aimed at a refresh at 28 ms: it ends at the release's return,
        // no display wait is added
        frames.onReleased(10_000, 14 * MS, 15 * MS, 16 * MS, 28 * MS);
        frames.onReleased(20_000, 24 * MS, 25 * MS, 30 * MS, 0);
        // A frame whose complete time is unknown, or later than its decode (another clock), is not measured
        frames.onReleased(0, 34 * MS, 35 * MS, 36 * MS, 0);
        frames.onReleased(50_000, 44 * MS, 45 * MS, 56 * MS, 0);
        AbFrames.Window window = frames.drain(1000 * MS);
        assertEquals(2, window.completeToHandOff.count);
        assertEquals(8f, window.completeToHandOff.avgMs, 1e-4f);
        // The next window starts empty
        assertNull(frames.drain(2000 * MS).completeToHandOff);
    }

    @Test public void forgottenReleasesAreNotMatchedLater() {
        AbFrames frames = new AbFrames();
        frames.drain(0);
        frames.onReleased(1, 14 * MS, 15 * MS, 15 * MS, 15 * MS);
        frames.forgetPending();
        frames.onPresented(1, 30 * MS);
        assertEquals(0, frames.drain(1000 * MS).presented);
    }

    @Test public void aCallbackThatEchoesTheRenderTimestampIsNoPresentation() {
        AbFrames frames = new AbFrames();
        frames.drain(0);
        // The callback reports the render timestamp it was given (aimed 8 ms ahead), not a presentation
        frames.onReleased(1, 14 * MS, 15 * MS, 15 * MS, 23 * MS);
        frames.onPresented(1, 23 * MS);
        // A timestamp already past at the release (legacy Balanced's vsync time): before the hand-over, no presentation
        frames.onReleased(2, 20 * MS, 21 * MS, 21 * MS, 19 * MS);
        frames.onPresented(2, 19 * MS);
        AbFrames.Window window = frames.drain(1000 * MS);
        assertEquals(2, window.presented);
        assertEquals(0, window.unshown);
        // Unavailable, so left out of the A/B lines, never written as 0
        assertNull(window.present);
        assertNull(window.toPresent);
        assertEquals(-1f, frames.presentedOnePercentLowFps(), 0f);
        java.util.Map<String, Double> values = AbRecorder.Companion.values(window,
                new AbRecorder.Network(60.0, null, 0, 0, null), -1f);
        assertFalse(values.containsKey("presentMs"));
        assertFalse(values.containsKey("toPresentMs"));
        assertFalse(values.containsKey("toPresentP95Ms"));
    }

    /** 120 frames a second for ten seconds on a device whose callbacks only echo the release and come in batches. */
    private static float echoedLow(int batch, int unknown) {
        AbFrames frames = new AbFrames();
        PresentTimelineMath vsyncs = new PresentTimelineMath();
        frames.presentEstimate = vsyncs::estimate;
        long frame = 1_000_000_000L / 120;
        for (int i = 1; i <= 1200; i++) {
            long at = 1000 * MS + i * frame;
            vsyncs.record(at + MS, at + 9 * MS);
            frames.onReleased(i, at - MS, at, at, at);
            if (i % batch == 0) for (int shown = i - batch + 1; shown <= i; shown++) {
                long handed = 1000 * MS + shown * frame;
                if (unknown == 0 || shown % unknown != 0) frames.onPresented(shown, handed);
            }
        }
        return frames.presentedOnePercentLowFps();
    }

    @Test public void batchedCallbacksMakeNoHitch() {
        assertEquals(120f, echoedLow(1, 0), 0.5f);
        assertEquals(120f, echoedLow(120, 0), 0.5f);
        // Half the frames are forgotten before their callback comes: the gap is not known, so it is no hitch either
        assertEquals(120f, echoedLow(600, 0), 0.5f);
    }

    @Test public void aFrameTheDisplayReallyMissedStaysAHitch() {
        // Every 50th frame has no callback: two frames' time between its neighbours
        assertEquals(60f, echoedLow(1, 50), 0.5f);
    }

    @Test public void aFrameHandedOverAfterTheNewestKnownVsyncFollowsItsRhythm() {
        PresentTimelineMath vsyncs = new PresentTimelineMath();
        vsyncs.record(100, 300);
        assertEquals(-1, vsyncs.estimate(150));
        vsyncs.record(200, 400);
        assertEquals(400, vsyncs.estimate(150));
        assertEquals(500, vsyncs.estimate(201));
        assertEquals(600, vsyncs.estimate(400));
        // Long after the last vsync nothing is known
        assertEquals(-1, vsyncs.estimate(1500));
    }
}

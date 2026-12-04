package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;

import android.os.SystemClock;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The decoder statistics windows: summed into the total, copied, cleared, and turned into frame rates. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoStatsTest {
    private static VideoStats window(int frames, char minLatency, char maxLatency, long start) {
        VideoStats s = new VideoStats();
        s.decoderTimeMs = 2L * frames;
        s.totalTimeMs = 5L * frames;
        s.totalFrames = frames;
        s.totalFramesReceived = frames - 1;
        s.totalFramesRendered = frames - 2;
        s.frameLossEvents = 1;
        s.framesLost = 3;
        s.minHostProcessingLatency = minLatency;
        s.maxHostProcessingLatency = maxLatency;
        s.totalHostProcessingLatency = minLatency + maxLatency;
        s.framesWithHostProcessingLatency = 2;
        s.measurementStartTimestamp = start;
        return s;
    }

    @Test public void addingWindowsSumsCountsAndKeepsTheLatencyExtremes() {
        VideoStats total = new VideoStats();
        total.add(window(60, (char) 8, (char) 20, 1000));
        total.add(window(30, (char) 5, (char) 12, 2000));
        assertEquals(90, total.totalFrames);
        assertEquals(88, total.totalFramesReceived);
        assertEquals(2, total.frameLossEvents);
        assertEquals(6, total.framesLost);
        assertEquals(5, total.minHostProcessingLatency);
        assertEquals(20, total.maxHostProcessingLatency);
        assertEquals(4, total.framesWithHostProcessingLatency);
        assertEquals("the first window's start stays", 1000, total.measurementStartTimestamp);
    }

    @Test public void copyAndClear() {
        VideoStats copy = new VideoStats();
        copy.copy(window(10, (char) 1, (char) 2, 500));
        assertEquals(10, copy.totalFrames);
        assertEquals(500, copy.measurementStartTimestamp);
        copy.clear();
        assertEquals(0, copy.totalFrames);
        assertEquals(0, copy.minHostProcessingLatency);
        assertEquals(0, copy.measurementStartTimestamp);
    }

    @Test public void frameRatesComeFromTheWindowsLength() {
        long now = SystemClock.uptimeMillis();
        VideoStats s = window(120, (char) 1, (char) 1, now - 2000);
        VideoStatsFps fps = s.getFps();
        assertEquals(60f, fps.totalFps, 0.5f);
        assertEquals(59.5f, fps.receivedFps, 0.5f);
        assertEquals(59f, fps.renderedFps, 0.5f);
        // A window that has not started yet has no rate
        VideoStats future = window(10, (char) 1, (char) 1, now + 1000);
        assertEquals(0f, future.getFps().totalFps, 0f);
    }
}

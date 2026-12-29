package com.limelight.binding.video;

import com.limelight.LimeLog;

/**
 * The frame rate a console really sends, for the pacing: a 30 fps game may arrive as 30 frames under a setting of 60.
 * It is one of the two rates a console has, {@link #LOW} or {@link #HIGH}, starts as the setting and changes rarely:
 * down only after {@link #LOW_WINDOWS} windows of a steady low rate, so a loading screen or a dip does not count, and up
 * within about a second, because pacing 60 frames as 30 would drop every second one, while pacing 30 as 60 only loses
 * the slack against jitter.
 *
 * <p>One thread adds the frames ({@link #arrived}), any thread reads {@link #fps}. No lock, and nothing is allocated
 * but the log line of a change.
 */
final class ArrivalRate {
    static final int LOW = 30, HIGH = 60;
    /** A window ends with the first frame this long after the one it started with, so its rate has no counting error. */
    static final long WINDOW_US = 500_000L;
    /** No frame for so long: nothing was sent, which says nothing about the rate. */
    static final long GAP_US = 1_000_000L;
    /** Windows of the low rate, not all in a row, before the rate goes down (10 s). */
    static final int LOW_WINDOWS = 20;
    /** Windows in a row above the low rate before the rate goes up. */
    static final int HIGH_WINDOWS = 2;
    // A window of the low rate, whose ends jitter; less is a stall or a loading screen, which counts for nothing
    private static final float LOW_LEAST = 27f, LOW_MOST = 33f;
    /** Above it a window shows that more than the low rate comes. */
    private static final float ABOVE_LOW = 36f;
    /** Above it the high rate is there: what was counted for the low one is void. */
    private static final float NEAR_HIGH = 45f;

    private volatile int fps;
    // The adding thread's own
    private long startUs, lastUs;
    private int frames = -1;
    private int windows;

    ArrivalRate(int setting) {
        fps = setting >= HIGH ? HIGH : LOW;
    }

    /** The rate to pace by now. */
    int fps() { return fps; }

    /** A frame was complete at {@code timeUs}, on any clock that does not jump. */
    void arrived(long timeUs) {
        if (frames < 0 || timeUs < lastUs || timeUs - lastUs > GAP_US) {
            windows = 0;
            startWindow(timeUs);
            return;
        }
        lastUs = timeUs;
        frames++;
        long elapsedUs = timeUs - startUs;
        if (elapsedUs < WINDOW_US) return;
        window(frames * 1_000_000f / elapsedUs);
        startWindow(timeUs);
    }

    private void startWindow(long timeUs) {
        startUs = lastUs = timeUs;
        frames = 0;
    }

    private void window(float rate) {
        if (fps == LOW) {
            windows = rate > ABOVE_LOW ? windows + 1 : 0;
            if (windows >= HIGH_WINDOWS) change(HIGH, rate);
        } else if (rate > NEAR_HIGH) {
            windows = 0;
        } else if (rate > LOW_MOST) {
            // Jitter across a window's end, or a game between the two rates: a few of these take back what was counted
            windows = Math.max(0, windows - 2);
        } else if (rate >= LOW_LEAST && ++windows >= LOW_WINDOWS) {
            change(LOW, rate);
        }
    }

    private void change(int to, float rate) {
        LimeLog.info("Pacing: frames arrive at " + Math.round(rate * 10) / 10f + " fps, paced as " + to + " instead of " + fps);
        fps = to;
        windows = 0;
    }
}

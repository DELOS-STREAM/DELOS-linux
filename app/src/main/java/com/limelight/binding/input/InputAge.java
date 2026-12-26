package com.limelight.binding.input;

import android.util.Log;

import java.util.Arrays;

/**
 * How old a controller's moves are when DELOS gets them, once a second in the log: near 0 when they arrive at once, spread over a whole
 * refresh when the system holds them back ({@link com.limelight.utils.UnbufferedInput}). Off unless asked for before the stream starts:
 * {@code adb shell setprop log.tag.DelosInput DEBUG}. Main thread only.
 */
final class InputAge {
    static final String TAG = "DelosInput";
    private static final int MAX = 1024;

    private final long[] ages = new long[MAX];
    private int count;
    private long since;

    /** Null unless the log asks for it. */
    static InputAge create() { return Log.isLoggable(TAG, Log.DEBUG) ? new InputAge() : null; }

    /** One move made at [eventMs] and handled at [nowMs] (uptime); logs the last second when it is over. */
    void add(long eventMs, long nowMs) {
        String line = line(eventMs, nowMs);
        if (line != null) Log.d(TAG, line);
    }

    String line(long eventMs, long nowMs) {
        if (count == 0) since = nowMs;
        if (count < MAX) ages[count++] = Math.max(0, nowMs - eventMs);
        if (nowMs - since < 1000) return null;
        long[] sorted = Arrays.copyOf(ages, count);
        Arrays.sort(sorted);
        long sum = 0;
        for (long age : sorted) sum += age;
        String line = String.format(java.util.Locale.US, "moves %d, age mean %.1f ms, p95 %d, max %d", count, sum / (double) count,
                sorted[(int) ((count - 1) * .95)], sorted[count - 1]);
        count = 0;
        return line;
    }
}

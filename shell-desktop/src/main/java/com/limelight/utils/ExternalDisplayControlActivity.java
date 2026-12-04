package com.limelight.utils;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/ExternalDisplayControlActivity.java: the names the shell
 * reads. A PC streams in its own window, so there is no control screen for an external display: {@link #instance} is
 * always null and there is no stream brightness to set.
 */
public final class ExternalDisplayControlActivity {
    public static String EXTRA_LAUNCH_INTENT = "launchIntent";

    /** The control screen that is open; never one on the desktop. */
    public static ExternalDisplayControlActivity instance;

    private ExternalDisplayControlActivity() {}

    public boolean hasWindowFocus() {
        return false;
    }

    /** Dims the stream on the external display; a PC has no such screen. */
    public static void setStreamBrightness(float brightness) {
    }
}

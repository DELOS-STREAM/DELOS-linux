package com.limelight.binding.video;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/binding/video/PyroWaveRenderer.java: only the indices of its
 * frame statistics (same values), which SharpenCost and PyroWaveBacklog read. The renderer itself is Android's (Vulkan on
 * a Surface); DELOS for Linux's stream has its own.
 */
public final class PyroWaveRenderer {
    private PyroWaveRenderer() {}

    /** The frame statistics, in the order of the STAT_* indices. */
    public static final int STAT_TOTAL_FRAMES = 0;
    public static final int STAT_RECEIVED_FRAMES = 1;
    public static final int STAT_RENDERED_FRAMES = 2;
    public static final int STAT_LOST_FRAMES = 3;
    public static final int STAT_PARTIAL_FRAMES = 4;
    public static final int STAT_HOST_LATENCY_FRAMES = 5;
    public static final int STAT_HOST_LATENCY_MIN = 6;
    public static final int STAT_HOST_LATENCY_MAX = 7;
    public static final int STAT_HOST_LATENCY_TOTAL = 8;
    public static final int STAT_GPU_DECODE_FRAMES = 9;
    public static final int STAT_GPU_DECODE_TOTAL_US = 10;
    public static final int STAT_ONE_PERCENT_LOW_FPS_X100 = 11;
    public static final int STAT_GPU_DRAW_FRAMES = 12;
    public static final int STAT_GPU_DRAW_TOTAL_US = 13;
    public static final int STAT_SKIPPED_FRAMES = 14;
    public static final int STAT_STALL_TOTAL_US = 15;
    public static final int STAT_STALL_MAX_US = 16;
    public static final int STAT_SUBMIT_AGE_FRAMES = 17;
    public static final int STAT_SUBMIT_AGE_TOTAL_US = 18;
    public static final int STAT_SUBMIT_AGE_MAX_US = 19;
    public static final int STAT_PRESENT_AGE_FRAMES = 20;
    public static final int STAT_PRESENT_AGE_TOTAL_US = 21;
    public static final int STAT_PRESENT_AGE_MAX_US = 22;
    public static final int STAT_FENCE_WAIT_TOTAL_US = 23;
    public static final int STAT_ACQUIRE_WAIT_TOTAL_US = 24;
    public static final int STAT_SUBMIT_PRESENT_TOTAL_US = 25;
    public static final int STAT_SHARPEN_FRAMES = 26;
    public static final int STAT_SHARPEN_TOTAL_US = 27;
    public static final int STAT_SHARPEN_MAX_US = 28;
    public static final int STAT_SHARPEN_PREPARE_TOTAL_US = 29;
    public static final int STAT_SHARPEN_PREPARE_MAX_US = 30;
    public static final int STAT_PRESENT_MODE = 31;
    public static final int STAT_SWAPCHAIN_IMAGES = 32;
    public static final int STAT_PRE_TRANSFORM = 33;
    public static final int STAT_COUNT = 34;
}

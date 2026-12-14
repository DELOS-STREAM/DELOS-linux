package com.limelight.binding.video;

import android.view.Surface;

import com.limelight.LimeLog;

/**
 * Delos: the PyroWave renderer (native, app/src/main/jni/pyrowave-renderer). PyroWave is an intra-only
 * wavelet codec decoded with Vulkan compute, so it cannot go through MediaCodec: the native renderer owns
 * a Vulkan device and a swapchain, and moonlight-common-c feeds it the frames directly. The swapchain is on
 * the stream's surface, or on the decoder surface of the DELOS output stage (DelosOutput) while DELOS Pearl,
 * Sharpen only or DELOS Tide run, as they do for MediaCodec. Java checks whether the device can decode it,
 * creates the renderer for a stream, moves its output and destroys it.
 */
public final class PyroWaveRenderer {
    /** Colour matrices of the stream (MoonBridge.COLORSPACE_*), as the renderer's shader takes them. */
    public static final int MATRIX_BT601 = 0;
    public static final int MATRIX_BT709 = 1;
    public static final int MATRIX_BT2020 = 2;

    private static Boolean available;

    // Written by destroy() on one thread, read by the setters and getters of others; the native entry points
    // check the handle against the live renderer, so a stale value is harmless.
    private volatile long handle;
    private final float[] launchArrivalPose = new float[LaunchArrival.POSE_FLOATS];
    private boolean launchArrivalPrepared;

    private PyroWaveRenderer(long handle) {
        this.handle = handle;
    }

    /** Whether this device can decode PyroWave (Vulkan 1.3 with the features it needs); probed once. */
    public static synchronized boolean isAvailable() {
        if (available == null) {
            try {
                // Settings may ask before a stream has loaded the library
                System.loadLibrary("moonlight-core");
                available = nativeIsAvailable();
            } catch (UnsatisfiedLinkError e) {
                available = false;
            }
            LimeLog.info("PyroWave available: " + available);
        }
        return available;
    }

    /**
     * The renderer for a stream presenting on [surface] (the DELOS output stage's decoder surface when [stage]), or null
     * when it cannot be created. A 10-bit stream shows in HDR10 whenever the host is in HDR mode (setHdrMode), in SDR
     * otherwise.
     */
    public static PyroWaveRenderer create(Surface surface, boolean stage, int width, int height, int frameRate,
                                          boolean chroma444, boolean fullRange, int matrix, boolean tenBit) {
        long handle = nativeCreate(surface, stage, width, height, frameRate, chroma444, fullRange, matrix, tenBit);
        return handle != 0 ? new PyroWaveRenderer(handle) : null;
    }

    /**
     * Moves the presentation to [surface]: the stream's window, or the DELOS output stage's decoder surface when [stage].
     * Blocks for at most a frame; on return the old surface has no producer left. False when the move failed (the
     * renderer then shows nothing until a move succeeds).
     */
    public boolean setOutput(Surface surface, boolean stage) {
        final long h = handle;
        return h != 0 && nativeSetOutput(h, surface, stage);
    }

    /** Frames presented so far on any output; one presented after {@link #setOutput} shows on the new output. */
    public long presentedFrames() {
        final long h = handle;
        return h != 0 ? nativeGetPresentedFrames(h) : 0;
    }

    /** The GPU time of the last decoded frame in microseconds, 0 when unknown. */
    public int lastGpuDecodeUs() {
        final long h = handle;
        return h != 0 ? nativeGetLastGpuDecodeUs(h) : 0;
    }

    /** Latched by the native output path; never consumes the performance statistics window. */
    public boolean hasPresentedFrame() {
        final long h = handle;
        return h != 0 && nativeHasPresentedFrame(h);
    }

    /** The host switched HDR on or off. */
    public void setHdrMode(boolean enabled) {
        final long h = handle;
        if (h != 0) {
            nativeSetHdrMode(h, enabled);
        }
    }

    /** Arms GPU preparation on the owning video thread, without blocking decoder startup. */
    public synchronized void prepareLaunchArrival() {
        if (launchArrivalPrepared || handle == 0) return;
        launchArrivalPrepared = true;
        sendLaunchArrivalPose(-1f, true);
    }

    public boolean isLaunchArrivalReady() {
        final long h = handle;
        return h != 0 && nativeIsLaunchArrivalReady(h);
    }

    public synchronized void setLaunchArrivalProgress(float progress) {
        if (handle != 0 && launchArrivalPrepared) sendLaunchArrivalPose(progress, false);
    }

    private void sendLaunchArrivalPose(float progress, boolean prepare) {
        LaunchArrival.writePose(progress, launchArrivalPose);
        nativeSetLaunchArrivalPose(handle, prepare, progress,
                launchArrivalPose[0], launchArrivalPose[1], launchArrivalPose[2],
                launchArrivalPose[3], launchArrivalPose[4], launchArrivalPose[5],
                LaunchArrival.MAX_BLUR_SOURCE_PIXELS);
    }

    public boolean isLaunchArrivalComplete() {
        final long h = handle;
        return h != 0 && nativeIsLaunchArrivalComplete(h);
    }

    public String getLaunchArrivalError() {
        final long h = handle;
        return h != 0 ? nativeGetLaunchArrivalError(h) : "PyroWave renderer has been destroyed";
    }

    /** The frame statistics since the last call, in the order of the STAT_* indices. */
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
    // 1% low of the presented frames x 100, -100 while too few frames
    public static final int STAT_ONE_PERCENT_LOW_FPS_X100 = 11;
    public static final int STAT_GPU_DRAW_FRAMES = 12;
    public static final int STAT_GPU_DRAW_TOTAL_US = 13;
    // Delos diagnostics: how far the video thread (and with it the UDP reads of common-c) falls behind;
    // see PyroWaveBacklog. Times in microseconds, summed over the window, plus the window's maximum.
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
    // Delos diagnostics: what the swapchain was created with (raw Vulkan enums; -1 until it exists), not per window:
    // the present mode (VkPresentModeKHR), the number of images and the pre-transform (VkSurfaceTransformFlagBitsKHR)
    public static final int STAT_PRESENT_MODE = 26;
    public static final int STAT_SWAPCHAIN_IMAGES = 27;
    public static final int STAT_PRE_TRANSFORM = 28;
    // The client time of the total latency (#191): frames whose time from complete (common-c's enqueue time) until their
    // present call returned was measured, and its sum in microseconds
    public static final int STAT_CLIENT_FRAMES = 29;
    public static final int STAT_CLIENT_TOTAL_US = 30;
    public static final int STAT_COUNT = 31;

    public long[] takeStats() {
        long[] stats = new long[STAT_COUNT];
        nativeTakeStats(stats);
        return stats;
    }

    /**
     * The complete time (System.nanoTime) of the frame the DELOS output stage drew with SurfaceTexture timestamp
     * {@code timestampNs}, 0 when unknown: the stage's start of the client time (#191).
     */
    public static long frameCompleteNs(long timestampNs) {
        return nativeFrameCompleteNs(timestampNs);
    }

    public synchronized void destroy() {
        if (handle != 0) {
            nativeDestroy(handle);
            handle = 0;
        }
    }

    private static native boolean nativeIsAvailable();

    private static native long nativeCreate(Surface surface, boolean stage, int width, int height, int frameRate,
                                            boolean chroma444, boolean fullRange, int matrix, boolean tenBit);

    private static native void nativeSetHdrMode(long handle, boolean enabled);
    private static native boolean nativeSetOutput(long handle, Surface surface, boolean stage);
    private static native long nativeGetPresentedFrames(long handle);
    private static native void nativeSetLaunchArrivalPose(long handle, boolean prepare, float progress,
                                                          float scaleX, float scaleY, float skew,
                                                          float warp, float blur, float chromatic,
                                                          float maxBlurSourcePixels);
    private static native boolean nativeIsLaunchArrivalReady(long handle);
    private static native boolean nativeIsLaunchArrivalComplete(long handle);
    private static native String nativeGetLaunchArrivalError(long handle);

    private static native int nativeGetLastGpuDecodeUs(long handle);
    private static native boolean nativeHasPresentedFrame(long handle);

    private static native void nativeTakeStats(long[] out);
    private static native long nativeFrameCompleteNs(long timestampNs);

    private static native void nativeDestroy(long handle);
}

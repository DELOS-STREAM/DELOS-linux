package com.limelight.binding.video;

import android.content.Context;

import com.limelight.LimeLog;
import com.limelight.nvstream.jni.MoonBridge;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * Debug builds only: saves the received video bitstream of a stream unchanged, for the DELOS Tide test bench (#171). Decoding the
 * file gives exactly the pictures the decoder got, without the second compression of a screen recording. Armed by a file named
 * {@code capture-stream} in the app's external files folder ({@code adb shell touch .../files/capture-stream}); each stream then
 * writes {@code stream-<time>.<codec>} (Annex B) and {@code stream-<time>.csv} (frame number, type, receive time in µs, bytes).
 */
final class StreamCapture {
    private final BufferedOutputStream video;
    private final PrintWriter index;
    private final File file;

    private StreamCapture(File file, File csv) throws IOException {
        this.file = file;
        video = new BufferedOutputStream(new FileOutputStream(file), 1 << 20);
        index = new PrintWriter(csv);
        index.println("frame,type,receive_us,bytes");
    }

    /** The capture for a new stream, or null outside debug builds or when the trigger file is missing. */
    static StreamCapture start(Context context, int videoFormat) {
        if (!com.limelight.BuildConfig.DEBUG || context == null) return null;
        File dir = context.getExternalFilesDir(null);
        if (dir == null || !new File(dir, "capture-stream").exists()) return null;
        String ext = (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0 ? "h265"
                : (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0 ? "obu" : "h264";
        String name = "stream-" + System.currentTimeMillis();
        try {
            StreamCapture capture = new StreamCapture(new File(dir, name + "." + ext), new File(dir, name + ".csv"));
            LimeLog.info("Stream capture: writing " + capture.file);
            return capture;
        } catch (IOException e) {
            LimeLog.warning("Stream capture failed to start: " + e);
            return null;
        }
    }

    void write(byte[] data, int length, int frameNumber, int frameType, long receiveTimeUs) {
        try {
            video.write(data, 0, length);
            index.println(frameNumber + "," + frameType + "," + receiveTimeUs + "," + length);
        } catch (IOException e) {
            LimeLog.warning("Stream capture write failed: " + e);
        }
    }

    void close() {
        try { video.close(); } catch (IOException ignored) { }
        index.close();
        LimeLog.info("Stream capture closed: " + file);
    }
}

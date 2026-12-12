package com.limelight.binding.video;

/**
 * DELOS Pearl's bit-rate input (#116): the bits per stream pixel the stream really carries, measured as the net was
 * trained, from the sizes of the last {@link #FRAMES} encoded frames (I-frames included). Hosts send less than the
 * configured rate (CBR without filler), so the configured rate stands in only until the first frame arrives.
 *
 * <p>The decoder thread adds every decode unit ({@link #add}); the GL thread reads {@link #qn} once per frame. The
 * stream's per-frame quantiser ({@link #qp}) travels with it to Pearl.
 */
final class PearlQuality {
    /** The frames the bits are averaged over. */
    static final int FRAMES = 30;

    private final long pixels;
    private final int[] sizes = new int[FRAMES];
    private int count, newest = -1, frameNumber;
    private long sum;
    private volatile float qn;
    private final StreamQp qp;

    /**
     * A stream of {@code width} x {@code height} at the configured {@code bitrateKbps} and {@code fps}, coded as
     * {@code codec} ({@link StreamQpParser#CODEC_H264} ...).
     */
    PearlQuality(int width, int height, int bitrateKbps, int fps, int codec) {
        pixels = (long) width * height;
        qp = new StreamQp(codec, width, height);
        qn = normalised(bitrateKbps * 1000f / ((float) fps * pixels));
    }

    /**
     * Counts a decode unit of {@code bytes} of frame {@code frameNumber}. The units of one frame (an IDR frame comes as
     * its parameter sets and its picture) add up to that frame's size.
     */
    void add(int frameNumber, int bytes) {
        if (count > 0 && frameNumber == this.frameNumber) {
            sizes[newest] += bytes;
        } else {
            newest = (newest + 1) % FRAMES;
            if (count == FRAMES) sum -= sizes[newest];
            else count++;
            sizes[newest] = bytes;
            this.frameNumber = frameNumber;
        }
        sum += bytes;
        qn = normalised(sum * 8f / (count * (float) pixels));
    }

    /** The stream's per-frame quantiser, read from the decode units' bitstream. */
    StreamQp qp() { return qp; }

    /** The net's bit-rate input now ({@link PearlNet#qn} of the measured bits per pixel). */
    float qn() { return qn; }

    /** The net's input for {@code bpp} bits per pixel, kept within {@link PearlNet#Q_MIN_BPP}..{@link PearlNet#Q_MAX_BPP}. */
    static float normalised(float bpp) {
        return PearlNet.qn(Math.max(PearlNet.Q_MIN_BPP, Math.min(PearlNet.Q_MAX_BPP, bpp)));
    }
}

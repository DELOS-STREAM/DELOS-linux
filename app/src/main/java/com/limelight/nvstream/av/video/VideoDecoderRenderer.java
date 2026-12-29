package com.limelight.nvstream.av.video;

public abstract class VideoDecoderRenderer {
    public abstract int setup(int format, int width, int height, int redrawRate);

    public abstract void start();

    public abstract void stop();

    /** The stream is ending: a submitDecodeUnit that waits for the decoder gives up. From any thread, before {@link #stop}. */
    public void prepareForStop() {}

    // This is called once for each frame-start NALU. This means it will be called several times
    // for an IDR frame which contains several parameter sets and the I-frame data.
    public abstract int submitDecodeUnit(byte[] decodeUnitData, int decodeUnitLength, int decodeUnitType,
                                         int frameNumber, int frameType, char frameHostProcessingLatency,
                                         long receiveTimeUs, long enqueueTimeUs);
    
    /** The host sends another picture size from the next keyframe on; called between two decode units, on their thread. */
    public void changeSize(int width, int height) {}

    public abstract void cleanup();

    public abstract int getCapabilities();

    public abstract void setHdrMode(boolean enabled, byte[] hdrMetadata);

    /**
     * Delos: the times given to submitDecodeUnit are System.nanoTime's, in microseconds. Without it the renderer takes the first frame as
     * having just come, which is wrong for a renderer set up only when that frame was there: every later frame then seems to lie in the
     * future, and neither its decode time nor the total latency can be measured. Call it before setup.
     */
    public void setFrameTimesAreNanoTime() {}

    /**
     * Delos: the host may send fewer frames than setup's rate (a console's 30 fps game under a setting of 60), so the frame pacing follows
     * the rate that arrives. A PC sends what it was asked for and never needs it. Call it before setup.
     */
    public void followArrivalRate() {}

    /**
     * Delos: an XBOX was asked for this picture size (0 x 0: for none). It starts its video again soon after its first pictures, so those do
     * not mean yet that the stream runs. Call it before setup, and again when another size is asked for.
     */
    public void askedSize(int width, int height) {}
}

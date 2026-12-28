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
}

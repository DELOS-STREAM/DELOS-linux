package com.limelight.binding.video;

/** Input-thread-only measurements of complete video units, excluding audio and control traffic. */
final class StreamReceiveWindow {
    record Sample(float rateMbps, float jitterMs) {}

    private long previousUs = Long.MIN_VALUE;
    private long bytes;
    private int frames, count;
    private double mean, m2;

    void record(long completeUs, int length) {
        bytes += length;
        frames++;
        long delta = completeUs - previousUs;
        if (previousUs != Long.MIN_VALUE && delta > 0 && delta < 1_000_000) {
            double difference = delta - mean;
            mean += difference / ++count;
            m2 += difference * (delta - mean);
        }
        previousUs = completeUs;
    }

    Sample drain(long elapsedMs) {
        Sample sample = new Sample(frames == 0 || elapsedMs <= 0 ? -1f : bytes * .008f / elapsedMs,
                count < 2 ? -1f : (float) Math.sqrt(m2 / count) / 1000f);
        bytes = 0;
        frames = count = 0;
        mean = m2 = 0;
        return sample;
    }
}

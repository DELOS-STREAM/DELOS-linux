package com.limelight.binding.video;

import android.os.Handler;
import android.os.HandlerThread;
import android.view.Choreographer;

import androidx.annotation.RequiresApi;

/**
 * The compositor's own prediction of when each vsync's frame reaches the screen (Choreographer FrameData, Android 13+), for
 * the direct decoder output on devices whose MediaCodec render callback only echoes the requested time: a frame handed to the
 * display at {@code t} is latched at the first vsync whose deadline is not before {@code t} and shown at that vsync's
 * expected presentation time. An estimate, used only where the device reports no real present time.
 */
@RequiresApi(33)
final class PresentTimeline implements Choreographer.VsyncCallback {
    private final PresentTimelineMath math = new PresentTimelineMath();
    private final HandlerThread thread = new HandlerThread("Video - Present timeline");
    private volatile boolean running = true;

    PresentTimeline() {
        thread.start();
        new Handler(thread.getLooper()).post(() -> Choreographer.getInstance().postVsyncCallback(this));
    }

    @Override
    public void onVsync(Choreographer.FrameData data) {
        Choreographer.FrameTimeline[] timelines = data.getFrameTimelines();
        if (timelines.length > 0) math.record(timelines[0].getDeadlineNanos(), timelines[0].getExpectedPresentationTimeNanos());
        if (running) Choreographer.getInstance().postVsyncCallback(this);
    }

    long estimate(long handedNs) { return math.estimate(handedNs); }

    void stop() {
        running = false;
        thread.quitSafely();
    }
}

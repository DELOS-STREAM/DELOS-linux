package com.limelight.binding.input.touch;

import android.os.Handler;
import android.os.Looper;

/** A {@link TouchTimer} on Android's main looper, where the touches arrive. */
public final class HandlerTouchTimer implements TouchTimer {
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void post(Runnable action) {
        handler.post(action);
    }

    @Override
    public void postDelayed(Runnable action, long delayMs) {
        handler.postDelayed(action, delayMs);
    }

    @Override
    public void removeCallbacks(Runnable action) {
        handler.removeCallbacks(action);
    }

    @Override
    public void removeAll() {
        handler.removeCallbacksAndMessages(null);
    }
}

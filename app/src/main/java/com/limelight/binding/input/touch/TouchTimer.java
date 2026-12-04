package com.limelight.binding.input.touch;

/**
 * The delayed work of one touch context (a long press, a tap's late button release, a flick's momentum), run on the
 * thread that delivers the touches: Android's main looper ({@link HandlerTouchTimer}), the window's event thread on
 * DELOS for Linux. Each context has its own, so {@link #removeAll()} touches no other context's work.
 */
public interface TouchTimer {
    void post(Runnable action);

    void postDelayed(Runnable action, long delayMs);

    void removeCallbacks(Runnable action);

    /** Drops every pending action of this timer. */
    void removeAll();
}

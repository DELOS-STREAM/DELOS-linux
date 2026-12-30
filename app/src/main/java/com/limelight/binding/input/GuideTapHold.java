package com.limelight.binding.input;

/**
 * Guide/Home and Back during a stream. Pure state with the caller's clock, no Android types: the controller handler feeds it the button
 * edges, the hold timer and the other buttons (one instance per button) and does what it returns.
 * <ul>
 * <li>Home on a PC stream (owner, 2026-12-30): a tap asks for one short Guide press on release, so a short press works (DELOS-android#320), a
 * hold of {@link #HOLD_MS} for Task View without any Guide; another button used meanwhile makes it Guide until its release
 * ({@link #chord}). Nothing but the stream menu's own buttons opens the menu.</li>
 * <li>Back on a PC stream (issue #102; always, owner, 2026-12-30): the same without the chords.</li>
 * <li>A console: its own button from the press ({@link #pressGuide}).</li>
 * </ul>
 * A USB controller's reports come on their own thread, the timer on the main one: hence synchronized.
 */
public final class GuideTapHold {
    /** How long the button must be held to be Task View (owner, 2026-11-24): a tap stays well under it. */
    public static final int HOLD_MS = 300;

    /** What the controller handler does for an edge or the timer. */
    public enum Action {
        /** Nothing now (the press is still undecided, or the edge belongs to no press). */
        NONE,
        /** Release Guide on the host: the button that was Guide came up. */
        GUIDE_UP,
        /** A tap requests an independently timed Guide pulse. */
        GUIDE_TAP,
        /** A hold requests Win+Tab. */
        TASK_VIEW,
    }

    private boolean down;
    private boolean guide;
    private boolean decided;
    private long downAt;

    /** The button went down at {@code nowMs} (a repeat of a held button changes nothing). The caller starts the hold timer when this returns true. */
    public synchronized boolean onDown(long nowMs) {
        if (down) return false;
        down = true;
        guide = false;
        decided = false;
        downAt = nowMs;
        return true;
    }

    /** A button that is the host's from the press (a console's, or a Home recorded for the stream menu): returns whether Guide went down now (a repeat changes nothing). */
    public synchronized boolean pressGuide(long nowMs) {
        if (down) return false;
        down = true;
        guide = true;
        decided = true;
        downAt = nowMs;
        return true;
    }

    /**
     * Another button, trigger or stick was used while Home is down on a PC stream: while the press is undecided this makes it Guide until its
     * release, for Steam's Guide chords. Returns whether Guide went down now.
     */
    public synchronized boolean chord() {
        if (!down || decided) return false;
        decided = true;
        guide = true;
        return true;
    }

    /** The hold timer fired at {@code nowMs}; a timer that runs early, late after a release or twice does nothing. */
    public synchronized Action onHoldTimeout(long nowMs) {
        if (!down || decided || nowMs - downAt < HOLD_MS) return Action.NONE;
        decided = true;
        return Action.TASK_VIEW;
    }

    /** The button came up. The caller cancels the hold timer. */
    public synchronized Action onUp() {
        if (!down) return Action.NONE;
        down = false;
        if (guide) {
            guide = false;
            return Action.GUIDE_UP;
        }
        return decided ? Action.NONE : Action.GUIDE_TAP;
    }

    /** Forgets a press in progress (the controller went away or the stream stopped); returns whether Guide was down. */
    public synchronized boolean reset() {
        boolean wasGuide = guide;
        down = false;
        guide = false;
        decided = false;
        return wasGuide;
    }

    public synchronized boolean isGuideDown() {
        return guide;
    }
}

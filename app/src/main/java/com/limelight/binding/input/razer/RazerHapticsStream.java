package com.limelight.binding.input.razer;

/**
 * When frames go to a Kishi's haptics interface ({@link RazerHaptics}). The device rules, from rumblebridge and the tests
 * on the XL, live here so every platform keeps them:
 * <ol>
 *     <li>Only stream frames ({@link RazerHaptics#report}) are ever written; anything else (a query, a setting, another
 *     report) leaves the pad silent until it is unplugged.</li>
 *     <li>While the rumble is audible, one 30 ms frame every 30 ms; when it stops, one silent frame at once. A frame plays
 *     for 30 ms only, so a sender that stalls or dies stops the motors by itself.</li>
 *     <li>Nothing while idle: idle keep-alive frames kept the pad awake through its 15-minute sleep and it then answered
 *     frames without vibrating.</li>
 *     <li>The pad echoes every frame. {@link RazerHaptics#DEAD_AFTER_UNANSWERED} frames in a row without an echo mean the
 *     haptics are dead: the stream stops for good and says so once ({@link Transport#dead}); a replugged pad gets a new
 *     stream.</li>
 * </ol>
 * The platform supplies the writes and a repeating 30 ms tick ({@link Transport}); the stream is pure logic, the same in
 * DELOS for Android, Linux (this file) and Apple ({@code RazerHapticsStream.swift}).
 */
public final class RazerHapticsStream {
    /** What a platform does for the stream. Called with the stream's lock held. */
    public interface Transport {
        /** Writes one 64-byte output report to the haptics interface; false when the write failed. */
        boolean send(byte[] report);

        /** Starts calling {@link #tick} every {@link RazerHaptics#FRAME_MS} ms until {@link #stopTicks}. */
        void startTicks();

        /** Stops the ticks; a tick already on its way is ignored by the stream. */
        void stopTicks();

        /** The haptics stopped answering: tell the user once to replug the controller. */
        void dead();
    }

    private final Transport transport;
    private int left;
    private int right;
    private boolean streaming;
    private boolean dead;
    private boolean closed;
    private int unanswered;

    public RazerHapticsStream(Transport transport) {
        this.transport = transport;
    }

    /**
     * The rumble to play from now on, each channel 0-255 (left = heavy motor, right = light motor). Starts the 30 ms frames
     * when it becomes audible and sends the silent frame when it stops; a change while streaming goes out with the next tick.
     */
    public synchronized void setLevels(int left, int right) {
        if (closed || dead) return;
        this.left = Math.max(0, Math.min(255, left));
        this.right = Math.max(0, Math.min(255, right));
        boolean audible = RazerHaptics.audible(this.left, this.right);
        if (audible && !streaming) {
            streaming = true;
            sendFrame();
            if (streaming) transport.startTicks();
        } else if (!audible && streaming) {
            stopStreaming();
        }
    }

    /** One tick of the 30 ms clock: the next frame with the levels in effect. */
    public synchronized void tick() {
        if (!streaming) return;
        sendFrame();
    }

    /** The pad answered a frame (input report 1 echoing it). */
    public synchronized void echo() {
        unanswered = 0;
    }

    /** The interface goes away (unplugged, released at the end of a stream): a running rumble stops with the silent frame. */
    public synchronized void close() {
        if (closed) return;
        if (streaming) stopStreaming();
        closed = true;
    }

    /** Whether frames are going out right now. */
    public synchronized boolean isStreaming() {
        return streaming;
    }

    /** Whether the haptics stopped answering (until the pad is replugged). */
    public synchronized boolean isDead() {
        return dead;
    }

    private void sendFrame() {
        if (unanswered >= RazerHaptics.DEAD_AFTER_UNANSWERED) {
            streaming = false;
            dead = true;
            transport.stopTicks();
            transport.dead();
            return;
        }
        unanswered++;
        transport.send(RazerHaptics.report(left, right));
    }

    private void stopStreaming() {
        streaming = false;
        transport.stopTicks();
        unanswered++;
        transport.send(RazerHaptics.silentReport());
    }
}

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
 *     <li>The pad echoes every frame. {@link RazerHaptics#SILENT_AFTER_UNANSWERED} frames in a row without an echo mean it
 *     stopped answering ({@link Transport#silent}). The frames go on, because the pad comes back by itself: a Kishi V3 Pro
 *     XL stopped answering everything, buttons and sticks too, after a few changes of its own vibration strength (Razer
 *     button with L1/R1) and woke when a stick moved (iPad, 2026-12-13). Its next echo says so
 *     ({@link Transport#answering}) and the frames vibrate again. A pad still silent after
 *     {@link RazerHaptics#DEAD_AFTER_UNANSWERED} frames is reported once for replugging ({@link Transport#dead}), again
 *     only after it has answered in between.</li>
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

        /** The pad stopped answering ({@link RazerHaptics#SILENT_AFTER_UNANSWERED} frames in a row without an echo); the frames go on. */
        void silent();

        /** The pad answers again after {@link #silent}: its echo came [unanswered] frames after the one before. */
        void answering(int unanswered);

        /** The pad stayed silent through {@link RazerHaptics#DEAD_AFTER_UNANSWERED} frames: tell the user once to replug it. */
        void dead();
    }

    private final Transport transport;
    private int left;
    private int right;
    private boolean streaming;
    private boolean closed;
    /** Frames written since the pad's last echo. */
    private int unanswered;

    public RazerHapticsStream(Transport transport) {
        this.transport = transport;
    }

    /**
     * The rumble to play from now on, each channel 0-255 (left = heavy motor, right = light motor). Starts the 30 ms frames
     * when it becomes audible and sends the silent frame when it stops; a change while streaming goes out with the next tick.
     */
    public synchronized void setLevels(int left, int right) {
        if (closed) return;
        this.left = Math.max(0, Math.min(255, left));
        this.right = Math.max(0, Math.min(255, right));
        boolean audible = RazerHaptics.audible(this.left, this.right);
        if (audible && !streaming) {
            streaming = true;
            sendFrame();
            transport.startTicks();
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
        if (unanswered > RazerHaptics.SILENT_AFTER_UNANSWERED) transport.answering(unanswered);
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

    private void sendFrame() {
        write(RazerHaptics.report(left, right));
    }

    private void stopStreaming() {
        streaming = false;
        transport.stopTicks();
        write(RazerHaptics.silentReport());
    }

    /**
     * Writes one frame. The frames counted before it have had their time to be echoed (the pad answers in about 1 ms, the
     * next frame comes 30 ms later), so a silence is reported before the frame that completes it.
     */
    private void write(byte[] report) {
        if (unanswered == RazerHaptics.SILENT_AFTER_UNANSWERED) transport.silent();
        if (unanswered == RazerHaptics.DEAD_AFTER_UNANSWERED) transport.dead();
        unanswered++;
        transport.send(report);
    }
}

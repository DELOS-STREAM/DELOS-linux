package com.limelight.binding.input.razer;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * When frames go to a Kishi's haptics interface ({@link RazerHaptics}). The device rules, from rumblebridge and the tests
 * on the XL, live here so every platform keeps them:
 * <ol>
 *     <li>Only stream frames ({@link RazerHaptics#report(RazerPair[][], RazerPair[][])}: one band per channel, or two for
 *     DualSense haptics' detail and deep body) are ever written; anything else (a query, a setting, another report) leaves
 *     the pad silent until it is unplugged.</li>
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
 * Three sources fill the frames: two-level rumble ({@link #setLevels}), a DualSense haptics waveform ({@link #playWaveform},
 * turned into keyframes by a {@link SensaAnalyser}) and interface clicks of one or more frames ({@link #playOnce}). A
 * click takes the next frames; while the waveform's frame vibrates it plays instead of the levels; "audible" is any of
 * them. The analyser runs on the tick, under the stream's lock.
 *
 * <p>The platform supplies the writes and a repeating 30 ms tick ({@link Transport}); the stream is pure logic, the same in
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
    /** The frames of a click still to play, one per frame. */
    private final ArrayDeque<byte[]> once = new ArrayDeque<>();
    /** The waveform's analyser, made with the first unit. */
    private SensaAnalyser sensa;

    public RazerHapticsStream(Transport transport) {
        this.transport = transport;
    }

    /**
     * The rumble to play from now on, each channel 0-255 (left = heavy motor, right = light motor). Starts the 30 ms frames
     * when it becomes audible and sends the silent frame when it stops (once a waveform playing too has ended); a change
     * while streaming goes out with the next tick.
     */
    public synchronized void setLevels(int left, int right) {
        if (closed) return;
        this.left = Math.max(0, Math.min(255, left));
        this.right = Math.max(0, Math.min(255, right));
        boolean audible = RazerHaptics.audible(this.left, this.right);
        if (audible && !streaming) {
            start();
        } else if (!audible && streaming && once.isEmpty() && (sensa == null || sensa.isIdle())) {
            stopStreaming();
        }
    }

    /**
     * One unit of DualSense haptics PCM (signed 16-bit little-endian stereo at [sampleRate]: a PS5's 6 kHz or a PC's 48 kHz)
     * to play as its waveform, at the user's controller rumble [strength] (0-100 %). Starts the frames on the first unit
     * above the silence floor; the frames stop by themselves, with the silent frame, once the waveform's frame is silent.
     */
    public synchronized void playWaveform(byte[] pcm, int sampleRate, int strength) {
        if (closed) return;
        if (sensa == null) sensa = new SensaAnalyser();
        sensa.setStrength(Math.max(0, Math.min(100, strength)));
        // Units that came while the pad was still are stale: the frames start at the unit that made them start
        if (!streaming) sensa.discardQueued();
        if (sensa.feed(pcm, sampleRate) && !streaming) start();
    }

    /**
     * Plays [frames], an interface click ({@link RazerHaptics#clickFrames}), as the next frames, back to back: the first at
     * once while the pad is idle, else with the next tick, each in place of the waveform's or the levels' frame. The frames
     * stop after the last with the silent frame when nothing else vibrates. A newer click replaces the frames of one still
     * waiting.
     */
    public synchronized void playOnce(byte[][] frames) {
        if (closed || frames.length == 0) return;
        once.clear();
        once.addAll(Arrays.asList(frames));
        if (!streaming) start();
    }

    /**
     * One tick of the 30 ms clock: the next frame with the waveform or the levels in effect, or the silent frame and the end
     * of the ticks when neither vibrates any more.
     */
    public synchronized void tick() {
        if (!streaming) return;
        if (!sendFrame()) stopStreaming();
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

    private void start() {
        streaming = true;
        if (sendFrame()) transport.startTicks();
        else streaming = false;
    }

    /**
     * Writes the next frame: a waiting click, else the waveform's while it vibrates, else the levels'. False, writing
     * nothing, when none does.
     */
    private boolean sendFrame() {
        byte[] report = once.poll();
        if (report != null) {
            write(report);
            return true;
        }
        if (sensa != null) {
            SensaFrame frame = sensa.nextFrame();
            if (frame.audible()) {
                write(frame.twoBandReport());
                return true;
            }
        }
        if (!RazerHaptics.audible(left, right)) return false;
        write(RazerHaptics.report(left, right));
        return true;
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

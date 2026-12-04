package com.limelight.binding.video;

import java.util.Arrays;

/**
 * The per-frame figures of the A/B measurement (DELOS-android #173), the same for every pacing mode and for GameStream
 * and PlayStation streams, so two runs can be compared; ported from the Linux engine's A/B (DELOS-linux #3, #6):
 * <ul>
 * <li>decode: Moonlight's definition, from the decode unit's enqueue time (the frame complete, its presentation
 *     timestamp) until the frame left the codec;</li>
 * <li>frame wait: the frame left the codec until it was handed to the display: its release, or its render timestamp
 *     when that is later (Moonlight Qt's frame queue delay);</li>
 * <li>hand-off: the release call itself;</li>
 * <li>present: from the hand-over until the display presented it, and the whole way from the codec to the display
 *     (the codec's frame-rendered callback; only with direct output, unavailable with the upscaler). Some codecs report
 *     the render timestamp they were given instead of the presentation (the Odin's A/B on 2026-12-05 showed callback
 *     times equal to the render timestamps); a callback time that is not clearly after the hand-over is no
 *     presentation, and the present figures stay unavailable rather than 0.</li>
 * </ul>
 * Frames dropped before their release are skipped; released frames the display replaced before presenting them are
 * unshown. Rings are preallocated; only {@link #drain} allocates (once a second). Methods are synchronized: the
 * renderer thread, the frame-rendered callback and the input thread (which drains) share the figures.
 */
public final class AbFrames {
    private static final int RING = 512;
    private static final int PENDING = 64;
    // A decode time beyond this is a clock mix-up or a stall, not a decode
    private static final long MAX_DECODE_NS = 1_000_000_000L;
    // A real presentation comes at least a latch and a scan-out after the hand-over; a callback time closer than this is
    // the codec echoing the render timestamp
    static final long MIN_PRESENT_NS = 1_000_000L;

    /** One statistics window's figures; a stage nobody measured is null (unavailable, never 0). */
    public static final class Window {
        final long durationNs;
        final int decoded, released, skipped, presented, unshown;
        final StageSummary decode, handOff, frameWait, present, toPresent;

        Window(long durationNs, int decoded, int released, int skipped, int presented, int unshown,
               StageSummary decode, StageSummary handOff, StageSummary frameWait, StageSummary present, StageSummary toPresent) {
            this.durationNs = durationNs;
            this.decoded = decoded;
            this.released = released;
            this.skipped = skipped;
            this.presented = presented;
            this.unshown = unshown;
            this.decode = decode;
            this.handOff = handOff;
            this.frameWait = frameWait;
            this.present = present;
            this.toPresent = toPresent;
        }
    }

    /** A ring of one stage's samples in a window. */
    private static final class Samples {
        private final long[] ring = new long[RING];
        private int count;
        private long sum, max;

        void add(long ns) {
            ring[count++ % RING] = ns;
            sum += ns;
            if (ns > max) max = ns;
        }

        StageSummary drain(long[] scratch) {
            if (count == 0) return null;
            int kept = Math.min(count, RING);
            System.arraycopy(ring, 0, scratch, 0, kept);
            Arrays.sort(scratch, 0, kept);
            StageSummary summary = new StageSummary(count, sum / (float) count / 1e6f,
                    scratch[LatencyStages.percentileIndex(kept, 0.95)] / 1e6f, max / 1e6f);
            count = 0;
            sum = 0;
            max = 0;
            return summary;
        }
    }

    private final Samples decode = new Samples(), handOff = new Samples(), frameWait = new Samples(),
            present = new Samples(), toPresent = new Samples();
    private final long[] scratch = new long[RING];
    private int decoded, released, skipped, presented, unshown;
    private long skippedTotal, unshownTotal;
    private long windowStartNs = Long.MIN_VALUE;
    // Released frames waiting for their presentation: PTS, when they left the codec, when the display had them
    private final long[] pendingPts = new long[PENDING], pendingDecoded = new long[PENDING], pendingHanded = new long[PENDING];
    private int head, pending;
    /** Presentation times, for the 1 % low of what the display really showed. */
    private final FrameTimes presentTimes = new FrameTimes();

    /** A frame left the codec at {@code dequeueNs}; its decode unit was complete at {@code enqueuedNs}. */
    synchronized void onDecoded(long enqueuedNs, long dequeueNs) {
        decoded++;
        long ns = dequeueNs - enqueuedNs;
        if (ns >= 0 && ns < MAX_DECODE_NS) decode.add(ns);
    }

    /** A decoded frame was dropped before its release (a newer one replaced it). */
    synchronized void onSkipped() {
        skipped++;
        skippedTotal++;
    }

    /**
     * The frame with {@code ptsUs} that left the codec at {@code dequeueNs} was released from {@code releaseStartNs}
     * to {@code releaseEndNs} with render timestamp {@code timestampNs} (0 or a past time: show as soon as possible).
     */
    synchronized void onReleased(long ptsUs, long dequeueNs, long releaseStartNs, long releaseEndNs, long timestampNs) {
        released++;
        long handedNs = Math.max(releaseStartNs, timestampNs);
        frameWait.add(Math.max(0, handedNs - dequeueNs));
        handOff.add(Math.max(0, releaseEndNs - releaseStartNs));
        if (pending == PENDING) {
            head = (head + 1) % PENDING;
            pending--;
        }
        int tail = (head + pending) % PENDING;
        pendingPts[tail] = ptsUs;
        pendingDecoded[tail] = dequeueNs;
        pendingHanded[tail] = handedNs;
        pending++;
    }

    /**
     * The display presented the frame with {@code ptsUs} at {@code presentNs}. Released frames before it that were
     * never presented were replaced in the display and count as unshown.
     */
    synchronized void onPresented(long ptsUs, long presentNs) {
        for (int i = 0; i < pending; i++) {
            int slot = (head + i) % PENDING;
            if (pendingPts[slot] != ptsUs) continue;
            presented++;
            unshown += i;
            unshownTotal += i;
            long handedNs = pendingHanded[slot];
            if (presentNs - handedNs >= MIN_PRESENT_NS) {
                present.add(presentNs - handedNs);
                toPresent.add(presentNs - pendingDecoded[slot]);
                presentTimes.add(presentNs);
            }
            head = (slot + 1) % PENDING;
            pending -= i + 1;
            return;
        }
    }

    /** The output changed (upscaler, recovery): frames released before can no longer be matched to a presentation. */
    synchronized void forgetPending() {
        pending = 0;
    }

    /** The window since the last call, then a new one; null on the first call (no window yet). */
    synchronized Window drain(long nowNs) {
        long start = windowStartNs;
        windowStartNs = nowNs;
        Window window = start == Long.MIN_VALUE ? null : new Window(nowNs - start, decoded, released, skipped, presented, unshown,
                decode.drain(scratch), handOff.drain(scratch), frameWait.drain(scratch), present.drain(scratch), toPresent.drain(scratch));
        if (window == null) {
            decode.drain(scratch);
            handOff.drain(scratch);
            frameWait.drain(scratch);
            present.drain(scratch);
            toPresent.drain(scratch);
        }
        decoded = released = skipped = presented = unshown = 0;
        return window;
    }

    /** The 1 % low of the presented frames, -1 while too few were presented (or presentation is unknown). */
    synchronized float presentedOnePercentLowFps() {
        return presentTimes.onePercentLowFps();
    }

    /** Frames dropped before their release and frames the display replaced, over the whole stream. */
    synchronized long droppedTotal() {
        return skippedTotal + unshownTotal;
    }
}

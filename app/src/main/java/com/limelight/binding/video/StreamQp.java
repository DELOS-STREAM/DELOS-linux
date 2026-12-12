package com.limelight.binding.video;

import java.util.Locale;

/**
 * DELOS Pearl's per-frame quantiser input (#116, "Stream QP" in docs/PEARL.md): the base QP and type of the newest
 * picture, read from the bitstream ({@link StreamQpParser}), and how coarse that is as a quantiser step.
 *
 * <p>The decoder thread adds every decode unit ({@link #add}) and drains the diagnostic summary ({@link #takeSummary});
 * the GL thread reads {@link #frame} and {@link #meanQstep} once per frame: the frame is one volatile long, so the
 * fields of one picture always come together. It is the newest picture the decoder was given, which with the usual
 * one-frame decoder queue is the drawn one or the one after it. The drawn picture's own record comes from
 * {@link #drawn}: the decoder thread tells which presentation time a picture went into the codec with ({@link #queued})
 * and which render timestamp its decoded frame was handed to the display with ({@link #released}); the GL thread looks
 * up the timestamp of the frame it draws.
 */
final class StreamQp {
    /**
     * A picture whose stream bits per pixel stay below this is a near-empty inter frame ({@link #nearEmpty}): about
     * 1.5 KB at 1080p, where VideoToolbox's repeated frames measured about 1 KB and a moving picture tens of KB.
     */
    static final float NEAR_EMPTY_BPP = 0.006f;
    /**
     * An inter picture smaller than this share of the mean size of the {@link #MEAN_FRAMES} pictures before it is
     * near-empty too, and {@link #belowMean}: on the steps bench's 30-in-60 streams (2026-12-12) this caught 90 % of
     * VideoToolbox's repeated frames (the bit rule alone 60 %) and no new picture of NVENC or VideoToolbox.
     */
    static final float NEAR_EMPTY_RATIO = 0.2f;
    /** The pictures {@link #meanQstep} averages over, as {@link PearlQuality#FRAMES}. */
    static final int MEAN_FRAMES = PearlQuality.FRAMES;
    /** The diagnostic summary's window. */
    static final long SUMMARY_MS = 5000;
    /** The pictures queued or released whose records {@link #drawn} can still find. */
    static final int TRACKED = 32;

    private static final long KNOWN = 1L << 18, NEAR_EMPTY = 1L << 19, BELOW_MEAN = 1L << 31;

    /**
     * AV1's quantiser for 8-bit video per base_q_idx (AV1 specification 7.12.2, Ac_Qlookup[0]). Divided by 8 it is on
     * the HEVC scale: both reach about 228 at their top (AV1 255, HEVC QP 51).
     */
    private static final short[] AV1_AC_Q = {
            4, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22,
            23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38,
            39, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53, 54,
            55, 56, 57, 58, 59, 60, 61, 62, 63, 64, 65, 66, 67, 68, 69, 70,
            71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81, 82, 83, 84, 85, 86,
            87, 88, 89, 90, 91, 92, 93, 94, 95, 96, 97, 98, 99, 100, 101, 102,
            104, 106, 108, 110, 112, 114, 116, 118, 120, 122, 124, 126, 128, 130, 132, 134,
            136, 138, 140, 142, 144, 146, 148, 150, 152, 155, 158, 161, 164, 167, 170, 173,
            176, 179, 182, 185, 188, 191, 194, 197, 200, 203, 207, 211, 215, 219, 223, 227,
            231, 235, 239, 243, 247, 251, 255, 260, 265, 270, 275, 280, 285, 290, 295, 300,
            305, 311, 317, 323, 329, 335, 341, 347, 353, 359, 366, 373, 380, 387, 394, 401,
            408, 416, 424, 432, 440, 448, 456, 465, 474, 483, 492, 501, 510, 520, 530, 540,
            550, 560, 571, 582, 593, 604, 615, 627, 639, 651, 663, 676, 689, 702, 715, 729,
            743, 757, 771, 786, 801, 816, 832, 848, 864, 881, 898, 915, 933, 951, 969, 988,
            1007, 1026, 1046, 1066, 1087, 1108, 1129, 1151, 1173, 1196, 1219, 1243, 1267, 1292, 1317, 1343,
            1369, 1396, 1423, 1451, 1479, 1508, 1537, 1567, 1597, 1628, 1660, 1692, 1725, 1759, 1793, 1828,
    };

    private final int codec;
    private final long nearEmptyBytes;
    private final StreamQpParser parser;
    private volatile long frame;
    private volatile float meanQstep;
    private int sequence;
    // log2 of the last MEAN_FRAMES read pictures' Qstep, decoder thread only
    private final float[] logQsteps = new float[MEAN_FRAMES];
    private int logCount, logNewest = -1;
    private double logSum;
    // The sizes of the last MEAN_FRAMES pictures, decoder thread only
    private final int[] sizes = new int[MEAN_FRAMES];
    private int sizeCount, sizeNewest = -1;
    private long sizeSum;
    // The newest picture's record until it is queued (0: the last unit was no picture), decoder thread only
    private long unqueued;
    // Presentation times and their records (queued), render timestamps and theirs (released); guarded by this
    private final long[] queuedPts = new long[TRACKED], queuedFrame = new long[TRACKED];
    private final long[] shownTimestamp = new long[2 * TRACKED], shownFrame = new long[2 * TRACKED];
    private int queuedNext, shownNext;
    // drawn's look-ups that found their picture and that did not, for the summary; guarded by this
    private int drawnFound, drawnMissed;

    // The summary's window, decoder thread only
    private long windowStartMs = -1;
    private int frames, known, intra, nearEmptyFrames, minQp, maxQp;
    private long sumQp;
    private double sumQstep;

    /** A stream of {@code codec} ({@link StreamQpParser#CODEC_H264} ...) at {@code width} x {@code height}. */
    StreamQp(int codec, int width, int height) {
        this.codec = codec;
        parser = new StreamQpParser(codec);
        nearEmptyBytes = (long) (NEAR_EMPTY_BPP * width * height / 8);
    }

    /** Reads the decode unit {@code data[0..length)}; a unit with a picture becomes the newest {@link #frame}. */
    void add(byte[] data, int length) {
        unqueued = 0;
        int result;
        try {
            result = parser.parse(data, length);
        } catch (RuntimeException e) {
            // The stream's headers are network input and only steer the picture's look: a parser fault costs this
            // picture's reading, never the stream
            result = StreamQpParser.UNKNOWN;
        }
        if (result == StreamQpParser.NO_PICTURE) return;
        long value = ((long) length << 32) | ((long) (sequence = (sequence + 1) & 0x7FF) << 20);
        boolean isKnown = result != StreamQpParser.UNKNOWN;
        if (isKnown) {
            value |= KNOWN | (StreamQpParser.type(result) << 16) | (result & 0xFFFF);
            if (StreamQpParser.type(result) == StreamQpParser.TYPE_INTER) {
                if (sizeCount > 0 && length < NEAR_EMPTY_RATIO * sizeSum / sizeCount) value |= BELOW_MEAN | NEAR_EMPTY;
                if (length <= nearEmptyBytes) value |= NEAR_EMPTY;
            }
        }
        sizeNewest = (sizeNewest + 1) % MEAN_FRAMES;
        if (sizeCount == MEAN_FRAMES) sizeSum -= sizes[sizeNewest];
        else sizeCount++;
        sizes[sizeNewest] = length;
        sizeSum += length;
        if (isKnown) {
            float log = (float) (Math.log(qstep(value)) / Math.log(2.0));
            logNewest = (logNewest + 1) % MEAN_FRAMES;
            if (logCount == MEAN_FRAMES) logSum -= logQsteps[logNewest];
            else logCount++;
            logQsteps[logNewest] = log;
            logSum += log;
            meanQstep = (float) Math.pow(2.0, logSum / logCount);
        }
        frame = value;
        unqueued = value;
        frames++;
        if (isKnown) {
            int qp = StreamQpParser.qp(result);
            if (known == 0 || qp < minQp) minQp = qp;
            if (known == 0 || qp > maxQp) maxQp = qp;
            known++;
            sumQp += qp;
            sumQstep += qstep(value);
            if (StreamQpParser.type(result) == StreamQpParser.TYPE_INTRA) intra++;
            if ((value & NEAR_EMPTY) != 0) nearEmptyFrames++;
        }
    }

    /** The picture of the last {@link #add}ed unit went into the codec with presentation time {@code ptsUs}. */
    void queued(long ptsUs) {
        if (unqueued == 0) return;
        synchronized (this) {
            queuedPts[queuedNext] = ptsUs;
            queuedFrame[queuedNext] = unqueued;
            queuedNext = (queuedNext + 1) % TRACKED;
        }
        unqueued = 0;
    }

    /**
     * The decoded frame of presentation time {@code ptsUs} was handed to the display with render timestamp
     * {@code timestampNs}. A frame released without one carries its presentation time in nanoseconds, which is
     * recorded too.
     */
    synchronized void released(long ptsUs, long timestampNs) {
        for (int i = 1; i <= TRACKED; i++) {
            int slot = (queuedNext - i + TRACKED) % TRACKED;
            if (queuedPts[slot] != ptsUs || queuedFrame[slot] == 0) continue;
            if (timestampNs > 0) show(timestampNs, queuedFrame[slot]);
            show(ptsUs * 1000L, queuedFrame[slot]);
            return;
        }
    }

    private void show(long timestampNs, long value) {
        shownTimestamp[shownNext] = timestampNs;
        shownFrame[shownNext] = value;
        shownNext = (shownNext + 1) % shownTimestamp.length;
    }

    /**
     * The record of the picture whose decoded frame carries the render timestamp {@code timestampNs} (the drawn
     * SurfaceTexture frame's), or 0 when it is not known.
     */
    synchronized long drawn(long timestampNs) {
        for (int i = 1; i <= shownTimestamp.length; i++) {
            int slot = (shownNext - i + shownTimestamp.length) % shownTimestamp.length;
            if (shownTimestamp[slot] == timestampNs && shownFrame[slot] != 0) {
                drawnFound++;
                return shownFrame[slot];
            }
        }
        drawnMissed++;
        return 0;
    }

    /** The newest picture's packed state: {@link #known}, {@link #qp}, {@link #type}, {@link #qstep}, ... of it. */
    long frame() { return frame; }

    /**
     * The geometric mean of the last {@link #MEAN_FRAMES} read pictures' {@link #qstep}: the stream's quantiser level
     * without one picture's swing (key frames, repeated frames). 0 before the first.
     */
    float meanQstep() { return meanQstep; }

    /** Whether the picture's header was read; otherwise only {@link #bytes} and {@link #sequence} are set. 0: none yet. */
    static boolean known(long frame) { return (frame & KNOWN) != 0; }
    /** The picture's base QP: H.264/HEVC slice QP (-12..51, 8-bit scale), AV1 base_q_idx (0..255). */
    static int qp(long frame) { return (short) frame; }
    /** {@link StreamQpParser#TYPE_INTRA} or {@link StreamQpParser#TYPE_INTER}; 0 if not {@link #known}. */
    static int type(long frame) { return (int) (frame >>> 16) & 3; }
    /**
     * An inter picture of almost no bits (below {@link #NEAR_EMPTY_BPP}, or {@link #belowMean}): an unchanged picture
     * or a repeated game frame, which some encoders skip.
     */
    static boolean nearEmpty(long frame) { return (frame & NEAR_EMPTY) != 0; }
    /**
     * An inter picture below {@link #NEAR_EMPTY_RATIO} of the mean size of the pictures before it: a repeated frame
     * among moving ones. Not a still desktop's frames, which are all small alike.
     */
    static boolean belowMean(long frame) { return (frame & BELOW_MEAN) != 0; }
    /** A counter of pictures (11 bits, wrapping): a new value is a new picture. */
    static int sequence(long frame) { return (int) (frame >>> 20) & 0x7FF; }
    /** The picture's decode unit size in bytes. */
    static int bytes(long frame) { return (int) (frame >>> 32); }

    /**
     * The picture's quantiser step in 8-bit code values: 2^((QP − 4) / 6) for H.264 and HEVC (doubling every 6 QP),
     * AV1's quantiser / 8 on the same scale. 0 if not {@link #known}.
     */
    float qstep(long frame) {
        return known(frame) ? qstep(codec, qp(frame)) : 0f;
    }

    /** The quantiser step of {@code qp} in {@code codec} ({@link #qstep(long)}). */
    static float qstep(int codec, int qp) {
        if (codec == StreamQpParser.CODEC_AV1) return AV1_AC_Q[qp & 0xFF] / 8f;
        return (float) Math.pow(2.0, (qp - 4) / 6.0);
    }

    /**
     * The diagnostic log's line for the {@link #SUMMARY_MS} window ending at {@code nowMs}, or null before the window
     * is full or without pictures. Decoder thread.
     */
    String takeSummary(long nowMs) {
        if (windowStartMs < 0) windowStartMs = nowMs;
        if (nowMs - windowStartMs < SUMMARY_MS || frames == 0) return null;
        int found, missed;
        synchronized (this) {
            found = drawnFound;
            missed = drawnMissed;
            drawnFound = drawnMissed = 0;
        }
        String line = known == 0
                ? String.format(Locale.ROOT, "Stream QP %.1f s: %d pictures, none read", (nowMs - windowStartMs) / 1000f, frames)
                : String.format(Locale.ROOT,
                "Stream QP %.1f s: %d pictures, QP min %d avg %.1f max %d, Qstep avg %.2f, %d intra, %d near-empty, %d unread, drawn %d known %d unknown",
                (nowMs - windowStartMs) / 1000f, frames, minQp, (double) sumQp / known, maxQp, sumQstep / known, intra,
                nearEmptyFrames, frames - known, found, missed);
        windowStartMs = nowMs;
        frames = known = intra = nearEmptyFrames = 0;
        sumQp = 0;
        sumQstep = 0;
        return line;
    }
}

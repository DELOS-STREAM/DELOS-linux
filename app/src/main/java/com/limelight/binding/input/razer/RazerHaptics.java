package com.limelight.binding.input.razer;

/**
 * The haptics of the Razer Kishi V3 Pro and V3 Pro XL (docs/RUMBLE.md, "Razer Kishi haptics"). The motors are not driven
 * by the gamepad interface: they sit on a separate USB HID interface, "Razer HD Haptics Specifications" (usage page 0x0E),
 * that takes Razer's own frames. Protocol from github.com/Mokomis/rumblebridge (MIT), {@code rumblebridged.c send_frame}
 * and {@code frames.py}, checked on the XL (Android and macOS).
 *
 * <p>Every write is the 64-byte output report 2: {@code 02 | 13 | 00 | 01 | 0E | 15-byte frame | 44 x 00} (report id,
 * length of what follows the length byte, a zero, fragment 1, command 0x0E = stream frame). The frame is bit-packed, most
 * significant bit first: 7 bits duration in ms, then for each of the two channels (the left grip, then the right grip) a
 * 1 bit (a band follows), four times a 6-bit amplitude and a 7-bit frequency index, a 0 bit (no more bands; a 1 bit when a
 * second band follows) and a 0 bit (no transients). The pad answers every frame with input report 1 echoing it.
 *
 * <p>What the fields do, measured on the XL with a microphone (Mac, 2026-12-13, DELOS-android#284): the four pairs are four
 * keyframes 7.5 ms apart within the 30 ms frame (an envelope and a pitch, not four simultaneous tones); the frequency index
 * is linear, {@link #hertz}; the amplitude follows the code from about 4 to 32 and hardly grows above 40. Both channels are
 * wideband actuators, one per hand.
 *
 * <p>Pure Java with no platform types: DELOS for Linux compiles this file as it is, and DELOS for Apple ports it 1:1
 * ({@code RazerHaptics.swift}). Only {@link #report} may build what is written to the interface; see {@link RazerHapticsStream}
 * for the device rules.
 */
public final class RazerHaptics {
    private RazerHaptics() {
    }

    /** Razer's USB vendor id. */
    public static final int VENDOR_ID = 0x1532;
    /** Kishi V3 Pro (haptics on interface 4). */
    public static final int PRODUCT_KISHI_V3_PRO = 0x0724;
    /** Kishi V3 Pro XL as an Apple host sees it (haptics on interface 2). */
    public static final int PRODUCT_KISHI_V3_PRO_XL_APPLE = 0x0728;
    /** Kishi V3 Pro XL as Android and Linux see it (haptics on interface 4, the gamepad on xpad). */
    public static final int PRODUCT_KISHI_V3_PRO_XL = 0x0729;

    /** The HID usage page of the haptics interface. */
    public static final int USAGE_PAGE = 0x0E;
    /** The haptics collection's usage on that page. */
    public static final int USAGE = 0x2000;
    /** The output report that carries frames, and the input report that echoes them. */
    public static final int OUTPUT_REPORT_ID = 0x02;
    public static final int ECHO_REPORT_ID = 0x01;
    /** Report id included: every report on the interface is this long. */
    public static final int REPORT_SIZE = 64;
    /** The only command DELOS ever sends: a stream frame. */
    public static final int COMMAND_FRAME = 0x0E;
    /** Bytes of the bit-packed frame. */
    public static final int FRAME_BYTES = 15;
    /** How long one frame plays, and how often a frame is sent while the pad rumbles. */
    public static final int FRAME_MS = 30;
    /** Frequency index of the left channel for two-level rumble: about 59 Hz, the strongest point on the V3 Pro. */
    public static final int HEAVY_FREQUENCY = 10;
    /** Frequency index of the right channel for two-level rumble: about 132 Hz, the second peak. */
    public static final int LIGHT_FREQUENCY = 35;
    /** Highest 7-bit frequency index of a band. */
    public static final int MAX_FREQUENCY_INDEX = 127;
    /** Keyframes (amplitude/frequency pairs) per channel and frame, played 7.5 ms apart. */
    public static final int PAIRS_PER_CHANNEL = 4;
    /** Hz of frequency index 0 and Hz per index step, fitted on 118 measurements of both channels of the XL (0.33 Hz rms). */
    public static final double FREQUENCY_BASE_HZ = 29.49;
    public static final double FREQUENCY_STEP_HZ = 2.912;
    /** Highest 6-bit amplitude of a band. */
    public static final int MAX_FRAME_AMPLITUDE = 63;
    /** The share of the level range that drives the useful amplitude codes 4...40. */
    static final double USEFUL_LEVEL = 0.85;
    /** Frames in a row without an echo after which the pad counts as not answering (300 ms of rumble); the frames go on. */
    public static final int SILENT_AFTER_UNANSWERED = 10;
    /** Frames in a row without an echo after which the user is told to replug the pad (10 s of rumble). */
    public static final int DEAD_AFTER_UNANSWERED = 10_000 / FRAME_MS;

    /** Whether [vendorId]:[productId] is a Kishi whose haptics DELOS drives. */
    public static boolean isKishi(int vendorId, int productId) {
        return vendorId == VENDOR_ID && (productId == PRODUCT_KISHI_V3_PRO || productId == PRODUCT_KISHI_V3_PRO_XL
                || productId == PRODUCT_KISHI_V3_PRO_XL_APPLE);
    }

    /**
     * Whether [productId] is a Kishi V3 Pro XL, whose Sensa HD actuators play DualSense haptics as their waveform
     * ({@link SensaAnalyser}). The V3 Pro keeps two-level rumble until its own actuators are measured.
     */
    public static boolean hasSensa(int vendorId, int productId) {
        return vendorId == VENDOR_ID && (productId == PRODUCT_KISHI_V3_PRO_XL || productId == PRODUCT_KISHI_V3_PRO_XL_APPLE);
    }

    /** The Hz a frequency index plays. */
    public static double hertz(int index) {
        return FREQUENCY_BASE_HZ + FREQUENCY_STEP_HZ * index;
    }

    /** The frequency index closest to [hertz], within 0...127 (about 29.5 to 399.3 Hz). */
    public static int frequencyIndex(double hertz) {
        return (int) Math.max(0, Math.min(MAX_FREQUENCY_INDEX, Math.round((hertz - FREQUENCY_BASE_HZ) / FREQUENCY_STEP_HZ)));
    }

    /**
     * The amplitude code for a level [level] in 0...1, after the pad's measured curve: codes below 4 do not move the
     * actuator and codes above about 40 add only 1-4 dB, so 0 < level ≤ 0.85 spreads over the useful 4...40 and the top 15 %
     * over the saturated 40...63. 0 (or less) is 0.
     */
    public static int amplitudeCode(double level) {
        if (!(level > 0)) return 0;
        level = Math.min(1, level);
        double code = level <= USEFUL_LEVEL ? 4 + 36 * level / USEFUL_LEVEL : 40 + 23 * (level - USEFUL_LEVEL) / (1 - USEFUL_LEVEL);
        return (int) Math.min(MAX_FRAME_AMPLITUDE, Math.round(code));
    }

    /** The interface number of the haptics on [productId], or -1 for a pad that is not a Kishi. */
    public static int hapticsInterface(int productId) {
        switch (productId) {
            case PRODUCT_KISHI_V3_PRO:
            case PRODUCT_KISHI_V3_PRO_XL:
                return 4;
            case PRODUCT_KISHI_V3_PRO_XL_APPLE:
                return 2;
            default:
                return -1;
        }
    }

    /** A motor strength the way DELOS's rumble carries it (unsigned 16-bit in a short) as 0-255. */
    public static int amplitude(short motor) {
        return (motor & 0xFFFF) / 257;
    }

    /** The 6-bit band amplitude a 0-255 [amplitude] becomes in a frame. */
    public static int frameAmplitude(int amplitude) {
        return Math.max(0, Math.min(255, amplitude)) * MAX_FRAME_AMPLITUDE / 255;
    }

    /** Whether a frame for [left] and [right] (0-255) makes the pad vibrate at all. */
    public static boolean audible(int left, int right) {
        return frameAmplitude(left) > 0 || frameAmplitude(right) > 0;
    }

    /**
     * The full 64-byte output report of one 30 ms frame: [left] on the left channel, [right] on the right channel, both
     * 0-255, each held over the four keyframes. When only one motor is set both channels play it (left at the heavy
     * frequency, right at the light one), so a game with one motor still shakes both hands (rumblebridge's rule).
     * [left] = [right] = 0 is the silent frame.
     */
    public static byte[] report(int left, int right) {
        int[] amplitudes = {left, right};
        int[] frequencies = {HEAVY_FREQUENCY, LIGHT_FREQUENCY};
        if (right == 0) {
            amplitudes[1] = left;
            frequencies[1] = HEAVY_FREQUENCY;
        }
        if (left == 0) {
            amplitudes[0] = right;
            frequencies[0] = LIGHT_FREQUENCY;
        }
        RazerPair first = new RazerPair(frameAmplitude(amplitudes[0]), frequencies[0]);
        RazerPair second = new RazerPair(frameAmplitude(amplitudes[1]), frequencies[1]);
        return report(new RazerPair[]{first, first, first, first}, new RazerPair[]{second, second, second, second});
    }

    /**
     * The full 64-byte output report of one 30 ms frame from four keyframes per channel (the first plays at 0 ms, the last
     * at 22.5 ms). Amplitudes are clamped to 0...63 and frequencies to 0...127; a missing keyframe is silent. One band per
     * channel, no transients.
     */
    public static byte[] report(RazerPair[] left, RazerPair[] right) {
        return report(new RazerPair[][]{left}, new RazerPair[][]{right});
    }

    /**
     * The full 64-byte output report of one 30 ms frame with one or more bands per channel, each four keyframes: a band is
     * followed by a 1 bit when another band of the channel follows, else a 0 bit, then the channel's 0 bit (no transients).
     * The length byte counts the frame's bytes.
     */
    public static byte[] report(RazerPair[][] leftBands, RazerPair[][] rightBands) {
        byte[] report = new byte[REPORT_SIZE];
        report[0] = OUTPUT_REPORT_ID;
        report[2] = 0x00;
        report[3] = 0x01;
        report[4] = COMMAND_FRAME;
        int bit = 5 * 8;
        bit = putBits(report, bit, FRAME_MS, 7);
        for (RazerPair[][] bands : new RazerPair[][][]{leftBands, rightBands}) {
            bit = putBits(report, bit, 1, 1);
            for (int index = 0; index < bands.length; index++) {
                RazerPair[] pairs = bands[index];
                for (int k = 0; k < PAIRS_PER_CHANNEL; k++) {
                    RazerPair pair = k < pairs.length ? pairs[k] : RazerPair.SILENT;
                    bit = putBits(report, bit, Math.max(0, Math.min(MAX_FRAME_AMPLITUDE, pair.amplitude)), 6);
                    bit = putBits(report, bit, Math.max(0, Math.min(MAX_FREQUENCY_INDEX, pair.frequency)), 7);
                }
                bit = putBits(report, bit, index < bands.length - 1 ? 1 : 0, 1);
            }
            bit = putBits(report, bit, 0, 1);
        }
        report[1] = (byte) (4 + (bit - 5 * 8 + 7) / 8);
        return report;
    }

    /** The silent frame: sent once when the rumble stops. */
    public static byte[] silentReport() {
        return report(0, 0);
    }

    /** Frequency index of an interface click: about 131 Hz, where both grips respond strongly (measured, DELOS-android#284). */
    public static final int CLICK_FREQUENCY = 35;
    /** Frequency index of a firm click's low body and of a soft click: about 59 Hz, the other strong point of both grips. */
    public static final int CLICK_BODY_FREQUENCY = 10;
    /** Amplitude code of a soft click: softer than a tick's full 63, still well inside the useful 4...40 and above. */
    public static final int SOFT_CLICK_AMPLITUDE = 44;
    /** A swipe's four keyframes: a gentle rise and fall of strength while the pitch rises from about 88 to 219 Hz. */
    public static final RazerPair[] SWIPE_KEYFRAMES = {new RazerPair(28, 20), new RazerPair(40, 35), new RazerPair(40, 50), new RazerPair(28, 65)};

    /**
     * One interface click of [kind] as a 30 ms frame, the same on both grips (owner, 2026-12-13: the cues felt like coarse
     * rumble on the Kishi, a click was wanted; a first click of one 7.5 ms keyframe was much too weak). On a Kishi V3 Pro XL
     * ([sensa]): a tick is the first two keyframes at full strength at {@link #CLICK_FREQUENCY} (a burst of about 15 ms, as
     * strong as half a frame of rumble); a firm click adds a fading third keyframe and a low body of two keyframes at
     * {@link #CLICK_BODY_FREQUENCY} (a second band); a soft click is three fading keyframes at {@link #CLICK_BODY_FREQUENCY}
     * and {@link #SOFT_CLICK_AMPLITUDE}; a swipe sweeps its pitch up through the four keyframes ({@link #SWIPE_KEYFRAMES}).
     * The V3 Pro's actuators are not measured: it gets one frame of rumble at the heavy frequency on both grips, softer for a
     * soft click and a swipe. The stream sends the silent frame after it ({@link RazerHapticsStream#playOnce}).
     */
    public static byte[] clickReport(RazerClickKind kind, boolean sensa) {
        if (!sensa) {
            int level;
            switch (kind) {
                case SOFT: level = 176; break;
                case SWIPE: level = 128; break;
                default: level = 255; break;
            }
            return report(level, 0);
        }
        RazerPair full = new RazerPair(MAX_FRAME_AMPLITUDE, CLICK_FREQUENCY);
        switch (kind) {
            case TICK:
                return report(new RazerPair[]{full, full}, new RazerPair[]{full, full});
            case FIRM: {
                RazerPair fade = new RazerPair(MAX_FRAME_AMPLITUDE / 2, CLICK_FREQUENCY);
                RazerPair body = new RazerPair(MAX_FRAME_AMPLITUDE, CLICK_BODY_FREQUENCY);
                RazerPair[][] bands = {{full, full, fade}, {body, body}};
                return report(bands, bands);
            }
            case SOFT: {
                RazerPair soft = new RazerPair(SOFT_CLICK_AMPLITUDE, CLICK_BODY_FREQUENCY);
                RazerPair fade = new RazerPair(SOFT_CLICK_AMPLITUDE / 2, CLICK_BODY_FREQUENCY);
                return report(new RazerPair[]{soft, soft, fade}, new RazerPair[]{soft, soft, fade});
            }
            default:
                return report(SWIPE_KEYFRAMES, SWIPE_KEYFRAMES);
        }
    }

    /** Whether [length] bytes read from the interface are the pad's answer to a frame (input report 1, command 0x0E). */
    public static boolean isEcho(byte[] report, int length) {
        return length >= 5 && report[0] == ECHO_REPORT_ID && report[4] == COMMAND_FRAME;
    }

    // MSB-first bit packer (rumblebridged.c put_bits); returns the next bit position.
    private static int putBits(byte[] out, int bit, int value, int count) {
        for (int i = count - 1; i >= 0; i--) {
            if (((value >> i) & 1) == 1) {
                out[bit / 8] |= (byte) (1 << (7 - bit % 8));
            }
            bit++;
        }
        return bit;
    }
}

package com.limelight.binding.input.razer;

/**
 * The haptics of the Razer Kishi V3 Pro and V3 Pro XL (docs/RUMBLE.md, "Razer Kishi haptics"). The motors are not driven
 * by the gamepad interface: they sit on a separate USB HID interface, "Razer HD Haptics Specifications" (usage page 0x0E),
 * that takes Razer's own frames. Protocol from github.com/Mokomis/rumblebridge (MIT), {@code rumblebridged.c send_frame}
 * and {@code frames.py}, checked on the XL (Android and macOS).
 *
 * <p>Every write is the 64-byte output report 2: {@code 02 | 13 | 00 | 01 | 0E | 15-byte frame | 44 x 00} (report id,
 * length of what follows the length byte, a zero, fragment 1, command 0x0E = stream frame). The frame is bit-packed, most
 * significant bit first: 7 bits duration in ms, then for each of the two channels (left = heavy motor, right = light
 * motor) a 1 bit (a band follows), four times a 6-bit amplitude and a 7-bit frequency index, a 0 bit (no more bands) and a
 * 0 bit (no transients). The pad answers every frame with input report 1 echoing it.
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
    /** Frequency index of the left (heavy) channel: about 59 Hz, the strongest point on the V3 Pro. */
    public static final int HEAVY_FREQUENCY = 10;
    /** Frequency index of the right (light) channel: about 132 Hz, the second peak. */
    public static final int LIGHT_FREQUENCY = 35;
    /** Highest 6-bit amplitude of a band. */
    public static final int MAX_FRAME_AMPLITUDE = 63;
    /** Frames in a row without an echo after which the pad counts as not answering (300 ms of rumble); the frames go on. */
    public static final int SILENT_AFTER_UNANSWERED = 10;
    /** Frames in a row without an echo after which the user is told to replug the pad (10 s of rumble). */
    public static final int DEAD_AFTER_UNANSWERED = 10_000 / FRAME_MS;

    /** Whether [vendorId]:[productId] is a Kishi whose haptics DELOS drives. */
    public static boolean isKishi(int vendorId, int productId) {
        return vendorId == VENDOR_ID && (productId == PRODUCT_KISHI_V3_PRO || productId == PRODUCT_KISHI_V3_PRO_XL
                || productId == PRODUCT_KISHI_V3_PRO_XL_APPLE);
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
     * The full 64-byte output report of one 30 ms frame: [left] on the heavy channel, [right] on the light channel, both
     * 0-255. When only one motor is set both channels play it (left at the heavy frequency, right at the light one), so a
     * game with one motor still shakes both hands (rumblebridge's rule). [left] = [right] = 0 is the silent frame.
     */
    public static byte[] report(int left, int right) {
        byte[] report = new byte[REPORT_SIZE];
        report[0] = OUTPUT_REPORT_ID;
        report[1] = 4 + FRAME_BYTES;
        report[2] = 0x00;
        report[3] = 0x01;
        report[4] = COMMAND_FRAME;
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
        int bit = 5 * 8;
        bit = putBits(report, bit, FRAME_MS, 7);
        for (int channel = 0; channel < 2; channel++) {
            bit = putBits(report, bit, 1, 1);
            for (int band = 0; band < 4; band++) {
                bit = putBits(report, bit, frameAmplitude(amplitudes[channel]), 6);
                bit = putBits(report, bit, frequencies[channel], 7);
            }
            bit = putBits(report, bit, 0, 1);
            bit = putBits(report, bit, 0, 1);
        }
        return report;
    }

    /** The silent frame: sent once when the rumble stops. */
    public static byte[] silentReport() {
        return report(0, 0);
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

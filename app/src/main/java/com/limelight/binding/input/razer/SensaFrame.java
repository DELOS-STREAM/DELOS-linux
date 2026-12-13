package com.limelight.binding.input.razer;

import java.util.Arrays;

/**
 * One frame's keyframes per channel ({@link SensaAnalyser}): four (amplitude, frequency index) pairs of detail and four of
 * the deep body under it. Ported 1:1 from DELOS for Apple's {@code SensaFrame}; pure Java, shared with DELOS for Linux.
 */
public final class SensaFrame {
    public final RazerPair[] left;
    public final RazerPair[] right;
    public final RazerPair[] leftBody;
    public final RazerPair[] rightBody;

    public SensaFrame(RazerPair[] left, RazerPair[] right, RazerPair[] leftBody, RazerPair[] rightBody) {
        this.left = left;
        this.right = right;
        this.leftBody = leftBody;
        this.rightBody = rightBody;
    }

    /** Whether any keyframe vibrates. */
    public boolean audible() {
        for (RazerPair[] pairs : new RazerPair[][]{left, right, leftBody, rightBody}) {
            for (RazerPair pair : pairs) {
                if (pair.amplitude > 0) return true;
            }
        }
        return false;
    }

    /** The frame as two bands per channel: the detail and the deep body play together. */
    public byte[] twoBandReport() {
        return RazerHaptics.report(new RazerPair[][]{left, leftBody}, new RazerPair[][]{right, rightBody});
    }

    /** The frame as one band per channel: each keyframe plays the detail, or the deep body where that is stronger. */
    public byte[] mergedReport() {
        return RazerHaptics.report(merge(left, leftBody), merge(right, rightBody));
    }

    private static RazerPair[] merge(RazerPair[] detail, RazerPair[] body) {
        RazerPair[] merged = new RazerPair[detail.length];
        for (int i = 0; i < detail.length; i++) {
            merged[i] = i < body.length && body[i].amplitude > detail[i].amplitude ? body[i] : detail[i];
        }
        return merged;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof SensaFrame)) return false;
        SensaFrame frame = (SensaFrame) other;
        return Arrays.equals(left, frame.left) && Arrays.equals(right, frame.right)
                && Arrays.equals(leftBody, frame.leftBody) && Arrays.equals(rightBody, frame.rightBody);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(new Object[]{Arrays.hashCode(left), Arrays.hashCode(right), Arrays.hashCode(leftBody), Arrays.hashCode(rightBody)});
    }
}

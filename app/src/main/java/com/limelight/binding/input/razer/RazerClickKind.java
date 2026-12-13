package com.limelight.binding.input.razer;

/**
 * The interface clicks a Kishi plays ({@link RazerHaptics#clickReport}), one per feel of the interface haptics. Pure Java,
 * shared with DELOS for Linux; DELOS for Apple has the same {@code RazerClickKind}.
 */
public enum RazerClickKind {
    TICK, FIRM, SOFT, SWIPE
}

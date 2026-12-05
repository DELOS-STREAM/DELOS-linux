package com.limelight.binding.input

import com.limelight.nvstream.jni.MoonBridge

/**
 * What a pad's arrival tells the PC (InputDeviceContext.sendControllerArrival), one rule for every platform. The PC builds its
 * virtual pad from it: with Sunshine's automatic gamepad type a PlayStation type, or any other pad that announces motion sensors or
 * a touchpad, becomes a DualShock 4 or DualSense; everything else an Xbox 360 pad. Vibepollo's DualSense is a USB pad with its own
 * audio device, which can take the game's sound and turn its rumble into DualSense haptics, so a pad that is not a PlayStation pad
 * announces motion only when the player asks for it ([ownMotion]).
 */
object PadArrival {
    /**
     * The pad's type: by vendor, a PlayStation name under another vendor id (a firmware that re-creates a DualSense under its own
     * id keeps only its name), else SDL's controller list ([guess]: MoonBridge.guessControllerType; the Steam Deck is LI_CTYPE_STEAM).
     */
    @JvmStatic fun type(vendorId: Int, name: String?, guess: () -> Byte): Byte = when (vendorId) {
        0x045e -> MoonBridge.LI_CTYPE_XBOX // Microsoft
        0x054c -> MoonBridge.LI_CTYPE_PS // Sony
        0x057e -> MoonBridge.LI_CTYPE_NINTENDO // Nintendo
        else -> if (name != null && (name.contains("DualSense") || name.contains("DualShock") || name.contains("DUALSHOCK"))) {
            MoonBridge.LI_CTYPE_PS
        } else guess()
    }

    /**
     * Whether a pad of [type] uses and announces its own gyroscope and accelerometer: "External gamepad gyroscope" ([motionSensors])
     * on, and the pad a PlayStation pad or "Gyroscope on other gamepads" ([otherPads], off by default) on, as the PC then shows that
     * pad as a PlayStation pad.
     */
    @JvmStatic fun ownMotion(type: Byte, motionSensors: Boolean, otherPads: Boolean): Boolean =
        motionSensors && (type == MoonBridge.LI_CTYPE_PS || otherPads)

    /** The type the PC is told: a pad that is not a PlayStation pad but has motion is LI_CTYPE_UNKNOWN, so the PC emulates one that has. */
    @JvmStatic fun reportedType(type: Byte, motion: Boolean): Byte =
        if (type != MoonBridge.LI_CTYPE_PS && motion) MoonBridge.LI_CTYPE_UNKNOWN else type
}

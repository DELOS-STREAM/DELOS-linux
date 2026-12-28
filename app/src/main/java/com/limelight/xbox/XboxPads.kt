package com.limelight.xbox

import com.limelight.nvstream.input.ControllerPacket

/** The app's controller state (Moonlight's flags, 8-bit triggers, sticks with up positive) as an XBOX takes it. */
internal object XboxPads {
    private val BUTTONS = intArrayOf(
        ControllerPacket.A_FLAG, XboxButton.A, ControllerPacket.B_FLAG, XboxButton.B, ControllerPacket.X_FLAG, XboxButton.X, ControllerPacket.Y_FLAG, XboxButton.Y,
        ControllerPacket.UP_FLAG, XboxButton.UP, ControllerPacket.DOWN_FLAG, XboxButton.DOWN, ControllerPacket.LEFT_FLAG, XboxButton.LEFT,
        ControllerPacket.RIGHT_FLAG, XboxButton.RIGHT, ControllerPacket.LB_FLAG, XboxButton.LB, ControllerPacket.RB_FLAG, XboxButton.RB,
        ControllerPacket.LS_CLK_FLAG, XboxButton.LS, ControllerPacket.RS_CLK_FLAG, XboxButton.RS, ControllerPacket.PLAY_FLAG, XboxButton.MENU,
        ControllerPacket.BACK_FLAG, XboxButton.VIEW, ControllerPacket.SPECIAL_BUTTON_FLAG, XboxButton.XBOX,
    )

    fun of(flags: Int, leftTrigger: Byte, rightTrigger: Byte, leftX: Short, leftY: Short, rightX: Short, rightY: Short): XboxPad {
        var buttons = 0
        for (i in BUTTONS.indices step 2) if (flags and BUTTONS[i] != 0) buttons = buttons or BUTTONS[i + 1]
        return XboxPad(buttons, trigger(leftTrigger), trigger(rightTrigger), stick(leftX), stick(leftY), stick(rightX), stick(rightY))
    }

    /** 0..255 to 0..65535, the ends on the ends. */
    private fun trigger(value: Byte) = (value.toInt() and 0xFF) * 257

    fun stick(value: Short) = value.toInt().coerceAtLeast(-32767)
}

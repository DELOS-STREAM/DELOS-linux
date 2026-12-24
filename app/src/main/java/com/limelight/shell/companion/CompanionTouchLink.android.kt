package com.limelight.shell.companion

import com.limelight.binding.input.ControllerHandler
import com.limelight.nvstream.StreamConnection
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.ps.PsButton
import com.limelight.ps.PsConnection

/** The companion's touchpad on the running stream; [pads] knows whether a game's rumble has the device's motor. */
internal fun streamTouch(conn: StreamConnection, pads: ControllerHandler): StreamTouch = if (conn is PsConnection) ConsoleLink(conn, pads) else MouseLink(conn, pads)

private class MouseLink(private val conn: StreamConnection, private val pads: ControllerHandler) : StreamTouch {
    override fun moveMouse(dx: Int, dy: Int) = conn.sendMouseMove(dx.short(), dy.short())
    override fun scroll(amount: Int) = conn.sendMouseHighResScroll(amount.short())
    override fun mouseButton(right: Boolean, down: Boolean) {
        val button = if (right) MouseButtonPacket.BUTTON_RIGHT else MouseButtonPacket.BUTTON_LEFT
        if (down) conn.sendMouseButtonDown(button) else conn.sendMouseButtonUp(button)
    }
    override val motorBusy get() = pads.isGameRumbling

    private fun Int.short() = coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
}

private class ConsoleLink(private val conn: PsConnection, private val pads: ControllerHandler) : StreamTouch {
    override fun contact(phase: ContactPhase, finger: Int, x: Float, y: Float) {
        val event = when (phase) {
            ContactPhase.DOWN -> MoonBridge.LI_TOUCH_EVENT_DOWN
            ContactPhase.MOVE -> MoonBridge.LI_TOUCH_EVENT_MOVE
            ContactPhase.UP -> MoonBridge.LI_TOUCH_EVENT_UP
        }
        conn.touchpadContact(event, FIRST_ID + finger, x, y)
    }

    override fun consoleButton(button: ConsoleButton, down: Boolean) = conn.holdButton(
        when (button) {
            ConsoleButton.CREATE -> PsButton.SHARE
            ConsoleButton.PS -> PsButton.PS
            ConsoleButton.OPTIONS -> PsButton.OPTIONS
            ConsoleButton.TOUCHPAD -> PsButton.TOUCHPAD
        },
        down,
    )

    override val motorBusy get() = pads.isGameRumbling

    private companion object {
        /** Away from the ids of a pad's own touchpad and of the fingers on the stream, which count from 0. */
        const val FIRST_ID = 0x70
    }
}

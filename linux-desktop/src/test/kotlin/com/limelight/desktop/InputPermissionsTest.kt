// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.nvstream.InputPermissions
import com.limelight.nvstream.input.HostInput
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals

/** The player reads once for each kind of input that the PC does not allow it, when he uses it. */
class InputPermissionsTest {
    private val denied = ArrayList<HostInput>()
    private val permissions = InputPermissions { denied += it }

    @Test fun eachWithheldInputIsSaidOnceAndOnlyWhileTheStreamRuns() {
        permissions.used(HostInput.MOUSE)
        permissions.streamStarted(HostInput.CONTROLLER.permission or HostInput.TOUCH.permission)
        repeat(3) { HostInput.values().forEach(permissions::used) }
        assertEquals(listOf(HostInput.PEN, HostInput.MOUSE, HostInput.KEYBOARD), denied)
    }

    @Test fun aHostWithoutPermissionsIsNeverBlamed() {
        permissions.streamStarted(-1)
        HostInput.values().forEach(permissions::used)
        assertEquals(emptyList<HostInput>(), denied)
    }

    /** What the connection counts as use: a press and a movement, not a key that is let go. */
    @Test fun theConnectionTellsOfPressesAndMovements() {
        assumeTrue(System.getProperty("os.name") == "Linux" && NativeMoonlightCore.load())
        val connection = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
            .let { (it as sun.misc.Unsafe).allocateInstance(NativeMoonlightConnection::class.java) } as NativeMoonlightConnection
        val used = ArrayList<HostInput>()
        connection.inputUsed = { used += it }
        connection.sendKey(0x41, false, 0)
        connection.sendMouseButton(1, false)
        connection.sendMouseScroll(0)
        assertEquals(emptyList<HostInput>(), used)
        connection.sendKey(0x41, true, 0)
        connection.sendUtf8Text("a")
        connection.sendMouseMove(1, 0)
        connection.sendMouseMoveAsMousePosition(1, 0, 1280, 720)
        connection.sendMouseButton(1, true)
        connection.sendMouseScroll(120)
        connection.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_DOWN, 1, .5f, .5f, 1f)
        connection.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_UP, 1, .5f, .5f, 0f)
        assertEquals(List(2) { HostInput.KEYBOARD } + List(4) { HostInput.MOUSE } + HostInput.TOUCH, used)
    }
}

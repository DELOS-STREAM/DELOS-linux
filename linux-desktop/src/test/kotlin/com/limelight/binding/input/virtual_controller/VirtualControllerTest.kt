// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import com.limelight.nvstream.input.ControllerPacket
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * DELOS for Linux's on-screen controls as Android's behave: the default layout's slots, what a finger on a button, the D-pad and a
 * stick sends as player 1, and a layout the editor changed coming back on another screen size.
 */
class VirtualControllerTest {
    private val directory: File = Files.createTempDirectory("delos-osc").toFile()
    private val context = Context(directory, directory, ShellText("en"))

    /** The last state sent: buttons, left x, left y, right x, right y, left trigger, right trigger. */
    private var sent = IntArray(7)

    private val sink = object : VirtualController.Sink {
        override fun reportOscState(buttonFlags: Int, leftStickX: Int, leftStickY: Int, rightStickX: Int, rightStickY: Int,
                                    leftTrigger: Int, rightTrigger: Int) {
            sent = intArrayOf(buttonFlags, leftStickX, leftStickY, rightStickX, rightStickY, leftTrigger, rightTrigger)
        }

        override fun reportOscTouch(eventType: Int, pointerId: Int, x: Float, y: Float) = Unit
    }

    private val config = PreferenceConfiguration().apply { oscOpacity = 90 }

    private fun controller(width: Int = 1280, height: Int = 800) =
        VirtualController(sink, context, config = { config }).apply {
            show()
            layOut(width, height)
        }

    private fun VirtualController.element(id: Int) = getElements().single { it.elementId == id }

    private fun VirtualControllerElement.touch(action: Int, x: Float = width / 2f, y: Float = height / 2f, time: Long = 1_000) =
        onTouchEvent(OscTouch(action, x, y, 0, time))

    @AfterTest fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test fun theDefaultLayoutIsAndroids() {
        val controller = controller()
        val slots = OscDefaultLayout.compute(OscGeometry.Panel(1280, 800), false, false)
        assertEquals(slots.keys.toList(), controller.getElements().map { it.elementId })
        for (element in controller.getElements()) {
            val slot = slots.getValue(element.elementId)
            assertEquals(listOf(slot.left, slot.top, slot.width, slot.height), element.rect().toList(), "element ${element.elementId}")
        }
    }

    @Test fun aButtonHoldsItsFlagWhilePressed() {
        val controller = controller()
        val a = controller.element(VirtualControllerElement.EID_A)
        a.touch(OscTouch.ACTION_DOWN)
        assertEquals(ControllerPacket.A_FLAG, sent[0])
        a.touch(OscTouch.ACTION_UP)
        assertEquals(0, sent[0])
        // The left trigger is all the way down while held
        val lt = controller.element(VirtualControllerElement.EID_LT)
        lt.touch(OscTouch.ACTION_DOWN)
        assertEquals(0xFF, sent[5])
        lt.touch(OscTouch.ACTION_UP)
        assertEquals(0, sent[5])
    }

    @Test fun aFingerSlidingOntoAnotherButtonPressesItToo() {
        val controller = controller()
        val a = controller.element(VirtualControllerElement.EID_A)
        val b = controller.element(VirtualControllerElement.EID_B)
        a.touch(OscTouch.ACTION_DOWN)
        // Over B's middle, in A's own pixels: B joins A (Android's DigitalButton.checkMovement), and both go with the finger
        val overB = b.left + b.width / 2f - a.left to b.top + b.height / 2f - a.top
        a.touch(OscTouch.ACTION_MOVE, overB.first, overB.second)
        assertEquals(ControllerPacket.A_FLAG or ControllerPacket.B_FLAG, sent[0])
        a.touch(OscTouch.ACTION_UP, overB.first, overB.second)
        assertEquals(0, sent[0])
    }

    @Test fun theDpadsOuterThirdsAreItsDirections() {
        val pad = controller().element(VirtualControllerElement.EID_DPAD)
        pad.touch(OscTouch.ACTION_DOWN, x = pad.width * .1f, y = pad.height * .1f)
        assertEquals(ControllerPacket.LEFT_FLAG or ControllerPacket.UP_FLAG, sent[0])
        pad.touch(OscTouch.ACTION_UP)
        assertEquals(0, sent[0])
    }

    @Test fun aStickSendsItsWayFromTheCentre() {
        val stick = controller().element(VirtualControllerElement.EID_LS)
        stick.touch(OscTouch.ACTION_DOWN, time = 1_000)
        // Held past the dead zone's time, pushed to the right edge: full right; up is positive as on Android
        stick.touch(OscTouch.ACTION_MOVE, x = stick.width.toFloat(), y = stick.height / 2f, time = 1_500)
        assertEquals(0x7FFE, sent[1])
        assertEquals(0, sent[2])
        // A hair beside the vertical: Android's AnalogStick.getAngle takes a way straight up (x exactly 0) as straight down
        stick.touch(OscTouch.ACTION_MOVE, x = stick.width / 2f + 1f, y = 0f, time = 1_600)
        assertTrue(sent[2] > 0x7000, "up: ${sent[2]}")
        stick.touch(OscTouch.ACTION_UP, time = 1_700)
        assertEquals(0 to 0, sent[1] to sent[2])
    }

    @Test fun aMovedControlComesBackOnAnotherScreen() {
        val first = controller(1280, 800)
        // The layout editor: on, off (turn buttons on or off), move, then resize, then leaving it saves the layout
        repeat(2) { first.configureButton.onClick() }
        val y = first.element(VirtualControllerElement.EID_Y)
        val before = y.rect()
        y.touch(OscTouch.ACTION_DOWN, x = 10f, y = 10f)
        y.touch(OscTouch.ACTION_MOVE, x = 10f - 100f, y = 10f + 40f)
        y.touch(OscTouch.ACTION_UP, x = 10f - 100f, y = 10f + 40f)
        assertEquals(listOf(before[0] - 100, before[1] + 40), y.rect().take(2))
        repeat(2) { first.configureButton.onClick() }
        assertEquals(VirtualController.ControllerMode.Active, first.getControllerMode())

        // The same screen lays it out where it was left; a wider one keeps it as far from the right edge (its anchor)
        assertEquals(y.rect().toList(), controller(1280, 800).element(VirtualControllerElement.EID_Y).rect().toList())
        val wide = controller(1920, 800).element(VirtualControllerElement.EID_Y)
        assertEquals(1280 - (y.left + y.width), 1920 - (wide.left + wide.width))
        // An untouched control is not stored: it follows the default layout
        val placements = OscLayoutStore.read(com.limelight.shell.settings.ProfileLayouts.preferences(context, "OSC"), OscLayoutStore.GLOBAL)
        assertEquals(setOf(VirtualControllerElement.EID_Y), placements.keys)
    }
}

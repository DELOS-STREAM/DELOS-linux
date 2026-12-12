// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.touch.TouchTimer
import com.limelight.desktop.streaming.StreamTouch.Action
import com.limelight.desktop.streaming.StreamTouch.Contact
import com.limelight.desktop.streaming.StreamTouch.Finger
import com.limelight.nvstream.input.MouseInput
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.ShellText
import java.nio.file.Files
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The touch screen over a stream in each touchscreen mode, as Android's StreamPointerHandler takes it. */
class StreamTouchTest {
    private val prefs = PreferenceConfiguration().apply {
        enableMultiTouchGestures = true
        touchPadSensitivity = 100
        touchPadYSensitity = 100
    }
    private val sent = mutableListOf<String>()
    private var hostTakesTouch = true
    private val timer = ManualTimer()
    private val opened = mutableListOf<String>()
    private val mouse = object : MouseInput {
        override fun sendMouseMove(deltaX: Short, deltaY: Short) { sent += "move $deltaX,$deltaY" }
        override fun sendMousePosition(x: Short, y: Short, referenceWidth: Short, referenceHeight: Short) {
            sent += "position $x,$y of ${referenceWidth}x$referenceHeight"
        }
        override fun sendMouseMoveAsMousePosition(deltaX: Short, deltaY: Short, referenceWidth: Short, referenceHeight: Short) = Unit
        override fun sendMouseButtonDown(mouseButton: Byte) { sent += "down $mouseButton" }
        override fun sendMouseButtonUp(mouseButton: Byte) { sent += "up $mouseButton" }
        override fun sendMouseHighResScroll(scrollAmount: Short) { sent += "scroll $scrollAmount" }
        override fun sendMouseHighResHScroll(scrollAmount: Short) { sent += "hscroll $scrollAmount" }
    }
    private val touch = StreamTouch(prefs, mouse,
        sendTouch = { type, id, x, y, _ ->
            if (!hostTakesTouch) MoonBridge.LI_ERR_UNSUPPORTED
            else {
                sent += "touch $type #$id ${"%.2f".format(Locale.ROOT, x)},${"%.2f".format(Locale.ROOT, y)}"
                0
            }
        },
        newTimer = { timer },
        gestures = object : StreamTouch.Gestures {
            override fun toggleKeyboard() { opened += "keyboard" }
            override fun toggleFullKeyboard() { opened += "full keyboard" }
            override fun showGameMenu() { opened += "menu" }
        },
    ).apply {
        area.widthPx = 1000
        area.heightPx = 500
    }

    @Test
    fun liftingTheSecondFingerIsThatFingersReleaseNotTheFirsts() {
        val event = StreamTouch.event(listOf(
            Contact(1, 100f, 100f, pressed = true, wasPressed = true),
            Contact(2, 300f, 100f, pressed = false, wasPressed = true),
        ), 0f, 0f)!!

        assertEquals(Action.POINTER_UP, event.action)
        assertEquals(1, event.index)
        assertEquals(listOf(1, 2), event.fingers.map { it.id })
    }

    @Test
    fun positionsAreRelativeToThePicture() {
        val event = StreamTouch.event(listOf(Contact(1, 150f, 80f, pressed = true, wasPressed = false)), 100f, 30f)!!

        assertEquals(Action.DOWN, event.action)
        assertEquals(50f, event.fingers[0].x)
        assertEquals(50f, event.fingers[0].y)
        assertNull(StreamTouch.event(listOf(Contact(1, 0f, 0f, pressed = false, wasPressed = false)), 0f, 0f))
    }

    @Test
    fun multiTouchSendsTheFingersToThePcAsTouches() {
        touch.applyMouseMode(0)
        touch.onTouch(Action.DOWN, listOf(Finger(7, 250f, 125f)), 0, 0)
        touch.onTouch(Action.POINTER_DOWN, listOf(Finger(7, 250f, 125f), Finger(8, 1500f, 500f)), 1, 10)
        touch.onTouch(Action.MOVE, listOf(Finger(7, 500f, 250f), Finger(8, 1000f, 500f)), 0, 20)

        assertEquals(listOf(
            "touch ${MoonBridge.LI_TOUCH_EVENT_DOWN} #7 0.25,0.25",
            "touch ${MoonBridge.LI_TOUCH_EVENT_DOWN} #8 1.00,1.00",
            "touch ${MoonBridge.LI_TOUCH_EVENT_MOVE} #7 0.50,0.50",
            "touch ${MoonBridge.LI_TOUCH_EVENT_MOVE} #8 1.00,1.00",
        ), sent)
    }

    @Test
    fun aPcWithoutTouchGetsTheMouseInstead() {
        hostTakesTouch = false
        touch.applyMouseMode(0)
        touch.onTouch(Action.DOWN, listOf(Finger(1, 200f, 100f)), 0, 0)
        touch.onTouch(Action.UP, listOf(Finger(1, 200f, 100f)), 0, 50)

        assertEquals(listOf("position 200,100 of 1000x500", "down 1"), sent)
    }

    @Test
    fun inMouseModeALongPressIsARightClick() {
        touch.applyMouseMode(1)
        touch.onTouch(Action.DOWN, listOf(Finger(1, 200f, 100f)), 0, 0)
        timer.advance(700)
        touch.onTouch(Action.UP, listOf(Finger(1, 200f, 100f)), 0, 700)

        assertEquals(listOf("position 200,100 of 1000x500", "down 1", "up 1", "down 3", "up 3"), sent)
    }

    @Test
    fun inMouseModeTwoFingersScroll() {
        touch.applyMouseMode(1)
        touch.onTouch(Action.DOWN, listOf(Finger(1, 200f, 100f)), 0, 0)
        touch.onTouch(Action.POINTER_DOWN, listOf(Finger(1, 200f, 100f), Finger(2, 400f, 100f)), 1, 10)
        touch.onTouch(Action.MOVE, listOf(Finger(1, 200f, 140f), Finger(2, 400f, 140f)), 0, 20)

        assertEquals(listOf("scroll 120"), sent)
    }

    @Test
    fun theGamingTrackpadMovesTheMouseByTheFingersMotion() {
        touch.applyMouseMode(3)
        touch.onTouch(Action.DOWN, listOf(Finger(1, 100f, 100f)), 0, 0)
        touch.onTouch(Action.MOVE, listOf(Finger(1, 150f, 80f)), 0, 30)

        // 1280 reference pixels over a 1000 pixel wide picture
        assertEquals(listOf("move 64,-29"), sent)
    }

    @Test
    fun fingersTappedTogetherOpenTheKeyboardsAndTheMenu() {
        touch.applyMouseMode(0)
        for ((count, what) in listOf(3 to "keyboard", 4 to "full keyboard", 5 to "menu")) {
            val fingers = (1..count).map { Finger(it, it * 100f, 100f) }
            touch.onTouch(Action.DOWN, fingers.take(1), 0, 1_000L * count)
            for (n in 2..count) touch.onTouch(Action.POINTER_DOWN, fingers.take(n), n - 1, 1_000L * count + n)
            touch.onTouch(Action.POINTER_UP, fingers, count - 1, 1_000L * count + 100)
            assertEquals(what, opened.last())
        }
        assertEquals(3, opened.size)
        // What the PC got of the fingers is cancelled once a tap is recognised
        assertTrue("touch ${MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL} #0 0.00,0.00" in sent)
    }

    @Test
    fun touchDisabledSendsNothing() {
        touch.applyMouseMode(4)
        touch.onTouch(Action.DOWN, listOf(Finger(1, 200f, 100f)), 0, 0)
        touch.onTouch(Action.UP, listOf(Finger(1, 200f, 100f)), 0, 50)
        timer.advance(1_000)

        assertEquals(emptyList(), sent)
    }

    @Test
    fun aSavedModeThatIsNoModeIsMultiTouch() {
        assertEquals(3, StreamTouch.savedMouseMode("3"))
        assertEquals(0, StreamTouch.savedMouseMode("9"))
        assertEquals(0, StreamTouch.savedMouseMode("trackpad"))
        assertEquals(0, StreamTouch.savedMouseMode(null))
    }

    @Test
    fun settingsAndInputFindTheSameTouchScreen() {
        val dir = Files.createTempDirectory("delos-touch").toFile()
        val context = Context(dir, dir, ShellText("en"))
        try {
            InputDevice.add(InputDevice(TEST_TOUCH_ID, "FTS3528", InputDevice.SOURCE_TOUCHSCREEN, isExternal = false))
            assertTrue(com.limelight.shell.screens.hasTouchscreen(context))
            assertTrue(com.limelight.shell.ui.hasTouchscreen(context))
        } finally {
            InputDevice.remove(TEST_TOUCH_ID)
            dir.deleteRecursively()
        }
    }

    /** One timer for every context, whose time moves only when the test says so. */
    private class ManualTimer : TouchTimer {
        private class Pending(val action: Runnable, val at: Long)

        private var now = 0L
        private val pending = mutableListOf<Pending>()

        override fun post(action: Runnable) = postDelayed(action, 0)
        override fun postDelayed(action: Runnable, delayMs: Long) { pending += Pending(action, now + delayMs) }
        override fun removeCallbacks(action: Runnable) { pending.removeAll { it.action === action } }
        override fun removeAll() = pending.clear()

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val next = pending.filter { it.at <= end }.minByOrNull { it.at } ?: break
                pending.remove(next)
                now = next.at
                next.action.run()
            }
            now = end
        }
    }

    @Test
    fun touchSensitivityScalesAFingersMotionOnTheRightHalfOnly() {
        prefs.enableTouchSensitivity = true
        prefs.touchSensitivityX = 200
        prefs.touchSensitivityY = 50
        prefs.touchSensitivityRotationAuto = false
        touch.applyMouseMode(0)
        // Right half: the first move is sent as it is, the next one twice as far across and half as far down
        touch.onTouch(Action.DOWN, listOf(Finger(1, 600f, 100f)), 0, 0)
        touch.onTouch(Action.MOVE, listOf(Finger(1, 600f, 100f)), 0, 10)
        touch.onTouch(Action.MOVE, listOf(Finger(1, 700f, 300f)), 0, 20)
        touch.onTouch(Action.UP, listOf(Finger(1, 700f, 300f)), 0, 30)
        // Left half: unchanged
        touch.onTouch(Action.DOWN, listOf(Finger(2, 100f, 100f)), 0, 40)
        touch.onTouch(Action.MOVE, listOf(Finger(2, 100f, 100f)), 0, 50)
        touch.onTouch(Action.MOVE, listOf(Finger(2, 200f, 300f)), 0, 60)

        assertEquals(listOf(
            "touch ${MoonBridge.LI_TOUCH_EVENT_DOWN} #1 0.60,0.20", "touch ${MoonBridge.LI_TOUCH_EVENT_MOVE} #1 0.60,0.20",
            "touch ${MoonBridge.LI_TOUCH_EVENT_MOVE} #1 0.80,0.40", "touch ${MoonBridge.LI_TOUCH_EVENT_UP} #1 0.70,0.60",
            "touch ${MoonBridge.LI_TOUCH_EVENT_DOWN} #2 0.10,0.20", "touch ${MoonBridge.LI_TOUCH_EVENT_MOVE} #2 0.10,0.20",
            "touch ${MoonBridge.LI_TOUCH_EVENT_MOVE} #2 0.20,0.60",
        ), sent)
    }

    private companion object {
        const val TEST_TOUCH_ID = 0x7_7001
    }
}

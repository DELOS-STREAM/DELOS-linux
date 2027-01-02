// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import com.limelight.binding.input.geranos.GeranosCamera
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosFinger
import com.limelight.binding.input.geranos.GeranosKind
import com.limelight.binding.input.geranos.GeranosPin
import com.limelight.binding.input.geranos.GeranosSettings
import com.limelight.binding.input.geranos.GeranosTouchpad
import com.limelight.binding.input.geranos.fingers
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.StatsPosition
import com.limelight.shell.StreamStats
import com.limelight.shell.StreamStatsPanel
import com.limelight.shell.side.PlatformSide
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** DELOS Geranos as a layer of the desktop's stream: what a finger sends, that the mouse goes past, and the room for the statistics. */
class GeranosLayerTest : ShellSceneTest() {
    /** Every state sent: buttons, left x, left y, right x, right y, left trigger, right trigger. */
    private val sent = ArrayList<List<Int>>()
    private val pads = ArrayList<Pair<Int, Offset>>()
    private var below = ArrayList<PointerType>()
    private var controls: GeranosControls? = null
    private var places: List<Rect> = emptyList()

    private fun window(size: IntSize, settings: GeranosSettings, side: PlatformSide, panel: StreamStatsPanel? = null, swipe: (GeranosFinger) -> Boolean = { false }): Window {
        val game = File("../docs/readme/dashboard.webp").takeIf { it.isFile }?.let { Image.makeFromEncoded(it.readBytes()) }
        val made = onUi {
            GeranosControls({ buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger -> sent += listOf(buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger) },
                app, settings, side, 75, null, GeranosTouchpad { event, _, x, y -> pads += event.toInt() to Offset(x, y) }).also { it.show() }
        }
        controls = made
        // The Deck's panel has 8.5 pixels to a millimetre; without an EDID a density of 1.33 comes to the same
        return Window(size, density = 1.33f) {
            Locals {
                Box(Modifier.fillMaxSize().fingers(made) { step, _, _ -> swipe(step) }) {
                    Box(Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { if (!it.isConsumed) below += it.type } }
                    }.drawBehind {
                        drawRect(Color(0xFF26323C))
                        if (game != null) drawIntoCanvas { it.nativeCanvas.drawImageRect(game, org.jetbrains.skia.Rect.makeWH(this.size.width, this.size.height)) }
                    })
                    made.Picture()
                }
                panel?.Hosted()
            }
        }.also {
            made.watch { now -> places = now }
            it.run(3)
        }
    }

    private fun Window.finger(type: PointerEventType, at: Offset, pressed: Boolean) = pointer(type, at, pressed, PointerType.Touch)

    /** The middle of the control nearest the lower right corner's arc: A in the usual layout. */
    private fun main(size: IntSize) = places.minByOrNull { val d = Offset(size.width.toFloat(), size.height.toFloat()) - it.center; kotlin.math.abs(d.getDistance() - 21 * MM) + kotlin.math.abs(d.x - d.y) }!!.center

    @Test fun aFingerPressesAButtonAndTheMouseGoesPast() {
        val window = window(DECK, GeranosSettings(), PlatformSide.PC)
        try {
            val a = main(DECK)
            window.finger(PointerEventType.Press, a, true)
            Thread.sleep(130)
            window.run(3)
            assertTrue("A is down: $sent", sent.last()[0] == ControllerPacket.A_FLAG.toInt())
            window.finger(PointerEventType.Release, a, false)
            Thread.sleep(80)
            window.run(3)
            assertEquals("and up", 0, sent.last()[0])
            // The stick under the left thumb
            val stick = Offset(20 * MM, DECK.height - 20 * MM)
            window.finger(PointerEventType.Press, stick, true)
            window.finger(PointerEventType.Move, stick + Offset(9 * MM, 0f), true)
            assertTrue("the stick is full right: ${sent.last()}", sent.last()[1] > 32_000 && sent.last()[2] == 0)
            onUi { controls!!.release() }
            assertEquals(listOf(0, 0, 0, 0, 0, 0, 0), sent.last())
            window.finger(PointerEventType.Release, stick, false)
            assertEquals("no finger reached the picture", emptyList<PointerType>(), below)
            window.pointer(PointerEventType.Move, a, false, PointerType.Mouse)
            assertTrue("the mouse did", below.isNotEmpty() && below.all { it == PointerType.Mouse })
        } finally {
            window.close()
        }
    }

    @Test fun theMenusSwipeTakesAFingerBeforeTheControls() {
        var taken = false
        val window = window(DECK, GeranosSettings(), PlatformSide.PC) { it == GeranosFinger.MOVE && taken }
        try {
            val stick = Offset(20 * MM, DECK.height - 20 * MM)
            window.finger(PointerEventType.Press, stick, true)
            window.finger(PointerEventType.Move, stick + Offset(0f, -6 * MM), true)
            assertTrue(sent.last()[2] > 0)
            taken = true
            window.finger(PointerEventType.Move, stick + Offset(0f, -12 * MM), true)
            assertEquals("the stick let go", 0, sent.last()[2])
        } finally {
            window.close()
        }
    }

    @Test fun aPlayStationsTouchpadButtonIsAPad() {
        val window = window(DECK, GeranosSettings(kind = GeranosKind.ACTION), PlatformSide.PLAYSTATION)
        try {
            // Left of Create, 22 mm from the middle
            val pad = places.filter { it.top < 5 * MM }.minByOrNull { kotlin.math.abs(it.center.x - (DECK.width / 2 - 22 * MM)) }!!.center
            window.finger(PointerEventType.Press, pad, true)
            window.finger(PointerEventType.Release, pad, false)
            Thread.sleep(80)
            window.run(3)
            assertTrue("clicked: $sent", sent.any { it[0] and ControllerPacket.TOUCHPAD_FLAG != 0 })
            assertEquals(listOf(MoonBridge.LI_TOUCH_EVENT_DOWN.toInt(), MoonBridge.LI_TOUCH_EVENT_UP.toInt()), pads.map { it.first })
            assertEquals(.5f, pads.first().second.x, .05f)
        } finally {
            window.close()
        }
    }

    @Test fun theControlsMakeRoomForTheCompactStatisticsAndTheFullOnesKeepClear() {
        val numbers = StreamStats(1920, 1080, 60f, 59.9f, 59.8f, "HEVC", false, "vaapi", null, .1f, 11, 3, 4.2f, 0f, -1f, -1f, -1f, -1f)
        for ((shape, size) in listOf("deck" to DECK, "16x9" to WIDE)) for (side in PlatformSide.entries) for (kind in GeranosKind.entries) {
            val panel = onUi { StreamStatsPanel(StatsPosition.TOP_LEFT, compact = true, colors = side.statsColors(com.limelight.shell.settings.Appearance(), null)).also { it.show(numbers) } }
            val window = window(size, GeranosSettings(kind = kind, pins = setOf(GeranosPin.LB, GeranosPin.RB)), side, panel)
            try {
                val alone = places.minOf { it.top }
                onUi {
                    controls!!.watch { now -> places = now; panel.setControls(now) }
                    panel.setRoomMaker(controls!!::makeRoom)
                }
                window.run(25)
val now = places.minOf { it.top }
                // Clean has nothing at the top edge while its drawer is closed
                if (alone < 20 * MM) assertTrue("$shape $side $kind: the top controls went down from $alone to $now", now > alone + 4)
                else assertEquals("$shape $side $kind", alone, now, .5f)
                if (kind == GeranosKind.CLEAN || side == PlatformSide.PLAYSTATION) keep("geranos-$shape-${side.name.lowercase()}-${kind.name.lowercase()}", window)
                onUi { panel.setCompact(false) }
                window.run(25)
                assertEquals("back again", alone, places.minOf { it.top }, .5f)
                if (kind == GeranosKind.ACTION && side == PlatformSide.PC) keep("geranos-$shape-full-statistics", window)
            } finally {
                window.close()
            }
        }
    }

    /** The menu's swipe begins in the free middle of the edge, whose first finger is none of the controls'; everywhere else, and a second finger, is theirs. */
    @Test fun theFreeMiddleBelongsToTheMenusSwipe() {
        val asked = ArrayList<Boolean?>()
        for (kind in GeranosKind.entries) {
            asked.clear()
            lateinit var here: GeranosControls
            val window = window(DECK, GeranosSettings(kind = kind), PlatformSide.PC) { step ->
                step == GeranosFinger.DOWN && here.beginsMenuSwipe(at.x, at.y, 24 * 1.33f).also { asked += it } == true
            }
            here = controls!!
            try {
                val edge = DECK.height - 24 * 1.33f - 2 * MM
                val middle = (0 until DECK.width step 8).filter { here.beginsMenuSwipe(it.toFloat(), edge, 24 * 1.33f) == true }
                assertTrue("$kind has a free middle", middle.isNotEmpty())
                assertFalse("the system's strip", here.beginsMenuSwipe(middle.first().toFloat(), DECK.height - 2f, 24 * 1.33f)!!)
                for (place in places) assertFalse("$kind: a visible button wins", here.beginsMenuSwipe(place.center.x, place.center.y, 24 * 1.33f)!!)
                val before = sent.size
                at = Offset(middle[middle.size / 2].toFloat(), edge)
                window.finger(PointerEventType.Press, at, true)
                window.finger(PointerEventType.Move, at + Offset(0f, -12 * MM), true)
                window.finger(PointerEventType.Release, at + Offset(0f, -12 * MM), false)
                Thread.sleep(80)
                window.run(3)
                assertEquals("$kind: neither the stick nor the camera moved", emptyList<List<Int>>(), sent.drop(before).filter { state -> state.any { it != 0 } })
                assertEquals(listOf<Boolean?>(true), asked)
                assertEquals("nor did the picture get it", emptyList<PointerType>(), below)
            } finally {
                window.close()
            }
        }
    }

    /** Where the test's finger goes down. */
    private var at = Offset.Zero

    /** The controls come and go with a controller while a finger is down: it stays with the one that saw its press, which hears of its lift. */
    @Test fun aFingerStaysWhereItWentDownWhenTheControlsComeOrGo() {
        val window = window(DECK, GeranosSettings(), PlatformSide.PC)
        try {
            val stick = Offset(20 * MM, DECK.height - 20 * MM)
            onUi { controls!!.hide() }
            sent.clear()
            window.finger(PointerEventType.Press, stick, true)
            onUi { controls!!.show() }
            window.finger(PointerEventType.Move, stick + Offset(9 * MM, 0f), true)
            window.finger(PointerEventType.Release, stick + Offset(9 * MM, 0f), false)
            assertEquals("the picture's finger went up there", 3, below.size)
            assertTrue("and moved no stick: $sent", sent.all { state -> state.all { it == 0 } })
            below.clear()
            window.finger(PointerEventType.Press, stick, true)
            onUi { controls!!.hide() }
            window.finger(PointerEventType.Move, stick + Offset(9 * MM, 0f), true)
            window.finger(PointerEventType.Release, stick + Offset(9 * MM, 0f), false)
            assertEquals("the controls' finger is none of the picture's", emptyList<PointerType>(), below)
            window.finger(PointerEventType.Press, stick, true)
            assertEquals("the next one is", 1, below.size)
        } finally {
            window.close()
        }
    }

    /** An XBOX console has no mouse: a camera of the PC's kind, saved by an older DELOS, is its stick. */
    @Test fun aConsolesCameraIsTheStickWhateverIsSaved() {
        for (side in PlatformSide.entries) {
            sent.clear()
            val window = window(DECK, GeranosSettings(camera = GeranosCamera.MOUSE), side)
            try {
                val right = Offset(DECK.width * .62f, DECK.height * .45f)
                window.finger(PointerEventType.Press, right, true)
                window.finger(PointerEventType.Move, right + Offset(12 * MM, 0f), true)
                window.run(3)
                assertEquals("$side", side != PlatformSide.PC, sent.any { it[3] != 0 })
            } finally {
                // They send their last state a few times more
                onUi { controls!!.hide() }
                window.close()
            }
        }
    }

    /** How often the picture is told to draw again while [act] runs: what it draws from ([GeranosControls.bounds] reads the same count). */
    private fun draws(act: () -> Unit): Int {
        var times = 0
        val observer = SnapshotStateObserver { it() }
        onUi { observer.start(); observer.observeReads(Unit, { times++ }) { controls!!.bounds() }; Snapshot.sendApplyNotifications() }
        times = 0
        act()
        onUi { Snapshot.sendApplyNotifications(); observer.stop(); observer.clear() }
        return times
    }

    @Test fun onlyAChangeOfThePictureIsDrawn() {
        val window = window(DECK, GeranosSettings(kind = GeranosKind.ACTION), PlatformSide.PC)
        fun frames() = draws { repeat(10) { Thread.sleep(8); window.run(1) } }
        fun touch(act: GeranosControls.() -> Unit) = draws { onUi { controls!!.act() } }
        try {
            window.run(30)
            assertEquals("untouched", 0, frames())
            val stick = Offset(20 * MM, DECK.height - 20 * MM)
            assertEquals(1, touch { down(1, stick.x, stick.y) })
            assertEquals("a resting thumb", 0, frames())
            assertEquals(1, touch { move(1, stick.x + 6 * MM, stick.y) })
            assertEquals("held to the side", 0, frames())
            assertTrue("its state was sent: ${sent.last()}", sent.last()[1] > 0)
            assertEquals(1, touch { up(1) })
            val a = main(DECK)
            val pressed = touch { down(2, a.x, a.y) } + frames() + frames()
            assertEquals("the press alone", 1, pressed)
            assertEquals(ControllerPacket.A_FLAG, sent.last()[0])
            assertEquals("its release", 1, touch { up(2) } + frames())
            sent.clear()
            val free = Offset(DECK.width * .62f, DECK.height * .3f)
            val turn = touch { down(3, free.x, free.y) } + (1..10).sumOf { step -> touch { move(3, free.x + step * MM, free.y) } + draws { Thread.sleep(8); window.run(1) } }
            assertEquals("the camera is sent and not drawn", 0, turn)
            assertTrue(sent.any { it[3] != 0 })
            onUi { controls!!.release() }
            val out = draws { onUi { controls!!.hide(animated = true) }; repeat(60) { window.draw(8_000_000) } }
            assertTrue("drawn on their way out alone: $out", out in 11..59)
        } finally {
            window.close()
        }
    }

    @Test fun hiddenOnesTakeNothing() {
        val window = window(DECK, GeranosSettings(), PlatformSide.PC)
        try {
            val a = main(DECK)
            onUi { controls!!.hide() }
            assertFalse(controls!!.isShown)
            assertEquals(emptyList<Rect>(), places)
            window.finger(PointerEventType.Press, a, true)
            assertEquals("the picture's again", listOf(PointerType.Touch), below)
        } finally {
            window.close()
        }
    }

    private companion object {
        /** Pixels to a millimetre at the tests' density. */
        const val MM = 1.33f * 160f / 25.4f
        val DECK = IntSize(1280, 800)
        val WIDE = IntSize(1920, 1080)
    }
}

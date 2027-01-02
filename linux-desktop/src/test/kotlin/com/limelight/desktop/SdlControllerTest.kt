// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.ShellKeyMap
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SdlControllerTest {
    private val A = ControllerPacket.A_FLAG
    private val B = ControllerPacket.B_FLAG
    private val X = ControllerPacket.X_FLAG

    @Test fun nativeRecordsDecodeInOrder() {
        val records = intArrayOf(
            4, 7, 0x28de, 0x1205,
            1, 7, 0, 1,
            2, 7, -20000, 300,
            3, 7, 0, 32767,
            1, 7, 0, 0,
            7, 7, -3, 12,
            8, 7, 240, -60,
            9, 7, 3, 1,
            10, 7, 1, 0,
            5, 7, 0, 0,
        )
        val events = SdlController.decode(records) { if (it == 7) "Steam Deck" else "" }
        assertEquals(listOf(
            PadEvent.Added(7, 0x28de, 0x1205, "Steam Deck"),
            PadEvent.Button(7, 0, true),
            PadEvent.Stick(7, -20000, 300),
            PadEvent.Triggers(7, 0, 32767),
            PadEvent.Button(7, 0, false),
            PadEvent.Pointer(7, -3, 12),
            PadEvent.Wheel(7, 240, -60),
            PadEvent.MouseButton(7, PadEvent.MouseButton.RIGHT, true),
            PadEvent.WheelFinger(7, PadEvent.WheelFinger.UP_SPINNING),
            PadEvent.Removed(7),
        ), events)
    }

    @Test fun remoteGameplayInputUsesMoonlightXboxPlayerOnePacketMapping() {
        val mapped = SdlController.mappingSmoke()
        // A/B + D-pad up + Elite paddle 1, analog triggers, Y-axis orientation, Xbox host type and the active mask of gcmap=1.
        assertArrayEquals(intArrayOf(0x13001, 255, 0, -32767, 32767, 1, 1), mapped)
    }

    @Test fun theSteamDeckIsOnePlayerWithSteamInputsSticksAndItsOwnBackButtons() {
        val result = SdlController.controllerSelectionSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        assertArrayEquals(intArrayOf(
            1, 2, // the real Deck is the pad, Steam Input's copy its sticks and buttons
            1, 0, // Steam Input does not handle the Deck (a desktop start): the copy may be silent and is skipped
            1, 1, // either alone is a pad
            1, 1, 1, 2, // the copy with the Deck's ids is the Deck's; another virtual pad and an Xbox pad are players of their own
            1, 2, // a copy SDL could not name still belongs to the Deck
            -2, 1, // the joined Deck's own A is not heard, its back button is
            1, // the copy's A is the Deck's
            3, 3, // another pad keeps its buttons
            1, // without a copy the Deck's own A counts again
        ), result)
    }

    @Test fun theNativePadRulesFollowAndroid() {
        val result = SdlController.padRulesSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // The touchpad click is the touchpad flag; a Steam Deck's back buttons never reach the PC, another pad's paddles do; a pad
        // without Guide sends Start+Select as Guide until Select comes up; a pad with Guide sends Start+Select as they are; a 10 %
        // dead zone rests a stick at 3000 and passes 4000 as it is; without one a 1 % zone still centres the stick; a right adaptive
        // trigger lands in SDL's DualSense effects report (enable bit, type, payload) and leaves the left one empty; the on-screen
        // controls' A joins the pad's B, goes alone under the DELOS keyboard and rests with it under the stream menu
        assertArrayEquals(intArrayOf(0x100000, 0x1000, 0x1000 or 0xF0000, 0x0400, 0x0010, 0x0030, 0, 4000, 0, 0x04, 0x21, 1, 10, 0,
            // SelectIsTouchpadTest: Select alone, up, with L1 (Create, L1 kept), L1 up, down again, Select up, L1 up, L1, L1 + X + Select;
            // the PC runs no PlayStation controller: Select, also after it asked for motion, up, Select anew; a DualSense's own Create;
            // a Nintendo pad whose PC asks for motion, the touch controls that take him over, the next player after he left,
            // a Nintendo pad of a resumed session, whose PC asked before
            0x100000, 0, 0x20, 0x20, 0x20, 0, 0, 0x100, 0x104100, 0x20, 0x20, 0, 0x100000, 0x20, 0x20, 0x20, 0x100000, 0x20,
            // HomeOnAPcTest, for each look the packet before (-1: none) and the state: A, Home, B (a chord), both up, Home up, Home with a
            // trigger and a stick not yet past the middle, the trigger past it (0 in the packet before), up, Home, a stick, up, Home decided, A
            -1, 0x1000, -1, 0x1000, 0x1400, 0x3400, -1, 0x400, -1, 0, -1, 0, 0x400, 0x400, 0, -1, 0, -1, 0, 0x400, 0x400, -1, 0, -1, 0, -1, 0x1000,
            0x3000, 0x1000, 0, 1), result)
    }

    @Test fun onlyAPadOnUsbWithItsOwnSoundCardHasVoiceCoils() {
        val sys = java.nio.file.Files.createTempDirectory("sysfs")
        fun dir(path: String) = java.nio.file.Files.createDirectories(sys.resolve(path))
        fun node(kind: String, name: String, target: String) {
            dir("class/$kind/$name")
            java.nio.file.Files.createSymbolicLink(sys.resolve("class/$kind/$name/device"), dir(target))
        }
        // A wired DualSense: the HID device under interface 3, the USB device's interface 0 has the sound card
        dir("devices/usb3/3-1").resolve("idVendor").toFile().writeText("054c")
        dir("devices/usb3/3-1/3-1:1.0/sound/card2")
        node("hidraw", "hidraw4", "devices/usb3/3-1/3-1:1.3/0003:054C:0CE6.0007")
        node("input", "event7", "devices/usb3/3-1/3-1:1.3/0003:054C:0CE6.0007/input/input20")
        // On USB without snd-usb-audio bound
        dir("devices/usb3/3-2").resolve("idVendor").toFile().writeText("054c")
        dir("devices/usb3/3-2/3-2:1.0")
        node("hidraw", "hidraw5", "devices/usb3/3-2/3-2:1.3/0003:054C:0CE6.0008")
        // Over Bluetooth through a USB adapter (which has an idVendor of its own, and no sound card)
        dir("devices/usb1/1-5").resolve("idVendor").toFile().writeText("8087")
        node("hidraw", "hidraw6", "devices/usb1/1-5/1-5:1.0/bluetooth/hci0/hci0:256/0005:054C:0CE6.0009")
        val root = sys.toString()
        val wired = SdlController.usbAudioBehindSmoke("/dev/hidraw4", root)
        assumeTrue("The SDL controller bridge is not built here", wired != null)
        assertEquals(true, wired)
        assertEquals(true, SdlController.usbAudioBehindSmoke("/dev/input/event7", root))
        assertEquals(false, SdlController.usbAudioBehindSmoke("/dev/hidraw5", root))
        assertEquals(false, SdlController.usbAudioBehindSmoke("/dev/hidraw6", root))
        assertEquals(false, SdlController.usbAudioBehindSmoke("/dev/hidraw9", root))
        assertEquals(false, SdlController.usbAudioBehindSmoke("1-1:1.3", root))
        sys.toFile().deleteRecursively()
    }

    @Test fun theSteamDeckAndSteamsVirtualPadArriveAsXboxPadsForThePc() {
        val result = SdlController.arrivalSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // Types (PadArrival.type): the Deck (28de:1205) LI_CTYPE_STEAM, Steam's virtual pad (28de:11ff) unknown, Xbox, a DualSense by
        // vendor and by name. The Deck with its gyroscope and trackpads announces neither (the PC keeps an Xbox 360 pad), a DualSense
        // both; with "Gyroscope on other gamepads" the Deck sends motion as an unknown pad, still without its trackpads
        assertArrayEquals(intArrayOf(4, 0, 1, 2, 2, 4, 0, 0, 2, 1, 1, 0, 1, 0), result)
    }

    @Test fun theDecksTrackpadsAreThePcsMouseAndWheelAndAConsolesTouchpad() {
        val result = SdlController.trackpadSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        assertArrayEquals(intArrayOf(
            // On a PC the Deck's right trackpad is the mouse and its left one the wheel; on a console both are the DualSense touchpad.
            // A DualSense's touchpad sends touches to a PC, another pad's one touchpad (the PC was not told of it) is the mouse; no
            // touchpad or a third does nothing. "Touchpad as mouse" makes a DualSense's the mouse too, but never on a console
            2, 3, 1, 1, 2, 0, 0, 2, 1,
            // A second finger's move and a move after the lift send nothing
            0, 0,
            // A trackpad's press: just under the press pressure up, at it down, between the two still down, just under the release
            // pressure up, between the two again still up (no chatter)
            0, 1, 1, 0, 0,
            // On a console the Deck's left trackpad is the left half of the touchpad, its right one the right half, each its own
            // finger; a DualSense's finger stays where it is
            0, 25, 8, 75, 1, 50,
            // The window's pointer is Steam's copy while the finger is down and 1 s after it lifts (Steam's trackball rolls on); then the wheel's
            1, 1, 0, 2,
            // The touchpad click is the left mouse button where the touchpad is the mouse, not where it sends touches
            1, 0,
            // On the Deck only the trackpads' presses click, never its touchpad button alone: the right trackpad's the left button,
            // the left trackpad's the right button; a DualSense has no right button
            0, 1, 0, 0, 1, 0,
        ), result)
    }

    /** A probe's touches ([resource]) by the SDL time of their first report: trackpad and six floats a report (no pressure: 0). */
    private fun touches(resource: String): Map<Int, Pair<Int, FloatArray>> {
        val touches = LinkedHashMap<Int, Pair<Int, ArrayList<Float>>>()
        var start = 0
        javaClass.getResourceAsStream(resource)!!.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.startsWith("#") || line.isBlank()) continue
                val fields = line.split(' ')
                val (time, kind, pad, x, y) = fields
                if (kind == "d") start = time.toInt()
                val samples = touches.getOrPut(start) { pad.toInt() to ArrayList() }.second
                // Times from the touch's start, exact as floats
                samples += listOf((time.toInt() - start).toFloat(), "dmu".indexOf(kind).toFloat(), 0f, x.toFloat(), y.toFloat(),
                    fields.getOrNull(5)?.toFloat() ?: 0f)
            }
        }
        return touches.mapValues { (_, touch) -> touch.first to touch.second.toFloatArray() }
    }

    private val probe by lazy { touches("/deck-trackpad-probe.txt") }
    private val pressures by lazy { touches("/deck-trackpad-pressure.txt") }

    /** The touch at [start] of [touches] through the native filter: path, end x, end y, presses, glide x, y, ms. */
    private fun replay(start: Int, touches: Map<Int, Pair<Int, FloatArray>> = probe): IntArray? {
        val (pad, samples) = touches.getValue(start)
        return SdlController.trackpadReplay(samples, 2, pad)
    }

    @Test fun aRestingFingerOnTheDecksTrackpadHoldsTheMouseStill() {
        val still = replay(65484)
        assumeTrue("The SDL controller bridge is not built here", still != null)
        // Held still for 3 s, the trackpad's jitter moved the mouse 964 pixels back and forth when it was followed as reported
        assertTrue("moved ${still!![0]} px while resting", still[0] < 100)
        // Lifted at rest: no trackball roll
        assertEquals(0, still[6])
        assertTrue(kotlin.math.abs(still[1]) < 15 && kotlin.math.abs(still[2]) < 15)
    }

    @Test fun swipesKeepTheirReachAndSlowMovesBecomePrecise() {
        val swipe = replay(85944)
        assumeTrue("The SDL controller bridge is not built here", swipe != null)
        // A fast swipe up and right (1047, -944 at 1200 px a stroke) keeps most of its distance
        assertTrue("swipe ended at ${swipe!![1]}, ${swipe[2]}", swipe[1] in 640..840 && swipe[2] in -790..-590)
        // Slow moves (424, -303 followed as reported) go at about half the speed: small moves are precise
        val slow = replay(95407)!!
        assertTrue("slow moves ended at ${slow[1]}, ${slow[2]}", slow[1] in 140..260 && slow[2] in -260..-120)
        // The left trackpad is the wheel, a flywheel accelerated more than the mouse and scrolling naturally (the content follows the
        // finger): its speed follows the finger's with a lag, so a fast swipe down 0.98 of the pad scrolls about 15 notches up while
        // the finger is on it, then spins on for about 32 more over two and a half seconds, as a phone's list does; it never also
        // scrolls sideways
        val wheel = replay(108000)!!
        assertTrue("wheel turned ${wheel[2]}", wheel[2] in 1600..2150)
        assertTrue("wheel spun ${wheel[5]} over ${wheel[6]} ms", wheel[5] in 3300..4500 && wheel[6] in 2000..3200)
        assertTrue("wheel went sideways ${wheel[1]}, ${wheel[4]}", kotlin.math.abs(wheel[1]) < 200 && kotlin.math.abs(wheel[4]) < 100)
    }

    @Test fun theWheelsTravelGrowsSteeplyWithTheSwipesSpeed() {
        // The same swipe down 0.6 of the left trackpad in 3 s, 0.3 s and 0.15 s: units sent until the lift plus the spin after it
        val slow = SdlController.trackpadReplay(stroke(3000, 0, vertical = true), 2, 0)
        assumeTrue("The SDL controller bridge is not built here", slow != null)
        val fast = SdlController.trackpadReplay(stroke(300, 0, vertical = true), 2, 0)!!
        val flick = SdlController.trackpadReplay(stroke(150, 0, vertical = true), 2, 0)!!
        // A slow swipe stays precise: about two notches; a fast one goes about forty, more than ten times as far
        val slowTravel = slow!![2] + slow[5]
        val fastTravel = fast[2] + fast[5]
        assertTrue("slow swipe scrolled $slowTravel", slowTravel in 150..450)
        assertTrue("fast swipe scrolled $fastTravel", fastTravel in 4000..6500 && fastTravel > 10 * slowTravel)
        // The spin follows the release speed: a quicker flick spins further
        assertTrue("flick spun ${flick[5]}, fast swipe ${fast[5]}", flick[5] > fast[5] * 3 / 2)
    }

    /**
     * A finger on a Deck trackpad moving from 0.2 to 0.8 of it in [moveMs], resting [restMs], then lifted: right on the right trackpad,
     * or down on the left one ([vertical]).
     */
    private fun stroke(moveMs: Int, restMs: Int, vertical: Boolean = false): FloatArray {
        val samples = ArrayList<Float>()
        fun report(time: Int, kind: Int, at: Float) {
            samples += listOf(time.toFloat(), kind.toFloat(), 0f, if (vertical) 0.5f else at, if (vertical) at else 0.5f, 0f)
        }
        report(0, 0, 0.2f)
        for (time in 4..moveMs step 4) report(time, 1, 0.2f + 0.6f * time / moveMs)
        for (time in moveMs + 4..moveMs + restMs step 4) report(time, 1, 0.8f)
        report(moveMs + restMs + 4, 2, 0.8f)
        return samples.toFloatArray()
    }

    @Test fun aFlickRollsTheMouseOnAsATrackballButAStopBeforeTheLiftDoesNot() {
        val flick = SdlController.trackpadReplay(stroke(150, 0), 2, 1)
        assumeTrue("The SDL controller bridge is not built here", flick != null)
        assertTrue("rolled ${flick!![4]} px over ${flick[6]} ms", flick[4] > 100 && flick[5] == 0 && flick[6] in 100..2000)
        val stopped = SdlController.trackpadReplay(stroke(150, 200), 2, 1)!!
        assertEquals(0, stopped[6])
        // A tap never spins the wheel
        assertEquals(0, replay(102888)!![6])
    }

    @Test fun onlyAFirmPressOfTheDecksTrackpadClicksAsSteamsOwnClickDoes() {
        val rest = replay(13411, pressures)
        assumeTrue("The SDL controller bridge is not built here", rest != null)
        // A finger resting on the left trackpad for 2 s presses nothing
        assertEquals(0, rest!![3])
        // Three firm presses in one touch are three presses, on the left trackpad and on the right one (whose presses stayed under
        // the firmware's own click; Steam counted the same three)
        assertEquals(3, replay(16075, pressures)!![3])
        val right = replay(19179, pressures)!!
        assertEquals(3, right[3])
        // Pressing barely moves the pointer, so a press clicks where the pointer is
        assertTrue("moved ${right[0]} px while pressing", right[0] < 60)
    }

    @Test fun eachPadTakesTheLowestFreeControllerNumberOnItsFirstInputAsOnAndroid() {
        // The native bridge exists on Linux only; elsewhere there is nothing to check
        val result = SdlController.numberingSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // Three pads at the start: mask 0b111. The third pad's input first takes 0, the first then 1; the untouched second stays
        // present. The first goes: 1 is free and leaves the mask; a new pad takes 1. Without multi-controller: 0 and player 1 only.
        assertArrayEquals(intArrayOf(0b111, 0, 1, 0b111, 0b101, 1, 0b111, 0, 1), result)
    }

    @Test fun theLaunchAnnouncesEveryAttachedPadOnlyWithMultiController() {
        assertEquals(0, SdlController.attachedGamepadMask(0, multiController = true))
        assertEquals(0b111, SdlController.attachedGamepadMask(3, multiController = true))
        assertEquals(0xFFFF, SdlController.attachedGamepadMask(20, multiController = true))
        // Player 1 only, even with no pad (DelosStreamActivity: games that miss a pad plugged in later)
        assertEquals(1, SdlController.attachedGamepadMask(0, multiController = false))
        assertEquals(1, SdlController.attachedGamepadMask(3, multiController = false))
    }

    /** The active controllers of every packet a stream sent, for [withStream]. */
    private class Packets : SdlController.PadSink {
        val masks = ArrayList<Int>()
        val buttons = ArrayList<Int>()
        /** Player, LI_TOUCH_EVENT_* and finger. */
        val touches = ArrayList<Triple<Int, Int, Int>>()
        override fun controllerInput(number: Int, activeMask: Int, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int,
                                     leftY: Int, rightX: Int, rightY: Int) {
            masks += activeMask
            this.buttons += buttons
        }
        override fun controllerArrival(number: Int, activeMask: Int, type: Int, buttons: Int, capabilities: Int) = Unit
        override fun controllerTouch(number: Int, eventType: Int, pointerId: Int, x: Float, y: Float, pressure: Float) {
            touches += Triple(number, eventType, pointerId)
        }
        override fun controllerMotion(number: Int, type: Int, x: Float, y: Float, z: Float) = Unit
    }

    /** A stream that takes the pads, and what it sent; SDL's own made-up controller comes and goes in it. */
    private fun withStream(before: () -> Unit = {}, pc: Boolean = false, multiController: Boolean = true, run: (Packets) -> Unit) {
        assumeTrue("The SDL controller bridge is not built here", SdlController.initialize())
        val packets = Packets()
        try {
            before()
            SdlController.setPadSink(packets, pc)
            SdlController.setStreamingForwarding(true, "test", multiController)
            run(packets)
        } finally {
            SdlController.setStreamingForwarding(false)
            SdlController.setPadSink(null)
            repeat(2) { SdlController.detachVirtualPad() }
            SdlController.close()
        }
    }

    private fun attachPad(vendor: Int = 0, product: Int = 0): Int = SdlController.attachVirtualPad(vendor, product).also {
        assumeTrue("This SDL has no virtual controllers", it >= 0)
        SdlController.poll()
    }

    /** On a PC a held Home is Task View while it is undecided; the pad's very first press in the stream was decided before it came. */
    @Test fun homeAsThePadsFirstPressInAStreamIsStillUndecided() {
        var pad = -1
        withStream(before = { pad = attachPad() }) {
            SdlController.setStreamButtons(homeTaps = true, shareTaken = false)
            SdlController.poll()
            SdlController.setVirtualButton(ShellKeyMap.SDL_GUIDE, true)
            SdlController.poll()
            assertTrue("Home held for its time opens Task View", SdlController.decideHome(pad))
        }
    }

    /** A pad that is the PC's mouse still opens Task View with a held Home, as on Android; Home with a click is none. */
    @Test fun homeHeldOnAPadThatIsTheMouseIsStillUndecided() = withStream {
        val pad = attachPad()
        SdlController.setStreamButtons(homeTaps = true, shareTaken = false)
        SdlController.setMouseEmulation(pad, true, 0)
        for ((other, undecided) in listOf(null to true, ShellKeyMap.SDL_A to false)) {
            SdlController.setVirtualButton(ShellKeyMap.SDL_GUIDE, true)
            SdlController.poll()
            if (other != null) SdlController.setVirtualButton(other, true)
            SdlController.poll()
            assertEquals("with $other", undecided, SdlController.decideHome(pad))
            if (other != null) SdlController.setVirtualButton(other, false)
            SdlController.setVirtualButton(ShellKeyMap.SDL_GUIDE, false)
            SdlController.poll()
        }
    }

    /**
     * The touch controls, only without a controller, are player 1; a pad comes and takes him over, goes, drops for a moment and comes back:
     * the PC never hears that player 1 is gone, or the game says that its controller was disconnected.
     */
    @Test fun playerOneStaysWhileTheTouchControlsAndAPadChangePlaces() = withStream { packets ->
        fun controls(on: Boolean) = SdlController.setOscState(on, 0, 0, 0, 0, 0, 0, 0)
        fun press() {
            for (down in listOf(true, false)) {
                SdlController.setVirtualButton(ShellKeyMap.SDL_A, down)
                SdlController.poll()
            }
        }
        SdlController.setTouchControls(on = true, onlyWithout = true)
        controls(true)
        attachPad()
        controls(false)
        press()
        SdlController.detachVirtualPad()
        SdlController.poll()
        attachPad()
        press()
        SdlController.detachVirtualPad()
        SdlController.poll()
        controls(true)
        assertEquals("the controls, let go, a press, gone, a press, gone, the controls", 9, packets.masks.size)
        assertEquals(packets.masks.toString(), setOf(1), packets.masks.toSet())
        // Switched off for good he is gone
        SdlController.setTouchControls(on = false, onlyWithout = true)
        controls(false)
        assertEquals(0, packets.masks.last())
    }

    private fun pressA() {
        for (down in listOf(true, false)) {
            SdlController.setVirtualButton(ShellKeyMap.SDL_A, down)
            SdlController.poll()
        }
    }

    /** The PC asks for motion once, as it makes a player's pad: a pad that drops and comes back while he is kept has its gyroscope again. */
    @Test fun aPadThatComesBackKeepsThePlayersMotion() {
        for (kept in listOf(true, false)) withStream(pc = true) {
            SdlController.setTouchControls(on = kept, onlyWithout = true)
            val first = attachPad(0x054c, 0x0ce6)
            pressA()
            SdlController.setMotionEventState(0, com.limelight.nvstream.jni.MoonBridge.LI_MOTION_TYPE_GYRO.toInt(), 100)
            assertEquals(100, SdlController.gyroRate(first))
            SdlController.detachVirtualPad()
            SdlController.poll()
            val again = attachPad(0x054c, 0x0ce6)
            pressA()
            assertEquals("the PC ${if (kept) "kept" else "took away"} his pad", if (kept) 100 else 0, SdlController.gyroRate(again))
        }
    }

    private fun askForGyro() = SdlController.setMotionEventState(0, com.limelight.nvstream.jni.MoonBridge.LI_MOTION_TYPE_GYRO.toInt(), 100)

    /** Back in a game that ran on, the PC asks for the motion of the pad it kept before the pads are the stream's. */
    @Test fun aMotionRequestBeforeThePadsAreForwardedHolds() = withStream(before = ::askForGyro, pc = true) {
        val pad = attachPad(0x054c, 0x0ce6)
        pressA()
        assertEquals(100, SdlController.gyroRate(pad))
    }

    @Test fun aLateRequestOfAnEarlierStreamIsNotTheNextOnes() = withStream(before = { askForGyro(); SdlController.forgetPlayers() }, pc = true) {
        val pad = attachPad(0x054c, 0x0ce6)
        pressA()
        assertEquals(0, SdlController.gyroRate(pad))
    }

    /** An XBOX asks before its stream takes the pads: Select is still Select there, not a PlayStation pad's touchpad. */
    @Test fun aConsolesEarlyMotionRequestMakesItNoPlayStationHost() = withStream(before = ::askForGyro) { packets ->
        val pad = attachPad()
        SdlController.setVirtualButton(ShellKeyMap.SDL_BACK, true)
        SdlController.poll()
        assertEquals(com.limelight.nvstream.input.ControllerPacket.BACK_FLAG, packets.buttons.last())
        assertEquals(100, SdlController.gyroRate(pad))
    }

    /** With "Multiple controllers" off both pads are player 1: two gyroscopes would pull at the aim. */
    @Test fun oneGyroscopePlaysForEachPlayer() = withStream(pc = true, multiController = false) {
        val first = attachPad(0x054c, 0x0ce6)
        pressA()
        askForGyro()
        val second = attachPad(0x054c, 0x0ce6)
        pressA()
        assertEquals("the one that plays goes on", listOf(100, 0), listOf(first, second).map(SdlController::gyroRate))
        askForGyro()
        assertEquals("asked again", listOf(100, 0), listOf(first, second).map(SdlController::gyroRate))
        SdlController.detachVirtualPad()
        SdlController.poll()
        assertEquals("the next takes over", 100, SdlController.gyroRate(second))
    }

    private fun hold(button: Int, down: Boolean = true) {
        SdlController.setVirtualButton(button, down)
        SdlController.poll()
    }

    /** With "Multiple controllers" off both pads are player 1, who holds what either holds, also once one of them is unplugged. */
    @Test fun thePadsOfOnePlayerPlayTogether() = withStream(multiController = false) { packets ->
        attachPad()
        hold(ShellKeyMap.SDL_A)
        attachPad()
        hold(ShellKeyMap.SDL_B)
        assertEquals(A or B, packets.buttons.last())
        // The touch controls too
        SdlController.setOscState(true, X, 0, 0, 0, 0, 0, 0)
        assertEquals(A or B or X, packets.buttons.last())
        SdlController.setOscState(false, 0, 0, 0, 0, 0, 0, 0)
        hold(ShellKeyMap.SDL_B, down = false)
        assertEquals(A, packets.buttons.last())
        hold(ShellKeyMap.SDL_B)
        SdlController.detachVirtualPad()
        SdlController.poll()
        assertEquals("the one that left held A", B, packets.buttons.last())
        SdlController.setStreamingForwarding(false)
        assertEquals("the stream's end lets go of all", 0, packets.buttons.last())
    }

    @Test fun aPadThatIsTheMouseLeavesWhatTheOtherHolds() = withStream(multiController = false) { packets ->
        attachPad()
        hold(ShellKeyMap.SDL_A)
        val mouse = attachPad()
        hold(ShellKeyMap.SDL_B)
        SdlController.setMouseEmulation(mouse, true, 0)
        SdlController.poll()
        assertEquals("its own B goes, the other's A stays", A, packets.buttons.last())
        hold(ShellKeyMap.SDL_B, down = false)
        hold(ShellKeyMap.SDL_B)
        assertEquals(A, packets.buttons.last())
        SdlController.detachVirtualPad()
        SdlController.poll()
        assertEquals("only the mouse is left", 0, packets.buttons.last())
    }

    private val down = MoonBridge.LI_TOUCH_EVENT_DOWN.toInt()
    private val up = MoonBridge.LI_TOUCH_EVENT_UP.toInt()

    @Test fun aPadThatIsUnpluggedLiftsItsFingers() = withStream(multiController = false) { packets ->
        val first = attachPad()
        pressA()
        val second = attachPad()
        pressA()
        for (finger in 0..1) SdlController.touchVirtualPad(first, 0, finger, .5f, .5f)
        SdlController.touchVirtualPad(second, 0, 0, .5f, .5f)
        packets.touches.clear()
        SdlController.detachVirtualPad()
        SdlController.poll()
        assertEquals("finger 0 is the other pad's too", listOf(Triple(0, up, 1)), packets.touches)
        packets.touches.clear()
        SdlController.detachVirtualPad()
        SdlController.poll()
        assertEquals(listOf(Triple(0, up, 0)), packets.touches)
    }

    @Test fun aFingerLiftsAsTheMenuTakesThePads() = withStream { packets ->
        val pad = attachPad()
        pressA()
        fun touch(type: Int) = SdlController.touchVirtualPad(pad, type, 0, .5f, .5f)
        fun menu(open: Boolean) = SdlController.setStreamInput(held = open, controlsHeld = open, guide = false, guideInstance = -1)
        touch(0)
        menu(true)
        SdlController.poll()
        assertEquals(listOf(Triple(0, down, 0), Triple(0, up, 0)), packets.touches)
        // What it does until it comes down anew is not the host's, also after the menu
        touch(1)
        menu(false)
        touch(1)
        touch(2)
        assertEquals(2, packets.touches.size)
        touch(0)
        assertEquals(Triple(0, down, 0), packets.touches.last())
        // Its lift comes before the poll that would lift it: once
        menu(true)
        touch(2)
        SdlController.poll()
        assertEquals(listOf(Triple(0, down, 0), Triple(0, up, 0)), packets.touches.drop(2))
    }

    @Test fun aDpadPressStillArrivesAfterTheStickFilledSdlsQueue() {
        // The native bridge and SDL exist on Linux only; elsewhere there is nothing to check
        val result = SdlController.queueSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        val smoke = result!!
        assertTrue("SDL took no joystick events", smoke[0] > 0)
        assertEquals("SDL refused the press: its queue was still full", 1, smoke[1])
        // sdl2-compat (SDL 3 under the SDL 2 API, as on SteamOS) gives an event of no real controller instance -1
        val press = SdlController.decode(smoke.copyOfRange(2, smoke.size)) { "" }.single() as PadEvent.Button
        assertEquals(ShellKeyMap.SDL_DPAD_UP to true, press.button to press.down)
    }

    /** The diagnostic log's watch of SDL's queue (DELOS-linux#49) sees how many events wait and which kinds fill it. */
    @Test fun theQueueReportCountsTheWaitingEventsAndNamesTheMostFrequentKindFirst() {
        val result = SdlController.queuedEventsSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // 600 SDL_USEREVENT (0x8000), 2 SDL_JOYAXISMOTION (0x600)
        assertArrayEquals(intArrayOf(602, 0x8000, 600, 0x600, 2), result)
    }
}

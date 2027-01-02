// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.desktop.nativeapi.NativeLibraryBundle
import com.limelight.desktop.nativeapi.NativeLoadFailures
import java.nio.file.Files
import java.nio.file.Path

/** What SDL reported of the game controllers since the last poll ([SdlController.poll]); [instance] is SDL's joystick instance id. */
sealed interface PadEvent {
    val instance: Int

    /** A button ([ShellKeyMap.SDL_A] ...) went down or up. */
    data class Button(override val instance: Int, val button: Int, val down: Boolean) : PadEvent

    /** The left stick's position, sampled every poll (SDL's range, y grows downwards). */
    data class Stick(override val instance: Int, val x: Int, val y: Int) : PadEvent

    /** The triggers' positions, sampled every poll (0 to 32767). */
    data class Triggers(override val instance: Int, val left: Int, val right: Int) : PadEvent

    /** A controller appeared, with its USB ids and SDL's name for it. */
    data class Added(override val instance: Int, val vendor: Int, val product: Int, val name: String) : PadEvent

    data class Removed(override val instance: Int) : PadEvent

    /**
     * One of the first joystick-level changes SDL saw (a hat or a raw button, before SDL's controller mapping), for the diagnostic
     * log only: [type] is SDL's event type, [index] the hat or button, [value] the hat's direction bits or the button's state.
     */
    data class Joystick(override val instance: Int, val type: Int, val index: Int, val value: Int) : PadEvent {
        override fun toString(): String = when (type) {
            SDL_JOYHATMOTION -> "hat $index = $value"
            SDL_JOYBUTTONDOWN, SDL_JOYBUTTONUP -> "button $index ${if (value != 0) "down" else "up"}"
            else -> "event 0x${type.toString(16)} $index = $value"
        }

        companion object {
            const val SDL_JOYHATMOTION = 0x602
            const val SDL_JOYBUTTONDOWN = 0x603
            const val SDL_JOYBUTTONUP = 0x604
        }
    }

    /** The shell's pointer ([SdlController.setShellPointer]) moved by a trackpad: [dx] pixels right, [dy] down. */
    data class Pointer(override val instance: Int, val dx: Int, val dy: Int) : PadEvent

    /** The shell's wheel turned by a trackpad: [up] and [right] in 120ths of a notch. */
    data class Wheel(override val instance: Int, val up: Int, val right: Int) : PadEvent

    /**
     * The finger on the trackpad that turns the shell's wheel: [state] is [DOWN], [UP_SPINNING], [UP], [STOPPED] (its spin) or
     * [MOVE], then [travel] thousandths of a notch right, unaccelerated.
     */
    data class WheelFinger(override val instance: Int, val state: Int, val travel: Int = 0) : PadEvent {
        companion object {
            /** sdl_controller.cpp's WHEEL_FINGER_* states. */
            const val DOWN = 0
            const val UP_SPINNING = 1
            const val UP = 2
            const val STOPPED = 3
            const val MOVE = 4
        }
    }

    /** A shell mouse button held by a trackpad's press: [button] is [LEFT] or [RIGHT]. */
    data class MouseButton(override val instance: Int, val button: Int, val down: Boolean) : PadEvent {
        companion object {
            /** moonlight-common-c's BUTTON_LEFT and BUTTON_RIGHT, as the native code sends them. */
            const val LEFT = 1
            const val RIGHT = 3
        }
    }
}

/** Optional SDL2 game-controller adapter. It uses SDL's standardized Xbox mapping and owns no UI/platform code. */
object SdlController {
    @Volatile private var initialized = false
    @Volatile private var libraryLoaded = false

    fun isAvailable(): Boolean = initialized
    fun connectedControllers(): Int = if (initialized) nativeControllerCount() else 0

    fun initialize(): Boolean {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        if (!libraryLoaded) return false
        return runCatching { nativeInit() }.getOrDefault(false).also { initialized = it }
    }

    fun initializeBundled(): Boolean {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary(bundledOnly = true)
        if (!libraryLoaded) return false
        return runCatching { nativeInit() }.getOrDefault(false).also { initialized = it }
    }

    /** Everything SDL reported since the last call, in order. */
    fun poll(): List<PadEvent> {
        if (!initialized) return emptyList()
        return decode(nativePoll(), ::nativeControllerName)
    }

    /** Whether a stream takes the pads now ([setStreamingForwarding]): they are read every millisecond then ([PadSchedule]). */
    @Volatile var forwarding = false
        private set

    /**
     * Between two polls of a forwarded stream: the pads' changes go to the PC now; everything else waits for the next [poll]. Whether
     * motion samples wait in [pollMotion]. Pad thread.
     */
    fun pump(): Boolean = initialized && nativePump()

    /** Measures each change's way to the PC for the log ([InputTimingLog]); off costs nothing. */
    fun setInputTiming(on: Boolean) {
        if (initialized) runCatching { nativeSetInputTiming(on) }
    }

    /**
     * Two ints for each change sent since the last call, in µs: the time since the read before the one that found it (the longest it can
     * have waited), and from SDL's stamp of its event to its send. Pad thread.
     */
    fun inputTimings(): IntArray = if (initialized) runCatching { nativeInputTimings() }.getOrDefault(IntArray(0)) else IntArray(0)

    /** A made-up controller for the tests: its SDL instance, -1 where SDL has none. */
    internal fun attachVirtualPad(vendor: Int = 0, product: Int = 0): Int = if (initialized) nativeAttachVirtualPad(vendor, product) else -1
    internal fun gyroRate(instance: Int): Int = nativeGyroRate(instance)
    internal fun setVirtualButton(button: Int, down: Boolean) = nativeSetVirtualButton(button, down)
    /** A finger on the made-up controller [instance]'s touchpad: [type] 0 down, 1 move, 2 up. */
    internal fun touchVirtualPad(instance: Int, type: Int, finger: Int, x: Float, y: Float) = nativeTouchVirtualPad(instance, type, finger, x, y)
    internal fun detachVirtualPad() = nativeDetachVirtualPad()

    /**
     * What SDL's event queue still holds, for the diagnostic log ([SdlQueueWatch]): how many events (at most the first 1000 are looked
     * at), then up to four of their types with how many of each, the most frequent first; {-1} when SDL's event queue is shut down;
     * null without SDL. Nothing is taken off the queue. Pad thread.
     */
    fun queuedEvents(): IntArray? = if (initialized) runCatching { nativeQueuedEvents() }.getOrNull() else null

    /** The SDL library in use ("2.32.70"), for the diagnostic log. */
    fun version(): String = if (libraryLoaded) runCatching { nativeVersion() }.getOrDefault("?") else "?"

    /** The native poll's records (four ints each: kind, instance, two values) as events; [name] is SDL's name of a controller. */
    internal fun decode(records: IntArray, name: (Int) -> String): List<PadEvent> {
        val events = ArrayList<PadEvent>(records.size / 4)
        var i = 0
        while (i + 3 < records.size) {
            val instance = records[i + 1]
            val first = records[i + 2]
            val second = records[i + 3]
            when (records[i]) {
                1 -> events += PadEvent.Button(instance, first, second != 0)
                2 -> events += PadEvent.Stick(instance, first, second)
                3 -> events += PadEvent.Triggers(instance, first, second)
                4 -> events += PadEvent.Added(instance, first, second, name(instance))
                5 -> events += PadEvent.Removed(instance)
                6 -> events += PadEvent.Joystick(instance, first, second ushr 16, second and 0xFFFF)
                7 -> events += PadEvent.Pointer(instance, first, second)
                8 -> events += PadEvent.Wheel(instance, first, second)
                9 -> events += PadEvent.MouseButton(instance, first, second != 0)
                10 -> events += PadEvent.WheelFinger(instance, first, second)
            }
            i += 4
        }
        return events
    }

    fun close() {
        if (initialized) runCatching { nativeClose() }
        initialized = false
        forwarding = false
    }

    /**
     * The PC's rumble for its controller [number] goes to the pads it knows by that number (before a stream numbers the pads: the
     * first one). Low and high motor strengths use SDL's 0–65535 range.
     */
    fun rumble(number: Int, low: Int, high: Int, milliseconds: Int): Boolean =
        initialized && runCatching { nativeRumble(number, low, high, milliseconds) }.getOrDefault(false)
    fun rumbleTriggers(number: Int, left: Int, right: Int, milliseconds: Int): Boolean =
        initialized && runCatching { nativeRumbleTriggers(number, left, right, milliseconds) }.getOrDefault(false)

    /** One open pad as the interface haptics see it: its USB ids (vendor shl 16 or product) and whether SDL can rumble it. */
    data class CuePad(val ids: Int, val rumble: Boolean)

    /** Every open pad, for the interface haptics (LinuxCuePads). */
    fun cuePads(): List<CuePad> {
        val records = if (initialized) runCatching { nativeCuePads() }.getOrDefault(IntArray(0)) else IntArray(0)
        return (0 until records.size / 2).map { CuePad(records[it * 2], records[it * 2 + 1] != 0) }
    }

    /** One step of an interface cue: [low] and [high] (0-65535) for [milliseconds] on every pad SDL can rumble. */
    fun cueRumble(low: Int, high: Int, milliseconds: Int): Boolean =
        initialized && runCatching { nativeCueRumble(low, high, milliseconds) }.getOrDefault(false)

    /**
     * The pad the PC's rumble for controller [number] reaches whose voice coils DELOS can play: a DualSense on USB with its own sound
     * card (Android: a DualSenseController with DualSenseHaptics.device). Its SDL instance, new after a replug; -1 when there is none.
     */
    fun voiceCoilPad(number: Int): Int =
        if (initialized) runCatching { nativeVoiceCoilPad(number) }.getOrDefault(-1) else -1

    /** Whether the pad with voice coils SDL knows as [instance] ([voiceCoilPad]) is still plugged in. */
    fun voiceCoilPadPresent(instance: Int): Boolean =
        initialized && runCatching { nativeVoiceCoilPadPresent(instance) }.getOrDefault(false)

    /** Whether a pad with voice coils is announced to the PC with waveform haptics (LI_CCAP_HAPTICS_PCM): the DualSense USB setting. */
    fun setVoiceCoils(allowed: Boolean) {
        if (initialized) runCatching { nativeSetVoiceCoils(allowed) }
    }

    /** The USB ids (vendor shl 16 or product) of the pads the PC's rumble for controller [number] reaches. */
    fun padIds(number: Int): IntArray =
        if (initialized) runCatching { nativePadIds(number) }.getOrDefault(IntArray(0)) else IntArray(0)

    /**
     * Forwards the pads' full state to Moonlight during an active stream, each under its own controller number as Android's
     * ControllerHandler numbers them: with [multiController] each pad takes the lowest free number on its first input and the pads
     * attached at the start count as present; without it every pad is player 1.
     */
    fun setStreamingForwarding(enabled: Boolean, sessionId: String = "", multiController: Boolean = true) {
        if (!initialized) return
        runCatching { nativeSetStreamingForwarding(enabled, sessionId, multiController) }
        forwarding = enabled
    }

    /**
     * The pads' part of a forwarded stream: [held] while DELOS's stream menu owns them (the PC sees them at rest), [guide] while the
     * pad [guideInstance] (SDL's instance id) has Guide down on the PC (PadMenuButtons: a tap opens the menu and never reaches the PC).
     */
    fun setStreamInput(held: Boolean, controlsHeld: Boolean, guide: Boolean, guideInstance: Int) {
        if (initialized) runCatching { nativeSetStreamInput(held, controlsHeld, guide, guideInstance) }
    }

    /**
     * What two buttons are in this stream: Home a tap or a hold ([homeTaps], a PC: another button used with it makes it Guide at once,
     * [decideHome]), a pad's Share DELOS' screenshot, of which the host hears nothing ([shareTaken]).
     */
    fun setStreamButtons(homeTaps: Boolean, shareTaken: Boolean) {
        if (initialized) runCatching { nativeSetStreamButtons(homeTaps, shareTaken) }
    }

    /** Home of the pad [instance] was held for its time: whether it is Task View now, or was used with something else or let go before. */
    fun decideHome(instance: Int): Boolean = !initialized || runCatching { nativeDecideHome(instance) }.getOrDefault(true)

    /** Whether Home of the pad [instance] was Guide with something else in its newest press. */
    fun homeChorded(instance: Int): Boolean = initialized && runCatching { nativeHomeChorded(instance) }.getOrDefault(false)

    /** [INPUT_CONTROLLER] and [INPUT_MOUSE] of what the pads sent the PC since the last call. */
    fun takeInputUsed(): Int = if (initialized) runCatching { nativeTakeInputUsed() }.getOrDefault(0) else 0

    const val INPUT_CONTROLLER = 1
    const val INPUT_MOUSE = 2

    /** ControllerHandler's mouse emulation of the pad [instance] [on] or off; [scrollStick] is the AnalogStickForScrolling ordinal. */
    fun setMouseEmulation(instance: Int, on: Boolean, scrollStick: Int) {
        if (initialized) runCatching { nativeSetMouseEmulation(instance, on, scrollStick) }
    }

    /** A stream begins to connect: its host has no pads yet and wants no motion. What it asks for from now on holds, also before the pads are forwarded. */
    fun forgetPlayers() {
        if (initialized) runCatching { nativeForgetPlayers() }
    }

    /** The host wants controller [number]'s LI_MOTION_TYPE_* [type] at [rateHz] (0: off): DelosStreamActivity.setMotionEventState. */
    fun setMotionEventState(number: Int, type: Int, rateHz: Int) {
        if (initialized) runCatching { nativeSetMotionEventState(number, type, rateHz) }
    }

    /**
     * Where a PlayStation stream takes the forwarded pads (StreamConnection's controller calls of PsConnection) instead of the PC's
     * moonlight-common-c. Called on the pad thread, inside SDL's poll; the values are the ones the PC would get.
     */
    interface PadSink {
        fun controllerInput(number: Int, activeMask: Int, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int, leftY: Int,
                            rightX: Int, rightY: Int)
        fun controllerArrival(number: Int, activeMask: Int, type: Int, buttons: Int, capabilities: Int)
        fun controllerTouch(number: Int, eventType: Int, pointerId: Int, x: Float, y: Float, pressure: Float)
        fun controllerMotion(number: Int, type: Int, x: Float, y: Float, z: Float)
    }

    /** The forwarded pads go to [sink] (a PlayStation stream; in the tests also a [pc]) from now on, or to the PC again (null). Whether it took. */
    fun setPadSink(sink: PadSink?, pc: Boolean = false): Boolean = initialized && runCatching { nativeSetPadSink(sink, pc) }.getOrDefault(false)

    /**
     * The stream's on-screen controls (ControllerHandler.reportOscState): player 1's buttons, triggers (0–255) and sticks while they
     * show ([on]), fused with the pad that is player 1 and sent at once; player 1 stays in the active mask while they show. Off lets
     * go of what they held. Only a running stream's forwarding sends.
     */
    fun setOscState(on: Boolean, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int, leftY: Int, rightX: Int, rightY: Int) {
        if (initialized) runCatching { nativeSetOscState(on, buttons, leftTrigger, rightTrigger, leftX, leftY, rightX, rightY) }
    }

    /**
     * The on-screen controls of this computer in the stream's settings, [on] and [onlyWithout] a controller: they are player 1 also while a
     * controller that comes or goes changes places with them (ControllerHandler.touchControlsPlay). The stream's end forgets it.
     */
    fun setTouchControls(on: Boolean, onlyWithout: Boolean) {
        if (initialized) runCatching { nativeSetTouchControls(on, onlyWithout) }
    }

    /**
     * The pad settings for the next stream: [motion] ("External gamepad gyroscope": pads announce and forward their gyroscope and
     * accelerometer), [otherPads] ("Gyroscope on other gamepads": also a pad that is not a PlayStation pad, which the PC then shows as
     * one; PadArrival), [touchpadAsMouse] (also a touchpad the PC was told of moves the PC's mouse instead of sending touch contacts;
     * any other pad's touchpad, the Steam Deck's trackpads too, always does), the sticks' dead zone [deadzonePercent] and
     * [flipFaceButtons] ("Swap face buttons") and [batteryReport] (whether the PC receives battery reports).
     */
    fun setPadOptions(prefs: com.limelight.preferences.PreferenceConfiguration) = setPadOptions(
        prefs.gamepadMotionSensors, prefs.gamepadMotionOtherPads, prefs.gamepadTouchpadAsMouse,
        prefs.deadzonePercentage, prefs.flipFaceButtons, prefs.enableBatteryReport)

    fun setPadOptions(motion: Boolean, otherPads: Boolean, touchpadAsMouse: Boolean, deadzonePercent: Int, flipFaceButtons: Boolean, batteryReport: Boolean = true) {
        if (initialized) runCatching { nativeSetPadOptions(motion, otherPads, touchpadAsMouse, deadzonePercent, flipFaceButtons, batteryReport) }
    }

    /**
     * What a pad's own trackpad drives on the PC now, or drove a moment ago ([TRACKPAD_MOUSE], [TRACKPAD_WHEEL] bits): the Steam
     * Deck's right trackpad the mouse, its left one the wheel. Steam's desktop layout turns the same fingers into a mouse too, so the
     * window's own pointer motion and wheel are then a copy. Any thread, no lock.
     */
    fun trackpadOwner(): Int = if (initialized) runCatching { nativeTrackpadOwner() }.getOrDefault(0) else 0

    /** [trackpadOwner]'s bits. */
    const val TRACKPAD_MOUSE = 1
    const val TRACKPAD_WHEEL = 2

    /**
     * The shell's pointer [on] (gamescope's Game Mode, where the window has no visible pointer of its own, and a desktop while DELOS
     * has the focus when Steam started it: [DesktopTrackpadMouse]) or off: while no stream
     * runs, the Steam Deck's trackpads move DELOS's pointer, scroll and click as they drive the PC's mouse in a stream (the right
     * trackpad the pointer, its press the left button; the left trackpad the wheel, its press the right button), as
     * [PadEvent.Pointer], [PadEvent.Wheel] and [PadEvent.MouseButton], and the wheel's finger as [PadEvent.WheelFinger].
     */
    fun setShellPointer(on: Boolean) {
        if (initialized) runCatching { nativeSetShellPointer(on) }
    }

    /** The shell's wheel ticks (the Deck's haptic per notch of its left trackpad) [on], or off while the media viewer pages by the finger. */
    fun setShellWheelTicks(on: Boolean) {
        if (initialized) runCatching { nativeSetShellWheelTicks(on) }
    }

    /** The Steam Deck's accelerometer on for the glass light ([DeckGravity]), or back to what the host wants; pad thread. */
    fun setGlassTilt(on: Boolean) {
        if (initialized) runCatching { nativeSetGlassTilt(on) }
    }

    /** The Steam Deck's newest accelerometer reading (x, y, z in m/s², SDL's axes) while the glass follows the tilt, else null; pad thread. */
    fun glassGravity(): FloatArray? = if (initialized) runCatching { nativeGlassGravity() }.getOrNull() else null

    /** Asks the Steam Deck's controller for raw motion data again (Steam switches it off); pad thread. */
    fun wakeDeckImu() {
        if (initialized) runCatching { nativeWakeDeckImu() }
    }

    /** The motion samples since the last call, six floats each ([PadMotion]); pad thread. */
    fun pollMotion(): FloatArray = if (initialized) runCatching { nativePollMotion() }.getOrDefault(FloatArray(0)) else FloatArray(0)

    /** A motion sample of the pad [instance] for the PC (deg/s or m/s²). */
    fun sendMotion(instance: Int, type: Int, x: Float, y: Float, z: Float) {
        if (initialized) runCatching { nativeSendMotion(instance, type, x, y, z) }
    }

    /** The host's light bar colour for controller [number] (ControllerHandler.handleSetControllerLED). */
    fun setLed(number: Int, r: Int, g: Int, b: Int) {
        if (initialized) runCatching { nativeSetLed(number, r, g, b) }
    }

    /** The host's DualSense adaptive triggers for controller [number] (ControllerHandler.handleSetAdaptiveTriggers). */
    fun setAdaptiveTriggers(number: Int, flags: Int, typeLeft: Int, typeRight: Int, left: ByteArray, right: ByteArray) {
        if (initialized) runCatching { nativeSetAdaptiveTriggers(number, flags, typeLeft, typeRight, left, right) }
    }

    /** The launch's gamepad mask (DelosStreamActivity): a bit for each of [attached] pads, only player 1 without multi-controller. */
    fun attachedGamepadMask(attached: Int, multiController: Boolean): Int =
        if (!multiController) 1 else (0 until minOf(attached, MAX_GAMEPADS)).fold(0) { mask, i -> mask or (1 shl i) }

    /** Moonlight's controller numbers, limited by the bits of its active gamepad mask. */
    const val MAX_GAMEPADS = 16

    internal fun mappingSmoke(): IntArray {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        check(libraryLoaded) { "The bundled/native SDL controller bridge could not be loaded" }
        return nativeMappingSmoke()
    }

    /** The native controller numbering run through a scripted stream (see sdl_controller.cpp); null without the native bridge. */
    internal fun numberingSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeNumberingSmoke() else null
    }

    /** Whether the pad at device [node] is on USB with a sound card behind it, in the sysfs tree [sysRoot]; null without the bridge. */
    internal fun usbAudioBehindSmoke(node: String, sysRoot: String): Boolean? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeUsbAudioBehindSmoke(node, sysRoot) else null
    }

    /** The native arrival rule (PadArrival: type, motion, touchpad) run without devices (see sdl_controller.cpp); null without the bridge. */
    internal fun arrivalSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeArrivalSmoke() else null
    }

    /** The native choice of controllers (the Steam Deck joined to Steam Input's copy of it) run without devices; null without the bridge. */
    internal fun controllerSelectionSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeControllerSelectionSmoke() else null
    }

    /** The native pad rules (touchpad flag, Deck paddles, Start+Select as Guide) run without devices; null without the native bridge. */
    internal fun padRulesSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativePadRulesSmoke() else null
    }

    /** The native trackpad rules (use, mouse and wheel strokes, console contacts, the window's copy, clicks) run without devices; null without the bridge. */
    internal fun trackpadSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeTrackpadSmoke() else null
    }

    /**
     * One recorded touch of trackpad [touchpad] of a pad with [touchpads] through the native trackpad filter: [samples] has six floats a
     * report (ms, 0 down / 1 move / 2 up, finger, x, y, pressure 0..1). The path (every unit sent either way) and end (x, y) until the
     * lift, the presses, and the glide after the lift (x, y, ms); null without the native bridge.
     */
    internal fun trackpadReplay(samples: FloatArray, touchpads: Int, touchpad: Int): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeTrackpadReplay(samples, touchpads, touchpad) else null
    }

    /**
     * Fills SDL's event queue with joystick axis events as a stick in use does, polls once and pushes a D-pad press: the axis events
     * the queue took, SDL's result for the press (1 queued) and the poll's records after it. Null without the native bridge.
     */
    internal fun queueSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeQueueSmoke() else null
    }

    /** [queuedEvents] of 600 user events and two joystick axis events left in SDL's queue (see sdl_controller.cpp); null without the bridge. */
    internal fun queuedEventsSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeQueuedEventsSmoke() else null
    }

    /** The adapter the linker refused stays refused in this process: one attempt, one recorded failure (NativeLoadFailures). */
    @Volatile private var loadFailed = false

    private fun loadNativeLibrary(bundledOnly: Boolean = false): Boolean {
        if (loadFailed) return false
        if (bundledOnly) {
            val library = NativeLibraryBundle.extract("libdelos-sdl-controller.so") ?: return false
            if (!NativeLibraryBundle.loadMoonlightDependency(library)) return false
            return runCatching { System.load(library.toAbsolutePath().toString()); true }.getOrDefault(false)
        }
        val explicit = System.getProperty("delos.sdl.library")?.let(Path::of)
        val candidates = listOfNotNull(
            explicit,
            Path.of("build/native/libdelos-sdl-controller.so"),
            Path.of("linux-desktop/build/native/libdelos-sdl-controller.so"),
        )
        val local = candidates.firstOrNull(Files::isRegularFile)
        val loaded = try {
            val library = local ?: NativeLibraryBundle.extract("libdelos-sdl-controller.so")
            if (library != null) {
                NativeLibraryBundle.loadMoonlightDependency(library) && NativeLibraryBundle.load(library)
            } else {
                System.loadLibrary("delos-sdl-controller")
                true
            }
        } catch (failure: UnsatisfiedLinkError) {
            NativeLoadFailures.record("libdelos-sdl-controller.so", failure)
            false
        } catch (failure: Exception) {
            NativeLoadFailures.record("libdelos-sdl-controller.so", failure)
            false
        }
        loadFailed = !loaded
        return loaded
    }

    private external fun nativeInit(): Boolean
    private external fun nativePoll(): IntArray
    private external fun nativePump(): Boolean
    private external fun nativeSetInputTiming(on: Boolean)
    private external fun nativeInputTimings(): IntArray
    private external fun nativeAttachVirtualPad(vendor: Int, product: Int): Int
    private external fun nativeGyroRate(instance: Int): Int
    private external fun nativeSetVirtualButton(button: Int, down: Boolean)
    private external fun nativeTouchVirtualPad(instance: Int, type: Int, finger: Int, x: Float, y: Float)
    private external fun nativeDetachVirtualPad()
    private external fun nativeSetMotionEventState(number: Int, type: Int, rateHz: Int)
    private external fun nativeSetPadOptions(motion: Boolean, otherPads: Boolean, touchpadAsMouse: Boolean, deadzonePercent: Int, flipFaceButtons: Boolean, batteryReport: Boolean)
    private external fun nativePollMotion(): FloatArray
    private external fun nativeSetGlassTilt(on: Boolean)
    private external fun nativeGlassGravity(): FloatArray?
    private external fun nativeSetTouchControls(on: Boolean, onlyWithout: Boolean)
    private external fun nativeWakeDeckImu()
    private external fun nativeSendMotion(instance: Int, type: Int, x: Float, y: Float, z: Float)
    private external fun nativeSetLed(number: Int, r: Int, g: Int, b: Int)
    private external fun nativeSetAdaptiveTriggers(number: Int, flags: Int, typeLeft: Int, typeRight: Int, left: ByteArray, right: ByteArray)
    private external fun nativeControllerName(instance: Int): String
    private external fun nativeRumble(number: Int, low: Int, high: Int, milliseconds: Int): Boolean
    private external fun nativePadIds(number: Int): IntArray
    private external fun nativeVoiceCoilPad(number: Int): Int
    private external fun nativeVoiceCoilPadPresent(instance: Int): Boolean
    private external fun nativeSetVoiceCoils(allowed: Boolean)
    private external fun nativeUsbAudioBehindSmoke(node: String, sysRoot: String): Boolean
    private external fun nativeRumbleTriggers(number: Int, left: Int, right: Int, milliseconds: Int): Boolean
    private external fun nativeCuePads(): IntArray
    private external fun nativeCueRumble(low: Int, high: Int, milliseconds: Int): Boolean
    private external fun nativeControllerCount(): Int
    private external fun nativeSetStreamingForwarding(enabled: Boolean, sessionId: String, multiController: Boolean)
    private external fun nativeSetStreamButtons(home: Boolean, share: Boolean)
    private external fun nativeDecideHome(instance: Int): Boolean
    private external fun nativeHomeChorded(instance: Int): Boolean
    private external fun nativeTakeInputUsed(): Int
    private external fun nativeSetStreamInput(held: Boolean, controlsHeld: Boolean, guide: Boolean, guideInstance: Int)
    private external fun nativeSetPadSink(sink: PadSink?, pc: Boolean): Boolean
    private external fun nativeForgetPlayers()
    private external fun nativeSetOscState(on: Boolean, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int, leftY: Int, rightX: Int,
                                           rightY: Int)
    private external fun nativeSetMouseEmulation(instance: Int, on: Boolean, scrollStick: Int)
    private external fun nativeMappingSmoke(): IntArray
    private external fun nativeNumberingSmoke(): IntArray
    private external fun nativeControllerSelectionSmoke(): IntArray
    private external fun nativePadRulesSmoke(): IntArray
    private external fun nativeArrivalSmoke(): IntArray
    private external fun nativeTrackpadSmoke(): IntArray
    private external fun nativeTrackpadReplay(samples: FloatArray, touchpads: Int, touchpad: Int): IntArray
    private external fun nativeTrackpadOwner(): Int
    private external fun nativeSetShellPointer(on: Boolean)
    private external fun nativeSetShellWheelTicks(on: Boolean)
    private external fun nativeQueueSmoke(): IntArray?
    private external fun nativeQueuedEvents(): IntArray?
    private external fun nativeQueuedEventsSmoke(): IntArray?
    private external fun nativeVersion(): String
    private external fun nativeClose()
}

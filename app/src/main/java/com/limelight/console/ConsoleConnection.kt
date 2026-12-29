package com.limelight.console

import com.limelight.nvstream.StreamConnection
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.ConsoleStats
import com.limelight.shell.ResultText
import com.limelight.shell.describeConsoleStreamFailure
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText

/**
 * A stream from a game console (PlayStation Remote Play or XBOX), for the stream activity and the stream menu: what a console has beyond
 * [StreamConnection]. Its settings are its own, apart from every PC profile, and the stream menu keeps its changes there.
 */
interface ConsoleConnection : StreamConnection {
    /** This console's settings file. */
    val settings: SharedPreferences

    /** The figures the statistics panel shows for a console stream. */
    fun consoleStats(): ConsoleStats

    /** What the player reads when the start failed at [stage]; [name]: the console's. */
    fun describeFailure(res: ShellText, stage: String, errorCode: Int, name: String, decoderFailed: Boolean): ResultText

    /** What the player reads when the running stream was lost. */
    fun describeEnd(res: ShellText, errorCode: Int): ResultText = describeConsoleStreamFailure(res, null, errorCode)

    /** The name of the page that explains why the stream ended, for a console that has its own (XboxProblem); null: the general result. */
    val problem: String? get() = null

    /** What Try again starts, when that is another than what this stream was started with; null: the same. */
    val again: String? get() = null

    /** Whether leaving the stream quits the game (XBOX's cloud): there is no console that goes on, and none that [rest] could put to sleep. */
    val leavingQuits: Boolean get() = false

    /**
     * Puts the console to sleep. [answer] hears, on any thread, whether the stream is to be left now: the console sleeps as it ends, or already
     * agreed to. False: it did not take the command and the stream goes on.
     */
    fun rest(answer: (leave: Boolean) -> Unit)

    /** Set when the stream goes to the background without the player leaving it: a console that can keep its session does. */
    var parkOnStop: Boolean
        get() = false
        set(@Suppress("UNUSED_PARAMETER") value) {}

    /** Whether the stream is in front; not while another app or a small window of it is. */
    fun setInFront(inFront: Boolean) {}

    /** Whether this console's controller has a clickpad (a PlayStation's). */
    val hasClickpad: Boolean get() = false

    /** Whether the microphone is on for this stream (the setting and the permission). */
    val microphoneAvailable: Boolean get() = false
    /** Whether the console did not take the microphone the settings ask for: it stays unavailable for this stream. */
    val microphoneRefused: Boolean get() = false
    val microphoneMuted: Boolean get() = true
    fun setMicrophoneMuted(muted: Boolean) {}

    /** Whether gyro aiming is on for this stream; [gyroAimMode] null: this console has none. */
    val gyroAimAvailable: Boolean get() = false
    val gyroAimMode: String? get() = null
    fun setGyroAimMode(mode: String) {}
    /** The sensitivity in use (percent), sideways ([horizontal]) or up and down. */
    fun gyroAimSensitivity(horizontal: Boolean): Int = 100
    fun setGyroAimSensitivity(horizontal: Boolean, percent: Int) {}

    // ---- What only a PC has: a console takes none of it ----

    /** The jitter buffer is the point of a console's audio queue, not a backlog: the renderer must play every frame it hands over. */
    override fun getPendingAudioDurationMs(): Int = 0

    override fun getServerAppVersion(): String? = null
    override fun reportsMoonlightPortFailures(): Boolean = false
    override fun supportsRuntimeBitrate(): Boolean = false
    override fun setRuntimeBitrate(bitrateKbps: Int): Int = throw java.io.FileNotFoundException("Console streams keep their bitrate")
    override fun supportsKeyboardAndMouse(): Boolean = false
    override fun sendExecServerCmd(cmdId: Int) {}
    override fun sendMouseMove(deltaX: Short, deltaY: Short) {}
    override fun sendMousePosition(x: Short, y: Short, referenceWidth: Short, referenceHeight: Short) {}
    override fun sendMouseMoveAsMousePosition(deltaX: Short, deltaY: Short, referenceWidth: Short, referenceHeight: Short) {}
    override fun sendMouseButtonDown(mouseButton: Byte) {}
    override fun sendMouseButtonUp(mouseButton: Byte) {}
    override fun sendKeyboardInput(keyMap: Short, keyDirection: Byte, modifier: Byte, flags: Byte) {}
    override fun sendMouseScroll(scrollClicks: Byte) {}
    override fun sendMouseHScroll(scrollClicks: Byte) {}
    override fun sendMouseHighResScroll(scrollAmount: Short) {}
    override fun sendMouseHighResHScroll(scrollAmount: Short) {}
    override fun sendPenEvent(eventType: Byte, toolType: Byte, penButtons: Byte, x: Float, y: Float, pressureOrDistance: Float, contactAreaMajor: Float,
                              contactAreaMinor: Float, rotation: Short, tilt: Byte): Int = MoonBridge.LI_ERR_UNSUPPORTED
    override fun sendUtf8Text(text: String) {}
    override fun sendControllerBatteryEvent(controllerNumber: Byte, batteryState: Byte, batteryPercentage: Byte) {}
}

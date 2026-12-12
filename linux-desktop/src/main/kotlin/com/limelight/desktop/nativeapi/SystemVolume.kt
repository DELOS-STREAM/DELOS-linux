// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.audio.SurroundAuto
import com.limelight.binding.audio.VolumeController
import com.limelight.binding.audio.VolumeRoute
import com.limelight.diag.DiagLog
import com.limelight.shell.settings.DesktopAutoAudio
import java.nio.file.Files
import java.nio.file.Path

/**
 * The system's output for the volume dial (shell-desktop's VolumeController, DELOS-STREAM/DELOS-linux#8): the default sink of
 * PulseAudio, or of PipeWire's pulse server, through libdelos-volume.so (src/native/system_volume.cpp). It reads the sink's volume,
 * mute and output at the start and at every change, and sets them for the volume keys. A library of its own, so a system without
 * libpulse loses the DELOS dial and nothing else: its volume keys stay the desktop's, as they do while no sound server runs.
 */
internal object SystemVolume {
    @Volatile private var handle = 0L
    private var thread: Thread? = null

    /**
     * The default sink's channel count, 0 while none is known: what Auto surround asks the PC for (SurroundAuto), and what the
     * Settings preview of Auto shows (DesktopAutoAudio).
     */
    @Volatile var outputChannels = 0
        private set(value) {
            field = value
            DesktopAutoAudio.reading.value = SurroundAuto.preview(value)
        }

    /** The volume keys' way to the sink, attached while a sink is known. */
    private val control = VolumeController.Control { percent -> handle.takeIf { it != 0L }?.let { setVolume(it, percent) } }

    /** Follows the system's output for the volume dial until [stop]; nothing happens without the library. */
    @Synchronized
    fun start() {
        if (handle != 0L || !load()) return
        val opened = open()
        if (opened == 0L) {
            DiagLog.w(TAG, "No connection to the sound server: the volume keys stay the desktop's") // l10n-ignore
            return
        }
        handle = opened
        thread = Thread({ follow(opened) }, "DELOS volume").apply {
            isDaemon = true
            start()
        }
    }

    /** DELOS is closing: the connection ends. */
    @Synchronized
    fun stop() {
        val closing = handle.takeIf { it != 0L } ?: return
        handle = 0L
        outputChannels = 0
        VolumeController.get().attach(null)
        close(closing)
        val follower = thread
        thread = null
        follower?.join(STOP_MS)
        // A follower still inside the wait would read the freed monitor: it stays (the process is ending)
        if (follower?.isAlive != true) release(closing)
    }

    /** Hands every reading of the sink to the volume scale; the keys reach the sink while one is known. */
    private fun follow(handle: Long) {
        val reading = IntArray(FIELDS)
        var seen = 0L
        var ready = false
        while (true) {
            val sequence = waitReading(handle, seen, WAIT_MS, reading)
            if (sequence < 0) return
            if (sequence == seen) continue
            seen = sequence
            outputChannels = if (reading[READY] != 0) reading[CHANNELS] else 0
            val output = output(reading)
            if ((output != null) != ready) {
                ready = output != null
                VolumeController.get().attach(if (ready) control else null)
                DiagLog.i(TAG, if (ready) "The volume keys change the system's output" else "No sound server: the volume keys are the desktop's") // l10n-ignore
            }
            output?.let(VolumeController.get()::changed)
        }
    }

    /** The output a native reading describes, or null when no default sink is known. */
    internal fun output(reading: IntArray): VolumeController.Output? {
        if (reading[READY] == 0) return null
        return VolumeController.Output(reading[PERCENT], reading[MUTED] != 0,
            route(reading[BUS], reading[PORT_TYPE], reading[PORT_NAMED] != 0))
    }

    /**
     * The dial's output glyph for a sink (Android: VolumeController.glyph of the output's type): Bluetooth for a Bluetooth sink;
     * headphones for a headphone, headset or USB port, a port or device named so, and a USB sound card; else the speaker (built-in,
     * line out, HDMI).
     */
    internal fun route(bus: Int, portType: Int, portNamed: Boolean): VolumeRoute = when {
        bus == BUS_BLUETOOTH || portType == PORT_BLUETOOTH -> VolumeRoute.BLUETOOTH
        portType == PORT_HEADPHONES || portType == PORT_HEADSET || portType == PORT_USB || portNamed || bus == BUS_USB -> VolumeRoute.HEADPHONES
        else -> VolumeRoute.SPEAKER
    }

    @Volatile private var loaded: Boolean? = null

    /** Loads the library once: the build tree's (delos.volume.library, linux-desktop/build/native) or the one bundled in the JAR. */
    @Synchronized
    private fun load(): Boolean {
        loaded?.let { return it }
        val local = listOfNotNull(
            System.getProperty("delos.volume.library")?.let(Path::of),
            Path.of("build/native/libdelos-volume.so"),
            Path.of("linux-desktop/build/native/libdelos-volume.so"),
        ).firstOrNull(Files::isRegularFile)
        val result = try {
            val library = local ?: NativeLibraryBundle.extract("libdelos-volume.so")
            if (library != null) System.load(library.toAbsolutePath().toString()) else System.loadLibrary("delos-volume")
            true
        } catch (failure: UnsatisfiedLinkError) {
            DiagLog.w(TAG, "No volume dial, the volume keys stay the desktop's: ${failure.message}") // l10n-ignore
            false
        }
        loaded = result
        return result
    }

    private const val TAG = "Volume"
    private const val WAIT_MS = 1_000
    private const val STOP_MS = 2_000L

    // The native reading (system_volume.cpp)
    private const val FIELDS = 7
    private const val READY = 0
    private const val PERCENT = 1
    private const val MUTED = 2
    private const val BUS = 3
    private const val PORT_TYPE = 4
    private const val PORT_NAMED = 5
    private const val CHANNELS = 6
    internal const val BUS_BLUETOOTH = 1
    internal const val BUS_USB = 2

    // pa_device_port_type_t
    internal const val PORT_HEADPHONES = 3
    internal const val PORT_HEADSET = 6
    internal const val PORT_USB = 14
    internal const val PORT_BLUETOOTH = 15

    @JvmStatic private external fun open(): Long
    @JvmStatic private external fun waitReading(handle: Long, after: Long, timeoutMs: Int, out: IntArray): Long
    @JvmStatic private external fun setVolume(handle: Long, percent: Int)
    @JvmStatic private external fun close(handle: Long)
    @JvmStatic private external fun release(handle: Long)
}

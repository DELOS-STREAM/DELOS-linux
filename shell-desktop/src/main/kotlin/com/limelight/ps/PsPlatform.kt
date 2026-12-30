package com.limelight.ps

import com.limelight.shell.platform.Context
import java.net.DatagramSocket
import java.net.SocketOption
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.TargetDataLine

/*
 * What the PlayStation stream code needs of the platform, on the desktop (Android: ps/PsPlatform.android.kt). The native parts come
 * from the desktop host ([PsDesktopPlatform]).
 */

/** The desktop host's native parts of a console stream; unset ones are unavailable. */
internal object PsDesktopPlatform {
    /** Loads the library with ps_opus.c's Opus decoder and encoder (DELOS for Linux: its core bridge). */
    @Volatile var loadNative: () -> Unit = { throw UnsatisfiedLinkError("no PlayStation native library on this desktop") }

    /** Opens the voice coils of a DualSense on USB; null when none is there. */
    @Volatile var haptics: ((Context) -> PsHaptics?)? = null
}

internal fun loadPsNative() = PsDesktopPlatform.loadNative()

/**
 * "Don't fragment" on [socket]: the JVM's IP_DONTFRAGMENT socket option (jdk.net.ExtendedSocketOptions, Java 19 and newer). An older
 * runtime has no way to set it on a DatagramSocket and throws: Senkusha then keeps the stream's packet size (PsNetwork.FALLBACK).
 */
internal fun setDontFragment(socket: DatagramSocket) {
    @Suppress("UNCHECKED_CAST")
    val option = Class.forName("jdk.net.ExtendedSocketOptions").getField("IP_DONTFRAGMENT").get(null) as SocketOption<Boolean>
    socket.setOption(option, true)
}

/** A desktop has no runtime permission for its audio devices. */
@Suppress("UNUSED_PARAMETER")
internal fun microphonePermitted(context: Context): Boolean = true

/** The voice coils of a DualSense on USB (#125): one console haptics unit at a time; never blocks. */
internal interface PsHaptics {
    fun play(pcm: ByteArray)
    fun close()
}

internal fun openPsHaptics(context: Context): PsHaptics? = PsDesktopPlatform.haptics?.invoke(context)

/** The device microphone as 16-bit mono PCM ([PsMicrophone]). */
internal interface PsMicInput : AutoCloseable {
    /** Begins to record; false when the device does not. */
    fun start(): Boolean

    /** Ends the recording from any thread: a [read] that waits returns. */
    fun stop()

    /** Reads up to [count] samples into [pcm] from [offset]; blocks until some are there. The samples read, or 0 or less on an error. */
    fun read(pcm: ShortArray, offset: Int, count: Int): Int
}

/**
 * What [open] gives, asked once more after a moment when it fails: the focus that left and came back at once finds a device that only one
 * may hold still with the capture before. Null when that fails too.
 */
internal fun <T : Any> openOrOnceMore(open: () -> T): T? = runCatching(open).getOrNull() ?: run {
    Thread.sleep(BUSY_MS)
    runCatching(open).getOrNull()
}

private const val BUSY_MS = 300L

/**
 * The default recording device through Java Sound at [rate] Hz, 16-bit little-endian mono, buffering at least [minSamples], not recording yet; null when
 * there is none or it is busy.
 */
internal fun openPsMicInput(rate: Int, minSamples: Int): PsMicInput? {
    val format = AudioFormat(rate.toFloat(), 16, 1, true, false)
    val line = openOrOnceMore {
        (AudioSystem.getTargetDataLine(format) as TargetDataLine).apply {
            open(format, minSamples * 2)
        }
    } ?: return null
    return object : PsMicInput {
        private var bytes = ByteArray(0)

        override fun start(): Boolean { line.start(); return line.isOpen }
        override fun stop() { runCatching { line.stop() } }

        override fun read(pcm: ShortArray, offset: Int, count: Int): Int {
            if (bytes.size < count * 2) bytes = ByteArray(count * 2)
            val read = line.read(bytes, 0, count * 2) / 2
            for (i in 0 until read) pcm[offset + i] = ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
            return read
        }

        override fun close() {
            stop()
            line.close()
        }
    }
}

package com.limelight.ps

import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.limelight.binding.audio.DualSenseHaptics
import com.limelight.shell.platform.Context
import java.net.DatagramSocket

/*
 * What the PlayStation stream code needs of the platform. Android's here; DELOS for Linux's in the desktop twin
 * (shell-desktop/src/main/kotlin/com/limelight/ps/PsPlatform.kt).
 */

/** Loads the native library with the Opus decoder and encoder of a console stream (jni/moonlight-core/ps_opus.c). */
internal fun loadPsNative() = System.loadLibrary("moonlight-core")

/** "Don't fragment" (IP_MTU_DISCOVER = IP_PMTUDISC_DO, Linux values 10 and 2) on [socket]; throws when the platform refuses. */
internal fun setDontFragment(socket: DatagramSocket) {
    ParcelFileDescriptor.fromDatagramSocket(socket).use { Os.setsockoptInt(it.fileDescriptor, OsConstants.IPPROTO_IP, 10, 2) }
}

/** Whether DELOS may record audio (the record-audio permission). */
internal fun microphonePermitted(context: Context): Boolean =
    context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** The voice coils of a DualSense on USB (#125): one console haptics unit at a time; never blocks. */
internal interface PsHaptics {
    fun play(pcm: ByteArray)
    fun close()
}

/** The DualSense haptics output, or null when no DualSense audio output with four channels is there. */
internal fun openPsHaptics(context: Context): PsHaptics? = DualSenseHaptics.open(context)?.let { output ->
    object : PsHaptics {
        override fun play(pcm: ByteArray) = output.play(pcm)
        override fun close() = output.close()
    }
}

/** The device microphone as 16-bit mono PCM ([PsMicrophone]). */
internal interface PsMicInput : AutoCloseable {
    /** Begins to record; false when the device does not. */
    fun start(): Boolean

    /** Ends the recording from any thread: a [read] that waits returns. */
    fun stop()

    /** Reads up to [count] samples into [pcm] from [offset]; blocks until some are there. The samples read, or 0 or less on an error. */
    fun read(pcm: ShortArray, offset: Int, count: Int): Int
}

/** The voice source (with the platform's echo cancelling) at [rate] Hz, buffering at least [minSamples], not recording yet; null when it is unavailable. */
@SuppressLint("MissingPermission")
internal fun openPsMicInput(rate: Int, minSamples: Int): PsMicInput? {
    val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val record = runCatching {
        AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(min, minSamples * 2))
    }.getOrNull()
    if (record == null || record.state != AudioRecord.STATE_INITIALIZED) { record?.release(); return null }
    return object : PsMicInput {
        // Another app may hold the microphone, or the system refuse it: then it stays stopped and every read returns at once
        override fun start() = runCatching { record.startRecording() }.isSuccess && record.recordingState == AudioRecord.RECORDSTATE_RECORDING
        override fun stop() { runCatching { record.stop() } }
        override fun read(pcm: ShortArray, offset: Int, count: Int) = record.read(pcm, offset, count)
        override fun close() {
            stop()
            record.release()
        }
    }
}

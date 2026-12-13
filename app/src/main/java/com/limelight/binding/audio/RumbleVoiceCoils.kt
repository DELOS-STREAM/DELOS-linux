package com.limelight.binding.audio

import com.limelight.LimeLog
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where [RumbleVoiceCoils] writes: a wired DualSense's USB audio, [DualSenseHaptics] on Android, its PulseAudio-protocol sink on
 * DELOS for Linux. Never blocks.
 */
fun interface VoiceCoilOutput {
    /** Four-channel 48 kHz rumble synthesis, already interleaved with silent speaker channels. */
    fun playSynthesized(pcm: ShortArray)
}

/** Consumes already shaped and intensity-scaled RumblePlayback motor strengths. */
class RumbleVoiceCoils(private val output: VoiceCoilOutput) {
    private val lock = Object()
    private val waveform = RumbleVoiceCoilWaveform()
    private val buffer = ShortArray(FRAMES * 4)
    private var low = 0
    private var high = 0
    private var closed = false
    private var thread: Thread? = null

    fun setLevels(low: Short, high: Short) = synchronized(lock) {
        if (closed) return@synchronized
        this.low = low.toInt() and 0xffff
        this.high = high.toInt() and 0xffff
        if (thread == null && (this.low != 0 || this.high != 0)) {
            thread = Thread(::run, "RumbleVoiceCoils").also { it.start() }
        }
        lock.notifyAll()
    }

    /** Serializes with writes: once this returns no synthetic samples can reach the track. */
    fun close() = synchronized(lock) {
        closed = true
        low = 0
        high = 0
        lock.notifyAll()
        thread?.let(LockSupport::unpark)
    }

    private fun run() {
        var active = false
        var peak = 0
        var loggedAt = System.nanoTime()
        var nextWriteNs = System.nanoTime()
        try {
            while (true) {
                synchronized(lock) {
                    while (!closed && low == 0 && high == 0 && waveform.silent) {
                        if (active) {
                            LimeLog.info("RumbleVoiceCoils stopped: host silence")
                            active = false
                        }
                        lock.wait()
                        loggedAt = System.nanoTime()
                        peak = 0
                        nextWriteNs = System.nanoTime()
                    }
                    if (closed) return
                    if (!active) {
                        LimeLog.info("RumbleVoiceCoils started: low 80 Hz left, high 160 Hz right")
                        active = true
                    }
                    peak = maxOf(peak, waveform.render(buffer, low, high))
                    output.playSynthesized(buffer)
                    val now = System.nanoTime()
                    if (now - loggedAt >= 10_000_000_000L) {
                        LimeLog.info("RumbleVoiceCoils peak ${peak * 100 / 32767} % over the last 10 s")
                        peak = 0
                        loggedAt = now
                    }
                }
                nextWriteNs = maxOf(nextWriteNs + 5_000_000L, System.nanoTime())
                LockSupport.parkNanos((nextWriteNs - System.nanoTime()).coerceAtLeast(0))
            }
        } finally {
            if (active) LimeLog.info("RumbleVoiceCoils stopped: output closed")
        }
    }

    companion object {
        private const val FRAMES = 240 // 5 ms at 48 kHz; writes never block the rumble callback.

        @JvmStatic
        fun shouldSynthesize(usbDualSense: Boolean, pcStream: Boolean, hapticFeel: Boolean,
                             usbEnabled: Boolean, nativeReceived: Boolean, audioAvailable: Boolean): Boolean =
            usbDualSense && pcStream && hapticFeel && usbEnabled && !nativeReceived && audioAvailable
    }
}

/** Pure, allocation-free, phase-continuous four-channel PCM generator; channels 1–2 are always silent. */
internal class RumbleVoiceCoilWaveform {
    private var leftPhase = 0.0
    private var rightPhase = 0.0
    private var leftLevel = 0.0
    private var rightLevel = 0.0
    val silent: Boolean get() = leftLevel == 0.0 && rightLevel == 0.0

    fun render(out: ShortArray, low: Int, high: Int): Int {
        val leftTarget = low.coerceIn(0, 65535) / 65535.0
        val rightTarget = high.coerceIn(0, 65535) / 65535.0
        var peak = 0
        // Each change ramps over 1 ms (48 samples), including a zero, avoiding discontinuities.
        val leftStep = (leftTarget - leftLevel) / SMOOTH_FRAMES
        val rightStep = (rightTarget - rightLevel) / SMOOTH_FRAMES
        for (frame in 0 until out.size / 4) {
            if (frame < SMOOTH_FRAMES) {
                leftLevel += leftStep
                rightLevel += rightStep
                if (frame == SMOOTH_FRAMES - 1) {
                    leftLevel = leftTarget
                    rightLevel = rightTarget
                }
            }
            val left = (sin(leftPhase) * leftLevel * 32767).roundToInt()
            val right = (sin(rightPhase) * rightLevel * 32767).roundToInt()
            val offset = frame * 4
            out[offset] = 0
            out[offset + 1] = 0
            out[offset + 2] = left.toShort()
            out[offset + 3] = right.toShort()
            peak = maxOf(peak, abs(left), abs(right))
            leftPhase += LEFT_STEP
            rightPhase += RIGHT_STEP
            if (leftPhase >= 2 * PI) leftPhase -= 2 * PI
            if (rightPhase >= 2 * PI) rightPhase -= 2 * PI
        }
        return peak
    }

    private companion object {
        const val SMOOTH_FRAMES = 48
        // Fixed carriers: the strong/low motor excites the left coil at 80 Hz,
        // the weak/high motor excites the right coil at 160 Hz, sampled at 48 kHz.
        const val LEFT_STEP = 2 * PI * 80 / 48000
        const val RIGHT_STEP = 2 * PI * 160 / 48000
    }
}

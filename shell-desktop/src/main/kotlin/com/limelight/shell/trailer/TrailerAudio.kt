package com.limelight.shell.trailer

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** Where a trailer's sound plays: 16-bit interleaved samples in, the count of sample frames the speakers have played out. */
internal interface TrailerAudioSink {
    /** Takes as much of [data] as fits now without waiting; returns the bytes taken (whole sample frames). */
    fun write(data: ByteArray, offset: Int, length: Int): Int

    /** Sample frames taken by [write] since the last [flush] that the speakers have not played yet. */
    fun queuedFrames(): Long

    fun play()

    fun pause()

    /** Drops what is queued (a seek); the sink keeps playing or pausing as before. */
    fun flush()

    fun close()
}

/**
 * The trailer's sound through Java Sound, the desktop shell's audio path (Feedback plays the UI sounds through it too); on Linux
 * that is ALSA's default device, which PipeWire and PulseAudio serve. The line holds [BUFFER_MS] of sound: the volume, applied to
 * the samples before they are written, takes that long to be heard.
 */
internal class JavaSoundSink private constructor(private val format: AudioFormat) : TrailerAudioSink {
    private var line: SourceDataLine = openLine()
    private var written = 0L
    private var playing = false
    private var closed = false
    private val frameSize = format.frameSize

    private fun openLine(): SourceDataLine = AudioSystem.getSourceDataLine(format).apply {
        open(format, (format.sampleRate * BUFFER_MS / 1000).toInt() * format.frameSize)
    }

    @Synchronized
    override fun write(data: ByteArray, offset: Int, length: Int): Int {
        if (closed) return 0
        val n = minOf(length, line.available()) / frameSize * frameSize
        if (n <= 0) return 0
        val taken = line.write(data, offset, n)
        written += taken / frameSize
        return taken
    }

    @Synchronized
    override fun queuedFrames(): Long = if (closed) 0 else (written - line.longFramePosition).coerceAtLeast(0)

    @Synchronized
    override fun play() {
        playing = true
        if (!closed) line.start()
    }

    @Synchronized
    override fun pause() {
        playing = false
        if (!closed) line.stop()
    }

    /** A new line: Java Sound does not say whether a flushed line's frame position counts the dropped frames. */
    @Synchronized
    override fun flush() {
        if (closed) return
        line.close()
        line = openLine()
        written = 0
        if (playing) line.start()
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        line.close()
    }

    companion object {
        /** The sound the line holds ahead of the speakers. */
        const val BUFFER_MS = 200

        /** A line for [rate] Hz, [channels] channels of 16-bit samples; null when the system has none (no sound device). */
        fun open(rate: Int, channels: Int): TrailerAudioSink? = runCatching {
            JavaSoundSink(AudioFormat(rate.toFloat(), 16, channels, true, false))
        }.getOrNull()
    }
}

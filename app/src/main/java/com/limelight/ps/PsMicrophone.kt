package com.limelight.ps

import com.limelight.shell.platform.Process

/** The Opus encoder of the microphone (ps_opus.c): 48 kHz mono, restricted low delay, constant bitrate. */
internal class PsOpusEncoder(sampleRate: Int, bitrate: Int) : AutoCloseable {
    private var handle = create(sampleRate, bitrate).also { if (it == 0L) throw IllegalStateException("opus encoder") }

    /** One frame of [frameSize] samples into [out]; the packet length, or a negative Opus error. */
    fun encode(pcm: ShortArray, frameSize: Int, out: ByteArray): Int = encode(handle, pcm, frameSize, out)

    override fun close() {
        destroy(handle)
        handle = 0
    }

    private companion object {
        init { loadPsNative() }

        @JvmStatic external fun create(sampleRate: Int, bitrate: Int): Long
        @JvmStatic external fun encode(handle: Long, pcm: ShortArray, frameSize: Int, out: ByteArray): Int
        @JvmStatic external fun destroy(handle: Long)
    }
}

/**
 * The device microphone for a console's voice chat (spec 8.5, issue #124; XBOX: XboxMicrophone): frames of [frame] samples of 48 kHz mono from the voice
 * source (with the platform's echo cancelling), 10 ms for a PlayStation, each encoded as an Opus packet and handed to [send]. Only packets of
 * exactly the size the constant bitrate gives go out (a PlayStation drops others than its 40 bytes). The caller holds the record-audio permission.
 */
internal class PsMicrophone(private val frame: Int = FRAME, private val send: (ByteArray) -> Unit) : AutoCloseable {
    @Volatile private var active = true
    @Volatile var muted = false
    private val worker = Thread(::run, "ps-microphone")

    fun start() = worker.start()

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val record = openPsMicInput(RATE, frame * 4)
        if (record == null) { PsLog.w(TAG, "microphone unavailable"); return }
        val encoder = runCatching { PsOpusEncoder(RATE, BITRATE) }.getOrElse { PsLog.w(TAG, "encoder: ${it.message}"); record.close(); return }
        val pcm = ShortArray(frame)
        val packet = ByteArray(256)
        val size = PACKET * frame / FRAME
        try {
            PsLog.i(TAG, "microphone on")
            while (active) {
                var read = 0
                while (read < frame && active) {
                    val n = record.read(pcm, read, frame - read)
                    if (n <= 0) break
                    read += n
                }
                if (read < frame || !active) continue
                if (muted) continue
                val length = encoder.encode(pcm, frame, packet)
                if (length == size) send(packet.copyOf(size))
            }
        } finally {
            record.close()
            encoder.close()
        }
    }

    override fun close() {
        active = false
        runCatching { worker.join(300) }
    }

    companion object {
        private const val TAG = "PsMicrophone"
        private const val RATE = 48_000
        /** 10 ms at 48 kHz. */
        const val FRAME = 480
        private const val BITRATE = 32_000
        /** The only packet size the console takes (8.5). */
        const val PACKET = 40
    }
}

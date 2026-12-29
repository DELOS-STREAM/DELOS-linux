package com.limelight.ps

import com.limelight.shell.platform.Process

/** What turns the microphone's samples into packets ([PsOpusEncoder]). */
internal interface PsMicEncoder : AutoCloseable {
    /** One frame of [frameSize] samples into [out]; the packet length, or a negative error. */
    fun encode(pcm: ShortArray, frameSize: Int, out: ByteArray): Int
}

/** The Opus encoder of the microphone (ps_opus.c): 48 kHz mono, restricted low delay, constant bitrate. */
internal class PsOpusEncoder(sampleRate: Int, bitrate: Int) : PsMicEncoder {
    private var handle = create(sampleRate, bitrate).also { if (it == 0L) throw IllegalStateException("opus encoder") }

    override fun encode(pcm: ShortArray, frameSize: Int, out: ByteArray): Int = encode(handle, pcm, frameSize, out)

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
internal class PsMicrophone(
    private val frame: Int = FRAME, private val open: (rate: Int, minSamples: Int) -> PsMicInput? = ::openPsMicInput,
    private val encoder: () -> PsMicEncoder = { PsOpusEncoder(RATE, BITRATE) },
    /** The microphone could not be opened, or died: nothing comes from it any more. From its own thread, once, and not after [close]. */
    private val failed: () -> Unit = {},
    private val send: (ByteArray) -> Unit,
) : AutoCloseable {
    @Volatile private var active = true
    @Volatile var muted = false
    private val worker = Thread(::run, "ps-microphone")

    fun start() = worker.start()

    /** The open microphone, for [close]; guarded by this. */
    private var input: PsMicInput? = null

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val problem = capture() ?: return
        if (!active) return
        PsLog.w(TAG, problem)
        failed()
    }

    /** Records until [close], and then returns null; else says why nothing comes from the microphone (any more). */
    private fun capture(): String? {
        if (!active) return null
        val record = open(RATE, frame * 4) ?: return "microphone unavailable"
        try {
            // Closed while it opened: it must not record, not even for a moment
            synchronized(this) { if (active) input = record else return null }
            val encoder = runCatching { encoder() }.getOrElse { return "encoder: ${it.message}" }
            encoder.use {
                if (!active) return null
                if (!record.start()) return "microphone does not record"
                PsLog.i(TAG, "microphone on")
                return pass(record, it)
            }
        } finally {
            synchronized(this) { input = null }
            record.close()
        }
    }

    private fun pass(record: PsMicInput, encoder: PsMicEncoder): String? {
        val pcm = ShortArray(frame)
        val packet = ByteArray(256)
        val size = PACKET * frame / FRAME
        while (active) {
            var read = 0
            while (read < frame) {
                val n = record.read(pcm, read, frame - read)
                if (!active) return null
                // It would say so again and again, at once
                if (n <= 0) return "microphone gives nothing ($n)"
                read += n
            }
            if (muted) continue
            val length = encoder.encode(pcm, frame, packet)
            if (length == size && active) send(packet.copyOf(size))
        }
        return null
    }

    /** Ends the recording at once and waits for nothing: the caller may be the interface. The thread gives the recorder back. */
    override fun close() {
        active = false
        synchronized(this) { input?.stop() }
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

/**
 * The microphone of a running stream: captured only while the stream is in front, with the player's own mute over that. [capture] makes the
 * capture, not started yet, and hears when nothing comes from it any more: then it stays off for this stream. Any thread may call.
 */
internal class PsStreamMicrophone(inFront: Boolean, private val capture: (failed: () -> Unit) -> PsMicrophone) : AutoCloseable {
    private var running: PsMicrophone? = null
    private var captures = 0

    /** Whether there is one to mute. */
    @Volatile var available = true
        private set

    @Volatile var muted = false
        set(value) = synchronized(this) {
            field = value
            running?.muted = value
        }

    var inFront = inFront
        set(value) = synchronized(this) {
            field = value
            follow()
        }

    init { synchronized(this) { follow() } }

    private fun follow() {
        val wanted = available && inFront
        if (wanted == (running != null)) return
        if (!wanted) {
            running?.close()
            running = null
            return
        }
        val number = ++captures
        running = capture { died(number) }.also {
            it.muted = muted
            it.start()
        }
    }

    private fun died(number: Int) = synchronized(this) { if (number == captures) close() }

    override fun close() = synchronized(this) {
        available = false
        follow()
    }
}

package com.limelight.console

import com.limelight.binding.audio.AudioCatchUp
import com.limelight.binding.audio.AudioStalls
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.ps.PsOpus
import com.limelight.shell.platform.SystemClock

/**
 * A console's Opus units into the audio [renderer], which it sets up: a jitter buffer keyed by the 16-bit frame index, filled to its start
 * depth ([buffer]: frames before playback starts, and at most) once and then played continuously, one frame per unit on its own thread (the
 * renderer's blocking write paces it). A unit that is late by more than a frame is concealed by Opus when later units are there; only after
 * [GAP_MS] without any unit does the buffer start over. Mono becomes stereo, and the channels can be swapped.
 */
internal class ConsoleAudio(
    private val renderer: AudioRenderer, private val channels: Int, private val rate: Int, private val frameSamples: Int, buffer: Pair<Int, Int>,
    private val swap: Boolean, private val log: (String) -> Unit,
    private val decoder: ConsoleAudioDecoder = PsOpus(rate, channels),
) : AutoCloseable {
    private val frameMs = (frameSamples * 1000L / rate).coerceAtLeast(1)
    // Keyed by the index modulo 2^16 (the console's counter wraps): order is the distance from [next], not the key
    private val queue = HashMap<Int, ByteArray>()
    private val startFrames = buffer.first
    private val maxFrames = buffer.second
    // A network that pauses again and again: what a pause holds back is kept waiting, and finds room when it comes at once
    private val stalls = AudioStalls()
    private var roomFrames = maxFrames
    private var next = -1
    private var lastUnitMs = 0L
    // For the log, per 10 s: concealed frames and restarts of the buffer
    private var concealed = 0
    private var restarts = 0
    // Missing units jumped over to reach the first one the buffer holds
    private var skipped = 0
    // Lost units that a later packet's copy replaced in time
    private var repaired = 0
    private var statsAtMs = 0L
    // After a stall the queue stays deeper than chosen: brought back to the chosen start depth
    private val catchUp = AudioCatchUp((startFrames * frameMs).toFloat(), rate, 2)
    @Volatile private var active = true
    private val worker = Thread(::run, "console-audio")

    init {
        if (renderer.setup(MoonBridge.AUDIO_CONFIGURATION_STEREO, rate, frameSamples) != 0) throw IllegalStateException("audio renderer setup")
        renderer.start()
    }

    fun start() {
        worker.priority = Thread.MAX_PRIORITY
        worker.start()
    }

    private fun distance(index: Int) = (index - next) and 0xFFFF

    fun offer(packet: ByteArray, frameIndex: Int) {
        val index = frameIndex and 0xFFFF
        val now = SystemClock.uptimeMillis()
        synchronized(queue) {
            if (stalls.packet(now)) log(if (stalls.reserveMs > 0) "audio: the network pauses again and again, ${stalls.reserveMs} ms are kept waiting" else "audio: the network is steady again")
            // Behind the frame being played: too late. It does not count as sound: units numbered anew behind the played ones would
            // otherwise keep the buffer from starting over, silent until their numbers have caught up (minutes)
            if (next >= 0 && distance(index) > 0x8000) return
            lastUnitMs = now
            queue.putIfAbsent(index, packet)
            val wanted = if (stalls.reserveMs > 0) maxOf(maxFrames, ((stalls.reserveMs + AudioStalls.BURST_MS + frameMs - 1) / frameMs).toInt()) else maxFrames
            // Less room only once the catch-up has taken the sound out: nothing is cut off
            if (wanted > roomFrames || queue.size <= wanted) roomFrames = wanted
            // Too deep (the console's clock runs ahead): the oldest units go
            while (queue.size > roomFrames) {
                val oldest = if (next >= 0) queue.keys.minByOrNull(::distance)!! else ConsoleAudioOrder.oldest(queue.keys)
                queue.remove(oldest)
                if (next >= 0 && oldest == next) next = (next + 1) and 0xFFFF
            }
            (queue as Object).notifyAll()
        }
    }

    /** A copy of an earlier unit: taken only for a unit that is missing and still to be played (ConsoleAudioOrder.wantsRepeat). */
    fun offerRepeat(packet: ByteArray, frameIndex: Int) {
        val index = frameIndex and 0xFFFF
        synchronized(queue) {
            if (!ConsoleAudioOrder.wantsRepeat(next, index, queue.keys, roomFrames)) return
            queue[index] = packet
            repaired++
            (queue as Object).notifyAll()
        }
    }

    private fun run() {
        val decoded = ShortArray(frameSamples * channels)
        val stereo = ShortArray(frameSamples * 2)
        var ranDry = false
        while (active) {
            val packet: ByteArray?
            val waitingMs: Long
            synchronized(queue) {
                if (next < 0) {
                    while (active && queue.size < startFrames) (queue as Object).wait(50)
                    if (!active) return
                    // The oldest unit: the one the others are furthest ahead of
                    next = ConsoleAudioOrder.oldest(queue.keys)
                }
                // The next unit may be a little late: wait up to one frame
                if (!queue.containsKey(next)) (queue as Object).wait(frameMs)
                if (!queue.containsKey(next) && queue.isEmpty()) {
                    ranDry = true
                    // Nothing at all: a short hiccup is waited out frame by frame, a real gap starts the buffer over
                    if (SystemClock.uptimeMillis() - lastUnitMs > GAP_MS) { next = -1; restarts++ }
                    continue
                }
                // More than one unit missing in front of the buffer: play on from the first unit there is. Concealing the
                // gap frame by frame never caught up: the console sends as fast as this plays, and the full buffer dropped its
                // oldest units before [next] reached them, so a stall (a busy audio device, a burst of loss) left the stream
                // silent for many seconds after a burst of Opus noise (owner, 2026-11-23: 1000 frames concealed in 10 s)
                if (!queue.containsKey(next)) {
                    val first = ConsoleAudioOrder.afterGap(next, queue.keys)
                    if (first != next) { skipped += distance(first); next = first }
                }
                packet = queue.remove(next)
                if (packet == null) concealed++
                next = (next + 1) and 0xFFFF
                waitingMs = queue.size * frameMs
                catchUp.keepMs = maxOf(startFrames * frameMs, stalls.reserveMs.toLong()).toFloat()
            }
            val samples = decoder.decode(packet, decoded, frameSamples)
            if (samples > 0) {
                for (i in 0 until samples) {
                    val l = decoded[i * channels]
                    val r = if (channels > 1) decoded[i * channels + 1] else l
                    stereo[i * 2] = if (swap) r else l
                    stereo[i * 2 + 1] = if (swap) l else r
                }
                val whole = if (samples == frameSamples) stereo else stereo.copyOf(samples * 2)
                renderer.playDecodedAudio(catchUp.play(whole, waitingMs.toFloat(), ranDry, SystemClock.uptimeMillis()))
                ranDry = false
                catchUp.takeFinishedMs().let { if (it > 0) log("audio: caught up $it ms that a stall had left waiting") }
            }
            logStats()
        }
    }

    private fun logStats() {
        val now = SystemClock.uptimeMillis()
        if (statsAtMs == 0L) statsAtMs = now
        if (now - statsAtMs < 10_000) return
        if (concealed > 0 || restarts > 0 || skipped > 0 || repaired > 0) log("audio 10 s: $concealed frames concealed, $repaired repaired from copies, $skipped skipped, $restarts restarts, depth ${synchronized(queue) { queue.size }}")
        concealed = 0; repaired = 0; restarts = 0; skipped = 0; statsAtMs = now
    }

    override fun close() {
        active = false
        synchronized(queue) { (queue as Object).notifyAll() }
        runCatching { worker.join(300) }
        decoder.close()
    }

    private companion object {
        /** This long without any unit is a real gap, after which the jitter buffer fills to its start depth again. */
        const val GAP_MS = 200L
    }
}

/** Turns a console's audio units into sound; one thread per instance. */
interface ConsoleAudioDecoder : AutoCloseable {
    /** Decodes [packet] (null: conceal a loss) into [pcm], interleaved, [frameSize] samples per channel; returns the samples per channel. */
    fun decode(packet: ByteArray?, pcm: ShortArray, frameSize: Int): Int
}

/** Pure jitter-buffer decisions on the console's wrapping 16-bit audio counter. */
internal object ConsoleAudioOrder {
    fun oldest(indices: Set<Int>): Int =
        indices.minByOrNull { k -> indices.maxOf { (it - k) and 0xFFFF } }!!

    /** One missing unit uses PLC; a longer gap skips forward instead of building playback latency. */
    fun afterGap(next: Int, indices: Set<Int>): Int {
        val first = indices.minByOrNull { (it - next) and 0xFFFF }!!
        return if (((first - next) and 0xFFFF) > 1) first else next
    }

    /**
     * Whether a repeated unit [index] fills a hole: playback runs ([next] is 0 or more), it is not played yet and not [queued], and
     * the buffer has room. Before playback starts a copy would fill the start depth with older sound and keep the stream late.
     */
    fun wantsRepeat(next: Int, index: Int, queued: Set<Int>, maxFrames: Int): Boolean =
        next >= 0 && ((index - next) and 0xFFFF) < 0x8000 && index !in queued && queued.size < maxFrames
}

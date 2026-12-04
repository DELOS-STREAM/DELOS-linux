package com.limelight.shell.trailer

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * The desktop's player of one Steam trailer, in the terms of the Media3 ExoPlayer that plays it on Android
 * (OverviewNativeVideo.android.kt): [prepare], [playWhenReady], [state], [durationUs], [bufferedUs], [positionUs], [seekTo],
 * [volume], [release]. The host's [TrailerSource] demuxes and decodes; three threads of the engine feed it: the demuxer reads
 * ahead as Media3's default load control does ([TrailerLoad]), the video thread turns pictures into Skia images ahead of the
 * screen, the sound thread writes the sound to [TrailerAudioSink]. The UI thread asks [render] for the picture of the moment on
 * every frame; that also moves the state on (buffering, ready, ended) and starts and stops the clock, which follows the sound.
 *
 * [inputs] names what to open (one quality of the trailer, [TrailerVariants.inputs]); the demuxer thread asks it, so it may read
 * the network. [listener] hears from the worker threads.
 */
internal class TrailerEngine(
    private val inputs: () -> List<String>,
    private val open: (List<String>) -> TrailerSource,
    private val listener: Listener,
    private val sinks: (Int, Int) -> TrailerAudioSink? = JavaSoundSink::open,
    private val nanos: () -> Long = System::nanoTime,
) {
    interface Listener {
        /** The trailer is open: its size and length are known. */
        fun onInfo(info: TrailerInfo)

        /** The trailer cannot be played (it did not open, a read or a decode failed); the engine has stopped. */
        fun onError(cause: Throwable)
    }

    /** Player.STATE_IDLE, STATE_BUFFERING, STATE_READY, STATE_ENDED. */
    enum class State { IDLE, BUFFERING, READY, ENDED }

    private class Queued(val handle: Long, val ptsUs: Long)

    private class Frame(val image: Image, val ptsUs: Long)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val clock = TrailerClock()

    // Everything below is guarded by [lock]
    private var source: TrailerSource? = null
    private var info: TrailerInfo? = null
    private var sink: TrailerAudioSink? = null
    private var stopped = false
    private var generation = 0
    private var pendingSeekUs: Long? = null
    private var targetUs = 0L
    private val videoPackets = ArrayDeque<Queued>()
    private val audioPackets = ArrayDeque<Queued>()
    private var demuxedVideoUs = 0L
    private var demuxedAudioUs = 0L
    private var demuxEnded = false
    private val frames = ArrayDeque<Frame>()
    private var videoEnded = false
    private var audioEnded = false
    private var audioEndUs = 0L
    private var rebuffering = false
    private var firstFrame = true
    private var lastFrameUs = 0L
    private var demuxer: Thread? = null

    var state = State.IDLE
        get() = lock.withLock { field }
        private set

    var playWhenReady = false
        get() = lock.withLock { field }
        set(value) = lock.withLock { field = value }

    /** The sound's level, 0–1, applied to the samples. */
    @Volatile
    var volume = 1f

    /** The trailer's length; 0 until it is open or when it does not say. */
    val durationUs: Long get() = lock.withLock { info?.durationUs ?: 0L }

    /** How far the demuxer has read: the end of the shorter of the video and the sound. */
    val bufferedUs: Long get() = lock.withLock { bufferedLocked() }

    fun positionUs(): Long = lock.withLock { clock.positionUs(nanos()) }

    /** Opens the trailer and starts reading it; the state is BUFFERING until enough lies ahead. */
    fun prepare() = lock.withLock {
        if (demuxer != null || stopped) return
        state = State.BUFFERING
        demuxer = Thread(::demuxLoop, "trailer-demux").apply { isDaemon = true; start() }
    }

    /** Jumps to [us]: ExoPlayer's seekTo, BUFFERING until the picture there is decoded. */
    fun seekTo(us: Long) = lock.withLock {
        if (stopped) return
        val target = us.coerceAtLeast(0)
        val now = nanos()
        generation++
        pendingSeekUs = target
        // Dropped here, not by the demuxer: a decoder thread must never take a packet from before the seek
        dropPacketsLocked()
        demuxedVideoUs = target
        demuxedAudioUs = target
        demuxEnded = false
        targetUs = target
        frames.forEach { it.image.close() }
        frames.clear()
        videoEnded = false
        audioEnded = false
        audioEndUs = target
        firstFrame = true
        rebuffering = false
        if (state != State.IDLE) state = State.BUFFERING
        if (clock.running) {
            clock.stop(now)
            sink?.pause()
        }
        clock.reset(target, now)
        changed.signalAll()
    }

    /**
     * The UI thread's call on every frame: moves the state on and returns the picture to show now if it is a new one (the
     * caller owns it and closes the one it replaces), else null.
     */
    fun render(): Image? = lock.withLock {
        if (stopped || state == State.IDLE) return null
        val now = nanos()
        val audio = sink
        if (audio != null && clock.running) {
            val queued = audio.queuedFrames()
            val rate = info?.audioRate ?: 0
            if (queued > 0 && rate > 0) clock.follow(audioEndUs - queued * 1_000_000L / rate, now)
        }
        val position = clock.positionUs(now)
        when (state) {
            State.BUFFERING -> {
                val ready = frames.isNotEmpty() || videoEnded
                if (ready && TrailerLoad.canPlay(bufferedLocked(), position, demuxEnded, rebuffering)) {
                    state = State.READY
                    rebuffering = false
                }
            }
            State.READY -> when {
                // The sound is over once the clock, which follows it, has passed its end (a line may never report its last frames)
                videoEnded && frames.isEmpty() && (audio == null || audioEnded && position >= audioEndUs - TrailerClock.SYNC_TOLERANCE_US) ->
                    state = State.ENDED
                // The pictures ran dry while playing: Media3 rebuffers, and then wants more ahead before it plays on
                clock.running && frames.isEmpty() && !videoEnded && position > lastFrameUs + REBUFFER_GRACE_US -> {
                    state = State.BUFFERING
                    rebuffering = true
                }
                else -> Unit
            }
            else -> Unit
        }
        val run = playWhenReady && state == State.READY
        if (run && !clock.running) {
            clock.start(now)
            audio?.play()
        } else if (!run && clock.running) {
            clock.stop(now)
            audio?.pause()
        }
        var pick: Frame? = null
        while (frames.isNotEmpty() && (firstFrame || frames.first().ptsUs <= position)) {
            pick?.image?.close()
            pick = frames.removeFirst()
            if (firstFrame) {
                firstFrame = false
                break
            }
        }
        if (pick != null) {
            lastFrameUs = pick.ptsUs
            changed.signalAll()
        }
        pick?.image
    }

    /** Whether [render] has work on the next frame: the clock runs or the state or the picture may change. */
    fun wantsFrames(): Boolean = lock.withLock {
        !stopped && state != State.IDLE && (clock.running || state == State.BUFFERING || firstFrame || playWhenReady && state == State.READY)
    }

    /** Stops everything; the demuxer thread lets go of the source and the decoded pictures once the other threads are done. */
    fun release() {
        val current = lock.withLock {
            if (stopped) return
            stopped = true
            state = State.IDLE
            // Silent at once, not when the demuxer thread closes the sink after the others are done
            sink?.pause()
            changed.signalAll()
            source
        }
        current?.abort()
    }

    private fun bufferedLocked(): Long {
        val i = info ?: return 0L
        if (demuxEnded) return maxOf(i.durationUs, demuxedVideoUs, demuxedAudioUs)
        return if (i.audioRate > 0) minOf(demuxedVideoUs, demuxedAudioUs) else demuxedVideoUs
    }

    private fun demuxLoop() {
        var video: Thread? = null
        var audio: Thread? = null
        try {
            val opened = open(inputs())
            val audioSink = if (opened.info.audioRate > 0 && opened.info.audioChannels > 0) {
                sinks(opened.info.audioRate, opened.info.audioChannels)
            } else null
            val accepted = lock.withLock {
                if (stopped) false
                else {
                    source = opened
                    info = opened.info
                    sink = audioSink
                    true
                }
            }
            if (!accepted) {
                audioSink?.close()
                opened.close()
                return
            }
            listener.onInfo(opened.info)
            video = Thread({ decodeLoop(opened, true) }, "trailer-video").apply { isDaemon = true; start() }
            if (opened.info.audioRate > 0) audio = Thread({ decodeLoop(opened, false) }, "trailer-audio").apply { isDaemon = true; start() }
            readLoop(opened)
        } catch (failure: Throwable) {
            val report = lock.withLock { !stopped.also { stopped = true; changed.signalAll() } }
            lock.withLock { source }?.abort()
            if (report) listener.onError(failure)
        } finally {
            lock.withLock {
                stopped = true
                changed.signalAll()
            }
            video?.join()
            audio?.join()
            lock.withLock {
                val held = source
                dropPacketsLocked()
                frames.forEach { it.image.close() }
                frames.clear()
                sink?.close()
                sink = null
                source = null
                held
            }?.close()
        }
    }

    private fun readLoop(source: TrailerSource) {
        val packet = TrailerPacket()
        while (true) {
            val seekUs: Long?
            val gen: Int
            lock.withLock {
                while (!stopped && pendingSeekUs == null &&
                    (demuxEnded || !TrailerLoad.shouldLoad(bufferedLocked(), clock.positionUs(nanos())))
                ) changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
                if (stopped) return
                seekUs = pendingSeekUs
                gen = generation
                if (seekUs != null) pendingSeekUs = null
            }
            if (seekUs != null) {
                source.seek(seekUs)
                continue
            }
            val more = source.read(packet)
            lock.withLock {
                when {
                    gen != generation || stopped -> if (more) source.free(packet.handle)
                    !more -> {
                        demuxEnded = true
                        videoPackets.addLast(Queued(0L, Long.MAX_VALUE))
                        audioPackets.addLast(Queued(0L, Long.MAX_VALUE))
                    }
                    packet.video -> {
                        videoPackets.addLast(Queued(packet.handle, packet.ptsUs))
                        demuxedVideoUs = maxOf(demuxedVideoUs, packet.ptsUs)
                    }
                    else -> {
                        audioPackets.addLast(Queued(packet.handle, packet.ptsUs))
                        demuxedAudioUs = maxOf(demuxedAudioUs, packet.ptsUs)
                    }
                }
                changed.signalAll()
            }
        }
    }

    /** Frees the packets read and not yet decoded (a seek, the end). */
    private fun dropPacketsLocked() {
        val held = source
        (videoPackets + audioPackets).forEach { if (it.handle != 0L) held?.free(it.handle) }
        videoPackets.clear()
        audioPackets.clear()
    }

    /** The next packet of [gen] for the video ([video]) or the sound; 0 at the end of the input; null when [gen] is over. */
    private fun take(video: Boolean, gen: Int): Long? = lock.withLock {
        val queue = if (video) videoPackets else audioPackets
        while (!stopped && gen == generation && queue.isEmpty()) changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
        if (stopped || gen != generation) null else queue.removeFirst().handle
    }

    private fun decodeLoop(source: TrailerSource, video: Boolean) {
        var gen = -1
        val info = source.info
        val scratch = if (video) Bitmap().apply {
            check(allocPixels(ImageInfo(info.width, info.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE))) { "No memory for a trailer picture" }
        } else null
        val samples = if (video) null else ByteArray(TrailerSource.MAX_AUDIO_BYTES)
        val frameBytes = 2 * info.audioChannels
        try {
            while (true) {
                val current = lock.withLock { if (stopped) return else generation }
                if (current != gen) {
                    if (video) source.flushVideo() else source.flushAudio()
                    if (!video && gen >= 0) lock.withLock { sink }?.flush()
                    gen = current
                }
                val pts = if (video) source.receiveVideo() else source.receiveAudio()
                when (pts) {
                    TrailerSource.END -> lock.withLock {
                        if (gen == generation) {
                            if (video) videoEnded = true else audioEnded = true
                            changed.signalAll()
                        }
                        while (!stopped && gen == generation) changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
                    }
                    TrailerSource.NEED_INPUT -> {
                        val handle = take(video, gen) ?: continue
                        if (video) source.sendVideo(handle) else source.sendAudio(handle)
                    }
                    else -> if (video) {
                        if (pts >= lock.withLock { targetUs }) present(source, checkNotNull(scratch), pts, gen)
                    } else {
                        play(checkNotNull(samples), source.copyAudio(samples), frameBytes, pts, gen)
                    }
                }
            }
        } catch (failure: Throwable) {
            val report = lock.withLock { !stopped.also { stopped = true; changed.signalAll() } }
            source.abort()
            if (report) listener.onError(failure)
        } finally {
            scratch?.close()
        }
    }

    /** Turns the decoded picture at [pts] into an image and queues it for [render], waiting while [FRAME_QUEUE] are ahead. */
    private fun present(source: TrailerSource, scratch: Bitmap, pts: Long, gen: Int) {
        val pixels = checkNotNull(scratch.peekPixels()) { "The trailer picture has no pixels" }
        try {
            source.copyVideo(pixels.addr, scratch.rowBytes)
        } finally {
            pixels.close()
        }
        scratch.notifyPixelsChanged()
        // A copy: the image stays as it is while the scratch takes the next picture
        val image = Image.makeFromBitmap(scratch)
        lock.withLock {
            while (!stopped && gen == generation && frames.size >= FRAME_QUEUE) changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
            if (stopped || gen != generation) image.close()
            else {
                frames.addLast(Frame(image, pts))
                changed.signalAll()
            }
        }
    }

    /** Writes [length] bytes of sound at [pts] to the sink at the volume, cutting what lies before the seek's target. */
    private fun play(samples: ByteArray, length: Int, frameBytes: Int, pts: Long, gen: Int) {
        val (audio, rate, from) = lock.withLock { Triple(sink, info?.audioRate ?: 0, targetUs) }
        if (audio == null || rate <= 0 || length <= 0) return
        val skip = TrailerLoad.framesBefore(pts, from, rate).toLong() * frameBytes
        if (skip >= length) return
        var offset = skip.toInt()
        val level = volume
        if (level < 1f) scale(samples, offset, length, level)
        val endUs = pts + (length / frameBytes) * 1_000_000L / rate
        while (offset < length) {
            val taken = audio.write(samples, offset, length - offset)
            offset += taken
            val stop = lock.withLock {
                if (taken > 0 && gen == generation) audioEndUs = endUs - (length - offset) / frameBytes * 1_000_000L / rate
                stopped || gen != generation
            }
            if (stop) return
            if (taken == 0) Thread.sleep(AUDIO_POLL_MS)
        }
    }

    private companion object {
        /** Decoded pictures kept ready ahead of the screen (MediaCodec's output queue holds a few too). */
        const val FRAME_QUEUE = 4

        /** The clock may pass the last picture by this much before the trailer counts as run dry (a late decode is no stall). */
        const val REBUFFER_GRACE_US = 200_000L

        /** How long a waiting thread sleeps before it looks again (a seek, the release). */
        const val WAIT_MS = 50L

        /** How long the sound thread waits for room in a full sink. */
        const val AUDIO_POLL_MS = 10L

        /** Scales 16-bit little-endian samples in place. */
        fun scale(data: ByteArray, from: Int, to: Int, level: Float) {
            var i = from
            while (i + 1 < to) {
                val sample = (data[i].toInt() and 0xff) or (data[i + 1].toInt() shl 8)
                val scaled = (sample * level).toInt()
                data[i] = scaled.toByte()
                data[i + 1] = (scaled shr 8).toByte()
                i += 2
            }
        }
    }
}

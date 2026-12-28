package com.limelight.shell.settings

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The codecs a MediaCodec stream uses, in the order a PC picks among those it is offered (delos-common-c, RtspConnection.c). */
enum class VideoCodec(val label: String) { AV1("AV1"), HEVC("HEVC"), H264("H.264") }

/** What a decoder has to run: always landscape, as a decoder's work does not depend on the picture's orientation. */
data class VideoMode(val codec: VideoCodec, val tenBit: Boolean, val width: Int, val height: Int, val fps: Int) {
    /** Whether a decoder that runs [other] runs this one too: nothing in it is larger, faster or deeper. */
    fun within(other: VideoMode): Boolean =
        codec == other.codec && (!tenBit || other.tenBit) && width <= other.width && height <= other.height && fps <= other.fps

    fun key(): String = "${codec.name}|${if (tenBit) 10 else 8}|${width}x$height@$fps"

    companion object {
        fun of(codec: VideoCodec, tenBit: Boolean, width: Int, height: Int, fps: Float) =
            VideoMode(codec, tenBit, max(width, height), min(width, height), fps.roundToInt())

        private val KEY = Regex("(\\w+)\\|(8|10)\\|(\\d+)x(\\d+)@(\\d+)")

        fun parse(key: String): VideoMode? = KEY.matchEntire(key)?.destructured?.let { (codec, bits, width, height, fps) ->
            VideoCodec.entries.firstOrNull { it.name == codec }?.let { VideoMode(it, bits == "10", width.toInt(), height.toInt(), fps.toInt()) }
        }
    }
}

/**
 * The decoder a stream uses for [codec], with what it says of itself. [tenBit]: it lists the HDR10 profile the stream asks for.
 * [automatic]: Automatic uses it without a reason (an HEVC decoder off the whitelist is used only when H.264 cannot do it).
 * [covers]: its performance points hold the mode; null when it reports none. [measuredFps]: the highest frame rate the maker
 * measured near this size, null when unknown.
 */
class VideoDecoder(
    val name: String,
    val codec: VideoCodec,
    val tenBit: Boolean,
    val automatic: Boolean = true,
    val measuredFps: (VideoMode) -> Float? = { null },
    val covers: (VideoMode) -> Boolean?,
)

/** What is known of a mode on this device. Only [CANNOT] is not offered. */
enum class Decoding { WORKS, UNKNOWN, CANNOT }

/** The trials and stream starts of one mode: whether it ever [started], how often in a row it was refused since, and when it was last tried. */
data class TrialRecord(val started: Boolean, val refusals: Int, val at: Long)

/** What a stream asks for: [codec] null is Automatic. [allowed]: the codecs the host can send. */
data class VideoRequest(
    val codec: VideoCodec?, val hdr: Boolean, val width: Int, val height: Int, val fps: Float,
    val allowed: Set<VideoCodec> = VideoCodec.entries.toSet(),
) {
    companion object {
        /** The request of the settings [values] on a display that shows HDR or not; null for PyroWave, which no MediaCodec decodes. */
        fun of(values: Map<String, *>, hdrDisplay: Boolean): VideoRequest? {
            val (width, height) = size(values["list_resolution"] as? String ?: "1280x720") ?: return null
            val codec = when (values["video_format"]) {
                "pyrowave" -> return null
                "forceav1" -> VideoCodec.AV1
                "forceh265" -> VideoCodec.HEVC
                "neverh265" -> VideoCodec.H264
                else -> null
            }
            return VideoRequest(codec, hdrDisplay && values["checkbox_enable_hdr"] == true, width, height,
                (values["list_fps"] as? String)?.toFloatOrNull() ?: 60f)
        }

        fun size(value: String): Pair<Int, Int>? =
            value.split('x').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 && it.all { side -> side > 0 } }?.let { (w, h) -> w to h }
    }
}

/** A mode a stream can start with instead of the one asked for. */
data class VideoChoice(val codec: VideoCodec, val hdr: Boolean, val width: Int, val height: Int, val fps: Float)

/**
 * What this device's video decoders run: the one source for Settings and for the start of a stream (docs/DECODER_ERRATA.md, "What DELOS
 * offers"). A decoder's own figures only ever prove that a mode works, because makers report less than their chips do; only a real
 * trial ([TrialRecord]) proves that it does not. A mode nobody tried is [Decoding.UNKNOWN] and stays offered.
 */
class DecoderLimits(decoders: List<VideoDecoder>, private val records: Map<VideoMode, TrialRecord>) {
    private val decoders = decoders.associateBy { it.codec }
    private val verdicts = ConcurrentHashMap<VideoMode, Decoding>()

    fun verdict(mode: VideoMode): Decoding = verdicts.getOrPut(mode) { judge(mode) }

    private fun judge(mode: VideoMode): Decoding {
        // A platform without a decoder list (DELOS for Linux) knows nothing and hides nothing
        if (decoders.isEmpty()) return Decoding.UNKNOWN
        val decoder = decoders[mode.codec] ?: return Decoding.CANNOT
        if (impossible(decoder, mode) || refusedBy(mode) != null) return Decoding.CANNOT
        if (decoder.covers(mode) == true) return Decoding.WORKS
        // A start proves that the decoder takes the mode, not that it is fast enough: a slower measurement leaves it open
        val fastEnough = decoder.measuredFps(mode)?.let { it >= mode.fps } ?: true
        return if (startedAt(mode) != null && fastEnough) Decoding.WORKS else Decoding.UNKNOWN
    }

    /** What the stream itself never asks this decoder for: HDR without the profile, H.264 above 4096 pixels. */
    private fun impossible(decoder: VideoDecoder, mode: VideoMode) =
        mode.tenBit && !decoder.tenBit || mode.codec == VideoCodec.H264 && mode.width > H264_MAX_SIDE

    /** The latest successful start of [mode] or of a larger one; null without one. */
    private fun startedAt(mode: VideoMode): Long? =
        records.filter { (tried, record) -> record.started && record.refusals == 0 && mode.within(tried) }.maxOfOrNull { it.value.at }

    /** The refused mode that rules out [mode]: itself or a smaller one, unless [mode] started later. */
    private fun refusedBy(mode: VideoMode): VideoMode? {
        val started = startedAt(mode)
        return records.entries.firstOrNull { (tried, record) ->
            tried.within(mode) && refused(tried, record) && (started == null || started < record.at)
        }?.key
    }

    /** One refusal rules a mode out, but against earlier proof (it started, or the decoder reports it) it may be a shortage: two do. */
    private fun refused(mode: VideoMode, record: TrialRecord): Boolean =
        record.refusals >= if (record.started || decoders[mode.codec]?.covers?.invoke(mode) == true) 2 else 1

    /** The same limits when [mode] was refused just now, whatever was known before. */
    fun without(mode: VideoMode): DecoderLimits =
        DecoderLimits(decoders.values.toList(), records + (mode to TrialRecord(false, 2, Long.MAX_VALUE)))

    // ── Settings ──

    private fun tenBit(codec: VideoCodec) = decoders[codec]?.tenBit == true

    /** The modes [request] may run as, the likeliest first: the chosen codec's, or with Automatic every codec that keeps the HDR. */
    private fun modes(request: VideoRequest): List<VideoMode> {
        fun mode(codec: VideoCodec) =
            VideoMode.of(codec, request.hdr && codec != VideoCodec.H264 && tenBit(codec), request.width, request.height, request.fps)
        if (request.codec != null) return listOf(mode(request.codec))
        val modes = automaticOrder().filter { it in request.allowed }.map(::mode)
        return modes.filter { it.tenBit }.ifEmpty { modes }
    }

    private fun automaticOrder(): List<VideoCodec> =
        if (decoders[VideoCodec.HEVC]?.automatic == false) listOf(VideoCodec.H264, VideoCodec.HEVC, VideoCodec.AV1)
        else listOf(VideoCodec.HEVC, VideoCodec.H264, VideoCodec.AV1)

    /** Whether a stream can run as [request] asks: the best of its codecs. */
    fun runs(request: VideoRequest): Decoding = modes(request).minOfOrNull { verdict(it) } ?: Decoding.CANNOT

    /** Whether [width] x [height] runs at any frame rate Settings offers with [request]'s codec and HDR. */
    fun runsAtAnyRate(request: VideoRequest, width: Int, height: Int): Decoding =
        runs(request.copy(width = width, height = height, fps = LOWEST_FPS))

    // ── The start of a stream ──

    /**
     * What a stream asking for [request] starts with; null when it starts as asked. The order (DELOS-android#340): another codec, then a
     * lower frame rate, then a lower resolution of the same shape. HDR goes only when nothing with it is left, and 30 fps comes last:
     * a game at 60 fps in a smaller picture plays better than a large one at 30.
     */
    fun closest(request: VideoRequest): VideoChoice? {
        if (decoders.isEmpty()) return null
        val first = modes(request).firstOrNull { verdict(it) != Decoding.CANNOT }
        // Automatic already offers its first codec; any other one has to be asked for
        if (first != null) return if (request.codec != null || first.codec == automaticOrder().first()) null
            else VideoChoice(first.codec, first.tenBit, request.width, request.height, request.fps)
        return candidates(request).firstOrNull { verdict(it.mode()) != Decoding.CANNOT }
    }

    /**
     * The next try after the decoder refused [failed] in a stream's start: a smooth mode known to work at the same size, so that one
     * step is enough, else the first that was not refused; null when nothing is left.
     */
    fun afterRefusal(request: VideoRequest, failed: VideoMode): VideoChoice? {
        val left = without(failed)
        val open = candidates(request).filter { left.verdict(it.mode()) != Decoding.CANNOT }
        return open.firstOrNull {
            it.width == request.width && it.height == request.height && it.fps >= min(request.fps, SMOOTH_FPS) && left.verdict(it.mode()) == Decoding.WORKS
        }
            ?: open.firstOrNull()
    }

    private fun VideoChoice.mode() = VideoMode.of(codec, hdr, width, height, fps)

    private fun candidates(request: VideoRequest): Sequence<VideoChoice> = sequence {
        val codecs = (listOfNotNull(request.codec) + automaticOrder()).distinct().filter { it in request.allowed && it in decoders }
        val hdrAsked = modes(request).any { it.tenBit }
        val rates = listOf(request.fps) + STEP_FPS.filter { it < request.fps }
        val lines = min(request.width, request.height)
        val sizes = listOf(request.width to request.height) + STEP_LINES.filter { it < lines }.map { step ->
            even(request.width, step, lines) to even(request.height, step, lines)
        }
        for (slow in listOf(false, true)) for (hdr in if (hdrAsked) listOf(true, false) else listOf(false))
            for ((width, height) in sizes) for (fps in rates) {
                if (slow != (fps < SMOOTH_FPS && fps < request.fps)) continue
                for (codec in codecs) if (!hdr || tenBit(codec)) yield(VideoChoice(codec, hdr, width, height, fps))
            }
    }

    private fun even(side: Int, step: Int, lines: Int): Int = (side.toLong() * step / lines).toInt() and 1.inv()

    // ── Trials ──

    /**
     * The next mode worth a real trial for the Settings rows of [request], or null when all is known: the request itself (when it cannot
     * run, also what a stream would start with instead), then [rates] at its size, then [sizes] at the lowest rate. [tried] are the
     * trials of this run. Modes the decoder reports and small ones are never tried.
     */
    fun nextTrial(request: VideoRequest, rates: List<Float>, sizes: List<Pair<Int, Int>>, now: Long, tried: Set<VideoMode>): VideoMode? {
        fun next(wanted: VideoRequest): VideoMode? {
            for (mode in modes(wanted)) {
                if (verdict(mode) == Decoding.WORKS) return null
                trialFor(mode, now)?.takeIf { it !in tried }?.let { return it }
            }
            return null
        }
        next(request)?.let { return it }
        if (runs(request) == Decoding.CANNOT) {
            closest(request)?.let { trialFor(it.mode(), now) }?.takeIf { it !in tried }?.let { return it }
        }
        return rates.firstNotNullOfOrNull { next(request.copy(fps = it)) }
            ?: sizes.firstNotNullOfOrNull { (w, h) -> next(request.copy(width = w, height = h, fps = LOWEST_FPS)) }
    }

    /** The mode to try to learn about [mode]: itself while unknown, the refusal that rules it out once that is old enough; else null. */
    private fun trialFor(mode: VideoMode, now: Long): VideoMode? {
        val decoder = decoders[mode.codec] ?: return null
        if (impossible(decoder, mode)) return null
        val target = refusedBy(mode) ?: mode
        val record = records[target]
        if (record != null && record.refusals > 0) return target.takeIf { retryDue(record, now) }
        val small = mode.width.toLong() * mode.height * mode.fps <= EVERY_DECODER
        val settled = startedAt(mode) != null || decoder.covers(mode).let { it == true || it == null && small }
        return target.takeIf { !settled }
    }

    /** A refusal may come from a shortage (a TV's HDMI input holds a decoder), so it is tried again, less often each time. */
    private fun retryDue(record: TrialRecord, now: Long): Boolean =
        now < record.at || now - record.at >= RETRY_MS[min(record.refusals, RETRY_MS.size) - 1]

    companion object {
        /** Raised when the trials or the formats a stream configures change: every stored result is then forgotten. */
        const val REVISION = 1

        val NONE = DecoderLimits(emptyList(), emptyMap())

        private const val H264_MAX_SIDE = 4096
        /** The lowest frame rate Settings offers. */
        private const val LOWEST_FPS = 30f
        private const val SMOOTH_FPS = 60f
        /** The rates a start steps down to: those that every display shows evenly. */
        private val STEP_FPS = listOf(120f, 60f, 30f)
        private val STEP_LINES = listOf(2160, 1440, 1080, 720)
        /** 1080p at 60 fps, in pixels a second: a decoder that reports nothing is trusted with it. */
        private const val EVERY_DECODER = 1920L * 1088 * 60
        private const val MINUTE_MS = 60_000L
        private val RETRY_MS = listOf(10 * MINUTE_MS, 24 * 60 * MINUTE_MS, 7 * 24 * 60 * MINUTE_MS)
    }
}

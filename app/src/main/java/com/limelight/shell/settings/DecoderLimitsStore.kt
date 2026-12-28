package com.limelight.shell.settings

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.platformDecoderBuild
import com.limelight.shell.platform.platformDecoderTrial
import com.limelight.shell.platform.platformVideoDecoders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What the trials and the stream starts on this device showed ([TrialRecord] per decoder and mode), kept until the system build or
 * [DecoderLimits.REVISION] changes: a system update may bring other decoders or drivers.
 */
class DecoderLimitsStore(
    context: Context,
    private val decoders: List<VideoDecoder> = platformVideoDecoders(context),
    build: String = platformDecoderBuild(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    init {
        // Without a decoder list (DELOS for Linux) there is nothing to keep
        if (decoders.isNotEmpty()) load(build)
    }

    private fun load(build: String) {
        val stamp = "${DecoderLimits.REVISION}|$build"
        if (prefs.getString(BUILD, null) != stamp) prefs.edit().clear().putString(BUILD, stamp).apply()
        // A trial that never came back took the app down with it: it counts as refused, so a start does not crash twice over it
        val unfinished = prefs.getString(TRYING, null)
        if (unfinished != null && unfinished != trying) {
            val refusals = read(unfinished)?.refusals ?: 0
            prefs.edit().remove(TRYING).putString(unfinished, encode(TrialRecord(false, refusals + 1, now()))).apply()
        }
    }

    fun limits(): DecoderLimits = DecoderLimits(decoders, buildMap {
        for ((key, value) in prefs.all) {
            val decoder = decoders.firstOrNull { key.startsWith(it.name + SEPARATOR) } ?: continue
            val mode = VideoMode.parse(key.removePrefix(decoder.name + SEPARATOR)) ?: continue
            decode(value as? String)?.let { put(mode, it) }
        }
    })

    /** Keeps that the decoder [started] [mode] or refused it. A start of a mode it reports anyway is news only after a refusal. */
    fun record(mode: VideoMode, started: Boolean) {
        val key = key(mode) ?: return
        val before = read(key)
        if (started && before == null && decoders.first { it.codec == mode.codec }.covers(mode) == true) return
        val after = if (started) TrialRecord(true, 0, now()) else TrialRecord(before?.started == true, (before?.refusals ?: 0) + 1, now())
        prefs.edit().putString(key, encode(after)).apply()
    }

    /** Runs [trial] of [mode] with a mark on the disk that survives a crash in it. */
    internal fun <T> guarded(mode: VideoMode, trial: () -> T): T {
        val key = key(mode) ?: return trial()
        trying = key
        // commit(): the mark has to be on the disk before the decoder is touched
        prefs.edit().putString(TRYING, key).commit()
        try {
            return trial()
        } finally {
            prefs.edit().remove(TRYING).apply()
            trying = null
        }
    }

    private fun key(mode: VideoMode): String? = decoders.firstOrNull { it.codec == mode.codec }?.let { it.name + SEPARATOR + mode.key() }

    private fun read(key: String): TrialRecord? = decode(prefs.getString(key, null))

    private fun encode(record: TrialRecord) = "${record.started},${record.refusals},${record.at}"

    private fun decode(text: String?): TrialRecord? = text?.split(',')?.takeIf { it.size == 3 }?.let { (started, refusals, at) ->
        TrialRecord(started.toBoolean(), refusals.toIntOrNull() ?: return null, at.toLongOrNull() ?: return null)
    }

    companion object {
        const val FILE = "delos_decoder_limits"
        private const val BUILD = "build"
        private const val TRYING = "trying"
        private const val SEPARATOR = "|"
        /** The trial this process runs now: another store instance must not take its mark for a crash. */
        @Volatile private var trying: String? = null
    }
}

/** How many trailers hold a video decoder now: no trial runs beside one. */
object TrailerDecoders {
    private val held = MutableStateFlow(0)

    fun hold() = held.update { it + 1 }
    fun release() = held.update { it - 1 }

    suspend fun awaitNone() { held.first { it == 0 } }
}

/** Real trials of the modes [DecoderLimits.nextTrial] asks for: one at a time, off the main thread, never beside a stream or a trailer. */
object DecoderTrials {
    private val lock = Mutex()

    /** A device's rows hold a few modes nobody reports; a run never tries more than this. */
    private const val MOST = 24

    /**
     * Tries what is unknown about [request], [rates] at its size and [sizes]; returns the limits known afterwards. A mode is only refused
     * when the same decoder takes a small picture right after it: if it takes none, something else holds it, the run ends and nothing
     * is kept. [open] gives the store on the trials' thread, as reading the decoders takes a while; [trial] starts the decoder as a
     * stream does and says whether it started.
     */
    suspend fun run(
        open: () -> DecoderLimitsStore, request: VideoRequest, rates: List<Float> = emptyList(), sizes: List<Pair<Int, Int>> = emptyList(),
        now: () -> Long = System::currentTimeMillis, trial: (VideoMode) -> Boolean = ::platformDecoderTrial,
    ): DecoderLimits = withContext(Dispatchers.IO) {
        lock.withLock {
            val store = open()
            val tried = HashSet<VideoMode>()
            var limits = store.limits()
            while (tried.size < MOST) {
                val mode = limits.nextTrial(request, rates, sizes, now(), tried) ?: break
                tried += mode
                TrailerDecoders.awaitNone()
                // Null: the decoder is held by something else
                val started = GpuBenchmarkGate.run { keepGoing ->
                    val ok = keepGoing() && store.guarded(mode) { trial(mode) }
                    if (ok || !keepGoing()) ok else false.takeIf { trial(VideoMode(mode.codec, false, 1280, 720, 60)) }
                } ?: break
                store.record(mode, started)
                limits = store.limits()
            }
            limits
        }
    }
}

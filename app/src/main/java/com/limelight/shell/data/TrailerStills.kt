package com.limelight.shell.data

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * A still from each Steam trailer, its carousel poster (Steam's own trailer stills are only 293 × 165). The trailer's HLS stream is
 * read, not played: the 854 px rendition's init section and the one segment at a sixth of its length are joined into a small
 * fragmented MP4 (a few hundred kB) and its first frame is decoded; a near-black frame (a fade) tries a third of the length instead.
 * The still is kept as `cache/trailer-stills/<movie id>.jpg`; up to three trailers are read at once, only when an overview shows them.
 */
class TrailerStills(cacheDir: File, private val http: OkHttpClient) {
    private val dir = File(cacheDir, "trailer-stills")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = Semaphore(3)
    private val started = ConcurrentHashMap<String, Deferred<File?>>()

    /** The still of Steam movie [id], when it has been made. */
    fun cached(id: String): File? = File(dir, "$id.jpg").takeIf { it.length() > 0 }

    /**
     * The still of Steam movie [id] from its HLS [stream], made now if needed: once, however many ask, and on in the background when the
     * asker goes away (the next look finds it ready); null when it cannot be made.
     */
    suspend fun still(id: String, stream: String): File? {
        if (id in failed) return null
        cached(id)?.let { return it }
        val task = started.computeIfAbsent(id) {
            scope.async(start = CoroutineStart.LAZY) {
                busy.withPermit {
                    // A caller can have passed the first check before another request records this failure.
                    if (id in failed) null else runInterruptible { runCatching { make(id, stream) }.getOrNull() }
                        .also { if (it == null) failed.add(id) }
                }
            }
        }
        return task.await().also { started.remove(id, task) }
    }

    /** Starts the stills of [trailers] (movie id to HLS stream) in the background, e.g. as soon as a game's details are known. */
    fun prefetch(trailers: List<Pair<String, String>>) {
        for ((id, stream) in trailers) if (cached(id) == null) scope.launch { still(id, stream) }
    }

    private fun make(id: String, stream: String): File? {
        val master = stream.toHttpUrlOrNull() ?: return null
        val variant = HlsStill.variant(text(master.toString()) ?: return null) ?: return null
        val playlistUrl = resolve(master, variant) ?: return null
        val playlist = HlsStill.playlist(text(playlistUrl.toString()) ?: return null) ?: return null
        for (fraction in HlsStill.FRACTIONS) {
            val segment = playlist.segmentAt(fraction) ?: continue
            val init = bytes(resolve(playlistUrl, playlist.init) ?: continue) ?: continue
            val chunk = bytes(resolve(playlistUrl, segment) ?: continue) ?: continue
            val frame = decode(init + chunk) ?: continue
            try {
                if (HlsStill.isDark(frame.pixels(32, 18))) continue
                dir.mkdirs()
                val out = File(dir, "$id.jpg")
                val part = File(dir, "$id.part")
                part.outputStream().use { frame.writeJpeg(it, 88) }
                if (!part.renameTo(out)) return null
                return out
            } finally {
                frame.recycle()
            }
        }
        return null
    }

    /** [relative] against [base], keeping [base]'s query (Steam's access token) when the reference has none. */
    private fun resolve(base: okhttp3.HttpUrl, relative: String) = base.resolve(relative)?.let { url ->
        if (url.query == null && base.query != null) url.newBuilder().encodedQuery(base.encodedQuery).build() else url
    }

    private fun text(url: String): String? = http.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (response.isSuccessful) response.body.string() else null
    }

    private fun bytes(url: okhttp3.HttpUrl): ByteArray? = http.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (!response.isSuccessful || response.body.contentLength() > MAX_SEGMENT_BYTES) null else response.body.bytes()
    }

    private fun decode(mp4: ByteArray): TrailerFrame? {
        val file = File.createTempFile("still", ".mp4", dir.apply { mkdirs() })
        return try {
            file.writeBytes(mp4)
            TrailerFrame.first(file.path)
        } finally {
            file.delete()
        }
    }

    private companion object {
        /** Broken trailers are not retried until the process restarts. */
        val failed = ConcurrentHashMap.newKeySet<String>()
        const val MAX_SEGMENT_BYTES = 8L * 1024 * 1024
    }
}

/** The pure parts of [TrailerStills]: choosing the rendition and the segment, and telling a dark frame. */
object HlsStill {
    /** Where the still is taken: a sixth of the trailer, else (a dark frame) a third. */
    val FRACTIONS = listOf(1.0 / 6, 1.0 / 3)

    /** Width of the rendition read: enough for the carousel and the viewer's blurred still, and a small download. */
    private const val WIDTH = 854

    /** The media playlist of a master playlist's rendition closest to [WIDTH] wide; null for no rendition. */
    fun variant(master: String): String? {
        val lines = master.lines().map { it.trim() }
        val renditions = lines.withIndex().filter { it.value.startsWith("#EXT-X-STREAM-INF") }.mapNotNull { (i, info) ->
            val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@mapNotNull null
            val width = Regex("RESOLUTION=(\\d+)x\\d+").find(info)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            width to uri
        }
        return renditions.minByOrNull { (width, _) -> kotlin.math.abs(width - WIDTH) }?.second
    }

    /** A media playlist: its init section and its segments with their lengths (seconds). */
    data class Playlist(val init: String, val segments: List<Pair<String, Double>>) {
        /** The segment that plays at [fraction] of the whole. */
        fun segmentAt(fraction: Double): String? {
            val total = segments.sumOf { it.second }
            if (total <= 0) return null
            var at = 0.0
            for ((uri, length) in segments) {
                at += length
                if (at > total * fraction) return uri
            }
            return segments.lastOrNull()?.first
        }
    }

    /** Parses a fragmented-MP4 media playlist; null without an init section (`EXT-X-MAP`) or segments. */
    fun playlist(text: String): Playlist? {
        val lines = text.lines().map { it.trim() }
        val init = lines.firstOrNull { it.startsWith("#EXT-X-MAP") }?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) } ?: return null
        val segments = mutableListOf<Pair<String, Double>>()
        var length: Double? = null
        for (line in lines) when {
            line.startsWith("#EXTINF:") -> length = line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull()
            line.isNotEmpty() && !line.startsWith("#") -> { segments += line to (length ?: 0.0); length = null }
        }
        return if (segments.isEmpty()) null else Playlist(init, segments)
    }

    /** A frame, given as [argb] pixels of its 32 x 18 downscale, darker than about 8 % mean luma (a fade, a black title card). */
    fun isDark(argb: IntArray): Boolean {
        var sum = 0.0
        for (c in argb) sum += (.299 * ((c shr 16) and 0xFF) + .587 * ((c shr 8) and 0xFF) + .114 * (c and 0xFF)) / 255.0
        return sum / argb.size < .08
    }
}

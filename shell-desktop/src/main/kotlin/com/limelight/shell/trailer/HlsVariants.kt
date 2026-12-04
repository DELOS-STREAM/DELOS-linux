package com.limelight.shell.trailer

import java.net.HttpURLConnection
import java.net.URI
import kotlin.math.ceil

/**
 * The choice Media3 makes in a Steam trailer's HLS master playlist on Android, made before the host's demuxer opens anything (it
 * would otherwise fetch the first segment of every variant to learn its streams): the video variant that suits the screen and the
 * sound rendition that goes with it.
 */
internal object HlsVariants {
    /** One `EXT-X-STREAM-INF` entry; 0: the playlist does not say. */
    data class Variant(val uri: String, val bandwidth: Long, val width: Int, val height: Int, val audioGroup: String?)

    /** One `EXT-X-MEDIA` entry of TYPE=AUDIO. */
    data class Rendition(val uri: String?, val group: String, val default: Boolean, val autoselect: Boolean)

    /** What the player opens: the video variant's playlist and, when the sound is a rendition of its own, the sound's playlist. */
    data class Choice(val video: String, val audio: String?)

    /** Media3's DefaultTrackSelector.FRACTION_TO_CONSIDER_FULLSCREEN: a variant this close to the screen's size fills it. */
    private const val FRACTION_TO_CONSIDER_FULLSCREEN = 0.98f

    fun isMaster(playlist: String): Boolean = playlist.startsWith("#EXTM3U") && playlist.contains("#EXT-X-STREAM-INF")

    /**
     * The inputs of the master [playlist] at [base] for a [viewportWidth] by [viewportHeight] screen; null when it lists no variant.
     * URIs are resolved against [base], as the demuxer would.
     */
    fun choose(playlist: String, base: String, viewportWidth: Int, viewportHeight: Int): Choice? {
        val variants = mutableListOf<Variant>()
        val renditions = mutableListOf<Rendition>()
        var pending: Map<String, String>? = null
        for (raw in playlist.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-STREAM-INF:") -> pending = attributes(line.substringAfter(':'))
                line.startsWith("#EXT-X-MEDIA:") -> attributes(line.substringAfter(':')).takeIf { it["TYPE"] == "AUDIO" }?.let { a ->
                    renditions += Rendition(a["URI"], a["GROUP-ID"].orEmpty(), a["DEFAULT"] == "YES", a["AUTOSELECT"] == "YES")
                }
                line.startsWith("#") -> Unit
                else -> pending?.let { a ->
                    val size = a["RESOLUTION"]?.split('x')?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 2 }
                    variants += Variant(line, a["BANDWIDTH"]?.toLongOrNull() ?: 0L, size?.get(0) ?: 0, size?.get(1) ?: 0, a["AUDIO"])
                    pending = null
                }
            }
        }
        val variant = pick(variants, viewportWidth, viewportHeight) ?: return null
        val audio = variant.audioGroup?.let { group ->
            val inGroup = renditions.filter { it.group == group && it.uri != null }
            (inGroup.firstOrNull { it.default } ?: inGroup.firstOrNull { it.autoselect } ?: inGroup.firstOrNull())?.uri
        }
        val root = URI(base)
        return Choice(root.resolve(variant.uri).toString(), audio?.let { root.resolve(it).toString() })
    }

    /**
     * Media3's DefaultTrackSelector with its default parameters (viewport: the physical screen, orientation may change): variants
     * larger than the smallest one that fills the screen are left out, and of the rest the adaptive selection plays the one with
     * the most bandwidth on a good connection. If none fits, the smallest plays.
     */
    fun pick(variants: List<Variant>, viewportWidth: Int, viewportHeight: Int): Variant? {
        if (variants.isEmpty()) return null
        val retain = maxPixelsToRetain(variants, viewportWidth, viewportHeight)
        val within = variants.filter { retain == Int.MAX_VALUE || it.width > 0 && it.height > 0 && it.width * it.height <= retain }
        return within.maxWithOrNull(compareBy<Variant> { it.bandwidth }.thenBy { it.width * it.height })
            ?: variants.filter { it.width > 0 && it.height > 0 }.minByOrNull { it.width * it.height }
            ?: variants.minBy { it.bandwidth }
    }

    /** DefaultTrackSelector.getMaxVideoPixelsToRetainForViewport. */
    private fun maxPixelsToRetain(variants: List<Variant>, viewportWidth: Int, viewportHeight: Int): Int {
        if (viewportWidth <= 0 || viewportHeight <= 0) return Int.MAX_VALUE
        var retain = Int.MAX_VALUE
        for (v in variants) {
            if (v.width <= 0 || v.height <= 0) continue
            val (maxWidth, maxHeight) = maxVideoSizeInViewport(viewportWidth, viewportHeight, v.width, v.height)
            val pixels = v.width * v.height
            if (v.width >= (maxWidth * FRACTION_TO_CONSIDER_FULLSCREEN).toInt() &&
                v.height >= (maxHeight * FRACTION_TO_CONSIDER_FULLSCREEN).toInt() && pixels < retain) retain = pixels
        }
        return retain
    }

    /** DefaultTrackSelector.getMaxVideoSizeInViewport with orientationMayChange. */
    private fun maxVideoSizeInViewport(viewportWidth: Int, viewportHeight: Int, videoWidth: Int, videoHeight: Int): Pair<Int, Int> {
        var w = viewportWidth
        var h = viewportHeight
        if ((videoWidth > videoHeight) != (w > h)) w = h.also { h = w }
        return if (videoWidth.toLong() * h >= videoHeight.toLong() * w) w to ceil(w.toDouble() * videoHeight / videoWidth).toInt()
        else ceil(h.toDouble() * videoWidth / videoHeight).toInt() to h
    }

    /** An HLS attribute list: `KEY=value` pairs split at commas outside quotes, quotes removed. */
    private fun attributes(list: String): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        while (i < list.length) {
            val eq = list.indexOf('=', i).takeIf { it >= 0 } ?: break
            val key = list.substring(i, eq).trim()
            var j = eq + 1
            val value = if (j < list.length && list[j] == '"') {
                val close = list.indexOf('"', j + 1).let { if (it < 0) list.length else it }
                list.substring(j + 1, close).also { j = close + 1 }
            } else {
                val comma = list.indexOf(',', j).let { if (it < 0) list.length else it }
                list.substring(j, comma).also { j = comma }
            }
            out[key] = value
            i = list.indexOf(',', j).let { if (it < 0) list.length else it + 1 }
        }
        return out
    }
}

/** Connect and read limit of the master playlist (OverviewVideo's LOAD_TIMEOUT_MS). */
private const val FETCH_TIMEOUT_MS = 15_000

/** A master playlist is a few hundred bytes; a reply this large is no playlist. */
private const val MAX_PLAYLIST_BYTES = 1 shl 20

/**
 * The inputs Media3 would play for [stream]: the variant and sound rendition of an HLS master playlist for a screen of [viewport]
 * pixels ([HlsVariants.choose]), else [stream] itself (an HLS media playlist, a progressive MP4 or WebM file).
 */
internal fun trailerInputs(stream: String, viewport: Pair<Int, Int>, fetch: (String) -> String = ::fetchPlaylist): List<String> {
    if (!URI(stream).path.orEmpty().endsWith(".m3u8")) return listOf(stream)
    val playlist = fetch(stream)
    if (!HlsVariants.isMaster(playlist)) return listOf(stream)
    val choice = HlsVariants.choose(playlist, stream, viewport.first, viewport.second) ?: return listOf(stream)
    return listOfNotNull(choice.video, choice.audio)
}

internal fun fetchPlaylist(url: String): String {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = FETCH_TIMEOUT_MS
    connection.readTimeout = FETCH_TIMEOUT_MS
    try {
        check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" } // l10n-ignore
        return connection.inputStream.use { it.readNBytes(MAX_PLAYLIST_BYTES).decodeToString() }
    } finally {
        connection.disconnect()
    }
}

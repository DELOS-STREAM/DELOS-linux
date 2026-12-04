package com.limelight.shell.trailer

import com.limelight.shell.screens.TrailerQuality
import java.net.HttpURLConnection
import java.net.URI

/**
 * A Steam trailer's HLS master playlist read before the host's demuxer opens anything (it would otherwise fetch the first segment
 * of every variant to learn its streams): its video variants as [TrailerQuality]'s ladder, best first, each with the sound
 * rendition that goes with it.
 */
internal object HlsVariants {
    /** One `EXT-X-STREAM-INF` entry; 0: the playlist does not say. */
    data class Variant(val uri: String, val bandwidth: Long, val width: Int, val height: Int, val audioGroup: String?)

    /** One `EXT-X-MEDIA` entry of TYPE=AUDIO. */
    data class Rendition(val uri: String?, val group: String, val default: Boolean, val autoselect: Boolean)

    /** What the player opens: the video variant's playlist and, when the sound is a rendition of its own, the sound's playlist. */
    data class Choice(val video: String, val audio: String?)

    fun isMaster(playlist: String): Boolean = playlist.startsWith("#EXTM3U") && playlist.contains("#EXT-X-STREAM-INF")

    /**
     * The inputs of every variant of the master [playlist] at [base], best first ([TrailerQuality.ladder]); empty when it lists
     * none. URIs are resolved against [base], as the demuxer would.
     */
    fun ladder(playlist: String, base: String): List<Choice> {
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
        val root = URI(base)
        return TrailerQuality.ladder(variants, { it.width.toLong() * it.height }, { it.bandwidth }).map { variant ->
            val audio = variant.audioGroup?.let { group ->
                val inGroup = renditions.filter { it.group == group && it.uri != null }
                (inGroup.firstOrNull { it.default } ?: inGroup.firstOrNull { it.autoselect } ?: inGroup.firstOrNull())?.uri
            }
            Choice(root.resolve(variant.uri).toString(), audio?.let { root.resolve(it).toString() })
        }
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
 * The inputs of each quality of [stream], best first ([TrailerQuality]'s ladder): the variants and sound renditions of an HLS
 * master playlist, else [stream] itself alone (an HLS media playlist, a progressive MP4 or WebM file). The playlist is read on the
 * first [inputs], on the engine's demuxer thread, and kept for the steps down.
 */
internal class TrailerVariants(private val stream: String, private val fetch: (String) -> String = ::fetchPlaylist) {
    @Volatile
    private var known: List<List<String>>? = null

    /** How many qualities there are; 1 until the playlist is read. */
    val size: Int get() = known?.size ?: 1

    /** The inputs of quality [rung] (0: the best; past the lowest, the lowest); reads the playlist the first time. */
    fun inputs(rung: Int): List<String> {
        val all = known ?: load().also { known = it }
        return all[rung.coerceIn(0, all.lastIndex)]
    }

    private fun load(): List<List<String>> {
        val alone = listOf(listOf(stream))
        if (!URI(stream).path.orEmpty().endsWith(".m3u8")) return alone
        val playlist = fetch(stream)
        if (!HlsVariants.isMaster(playlist)) return alone
        return HlsVariants.ladder(playlist, stream).map { listOfNotNull(it.video, it.audio) }.ifEmpty { alone }
    }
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

package com.limelight.shell.data

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import androidx.annotation.StringRes
import com.limelight.R
import com.limelight.shell.platform.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.ui.CoverTitle
import com.limelight.shell.platform.PreferenceManager
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.limelight.LimeLog
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.roundToInt
import java.security.MessageDigest
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** The four SteamGridDB images of a game (docs/GUI.md → SteamGridDB). */
enum class ArtKind(val file: String) { COVER("cover"), WIDE("wide"), HERO("hero"), LOGO("logo") }

/** A game found on SteamGridDB. */
data class SgdbGame(val id: Int, val name: String, val year: Int?)

/**
 * One image on SteamGridDB: [thumb] for the choices, [url] for the full size. The rest is what the API tells
 * about it (null / 0 when it does not): its [style], [score], the [author]'s name, the upload [date] (epoch
 * seconds) and [mime]. [animated]: it came from an "animated" request (an animated WebP).
 */
data class SgdbImage(
    val id: Int,
    val url: String,
    val thumb: String,
    val width: Int,
    val height: Int,
    val style: String? = null,
    val score: Int = 0,
    val author: String? = null,
    val date: Long? = null,
    val mime: String? = null,
    val animated: Boolean = false,
) {
    /** The file format as the info strip shows it ("WEBP", "JPG", "PNG"), null when unknown. */
    val format: String?
        get() = when (val m = mime?.substringAfter('/')?.lowercase()) {
            null, "" -> null
            "jpeg" -> "JPG"
            else -> m.uppercase()
        }

    /**
     * What a tile shows first: the thumbnail, except that SteamGridDB gives animated images a WebM thumbnail the app cannot decode
     * (the tile would load for ever), so those use the full image, whose first frame is the still.
     */
    val previewUrl: String get() = if (thumb.substringBefore('?').endsWith(".webm", ignoreCase = true)) url else thumb

    companion object {
        /** The image of one entry of a SteamGridDB list; null when it has no usable URL or is a WebM (the app cannot play it). */
        fun parse(o: JsonObject, animated: Boolean): SgdbImage? {
            val id = o.number("id")?.toInt() ?: return null
            val url = o.text("url") ?: return null
            val mime = o.text("mime")
            if (mime == "image/webm" || url.endsWith(".webm", ignoreCase = true)) return null
            val thumb = o.text("thumb") ?: url
            // Newer answers may list several styles: the first is shown
            val style = o.get("style")?.let { e ->
                if (e.isJsonArray) e.asJsonArray.firstOrNull()?.takeIf { it.isJsonPrimitive }?.asString else e.takeIf { it.isJsonPrimitive }?.asString
            }?.takeIf { it.isNotEmpty() }
            return SgdbImage(
                id, url, thumb, o.number("width")?.toInt() ?: 0, o.number("height")?.toInt() ?: 0,
                style = style, score = o.number("score")?.toInt() ?: 0,
                author = (o.get("author") as? JsonObject)?.text("name"),
                date = parseDate(o.get("date") ?: o.get("created_at")),
                mime = mime, animated = animated,
            )
        }

        /** Epoch seconds from a number (seconds or milliseconds) or an ISO date string; null if it is neither. */
        internal fun parseDate(e: com.google.gson.JsonElement?): Long? {
            if (e == null || !e.isJsonPrimitive) return null
            val p = e.asJsonPrimitive
            if (p.isNumber) return p.asLong.let { if (it > 100_000_000_000L) it / 1000 else it }
            val s = p.asString
            return s.toLongOrNull()?.let { if (it > 100_000_000_000L) it / 1000 else it }
                ?: runCatching { java.time.Instant.parse(s).epochSecond }.getOrNull()
                ?: runCatching { java.time.OffsetDateTime.parse(s).toEpochSecond() }.getOrNull()
        }

        private fun JsonObject.text(name: String): String? = get(name)?.takeIf { it.isJsonPrimitive }?.asString
        private fun JsonObject.number(name: String): Number? = get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber
    }
}

/** [ArtworkStore.chosen] for a kind left empty on purpose (the PC's artwork, or the name instead of a logo). */
const val NONE = -1

/**
 * The game an app was matched with ([id] null: searched, nothing found; searched again on refresh), the
 * image used for each kind ([chosen], by kind file name) and the kinds picked by hand ([picked]), which
 * downloading everything again leaves alone. [manual]: the game was chosen by hand.
 */
private data class Match(
    val id: Int?,
    val name: String?,
    val manual: Boolean = false,
    val chosen: Map<String, Int>? = null,
    val picked: Set<String>? = null,
    val year: Int? = null,
)

/** Why a SteamGridDB call failed; [SteamGridDbException.text] is the sentence for the user. */
enum class SgdbFailure { NO_KEY, KEY_REJECTED, API_HTTP, BAD_REPLY, DOWNLOAD_HTTP, IMAGE_TOO_LARGE, SAVE_FAILED }

/** [code] is the HTTP status for [SgdbFailure.API_HTTP] and [SgdbFailure.DOWNLOAD_HTTP]. The exception's own message is English, for logs. */
class SteamGridDbException(val failure: SgdbFailure, val code: Int = 0) : IOException(
    when (failure) {
        SgdbFailure.NO_KEY -> "no SteamGridDB API key" // l10n-ignore
        SgdbFailure.KEY_REJECTED -> "SteamGridDB did not accept the API key" // l10n-ignore
        SgdbFailure.API_HTTP -> "SteamGridDB answered $code" // l10n-ignore
        SgdbFailure.BAD_REPLY -> "SteamGridDB sent an unreadable reply" // l10n-ignore
        SgdbFailure.DOWNLOAD_HTTP -> "HTTP $code" // l10n-ignore
        SgdbFailure.IMAGE_TOO_LARGE -> "image too large" // l10n-ignore
        SgdbFailure.SAVE_FAILED -> "could not save the image" // l10n-ignore
    }
) {
    fun text(res: ShellText): String = when (failure) {
        SgdbFailure.NO_KEY -> res.getString(R.string.artwork_error_no_key)
        SgdbFailure.KEY_REJECTED -> res.getString(R.string.artwork_error_key_rejected)
        SgdbFailure.API_HTTP -> res.getString(R.string.artwork_error_api_http, code)
        SgdbFailure.BAD_REPLY -> res.getString(R.string.artwork_error_bad_reply)
        SgdbFailure.DOWNLOAD_HTTP -> res.getString(R.string.artwork_error_download_http, code)
        SgdbFailure.IMAGE_TOO_LARGE -> res.getString(R.string.artwork_error_too_large)
        SgdbFailure.SAVE_FAILED -> res.getString(R.string.artwork_error_save_failed)
    }
}

/** The sentence for a failed SteamGridDB call: its own when [error] is one, else [fallback] (a network failure and the like). */
fun sgdbErrorText(res: ShellText, error: Throwable, @StringRes fallback: Int): String =
    (error as? SteamGridDbException)?.text(res) ?: res.getString(fallback)

/** The SteamGridDB API (v2) with the user's own key. Blocking calls, run them off the main thread. */
class SteamGridDbClient(private val key: String, private val http: OkHttpClient, private val base: String = BASE) {
    /** Check authentication on the same HTTPS autocomplete endpoint used by artwork searches. */
    internal fun acceptsKey(): Boolean =
        get("search/autocomplete", segment = "Steam").get("success") == com.google.gson.JsonPrimitive(true) // l10n-ignore

    fun search(term: String): List<SgdbGame> {
        // The name comes from the PC: one path segment, whatever it contains ("Fate/Grand Order", "..")
        val name = term.trim()
        // A URL cannot carry these as a segment of their own ("." and ".." are resolved away): no such game
        if (name.isEmpty() || name == "." || name == "..") return emptyList()
        val json = get("search/autocomplete", segment = name)
        return data(json)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.get("id").numberOrNull()?.toInt() ?: return@mapNotNull null
            val name = o.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
            val year = o.get("release_date").numberOrNull()?.toLong()
                ?.let { Calendar.getInstance().apply { timeInMillis = it * 1000 }.get(Calendar.YEAR) }
            SgdbGame(id, name, year)
        }.orEmpty()
    }

    private fun JsonElement?.numberOrNull(): Number? = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber

    /** The `data` list of a reply (null when it has none); a `data` of another shape is [SgdbFailure.BAD_REPLY]. */
    private fun data(json: JsonObject): JsonArray? {
        val data = json.get("data")?.takeIf { !it.isJsonNull } ?: return null
        return data as? JsonArray ?: throw SteamGridDbException(SgdbFailure.BAD_REPLY)
    }

    /**
     * The images of [kind] for [gameId] that match [filters], in the order of [ArtFilters.sort]. The still images
     * are the default (what the automatic downloads use); the filter sheet asks for both types. NSFW and humor
     * images are never requested.
     */
    fun images(gameId: Int, kind: ArtKind, filters: ArtFilters = ArtFilters(type = ArtType.STATIC)): List<SgdbImage> {
        val path = when (kind) {
            ArtKind.COVER, ArtKind.WIDE -> "grids/game/$gameId"
            ArtKind.HERO -> "heroes/game/$gameId"
            ArtKind.LOGO -> "logos/game/$gameId"
        }
        val queries = ArtFilterRules.queries(kind, filters)
        val lists = queries.map { query ->
            try {
                val data = data(get(path, params = query.params)) ?: return@map emptyList()
                data.mapNotNull { e -> (e as? JsonObject)?.let { SgdbImage.parse(it, query.animated) } }
            } catch (e: SteamGridDbException) {
                // Both types asked: the still images are still worth showing when the animated request fails
                if (queries.size > 1 && query.animated && e.failure != SgdbFailure.KEY_REJECTED) emptyList() else throw e
            }
        }
        return ArtFilterRules.sort(ArtFilterRules.merge(lists), filters.sort)
    }

    fun download(url: String, into: File) {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw SteamGridDbException(SgdbFailure.DOWNLOAD_HTTP, response.code)
            val body = response.body
            if (body.contentLength() > MAX_FILE_BYTES) throw SteamGridDbException(SgdbFailure.IMAGE_TOO_LARGE)
            val tmp = File(into.path + ".part")
            body.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (tmp.length() > MAX_FILE_BYTES) {
                tmp.delete()
                throw SteamGridDbException(SgdbFailure.IMAGE_TOO_LARGE)
            }
            into.delete()
            if (!tmp.renameTo(into)) throw SteamGridDbException(SgdbFailure.SAVE_FAILED)
        }
    }

    private fun get(path: String, segment: String? = null, params: Map<String, String> = emptyMap()): JsonObject {
        val url = "$base/".toHttpUrl().newBuilder().addPathSegments(path).apply {
            segment?.let { addPathSegment(it) }
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $key").build() // l10n-ignore
        http.newCall(request).execute().use { response ->
            when (response.code) {
                401, 403 -> throw SteamGridDbException(SgdbFailure.KEY_REJECTED)
                404 -> return JsonObject()
            }
            if (!response.isSuccessful) throw SteamGridDbException(SgdbFailure.API_HTTP, response.code)
            // A captive portal or a maintenance page answers 200 with HTML: that is a failed call, not a crash
            return try {
                JsonParser.parseString(response.body.string()) as? JsonObject
            } catch (e: JsonParseException) {
                null
            } ?: throw SteamGridDbException(SgdbFailure.BAD_REPLY)
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 2048L * 1024 * 1024
        private const val BASE = "https://www.steamgriddb.com/api/v2"
    }
}

/** The folder below the app's files that keeps the SteamGridDB images. */
internal const val ARTWORK_DIR = "artwork"

/**
 * The stored image of [kind] of one game (artwork/<pc>/<app>/<kind>), whether or not it exists. The PC id comes from the
 * host: [com.limelight.utils.HostIds.appDir] keeps the directory below the folder (an invalid id throws).
 */
internal fun artworkFile(filesDir: File, pcUuid: String, appId: Int, kind: ArtKind): File =
    File(com.limelight.utils.HostIds.appDir(File(filesDir, ARTWORK_DIR), pcUuid, appId), kind.file)

/**
 * SteamGridDB images of the PCs' games (step 6.8), kept in the app's files (artwork/<pc>/<app>/), so they
 * survive a cache clean-up: the game each app was matched with (by name, or chosen by hand) and its cover,
 * wide cover, hero and logo. The API key and "download automatically" are the same for every profile on
 * this device. [version] changes whenever images change, so the screens load them again.
 */
open class ArtworkStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
    private val root = File(appContext.filesDir, ARTWORK_DIR)
    init { Thumbnails.init(appContext.cacheDir) }
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val gson = Gson()
    private val memory = object : LruCache<String, ArtworkResult>(MEMORY_KIB) {
        override fun sizeOf(key: String, value: ArtworkResult): Int = value.image!!.let { it.width * it.height * 4 / 1024 }
    }
    private val network = Semaphore(3)
    private val locks = HashMap<String, Mutex>()
    private val keyState = mutableStateOf(prefs.getString(KEY_API, "").orEmpty())
    private val autoState = mutableStateOf(prefs.getBoolean(KEY_AUTO, true))

    /** Bumped whenever downloaded images change; readers key their loads on it. */
    val version = mutableIntStateOf(0)

    /** The games being downloaded now ("pc/app"), and the image being applied per kind ("pc/app/kind" → its id). */
    private val busyGames = mutableStateMapOf<String, Boolean>()
    private val busyKinds = mutableStateMapOf<String, Int>()

    /** Downloading the artwork of many games: how far it is, null when nothing runs. */
    val progress = mutableStateOf<ArtworkProgress?>(null)

    fun isBusy(pc: Pc, app: App): Boolean = busyGames["${pc.uuid}/${app.id}"] == true

    /** The id of the image being downloaded for [kind] ([NONE] for none), or null. */
    fun applying(pc: Pc, app: App, kind: ArtKind): Int? = busyKinds[memoryKey(pc, app, kind)]

    private suspend fun <T> busy(pc: Pc, app: App, block: suspend () -> T): T {
        val key = "${pc.uuid}/${app.id}"
        withContext(Dispatchers.Main) { busyGames[key] = true }
        try {
            return block()
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { busyGames.remove(key) }
        }
    }

    var apiKey: String
        get() = keyState.value
        set(value) {
            keyState.value = value.trim()
            prefs.edit().putString(KEY_API, value.trim()).apply()
        }

    var automatic: Boolean
        get() = autoState.value
        set(value) {
            autoState.value = value
            prefs.edit().putBoolean(KEY_AUTO, value).apply()
        }

    val enabled: Boolean get() = apiKey.isNotEmpty()

    /**
     * Built-in utilities have fixed offline artwork and are never matched or customized on SteamGridDB.
     */
    fun eligible(app: App): Boolean = BundledArtwork.kind(app) == null

    fun cached(pc: Pc, app: App, kind: ArtKind): ImageBitmap? = cachedResult(pc, app, kind)?.image

    /** What is in memory of [loadResult]'s answer: the whole image alone stands in until the one for [box] is made. */
    internal fun cachedResult(pc: Pc, app: App, kind: ArtKind, box: IntSize? = null, whole: Boolean = true, titled: Boolean = true): ArtworkResult? {
        val builtin = BundledArtwork.kind(app)
        val key = if (builtin != null) "bundled:" + (builtin.assetPath(kind, titled) ?: return null) else memoryKey(pc, app, kind)
        val image = memory.get(key)
        val drawn = box?.let { memory.get(drawnKey(key, it)) } ?: return image
        return if (whole && image == null) null else (image ?: drawn).copy(drawn = drawn.image)
    }

    /** The picture of [key] made for [box] ([SmallPictures]): of this [version], so a new image never shows the old one's. */
    private fun drawnKey(key: String, box: IntSize) = "$key/${box.width}x${box.height}@${version.intValue}"

    /**
     * The chosen image of [kind] as a file when it is an animated WebP the dashboard may play (the hero, a cover, a wide cover,
     * a logo), else null (a still image, a missing file, an app with built-in artwork, a canvas over [AnimatedWebp.MAX_PIXELS]).
     * The chosen file is the stored one: choosing an image stores the downloaded bytes as they are (the animation stays), and
     * the still readers ([load]) decode its first frame. The answer is kept per file (size and date), so a tile that scrolls
     * back in does not read the header again.
     */
    suspend fun animatedFile(pc: Pc, app: App, kind: ArtKind): File? = withContext(Dispatchers.IO) {
        // A TV plays no animated artwork: an animated image already chosen shows its first frame (owner, 2026-11-30; docs/gui/PERFORMANCE.md)
        if (!eligible(app) || com.limelight.shell.ui.TvLook.on) return@withContext null
        val file = file(pc, app, kind)
        val length = file.length()
        val modified = file.lastModified()
        if (!file.isFile || length == 0L) return@withContext null
        val key = memoryKey(pc, app, kind)
        animatedMemory[key]?.takeIf { it.length == length && it.modified == modified }?.let { return@withContext it.file }
        val header = runCatching { file.inputStream().use { AnimatedWebp.read(it, AnimatedWebp.HEADER_BYTES) } }.getOrNull() ?: return@withContext null
        val playable = file.takeIf { AnimatedWebp.isAnimated(header) && AnimatedWebp.pixels(header) in 1..AnimatedWebp.MAX_PIXELS }
        animatedMemory.put(key, AnimatedEntry(length, modified, playable))
        playable
    }

    /** What [animatedFile] answered last for [kind], null when unknown, so a tile can start with it instead of waiting for the lookup. */
    fun cachedAnimatedFile(pc: Pc, app: App, kind: ArtKind): File? =
        if (!eligible(app) || com.limelight.shell.ui.TvLook.on) null else animatedMemory[memoryKey(pc, app, kind)]?.file

    private class AnimatedEntry(val length: Long, val modified: Long, val file: File?)

    private val animatedMemory = LruCache<String, AnimatedEntry>(512)

    /** Built-ins ignore old local choices; ordinary apps retain their existing local-image precedence. */
    suspend fun load(pc: Pc, app: App, kind: ArtKind): ImageBitmap? = loadResult(pc, app, kind).image

    /**
     * The image of [kind] for [app]. With the [box] it is drawn in (pixels, cropped to fill it) and an image over twice that size,
     * [ArtworkResult.drawn] is the one to draw ([SmallPictures]), made in the same decode; without [whole] that one alone is made and kept,
     * the large image never is. [titled]: false for a built-in cover too small for its title ([CoverTitle.shown]).
     */
    internal suspend fun loadResult(
        pc: Pc, app: App, kind: ArtKind, box: IntSize? = null, whole: Boolean = true, titled: Boolean = true,
    ): ArtworkResult = withContext(if (kind == ArtKind.HERO) ArtDecode.hero else ArtDecode.dispatcher) {
        val builtin = BundledArtwork.kind(app)
        val asset = if (builtin == null) null else builtin.assetPath(kind, titled) ?: return@withContext ArtworkResult(null, true)
        val key = if (asset != null) "bundled:$asset" else memoryKey(pc, app, kind)
        cachedResult(pc, app, kind, box, whole, titled)?.let { known ->
            val image = known.image
            if (known.drawn != null || box == null || image == null || SmallPictures.target(image.width, image.height, box) == null) return@withContext known
        }
        val file = if (asset == null) file(pc, app, kind).takeIf { it.exists() && it.length() > 0L } ?: return@withContext ArtworkResult(null, true) else null
        val small = box != null && (file == null || imageBounds(file.path).let { SmallPictures.target(it.width, it.height, box) } != null)
        val decoded = when {
            asset != null -> openAsset(appContext, asset).use { input ->
                checkNotNull(decodeImageStream(input)) { "Invalid bundled artwork: $asset" } // l10n-ignore
            }
            small -> decodeReadable(file!!, kind)
            else -> decode(file!!, kind)
        } ?: return@withContext ArtworkResult(null, true)
        val result = ArtworkResult(decoded, resolved = true, bundledAsset = asset)
        if (!small) return@withContext result.also { memory.put(key, it) }
        val made = SmallPictures.split(decoded, box, whole && memory.get(key) == null)
        val image = memory.get(key)?.image ?: made.whole?.also { memory.put(key, result.copy(image = it)) }
        made.drawn?.let { memory.put(drawnKey(key, box), result.copy(image = it)) }
        result.copy(image = image ?: made.drawn, drawn = made.drawn)
    }

    /** [app]'s still logo decoded for a box of [boxWidth] x [boxHeight] pixels, larger than the title's ([decodeLogo]); null when there is none. */
    internal suspend fun largeLogo(pc: Pc, app: App, boxWidth: Float, boxHeight: Float): ImageBitmap? = withContext(ArtDecode.dispatcher) {
        if (BundledArtwork.kind(app) != null) return@withContext null
        val key = largeLogoKey(pc, app)
        memory.get(key)?.let { return@withContext it.image }
        val file = file(pc, app, ArtKind.LOGO)
        if (!file.exists() || file.length() == 0L) return@withContext null
        runCatching { decodeLogo(file, boxWidth, boxHeight) }.getOrNull()?.also { memory.put(key, ArtworkResult(it, resolved = true)) }
    }

    private fun largeLogoKey(pc: Pc, app: App) = memoryKey(pc, app, ArtKind.LOGO) + "/large"

    /** Whether a background lookup is expected to produce artwork for [app]: SteamGridDB is on, automatic and the game is not built in. */
    fun lookupExpected(app: App): Boolean = enabled && automatic && eligible(app)

    private val settledGames = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** [settled] when it is already known without reading a file. */
    fun lookupSettledCached(pc: Pc, app: App): Boolean = "${pc.uuid}/${app.id}" in settledGames

    /**
     * Whether the lookup of [app] has finished: the game was matched and all its images stored (or the game was not found), so the
     * images on disk are final. Reads a file the first time.
     */
    fun lookupSettled(pc: Pc, app: App): Boolean {
        val key = "${pc.uuid}/${app.id}"
        if (key in settledGames) return true
        val match = readMatch(pc, app) ?: return false
        if (match.id != null && match.chosen == null) return false
        settledGames.add(key)
        return true
    }

    /** The SteamGridDB game [app] is matched with, if any. */
    open fun matched(pc: Pc, app: App): SgdbGame? = readMatch(pc, app)?.let { m -> m.id?.let { SgdbGame(it, m.name.orEmpty(), m.year) } }

    /** Whether [app] has been looked up on SteamGridDB (found or not). */
    open fun searched(pc: Pc, app: App): Boolean = readMatch(pc, app) != null

    /** The SteamGridDB image used for [kind] (its id), [NONE] when left empty on purpose, null if never set. */
    open fun chosen(pc: Pc, app: App, kind: ArtKind): Int? = readMatch(pc, app)?.chosen?.get(kind.file)

    open suspend fun search(term: String): List<SgdbGame> = withContext(Dispatchers.IO) { network.withPermit { client().search(term) } }

    /** The images [kind] can be chosen from for [app]'s matched game. */
    open suspend fun choices(pc: Pc, app: App, kind: ArtKind, filters: ArtFilters = ArtFilters()): List<SgdbImage> = withContext(Dispatchers.IO) {
        if (!eligible(app)) return@withContext emptyList()
        val id = readMatch(pc, app)?.id ?: return@withContext emptyList()
        network.withPermit { client().images(id, kind, filters) }
    }

    /**
     * Downloads [app]'s images, the best-rated of each kind. The game is looked up by name the first time;
     * images already there are kept unless [refresh], which fetches all but the hand-picked ones again.
     * Returns whether a game was found.
     */
    open suspend fun fetch(pc: Pc, app: App, refresh: Boolean = false): Boolean {
        if (!eligible(app)) return false
        return busy(pc, app) { fetchNow(pc, app, refresh) }
    }

    private suspend fun fetchNow(pc: Pc, app: App, refresh: Boolean): Boolean = withContext(Dispatchers.IO) {
        lock(pc, app).withLock {
            val client = client()
            var match = readMatch(pc, app)
            if (match == null || (refresh && !match.manual)) {
                val found = network.withPermit { client.search(app.name) }.firstOrNull()
                match = if (match != null && found?.id == match.id) match else Match(found?.id, found?.name, year = found?.year)
            }
            writeMatch(pc, app, match)
            val id = match.id ?: return@withContext false
            val chosen = (match.chosen ?: emptyMap()).toMutableMap()
            val picked = match.picked ?: emptySet()
            ArtKind.entries.forEach { kind ->
                if (kind.file in picked) return@forEach
                if (!refresh && kind.file in chosen) return@forEach
                try {
                    val image = network.withPermit { client.images(id, kind) }.firstOrNull()
                    store(pc, app, kind, image, client)
                    chosen[kind.file] = image?.id ?: NONE
                } catch (e: SteamGridDbException) {
                    if (e.failure == SgdbFailure.KEY_REJECTED) throw e
                    LimeLog.info("SteamGridDB: no ${kind.file} for ${app.name}: ${e.message}") // l10n-ignore
                }
            }
            writeMatch(pc, app, match.copy(chosen = chosen))
            changed()
            true
        }
    }

    /** Matches [app] with [game] by hand and downloads its best-rated images (hand-picked ones start over). */
    open suspend fun setGame(pc: Pc, app: App, game: SgdbGame) {
        if (!eligible(app)) return
        withContext(Dispatchers.IO) {
            lock(pc, app).withLock { writeMatch(pc, app, Match(game.id, game.name, manual = true, year = game.year)) }
        }
        fetch(pc, app, refresh = true)
    }

    /** Uses [image] for [kind] (null: none, so the PC's artwork or the game's name), picked by hand. */
    open suspend fun apply(pc: Pc, app: App, kind: ArtKind, image: SgdbImage?) {
        if (!eligible(app)) return
        val key = memoryKey(pc, app, kind)
        withContext(Dispatchers.Main) { busyKinds[key] = image?.id ?: NONE }
        try {
            busy(pc, app) { applyNow(pc, app, kind, image) }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { busyKinds.remove(key) }
        }
    }

    private suspend fun applyNow(pc: Pc, app: App, kind: ArtKind, image: SgdbImage?) {
        try {
            withContext(Dispatchers.IO) {
                lock(pc, app).withLock {
                    store(pc, app, kind, image, client())
                    val match = readMatch(pc, app) ?: Match(null, null)
                    writeMatch(pc, app, match.copy(
                        chosen = (match.chosen ?: emptyMap()) + (kind.file to (image?.id ?: NONE)),
                        picked = (match.picked ?: emptySet()) + kind.file,
                    ))
                }
            }
        } finally {
            // Blocking IO may commit after the picker scope is cancelled.
            withContext(NonCancellable + Dispatchers.Main) { version.intValue++ }
        }
    }

    /** The apps of [apps] that have never been looked up. */
    fun missing(pc: Pc, apps: List<App>): List<App> = apps.filter { eligible(it) && readMatch(pc, it) == null }

    private fun store(pc: Pc, app: App, kind: ArtKind, image: SgdbImage?, client: SteamGridDbClient) {
        val file = file(pc, app, kind)
        if (image == null) file.delete() else client.download(image.url, file)
        memory.remove(memoryKey(pc, app, kind))
        if (kind == ArtKind.LOGO) memory.remove(largeLogoKey(pc, app))
        animatedMemory.remove(memoryKey(pc, app, kind))
    }

    private suspend fun changed() = withContext(Dispatchers.Main) { version.intValue++ }

    private fun client(): SteamGridDbClient {
        val key = apiKey.ifEmpty { throw SteamGridDbException(SgdbFailure.NO_KEY) }
        return SteamGridDbClient(key, http)
    }

    private fun decode(file: File, kind: ArtKind) = runCatching {
        if (kind == ArtKind.LOGO) return@runCatching decodeTitleLogo(file)
        // Uploaded to the GPU here (off the main thread) rather than on the tile's first draw
        decodeImageFile(file.path, sampleOf(file, kind), upload = true)
    }.getOrNull()

    /** [decode]'s image with pixels that can be read, for [SmallPictures]. */
    private fun decodeReadable(file: File, kind: ArtKind) = runCatching { decodeImageFile(file.path, sampleOf(file, kind)) }.getOrNull()

    /** The game background is blurred and small anyway; covers keep about their size, logos only their display box ([decodeTitleLogo]). */
    private fun sampleOf(file: File, kind: ArtKind): Int {
        val width = imageBounds(file.path).width
        val limit = if (kind == ArtKind.HERO) 1280 else 1000
        var sample = 1
        while (width / (sample * 2) >= limit) sample *= 2
        return sample
    }

    /**
     * A logo is drawn at most [LOGO_BOX_WIDTH] x [LOGO_BOX_HEIGHT] stage pixels (the home screen's title box; the launch card's is smaller), so it
     * is decoded to that box at this display's scale, aspect kept. A tall 1796 x 2161 logo is not kept as a 15 MB bitmap.
     */
    private fun decodeTitleLogo(file: File): ImageBitmap? {
        val display = displayPixels(appContext)
        val k = minOf(maxOf(display.width, display.height) / 1920f, minOf(display.width, display.height) / 1080f)
        return decodeLogo(file, LOGO_BOX_WIDTH * k * INTERFACE_SCALE_MAX, LOGO_BOX_HEIGHT * k * INTERFACE_SCALE_MAX)?.let(::forDrawing)
    }

    /**
     * The logo in [file] scaled down to fit in [boxWidth] x [boxHeight] pixels. It is halved with filtering as often as it can be: subsampling while
     * decoding a PNG only leaves pixels out, which made a logo's edges jagged, so that is left to files too large to decode whole ([LOGO_WHOLE]).
     */
    private fun decodeLogo(file: File, boxWidth: Float, boxHeight: Float): ImageBitmap? {
        val (width, height) = imageBounds(file.path)
        val target = logoSize(width, height, boxWidth, boxHeight)
        var sample = 1
        while (maxOf(width, height) / sample > LOGO_WHOLE) sample *= 2
        val image = decodeImageFile(file.path, sample) ?: return null
        return if (target == null) image else SmallPictures.halved(image, IntSize(target.first, target.second))
    }

    /** The PC id comes from the host: [HostIds.appDir] keeps the directory below [root]. */
    private fun dir(pc: Pc, app: App) = com.limelight.utils.HostIds.appDir(root, pc.uuid, app.id)
    private fun file(pc: Pc, app: App, kind: ArtKind) = artworkFile(appContext.filesDir, pc.uuid, app.id, kind).apply { parentFile?.mkdirs() }
    private fun memoryKey(pc: Pc, app: App, kind: ArtKind) = "${pc.uuid}/${app.id}/${kind.file}"

    private fun readMatch(pc: Pc, app: App): Match? = runCatching {
        val f = File(dir(pc, app), MATCH)
        if (f.exists()) gson.fromJson(f.readText(), Match::class.java) else null
    }.getOrNull()

    private fun writeMatch(pc: Pc, app: App, match: Match) {
        File(dir(pc, app).apply { mkdirs() }, MATCH).writeText(gson.toJson(match))
    }

    @Synchronized
    private fun lock(pc: Pc, app: App) = locks.getOrPut("${pc.uuid}/${app.id}") { Mutex() }

    private companion object {
        const val KEY_API = "sgdb_api_key"
        const val KEY_AUTO = "sgdb_automatic"
        const val MATCH = "match.json"
        /** Covers, wide covers, backgrounds and logos: the platform's share ([ART_MEMORY_KIB]). */
        const val MEMORY_KIB = ART_MEMORY_KIB
    }
}

/**
 * Downloads the best-rated artwork of [apps] on [pc]: only games never looked up, or all of them again
 * with [refresh] (hand-picked images stay). Stops at the first error that concerns every game (no key, a
 * rejected key) and reports it with [onError]. Returns how many games were found on SteamGridDB.
 */
suspend fun ArtworkStore.downloadAll(pc: Pc, apps: List<App>, refresh: Boolean, onError: (SteamGridDbException) -> Unit): Int {
    val todo = if (refresh) apps.filter { eligible(it) } else missing(pc, apps)
    if (todo.isEmpty() || progress.value != null) return 0
    var found = 0
    var done = 0
    var failed: SteamGridDbException? = null
    val games = Semaphore(2)
    progress.value = ArtworkProgress(0, todo.size)
    try {
        coroutineScope {
            todo.forEach { app ->
                launch {
                    games.withPermit {
                        if (failed != null) return@withPermit
                        try {
                            if (fetch(pc, app, refresh)) found++
                        } catch (e: SteamGridDbException) {
                            failed = e
                        } catch (e: IOException) {
                            LimeLog.info("SteamGridDB: ${app.name}: $e") // l10n-ignore
                        }
                        done++
                        progress.value = ArtworkProgress(done, todo.size)
                    }
                }
            }
        }
    } finally {
        progress.value = null
    }
    failed?.let(onError)
    return found
}

/** [done] of [total] games downloaded. */
data class ArtworkProgress(val done: Int, val total: Int)

val LocalArtwork = staticCompositionLocalOf<ArtworkStore> { error("ArtworkStore not provided") }

/**
 * [app]'s local or bundled artwork, or null; reloads when the store's images change. The state is
 * keyed by the app, so a caller that switches apps never sees the previous app's image (produceState
 * would keep it until the new one is loaded).
 */
@Composable
fun rememberArtwork(store: ArtworkStore, pc: Pc, app: App, kind: ArtKind): State<ImageBitmap?> {
    val result = rememberArtworkResult(store, pc, app, kind)
    return remember(result) { derivedStateOf { result.value.image } }
}

/** Which image a game tile shows, see [tileArtSource]. */
enum class TileArtSource { COVER, PLACEHOLDER, BOX_ART }

/**
 * What a game tile shows. The SteamGridDB [cover] when it exists; else, while a background lookup is [lookupExpected] and not yet
 * [lookupResolved], the placeholder (so the host's box art is never shown just to be replaced by the cover); else the host's box art.
 */
fun tileArtSource(lookupExpected: Boolean, lookupResolved: Boolean, coverFound: Boolean): TileArtSource = when {
    coverFound -> TileArtSource.COVER
    lookupExpected && !lookupResolved -> TileArtSource.PLACEHOLDER
    else -> TileArtSource.BOX_ART
}

/**
 * Whether the lookup of [app] has finished ([ArtworkStore.lookupSettled]); true at once when none is expected or it is known to be
 * done. A lookup that never finishes (offline, failed) stops counting after [LOOKUP_GIVE_UP_MS], so the box art shows then.
 */
@Composable
fun rememberLookupResolved(store: ArtworkStore, pc: Pc, app: App): State<Boolean> {
    val version = store.version.intValue
    val expected = store.lookupExpected(app)
    val state = remember(store, pc.uuid, app.id, app.name, expected) {
        mutableStateOf(!expected || store.lookupSettledCached(pc, app))
    }
    LaunchedEffect(state, version) {
        if (state.value) return@LaunchedEffect
        state.value = withContext(Dispatchers.IO) { store.lookupSettled(pc, app) }
        if (!state.value) {
            kotlinx.coroutines.delay(LOOKUP_GIVE_UP_MS)
            state.value = true
        }
    }
    return state
}

private const val LOOKUP_GIVE_UP_MS = 20_000L

/**
 * An unresolved lookup must not be treated as a confirmed missing image. [drawn]: the picture to draw instead of [image] in the box it was
 * asked for, where that is under half its size ([SmallPictures]); null where [image] itself is drawn.
 */
data class ArtworkResult(val image: ImageBitmap?, val resolved: Boolean, val bundledAsset: String? = null, val drawn: ImageBitmap? = null)

/**
 * [rememberArtwork] for a picture drawn in [box] (pixels, cropped to fill it) and nowhere larger: filtered to that size when it is under
 * half the image's ([SmallPictures]). [titled]: [ArtworkStore.loadResult].
 */
@Composable
internal fun rememberArtwork(store: ArtworkStore, pc: Pc, app: App, kind: ArtKind, box: IntSize, titled: Boolean = true): State<ImageBitmap?> {
    val result = rememberArtworkResult(store, pc, app, kind, box, whole = false, titled = titled)
    return remember(result) { derivedStateOf { result.value.run { drawn ?: image } } }
}


/** [box], [whole] and [titled]: [ArtworkStore.loadResult]. */
@Composable
fun rememberArtworkResult(
    store: ArtworkStore, pc: Pc, app: App, kind: ArtKind, box: IntSize? = null, whole: Boolean = true, titled: Boolean = true,
): State<ArtworkResult> {
    val version = store.version.intValue
    val state = remember(store, pc.uuid, app.id, app.name, BundledArtwork.kind(app), kind, box, whole, titled) {
        mutableStateOf(store.cachedResult(pc, app, kind, box, whole, titled) ?: ArtworkResult(null, false))
    }
    LaunchedEffect(state, version) { state.value = store.loadResult(pc, app, kind, box, whole, titled) }
    return state
}

/** The chosen [kind] image as an animated WebP file ([ArtworkStore.animatedFile]), null while unknown or when it is a still image. */
@Composable
fun rememberAnimatedArtwork(store: ArtworkStore, pc: Pc, app: App, kind: ArtKind): State<File?> {
    val version = store.version.intValue
    val state = remember(store, pc.uuid, app.id, app.name, kind) { mutableStateOf(store.cachedAnimatedFile(pc, app, kind)) }
    LaunchedEffect(state, version) { state.value = store.animatedFile(pc, app, kind) }
    return state
}

/** Thumbnails of the choices on the artwork screen, loaded from SteamGridDB and kept in memory. */
object Thumbnails {
    private val memory = object : LruCache<String, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }
    private val network = Semaphore(4)

    fun cached(url: String): ImageBitmap? = memory.get(url)

    /** Thumbnails found to be SteamGridDB's takedown placeholder (black, one line of text): the API does not flag them, the picture does. */
    private val removed = mutableStateMapOf<String, Boolean>()

    fun isRemoved(url: String): Boolean = removed[url] == true

    /**
     * Whether [argb] (a small downscaled thumbnail) is a placeholder rather than artwork: nearly all of it opaque pure black,
     * which real artwork, even a dark one, hardly ever is. Transparent images (logos) never qualify.
     */
    internal fun looksRemoved(argb: IntArray): Boolean {
        if (argb.isEmpty()) return false
        val black = argb.count { c -> (c ushr 24) >= 200 && ((c shr 16) and 255) < 6 && ((c shr 8) and 255) < 6 && (c and 255) < 6 }
        return black >= argb.size * 0.9
    }

    private fun checkRemoved(url: String, image: ImageBitmap) {
        if (looksRemoved(scaledPixels(image, 48, 48))) removed[url] = true
    }

    /** Where downloaded previews are kept: files, so a 100 MB animation never sits in the heap. Set once by [ArtworkStore]. */
    @Volatile private var dir: File? = null

    internal fun init(cache: File) {
        dir = File(cache, "sgdb-preview").apply { mkdirs() }
    }

    private const val MAX_PREVIEW_BYTES = 2048L * 1024 * 1024
    private const val DISK_BUDGET_BYTES = 2048L * 1024 * 1024

    private fun fileFor(url: String): File? = dir?.let { File(it, MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { b -> "%02x".format(b) }) }

    /** [url] as a file of at most [MAX_PREVIEW_BYTES] (kept on disk, the oldest files dropped past [DISK_BUDGET_BYTES]); null when it cannot be had. */
    private suspend fun download(http: OkHttpClient, url: String): File? {
        val file = fileFor(url) ?: return null
        // One download per URL: the still and the animation of a tile ask for the same file
        return locks.getOrPut(url) { kotlinx.coroutines.sync.Mutex() }.withLock { fetch(http, url, file) }
    }

    private suspend fun fetch(http: OkHttpClient, url: String, file: File): File? {
        if (file.length() > 0L) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        return network.withPermit {
            runCatching {
                http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body
                    if (body.contentLength() > MAX_PREVIEW_BYTES) return@use null
                    val tmp = File(file.path + ".part")
                    val total = body.contentLength()
                    var written = 0L
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                written += n
                                if (total > 0) progress[url] = (written.toFloat() / total).coerceIn(0f, 1f)
                                if (written > MAX_PREVIEW_BYTES) { tmp.delete(); return@use null }
                                out.write(buffer, 0, n)
                            }
                        }
                    }
                    if (!tmp.renameTo(file)) { tmp.delete(); return@use null }
                    trimDisk(file.parentFile)
                    file
                }
            }.getOrNull().also { progress.remove(url) }
        }
    }

    private fun trimDisk(folder: File?) {
        val files = folder?.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= DISK_BUDGET_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    suspend fun load(http: OkHttpClient, url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get(url)?.let { return@withContext it }
        val file = download(http, url) ?: return@withContext null
        runCatching {
            val bounds = imageBounds(file.path)
            var sample = 1
            while (bounds.width / (sample * 2) >= 520) sample *= 2
            decodeImageFile(file.path, sample)
        }.getOrNull()?.also {
            memory.put(url, it)
            runCatching { checkRemoved(url, it) }
        }
    }

    /** URLs whose file is known to be (true) or not to be (false) an animated WebP the app can play. */
    private val animatedKnown = mutableStateMapOf<String, Boolean>()

    /** Download progress 0..1 of the previews being fetched (absent: not started or its size is unknown). */
    val progress = mutableStateMapOf<String, Float>()

    private val locks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    /** The playable animation of [image] when it was already fetched (null: not known yet or none). */
    fun cachedAnimation(image: SgdbImage): File? = listOf(image.previewUrl, image.url).firstOrNull { animatedKnown[it] == true }?.let { fileFor(it)?.takeIf { f -> f.length() > 0L } }

    /** Whether [image]'s animation was tried and found nothing to play (the tile keeps its first frame). */
    fun hasNoAnimation(image: SgdbImage): Boolean = animatedKnown[image.previewUrl] == false &&
        (image.mime != "image/webp" || image.url == image.previewUrl || animatedKnown[image.url] == false)

    /**
     * The animated WebP file of [image] ([SgdbImage.animated]) to play in its tile: its preview (the full file when the
     * thumbnail is a WebM), else the full file when that is a WebP; null when neither is playable.
     */
    suspend fun loadAnimation(http: OkHttpClient, image: SgdbImage): File? = withContext(Dispatchers.IO) {
        if (!image.animated) return@withContext null
        cachedAnimation(image)?.let { return@withContext it }
        probe(http, image.previewUrl)
            ?: if (image.mime == "image/webp" && image.url != image.previewUrl) probe(http, image.url) else null
    }

    private suspend fun probe(http: OkHttpClient, url: String): File? {
        val file = download(http, url) ?: return null
        val header = runCatching { file.inputStream().use { AnimatedWebp.read(it, AnimatedWebp.HEADER_BYTES) } }.getOrNull() ?: return null
        val playable = AnimatedWebp.isAnimated(header) && AnimatedWebp.pixels(header) in 1..AnimatedWebp.MAX_PIXELS
        animatedKnown[url] = playable
        return file.takeIf { playable }
    }
}

@Composable
fun rememberThumbnail(store: ArtworkStore, url: String): State<ImageBitmap?> {
    val state = remember(url) { mutableStateOf(Thumbnails.cached(url)) }
    LaunchedEffect(state) { if (state.value == null) state.value = Thumbnails.load(store.http, url) }
    return state
}

/** The largest area a logo is drawn in, stage pixels (the home screen's title box). */
private const val LOGO_BOX_WIDTH = 900f
private const val LOGO_BOX_HEIGHT = 180f

/** The largest interface scale (130 %): the logo keeps its sharpness there. */
private const val INTERFACE_SCALE_MAX = 1.3f

/** The size an image of [width] x [height] is kept at to fit in [boxWidth] x [boxHeight], aspect kept; null when it already fits. */
internal fun logoSize(width: Int, height: Int, boxWidth: Float, boxHeight: Float): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val scale = minOf(boxWidth / width, boxHeight / height)
    if (scale >= 1f) return null
    return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
}

/** The largest power-of-two decode subsampling that still leaves an image of [width] x [height] at least [targetWidth] x [targetHeight]. */
internal fun sampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Int {
    var sample = 1
    while (width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight) sample *= 2
    return sample
}

/** The longest side a logo is decoded whole at, pixels. */
private const val LOGO_WHOLE = 4096

/** The sizes an image of [width] x [height] is scaled down through to [targetWidth] x [targetHeight]: halves, so filtering takes in every pixel, then the target. */
internal fun halvings(width: Int, height: Int, targetWidth: Int, targetHeight: Int): List<Pair<Int, Int>> = buildList {
    var w = width
    var h = height
    while (w / 2 >= targetWidth && h / 2 >= targetHeight) {
        w /= 2
        h /= 2
        add(w to h)
    }
    if (w != targetWidth || h != targetHeight) add(targetWidth to targetHeight)
}

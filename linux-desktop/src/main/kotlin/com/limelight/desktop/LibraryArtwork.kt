// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

internal data class LibraryArtData(val images: Map<String, ByteArray> = emptyMap(), val detail: String? = null) {
    fun decode(): LibraryPresentation {
        val decoded = images.mapNotNull { (kind, bytes) -> runCatching { kind to decodeLibraryImage(bytes, kind) }.getOrNull() }.toMap()
        return LibraryPresentation(decoded, detail)
    }
}
data class LibraryPresentation(val images: Map<String, ImageBitmap> = emptyMap(), val detail: String? = null)

/** Android SteamGridDb/IgdbMetadataClient HTTP contracts, adapted to XDG and bounded static images. */
internal class LibraryArtwork(
    private val key: String = System.getenv("DELOS_STEAMGRIDDB_API_KEY").orEmpty(),
    private val metadataBase: String = System.getenv("DELOS_METADATA_URL").orEmpty(),
    private val cache: Path = Path.of(System.getenv("XDG_CACHE_HOME") ?: "${System.getProperty("user.home")}/.cache", "delos", "library-art-v1"),
    private val sgdbBase: String = "https://www.steamgriddb.com/api/v2",
) {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()
    private val generation = java.util.concurrent.atomic.AtomicLong()
    fun cancel() { generation.incrementAndGet(); http.dispatcher.cancelAll() }
    fun configured(): Boolean = key.isNotBlank() || validService(metadataBase)
    fun load(title: String): LibraryArtData {
        val token = generation.get()
        fun checkActive() { if (token != generation.get()) throw java.util.concurrent.CancellationException("Artwork request superseded") }
        val id = digest(title.lowercase(java.util.Locale.ROOT))
        val manifestFile = cache.resolve("$id.json")
        val old = read(manifestFile)?.let { runCatching { JsonParser.parseString(String(it)).asJsonObject }.getOrNull() }
        var manifest = old ?: JsonObject()
        val now = System.currentTimeMillis()
        fun due(provider: String): Boolean {
            val checked = runCatching { manifest.get(provider + "Checked")?.asLong ?: 0L }.getOrDefault(0L)
            val retry = runCatching { manifest.get(provider + "RetryAt")?.asLong ?: 0L }.getOrDefault(0L)
            return now - checked >= 86_400_000 && now >= retry
        }
        val sgdbNeeded = key.isNotBlank() && due("sgdb")
        val igdbNeeded = validService(metadataBase) && due("igdb")
        if (sgdbNeeded || igdbNeeded) {
            val updated = manifest.deepCopy()
            if (sgdbNeeded) runCatching {
                val results = json("$sgdbBase/search/autocomplete/" + title.toHttpSegment(), true).getAsJsonArray("data")
                val game = results?.filter { it.asJsonObject.get("name")?.asString.equals(title, true) }?.singleOrNull()?.asJsonObject
                if (game != null) for ((kind, endpoint, dimensions) in listOf(
                    Triple("cover", "grids", "600x900"), Triple("wide", "grids", "920x430"),
                    Triple("hero", "heroes", "1920x620"), Triple("logo", "logos", ""))) {
                    checkActive()
                    val url = "$sgdbBase/$endpoint/game/${game.get("id").asInt}".toHttpUrl().newBuilder()
                        .addQueryParameter("types", "static").addQueryParameter("nsfw", "false").addQueryParameter("humor", "false")
                    if (dimensions.isNotEmpty()) url.addQueryParameter("dimensions", dimensions)
                    val image = json(url.build().toString(), true).getAsJsonArray("data")?.firstOrNull()?.asJsonObject
                    val location = image?.get("url")?.asString
                    if (location != null && validImage(location)) updated.addProperty(kind, location)
                }
                updated.addProperty("sgdbChecked", now)
            }.onFailure { checkActive(); updated.addProperty("sgdbRetryAt", now + 60_000) }
            checkActive()
            if (igdbNeeded) runCatching {
                val url = metadataBase.trimEnd('/').toHttpUrl().newBuilder().addPathSegments("v1/igdb/games")
                    .addQueryParameter("search", title.take(128)).build()
                val games = request(url.toString(), false, 1024 * 1024).let { JsonParser.parseString(String(it)).asJsonArray }
                val game = games.filter { it.asJsonObject.get("name")?.asString.equals(title, true) }.singleOrNull()?.asJsonObject
                if (game != null) {
                    val year = game.get("first_release_date")?.takeUnless { it.isJsonNull }?.asLong?.let {
                        java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneOffset.UTC).year.toString()
                    }
                    val genres = game.getAsJsonArray("genres")?.take(2)?.mapNotNull { it.asJsonObject.get("name")?.asString }.orEmpty()
                    val summary = game.get("summary")?.takeUnless { it.isJsonNull }?.asString?.take(350)
                    updated.addProperty("detail", (listOfNotNull(year) + genres + listOfNotNull(summary)).joinToString(" · "))
                }
                updated.addProperty("igdbChecked", now)
            }.onFailure { checkActive(); updated.addProperty("igdbRetryAt", now + 60_000) }
            checkActive()
            // Failed providers do not replace a successful cache with an empty result.
            if (updated != manifest) { write(manifestFile, updated.toString().toByteArray()); manifest = updated }
        }
        val images = mutableMapOf<String, ByteArray>()
        for (kind in listOf("cover", "wide", "hero", "logo")) {
            checkActive()
            val url = manifest.get(kind)?.asString ?: continue
            val file = cache.resolve("$id-$kind-${digest(url)}.img")
            val bytes = read(file) ?: runCatching {
                if (!validImage(url)) return@runCatching null
                request(url, false, MAX_BYTES).also { write(file, it) }
            }.getOrNull()
            if (bytes != null) images[kind] = bytes
        }
        checkActive()
        runCatching { trimImages() }
        return LibraryArtData(images, manifest.get("detail")?.asString)
    }
    private fun trimImages() {
        if (!Files.isDirectory(cache)) return
        val files = Files.list(cache).use { paths -> paths.filter { it.fileName.toString().endsWith(".img") }.toList() }
        var total = files.sumOf { Files.size(it) }
        for (file in files.sortedBy { Files.getLastModifiedTime(it).toMillis() }) {
            if (total <= 128L * 1024 * 1024) break
            val size = Files.size(file); Files.deleteIfExists(file); total -= size
        }
    }
    private fun json(url: String, authenticated: Boolean) = JsonParser.parseString(String(request(url, authenticated, 1024 * 1024))).asJsonObject
    private fun request(url: String, authenticated: Boolean, max: Int): ByteArray {
        val builder = Request.Builder().url(url).header("Accept", if (max == MAX_BYTES) "image/*" else "application/json")
        if (authenticated) builder.header("Authorization", "Bearer $key")
        http.newCall(builder.build()).execute().use { response ->
            check(response.isSuccessful) { "Artwork provider HTTP ${response.code}" }
            require(response.body.contentLength() <= max)
            return response.body.byteStream().use { input -> input.readNBytes(max + 1).also { require(it.size <= max) } }
        }
    }
    private fun read(file: Path): ByteArray? = runCatching {
        if (Files.isRegularFile(file) && Files.size(file) in 1..MAX_BYTES.toLong()) Files.readAllBytes(file) else null
    }.getOrNull()
    private fun write(file: Path, bytes: ByteArray) {
        Files.createDirectories(cache)
        val temporary = Files.createTempFile(cache, ".art-", ".tmp")
        try {
            Files.write(temporary, bytes)
            try { Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, file, REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(temporary) }
    }
    companion object {
        const val MAX_BYTES = 16 * 1024 * 1024
        fun validService(url: String) = runCatching { val u = url.toHttpUrl(); u.scheme == "https" || u.host in listOf("localhost", "127.0.0.1", "::1") }.getOrDefault(false)
        fun validImage(url: String) = runCatching { val u = url.toHttpUrl(); u.scheme == "https" && (u.host == "steamgriddb.com" || u.host.endsWith(".steamgriddb.com")) }.getOrDefault(false)
        private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
        private fun String.toHttpSegment() = "https://localhost/".toHttpUrl().newBuilder().addPathSegment(take(128)).build().encodedPath.removePrefix("/")
    }
}

internal fun artworkWindow(ids: List<Int>, selected: Int?, radius: Int = 8): Set<Int> {
    val index = ids.indexOf(selected).coerceAtLeast(0)
    return ids.subList((index - radius).coerceAtLeast(0), (index + radius + 1).coerceAtMost(ids.size)).toSet()
}

/** Bound decoded textures by their presentation role, independent of provider file dimensions. */
internal fun decodeLibraryImage(bytes: ByteArray, kind: String): ImageBitmap {
    val image = Image.makeFromEncoded(bytes)
    try {
        require(image.width in 1..4096 && image.height in 1..4096 && image.width.toLong() * image.height <= 16_777_216)
        val (maxW, maxH) = when (kind) { "hero" -> 1920 to 1080; "wide" -> 988 to 450; "logo" -> 600 to 180; else -> 300 to 450 }
        val scale = minOf(1f, maxW.toFloat() / image.width, maxH.toFloat() / image.height)
        val w = (image.width * scale).toInt().coerceAtLeast(1); val h = (image.height * scale).toInt().coerceAtLeast(1)
        org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { surface ->
            surface.canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()))
            return surface.makeImageSnapshot().toComposeImageBitmap()
        }
    } finally { image.close() }
}

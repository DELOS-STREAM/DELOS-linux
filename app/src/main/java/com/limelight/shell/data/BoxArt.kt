package com.limelight.shell.data

import com.limelight.shell.platform.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.platform.LruCache
import com.limelight.LimeLog
import com.limelight.binding.PlatformBinding
import com.limelight.nvstream.http.NvHTTP
import com.limelight.utils.CacheHelper
import com.limelight.utils.ServerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Cover images from the PC ("box art"), with the classic UI's disk cache (cache/boxart/<pc>/<app>.png),
 * so both UIs share it. SteamGridDB images come in step 6.8.
 */
class BoxArtCache(context: Context, private val uniqueId: () -> String?) {
    private val app = context.applicationContext
    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_KIB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }
    private val network = Semaphore(3)

    fun cached(pc: Pc, app: App): ImageBitmap? = memory.get(key(pc, app))

    suspend fun load(pc: Pc, app: App): ImageBitmap? {
        val key = key(pc, app)
        memory.get(key)?.let { return it }
        val file = file(pc, app)
        val image = withContext(ArtDecode.dispatcher) { decode(file) }
            ?: withContext(Dispatchers.IO) { download(pc, app, file) }?.let { withContext(ArtDecode.dispatcher) { decode(file) } }
        return image?.also { memory.put(key, it) }
    }

    /** [loadResult]'s answer as far as it is in memory; the whole cover alone stands in for the one for [box]. */
    internal fun cachedResult(pc: Pc, app: App, box: IntSize, whole: Boolean): ArtworkResult? {
        val image = memory.get(key(pc, app))
        val drawn = memory.get(drawnKey(pc, app, box))
        return if (image == null && (whole || drawn == null)) null else ArtworkResult(image ?: drawn, resolved = true, drawn = drawn)
    }

    /** [load] for a cover drawn in [box] ([ArtworkStore.loadResult]): without [whole] only the picture for the box is kept. */
    internal suspend fun loadResult(pc: Pc, app: App, box: IntSize, whole: Boolean): ArtworkResult? {
        val known = cachedResult(pc, app, box, whole)
        if (known != null && (known.drawn != null || known.image!!.let { SmallPictures.target(it.width, it.height, box) } == null)) return known
        val file = file(pc, app)
        val made = withContext(ArtDecode.dispatcher) { split(file, box, whole && known == null) }
            ?: withContext(Dispatchers.IO) { download(pc, app, file) }?.let { withContext(ArtDecode.dispatcher) { split(file, box, whole) } }
            ?: return known
        made.whole?.let { memory.put(key(pc, app), it) }
        made.drawn?.let { memory.put(drawnKey(pc, app, box), it) }
        return ArtworkResult(known?.image ?: made.whole ?: made.drawn, resolved = true, drawn = made.drawn)
    }

    private fun split(file: File, box: IntSize, whole: Boolean): SmallPictures.Made? {
        val bounds = if (readable(file)) imageBounds(file.path) else return null
        if (SmallPictures.target(bounds.width, bounds.height, box) == null) return decode(file)?.let { SmallPictures.Made(it, null) }
        return runCatching { decodeImageFile(file.path) }.getOrNull()?.let { SmallPictures.split(it, box, whole) }
    }

    private fun readable(file: File) = file.exists() && file.length() in 1..MAX_FILE_BYTES

    private fun decode(file: File): ImageBitmap? =
        if (readable(file)) runCatching { decodeImageFile(file.path, upload = true) }.getOrNull() else null

    private fun file(pc: Pc, app: App) = CacheHelper.openPath(false, this.app.cacheDir, "boxart", pc.uuid, "${app.id}.png")

    /** Fetches the box art into [file]; true when it was written. */
    private suspend fun download(pc: Pc, app: App, file: File): Boolean? = network.withPermit {
        val id = uniqueId() ?: return@withPermit null
        try {
            val http = NvHTTP(
                ServerHelper.getCurrentAddressFromComputer(pc.details), pc.details.httpsPort, id, pc.details.serverCert,
                PlatformBinding.getCryptoProvider(this.app),
            )
            http.getBoxArt(app.nvApp).use { input ->
                CacheHelper.openCacheFileForOutput(this.app.cacheDir, "boxart", pc.uuid, "${app.id}.png").use { out ->
                    CacheHelper.writeInputStreamToOutputStream(input, out, MAX_FILE_BYTES)
                }
            }
            true
        } catch (e: Exception) {
            LimeLog.info("New UI: no box art for ${app.name}: $e") // l10n-ignore
            file.delete()
            null
        }
    }

    private fun key(pc: Pc, app: App) = "${pc.uuid}/${app.id}"
    private fun drawnKey(pc: Pc, app: App, box: IntSize) = "${key(pc, app)}/${box.width}x${box.height}"

    private companion object {
        /** About 60 covers at 600×800. */
        const val MEMORY_KIB = 120 * 1024
        const val MAX_FILE_BYTES = 5L * 1024 * 1024
    }
}

val LocalBoxArt = staticCompositionLocalOf<BoxArtCache> { error("BoxArtCache not provided") }

/**
 * The cover of [app], loaded in the background; null until it is there (or if the PC has none).
 * The state is keyed by the app, so a caller that switches apps never sees the previous app's cover.
 * With [load] false nothing is fetched or decoded (a memory-cached image still shows).
 */
@Composable
fun rememberBoxArt(cache: BoxArtCache, pc: Pc, app: App, load: Boolean = true): State<ImageBitmap?> {
    val builtin = BundledArtwork.kind(app) != null
    val state = remember(pc.uuid, app.id, builtin) {
        mutableStateOf(if (builtin) null else cache.cached(pc, app))
    }
    LaunchedEffect(state, load) {
        if (load && !builtin && state.value == null) state.value = cache.load(pc, app)
    }
    return state
}

/** [rememberBoxArt] for a cover drawn in [box] (pixels, cropped to fill it): what [BoxArtCache.loadResult] makes for it; null until it is there. */
@Composable
internal fun rememberBoxArtResult(cache: BoxArtCache, pc: Pc, app: App, box: IntSize, whole: Boolean, load: Boolean = true): State<ArtworkResult?> {
    val builtin = BundledArtwork.kind(app) != null
    val state = remember(pc.uuid, app.id, builtin, box, whole) {
        mutableStateOf(if (builtin) null else cache.cachedResult(pc, app, box, whole))
    }
    LaunchedEffect(state, load) {
        if (load && !builtin) state.value = cache.loadResult(pc, app, box, whole)
    }
    return state
}

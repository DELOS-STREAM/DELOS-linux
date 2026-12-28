package com.limelight.shell.data

import com.limelight.shell.platform.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.LruCache
import com.google.gson.JsonParser
import com.limelight.LimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The avatar illustrations bundled under `assets/avatars` (from `tools/avatars/import.py`, or the fallback `tools/avatars/generate.py`), decoded
 * at their full 384 px off the main thread and kept in memory: all sixteen fit, so a picker or a badge
 * never decodes the same one twice. An asset that is missing is looked for once only, so a bundle that
 * lacks an image costs no repeated reads and log lines: its badge keeps the font icon. A small badge draws its own size of them
 * ([rememberSmallPicture]).
 */
internal object AvatarImages {
    private const val DIRECTORY = "avatars"

    /** Sixteen 384 x 384 bitmaps are 9 MiB. */
    private const val MEMORY_KIB = 10 * 1024

    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_KIB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    /** Assets that are not in the bundle (or cannot be decoded); never looked for again. */
    private val missing = ConcurrentHashMap.newKeySet<String>()

    fun cached(asset: String): ImageBitmap? = memory.get(asset)

    /** The decoded [asset] (a file name under assets/avatars); null if it is missing or invalid. */
    suspend fun load(context: Context, asset: String): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get(asset)?.let { return@withContext it }
        if (asset in missing) return@withContext null
        try {
            val image = openAsset(context, "$DIRECTORY/$asset").use { decodeImageStream(it) }
            if (image == null) missing.add(asset) else memory.put(asset, image)
            image
        } catch (e: Exception) {
            missing.add(asset)
            LimeLog.warning("New UI: no avatar image $asset: $e") // l10n-ignore
            null
        }
    }
}

/**
 * The illustration of an avatar's [asset], loaded in the background: null until it is there (it is there
 * at once when it was shown before) and null for good if the asset is missing or [asset] is null.
 */
@Composable
fun rememberAvatarImage(asset: String?): State<ImageBitmap?> {
    val context = LocalContext.current.applicationContext
    val state = remember(asset) { mutableStateOf(asset?.let(AvatarImages::cached)) }
    LaunchedEffect(asset) {
        if (asset != null && state.value == null) state.value = AvatarImages.load(context, asset)
    }
    return state
}

/**
 * The badge colors of an imported (generated) avatar: [c0] in the radial gradient's center, [c1] at its
 * edge. Avatars without an entry (not imported yet) keep the gradient of their hue.
 */
@Immutable
data class AvatarGradient(val c0: Color, val c1: Color)

/**
 * `assets/avatars/avatars.json` (written by `tools/avatars/import.py`, one entry per imported avatar):
 * `{"fox": {"c0": "#rrggbb", "c1": "#rrggbb"}}`, keyed by the avatar's file name without `.webp`. Parsed once,
 * at first use; a missing or broken file means no avatar has colors of its own.
 */
internal object AvatarGradients {
    private const val FILE = "avatars/avatars.json"

    @Volatile
    private var loaded: Map<String, AvatarGradient>? = null

    /** The gradients keyed by slug; throws [IllegalArgumentException] on anything that is not valid. */
    fun parse(json: String): Map<String, AvatarGradient> {
        val root = try { JsonParser.parseString(json).asJsonObject } catch (e: RuntimeException) {
            throw IllegalArgumentException("avatars.json is not a JSON object: $e")
        }
        return root.entrySet().associate { (slug, value) ->
            val entry = try { value.asJsonObject } catch (e: RuntimeException) {
                throw IllegalArgumentException("$slug is not an object")
            }
            slug to AvatarGradient(color(slug, entry, "c0"), color(slug, entry, "c1"))
        }
    }

    private fun color(slug: String, entry: com.google.gson.JsonObject, key: String): Color {
        val text = entry.get(key)?.takeIf { it.isJsonPrimitive }?.asString
        require(text != null && HEX.matches(text)) { "$slug.$key is not #rrggbb: $text" }
        return Color(0xFF000000L or text.substring(1).toLong(16))
    }

    private val HEX = Regex("#[0-9a-f]{6}")

    private fun all(context: Context): Map<String, AvatarGradient> {
        loaded?.let { return it }
        synchronized(this) {
            loaded?.let { return it }
            val result = try {
                parse(openAsset(context, FILE).use { it.readBytes().toString(Charsets.UTF_8) })
            } catch (e: Exception) {
                LimeLog.warning("New UI: no avatar colors: $e") // l10n-ignore
                emptyMap()
            }
            loaded = result
            return result
        }
    }

    /** The colors of the avatar whose image is [asset] (a file name under assets/avatars), or null. */
    fun of(context: Context, asset: String?): AvatarGradient? = asset?.let { all(context)[it.removeSuffix(".webp")] }
}

/**
 * The imported colors of [asset]'s avatar, null for an avatar that is not imported (it keeps its hue gradient). The few
 * hundred bytes of json are read on first use and cached for good, so a badge never starts with the
 * wrong color and changes it afterwards.
 */
@Composable
fun rememberAvatarGradient(asset: String?): AvatarGradient? {
    val context = LocalContext.current.applicationContext
    return remember(asset) { AvatarGradients.of(context, asset) }
}

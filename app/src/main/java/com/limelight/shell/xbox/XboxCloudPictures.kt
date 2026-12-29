package com.limelight.shell.xbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.data.ArtDecode
import com.limelight.shell.data.decodeImageFile
import com.limelight.shell.data.decodeImageFitted
import com.limelight.shell.data.imageBounds
import com.limelight.shell.data.PlaytimeFormat
import com.limelight.shell.platform.LruCache
import com.limelight.shell.platform.ShellText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.xbox.CloudDetails
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.CloudPlayTime
import com.limelight.xbox.XboxLibrary
import java.io.File
import java.util.Locale
import kotlinx.coroutines.withContext

/**
 * The size a [source] picture is decoded to for [width] pixels: no larger than it is shown, never larger than it is. Within a tenth of its own
 * size it stays whole: another scaling would only soften it.
 */
internal fun fittedSize(source: IntSize, width: Int): IntSize =
    if (width <= 0 || width >= source.width * .9f) source else IntSize(width, (source.height.toLong() * width / source.width).toInt().coerceAtLeast(1))

/** The decoded pictures of the cloud's games. A picture that is here shows in the very frame it is asked for. */
internal object XboxCloudPictures {
    // The large ones apart: one background is as large as eight covers and would push out the ones the grid goes back to
    private val covers = Memory(64 * 1024)
    private val wide = Memory(24 * 1024)
    private fun memory(kind: CloudPicture) = if (kind == CloudPicture.COVER) covers else wide

    private class Memory(most: Int) : LruCache<String, Kept>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceAtMost(most)) {
        override fun sizeOf(key: String, value: Kept) = value.image.width * value.image.height * 4 / 1024
    }

    /** The app is behind a stream or another app: what is not on the screen comes from the device again. */
    fun release() {
        covers.trimToSize(0)
        wide.trimToSize(0)
    }

    /** [whole]: there is no larger one. */
    private class Kept(val image: ImageBitmap, val whole: Boolean)

    private fun key(address: String, kind: CloudPicture) = "${kind.name} $address"

    fun cached(address: String, kind: CloudPicture): ImageBitmap? = memory(kind).get(key(address, kind))?.image

    /** The decoded picture when it is large enough for [width] pixels. */
    private fun fitting(address: String, kind: CloudPicture, width: Int): ImageBitmap? = memory(kind).get(key(address, kind))?.takeIf { it.whole || width in 1..it.image.width }?.image

    /** The picture at [address], no wider than needed for [width] pixels; null when it cannot be had. */
    suspend fun load(library: XboxLibrary, address: String, kind: CloudPicture, width: Int): ImageBitmap? {
        fitting(address, kind, width)?.let { return it }
        val file = library.kept(address, kind) ?: library.picture(address, kind) ?: return null
        return withContext(if (kind == CloudPicture.WIDE) ArtDecode.hero else ArtDecode.dispatcher) { decode(file, width) }?.also { memory(kind).put(key(address, kind), it) }?.image
    }

    private fun decode(file: File, width: Int): Kept? {
        val bounds = imageBounds(file.path)
        if (bounds.width <= 0) return null
        val size = fittedSize(bounds, width)
        val whole = size == bounds
        return (if (whole) decodeImageFile(file.path, upload = true) else decodeImageFitted(file.path, size.width, size.height))?.let { Kept(it, whole) }
    }
}

/** The picture at [address] as wide as [width] pixels need it: at once when it is decoded, a smaller one until then; null while it is on its way and where there is none. */
@Composable
internal fun rememberCloudPicture(library: XboxLibrary, address: String?, kind: CloudPicture, width: Int): State<ImageBitmap?> {
    val state = remember(library, address, kind) { mutableStateOf(address?.let { XboxCloudPictures.cached(it, kind) }) }
    LaunchedEffect(state, width) { if (address != null) XboxCloudPictures.load(library, address, kind, width)?.let { state.value = it } }
    return state
}

/** The full records asked for while the app runs, in the language they were asked for in; one that could not be had is asked for again the next time. */
internal object XboxCloudRecords {
    private val known = object : LruCache<String, CloudDetails>(400) {}

    fun cached(id: String): CloudDetails? = known.get(key(id))

    private fun key(id: String) = "${Locale.getDefault().toLanguageTag()} $id"

    suspend fun of(library: XboxLibrary, id: String): CloudDetails? = cached(id) ?: library.details(id)?.also { known.put(key(id), it) }
}

/** How long DELOS streamed the game [id]; null: never. */
@Composable
internal fun rememberPlayed(library: XboxLibrary, id: String): CloudPlayTime? {
    val changes by library.playedChanges.collectAsStateWithLifecycle()
    return remember(library, id, changes) { library.played(id) }
}

/** "42 min", "3.5 h". */
internal fun playedText(res: ShellText, time: CloudPlayTime): String = PlaytimeFormat.parts(res, time.millis, short = true).let { "${it.number} ${it.unit}" }

@Composable
internal fun rememberCloudDetails(library: XboxLibrary, id: String): State<CloudDetails?> =
    produceState(XboxCloudRecords.cached(id), library, id) { if (value == null) value = XboxCloudRecords.of(library, id) }

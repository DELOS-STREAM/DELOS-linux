package com.limelight.shell.xbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.shell.data.ArtDecode
import com.limelight.shell.data.decodeImageFile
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
import kotlinx.coroutines.withContext

/** The decoded pictures of the cloud's games. A picture that is here shows in the very frame it is asked for. */
internal object XboxCloudPictures {
    private val memory = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / 6).toInt().coerceAtMost(96 * 1024)) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    private fun key(address: String, kind: CloudPicture) = "${kind.name} $address"

    fun cached(address: String, kind: CloudPicture): ImageBitmap? = memory.get(key(address, kind))

    /** The picture at [address], no wider than needed for [width] pixels; null when it cannot be had. */
    suspend fun load(library: XboxLibrary, address: String, kind: CloudPicture, width: Int): ImageBitmap? {
        cached(address, kind)?.let { return it }
        val file = library.kept(address, kind) ?: library.picture(address, kind) ?: return null
        return withContext(if (kind == CloudPicture.WIDE) ArtDecode.hero else ArtDecode.dispatcher) { decode(file, width) }?.also { memory.put(key(address, kind), it) }
    }

    private fun decode(file: File, width: Int): ImageBitmap? {
        val bounds = imageBounds(file.path)
        if (bounds.width <= 0) return null
        var sample = 1
        while (width > 0 && bounds.width / (sample * 2) >= width) sample *= 2
        return decodeImageFile(file.path, sample, upload = true)
    }
}

/** The picture at [address] as wide as [width] pixels need it: at once when it is decoded; null while it is on its way and where there is none. */
@Composable
internal fun rememberCloudPicture(library: XboxLibrary, address: String?, kind: CloudPicture, width: Int): State<ImageBitmap?> {
    val state = remember(library, address, kind) { mutableStateOf(address?.let { XboxCloudPictures.cached(it, kind) }) }
    LaunchedEffect(state, width) { if (state.value == null && address != null) state.value = XboxCloudPictures.load(library, address, kind, width) }
    return state
}

/** The full records asked for while the app runs; one that could not be had is asked for again the next time. */
internal object XboxCloudRecords {
    private val known = object : LruCache<String, CloudDetails>(400) {}

    fun cached(id: String): CloudDetails? = known.get(id)

    suspend fun of(library: XboxLibrary, id: String): CloudDetails? = cached(id) ?: library.details(id)?.also { known.put(id, it) }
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

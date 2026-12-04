// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.ui.graphics.asComposeImageBitmap
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.EventQueue
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * The stream menu's screenshot on DELOS for Linux (Android: StreamScreenshot.kt). Only the video is copied, at the stream's own size,
 * at its next draw ([FfmpegVideoRenderer.copyNextPicture]); the picture goes to the capture effect, then is saved as a PNG named
 * DELOS_<ms>.png in the Pictures folder's DELOS folder (Android: Pictures/DELOS in MediaStore), which is the XDG pictures directory
 * on Linux. As on Android the file appears only once its PNG is complete, and a capture asked for while one runs is ignored.
 */
internal object StreamScreenshot {
    private val busy = AtomicBoolean(false)

    /**
     * Copies [renderer]'s picture: [onPicture] gets the 8-bit picture and where it is drawn in the window (the capture effect bends it;
     * it must not close it), then [onResult] whether it was saved; both on the UI thread. [directory]: where the picture goes.
     */
    fun capture(renderer: FfmpegVideoRenderer, onPicture: (StreamBitmap, StreamRect) -> Unit, onResult: (Boolean) -> Unit,
                directory: () -> File = { picturesDirectory() }, nowMs: () -> Long = System::currentTimeMillis) {
        if (renderer.frame.value == null) {
            onResult(false)
            return
        }
        if (!busy.compareAndSet(false, true)) return
        val answered = AtomicBoolean(false)
        fun finish(saved: Boolean) = EventQueue.invokeLater {
            busy.set(false)
            onResult(saved)
        }
        // A window that stops drawing (minimised, or its GPU route failed) never draws the copy: the screenshot fails then
        val timeout = java.util.Timer("DELOS screenshot", true)
        timeout.schedule(object : java.util.TimerTask() {
            override fun run() {
                if (answered.compareAndSet(false, true)) finish(false)
            }
        }, COPY_TIMEOUT_MS)
        renderer.copyNextPicture { bitmap, where ->
            timeout.cancel()
            if (!answered.compareAndSet(false, true)) {
                bitmap?.close()
                return@copyNextPicture
            }
            if (bitmap == null) {
                finish(false)
                return@copyNextPicture
            }
            val rect = StreamRect(where.left.roundToInt(), where.top.roundToInt(), where.right.roundToInt(), where.bottom.roundToInt())
            // Out of the draw: the effect starts with a state change, which belongs to the UI thread's next turn
            EventQueue.invokeLater { onPicture(bitmap.asComposeImageBitmap(), rect) }
            Thread({ finish(save(bitmap, directory(), nowMs())) }, "DELOS screenshot save").apply { isDaemon = true }.start()
        }
    }

    /** Writes [bitmap] as DELOS_<[timestampMs]>.png into [directory]; the name appears only once the whole PNG is written. */
    fun save(bitmap: Bitmap, directory: File, timestampMs: Long): Boolean = runCatching {
        val png = Image.makeFromBitmap(bitmap).use { it.encodeToData(EncodedImageFormat.PNG) }?.use { it.bytes } ?: return false
        Files.createDirectories(directory.toPath())
        val target = File(directory, fileName(timestampMs)).toPath()
        val pending = Files.createTempFile(directory.toPath(), ".DELOS_", ".png.part")
        try {
            Files.write(pending, png)
            Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(pending)
        }
        DiagLog.i("Stream", "Screenshot saved: ${target.fileName}") // l10n-ignore
        true
    }.onFailure { DiagLog.e("Stream", "The screenshot could not be saved", it) }.getOrDefault(false) // l10n-ignore

    /** Android's MediaStore DISPLAY_NAME of a screenshot (screenshotValues). */
    fun fileName(timestampMs: Long) = "DELOS_$timestampMs.png"

    /**
     * Pictures/DELOS (Android's RELATIVE_PATH) under the user's pictures directory: XDG_PICTURES_DIR from user-dirs.dirs (in
     * $XDG_CONFIG_HOME, else ~/.config), else ~/Pictures. A pictures directory set to the home directory itself is unset (the
     * xdg-user-dirs rule), as is one that is not absolute.
     */
    fun picturesDirectory(env: Map<String, String> = System.getenv(), home: String = System.getProperty("user.home")): File {
        val config = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() && File(it).isAbsolute } ?: "$home/.config"
        val dirs = File(config, "user-dirs.dirs")
        val pictures = runCatching { dirs.readLines() }.getOrDefault(emptyList()).asSequence()
            .map(String::trim)
            .filter { it.startsWith("XDG_PICTURES_DIR=") }
            .map { it.substringAfter('=').trim().removeSurrounding("\"").replace("\$HOME", home) }
            .lastOrNull()
            ?.takeIf { File(it).isAbsolute && File(it).canonicalPath != File(home).canonicalPath }
        return File(pictures ?: "$home/Pictures", "DELOS")
    }

    /** How long the copy may wait for the window's next draw. */
    const val COPY_TIMEOUT_MS = 3_000L
}

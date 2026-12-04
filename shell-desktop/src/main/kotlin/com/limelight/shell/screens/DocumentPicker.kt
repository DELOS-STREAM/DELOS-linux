package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** A file the user picked in the desktop's file dialog. */
internal class PickedDocument(private val file: File) {
    /** Its content to read; null when it cannot be opened. */
    fun openInput(): InputStream? = runCatching { file.inputStream() }.getOrNull()

    /** A stream that writes its content; null when it cannot be opened. */
    fun openOutput(): OutputStream? = runCatching { file.outputStream() }.getOrNull()
}

/**
 * The desktop's file dialog for an existing file (AWT's, which follows the desktop's own picker where it can); [onResult] gets the
 * picked file, or null when the user picked none. The MIME types are not applied: AWT filters by name only, and the content is
 * checked after reading anyway.
 */
@Composable
internal fun rememberOpenDocument(onResult: (PickedDocument?) -> Unit): (Array<String>) -> Unit {
    val current by rememberUpdatedState(onResult)
    return { _ -> current(pick(FileDialog.LOAD, null)) }
}

/** The desktop's file dialog for a new file, suggesting the given name; [onResult] gets it, or null when the user cancelled. */
@Composable
internal fun rememberCreateDocument(@Suppress("UNUSED_PARAMETER") mimeType: String, onResult: (PickedDocument?) -> Unit): (String) -> Unit {
    val current by rememberUpdatedState(onResult)
    return { name -> current(pick(FileDialog.SAVE, name)) }
}

/**
 * The dialog belongs to DELOS's window ([owner]): the window manager keeps it above DELOS and gives it the focus (gamescope shows
 * only the focused app's windows), and it goes away with the window. Without a parent it could open behind a full-screen DELOS.
 */
private fun pick(mode: Int, name: String?): PickedDocument? {
    val dialog = FileDialog(owner(), null, mode)
    dialog.setLocationRelativeTo(dialog.owner)
    if (name != null) dialog.file = name
    dialog.isVisible = true
    return dialog.files.firstOrNull()?.let(::PickedDocument)
}

/** DELOS's window: the active one, else the first that shows; null when none does (the dialog then has no parent). */
internal fun owner(): Frame? =
    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame ?: Frame.getFrames().firstOrNull { it.isShowing }

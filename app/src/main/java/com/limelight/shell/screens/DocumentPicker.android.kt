package com.limelight.shell.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import java.io.InputStream
import java.io.OutputStream

/** A document the user picked in the system's file picker. */
internal class PickedDocument(private val context: Context, private val uri: Uri) {
    /** Its content to read; null when it cannot be opened. */
    fun openInput(): InputStream? = context.contentResolver.openInputStream(uri)

    /** A stream that writes its content; null when it cannot be opened. */
    fun openOutput(): OutputStream? = context.contentResolver.openOutputStream(uri)
}

/**
 * The system's picker for an existing document: the returned function opens it for the given MIME types (it throws when no app can
 * pick a file), and [onResult] gets the picked document, or null when the user picked none.
 */
@Composable
internal fun rememberOpenDocument(onResult: (PickedDocument?) -> Unit): (Array<String>) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> onResult(uri?.let { PickedDocument(context, it) }) }
    return { types -> launcher.launch(types) }
}

/**
 * The system's picker for a new document of [mimeType]: the returned function opens it with a suggested file name (it throws when no
 * app can), and [onResult] gets the created document, or null when the user cancelled.
 */
@Composable
internal fun rememberCreateDocument(mimeType: String, onResult: (PickedDocument?) -> Unit): (String) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri -> onResult(uri?.let { PickedDocument(context, it) }) }
    return { name -> launcher.launch(name) }
}

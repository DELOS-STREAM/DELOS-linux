package com.limelight.shell.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import java.io.InputStream

/** A document the user picked in the system's file picker. */
internal class PickedDocument(private val context: Context, private val uri: Uri) {
    /** Its content to read; null when it cannot be opened. */
    fun openInput(): InputStream? = context.contentResolver.openInputStream(uri)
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

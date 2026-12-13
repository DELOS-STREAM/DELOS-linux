package com.limelight.diag

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.limelight.R
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Writes [report] to the Downloads folder through MediaStore (no permission needed on any supported Android version);
 * false when that failed.
 */
internal suspend fun saveReportToDownloads(context: Context, report: DiagnosticReport, fileName: String): Boolean = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = runCatching { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return@withContext false
    val written = runCatching {
        resolver.openOutputStream(uri)?.use { it.write(report.text.toByteArray(Charsets.UTF_8)) } != null
    }.getOrDefault(false)
    if (!written) {
        runCatching { resolver.delete(uri, null, null) }
        return@withContext false
    }
    values.clear()
    values.put(MediaStore.Downloads.IS_PENDING, 0)
    runCatching { resolver.update(uri, values, null, null) }
    true
}

/** The browser opening [url]; false when no app handles it. */
internal fun openInBrowser(context: Context, url: String): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

/**
 * The Android share sheet for [file] (in the app's cache), titled [title]; the receiving app gets read access to that one
 * file only, through the FileProvider. False when no app takes it.
 */
internal fun shareReportFile(context: Context, file: File, title: String): ReportShare {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return ReportShare(runCatching { context.startActivity(shareIntent(uri, title)) }.isSuccess)
}

/** What Debug info's Share row tells: the share sheet. */
internal val shareRowDescription: Int get() = R.string.debug_share_description

/** The toast when [shareReportFile] found no app. */
internal val shareFailedToast: Int get() = R.string.debug_share_no_app_toast

/** The subject and the clip label stay English: the receiver is a developer. */
private fun shareIntent(uri: Uri, title: String): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Delos diagnostic log")
        clipData = ClipData.newRawUri("Delos diagnostic log", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, title)
}

internal fun copyReportToClipboard(context: Context, report: DiagnosticReport) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Delos diagnostic summary", report.text))
}

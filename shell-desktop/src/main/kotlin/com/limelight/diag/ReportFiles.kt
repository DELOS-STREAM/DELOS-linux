package com.limelight.diag

import com.limelight.shell.platform.Context
import com.limelight.R
import com.limelight.shell.platform.Log
import com.limelight.shell.platform.SteamClient
import com.limelight.utils.DelosToast
import com.limelight.utils.ToastKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

private const val TAG = "DelosReport"

/** Writes [report] to the user's Downloads folder ([downloadsDir]); false when that failed. */
internal suspend fun saveReportToDownloads(@Suppress("UNUSED_PARAMETER") context: Context, report: DiagnosticReport, fileName: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val dir = downloadsDir().apply { mkdirs() }
            val target = File(dir, fileName)
            val temporary = File(dir, "$fileName.part")
            temporary.writeText(report.text, Charsets.UTF_8)
            if (!temporary.renameTo(target)) {
                temporary.delete()
                error("cannot rename into $dir")
            }
        }.onFailure { Log.w(TAG, "cannot save the report: ${it.javaClass.simpleName}") }.isSuccess
    }

/**
 * The browser opening [url]: under Steam its overlay browser (Game Mode has no desktop browser), else the desktop's browser through
 * AWT, else `xdg-open`; false when none could start it.
 */
internal fun openInBrowser(@Suppress("UNUSED_PARAMETER") context: Context, url: String): Boolean =
    (SteamClient.running() && SteamClient.open(SteamClient.openUrlAddress(url))) || openWithDesktop(url, Desktop.Action.BROWSE) { browse(URI(url)) }

/**
 * Linux has no share sheet: the shared file ([file], in the app's cache) opens in the desktop's app for text files, from
 * where the user sends or copies it. Under Steam there is no such app to see (Game Mode), so the file is saved to Downloads and a
 * toast names it. [title] is the Android chooser's title and has no place here. False when neither worked.
 */
internal fun shareReportFile(context: Context, file: File, @Suppress("UNUSED_PARAMETER") title: String): Boolean {
    if (!SteamClient.running()) return openWithDesktop(file.path, Desktop.Action.OPEN) { open(file) }
    val saved = copyToDownloads(file, downloadsDir()) ?: return false
    DelosToast.show(context, context.getString(R.string.debug_share_saved_toast, saved.name), DelosToast.LONG, ToastKind.SUCCESS)
    return true
}

/** [file] copied into [dir] under its own name (made when missing); null when that failed. */
internal fun copyToDownloads(file: File, dir: File): File? = runCatching {
    dir.mkdirs()
    file.copyTo(File(dir, file.name), overwrite = true)
}.onFailure { Log.w(TAG, "cannot save the shared report: ${it.javaClass.simpleName}") }.getOrNull()

/** The text on the system clipboard. */
internal fun copyReportToClipboard(@Suppress("UNUSED_PARAMETER") context: Context, report: DiagnosticReport) {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(report.text), null)
}

/** The user's Downloads folder: `xdg-user-dir DOWNLOAD`, else `~/Downloads` (also when the tool only answers the home folder). */
internal fun downloadsDir(): File {
    val home = File(System.getProperty("user.home"))
    val named = runCatching {
        val process = ProcessBuilder("xdg-user-dir", "DOWNLOAD").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText().trim() }
        text.takeIf { process.waitFor(2, TimeUnit.SECONDS) && process.exitValue() == 0 }
    }.getOrNull()
    return named?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.absoluteFile != home.absoluteFile } ?: File(home, "Downloads")
}

/** [action] through AWT's Desktop when the desktop supports it, else `xdg-open [target]`; false when neither could start. */
private fun openWithDesktop(target: String, action: Desktop.Action, use: Desktop.() -> Unit): Boolean {
    val desktop = runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().takeIf { it.isSupported(action) } else null }.getOrNull()
    if (desktop != null && runCatching { desktop.use() }.isSuccess) return true
    return runCatching { ProcessBuilder("xdg-open", target).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }
        .onFailure { Log.w(TAG, "cannot open: ${it.javaClass.simpleName}") }.isSuccess
}

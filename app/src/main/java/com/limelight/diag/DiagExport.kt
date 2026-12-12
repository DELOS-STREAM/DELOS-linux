package com.limelight.diag

import com.limelight.shell.platform.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Turns the on-device log into text the user can hand to someone (docs/DIAGNOSTICS.md): the report is built and scrubbed
 * on a worker thread from the PC list as it is right now, and leaves the device only through the system's share sheet or
 * the clipboard, both started by the user.
 */
object DiagExport {
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val fileStamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)

    /** The scrubbed report of the whole log, with optional extra [sections]. */
    suspend fun report(
        context: Context, sections: List<Pair<String, String>> = emptyList(), onProgress: ((Float) -> Unit)? = null,
    ): DiagnosticReport =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            DiagnosticReports.build(
                DeviceInfoCollector.collect(app), DiagLog.readAll(), LogScrubber(ScrubContextCollector.collect(app)),
                generated(), sections, onProgress = onProgress,
            )
        }

    /** The scrubbed device block and the newest lines, for the clipboard. */
    suspend fun summary(context: Context): DiagnosticReport = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        DiagnosticReports.summary(DeviceInfoCollector.collect(app), DiagLog.readAll(), LogScrubber(ScrubContextCollector.collect(app)), generated())
    }

    fun generated(): String = ZonedDateTime.now(ZoneId.systemDefault()).format(stamp) + " (device time)"

    /**
     * Writes [report] into the app's cache (older shared files are removed) and offers it through the system's share sheet,
     * titled [title] (in the user's language), or on a platform without one saves it to Downloads ([ReportShare.savedTo]).
     */
    suspend fun share(context: Context, report: DiagnosticReport, title: String): ReportShare {
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            File(dir, "delos-diagnostic-${ZonedDateTime.now().format(fileStamp)}.txt").apply { writeText(report.text, Charsets.UTF_8) }
        }
        return shareReportFile(context, file, title)
    }

    /** Removes the file of an earlier share from the cache. */
    fun clearShared(context: Context) {
        File(context.cacheDir, SHARE_DIR).listFiles()?.forEach { it.delete() }
    }

    fun copyToClipboard(context: Context, report: DiagnosticReport) = copyReportToClipboard(context, report)

    const val SHARE_DIR = "diagnostics"
}

/**
 * How a shared report left: [shared] false when nothing could take it. A platform without a share sheet (DELOS for Linux) saves it
 * instead: [savedTo] is the saved file's path and [openFolder] shows its folder in the file manager.
 */
class ReportShare(val shared: Boolean, val savedTo: String? = null, val openFolder: (() -> Unit)? = null)

package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.limelight.R
import com.limelight.diag.DiagExport
import com.limelight.diag.DiagLog
import com.limelight.diag.DiagnosticReport
import com.limelight.diag.ProblemReporter
import com.limelight.diag.ReportCode
import com.limelight.diag.ReportMode
import com.limelight.diag.ReportOutcomeText
import com.limelight.diag.ReportSubmission
import com.limelight.diag.ReportUpload
import com.limelight.diag.ReportUploader
import com.limelight.diag.shareFailedToast
import com.limelight.diag.shareRowDescription
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.ToastAction
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.textResources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A row that does something with the diagnostic log. */
internal class DiagnosticsRow(val key: String, val icon: String, val label: String, val description: String, val value: RowValue)

/**
 * Reporting a problem, saving, sharing and clearing the diagnostic log (docs/DIAGNOSTICS.md): the rows of Settings → About → Diagnostics and
 * of a debug build's Debug info. [leave]: called with a row's key before another screen opens from it, [back] the screen to come back to.
 */
@Stable
internal class DiagnosticsActions(
    private val context: Context, private val res: ShellText, private val shell: ShellState, private val scope: CoroutineScope,
    private val back: Screen, private val leave: (String) -> Unit,
) {
    private val reports = ReportUploader.shared.enabled
    // A TV has no app to share with: the log goes to the report service and the phone opens it from a QR code
    private val tvUploads = reports && isTvDevice(context)

    /** How far the shared text is (0..1) while it is put together; null: nothing is. */
    private var reading by mutableStateOf<Float?>(null)

    /** [ready]: a report made already; else it is made on the press. [cleared]: called once the log is empty. */
    fun rows(ready: (suspend () -> DiagnosticReport)? = null, cleared: () -> Unit = {}): List<DiagnosticsRow> = buildList {
        fun row(key: String, icon: String, label: Int, description: Int, run: () -> Unit) =
            add(DiagnosticsRow(key, icon, res.getString(label), res.getString(description), RowValue.Action(run)))
        // Only in a build with the report service: without it the log leaves the device through Share alone
        if (reports) {
            row(REPORT, Symbols.REPORT_ISSUE, R.string.debug_report_label, if (tvUploads) R.string.shell_problem_note_upload_tv else R.string.shell_problem_note_upload) { report(REPORT, ReportMode.UPLOAD) }
            row(SAVE, Symbols.DOWNLOAD, R.string.debug_report_save_label, if (tvUploads) R.string.debug_report_save_description_tv else R.string.debug_report_save_description) { report(SAVE, ReportMode.DOWNLOADS) }
        }
        val progress = reading
        if (progress == null) row(SHARE, Symbols.SHARE_LOG, R.string.debug_share_label, if (tvUploads) R.string.debug_share_description_tv else shareRowDescription) { share(ready) }
        else add(DiagnosticsRow(SHARE, Symbols.SHARE_LOG, res.getString(R.string.debug_share_label), res.getString(if (tvUploads) R.string.debug_share_description_tv else shareRowDescription),
            RowValue.Info(res.getString(R.string.debug_log_reading), progress)))
        row(CLEAR, Symbols.DELETE, R.string.debug_clear_label, R.string.debug_clear_description) { clear(cleared) }
    }

    private fun share(ready: (suspend () -> DiagnosticReport)?) {
        scope.launch {
            val report = ready?.invoke() ?: try {
                reading = 0f
                DiagExport.report(context, onProgress = { reading = it })
            } finally {
                reading = null
            }
            if (tvUploads) {
                shell.showToast(ReportOutcomeText.uploading(res), Symbols.REPORT_ISSUE)
                when (val upload = ReportSubmission.upload(report)) {
                    is ReportUpload.Uploaded -> {
                        leave(SHARE)
                        shell.navigate(Screen.ReportCode(ReportCode(upload.link, draft = false), back))
                    }
                    is ReportUpload.Failed -> shell.showToast(res.getString(R.string.report_upload_failed_tv, ReportOutcomeText.reason(res, upload.reason)), Symbols.WARNING, durationMs = 6_500)
                }
                return@launch
            }
            val shared = DiagExport.share(context, report, res.getString(R.string.debug_share_label))
            val savedTo = shared.savedTo
            when {
                !shared.shared -> shell.showToast(res.getString(shareFailedToast), Symbols.ERROR)
                // No share sheet (DELOS for Linux): the log is in Downloads; the toast names it and opens its folder
                savedTo != null -> shell.showToast(res.getString(R.string.debug_share_saved_toast, savedTo), Symbols.CHECK_CIRCLE,
                    action = shared.openFolder?.let { ToastAction(res.getString(R.string.debug_open_folder), it) })
            }
        }
    }

    /** A problem the user reports without a detected one: the cleaned log uploaded and the GitHub draft opened, or saved to Downloads to attach. */
    private fun report(key: String, mode: ReportMode) {
        scope.launch {
            if (mode == ReportMode.UPLOAD) shell.showToast(ReportOutcomeText.uploading(res), Symbols.REPORT_ISSUE)
            val result = ProblemReporter.report(context, null, mode)
            if (!shell.followReport(context, res, result) { leave(key) }) shell.showToast(res.getString(R.string.shell_report_no_browser), Symbols.ERROR)
        }
    }

    private fun clear(cleared: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) {
                DiagLog.clear()
                DiagExport.clearShared(context)
            }
            cleared()
            shell.showToast(res.getString(R.string.debug_logs_cleared_toast), Symbols.CHECK_CIRCLE)
        }
    }

    companion object {
        const val REPORT = "diag_report"
        const val SAVE = "diag_report_save"
        const val SHARE = "diag_share"
        const val CLEAR = "diag_clear"
    }
}

@Composable
internal fun rememberDiagnosticsActions(back: Screen, leave: (String) -> Unit = {}): DiagnosticsActions {
    val context = LocalContext.current
    val res = textResources()
    val shell = LocalShell.current
    val scope = rememberCoroutineScope()
    val left by rememberUpdatedState(leave)
    return remember(context, res, shell, back) { DiagnosticsActions(context, res, shell, scope, back) { left(it) } }
}

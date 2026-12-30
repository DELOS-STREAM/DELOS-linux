package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.limelight.R
import com.limelight.diag.ProblemReporter
import com.limelight.diag.ReportCode
import com.limelight.diag.ReportNext
import com.limelight.diag.ReportOutcomeText
import com.limelight.diag.ReportResult
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.textResources
import kotlinx.coroutines.delay

/** The uploaded log or the GitHub draft of [code] for the phone: a TV has neither a browser nor an app to share with (docs/DIAGNOSTICS.md). */
@Composable
internal fun ReportCodeScreen(code: ReportCode, onBack: () -> Unit) {
    val res = textResources()
    val action = remember { FocusRequester() }
    InitialFocus(action)
    QrPage(
        res.getString(if (code.draft) R.string.report_code_title_draft else R.string.report_code_title_log), res.getString(R.string.report_code_note),
        code.url, active = true,
        steps = {
            // The draft's address is too long to type; the log's is not
            if (code.draft) PhoneStep(1, res.getString(R.string.report_code_step_scan)) else PhoneStep(1, res.getString(R.string.phone_key_step_open), code.url)
            PhoneStep(2, res.getString(if (code.draft) R.string.report_code_step_draft else R.string.report_code_step_log))
            PhoneStep(3, res.getString(if (code.draft) R.string.report_code_step_submit else R.string.report_code_step_share))
        },
    ) { modifier -> PillButton(res.getString(R.string.phone_key_page_saved_action), Symbols.CHECK_CIRCLE, onBack, modifier.focusRequester(action)) }
}

/**
 * Tells what a finished report did and goes on ([ReportNext]): the draft in the browser, on a TV its QR code ([leave] first). False when the draft had no
 * browser to open in.
 */
internal suspend fun ShellState.followReport(context: Context, res: ShellText, result: ReportResult, leave: () -> Unit = {}): Boolean {
    val next = ReportNext.of(result, isTvDevice(context))
    if (next is ReportNext.Code) {
        leave()
        navigate(Screen.ReportCode(next.code, back = screen))
        return true
    }
    showToast(ReportOutcomeText.text(res, result), if (ReportOutcomeText.succeeded(result)) Symbols.CHECK_CIRCLE else Symbols.WARNING, durationMs = 6_500)
    if (next !is ReportNext.Browser) return true
    delay(900)
    return ProblemReporter.openIssue(context, next.url)
}

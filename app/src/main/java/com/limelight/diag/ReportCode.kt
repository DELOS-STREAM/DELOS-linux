package com.limelight.diag

/**
 * What an Android TV shows as a QR code instead of opening a browser or a share sheet, which it does not have (docs/DIAGNOSTICS.md, "On an
 * Android TV"): [url] is the code's address, the uploaded log itself or, for a report ([draft]), the GitHub draft with the log's link.
 */
data class ReportCode(val url: String, val draft: Boolean)

/** Where a finished report goes on. */
sealed interface ReportNext {
    /** The prefilled draft opens in the browser. */
    data class Browser(val url: String) : ReportNext

    /** The TV shows [code] for the phone. */
    data class Code(val code: ReportCode) : ReportNext

    /** Nothing more: a TV without an uploaded log has no address to show; the toast said where the log is. */
    data object Stay : ReportNext

    companion object {
        fun of(result: ReportResult, tv: Boolean): ReportNext = when {
            !tv -> Browser(result.issueUrl)
            result is ReportResult.Uploaded -> Code(ReportCode(IssueUrl.forCode(result.issueUrl, result.link), draft = true))
            else -> Stay
        }
    }
}

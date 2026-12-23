package com.limelight.diag

import com.limelight.shell.data.qrCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

/** Where a report goes on (the browser, a TV's QR code) and the short draft address of the code. */
class ReportCodeTest {
    private val link = "https://delos-reports.example-account.workers.dev/r/AbCdEfGhIjKlMnOpQrStUv"
    private val info = DeviceInfo(
        "1.8.0", "release", 100, "NVIDIA", "SHIELD Android TV", "mdarcy", "11", 30, "2022-04-05", "RQ1A", "Tegra X1", "arm64-v8a",
        "Tegra", "1920x1080 at 60.0 Hz, 320 dpi", "Ethernet", "en-US", "UTC+01:00", listOf("Codec" to "hevc"),
    )

    private fun issueUrl(problem: Problem?): String {
        val at = ReportAttachment.Link(link, "2027-01-20T10:00:00Z")
        return IssueUrl.build(if (problem == null) ProblemIssue.manualDraft(info, at) else ProblemIssue.draft(problem, info, at))
    }

    private fun problem(kind: ProblemKind, subject: String) = Problem("p", kind, 1, subject, "$subject\n" + "\tat a.B.c(B.kt:1)\n".repeat(40))

    private fun fields(url: String) = URI(url).rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    @Test fun onlyATvWithAnUploadedLogShowsACode() {
        val url = issueUrl(null)
        val uploaded = ReportResult.Uploaded(url, link, "2027-01-20T10:00:00Z")
        val saved = ReportResult.Saved(url, "f.txt", UploadFailure.OFFLINE)
        val lost = ReportResult.NotSaved(url, null)
        for (result in listOf(uploaded, saved, lost)) assertEquals(ReportNext.Browser(url), ReportNext.of(result, tv = false))
        assertEquals(ReportNext.Code(ReportCode(IssueUrl.forCode(url, link), draft = true)), ReportNext.of(uploaded, tv = true))
        assertEquals(ReportNext.Stay, ReportNext.of(saved, tv = true))
        assertEquals(ReportNext.Stay, ReportNext.of(lost, tv = true))
    }

    @Test fun theShortDraftKeepsTheFormTheAreaTheTitleAndTheLink() {
        val short = IssueUrl.forCode(issueUrl(problem(ProblemKind.STREAM_FAILED, "No answer & 50 %")), link)
        assertTrue(short, short.startsWith(IssueUrl.NEW_ISSUE + "?"))
        assertEquals(
            mapOf("template" to IssueUrl.TEMPLATE, "title" to "Stream failed: No answer & 50 %", "area" to IssueUrl.AREA_CONNECTION, "what-happened" to "Diagnostic log: $link\n\n"),
            fields(short),
        )
        assertEquals(setOf("template", "title", "what-happened"), fields(IssueUrl.forCode(issueUrl(null), link)).keys)
    }

    @Test fun aLongTitleIsCutWholeCharactersAtATimeAndTheLinkNever() {
        for (subject in listOf("x".repeat(400), "Připojení se nezdařilo ".repeat(20), "接続できませんでした".repeat(20), "🎮".repeat(100))) {
            val short = IssueUrl.forCode(issueUrl(problem(ProblemKind.STREAM_FAILED, subject)), link)
            assertTrue("${short.length}", short.length <= IssueUrl.MAX_CODE_LENGTH)
            val title = fields(short).getValue("title")
            assertTrue(title, "Stream failed: $subject".startsWith(title) && title.length > 10)
            assertTrue(fields(short).getValue("what-happened").contains(link))
            assertTrue("modules ${qrCode(short).width}", qrCode(short).width <= 85)
        }
    }
}

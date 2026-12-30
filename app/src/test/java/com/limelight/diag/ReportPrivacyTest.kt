package com.limelight.diag

import android.app.Application
import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.computers.ComputerDatabaseManager
import com.limelight.nvstream.http.ComputerDetails
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder

/**
 * End to end: what the app knows about the user's PCs, profiles and keys is stored the way the app
 * stores it, then a diagnostic report and a prefilled issue address are built the way the UI builds
 * them. Nothing of what was stored may be in either, because users post both in public issues.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ReportPrivacyTest {
    private lateinit var context: Context

    private val pcName = "Bedroom-Tower"
    private val pcNameInDelos = "Kids gaming box"
    private val pcUuid = "2A6F3E0B-11C4-4E7B-9E2D-5B6A7C8D9E0F"
    private val hostName = "tower.home.example"
    private val localIp = "192.168.77.20"
    private val remoteIp = "203.0.113.77"
    private val ipv6 = "2001:db8:77::20"
    private val mac = "a0:b1:c2:d3:e4:f5"
    private val profileName = "Marketa"
    private val profileId = "profile-7c1d0a55"
    private val clientId = "0123456789abcdef"
    private val apiKey = "sgdbKEY1234567890abcdef"

    private val secrets
        get() = listOf(pcName, pcNameInDelos, pcUuid, hostName, localIp, remoteIp, ipv6, mac, profileName, profileId, clientId, apiKey)

    /** Text as it turns up in logs and error messages, naming everything that was stored. */
    private val chatter
        get() = "Connecting to $pcName ($pcNameInDelos) at $hostName / $localIp / $remoteIp / [$ipv6]:47989, " +
            "mac $mac, pc $pcUuid, client $clientId, profile $profileName ($profileId), key $apiKey"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.databaseList().forEach { context.deleteDatabase(it) }

        val database = ComputerDatabaseManager(context)
        database.updateComputer(ComputerDetails().also {
            it.uuid = pcUuid
            it.name = pcName
            it.localAddress = ComputerDetails.AddressTuple(localIp, 47989)
            it.remoteAddress = ComputerDetails.AddressTuple(remoteIp, 47989)
            it.manualAddress = ComputerDetails.AddressTuple(hostName, 47989)
            it.ipv6Address = ComputerDetails.AddressTuple(ipv6, 47989)
            it.macAddress = mac
        })
        database.close()

        PreferenceManager.getDefaultSharedPreferences(context).edit().clear()
            .putString("ui_profiles", "[{\"id\":\"$profileId\",\"name\":\"$profileName\",\"avatar\":0}]")
            .putString("sgdb_api_key", apiKey)
            .commit()
        context.getSharedPreferences("ui_profile_$profileId", Context.MODE_PRIVATE).edit().clear()
            .putString("ui_pc_name_$pcUuid", pcNameInDelos).commit()
        context.openFileOutput("uniqueid", Context.MODE_PRIVATE).use { it.write(clientId.toByteArray()) }
    }

    private fun assertNoSecrets(what: String, text: String) {
        secrets.forEach { secret ->
            assertFalse("$what contains '$secret'", text.contains(secret, ignoreCase = true))
        }
    }

    @Test
    fun theCollectorFindsEverythingThatWasStored() {
        val found = ScrubContextCollector.collect(context)

        assertTrue(pcName in found.pcNames)
        assertTrue(pcNameInDelos in found.pcNames)
        assertTrue(found.hostAddresses.containsAll(listOf(hostName, localIp, remoteIp, ipv6, mac)))
        assertTrue(profileName in found.names)
        assertTrue(found.identifiers.containsAll(listOf(pcUuid, profileId, clientId)))
        assertTrue(apiKey in found.secrets)
    }

    @Test
    fun aDiagnosticReportNeverContainsSavedPcNamesAddressesOrIds() = runBlocking {
        val report = DiagExport.report(context, sections = listOf("Last error" to chatter))

        // The section itself must have made it into the report, or this test proves nothing.
        assertTrue(report.text.contains("== Last error =="))
        assertTrue(report.text.contains("Connecting to"))
        assertNoSecrets("the report", report.text)
    }

    @Test
    fun aProblemReportAndItsIssueAddressNeverContainThem() = runBlocking {
        val problem = Problem("stream-1", ProblemKind.STREAM_FAILED, 1, "Lost $pcName at $localIp", chatter)

        val prepared = ProblemReporter.prepare(context, problem)

        assertTrue(prepared.report.text.contains("== Problem =="))
        assertTrue(prepared.report.text.contains("Connecting to"))
        assertNoSecrets("the saved report", prepared.report.text)
        val file = prepared.issueUrl(ReportAttachment.File(prepared.fileName))
        assertNoSecrets("the issue address", file)
        assertNoSecrets("the decoded issue address", URLDecoder.decode(file, "UTF-8"))
        val link = prepared.issueUrl(ReportAttachment.Link("https://reports.example.workers.dev/r/AbCdEfGhIjKlMnOpQrStUv", "2026-12-20T10:00:00Z"))
        assertNoSecrets("the issue address with a log link", URLDecoder.decode(link, "UTF-8"))
        assertTrue(URLDecoder.decode(link, "UTF-8").contains("Diagnostic log: https://reports.example.workers.dev/r/AbCdEfGhIjKlMnOpQrStUv"))
        assertNoSecrets("the file name", prepared.fileName)
    }

    @Test
    fun whatTheReportServiceReceivesNeverContainsThem() = runBlocking {
        val problem = Problem("stream-1", ProblemKind.STREAM_FAILED, 1, "Lost $pcName at $localIp", chatter)
        lateinit var base: String
        val server = ReportServer { ServerAnswer(201, """{"id":"AbCdEfGhIjKlMnOpQrStUv","url":"$base/r/AbCdEfGhIjKlMnOpQrStUv","expires":"2026-12-20T10:00:00Z"}""") }
        base = server.url
        try {
            val prepared = ProblemReporter.prepare(context, problem)
            val result = ReportSubmission.run(prepared, ReportMode.UPLOAD, ReportUploader(server.url)) { _, _ -> true }
            assertTrue(result is ReportResult.Uploaded)
            val sent = server.requests.single().text
            assertTrue(sent.contains("== Problem =="))
            assertTrue(sent.contains("Connecting to"))
            assertNoSecrets("the uploaded text", sent)
            // The log holds what every test before this one wrote, so it may be over the service's limit
            assertEquals(ReportUploader.fit(prepared.report.text), sent)
            assertNoSecrets("the issue address", URLDecoder.decode(result.issueUrl, "UTF-8"))
        } finally {
            server.close()
        }
    }

    @Test
    fun aReportStartedFromDebugInfoNeverContainsThemEither() = runBlocking {
        val prepared = ProblemReporter.prepare(context, null)
        assertFalse(prepared.report.text.contains("== Problem =="))
        assertNoSecrets("the report", prepared.report.text)
        assertNoSecrets("the issue address", URLDecoder.decode(prepared.issueUrl(ReportAttachment.File(prepared.fileName)), "UTF-8"))
    }

    @Test
    fun theClipboardSummaryNeverContainsThem() = runBlocking {
        assertNoSecrets("the summary", DiagExport.summary(context).text)
    }

    @Test
    fun aPcRenamedInTheUnprofiledSettingsIsCoveredToo() = runBlocking {
        // Before the first profile exists the names given to PCs live in the default settings.
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .remove("ui_profiles").putString("ui_pc_name_$pcUuid", "Attic render node").commit()

        val report = DiagExport.report(context, sections = listOf("Last error" to "Lost Attic render node"))

        assertTrue(report.text.contains("== Last error =="))
        assertFalse(report.text.contains("Attic render node"))
    }

    @Test
    fun aPairedPlayStationAndThePsnAccountNeverAppearEither() = runBlocking {
        // Stored the way PsConsoleStore stores them (shell/ps/PsShell.kt)
        val enc = java.util.Base64.getEncoder()
        val consoleName = "Livingroom-PS5"
        val consoleIp = "192.168.77.34"
        val macBytes = byteArrayOf(0x70, 0x66, 0x55, 0x44, 0x33, 0x22)
        val regist = "a1b2c3d4"
        val morning = ByteArray(16) { (0x40 + it).toByte() }
        val accountBytes = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x08)
        val list = org.json.JSONArray().put(org.json.JSONObject().put("id", "706655443322").put("name", consoleName)
            .put("address", consoleIp).put("target", "PS5_1").put("regist", enc.encodeToString(regist.toByteArray()))
            .put("morning", enc.encodeToString(morning)).put("mac", enc.encodeToString(macBytes)).put("nickname", consoleName))
        context.getSharedPreferences("ps_consoles", Context.MODE_PRIVATE).edit().clear()
            .putString("list", list.toString()).putString("account", enc.encodeToString(accountBytes)).commit()
        val accountDecimal = java.nio.ByteBuffer.wrap(accountBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).long.toULong().toString()
        val morningHex = morning.joinToString("") { "%02x".format(it) }
        val stored = listOf(consoleName, consoleIp, "70:66:55:44:33:22", "706655443322", regist, morningHex,
            enc.encodeToString(accountBytes), accountDecimal)

        val report = DiagExport.report(context, sections = listOf("Last error" to
            "Session with $consoleName at $consoleIp (mac 70:66:55:44:33:22, id 706655443322) regist $regist " +
            "rp $morningHex account ${enc.encodeToString(accountBytes)} / $accountDecimal"))

        assertTrue(report.text.contains("== Last error =="))
        stored.forEach { assertFalse("the report contains '$it'", report.text.contains(it, ignoreCase = true)) }
    }

    @Test
    fun aConsoleFromTheDebugBenchIsCoveredAndBrokenStoredValuesAreSkipped() {
        val enc = java.util.Base64.getEncoder()
        // The debug bench keeps one console as top-level values (PsConsoleStore.load reads it before the shell's list exists)
        context.getSharedPreferences("ps_debug", Context.MODE_PRIVATE).edit().clear()
            .putString("address", "192.168.77.35").putString("nickname", "Bench-PS4").putString("target", "PS4_10")
            .putString("regist", enc.encodeToString(byteArrayOf(0, 1, 2, 3, 4)))   // not text: only its base64 and hex are known
            .putString("morning", "%%% not base64").putString("mac", enc.encodeToString(byteArrayOf(1, 2, 3, 4, 5, 6)))
            .putString("account", enc.encodeToString(byteArrayOf(9, 9, 9))).commit()   // not 8 bytes: no decimal form
        context.getSharedPreferences("ps_consoles", Context.MODE_PRIVATE).edit().clear().putString("list", "not json").commit()

        val found = ScrubContextCollector.collect(context)

        assertTrue("Bench-PS4" in found.pcNames)
        assertTrue("192.168.77.35" in found.hostAddresses)
        assertTrue("01:02:03:04:05:06" in found.hostAddresses)
        assertTrue("0001020304" in found.secrets)
        assertTrue("090909" in found.identifiers)
        assertFalse("a value that is not base64 adds nothing", found.secrets.any { it.contains("not base64") })
    }

    @Test fun theNameOfAnXboxIsNeitherWrittenNorSent() {
        context.getSharedPreferences("xbox", Context.MODE_PRIVATE).edit().putString("consoles", """[{"id":"F4001122334455AA","name":"Their console","own":"Attic console","type":"XboxOneS"}]""").commit()
        val found = ScrubContextCollector.collect(context)
        assertTrue("Microsoft's name too", "Their console" in found.pcNames)
        assertTrue("Attic console" in found.pcNames && "F4001122334455AA" in found.identifiers)
        fun result(side: com.limelight.shell.side.PlatformSide) = com.limelight.shell.StreamResult(com.limelight.shell.StreamResultKind.HOST_CLOSED, "Attic console ended", "", "code", "", "Attic console", -1, "", "x", side)
        assertEquals("Stream ended: HOST_CLOSED (code)", com.limelight.shell.StreamOutcome.endedLine(result(com.limelight.shell.side.PlatformSide.XBOX)))
        assertTrue("Attic console ended" in com.limelight.shell.StreamOutcome.endedLine(result(com.limelight.shell.side.PlatformSide.PLAYSTATION)))
    }
}

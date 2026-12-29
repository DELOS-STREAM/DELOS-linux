package com.limelight.xbox

import com.limelight.online.HttpsAnswer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The probe's requests against the scripted service: what is sent, that a command goes out once, and that nothing personal is logged. */
class XboxConsoleProbeTest {
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val lines = ArrayList<String>()
    private val log = XboxLog { lines += it }
    private val probe by lazy {
        val signIn = XboxSignIn(service, clock, log)
        val tokens = XboxTokens(service, clock, FakeStore(), log).apply { signIn(signIn.await(signIn.start())) }
        service.requests.clear()
        XboxConsoleProbe(service, tokens, log) { "command-1" }
    }

    private fun answer(step: String, vararg answers: () -> HttpsAnswer) { service.override = { r, before -> if (r.step == step) answers[minOf(before, answers.size - 1)]() else null } }

    @After fun nothingPersonalWasLogged() {
        for (secret in Secrets.all + listOf("9NGAME", "Forza", "Livingroom", "operation-1")) assertFalse("$secret in $lines", lines.any { secret in it })
    }

    @Test fun everyEntryIsShownWithWhatTellsAGameAndTheLogCountsThem() {
        answer(XboxConsoleProbe.LIST, { HttpsAnswer(200, """{"status":{"errorCode":"OK"},"agentUserId":"${Secrets.USER_ID}","result":[
            {"oneStoreProductId":"9ngame1","titleId":7,"name":"Forza","contentType":"Game","isGame":true,"sizeInBytes":120000000000},
            {"name":"Forza disc","contentType":"Game","aumid":"Forza!App","sizeInBytes":3000000000},
            {"oneStoreProductId":"9NGAME2","name":"Player","contentType":"App","isGame":false,"sizeInBytes":1}]}""") })
        val catalogue = setOf("9NGAME1", "9NGAME2")
        val found = probe.installed(Secrets.CONSOLE_ID, catalogue)
        val request = service.requests.last()
        assertEquals("GET" to "https://xccs.xboxlive.com/lists/installedApps?deviceId=${Secrets.CONSOLE_ID}", request.method to request.url)
        assertEquals("4" to "RemoteManagement", request.headers["x-xbl-contract-version"] to request.headers["skillplatform"])
        assertEquals("ids are compared in one case", listOf("9NGAME1", null, "9NGAME2"), found.map { it.product })
        assertEquals(listOf("Game, isGame true, 120.0 GB, oneStoreProductId + titleId", "Game, isGame absent, 3.0 GB, aumid", "App, isGame false, 0.0 GB, oneStoreProductId"), found.map { it.facts })
        val counts = listOf("3 entries", "contentType: 1 App, 2 Game", "isGame: 1 absent, 1 false, 1 true", "2 with a product id, 2 over 1 GB", "2 in our library of 2 by product id")
        assertEquals(counts, XboxConsoleProbe.counts(found, catalogue))
        assertEquals(counts.map { "installed list of the console: $it" } + "installed list of the console: fields aumid contentType isGame name oneStoreProductId sizeInBytes titleId",
            lines.filter { it.startsWith("installed list of") })
        assertTrue("not loaded" in XboxConsoleProbe.counts(found, emptySet()).last())
    }

    @Test fun theListCanBeAskedForWithoutNamingAConsole() {
        answer(XboxConsoleProbe.LIST, { HttpsAnswer(200, """{"status":{"errorCode":"OK"},"result":[]}""") })
        assertEquals(0, probe.installed(null, emptySet()).size)
        assertEquals("https://xccs.xboxlive.com/lists/installedApps", service.requests.last().url)
        assertTrue(lines.any { it == "installed list without a console: isGame: none" })
    }

    @Test fun aGameIsOpenedByOneCommandAndAskedAbout() {
        answer(XboxConsoleProbe.OPEN, { HttpsAnswer(200, """{"status":{"errorCode":"OK"},"opId":"operation-1","destination":{"id":"${Secrets.CONSOLE_ID}","name":"Livingroom"}}""") })
        assertEquals("operation-1", probe.open(Secrets.CONSOLE_ID, "9NGAME1"))
        val body = parseObject(service.requests.last().body!!)!!
        assertEquals(listOf("Xbox", "Shell", "ActivateApplicationWithOneStoreProductId", Secrets.CONSOLE_ID), listOf("destination", "type", "command", "linkedXboxId").map(body::text))
        assertEquals("9NGAME1", body.children("parameters").single().text("oneStoreProductId"))
        answer(XboxConsoleProbe.STATUS, { HttpsAnswer(200, """{"status":{"errorCode":"OK"},"opStatusList":[{"operationStatus":"Error","succeeded":false,"consoleStatusCode":7,"message":"Forza is not there","opId":"operation-1"}]}""") })
        assertEquals(listOf("operationStatus Error, succeeded false, consoleStatusCode 7"), probe.status(Secrets.CONSOLE_ID, "operation-1"))
        assertEquals("3" to "operation-1", service.requests.last().headers.run { get("x-xbl-contract-version") to get("x-xbl-opId") })
    }

    @Test fun aCommandIsNeverSentTwiceButForAnExpiredToken() {
        answer(XboxConsoleProbe.OPEN, { throw IOException("offline") })
        assertThrows(XboxException::class.java) { probe.open(Secrets.CONSOLE_ID, "9NGAME1") }
        assertEquals("it may have arrived", 1, service.count(XboxConsoleProbe.OPEN))
        answer(XboxConsoleProbe.OPEN, { throw IOException("offline") }, { HttpsAnswer(401, "") }, { HttpsAnswer(200, "{}") })
        assertNull("no operation named", probe.open(Secrets.CONSOLE_ID, "9NGAME1"))
        val refused = assertThrows(XboxException::class.java) { answer(XboxConsoleProbe.OPEN, { HttpsAnswer(200, """{"status":{"errorCode":"XboxNotPaired"}}""") }); probe.open(Secrets.CONSOLE_ID, "9NGAME1") }
        assertEquals("XboxNotPaired", refused.code)
    }
}

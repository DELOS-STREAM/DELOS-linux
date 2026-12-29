package com.limelight.xbox

import com.limelight.online.HttpsAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The command that puts a console to sleep, against the scripted service: what is sent, and what each answer means. */
class XboxCommandsTest {
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val lines = ArrayList<String>()
    private val log = XboxLog { lines += it }

    /** Every answer in order, the last one again and again. */
    private fun turnOff(vararg answers: () -> HttpsAnswer) {
        val signIn = XboxSignIn(service, clock, log)
        val tokens = XboxTokens(service, clock, FakeStore(), log).apply { signIn(signIn.await(signIn.start())) }
        service.requests.clear()
        service.override = { r, before -> if (r.step == XboxCommands.TURN_OFF) answers[minOf(before, answers.size - 1)]() else null }
        try {
            XboxCommands(service, tokens, log) { "command-1" }.turnOff(Secrets.CONSOLE_ID)
        } finally {
            for (secret in Secrets.all) assertFalse(secret, lines.any { secret in it })
        }
    }

    private fun failure(vararg answers: () -> HttpsAnswer) = assertThrows(XboxException::class.java) { turnOff(*answers) }

    @Test fun theCommandNamesTheConsoleAndTheAnswerIsLoggedWithoutNames() {
        turnOff({ HttpsAnswer(200, """{"status":{"errorCode":"OK","errorMessage":"done for ${Secrets.GAMERTAG} now"},"opId":"${Secrets.SESSION}","uiText":null,"destination":{"id":"${Secrets.CONSOLE_ID}","name":"Livingroom","powerState":"On"}}""") })
        assertFalse(lines.toString(), lines.any { "Livingroom" in it })
        val request = service.requests.last()
        assertEquals("POST" to "https://xccs.xboxlive.com/commands", request.method to request.url)
        assertEquals("XBL3.0 x=${Secrets.HASH};${Secrets.XSTS}", request.headers["Authorization"])
        val body = parseObject(request.body!!)!!
        assertEquals(listOf("Xbox", "Power", "TurnOff", "command-1", Secrets.CONSOLE_ID), listOf("destination", "type", "command", "sessionId", "linkedXboxId").map(body::text))
        assertTrue(lines.toString(), lines.any { it.startsWith("turn off: HTTP 200 ") && "status {errorCode OK, errorMessage (text)}" in it })
    }

    private fun commands(answer: (XboxRequest) -> HttpsAnswer): XboxCommands {
        val signIn = XboxSignIn(service, clock, log)
        val tokens = XboxTokens(service, clock, FakeStore(), log).apply { signIn(signIn.await(signIn.start())) }
        service.requests.clear()
        service.override = { r, _ -> if (r.step == XboxCommands.OPEN || r.step == XboxCommands.INSTALLED) answer(r) else null }
        return XboxCommands(service, tokens, log) { "command-1" }
    }

    /** As the owner's console answered: add-ons and apps have ids too, isGame is nowhere. */
    @Test fun theGamesOfAConsoleAreThoseOfTheTypeGame() {
        val commands = commands { HttpsAnswer(200, """{"status":{"errorCode":"OK"},"result":[{"oneStoreProductId":"9ngame1","name":"Forza","contentType":"Game"},
            {"oneStoreProductId":"9NADDON","name":"Forza cars","contentType":"Dlc"},{"oneStoreProductId":"9NAPP","name":"Player","contentType":"App"},{"name":"A disc","contentType":"Game"}]}""") }
        assertEquals(setOf("9NGAME1"), commands.games(Secrets.CONSOLE_ID))
        assertEquals("https://xccs.xboxlive.com/lists/installedApps?deviceId=${Secrets.CONSOLE_ID}", service.requests.last().url)
        assertTrue(lines.toString(), "installed list: 4 entries, 1 games" in lines)
        assertTrue(lines.none { "Forza" in it || "9NGAME1" in it.uppercase() })
        assertEquals("no list is not an empty console", XboxFailure.UNREADABLE, assertThrows(XboxException::class.java) { commands { HttpsAnswer(200, "") }.games(Secrets.CONSOLE_ID) }.failure)
    }

    @Test fun aGameNobodyWaitsForAnyMoreIsNotOpened() {
        val commands = commands { HttpsAnswer(200, """{"status":{"errorCode":"OK"},"opId":"op-1"}""") }
        assertEquals(XboxFailure.CANCELLED, assertThrows(XboxException::class.java) { commands.open(Secrets.CONSOLE_ID, "9NGAME1") { false } }.failure)
        assertEquals(0, service.count(XboxCommands.OPEN))
        assertEquals("op-1", commands.open(Secrets.CONSOLE_ID, "9NGAME1"))
        assertEquals("9NGAME1", parseObject(service.requests.last().body!!)!!.children("parameters").single().text("oneStoreProductId"))
        assertTrue(lines.none { "9NGAME1" in it })
    }

    @Test fun aRefusalSaysItsStatusAndCode() {
        val refused = failure({ FakeService.error(403, "RemoteManagementDisabled") })
        assertEquals(Triple(XboxFailure.REFUSED, 403, "RemoteManagementDisabled"), Triple(refused.failure, refused.status, refused.code))
        assertEquals("a refusal is not asked twice", 1, service.count(XboxCommands.TURN_OFF))
        val late = failure({ HttpsAnswer(200, """{"status":{"errorCode":"XboxNotFound"}}""") })
        assertEquals("taken as a request, refused as a command", Triple(XboxFailure.REFUSED, 200, "XboxNotFound"), Triple(late.failure, late.status, late.code))
    }

    @Test fun withoutANetworkTheConsoleStaysOn() {
        assertEquals(XboxFailure.NO_NETWORK, failure({ throw IOException("offline") }).failure)
        assertEquals(XboxFailure.SERVICE_DOWN, failure({ HttpsAnswer(503, "") }).failure)
    }

    @Test fun anExpiredTokenIsRenewedOnce() {
        turnOff({ HttpsAnswer(401, "") }, { HttpsAnswer(202, "") })
        assertEquals(listOf(2, 1), listOf(service.count(XboxCommands.TURN_OFF), service.count("token renewal")))
        assertEquals(XboxFailure.REFUSED to 401, failure({ HttpsAnswer(401, "") }).run { failure to status })
        assertEquals("and not for ever", 2, service.count(XboxCommands.TURN_OFF))
    }
}

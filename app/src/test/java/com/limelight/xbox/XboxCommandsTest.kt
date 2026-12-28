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
        service.override = { r, before -> if (r.step == XboxCommands.STEP) answers[minOf(before, answers.size - 1)]() else null }
        try {
            XboxCommands(service, tokens, log) { "command-1" }.turnOff(Secrets.CONSOLE_ID)
        } finally {
            for (secret in Secrets.all) assertFalse(secret, lines.any { secret in it })
        }
    }

    private fun failure(vararg answers: () -> HttpsAnswer) = assertThrows(XboxException::class.java) { turnOff(*answers) }

    @Test fun theCommandNamesTheConsoleAndTheAnswerIsLoggedWithoutNames() {
        turnOff({ HttpsAnswer(200, """{"status":{"errorCode":"OK","errorMessage":"done for ${Secrets.GAMERTAG} now"},"opId":"${Secrets.SESSION}","uiText":null}""") })
        val request = service.requests.last()
        assertEquals("POST" to "https://xccs.xboxlive.com/commands", request.method to request.url)
        assertEquals("XBL3.0 x=${Secrets.HASH};${Secrets.XSTS}", request.headers["Authorization"])
        val body = parseObject(request.body!!)!!
        assertEquals(listOf("Xbox", "Power", "TurnOff", "command-1", Secrets.CONSOLE_ID), listOf("destination", "type", "command", "sessionId", "linkedXboxId").map(body::text))
        assertTrue(lines.toString(), lines.any { it.startsWith("turn off: HTTP 200 ") && "status {errorCode OK, errorMessage (text)}" in it })
    }

    @Test fun aRefusalSaysItsStatusAndCode() {
        val refused = failure({ FakeService.error(403, "RemoteManagementDisabled") })
        assertEquals(Triple(XboxFailure.REFUSED, 403, "RemoteManagementDisabled"), Triple(refused.failure, refused.status, refused.code))
        assertEquals("a refusal is not asked twice", 1, service.count(XboxCommands.STEP))
        val late = failure({ HttpsAnswer(200, """{"status":{"errorCode":"XboxNotFound"}}""") })
        assertEquals("taken as a request, refused as a command", Triple(XboxFailure.REFUSED, 200, "XboxNotFound"), Triple(late.failure, late.status, late.code))
    }

    @Test fun withoutANetworkTheConsoleStaysOn() {
        assertEquals(XboxFailure.NO_NETWORK, failure({ throw IOException("offline") }).failure)
        assertEquals(XboxFailure.SERVICE_DOWN, failure({ HttpsAnswer(503, "") }).failure)
    }

    @Test fun anExpiredTokenIsRenewedOnce() {
        turnOff({ HttpsAnswer(401, "") }, { HttpsAnswer(202, "") })
        assertEquals(listOf(2, 1), listOf(service.count(XboxCommands.STEP), service.count("token renewal")))
        assertEquals(XboxFailure.REFUSED to 401, failure({ HttpsAnswer(401, "") }).run { failure to status })
        assertEquals("and not for ever", 2, service.count(XboxCommands.STEP))
    }
}

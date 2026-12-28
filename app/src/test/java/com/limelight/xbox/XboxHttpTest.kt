package com.limelight.xbox

import com.limelight.diag.ReportServer
import com.limelight.diag.ServerAnswer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The calls as they leave the device, and what a refused or broken answer becomes. */
class XboxHttpTest {
    private val lines = ArrayList<String>()
    private val log = XboxLog { lines += it }

    private fun <T> served(answer: ServerAnswer, body: (XboxHttp, ReportServer) -> T): T = ReportServer { answer }.use { body(OkXboxHttp(OkHttpClient()), it) }

    @Test fun aCallCarriesItsHeadersAndItsBodyUnchanged() = served(ServerAnswer(202, "{\"a\":1}")) { http, server ->
        val answer = http.send(XboxRequest.json("step", server.url + "/x", mapOf("X-Test" to "1"), json("text" to "čaj")))
        assertEquals(202 to "{\"a\":1}", answer.code to answer.body)
        http.send(XboxRequest.form("step", server.url + "/f", "scope" to "a b", "code" to "x&y"))
        http.send(XboxRequest("step", "GET", server.url + "/g"))
        val (json, form, get) = server.requests.toList()
        assertEquals(listOf("POST", "/x", "1", "{\"text\":\"čaj\"}"), listOf(json.method, json.path, json.headers["x-test"], json.text))
        assertEquals("no charset is added", "application/json", json.headers["content-type"])
        assertEquals("application/x-www-form-urlencoded" to "scope=a+b&code=x%26y", form.headers["content-type"] to form.text)
        assertEquals("GET" to "", get.method to get.text)
    }

    @Test fun aCallThatTakesTooLongIsNoNetwork() = served(ServerAnswer(hang = true)) { http, server ->
        val failure = assertThrows(XboxException::class.java) { http.call(XboxRequest("slow", "GET", server.url, limitMs = 200), log) }
        assertEquals(XboxFailure.NO_NETWORK to "slow", failure.failure to failure.step)
        assertTrue(lines.single(), lines.single().startsWith("slow: no answer ("))
    }

    /** A 307 would repeat the body, which may hold a token, wherever the answer points. */
    @Test fun aRedirectIsAnAnswerAndNotFollowed() = ReportServer { ServerAnswer(if (it.path == "/a") 307 else 200, headers = mapOf("Location" to "/b")) }.use { server ->
        assertEquals(307, OkXboxHttp().send(XboxRequest.form("step", server.url + "/a", "refresh_token" to "secret")).code)
        assertEquals(listOf("/a"), server.requests.map { it.path })
    }

    @Test fun leavingEndsACallThatWaitsForItsAnswer() = served(ServerAnswer(hang = true)) { http, server ->
        var failure: XboxFailure? = null
        val caller = kotlin.concurrent.thread { failure = runCatching { http.call(XboxRequest("slow", "GET", server.url), log) }.exceptionOrNull().let { (it as XboxException).failure } }
        while (server.requests.isEmpty()) Thread.sleep(5)
        caller.interrupt()
        caller.join(3_000)
        assertEquals("long before the call's own limit", XboxFailure.CANCELLED, failure)
    }

    @Test fun aLeavingPlayerIsNoFailureOfTheNetwork() {
        val http = XboxHttp { Thread.currentThread().interrupt(); throw IOException("interrupted") }
        assertEquals(XboxFailure.CANCELLED, assertThrows(XboxException::class.java) { http.call(XboxRequest("s", "GET", "u"), log) }.failure)
        assertTrue(Thread.interrupted())
    }

    @Test fun anAnswerIsLoggedWithoutItsFreeText() {
        val o = json("version" to 3, "on" to true, "state" to "Ready", "title" to "A game of the player", "inner" to json("list" to listOf(1, 2)))
        assertEquals("{version 3, on true, state Ready, title (text), inner {list [2]}}", XboxLog.fields(o))
    }

    @Test fun everyServicesErrorCodeIsFoundAndFreeTextIsNot() {
        for ((body, code) in listOf(
            json("error" to "invalid_grant") to "invalid_grant", json("XErr" to 2148916233L) to "2148916233", json("code" to "Busy") to "Busy", json("errorCode" to "E1") to "E1",
            json("errorDetails" to json("code" to "Nested")) to "Nested", json("error" to json("code" to "Inner")) to "Inner", json("other" to 1) to null,
            json("error" to "The console of a player") to null,
        )) assertEquals(body.toString(), code, errorCode(body.toString()))
        assertNull(errorCode("<html>"))
        fun failure(status: Int, body: String) = assertThrows(XboxException::class.java) { com.limelight.online.HttpsAnswer(status, body).objectOrFail("step", log) }
        assertEquals(XboxFailure.REFUSED to "Busy", failure(403, "{\"code\":\"Busy\"}").run { failure to code })
        assertEquals(XboxFailure.UNREADABLE, failure(200, "<html>").failure)
        assertEquals(listOf("step: HTTP 403 Busy", "step: HTTP 200"), lines)
        val down = XboxHttp { com.limelight.online.HttpsAnswer(503, "") }
        assertEquals(XboxFailure.SERVICE_DOWN, assertThrows(XboxException::class.java) { down.call(XboxRequest("s", "GET", "u"), log) }.failure)
        assertEquals("s: HTTP 503", lines.last())
    }
}

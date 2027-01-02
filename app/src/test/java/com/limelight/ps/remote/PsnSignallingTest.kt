package com.limelight.ps.remote

import com.google.gson.JsonParser
import com.limelight.ps.PsException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** PSN bodies, session messages and the notification queue (spec 9.2-9.6). */
@RunWith(RobolectricTestRunner::class)
class PsnSignallingTest {
    @Test fun sessionMessagesRoundTripAndSonysMissingValueIsRepaired() {
        val m = PsnSessionMessage(PsnSessionMessage.OFFER, 3, sid = 77, peerSid = 88, natType = 2,
            candidates = listOf(PsCandidate(PsCandidate.Type.STUN, "203.0.113.4", 6000)), localHashedId = Base64.getEncoder().encodeToString(ByteArray(20) { 5 }),
            accountId = "123456")
        val payload = PsnSessionMessage.payload(m)
        assertTrue(payload.startsWith("ver=1.0, type=text, body={"))
        val o = JsonParser.parseString(payload.substringAfter("body=")).asJsonObject
        val req = o.getAsJsonObject("connRequest")
        assertEquals(Base64.getEncoder().encodeToString(ByteArray(16)), req.get("skey").asString)
        assertEquals("REMOTE_PLAY", req.getAsJsonObject("localPeerAddr").get("platform").asString)
        assertEquals("123456", req.getAsJsonObject("localPeerAddr").get("accountId").asString)
        assertEquals("", req.get("defaultRouteMacAddr").asString)
        val back = PsnSessionMessage.parse(payload)!!
        assertEquals(m.copy(accountId = ""), back)
        assertArrayEquals(ByteArray(20) { 5 }, back.hashedId)
        // RESULT has an empty connRequest
        assertEquals("{}", JsonParser.parseString(PsnSessionMessage(PsnSessionMessage.RESULT, 3).json()).asJsonObject.get("connRequest").toString())
        // Sony's invalid JSON
        val sony = "ver=1.0, type=text, body={\"action\":\"OFFER\",\"reqId\":1,\"error\":0,\"connRequest\":{\"sid\":5,\"localPeerAddr\":,\"candidate\":[]}}"
        assertEquals(5, PsnSessionMessage.parse(sony)!!.sid)
        assertEquals("{\"a\":{},\"localPeerAddr\":{\"x\":1}}", PsnSessionMessage.repair("{\"a\":{},\"localPeerAddr\":{\"x\":1}}"))
        assertNull(PsnSessionMessage.parse("no body"))
    }

    @Test fun psnBodies() {
        val create = JsonParser.parseString(PsnApi.createSessionBody("uuid-1")).asJsonObject
        val member = create.getAsJsonArray("remotePlaySessions")[0].asJsonObject.getAsJsonArray("members")[0].asJsonObject
        assertEquals("me", member.get("accountId").asString)
        assertEquals("uuid-1", member.getAsJsonArray("pushContexts")[0].asJsonObject.get("pushContextId").asString)

        val start = JsonParser.parseString(PsnApi.startBody("ABCDEF", "9223372036854775807", "sess", ByteArray(16) { 1 }, ByteArray(16) { 2 })).asJsonObject
        val detail = start.getAsJsonObject("commandDetail")
        assertEquals("remotePlay", detail.get("commandType").asString)
        assertEquals("abcdef", detail.get("duid").asString)
        assertEquals("SQS", detail.get("messageDestination").asString)
        assertEquals("PS5", detail.get("platform").asString)
        val initial = detail.getAsJsonObject("parameters").get("initialParams").asString
        assertTrue(initial.contains("\"accountId\":9223372036854775807,"))
        val params = JsonParser.parseString(initial).asJsonObject
        assertEquals("sess", params.get("sessionId").asString)
        assertEquals("Windows", params.get("clientType").asString)
        assertEquals(0, params.get("roomId").asInt)
        assertArrayEquals(ByteArray(16) { 1 }, Base64.getDecoder().decode(params.get("data1").asString))

        val msg = JsonParser.parseString(PsnApi.messageBody("42", "DUID", PsnSessionMessage(PsnSessionMessage.RESULT, 1))).asJsonObject
        assertEquals("remote_play:1", msg.get("channel").asString)
        val to = msg.getAsJsonArray("to")[0].asJsonObject
        assertEquals("42", to.get("accountId").asString)
        assertEquals("duid", to.get("deviceUniqueId").asString)
        assertEquals("PS5", to.get("platform").asString)
        assertTrue(msg.get("payload").asString.startsWith("ver=1.0, type=text, body="))
    }

    @Test fun psnAnswers() {
        val number = JsonParser.parseString("{\"remotePlaySessions\":[{\"sessionId\":\"s-1\",\"members\":[{\"accountId\":1234567890123}]}]}")
        assertEquals("s-1" to "1234567890123", PsnApi.parseSession(number))
        val text = JsonParser.parseString("{\"remotePlaySessions\":[{\"sessionId\":\"s-2\",\"members\":[{\"accountId\":\"99\"}]}]}")
        assertEquals("s-2" to "99", PsnApi.parseSession(text))
        assertNull(PsnApi.parseSession(JsonParser.parseString("{}")))

        val consoles = PsnApi.parseConsoles(JsonParser.parseString("{\"clients\":[{\"duid\":\"AA\",\"device\":{\"name\":\"PS5-123\",\"enabledFeatures\":[\"remotePlay\"]}}," +
            "{\"duid\":\"BB\",\"device\":{\"name\":\"Salon\",\"enabledFeatures\":[]}}]}"))
        assertEquals(listOf(PsnConsole("aa", "PS5-123", true), PsnConsole("bb", "Salon", false)), consoles)
        assertEquals("aa", PsRemoteSession.match(consoles, listOf("ps5-123"))!!.duid)
        assertEquals("aa", PsRemoteSession.match(consoles, listOf("Other"))!!.duid) // the only one with Remote Play
        assertNull(PsRemoteSession.match(consoles + PsnConsole("cc", "Two", true), listOf("Other")))

        val inner = Base64.getEncoder().encodeToString(ByteArray(20) { it.toByte() })
        val custom = Base64.getEncoder().encodeToString(inner.toByteArray())
        assertArrayEquals(ByteArray(16) { it.toByte() }, PsnApi.customData1(custom))
        assertNull(PsnApi.customData1("!!"))
    }

    /** PSN changes its answers without a word: what is missing or of another kind is left out, the rest stays usable. */
    @Test fun damagedAnswersGiveWhatIsThere() {
        fun consoles(json: String) = PsnApi.parseConsoles(JsonParser.parseString(json))
        for (none in listOf("{}", "[]", "{\"clients\":{}}", "{\"clients\":[1,null,{}]}")) assertEquals(none, emptyList<PsnConsole>(), consoles(none))
        assertEquals(emptyList<PsnConsole>(), PsnApi.parseConsoles(null))
        assertEquals(listOf(PsnConsole("a", "", false), PsnConsole("b", "", false), PsnConsole("c", "Den", true)), consoles(
            "{\"clients\":[{\"duid\":\"A\"},{\"duid\":\"B\",\"device\":7},{\"duid\":\"C\",\"device\":{\"name\":\"Den\",\"enabledFeatures\":[\"x\",\"remotePlay\"]}}]}"))

        fun message(body: String) = PsnSessionMessage.parse("ver=1.0, type=text, body=$body")
        for (none in listOf("", "[]", "{", "{\"reqId\":1}", "{\"action\":{}}")) assertNull(none, message(none))
        assertEquals(PsnSessionMessage("OFFER", 0), message("{\"action\":\"OFFER\",\"connRequest\":[]}"))
        val offer = message("{\"action\":\"OFFER\",\"reqId\":\"x\",\"error\":\"y\",\"connRequest\":{\"sid\":5,\"peerSid\":{},\"candidate\":[3," +
            "{\"type\":\"UNKNOWN\",\"addr\":\"a\",\"port\":1},{\"type\":\"LOCAL\",\"addr\":\"192.168.1.2\",\"port\":9303}],\"localHashedId\":\"short\"}}")!!
        assertEquals(listOf(PsCandidate(PsCandidate.Type.LOCAL, "192.168.1.2", 9303)), offer.candidates)
        assertEquals(listOf(0, 0, 5, 0), listOf(offer.reqId, offer.error, offer.sid, offer.peerSid))
        assertNull("no 20 bytes", offer.hashedId)
        assertEquals(emptyList<PsCandidate>(), message("{\"action\":\"ACCEPT\",\"connRequest\":{\"candidate\":{}}}")!!.candidates)
    }

    @Test fun tokens() {
        val duid = PsnAuth.newDuid(ByteArray(16) { 0xAB.toByte() })
        assertEquals(48, duid.length)
        assertEquals("0000000700410080" + "ab".repeat(16), duid)
        val t = PsnAuth.parse("{\"access_token\":\"A\",\"refresh_token\":\"R\",\"expires_in\":3600}", duid, 1_000L)
        assertEquals(PsnTokens("A", "R", 3_601_000L, duid), t)
        assertTrue(t.fresh(nowMs = 1_000L))
        assertTrue(!t.fresh(nowMs = 3_601_000L - PsnTokens.REFRESH_MARGIN_MS))
        // A refresh answer without a refresh token keeps the old one
        assertEquals("R", PsnAuth.parse("{\"access_token\":\"B\",\"expires_in\":10}", duid, 0L, previousRefresh = "R").refresh)
        try { PsnAuth.parse("{\"access_token\":\"B\"}", duid, 0L); fail() } catch (_: PsException) {}
    }

    private fun notification(type: String, data: String) = "{\"dataType\":\"$type\",\"body\":{\"data\":$data}}"

    private fun messageNote(m: PsnSessionMessage) = notification(PsnNotification.SESSION_MESSAGE,
        "{\"sessionMessage\":{\"payload\":${com.google.gson.JsonPrimitive(PsnSessionMessage.payload(m))}}}")

    @Test fun notificationsAreQueuedAndOffersAcknowledgedOnce() {
        val sent = ArrayList<PsnSessionMessage>()
        // RESULTs on this thread, in order, for the assertions (the app sends them on their own thread)
        val n = PsnNotifications({ sent += it }, Executor { it.run() })
        n.deliver(notification(PsnNotification.CUSTOM_DATA1, "{\"customData1\":\"abc\"}"))
        n.deliver(notification(PsnNotification.MEMBER_CREATED, "{\"members\":[{\"deviceUniqueId\":\"ME\"}]}"))
        n.deliver(notification(PsnNotification.MEMBER_CREATED, "{\"members\":[{\"deviceUniqueId\":\"CONSOLE\"}]}"))
        n.deliver("not json")
        assertEquals("CONSOLE", n.await(PsnNotification.MEMBER_CREATED, 100, "console") { it.text("/body/data/members/0/deviceUniqueId") == "CONSOLE" }
            .text("/body/data/members/0/deviceUniqueId"))
        assertEquals("abc", n.await(PsnNotification.CUSTOM_DATA1, 100, "cd1").text("/body/data/customData1"))
        assertNotNull(n.await(PsnNotification.MEMBER_CREATED, 100, "member"))
        try { n.await(PsnNotification.MEMBER_CREATED, 50, "member"); fail() } catch (e: PsException) { assertTrue(e.message!!.contains("member")) }

        val offer = PsnSessionMessage(PsnSessionMessage.OFFER, 4, sid = 9)
        n.deliver(messageNote(offer))
        n.deliver(messageNote(offer)) // re-sent: acknowledged again, handed out once
        n.deliver(messageNote(PsnSessionMessage(PsnSessionMessage.RESULT, 1)))
        assertEquals(listOf(PsnSessionMessage(PsnSessionMessage.RESULT, 4), PsnSessionMessage(PsnSessionMessage.RESULT, 4)), sent)
        assertEquals(9, n.await(1000, "offer") { it.action == PsnSessionMessage.OFFER }.sid)
        assertEquals(1, n.await(1000, "result") { it.action == PsnSessionMessage.RESULT }.reqId)
        try { n.await(50, "offer") { it.action == PsnSessionMessage.OFFER }; fail() } catch (_: PsException) {}
        n.fail("closed")
        try { n.await(5000, "anything") { true }; fail() } catch (e: PsException) { assertTrue(e.message!!.contains("closed")) }
    }

    @Test fun aSlowResultReplyDoesNotHoldUpTheNotificationsBehindIt() {
        val release = CountDownLatch(1)
        val sent = CountDownLatch(1)
        val n = PsnNotifications({ release.await(5, TimeUnit.SECONDS); sent.countDown() })
        val started = System.nanoTime()
        n.deliver(messageNote(PsnSessionMessage(PsnSessionMessage.OFFER, 4, sid = 9)))
        n.deliver(notification(PsnNotification.CUSTOM_DATA1, "{\"customData1\":\"abc\"}"))
        // Both arrived while PSN still holds the RESULT call
        assertEquals("abc", n.await(PsnNotification.CUSTOM_DATA1, 1000, "cd1").text("/body/data/customData1"))
        assertEquals(9, n.await(1000, "offer") { it.action == PsnSessionMessage.OFFER }.sid)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_000)
        release.countDown()
        assertTrue(sent.await(5, TimeUnit.SECONDS))
    }

    @Test fun unreadNotificationsAreBounded() {
        val n = PsnNotifications({}, Executor { it.run() })
        repeat(PsnNotifications.MAX_QUEUED + 10) { i -> n.deliver(notification(PsnNotification.CUSTOM_DATA1, "{\"customData1\":\"$i\"}")) }
        // The oldest went first
        assertEquals("10", n.await(PsnNotification.CUSTOM_DATA1, 100, "cd1").text("/body/data/customData1"))
    }

    @Test fun closingEndsEveryWaitButTheLeave() {
        val n = PsnNotifications({}, Executor { it.run() })
        Thread { Thread.sleep(50); n.cancel("internet play: closed") }.start()
        val started = System.nanoTime()
        try { n.await(PsnNotification.MEMBER_CREATED, 10_000, "console"); fail() } catch (e: PsException) { assertTrue(e.message!!.contains("closed")) }
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
        // Leaving still waits for PSN's confirmation, either kind
        n.deliver(notification(PsnNotification.SESSION_DELETED, "{}"))
        assertEquals(PsnNotification.SESSION_DELETED, n.await(setOf(PsnNotification.MEMBER_DELETED, PsnNotification.SESSION_DELETED), 1000,
            "left", afterCancel = true).dataType)
    }

    @Test fun failuresBecomeTheReasonsThePlayerReads() {
        assertEquals(PsRemoteFailure.SIGN_IN, PsRemoteFailure.of(PsnSignInNeeded("HTTP 401")))
        assertEquals(PsRemoteFailure.PSN_UNREACHABLE, PsRemoteFailure.of(IOException("timeout")))
        assertEquals(PsRemoteFailure.PSN_UNREACHABLE, PsRemoteFailure.of(PsException("PSN session: HTTP 503", httpStatus = 503)))
        assertEquals(PsRemoteFailure.PSN_UNREACHABLE, PsRemoteFailure.of(PsnTimeout("PSN: no session created in time")))
        assertEquals(PsRemoteFailure.NAT, PsRemoteFailure.of(PsRemoteException(PsRemoteFailure.NAT, "no address answered")))
        assertEquals(PsRemoteFailure.OTHER, PsRemoteFailure.of(PsException("RUDP: no INIT_ACK")))
        // Every reason has its own text
        assertEquals(PsRemoteFailure.entries.size, PsRemoteFailure.entries.map { it.text }.toSet().size)
    }

    private class Record(override var pendingSession: String?) : PsnSessionRecord

    @Test fun aSessionLeftBehindIsLeftAtTheNextStart() {
        val left = ArrayList<String>()
        val record = Record("old")
        PsRemotePlay.leaveLeftover(record) { left += it }
        assertEquals(listOf("old"), left)
        assertNull(record.pendingSession)
        // Nothing recorded: nothing to leave
        PsRemotePlay.leaveLeftover(record) { fail("left without a session") }
    }

    @Test fun aSessionPsnNoLongerHasIsForgottenOneItCannotReachIsKept() {
        val gone = Record("old")
        PsRemotePlay.leaveLeftover(gone) { throw PsException("PSN leave: HTTP 404", httpStatus = 404) }
        assertNull(gone.pendingSession)
        val offline = Record("old")
        PsRemotePlay.leaveLeftover(offline) { throw IOException("no network") }
        assertEquals("old", offline.pendingSession)
    }

    @Test fun theLeaveAtTheEndForgetsASessionTheConsoleAlreadyEnded() {
        // The stream's end: PSN answers 404 when the console's side closed the session first; the next start must not leave it again
        val record = Record("s1")
        assertFalse(PsRemotePlay.leave(record, "s1", "the session") { throw PsException("PSN leave: HTTP 404", httpStatus = 404) })
        assertNull(record.pendingSession)
        // A confirmed leave
        record.pendingSession = "s2"
        assertTrue(PsRemotePlay.leave(record, "s2", "the session") {})
        assertNull(record.pendingSession)
        // No answer (the network is gone): kept for the next start
        record.pendingSession = "s3"
        assertFalse(PsRemotePlay.leave(record, "s3", "the session") { throw IOException("Software caused connection abort") })
        assertEquals("s3", record.pendingSession)
    }

    /** PSN answered in place (no network): records each request's Authorization header and path. */
    private fun psn(seen: MutableList<String>, code: Int = 204) = OkHttpClient.Builder().addInterceptor { chain ->
        val r = chain.request()
        seen += "${r.method} ${r.url.encodedPath} ${r.header("Authorization")}"
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body("".toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Test fun everyPsnCallTakesTheTokenOfItsMoment() {
        // After an hour's stream the leave uses the refreshed token, not the one the session started with
        var token = "first"
        val seen = ArrayList<String>()
        val api = PsnApi({ token }, psn(seen), "https://psn.example")
        api.leave("s1")
        token = "refreshed"
        api.leave("s1")
        assertEquals(listOf("DELETE /api/sessionManager/v1/remotePlaySessions/s1/members/me Bearer first",
            "DELETE /api/sessionManager/v1/remotePlaySessions/s1/members/me Bearer refreshed"), seen)
        try { PsnApi({ "t" }, psn(ArrayList(), 401), "https://psn.example").leave("s1"); fail() } catch (_: PsnSignInNeeded) {}
    }

    @Test fun theTokenGoesOnlyToSonysPushServer() {
        fun named(host: String): PsnApi = PsnApi({ "t" }, OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("")
                .body("{\"fqdn\":\"$host\"}".toResponseBody("application/json".toMediaType())).build()
        }.build())
        val sony = "44-234-166-159-pushcl.np.communication.playstation.net"
        assertEquals(sony, named(sony).pushServer())
        for (other in listOf("push.example.net", "playstation.net.example.com", "notplaystation.net", "a.example/.playstation.net", "u@a.playstation.net",
            "a.playstation.net:81", "a..playstation.net", ".playstation.net", "")) {
            try { named(other).pushServer(); fail("took $other") } catch (_: PsException) {}
        }
    }

    @Test fun aSessionClosedBeforeItOpensCallsNothing() {
        val seen = ArrayList<String>()
        val s = PsRemoteSession(PsnApi({ "t" }, psn(seen), "https://psn.example"), "DUID")
        s.close()
        s.close()
        try { s.open {}; fail("opened a closed session") } catch (_: PsException) {}
        assertTrue(seen.isEmpty())
    }
}

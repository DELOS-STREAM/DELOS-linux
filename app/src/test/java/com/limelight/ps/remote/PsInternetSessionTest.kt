package com.limelight.ps.remote

import com.google.gson.JsonParser
import com.limelight.ps.PsCodec
import com.limelight.ps.PsConstants
import com.limelight.ps.PsCtrl
import com.limelight.ps.PsException
import com.limelight.ps.PsTarget
import com.limelight.ps.RpCrypt
import com.limelight.shadows.ShadowPsStun
import com.limelight.shadows.ShadowPsnPush
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Internet play from PSN's session to the stream's own hole, with PSN and the console on this computer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, shadows = [ShadowPsnPush::class, ShadowPsStun::class])
class PsInternetSessionTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val duid = "aabbccdd"
    private val calls = CopyOnWriteArrayList<String>()
    private val record = object : PsnSessionRecord { @Volatile override var pendingSession: String? = null }
    private val console = Console()
    private val session = PsRemoteSession(PsnApi({ "token" }, psn(), "https://psn.example"), duid, record)
    private val steps = CopyOnWriteArrayList<PsRemoteStep>()

    @Before fun onANetwork() {
        assumeTrue("internet play needs an IPv4 address of its own", PsRemoteSession.lanAddress() != "0.0.0.0")
    }

    @After fun end() { session.close(); PsRemoteSession.awaitClosing(); console.close(); ShadowPsnPush.reset(); ShadowPsStun.address = "198.51.100.1" }

    private fun told(type: String, data: String) = ShadowPsnPush.notifications!!.deliver("{\"dataType\":\"$type\",\"body\":{\"data\":$data}}")

    /** Sony's servers: the session, the start command, which the console hears, and the messages between it and the app. */
    private fun psn() = OkHttpClient.Builder().addInterceptor { chain ->
        val r = chain.request()
        val path = r.url.encodedPath
        val body = r.body?.let { b -> Buffer().also(b::writeTo).readUtf8() }.orEmpty()
        calls += "${r.method} ${path.substringAfterLast("/v1/").substringAfterLast("/v2/")}"
        val answer = when {
            path.endsWith("/serveraddr") -> "{\"fqdn\":\"a-pushcl.np.communication.playstation.net\"}"
            path.endsWith("/remotePlaySessions") -> {
                told(PsnNotification.SESSION_CREATED, "{}")
                told(PsnNotification.MEMBER_CREATED, "{\"members\":[{\"deviceUniqueId\":\"me\"}]}")
                "{\"remotePlaySessions\":[{\"sessionId\":\"s1\",\"members\":[{\"accountId\":1234567890}]}]}"
            }
            path.endsWith("/commands") -> { console.wake(JsonParser.parseString(body).asJsonObject.getAsJsonObject("commandDetail")); "" }
            path.endsWith("/sessionMessage") -> { console.message(PsnSessionMessage.parse(JsonParser.parseString(body).asJsonObject.get("payload").asString)!!); "" }
            path.endsWith("/members/me") -> { told(PsnNotification.MEMBER_DELETED, "{}"); "" }
            else -> error(path)
        }
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(answer.toResponseBody("application/json".toMediaType())).build()
    }.build()

    /** A PS5 behind its own router: it joins the session, punches both holes and talks RUDP on the first one. */
    private inner class Console : AutoCloseable {
        private val control = DatagramSocket(0, loopback)
        val stream = DatagramSocket(0, loopback)
        private val hashed = ByteArray(20) { 7 }
        private val custom = ByteArray(16) { (it + 1).toByte() }
        private var data1 = ByteArray(0)
        private var data2 = ByteArray(0)
        private var offers = 0
        private var counter = 0x100
        private var from: InetSocketAddress? = null
        val nonce = ByteArray(16) { (it * 5).toByte() }
        val morning = ByteArray(16) { it.toByte() }
        /** Why it refuses the registration. */
        var refuses: String? = null
        /** Ctrl messages (header and body) as they came in. */
        val heard = LinkedBlockingQueue<ByteArray>()
        private val workers = listOf(control, stream).map { socket -> thread(isDaemon = true) { listen(socket) } }

        fun wake(command: com.google.gson.JsonObject) {
            assertEquals(duid, command.get("duid").asString)
            val start = JsonParser.parseString(command.getAsJsonObject("parameters").get("initialParams").asString).asJsonObject
            data1 = Base64.getDecoder().decode(start.get("data1").asString)
            data2 = Base64.getDecoder().decode(start.get("data2").asString)
            told(PsnNotification.MEMBER_CREATED, "{\"members\":[{\"deviceUniqueId\":\"${duid.uppercase()}\"}]}")
            val inner = Base64.getEncoder().encodeToString(custom)
            told(PsnNotification.CUSTOM_DATA1, "{\"customData1\":\"${Base64.getEncoder().encodeToString(inner.toByteArray())}\"}")
            offer(control)
        }

        private fun offer(socket: DatagramSocket) = say(PsnSessionMessage(PsnSessionMessage.OFFER, 10 + ++offers, sid = 0x4242,
            candidates = listOf(PsCandidate(PsCandidate.Type.LOCAL, "127.0.0.1", socket.localPort)), localHashedId = Base64.getEncoder().encodeToString(hashed)))

        private fun say(m: PsnSessionMessage) = told(PsnNotification.SESSION_MESSAGE, "{\"sessionMessage\":{\"payload\":${com.google.gson.JsonPrimitive(PsnSessionMessage.payload(m))}}}")

        fun message(m: PsnSessionMessage) {
            if (m.action == PsnSessionMessage.OFFER) say(PsnSessionMessage(PsnSessionMessage.RESULT, m.reqId))
            if (m.action == PsnSessionMessage.ACCEPT) {
                say(PsnSessionMessage(PsnSessionMessage.ACCEPT, 20 + offers, sid = 0x4242))
                if (offers == 1) offer(stream)
            }
        }

        private fun listen(socket: DatagramSocket) {
            val buffer = ByteArray(4096)
            while (!socket.isClosed) {
                val p = DatagramPacket(buffer, buffer.size)
                try { socket.receive(p) } catch (_: Exception) { return }
                val at = InetSocketAddress(p.address, p.port)
                fun reply(b: ByteArray) = socket.send(DatagramPacket(b, b.size, at))
                if (PsCheckPacket.kind(buffer, p.length) == PsCheckPacket.REQUEST)
                    reply(PsCheckPacket.response(hashed, buffer.copyOfRange(4, 24), 0x4242, 1, PsCheckPacket.requestId(buffer), at))
                else if (socket === control) { from = at; PsRudpFrame.parse(buffer, p.length).let { rudp(it, ::reply) } }
            }
        }

        private var finishes = false

        private fun rudp(frames: List<PsRudpFrame>, reply: (ByteArray) -> Unit) {
            val first = frames.firstOrNull() ?: return
            when (first.type) {
                PsRudpFrame.INIT -> reply(PsRudpFrame.build(PsRudpFrame.INIT_ACK, ByteArray(8) + "COOKIE".toByteArray()))
                PsRudpFrame.COOKIE -> reply(PsRudpFrame.build(PsRudpFrame.COOKIE_ACK, u16(counter++) + ByteArray(2)))
                PsRudpFrame.SESSION -> {
                    val request = frames[1].data.copyOfRange(2, frames[1].data.size)
                    finishes = !String(request, Charsets.ISO_8859_1).startsWith("GET /sie/ps5/rp/sess/ctrl")
                    reply(PsRudpFrame.build(PsRudpFrame.DATA, u16(counter++) + answer(request)))
                }
                PsRudpFrame.ACK -> if (finishes) { finishes = false; reply(PsRudpFrame.build(PsRudpFrame.FINISH, ByteArray(0))) }
                PsRudpFrame.DATA -> {
                    heard += first.data.copyOfRange(2, first.data.size)
                    reply(PsRudpFrame.build(PsRudpFrame.ACK, u16(counter) + u16(first.counter + 1) + byteArrayOf(0, 0x92.toByte())))
                }
            }
        }

        private fun answer(request: ByteArray): ByteArray {
            val text = String(request, Charsets.ISO_8859_1)
            if (text.startsWith("GET /sie/ps5/rp/sess/init")) return "HTTP/1.1 200 OK\r\nRP-Nonce: ${Base64.getEncoder().encodeToString(nonce)}\r\n\r\n".toByteArray()
            if (!text.startsWith("POST")) return "HTTP/1.1 200 OK\r\n\r\n".toByteArray()
            refuses?.let { return "HTTP/1.1 403 Forbidden\r\nRP-Application-Reason: $it\r\n\r\n".toByteArray() }
            // The key is hidden in the request: back out of the filler, then the same crypt as the app's
            val payload = request.copyOfRange(text.indexOf("\r\n\r\n") + 4, request.size)
            val hidden = payload.copyOfRange(0x191, 0x199) + payload.copyOfRange(0xC7, 0xCF)
            val key0 = payload[0x18D].toInt() and 0x1F
            val key1 = (payload[0].toInt() and 0xff) shr 3
            val ambassador = ByteArray(16) { i -> ((hidden[i].toInt() xor PsConstants.KEYS_1_PS5[i * 32 + key1].toInt()) + i - 0x2B).toByte() }
            val crypt = RpCrypt(PsTarget.PS5_1, PsInternetRegistrationRequest.bright(PsTarget.PS5_1, custom, data1, data2, key0), ambassador)
            val body = crypt.encrypt(0, ("PS5-RegistKey: 0a0b0c0d\r\nRP-Key: ${morning.joinToString("") { "%02x".format(it) }}\r\n" +
                "PS5-Mac: 112233445566\r\nPS5-Nickname: PS5-123\r\n").toByteArray())
            return "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray() + body
        }

        /** One ctrl message to the app. */
        fun tell(type: Int, body: ByteArray = ByteArray(0)) {
            val m = PsRudpFrame.build(PsRudpFrame.DATA, u16(counter++) + ByteBuffer.allocate(8 + body.size).putInt(body.size).putShort(type.toShort()).putShort(0).put(body).array())
            control.send(DatagramPacket(m, m.size, from))
        }

        override fun close() { control.close(); stream.close(); workers.forEach { it.join(1000) } }
        private fun u16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
    }

    @Test fun aConsoleFarAwayIsRegisteredAndStreamsThroughItsSecondHole() {
        ShadowPsnPush.failures = 2 // a mobile link loses the first handshakes
        session.open { steps += it }
        assertEquals(3, ShadowPsnPush.tries)
        assertEquals(listOf(PsRemoteStep.SESSION, PsRemoteStep.NAT, PsRemoteStep.WAKE, PsRemoteStep.CTRL_HOLE, PsRemoteStep.REGISTER), steps.toList())
        assertEquals("a crash from here on is cleaned up at the next start", "s1", record.pendingSession)
        assertEquals("PS5-123", session.registered.nickname)
        assertArrayEquals(console.morning, session.registered.morning)

        val ctrl = session.ctrl(PsCodec.HEVC)
        ctrl.open()
        val got = LinkedBlockingQueue<Pair<Int, ByteArray>>()
        thread(isDaemon = true) { runCatching { ctrl.readLoop { type, body -> session.onCtrlMessage(type); got += type to body } } }
        val crypt = RpCrypt.session(PsTarget.PS5_1, console.nonce, console.morning)
        console.tell(PsCtrl.SESSION_ID, crypt.encrypt(0, byteArrayOf(0) + "id-1".toByteArray()))
        val (type, body) = got.poll(10, TimeUnit.SECONDS)!!
        assertEquals(PsCtrl.SESSION_ID to "id-1", type to PsCtrl.sessionId(body))

        val data = session.openData()
        assertEquals(console.stream.localPort, data.port)
        val switch = thread { Thread.sleep(50); while (console.heard.poll(10, TimeUnit.SECONDS)?.let { ByteBuffer.wrap(it, 4, 2).short.toInt() != PsRemoteSession.SWITCH_REQUEST } == true); console.tell(PsRemoteSession.SWITCH_TO_STREAM) }
        session.switchToStream()
        switch.join(1000)

        // Closing ctrl closes everything and leaves PSN's session, so the next start is not refused
        ctrl.close()
        PsRemoteSession.awaitClosing()
        assertTrue(data.isClosed && ShadowPsnPush.closed)
        assertEquals("$calls", 1, calls.count { it == "DELETE remotePlaySessions/s1/members/me" })
        assertNull(record.pendingSession)
    }

    private fun fails(): PsRemoteFailure = try { session.open { steps += it }; throw AssertionError("it opened") } catch (e: PsRemoteException) { e.failure }

    @Test fun aNetworkThatBlocksUdpIsNamedBeforeTheConsoleIsWoken() {
        ShadowPsStun.address = null
        assertEquals(PsRemoteFailure.UDP_BLOCKED, fails())
        assertEquals(PsRemoteStep.NAT, steps.last())
        assertTrue(calls.none { it.endsWith("commands") })
    }

    @Test fun aConsoleThatRefusesTheRegistrationIsNamed() {
        console.refuses = "80108b09"
        assertEquals(PsRemoteFailure.REGISTRATION, fails())
        assertEquals(PsRemoteStep.REGISTER, steps.last())
    }

    @Test fun withoutPsnsPushSocketNoSessionIsMade() {
        ShadowPsnPush.failures = 3
        assertEquals(PsRemoteFailure.PSN_UNREACHABLE, fails())
        assertTrue(calls.none { it.startsWith("POST") })
    }

    @Test fun leavingDuringTheStartEndsItAtOnce() {
        val failed = LinkedBlockingQueue<Exception>()
        val starting = thread { try { session.open { steps += it; if (it == PsRemoteStep.CTRL_HOLE) thread { session.close() } } } catch (e: Exception) { failed += e } }
        // A hole alone may take ten seconds
        starting.join(5_000)
        assertTrue("the start goes on", failed.poll() != null)
        PsRemoteSession.awaitClosing()
        assertEquals("$calls", 1, calls.count { it == "DELETE remotePlaySessions/s1/members/me" })
        try { session.openData(); fail() } catch (_: PsException) {}
    }
}

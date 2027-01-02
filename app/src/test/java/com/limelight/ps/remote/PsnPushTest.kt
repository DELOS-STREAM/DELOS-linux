package com.limelight.ps.remote

import com.limelight.ps.PsException
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** PSN's push socket against a WebSocket server on this computer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PsnPushTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val client = OkHttpClient()
    private val notifications = PsnNotifications({})
    private val push = PsnPush(notifications)
    private val requests = LinkedBlockingQueue<String>()

    @After fun close() { push.close(); server.close(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll() }

    private fun serve(accepts: Boolean, then: (Socket) -> Unit = {}) = thread(isDaemon = true) {
        val socket = server.accept()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(socket.getInputStream().read().toChar())
        requests += head.toString()
        val key = Regex("Sec-WebSocket-Key: (.*)\r\n").find(head)!!.groupValues[1]
        val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
        socket.getOutputStream().apply {
            write((if (accepts) "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n"
                else "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n").toByteArray())
            flush()
        }
        then(socket)
    }

    private fun Socket.say(opcode: Int, text: ByteArray) = getOutputStream().apply { write(byteArrayOf((0x80 or opcode).toByte(), text.size.toByte()) + text); flush() }
    private fun connect() = push.connect("a.playstation.net", "token", client, "http://127.0.0.1:${server.localPort}/np/pushNotification")

    @Test fun whatSonySaysReachesTheStepThatWaitsForIt() {
        serve(accepts = true) { it.say(1, "{\"dataType\":\"a\",\"n\":1}".toByteArray()); it.say(2, "{\"dataType\":\"b\",\"n\":2}".toByteArray()) }
        connect()
        assertTrue(requests.poll(5, TimeUnit.SECONDS)!!.contains("Authorization: Bearer token\r\n"))
        assertEquals("2", notifications.await("b", 5000, "b").text("/n"))
        assertEquals("1", notifications.await("a", 5000, "a").text("/n"))
    }

    @Test fun aRefusalSaysWhy() {
        serve(accepts = false)
        try { connect(); fail() } catch (e: PsException) { assertTrue(e.message, e.message!!.contains("HTTP 403")) }
    }

    @Test fun aStepDoesNotWaitOnASocketThatIsGone() {
        serve(accepts = true) { it.close() }
        connect()
        val began = System.nanoTime()
        try { notifications.await("a", 30_000, "a"); fail() } catch (e: PsRemoteException) { assertEquals(PsRemoteFailure.PSN_UNREACHABLE, e.failure) }
        assertTrue(System.nanoTime() - began < TimeUnit.SECONDS.toNanos(10))
    }
}

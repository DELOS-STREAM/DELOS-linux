package com.limelight.ps

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The ctrl channel against a scripted console on loopback: nonce, ctrl acceptance, refusals, heartbeats and messages. */
class PsCtrlLoopbackTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val server = ServerSocket(0, 2, loopback).apply { soTimeout = 5000 }
    private val nonce = ByteArray(16) { (it * 7).toByte() }
    private val console = PsRegisteredConsole(PsTarget.PS5_1, "0a0b0c0d".toByteArray(), ByteArray(16) { it.toByte() }, ByteArray(6), "PS5", 2)
    private val crypt = RpCrypt.session(PsTarget.PS5_1, nonce, console.morning)

    @After fun close() { server.close() }

    private fun readHeader(input: InputStream): String {
        val b = StringBuilder()
        while (!b.endsWith("\r\n\r\n")) { val c = input.read(); if (c < 0) break; b.append(c.toChar()) }
        return b.toString()
    }

    private fun answer(socket: Socket, head: String) = socket.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); flush() }

    /** A console that answers the session init with [initHead] and, if given, the ctrl request with [ctrlHead]. */
    private fun console(initHead: String, ctrlHead: String?, afterCtrl: (Socket) -> Unit = {}): Thread = thread(isDaemon = true) {
        server.accept().use { s -> readHeader(s.getInputStream()); answer(s, initHead) }
        if (ctrlHead == null) return@thread
        server.accept().use { s -> readHeader(s.getInputStream()); answer(s, ctrlHead); afterCtrl(s) }
    }

    private val okInit get() = "HTTP/1.1 200 OK\r\nRP-Nonce: ${Base64.getEncoder().encodeToString(nonce)}\r\n\r\n"

    private fun frame(type: Int, body: ByteArray) =
        ByteBuffer.allocate(8 + body.size).putInt(body.size).putShort(type.toShort()).putShort(0).put(body).array()

    @Test fun ctrlOpensAnswersHeartbeatsAndDeliversDecryptedMessages() {
        val replies = LinkedBlockingQueue<ByteArray>()
        val serverType = Base64.getEncoder().encodeToString(crypt.encrypt(0, byteArrayOf(5)))
        val peer = console(okInit, "HTTP/1.1 200 OK\r\nRP-Server-Type: $serverType\r\n\r\n") { s ->
            val out: OutputStream = s.getOutputStream()
            out.write(frame(PsCtrl.HEARTBEAT_REQ, ByteArray(0)))
            out.write(frame(PsCtrl.SESSION_ID, crypt.encrypt(1, byteArrayOf(0x4A) + "ABC123".toByteArray())))
            out.flush()
            val header = ByteArray(8)
            s.getInputStream().read(header)
            replies.put(header)
        }
        val ctrl = PsCtrl(loopback, server.localPort, console, PsCodec.HEVC)
        ctrl.open(ByteArray(32) { 1 })
        assertEquals(5, ctrl.serverType)
        val messages = LinkedBlockingQueue<Pair<Int, ByteArray>>()
        val reader = thread(isDaemon = true) { ctrl.readLoop { type, payload -> messages.put(type to payload) } }
        val (type, payload) = messages.poll(5, TimeUnit.SECONDS) ?: error("no message")
        assertEquals(PsCtrl.SESSION_ID, type)
        assertEquals("ABC123", PsCtrl.sessionId(payload))
        val reply = replies.poll(5, TimeUnit.SECONDS) ?: error("no heartbeat reply")
        assertEquals(PsCtrl.HEARTBEAT_REP, ByteBuffer.wrap(reply, 4, 2).short.toInt() and 0xFFFF)
        ctrl.close()
        reader.join(5000)
        peer.join(5000)
    }

    private fun refused(initHead: String, ctrlHead: String? = null): PsException {
        val peer = console(initHead, ctrlHead)
        try {
            PsCtrl(loopback, server.localPort, console, PsCodec.H264).open()
            fail("the console refused")
            throw IllegalStateException()
        } catch (e: PsException) {
            return e
        } finally { peer.join(5000) }
    }

    @Test fun refusalsCarryTheConsolesReason() {
        assertEquals(0x80108b10, refused("HTTP/1.1 403 Forbidden\r\nRP-Application-Reason: 0x80108b10\r\n\r\n").reason)
        assertTrue(refused("HTTP/1.1 200 OK\r\n\r\n").message!!.contains("nonce"))
        assertTrue(refused("HTTP/1.1 200 OK\r\nRP-Nonce: AAAA\r\n\r\n").message!!.contains("nonce size"))
        assertEquals(0x1L, refused(okInit, "HTTP/1.1 401 No\r\nRP-Application-Reason: 1\r\n\r\n").reason)
        assertTrue(refused(okInit, "HTTP/1.1 200 OK\r\nRP-Prohibit: 1\r\n\r\n").message!!.contains("cannot be streamed"))
    }

    @Test fun sessionAndCtrlRefusalsPreserveEveryKnownReasonForTheResultScreen() {
        for (reason in listOf(PsRegistError.IN_USE, PsRegistError.CRASHED, PsRegistError.RP_VERSION)) {
            val response = "HTTP/1.1 403 Forbidden\r\nRP-Application-Reason: 0x${reason.code.toString(16)}\r\n\r\n"
            for (error in listOf(refused(response), refused(okInit, response))) {
                assertEquals(reason.code, error.reason)
                assertEquals(reason.code.toInt(), error.stageErrorCode)
                assertEquals(403, error.httpStatus)
                assertTrue(error.sessionRefused)
            }
        }
    }

    @Test fun unknownRefusalsAndUnrelatedFailuresKeepTheirTechnicalCodes() {
        val unknown = refused(okInit, "HTTP/1.1 403 Forbidden\r\nRP-Application-Reason: 0x80108b99\r\n\r\n")
        assertEquals(0x80108b99.toInt(), unknown.stageErrorCode)
        assertTrue(unknown.sessionRefused)
        val transient = refused("HTTP/1.1 503 Unavailable\r\n\r\n")
        assertEquals(-1, transient.stageErrorCode)
        assertTrue(!transient.sessionRefused)
        assertEquals(-1, PsException("no nonce").stageErrorCode)
    }

    @Test fun httpResponsesAreReadExactly() {
        val r = PsHttp.readResponse(ByteArrayInputStream("HTTP/1.0 200 OK\r\nContent-Length: 3\r\nX:  y \r\n\r\nabc".toByteArray()))
        assertEquals(200, r.status)
        assertEquals("y", r.header("x"))
        assertEquals("3", r.header("CONTENT-LENGTH"))
        try { PsHttp.readResponse(ByteArrayInputStream("garbage\r\n\r\n".toByteArray())); fail() } catch (_: java.io.IOException) {}
        try { PsHttp.readResponse(ByteArrayInputStream("HTTP/1.1 200".toByteArray())); fail() } catch (_: java.io.EOFException) {}
        assertArrayEquals("ab".toByteArray(), PsHttp.readBody(ByteArrayInputStream("ab".toByteArray()), 5))
    }
}

package com.limelight.ps

import org.junit.Assert.*
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PsRegistrationErrorsLoopbackTest {
    @Test fun wrongStatusReturnsApplicationReasonInsteadOfAcceptingARegistration() {
        val loopback = InetAddress.getLoopbackAddress()
        val executor = Executors.newSingleThreadExecutor()
        DatagramSocket(null).use { discovery ->
            discovery.reuseAddress = true
            discovery.bind(InetSocketAddress(loopback, 9295))
            discovery.soTimeout = 3000
            ServerSocket(0, 1, loopback).use { server ->
                server.soTimeout = 3000
                val console = executor.submit {
                    val packet = DatagramPacket(ByteArray(100), 100)
                    discovery.receive(packet)
                    assertEquals("SRC3\u0000", packet.data.copyOf(packet.length).toString(Charsets.US_ASCII))
                    val reply = "RES3\u0000".toByteArray()
                    discovery.send(DatagramPacket(reply, reply.size, packet.socketAddress))
                    server.accept().use { socket ->
                        socket.soTimeout = 3000
                        socket.getInputStream().let { input ->
                            // Read request as lines, not as a response (the request deliberately has a quirky status line).
                            val header = java.io.ByteArrayOutputStream()
                            var tail = 0
                            while (tail != 0x0D0A0D0A) {
                                val b = input.read()
                                check(b >= 0)
                                header.write(b)
                                tail = (tail shl 8) or b
                            }
                            val text = header.toString("ISO-8859-1")
                            val length = Regex("Content-Length: (\\d+)").find(text)!!.groupValues[1].toInt()
                            assertEquals(length, PsHttp.readBody(input, length).size)
                        }
                        socket.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nRP-Application-Reason: 80108b10\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    }
                }
                try {
                    val failure = assertThrows(PsException::class.java) {
                        PsRegistrationClient.register(loopback, server.localPort, PsTarget.PS5_1, ByteArray(8), 12345678)
                    }
                    assertEquals(0x80108b10L, failure.reason)
                    assertEquals("registration refused: IN_USE", failure.message)
                    console.get(3, TimeUnit.SECONDS)
                } finally { executor.shutdownNow() }
            }
        }
    }
}

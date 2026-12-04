package com.limelight.shell.data

import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

class PhoneKeyReceiverTest {
    private class Session(validate: (String) -> Boolean = { it == "Accepted42" }) : AutoCloseable {
        val bound = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val saved = CopyOnWriteArrayList<String>()
        val states = CopyOnWriteArrayList<PhoneKeyReceiver.State>()
        lateinit var expire: () -> Unit
        var now = 0L
        var delay = 0L
        val receiver = PhoneKeyReceiver.start(bound, { it.name }, validate, { saved.add(it) }, { states.add(it) },
            clock = { now }, schedule = { ms, action ->
                delay = ms
                expire = action
                AutoCloseable { }
            })
        val uri = URI(receiver.url)

        fun request(path: String = uri.path, body: String? = null, origin: String? = null): String {
            return Socket(uri.host, uri.port).use { socket ->
                socket.soTimeout = 2_000
                val headers = if (body == null) "" else "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\n"
                val source = if (origin == null) "" else "Origin: $origin\r\n"
                val method = if (body == null) "GET" else "POST"
                socket.getOutputStream().write(("$method $path HTTP/1.1\r\nHost: ${uri.authority}\r\n$source$headers\r\n" + body.orEmpty()).toByteArray())
                socket.getInputStream().bufferedReader().readText()
            }
        }
        override fun close() = receiver.close()
    }

    @Test fun onlyExactCapabilityPathIsServed() = Session().use { s ->
        assertEquals(8, s.uri.path.drop(1).length)
        assertEquals(6, Base64.getUrlDecoder().decode(s.uri.path.drop(1)).size)
        assertTrue(s.request().endsWith("FORM"))
        assertTrue(s.request(path = s.uri.path + "?extra").startsWith("HTTP/1.1 404"))
        assertTrue(s.request(path = "/wrong", body = "key=Accepted42").endsWith("\r\n\r\n"))
        assertTrue(s.request(body = "key=Accepted42", origin = "http://wrong.invalid").startsWith("HTTP/1.1 404"))
        assertTrue(s.saved.isEmpty())
    }

    @Test fun formTrimsAndRejectsBadCharactersAndOversize() {
        fun key(form: String) = PhoneKeyReceiver.decodeKey(form.toByteArray())
        assertEquals("aB3", key("key=+aB3%20"))
        assertEquals("a".repeat(256), key("key=" + "a".repeat(256)))
        for (invalid in listOf("key=" + "a".repeat(257), "key=bad-", "key=%C3%A9", "key=+", "key=%", "key=one&key=two")) {
            assertNull(invalid, key(invalid))
        }
    }

    @Test fun firstValidKeyClosesListenerAndNeverEchoesIt() = Session().use { s ->
        assertTrue(s.request(body = "key=Rejected").endsWith("REJECTED"))
        val response = s.request(body = "key=Accepted42")
        assertTrue(response.endsWith("SAVED"))
        assertFalse(response.contains("Accepted42"))
        assertEquals(listOf("Accepted42"), s.saved.toList())
        // The listener is closed: the connection is refused or, while the kernel still drains its backlog, closed unanswered
        val again = try { s.request(body = "key=Accepted42") } catch (_: IOException) { "" }
        assertEquals("", again)
        assertEquals(listOf(PhoneKeyReceiver.State.CHECKING, PhoneKeyReceiver.State.REJECTED,
            PhoneKeyReceiver.State.CHECKING, PhoneKeyReceiver.State.SAVED), s.states.toList())
    }

    @Test fun fiveMinuteExpiryStopsTheListener(): Unit = Session().use { s ->
        assertEquals(300_000L, s.delay)
        s.now = 300_000L
        s.expire()
        assertEquals(listOf(PhoneKeyReceiver.State.EXPIRED), s.states.toList())
        assertEquals("", try { s.request() } catch (_: IOException) { "" })
    }

    @Test fun qrEncodesCompleteUrlWithFourModuleQuietZoneAndMediumCorrection() {
        val url = "http://192.0.2.2:42424/AaBbCcDdEeFfGgHhIiJjKk"
        val matrix = phoneKeyQr(url)
        val body = matrix.enclosingRectangle
        assertEquals(4, body[0])
        assertEquals(4, body[1])
        assertEquals(8 + body[2], matrix.width)
        val modules = Array(body[3]) { y -> BooleanArray(body[2]) { x -> matrix[x + 4, y + 4] } }
        val decoded = Decoder().decode(modules)
        assertEquals(url, decoded.text)
        assertEquals("M", decoded.ecLevel)
    }
}

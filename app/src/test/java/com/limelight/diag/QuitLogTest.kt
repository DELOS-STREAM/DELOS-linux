package com.limelight.diag

import com.limelight.nvstream.http.HostHttpResponseException
import java.net.ConnectException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import org.xmlpull.v1.XmlPullParserException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QuitLogTest {
    @Test fun successNamesTheCancelValueAndTime() {
        assertEquals("PC answered cancel=1 in 1234 ms", QuitLog.cancelLine("1", null, 1234))
    }

    @Test fun cancelZeroIsARefusal() {
        assertEquals("Quit failed: refused, cancel=0 after 5 ms", QuitLog.cancelLine("0", null, 5))
    }

    @Test fun unreachableDropsTheAddressFromTheExceptionMessage() {
        val line = QuitLog.cancelLine(null, ConnectException("Failed to connect to /192.168.0.10:47984"), 2000)
        assertEquals("Quit failed: unreachable, no cancel value after 2000 ms", line)
        assertFalse(line.contains("192.168"))
    }

    @Test fun hostStatusTimeoutTlsAndMalformedAnswersAreNamed() {
        assertEquals("Quit failed: status 503 (busy), no cancel value after 1 ms",
            QuitLog.cancelLine(null, HostHttpResponseException(503, "busy"), 1))
        assertEquals("Quit failed: another device's stream is running, cancel=1 after 1 ms",
            QuitLog.cancelLine("1", HostHttpResponseException(599, ""), 1))
        assertEquals("Quit failed: timed out, no cancel value after 1 ms", QuitLog.cancelLine(null, SocketTimeoutException("x"), 1))
        assertEquals("Quit failed: secure connection failed, no cancel value after 1 ms",
            QuitLog.cancelLine(null, SSLException("10.0.0.2"), 1))
        assertEquals("Quit failed: malformed answer, no cancel value after 1 ms",
            QuitLog.cancelLine(null, XmlPullParserException("bad"), 1))
        assertEquals("Quit failed: IllegalStateException, no cancel value after 1 ms",
            QuitLog.cancelLine(null, IllegalStateException("10.0.0.2"), 1))
    }
}

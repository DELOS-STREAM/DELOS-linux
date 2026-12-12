package com.limelight.ps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress
import java.util.Base64
import kotlin.concurrent.thread

/** The LAN route and the session id wait that internet play shares with it (PsRoute.kt). */
@RunWith(RobolectricTestRunner::class)
class PsRouteTest {
    private val sessionPayload = byteArrayOf(0x4A) + "ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray()

    @Test fun sessionIdArrivingDuringTheWaitIsReturned() {
        val w = PsSessionIdWait(internet = false)
        thread { Thread.sleep(50); w.onMessage(PsCtrl.SESSION_ID, sessionPayload) }
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ", w.await(5_000, shortenOnLogin = true))
        // Already there: no wait
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ", w.await(5_000, shortenOnLogin = false))
    }

    @Test fun noSessionIdTimesOut() {
        val w = PsSessionIdWait(internet = false)
        w.onMessage(PsCtrl.LOGIN, byteArrayOf(0))
        val t = System.nanoTime()
        assertNull(w.await(150, shortenOnLogin = true))
        assertTrue((System.nanoTime() - t) / 1_000_000 >= 140)
    }

    @Test fun aSuccessfulInternetLoginShortensOnlyTheFirstWait() {
        val w = PsSessionIdWait(internet = true, afterLoginMs = 100)
        w.onMessage(PsCtrl.LOGIN, byteArrayOf(0))
        var t = System.nanoTime()
        assertNull(w.await(10_000, shortenOnLogin = true))
        assertTrue((System.nanoTime() - t) / 1_000_000 < 2_000)
        t = System.nanoTime()
        assertNull(w.await(200, shortenOnLogin = false))
        assertTrue((System.nanoTime() - t) / 1_000_000 >= 190)
    }

    @Test fun aFailedLoginOrAnotherMessageDoesNotShorten() {
        val w = PsSessionIdWait(internet = true, afterLoginMs = 10)
        w.onMessage(PsCtrl.LOGIN, byteArrayOf(1))
        w.onMessage(PsCtrl.LOGIN, ByteArray(0))
        w.onMessage(PsCtrl.HEARTBEAT_REQ, ByteArray(0))
        val t = System.nanoTime()
        assertNull(w.await(150, shortenOnLogin = true))
        assertTrue((System.nanoTime() - t) / 1_000_000 >= 140)
    }

    @Test fun ownSessionIdIsSecondsThenBase64Of48Bytes() {
        val id = PsSessionIdWait.ownSessionId()
        // 48 bytes are 64 base64 characters, which may start with a digit too: the seconds are what comes before them
        val digits = id.dropLast(64)
        assertTrue(digits.isNotEmpty() && digits.all { it.isDigit() })
        assertEquals(48, Base64.getDecoder().decode(id.takeLast(64)).size)
        assertTrue(id.length in 24..78)
        assertNotEquals(id, PsSessionIdWait.ownSessionId())
    }

    @Test fun theLanRouteIsTheTcpPathWithItsRetries() {
        val console = PsRegisteredConsole(PsTarget.PS5_1, "0123abcd".toByteArray(), ByteArray(16), ByteArray(6), null, null)
        val r = PsLanRoute(InetAddress.getLoopbackAddress(), console, ctrlTries = 4)
        r.open()
        assertEquals(4, r.ctrlTries)
        assertEquals(PsTarget.PS5_1, r.target)
        assertFalse(r.lateSessionId)
        assertNull(r.openData())
        assertNull(r.failedStage(Exception("x")))
        r.ctrl(PsCodec.HEVC).close()
        r.onCtrlMessage(PsCtrl.SESSION_ID, sessionPayload)
        r.beforeStream()
        r.close()
    }

    @Test fun aConsoleFoundHereAlwaysTakesTheLanAlone() {
        assertEquals(listOf(PsRoutes.Kind.FOUND), PsRoutes.plan(found = true, storedOnLink = false, allowed = true, available = true))
        assertEquals(listOf(PsRoutes.Kind.FOUND), PsRoutes.plan(found = true, storedOnLink = true, allowed = false, available = false))
    }

    @Test fun atHomeAMissedSearchTriesTheStoredAddressBeforePsn() {
        // The stored address is on this device's subnet: the LAN first, the internet only when it does not answer
        assertEquals(listOf(PsRoutes.Kind.STORED, PsRoutes.Kind.INTERNET),
            PsRoutes.plan(found = false, storedOnLink = true, allowed = true, available = true))
    }

    @Test fun awayFromHomeInternetPlayIsTheOnlyRouteWhenItIsOn() {
        assertEquals(listOf(PsRoutes.Kind.INTERNET), PsRoutes.plan(found = false, storedOnLink = false, allowed = true, available = true))
        // Off (no sign-in kept, a PS4, DELOS for Linux): the stored address, as before internet play
        assertEquals(listOf(PsRoutes.Kind.STORED), PsRoutes.plan(found = false, storedOnLink = false, allowed = true, available = false))
    }

    @Test fun aLanSessionReconnectingNeverTakesTheInternet() {
        assertEquals(listOf(PsRoutes.Kind.STORED), PsRoutes.plan(found = false, storedOnLink = false, allowed = false, available = true))
        assertEquals(listOf(PsRoutes.Kind.STORED), PsRoutes.plan(found = false, storedOnLink = true, allowed = false, available = true))
    }

    @Test fun theSubnetTestComparesOnlyThePrefixBits() {
        fun a(s: String) = InetAddress.getByName(s).address
        assertTrue(PsRoutes.sameSubnet(a("192.168.1.20"), 24, a("192.168.1.200")))
        assertFalse(PsRoutes.sameSubnet(a("192.168.1.20"), 24, a("192.168.2.20")))
        assertTrue(PsRoutes.sameSubnet(a("10.1.2.3"), 8, a("10.200.0.1")))
        assertTrue(PsRoutes.sameSubnet(a("172.16.0.1"), 12, a("172.31.255.254")))
        assertFalse(PsRoutes.sameSubnet(a("172.16.0.1"), 12, a("172.32.0.1")))
        // Another family or a prefix out of range never matches
        assertFalse(PsRoutes.sameSubnet(a("fe80::1"), 64, a("192.168.1.2")))
        assertFalse(PsRoutes.sameSubnet(a("192.168.1.20"), 0, a("192.168.1.20")))
        assertTrue(PsRoutes.sameSubnet(a("2001:db8::1"), 64, a("2001:db8::abcd")))
    }
}

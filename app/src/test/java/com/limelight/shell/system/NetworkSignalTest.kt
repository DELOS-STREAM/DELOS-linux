package com.limelight.shell.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The network signal's pure logic: the modem's reading, the waiting before a problem counts, Wi-Fi stability and their sum. */
class NetworkSignalTest {
    @Test
    fun `no cells is unknown, not zero bars`() {
        assertNull(cellReading(emptyList()))
    }

    @Test
    fun `the bars are the weakest cell's and the name the newest technology`() {
        assertEquals(CellReading(2, "5G"), cellReading(listOf(CellSample("LTE", 4), CellSample("5G", 2))))
        assertEquals(CellReading(3, "LTE"), cellReading(listOf(CellSample("LTE", 3))))
        assertEquals(CellReading(1, ""), cellReading(listOf(CellSample("", 1))))
    }

    @Test
    fun `an LTE cell at minus 105 dBm or less is two bars at most`() {
        assertEquals(2, cellReading(listOf(CellSample("LTE", 4, lteRsrp = -105)))!!.bars)
        assertEquals(4, cellReading(listOf(CellSample("LTE", 4, lteRsrp = -104)))!!.bars)
        assertEquals(1, cellReading(listOf(CellSample("LTE", 1, lteRsrp = -118)))!!.bars)
    }

    @Test
    fun `a condition counts only after it lasted and ends only after it was gone`() {
        val d = Debounced(raiseMs = 5_000, clearMs = 10_000)
        assertFalse(d.update(true, 0))
        assertEquals(5_000L, d.dueAt())
        assertFalse(d.update(true, 4_999))
        assertTrue(d.update(true, 5_000))
        assertNull(d.dueAt())
        assertTrue(d.update(false, 6_000))
        assertEquals(16_000L, d.dueAt())
        assertTrue(d.update(false, 15_999))
        assertFalse(d.update(false, 16_000))
    }

    @Test
    fun `a value that flips back in time changes nothing`() {
        val d = Debounced(raiseMs = 5_000, clearMs = 10_000)
        d.update(true, 0)
        d.update(false, 3_000)
        assertFalse(d.update(true, 4_000))
        // The wait started again at 4 s
        assertFalse(d.update(true, 8_999))
        assertTrue(d.update(true, 9_000))
    }

    @Test
    fun `too few Wi-Fi samples say nothing`() {
        val w = WifiStability()
        w.sample(-50, 866, 0)
        w.sample(-80, 100, 1_000)
        w.sample(-50, 866, 2_000)
        assertNull(w.unstable(2_000))
    }

    @Test
    fun `a steady link is stable and a swinging one is not`() {
        val steady = WifiStability()
        for (i in 0 until 5) steady.sample(-55 - i, 866, i * 1_000L)
        assertEquals(false, steady.unstable(5_000))
        val swinging = WifiStability()
        listOf(-55, -62, -70, -58).forEachIndexed { i, rssi -> swinging.sample(rssi, 866, i * 1_000L) }
        assertEquals(true, swinging.unstable(4_000))
    }

    @Test
    fun `a halved link speed counts only on a weak signal`() {
        val weak = WifiStability()
        listOf(-68 to 866, -70 to 866, -72 to 433, -74 to 390).forEachIndexed { i, (rssi, mbps) -> weak.sample(rssi, mbps, i * 1_000L) }
        assertEquals(true, weak.unstable(4_000))
        val strong = WifiStability()
        listOf(-50 to 866, -51 to 866, -52 to 433, -53 to 390).forEachIndexed { i, (rssi, mbps) -> strong.sample(rssi, mbps, i * 1_000L) }
        assertEquals(false, strong.unstable(4_000))
    }

    @Test
    fun `two losses in the window are unstable and old samples leave it`() {
        val w = WifiStability()
        w.lost(0)
        assertNull(w.unstable(1_000))
        w.lost(10_000)
        assertEquals(true, w.unstable(10_000))
        assertEquals(30_000L, w.nextExpiry())
        // The first loss left the window
        assertNull(w.unstable(30_000))
    }

    @Test
    fun `a weak cellular signal is a problem only after five seconds on the cellular route`() {
        val j = SignalJudge()
        j.route = Route.CELLULAR
        j.cell = CellReading(2, "LTE")
        assertEquals(NetworkSignal(CellStatus(2, "LTE", SignalSeverity.OK), null), j.state(0))
        assertEquals(5_000L, j.nextCheck())
        assertEquals(NetworkSignal(CellStatus(2, "LTE", SignalSeverity.WARN), SignalProblem.WEAK_CELLULAR), j.state(5_000))
        // Good again: the pill stays for ten more seconds
        j.cell = CellReading(4, "LTE")
        assertEquals(SignalProblem.WEAK_CELLULAR, j.state(6_000).problem)
        assertNull(j.state(16_000).problem)
        assertEquals(SignalSeverity.OK, j.state(16_000).cell!!.severity)
    }

    @Test
    fun `on Wi-Fi a weak cellular signal shows its bars without a problem`() {
        val j = SignalJudge()
        j.route = Route.WIFI
        j.cell = CellReading(1, "5G")
        j.state(0)
        assertEquals(NetworkSignal(CellStatus(1, "5G", SignalSeverity.OK), null), j.state(60_000))
    }

    @Test
    fun `no service is the error and outranks a weak signal`() {
        val j = SignalJudge()
        j.route = Route.NONE
        j.cell = CellReading(0, "LTE")
        j.state(0)
        assertEquals(NetworkSignal(CellStatus(0, "LTE", SignalSeverity.BAD), SignalProblem.NO_SERVICE), j.state(5_000))
    }

    @Test
    fun `a device without a modem shows no cellular indicator but still warns about Wi-Fi`() {
        val j = SignalJudge()
        j.route = Route.WIFI
        listOf(-55, -62, -72, -58).forEachIndexed { i, rssi -> j.wifi.sample(rssi, null, i * 1_000L) }
        assertEquals(NetworkSignal(null, null), j.state(3_000))
        assertEquals(NetworkSignal(null, SignalProblem.UNSTABLE_WIFI), j.state(8_000))
        // The samples left the window: unknown again, and the pill goes after its ten seconds
        assertEquals(SignalProblem.UNSTABLE_WIFI, j.state(40_000).problem)
        assertNull(j.state(50_000).problem)
    }

    @Test
    fun `all four bar boundaries have the same warning meaning for every technology`() {
        for (network in listOf("5G", "LTE", "3G", "2G", "")) {
            for (bars in 0..4) {
                val judge = SignalJudge().apply { route = Route.CELLULAR; cell = CellReading(bars, network) }
                assertNull(judge.state(0).problem)
                assertNull(judge.state(4_999).problem)
                val signal = judge.state(5_000)
                assertEquals(bars, signal.cell!!.bars)
                assertEquals(network, signal.cell.network)
                assertEquals(when (bars) {
                    0 -> SignalProblem.NO_SERVICE
                    1, 2 -> SignalProblem.WEAK_CELLULAR
                    else -> null
                }, signal.problem)
                assertEquals(when (bars) {
                    0 -> SignalSeverity.BAD
                    1, 2 -> SignalSeverity.WARN
                    else -> SignalSeverity.OK
                }, signal.cell.severity)
            }
        }
        assertEquals(0, cellReading(listOf(CellSample("LTE", -1)))!!.bars)
        assertEquals(4, cellReading(listOf(CellSample("5G", 9)))!!.bars)
    }

    @Test
    fun `a telephony service without both a modem feature and a phone type has no bars`() {
        assertFalse(hasCellularModem(false, android.telephony.TelephonyManager.PHONE_TYPE_NONE))
        assertFalse(hasCellularModem(false, android.telephony.TelephonyManager.PHONE_TYPE_GSM))
        assertFalse(hasCellularModem(true, android.telephony.TelephonyManager.PHONE_TYPE_NONE))
        assertTrue(hasCellularModem(true, android.telephony.TelephonyManager.PHONE_TYPE_GSM))
        val judge = SignalJudge()
        for (route in Route.entries) {
            judge.route = route
            assertNull(judge.state(0).cell)
            assertNull(judge.state(60_000).cell)
            assertNull(judge.state(60_000).problem)
        }
    }

    @Test
    fun `Wi-Fi route clears an existing cellular warning only after ten good seconds`() {
        val judge = SignalJudge().apply { route = Route.CELLULAR; cell = CellReading(1, "LTE") }
        judge.state(0)
        assertEquals(SignalProblem.WEAK_CELLULAR, judge.state(5_000).problem)
        judge.route = Route.WIFI
        assertEquals(SignalProblem.WEAK_CELLULAR, judge.state(6_000).problem)
        assertEquals(16_000L, judge.nextCheck())
        assertEquals(SignalProblem.WEAK_CELLULAR, judge.state(15_999).problem)
        assertEquals(NetworkSignal(CellStatus(1, "LTE", SignalSeverity.OK)), judge.state(16_000))
    }

    @Test
    fun `brief recovery does not clear a warning and restarts the full clear delay`() {
        val judge = SignalJudge().apply { route = Route.NONE; cell = CellReading(0, "5G") }
        judge.state(0)
        assertEquals(SignalProblem.NO_SERVICE, judge.state(5_000).problem)
        judge.cell = CellReading(4, "5G")
        judge.state(6_000)
        judge.cell = CellReading(0, "5G")
        assertEquals(SignalProblem.NO_SERVICE, judge.state(15_000).problem)
        assertNull(judge.nextCheck())
        judge.cell = CellReading(4, "5G")
        judge.state(16_000)
        assertEquals(SignalProblem.NO_SERVICE, judge.state(25_999).problem)
        assertNull(judge.state(26_000).problem)
    }

    @Test
    fun `Wi-Fi threshold boundaries and warning debounce use elapsed time not report count`() {
        val stable = WifiStability()
        val unstable = WifiStability()
        for ((i, rssi) in listOf(-56, -60, -70, -56).withIndex()) stable.sample(rssi, 100, i.toLong())
        for ((i, rssi) in listOf(-55, -60, -70, -55).withIndex()) unstable.sample(rssi, 100, i.toLong())
        assertEquals(false, stable.unstable(3))
        assertEquals(true, unstable.unstable(3))
        val judge = SignalJudge().apply { route = Route.WIFI }
        judge.wifi.lost(0)
        judge.wifi.lost(1_000)
        assertNull(judge.state(1_000).problem)
        assertNull(judge.state(5_999).problem)
        assertEquals(SignalProblem.UNSTABLE_WIFI, judge.state(6_000).problem)
        assertEquals(SignalProblem.UNSTABLE_WIFI, judge.state(30_000).problem)
        assertEquals(SignalProblem.UNSTABLE_WIFI, judge.state(39_999).problem)
        assertNull(judge.state(40_000).problem)
    }
}

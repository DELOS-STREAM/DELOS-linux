package com.limelight.shell.system

import org.junit.Assert.assertEquals
import org.junit.Test

/** The status bar's network glyph source (issue #156: a TV box on a cable showed Wi-Fi off). */
class NetworkStatusTest {
    @Test fun wifiShowsItsBars() = assertEquals(WifiStatus(3), networkStatus(wifi = true, ethernet = false) { 3 })

    @Test fun ethernetIsNotOffline() = assertEquals(WifiStatus(null, ethernet = true), networkStatus(wifi = false, ethernet = true) { 4 })

    @Test fun wifiWinsOverEthernet() = assertEquals(WifiStatus(2), networkStatus(wifi = true, ethernet = true) { 2 })

    @Test fun noNetworkIsWifiOff() = assertEquals(WifiStatus(null), networkStatus(wifi = false, ethernet = false) { 4 })
}

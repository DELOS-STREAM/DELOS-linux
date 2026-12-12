// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsRoutes
import com.limelight.ps.PsTarget
import com.limelight.ps.remote.PsRemotePlay
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ps.PsConsole
import com.limelight.shell.ps.PsInternetIndicator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * The PlayStation start screen's internet play line on DELOS for Linux: the shell's PlayStation side gets internet play at install,
 * before the start screen is composed, so the shared line (PsStartContent) shows while a PS5 is paired, following the switch (off at first).
 */
class PsInternetLineLinuxTest {
    @Test fun installGivesTheStartScreenInternetPlayAndItStartsOff() {
        val data = Files.createTempDirectory("delos-ps-internet-line").toFile()
        val app = Context(data, data, ShellText("en"))
        val internet = PsRoutes.internet
        val metered = PsRoutes.metered
        try {
            PsStreams.install(app)
            val play = PsRoutes.internet
            assertSame(PsRemotePlay, play)
            assertFalse("no PSN sign-in kept yet", play!!.signedIn(app).value)
            assertFalse("the line follows the switch: off", play.on(app).value)
            val ps5 = PsConsole("a0", "PS5", "192.0.2.5",
                PsRegisteredConsole(PsTarget.PS5_1, "0a0b0c0d".toByteArray(), ByteArray(16), ByteArray(6), null, 2))
            assertTrue(PsInternetIndicator.shown(listOf(ps5)))
        } finally {
            PsRoutes.internet = internet
            PsRoutes.metered = metered
        }
    }
}

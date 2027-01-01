// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.Screen
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.xbox.XboxTransports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.zip.ZipFile

/** The jar a release ships (build.gradle.kts, releaseJarTest): it has all XBOX needs, and nothing of a debug build's demo. */
class ReleaseJarTest : ShellSceneTest() {
    private val jar = System.getProperty("delos.releaseJar")

    @Test fun theReleaseJarHasTheXboxTransportAndItsLicences() {
        assumeTrue(jar != null && System.getProperty("os.name") == "Linux")
        ZipFile(jar).use { zip ->
            assertTrue((zip.getEntry("native/linux-x86_64/libdelos-xbox-transport.so")?.size ?: 0) > 0)
            for (licence in listOf("libdatachannel-MPL-2.0", "libjuice-MPL-2.0", "libsrtp-BSD-3-Clause", "usrsctp-BSD-3-Clause", "plog-MIT"))
                assertTrue(licence, (zip.getEntry("licenses/upstream/$licence.txt")?.size ?: 0) > 0)
            for (demo in listOf("com/limelight/shell/XboxFakes.class", "com/limelight/xbox/XboxLibraryFake.class")) assertNull(demo, zip.getEntry(demo))
        }
    }

    @Test fun theXboxSideOpensFromTheReleaseJar() {
        assumeTrue(jar != null && System.getProperty("os.name") == "Linux")
        assertTrue("from the jar", Screen::class.java.protectionDomain.codeSource.location.path.endsWith(".jar"))
        assertNotNull("the transport loads", XboxTransports.factory)
        assertEquals(PlatformSide.XBOX, PlatformSide.shown.last())
        val window = shellAt(Screen.Start, WIDE, ThemeChoice.DARK, PlatformSide.XBOX)
        try {
            for (screen in listOf(Screen.Start, Screen.XboxSettings())) {
                onUi { shell.navigate(screen) }
                window.run(20)
                assertEquals(screen, shell.screen)
            }
        } finally {
            window.close()
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.desktop.LinuxSystemTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * GIO, a D-Bus daemon of the test's own and a mock portal (mock_settings_portal.py): the real calls and signals. Skipped without
 * dbus-daemon or Python's GObject bindings.
 */
class GioSettingsPortalTest {
    private lateinit var daemon: Process
    private lateinit var address: String
    private val config = File.createTempFile("bus", ".conf")
    private var portal: Process? = null
    private var theme: LinuxSystemTheme? = null
    private val modes = LinkedBlockingQueue<Any>()

    @Before fun bus() {
        assumeTrue("No Python GObject bindings", runs("python3", "-c", "from gi.repository import Gio"))
        assumeTrue("No dbus-daemon", runs("dbus-daemon", "--version"))
        // Without the system's service files: they would start the desktop's real portal
        config.writeText("""<busconfig><type>session</type><listen>unix:tmpdir=/tmp</listen><policy context="default">
            <allow send_destination="*"/><allow receive_sender="*"/><allow own="*"/></policy></busconfig>""")
        daemon = ProcessBuilder("dbus-daemon", "--config-file=$config", "--nofork", "--print-address").start()
        address = daemon.inputStream.bufferedReader().readLine()
    }

    @After fun end() {
        theme?.close()
        portal?.destroy()
        if (::daemon.isInitialized) daemon.destroy()
        config.delete()
    }

    private fun runs(vararg command: String) = runCatching {
        ProcessBuilder(*command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0
    }.getOrDefault(false)

    private fun startPortal(scheme: Int) {
        val script = File(javaClass.getResource("/mock_settings_portal.py")!!.toURI())
        portal = ProcessBuilder("python3", script.path, "$scheme").redirectError(ProcessBuilder.Redirect.INHERIT)
            .apply { environment()["DBUS_SESSION_BUS_ADDRESS"] = address }.start()
        assertEquals("ready", portal!!.inputReader().readLine())
    }

    private fun tell(command: String) {
        portal!!.outputWriter().apply { write("$command\n"); flush() }
        assertEquals("ok", portal!!.inputReader().readLine())
    }

    private fun follow() { theme = LinuxSystemTheme(restartPauseMs = 50, update = { modes.put(it ?: NONE) }) { GioSettingsPortal(address) } }
    private fun mode(): Any? = modes.poll(8, TimeUnit.SECONDS)

    @Test fun theSchemeIsReadAndItsChangesFollowed() {
        startPortal(0)
        follow()
        assertEquals(false, mode())
        for ((scheme, dark) in listOf(1 to true, 2 to false, 1 to true)) {
            tell("scheme $scheme")
            assertEquals(dark, mode())
        }
        assertTrue("Another setting was taken for the colour scheme: $modes", modes.isEmpty())
    }

    @Test fun aPortalThatComesLaterAndRestartsIsFollowed() {
        follow()
        assertEquals("No portal, no mode", null, modes.poll(500, TimeUnit.MILLISECONDS))
        startPortal(1)
        assertEquals(true, mode())
        tell("quit")
        portal!!.waitFor()
        assertEquals("The mode was given up while the portal restarts", null, modes.poll(500, TimeUnit.MILLISECONDS))
        startPortal(2)
        assertEquals(false, mode())
        tell("scheme 1")
        assertEquals(true, mode())
    }

    @Test fun aPortalWithoutTheSettingHasNoMode() {
        startPortal(1)
        tell("none")
        follow()
        assertEquals(NONE, mode())
    }

    @Test fun aHangingPortalNeitherHoldsTheEndNorIsLost() {
        startPortal(1)
        tell("hang")
        follow()
        assertEquals(null, modes.poll(500, TimeUnit.MILLISECONDS))
        val start = System.nanoTime()
        theme!!.close()
        assertTrue("The end waited for the portal", System.nanoTime() - start < 900_000_000)
        assertFalse(Thread.getAllStackTraces().keys.any { it.name == "DELOS system theme" && it.isAlive })
        // Its own connection is gone from the bus: the daemon and the mock's are left
        val names = ProcessBuilder("python3", "-c", "from gi.repository import Gio; b = Gio.bus_get_sync(Gio.BusType.SESSION); " +
            "print(len([n for n in b.call_sync('org.freedesktop.DBus', '/', 'org.freedesktop.DBus', 'ListNames', None, None, 0, -1, None).unpack()[0] if n[0] == ':']))")
            .apply { environment()["DBUS_SESSION_BUS_ADDRESS"] = address }.start().inputReader().readLine()
        assertEquals("The mock's and this question's own", "2", names)
        follow()
        assertEquals(null, modes.poll(5_500, TimeUnit.MILLISECONDS))
        tell("scheme 2")
        assertEquals("Asked again after the timeout", false, mode())
    }

    private companion object { const val NONE = "none" }
}

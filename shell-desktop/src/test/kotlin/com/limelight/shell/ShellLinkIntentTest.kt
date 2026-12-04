package com.limelight.shell

import com.limelight.DelosStreamActivity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.Uri
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ShellLinkIntentTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "delos-link-test")
    private val context = Context(dir, dir, ShellText("en"))

    private fun link(url: String) = ShellLink.from(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    @Test
    fun `the host's pairing link adds the PC with its one-time code`() {
        val link = assertIs<ShellLink.Pair>(link("art://192.168.0.20:47989?pin=1234&passphrase=a%20b&name=Lees-Pc"))
        assertEquals("192.168.0.20:47989", link.address)
        assertEquals("Lees-Pc", link.name)
        assertEquals(Otp("1234", "a b"), link.otp)
    }

    @Test
    fun `a pairing link without both code parts pairs without one`() {
        assertNull(assertIs<ShellLink.Pair>(link("art://pc.local?pin=1234")).otp)
    }

    @Test
    fun `a launch link asks to start that game on that PC`() {
        val link = assertIs<ShellLink.Launch>(link("art://launch?host_uuid=abc&host_name=Lees-Pc&app_id=42&app_name=Returnal"))
        assertEquals("Returnal", link.appName)
        assertEquals("Lees-Pc", link.hostName)
        assertEquals(LaunchLink.CLASS_NAME, link.intent.className)
        assertEquals("abc", link.intent.getStringExtra(LaunchLink.UUID_EXTRA))
        assertEquals("42", link.intent.getStringExtra(DelosStreamActivity.EXTRA_APP_ID))
    }

    @Test
    fun `other schemes and plain starts are no link`() {
        assertNull(link("https://example.com/?pin=1"))
        assertNull(ShellLink.from(context, Intent()))
        assertNull(ShellLink.from(context, null))
    }
}

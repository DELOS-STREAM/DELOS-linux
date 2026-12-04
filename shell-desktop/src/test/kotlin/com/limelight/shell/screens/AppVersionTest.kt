package com.limelight.shell.screens

import com.limelight.shell.platform.ShellText
import kotlin.test.Test
import kotlin.test.assertEquals

class AppVersionTest {
    @Test
    fun `DELOS for Linux shows its preview number next to Android's version`() {
        assertEquals("1.6.3 (Linux preview 32)", versionLabel(ShellText("en"), "1.6.3", 32))
    }

    @Test
    fun `a build without a preview number shows the version alone`() {
        assertEquals("1.6.3", versionLabel(ShellText("en"), "1.6.3", 0))
    }
}

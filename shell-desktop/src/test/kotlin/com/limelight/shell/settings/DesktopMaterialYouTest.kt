package com.limelight.shell.settings

import com.limelight.shell.platform.JsonSharedPreferences
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse

/** Material You is Android's own (owner, 2026-12-31): a desktop has no switch to turn it off, so a stored one must not lock the palette. */
class DesktopMaterialYouTest {
    private val dir = Files.createTempDirectory("material-you").toFile()

    @AfterTest
    fun close() { dir.deleteRecursively() }

    @Test
    fun aStoredSwitchIsIgnored() {
        val prefs = JsonSharedPreferences(File(dir, "p.json"))
        prefs.edit().putBoolean("ui_material_you", true).apply()
        assertFalse(AppearanceStore({ prefs }).appearance.value.materialYou)
    }
}

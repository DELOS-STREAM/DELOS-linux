// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.ShellText
import com.limelight.utils.SpecialKeys
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpecialKeysPersistenceTest {
    // PreferenceConfiguration reads MoonBridge, whose class is lost for every later test when it is used before its library is there
    init { com.limelight.desktop.nativeapi.NativeMoonlightCore.load() }

    @Test fun clearDefaultsSurvivesReloadAndKeepsImportedShortcuts() {
        val directory = Files.createTempDirectory("delos-special-keys").toFile()
        fun reopen() = Context(directory, directory, ShellText("en"))
        try {
            assertTrue(SpecialKeys.combinations(reopen()).isNotEmpty())
            PreferenceManager.getDefaultSharedPreferences(reopen()).edit()
                .putBoolean("checkbox_enable_clear_default_special_button", true).apply()
            assertTrue(SpecialKeys.combinations(reopen()).isEmpty())
            reopen().getSharedPreferences(SpecialKeys.PREF_NAME, Context.MODE_PRIVATE).edit()
                .putString(SpecialKeys.KEY_NAME, """{"data":[{"name":"Save","keys":["VK_LCONTROL","0x53"]}]}""").apply()
            val cleared = SpecialKeys.combinations(reopen())
            assertEquals(listOf("Save"), cleared.map { it.label })
            assertTrue(cleared.single().keys.contentEquals(shortArrayOf(0xA2, 0x53)))
            PreferenceManager.getDefaultSharedPreferences(reopen()).edit()
                .putBoolean("checkbox_enable_clear_default_special_button", false).apply()
            val restored = SpecialKeys.combinations(reopen())
            assertTrue(restored.size > 1)
            assertEquals("Save", restored.last().label)
        } finally { directory.deleteRecursively() }
    }
}

package com.limelight.shell.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SharedPreferencesTest {
    private val dir = Files.createTempDirectory("prefs").toFile()
    private val file = File(dir, "p.json")

    @Test fun valuesSurviveARestartWithTheirTypes() {
        JsonSharedPreferences(file).edit().putString("s", "a").putInt("i", 7).putLong("l", 1L shl 40).putFloat("f", .5f)
            .putBoolean("b", true).putStringSet("set", setOf("x", "y")).apply()
        val again = JsonSharedPreferences(file)
        assertEquals("a", again.getString("s", null))
        assertEquals(7, again.getInt("i", 0))
        assertEquals(1L shl 40, again.getLong("l", 0))
        assertEquals(.5f, again.getFloat("f", 0f))
        assertEquals(true, again.getBoolean("b", false))
        assertEquals(setOf("x", "y"), again.getStringSet("set", null))
    }

    @Test fun listenersHearRealChangesOnTheUiThreadAsOnAndroid() {
        val prefs = JsonSharedPreferences(file)
        prefs.edit().putInt("a", 1).putInt("b", 2).commit()
        val heard = mutableListOf<String?>()
        prefs.registerOnSharedPreferenceChangeListener { _, key ->
            assertTrue(java.awt.EventQueue.isDispatchThread())
            heard += key
        }
        prefs.edit().putInt("b", 2).remove("missing").commit() // nothing changes: nothing is heard
        prefs.edit().remove("a").commit()
        assertFalse(JsonSharedPreferences(file).contains("a"))
        prefs.edit().clear().putInt("c", 3).commit()
        java.awt.EventQueue.invokeAndWait {}
        assertEquals(listOf("a", null, "c"), heard)
        assertEquals(setOf("c"), JsonSharedPreferences(file).all.keys)
    }
}

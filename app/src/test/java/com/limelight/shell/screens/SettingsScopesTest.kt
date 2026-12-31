package com.limelight.shell.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.ps.PsPrefs
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import com.limelight.shell.ui.RowValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The badge of a settings row and the sentence in its help say whose value it is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsScopesTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources
    private val all = PlatformSide.entries

    private fun scopes(side: PlatformSide, vararg items: SettingsItem, shown: List<PlatformSide> = all, hidden: Set<String> = emptySet()) =
        SettingsScopes(res, side, items.toList(), shown, hidden)

    private fun toggle(key: String) = settingsItem(res, key, "", "Name", "Help", RowValue.Toggle(true) {})

    @Test fun theBadgeAndTheSentenceSayWhoseValueItIs() {
        val rumble = toggle("checkbox_enable_rumble")
        val clicks = toggle("ui_haptics")
        val entry = SettingsItem("page:rumble", SettingsTab.CONTROLS, "", "", "Rumble", "", RowValue.Action {})
        val scopes = scopes(XBOX, rumble, clicks)
        assertEquals(listOf(false), scopes.badges(rumble.key).map { it.global })
        assertEquals(listOf(true), scopes.badges(clicks.key).map { it.global })
        assertEquals("a page with both", listOf(false, true), scopes.badges(entry.key).map { it.global })
        assertEquals("Applies to PC, PlayStation and XBOX.", scopes.line(clicks)!!.text)
        assertEquals("Applies only to XBOX. PC and PlayStation have their own values.", scopes.line(rumble)!!.text)
        assertEquals("Some of it applies only to XBOX, some to every platform.", scopes.line(entry)!!.text)
        val display = toggle("checkbox_use_virtual_display")
        assertTrue(res.getString(R.string.settings_scope_nowhere_else) in scopes(PC, display).line(display)!!.text)
        val version = settingsItem(res, "about_version", "", "Version", "", RowValue.Info("1"))
        assertEquals("The same for PC, PlayStation and XBOX.", scopes.line(version)!!.text)
        assertEquals("an app with one platform says nothing", emptyList<Any>(), scopes(PC, rumble, shown = listOf(PC)).badges(rumble.key))
        assertNull(scopes.line(null))
    }

    @Test fun aRowThisDeviceHidesElsewhereIsNamedNowhere() {
        val usb = toggle(PsPrefs.DUALSENSE_USB)
        assertEquals("Applies only to PlayStation. PC has its own value.", scopes(PLAYSTATION, usb).line(usb)!!.text)
        // The desktop shows no USB rows on the PC's side
        val line = scopes(PLAYSTATION, usb, hidden = setOf("checkbox_dualsense_usb")).line(usb)!!
        assertTrue(line.text, res.getString(R.string.settings_scope_nowhere_else) in line.text)
    }
}

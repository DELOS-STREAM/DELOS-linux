package com.limelight.shell.settings

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The HDR setting's EDR note belongs to DELOS for Linux's desktops ([platformHdrEdrNote]): Android's HDR help never shows it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class HdrEdrNoteTest {
    private lateinit var context: Context

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
    }

    @Test fun `Android's HDR help has no EDR note`() {
        val spec = SettingsCatalog(context).all.first { it.key == "checkbox_enable_hdr" }
        val help = SettingsHelp.details(context.resources, spec, mapOf("checkbox_enable_hdr" to true))
        assertFalse(help, help.contains(context.getString(R.string.help_note_hdr_edr)))
    }
}

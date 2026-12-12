package com.limelight.shell.settings

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.binding.video.FrameBudget
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Settings note of a combination whose last stream on this device dropped frames, from measured streams (fake tallies). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class FrameBudgetNoteTest {
    private lateinit var context: Context
    private lateinit var store: FrameBudgetStore

    private val supersampledTide = mapOf("list_fps" to "60", "checkbox_sgsr" to true, "list_sgsr_quality" to "pearl",
        "list_sgsr_supersampling_level" to "2", "list_frame_generation" to "2")

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        context.getSharedPreferences(FrameBudgetStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        store = FrameBudgetStore(context)
    }

    /** A stream of [seconds] with this combination, [missed] of every 120 frames not shown in time. */
    private fun stream(values: Map<String, *>, seconds: Int, missed: Int, supersampled: Boolean = true) {
        val tally = FrameBudget.Tally()
        repeat(seconds) { tally.add(frameBudgetCombination(values), 1f, 120, missed, supersampled) }
        store.record(tally.verdicts())
    }

    private fun help(key: String, values: Map<String, *>): String =
        SettingsHelp.details(context.resources, SettingsCatalog(context).all.first { it.key == key }, values, budget = store)

    private val supersamplingNote get() = context.getString(R.string.help_note_frame_budget_supersampling)

    @Test fun `a stream that dropped frames notes the Tide and supersampling rows`() {
        stream(supersampledTide, seconds = 60, missed = 12)
        assertTrue(help("list_frame_generation", supersampledTide).contains(supersamplingNote))
        assertTrue(help("list_sgsr_supersampling_level", supersampledTide).contains(supersamplingNote))
        assertFalse(help("list_fps", supersampledTide).contains(supersamplingNote))
    }

    @Test fun `the note belongs to that combination only`() {
        stream(supersampledTide, seconds = 60, missed = 12)
        val lighter = supersampledTide + ("list_sgsr_supersampling_level" to "1")
        assertFalse(help("list_frame_generation", lighter).contains(supersamplingNote))
    }

    @Test fun `without supersampling the note suggests the other settings`() {
        val plain = supersampledTide + ("checkbox_sgsr" to false)
        stream(plain, seconds = 60, missed = 12, supersampled = false)
        assertTrue(help("list_frame_generation", plain).contains(context.getString(R.string.help_note_frame_budget)))
    }

    @Test fun `a later stream that kept the budget clears it, a short one does not`() {
        stream(supersampledTide, seconds = 60, missed = 12)
        stream(supersampledTide, seconds = 10, missed = 0)
        assertTrue(help("list_frame_generation", supersampledTide).contains(supersamplingNote))
        stream(supersampledTide, seconds = 60, missed = 2)
        assertFalse(help("list_frame_generation", supersampledTide).contains(supersamplingNote))
    }
}

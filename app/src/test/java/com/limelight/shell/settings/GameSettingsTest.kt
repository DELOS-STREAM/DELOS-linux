package com.limelight.shell.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.DelosStreamActivity
import com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader
import com.limelight.preferences.PearlNet
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.preferences.PyroWaveBitrate
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
import com.limelight.utils.ExternalDisplayControlActivity
import com.limelight.utils.ServerHelper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class GameSettingsTest {
    private lateinit var context: Context
    private lateinit var profiles: ProfileStore

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        profiles = ProfileStore(context) { _, purge -> purge() }
        profiles.create("Player", 0)
        profiles.settings().edit().putString("list_resolution", "1920x1080").putString("list_fps", "60")
            .putString("video_format", "auto").putInt("seekbar_bitrate_kbps", 20000).commit()
    }

    private fun game(pc: String = "pc-a", id: Int = 1) = GameSettingsStore(profiles.settings(), pc, id)
    private fun spec(key: String) = profiles.catalog.all.first { it.key == key }

    @Test fun qualityChangesPreserveInheritedAndCustomNonPyroWaveBitrates() {
        val selected = game()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        stream.write(spec("list_resolution"), "1280x720")
        stream.write(spec("list_fps"), "120")
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("list_pyrowave_chroma"), "444")
        assertFalse(selected.isCustom("seekbar_bitrate_kbps"))
        assertEquals(20000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 37000).commit()
        assertEquals(37000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("seekbar_bitrate_kbps"), 45000)
        stream.write(spec("list_resolution"), "3840x2160")
        stream.write(spec("list_fps"), "60")
        stream.write(spec("video_format"), "forceh265")
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 51000).commit()
        assertEquals(45000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        assertEquals(51000, game(id = 2).preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
    }

    @Test fun threeCodecBitratesRoundtripInBothDirectionsAndStayLocalToPcAndGame() {
        val selected = game()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("seekbar_bitrate_kbps"), 200000)
        stream.write(spec("list_fps"), "120")
        stream.write(spec("checkbox_enable_hdr"), true)
        stream.write(spec("video_format"), "forceh265")
        assertEquals(200000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("seekbar_bitrate_kbps"), 80000)
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(530000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("seekbar_bitrate_kbps"), 528000)
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceh265")
        assertEquals(80000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        val other = game(pc = "pc-b")
        val otherStream = StreamSettingsStore(profiles.catalog) { other.preferences }
        otherStream.write(spec("video_format"), "forceav1")
        otherStream.write(spec("seekbar_bitrate_kbps"), 110000)
        otherStream.write(spec("video_format"), "forceh265")
        otherStream.write(spec("seekbar_bitrate_kbps"), 90000)
        otherStream.write(spec("video_format"), "forceav1")
        assertEquals(110000, other.preferences.getInt("seekbar_bitrate_kbps", -1))
        assertEquals(200000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        assertFalse(game(id = 2).preferences.contains(codecBitrateKey("forceav1")))
        assertEquals(20000, game(id = 2).preferences.getInt("seekbar_bitrate_kbps", -1))
        assertEquals(20000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        otherStream.close()
    }

    @Test fun resettingBitrateAndAllOverridesDropsOnlyThatGamesCodecSlots() {
        val selected = game()
        val other = game(id = 2)
        fun seed(target: GameSettingsStore, av1: Int, hevc: Int) {
            val stream = StreamSettingsStore(profiles.catalog) { target.preferences }
            stream.write(spec("video_format"), "forceav1")
            stream.write(spec("seekbar_bitrate_kbps"), av1)
            stream.write(spec("video_format"), "forceh265")
            stream.write(spec("seekbar_bitrate_kbps"), hevc)
            stream.write(spec("video_format"), "pyrowave")
            stream.write(spec("seekbar_bitrate_kbps"), 528000)
            stream.write(spec("video_format"), "forceav1")
            stream.close()
        }
        seed(selected, 200000, 80000)
        seed(other, 110000, 90000)
        selected.reset("seekbar_bitrate_kbps")
        listOf("forceav1", "forceh265", "pyrowave").forEach {
            assertFalse(selected.preferences.contains(codecBitrateKey(it)))
        }
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 37000).commit()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        stream.write(spec("video_format"), "forceh265")
        assertFalse(selected.isCustom("seekbar_bitrate_kbps"))
        assertEquals(37000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(225000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("seekbar_bitrate_kbps"), 300000)
        stream.write(spec("video_format"), "forceav1")
        selected.resetAll()
        assertTrue(selected.overrides().isEmpty())
        listOf("forceav1", "forceh265", "pyrowave").forEach {
            assertFalse(selected.preferences.contains(codecBitrateKey(it)))
        }
        assertEquals(37000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        val otherStream = StreamSettingsStore(profiles.catalog) { other.preferences }
        otherStream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, other.preferences.getInt("seekbar_bitrate_kbps", -1))
        otherStream.write(spec("video_format"), "forceh265")
        assertEquals(90000, other.preferences.getInt("seekbar_bitrate_kbps", -1))
        otherStream.write(spec("video_format"), "forceav1")
        assertEquals(110000, other.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        otherStream.close()
    }

    @Test fun unmodifiedValuesFollowProfileWhileOverridesStayLocalToPcAndGame() {
        val a = game()
        assertTrue(a.overrides().isEmpty())
        a.preferences.edit().putString("list_resolution", "1280x720").commit()
        profiles.settings().edit().putString("list_resolution", "3840x2160").putString("list_fps", "120").commit()
        assertEquals("1280x720", a.preferences.getString("list_resolution", null))
        assertEquals("120", a.preferences.getString("list_fps", null))
        assertEquals("3840x2160", game(id = 2).preferences.getString("list_resolution", null))
        assertEquals("3840x2160", game(pc = "pc-b").preferences.getString("list_resolution", null))
        assertEquals("3840x2160", ProfilesManager.getInstance().getOverlayingSharedPreferences(context).getString("list_resolution", null))
        assertEquals("1280x720", game().preferences.getString("list_resolution", null))
        a.reset("list_resolution")
        assertEquals("3840x2160", a.preferences.getString("list_resolution", null))
    }

    @Test fun newUsersCopyGameOverridesThenRemainIndependent() {
        val first = profiles.profiles.value.current!!.id
        game().preferences.edit().putBoolean("checkbox_enable_hdr", true).commit()
        val second = profiles.create("Other player", 1)
        assertTrue(game().preferences.getBoolean("checkbox_enable_hdr", false))
        game().preferences.edit().putBoolean("checkbox_enable_hdr", false).commit()
        profiles.switchTo(first)
        assertTrue(game().preferences.getBoolean("checkbox_enable_hdr", false))
        profiles.delete(second.id)
        assertTrue(game().isCustom("checkbox_enable_hdr"))
        // The removed user takes their overrides with them
        val removed = context.getSharedPreferences("ui_profile_${second.id}", Context.MODE_PRIVATE)
        assertTrue(removed.all.keys.none { it.startsWith("ui_game_") })
    }

    @Test fun gameCodecSlotsAreCopiedIsolatedAndDeletedWithTheirUser() {
        val first = profiles.profiles.value.current!!.id
        val selected = game()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("seekbar_bitrate_kbps"), 200000)
        stream.write(spec("video_format"), "forceh265")
        stream.write(spec("seekbar_bitrate_kbps"), 80000)
        stream.write(spec("video_format"), "pyrowave")
        stream.write(spec("seekbar_bitrate_kbps"), 528000)
        stream.write(spec("video_format"), "forceav1")
        val second = profiles.create("Other player", 1)
        val copied = game()
        val copiedStream = StreamSettingsStore(profiles.catalog) { copied.preferences }
        copiedStream.write(spec("video_format"), "forceh265")
        assertEquals(80000, copied.preferences.getInt("seekbar_bitrate_kbps", -1))
        copiedStream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, copied.preferences.getInt("seekbar_bitrate_kbps", -1))
        copiedStream.write(spec("video_format"), "forceav1")
        assertEquals(200000, copied.preferences.getInt("seekbar_bitrate_kbps", -1))
        copiedStream.write(spec("seekbar_bitrate_kbps"), 310000)
        copiedStream.write(spec("video_format"), "forceh265")
        profiles.switchTo(first)
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceh265")
        assertEquals(80000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertEquals(200000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        profiles.delete(second.id)
        val removed = context.getSharedPreferences("ui_profile_${second.id}", Context.MODE_PRIVATE)
        assertTrue(removed.all.keys.none { it.startsWith("ui_game_") })
        stream.close()
        copiedStream.close()
    }

    @Test fun resettingAllOnlyRemovesThisGamesOverrides() {
        game().preferences.edit().putInt("seekbar_bitrate_kbps", 42000).putBoolean("checkbox_full_range", true).commit()
        game(id = 2).preferences.edit().putInt("seekbar_bitrate_kbps", 33000).commit()
        game().resetAll()
        assertTrue(game().overrides().isEmpty())
        assertEquals(20000, game().preferences.getInt("seekbar_bitrate_kbps", 0))
        assertEquals(33000, game(id = 2).preferences.getInt("seekbar_bitrate_kbps", 0))
        assertEquals(20000, profiles.settings().getInt("seekbar_bitrate_kbps", 0))
    }

    @Test fun forgettingAPcDropsAllItsCodecSlotsAcrossUsersAndKeepsOtherPcs() {
        val first = profiles.profiles.value.current!!.id
        fun seed(target: GameSettingsStore, av1: Int, hevc: Int) {
            val stream = StreamSettingsStore(profiles.catalog) { target.preferences }
            stream.write(spec("video_format"), "forceav1")
            stream.write(spec("seekbar_bitrate_kbps"), av1)
            stream.write(spec("video_format"), "forceh265")
            stream.write(spec("seekbar_bitrate_kbps"), hevc)
            stream.write(spec("video_format"), "pyrowave")
            stream.write(spec("seekbar_bitrate_kbps"), 528000)
            stream.write(spec("video_format"), "forceav1")
            stream.close()
        }
        seed(game(), 200000, 80000)
        seed(game(id = 2), 30000, 40000)
        seed(game(pc = "pc-b"), 110000, 90000)
        val second = profiles.create("Other player", 1)
        profiles.forgetGameSettings("pc-a")
        for (id in listOf(second.id, first)) {
            profiles.switchTo(id)
            for (app in listOf(1, 2)) {
                val removed = game(id = app)
                assertTrue(removed.overrides().isEmpty())
                listOf("forceav1", "forceh265", "pyrowave").forEach {
                    assertFalse(removed.preferences.contains(codecBitrateKey(it)))
                }
            }
            val kept = game(pc = "pc-b")
            val stream = StreamSettingsStore(profiles.catalog) { kept.preferences }
            stream.write(spec("video_format"), "forceh265")
            assertEquals(90000, kept.preferences.getInt("seekbar_bitrate_kbps", -1))
            stream.write(spec("video_format"), "pyrowave")
            assertEquals(528000, kept.preferences.getInt("seekbar_bitrate_kbps", -1))
            stream.write(spec("video_format"), "forceav1")
            assertEquals(110000, kept.preferences.getInt("seekbar_bitrate_kbps", -1))
            stream.close()
        }
    }

    @Test fun inheritedBitratesNeverBecomeCodecSlotsAndLeavingPyroWaveResumesInheritance() {
        val profileStream = StreamSettingsStore(profiles.catalog, profiles::settings)
        profileStream.write(spec("video_format"), "forceav1")
        profileStream.write(spec("seekbar_bitrate_kbps"), 200000)
        profileStream.write(spec("video_format"), "forceh265")
        profileStream.write(spec("seekbar_bitrate_kbps"), 80000)
        profileStream.write(spec("video_format"), "forceav1")
        val a = game()
        val stream = StreamSettingsStore(profiles.catalog) { a.preferences }
        assertFalse(a.preferences.contains(codecBitrateKey("forceav1")))
        stream.write(spec("video_format"), "forceh265")
        assertFalse(a.isCustom("seekbar_bitrate_kbps"))
        assertEquals(200000, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertTrue(a.isCustom("seekbar_bitrate_kbps"))
        assertEquals(225000, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        assertFalse(a.preferences.contains(codecBitrateKey("forceh265")))
        stream.write(spec("seekbar_bitrate_kbps"), 528000)
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 37000).commit()
        stream.write(spec("video_format"), "forceh265")
        assertFalse(a.isCustom("seekbar_bitrate_kbps"))
        assertEquals(37000, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(528000, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceh265")
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 45000).commit()
        assertEquals(45000, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        profileStream.close()
    }

    @Test fun recalculatingAnInheritedPyroWaveCodecCreatesOnlyItsOwnSlotOnExit() {
        val profileStream = StreamSettingsStore(profiles.catalog, profiles::settings)
        profileStream.write(spec("video_format"), "pyrowave")
        profileStream.write(spec("seekbar_bitrate_kbps"), 528000)
        profileStream.write(spec("video_format"), "forceav1")
        profileStream.write(spec("seekbar_bitrate_kbps"), 80000)
        profileStream.write(spec("video_format"), "pyrowave")
        val a = game()
        val stream = StreamSettingsStore(profiles.catalog) { a.preferences }
        assertFalse(a.preferences.contains(codecBitrateKey("pyrowave")))
        assertFalse(a.preferences.contains(codecBitrateKey("forceav1")))
        stream.write(spec("checkbox_enable_hdr"), true)
        val recommended = PreferenceConfiguration.getDefaultBitrate("1920x1080", "60", "pyrowave", true, false)
        assertEquals(recommended, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "forceav1")
        assertFalse(a.isCustom("seekbar_bitrate_kbps"))
        assertEquals(528000, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(recommended, a.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        profileStream.close()
    }

    @Test fun perGameChromaRecalculatesInheritedPyroWaveWithoutLeakingOrBreakingInheritance() {
        val profileStream = StreamSettingsStore(profiles.catalog, profiles::settings)
        profileStream.write(spec("video_format"), "pyrowave")
        profileStream.write(spec("seekbar_bitrate_kbps"), 528000)
        val selected = game()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        val sdr444 = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, true, false)
        val sdr420 = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, false, false)
        val hdr420 = PyroWaveBitrate.recommendedKbps(1920, 1080, 60, false, true)
        assertFalse(selected.isCustom("seekbar_bitrate_kbps"))
        stream.write(spec("list_pyrowave_chroma"), "444")
        assertEquals(sdr444, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        assertTrue(selected.isCustom("seekbar_bitrate_kbps"))
        stream.write(spec("list_pyrowave_chroma"), "420")
        assertEquals(sdr420, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("list_pyrowave_chroma"), "444")
        stream.write(spec("checkbox_enable_hdr"), true)
        assertEquals(hdr420, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        for (chroma in listOf("420", "444")) {
            stream.write(spec("list_pyrowave_chroma"), chroma)
            assertEquals(hdr420, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        }
        stream.write(spec("checkbox_enable_hdr"), false)
        assertEquals(sdr444, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        assertEquals(528000, profiles.settings().getInt("seekbar_bitrate_kbps", -1))
        assertEquals(528000, game(id = 2).preferences.getInt("seekbar_bitrate_kbps", -1))
        assertFalse(game(id = 2).isCustom("list_pyrowave_chroma"))
        assertFalse(selected.preferences.contains(codecBitrateKey("pyrowave")))
        stream.write(spec("video_format"), "forceav1")
        assertFalse(selected.isCustom("seekbar_bitrate_kbps"))
        assertFalse(selected.preferences.contains(codecBitrateKey("forceav1")))
        assertEquals(sdr444, selected.preferences.getInt(codecBitrateKey("pyrowave"), -1))
        profiles.settings().edit().putInt("seekbar_bitrate_kbps", 37000).commit()
        assertEquals(37000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.write(spec("video_format"), "pyrowave")
        assertEquals(sdr444, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        selected.reset("seekbar_bitrate_kbps")
        assertFalse(selected.preferences.contains(codecBitrateKey("pyrowave")))
        assertEquals(37000, selected.preferences.getInt("seekbar_bitrate_kbps", -1))
        stream.close()
        profileStream.close()
    }

    @Test fun automaticGameBitrateUsesSnapshotChromaAndHdrPrecedence() {
        profiles.settings().edit().putString("video_format", "pyrowave")
            .putString("list_pyrowave_chroma", "420").putInt("seekbar_bitrate_kbps", 0).commit()
        val selected = game()
        selected.preferences.edit().putString("list_pyrowave_chroma", "444").commit()
        for (hdr in listOf(false, true)) {
            selected.preferences.edit().putBoolean("checkbox_enable_hdr", hdr).commit()
            val intent = Intent(context, DelosStreamActivity::class.java)
            GameSettingsStore.attach(intent, selected.snapshot())
            val activity = Robolectric.buildActivity(DelosStreamActivity::class.java, intent).get()
            assertEquals(PyroWaveBitrate.recommendedKbps(1920, 1080, 60, !hdr, hdr),
                PreferenceConfiguration.readPreferences(activity).bitrate)
        }
        assertEquals(PyroWaveBitrate.recommendedKbps(1920, 1080, 60, false, false),
            PreferenceConfiguration.readPreferences(context).bitrate)
    }

    @Test fun streamReaderUsesLaunchSnapshotWithoutLeakingIntoOtherActivitiesOrLaterGames() {
        val a = game()
        a.preferences.edit().putString("list_resolution", "1280x720").putInt("seekbar_bitrate_kbps", 17000)
            .putBoolean("checkbox_use_virtual_display", false).commit()
        val intent = Intent(context, DelosStreamActivity::class.java)
        GameSettingsStore.attach(intent, a.snapshot())
        val activity = Robolectric.buildActivity(DelosStreamActivity::class.java, intent).get()
        val config = PreferenceConfiguration.readPreferences(activity)
        assertEquals(1280, config.width)
        assertEquals(720, config.height)
        assertEquals(17000, config.bitrate)
        assertFalse(config.useVirtualDisplay)
        a.resetAll()
        assertEquals(1280, PreferenceConfiguration.readPreferences(ContextWrapper(activity)).width)
        assertEquals(1920, PreferenceConfiguration.readPreferences(context).width)
        val otherActivity = Robolectric.buildActivity(Activity::class.java, intent).get()
        assertEquals(1920, PreferenceConfiguration.readPreferences(otherActivity).width)
        val nextIntent = Intent(context, DelosStreamActivity::class.java)
        GameSettingsStore.attach(nextIntent, game(id = 2).snapshot())
        val next = Robolectric.buildActivity(DelosStreamActivity::class.java, nextIntent).get()
        assertEquals(1920, PreferenceConfiguration.readPreferences(next).width)
    }

    @Test fun externalDisplayWrapperCarriesSnapshotToInnerStreamIntent() {
        game().preferences.edit().putString("list_resolution", "1280x720").commit()
        val inner = Intent(context, DelosStreamActivity::class.java)
        val outer = Intent(context, ExternalDisplayControlActivity::class.java)
            .putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, inner)
        GameSettingsStore.attach(outer, game().snapshot())
        @Suppress("DEPRECATION")
        val stream = outer.getParcelableExtra<Intent>(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)!!
        assertEquals(1280, PreferenceConfiguration.readPreferences(Robolectric.buildActivity(DelosStreamActivity::class.java, stream).get()).width)

        val unwrapped = ServerHelper.getStreamIntent(outer)
        unwrapped.putExtra(DelosStreamActivity.EXTRA_PC_NAME, "Living room")
        outer.putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, unwrapped)
        @Suppress("DEPRECATION")
        val configured = outer.getParcelableExtra<Intent>(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)!!
        assertEquals("Living room", configured.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME))
        assertSame(configured, ServerHelper.getStreamIntent(configured))
    }

    @Test fun hdrUpscalerQualityUsesGameSnapshotAndSessionChangesLeaveDefaultsIntact() {
        val a = game()
        val store = StreamSettingsStore(profiles.catalog) { a.preferences }
        store.write(spec("checkbox_enable_hdr"), true)
        store.write(spec("checkbox_sgsr"), true)
        store.write(spec("list_sgsr_quality"), "sharpen")
        store.write(spec("seekbar_sgsr_sharpness"), 75)
        val intent = Intent(context, DelosStreamActivity::class.java)
        GameSettingsStore.attach(intent, a.snapshot())
        val activity = Robolectric.buildActivity(DelosStreamActivity::class.java, intent).get()
        val config = PreferenceConfiguration.readPreferences(activity)
        assertTrue(config.enableHdr)
        assertTrue(config.upscalerEnabled)
        assertEquals(UpscalerMode.SHARPEN_ONLY, config.upscalerMode)
        assertEquals(75, config.upscalerSharpness)
        assertEquals(SettingsTab.DISPLAY, spec("list_sgsr_quality").tab)
        assertEquals(listOf("pearl", "sharpen"), spec("list_sgsr_quality").choices.map { it.value })
        // The Settings list and the stream menu name every mode alike
        assertEquals(UpscalerMode.values().map { context.getString(it.labelRes()) }, spec("list_sgsr_quality").choices.map { it.label })
        assertEquals("pearl", game(id = 2).preferences.getString("list_sgsr_quality", "pearl"))
        store.close()
    }

    @Test fun curatedKeysAreRealEditableSettingsAndCannotWriteUnrelatedPreferences() {
        // Every row stores a value: a catalog row that is no action, or the native statistics corner
        GameSettingsStore.ROW_KEYS.forEach { key ->
            if (key != "ui_stats_position") assertTrue(key, spec(key).kind != SettingKind.ACTION)
        }
        assertThrows(IllegalArgumentException::class.java) { game().preferences.edit().putString("ui_profile", "other") }
    }

    @Test fun perGameKeysAreTheFourStreamTabsWithoutTheAppWideRows() {
        assertEquals(listOf(SettingsTab.STREAM, SettingsTab.DISPLAY, SettingsTab.AUDIO, SettingsTab.CONTROLS), GameSettingsStore.TABS)
        assertTrue(GameSettingsStore.AUDIO_KEYS.containsAll(listOf("list_audio_config", "checkbox_enable_audiofx", "checkbox_sound_on_device", "checkbox_host_audio")))
        assertTrue(GameSettingsStore.CONTROLS_KEYS.containsAll(listOf("mouse_mode_list", "seekbar_osc_opacity", "checkbox_show_onscreen_controls",
            "list_rumble_feel", "controller_rumble_intensity", "seekbar_gyro_smoothing", "checkbox_flip_face_buttons")))
        assertTrue(GameSettingsStore.DISPLAY_KEYS.containsAll(listOf("checkbox_enable_perf_overlay", "checkbox_enable_perf_overlay_lite", "ui_stats_position", "checkbox_sgsr")))
        assertTrue(GameSettingsStore.STREAM_KEYS.containsAll(listOf("list_resolution", "edit_diy_w_h", "seekbar_metered_bitrate_kbps", "checkbox_prevent_packet_loss")))
        // The rows keep the global settings' order
        assertEquals(GameSettingsStore.ROW_KEYS, GameSettingsStore.ROW_KEYS.sortedBy { SettingsLayout.order(it) })
        val appWide = listOf("ui_sounds", "ui_haptics", "ui_stream_menu_buttons", "ui_stream_menu_swipe", "checkbox_back_game_bar",
            "display_second_role", "display_main_screen", "display_companion_dim", "display_companion_dim_minutes", "link_test", "link_use_recommended",
            "import_special_button_file", "option_help_custom_keys", "option_reset_osc_preference", "keyboard_axi_list", "checkbox_enable_keyboard",
            "ui_dark", "ui_default_pc", "about_diag_logs",
            // The device's screens and USB (read by the launch and by the USB driver service, where no game is known)
            "checkbox_enable_fullexdisplay", "checkbox_usb_bind_all")
        appWide.forEach { key -> assertFalse(key, key in GameSettingsStore.ROW_KEYS || key in GameSettingsStore.KEYS) }
        // Rumble feel has no value of its own: its stored preset keys are the per-game keys
        assertFalse("list_rumble_feel" in GameSettingsStore.KEYS)
        assertTrue(GameSettingsStore.KEYS.containsAll(GameSettingsStore.RUMBLE_FEEL_KEYS))
    }

    @Test fun aLaunchReadsAudioAndControlsOverridesThroughTheSnapshot() {
        profiles.settings().edit().putString("list_audio_config", "2").putBoolean("checkbox_flip_face_buttons", false)
            .putInt("seekbar_osc_opacity", 90).putInt("controller_rumble_intensity", 100).putString("ui_stats_position", "TOP_LEFT").commit()
        game().preferences.edit().putString("list_audio_config", "51").putBoolean("checkbox_flip_face_buttons", true)
            .putInt("seekbar_osc_opacity", 40).putInt("controller_rumble_intensity", 30).putString("ui_stats_position", "BOTTOM_RIGHT").commit()
        val config = PreferenceConfiguration.readPreferences(launched())
        assertEquals(com.limelight.nvstream.jni.MoonBridge.AUDIO_CONFIGURATION_51_SURROUND, config.audioConfiguration)
        assertTrue(config.flipFaceButtons)
        assertEquals(40, config.oscOpacity)
        assertEquals(30, config.controllerRumbleIntensity)
        assertEquals(com.limelight.shell.StatsPosition.BOTTOM_RIGHT,
            com.limelight.shell.StatsPosition.read(GameSettingsStore.overlay(launched(), profiles.settings())))
        val other = PreferenceConfiguration.readPreferences(launched(id = 2))
        assertEquals(com.limelight.nvstream.jni.MoonBridge.AUDIO_CONFIGURATION_STEREO, other.audioConfiguration)
        assertFalse(other.flipFaceButtons)
        assertEquals(90, other.oscOpacity)
        assertEquals(100, other.controllerRumbleIntensity)
    }

    @Test fun rumbleFeelIsOneCustomRowOverItsStoredPresetKeys() {
        val selected = game()
        assertFalse(selected.isCustom("list_rumble_feel"))
        com.limelight.utils.RumblePreferences.applyPreset(selected.preferences, com.limelight.utils.RumblePresets.values().last())
        assertTrue(selected.isCustom("list_rumble_feel"))
        assertTrue(selected.isCustom(com.limelight.utils.RumblePreferences.GAIN))
        assertTrue("list_rumble_feel" in selected.customRows())
        assertFalse(com.limelight.utils.RumblePreferences.PRESET in profiles.settings().all)
        selected.reset("list_rumble_feel")
        assertTrue(GameSettingsStore.RUMBLE_FEEL_KEYS.none { selected.isCustom(it) })
    }

    @Test fun theStreamMenuSavesEveryPerGameChangeToTheRunningGame() {
        val profile = profiles.settings()
        val selected = game()
        val before = profile.all.toMap()
        // Touch mode, on-screen controls opacity, the upscaler and the overlay become this game's own values
        MenuSaveRule.save(profile, selected, mapOf("mouse_mode_list" to "2", "seekbar_osc_opacity" to 55,
            "checkbox_enable_perf_overlay" to true) + upscalerSaveValues(true, 1, 0, 70, 2))
        assertEquals("2", selected.preferences.getString("mouse_mode_list", null))
        assertEquals(55, selected.preferences.getInt("seekbar_osc_opacity", -1))
        assertTrue(selected.preferences.getBoolean("checkbox_enable_perf_overlay", false))
        assertTrue(selected.preferences.getBoolean("checkbox_sgsr", false))
        assertTrue(selected.isCustom("seekbar_sgsr_sharpness") && selected.isCustom("mouse_mode_list"))
        // The profile (main Settings) keeps its values
        for (key in listOf("mouse_mode_list", "seekbar_osc_opacity", "checkbox_enable_perf_overlay", "checkbox_sgsr", "seekbar_sgsr_sharpness"))
            assertEquals(key, before[key], profile.all[key])
        // Another game is untouched
        assertFalse(game(id = 2).isCustom("mouse_mode_list"))
        // Without a game store (no launch identity) everything goes to the profile; target() picks the same way
        MenuSaveRule.save(profile, null, mapOf("mouse_mode_list" to "4"))
        assertEquals("4", profile.getString("mouse_mode_list", null))
        assertSame(selected.preferences, MenuSaveRule.target(profile, selected, "seekbar_osc_opacity"))
        assertSame(selected.preferences, MenuSaveRule.target(profile, selected, "controller_rumble_intensity"))
        assertSame(profile, MenuSaveRule.target(profile, null, "controller_rumble_intensity"))
        assertSame(profile, MenuSaveRule.target(profile, selected, "ui_haptics"))
    }

    @Test fun aRumbleFeelPickedInTheStreamMenuGoesToTheRunningGame() {
        val profile = profiles.settings()
        val selected = game()
        // The menu asks with the row key; it is resolved to the stored preset keys, which are per game
        val target = MenuSaveRule.target(profile, selected, com.limelight.utils.RumblePreferences.FEEL)
        assertSame(selected.preferences, target)
        val preset = com.limelight.utils.RumblePresets.values().last()
        com.limelight.utils.RumblePreferences.applyPreset(target, preset)
        assertTrue(selected.isCustom(com.limelight.utils.RumblePreferences.FEEL))
        assertEquals(preset, com.limelight.utils.RumblePreferences.activePreset(selected.preferences))
        assertTrue(GameSettingsStore.RUMBLE_FEEL_KEYS.none { it in profile.all })
        assertSame(profile, MenuSaveRule.target(profile, null, com.limelight.utils.RumblePreferences.FEEL))
    }

    @Test fun aLaterLayoutOfTheControlsKeepsTheOpacitySetInTheStreamMenu() {
        game().preferences.edit().putInt(OscOpacity.KEY, 70).commit()
        val intent = Intent(context, DelosStreamActivity::class.java)
        GameSettingsStore.attach(intent, game().snapshot())
        val stream = Robolectric.buildActivity(DelosStreamActivity::class.java, intent).get()
        // Before the stream has its settings, the launch snapshot's value
        assertEquals(70, VirtualControllerConfigurationLoader.layoutPreferences(stream).oscOpacity)
        // The menu's slider set 40 % live: a re-layout (rotation, controls switched on) takes the live value, not the snapshot's
        val live = PreferenceConfiguration.readPreferences(stream).apply { oscOpacity = 40 }
        DelosStreamActivity::class.java.getDeclaredField("prefConfig").apply { isAccessible = true }.set(stream, live)
        assertEquals(40, VirtualControllerConfigurationLoader.layoutPreferences(stream).oscOpacity)
        assertEquals(70, game().preferences.getInt(OscOpacity.KEY, -1))
    }

    @Test fun aGameModeIsScopedToTheGameAndUnknownModesFallBackToPearl() {
        game().preferences.edit().putBoolean("checkbox_sgsr",true)
            .putBoolean("checkbox_enable_hdr",true).putString("list_sgsr_quality","sharpen").commit()
        val intent=Intent(context,DelosStreamActivity::class.java)
        GameSettingsStore.attach(intent,game().snapshot())
        val config=PreferenceConfiguration.readPreferences(Robolectric.buildActivity(DelosStreamActivity::class.java,intent).get())
        assertTrue(config.upscalerEnabled)
        assertTrue(config.enableHdr)
        assertEquals(UpscalerMode.SHARPEN_ONLY, config.upscalerMode)
        assertNotEquals(UpscalerMode.SHARPEN_ONLY, PreferenceConfiguration.readPreferences(context).upscalerMode)
        profiles.settings().edit().putString("list_sgsr_quality","unknown-future-mode").commit()
        val fallback=PreferenceConfiguration.readPreferences(context)
        assertEquals(UpscalerMode.PEARL, fallback.upscalerMode)
    }

    @Test fun theRemovedSgsrModesReadAsPearlAndSharpenOnlyIsStoredAsSharpen() {
        for (removed in listOf("standard", "high", "temporal", "temporal-quality")) {
            profiles.settings().edit().putString("list_sgsr_quality",removed).commit()
            assertEquals(removed, UpscalerMode.PEARL, PreferenceConfiguration.readPreferences(context).upscalerMode)
        }
        profiles.settings().edit().putString("list_sgsr_quality","sharpen").commit()
        val config=PreferenceConfiguration.readPreferences(context)
        assertEquals(UpscalerMode.SHARPEN_ONLY, config.upscalerMode)
        assertFalse(config.upscalerMode.scales())
    }

    @Test fun sharpenOnlySavedForAGameIsReadBackByItsNextLaunchOnly() {
        GameSettingsStore.forLaunch(launched())!!.save(upscalerSaveValues(true, UpscalerMode.SHARPEN_ONLY.index(), 0, 65, 2))
        val next = PreferenceConfiguration.readPreferences(launched())
        assertTrue(next.upscalerEnabled)
        assertEquals(UpscalerMode.SHARPEN_ONLY, next.upscalerMode)
        assertEquals(65, next.upscalerSharpness)
        assertEquals(UpscalerMode.PEARL, PreferenceConfiguration.readPreferences(launched(id = 2)).upscalerMode)
    }

    private fun launched(pc: String = "pc-a", id: Int = 1, snapshot: Boolean = true): DelosStreamActivity {
        val intent = Intent(context, DelosStreamActivity::class.java).putExtra(DelosStreamActivity.EXTRA_PC_UUID, pc).putExtra(DelosStreamActivity.EXTRA_APP_ID, id)
        if (snapshot) GameSettingsStore.attach(intent, game(pc, id).snapshot())
        return Robolectric.buildActivity(DelosStreamActivity::class.java, intent).get()
    }

    private fun profileValues() = profiles.settings().all.filterKeys { !it.startsWith("ui_game_") }

    @Test fun savingTheLiveUpscalerWritesOnlyItsOwnOverridesForThatGame() {
        profiles.settings().edit().putBoolean("checkbox_sgsr", false).putString("list_sgsr_quality", "sharpen")
            .putInt("seekbar_sgsr_sharpness", 40).putString("list_sgsr_supersampling_level", "1").commit()
        game().preferences.edit().putString("list_resolution", "1280x720").putInt("seekbar_bitrate_kbps", 17000)
            .putBoolean("checkbox_enable_hdr", true).commit()
        game(id = 2).preferences.edit().putInt("seekbar_sgsr_sharpness", 10).commit()
        game(pc = "pc-b").preferences.edit().putBoolean("checkbox_sgsr", true).commit()
        val profileBefore = profileValues()
        val otherBefore = game(id = 2).overrides()
        val otherPcBefore = game(pc = "pc-b").overrides()
        val gameBefore = game().overrides()

        GameSettingsStore.forLaunch(launched())!!.save(upscalerSaveValues(true, 0, 0, 75, 2))

        val saved = game().overrides().filterKeys { it !in gameBefore.keys }
        assertEquals(mapOf("checkbox_sgsr" to true, "list_sgsr_quality" to "pearl", "list_pearl_net" to "nacre-1.2",
            "seekbar_sgsr_sharpness" to 75, "list_sgsr_supersampling_level" to "2"), saved)
        // The game's other overrides, the profile, other games and other PCs are untouched
        assertEquals(gameBefore, game().overrides().filterKeys { it in gameBefore.keys })
        assertEquals(profileBefore, profileValues())
        assertEquals(otherBefore, game(id = 2).overrides())
        assertEquals(otherPcBefore, game(pc = "pc-b").overrides())
    }

    @Test fun aLaterLaunchUsesTheSavedUpscalerWhileOtherGamesKeepTheProfile() {
        profiles.settings().edit().putBoolean("checkbox_sgsr", false).putString("list_sgsr_quality", "sharpen")
            .putInt("seekbar_sgsr_sharpness", 40).putString("list_sgsr_supersampling_level", "1").commit()
        GameSettingsStore.forLaunch(launched())!!.save(upscalerSaveValues(true, 0, 0, 75, 2))

        val next = PreferenceConfiguration.readPreferences(launched())
        assertTrue(next.upscalerEnabled)
        assertEquals(UpscalerMode.PEARL, next.upscalerMode)
        assertEquals(75, next.upscalerSharpness)
        assertEquals(2, next.supersamplingLevel)
        val other = PreferenceConfiguration.readPreferences(launched(id = 2))
        assertFalse(other.upscalerEnabled)
        assertEquals(UpscalerMode.SHARPEN_ONLY, other.upscalerMode)
        assertEquals(40, other.upscalerSharpness)
        assertEquals(1, other.supersamplingLevel)

        game().reset("list_sgsr_supersampling_level")
        assertEquals(1, PreferenceConfiguration.readPreferences(launched()).supersamplingLevel)
        assertTrue(game().isCustom("checkbox_sgsr"))
        game().resetAll()
        assertTrue(game().overrides().isEmpty())
        val reset = PreferenceConfiguration.readPreferences(launched())
        assertFalse(reset.upscalerEnabled)
        assertEquals(40, reset.upscalerSharpness)
    }

    @Test fun theSavedLevelIsAnOrdinaryPerGameSetting() {
        val level = spec("list_sgsr_supersampling_level")
        assertEquals(SettingsTab.DISPLAY, level.tab)
        assertEquals("1", level.default)
        assertEquals(listOf("1", "2"), level.choices.map { it.value })
        assertEquals("checkbox_sgsr", level.dependency)
        assertTrue("list_sgsr_supersampling_level" in GameSettingsStore.DISPLAY_KEYS)
        assertTrue(UPSCALER_KEYS.all { it in GameSettingsStore.KEYS })
        assertFalse(game().isCustom("list_sgsr_supersampling_level"))
        game().preferences.edit().putString("list_sgsr_supersampling_level", "2").commit()
        assertTrue(game().isCustom("list_sgsr_supersampling_level"))
        assertEquals("1", game(id = 2).preferences.getString("list_sgsr_supersampling_level", "1"))
    }

    @Test fun gyroRowsAreOverridableResetAndCountedOnTheControlsTab() {
        val gyro = listOf("checkbox_gamepad_motion_sensors", "checkbox_gamepad_motion_fallback", "checkbox_force_device_motion", "seekbar_gyro_smoothing")
        assertTrue(GameSettingsStore.CONTROLS_KEYS.containsAll(gyro))
        gyro.forEach { assertFalse(it, game().isCustom(it)) }
        game().preferences.edit().putInt("seekbar_gyro_smoothing", 40).putBoolean("checkbox_gamepad_motion_fallback", true).commit()
        assertTrue(game().isCustom("seekbar_gyro_smoothing"))
        assertTrue(game().isCustom("checkbox_gamepad_motion_fallback"))
        assertFalse(game(id = 2).isCustom("seekbar_gyro_smoothing"))
        assertEquals(setOf(1), GameSettingsStore.customAppIds(profiles.settings().all, "pc-a", listOf(1, 2)))
        assertEquals(2, com.limelight.shell.screens.customCount(game().customRows(), GameSettingsStore.CONTROLS_KEYS))
        assertEquals(0, com.limelight.shell.screens.customCount(game().customRows(), GameSettingsStore.STREAM_KEYS))
        game().reset("seekbar_gyro_smoothing")
        assertFalse(game().isCustom("seekbar_gyro_smoothing"))
        game().resetAll()
        gyro.forEach { assertFalse(it, game().isCustom(it)) }
    }

    @Test fun aLaunchReadsTheGamesGyroOverrideElseTheProfile() {
        profiles.settings().edit().putInt("seekbar_gyro_smoothing", 20).putBoolean("checkbox_gamepad_motion_fallback", false).commit()
        val inherited = PreferenceConfiguration.readPreferences(launched())
        assertEquals(20, inherited.gyroSmoothing)
        assertFalse(inherited.gamepadMotionSensorsFallbackToDevice)
        game().preferences.edit().putInt("seekbar_gyro_smoothing", 75).putBoolean("checkbox_gamepad_motion_fallback", true)
            .putBoolean("checkbox_force_device_motion", true).putBoolean("checkbox_gamepad_motion_sensors", false).commit()
        val config = PreferenceConfiguration.readPreferences(launched())
        assertEquals(75, config.gyroSmoothing)
        assertTrue(config.gamepadMotionSensorsFallbackToDevice)
        assertTrue(config.forceMotionSensorsFallbackToDevice)
        assertFalse(config.gamepadMotionSensors)
        assertEquals(20, PreferenceConfiguration.readPreferences(launched(id = 2)).gyroSmoothing)
        assertEquals(20, PreferenceConfiguration.readPreferences(context).gyroSmoothing)
        // An override the game already has: the menu's save writes it there, never the profile
        GameSettingsStore.forLaunch(launched())!!.save(gyroSmoothingSaveValues(10))
        assertEquals(10, PreferenceConfiguration.readPreferences(launched()).gyroSmoothing)
        assertEquals(20, profiles.settings().getInt("seekbar_gyro_smoothing", -1))
    }

    @Test fun gyroSmoothingEnablementUsesTheGamesEffectiveSources() {
        val smoothing = spec("seekbar_gyro_smoothing")
        val selected = game()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        assertTrue(stream.enabled(smoothing, null))
        // The profile has the external gyroscope on; this game turns it off and the built-in one stays off
        selected.preferences.edit().putBoolean("checkbox_gamepad_motion_sensors", false).commit()
        assertFalse(stream.enabled(smoothing, null))
        selected.preferences.edit().putBoolean("checkbox_gamepad_motion_fallback", true).commit()
        assertTrue(stream.enabled(smoothing, null))
        // Another game follows the profile (external gyroscope on)
        assertTrue(StreamSettingsStore(profiles.catalog) { game(id = 2).preferences }.enabled(smoothing, null))
        stream.close()
    }

    @Test fun anUnknownStoredSupersamplingLevelFallsBackToOne() {
        assertEquals(1, PreferenceConfiguration.readPreferences(context).supersamplingLevel)
        listOf("3", "0", "-1", "", "two", "2.0").forEach {
            profiles.settings().edit().putString("list_sgsr_supersampling_level", it).commit()
            assertEquals("level $it", 1, PreferenceConfiguration.readPreferences(context).supersamplingLevel)
        }
        profiles.settings().edit().putString("list_sgsr_supersampling_level", "2").commit()
        assertEquals(2, PreferenceConfiguration.readPreferences(context).supersamplingLevel)
    }

    @Test fun aStoredNeuralModelThisBuildNoLongerHasRunsTheDefault() {
        profiles.settings().edit().putString("list_pearl_net", "retired-model").commit()
        assertEquals(PearlNet.DEFAULT, PreferenceConfiguration.readPreferences(context).pearlNet)
    }

    @Test fun upscalerSaveValuesAreClampedToWhatALaterLaunchReadsBack() {
        assertEquals(UPSCALER_KEYS.toSet(), upscalerSaveValues(false, 0, 0, 50, 1).keys)
        listOf(-5 to 0, 0 to 0, 5 to 5, 100 to 100, 105 to 100).forEach { (live, stored) ->
            assertEquals(stored, upscalerSaveValues(true, 0, 0, live, 1)["seekbar_sgsr_sharpness"])
        }
        listOf(-1 to "1", 0 to "1", 1 to "1", 2 to "2", 3 to "2").forEach { (live, stored) ->
            assertEquals(stored, upscalerSaveValues(true, 0, 0, 50, live)["list_sgsr_supersampling_level"])
        }
        listOf(-1 to "pearl", 0 to "pearl", 1 to "sharpen", 2 to "sharpen")
            .forEach { (live, stored) -> assertEquals(stored, upscalerSaveValues(true, live, 0, 50, 1)["list_sgsr_quality"]) }
        assertEquals(false, upscalerSaveValues(false, 0, 0, 50, 1)["checkbox_sgsr"])
        assertEquals(true, upscalerSaveValues(true, 0, 0, 50, 1)["checkbox_sgsr"])
        // Every value is one the settings screen offers for that key
        UpscalerMode.values().indices.forEach { mode ->
            val values = upscalerSaveValues(true, mode, 0, 50, 2)
            assertTrue(spec("list_sgsr_quality").choices.any { it.value == values["list_sgsr_quality"] })
            assertTrue(spec("list_sgsr_supersampling_level").choices.any { it.value == values["list_sgsr_supersampling_level"] })
        }
        // The neural model: a position outside the list keeps the nearest model, always one the Neural model row offers
        listOf(-1, 0, PearlNet.values().size).forEach { live ->
            assertTrue(spec("list_pearl_net").choices.any { it.value == upscalerSaveValues(true, 0, live, 50, 1)["list_pearl_net"] })
        }
    }

    @Test fun onlyAStreamLaunchedWithItsGameIdentityCanSaveForThatGame() {
        assertNotNull(GameSettingsStore.forLaunch(launched()))
        assertNull(GameSettingsStore.forLaunch(launched(snapshot = false)))
        assertNull(GameSettingsStore.forLaunch(launched(id = 0)))
        assertNull(GameSettingsStore.forLaunch(launched(pc = "")))
        assertNull(GameSettingsStore.forLaunch(Robolectric.buildActivity(DelosStreamActivity::class.java, Intent(context, DelosStreamActivity::class.java)).get()))
        assertThrows(IllegalArgumentException::class.java) { game().save(mapOf("ui_profile" to "other")) }
    }

    @Test fun undoOfAResetRestoresWhatItRemovedIncludingCodecSlotsAndKeepsLaterEdits() {
        val selected = game()
        val stream = StreamSettingsStore(profiles.catalog) { selected.preferences }
        stream.write(spec("video_format"), "forceav1")
        stream.write(spec("seekbar_bitrate_kbps"), 200000)
        stream.write(spec("video_format"), "forceh265")
        stream.write(spec("list_resolution"), "1280x720")
        val before = selected.backup()
        assertTrue(before.containsKey(codecBitrateKey("forceav1")))
        selected.reset("seekbar_bitrate_kbps")
        assertFalse(selected.isCustom("seekbar_bitrate_kbps"))
        assertFalse(selected.preferences.contains(codecBitrateKey("forceav1")))
        // Changed again after the reset: the undo must not overwrite it
        stream.write(spec("list_resolution"), "3840x2160")
        selected.restoreMissing(before)
        assertTrue(selected.isCustom("seekbar_bitrate_kbps"))
        assertEquals(before["seekbar_bitrate_kbps"], selected.backup()["seekbar_bitrate_kbps"])
        assertEquals(200000, selected.preferences.getInt(codecBitrateKey("forceav1"), -1))
        assertEquals("3840x2160", selected.overrides()["list_resolution"])
        stream.close()
    }

    @Test fun undoOfResetAllBringsBackEveryOverrideOfThatGameOnly() {
        val selected = game()
        val other = game(id = 2)
        selected.save(mapOf("list_resolution" to "1280x720", "checkbox_enable_hdr" to true, "seekbar_sgsr_sharpness" to 70))
        other.save(mapOf("list_fps" to "120"))
        val before = selected.backup()
        selected.resetAll()
        assertTrue(selected.overrides().isEmpty())
        selected.restoreMissing(before)
        assertEquals(mapOf("list_resolution" to "1280x720", "checkbox_enable_hdr" to true, "seekbar_sgsr_sharpness" to 70), selected.overrides())
        assertEquals(mapOf("list_fps" to "120"), other.overrides())
        // Nothing foreign is ever written back
        selected.restoreMissing(mapOf("ui_profile" to "x", "list_fps" to "30"))
        assertEquals("30", selected.overrides()["list_fps"])
        assertNull(selected.backup()["ui_profile"])
    }
}

package com.limelight.shell.settings

import android.content.Context
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What a device offers in the list rows: resolutions and rates it can show, codecs it can decode, pacing that fits the codec. */
@RunWith(RobolectricTestRunner::class)
class SettingsCapabilitiesChoicesTest {
    private lateinit var res: Resources
    private lateinit var catalog: SettingsCatalog

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        res = context.resources
        catalog = SettingsCatalog(context)
    }

    private fun spec(key: String) = catalog.all.first { it.key == key }

    private fun caps(maxResolution: Int = 1920, maxFps: Float = 60f, hevc: Boolean = true, av1: Boolean = false, pyro: Boolean = false) =
        SettingsCapabilities(listOf(NativeResolution(1920, 1080), NativeResolution(1080, 1080, portrait = true)),
            maxResolution, maxFps, hdr = false, brokenHdr = false, hevc = hevc, av1 = av1, hidden = emptySet(), pyroWave = pyro)

    private fun values(caps: SettingsCapabilities, key: String, vararg v: Pair<String, Any?>) = caps.choices(res, spec(key), mapOf(*v)).map { it.value }

    @Test fun resolutionsStopAtTheDisplayAndAddNativeAndCustomOnes() {
        val small = values(caps(maxResolution = 1280), "list_resolution", "edit_diy_w_h" to "1600x900")
        assertTrue(small.none { (it.substringBefore('x').toIntOrNull() ?: 0) in 1281..1919 && it != "1600x900" })
        assertTrue("1920x1080" in small)
        assertTrue("1080x1080" in small)
        assertTrue("1600x900" in small)
        assertEquals(small.size, small.distinct().size)
        // A malformed custom size is not offered
        assertFalse(values(caps(), "list_resolution", "edit_diy_w_h" to "0x900").contains("0x900"))
    }

    @Test fun theAspectRatioFiltersTheResolutionsAndNamesTheScreen() {
        val phone = SettingsCapabilities(listOf(NativeResolution(2400, 1080)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 2400, nativeHeight = 1080)
        val native = values(phone, "list_resolution")
        assertTrue("1600x720" in native && "2400x1080" in native && "1920x1080" !in native)
        val ultrawide = values(phone, "list_resolution", AspectRatios.KEY to "21:9")
        assertTrue("2560x1080" in ultrawide && "1920x1080" !in ultrawide && "2400x1080" !in ultrawide)
        // The decoder's 4K class caps the list: 5120 x 2160 is more than a quarter above 3840 x 2160
        assertFalse("5120x2160" in ultrawide)
        assertEquals("2560 × 1080", phone.choices(res, spec("list_resolution"), mapOf(AspectRatios.KEY to "21:9")).first { it.value == "2560x1080" }.label)
        assertEquals("1920 × 1200", phone.choices(res, spec("list_resolution"), mapOf(AspectRatios.KEY to "16:10")).first { it.value == "1920x1200" }.label)
        assertEquals(res.getString(com.limelight.R.string.settings_aspect_native, "20:9"),
            phone.choices(res, spec(AspectRatios.KEY), emptyMap<String, Any>()).first().label)
        assertTrue(AspectRatios.ALL.let { all -> phone.resolutionValues(mapOf(AspectRatios.KEY to all)).containsAll(listOf("1920x1080", "2400x1080")) })
    }

    @Test fun theScreensOwnAspectRatioIsListedOnce() {
        val native = res.getString(com.limelight.R.string.settings_aspect_native, "16:9")
        val wide = SettingsCapabilities(listOf(NativeResolution(1920, 1080)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 1920, nativeHeight = 1080)
        assertEquals(listOf(native, "16:10", "21:9", "32:9", "4:3", "3:2"), wide.choices(res, spec(AspectRatios.KEY), emptyMap<String, Any>()).map { it.label })
        assertEquals("native", values(wide, AspectRatios.KEY).first())
        // A profile that saved 16:9 itself keeps it, shown as the one Device native
        val saved = wide.choices(res, spec(AspectRatios.KEY), mapOf(AspectRatios.KEY to "16:9"))
        assertEquals(native, saved.single { it.value == "16:9" }.label)
        assertEquals(6, saved.size)
        // A screen of no preset ratio offers them all
        val phone = SettingsCapabilities(listOf(NativeResolution(2400, 1080)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 2400, nativeHeight = 1080)
        assertEquals(7, values(phone, AspectRatios.KEY).size)
    }

    @Test fun aNewAspectRatioPicksTheResolutionOfNearestHeightAndLoadingKeepsASavedOne() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("aspect_test", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "1920x1080").commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        val phone = SettingsCapabilities(listOf(NativeResolution(2400, 1080)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 2400, nativeHeight = 1080)
        // Device rules never drop a resolution of another shape on load
        stream.normalize(res, phone)
        assertEquals("1920x1080", prefs.getString("list_resolution", null))
        stream.capabilities = phone
        stream.write(spec(AspectRatios.KEY), "21:9")
        assertEquals("2560x1080", prefs.getString("list_resolution", null))
        // Same width first: an ultrawide 2560 x 1080 becomes 2560 x 1600 in 16:10
        stream.write(spec(AspectRatios.KEY), "16:10")
        assertEquals("2560x1600", prefs.getString("list_resolution", null))
        stream.write(spec(AspectRatios.KEY), "16:9")
        assertEquals("2560x1440", prefs.getString("list_resolution", null))
        stream.close()
    }

    /** A 16:10 handheld (Steam Deck, 1280 x 800) whose decoder class is HD: no 16:9 size is in its native list. */
    private val deck = SettingsCapabilities(listOf(NativeResolution(1280, 800)), 1280, 60f, hdr = false, brokenHdr = false, hevc = true,
        av1 = false, hidden = emptySet(), nativeWidth = 1280, nativeHeight = 800)

    private fun deckStore(vararg saved: Pair<String, String>): Pair<StreamSettingsStore, android.content.SharedPreferences> {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("deck_test", Context.MODE_PRIVATE)
        prefs.edit().clear().apply { saved.forEach { (k, v) -> putString(k, v) } }.commit()
        return StreamSettingsStore(catalog) { prefs } to prefs
    }

    @Test fun theUnsetDefaultTakesTheClosestSizeOfA1610Screen() {
        val (stream, prefs) = deckStore()
        stream.normalize(res, deck)
        assertEquals("1280x800", prefs.getString("list_resolution", null))
        stream.close()
        // A saved 16:9 size the device decodes stays as it is: loading never changes a saved resolution
        val (kept, keptPrefs) = deckStore("list_resolution" to "1280x720")
        kept.normalize(res, deck)
        assertEquals("1280x720", keptPrefs.getString("list_resolution", null))
        kept.close()
    }

    @Test fun aSizeTheDeviceCannotDecodeTakesTheClosestOfferedOneNot360p() {
        val (stream, prefs) = deckStore("list_resolution" to "1920x1080")
        stream.normalize(res, deck)
        assertEquals("1280x800", prefs.getString("list_resolution", null))
        stream.close()
    }

    /** A window with an odd side (2853 x 2007): its native choice and a typed custom size are even, and a stored odd one follows. */
    @Test fun anOddScreenOffersAndKeepsEvenSizes() {
        val odd = SettingsCapabilities(listOf(NativeResolution(2853, 2007)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 2853, nativeHeight = 2007)
        val offered = odd.choices(res, spec("list_resolution"), mapOf("edit_diy_w_h" to "1921x1081"))
        assertTrue(offered.all { c -> c.value.split('x').all { it.toInt() % 2 == 0 } })
        assertEquals(res.getString(com.limelight.R.string.settings_resolution_native, "2852 × 2006"), offered.first { it.value == "2852x2006" }.label)
        assertTrue(offered.any { it.value == "1920x1080" })
        val (stream, prefs) = deckStore("list_resolution" to "2853x2007")
        stream.normalize(res, odd)
        assertEquals("2852x2006", prefs.getString("list_resolution", null))
        assertEquals(null, stream.writeText(res, spec("edit_diy_w_h"), "1921x1081"))
        assertEquals("1920x1080", prefs.getString("edit_diy_w_h", null))
        stream.close()
    }

    @Test fun anUnavailableResolutionIsLabelledByItsSize() {
        val spec = spec("list_resolution")
        val offered = deck.choices(res, spec, emptyMap<String, Any>())
        assertEquals(listOf("1280x800"), offered.map { it.value })
        assertEquals(res.getString(com.limelight.R.string.settings_choice_unavailable, "1280 × 720"), spec.choiceLabel(res, "1280x720", offered))
        assertEquals(res.getString(com.limelight.R.string.settings_choice_unavailable, "640 × 360"), spec.choiceLabel(res, "640x360", offered))
        assertTrue(SettingsHelp.details(res, spec, mapOf("list_resolution" to "1280x720"), offered).startsWith("1280 × 720\n"))
    }

    @Test fun frameRatesFollowTheDisplayUnlessUnlocked() {
        val plain = values(caps(maxFps = 60f), "list_fps")
        assertTrue(plain.all { (it.toFloatOrNull() ?: 0f) <= 62f })
        val unlocked = values(caps(maxFps = 60f), "list_fps", "checkbox_unlock_fps" to true)
        assertTrue(unlocked.size > plain.size)
        val fast = values(caps(maxFps = 120f), "list_fps", "custom_refresh_rate" to "75")
        assertTrue("120" in fast)
        assertTrue("75" in fast)
        assertFalse(values(caps(), "list_fps", "custom_refresh_rate" to "NaN").contains("NaN"))
    }

    @Test fun theScreensHighestRateSaysNativeInPlace() {
        // A 59.94 or 119.88 Hz screen is a 60 or 120 one; a panel's 90 or 144 is no preset or an unlocked one
        listOf(59.94f to 60, 60f to 60, 90f to 90, 119.88f to 120, 120f to 120, 144f to 144).forEach { (screen, rate) ->
            val offered = caps(maxFps = screen).choices(res, spec("list_fps"), emptyMap<String, Any>())
            assertEquals("Native ($rate FPS)", offered.single { it.value == "$rate" }.label)
            assertEquals("no other rate says it on $screen Hz", 1, offered.count { "Native" in it.label })
        }
    }

    @Test fun aConsolesOwnSizeThatIsThisScreensSaysNative() {
        val sizes = listOf(SettingChoice("720p", "1280x720"), SettingChoice("1080p", "1920x1080"))
        assertEquals(listOf("720p", "Native (1920 × 1080)"), caps().named(res, sizes, emptyMap<String, Any>()).map { it.label })
        val wide = SettingsCapabilities(listOf(NativeResolution(2400, 1080)), 1920, 60f, false, false, false, false, emptySet())
        assertEquals("only the lines are the same", sizes, wide.named(res, sizes, emptyMap<String, Any>()))
        assertEquals(listOf("Automatic", "720p", "Native (1920 × 1080)"), com.limelight.shell.xbox.sizeNames(res, caps(), emptyMap<String, Any>()).take(3))
    }

    @Test fun codecsAreOnlyThoseTheDeviceDecodes() {
        val none = values(caps(hevc = false, av1 = false, pyro = false), "video_format")
        assertFalse("forceh265" in none)
        assertFalse("forceav1" in none)
        assertFalse("pyrowave" in none)
        val all = values(caps(hevc = true, av1 = true, pyro = true), "video_format")
        assertTrue("forceh265" in all && "forceav1" in all && "pyrowave" in all)
    }

    @Test fun pyroWaveHasNoVsyncLockedPacing() {
        val pyro = values(caps(pyro = true), "frame_pacing", "video_format" to "pyrowave")
        assertFalse("fast-vsync" in pyro)
        assertFalse("phase-lock" in pyro)
        assertEquals(spec("frame_pacing").choices.map { it.value }, values(caps(), "frame_pacing", "video_format" to "forceh265"))
    }

    @Test fun aConsoleOffersOnlyThePacingThatNeedsNoPcAndAPcOffersAll() {
        // The console settings narrow the device's choices to PsPrefs.FRAME_PACING; a new PC mode fails here until it is decided for consoles
        val pc = values(caps(), "frame_pacing")
        assertEquals(listOf("phase-lock", "fast-vsync", "latency", "balanced", "cap-fps", "smoothness", "warp", "warp2"), pc)
        assertEquals(pc - setOf("phase-lock", "cap-fps", "warp", "warp2"), pc.filter { it in com.limelight.ps.PsPrefs.FRAME_PACING })
    }

    @Test fun aCustomRumbleShowsAndLayoutsAreNumbered() {
        assertTrue("CUSTOM" in values(caps(), "list_rumble_feel", "list_rumble_feel" to "CUSTOM"))
        assertFalse("CUSTOM" in values(caps(), "list_rumble_feel"))
    }

    @Test fun hiddenRowsFollowSdkAndSensors() {
        assertEquals(setOf("list_vrr"), SettingsCapabilities.vrrHiddenKeys(29))
        assertTrue(SettingsCapabilities.vrrHiddenKeys(36).isEmpty())
        val old = SettingsCapabilities.motionHiddenKeys(30, hasDeviceSensors = false)
        assertTrue("checkbox_gamepad_motion_sensors" in old && "seekbar_gyro_smoothing" in old && "list_device_motion" in old)
        assertTrue(SettingsCapabilities.motionHiddenKeys(33, hasDeviceSensors = true).isEmpty())
        assertEquals(setOf("list_device_motion"), SettingsCapabilities.motionHiddenKeys(33, false))
    }

    /** A 2340 x 1080 phone whose punch hole takes 96 px off a short edge in landscape (Camera cutout, #166). */
    private val punchHole = CameraCutout.freeSize(2340, 1080, 96, 0, 0, 0)!!.let { (w, h) ->
        SettingsCapabilities(listOf(NativeResolution(2340, 1080)), 3840, 60f, hdr = false, brokenHdr = false, hevc = true,
            av1 = false, hidden = emptySet(), nativeWidth = 2340, nativeHeight = 1080, cutoutWidth = w, cutoutHeight = h)
    }

    @Test fun besideTheCutoutTheNativeResolutionIsThePanelWithoutItsBand() {
        val whole = punchHole.choices(res, spec("list_resolution"), emptyMap<String, Any>())
        assertEquals("Native (2340 × 1080)", whole.first { it.value == "2340x1080" }.label)
        assertFalse(whole.any { it.value == "2240x1080" })
        val besideValues = mapOf(CameraCutout.KEY to CameraCutout.BESIDE)
        val beside = punchHole.choices(res, spec("list_resolution"), besideValues)
        assertEquals("Native (2240 × 1080)", beside.first { it.value == "2240x1080" }.label)
        assertFalse(beside.any { it.value == "2340x1080" })
        // The native shape's steps follow it: HD of the cutout-free shape
        assertTrue("1494x720" in beside.map { it.value } && "1560x720" in whole.map { it.value })
        // Device native names the shape the picture keeps
        assertEquals(res.getString(com.limelight.R.string.settings_aspect_native, AspectRatios.label(2240, 1080)),
            punchHole.choices(res, spec(AspectRatios.KEY), besideValues).first().label)
        // A preset ratio offers the same sizes either way
        assertEquals(values(punchHole, "list_resolution", AspectRatios.KEY to "16:9"),
            values(punchHole, "list_resolution", AspectRatios.KEY to "16:9", CameraCutout.KEY to CameraCutout.BESIDE))
    }

    @Test fun besideTheCutoutChangesNothingOnAScreenWithoutOne() {
        assertEquals(values(caps(), "list_resolution"), values(caps(), "list_resolution", CameraCutout.KEY to CameraCutout.BESIDE))
    }

    @Test fun openInFullScreenShowsOnlyWithAWindowToLeave() {
        // Android (no window) and Steam's forced full screen hide it; a desktop window shows it
        assertEquals(setOf("checkbox_window_fullscreen"), SettingsCapabilities.windowHiddenKeys(windowFullscreen = false))
        assertTrue(SettingsCapabilities.windowHiddenKeys(windowFullscreen = true).isEmpty())
    }

    @Test fun nativeResolutionLabelsNameTheirKind() {
        val labels = listOf(NativeResolution(1, 1), NativeResolution(1, 1, portrait = true)).map { it.label(res) }
        assertEquals(2, labels.distinct().size)
    }

    @Test fun typedValuesShowTheirUnits() {
        assertEquals("119.88 FPS", com.limelight.shell.screens.textValueLabel(res, "custom_refresh_rate", "119.88"))
        assertEquals("45 Mbps", com.limelight.shell.screens.textValueLabel(res, "edit_diy_bitrate", "45"))
        assertEquals("2560 × 1080", com.limelight.shell.screens.textValueLabel(res, "edit_diy_w_h", "2560x1080"))
        assertEquals("", com.limelight.shell.screens.textValueLabel(res, "edit_diy_bitrate", ""))
        assertEquals("Native (1920 × 1080)", NativeResolution(1920, 1080).label(res))
    }
}

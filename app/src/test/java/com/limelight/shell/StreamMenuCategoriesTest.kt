package com.limelight.shell

import androidx.compose.ui.focus.FocusRequester
import com.limelight.shell.ui.FocusedListNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import com.limelight.preferences.UpscalerMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class StreamMenuCategoriesTest {
    private fun host(
        console: Boolean,
        keyboard: Boolean = !console,
        mouse: Boolean = true,
        microphone: Boolean = console,
        aiming: Boolean = console,
        sensitivity: Boolean = console,
        smoothing: Boolean = true,
        touch: Boolean = true,
        onscreenControls: Boolean = touch,
        zoom: Boolean = touch,
        brightness: Boolean = true,
        ambient: Boolean = true,
        sensa: Boolean = false,
        upscalerMode: Int = UpscalerMode.PEARL.index(),
    ): StreamMenuHost = Proxy.newProxyInstance(
        StreamMenuHost::class.java.classLoader, arrayOf(StreamMenuHost::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getPlayStation", "getConsole" -> console
            "getKeyboardAndMouse" -> keyboard
            "getAllowChangeMouseMode" -> mouse
            "getMicrophoneAvailable" -> microphone
            "getGyroAimMode" -> if (aiming) "aim" else null
            "getGyroAimAvailable" -> sensitivity
            "getGyroSmoothingAvailable" -> smoothing
            "getTouchscreen" -> touch
            "getOnscreenControlsAvailable" -> onscreenControls
            "getZoomAvailable" -> zoom
            "getScreenBrightnessAvailable" -> brightness
            "getAmbientAvailable" -> ambient
            "getSensaPad" -> sensa
            "getUpscalerMode" -> upscalerMode
            else -> if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        }
    } as StreamMenuHost

    private val pc = listOf(
        MoreMenuSection(MoreSection.DISPLAY, listOf(MenuKey.ZOOM, MenuKey.SCREEN_BRIGHTNESS)),
        MoreMenuSection(MoreSection.VISUALS, listOf(MoreRow.AMBIENT, MoreRow.AMBIENT_STYLE, MoreRow.AMBIENT_OPACITY, MoreRow.AMBIENT_BLUR, MoreRow.AMBIENT_REMOVE_LETTERBOX)),
        MoreMenuSection(MoreSection.CONTROLLER, listOf(MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY, MoreRow.GYRO)),
        MoreMenuSection(MoreSection.INPUT, listOf(MoreRow.MOUSE, MenuKey.TOUCH_SENSITIVITY,
            MenuKey.ONSCREEN_CONTROLS, MoreRow.OSC_OPACITY, MoreRow.ANDROID_KEYBOARD, MoreRow.KEYS)),
        MoreMenuSection(MoreSection.PC, listOf(MenuKey.SEND_CLIPBOARD, MenuKey.GET_CLIPBOARD, MoreRow.COMMANDS, MenuKey.TASK_MANAGER)),
    )
    private val console = listOf(
        MoreMenuSection(MoreSection.CONSOLE, listOf(MoreRow.CREATE, MoreRow.MICROPHONE)),
        MoreMenuSection(MoreSection.DISPLAY, listOf(MoreRow.VIDEO_SCALE_MODE, MenuKey.ZOOM)),
        MoreMenuSection(MoreSection.VISUALS, listOf(MoreRow.AMBIENT, MoreRow.AMBIENT_STYLE, MoreRow.AMBIENT_OPACITY, MoreRow.AMBIENT_BLUR, MoreRow.AMBIENT_REMOVE_LETTERBOX)),
        MoreMenuSection(MoreSection.CONTROLLER, listOf(MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY,
            MoreRow.GYRO_AIM, MoreRow.GYRO_AIM_H, MoreRow.GYRO_AIM_V, MoreRow.GYRO)),
        MoreMenuSection(MoreSection.INPUT, listOf(MenuKey.TOUCH_SENSITIVITY, MenuKey.ONSCREEN_CONTROLS, MoreRow.OSC_OPACITY)),
    )

    @Test fun pcHasTheApprovedSectionsAndStableRowOrder() {
        assertEquals(pc, moreMenuSections(host(false)))
        assertEquals(pc.map { it.section.key }, pageFocusKeys(host(false), MenuPage.MORE, false))
        pc.forEach { assertEquals(it.rows, pageFocusKeys(host(false), it.section.page, false)) }
    }

    @Test fun consoleHasTheApprovedSectionsAndStableRowOrder() {
        assertEquals(console, moreMenuSections(host(true)))
        assertEquals(console.map { it.section.key }, pageFocusKeys(host(true), MenuPage.MORE, false))
        console.forEach { assertEquals(it.rows, pageFocusKeys(host(true), it.section.page, false)) }
    }

    @Test fun aKishiXlLeavesOutRumbleFeelOnlyOnAConsoleStream() {
        val consoleRows = moreMenuSections(host(true, sensa = true)).first { it.section == MoreSection.CONTROLLER }.rows
        assertFalse(MoreRow.RUMBLE in consoleRows)
        assertTrue(MoreRow.RUMBLE_INTENSITY in consoleRows)
        assertEquals(pc, moreMenuSections(host(false, sensa = true)))
        assertFalse(com.limelight.shell.ps.PsSettingsTab.shows("list_rumble_feel", sensa = true))
        assertTrue(com.limelight.shell.ps.PsSettingsTab.shows("controller_rumble_intensity", sensa = true))
        assertTrue(com.limelight.shell.ps.PsSettingsTab.shows("list_rumble_feel", sensa = false))
    }

    @Test fun pcAvailabilityStillHidesMouseAndSmoothingIndependently() {
        val sections = moreMenuSections(host(false, mouse = false, smoothing = false))
        assertEquals(pc.map { group -> group.copy(rows = group.rows - setOf(MoreRow.MOUSE, MoreRow.GYRO)) }, sections)
        assertEquals(MenuKey.ZOOM, sections.first().rows.first())
    }

    @Test fun losingKeyboardCapabilityHidesItsRowsAndTheEmptyPcSection() {
        val sections = moreMenuSections(host(false, keyboard = false))
        assertEquals(listOf(MoreSection.DISPLAY, MoreSection.VISUALS, MoreSection.CONTROLLER, MoreSection.INPUT), sections.map { it.section })
        assertEquals(listOf(MenuKey.TOUCH_SENSITIVITY, MenuKey.ONSCREEN_CONTROLS, MoreRow.OSC_OPACITY), sections.last().rows)
        assertEquals(sections.map { it.section.key }, pageFocusKeys(host(false, keyboard = false), MenuPage.MORE, false))
    }

    @Test fun aTvWithoutTouchscreenOffersNoTouchRowsAndNoScreenBrightness() {
        val pcRows = moreMenuSections(host(false, touch = false, brightness = false))
        val touchRows = setOf(MenuKey.ZOOM, MenuKey.TOUCH_SENSITIVITY, MenuKey.ONSCREEN_CONTROLS, MoreRow.OSC_OPACITY)
        assertEquals(pc.mapNotNull { g -> g.copy(rows = g.rows - touchRows - MenuKey.SCREEN_BRIGHTNESS).takeIf { it.rows.isNotEmpty() } }, pcRows)
        assertEquals(listOf(MoreSection.VISUALS, MoreSection.CONTROLLER, MoreSection.INPUT, MoreSection.PC), pcRows.map { it.section })
        val consoleRows = moreMenuSections(host(true, touch = false, brightness = false))
        assertEquals(console.mapNotNull { g -> g.copy(rows = g.rows - touchRows).takeIf { it.rows.isNotEmpty() } }, consoleRows)
    }

    @Test fun aTouchscreenWithoutOnscreenControlsOrZoomKeepsTouchSensitivity() {
        // DELOS for Linux: a touch screen, no on-screen controls, and no zoom while its presenter cannot zoom (an HDR stream)
        val rows = moreMenuSections(host(false, onscreenControls = false, zoom = false)).flatMap { it.rows }
        assertTrue(MenuKey.TOUCH_SENSITIVITY in rows)
        assertFalse(MenuKey.ONSCREEN_CONTROLS in rows)
        assertFalse(MoreRow.OSC_OPACITY in rows)
        assertFalse(MenuKey.ZOOM in rows)
        assertTrue(MenuKey.ZOOM in moreMenuSections(host(false, onscreenControls = false)).flatMap { it.rows })
    }

    @Test fun consoleAvailabilityHidesMicrophoneAimingAndSensorsWithoutRemovingOtherRows() {
        val sections = moreMenuSections(host(true, microphone = false, aiming = false, sensitivity = false, smoothing = false))
        val hidden = setOf(MoreRow.MICROPHONE, MoreRow.GYRO_AIM, MoreRow.GYRO_AIM_H, MoreRow.GYRO_AIM_V, MoreRow.GYRO)
        assertEquals(console.map { group -> group.copy(rows = group.rows - hidden) }, sections)
        assertEquals(MoreRow.CREATE, sections.first().rows.first())
    }

    @Test fun aimingModeStaysVisibleWhileItsSensitivityRowsAreUnavailable() {
        val rows = moreMenuSections(host(true, sensitivity = false)).flatMap { it.rows }
        assertTrue(MoreRow.GYRO_AIM in rows)
        assertFalse(MoreRow.GYRO_AIM_H in rows)
        assertFalse(MoreRow.GYRO_AIM_V in rows)
    }

    @Test fun visualsSitsNextToDisplayAndIsLeftOutWhereTheStreamCannotDrawIt() {
        for (isConsole in listOf(false, true)) {
            val sections = moreMenuSections(host(isConsole)).map { it.section }
            assertEquals(sections.indexOf(MoreSection.DISPLAY) + 1, sections.indexOf(MoreSection.VISUALS))
            assertFalse(MoreSection.VISUALS in moreMenuSections(host(isConsole, ambient = false)).map { it.section })
        }
        assertEquals(MenuPage.MORE, MenuPage.VISUALS.parent())
        assertEquals(BarItem.MORE, MenuPage.VISUALS.barItem())
        assertEquals(MoreRow.AMBIENT, pageHelpKey(MenuPage.VISUALS))
    }

    @Test fun theUpscalerPagesFocusOrderPutsPearlsOwnRowsRightAfterMode() {
        val pearl = host(false, upscalerMode = UpscalerMode.PEARL.index())
        assertEquals(listOf(MenuKey.ENABLED, MenuKey.MODE, MenuKey.SUPERSAMPLING_QUALITY, MenuKey.NEURAL_MODEL, MenuKey.SHARPNESS),
            pageFocusKeys(pearl, MenuPage.UPSCALER, true))
        assertEquals(listOf(MenuKey.ENABLED, MenuKey.MODE, MenuKey.NEURAL_MODEL, MenuKey.SHARPNESS), pageFocusKeys(pearl, MenuPage.UPSCALER, false))
        // Sharpen only: the inset's rows are out of the order at once, also while they still fade out
        for (supersamples in listOf(true, false)) assertEquals(listOf(MenuKey.ENABLED, MenuKey.MODE, MenuKey.SHARPNESS),
            pageFocusKeys(host(false, upscalerMode = UpscalerMode.SHARPEN_ONLY.index()), MenuPage.UPSCALER, supersamples))
    }

    @Test fun theStreamShowsSharpOnlyWhileAPageChangesThePicture() {
        assertEquals(setOf(MenuPage.UPSCALER, MenuPage.VISUALS, MenuPage.TOUCH), MenuPage.entries.filter { it.showsStreamSharp }.toSet())
    }

    @Test fun everyEmptyCategoryIsHiddenAndFilteringPreservesOrder() {
        for (groups in listOf(pc, console)) {
            val isConsole = groups == console
            assertTrue(moreMenuSections(isConsole, emptySet()).isEmpty())
            for (group in groups) {
                assertEquals(listOf(group), moreMenuSections(isConsole, group.rows.reversed().toSet()))
                val others = groups.filter { it.section != group.section }
                assertEquals(others, moreMenuSections(isConsole, others.flatMap { it.rows }.toSet()))
            }
        }
    }

    @Test fun categoryFocusMovesInBothDirectionsAndStopsAtTheEnds() {
        for (isConsole in listOf(false, true)) {
            val groups = if (isConsole) console else pc
            val keys = pageFocusKeys(host(isConsole), MenuPage.MORE, false)!!
            val navigation = FocusedListNavigation<String>()
            navigation.allowUpExit = false
            navigation.update(keys)
            assertEquals(keys.size, keys.toSet().size)
            assertEquals(groups.map { it.section.key }, navigation.keys)
            for ((before, after) in keys.zipWithNext()) {
                assertSame(navigation.requester(after), navigation.neighbour(before, 1))
                assertSame(navigation.requester(before), navigation.neighbour(after, -1))
            }
            assertSame(FocusRequester.Cancel, navigation.neighbour(keys.first(), -1))
            assertSame(FocusRequester.Cancel, navigation.neighbour(keys.last(), 1))
        }
    }

    @Test fun categoryBackRestoresItsRowAndNestedPagesRestoreTheirControl() {
        for (isConsole in listOf(false, true)) {
            val keys = pageFocusKeys(host(isConsole), MenuPage.MORE, false)!!
            for (group in moreMenuSections(host(isConsole))) {
                assertEquals(PageExit(MenuPage.MORE, null, group.section.key), pageAfterBack(group.section.page))
                assertTrue(group.section.key in keys)
            }
        }
        for (page in listOf(MenuPage.KEYS, MenuPage.MOUSE, MenuPage.COMMANDS, MenuPage.RUMBLE)) {
            val exit = pageAfterBack(page)!!
            assertTrue(exit.focusRow in pageFocusKeys(host(false), exit.page, false)!!)
            assertEquals(MenuPage.MORE, exit.page.parent())
        }
    }
}

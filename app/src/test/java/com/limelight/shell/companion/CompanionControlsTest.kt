package com.limelight.shell.companion

import com.limelight.shell.MoreMenuSection
import com.limelight.shell.StreamMenuHost
import com.limelight.shell.moreMenuSections
import com.limelight.shell.turnOffWhatDoesNotFit
import com.limelight.binding.video.GpuFit
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.settings.GpuVerdict
import com.limelight.shell.side.PlatformSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** What the companion's Controls page offers: its tiles, More with everything the stream menu's More has, where Back leads and the bitrate's range. */
class CompanionControlsTest {
    /** A stream that offers everything its kind can; [answers] replace getters by their name. */
    private fun host(side: PlatformSide, answers: Map<String, Any?> = emptyMap(), calls: MutableList<String> = mutableListOf()): StreamMenuHost = Proxy.newProxyInstance(
        StreamMenuHost::class.java.classLoader, arrayOf(StreamMenuHost::class.java),
    ) { _, method, args ->
        when {
            method.name in answers -> answers[method.name]
            method.name.startsWith("set") -> { calls += "${method.name} ${args.joinToString()}"; null }
            method.name == "getSide" -> side
            method.name == "getConsole" -> side != PlatformSide.PC
            method.name == "getPlayStation" || method.name == "getMicrophoneAvailable" || method.name == "getGyroAimAvailable" -> side == PlatformSide.PLAYSTATION
            method.name == "getKeyboardAndMouse" -> side == PlatformSide.PC
            method.name == "getGyroAimMode" -> if (side != PlatformSide.PC) "aim" else null
            method.name in setOf("getSensaPad", "getTouchControlsOn", "getInputOnly") -> false
            method.returnType == Boolean::class.javaPrimitiveType -> true
            else -> null
        }
    } as StreamMenuHost

    private fun rows(sections: List<MoreMenuSection>) = sections.flatMap { it.rows }

    // ---- Tiles ----

    @Test fun aPcAndAConsoleHaveTheirNineTilesInTheApprovedOrder() {
        assertEquals("OVERLAY BITRATE UPSCALER FRAME_GEN BRIGHTNESS SCREENSHOT MORE DISCONNECT QUIT", ControlTile.of(PlatformSide.PC).joinToString(" "))
        assertEquals("OVERLAY UPSCALER FRAME_GEN BRIGHTNESS SCREENSHOT MORE CREATE DISCONNECT QUIT", ControlTile.of(PlatformSide.PLAYSTATION).joinToString(" "))
        assertEquals("OVERLAY UPSCALER FRAME_GEN BRIGHTNESS SCREENSHOT MORE XBOX_BUTTON DISCONNECT QUIT", ControlTile.of(PlatformSide.XBOX).joinToString(" "))
    }

    @Test fun anInputOnlyStreamHasNoPictureTilesAndNoQuit() {
        assertEquals("a cloud stream has one way out", "XBOX_BUTTON QUIT", ControlTile.of(PlatformSide.XBOX, leavingQuits = true).takeLast(2).joinToString(" "))
        assertEquals("BRIGHTNESS MORE DISCONNECT", ControlTile.of(PlatformSide.PC, inputOnly = true).joinToString(" "))
    }

    @Test fun whatTheStreamCannotDoIsLeftOutAndTheRowsShareTheRest() {
        assertEquals("OVERLAY BITRATE SCREENSHOT MORE DISCONNECT QUIT", ControlTile.of(PlatformSide.PC, upscaler = false, frameGen = false, brightness = false).joinToString(" "))
        assertEquals(listOf(3, 3, 3), ControlTile.rows(9))
        assertEquals(listOf(3, 3, 2), ControlTile.rows(8))
        assertEquals(listOf(3, 2, 2), ControlTile.rows(7))
        assertEquals(listOf(3, 3), ControlTile.rows(6))
        assertEquals(emptyList<Int>(), ControlTile.rows(0))
    }

    // ---- More ----

    @Test fun everyRowOfTheStreamMenusMoreHasItsPlaceHere() {
        for (side in PlatformSide.entries) for (row in rows(moreMenuSections(host(side)))) {
            val item = MoreItem.of(row)
            val tile = MoreItem.tileOf(row)
            assertTrue("$row has no place on the companion", item != null || tile != null)
            if (tile != null) assertTrue("$row is a tile the page does not show", tile in ControlTile.of(side))
        }
    }

    @Test fun moreShowsWhatTheStreamSupports() {
        val pc = MoreItem.visible(rows(moreMenuSections(host(PlatformSide.PC))), keyboardAndMouse = true, touchControls = true)
        assertEquals(
            "KEYS COMMANDS TASK_MANAGER SEND_CLIPBOARD GET_CLIPBOARD MOUSE SYSTEM_KEYBOARD ZOOM TOUCH_SENSITIVITY ONSCREEN TOUCH_CONTROLS RUMBLE GYRO_SMOOTHING AMBIENT",
            pc.joinToString(" "),
        )
        val console = MoreItem.visible(rows(moreMenuSections(host(PlatformSide.PLAYSTATION))), keyboardAndMouse = false, touchControls = false)
        assertEquals("PICTURE_FIT ZOOM TOUCH_SENSITIVITY ONSCREEN MICROPHONE RUMBLE GYRO_AIM GYRO_SMOOTHING AMBIENT", console.joinToString(" "))
    }

    @Test fun theCompanionsOwnTouchpadIsSetWhereverAMouseWorks() {
        val fixedMouse = rows(moreMenuSections(host(PlatformSide.PC, mapOf("getAllowChangeMouseMode" to false))))
        assertTrue(MoreItem.MOUSE in MoreItem.visible(fixedMouse, keyboardAndMouse = true, touchControls = false))
        assertFalse(MoreItem.MOUSE in MoreItem.visible(fixedMouse, keyboardAndMouse = false, touchControls = false))
    }

    // ---- Pages ----

    @Test fun backLeadsToWhereThePageWasOpened() {
        for (item in MoreItem.entries) item.sheet?.let { assertEquals("$it", ControlSheet.MORE, it.parent) }
        assertEquals(ControlSheet.MOUSE, ControlSheet.MAIN_TOUCH.parent)
        for (tile in listOf(ControlSheet.OVERLAY, ControlSheet.BITRATE, ControlSheet.UPSCALER, ControlSheet.FRAME_GEN, ControlSheet.BRIGHTNESS, ControlSheet.MORE)) assertNull(tile.parent)
    }

    // ---- Values ----

    @Test fun theBitrateSliderGoesOnAtItsEnd() {
        assertEquals(300, BitrateScale.start(50, null))
        assertEquals(1000, BitrateScale.start(50, 665))
        assertEquals(1000, BitrateScale.start(300, 80))
        assertEquals(300, BitrateScale.after(300, 295))
        assertEquals(1000, BitrateScale.after(300, 300))
        assertEquals(1000, BitrateScale.after(1000, 20))
    }

    @Test fun tideFillsTheScreenAndNoMore() {
        assertEquals(60 to 120, tideFps(60, 120, 2))
        assertEquals(30 to 120, tideFps(60, 120, 4))
        assertEquals("refresh rate unknown", 30 to 120, tideFps(30, 0, 4))
        assertEquals(30 to 60, tideFps(120, 60, 2))
    }

    @Test fun whatIsTooSlowForTheStreamIsTurnedOff() {
        val slow = GpuVerdict(GpuFit.Fit.TOO_SLOW, true, GpuFit.Fit.TOO_SLOW, 60, 120, 1080)
        val on = mapOf("getUpscalerMode" to UpscalerMode.PEARL.index(), "getFrameGenMultiplier" to 2)
        val calls = mutableListOf<String>()
        assertTrue(host(PlatformSide.PC, on, calls).turnOffWhatDoesNotFit(slow))
        assertEquals(listOf("setUpscalingEnabled false", "setFrameGenMultiplier 1"), calls)
        calls.clear()
        assertFalse(host(PlatformSide.PC, on, calls).turnOffWhatDoesNotFit(slow.copy(ignoreLimits = true)))
        assertFalse(host(PlatformSide.PC, on + ("getUpscalerMode" to UpscalerMode.SHARPEN_ONLY.index()) + ("getFrameGenMultiplier" to 1), calls).turnOffWhatDoesNotFit(slow))
        assertFalse(host(PlatformSide.PC, on, calls).turnOffWhatDoesNotFit(null))
        assertEquals(emptyList<String>(), calls)
    }
}

package com.limelight.binding.audio

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeControllerTest {
    private val set = ArrayList<Int>()
    private val volume = VolumeController().apply { attach { set += it } }

    private fun key(code: Int, action: Int = KeyEvent.ACTION_DOWN, repeat: Int = 0) =
        volume.key(KeyEvent(0L, 0L, action, code, repeat))

    @Test fun withoutTheSystemOutputTheVolumeKeysStayTheDesktops() {
        val none = VolumeController()
        assertFalse(none.key(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, ShellKeys.KEYCODE_VOLUME_UP, 0)))
        assertEquals(0L, none.state.value.press)
    }

    @Test fun volumeUpStepsFromTheSystemsVolumeAndSetsIt() {
        volume.changed(VolumeController.Output(50, muted = false, route = VolumeRoute.HEADPHONES))
        assertTrue(key(ShellKeys.KEYCODE_VOLUME_UP))
        assertEquals(listOf(60), set)
        val state = volume.state.value
        assertEquals(9, state.level)
        assertEquals(8f, state.previousLevel)
        assertEquals(VolumeRoute.HEADPHONES, state.route)
        assertEquals(1L, state.press)
    }

    @Test fun heldKeysRepeatAsStepsAndReleasesOnlyConsume() {
        volume.changed(VolumeController.Output(100, muted = false, route = VolumeRoute.SPEAKER))
        key(ShellKeys.KEYCODE_VOLUME_DOWN)
        key(ShellKeys.KEYCODE_VOLUME_DOWN, repeat = 1)
        assertTrue(key(ShellKeys.KEYCODE_VOLUME_DOWN, action = KeyEvent.ACTION_UP))
        assertEquals(listOf(93, 87), set)
        assertEquals(13, volume.state.value.level)
        assertEquals(2L, volume.state.value.press)
    }

    @Test fun muteSilencesAndRestoresTheLastAudibleStepOncePerPress() {
        volume.changed(VolumeController.Output(53, muted = false, route = VolumeRoute.SPEAKER))
        key(ShellKeys.KEYCODE_VOLUME_MUTE)
        key(ShellKeys.KEYCODE_VOLUME_MUTE, repeat = 1)
        assertEquals(0, volume.state.value.level)
        key(ShellKeys.KEYCODE_VOLUME_MUTE)
        assertEquals(listOf(0, 53), set)
        assertEquals(8, volume.state.value.level)
    }

    @Test fun aMutedOutputReadsSilentAndVolumeUpUnmutesAtTheFirstStep() {
        volume.changed(VolumeController.Output(70, muted = true, route = VolumeRoute.BLUETOOTH))
        assertEquals(0, volume.state.value.level)
        key(ShellKeys.KEYCODE_VOLUME_UP)
        assertEquals(listOf(7), set)
    }

    @Test fun theTopStepLeavesABoostAboveFullAlone() {
        volume.changed(VolumeController.Output(120, muted = false, route = VolumeRoute.SPEAKER))
        key(ShellKeys.KEYCODE_VOLUME_UP)
        assertEquals(emptyList<Int>(), set)
        assertEquals(15, volume.state.value.level)
        assertEquals(1L, volume.state.value.press)
    }

    @Test fun anOutsideChangeMovesTheDialWithoutAPress() {
        key(ShellKeys.KEYCODE_VOLUME_UP)
        volume.changed(VolumeController.Output(20, muted = false, route = VolumeRoute.HEADPHONES))
        val state = volume.state.value
        assertEquals(3, state.level)
        assertEquals(VolumeRoute.HEADPHONES, state.route)
        assertEquals(1L, state.press)
    }
}

package com.limelight.shell

import com.limelight.binding.input.geranos.GeranosKind
import com.limelight.binding.input.geranos.GeranosLayout
import com.limelight.binding.input.geranos.GeranosSettings
import com.limelight.binding.video.AmbientSettings
import com.limelight.binding.video.NoPictureRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.HintBox
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A stream without a picture (the hosts' Remote Input): what it leaves out and where its message stands. */
class InputOnlyTest {
    @Test
    fun theLoaderOfAnInputOnlyStreamNeverLooksForAPicture() = runBlocking {
        awaitFirstPicture(inputOnly = true, boundMs = Long.MAX_VALUE, finishing = { false }, shown = { throw AssertionError("waited for a picture") })
    }

    @Test
    fun anyOtherLoaderWaitsForThePictureTheEndOfTheStreamOrItsBound() = runBlocking {
        var asked = 0
        awaitFirstPicture(false, Long.MAX_VALUE, finishing = { false }, shown = { ++asked == 3 })
        assertEquals(3, asked)
        awaitFirstPicture(false, Long.MAX_VALUE, finishing = { true }, shown = { false })
        awaitFirstPicture(false, 1, finishing = { false }, shown = { false })
    }

    @Test
    fun theOnePictureOfTheHostIsDroppedWithoutAskingForAKeyFrame() {
        val renderer = NoPictureRenderer()
        assertEquals(0, renderer.setup(MoonBridge.VIDEO_FORMAT_H265, 1920, 1080, 60))
        assertEquals(MoonBridge.DR_OK, renderer.submitDecodeUnit(ByteArray(4), 4, MoonBridge.BUFFER_TYPE_PICDATA, 1, MoonBridge.FRAME_TYPE_IDR, 0.toChar(), 0, 0))
        // Nothing the host may do to its picture changes that
        renderer.setFrameTimesAreNanoTime()
        renderer.changeSize(2560, 1440)
        assertEquals(MoonBridge.DR_OK, renderer.submitDecodeUnit(ByteArray(4), 4, MoonBridge.BUFFER_TYPE_PICDATA, 2, MoonBridge.FRAME_TYPE_PFRAME, 0.toChar(), 0, 0))
    }

    @Test
    fun nothingThatNeedsAPictureStaysOn() {
        val config = PreferenceConfiguration().apply {
            enableHdr = true
            videoFormat = PreferenceConfiguration.FormatOption.PYROWAVE
            enablePerfOverlay = true
            upscalerEnabled = true
            frameGenMultiplier = 3
            ambient = AmbientSettings(enabled = true)
        }
        withoutPicture(config)
        assertFalse(config.enableHdr)
        assertEquals(PreferenceConfiguration.FormatOption.AUTO, config.videoFormat)
        assertFalse(config.enablePerfOverlay)
        assertFalse(config.upscalerEnabled)
        assertEquals(1, config.frameGenMultiplier)
        assertFalse(config.ambient.enabled)
    }

    private val area = HintBox(72f, 64f, 1848f, 1024f)

    @Test
    fun withoutControlsTheMessageHasTheWholeHeight() {
        assertEquals(HintBox(460f, 64f, 1460f, 1024f), InputOnlyFit.boxes(area, emptyList()).first())
    }

    @Test
    fun theMessageKeepsClearOfEveryGeranosLayout() {
        for (kind in GeranosKind.entries) {
            // A 6 inch phone, 150 x 68 mm, on a stage 1080 high
            val layout = GeranosLayout(150f, 68f, GeranosSettings(kind = kind))
            val k = 1080f / 68f
            val controls = layout.controls.map { HintBox((it.x - it.radius) * k, (it.y - it.radius) * k, (it.x + it.radius) * k, (it.y + it.radius) * k) }
            val phone = HintBox(72f, 64f, 150f * k - 72f, 1024f)
            val boxes = InputOnlyFit.boxes(phone, controls)
            assertTrue("$kind", boxes.isNotEmpty())
            for (box in boxes) for (control in controls) {
                val grown = HintBox(control.left - FocusSpacing.AIR + .1f, control.top - FocusSpacing.AIR + .1f, control.right + FocusSpacing.AIR - .1f, control.bottom + FocusSpacing.AIR - .1f)
                assertFalse("$kind $box over $control", box.overlaps(grown))
            }
        }
    }

    @Test
    fun controlsThatFillTheMiddleLeaveNoRoom() {
        val above = HintBox(700f, 0f, 1220f, 530f)
        val below = HintBox(700f, 550f, 1220f, 1080f)
        assertEquals(emptyList<HintBox>(), InputOnlyFit.boxes(area, listOf(above, below)))
    }
}

package com.limelight.binding.input.virtual_controller

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosSettings
import com.limelight.binding.input.virtual_controller.keyboard.KeyBoardController
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.Palette
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.delosColors
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A pressed control wears the main color of the stream's platform, also where streams of two platforms follow each other in one process. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class])
class OscStyleTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val frame = FrameLayout(context)

    @Before
    fun aPaletteOfThePlayers() = AppearanceStore { ProfileStore.currentSettings(context) }.update { it.copy(palette = Palette.IRIS, materialYou = false) }

    private fun pressed(): Int {
        val bitmap = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888)
        OscStyle.drawButton(Canvas(bitmap), 60f, 60f, null, pressed = true, opacity = 1f, density = 1f)
        return bitmap.getPixel(30, 30)
    }

    private val controls = mapOf<String, (PlatformSide) -> Unit>(
        "DELOS Geranos" to { side -> GeranosControls(null, frame, context, GeranosSettings(), false, side, 60, null) },
        "the free layout" to { side -> VirtualController(null, frame, context, side) },
        "the keys" to { side -> KeyBoardController(null, frame, context, side) },
    )

    @Test
    fun pressedControlsWearTheStreamsPlatform() {
        val palette = delosColors(Appearance(dark = true, palette = Palette.IRIS), null).accent.toArgb()
        val expected = PlatformSide.entries.associateWith { if (it == PlatformSide.PC) palette else it.colors(Appearance(dark = true), null).accent.toArgb() }
        assertEquals("every platform has its own", PlatformSide.entries.size, expected.values.toSet().size)
        for ((name, create) in controls) for (before in PlatformSide.entries) for (side in PlatformSide.entries) {
            create(before)
            create(side)
            assertEquals("$name, $side after $before", expected.getValue(side), pressed())
        }
    }
}

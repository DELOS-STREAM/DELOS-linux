package com.limelight.shell.keyboard

import android.app.Application
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.ComposeView
import com.limelight.shell.TestRecomposer
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** On a screen wider than 16:9 the Full keyboard's keys stay as wide as on 16:9 and stand in the middle (owner, 2026-12-30). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FullKeyboardWidthTest {
    private val host = object : FullKeyboardHost {
        override val stickyModifiers = false
        override fun sendKey(code: Int, down: Boolean) = Unit
        override fun haptic(haptic: KeyHaptic) = Unit
        override fun close() = Unit
    }

    /** The box around every key in a window of [widthDp] x 540 dp, and the window's width, in px. */
    private fun keys(widthDp: Int): Pair<Rect, Int> {
        RuntimeEnvironment.setQualifiers("+w${widthDp}dp-h540dp-land-xhdpi")
        val time = TestRecomposer()
        val state = FullKeyboardState(host)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        view.setParentCompositionContext(time.recomposer)
        view.setContent {
            CompositionLocalProvider(LocalDelosColors provides overVideoColors(Appearance(), null, PlatformSide.PC), LocalReducedMotion provides true) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { FullKeyboard(state) }
            }
        }
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        state.show()
        time.run(1500)
        val boxes = state.keyCoordinates.values.map { it.boundsInRoot() }
        assertEquals("every key is drawn", FullKeyboardKeys.rows.sumOf { it.size }, boxes.size)
        return Rect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }) to view.width
    }

    @Test
    fun screensWiderThanSixteenByNineKeepItsKeysInTheMiddle() {
        val (standard, _) = keys(960)
        // 21:9 (2560 x 1080), 21.5:9 (3440 x 1440) and 32:9
        for (width in listOf(1280, 1290, 1920)) {
            val (keys, window) = keys(width)
            assertEquals("$width: as wide as on 16:9", standard.width, keys.width, 2f)
            assertEquals("$width: as tall as on 16:9", standard.height, keys.height, 2f)
            assertEquals("$width: in the middle", window / 2f, keys.center.x, 1.5f)
        }
    }
}

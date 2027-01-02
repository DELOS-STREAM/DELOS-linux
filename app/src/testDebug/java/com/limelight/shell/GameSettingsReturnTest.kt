package com.limelight.shell

import android.app.Application
import android.view.KeyEvent
import com.limelight.shadows.ShadowInputDevices
import com.limelight.shadows.ShadowMoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A game's settings, Controls: B on a subpage goes back to its entry, however far down the list it stands (the rows come in one a frame). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class, qualifiers = "w960dp-h540dp-land-320dpi", shadows = [ShadowMoonBridge::class, ShadowInputDevices::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameSettingsReturnTest {
    private fun returns(tv: Boolean) = ShownScreen(CatalogueScreen["game-settings-controls"], tv = tv).use { shown ->
        fun focused() = shown.focusedNodes.flatMap(shown::texts)
        // The preview presses R1 up to Controls by itself
        shown.run(8000)
        shown.settle { it.isNotEmpty() }
        repeat(8) { shown.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        val entry = focused()
        assertTrue("$entry", entry.isNotEmpty())
        shown.press(KeyEvent.KEYCODE_BUTTON_A, 1500)
        shown.settle { it.isNotEmpty() }
        assertNotEquals("the subpage is open", entry, focused())
        shown.activity.onBackPressedDispatcher.onBackPressed()
        shown.run(1500)
        shown.settle { it.isNotEmpty() }
        assertEquals(entry, focused())
    }

    @Test fun backFromASubpageStandsOnItsEntry() = returns(tv = false)
    @Test fun backFromASubpageStandsOnItsEntryOnATv() = returns(tv = true)
}

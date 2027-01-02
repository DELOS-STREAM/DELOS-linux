package com.limelight.shell

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsNode
import com.limelight.shadows.ShadowInputDevices
import com.limelight.shadows.ShadowMoonBridge
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The D-pad on every screen of the catalogue, with a pad and with a TV's remote: something has the focus from the start, no direction loses it, it
 * is always a thing the player can see (a list scrolls to it), and the screen is drawn. What a screen looks like is the layout sweep's to check.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class, qualifiers = "w960dp-h540dp-land-320dpi", shadows = [ShadowMoonBridge::class, ShadowInputDevices::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenFocusTest(private val name: String, private val look: String) {
    @Test fun theDpadAlwaysHasAPlaceOnTheScreen() = ShownScreen(CatalogueScreen[name], tv = look == TV).use { shown ->
        val passive = CatalogueScreen[name].let { screen -> PASSIVE.any { screen.name.startsWith(it) } }
        val window = shown.activity.window.decorView
        fun inSight(focused: List<SemanticsNode>) = focused.firstOrNull()?.boundsInRoot?.isEmpty == false
        if (!passive) shown.settle(::inSight)
        fun check(after: String) {
            val focused = shown.focusedNodes
            if (passive) return
            assertTrue("$after: nothing has the focus", focused.isNotEmpty())
            val seen = focused.first().boundsInRoot
            assertTrue("$after: the focus is out of sight: ${shown.focused}", seen.width >= 1 && seen.height >= 1)
            assertTrue("$after: ${shown.focused}", seen.left < window.width && seen.top < window.height)
        }
        // The preview of a section puts the focus there by itself once the page has settled, and the page follows from the first key
        if (name.startsWith("overview-")) shown.run(1500) else check("at the start")
        for ((i, key) in WALK.withIndex()) {
            shown.press(key)
            // A page glides to what took the focus
            if (!passive && shown.focusedNodes.firstOrNull()?.boundsInRoot?.isEmpty != false) shown.settle(::inSight)
            check("after key ${i + 1} (${KeyEvent.keyCodeToString(key)})")
        }
        shown.draw()
        assertTrue("one thing at most has the focus: ${shown.focused}", shown.focusedNodes.size <= 1)
    }

    companion object {
        private const val TV = "TV"
        /** Screens that only tell something, or that fingers alone use: nothing on them takes the focus. */
        private val PASSIVE = listOf("home-loading", "home-no-pc", "home-offline", "artwork", "osc-preview", "benchmark-running", "xbox-searching", "update-verified", "update-installing",
            "stream-stats", "stream-video", "stream-toast", "volume-hud", "companion", "loader")
        private val WALK = "DDRDDRLUUDDDDU".map {
            when (it) { 'D' -> KeyEvent.KEYCODE_DPAD_DOWN; 'U' -> KeyEvent.KEYCODE_DPAD_UP; 'L' -> KeyEvent.KEYCODE_DPAD_LEFT; else -> KeyEvent.KEYCODE_DPAD_RIGHT }
        }

        /** A TV shows neither the companion display nor the controls for fingers; the list of settings tabs alone is a picture of the pad's look. */
        private fun onTv(screen: CatalogueScreen) = listOf("companion", "osc-preview", "settings-tabs").none { screen.name.startsWith(it) }

        @JvmStatic @Parameters(name = "{0} {1}")
        fun screens() = CatalogueScreen.all.map { arrayOf(it.name, "pad") } + CatalogueScreen.all.filter(::onTv).map { arrayOf(it.name, TV) }
    }
}

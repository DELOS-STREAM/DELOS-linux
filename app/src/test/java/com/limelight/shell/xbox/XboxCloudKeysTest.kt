package com.limelight.shell.xbox

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.TestRecomposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Library, Back, R1: the start screen comes while the library still leaves, and its keys must stay (the Odin, 2026-12-29). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class XboxCloudKeysTest {
    @Test fun theNextScreensKeysOutliveTheLibrary() {
        val shell = ShellState(Screen.XboxCloud)
        val pressed = ArrayList<String>()
        var library by mutableStateOf(true)
        var start by mutableStateOf(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val time = TestRecomposer()
        val view = ComposeView(activity).apply { setParentCompositionContext(time.recomposer) }
        view.setContent {
            if (library) CloudKeys(shell, { pressed += "tab $it" }, { pressed += "size $it" }, { pressed += "info" }, { pressed += "filter" })
            if (start) DisposableEffect(Unit) {
                shell.onShoulder = { pressed += "side $it" }
                shell.onTrigger = { pressed += "half $it" }
                onDispose { }
            }
        }
        activity.setContentView(view)
        time.run(32)
        shell.onShoulder!!(1)
        shell.onTrigger!!(1)
        shell.onScreenX!!()
        shell.onSettingsSearch!!()
        assertEquals(listOf("tab 1", "size 1", "info", "filter"), pressed)
        pressed.clear()
        start = true
        time.run(32)
        library = false
        time.run(32)
        shell.onShoulder!!(1)
        shell.onTrigger!!(-1)
        assertEquals(listOf("side 1", "half -1"), pressed)
        assertNull("nobody took these over", shell.onScreenX)
        assertNull(shell.onSettingsSearch)
    }
}

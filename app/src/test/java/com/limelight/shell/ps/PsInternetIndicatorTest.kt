package com.limelight.shell.ps

import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.limelight.ps.PsInternetPlay
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsRoute
import com.limelight.ps.PsTarget
import com.limelight.shell.ui.LocalDelosColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The PlayStation start screen's internet play line: only while a PS5 is paired, and it follows the switch while it shows, not the
 * sign-in kept while the switch is off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", application = Application::class)
class PsInternetIndicatorTest {
    private fun console(target: PsTarget, mac: Int) = PsConsole(
        "%02x".format(mac), "Console $mac", "192.0.2.$mac",
        PsRegisteredConsole(target, "0a0b0c0d".toByteArray(), ByteArray(16), ByteArray(6) { (mac + it).toByte() }, null, 2),
    )

    @Test fun shownOnlyWhileAPs5IsPaired() {
        val ps4 = console(PsTarget.PS4_10, 1)
        val ps5 = console(PsTarget.PS5_1, 2)
        assertFalse("nothing paired", PsInternetIndicator.shown(emptyList()))
        assertFalse("a PS4 has no internet play", PsInternetIndicator.shown(listOf(ps4, console(PsTarget.PS4_9, 3))))
        assertTrue(PsInternetIndicator.shown(listOf(ps4, ps5)))
        assertTrue(PsInternetIndicator.shown(listOf(ps5)))
    }

    @Test fun theLineFollowsTheSwitchLive() {
        val play = FakeInternetPlay(on = true)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            CompositionLocalProvider(LocalDelosColors provides playStationColors(dark = true)) { PsInternetLine(play) }
        }
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("Internet play on"), descriptions(controller.get()))
        // Off with the PSN sign-in still kept reads off
        play.turnOff(controller.get())
        assertTrue(play.signedIn.value)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("Internet play off. Optional, turn it on in PlayStation settings"), descriptions(controller.get()))
        controller.destroy()
    }

    /** Every content description of the activity's composition. */
    private fun descriptions(activity: ComponentActivity): List<String> {
        val root = findRoot(activity.window.decorView) ?: error("no composition")
        val found = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.let(found::addAll)
            node.children.forEach(::walk)
        }
        walk(root.semanticsOwner.unmergedRootSemanticsNode)
        return found
    }

    private fun findRoot(view: View): ViewRootForTest? = view as? ViewRootForTest
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { findRoot(group.getChildAt(it)) } }

    private class FakeInternetPlay(on: Boolean) : PsInternetPlay {
        val state = MutableStateFlow(on)
        val signedIn = MutableStateFlow(on)
        override fun on(context: Context): StateFlow<Boolean> = state
        override fun signedIn(context: Context): StateFlow<Boolean> = signedIn
        override fun available(context: Context, c: PsConsole) = state.value && c.console.target.ps5
        override fun route(context: Context, c: PsConsole, stage: (String) -> Unit): PsRoute = error("no route in this test")
        override fun turnOn(context: Context): Boolean { state.value = signedIn.value; return signedIn.value }
        override fun turnOff(context: Context) { state.value = false }
        override fun signOut(context: Context) { state.value = false; signedIn.value = false }
        override fun consoleRemoved(context: Context, consoleId: String, remaining: List<PsConsole>) = Unit
    }
}

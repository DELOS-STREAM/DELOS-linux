package com.limelight.shell.companion

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.limelight.shell.CompanionPreview
import com.limelight.shell.FocusTracker
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/** Every page of the Companion Screen, drawn on the AYN Thor's lower panel and on a wide one: all of it is on the panel and no two buttons lie over each other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompanionPagesRenderTest {
    // Frames 16 ms apart: the default clock stands still, so an endless animation would never let the looper rest
    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @Test fun theShellsPagesFit() = check(
        listOf(
            "shell", "shell_running", "shell_other", "shell_art", "shell_square", "shell_long", "worst_genres", "idle", "fallback_ps", "welcome", "welcome_ps",
            "help", "help_long", "help_short", "help_game", "help_unavailable", "help_debug", "help_palette", "help_background", "worst_help", "help_ps",
            "artwork", "artwork_wide", "artwork_first", "artwork_filter", "library_filter", "library_filter_many", "library_filter_none", "profile", "create_profile", "boot",
        ).map { it to null },
    )

    @Test fun thePagesOfDevicesAndStartsFit() = check(
        listOf(
            "start_online", "start_plain", "start_asleep", "start_offline", "devices", "worst_pc", "pair_list", "pair_offline", "pair_address", "pair_search", "pair_pin", "pair_code",
            "pair_result", "home_offline", "home_empty", "home_loading", "home_no_pc", "ps_console", "ps4_console", "loader", "loader_short", "loader_ps", "loader_started", "loader_launching",
            "portal", "portal_closing", "result", "result_disconnected", "result_ps", "problem", "worst_error", "report",
        ).map { it to null },
    )

    @Test fun theStreamsPagesFit() = check(
        listOf("stream" to null, "stream_ps" to null, "typing" to null) + ControlSheet.entries.map { "stream" to it.name.lowercase() },
    )

    private fun check(pages: List<Pair<String, String?>>) {
        val wrong = ArrayList<String>()
        for (shape in listOf("w472dp-h411dp-420dpi", "w640dp-h465dp-320dpi")) {
            RuntimeEnvironment.setQualifiers("+$shape")
            // One window for all: a window of its own for each page took more memory than the tests have
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val activity = controller.get()
            var shown by mutableStateOf(pages.first())
            activity.setContent {
                CompositionLocalProvider(
                    LocalReducedMotion provides true, LocalDelosColors provides com.limelight.shell.ps.playStationColors(), LocalFeedback provides Feedback(activity),
                    LocalFocusTracker provides FocusTracker(),
                ) { key(shown) { remember { content(shown) }() } }
            }
            for (page in pages) {
                shown = page
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
                wrong += faults(activity, page).map { "${page.first} ${page.second.orEmpty()} $shape: $it" }
            }
            controller.destroy()
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun content(page: Pair<String, String?>) =
        checkNotNull(CompanionPreview.from(Intent().putExtra("preview_screen", "companion").putExtra("preview_state", page.first).putExtra("preview_sheet", page.second)))

    private fun faults(activity: ComponentActivity, page: Pair<String, String?>): List<String> {
        val root = checkNotNull(rootOf(activity.window.decorView))
        val panel = (root as View).let { Rect(0f, 0f, it.width.toFloat(), it.height.toFloat()) }
        val nodes = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).filter { it.size.width > 0 && it.size.height > 0 }
        val told = nodes.filter { it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsActions.OnClick) != null }
        assertTrue("$page is empty", told.isNotEmpty())
        val outside = told.filter { val r = it.place(); r.left < panel.left - 1 || r.top < panel.top - 1 || r.right > panel.right + 1 || r.bottom > panel.bottom + 1 }.map { "off the panel: ${it.name()} ${it.place()} of $panel" }
        val buttons = nodes.filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
        val over = buttons.flatMapIndexed { i, a ->
            buttons.drop(i + 1).filter { b -> val r = a.place().intersect(b.place()); r.width > 1 && r.height > 1 }.map { "over each other: ${a.name()} and ${it.name()}" }
        }
        return outside + over
    }

    /** Where the node is, not cut by what clips it. */
    private fun SemanticsNode.place() = Rect(positionInRoot, Size(size.width.toFloat(), size.height.toFloat()))

    private fun SemanticsNode.name() = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: "#$id"

    private fun rootOf(view: View): RootForTest? =
        view as? RootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { rootOf(group.getChildAt(it)) } }
}

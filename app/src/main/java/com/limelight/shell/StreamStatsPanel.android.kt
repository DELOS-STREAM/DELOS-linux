package com.limelight.shell

import com.limelight.shell.platform.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner

/**
 * The statistics panel ([StreamStatsContent]) in the stream's performance overlay container, so showing and hiding it with the
 * overlay setting or the stream menu's Overlay works as before.
 */
class StreamStatsPanel internal constructor(
    private val view: ComposeView,
    private val container: ViewGroup,
    private val position: StatsPosition,
    compact: Boolean,
) {
    private val content = StreamStatsContent(position, compact)

    /** Called from the decoder's thread. */
    fun update(next: StreamStats) {
        view.post { content.stats.value = next }
    }

    /** Debug previews: sets the numbers without the post to the view. */
    internal fun show(next: StreamStats) {
        content.stats.value = next
    }

    /** Switches between the full panel and the compact line (the stream menu's Overlay). */
    fun setCompact(compact: Boolean) {
        content.compactState.value = compact
        applyGravity()
    }

    /** Compact statistics stay at the top, independently of the full panel position. */
    private fun applyGravity() {
        (container.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
            it.gravity = if (position.top || content.compactState.value) android.view.Gravity.TOP else android.view.Gravity.BOTTOM
            container.layoutParams = it
        }
    }

    @Composable
    internal fun Content() = content.Content()

    companion object {
        @JvmStatic
        fun attach(activity: Activity, container: ViewGroup, compact: Boolean): StreamStatsPanel {
            val view = ComposeView(activity)
            val settings = ProfileStore.currentSettings(activity)
            val appearance = AppearanceStore { settings }.appearance.value
            // The corner is a per-game setting: this game's launch values over the profile
            val panel = StreamStatsPanel(view, container, StatsPosition.read(com.limelight.shell.settings.GameSettingsStore.overlay(activity, settings)), compact)
            panel.applyGravity()
            val metrics = activity.resources.displayMetrics
            // The stage the rest of the new UI is laid out on (the stream menu's Stage plans it the same way), so the panel keeps its
            // size and place relative to the menu on every window shape
            val plan = StagePlanner.plan(metrics.widthPixels / metrics.density, metrics.heightPixels / metrics.density)
            view.setContent {
                CompositionLocalProvider(LocalStage provides StageMetrics(plan.dpPerPx, appearance.uiScale / 100f, plan.stageWidth, plan.stageHeight, plan.shape)) {
                    panel.Content()
                }
            }
            container.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return panel
        }
    }
}

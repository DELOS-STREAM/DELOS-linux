package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner

/**
 * DELOS for Linux's statistics panel ([StreamStatsContent]) over the stream, as an overlay of its [StreamSession] (Android:
 * StreamStatsPanel.android.kt, in the stream's performance overlay container): the same panel, corner and compact line, on the stage
 * the stream menu plans for the window.
 */
class StreamStatsPanel internal constructor(
    private val position: StatsPosition,
    compact: Boolean,
    colors: com.limelight.shell.ui.DelosColors = com.limelight.shell.ui.delosColors(com.limelight.shell.settings.Appearance(), null),
) {
    private val content = StreamStatsContent(position, compact, colors)
    private val main = Handler(Looper.getMainLooper())

    /** Whether the panel shows (Android hides its container): the host follows the overlay setting and the menu's Overlay tile. */
    var visible by mutableStateOf(true)

    /** Called from the decoder's thread. */
    fun update(next: StreamStats) {
        main.post { content.stats.value = next }
    }

    /** Debug previews: sets the numbers at once. */
    internal fun show(next: StreamStats) {
        content.stats.value = next
    }

    /** Switches between the full panel and the compact line (the stream menu's Overlay). */
    fun setCompact(compact: Boolean) {
        content.setCompact(compact)
    }

    @Composable
    internal fun Content() {
        if (!visible) return
        val top = position.top
        Box(Modifier.fillMaxSize(), contentAlignment = if (top) Alignment.TopStart else Alignment.BottomStart) { content.Content() }
    }

    companion object {
        /** The panel over [activity]'s stream, until the stream ends. */
        @JvmStatic
        fun attach(activity: StreamSession, compact: Boolean): StreamStatsPanel {
            val settings = ProfileStore.currentSettings(activity)
            val appearance = AppearanceStore { settings }.appearance.value
            // The corner is a per-game setting: this game's launch values over the profile
            val colors = if (activity.playStation != null) com.limelight.shell.ps.playStationColors()
                else com.limelight.shell.ui.delosColors(appearance, com.limelight.shell.ui.systemAccentHue(activity))
            val panel = StreamStatsPanel(StatsPosition.read(com.limelight.shell.settings.GameSettingsStore.overlay(activity, settings)), compact, colors)
            activity.addOverlay(StreamSession.Z_STATS) {
                // The stage the rest of the new UI is laid out on (the stream menu's Stage plans it the same way), so the panel keeps its
                // size and place relative to the menu on every window shape
                val window = LocalWindowInfo.current.containerSize
                val density = LocalDensity.current.density
                val plan = StagePlanner.plan(window.width / density, window.height / density)
                CompositionLocalProvider(
                    LocalStage provides StageMetrics(plan.dpPerPx, appearance.uiScale / 100f, plan.stageWidth, plan.stageHeight, plan.shape),
                    com.limelight.shell.ui.LocalReducedMotion provides appearance.reducedMotion,
                ) {
                    panel.Content()
                }
            }
            return panel
        }
    }
}

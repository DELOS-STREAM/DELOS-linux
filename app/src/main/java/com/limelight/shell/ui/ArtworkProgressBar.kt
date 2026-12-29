package com.limelight.shell.ui

import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.limelight.shell.data.ArtworkProgress

/**
 * Downloading artwork or metadata: a glass pill with the count and a bar at the bottom
 * of every screen, above the button hints. It shows only once a run has lasted [SHOW_AFTER_MS]:
 * a quick check (the metadata refresh at every start finds everything cached) never flashes it.
 */
@Composable
fun ArtworkProgressBar(progress: ArtworkProgress?, label: String, source: dev.chrisbanes.haze.HazeState?) {
    val colors = LocalDelosColors.current
    val last = remember { arrayOfNulls<ArtworkProgress>(1) }
    val lastLabel = remember { arrayOf(label) }
    if (progress != null) {
        last[0] = progress
        lastLabel[0] = label
    }
    val running = progress != null
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        if (running) delay(SHOW_AFTER_MS)
        shown = running
    }
    // At the content area's bottom: the rule's gap above the hint bar, which grows with the interface scale and stands on the cutout
    Box(Modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            shown,
            enter = fadeIn(tween(300)) + slideInVertically(tween(400, easing = EaseOut)) { it / 2 },
            exit = fadeOut(tween(400)),
        ) {
            val p = last[0] ?: return@AnimatedVisibility
            Column(
                Modifier.width(620.px).glassHalo(RoundedCornerShape(26.px)).clip(RoundedCornerShape(26.px)).glass(GlassRole.PANEL, colors.surface3, RoundedCornerShape(26.px), source ?: LocalBackdropHaze.current).border(1.px, colors.line, RoundedCornerShape(26.px))
                    .padding(horizontal = 26.px, vertical = 18.px),
                verticalArrangement = Arrangement.spacedBy(12.px),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
                    Spinner(28f, color = colors.accent2)
                    BasicText(
                        lastLabel[0], modifier = Modifier.weight(1f),
                        style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx),
                    )
                    BasicText(stringResource(R.string.shell_progress_count, p.done, p.total), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx, fontFeatureSettings = "tnum"))
                }
                ProgressTrack(if (p.total == 0) 0f else p.done / p.total.toFloat(), Modifier.fillMaxWidth())
            }
        }
    }
}

/** The determinate progress bar: an 8 px pill on surface2, filled with the accent gradient up to [fraction] (0..1), easing between steps. */
@Composable
fun ProgressTrack(fraction: Float, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(500, easing = EaseOut), label = "progress")
    Box(modifier.height(8.px).clip(CircleShape).background(colors.surface2)) {
        Box(Modifier.fillMaxWidth(shown).fillMaxHeight().clip(CircleShape).background(Brush.horizontalGradient(listOf(colors.accent, colors.gradientEnd))))
    }
}

private const val SHOW_AFTER_MS = 700L

package com.limelight.shell.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import java.util.Locale

/** [seconds] as `m:ss`, or `h:mm:ss` from an hour on. */
internal fun videoTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = total / 60 % 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/**
 * One video of the viewer, as the dock and the keys see it: what the player reports and the commands of the controls. [started]: its
 * first picture is on screen, so the thumbnail gives way. [error] is the player's error code; the viewer then shows why instead of the
 * player. [loaded] is the buffered fraction, [volume] 0–100. Every video is a Steam trailer, played natively ([NativeVideoPlayer]).
 */
@Stable
internal abstract class OverviewVideoPlayer {
    var started by mutableStateOf(false)
        protected set
    var playing by mutableStateOf(false)
        protected set
    var muted by mutableStateOf(false)
        protected set
    var time by mutableFloatStateOf(0f)
        protected set
    var duration by mutableFloatStateOf(0f)
        protected set
    var loaded by mutableFloatStateOf(0f)
        protected set
    var volume by mutableIntStateOf(100)
        protected set
    var error by mutableStateOf<Int?>(null)
        protected set
    var ended by mutableStateOf(false)
        protected set

    /** The app is in front ([value]) or not; leaving it pauses the video, and it stays paused on return. */
    abstract fun setActive(value: Boolean)

    /** The viewer moved on or closed: the player lets go of everything it holds; no command works after. */
    abstract fun release()

    abstract fun togglePlay()

    abstract fun pause()

    abstract fun seekBy(seconds: Int)

    /** Jumps to [fraction] of the video (a tap on the progress track). */
    abstract fun seekTo(fraction: Float)

    abstract fun toggleMute()

    /** Sets the volume (0–100); any volume above 0 turns the sound on. */
    abstract fun changeVolume(value: Int)
}

/** Instead of a trailer the player cannot play (Steam could not deliver it): the thumbnail dimmed, why, and nothing to press. */
@Composable
internal fun VideoError(modifier: Modifier) {
    val text = TextStyle(color = Color.White, fontFamily = Figtree, fontSize = 22.tpx, textAlign = TextAlign.Center)
    Box(modifier.background(Color.Black.copy(alpha = .62f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 80.px),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.px),
        ) {
            Symbol(Symbols.WARNING, 56.tpx, Color.White)
            BasicText(
                stringResource(R.string.overview_video_unavailable),
                style = text.copy(fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 30.tpx),
            )
            BasicText(
                stringResource(R.string.overview_video_failed_steam),
                style = text.copy(color = Color.White.copy(alpha = .8f)),
            )
        }
    }
}

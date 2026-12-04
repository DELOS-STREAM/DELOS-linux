package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier

/**
 * A Steam trailer on DELOS for Linux. The shell has no video decoder on the desktop yet (Android plays it with Media3 ExoPlayer), so
 * it never starts: the viewer keeps the trailer's thumbnail and the controls change nothing.
 */
@Stable
internal class NativeVideoPlayer(val stream: String) : OverviewVideoPlayer() {
    override fun setActive(value: Boolean) = Unit
    override fun release() = Unit
    override fun togglePlay() = Unit
    override fun pause() = Unit
    override fun seekBy(seconds: Int) = Unit
    override fun seekTo(fraction: Float) = Unit
    override fun toggleMute() = Unit
    override fun changeVolume(value: Int) = Unit
}

/** The trailer's picture: nothing on DELOS for Linux, where [NativeVideoPlayer] never plays; leaving composition releases it, as on Android. */
@Composable
internal fun NativeVideoSurface(player: NativeVideoPlayer, @Suppress("UNUSED_PARAMETER") modifier: Modifier = Modifier) {
    DisposableEffect(player) { onDispose { player.release() } }
}

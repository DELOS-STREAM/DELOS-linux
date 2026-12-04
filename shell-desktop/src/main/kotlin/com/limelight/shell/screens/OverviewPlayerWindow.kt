package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.IntRect

/**
 * The YouTube player's page. DELOS for Linux has no web view in the shell (Android uses a WebView in a window of its own), so none is
 * ever made: [YouTubeVideoPlayer.web] stays null and its commands go nowhere.
 */
internal class PlayerWeb private constructor() {
    fun evaluateJavascript(@Suppress("UNUSED_PARAMETER") script: String, @Suppress("UNUSED_PARAMETER") resultCallback: ((String) -> Unit)?) = Unit
}

/**
 * The YouTube video's window: nothing on DELOS for Linux, which has no web view to play it in. The viewer's own tree keeps the
 * thumbnail and the overlay ([content] is what Android composes again over the video, so it is not shown twice here); leaving
 * composition releases the player, as on Android.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun OverviewPlayerWindow(
    player: YouTubeVideoPlayer,
    bounds: IntRect,
    pointerHidden: Boolean,
    onPointer: () -> Unit,
    pictureAlpha: () -> Float = { 1f },
    pictureOffset: () -> Float = { 0f },
    content: @Composable () -> Unit,
) {
    DisposableEffect(player) { onDispose { player.release() } }
}

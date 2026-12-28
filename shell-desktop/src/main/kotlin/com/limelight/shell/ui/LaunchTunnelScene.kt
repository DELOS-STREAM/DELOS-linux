package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import com.limelight.shell.platform.Context

/*
 * DELOS for Linux has one tunnel, the classic one as an SkSL shader ([HyperspaceTunnel]); Android's six are OpenGL ES 3
 * (app/.../ui/LaunchTunnelScene.android.kt). The choice is made here too, so that both keep the same record.
 */

@Suppress("UNUSED_PARAMETER")
internal fun prepareLaunchTunnel(context: Context) = Unit

internal fun restLaunchTunnel() = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LaunchTunnelScene(tunnel: LaunchTunnel, progress: () -> Float, opening: () -> Float, clock: () -> Float, colours: TunnelColours, ground: Brush, modifier: Modifier = Modifier) =
    HyperspaceTunnel(progress, opening, clock, colours, modifier)

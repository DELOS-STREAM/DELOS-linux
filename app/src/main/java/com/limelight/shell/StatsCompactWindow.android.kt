package com.limelight.shell

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.px
import java.util.function.Consumer

/**
 * Compose's in-window haze cannot sample the video SurfaceView. Blur only the rounded floating window. [alpha] is the pill's presence
 * (StatsPresence): the window, its blur and tint fade with it, so the blur never lies outside the pill while it grows or shrinks.
 */
@Composable
internal fun CompactStatsGlass(top: Boolean, alpha: () -> Float, fallback: @Composable () -> Unit, content: @Composable () -> Unit) {
    if (Build.VERSION.SDK_INT < 31 || isTvDevice(LocalContext.current)) {
        fallback()
    } else {
        CompactStatsBlurWindow(top, alpha, fallback, content)
    }
}

@RequiresApi(31)
@Composable
private fun CompactStatsBlurWindow(top: Boolean, alpha: () -> Float, fallback: @Composable () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(WindowManager::class.java) }
    var enabled by remember(manager) { mutableStateOf(manager?.isCrossWindowBlurEnabled == true) }
    DisposableEffect(manager) {
        val listener = Consumer<Boolean> { enabled = it }
        manager?.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        onDispose { manager?.removeCrossWindowBlurEnabledListener(listener) }
    }
    val stage = LocalStage.current
    val inset = StreamMenuLayout.STATS_EDGE_INSET
    val left = (inset + stage.safe.left).px
    val right = (inset + stage.safe.right).px
    val edge = (inset + if (top) stage.safe.top else stage.safe.bottom).px
    val width = stage.stageWidth.px - left - right
    if (!enabled || width.value <= 0f) {
        fallback()
        return
    }
    val density = LocalDensity.current
    val blur = with(density) { 20.px.roundToPx() }
    val offsetX = with(density) { left.roundToPx() }
    val offsetY = with(density) { edge.roundToPx() }
    val widthPx = with(density) { width.roundToPx() }
    val tint = LocalDelosColors.current.bg.copy(alpha = .72f).toArgb()
    val parent = rememberCompositionContext()
    val latest by rememberUpdatedState(content)
    // A plain translucent dialog window, like the volume dial's (VolumeHud): the platform blurs what lies under its own
    // rounded rectangle, including the stream's SurfaceView, and nothing else of the stream window
    val dialog = remember(context) {
        ComponentDialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(ComposeView(context).apply {
                isFocusable = false
                setParentCompositionContext(parent)
                setContent { Box(Modifier.width(width)) { latest() } }
            })
            val window = requireNotNull(window)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }
    val background = remember(tint) { GradientDrawable().apply { setColor(tint); cornerRadius = 10_000f } }
    DisposableEffect(dialog) {
        dialog.show()
        onDispose { dialog.dismiss() }
    }
    // Every frame of the pill's entrance and exit: only the window's alpha changes
    LaunchedEffect(dialog) {
        snapshotFlow { alpha().coerceIn(0f, 1f) }.collect { faded ->
            val window = dialog.window ?: return@collect
            if (window.attributes.alpha != faded) window.attributes = window.attributes.apply { this.alpha = faded }
        }
    }
    SideEffect {
        val window = dialog.window ?: return@SideEffect
        window.setBackgroundDrawable(background)
        window.attributes = window.attributes.apply {
            gravity = Gravity.LEFT or if (top) Gravity.TOP else Gravity.BOTTOM
            x = offsetX
            y = offsetY
            dimAmount = 0f
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            windowAnimations = 0
            this.alpha = alpha().coerceIn(0f, 1f)
        }
        window.setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setBackgroundBlurRadius(blur)
    }
}

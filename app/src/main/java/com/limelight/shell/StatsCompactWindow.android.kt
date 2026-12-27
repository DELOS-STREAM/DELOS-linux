package com.limelight.shell

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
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
import kotlin.math.roundToInt
import java.util.function.Consumer

/**
 * Compose's in-window haze cannot sample the video SurfaceView. Blur only the notch's own floating window. [alpha] is the notch's
 * presence (StatsPresence): the window, its blur and tint fade with it, so the blur never lies outside the notch while it grows or shrinks.
 * Beside the controls of DELOS Geranos the window stands at [place] and shows there as far as [placed] ([StatsPlacing]).
 */
@Composable
internal fun CompactStatsGlass(alpha: () -> Float, place: StatsPlace? = null, placed: () -> Float = { 1f }, fallback: @Composable () -> Unit, content: @Composable () -> Unit) {
    if (Build.VERSION.SDK_INT < 31 || isTvDevice(LocalContext.current)) {
        fallback()
    } else {
        CompactStatsBlurWindow(alpha, place, placed, fallback, content)
    }
}

@RequiresApi(31)
@Composable
private fun CompactStatsBlurWindow(alpha: () -> Float, place: StatsPlace?, placed: () -> Float, fallback: @Composable () -> Unit,
                                   content: @Composable () -> Unit) {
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
    val left = (place?.box?.left ?: (inset + stage.safe.left)).px
    val right = (inset + stage.safe.right).px
    // The window blur rounds all four corners alike (the decor reads one corner radius from its background), so the window reaches
    // [overhang] above the notch's top, off the screen: its round top corners are cut by the screen's edge and only the bottom ones show
    // (the notch's bottom corner radius: half its height for one line, CompactStatsFit.radius for two). Away from the edge it shows all four
    val fit = place?.fit ?: rememberCompactStatsFit()
    val hangs = place?.hangs != false
    val overhang = if (hangs) fit.radius.px else 0.px
    val width = place?.let { (it.box.right - it.box.left).px } ?: (stage.stageWidth.px - left - right)
    if (!enabled || width.value <= 0f) {
        fallback()
        return
    }
    val density = LocalDensity.current
    val blur = with(density) { StreamMenuLayout.STATS_COMPACT_BLUR.px.roundToPx() }
    val offsetX = with(density) { left.roundToPx() }
    val offsetY = with(density) { ((place?.box?.top ?: stage.safe.top).px - overhang).roundToPx() }
    val radius = with(density) { fit.radius.px.toPx() }
    val widthPx = with(density) { width.roundToPx() }
    val tint = LocalDelosColors.current.bg.copy(alpha = .72f).toArgb()
    val parent = rememberCompositionContext()
    val latest by rememberUpdatedState(content)
    val latestWidth by rememberUpdatedState(width)
    val latestOverhang by rememberUpdatedState(overhang)
    // A plain translucent dialog window, like the volume dial's (VolumeHud): the platform blurs what lies under its own
    // rounded rectangle, including the stream's SurfaceView, and nothing else of the stream window
    val dialog = remember(context) {
        ComponentDialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(ComposeView(context).apply {
                isFocusable = false
                setParentCompositionContext(parent)
                setContent { Box(Modifier.width(latestWidth).padding(top = latestOverhang)) { latest() } }
            })
            val window = requireNotNull(window)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // Touchable only within the notch, for swiping its row (owner, 2026-12-10); touches outside go on to the stream
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
    }
    val background = remember(tint, radius) { GradientDrawable().apply { setColor(tint); cornerRadius = radius } }
    DisposableEffect(dialog) {
        dialog.show()
        onDispose { dialog.dismiss() }
    }
    // Every frame of the notch's entrance and exit: the window slides down out of the top edge (its height above its place, at most
    // its place: no overshoot off the edge) and is shown only while any of it is in; away from the edge it fades
    val slide = with(density) { fit.height.px.toPx() }
    val placeY by rememberUpdatedState { shown: Float -> if (hangs) offsetY - ((1f - shown.coerceIn(0f, 1f)) * slide).roundToInt() else offsetY }
    val opacity by rememberUpdatedState { shown: Float -> (if (!hangs) shown.coerceIn(0f, 1f) else if (shown > 0f) 1f else 0f) * placed() }
    LaunchedEffect(dialog) {
        snapshotFlow { placeY(alpha()) to opacity(alpha()) }.collect { (y, visible) ->
            val window = dialog.window ?: return@collect
            if (window.attributes.y != y || window.attributes.alpha != visible) {
                window.attributes = window.attributes.apply { this.y = y; this.alpha = visible }
            }
        }
    }
    SideEffect {
        val window = dialog.window ?: return@SideEffect
        window.setBackgroundDrawable(background)
        // Beside the controls of DELOS Geranos every finger is theirs: a swipe over the readings turns the camera
        window.setFlags(if (place != null) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        window.attributes = window.attributes.apply {
            gravity = Gravity.LEFT or Gravity.TOP
            x = offsetX
            y = placeY(alpha())
            dimAmount = 0f
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            windowAnimations = 0
            this.alpha = opacity(alpha())
        }
        window.setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setBackgroundBlurRadius(blur)
    }
}

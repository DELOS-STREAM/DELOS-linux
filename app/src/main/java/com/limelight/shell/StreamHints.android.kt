package com.limelight.shell

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.limelight.DelosStreamActivity
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.FirstUseHintStore
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.FirstUseHintCard
import com.limelight.shell.ui.FirstUseHintLayer
import com.limelight.shell.ui.FirstUseHints
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.HintKeyStep
import com.limelight.shell.ui.HintKind
import com.limelight.shell.ui.HintPlace
import com.limelight.shell.ui.HintScrim
import com.limelight.shell.ui.HintSize
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.liveBlurAllowed
import com.limelight.shell.ui.systemAccentHue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The stream's first-use hints (owner, 2026-12-16): a second after the first picture, how the input in hand opens the stream menu
 * (bottom centre) and, on a PlayStation stream, its PS, touchpad and Create buttons (top start). Each stays until its feature is used
 * (the stream menu opened) or it is closed: B, Esc, or the system's Back where Back is not what it teaches, which then never reaches the
 * game ([onKey]). Each is its own small window whose background blurs the stream under it (Compose cannot blur the video SurfaceView,
 * as for the compact statistics); without cross-window blur (before Android 12, a TV, Battery Saver, turned off) the opaque plate.
 */
internal class StreamHints(private val game: DelosStreamActivity) {
    private val store = FirstUseHintStore(game)
    private val shown = mutableStateListOf<Pair<HintKind, HintContent>>()
    private var detach: (() -> Unit)? = null

    /** The stream connected: once its first picture shows, and a second later, the hints that are due appear. */
    fun streamStarted() {
        game.lifecycleScope.launch {
            while (!game.firstPictureShown()) {
                if (game.isFinishing) return@launch
                delay(100)
            }
            delay(1000)
            if (!game.isFinishing && !game.isStreamMenuOpen()) show()
        }
    }

    private fun show() {
        val input = currentTutorialInput()
        val device = tutorialDevice(game, ProfileStore.currentSettings(game), ControllerGlyphs.family)
        val res = game.resources
        val due = buildList {
            if (store.shows(HintKind.STREAM)) streamHint(res, input, device)?.let { add(HintKind.STREAM to it) }
            if (game.conn is com.limelight.ps.PsConnection && store.shows(HintKind.PLAYSTATION)) playStationHint(res, input, device)?.let { add(HintKind.PLAYSTATION to it) }
        }
        if (due.isEmpty()) return
        due.forEach { store.shown(it.first) }
        shown.addAll(due)
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        val colors = if (game.conn is com.limelight.ps.PsConnection) com.limelight.shell.ps.playStationColors() else delosColors(appearance, systemAccentHue(game))
        detach = addStreamOverlay(game) {
            CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion) {
                Stage(appearance.stageSize) { Hints() }
            }
        }
    }

    /** [kind] ended: its feature was used, or it was closed. */
    private fun finish(kind: HintKind) {
        if (shown.removeAll { it.first == kind }) store.finish(kind)
        if (shown.isEmpty()) {
            detach?.invoke()
            detach = null
        }
    }

    /** The stream menu opened: the first stream's hint has done its job. */
    fun menuOpened() = finish(HintKind.STREAM)

    /** A key of the stream: B (and Back where it is not the hint's lesson) closes the newest hint and goes no further. */
    fun onKey(event: KeyEvent): Boolean {
        val (kind, content) = shown.lastOrNull() ?: return false
        return when (FirstUseHints.key(event.keyCode, event.flags, content.backIsAction)) {
            HintKeyStep.CLOSE -> {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) finish(kind)
                true
            }
            HintKeyStep.ACT, HintKeyStep.PASS -> false
        }
    }

    @Composable
    private fun Hints() {
        val live = Build.VERSION.SDK_INT >= 31 && !isTvDevice(game) && !LocalReducedMotion.current && liveBlurAllowed(game)
        // One scrim under every hint, in the stream's overlay: the hint windows of their own draw none (owner, 2026-12-18: the stream is
        // dimmed as the shell is)
        HintScrim(shown.isNotEmpty())
        for ((kind, content) in shown) {
            val place = if (kind == HintKind.PLAYSTATION) HintPlace.TopStart else HintPlace.Bottom
            if (live) HintWindow(kind, content, place) { finish(kind) }
            else Box(Modifier.fillMaxSize()) { FirstUseHintLayer(kind, content, place, null, ScreenHeader.EDGE, ScreenFooter.EDGE, dim = 0f) { finish(kind) } }
        }
    }

    /**
     * The hint in a window of its own size, placed by [place] in the stream's content area; the platform blurs what lies under the
     * window's rounded background (the stream's picture) and nothing else. Where cross-window blur is off, the plate in the stream window.
     */
    @RequiresApi(31)
    @Composable
    private fun HintWindow(kind: HintKind, content: HintContent, place: HintPlace, onClose: () -> Unit) {
        val manager = remember { game.getSystemService(WindowManager::class.java) }
        var enabled by remember { mutableStateOf(manager?.isCrossWindowBlurEnabled == true) }
        DisposableEffect(manager) {
            val listener = java.util.function.Consumer<Boolean> { enabled = it }
            manager?.addCrossWindowBlurEnabledListener(game.mainExecutor, listener)
            onDispose { manager?.removeCrossWindowBlurEnabledListener(listener) }
        }
        if (!enabled) {
            Box(Modifier.fillMaxSize()) { FirstUseHintLayer(kind, content, place, null, ScreenHeader.EDGE, ScreenFooter.EDGE, dim = 0f, onClose = onClose) }
            return
        }
        val stage = LocalStage.current
        val density = LocalDensity.current
        val k = stage.dpPerPx * density.density
        val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.EDGE)
        val tint = LocalDelosColors.current.bg.copy(alpha = .2f).toArgb()
        var height by remember { mutableStateOf(0) }
        val radius = if (content.card) 34f * k else height / 2f
        val parent = rememberCompositionContext()
        val latest by rememberUpdatedState(content)
        val close by rememberUpdatedState(onClose)
        val dialog = remember {
            ComponentDialog(game, android.R.style.Theme_Translucent_NoTitleBar).apply {
                setContentView(ComposeView(game).apply {
                    isFocusable = false
                    setParentCompositionContext(parent)
                    setContent {
                        Box(Modifier.onSizeChanged { height = it.height }) { FirstUseHintCard(latest, null, { close() }, translucent = true) }
                    }
                })
                val window = requireNotNull(window)
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                // Touchable only within the hint (its Close chip); the keys stay the stream's, which hands B to [onKey]
                window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            }
        }
        DisposableEffect(dialog) {
            dialog.show()
            onDispose { dialog.dismiss() }
        }
        val background = remember(tint, radius) { GradientDrawable().apply { setColor(tint); cornerRadius = radius } }
        SideEffect {
            val window = dialog.window ?: return@SideEffect
            window.setBackgroundDrawable(background)
            window.attributes = window.attributes.apply {
                when (place) {
                    HintPlace.TopStart -> {
                        gravity = Gravity.LEFT or Gravity.TOP
                        x = ((HintSize.SIDE + stage.safe.left) * k).roundToInt()
                        y = (area.top * k).roundToInt()
                    }
                    else -> {
                        gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
                        x = 0
                        y = (area.bottom * k).roundToInt()
                    }
                }
                dimAmount = 0f
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                windowAnimations = 0
            }
            window.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            window.setBackgroundBlurRadius((HintSize.BLUR * k).roundToInt())
        }
    }
}

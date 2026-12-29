package com.limelight.shell

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.unit.IntSize
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.limelight.DelosStreamActivity
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.FirstUseHintStore
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.FirstUseHintCard
import com.limelight.shell.ui.FirstUseHintLayer
import com.limelight.shell.ui.FirstUseHints
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.HintKeyStep
import com.limelight.shell.ui.HintKind
import com.limelight.shell.ui.HintLayout
import com.limelight.shell.ui.HintPlace
import com.limelight.shell.ui.HintScrim
import com.limelight.shell.ui.HintSize
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.contentArea
import com.limelight.console.ConsoleConnection
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.px
import com.limelight.shell.ui.liveBlurAllowed
import com.limelight.shell.ui.systemAccentHue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The stream's first-use hints (owner, 2026-12-16): a second after the first picture, how the input in hand opens the stream menu
 * (bottom centre, where the menu opens) and, on a PlayStation stream, its PS, touchpad and Create buttons (centred: they are on the
 * controller, nothing on the screen; owner, 2026-12-19). Each stays until its feature is used (the stream menu opened) or it is closed:
 * B, Esc, or the system's Back where Back is not what it teaches, which then never reaches the game ([onKey]). Each is its own small
 * window whose background blurs the stream under it (Compose cannot blur the video SurfaceView, as for the compact statistics); without
 * cross-window blur (before Android 12, a TV, Battery Saver, turned off) the opaque plate ([StreamHintLayer]).
 */
internal class StreamHints(private val game: DelosStreamActivity) {
    private val store = FirstUseHintStore(game)
    private val shown = mutableStateListOf<Pair<HintKind, HintContent>>()
    private var detach: (() -> Unit)? = null

    val open: Boolean get() = shown.isNotEmpty()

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
            // On a console the Back key of a handheld is the console's own button, so the hint does not name it for the menu
            val side = game.intent.streamSide()
            val xbox = side == PlatformSide.XBOX
            val shown = if (side == PlatformSide.PC) device else device.copy(windowsBack = true)
            if (store.shows(HintKind.STREAM)) add(HintKind.STREAM to streamHint(res, input, shown))
            if (game.conn is com.limelight.ps.PsConnection && store.shows(HintKind.PLAYSTATION)) playStationHint(res, input, device)?.let { add(HintKind.PLAYSTATION to it) }
            if (xbox && store.shows(HintKind.XBOX)) xboxHint(res, input, device)?.let { add(HintKind.XBOX to it) }
        }
        present(due)
    }

    /** Shows [due] (kinds with their texts), in the stream's overlay that the first of them brings. */
    private fun present(due: List<Pair<HintKind, HintContent>>) {
        if (due.isEmpty()) return
        due.forEach { store.shown(it.first) }
        shown.addAll(due)
        if (detach != null) return
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        val colors = overVideoColors(appearance, systemAccentHue(game), game.intent.streamSide())
        detach = addStreamOverlay(game) {
            CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion) {
                Stage(appearance.stageSize) { StreamHintLayer(game, shown) { finish(it) } }
            }
        }
    }

    /** [kind] ended: its feature was used, or it was closed. The overlay goes once the last hint and the scrim have faded out (M1). */
    private fun finish(kind: HintKind) {
        if (shown.removeAll { it.first == kind }) store.finish(kind)
        val last = detach.takeIf { shown.isEmpty() } ?: return
        game.lifecycleScope.launch {
            delay(Motion.EXIT.toLong())
            if (shown.isEmpty() && detach === last) {
                last()
                detach = null
            }
        }
    }

    /** The stream menu opened: the first stream's hint has done its job; the Guide hint waits until the menu closes again. */
    fun menuOpened() {
        finish(HintKind.STREAM)
        if (shown.removeAll { it.first == HintKind.GUIDE } && shown.isEmpty()) detach?.let { it(); detach = null }
    }

    /**
     * The stream menu closed: once its tour is done (owner, 2026-12-22), the game gets the Guide hint, how the input in hand sends Guide to
     * the PC ([guideHint]), a moment later unless the stream is ending (Disconnect, Quit) or the menu is open again. A PlayStation stream's
     * own buttons hint names the PS button instead.
     */
    fun menuClosed() {
        if (game.conn is ConsoleConnection || !store.done(HintKind.STREAM_MENU) || !store.shows(HintKind.GUIDE)) return
        game.lifecycleScope.launch {
            delay(GUIDE_DELAY_MS)
            if (game.isFinishing || game.isStreamMenuOpen() || shown.any { it.first == HintKind.GUIDE }) return@launch
            val content = guideHint(game.resources, guideInput(), tutorialDevice(game, ProfileStore.currentSettings(game), ControllerGlyphs.family))
                ?: return@launch
            present(listOf(HintKind.GUIDE to content))
        }
    }

    /** A key of the stream: B (and Back where it is not the hint's lesson) closes the newest hint and goes no further. */
    fun onKey(event: KeyEvent): Boolean {
        val (kind, content) = shown.lastOrNull() ?: return false
        // Guide itself (or the held Back the Guide hint teaches) goes to the PC and ends the Guide hint
        if (kind == HintKind.GUIDE && event.keyCode == ShellKeys.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_UP) finish(kind)
            return false
        }
        // The Back that some controllers send for Select is Select: with Start it does what the hint teaches
        val key = if (game.controllerButton(event) == ShellKeys.KEYCODE_BUTTON_SELECT) ShellKeys.KEYCODE_BUTTON_SELECT else event.keyCode
        return when (FirstUseHints.key(key, event.flags, content.backIsAction)) {
            HintKeyStep.CLOSE -> {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) finish(kind)
                true
            }
            HintKeyStep.ACT -> {
                if (kind == HintKind.GUIDE && event.action == KeyEvent.ACTION_UP) finish(kind)
                false
            }
            HintKeyStep.PASS -> false
        }
    }

    private companion object {
        /** How long the game is back before the Guide hint shows: a closing Disconnect or Quit has begun ending the stream by then. */
        const val GUIDE_DELAY_MS = 700L
    }
}

/** Where a stream's hint of [kind] stands: the stream menu's at the bottom, the PlayStation buttons' centred ([HintPlace.Center]). */
private fun streamPlace(kind: HintKind): HintPlace = if (kind == HintKind.PLAYSTATION) HintPlace.Center() else HintPlace.Bottom

/**
 * The stream's hints [shown] over the picture of [activity] (the stream; the `hint` preview), under one scrim. A centred hint shown with
 * the bottom one stands in the room above it ([HintPlace.Center.below]), taken once, when both appear: it stays where it is when the
 * bottom one goes (no jump). [onClose]: a hint's Close chip was pressed.
 */
@Composable
internal fun StreamHintLayer(activity: ComponentActivity, shown: List<Pair<HintKind, HintContent>>, onClose: (HintKind) -> Unit) {
    val live = Build.VERSION.SDK_INT >= 31 && !isTvDevice(activity) && !LocalReducedMotion.current && liveBlurAllowed(activity)
    // One scrim under every hint, in the stream's overlay: the hint windows of their own draw none (owner, 2026-12-18: the stream is
    // dimmed as the shell is)
    HintScrim(shown.isNotEmpty())
    // The bottom hint's height (stage px) once laid out, and the room a centred hint leaves under it, taken once
    var bottomHeight by remember { mutableStateOf<Float?>(null) }
    val below = remember { arrayOfNulls<Float>(1) }
    if (below[0] == null) below[0] = HintLayout.stackBelow(shown.any { streamPlace(it.first) == HintPlace.Bottom }, bottomHeight)
    for ((kind, content) in shown) key(kind) {
        val place = streamPlace(kind).let { if (it is HintPlace.Center) below[0]?.let(HintPlace::Center) else it }
        // A centred hint waits for the bottom one's height (a frame), so it appears where it stays
        if (place != null) {
            val onHeight: (Float) -> Unit = { if (place == HintPlace.Bottom) bottomHeight = it }
            if (live) HintWindow(activity, kind, content, place, onHeight) { onClose(kind) }
            else Box(Modifier.fillMaxSize()) {
                FirstUseHintLayer(kind, content, place, null, ScreenHeader.EDGE, ScreenFooter.EDGE, dim = 0f, onPlaced = { onHeight(it.height) }) { onClose(kind) }
            }
        }
    }
}

/**
 * The hint in a window of its own size, placed by [place] in the stream's content area ([HintLayout.place], as the plate's
 * [FirstUseHintLayer]); the platform blurs what lies under the window's background (the stream's picture), cut to the card's capsule
 * (half its height round at each end), and nothing else. It is a bubble (M1, Motion "Bubble"): the window grows out of its centre from
 * [Motion.BUBBLE_FROM] on the bubble spring and fades in, its blur with it, and shrinks and fades out as it goes. [onHeight]: its height
 * (stage px). Where cross-window blur is off, the plate in the stream window.
 */
@RequiresApi(31)
@Composable
private fun HintWindow(activity: ComponentActivity, kind: HintKind, content: HintContent, place: HintPlace, onHeight: (Float) -> Unit, onClose: () -> Unit) {
    val manager = remember { activity.getSystemService(WindowManager::class.java) }
    var enabled by remember { mutableStateOf(manager?.isCrossWindowBlurEnabled == true) }
    DisposableEffect(manager) {
        val listener = java.util.function.Consumer<Boolean> { enabled = it }
        manager?.addCrossWindowBlurEnabledListener(activity.mainExecutor, listener)
        onDispose { manager?.removeCrossWindowBlurEnabledListener(listener) }
    }
    if (!enabled) {
        Box(Modifier.fillMaxSize()) {
            FirstUseHintLayer(kind, content, place, null, ScreenHeader.EDGE, ScreenFooter.EDGE, dim = 0f, onPlaced = { onHeight(it.height) }, onClose = onClose)
        }
        return
    }
    val stage = LocalStage.current
    val density = LocalDensity.current
    val k = stage.dpPerPx * density.density
    val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.EDGE)
    val tint = LocalDelosColors.current.bg.copy(alpha = .2f).toArgb()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val radius = size.height / 2f
    val blur = (HintSize.BLUR * k).roundToInt()
    val parent = rememberCompositionContext()
    val latest by rememberUpdatedState(content)
    val close by rememberUpdatedState(onClose)
    val height by rememberUpdatedState(onHeight)
    val maxWidth by rememberUpdatedState(HintLayout.width(place, stage.stageWidth, stage.safe.left, stage.safe.right))
    val dialog = remember {
        ComponentDialog(activity, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(ComposeView(activity).apply {
                isFocusable = false
                setParentCompositionContext(parent)
                setContent {
                    // The card at its own size, at most its place's width, whatever the window's width is now: a window that wraps its
                    // content is first laid out at the platform's preferred dialog width (320 dp), which wrapped the card's text far
                    // narrower than the card (2026-12-19, the Odin); the window then takes the card's measured size
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).widthIn(max = maxWidth.px).onSizeChanged { size = it; height(it.height / k) }) {
                        FirstUseHintCard(latest, null, { close() }, translucent = true)
                    }
                }
            })
            val window = requireNotNull(window)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // Touchable only within the hint (its Close chip); the keys stay the stream's, which hands B to [StreamHints.onKey]
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            // Unseen until it is laid out where it stands; then it bubbles in
            window.decorView.alpha = 0f
            window.decorView.scaleX = Motion.BUBBLE_FROM
            window.decorView.scaleY = Motion.BUBBLE_FROM
        }
    }
    DisposableEffect(dialog) {
        dialog.show()
        onDispose {
            val window = dialog.window
            if (window == null || activity.isFinishing || activity.isDestroyed) dialog.dismiss()
            else window.decorView.animate().scaleX(Motion.BUBBLE_OUT_TO).scaleY(Motion.BUBBLE_OUT_TO).alpha(0f)
                .setDuration(Motion.BUBBLE_OUT.toLong()).setInterpolator(PathInterpolator(.5f, 0f, .75f, 0f))
                .setUpdateListener { window.setBackgroundBlurRadius((blur * window.decorView.alpha).roundToInt()) }
                .withEndAction { dialog.dismiss() }.start()
        }
    }
    // The bubble's entrance once it stands where it goes: the scale on the bubble spring, the alpha and the blur together
    val placed = size.height > 0
    LaunchedEffect(placed) {
        if (!placed) return@LaunchedEffect
        val window = dialog.window ?: return@LaunchedEffect
        val decor = window.decorView
        launch { Animatable(Motion.BUBBLE_FROM).animateTo(1f, spring(Motion.BUBBLE_DAMPING, Motion.BUBBLE_STIFFNESS)) { decor.scaleX = value; decor.scaleY = value } }
        Animatable(0f).animateTo(1f, tween(Motion.BUBBLE_ALPHA_IN, easing = Motion.Ease)) {
            decor.alpha = value
            window.setBackgroundBlurRadius((blur * value).roundToInt())
        }
    }
    val background = remember(tint, radius) { GradientDrawable().apply { setColor(tint); cornerRadius = radius } }
    SideEffect {
        val window = dialog.window ?: return@SideEffect
        window.setBackgroundDrawable(background)
        val box = HintLayout.place(place, stage.stageWidth, area.top, stage.stageHeight - area.bottom, stage.safe.left, stage.safe.right,
            size.width / k, size.height / k, null)
        window.attributes = window.attributes.apply {
            gravity = Gravity.LEFT or Gravity.TOP
            x = (box.left * k).roundToInt()
            y = (box.top * k).roundToInt()
            dimAmount = 0f
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            windowAnimations = 0
        }
        // The card's measured size (never the platform's wrap, see the content)
        if (placed) window.setLayout(size.width, size.height)
        else {
            window.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            window.setBackgroundBlurRadius(0)
        }
    }
}

package com.limelight.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.limelight.binding.audio.VolumeController
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.Looper
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.side.streamSide
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.VolumeDial
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.inPalette
import com.limelight.shell.ui.px
import kotlinx.coroutines.launch
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The volume dial of DELOS for Linux (Android: VolumeHud.android.kt): the volume keys DELOS's window gets show the same
 * display-only [VolumeDial] and change the system's output volume ([VolumeController]), in the shell and in a stream, its menu
 * and its exit. Android shows it in a small window of its own above the activity and its dialogs. The desktop has one window, so
 * the dial is drawn above everything in it: the shell's host draws [Content] above the shell, and a stream's dial ([attach]) is
 * the top overlay of its [StreamSession], so the HDR stream window shows it too. The host gives it every key first ([dispatch]),
 * before the stream, its menu and the shell, as Android's windows hand it their keys first.
 *
 * The desktop has no compositor blur of what lies behind the dial (Android 12+: 8 stage px): Compose cannot sample the stream's
 * video layer or what is behind the window, so the glass is the translucent gradient alone.
 */
class VolumeHud(
    private val appearance: () -> Appearance,
    /** Whose palette the dial wears: the start screen's side or the stream's. */
    private val side: () -> PlatformSide = { ShellSide.active.value },
) {
    private val volume = VolumeController.get()
    private val main = Handler(Looper.getMainLooper())

    /** The dial on screen, from a key that showed it until it has faded out; a new one starts its ring at the level before that key. */
    private class Shown(val initial: Float) {
        var visible by mutableStateOf(true)
    }

    private var shown by mutableStateOf<Shown?>(null)
    private val hideLater = Runnable { shown?.visible = false }

    /** The overlay of a stream's dial ([attach]). */
    private var remove: (() -> Unit)? = null

    /** A volume key changes the volume and shows the dial; returns whether it was one the dial took (both edges). UI thread. */
    fun handle(event: KeyEvent): Boolean {
        if (event.keyCode != ShellKeys.KEYCODE_VOLUME_UP && event.keyCode != ShellKeys.KEYCODE_VOLUME_DOWN &&
            event.keyCode != ShellKeys.KEYCODE_VOLUME_MUTE) return false
        val press = volume.state.value.press
        if (!volume.key(event)) return false
        if (volume.state.value.press != press) show()
        return true
    }

    private fun show() {
        main.removeCallbacks(hideLater)
        val current = shown
        if (current == null) shown = Shown(volume.state.value.previousLevel) else current.visible = true
        main.postDelayed(hideLater, HIDE_MS)
    }

    /** Takes the dial off at once (Android: the window's pause and stop). */
    fun dismiss() {
        main.removeCallbacks(hideLater)
        shown = null
    }

    /** The dial while it shows: the host draws it over the whole window, above everything else; it takes no input. */
    @Composable
    fun Content() {
        val dial = shown ?: return
        val look = appearance()
        val reduced = look.reducedMotion
        val alpha = remember(dial) { Animatable(if (reduced) 1f else 0f) }
        val rise = remember(dial) { Animatable(if (reduced) 0f else RISE) }
        LaunchedEffect(dial, dial.visible) {
            if (dial.visible) {
                if (reduced) {
                    alpha.snapTo(1f)
                    rise.snapTo(0f)
                } else {
                    launch { rise.animateTo(0f, tween(Motion.ENTER, easing = EASE_OUT)) }
                    alpha.animateTo(1f, tween(Motion.FADE, easing = EASE_OUT))
                }
            } else {
                if (!appearance().reducedMotion) {
                    launch { rise.animateTo(RISE, tween(Motion.EXIT, easing = EASE_IN)) }
                    alpha.animateTo(0f, tween(Motion.EXIT, easing = EASE_IN))
                }
                if (shown === dial) shown = null
            }
        }
        val state by volume.state.collectAsState()
        // Recomposes on a switch of the shell's side while the dial shows; the supplier says which palette applies
        ShellSide.active.collectAsState().value
        // The player's palette; a console's side brings its own colours (VolumeDial)
        val palette = remember(look) { overVideoColors(look, null, PlatformSide.PC) }
        // The window's glass: VolumeDial's gradient, top-left to bottom-right (Android: the dialog window's GradientDrawable)
        var glass by remember(dial) { mutableStateOf(palette.inPalette(Color(GLASS_TOP)).toArgb() to palette.inPalette(Color(GLASS_BOTTOM)).toArgb()) }
        Stage(look.stageSize) {
            val stage = LocalStage.current
            // Android: centred 80 % down, clear of the cutout and of the hints' 124 + 92 stage px at the bottom
            val centreY = min(stage.stageHeight * .8f, stage.stageHeight - stage.safe.bottom - (124 + 92))
            val x = (stage.stageWidth - SIDE) / 2
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                Box(Modifier
                    .offset { IntOffset((x * stage.dpPerPx).dp.roundToPx(), ((centreY - SIDE / 2 + rise.value) * stage.dpPerPx).dp.roundToPx()) }
                    .size(SIDE.px)
                    .graphicsLayer { this.alpha = alpha.value }
                    .shadow(50.px, CircleShape, clip = false, ambientColor = SHADOW, spotColor = SHADOW)
                    .drawBehind { drawCircle(Brush.linearGradient(listOf(Color(glass.first), Color(glass.second)))) }) {
                    VolumeDial(state.level, dial.initial, state.route, side(), palette) { top, bottom -> glass = top to bottom }
                }
            }
        }
    }

    companion object {
        /** The dial's side, stage px. */
        private const val SIDE = 248f

        /** How far the dial rises as it comes and sinks as it goes, stage px. */
        private const val RISE = 16f

        /** The dial hides this long after the last key-down. */
        private const val HIDE_MS = 1500L
        private val EASE_OUT = CubicBezierEasing(.16f, 1f, .3f, 1f)
        private val EASE_IN = CubicBezierEasing(.5f, 0f, .75f, 0f)
        private val SHADOW = Color(0x55000000)

        /** VolumeDial's glass before its first frame says it, in the DELOS palette (turned into the chosen one). */
        private const val GLASS_TOP = 0xB81E2A3F.toInt()
        private const val GLASS_BOTTOM = 0xB80A111D.toInt()

        /** The dial of each window that has one (the shell's app, a stream); UI thread. */
        private val hosts = WeakHashMap<Context, VolumeHud>()

        /** The shell's dial (ShellActivity's): its host draws [Content] above the shell and hands it the window's keys ([dispatch]). */
        @JvmStatic
        fun attach(activity: Context, appearance: () -> Appearance): VolumeHud = VolumeHud(appearance).also { hosts[activity] = it }

        /**
         * A stream's dial (DelosStreamActivity's VolumeHud.attach): the top overlay of [game] until [detach], in the PlayStation
         * palette for a console's stream.
         */
        @JvmStatic
        fun attach(game: StreamSession): VolumeHud {
            val store = AppearanceStore { ProfileStore.currentSettings(game) }
            val hud = VolumeHud({ store.appearance.value }, { game.intent.streamSide() })
            hud.remove = game.addOverlay(StreamSession.Z_VOLUME) { hud.Content() }
            hosts[game] = hud
            return hud
        }

        /** [activity]'s window goes (the stream ends, the shell closes): its dial goes with it. */
        @JvmStatic
        fun detach(activity: Context) {
            val hud = hosts.remove(activity) ?: return
            hud.dismiss()
            hud.remove?.invoke()
        }

        /** Every key of the window comes here first, for the one that has the window ([activity]: a running stream, else the shell). */
        @JvmStatic
        fun dispatch(activity: Context, event: KeyEvent): Boolean = hosts[activity]?.handle(event) ?: false
    }
}

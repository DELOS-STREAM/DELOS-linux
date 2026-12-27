package com.limelight.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.binding.video.AmbientSettings
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.EntranceScope
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.GlyphAlternatives
import com.limelight.shell.ui.GlyphTextView
import com.limelight.shell.ui.Heading
import com.limelight.shell.ui.HintBox
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.HintSize
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.px
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/*
 * A stream that takes input only (the hosts' Remote Input, com.limelight.nvstream.http.NvApp.isInputOnly; docs/gui/START_AND_HOME.md,
 * "Remote Input"): what of a stream it leaves out, and what it shows in place of the picture that never comes.
 */

/** Turns off, for this stream only, everything that works on a picture or measures it, so none of it warns, runs or switches the display. */
fun withoutPicture(config: PreferenceConfiguration) {
    config.enableHdr = false
    config.videoFormat = PreferenceConfiguration.FormatOption.AUTO
    config.enablePerfOverlay = false
    config.upscalerEnabled = false
    config.frameGenMultiplier = 1
    config.ambient = AmbientSettings()
}

/**
 * The loader's wait, once the stream runs, for the first picture on the screen: at most [boundMs], so a decoder that never reports one
 * does not leave the tunnel up for ever. An input-only stream has none to wait for.
 */
internal suspend fun awaitFirstPicture(inputOnly: Boolean, boundMs: Long, finishing: () -> Boolean, shown: () -> Boolean) {
    if (inputOnly) return
    withTimeoutOrNull(boundMs) { while (!finishing() && !shown()) delay(16) }
}

/** Where the message of an input-only stream may stand (stage px, pure). */
internal object InputOnlyFit {
    private val WIDTHS = floatArrayOf(1000f, 860f, 720f, 600f, 500f, 420f)

    /**
     * The free boxes for the message, the widest first: centred across [area] and holding its middle, [FocusSpacing.AIR] clear of the
     * on-screen [controls], which never give way (rule L19).
     */
    fun boxes(area: HintBox, controls: List<HintBox>): List<HintBox> {
        val x = (area.left + area.right) / 2f
        val middle = (area.top + area.bottom) / 2f
        return WIDTHS.map { minOf(it, area.width) }.distinct().mapNotNull { width ->
            var top = area.top
            var bottom = area.bottom
            for (c in controls) {
                if (c.right + FocusSpacing.AIR <= x - width / 2f || c.left - FocusSpacing.AIR >= x + width / 2f) continue
                if ((c.top + c.bottom) / 2f < middle) top = maxOf(top, c.bottom + FocusSpacing.AIR)
                else bottom = minOf(bottom, c.top - FocusSpacing.AIR)
            }
            HintBox(x - width / 2f, top, x + width / 2f, bottom).takeIf { bottom > top }
        }
    }
}

/**
 * What an input-only stream shows in place of the picture: what this is and how the stream menu opens ([menuHint], the first stream's
 * hint for the input in hand). It stands between the on-screen [controls] and goes while they leave no room for it, or while it is not
 * [shown] (the stream menu is open). It takes no touch and no focus.
 */
@Composable
internal fun InputOnlyMessage(shown: Boolean, controls: List<HintBox>, menuHint: HintContent?) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = shown
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedVisibility(
            visible,
            // The elements enter one after the other (EntranceScope); a TV has no staggered entrance, the message fades in whole there
            enter = if (TvLook.on) fadeIn(tween(Motion.FADE, easing = Motion.Ease)) else EnterTransition.None,
            exit = fadeOut(tween(Motion.EXIT, easing = Motion.In)),
        ) {
            val stage = LocalStage.current
            val content = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.EDGE)
            val area = HintBox(HintSize.SIDE + stage.safe.left, content.top, stage.stageWidth - HintSize.SIDE - stage.safe.right, stage.stageHeight - content.bottom)
            val boxes = remember(area, controls) { InputOnlyFit.boxes(area, controls) }
            val k = stage.dpPerPx * LocalDensity.current.density
            Layout({ EntranceScope { MessageText(menuHint) } }, Modifier.fillMaxSize()) { measurables, constraints ->
                val message = measurables.first()
                val box = boxes.firstOrNull { message.maxIntrinsicHeight((it.width * k).roundToInt()) <= it.height * k }
                val placed = box?.let { message.measure(Constraints(maxWidth = (it.width * k).roundToInt())) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    if (box != null && placed != null) placed.place(
                        ((box.left + box.right) / 2f * k - placed.width / 2f).roundToInt(), ((box.top + box.bottom) / 2f * k - placed.height / 2f).roundToInt())
                }
            }
        }
    }
}

@Composable
private fun MessageText(menuHint: HintContent?) {
    val colors = LocalDelosColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.px)) {
        Box(Modifier.staggerEntrance().size(HintSize.DISC.px).clip(CircleShape).background(colors.accent2.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Symbol(Symbols.REMOTE_INPUT, 30.tpx, colors.accent2Text, filled = true)
        }
        Heading(stringResource(R.string.input_only_title), stringResource(R.string.input_only_body), small = true)
        if (menuHint != null) Row(Modifier.staggerEntrance(), horizontalArrangement = Arrangement.spacedBy(14.px), verticalAlignment = Alignment.CenterVertically) {
            val side = menuHint.sideGlyphs
            if (side.isNotEmpty()) GlyphAlternatives(side, HintSize.END_GLYPHS)
            GlyphTextView(menuHint.text, TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.35.em, textAlign = TextAlign.Center),
                Modifier.weight(1f, fill = false))
        }
    }
}

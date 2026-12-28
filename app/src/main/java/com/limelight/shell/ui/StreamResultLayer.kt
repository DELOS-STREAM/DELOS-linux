package com.limelight.shell.ui

import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.runtime.Immutable
import com.limelight.shell.StreamResult
import com.limelight.shell.side.PlatformSide
import dev.chrisbanes.haze.HazeState

/**
 * What the player sees after a stream failed or its connection was lost (docs/GUI.md, "Stream exits"): a
 * calm full-screen glass layer over Home with a sad face, what happened in one sentence, and Try again /
 * Back to library. The technical text is behind Details (never open by default; [detailsOpen] is for the debug screen previews). The
 * focus starts on Try again and stays inside; B is [onBack] (wired by the shell), like the second button.
 */
@Composable
fun StreamResultLayer(result: StreamResult?, haze: HazeState, reducedMotion: Boolean, onRetry: () -> Unit, onBack: () -> Unit, detailsOpen: Boolean = false) {
    val theme = LocalDelosColors.current
    var shown by remember { mutableStateOf(result) }
    if (result != null) shown = result
    val open by rememberUpdatedState(result != null)
    AnimatedVisibility(result != null, enter = fadeIn(tween(350)), exit = fadeOut(tween(350))) {
        val r = shown ?: return@AnimatedVisibility
        val retry = remember { FocusRequester() }
        InitialFocus(retry, r.id)
        androidx.compose.runtime.CompositionLocalProvider(LocalDelosColors provides remember(theme) { theme.onScrim() }) {
        val colors = LocalDelosColors.current
        Box(
            Modifier
                .fillMaxSize()
                .backdropBlur(haze, 24f, colors.scrim)
                // Nothing underneath reacts to a tap
                .pointerInput(Unit) { detectTapGestures { } }
                .focusProperties { onExit = { if (open) cancelFocusChange() } }
                .focusGroup()
                .rowNavScope()
                // The result is centred in the content area: the shell's hint bar stays visible under the scrim (L1–L3, the buttons' rings counted)
                .contentAreaPadding(reach = FocusSpacing.PILL.reach(PILL_HEIGHT)),
            contentAlignment = Alignment.Center,
        ) {
            ResultColumn(
                r.id, resultPage(r, retry = stringResource(R.string.stream_result_try_again), back = stringResource(resultBack(r.side))),
                reducedMotion, retry, onRetry, onBack, detailsOpen,
            )
        }
        }
    }
}

/** Where the second button goes: a PC's stream back to its library, a console's to the start screen, which has none. */
@androidx.annotation.StringRes
internal fun resultBack(side: PlatformSide): Int = if (side == PlatformSide.PC) R.string.stream_result_back_to_library else R.string.ps_back_to_start

private fun resultPage(r: StreamResult, retry: String, back: String) =
    ResultPage(r.title, r.sentence, r.details, retry, back, backIcon = if (r.side == PlatformSide.PC) Symbols.LIBRARY else Symbols.CHEVRON_LEFT)

/** What a result page says and offers ([ResultColumn]): the [face]'s glyph [faceSize] px across at full size, the texts, the technical [details] and the two actions. */
@Immutable
internal class ResultPage(
    val title: String, val sentence: String, val details: String?, val retry: String, val back: String,
    val retryIcon: String = Symbols.REFRESH, val backIcon: String = Symbols.LIBRARY,
    val face: String = Symbols.SENTIMENT_DISSATISFIED, val faceSize: Float = 220f,
)

/** The column of a result page, over the stream's result layer or on a screen of its own (an XBOX start that failed); [first] takes the focus. */
@Composable
internal fun ResultColumn(
    id: Any, page: ResultPage, reducedMotion: Boolean, first: FocusRequester, onRetry: () -> Unit, onBack: () -> Unit, detailsOpen: Boolean = false,
) {
    val colors = LocalDelosColors.current
    var expanded by remember(id) { mutableStateOf(detailsOpen) }
    // A compact stage keeps the card 48 px from the edges and sets the face and the headline smaller
    val stage = LocalStage.current
    val compact = stage.compact
    // Smaller before overflowing (L12, inventory G-01): what the block is too tall for its area comes off the face first (down to
    // FACE_MIN, then it goes), then off the details box (down to DETAILS_MIN); measured, so it holds at every size and language
    val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
    var overflow by remember(id, expanded, stage.stageWidth, stage.stageHeight) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val faceFull = page.faceSize * stage.compactScale
    val faceSide = faceFull - overflow
    val face = if (faceSide >= FACE_MIN) faceSide else 0f
    val faceTaken = if (face > 0f) faceFull - face else faceFull + RESULT_GAP
    val detailsMax = ((if (compact) 200f else 280f) - (overflow - faceTaken).coerceAtLeast(0f)).coerceAtLeast(DETAILS_MIN)
    androidx.compose.foundation.layout.BoxWithConstraints {
            val room = constraints.maxHeight / k
        // The actions and Details breathe apart around the focused one (docs/DESIGN_SYSTEM.md, "Breathing row")
        FocusColumn(RESULT_GAP, Modifier
            .then(if (compact) Modifier.padding(horizontal = Compact.MARGIN.px) else Modifier)
            .wrapContentHeight(unbounded = true)
            .onSizeChanged { val extra = it.height / k - room; if (extra > 0.5f) overflow += extra }) {
            if (face > 0f) FaceBadge(id, page.face, reducedMotion, face)
            BasicText(
                page.title,
                style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (compact) 42 else 52).tpx, textAlign = TextAlign.Center),
                modifier = Modifier.padding(top = 8.px),
            )
            BasicText(
                page.sentence,
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 28.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center),
                modifier = Modifier.widthIn(max = 1000.px),
            )
            FocusRow(FocusSpacing.PILL, gap = if (compact) Compact.BUTTON_GAP else 24f, Modifier.gapBefore(RESULT_GAP + 12f)) {
                PillButton(page.retry, page.retryIcon, onRetry, Modifier.focusRequester(first), primary = true)
                PillButton(page.back, page.backIcon, onBack, clickCue = Cue.BACK)
            }
            page.details?.takeIf { it.isNotBlank() }?.let { details ->
                DetailsToggle(expanded, Modifier.gapBefore(RESULT_DETAILS.gap)) { expanded = !expanded }
                AnimatedVisibility(expanded, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) {
                    val shape = RoundedCornerShape(28.px)
                    val detailsScroll = rememberScrollState()
                    BasicText(
                        details,
                        style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Start),
                        modifier = Modifier
                            .widthIn(max = (if (compact) minOf(1100f, stage.stageWidth - 2f * Compact.MARGIN) else 1100f).px)
                            .heightIn(max = detailsMax.px)
                            .clip(shape)
                            .background(colors.surface)
                            .border(1.px, colors.line, shape)
                            .smoothWheelScrolling(detailsScroll)
                            .verticalScroll(detailsScroll)
                            .padding(horizontal = 32.px, vertical = 22.px),
                    )
                }
            }
    }
    }
}

/** The smallest the face gets before it goes, and the smallest the details box gets (three lines and its padding), stage px (L12). */
private const val FACE_MIN = 120f
private const val DETAILS_MIN = 140f

/** The sad face in an accent-tinted circle [side] px across: it settles in gently and then floats a little (not on a TV; fade only with reduced motion). */
@Composable
private fun FaceBadge(id: Any, icon: String, reducedMotion: Boolean, side: Float) {
    val colors = LocalDelosColors.current
    val enter = remember(id) { Animatable(0f) }
    LaunchedEffect(id) { enter.animateTo(1f, tween(if (reducedMotion) 300 else 800, easing = EaseOut)) }
    val float = if (reducedMotion || TvLook.on) null else rememberInfiniteTransition(label = "face").animateFloat(
        -1f, 1f, infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "faceFloat",
    )
    val shape = CircleShape
    val cs = LocalStage.current.compactScale
    Box(
        Modifier
            .size(side.px)
            .graphicsLayer {
                val e = enter.value
                alpha = (e * 1.6f).coerceAtMost(1f)
                if (!reducedMotion) {
                    val scale = .72f + .28f * e
                    scaleX = scale
                    scaleY = scale
                    translationY = (float?.value ?: 0f) * 7f * density
                }
            }
            .clip(shape)
            .background(colors.faceFill)
            .border(2.px, colors.faceLine, shape),
        contentAlignment = Alignment.Center,
    ) {
        Symbol(icon, (side * 128f / 220f).tpx, colors.accentText, filled = true)
    }
}

/** The small text button under the actions: opens and closes the technical details. */
@Composable
private fun DetailsToggle(expanded: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    Row(
        modifier
            .focusEffects(onClick = onClick, corner = 999f, focusScale = DETAILS_LOOK.scale, ring = FocusRing(DETAILS_LOOK.band, DETAILS_LOOK.outset), glow = null)
            .clip(CircleShape)
            .padding(horizontal = 26.px, vertical = 12.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.px),
    ) {
        BasicText(stringResource(R.string.stream_result_details), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
        Symbol(if (expanded) Symbols.EXPAND_LESS else Symbols.EXPAND_MORE, 26.tpx, colors.text2)
    }
}

/** The gap between the parts of the result (the face, the texts, the actions). */
private const val RESULT_GAP = 24f

/** The Details toggle's focus look: 1.06, a 3 px ring 3 px out, no glow; about [DETAILS_HEIGHT] tall (12 + 12 around its 22 px line). */
internal val DETAILS_LOOK = FocusLook(1.06f, outset = 3f, band = 3f)
internal const val DETAILS_HEIGHT = 51f

/** From the actions (pills) to the Details toggle at rest, its value before the focus air; the gap breathes (docs/DESIGN_SYSTEM.md, "Breathing row"). */
internal val RESULT_DETAILS = BreathingPair(FocusSpacing.PILL, PILL_HEIGHT, DETAILS_LOOK, DETAILS_HEIGHT, 32f)

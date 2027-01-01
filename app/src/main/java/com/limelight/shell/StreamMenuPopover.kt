package com.limelight.shell

import com.limelight.shell.platform.shellKeyEvent
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.BoxScope
import com.limelight.shell.ui.CaretBody
import com.limelight.shell.ui.CaretCardGlass
import com.limelight.shell.ui.drawHaloLine
import com.limelight.shell.ui.glassHaloColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import com.limelight.shell.StreamMenuLayout as L
import com.limelight.shell.StreamMenuMotion as M
import com.limelight.shell.ui.CaretSide
import com.limelight.shell.ui.cardCaretPath
import com.limelight.shell.ui.CardCaret
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.fixedTpx
import com.limelight.shell.ui.inPalette
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.ChoiceMotion
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.MotionSwitch
import com.limelight.shell.ui.animateKnobScale
import com.limelight.shell.ui.chevronBump
import com.limelight.shell.ui.rememberChoiceMotion
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.valueSlide
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.rememberMarginBringIntoView
import com.limelight.shell.ui.LocalRowPicker
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.rowPopupFor
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.fadeEdges
import com.limelight.shell.ui.edgeShows
import com.limelight.shell.ui.FadeSpec
import com.limelight.shell.ui.edgeFade
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.FocusedListNavigation
import com.limelight.shell.ui.RowGlideHost
import com.limelight.shell.ui.focusedListBoundary
import com.limelight.shell.ui.focusedListRow
import com.limelight.shell.ui.MarqueeText
import com.limelight.shell.ui.ScrollRow
import com.limelight.shell.ui.focusTrap
import com.limelight.shell.ui.px
import com.limelight.shell.ui.smoothWheelScrolling
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val CardTint = Color(34, 44, 84)
private val CardBacking = Color(0xFF070A18)

internal const val PopoverBackFocusKey = "popoverBack"
private val LocalPopoverNavigation = staticCompositionLocalOf<FocusedListNavigation<String>?> { null }

/**
 * The geometry of the popover, stage pixels: the card's left edge [x], its [w]idth, the caret's center from the left
 * edge [cx] and the card's visible height [h] (the caret excluded). Each follows its target with a slightly
 * under-damped spring (stiffness 190, damping ratio .8: the prototype's `stepGeo`), so moving to another tile's page
 * slides and resizes the card instead of replacing it. A snap puts it there at once (the popover opening from the dock).
 * It starts at the [initial] placement, so the first layout of a popover already has its width.
 */
internal class PopoverGeometry(initial: PopoverPlacement) {
    val x = Animatable(initial.left)
    val w = Animatable(initial.width)
    val cx = Animatable(initial.caretX)
    val h = Animatable(0f)
    private val follow = spring<Float>(dampingRatio = Motion.GEO_DAMPING, stiffness = Motion.GEO_STIFFNESS, visibilityThreshold = .15f)

    suspend fun place(placement: PopoverPlacement, snap: Boolean) {
        if (snap) {
            x.snapTo(placement.left)
            w.snapTo(placement.width)
            cx.snapTo(placement.caretX)
        } else coroutineScope {
            launch { x.animateTo(placement.left, follow) }
            launch { w.animateTo(placement.width, follow) }
            launch { cx.animateTo(placement.caretX, follow) }
        }
    }

    suspend fun fit(height: Float, snap: Boolean) {
        if (snap) h.snapTo(height) else h.animateTo(height, follow)
    }

    /**
     * While set, the page sizes the card itself instead of the card following its content: each frame's layout reads the card's
     * height from it (so the card and what moves it never lag a frame apart) and measures the content no taller, so the rows'
     * window takes what the card leaves.
     */
    var pinned by mutableStateOf<(() -> Float)?>(null)
        private set

    fun pin(height: () -> Float) {
        pinned = height
    }

    /** The card stays where the pin last put it and follows its content again. */
    suspend fun unpin() {
        val height = pinned ?: return
        h.snapTo(height())
        pinned = null
    }

    /** The card's height in this frame. */
    fun height(): Float = pinned?.invoke() ?: h.value
}

/**
 * The outline of the card and its caret as ONE path: a rounded rectangle [w] x [h] with the shared caret ([CardCaret]) on its bottom edge, centered
 * at [cx], so the glass is continuous. All values are pixels; [k] is pixels per stage pixel.
 */
internal fun caretCardPath(w: Float, h: Float, cx: Float, k: Float): Path {
    val r = minOf(L.POPOVER_RADIUS * k, h / 2f - 1f).coerceAtLeast(0f)
    return cardCaretPath(CaretSide.Bottom, 0f, 0f, w, h, r, cx, k)
}

/** The popover's glass inside the current clip: the dark backing, the tint, the sheen at the top and the light at the bottom, [a] faded in. */
internal fun DrawScope.paintPopoverGlass(a: Float, colors: com.limelight.shell.ui.DelosColors, k: Float) {
    val sheen = colors.accent2
    drawRect(colors.inPalette(CardBacking).copy(alpha = L.CARD_BACKING_ALPHA * a))
    drawRect(colors.inPalette(CardTint).copy(alpha = .50f * a))
    drawRect(Brush.verticalGradient(0f to sheen.copy(alpha = .20f * a), .52f to Color.Transparent, 1f to Color.Transparent))
    drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.White.copy(alpha = .20f * a), startY = size.height - 150f * k, endY = size.height))
}

/**
 * The popover's card as large glass over the stream (G1; Apple `RowPopover.swift · PopoverGlass`): ONE glass in the card's outline with its
 * caret ([CaretCardGlass], the surface3 token, over the video the scrim's), Apple's pale accent sheen from the top, faded in with [alpha].
 * It reads the caret's place, so only this recomposes while the caret glides.
 */
@Composable
private fun BoxScope.PopoverCardGlass(geo: PopoverGeometry, k: Float, alpha: () -> Float, source: dev.chrisbanes.haze.HazeState) {
    val colors = LocalDelosColors.current
    val cx = geo.cx.value * k
    val shape = remember(cx, k) {
        androidx.compose.foundation.shape.GenericShape { s, _ -> addPath(caretCardPath(s.width, maxOf(s.height - L.CARET_HEIGHT * k, 120f * k), cx, k)) }
    }
    val outline = remember(shape) { { _: androidx.compose.ui.geometry.Size -> shape } }
    val sheen = remember(colors.accent2) {
        Brush.verticalGradient(0f to colors.accent2.copy(alpha = POPOVER_SHEEN), .52f to Color.Transparent, 1f to Color.Transparent)
    }
    Box(Modifier.matchParentSize().graphicsLayer { this.alpha = alpha() }) {
        CaretCardGlass(outline, colors.surface3, source, fill = sheen, halo = false)
    }
}

/** Apple's popover sheen (accent2 from the top, gone by 52 %) and its 1 px white rim. */
private const val POPOVER_SHEEN = .14f
private const val POPOVER_RIM = .11f

/** A TV's popover card: as opaque as its context menu's (no blur behind it). */
private const val TV_CARD_ALPHA = .94f

/** Stage pixels of rows under a page's bottom edge over which its [PopoverPage] `overflowFade` grows to its whole 64 px. */
private const val OVERFLOW_FADE_RAMP = 12f

/** The card's outline on a TV, made again only when its size or caret moves. */
private class TvCardPath {
    private var key = FloatArray(4) { Float.NaN }
    private var path = Path()

    fun of(w: Float, h: Float, cx: Float, k: Float): Path {
        if (key[0] != w || key[1] != h || key[2] != cx || key[3] != k) {
            key = floatArrayOf(w, h, cx, k)
            path = caretCardPath(w, h, cx, k)
        }
        return path
    }
}

/**
 * The popover's chrome (`#pop`): a frosted card with its caret, [geo] wide and high, bottom-anchored (the caller puts
 * its box [StreamMenuLayout.POPOVER_BOTTOM] above the stage's bottom edge). It grows from [scale] around the caret's
 * tip ([StreamMenuLayout.POPOVER_HIDDEN_SCALE] to 1) while [alpha] fades the glass and its content in. The card's size
 * is its content's natural size: [onNaturalHeight] reports it (stage pixels, the caret excluded) so the caller can
 * move [geo] to it, except while the page sizes the card itself ([PopoverGeometry.pinned]). While [active] the focus cannot
 * leave it; a tap inside is not "outside". [content] is the page.
 */
@Composable
internal fun StreamMenuPopover(
    geo: PopoverGeometry,
    scale: () -> Float,
    alpha: () -> Float,
    active: Boolean,
    navigation: FocusedListNavigation<String>? = null,
    onNaturalHeight: (Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val k = stageScale()
    val colors = LocalDelosColors.current
    val cardTint = remember(colors) { colors.inPalette(CardTint) }
    val dpPerPx = LocalStage.current.dpPerPx
    val halo = glassHaloColor()
    val maxHeight = ((popoverMaxHeight(LocalStage.current.stageHeight, LocalDockGeometry.current) + L.CARET_HEIGHT) * k).roundToInt()
    val tvCard = remember { TvCardPath() }
    val glassSource = LocalStreamGlass.current
    Box(
        modifier
            .offset { IntOffset((geo.x.value * k).roundToInt(), 0) }
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin((geo.cx.value * k / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f), ((size.height - L.CARET_HEIGHT * k / 2f) / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f))
            }
            .drawWithContent {
                val a = alpha()
                val body = (size.height - L.CARET_HEIGHT * k).coerceAtLeast(0f)
                if (com.limelight.shell.ui.TvLook.on) {
                    // A TV draws the card in its shape, nearly solid, and its content unclipped: a clip to the caret path masked every
                    // row in every frame the focus plate moved (docs/gui/PERFORMANCE.md); the path is kept while the card keeps its size
                    val path = tvCard.of(size.width, maxOf(body, 120f * k), geo.cx.value * k, k)
                    drawPath(path, cardTint.copy(alpha = TV_CARD_ALPHA * a))
                    drawPath(path, Color.White.copy(alpha = .11f * a), style = Stroke(1f * k))
                    drawContent()
                    return@drawWithContent
                }
                if (glassSource != null) {
                    // Large glass over the stream (G1): the glass is the card's first child ([PopoverCardGlass]); no drop shadow, the
                    // dark hairline outside the outline, and Apple's 1 px rim over the content
                    val path = caretCardPath(size.width, maxOf(body, 120f * k), geo.cx.value * k, k)
                    drawHaloLine(path, CaretBody(0f, size.width, L.POPOVER_RADIUS * k), a, dpPerPx, halo)
                    clipPath(path) {
                        this@drawWithContent.drawContent()
                        drawPath(path, Color.White.copy(alpha = POPOVER_RIM * a), style = Stroke(2f * k))
                    }
                    return@drawWithContent
                }
                // The shadow is a sibling of the card with its rounded rectangle (without the caret): 0 40px 90px -20px
                drawBoxShadow(Rect(0f, 0f, size.width, body), L.POPOVER_RADIUS * k, 40f * k, 90f * k, -20f * k, Color.Black.copy(alpha = .62f * a))
                clipPath(caretCardPath(size.width, maxOf(body, 120f * k), geo.cx.value * k, k)) {
                    paintPopoverGlass(a, colors, k)
                    this@drawWithContent.drawContent()
                }
            }
            .layout { measurable, _ ->
                val w = (geo.w.value * k).roundToInt().coerceAtLeast(0)
                val card = ((geo.height() + L.CARET_HEIGHT) * k).roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(Constraints(minWidth = w, maxWidth = w, minHeight = 0,
                    maxHeight = if (geo.pinned != null) minOf(maxHeight, card) else maxHeight))
                layout(w, card) { placeable.place(0, 0) }
            }
            .focusTrap(active)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        if (glassSource != null) PopoverCardGlass(geo, k, alpha, glassSource)
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (navigation != null) Modifier.focusedListBoundary(navigation) else Modifier)
                .graphicsLayer {
                    this.alpha = alpha()
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .onSizeChanged { onNaturalHeight(it.height / k - L.CARET_HEIGHT) }
                .padding(
                    start = L.POPOVER_PADDING_X.px, end = L.POPOVER_PADDING_X.px, top = L.POPOVER_PADDING_Y.px,
                    bottom = (L.POPOVER_PADDING_BOTTOM + L.CARET_HEIGHT).px,
                ),
            content = content,
        )
    }
}

/**
 * One page of the popover: the header (the back circle and the [title]), the page's rows in a scroller that fades at
 * its edges when it scrolls, and under them the [help] of the focused row in a box of [helpLines] lines. [leaving] is
 * the moment another page of the same tile replaces this one: the rows rise out and the title hides; [titleIn] makes
 * the title of the replacing page fade in.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.PopoverPage(
    title: String,
    help: String,
    onBack: () -> Unit,
    leaving: Boolean,
    titleIn: Boolean,
    navigation: FocusedListNavigation<String>? = null,
    // A second line under the title (DELOS Tide) and the Beta badge, as the settings row of the same feature shows them
    subtitle: String? = null,
    beta: Boolean = false,
    // An icon before the title (DELOS Tide's own mark)
    titleIcon: String? = null,
    // The bottom edge's fade grows with what is under it (rows sliding under the edge as the card changes size) instead of fading in
    overflowFade: Boolean = false,
    // What the page's rows are (DELOS Pearl's mode): when it changes, the help cross-fades instead of rising anew
    textSwap: Any? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val stage = LocalStage.current
    val k = stageScale()
    val rowDecoration = remember(k) { PopoverRowFocusDecoration(k) }
    val scroll = rememberScrollState()
    val bringIntoView = rememberMarginBringIntoView(scroll, before = 48f * k, after = 48f * k, stagePx = k)
    val leave by animateFloatAsState(if (leaving) 1f else 0f, tween(M.MORPH_ROWS_OUT, easing = Motion.EaseIn), label = "rowsLeave")

    Row(
        Modifier.fillMaxWidth().height((L.POPOVER_HEAD_HEIGHT + if (subtitle != null) L.POPOVER_SUBTITLE_EXTRA else 0f).px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(L.POPOVER_HEAD_GAP.px),
    ) {
        BackButton(
            onBack,
            if (navigation != null) Modifier.focusedListRow(navigation, PopoverBackFocusKey) else Modifier,
        )
        val titleShow = remember { Animatable(if (titleIn) 0f else 1f) }
        LaunchedEffect(Unit) { if (titleIn) titleShow.animateTo(1f, tween(M.MORPH_TITLE, easing = EaseOut)) }
        Column(
            Modifier.graphicsLayer {
                alpha = if (leaving) 0f else titleShow.value
                translationY = if (rm) 0f else 8f * (1f - titleShow.value) * k
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
                if (titleIcon != null) com.limelight.shell.ui.Symbol(titleIcon, L.POPOVER_TITLE_SIZE.fixedTpx * 1.15f, colors.accentText)
                MarqueeText(
                    title,
                    style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = L.POPOVER_TITLE_SIZE.fixedTpx, letterSpacing = (-.005f).em),
                    modifier = Modifier.weight(1f, fill = false),
                )
                // A page without a second line (the upscaler) has its badge beside the title
                if (beta && subtitle == null) com.limelight.shell.ui.BetaBadge()
            }
            if (subtitle != null) Row(
                Modifier.padding(top = 4.px),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.px),
            ) {
                SubtitleSwap(subtitle, TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx))
                if (beta) com.limelight.shell.ui.BetaBadge()
            }
        }
    }
    Spacer(Modifier.height(L.POPOVER_GAP_AFTER_HEAD.px))
    // A list at its top or bottom has nothing beyond that edge: no fade there, so the first or last row is never cut
    val shows = scroll.edgeShows()
    val bottomFade: () -> Float = if (overflowFade) { { ((scroll.maxValue - scroll.value) / (OVERFLOW_FADE_RAMP * k)).coerceIn(0f, 1f) } } else shows.end
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides bringIntoView,
        LocalPopoverNavigation provides navigation,
    ) {
        Box(
            Modifier
                .weight(1f, fill = false)
                .graphicsLayer {
                    alpha = 1f - leave
                    translationY = if (rm) 0f else -10f * leave * k
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        ) {
            RowGlideHost(
                ring = null,
                corner = L.ROW_RADIUS,
                focusScale = 1f,
                fill = colors.accent.copy(alpha = .17f),
                glow = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (scroll.maxValue > 0) Modifier.fadeEdges(stage, top = 26f, bottom = 64f, topShow = shows.start, bottomShow = bottomFade) else Modifier)
                    .smoothWheelScrolling(scroll)
                    .verticalScroll(scroll),
                decoration = { alpha -> rowDecoration.draw(this, colors.accent, alpha) },
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(L.ROW_GAP.px),
                    content = content,
                )
            }
        }
    }
    Spacer(Modifier.height(L.POPOVER_HELP_GAP.px))
    PageHelp(help, textSwap, Modifier.fillMaxWidth().height(popoverHelpHeight(LocalDockGeometry.current).px))
}

/**
 * The page's second line ([PopoverPage] subtitle). A new text cross-fades with the old one ([M.SWAP_OUT], [M.SWAP_IN] after
 * [M.SWAP_IN_DELAY]) while the box goes from the old width to the new on the geometry spring, so what stands after it (the Beta
 * badge) travels; a wider text shows only once its box lacks less than [M.SWAP_ROOM], its clipped end fading, so it is never drawn
 * under the badge. Reduced motion only fades.
 */
@Composable
private fun SubtitleSwap(text: String, style: TextStyle) {
    val rm = LocalReducedMotion.current
    val k = stageScale()
    var current by remember { mutableStateOf(text) }
    var old by remember { mutableStateOf<String?>(null) }
    val mix = remember { Animatable(1f) }
    val outA = remember { Animatable(0f) }
    val inA = remember { Animatable(1f) }
    // The two texts' widths, the box's and the box's as drawn (within the constraints), pixels, from the last layout (read while drawing
    // the same frame)
    val widths = remember { FloatArray(4) }
    LaunchedEffect(text) {
        if (text == current) return@LaunchedEffect
        old = current
        current = text
        mix.snapTo(0f)
        outA.snapTo(1f)
        inA.snapTo(0f)
        coroutineScope {
            launch { if (rm) mix.snapTo(1f) else mix.animateTo(1f, spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, visibilityThreshold = .001f)) }
            launch { outA.animateTo(0f, tween(M.SWAP_OUT, easing = Motion.Ease)) }
            inA.animateTo(1f, tween(M.SWAP_IN, M.SWAP_IN_DELAY, EaseOut))
        }
        old = null
    }
    // A text wider than the box shows once the box lacks less than SWAP_ROOM
    fun room(width: Float): Float = if (width <= widths[2] + .5f) 1f else (1f - (width - widths[2]) / (M.SWAP_ROOM * k)).coerceIn(0f, 1f)
    androidx.compose.ui.layout.Layout(
        content = {
            BasicText(current, Modifier.graphicsLayer { alpha = inA.value * room(widths[0]) }, style = style, maxLines = 1, softWrap = false)
            old?.let { BasicText(it, Modifier.graphicsLayer { alpha = outA.value * room(widths[1]) }, style = style, maxLines = 1, softWrap = false) }
        },
        modifier = Modifier
            .graphicsLayer { clip = true; compositingStrategy = CompositingStrategy.Offscreen }
            // The end of a text still wider than its box as drawn fades (the shared edge fade; a plain fade, as it always was)
            .edgeFade(
                LocalStage.current, vertical = false,
                FadeSpec.Live(0f, M.SWAP_EDGE, startPx = { 0f }, endPx = { full ->
                    if (widths[0] > widths[3] + .5f || (old != null && widths[1] > widths[3] + .5f)) full else 0f
                }),
                dissolve = false,
            ),
    ) { measurables, constraints ->
        val loose = Constraints()
        val now = measurables[0].measure(loose)
        val before = measurables.getOrNull(1)?.measure(loose)
        val from = before?.width ?: now.width
        val width = (from + (now.width - from) * mix.value).roundToInt().coerceAtLeast(0)
        widths[0] = now.width.toFloat()
        widths[1] = before?.width?.toFloat() ?: 0f
        widths[2] = width.toFloat()
        widths[3] = width.coerceIn(constraints.minWidth, constraints.maxWidth).toFloat()
        layout(width, maxOf(now.height, before?.height ?: 0)) {
            before?.place(0, 0)
            now.place(0, 0)
        }
    }
}

/**
 * The help of the focused row (`.phelp`): it rises 8 px out of nothing when it changes (300 ms); the first one of a page
 * waits 260 ms and takes 400, so it arrives after the rows.
 */
@Composable
private fun PageHelp(text: String, swap: Any?, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val show = remember { Animatable(0f) }
    val first = remember { booleanArrayOf(true) }
    // The [swap] the help was last shown with, and the text leaving while a changed [swap] cross-fades it
    val shownSwap = remember { arrayOf(swap) }
    val shownText = remember { arrayOfNulls<String>(1) }
    var leavingText by remember { mutableStateOf<String?>(null) }
    val leavingAlpha = remember { Animatable(0f) }
    // A [swap] that changes while the text stays (no help of its own for it) belongs to the text shown
    LaunchedEffect(swap) { if (text == shownText[0]) shownSwap[0] = swap }
    LaunchedEffect(text) {
        val swapped = shownSwap[0] != swap
        shownSwap[0] = swap
        if (swapped && !first[0]) {
            // What the rows are changed (DELOS Pearl's mode): the old help fades out while the new one fades in after it and rises
            leavingText = shownText[0]
            leavingAlpha.snapTo(show.value)
            show.snapTo(0f)
            shownText[0] = text
            coroutineScope {
                launch { leavingAlpha.animateTo(0f, tween(M.SWAP_OUT, easing = Motion.Ease)) }
                show.animateTo(1f, tween(M.SWAP_IN, M.SWAP_IN_DELAY, EaseOut))
            }
            leavingText = null
            return@LaunchedEffect
        }
        shownText[0] = text
        leavingText = null
        show.snapTo(0f)
        if (first[0]) {
            first[0] = false
            delay(M.HELP_FIRST_DELAY.toLong())
            show.animateTo(1f, tween(M.HELP_FIRST_DURATION, easing = EaseOut))
        } else show.animateTo(1f, tween(M.HELP_DURATION, easing = EaseOut))
    }
    val style = TextStyle(
        color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = L.HELP_SIZE.tpx,
        lineHeight = L.HELP_LINE_HEIGHT.em, lineHeightStyle = CssLineHeight, lineBreak = LineBreak.Paragraph,
    )
    Box(modifier) {
        leavingText?.let { leaving ->
            BasicText(leaving, Modifier.matchParentSize().graphicsLayer {
                alpha = leavingAlpha.value
                clip = true
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }, style = style)
        }
        Box(
            Modifier.matchParentSize().graphicsLayer {
                alpha = show.value
                translationY = if (rm) 0f else 8f * (1f - show.value) * k
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
        ) {
            // A help longer than its box travels through it as the settings help does, and a finger can scroll it (owner, 2026-11-23)
            com.limelight.shell.ui.AutoScrollingHelp(text, Modifier.matchParentSize(), edgeFade = 14f) {
                BasicText(text, style = style)
            }
        }
    }
}

/** The back circle of a popover (`.back`): 64 px, a pale fill, the chevron in the secondary accent; its focus is the gold ring. */
@Composable
private fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val k = stageScale()
    var focused by remember { mutableStateOf(false) }
    val fill by animateColorAsState(Color.White.copy(alpha = if (focused) .20f else .10f), tween(Motion.FADE, easing = Motion.Ease), label = "backFill")
    val ring by animateFloatAsState(if (focused) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "backRing")
    Box(
        modifier
            .size(L.POPOVER_HEAD_HEIGHT.px)
            // back() plays the cue (Back, or the popup's close when this leaves the popover)
            .focusEffects(onBack, corner = 999f, focusScale = 1.06f, ring = null, glow = null, clickCue = null, onFocusChange = { focused = it })
            .drawBehind {
                drawCircle(fill)
                if (ring > 0f) {
                    val stroke = L.ROW_RING * k
                    drawCircle(colors.accent.copy(alpha = ring), radius = size.minDimension / 2f - stroke / 2f, style = Stroke(stroke))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(Symbols.CHEVRON_LEFT, 36.fixedTpx, colors.accent2Text)
    }
}

/**
 * A row of a popover page (`.row`): 72 px, the icon in a 56 px column, the label, and the value on the right. The page's
 * shared focus plate carries its pale gold fill, 3 px gold inset ring and soft inner shadow; the icon turns gold and
 * filled. Left and right adjust choices and sliders (a held key accelerates a slider); A or a tap activates. [help]
 * selects the help text; [confirmation] replaces the chevron of an action with a check and a word.
 */
@Composable
internal fun MenuRow(
    icon: String,
    label: String,
    value: RowValue,
    modifier: Modifier = Modifier,
    confirmation: String? = null,
    enabled: Boolean = true,
    help: String = label,
    /** The name the page's focus order knows the row by; the label when it never changes. */
    key: String = label,
) {
    val colors = LocalDelosColors.current
    val feedback = LocalFeedback.current
    val navigation = LocalPopoverNavigation.current
    val show = LocalStreamHelp.current
    var focused by remember { mutableStateOf(false) }
    com.limelight.shell.ui.SliderHold(focused && enabled && value is RowValue.Slider)
    val choice = rememberChoiceMotion()
    val adjust: ((Int) -> Unit)? = when (value) {
        is RowValue.Choice -> { dir ->
            choice.step(dir)
            value.onStep(dir)
        }
        // Steps left or right ([dir] may be several while a key is held), landing on the slider's grid
        is RowValue.Slider -> { dir -> value.onChange(com.limelight.shell.ui.SliderEdit.step(value, value.value, dir)) }
        else -> null
    }
    // Touch (issue #92): the focused choice or slider row's tap opens its options list / slider popup; a first tap only focuses it. Other rows act on the tap
    val picker = LocalRowPicker.current
    val popup = rowPopupFor(label, value)
    val touchTap: ((Boolean) -> Boolean)? = if (picker == null || popup == null || !enabled) null else { wasFocused ->
        if (wasFocused) {
            feedback.play(Cue.MENU_OPEN)
            picker(popup)
        }
        false
    }
    val activate: () -> Unit = when (value) {
        is RowValue.Toggle -> ({ value.onChange(!value.on) })
        is RowValue.Choice -> ({ adjust?.invoke(1) })
        is RowValue.Slider -> ({ adjust?.invoke(1) })
        is RowValue.Action -> value.onClick
        is RowValue.Text -> value.onClick
        is RowValue.Info -> ({})
    }
    val controllerAdjust: ((Int, Int) -> Unit)? = if (adjust == null || !enabled) null else { direction, repeatCount ->
        feedback.play(Cue.MOVE)
        adjust(direction * if (value is RowValue.Slider) com.limelight.shell.ui.sliderAcceleration(value, repeatCount) else 1)
    }
    val iconColor by animateColorAsState(if (focused) colors.accent2Text else colors.accent2Text.copy(alpha = .62f), tween(Motion.FADE, easing = Motion.Ease), label = "rowIcon")
    Row(
        modifier
            .then(if (navigation != null) Modifier.focusedListRow(navigation, key) else Modifier)
            .fillMaxWidth()
            .staggerEntrance()
            .onPreviewKeyEvent { event ->
                val dir = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> 0
                }
                if (dir == 0 || adjust == null || !enabled) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    feedback.play(Cue.MOVE)
                    adjust(dir * if (value is RowValue.Slider) com.limelight.shell.ui.sliderAcceleration(value, event.shellKeyEvent.repeatCount) else 1)
                }
                true
            }
            .focusEffects(
                onClick = { if (enabled) activate() else feedback.play(Cue.ERROR) },
                corner = L.ROW_RADIUS, focusScale = 1f, ring = null, glow = null,
                glide = true,
                clickCue = if (enabled && value !is RowValue.Info) (if (value is RowValue.Action) Cue.OPEN else Cue.SELECT) else null,
                adjustable = adjust != null && enabled,
                controllerAdjust = controllerAdjust,
                onTouchTap = touchTap,
                onFocusChange = {
                    focused = it
                    if (it) show(help)
                },
            )
            .defaultMinSize(minHeight = L.ROW_HEIGHT.px)
            .padding(start = L.ROW_PADDING_START.px, end = L.ROW_PADDING_END.px)
            .graphicsLayer {
                alpha = if (enabled) 1f else .45f
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(L.ROW_ICON_COLUMN.px), contentAlignment = Alignment.Center) {
            Symbol(icon, L.ROW_ICON.fixedTpx, iconColor, filled = focused, fadeMillis = Motion.FADE)
        }
        Spacer(Modifier.width(L.ROW_COLUMN_GAP.px))
        MarqueeText(
            label, active = focused,
            style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = L.ROW_SIZE.tpx, lineHeight = 1.2f.em, lineHeightStyle = CssLineHeight),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(L.ROW_COLUMN_GAP.px))
        RowValueView(value, focused, confirmation, choice)
    }
}

/** The value side of a row. [choice] is what the last step of a choice does: the chevron nudge and the slide of the new value. */
@Composable
private fun RowValueView(value: RowValue, focused: Boolean, confirmation: String?, choice: ChoiceMotion) {
    val colors = LocalDelosColors.current
    val text = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = L.ROW_SIZE.tpx, fontFeatureSettings = "tnum")
    val chevronColor by animateColorAsState(if (focused) colors.accentText else colors.text3.copy(alpha = .5f), tween(Motion.FADE, easing = Motion.Ease), label = "chevron")
    when {
        confirmation != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
            Symbol(Symbols.CHECK, 28.fixedTpx, colors.accentText)
            BasicText(confirmation, style = text.copy(color = colors.accentText, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
        value is RowValue.Toggle -> MotionSwitch(value.on, L.SWITCH_WIDTH, L.SWITCH_HEIGHT, Color.White.copy(alpha = .18f))
        value is RowValue.Choice -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
            Symbol(Symbols.CHEVRON_LEFT, 28.fixedTpx, chevronColor, Modifier.chevronBump(choice, -1))
            // A new value slides in from the side the key came from
            Box(
                Modifier
                    .width(L.CHOICE_VALUE_MIN_WIDTH.px)
                    .valueSlide(choice),
                contentAlignment = Alignment.Center,
            ) {
                MarqueeText(value.label, style = text, active = focused, modifier = Modifier.widthIn(max = 520.px))
            }
            Symbol(Symbols.CHEVRON_RIGHT, 28.fixedTpx, chevronColor, Modifier.chevronBump(choice, 1))
        }
        value is RowValue.Slider -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
            val number = MenuSlider(value, focused)
            val locale = LocalConfiguration.current.locales[0]
            val style = text.copy(color = colors.text, textAlign = TextAlign.End)
            // As wide as the longest value the slider has ("1000 Mbps", "0 % (off)"): its unit is never cut, and the track stands still
            // while the number changes
            Box(Modifier.widthIn(min = L.NUMBER_MIN_WIDTH.px), contentAlignment = Alignment.CenterEnd) {
                for (longest in com.limelight.shell.ui.SliderEdit.longestLabels(value, locale)) {
                    BasicText(
                        longest, style = style, maxLines = 1, softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {}.drawWithContent {},
                    )
                }
                BasicText(com.limelight.shell.ui.SliderEdit.label(value, number, locale), style = style, maxLines = 1, softWrap = false)
            }
        }
        value is RowValue.Action -> Symbol(Symbols.CHEVRON_RIGHT, 28.fixedTpx, chevronColor)
        value is RowValue.Text -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
            MarqueeText(value.text.ifEmpty { stringResource(R.string.stream_menu_not_set) }, style = text, active = focused, modifier = Modifier.widthIn(max = 420.px))
            Symbol(Symbols.CHEVRON_RIGHT, 28.fixedTpx, chevronColor)
        }
        value is RowValue.Info -> BasicText(value.text, style = text)
    }
}

/**
 * The slider of a row (`.sl`): a 240 x 12 track with the accent filling it up to the 32 px knob; the focused row's
 * knob grows to 1.18 inside a soft halo. A touch or a drag sets the value on the slider's grid. Returns the value
 * being shown (the one under the finger while dragging).
 */
@Composable
private fun MenuSlider(value: RowValue.Slider, focused: Boolean): Int {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val onChange by rememberUpdatedState(value.onChange)
    var dragging by remember { mutableStateOf<Int?>(null) }
    val number = dragging ?: value.value
    val fraction by animateFloatAsState(
        com.limelight.shell.ui.SliderEdit.fraction(value, number),
        tween(if (dragging == null && !rm) Motion.SLIDER_FILL else 0, easing = EaseOut), label = "sliderFraction",
    )
    val knobScale by animateKnobScale(focused)
    Box(
        Modifier
            .size(L.SLIDER_WIDTH.px, (L.KNOB + 12f).px)
            .pointerInput(value.min, value.max, value.step) {
                awaitEachGesture {
                    fun setAt(x: Float) {
                        dragging = com.limelight.shell.ui.SliderEdit.valueAt(value, x / size.width)
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    try {
                        setAt(down.position.x)
                        drag(down.id) { change -> change.consume(); setAt(change.position.x) }
                        dragging?.let(onChange)
                    } finally { dragging = null }
                }
            }
            .drawBehind {
                val trackHeight = L.SLIDER_HEIGHT * k
                val top = (size.height - trackHeight) / 2f
                drawRoundRect(Color.White.copy(alpha = .18f), Offset(0f, top), Size(size.width, trackHeight), CornerRadius(trackHeight / 2f))
                if (fraction > 0f) drawRoundRect(
                    Brush.horizontalGradient(listOf(colors.accent, colors.gradientEnd), startX = 0f, endX = size.width * fraction),
                    Offset(0f, top), Size(size.width * fraction, trackHeight), CornerRadius(trackHeight / 2f),
                )
                val radius = L.KNOB * k / 2f * knobScale
                val center = Offset(size.width * fraction, size.height / 2f)
                if (focused) drawCircle(colors.accent3.copy(alpha = .40f), radius = radius + 7f * k * knobScale, center = center)
                drawBoxShadow(Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius), radius, 4f * k, 12f * k, 0f, Color.Black.copy(alpha = .45f))
                drawCircle(colors.text, radius = radius, center = center)
            },
    )
    return number
}

/** Text choices in one row (it scrolls with an edge fade when they do not fit) with a static white base under one gliding capsule focus plate. */
@Composable
internal fun PopoverPills(labels: List<String>, first: FocusRequester, command: Boolean = false, onSelect: (Int) -> Unit) {
    val colors = LocalDelosColors.current
    val help = LocalStreamHelp.current
    val k = stageScale()
    val stroke = L.ROW_RING * k
    val strokeStyle = remember(stroke) { Stroke(stroke) }
    RowGlideHost(
        ring = null,
        corner = 999f,
        focusScale = 1f,
        fill = colors.accent.copy(alpha = .17f),
        glow = null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.px, vertical = 4.px),
        decoration = { alpha ->
            drawRoundRect(
                colors.accent.copy(alpha = alpha), topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(size.height / 2f - stroke / 2f), style = strokeStyle,
            )
        },
    ) {
        ScrollRow(Modifier.fillMaxWidth(), gap = 14f) {
            labels.forEachIndexed { i, label ->
                BasicText(
                    label,
                    style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = L.ROW_SIZE.tpx),
                    maxLines = 1,
                    modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .staggerEntrance()
                        .focusEffects(
                            { onSelect(i) }, corner = 999f, focusScale = 1f, ring = null, glow = null,
                            glide = true,
                            onFocusChange = {
                                if (it) help((if (command) "Command: " else "Keys: ") + label)
                            },
                        )
                        .drawBehind {
                            drawRoundRect(Color.White.copy(alpha = .10f), cornerRadius = CornerRadius(size.height / 2f))
                        }
                        .padding(horizontal = 26.px, vertical = 14.px),
                )
            }
        }
    }
}

package com.limelight.shell.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import com.limelight.shell.ui.GlassRole
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.shell.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.forKind
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.GlyphButton
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.PointerLook
import com.limelight.shell.ui.animateFocusScale
import com.limelight.shell.ui.pressInput
import com.limelight.shell.ui.rememberPressPulse
import androidx.compose.ui.graphics.toArgb
import com.limelight.shell.ui.px
import com.limelight.shell.ui.stagePx
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.tpx
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea

/** The success green of the tutorial ("Nice!"), the same as the stream menu's good values. */
internal val TutorialGreen = Color(0xFF6EE7A0)

/**
 * A page's entrance: 0 to 1 over its first second. Each part of the page reads it with its own delay ([stagger]), so the kicker, the
 * title, the text, the try pill and the stage arrive one after another.
 */
@Composable
internal fun rememberEntrance(key: Any): () -> Float {
    val reduced = LocalReducedMotion.current
    val value = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) { if (!reduced) value.animateTo(1f, tween(1100, easing = LinearEasing)) }
    return { value.value }
}

/** Fades and lifts a part of the page in, [delay] of the entrance's 1.1 s later than the page. */
internal fun GraphicsLayerScope.stagger(entrance: Float, delay: Float, rise: Float = 34f) {
    val p = EaseOut.transform(((entrance * 1100f - delay) / 620f).coerceIn(0f, 1f))
    alpha = p
    translationY = (1f - p) * rise * density
    // No offscreen layer: it would clip a focused card's ring, glow and lift to the card's bounds until the entrance ends, so the
    // first focus appeared to jump in late (owner, 2026-12-15)
    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
}

@Composable
internal fun TutorialKicker(text: String, modifier: Modifier = Modifier, color: Color = LocalDelosColors.current.accentText) {
    BasicText(text.uppercase(LocalConfiguration.current.locales[0]), modifier,
        style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em))
}

/** The compact lesson page's layout ([lessonFit]) for the scene on its lit stage: the element's scale and arrangement. */
internal val LocalLessonFit = compositionLocalOf { LessonFit.Today }

/**
 * One lesson: what it teaches (kicker, title, text, the try pill with the step "1 / 2" of a two-step lesson), the real element on its lit
 * stage, the progress dots. The layout comes from the content area (L1-L2) by the variant chain (L6): a standard stage puts the text
 * column (700, wider while the text is taller than the area: [standardLessonFit]) left of the lit stage; a compact stage, or a standard
 * one whose text fits no column, stacks them ([lessonFit]: the try pill goes where it leaves the element no room, the hint bar names the
 * action and "Nice!" shows on the stage; else the text stands left of the stage). Text never shrinks (L5).
 */
@Composable
internal fun TutorialLessonPage(
    key: Any, kicker: String, title: String, body: String, action: String, glyphs: List<List<Glyph>>, step: String?, success: Boolean,
    successText: String, scene: SceneNeed?, progress: @Composable () -> Unit, continueShown: Boolean = false,
    fitActions: List<Triple<List<List<Glyph>>, String, String?>> = emptyList(),
    onTryPill: (Boolean) -> Unit = {},
    stageContent: @Composable BoxScope.() -> Unit,
) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val entrance = rememberEntrance(key)
    val kickerStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em)
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 50 else 68).tpx, lineHeight = 1.08.em)
    val text: @Composable (Boolean, Triple<List<List<Glyph>>, String, String?>?) -> Unit = { pill, measure ->
        Column(verticalArrangement = Arrangement.spacedBy((if (stage.compact) 16 else 24).px)) {
            TutorialKicker(kicker, Modifier.graphicsLayer { stagger(entrance(), 0f) })
            BasicText(title, Modifier.graphicsLayer { stagger(entrance(), 70f) }, style = titleStyle)
            com.limelight.shell.ui.GlyphTextView(body, TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (stage.compact) 28 else 31).tpx, lineHeight = 1.45.em),
                Modifier.graphicsLayer { stagger(entrance(), 140f) })
            if (pill) Box(Modifier.padding(top = 18.px).graphicsLayer { stagger(entrance(), 220f) }) { TutorialTryPill(measure?.first ?: glyphs, measure?.second ?: action, measure?.third ?: step, success && measure == null, successText) }
            // Its room is kept from the start, so the page never moves when Continue appears (L1: the text stays in the content area)
            TutorialContinueLine(continueShown && !success)
        }
    }
    val lit: @Composable (Modifier, LessonFit) -> Unit = { modifier, fit ->
        TutorialStageCard(success, modifier.graphicsLayer {
            val p = EaseSpring.transform(((entrance() * 1100f - 120f) / 760f).coerceIn(0f, 1f))
            alpha = p.coerceIn(0f, 1f)
            val s = .9f + .1f * p
            scaleX = s; scaleY = s
        }) {
            CompositionLocalProvider(LocalLessonFit provides fit) { stageContent() }
            // Without the try pill the success shows on the stage
            if (!fit.pill) androidx.compose.animation.AnimatedVisibility(success, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.px),
                enter = fadeIn() + androidx.compose.animation.slideInVertically { it }) {
                TutorialChip(Symbols.CHECK_CIRCLE, successText, TutorialGreen)
            }
        }
    }
    // The content area (L1–L2): no status bar above, the page's own hint bar (TutorialHints) below
    val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
    val measurer = rememberTextMeasurer()
    val upperKicker = kicker.uppercase(LocalConfiguration.current.locales[0])
    val longestWord = remember(title) { title.split(' ').maxByOrNull { it.length }.orEmpty() }
    val margin = if (stage.compact) Compact.MARGIN else 0f
    SubcomposeLayout(Modifier.fillMaxSize().padding(start = (margin + stage.safe.left).px, end = (margin + stage.safe.right).px, top = area.top.px, bottom = area.bottom.px)) { constraints ->
        val k = stage.dpPerPx * density
        val width = constraints.maxWidth / k
        val height = constraints.maxHeight / k
        fun textHeight(slot: Any, pill: Boolean, w: Float): Float {
            val limit = Constraints(maxWidth = (w * k).toInt().coerceAtLeast(1))
            return subcompose(slot) {
                text(pill, null)
                if (pill) fitActions.forEach { text(true, it) }
            }.maxOf { it.measure(limit).height } / k
        }
        val kickerWidth = measurer.measure(upperKicker, kickerStyle, maxLines = 1).size.width / k
        val wordWidth = measurer.measure(longestWord, titleStyle, maxLines = 1).size.width / k
        val progressHeight = subcompose("progress") { progress() }.single().measure(Constraints()).height / k
        // The compact chain in a column [stacked] wide (a standard stage's fallback keeps Compact.MARGIN at its sides)
        val stacked = if (stage.compact) width else width - 2 * Compact.MARGIN
        val compactChain = {
            lessonFit(true, stacked, height, textHeight("pill", true, stacked), textHeight("text", false, stacked), progressHeight, { fraction ->
                val column = stacked * fraction
                if (kickerWidth > column || wordWidth > column) null else textHeight("side$fraction", false, column)
            }, scene ?: LessonSize.COVERS)
        }
        val fit = if (stage.compact) compactChain()
        else standardLessonFit(width, height, { w, pill -> textHeight("std$w$pill", pill, w) }, scene, compactChain)
        val inset = if (stage.compact || fit.layout == LessonLayout.SIDE) 0f else Compact.MARGIN
        val page = subcompose("page") {
            androidx.compose.runtime.SideEffect { onTryPill(fit.pill) }
            when (fit.layout) {
                // A standard stage: the text column and the lit stage side by side, the progress at the area's bottom
                LessonLayout.SIDE -> Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize().padding(start = LessonSize.SIDE_START.px, end = LessonSize.SIDE_END.px, bottom = LessonSize.PROGRESS_ROOM.px),
                        horizontalArrangement = Arrangement.spacedBy(LessonSize.SIDE_BETWEEN.px), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(fit.textWidth.px)) { text(fit.pill, null) }
                        lit(Modifier.weight(1f).height(minOf(LessonSize.LIT_HEIGHT, height - LessonSize.PROGRESS_ROOM).px), fit)
                    }
                    Box(Modifier.align(Alignment.BottomStart).padding(start = LessonSize.SIDE_START.px).graphicsLayer { stagger(entrance(), 300f, 0f) }) { progress() }
                }
                LessonLayout.TODAY, LessonLayout.C -> Column(Modifier.padding(horizontal = inset.px), verticalArrangement = Arrangement.spacedBy(LessonSize.GAP.px)) {
                    text(fit.pill, null)
                    lit(Modifier.fillMaxWidth().weight(1f), fit)
                    Box(Modifier.graphicsLayer { stagger(entrance(), 300f, 0f) }) { progress() }
                }
                // Side by side (A2): the text and the progress left, the lit stage right
                LessonLayout.A2 -> Row(Modifier.padding(horizontal = inset.px), horizontalArrangement = Arrangement.spacedBy(LessonSize.SIDE_GAP.px)) {
                    Column(Modifier.width((stacked * fit.textFraction).px).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                        text(false, null)
                        Box(Modifier.graphicsLayer { stagger(entrance(), 300f, 0f) }) { progress() }
                    }
                    lit(Modifier.weight(1f).fillMaxHeight(), fit)
                }
            }
        }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { page.place(0, 0) }
    }
}

/** "A Continue" under the text once a step offers it (rule 1, no dead end); the hint bar names it too. Its room is always there. */
@Composable
private fun TutorialContinueLine(shown: Boolean) {
    val colors = LocalDelosColors.current
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, tween(Motion.FADE), label = "tutorialContinue")
    Row(Modifier.padding(top = TutorialText.CONTINUE_GAP.px).graphicsLayer { this.alpha = alpha },
        horizontalArrangement = Arrangement.spacedBy(14.px), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(Glyph.A.forKind(com.limelight.shell.ui.ControllerGlyphs.kind) ?: Glyph.TAP, TutorialText.CONTINUE_GLYPH.toInt())
        BasicText(stringResource(com.limelight.R.string.tutorial_continue),
            style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = TutorialText.CONTINUE_SIZE.tpx))
    }
}

/** The lesson text's sizes, also measured by the fit tests: the Continue line under it. */
internal object TutorialText {
    const val CONTINUE_GAP = 14f
    const val CONTINUE_GLYPH = 26f
    const val CONTINUE_SIZE = 22f
}

/**
 * The lit stage the lesson's element stands on: dark glass with a hairline, a slow breathing pool of the main colour under the
 * element (still on a TV: it recomposed and redrew the whole card in every frame), turning green for a moment when the lesson is done.
 */
@Composable
private fun TutorialStageCard(success: Boolean, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val breathe = if (reduced || TvLook.on) .5f else rememberInfiniteTransition(label = "tutorialStage").animateFloat(0f, 1f,
        infiniteRepeatable(tween(Motion.BREATHE * 2, easing = Motion.EaseInOut), RepeatMode.Reverse), label = "tutorialStageBreathe").value
    val shape = RoundedCornerShape(44.px)
    Box(modifier.glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface.copy(alpha = .55f), shape).border(1.px, colors.line, shape)) {
        Canvas(Modifier.fillMaxSize()) {
            val pool = if (success) TutorialGreen else colors.accent
            drawRect(Brush.radialGradient(listOf(pool.copy(alpha = .14f + .08f * breathe), Color.Transparent),
                center = Offset(size.width / 2f, size.height * .55f), radius = size.minDimension * (.62f + .06f * breathe)))
            drawRect(Brush.radialGradient(listOf(colors.accent2.copy(alpha = .07f), Color.Transparent),
                center = Offset(size.width * .85f, size.height * .1f), radius = size.minDimension * .55f))
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)
    }
}

/**
 * What to try now: the controls to press, pulsing ("/" between alternatives, "+" inside a chord), the action and, in a lesson of two steps,
 * which one ([step]). When the step is done it turns into a green "Nice!" with a check, and a ring of sparks bursts from it.
 */
@Composable
internal fun TutorialTryPill(glyphs: List<List<Glyph>>, action: String, step: String?, success: Boolean, successText: String) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val shape = RoundedCornerShape(60.px)
    Box {
        // Not clipped to the changing size: the leaving pill keeps its round right end while the shorter "Nice!" takes its place
        AnimatedContent(success, transitionSpec = {
            (fadeIn(tween(260)) + scaleIn(tween(420, easing = EaseSpring), initialScale = .8f)) togetherWith fadeOut(tween(160)) using
                SizeTransform(clip = false)
        }, label = "tutorialTry") { done ->
            val tint = if (done) TutorialGreen else colors.accent
            val sign = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 30.tpx)
            val textStyle = TextStyle(color = if (done) tint else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx)
            val label = if (done) successText else action
            val glyphRow: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(16.px), verticalAlignment = Alignment.CenterVertically) {
                    if (done) Symbol(Symbols.CHECK_CIRCLE, 56.tpx, tint, filled = true)
                    else glyphs.forEachIndexed { i, chord ->
                        if (i > 0) BasicText("/", style = sign)
                        chord.forEachIndexed { j, glyph ->
                            if (j > 0) BasicText("+", style = sign)
                            PulsingGlyph(glyph, i * 300)
                        }
                    }
                }
            }
            val measurer = rememberTextMeasurer()
            val pillStage = LocalStage.current
            Box(Modifier.widthIn(max = TryPill.MAX_WIDTH.px).glassHalo(shape).clip(shape).glass(GlassRole.BADGE, tint.copy(alpha = .12f), shape).border(1.5.px, tint.copy(alpha = .45f), shape)
                .padding(start = 20.px, end = 32.px, top = 16.px, bottom = 16.px)) {
                // The glyphs and the label on one line where they fit; else the glyphs over the label, which takes at most two balanced
                // lines (never a lone last word, owner 2026-12-16)
                SubcomposeLayout { constraints ->
                    val k = pillStage.dpPerPx * density
                    val glyphsPlaced = subcompose("glyphs", glyphRow).first().measure(Constraints())
                    val stepPlaced = if (!done && step != null) subcompose("step") {
                        BasicText(step, maxLines = 1, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx))
                    }.first().measure(Constraints()) else null
                    val gap = (16f * k).toInt()
                    val inner = constraints.maxWidth
                    val oneLine = measurer.measure(label, textStyle, maxLines = 1, softWrap = false).size.width
                    val stepWidth = stepPlaced?.let { it.width + gap } ?: 0
                    val inline = glyphsPlaced.width + gap + oneLine + stepWidth <= inner
                    val textMax = if (inline) oneLine else TryPill.balancedWidth(label, inner - stepWidth) { w -> measurer.measure(label, textStyle, constraints = Constraints(maxWidth = w.coerceAtLeast(1))).lineCount }
                    val text = subcompose("text") { BasicText(label, style = textStyle, maxLines = 2) }.first().measure(Constraints(maxWidth = textMax.coerceAtLeast(1)))
                    if (inline) {
                        val h = maxOf(glyphsPlaced.height, text.height, stepPlaced?.height ?: 0)
                        layout(glyphsPlaced.width + gap + text.width + stepWidth, h) {
                            glyphsPlaced.place(0, (h - glyphsPlaced.height) / 2)
                            text.place(glyphsPlaced.width + gap, (h - text.height) / 2)
                            stepPlaced?.place(glyphsPlaced.width + gap + text.width + gap, (h - stepPlaced.height) / 2)
                        }
                    } else {
                        val w = maxOf(glyphsPlaced.width, text.width + stepWidth)
                        layout(w, glyphsPlaced.height + gap / 2 + text.height) {
                            glyphsPlaced.place(0, 0)
                            text.place(0, glyphsPlaced.height + gap / 2)
                            stepPlaced?.place(text.width + gap, glyphsPlaced.height + gap / 2 + (text.height - stepPlaced.height) / 2)
                        }
                    }
                }
            }
        }
        if (success && !reduced) Burst(Modifier.matchParentSize())
    }
}

/** The try pill's sizes and its label's balanced break (tested by `TutorialRemasterFitTest`). */
internal object TryPill {
    const val MAX_WIDTH = 700f

    /**
     * The narrowest width up to [max] (px) at which [label] still takes no more lines than at [max] ([lines] measures it), so two lines
     * come out balanced and no word stands alone on the last one.
     */
    fun balancedWidth(label: String, max: Int, lines: (Int) -> Int): Int {
        val target = lines(max)
        if (target <= 1) return max
        var low = 1
        var high = max
        while (low < high) {
            val mid = (low + high) / 2
            if (lines(mid) <= target) high = mid else low = mid + 1
        }
        return high
    }
}

/** A button glyph that breathes, as if pressed again and again (still with reduced motion and on a TV). */
@Composable
private fun PulsingGlyph(glyph: Glyph, offset: Int) {
    val reduced = LocalReducedMotion.current
    val press = if (reduced || TvLook.on) 0f else rememberInfiniteTransition(label = "tutorialPress").animateFloat(0f, 1f,
        infiniteRepeatable(tween(1400, offset, easing = LinearEasing)), label = "tutorialPressPhase").value
    // A quick press (down in 120 ms, back in 260 ms) once per cycle, then rest
    val down = when {
        press < .1f -> press / .1f
        press < .3f -> 1f - (press - .1f) / .2f
        else -> 0f
    }
    Box(Modifier.graphicsLayer { val s = 1f - .14f * down; scaleX = s; scaleY = s }) { GlyphButton(glyph, 48) }
}

/** Sparks flying off in a ring, once. */
@Composable
private fun Burst(modifier: Modifier) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(900, easing = EaseOut)) }
    Canvas(modifier) {
        val p = t.value
        if (p >= 1f) return@Canvas
        val c = Offset(stagePx(48f, stage), size.height / 2f)
        drawCircle(TutorialGreen.copy(alpha = (1f - p) * .7f), radius = stagePx(30f + 120f * p, stage), center = c, style = Stroke(stagePx(3f * (1f - p) + .5f, stage)))
        repeat(14) { i ->
            val a = i / 14f * 2f * PI.toFloat() + .2f
            val r = stagePx(36f + 150f * p, stage)
            val color = if (i % 3 == 0) colors.accent else TutorialGreen
            drawCircle(color.copy(alpha = 1f - p), radius = stagePx(5f * (1f - p) + 1f, stage), center = c + Offset(cos(a) * r, sin(a) * r))
        }
    }
}

/**
 * The end page's one button, the game overview's Play 1:1 (GameOverview.OverviewButton, primary): the 86 px gold capsule, its focus
 * lift and press squeeze, the overview's ring (a 4 px accent band 3 px out, the gap clear, with its soft glow) and Play's living gold sweep.
 */
@Composable
internal fun TutorialStartButton(label: String, icon: String, onClick: () -> Unit, requester: FocusRequester, room: Float = 44f) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val stage = LocalStage.current
    var focused by remember { mutableStateOf(false) }
    val pulse = rememberPressPulse()
    val scale = animateFocusScale(focused, pulse.pressed, 1.06f)
    val wave = com.limelight.shell.ui.rememberFocusWave()
    val ownLayer = if (wave != null) Modifier.graphicsLayer() else Modifier
    val glow = remember { BlurredRoundRect() }
    // Room round the capsule for the ring, its glow, the halo and the sweep (they reach ~40 px out; [room] 0: the caller's content area
    // counts the ring's reach)
    Box(Modifier.padding(room.px)) {
        Box(
            Modifier
                .focusEffects(
                    onClick = onClick, corner = 999f, focusScale = 1f, press = false, pressPulse = pulse,
                    ring = null, glow = null, focusRequester = requester,
                    onFocusChange = {
                        focused = it
                        if (it) wave?.arrive(null)
                    },
                    onTouchTap = { it },
                )
                .pressInput(pulse)
                .graphicsLayer {
                    val s = scale.value * PointerLook.scale(0f, pulse.amount)
                    scaleX = s
                    scaleY = s
                }
                .then(ownLayer)
                .drawBehind {
                    if (!focused) return@drawBehind
                    // The overview's ring round a button: RingStyle.BUTTON, a 4 px band and its 30 px glow
                    val w = stagePx(4f, stage)
                    val pad = stagePx(RingStyle.BUTTON.pad, stage)
                    val r = size.height / 2f + pad
                    glow.draw(this, -pad - w, -pad - w, size.width + pad + w, size.height + pad + w, r + w, colors.glow, stagePx(30f, stage), strokeWidth = w * 2f)
                    drawRoundRect(colors.bg, Offset(-pad / 2f, -pad / 2f), androidx.compose.ui.geometry.Size(size.width + pad, size.height + pad),
                        androidx.compose.ui.geometry.CornerRadius(r - pad / 2f), style = Stroke(pad))
                    val out = pad + w / 2f
                    if (wave != null) wave.draw(this, -out, -out, size.width + 2f * out, size.height + 2f * out, r + w / 2f, 4f, stagePx(1f, stage), com.limelight.shell.ui.Mercury.fitting(4f) / 1.06f, 1f, colors.accent)
                    else drawRoundRect(colors.accent, Offset(-out, -out),
                        androidx.compose.ui.geometry.Size(size.width + 2f * out, size.height + 2f * out),
                        androidx.compose.ui.geometry.CornerRadius(r + w / 2f), style = Stroke(w))
                }
                .then(ownLayer),
        ) {
            PlayEffect(focused, focused, reduced)
            Row(
                Modifier.height(86.px).clip(CircleShape).background(colors.accent).padding(horizontal = 54.px),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px),
            ) {
                Symbol(icon, 32.tpx, colors.onAccent, filled = focused)
                BasicText(label, maxLines = 1, style = TextStyle(color = colors.onAccent, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 26.tpx))
            }
        }
    }
}

/** The lessons as dots, the current one long. */
@Composable
internal fun TutorialProgress(index: Int, count: Int) {
    val colors = LocalDelosColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.px), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val current = i == index
            Box(Modifier.size((if (current) 56 else 14).px, 8.px).clip(RoundedCornerShape(4.px))
                .background(when { current -> colors.accent; i < index -> colors.accent.copy(alpha = .55f); else -> colors.text.copy(alpha = .16f) }))
        }
    }
}

/** The choice card's title and its line, also measured by the input page's fit ([TutorialInputFit]). */
@Composable @ReadOnlyComposable
internal fun choiceTitleStyle() = TextStyle(color = LocalDelosColors.current.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold,
    fontSize = (if (LocalStage.current.compact) TutorialInputFit.COMPACT_TITLE else TutorialInputFit.TITLE).tpx)

@Composable @ReadOnlyComposable
internal fun choiceNoteStyle() = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontSize = 27.tpx, lineHeight = 1.35.em)

/** The choice card's "Connected" badge, also measured by the stacked cards' layout ([TutorialInputFit.stack]). */
@Composable
internal fun TutorialChoiceBadge(text: String, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(30.px)).background(TutorialGreen.copy(alpha = .14f))
        .padding(horizontal = 16.px, vertical = 8.px), horizontalArrangement = Arrangement.spacedBy(8.px), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.px).clip(RoundedCornerShape(5.px)).background(TutorialGreen))
        BasicText(text, style = TextStyle(color = TutorialGreen, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx))
    }
}

/**
 * A big choice card of "How do you play?": a large icon, the title and one line; the usual focus ring, glow and lift.
 * [scale] shrinks the card, its corner, padding and icon to fit a short stage ([TutorialInputFit]); its text keeps its size.
 * [stack] (a compact stage's stacked cards) sets the card's size and places the icon beside the text ([TutorialInputFit.stack]).
 * [iconShare] is the side-by-side icon's share of its full size where the card's text needs its room ([TutorialInputFit.Fit.icon]).
 */
@Composable
internal fun TutorialChoiceCard(title: String, note: String, icon: String, badge: String?, modifier: Modifier, requester: FocusRequester, scale: Float = 1f,
    stack: TutorialInputFit.StackCard? = null, iconShare: Float = 1f, brief: Boolean = false, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    val corner = TutorialInputFit.CARD_CORNER * scale
    val padding = TutorialInputFit.CARD_PADDING * scale
    val shape = RoundedCornerShape(corner.px)
    Box(modifier.width((stack?.width ?: (TutorialInputFit.CARD_WIDTH * scale)).px)
        .height((stack?.height ?: (TutorialInputFit.CARD_HEIGHT * scale)).px)
        .focusRequester(requester)
        .focusEffects(onClick, corner = corner, focusScale = TutorialInputFit.LOOK.scale, onLookChange = { focused = it })
        .glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).border(1.px, colors.line, shape)) {
        Canvas(Modifier.fillMaxSize()) {
            if (focused) drawRect(Brush.radialGradient(listOf(colors.accent.copy(alpha = .16f), Color.Transparent), center = Offset(size.width * .25f, size.height * .3f), radius = size.maxDimension * .7f))
        }
        val iconColor = if (focused) colors.accentText else colors.text2
        val badgeAt = stack?.badge
        if (badge != null) {
            if (badgeAt != null) TutorialChoiceBadge(badge, Modifier.offset(badgeAt.left.px, badgeAt.top.px))
            else TutorialChoiceBadge(badge, Modifier.align(Alignment.TopEnd).padding((TutorialInputFit.BADGE_INSET * scale).px))
        }
        if (stack != null) {
            Symbol(icon, (TutorialInputFit.STACK_ICON * scale).tpx, iconColor, modifier = Modifier.offset(stack.icon.left.px, stack.icon.top.px), filled = focused)
            Column(Modifier.offset(stack.text.left.px, stack.text.top.px).width((stack.text.right - stack.text.left).px),
                verticalArrangement = Arrangement.spacedBy(TutorialInputFit.TEXT_GAP.px)) {
                BasicText(title, style = choiceTitleStyle())
                if (!brief) BasicText(note, style = choiceNoteStyle())
            }
        } else {
            Symbol(icon, (TutorialInputFit.CARD_ICON * scale * iconShare).tpx, iconColor, modifier = Modifier.padding(padding.px), filled = focused)
            Column(Modifier.align(Alignment.BottomStart).padding(padding.px), verticalArrangement = Arrangement.spacedBy(TutorialInputFit.TEXT_GAP.px)) {
                BasicText(title, style = choiceTitleStyle())
                if (!brief) BasicText(note, style = choiceNoteStyle())
            }
        }
    }
}

/**
 * A finger showing the gesture before the player tries it: a soft disc moving along [path] (stage pixels inside the stage card's
 * content box, from its centre), with a ring that fills while it holds. Loops until the lesson is done.
 */
@Composable
internal fun GhostFinger(path: GhostPath, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    // Reduced motion: the gesture as a still symbol (Fable 5.3: the gesture is never only described)
    if (LocalReducedMotion.current) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(64.px).clip(CircleShape).background(Color.White.copy(alpha = .3f)), contentAlignment = Alignment.Center) {
                Symbol(path.still, 40.tpx, Color.White, filled = true)
            }
        }
        return
    }
    val t by rememberInfiniteTransition(label = "ghost").animateFloat(0f, 1f, infiniteRepeatable(tween(path.cycleMs, easing = LinearEasing)), label = "ghostPhase")
    Canvas(modifier.fillMaxSize()) {
        val state = path.at(t)
        if (state.alpha <= 0f) return@Canvas
        val c = Offset(size.width / 2f + stagePx(state.x, stage), size.height / 2f + stagePx(state.y, stage))
        val r = stagePx(34f * (1f - .15f * state.press), stage)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .30f * state.alpha), Color.Transparent), center = c, radius = r * 2.4f), radius = r * 2.4f, center = c)
        drawCircle(Color.White.copy(alpha = .38f * state.alpha), radius = r, center = c)
        drawCircle(Color.White.copy(alpha = .8f * state.alpha), radius = r, center = c, style = Stroke(stagePx(2.5f, stage)))
        if (state.hold > 0f) drawArc(colors.accent.copy(alpha = state.alpha), -90f, 360f * state.hold, false,
            topLeft = c - Offset(r * 1.5f, r * 1.5f), size = androidx.compose.ui.geometry.Size(r * 3f, r * 3f), style = Stroke(stagePx(5f, stage)))
    }
}

internal data class GhostState(val x: Float, val y: Float, val alpha: Float, val press: Float = 0f, val hold: Float = 0f)

/** The gestures the ghost finger can show, each a loop of [cycleMs]. */
internal enum class GhostPath(val cycleMs: Int, val still: String) {
    SWIPE_LEFT(2200, Symbols.ARROW_BACK), DOUBLE_TAP(2200, Symbols.TOUCH_APP), PULL_UP(2200, Symbols.SWIPE_UP), HOLD(2600, Symbols.TOUCH_APP),
    SWIPE_UP_BOTTOM(2400, Symbols.SWIPE_UP);

    fun at(t: Float): GhostState {
        fun ease(x: Float) = EaseOut.transform(x.coerceIn(0f, 1f))
        fun fade(t: Float, from: Float, to: Float) = when {
            t < from -> 0f
            t < from + .08f -> (t - from) / .08f
            t < to - .08f -> 1f
            t < to -> (to - t) / .08f
            else -> 0f
        }
        fun down(from: Float, to: Float) = if (t >= from && t <= to) 1f else 0f
        return when (this) {
            SWIPE_LEFT -> GhostState(220f - 440f * ease((t - .15f) / .5f), 40f, fade(t, .05f, .8f), press = down(.12f, .7f))
            DOUBLE_TAP -> GhostState(0f, 40f, fade(t, .05f, .8f), press = maxOf(down(.25f, .32f), down(.45f, .52f)))
            PULL_UP -> GhostState(0f, 120f - 240f * ease((t - .2f) / .45f), fade(t, .05f, .8f), press = down(.15f, .68f))
            HOLD -> GhostState(0f, 40f, fade(t, .05f, .85f), press = down(.15f, .75f), hold = if (t > .75f) 0f else ((t - .15f) / .45f).coerceIn(0f, 1f))
            SWIPE_UP_BOTTOM -> GhostState(0f, 300f - 260f * ease((t - .2f) / .45f), fade(t, .05f, .8f), press = down(.15f, .68f))
        }
    }
}

/** A stand-in for a streamed game: a dusk landscape in a rounded frame, for the lessons about the stream. */
@Composable
internal fun TutorialGameScreen(modifier: Modifier, label: String, content: @Composable BoxScope.() -> Unit = {}) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(28.px)
    Box(modifier.clip(shape).border(1.px, colors.line, shape)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF2B2459), Color(0xFF6E3C78), Color(0xFFE08A5B), Color(0xFF2C2340))))
            val w = size.width
            val h = size.height
            val sun = Offset(w * .62f, h * .58f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD58A), Color(0x00FFD58A)), center = sun, radius = h * .3f), radius = h * .3f, center = sun)
            val hills = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, h * .72f); cubicTo(w * .25f, h * .6f, w * .45f, h * .78f, w * .7f, h * .66f); cubicTo(w * .85f, h * .6f, w * .95f, h * .68f, w, h * .66f)
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(hills, Color(0xFF3A2A55))
            val front = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, h * .84f); cubicTo(w * .3f, h * .76f, w * .6f, h * .9f, w, h * .8f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(front, Color(0xFF241B3A))
        }
        BasicText(label, Modifier.padding(22.px), style = TextStyle(color = Color.White.copy(alpha = .6f), fontFamily = Figtree, fontSize = 20.tpx))
        content()
    }
}

/**
 * The success mark of the tutorial's end (and of a saved SteamGridDB key): a green ring drawing itself, the tick, and a burst of
 * accent and green dots, all driven by [entrance] (0 to 1, [rememberEntrance]).
 */
@Composable
internal fun SuccessCheck(entrance: () -> Float, modifier: Modifier = Modifier, diameter: Float = 200f) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    Canvas(modifier.size(diameter.px)) {
        val p = EaseOut.transform((entrance() / .7f).coerceIn(0f, 1f))
        val w = stagePx(8f, stage)
        drawCircle(Brush.radialGradient(listOf(TutorialGreen.copy(alpha = .3f * p), Color.Transparent)), radius = size.minDimension * .9f)
        drawArc(TutorialGreen, -90f, 360f * p, false, topLeft = Offset(w, w), size = androidx.compose.ui.geometry.Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        val c = EaseOut.transform(((entrance() - .45f) / .35f).coerceIn(0f, 1f))
        if (c > 0f) {
            val a = Offset(size.width * .3f, size.height * .52f)
            val b = Offset(size.width * .45f, size.height * .66f)
            val d = Offset(size.width * .72f, size.height * .36f)
            val first = (c * 2f).coerceAtMost(1f)
            drawLine(TutorialGreen, a, a + (b - a) * first, w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            if (c > .5f) drawLine(TutorialGreen, b, b + (d - b) * ((c - .5f) * 2f), w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        repeat(18) { i ->
            val q = ((entrance() - .5f) / .5f).coerceIn(0f, 1f)
            if (q > 0f && q < 1f) {
                val ang = i / 18f * 2f * Math.PI.toFloat()
                val r = size.minDimension * (.55f + .6f * q)
                drawCircle((if (i % 2 == 0) colors.accent else TutorialGreen).copy(alpha = 1f - q), radius = w * (1f - q) + 2f,
                    center = center + Offset(kotlin.math.cos(ang) * r, kotlin.math.sin(ang) * r))
            }
        }
    }
}

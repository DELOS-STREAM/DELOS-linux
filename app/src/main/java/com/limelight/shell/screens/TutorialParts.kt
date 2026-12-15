package com.limelight.shell.screens

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Glyph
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
}

@Composable
internal fun TutorialKicker(text: String, modifier: Modifier = Modifier, color: Color = LocalDelosColors.current.accent) {
    BasicText(text.uppercase(LocalConfiguration.current.locales[0]), modifier,
        style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em))
}

/** The compact lesson page's layout ([lessonFit]) for the scene on its lit stage: the element's scale and arrangement. */
internal val LocalLessonFit = compositionLocalOf { LessonFit.Today }

/**
 * One lesson: what it teaches at the left (kicker, title, two sentences, the try pill), the real element on its lit stage at the right.
 * A compact stage stacks them; where the element would not get its room there ([lessonFit] for [scene], audit P1 #18), the try pill
 * goes (the hint bar names the action, "Nice!" shows on the stage) and the element scales (C), else the text stands left of the stage
 * (A2). [progress] is the dots of the chapter's lessons.
 */
@Composable
internal fun TutorialLessonPage(
    key: Any, kicker: String, title: String, body: String, action: String, glyphs: List<Glyph>, success: Boolean, successText: String,
    scene: SceneNeed?, progress: @Composable () -> Unit, stageContent: @Composable BoxScope.() -> Unit,
) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val entrance = rememberEntrance(key)
    val kickerStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em)
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 50 else 68).tpx, lineHeight = 1.08.em)
    val text: @Composable (Boolean) -> Unit = { pill ->
        Column(verticalArrangement = Arrangement.spacedBy((if (stage.compact) 16 else 24).px)) {
            TutorialKicker(kicker, Modifier.graphicsLayer { stagger(entrance(), 0f) })
            BasicText(title, Modifier.graphicsLayer { stagger(entrance(), 70f) }, style = titleStyle)
            BasicText(body, Modifier.graphicsLayer { stagger(entrance(), 140f) },
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (stage.compact) 28 else 31).tpx, lineHeight = 1.45.em))
            if (pill) Box(Modifier.padding(top = 18.px).graphicsLayer { stagger(entrance(), 220f) }) { TutorialTryPill(glyphs, action, success, successText) }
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
            if (fit.layout != LessonLayout.TODAY) androidx.compose.animation.AnimatedVisibility(success, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.px),
                enter = fadeIn() + androidx.compose.animation.slideInVertically { it }) {
                TutorialChip(Symbols.CHECK_CIRCLE, successText, TutorialGreen)
            }
        }
    }
    // The content area (L1–L2): no status bar above, the page's own hint bar (TutorialHints) below
    val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
    if (stage.compact) {
        val measurer = rememberTextMeasurer()
        val upperKicker = kicker.uppercase(LocalConfiguration.current.locales[0])
        val longestWord = remember(title) { title.split(' ').maxByOrNull { it.length }.orEmpty() }
        SubcomposeLayout(Modifier.fillMaxSize().padding(start = Compact.MARGIN.px, end = Compact.MARGIN.px, top = area.top.px, bottom = area.bottom.px)) { constraints ->
            val k = stage.dpPerPx * density
            val width = constraints.maxWidth / k
            val height = constraints.maxHeight / k
            fun textHeight(slot: Any, pill: Boolean, w: Float) =
                subcompose(slot) { text(pill) }.single().measure(Constraints(maxWidth = (w * k).toInt().coerceAtLeast(1))).height / k
            val kickerWidth = measurer.measure(upperKicker, kickerStyle, maxLines = 1).size.width / k
            val wordWidth = measurer.measure(longestWord, titleStyle, maxLines = 1).size.width / k
            val progressHeight = subcompose("progress") { progress() }.single().measure(Constraints()).height / k
            val fit = lessonFit(true, width, height, textHeight("pill", true, width), textHeight("text", false, width), progressHeight, { fraction ->
                val column = width * fraction
                if (kickerWidth > column || wordWidth > column) null else textHeight("side$fraction", false, column)
            }, scene)
            val page = subcompose("page") {
                when (fit.layout) {
                    LessonLayout.TODAY, LessonLayout.C -> Column(verticalArrangement = Arrangement.spacedBy(LessonSize.GAP.px)) {
                        text(fit.layout == LessonLayout.TODAY)
                        lit(Modifier.fillMaxWidth().weight(1f), fit)
                        Box(Modifier.graphicsLayer { stagger(entrance(), 300f, 0f) }) { progress() }
                    }
                    // Side by side (A2): the text and the progress left, the lit stage right
                    LessonLayout.A2 -> Row(horizontalArrangement = Arrangement.spacedBy(LessonSize.SIDE_GAP.px)) {
                        Column(Modifier.width((width * fit.textFraction).px).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                            text(false)
                            Box(Modifier.graphicsLayer { stagger(entrance(), 300f, 0f) }) { progress() }
                        }
                        lit(Modifier.weight(1f).fillMaxHeight(), fit)
                    }
                }
            }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) { page.place(0, 0) }
        }
    } else Box(Modifier.fillMaxSize()) {
        // The progress stands at the area's bottom, the text and the lit stage above it
        Row(Modifier.fillMaxSize().padding(start = 140.px, end = 110.px, top = area.top.px, bottom = (area.bottom + LESSON_PROGRESS_ROOM).px),
            horizontalArrangement = Arrangement.spacedBy(70.px), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(700.px)) { text(true) }
            lit(Modifier.weight(1f).height(720.px), LessonFit.Today)
        }
        Box(Modifier.align(Alignment.BottomStart).padding(start = 140.px, bottom = area.bottom.px).graphicsLayer { stagger(entrance(), 300f, 0f) }) { progress() }
    }
}

/**
 * The lit stage the lesson's element stands on: dark glass with a hairline, a slow breathing pool of the main colour under the
 * element, turning green for a moment when the lesson is done.
 */
@Composable
private fun TutorialStageCard(success: Boolean, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val breathe = if (reduced) .5f else rememberInfiniteTransition(label = "tutorialStage").animateFloat(0f, 1f,
        infiniteRepeatable(tween(Motion.BREATHE * 2, easing = Motion.EaseInOut), RepeatMode.Reverse), label = "tutorialStageBreathe").value
    val shape = RoundedCornerShape(44.px)
    Box(modifier.clip(shape).glass(colors.surface.copy(alpha = .55f)).border(1.px, colors.line, shape)) {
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
 * What to try now: the button(s) to press, pulsing, and the action. When the lesson is done it turns into a green "Nice!" with a check,
 * and a ring of sparks bursts from it.
 */
@Composable
internal fun TutorialTryPill(glyphs: List<Glyph>, action: String, success: Boolean, successText: String) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val shape = RoundedCornerShape(60.px)
    Box {
        AnimatedContent(success, transitionSpec = {
            (fadeIn(tween(260)) + scaleIn(tween(420, easing = EaseSpring), initialScale = .8f)) togetherWith fadeOut(tween(160))
        }, label = "tutorialTry") { done ->
            val tint = if (done) TutorialGreen else colors.accent
            Row(Modifier.widthIn(max = 700.px).clip(shape).glass(tint.copy(alpha = .12f)).border(1.5.px, tint.copy(alpha = .45f), shape)
                .padding(start = 20.px, end = 32.px, top = 16.px, bottom = 16.px),
                horizontalArrangement = Arrangement.spacedBy(16.px), verticalAlignment = Alignment.CenterVertically) {
                if (done) Symbol(Symbols.CHECK_CIRCLE, 56.tpx, tint, filled = true)
                else glyphs.forEachIndexed { i, glyph ->
                    if (i > 0) BasicText("/", style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 30.tpx))
                    PulsingGlyph(glyph, i * 300)
                }
                BasicText(if (done) successText else action, Modifier.weight(1f, fill = false),
                    style = TextStyle(color = if (done) tint else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx))
            }
        }
        if (success && !reduced) Burst(Modifier.matchParentSize())
    }
}

/** A button glyph that breathes, as if pressed again and again. */
@Composable
private fun PulsingGlyph(glyph: Glyph, offset: Int) {
    val reduced = LocalReducedMotion.current
    val press = if (reduced) 0f else rememberInfiniteTransition(label = "tutorialPress").animateFloat(0f, 1f,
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
 * lift and press squeeze, the overview's ring (a 4 px accent band 2 px out with its soft glow) and Play's living gold sweep.
 */
@Composable
internal fun TutorialStartButton(label: String, icon: String, onClick: () -> Unit, requester: FocusRequester, room: Float = 44f) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val stage = LocalStage.current
    var focused by remember { mutableStateOf(false) }
    val pulse = rememberPressPulse()
    val scale = animateFocusScale(focused, pulse.pressed, 1.06f)
    // Room round the capsule for the ring, its glow, the halo and the sweep (they reach ~40 px out; [room] 0: the caller's content area
    // counts the ring's reach)
    Box(Modifier.padding(room.px)) {
        Box(
            Modifier
                .focusEffects(
                    onClick = onClick, corner = 999f, focusScale = 1f, press = false, pressPulse = pulse,
                    ring = null, glow = null, focusRequester = requester,
                    onFocusChange = { focused = it }, onTouchTap = { it },
                )
                .pressInput(pulse)
                .graphicsLayer {
                    val s = scale.value * PointerLook.scale(0f, pulse.amount)
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    if (!focused) return@drawBehind
                    // The overview's ring: RingStyle(2f, 999f), a 4 px band and its 30 px glow
                    val w = stagePx(4f, stage)
                    val pad = stagePx(2f, stage)
                    val r = size.height / 2f + pad
                    BlurredRoundRect().draw(this, -pad - w, -pad - w, size.width + pad + w, size.height + pad + w, r + w, colors.glow, stagePx(30f, stage), strokeWidth = w * 2f)
                    drawRoundRect(colors.accent, Offset(-pad - w / 2f, -pad - w / 2f),
                        androidx.compose.ui.geometry.Size(size.width + 2f * pad + w, size.height + 2f * pad + w),
                        androidx.compose.ui.geometry.CornerRadius(r + w / 2f), style = Stroke(w))
                },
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

/** The chapter's lessons as dots, the current one long. */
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

/** A chapter's title card: its number drawn big and hollow behind, the title, one line, and how many lessons it has. */
@Composable
internal fun TutorialChapterCard(key: Any, number: Int, label: String, title: String, note: String, lessons: String) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val entrance = rememberEntrance(key)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BasicText(number.toString(), Modifier.graphicsLayer {
            val p = EaseOut.transform(entrance().coerceIn(0f, 1f))
            alpha = .09f * p
            val s = 1.25f - .25f * p
            scaleX = s; scaleY = s
        }, style = TextStyle(color = colors.accent, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 420 else 620).tpx))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.px)) {
            TutorialKicker(label, Modifier.graphicsLayer { stagger(entrance(), 80f) })
            BasicText(title, Modifier.graphicsLayer { stagger(entrance(), 160f, 50f) },
                style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 72 else 104).tpx, textAlign = TextAlign.Center))
            BasicText(note, Modifier.widthIn(max = 1100.px).graphicsLayer { stagger(entrance(), 260f) },
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 34.tpx, textAlign = TextAlign.Center, lineHeight = 1.4.em))
            BasicText(lessons, Modifier.padding(top = 18.px).graphicsLayer { stagger(entrance(), 360f) },
                style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 24.tpx))
        }
    }
}

/** The choice card's title and its line, also measured by the input page's fit ([TutorialInputFit]). */
@Composable @ReadOnlyComposable
internal fun choiceTitleStyle() = TextStyle(color = LocalDelosColors.current.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 48.tpx)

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
    stack: TutorialInputFit.StackCard? = null, iconShare: Float = 1f, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    val corner = TutorialInputFit.CARD_CORNER * scale
    val padding = TutorialInputFit.CARD_PADDING * scale
    val shape = RoundedCornerShape(corner.px)
    Box(modifier.width((stack?.width ?: (TutorialInputFit.CARD_WIDTH * scale)).px)
        .height((stack?.height ?: (TutorialInputFit.CARD_HEIGHT * scale)).px)
        .focusRequester(requester)
        .focusEffects(onClick, corner = corner, focusScale = TutorialInputFit.LOOK.scale, onLookChange = { focused = it })
        .clip(shape).glass(colors.surface).border(1.px, colors.line, shape)) {
        Canvas(Modifier.fillMaxSize()) {
            if (focused) drawRect(Brush.radialGradient(listOf(colors.accent.copy(alpha = .16f), Color.Transparent), center = Offset(size.width * .25f, size.height * .3f), radius = size.maxDimension * .7f))
        }
        val iconColor = if (focused) colors.accent else colors.text2
        if (badge != null) TutorialChoiceBadge(badge, Modifier.align(Alignment.TopEnd).padding((TutorialInputFit.BADGE_INSET * scale).px))
        if (stack != null) {
            Symbol(icon, (TutorialInputFit.STACK_ICON * scale).tpx, iconColor, modifier = Modifier.offset(stack.icon.left.px, stack.icon.top.px), filled = focused)
            Column(Modifier.offset(stack.text.left.px, stack.text.top.px).width((stack.text.right - stack.text.left).px),
                verticalArrangement = Arrangement.spacedBy(TutorialInputFit.TEXT_GAP.px)) {
                BasicText(title, style = choiceTitleStyle())
                BasicText(note, style = choiceNoteStyle())
            }
        } else {
            Symbol(icon, (TutorialInputFit.CARD_ICON * scale * iconShare).tpx, iconColor, modifier = Modifier.padding(padding.px), filled = focused)
            Column(Modifier.align(Alignment.BottomStart).padding(padding.px), verticalArrangement = Arrangement.spacedBy(TutorialInputFit.TEXT_GAP.px)) {
                BasicText(title, style = choiceTitleStyle())
                BasicText(note, style = choiceNoteStyle())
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
    if (LocalReducedMotion.current) return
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
internal enum class GhostPath(val cycleMs: Int) {
    SWIPE_LEFT(2200), DOUBLE_TAP(2200), PULL_UP(2200), HOLD(2600), EDGE_RIGHT(2400), SWIPE_UP_BOTTOM(2400), TAP(1800);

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
            EDGE_RIGHT -> GhostState(-400f + 380f * ease((t - .2f) / .45f), 0f, fade(t, .05f, .8f), press = down(.15f, .68f))
            SWIPE_UP_BOTTOM -> GhostState(0f, 300f - 260f * ease((t - .2f) / .45f), fade(t, .05f, .8f), press = down(.15f, .68f))
            TAP -> GhostState(0f, 0f, fade(t, .05f, .7f), press = down(.3f, .4f))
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

/** A lesson page on a taller stage: the room its progress takes under the text and the lit stage (the progress and the gap above it). */
private const val LESSON_PROGRESS_ROOM = 54f

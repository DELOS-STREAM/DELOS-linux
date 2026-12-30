package com.limelight.shell.screens

import androidx.compose.animation.core.animateFloatAsState
import com.limelight.shell.ui.inPalette
import com.limelight.shell.ui.GlassRole
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import com.limelight.shell.data.DetailAgeRating
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.backdropBlur
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.px
import com.limelight.shell.ui.rememberTagInk
import com.limelight.shell.ui.tagRim
import com.limelight.shell.ui.stageUnit
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.tpx
import dev.chrisbanes.haze.HazeState
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.min

/** The small caps label over a value (`.eyebrow`): 15 px bold, tracked .16 em, in the accent color or dimmed. */
@Composable
internal fun OverviewEyebrow(text: String, color: Color, modifier: Modifier = Modifier, size: Int = 15, wrap: Boolean = false) {
    BasicText(
        text.uppercase(com.limelight.shell.platform.LocalConfiguration.current.locales[0]), modifier,
        maxLines = if (wrap) Int.MAX_VALUE else 1, overflow = if (wrap) TextOverflow.Clip else TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = size.tpx, letterSpacing = .16.em, lineHeight = if (wrap) 1.2.em else TextUnit.Unspecified),
    )
}

/** A section's heading (`.h-sec`): its icon in the second accent, the title in Unbounded, an optional count beside it. */
@Composable
internal fun SectionHeading(icon: String, title: String, count: Int? = null, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    Row(Modifier.padding(bottom = 28.px).then(modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
        Symbol(icon, 32.tpx, colors.accent2Text)
        BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx, letterSpacing = (-.005).em))
        if (count != null) OverviewEyebrow(count.toString(), colors.text3, Modifier.padding(start = 6.px))
    }
}

/** The look of a tag: a neutral one, or a genre in the game's hue (`.tag.g`). */
internal enum class TagLook { PLAIN, GENRE }

/** A tag (`.tag`): 40 px high, an optional icon, 19 px text. [onHero]: it lies on the game background itself, so its words follow it ([rememberTagInk]). */
@Composable
internal fun OverviewTag(icon: String?, label: String, look: TagLook = TagLook.PLAIN, hue: Float = 200f, onHero: Boolean = false) {
    val colors = LocalDelosColors.current
    val genre = look == TagLook.GENRE
    // A light theme's pill is a pale tint with dark words, as Home's genre pill (InfoRow.kt)
    val fill = if (!genre) Color.White.copy(alpha = .06f) else if (colors.dark) hsl(hue, 70f, 34f, .3f) else hsl(hue, 70f, 50f, .2f)
    val border = if (!genre) colors.line else hsl(hue, 70f, if (colors.dark) 55f else 40f, .5f)
    val words = if (!genre) colors.text2 else if (colors.dark) hsl(hue, 80f, 86f) else hsl(hue, 80f, 24f)
    val (measured, content) = if (onHero) rememberTagInk(words, fill, overview = true) else Modifier to words
    Row(
        // A TV draws the pill's plate in its shape, without a clip per tag (docs/gui/PERFORMANCE.md)
        measured.height(40.px).then(if (com.limelight.shell.ui.TvLook.on) Modifier.background(com.limelight.shell.ui.tvPlate(fill), CircleShape) else Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.BADGE, fill, CircleShape))
            .border(1.px, if (onHero) tagRim(border, content) else border, CircleShape).padding(horizontal = 16.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px),
    ) {
        if (icon != null) Symbol(icon, 23.tpx, if (genre || content != words) content else colors.accent2Text)
        BasicText(label, maxLines = 1, style = TextStyle(color = content, fontFamily = Figtree, fontSize = 20.tpx))
    }
}

/** Trailer tiles use the same optically centred play ink as the dock, over their own art. */
@Composable
internal fun TrailerPlayBadge(haze: HazeState, focused: Boolean) {
    val colors = LocalDelosColors.current
    val reduced = com.limelight.shell.ui.LocalReducedMotion.current
    val focus = animateFloatAsState(
        if (focused) 1f else 0f,
        if (reduced) tween(0) else spring(OverviewMotion.CHIP_DAMPING, OverviewMotion.stiffness(OverviewMotion.CHIP_RESPONSE)),
        label = "trailerBadgeFocus",
    )
    Box(Modifier.size(72.px).graphicsLayer {
        val scale = if (reduced) 1f else 1f + .08f * focus.value
        scaleX = scale
        scaleY = scale
    }) {
        Box(Modifier.fillMaxSize().glassHalo(CircleShape, haze).clip(CircleShape).glass(GlassRole.BADGE, Color.Black.copy(alpha = .20f), CircleShape, haze)
            .border(1.px, Color.White.copy(alpha = .18f), CircleShape))
        // The glow behind the glyph is a live blur: none on a TV
        if (!com.limelight.shell.ui.rememberTv()) CenteredGlyph(com.limelight.shell.ui.Symbols.PLAYER_PLAY, 32f, colors.accent, filled = true, centroid = true,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = .35f + .3f * focus.value.coerceIn(0f, 1f) }.blur(8.px))
        CenteredGlyph(com.limelight.shell.ui.Symbols.PLAYER_PLAY, 32f, colors.accent, filled = true, centroid = true,
            modifier = Modifier.fillMaxSize())
    }
}

/**
 * A rating ring (`.rating`): the arc fills on the ring's spring ([OverviewMotion.ring]) and the number counts up without overshooting
 * ([OverviewMotion.ringCount]) as [millis] (the ratings' clock) runs, ring [index] of the row, read while drawing; the ring grows into
 * place with its arc. [value] null draws the empty track with a dash. The label and [sub] stand beside it.
 */
@Composable
internal fun RatingRing(
    value: Double?, label: String, sub: String, color: Color, millis: () -> Float, index: Int, reduced: Boolean, size: Float = 104f,
) {
    val colors = LocalDelosColors.current
    val measurer = rememberTextMeasurer()
    val k = stageUnit()
    val valueStyle = TextStyle(color = if (value == null) colors.text3 else colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (size * if (value == null) .2f else .3f).tpx)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.px)) {
        Box(
            Modifier
                .size(size.px)
                .graphicsLayer {
                    val t = millis()
                    val s = OverviewMotion.ringScale(OverviewMotion.ring(t, index, reduced), reduced)
                    scaleX = s
                    scaleY = s
                    alpha = OverviewMotion.ringAlpha(t, reduced)
                }
                .drawWithCache {
                    var lastNumber = Long.MIN_VALUE
                    var numberLayout = measurer.measure("\u2014", valueStyle)
                    onDrawBehind {
                        val stroke = 8f * k
                        val radius = size * k / 2f - 8f * k
                        val topLeft = Offset(this.size.width / 2f - radius, this.size.height / 2f - radius)
                        drawCircle(Color.White.copy(alpha = .1f), radius, style = Stroke(stroke))
                        val t = millis()
                        val fill = OverviewMotion.ring(t, index, reduced)
                        if (value != null && fill > 0f) {
                            val sweep = min(360f, 360f * value.toFloat() / 100f * fill)
                            drawArc(color, -90f, sweep, false, topLeft, Size(radius * 2f, radius * 2f), style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                        val number = if (value == null) Long.MIN_VALUE else OverviewMotion.ringNumber(value, OverviewMotion.ringCount(t, index, reduced))
                        if (number != lastNumber) {
                            lastNumber = number
                            numberLayout = measurer.measure(number.toString(), valueStyle)
                        }
                        drawText(numberLayout, topLeft = Offset((this.size.width - numberLayout.size.width) / 2f, (this.size.height - numberLayout.size.height) / 2f))
                    }
                },
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.px)) {
        BasicText(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 24.tpx))
        BasicText(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 20.tpx))
        }
    }
}

/**
 * The header's ratings row (the two rings and the age rating): the items in order, [GAP] apart, each at its own width; one that does
 * not fit beside the ones before it starts a new line [LINE_GAP] below, so nothing is squeezed to the room that is left (a text
 * column a few pixels wide that breaks a word letter by letter). An item wider than the whole line has a line of its own and its
 * texts end in an ellipsis.
 */
internal object OverviewRatingsFit {
    const val GAP = 46f
    const val LINE_GAP = 24f

    /** The items of each line, by their [widths] in a row [width] wide with [gap] between neighbours (all in one unit). */
    fun lines(width: Float, widths: List<Float>, gap: Float = GAP): List<IntRange> {
        val lines = ArrayList<IntRange>()
        var start = 0
        var used = 0f
        for (i in widths.indices) {
            if (i > start && used + gap + widths[i] > width) {
                lines += start until i
                start = i
                used = widths[i]
            } else used = if (i == start) widths[i] else used + gap + widths[i]
        }
        if (widths.isNotEmpty()) lines += start until widths.size
        return lines
    }
}

/** Lays out [content] (the ratings) in lines as [OverviewRatingsFit.lines] breaks them, each item centred on its line's height. */
@Composable
internal fun RatingsFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val gap = OverviewRatingsFit.GAP.px
    val lineGap = OverviewRatingsFit.LINE_GAP.px
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val placeables = measurables.map { it.measure(androidx.compose.ui.unit.Constraints(maxWidth = width)) }
        val gapPx = gap.roundToPx()
        val lineGapPx = lineGap.roundToPx()
        val lines = OverviewRatingsFit.lines(width.toFloat(), placeables.map { it.width.toFloat() }, gapPx.toFloat())
        val heights = lines.map { line -> line.maxOf { placeables[it].height } }
        val height = heights.sum() + lineGapPx * (lines.size - 1).coerceAtLeast(0)
        val used = lines.maxOfOrNull { line -> line.sumOf { placeables[it].width } + gapPx * (line.count() - 1) } ?: 0
        layout(used.coerceAtMost(width), height) {
            var y = 0
            lines.forEachIndexed { n, line ->
                var x = 0
                for (i in line) {
                    placeables[i].place(x, y + (heights[n] - placeables[i].height) / 2)
                    x += placeables[i].width + gapPx
                }
                y += heights[n] + lineGapPx
            }
        }
    }
}

/** The badge colors of an age rating: PEGI's traffic lights, ESRB's white plate, a neutral plate for the others. */
private fun ageColors(rating: DetailAgeRating, colors: DelosColors): Pair<Color, Color> = when (rating.organization.uppercase(Locale.ROOT)) {
    "PEGI" -> when (rating.rating) {
        "3", "7" -> Color(0xFF74B72E)
        "12", "16" -> Color(0xFFF39200)
        else -> Color(0xFFE0322B)
    } to Color.White
    "ESRB" -> Color.White to Color(0xFF111111)
    else -> colors.surface3 to colors.text
}

/**
 * An age rating (`.age`): its badge, the organization and mark, the content descriptors under it. [rating] null: IGDB lists none
 * ([notRated] over [noRating]). [badgeScale] is read while drawing (the badge's pop).
 */
@Composable
internal fun AgeRatingView(rating: DetailAgeRating?, notRated: String, noRating: String, noDescriptors: String, badgeScale: () -> Float = { 1f }) {
    val colors = LocalDelosColors.current
    val pop = Modifier.graphicsLayer {
        val s = badgeScale()
        scaleX = s
        scaleY = s
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
        if (rating == null) {
            Box(pop.size(54.px).glassHalo(RoundedCornerShape(12.px)).clip(RoundedCornerShape(12.px)).glass(GlassRole.BADGE, Color.White.copy(alpha = .08f), RoundedCornerShape(12.px)), contentAlignment = Alignment.Center) {
                BasicText("\u2014", style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 20.tpx))
            }
            Column {
            BasicText(notRated, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 24.tpx))
            BasicText(noRating, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 17.tpx, lineHeight = 1.3.em))
            }
            return@Row
        }
        val (fill, ink) = ageColors(rating, colors)
        val esrb = rating.organization.equals("ESRB", ignoreCase = true)
        Box(
            pop.height(54.px).widthIn(min = 54.px).clip(RoundedCornerShape((if (esrb) 6 else 12).px)).background(fill).padding(horizontal = 8.px),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(rating.rating, maxLines = 1, style = TextStyle(color = ink, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 22.tpx))
        }
        Column(Modifier.widthIn(max = 520.px)) {
            BasicText("${rating.organization} ${rating.rating}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 24.tpx))
            BasicText(
                rating.descriptors.joinToString(", ").ifEmpty { noDescriptors }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 17.tpx, lineHeight = 1.3.em),
            )
        }
    }
}

/**
 * A number that counts up to [final] as [progress] goes from 0 to 1, read while drawing (a count-up never recomposes): it takes the
 * final text's size and draws the current value, formatted with as many decimals as [final] has.
 */
@Composable
internal fun CountText(final: String, value: Double, style: TextStyle, progress: () -> Float, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val locale = com.limelight.shell.platform.LocalConfiguration.current.locales[0]
    val decimals = remember(final) { final.reversed().takeWhile { it.isDigit() }.length.takeIf { final.any { c -> !c.isDigit() } } ?: 0 }
    val format = remember(locale, decimals) { NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = decimals; maximumFractionDigits = decimals } }
    val layout = remember(final, style) { measurer.measure(final, style) }
    Box(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                // The final text's baselines, so the count lines up with the unit beside it
                layout(
                    layout.size.width, layout.size.height,
                    mapOf(FirstBaseline to layout.firstBaseline.toInt(), LastBaseline to layout.lastBaseline.toInt()),
                ) { placeable.place(0, 0) }
            }
            .drawWithCache {
                var lastNumber = Double.NaN
                var numberLayout = layout
                val scale = Math.pow(10.0, decimals.toDouble())
                onDrawBehind {
                    val p = progress()
                    if (p >= 1f) drawText(layout) else {
                        val number = Math.rint(value * p * scale) / scale
                        if (number != lastNumber) {
                            lastNumber = number
                            numberLayout = measurer.measure(format.format(number), style)
                        }
                        drawText(numberLayout)
                    }
                }
            },
    )
}

/**
 * The overview's glass (`.glass`): the content behind blurred for real ([backdropBlur] over the page's backdrop, [haze]), the
 * light gradient on top, a hairline and the deep shadow.
 */
@Composable
internal fun Modifier.overviewGlass(haze: HazeState?, corner: Float): Modifier {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(corner.px)
    val k = stageUnit()
    val tint = if (colors.dark) colors.inPalette(Color(22, 32, 60)).copy(alpha = .46f) else colors.surface
    // A TV: a dense plate with its hairline, no blurred shadow (a 90 px blur per panel on every frame) and no clip: a rounded clip made
    // the Mali GPU mask every tag and badge drawn inside the panel (the Details box); the plate is drawn in its shape instead
    // (docs/gui/PERFORMANCE.md)
    if (com.limelight.shell.ui.rememberTv()) return this.background(tint.copy(alpha = .88f), shape).border(1.px, Color.White.copy(alpha = .1f), shape)
    return this
        // Large glass casts no shadow: its edge separates it (G1)
        .glassHalo(shape, haze)
        .clip(shape)
        .glass(GlassRole.PANEL, tint, shape, haze)
        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = .13f), .52f to Color.White.copy(alpha = .03f), 1f to Color.White.copy(alpha = .03f)))
        .border(1.px, Color.White.copy(alpha = .1f), shape)
}

/** With a mouse the pointer moving onto a part focuses it (without scrolling the page: [onHover] marks it). */
internal fun Modifier.hoverFocus(requester: FocusRequester, onHover: () -> Unit): Modifier = pointerInput(requester) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == PointerEventType.Enter && ControllerGlyphs.kind == InputKind.POINTER) {
                onHover()
                runCatching { requester.requestFocus() }
            }
        }
    }
}

/**
 * The text shadow of the header's lines and of Home's streaming time over the hero (`text-shadow: 0 2px 8px rgba(0,0,0,.6)`): all the
 * readability they get, no plate behind them. None in the light theme, whose text is dark: a dark shadow only smudges it.
 */
@Composable
internal fun headerShadow(): Shadow? = if (LocalDelosColors.current.dark) com.limelight.shell.ui.textShadow(.6f, 2f, 8f, stageUnit()) else null

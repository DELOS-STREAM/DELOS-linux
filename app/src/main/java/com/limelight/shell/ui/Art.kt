package com.limelight.shell.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** A CSS linear-gradient(angle, …) over a box of [size] at [origin]. */
fun cssLinearGradient(angleDeg: Float, size: Size, vararg stops: Pair<Float, Color>, origin: Offset = Offset.Zero): Brush {
    val a = Math.toRadians(angleDeg.toDouble())
    val dir = Offset(sin(a).toFloat(), -cos(a).toFloat())
    val half = (abs(size.width * dir.x) + abs(size.height * dir.y)) / 2f
    val center = origin + Offset(size.width / 2f, size.height / 2f)
    return Brush.linearGradient(*stops, start = center - dir * half, end = center + dir * half)
}

/** A CSS radial-gradient(circle at x y, …): the gradient ray reaches the farthest corner. */
fun cssRadialCircle(center: Offset, size: Size, vararg stops: Pair<Float, Color>): Brush {
    val r = max(max(hypot(center.x, center.y), hypot(size.width - center.x, center.y)),
        max(hypot(center.x, size.height - center.y), hypot(size.width - center.x, size.height - center.y)))
    return Brush.radialGradient(*stops, center = center, radius = r.coerceAtLeast(1f))
}

/**
 * [stops] (in order) for a Brush gradient, so it never has three or four intervals: Skia's GPU program for exactly those (the
 * intervals between the stops plus the flat ones Skia adds before a first stop above 0 and after a last stop below 1) comes out
 * wrong in 8×8-pixel blocks on some Vulkan drivers (RADV, Mesa 26.2, Steam Deck: DELOS-STREAM/DELOS-linux#12); two, and five or
 * more, are drawn right. The stops added lie on the gradient (in a flat interval where there is one, otherwise in the middle of
 * the widest), so it looks the same everywhere.
 */
fun blockSafeStops(vararg stops: Pair<Float, Color>): Array<out Pair<Float, Color>> {
    val start = if (stops.first().first > 0f) 1 else 0
    val intervals = stops.size - 1 + start + if (stops.last().first < 1f) 1 else 0
    if (intervals !in 3..4) return stops
    val list = ArrayList<Pair<Float, Color>>(stops.size + 4)
    if (start == 1) list.add(0f to stops.first().second)
    list.addAll(stops)
    if (stops.last().first < 1f) list.add(1f to stops.last().second)
    while (list.size - 1 < 5) {
        val width = { i: Int -> list[i + 1].first - list[i].first }
        val split = (0 until list.size - 1).filter { list[it].second == list[it + 1].second && width(it) > 0f }.maxByOrNull(width)
            ?: (0 until list.size - 1).maxBy(width)
        val (p0, c0) = list[split]
        val (p1, c1) = list[split + 1]
        // Skia interpolates the colours unpremultiplied, channel by channel: the middle of the line between them
        list.add(split + 1, (p0 + p1) / 2f to Color((c0.red + c1.red) / 2f, (c0.green + c1.green) / 2f, (c0.blue + c1.blue) / 2f,
            (c0.alpha + c1.alpha) / 2f))
    }
    return list.toTypedArray()
}

/**
 * The "Game info" chip on a focused cover's lower edge, centred (Home's `GameInfoHint`), as the cover's placeholder title sees it: its
 * [width] and [height] in px and how far it has faded in ([shown], 0..1). The chip records them; [PlaceholderArt] lifts its title clear of
 * it ([CoverChipClear]). [bottom]: the chip's distance from the cover's lower edge (stage px). The focused cover grows by [scale] about
 * ([originX], [originY]) (fractions of its size) while the chip does not, so the title works in the cover's own, unscaled space.
 */
@androidx.compose.runtime.Stable
class CoverChip(val bottom: Float, val scale: Float = 1f, val originX: Float = .5f, val originY: Float = .5f) {
    var width by androidx.compose.runtime.mutableIntStateOf(0)
    var height by androidx.compose.runtime.mutableIntStateOf(0)
    var shown: () -> Float = { 0f }
}

/** The focused cover's "Game info" chip, for the placeholder title under it; null on every other cover. */
val LocalCoverChip = androidx.compose.runtime.compositionLocalOf<CoverChip?> { null }

/**
 * A cover's placeholder title never runs under its "Game info" chip (2026-12-18: the chip covered "Elden Ring" on every shape). Pure, in
 * px measured from the cover's left and lower edges: each of the title's [lines] is its right end and its lower edge's height over the
 * cover's lower edge. A line that reaches within [gap] of the chip's start ([chipLeft]) and lies lower than [gap] over the chip's top
 * ([chipTop]) lifts the whole title until it clears the chip; a title that ends before the chip, or a cover without a chip, stays where
 * it is (the 16:9 look of a short title is unchanged).
 */
object CoverChipClear {
    /** The air between the title and the chip (stage px). */
    const val GAP = 12f

    fun lift(lines: List<Pair<Float, Float>>, chipLeft: Float, chipTop: Float, gap: Float): Float =
        lines.filter { (right, _) -> right + gap > chipLeft }.maxOfOrNull { (_, bottom) -> chipTop + gap - bottom }?.coerceAtLeast(0f) ?: 0f

    /**
     * The chip's start and its top's height over the lower edge (px) in the space of a cover [width] × [height] that the focus grows by
     * [CoverChip.scale] about its origin: the chip, [chipWidth] × [chipHeight] px, stands centred [bottomPx] over the unscaled cover's
     * lower edge.
     */
    fun chipInCover(chip: CoverChip, width: Float, height: Float, chipWidth: Float, chipHeight: Float, bottomPx: Float): Pair<Float, Float> {
        val ox = chip.originX * width
        val oy = chip.originY * height
        val left = ox + ((width - chipWidth) / 2f - ox) / chip.scale
        val top = oy + (height - bottomPx - chipHeight - oy) / chip.scale
        return left to height - top
    }
}

/** The first color (hue) of a game's placeholder art, from its name; the second is 35° further. */
fun placeholderHue(name: String): Float = ((name.hashCode() and 0x7fffffff) % 360).toFloat()

/**
 * Procedural placeholder art for a game (the prototype's `.art`): used as cover and game background
 * until the SteamGridDB images exist. [hue] and [hue2] are the two colors of the game.
 */
@Composable
fun PlaceholderArt(
    hue: Float,
    hue2: Float,
    icon: String,
    modifier: Modifier = Modifier,
    /** Glyph size, distance from the right edge (negative = overflowing) and top in stage pixels / fraction. */
    glyphSize: Float = 320f,
    glyphRight: Float = -36f,
    glyphTop: Float = .24f,
    glyphAlpha: Float = .16f,
    /** Left out on a cover too small to read it ([CoverTitle.shown]). */
    title: String? = null,
    titleSize: Float = 34f,
    titleInset: Float = 26f,
    titleBottom: Float = 26f,
    subtitle: String? = null,
    /** A small cover: the title is set smaller, down to [CoverTitle.MIN_FIT] of [titleSize], until its longest word fits a line, so no word is broken ([CoverTitle]). */
    titleFit: Boolean = false,
) {
    BoxWithConstraints(
        modifier.drawBehind {
            drawRect(cssLinearGradient(165f, size, 0f to hsl(hue, 58f, 24f), 1f to hsl(hue2, 50f, 10f)))
            drawRect(cssRadialCircle(Offset(size.width * .18f, size.height * .92f), size, 0f to hsl(hue, 85f, 48f, .9f), .58f to hsl(hue, 85f, 48f, 0f)))
            drawRect(cssRadialCircle(Offset(size.width * .74f, size.height * .22f), size, 0f to hsl(hue2, 90f, 66f, .95f), .42f to hsl(hue2, 90f, 66f, 0f)))
        }
    ) {
        Symbol(
            icon,
            size = glyphSize.tpx,
            color = Color.White.copy(alpha = glyphAlpha),
            filled = true,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = (-glyphRight).px, y = maxHeight * glyphTop),
        )
        if (title != null && CoverTitle.shown(constraints.maxWidth / (LocalStage.current.dpPerPx * LocalDensity.current.density))) {
            // CSS text-shadow 0 4px 24px: blur 24 = 2 sigma; Android's shadow radius ≈ (sigma - 0.5) / 0.577
            val k = LocalStage.current.dpPerPx * LocalDensity.current.density
            val titleShadow = textShadow(.45f, 4f, 20f, k)
            val measurer = rememberTextMeasurer()
            val fullSize = titleSize.tpx
            val room = constraints.maxWidth - 2f * titleInset * k
            val fitted = if (!titleFit) titleSize else remember(title, titleSize, room, measurer) {
                val style = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = fullSize)
                val widest = title.split(' ').maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
                CoverTitle.fitSize(titleSize, room, widest.toFloat())
            }
            // The focused cover's "Game info" chip: the title rises clear of it as the chip fades in, only where it would run under it
            val chip = LocalCoverChip.current
            var layout by remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            val coverWidth = constraints.maxWidth.toFloat()
            val coverHeight = constraints.maxHeight.toFloat()
            val clear = if (chip == null) null else remember(chip, coverWidth, coverHeight, k, titleInset, titleBottom) {
                androidx.compose.runtime.derivedStateOf {
                    val text = layout
                    if (text == null || chip.width == 0) 0f else {
                        val (chipLeft, chipTop) = CoverChipClear.chipInCover(chip, coverWidth, coverHeight, chip.width.toFloat(), chip.height.toFloat(), chip.bottom * k)
                        CoverChipClear.lift(
                            (0 until text.lineCount).map { i -> titleInset * k + text.getLineRight(i) to titleBottom * k + text.size.height - text.getLineBottom(i) },
                            chipLeft, chipTop, CoverChipClear.GAP * k,
                        )
                    }
                }
            }
            val lift = if (chip == null || clear == null) Modifier else Modifier.graphicsLayer { translationY = -clear.value * chip.shown() }
            Column(Modifier.align(Alignment.BottomStart).then(lift).padding(start = titleInset.px, end = titleInset.px, bottom = titleBottom.px)) {
                if (subtitle != null) {
                    BasicText(
                        subtitle.uppercase(),
                        style = TextStyle(color = Color.White.copy(alpha = .8f), fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .1.em),
                        modifier = Modifier.padding(bottom = 30.px),
                    )
                }
                BasicText(
                    title,
                    style = TextStyle(
                        color = Color.White, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = fitted.tpx,
                        lineHeight = 1.05.em, shadow = titleShadow,
                    ),
                    onTextLayout = { if (chip != null) layout = it },
                )
            }
        }
    }
}

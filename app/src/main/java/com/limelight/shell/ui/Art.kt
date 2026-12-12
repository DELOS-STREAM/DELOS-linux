package com.limelight.shell.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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
    title: String? = null,
    titleSize: Float = 34f,
    titleInset: Float = 26f,
    titleBottom: Float = 26f,
    subtitle: String? = null,
    /** A small cover (a compact stage's): the title is set smaller, down to 0.4 of [titleSize], until its longest word fits a line, so no word is broken. */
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
        if (title != null) {
            // CSS text-shadow 0 4px 24px: blur 24 = 2 sigma; Android's shadow radius ≈ (sigma - 0.5) / 0.577
            val k = LocalStage.current.dpPerPx * LocalDensity.current.density
            val titleShadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 4f * k), 20f * k)
            val measurer = rememberTextMeasurer()
            val fullSize = titleSize.tpx
            val room = constraints.maxWidth - 2f * titleInset * k
            val fitted = if (!titleFit) titleSize else remember(title, titleSize, room, measurer) {
                val style = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = fullSize)
                val widest = title.split(' ').maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
                // 3 % of the room stay free: the word laid out at the smaller size is a pixel or two wider than the measurement scaled down
                titleSize * (if (widest <= 0) 1f else (room * .97f - 1f) / widest).coerceIn(.4f, 1f)
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = titleInset.px, end = titleInset.px, bottom = titleBottom.px)) {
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
                )
            }
        }
    }
}

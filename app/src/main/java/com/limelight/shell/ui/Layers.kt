package com.limelight.shell.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import com.limelight.shell.SideMenuSwipe
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.roundToInt
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.GlassDefaults
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * The animated background as a blur source, for glass that stays on (the focused settings row, the top
 * bar); overlays blur the whole screen through their own state instead.
 */
val LocalBackdropHaze = androidx.compose.runtime.staticCompositionLocalOf<HazeState?> { null }

/**
 * The animated background exactly as the shell draws it this frame (the hero at the user's blur, playing when animated, the
 * lights, the vignette), recorded once and drawn again by a page that covers the screen but continues the same background (the
 * game overview, [drawBackdropMirror]): the same render node drawn twice, no second hero, decoder or blur.
 */
@Stable
class BackdropMirror internal constructor(internal val layer: GraphicsLayer) {
    internal var coordinates: LayoutCoordinates? = null
}

val LocalBackdropMirror = staticCompositionLocalOf<BackdropMirror?> { null }

@Composable
fun rememberBackdropMirror(): BackdropMirror {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropMirror(layer) }
}

/**
 * Records the background drawn by this element into [mirror] (and draws it as before). On a TV the layer is an offscreen texture
 * (`TvLook`): game info draws this background a second time over the first, and the texture makes both copies one blit each instead of
 * the game background and its overlay twice; it is rendered again only when the background changes (docs/gui/PERFORMANCE.md).
 */
fun Modifier.backdropMirrorSource(mirror: BackdropMirror): Modifier = this
    .onGloballyPositioned { mirror.coordinates = it }
    .drawWithContent {
        if (TvLook.on) mirror.layer.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
        mirror.layer.record { this@drawWithContent.drawContent() }
        drawLayer(mirror.layer)
    }

/**
 * Draws [mirror] where the shell's background lies on screen. [anchor] is an element that does not move with this one's own
 * transforms (a parallax may move and zoom the mirror like any picture drawn here).
 */
fun Modifier.drawBackdropMirror(mirror: BackdropMirror?, anchor: () -> LayoutCoordinates?): Modifier =
    if (mirror == null) this else drawBehind {
        val source = mirror.coordinates?.takeIf { it.isAttached }
        val here = anchor()?.takeIf { it.isAttached }
        val at = if (source != null && here != null) here.localPositionOf(source, Offset.Zero) else Offset.Zero
        translate(at.x, at.y) { drawLayer(mirror.layer) }
    }

/**
 * Blur of the content behind an overlay, with a tint; the tint alone below Android 12. On a TV the stronger tint alone too (owner,
 * 2026-11-30): what lies behind a menu or a loader stays put under the tint instead of being blurred on every frame
 * (docs/gui/PERFORMANCE.md).
 */
@Composable
fun Modifier.backdropBlur(haze: HazeState, radius: Float, tint: Color): Modifier {
    val context = com.limelight.shell.platform.LocalContext.current
    // A dark plate under the overlay: at least 60 %, the tint 35 points denser, at most 92 % (a transparent tint becomes black)
    if (androidx.compose.runtime.remember(context) { isTvDevice(context) }) return background(tvPlate(tint))
    val r = radius.px
    return hazeBlur(
        HazeInput.Sources(haze),
        style = HazeBlurStyle {
            blurRadius(r)
            noiseFactor(0f)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            fallbackColorEffect(HazeColorEffect.tint(denseTint(tint)))
        },
    )
}

/**
 * Glass by size (docs/DESIGN_SYSTEM.md G1; owner, 2026-12-19): the size class alone chooses the glass, 1:1 with DELOS for Apple's
 * `GlassRole` (`Glass.swift`). Small elements are Haze's clear glass, which refracts what lies behind and keeps it visible; large
 * surfaces that hold text to read are Haze's regular glass, which blurs it.
 */
enum class GlassRole(internal val large: Boolean, internal val pressable: Boolean) {
    /** Small and pressable (circles, round buttons, pills, tabs, key caps): clear glass that lights up under a finger. */
    CONTROL(large = false, pressable = true),

    /** Small and read only (badges, info pills, chips over cover art, PIN digit boxes): clear glass. */
    BADGE(large = false, pressable = false),

    /** Large (hint bubbles, help panels and docks, cards, dialogs, sheets, menus, the side menu, the top navigation): regular glass. */
    PANEL(large = true, pressable = false),
}

/**
 * The share of a palette surface tint's alpha laid over its glass, ONE for every role (owner, 2026-12-19: 0.5; the glass gives the
 * readability, never a covering tint, never per element). Apple's `GlassShare`. Deliberately coloured glass (accent and status pills,
 * the dark navy over cover art, genre chips) keeps its own colour ([paletteTint]).
 */
internal const val GLASS_TINT_SHARE = .5f

/**
 * True over the stream's video (Apple's `glassOverMedia`, `Glass.swift:29`): live glass there is tinted with the palette's scrim token at
 * [GLASS_TINT_SHARE] of the given tint's alpha instead of with the tint itself (G1, "Over the stream's video"). The stream menu provides it.
 */
val LocalGlassOverMedia = staticCompositionLocalOf { false }

/**
 * The fill live glass lays over itself here: over the stream's video the scrim at the one share of [tint]'s alpha ([LocalGlassOverMedia]),
 * else [tint]. Small glass lifts the scrim to [GLASS_LIFT_MEDIA] (half its saturation), as Liquid Glass lifts what it shows: measured on the
 * iPad's stream menu (2026-12-19), its tiles over a dark game read 7 levels lighter than the picture beside them (28 over 21), where the
 * dark scrim alone left them 60 % darker than the picture.
 */
@Composable
private fun glassTint(tint: Color, large: Boolean): Color =
    if (LocalGlassOverMedia.current) mediaGlassTint(tint, LocalDelosColors.current.scrim, large) else tint

/** [glassTint] over the stream's video: [scrim] at the one share of [tint]'s alpha, lifted for small glass. */
internal fun mediaGlassTint(tint: Color, scrim: Color, large: Boolean): Color {
    val shared = scrim.copy(alpha = tint.alpha * GLASS_TINT_SHARE)
    return if (large) shared else lifted(shared, GLASS_LIFT_MEDIA)
}

/** The lightness (HSL) small glass over the stream's video lifts the scrim to, see [glassTint]. */
internal const val GLASS_LIFT_MEDIA = .15f

/** Whether [tint] is one of the palette's surface tokens (any alpha), the tint [GLASS_TINT_SHARE] applies to. */
internal fun paletteTint(tint: Color, colors: DelosColors): Boolean =
    listOf(colors.surface, colors.surface2, colors.surface3).any { it.red == tint.red && it.green == tint.green && it.blue == tint.blue }

/** What a glass surface draws on this device and in this place (see [glass]). */
internal enum class GlassLook {
    /** A TV: the dense plate ([tvPlate]), no live effect at all. */
    PLATE,

    /** No source to sample (inside an overlay, on the game overview's page, inside large glass): the tint alone. */
    TINT,

    /** No live effect here (Android before 12, Battery Saver, a software renderer): the tint made denser ([denseTint]). */
    DENSE,

    /** Haze glass over the source. */
    GLASS,
}

internal fun glassLook(tv: Boolean, hasSource: Boolean, live: Boolean): GlassLook = when {
    tv -> GlassLook.PLATE
    !hasSource -> GlassLook.TINT
    !live -> GlassLook.DENSE
    else -> GlassLook.GLASS
}

/** A tint standing in for a blur: 35 points denser, at most 92 % (a transparent tint becomes a dark veil, never opaque). */
internal fun denseTint(tint: Color): Color = tint.copy(alpha = (tint.alpha + .35f).coerceAtMost(.92f))

/** The fill [role] lays over its glass: the surface's [tint] at the role's share of its alpha. */
internal fun GlassRole.overTint(tint: Color): Color = tint.copy(alpha = tint.alpha * GLASS_TINT_SHARE)

/**
 * The iPad calibration (G1 Gaps; 2026-12-19, measured on the Start screen of both in the dark theme): Apple's Liquid Glass lifts what it
 * shows (the PC circle +8.6 L*, the PC settings pill +11, the PC card +10 over the background beside it), Haze's glass does not, so a
 * dark navy surface at [GLASS_TINT_SHARE] left the glass as dark as the background (−0.5 L* circle, +1.5 pill). Over Haze glass a palette
 * surface tint is therefore laid in its own hue at no less than its size class's lightness, still at the one share: small glass quieter
 * ([GLASS_LIFT_SATURATION]: the iPad's lift there is a nearly grey blue), large glass in the tint's full colour (the iPad's help panel is
 * b* −5.9 over a b* −7 background; at half the saturation the Odin's was −4.0, a grey that read warm, at full −6.6). A light theme's
 * surfaces are lighter already and stay as they are.
 */
internal fun GlassRole.paletteOverTint(tint: Color): Color =
    overTint(if (large) lifted(tint, GLASS_LIFT_LARGE, saturation = 1f) else lifted(tint, GLASS_LIFT_SMALL))

/** The lightness (HSL) a palette tint over Haze's clear glass (small) and regular glass (large) is raised to, see [paletteOverTint]. */
internal const val GLASS_LIFT_SMALL = .43f
internal const val GLASS_LIFT_LARGE = .22f

/** How much of a palette tint's saturation small glass's lifted tint keeps: the iPad's small glass lifts toward a quieter colour. */
internal const val GLASS_LIFT_SATURATION = .5f

/** [tint] in its own hue and alpha at HSL [lightness] with [saturation] of its saturation, if it is darker; else [tint]. */
internal fun lifted(tint: Color, lightness: Float, saturation: Float = GLASS_LIFT_SATURATION): Color {
    val r = tint.red; val g = tint.green; val b = tint.blue
    val max = maxOf(r, g, b); val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (l >= lightness) return tint
    val d = max - min
    val s = if (d == 0f) 0f else d / (1f - kotlin.math.abs(2f * l - 1f))
    val h = when {
        d == 0f -> 0f
        max == r -> 60f * (((g - b) / d) % 6f)
        max == g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }
    return Color.hsl((h + 360f) % 360f, (s * saturation).coerceIn(0f, 1f), lightness, tint.alpha)
}

/**
 * The [haloLine] of glass in [shape] over [source] wherever [glass] draws Haze glass (not on a TV, not as a plain tint): put it before the
 * surface's clip, with the glass's shape and source.
 */
@Composable
fun Modifier.glassHalo(shape: Shape, source: HazeState? = LocalBackdropHaze.current): Modifier {
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = androidx.compose.runtime.remember(context) { isTvDevice(context) }
    return if (glassLook(tv, source != null, !tv && liveBlurAllowed(context)) == GlassLook.GLASS) haloLine(shape, LocalStage.current.dpPerPx, glassHaloColor()) else this
}

/**
 * Liquid Glass's dark hairline just outside its edge (G1 "A dark hairline outside the edge"; measured, 2026-12-29): a thin dark line
 * at the left and right of every glass shape, fading out along the corners; the top and bottom have none. In stage px at [dpPerPx]
 * ([glassLinePx]), in [color] ([glassHaloColor]). It lies outside the shape, so it is drawn before the
 * surface's clip ([glassHalo]); the outline and the brush are built once per size, no blur.
 */
internal fun Modifier.haloLine(shape: Shape, dpPerPx: Float, color: Color): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
    val w = glassLinePx(HALO_WIDTH, dpPerPx)
    val body = (shape as? CaretShape)?.body(size)
        ?: CaretBody(0f, size.width, (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f)
    val brush = haloBrush(body, w, color, dpPerPx)
    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * w)
    onDrawBehind {
        clipPath(path, androidx.compose.ui.graphics.ClipOp.Difference) { drawPath(path, brush, style = stroke) }
    }
}

/**
 * The [haloLine] of a contour that changes while it is drawn (the stream popover's card, whose caret glides): drawn from [path] each time,
 * round the card's [body], at [alpha], outside the path only, in stage px at [dpPerPx] like [haloLine].
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHaloLine(path: androidx.compose.ui.graphics.Path, body: CaretBody, alpha: Float, dpPerPx: Float, color: Color) {
    val w = glassLinePx(HALO_WIDTH, dpPerPx)
    clipPath(path, androidx.compose.ui.graphics.ClipOp.Difference) {
        drawPath(path, haloBrush(body, w, color, dpPerPx), alpha = alpha, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * w))
    }
}

/** The body of a card without its caret, px of its box: from [left] to [right], its corners' radius [corner]. */
internal class CaretBody(val left: Float, val right: Float, val corner: Float)

/** The outline of a card with a caret, whose [body] can lie inside its box (a caret at a side). */
internal interface CaretShape : Shape {
    fun body(size: androidx.compose.ui.geometry.Size): CaretBody
}

/**
 * The halo's darkness across a shape's [body]: full along the straight sides (and a caret beyond them), gone before the corners' middle, so
 * the top and bottom edges stay clear at every width. A line made wider than [HALO_WIDTH] for a coarse screen ([glassLinePx]) is as much lighter.
 */
private fun androidx.compose.ui.unit.Density.haloBrush(body: CaretBody, w: Float, color: Color, dpPerPx: Float): androidx.compose.ui.graphics.Brush {
    val line = color.copy(alpha = color.alpha * (HALO_WIDTH * dpPerPx * density / w).coerceAtMost(1f))
    val width = (body.right - body.left).coerceAtLeast(1f) + 2f * w
    val side = w / width
    val reach = (side + HALO_FADE * body.corner / width).coerceIn(side, .5f)
    return androidx.compose.ui.graphics.Brush.horizontalGradient(
        0f to line, side to line, reach to line.copy(alpha = 0f), (1f - reach) to line.copy(alpha = 0f), (1f - side) to line, 1f to line,
        startX = body.left - w, endX = body.right + w,
    )
}

/** The halo of glass here: over the stream's picture ([LocalGlassOverMedia]) [GLASS_HALO_MEDIA], else the theme's. */
@Composable
internal fun glassHaloColor(): Color = if (LocalGlassOverMedia.current) GLASS_HALO_MEDIA else LocalDelosColors.current.halo

/** The halo's width in stage px: the iPad's one pixel (0.5 pt, 0.096 mm) in its real size on the Odin. */
private const val HALO_WIDTH = 1.5f

/** The halo at its sides in a dark theme: Apple's glass takes 62 to 70 % of a background as dark as the app's (levels 13 to 64). */
internal val GLASS_HALO = Color.Black.copy(alpha = .65f)

/** The halo over the stream's picture: Apple's glass takes less of a brighter background, 50 % of a middle one (level 128). */
internal val GLASS_HALO_MEDIA = Color.Black.copy(alpha = .5f)

/** The halo in a light theme, only a hint of a line: Apple's light glass takes 10 % (clear) to 15 % (regular) there. */
internal val GLASS_HALO_LIGHT = Color.Black.copy(alpha = .1f)

/** How far in from each side the halo fades out, as a share of the corner's radius: a tenth is left at the corner's middle, as on the iPad. */
private const val HALO_FADE = .33f

/**
 * [stagePx] stage px of a glass edge line ([haloLine], the [bezelGlow]'s white edge) in pixels at [dpPerPx] dp per stage px, never under
 * [MIN_GLASS_LINE]. The edge is drawn to the stage like the glass it outlines, so it keeps its share of the glass at every density
 * (owner, 2026-12-19, DESIGN_SYSTEM Lessons: at the Steam Deck's density 1 the 1 dp edge and halo were one pixel, 1.5 stage px against the
 * Odin's 2.3, a thin stair-stepped line that read weaker than the Odin's).
 */
internal fun androidx.compose.ui.unit.Density.glassLinePx(stagePx: Float, dpPerPx: Float): Float =
    (stagePx * dpPerPx * density).coerceAtLeast(MIN_GLASS_LINE)

/** The thinnest glass edge line in pixels: a pixel and a half, so its anti-aliased curve never thins to a stair-stepped single pixel. */
private const val MIN_GLASS_LINE = 1.5f

/**
 * Glass of [role] in [shape] over [source] with the DELOS [tint] (G1). [source] is what it refracts or blurs: the animated background
 * ([LocalBackdropHaze]) on a page, the screen's haze under an overlay, a picture's own haze over that picture. Without a source (inside
 * an overlay, which turns the background source off; a chip inside large glass) it is [tint] alone: never glass in glass. A TV keeps its
 * dense plate ([tvPlate]); where live blur cannot run (Android before 12, Battery Saver, Skiko's software renderer) the tint is 35 points
 * denser, as before. The regular glass's shade follows the DELOS theme, not the system's. Over the stream's video live glass takes the
 * scrim's tint ([LocalGlassOverMedia], [glassTint]). [selection] picks among [source]'s layers: by default those behind the glass (Haze's
 * Behind: inside a layer of [source], only the layers under that one).
 */
@Composable
fun Modifier.glass(
    role: GlassRole, tint: Color, shape: RoundedCornerShape, source: HazeState? = LocalBackdropHaze.current,
    selection: HazeSourceSelection = HazeSourceSelection.Behind,
): Modifier {
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = androidx.compose.runtime.remember(context) { isTvDevice(context) }
    val look = glassLook(tv, source != null, !tv && liveBlurAllowed(context))
    val overMedia = look == GlassLook.GLASS && LocalGlassOverMedia.current
    val fill = if (overMedia) glassTint(tint, role.large) else tint
    return when (look) {
        GlassLook.PLATE -> background(tvPlate(fill))
        GlassLook.TINT -> background(fill)
        GlassLook.DENSE -> background(denseTint(fill))
        GlassLook.GLASS -> {
            val colors = LocalDelosColors.current
            val dark = colors.dark
            val palette = !overMedia && paletteTint(fill, colors)
            val light = LocalGlassLight.current
            if (light.moves) androidx.compose.runtime.DisposableEffect(light) {
                light.shown()
                onDispose { light.hidden() }
            }
            val dpPerPx = LocalStage.current.dpPerPx
            val style = remember(role, fill, shape, dark, palette, light, dpPerPx) { glassStyle(role, fill, shape, dark, dpPerPx, palette, light) }
            hazeGlass(HazeInput.Sources(source!!, selection), style).bezelGlow(shape, role.large, light, dpPerPx)
        }
    }
}

/**
 * A large glass surface (a panel, a dialog's card, the side menu's box): its [glassHalo], its clip to [shape] and PANEL [glass] of [tint] over
 * [source]. A TV draws its plate in the shape without the clip: a rounded clip makes the GPU mask every element drawn inside it, on every
 * frame the panel redraws, a focus move in it too (docs/gui/PERFORMANCE.md). So the content has to stay inside the shape by itself, by its padding.
 */
@Composable
internal fun Modifier.glassPanel(tint: Color, shape: RoundedCornerShape, source: HazeState? = LocalBackdropHaze.current): Modifier =
    if (rememberTv()) background(tvPlate(tint), shape) else glassHalo(shape, source).clip(shape).glass(GlassRole.PANEL, tint, shape, source)

/**
 * Liquid Glass's bezel on the iPad: a soft light band along the inside of the edge, brightest where the edge faces the light
 * ([GlassLight]: the top and bottom at rest), never dark. Haze widens its rim light only through its edge softness, which also fades the
 * glass's own fill at the edge into a dark band, so the band is drawn here: [BEZEL_STEPS] strokes of the outline clipped to the shape,
 * each wider and fainter, under a gradient along the light's axis. The light is read while drawing: a tilt redraws, never recomposes.
 * [shape] is the glass's outline (a card's with its caret too); [large]: the glass's size class (G1); its depth and edge are in stage px at
 * [dpPerPx] ([glassLinePx]).
 */
internal fun Modifier.bezelGlow(shape: Shape, large: Boolean, light: GlassLight, dpPerPx: Float): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
    val depth = (if (large) BEZEL_DEPTH_LARGE else BEZEL_DEPTH) * dpPerPx * density
    val alpha = if (large) BEZEL_LARGE else BEZEL_SMALL
    val side = BEZEL_SIDES
    val half = size.minDimension / 2f
    val edgeStroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * glassLinePx(EDGE_LIGHT_WIDTH, dpPerPx))
    var at: Offset? = null
    var brush: androidx.compose.ui.graphics.Brush? = null
    onDrawWithContent {
        val p = light.position.value
        if (p != at) {
            at = p
            val len = kotlin.math.sqrt(p.x * p.x + p.y * p.y)
            val ax = if (len > 0f) p.x / len else 0f
            val ay = if (len > 0f) p.y / len else -1f
            // Along the light's axis across the surface: full on the light's side, [BEZEL_FAR] on the far side, [side] across the middle
            val reach = kotlin.math.abs(ax) * size.width / 2f + kotlin.math.abs(ay) * size.height / 2f
            val edge = (half / (2f * reach)).coerceAtMost(.5f)
            val c = center
            brush = androidx.compose.ui.graphics.Brush.linearGradient(
                0f to Color.White, edge to Color.White.copy(alpha = side), (1f - edge) to Color.White.copy(alpha = side), 1f to Color.White.copy(alpha = BEZEL_FAR),
                start = Offset(c.x + ax * reach, c.y + ay * reach), end = Offset(c.x - ax * reach, c.y - ay * reach),
            )
        }
        clipPath(path) {
            // The white edge itself, on the light's side and faint on the far side: it travels round the glass with the light
            drawPath(path, brush!!, alpha = if (large) EDGE_LIGHT_LARGE else EDGE_LIGHT_SMALL, style = edgeStroke)
            for (i in 1..BEZEL_STEPS) {
                drawPath(path, brush!!, alpha = alpha / BEZEL_STEPS,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * depth * i / BEZEL_STEPS))
            }
        }
        drawContent()
    }
}

/** The strokes of a [bezelGlow]: enough for a smooth ramp at a few pixels a step. */
private const val BEZEL_STEPS = 4

/** How deep a bezel reaches into small and large glass in stage px (the iPad's: some 6 pt into the PC settings pill; 6 and 8 dp on the Odin). */
private const val BEZEL_DEPTH = 13.8f
private const val BEZEL_DEPTH_LARGE = 18.4f

/** A bezel's light at the edge, white's alpha, on small and large glass; its sides keep [BEZEL_SIDES] of it. */
private const val BEZEL_SMALL = .076f
private const val BEZEL_LARGE = .054f
private const val BEZEL_SIDES = .25f

/**
 * The moving white edge drawn with the bezel (Haze's own rim stays only a faint static base, [RIM_SMALL]): width in stage px (1 dp on the
 * Odin) and white's alpha on the light's side.
 */
private const val EDGE_LIGHT_WIDTH = 2.3f
private const val EDGE_LIGHT_SMALL = .26f
private const val EDGE_LIGHT_LARGE = .18f

/** The bezel's share on the side away from the light: the light's side is brighter, so a tilt visibly moves the glow round the glass. */
private const val BEZEL_FAR = .4f

/**
 * Large glass (G1) in a card's outline with its caret (a hint's pointer, a menu's caret), ONE glass in that one contour (owner, 2026-12-19:
 * a caret of another material read as a piece stuck onto the card). [outline] gives the contour for this box's size, read while drawing.
 * Haze's glass takes only corner shapes, so the glass fills the whole box ([SquareShape]) and this box's clip cuts it to [outline]: blur,
 * tone and [tint] run across the caret's base unchanged. Haze's own edge (rim light, edge shadow, specular, Fresnel lift, lens) would follow
 * the box, not the contour, so this glass has none ([OutlineGlassEdgeless]); its edge is the [bezelGlow] along [outline], over [fill] (the
 * card's own gradient, if it has one), and the rim its owner strokes on the contour. Live glass has the dark [haloLine] outside the contour
 * (not clipped: this box must not lie inside its card's clip); [halo] false where the card's frame draws it already, outside its clip (the
 * hint's [liquidGlass]). Where live glass cannot run, the look of [glass] in the contour. Fills its box: put it first in the card's [Box]
 * with what draws over the glass after it.
 */
@Composable
fun BoxScope.CaretCardGlass(outline: (androidx.compose.ui.geometry.Size) -> Shape, tint: Color, source: HazeState?,
                            fill: androidx.compose.ui.graphics.Brush? = null, halo: Boolean = true) {
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = androidx.compose.runtime.remember(context) { isTvDevice(context) }
    val contour = remember(outline) { SizedShape(outline) }
    val clipped = Modifier.matchParentSize().graphicsLayer { shape = contour; clip = true }
    val filled = if (fill == null) Modifier else Modifier.background(fill)
    when (val look = glassLook(tv, source != null, !tv && liveBlurAllowed(context))) {
        GlassLook.GLASS -> {
            val colors = LocalDelosColors.current
            val dark = colors.dark
            // Over the stream's video the scrim's tint, never lifted as a palette surface is
            val overMedia = LocalGlassOverMedia.current
            val palette = !overMedia && paletteTint(tint, colors)
            val light = LocalGlassLight.current
            if (light.moves) androidx.compose.runtime.DisposableEffect(light) {
                light.shown()
                onDispose { light.hidden() }
            }
            val dpPerPx = LocalStage.current.dpPerPx
            val over = glassTint(tint, large = true)
            val style = remember(over, dark, palette, dpPerPx) { glassStyle(GlassRole.PANEL, over, SquareShape, dark, dpPerPx, palette).then(OutlineGlassEdgeless) }
            if (halo) Box(Modifier.matchParentSize().haloLine(contour, dpPerPx, glassHaloColor()))
            Box(clipped.hazeGlass(HazeInput.Sources(source!!), style))
            Box(clipped.then(filled).bezelGlow(contour, large = true, light, dpPerPx))
        }
        else -> Box(clipped.background(when (look) {
            GlassLook.PLATE -> tvPlate(tint)
            GlassLook.TINT -> tint
            else -> denseTint(tint)
        }).then(filled))
    }
}

/** [CaretCardGlass]'s glass without Haze's own edge, which would follow the glass's box: no rim light, edge shadow, specular, lift or lens. */
private val OutlineGlassEdgeless: dev.chrisbanes.haze.glass.GlassStyleScope.() -> Unit = {
    rimHighlight(0f, 0.dp, 0f)
    edgeShadow(Color.Transparent)
    specularIntensity(0f)
    ambientResponse(0f)
    optics { copy(refractionStrength = 0f, refractionDetailIntensity = 0f) }
}

/** A contour that depends on its size ([CaretCardGlass]'s outline) as a [Shape]. */
private class SizedShape(private val of: (androidx.compose.ui.geometry.Size) -> Shape) : CaretShape {
    override fun body(size: androidx.compose.ui.geometry.Size): CaretBody = (of(size) as? CaretShape)?.body(size) ?: CaretBody(0f, size.width, 0f)

    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                               density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline =
        of(size).createOutline(size, layoutDirection, density)
}

/**
 * Regular glass's chroma in a dark theme: neutral (Haze's `regularDark` boosts it ×1.25, which let a bright Home colour the glass, unlike
 * the iPad's), written by [glassStyle] and the caret.
 */
private const val DARK_CHROMA = 1f

/** The glass's specular highlight and Fresnel lift, toned down to the iPad's Liquid Glass (Haze's defaults are .48–.55 and .08–.15). */
private const val GLASS_SPECULAR = .18f
private const val GLASS_SPECULAR_LARGE = .09f
private const val GLASS_SPECULAR_EXPONENT = 14f
private const val GLASS_AMBIENT = .04f

/**
 * Haze's rim light (G1): only a faint static base of the edge, a [RIM_WIDTH] band along the light's line with [RIM_SIDES] of it at the sides.
 * The bright edge that travels with the light, and the soft light inside it, are the [bezelGlow]'s; never Haze's edge softness, which
 * fades the glass's fill at the edge into a dark band.
 */
private const val RIM_SMALL = .06f
private const val RIM_LARGE = .05f
private const val RIM_SIDES = .2f

/** The rim light's width in stage px (1 dp on the Odin), as wide as the [bezelGlow]'s white edge over it. */
private const val RIM_WIDTH = EDGE_LIGHT_WIDTH

/**
 * Large glass's blur (owner, 2026-12-19: the help panel blurred so strongly nothing behind it could be recognised; the iPad's shows the
 * background's lines as soft shapes). Haze's Regular grows it with the surface to 25 dp; 2 dp matches the iPad's help panel on the Odin.
 */
private val PANEL_BLUR = 2.dp

/** Clear glass's edge lens, calmer than Haze's (.85, 56 dp): the background bends at the rim without bright loops. */
private const val CLEAR_REFRACTION = .5f
private val CLEAR_DISPLACEMENT = 24.dp

/** The Haze style of [role] (see [glass]); its rim is in stage px at [dpPerPx] (LocalStage). */
internal fun glassStyle(role: GlassRole, tint: Color, shape: RoundedCornerShape, dark: Boolean, dpPerPx: Float, palette: Boolean = true,
                        light: GlassLight = StaticGlassLight): GlassStyle {
    val over = if (palette) role.paletteOverTint(tint) else tint
    return (if (role.large) GlassStyle.regular else GlassStyle.clear).then {
        // Regular's shade follows the DELOS theme (Haze reads the system's): its dark response in a dark theme, its light one else
        if (role.large) {
            if (dark) { contrast(-.31f); whitePoint(-.23f); chromaMultiplier(DARK_CHROMA) }
            else { contrast(GlassDefaults.contrast); whitePoint(GlassDefaults.whitePoint); chromaMultiplier(GlassDefaults.chromaMultiplier) }
        }
        shape(shape)
        tint(over)
        // The iPad's edge (owner, 2026-12-19): DELOS's own 1 px line (the `line` token), no Haze outline, a thin rim light brightest at the
        // top and bottom, the specular highlight where the edge faces the [light] (it follows the device's tilt), the bezel glow inside
        edgeOutline(Color.Transparent, 0.dp)
        rimHighlight(if (role.large) RIM_LARGE else RIM_SMALL, (RIM_WIDTH * dpPerPx).dp, RIM_SIDES)
        specularIntensity(if (role.large) GLASS_SPECULAR_LARGE else GLASS_SPECULAR)
        specularExponent(GLASS_SPECULAR_EXPONENT)
        lightPosition(light)
        if (role.large) optics { copy(blurRadius = OpticalSizeValue.Fixed(PANEL_BLUR)) }
        ambientResponse(GLASS_AMBIENT)
        // The iPad's glass is nowhere darker inside its edge (measured, 2026-12-29)
        edgeShadow(Color.Transparent)
        chromaticAberrationStrength(0f)
        if (!role.large) {
            // Clear glass without its white lift and with a calm edge lens: the refraction stays, the bright loops round a small circle go
            whitePoint(0f)
            contrast(0f)
            chromaMultiplier(1f)
            optics { copy(refractionStrength = CLEAR_REFRACTION, refractionDisplacement = CLEAR_DISPLACEMENT, refractionDetailIntensity = 0f) }
        }
        if (role.pressable) pressed {
            lightingIntensity(1f)
            refractionMultiplier(1.08f)
            whitePointDelta(.04f)
        }
    }
}

/**
 * The plate a TV draws in place of glass: [tint] laid over the theme's background color, at 60–92 % (the tint 35 points denser).
 * A light, thin tint (a white glass chip) thus stays a dark plate with a lighter cast instead of turning white.
 */
@Composable
internal fun tvPlate(tint: Color): Color {
    val bg = LocalDelosColors.current.bg
    return androidx.compose.ui.graphics.lerp(bg, tint.copy(alpha = 1f), tint.alpha).copy(alpha = (tint.alpha + .35f).coerceIn(.6f, .92f))
}

/**
 * Dims and slightly blurs the screen under a menu (`#scrim`); a tap outside closes the menu. The [light] scrim of the
 * context menu only dims (26 %, no blur): the tiles beside its card stay readable. While a touch drag moves the side menu,
 * [progress] is its opening progress: the scrim follows it instead of fading in and out.
 */
@Composable
fun Scrim(visible: Boolean, light: Boolean, haze: HazeState, progress: (() -> Float)? = null, onDismiss: () -> Unit) {
    val colors = LocalDelosColors.current
    // The scrim that fades out is the one that faded in
    var shownLight by remember { mutableStateOf(light) }
    if (visible) shownLight = light
    AnimatedVisibility(
        visible,
        enter = if (progress != null) EnterTransition.None else fadeIn(tween(Motion.SCRIM, easing = Motion.Ease)),
        exit = if (progress != null) ExitTransition.None else fadeOut(tween(Motion.EXIT, easing = Motion.Ease)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (progress != null) Modifier.graphicsLayer { alpha = progress().coerceIn(0f, 1f) } else Modifier)
                .then(if (shownLight) Modifier.background(LightScrim) else Modifier.backdropBlur(haze, 6f, colors.scrim))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }
}

private val LightScrim = Color(4, 8, 16).copy(alpha = .26f)

/** Square glass: a panel or a band reaching the edges (the side menu, a caption band at the bottom of a tile). */
internal val SquareShape = RoundedCornerShape(0f)

/**
 * Keeps the focus inside an open layer: D-pad moves cannot leave it while [active]. Once the layer
 * closes (still animating out) the trap is released, so the focus can return to the screen.
 */
@Composable
internal fun Modifier.focusTrap(active: Boolean): Modifier {
    val current by rememberUpdatedState(active)
    return focusProperties { onExit = { if (current) cancelFocusChange() } }.focusGroup().rowNavScope()
}

/** The side menu's [SideMenuStyle] on this stage and device (a TV, `isTvDevice`, always gets the box). */
@Composable
internal fun sideMenuStyle(): SideMenuStyle {
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = remember(context) { isTvDevice(context) }
    return SideMenuStyle.of(tv, LocalStage.current)
}

/**
 * How far a touch drag moves the side menu from closed to open, in pixels of the window: the right edge of its frame (the edge
 * panel's width, the box's gap and width), what the drag measures its travel against (`TopNav.swift · dragOffset`).
 */
@Composable
fun sideMenuTravelPx(need: Float): Float = with(LocalDensity.current) { sideMenuStyle().frame(LocalStage.current, need).right.px.toPx() }

/**
 * The side menu (left menu button), from the left: profile header and quick settings. The edge panel slides in on the left edge; on
 * a TV and in a large window the floating glass box materialises instead ([SideMenuStyle], [sideBoxEnter]).
 * [header] and [content] are supplied by the shell; the first focusable of [content] should use
 * [firstFocus]. While a touch drag moves the menu, [drag] is its opening progress (0 closed, 1 open, a little more when
 * pulled further): the panel follows it instead of its enter and exit transitions. [haze] is the whole screen (the edge panel's
 * glass); [backdrop] the shell's background alone (`LocalBackdropHaze`), the box's glass source, null on a TV.
 */
@Composable
fun SideMenuLayer(
    visible: Boolean,
    haze: HazeState,
    need: Float,
    backdrop: HazeState?,
    drag: (() -> Float)? = null,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.(firstFocus: FocusRequester) -> Unit,
) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = remember(context) { isTvDevice(context) }
    val stage = LocalStage.current
    val style = SideMenuStyle.of(tv, stage)
    // A compact stage's hints start left of the panel's right edge: the panel ends above the hint bar there, so nothing lies under the hints.
    val footer = if (stage.compact) ScreenFooter.HINT_BAR else ScreenFooter.EDGE
    val panelBottom = if (stage.compact) ScreenInsets.footer(footer, stage.safe.bottom) else 0f
    val box = SideMenuStyle.BOX.frame(stage, need, panelBottom)
    // The box scales around its left middle: the layer it animates is the frame's size at the stage's top left, the box offset in it
    val boxOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, (box.top + box.height / 2) / box.height)
    AnimatedVisibility(
        visible,
        enter = when {
            drag != null -> EnterTransition.None
            style == SideMenuStyle.BOX -> sideBoxEnter(reduced, tv, boxOrigin)
            else -> sideEnter(reduced)
        },
        exit = when {
            drag != null -> ExitTransition.None
            style == SideMenuStyle.BOX -> sideBoxExit(reduced, tv, boxOrigin)
            else -> sideExit(reduced)
        },
    ) {
        val first = remember { FocusRequester() }
        InitialFocus(first)
        if (style == SideMenuStyle.BOX) {
            SideMenuBox(visible, backdrop, box, drag, blur = !reduced && !tv, first, header, content)
            return@AnimatedVisibility
        }
        // The edge panel covers the status bar (and, elsewhere, the hint bar): its content keeps the content area's gap from the edges it
        // reaches, the cutout included (docs/DESIGN_SYSTEM.md L1–L2)
        val bottom = panelBottom.px
        val area = stage.contentArea(ScreenHeader.EDGE, footer)
        val width = sideMenuWidth(need, stage.stageWidth, stage.safe.left).px
        // The panel reaches this far past the left edge, so a panel pulled beyond fully open shows more of itself, never a gap
        val overhang = (SIDE_MENU_WIDTH * SideMenuSwipe.RUBBER).px
        Box(
            Modifier
                .offset {
                    val p = drag?.invoke() ?: 1f
                    IntOffset(((p - 1f).coerceAtMost(SideMenuSwipe.RUBBER) * width.toPx() - overhang.toPx()).roundToInt(), 0)
                }
                .padding(bottom = bottom)
                .fillMaxHeight()
                .width(width + overhang),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .focusTrap(visible)
                    .glass(GlassRole.PANEL, colors.surface3, SquareShape, haze)
                    .padding(start = overhang + (SIDE_MENU_PADDING + stage.safe.left).px, end = SIDE_MENU_PADDING.px, top = area.top.px,
                        bottom = (area.bottom - panelBottom).px),
                verticalArrangement = Arrangement.spacedBy(10.px),
            ) {
                EntranceScope {
                    header()
                    content(first)
                }
            }
            // border-right: 1px line
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(1.px).background(colors.line))
        }
    }
}

/**
 * The side menu as a rounded glass box floating at [frame] (stage pixels; [SideMenuStyle.BOX]), on exactly the settings help panel's glass
 * (owner, 2026-12-20; `SettingsScreen.kt · SettingsPanelFrame`): PANEL glass tinted `surface` over the shell's background alone
 * ([backdrop]), so the screen's own elements behind it (the start screen's circles) are covered by the blurred background, not seen
 * through the glass as they are with the whole screen as its source. Inside the safe area already, so its
 * content keeps [SIDE_MENU_PADDING] on all four sides (`SideMenuStyle.swift · contentInsets`). A drag moves it by the right edge of its
 * frame from fully off the left edge (0) to a damped pull past open, as the edge panel. With [blur] it sharpens from [SideMenuStyle.BOX_BLUR]
 * as it materialises and blurs again as it dissolves (`TopNav.swift · SideBoxMaterialize`; never on a TV or with reduced motion).
 */
@Composable
private fun androidx.compose.animation.AnimatedVisibilityScope.SideMenuBox(
    visible: Boolean,
    backdrop: HazeState?,
    frame: SideMenuFrame,
    drag: (() -> Float)?,
    blur: Boolean,
    first: FocusRequester,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.(firstFocus: FocusRequester) -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val shape = RoundedCornerShape(SideMenuStyle.BOX.cornerRadius.px)
    val sharpness = if (blur) transition.animateFloat(
        transitionSpec = {
            if (targetState == androidx.compose.animation.EnterExitState.Visible) androidx.compose.animation.core.spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS)
            else tween(Motion.EXIT, easing = Motion.In)
        },
        label = "sideBoxBlur",
    ) { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f } else null
    val left = frame.left.px
    val top = frame.top.px
    val right = frame.right.px
    Box(
        Modifier
            .offset {
                val p = drag?.invoke() ?: 1f
                IntOffset((left.toPx() + (p - 1f).coerceAtMost(SideMenuSwipe.RUBBER) * right.toPx()).roundToInt(), top.roundToPx())
            }
            .size(frame.width.px, frame.height.px)
            .then(if (sharpness == null) Modifier else Modifier.graphicsLayer {
                val radius = (1f - sharpness.value.coerceIn(0f, 1f)) * SideMenuStyle.BOX_BLUR * stage.dpPerPx * density
                renderEffect = if (radius > .5f) androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Decal) else null
            })
            .focusTrap(visible)
            .glassPanel(colors.surface, shape, backdrop)
            .border(1.px, colors.line, shape),
    ) {
        Column(
            Modifier.fillMaxSize().padding(SIDE_MENU_PADDING.px),
            verticalArrangement = Arrangement.spacedBy(10.px),
        ) {
            EntranceScope {
                header()
                content(first)
            }
        }
    }
}

/**
 * The scrolling rows of the side menu. The scroll area and its fade layer are [GLOW_SIDE] / [GLOW_VERTICAL] larger than their place on each
 * side (overdraw, the content padded by the same), so the focus scale, ring and glow of the first, last and widest row are never cut by
 * the scroll container or the fade layer. The fade sits at the place's edges and only exists while there is more to scroll that way; the
 * focused row is scrolled clear of it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <K : Any> ColumnScope.SideMenuScroll(navigation: FocusedListNavigation<K>, content: @Composable ColumnScope.() -> Unit) {
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val sideScroll = rememberScrollState()
    val bringIntoView = rememberMarginBringIntoView(sideScroll, before = (40f + GLOW_VERTICAL) * k, after = (56f + GLOW_VERTICAL) * k, stagePx = k)
    val shows = sideScroll.edgeShows()
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
        SettingRowList(
            Modifier.weight(1f).overdraw(GLOW_SIDE.px, GLOW_VERTICAL.px).fadeMask(
                stage, vertical = true,
                startClear = GLOW_VERTICAL, startSolid = GLOW_VERTICAL + 16f,
                endSolid = GLOW_VERTICAL + 40f, endClear = GLOW_VERTICAL, startShow = shows.start, endShow = shows.end,
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .focusedListBoundary(navigation)
                    .smoothWheelScrolling(sideScroll)
                    .verticalScroll(sideScroll)
                    .padding(horizontal = (14f + GLOW_SIDE).px, vertical = (18f + GLOW_VERTICAL).px),
                verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px),
                content = content,
            )
        }
    }
}

private const val GLOW_SIDE = 40f
private const val GLOW_VERTICAL = 56f

/** Soft gradient used behind the side menu avatar placeholder. */
fun avatarBrush(hue: Float): Brush = Brush.linearGradient(listOf(hsl(hue, 80f, 60f), hsl(hue + 40f, 70f, 40f)))

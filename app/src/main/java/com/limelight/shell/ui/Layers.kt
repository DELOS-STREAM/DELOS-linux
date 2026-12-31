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
import androidx.compose.ui.layout.onSizeChanged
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
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import kotlin.math.pow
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

    /** Large (hint bubbles, help panels and docks, cards, windows, sheets, menus, the side menu, the top navigation): regular glass. */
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

/** The fill live glass lays over itself here: over the stream's video the scrim at the one share of [tint]'s alpha ([LocalGlassOverMedia]), else [tint]. */
@Composable
private fun glassTint(tint: Color): Color =
    if (LocalGlassOverMedia.current) mediaGlassTint(tint, LocalDelosColors.current.scrim) else tint

/** [glassTint] over the stream's video: [scrim] at the one share of [tint]'s alpha. */
internal fun mediaGlassTint(tint: Color, scrim: Color): Color = scrim.copy(alpha = tint.alpha * GLASS_TINT_SHARE)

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
 * at the left and right of every glass shape, fading out along the corners; the top and bottom have none. In stage px at [dpPerPx],
 * in [color] ([glassHaloColor]). It lies outside the shape, so it is drawn before the
 * surface's clip ([glassHalo]); the outline and the brush are built once per size, no blur.
 */
internal fun Modifier.haloLine(shape: Shape, dpPerPx: Float, color: Color): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    if (shape !is CaretShape && size.width > 0f) {
        // A plain rounded shape: one thin stroke outside it, which Skia draws fainter under a pixel; no clip that could break it
        val w = HALO_WIDTH * dpPerPx * density
        val corner = ((outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f) + w / 2f
        val brush = haloBrush(CaretBody(0f, size.width, corner), w, color)
        val around = androidx.compose.ui.geometry.Size(size.width + w, size.height + w)
        return@drawWithCache onDrawBehind {
            drawRoundRect(brush, Offset(-w / 2f, -w / 2f), around, androidx.compose.ui.geometry.CornerRadius(corner), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
        }
    }
    val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
    val w = HALO_WIDTH * dpPerPx * density
    val body = (shape as? CaretShape)?.body(size)
        ?: CaretBody(0f, size.width, (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f)
    val brush = haloBrush(body, w, color)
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
    val w = HALO_WIDTH * dpPerPx * density
    clipPath(path, androidx.compose.ui.graphics.ClipOp.Difference) {
        drawPath(path, haloBrush(body, w, color), alpha = alpha, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * w))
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
 * the top and bottom edges stay clear at every width.
 */
private fun haloBrush(body: CaretBody, w: Float, line: Color): androidx.compose.ui.graphics.Brush {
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

/** The halo's width in stage px: the iPad's one pixel, half a point. Under a pixel of the screen it is drawn fainter, never wider. */
private const val HALO_WIDTH = .5f * GLASS_POINT

/** The halo at its sides in a dark theme: Apple's glass takes 62 to 70 % of a background as dark as the app's (levels 13 to 64). */
internal val GLASS_HALO = Color.Black.copy(alpha = .65f)

/** The halo over the stream's picture: Apple's glass takes less of a brighter background, 50 % of a middle one (level 128). */
internal val GLASS_HALO_MEDIA = Color.Black.copy(alpha = .5f)

/** The halo in a light theme, only a hint of a line: Apple's light glass takes 10 % (clear) to 15 % (regular) there. */
internal val GLASS_HALO_LIGHT = Color.Black.copy(alpha = .1f)

/** How far in from each side the halo fades out, as a share of the corner's radius: a tenth is left at the corner's middle, as on the iPad. */
private const val HALO_FADE = .33f

/**
 * [stagePx] stage px of a glass edge line (the [edgeLight]) in pixels at [dpPerPx] dp per stage px, never under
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
    val fill = if (overMedia) glassTint(tint) else tint
    return when (look) {
        GlassLook.PLATE -> background(tvPlate(fill))
        GlassLook.TINT -> background(fill)
        GlassLook.DENSE -> background(denseTint(fill))
        GlassLook.GLASS -> {
            val colors = LocalDelosColors.current
            val dark = colors.dark
            // Over the video the share is in the scrim already
            val over = if (!overMedia && paletteTint(fill, colors)) role.overTint(fill) else fill
            val light = LocalGlassLight.current
            if (light.moves) androidx.compose.runtime.DisposableEffect(light) {
                light.shown()
                onDispose { light.hidden() }
            }
            val dpPerPx = LocalStage.current.dpPerPx
            val input = HazeInput.Sources(source!!, selection)
            val underLight = overMedia && !role.large
            val floor = remember(role, over, dark, colors.text2) { if (role.large && !dark) LensGlass.floor(over, colors.text2) else 0f }
            if (lensGlassRuns) {
                val unit = GLASS_POINT * dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
                val press = rememberGlassPress(role)
                val style = remember(role, over, shape, dark, light, unit, press, underLight, floor) { LensStyle(role.large, dark, over, shape, unit, light, press, underLight, floor = floor) }
                lensGlass(style, input)
            } else {
                val style = remember(role, shape, dark, dpPerPx, floor) { glassStyle(role, shape, dark, dpPerPx, floor) }
                hazeGlass(input, style, performanceMode = if (role.large) null else dev.chrisbanes.haze.HazePerformanceMode.Quality)
                    .edgeLight(shape, role.large, light, dpPerPx, over, if (underLight) 1f else 1f - over.alpha, knees = role.large && dark)
            }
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

/** The glass of a window over the screen's content (a dialog, a filter, an offer, a sheet, the side menu) in [shape] over [source], in the one tint of them all ([windowTint]). */
@Composable
internal fun Modifier.glassWindow(shape: RoundedCornerShape, source: HazeState?, still: Color = LocalDelosColors.current.surface3): Modifier =
    glassPanel(windowTint(still), shape, source)

/**
 * The tint of a window's glass, one for all of them: `surface3`, the side menu's (owner, 2026-12-30: its colour is right). Over glass that sees
 * the dim it is the more coloured and more readable one: `surface`, the thinner token, lets more of the picture's own colour through. Where no live glass runs, the [still] token the window always had.
 */
@Composable
internal fun windowTint(still: Color = LocalDelosColors.current.surface3): Color = if (windowLook() == GlassLook.GLASS) LocalDelosColors.current.surface3 else still

/**
 * The glass's edge light along [shape] where [LensGlass] does not draw it (Haze's glass on Android 12, a card in a contour with its caret):
 * one point of light along the inside of the edge and a glow that fades over eight, added to the picture; full where the edge faces the light
 * or turns its back to it ([GlassLight]: the top and bottom at rest), none at the sides. [tint], if given, is laid under it, and [strength] is
 * what a tint over the light leaves of it. [knees]: the tone Haze cannot give dark regular glass, its brightest parts held back
 * ([GLASS_KNEES]). The light is read while drawing: a tilt redraws, never recomposes. Lengths are in stage px at [dpPerPx].
 */
internal fun Modifier.edgeLight(shape: Shape, large: Boolean, light: GlassLight, dpPerPx: Float, tint: Color? = null, strength: Float = 1f, knees: Boolean = false): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
    val point = GLASS_POINT * dpPerPx * density
    val corner = (shape as? CaretShape)?.body(size)?.corner ?: (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.y ?: 0f
    val edge = LensGlass.edge(large)
    val width = glassLinePx(GLASS_POINT, dpPerPx)
    val line = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * width)
    // The mean of the line's two halves, as much fainter as a coarse screen draws it wider
    val lineAlpha = (edge[0] * .72f * point / width * strength).coerceIn(0f, 1f)
    var at: Offset? = null
    var lineBrush: androidx.compose.ui.graphics.Brush? = null
    var glowBrush: androidx.compose.ui.graphics.Brush? = null
    onDrawWithContent {
        val p = light.position.value
        if (p != at) {
            at = p
            val far = p.getDistance()
            val toward = if (far > 0f) p / far else Offset(0f, -1f)
            lineBrush = edgeBrush(toward, corner, 2)
            glowBrush = edgeBrush(toward, corner, 6)
        }
        if (knees) for ((level, share) in GLASS_KNEES) drawPath(path, Color(level, level, level), alpha = share, blendMode = androidx.compose.ui.graphics.BlendMode.Darken)
        if (tint != null && tint.alpha > 0f) drawPath(path, tint)
        clipPath(path) {
            for ((reach, share) in GLOW_STEPS) {
                drawPath(path, glowBrush!!, alpha = edge[1] * share * strength, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * GLOW_DEPTH * point * reach), blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
            }
            drawPath(path, lineBrush!!, alpha = lineAlpha, style = line, blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
        }
        drawContent()
    }
}

/** White along the axis [toward] the light, falling over the [corner] with the [power] of how much the edge faces it; the same from both ends. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.edgeBrush(toward: Offset, corner: Float, power: Int): androidx.compose.ui.graphics.Brush {
    val reach = (kotlin.math.abs(toward.x) * size.width + kotlin.math.abs(toward.y) * size.height) / 2f
    val r = (corner / (2f * reach).coerceAtLeast(1f)).coerceIn(.0001f, .5f)
    val stops = EDGE_TURN.map { turn -> turn * r to Color.White.copy(alpha = (1.0 - turn).pow(power).toFloat()) }
    return androidx.compose.ui.graphics.Brush.linearGradient(
        *(stops + stops.reversed().map { (stop, color) -> 1f - stop to color }).toTypedArray(), start = center + toward * reach, end = center - toward * reach,
    )
}

/** How far round a corner the edge light is set: shares of the corner's radius along the light's axis. */
private val EDGE_TURN = listOf(0f, .12f, .25f, .4f, .6f, .8f, 1f)

/** How deep the glow reaches, points; its strokes: the share of that depth and of the light each has, together the measured fall-off. */
private const val GLOW_DEPTH = 8f
private val GLOW_STEPS = listOf(1f to .06f, .75f to .09f, .56f to .12f, .44f to .13f, .34f to .14f, .25f to .22f, .19f to .24f)

/** Dark regular glass's knees on Haze: above each level this share of the rest is taken away. */
private val GLASS_KNEES = listOf(101 to .37f, 158 to 1f)

/**
 * Large glass (G1) in a card's outline with its caret (a hint's pointer, a menu's caret), ONE glass in that one contour (owner, 2026-12-19:
 * a caret of another material read as a piece stuck onto the card). [outline] gives the contour for this box's size, read while drawing.
 * Haze's glass takes only corner shapes, so the glass fills the whole box ([SquareShape]) and this box's clip cuts it to [outline]: blur,
 * tone and [tint] run across the caret's base unchanged. Haze's own edge (rim light, edge shadow, specular, Fresnel lift, lens) would follow
 * the box, not the contour, so this glass has none ([OutlineGlassEdgeless]); its edge is the [edgeLight] along [outline], over [fill] (the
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
            val overMedia = LocalGlassOverMedia.current
            val light = LocalGlassLight.current
            if (light.moves) androidx.compose.runtime.DisposableEffect(light) {
                light.shown()
                onDispose { light.hidden() }
            }
            val dpPerPx = LocalStage.current.dpPerPx
            val fillTint = glassTint(tint)
            val over = if (!overMedia && paletteTint(tint, colors)) GlassRole.PANEL.overTint(tint) else fillTint
            if (halo) Box(Modifier.matchParentSize().haloLine(contour, dpPerPx, glassHaloColor()))
            val input = HazeInput.Sources(source!!)
            val floor = remember(over, dark, colors.text2) { if (dark) 0f else LensGlass.floor(over, colors.text2) }
            if (lensGlassRuns) {
                val unit = GLASS_POINT * dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
                Box(clipped.lensGlass(remember(over, dark, unit, floor) { LensStyle(true, dark, over, SquareShape, unit, StaticGlassLight, edges = false, floor = floor) }, input))
                Box(clipped.then(filled).edgeLight(contour, large = true, light, dpPerPx, strength = 1f - over.alpha))
            } else {
                val style = remember(dark, dpPerPx, floor) { glassStyle(GlassRole.PANEL, SquareShape, dark, dpPerPx, floor).then(OutlineGlassEdgeless) }
                Box(clipped.hazeGlass(input, style))
                Box(clipped.edgeLight(contour, large = true, light, dpPerPx, over, 1f - over.alpha, knees = dark).then(filled))
            }
        }
        else -> Box(clipped.background(when (look) {
            GlassLook.PLATE -> tvPlate(tint)
            GlassLook.TINT -> tint
            else -> denseTint(tint)
        }).then(filled))
    }
}

/** [CaretCardGlass]'s Haze glass without the lens, which would follow the glass's box. */
private val OutlineGlassEdgeless: dev.chrisbanes.haze.glass.GlassStyleScope.() -> Unit = { optics { copy(refractionStrength = 0f) } }

/** A contour that depends on its size ([CaretCardGlass]'s outline) as a [Shape]. */
private class SizedShape(private val of: (androidx.compose.ui.geometry.Size) -> Shape) : CaretShape {
    override fun body(size: androidx.compose.ui.geometry.Size): CaretBody = (of(size) as? CaretShape)?.body(size) ?: CaretBody(0f, size.width, 0f)

    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                               density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline =
        of(size).createOutline(size, layoutDirection, density)
}

/**
 * Regular glass's blur on Haze ([glassStyle]; [LensGlass.sigma] says the same) as Haze's radius by its shortest side, both in stage px, level before the first and after the last point (owner, 2026-12-30:
 * Apple's rule for all glass). Measured on his iPad: the sigma is 0 at 64 pt, rises evenly to 8.7 pt at 160 pt and stays there; 1 pt is 1.433
 * stage px, a sigma .577 of Haze's radius and half a pixel. One curve for every regular glass; no kind and no element has a blur of its own: a
 * fixed 2 dp, once the help panel's, had left the filter and the side menu as clear as a pill.
 */
internal val PANEL_BLUR = listOf(92f to .6f, 109f to 3.4f, 120f to 4.3f, 143f to 7.1f, 181f to 13.5f, 209f to 18f, 229f to 20.7f)

/** [PANEL_BLUR] for Haze, at [dpPerPx] dp a stage px. */
private fun panelBlur(dpPerPx: Float): OpticalSizeValue<androidx.compose.ui.unit.Dp> =
    OpticalSizeValue.Responsive(PANEL_BLUR.map { (side, radius) -> dev.chrisbanes.haze.glass.OpticalSizePoint((side * dpPerPx).dp, (radius * dpPerPx).dp) })

/** The lens on Haze: its own fit of the measured one, in points ([GLASS_POINT]), so it has the same share of an element as [LensGlass]'s. */
private const val LENS_STRENGTH = .85f
private const val LENS_DISPLACEMENT = 56f
private const val LENS_WIDTH = 28f

/**
 * The Haze style of [role] (see [glass]) where [LensGlass] cannot run (Android 12): the nearest Haze comes to it. The [edgeLight] draws the
 * tint and the light; [floor]: a light theme's darkest tone ([LensGlass.floor]). Lengths at [dpPerPx] (LocalStage).
 */
internal fun glassStyle(role: GlassRole, shape: RoundedCornerShape, dark: Boolean, dpPerPx: Float, floor: Float): GlassStyle {
    fun points(v: Float) = (v * GLASS_POINT * dpPerPx).dp
    return (if (role.large) GlassStyle.regular else GlassStyle.clear).then {
        shape(shape)
        tint(Color.Transparent)
        when {
            !role.large -> { whitePoint(.177f); contrast(.159f); chromaMultiplier(1.03f) }
            dark -> { whitePoint(.052f); contrast(-.153f); chromaMultiplier(1.4f) }
            else -> { whitePoint(maxOf(.408f, floor)); contrast(0f); chromaMultiplier(1.3f) }
        }
        optics {
            copy(
                refractionStrength = LENS_STRENGTH, refractionDisplacement = points(LENS_DISPLACEMENT),
                refractionProfile = dev.chrisbanes.haze.glass.RefractionProfile.Edge(points(LENS_WIDTH)), refractionDetailIntensity = 0f,
                // Blurred alone (depth 1): Haze's Regular lays a third of the sharp picture over a small one's blur. Clear glass has no blur
                depth = OpticalSizeValue.Fixed(if (role.large) 1f else 0f), blurRadius = if (role.large) panelBlur(dpPerPx) else OpticalSizeValue.Fixed(0.dp),
            )
        }
        // No edge of Haze's own: its soft one fades the glass into the bare picture
        edgeSoftness(0.dp)
        edgeOutline(Color.Transparent, 0.dp)
        edgeShadow(Color.Transparent)
        rimHighlight(0f, 0.dp, 0f)
        specularIntensity(0f)
        ambientResponse(0f)
        chromaticAberrationStrength(0f)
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
 * Dims the screen under a menu or a window (`#scrim`); a tap outside closes it. The screen stays sharp: only the window's own glass blurs
 * (owner, 2026-12-30: a glass that blurs what is behind it over a screen that is blurred as a whole made no sense), and that glass sees the
 * dim ([WindowDim]). The [light] scrim of the context menu dims less (26 %): the tiles beside its card stay readable. While a touch drag moves
 * the side menu, [progress] is its opening progress: the scrim follows it instead of fading in and out. A TV keeps its dense plate.
 */
@Composable
fun Scrim(visible: Boolean, light: Boolean, haze: HazeState, progress: (() -> Float)? = null, onDismiss: () -> Unit) {
    val scrim = LocalDelosColors.current.scrim
    // The scrim that fades out is the one that faded in
    var shownLight by remember { mutableStateOf(light) }
    if (visible) shownLight = light
    val color = if (shownLight) LightScrim else if (rememberTv()) tvPlate(scrim) else scrim
    WindowDim(visible, haze.takeUnless { shownLight }, color, Motion.SCRIM, Motion.EXIT, progress, Modifier.pointerInput(Unit) { detectTapGestures { onDismiss() } })
}

/** What a window over the screen's content draws here (its glass over the screen's haze). */
@Composable
internal fun windowLook(): GlassLook {
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = rememberTv()
    return glassLook(tv, hasSource = true, live = !tv && liveBlurAllowed(context))
}

/**
 * The dim of [color] over the whole screen under a window, and a layer of what the window's glass sees: with the dim outside its source ([haze])
 * the glass showed the screen undimmed while everything round it was dark, a window lighter than its surroundings (owner, 2026-12-30: the
 * filter "too light"). It is drawn in the strength it has, never faded by a layer round it, so the glass follows it in every frame. [progress]:
 * a drag's, in place of its own fade. Put it before the window, never round it: a glass does not see the layer it stands in.
 */
@Composable
internal fun WindowDim(visible: Boolean, haze: HazeState?, color: Color, fadeIn: Int, fadeOut: Int, progress: (() -> Float)? = null, modifier: Modifier = Modifier) {
    val fade = androidx.compose.animation.core.animateFloatAsState(
        if (visible) 1f else 0f,
        if (progress != null) androidx.compose.animation.core.snap() else tween(if (visible) fadeIn else fadeOut, easing = Motion.Ease), label = "windowDim",
    )
    val gone by remember { androidx.compose.runtime.derivedStateOf { fade.value <= 0f } }
    if (!visible && (gone || progress != null)) return
    val seen = haze != null && windowLook() == GlassLook.GLASS
    Box(
        modifier.fillMaxSize()
            .then(if (seen) Modifier.hazeSource(haze!!, zIndex = DIM_LAYER) else Modifier)
            .drawBehind { drawRect(color, alpha = (progress?.invoke() ?: fade.value).coerceIn(0f, 1f)) },
    )
}

/** Above the screen (0) in the source of a window's glass. */
private const val DIM_LAYER = 1f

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

/**
 * How far a touch drag moves the side menu from closed to open, in pixels of the window: the right edge of its frame, what the drag
 * measures its travel against (`TopNav.swift · dragOffset`).
 */
@Composable
fun sideMenuTravelPx(need: Float): Float = with(LocalDensity.current) { SideMenuStyle.frame(LocalStage.current, need).right.px.toPx() }

/** The side menu's header where it scrolls with the rows ([SideMenuStyle.HEADER_STANDS]); null where it stands over them. */
private val LocalScrolledHeader = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * The side menu (left menu button): a rounded glass box that materialises from the left edge ([SideMenuStyle], [sideBoxEnter]), with the
 * profile header and the quick settings. [header] and [content] are supplied by the shell; the first focusable of [content] should use
 * [firstFocus]. While a touch drag moves the menu, [drag] is its opening progress (0 closed, 1 open, a little more when
 * pulled further): the box follows it instead of its enter and exit transitions. [haze] is the whole screen, the box's glass source.
 */
@Composable
fun SideMenuLayer(
    visible: Boolean,
    haze: HazeState,
    need: Float,
    drag: (() -> Float)? = null,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.(firstFocus: FocusRequester) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = remember(context) { isTvDevice(context) }
    val stage = LocalStage.current
    // A small window's hints start left of the box's right edge: the box ends above the hint bar there, so nothing lies under the hints
    val frame = SideMenuStyle.frame(stage, need, if (stage.compact && !SideMenuStyle.largeWindow(stage)) ScreenInsets.footer(ScreenFooter.HINT_BAR, stage.safe.bottom) else 0f)
    // The box scales around its left middle, in the layer that holds it
    val layer = SideMenuStyle.layer(frame)
    val origin = androidx.compose.ui.graphics.TransformOrigin(0f, (frame.top + frame.height / 2) / layer.height)
    val slide = SIDE_BOX_SLIDE * frame.width / layer.width
    AnimatedVisibility(
        visible,
        enter = if (drag != null) EnterTransition.None else sideBoxEnter(reduced, tv, origin, slide),
        exit = if (drag != null) ExitTransition.None else sideBoxExit(reduced, tv, origin, slide),
    ) {
        val first = remember { FocusRequester() }
        InitialFocus(first)
        Box(Modifier.size(layer.width.px, layer.height.px)) { SideMenuBox(visible, haze, frame, drag, blur = !reduced && !tv, first, header, content) }
    }
}

/**
 * The side menu's box at [frame] (stage pixels) on window glass over the whole screen ([haze]), its content [SIDE_MENU_PADDING] inside on all
 * four sides (`SideMenuStyle.swift · contentInsets`). A drag moves it by the right edge of its frame from fully off the left edge (0) to a
 * damped pull past open. With [blur] it sharpens from [SideMenuStyle.BLUR] as it materialises and blurs again as it dissolves
 * (`TopNav.swift · SideBoxMaterialize`; never on a TV or with reduced motion).
 */
@Composable
private fun androidx.compose.animation.AnimatedVisibilityScope.SideMenuBox(
    visible: Boolean,
    haze: HazeState,
    frame: SideMenuFrame,
    drag: (() -> Float)?,
    blur: Boolean,
    first: FocusRequester,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.(firstFocus: FocusRequester) -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val shape = RoundedCornerShape(SideMenuStyle.RADIUS.px)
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
                val radius = (1f - sharpness.value.coerceIn(0f, 1f)) * SideMenuStyle.BLUR * stage.dpPerPx * density
                renderEffect = if (radius > .5f) androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Decal) else null
            })
            .focusTrap(visible)
            .glassWindow(shape, haze, still = colors.surface)
            .border(1.px, colors.line, shape),
    ) {
        Column(
            Modifier.fillMaxSize().padding(SIDE_MENU_PADDING.px),
            verticalArrangement = Arrangement.spacedBy(10.px),
        ) {
            EntranceScope {
                val stands = frame.height >= SideMenuStyle.HEADER_STANDS
                if (stands) header()
                CompositionLocalProvider(LocalScrolledHeader provides header.takeUnless { stands }) { content(first) }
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
    val header = LocalScrolledHeader.current
    // The first row brings the header that scrolls with it back
    val headerHeight = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val bringIntoView = rememberMarginBringIntoView(sideScroll, before = (40f + GLOW_VERTICAL) * k, after = (56f + GLOW_VERTICAL) * k, stagePx = k) {
        if (header != null && navigation.focused == navigation.keys.firstOrNull()) headerHeight.intValue.toFloat() else 0f
    }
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
            ) {
                // As wide as where it stands over the rows
                if (header != null) Box(Modifier.onSizeChanged { headerHeight.intValue = it.height }.overdraw(14.px, 0.px)) { header() }
                content()
            }
        }
    }
}

private const val GLOW_SIDE = 40f
private const val GLOW_VERTICAL = 56f

/** Soft gradient used behind the side menu avatar placeholder. */
fun avatarBrush(hue: Float): Brush = Brush.linearGradient(listOf(hsl(hue, 80f, 60f), hsl(hue + 40f, 70f, 40f)))

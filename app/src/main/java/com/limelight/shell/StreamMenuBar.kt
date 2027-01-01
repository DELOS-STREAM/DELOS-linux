package com.limelight.shell

import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import com.limelight.shell.ui.rememberEffectLoop
import com.limelight.shell.ui.fixedTpx
import com.limelight.shell.ui.inPalette
import com.limelight.shell.ui.smallBaked
import com.limelight.shell.ui.hintLift
import com.limelight.shell.ui.MarqueeText
import com.limelight.shell.ui.fadeMask
import com.limelight.shell.ui.rememberMarginBringIntoView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import com.limelight.shell.StreamMenuLayout as L
import com.limelight.shell.StreamMenuMotion as M
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.animateLabelSlide
import com.limelight.shell.ui.edgeShows
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.GlyphButton
import com.limelight.shell.ui.Hint
import com.limelight.shell.ui.adaptedTo
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.animateFocusScale
import com.limelight.shell.ui.rememberPressPulse
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.GlassRole
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.px
import com.limelight.shell.ui.smoothWheelScrolling
import com.limelight.shell.ui.tpx
import kotlin.math.roundToInt
import com.limelight.shell.side.PlatformSide

/** Called with the help key of the popover row that gets the focus; the popover's help text shows its text. */
internal val LocalStreamHelp = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * One tile of the dock. [label] is also its help key. [on] is a toggle's state (the accent glass and an "On" / "Off"
 * pill), null for actions; [state] replaces "On" / "Off" for toggles with more steps; [showState] false keeps the accent
 * but draws no pill. [opensPage] is a tile whose
 * page opens in the popover: those stay usable while a popover is open.
 */
@Immutable
internal class BarCircleSpec(
    val item: BarItem,
    val icon: String,
    val label: String,
    val on: Boolean? = null,
    val state: String? = null,
    val showState: Boolean = true,
    val opensPage: Boolean = false,
    val onClick: () -> Unit,
) {
    /**
     * Two specs that show the same tile are equal, whatever their [onClick]: the menu builds new specs whenever it recomposes
     * (every focus move), and a tile that looks the same must not be composed again for it. The dock calls the newest [onClick].
     */
    override fun equals(other: Any?): Boolean = other is BarCircleSpec && item == other.item && icon == other.icon && label == other.label &&
        on == other.on && state == other.state && showState == other.showState && opensPage == other.opensPage

    override fun hashCode(): Int = item.hashCode() * 31 + label.hashCode()
}

/** The tile's picture; the stream menu and the tutorial's dock both take it from here, so a new tile cannot miss one. */
internal fun BarItem.icon(console: Boolean): String = when (this) {
    BarItem.RESUME -> Symbols.RESUME
    BarItem.KEYBOARD -> Symbols.KEYBOARD
    BarItem.OVERLAY -> Symbols.OVERLAY
    BarItem.BRIGHTNESS -> if (console) Symbols.BRIGHTNESS_MEDIUM else Symbols.NETWORK_CHECK
    BarItem.BITRATE -> Symbols.DELOS_PEARL
    BarItem.UPSCALER -> Symbols.DELOS_TIDE
    BarItem.TOUCH -> Symbols.DELOS_GERANOS
    BarItem.MORE -> Symbols.MORE_HORIZ
    BarItem.DISCONNECT -> Symbols.LOGOUT
    BarItem.QUIT -> if (console) Symbols.DARK_MODE else Symbols.POWER_SETTINGS_NEW
}

/** The shadow of a tile at rest and of the focused tile (its deeper shadow and its glow), each blurred once and shared by all tiles. */
internal class TileShadows(val rest: androidx.compose.ui.graphics.ImageBitmap, val focused: androidx.compose.ui.graphics.ImageBitmap)

/** The tiles' label text as it is measured and drawn: Figtree SemiBold at the label's size and the interface scale. */
@Composable
private fun dockLabelStyle() = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = L.LABEL_SIZE.tpx)

/** How each of [labels] (the row's, in order) is set under its tile, measured with the label's font ([DockLabels.fit]). */
@Composable
internal fun rememberDockLabelFits(labels: List<String>, pitch: Float = DockLabels.PITCH): List<DockLabelFit> {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = dockLabelStyle()
    val k = stageScale()
    return remember(labels, style, k, pitch) {
        val width = { text: String -> measurer.measure(text, style, softWrap = false, maxLines = 1).size.width / k }
        DockLabels.fit(labels.map(width), labels.map { DockLabels.twoLineWidth(it, width) }, pitch)
    }
}

/** The lines the labels of a row of [items] take with either name of the DELOS Pearl tile (Upscaler or Supersampling). */
@Composable
internal fun rememberDockLabelLines(items: List<BarItem>, side: PlatformSide, leavingQuits: Boolean, pitch: Float): Int {
    val res = com.limelight.shell.ui.textResources()
    val upscaler = rememberDockLabelFits(items.map { res.getString(DockLabels.labelRes(it, side, supersampling = false, leavingQuits)) }, pitch)
    val supersampling = rememberDockLabelFits(items.map { res.getString(DockLabels.labelRes(it, side, supersampling = true, leavingQuits)) }, pitch)
    return maxOf(DockLabels.lines(upscaler), DockLabels.lines(supersampling))
}

/** A dimmed tile that opens no page does nothing while a popover is open (and cannot take the focus out of it). */
private fun tileFocusable(spec: BarCircleSpec, popOpen: Boolean): Boolean = !(popOpen && !spec.opensPage)

/** The room a node keeps around its box so a shadow that reaches outside it is not clipped by an alpha layer, stage pixels. */
private const val SHADOW_ROOM = 130f

private val Backing = Color(0xFF05070F)

/**
 * The soft gradient under the dock (`#grad`) and the extra scrim while a popover is open (`#scrim`): the only dimming
 * of the stream, there is no card behind the tiles. Both fill the whole area; their alphas are read while drawing. On the pages that
 * change the picture itself ([StreamShade]: [shade] is 0) the scrim is gone and only the ground of the tiles and their labels keeps a
 * shade, so the picture shows in its own brightness.
 */
@Composable
internal fun StreamMenuBackdrop(gradientAlpha: () -> Float, scrimAlpha: () -> Float, shade: () -> Float, modifier: Modifier = Modifier) {
    val stageHeight = LocalStage.current.stageHeight
    val rise = L.gradientRise(stageHeight, stageHeight - LocalDockGeometry.current.dockHeight)
    val gradient = remember(rise) { shadeBrush(L.GRADIENT, rise) }
    val low = remember(rise) { shadeBrush(L.GRADIENT_SHARP, rise) }
    // A TV draws each gradient once into a quarter-size bitmap and then only scales it (as the shell's backdrop does): the
    // gradient shader per pixel over the whole screen cost its Mali GPU most of a frame on top of the 4K decode (docs/gui/PERFORMANCE.md)
    val tv = com.limelight.shell.ui.TvLook.on
    Box(
        modifier.fillMaxSize()
            .then(if (tv) Modifier.smallBaked({ StreamShade.gradient(gradientAlpha(), shade()) }) { drawRect(gradient) }
                .smallBaked({ StreamShade.sharpGradient(gradientAlpha(), shade()) }) { drawRect(low) } else Modifier)
            .drawBehind {
                if (!tv) {
                    val g = StreamShade.gradient(gradientAlpha(), shade())
                    if (g > 0f) drawRect(gradient, alpha = g)
                    val l = StreamShade.sharpGradient(gradientAlpha(), shade())
                    if (l > 0f) drawRect(low, alpha = l)
                }
                val s = StreamShade.scrim(scrimAlpha(), shade())
                if (s > 0f) drawRect(Color(4, 6, 14).copy(alpha = L.SCRIM_POPOVER_ALPHA), alpha = s)
            }
    )
}

/** The menu's shade from [stops] ((share of the height, alpha), [StreamMenuLayout.GRADIENT]), all but the last moved up by [rise]. */
private fun shadeBrush(stops: List<Pair<Float, Float>>, rise: Float): Brush = Brush.verticalGradient(
    0f to Color(4, 6, 14, 0),
    *Array(stops.size) { i ->
        val (at, alpha) = stops[i]
        (if (i == stops.lastIndex) at else at - rise) to Color(4, 6, 14).copy(alpha = alpha)
    },
)

/**
 * The dock (docs/GUI.md, "Stream menu"): the game's name and the button hints above the row of nine glass tiles, one
 * gold ring that glides between them, and under them the caption with the complete help of the focused tile. All of it
 * is placed on the 1920-pixel-wide dock box (anchored to the stage's bottom edge) with the tiles' top at [StreamMenuLayout.DOCK_TOP]; the popover sinks it by
 * [dockShift] stage pixels. [enter] and [exit] are the clocks (milliseconds) of the entrance and the exit, read while
 * drawing; [firstItem] is the tile the focus starts on (its ring enters with it).
 *
 * On a compact stage the nine tiles do not fit: they keep their size and the row scrolls sideways ([scroll], [DockScroller]), the ring,
 * the pills and the labels with it. [headHidden] fades the name and the hints out (an open card covers them there); [onHeadWidth]
 * reports how wide they are, stage pixels. [onOutsideTap] is a tap on the row beside the tiles.
 */
@Composable
internal fun StreamMenuDock(
    title: String,
    circles: List<BarCircleSpec>,
    requesters: Map<BarItem, FocusRequester>,
    focusItem: BarItem?,
    firstItem: BarItem,
    popOpen: Boolean,
    caption: String,
    enter: () -> Float,
    exit: () -> Float,
    dockShift: () -> Float,
    onCircleFocused: (BarItem, Boolean) -> Unit,
    scroll: ScrollState,
    headHidden: Boolean,
    onHeadWidth: (Float) -> Unit,
    onOutsideTap: () -> Unit,
    modifier: Modifier = Modifier,
    /** The tile the stream menu's tour explains now ([StreamMenuTour]): lifted above its hint's scrim. */
    hintItem: BarItem? = null,
    /** The cloud's hours left over the name ([StreamMenuHost.cloudHours]). */
    hours: com.limelight.xbox.XboxHours? = null,
) {
    val k = stageScale()
    val g = LocalDockGeometry.current
    Box(
        modifier
            .size(g.width.px, g.dockHeight.px)
            .graphicsLayer { translationY = dockShift() * k },
    ) {
        DockHead(
            title, hours, enter, exit, Modifier.offset(g.tilesLeft.px, 0.px), maxTitleWidth = minOf(L.TITLE_MAX_WIDTH, g.width - 2f * g.tilesLeft),
            hidden = headHidden, onWidth = onHeadWidth,
        )
        val tiles: @Composable () -> Unit = {
            TileRing(focusItem ?: firstItem, enter, exit)
            // The bar wraps: Right on the last tile that can take the focus goes to the first one and Left on the first goes
            // to the last. Both ends come from the list (a hidden tile or the dimmed ones of an open popover are skipped).
            val reachable = circles.filter { tileFocusable(it, popOpen) }
            val firstReachable = reachable.firstOrNull()
            val lastReachable = reachable.lastOrNull()
            // The tiles' shadows, blurred once for all of them: drawn blurred anew they cost the render thread most of a frame
            // whenever a tile near the focus was redrawn (every frame of a focus move, and of the ring's breath). A TV has none
            // (no soft shadows there): two empty full-tile pictures per tile were still blended in every frame
            val density = androidx.compose.ui.platform.LocalDensity.current
            val accent = LocalDelosColors.current.accent
            val shadows = if (com.limelight.shell.ui.TvLook.on) null else remember(k, g, accent, density) {
                val side = ((g.tile + 2 * SHADOW_ROOM) * k).roundToInt().coerceAtLeast(1)
                val m = SHADOW_ROOM * k
                val box = Rect(m, m, m + g.tile * k, m + g.tile * k)
                val corner = g.tileRadius * k
                TileShadows(
                    // The one stream tile shadow (DESIGN_SYSTEM "Stream tile shadow", Apple StreamDock.swift DockTile.tile): at rest
                    rest = renderOnce(side, density) { drawStreamTileShadow(box, corner, k, focused = false) },
                    // focused: the deeper shadow and 0 0 60px -8px glow-soft
                    focused = renderOnce(side, density) {
                        drawStreamTileShadow(box, corner, k, focused = true)
                        drawBoxShadow(box, corner, 0f, 60f * k, -8f * k, accent.copy(alpha = .22f))
                    },
                )
            }
            // A tile whose spec is unchanged is skipped when the menu recomposes, so its click goes through the newest list
            val newest = androidx.compose.runtime.rememberUpdatedState(circles)
            val labelFits = rememberDockLabelFits(circles.map { it.label }, g.tile + g.gap)
            circles.forEachIndexed { at, spec ->
                val wrapLeft = if (spec === firstReachable && lastReachable !== spec) requesters.getValue(lastReachable!!.item) else null
                val wrapRight = if (spec === lastReachable && firstReachable !== spec) requesters.getValue(firstReachable!!.item) else null
                androidx.compose.runtime.key(spec.item) {
                    val click = remember(spec.item) { { newest.value.firstOrNull { it.item == spec.item }?.onClick?.invoke(); Unit } }
                    TileCell(
                        spec, labelFits[at], click, shadows, spec.item == focusItem, popOpen, requesters.getValue(spec.item), wrapLeft, wrapRight, enter, exit, onCircleFocused,
                        Modifier.offset(tileLeft(spec.item, g).px, 0.px), lifted = spec.item == hintItem,
                    )
                }
            }
        }
        if (g.scrolls) {
            // -1: the focus is on the row's first tile that can take it, 1: on its last
            val reachable = circles.filter { tileFocusable(it, popOpen) }
            val edge = when (focusItem) { null -> 0; reachable.firstOrNull()?.item -> -1; reachable.lastOrNull()?.item -> 1; else -> 0 }
            DockScroller(scroll, edge, onOutsideTap, tiles)
        } else tiles()
        DockCaption(caption, popOpen, enter, exit, Modifier.offset(((g.width - g.captionWidth) / 2f).px, captionTop(g).px))
    }
}

/**
 * A compact stage's row of tiles: as wide as the stage, scrolling sideways under the D-pad focus (the focused tile keeps
 * [DockGeometry.FOCUS_MARGIN] from the edges, so it is whole and the next tile peeks in) and under a finger. The scroll area starts
 * [DockGeometry.ROOM_TOP] above the tiles and ends at the dock's bottom, so its layer cuts nothing of the ring, its glow, the pills, the
 * labels or the tiles' entrance; an edge fades only while the row goes on beyond it, so the first and the last tile are never faded.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockScroller(scroll: ScrollState, edge: Int, onOutsideTap: () -> Unit, content: @Composable () -> Unit) {
    val stage = LocalStage.current
    val g = LocalDockGeometry.current
    val k = stageScale()
    val margin = DockGeometry.FOCUS_MARGIN * k
    val bringIntoView = rememberMarginBringIntoView(scroll, before = margin, after = margin, stagePx = k)
    // The row's ends are fixed: the first and the last tile rest at the row's start and end, COMPACT_SIDE from the edge with their ring,
    // label and glow whole, whatever the margin measured for them (owner, 2026-12-15: after wrapping round, both ends hung over the edge)
    androidx.compose.runtime.LaunchedEffect(edge, scroll.maxValue) {
        // After the focus step's own request (the same frame's bring-into-view): the end only carries that glide on
        androidx.compose.runtime.withFrameNanos { }
        when (edge) {
            -1 -> bringIntoView.glideTo(0f, scroll.value.toFloat())
            1 -> bringIntoView.glideTo(scroll.maxValue.toFloat(), scroll.value.toFloat())
        }
    }
    // Each end fades with the scroll left to it (edgeShows)
    val shows = scroll.edgeShows()
    val top = DockGeometry.ROOM_TOP
    Box(
        Modifier
            .offset(0.px, (-top).px)
            .size(g.width.px, (top + g.dockHeight).px)
            .fadeMask(stage, vertical = false, startClear = 0f, startSolid = DockGeometry.FADE, endSolid = DockGeometry.FADE, endClear = 0f, startShow = shows.start, endShow = shows.end)
            .pointerInput(Unit) { detectTapGestures { onOutsideTap() } }
            .smoothWheelScrolling(scroll, vertical = false)
            .horizontalScroll(scroll),
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
            Box(Modifier.padding(top = top.px).size(g.rowWidth.px, g.dockHeight.px)) { content() }
        }
    }
}

/**
 * The soft shade under the dock's head: the gradient under the menu has only begun where the name and the hints stand, so over a bright
 * picture they had nothing dark behind them. An oval in the gradient's colour, even under the text and gone well outside it; over a dark
 * picture it is not seen. A plain gradient: no blur, so a TV draws it too.
 */
internal fun DrawScope.drawHeadShade(k: Float, beside: Float = L.HEAD_SHADE_X, above: Float = L.HEAD_SHADE_Y, strength: Float = 1f) {
    val rx = size.width / 2f + beside * k
    val ry = size.height / 2f + above * k
    scale(rx / ry, 1f, center) { drawCircle(Brush.radialGradient(*HeadShade, center = center, radius = ry), ry, center, alpha = strength) }
}

/** A bell curve, so the shade has no edge to see. */
private val HeadShade = Array(13) { i ->
    val at = i / 12f
    val end = kotlin.math.exp(-1f / (2f * .42f * .42f))
    at to Color(4, 6, 14).copy(alpha = L.HEAD_SHADE_ALPHA * (kotlin.math.exp(-at * at / (2f * .42f * .42f)) - end) / (1f - end))
}

/**
 * The game's name (Unbounded 36) and the stacked A / B hints, their bottom edge [StreamMenuLayout.HEAD_BOTTOM] above the tiles.
 * [hidden] fades them out; [onWidth] reports their width in stage pixels.
 */
@Composable
private fun DockHead(title: String, hours: com.limelight.xbox.XboxHours?, enter: () -> Float, exit: () -> Float, modifier: Modifier, maxTitleWidth: Float, hidden: Boolean, onWidth: (Float) -> Unit) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val shadow = menuTextShadow(k, 2f, 16f, .55f)
    val shown by animateFloatAsState(if (hidden) 0f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "dockHead")
    Column(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Int.MAX_VALUE))
                layout(placeable.width, 0) { placeable.place(0, -(placeable.height + (L.HEAD_BOTTOM * k).roundToInt())) }
            }
            .graphicsLayer {
                val p = Motion.progress(enter(), M.HEAD_DELAY, Motion.ENTER, EaseOut)
                alpha = p.coerceIn(0f, 1f) * (1f - Motion.linear(exit(), 0, Motion.EXIT)) * shown
                translationY = if (rm) 0f else 24f * (1f - p) * k
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .onSizeChanged { onWidth(it.width / k) }
            .drawBehind { drawHeadShade(k) },
        verticalArrangement = Arrangement.spacedBy(L.HEAD_GAP.px),
    ) {
        Column {
            if (com.limelight.shell.xbox.XBOX_BUILT && hours != null) com.limelight.shell.xbox.StreamHours(hours, shadow)
            MarqueeText(
                title,
                style = TextStyle(
                    color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = L.TITLE_SIZE.fixedTpx,
                    lineHeight = L.TITLE_LINE_HEIGHT.em, lineHeightStyle = CssLineHeight, letterSpacing = (-.005f).em, shadow = shadow,
                ),
                modifier = Modifier.widthIn(max = maxTitleWidth.px),
            )
        }
        // Written for a controller, shown for the input in use (a finger: only Select with the tap symbol)
        val select = stringResource(R.string.stream_menu_hint_select)
        val back = stringResource(R.string.stream_menu_hint_back)
        val hints = listOf(Hint(Glyph.A, select), Hint(Glyph.B, back)).adaptedTo(ControllerGlyphs.kind)
        // A low compact stage has no room for the two hints one above the other: side by side there
        if (LocalDockGeometry.current.hintsInRow) Row(horizontalArrangement = Arrangement.spacedBy(L.HINTS_ROW_GAP.px)) {
            hints.forEach { DockHint(it.glyph, it.label, shadow) }
        } else Column(verticalArrangement = Arrangement.spacedBy(L.HINTS_GAP.px)) {
            hints.forEach { DockHint(it.glyph, it.label, shadow) }
        }
    }
}

@Composable
private fun DockHint(glyph: Glyph, label: String, shadow: Shadow) {
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
        GlyphButton(glyph, size = L.HINT_GLYPH_SIZE)
        BasicText(
            label,
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = L.HINT_SIZE.tpx, shadow = shadow),
            maxLines = 1,
        )
    }
}

/**
 * [text] with a number and the word, unit or % after it joined by a no-break space ("60 fps", "4.85 ms", "30 %"), so a caption line never
 * ends on a number with its unit on the next line (owner, 2026-12-19; Apple `StreamDock.swift · DockCaption.unitsKept`).
 */
internal fun captionUnitsKept(text: String): String = NumberThenWord.replace(text) { "${it.groupValues[1]}\u00A0" }

private val NumberThenWord = Regex("""(\d) (?=[\p{L}%])""")

/**
 * The caption under the tiles: the complete help of the focused tile, centered, in a box as tall as three lines. A new
 * text slides up 18 px out of a 6 px blur; while a popover is open it is gone.
 */
@Composable
private fun DockCaption(text: String, popOpen: Boolean, enter: () -> Float, exit: () -> Float, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val change = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(text) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        change.snapTo(0f)
        change.animateTo(1f, tween(Motion.CAPTION, easing = EaseOut))
    }
    val popAlpha by animateFloatAsState(if (popOpen) 0f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "captionPop")
    Box(
        modifier
            .size(LocalDockGeometry.current.captionWidth.px, captionHeight().px)
            .graphicsLayer {
                val p = Motion.progress(enter(), M.CAPTION_DELAY, Motion.ENTER, EaseOut)
                val c = change.value
                alpha = p.coerceIn(0f, 1f) * (1f - Motion.linear(exit(), 0, Motion.EXIT)) * popAlpha * c.coerceIn(0f, 1f)
                translationY = if (rm) 0f else (20f * (1f - p) + 18f * (1f - c)) * k
                // A TV slides the new caption in without the blur: a render effect is an offscreen pass and a blur in every frame
                renderEffect = if (rm || c >= 1f || com.limelight.shell.ui.TvLook.on) null else BlurEffect(6f * (1f - c) * k, 6f * (1f - c) * k)
            },
    ) {
        BasicText(
            captionUnitsKept(text),
            style = TextStyle(
                color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = L.CAPTION_SIZE.tpx,
                lineHeight = L.CAPTION_LINE_HEIGHT.em, lineHeightStyle = CssLineHeight, textAlign = TextAlign.Center, lineBreak = LineBreak.Heading,
                shadow = menuTextShadow(k, 2f, 14f, .65f),
            ),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * The dock's one focus ring: a gold 186 box (radius 56, 4 px) with an outer glow and a soft glow inside that breathes
 * (2.6 s) and glides to whichever tile is [target] with the prototype's `--ease-glide` (560 ms, overshoots). While the
 * focus is in a popover it rests on the tile that opened it. It shares the focused tile's entrance
 * clock, fade, scale and rise. Behind the tiles, so only what reaches outside them shows.
 */
@Composable
private fun TileRing(target: BarItem, enter: () -> Float, exit: () -> Float) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val g = LocalDockGeometry.current
    val x = remember { Animatable(ringLeft(target, g)) }
    LaunchedEffect(target) {
        val goal = ringLeft(target, g)
        if (rm || enter() < M.tileDelay(target.ordinal) + Motion.ENTER) x.snapTo(goal)
        else x.animateTo(goal, tween(Motion.RING, easing = Motion.Glide))
    }
    val breathe = if (!com.limelight.shell.ui.LocalAmbientMotion.current) null else rememberEffectLoop(
        0f, 1f,
        infiniteRepeatable(
            keyframes {
                durationMillis = Motion.BREATHE
                0f at 0 using Motion.EaseInOut
                1f at Motion.BREATHE / 2 using Motion.EaseInOut
                0f at Motion.BREATHE
            },
            RepeatMode.Restart,
        ),
    )
    val room = SHADOW_ROOM
    // The glow at rest and at the peak of its breath, each blurred once: breathing cross-fades the two. Blurring the glow again
    // for every frame of the breath (its radius changes) kept the menu from reaching the display's rate.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val glowColor = colors.glow
    val accent = colors.accent
    // A TV has no glow (no soft shadows there): its empty picture was still blended around the ring in every frame
    val glows = if (com.limelight.shell.ui.TvLook.on) null else remember(k, g, glowColor, accent, rm, density) {
        val side = ((g.ring + 2 * room) * k).roundToInt().coerceAtLeast(1)
        fun glow(b: Float) = renderOnce(side, density) {
            val m = room * k
            val box = Rect(m, m, m + g.ring * k, m + g.ring * k)
            val corner = g.ringRadius * k
            val stroke = L.RING_WIDTH * k
            // 0 0 44px 4px glow, breathing to 0 0 62px 8px (the spread is folded into the strength: a positive one would show the shape itself)
            drawBoxShadow(box, corner, 0f, Motion.lerp(44f, 62f, b) * k, 0f, glowColor.copy(alpha = (glowColor.alpha * Motion.lerp(1.15f, 1.3f, b)).coerceAtMost(1f)))
            // inset 0 0 30px -4px glow-soft, breathing to 36px -2px
            val inner = Rect(box.left + stroke, box.top + stroke, box.right - stroke, box.bottom - stroke)
            drawInsetShadow(inner, corner - stroke, Motion.lerp(30f, 36f, b) * k, Motion.lerp(-4f, -2f, b) * k, accent.copy(alpha = .22f))
        }
        glow(0f) to if (rm) null else glow(1f)
    }
    Box(
        Modifier
            .offset { IntOffset((x.value * k).roundToInt(), (g.ringTop * k).roundToInt()) }
            .size(g.ring.px),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .requiredSize((g.ring + 2 * room).px)
                .graphicsLayer {
                    val p = M.tileProgress(enter(), target.ordinal)
                    alpha = p.coerceIn(0f, 1f) * (1f - Motion.linear(exit(), 0, Motion.EXIT))
                    val s = if (rm) 1f else Motion.lerp(.8f, 1f, p)
                    translationY = if (rm) 0f else 90f * (1f - p) * k
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    val b = breathe?.value ?: 0f
                    val m = room * k
                    val box = Rect(m, m, m + g.ring * k, m + g.ring * k)
                    val corner = g.ringRadius * k
                    glows?.let { (rest, peak) ->
                        drawImage(rest, alpha = if (peak == null) 1f else 1f - b)
                        if (peak != null && b > 0f) drawImage(peak, alpha = b)
                    }
                    val stroke = L.RING_WIDTH * k
                    drawRoundRect(
                        colors.accent,
                        topLeft = Offset(box.left + stroke / 2f, box.top + stroke / 2f),
                        size = Size(box.width - stroke, box.height - stroke),
                        cornerRadius = CornerRadius(corner - stroke / 2f),
                        style = Stroke(stroke),
                    )
                },
        )
    }
}

/**
 * A tile of the dock with its label: 150 px of small glass over the stream (G1; where live glass cannot run, the prototype's frosted
 * fill over a 28 % dark undercoat), the icon, and for toggles the On / Off pill. Focus lifts it to 1.12 with the
 * prototype's spring, lights its glass, fills its icon and turns the label gold and 8 px lower; a toggle that is on has
 * accent glass and an accent icon. While a popover is open the tiles but the focused one dim. The entrance (each tile
 * 42 ms after the one before, rising 90 px from a 0.8 scale with the spring) and the exit (the last tile first) run on
 * the [enter] and [exit] clocks.
 */
@Composable
private fun TileCell(
    spec: BarCircleSpec,
    labelFit: DockLabelFit,
    onClick: () -> Unit,
    shadows: TileShadows?,
    focused: Boolean,
    popOpen: Boolean,
    requester: FocusRequester,
    wrapLeft: FocusRequester?,
    wrapRight: FocusRequester?,
    enter: () -> Float,
    exit: () -> Float,
    onFocused: (BarItem, Boolean) -> Unit,
    modifier: Modifier,
    lifted: Boolean = false,
) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val g = LocalDockGeometry.current
    val index = spec.item.ordinal
    val on = spec.on == true
    val dim = popOpen && !focused

    // The press is focusEffects' (pressLook); the tile's own lift drops while pressed, so it stands at Motion.PRESS_SCALE of its size at rest
    val press = rememberPressPulse()
    val scale by animateFocusScale(focused, press.pressed, L.FOCUS_SCALE, label = "tileScale")
    val iconScale by animateFloatAsState(if (focused) L.ICON_FOCUS_SCALE else 1f, if (rm) snap() else tween(Motion.FOCUS, easing = EaseSpring), label = "iconScale")
    val labelShift by animateLabelSlide(focused, L.labelFocusShift(g.tile, g.ring), label = "labelShift")
    val focusFill by animateFloatAsState(if (focused) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "focusFill")
    val onFill by animateFloatAsState(if (on) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "onFill")
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(Motion.FOCUS, easing = EaseOut), label = "tileLift")
    val tileAlpha by animateFloatAsState(if (dim) .46f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "tileAlpha")
    // A low compact stage's sunk dock has no room for the labels: they fade out while a popover is open
    val labelAlpha by animateFloatAsState(if (popOpen && !g.sunkLabels) 0f else if (dim) .4f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "labelAlpha")
    val iconColor by animateColorAsState(if (on) colors.accentText else colors.text, tween(Motion.FADE, easing = Motion.Ease), label = "iconColor")
    val labelColor by animateColorAsState(if (focused) colors.accentText else colors.text2, tween(Motion.FADE, easing = Motion.Ease), label = "labelColor")
    // Small glass over the stream (G1) where live glass runs: Apple's clear tile glass in the scrim's tint over the video
    val glassSource = LocalStreamGlass.current
    val tileCorner = g.tileRadius.px
    val tileShape = remember(tileCorner) { androidx.compose.foundation.shape.RoundedCornerShape(tileCorner) }

    Box(
        modifier
            // The stream menu's tour lifts the tile it explains above its scrim (after the offset, before the tile's own layers)
            .then(if (lifted) Modifier.hintLift(com.limelight.shell.ui.HintKind.STREAM_MENU) else Modifier)
            .size(g.tile.px)
            // A dimmed tile that opens no page does nothing while a popover is open (and cannot take the focus out of it)
            .focusProperties {
                canFocus = tileFocusable(spec, popOpen)
                wrapLeft?.let { left = it }
                wrapRight?.let { right = it }
            }
            .focusRequester(requester)
            .focusEffects(
                { if (!popOpen || spec.opensPage) onClick() },
                corner = g.tileRadius, focusScale = 1f, ring = null, glow = null, pressPulse = press,
                // A tile that opens a page: the popover's own cue plays (StreamMenuRoot.openPage)
                clickCue = if (spec.opensPage) null else com.limelight.shell.ui.Cue.SELECT,
                onFocusChange = { onFocused(spec.item, it) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .requiredSize((g.tile + 2 * SHADOW_ROOM).px)
                .graphicsLayer {
                    val p = M.tileProgress(enter(), index)
                    val q = Motion.progress(exit(), M.exitDelay(index), Motion.EXIT, Motion.In)
                    var s = scale
                    var dy = 0f
                    if (!rm) {
                        s = Motion.lerp(.8f, scale, p)
                        dy = 90f * (1f - p)
                        s = Motion.lerp(s, .92f, q)
                        dy += 46f * q
                    }
                    scaleX = s
                    scaleY = s
                    translationY = dy * k
                    alpha = p.coerceIn(0f, 1f) * (1f - q) * tileAlpha
                }
                .drawBehind {
                    val m = SHADOW_ROOM * k
                    val corner = g.tileRadius * k
                    // The shadow at rest fades into the focused tile's shadow and glow ([TileShadows])
                    if (shadows != null) {
                        if (lift < 1f) drawImage(shadows.rest, alpha = 1f - lift)
                        if (lift > 0f) drawImage(shadows.focused, alpha = lift)
                    }
                    // Without live glass (a TV, no live blur): the prototype's frosted tile over its undercoat
                    if (glassSource == null) inset(m) {
                        drawRoundRect(Backing.copy(alpha = L.tileBackingAlpha()), cornerRadius = CornerRadius(corner))
                        drawTileFill(corner)
                        drawTileFocusFill(corner, focusFill)
                        drawTileOnFill(corner, colors.accent, onFill)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(g.tile.px)
                    .then(if (glassSource == null) Modifier else Modifier
                        .glassHalo(tileShape, glassSource)
                        .glass(GlassRole.CONTROL, colors.surface2, tileShape, glassSource)
                        // Over the glass, as Apple's: the focused tile's lighter glass and a toggle's accent glass
                        .drawBehind {
                            val corner = g.tileRadius * k
                            drawTileFocusFill(corner, focusFill)
                            drawTileOnFill(corner, colors.accent, onFill)
                        }),
                contentAlignment = Alignment.Center,
            ) {
                Symbol(
                    spec.icon, g.icon.fixedTpx, iconColor,
                    Modifier.graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                    filled = focused, fadeMillis = Motion.FADE,
                )
                if (spec.on != null && spec.showState) {
                    TilePill(spec.state ?: stringResource(if (on) R.string.common_on else R.string.common_off), on, Modifier.align(Alignment.TopEnd).offset((-L.PILL_RIGHT).px, L.PILL_TOP.px))
                }
            }
        }
        // One line where the neighbours' labels leave room; else two, at the width the row's fit gave it (DockLabels)
        val oneLine = labelFit.lines == 1
        BasicText(
            spec.label,
            style = dockLabelStyle().copy(
                color = labelColor, lineHeight = L.LABEL_LINE_HEIGHT.em, lineHeightStyle = CssLineHeight, textAlign = TextAlign.Center,
                shadow = menuTextShadow(k, 2f, 12f, .6f),
                hyphens = if (labelFit.broken) androidx.compose.ui.text.style.Hyphens.Auto else androidx.compose.ui.text.style.Hyphens.Unspecified,
            ),
            maxLines = labelFit.lines,
            softWrap = !oneLine,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .wrapContentWidth(unbounded = true)
                // A wrapped label's box: its fitted width and a pixel for rounding
                .then(if (oneLine) Modifier else Modifier.width((labelFit.width + 1f).px))
                .graphicsLayer {
                    val e = Motion.progress(enter(), M.labelDelay(index), M.LABEL_DURATION, Motion.EaseOutCss)
                    alpha = e * (1f - Motion.linear(exit(), 0, Motion.EXIT)) * labelAlpha
                    translationY = (g.tile + L.LABEL_GAP + labelShift) * k
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        )
    }
}

/** The On / Off pill on a toggle tile's top right corner (it grows with the tile). A new text pops in from a 0.6 scale. */
@Composable
private fun TilePill(text: String, on: Boolean, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val rm = LocalReducedMotion.current
    val k = stageScale()
    val pop = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(text) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        if (rm) return@LaunchedEffect
        pop.snapTo(.6f)
        pop.animateTo(1f, tween(Motion.PILL_POP, easing = EaseSpring))
    }
    // The pill is as wide as its text (it may be wider than the tile), its right edge 12 px outside the tile's
    Box(modifier.wrapContentWidth(Alignment.End, unbounded = true)) {
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .drawBehind {
                    val box = Rect(Offset.Zero, size)
                    val corner = size.height / 2f
                    if (on) {
                        drawBoxShadow(box, corner, 8f * k, 22f * k, -6f * k, colors.glow)
                        drawRoundRect(colors.accent, cornerRadius = CornerRadius(corner))
                    } else {
                        drawBoxShadow(box, corner, 8f * k, 18f * k, -6f * k, Color.Black.copy(alpha = .55f))
                        drawRoundRect(colors.inPalette(Color(22, 28, 48)).copy(alpha = .78f), cornerRadius = CornerRadius(corner))
                    }
                }
                .requiredHeight(maxOf(L.PILL_HEIGHT, LocalStage.current.textPx(L.PILL_SIZE) + 10f).px)
                .padding(horizontal = L.PILL_PADDING_X.px),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text,
                style = TextStyle(
                    color = if (on) colors.onAccent else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Bold,
                    fontSize = L.PILL_SIZE.tpx, letterSpacing = .02f.em, lineHeight = 1f.em, lineHeightStyle = CssLineHeight,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

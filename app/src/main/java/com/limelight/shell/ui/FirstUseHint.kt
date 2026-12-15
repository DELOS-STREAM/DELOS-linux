package com.limelight.shell.ui

import androidx.compose.ui.graphics.addOutline
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.stringResource
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.roundToInt

/**
 * The one-time hints at first use (owner, 2026-12-16; prototype `build/tutorial-remaster-proto`, "First-use hints"): each where its
 * feature is first met. [key] names it in [com.limelight.shell.settings.FirstUseHintStore].
 */
enum class HintKind(val key: String) {
    /** Home's first visit: Game info, options, Back. */
    HOME("home"),
    /** Game info's first visit: scroll for more, Back. */
    GAME_INFO("game_info"),
    /** The first stream: how the input in hand opens the stream menu. */
    STREAM("stream"),
    /** The stream menu's first opening: Hold for Guide, the Windows Back line, DELOS Pearl. */
    STREAM_MENU("stream_menu"),
    /** The first PlayStation stream: the PS, touchpad and Create buttons of the input in hand. */
    PLAYSTATION("playstation"),
}

/** What a key does while a hint shows ([FirstUseHints.key]): close the hint (and nothing else), do what it teaches, or nothing to the hint. */
enum class HintKeyStep { CLOSE, ACT, PASS }

/**
 * The hints' rules. A hint stays until the player does what it teaches or closes it (no timer, owner 2026-12-16); either ends it for
 * good. One that was neither used nor closed (the screen was left) comes back on the next occasion, at most [MAX_SHOWINGS] times.
 */
object FirstUseHints {
    const val MAX_SHOWINGS = 3

    /** Whether a hint shows on this occasion: not ended and not shown [MAX_SHOWINGS] times. */
    fun eligible(done: Boolean, showings: Int): Boolean = !done && showings < MAX_SHOWINGS

    /**
     * What [keyCode] does while a hint shows: B (Esc on a keyboard) closes it first and does nothing else, no Back and no closing of a
     * menu (owner, 2026-12-16); so does the system's Back, unless Back is what the hint teaches ([backIsAction]: a TV remote's Back opens
     * the stream menu), then it does that and the hint ends by it. A Back Android makes of an unused B ([flags] with the fallback flag) is B.
     */
    fun key(keyCode: Int, flags: Int, backIsAction: Boolean): HintKeyStep = when (keyCode) {
        ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_ESCAPE -> HintKeyStep.CLOSE
        ShellKeys.KEYCODE_BACK -> if (backIsAction && flags and KeyEvent.FLAG_FALLBACK == 0) HintKeyStep.ACT else HintKeyStep.CLOSE
        else -> HintKeyStep.PASS
    }
}

/** A line of a hint card: the controls ([glyphs], alternatives of chords) or an [icon], what to do, and what it gives ([result]). */
@Immutable
data class HintRow(val text: String, val glyphs: List<List<Glyph>> = emptyList(), val icon: String? = null, val result: String? = null)

/**
 * What a hint says: [text], the controls that do it ([glyphs], drawn at its end), [rows] and a [note] for a card ([card]: rounded, top
 * aligned), its disc's [icon], and whether Back is what it teaches ([backIsAction], [FirstUseHints.key]).
 */
@Immutable
data class HintContent(
    val text: String,
    val glyphs: List<List<Glyph>> = emptyList(),
    val rows: List<HintRow> = emptyList(),
    val note: String? = null,
    val icon: String = Symbols.SPARKLE,
    val card: Boolean = rows.isNotEmpty(),
    val backIsAction: Boolean = false,
)

/** Where a hint stands in the content area (stage px of the window): over an element with a caret, or at an edge. */
sealed interface HintPlace {
    /** Centred over [anchor] (window px), its caret pointing at the anchor's middle. */
    data class Above(val anchor: Rect, val corner: Float = 26f) : HintPlace
    /** On a square stream stage, use the larger side of the anchor across the dock’s upper edge. */
    data class DockSide(val anchor: Rect, val corner: Float = 26f) : HintPlace
    /** The content area's top end corner, the [anchor] (window px) lit with it (Home: the hero's free area right of the title). */
    data class AboveEnd(val anchor: Rect, val corner: Float = 26f) : HintPlace
    /** At the content area's bottom, centred (a stream). */
    data object Bottom : HintPlace
    /** At the content area's top start corner (a PlayStation stream). */
    data object TopStart : HintPlace
}

/** The hint's sizes (stage px). */
object HintSize {
    const val MAX_WIDTH = 980f
    const val CARD_MAX_WIDTH = 1000f
    /** The live blur behind the glass (CSS `blur(44px)`), its saturation and the gap between a caret's tip and its anchor. */
    const val BLUR = 44f
    const val SATURATION = 1.7f
    const val CARET = 32f
    const val ANCHOR_GAP = 26f
    /** Home's hint: its widest, and the least width beside the cover before it spans the area. */
    const val HOME_WIDTH = 680f
    const val HOME_MIN_WIDTH = 480f
    /** The dim round a hint over the shell and over a running stream (owner, 2026-12-16). */
    const val DIM = .45f
    const val DIM_STREAM = .25f

    /** The content area's sides, the status bar's and the hint bar's edge (72 px). */
    const val SIDE = 72f
}

/** The glass's colour on what it blurs: saturated ([HintSize.SATURATION]) and a little darker, the same for every hint. */
fun hintGlassFilter(): ColorFilter =
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(HintSize.SATURATION); timesAssign(ColorMatrix().apply { setToScale(.9f, .9f, .9f, 1f) }) })

/**
 * Liquid glass (owner, 2026-12-16; the first-use hint): the content under it blurred live ([HintSize.BLUR] stage px) and saturated
 * ([HintSize.SATURATION]), under a translucent gradient fill, with a 1 px light edge at the top inside and a faint accent2 rim. Where live
 * blur cannot run (Android before 12, a TV, Battery Saver, reduced motion, no [haze] source) it is the opaque plate of the same colours.
 * [translucent]: the platform blurs the window behind already (a window with a background blur): only the translucent fill is drawn.
 */
@Composable
fun Modifier.liquidGlass(haze: HazeState?, shape: Shape, translucent: Boolean = false): Modifier {
    val context = LocalContext.current
    val reduced = LocalReducedMotion.current
    val top = Color.hsl(220f, .30f, .30f)
    val bottom = Color.hsl(222f, .28f, .16f)
    // [translucent]: the window behind is blurred already (a hint's own window over the stream, the stream menu's window)
    val live = (haze != null || translucent) && !reduced && liveBlurAllowed(context)
    val fill = if (live) Brush.verticalGradient(listOf(top.copy(alpha = .42f), bottom.copy(alpha = .5f)))
    // Without a live blur the glass stays glass: the same fill, denser, so the content under it still shows faintly (owner, 2026-12-15:
    // an opaque plate in the stream menu read as a different element)
    else Brush.verticalGradient(listOf(top.copy(alpha = .78f), bottom.copy(alpha = .84f)))
    // [translucent] and no [haze]: the content under it is blurred and saturated by its owner (the stream menu's blurUnder, with
    // [hintGlassFilter]), so the glass looks the same as every other hint's
    val blur = if (live && haze == null) Modifier.background(fill) else if (live) {
        val r = HintSize.BLUR.px
        val saturate = remember { hintGlassFilter() }
        Modifier.hazeBlur(HazeInput.Sources(haze!!), style = HazeBlurStyle {
            blurRadius(r)
            noiseFactor(0f)
            colorEffects(listOf(HazeColorEffect.colorFilter(saturate), HazeColorEffect.tint(fill)))
            fallbackColorEffect(HazeColorEffect.tint(Color.hsl(222f, .26f, .17f)))
        })
    } else Modifier.background(fill)
    val stage = LocalStage.current
    return this
        .clip(shape)
        .then(blur)
        // As the prototype (.fh): border 1px white .16, inset accent2 rim .14 and the inset top light (0 1px 0 white .22). The top light is
        // the outline stroked with a gradient that fades within 3 px, smooth at any corner (a clipped stroke read pixelated, 2026-12-15)
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            val w = stagePx(1f, stage)
            drawOutline(outline, Brush.verticalGradient(0f to Color.White.copy(alpha = .22f), 1f to Color.Transparent, startY = 0f, endY = w * 3f),
                style = Stroke(w * 2f))
        }
        .border(1.px, Color.White.copy(alpha = .16f), shape)
        .border(1.px, LocalDelosColors.current.accent2.copy(alpha = .14f), shape)
}

/**
 * The first-use hint (new element, docs/DESIGN_SYSTEM.md "First-use hint"): a glass pill, or a card for rows and a note, with the
 * accent2 Tip disc, the text, the controls that do it at its end, and its Close chip under the text (B, a remote's Back, an X disc for
 * a finger: [closeGlyph]) that a tap or a click presses too. It never takes the focus and blocks no input but B; it has no timer: it
 * stays until its feature is used or it is closed. [caret]: the x (stage px from the hint's start) a caret under it points down from.
 */
@Composable
fun FirstUseHintCard(content: HintContent, haze: HazeState?, onClose: () -> Unit, modifier: Modifier = Modifier, caret: HintCaret? = null, translucent: Boolean = false,
                     onGlass: ((Path?) -> Unit)? = null) {
    val colors = LocalDelosColors.current
    // Always the full pill, rows or not (owner, 2026-12-15: left and right ends fully round, never a blob or a 34 px card)
    val corner = 999f
    val stage = LocalStage.current
    val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
    val round = corner.px
    val shape = remember(corner, caret, k, round) {
        if (caret != null) HintCaretShape(corner * k, caret.at * k, HintSize.CARET / 2f * k, caret.side == HintCaret.Side.START) else RoundedCornerShape(round)
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    if (onGlass != null) DisposableEffect(Unit) { onDispose { onGlass(null) } }
    val down = if (caret?.side == HintCaret.Side.DOWN) HintSize.CARET / 2f else 0f
    val side = if (caret?.side == HintCaret.Side.START) HintSize.CARET / 2f else 0f
    // The full pill's round ends need more air than the prototype's card corners: the Tip disc and the end glyphs keep clear of the arc
    // (owner, 2026-12-15)
    val pad = if (content.card) Modifier.padding(start = (44f + side).px, end = 56.px, top = 26.px, bottom = (28f + down).px)
    else Modifier.padding(start = (30f + side).px, end = 44.px, top = 18.px, bottom = (18f + down).px)
    Row(
        modifier.widthIn(max = (if (content.card) HintSize.CARD_MAX_WIDTH else HintSize.MAX_WIDTH).px)
            // The glass's outline in window px, for a host that blurs what lies under it itself ([BackdropUnderHint])
            .then(if (onGlass == null) Modifier else Modifier.onGloballyPositioned { c ->
                val o = shape.createOutline(androidx.compose.ui.geometry.Size(c.size.width.toFloat(), c.size.height.toFloat()), direction, density)
                onGlass(Path().apply { addOutline(o); translate(c.positionInWindow()) })
            })
            .liquidGlass(haze, shape, translucent).then(pad)
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(20.px),
        // The Tip disc is centred on the text block in every hint, rows or not (owner, 2026-12-15)
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.px).clip(CircleShape).background(colors.accent2.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Symbol(content.icon, 30.tpx, colors.accent2, filled = true)
        }
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.px)) {
            BasicText(stringResource(R.string.hint_tip).uppercase(), style = TextStyle(color = colors.accent2, fontFamily = Figtree,
                fontWeight = FontWeight.Bold, fontSize = 16.tpx, letterSpacing = .2.em))
            GlyphTextView(content.text, TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 25.tpx, lineHeight = 1.35.em))
            if (content.rows.isNotEmpty()) Column(Modifier.padding(top = 10.px), verticalArrangement = Arrangement.spacedBy(10.px)) {
                content.rows.forEach { row -> HintRowLine(row) }
            }
            content.note?.let {
                BasicText(it, Modifier.padding(top = 4.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.35.em))
            }
            Box(Modifier.padding(top = 10.px)) { HintCloseChip(onClose) }
        }
        if (content.glyphs.isNotEmpty()) GlyphAlternatives(content.glyphs, 30)
    }
}

/** Alternatives of chords as glyphs: "+" inside a chord, "/" between alternatives. */
@Composable
fun GlyphAlternatives(alternatives: List<List<Glyph>>, size: Int) {
    val colors = LocalDelosColors.current
    val sign = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = (size * .7f).tpx)
    Row(horizontalArrangement = Arrangement.spacedBy(6.px), verticalAlignment = Alignment.CenterVertically) {
        alternatives.forEachIndexed { i, chord ->
            if (i > 0) BasicText("/", style = sign)
            chord.forEachIndexed { j, glyph ->
                if (j > 0) BasicText("+", style = sign)
                GlyphButton(glyph, size)
            }
        }
    }
}

@Composable
private fun HintRowLine(row: HintRow) {
    val colors = LocalDelosColors.current
    val style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 21.tpx)
    Row(horizontalArrangement = Arrangement.spacedBy(14.px), verticalAlignment = Alignment.CenterVertically) {
        if (row.glyphs.isNotEmpty()) GlyphAlternatives(row.glyphs, 28)
        row.icon?.let { Symbol(it, 30.tpx, colors.accent, filled = true) }
        GlyphTextView(row.text, style, Modifier.weight(1f, fill = false))
        row.result?.let {
            BasicText("\u2192", style = style.copy(color = colors.text3, fontSize = 22.tpx))
            BasicText(it, style = style.copy(color = colors.text, fontWeight = FontWeight.Bold))
        }
    }
}

/**
 * The hint's Close chip: the input's close control (B; a TV remote's Back; a small X disc for a finger or the pointer) and "Close"; a
 * tap or a click presses it.
 */
@Composable
private fun HintCloseChip(onClose: () -> Unit) {
    val colors = LocalDelosColors.current
    val kind = ControllerGlyphs.kind
    Row(
        Modifier.pointerTap(999f, key = "hintClose", onTap = onClose).clip(CircleShape).background(Color.White.copy(alpha = .08f))
            .padding(start = 6.px, end = 14.px, top = 5.px, bottom = 5.px),
        horizontalArrangement = Arrangement.spacedBy(8.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        val glyph = Glyph.B.forKind(kind)
        if (glyph != null && kind != InputKind.TOUCH && kind != InputKind.POINTER) GlyphButton(glyph, 24)
        else Box(Modifier.size(24.px).clip(CircleShape).background(Color.White.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            Symbol(Symbols.CLOSE, 14.tpx, colors.text)
        }
        BasicText(stringResource(R.string.hint_close), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 17.tpx))
    }
}

/**
 * The outline of a hint with its caret as ONE contour (owner, 2026-12-16): the rounded box and a tail under it with concave fillets at
 * its base and a rounded tip, so the clip, the blur, the fill and the 1 px border all follow the same line and no seam crosses the tail's
 * base. Pure (tested by `FirstUseHintLayoutTest`): [commands] in px for a box [width] × [height] (the tail included, [tip] tall), corner
 * [corner], the tail's middle at [caretX], clamped away from the corners.
 */
object HintCaretOutline {
    sealed interface Command {
        data class Move(val x: Float, val y: Float) : Command
        data class Line(val x: Float, val y: Float) : Command
        data class Quad(val cx: Float, val cy: Float, val x: Float, val y: Float) : Command
    }

    fun commands(width: Float, height: Float, corner: Float, caretX: Float, tip: Float): List<Command> {
        val box = height - tip
        val r = minOf(corner, box / 2f, width / 2f)
        val half = tip
        val fillet = tip * .5f
        val cx = caretX.coerceIn(r + half + fillet, maxOf(r + half + fillet, width - r - half - fillet))
        val round = tip * .25f
        return listOf(
            Command.Move(r, 0f), Command.Line(width - r, 0f), Command.Quad(width, 0f, width, r),
            Command.Line(width, box - r), Command.Quad(width, box, width - r, box),
            Command.Line(cx + half + fillet, box), Command.Quad(cx + half, box, cx + half * .6f, box + tip * .35f),
            Command.Line(cx + round, height - round), Command.Quad(cx, height, cx - round, height - round),
            Command.Line(cx - half * .6f, box + tip * .35f), Command.Quad(cx - half, box, cx - half - fillet, box),
            Command.Line(r, box), Command.Quad(0f, box, 0f, box - r),
            Command.Line(0f, r), Command.Quad(0f, 0f, r, 0f),
        )
    }
}

/** Where a hint's caret points: [DOWN] from its lower edge at [at] px from the start, or [START] from its start edge at [at] px from the top. */
data class HintCaret(val side: Side, val at: Float) { enum class Side { DOWN, START } }

/** A hint's box with its caret as one [HintCaretOutline] contour, [corner] and [tip] px, the caret at [caretX] px from the start. */
private class HintCaretShape(private val corner: Float, private val caretX: Float, private val tip: Float, private val start: Boolean = false) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                               density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val path = Path()
        if (start) {
            // A pill with its caret coming out of the round start end's apex (owner, 2026-12-15: the caret is part of the one contour, the
            // border runs round it; the end has no straight edge, so the tail grows out of the arc and rejoins it)
            val r = size.height / 2f
            val cx = tip + r
            val half = minOf(tip, r * .8f)
            val a = Math.toDegrees(kotlin.math.asin((half / r).toDouble())).toFloat()
            val round = tip * .25f
            val circle = androidx.compose.ui.geometry.Rect(tip, 0f, tip + 2 * r, size.height)
            path.moveTo(cx, 0f)
            path.lineTo(size.width - r, 0f)
            path.arcTo(androidx.compose.ui.geometry.Rect(size.width - 2 * r, 0f, size.width, size.height), 270f, 180f, false)
            path.lineTo(cx, size.height)
            path.arcTo(circle, 90f, 90f - a, false)
            path.quadraticTo(tip * .55f, r + half * .55f, round, r + round)
            path.quadraticTo(0f, r, round, r - round)
            path.quadraticTo(tip * .55f, r - half * .55f, tip + r - r * kotlin.math.cos(Math.toRadians(a.toDouble())).toFloat(), r - half)
            path.arcTo(circle, 180f + a, 90f - a, false)
            path.close()
            return androidx.compose.ui.graphics.Outline.Generic(path)
        }
        // START: the same contour turned a quarter: (u, v) of a DOWN outline width × height swapped is (width - v, u)
        val w = if (start) size.height else size.width
        val h = if (start) size.width else size.height
        fun x(u: Float, v: Float) = if (start) size.width - v else u
        fun y(u: Float, v: Float) = if (start) u else v
        for (c in HintCaretOutline.commands(w, h, corner, caretX, tip)) when (c) {
            is HintCaretOutline.Command.Move -> path.moveTo(x(c.x, c.y), y(c.x, c.y))
            is HintCaretOutline.Command.Line -> path.lineTo(x(c.x, c.y), y(c.x, c.y))
            is HintCaretOutline.Command.Quad -> path.quadraticTo(x(c.cx, c.cy), y(c.cx, c.cy), x(c.x, c.y), y(c.x, c.y))
        }
        path.close()
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/**
 * The hint over a screen: [content] placed by [place] in the content area under [header] and over [footer] (the shell's: the status bar
 * and the hint bar; a stream's: its edges), its glass blurring [haze] (the whole screen's source) or the window behind ([translucent]).
 * Passive: it takes no focus, and a tap reaches only its Close chip.
 */
@Composable
fun FirstUseHintLayer(
    content: HintContent?, place: HintPlace?, haze: HazeState?, header: ScreenHeader = ScreenHeader.STATUS_BAR, footer: ScreenFooter = ScreenFooter.HINT_BAR,
    translucent: Boolean = false, dim: Float = HintSize.DIM, onGlass: ((Path?) -> Unit)? = null, onClose: () -> Unit,
) {
    val stage = LocalStage.current
    AnimatedVisibility(
        content != null && place != null,
        // The dim only fades (owner, 2026-12-15: the whole scrim flew in from a corner); the card alone pops and rises
        enter = fadeIn(tween(Motion.FADE, easing = Motion.Ease)),
        exit = fadeOut(tween(Motion.EXIT, easing = Motion.In)),
    ) {
        val shown = remember { arrayOfNulls<Any>(2) }
        if (content != null && place != null) { shown[0] = content; shown[1] = place }
        val c = shown[0] as? HintContent ?: return@AnimatedVisibility
        val p = shown[1] as? HintPlace ?: return@AnimatedVisibility
        val area = stage.contentArea(header, footer)
        val pop = Modifier.animateEnterExit(
            enter = scaleIn(tween(Motion.PILL_POP, easing = EaseSpring), initialScale = .96f) +
                slideInVertically(tween(Motion.PILL_POP, easing = EaseOut)) { (Motion.RISE * it / 200f).roundToInt() },
            exit = scaleOut(tween(Motion.EXIT, easing = Motion.In), targetScale = .98f) + slideOutVertically(tween(Motion.EXIT, easing = Motion.In)) { 8 },
        )
        HintPlacement(p, area, stage, dim, { caret -> FirstUseHintCard(c, haze, onClose, pop, caret = caret, translucent = translucent, onGlass = onGlass) })
    }
}

/** A box in stage px. */
data class HintBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun overlaps(other: HintBox): Boolean = left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

/**
 * Where a hint goes (stage px, pure; tested by `FirstUseHintLayoutTest`): in the content area between [areaTop] and [areaBottom] (stage
 * edges [stageWidth] × [stageHeight], [safeLeft] / [safeRight] of cutout), a hint [hintWidth] × [hintHeight] (its caret included). [Above]:
 * centred over the anchor, clear of it; [AboveEnd]: the content area's top end corner, clear of the screen's own text under the title
 * (Home: the free area of the hero right of the title, owner 2026-12-16), at most half the area wide; [Bottom]; [TopStart].
 */
object HintLayout {
    fun width(place: HintPlace, stageWidth: Float, safeLeft: Float, safeRight: Float): Float {
        val area = stageWidth - 2 * HintSize.SIDE - safeLeft - safeRight
        return when (place) {
            is HintPlace.AboveEnd -> minOf(HintSize.HOME_WIDTH, area / 2f)
            is HintPlace.DockSide -> minOf(HintSize.CARD_MAX_WIDTH, area * .62f)
            else -> area
        }
    }

    /** Home's hint width over the covers right of the focused one ([anchor]), or null where they leave less than [HintSize.HOME_MIN_WIDTH]. */
    fun besideWidth(anchor: HintBox?, stageWidth: Float, safeRight: Float): Float? {
        val a = anchor ?: return null
        val w = minOf(HintSize.HOME_WIDTH, stageWidth - HintSize.SIDE - safeRight - a.right - HintSize.ANCHOR_GAP)
        return w.takeIf { it >= HintSize.HOME_MIN_WIDTH }
    }

    fun place(place: HintPlace, stageWidth: Float, areaTop: Float, areaBottom: Float, safeLeft: Float, safeRight: Float,
              hintWidth: Float, hintHeight: Float, anchor: HintBox?): HintBox {
        val left = HintSize.SIDE + safeLeft
        val right = stageWidth - HintSize.SIDE - safeRight
        val (x, y) = when (place) {
            is HintPlace.Above -> {
                val a = anchor!!
                ((a.left + a.right) / 2f - hintWidth / 2f).coerceIn(left, maxOf(left, right - hintWidth)) to maxOf(areaTop, a.top - HintSize.ANCHOR_GAP - hintHeight)
            }
            // Over the dimmed covers right of the focused one, its middle at the cover's; else the top end corner
            is HintPlace.AboveEnd -> if (anchor != null && right - anchor.right - HintSize.ANCHOR_GAP >= hintWidth)
                (anchor.right + HintSize.ANCHOR_GAP) to ((anchor.top + anchor.bottom) / 2f - hintHeight / 2f).coerceIn(areaTop, maxOf(areaTop, areaBottom - hintHeight))
            // No room beside it (a compact stage): over it, pointing down at it like [HintPlace.Above]
            else if (anchor != null) ((anchor.left + anchor.right) / 2f - hintWidth / 2f).coerceIn(left, maxOf(left, right - hintWidth)) to
                maxOf(areaTop, anchor.top - HintSize.ANCHOR_GAP - hintHeight)
            else (right - hintWidth) to areaTop
            is HintPlace.DockSide -> {
                val a = requireNotNull(anchor)
                val x = if (a.left + a.right >= stageWidth) left else right - hintWidth
                x to (minOf(areaBottom, a.top - HintSize.ANCHOR_GAP) - hintHeight).coerceAtLeast(areaTop)
            }
            HintPlace.Bottom -> ((stageWidth - hintWidth) / 2f) to (areaBottom - hintHeight)
            HintPlace.TopStart -> left to areaTop
        }
        return HintBox(x, y, x + hintWidth, y + hintHeight)
    }
}

/**
 * Lays the hint out by [place] in [area] with [HintLayout], over a scrim ([dim]: .45 over the shell, .25 over a running stream) with soft
 * spotlight cut-outs round the hint and its anchor, which stays readable and interactive (the scrim takes no input).
 */
@Composable
private fun HintPlacement(place: HintPlace, area: ContentArea, stage: StageMetrics, dim: Float, hint: @Composable (HintCaret?) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val k = stage.dpPerPx * density.density
    // The anchors come in window coordinates; the layer may sit offset in the window (a letterboxed stage)
    // (and scaled: the interface size is a transform), so they are mapped through the layer's own coordinates, transforms included
    var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxSize().onGloballyPositioned { coords = it }) { constraints ->
        val stageWidth = constraints.maxWidth / k
        val stageHeight = constraints.maxHeight / k
        val anchorBox = when (place) {
            is HintPlace.Above -> place.anchor
            is HintPlace.AboveEnd -> place.anchor
            is HintPlace.DockSide -> place.anchor
            else -> null
        }?.let { r ->
            val c = coords?.takeIf { it.isAttached }
            val a = c?.windowToLocal(r.topLeft) ?: r.topLeft
            val b = c?.windowToLocal(r.bottomRight) ?: r.bottomRight
            HintBox(a.x / k, a.y / k, b.x / k, b.y / k)
        }
        val width = (if (place is HintPlace.AboveEnd) HintLayout.besideWidth(anchorBox, stageWidth, stage.safe.right) else null)
            ?: HintLayout.width(place, stageWidth, stage.safe.left, stage.safe.right)
        val besideProbe = place is HintPlace.AboveEnd && anchorBox != null && HintLayout.besideWidth(anchorBox, stageWidth, stage.safe.right) != null
        val probeWidth = if (besideProbe) width - HintSize.CARET / 2f else width
        val probe = subcompose("probe") { hint(null) }.first().measure(Constraints(maxWidth = (probeWidth * k).toInt().coerceAtLeast(1)))
        // Every hint with an anchor points at it (owner, 2026-12-15): down when it stands over the anchor, to the start when beside it
        val beside = besideProbe
        val downRoom = if (anchorBox != null && !beside) HintSize.CARET / 2f else 0f
        val sideRoom = if (beside) HintSize.CARET / 2f else 0f
        val box = HintLayout.place(place, stageWidth, area.top, stageHeight - area.bottom, stage.safe.left, stage.safe.right,
            probe.width / k + sideRoom, probe.height / k + downRoom, anchorBox)
        val caret = when {
            anchorBox == null -> null
            beside -> HintCaret(HintCaret.Side.START, (anchorBox.top + anchorBox.bottom) / 2f - box.top)
            else -> HintCaret(HintCaret.Side.DOWN, (anchorBox.left + anchorBox.right) / 2f - box.left)
        }
        val scrim = subcompose("scrim") { HintScrim(dim, box, if (place is HintPlace.Above || place is HintPlace.AboveEnd || place is HintPlace.DockSide) anchorBox else null, k,
            when (place) { is HintPlace.Above -> place.corner; is HintPlace.AboveEnd -> place.corner; is HintPlace.DockSide -> place.corner; else -> 0f }) }.first().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        val drawn = subcompose("hint") { hint(caret) }.first().measure(Constraints(maxWidth = ((probeWidth + sideRoom) * k).toInt().coerceAtLeast(1)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            scrim.place(0, 0)
            drawn.place((box.left * k).roundToInt(), (box.top * k).roundToInt())
        }
    }
}

/**
 * The dim round a hint: [dim] black over the whole screen, the hint drawn on top of it (owner, 2026-12-15: no undimmed frame round the
 * hint, the same on every screen), and a soft 24 px cut-out round its [anchor] so the thing it points at stays readable.
 */
@Composable
private fun HintScrim(dim: Float, hint: HintBox, anchor: HintBox?, k: Float, corner: Float) {
    if (dim <= 0f) return
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) {
        drawRect(Color.Black.copy(alpha = dim))
        val out = androidx.compose.ui.graphics.BlendMode.DstOut
        // The anchor stays exactly as bright as it is, cut to its own shape: no halo round it (owner, 2026-12-15)
        if (anchor != null) drawRoundRect(Color.Black, androidx.compose.ui.geometry.Offset(anchor.left * k, anchor.top * k),
            androidx.compose.ui.geometry.Size(anchor.width * k, anchor.height * k), androidx.compose.ui.geometry.CornerRadius(corner * k), blendMode = out)
    }
}

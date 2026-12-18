package com.limelight.shell.ui

import androidx.compose.ui.graphics.addOutline
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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

/**
 * Where a hint stands in the content area (stage px of the window): over an element with a caret, or at an edge. The element an anchored
 * place points at is the one marked with [Modifier.hintLift] for the hint's kind: it is lifted above the scrim, and the card reads its box.
 * A hint never covers its anchor or what [Above.keep] / [AboveEnd.keep] name (window px, most important first: the focused control, the
 * screen's title) and stays inside the content area ([HintLayout.fit]).
 */
sealed interface HintPlace {
    /**
     * Centred over the anchor, its caret pointing at the anchor's middle. An anchor out of sight (below the screen) gives way to the
     * kind's alternate lift (`Modifier.hintLift(kind, alternate = true)`) where that one is in sight, else the hint stands at the area's
     * bottom.
     */
    data class Above(val keep: List<Rect> = emptyList()) : HintPlace
    /** On a square stream stage, use the larger side of the anchor across the dock’s upper edge. */
    data object DockSide : HintPlace
    /** Beside the anchor at the content area's end, else over it (Home: the covers right of the focused one). */
    data class AboveEnd(val keep: List<Rect> = emptyList()) : HintPlace
    /** At the content area's bottom, centred (a stream). */
    data object Bottom : HintPlace
    /** At the content area's top start corner (a PlayStation stream). */
    data object TopStart : HintPlace
}

/** Whether [this] points at a lifted element ([Modifier.hintLift]). */
val HintPlace.anchored: Boolean get() = this is HintPlace.Above || this is HintPlace.AboveEnd || this is HintPlace.DockSide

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
    /** The dim round a hint, over the shell and over a running stream alike (owner, 2026-12-18). */
    const val DIM = .60f

    /** The content area's sides, the status bar's and the hint bar's edge (72 px). */
    const val SIDE = 72f

    /** The air a hint keeps from what it must not cover (its anchor aside: [ANCHOR_GAP]), past a focused control's ring. */
    const val KEEP_AIR = 16f

    /** The narrowest a hint gets while it looks for room clear of what it must not cover ([HintLayout.fit]). */
    const val MIN_WIDTH = 480f

    /** The widths a hint tries, as fractions of its own, while it looks for room ([HintLayout.fit]), widest first. */
    val FIT_WIDTHS = floatArrayOf(1f, .85f, .72f, .6f, .5f, .42f, .35f)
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
        return listOf(
            Command.Move(r, 0f), Command.Line(width - r, 0f), Command.Quad(width, 0f, width, r),
            Command.Line(width, box - r), Command.Quad(width, box, width - r, box),
        ) + tail(cx, box, tip) + listOf(
            Command.Line(r, box), Command.Quad(0f, box, 0f, box - r),
            Command.Line(0f, r), Command.Quad(0f, 0f, r, 0f),
        )
    }

    /** Half the caret's base along the edge it leaves, its fillets included: the one caret shape's footprint ([tail]). */
    fun baseHalf(tip: Float): Float = tip * 1.5f

    /**
     * The caret's tail, the ONE pointer shape of every hint in every direction (owner, 2026-12-18): from the edge at [box] (y) and
     * [cx] + [baseHalf] round to [cx] − [baseHalf], [tip] long: concave fillets at its base, shoulders, a rounded tip. A caret in another
     * direction is this turned ([HintCaretShape]).
     */
    fun tail(cx: Float, box: Float, tip: Float): List<Command> {
        val half = tip
        val fillet = tip * .5f
        val round = tip * .25f
        val end = box + tip
        return listOf(
            Command.Line(cx + half + fillet, box), Command.Quad(cx + half, box, cx + half * .6f, box + tip * .35f),
            Command.Line(cx + round, end - round), Command.Quad(cx, end, cx - round, end - round),
            Command.Line(cx - half * .6f, box + tip * .35f), Command.Quad(cx - half, box, cx - half - fillet, box),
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
            // border runs round it). The tail is the DOWN caret's ([HintCaretOutline.tail]) turned a quarter, the same size, fillets and
            // rounded tip (owner, 2026-12-18: one pointer shape in every direction); the end has no straight edge, so its base sits on the arc
            val r = size.height / 2f
            val circle = androidx.compose.ui.geometry.Rect(tip, 0f, tip + 2 * r, size.height)
            val base = HintCaretOutline.baseHalf(tip).coerceAtMost(r * .9f)
            val b = Math.toDegrees(kotlin.math.asin((base / r).toDouble())).toFloat()
            val xb = tip + r - kotlin.math.sqrt(r * r - base * base)
            path.moveTo(tip + r, 0f)
            path.lineTo(size.width - r, 0f)
            path.arcTo(androidx.compose.ui.geometry.Rect(size.width - 2 * r, 0f, size.width, size.height), 270f, 180f, false)
            path.lineTo(tip + r, size.height)
            path.arcTo(circle, 90f, 90f - b, false)
            // DOWN's tail from one base round to the other, (u, v) along the edge and out of it, mapped to (xb - v, r + u)
            for (c in HintCaretOutline.tail(0f, 0f, tip)) when (c) {
                is HintCaretOutline.Command.Move -> Unit
                is HintCaretOutline.Command.Line -> path.lineTo(xb - c.y, r + c.x)
                is HintCaretOutline.Command.Quad -> path.quadraticTo(xb - c.cy, r + c.cx, xb - c.y, r + c.x)
            }
            path.arcTo(circle, 180f + b, 90f - b, false)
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
 * The hint of [kind] over a screen: [content] placed by [place] in the content area under [header] and over [footer] (the shell's: the
 * status bar and the hint bar; a stream's: its edges), its glass blurring [haze] (the whole screen's source) or the window behind
 * ([translucent]). An anchored [place] waits until the element marked with [Modifier.hintLift] for [kind] is laid out, and lifts it above
 * the scrim ([LocalHintLifts]). Passive: it takes no focus, and a tap reaches only its Close chip.
 */
@Composable
fun FirstUseHintLayer(
    kind: HintKind?, content: HintContent?, place: HintPlace?, haze: HazeState?, header: ScreenHeader = ScreenHeader.STATUS_BAR,
    footer: ScreenFooter = ScreenFooter.HINT_BAR, translucent: Boolean = false, dim: Float = HintSize.DIM, onGlass: ((Path?) -> Unit)? = null,
    onClose: () -> Unit,
) {
    val stage = LocalStage.current
    val lifts = LocalHintLifts.current
    val requested = content != null && place != null
    val visible = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    // The lifted element records itself while its hint shows, its exit fade included (the copy fades with the scrim)
    val lifted = remember { arrayOfNulls<HintKind>(1) }
    if (requested && place!!.anchored) lifted[0] = kind else if (requested) lifted[0] = null
    val liftKind = lifted[0].takeIf { requested || !visible.isIdle || visible.currentState }
    SideEffect { lifts?.activate(liftKind) }
    DisposableEffect(lifts) { onDispose { lifts?.activate(null) } }
    val laidOut by remember(lifts) { derivedStateOf { lifts?.box != null } }
    visible.targetState = requested && (!place!!.anchored || laidOut)
    Box(Modifier.fillMaxSize().onGloballyPositioned { lifts?.layerPlaced(it) }) {
    AnimatedVisibility(
        visible,
        // The dim and the lifted copy only fade (owner, 2026-12-15: the whole scrim flew in from a corner); the card alone is a bubble
        enter = fadeIn(tween(Motion.FADE, easing = Motion.Ease)),
        exit = fadeOut(tween(Motion.EXIT, easing = Motion.In)),
    ) {
        val shown = remember { arrayOfNulls<Any>(2) }
        if (content != null && place != null) { shown[0] = content; shown[1] = place }
        val c = shown[0] as? HintContent ?: return@AnimatedVisibility
        val p = shown[1] as? HintPlace ?: return@AnimatedVisibility
        val area = stage.contentArea(header, footer)
        val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
        // A bubble (M1, Motion "Bubble"; owner, 2026-12-18): the card inflates out of its pointer's tip, its centre without a pointer
        HintPlacement(p, area, stage, dim, lifts, { caret ->
            FirstUseHintCard(c, haze, onClose, bubble { hintTip(caret, k, size) }, caret = caret, translucent = translucent, onGlass = onGlass)
        })
    }
    }
}

/** Where [caret]'s tip lies in a hint of [size] px ([k] px per stage px), as the hint's [androidx.compose.ui.graphics.TransformOrigin]. */
internal fun hintTip(caret: HintCaret?, k: Float, size: androidx.compose.ui.geometry.Size): androidx.compose.ui.graphics.TransformOrigin = when {
    caret == null || size.width <= 0f || size.height <= 0f -> androidx.compose.ui.graphics.TransformOrigin.Center
    caret.side == HintCaret.Side.DOWN -> androidx.compose.ui.graphics.TransformOrigin((caret.at * k / size.width).coerceIn(0f, 1f), 1f)
    else -> androidx.compose.ui.graphics.TransformOrigin(0f, (caret.at * k / size.height).coerceIn(0f, 1f))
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
            // An anchor out of sight (below the page's first screen: Game info's cue on a tablet): at the bottom, where it is
            is HintPlace.Above -> if (anchor == null) ((stageWidth - hintWidth) / 2f) to (areaBottom - hintHeight) else {
                val a = anchor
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

    /** Where [fit] put the hint: its [box] (its caret included) and where its caret points ([caretX]: the x in stage px a DOWN caret's tip is at). */
    data class Fit(val box: HintBox, val caret: HintCaret.Side?, val caretX: Float = 0f)

    /**
     * Where a hint goes so that it covers nothing it must not (2026-12-18: on small screens Game info's hint covered Play and App settings,
     * Home's the game's title, and on an iPad it ran off the bottom). [preferred] (its caret [preferredCaret]) stands as it is while it is
     * inside [area] and clear of [anchor] and of every [keep] box by [HintSize.KEEP_AIR] (so the 16:9 look is unchanged). Else the hint
     * looks for room, in this order, each at its own width and then narrower ([HintSize.FIT_WIDTHS], down to [HintSize.MIN_WIDTH];
     * [measure] gives its width and height at most a width wide, caret not included):
     * 1. right over the anchor, pointing down at it (a DOWN caret within the anchor's span and the pill's straight edge), slid sideways
     *    off what it must not cover;
     * 2. beside the anchor's end, pointing at it (a START caret);
     * 3. anywhere in the area, without a caret (the anchor stays lit), nearest to [preferred].
     * Where none of them has room, the last [keep] box (the least important) may be covered, then the one before it; never the anchor.
     * Where even that fails (a stage too small for the hint), [preferred].
     */
    fun fit(preferred: HintBox, preferredCaret: HintCaret.Side?, area: HintBox, anchor: HintBox?, keep: List<HintBox>, width: Float, measure: (Float) -> Pair<Float, Float>): Fit {
        val air = HintSize.KEEP_AIR
        fun inside(b: HintBox) = b.left >= area.left - EPS && b.right <= area.right + EPS && b.top >= area.top - EPS && b.bottom <= area.bottom + EPS
        fun clear(b: HintBox, kept: List<HintBox>) = inside(b) && (anchor == null || !b.overlaps(anchor)) &&
            kept.none { b.overlaps(HintBox(it.left - air, it.top - air, it.right + air, it.bottom + air)) }
        if (clear(preferred, keep)) {
            val caretX = if (anchor != null) (anchor.left + anchor.right) / 2f else 0f
            return Fit(preferred, preferredCaret, caretX)
        }
        val tip = HintSize.CARET / 2f
        val widths = HintSize.FIT_WIDTHS.map { it * width }.filter { it >= minOf(width, HintSize.MIN_WIDTH) - EPS }
        val sizes = HashMap<Float, Pair<Float, Float>>()
        fun size(w: Float) = sizes.getOrPut(w) { measure(w) }
        val cx = (preferred.left + preferred.right) / 2f
        val cy = (preferred.top + preferred.bottom) / 2f
        val nearX = anchor?.let { (it.left + it.right) / 2f } ?: cx
        val nearY = anchor?.let { (it.top + it.bottom) / 2f } ?: cy
        for (n in keep.size downTo 0) {
            val kept = keep.subList(0, n)
            fun xs(w: Float) = buildList {
                add(area.left); add(area.right - w); add(cx - w / 2f)
                if (anchor != null) add((anchor.left + anchor.right) / 2f - w / 2f)
                for (k in kept) { add(k.right + air); add(k.left - air - w) }
            }.map { it.coerceIn(area.left, maxOf(area.left, area.right - w)) }
            if (anchor != null) {
                val ax = (anchor.left + anchor.right) / 2f
                // 1. Over the anchor, its caret down at it
                for (max in widths) {
                    val (w, bh) = size(max)
                    val total = bh + tip
                    val y = anchor.top - HintSize.ANCHOR_GAP - total
                    if (y < area.top - EPS) continue
                    // The caret leaves the pill on its straight lower edge (HintCaretOutline keeps it off the round ends)
                    val m = bh / 2f + tip * 1.5f
                    val best = xs(w).plus(listOf(anchor.left - w + m, anchor.right - m).map { it.coerceIn(area.left, maxOf(area.left, area.right - w)) })
                        .filter { x -> maxOf(anchor.left, x + m) <= minOf(anchor.right, x + w - m) }
                        .map { x -> HintBox(x, y, x + w, y + total) }
                        .filter { clear(it, kept) }
                        .minByOrNull { kotlin.math.abs((it.left + it.right) / 2f - ax) }
                    if (best != null) return Fit(best, HintCaret.Side.DOWN, ax.coerceIn(maxOf(anchor.left, best.left + m), minOf(anchor.right, best.right - m)))
                }
                // 2. Beside the anchor's end, its caret at the anchor's middle
                for (max in widths) {
                    val (w, bh) = size(max)
                    val x = anchor.right + HintSize.ANCHOR_GAP
                    val y = ((anchor.top + anchor.bottom) / 2f - bh / 2f).coerceIn(area.top, maxOf(area.top, area.bottom - bh))
                    val box = HintBox(x, y, x + w + tip, y + bh)
                    if (clear(box, kept)) return Fit(box, HintCaret.Side.START)
                }
            }
            // 3. Anywhere in the area, nearest to its anchor (next to what it talks about; 2026-12-18: nearest to where it would have stood
            // sent a tablet's hint away from the About heading to the header), else to where it would have stood
            for (max in widths) {
                val (w, bh) = size(max)
                val ys = buildList {
                    add(area.top); add(area.bottom - bh); add(cy - bh / 2f)
                    for (k in kept) { add(k.bottom + air); add(k.top - air - bh) }
                    if (anchor != null) { add(anchor.bottom + HintSize.ANCHOR_GAP); add(anchor.top - HintSize.ANCHOR_GAP - bh) }
                }.map { it.coerceIn(area.top, maxOf(area.top, area.bottom - bh)) }
                val best = xs(w).flatMap { x -> ys.map { y -> HintBox(x, y, x + w, y + bh) } }
                    .filter { clear(it, kept) }
                    .minByOrNull { kotlin.math.hypot((it.left + it.right) / 2f - nearX, (it.top + it.bottom) / 2f - nearY) }
                if (best != null) return Fit(best, null)
            }
        }
        val caretX = if (anchor != null) (anchor.left + anchor.right) / 2f else 0f
        return Fit(preferred, preferredCaret, caretX)
    }

    private const val EPS = .5f
}

/**
 * Lays the hint out by [place] in [area] with [HintLayout], over the scrim ([dim], [HintSize.DIM]) with the lifted element above it
 * ([HintLiftLayer]), which stays interactive where it is (the scrim and the copy take no input).
 */
@Composable
private fun HintPlacement(place: HintPlace, area: ContentArea, stage: StageMetrics, dim: Float, lifts: HintLifts?, hint: @Composable (HintCaret?) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val k = stage.dpPerPx * density.density
    // The last box of the lifted element: an exit fade keeps the card where it was after the element let go of it
    val last = remember { arrayOfNulls<Rect>(1) }
    // What the hint keeps clear of comes in window coordinates; the layer may sit offset in the window (a letterboxed stage) and scaled
    // (the interface size is a transform), so it is mapped through the layer's own coordinates
    var coords by remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxSize().onGloballyPositioned { coords = it }) { constraints ->
        val stageWidth = constraints.maxWidth / k
        val stageHeight = constraints.maxHeight / k
        val c = coords?.takeIf { it.isAttached }
        fun box(r: Rect): HintBox {
            val a = c?.windowToLocal(r.topLeft) ?: r.topLeft
            val b = c?.windowToLocal(r.bottomRight) ?: r.bottomRight
            return HintBox(a.x / k, a.y / k, b.x / k, b.y / k)
        }
        val areaBox = HintBox(HintSize.SIDE + stage.safe.left, area.top, stageWidth - HintSize.SIDE - stage.safe.right, stageHeight - area.bottom)
        fun inSight(b: HintBox) = b.width > 0f && b.height > 0f && b.overlaps(areaBox)
        // The lifts' boxes are in this layer's own px (HintLifts.place), read here so a move lays the card out again without recomposing
        fun lifted(r: Rect) = HintBox(r.left / k, r.top / k, r.right / k, r.bottom / k)
        val main = if (place.anchored) (lifts?.box?.also { last[0] = it } ?: last[0])?.let(::lifted) else null
        // An anchor out of sight (an empty box: cut away by a scroll, or below the content area) is no anchor: nothing to point at; an
        // Above's alternate lift in sight takes its place, and is the element lifted
        val alternate = if (place is HintPlace.Above && main != null && !inSight(main)) lifts?.alternateBox?.let(::lifted)?.takeIf(::inSight) else null
        lifts?.alternateShown = alternate != null
        val anchorBox = alternate ?: main?.takeIf { place is HintPlace.DockSide || inSight(it) }
        val keep = when (place) {
            is HintPlace.Above -> place.keep
            is HintPlace.AboveEnd -> place.keep
            else -> emptyList()
        }.map(::box).filter { it.width > 0f && it.height > 0f }
        val width = (if (place is HintPlace.AboveEnd) HintLayout.besideWidth(anchorBox, stageWidth, stage.safe.right) else null)
            ?: HintLayout.width(place, stageWidth, stage.safe.left, stage.safe.right)
        val besideProbe = place is HintPlace.AboveEnd && anchorBox != null && HintLayout.besideWidth(anchorBox, stageWidth, stage.safe.right) != null
        val probeWidth = if (besideProbe) width - HintSize.CARET / 2f else width
        val probe = subcompose("probe") { hint(null) }.first().measure(Constraints(maxWidth = (probeWidth * k).toInt().coerceAtLeast(1)))
        // Every hint with an anchor points at it (owner, 2026-12-15): down when it stands over the anchor, to the start when beside it
        val beside = besideProbe
        val downRoom = if (anchorBox != null && !beside) HintSize.CARET / 2f else 0f
        val sideRoom = if (beside) HintSize.CARET / 2f else 0f
        val preferred = HintLayout.place(place, stageWidth, area.top, stageHeight - area.bottom, stage.safe.left, stage.safe.right,
            probe.width / k + sideRoom, probe.height / k + downRoom, anchorBox)
        val preferredSide = when {
            anchorBox == null -> null
            beside -> HintCaret.Side.START
            else -> HintCaret.Side.DOWN
        }
        // Clear of the anchor, of what the screen keeps (its focused control, its title) and inside the content area (HintLayout.fit): the
        // narrower hints it may try are measured only when it needs to look for room
        var probes = 0
        val fit = HintLayout.fit(preferred, preferredSide, areaBox, anchorBox, keep, width) { max ->
            val m = subcompose("probe${probes++}") { hint(null) }.first().measure(Constraints(maxWidth = (max * k).toInt().coerceAtLeast(1)))
            m.width / k to m.height / k
        }
        val box = fit.box
        val caret = when (fit.caret) {
            null -> null
            HintCaret.Side.START -> HintCaret(HintCaret.Side.START, (anchorBox!!.top + anchorBox.bottom) / 2f - box.top)
            HintCaret.Side.DOWN -> HintCaret(HintCaret.Side.DOWN, fit.caretX - box.left)
        }
        val scrim = subcompose("scrim") { HintLiftLayer(dim, lifts) }.first().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        val drawn = subcompose("hint") { hint(caret) }.first().measure(Constraints(maxWidth = kotlin.math.ceil(box.width * k).toInt().coerceAtLeast(1)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            scrim.place(0, 0)
            drawn.place((box.left * k).roundToInt(), (box.top * k).roundToInt())
        }
    }
}


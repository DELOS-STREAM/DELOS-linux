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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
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
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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
    /** The stream menu's tour: its tiles from left to right, one at a time (com.limelight.shell.StreamMenuTour). */
    STREAM_MENU("stream_menu"),
    /** Back in the game after the stream menu's tour: how the input in hand sends Guide to the PC. */
    GUIDE("guide"),
    /** The first PlayStation stream: the PS, touchpad and Create buttons of the input in hand. */
    PLAYSTATION("playstation"),
    /** The first XBOX stream: Back is the XBOX button. */
    XBOX("xbox"),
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

    /**
     * The controls drawn beside a hint's [text] or a row's: [glyphs], or none where the text names buttons itself (a `{B}` token). A key
     * is named in one place only (Steam Deck, 2026-12-19: "Scroll or press ↓ / S" with "↓ / S / wheel" again at the bubble's end): the text
     * keeps the keys, the side cluster stays only for a text without glyphs (a gesture, a key named by its label), for every input.
     */
    fun sideGlyphs(text: String, glyphs: List<List<Glyph>>): List<List<Glyph>> =
        if (glyphs.isEmpty() || GlyphText.parse(text).any { it is GlyphText.Part.Button }) emptyList() else glyphs
}

/**
 * One control of a tour's hint, at the bubble's bottom centre where the Close chip stands: its [glyph] for the input in hand (none for a
 * finger) and [label]; a tap or a click presses it ([FirstUseHintLayer]'s onChip with its [id]).
 */
@Immutable
data class HintChip(val id: String, val glyph: Glyph?, val label: String)

/** A line of a hint card: the controls ([glyphs], alternatives of chords) or an [icon], what to do, and what it gives ([result]). */
@Immutable
data class HintRow(val text: String, val glyphs: List<List<Glyph>> = emptyList(), val icon: String? = null, val result: String? = null) {
    /** The controls drawn beside the text ([FirstUseHints.sideGlyphs]). */
    val sideGlyphs: List<List<Glyph>> get() = FirstUseHints.sideGlyphs(text, glyphs)
}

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
    /** Where a tour stands ("3 / 9"), after the Tip label. */
    val step: String? = null,
    /** A tour's controls in place of the Close chip ([HintChip]), left to right; empty for the Close chip. */
    val chips: List<HintChip> = emptyList(),
) {
    /** The controls drawn at the text's end ([FirstUseHints.sideGlyphs]). */
    val sideGlyphs: List<List<Glyph>> get() = FirstUseHints.sideGlyphs(text, glyphs)
}

/**
 * Where a hint stands in the content area (stage px of the window): over an element with a caret, or at an edge. The element an anchored
 * place points at is the one marked with [Modifier.hintLift] for the hint's kind: it is lifted above the scrim, and the card reads its box.
 * A hint is anchored to what it points at and moves off nothing else; it only stays inside the content area and off its anchor
 * ([HintLayout.fit]).
 */
sealed interface HintPlace {
    /**
     * Centred over the anchor, its caret pointing at the anchor's middle. An anchor out of sight (below the screen) gives way to the
     * kind's alternate lift (`Modifier.hintLift(kind, alternate = true)`) where that one is in sight, else the hint stands at the area's
     * bottom.
     */
    data object Above : HintPlace
    /** On a square stream stage, use the larger side of the anchor across the dock’s upper edge. */
    data object DockSide : HintPlace
    /**
     * Beside the anchor at the content area's end (Home: the covers right of the focused one), else above it; either way landing onto
     * it by [HintSize.ONTO_SHARE].
     */
    data object AboveEnd : HintPlace
    /** At the content area's bottom, centred (a stream: where the stream menu it teaches opens). */
    data object Bottom : HintPlace
    /**
     * Centred in the content area, for a tip about nothing on the screen (a PlayStation stream: the buttons of the controller in hand;
     * owner, 2026-12-19: in the top start corner it floated in a random place, over the statistics and the game's own menu). [below]
     * (stage px): the room a [Bottom] hint shown with it takes at the area's bottom, its gap included; it is centred in the room above.
     */
    data class Center(val below: Float = 0f) : HintPlace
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

    /**
     * Every hint is a capsule (owner, 2026-12-19 evening, replacing the same day's one 84 px corner on straight sides): both ends a half
     * circle of half its height, whatever its size, within its own widths ([MAX_WIDTH], [CARD_MAX_WIDTH]); its content keeps clear of the
     * round ends ([HintCapsule.sides]). It is never widened past its widths (owner, 2026-12-19 evening: the sizes stay the design system's).
     *
     * The least air between the round ends and the text and the controls at the end, measured across, and round the Tip disc, which
     * sits above the capsule's middle (the Close chip is under the text) and is round as the end is: the sides grow with the radius where
     * the arc comes closer ([HintCapsule.sides]).
     */
    const val END_AIR = 24f
    const val DISC_AIR = 12f

    /** The controls drawn at the text's end ([HintContent.sideGlyphs]), their height. */
    const val END_GLYPHS = 30

    /** The Tip disc's diameter and the gap after it: where the text column starts after the start padding. */
    const val DISC = 56f
    const val DISC_GAP = 20f

    /** From the text column's top to its first line of text: the TIP kicker (16 px) and the 4 px under it. */
    const val KICKER = 24f

    /** The air between two of a stream's hints that stand one above the other ([HintPlace.Center] over [HintPlace.Bottom]). */
    const val STACK_GAP = 32f

    /**
     * How much of a card lies on the anchor it lands onto (owner, 2026-12-19: Home's bubble taps onto the focused cover, at least a
     * third of it on the cover): its pointer's tip this share of the card's width inside the anchor's edge beside it, of its height
     * above it (a stage too narrow for beside: 1240 × 1080), where the ripple starts. Every fallback of [HintLayout.fit] keeps it.
     */
    const val ONTO_SHARE = 1f / 3f

    /** The soap-film shimmer's colours round the rim (prototype `build/bubble-proto` variant 6), the last one fading out. */
    val SHIMMER = listOf(Color(0xFF7CF3FF), Color(0xFFC58BFF), Color(0xFFFFD27A), Color(0x007CF3FF))

    /** The ripple's rings: their start and end stroke (stage px) and their alpha, the first and the second. */
    const val RIPPLE_STROKE = 3f
    const val RIPPLE_STROKE_END = .8f
    val RIPPLE_ALPHA = floatArrayOf(.55f, .3f)

    /** The Close chip's glyph (its label is 17 px): 1.6 × the label at least, as the hint bar's. */
    const val CLOSE_GLYPH = 28

    /**
     * The air over the Close chip, apart from the text and the controls above it (owner, 2026-12-19: the B badge sat on the text; it is
     * the bubble's action, at its bottom centre): about .9 em of the hint's 25 px text.
     */
    const val CLOSE_GAP = 22f

    /** The narrowest a hint gets while it looks for room clear of what it must not cover ([HintLayout.fit]). */
    const val MIN_WIDTH = 480f

    /** The widths a hint tries, as fractions of its own, while it looks for room ([HintLayout.fit]), widest first. */
    val FIT_WIDTHS = floatArrayOf(1f, .85f, .72f, .6f, .5f, .42f, .35f)
}

/** The glass's colour on what it blurs: saturated ([HintSize.SATURATION]) and a little darker, the same for every hint. */
fun hintGlassFilter(): ColorFilter =
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(HintSize.SATURATION); timesAssign(ColorMatrix().apply { setToScale(.9f, .9f, .9f, 1f) }) })

/** Whether the hint's glass blurs live (see [liquidGlass]). */
@Composable
private fun hintGlassLive(haze: HazeState?, translucent: Boolean): Boolean =
    (haze != null || translucent) && !LocalReducedMotion.current && liveBlurAllowed(LocalContext.current)

/**
 * The hint glass's translucent gradient fill: over Haze's large glass ([haze]) the light tint of every large glass (G1, [GlassRole.PANEL]:
 * the blur gives the readability), over a window the platform blurs ([live] alone) the prototype's, or denser over none.
 */
private fun hintGlassFill(live: Boolean, haze: Boolean = false): Brush {
    val top = Color.hsl(220f, .30f, .30f)
    val bottom = Color.hsl(222f, .28f, .16f)
    if (haze) return Brush.verticalGradient(listOf(GlassRole.PANEL.overTint(top.copy(alpha = .78f)), GlassRole.PANEL.overTint(bottom.copy(alpha = .84f))))
    return if (live) Brush.verticalGradient(listOf(top.copy(alpha = .42f), bottom.copy(alpha = .5f)))
    // Without a live blur the glass stays glass: the same fill, denser, so the content under it still shows faintly (owner, 2026-12-15:
    // an opaque plate in the stream menu read as a different element)
    else Brush.verticalGradient(listOf(top.copy(alpha = .78f), bottom.copy(alpha = .84f)))
}

/**
 * Liquid glass (owner, 2026-12-16; the first-use hint), the frame round the card's glass: the translucent gradient fill, a 1 px light edge
 * at the top inside and a faint accent2 rim. Over a [haze] source the glass under the fill is large glass (G1, [HintGlassBody], placed in the
 * card by its owner); [translucent]: the platform blurs the window behind already (a window with a background blur), and the content under
 * it is blurred and saturated by its owner (the stream menu's blurUnder, with [hintGlassFilter]): only the fill is drawn. Where live blur
 * cannot run (Android before 12, a TV, Battery Saver, reduced motion, no source) it is the denser plate of the same colours.
 */
@Composable
fun Modifier.liquidGlass(haze: HazeState?, shape: Shape, translucent: Boolean = false, shimmer: (() -> Float)? = null): Modifier {
    val live = hintGlassLive(haze, translucent)
    // Over a source the fill lies on the card's glass ([HintGlassBody]), which is drawn inside the card
    val blur = if (live && haze != null) Modifier else Modifier.background(hintGlassFill(live))
    val stage = LocalStage.current
    val rim = hintRim(LocalDelosColors.current.accent2)
    return this
        // Liquid Glass's dark hairline outside the edge, the pointer's too (G1, [haloLine]), where the card is live glass
        .then(if (live && haze != null) Modifier.haloLine(shape, stage.dpPerPx, glassHaloColor()) else Modifier)
        // As the prototype (.fh): border 1px white .16 and an accent2 rim .14, as ONE 1 px vector stroke centred on the clip's edge, drawn
        // over the clipped glass (owner, 2026-12-18: the outline read jagged). Modifier.border rasterises a generic outline (the caret's)
        // into a cached bitmap and clears its outer half with a mask scaled by a pixel, so its line was uneven along the curves and
        // resampled while the bubble scaled; and the glass's clipped edge showed through it
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            drawOutline(outline, rim, style = Stroke(stagePx(1f, stage)))
            // The soap-film shimmer as the bubble lands (Motion "Bubble"): an iridescent band runs once round the rim, over the glass,
            // which keeps its blur; [shimmer] 0 to 1, none at 1
            val p = shimmer?.invoke() ?: 1f
            if (p < 1f) {
                val a = p * 2f * kotlin.math.PI.toFloat()
                val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                val d = androidx.compose.ui.geometry.Offset(kotlin.math.cos(a) * size.width / 2f, kotlin.math.sin(a) * size.height / 2f)
                drawOutline(outline, Brush.linearGradient(HintSize.SHIMMER, start = c + d, end = c - d), alpha = kotlin.math.sin(p * kotlin.math.PI.toFloat()) * .7f,
                    style = Stroke(stagePx(2.5f, stage)))
            }
        }
        .clip(shape)
        .then(blur)
        // The inset top light (0 1px 0 white .22): the outline stroked with a gradient that fades within 3 px, smooth at any corner (a
        // clipped stroke read pixelated, 2026-12-15)
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            val w = stagePx(1f, stage)
            drawOutline(outline, Brush.verticalGradient(0f to Color.White.copy(alpha = .22f), 1f to Color.Transparent, startY = 0f, endY = w * 3f),
                style = Stroke(w * 2f))
        }
}

/**
 * The hint card's glass over a [haze] source (G1: a hint bubble is large glass), under the frame of [liquidGlass]: ONE regular glass under
 * the whole outline, the pointer included, then the gradient fill. Nothing where [liquidGlass] has no live glass over a source.
 *
 * The pointer is the bubble, not a piece stuck onto it (owner, 2026-12-19): [CaretCardGlass] lays one glass in the one outline, its gradient
 * fill and the bezel glow of all large glass along that outline, the pointer included; its rim and top light are [liquidGlass]'s.
 */
@Composable
private fun BoxScope.HintGlassBody(haze: HazeState?, translucent: Boolean, shape: Shape) {
    if (haze == null || !hintGlassLive(haze, translucent)) return
    // Inside the card's clip: the halo is [liquidGlass]'s, outside it
    CaretCardGlass({ shape }, Color.Transparent, haze, hintGlassFill(live = true, haze = true), halo = false)
}

/** The glass's rim: white .16 under [accent2] .14 as one colour, so one stroke draws both (the prototype's border and inset rim). */
internal fun hintRim(accent2: Color): Color {
    val alpha = 1f - (1f - .16f) * (1f - .14f)
    return androidx.compose.ui.graphics.lerp(Color.White, accent2.copy(alpha = 1f), .14f / alpha).copy(alpha = alpha)
}

/**
 * The capsule's round ends (pure; tested by `HintCaretShapeTest`): how far in from its sides they come, and the side paddings that keep
 * the card's content clear of them (owner, 2026-12-19 evening: every hint a capsule, its content never touching the round ends).
 */
object HintCapsule {
    /** How far the round end of a capsule [height] tall lies in from its side at [y] from its top. */
    fun inset(height: Float, y: Float): Float {
        val r = height / 2f
        val d = r - y.coerceIn(0f, height)
        return r - kotlin.math.sqrt(maxOf(0f, r * r - d * d))
    }

    /**
     * The start and end padding of a capsule [height] tall (its pointer not included) whose text block lies from [top] down [block], at
     * least [start] and [end]: the Tip disc about the block's middle keeps [HintSize.DISC_AIR] from the arc, the text column's corners,
     * its first line of text after the kicker, its last line and the controls at the end [HintSize.END_AIR].
     */
    fun sides(height: Float, top: Float, block: Float, start: Float, end: Float): Pair<Float, Float> {
        val air = HintSize.END_AIR
        val r = height / 2f
        val bottom = top + block
        val middle = top + block / 2f
        val column = HintSize.DISC + HintSize.DISC_GAP
        // The disc inside the end's circle by its air: its centre within r - disc - air of the circle's
        val disc = HintSize.DISC / 2f
        val room = r - disc - HintSize.DISC_AIR
        val dy = kotlin.math.abs(r - middle)
        val discStart = r - disc - kotlin.math.sqrt(maxOf(0f, room * room - dy * dy))
        val s = maxOf(start, discStart, inset(height, top) + air - column, inset(height, bottom) + air - column)
        val e = maxOf(end, inset(height, top + HintSize.KICKER) + air, inset(height, bottom) + air,
            inset(height, middle - HintSize.END_GLYPHS / 2f) + air)
        return s to e
    }
}

/**
 * The first-use hint (new element, docs/DESIGN_SYSTEM.md "First-use hint"): a glass capsule, a card for rows and a note too, with the
 * accent2 Tip disc, the text, the controls that do it at its end, and its Close chip at its bottom centre (B, a remote's Back, an X disc
 * for a finger) that a tap or a click presses too. It never takes the focus and blocks no input but B; it has no timer: it stays until
 * its feature is used or it is closed. [caret]: where its pointer comes out.
 */
@Composable
fun FirstUseHintCard(content: HintContent, haze: HazeState?, onClose: () -> Unit, modifier: Modifier = Modifier, caret: HintCaret? = null, translucent: Boolean = false,
                     onGlass: ((Path?) -> Unit)? = null, shimmer: (() -> Float)? = null, onChip: (String) -> Unit = {}) {
    val colors = LocalDelosColors.current
    // A capsule in every hint (owner, 2026-12-19 evening): both ends a half circle of half its height, the pointer one contour with it
    val stage = LocalStage.current
    val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
    val shape = remember(caret, k) {
        if (caret != null) HintCaretShape(caret.at * k, HintSize.CARET / 2f * k, caret.side == HintCaret.Side.START) else CircleShape
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    if (onGlass != null) DisposableEffect(Unit) { onDispose { onGlass(null) } }
    val down = if (caret?.side == HintCaret.Side.DOWN) HintSize.CARET / 2f else 0f
    val lead = if (caret?.side == HintCaret.Side.START) HintSize.CARET / 2f else 0f
    // The least sides (owner, 2026-12-15: the Tip disc and the end glyphs keep clear of the round ends); a taller capsule's ends come
    // further in, and the sides grow with them (HintCapsule.sides)
    val base = if (content.card) 44f to 56f else 30f to 44f
    val top = if (content.card) 26f else 18f
    val bottom = (if (content.card) 28f else 18f) + down
    Box(
        modifier.widthIn(max = (if (content.card) HintSize.CARD_MAX_WIDTH else HintSize.MAX_WIDTH).px)
            // The glass's outline in window px, for a host that blurs what lies under it itself ([BackdropUnderHint])
            .then(if (onGlass == null) Modifier else Modifier.onGloballyPositioned { c ->
                val o = shape.createOutline(androidx.compose.ui.geometry.Size(c.size.width.toFloat(), c.size.height.toFloat()), direction, density)
                onGlass(Path().apply { addOutline(o); translate(c.positionInWindow()) })
            })
            .liquidGlass(haze, shape, translucent, shimmer)
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
    ) {
    HintGlassBody(haze, translucent, shape)
    // The Close chip is the bubble's action at its bottom centre, the body's middle (owner, 2026-12-19: the same place in every hint). The
    // text block's height for a width is asked first (intrinsics), so the sides that keep it clear of the round ends are known before it
    // is measured once
    androidx.compose.ui.layout.Layout({
        Row(
            horizontalArrangement = Arrangement.spacedBy(HintSize.DISC_GAP.px),
            // The Tip disc is centred on the text block in every hint, rows or not (owner, 2026-12-15)
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(56.px).clip(CircleShape).background(colors.accent2.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                Symbol(content.icon, 30.tpx, colors.accent2Text, filled = true)
            }
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.px)) {
                val kicker = TextStyle(color = colors.accent2Text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 16.tpx, letterSpacing = .2.em)
                Row(horizontalArrangement = Arrangement.spacedBy(10.px)) {
                    BasicText(stringResource(R.string.hint_tip).uppercase(), style = kicker)
                    content.step?.let { BasicText(it, style = kicker.copy(color = colors.text2)) }
                }
                GlyphTextView(content.text, TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 25.tpx, lineHeight = 1.35.em))
                if (content.rows.isNotEmpty()) Column(Modifier.padding(top = 10.px), verticalArrangement = Arrangement.spacedBy(10.px)) {
                    content.rows.forEach { row -> HintRowLine(row) }
                }
                content.note?.let {
                    BasicText(it, Modifier.padding(top = 4.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.35.em))
                }
            }
            val side = content.sideGlyphs
            if (side.isNotEmpty()) GlyphAlternatives(side, HintSize.END_GLYPHS)
        }
        if (content.chips.isEmpty()) HintChipPill("hintClose", Glyph.B, stringResource(R.string.hint_close), Symbols.CLOSE, onClose)
        else Row(horizontalArrangement = Arrangement.spacedBy(10.px)) {
            content.chips.forEach { HintChipPill("hintChip" + it.id, it.glyph, it.label, null) { onChip(it.id) } }
        }
    }) { (row, close), constraints ->
        val chip = close.measure(Constraints())
        val gap = HintSize.CLOSE_GAP * k
        fun inner(s: Float, e: Float) = (constraints.maxWidth - (lead + s + e) * k).roundToInt().coerceAtLeast(0)
        var sides = base
        for (pass in 0 until 3) {
            val (s, e) = sides
            val block = row.maxIntrinsicHeight(inner(s, e)) / k
            val need = HintCapsule.sides(top + block + (gap + chip.height) / k + bottom - down, top, block, base.first, base.second)
            if (need.first <= s + .5f && need.second <= e + .5f) break
            sides = maxOf(need.first, s) to maxOf(need.second, e)
        }
        val (s, e) = sides
        val text = row.measure(Constraints(maxWidth = inner(s, e)))
        val width = maxOf((lead + s + e) * k + text.width, lead * k + chip.width).roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = ((top + bottom) * k + text.height + gap + chip.height).roundToInt()
        layout(width, height) {
            text.placeRelative(((lead + s) * k).roundToInt(), (top * k).roundToInt())
            chip.placeRelative(((lead * k + width - chip.width) / 2f).roundToInt(), (top * k + text.height + gap).roundToInt())
        }
    }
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
        val side = row.sideGlyphs
        if (side.isNotEmpty()) GlyphAlternatives(side, 28)
        row.icon?.let { Symbol(it, 30.tpx, colors.accentText, filled = true) }
        GlyphTextView(row.text, style, Modifier.weight(1f, fill = false))
        row.result?.let {
            BasicText("\u2192", style = style.copy(color = colors.text3, fontSize = 22.tpx))
            BasicText(it, style = style.copy(color = colors.text, fontWeight = FontWeight.Bold))
        }
    }
}

/**
 * A chip at the bubble's bottom: the Close chip (B; a TV remote's Back; a small X disc for a finger or the pointer, "Close") or a tour's
 * ([HintChip]). Its [glyph] for the input in use; for a finger or the pointer the [touchSymbol] in a small disc, or a little air without
 * one. A tap or a click presses it ([key] tells the chips apart).
 */
@Composable
private fun HintChipPill(key: String, glyph: Glyph?, label: String, touchSymbol: String?, onTap: () -> Unit) {
    val colors = LocalDelosColors.current
    val kind = ControllerGlyphs.kind
    Row(
        Modifier.pointerTap(999f, key = key, onTap = onTap).clip(CircleShape).background(Color.White.copy(alpha = .08f))
            .padding(start = 6.px, end = 14.px, top = 5.px, bottom = 5.px),
        horizontalArrangement = Arrangement.spacedBy(8.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        val shown = glyph?.forKind(kind)
        // A glyph that labels a control beside its own label is at least 1.6 × the label (docs/DESIGN_SYSTEM.md "Input glyphs in text"; owner,
        // 2026-12-18: the B at 24 px was hard to read)
        if (shown != null && kind != InputKind.TOUCH && kind != InputKind.POINTER) GlyphButton(shown, HintSize.CLOSE_GLYPH)
        else if (touchSymbol != null) {
            Box(Modifier.size(HintSize.CLOSE_GLYPH.px).clip(CircleShape).background(Color.White.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                Symbol(touchSymbol, 16.tpx, colors.text)
            }
        } else Box(Modifier.size(6.px))
        BasicText(label, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 17.tpx))
    }
}

/**
 * The outline of a hint with its caret as ONE contour (owner, 2026-12-16): the capsule and a tail under it with concave fillets at its
 * base and a rounded tip, so the clip, the blur, the fill and the 1 px border all follow the same line and no seam crosses the tail's
 * base. Pure (tested by `TutorialRemasterFitTest`): [commands] in px for a box [width] × [height] (the tail included, [tip] tall), its ends
 * half circles of half the box's height (owner, 2026-12-19 evening: every hint a capsule), the tail's middle at [caretX], clamped to the
 * straight edge between the round ends. The contour has no corner anywhere (owner, 2026-12-18: the outline read jagged): the ends are
 * circular arcs as every other pill's ([Command.Cubic]), and each piece of the tail leaves in the direction the one before it arrives.
 */
object HintCaretOutline {
    sealed interface Command {
        data class Move(val x: Float, val y: Float) : Command
        data class Line(val x: Float, val y: Float) : Command
        data class Quad(val cx: Float, val cy: Float, val x: Float, val y: Float) : Command
        data class Cubic(val c1x: Float, val c1y: Float, val c2x: Float, val c2y: Float, val x: Float, val y: Float) : Command
    }

    /** A cubic's handle for a quarter circle, as a fraction of its radius. */
    private const val ARC = .5522848f

    fun commands(width: Float, height: Float, caretX: Float, tip: Float): List<Command> {
        val box = height - tip
        val r = minOf(box / 2f, width / 2f)
        val cx = caretX.coerceIn(r + baseHalf(tip), maxOf(r + baseHalf(tip), width - r - baseHalf(tip)))
        val a = r * (1f - ARC)
        return listOf(
            Command.Move(r, 0f), Command.Line(width - r, 0f), Command.Cubic(width - a, 0f, width, a, width, r),
            Command.Line(width, box - r), Command.Cubic(width, box - a, width - a, box, width - r, box),
        ) + tail(cx, box, tip) + listOf(
            Command.Line(r, box), Command.Cubic(a, box, 0f, box - a, 0f, box - r),
            Command.Line(0f, r), Command.Cubic(0f, a, a, 0f, r, 0f),
        )
    }

    /** Half the caret's base along the edge it leaves, its fillets included: the one caret shape's footprint ([tail]). */
    fun baseHalf(tip: Float): Float = tip * 1.5f

    /**
     * The caret's tail, the ONE pointer shape of every hint in every direction (owner, 2026-12-18): from the edge at [box] (y) and
     * [cx] + [baseHalf] round to [cx] − [baseHalf], [tip] long: concave fillets at its base, shoulders, a rounded tip. A caret in another
     * direction is this turned ([HintCaretShape]). No piece meets the next at a corner (owner, 2026-12-18: the joint read jagged): a
     * fillet leaves the edge along it and arrives along the side, the side runs into the round tip's tangent. [lean] (radians): the edge
     * at the base is not straight but turns out of the box by this much at each end (a caret on a round end's arc), and the fillets
     * follow it.
     */
    fun tail(cx: Float, box: Float, tip: Float, lean: Float = 0f): List<Command> {
        val half = tip
        val fillet = tip * .5f
        val round = tip * .25f
        val end = box + tip
        val shoulder = .35f
        // The side runs from the fillet's corner (cx + half, box) to the tip (cx, end) at 45°; the handles of the fillet's cubic are a
        // third of the tip long along the edge and along the side (with no lean, exactly the quadratic fillet of the corner)
        val edge = tip / 3f
        val side = tip * shoulder * 2f / 3f
        val cos = kotlin.math.cos(lean)
        val sin = kotlin.math.sin(lean)
        val sx = cx + half * (1f - shoulder)
        val sy = box + tip * shoulder
        return listOf(
            Command.Line(cx + half + fillet, box),
            Command.Cubic(cx + half + fillet - edge * cos, box + edge * sin, sx + side, sy - side, sx, sy),
            Command.Line(cx + round, end - round), Command.Quad(cx, end, cx - round, end - round),
            Command.Line(2 * cx - sx, sy),
            Command.Cubic(2 * cx - sx - side, sy - side, cx - half - fillet + edge * cos, box + edge * sin, cx - half - fillet, box),
        )
    }
}

/**
 * Where a hint's caret points: [DOWN] from its lower edge at [at] px from the start, or [START] from its start end's apex, [at] px from
 * the top (half its height).
 */
data class HintCaret(val side: Side, val at: Float) { enum class Side { DOWN, START } }

/**
 * A hint's capsule with its caret as one contour, the caret [tip] px long: down from the lower edge at [caretX] px from the start
 * ([HintCaretOutline]), or ([start]) out of the start end's apex.
 */
internal class HintCaretShape(private val caretX: Float, private val tip: Float, private val start: Boolean = false) : CaretShape {
    override fun body(size: androidx.compose.ui.geometry.Size) =
        if (start) CaretBody(tip, size.width, size.height / 2f) else CaretBody(0f, size.width, (size.height - tip) / 2f)

    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                               density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val path = Path()
        // The start end is one round arc: the caret comes out of its apex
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
            for (c in HintCaretOutline.tail(0f, 0f, tip, Math.toRadians(b.toDouble()).toFloat())) when (c) {
                is HintCaretOutline.Command.Move -> Unit
                is HintCaretOutline.Command.Line -> path.lineTo(xb - c.y, r + c.x)
                is HintCaretOutline.Command.Quad -> path.quadraticTo(xb - c.cy, r + c.cx, xb - c.y, r + c.x)
                is HintCaretOutline.Command.Cubic -> path.cubicTo(xb - c.c1y, r + c.c1x, xb - c.c2y, r + c.c2x, xb - c.y, r + c.x)
            }
            path.arcTo(circle, 180f + b, 90f - b, false)
            path.close()
            return androidx.compose.ui.graphics.Outline.Generic(path)
        }
        for (c in HintCaretOutline.commands(size.width, size.height, caretX, tip)) when (c) {
            is HintCaretOutline.Command.Move -> path.moveTo(c.x, c.y)
            is HintCaretOutline.Command.Line -> path.lineTo(c.x, c.y)
            is HintCaretOutline.Command.Quad -> path.quadraticTo(c.cx, c.cy, c.x, c.y)
            is HintCaretOutline.Command.Cubic -> path.cubicTo(c.c1x, c.c1y, c.c2x, c.c2y, c.x, c.y)
        }
        path.close()
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/**
 * The hint of [kind] over a screen: [content] placed by [place] in the content area under [header] and over [footer] (the shell's: the
 * status bar and the hint bar; a stream's: its edges), its glass blurring [haze] (the whole screen's source) or the window behind
 * ([translucent]). An anchored [place] waits until the element marked with [Modifier.hintLift] for [kind] is laid out, and lifts it above
 * the scrim ([LocalHintLifts]). Passive: it takes no focus, and a tap reaches only its Close chip. [onPlaced]: where the card stands
 * (stage px), for a host that lays another hint beside it.
 */
@Composable
fun FirstUseHintLayer(
    kind: HintKind?, content: HintContent?, place: HintPlace?, haze: HazeState?, header: ScreenHeader = ScreenHeader.STATUS_BAR,
    footer: ScreenFooter = ScreenFooter.HINT_BAR, translucent: Boolean = false, dim: Float = HintSize.DIM, onGlass: ((Path?) -> Unit)? = null,
    onPlaced: ((HintBox) -> Unit)? = null, onChip: (String) -> Unit = {}, onClose: () -> Unit,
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
        // A bubble (M1, Motion "Bubble"; owner, 2026-12-19): the card taps into place out of its pointer's tip (its centre without a pointer),
        // a ripple runs out from the tip and a shimmer round its rim
        HintPlacement(p, area, stage, dim, lifts, onPlaced, { caret, shimmer ->
            FirstUseHintCard(c, haze, onClose, bubble { hintTip(caret, k, size) }, caret = caret, translucent = translucent, onGlass = onGlass,
                shimmer = shimmer, onChip = onChip)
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
 * (Home: the free area of the hero right of the title, owner 2026-12-16), at most half the area wide; [Bottom]; [Center].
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
        val w = minOf(HintSize.HOME_WIDTH, (stageWidth - HintSize.SIDE - safeRight - a.right) / (1f - HintSize.ONTO_SHARE))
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
            // Landing onto the cover, a share of it on the cover ([HintSize.ONTO_SHARE]; owner, 2026-12-19)
            is HintPlace.AboveEnd -> if (anchor != null && right - anchor.right >= hintWidth * (1f - HintSize.ONTO_SHARE))
                (anchor.right - hintWidth * HintSize.ONTO_SHARE) to ((anchor.top + anchor.bottom) / 2f - hintHeight / 2f).coerceIn(areaTop, maxOf(areaTop, areaBottom - hintHeight))
            // No room beside it (a narrow stage): above it, pointing down into it, the same share of its height on the cover
            else if (anchor != null) ((anchor.left + anchor.right) / 2f - hintWidth / 2f).coerceIn(left, maxOf(left, right - hintWidth)) to
                (anchor.top - hintHeight * (1f - HintSize.ONTO_SHARE)).coerceIn(areaTop, maxOf(areaTop, areaBottom - hintHeight))
            else (right - hintWidth) to areaTop
            is HintPlace.DockSide -> {
                val a = requireNotNull(anchor)
                val x = if (a.left + a.right >= stageWidth) left else right - hintWidth
                x to (minOf(areaBottom, a.top - HintSize.ANCHOR_GAP) - hintHeight).coerceAtLeast(areaTop)
            }
            HintPlace.Bottom -> ((stageWidth - hintWidth) / 2f) to (areaBottom - hintHeight)
            is HintPlace.Center -> ((stageWidth - hintWidth) / 2f) to
                (areaTop + (areaBottom - place.below - areaTop - hintHeight) / 2f).coerceIn(areaTop, maxOf(areaTop, areaBottom - hintHeight))
        }
        return HintBox(x, y, x + hintWidth, y + hintHeight)
    }

    /**
     * The room a [HintPlace.Center] hint leaves under it ([HintPlace.Center.below], stage px): none where no [HintPlace.Bottom] hint shows
     * with it ([bottomShown]), else that one's [bottomHeight] and [HintSize.STACK_GAP]; null while its height is not known yet.
     */
    fun stackBelow(bottomShown: Boolean, bottomHeight: Float?): Float? = if (!bottomShown) 0f else bottomHeight?.let { it + HintSize.STACK_GAP }

    /** Where [fit] put the hint: its [box] (its caret included) and where its caret points ([caretX]: the x in stage px a DOWN caret's tip is at). */
    data class Fit(val box: HintBox, val caret: HintCaret.Side?, val caretX: Float = 0f)

    /**
     * Where a hint goes (owner, 2026-12-18: anchored to its target, never moved off anything else; docs/DESIGN_SYSTEM.md "First-use
     * hint"). [preferred] (its caret [preferredCaret]) stands as it is while it is inside [area] and clear of [anchor]. Only where it would
     * leave the content area (2026-12-18: on an iPad it ran off the bottom) or cover more of its own anchor than it lands onto
     * ([landsOn]) does it look for room, in this order, each at its own width and then narrower ([HintSize.FIT_WIDTHS], down to
     * [HintSize.MIN_WIDTH]; [measure] gives its width and height at most a width wide, caret not included). Every place with an anchor
     * lands onto it by [HintSize.ONTO_SHARE] (owner, 2026-12-19: at 1240 × 1080 Home's tip floated above the cover, off it); only the
     * content area limits it:
     * 1. above the anchor, pointing down into it (a DOWN caret within the anchor's span and the pill's straight edge), slid along it;
     * 2. beside the anchor's end, pointing into it (a START caret);
     * 3. above the anchor at the area's top, more than the share on it, its caret's tip still inside it (at least a third);
     * 4. anywhere in the area, without a caret (the anchor stays lit), nearest to the anchor: above or below it by the same share first.
     * Where even that fails (a stage too small for the hint), [preferred].
     */
    fun fit(preferred: HintBox, preferredCaret: HintCaret.Side?, area: HintBox, anchor: HintBox?, width: Float, measure: (Float) -> Pair<Float, Float>): Fit {
        fun inside(b: HintBox) = b.left >= area.left - EPS && b.right <= area.right + EPS && b.top >= area.top - EPS && b.bottom <= area.bottom + EPS
        fun clear(b: HintBox) = inside(b) && (anchor == null || landsOn(b, anchor))
        val ax = if (anchor != null) (anchor.left + anchor.right) / 2f else 0f
        if (clear(preferred)) return Fit(preferred, preferredCaret, ax)
        val tip = HintSize.CARET / 2f
        val widths = HintSize.FIT_WIDTHS.map { it * width }.filter { it >= minOf(width, HintSize.MIN_WIDTH) - EPS }
        val sizes = HashMap<Float, Pair<Float, Float>>()
        fun size(w: Float) = sizes.getOrPut(w) { measure(w) }
        val cx = (preferred.left + preferred.right) / 2f
        val cy = (preferred.top + preferred.bottom) / 2f
        val nearX = anchor?.let { ax } ?: cx
        val nearY = anchor?.let { (it.top + it.bottom) / 2f } ?: cy
        fun xs(w: Float) = buildList {
            add(area.left); add(area.right - w); add(cx - w / 2f)
            if (anchor != null) add(ax - w / 2f)
        }.map { it.coerceIn(area.left, maxOf(area.left, area.right - w)) }
        // Above the anchor at [y], its caret down into it (within the anchor's span and the pill's straight lower edge: HintCaretOutline
        // keeps it off the round ends), slid along it, nearest to the anchor's middle
        fun above(anchor: HintBox, w: Float, bh: Float, y: Float, ok: (HintBox) -> Boolean): Fit? {
            // The capsule's round ends take half its height on each side; the caret stays on the straight edge between them
            val m = bh / 2f + HintCaretOutline.baseHalf(tip)
            val best = xs(w).plus(listOf(anchor.left - w + m, anchor.right - m).map { it.coerceIn(area.left, maxOf(area.left, area.right - w)) })
                .filter { x -> maxOf(anchor.left, x + m) <= minOf(anchor.right, x + w - m) }
                .map { x -> HintBox(x, y, x + w, y + bh + tip) }
                .filter(ok)
                .minByOrNull { kotlin.math.abs((it.left + it.right) / 2f - ax) } ?: return null
            return Fit(best, HintCaret.Side.DOWN, ax.coerceIn(maxOf(anchor.left, best.left + m), minOf(anchor.right, best.right - m)))
        }
        if (anchor != null) {
            // 1. Above the anchor, the share of its height on it
            for (max in widths) {
                val (w, bh) = size(max)
                val y = anchor.top - (bh + tip) * (1f - HintSize.ONTO_SHARE)
                if (y < area.top - EPS) continue
                above(anchor, w, bh, y, ::clear)?.let { return it }
            }
            // 2. Beside the anchor's end, its caret at the anchor's middle
            for (max in widths) {
                val (w, bh) = size(max)
                val x = anchor.right - (w + tip) * HintSize.ONTO_SHARE
                val y = ((anchor.top + anchor.bottom) / 2f - bh / 2f).coerceIn(area.top, maxOf(area.top, area.bottom - bh))
                val box = HintBox(x, y, x + w + tip, y + bh)
                if (clear(box)) return Fit(box, HintCaret.Side.START)
            }
            // 3. Above the anchor pushed down by the area's top (owner, 2026-12-19: at least a third on it): more of it on the anchor, its
            // caret's tip still inside it
            for (max in widths) {
                val (w, bh) = size(max)
                val total = bh + tip
                if (anchor.top - total * (1f - HintSize.ONTO_SHARE) >= area.top || area.top + total > anchor.bottom - EPS) continue
                above(anchor, w, bh, area.top, ::inside)?.let { return it }
            }
        }
        // 4. Anywhere in the area, nearest to its anchor (next to what it talks about), else to where it would have stood
        for (max in widths) {
            val (w, bh) = size(max)
            val ys = buildList {
                add(area.top); add(area.bottom - bh); add(cy - bh / 2f)
                if (anchor != null) { add(anchor.bottom - bh * HintSize.ONTO_SHARE); add(anchor.top - bh * (1f - HintSize.ONTO_SHARE)) }
            }.map { it.coerceIn(area.top, maxOf(area.top, area.bottom - bh)) }
            val best = xs(w).flatMap { x -> ys.map { y -> HintBox(x, y, x + w, y + bh) } }
                .filter(::clear)
                .minByOrNull { kotlin.math.hypot((it.left + it.right) / 2f - nearX, (it.top + it.bottom) / 2f - nearY) }
            if (best != null) return Fit(best, null)
        }
        return Fit(preferred, preferredCaret, ax)
    }

    /**
     * Whether [box] is off [anchor] or lands onto it ([HintSize.ONTO_SHARE]): beside its end by at most that share of its width, or above
     * or below it by at most that share of its height.
     */
    fun landsOn(box: HintBox, anchor: HintBox): Boolean = !box.overlaps(anchor) ||
        box.left >= anchor.right - box.width * HintSize.ONTO_SHARE - EPS ||
        box.bottom <= anchor.top + box.height * HintSize.ONTO_SHARE + EPS ||
        box.top >= anchor.bottom - box.height * HintSize.ONTO_SHARE - EPS

    private const val EPS = .5f
}

/**
 * Lays the hint out by [place] in [area] with [HintLayout], over the scrim ([dim], [HintSize.DIM]) with the lifted element above it
 * ([HintLiftLayer]), which stays interactive where it is (the scrim and the copy take no input).
 */
@Composable
private fun HintPlacement(place: HintPlace, area: ContentArea, stage: StageMetrics, dim: Float, lifts: HintLifts?, onPlaced: ((HintBox) -> Unit)?,
                          hint: @Composable (HintCaret?, (() -> Float)?) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val k = stage.dpPerPx * density.density
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    val glide = remember { HintGlide(scope) }
    // The landing (Motion "Bubble"): the ripple from the tip and the rim's shimmer, as the card appears and as it pops out of a new tip;
    // none with reduced motion or the Android TV look
    val landing = remember { androidx.compose.animation.core.Animatable(1f) }
    val lands = !reduced && !TvLook.on
    androidx.compose.runtime.LaunchedEffect(glide.pops, lands) {
        if (!lands) return@LaunchedEffect
        landing.snapTo(0f)
        landing.animateTo(1f, tween(Motion.RIPPLE_DELAY + Motion.RIPPLE_MS, easing = androidx.compose.animation.core.LinearEasing))
    }
    val shimmer: () -> Float = { (landing.value * (Motion.RIPPLE_DELAY + Motion.RIPPLE_MS) / Motion.SHIMMER_MS).coerceAtMost(1f) }
    val accent2 = LocalDelosColors.current.accent2
    // The tip in this layer's px, read while the ripple draws (the card's height is the last measured)
    val drawnHeight = remember { floatArrayOf(0f) }
    // The last box of the lifted element: an exit fade keeps the card where it was after the element let go of it
    val last = remember { arrayOfNulls<Rect>(1) }
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val stageWidth = constraints.maxWidth / k
        val stageHeight = constraints.maxHeight / k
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
        val width = (if (place is HintPlace.AboveEnd) HintLayout.besideWidth(anchorBox, stageWidth, stage.safe.right) else null)
            ?: HintLayout.width(place, stageWidth, stage.safe.left, stage.safe.right)
        val besideProbe = place is HintPlace.AboveEnd && anchorBox != null && HintLayout.besideWidth(anchorBox, stageWidth, stage.safe.right) != null
        val probeWidth = if (besideProbe) width - HintSize.CARET / 2f else width
        val probe = subcompose("probe") { hint(null, null) }.first().measure(Constraints(maxWidth = (probeWidth * k).toInt().coerceAtLeast(1)))
        // Every hint with an anchor points at it (owner, 2026-12-15): down when it stands over the anchor, to the start when beside it
        val beside = besideProbe
        // An Above hint whose anchor is out of sight stands at the content area's bottom pointing down, at what lies below
        // (owner, 2026-12-20: Game info on the shortest stages, which draw no cue)
        val pointsBelow = anchorBox == null && place is HintPlace.Above
        val downRoom = if (anchorBox != null && !beside || pointsBelow) HintSize.CARET / 2f else 0f
        val sideRoom = if (beside) HintSize.CARET / 2f else 0f
        val preferred = HintLayout.place(place, stageWidth, area.top, stageHeight - area.bottom, stage.safe.left, stage.safe.right,
            probe.width / k + sideRoom, probe.height / k + downRoom, anchorBox)
        val preferredSide = when {
            pointsBelow -> HintCaret.Side.DOWN
            anchorBox == null -> null
            beside -> HintCaret.Side.START
            else -> HintCaret.Side.DOWN
        }
        // Off its anchor and inside the content area (HintLayout.fit): the narrower hints it may try are measured only when it needs room
        var probes = 0
        val fit = HintLayout.fit(preferred, preferredSide, areaBox, anchorBox, width) { max ->
            val m = subcompose("probe${probes++}") { hint(null, null) }.first().measure(Constraints(maxWidth = (max * k).toInt().coerceAtLeast(1)))
            m.width / k to m.height / k
        }
        val box = fit.box
        onPlaced?.invoke(box)
        val at = when (fit.caret) {
            null -> 0f
            // Out of the round start end's apex
            HintCaret.Side.START -> box.height / 2f
            HintCaret.Side.DOWN -> if (pointsBelow) box.width / 2f else fit.caretX - box.left
        }
        // The card follows its anchor (owner, 2026-12-18: the Home tip jumped when the focus went from the wide cover to the next): it
        // moves with it, and glides from where it stood when the anchor is another element, its caret sliding along its edge; a caret on
        // another side pops it out and in again at the new place
        glide.aim(box.left, box.top, box.width, fit.caret, at, lifts?.element ?: 0, alternate != null, still = reduced)
        val caret = glide.side?.let { HintCaret(it, glide.at()) }
        val scrim = subcompose("scrim") { HintLiftLayer(dim, lifts) }.first().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        val drawn = subcompose("hint") { hint(caret, if (lands && caret != null) shimmer else null) }.first()
            .measure(Constraints(maxWidth = kotlin.math.ceil(glide.width * k).toInt().coerceAtLeast(1)))
        drawnHeight[0] = drawn.height.toFloat()
        // The ripple lies over the lifted cover and under the card: it starts where the card touches its anchor
        val ripple = if (lands && caret != null) subcompose("ripple") {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val side = glide.side ?: return@Canvas
                val x = glide.x() * k
                val y = glide.y() * k
                val tip = if (side == HintCaret.Side.START) Offset(x, y + glide.at() * k) else Offset(x + glide.at() * k, y + drawnHeight[0])
                hintRipple(landing.value, tip, k, accent2)
            }
        }.first().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight)) else null
        layout(constraints.maxWidth, constraints.maxHeight) {
            scrim.place(0, 0)
            ripple?.place(0, 0)
            drawn.placeWithLayer((glide.x() * k).roundToInt(), (glide.y() * k).roundToInt()) {
                val pop = glide.pop.value
                if (pop != 1f) {
                    val s = Motion.BUBBLE_FROM + (1f - Motion.BUBBLE_FROM) * pop
                    scaleX = s
                    scaleY = s
                    alpha = pop.coerceIn(0f, 1f)
                    transformOrigin = hintTip(caret, k, size)
                }
            }
        }
    }
}

/**
 * The bubble's landing ripple (Motion "Bubble"; owner, 2026-12-19): at [progress] (0 to 1 over [Motion.RIPPLE_DELAY] + [Motion.RIPPLE_MS])
 * two accent2 rings run out from [tip] ([k] px per stage px), each over [Motion.RIPPLE_MS] on [EaseOut] to [Motion.RIPPLE_REACH], the
 * second [Motion.RIPPLE_DELAY] later, thinning ([HintSize.RIPPLE_STROKE] to [HintSize.RIPPLE_STROKE_END]) and fading
 * ([HintSize.RIPPLE_ALPHA]).
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.hintRipple(progress: Float, tip: Offset, k: Float, accent2: Color) {
    if (progress >= 1f) return
    val total = (Motion.RIPPLE_DELAY + Motion.RIPPLE_MS).toFloat()
    for (ring in 0..1) {
        val a = ((progress * total - ring * Motion.RIPPLE_DELAY) / Motion.RIPPLE_MS).coerceIn(0f, 1f)
        if (a <= 0f || a >= 1f) continue
        val r = (10f + Motion.RIPPLE_REACH * EaseOut.transform(a)) * k
        val w = (HintSize.RIPPLE_STROKE + (HintSize.RIPPLE_STROKE_END - HintSize.RIPPLE_STROKE) * a) * k
        drawCircle(accent2.copy(alpha = (1f - a) * HintSize.RIPPLE_ALPHA[ring]), r, tip, style = Stroke(w))
    }
}

/**
 * Where a hint's card stands (stage px): where [HintLayout.fit] puts it, plus an offset. While its anchor is the same element the card
 * moves with it (a scrolling row carries it along, no lag); when the anchor becomes another element (the focus went to the next cover)
 * it stays where it stood and that offset glides away on the geometry spring ([Motion.GEO_STIFFNESS], [Motion.GEO_DAMPING]), as the
 * gliding focus ring does, its caret sliding along its edge. A caret on another side (or none) deflates the card into its old tip and
 * bubbles it out of the new one ([pop]). Its width follows at once. [still] (reduced motion): it stands where it goes.
 */
private class HintGlide(private val scope: kotlinx.coroutines.CoroutineScope) {
    private val dx = androidx.compose.animation.core.Animatable(0f)
    private val dy = androidx.compose.animation.core.Animatable(0f)
    private val dAt = androidx.compose.animation.core.Animatable(0f)
    val pop = androidx.compose.animation.core.Animatable(1f)
    var side by androidx.compose.runtime.mutableStateOf<HintCaret.Side?>(null)
        private set
    var width by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    /** Bumped as the card pops out of a new tip (its landing ripple and shimmer run again). */
    var pops by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    // Where fit puts it now; read in the same measure and placement pass that sets it
    private var left = 0f
    private var top = 0f
    private var caretAt = 0f
    // An offset taken this pass, until its animation has snapped to it (snapTo is a coroutine): no frame shows the card at the new place
    private var held: FloatArray? = null
    private var placed = false
    private var anchor = 0
    private var alternate = false
    private var aimed = FloatArray(4)
    private var aimedSide: HintCaret.Side? = null
    private var flip: kotlinx.coroutines.Job? = null

    fun x(): Float = left + (held?.get(0) ?: dx.value)
    fun y(): Float = top + (held?.get(1) ?: dy.value)
    fun at(): Float = caretAt + (held?.get(2) ?: dAt.value)

    fun aim(l: Float, t: Float, w: Float, to: HintCaret.Side?, a: Float, element: Int, alt: Boolean, still: Boolean) {
        aimed = floatArrayOf(l, t, w, a)
        aimedSide = to
        val other = element != anchor || alt != alternate
        anchor = element
        alternate = alt
        if (!placed || still) {
            placed = true
            flip?.cancel()
            side = to
            width = w
            left = l; top = t; caretAt = a
            if (dx.value != 0f || dy.value != 0f || dAt.value != 0f || pop.value != 1f) settle(0f, 0f, 0f, snapPop = true)
            return
        }
        // Deflating at the old place: it stays there, and comes out where it goes by then
        if (flip?.isActive == true) return
        if (to != side) {
            flip = scope.launch {
                pop.animateTo(0f, tween(Motion.EXIT, easing = Motion.In))
                val (nl, nt, nw, na) = aimed
                side = aimedSide
                width = nw
                left = nl; top = nt; caretAt = na
                dx.snapTo(0f); dy.snapTo(0f); dAt.snapTo(0f)
                pops++
                pop.animateTo(1f, androidx.compose.animation.core.spring(Motion.BUBBLE_DAMPING, Motion.BUBBLE_STIFFNESS))
            }
            return
        }
        if (other) settle(x() - l, y() - t, if (side == null) 0f else at() - a, snapPop = false)
        left = l; top = t; caretAt = a
        width = w
    }

    /** Holds the card at offset ([ox], [oy], [oAt]) from where it goes and glides that away. */
    private fun settle(ox: Float, oy: Float, oAt: Float, snapPop: Boolean) {
        val start = floatArrayOf(ox, oy, oAt)
        held = start
        val geo = androidx.compose.animation.core.spring<Float>(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, visibilityThreshold = .25f)
        scope.launch {
            dx.snapTo(ox); dy.snapTo(oy); dAt.snapTo(oAt)
            if (snapPop) pop.snapTo(1f)
            if (held === start) held = null
            if (ox == 0f && oy == 0f && oAt == 0f) return@launch
            launch { dx.animateTo(0f, geo) }
            launch { dy.animateTo(0f, geo) }
            launch { dAt.animateTo(0f, geo) }
        }
    }
}


package com.limelight.shell.ui

import kotlin.math.roundToInt
import com.limelight.shell.data.rememberSmallPicture
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.limelight.shell.keyboard.LocalTextEntry
import com.limelight.shell.keyboard.TextFieldSpec
import com.limelight.shell.keyboard.TextEntrySession
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.wrapContentHeight
import com.limelight.shell.ContextMenu
import com.limelight.shell.data.Avatar
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import com.limelight.shell.data.rememberAvatarGradient
import com.limelight.shell.data.rememberAvatarImage

/** A centred column that scrolls: the focused element stays this far from the cut edges (a circle's glow reaches about 80 px), which fade over [CENTER_FADE]. */
private const val CENTER_FOCUS_ROOM = 96f
private const val CENTER_FADE = Compact.MARGIN

/** Room inside the scrolling column above its first and under its last element, for a focused element's growth and ring (the scroll cuts there). */
private const val CENTER_RING_ROOM = 24f

/**
 * How much a compact [CenterColumn]'s content is too tall for its area, stage pixels (rule L12, owner 2026-12-18: smaller before
 * scrolling). A shrinkable element of the column (the profile's avatar) takes it off its own size, down to its floor; what is still too
 * tall then scrolls. It only grows while the stage stays the same, so a shrunk element never grows back into the overflow it removed.
 */
class CenterShrink {
    var amount by androidx.compose.runtime.mutableFloatStateOf(0f)
        internal set
}

val LocalCenterShrink = androidx.compose.runtime.staticCompositionLocalOf<CenterShrink?> { null }

/**
 * `.center-col`: a centered column in the content area (docs/DESIGN_SYSTEM.md L1–L2: clear of the status and hint bars, which the interface
 * scale zooms, by the rule's gap). A compact stage scales [gap] with the stage, but never under [minGap] (the focus rule's gap of the
 * column's focusable children, where its scaled gap would bring them too close). What is too tall for the area (the avatar picker's rows on
 * a short stage) scrolls: the focused element keeps its glow's reach from the cut edges, which fade while there is more beyond them.
 * [scroll] gives a standard stage that scrolling column too (the start screen's last resort, [com.limelight.shell.screens.StartFit]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CenterColumn(gap: Float, modifier: Modifier = Modifier, minGap: Float = 0f, scroll: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val stage = LocalStage.current
    if (!stage.compact && !scroll) {
        // Standard shapes show the whole column at once, never a scrolling one, centred in the content area with its original spacing
        // (owner, 2026-12-14, docs/DESIGN_SYSTEM.md "Content area"; the start screens never scroll, L10)
        Box(modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
            // Its headline and circles enter one after the other (docs/GUI.md, "Motion")
            EntranceScope {
                // Measured at its full height: a block taller than the area overflows visibly (the layout check flags it, L10) instead of
                // clipping its children
                Column(Modifier.wrapContentHeight(unbounded = true), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(maxOf(gap, minGap).px), content = content)
            }
        }
        return
    }
    val scroll = rememberScrollState()
    val k = stage.dpPerPx * LocalDensity.current.density
    val bringIntoView = rememberMarginBringIntoView(scroll, before = CENTER_FOCUS_ROOM * k, after = CENTER_FOCUS_ROOM * k, stagePx = k)
    val shows = scroll.edgeShows()
    val scrolls = scroll.maxValue in 1 until Int.MAX_VALUE
    // Smaller before scrolling (L12): what overflows is handed to the column's shrinkable elements first
    val shrink = remember(stage.stageWidth, stage.stageHeight) { CenterShrink() }
    if (scrolls && !scroll.isScrollInProgress) SideEffect { shrink.amount += scroll.maxValue / k }
    // The column is as wide as the stage, so nothing is cut at its sides
    Box(modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
        // Its headline and circles enter one after the other (docs/GUI.md, "Motion")
        EntranceScope {
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, LocalCenterShrink provides shrink) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(
                            // The whole content column scrolls: a plain fade, no edge dissolve (whole-screen scroll, EdgeDissolve)
                            if (scrolls) Modifier.fadeMask(stage, vertical = true, startClear = 0f, startSolid = CENTER_FADE, endSolid = CENTER_FADE, endClear = 0f, dissolve = false, startShow = shows.start, endShow = shows.end)
                            else Modifier
                        )
                        .smoothWheelScrolling(scroll)
                        .verticalScroll(scroll)
                        .padding(horizontal = Compact.MARGIN.px, vertical = CENTER_RING_ROOM.px),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(maxOf(gap * stage.compactScale, minGap).px),
                    content = content,
                )
            }
        }
    }
}

/** A device's state in one line over its model ([CircleItem]): its glyph ([dot]: a filled dot instead), its [text] and, for a warning, its own [color]. */
@Immutable
data class CircleStatus(val text: String, val icon: String? = null, val filled: Boolean = false, val dot: Color? = null, val color: Color? = null)

@Composable
private fun CircleStatusLine(status: CircleStatus, size: Int = 22, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val ink = status.color ?: colors.text3
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
        if (status.dot != null) Box(Modifier.size(12.px).clip(CircleShape).background(status.dot))
        else if (status.icon != null) Symbol(status.icon, (size + 2).tpx, ink, filled = status.filled)
        BasicText(status.text, style = TextStyle(color = ink, fontFamily = Figtree, fontSize = size.tpx), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
    }
}

/** A [Heading]'s headline size before the interface size: 64, a compact stage's 48; [small] 44, a compact stage's 42. */
fun headingSize(small: Boolean, compact: Boolean): Float = if (small) (if (compact) 42f else 44f) else if (compact) 48f else 64f

/**
 * `.h1` with an optional `.sub` under it. A compact stage sets the headline smaller (48 against 64), both at most the stage's width
 * less 72 px on each side. [small]: the start screen's smaller greeting ([headingSize]; owner 2026-12-06).
 */
@Composable
fun Heading(title: String, sub: String? = null, small: Boolean = false) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    Column(Modifier.staggerEntrance(), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            title,
            style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = headingSize(small, stage.compact).tpx, letterSpacing = (-.01).em, textAlign = TextAlign.Center),
            // A compact stage keeps a long headline 72 px from both edges: it wraps onto a second line instead
            modifier = if (stage.compact) Modifier.widthIn(max = (stage.stageWidth - 2f * Compact.SIDE).px) else Modifier,
        )
        if (sub != null) {
            BasicText(
                sub,
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center),
                modifier = Modifier.padding(top = (if (stage.compact) 10 else 14).px).widthIn(max = (if (stage.compact) minOf(1000f, stage.stageWidth - 2f * Compact.SIDE) else 1000f).px),
            )
        }
    }
}

/** A small spinning ring: something is being downloaded or prepared. [stroke]: the thickness of its line, for a ring that stands around something. */
@Composable
fun Spinner(size: Float, modifier: Modifier = Modifier, color: Color = LocalDelosColors.current.accent, stroke: Float = size * .12f) {
    val turn = rememberInfiniteTransition(label = "spinner")
    val angle by turn.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "spinnerAngle")
    androidx.compose.foundation.Canvas(modifier.size(size.px)) {
        val stroke = this.size.minDimension * (stroke / size)
        drawArc(color.copy(alpha = .25f), 0f, 360f, false, style = Stroke(stroke), topLeft = Offset(stroke / 2, stroke / 2), size = Size(this.size.width - stroke, this.size.height - stroke))
        drawArc(color, angle, 100f, false, style = Stroke(stroke, cap = StrokeCap.Round), topLeft = Offset(stroke / 2, stroke / 2), size = Size(this.size.width - stroke, this.size.height - stroke))
    }
}

/** A [PillButton]'s height and its toolbar size's (`compact`); it wears [FocusSpacing.PILL]. */
const val PILL_HEIGHT = 76f
const val PILL_HEIGHT_COMPACT = 64f

/**
 * `.btn` (and `.btn.primary`): a pill with an icon and a label. [compact] is the toolbar size (64 px, smaller text); [trailing]
 * adds what follows the label (a count badge); [glyph] is the button that presses it, [glyphSize] stage pixels, shown last and only for
 * the kinds of input that have that button ([PillGlyph]): a finger or a mouse presses the pill itself.
 */
@Composable
fun PillButton(
    label: String, icon: String?, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, clickCue: Cue? = Cue.SELECT,
    compact: Boolean = false, trailing: (@Composable RowScope.() -> Unit)? = null, glyph: Glyph? = null, glyphSize: Int = 32,
) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    val content = if (primary) colors.onFill else colors.text
    val gap = (if (compact) 12 else 14).px
    Row(
        modifier
            .focusEffects(
                onClick = onClick, corner = 999f, focusScale = FocusSpacing.PILL.scale, ring = FocusRing(FocusSpacing.PILL.band, FocusSpacing.PILL.outset), glow = FocusGlow(18f, 50f, -12f),
                sweep = primary, clickCue = clickCue, onFocusChange = { focused = it },
            )
            .then(if (primary) Modifier else Modifier.restShadow(CircleShape, focused).glassHalo(CircleShape))
            .clip(CircleShape)
            .then(if (primary) Modifier.background(colors.fill) else Modifier.glass(GlassRole.CONTROL, colors.surface, CircleShape).border(1.px, colors.pillLine, CircleShape))
            .height((if (compact) PILL_HEIGHT_COMPACT else PILL_HEIGHT).px)
            .padding(horizontal = (if (compact) 28 else 40).px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (icon != null) Symbol(icon, (if (compact) 30 else 32).tpx, content, filled = focused)
            BasicText(label, style = TextStyle(color = content, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = (if (compact) 24 else 26).tpx))
            trailing?.invoke(this)
        }
        // Its gap goes with it, so the pill narrows smoothly when the glyph gives way
        if (glyph != null) PillGlyph(glyph, glyphSize, before = gap)
    }
}

/**
 * The avatar's colors (`radial-gradient(circle at 35% 30%, …)`) behind its illustration: the dark muted colors
 * made for an imported avatar (avatars.json), else the ones of its fixed hue.
 */
@Composable
fun AvatarBadge(avatar: Avatar, size: Float, iconSize: Float, modifier: Modifier = Modifier) {
    Box(modifier.size(size.px).clip(CircleShape).avatarBackground(avatar), contentAlignment = Alignment.Center) {
        AvatarArt(avatar, size, iconSize)
    }
}

@Composable
private fun Modifier.avatarBackground(avatar: Avatar): Modifier {
    val gradient = rememberAvatarGradient(avatar.asset)
    val hue = avatar.hue
    return drawBehind {
        val inner = gradient?.c0 ?: hsl(hue, 80f, 62f)
        val outer = gradient?.c1 ?: hsl(hue + 30f, 70f, 38f)
        drawRect(cssRadialCircle(Offset(size.width * .35f, size.height * .3f), size, 0f to inner, 1f to outer))
    }
}

/**
 * The avatar's bundled illustration filling its badge; the white font icon (at [iconSize]) stands in
 * until the image is decoded and fades out as it fades in, and stays when the asset is missing. An
 * image that is cached already is there in the first frame. The badge keeps its size throughout.
 */
@Composable
private fun AvatarArt(avatar: Avatar, size: Float, iconSize: Float) {
    val image by rememberAvatarImage(avatar.asset)
    // The 384 px artwork is drawn far smaller on a badge
    val side = (size * LocalStage.current.dpPerPx * LocalDensity.current.density).roundToInt()
    val bitmap = rememberSmallPicture(image, IntSize(side, side))
    val shown by animateFloatAsState(if (bitmap != null) 1f else 0f, tween(180), label = "avatarArt")
    if (shown < 1f) {
        Box(Modifier.graphicsLayer { alpha = 1f - shown }) { Symbol(avatar.icon, iconSize.tpx, Color.White, filled = true) }
    }
    if (bitmap != null) {
        Image(
            bitmap, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown },
        )
    }
}

/**
 * A `.circle-item`: a focusable circle (176 px, [big] 220 px, or [diameter]) with an icon, its label and an
 * optional meta line with a status dot. [avatar] fills it with the avatar's colors and illustration,
 * [selected] adds the check badge, [pulse] the online pulse ring (`.online-ring`). [width] is a fixed width
 * of the item (a grid's cell), which the label may use; null is the prototype's 220, and on a compact stage as wide as
 * the widest of the circle, the label and the status line ([CircleRowLayout]). The circle's box is always square.
 * [beside]: the label and the status line stand start-aligned beside the circle instead of under it (the start screen's variants,
 * [com.limelight.shell.screens.StartFit]).
 */
@Composable
fun CircleItem(
    icon: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    meta: String? = null,
    metaDot: Color? = null,
    big: Boolean = false,
    selected: Boolean = false,
    pulse: Boolean = false,
    avatar: Avatar? = null,
    diameter: Float? = null,
    width: Float? = null,
    contextMenu: ContextMenu? = null,
    /** The factor of the circle, its icon, badge and spacing (the item's width and its labels keep their size); null: the compact stage's, 1 elsewhere. */
    scale: Float? = null,
    /** Called when the circle gains the focus (the companion screen learns which PC is focused). */
    onFocused: (() -> Unit)? = null,
    beside: Boolean = false,
    /** A line of its own over [meta]: the device's state with its glyph. */
    status: CircleStatus? = null,
    /** How strong the [icon] is: a device that is asleep or off differs from one that is on. */
    iconAlpha: Float = 1f,
    /** A list whose [meta] is a sentence: under the circle it is shown whole, up to three lines, with [metaDot] before its first word. */
    sentence: Boolean = false,
    /** Whether the label under the circle may take two lines; null: as the stage has it. */
    wrapLabel: Boolean? = null,
    /** How much of the texts shows, read while drawing: a circle that only peeks in at an edge shows none, so no text is ever cut. */
    textAlpha: (() -> Float)? = null,
    /** What fills the circle instead of the [icon] on its glass: a player's picture. */
    face: (@Composable () -> Unit)? = null,
    /** The texts instead of [label], [meta] and [status]; they may be wider than the item. */
    text: (@Composable (lit: () -> Float) -> Unit)? = null,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val glide = LocalGlideRing.current
    val rowPlate = LocalRowGlide.current
    val reduced = LocalReducedMotion.current
    var focused by remember { mutableStateOf(false) }
    val lit by animateFloatAsState(if (focused || selected) 1f else 0f, tween(Motion.FOCUS, easing = EaseOut), label = "circleLabel")
    // The same scale as focusEffects, for the check badge that is drawn above the focus ring
    val badgeScale by animateFocusScale(focused, false, CircleRowLayout.FOCUS_SCALE, label = "circleBadge", focusMillis = if (rowPlate != null) Motion.ROW_FOCUS else Motion.FOCUS)
    // The badge pops in when the circle becomes the selected one
    val badgePop by animateFloatAsState(if (selected) 1f else 0f, if (reduced) tween(Motion.FADE, easing = Motion.Ease) else tween(Motion.PILL_POP, easing = EaseSpring), label = "circleBadgePop")
    val cs = scale ?: stage.compactScale
    val compact = stage.compact
    val side = (diameter ?: if (big) CircleRowLayout.BIG_CIRCLE else CircleRowLayout.CIRCLE) * cs
    // A grid's cell keeps its width (a compact stage's is at most 176, its label may run 15 px over each edge); never narrower than the circle
    val fixed = when {
        beside -> null
        // A caller that sizes the circle too has fitted the item's width itself
        width != null -> if (scale != null) width else CircleRowLayout.cellWidth(width, side, compact)
        compact -> null
        else -> CircleRowLayout.ITEM_WIDTH
    }
    val iconSize = (if (big) 96f else 76f) * cs
    // The pulse ring runs only on a circle that shows it, and only with ambient motion: before, every circle ran the infinite
    // transition (pulse or not), which kept a screen redrawing for as long as a circle was composed (docs/gui/PERFORMANCE.md)
    val pulsing = pulse && LocalAmbientMotion.current
    val wave = if (pulsing) rememberEffectLoop(0f, 1f, infiniteRepeatable(tween(2400, easing = EaseOut))) else null
    val circle: @Composable () -> Unit = {
        Box {
            Box(
                modifier
                    .glideTarget(focused)
                    .focusEffects(
                        onClick = onClick, corner = 999f, focusScale = CircleRowLayout.FOCUS_SCALE,
                        ring = if (glide != null) null else FocusRing(CircleRowLayout.LOOK.band, CircleRowLayout.LOOK.outset), glow = FocusGlow(26f, 70f, -16f),
                        contextMenu = contextMenu, onFocusChange = { if (it) onFocused?.invoke() }, onLookChange = { focused = it },
                        glide = rowPlate != null,
                    )
                    .size(side.px)
                    .then(
                        if (wave == null) Modifier
                        else Modifier.drawBehind {
                            // inset -16 px, 2 px accent-2 border, scale .92 → 1.25 while fading out
                            val k = stage.dpPerPx * density
                            val w = wave.value
                            val radius = (size.minDimension / 2f + 16f * k) * (.92f + .33f * w)
                            drawCircle(colors.accent2.copy(alpha = .7f * (1f - w)), radius = radius, style = Stroke(2f * k))
                        }
                    ),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (avatar != null || face != null) Modifier else Modifier.restShadow(CircleShape, focused).glassHalo(CircleShape))
                        .clip(CircleShape)
                        .then(if (avatar != null) Modifier.avatarBackground(avatar) else if (face != null) Modifier else Modifier.glass(GlassRole.CONTROL, colors.surface2, CircleShape).border(1.px, colors.line, CircleShape)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatar != null) AvatarArt(avatar, side, iconSize)
                    else if (face != null) face()
                    else Symbol(icon, iconSize.tpx, if (iconAlpha == 1f) colors.text else colors.text.copy(alpha = iconAlpha), filled = focused)
                }
            }
            if (badgePop > 0f) {
                // `.circle::before` is content, so it lies above the focus ring (a box shadow)
                Box(
                    Modifier
                        .matchParentSize()
                        .zIndex(2f)
                        .graphicsLayer {
                            val pop = Motion.scaleIn(Motion.POP_FROM_PILL, badgePop, reduced)
                            scaleX = badgeScale * pop
                            scaleY = badgeScale * pop
                            alpha = badgePop.coerceIn(0f, 1f)
                        },
                ) {
                    // Centered on the circle's edge at the top right (45°)
                    val edge = side / 2f * (1f - 0.70710677f)
                    val badge = 52f * cs
                    Box(
                        Modifier.offset(x = (side - edge - badge / 2f).px, y = (edge - badge / 2f).px).size(badge.px).clip(CircleShape).background(colors.progress),
                        contentAlignment = Alignment.Center,
                    ) {
                        Symbol(Symbols.CHECK, (26f * cs).tpx, colors.onAccent2)
                    }
                }
            }
        }
    }
    // The focused circle's ring stays off its own label on every stage (the growth, the ring and the label's own air above
    // its letters; owner, 2026-11-29: the fixed 22 px let the ring almost touch the label)
    val labelGap = CircleRowLayout.labelGap(side).px
    // The focused circle's label slides away for the grown ring's focus air (L11; beside it to the right, under it down), in step with the
    // circle's growth (Patterns, "Label slide-away")
    val slide by animateLabelSlide(focused, CircleRowLayout.LABEL_SLIDE, if (rowPlate != null) Motion.ROW_FOCUS else Motion.FOCUS)
    if (beside) {
        Row(Modifier.staggerEntrance(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(labelGap)) {
            circle()
            Box(Modifier.graphicsLayer { translationX = slide * stage.dpPerPx * density; textAlpha?.let { alpha = it() } }) {
                if (text != null) text { lit } else CircleItemText(label, meta, metaDot, big, fixed, beside = true, status) { lit }
            }
        }
    } else {
        Column(
            Modifier.staggerEntrance().then(if (fixed != null) Modifier.width(fixed.px) else Modifier.widthIn(min = side.px)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(labelGap),
        ) {
            circle()
            Box(Modifier.graphicsLayer { translationY = slide * stage.dpPerPx * density; textAlpha?.let { alpha = it() } }.then(if (text != null) Modifier.wrapContentWidth(unbounded = true) else Modifier)) {
                if (text != null) text { lit } else CircleItemText(label, meta, metaDot, big, fixed, beside = false, status, wrap = wrapLabel ?: (!compact || width != null && scale != null), sentence = sentence) { lit }
            }
        }
    }
}

/** The inline content's id of a [CircleItem]'s dot. */
private const val DOT = "dot"

/**
 * [label] broken into the lines it shows at most [width] stage px wide ([LabelWrap]: at spaces and after hyphens only, up to
 * [CircleRowLayout.LABEL_LINES]), one line per `\n`, each measured in [style]. Drawn with soft wrap on (Compose shows one line only where
 * soft wrap is off with an ellipsis); every line fits, so nothing breaks again.
 */
@Composable
private fun wrappedLabel(label: String, style: TextStyle, width: Float): String {
    val measurer = rememberTextMeasurer()
    val widthPx = with(LocalDensity.current) { width.px.toPx() }
    return remember(label, style, widthPx, measurer) {
        LabelWrap.lines(label, widthPx, CircleRowLayout.LABEL_LINES) {
            measurer.measure(it, style, softWrap = false, maxLines = 1).size.width.toFloat()
        }.joinToString("\n")
    }
}

/**
 * A [CircleItem]'s label and status line ([meta] with its [metaDot]): under the circle, centred in the item's [fixed] width (null: a
 * compact stage's own), or [beside] it, start-aligned and at most [CircleRowLayout.BESIDE_TEXT] wide. [lit] is how far the label is lit
 * (focused or selected). Also measured as it is drawn by the start screen's fit ([com.limelight.shell.screens.StartFit]).
 */
@Composable
internal fun CircleItemText(label: String, meta: String?, metaDot: Color?, big: Boolean, fixed: Float?, beside: Boolean, status: CircleStatus? = null,
                            /** The label takes up to two lines of the item's width; else a compact stage's one line. */
                            wrap: Boolean = !LocalStage.current.compact, sentence: Boolean = false,
                            lit: () -> Float) {
    val colors = LocalDelosColors.current
    // The label's hierarchy, the same on every side: a quiet name is the lit one at [CircleRowLayout.LABEL_REST] of its strength
    fun shown() = CircleRowLayout.labelStrength(lit())
    val stage = LocalStage.current
    val compact = stage.compact
    val align = if (beside) TextAlign.Start else TextAlign.Center
    if (beside) {
        Column(Modifier.widthIn(max = CircleRowLayout.BESIDE_TEXT.px), verticalArrangement = Arrangement.spacedBy(8.px)) {
            val style = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx, textAlign = align)
            BasicText(
                wrappedLabel(label, style, CircleRowLayout.BESIDE_TEXT),
                color = { colors.text }, style = style,
                maxLines = CircleRowLayout.LABEL_LINES, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    alpha = shown()
                    translationY = -6f * (1f - lit()) * stage.dpPerPx * density
                },
            )
            // The state and the model are one block, as they are under a circle
            if (status != null) Column {
                CircleStatusLine(status)
                if (meta != null) BasicText(meta, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx, textAlign = align), maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (meta != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
                if (metaDot != null) Box(Modifier.size(12.px).clip(CircleShape).background(metaDot))
                BasicText(meta, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx, textAlign = align),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.px)) {
        val style = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx, textAlign = align)
        BasicText(
            // Two lines of the item's width (a compact stage's: of the widest label) broken between words (LabelWrap), an ellipsis where even
            // they are too short; one line: a long PC name keeps its start and its end
            if (!wrap) label else wrappedLabel(label, style, fixed ?: if (compact) CircleRowLayout.LABEL_MAX else CircleRowLayout.ITEM_WIDTH),
            color = { colors.text }, style = style,
            maxLines = if (!wrap) 1 else CircleRowLayout.LABEL_LINES,
            softWrap = wrap,
            overflow = if (wrap || fixed != null) TextOverflow.Ellipsis else TextOverflow.MiddleEllipsis,
            modifier = Modifier
                .then(
                    when {
                        wrap -> Modifier
                        fixed == null -> Modifier.widthIn(max = CircleRowLayout.LABEL_MAX.px)
                        else -> Modifier.wrapContentWidth(unbounded = true).widthIn(max = (fixed + 30f).px)
                    }
                )
                .graphicsLayer {
                    alpha = shown()
                    translationY = -6f * (1f - lit()) * stage.dpPerPx * density
                },
        )
        if (meta != null) {
            val metaStyle = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 20.tpx, textAlign = align)
            // A big circle's meta always takes two lines' height, so rows whose meta wraps and rows whose meta does not stand
            // equally tall: the start screen's PC and PlayStation sides keep their heading, circles and pill level (#179)
            Box(contentAlignment = Alignment.TopCenter) {
                if (big && status == null) BasicText("", style = metaStyle, minLines = 2)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // A little into the gap on both sides, as a compact stage's name, before it is cut
                if (status != null) CircleStatusLine(status, 20, Modifier.wrapContentWidth(unbounded = true).widthIn(max = ((fixed ?: CircleRowLayout.ITEM_WIDTH) + CircleRowLayout.STATUS_SPILL).px))
                Row(
                    if (compact && fixed == null) Modifier.widthIn(max = CircleRowLayout.META_MAX.px) else Modifier,
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px),
                ) {
                    val inline = sentence && metaDot != null
                    if (metaDot != null && !inline) Box(Modifier.size(12.px).clip(CircleShape).background(metaDot))
                    BasicText(
                        if (inline) buildAnnotatedString { appendInlineContent(DOT, "•"); append(meta) } else AnnotatedString(meta), style = metaStyle,
                        maxLines = if (sentence || compact && fixed != null) 3 else 2, overflow = if (compact || sentence) TextOverflow.Ellipsis else TextOverflow.Clip,
                        inlineContent = if (!inline) emptyMap() else mapOf(DOT to InlineTextContent(Placeholder(20.tpx, 12.tpx, PlaceholderVerticalAlign.TextCenter)) {
                            Box(Modifier.size(12.px).clip(CircleShape).background(metaDot))
                        }),
                    )
                }
                }
            }
        }
    }
}

/**
 * `.circles`: a centered row of circle items. When they do not fit the stage's width they stay in one row that scrolls sideways instead of
 * wrapping into more rows or shrinking (the focus scrolls into view with the next item peeking in, the cut edges fade out); while they fit
 * it is the plain centered row (as many PCs as fit in 1920 do). The items stand [CircleRowLayout.GAP] apart (the prototype's 56 grown to
 * the focus rule's); a compact stage uses [CircleRowLayout.tightGap] when they do not fit with it. Items whose labels stand beside their
 * circles of [beside] px are centred on the row's middle line, in a [LogoRow] on every shape. [gap]: another gap, for items wider than
 * their circles (the XBOX side's).
 */
@Composable
fun Circles(beside: Float? = null, gap: Float? = null, content: @Composable RowScope.() -> Unit) {
    val stage = LocalStage.current
    val compact = stage.compact
    val c = CircleRowLayout
    val wide = (gap ?: c.GAP.gap).px
    val tight = (gap ?: c.tightGap(stage.compactScale)).px
    // One ring glides between the circles (docs/GUI.md, "Motion") instead of every circle fading its own
    GlideRingHost(FocusRing(c.LOOK.band, c.LOOK.outset), corner = 999f, focusScale = c.LOOK.scale) {
        if (beside != null) {
            // Lined up with the status bar on every shape (owner, 2026-12-15); a compact stage's column keeps 48 px at each side, which
            // the row reaches over, so its ends are the screen's own
            LogoRow(
                start = c.logoStart(stage.safe.left, beside),
                end = c.clockEnd(stage.safe.right, c.LABEL_SLIDE),
                gap = gap ?: c.GAP.gap,
                modifier = if (compact) Modifier.overdraw(Compact.MARGIN.px, 0.px) else Modifier,
                content = content,
            )
            return@GlideRingHost
        }
        // The scroll area gets the room of a focused circle's glow on every side (taken back from the layout), so nothing of the focus is cut;
        // a compact stage also keeps a little air above and below for the ring next to the headline
        // The stage's width: a compact row that does not fit inside its 48 px margins scrolls with the gap that lets the item at each cut edge show
        val viewport = remember { mutableIntStateOf(0) }
        val pad = c.SIDE.px
        val peek = c.PEEK.px
        val maxGap = c.MAX_GAP.px
        ScrollRow(
            // The column around it keeps 48 px at each side: the row reaches over them, so its cut edges are the stage's own
            Modifier.then(if (compact) Modifier.overdraw(Compact.MARGIN.px, 0.px) else Modifier).fillMaxWidth().onSizeChanged { viewport.intValue = it.width }, gap = gap ?: c.GAP.gap, centered = true, edge = if (compact) c.EDGE else 40f,
            padVertical = if (compact) c.RING_AIR else 0f, focusMargin = c.FOCUS_MARGIN, bleed = c.GLOW_ROOM,
            minPad = if (compact) c.SIDE else 0f,
            arrangement = if (compact) remember(wide, tight, pad, peek, maxGap) { FitGapArrangement(wide, tight, { viewport.intValue }, pad, peek, maxGap) } else null,
            content = content,
        )
    }
}

/**
 * A row of circles lined up with the status bar (owner, 2026-12-15: the start screen's circles beside their labels and the avatar picker,
 * on every shape): centred while it fits with [start] stage px at both ends, else it scrolls like the home row ([AnchorRow]): the focused
 * item glides to the anchor [start] px from the screen's left edge, and the row stops with the last item [end] px from its right edge
 * ([CircleRowLayout.logoStart]: the focused ring's outer edge at the DELOS logo's left edge; [CircleRowLayout.clockEnd]: the last item at
 * the clock's right edge). It spans the screen's width (a caller inside a padded column reaches over it with [modifier]). The ends fade
 * with the home row's widths, the start one never over the focused ring ([CircleRowLayout.logoStartFade]); the scroll area reaches
 * [CircleRowLayout.GLOW_ROOM] above and below, so the glow is never cut. Rows that scroll together (the avatar grid's) share [scroll].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LogoRow(
    start: Float, end: Float, gap: Float, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(),
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    /** Where its end fade is over. */
    endSolid: Float = AnchorRow.END_SOLID, content: @Composable RowScope.() -> Unit,
) {
    val stage = LocalStage.current
    val c = CircleRowLayout
    val k = stage.dpPerPx * LocalDensity.current.density
    // While it fits, the row keeps the start's room at both ends, so it stays centred; scrolling, the end is the clock's edge. Whether it
    // overflows is measured against the centred row's width either way, so the switch never flips back
    var asymmetric by remember { mutableStateOf(false) }
    val overflow = scroll.maxValue != Int.MAX_VALUE && scroll.maxValue + (if (asymmetric) (start - end) * k else 0f) > 1f
    SideEffect { asymmetric = overflow }
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val anchor = remember(scroll, start, k, reduced) { AnchorBringIntoView(start * k, FocusScroller(scroll, scope, k, reduced)) }
    val shows = scroll.edgeShows()
    val glow = c.GLOW_ROOM.px
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides anchor) {
            Row(
                Modifier
                    .overdraw(0.px, glow)
                    .then(
                        if (overflow) Modifier.fadeMask(
                            stage, vertical = false, startClear = 0f, startSolid = c.logoStartFade(stage.safe.left),
                            endSolid = endSolid, endClear = AnchorRow.END_CLEAR, startShow = shows.start, endShow = shows.end,
                        ) else Modifier
                    )
                    .smoothWheelScrolling(scroll, vertical = false)
                    .horizontalScroll(scroll)
                    .padding(start = start.px, end = (if (overflow) end else start).px, top = glow, bottom = glow),
                horizontalArrangement = Arrangement.spacedBy(gap.px),
                verticalAlignment = verticalAlignment,
                content = content,
            )
        }
    }
}

/**
 * Brings a focused element to the [anchor] (raw pixels from the scroll area's start) on the [scroller]'s glide, like the home row's focus
 * steps ([AnchorRow]); the scroller stops at the row's ends. While the pointer is the input it owns the scrolling ([PointerFocus]).
 */
@OptIn(ExperimentalFoundationApi::class)
private class AnchorBringIntoView(private val anchor: Float, private val scroller: FocusScroller) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val distance = PointerFocus.scrollFor(offset - scroller.remaining - anchor)
        if (kotlin.math.abs(distance) >= 1f) scroller.request(distance)
        return 0f
    }
}

/**
 * A row's arrangement with two gaps: centred with [wide] between the items while they fit the row with it, else [tight]; a row that does not
 * fit the [viewport] inside its [pad] margins gets the gap that shows [peek] of the item at a cut edge ([CircleRowLayout.arrange]). The row
 * is [extra] pixels wider than the [tight] spacing the row measures with; [ScrollRow] adds them to its content.
 */
private class FitGapArrangement(
    private val wide: Dp, private val tight: Dp, private val viewport: () -> Int, private val pad: Dp, private val peek: Dp, private val maxGap: Dp,
) : Arrangement.Horizontal {
    override val spacing: Dp get() = tight

    var extra = 0

    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) {
        extra = CircleRowLayout.arrange(
            sizes, totalSize, wide.roundToPx(), tight.roundToPx(), outPositions, viewport(), pad.roundToPx(), peek.roundToPx(), maxGap.roundToPx(),
        )
    }
}

/**
 * A row that never wraps: its items stay in one line that scrolls sideways when they do not fit the width, the D-pad focus scrolling the
 * focused one into view and the ends fading out (the user's rule for every shape: scroll with an edge fade instead of wrapping). While the
 * items fit it is a plain row, laid out exactly as the wrapping row it replaces ([centered] or at the start), with no fade and no padding.
 *
 * [edge] stage pixels on each side keep the focus scale and ring of the first and last item from being clipped, and are the width of the
 * fade; they apply only while the row scrolls, and the fade only at an end where there is more to scroll to (never over the first item of a
 * row at its start or the last one at its end). The scroll area's offscreen layer would cut the ring above and below, so [ringRoom] adds that
 * room only while the row scrolls and takes it back from the layout, the row's neighbours do not move. [padVertical] is room that is always there.
 * [focusMargin] is how far the focused item stays from the cut edges (at least [edge]; more lets the next item peek in). An [arrangement]
 * of its own replaces the plain [gap]: the row is then as wide as its place and the arrangement lays the items out in it.
 *
 * [minPad] stage pixels at both ends are always there, whether the row scrolls or not (a compact stage's outer margin of the circles; with an arrangement of
 * its own the row is as wide as its place minus them).
 *
 * [bleed] is for items whose focus glow reaches far outside them: the scroll area is that much larger than the row on all four sides and
 * its content padded by as much, always, so the row and its neighbours are laid out as without it but a scroll container never cuts the
 * glow, the ring or the scale-up of a focused item (a scroll area clips at its own bounds). The fade starts where the row's own bounds do.
 *
 * Rows that must scroll together (a grid of circles, one row above the other: a column stays a column) pass the same [scroll] state and
 * have the same content width; the focused item scrolls its own row's state, and with it every row that shares it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScrollRow(
    modifier: Modifier = Modifier,
    gap: Float,
    centered: Boolean = false,
    edge: Float = 24f,
    ringRoom: Float = 0f,
    padVertical: Float = 0f,
    focusMargin: Float = edge,
    bleed: Float = 0f,
    minPad: Float = 0f,
    arrangement: Arrangement.Horizontal? = null,
    scroll: ScrollState = rememberScrollState(),
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    content: @Composable RowScope.() -> Unit,
) {
    val stage = LocalStage.current
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    // The edge padding widens the content, so it must not decide by itself that the row still scrolls: the content overflows when it is
    // wider than the row without that padding. Before the first layout the state's maximum is Int.MAX_VALUE: nothing overflows yet.
    var padded by remember { mutableStateOf(false) }
    val measured = scroll.maxValue != Int.MAX_VALUE
    // [minPad] is room at both ends that is always there (a compact stage's outer margin); the edge padding replaces it while the row scrolls
    val scrollPad = maxOf(edge, minPad)
    val overflow = measured && scroll.maxValue - (if (padded) 2f * (scrollPad - minPad) * k else 0f) > 2f
    SideEffect { padded = overflow }
    val room = (if (overflow) ringRoom else 0f).px + bleed.px
    val bleedX = bleed.px
    // The focus scrolls this row, not the list around it (their margin specs scroll their own list): the focused item stays out of the faded ends
    val margin = (if (overflow) focusMargin else 0f) * k + bleed * k
    val bringIntoView = rememberMarginBringIntoView(scroll, before = margin, after = margin, stagePx = k)
    // An end fades with the scroll left to it (edgeShows): gone at that end
    val shows = scroll.edgeShows()
    Box(modifier, contentAlignment = if (centered) Alignment.Center else Alignment.TopStart) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) { Row(
            Modifier
                .layout { measurable, constraints ->
                    // The room around the row is drawn over the neighbours, not laid out
                    val roomPx = room.roundToPx()
                    val sidePx = bleedX.roundToPx()
                    val placeable = measurable.measure(
                        if (sidePx > 0 && constraints.hasBoundedWidth) constraints.copy(maxWidth = constraints.maxWidth + 2 * sidePx) else constraints,
                    )
                    layout((placeable.width - 2 * sidePx).coerceAtLeast(0), (placeable.height - 2 * roomPx).coerceAtLeast(0)) { placeable.place(-sidePx, -roomPx) }
                }
                .then(
                    if (overflow) Modifier.fadeMask(
                        stage, vertical = false, startClear = bleed, startSolid = bleed + edge,
                        endSolid = bleed + edge, endClear = bleed, startShow = shows.start, endShow = shows.end,
                    ) else Modifier
                )
                .then(if (arrangement != null) Modifier.fillMaxWidth() else Modifier)
                .smoothWheelScrolling(scroll, vertical = false)
                .horizontalScroll(scroll)
                .padding(horizontal = (if (overflow) scrollPad else minPad).px + bleedX, vertical = padVertical.px + room)
                // A gap wider than the one the row measures with: the content is that much wider
                .then(
                    if (arrangement is FitGapArrangement) Modifier.layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width + arrangement.extra, placeable.height) { placeable.place(0, 0) }
                    } else Modifier
                ),
            horizontalArrangement = arrangement ?: Arrangement.spacedBy(gap.px),
            verticalAlignment = verticalAlignment,
            content = content,
        ) }
    }
}

/** The green of an online PC (`.status-dot`). */
val OnlineGreen = Color(0xFF3DDC84)

/** A [TextFieldPill]'s height and its focus look: 1.05 and a 4 px band 4 px outside, drawn in its scaled layer. */
const val FIELD_HEIGHT = 84f
val FIELD_LOOK = FocusLook(1.05f, outset = 4f, band = 4f)

/**
 * `.field`: a pill-shaped text field, the one text input of the whole app (dialogs, the profile name, the
 * settings search). The on-screen keyboard appears only when the field is *activated*: a tap, or A / the
 * D-pad centre key. Moving the focus onto it, by D-pad or in code, never opens it, and it closes again when
 * the focus leaves. Up and down leave the field. See docs/GUI.md, "Text input".
 *
 * It uses the [TextFieldState] overload of `BasicTextField` on purpose. Only that one honours
 * [KeyboardOptions.showKeyboardOnFocus]; the `value: String` overload starts the input method on every focus,
 * and starting it shows the keyboard.
 */
@Composable
fun TextFieldPill(
    state: TextFieldState,
    icon: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    maxLength: Int = 24,
    width: Float = 560f,
    /** The field's breath, for a breathing group it does not stand in directly (a dialog's last field over its buttons). */
    breath: FocusBreath? = null,
    /** What is typed, for the DELOS keyboard's field bar (a dialog's title); the [placeholder] without one. */
    label: String? = null,
    /** A field its screen came for: it takes the focus and opens its keyboard by itself, once. */
    opened: Boolean = false,
    onDone: () -> Unit = {},
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val feedback = LocalFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    // Set by A / the D-pad centre key while the field has focus: the text field only starts the input method
    // (and with it the keyboard) on focus when showKeyboardOnFocus is true, so switching it on while the field
    // is focused is how a key press opens the keyboard. A tap does not need it. Reset when the focus leaves.
    var activated by remember { mutableStateOf(false) }
    // The field is being edited: activated by A / the centre key or by a tap, until the focus leaves. ImeAvoidance pins an engaged field into the top
    // band of the window whatever the keyboard is. It never starts the keyboard itself.
    var engaged by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) FIELD_LOOK.scale else 1f, tween(Motion.FOCUS, easing = EaseSpring), label = "fieldScale")
    val ring by animateFloatAsState(if (focused) 1f else 0f, tween(Motion.FOCUS, easing = EaseOut), label = "fieldRing")
    val fieldFocus = remember { FocusRequester() }
    // With a controller the field is typed into with the DELOS keyboard; the system's never starts then (keyboard/TextEntry.kt)
    val entry = LocalTextEntry.current
    val language = com.limelight.shell.platform.LocalConfiguration.current.locales[0].toLanguageTag()
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun openEntry(): Boolean {
        val place = coordinates[0]?.takeIf { it.isAttached }
        if (entry == null || place == null || !entry.canOpen(ControllerGlyphs.kind, language)) return false
        keyboard?.hide()
        entry.open(
            TextEntrySession(
                state, icon, label ?: placeholder,
                TextFieldSpec(
                    maxLength,
                    capitalizeWords = keyboardType == KeyboardType.Text && !password,
                    secret = password || keyboardType == KeyboardType.NumberPassword,
                    digits = keyboardType == KeyboardType.NumberPassword || keyboardType == KeyboardType.Number,
                ),
                Rect(place.positionInWindow(), place.size.toSize()), onDone,
            ),
            language,
        )
        return true
    }
    if (entry != null) DisposableEffect(entry, state) { onDispose { entry.fieldGone(state) } }
    if (opened) androidx.compose.runtime.LaunchedEffect(state) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { fieldFocus.requestFocus() }
        if (!openEntry()) {
            engaged = true
            activated = true
        }
    }
    BasicTextField(
        state = state,
        modifier = modifier
            // In a breathing column (a dialog's fields) the gaps beside it open while it has the focus
            .breathingItem(FIELD_LOOK, lit = focused, breath = breath)
            // The shell moves up while the keyboard is open, so the field stays above it (ImeAvoidance.kt)
            .keepFieldAboveIme(engaged)
            .pointerInput(entry, language) {
                // A tap starts the keyboard by itself; here it only marks the field as engaged (nothing is consumed)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // Without a system keyboard a finger's tap opens the DELOS keyboard, before the field takes the tap for itself
                    if (entry?.onlyKeyboard == true && down.type == PointerType.Touch) {
                        val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
                        up.consume()
                        fieldFocus.requestFocus()
                        openEntry()
                        return@awaitEachGesture
                    }
                    engaged = true
                }
            }
            .onGloballyPositioned { coordinates[0] = it }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                if (entry?.hides(state) == true) alpha = 0f
            }
            .drawWithContent {
                drawContent()
                if (ring > 0f) drawFocusRing(FocusRing(FIELD_LOOK.band, FIELD_LOOK.outset), size.height / 2f, ring, colors, stage)
            }
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    if (focused) feedback.focusMoved() else {
                        activated = false
                        engaged = false
                        keyboard?.hide()
                    }
                }
            }
            .onPreviewKeyEvent {
                when (it.key) {
                    Key.ButtonA, Key.DirectionCenter -> {
                        if (it.type == KeyEventType.KeyUp) {
                            // Already activated (or tapped): the input method is running, so just show the keyboard again
                            if (activated || !openEntry()) {
                                engaged = true
                                if (activated) keyboard?.show() else activated = true
                            }
                        }
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (it.type == KeyEventType.KeyDown) RowNav.moveFocus(focusManager, down = it.key == Key.DirectionDown)
                        true
                    }
                    else -> false
                }
            }
            // A source and a target of row-first Up / Down (RowNav)
            .rowNavItem(fieldFocus)
            .focusRequester(fieldFocus),
        inputTransformation = InputTransformation.maxLength(maxLength),
        textStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx),
        keyboardOptions = KeyboardOptions(
            capitalization = if (keyboardType == KeyboardType.Text) KeyboardCapitalization.Words else KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = keyboardType,
            imeAction = ImeAction.Done,
            showKeyboardOnFocus = activated,
        ),
        onKeyboardAction = {
            keyboard?.hide()
            onDone()
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.accent),
        outputTransformation = if (password) PasswordMask else null,
        decorator = { inner ->
            Row(
                Modifier
                    .width(width.px)
                    .height(FIELD_HEIGHT.px)
                    .glassHalo(CircleShape)
                    .clip(CircleShape)
                    .glass(GlassRole.CONTROL, colors.surface2, CircleShape)
                    .border(1.px, colors.line, CircleShape)
                    .padding(horizontal = 28.px),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.px),
            ) {
                Symbol(icon, 34.tpx, colors.text3)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty() && placeholder.isNotEmpty()) {
                        BasicText(placeholder, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx), maxLines = 1)
                    }
                    inner()
                }
            }
        },
    )
}

/**
 * A labelled value that looks like a [TextFieldPill] but is not an input: where the text is typed in the dialog (`DialogLayer`), the page
 * shows what is there ([value], or [placeholder] in the muted color when it is empty) and offers a button next to it.
 */
@Composable
fun ValuePill(label: String, value: String, icon: String, placeholder: String, modifier: Modifier = Modifier, width: Float = 520f) {
    val colors = LocalDelosColors.current
    Row(
        modifier
            .width(width.px)
            .height(FIELD_HEIGHT.px)
            .glassHalo(CircleShape)
            .clip(CircleShape)
            .glass(GlassRole.CONTROL, colors.surface2, CircleShape)
            .border(1.px, colors.line, CircleShape)
            .padding(horizontal = 28.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.px),
    ) {
        Symbol(icon, 34.tpx, colors.text3)
        Column(verticalArrangement = Arrangement.Center) {
            BasicText(label.uppercase(), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx, letterSpacing = .08.em), maxLines = 1)
            BasicText(
                value.ifEmpty { placeholder },
                style = TextStyle(color = if (value.isEmpty()) colors.text3 else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx),
                maxLines = 1,
            )
        }
    }
}

/** Shows every character of a password field as a dot. */
private val PasswordMask = OutputTransformation { replace(0, length, "\u2022".repeat(length)) }

/**
 * The online pulse (`.online-ring`) for a rounded element: an accent-2 outline starts just outside the
 * focus ring, grows outwards by [reach] stage pixels and fades, every 2.4 s. Put it after focusEffects
 * (so it scales with the element) and before any clip.
 */
fun Modifier.focusPulse(corner: Float, reach: Float = 26f): Modifier = composed {
    if (!LocalAmbientMotion.current) return@composed Modifier
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val wave by rememberEffectLoop(0f, 1f, infiniteRepeatable(tween(2400, easing = EaseOut)))
    drawBehind {
        val k = stage.dpPerPx * density
        val stroke = 2f * k
        // From just outside the focus ring (5 px gap + 5 px ring) outwards
        val offset = (10f + reach * wave) * k + stroke / 2f
        drawRoundRect(
            colors.accent2.copy(alpha = .7f * (1f - wave)),
            topLeft = Offset(-offset, -offset),
            size = androidx.compose.ui.geometry.Size(size.width + offset * 2f, size.height + offset * 2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner * k + offset),
            style = Stroke(stroke),
        )
    }
}

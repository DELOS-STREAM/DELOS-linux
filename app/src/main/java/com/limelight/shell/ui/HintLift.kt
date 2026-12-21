package com.limelight.shell.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.round

/**
 * Lift above a scrim (docs/DESIGN_SYSTEM.md, Patterns; owner, 2026-12-18: elements are lifted, never cut out): the element a first-use
 * hint points at ([Modifier.hintLift]) records itself into a layer while its hint shows, and the hint layer ([HintLiftLayer]) draws that
 * recording a second time above its scrim. The copy is the element's real rendering, so its own layers (the focus spring, a press, a
 * stagger, its ring and glow) show in it in the same frame; its place is a layer property set while the element is laid out, never a
 * predicted rectangle passed on through state. The original stays where it is, keeps the focus and takes the input; the copy only draws.
 *
 * One per hint layer: the shell's ([LocalHintLifts] round the screens and the shell's hint) and the stream menu's.
 */
@Stable
class HintLifts {
    /** Where an element is lifted for: a kind's hint, its alternate anchor or not ([Modifier.hintLift]'s `alternate`). */
    private data class Slot(val kind: HintKind, val alternate: Boolean)

    /** The lifted element of each slot that is on screen now. */
    private val nodes = mutableStateMapOf<Slot, HintLiftNode>()

    /** The hint layer's own coordinates: the lifted copy and the card are placed in them. */
    private var layer: LayoutCoordinates? = null

    /** The kind whose hint shows (its exit fade included): only its elements record themselves and report where they are. */
    var active by mutableStateOf<HintKind?>(null)
        private set

    /** Where the card aims (the hint layer's px): the active element's box as [Modifier.hintLift]'s `aim` gives it; null until laid out. */
    var box by mutableStateOf<Rect?>(null)
        private set

    /** The same for the active kind's alternate anchor (Game info's About heading where the cue lies below a tablet's screen). */
    var alternateBox by mutableStateOf<Rect?>(null)
        private set

    /** The card points at the alternate anchor (its anchor is out of sight): that one is the element drawn above the scrim. */
    internal var alternateShown by mutableStateOf(false)

    /**
     * Which element the active kind's anchor is: bumped when another element takes the mark (Home's focus went to the next cover), so
     * the card glides to it from where it stood, and moves with the same element ([HintGlide]).
     */
    var element by mutableIntStateOf(0)
        private set

    /** Bumped whenever the active element moves, so a hint layer that does not share the element's layer properties redraws. */
    internal var moves by mutableIntStateOf(0)
        private set

    /** Whether an element marked for the hint of [kind] is on screen (a screen's hint is ready once it is). */
    fun has(kind: HintKind): Boolean = Slot(kind, false) in nodes

    /** The copy of the active element, positioned in the hint layer; null while it is not on screen. Read while drawing. */
    internal fun mirror(): GraphicsLayer? = active?.let { nodes[Slot(it, alternateShown)] }?.mirror

    internal fun activate(kind: HintKind?) {
        if (active == kind) return
        active = kind
        box = null
        alternateBox = null
        placeActive()
    }

    internal fun layerPlaced(coordinates: LayoutCoordinates) {
        layer = coordinates
        placeActive()
    }

    private fun placeActive() {
        val kind = active ?: return
        nodes[Slot(kind, false)]?.let(::place)
        nodes[Slot(kind, true)]?.let(::place)
    }

    internal fun attach(node: HintLiftNode) {
        nodes[Slot(node.kind, node.alternate)] = node
        if (node.kind == active) {
            if (!node.alternate) element++
            place(node)
        }
    }

    internal fun detach(node: HintLiftNode) {
        val slot = Slot(node.kind, node.alternate)
        if (nodes[slot] !== node) return
        nodes.remove(slot)
        if (node.kind == active) if (node.alternate) alternateBox = null else box = null
    }

    internal fun moved(node: HintLiftNode) {
        if (node.kind == active && nodes[Slot(node.kind, node.alternate)] === node) place(node)
    }

    /**
     * The copy goes where the element is laid out, scaled as the hint layer sees it (the element's own layers are inside the recording, so
     * they are never applied twice); the card aims at [HintLiftNode.aim] of that box.
     */
    private fun place(node: HintLiftNode) {
        val l = layer?.takeIf { it.isAttached } ?: return
        val c = node.coordinates?.takeIf { it.isAttached } ?: return
        val laid = l.localBoundingBoxOf(c, clipBounds = false)
        node.mirror?.let { m ->
            m.topLeft = l.localPositionOf(c, Offset.Zero).round()
            m.pivotOffset = Offset.Zero
            m.scaleX = if (c.size.width > 0) laid.width / c.size.width else 1f
            m.scaleY = if (c.size.height > 0) laid.height / c.size.height else 1f
        }
        val aimed = node.aim?.invoke(laid, c) ?: laid
        if (node.alternate) alternateBox = aimed else box = aimed
        moves++
    }
}

/** The shell's (or the stream menu's) lifts; null where no hint layer lifts anything. */
val LocalHintLifts = staticCompositionLocalOf<HintLifts?> { null }

/**
 * Marks the element the first-use hint of [kind] points at: while that hint shows, the element is drawn a second time above its scrim
 * ([HintLifts]). It must be the element's outermost modifier (before its own `graphicsLayer`s, so they are part of the copy), and the
 * element must lie fully in view: the copy is not clipped or faded by the element's parents. [aim]: where the card points, from the box
 * the element is laid out in (the hint layer's px, none of its own layers applied) and its coordinates; Home's cover aims at its rest
 * place, grown by its focus scale once. [alternate]: the anchor an [HintPlace.Above] points at instead while its own is out of sight.
 * Nothing is recorded or reported while no hint of [kind] shows.
 */
fun Modifier.hintLift(kind: HintKind, alternate: Boolean = false, aim: ((Rect, LayoutCoordinates) -> Rect)? = null): Modifier =
    this then HintLiftElement(kind, alternate, aim)

private data class HintLiftElement(val kind: HintKind, val alternate: Boolean, val aim: ((Rect, LayoutCoordinates) -> Rect)?) :
    ModifierNodeElement<HintLiftNode>() {
    override fun create() = HintLiftNode(kind, alternate, aim)

    override fun update(node: HintLiftNode) {
        node.aim = aim
        if (node.kind != kind || node.alternate != alternate) node.rekind(kind, alternate)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "hintLift"
        properties["kind"] = kind
    }
}

internal class HintLiftNode(kind: HintKind, alternate: Boolean, var aim: ((Rect, LayoutCoordinates) -> Rect)?) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    var kind = kind
        private set
    var alternate = alternate
        private set
    var coordinates: LayoutCoordinates? = null
        private set
    /** The element's own recording, and the copy that draws it in the hint layer. */
    private var element: GraphicsLayer? = null
    var mirror: GraphicsLayer? = null
        private set
    private var lifts: HintLifts? = null

    /** The lifts it reports to, joined once it is laid out (the shell's or the stream menu's never change while it is attached). */
    private fun lifts(): HintLifts? {
        lifts?.let { return it }
        val l = currentValueOf(LocalHintLifts) ?: return null
        val graphics = requireGraphicsContext()
        element = graphics.createGraphicsLayer()
        mirror = graphics.createGraphicsLayer()
        lifts = l
        l.attach(this)
        return l
    }

    override fun onDetach() {
        lifts?.detach(this)
        lifts = null
        val graphics = requireGraphicsContext()
        element?.let(graphics::releaseGraphicsLayer)
        mirror?.let(graphics::releaseGraphicsLayer)
        element = null
        mirror = null
        coordinates = null
    }

    fun rekind(kind: HintKind, alternate: Boolean) {
        lifts?.detach(this)
        this.kind = kind
        this.alternate = alternate
        lifts?.attach(this)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        lifts()?.moved(this)
    }

    override fun ContentDrawScope.draw() {
        val e = element
        val m = mirror
        if (e == null || m == null || lifts?.active != kind) {
            drawContent()
            return
        }
        val content = this
        e.record { content.drawContent() }
        drawLayer(e)
        m.record { drawLayer(e) }
    }
}

/**
 * The hint layer's scrim with the lifted element above it (the order is the pattern's: scrim, copy, then the card over both): [dim]
 * black over the whole layer, and the active element of [lifts] drawn again at full brightness, ring and glow included.
 */
@Composable
internal fun HintLiftLayer(dim: Float, lifts: HintLifts?) {
    Spacer(Modifier.fillMaxSize().drawBehind {
        if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
        if (lifts == null) return@drawBehind
        lifts.moves
        lifts.mirror()?.let { drawLayer(it) }
    })
}

/**
 * The scrim alone ([HintSize.DIM]), fading in and out as [FirstUseHintLayer]'s does: one under all of a stream's hints, also where each
 * hint is a window of its own over the picture (StreamHints), so a running stream is dimmed as the shell is (owner, 2026-12-18).
 */
@Composable
fun HintScrim(visible: Boolean) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    AnimatedVisibility(state, enter = fadeIn(tween(Motion.FADE, easing = Motion.Ease)), exit = fadeOut(tween(Motion.EXIT, easing = Motion.In))) {
        HintLiftLayer(HintSize.DIM, null)
    }
}

package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import com.limelight.shell.platform.LocalContext
import kotlinx.coroutines.flow.first

/**
 * The one clock of every focus border that moves ([Mercury]). It runs only while a border is drawn: a border that draws says so ([seen]), and
 * a few frames after the last one did the clock stops until the next. In an effect's frames ([EffectPace]), at most about 60 a second.
 */
internal class FocusClock {
    /** The frame's time; read while drawing, so a border's own layer is all it draws again. */
    var now by mutableLongStateOf(0L)
        private set
    var running by mutableStateOf(false)
        private set
    private var frame = 0L
    private var seenAt = 0L

    /** Shared by all borders: only one is drawn at a time. */
    val shape = MercuryShape()
    val mesh by lazy { MeshPainter() }

    /** The border drawn last, whose drops another one can take over ([FocusWave.takeOver]), and the place of the focus, pixels in the window. */
    var latest: FocusWave? = null
    var focusedAt: Offset? = null

    /**
     * The cover's flight between a card and the game's page while it draws the border: its card goes on with the same drops. Only as long as
     * it is drawn: one that ends without a word must not hold the other borders where it stopped (owner, 2026-12-30).
     */
    val flight: FocusWave? get() = flying.takeIf { frame - flownAt <= FLIGHT_FRAMES }
    private var flying: FocusWave? = null
    private var flownAt = 0L

    /** [wave] is the flight's and drawn in this frame; true when it takes off. */
    fun fly(wave: FocusWave): Boolean {
        val off = flight !== wave
        flying = wave
        flownAt = frame
        return off
    }

    fun land(wave: FocusWave) { if (flying === wave) flying = null }

    fun seen() {
        seenAt = frame
        if (!running) running = true
    }

    /** One frame; false once nobody drew for [IDLE_FRAMES] of them. */
    fun tick(nanos: Long): Boolean {
        frame++
        if (frame - seenAt > IDLE_FRAMES) { running = false; return false }
        now = nanos
        return true
    }

    /**
     * Runs for good, asleep while no border is drawn. It asks anew each time it stopped: a border drawn in the very frame it gave up has it
     * [running] again already, which a flow of its changes would never tell (every border stood still from then on; owner, 2026-12-30).
     */
    suspend fun run(): Nothing {
        while (true) {
            snapshotFlow { running }.first { it }
            inEffectFrames { while (withFrameNanos(::tick)) Unit }
        }
    }

    private companion object {
        const val IDLE_FRAMES = 3
        /** A card may be drawn a frame after the flight that hands over to it. */
        const val FLIGHT_FRAMES = 2
    }
}

/** The moving borders of one level of the screen; [covered]: another level lies over it, so its border stands still as it is. */
internal class FocusWaves(val clock: FocusClock, val covered: () -> Boolean) {
    fun under(cover: () -> Boolean) = FocusWaves(clock) { covered() || cover() }
}

/**
 * Null: every border is the still one, as it always was. So it is on a TV, with reduced motion, in Battery Saver, and wherever nobody
 * provides it: over a running stream (its menu, keyboard and hints), which must take nothing from the video.
 */
internal val LocalFocusWaves = staticCompositionLocalOf<FocusWaves?> { null }

/** Whether focus borders move ([Mercury]) or are the still ones: with [reduced] motion, on a TV and its light look, in Battery Saver. */
internal fun focusBordersMove(reduced: Boolean, tv: Boolean, saver: Boolean): Boolean = !reduced && !tv && !saver

/** Moving focus borders in [content], where they may ([focusBordersMove]). */
@Composable
internal fun FocusWavesHost(reduced: Boolean, tv: Boolean, content: @Composable () -> Unit) {
    val moves = focusBordersMove(reduced, tv || TvLook.on, batterySaver(LocalContext.current))
    val clock = remember { FocusClock() }
    val waves = remember(clock, moves) { if (moves) FocusWaves(clock) { false } else null }
    if (waves != null) LaunchedEffect(clock) { clock.run() }
    CompositionLocalProvider(LocalFocusWaves provides waves, content = content)
}

/** The moving border of an element or of a host whose border glides; null where borders are still. */
@Composable
internal fun rememberFocusWave(): FocusWave? {
    val waves = LocalFocusWaves.current
    return remember(waves) { waves?.let(::FocusWave) }
}

internal class FocusWave(private val waves: FocusWaves) {
    private val clock get() = waves.clock
    internal val motion = MercuryMotion()
    private var last = Long.MIN_VALUE
    private var pending = true
    private var cameFrom: Offset? = null

    private var accent = Color.Unspecified
    private var accentArgb = 0
    private var light = 0
    private var dark = 0

    /**
     * The border appears on the element at [place]: its drops start on the side the focus came from.
     */
    fun arrive(place: LayoutCoordinates?) {
        val from = clock.focusedAt
        cameFrom = if (from != null && place?.isAttached == true) from - place.localToRoot(Offset.Zero) else null
        pending = true
        goesTo(place)
    }

    /** The border glides on to the element at [place], and its drops rush. */
    fun moved(place: LayoutCoordinates?) {
        motion.rush()
        goesTo(place)
    }

    private fun goesTo(place: LayoutCoordinates?) {
        if (place?.isAttached == true) clock.focusedAt = place.localToRoot(Offset(place.size.width / 2f, place.size.height / 2f))
    }

    /** The cover flies with this border: it goes on from the one drawn last, and until [land] the card's under it goes along. The drops rush. */
    fun fly() {
        if (!clock.fly(this)) return
        clock.latest?.takeIf { it !== this }?.let(::takeOver)
        motion.rush()
    }

    fun land() = clock.land(this)

    private fun takeOver(other: FocusWave) {
        motion.takeOver(other.motion)
        last = other.last
        pending = false
    }

    /**
     * Draws it on the centre line [left], [top], [width] × [height] with [corner], all pixels, [band] stage pixels wide at [unit] pixels each;
     * the element's own corner is the scope's.
     */
    fun draw(
        scope: DrawScope, left: Float, top: Float, width: Float, height: Float, corner: Float, band: Float, unit: Float, drops: Float, alpha: Float, color: Color,
    ) {
        if (width <= 0f || height <= 0f || unit <= 0f) return
        val shape = clock.shape
        shape.outline(width / unit, height / unit, corner / unit)
        clock.flight?.let { if (it !== this) takeOver(it) }
        if (pending) {
            val from = cameFrom
            motion.arrive(if (from == null) FIRST else shape.nearest((from.x - left) / unit, (from.y - top) / unit))
            pending = false
        }
        // Read only while it moves: a border under another level is not drawn again
        if (waves.covered()) motion.advance(0f, shape.length) else {
            val now = clock.now
            val seconds = if (last == Long.MIN_VALUE || now < last) 0f else minOf(LONGEST, (now - last) / 1e9f)
            last = now
            motion.advance(seconds, shape.length)
            clock.seen()
            clock.latest = this
        }
        motion.place(shape.length)
        if (color != accent) {
            accent = color
            accentArgb = color.toArgb()
            light = lerp(color, Color.White, .82f).toArgb()
            dark = lerp(color, Color.Black, .45f).toArgb()
        }
        shape.build(motion, band, drops, unit, left, top, alpha, accentArgb, light, dark)
        clock.mesh.draw(scope, shape)
    }

    private companion object {
        /** Where the very first border starts: on its upper edge. */
        const val FIRST = .12f
        /** A longer pause is none: the drops go on where they were. */
        const val LONGEST = .05f
    }
}

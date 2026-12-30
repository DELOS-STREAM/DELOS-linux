package com.limelight.shell.ui

import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.data.rememberSmallPicture
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import com.limelight.shell.side.PlatformSide
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Handed from the new UI to the stream (same process): the stream's loader continues exactly where the
 * one that started it left off, so the switch between the two windows cannot be seen.
 */
object LaunchHandoff {
    /** The legacy scene's game background, retained only for the pre-Android-13 fallback. */
    @Volatile var background: ImageBitmap? = null

    /** Last drawn connection progress; copied when the stream window takes ownership. */
    @Volatile var progress: Float = 0f

    /** How far the tunnel has travelled and the smoothed progress that drives its speed; the stream window goes on from them. */
    @Volatile var travel: Float = 0f
    @Volatile var speedProgress: Float = 0f

    /** Where the tunnel stepped back behind the information last; the stream window goes on from there. */
    @Volatile internal var text: TunnelText? = null

    /** The tunnel of this start, chosen once by whoever shows it first; the stream window goes on in the same one. */
    @Volatile var tunnel: LaunchTunnel? = null

    /** This start shows the calm scene in the tunnel's place: the device cannot hold one. */
    @Volatile var calm: Boolean = false

    /** How many starts in a row before this one had to give up their tunnel, by the pixels of the window; none until a tunnel's scene asked. */
    internal val slowStarts = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    /** The windows, by their pixels, in which this start gave up its tunnel. */
    internal val gaveUp: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The scene opens: without a tunnel to be seen the calm one stands in, so the picture is seen from the start ([launchPictureFrom]). */
    internal fun standsIn(opening: Float, tunnelSeen: Boolean) { if (opening > 0f && !tunnelSeen) calm = true }

    /** The tunnel of the start under way, drawn now if there is none yet. */
    @Synchronized fun tunnel(context: com.limelight.shell.platform.Context): LaunchTunnel = tunnel ?: LaunchTunnels.take(context).also { tunnel = it }

    /** A new start begins: it gets a tunnel of its own. */
    @Synchronized fun drawTunnel(context: com.limelight.shell.platform.Context): LaunchTunnel { tunnel = null; calm = false; slowStarts.clear(); gaveUp.clear(); return tunnel(context) }

    /** A console's start begins: the stream window shows its loader alone, so nothing of a launch before it (one cancelled halfway) may be left. */
    fun startAlone(context: com.limelight.shell.platform.Context) {
        reset()
        drawTunnel(context)
    }

    /** Shared scene origin in System.nanoTime units; never restart it during window handoff. */
    @Volatile var startedAt: Long = 0L

    /** The connection line the launch screen was telling when the stream window took over, and when it appeared (System.nanoTime). */
    @Volatile var line: String? = null
    @Volatile var lineAt: Long = 0L

    /** The hero's tilt phase (HeroMotion.turnAt) when the launch began; NaN: it was flat. The legacy scene holds this pose. */
    @Volatile var heroTurn: Float = Float.NaN

    @Volatile var logo: ImageBitmap? = null
    @Volatile var streamParameters: String = ""

    /** The player cancelled while the stream window was requested but had not created its loader yet; the stream takes it at the end of onCreate. */
    @Volatile var cancelRequested: Boolean = false

    /** Reads and clears [cancelRequested]: one cancel ends one attempt. */
    @Synchronized fun takeCancelRequest(): Boolean = cancelRequested.also { cancelRequested = false }

    /** Forgets everything handed over (single use): the next launch must not inherit speed, phase, clock, line or art. */
    fun reset() {
        background = null
        heroTurn = Float.NaN
        progress = 0f
        travel = 0f
        speedProgress = 0f
        text = null
        tunnel = null
        calm = false
        slowStarts.clear(); gaveUp.clear()
        startedAt = 0L
        line = null
        lineAt = 0L
        logo = null
        streamParameters = ""
        cancelRequested = false
    }
}

/** Seconds since [start] (System.nanoTime, like the frame clock), updated every frame; read it while drawing. */
@Composable
fun rememberLaunchClock(start: Long): () -> Float {
    val now = remember { mutableLongStateOf(start) }
    LaunchedEffect(start) { while (true) withFrameNanos { now.longValue = it } }
    return remember(start) { { (now.longValue - start).coerceAtLeast(0L) / 1e9f } }
}

/** What the launch scene shows. */
@Immutable
data class LaunchCard(
    val id: Int,
    val title: String,
    val subtitle: String,
    val art: GameArt,
    val background: ImageBitmap?,
    val logo: ImageBitmap?,
    val streamParameters: String,
    /** Whose stream it is: its mark on a TV's loader and the tunnel's colours. */
    val side: PlatformSide = PlatformSide.PC,
)

/** Of the opening, where the stream's picture is first seen: a tunnel ends in the dark before it; every other scene gives way from the start. */
internal fun launchPictureFrom(tunnel: Boolean): Float = if (tunnel && !LaunchHandoff.calm && supportsHyperspaceTunnel()) HyperspaceConfig.OPENS_AT else 0f

/** One information layout above either the native tunnel, reduced-motion scene, or legacy renderer. */
@Composable
fun LaunchScene(
    card: LaunchCard, stage: String?, progress: () -> Float, opening: () -> Float, clock: (() -> Float)?, modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
) {
    val colors = LocalDelosColors.current
    // A TV shows its one loader (TvLoader): the game's title, the connection line and the stream parameters, without the tunnel, the
    // ring and the percentage (owner, 2026-11-30; docs/gui/PERFORMANCE.md). It fades out as the stream arrives
    if (rememberTv()) {
        TvLoader(
            card.side.loaderIcon, card.title, stage ?: card.subtitle, card.streamParameters,
            reducedMotion = LocalReducedMotion.current, modifier = modifier.graphicsLayer { alpha = 1f - opening().coerceIn(0f, 1f) }, onCancel = onCancel,
        )
        return
    }
    val tunnel = remember(colors, card.side) { card.side.tunnelColours(colors) }
    val calm = remember(tunnel) {
        Brush.radialGradient(listOf(tunnel.calm.copy(alpha = .16f), tunnel.ground))
    }
    // The scene is the blur source of the Cancel pill's glass
    val scene = remember { HazeState() }
    // Where the information stands; read by the tunnel's frames, so nothing recomposes for it
    val place = remember(card.id) { arrayOfNulls<TunnelText>(1) }
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(scene)) {
            when {
                clock == null -> Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - opening().coerceIn(0f, 1f) }) {
                    drawRect(tunnel.ground)
                    drawRect(calm)
                }
                supportsHyperspaceTunnel() -> {
                    val context = com.limelight.shell.platform.LocalContext.current
                    val which = remember(card.id) { LaunchHandoff.tunnel(context) }
                    LaunchTunnelScene(which, progress, opening, clock, tunnel, calm, Modifier.fillMaxSize(), ink = colors.text2, text = { place[0] })
                }
                else -> LegacyLaunchScene(card, tunnel, progress, opening, clock)
            }
        }
        LaunchInformation(card, stage, progress, opening, Modifier.align(Alignment.BottomCenter)) { block, scene -> place[0] = TunnelText.of(block, scene.width.toFloat(), scene.height.toFloat()) }
        if (onCancel != null) {
            // A persistent pill while a finger, a mouse or a keyboard is the input (a controller has B), not a tap-to-reveal one: the
            // loader lasts seconds on a LAN, so revealing Cancel with a first tap would need two taps and the loader would be gone. Same
            // label, icon and look as the portal's. It keeps clear of a bottom cutout or gesture bar (L2)
            InputKindVisibility(InputKindRule.WITHOUT_CONTROLLER, Modifier.align(Alignment.BottomCenter).padding(bottom = (24f + LocalStage.current.safe.bottom).px)
                .graphicsLayer { alpha = HyperspaceTimeline.infoAlpha(opening()) }, collapse = null) {
                LaunchCancelButton(onCancel, scene)
            }
        }
    }
}

/**
 * The Cancel pill of the launch scene (the look of the portal's PillButton), for the inputs without B ([LaunchScene]): glass over the
 * [scene] blurred. It has no focus effects on purpose: the stream's loader composition provides neither LocalFeedback nor
 * LocalFocusTracker, and B cancels by key.
 */
@Composable
fun LaunchCancelButton(onCancel: () -> Unit, scene: HazeState, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val label = stringResource(R.string.common_cancel)
    Row(
        modifier
            .pointerTap(999f, key = onCancel) { onCancel() }
            .glassHalo(CircleShape, scene)
            .clip(CircleShape)
            .glass(GlassRole.CONTROL, colors.surface, CircleShape, scene)
            .border(1.px, colors.line, CircleShape)
            .height(64.px)
            .semantics(mergeDescendants = true) { role = Role.Button; onClick { onCancel(); true } }
            .padding(horizontal = 28.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.px),
    ) {
        Symbol(Symbols.CLOSE, 30.tpx, colors.text)
        BasicText(label, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
    }
}

/**
 * Every touch stops here while a launch can be cancelled: nothing underneath may react. It is applied to the parent,
 * so children (the Cancel pill) see events first and their tap still works.
 */
fun Modifier.consumeAllTouches(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false).consume()
        do {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
private fun LaunchInformation(card: LaunchCard, stage: String?, progress: () -> Float, opening: () -> Float, modifier: Modifier, onPlaced: (Rect, IntSize) -> Unit) {
    val colors = LocalDelosColors.current
    val track = remember(colors) { Brush.horizontalGradient(listOf(colors.gradientEnd, colors.accent)) }
    // Clear of the cutouts and, on a compact stage, of the edges by Compact.MARGIN (docs/DESIGN_SYSTEM.md L2)
    val metrics = LocalStage.current
    val side = maxOf(metrics.safe.left, metrics.safe.right) + if (metrics.compact) Compact.MARGIN else 0f
    Column(
        // As wide as its widest line: the tunnel steps back behind that, not behind the room it could take
        modifier.widthIn(max = minOf(1000f, metrics.stageWidth - 2f * side).px).padding(bottom = (100f + metrics.safe.bottom).px)
            .onGloballyPositioned { block -> block.parentLayoutCoordinates?.let { onPlaced(it.localBoundingBoxOf(block), it.size) } }
            .graphicsLayer { alpha = HyperspaceTimeline.infoAlpha(opening()) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (card.logo != null) {
            val k = metrics.dpPerPx * LocalDensity.current.density
            val logo = rememberSmallPicture(card.logo, IntSize((440f * k).roundToInt(), (124f * k).roundToInt()), fit = true)
            Image(logo ?: card.logo, contentDescription = card.title, contentScale = ContentScale.Fit,
                modifier = Modifier.width(440.px).height(124.px))
        } else {
            BasicText(card.title, style = TextStyle(color = colors.text, fontFamily = Unbounded,
                fontWeight = FontWeight.SemiBold, fontSize = 58.tpx, textAlign = TextAlign.Center))
        }
        Spacer(Modifier.height(18.px))
        BasicText(card.streamParameters, style = TextStyle(color = colors.text2, fontFamily = Figtree,
            fontSize = 17.tpx, letterSpacing = (2f / 17f).em, textAlign = TextAlign.Center))
        Spacer(Modifier.height(15.px))
        BasicText(stage ?: card.subtitle, style = TextStyle(color = colors.text, fontFamily = Figtree,
            fontSize = 23.tpx, lineHeight = 1.35.em, textAlign = TextAlign.Center))
        Spacer(Modifier.height(15.px))
        Canvas(Modifier.width(360.px).height(3.px)) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(colors.text.copy(alpha = .16f), cornerRadius = radius)
            drawRoundRect(track, size = Size(size.width * progress().coerceIn(0f, 1f), size.height), cornerRadius = radius)
        }
        Spacer(Modifier.height(12.px))
        LaunchPercentage(progress)
    }
}

/** Only the percentage text recomposes when an integer changes; shader uniforms stay draw-only. */
@Composable
private fun LaunchPercentage(progress: () -> Float) {
    val colors = LocalDelosColors.current
    val labels = remember { Array(101) { "$it%" } }
    val percent by remember(progress) { derivedStateOf { (progress().coerceIn(0f, 1f) * 100).roundToInt() } }
    BasicText(labels[percent], style = TextStyle(color = colors.text2, fontFamily = Figtree,
        fontSize = 15.tpx, letterSpacing = (3f / 15f).em, fontFeatureSettings = "tnum", textAlign = TextAlign.Center))
}

/** Ring geometry in stage pixels (the prototype's 300 px loader with a 248 px cover). */
private const val RING_RADIUS = 140f
private const val COVER_RADIUS = 124f

/**
 * The launch scene, shared by the new UI and the stream: the game background, the ring with its progress
 * around the game's cover at the center of the screen, the title and the connection stage below. With a
 * [clock] (seconds since the launch began; none with reduced motion), pulses spread out from the ring and
 * the moon of the Delos logo circles it. [opening] (0–1) opens the ring: first the cover gives way to
 * what is behind it (the stream), then the opening grows past the screen edges, the pulses and the moon
 * with it. Everything is read while drawing, so the animations recompose nothing.
 */
@Composable
private fun LegacyLaunchScene(card: LaunchCard, tunnel: TunnelColours, progress: () -> Float, opening: () -> Float, clock: (() -> Float)?, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val metrics = LocalStage.current
    val heroLayer = rememberGraphicsLayer()
    val coverSide = (2f * COVER_RADIUS * metrics.dpPerPx * LocalDensity.current.density).roundToInt()
    val cover = rememberSmallPicture(card.art.image, IntSize(coverSide, coverSide))
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val hole = holeRadius(opening(), metrics.dpPerPx * density, size)
                if (hole > 0f) {
                    // A soft-edged opening: whatever lies behind this layer (the stream) shows through
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val edge = 10f * metrics.dpPerPx * density
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color.Black, ((hole - edge) / hole).coerceIn(0f, 1f) to Color.Black, 1f to Color.Transparent,
                            center = center, radius = hole,
                        ),
                        radius = hole, center = center, blendMode = BlendMode.DstOut,
                    )
                }
                // The cover on top of the opening: it fades out into the stream instead of being cut away with it
                val k = metrics.dpPerPx * density
                drawCover(card, cover, Offset(size.width / 2f, size.height / 2f), COVER_RADIUS * k, alpha = (1f - opening() / .35f).coerceIn(0f, 1f))
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val k = metrics.dpPerPx * density
            drawRect(tunnel.ground)
            card.background?.let { bg ->
                // The hero area of the home screen (HeroArea: 2100×1260 stage pixels around a 16:9 screen), in the pose the
                // live hero had when the launch began (the same overscan and tilt, held), so the hand-off does not snap.
                val area = HeroArea.of(metrics)
                val w = (area.width * k).roundToInt()
                val h = (area.height * k).roundToInt()
                val turn = LaunchHandoff.heroTurn
                val tilted = !turn.isNaN()
                heroLayer.record(this, layoutDirection, IntSize(w, h)) {
                    drawImage(bg, dstSize = IntSize(w, h))
                }
                heroLayer.rotationX = HeroMotion.pitch(turn, !tilted)
                heroLayer.rotationY = HeroMotion.yaw(turn, !tilted)
                heroLayer.scaleX = if (tilted) HeroMotion.OVERSCAN else 1f
                heroLayer.scaleY = heroLayer.scaleX
                heroLayer.cameraDistance = maxOf(w, h) * HeroMotion.CAMERA_DISTANCE_FACTOR
                translate((size.width - w) / 2f, (size.height - h) / 2f) { drawLayer(heroLayer) }
            }
            drawRect(colors.scrim)
            val o = opening()
            val center = Offset(size.width / 2f, size.height / 2f)
            val ring = ringRadius(o, k, size)
            val fade = (1f - ((o - .35f) / .65f).coerceIn(0f, 1f)).let { it * it }
            val time = clock?.invoke()
            // The cover is drawn above all of this (after the opening is cut)
            if (time != null) drawPulses(center, k, ring / (RING_RADIUS * k), fade, time, tunnel, colors.glow)
            drawCircle(colors.line.copy(alpha = colors.line.alpha * fade), radius = ring, center = center, style = Stroke(10f * k))
            val sweep = 360f * progress()
            val box = Size(ring * 2f, ring * 2f)
            val topLeft = Offset(center.x - ring, center.y - ring)
            drawArc(colors.glow.copy(alpha = colors.glow.alpha * fade), -90f, sweep, false, topLeft, box, style = Stroke(22f * k, cap = StrokeCap.Round))
            drawArc(colors.accent.copy(alpha = fade), -90f, sweep, false, topLeft, box, style = Stroke(10f * k, cap = StrokeCap.Round))
            if (sweep > 0f) {
                // The end of the progress ring: a dot in the third color
                val end = Math.toRadians((sweep - 90f).toDouble())
                drawCircle(colors.accent3, radius = 8f * k, center = center + Offset(cos(end).toFloat() * ring, sin(end).toFloat() * ring), alpha = fade)
            }
            if (time != null) drawMoon(center, ring + 30f * k, k, fade, time, tunnel)
        }
    }
}

/**
 * The ring stays put while the cover gives way (opening 0–.35), then grows past the corners: barely at
 * first, then it rushes past. Exponential growth reads as flying towards it; the growing exponent makes
 * the flight speed up.
 */
private fun ringRadius(opening: Float, k: Float, size: Size): Float {
    val b = ((opening - .35f) / .65f).coerceIn(0f, 1f)
    val near = RING_RADIUS * k
    val far = hypot(size.width, size.height) / 2f + 40f * k
    return near * (far / near).pow(b.pow(2.4f))
}

/** The opening: the cover's circle first, then just inside the growing ring. */
private fun holeRadius(opening: Float, k: Float, size: Size): Float =
    if (opening <= 0f) 0f else max(COVER_RADIUS * k, ringRadius(opening, k, size) - 16f * k)

/** Two pulses, half a period apart. */
private const val PULSE_PERIOD = 2.4f
private const val PULSES = 2

/** One moon orbit around the ring, in seconds. */
private const val ORBIT_PERIOD = 2.6f

/**
 * Soft rings pulsing out of the ring, the colors alternating (like the pairing screen's online pulse,
 * `@keyframes pulse`): each grows by about half the ring's size while it fades out. [grow] is how much
 * the ring has grown while opening.
 */
private fun DrawScope.drawPulses(center: Offset, k: Float, grow: Float, fade: Float, time: Float, tunnel: TunnelColours, glow: Color) {
    for (i in 0 until PULSES) {
        val local = time - i * PULSE_PERIOD / PULSES
        if (local < 0f) continue
        val t = (local % PULSE_PERIOD) / PULSE_PERIOD
        val alpha = fade * .55f * (1f - t) * (1f - t)
        if (alpha <= 0f) continue
        val radius = RING_RADIUS * k * (1f + .55f * EaseOut.transform(t)) * grow
        // The glow on both sides of the line (the prototype's outer and inset box shadows)
        val halo = 20f * k
        val outer = radius + halo
        drawCircle(
            Brush.radialGradient(
                *blockSafeStops(0f to Color.Transparent, ((radius - halo) / outer).coerceAtLeast(0f) to Color.Transparent,
                    radius / outer to glow, 1f to Color.Transparent),
                center = center, radius = outer,
            ),
            radius = outer, center = center, alpha = alpha,
        )
        drawCircle(if (i % 2 == 0) tunnel.accent else tunnel.body, radius = radius, center = center, style = Stroke(3f * k), alpha = alpha)
    }
}

/** The moon of the Delos logo (`.boot-logo .orbit`) circling the ring at [orbit], from the top right. */
private fun DrawScope.drawMoon(center: Offset, orbit: Float, k: Float, fade: Float, time: Float, tunnel: TunnelColours) {
    if (fade <= 0f) return
    // Clockwise on the screen (y points down), starting at the top right like in the logo
    val angle = time / ORBIT_PERIOD * 2f * PI.toFloat() - PI.toFloat() / 4f
    val moon = center + Offset(cos(angle) * orbit, sin(angle) * orbit)
    val halo = 34f * k
    drawCircle(Brush.radialGradient(listOf(tunnel.body.copy(alpha = .5f), Color.Transparent), center = moon, radius = halo), radius = halo, center = moon, alpha = fade)
    drawCircle(tunnel.body, radius = 12f * k, center = moon, alpha = fade)
}

/** The game's cover [image] in the ring (center-cropped), or its placeholder colors. */
private fun DrawScope.drawCover(card: LaunchCard, image: ImageBitmap?, center: Offset, radius: Float, alpha: Float) {
    if (alpha <= 0f) return
    val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, radius)) }
    clipPath(circle) {
        if (image != null) {
            val side = minOf(image.width, image.height)
            drawImage(
                image,
                srcOffset = IntOffset((image.width - side) / 2, (image.height - side) / 2), srcSize = IntSize(side, side),
                dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()),
                dstSize = IntSize((radius * 2f).roundToInt(), (radius * 2f).roundToInt()), alpha = alpha,
            )
        } else {
            drawCircle(
                Brush.linearGradient(listOf(hsl(card.art.hue, 58f, 34f), hsl(card.art.hue2, 60f, 18f)), center - Offset(radius, radius), center + Offset(radius, radius)),
                radius = radius, center = center, alpha = alpha,
            )
        }
    }
}

/**
 * The shell half of launch: the stream window inherits its last drawn progress, logo and scene clock.
 */
@Composable
fun LaunchOverlay(card: LaunchCard?, reducedMotion: Boolean, instantExit: Boolean = false, onCancel: (() -> Unit)? = null) {
    val last = remember { arrayOfNulls<LaunchCard>(1) }
    if (card != null) last[0] = card
    // [instantExit]: cleared while the window is stopped behind the stream; a fade-out would only run when the window comes back
    // (the frame clock stands still while it is stopped) and show the tunnel again for 450 ms
    AnimatedVisibility(card != null, enter = fadeIn(tween(300)), exit = if (instantExit) ExitTransition.None else fadeOut(tween(450))) {
        val c = last[0] ?: return@AnimatedVisibility
        val progress = remember(c.id) { Animatable(0f) }
        LaunchedEffect(c.id) {
            LaunchHandoff.logo = c.logo
            LaunchHandoff.streamParameters = c.streamParameters
            progress.animateTo(HANDOFF_PROGRESS, tween(700, easing = EaseOut))
        }
        LaunchedEffect(c.logo, c.streamParameters) {
            LaunchHandoff.logo = c.logo
            LaunchHandoff.streamParameters = c.streamParameters
        }
        val start = remember(c.id) { System.nanoTime().also { LaunchHandoff.startedAt = it } }
        val context = com.limelight.shell.platform.LocalContext.current
        // Here and not in the scene: a start that was cancelled left its tunnel behind
        remember(c.id) { if (!reducedMotion && supportsHyperspaceTunnel()) LaunchHandoff.drawTunnel(context) else null }
        val clock = if (reducedMotion) null else rememberLaunchClock(start)
        val drawnProgress = remember(c.id) { { progress.value.also { LaunchHandoff.progress = it } } }
        // Holds the focus while a game starts, so nothing underneath reacts; only B (cancel) passes through
        val trap = remember { FocusRequester() }
        LaunchedEffect(c.id) { runCatching { trap.requestFocus() } }
        LaunchScene(
            c, stage = null, progress = drawnProgress, opening = { 0f }, clock = clock,
            modifier = Modifier
                .focusRequester(trap)
                .focusable()
                .onPreviewKeyEvent { it.key != Key.Back && it.key != Key.ButtonB }
                .then(if (onCancel != null) Modifier.consumeAllTouches() else Modifier),
            onCancel = onCancel,
        )
    }
}

/** How far the ring fills in the new UI before the stream window takes over. */
const val HANDOFF_PROGRESS = .3f

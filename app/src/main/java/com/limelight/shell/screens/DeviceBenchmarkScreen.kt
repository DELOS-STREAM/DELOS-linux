package com.limelight.shell.screens

import androidx.compose.animation.AnimatedContent
import com.limelight.shell.ui.GlassRole
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.CompositingStrategy
import com.limelight.shell.ui.FadeSpec
import com.limelight.shell.ui.edgeFade
import kotlin.math.abs
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.limelight.shell.ui.EaseOut
import kotlinx.coroutines.launch
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.fadeEdges
import com.limelight.shell.ui.dpadScroll
import com.limelight.shell.ui.smoothWheelScrolling
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.binding.video.GpuFit
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.platform.BackHandler
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.settings.DeviceBenchmark
import com.limelight.shell.settings.GpuFitStore
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.Hint
import com.limelight.shell.ui.HintBar
import com.limelight.shell.ui.HintKeep
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.pageSlide
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LogoMark
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.SegmentedSwitch
import com.limelight.shell.ui.StatusTone
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.ToneDot
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.color
import androidx.compose.ui.layout.layout
import com.limelight.shell.ui.popEntrance
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the device benchmark's page is: measuring, its result, or it could not run. */
private sealed interface BenchPhase {
    data object Running : BenchPhase
    class Done(val outcome: DeviceBenchmarkOutcome) : BenchPhase
    data object Cannot : BenchPhase
}

/**
 * The device benchmark (owner, 2026-12-14; prototype `build/bench-proto/a.html`, variant A): a calm page in the intro's look while
 * DELOS measures DELOS Pearl and DELOS Tide ([runDeviceBenchmark]), then the result in two slides (prototype `f.html`, variant F2): the
 * result per stream size with Continue and Run again, then "Your device" with OK. Continue goes to the second slide and B there back to
 * the first; B elsewhere skips (a run in progress stops); OK and B go [Screen.DeviceBenchmark.back]. Once shown, the start does not
 * offer it again for this benchmark revision. The page moves little while measuring, so it costs the measured chip next to nothing; a
 * TV or reduced motion shows it still.
 */
@Composable
fun DeviceBenchmarkScreen(screen: Screen.DeviceBenchmark) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val res = textResources()
    val store = remember(context) { GpuFitStore(context) }
    var runKey by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf<BenchPhase>(BenchPhase.Running) }
    // The share of the run done, moved on a whole size at a time (the ring shows it)
    var done by remember { mutableFloatStateOf(0f) }
    var label by remember { mutableStateOf("") }
    var secondsLeft by remember { mutableStateOf<Int?>(null) }
    // A finished run waits here until the ring has filled (owner, 2026-12-14: the result must not cut its last move short)
    var finished by remember { mutableStateOf<DeviceBenchmarkOutcome?>(null) }
    // The result's slide: 0 the result, 1 the device it ran on
    var slide by remember { mutableIntStateOf(0) }
    // Where the result's two slides are (0 the result, 1 the device) and whether a finger holds them (DonePage, benchSlideSwipe)
    val slidePosition = remember { Animatable(0f) }
    val slideDragging = remember { mutableStateOf(false) }
    // What the result shows that the hint bar names: its SDR | HDR switch (X), its scrolling groups (D-pad ↑ / ↓)
    var controls by remember { mutableStateOf(ResultControls.NONE) }
    // The device slide shows its facts in pages (DeviceDetailsFit, D-pad ← →)
    var devicePages by remember { mutableStateOf(false) }
    val stop = remember { AtomicBoolean(false) }
    LaunchedEffect(Unit) { store.markDeviceBenchmarkSeen() }
    LaunchedEffect(runKey) {
        // Debug screen previews show a fixed page instead of measuring (the layout sweep, docs/DESIGN_SYSTEM.md L8)
        if (DeviceBenchmarkPreview.cannot) {
            phase = BenchPhase.Cannot
            return@LaunchedEffect
        }
        DeviceBenchmarkPreview.running?.let { share ->
            done = share
            label = res.getString(R.string.device_benchmark_step_line, stepName(res, GpuFit.Step.PEARL), "2560 × 1440", // l10n-ignore: a resolution's numbers
                res.getString(R.string.device_benchmark_hdr_short))
            secondsLeft = 42
            return@LaunchedEffect
        }
        DeviceBenchmarkPreview.outcome?.let {
            phase = BenchPhase.Done(it)
            slide = DeviceBenchmarkPreview.slide
            return@LaunchedEffect
        }
        phase = BenchPhase.Running
        slide = 0
        done = 0f
        secondsLeft = null
        stop.set(false)
        val started = System.nanoTime()
        val outcome = runDeviceBenchmark(context) { span, current, size ->
            // Called on the benchmark's thread
            val line = res.getString(R.string.device_benchmark_step_line, stepName(res, current), size.streamWidth.toString() + " × " + size.streamHeight, // l10n-ignore: a resolution's numbers
                res.getString(if (size.tenBit) R.string.device_benchmark_hdr_short else R.string.device_benchmark_sdr_short))
            val now = System.nanoTime()
            val share = span.start
            val elapsed = (now - started) / 1e9f
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                // The ring moves on once a whole size is measured (and after the warm-up and the heat check), so each move has time to
                // finish and rest before the next (owner, 2026-12-14); the line under it names every step
                if (current == GpuFit.Step.PEARL || current == GpuFit.Step.HEAT) done = span.start
                label = line
                secondsLeft = if (share > .05f) (elapsed / share * (1f - share)).roundToInt() else null
            }
            !stop.get()
        }
        if (stop.get()) return@LaunchedEffect
        if (outcome == null) {
            phase = BenchPhase.Cannot
            return@LaunchedEffect
        }
        done = 1f
        finished = outcome
    }
    DisposableEffect(Unit) { onDispose { stop.set(true) } }
    val leave = {
        stop.set(true)
        shell.navigate(screen.back)
    }
    // B leaves from either slide (owner, 2026-12-14: no Back on the device slide; L1 / R1 move between the slides)
    val back: () -> Unit = { leave() }
    BackHandler { back() }
    val swipeScope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val feedbackScreen = LocalFeedback.current
    val resultShown = phase is BenchPhase.Done
    // Touch: a sideways drag anywhere on the screen moves the result's slides with the finger (owner, 2026-12-16: not only on the boxes)
    Box(Modifier.fillMaxSize().then(if (resultShown) Modifier.benchSlideSwipe(slidePosition, slideDragging, swipeScope, { slide }, reducedMotion) { next ->
        slide = next
        feedbackScreen.play(Cue.TAB)
    } else Modifier)) {
        // The content area (L1–L3): the top edge above, the page's own hint bar below, the buttons' focus ring counted (owner,
        // 2026-12-14: Run again stood against the hints)
        val stage = LocalStage.current
        val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, reach = FocusSpacing.PILL.reach(PILL_HEIGHT))
        Box(Modifier.fillMaxSize().padding(top = area.top.px, bottom = area.bottom.px), contentAlignment = Alignment.Center) {
            when (val p = phase) {
                BenchPhase.Running -> RunningPage(done, label, secondsLeft, area.height) {
                    finished?.let {
                        finished = null
                        phase = BenchPhase.Done(it)
                    }
                }
                is BenchPhase.Done -> DonePage(p.outcome, slide, controls.switch, onControls = { controls = it }, onSlide = { slide = it },
                    onDone = leave, onAgain = { runKey++ }, onDevicePages = { devicePages = it }, position = slidePosition, dragging = slideDragging)
                BenchPhase.Cannot -> CannotPage(onContinue = leave)
            }
        }
        val hints = when (phase) {
            BenchPhase.Running -> listOf(Hint(Glyph.B, res.getString(R.string.device_benchmark_skip), tappable = true))
            is BenchPhase.Done -> if (slide == 1) listOfNotNull(Hint(Glyph.L1, res.getString(R.string.device_benchmark_results)),
                if (devicePages) Hint(Glyph.DPAD_HORIZONTAL, res.getString(R.string.overview_hint_browse)) else null,
                Hint(Glyph.A, res.getString(R.string.device_details_ok)))
            else listOfNotNull(Hint(Glyph.L2, res.getString(R.string.device_benchmark_frame_rate), pair = Glyph.R2),
                Hint(Glyph.R1, res.getString(R.string.device_details_your_device)),
                // Only while the result shows one range with its switch, or scrolls its groups (C2)
                if (controls.switch) Hint(Glyph.X, res.getString(R.string.device_benchmark_sdr_short) + " / " + // l10n-ignore: a separator
                    res.getString(R.string.device_benchmark_hdr_short)) else null,
                if (controls.scroll) Hint(Glyph.DPAD_VERTICAL, res.getString(R.string.device_benchmark_scroll)) else null,
                if (controls.pages) Hint(Glyph.DPAD_HORIZONTAL, res.getString(R.string.device_benchmark_size)) else null,
                // The focused button shows its A: the first hint a narrow bar leaves out
                Hint(Glyph.A, res.getString(R.string.shell_hint_select), keep = HintKeep.REDUNDANT), Hint(Glyph.B, res.getString(R.string.device_benchmark_skip), tappable = true))
            BenchPhase.Cannot -> listOf(Hint(Glyph.A, res.getString(R.string.device_benchmark_continue)))
        }
        val note = when (phase) {
            BenchPhase.Running -> res.getString(R.string.device_benchmark_note_running)
            // The result slide has no note (owner, 2026-12-14): its bar keeps every button hint
            is BenchPhase.Done -> if (slide == 1) res.getString(R.string.device_details_benchmark_footer) else null
            BenchPhase.Cannot -> null
        }
        com.limelight.shell.ui.ZoomedBar {
            HintBar(hints, note, Modifier.align(Alignment.BottomCenter).padding(ScreenInsets.PAGE_HINT_LIFT.px), onTap = { back() })
        }
    }
}

private fun stepName(res: com.limelight.shell.platform.ShellText, step: GpuFit.Step): String = res.getString(when (step) {
    GpuFit.Step.WARMUP -> R.string.device_benchmark_step_warmup
    GpuFit.Step.PEARL -> R.string.title_sgsr
    GpuFit.Step.TIDE -> R.string.title_frame_generation
    GpuFit.Step.PRESENT -> R.string.device_benchmark_step_present
    GpuFit.Step.HEAT -> R.string.device_benchmark_step_heat
})

/** The orbit's radius in the 500 px box, as in the prototype. */
private const val RING_R = 226f

/** After a move the ring rests at least this long before the next one. */
private const val STEP_REST_MS = 400L

/** The ring's spring ends this close to its target (a share of the ring, well under a pixel). */
private const val RING_SETTLED = .0001f

/**
 * Measuring: the mark in an orbit ring that fills with the progress, the kicker, the step, a thin bar and the time left. The orbit and
 * the mark scale to leave the rest its size in a content area [areaHeight] high (`runningOrbitScale`).
 */
@Composable
private fun RunningPage(done: Float, label: String, secondsLeft: Int?, areaHeight: Float, onFull: () -> Unit) {
    val colors = LocalDelosColors.current
    val context = LocalContext.current
    val still = LocalReducedMotion.current || remember(context) { isTvDevice(context) }
    val res = textResources()
    // Step by step, every move animated (owner, 2026-12-14): when a step is done the arc moves on to the share finished so far on the
    // design system's step spring (Motion.STEP_*), slow, overshooting a little and settling back. A move always runs to its end before
    // the next one starts (never redirected halfway); steps that finished meanwhile are joined into that next move
    val current by androidx.compose.runtime.rememberUpdatedState(done)
    val arc = remember { androidx.compose.animation.core.Animatable(0f, RING_SETTLED) }
    LaunchedEffect(still) {
        androidx.compose.runtime.snapshotFlow { current }.collect { target ->
            if (target <= arc.value) return@collect
            if (still) arc.snapTo(target)
            else {
                // The default Float threshold (0.01) would end the spring a whole percent of the ring early, a visible snap on its way
                // back from the overshoot: it eases all the way in
                arc.animateTo(target, androidx.compose.animation.core.spring(com.limelight.shell.ui.Motion.STEP_DAMPING, com.limelight.shell.ui.Motion.STEP_STIFFNESS,
                    visibilityThreshold = RING_SETTLED))
                kotlinx.coroutines.delay(STEP_REST_MS)
            }
            if (target >= 1f) onFull()
        }
    }
    val progress = arc.value
    val turn = rememberInfiniteTransition(label = "benchOrbit")
    val breathe by turn.animateFloat(1f, if (still) 1f else 1.03f, infiniteRepeatable(tween(BREATHE_MS), RepeatMode.Reverse), label = "benchBreathe")
    val spin by turn.animateFloat(0f, if (still) 0f else 360f, infiniteRepeatable(tween(MOTE_TURN_MS, easing = LinearEasing)), label = "benchMotes")
    val kickerStyle = TextStyle(color = colors.accentText, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx, letterSpacing = .32.em)
    val stepStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 32.tpx)
    val meta = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx)
    val kicker = res.getString(R.string.device_benchmark_title).uppercase()
    // The orbit's scale from the column's measured texts (prototype A, audit P1 #19)
    val stage = LocalStage.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val k = androidx.compose.ui.platform.LocalDensity.current.density * stage.dpPerPx
    val scale = remember(areaHeight, k, kicker) {
        fun height(style: TextStyle) = measurer.measure("0", style, maxLines = 1).size.height / k
        runningOrbitScale(areaHeight, BenchmarkRunning.rest(height(kickerStyle), height(stepStyle), height(meta)))
    }
    val gaps = BenchmarkRunning.GAPS
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size((BenchmarkRunning.ORBIT * scale).px), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val k = size.minDimension / 500f
                val r = RING_R * k
                // Dust motes on slow orbits (none when still)
                if (!still) MOTES.forEach { m ->
                    val a = ((spin * m.speed + m.phase) % 360f) * PI.toFloat() / 180f
                    val c = center + Offset(cos(a) * m.radius * k, sin(a) * m.radius * k)
                    val tint = if (m.warm) colors.accent else colors.accent.copy(alpha = .35f).compositeOver(Color.White)
                    drawCircle(tint.copy(alpha = m.alpha * .4f), m.size * 1.6f * k, c)
                    drawCircle(tint.copy(alpha = m.alpha), m.size / 2f * k, c)
                }
                drawCircle(colors.line, r, style = Stroke(2f * k))
                val sweep = 360f * progress.coerceIn(0f, 1f)
                if (sweep > 0f) drawArc(
                    Brush.linearGradient(listOf(colors.accent, colors.gradientEnd), start = Offset(0f, size.height), end = Offset(size.width, 0f)),
                    135f, sweep, false, topLeft = center - Offset(r, r), size = androidx.compose.ui.geometry.Size(2 * r, 2 * r),
                    style = Stroke(5f * k, cap = StrokeCap.Round),
                )
                val head = (135f + sweep) * PI.toFloat() / 180f
                val at = center + Offset(cos(head) * r, sin(head) * r)
                drawCircle(colors.accent2.copy(alpha = .25f), 16f * k, at)
                drawCircle(Color.White, 6f * k, at)
            }
            Box(Modifier.graphicsLayer { scaleX = breathe; scaleY = breathe }) { LogoMark(240f * scale) }
        }
        // Real spacing (no drawn offsets): the column measures what it draws
        BasicText(kicker, Modifier.padding(top = gaps[0].px), style = kickerStyle)
        Row(Modifier.padding(top = gaps[1].px).heightIn(min = BenchmarkRunning.STEP_ROW.px), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.px)) {
            ToneDot(StatusTone.BUSY)
            BasicText(label, style = stepStyle)
        }
        Box(Modifier.padding(top = gaps[2].px).width(640.px).height(BenchmarkRunning.BAR.px).clip(RoundedCornerShape(3.px)).background(colors.surface3)) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(BenchmarkRunning.BAR.px).clip(RoundedCornerShape(3.px))
                .background(Brush.horizontalGradient(listOf(colors.accent, colors.gradientEnd))))
        }
        Row(Modifier.padding(top = gaps[3].px).width(640.px), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(res.getString(R.string.device_benchmark_percent, (progress * 100f).roundToInt()), style = meta)
            BasicText(secondsLeft?.let { if (it > 0) res.getString(R.string.device_benchmark_left, it) else res.getString(R.string.device_benchmark_finishing) } ?: "", style = meta)
        }
    }
}

/**
 * The result in two slides under their page dots (F2). [slide] 0: "Benchmark done", the stream it was measured for, a glass table per
 * size, HDR and heat, and Run again. [slide] 1: the device it ran on ([DeviceDetailsPage]) with OK ([onDone]). [rangeSwitch]: the result
 * shows its SDR | HDR switch, which X toggles; [onControls] reports what the result shows.
 */
@Composable
private fun DonePage(outcome: DeviceBenchmarkOutcome, slide: Int, rangeSwitch: Boolean, onControls: (ResultControls) -> Unit, onSlide: (Int) -> Unit,
                     onDone: () -> Unit, onAgain: () -> Unit, onDevicePages: (Boolean) -> Unit,
                     position: Animatable<Float, AnimationVector1D>, dragging: androidx.compose.runtime.MutableState<Boolean>) {
    val res = textResources()
    val context = LocalContext.current
    val store = remember(context) { GpuFitStore(context) }
    val shell = LocalShell.current
    val feedback = LocalFeedback.current
    // The result at any common frame rate, starting at the profile's (owner, 2026-12-14): the costs are measured once, so switching
    // only recounts them
    val ownFps = (outcome.stream?.fps ?: DEFAULT_FPS).roundToInt()
    val frameRates = remember(outcome) { DeviceBenchmark.frameRates(ownFps, outcome.display.refreshHz) }
    var shown by remember(outcome) { mutableIntStateOf(ownFps) }
    // Read while the result shows, so the device slide has it at once
    val details = rememberDeviceDetails()
    // L1 / R1 move between the two slides, L2 / R2 the frame rate on the result slide (owner, 2026-12-14)
    DisposableEffect(shell, frameRates, slide) {
        val slides: (Int) -> Unit = { dir ->
            val next = (slide + dir).coerceIn(0, SLIDES - 1)
            if (next != slide) {
                onSlide(next)
                feedback.play(Cue.TAB)
            }
        }
        val rates: (Int) -> Unit = { dir ->
            val next = frameRates[(frameRates.indexOf(shown) + dir).coerceIn(0, frameRates.lastIndex)]
            if (slide == 0 && next != shown) {
                shown = next
                feedback.play(Cue.TAB)
            }
        }
        shell.onShoulder = slides
        shell.onTrigger = rates
        onDispose {
            if (shell.onShoulder === slides) shell.onShoulder = null
            if (shell.onTrigger === rates) shell.onTrigger = null
        }
    }
    val fps = shown.toFloat()
    val multiplier = maxOf(2, outcome.stream?.frameGenMultiplier ?: 2)
    val rows = remember(outcome, shown) {
        DeviceBenchmark.rows(outcome.plan, outcome.result.costs, outcome.result.slowdown, fps, outcome.display.refreshHz, multiplier,
            frameRates) { store.base(it) }
    }
    // Every size in SDR and, when measured, HDR (owner, 2026-12-14, prototype E1: SDR above HDR in each cell)
    val twoRanges = rows.any { it.hdr != null }
    // The range a one-range table shows: the own setting's first (HDR when the profile streams HDR); X or a tap switches it
    var hdr by rememberSaveable { mutableStateOf(outcome.plan.own?.tenBit == true) }
    DisposableEffect(shell, slide, rangeSwitch) {
        val toggle: () -> Unit = {
            hdr = !hdr
            feedback.play(Cue.TAB)
        }
        if (slide == 0 && rangeSwitch) shell.onScreenX = toggle
        onDispose { if (shell.onScreenX === toggle) shell.onScreenX = null }
    }
    // The dots stay; the slides glide between them like the tutorial's pages (owner, 2026-12-14: no plain switch, either way). Both
    // slides fill the same height (owner, 2026-12-14): the dots stay at the top, the titles start at one line and the buttons end at
    // one line, so nothing jumps; nothing is clipped while they glide
    val reduced = LocalReducedMotion.current
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        SlideDots(slide, onSlide)
        // The slides reach SLIDE_OVERFLOW further down than their place, so the layer a slide fades in holds the buttons' ring and glow;
        // the slide's content keeps its place (it pads that much at the bottom)
        val overflow = SLIDE_OVERFLOW.px
        // The two slides lie side by side and [position] (in slides: 0 the result, 1 the device) places them; the whole screen drags
        // it (Modifier.benchSlideSwipe on the screen). L1 / R1 and the dots glide it on the gallery's 260 ms curve.
        LaunchedEffect(slide) {
            if (!dragging.value && position.value != slide.toFloat())
                position.animateTo(slide.toFloat(), if (reduced) tween(100, easing = EaseOut) else tween(260, easing = EaseOut))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = BenchmarkResultFit.DOTS_GAP.px)
            .layout { measurable, constraints ->
                val extra = overflow.roundToPx()
                val placeable = measurable.measure(constraints.copy(minHeight = constraints.minHeight + extra, maxHeight = constraints.maxHeight + extra))
                layout(placeable.width, placeable.height - extra) { placeable.place(0, 0) }
            }
            .clipToBounds()) {
            val width = constraints.maxWidth.toFloat()
            for (index in 0 until SLIDES) {
                // Only the slides in view are composed: the one shown, and its neighbour while the slides move
                val visible = abs(index - position.value) < 1f
                if (visible) key(index) {
                    // The buttons stand on the slide's bottom edge: the slide reaches SLIDE_OVERFLOW further down, so their focus ring
                    // and glow stay whole (owner, 2026-12-14: the button looked cut off)
                    Box(Modifier.fillMaxSize().graphicsLayer { translationX = (index - position.value) * width }.padding(bottom = SLIDE_OVERFLOW.px)) {
                        if (index == 1) {
                            DeviceDetailsPage(res.getString(R.string.device_details_your_device), res.getString(R.string.device_details_benchmark_note), details, onDone,
                                fill = true, onPages = onDevicePages)
                        } else ResultSlide(outcome, rows, twoRanges, hdr, { hdr = it }, onControls, shown, ownFps, frameRates, { shown = it }, onAgain)
                    }
                }
            }
        }
    }
}

/**
 * Debug screen previews only (`preview_screen benchmark`): the page to show instead of running the benchmark: the Cannot page ([cannot]),
 * the running page held at a share done ([running]), or a finished result ([outcome]) on its [slide] (0 the result, 1 the device).
 */
internal object DeviceBenchmarkPreview {
    var outcome: DeviceBenchmarkOutcome? = null
    var slide = 0
    var running: Float? = null
    var cannot = false
}

/**
 * How far a slide reaches below its place for its buttons' focus ring and glow (FocusGlow: 30 down, 80 blur, 1.6 × while pressed) while it
 * fades in its own layer, which cuts everything past its edge.
 */
private const val SLIDE_OVERFLOW = 150f

/** Which results a table shows: SDR above HDR in each cell (E1, W), or one range, one line per cell (A1–A3, and every table without HDR). */
private enum class TableRange { BOTH, SDR, HDR }

/**
 * The result slide: what was measured, the frame rate tabs (L2 / R2), the table, heat and Run again ([onAgain]); R1 is the device slide.
 * Its layout is the first of [BenchmarkResultFit.Layout] that fits the slide's area with full gaps (owner, 2026-12-14; prototype
 * `build/bench-fit-proto/a.html`): each is composed exactly as it would be shown, with its gaps at their floors, and measured (its size
 * follows the fonts, the text and the interface size); when none fits, the one reaching least past the area is shown, never squeezed. In
 * the A layouts the table shows one range, [hdr] or SDR, switched by the SDR | HDR switch ([onRange]; X on the page); C2 scrolls its
 * groups (D-pad ↑ / ↓); 2A and 2A2 show one size per page (D-pad ← →), opening on the own size. [onControls] tells the page which of
 * these is shown (their hints).
 */
@Composable
private fun ResultSlide(outcome: DeviceBenchmarkOutcome, rows: List<DeviceBenchmark.Row>, twoRanges: Boolean, hdr: Boolean, onRange: (Boolean) -> Unit,
                        onControls: (ResultControls) -> Unit, shown: Int, ownFps: Int, frameRates: List<Int>, onShown: (Int) -> Unit, onAgain: () -> Unit) {
    val stage = LocalStage.current
    val res = textResources()
    val feedback = LocalFeedback.current
    val focus = remember { FocusRequester() }
    // The pager's page (2A, 2A2): the own size first; it stays while the frame rate changes
    var page by remember(outcome) { mutableIntStateOf(BenchmarkResultFit.firstPage(rows.indexOfFirst { it.own }, rows.size)) }
    val onPage: (Int) -> Unit = { next ->
        if (next != page) {
            page = next
            feedback.play(Cue.TAB)
        }
    }
    val texts = ResultTexts(
        title = res.getString(R.string.device_benchmark_done),
        note = res.getString(R.string.device_benchmark_done_note, shown, outcome.display.refreshHz.roundToInt(), "%.1f".format(1000f / shown)).let {
            if (shown == ownFps) it else it + " " + res.getString(R.string.device_benchmark_your_fps, ownFps)
        },
        budget = res.getString(R.string.device_benchmark_budget, "%.1f".format(1000f / shown), outcome.display.refreshHz.roundToInt()),
        ranges = listOf(res.getString(R.string.device_benchmark_sdr_short), res.getString(R.string.device_benchmark_hdr_short)),
        // The own row names its range when the result has both
        own = res.getString(R.string.device_benchmark_your_setting).let {
            if (twoRanges && outcome.plan.own?.tenBit == true) "$it · ${res.getString(R.string.device_benchmark_hdr_short)}" else it // l10n-ignore: a separator
        },
    )
    val range = if (twoRanges && hdr) TableRange.HDR else TableRange.SDR
    val table = ResultTableData(rows, twoRanges, texts.own)
    val switch: (@Composable (Boolean) -> Unit)? = if (!twoRanges) null else { measuring ->
        SegmentedSwitch(texts.ranges, if (hdr) 1 else 0, { onRange(it == 1) }, glyph = Glyph.X, keepGlyphRoom = measuring)
    }
    // Pearl's slow-down under sustained load: the line under the table
    val heat = outcome.result.slowdown.pearl
    DisposableEffect(Unit) { onDispose { onControls(ResultControls.NONE) } }
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        // Stage px → layout px
        val k = stage.dpPerPx * density
        val width = constraints.maxWidth / k - 2f * Compact.SIDE - stage.safe.left - stage.safe.right
        val height = constraints.maxHeight / k
        val noteMax = minOf(BenchmarkResultFit.NOTE_MAX, width)
        // The widest contents of the columns and the frame rate row (not placed, so never seen or focused)
        val probes = subcompose(ResultSlot.PROBE) { ResultProbes(texts, frameRates, table) }.map { it.measure(Constraints()) }
        val cells = BenchmarkResultFit.Cells(sizeColumn = probes[PROBE_SIZES].width / k, oneCell = probes[PROBE_ONE_CELLS].width / k,
            bothCell = if (twoRanges) probes[PROBE_BOTH_CELLS].width / k else null, fixedColumn = probes[PROBE_PAGER_FIXED].width / k,
            sizeLine = probes[PROBE_SIZE_LINES].width / k)
        val tabsWidth = probes[PROBE_TABS].width.toDp()
        // C2's groups, each as high as it lays out at its column width (its body shows whole groups and a peek of the next)
        var groups: List<Float> = emptyList()
        // Each layout as it would be shown, its gaps at their floors (C2 with its least body), measured at its natural size; only until
        // one fits
        val needs = BenchmarkResultFit.Layout.entries.asSequence().mapNotNull { BenchmarkResultFit.build(it, cells, width) }.map { fit ->
            val body = if (fit.layout != BenchmarkResultFit.Layout.C2) null else {
                groups = subcompose(ResultSlot.GROUPS) { ResultGroups(table, texts.ranges, fit.column) }.map { it.measure(Constraints()).height / k }
                BenchmarkResultFit.minBody(groups)
            }
            val measured = subcompose(fit.layout) {
                ResultLayout(fit, BenchmarkResultFit.FLOOR_HEAD, BenchmarkResultFit.FLOOR_FOOT, null, body, groups, texts, noteMax, tabsWidth, frameRates,
                    shown, onShown, table, range, heat, switch, page, onPage, null, onAgain)
            }.single().measure(Constraints())
            BenchmarkResultFit.Need(fit, measured.width / k, measured.height / k, give = if (body != null) body - groups.first() else 0f)
        }
        val need = BenchmarkResultFit.choose(needs, width, height)
        // C2's body takes the height left (whole groups and a peek); the rest of it goes to the gaps
        val c2 = need.fit.layout == BenchmarkResultFit.Layout.C2
        val least = if (c2) BenchmarkResultFit.minBody(groups) else 0f
        val body = if (c2) BenchmarkResultFit.body(groups, least + height - need.height) else null
        val (above, below) = BenchmarkResultFit.gaps(need.height - least + (body ?: 0f), height)
        val slideHeight = constraints.maxHeight.toDp()
        val controls = ResultControls(switch = switch != null && need.fit.layout.oneRange, scroll = body != null && body < groups.sum(),
            pages = need.fit.layout.pager && rows.size > 1)
        // The shown slide at its natural height: it fills the slide when it fits; when nothing does (the Retroid Mini, the Pocket Micro) it
        // scrolls in the slide, the last resort (L12), as the device page does: it opens at its end, Run again (the focus) whole with its
        // focus room, the heading scrolling back in; never squeezed
        val scrolls = BenchmarkResultFit.scrolls(need, height)
        val slide = subcompose(ResultSlot.SHOWN) {
            if (scrolls) {
                val scroll = rememberScrollState()
                LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                // Run again's focus ring keeps the focus air from the scroll's cut edges (L13)
                Box(Modifier.height(slideHeight).fadeEdges(stage, scroll, OVERFLOW_FADE, OVERFLOW_FADE).verticalScroll(scroll)
                    .padding(vertical = (FocusSpacing.PILL.reach(PILL_HEIGHT) + FocusSpacing.AIR).px), contentAlignment = Alignment.TopCenter) {
                    ResultLayout(need.fit, above, below, null, body, groups, texts, noteMax, tabsWidth, frameRates, shown, onShown, table, range, heat,
                        switch, page, onPage, focus, onAgain)
                }
            } else ResultLayout(need.fit, above, below, slideHeight, body, groups, texts, noteMax, tabsWidth, frameRates, shown, onShown, table, range,
                heat, switch, page, onPage, focus, onAgain)
            SideEffect { onControls(controls) }
        }.single().measure(Constraints(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth))
        layout(constraints.maxWidth, constraints.maxHeight) { slide.place(0, 0) }
    }
}

/** The result slide's own subcomposition slots, besides one per measured [BenchmarkResultFit.Layout]. */
private enum class ResultSlot { PROBE, GROUPS, SHOWN }

/**
 * What the result slide shows besides its table that the page's hint bar names: the SDR | HDR [switch] (X), C2's [scroll] (D-pad ↑ / ↓),
 * the pager's [pages] (D-pad ← →).
 */
private data class ResultControls(val switch: Boolean, val scroll: Boolean, val pages: Boolean) {
    companion object {
        val NONE = ResultControls(switch = false, scroll = false, pages = false)
    }
}

/** The result slide's texts: [budget] is 2A2's short note (a frame's time and the screen's rate), [own] the own size's tag. */
private class ResultTexts(val title: String, val note: String, val budget: String, val ranges: List<String>, val own: String)

/** What a result table shows: [rows], whether they carry HDR results ([twoRanges]) and the own size's tag ([own]). */
private class ResultTableData(val rows: List<DeviceBenchmark.Row>, val twoRanges: Boolean, val own: String)

/** The order of [ResultProbes]' blocks. */
private const val PROBE_TABS = 0
private const val PROBE_ONE_CELLS = 1
private const val PROBE_SIZES = 2
private const val PROBE_PAGER_FIXED = 3
private const val PROBE_SIZE_LINES = 4
private const val PROBE_BOTH_CELLS = 5

/**
 * What the layouts' columns and the heading's frame rate row are sized by, for measuring only (in the PROBE_ order): the frame rate row's
 * natural width, the widest one-line cell or tool heading, the widest size or own tag, the pager's fixed column (its arrows and position
 * bars, the tool headings), the widest size line with its own tag and, with HDR, the widest SDR / HDR line.
 */
@Composable
private fun ResultProbes(texts: ResultTexts, frameRates: List<Int>, table: ResultTableData) {
    val res = textResources()
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShoulderLabel(com.limelight.shell.ui.GlyphRole.LEFT_TRIGGER)
        frameRates.forEach { rate -> TabPill(null, res.getString(R.string.device_benchmark_fps, rate), false, Modifier.padding(horizontal = 5.px)) {} }
        ShoulderLabel(com.limelight.shell.ui.GlyphRole.RIGHT_TRIGGER)
    }
    Column {
        TOOLS.forEach { (icon, name) -> ToolHeading(icon, name) }
        val ranges = if (table.twoRanges) listOf(TableRange.SDR, TableRange.HDR) else listOf(TableRange.SDR)
        table.rows.forEach { row -> ranges.forEach { r -> cells(row, r).forEach { ResultCell(it) } } }
    }
    Column {
        table.rows.forEach { SizeText(it) }
        Tag(table.own)
    }
    Column {
        PagerCorner(table.rows.size, 0, null)
        TOOLS.forEach { (icon, name) -> ToolHeading(icon, name) }
    }
    Column {
        table.rows.forEach { SizeLine(it, table.own) }
    }
    if (table.twoRanges) Column {
        TOOLS.forEach { (icon, name) -> ToolHeading(icon, name) }
        table.rows.forEach { row ->
            cells(row, TableRange.SDR).zip(cells(row, TableRange.HDR)).forEach { (sdr, high) ->
                RangeLine(texts.ranges[0], sdr)
                RangeLine(texts.ranges[1], high)
            }
        }
    }
}

/**
 * The result slide as [fit] builds it: E1, 1C, the A layouts, 2A, 2A2 and C2 stacked (heading, [above], table, [below], the foot), W side
 * by side, centred in [slideHeight]. The table's range is [range] in the A layouts, both elsewhere; [switch] is null without HDR. C2's
 * groups ([groups] high) scroll in a [body] that high; the pager (2A, 2A2) shows [page] and turns with [onPage]. [focus] null: composed
 * only to be measured (no slide height, no focus, no entrance, the switch at its widest).
 */
@Composable
private fun ResultLayout(fit: BenchmarkResultFit.Fit, above: Float, below: Float, slideHeight: Dp?, body: Float?, groups: List<Float>, texts: ResultTexts,
                         noteMax: Float, tabsWidth: Dp, frameRates: List<Int>, shown: Int, onShown: (Int) -> Unit, table: ResultTableData, range: TableRange,
                         heat: Float, switch: (@Composable (Boolean) -> Unit)?, page: Int, onPage: (Int) -> Unit, focus: FocusRequester?, onAgain: () -> Unit) {
    val res = textResources()
    val layout = fit.layout
    val measuring = focus == null
    // C2: the groups' scroll; Run again keeps the focus and D-pad ↑ / ↓ scroll it (owner, 2026-12-14: no focus on the groups)
    val scroller = if (body != null) rememberScrollState() else null
    // Back from the device slide, and after a change between the stacked and the side by side layout (a new button), Run again has the focus
    if (focus != null) InitialFocus(focus, key = layout.sideBySide)
    val enter: @Composable Modifier.(Int) -> Modifier = { if (measuring) this else staggerEntrance(it, baseDelay = 0, step = ENTRANCE_STEP) }
    val shownRange = if (layout.oneRange) range else if (table.twoRanges) TableRange.BOTH else TableRange.SDR
    val heading: @Composable (Boolean, Boolean) -> Unit = { start, withSwitch ->
        ResultHeading(texts, noteMax, start, tabsWidth, frameRates, shown, onShown, measuring, switch = if (withSwitch && switch != null) {
            { switch(measuring) }
        } else null)
    }
    val resultTable: @Composable () -> Unit = {
        when {
            body != null && scroller != null -> ResultScrollTable(table, texts.ranges, fit, body, groups, scroller, Modifier.enter(2))
            layout.pager -> ResultPager(table, texts.ranges, fit, page, if (measuring) null else onPage, Modifier.enter(2))
            else -> ResultTable(table, shownRange, fit.first, fit.column, fit.padding, Modifier.enter(2))
        }
    }
    val heatLine: @Composable () -> Unit = { Box(Modifier.enter(3)) { HeatLine(heat) } }
    // No button glyph in the pill (owner, 2026-12-14): the hint bar names A and B; no Continue, R1 is the device slide
    val again: @Composable () -> Unit = {
        Box(if (measuring) Modifier else Modifier.popEntrance(4, baseDelay = 0, step = ENTRANCE_STEP)) {
            PillButton(res.getString(R.string.device_benchmark_again), Symbols.REFRESH, onAgain, when {
                focus == null -> Modifier
                scroller != null -> Modifier.focusRequester(focus).dpadScroll(scroller)
                // The pager turns with D-pad ← → while Run again keeps the focus
                layout.pager -> Modifier.focusRequester(focus).dpadPages(page, table.rows.size, onPage)
                else -> Modifier.focusRequester(focus)
            })
        }
    }
    // A note stacked over the heat line beside Run again (1C: the full note; 2A2 and 2A beside the heading: the short one)
    val footStack: @Composable (String) -> Unit = { note ->
        Column(Modifier.enter(3), verticalArrangement = Arrangement.spacedBy(BenchmarkResultFit.FOOT_STACK.px)) {
            BasicText(note, style = noteStyle(true), maxLines = 1, softWrap = false)
            HeatLine(heat)
        }
    }
    if (layout.sideBySide) {
        Row((if (slideHeight != null) Modifier.fillMaxWidth().heightIn(min = slideHeight) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(BenchmarkResultFit.SPLIT_GAP.px, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.Start) {
                if (layout == BenchmarkResultFit.Layout.W2A) ResultHeading(texts, noteMax, true, tabsWidth, frameRates, shown, onShown, measuring, small = true, note = false)
                else heading(true, false)
                Spacer(Modifier.height(BenchmarkResultFit.SPLIT_STACK.px))
                again()
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                resultTable()
                Spacer(Modifier.height(BenchmarkResultFit.HEAT_GAP.px))
                if (layout == BenchmarkResultFit.Layout.W2A) footStack(texts.budget) else heatLine()
            }
        }
        return
    }
    // Stacked: the free height shared between the two gaps (as SpaceBetween), neither below its floor
    Column(if (measuring) Modifier else Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        when (layout) {
            BenchmarkResultFit.Layout.P1C -> HeadlineRow(texts.title, fit.tableWidth, tabsWidth, frameRates, shown, onShown, measuring)
            BenchmarkResultFit.Layout.P2A, BenchmarkResultFit.Layout.P2A2 ->
                ResultHeading(texts, noteMax, false, tabsWidth, frameRates, shown, onShown, measuring, small = true,
                    note = layout == BenchmarkResultFit.Layout.P2A)
            else -> heading(false, layout.switchInHeadingRow())
        }
        Spacer(Modifier.height(above.px))
        resultTable()
        if (layout == BenchmarkResultFit.Layout.E1 || layout == BenchmarkResultFit.Layout.A3 || layout == BenchmarkResultFit.Layout.C2) {
            Spacer(Modifier.height(BenchmarkResultFit.HEAT_GAP.px))
            heatLine()
        }
        Spacer(Modifier.height(below.px))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BenchmarkResultFit.FOOT_GAP.px)) {
            when (layout) {
                BenchmarkResultFit.Layout.A1, BenchmarkResultFit.Layout.A2, BenchmarkResultFit.Layout.P2A -> heatLine()
                BenchmarkResultFit.Layout.A3 -> if (switch != null) Box(Modifier.enter(3)) { switch(measuring) }
                BenchmarkResultFit.Layout.P1C -> footStack(texts.note)
                BenchmarkResultFit.Layout.P2A2 -> footStack(texts.budget)
                else -> {}
            }
            again()
        }
    }
}

/** A1 and A2 put the switch in the heading's frame rate row; A3 beside Run again. */
private fun BenchmarkResultFit.Layout.switchInHeadingRow(): Boolean = this == BenchmarkResultFit.Layout.A1 || this == BenchmarkResultFit.Layout.A2

/**
 * The title ([small]: the start screen's small heading, 2A and 2A2), the [note] (wrapped at [noteMax]) and the frame rate tabs
 * ([tabsWidth] wide), centred or along the [start] edge (W); [switch] stands after the tabs behind a thin divider (A1, A2).
 */
@Composable
private fun ResultHeading(texts: ResultTexts, noteMax: Float, start: Boolean, tabsWidth: Dp, frameRates: List<Int>, shown: Int, onShown: (Int) -> Unit,
                          measuring: Boolean, small: Boolean = false, note: Boolean = true, switch: (@Composable () -> Unit)? = null) {
    val colors = LocalDelosColors.current
    val enter: @Composable Modifier.(Int) -> Modifier = { if (measuring) this else staggerEntrance(it, baseDelay = 0, step = ENTRANCE_STEP) }
    Column(horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally) {
        BasicText(texts.title, Modifier.enter(0), style = titleStyle(start, small))
        if (note) BasicText(texts.note, Modifier.padding(top = BenchmarkResultFit.TITLE_NOTE.px).widthIn(max = noteMax.px).enter(1), style = noteStyle(start))
        Row(Modifier.padding(top = BenchmarkResultFit.NOTE_TABS.px).enter(2), verticalAlignment = Alignment.CenterVertically) {
            FrameRateTabs(tabsWidth, frameRates, shown, onShown)
            if (switch != null) {
                Box(Modifier.padding(horizontal = BenchmarkResultFit.SWITCH_MARGIN.px).width(BenchmarkResultFit.SWITCH_DIVIDER.px).height(40.px)
                    .background(colors.line))
                switch()
            }
        }
    }
}

/**
 * 1C's heading on one line: the title at the start, the frame rate tabs at the end ([HEADLINE_GAP][BenchmarkResultFit.HEADLINE_GAP] apart
 * at least), the line at least [minWidth] (the table's) wide; the R2 badge's border ends on the line's edge.
 */
@Composable
private fun HeadlineRow(title: String, minWidth: Float, tabsWidth: Dp, frameRates: List<Int>, shown: Int, onShown: (Int) -> Unit, measuring: Boolean) {
    val enter: @Composable Modifier.(Int) -> Modifier = { if (measuring) this else staggerEntrance(it, baseDelay = 0, step = ENTRANCE_STEP) }
    Row(Modifier.widthIn(min = minWidth.px), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        BasicText(title, Modifier.enter(0), style = titleStyle(start = true))
        Box(Modifier.padding(start = BenchmarkResultFit.HEADLINE_GAP.px).offset(x = SHOULDER_OUTSET.px).enter(1)) {
            FrameRateTabs(tabsWidth, frameRates, shown, onShown)
        }
    }
}

/**
 * The settings' tab row for the frame rates: L2 / R2 badges and the gliding selection (owner, 2026-12-14: the same look as everywhere
 * else), [tabsWidth] (its tabs') wide.
 */
@Composable
private fun FrameRateTabs(tabsWidth: Dp, frameRates: List<Int>, shown: Int, onShown: (Int) -> Unit) {
    val stage = LocalStage.current
    val res = textResources()
    Box(Modifier.width(tabsWidth)) {
        TabRow(0f, SettingsLayout.TABS_HEIGHT.px, left = 0f, right = stage.stageWidth) {
            ShoulderLabel(com.limelight.shell.ui.GlyphRole.LEFT_TRIGGER)
            frameRates.forEach { rate ->
                TabPill(null, res.getString(R.string.device_benchmark_fps, rate), rate == shown, Modifier.padding(horizontal = 5.px)) { onShown(rate) }
            }
            ShoulderLabel(com.limelight.shell.ui.GlyphRole.RIGHT_TRIGGER)
        }
    }
}

/** The result's title: 56 px, or [small] the start screen's small heading (44, compact 42; owner 2026-12-14, 2A). */
@Composable
private fun titleStyle(start: Boolean, small: Boolean = false) = TextStyle(color = LocalDelosColors.current.text, fontFamily = Unbounded,
    fontWeight = FontWeight.SemiBold, fontSize = (if (!small) 56 else if (LocalStage.current.compact) 42 else 44).tpx, letterSpacing = (-.01).em,
    textAlign = if (start) TextAlign.Start else TextAlign.Center)

@Composable
private fun noteStyle(start: Boolean) = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontSize = 24.tpx,
    textAlign = if (start) TextAlign.Start else TextAlign.Center)

/** The tools of the table's columns: DELOS Pearl, DELOS Tide and both together. */
private val TOOLS = listOf(Symbols.DELOS_PEARL to R.string.title_sgsr, Symbols.DELOS_TIDE to R.string.title_frame_generation,
    Symbols.UPSCALER to R.string.device_benchmark_both)

/** A row's three cells in [range] (SDR, or HDR where it was measured). */
private fun cells(row: DeviceBenchmark.Row, range: TableRange): List<DeviceBenchmark.Cell> {
    val r = if (range == TableRange.HDR) row.hdr ?: row else row
    return listOf(r.pearl, r.tide, r.both)
}

/**
 * The result's glass table: the size column [first] wide, three result columns [column] wide, [padding] at the sides; rows grow with the
 * interface size. [range] BOTH: SDR above HDR in each cell (owner, 2026-12-14, prototype E1); else one line per cell.
 */
@Composable
private fun ResultTable(table: ResultTableData, range: TableRange, first: Float, column: Float, padding: Float, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val res = textResources()
    Column(
        modifier.glassHalo(RoundedCornerShape(34.px)).clip(RoundedCornerShape(34.px)).glass(GlassRole.PANEL, colors.surface, RoundedCornerShape(34.px)).border(1.px, colors.line, RoundedCornerShape(34.px))
            .padding(horizontal = padding.px, vertical = 16.px),
    ) {
        Row(Modifier.heightIn(min = 58.px), verticalAlignment = Alignment.CenterVertically) {
            BasicText(res.getString(R.string.device_benchmark_stream_size), Modifier.width(first.px), style = headingStyle(), maxLines = 1, softWrap = false)
            TOOLS.forEach { (icon, name) -> Box(Modifier.width(column.px)) { ToolHeading(icon, name) } }
        }
        val ranges = listOf(res.getString(R.string.device_benchmark_sdr_short), res.getString(R.string.device_benchmark_hdr_short))
        table.rows.forEach { row ->
            Box(Modifier.width((first + 3 * column).px).height(1.px).background(colors.line))
            Row(Modifier.heightIn(min = (if (range == TableRange.BOTH) 104f else 80f).px), verticalAlignment = Alignment.CenterVertically) {
                // The own tag under the size (owner, 2026-12-14: beside it, it was squeezed against the first result)
                Column(Modifier.width(first.px), verticalArrangement = Arrangement.spacedBy(6.px)) {
                    SizeText(row)
                    if (row.own) Tag(table.own)
                }
                if (range == TableRange.BOTH) cells(row, TableRange.SDR).zip(cells(row, TableRange.HDR)).forEach { (sdr, high) ->
                    Column(Modifier.width(column.px), verticalArrangement = Arrangement.spacedBy(8.px)) {
                        RangeLine(ranges[0], sdr)
                        RangeLine(ranges[1], high)
                    }
                } else cells(row, range).forEach { cell -> Box(Modifier.width(column.px)) { ResultCell(cell) } }
            }
        }
    }
}

@Composable
private fun headingStyle() = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx)

/** How far C2's body reaches past its columns on both sides (its fade's layer would cut the cells' tags at the edges). */
private const val SCROLL_BLEED = 30f

/** C2's scroll position as a thumb: its width, least height and distance from the body's edge. */
private const val THUMB_WIDTH = 4f
private const val THUMB_MIN = 28f
private const val THUMB_INSET = 8f

/** C2's groups for measuring only, one node per size. */
@Composable
private fun ResultGroups(table: ResultTableData, ranges: List<String>, column: Float) {
    table.rows.forEachIndexed { i, row -> ResultGroup(row, i, table, ranges, column) }
}

/** One size of C2: a line above all but the first, the size and its own tag, its three cells under it ([column] wide each). */
@Composable
private fun ResultGroup(row: DeviceBenchmark.Row, index: Int, table: ResultTableData, ranges: List<String>, column: Float, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    Column(modifier.width((3f * column).px)) {
        if (index > 0) Box(Modifier.fillMaxWidth().height(1.px).background(colors.line))
        Column(Modifier.padding(vertical = 12.px)) {
            Row(Modifier.heightIn(min = 34.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.px)) {
                SizeText(row)
                if (row.own) Tag(table.own)
            }
            Row(Modifier.padding(top = 8.px), verticalAlignment = Alignment.CenterVertically) {
                if (table.twoRanges) cells(row, TableRange.SDR).zip(cells(row, TableRange.HDR)).forEach { (sdr, high) ->
                    Column(Modifier.width(column.px), verticalArrangement = Arrangement.spacedBy(8.px)) {
                        RangeLine(ranges[0], sdr)
                        RangeLine(ranges[1], high)
                    }
                } else cells(row, TableRange.SDR).forEach { cell -> Box(Modifier.width(column.px)) { ResultCell(cell) } }
            }
        }
    }
}

/**
 * C2's glass table (prototype `c.html`, C2): the tool headings fixed on top, the groups ([groups] high) scrolling in a [body] that high
 * with a fade at the edge that has more behind it and a thin thumb. The groups take no focus: D-pad ↑ / ↓ on Run again scroll them
 * smoothly ([dpadScroll], owner 2026-12-14), a drag or the wheel scrolls too.
 */
@Composable
private fun ResultScrollTable(table: ResultTableData, ranges: List<String>, fit: BenchmarkResultFit.Fit, body: Float, groups: List<Float>,
                              scroll: ScrollState, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val inner = 3f * fit.column
    val tops = remember(groups) { groups.runningFold(0f) { a, b -> a + b } }
    val total = tops.last()
    val bleed = SCROLL_BLEED.px
    val shape = RoundedCornerShape(34.px)
    Column(modifier.glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).border(1.px, colors.line, shape).padding(horizontal = fit.padding.px, vertical = 16.px)) {
        Row(Modifier.heightIn(min = 58.px), verticalAlignment = Alignment.CenterVertically) {
            TOOLS.forEach { (icon, name) -> Box(Modifier.width(fit.column.px)) { ToolHeading(icon, name) } }
        }
        Box(Modifier.width(inner.px).height(1.px).background(colors.line))
        Box(
            Modifier.width(inner.px).layout { measurable, constraints ->
                val e = bleed.roundToPx()
                val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * e, maxWidth = constraints.maxWidth + 2 * e))
                layout(placeable.width - 2 * e, placeable.height) { placeable.place(-e, 0) }
            }.height(body.px).fadeEdges(stage, scroll, BenchmarkResultFit.FADE_TOP, BenchmarkResultFit.FADE_BOTTOM),
        ) {
            Box(Modifier.fillMaxSize().smoothWheelScrolling(scroll).verticalScroll(scroll).padding(horizontal = bleed)) {
                Column {
                    table.rows.forEachIndexed { i, row -> ResultGroup(row, i, table, ranges, fit.column) }
                }
            }
            // The position: a thin thumb at the body's edge (while there is more than fits)
            if (total > body) Box(
                Modifier.align(Alignment.TopEnd).padding(end = THUMB_INSET.px)
                    .offset { androidx.compose.ui.unit.IntOffset(0, (scroll.value / (total * k) * body * k).roundToInt()) }
                    .width(THUMB_WIDTH.px).height(maxOf(THUMB_MIN, body * body / total).px).clip(RoundedCornerShape(2.px))
                    .background(colors.text3.copy(alpha = .7f)),
            )
        }
    }
}

/**
 * The pager's fade at the page clip's left and right edge while it turns (stage px; owner, 2026-12-14: a turn should fade at the sides).
 * It grows with how far the pages are from rest, so the card stands crisp when still.
 */
private const val PAGER_EDGE_FADE = 72f

/**
 * A pager's page clip: cuts what lies beyond it and, while the pager [turn]s, fades its left and right edge over [PAGER_EDGE_FADE] (the
 * benchmark's 2A pager, the device details' pages).
 */
internal fun Modifier.pagerClip(turn: PagerTurn, stage: com.limelight.shell.ui.StageMetrics): Modifier = clipToBounds()
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .edgeFade(stage, vertical = false, FadeSpec.Live(PAGER_EDGE_FADE, PAGER_EDGE_FADE, { pagerFade(turn, it) }, { pagerFade(turn, it) }))

/** How much of a pager edge's [full] fade shows while it [turn]s (none under half a pixel). */
private fun pagerFade(turn: PagerTurn, full: Float): Float = (full * turn.moving()).let { if (it > .5f) it else 0f }

/** The pager's corner: its arrows, the gap around the position bars and the bars (each [PAGER_BAR] × 6, [PAGER_BAR_GAP] apart). */
private const val PAGER_ARROW = 44f
private const val PAGER_CORNER_GAP = 12f
private const val PAGER_BAR = 18f
private const val PAGER_BAR_GAP = 6f

/** An arrow at the end the pager cannot turn past is drawn this faint; a position bar of a page not shown this. */
private const val PAGER_ARROW_OFF = .28f
private const val PAGER_BAR_OFF = .45f

/**
 * 2A's and 2A2's pager card (owner, 2026-12-14; prototype `build/bench-fit2-proto/p2.html`, 2A): a fixed first column ([fit]'s first: the
 * corner with the arrows and the position bars, the tool headings) and, clipped to one page, every size's page side by side (its size and
 * own tag, the SDR | HDR tags, one line per cell in each range's column), moved to [page] on the geometry spring, fading at the clip's
 * sides and page by page while it turns ([PagerTurn]); a page starts after the gutter, so
 * the next page's tone-dot glow never shows at the edge. [onPage] null: composed only to be measured.
 */
@Composable
private fun ResultPager(table: ResultTableData, ranges: List<String>, fit: BenchmarkResultFit.Fit, page: Int, onPage: ((Int) -> Unit)?,
                        modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val count = table.rows.size
    val pageWidth = fit.gutter + fit.columns * fit.column
    // The physical geometry spring (Motion.GEO_*): the pages glide and settle like the rest of the app's moving geometry
    val at = animateFloatAsState(page.toFloat(), if (reduced || onPage == null) snap<Float>()
        else spring(dampingRatio = Motion.GEO_DAMPING, stiffness = Motion.GEO_STIFFNESS, visibilityThreshold = .001f), label = "benchPage")
    val offset = { -at.value * pageWidth * k }
    val turn = PagerTurn(at = { at.value }, rest = page.toFloat())
    val shownRanges = if (table.twoRanges) listOf(TableRange.SDR, TableRange.HDR) else listOf(TableRange.SDR)
    val line: @Composable () -> Unit = {
        Row {
            Box(Modifier.width(fit.first.px).height(1.px).background(colors.line))
            Box(Modifier.padding(start = fit.gutter.px).width((fit.columns * fit.column).px).height(1.px).background(colors.line))
        }
    }
    val shape = RoundedCornerShape(34.px)
    Column(modifier.glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).border(1.px, colors.line, shape).padding(horizontal = fit.padding.px, vertical = 12.px)) {
        PagerRow(fit, pageWidth, count, offset, turn, Modifier.heightIn(min = 56.px), fixed = { PagerCorner(count, page, onPage) }) { i ->
            SizeLine(table.rows[i], table.own)
        }
        if (table.twoRanges) PagerRow(fit, pageWidth, count, offset, turn, Modifier.padding(bottom = 8.px), fixed = {}) {
            Row {
                ranges.forEach { range -> Box(Modifier.width(fit.column.px)) { Tag(range, Modifier.widthIn(min = RANGE_TAG.px), small = true) } }
            }
        }
        TOOLS.forEachIndexed { tool, (icon, name) ->
            line()
            PagerRow(fit, pageWidth, count, offset, turn, Modifier, vertical = 10f, fixed = { ToolHeading(icon, name) }) { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    shownRanges.forEach { range -> Box(Modifier.width(fit.column.px)) { ResultCell(cells(table.rows[i], range)[tool]) } }
                }
            }
        }
    }
}

/** Where the pager is while it turns: [at] the animated page (read while drawing), [rest] the page it settles on. */
internal class PagerTurn(val at: () -> Float, val rest: Float) {
    /** 0 at rest, 1 from a third of a page away: how strongly the edges fade. */
    fun moving(): Float = (abs(at() - rest) * 3f).coerceIn(0f, 1f)

    /** A page's opacity: whole where it stands, gone a page away, so the leaving page fades out as the next fades in. */
    fun alpha(i: Int): Float = (1f - abs(i - at())).coerceIn(0f, 1f)
}

/**
 * One row of the pager card: its [fixed] cell [fit]'s first column wide and, clipped to a page [pageWidth] wide, every page's [cell] side
 * by side at [offset] (layout px, read while placing). While it [turn]s the clip fades at both sides ([PAGER_EDGE_FADE]) and each page
 * fades with its distance. [vertical] pads inside the clip, so a tone dot's glow is not cut at the row's edges.
 */
@Composable
private fun PagerRow(fit: BenchmarkResultFit.Fit, pageWidth: Float, count: Int, offset: () -> Float, turn: PagerTurn, modifier: Modifier,
                     vertical: Float = 0f, fixed: @Composable () -> Unit, cell: @Composable (Int) -> Unit) {
    val stage = LocalStage.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(fit.first.px).padding(vertical = vertical.px)) { fixed() }
        Box(Modifier.width(pageWidth.px).pagerClip(turn, stage)) {
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset { IntOffset(offset().roundToInt(), 0) },
                verticalAlignment = Alignment.CenterVertically) {
                repeat(count) { i ->
                    Box(Modifier.width(pageWidth.px).graphicsLayer { alpha = turn.alpha(i) }
                        .padding(start = fit.gutter.px, top = vertical.px, bottom = vertical.px)) { cell(i) }
                }
            }
        }
    }
}

/**
 * The pager's corner: a glass arrow each way ([PAGER_ARROW] px, faint where the pager ends) around a position bar per page, the shown
 * one gold; a tap on an arrow turns the page ([onPage]; null: not tappable).
 */
@Composable
internal fun PagerCorner(count: Int, page: Int, onPage: ((Int) -> Unit)?) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val fade = if (reduced) snap<Float>() else tween<Float>(Motion.FADE, easing = Motion.Ease)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PAGER_CORNER_GAP.px)) {
        PagerArrow(Symbols.CHEVRON_LEFT, BenchmarkResultFit.turn(page, -1, count), onPage)
        Row(horizontalArrangement = Arrangement.spacedBy(PAGER_BAR_GAP.px)) {
            repeat(count) { i ->
                val on by animateFloatAsState(if (i == page) 1f else 0f, fade, label = "pagerBar")
                // A small mark, not a surface: the bar fades whole, from text3 at .45 to the gold of the shown page
                Box(Modifier.width(PAGER_BAR.px).height(6.px).graphicsLayer { alpha = PAGER_BAR_OFF + (1f - PAGER_BAR_OFF) * on }
                    .clip(RoundedCornerShape(3.px)).background(androidx.compose.ui.graphics.lerp(colors.text3, colors.accent, on)))
            }
        }
        PagerArrow(Symbols.CHEVRON_RIGHT, BenchmarkResultFit.turn(page, 1, count), onPage)
    }
}

/** One of the pager's arrows: it turns to [target] on a tap, faint when there is none. */
@Composable
private fun PagerArrow(icon: String, target: Int?, onPage: ((Int) -> Unit)?) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val alpha by animateFloatAsState(if (target != null) 1f else PAGER_ARROW_OFF, if (reduced) snap<Float>() else tween(Motion.FADE, easing = Motion.Ease),
        label = "pagerArrow")
    Box(
        Modifier.size(PAGER_ARROW.px).graphicsLayer { this.alpha = alpha }.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface2, CircleShape).border(1.px, colors.line, CircleShape)
            .then(if (onPage != null && target != null) Modifier.pointerInput(target) { detectTapGestures { onPage(target) } } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Symbol(icon, 24.tpx, colors.text)
    }
}

/**
 * D-pad ← → turn a pager of [count] pages from [page] ([onPage]) while the focus stays on this element; a press the pager cannot turn
 * further passes on to the focus.
 */
internal fun Modifier.dpadPages(page: Int, count: Int, onPage: (Int) -> Unit): Modifier = onPreviewKeyEvent { event ->
    val by = when (event.key) {
        Key.DirectionLeft -> -1
        Key.DirectionRight -> 1
        else -> 0
    }
    val next = BenchmarkResultFit.turn(page, by, count) ?: return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown) onPage(next)
    true
}

/** A size with its own tag on one line (the pager's page heading). */
@Composable
private fun SizeLine(row: DeviceBenchmark.Row, own: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
        SizeText(row)
        if (row.own) Tag(own)
    }
}

/** A tool's column heading: its accent2 icon and name. */
@Composable
private fun ToolHeading(icon: String, name: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
        Symbol(icon, 28.tpx, LocalDelosColors.current.accent2Text)
        BasicText(textResources().getString(name), style = headingStyle(), maxLines = 1, softWrap = false)
    }
}

/** A row's stream size. */
@Composable
private fun SizeText(row: DeviceBenchmark.Row) {
    BasicText("${row.size.streamWidth} × ${row.size.streamHeight}", // l10n-ignore: a resolution's numbers
        style = TextStyle(color = LocalDelosColors.current.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx),
        maxLines = 1, softWrap = false)
}

/** One range's line of an E1 cell: its SDR / HDR tag and the result. */
@Composable
private fun RangeLine(range: String, cell: DeviceBenchmark.Cell) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
        Tag(range, Modifier.widthIn(min = RANGE_TAG.px), small = true)
        ResultCell(cell)
    }
}

/** Whether the chip holds its speed once warm, or how much slower it gets. */
@Composable
private fun HeatLine(heat: Float) {
    val res = textResources()
    if (heat <= DeviceBenchmark.HEAT_HOLDS) ExtraLine(StatusTone.OK, res.getString(R.string.device_benchmark_heat_holds))
    else ExtraLine(StatusTone.WARN, res.getString(R.string.device_benchmark_heat_slower, ((heat - 1f) * 100f).roundToInt()))
}

/**
 * The result's two slides as the overview's page dots (prototype F2 `.f-dots`): a glass pill in surface2 with a line, a dot per slide, the
 * current one a gold bar that widens on a spring; a tap on a dot goes to its slide.
 */
@Composable
private fun SlideDots(slide: Int, onSlide: (Int) -> Unit) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val shape = RoundedCornerShape(28.px)
    // The settings' L1 / R1 badges beside the dots: they move between the slides (owner, 2026-12-14)
    Row(verticalAlignment = Alignment.CenterVertically) {
    ShoulderLabel(com.limelight.shell.ui.GlyphRole.LEFT_SHOULDER)
    Row(
        Modifier.height(BenchmarkResultFit.DOTS.px).glassHalo(shape).clip(shape).glass(GlassRole.BADGE, colors.surface2, shape).border(1.px, colors.line, shape).padding(horizontal = 21.px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(SLIDES) { i ->
            val on = i == slide
            val width by androidx.compose.animation.core.animateFloatAsState(if (on) 40f else 12f,
                if (reduced) tween(0) else androidx.compose.animation.core.spring(dampingRatio = .6f, stiffness = 300f), label = "slideDot")
            Box(
                Modifier.height(56.px).width((width + 14f).px).pointerInput(i) { detectTapGestures { if (i != slide) onSlide(i) } },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.height(12.px).width(width.px).clip(RoundedCornerShape(6.px)).background(if (on) colors.accent else colors.text3))
            }
        }
    }
    ShoulderLabel(com.limelight.shell.ui.GlyphRole.RIGHT_SHOULDER)
    }
}

/** The result's slides: the result and the device. */
private const val SLIDES = 2

/** The SDR / HDR tag's least width in a two-range cell (it grows to fit its text). */
private const val RANGE_TAG = 52f

/** A small pill tag (the own size's "Your setting", a cell's SDR / HDR). */
@Composable
private fun Tag(text: String, modifier: Modifier = Modifier, small: Boolean = false) {
    val colors = LocalDelosColors.current
    BasicText(text, modifier.clip(CircleShape).background(colors.surface3).padding(horizontal = (if (small) 8f else 12f).px, vertical = 3.px),
        style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 16.tpx, textAlign = TextAlign.Center),
        maxLines = 1, softWrap = false)
}

/**
 * A result in one line at its natural width (E1's cell line, 21 / 17 px): the tone dot, the verdict, its ms or the highest frame rate
 * where it fits.
 */
@Composable
private fun ResultCell(cell: DeviceBenchmark.Cell) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val tone = cell.fit.tone()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
        ToneDot(tone)
        BasicText(word(res, cell), style = TextStyle(color = tone.color(), fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 21.tpx),
            maxLines = 1, softWrap = false)
        cell.ms?.takeIf { cell.fit != GpuFit.Fit.TOO_SLOW || cell.maxFps == null }
            ?.let { BasicText(res.getString(R.string.device_benchmark_ms, "%.1f".format(it)), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 17.tpx),
                maxLines = 1, softWrap = false) }
        // What helps: the highest frame rate offered where it fits
        cell.maxFps?.let { BasicText(res.getString(R.string.device_benchmark_max_fps, it),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx), maxLines = 1, softWrap = false) }
    }
}

@Composable
private fun ExtraLine(tone: StatusTone, text: String) {
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
        ToneDot(tone)
        BasicText(text, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx))
    }
}

/**
 * It could not run (no OpenGL ES 3.1 for DELOS Pearl and DELOS Tide): the mark dimmed, why, and Continue. Smaller before scrolling
 * (L12): the mark takes what the texts and the pill leave of the content area, from 240 down to [CANNOT_LOGO_MIN], then steps out
 * (it only decorates); only where the texts and the pill alone do not fit does the page scroll.
 */
@Composable
private fun CannotPage(onContinue: () -> Unit) {
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    SubcomposeLayout { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        // The texts and the pill as drawn, to know what the mark may take
        val texts = subcompose("measure") { CannotTexts(null, onContinue) }.first().measure(loose.copy(maxHeight = Constraints.Infinity))
        val logo = cannotLogoSize(constraints.maxHeight / k, texts.height / k)
        // A scroll clips what reaches out of it (the mark's dot, the pill's ring): it is there only when nothing else fits
        val scrolls = logo == null && texts.height > constraints.maxHeight
        val page = subcompose("page") {
            Column(
                if (scrolls) Modifier.verticalScroll(rememberScrollState()).padding(vertical = CANNOT_SCROLL_ROOM.px) else Modifier,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The dim mark without an offscreen layer: its dot reaches past the mark's box, which a layer would clip
                if (logo != null) Box(Modifier.graphicsLayer { alpha = .7f; compositingStrategy = CompositingStrategy.ModulateAlpha }) { LogoMark(logo) }
                CannotTexts(focus, onContinue, gapAbove = logo != null)
            }
        }.first().measure(loose)
        layout(constraints.maxWidth, page.height) { page.place((constraints.maxWidth - page.width) / 2, 0) }
    }
}

/** The cannot page's title, note and Continue, [gapAbove] the mark; [focus] is null for the copy that is only measured. */
@Composable
private fun CannotTexts(focus: FocusRequester?, onContinue: () -> Unit, gapAbove: Boolean = true) {
    val colors = LocalDelosColors.current
    val res = textResources()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(res.getString(R.string.device_benchmark_cannot), Modifier.padding(top = (if (gapAbove) CANNOT_LOGO_GAP else 0f).px).staggerEntrance(0, baseDelay = 0, step = ENTRANCE_STEP),
            style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 56.tpx, letterSpacing = (-.01).em, textAlign = TextAlign.Center))
        BasicText(res.getString(R.string.device_benchmark_cannot_note), Modifier.padding(top = 14.px).width(1000.px).staggerEntrance(1, baseDelay = 0, step = ENTRANCE_STEP),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center))
        Box(Modifier.padding(top = 48.px).staggerEntrance(2, baseDelay = 0, step = ENTRANCE_STEP)) {
            PillButton(res.getString(R.string.device_benchmark_continue), Symbols.ARROW_FORWARD, onContinue,
                if (focus != null) Modifier.focusRequester(focus) else Modifier, primary = true)
        }
    }
}

/** The cannot page's mark over its title, stage pixels. */
private const val CANNOT_LOGO_GAP = 30f

/** The cannot page's smallest mark, stage pixels (L12: still reasonably large). */
internal const val CANNOT_LOGO_MIN = 120f

/** Room inside the cannot page's last-resort scroll above the title and under the pill, for the pill's ring and glow. */
private const val CANNOT_SCROLL_ROOM = 24f

/**
 * The mark's size, stage pixels, for a content area [room] high over texts and pill [texts] high (the gap over the title counted in
 * [texts]): 240 where it fits, else what is left down to [CANNOT_LOGO_MIN]; null where even that does not fit (the mark steps out).
 */
internal fun cannotLogoSize(room: Float, texts: Float): Float? = (room - texts).coerceAtMost(240f).takeIf { it >= CANNOT_LOGO_MIN }

private fun GpuFit.Fit.tone(): StatusTone = when (this) {
    GpuFit.Fit.FITS -> StatusTone.OK
    GpuFit.Fit.EDGE -> StatusTone.WARN
    GpuFit.Fit.TOO_SLOW -> StatusTone.BAD
}

private fun word(res: com.limelight.shell.platform.ShellText, cell: DeviceBenchmark.Cell): String = res.getString(when {
    cell.ms == null -> R.string.device_benchmark_no_room
    cell.fit == GpuFit.Fit.FITS -> R.string.device_benchmark_fits
    cell.fit == GpuFit.Fit.EDGE -> R.string.device_benchmark_edge
    else -> R.string.device_benchmark_too_slow
})

/** The result's parts rise in one after another, 80 ms apart (the prototype's `.rise` delays). */
private const val ENTRANCE_STEP = 80

/** A stream that never chose a frame rate is measured as 60 fps. */
private const val DEFAULT_FPS = 60f

/** The mark's slow breath and the motes' turn (the prototype's `--d-breathe` and 9 to 25 s orbits). */
private const val BREATHE_MS = 2400
private const val MOTE_TURN_MS = 20_000

private class Mote(val radius: Float, val size: Float, val alpha: Float, val speed: Float, val phase: Float, val warm: Boolean)

/** The prototype's 26 motes from its fixed seed: radius 150 to 260 px, 1.5 to 5 px, warm (accent) about a third of them. */
private val MOTES: List<Mote> = run {
    var s = 9L
    fun rnd(): Float {
        s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return s / 4294967296f
    }
    List(26) {
        val warm = rnd() < .35f
        val size = 1.5f + rnd() * 3.5f
        val period = 9f + rnd() * 16f
        val phase = rnd() * 360f
        val radius = 150f + rnd() * 110f
        val alpha = .25f + rnd() * .6f
        Mote(radius, size, alpha, 20f / period, phase, warm)
    }
}

/**
 * The touch drag between the benchmark result's two slides, on the whole screen: [position] follows the finger like the start screen's
 * PC | PlayStation swipe (owner, 2026-12-16), rubber-banded past the ends, and a let-go drag settles by StartWorldSwipe.target (a fifth of a
 * slide or a flick), calling [onTurn] when it lands on the other slide. Read in the Main pass after the children, so the size pager
 * and the scrolling table keep their own drags, and before the shell's edge swipes, which then see it consumed.
 */
internal fun Modifier.benchSlideSwipe(position: Animatable<Float, AnimationVector1D>, dragging: androidx.compose.runtime.MutableState<Boolean>,
                                      scope: kotlinx.coroutines.CoroutineScope, slide: () -> Int, reduced: Boolean, onTurn: (Int) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Touch) return@awaitEachGesture
            val width = size.width.coerceAtLeast(1).toFloat()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var start = slide().toFloat()
            var travel = 0f
            var vertical = 0f
            var claimed = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPosition(change.uptimeMillis, change.position)
                if (change.isConsumed && !claimed) return@awaitEachGesture
                val delta = change.position - change.previousPosition
                travel += delta.x
                vertical += delta.y
                if (!claimed && maxOf(abs(travel), abs(vertical)) > viewConfiguration.touchSlop) {
                    if (abs(vertical) >= abs(travel)) return@awaitEachGesture
                    claimed = true
                    dragging.value = true
                    start = position.value
                }
                if (claimed) {
                    change.consume()
                    val to = StartWorldSwipe.rubberBand(start - travel / width, last = 1)
                    scope.launch { position.snapTo(to) }
                }
                if (!change.pressed) break
            }
            if (!claimed) return@awaitEachGesture
            val now = slide()
            val target = StartWorldSwipe.target(now, position.value, tracker.calculateVelocity().x, width, last = 1)
            scope.launch {
                val spec: AnimationSpec<Float> = when {
                    reduced -> tween(100, easing = EaseOut)
                    target == now -> ViewerSpring
                    else -> tween(260, easing = EaseOut)
                }
                position.animateTo(target.toFloat(), spec)
                dragging.value = false
            }
            if (target != now) onTurn(target)
        }
    }

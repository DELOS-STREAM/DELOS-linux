package com.limelight.shell.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.rememberUpdatedState
import com.limelight.R
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.limelight.shell.system.BatteryStatus
import com.limelight.shell.system.CellStatus
import com.limelight.shell.system.NetworkSignal
import com.limelight.shell.system.SignalProblem
import com.limelight.shell.system.SignalSeverity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.limelight.shell.system.WifiStatus
import kotlin.math.roundToInt

/** A top navigation button of the status bar. */
@Immutable
data class NavButton(val icon: String, val label: String, val current: Boolean, val onClick: () -> Unit)

/**
 * Delos draws its own status bar (the system bars are hidden): brand on the left, the main navigation
 * in the middle and Wi-Fi, battery and clock on the right (with a desktop window's buttons, [LocalWindowControls], on their side).
 * [onBack]: the screen can go back; a round back button before the brand does it while no controller is the input ([StatusBarBack]).
 * [fitStatusBar] places the navigation on every stage ([FittedStatusBar]).
 */
@Composable
fun StatusBar(
    nav: List<NavButton>?,
    pcName: String?,
    pcOnline: Boolean,
    wifi: WifiStatus,
    battery: BatteryStatus?,
    clock: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** The cellular indicator left of Wi-Fi; null on a device without a modem (nothing shows). */
    cell: CellStatus? = null,
    /** In the PC's place: which settings these are ("PC settings", "PlayStation settings"; #179), never with [pcName]. */
    badge: String? = null,
    /** What this part of the app is called, after a hairline beside the brand ("XBOX Game Pass"). */
    section: String? = null,
) {
    FittedStatusBar(LocalStage.current.compact, nav, pcName, pcOnline, wifi, battery, clock, modifier, onBack, cell, badge, section)
}

/** The desktop window's buttons before the back button and the brand, when the system puts window buttons on the left. */
@Composable
private fun WindowControlsAtStart() {
    val controls = LocalWindowControls.current?.takeIf { it.atStart } ?: return
    controls.Buttons()
    Spacer(Modifier.width(StatusBarLayout.BACK_GAP.px))
}

/**
 * The round glass back button at the start of the status bar (`BackButton` of DELOS for Apple): shown while the screen can go back
 * ([onBack]) and no controller is the input (a controller has B), it comes and goes with [InputKindVisibility] and the brand after it
 * glides. A tap does what B does.
 */
@Composable
private fun StatusBarBack(onBack: (() -> Unit)?) {
    val colors = LocalDelosColors.current
    val back = remember { arrayOfNulls<() -> Unit>(1) }
    if (onBack != null) back[0] = onBack
    val label = stringResource(R.string.shell_hint_back)
    val c = StatusBarLayout
    InputKindVisibility(c.BACK_RULE, visible = onBack != null, after = c.BACK_GAP.px) {
        Box(
            Modifier.size(c.BACK_SIZE.px).pointerTap(999f) { back[0]?.invoke() }
                .glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface, CircleShape).border(1.px, colors.line, CircleShape)
                .semantics { contentDescription = label; role = Role.Button; onClick { back[0]?.invoke(); true } },
            contentAlignment = Alignment.Center,
        ) {
            Symbol(Symbols.ARROW_BACK, c.BACK_ARROW.tpx, colors.text)
        }
    }
}

/** The network (Wi-Fi bars or Ethernet), the battery with its percentage and the clock, the same gap between them ([gap]; [batteryGap] between the battery and its [percent]). */
@Composable
private fun StatusCluster(
    wifi: WifiStatus, battery: BatteryStatus?, clock: String, modifier: Modifier = Modifier,
    gap: Float = StatusBarLayout.STATUS_GAP, batteryGap: Float = StatusBarLayout.BATTERY_GAP, percent: Boolean = true,
    cell: CellStatus? = null,
) {
    val stage = LocalStage.current
    val end = stage.stageWidth - StatusBarLayout.SIDE - stage.safe.right
    val colors = LocalDelosColors.current.overHero(end - StatusBarLayout.CLUSTER, stage.safe.top + 26f, end, stage.safe.top + 78f)
    CompositionLocalProvider(LocalDelosColors provides colors) { Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap.px)) {
        // The cellular signal (a device with a modem), Wi-Fi, battery and clock in the same color
        if (cell != null) CellIndicator(cell)
        Symbol(wifiIcon(wifi), 30.tpx, colors.text)
        if (battery != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(batteryGap.px)) {
                BatteryIndicator(battery)
                // Equal-width digits: from 10 to 99 % the bar does not shift when the level changes
                if (percent) BasicText(
                    "${(battery.level * 100).roundToInt()}%",
                    style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, fontFeatureSettings = "tnum"),
                )
            }
        }
        BasicText(clock, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx, fontFeatureSettings = "tnum"))
        // The desktop window's buttons follow the clock when the system puts them on the right (LocalWindowControls; none on Android)
        LocalWindowControls.current?.takeUnless { it.atStart }?.Buttons()
    } }
}

/**
 * The status bar's three parts laid out by [fitStatusBar]: the navigation sits on the bar's middle while that leaves
 * [StatusBarLayout.MIN_GAP] to both clusters, else in the middle of the free space between them; when even that is too narrow the status
 * cluster's gaps tighten and, last, the battery's percentage goes ([StatusBarStep]). A desktop window's buttons belong to the cluster on
 * their side, so the navigation keeps its air to them too. On a [compact] stage (about 960 to 1490 stage pixels across) the navigation's
 * buttons are 56 px, the connected PC is only its status dot with the PC glyph (its name is in Home's hint bar and on the Devices screen;
 * a screen reader still gets it) and the wordmark goes under [Compact.NARROW_STAGE]. The clusters' inner edges go to [LocalStatusBarEdges].
 */
@Composable
private fun FittedStatusBar(
    compact: Boolean, nav: List<NavButton>?, pcName: String?, pcOnline: Boolean, wifi: WifiStatus, battery: BatteryStatus?, clock: String,
    modifier: Modifier, onBack: (() -> Unit)?, cell: CellStatus?, badge: String?, section: String?,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    // The display cutout pads the bar (zero on a screen without one, so nothing moves there)
    val safe = stage.safe
    val wordmark = !compact || stage.stageWidth >= Compact.NARROW_STAGE
    val edges = LocalStatusBarEdges.current
    val c = StatusBarLayout
    // On the side of the desktop window's buttons the bar reaches closer to the edge (WindowControls.EDGE)
    val controls = LocalWindowControls.current
    val sideLeft = ((if (controls?.atStart == true) WindowControls.EDGE else c.SIDE) + safe.left).px
    val sideRight = ((if (controls != null && !controls.atStart) WindowControls.EDGE else c.SIDE) + safe.right).px
    val minGap = c.MIN_GAP.px
    val buttons = nav?.size ?: 0
    val navButton = if (compact) c.NAV_BUTTON else c.NAV_SIZE
    val navWidth = c.navWidth(buttons, navButton, c.NAV_GAP).px
    Box(modifier.fillMaxWidth().padding(top = safe.top.px).height(104.px)) {
    controls?.dragArea?.let { StatusBarDragArea(it, edges, Modifier.matchParentSize()) }
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val open = Constraints(maxHeight = constraints.maxHeight)
        val width = constraints.maxWidth
        // The back button and the brand: the whole left cluster, measured as it is (the navigation's place follows it as the button comes and goes)
        val lefts = arrayOfNulls<Placeable>(2)
        var named = section != null
        fun left(word: Boolean): Placeable? = lefts[if (word) 1 else 0] ?: subcompose(listOf("left", word, named)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WindowControlsAtStart()
                StatusBarBack(onBack)
                Row(Modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.px)) {
                    LogoMark()
                    if (word) BasicText("DELOS", style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx, letterSpacing = .14.em))
                    if (pcName != null) if (compact) PcDot(pcName, pcOnline) else PcPill(pcName, pcOnline)
                    if (badge != null) BadgePill(badge)
                    if (section != null && named) SectionName(section)
                }
            }
        }.firstOrNull()?.measure(open).also { lefts[if (word) 1 else 0] = it }
        // Only the steps that are tried are composed: the full cluster first
        val rights = arrayOfNulls<Placeable>(StatusBarStep.entries.size)
        fun right(step: StatusBarStep): Placeable = rights[step.ordinal] ?: subcompose(step) {
            StatusCluster(
                wifi, battery, clock, gap = if (step.tight) c.STATUS_GAP_TIGHT else c.STATUS_GAP,
                batteryGap = if (step.tight) c.BATTERY_GAP_TIGHT else c.BATTERY_GAP, percent = step.percent,
                cell = cell,
            )
        }.first().measure(open).also { rights[step.ordinal] = it }
        // The part's name goes where the navigation would touch it
        if (section != null && navWidth.toPx() + 2 * minGap.toPx() + (left(wordmark)?.width ?: 0) + right(StatusBarStep.FULL).width > width - sideLeft.toPx() - sideRight.toPx()) {
            named = false
            lefts.fill(null)
        }
        // A screen's own tabs on this line: what gives way for them, step by step ([HeaderStep])
        val whole = left(wordmark)
        val between = width - sideLeft.toPx() - sideRight.toPx()
        val step = edges?.tabs?.takeIf { buttons == 0 }?.let { tabs ->
            headerStep(tabs) { s ->
                val start = if (s < HeaderStep.NO_WORDMARK) whole else left(false)
                between - (start?.width ?: 0) - right(if (s < HeaderStep.NO_PERCENT) StatusBarStep.FULL else StatusBarStep.NO_PERCENT).width
            }
        } ?: HeaderStep.FULL
        val left = if (step < HeaderStep.NO_WORDMARK) whole else left(false)
        val fit = fitStatusBar(width.toFloat(), sideLeft.toPx(), sideRight.toPx(), minGap.toPx()) { step ->
            StatusBarWidths(
                (left?.width ?: 0).toFloat(), if (buttons == 0) 0f else navWidth.toPx(), right(step).width.toFloat(),
            )
        }
        val status = right(if (step < HeaderStep.NO_PERCENT) fit.step else StatusBarStep.NO_PERCENT)
        val bar = if (nav != null) subcompose("nav") {
            TopNav(nav, Modifier, buttonSize = navButton)
        }.first().measure(open) else null
        val statusX = width - sideRight.roundToPx() - status.width
        layout(width, constraints.maxHeight) {
            fun y(p: Placeable) = (constraints.maxHeight - p.height) / 2
            left?.placeRelative(sideLeft.roundToPx(), y(left))
            bar?.placeRelative(fit.navX.roundToInt(), y(bar))
            status.placeRelative(statusX, y(status))
            edges?.leftEndPx = sideLeft.roundToPx() + (left?.width ?: 0)
            edges?.rightStartPx = statusX
            edges?.step = step
        }
    }
    }
}

/**
 * A desktop window's drag area under the status bar ([WindowControls.dragArea]) in spans around what the screen places on the bar's line
 * ([StatusBarEdges.onBar], [dragSpans]): the start screen's mode switch is drawn under the bar, so a drag area over it would take its clicks.
 */
@Composable
private fun StatusBarDragArea(area: @Composable (Modifier) -> Unit, edges: StatusBarEdges?, modifier: Modifier) {
    var bar by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val density = LocalDensity.current
    Box(modifier.onGloballyPositioned { bar = it }) {
        val coordinates = bar?.takeIf { it.isAttached }
        val holes = if (coordinates == null || edges == null) emptyList() else {
            val root = coordinates.findRootCoordinates()
            val height = coordinates.size.height.toFloat()
            edges.onBar.values.mapNotNull { r ->
                val topLeft = coordinates.localPositionOf(root, r.topLeft)
                val bottomRight = coordinates.localPositionOf(root, r.bottomRight)
                (topLeft.x..bottomRight.x).takeIf { bottomRight.y > 0f && topLeft.y < height }
            }
        }
        val width = (coordinates?.size?.width ?: 0).toFloat()
        if (holes.isEmpty()) area(Modifier.fillMaxSize())
        else dragSpans(width, holes).forEach { span ->
            area(with(density) {
                Modifier.offset(x = span.start.toDp()).width((span.endInclusive - span.start).toDp()).fillMaxHeight()
            })
        }
    }
}

/**
 * The connected PC on a compact stage: its status dot (green while the PC is online, grey otherwise) and the PC glyph in the pill of
 * [PcPill], without the name. The name is what a screen reader says.
 */
@Composable
private fun PcDot(name: String, online: Boolean) {
    val colors = LocalDelosColors.current
    val description = stringResource(if (online) R.string.shell_side_connected else R.string.shell_side_offline, name)
    Row(
        Modifier.semantics { contentDescription = description }
            .glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.BADGE, colors.surface, CircleShape).border(1.px, colors.line, CircleShape).padding(horizontal = 14.px, vertical = 8.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.px),
    ) {
        Box(Modifier.size(10.px).clip(CircleShape).background(if (online) colors.status.online else colors.text3))
        Symbol(Symbols.DESKTOP_WINDOWS, 24.tpx, colors.text2)
    }
}

private fun wifiIcon(wifi: WifiStatus) = when (wifi.level) {
    null -> if (wifi.ethernet) Symbols.ETHERNET else Symbols.WIFI_OFF
    0, 1 -> Symbols.NETWORK_WIFI_1_BAR
    2 -> Symbols.NETWORK_WIFI_2_BAR
    3 -> Symbols.NETWORK_WIFI_3_BAR
    else -> Symbols.WIFI
}

/**
 * The cellular signal left of Wi-Fi: four rounded bars (30 x 24 px: 4.5 px wide, 4 px apart, 7 / 12 / 18 / 24 px high, as high as
 * the Wi-Fi glyph) and the network's name 10 px after them. Fine, both are the status icons' own colour; a weak signal turns them
 * the warning colour and no service the error colour ([StatusInks]). Never focusable; a screen reader gets one sentence.
 */
@Composable
private fun CellIndicator(cell: CellStatus) {
    val colors = LocalDelosColors.current
    val color = when (cell.severity) {
        SignalSeverity.OK -> colors.text
        SignalSeverity.WARN -> colors.status.warn
        SignalSeverity.BAD -> colors.status.bad
    }
    val network = cell.network.ifEmpty { stringResource(R.string.signal_mobile) }
    val spoken = stringResource(R.string.signal_cell_description, network, cell.bars)
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px),
    ) {
        Canvas(Modifier.size(30.px, 24.px)) {
            val unit = size.width / 30f
            val width = 4.5f * unit
            val radius = CornerRadius(2.25f * unit)
            CELL_BAR_HEIGHTS.forEachIndexed { i, height ->
                val h = height * unit
                drawRoundRect(
                    color.copy(alpha = if (i < cell.bars) 1f else .22f),
                    topLeft = Offset(i * 8.5f * unit, size.height - h), size = Size(width, h), cornerRadius = radius,
                )
            }
        }
        if (cell.network.isNotEmpty()) BasicText(
            cell.network, modifier = Modifier.clearAndSetSemantics { },
            style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx),
        )
    }
}

private val CELL_BAR_HEIGHTS = floatArrayOf(7f, 12f, 18f, 24f)

/**
 * The pill under the status bar that names a network problem: a weak cellular signal, no service, or an unstable Wi-Fi link.
 * It shows only while there is one, on one line, its right edge on the status cluster's (the clock's), 7 px under the bar. The
 * network's name is in the state's colour, the sentence neutral; no icon. It takes no focus and moves nothing: it lies over the
 * screen. It settles up from 8 px below with a .98 to 1 pop and leaves fading 6 px upward; with reduced motion both are instant.
 */
@Composable
fun SignalPill(signal: NetworkSignal, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val safe = LocalStage.current.safe
    val network = when (signal.problem) {
        null -> null
        SignalProblem.UNSTABLE_WIFI -> WIFI_NAME
        else -> signal.cell?.network?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.signal_mobile)
    }
    val message = when (signal.problem) {
        null -> null
        SignalProblem.WEAK_CELLULAR -> stringResource(R.string.signal_pill_weak)
        SignalProblem.NO_SERVICE -> stringResource(R.string.signal_pill_none)
        SignalProblem.UNSTABLE_WIFI -> stringResource(R.string.signal_pill_unstable)
    }
    // What the pill says stays while it leaves
    var shown by remember { mutableStateOf<Triple<String, String, Color>?>(null) }
    val visible = network != null && message != null
    if (visible) shown = Triple(network!!, message!!, if (signal.problem == SignalProblem.NO_SERVICE) colors.status.bad else colors.status.warn)
    val alpha = remember { Animatable(0f) }
    val shift = remember { Animatable(8f) }
    val scale = remember { Animatable(.98f) }
    LaunchedEffect(visible) {
        if (visible) {
            if (reduced) { alpha.snapTo(1f); shift.snapTo(0f); scale.snapTo(1f) } else coroutineScope {
                shift.snapTo(8f)
                scale.snapTo(.98f)
                launch { alpha.animateTo(1f, tween(Motion.FADE, easing = EaseOut)) }
                launch { shift.animateTo(0f, tween(Motion.POP_IN, easing = Motion.Glide)) }
                launch { scale.animateTo(1f, tween(Motion.POP_IN, easing = Motion.Glide)) }
            }
        } else {
            if (reduced) alpha.snapTo(0f) else coroutineScope {
                launch { alpha.animateTo(0f, tween(Motion.EXIT, easing = Motion.In)) }
                launch { shift.animateTo(-6f, tween(Motion.EXIT, easing = Motion.In)) }
            }
            shown = null
        }
    }
    val (name, text, stateColor) = shown ?: return
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val line = "$name · $text" // l10n-ignore: the separator of the shell's status lines
    Box(modifier.fillMaxWidth().padding(top = safe.top.px + 111.px, end = StatusBarLayout.SIDE.px + safe.right.px), contentAlignment = Alignment.TopEnd) {
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = stateColor, fontWeight = FontWeight.SemiBold)) { append(name) }
                append(line.substring(name.length))
            },
            maxLines = 1, softWrap = false,
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 22.tpx, lineHeight = (28f / 22f).em),
            modifier = Modifier
                .graphicsLayer {
                    this.alpha = alpha.value
                    translationY = shift.value * k
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .semantics { liveRegion = LiveRegionMode.Polite; contentDescription = line }
                .height(56.px)
                .glassHalo(CircleShape)
                .clip(CircleShape)
                .glass(GlassRole.BADGE, colors.surface.copy(alpha = colors.surface.alpha * .45f), CircleShape)
                .border(1.px, lerp(colors.line, stateColor, .36f), CircleShape)
                .padding(horizontal = 24.px)
                .wrapContentHeight(Alignment.CenterVertically),
        )
    }
}

private const val WIFI_NAME = "Wi-Fi" // l10n-ignore: a network's name

internal val LowRed = androidx.compose.ui.graphics.Color(0xFFFF453A)
/** The app's fixed warning orange (warning toasts, a slider's risky range). */
internal val WarnOrange = androidx.compose.ui.graphics.Color(0xFFFF9D48)

/**
 * The battery in the style of iOS: a light outline with a small cap, filled green to the charge level
 * (red when low, [BatteryStatus.low]). While charging, a bolt sits inside and the green pulses. The rest of the inside is an opaque
 * neutral well ([batteryWell]): left clear, a red hero showed through it and a charging 61 % read as a red battery (Steam Deck,
 * 2026-12-19).
 */
@Composable
private fun BatteryIndicator(battery: BatteryStatus) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    // While charging, one cycle of 1.8 s: the green fades up and down, and the moment it is at full strength
    // a ring pulses out from the outline, like the one around the focused cover. The phase is read while drawing only, so
    // the animation redraws the icon without recomposing it every frame.
    val phase: State<Float>? = if (battery.charging) {
        // On a console's side in the frames of its background: alone at 60 a second it had the whole page drawn twice as often while the device
        // charged. The PC's side draws its own background at 60, and frames of another beat would come on top of those
        val side by com.limelight.shell.side.ShellSide.active.collectAsState()
        rememberEffectLoop(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), slow = side != com.limelight.shell.side.PlatformSide.PC)
    } else null
    val fill = if (battery.low) LowRed else OnlineGreen
    val well = batteryWell(colors.text)
    Box(Modifier.size(48.px, 24.px), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val p = phase?.value ?: 0f
            val pulse = if (phase != null) .55f + .45f * EaseOut.transform(if (p < .5f) p * 2f else (1f - p) * 2f) else 1f
            val wave = EaseOut.transform((p + .5f) % 1f)
            val k = stage.dpPerPx * density
            val stroke = 2f * k
            val cap = 3f * k
            val body = Size(size.width - cap - 1.5f * k, size.height)
            if (battery.charging) {
                val reach = (2f + 10f * wave) * k
                drawRoundRect(
                    OnlineGreen.copy(alpha = .7f * (1f - wave)), Offset(stroke / 2f - reach, stroke / 2f - reach),
                    Size(body.width - stroke + reach * 2f, body.height - stroke + reach * 2f), CornerRadius(7f * k + reach), style = Stroke(1.5f * k),
                )
            }
            // The outline and the cap on the right
            drawRoundRect(colors.text.copy(alpha = .9f), Offset(stroke / 2f, stroke / 2f), Size(body.width - stroke, body.height - stroke), CornerRadius(7f * k), style = Stroke(stroke))
            drawRoundRect(colors.text.copy(alpha = .6f), Offset(body.width + 1.5f * k, size.height * .32f), Size(cap, size.height * .36f), CornerRadius(1.5f * k))
            // The charge, inset from the outline, on its well
            val inset = stroke + 2f * k
            val inner = Size(body.width - inset * 2f, body.height - inset * 2f)
            drawRoundRect(well, Offset(inset, inset), inner, CornerRadius(4f * k))
            drawRoundRect(
                fill.copy(alpha = pulse), Offset(inset, inset), Size(inner.width * battery.level.coerceIn(.04f, 1f), inner.height), CornerRadius(4f * k),
            )
        }
        if (battery.charging) Symbol(Symbols.BOLT, 20.tpx, colors.text, Modifier.offset(x = (-2).px), filled = true)
    }
}

/**
 * The battery's empty well: the bar's [text] colour taken most of the way to black (white on a light theme), opaque, so the art or theme
 * colour behind the bar never shows through the battery as a colour.
 */
internal fun batteryWell(text: Color): Color = lerp(text, if (text.luminance() > .5f) Color.Black else Color.White, .8f).copy(alpha = 1f)

/** The Delos ring with its small moon (`.logo-mark`): drawn for 40 stage px; at another [size] the stroke and the moon scale with it, so the mark keeps the look of the launcher icon. */
@Composable
fun LogoMark(size: Float = 40f) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    Box(Modifier.size(size.px).drawBehind {
        val k = stage.dpPerPx * density * (size / 40f)
        val stroke = 3f * k
        drawCircle(colors.accent, radius = this.size.minDimension / 2f - stroke / 2f, style = Stroke(stroke))
        val moon = Offset(this.size.width - 1.5f * k, 7.5f * k)
        drawCircle(colors.accent2.copy(alpha = .35f), radius = 9f * k, center = moon)
        drawCircle(colors.accent2, radius = 5.5f * k, center = moon)
    })
}

/** The connected PC next to the brand; the dot is green while the PC is online. */
@Composable
private fun PcPill(name: String, online: Boolean) {
    val colors = LocalDelosColors.current
    Row(
        Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.BADGE, colors.surface, CircleShape).border(1.px, colors.line, CircleShape).padding(horizontal = 18.px, vertical = 8.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.px),
    ) {
        Box(Modifier.size(10.px).clip(CircleShape).background(if (online) colors.status.online else colors.text3))
        BasicText(name, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx))
    }
}

/** Which settings a settings screen holds, in the PC pill's place and look, without its dot (#179). */
@Composable
private fun SectionName(text: String) {
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.px)) {
        Box(Modifier.padding(start = 6.px).width(1.5f.px).height(34.px).background(colors.text.copy(alpha = .22f)))
        BasicText(text, maxLines = 1, softWrap = false, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
    }
}

@Composable
private fun BadgePill(text: String) {
    val colors = LocalDelosColors.current
    BasicText(text, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx), maxLines = 1,
        modifier = Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.BADGE, colors.surface, CircleShape).border(1.px, colors.line, CircleShape).padding(horizontal = 18.px, vertical = 8.px))
}

/**
 * The top navigation: round buttons [buttonSize] wide (a compact stage's are smaller, see [StatusBarLayout]) a fixed
 * [StatusBarLayout.NAV_GAP] apart in a glass pill that never changes size: focus scales a button, the gaps do not breathe.
 */
@Composable
internal fun TopNav(buttons: List<NavButton>, modifier: Modifier, buttonSize: Float = StatusBarLayout.NAV_SIZE) {
    val colors = LocalDelosColors.current
    val requesters = remember(buttons.size) { List(buttons.size) { FocusRequester() } }
    TransientPillHost(
        modifier,
        background = {
            // Frosted glass in its own layer: the pill itself is not clipped, the focused button's glow and
            // tooltip reach outside it
            Box(
                Modifier
                    .matchParentSize()
                    .glassHalo(CircleShape)
                    .clip(CircleShape)
                    .glass(GlassRole.PANEL, colors.surface, CircleShape)
                    .border(1.px, colors.line, CircleShape),
            )
        },
    ) {
        // Entered from outside (Up from a screen's header circle or its first row), the focus lands on the current screen's button, as on
        // Apple; with no current one (Home, Start) on the nearest
        val current = buttons.indexOfFirst { it.current }
        Row(
            Modifier
                .focusProperties { onEnter = { if (current >= 0) requesters[current].requestFocus() } }
                .focusGroup()
                .padding(StatusBarLayout.NAV_PADDING.px),
            horizontalArrangement = Arrangement.spacedBy(StatusBarLayout.NAV_GAP.px),
        ) {
            buttons.forEachIndexed { i, button ->
                NavButtonView(
                    button, requesters[i],
                    wrapLeft = if (i == 0 && requesters.size > 1) requesters.last() else null,
                    wrapRight = if (i == requesters.lastIndex && requesters.size > 1) requesters.first() else null,
                    size = buttonSize,
                )
            }
        }
    }
}

/** What a focused top menu button is scaled to; the transient pill takes its focused bounds. */
private val NAV_FOCUS_SCALE = StatusBarLayout.NAV_LOOK.scale

@Composable
private fun NavButtonView(button: NavButton, requester: FocusRequester, wrapLeft: FocusRequester?, wrapRight: FocusRequester?, size: Float) {
    val colors = LocalDelosColors.current
    val pill = LocalTransientPill.current
    val reduced = LocalReducedMotion.current
    var focused by remember { mutableStateOf(false) }
    val position = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // The icon's colour follows the pill under it (dark while the accent pill is there) instead of switching at once
    val iconColor = animateColorAsState(
        when {
            focused -> colors.onFill
            button.current -> colors.accentText
            else -> colors.text
        },
        if (reduced) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "navIcon",
    )
    Box(contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                // Left of the first button is the last one, right of the last one the first (cyclic, like the stream menu's tile bar)
                .focusProperties {
                    wrapLeft?.let { left = it }
                    wrapRight?.let { right = it }
                }
                .focusRequester(requester)
                // The layout bounds the pill glides between (as a focused button looks: scaled), before the focus scale
                .onGloballyPositioned { position[0] = it }
                .focusEffects(
                    onClick = button.onClick, corner = 999f, focusScale = NAV_FOCUS_SCALE, ring = null,
                    glow = FocusGlow(offsetY = 10f, blur = 30f, spread = -8f),
                    onFocusChange = {
                        focused = it
                        pill?.focusChanged(it, position[0], NAV_FOCUS_SCALE)
                    },
                )
                .size(size.px)
                .clip(CircleShape)
                // The focused button's accent fill; while the transient pill is the focus, the pill is what shows, the fill fades in over it at the hand-over
                .drawBehind { if (focused) drawRect(colors.fill, alpha = pill?.handover() ?: 1f) },
            contentAlignment = Alignment.Center,
        ) {
            Symbol(button.icon, 34.tpx, { iconColor.value }, filled = focused)
            // The page you are on: a small dot in the third color under its icon (the focused button is filled instead)
            if (button.current && !focused) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.px).size(6.px).clip(CircleShape).background(colors.accent3))
        }
        // Tooltip under the focused button (`.nav-btn .tip`); it takes the button's size, so a long label
        // cannot widen the bar, and overflows it centered
        AnimatedVisibility(
            focused,
            modifier = Modifier.matchParentSize().wrapContentSize(Alignment.TopCenter, unbounded = true).offset(y = (size + 20f).px),
            enter = fadeIn(tween(Motion.FADE, easing = Motion.Ease)) + slideInVertically(tween(Motion.POP_IN, easing = EaseOut)) { -it / 4 },
            exit = fadeOut(tween(Motion.EXIT, easing = Motion.Ease)) + slideOutVertically(tween(Motion.EXIT, easing = Motion.In)) { -it / 4 },
        ) {
            BasicText(
                button.label,
                style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 18.tpx),
                modifier = Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.BADGE, colors.surface3, CircleShape).padding(horizontal = 14.px, vertical = 6.px),
            )
        }
    }
}

/**
 * A complete cap of the keyboard and mouse library in the shared font (`Symbols.MAC_*`): what a keyboard or a mouse does instead of a
 * pad's button (the keys of [com.limelight.shell.GlobalKeys.keyboardButton]). [symbols] are the caps drawn side by side (the arrows are
 * two keys); [alternative] are the other keys that do the same, drawn after a slash (W A S D beside the arrows, owner 2026-12-16).
 */
enum class InputCap(val symbols: List<String>, val alternative: List<String> = emptyList()) {
    RETURN(listOf(Symbols.MAC_RETURN)),
    SPACE(listOf(Symbols.MAC_SPACE)),
    ESCAPE(listOf(Symbols.MAC_ESCAPE)),
    TAB(listOf(Symbols.MAC_TAB)),
    LETTER_F(listOf(Symbols.MAC_LETTER_F)),
    LETTER_O(listOf(Symbols.MAC_LETTER_O)),
    LEFT_BRACKET(listOf(Symbols.MAC_LEFT_BRACKET)),
    RIGHT_BRACKET(listOf(Symbols.MAC_RIGHT_BRACKET)),
    ARROWS(listOf(Symbols.MAC_ARROW_LEFT, Symbols.MAC_ARROW_RIGHT), listOf(Symbols.MAC_LETTER_A, Symbols.MAC_LETTER_D)),
    ARROW_DOWN(listOf(Symbols.MAC_ARROW_DOWN), listOf(Symbols.MAC_LETTER_S)),
    ARROWS_VERTICAL(listOf(Symbols.MAC_ARROW_UP, Symbols.MAC_ARROW_DOWN), listOf(Symbols.MAC_LETTER_W, Symbols.MAC_LETTER_S)),
    CLICK(listOf(Symbols.MAC_MOUSE_CLICK_LEFT)),
    SECONDARY_CLICK(listOf(Symbols.MAC_MOUSE_CLICK_RIGHT)),
    SCROLL_DOWN(listOf(Symbols.MAC_MOUSE_SCROLL_DOWN)),
    LETTER_M(listOf(Symbols.MAC_LETTER_M)),

    /** A Mac keyboard's modifiers (`KeyNames.cap` on a Mac); a PC's are [Glyph.Key]s with their names. */
    CONTROL(listOf(Symbols.MAC_CONTROL)),
    OPTION(listOf(Symbols.MAC_OPTION)),
    SHIFT(listOf(Symbols.MAC_SHIFT)),
    COMMAND(listOf(Symbols.MAC_COMMAND)),
}

/**
 * What a hint's button names: a place on the connected controller ([Pad], drawn with its glyph family by [ControllerGlyphs]), the adjust
 * cue, which is no button, or what the other kinds of input do instead ([InputKind]): a tap of the finger ([TAP]), a click of the mouse
 * ([CLICK]), a key of the keyboard ([Cap]). The names A, B, X, Y, L1, R1 are positions (A is the south button, B the east one...), as on
 * an Xbox pad; a PlayStation pad draws the cross for [A] and a Nintendo pad its own letters.
 */
@Immutable
sealed interface Glyph {
    data class Pad(val role: GlyphRole) : Glyph

    data class Cap(val cap: InputCap) : Glyph

    /** A key the font has no cap for, drawn as a key with its [name] (a PC's Ctrl, Alt, Win: `KeyNames.cap`). */
    data class Key(val name: String) : Glyph

    /**
     * [scale] multiplies the 24 px base font size to even out icons that look too big or too small next to
     * the others. The scales are measured against the Material Symbols Rounded glyphs (FILL 1, wght 600,
     * opsz 24, 960 units/em) the sizes were tuned on by eye (b83165f2) and recalibrated for the Phosphor Fill
     * glyphs (1024 units/em), which have another ink size in the em box:
     * `new = old * (oldInk / 960) / (newInk / 1024)`, ink being the glyph's bounding box.
     */
    data class Icon(val symbol: String, val scale: Float = 1f) : Glyph

    companion object {
        val A = Pad(GlyphRole.SOUTH)
        val B = Pad(GlyphRole.EAST)
        val X = Pad(GlyphRole.WEST)
        val Y = Pad(GlyphRole.NORTH)
        val L1 = Pad(GlyphRole.LEFT_SHOULDER)
        val R1 = Pad(GlyphRole.RIGHT_SHOULDER)
        val L2 = Pad(GlyphRole.LEFT_TRIGGER)
        val R2 = Pad(GlyphRole.RIGHT_TRIGGER)
        val MENU_LEFT = Pad(GlyphRole.MENU_LEFT)
        val MENU_RIGHT = Pad(GlyphRole.MENU_RIGHT)

        /** Down on the D-pad (the game overview) and left-right (browsing its screenshots): drawn in the outline cut, the pressed arm filled. */
        val DPAD_DOWN = Pad(GlyphRole.DPAD_DOWN)
        val DPAD_HORIZONTAL = Pad(GlyphRole.DPAD_HORIZONTAL)

        /** Up and down on the D-pad (scrolling the benchmark result's table), in the same cut. */
        val DPAD_VERTICAL = Pad(GlyphRole.DPAD_VERTICAL)

        /** Material swap_horiz 0.827 x 0.661 em vs Phosphor arrows-left-right 0.6875 x 0.6875 em -> area-equivalent 1.075 (17.7 px). */
        val ADJUST = Icon(Symbols.SWAP_HORIZ, scale = 1.075f)

        /** The primary action for a finger: the hand tapping (the font has no touch caps, so it keeps the disc of the other cues). */
        val TAP = Icon(Symbols.TOUCH_APP)

        /** The primary action for a mouse or a trackpad: the mouse's left click. */
        val CLICK = Cap(InputCap.CLICK)

        /** The context menu for a mouse or a trackpad: the right click (a trackpad's two-finger click). */
        val SECONDARY_CLICK = Cap(InputCap.SECONDARY_CLICK)
    }
}

/**
 * [shortLabel] is the label a cramped (compact) bar uses before it drops the label altogether. [tappable]: a finger, a mouse or a
 * keyboard can press it in the bar (the library's Filter): while no controller is the input it is a glyphless pill that runs the bar's
 * `onTap`; a controller has the button itself, and the hint stays a hint (`Hint.tappable` of DELOS for Apple). [pair]: a second button
 * drawn right after [glyph] for the opposite direction of the same action (L1 and R1: Browse). [keep]: when a bar too narrow for all its
 * hints may leave this one out, null for the default of its button ([hintKeep]).
 */
@Immutable
data class Hint(
    val glyph: Glyph,
    val label: String,
    val shortLabel: String? = null,
    val tappable: Boolean = false,
    val icon: String? = null,
    val pair: Glyph? = null,
    val keep: HintKeep? = null,
    /** Always a pill, whatever the input (a TV remote's focusable Skip the tutorial), with the focus ring while [focused]. */
    val pill: Boolean = false,
    val focused: Boolean = false,
    /** A button that does this when held: the ring round its glyph fills with the hold, 0 to 1 (Skip the tutorial on a held Y). */
    val hold: (() -> Float)? = null,
)

/**
 * The bottom bar: an optional note on the left, the button hints on the right; [onTap] runs a [Hint.tappable] hint's pill. It shows only
 * as much as the width holds ([fitHintBar]): the hints are the bar, so they are never cut and never overlap the note or each other. The
 * note (with its "Library" label, then alone) goes first, then hints are left out by [HintKeep]; a compact stage also shortens the labels
 * (the least important hints lose theirs first, a shorter label before none at all) before it leaves out a secondary hint. Where all of
 * it fits, the bar is the plain row: the note at the left, the hints at the right, 34 apart (28 between a compact bar's hints).
 * [noteLook]: draws the note in a look of its own, with or without what [noteLabel] stands for.
 */
@Composable
fun HintBar(hints: List<Hint>, note: String?, modifier: Modifier = Modifier, noteLabel: String? = null, noteLook: (@Composable (label: Boolean) -> Unit)? = null, onTap: ((Hint) -> Unit)? = null) {
    val stage = LocalStage.current
    val compact = stage.compact
    val safe = stage.safe
    val noteVariants = remember(note, noteLabel) {
        buildList {
            if (note != null && noteLabel != null) add(true)
            if (note != null) add(false)
        }
    }
    val noteGap = 34.px
    val hintGap = (if (compact) 28 else 34).px
    SubcomposeLayout(
        modifier.fillMaxWidth().padding(bottom = safe.bottom.px).height(92.px).padding(start = 72.px + safe.left.px, end = 72.px + safe.right.px),
    ) { constraints ->
        val open = Constraints()
        val notes = noteVariants.mapIndexed { i, withLabel ->
            subcompose("note$i") { if (noteLook != null) noteLook(withLabel) else HintNote(note!!, if (withLabel) noteLabel else null) }.map { it.measure(open) }
        }
        fun width(placeables: List<Placeable>) = placeables.sumOf { it.width }
        // A hint keeps its cell while others come and go before it: by its place, a row's Adjust laid every hint after it out again
        val slots = hints.mapIndexed { i, hint -> hint.glyph to hints.subList(0, i).count { it.glyph == hint.glyph } }
        fun cell(i: Int, detail: HintDetail) = subcompose(slots[i] to detail) { HintCell(hints[i], detail, onTap) }.map { it.measure(open) }
        val cells = hints.indices.map { i -> mutableMapOf(HintDetail.FULL to cell(i, HintDetail.FULL)) }
        // The shorter cells are composed only where they can be drawn: always on a compact bar, on a full-size one only when even the
        // essential hints do not fit with their labels
        fun item(i: Int, detailed: Boolean): HintFitItem {
            val hint = hints[i]
            val full = width(cells[i].getValue(HintDetail.FULL))
            val short = if (detailed && hint.shortLabel != null) width(cells[i].getOrPut(HintDetail.SHORT) { cell(i, HintDetail.SHORT) }).takeIf { it < full } else null
            val bare = if (detailed) width(cells[i].getOrPut(HintDetail.BARE) { cell(i, HintDetail.BARE) }) else full
            return HintFitItem(hintRank(hint.glyph), bare, short, full, hintGroup(hint.glyph), hintKeep(hint))
        }
        fun fitWith(detailed: Boolean): Pair<List<HintFitItem>, HintBarFit> {
            val items = hints.indices.map { item(it, detailed) }
            return items to fitHintBar(notes.map { width(it) }, noteGap.roundToPx(), items, hintGap.roundToPx(), constraints.maxWidth, shortenLabels = compact)
        }
        val fit = fitWith(detailed = compact).let { (items, first) ->
            val essentialLeftOut = first.details.indices.any { first.details[it] == null && items[it].keep == HintKeep.ESSENTIAL }
            if (!compact && essentialLeftOut) fitWith(detailed = true).second else first
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            fun place(cell: List<Placeable>, x: Int) = cell.forEach { p -> p.placeRelative(x, Alignment.CenterVertically.align(p.height, constraints.maxHeight)) }
            fit.note?.let { place(notes[it], 0) }
            val gap = hintGap.roundToPx()
            val placed = fit.details.mapIndexedNotNull { i, detail -> detail?.let { cells[i].getValue(if (it == HintDetail.SHORT && HintDetail.SHORT !in cells[i]) HintDetail.FULL else it) } }
            var x = constraints.maxWidth - placed.sumOf { width(it) } - gap * (placed.size - 1).coerceAtLeast(0)
            placed.forEach { cell ->
                place(cell, x)
                x += width(cell) + gap
            }
        }
    }
}

/** The note of a hint bar: its small label, then the sentence, on one baseline. */
@Composable
private fun HintNote(note: String, noteLabel: String?) {
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.px)) {
        if (noteLabel != null) BasicText(noteLabel, style = TextStyle(color = colors.accent3Text,
            fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx, letterSpacing = .14.em),
            modifier = Modifier.alignByBaseline())
        BasicText(note, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 21.tpx),
            modifier = Modifier.alignByBaseline(), maxLines = 1)
    }
}

/**
 * One hint: its button and, by [detail], its full label, its short label or nothing. A [Hint.tappable] hint is a glyphless pill with its
 * label that runs [onTap] while no controller is the input, and turns into the hint when one is (the animation of [InputKindVisibility]).
 */
@Composable
private fun HintCell(hint: Hint, detail: HintDetail, onTap: ((Hint) -> Unit)?) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val label = if (detail == HintDetail.SHORT) hint.shortLabel ?: hint.label else hint.label
    val pill = hint.pill || (hint.tappable && onTap != null && ControllerGlyphs.kind != InputKind.CONTROLLER)
    androidx.compose.animation.Crossfade(
        pill,
        animationSpec = if (reduced) tween(Motion.FADE, easing = Motion.EaseOutCss) else tween(Motion.ROW_IN, easing = EaseOut),
        label = "hintPill",
    ) { asPill ->
        if (asPill) {
            val tap by rememberUpdatedState(onTap)
            // A button, and it looks like one: the glass pill with its symbol (the filter's funnel) and label
            val ring = colors.accent
            val ringStage = LocalStage.current
            Row(
                Modifier
                    .pointerTap(999f, key = hint) { tap?.invoke(hint) }
                    .graphicsLayer { val s = if (hint.focused) FocusSpacing.PILL.scale else 1f; scaleX = s; scaleY = s }
                    .drawBehind {
                        if (!hint.focused) return@drawBehind
                        // FocusSpacing.PILL's ring: 4 px out, 4 px wide
                        val w = stagePx(4f, ringStage)
                        drawRoundRect(ring, Offset(-2f * w + w / 2f, -2f * w + w / 2f), androidx.compose.ui.geometry.Size(size.width + 3f * w, size.height + 3f * w),
                            androidx.compose.ui.geometry.CornerRadius(size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    }
                    .glassHalo(CircleShape)
                    .clip(CircleShape)
                    .glass(GlassRole.CONTROL, colors.surface, CircleShape)
                    .border(1.px, colors.line, CircleShape)
                    .semantics(mergeDescendants = true) { role = Role.Button; onClick { tap?.invoke(hint); true } }
                    .height(52.px)
                    .padding(start = (if (hint.icon != null) 18 else 24).px, end = 24.px),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.px),
            ) {
                hint.icon?.let { Symbol(it, 26.tpx, colors.text) }
                BasicText(label, maxLines = 1,
                    style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 21.tpx))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.px)) {
                    Box(contentAlignment = Alignment.Center) {
                        GlyphButton(hint.glyph)
                        hint.hold?.let { HoldRing(it) }
                    }
                    hint.pair?.let { GlyphButton(it) }
                }
                if (detail != HintDetail.BARE) BasicText(
                    label, Modifier, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 21.tpx), maxLines = 1,
                )
            }
        }
    }
}

/** The ring round a held button's glyph: it fills clockwise with the hold ([progress], 0 to 1). */
@Composable
private fun HoldRing(progress: () -> Float) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    androidx.compose.foundation.Canvas(Modifier.size(52.px)) {
        val p = progress()
        if (p <= 0f) return@Canvas
        val w = stagePx(3f, stage)
        drawArc(colors.accent, -90f, 360f * p.coerceAtMost(1f), false, topLeft = Offset(w / 2f, w / 2f),
            size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
    }
}

/** Native input caps occupy .75 em; their visible circular button remains [size] stage pixels. */
internal const val BUTTON_INK_FRACTION = .75f

/** Complete pad, key and mouse caps come from the shared font; the other cues retain their existing disc. A TV remote's key ([ControllerGlyphs.remote]) is drawn as the remote's own key. */
@Composable
fun GlyphButton(glyph: Glyph, size: Int = 38) {
    val colors = LocalDelosColors.current
    val remoteKey = (glyph as? Glyph.Pad)?.let { pad ->
        ControllerGlyphs.remote?.takeIf { ControllerGlyphs.kind == InputKind.CONTROLLER }?.forRole(pad.role)
    }
    if (remoteKey != null) {
        RemoteCap(remoteKey, size)
        return
    }
    when (glyph) {
        // The pressed D-pad reads better in the outline cut, where the pressed arm is the filled one
        is Glyph.Pad -> if (glyph.role == GlyphRole.BACK && ControllerGlyphs.family != PadFamily.AYN) {
            GlyphButton(Glyph.Icon(Symbols.ARROW_BACK), size)
        } else FontCap(ControllerGlyphs.family.fontSymbol(glyph.role), size, colors.text, filled = glyph != Glyph.DPAD_DOWN && glyph != Glyph.DPAD_HORIZONTAL && glyph != Glyph.DPAD_VERTICAL)
        is Glyph.Cap -> Row(verticalAlignment = Alignment.CenterVertically) {
            glyph.cap.symbols.forEach { FontCap(it, size, colors.text) }
            if (glyph.cap.alternative.isNotEmpty()) {
                BasicText("/", Modifier.padding(horizontal = 4.px), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = (size * .6f).tpx))
                glyph.cap.alternative.forEach { FontCap(it, size, colors.text) }
            }
        }
        is Glyph.Key -> Box(
            Modifier.height(size.px).clip(androidx.compose.foundation.shape.RoundedCornerShape((size * .22f).px)).background(colors.text)
                .padding(horizontal = (size * .22f).px),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(glyph.name, maxLines = 1, style = TextStyle(color = colors.bg, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = (size * .42f).tpx))
        }
        is Glyph.Icon -> Box(
            Modifier.size(size.px).clip(CircleShape).background(colors.text),
            contentAlignment = Alignment.Center,
        ) {
            Symbol(glyph.symbol, (24f * glyph.scale * size / 38f).tpx, colors.bg, filled = true)
        }
    }
}

/** One complete cap of the shared font, [size] stage pixels high. */
@Composable
private fun FontCap(symbol: String, size: Int, color: Color, filled: Boolean = true) {
    val em = size / BUTTON_INK_FRACTION
    Box(Modifier.width(em.px).height(size.px), contentAlignment = Alignment.Center) {
        Symbol(symbol, em.tpx, color, modifier = Modifier.requiredSize(em.px), filled = filled)
    }
}

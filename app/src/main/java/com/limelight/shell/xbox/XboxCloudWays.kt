package com.limelight.shell.xbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.LetterPicker
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudTime
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxInstalled
import com.limelight.xbox.installed
import com.limelight.xbox.xboxEntries
import kotlin.math.ceil

/**
 * One way to play a game (owner, 2026-12-29, decisions 55 to 57 and 61): from the cloud ([console] null) or on one of the player's consoles.
 * [open]: it can be pressed; what does not go stays in its place and says why. [goes]: nothing known speaks against it, so it may have the focus first.
 */
internal data class CloudWay(val console: XboxEntry?, val open: Boolean, val goes: Boolean, /** The game is not on the console: it opens the page to download it there. */ val download: Boolean = false) {
    /** Stays the same whatever the console or the service answers. */
    val id: String get() = console?.id ?: CLOUD

    companion object {
        const val CLOUD = "cloud"

        /** The cloud first, then each console; null where the account has no console: there is nothing to choose. */
        fun of(game: CloudGame, verdict: CloudStart, consoles: List<XboxEntry>, account: XboxAccountState, installed: Map<String, Set<String>>): List<CloudWay>? {
            if (consoles.isEmpty()) return null
            val cloud = CloudWay(null, open = verdict.starts || verdict == CloudStart.OFFLINE, goes = verdict.starts)
            return listOf(cloud) + consoles.map { console ->
                CloudWay(console, open = true, goes = XboxHandOver.problem(console.status, account) == null, download = installed.installed(console.id, game.id) == XboxInstalled.NO)
            }
        }

        /** Where the focus begins: on what the player used [last] for this game, else on the first way that goes, else on the first he can press. */
        fun first(ways: List<CloudWay>, last: (CloudWay) -> Boolean): CloudWay = ways.firstOrNull { it.open && last(it) } ?: ways.firstOrNull { it.goes } ?: ways.first { it.open }
    }
}

/** How the player started each game last; kept on the device. A console is only recognised again, its id is not written. */
internal class CloudWayMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("xbox_cloud", Context.MODE_PRIVATE)

    fun last(game: CloudGame, way: CloudWay): Boolean = prefs.getString(key(game), null) == mark(way)
    fun use(game: CloudGame, way: CloudWay) = prefs.edit().putString(key(game), mark(way)).apply()

    private fun key(game: CloudGame) = "way_${game.id}"
    private fun mark(way: CloudWay) = if (way.console == null) CloudWay.CLOUD else Integer.toHexString(way.id.hashCode())
}

/** The ways to play [game] now, or null without a console; asks the consoles what they have while the page or the card is open. */
@Composable
internal fun rememberCloudWays(game: CloudGame, verdict: CloudStart): List<CloudWay>? {
    val context = LocalContext.current
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val kept by source.kept.collectAsStateWithLifecycle()
    val games = remember(XboxWorld.preview, XboxWorld.previewGames) { XboxWorld.consoleGames(context) }
    val installed = games?.state?.collectAsStateWithLifecycle()?.value.orEmpty()
    val consoles = remember(kept, account) { xboxEntries(kept, account.listed, account.unreachable) }
    val ids = remember(kept) { kept.map { it.id } }
    LaunchedEffect(games, ids) { games?.look(ids) }
    return remember(game, verdict, consoles, account, installed) { CloudWay.of(game, verdict, consoles, account, installed) }
}

/** What a way says: its [title], the fact [first] and what goes with it. */
internal class WayText(val title: String, val first: String?, val second: String?, val warn: Boolean = false) {
    val line: String get() = listOfNotNull(first, second).joinToString(" · ")
}

@Composable
internal fun wayText(way: CloudWay, account: XboxAccountState, verdict: CloudStart, answer: CloudAnswer?, time: CloudTime?): WayText {
    val console = way.console ?: return cloudText(verdict, answer, time)
    return if (way.download) WayText(stringResource(R.string.xbox_way_get), console.name, stringResource(R.string.xbox_way_confirm))
    else XboxLine.of(console, account).let { WayText(stringResource(R.string.xbox_way_console), console.name, stringResource(it.text), it.warns) }
}

@Composable
private fun cloudText(verdict: CloudStart, answer: CloudAnswer?, time: CloudTime?): WayText {
    val title = stringResource(R.string.xbox_cloud_start)
    val left = time?.let { if (it.unlimited) stringResource(R.string.xbox_cloud_hours_free) else stringResource(R.string.xbox_cloud_hours_left, xboxTime(it.leftMinutes)) }
    return when (verdict) {
        CloudStart.OUTSIDE -> WayText(title, stringResource(R.string.xbox_cloud_not_in_plan), null)
        CloudStart.NO_HOURS -> WayText(title, stringResource(R.string.xbox_cloud_hours_none), time?.let { renewal(it, narrow = false) }?.let { stringResource(it) })
        CloudStart.OFFLINE -> WayText(title, stringResource(R.string.xbox_sign_in_failed_title), stringResource(R.string.stream_result_try_again), warn = true)
        CloudStart.OTHER -> WayText(title, answer?.running?.game?.name?.takeIf { answer.running.sessions == 1 }?.let { stringResource(R.string.xbox_way_ends, it) } ?: stringResource(R.string.xbox_way_ends_unknown), stringResource(R.string.xbox_way_lost), warn = true)
        CloudStart.WAIT -> WayText(title, stringResource(R.string.xbox_cloud_queue, answer?.wait ?: 0), left)
        CloudStart.NOW -> WayText(title, stringResource(R.string.xbox_cloud_no_wait), left)
        CloudStart.UNKNOWN -> WayText(title, null, left)
    }
}

/**
 * How the rows stand in a card (prototype B): the facts at the row's end; where a label and its facts do not fit beside each other they go
 * under it in every row ([stack]); where the card gets too high the rows are lower and a fact is one line ([low]). Stage px.
 */
internal data class CloudWaysFit(val stack: Boolean, val low: Boolean) {
    val padding: Float get() = if (low) 30f else 40f
    val gap: Float get() = if (low) 24f else 26f
    val disc: Float get() = if (low) 52f else 64f

    /** A row's height with these text lines. */
    fun row(label: Float, first: Float, second: Float): Float {
        val facts = if (low) maxOf(first, second) else first + 4f + second
        return ceil(if (low) maxOf(76f, 16f + maxOf(disc, if (stack) label + 4f + facts else maxOf(label, facts))) else maxOf(108f, 28f + maxOf(disc, if (stack) label + 4f + facts else maxOf(label, facts))))
    }

    /** What a row has besides its texts: the paddings, the disc and the gap after it. */
    val sides: Float get() = (if (low) 38f else 46f) + disc + 22f

    companion object {
        /** [fits]: whether every row holds its texts side by side, with the facts on two lines or ([low]) on one; [height]: the card's with this form; [room]: what it may take. */
        fun of(fits: (low: Boolean) -> Boolean, height: (CloudWaysFit) -> Float, room: Float): CloudWaysFit {
            val whole = CloudWaysFit(stack = !fits(false), low = false)
            return if (height(whole) <= room) whole else CloudWaysFit(stack = !fits(true), low = true)
        }
    }
}

/** The card's rows ("Cloud or console", variant B). [first] takes the focus as the card opens; the card's own trap keeps it inside. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CloudWayRows(ways: List<CloudWay>, texts: List<WayText>, asking: Boolean, busy: Boolean, fit: CloudWaysFit, room: Float, start: String, open: Boolean, first: FocusRequester, onWay: (CloudWay) -> Unit, modifier: Modifier = Modifier) {
    val stage = LocalStage.current
    val feedback = LocalFeedback.current
    val scroll = rememberScrollState()
    val k = stageUnit()
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requester(id: String) = if (id == start) first else requesters.getOrPut(id) { FocusRequester() }
    var held by remember { mutableStateOf<String?>(null) }
    // The service's answer can close the way that has the focus: the next one that is open takes it in the same frame, before a press can reach the page behind
    val opens = ways.filter { it.open }.map { it.id }
    val drawn = remember { arrayOf(opens) }
    DisposableEffect(opens) {
        if (open && drawn[0] != opens && held !in opens) ways.firstOrNull { it.goes } .let { it ?: ways.first { way -> way.open } }.let { way ->
            feedback.silenceNextFocus()
            runCatching { requester(way.id).requestFocus() }
        }
        drawn[0] = opens
        onDispose { }
    }
    val focusedWay = ways.firstOrNull { it.id == held }
    SideEffect { if (open) XboxCloudBar.way = if (focusedWay?.download == true) R.string.xbox_way_hint_get else R.string.shell_hint_start }
    DisposableEffect(Unit) { onDispose { XboxCloudBar.way = null } }
    val intoView = rememberMarginBringIntoView(scroll, before = 50f * k, after = 50f * k, stagePx = k)
    CompositionLocalProvider(LocalBringIntoViewSpec provides intoView) {
        Column(modifier.fillMaxWidth().heightIn(max = room.px).then(if (scroll.maxValue > 0) Modifier.fadeEdges(stage, scroll, 46f, 46f) else Modifier).smoothWheelScrolling(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(fit.gap.px)) {
            ways.forEachIndexed { i, way ->
                key(way.id) {
                    WayRow(way, texts[i], asking && way.console == null, busy && way.console == null, fit, requester(way.id), { held = way.id }, Modifier.staggerEntrance(1 + i, Motion.MENU_DELAY)) { onWay(way) }
                }
            }
        }
    }
}

@Composable
private fun WayRow(way: CloudWay, text: WayText, asking: Boolean, busy: Boolean, fit: CloudWaysFit, requester: FocusRequester, onFocused: () -> Unit, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    var look by remember { mutableStateOf(false) }
    val lit by animateFloatAsState(if (look) 1f else 0f, tween(if (TvLook.on || LocalReducedMotion.current) 0 else Motion.FADE, easing = Motion.Ease), label = "wayLit")
    val corner = 26f
    val k = stageUnit()
    val touch = ControllerGlyphs.kind == InputKind.TOUCH
    val stage = LocalStage.current
    val wave = rememberFocusWave()
    val ownLayer = if (wave != null) Modifier.graphicsLayer() else Modifier
    LaunchedEffect(look) { if (look) wave?.arrive(null) }
    val ink = if (way.open) colors.text else colors.text2
    val label = @Composable { wide: Modifier -> BasicText(text.title, wide, maxLines = 2, style = WayStyle.label.copy(color = ink, fontSize = WayStyle.LABEL.tpx)) }
    val tint = if (text.warn) StatusColors.warnText(colors.dark) else ink
    val facts = @Composable { end: Boolean ->
        if (fit.low) Row(verticalAlignment = Alignment.CenterVertically) {
            if (asking) Spinner(24f)
            if (text.first != null) BasicText(text.first, Modifier.alignByBaseline().weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = WayStyle.first.copy(color = tint, fontSize = WayStyle.FIRST.tpx))
            if (text.second != null) BasicText(if (text.first != null || asking) " · ${text.second}" else text.second, Modifier.alignByBaseline(), maxLines = 1, softWrap = false, style = WayStyle.second.copy(color = colors.text2, fontSize = WayStyle.SECOND.tpx))
        } else Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.px)) {
            if (asking) Box(Modifier.heightIn(min = 31.px), contentAlignment = Alignment.Center) { Spinner(24f) }
            if (text.first != null) BasicText(text.first, maxLines = 1, overflow = TextOverflow.Ellipsis, style = WayStyle.first.copy(color = tint, fontSize = WayStyle.FIRST.tpx, textAlign = if (end) TextAlign.End else TextAlign.Start))
            if (text.second != null) BasicText(text.second, maxLines = 2, style = WayStyle.second.copy(color = colors.text2, fontSize = WayStyle.SECOND.tpx, textAlign = if (end) TextAlign.End else TextAlign.Start))
        }
    }
    Row(modifier.fillMaxWidth()
        .then(if (way.open) Modifier else Modifier.focusProperties { canFocus = false })
        .onFocusChanged { if (it.isFocused) onFocused() }
        .focusEffects({ if (way.open) onClick() }, corner, focusScale = 1f, ring = null, glow = null, clickCue = if (way.open) null else Cue.ERROR, focusRequester = requester, onLookChange = { look = it })
        .drawBehind {
            val round = CornerRadius(corner * k)
            drawRoundRect(colors.text.copy(alpha = .05f), cornerRadius = round)
            if (lit > 0f && !touch) {
                drawRoundRect(colors.fill.copy(alpha = .34f * lit), cornerRadius = round)
            }
        }
        .then(ownLayer)
        .drawBehind { if (lit > 0f && !touch) drawFocusRing(LetterPicker.KEY_RING, corner * k, lit, colors, stage, wave = wave) }
        .then(ownLayer)
        .heightIn(min = (if (fit.low) 76f else 108f).px)
        .padding(start = (if (fit.low) 14 else 20).px, end = (if (fit.low) 24 else 26).px, top = (if (fit.low) 8 else 14).px, bottom = (if (fit.low) 8 else 14).px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.px)) {
        Box(Modifier.size(fit.disc.px).clip(CircleShape).background(if (way.open) colors.fill.copy(alpha = if (colors.dark) .34f else .14f) else colors.text.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
            if (busy) Spinner(30f) else Symbol(if (way.console == null) Symbols.CLOUD else Symbols.XBOX_MARK, (if (fit.low) 28 else 34).tpx, if (way.open) colors.accentText else colors.text2, filled = way.console == null)
        }
        if (fit.stack) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.px)) {
            label(Modifier)
            facts(false)
        } else {
            label(Modifier.weight(1f))
            facts(true)
        }
    }
}

/** The rows' texts and their measures. */
internal object WayStyle {
    const val LABEL = 29f
    const val FIRST = 25f
    const val SECOND = 24f
    val label = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, lineHeight = 1.2.em)
    val first = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, lineHeight = 1.25.em, fontFeatureSettings = "tnum")
    val second = TextStyle(fontFamily = Figtree, lineHeight = 1.25.em, fontFeatureSettings = "tnum")

    /** The width of [text] in stage px. */
    @Composable
    fun measure(): (String, TextStyle, Float) -> Float {
        val measurer: TextMeasurer = rememberTextMeasurer()
        val k = stageUnit()
        val sizes = mapOf(LABEL to LABEL.tpx, FIRST to FIRST.tpx, SECOND to SECOND.tpx, WAY_BUTTON to WAY_BUTTON.tpx)
        return remember(measurer, k, sizes) { { text, style, size -> measurer.measure(text, style.copy(fontSize = sizes.getValue(size)), maxLines = 1, softWrap = false).size.width / k } }
    }
}

/** A way's button in Game info. */
internal const val WAY_BUTTON = 26f

/**
 * What the rows of these ways can say at most while the card is open: a console may turn out not to have the game, so its form is chosen for both
 * answers and nothing moves when it comes.
 */
@Composable
internal fun wayTextsAtMost(ways: List<CloudWay>, texts: List<WayText>, account: XboxAccountState): List<WayText> = texts + ways.filter { it.console != null }.map { way ->
    wayText(way.copy(download = !way.download), account, CloudStart.UNKNOWN, null, null)
} + WayText(stringResource(R.string.xbox_cloud_start), stringResource(R.string.xbox_cloud_queue, 120), null)

/** How the ways stand in Game info: beside each other; where they do not fit one under the other with the fact [BESIDE] the button, or [UNDER] it. */
internal enum class WaysForm { ROW, BESIDE, UNDER;
    companion object {
        /** [buttons], [facts]: their widths; [column]: the room. Stage px. */
        fun of(buttons: List<Float>, facts: List<Float>, column: Float): WaysForm = when {
            buttons.zip(facts) { button, fact -> maxOf(button, fact + FACT_INSET) }.sum() + (buttons.size - 1) * WAYS_GAP <= column -> ROW
            buttons.zip(facts) { button, fact -> button + FACT_BESIDE + fact }.max() <= column -> BESIDE
            else -> UNDER
        }

        const val WAYS_GAP = 54f
        const val FACT_BESIDE = 56f
        const val FACT_INSET = 6f
    }
}

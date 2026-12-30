package com.limelight.shell.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.data.Pc
import com.limelight.shell.data.Playtime
import com.limelight.shell.data.PlaytimeFormat
import com.limelight.shell.data.PlaytimeStore
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.SIDE_MENU_PADDING
import com.limelight.shell.ui.SideMenuStyle
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.dotGlow
import com.limelight.shell.ui.px
import com.limelight.shell.ui.rememberEffectLoop
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import com.limelight.shell.xbox.ScoreMark

/** The live state of the PC whose library is open, as the side menu's header shows it: a dot and a word ([label]). */
enum class SidePcState(val label: Int) {
    ONLINE(R.string.devices_status_online),
    STREAMING(R.string.shell_side_pc_streaming),
    CONNECTING(R.string.shell_side_pc_connecting),
    ASLEEP(R.string.devices_status_asleep),
    OFFLINE(R.string.devices_status_offline);

    companion object {
        /** A PC being connected to ([connecting]: a game starting on it) connects; an online one streams while it runs a game; one not online sleeps when it can be woken. */
        fun of(online: Boolean, running: Boolean, connecting: Boolean, canWake: Boolean): SidePcState = when {
            connecting -> CONNECTING
            online -> if (running) STREAMING else ONLINE
            canWake -> ASLEEP
            else -> OFFLINE
        }

        fun of(pc: Pc, connecting: Boolean): SidePcState = of(pc.online, pc.runningGameId != 0, connecting, pc.canWake)
    }
}

/** Reads the current profile's whole streaming time for the side menu's header: again whenever time is added, the profile changes or the shell resumes. */
@Composable
fun rememberProfilePlaytime(profiles: ProfileStore): Playtime {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { PlaytimeStore(context) }
    val changes by store.changes.collectAsState()
    val current by profiles.profiles.collectAsState()
    val resumes = rememberResumes()
    return remember(store, current, changes, resumes) { store.total(ProfileStore.currentId(context)) }
}

/** The card's first reading: its amount, each number strong with its quieter unit after it, over a small [caption]. */
@Immutable
internal data class SideLead(val caption: String, val amount: List<PlaytimeFormat.Parts>)

/** The card's second reading: a short text over its [caption]; with [score] the Gamerscore's mark stands before it. */
@Immutable
internal data class SideAside(val caption: String, val text: String, val score: Boolean = false)

/** What the header's card says: two readings beside each other, one alone, or no card at all. */
@Immutable
internal data class SideStats(val lead: SideLead?, val aside: SideAside?)

/** The profile's whole streaming time and its last stream: the card of the PC and PlayStation sides. */
@Composable
internal fun playtimeStats(playtime: Playtime): SideStats {
    val texts = rememberPlaytimeTexts(playtime, rememberResumes())
    val time = stringResource(R.string.playtime_eyebrow_time)
    val last = stringResource(R.string.playtime_eyebrow_last)
    return remember(texts, time, last) { SideStats(SideLead(time, listOf(texts.full)), SideAside(last, texts.last)) }
}

/** Between a number and its unit, between two amounts of one reading, and the Gamerscore's mark: stage pixels. */
private const val UNIT_GAP = 8f
private const val AMOUNT_GAP = 12f
private const val SCORE_MARK = 26f
private const val MARK_GAP = 10f

/** The card (owner, 2026-12-30, prototype `build/statistiky-1`, 1): its margin and air, between the two readings, and between a value and its caption. */
private const val CARD_MARGIN = 12f
private const val CARD_SIDE = 28f
private const val CARD_AIR = 22f
private const val READINGS_GAP = 28f
private const val CAPTION_GAP = 5f
private const val VALUE = 28f
private const val CAPTION = 22f

@Composable
private fun numberStyle(quiet: Boolean = false) = LocalDelosColors.current.let {
    TextStyle(color = if (quiet) it.text2 else it.text, fontFamily = Figtree, fontWeight = if (quiet) FontWeight.Medium else FontWeight.SemiBold, fontSize = VALUE.tpx, lineHeight = 1.15.em, fontFeatureSettings = "tnum")
}

@Composable
private fun captionStyle() = TextStyle(color = LocalDelosColors.current.text3, fontFamily = Figtree, fontSize = CAPTION.tpx, lineHeight = 1.2.em)

/** How wide the two readings are on one line each at their full size, stage pixels; 0 for one that is not there. */
@Composable
private fun readingWidths(stats: SideStats): Pair<Float, Float> {
    val measurer = rememberTextMeasurer()
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val number = numberStyle()
    val unit = numberStyle(quiet = true)
    val caption = captionStyle()
    // One more for the rounding of the measured widths
    fun w(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width / k
    val lead = stats.lead?.let { s ->
        maxOf(w(s.caption, caption), s.amount.map { w(it.number, number) + UNIT_GAP + w(it.unit, unit) }.sum() + AMOUNT_GAP * (s.amount.size - 1)) + 1f
    } ?: 0f
    val aside = stats.aside?.let { s -> maxOf(w(s.caption, caption), w(s.text, number) + if (s.score) stage.textPx(SCORE_MARK) + MARK_GAP else 0f) + 1f } ?: 0f
    return lead to aside
}

/**
 * The width the header's stat card needs for its readings beside each other at their full size, stage pixels from the card's outer edges (its
 * margin included): the side menu widens to it (`ui/SideMenuStyle.kt · sideMenuWidth`) instead of shrinking or cutting a reading. 0 without a card.
 */
@Composable
internal fun sideMenuHeaderNeed(stats: SideStats): Float {
    val (lead, aside) = readingWidths(stats)
    if (lead == 0f && aside == 0f) return 0f
    return 2 * (CARD_MARGIN + CARD_SIDE) + lead + (if (lead > 0f && aside > 0f) READINGS_GAP else 0f) + aside
}

/**
 * How wide the first reading's column is in a card with [room] for both: half of it, as wide as its text where that is more, and never so wide
 * that the second one would not fit. Null: they do not fit beside each other and stand one under the other.
 */
internal fun sideLeadColumn(room: Float, lead: Float, aside: Float): Float? {
    val free = room - READINGS_GAP
    return if (lead + aside > free) null else maxOf(lead, minOf(free / 2f, free - aside))
}

/** The line under the header's name: [text], with a [state] its live dot before it, and what the dot means after it where [text] does not say it. */
data class SideLine(val text: String, val state: SidePcState? = null, val label: String? = null)

/** The open [pc]'s line: its name and live state, or that none is connected. */
internal fun pcLine(res: ShellText, pc: Pc?, connecting: Boolean): SideLine {
    val state = SidePcState.of(pc ?: return SideLine(res.getString(R.string.shell_side_not_connected)), connecting)
    return SideLine(pc.name, state, res.getString(state.label))
}

/**
 * The side menu's header on every side (prototype A, "Status card", `.a-head` / `.a-card`; the XBOX side too, owner, 2026-12-30): the
 * [avatar] and [name], under the name a [line] with its live dot, then a card in the stat-block language of the home screen with the two
 * readings of [stats], and the rule above the rows. A reading that comes while the menu is open opens its room; one that is there stands.
 */
@Composable
internal fun SideMenuHeader(avatar: @Composable BoxScope.() -> Unit, name: String, line: SideLine, stats: SideStats) {
    val colors = LocalDelosColors.current
    val lead = stats.lead
    val aside = stats.aside
    val spoken = listOfNotNull(name, listOfNotNull(line.text, line.label).joinToString(" · "), // l10n-ignore: the status lines' separator
        lead?.let { (listOf(it.caption) + it.amount.flatMap { a -> listOf(a.number, a.unit) }).joinToString(" ") }, aside?.let { "${it.caption} ${it.text}" }).joinToString()
    Column(Modifier.staggerEntrance().fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        Row(
            Modifier.padding(horizontal = 12.px),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.px),
        ) {
            Box(Modifier.size(72.px).clip(CircleShape), contentAlignment = Alignment.Center, content = avatar)
            Column(verticalArrangement = Arrangement.spacedBy(6.px)) {
                BasicText(
                    name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                StatusLine(line)
            }
        }
        val still = LocalReducedMotion.current
        AnimatedVisibility(
            lead != null || aside != null,
            enter = if (still) EnterTransition.None else fadeIn(tween(Motion.FADE, easing = Motion.Ease)) + expandVertically(tween(Motion.FADE, easing = Motion.Ease)),
            exit = ExitTransition.None,
        ) { StatCard(stats, still) }
        Box(Modifier.height(28.px))
        Box(Modifier.fillMaxWidth().height(1.px).background(colors.line))
        Box(Modifier.height(14.px))
    }
}

/** The card with the readings of [stats]; one that comes later opens its room beside the other, at once with [still]. */
@Composable
private fun StatCard(stats: SideStats, still: Boolean) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val (lead, aside) = readingWidths(stats)
    val room = SideMenuStyle.frame(stage, sideMenuHeaderNeed(stats)).width - 2 * (SIDE_MENU_PADDING + CARD_MARGIN + CARD_SIDE)
    val both = stats.lead != null && stats.aside != null
    val column = if (both) sideLeadColumn(room, lead, aside) else null
    val enter = if (still) EnterTransition.None else fadeIn(tween(Motion.FADE, easing = Motion.Ease)) + expandHorizontally(tween(Motion.FADE, easing = Motion.Ease))
    val card = Modifier
        .padding(start = CARD_MARGIN.px, end = CARD_MARGIN.px, top = 24.px)
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.px))
        .background(colors.surface)
        .border(1.px, colors.line, RoundedCornerShape(24.px))
        .padding(horizontal = CARD_SIDE.px, vertical = CARD_AIR.px)
    val first: @Composable () -> Unit = {
        AnimatedVisibility(stats.lead != null, enter = enter, exit = ExitTransition.None) { stats.lead?.let { LeadReading(it, if (column == null) Modifier else Modifier.width((column + READINGS_GAP).px)) } }
    }
    val second: @Composable () -> Unit = {
        AnimatedVisibility(stats.aside != null, enter = enter, exit = ExitTransition.None) { stats.aside?.let { AsideReading(it) } }
    }
    if (both && column == null) Column(card, verticalArrangement = Arrangement.spacedBy(16.px)) { first(); second() }
    else Row(card) { first(); second() }
}

@Composable
private fun LeadReading(lead: SideLead, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(CAPTION_GAP.px)) {
        Row(horizontalArrangement = Arrangement.spacedBy(AMOUNT_GAP.px)) {
            lead.amount.forEach { amount ->
                Row(horizontalArrangement = Arrangement.spacedBy(UNIT_GAP.px)) {
                    BasicText(amount.number, style = numberStyle(), maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                    BasicText(amount.unit, style = numberStyle(quiet = true), maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                }
            }
        }
        BasicText(lead.caption, style = captionStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AsideReading(aside: SideAside) {
    Column(verticalArrangement = Arrangement.spacedBy(CAPTION_GAP.px)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MARK_GAP.px)) {
            if (aside.score) ScoreMark(SCORE_MARK)
            BasicText(aside.text, style = numberStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicText(aside.caption, style = captionStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The dot and the texts of [line] (`.a-pc`): 21 px, the text in the second text color, its label in the third, as a line without a dot is. */
@Composable
private fun StatusLine(line: SideLine) {
    val colors = LocalDelosColors.current
    val style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx)
    val state = line.state
    if (state == null) {
        BasicText(line.text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
        SidePcDot(state)
        BasicText(line.text, Modifier.weight(1f, fill = false), style = style.copy(color = colors.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.label != null) {
            BasicText("·", style = style, maxLines = 1) // l10n-ignore
            BasicText(line.label, style = style, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * The 12 px dot of a PC's state: green with its glow while online, the main color with a slow pulse while it streams, the second accent
 * blinking while it connects, a ring while it sleeps, grey while offline. Reduced motion: no pulse, no blink.
 */
@Composable
private fun SidePcDot(state: SidePcState) {
    val colors = LocalDelosColors.current
    val moving = com.limelight.shell.ui.LocalAmbientMotion.current && (state == SidePcState.STREAMING || state == SidePcState.CONNECTING)
    val beat = if (moving) {
        val half = if (state == SidePcState.STREAMING) 800 else 500
        androidx.compose.runtime.key(half) { rememberEffectLoop(0f, 1f, infiniteRepeatable(tween(half, easing = EASE_IN_OUT), RepeatMode.Reverse)) }
    } else null
    val ring = 2.px
    Box(
        Modifier.size(12.px).drawBehind {
            val b = beat?.value ?: 0f
            val r = size.minDimension / 2
            when (state) {
                SidePcState.ONLINE -> {
                    dotGlow(colors.status.online, r, r * 5f / 6f)
                    drawCircle(colors.status.online, r)
                }
                SidePcState.STREAMING -> {
                    // 1 → 0.8 in size, the glow 6 → 1 px
                    val scaled = r * (1f - .2f * b)
                    dotGlow(colors.accent, scaled, r * (1f - 5f / 6f * b))
                    drawCircle(colors.accent, scaled)
                }
                SidePcState.CONNECTING -> drawCircle(colors.accent2.copy(alpha = 1f - .75f * b), r)
                SidePcState.ASLEEP -> drawCircle(colors.text3, r - ring.toPx() / 2, style = Stroke(ring.toPx()))
                SidePcState.OFFLINE -> drawCircle(colors.text3, r)
            }
        },
    )
}

private val EASE_IN_OUT = CubicBezierEasing(.42f, 0f, .58f, 1f)

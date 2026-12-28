package com.limelight.shell.xbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.limelight.R
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudReset
import com.limelight.xbox.CloudTime

/** The large glass of the page's two surfaces: the player's strip and the box. */
@Composable
internal fun Modifier.cloudPanel(): Modifier {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(34.px)
    return glassPanel(colors.surface3, shape).border(1.px, colors.line, shape)
}

/**
 * Who plays, on which plan and how much time is left. What the service did not give is not there. It takes no focus: A would have nothing to do
 * on it, and one press up from the games leads to the bar's buttons.
 */
@Composable
internal fun CloudPlayerStrip(player: XboxPlayer, library: CloudLibrary, playable: Int, layout: XboxCloudLayout, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val small = layout.compact || layout.flat
    val pad = (if (small) 18 else 20).px
    Row(modifier.width(layout.width.px).height(layout.stripHeight.px).cloudPanel().padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically) {
        val disc = if (small) 60f else 72f
        Part(small, first = true, player.gamertag ?: stringResource(R.string.xbox_account), {
            player.gamerscore?.let { ScoreLine(it, small) }
        }) { PlayerPicture(player, disc) }
        val plan = library.plan ?: stringResource(R.string.xbox_game_pass)
        Part(small, first = false, if (layout.narrow) plan.removePrefix("Game Pass ") else plan, { // l10n-ignore
            PartNote(pluralStringResource(if (layout.narrow) R.plurals.xbox_cloud_games else R.plurals.xbox_cloud_playable, playable, groupedNumber(playable)), small)
        }) { Disc(Symbols.PLAN, disc) }
        library.time?.let { time ->
            val low = !time.unlimited && time.leftMinutes < LOW_MINUTES
            val title = when {
                time.unlimited -> stringResource(if (layout.narrow) R.string.xbox_cloud_hours_free_short else R.string.xbox_cloud_hours_free)
                time.leftMinutes <= 0 -> stringResource(R.string.xbox_cloud_hours_none)
                layout.narrow -> xboxTime(time.leftMinutes)
                else -> stringResource(R.string.xbox_cloud_hours_left, xboxTime(time.leftMinutes))
            }
            Part(small, first = false, title, { renewal(time, layout.narrow)?.let { PartNote(stringResource(it), small) } }, if (low) StatusColors.warnText(colors.dark) else colors.text) {
                if (time.unlimited) Disc(Symbols.CLOUD, disc) else TimeRing(time, disc, low)
            }
        }
    }
}

/** How often the hours are full again, never a day: the service names none. Null when it does not say how often either. */
internal fun renewal(time: CloudTime, narrow: Boolean): Int? = if (time.unlimited) R.string.xbox_cloud_hours_month else when (time.resets) {
    CloudReset.DAILY -> R.string.xbox_cloud_hours_renew_day
    CloudReset.WEEKLY -> R.string.xbox_cloud_hours_renew_week
    CloudReset.MONTHLY -> if (narrow) R.string.xbox_cloud_hours_renew_short else R.string.xbox_cloud_hours_renew
    null -> null
}

@Composable
private fun RowScope.Part(small: Boolean, first: Boolean, title: String, note: @Composable () -> Unit, color: androidx.compose.ui.graphics.Color = LocalDelosColors.current.text, mark: @Composable () -> Unit) {
    val colors = LocalDelosColors.current
    val air = (if (small) 18 else 28).px
    if (!first) Box(Modifier.padding(horizontal = air).width(1.5f.px).height(52.px).background(colors.text.copy(alpha = .15f)))
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((if (small) 14 else 20).px)) {
        mark()
        Column(verticalArrangement = Arrangement.spacedBy(4.px)) {
            BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = (if (small) 25 else 28).tpx, fontFeatureSettings = "tnum"))
            note()
        }
    }
}

@Composable
private fun PartNote(text: String, small: Boolean) = BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis,
    style = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontSize = (if (small) 22 else 24).tpx, fontFeatureSettings = "tnum"))

@Composable
private fun ScoreLine(score: Int, small: Boolean) {
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
        Box(Modifier.size(26.px).clip(CircleShape).background(colors.text2), contentAlignment = Alignment.Center) {
            BasicText("G", style = TextStyle(color = colors.bg, fontFamily = Figtree, fontWeight = FontWeight.ExtraBold, fontSize = 17.tpx)) // l10n-ignore
        }
        PartNote(groupedNumber(score), small)
    }
}

@Composable
private fun Disc(icon: String, side: Float) {
    val colors = LocalDelosColors.current
    Box(Modifier.size(side.px).clip(CircleShape).background(colors.fill.copy(alpha = if (colors.dark) .34f else .14f)), contentAlignment = Alignment.Center) {
        Symbol(icon, (side / 2f).tpx, colors.accentText, filled = true)
    }
}

/** How much of the month's hours is left, as a ring. */
@Composable
private fun TimeRing(time: CloudTime, side: Float, low: Boolean) {
    val colors = LocalDelosColors.current
    val warn = StatusColors.warnText(colors.dark)
    Canvas(Modifier.size(side.px)) {
        val width = size.width * .1f
        val box = Size(size.width - width, size.height - width)
        val at = Offset(width / 2, width / 2)
        drawArc(if (low) warn.copy(alpha = .4f) else colors.text.copy(alpha = .16f), 0f, 360f, false, at, box, style = Stroke(width))
        val share = time.totalMinutes?.takeIf { it > 0 }?.let { (time.leftMinutes.toFloat() / it).coerceIn(0f, 1f) } ?: return@Canvas
        if (share > 0f) drawArc(if (low) warn else colors.accent, -90f, 360f * share, false, at, box, style = Stroke(width, cap = StrokeCap.Round))
    }
}

/** The games played last ("Continue playing"): a row that scrolls in its box, the focused card at its start. */
@Composable
internal fun CloudRecentBox(layout: XboxCloudLayout, row: LazyListState, count: Int, modifier: Modifier, card: @Composable (Int) -> Unit) {
    val colors = LocalDelosColors.current
    Box(modifier.width(layout.width.px).height(layout.boxHeight.px).cloudPanel()) {
        Box(Modifier.offset(layout.boxPad.px, layout.boxTitleY.px).height(layout.boxTitleHeight.px), contentAlignment = Alignment.CenterStart) {
            BasicText(stringResource(R.string.xbox_cloud_continue), maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (layout.compact || layout.flat) 26 else 30).tpx))
        }
        LazyRow(state = row,
            modifier = Modifier.offset(y = (layout.cardY - ROOM).px).fillMaxWidth().height((layout.cardHeight + 2 * ROOM).px)
                .cloudRowFade(LocalStage.current, row, layout.cardWidth * .5f).smoothWheelScrolling(row, vertical = false),
            contentPadding = PaddingValues(horizontal = layout.boxPad.px, vertical = ROOM.px),
            horizontalArrangement = Arrangement.spacedBy(XboxCloudLayout.CARD_GAP.px)) {
            itemsIndexed(List(count) { it }) { i, _ -> card(i) }
        }
    }
}

/** The row's ends fade while cards continue behind them; the end where the half card looks out over [end] stage px. */
@Composable
private fun Modifier.cloudRowFade(stage: StageMetrics, row: LazyListState, end: Float): Modifier {
    val shows = row.edgeShows()
    return fadeMask(stage, vertical = false, startClear = 0f, startSolid = AnchorRow.START_SOLID, endSolid = end, endClear = 0f, startShow = shows.start, endShow = shows.end)
}

/** One of the bar's round buttons or pills at the tabs' end. [on]: it is switched on; [count]: a number at its corner. */
@Composable
internal fun CloudTool(icon: String, label: String, on: Boolean, modifier: Modifier, words: Boolean = false, count: Int = 0, onFocused: () -> Unit, cue: Cue = Cue.SELECT, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    Box(modifier.focusEffects(onClick, 999f, focusScale = FocusSpacing.PILL.scale, ring = RING, glow = FocusGlow(8f, 26f, -8f), clickCue = cue, onFocusChange = { if (it) onFocused() })) {
        Row(Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface, RoundedCornerShape(999f)).border(1.px, colors.pillLine, CircleShape)
            .height(60.px).then(if (words) Modifier.padding(horizontal = 24.px) else Modifier.width(60.px)).semantics { contentDescription = label },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px, Alignment.CenterHorizontally)) {
            Symbol(icon, 30.tpx, if (on) colors.accentText else colors.text, filled = on && !words)
            if (words) BasicText(label, maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
        }
        if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(6.px, (-6).px).size(30.px).clip(CircleShape).background(colors.fill), contentAlignment = Alignment.Center) {
            BasicText("$count", style = TextStyle(color = colors.onFill, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 20.tpx))
        }
    }
}

/** The cards' room inside the row for the focus: growth, ring and glow. */
private const val ROOM = 30f

/** Under an hour of play is little. */
internal const val LOW_MINUTES = 60

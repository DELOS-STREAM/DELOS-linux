package com.limelight.shell.xbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import com.limelight.R
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudReset
import com.limelight.xbox.CloudTime
import com.limelight.xbox.XboxPlanPicture
import kotlin.math.max

/**
 * Who plays, on which plan and how much time is left. What the service did not give is not there. It takes no focus: A would have nothing to do
 * on it.
 */
@Composable
internal fun CloudPlayerStrip(player: XboxPlayer, library: CloudLibrary, playable: Int, layout: XboxCloudLayout, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val small = layout.compact || layout.flat
    Row(modifier.width(layout.width.px).height(layout.stripHeight.px), horizontalArrangement = Arrangement.spacedBy((if (layout.columns % 3 == 0) layout.gapX else if (small) 24f else 40f).px), verticalAlignment = Alignment.CenterVertically) {
        val disc = layout.stripDisc
        Part(small, player.title ?: stringResource(R.string.xbox_account), { TagLine(player.tag, player.gamerscore, small) }) { PlayerPicture(player, disc) }
        val plan = library.plan ?: stringResource(R.string.xbox_game_pass)
        val games = pluralStringResource(R.plurals.xbox_cloud_games, playable, groupedNumber(playable))
        val toPlay = pluralStringResource(R.plurals.xbox_cloud_playable, playable, groupedNumber(playable))
        // The best picture the plan gives from the cloud; the player's own console has nothing to do with it
        val picture = XboxPlanPicture.of(library.plan)?.let { stringResource(R.string.xbox_cloud_up_to, "${it.lines}p") } // l10n-ignore
        Part(small, if (layout.narrow) plan.removePrefix("Game Pass ") else plan, { // l10n-ignore
            FittingNote(listOfNotNull(picture?.let { "$toPlay · $it" }, picture?.let { "$games · $it" }, toPlay, games), small)
        }) { Disc(Symbols.PLAN, disc) }
        library.time?.let { time ->
            val low = !time.unlimited && time.leftMinutes < LOW_MINUTES
            val title = when {
                time.unlimited -> stringResource(if (layout.narrow) R.string.xbox_cloud_hours_free_short else R.string.xbox_cloud_hours_free)
                // "0 min" in the warning's colour: the words have no room there
                layout.narrow -> xboxTime(time.leftMinutes)
                time.leftMinutes <= 0 -> stringResource(R.string.xbox_cloud_hours_none)
                else -> stringResource(R.string.xbox_cloud_hours_left, xboxTime(time.leftMinutes))
            }
            Part(small, title, { renewal(time, layout.narrow)?.let { PartNote(stringResource(it), small) } }, if (low) StatusColors.warnText(colors.dark) else colors.text) {
                if (time.unlimited) Disc(Symbols.CLOUD, disc) else TimeRing(time, disc, low)
            }
        }
    }
}

/** How often the hours are full again, never a day: the service names none. Null when it does not say how often either. */
internal fun renewal(time: CloudTime, narrow: Boolean): Int? = if (time.unlimited) R.string.xbox_cloud_hours_month else when (time.resets) {
    CloudReset.DAILY -> if (narrow) R.string.xbox_cloud_hours_renew_day_short else R.string.xbox_cloud_hours_renew_day
    CloudReset.WEEKLY -> if (narrow) R.string.xbox_cloud_hours_renew_week_short else R.string.xbox_cloud_hours_renew_week
    CloudReset.MONTHLY -> if (narrow) R.string.xbox_cloud_hours_renew_short else R.string.xbox_cloud_hours_renew
    null -> null
}

@Composable
private fun RowScope.Part(small: Boolean, title: String, note: @Composable () -> Unit, color: androidx.compose.ui.graphics.Color = LocalDelosColors.current.text, mark: @Composable () -> Unit) {
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((if (small) 14 else 20).px)) {
        mark()
        Column(verticalArrangement = Arrangement.spacedBy(4.px)) {
            BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = (if (small) 25 else 28).tpx, fontFeatureSettings = "tnum"))
            note()
        }
    }
}

@Composable
private fun PartNote(text: String, small: Boolean) = BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = noteStyle(small))

@Composable
private fun noteStyle(small: Boolean) = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontSize = (if (small) 22 else 24).tpx, fontFeatureSettings = "tnum")

/** The longest of [lines] that fits whole; a line is never cut while a shorter one says enough. */
@Composable
private fun FittingNote(lines: List<String>, small: Boolean) = BoxWithConstraints {
    val measurer = rememberTextMeasurer()
    val style = noteStyle(small)
    val room = constraints.maxWidth
    PartNote(remember(lines, style, room) { lines.firstOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room } ?: lines.last() }, small)
}

/** The gamertag under the real name, and the Gamerscore where the line has room for it whole. */
@Composable
private fun TagLine(tag: String?, score: Int?, small: Boolean) = BoxWithConstraints {
    val measurer = rememberTextMeasurer()
    val style = noteStyle(small)
    val room = constraints.maxWidth / stageUnit()
    val shown = score?.let { groupedNumber(it) }
    val fits = remember(tag, shown, style, room) {
        fun wide(text: String?) = text?.let { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width / (constraints.maxWidth / room) } ?: 0f
        tag == null || wide(tag) + TAG_GAP + MARK + MARK_GAP + wide(shown) <= room
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MARK_GAP.px)) {
        if (tag != null) PartNote(tag, small)
        if (shown != null && fits) {
            if (tag != null) Spacer(Modifier.width((TAG_GAP - 2 * MARK_GAP).px))
            ScoreMark(MARK)
            PartNote(shown, small)
        }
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
internal fun TimeRing(time: CloudTime, side: Float, low: Boolean, track: Float = .16f) {
    val colors = LocalDelosColors.current
    val warn = StatusColors.warnText(colors.dark)
    Canvas(Modifier.size(side.px)) {
        val width = size.width * .1f
        val box = Size(size.width - width, size.height - width)
        val at = Offset(width / 2, width / 2)
        drawArc(if (low) warn.copy(alpha = .4f) else colors.text.copy(alpha = track), 0f, 360f, false, at, box, style = Stroke(width))
        val share = time.totalMinutes?.takeIf { it > 0 }?.let { (time.leftMinutes.toFloat() / it).coerceIn(0f, 1f) } ?: return@Canvas
        if (share > 0f) drawArc(if (low) warn else colors.accent, -90f, 360f * share, false, at, box, style = Stroke(width, cap = StrokeCap.Round))
    }
}

/** The games played last ("Continue playing"), straight on the page: the title, and a row that runs on to the screen's edges, the focused card at its start. [gone]: how much of its top has passed the content's, stage px. */
@Composable
internal fun CloudRecentRow(layout: XboxCloudLayout, row: LazyListState, ids: List<String>, modifier: Modifier, gone: () -> Float, card: @Composable (Int) -> Unit) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    Box(modifier.fillMaxWidth().height(layout.rowHeight.px).leavingUnder(stageUnit(), gone)) {
        Box(Modifier.offset(x = layout.left.px).height(layout.titleHeight.px), contentAlignment = Alignment.CenterStart) {
            BasicText(stringResource(R.string.xbox_cloud_continue), maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (layout.compact || layout.flat) 26 else 30).tpx))
        }
        val after = stage.stageWidth - layout.left - layout.width
        val shows = row.edgeShows()
        LazyRow(state = row,
            // Larger than its place by the focus' room above and under the cards
            modifier = Modifier.offset(y = (layout.cardY - ROOM).px).fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height((layout.cardHeight + 2 * ROOM).px)
                // The first card stands clear of the start's fade; the half one at the end lies in its
                .fadeMask(stage, vertical = false, startClear = 0f, startSolid = layout.left - XboxCloudLayout.CARD.reach(layout.cardWidth), endSolid = after + layout.cardWidth * .5f, endClear = 0f,
                    startShow = shows.start, endShow = shows.end)
                .smoothWheelScrolling(row, vertical = false),
            contentPadding = PaddingValues(start = layout.left.px, end = after.px, top = ROOM.px, bottom = ROOM.px),
            horizontalArrangement = Arrangement.spacedBy(layout.cardGap.px)) {
            // By game: a check that puts another one in front takes no card from under the thumb
            itemsIndexed(ids, key = { _, id -> id }) { i, _ -> card(i) }
        }
    }
}

/** One of the bar's round buttons or pills at the tabs' end. [on]: it is switched on; [count]: a number at its corner; [switch]: read out as one. */
@Composable
internal fun CloudTool(icon: String, label: String, on: Boolean, modifier: Modifier, words: Boolean = false, count: Int = 0, switch: Boolean = false, onFocused: () -> Unit, cue: Cue = Cue.SELECT, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    Box(modifier.focusEffects(onClick, 999f, focusScale = FocusSpacing.PILL.scale, ring = RING, glow = FocusGlow(8f, 26f, -8f), clickCue = cue, onFocusChange = { if (it) onFocused() })) {
        Row(Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface, RoundedCornerShape(999f)).border(1.px, colors.pillLine, CircleShape)
            .height(60.px).then(if (words) Modifier.padding(horizontal = 24.px) else Modifier.width(60.px)).semantics {
                contentDescription = if (count > 0) "$label, $count" else label
                if (switch) toggleableState = ToggleableState(on)
            },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px, Alignment.CenterHorizontally)) {
            Symbol(icon, 30.tpx, if (on) colors.accentText else colors.text, filled = on && !words)
            if (words) BasicText(label, maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
        }
        if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(6.px, (-6).px).size(30.px).clip(CircleShape).background(colors.fill), contentAlignment = Alignment.Center) {
            BasicText("$count", style = TextStyle(color = colors.onFill, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 20.tpx))
        }
    }
}

/** What has passed the content's top ([gone] stage px of this element) is not drawn; it goes within [LEAVES] above that line, in the header's air. */
private fun Modifier.leavingUnder(k: Float, gone: () -> Float): Modifier = drawWithContent {
    val line = gone() * k
    if (line <= 0f) return@drawWithContent drawContent()
    // The focus reaches over the element's own bounds
    val out = ROOM * k
    val from = line - LEAVES * k
    if (from >= size.height + out) return@drawWithContent
    val content = this
    clipRect(-out, line, size.width + out, max(line, size.height + out)) { content.drawContent() }
    val strip = Rect(0f, from, size.width, line)
    drawContext.canvas.saveLayer(strip, Paint())
    clipRect(strip.left, strip.top, strip.right, strip.bottom) { content.drawContent() }
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = from, endY = line), strip.topLeft, strip.size, blendMode = BlendMode.DstIn)
    drawContext.canvas.restore()
}

private const val LEAVES = 24f

/** The cards' room inside the row for the focus: growth, ring and glow. */
private const val ROOM = 30f

/** The Gamerscore's mark, the room after it and the room before it. */
private const val MARK = 26f
private const val MARK_GAP = 8f
private const val TAG_GAP = 18f

/** Under an hour of play is little. */
internal const val LOW_MINUTES = 60

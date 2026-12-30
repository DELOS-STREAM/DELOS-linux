package com.limelight.shell.xbox

import com.limelight.shell.ui.fixedTpx
import androidx.compose.ui.text.drawText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Ease
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.StartPlan
import com.limelight.shell.ui.*
import java.text.NumberFormat
import kotlin.math.roundToInt

/** A whole number with the app language's own grouping: 48 250. */
@Composable
internal fun groupedNumber(value: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(value, locale) { NumberFormat.getIntegerInstance(locale).format(value) }
}

/** "11 h 20 min". */
@Composable
internal fun xboxTime(minutes: Int): String = if (minutes < 60) stringResource(R.string.xbox_time_minutes, minutes) else stringResource(R.string.xbox_time, minutes / 60, minutes % 60)

/** How large the account's readings are: their figure, their mark and the gaps. */
private enum class FigureSize(val text: Float, val mark: Float, val icon: Float, val gap: Float, val before: Float, val between: Float) {
    FULL(40f, 36f, 38f, 14f, 72f, 64f),
    TIGHT(30f, 30f, 32f, 10f, 42f, 28f),
    /** One small line each, one under the other, without captions: where the figures do not fit beside the name. */
    LINES(22f, 26f, 26f, 8f, 42f, 0f),
}

private enum class AccountSlot { CIRCLE, FULL, TIGHT, LINES }

/** A stage narrower than this starts with [FigureSize.TIGHT]. */
private const val TIGHT_STAGE = 1200f

/** From the circle to a reading at its side, under-label layouts. */
private const val SIDE_AIR = 72f

/**
 * The player on the XBOX side's cloud half (owner, 2026-12-28; prototype `build/xbox-row-proto`): his picture is the circle, exactly where a
 * single console would stand, with the shared focus of a circle ([modifier]: its focus targets). With Game Pass his Gamerscore and the
 * month's hours stand at its sides, or after the name where the labels stand beside the circles. Without it, or while that is not known, the
 * name with its Gamerscore and two plain lines say so. Only what the service gave is shown. As high as every row of [plan] ([XboxRow]).
 */
@Composable
internal fun XboxAccountCircle(plan: StartPlan, player: XboxPlayer, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit) {
    val stage = LocalStage.current
    val fit = plan.fit
    val c = CircleRowLayout
    val name = player.title ?: stringResource(R.string.xbox_account)
    val active = player.pass == XboxPass.ACTIVE
    val start = c.logoStart(stage.safe.left, fit.side)
    val room = stage.stageWidth - start - StatusBarLayout.edge(stage.safe.right)
    // The readings enter together, in the place after the circle's, which is taken when the circle is composed
    val stagger = LocalEntranceStagger.current
    val place = remember { lazy(LazyThreadSafetyMode.NONE) { stagger.take() } }
    GlideRingHost(FocusRing(c.LOOK.band, c.LOOK.outset), corner = 999f, focusScale = c.LOOK.scale) {
        SubcomposeLayout(XboxRow.place(plan)) { constraints ->
            val k = stage.dpPerPx * density
            val row = XboxRow.of(this, stage, plan)
            val circle = subcompose(AccountSlot.CIRCLE) {
                CircleItem(Symbols.PERSON, name, onClick, modifier, big = true, width = plan.item, scale = plan.scale, beside = fit.beside, onFocused = onFocused,
                    face = { PlayerPicture(player, fit.side) },
                    text = { lit -> AccountText(name, player, fit.beside, if (fit.beside) room - fit.side - c.labelGap(fit.side) else room, lit) })
            }.single().measure(Constraints(maxWidth = constraints.maxWidth))
            fun readings(size: FigureSize, slot: AccountSlot) = subcompose(slot) { if (active) Readings(player, size, fit.beside, place.value) }.map { it.measure(Constraints()) }
            val sizes = if (stage.stageWidth < TIGHT_STAGE) listOf(FigureSize.TIGHT, FigureSize.LINES) else FigureSize.entries.toList()
            var size = sizes.last()
            var parts = emptyList<androidx.compose.ui.layout.Placeable>()
            // The largest that fits: at the circle's sides, or in one line with it
            for (s in sizes) {
                size = s
                parts = readings(s, AccountSlot.valueOf(s.name))
                val fits = if (fit.beside) (circle.width + parts.sumOf { it.width }) / k + s.before + s.between * (parts.size - 1) <= room
                    else (parts.maxOfOrNull { it.width } ?: 0) / k <= stage.stageWidth / 2f - fit.side / 2f - SIDE_AIR - StatusBarLayout.edge(maxOf(stage.safe.left, stage.safe.right))
                if (fits) break
            }
            fun px(stagePx: Float) = (stagePx * k).roundToInt()
            layout(constraints.maxWidth, row.height) {
                if (!fit.beside) {
                    circle.place((constraints.maxWidth - circle.width) / 2, row.top)
                    // The Gamerscore ends before the circle, the hours begin after it: each keeps its side when the other is not known
                    val out = px(fit.side / 2f + SIDE_AIR)
                    val middle = constraints.maxWidth / 2
                    val scoreFirst = player.gamerscore != null
                    parts.forEachIndexed { i, part ->
                        part.place(if (i == 0 && scoreFirst) middle - out - part.width else middle + out, row.top + (px(fit.side) - part.height) / 2)
                    }
                    return@layout
                }
                val stacked = size == FigureSize.LINES
                val wide = if (parts.isEmpty()) 0 else px(size.before) + if (stacked) parts.maxOf { it.width } else parts.sumOf { it.width } + px(size.between) * (parts.size - 1)
                var x = maxOf(px(start), (constraints.maxWidth - circle.width - wide) / 2)
                circle.place(x, (row.height - circle.height) / 2)
                x += circle.width + px(size.before)
                var y = (row.height - parts.sumOf { it.height }) / 2
                parts.forEach { part ->
                    if (stacked) {
                        part.place(x, y)
                        y += part.height
                    } else {
                        part.place(x, (row.height - part.height) / 2)
                        x += part.width + px(size.between)
                    }
                }
            }
        }
    }
}

/** The real name with the gamertag under it, or the gamertag alone (owner, 2026-12-29), and the plan, or, without a known Game Pass, with the Gamerscore after it and the two lines that say what is known. */
@Composable
private fun AccountText(name: String, player: XboxPlayer, beside: Boolean, width: Float, lit: () -> Float) {
    val colors = LocalDelosColors.current
    val align = if (beside) TextAlign.Start else TextAlign.Center
    val title = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = (if (beside) 28 else 26).tpx, textAlign = align)
    val line = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = (if (beside) 22 else 20).tpx, textAlign = align)
    // The name is a circle's label: quiet until the circle has the focus
    val label = Modifier.graphicsLayer { alpha = CircleRowLayout.labelStrength(lit()) }
    val side = if (beside) Alignment.Start else Alignment.CenterHorizontally
    Column(Modifier.widthIn(max = width.px), horizontalAlignment = side, verticalArrangement = Arrangement.spacedBy(8.px)) {
        if (player.pass == XboxPass.ACTIVE) {
            BasicText(name, label.widthIn(max = CircleRowLayout.LABEL_MAX.px), style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Never cut: beside the circles the readings make room for it, under it both sides are free
            Column(horizontalAlignment = side) {
                player.tag?.let { BasicText(it, style = line, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                BasicText(player.plan ?: stringResource(player.pass.title), style = line)
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(name, Modifier.weight(1f, fill = false).then(label), style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // One that comes later opens its room beside the name; one that is there from the start just stands there
            AnimatedVisibility(player.gamerscore != null, enter = fadeIn(tween(Motion.FADE, easing = Ease)) + expandHorizontally(tween(Motion.FADE, easing = EaseOut), expandFrom = Alignment.Start), exit = ExitTransition.None) {
                Box(Modifier.padding(start = 18.px)) { player.gamerscore?.let { Figure(groupedNumber(it), FigureSize.LINES) { size -> ScoreMark(size) } } }
            }
        }
        Column(horizontalAlignment = side) {
            // Under a real name the gamertag shares the line, so the row stays as high
            Row {
                player.tag?.let { BasicText("$it · ", Modifier.weight(1f, fill = false), style = line, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                BasicText(stringResource(player.pass.title), style = line.copy(color = colors.text, fontWeight = FontWeight.SemiBold))
            }
            BasicText(stringResource(player.pass.note), style = line)
        }
    }
}

/** The Gamerscore and the hours, each its own part, only those the service gave; both enter at [place]. */
@Composable
private fun Readings(player: XboxPlayer, size: FigureSize, beside: Boolean, place: Int) {
    val accent = LocalDelosColors.current.accentText
    player.gamerscore?.let { Reading(groupedNumber(it), "Gamerscore", size, if (beside) Alignment.CenterHorizontally else Alignment.End, Modifier.staggerEntrance(place)) { mark -> ScoreMark(mark) } } // l10n-ignore
    player.playtime?.let { Reading(xboxTime(it.left), stringResource(R.string.xbox_settings_hours), size, if (beside) Alignment.CenterHorizontally else Alignment.Start, Modifier.staggerEntrance(place)) { Symbol(Symbols.TIMER, size.icon.tpx, accent, filled = true) } }
}

@Composable
private fun Reading(text: String, caption: String, size: FigureSize, align: Alignment.Horizontal, modifier: Modifier, mark: @Composable (Float) -> Unit) {
    if (size == FigureSize.LINES) return Figure(text, size, modifier, mark)
    val colors = LocalDelosColors.current
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(8.px)) {
        Figure(text, size, mark = mark)
        BasicText(caption, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx, lineHeight = 1.2.em), maxLines = 1, softWrap = false)
    }
}

/** A reading's figure after its [mark]: large in the title's face, a small line's in the text's. */
@Composable
private fun Figure(text: String, size: FigureSize, modifier: Modifier = Modifier, mark: @Composable (Float) -> Unit) {
    val colors = LocalDelosColors.current
    val small = size == FigureSize.LINES
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(size.gap.px)) {
        mark(size.mark)
        BasicText(text, style = TextStyle(color = colors.text, fontFamily = if (small) Figtree else Unbounded, fontWeight = FontWeight.SemiBold, fontSize = size.text.tpx, lineHeight = 1.2.em,
            letterSpacing = (if (small) 0f else -.02f).em, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
    }
}

/** Gamerscore's mark: a "G" on a small disc [size] across, which grows with the text. The letter keeps its share of the disc, also under the smallest text size, and stands in its middle by its ink. */
@Composable
internal fun ScoreMark(size: Float) {
    val colors = LocalDelosColors.current
    val disc = LocalStage.current.textPx(size)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = TextStyle(color = colors.onAccent, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (disc * MARK_LETTER).fixedTpx)
    val letter = androidx.compose.runtime.remember(measurer, style) { measurer.measure("G", style) } // l10n-ignore
    Box(Modifier.size(disc.px).drawBehind {
        drawCircle(colors.accent)
        val em = this.size.width * MARK_LETTER
        // The ink of the bold G in Unbounded, in ems: 0.038 to 0.91 across, -0.016 to 0.766 over the baseline
        drawText(letter, topLeft = Offset(center.x - em * .474f, center.y + em * .375f - letter.firstBaseline))
    })
}

/** The letter's size as a share of the disc: its ink is a little over half as high. */
private const val MARK_LETTER = .68f

/** The player's picture, or a person's outline where the account has none, in a circle [side] px across; what comes later fades over what was there. */
@Composable
internal fun PlayerPicture(player: XboxPlayer?, side: Float) {
    val colors = LocalDelosColors.current
    Box(Modifier.size(side.px).clip(CircleShape).background(colors.fill.copy(alpha = .4f)), contentAlignment = Alignment.Center) {
        Crossfade(player?.picture, animationSpec = tween(Motion.FADE, easing = Ease), label = "player") { picture ->
            Box(Modifier.size(side.px), contentAlignment = Alignment.Center) {
                if (picture == null) Symbol(Symbols.PERSON, (side / 2f).tpx, colors.accentText, filled = true)
                else Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
        }
    }
}

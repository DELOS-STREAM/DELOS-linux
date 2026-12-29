package com.limelight.shell.xbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.StreamMenuLayout
import com.limelight.shell.drawHeadShade
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudReset
import com.limelight.xbox.CloudTime
import com.limelight.xbox.XboxHours
import kotlinx.coroutines.delay

/** The library's ring in the stream menu, its smaller size, and what stands beside it. Stage px. */
internal object StreamHoursLayout {
    const val RING = 60f
    const val BESIDE = 14f
    const val TITLE = 25f
    const val NOTE = 22f
    const val BETWEEN = 2f
    /** As the name's own gap to the hints. */
    const val OVER_NAME = StreamMenuLayout.HEAD_GAP
    /** The shade behind it: how far past it at the sides and above and below, and how much of the head's strength. */
    const val SHADE_X = 320f
    const val SHADE_Y = 220f
    const val SHADE = 1f
}

/** What the plan's hours are left for: this month, or how soon they are full again; null when the service does not say. */
internal fun streamHoursNote(time: CloudTime): Int? = if (time.resets == CloudReset.MONTHLY) R.string.xbox_cloud_hours_month else renewal(time, narrow = false)

/**
 * The plan's hours over the game's name in the menu of a cloud stream (owner, 2026-12-29, variant 3): the ring of the library's head with the time
 * beside it, down to the minute while the menu is open. Opening the menu asks Microsoft ([XboxHours.look]). Hours that are not known and a plan
 * without a limit show nothing. [shadow]: the menu's own under its texts.
 */
@Composable
internal fun StreamHours(hours: XboxHours, shadow: Shadow) {
    val time by produceState(hours.minutes(), hours) {
        hours.look()
        while (true) {
            // An answer comes when it comes
            delay((hours.untilNextMinute ?: ANSWER_MS).coerceAtMost(ANSWER_MS))
            value = hours.minutes()
        }
    }
    val last = remember { arrayOf(time) }
    if (time != null) last[0] = time
    AnimatedVisibility(time != null, enter = fadeIn(tween(Motion.FADE, easing = Motion.Ease)), exit = fadeOut(tween(Motion.FADE, easing = Motion.Ease))) {
        last[0]?.let { HoursRow(it, shadow) }
    }
}

/** Without the seconds, so that only another minute draws anything. */
private fun XboxHours.minutes(): CloudTime? = time?.let { it.leaving(it.leftMinutes * 60) }

@Composable
private fun HoursRow(time: CloudTime, shadow: Shadow) {
    val colors = LocalDelosColors.current
    val low = time.leftMinutes < LOW_MINUTES
    fun style(size: Int, weight: FontWeight, line: Float) = TextStyle(fontFamily = Figtree, fontWeight = weight, lineHeight = (line / size).em, fontFeatureSettings = "tnum", shadow = shadow,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
    val k = stageUnit()
    // The head's own shade once more: up here the menu's gradient has not begun
    Row(Modifier.drawBehind { drawHeadShade(k, StreamHoursLayout.SHADE_X, StreamHoursLayout.SHADE_Y, StreamHoursLayout.SHADE) }.padding(bottom = StreamHoursLayout.OVER_NAME.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(StreamHoursLayout.BESIDE.px)) {
        TimeRing(time, StreamHoursLayout.RING, low, track = .22f)
        Column(verticalArrangement = Arrangement.spacedBy(StreamHoursLayout.BETWEEN.px)) {
            BasicText(if (time.leftMinutes <= 0) stringResource(R.string.xbox_cloud_hours_none) else stringResource(R.string.xbox_cloud_hours_left, xboxTime(time.leftMinutes)), maxLines = 1, softWrap = false,
                style = style(25, FontWeight.SemiBold, 30f).copy(color = if (low) StatusColors.warnText(colors.dark) else colors.text, fontSize = StreamHoursLayout.TITLE.tpx))
            streamHoursNote(time)?.let { BasicText(stringResource(it), maxLines = 1, softWrap = false, style = style(22, FontWeight.Normal, 28f).copy(color = colors.text2, fontSize = StreamHoursLayout.NOTE.tpx)) }
        }
    }
}

private const val ANSWER_MS = 1_000L

package com.limelight.shell.xbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudAccess
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudStep
import com.limelight.xbox.XboxFailure
import kotlin.math.cos
import kotlin.math.sin

private val CloudStep.label: Int get() = when (this) {
    CloudStep.TITLES -> R.string.xbox_cloud_step_titles
    CloudStep.NAMES -> R.string.xbox_cloud_step_names
    CloudStep.COVERS -> R.string.xbox_cloud_step_covers
}

/**
 * The very first opening: three real steps with their real counts round a ring, and what went wrong. Nothing here is a made-up progress: a step
 * without a count has none. Also what the page says when the account has nothing to play from the cloud.
 */
@Composable
internal fun XboxCloudOpening(library: CloudLibrary, onRetry: () -> Unit, onSignIn: () -> Unit, onBack: () -> Unit) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val res = textResources()
    val layout = remember(stage) { XboxCloudLayout(stage, false) }
    val opening = library.opening
    val signedOut = library.failure == XboxFailure.SIGNED_OUT
    val refused = library.access == CloudAccess.NO_PLAN || library.access == CloudAccess.NOT_IN_COUNTRY
    val failed = !refused && library.failure != null
    val empty = !refused && !failed && opening == null && library.access == CloudAccess.ALLOWED && library.checkedAt != null
    val first = remember { FocusRequester() }
    val choice = failed || refused || empty
    SideEffect {
        XboxCloudBar.note = null
        XboxCloudBar.hints = listOfNotNull(if (choice) Hint(Glyph.A, res.getString(R.string.shell_hint_select)) else null, Hint(Glyph.B, res.getString(R.string.shell_hint_back)))
    }
    if (choice) InitialFocus(first, library.access to failed)
    val step = opening?.step ?: CloudStep.TITLES
    val side = if (layout.flat) 250f else 330f
    Column(Modifier.fillMaxSize().contentAreaPadding(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((if (layout.flat) 12 else if (layout.narrow) 18 else 30).px, Alignment.CenterVertically)) {
        Orbit(library, side, if (signedOut) Symbols.ACCOUNT_CIRCLE else if (failed) (if (library.failure == XboxFailure.NO_NETWORK) Symbols.WIFI_OFF else Symbols.WARNING) else if (refused || empty) Symbols.PLAN else null)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.px)) {
            val title = when {
                library.access == CloudAccess.NO_PLAN -> stringResource(R.string.xbox_plan_none)
                library.access == CloudAccess.NOT_IN_COUNTRY -> stringResource(R.string.xbox_cloud_not_here)
                signedOut -> stringResource(R.string.xbox_problem_sign_in_title)
                failed -> stringResource(if (library.failure == XboxFailure.NO_NETWORK) R.string.xbox_cloud_failed else R.string.xbox_sign_in_failed_title)
                empty -> stringResource(R.string.xbox_cloud_no_games)
                else -> stringResource(step.label)
            }
            BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (layout.flat) 34 else 40).tpx, textAlign = TextAlign.Center))
            val note = when {
                library.access == CloudAccess.NO_PLAN -> stringResource(R.string.xbox_plan_none_note)
                library.access == CloudAccess.NOT_IN_COUNTRY -> stringResource(R.string.xbox_cloud_not_here_note)
                signedOut -> stringResource(R.string.xbox_problem_sign_in)
                failed -> stringResource(R.string.xbox_sign_in_failed)
                empty -> stringResource(R.string.xbox_cloud_no_games_note)
                step == CloudStep.TITLES -> stringResource(R.string.xbox_cloud_asking)
                else -> null
            }
            // Its line is kept, so the ring does not move from step to step
            Box(Modifier.padding(horizontal = 48.px), contentAlignment = Alignment.Center) {
                BasicText(note ?: " ", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, textAlign = TextAlign.Center))
            }
        }
        if (!refused && !empty && !signedOut) Steps(step, failed, layout.narrow)
        if (choice) FocusRow(FocusSpacing.PILL, 24f) {
            if (signedOut) PillButton(stringResource(R.string.xbox_problem_sign_in_action), Symbols.ACCOUNT_CIRCLE, onSignIn, Modifier.focusRequester(first), primary = true)
            else PillButton(stringResource(R.string.stream_result_try_again), Symbols.REFRESH, onRetry, Modifier.focusRequester(first), primary = true)
            PillButton(stringResource(R.string.shell_hint_back), Symbols.ARROW_BACK, onBack, clickCue = Cue.BACK)
        }
    }
}

/** The ring of the step's own count with the loader's moon on it, the count inside. [ended]: the icon of why it goes no further. */
@Composable
private fun Orbit(library: CloudLibrary, side: Float, ended: String?) {
    val colors = LocalDelosColors.current
    val opening = library.opening
    val total = opening?.total
    val target = if (opening != null && total != null && total > 0) (opening.done.toFloat() / total).coerceIn(0f, 1f) else 0f
    val share by animateFloatAsState(target, tween(if (LocalReducedMotion.current) 0 else Motion.FADE), label = "cloudShare")
    val k = stageUnit()
    val still = LocalReducedMotion.current || rememberTv()
    Box(Modifier.size(side.px), contentAlignment = Alignment.Center) {
        // Counted steps fill the ring; before the first count the ring turns
        // A TV and reduced motion turn nothing this large: their ring stands empty, the steps under it say what goes on
        if (total == null && ended == null && !still) Spinner(side, stroke = 6f) else Canvas(Modifier.fillMaxSize()) {
            val inset = 6f * k
            val box = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawArc(colors.text.copy(alpha = .14f), 0f, 360f, false, Offset(inset, inset), box, style = Stroke(6f * k))
            if (share > 0f) {
                drawArc(Brush.linearGradient(listOf(colors.fill, colors.accent), Offset(0f, size.height), Offset(size.width, 0f)), -90f, 360f * share, false, Offset(inset, inset), box, style = Stroke(6f * k, cap = StrokeCap.Round))
                val angle = (share * 2 - .5) * Math.PI
                val moon = Offset(center.x + (box.width / 2 * cos(angle)).toFloat(), center.y + (box.height / 2 * sin(angle)).toFloat())
                drawCircle(colors.accent.copy(alpha = .25f), 21f * k, moon)
                drawCircle(colors.accent, 12f * k, moon)
            }
        }
        Box(Modifier.size((side - 52f).px).clip(CircleShape).background(Brush.radialGradient(listOf(colors.fill.copy(alpha = .6f), colors.fill.copy(alpha = 0f))))
            .glass(GlassRole.BADGE, colors.surface2, androidx.compose.foundation.shape.RoundedCornerShape(999f)), contentAlignment = Alignment.Center) {
            if (ended != null || total == null) Symbol(ended ?: Symbols.CLOUD, 120.tpx, colors.accentText, filled = ended != Symbols.WIFI_OFF)
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(groupedNumber(opening.done), maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold,
                    fontSize = (if (opening.done >= 1000) side * .19f else side * .29f).tpx, fontFeatureSettings = "tnum"))
                BasicText(pluralStringResource(R.plurals.xbox_cloud_of, total, groupedNumber(total)), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 26.tpx))
            }
        }
    }
}

@Composable
private fun Steps(now: CloudStep, failed: Boolean, stacked: Boolean) {
    val colors = LocalDelosColors.current
    val steps: @Composable () -> Unit = {
        CloudStep.entries.forEach { step ->
            val done = step < now
            val on = step == now
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
                val ink = if (on) colors.onFill else if (done) colors.accentText else colors.text2
                Box(Modifier.size(42.px).clip(CircleShape).then(if (on) Modifier.background(colors.fill) else Modifier.border(2.px, if (done) colors.accent else colors.line, CircleShape)), contentAlignment = Alignment.Center) {
                    if (done || on && failed) Symbol(if (done) Symbols.CHECK else Symbols.CLOSE, 26.tpx, ink)
                    else BasicText("${step.ordinal + 1}", style = TextStyle(color = ink, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 22.tpx))
                }
                BasicText(stringResource(step.label), maxLines = 1, style = TextStyle(color = if (on) colors.text else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 24.tpx))
            }
        }
    }
    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(12.px)) { steps() } else Row(horizontalArrangement = Arrangement.spacedBy(44.px)) { steps() }
}

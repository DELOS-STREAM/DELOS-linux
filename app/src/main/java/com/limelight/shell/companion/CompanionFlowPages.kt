package com.limelight.shell.companion

import com.limelight.shell.side.PlatformSide
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.R
import com.limelight.shell.StreamResultKind
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.OnlineGreen
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/*
 * The pages of the launch / connect flow (docs/DUAL_SCREEN.md, "Launch and connect"). They are immutable data plus the owner's own callbacks (the shell's
 * cancel, retry, back, report and dismiss, the stream menu's Disconnect), and every one is an OVERLAY: what the user must see first.
 */

/**
 * A game that is starting: its logo or name on the bare black, the named steps with what the app really knows (never a percentage) and Cancel while the start can still be
 * cancelled ([onCancel] null: no path, no button). It is waited at, so it never dims. The shell's launch scene and the stream activity's own loader share
 * the key: the hand-over from one to the other is an update, not a page turn.
 */
internal data class LoaderPage(val data: FlowLoader, val onCancel: (() -> Unit)?) : CompanionPage {
    override val key: String get() = "flow/loader"
    override val priority: Int get() = PagePriority.OVERLAY
    override val keepsAwake: Boolean get() = true
    override val side: PlatformSide get() = if (data.console) PlatformSide.PLAYSTATION else PlatformSide.PC

    @Composable
    override fun Content() {
        val art = LoaderArt.of(data)
        val fit = rememberTextFit()
        val width = pageWidth() - 2 * GameFit.PAD_X
        val title = data.title ?: stringResource(R.string.companion_flow_starting_generic)
        val (size, lines) = remember(title, width, fit) { GameFit.name(title, GameFit.LOADER_SIZES, width) { fit.at(it, display = true, weight = FontWeight.Bold) } }
        val facts = remember(data, width, fit) { FlowText.requestedLine(if (data.console) "" else data.pc, data.requested, width, fit.at(LINE_TEXT))?.split(FlowText.SEPARATOR).orEmpty() }
        CompanionFullPage {
            Column(
                Modifier.weight(1f).padding(start = GameFit.PAD_X.px, end = GameFit.PAD_X.px, top = GameFit.PAD_TOP.px, bottom = GameFit.PAD_BOTTOM.px),
                verticalArrangement = Arrangement.spacedBy(GameFit.GAP.px), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GameTitle(title, art?.logo, size, lines, Modifier.weight(1f))
                // Beside a title of two lines the lowest panel has no room for it
                if (facts.isNotEmpty() && (lines == 1 || art?.logo != null)) Facts(facts)
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.px)) { FlowSteps.steps(data.stage).forEach { (kind, mark) -> Step(stringResource(stepName(kind, data.console)), mark) } }
            CancelAction(onCancel)
        }
    }

    private companion object {
        // Wider than the facts are set, for the dots between them
        const val LINE_TEXT = 42
    }
}

private fun stepName(kind: StepKind, console: Boolean): Int = when (kind) {
    StepKind.HOST_FOUND -> if (console) R.string.companion_shell_step_console else R.string.companion_shell_step_pc
    StepKind.LAUNCH_ACCEPTED -> if (console) R.string.companion_shell_step_connect else R.string.companion_shell_step_start
    StepKind.WAITING_VIDEO -> R.string.companion_flow_step_video
    StepKind.STREAM_READY -> R.string.companion_shell_step_run
}

/** One step of the loader (`.steps div`), 108 high: done with a green check, the current one lighter with a turning ring, a waiting one quiet. */
@Composable
private fun Step(name: String, mark: StepMark) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    Row(
        Modifier.fillMaxWidth().height(108.px).clip(RoundedCornerShape(40.px)).background(if (mark == StepMark.CURRENT) fills.tile else fills.box.copy(alpha = .92f)).padding(horizontal = 34.px),
        horizontalArrangement = Arrangement.spacedBy(28.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.px), contentAlignment = Alignment.Center) {
            when (mark) {
                StepMark.DONE -> Symbol(Symbols.CHECK_CIRCLE, 50.tpx, OnlineGreen, filled = true)
                StepMark.CURRENT -> Ring()
                StepMark.PENDING -> Symbol(Symbols.FACE_CIRCLE, 50.tpx, colors.text3.copy(alpha = .4f))
            }
        }
        CompanionText(name, 38, Modifier.weight(1f), color = when (mark) { StepMark.DONE -> colors.text2; StepMark.CURRENT -> colors.text; StepMark.PENDING -> colors.text3 })
    }
}

/** The turning ring of the current step: one turn a second, only the layer turns; still with reduced motion. */
@Composable
private fun Ring() {
    val color = LocalDelosColors.current.accent
    val turn = if (LocalReducedMotion.current) null else rememberInfiniteTransition(label = "companionStep").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "companionStep")
    val stroke = 6.px
    Box(
        Modifier.size(44.px).graphicsLayer { rotationZ = turn?.value ?: 0f }.drawBehind {
            val w = stroke.toPx()
            drawArc(color, 45f, 270f, useCenter = false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w))
        },
    )
}

/** Cancel, once: the owner needs a moment to act on it. Nothing without a path to cancel. */
@Composable
private fun CancelAction(onCancel: (() -> Unit)?) {
    if (onCancel == null) return
    var pressed by remember { mutableStateOf(false) }
    CompanionActions(listOf(CompanionAction(stringResource(R.string.common_cancel), Symbols.CLOSE, { pressed = true; onCancel() }, enabled = !pressed)))
}

/**
 * A portal the shell waits in: a PC that connects or wakes up, the link test, the exit of a stream ("Closing <game>"). The shell's own words are shown as they
 * are, no steps are invented; Cancel only where the portal can really be cancelled ([onCancel] null otherwise).
 */
internal data class PortalPage(val icon: String, val label: String, val sub: String, val onCancel: (() -> Unit)?) : CompanionPage {
    override val key: String get() = "flow/portal"
    override val priority: Int get() = PagePriority.OVERLAY
    override val keepsAwake: Boolean get() = true

    @Composable
    override fun Content() = CompanionFullPage {
        MessageBox(label, FlowText.portalNote(sub, onCancel != null), icon, shortTitle = stringResource(R.string.companion_flow_wait))
        CancelAction(onCancel)
    }
}

/**
 * A stream that ended after it had run, or that the PC ended: the result's own title, what happened and what to do next, the error's code and Reconnect and
 * Back (the shell's retry and back, the very callbacks of the result layer on the main display). The text never claims the game stopped: only the host knows.
 */
internal data class ResultPage(val data: FlowResult, val onReconnect: () -> Unit, val onBack: () -> Unit) : CompanionPage {
    override val key: String get() = "flow/result"
    override val priority: Int get() = PagePriority.OVERLAY
    override val side: PlatformSide get() = if (data.console) PlatformSide.PLAYSTATION else PlatformSide.PC

    @Composable
    override fun Content() {
        val closed = data.kind == StreamResultKind.HOST_CLOSED
        val next = when {
            data.console -> if (closed) null else R.string.companion_shell_lost_console
            closed -> R.string.companion_flow_closed_guidance
            else -> R.string.companion_flow_lost_guidance
        }
        FailurePage(
            if (closed) Symbols.INFO else Symbols.ERROR, data.title, stringResource(R.string.companion_flow_result_title), data.sentence, next?.let { stringResource(it) }.orEmpty(),
            FlowText.code(data.details, data.sentence),
            listOf(CompanionAction(stringResource(R.string.companion_flow_reconnect), Symbols.REFRESH, onReconnect, primary = true, weight = 1.6f), backAction(data.console, onBack)),
        )
    }
}

/** A start that failed: the same with what to check, Try again and Back. */
internal data class ProblemPage(val data: FlowResult, val onTryAgain: () -> Unit, val onBack: () -> Unit) : CompanionPage {
    override val key: String get() = "flow/problem"
    override val priority: Int get() = PagePriority.OVERLAY
    override val side: PlatformSide get() = if (data.console) PlatformSide.PLAYSTATION else PlatformSide.PC

    @Composable
    override fun Content() = FailurePage(
        Symbols.ERROR, data.title, stringResource(R.string.companion_flow_problem_title), data.sentence,
        stringResource(if (data.console) R.string.companion_shell_recovery_console else R.string.companion_flow_recovery), FlowText.code(data.details, data.sentence),
        listOf(CompanionAction(stringResource(R.string.stream_result_try_again), Symbols.REFRESH, onTryAgain, primary = true, weight = 1.6f), backAction(data.console, onBack)),
    )
}

@Composable
private fun backAction(console: Boolean, onBack: () -> Unit) =
    CompanionAction(stringResource(if (console) R.string.ps_back_to_start else R.string.shell_hint_back_to_library), if (console) Symbols.CHEVRON_LEFT else Symbols.LIBRARY, onBack)

/**
 * The report offer of a problem of an earlier run (a crash, a stream that could not run): what the card on the main display says, what a report sends, the one
 * line of facts, Report and Dismiss (the card's own callbacks). [sentence] and [summary] are the card's texts, resolved by the shell.
 */
internal data class ReportPage(val title: String, val sentence: String, val summary: String, val onReport: () -> Unit, val onDismiss: () -> Unit) : CompanionPage {
    override val key: String get() = "flow/report"
    override val priority: Int get() = PagePriority.OVERLAY

    @Composable
    override fun Content() {
        // With the report service the note says what Report uploads, as on the main display's card (docs/DIAGNOSTICS.md)
        val uploads = remember { com.limelight.diag.ReportUploader.shared.enabled }
        FailurePage(
            Symbols.REPORT_ISSUE, title, stringResource(R.string.shell_problem_title_generic), sentence,
            stringResource(if (uploads) R.string.companion_flow_report_short_upload else R.string.companion_flow_report_short), FlowText.code(summary, sentence),
            listOf(
                CompanionAction(stringResource(R.string.shell_problem_report), Symbols.REPORT_ISSUE, onReport, primary = true, weight = 1.6f),
                CompanionAction(stringResource(R.string.shell_problem_dismiss), Symbols.CLOSE, onDismiss),
            ),
        )
    }
}

/** What happened ([sentence]) and what to do [next] in whole sentences, the [code] as a chip and the [actions]. */
@Composable
private fun FailurePage(icon: String, title: String, shortTitle: String, sentence: String, next: String, code: String?, actions: List<CompanionAction>) = CompanionFullPage {
    val chips = messageChips(listOfNotNull(code), 1, "")
    MessageBox(
        title, listOf(sentence, next).filter { it.isNotBlank() }.joinToString("\n"), icon, short = next, shortTitle = shortTitle, extraHeight = chipsHeight(chips.size),
        extra = if (chips.isEmpty()) null else ({ MessageChips(chips) }),
    )
    CompanionActions(actions)
}

package com.limelight.shell.xbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.companion.CompanionAction
import com.limelight.shell.companion.PublishCompanionXboxStep
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.QrCard
import com.limelight.shell.screens.StartFocus
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.*
import com.limelight.utils.ToastKind
import com.limelight.xbox.SystemXboxClock
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxKept
import com.limelight.xbox.named
import com.limelight.xbox.XboxSignInState
import com.limelight.xbox.XboxStatus
import com.limelight.xbox.warnings
import kotlinx.coroutines.delay

/** What the player signs in for: it leads on to the account's consoles, or straight back to the start screen with its card. */
enum class XboxWant { CONSOLE, CLOUD }

/** The pages of the XBOX side ([Screen.Xbox]). */
sealed interface XboxStep {
    /** What signing in means, before anything is asked for. */
    data class Notice(val want: XboxWant) : XboxStep
    /** The code to approve on another device, and how that ended. */
    data class Code(val want: XboxWant) : XboxStep
    /** The account's consoles, to put on the start screen. */
    data object Consoles : XboxStep
    /**
     * A start that failed or a stream that ended by itself; [console]: which one, [details]: the technical line. [target] and [product]: what
     * was started, for the page's button; null when nothing was.
     */
    data class Problem(val problem: XboxProblem, val console: String, val details: String? = null, val target: String? = null, val product: String? = null) : XboxStep
}

@Composable
internal fun XboxScreen(screen: Screen.Xbox) {
    LaunchedEffect(Unit) { ShellSide.set(PlatformSide.XBOX) }
    when (val step = screen.step) {
        is XboxStep.Notice -> NoticePage(step.want)
        is XboxStep.Code -> CodePage(step.want)
        XboxStep.Consoles -> ConsolesPage()
        is XboxStep.Problem -> ProblemPage(step)
    }
}

private object PageSize {
    const val DISC = 140f
    const val DISC_LEAST = 96f
    const val FACTS = 1360f
    const val FACTS_BESIDE = 1200f
    /** On the lowest stages narrower columns are better than a page that scrolls. */
    const val FACTS_BESIDE_TIGHT = 920f
    const val FACT_DISC = 64f
    const val QR = 360f
    /** The code carries its own quiet zone, so the whole card is the code's. */
    const val QR_LOW = 280f
    const val QR_LEAST = 220f
    const val STEPS = 900f
    const val STEPS_LEAST = 560f
    /** The narrowest steps card whose code stands under the steps' texts; narrower, it starts at the numbers. */
    const val STEPS_INDENT = 660f
    const val CARDS_GAP = 56f
    const val CODE = 60f
    const val CODE_SMALL = 56f
    /** Between the blocks of a page, and the least of it ([CenterColumn] shares what the area leaves). */
    const val GAP = 44f
    const val GAP_LEAST = 28f
    const val STEP_LINE = 42f
}

/** A page of the side: centred, its blocks as far apart as the area allows; it scrolls only where not even the least gaps and sizes fit. */
@Composable
private fun Page(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    CenterColumn(PageSize.GAP, minGap = PageSize.GAP_LEAST, scroll = true, content = content)

/** The two steps to a console, over the pages that lead there: a filled disc for the current one, a tick for a done one. */
@Composable
private fun StepLine(current: Int) {
    val colors = LocalDelosColors.current
    Row(Modifier.staggerEntrance(), horizontalArrangement = Arrangement.spacedBy(28.px), verticalAlignment = Alignment.CenterVertically) {
        listOf(R.string.xbox_step_sign_in, R.string.xbox_step_console).forEachIndexed { i, label ->
            val on = i + 1 == current
            val done = i + 1 < current
            Row(horizontalArrangement = Arrangement.spacedBy(12.px), verticalAlignment = Alignment.CenterVertically) {
                NumberDisc(i + 1, PageSize.STEP_LINE, if (on) DiscLook.ON else if (done) DiscLook.DONE else DiscLook.NEXT)
                BasicText(stringResource(label), style = TextStyle(color = if (on) colors.text else if (done) colors.progress else colors.text3, fontFamily = Figtree, fontSize = 23.tpx))
            }
        }
    }
}

private enum class DiscLook { ON, DONE, NEXT }

@Composable
private fun NumberDisc(number: Int, side: Float, look: DiscLook = DiscLook.ON) {
    val colors = LocalDelosColors.current
    val on = look == DiscLook.ON
    Box(
        Modifier.size(side.px).clip(CircleShape).then(if (on) Modifier.background(colors.fill) else Modifier.background(colors.surface).border(1.5.px, colors.line, CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        if (look == DiscLook.DONE) Symbol(Symbols.CHECK, 24.tpx, colors.progress)
        else BasicText(number.toString(), style = TextStyle(color = if (on) colors.onFill else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 22.tpx))
    }
}

/** The pages' two actions, breathing apart; [first] takes the focus. */
@Composable
private fun Actions(
    first: FocusRequester, primary: String, primaryIcon: String, onPrimary: () -> Unit, secondary: String = stringResource(R.string.shell_hint_back),
    secondaryIcon: String = Symbols.ARROW_BACK, isPrimary: Boolean = true, onSecondary: () -> Unit,
) {
    FocusRow(FocusSpacing.PILL, gap = if (LocalStage.current.compact) Compact.BUTTON_GAP else 24f, Modifier.staggerEntrance()) {
        PillButton(primary, primaryIcon, onPrimary, Modifier.focusRequester(first), primary = isPrimary)
        PillButton(secondary, secondaryIcon, onSecondary, clickCue = Cue.BACK)
    }
}

/** A page that says one thing: its glyph in a disc, the heading, the text and two actions. */
@Composable
private fun MessagePage(icon: String, title: String, text: String, primary: String, primaryIcon: String, onPrimary: () -> Unit, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    InitialFocus(first)
    PublishCompanionXboxStep(title, text, icon, listOf(CompanionAction(primary, primaryIcon, onPrimary, primary = true)))
    Page {
        val colors = LocalDelosColors.current
        val side = (PageSize.DISC - (LocalCenterShrink.current?.amount ?: 0f)).coerceAtLeast(PageSize.DISC_LEAST)
        Box(
            Modifier.staggerEntrance().size(side.px).clip(CircleShape).background(colors.faceFill).border(2.px, colors.faceLine, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Symbol(icon, (side * .54f).tpx, colors.accentText, filled = true) }
        Heading(title, text, small = true)
        Actions(first, primary, primaryIcon, onPrimary, onSecondary = onBack)
    }
}

@Composable
private fun NoticePage(want: XboxWant) {
    val shell = LocalShell.current
    val stage = LocalStage.current
    val first = remember { FocusRequester() }
    InitialFocus(first)
    val go = { shell.navigate(Screen.Xbox(XboxStep.Code(want), back = Screen.Xbox(XboxStep.Notice(want), back = Screen.Start))) }
    val title = stringResource(R.string.xbox_sign_in_title)
    val next = stringResource(R.string.xbox_continue)
    PublishCompanionXboxStep(title, stringResource(R.string.xbox_fact_risk_text), Symbols.WARNING, listOf(CompanionAction(next, Symbols.CHECK, go, primary = true)))
    // A low stage (a phone) leaves the note under the heading out: the panel says what counts
    val low = stage.stageHeight < LOW_STAGE
    Page {
        // What the page overflows goes in this order: the step line, the note, the panel's air (L12); the panel itself says what counts
        val over = LocalCenterShrink.current?.amount ?: 0f
        if (want == XboxWant.CONSOLE && over == 0f) StepLine(1)
        Heading(title, if (low || over > PageSize.STEP_LINE + PageSize.GAP_LEAST) null else stringResource(if (want == XboxWant.CONSOLE) R.string.xbox_sign_in_note_console else R.string.xbox_sign_in_note_cloud), small = stage.compact)
        FactsPanel(low || over > 0f)
        Actions(first, next, Symbols.CHECK, go, onSecondary = { shell.back() })
    }
}

/** Under this height (stage px) a page leaves out what is only an explanation, and its panels stand tighter. */
private const val LOW_STAGE = 900f

/** Under this height the code's steps stand as tight as they can, so that the page still needs no scrolling. */
private const val TIGHT_STAGE = 800f

/** The width of the panel with what signing in means. */
private fun factsWidth(stage: StageMetrics): Float = minOf(PageSize.FACTS, stage.stageWidth - StatusBarLayout.edge(stage.safe.left) - StatusBarLayout.edge(stage.safe.right))

/** What signing in means: the password stays with Microsoft, the account is the player's risk. Two columns, or stacked where they would be narrow. */
@Composable
private fun FactsPanel(low: Boolean) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val width = factsWidth(stage)
    val shape = RoundedCornerShape(34.px)
    val pad = if (low) FocusSpacing.AIR else 36f
    val panel = Modifier.staggerEntrance().width(width.px).glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface2, shape).border(1.px, colors.line, shape)
    val warn = StatusColors.warnText(colors.dark)
    val password: @Composable (Modifier) -> Unit = { Fact(it.padding(pad.px), Symbols.PUBLIC, colors.accent2Text, R.string.xbox_fact_password, R.string.xbox_fact_password_text, low) }
    val risk: @Composable (Modifier) -> Unit = { Fact(it.padding(pad.px), Symbols.WARNING, warn, R.string.xbox_fact_risk, R.string.xbox_fact_risk_text, low) }
    if (width >= if (stage.stageHeight < TIGHT_STAGE) PageSize.FACTS_BESIDE_TIGHT else PageSize.FACTS_BESIDE) Row(panel.height(IntrinsicSize.Max)) {
        password(Modifier.weight(1f))
        Box(Modifier.width(1.px).fillMaxHeight().background(colors.line))
        risk(Modifier.weight(1f))
    } else Column(panel) {
        password(Modifier)
        Box(Modifier.fillMaxWidth().height(1.px).background(colors.line))
        risk(Modifier)
    }
}

@Composable
private fun Fact(modifier: Modifier, icon: String, ink: androidx.compose.ui.graphics.Color, title: Int, text: Int, low: Boolean) {
    val colors = LocalDelosColors.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(FocusSpacing.AIR.px)) {
        Box(Modifier.size(PageSize.FACT_DISC.px).clip(CircleShape).background(ink.copy(alpha = .13f)), contentAlignment = Alignment.Center) { Symbol(icon, 34.tpx, ink, filled = true) }
        Column(verticalArrangement = Arrangement.spacedBy(6.px)) {
            BasicText(stringResource(title), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx, lineHeight = 1.3.em))
            BasicText(stringResource(text), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (low) 22 else 24).tpx, lineHeight = 1.4.em))
        }
    }
}

@Composable
private fun CodePage(want: XboxWant) {
    val shell = LocalShell.current
    val res = textResources()
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    // The sign-in lives as long as this page; one that was approved goes on
    LaunchedEffect(source) { if (source.account.value.signIn == XboxSignInState.Idle) source.signIn() }
    DisposableEffect(source) { onDispose { source.cancelSignIn() } }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(account.signIn) {
        if (account.signIn != XboxSignInState.Idle) asked = true
        else if (asked && account.signedIn == true) {
            // Straight to what he signed in for
            XboxHalves.cloud = want == XboxWant.CLOUD
            shell.navigate(if (want == XboxWant.CONSOLE) Screen.Xbox(XboxStep.Consoles, back = Screen.Start) else Screen.Start)
        }
    }
    val again = { source.signIn() }
    val back: () -> Unit = { shell.back() }
    when (val state = account.signIn) {
        XboxSignInState.Expired -> MessagePage(Symbols.TIMER, stringResource(R.string.xbox_code_expired_title), stringResource(R.string.xbox_code_expired),
            stringResource(R.string.xbox_code_new), Symbols.REFRESH, again, back)
        is XboxSignInState.Refused -> MessagePage(Symbols.WARNING, stringResource(R.string.xbox_sign_in_refused_title), stringResource(R.string.xbox_sign_in_refused),
            stringResource(R.string.stream_result_try_again), Symbols.REFRESH, again, back)
        is XboxSignInState.Failed -> MessagePage(Symbols.WIFI_OFF, stringResource(R.string.xbox_sign_in_failed_title), stringResource(R.string.xbox_sign_in_failed),
            stringResource(R.string.stream_result_try_again), Symbols.REFRESH, again, back)
        else -> CodeCards(want, state as? XboxSignInState.Waiting, {
            // Approved while the button was pressed: there is nothing to ask for any more
            if (state != XboxSignInState.Finishing) {
                again()
                shell.showToast(res.getString(R.string.xbox_code_new_toast), Symbols.REFRESH)
            }
        }, back)
    }
}

/** The code: a QR card for the phone beside the steps, the letters to type and how long they are good for. Without one yet the same page waits. */
@Composable
private fun CodeCards(want: XboxWant, waiting: XboxSignInState.Waiting?, onNew: () -> Unit, onBack: () -> Unit) {
    val stage = LocalStage.current
    val first = remember { FocusRequester() }
    InitialFocus(first)
    val title = stringResource(R.string.xbox_code_title)
    val new = stringResource(R.string.xbox_code_new)
    val address = stringResource(R.string.xbox_link_address)
    PublishCompanionXboxStep(title, stringResource(R.string.xbox_code_scan, address), Symbols.QR_CODE, listOf(CompanionAction(new, Symbols.REFRESH, onNew, primary = true)))
    val low = stage.stageHeight < LOW_STAGE
    val width = stage.stageWidth - StatusBarLayout.edge(stage.safe.left) - StatusBarLayout.edge(stage.safe.right)
    Page {
        if (want == XboxWant.CONSOLE && !low && (LocalCenterShrink.current?.amount ?: 0f) == 0f) StepLine(1)
        Heading(title, small = true)
        val qr = ((if (low) PageSize.QR_LOW else PageSize.QR) - (LocalCenterShrink.current?.amount ?: 0f)).coerceAtLeast(PageSize.QR_LEAST)
        val beside = width - qr - PageSize.CARDS_GAP
        val cards: @Composable (Float) -> Unit = { steps ->
            // The light card needs its edge on the light look's background
            Box(Modifier.staggerEntrance().border(1.px, LocalDelosColors.current.line, RoundedCornerShape(32.px))) { QrCard(waiting?.code?.qr, waiting != null, qr, pad = 0f) }
            CodeSteps(waiting, steps, low, address)
        }
        if (beside >= PageSize.STEPS_LEAST) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(PageSize.CARDS_GAP.px), verticalAlignment = Alignment.CenterVertically) {
            cards(minOf(PageSize.STEPS, beside))
        } else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(PageSize.GAP_LEAST.px)) { cards(minOf(PageSize.STEPS, width)) }
        Actions(first, new, Symbols.REFRESH, onNew, isPrimary = false, onSecondary = onBack)
    }
}

@Composable
private fun CodeSteps(waiting: XboxSignInState.Waiting?, width: Float, low: Boolean, address: String) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(32.px)
    val tight = LocalStage.current.stageHeight < TIGHT_STAGE
    val line = if (tight) 8f else if (low) 14f else 26f
    Column(
        Modifier.staggerEntrance().width(width.px).fillMaxHeight().glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface2, shape).border(1.px, colors.line, shape)
            .padding(horizontal = (if (width < PageSize.STEPS) 36 else 52).px, vertical = (if (tight) 16f else if (low) FocusSpacing.AIR else 44f).px),
        verticalArrangement = Arrangement.spacedBy(line.px, Alignment.CenterVertically),
    ) {
        val style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 24.tpx, lineHeight = 1.3.em)
        // Never broken after its slash (a word joiner)
        val whole = address.replace("/", "/\u2060")
        val scan = stringResource(R.string.xbox_code_scan, whole)
        listOf(
            buildAnnotatedString {
                append(scan)
                // The address stands out in every language, wherever the sentence has it
                val at = scan.indexOf(whole)
                if (at >= 0) addStyle(SpanStyle(color = colors.accent2Text, fontWeight = FontWeight.SemiBold), at, at + whole.length)
            },
            buildAnnotatedString { append(stringResource(R.string.xbox_code_enter)) },
        ).forEachIndexed { i, text ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.px), verticalAlignment = Alignment.CenterVertically) {
                NumberDisc(i + 1, if (tight) 38f else 44f)
                BasicText(text, style = style)
            }
        }
        val code = waiting?.code?.userCode?.let(::codeHalves)
        val letters = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (low || width < PageSize.STEPS) PageSize.CODE_SMALL else PageSize.CODE).tpx,
            letterSpacing = .08.em, lineHeight = 1.1.em)
        // Read out letter by letter
        Row(Modifier.padding(start = (if (width < PageSize.STEPS_INDENT) 0 else 64).px).semantics(mergeDescendants = true) { if (code != null) contentDescription = code.joinToString("").toList().joinToString(" ") },
            horizontalArrangement = Arrangement.spacedBy(36.px)) {
            if (code == null) BasicText(" ", style = letters)
            else code.forEach { BasicText(it, style = letters, maxLines = 1, softWrap = false) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
            Spinner(30f)
            BasicText(stringResource(if (waiting == null) R.string.xbox_code_asking else R.string.xbox_code_waiting), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = style.copy(color = colors.text2))
            if (waiting != null) TimeLeft(waiting, style.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
private fun TimeLeft(waiting: XboxSignInState.Waiting, style: TextStyle) {
    val fixed = XboxWorld.preview != null
    var seconds by remember(waiting) { mutableIntStateOf(waiting.secondsLeft(if (fixed) 0 else SystemXboxClock.now())) }
    if (!fixed) LaunchedEffect(waiting) {
        while (seconds > 0) {
            delay(1_000)
            seconds = waiting.secondsLeft(SystemXboxClock.now())
        }
    }
    BasicText(stringResource(R.string.xbox_code_valid, codeTime(seconds)), style = style, maxLines = 1, softWrap = false)
}

/** The account's consoles, all or the ones that are not on the start screen yet; choosing one puts it there. */
@Composable
private fun ConsolesPage() {
    val shell = LocalShell.current
    val res = textResources()
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val kept by source.kept.collectAsStateWithLifecycle()
    LaunchedEffect(source) { if (source.account.value.listed == null || !source.account.value.loading) source.refresh(all = false) }
    val back: () -> Unit = { shell.back() }
    when (val page = XboxListPage.of(account)) {
        XboxListPage.None -> MessagePage(Symbols.SEARCH, stringResource(R.string.xbox_consoles_none_title), stringResource(R.string.xbox_consoles_none),
            stringResource(R.string.xbox_consoles_again), Symbols.REFRESH, { source.refresh() }, back)
        is XboxListPage.Consoles -> ConsoleList(page.consoles.map { it.named(kept) }) { console ->
            source.add(page.consoles.first { it.id == console.id })
            StartFocus.xbox = console.id
            shell.navigate(Screen.Start)
            shell.showToast(res.getString(R.string.xbox_added, console.name), Symbols.CHECK_CIRCLE, kind = ToastKind.SUCCESS)
        }
        is XboxListPage.Failed -> ProblemPage(XboxStep.Problem(page.problem, ""), onRetry = { source.refresh() })
        XboxListPage.Searching -> ConsoleList(null) {}
    }
}

/** [listed] null: still searching, with ghosts in the circles' places and nothing to focus. */
@Composable
private fun ConsoleList(listed: List<XboxConsole>?, onPick: (XboxConsole) -> Unit) {
    val stage = LocalStage.current
    val first = remember { FocusRequester() }
    // The focused console can leave the account's list while the page is open: the first one takes the focus then
    var held by remember { mutableStateOf<String?>(null) }
    var losses by remember { mutableStateOf(0) }
    val ids = listed?.map { it.id }
    LaunchedEffect(ids) { if (ids != null && held.let { it != null && it !in ids }) { held = null; losses++ } }
    if (listed != null) InitialFocus(first, losses)
    val account by rememberXbox().account.collectAsStateWithLifecycle()
    val low = stage.stageHeight < LOW_STAGE
    val title = stringResource(if (listed == null) R.string.xbox_consoles_searching_title else R.string.xbox_consoles_title)
    val note = stringResource(if (listed == null) R.string.xbox_consoles_searching_note else R.string.xbox_consoles_note)
    PublishCompanionXboxStep(title, note, Symbols.CONSOLE_XBOX, emptyList())
    Page {
        // What the page overflows: the circles get smaller, then the step line goes (L12)
        val over = LocalCenterShrink.current?.amount ?: 0f
        val full = if (low) com.limelight.shell.screens.StartFit.SMALL_CIRCLE else if (stage.compact) CircleRowLayout.CIRCLE else CircleRowLayout.BIG_CIRCLE
        val side = (full - over).coerceAtLeast(com.limelight.shell.screens.StartFit.SMALL_CIRCLE)
        val scale = side / CircleRowLayout.BIG_CIRCLE
        if (over <= full - side) StepLine(2)
        Heading(title, note, small = true)
        Circles(beside = side.takeIf { low }) {
            if (listed == null) repeat(3) { GhostCircle(side, null, low) }
            else listed.forEachIndexed { i, console -> key(console.id) {
                val entry = XboxEntry(XboxKept(console.id, console.name, console.type), XboxStatus.of(console.power), console.warnings)
                CircleItem(xboxIcon(console.type), console.name, { onPick(console) }, (if (i == 0) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.hasFocus) held = console.id }, meta = entry.model, big = true,
                    width = CircleRowLayout.ITEM_WIDTH, scale = scale, beside = low, status = consoleStatus(entry, account), iconAlpha = glyphAlpha(entry.status))
            } }
        }
        val colors = LocalDelosColors.current
        if (listed == null) Row(Modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.px)) {
            Spinner(30f)
            BasicText(stringResource(R.string.xbox_consoles_searching), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx))
        } else if (!low) BasicText(stringResource(R.string.xbox_consoles_missing), Modifier.staggerEntrance().widthIn(max = minOf(1000f, stage.stageWidth - 2f * Compact.SIDE).px),
            style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 20.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center))
    }
}

/** A start that failed or a stream that ended by itself, on the stream result's page ([ResultColumn]); [onRetry]: another way to try again. */
@Composable
private fun ProblemPage(step: XboxStep.Problem, onRetry: (() -> Unit)? = null) {
    val shell = LocalShell.current
    val problem = step.problem
    val first = remember { FocusRequester() }
    InitialFocus(first, problem)
    val source = rememberXbox()
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    val again = { if (onRetry != null && problem != XboxProblem.SIGN_IN) onRetry() else XboxHandOver.again(shell, context, feedback, step, source) }
    val title = stringResource(problem.title)
    val text = stringResource(problem.text, step.console)
    val retry = stringResource(problem.action)
    PublishCompanionXboxStep(title, text, problem.face, listOf(CompanionAction(retry, problem.actionIcon, again, primary = true)))
    Box(Modifier.fillMaxSize().contentAreaPadding(reach = FocusSpacing.PILL.reach(PILL_HEIGHT)), contentAlignment = Alignment.Center) {
            ResultColumn(problem, ResultPage(title, text, step.details, retry, stringResource(R.string.ps_back_to_start), problem.actionIcon, Symbols.ARROW_BACK, problem.face, PROBLEM_FACE),
                LocalReducedMotion.current, first, again, { shell.navigate(Screen.Start) })
        }
}

private const val PROBLEM_FACE = 200f

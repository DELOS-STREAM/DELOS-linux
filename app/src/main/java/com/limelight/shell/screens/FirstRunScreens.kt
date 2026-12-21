package com.limelight.shell.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import com.limelight.shell.ui.EntranceScope
import com.limelight.shell.ui.EntranceStagger
import com.limelight.shell.ui.LocalEntranceStagger
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.contentAreaPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.limelight.shell.ui.fadeEdges
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.Screen
import com.limelight.shell.companion.BootPage
import com.limelight.shell.companion.CreateProfilePage
import com.limelight.shell.companion.PublishCompanionPage
import com.limelight.shell.LocalShell
import com.limelight.shell.data.AVATARS
import com.limelight.shell.data.Avatar
import com.limelight.shell.data.Profile
import com.limelight.shell.ui.CenterColumn
import com.limelight.shell.ui.CircleItem
import androidx.compose.ui.focus.focusProperties
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.FocusGlow
import com.limelight.shell.ui.FocusRing
import com.limelight.shell.ui.FocusRow
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.Heading
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.RowGlideHost
import com.limelight.shell.ui.LogoRow
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.ValuePill
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.compactScale
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.rowNavGrid

/** First launch (`#scr-boot`): the intro film ([WelcomeIntro]); [onSkip] when PCs are paired already. */
@Composable
fun BootScreen(onBegin: () -> Unit, onSkip: (() -> Unit)?) {
    // The second display says what the step is; B is listed only when this Boot was opened from another screen
    val canGoBack = (LocalShell.current.screen as? Screen.Boot)?.back != null
    PublishCompanionPage(remember(canGoBack) { BootPage(canGoBack) })
    WelcomeIntro(onBegin, onSkip)
}


/**
 * `#scr-create`: an avatar in circles and a name. [editing] changes the current profile ([initial])
 * instead of creating one.
 *
 * Its layout is the first of [CreateProfileFit.Layout] that fits the content area (owner, 2026-12-15; prototype
 * `build/layout-protos2/a/p3-profile.html`, A): today's rows of avatars where they fit, else all sixteen in one row that scrolls sideways
 * (the focused avatar kept in view, the cut edges fading), the name with Change name and Create / Save under it, or all three on one line.
 * The parts are measured as drawn ([CreateProfileFit.Parts]).
 */
@Composable
fun CreateProfileScreen(editing: Boolean, initial: Profile?, onDone: (name: String, avatar: Int) -> Unit) {
    val res = com.limelight.shell.ui.textResources()
    val shell = LocalShell.current
    val feedback = LocalFeedback.current
    val tracker = LocalFocusTracker.current
    var avatar by remember { mutableIntStateOf((initial?.avatar ?: 0).coerceIn(AVATARS.indices)) }
    val defaultName = stringResource(R.string.firstrun_create_default_name)
    val nameTitle = stringResource(R.string.firstrun_create_name_title)
    var name by remember { mutableStateOf(initial?.name ?: defaultName) }
    val stage = LocalStage.current
    val rowsScroll = rememberScrollState()
    val avatarFocus = remember { List(AVATARS.size) { FocusRequester() } }
    val changeName = remember { FocusRequester() }
    val create = remember { FocusRequester() }
    // The avatar the focus last stood on: up from the name row in the one-row layouts goes back to it
    var lastAvatar by remember { mutableIntStateOf(avatar) }
    InitialFocus(avatarFocus[avatar.coerceIn(AVATARS.indices)])
    // The draft as it is on the main display; the companion never keeps a draft of its own
    PublishCompanionPage(remember(name, avatar) { CreateProfilePage(name, AVATARS[avatar.coerceIn(AVATARS.indices)]) })
    // The name is typed in the same dialog as Rename profile; when it is accepted the page shows it and the focus goes on to Create / Save
    val askName = {
        openProfileNameDialog(res, shell, tracker, feedback, nameTitle, name) { entered ->
            name = entered
            shell.returnFocusTo(create)
        }
    }
    // Without a name there is nothing to create: the dialog asks for one
    val submit = { if (name.isBlank()) askName() else onDone(name.trim(), avatar) }
    val title = stringResource(if (editing) R.string.firstrun_create_edit_title else R.string.firstrun_create_new_title)
    val note = stringResource(if (editing) R.string.firstrun_create_edit_note else R.string.firstrun_create_new_note)
    val nameLabel = stringResource(R.string.firstrun_create_name_label)
    val namePlaceholder = stringResource(R.string.firstrun_create_name_placeholder)
    val changeLabel = stringResource(R.string.firstrun_create_change_name)
    val createLabel = stringResource(if (editing) R.string.firstrun_create_save else R.string.firstrun_create_create)
    val buttonGap = if (stage.compact) Compact.BUTTON_GAP else 24f
    // An avatar; [wrap] carries its focus moves at the ends of its row
    val cell: @Composable (Int, Avatar, Modifier) -> Unit = { i, a, wrap ->
        CircleItem(
            a.icon, stringResource(a.label),
            onClick = {
                avatar = i
                if (!editing) runCatching { changeName.requestFocus() }
            },
            modifier = wrap.focusRequester(avatarFocus[i]),
            selected = i == avatar,
            avatar = a,
            diameter = AVATAR_DIAMETER,
            width = AVATAR_CELL,
            onFocused = { lastAvatar = i },
        )
    }
    // The name pill narrows where its row is wider than the area (CreateProfileFit.namePill; its value ellipsizes)
    val namePill: @Composable (Float) -> Unit = { width -> ValuePill(nameLabel, name, Symbols.BADGE, placeholder = namePlaceholder, width = width) }
    val changeButton: @Composable (Modifier) -> Unit = { modifier -> PillButton(changeLabel, Symbols.EDIT, askName, modifier) }
    val createButton: @Composable (Modifier) -> Unit = { modifier -> PillButton(createLabel, Symbols.CHECK, submit, modifier, primary = true) }
    // The name as it is (not an input) and the button that opens the dialog; D-pad: avatars, Change name, Create / Save
    val nameRow: @Composable (Modifier, Float) -> Unit = { change, pill ->
        FocusRow(FocusSpacing.PILL, buttonGap) {
            namePill(pill)
            changeButton(change)
        }
    }
    // The name, Change name and Create / Save on one line (the buttons keep the focus rule's gap)
    val actionRow: @Composable (Modifier, Modifier, Float) -> Unit = { change, made, pill ->
        FocusRow(FocusSpacing.PILL, buttonGap) {
            namePill(pill)
            changeButton(change)
            createButton(made)
        }
    }
    val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        // Stage px → layout px
        val k = stage.dpPerPx * density
        // The parts as drawn (not placed, so never seen or focused), with an entrance order of their own
        val probes = subcompose(CreateSlot.PROBE) {
            CompositionLocalProvider(LocalEntranceStagger provides remember { EntranceStagger(enabled = false) }) {
                Heading(title, note)
                Heading(title)
                CircleItem(AVATARS[0].icon, stringResource(AVATARS[0].label), onClick = {}, avatar = AVATARS[0], diameter = AVATAR_DIAMETER, width = AVATAR_CELL)
                nameRow(Modifier, CreateProfileFit.NAME_PILL)
                createButton(Modifier)
                actionRow(Modifier, Modifier, CreateProfileFit.NAME_PILL)
            }
        }.map { it.measure(Constraints(maxWidth = constraints.maxWidth)) }
        val parts = CreateProfileFit.Parts(heading = probes[0].height / k, title = probes[1].height / k, avatar = probes[2].height / k,
            name = probes[3].height / k, nameWidth = probes[3].width / k, create = probes[4].height / k, actions = probes[5].height / k,
            actionsWidth = probes[5].width / k)
        val fitStage = CreateProfileFit.Stage(
            compact = stage.compact, compactScale = stage.compactScale, compactRowGap = compactRowGap(stage),
            areaToday = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height,
            area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height,
            width = stage.stageWidth - 2f * Compact.SIDE - stage.safe.left - stage.safe.right - 2f * reach,
        )
        val fit = CreateProfileFit.choose(parts, fitStage)
        val shown = subcompose(CreateSlot.SHOWN) {
            when (fit.layout) {
                CreateProfileFit.Layout.TODAY -> TodayColumn(fit, title, note, cell, avatarFocus, rowsScroll, nameRow, createButton, changeName, create)
                else -> OneRow(fit, title, note, cell, avatarFocus, { lastAvatar }, rowsScroll, nameRow, actionRow, createButton, changeName, create)
            }
        }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
    }
}

/** [CreateProfileScreen]'s subcomposition slots. */
private enum class CreateSlot { PROBE, SHOWN }

/** The gap between a compact stage's rows of avatars: a focused avatar's ring stays off the name of the avatar above it. */
private fun compactRowGap(stage: StageMetrics): Float =
    CreateProfileFit.rowGap(AVATAR_DIAMETER * stage.compactScale)

/**
 * The row of avatars lined up with the status bar ([LogoRow]; owner, 2026-12-15): the focused avatar's ring at the DELOS logo's left
 * edge, the last one's at the clock's right edge; rows that scroll together share [scroll].
 */
@Composable
private fun AvatarRow(scroll: ScrollState, content: @Composable RowScope.() -> Unit) {
    val stage = LocalStage.current
    val c = CircleRowLayout
    val side = AVATAR_DIAMETER * stage.compactScale
    // The circle stands centred in its cell: its ring reaches this much less past the cell's edge
    val inset = (c.cellWidth(AVATAR_CELL, side, stage.compact) - side) / 2f
    LogoRow(
        start = c.logoStart(stage.safe.left, side, inset),
        end = c.clockEnd(stage.safe.right, c.LOOK.reach(side) - inset),
        gap = if (stage.compact) COMPACT_AVATAR_GAP else AVATAR_GAP, scroll = scroll, verticalAlignment = Alignment.Top, content = content,
    )
}

/**
 * Today's layout ([CreateProfileFit.Layout.TODAY]): the avatars in rows of [CreateProfileFit.COLUMNS] (a compact stage
 * [CreateProfileFit.COMPACT_COLUMNS], its column scrolling), the name row and Create / Save, centred; [fit]'s heading gap above the avatars.
 */
@Composable
private fun TodayColumn(
    fit: CreateProfileFit.Fit, title: String, note: String, cell: @Composable (Int, Avatar, Modifier) -> Unit, avatarFocus: List<FocusRequester>,
    rowsScroll: ScrollState, nameRow: @Composable (Modifier, Float) -> Unit, createButton: @Composable (Modifier) -> Unit, changeName: FocusRequester,
    create: FocusRequester,
) {
    // A compact stage is too narrow for eight avatars across: four, in more rows (the column scrolls). A stage that is not compact but
    // narrower than the row keeps the sizes and scrolls the two rows of eight sideways together, lined up with the status bar
    val stage = LocalStage.current
    val columns = if (stage.compact) CreateProfileFit.COMPACT_COLUMNS else CreateProfileFit.COLUMNS
    CenterColumn(gap = CreateProfileFit.GAP.gap, minGap = CreateProfileFit.GAP.minGap) {
        Heading(title, note)
        // All avatars in rows of [columns]. Up and down move spatially; left at the start of a row and
        // right at its end continue in the previous and the next row (and wrap from the first to the last).
        RowGlideHost(
            modifier = Modifier.padding(top = (fit.headGap - fit.gap).px),
            ring = FocusRing(5f, 5f), corner = 999f, focusScale = 1.16f,
            fill = null, glow = FocusGlow(26f, 70f, -16f),
        ) {
            // A compact stage keeps a focused avatar's ring off the name of the avatar above it
            val rowGap = if (stage.compact) compactRowGap(stage) else CreateProfileFit.ROW_GAP
            val cells: @Composable (List<IndexedValue<Avatar>>) -> Unit = { row ->
                row.forEach { (i, a) ->
                    cell(i, a, Modifier.focusProperties {
                        if (i % columns == 0) left = avatarFocus[(i - 1 + AVATARS.size) % AVATARS.size]
                        if (i % columns == columns - 1 || i == AVATARS.lastIndex) right = avatarFocus[(i + 1) % AVATARS.size]
                    })
                }
            }
            Column(Modifier.rowNavGrid(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(rowGap.px)) {
                AVATARS.withIndex().chunked(columns).forEach { row ->
                    if (stage.compact) {
                        Row(horizontalArrangement = Arrangement.spacedBy(COMPACT_AVATAR_GAP.px), verticalAlignment = Alignment.Top) { cells(row) }
                    } else {
                        // Both rows share one scroll state, so a column stays a column
                        AvatarRow(rowsScroll) { cells(row) }
                    }
                }
            }
        }
        nameRow(Modifier.focusRequester(changeName), fit.namePill)
        createButton(Modifier.focusRequester(create))
    }
}

/**
 * The one-row layouts ([CreateProfileFit.Layout.ROW], [CreateProfileFit.Layout.ROW_LINE]; owner, 2026-12-15): the heading (without its
 * note where [fit] says so), all avatars in one [AvatarRow] (← → wrap at the ends), then the name row and Create / Save, or all three on one
 * line; [fit]'s gaps between them, centred in the content area with the buttons' focus reach. Up from the name row goes back to the avatar
 * the focus came from ([lastAvatar]).
 */
@Composable
private fun OneRow(
    fit: CreateProfileFit.Fit, title: String, note: String, cell: @Composable (Int, Avatar, Modifier) -> Unit, avatarFocus: List<FocusRequester>,
    lastAvatar: () -> Int, rowsScroll: ScrollState, nameRow: @Composable (Modifier, Float) -> Unit,
    actionRow: @Composable (Modifier, Modifier, Float) -> Unit, createButton: @Composable (Modifier) -> Unit, changeName: FocusRequester,
    create: FocusRequester,
) {
    // Read when the focus moves, so a newly focused avatar recomposes nothing
    val back = { avatarFocus[lastAvatar().coerceIn(AVATARS.indices)] }
    val line = fit.layout == CreateProfileFit.Layout.ROW_LINE
    val stage = LocalStage.current
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().contentAreaPadding(reach = FocusSpacing.PILL.reach(PILL_HEIGHT)), contentAlignment = Alignment.Center) {
        // Its headline and circles enter one after the other (docs/GUI.md, "Motion")
        EntranceScope {
            // Measured at its full height. Where no layout fits (the Retroid Mini, the Pocket Micro) it scrolls in the area, the last resort
            // (L12), as the device page does: the focused avatar or pill is brought into view with the focus air from the cut edges (L13)
            val room = maxOf(CircleRowLayout.LOOK.reach(AVATAR_DIAMETER * stage.compactScale), FocusSpacing.PILL.reach(PILL_HEIGHT)) + FocusSpacing.AIR
            Column((if (fit.scrolls) Modifier.fillMaxSize().fadeEdges(stage, scroll, OVERFLOW_FADE, OVERFLOW_FADE).verticalScroll(scroll)
                    .padding(vertical = room.px) else Modifier.wrapContentHeight(unbounded = true)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(fit.gap.px)) {
                // Thor's lower screen at 130 %: the title alone (owner, 2026-12-15, prototype `build/focus-air-protos/profile`, C)
                Heading(title, note.takeIf { fit.note })
                RowGlideHost(
                    modifier = Modifier.padding(top = (fit.headGap - fit.gap).px),
                    ring = FocusRing(5f, 5f), corner = 999f, focusScale = 1.16f,
                    fill = null, glow = FocusGlow(26f, 70f, -16f),
                ) {
                    AvatarRow(rowsScroll) {
                        AVATARS.forEachIndexed { i, a ->
                            cell(i, a, Modifier.focusProperties {
                                if (i == 0) left = avatarFocus[AVATARS.lastIndex]
                                if (i == AVATARS.lastIndex) right = avatarFocus[0]
                                down = changeName
                            })
                        }
                    }
                }
                if (line) {
                    actionRow(Modifier.focusRequester(changeName).focusProperties { up = back() },
                        Modifier.focusRequester(create).focusProperties { up = back() }, fit.namePill)
                } else {
                    // Right from Change name goes on to Create / Save under it, as down does
                    nameRow(Modifier.focusRequester(changeName).focusProperties {
                        up = back()
                        right = create
                    }, fit.namePill)
                    createButton(Modifier.focusRequester(create).focusProperties { up = changeName })
                }
            }
        }
    }
}

/**
 * The avatar picker: 144 px circles in 184 px cells (a compact stage's at most 176) with 32 px between them (a compact stage 24). In today's
 * layout 8 columns, 2 rows of the 16 avatars. A row that does not fit between the status bar's ends does not shrink anything: it scrolls
 * sideways ([AvatarRow]; both rows of today's layout share one scroll state, so a column stays a column), the focused avatar lined up with
 * the DELOS logo and the cut ends fading. A compact stage takes 4 columns instead.
 */
private const val AVATAR_GAP = 32f
private const val COMPACT_AVATAR_GAP = 24f
private const val AVATAR_DIAMETER = CreateProfileFit.AVATAR
private const val AVATAR_CELL = 184f

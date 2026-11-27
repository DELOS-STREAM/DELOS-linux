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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.stringResource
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
import com.limelight.shell.ui.FocusGap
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
import com.limelight.shell.ui.ScrollRow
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

/** First launch: platform wiring around the shared original DELOS composition. */
@Composable
fun BootScreen(onBegin: () -> Unit, onSkip: (() -> Unit)?) {
    val canGoBack = (LocalShell.current.screen as? Screen.Boot)?.back != null
    PublishCompanionPage(remember(canGoBack) { BootPage(canGoBack) })
    BootContent(
        stringResource(R.string.firstrun_boot_tagline),
        stringResource(R.string.firstrun_boot_begin),
        stringResource(R.string.firstrun_boot_skip),
        onBegin, onSkip,
    )
}

/**
 * `#scr-create`: an avatar in circles and a name. [editing] changes the current profile ([initial])
 * instead of creating one.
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
    // A compact stage is too narrow for eight avatars across: four, in more rows (the column scrolls). A stage that is not compact but
    // narrower than the row (1500 to 1800 px) keeps the sizes and scrolls the two rows of eight sideways together, with an edge fade
    val stage = LocalStage.current
    val columns = if (stage.compact) COMPACT_AVATAR_COLUMNS else AVATAR_COLUMNS
    val rowsScroll = rememberScrollState()
    val avatarFocus = remember { List(AVATARS.size) { FocusRequester() } }
    val changeName = remember { FocusRequester() }
    val create = remember { FocusRequester() }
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
    CenterColumn(gap = CREATE_PROFILE.gap, minGap = CREATE_PROFILE.minGap) {
        Heading(
            stringResource(if (editing) R.string.firstrun_create_edit_title else R.string.firstrun_create_new_title),
            stringResource(if (editing) R.string.firstrun_create_edit_note else R.string.firstrun_create_new_note),
        )
        // All avatars in rows of AVATAR_COLUMNS. Up and down move spatially; left at the start of a row and
        // right at its end continue in the previous and the next row (and wrap from the first to the last).
        RowGlideHost(
            ring = FocusRing(5f, 5f), corner = 999f, focusScale = 1.16f,
            fill = null, glow = FocusGlow(26f, 70f, -16f),
        ) {
        // A compact stage keeps a focused avatar's ring off the name of the avatar above it
        val rowGap = if (stage.compact) maxOf(26f * stage.compactScale, CircleRowLayout.rowGap(AVATAR_DIAMETER * stage.compactScale)) else 26f
        val cells: @Composable (List<IndexedValue<Avatar>>) -> Unit = { row ->
            row.forEach { (i, a) ->
                val wrap = Modifier.focusProperties {
                    if (i % columns == 0) left = avatarFocus[(i - 1 + AVATARS.size) % AVATARS.size]
                    if (i % columns == columns - 1 || i == AVATARS.lastIndex) right = avatarFocus[(i + 1) % AVATARS.size]
                }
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
                )
            }
        }
        Column(Modifier.rowNavGrid(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(rowGap.px)) {
            AVATARS.withIndex().chunked(columns).forEach { row ->
                if (stage.compact) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.px), verticalAlignment = Alignment.Top) { cells(row) }
                } else {
                    // Both rows share one scroll state, so a column stays a column; the row keeps AVATAR_MARGIN at both ends whether it scrolls or not
                    ScrollRow(
                        Modifier.fillMaxWidth(), gap = AVATAR_GAP, centered = true, edge = AVATAR_MARGIN, focusMargin = CircleRowLayout.FOCUS_MARGIN,
                        bleed = CircleRowLayout.GLOW_ROOM, minPad = AVATAR_MARGIN, scroll = rowsScroll,
                    ) { cells(row) }
                }
            }
        }
        }
        // The name as it is (not an input) and the button that opens the dialog; D-pad: avatars, Change name, Create / Save
        Row(horizontalArrangement = Arrangement.spacedBy((if (stage.compact) Compact.BUTTON_GAP else 24f).px), verticalAlignment = Alignment.CenterVertically) {
            ValuePill(stringResource(R.string.firstrun_create_name_label), name, Symbols.BADGE, placeholder = stringResource(R.string.firstrun_create_name_placeholder))
            PillButton(stringResource(R.string.firstrun_create_change_name), Symbols.EDIT, askName, Modifier.focusRequester(changeName))
        }
        PillButton(stringResource(if (editing) R.string.firstrun_create_save else R.string.firstrun_create_create), Symbols.CHECK, submit, Modifier.focusRequester(create), primary = true)
    }
}

/**
 * The avatar picker: 8 columns of 144 px circles in 184 px cells with 32 px between them, 2 rows of the 16 avatars (eight cells and seven
 * gaps are 1696 px of the 1920 px stage). A row keeps [AVATAR_MARGIN] on each side (48 px, and the 4 px a focused edge circle's ring
 * reaches beyond its cell), so a stage narrower than 1800 px does not shrink anything: both rows become a [ScrollRow] that share one scroll
 * state (a column stays a column), with an edge fade where more avatars continue and the focused avatar scrolled into view with the next one
 * peeking in. A compact stage takes [COMPACT_AVATAR_COLUMNS] columns instead.
 */
private const val AVATAR_COLUMNS = 8
private const val AVATAR_GAP = 32f
private const val AVATAR_MARGIN = 52f
private const val COMPACT_AVATAR_COLUMNS = 4
private const val AVATAR_DIAMETER = 144f
private const val AVATAR_CELL = 184f

/**
 * The gap of the create-profile column (prototype: 40): a compact stage scales it, but Change name and Create / Save (pills) keep the
 * focus rule's apart.
 */
internal val CREATE_PROFILE = FocusGap(FocusSpacing.PILL, PILL_HEIGHT, 40f)

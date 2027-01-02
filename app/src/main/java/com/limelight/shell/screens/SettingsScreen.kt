package com.limelight.shell.screens

import androidx.compose.ui.unit.IntOffset
import com.limelight.shell.ui.GlassRole
import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.FocusColumn
import com.limelight.shell.ui.BreathAnchor
import com.limelight.shell.ui.breathingItem
import com.limelight.shell.ui.breathingSpace
import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.FocusBreath
import com.limelight.shell.settings.withAutoAudio
import com.limelight.shell.platform.LocalActivity
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import com.limelight.shell.ui.compactScale
import com.limelight.shell.ui.impactLegendWidth
import kotlin.math.roundToInt
import com.limelight.shell.ui.SETTING_LIST_ROOM
import com.limelight.shell.ui.SETTING_ROWS
import com.limelight.shell.ui.FocusRow
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.ContentArea
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.settingListViewport
import com.limelight.shell.ui.FocusGlow
import com.limelight.shell.ui.FocusRing
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import com.limelight.shell.ui.fadeMask
import com.limelight.shell.ui.edgeShows
import com.limelight.shell.ui.focusRoom
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.shell.LocalLibrary
import com.limelight.shell.companion.CompanionHelp
import com.limelight.shell.companion.HelpBackdrop
import com.limelight.shell.companion.HelpSwatch
import com.limelight.shell.companion.PublishCompanionHelp
import com.limelight.shell.companion.companionShowsHelp
import com.limelight.shell.companion.helpShort
import com.limelight.shell.companion.settingValue
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.settingsSide
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.data.Pc
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.ControlsPages
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingsPage
import com.limelight.shell.settings.SettingsCapabilities
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.impact
import com.limelight.shell.settings.choiceLabel
import com.limelight.shell.settings.nextSettingChoice
import com.limelight.shell.settings.pyroWaveRecommendedBitrateKbps
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.settings.Startup
import com.limelight.shell.settings.StreamSettingsStore
import com.limelight.binding.video.AmbientSettings
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.AutoScrollingHelp
import com.limelight.shell.ui.ControllerGlyphs
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GlyphRole
import com.limelight.shell.ui.shoulderBadge
import com.limelight.shell.ui.shoulderName
import com.limelight.shell.ui.FocusTransferTarget
import com.limelight.shell.ui.rememberFocusTransfer
import com.limelight.shell.ui.pointerTap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.cpx
import com.limelight.shell.ui.LocalRowValueUnder
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.glassPanel
import com.limelight.shell.ui.targetPx
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.HeroBitmaps
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalSelectionPill
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.selectionPillTarget
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.ui.popEnter
import com.limelight.shell.ui.popExit
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.rememberMarginBringIntoView
import com.limelight.shell.ui.rememberFocusedListNavigation
import com.limelight.shell.ui.focusedListBoundary
import com.limelight.shell.ui.focusedListRow
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.ImpactLegend
import com.limelight.shell.ui.ImpactLegendSentence
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.SettingRow
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.TextFieldPill
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.fadeEdges
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.rowNavGrid
import com.limelight.shell.ui.smoothWheelScrolling
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

/** Cycles an enum by [dir] steps. */
inline fun <reified E : Enum<E>> E.step(dir: Int): E {
    val all = enumValues<E>()
    return all[Math.floorMod(ordinal + dir, all.size)]
}

/** What the settings of one platform list: its [rows] with the [values] behind them, the [note] shown while no row has the focus (null: each tab's own) and what a row says under its name ([hints]). */
internal class SettingsContent(val rows: List<SettingsItem>, val values: Map<String, *>, val note: String? = null, val hints: Map<String, String?> = emptyMap())

/**
 * The settings of the platform [screen] belongs to ([settingsSide]), or their search: the one screen for a PC, a PlayStation and an XBOX, with
 * the same tabs, sections and pages ([com.limelight.shell.settings.SettingsLayout]); each shows the rows it has ([com.limelight.shell.settings.SettingScopes]).
 * A header with the tabs, the scrolling rows and the description panel.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    screen: Screen,
    appearance: Appearance,
    update: ((Appearance) -> Appearance) -> Unit,
    startup: Startup,
    updateStartup: ((Startup) -> Startup) -> Unit,
    pcs: List<Pc>,
    profiles: ProfileStore,
) {
    val shell = LocalShell.current
    val res = textResources()
    // The catalog is read in the language of these resources
    profiles.catalog.refresh(res)
    val side = screen.settingsSide ?: PlatformSide.PC
    val at = shell.settings(side)
    val search = screen == Screen.SettingsSearch || screen is Screen.PsSettingsSearch || screen == Screen.XboxSettingsSearch
    // The settings themselves, to come back to from a screen opened here
    val home: Screen = if (search) screen.back!! else if (screen is Screen.PsSettings) Screen.PsSettings(screen.ps5) else if (screen is Screen.XboxSettings) Screen.XboxSettings() else screen
    val native = nativeSettings(appearance, update, startup, updateStartup, pcs, profiles.settings(), side, home)
    val content = when (home) {
        is Screen.PsSettings -> com.limelight.shell.ps.playStationSettings(profiles, home.ps5, home)
        is Screen.XboxSettings -> if (com.limelight.shell.xbox.XBOX_BUILT) com.limelight.shell.xbox.xboxSettings(profiles, home, search) else return
        else -> pcSettings(profiles, pcs)
    }
    val pages = remember(side) { ControlsPages.on(side) }
    val all = (native + content.rows).filter { com.limelight.shell.settings.SettingScopes.on(it.key, side) }
        .sortedBy { com.limelight.shell.settings.SettingsLayout.order(it.key) }
    val profile by profiles.profiles.collectAsStateWithLifecycle()
    val scopes = rememberSettingsScopes(side, all)
    val place = at.place
    // Hold focus while a tab's eager list is replaced, then assign its intended row silently.
    val focusTransfer = rememberFocusTransfer()
    val openPage = { page: SettingsPage ->
        focusTransfer.request()
        at.focus = null
        place.open(page)
    }
    // Controls lists its subpages (ControlsPages); each says its main values under its name
    fun entry(page: SettingsPage): SettingsItem {
        val line = pageLine(res, page) { key -> all.firstOrNull { it.key == key }?.value }
        return SettingsItem(page.entry, SettingsTab.CONTROLS, "", page.icon, res.getString(page.label), res.getString(page.help), RowValue.Action { openPage(page) },
            detail = pageHelp(res, page, line), line = line.ifEmpty { null })
    }
    if (search) {
        val entries = PagedRows(all.filter { it.tab == SettingsTab.CONTROLS }, { it.key }, pages, null, false, { page, _ -> entry(page) }, { it.first() }).list
        val searched = (entries + all).sortedBy { it.tab }
        var found by remember { mutableStateOf<String?>(null) }
        searched.firstOrNull { it.key == found }?.let { PublishCompanionHelp(settingsHelp(it.tab, it, side, content.note, scopes.line(it), appearance, null)) }
        SettingsSearch(searched.map { item ->
            item.searchEntry(res, pages, scopes.badges(item.key)) {
                at.open(item.key)
                shell.navigate(home)
            }
        }, onFocused = { found = it })
        return
    }
    SettingsTabs(home, at, pages, all, content, scopes, appearance, focusTransfer, ::entry)
}

/**
 * The tabs of a settings screen ([home], standing [at]) over its rows [all]. Apart from [SettingsScreen], which reads every setting for them, so
 * a tab composes what it shows alone; and what changes at the press itself (the header, the turn, the focus on its way) reads the selected tab in
 * scopes of its own, so the old content, about to leave, is not composed once more (docs/gui/PERFORMANCE.md).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsTabs(
    home: Screen, at: com.limelight.shell.settings.SettingsAt, pages: List<SettingsPage>, all: List<SettingsItem>, content: SettingsContent,
    scopes: SettingsScopes, appearance: Appearance, focusTransfer: com.limelight.shell.ui.FocusTransfer, entry: (SettingsPage) -> SettingsItem,
) {
    val shell = LocalShell.current
    val res = textResources()
    val feedback = LocalFeedback.current
    val side = home.settingsSide ?: PlatformSide.PC
    val place = at.place
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    // Keep the section heading (including its padding and the top fade) above its first row.
    // A smaller margin stops short of the list's start when moving up with the controller.
    // The header, L1 / R1 and taps follow the selected tab at once; the content, its focus and its help the one it shows, which turns
    // to the selected one (TabTurn: the old content leaves, the new one comes in)
    // A tab is there while it has a row
    val shownTabs = SettingsTab.entries.filter { tab -> all.any { it.tab == tab } }
    val selected = { at.tab.takeIf { it in shownTabs } ?: shownTabs.first() }
    val turn = rememberSettingsTurn({ it.ordinal }, SettingsTab.entries.size) { SettingsView(selected(), place.page) }
    val shown = turn.shown
    val tab = shown.tab
    // Group sections so a category split across tabs still has one heading per tab.
    val paged = PagedRows(all.filter { it.tab == tab }.groupBy { it.section }.values.flatten(), { it.key },
        if (tab == SettingsTab.CONTROLS) pages else emptyList(), shown.page, place.advanced, { page, _ -> entry(page) }) { hidden ->
        val names = hidden.map { it.label }
        SettingsItem(SettingsPage.ADVANCED, tab, "", Symbols.ADVANCED, res.getString(R.string.debug_advanced_label), advancedLine(names),
            RowValue.Toggle(place.advanced) { place.advanced = it }, detail = advancedHelp(res, names), line = advancedLine(names))
    }
    val rows = paged.shown
    // The focused row is read only where it shows (its help, the search circle's way back): a focus move recomposes those, not the whole
    // screen, which rebuilds every setting of every tab (docs/gui/PERFORMANCE.md)
    val focusedKey = remember(shown) { mutableStateOf<String?>(null) }
    val currentFocusedKey by rememberUpdatedState(focusedKey)
    DisposableEffect(shell) {
        val handler: () -> Unit = {
            at.focus = currentFocusedKey.value
            feedback.play(Cue.OPEN)
            shell.navigate(when (home) {
                is Screen.PsSettings -> Screen.PsSettingsSearch(home.ps5)
                is Screen.XboxSettings -> Screen.XboxSettingsSearch
                else -> Screen.SettingsSearch
            })
        }
        shell.onSettingsSearch = handler
        onDispose { if (shell.onSettingsSearch === handler) shell.onSettingsSearch = null }
    }
    PageBack(place) {
        focusTransfer.request()
        at.focus = place.close()
    }
    val navigation = key(shown) { rememberFocusedListNavigation(rows.map { it.key }) }
    val scroll = remember(shown) { ScrollState(0) }
    val compact = stage.shape == StageShape.COMPACT
    val room = SettingsLayout.listRoom(compact) * k
    fun heading(key: String): RowHeading? = if (tab != SettingsTab.CONTROLS) sectionHeading(res, key) else paged.page?.let { pageHeading(res, it, key) }
    val headed = firstOfSections(paged.list.map { it.key }, ::heading)
    val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = k, toEnds = true) { if (focusedKey.value in headed) SettingsLayout.headingRoom(compact) * k else 0f }
    // No row to focus while the old content leaves: the focus waits in the transfer holder for the new one
    val target = { if (shown != SettingsView(selected(), place.page)) null else at.focus?.takeIf { id -> rows.any { it.key == id } } ?: rows.firstOrNull()?.key }
    LandingFocus(shown, target, navigation)
    val step by rememberUpdatedState { dir: Int ->
        focusTransfer.request()
        at.focus = null
        place.leave()
        at.tab = shownTabs[Math.floorMod(shownTabs.indexOf(selected()) + dir, shownTabs.size)]
        feedback.play(Cue.TAB)
    }
    DisposableEffect(shell) {
        val handler: (Int) -> Unit = { dir -> step(dir) }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    val margin = SettingsLayout.margin(stage)
    val selectTab: (SettingsTab) -> Unit = { next ->
        if (next != selected()) {
            focusTransfer.request()
            at.focus = null
            place.leave()
            at.tab = next
        } else target()?.let {
            feedback.silenceNextFocus()
            navigation.requester(it).requestFocus()
        }
    }
    // The tabs, each with its label (SettingsHeader scrolls them where they do not fit)
    val tabs = remember(shownTabs, res) { shownTabs.map { HeaderTab(it.icon, it.label(res)) } }
    val list: @Composable (Modifier) -> Unit = { listModifier ->
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, com.limelight.shell.ui.LocalEntranceStagger provides com.limelight.shell.ui.rememberEntranceStagger(shown)) {
            key(shown) {
                // One ring glides between the rows; the host carries the list's weight and its viewport (room at the sides for the plate's glow,
                // edges that fade while rows continue behind them), so the ring fades with the rows
                com.limelight.shell.ui.SettingRowList(listModifier.settingListViewport(stage, scroll, SettingsLayout.listFade(compact))) {
                    Column(Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                        .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = 14.px, bottom = 140.px),
                        verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
                        val laidOut = com.limelight.shell.ui.stagedRows(shown, paged.list.size) { val first = target(); rows.indexOfFirst { it.key == first } }
                        SettingsRows(paged, { it.key }, { row -> heading(row.key) },
                            place.advanced, laidOut, { focusedKey.value }) { row, at ->
                            SettingsItemRow(row, at.focusedListRow(navigation, row.key),
                                hint = content.hints[row.key], scopes = scopes.badges(row.key)) { focusedKey.value = row.key }
                        }
                    }
                }
            }
        }
    }
    // On a dual-screen device the second panel shows the focused row's description, large; the list then has the room of the panel (docs/DUAL_SCREEN.md)
    val previewShown by remember(focusedKey) { derivedStateOf { focusedKey.value in GAME_BACKGROUND_ROWS } }
    val backgroundPreview = if (previewShown) rememberBackgroundPreview(appearance) else null
    if (!com.limelight.shell.ui.rememberTv()) FocusedRow(rows, focusedKey) { focused -> PublishCompanionHelp(settingsHelp(tab, focused, side, content.note, scopes.line(focused), appearance, backgroundPreview)) }
    // The companion's help is never empty (settingsHelp), so only the window decides
    val hideDescription = companionShowsHelp()
    // The header row (SettingsHeader): the title, the tabs and the search circle; the tabs give way while the circle has the focus
    val searchBreath = remember { FocusBreath() }
    val listTop = SettingsLayout.listTop(stage)
    val bottom = SettingsLayout.bottom(stage)
    Box(Modifier.fillMaxSize()) {
        FocusTransferTarget(focusTransfer, holds = { turn.leaving })
        HeaderScope {
            SettingsHeader(SettingsLayout.top(stage), tabs, shownTabs.indexOf(selected()), { selectTab(shownTabs[it]) },
                title = { SettingsTitle(place.page, selected().label(res)) }, buttonBreath = searchBreath, list = navigation) {
                SearchCircle(searchBreath, navigation, { focusedKey.value }) { shell.onSettingsSearch?.invoke() }
            }
        }
        if (compact) {
            // Compact: the list takes the full width and the description is a dock under it, so the focused row and its help are always on
            // screen together; where the dock leaves fewer than three whole rows the description stands beside the list instead, the value rows
            // stacked while any of them does not fit its name and its value on one line (SettingsFit, RowValueFit, RowStack)
            val rowsTop = listTop + 14f + SettingsLayout.SECTION_HEADING
            // The content under the header turns with the tab and switches it with a horizontal swipe (L16, tabSwipe)
            if (!hideDescription && SettingsFit.variant(stage, rowsTop) == SettingsFit.Variant.BESIDE) {
                Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px).tabSwipe(turn),
                    horizontalArrangement = Arrangement.spacedBy(SettingsFit.PANEL_GAP.px)) {
                    CompositionLocalProvider(LocalRowValueUnder provides true) { list(Modifier.weight(1f)) }
                    FocusedRow(rows, focusedKey) { focused ->
                        DescriptionPanel(tab, focused, content.note, scopes::line, Modifier.width(SettingsFit.panelWidth(stage).px).fillMaxHeight(), appearance, backgroundPreview, AmbientSettings.read(content.values), dock = false)
                    }
                }
            } else Column(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px).tabSwipe(turn),
                verticalArrangement = Arrangement.spacedBy(HelpDockLayout.LIST_GAP.px)) {
                list(Modifier.weight(1f).fillMaxWidth())
                if (!hideDescription) {
                    // Three whole rows under the first section's heading stay in view above the dock where the stage has the room; the dock
                    // takes what the list's longest help needs, up to that height, and the list takes the rest
                    val dockHeight = HelpDockLayout.height(stage.stageHeight, rowsTop, bottom, SettingsLayout.tallRow(stage))
                    FocusedRow(rows, focusedKey) { focused ->
                        DescriptionPanel(tab, focused, content.note, scopes::line, Modifier.fillMaxWidth().heightIn(max = dockHeight.px), appearance, backgroundPreview, AmbientSettings.read(content.values), dock = true, rows = paged.whole)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px).tabSwipe(turn),
                horizontalArrangement = Arrangement.spacedBy(56.px)) {
                list(Modifier.weight(1f))
                if (!hideDescription) FocusedRow(rows, focusedKey) { focused ->
                    DescriptionPanel(tab, focused, content.note, scopes::line, Modifier.width(SettingsFit.widePanel(stage).px), appearance, backgroundPreview, AmbientSettings.read(content.values), dock = false)
                }
            }
        }
    }
}

/** Gives the focus to the row [target] of the content [shown], silently, once it is laid out (null: to none yet). */
@Composable
private fun LandingFocus(shown: SettingsView<SettingsTab>, target: () -> String?, navigation: com.limelight.shell.ui.FocusedListNavigation<String>) {
    val window = LocalWindowInfo.current
    val feedback = LocalFeedback.current
    val row = target()
    LaunchedEffect(shown, row, navigation) {
        if (row != null) {
            snapshotFlow { window.isWindowFocused }.first { it }
            withFrameNanos { }
            withFrameNanos { }
            // Every target is laid out, even while the visual scroll is still catching up.
            feedback.silenceNextFocus()
            navigation.requester(row).requestFocus()
        }
    }
}

/**
 * [content] for the row of [rows] whose key [focusedKey] holds (null: none); reading it here, a focus move recomposes only this. On a TV
 * one frame after the focus: the move's first frame starts the ring's glide, the next lays out the help (docs/gui/PERFORMANCE.md).
 */
@Composable
private fun FocusedRow(rows: List<SettingsItem>, focusedKey: State<String?>, content: @Composable (SettingsItem?) -> Unit) {
    val key = if (com.limelight.shell.ui.rememberTv()) produceState(focusedKey.value, focusedKey) {
        snapshotFlow { focusedKey.value }.collect {
            if (it != value) withFrameNanos { }
            value = it
        }
    } else focusedKey
    content(rows.firstOrNull { it.key == key.value })
}

@Composable
private fun SettingsItemRow(item: SettingsItem, modifier: Modifier = Modifier, hint: String? = null, scopes: List<com.limelight.shell.ui.ValueScope> = emptyList(), focused: () -> Unit = {}) {
    if (item.attached) return AttachedRow(item, modifier, scopes, focused)
    SettingRow(item.icon, item.label, item.value, modifier,
        description = hint, enabled = item.enabled, onFocused = focused, impact = item.impact,
        beta = com.limelight.shell.settings.isBetaSetting(item.key),
        subtitle = item.line ?: com.limelight.shell.settings.settingSubtitle(textResources(), item.key), status = item.gpuFit?.takeIf { com.limelight.shell.settings.SettingsHelp.showsGpuFitDot(item.key) }?.state?.tone(),
        danger = item.key == com.limelight.shell.settings.IGNORE_LIMITS_KEY, scopes = scopes)
}

/**
 * A row hanging under the one before it ([SettingsItem.attached]): indented past the parent's icon and joined to it by a thin
 * rounded connector in a muted text color, so it reads as part of that setting rather than a setting of its own.
 */
@Composable
private fun AttachedRow(item: SettingsItem, modifier: Modifier, scopes: List<com.limelight.shell.ui.ValueScope>, focused: () -> Unit) {
    val colors = LocalDelosColors.current
    Row(modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.width(ATTACHED_INDENT.px).fillMaxHeight().drawBehind {
            val u = size.width / ATTACHED_INDENT
            val x = ATTACHED_STEM_X * u
            val mid = size.height / 2f
            val r = 18f * u
            val stroke = 2.5f * u
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(x, -ROW_GAP * u)
                lineTo(x, mid - r)
                quadraticTo(x, mid, x + r, mid)
                lineTo(size.width - 10f * u, mid)
            }
            drawPath(path, colors.text3.copy(alpha = .55f), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        })
        SettingRow(item.icon, item.label, item.value, Modifier.weight(1f), enabled = item.enabled, onFocused = focused, compact = true, scopes = scopes)
    }
}

/** How far an attached row is indented, and where its connector's stem runs: under the centre of the parent row's icon. */
private const val ATTACHED_INDENT = 76f
private const val ATTACHED_STEM_X = 44f

/** The settings list's gap between rows (SETTING_ROWS, 18): the connector starts in it, right under the parent row. */
private const val ROW_GAP = 18f

/**
 * The search circle of a settings header ([SettingsHeader]): [SettingsLayout.searchSize] across, a breathing item of the header row. The
 * controller reaches it with Up from the [list]'s first row ([FocusedListNavigation.exitUp]: it stands out of the list's beam) and Down
 * returns to the row focused last ([lastKey]), else the first.
 */
@Composable
internal fun <K : Any> SearchCircle(breath: FocusBreath, list: com.limelight.shell.ui.FocusedListNavigation<K>, lastKey: () -> K?, click: () -> Unit) {
    val size = SettingsLayout.searchSize(LocalStage.current)
    val requester = remember { FocusRequester() }
    list.exitUp = requester
    CircleIconButton(Symbols.SEARCH, stringResource(R.string.settings_screen_search),
        Modifier.size(size.px).breathingItem(FocusSpacing.PILL, breath = breath).focusRequester(requester).focusProperties {
            down = list.downTarget(lastKey())
        }, click = click)
}

/**
 * The previous / next hint beside a row of tabs for the button at [role]: named as the hint bar names it (the connected controller's
 * LB / RB, L1 / R1, L / R; the keyboard's [ and ]; a TV remote's Channel keys: [com.limelight.shell.ui.shoulderBadge]); its border sits
 * [SHOULDER_OUTSET] inside the room it takes. An input without a key for it, and touch without a gamepad, keep the badge's room, empty,
 * so the tabs stand still when the input changes.
 */
@Composable
internal fun ShoulderLabel(role: GlyphRole) {
    val colors = LocalDelosColors.current
    val badge = shoulderBadgeText(role)
    BasicText(shoulderRoomText(role),
        style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = SettingsLayout.TAB_SHOULDER.tpx),
        modifier = Modifier.padding(horizontal = SHOULDER_OUTSET.px).graphicsLayer { alpha = if (badge == null) 0f else 1f }
            .border(1.px, colors.line, RoundedCornerShape(12.px)).padding(horizontal = 14.px, vertical = 7.px))
}

/** The text of [ShoulderLabel] for [role] now (null: nothing to press), read from the one glyph source. */
private fun shoulderBadgeText(role: GlyphRole): String? =
    shoulderBadge(role, ControllerGlyphs.kind, ControllerGlyphs.family, ControllerGlyphs.remote, ControllerGlyphs.padConnected)

/** The text a [ShoulderLabel] is as wide as: its own, and while it shows nothing the button's name. */
internal fun shoulderRoomText(role: GlyphRole): String = shoulderBadgeText(role) ?: ControllerGlyphs.family.shoulderName(role)

/** The room outside the border of a [ShoulderLabel]: the visible ends of a tab row sit this far inside the row (stage px). */
internal const val SHOULDER_OUTSET = 10f

/**
 * A row of tabs between its L1 and R1 badges (a [com.limelight.shell.ui.SelectionPillHost]) at [y], placed by [TabRowLayout] on every
 * shape: exactly centred on the stage, or, when [centred] is false or the centred row would leave [left]..[right] (stage px: the content's
 * edges, less what a title or a button beside the row takes), with the R1 badge's edge exactly at [right]. A row wider than that room
 * scrolls inside it ([tabScroll]); no tab changes its size or its gaps.
 *
 * A row in a breathing group (docs/DESIGN_SYSTEM.md, "Breathing row") moves while its neighbour or one of its tabs has the focus, read each
 * frame while placing: [drop] stage px down (negative: up) from [y]. [breath] follows the focus of its tabs (a TV's). The settings family's
 * header row, with a title and a button beside the tabs, is [SettingsHeader].
 *
 * [between]: the row is on the status bar's line and [left]..[right] is the room between the bar's clusters ([TabRowLayout.between]).
 */
@Composable
internal fun TabRow(
    y: Float, height: Dp, left: Float, right: Float, centred: Boolean = true, drop: (() -> Float)? = null,
    breath: FocusBreath? = null, between: Boolean = false, content: @Composable () -> Unit,
) {
    val stage = LocalStage.current
    val scroll = rememberScrollState()
    com.limelight.shell.ui.SelectionPillHost(Modifier.offset { IntOffset(0, ((y + (drop?.invoke() ?: 0f)) * stage.dpPerPx * density).roundToInt()) }.layout { measurable, constraints ->
        val k = stage.dpPerPx * density
        val natural = measurable.maxIntrinsicWidth(constraints.maxHeight).toFloat()
        val placement = if (between) TabRowLayout.between(constraints.maxWidth.toFloat(), natural, SHOULDER_OUTSET * k, left * k, right * k)
        else TabRowLayout.place(constraints.maxWidth.toFloat(), natural, SHOULDER_OUTSET * k, left * k, right * k, centred, spill = stage.shape != com.limelight.shell.ui.StageShape.COMPACT)
        val row = measurable.measure(constraints.copy(minWidth = 0, maxWidth = placement.width.roundToInt().coerceAtMost(constraints.maxWidth)))
        layout(constraints.maxWidth, row.height) { row.place(placement.x.roundToInt(), 0) }
    }.height(height).tabScroll(scroll).then(if (breath != null) Modifier.breathingItem(TabFocus.LOOK, breath = breath) else Modifier), content = content)
}

/** How far a scrolling tab row fades at a cut edge (stage px): an anchored tab row's first slot starts there ([SettingsHeader]). */
internal const val TAB_SCROLL_FADE = 40f

/**
 * The scroll of a tab row that does not fit its room: the row keeps its tabs' sizes and gaps and scrolls, fading at the edge that has more
 * behind it ([TabPill] brings the selected tab into view). A row that fits is untouched: nothing to scroll, no fade. The scroll itself never
 * takes the focus (a scroll container does with a controller or keyboard): it draws no ring, so Up from the start screen's circles seemed to
 * lose the focus (Steam Deck); a tab that takes the focus (a TV's, [TabPill]) still does. The fade's mask cuts at its own edges, so on a TV
 * it reaches as far above and below the row as a focused tab's ring.
 */
@Composable
internal fun Modifier.tabScroll(scroll: ScrollState): Modifier {
    val stage = LocalStage.current
    val overflow = scroll.maxValue != Int.MAX_VALUE && scroll.maxValue > 0
    // Each end's fade and blur thin out with the scroll left to it and come back as the row leaves it (edgeShows)
    val shows = scroll.edgeShows()
    val ring = if (!com.limelight.shell.ui.rememberTv()) Modifier else Modifier.layout { measurable, constraints ->
        val room = kotlin.math.ceil(TabFocus.LOOK.peakReach(SettingsLayout.TABS_HEIGHT) * stage.dpPerPx * density).toInt()
        fun taller(height: Int) = if (height == androidx.compose.ui.unit.Constraints.Infinity) height else height + 2 * room
        val row = measurable.measure(constraints.copy(minHeight = taller(constraints.minHeight), maxHeight = taller(constraints.maxHeight)))
        val height = (row.height - 2 * room).coerceAtLeast(0)
        layout(row.width, height) { row.place(0, (height - row.height) / 2) }
    }
    return this.then(ring).then(
        if (overflow) Modifier.fadeMask(stage, vertical = false, startClear = 0f, startSolid = TAB_SCROLL_FADE, endSolid = TAB_SCROLL_FADE, endClear = 0f,
            startShow = shows.start, endShow = shows.end) else Modifier
    ).smoothWheelScrolling(scroll, vertical = false).focusProperties { canFocus = false }.horizontalScroll(scroll)
}

/**
 * A tab of a row switched with L1 / R1 (the settings categories, the artwork kinds). Tabs are touch only: they are never
 * focusable, so the D-pad and the stick pass over them (except on an Android TV, where they take the focus with a ring and a focused
 * tab shows its label), and the selected one is shown by the accent pill of the surrounding
 * [com.limelight.shell.ui.SelectionPillHost] with its ink's ([DelosColors.onFill]) icon and label, fading to the quiet
 * [DelosColors.text2] when another tab is selected. A tap squeezes the tab for a moment and plays the select cue. No tab row is an
 * exception, the start screen's `PC | PlayStation` switch neither (docs/DESIGN_SYSTEM.md, Tabs).
 */
@Composable
internal fun TabPill(
    icon: String?, label: String, selected: Boolean, modifier: Modifier, badge: Int = 0, collapse: Boolean = false, changeCue: Cue? = Cue.TAB,
    bringIntoView: Boolean = true,
    /** A quiet number after the label: how many the tab holds. */
    note: String? = null,
    /** The tab's padding at each end, stage px. */
    padding: Float = 25f, onClick: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val feedback = LocalFeedback.current
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = remember(context) { com.limelight.shell.ui.isTvDevice(context) }
    var focused by remember { mutableStateOf(false) }
    // Inside a SelectionPillHost the selected tab's accent pill is the host's, gliding between the tabs
    val hosted = LocalSelectionPill.current != null
    val fade = if (reduced) snap<Color>() else tween(Motion.FADE, easing = Motion.Ease)
    val contentColor = animateColorAsState(if (selected) colors.onFill else if (focused) colors.text else colors.text2, fade, label = "tabContent")
    val currentClick by rememberUpdatedState(onClick)
    // In a row that scrolls (TabRow) the selected tab is brought into view with 56 px to spare, out of the fade at the cut edges
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val spare = 56f * k
    // (an anchored tab row, [SettingsHeader], glides the selected tab to its first slot itself)
    LaunchedEffect(selected, size) {
        if (bringIntoView && selected && size.width > 0) requester.bringIntoView(androidx.compose.ui.geometry.Rect(-spare, 0f, size.width + spare, size.height.toFloat()))
    }
    Row(
        // A focused tab grows by its focus scale and draws its ring outside (about 10 px each side): on a TV, where tabs take the focus,
        // that room is always there ([TabFocus.TV_PAD]); opening it at each step pushed every other tab aside (owner, 2026-12-24)
        (if (tv) Modifier.padding(horizontal = TabFocus.TV_PAD.px) else Modifier)
            .then(modifier)
            .selectionPillTarget(selected)
            .bringIntoViewRequester(requester)
            .onSizeChanged { size = it }
            .then(
                // An Android TV's remote may have no L1 / R1 stand-in, so the tabs take the focus there; everywhere else they are touch only
                if (tv) Modifier.focusEffects(
                    onClick = { currentClick() },
                    corner = 999f,
                    focusScale = TabFocus.LOOK.scale,
                    ring = FocusRing(TabFocus.LOOK.band, TabFocus.LOOK.outset),
                    glow = FocusGlow(offsetY = 4f, blur = 16f, spread = -4f),
                    clickCue = if (selected) null else changeCue,
                    onFocusChange = { focused = it },
                ) else Modifier.pointerTap(999f, cue = if (selected) null else changeCue) { currentClick() }
            )
            .clip(CircleShape)
            .then(if (selected && !hosted) Modifier.background(colors.fill) else Modifier)
            .semantics {
                role = Role.Tab
                this.selected = selected
                onClick { if (!selected) changeCue?.let(feedback::play); currentClick(); true }
            }
            .height(targetPx(SettingsLayout.TABS_HEIGHT)).padding(horizontal = (if (collapse && !selected && !focused) 18f else padding).cpx),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Icon, label and count 14 px apart; each gap belongs to what follows it, so the count's gap comes and goes with the count
        val gap = 14.px
        // A tab without an icon is its label alone (the device benchmark's frame rates)
        if (icon != null) Symbol(icon, SettingsLayout.TAB_ICON.tpx, { contentColor.value }, filled = selected || focused)
        // A collapsed tab shows its icon alone until it is the selected or focused one
        val labelShown = !collapse || selected || focused
        if (labelShown) BasicText(label, color = { contentColor.value }, style = TextStyle(
            fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = SettingsLayout.TAB_LABEL.tpx),
            modifier = if (icon != null) Modifier.padding(start = gap) else Modifier)
        if (note != null) BasicText(note, Modifier.padding(start = 10.px), color = { contentColor.value }, style = TextStyle(fontFamily = Figtree, fontSize = 22.tpx, fontFeatureSettings = "tnum"))
        // The count of this tab's custom per-game settings (a quiet accent3 pill; dark on the selected tab's accent pill). It pops in and out
        // (popEnter / popExit, M1) while the tab opens or closes its room on the geometry spring, showing its last count while it leaves
        val shownBadge = remember { intArrayOf(badge) }
        if (badge > 0) shownBadge[0] = badge
        val room: FiniteAnimationSpec<IntSize> = if (reduced) snap() else spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, IntSize.VisibilityThreshold)
        AnimatedVisibility(
            visible = badge > 0,
            // Not clipped while the room opens: the pop springs a little past its size
            enter = popEnter(TransformOrigin.Center, reduced) + expandHorizontally(room, Alignment.Start, clip = false),
            exit = popExit(TransformOrigin.Center, reduced) + shrinkHorizontally(room, Alignment.Start, clip = false),
        ) {
            val badgeFill by animateColorAsState(if (selected) colors.onFill.copy(alpha = .16f) else colors.accent3.copy(alpha = .22f), fade, label = "tabBadgeFill")
            val badgeText by animateColorAsState(if (selected) colors.onFill else colors.accent3Text, fade, label = "tabBadgeText")
            BasicText("${if (badge > 0) badge else shownBadge[0]}", style = TextStyle(color = badgeText, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 16.tpx),
                modifier = Modifier.padding(start = if (icon != null || labelShown) gap else 0.px)
                    .clip(CircleShape).background(badgeFill).padding(horizontal = 9.px, vertical = 2.px))
        }
    }
}

@Composable
private fun DescriptionPanel(
    tab: SettingsTab, focused: SettingsItem?, note: String?, scope: (SettingsItem?) -> ScopeLine?, modifier: Modifier, appearance: Appearance, backgroundPreview: ImageBitmap?, ambient: AmbientSettings,
    /** The compact dock under the list; otherwise the panel beside it (16:9, or a compact stage's [SettingsFit.Variant.BESIDE]). */
    dock: Boolean,
    /** The rows of the list: the dock takes the height of the longest help among them ([HelpDock]). */
    rows: List<SettingsItem> = emptyList(),
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val compact = LocalStage.current.shape == StageShape.COMPACT
    // The help of [item] (null: the tab's); the dock measures it for every row of the list (HelpDock)
    val body: @Composable ColumnScope.(SettingsItem?) -> Unit = { item ->
        // The compact dock has no room between its icon and name: the benchmark's result opens its body
        if (dock) {
            item?.gpuFit?.let { GpuFitHelp(it) }
            scope(item)?.let { ScopeSentence(it, 23) }
        }
        BasicText(item?.detail?.takeIf { it.isNotBlank() } ?: note ?: tab.description(res),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (dock) 23 else 24).tpx, lineHeight = 1.45.em))
        if (item?.enabled == false) BasicText(stringResource(R.string.settings_screen_unavailable), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 18.tpx))
        val rowValue = item?.value
        if (rowValue is RowValue.Text) BasicText(rowValue.text,
            style = TextStyle(color = colors.accentText, fontFamily = Figtree, fontSize = 24.tpx, lineHeight = 1.3.em))
        // The palette's three colors, only for the palette row
        if (item?.key == "ui_palette") {
            Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
                listOf(colors.accent to R.string.settings_screen_palette_main, colors.accent2 to R.string.settings_screen_palette_secondary, colors.accent3 to R.string.settings_screen_palette_accent).forEach { (color, name) ->
                    // Compact: a third of a narrow panel at most (the panel beside the list), 120 px where there is the room
                    Column(if (compact) Modifier.weight(1f, fill = false) else Modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.px)) {
                        Box((if (compact) Modifier.widthIn(max = 120.cpx).fillMaxWidth().height(72.cpx) else Modifier.size(width = 120.cpx, height = 72.cpx))
                            .clip(RoundedCornerShape(18.px)).background(color).border(1.px, colors.line, RoundedCornerShape(18.px)))
                        BasicText(stringResource(name), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 18.tpx))
                    }
                }
            }
        }
        // The game on this screen's shape with the ambient look, for the Ambient mode rows
        if (item?.key in AmbientSettings.KEYS) AmbientPreview(ambient, appearance.reducedMotion)
        // A preview of the game background, only for the rows that change it
        if (item?.key in GAME_BACKGROUND_ROWS) {
            val hero = LocalShell.current.hero
            val image = backgroundPreview.takeIf { item == focused }
            // A tablet's panel (SettingsFit.tablet) shows it large, 16:9 at the panel's width
            val large = !dock && SettingsFit.tablet(LocalStage.current)
            Box(Modifier.fillMaxWidth().then(if (large) Modifier.aspectRatio(16f / 9f) else Modifier.height(150.cpx)).clip(RoundedCornerShape(20.px)).background(colors.bg2), contentAlignment = Alignment.Center) {
                if (appearance.heroBackground && hero != null) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = appearance.heroOpacity / 100f }) {
                        if (image != null) Image(image!!, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else PlaceholderArt(hero.hue, hero.hue2, hero.icon, Modifier.fillMaxSize(), glyphSize = 100f)
                    }
                }
                BasicText(stringResource(R.string.settings_native_hero_background_title), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx))
            }
        }
    }
    if (dock) {
        HelpDock(modifier, rows, focused, { item -> DockEntry(item?.icon ?: tab.icon, item?.label ?: tab.label(res), item?.key to item?.detail, item?.impact != null) },
            body = body)
        return
    }
    // What the three chips of the focused row mean: at the panel's bottom, right under the help on a compact stage's narrow panel
    val legend: @Composable ColumnScope.() -> Unit = { ImpactLegend() }
    SettingsHelpPanel(modifier, focused?.icon ?: tab.icon, focused?.key to focused?.detail, focused?.label ?: tab.label(res), focused?.gpuFit,
        body = {
            body(focused)
            if (compact && focused?.impact != null) ImpactLegend(wrap = true)
        },
        foot = legend.takeIf { !compact && focused?.impact != null },
        source = scope(focused)?.let { line -> { ScopeSentence(line, 24) } },
    )
}

/** The blurred game background as the rows that change it show it (the lens of the hero, rendered off the main thread). */
@Composable
private fun rememberBackgroundPreview(appearance: Appearance): ImageBitmap? {
    val hero = LocalShell.current.hero
    val blur = appearance.heroBlur
    // The dashboard's own crop: what is measured of the picture is kept by the game alone
    val area = com.limelight.shell.ui.HeroArea.of(LocalStage.current)
    val image by produceState<ImageBitmap?>(null, hero?.id, blur, area) {
        value = hero?.image?.let { source -> withContext(Dispatchers.Default) { HeroBitmaps.render(hero.id, source, blur, area) } }
    }
    return image
}

/** What the companion screen shows of the focused row: the pieces of [DescriptionPanel] as data. */
@Composable
private fun settingsHelp(tab: SettingsTab, focused: SettingsItem?, side: PlatformSide, note: String?, scope: ScopeLine?, appearance: Appearance, backgroundPreview: ImageBitmap?): CompanionHelp {
    val res = textResources()
    val colors = LocalDelosColors.current
    val hero = LocalShell.current.hero
    val rowValue = focused?.value
    val title = focused?.label ?: tab.label(res)
    val body = listOfNotNull(focused?.gpuFit?.text, focused?.detail?.takeIf { it.isNotBlank() } ?: note ?: tab.description(res)).joinToString("\n\n")
    return CompanionHelp(
        identity = focused?.key ?: "${side.name}:${tab.name}",
        side = side,
        icon = focused?.icon ?: tab.icon,
        title = title,
        body = body,
        short = helpShort(focused?.description, body, title),
        source = scope?.source(res),
        unavailable = focused?.enabled == false,
        notice = focused?.key == com.limelight.shell.companion.CompanionDim.KEY_ENABLED && (rowValue as? RowValue.Choice)?.label == res.getString(R.string.common_off),
        value = settingValue(res, rowValue),
        impact = focused?.impact,
        swatches = if (focused?.key == "ui_palette") listOf(
            HelpSwatch(colors.accent, res.getString(R.string.settings_screen_palette_main)),
            HelpSwatch(colors.accent2, res.getString(R.string.settings_screen_palette_secondary)),
            HelpSwatch(colors.accent3, res.getString(R.string.settings_screen_palette_accent)),
        ) else emptyList(),
        backdrop = if (focused?.key in GAME_BACKGROUND_ROWS) HelpBackdrop(
            res.getString(R.string.settings_native_hero_background_title), appearance.heroBackground && hero != null, backgroundPreview,
            hero?.hue ?: 0f, hero?.hue2 ?: 0f, hero?.icon.orEmpty(), appearance.heroOpacity / 100f,
        ) else null,
    )
}

/**
 * The compact stage's description: a glass dock under the list ([HelpDockLayout]: about a quarter of the stage's height) instead of the 520 px
 * panel on its right, so the focused row and its help are always on screen together. The header stays put: the icon disc, the name (one
 * line) and, while a row with impact chips is focused and there is room, their legend at the right. Everything else is ONE area under it
 * that scrolls as a whole (auto scrolling when it is long) and fades at an edge only while it continues behind it: [body] (the value's detail and
 * the help; per game the source box first), the legend when the header has no room for it, what its bars mean, then [footer].
 * The dock has ONE height per list, never one per row (lead's decision 2026-12-19): the smallest that holds the longest help of [rows] (each
 * row's scrolling area measured once at the dock's width, the tab's own help for nothing focused), or the height [modifier] allows
 * ([HelpDockLayout.height], given as a maximum) where that is less. Its top edge never moves while the focus walks the rows; a shorter help
 * leaves room under it, a longer one (only where the maximum cuts) scrolls. The list above takes what the dock does not need (L15).
 */
@Composable
internal fun <T> HelpDock(
    modifier: Modifier, rows: List<T>, shown: T?, entry: (T?) -> DockEntry,
    footer: (@Composable ColumnScope.() -> Unit)? = null, body: @Composable ColumnScope.(T?) -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val shape = RoundedCornerShape(28.px)
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx)
    val measurer = rememberTextMeasurer()
    val k = stage.dpPerPx * LocalDensity.current.density
    val legendWidth = impactLegendWidth()
    // Whether a row's legend sits at the right of its name in a dock [inner] stage px wide inside its padding; else it opens the body's end
    fun legendInHeader(e: DockEntry, inner: Float): Boolean =
        e.legend && HelpDockLayout.legendInHeader(inner, measurer.measure(e.title, titleStyle, maxLines = 1).size.width / k, legendWidth)
    // The scrolling area of a row: its body, the legend when the header has no room for it, what its bars mean, then the footer
    val area: @Composable ColumnScope.(T?, Boolean) -> Unit = { row, inHeader ->
        body(row)
        if (entry(row).legend) {
            if (!inHeader) ImpactLegend(sentence = false)
            ImpactLegendSentence()
        }
        footer?.invoke(this)
    }
    val all = remember(rows) { rows + listOf<T?>(null) }
    // The tallest area per inner width (window px), measured again only when what the rows say changes
    val fitKey = all.map { entry(it).let { e -> Triple(e.identity, e.title, e.legend) } }
    val tallest = remember(fitKey) { mutableMapOf<Int, Int>() }
    val padX = HelpDockLayout.PAD_X.px
    val head = (2f * HelpDockLayout.PAD_Y + HelpDockLayout.DISC + HelpDockLayout.BODY_GAP).px
    val spacing = 10.px
    val reduced = LocalReducedMotion.current
    val glide: FiniteAnimationSpec<IntSize> = if (reduced) snap() else spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, IntSize.VisibilityThreshold)
    SubcomposeLayout(modifier.animateContentSize(glide)) { c ->
        val inner = c.maxWidth - 2 * padX.roundToPx()
        val innerStage = inner / k
        val longest = tallest.getOrPut(inner) {
            all.withIndex().maxOf { (i, row) ->
                subcompose("fit" to i) {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing)) { area(row, legendInHeader(entry(row), innerStage)) }
                }.first().measure(Constraints(maxWidth = inner.coerceAtLeast(0))).height
            }
        }
        val height = minOf(c.maxHeight, head.roundToPx() + longest).coerceAtLeast(c.minHeight)
        val e = entry(shown)
        val dock = subcompose("dock") {
            val inHeader = legendInHeader(e, innerStage)
            Column(Modifier.glassPanel(colors.surface, shape)
                .border(1.px, colors.line, shape).padding(horizontal = HelpDockLayout.PAD_X.px, vertical = HelpDockLayout.PAD_Y.px),
                verticalArrangement = Arrangement.spacedBy(HelpDockLayout.BODY_GAP.px)) {
                Row(Modifier.height(HelpDockLayout.DISC.px), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(HelpDockLayout.DISC.px).clip(CircleShape).background(colors.fill), contentAlignment = Alignment.Center) {
                        Symbol(e.icon, 28.tpx, colors.onFill, filled = true)
                    }
                    BasicText(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = HelpDockLayout.TITLE_GAP.px), style = titleStyle)
                    if (inHeader) ImpactLegend(Modifier.padding(start = HelpDockLayout.LEGEND_GAP.px), sentence = false)
                }
                AutoScrollingHelp(e.identity, Modifier.weight(1f).fillMaxWidth(), spacing = 10f, edgeFade = HelpDockLayout.FADE) { area(shown, inHeader) }
            }
        }.first().measure(Constraints.fixed(c.maxWidth, height))
        layout(c.maxWidth, height) { dock.place(0, 0) }
    }
}

/** What a [HelpDock] shows of one row: its icon, its one-line name, what restarts its help's scroll, and whether its impact legend shows. */
internal class DockEntry(val icon: String, val title: String, val identity: Any?, val legend: Boolean)

/**
 * An action beside a compact stage's tab row (the settings' search, a game's Reset all): its icon alone in a glass circle, where the labelled
 * pill would not fit beside the tabs; [label] is what it says to accessibility. [modifier] places and sizes it.
 */
@Composable
internal fun CircleIconButton(icon: String, label: String, modifier: Modifier, clickCue: Cue? = null, click: () -> Unit) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    // The pills' ring and glow (a 70 px circle around the centre): it ends inside the 48 px margin beside the circle
    Box(modifier.focusEffects(onClick = click, corner = 999f, focusScale = 1.08f, ring = FocusRing(4f, 4f), glow = FocusGlow(18f, 50f, -12f), clickCue = clickCue, onFocusChange = { focused = it })
        .glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface, CircleShape).border(1.px, colors.line, CircleShape).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Symbol(icon, 30.tpx, colors.text, filled = focused)
    }
}

/** The glass panel on the right of the settings screens (520 stage px wide when the caller says so): 34 px corners, 44 px padding. */
@Composable
internal fun SettingsPanelFrame(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(34.px)
    Column(modifier.glassPanel(colors.surface, shape)
        .border(1.px, colors.line, shape).settingsPanelPadding(),
        verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px), content = content)
}

/**
 * The padding inside a description panel: 44 px on every side; the narrow panel beside a compact list ([SettingsFit.Variant.BESIDE])
 * scales it with the stage and keeps 36 px at the sides.
 */
@Composable
internal fun Modifier.settingsPanelPadding(): Modifier =
    if (LocalStage.current.shape == StageShape.COMPACT) padding(horizontal = SettingsPanelLayout.COMPACT_PAD_X.cpx, vertical = SettingsPanelLayout.PAD.cpx)
    else padding(SettingsPanelLayout.PAD.px)

/**
 * The description panel's icon disc: 120 px with the 64 px glyph; on a compact stage the disc scales with it and the glyph is 52. [size]
 * (stage px, [SettingsPanelLayout.disc]): smaller where the help needs the room, the glyph in proportion.
 */
@Composable
internal fun SettingsPanelDisc(icon: String, size: (() -> Float)? = null) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val compact = stage.shape == StageShape.COMPACT
    val full = SettingsPanelLayout.DISC * stage.compactScale
    val k = stage.dpPerPx * LocalDensity.current.density
    Box(
        (if (size == null) Modifier.size(SettingsPanelLayout.DISC.cpx) else Modifier.layout { measurable, _ ->
            val side = (size() * k).roundToInt()
            val placeable = measurable.measure(Constraints.fixed(side, side))
            layout(side, side) { placeable.place(0, 0) }
        }).clip(CircleShape).background(colors.fill),
        contentAlignment = Alignment.Center,
    ) {
        Symbol(icon, (if (compact) 52 else 64).tpx, colors.onFill, filled = true,
            modifier = if (size == null) Modifier else Modifier.graphicsLayer { val s = size() / full; scaleX = s; scaleY = s })
    }
}

/**
 * The description panel beside a list ([SettingsPanelFrame]: 16:9's 520 px panel, a compact stage's [SettingsFit.Variant.BESIDE] column) of
 * Settings, the PlayStation settings and the per-game settings. Only the icon disc stays put; the head (the benchmark's result [gpuFit], the
 * [title] and the per-game [source] box), [body] (the help) and [foot] (the chips' legend, the autosave note) are ONE area under it that
 * scrolls as a whole ([SettingsPanelLayout]), as the compact dock's body does, so a long name, verdict or source box never leaves the help
 * without room. While everything fits it looks as it always did: [foot] at the panel's bottom, nothing faded.
 *
 * Smaller before scrolling (L12): where the area overflows, the disc gives it the overflow down to [SettingsPanelLayout.DISC_MIN], gliding
 * there (at once with reduced motion); where even that does not fit (owner, 2026-12-19: the per-game panel on 4 in 4:3, PC and PlayStation
 * help on the Thor), the name moves beside that smallest disc ([SettingsPanelLayout.TITLE_GAP] apart, centred on each other); only what
 * still does not fit scrolls, from the top. The step is decided from what the area needs with the name above the smallest disc, measured
 * in either arrangement (the name beside the disc is never shorter than above it), so it never flips back and forth.
 */
@Composable
internal fun SettingsHelpPanel(
    modifier: Modifier, icon: String, identity: Any?, title: String, gpuFit: com.limelight.shell.settings.GpuFitNote?,
    body: @Composable ColumnScope.() -> Unit, foot: (@Composable ColumnScope.() -> Unit)?,
    source: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val full = SettingsPanelLayout.DISC * stage.compactScale
    val least = minOf(SettingsPanelLayout.DISC_MIN, full)
    // Measured from the content's natural height (head, body and foot without the foot's spacer) against the area, with the disc as large
    // as it is drawn now, so the target holds while the disc glides
    var content by remember { mutableIntStateOf(0) }
    var foots by remember { mutableIntStateOf(0) }
    var viewportPx by remember { mutableIntStateOf(0) }
    var titlePx by remember { mutableIntStateOf(0) }
    var headerPx by remember { mutableIntStateOf(0) }
    // The disc's size when the area was last measured: the area is what the panel leaves under that disc
    var measuredDisc by remember(full) { mutableFloatStateOf(full) }
    var beside by remember { mutableStateOf(false) }
    val hasFoot = foot != null
    // Above the name in the head: its padding, the gap after the benchmark's result or before the source box, the result's own padding
    val nameAbove = SettingsPanelLayout.TITLE_TOP + (if (gpuFit != null || source != null) SettingsPanelLayout.GAP else 0f) +
        (if (gpuFit != null) GPU_FIT_HELP_GAP else 0f)
    // What the area overflows with the name above the smallest disc (stage px): above, measured as drawn; beside, the header's room back in
    // the area (the frame's gap under it is the same either way), the name and what stands above it back in the head
    val overflowAtLeast by remember(full, k, hasFoot, nameAbove) {
        derivedStateOf {
            val needs = content + (if (hasFoot) foots else 0)
            when {
                viewportPx <= 0 -> 0f
                !beside -> (needs - viewportPx) / k + least - measuredDisc
                else -> (needs + titlePx - viewportPx - headerPx) / k + nameAbove + least
            }
        }
    }
    // Switched after the frame that measured it, as the disc's size follows its measured overflow
    val besideWanted = overflowAtLeast > 0f
    SideEffect { beside = besideWanted }
    val target by remember(full, k, hasFoot) {
        derivedStateOf {
            when {
                viewportPx <= 0 -> full
                beside -> least
                // A disc smaller than full left the area that much taller: the overflow with the full disc adds it back
                else -> SettingsPanelLayout.disc(full, (content + (if (hasFoot) foots else 0) - viewportPx) / k + (full - measuredDisc))
            }
        }
    }
    val disc = animateFloatAsState(target, if (LocalReducedMotion.current) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "panelDisc")
    val name: @Composable (Modifier) -> Unit = { m ->
        BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx), modifier = m)
    }
    SettingsPanelFrame(modifier) {
        if (beside) Row(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SettingsPanelLayout.TITLE_GAP.px)) {
            SettingsPanelDisc(icon) { disc.value }
            Box(Modifier.weight(1f).onSizeChanged { titlePx = it.height }) { name(Modifier) }
        } else SettingsPanelDisc(icon) { disc.value }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewportPx = it.height; measuredDisc = disc.value }) {
            val viewport = maxHeight
            AutoScrollingHelp(identity, Modifier.fillMaxSize(), spacing = 0f, edgeFade = SettingsPanelLayout.FADE, firstPause = SettingsPanelLayout.FIRST_PAUSE_MS) {
                // At least the area's height, so the foot rests at the bottom while everything fits and follows the help when it does not
                Column(Modifier.fillMaxWidth().heightIn(min = viewport)) {
                    Column(Modifier.onSizeChanged { content = it.height }) {
                        Column(verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px)) {
                            // The benchmark's result between the icon and the name (prototype variant A, owner 2026-12-13), clear of the icon
                            gpuFit?.let { GpuFitHelp(it, if (beside) Modifier else Modifier.padding(top = GPU_FIT_HELP_GAP.px)) }
                            if (!beside) name(Modifier.padding(top = SettingsPanelLayout.TITLE_TOP.px))
                            source?.invoke(this)
                        }
                        Column(Modifier.padding(top = SettingsPanelLayout.HELP_TOP.px), verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px), content = body)
                    }
                    if (foot != null) {
                        Spacer(Modifier.weight(1f))
                        Column(Modifier.padding(top = SettingsPanelLayout.FOOT_GAP.px).onSizeChanged { foots = it.height },
                            verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px), content = foot)
                    }
                }
            }
        }
    }
}

/**
 * Controller letter picker and typed search share one query and jump to the exact settings row (the PC and the PlayStation settings). [onFocused] gets the
 * key of the result the focus is on, null when the query changes (the companion screen shows that row's help).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SettingsSearch(all: List<SettingsSearchEntry>, onFocused: (key: String?) -> Unit = {}) {
    val res = textResources()
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val field = rememberTextFieldState()
    val query = field.text.toString()
    val first = remember { FocusRequester() }
    InitialFocus(first)
    val results = searchEntries(res, all, query)
    val focusedResult by rememberUpdatedState(onFocused)
    LaunchedEffect(query) { focusedResult(null) }
    val compact = stage.shape == StageShape.COMPACT
    val margin = SettingsLayout.margin(stage)
    // The widest result name or place as drawn (stage px): a non-compact stage keeps the results beside the picker only where they fit
    // (LetterPicker.beside), else they go under it as on a compact stage
    val measurer = rememberTextMeasurer()
    val stagePx = stage.dpPerPx * LocalDensity.current.density
    val nameStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx)
    val placeStyle = TextStyle(fontFamily = Figtree, fontSize = 21.tpx)
    val widest = if (compact) 0f else remember(all.size, stagePx, nameStyle, placeStyle) {
        all.maxOfOrNull { e ->
            maxOf(measurer.measure(e.label, nameStyle, maxLines = 1, softWrap = false).size.width,
                measurer.measure(dotJoin(res, e.place, e.section), placeStyle, maxLines = 1, softWrap = false).size.width) / stagePx
        } ?: 0f
    }
    val stacked = compact || !LetterPicker.beside(stage.stageWidth, margin, widest)
    val keys = stringResource(R.string.settings_screen_search_letters)
    val type: (Char) -> Unit = { letter -> field.setTextAndPlaceCursorAtEnd((query + letter.lowercaseChar()).take(80)) }
    val space = { field.setTextAndPlaceCursorAtEnd((query + " ").take(80)) }
    val delete = { field.setTextAndPlaceCursorAtEnd(query.dropLast(1)) }
    val clear = { field.clearText() }
    val countStyle = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx)
    val count = pluralStringResource(R.plurals.settings_screen_search_count, results.size, results.size)
    // The results: in the compact arrangement they are under the picker, so Up from the first one goes back to it
    val list: @Composable () -> Unit = {
        if (results.isEmpty()) BasicText(stringResource(R.string.settings_screen_search_none), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx))
        key(query) {
            // At most 110 entries (77 visible catalog rows + 33 native rows): keep
            // every neighbour composed while the animated scroll catches up.
            val navigation = rememberFocusedListNavigation(results.map { it.key }, allowUpExit = stacked)
            val scroll = remember { ScrollState(0) }
            val room = SettingsLayout.listRoom(stacked) * stagePx
            val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = stagePx)
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                com.limelight.shell.ui.SettingRowList(Modifier.fillMaxSize().settingListViewport(stage, scroll, SettingsLayout.listFade(stacked))) {
                    Column(
                        Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                            .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = SettingsLayout.SEARCH_LIST_TOP.px, bottom = 48.px),
                        verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px),
                    ) {
                        results.forEach { item ->
                            key(item.key) {
                                SettingRow(item.icon, item.label, RowValue.Action(item.open), Modifier.focusedListRow(navigation, item.key),
                                    description = dotJoin(res, item.place, item.section), scopes = item.scopes,
                                    beta = com.limelight.shell.settings.isBetaSetting(item.key),
                                    subtitle = com.limelight.shell.settings.settingSubtitle(res, item.key), onFocused = { focusedResult(item.key) })
                            }
                        }
                    }
                }
            }
        }
    }
    if (stacked) {
        // Compact (and a full-size stage whose results' column would cut them): no title and no squeezed grid. The field with the count
        // beside it, the letters as two rows of full-size keys that scroll sideways together (Delete and Clear stay put at their right),
        // and the results under them at the full width
        val fieldBreath = remember { FocusBreath() }
        val k = stagePx
        Column(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = SettingsLayout.top(stage).px, bottom = SettingsLayout.bottom(stage).px)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextFieldPill(field, Symbols.SEARCH, placeholder = stringResource(R.string.settings_screen_search_placeholder), maxLength = 80,
                    width = stage.stageWidth - 2 * margin - SettingsLayout.SEARCH_COUNT_ROOM, breath = fieldBreath)
                BasicText(count, maxLines = 1, style = countStyle.copy(textAlign = TextAlign.End), modifier = Modifier.weight(1f))
            }
            // The gap under the field breathes: it opens while the field has the focus (docs/DESIGN_SYSTEM.md, "Breathing row")
            Spacer(
                Modifier.breathingSpace(k, horizontal = false) { LetterPicker.COMPACT_FIELD_TO_KEYS.opening(fieldBreath.progress, 0f) }
                    .height(LetterPicker.COMPACT_FIELD_TO_KEYS.rest.px),
            )
            CompactLetterPicker(keys, first, type, space, delete, clear)
            // The list's own room above its first row is part of the gap under the keys
            Spacer(Modifier.height((LetterPicker.COMPACT_KEYS_TO_RESULTS.gap - SettingsLayout.SEARCH_LIST_TOP).px))
            Column(Modifier.weight(1f)) { list() }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = SettingsLayout.top(stage).px, bottom = SettingsLayout.bottom(stage).px)) {
        BasicText(stringResource(R.string.settings_screen_search_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx))
        BasicText(stringResource(R.string.settings_screen_search_hint), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx), modifier = Modifier.padding(top = 14.px, bottom = 32.px))
        Row(horizontalArrangement = Arrangement.spacedBy(LetterPicker.RESULTS_GAP.px), modifier = Modifier.weight(1f)) {
            SearchPicker(field, keys, first, type, space, delete, clear)
            Column(Modifier.weight(1f)) {
                BasicText(count, style = countStyle, modifier = Modifier.padding(bottom = 16.px))
                list()
            }
        }
    }
}

/**
 * The non-compact stage's letter picker in its 820 px column, laid out by [LetterPicker.fit] for the height its row leaves it: today's
 * field, keys and Space / Delete / Clear pills; or Delete and Clear as circles beside the field and Space as the last key, the keys as
 * large as the height allows (74 down to 64); or today's keys scrolling up and down in their box, the pills under it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchPicker(field: TextFieldState, keys: String, first: FocusRequester, type: (Char) -> Unit, space: () -> Unit, delete: () -> Unit, clear: () -> Unit) {
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val fieldBreath = remember { FocusBreath() }
    val pillsBreath = remember { FocusBreath() }
    val spaceLabel = stringResource(R.string.settings_screen_search_space)
    val deleteLabel = stringResource(R.string.settings_screen_search_delete)
    val clearLabel = stringResource(R.string.settings_screen_search_clear)
    val placeholder = stringResource(R.string.settings_screen_search_placeholder)
    // Space as a key: its word (the keys' 28 px SemiBold) and the wide key's padding
    val measurer = rememberTextMeasurer()
    val keyStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx)
    val spaceWidth = remember(spaceLabel, keyStyle, k) { measurer.measure(spaceLabel, keyStyle).size.width / k + 2f * LetterPicker.WIDE_PADDING }
    BoxWithConstraints(Modifier.width(LetterPicker.WIDTH.px)) {
        val fit = LetterPicker.fit(keys.length, constraints.maxHeight / k, spaceWidth)
        val columns = LetterPicker.columns(keys.length)
        // Nine keys to a row; a language with more than six rows of keys (Japanese kana) gets more, slightly smaller ones; Space ends
        // the keys beside the field (on a row of its own where the last row has no room for it)
        val rows: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.rowNavGrid(), verticalArrangement = Arrangement.spacedBy(LetterPicker.KEYS.gap.px)) {
                val chunks = keys.chunked(columns)
                chunks.forEachIndexed { row, letters ->
                    Row(horizontalArrangement = Arrangement.spacedBy(LetterPicker.KEYS.gap.px)) {
                        letters.forEachIndexed { col, letter ->
                            LetterKey(letter.toString(), fit.key, if (row == 0 && col == 0) Modifier.focusRequester(first) else Modifier) { type(letter) }
                        }
                        if (fit.mode == LetterPicker.Mode.BESIDE && !fit.spaceRow && row == chunks.lastIndex) LetterKey(spaceLabel, fit.key, Modifier, wide = true, click = space)
                    }
                }
                if (fit.mode == LetterPicker.Mode.BESIDE && fit.spaceRow) LetterKey(spaceLabel, fit.key, Modifier, wide = true, click = space)
            }
        }
        // The field, the keys and the pills breathe apart under the focused field and over the focused pills (docs/DESIGN_SYSTEM.md,
        // "Breathing row"); the fit keeps room for it (LetterPicker.BREATH_ROOM)
        val pills: @Composable () -> Unit = {
            FocusRow(
                FocusSpacing.PILL, LetterPicker.PILL_GAP,
                Modifier.breathingSpace(k, horizontal = false, before = true) { LetterPicker.KEYS_TO_PILLS.opening(0f, pillsBreath.progress) }
                    .padding(top = LetterPicker.KEYS_TO_PILLS.rest.px),
                anchor = BreathAnchor.START, breath = pillsBreath,
            ) {
                PillButton(spaceLabel, null, space)
                PillButton(deleteLabel, Symbols.BACKSPACE, delete)
                PillButton(clearLabel, Symbols.CLEAR, clear)
            }
        }
        val keysTop = Modifier.breathingSpace(k, horizontal = false, before = true) { LetterPicker.FIELD_TO_KEYS.opening(fieldBreath.progress, 0f) }
            .padding(top = LetterPicker.FIELD_TO_KEYS.rest.px)
        Column {
            when (fit.mode) {
                LetterPicker.Mode.TODAY -> {
                    TextFieldPill(field, Symbols.SEARCH, placeholder = placeholder, maxLength = 80, width = 790f, breath = fieldBreath)
                    rows(keysTop)
                    pills()
                }
                LetterPicker.Mode.BESIDE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextFieldPill(field, Symbols.SEARCH, placeholder = placeholder, maxLength = 80, width = LetterPicker.BESIDE_FIELD, breath = fieldBreath)
                        Spacer(Modifier.width(LetterPicker.CIRCLE_TO_FIELD.px))
                        CircleIconButton(Symbols.BACKSPACE, deleteLabel, Modifier.size(LetterPicker.CIRCLE.px), clickCue = Cue.SELECT, click = delete)
                        Spacer(Modifier.width(LetterPicker.CIRCLE_GAP.px))
                        CircleIconButton(Symbols.CLEAR, clearLabel, Modifier.size(LetterPicker.CIRCLE.px), clickCue = Cue.SELECT, click = clear)
                    }
                    rows(keysTop)
                }
                LetterPicker.Mode.SCROLL -> {
                    TextFieldPill(field, Symbols.SEARCH, placeholder = placeholder, maxLength = 80, width = 790f, breath = fieldBreath)
                    // The focused row keeps one row of air to a cut edge, so the next row shows; the edges fade only while rows are beyond them
                    val scroll = rememberScrollState()
                    val row = (fit.key + LetterPicker.GAP) * k
                    val bringIntoView = rememberMarginBringIntoView(scroll, before = row, after = row, stagePx = k)
                    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                        rows(keysTop.height(fit.keysHeight.px).fadeEdges(stage, scroll, LetterPicker.SCROLL_FADE, LetterPicker.SCROLL_FADE)
                            .smoothWheelScrolling(scroll).verticalScroll(scroll))
                    }
                    pills()
                }
            }
        }
    }
}

/**
 * The compact stage's letter picker. The rule is to scroll, never to squeeze: the keys keep the 64 px target ([LetterPicker.COMPACT_KEYS]
 * apart), stand in two rows (the alphabet runs on from the first into the second) and scroll sideways together, fading at the ends; Space
 * is the last key of the second row. Delete and Clear are two circles that stay at the right.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactLetterPicker(keys: String, first: FocusRequester, type: (Char) -> Unit, space: () -> Unit, delete: () -> Unit, clear: () -> Unit) {
    val stage = LocalStage.current
    val scroll = rememberScrollState()
    val k = stage.dpPerPx * LocalDensity.current.density
    val edge = LetterPicker.COMPACT_EDGE
    // The focused key stays out of the faded ends, with a part of the next one in view
    val bringIntoView = rememberMarginBringIntoView(scroll, before = (edge + 40f) * k, after = (edge + 40f) * k, stagePx = k)
    val rows = keys.chunked(LetterPicker.compactColumns(keys.length))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LetterPicker.COMPACT_KEYS.gap.px), verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
            Column(
                // The scrolling layer is wider and taller than the keys by the faded ends and by some room: the first key still starts
                // at the margin, and the layer's edge never cuts a key
                // (on the right the layer ends where the keys' column does, so its fade ends a whole gap before the circles)
                Modifier.weight(1f).rowNavGrid().padding(end = edge.px).focusRoom(horizontal = edge.px, vertical = LetterPicker.COMPACT_RING_ROOM.px)
                    .fadeMask(stage, vertical = false, startClear = 0f, startSolid = edge, endSolid = edge, endClear = 0f)
                    .smoothWheelScrolling(scroll, vertical = false)
                    .horizontalScroll(scroll)
                    .padding(horizontal = edge.px, vertical = LetterPicker.COMPACT_RING_ROOM.px),
                verticalArrangement = Arrangement.spacedBy(LetterPicker.COMPACT_KEYS.gap.px),
            ) {
                rows.forEachIndexed { row, letters ->
                    Row(horizontalArrangement = Arrangement.spacedBy(LetterPicker.COMPACT_KEYS.gap.px)) {
                        letters.forEachIndexed { col, letter ->
                            LetterKey(letter.toString(), LetterPicker.COMPACT_KEY, if (row == 0 && col == 0) Modifier.focusRequester(first) else Modifier) { type(letter) }
                        }
                        if (row == rows.lastIndex) LetterKey(stringResource(R.string.settings_screen_search_space), LetterPicker.COMPACT_KEY, Modifier, wide = true, click = space)
                    }
                }
            }
        }
        // The circles grow and ring outside themselves: further apart than the keys (they stand a little over the two rows)
        FocusColumn(LetterPicker.COMPACT_CIRCLES.gap) {
            CircleIconButton(Symbols.BACKSPACE, stringResource(R.string.settings_screen_search_delete), Modifier.size(LetterPicker.COMPACT_KEY.px), clickCue = Cue.SELECT, click = delete)
            CircleIconButton(Symbols.CLEAR, stringResource(R.string.settings_screen_search_clear), Modifier.size(LetterPicker.COMPACT_KEY.px), clickCue = Cue.SELECT, click = clear)
        }
    }
}

/**
 * A key of the letter picker, [size] px square ([wide]: as wide as its word needs). The keys are a dense grid ([LetterPicker.KEY_LOOK]):
 * focused, a key does not grow and has no glow, and its ring lies inside its edge; its fill and letter light up.
 */
@Composable
private fun LetterKey(letter: String, size: Int, modifier: Modifier, wide: Boolean = false, click: () -> Unit) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    Box(modifier.then(if (wide) Modifier.height(size.px).widthIn(min = size.px) else Modifier.size(size.px))
        .focusEffects(click, corner = 18f, focusScale = LetterPicker.KEY_LOOK.scale, ring = LetterPicker.KEY_RING, glow = null, onFocusChange = { focused = it })
        .clip(RoundedCornerShape(18.px)).background(if (focused) colors.surface2 else colors.surface)
        .then(if (wide) Modifier.padding(horizontal = LetterPicker.WIDE_PADDING.px) else Modifier), contentAlignment = Alignment.Center) {
        BasicText(letter, maxLines = 1, style = TextStyle(color = if (focused) colors.accentText else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx))
    }
}

/** The rows the description panel previews the game background for. */
private val GAME_BACKGROUND_ROWS = setOf("ui_hero_background", "ui_hero_blur", "ui_hero_opacity")

/** A [TabPill]'s focus on a TV, the one place tabs take the focus: 1.04 and a 4 px band 2 px outside, inside its scaled layer. */
internal object TabFocus {
    val LOOK = FocusLook(1.04f, outset = 2f, band = 4f)

    /** The least room a tab's callers put on each side of it (a compact row's 3 px). */
    const val CALLER_PAD = 3f

    /** A tab is no wider than this in any language: a label of about 22 characters, or a label and its count of custom settings. */
    const val MAX_WIDTH = 420f

    /** What a TV adds on each side of a tab, so a focused one keeps the focus air from its neighbours and none has to move aside. */
    val TV_PAD: Float = kotlin.math.ceil((FocusSpacing.AIR + Breathing.target(LOOK, MAX_WIDTH, FocusSpacing.AIR)) / 2f - CALLER_PAD)

    /** The least gap between two tabs at rest on a TV: their callers' room and [TV_PAD] on both sides. */
    val TV_REST: Float = 2f * (CALLER_PAD + TV_PAD)
}

/**
 * Where the settings screens put their header row ([SettingsHeader]: the title, the tabs and the search circle) and list; the per-game screen
 * reuses it 1:1. The vertical limits are the content area's (docs/DESIGN_SYSTEM.md L1–L2): the header row starts at its top, the list and the
 * panel end at its bottom.
 */
internal object SettingsLayout {
    const val TITLE_X = 150f

    /**
     * A tab row ([TabPill], [ShoulderLabel]): its height, icon, label and L1 / R1 text, 15 % over the prototype's 66 / 30 / 22 / 18 like
     * the bars ([com.limelight.shell.ui.BarZoom]; owner, 2026-12-18: the tabs read too small on the reference handheld).
     */
    const val TABS_HEIGHT = 76f
    const val TAB_ICON = 34f
    const val TAB_LABEL = 25f
    const val TAB_SHOULDER = 21f

    /** From the header row's top to the list's (the list's own top padding of 14 px is part of the room to the row); compact: closer. */
    const val TABS_TO_LIST = TABS_HEIGHT + 30f
    const val COMPACT_MARGIN = Compact.MARGIN
    const val COMPACT_TABS_TO_LIST = TABS_HEIGHT + 8f

    /** The settings family's content area: the status bar above, the hint bar below. */
    fun area(stage: StageMetrics): ContentArea = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)

    /**
     * The top of the header row ([SettingsHeader]). The row holds focusable circles (Search, Reset all, the tabs on a TV), so their focus
     * reach is counted too (L3).
     */
    fun top(stage: StageMetrics): Float = area(stage).top + FocusSpacing.PILL.reach(PILL_HEIGHT)

    /** The list's top edge, under the header row. */
    fun listTop(stage: StageMetrics): Float = top(stage) + if (stage.shape == StageShape.COMPACT) COMPACT_TABS_TO_LIST else TABS_TO_LIST

    /** What the first section's heading takes above its first row: its line and the rows' gap ([SETTING_ROWS]). */
    val SECTION_HEADING = HeadingLayout.LINE + HeadingLayout.BELOW + SETTING_ROWS.gap

    /**
     * The fade at both ends of a settings list (Settings and its search results, per-app settings, the PlayStation settings, debug info)
     * while rows are scrolled away behind it, the top as the bottom (owner, 2026-12-15: the 90 px bottom looked better than the 14 px
     * top): 90 px on the tall lists, 40 on a compact one.
     */
    const val LIST_FADE = 90f
    const val COMPACT_LIST_FADE = 40f

    /**
     * The room the focused row keeps to both ends of a settings list ([com.limelight.shell.ui.MarginBringIntoView]): 20 px more than
     * [LIST_FADE] on the tall lists, 50 more than [COMPACT_LIST_FADE] on a compact one, so the row and its plate stay clear of the fade.
     */
    const val LIST_ROOM = 110f
    const val COMPACT_LIST_ROOM = 90f

    /** What a section's first row keeps free over it besides [listRoom]: its heading stays in view with it, clear of the fade. */
    fun headingRoom(compact: Boolean): Float = listFade(compact) + SECTION_HEADING + HEADING_AIR - listRoom(compact)
    private const val HEADING_AIR = 6f

    /** [LIST_FADE] or [COMPACT_LIST_FADE]. */
    fun listFade(compact: Boolean): Float = if (compact) COMPACT_LIST_FADE else LIST_FADE

    /** [LIST_ROOM] or [COMPACT_LIST_ROOM]. */
    fun listRoom(compact: Boolean): Float = if (compact) COMPACT_LIST_ROOM else LIST_ROOM

    /** The search results' room above their first row, inside their scrolling list. */
    const val SEARCH_LIST_TOP = 14f

    /**
     * Between the R1 badge and the compact search circle (and per game Reset all) at rest: the focus air and what a centred row may overhang
     * its room ([TabRowLayout.OVERHANG] / 2 and its rounding). While the circle has the focus the row gives way toward the start ([circleGive]).
     */
    const val SEARCH_GAP = FocusSpacing.AIR + TabRowLayout.OVERHANG / 2f + TabRowLayout.ROUNDING

    /**
     * How far a tab row whose visible end rests [gap] stage px before a compact circle [size] across slides toward the start while the circle
     * has the focus ([progress], its [FocusBreath]): a breathing gap along the row (docs/DESIGN_SYSTEM.md, "Breathing row"), so the circle's
     * focus edge keeps the focus air from the R1 badge in every frame.
     */
    fun circleGive(size: Float, gap: Float, progress: Float): Float = progress * Breathing.target(FocusSpacing.PILL, size, gap)

    /** What the compact search keeps at the right of its field for the count of the results: a focused field grows 28 px towards it. */
    const val SEARCH_COUNT_ROOM = 300f

    /** The header's search circle (and per game Reset all): the tab row's height, scaled on a compact stage, a 64 px target at least. */
    fun searchSize(stage: StageMetrics): Float = maxOf(TABS_HEIGHT * stage.compactScale, 64f)

    /**
     * The height of a list's tallest row (one with impact chips) on this stage: its least height, or its two lines (the chips and the name,
     * about 64 px) plus its scaled padding when that is more. The dock under the list leaves room for three of
     * them ([HelpDockLayout.height]).
     */
    fun tallRow(stage: StageMetrics): Float = maxOf(120f * stage.compactScale, 64.2f + 28f * stage.compactScale)

    /**
     * The side margin of the screen: [TITLE_X] inside a TV's frame ([StageMetrics.frame]) on every shape but the compact one, where it is the
     * 48 px floor plus the display cutout.
     */
    fun margin(stage: StageMetrics): Float =
        if (stage.shape == StageShape.COMPACT) COMPACT_MARGIN + maxOf(stage.safe.left, stage.safe.right) else TITLE_X + stage.frame.left

    /** The room kept free at the bottom: the content area's bottom limit (the hint bar, the cutout and the gap). */
    fun bottom(stage: StageMetrics): Float = area(stage).bottom
}

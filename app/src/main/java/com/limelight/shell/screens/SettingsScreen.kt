package com.limelight.shell.screens

import androidx.compose.ui.unit.IntOffset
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
import com.limelight.shell.ui.focusRoom
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.focusRequester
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
import com.limelight.shell.companion.hidesDescription
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.data.Pc
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.SettingKind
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
import com.limelight.shell.ui.Figtree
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
import com.limelight.shell.ui.targetPx
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.HeroBitmaps
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.LocalBackdropHaze
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalSelectionPill
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.selectionPillTarget
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.backdropBlur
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

/** The prototype's icon tabs, scrolling rows and description panel, backed by real preferences. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    appearance: Appearance,
    update: ((Appearance) -> Appearance) -> Unit,
    startup: Startup,
    updateStartup: ((Startup) -> Startup) -> Unit,
    pcs: List<Pc>,
    profiles: ProfileStore,
    search: Boolean = false,
) {
    val shell = LocalShell.current
    val res = textResources()
    // The catalog is read in the language of these resources
    profiles.catalog.refresh(res)
    val feedback = LocalFeedback.current
    val colors = LocalDelosColors.current
    val activity = LocalActivity.current
    val stream = remember(profiles) { StreamSettingsStore(profiles.catalog, profiles::settings) }
    val profile by profiles.profiles.collectAsStateWithLifecycle()
    DisposableEffect(stream, profile.currentId) {
        stream.reload()
        onDispose { stream.close() }
    }
    val values by stream.values.collectAsStateWithLifecycle()
    val pc = settingsPc(LocalLibrary.current, pcs)
    val guidance = rememberLinkGuidance(pc, values)
    // The PC's own line when the link is known (tested or not), else PyroWave's guide alone
    val bitrateHint = guidance?.line(res) ?: pyroWaveRecommendedBitrateKbps(values)?.let { res.getString(R.string.link_recommended_plain, it / 1000) }
    var capabilities by remember(activity) { mutableStateOf<SettingsCapabilities?>(null) }
    LaunchedEffect(activity) {
        if (activity != null) capabilities = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) }.also { stream.capabilities = it }
    }
    LaunchedEffect(capabilities, profile.currentId, values["checkbox_unlock_fps"]) { capabilities?.let { stream.normalize(res, it) } }
    val act = settingsActions(profiles, stream)
    val autoAudio = com.limelight.shell.settings.rememberAutoAudio()
    // A row's search terms depend on its setting and the language only; the list is rebuilt on every focus move
    val searchTerms = remember(res) { HashMap<String, String>() }
    val budget = rememberFrameBudget()
    val gpu = rememberGpuFit(values)
    // A Pearl or Tide that is on but too slow for these settings is turned off (owner, 2026-12-14)
    LaunchedEffect(gpu) { gpu?.let { stream.turnOffWhatDoesNotFit(it) } }
    val classic = profiles.catalog.visible.filter { spec ->
        spec.key !in (capabilities?.hidden ?: emptySet()) &&
            com.limelight.shell.settings.TouchOnlySettings.shown(spec,
                activity?.let { hasTouchscreen(it) } != false) &&
            // PyroWave color detail only with the PyroWave codec (owner, 2026-11-29), Pearl's own rows only in its mode
            com.limelight.shell.settings.rowShownFor(spec.key, values)
    }.map { spec ->
        val current = values[spec.key] ?: spec.default
        val row = when (spec.kind) {
            SettingKind.TOGGLE -> RowValue.Toggle(current as? Boolean ?: false) { stream.write(spec, it) }
            SettingKind.CHOICE -> {
                val choices = (capabilities?.choices(res, spec, values) ?: spec.choices).withAutoAudio(res, spec.key, autoAudio)
                RowValue.Choice(spec.choiceLabel(res, current, choices), { dir ->
                    nextSettingChoice(current, choices, dir)?.let { stream.write(spec, it.value) }
                }, options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current },
                    onPick = { i -> choices.getOrNull(i)?.let { stream.write(spec, it.value) } })
            }
            SettingKind.SLIDER -> RowValue.Slider((current as? Number)?.toInt() ?: spec.min, spec.min, spec.max, spec.step, spec.unit,
                divisor = spec.divisor,
                minText = if (spec.key == "seekbar_gyro_smoothing") res.getString(R.string.settings_screen_gyro_off, 0) else null, onChange = { stream.write(spec, it) })
            SettingKind.TEXT -> RowValue.Text(textValueLabel(res, spec.key, current)) { act(spec) }
            SettingKind.ACTION -> RowValue.Action { act(spec) }
        }
        val description = if (spec.key == "checkbox_enable_hdr" && capabilities?.brokenHdr == true)
            res.getString(R.string.settings_screen_hdr_firmware) else spec.description
        SettingsItem(spec.key, spec.tab, spec.section, spec.icon, spec.label,
            description, row, stream.enabled(spec, capabilities, gpu),
            detail = SettingsHelp.details(res, spec.copy(description = description), values, capabilities?.choices(res, spec, values) ?: spec.choices, budget),
            searchTerms = searchTerms.getOrPut(spec.key) { settingSearchTerms(res, spec) }, impact = impact(spec.key, values),
            gpuFit = SettingsHelp.gpuFit(res, spec.key, values, gpu))
    }
    val withLink = withLinkRows(classic, guidance, pc, values, profiles.catalog.all.firstOrNull { it.key == "seekbar_bitrate_kbps" }) { spec, kbps -> stream.write(spec, kbps) }
    val all = (nativeSettings(appearance, update, startup, updateStartup, pcs, profiles.settings()) + withLink)
        .sortedBy { com.limelight.shell.settings.SettingsLayout.order(it.key) }
    if (search) {
        SettingsSearch(all)
        return
    }
    // Hold focus while a tab's eager list is replaced, then assign its intended row silently.
    val focusTransfer = rememberFocusTransfer()
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    // Keep the section heading (including its padding and the top fade) above its first row.
    // A smaller margin stops short of the list's start when moving up with the controller.
    val tab = shell.settingsTab
    // Group sections so a category split across tabs still has one heading per tab.
    val rows = all.filter { it.tab == tab }.groupBy { it.section }.values.flatten()
    var focusedKey by remember(tab) { mutableStateOf<String?>(null) }
    val focused = rows.firstOrNull { it.key == focusedKey }
    val focusedForSearch by rememberUpdatedState(focusedKey)
    DisposableEffect(shell) {
        val handler: () -> Unit = {
            shell.settingsFocus = focusedForSearch
            feedback.play(Cue.OPEN)
            shell.navigate(Screen.SettingsSearch)
        }
        shell.onSettingsSearch = handler
        onDispose { if (shell.onSettingsSearch === handler) shell.onSettingsSearch = null }
    }
    val navigation = key(tab) { rememberFocusedListNavigation(rows.map { it.key }) }
    val scroll = remember(tab) { ScrollState(0) }
    val compact = stage.shape == StageShape.COMPACT
    val room = SettingsLayout.listRoom(compact) * k
    val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = k, toEnds = true)
    val window = LocalWindowInfo.current
    val target = shell.settingsFocus?.takeIf { id -> rows.any { it.key == id } } ?: rows.firstOrNull()?.key
    LaunchedEffect(tab, target, navigation) {
        if (target != null) {
            snapshotFlow { window.isWindowFocused }.first { it }
            withFrameNanos { }
            withFrameNanos { }
            // Every target is laid out, even while the visual scroll is still catching up.
            feedback.silenceNextFocus()
            navigation.requester(target).requestFocus()
        }
    }
    DisposableEffect(shell, tab) {
        val handler: (Int) -> Unit = { dir ->
            focusTransfer.request()
            shell.settingsFocus = null
            shell.settingsTab = tab.step(dir)
            feedback.play(Cue.TAB)
        }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    val margin = SettingsLayout.margin(stage)
    val selectTab: (SettingsTab) -> Unit = { next ->
        if (next != tab) {
            focusTransfer.request()
            shell.settingsFocus = null
            shell.settingsTab = next
        } else target?.let {
            feedback.silenceNextFocus()
            navigation.requester(it).requestFocus()
        }
    }
    // The eight tabs; on a compact stage only the selected one carries its label, so the whole row stays on screen
    val tabs: @Composable () -> Unit = {
        ShoulderLabel("L1")
        SettingsTab.entries.forEach { next ->
            TabPill(next.icon, next.label(res), tab == next, Modifier.padding(horizontal = (if (compact) 3 else 5).px), collapse = compact || stage.stageWidth < SettingsLayout.FULL_TABS_MIN_WIDTH) { selectTab(next) }
        }
        ShoulderLabel("R1")
    }
    val list: @Composable (Modifier) -> Unit = { listModifier ->
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, com.limelight.shell.ui.LocalEntranceStagger provides com.limelight.shell.ui.rememberEntranceStagger(tab)) {
            key(tab) {
                // One ring glides between the rows; the host carries the list's weight and its viewport (room at the sides for the plate's glow,
                // edges that fade while rows continue behind them), so the ring fades with the rows
                com.limelight.shell.ui.SettingRowList(listModifier.settingListViewport(stage, scroll, SettingsLayout.listFade(compact))) {
                    Column(Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                        .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = 14.px, bottom = 140.px),
                        verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
                        var previous = ""
                        rows.forEach { row ->
                            if (row.section != previous) {
                                key("section-${row.section}") { SectionHeading(row.section) }
                                previous = row.section
                            }
                            key(row.key) {
                                SettingsItemRow(row, Modifier.focusedListRow(navigation, row.key),
                                    hint = when (row.key) {
                                        "seekbar_bitrate_kbps" -> bitrateHint
                                        LINK_TEST_ROW, LINK_USE_ROW -> row.description
                                        else -> null
                                    }) { focusedKey = row.key }
                            }
                        }
                    }
                }
            }
        }
    }
    // On a dual-screen device the second panel shows the focused row's description, large; the list then has the room of the panel (docs/DUAL_SCREEN.md)
    val backgroundPreview = if (focused?.key in GAME_BACKGROUND_ROWS) rememberBackgroundPreview(appearance) else null
    val help = settingsHelp(tab, focused, appearance, backgroundPreview)
    PublishCompanionHelp(help)
    val hideDescription = hidesDescription(companionShowsHelp(), help)
    // The header breathes (docs/DESIGN_SYSTEM.md, "Breathing row"): the tab row gives way while the Search pill or circle (or a TV's tab) has the focus
    val searchBreath = remember { FocusBreath() }
    val tabsBreath = remember { FocusBreath() }
    Box(Modifier.fillMaxSize()) {
        FocusTransferTarget(focusTransfer)
        if (compact) {
            // Compact: no title (the status bar and the selected tab say where this is). The tabs are centred on the stage and the search circle is
            // flush with the content's right edge; when the tabs would run into it the whole group is flush right instead. The list takes the
            // full width and the description is a dock under it, so the focused row and its help are always on screen together; where the dock
            // leaves fewer than three whole rows the description stands beside the list instead, the rows on two lines (SettingsFit)
            val searchSize = SettingsLayout.searchSize(stage)
            val tabsY = SettingsLayout.tabsY(stage)
            val listTop = SettingsLayout.listTop(stage)
            val bottom = SettingsLayout.bottom(stage)
            val rowsTop = listTop + 14f + SettingsLayout.SECTION_HEADING
            TabRow(tabsY, SettingsLayout.TABS_HEIGHT.px, left = margin, right = stage.stageWidth - margin - searchSize - SettingsLayout.SEARCH_GAP,
                give = { room -> SettingsLayout.circleGive(searchSize, room + SettingsLayout.SEARCH_GAP, searchBreath.progress) }) { tabs() }
            CircleIconButton(Symbols.SEARCH, stringResource(R.string.settings_screen_search),
                Modifier.offset((stage.stageWidth - margin - searchSize).px, (tabsY + (SettingsLayout.TABS_HEIGHT - searchSize) / 2f).px).size(searchSize.px)
                    .breathingItem(FocusSpacing.PILL, breath = searchBreath)) { shell.onSettingsSearch?.invoke() }
            if (!hideDescription && SettingsFit.variant(stage, rowsTop) == SettingsFit.Variant.BESIDE) {
                Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px),
                    horizontalArrangement = Arrangement.spacedBy(SettingsFit.PANEL_GAP.px)) {
                    CompositionLocalProvider(LocalRowValueUnder provides true) { list(Modifier.weight(1f)) }
                    DescriptionPanel(tab, focused, Modifier.width(SettingsFit.panelWidth(stage).px).fillMaxHeight(), appearance, backgroundPreview, AmbientSettings.read(values), dock = false)
                }
            } else Column(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px),
                verticalArrangement = Arrangement.spacedBy(HelpDockLayout.LIST_GAP.px)) {
                list(Modifier.weight(1f).fillMaxWidth())
                if (!hideDescription) {
                    // Three whole rows under the first section's heading stay in view above the dock where the stage has the room
                    val dockHeight = HelpDockLayout.height(stage.stageHeight, rowsTop, bottom, SettingsLayout.tallRow(stage))
                    DescriptionPanel(tab, focused, Modifier.fillMaxWidth().height(dockHeight.px), appearance, backgroundPreview, AmbientSettings.read(values), dock = true)
                }
            }
        } else {
            BasicText(stringResource(R.string.settings_screen_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx),
                modifier = Modifier.offset(SettingsLayout.TITLE_X.px, SettingsLayout.top(stage).px))
            // Kept the same distance from the right edge as at 1920 (x 1530), so a wider or narrower stage moves it with the edge; level with the title
            PillButton(stringResource(R.string.settings_screen_search), Symbols.SEARCH, { shell.onSettingsSearch?.invoke() },
                Modifier.offset((stage.stageWidth - 390f).px, SettingsLayout.top(stage).px).breathingItem(FocusSpacing.PILL, breath = searchBreath), clickCue = null)
            TabRow(SettingsLayout.tabsY(stage), SettingsLayout.TABS_HEIGHT.px, left = SettingsLayout.TITLE_X, right = stage.stageWidth - SettingsLayout.TITLE_X,
                drop = { SettingsLayout.HEADER_TABS.opening(searchBreath.progress, tabsBreath.progress) }, breath = tabsBreath) { tabs() }
            Row(Modifier.fillMaxSize().padding(start = SettingsLayout.TITLE_X.px, end = SettingsLayout.TITLE_X.px, top = SettingsLayout.listTop(stage).px, bottom = SettingsLayout.bottom(stage).px),
                horizontalArrangement = Arrangement.spacedBy(56.px)) {
                list(Modifier.weight(1f))
                if (!hideDescription) DescriptionPanel(tab, focused, Modifier.width(520.px), appearance, backgroundPreview, AmbientSettings.read(values), dock = false)
            }
        }
    }
}

@Composable
internal fun SectionHeading(label: String) {
    BasicText(label.uppercase(Locale.ROOT), style = TextStyle(color = LocalDelosColors.current.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 16.tpx, letterSpacing = .08.em),
        modifier = Modifier.padding(start = 26.px, top = SettingsLayout.SECTION_TOP.px, bottom = 2.px))
}

@Composable
private fun SettingsItemRow(item: SettingsItem, modifier: Modifier = Modifier, hint: String? = null, focused: () -> Unit = {}) {
    if (item.attached) return AttachedRow(item, modifier, focused)
    SettingRow(item.icon, item.label, item.value, modifier,
        description = hint, enabled = item.enabled, onFocused = focused, impact = item.impact,
        beta = com.limelight.shell.settings.isBetaSetting(item.key),
        subtitle = com.limelight.shell.settings.settingSubtitle(textResources(), item.key), status = item.gpuFit?.takeIf { com.limelight.shell.settings.SettingsHelp.showsGpuFitDot(item.key) }?.state?.tone(),
        danger = item.key == com.limelight.shell.settings.IGNORE_LIMITS_KEY)
}

/**
 * A row hanging under the one before it ([SettingsItem.attached]): indented past the parent's icon and joined to it by a thin
 * rounded connector in a muted text color, so it reads as part of that setting rather than a setting of its own.
 */
@Composable
private fun AttachedRow(item: SettingsItem, modifier: Modifier, focused: () -> Unit) {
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
        SettingRow(item.icon, item.label, item.value, Modifier.weight(1f), enabled = item.enabled, onFocused = focused, compact = true)
    }
}

/** How far an attached row is indented, and where its connector's stem runs: under the centre of the parent row's icon. */
private const val ATTACHED_INDENT = 76f
private const val ATTACHED_STEM_X = 44f

/** The settings list's gap between rows (SETTING_ROWS, 18): the connector starts in it, right under the parent row. */
private const val ROW_GAP = 18f

/** The L1 / R1 hint beside a row of tabs; its border sits [SHOULDER_OUTSET] inside the room it takes. */
@Composable
internal fun ShoulderLabel(label: String) {
    val colors = LocalDelosColors.current
    BasicText(label, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = SettingsLayout.TAB_SHOULDER.tpx),
        modifier = Modifier.padding(horizontal = SHOULDER_OUTSET.px).border(1.px, colors.line, RoundedCornerShape(12.px)).padding(horizontal = 14.px, vertical = 7.px))
}

/** The room outside the border of a [ShoulderLabel]: the visible ends of a tab row sit this far inside the row (stage px). */
internal const val SHOULDER_OUTSET = 10f

/**
 * A row of tabs between its L1 and R1 badges (a [com.limelight.shell.ui.SelectionPillHost]) at [y], placed by [TabRowLayout] on every
 * shape: exactly centred on the stage, or, when [centred] is false or the centred row would leave [left]..[right] (stage px: the content's
 * edges, less what a title or a button beside the row takes), with the R1 badge's edge exactly at [right]. A row wider than that room
 * scrolls inside it ([tabScroll]); no tab changes its size or its gaps.
 *
 * A row in a breathing group (docs/DESIGN_SYSTEM.md, "Breathing row") moves while its neighbour or one of its tabs has the focus, read each
 * frame while placing: [drop] stage px down (negative: up) from [y], and [give] stage px toward the start, given the room its visible end
 * leaves before [right] (a compact circle beside it). [breath] follows the focus of its tabs (a TV's).
 *
 * [between]: the row is on the status bar's line and [left]..[right] is the room between the bar's clusters ([TabRowLayout.between]).
 */
@Composable
internal fun TabRow(
    y: Float, height: Dp, left: Float, right: Float, centred: Boolean = true, drop: (() -> Float)? = null, give: ((Float) -> Float)? = null,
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
        // What the visible end leaves before [right], for a row that gives way at its end; read while placing, so a breath only places
        val room = (right * k - (placement.x + placement.width - SHOULDER_OUTSET * k)) / k
        layout(constraints.maxWidth, row.height) { row.place((placement.x - (give?.invoke(room) ?: 0f) * k).roundToInt(), 0) }
    }.height(height).tabScroll(scroll).then(if (breath != null) Modifier.breathingItem(TabFocus.LOOK, breath = breath) else Modifier), content = content)
}

/**
 * The scroll of a tab row that does not fit its room: the row keeps its tabs' sizes and gaps and scrolls, fading at the edge that has more
 * behind it ([TabPill] brings the selected tab into view). A row that fits is untouched: nothing to scroll, no fade.
 */
@Composable
internal fun Modifier.tabScroll(scroll: ScrollState): Modifier {
    val stage = LocalStage.current
    val overflow = scroll.maxValue != Int.MAX_VALUE && scroll.maxValue > 0
    val fade = if (overflow) 40f else 0f
    return this.then(
        if (overflow) Modifier.fadeMask(stage, vertical = false, startClear = 0f, startSolid = if (scroll.value > 0) fade else 0f,
            endSolid = if (scroll.value < scroll.maxValue) fade else 0f, endClear = 0f) else Modifier
    ).smoothWheelScrolling(scroll, vertical = false).horizontalScroll(scroll)
}

/**
 * A tab of a row switched with L1 / R1 (the settings categories, the artwork kinds). Tabs are touch only: they are never
 * focusable, so the D-pad and the stick pass over them (except on an Android TV, where they take the focus with a ring and a
 * focused tab shows its label), and the selected one is shown by the accent pill of the surrounding
 * [com.limelight.shell.ui.SelectionPillHost] with dark ([DelosColors.onAccent]) icon and label, fading to the quiet
 * [DelosColors.text2] when another tab is selected. A tap squeezes the tab for a moment and plays the select cue.
 */
@Composable
internal fun TabPill(icon: String?, label: String, selected: Boolean, modifier: Modifier, badge: Int = 0, collapse: Boolean = false, changeCue: Cue? = Cue.TAB, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val feedback = LocalFeedback.current
    val context = com.limelight.shell.platform.LocalContext.current
    val tv = remember(context) { com.limelight.shell.ui.isTvDevice(context) }
    var focused by remember { mutableStateOf(false) }
    // Inside a SelectionPillHost the selected tab's accent pill is the host's, gliding between the tabs
    val hosted = LocalSelectionPill.current != null
    val fade = if (reduced) snap<Color>() else tween(Motion.FADE, easing = Motion.Ease)
    val contentColor by animateColorAsState(if (selected) colors.onAccent else if (focused) colors.text else colors.text2, fade, label = "tabContent")
    val currentClick by rememberUpdatedState(onClick)
    // In a row that scrolls (TabRow) the selected tab is brought into view with 56 px to spare, out of the fade at the cut edges
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val spare = 56f * k
    // On a TV the tabs are a breathing row (docs/DESIGN_SYSTEM.md, "Breathing row"): a focused tab's own side room grows by its opening
    val breath = remember { FocusBreath() }
    val push = { breath.progress * Breathing.target(TabFocus.LOOK, size.width / k, TabFocus.TV_REST) }
    LaunchedEffect(selected, size) {
        if (selected && size.width > 0) requester.bringIntoView(androidx.compose.ui.geometry.Rect(-spare, 0f, size.width + spare, size.height.toFloat()))
    }
    Row(
        // A focused tab grows by its focus scale and draws its ring outside (about 10 px each side): on a TV, where tabs take the focus,
        // they rest [TabFocus.TV_PAD] more apart on each side (the focus air between two tabs at rest) and the focused one's side room
        // opens by what its focus edge needs (owner, 2026-12-01 and 2026-12-15)
        (if (tv) Modifier.breathingSpace(k, before = true, space = push).breathingSpace(k, space = push).padding(horizontal = TabFocus.TV_PAD.px) else Modifier)
            .then(modifier)
            .selectionPillTarget(selected)
            .bringIntoViewRequester(requester)
            .onSizeChanged { size = it }
            .then(if (tv) Modifier.breathingItem(TabFocus.LOOK, breath = breath) else Modifier)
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
            .then(if (selected && !hosted) Modifier.background(colors.accent) else Modifier)
            .semantics {
                role = Role.Tab
                this.selected = selected
                onClick { if (!selected) changeCue?.let(feedback::play); currentClick(); true }
            }
            .height(targetPx(SettingsLayout.TABS_HEIGHT)).padding(horizontal = (if (collapse && !selected && !focused) 18 else 25).cpx),
        horizontalArrangement = Arrangement.spacedBy(14.px), verticalAlignment = Alignment.CenterVertically
    ) {
        // A tab without an icon is its label alone (the device benchmark's frame rates)
        if (icon != null) Symbol(icon, SettingsLayout.TAB_ICON.tpx, contentColor, filled = selected || focused)
        // A collapsed tab shows its icon alone until it is the selected or focused one
        if (!collapse || selected || focused) BasicText(label, style = TextStyle(color = contentColor,
            fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = SettingsLayout.TAB_LABEL.tpx))
        // The count of this tab's custom per-game settings (a quiet accent3 pill; dark on the selected tab's accent pill)
        if (badge > 0) {
            val badgeFill by animateColorAsState(if (selected) colors.onAccent.copy(alpha = .16f) else colors.accent3.copy(alpha = .22f), fade, label = "tabBadgeFill")
            val badgeText by animateColorAsState(if (selected) colors.onAccent else colors.accent3, fade, label = "tabBadgeText")
            BasicText("$badge", style = TextStyle(color = badgeText, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 16.tpx),
                modifier = Modifier.clip(CircleShape).background(badgeFill).padding(horizontal = 9.px, vertical = 2.px))
        }
    }
}

@Composable
private fun DescriptionPanel(
    tab: SettingsTab, focused: SettingsItem?, modifier: Modifier, appearance: Appearance, backgroundPreview: ImageBitmap?, ambient: AmbientSettings,
    /** The compact dock under the list; otherwise the panel beside it (16:9, or a compact stage's [SettingsFit.Variant.BESIDE]). */
    dock: Boolean,
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val compact = LocalStage.current.shape == StageShape.COMPACT
    val body: @Composable ColumnScope.() -> Unit = {
        // The compact dock has no room between its icon and name: the benchmark's result opens its body
        if (dock) focused?.gpuFit?.let { GpuFitHelp(it) }
        BasicText(focused?.detail?.takeIf { it.isNotBlank() } ?: tab.description(res),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (dock) 23 else 24).tpx, lineHeight = 1.45.em))
        if (focused?.enabled == false) BasicText(stringResource(R.string.settings_screen_unavailable), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 18.tpx))
        val rowValue = focused?.value
        if (rowValue is RowValue.Text) BasicText(rowValue.text,
            style = TextStyle(color = colors.accent, fontFamily = Figtree, fontSize = 24.tpx, lineHeight = 1.3.em))
        // The palette's three colors, only for the palette row
        if (focused?.key == "ui_palette") {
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
        if (focused?.key in AmbientSettings.KEYS) AmbientPreview(ambient, appearance.reducedMotion)
        // A preview of the game background, only for the rows that change it
        if (focused?.key in GAME_BACKGROUND_ROWS) {
            val hero = LocalShell.current.hero
            val image = backgroundPreview
            Box(Modifier.fillMaxWidth().height(150.cpx).clip(RoundedCornerShape(20.px)).background(colors.bg2), contentAlignment = Alignment.Center) {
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
        HelpDock(modifier, focused?.icon ?: tab.icon, focused?.label ?: tab.label(res), focused?.key to focused?.detail, focused?.impact != null, body = body)
        return
    }
    // What the three chips of the focused row mean: at the panel's bottom, right under the help on a compact stage's narrow panel
    val legend: @Composable ColumnScope.() -> Unit = { ImpactLegend() }
    SettingsHelpPanel(modifier, focused?.icon ?: tab.icon, focused?.key to focused?.detail,
        head = {
            // The benchmark's result between the icon and the name (prototype variant A, owner 2026-12-13), clear of the icon
            focused?.gpuFit?.let { GpuFitHelp(it, Modifier.padding(top = GPU_FIT_HELP_GAP.px)) }
            BasicText(focused?.label ?: tab.label(res), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx), modifier = Modifier.padding(top = 8.px))
        },
        body = {
            body()
            if (compact && focused?.impact != null) ImpactLegend(wrap = true)
        },
        foot = legend.takeIf { !compact && focused?.impact != null },
    )
}

/** The blurred game background as the rows that change it show it (the lens of the hero, rendered off the main thread). */
@Composable
private fun rememberBackgroundPreview(appearance: Appearance): ImageBitmap? {
    val hero = LocalShell.current.hero
    val blur = com.limelight.shell.ui.heroBlur(appearance.heroBlur)
    val image by produceState<ImageBitmap?>(null, hero?.id, blur) {
        value = hero?.image?.let { source -> withContext(Dispatchers.Default) { HeroBitmaps.render(hero.id, source, blur) } }
    }
    return image
}

/** What the companion screen shows of the focused row: the pieces of [DescriptionPanel] as data. */
@Composable
private fun settingsHelp(tab: SettingsTab, focused: SettingsItem?, appearance: Appearance, backgroundPreview: ImageBitmap?): CompanionHelp {
    val res = textResources()
    val colors = LocalDelosColors.current
    val hero = LocalShell.current.hero
    val rowValue = focused?.value
    val title = focused?.label ?: tab.label(res)
    val body = listOfNotNull(focused?.gpuFit?.text, focused?.detail?.takeIf { it.isNotBlank() } ?: tab.description(res)).joinToString("\n\n")
    return CompanionHelp(
        identity = focused?.key ?: "tab:${tab.name}",
        icon = focused?.icon ?: tab.icon,
        title = title,
        body = body,
        short = helpShort(focused?.description, body, title),
        section = res.getString(R.string.companion_help_settings_section, tab.label(res)),
        unavailable = focused?.enabled == false,
        notice = focused?.key == com.limelight.shell.companion.CompanionDim.KEY_ENABLED && (rowValue as? RowValue.Choice)?.label == res.getString(R.string.common_off),
        value = (rowValue as? RowValue.Text)?.text,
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
 */
@Composable
internal fun HelpDock(
    modifier: Modifier, icon: String, title: String, identity: Any?, legend: Boolean,
    footer: (@Composable ColumnScope.() -> Unit)? = null, body: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val shape = RoundedCornerShape(28.px)
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx)
    BoxWithConstraints(modifier.clip(shape)
        .then(LocalBackdropHaze.current?.let { Modifier.backdropBlur(it, 8f, colors.surface) } ?: Modifier.background(colors.surface))
        .border(1.px, colors.line, shape).padding(horizontal = HelpDockLayout.PAD_X.px, vertical = HelpDockLayout.PAD_Y.px)) {
        val legendInHeader = legend && run {
            val measurer = rememberTextMeasurer()
            val k = stage.dpPerPx * LocalDensity.current.density
            val titleWidth = remember(title, titleStyle, k) { measurer.measure(title, titleStyle, maxLines = 1).size.width / k }
            HelpDockLayout.legendInHeader(maxWidth.value / stage.dpPerPx, titleWidth, impactLegendWidth())
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(HelpDockLayout.BODY_GAP.px)) {
            Row(Modifier.height(HelpDockLayout.DISC.px), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(HelpDockLayout.DISC.px).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
                    Symbol(icon, 28.tpx, colors.onAccent, filled = true)
                }
                BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = HelpDockLayout.TITLE_GAP.px), style = titleStyle)
                if (legendInHeader) ImpactLegend(Modifier.padding(start = HelpDockLayout.LEGEND_GAP.px), sentence = false)
            }
            AutoScrollingHelp(identity, Modifier.weight(1f).fillMaxWidth(), spacing = 10f, edgeFade = HelpDockLayout.FADE) {
                body()
                if (legend) {
                    if (!legendInHeader) ImpactLegend(sentence = false)
                    ImpactLegendSentence()
                }
                footer?.invoke(this)
            }
        }
    }
}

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
        .clip(CircleShape).glass(colors.surface).border(1.px, colors.line, CircleShape).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Symbol(icon, 30.tpx, colors.text, filled = focused)
    }
}

/** The glass panel on the right of the settings screens (520 stage px wide when the caller says so): 34 px corners, 44 px padding. */
@Composable
internal fun SettingsPanelFrame(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(34.px)
    Column(modifier.clip(shape)
        // The same gentle frosted glass as the focused row
        .then(LocalBackdropHaze.current?.let { Modifier.backdropBlur(it, 8f, colors.surface) } ?: Modifier.background(colors.surface))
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

/** The description panel's icon disc: 120 px with the 64 px glyph; on a compact stage the disc scales with it and the glyph is 52. */
@Composable
internal fun SettingsPanelDisc(icon: String) {
    val colors = LocalDelosColors.current
    val compact = LocalStage.current.shape == StageShape.COMPACT
    Box(Modifier.size(SettingsPanelLayout.DISC.cpx).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
        Symbol(icon, (if (compact) 52 else 64).tpx, colors.onAccent, filled = true)
    }
}

/**
 * The description panel beside a list ([SettingsPanelFrame]: 16:9's 520 px panel, a compact stage's [SettingsFit.Variant.BESIDE] column) of
 * Settings, the PlayStation settings and the per-game settings. Only the icon disc stays put; [head] (the benchmark's result and the name, the
 * per-game source box), [body] (the help) and [foot] (the chips' legend, the autosave note) are ONE area under it that scrolls as a whole
 * ([SettingsPanelLayout]), as the compact dock's body does, so a long name, verdict or source box never leaves the help without room. While
 * everything fits it looks as it always did: [foot] at the panel's bottom, nothing faded.
 */
@Composable
internal fun SettingsHelpPanel(
    modifier: Modifier, icon: String, identity: Any?,
    head: @Composable ColumnScope.() -> Unit, body: @Composable ColumnScope.() -> Unit, foot: (@Composable ColumnScope.() -> Unit)?,
) {
    SettingsPanelFrame(modifier) {
        SettingsPanelDisc(icon)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val viewport = maxHeight
            AutoScrollingHelp(identity, Modifier.fillMaxSize(), spacing = 0f, edgeFade = SettingsPanelLayout.FADE, firstPause = SettingsPanelLayout.FIRST_PAUSE_MS) {
                // At least the area's height, so the foot rests at the bottom while everything fits and follows the help when it does not
                Column(Modifier.fillMaxWidth().heightIn(min = viewport)) {
                    Column(verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px), content = head)
                    Column(Modifier.padding(top = SettingsPanelLayout.HELP_TOP.px), verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px), content = body)
                    if (foot != null) {
                        Spacer(Modifier.weight(1f))
                        Column(Modifier.padding(top = SettingsPanelLayout.FOOT_GAP.px), verticalArrangement = Arrangement.spacedBy(SettingsPanelLayout.GAP.px), content = foot)
                    }
                }
            }
        }
    }
}

/** Controller letter picker and typed search share one query and jump to the exact settings row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsSearch(all: List<SettingsItem>) {
    val shell = LocalShell.current
    val res = textResources()
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val field = rememberTextFieldState()
    val query = field.text.toString()
    val first = remember { FocusRequester() }
    InitialFocus(first)
    val results = searchSettings(res, all, query)
    val compact = stage.shape == StageShape.COMPACT
    val keys = stringResource(R.string.settings_screen_search_letters)
    val type: (Char) -> Unit = { letter -> field.setTextAndPlaceCursorAtEnd((query + letter.lowercaseChar()).take(80)) }
    val space = { field.setTextAndPlaceCursorAtEnd((query + " ").take(80)) }
    val delete = { field.setTextAndPlaceCursorAtEnd(query.dropLast(1)) }
    val clear = { field.clearText() }
    val countStyle = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx)
    val count = pluralStringResource(R.plurals.settings_screen_search_count, results.size, results.size)
    // The results: on the compact stage they are under the picker, so Up from the first one goes back to it
    val list: @Composable () -> Unit = {
        if (results.isEmpty()) BasicText(stringResource(R.string.settings_screen_search_none), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx))
        key(query) {
            // At most 110 entries (77 visible catalog rows + 33 native rows): keep
            // every neighbour composed while the animated scroll catches up.
            val navigation = rememberFocusedListNavigation(results.map { it.key }, allowUpExit = compact)
            val scroll = remember { ScrollState(0) }
            val k = stage.dpPerPx * LocalDensity.current.density
            val room = SettingsLayout.listRoom(compact) * k
            val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = k)
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                com.limelight.shell.ui.SettingRowList(Modifier.fillMaxSize().settingListViewport(stage, scroll, SettingsLayout.listFade(compact))) {
                    Column(
                        Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                            .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = SettingsLayout.SEARCH_LIST_TOP.px, bottom = 48.px),
                        verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px),
                    ) {
                        results.forEach { item ->
                            key(item.key) {
                                SettingRow(item.icon, item.label, RowValue.Action {
                                    shell.settingsTab = item.tab
                                    shell.settingsFocus = item.key
                                    shell.navigate(Screen.Settings)
                                }, Modifier.focusedListRow(navigation, item.key),
                                    description = dotJoin(res, item.tab.label(res), item.section),
                                    beta = com.limelight.shell.settings.isBetaSetting(item.key),
                                    subtitle = com.limelight.shell.settings.settingSubtitle(res, item.key))
                            }
                        }
                    }
                }
            }
        }
    }
    if (compact) {
        // Compact: no title and no squeezed grid. The field with the count beside it, the letters as two rows of full-size keys that scroll
        // sideways together (Delete and Clear stay put at their right), and the results under them at the full width
        val margin = SettingsLayout.margin(stage)
        val fieldBreath = remember { FocusBreath() }
        val k = stage.dpPerPx * LocalDensity.current.density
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
    Column(Modifier.fillMaxSize().padding(start = 150.px, end = 150.px, top = SettingsLayout.top(stage).px, bottom = SettingsLayout.bottom(stage).px)) {
        BasicText(stringResource(R.string.settings_screen_search_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx))
        BasicText(stringResource(R.string.settings_screen_search_hint), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx), modifier = Modifier.padding(top = 14.px, bottom = 32.px))
        Row(horizontalArrangement = Arrangement.spacedBy(70.px), modifier = Modifier.weight(1f)) {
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
        BasicText(letter, maxLines = 1, style = TextStyle(color = if (focused) colors.accent else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx))
    }
}

/** The rows the description panel previews the game background for. */
private val GAME_BACKGROUND_ROWS = setOf("ui_hero_background", "ui_hero_blur", "ui_hero_opacity")

/** A [TabPill]'s focus on a TV, the one place tabs take the focus: 1.04 and a 4 px band 2 px outside, inside its scaled layer. */
internal object TabFocus {
    val LOOK = FocusLook(1.04f, outset = 2f, band = 4f)

    /** The least room a tab's callers put on each side of it (a compact row's 3 px). */
    const val CALLER_PAD = 3f

    /** What a TV adds on each side of a tab, so two tabs rest at least [FocusSpacing.AIR] apart; the focused one's side room then breathes. */
    val TV_PAD: Float = kotlin.math.ceil(FocusSpacing.AIR / 2f - CALLER_PAD)

    /** The least gap between two tabs at rest on a TV: their callers' room and [TV_PAD] on both sides. */
    val TV_REST: Float = 2f * (CALLER_PAD + TV_PAD)
}

/**
 * Where the settings screens put their title, tab row and list; the per-game screen reuses it 1:1. The vertical limits are the content
 * area's (docs/DESIGN_SYSTEM.md L1–L2): the title (compact: the tab row) starts at its top, the list and the panel end at its bottom.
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

    /**
     * The header line (the title and the Search pill, 76 px, level with its top; the title's line is 57 to 74 px at 100 to 130 %) over the tab
     * row: a breathing gap (docs/DESIGN_SYSTEM.md, "Breathing row"; owner, 2026-12-15, variant A) resting at the focus air under the pill and
     * opening while the pill (or a TV's focused tab) has the focus; the tab row moves down, the title and the pill stay at the content area's
     * top. The PlayStation settings have the title alone over the same row.
     */
    val HEADER_TABS = BreathingPair(FocusSpacing.PILL, PILL_HEIGHT, TabFocus.LOOK, TABS_HEIGHT, FocusSpacing.AIR)

    /** From the title's top to the tab row's (the header line and [HEADER_TABS] at rest), and from the tab row's top to the list's (the list's own top padding of 14 px is the room to the tabs). */
    val TITLE_TO_TABS: Float = PILL_HEIGHT + HEADER_TABS.rest
    const val TABS_TO_LIST = 106f

    /** Under this stage width the eight labelled tabs (about 1650 px with both badges) do not fit: only the selected tab keeps its label. */
    const val FULL_TABS_MIN_WIDTH = 1760f

    /** The compact stage (small panels) drops the title: the tab row starts at the content area's top, the list this far under it. */
    const val COMPACT_MARGIN = Compact.MARGIN
    const val COMPACT_TABS_TO_LIST = TABS_HEIGHT + 8f

    /** The settings family's content area: the status bar above, the hint bar below. */
    fun area(stage: StageMetrics): ContentArea = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)

    /**
     * The top of the title (and of the compact tab row, which has no title above it). The header holds focusable pills (Search, Reset all,
     * the compact circles, the tabs on a TV), so their focus reach is counted too (L3).
     */
    fun top(stage: StageMetrics): Float = area(stage).top + FocusSpacing.PILL.reach(PILL_HEIGHT)

    /** The tab row's top: under the title, or at the content area's top on a compact stage. */
    fun tabsY(stage: StageMetrics): Float = top(stage) + if (stage.shape == StageShape.COMPACT) 0f else TITLE_TO_TABS

    /** The list's top edge. */
    fun listTop(stage: StageMetrics): Float = tabsY(stage) + if (stage.shape == StageShape.COMPACT) COMPACT_TABS_TO_LIST else TABS_TO_LIST

    /**
     * What a section's heading takes above its first row: its [SECTION_TOP] + 2 px of padding, its line of 16 px text and the rows' gap
     * ([SETTING_ROWS]) to the row. With that gap above it too, a heading keeps the 20 px it had under the row before it.
     */
    const val SECTION_HEADING = 44f
    const val SECTION_TOP = 2f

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

    /** The compact search circle: the tab row's height scaled, a 64 px target at least. */
    fun searchSize(stage: StageMetrics): Float = maxOf(TABS_HEIGHT * stage.compactScale, 64f)

    /**
     * The height of a list's tallest row (one with impact chips) on this stage: its least height, or its two lines (the chips and the name,
     * about 64 px) plus its scaled padding when that is more. The dock under the list leaves room for three of
     * them ([HelpDockLayout.height]).
     */
    fun tallRow(stage: StageMetrics): Float = maxOf(120f * stage.compactScale, 64.2f + 28f * stage.compactScale)

    /** The side margin of the screen: [TITLE_X] on every shape but the compact one, where it is the 48 px floor plus the display cutout. */
    fun margin(stage: StageMetrics): Float =
        if (stage.shape == StageShape.COMPACT) COMPACT_MARGIN + maxOf(stage.safe.left, stage.safe.right) else TITLE_X

    /** The room kept free at the bottom: the content area's bottom limit (the hint bar, the cutout and the gap). */
    fun bottom(stage: StageMetrics): Float = area(stage).bottom
}

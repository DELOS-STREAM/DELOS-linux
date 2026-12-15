package com.limelight.shell.screens

import com.limelight.shell.settings.withAutoAudio
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.SharedPreferences
import com.limelight.R
import com.limelight.shell.platform.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKind
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import com.limelight.shell.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.shell.ContextMenu
import com.limelight.shell.LocalShell
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.ToastAction
import com.limelight.shell.companion.CompanionHelp
import com.limelight.shell.companion.HelpSource
import com.limelight.shell.companion.PublishCompanionHelp
import com.limelight.shell.companion.companionShowsHelp
import com.limelight.shell.companion.helpShort
import com.limelight.shell.companion.helpSource
import com.limelight.shell.companion.hidesDescription
import com.limelight.shell.data.ArtKind
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.LocalBoxArt
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.data.rememberArtwork
import com.limelight.shell.data.rememberBoxArt
import com.limelight.shell.link.currentTransport
import com.limelight.shell.settings.*
import com.limelight.shell.ui.MarqueeText
import com.limelight.shell.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The per-game settings (docs/PER_APP_SETTINGS.md): a slim hero banner with the game's name, the number of its custom settings
 * and Reset all; the Stream / Display / Audio / Controls tabs centred under it like the global settings, with their sections and
 * rows in the same order ([GameSettingsStore.rowKeys]); the shared rows and gliding plate; and the
 * description panel of the global settings. A setting this game overrides is marked on its row ([RowOverride]) and resets with X
 * (or its touch button).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameSettingsScreen(screen: Screen.GameSettings, profiles: ProfileStore, appearance: Appearance) {
    val shell = LocalShell.current
    val res = textResources()
    // The catalog is read in the language of these resources
    profiles.catalog.refresh(res)
    val feedback = LocalFeedback.current
    val picker = LocalRowPicker.current
    val activity = LocalActivity.current
    val profile by profiles.profiles.collectAsStateWithLifecycle()
    val game = remember(screen.pc.uuid, screen.app.id, profile.currentId) {
        GameSettingsStore(profiles.settings(), screen.pc.uuid, screen.app.id)
    }
    val stream = remember(game) { StreamSettingsStore(profiles.catalog) { game.preferences } }
    DisposableEffect(stream) { onDispose { stream.close() } }
    val values by stream.values.collectAsStateWithLifecycle()
    // What the profile has, for "Profile: …" on the custom rows (the game's own store overlays its overrides on it)
    val profileStream = remember(game) { StreamSettingsStore(profiles.catalog, profiles::settings) }
    DisposableEffect(profileStream) { onDispose { profileStream.close() } }
    val profileValues by profileStream.values.collectAsStateWithLifecycle()
    // The same recommendation as the settings, for this game's PC; testing the link is done in Settings
    val guidance = rememberLinkGuidance(screen.pc, values)
    val bitrateHint = guidance?.line(res) ?: pyroWaveRecommendedBitrateKbps(values)?.let { res.getString(R.string.link_recommended_plain, it / 1000) }
    var caps by remember(activity) { mutableStateOf<SettingsCapabilities?>(null) }
    LaunchedEffect(activity) {
        if (activity != null) caps = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) }.also { stream.capabilities = it }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // The global settings' rows of this tab, in their sections; without a touchscreen no on-screen controls, as there
    val touchscreen = remember(activity) { activity?.let { hasTouchscreen(it) } != false }
    val shownFor = mapOf("video_format" to values["video_format"], "list_sgsr_quality" to values["list_sgsr_quality"])
    val rows = remember(tab, caps, res, touchscreen, shownFor) {
        gameSettingRows(res, profiles.catalog, GameSettingsStore.TABS[tab], caps?.hidden ?: emptySet(), touchscreen, shownFor)
    }
    // Text rows (custom resolution, refresh rate, bitrate) open the global settings' dialog, writing this game's values
    val act = settingsActions(profiles, stream)
    var focusedKey by remember(tab) { mutableStateOf<String?>(null) }
    // Focus on the Reset all pill (above the list): the panel then shows the game, not the row last focused
    var onBanner by remember { mutableStateOf(false) }
    val focused = rows.firstOrNull { it.key == focusedKey }.takeIf { !onBanner }
    // The effective values do not change when an override equals the value it replaces, so the source
    // labels follow the stored overrides instead.
    var overrideVersion by remember(game) { mutableIntStateOf(0) }
    DisposableEffect(game) {
        val base = profiles.settings()
        val listener = com.limelight.shell.platform.OnSharedPreferenceChangeListener { _, _ -> overrideVersion++ }
        base.registerOnSharedPreferenceChangeListener(listener)
        onDispose { base.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val custom = remember(game, overrideVersion) { game.customRows() }
    val tabCustom = customCounts(custom)
    val transfer = rememberFocusTransfer()
    val window = LocalWindowInfo.current
    val scroll = remember(tab) { ScrollState(0) }
    val navigation = key(tab, game) { rememberFocusedListNavigation(rows.map { it.key }) }
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val compact = stage.shape == StageShape.COMPACT
    val room = SettingsLayout.listRoom(compact) * k
    val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = k, toEnds = true)
    fun changeTab(next: Int) {
        if (next == tab) return
        transfer.request()
        tab = next
    }
    DisposableEffect(shell, tab) {
        val handler: (Int) -> Unit = { dir ->
            changeTab(Math.floorMod(tab + dir, GameSettingsStore.TABS.size))
            feedback.play(Cue.MOVE)
        }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    LaunchedEffect(tab, navigation, caps) {
        if (caps == null) return@LaunchedEffect
        val first = rows.firstOrNull()?.key ?: return@LaunchedEffect
        snapshotFlow { window.isWindowFocused }.first { it }
        withFrameNanos { }
        withFrameNanos { }
        feedback.silenceNextFocus()
        navigation.requester(first).requestFocus()
    }
    // A reset never asks: it acts, says so, and the toast's Undo (Y or a tap) writes back what it removed
    val resetRow = { key: String ->
        val before = game.backup()
        game.reset(key)
        shell.showToast(res.getString(R.string.settings_game_reset_row_toast), Symbols.RESET, ToastAction(res.getString(R.string.settings_game_undo)) { game.restoreMissing(before) })
    }
    val resetRowNow by rememberUpdatedState(resetRow)
    val resetAll = {
        if (custom.isNotEmpty()) {
            val before = game.backup()
            game.resetAll()
            shell.showToast(res.getString(R.string.settings_game_reset_all_toast), Symbols.RESET, ToastAction(res.getString(R.string.settings_game_undo)) { game.restoreMissing(before) })
            // The pill dims now that nothing is custom: the focus goes back to the list, where it was
            (focusedKey?.takeIf { key -> rows.any { it.key == key } } ?: rows.firstOrNull()?.key)?.let { navigation.requester(it).requestFocus() }
        }
    }
    // X resets the focused custom row (set only then: otherwise X keeps its other meaning, the context menu)
    val focusedCustomKey = focusedKey?.takeIf { it in custom && !onBanner }
    DisposableEffect(shell, focusedCustomKey) {
        val key = focusedCustomKey
        val handler: (() -> Unit)? = key?.let { { feedback.play(Cue.SELECT); resetRowNow(it) } }
        shell.onGameReset = handler
        onDispose { if (shell.onGameReset === handler) shell.onGameReset = null }
    }
    // The input in use (the last one): a finger or a mouse shows a round reset button on every custom row, a controller or a keyboard a pill
    // on the focused one
    val touch = ControllerGlyphs.kind.let { it == InputKind.TOUCH || it == InputKind.POINTER }
    // The hero as the dashboard picks it (hero, else cover, else the PC's artwork), then the placeholder art
    val artwork = LocalArtwork.current
    val heroImage by rememberArtwork(artwork, screen.pc, screen.app, ArtKind.HERO)
    val coverImage by rememberArtwork(artwork, screen.pc, screen.app, ArtKind.COVER)
    val boxImage by rememberBoxArt(LocalBoxArt.current, screen.pc, screen.app)
    val art = appArt(screen.pc, screen.app)
    val linkNote = guidance?.help(res, System.currentTimeMillis(), currentTransport(LocalContext.current))?.let { res.getString(R.string.settings_game_link_note, it) }
    val budget = rememberFrameBudget()
    val gpu = rememberGpuFit(values)
    // A Pearl or Tide that is on but too slow for these settings is turned off (owner, 2026-12-14)
    androidx.compose.runtime.LaunchedEffect(gpu) { gpu?.let { stream.turnOffWhatDoesNotFit(it) } }
    val detail = focused?.let {
        gameSettingDetails(res, it, values, caps?.choices(res, it, values) ?: it.choices, budget) +
            if (it.key == "seekbar_bitrate_kbps" && linkNote != null) "\n\n$linkNote" else ""
    }
    val gpuFit = focused?.let { SettingsHelp.gpuFit(res, it.key, values, gpu) }
    val focusedChoices = focused?.let { caps?.choices(res, it, values) ?: it.choices }.orEmpty()
    val currentLabel = focused?.let { profileValueLabel(res, it, values[it.key] ?: it.default, focusedChoices) }
    val profileLabel = focused?.let { profileValueLabel(res, it, profileValues[it.key] ?: it.default, focusedChoices) }
    // On a dual-screen device the second panel shows the focused option's description, large; the list then has the room of the panel (docs/DUAL_SCREEN.md)
    val helpTitle = focused?.label ?: res.getString(R.string.settings_game_panel_title)
    val helpBody = listOfNotNull(gpuFit?.text, detail?.takeIf { it.isNotBlank() } ?: res.getString(R.string.settings_game_only_this_game, screen.app.name))
        .joinToString("\n\n")
    val help = CompanionHelp(
        identity = focused?.key ?: "game",
        icon = focused?.icon ?: Symbols.TUNE,
        title = helpTitle,
        body = helpBody,
        short = helpShort(focused?.description, helpBody, helpTitle),
        section = res.getString(R.string.companion_screen_game_settings),
        source = gameSettingsSource(res, focused, focused?.key in custom, touch, currentLabel, profileLabel, tabCustom),
        impact = focused?.let { impact(it.key, values) },
        savedNote = true,
    )
    PublishCompanionHelp(help)
    val hideDescription = hidesDescription(companionShowsHelp(), help)
    val bottom = SettingsLayout.bottom(stage)
    val margin = SettingsLayout.margin(stage)
    // Compact: one header row on a shorter banner (the name, the tabs and Reset all as a circle), the list at full width under it and the
    // description as a dock under the list
    val headTop = GameSettingsLayout.headTop(stage)
    val headHeight = GameSettingsLayout.headHeight(stage)
    val listTop = GameSettingsLayout.listTop(stage)
    val listInnerTop = if (compact) GameSettingsLayout.COMPACT_LIST_INNER_TOP else GameSettingsLayout.LIST_INNER_TOP
    val listX = if (compact) margin - 18f else GameSettingsLayout.LIST_X
    // Compact: where the dock would leave fewer than three whole rows the description stands beside the list instead, the rows on two lines
    val beside = compact && !hideDescription && SettingsFit.variant(stage, listTop + listInnerTop) == SettingsFit.Variant.BESIDE
    val panelWidth = SettingsFit.panelWidth(stage)
    // The list spans the panel's room too while a companion window shows the description
    val listWidth = when {
        beside -> stage.stageWidth - margin - panelWidth - SettingsFit.PANEL_GAP - listX
        compact -> stage.stageWidth - 2 * (margin - 18f)
        hideDescription -> stage.stageWidth - 2 * GameSettingsLayout.LIST_X
        else -> stage.stageWidth - GameSettingsLayout.LIST_WIDTH_LESS
    }
    val dockHeight = HelpDockLayout.height(stage.stageHeight, listTop + listInnerTop, bottom, SettingsLayout.tallRow(stage))
    val listBottom = if (compact && !hideDescription && !beside) bottom + dockHeight + HelpDockLayout.LIST_GAP else bottom
    // The header breathes (docs/DESIGN_SYSTEM.md, "Breathing row"): the custom-settings chip (and the compact tabs) give way to a focused
    // Reset all, the tab row to a TV's focused tab
    val resetBreath = remember { FocusBreath() }
    val tabsBreath = remember { FocusBreath() }
    val stagePx = stageUnit()
    var resetWidth by remember { mutableFloatStateOf(0f) }
    // Nothing to reset: dimmed and skipped. Down returns to the row last focused, not the nearest one
    val resetModifier = Modifier.onSizeChanged { resetWidth = it.width / stagePx }.breathingItem(FocusSpacing.PILL, breath = resetBreath)
        .alpha(if (custom.isEmpty()) .4f else 1f)
        .onFocusChanged { onBanner = it.hasFocus }
        .focusProperties {
            canFocus = custom.isNotEmpty()
            down = (focusedKey?.takeIf { key -> rows.any { it.key == key } } ?: rows.firstOrNull()?.key)
                ?.let { navigation.requester(it) } ?: androidx.compose.ui.focus.FocusRequester.Default
        }
    val tabs: @Composable () -> Unit = {
        ShoulderLabel("L1")
        GameSettingsStore.TABS.forEachIndexed { i, next ->
            TabPill(next.icon, next.label(res), tab == i, Modifier.padding(horizontal = 5.px), tabCustom[i], collapse = compact) { changeTab(i) }
        }
        ShoulderLabel("R1")
    }
    Box(Modifier.fillMaxSize()) {
        FocusTransferTarget(transfer)
        GameBanner(art, heroImage ?: coverImage ?: boxImage, com.limelight.shell.ui.heroBlur(appearance.heroBlur))
        if (compact) {
            // The eyebrow and the game's name, the tabs (centred on the stage while the name leaves them the room, else flush against the
            // circle) and Reset all, which is flush with the content's right edge like the global settings' search
            // The count of the game's custom settings (the chip of the 16:9 header) is the accent badge on the circle
            CompactGameHeader(screen.pc.name, screen.app.name, headTop, headHeight, tabs,
                give = { gap -> SettingsLayout.circleGive(SettingsLayout.searchSize(stage), gap, resetBreath.progress) }) {
                val searchSize = SettingsLayout.searchSize(stage)
                Box(Modifier.size(searchSize.px)) {
                    CircleIconButton(Symbols.RESET, stringResource(R.string.settings_game_reset_all) + " · " + customSettingsLabel(res, custom.size),
                        resetModifier.size(searchSize.px), clickCue = if (custom.isEmpty()) null else Cue.SELECT, click = resetAll)
                    if (custom.isNotEmpty()) {
                        val colors = LocalDelosColors.current
                        Box(Modifier.align(Alignment.TopEnd).offset(y = (-10).px).zIndex(5f).defaultMinSize(minWidth = 30.px, minHeight = 30.px)
                            .clip(CircleShape).background(colors.accent).padding(horizontal = 8.px), contentAlignment = Alignment.Center) {
                            BasicText("${custom.size}", style = TextStyle(color = colors.onAccent, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 18.tpx))
                        }
                    }
                }
            }
        } else {
            // The eyebrow, the game's name, the custom-settings chip and Reset all, on the banner
            GameHeader(screen.pc.name, screen.app.name, custom.size, Modifier.offset(margin.px, headTop.px)
                .width((stage.stageWidth - 2 * margin).px).height(headHeight.px),
                chipGive = { resetBreath.progress * Breathing.target(FocusSpacing.PILL, resetWidth, GameSettingsLayout.CHIP_TO_RESET) }) {
                PillButton(stringResource(R.string.settings_game_reset_all), Symbols.RESET, resetAll, resetModifier,
                    compact = true, clickCue = if (custom.isEmpty()) null else Cue.SELECT)
            }
            // Centred on the stage, like the global settings' tabs
            TabRow(GameSettingsLayout.tabsTop(stage), SettingsLayout.TABS_HEIGHT.px, left = margin, right = stage.stageWidth - margin,
                drop = { GameSettingsLayout.HEAD_TABS.opening(0f, tabsBreath.progress) }, breath = tabsBreath, content = tabs)
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, LocalEntranceStagger provides rememberEntranceStagger(tab to game), LocalRowValueUnder provides beside) {
            key(tab, game) {
                // One ring glides between the rows; the host carries the list's size and viewport (room at the sides for the plate's glow, edges
                // that fade while rows continue behind them), so the ring fades with the rows
                SettingRowList(Modifier.padding(start = listX.px, top = listTop.px, bottom = listBottom.px)
                    .width(listWidth.px).fillMaxHeight().settingListViewport(stage, scroll, SettingsLayout.listFade(compact))) {
                    Column(
                        modifier = Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                            .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = listInnerTop.px, bottom = 140.px),
                        verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
                        // The global settings' section headings, over the first row of each section
                        var previous = ""
                        val autoAudio = com.limelight.shell.settings.rememberAutoAudio()
                        rows.forEach { spec ->
                            if (spec.section != previous) {
                                key("section-${spec.section}") { SectionHeading(spec.section) }
                                previous = spec.section
                            }
                            key(spec.key) {
                                val current = values[spec.key] ?: spec.default
                                val choices = if (spec.kind == SettingKind.CHOICE) (caps?.choices(res, spec, values) ?: spec.choices).withAutoAudio(res, spec.key, autoAudio) else spec.choices
                                val value = when (spec.kind) {
                                    SettingKind.TOGGLE -> RowValue.Toggle(current as? Boolean ?: false) { stream.write(spec, it) }
                                    SettingKind.CHOICE -> RowValue.Choice(spec.choiceLabel(res, current, choices), { dir ->
                                        nextSettingChoice(current, choices, dir)?.let { stream.write(spec, it.value) }
                                    }, options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current },
                                        onPick = { i -> choices.getOrNull(i)?.let { stream.write(spec, it.value) } })
                                    SettingKind.SLIDER -> RowValue.Slider((current as? Number)?.toInt() ?: spec.min,
                                        spec.min, spec.max, spec.step, spec.unit, spec.divisor,
                                        minText = if (spec.key == "seekbar_gyro_smoothing") res.getString(R.string.settings_screen_gyro_off, 0) else null) { stream.write(spec, it) }
                                    SettingKind.TEXT -> RowValue.Text(textValueLabel(res, spec.key, current)) { act(spec) }
                                    else -> RowValue.Info(current?.toString().orEmpty())
                                }
                                val isCustom = spec.key in custom
                                val hint = bitrateHint.takeIf { spec.key == "seekbar_bitrate_kbps" }
                                val profileLine = res.getString(R.string.settings_game_profile_line, profileValueLabel(res, spec, profileValues[spec.key] ?: spec.default, choices))
                                val enabled = caps != null && stream.enabled(spec, caps, gpu)
                                // A custom row resets from START: a choice's list of values ends with the reset, a slider's menu opens its popup
                                // or resets, another row's menu resets; X resets it directly
                                val adjust = rowPopupFor(spec.label, value).takeIf { value is RowValue.Slider && enabled && picker != null }
                                    ?.let { popup -> listOf(MenuItem(Symbols.TUNE, res.getString(R.string.shell_hint_adjust)) { picker?.invoke(popup) }) }.orEmpty()
                                val menu = if (isCustom) ContextMenu(spec.label, adjust + MenuItem(Symbols.RESET, res.getString(R.string.settings_game_reset_menu)) { resetRow(spec.key) }) else null
                                SettingRow(spec.icon, spec.label, value, Modifier.focusedListRow(navigation, spec.key),
                                    // Compact: the dock under the list says where the focused value comes from, so a plain row keeps only the hint
                                    description = (if (compact) hint else dotJoin(res, res.getString(R.string.settings_game_from_profile), hint)).takeIf { !isCustom },
                                    override = if (isCustom) RowOverride(dotJoin(res, profileLine, hint), touch) { resetRow(spec.key) } else null,
                                    enabled = enabled, contextMenu = menu,
                                    impact = impact(spec.key, values), beta = isBetaSetting(spec.key),
                                    subtitle = settingSubtitle(res, spec.key), status = SettingsHelp.gpuFit(res, spec.key, values, gpu)?.takeIf { SettingsHelp.showsGpuFitDot(spec.key) }?.state?.tone(),
                                    onFocused = { focusedKey = spec.key },
                                    popupReset = if (isCustom) ({ resetRow(spec.key) }) else null)
                            }
                        }
                    }
                }
            }
        }
        if (!hideDescription) GameSettingsPanel(
            when {
                beside -> Modifier.align(Alignment.TopEnd).padding(top = listTop.px, end = margin.px, bottom = bottom.px).width(panelWidth.px).fillMaxHeight()
                compact -> Modifier.align(Alignment.BottomCenter).padding(start = margin.px, end = margin.px, bottom = bottom.px).fillMaxWidth().height(dockHeight.px)
                else -> Modifier.align(Alignment.TopEnd).padding(top = GameSettingsLayout.panelTop(stage).px, end = SettingsLayout.TITLE_X.px, bottom = bottom.px)
                    .width(520.px).fillMaxHeight()
            },
            game = screen.app.name, focused = focused, isCustom = focused?.key in custom, touch = touch,
            currentLabel = currentLabel, profileLabel = profileLabel,
            detail = detail, tabCustom = tabCustom,
            showImpactLegend = focused != null && impact(focused.key, values) != null, gpuFit = gpuFit,
            dock = compact && !beside,
        )
    }
}

/**
 * Where the per-game screen puts its banner, title block, tabs, list and panel (stage px; docs/GUI.md). The header starts at the
 * settings family's top ([SettingsLayout.top]: the content area under the status bar); the tabs, the list and the panel keep their
 * distances under it. The header grows with the interface size where its two lines no longer fit ([headHeight]), and everything under
 * it moves down by as much.
 */
internal object GameSettingsLayout {
    /** The header's height at interface size 1 (16:9); taller where the title block needs it ([headHeight]). */
    const val HEAD_HEIGHT = 92f

    /**
     * The header over the tab row: a breathing gap (docs/DESIGN_SYSTEM.md, "Breathing row") resting at the focus air under the title block,
     * opening while a TV's tab has the focus (the tab row moves down). Reset all is centred on the header, at least 14 px inside its bottom,
     * so its focus edge keeps the focus air from the tabs without opening it (GameSettingsHeaderTest).
     */
    val HEAD_TABS = BreathingPair(null, 0f, TabFocus.LOOK, SettingsLayout.TABS_HEIGHT, FocusSpacing.AIR)
    val HEAD_TO_TABS: Float = HEAD_HEIGHT + HEAD_TABS.rest

    /** The banner reaches this far under the header's top (its art fades out under the tabs, 84 px under their top). */
    val BANNER_BELOW_HEAD: Float = HEAD_TO_TABS + 84f

    /**
     * The custom-settings chip beside Reset all at rest, a breathing gap along the header: the chip gives way toward the name while Reset
     * all has the focus.
     */
    const val CHIP_TO_RESET = FocusSpacing.AIR

    /** The title block: the eyebrow (Figtree at its own line, 1.2 em: figtree.ttf hhea), [TITLE_GAP] and the game's name (Unbounded). */
    const val EYEBROW_SIZE = 16f
    const val EYEBROW_LINE = 1.2f
    const val TITLE_GAP = 4f
    const val NAME_SIZE = 46f
    const val NAME_LINE = 1.35f

    /** The list's top edge under the header's (90 px under the tabs' top; its top fade is 14 px) and the padding inside it. */
    val HEAD_TO_LIST: Float = HEAD_TO_TABS + 90f
    const val LIST_INNER_TOP = 30f
    const val LIST_X = 132f

    /**
     * The list spans from [LIST_X] to the panel's left edge (38 px short of it): its width is the stage width less this, 1080 at 1920.
     * It is the panel's 520 px plus the right margin of 150, the gap of 38 and [LIST_X].
     */
    const val LIST_WIDTH_LESS = 840f
    val HEAD_TO_PANEL: Float = HEAD_TO_TABS + 106f

    /**
     * The compact stage: a shorter banner and ONE header row at the content area's top: the name at the left, the 66 px tabs (64 touch
     * minimum) and the Reset all circle. The list at full width starts where the row ends, its first row [COMPACT_LIST_INNER_TOP] further
     * down: about 30 px under the tabs.
     */
    const val COMPACT_BANNER_BELOW_HEAD = 96f
    const val COMPACT_HEAD_HEIGHT = 88f
    const val COMPACT_LIST_INNER_TOP = 20f

    /** The header's top: the settings family's ([SettingsLayout.top]). */
    fun headTop(stage: StageMetrics): Float = SettingsLayout.top(stage)

    /** The title block's height at [textScale]: the eyebrow's line, the gap and the name's line, both lines zoomed with the interface size. */
    fun titleHeight(textScale: Float): Float = (EYEBROW_SIZE * EYEBROW_LINE + NAME_SIZE * NAME_LINE) * textScale + TITLE_GAP

    /** The header's height: [HEAD_HEIGHT] (compact [COMPACT_HEAD_HEIGHT]) or the title block's where that is taller. */
    fun headHeight(stage: StageMetrics): Float =
        maxOf(if (stage.shape == StageShape.COMPACT) COMPACT_HEAD_HEIGHT else HEAD_HEIGHT, titleHeight(stage.textScale))

    /** How far the header grew past its base height; the tabs, the list, the panel and the banner move down by as much. */
    private fun growth(stage: StageMetrics): Float =
        headHeight(stage) - if (stage.shape == StageShape.COMPACT) COMPACT_HEAD_HEIGHT else HEAD_HEIGHT

    /** The tab row's top on the taller shapes (compact: the tabs are in the header row). */
    fun tabsTop(stage: StageMetrics): Float = headTop(stage) + HEAD_TO_TABS + growth(stage)

    /** The 520 px panel's top on the taller shapes. */
    fun panelTop(stage: StageMetrics): Float = headTop(stage) + HEAD_TO_PANEL + growth(stage)

    /** The list's top edge: under the header row (compact) or under the header and the tabs. */
    fun listTop(stage: StageMetrics): Float = headTop(stage) + growth(stage) + if (stage.shape == StageShape.COMPACT) COMPACT_HEAD_HEIGHT else HEAD_TO_LIST

    /** The banner's height: it holds the header (and the tabs on the taller shapes). */
    fun bannerHeight(stage: StageMetrics): Float =
        headTop(stage) + growth(stage) + if (stage.shape == StageShape.COMPACT) COMPACT_BANNER_BELOW_HEAD else BANNER_BELOW_HEAD

    /** The game's name keeps at least this much of the compact header row; the tabs scroll in the rest. */
    const val TITLE_MIN = 240f
}

/**
 * The hero banner: the game's artwork blurred like the app's hero ([HeroBitmaps.render], the same cached bitmap as the
 * dashboard's background), the top of the hero's area; the placeholder art while there is no image (and under it while it
 * loads). A scrim keeps the title legible on bright art, and the strip fades into the page towards its bottom.
 */
@Composable
internal fun GameBanner(art: GameArt, image: ImageBitmap?, blurPx: Int) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val area = remember(stage.stageWidth, stage.stageHeight) { HeroArea.of(stage) }
    val bannerHeight = GameSettingsLayout.bannerHeight(stage)
    Box(Modifier.fillMaxWidth().height(bannerHeight.px)
        // The picture fading into the page is no scroll edge: no dissolve
        .fadeMask(stage, vertical = true, startClear = 0f, startSolid = 1f, endSolid = bannerHeight * .65f, endClear = 0f, dissolve = false),
        contentAlignment = Alignment.TopCenter) {
        PlaceholderArt(art.hue, art.hue2, art.icon, Modifier.fillMaxSize(), glyphSize = 420f, glyphRight = 84f, glyphTop = -.14f, glyphAlpha = .14f)
        if (image != null) {
            val lens by produceState(if (blurPx > 0) HeroBitmaps.cached(art.id, image, blurPx, area) else null, art.id, image, blurPx, area) {
                value = if (blurPx > 0) HeroBitmaps.cached(art.id, image, blurPx, area) ?: withContext(Dispatchers.Default) { HeroBitmaps.render(art.id, image, blurPx, area) } else null
            }
            val shown = if (blurPx > 0) lens else image
            val alpha by animateFloatAsState(if (shown != null) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "bannerArt")
            shown?.let {
                if (blurPx > 0) {
                    // The stage-wide top of the hero's overscanned area (2100 x 1260 at 16:9), as the dashboard shows it
                    Image(it, null, Modifier.requiredSize(area.width.px, area.height.px).offset(y = (-(area.height - stage.stageHeight) / 2f).px).graphicsLayer { this.alpha = alpha },
                        contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low)
                } else {
                    Image(it, null, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                }
            }
        }
        Box(Modifier.fillMaxSize().drawBehind {
            val bg = colors.bg
            drawRect(Brush.horizontalGradient(0f to bg.copy(alpha = .7f), .5f to bg.copy(alpha = .2f), 1f to bg.copy(alpha = 0f)))
            drawRect(Brush.verticalGradient(0f to bg.copy(alpha = .15f), 1f to bg.copy(alpha = .55f)))
        })
    }
}

/** The title block on the banner: the eyebrow, the game's name and, on the right, the custom-settings chip and [action] (Reset all). */
@Composable
internal fun GameHeader(pc: String, game: String, customCount: Int, modifier: Modifier, chipGive: () -> Float, action: @Composable () -> Unit) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val k = stageUnit()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        GameTitle(pc, game, Modifier.weight(1f))
        Spacer(Modifier.width(16.px))
        // [GameSettingsLayout.CHIP_TO_RESET] before Reset all, more while it has the focus: the name gives up the room
        Box(Modifier.breathingSpace(k) { GameSettingsLayout.CHIP_TO_RESET + chipGive() }) {
            Chip(if (customCount == 0) Symbols.CHECK_CIRCLE else Symbols.TUNE, customSettingsLabel(res, customCount), if (customCount == 0) null else colors.accent3)
        }
        action()
    }
}

/** The eyebrow ("Game settings · the PC") over the game's name, each on one line. */
@Composable
private fun GameTitle(pc: String, game: String, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    // The prototype's text shadows (0 2 10 and 0 4 24) keep the text legible on a bright hero
    val shadow = if (colors.dark) Shadow(Color.Black.copy(alpha = .5f), Offset(0f, 3f * k), 12f * k) else null
    Column(modifier, verticalArrangement = Arrangement.spacedBy(GameSettingsLayout.TITLE_GAP.px)) {
        BasicText(stringResource(R.string.settings_game_eyebrow, pc).uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = GameSettingsLayout.EYEBROW_SIZE.tpx, letterSpacing = .14.em, shadow = shadow))
        MarqueeText(game,
            style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = GameSettingsLayout.NAME_SIZE.tpx,
                lineHeight = GameSettingsLayout.NAME_LINE.em, shadow = shadow))
    }
}

/**
 * The compact header row at [y]: the title block at the left, the [tabs] and [action] (Reset all as a circle) flush with the content's right
 * edge. The tabs are placed by [TabRowLayout]: exactly centred on the stage while the name leaves them the room, otherwise their R1 badge
 * sits [SettingsLayout.SEARCH_GAP] before the circle; the name has what is left of them and ends in an ellipsis when that is too little.
 */
@Composable
private fun CompactGameHeader(
    pc: String, game: String, y: Float, height: Float, tabs: @Composable () -> Unit, give: (Float) -> Float, action: @Composable () -> Unit,
) {
    val stage = LocalStage.current
    val margin = SettingsLayout.margin(stage)
    val scroll = rememberScrollState()
    Layout(
        content = {
            GameTitle(pc, game, Modifier)
            SelectionPillHost(Modifier.height(targetPx(SettingsLayout.TABS_HEIGHT)).tabScroll(scroll), content = tabs)
            action()
        },
        modifier = Modifier.offset(y = y.px).fillMaxWidth().height(height.px),
    ) { measurables, constraints ->
        val k = stage.dpPerPx * density
        val width = constraints.maxWidth
        val rowHeight = constraints.maxHeight
        val button = measurables[2].measure(Constraints(maxHeight = rowHeight))
        val edge = margin * k
        val gap = 24f * k
        val outset = SHOULDER_OUTSET * k
        // The name keeps at least TITLE_MIN of the row; the tabs scroll in what is left between it and the circle
        val titleRoom = minOf(measurables[0].maxIntrinsicWidth(rowHeight).toFloat(), GameSettingsLayout.TITLE_MIN * k)
        val natural = measurables[1].maxIntrinsicWidth(rowHeight)
        val placement = TabRowLayout.place(
            width.toFloat(), natural.toFloat(), outset,
            left = edge + titleRoom + gap, right = width - edge - button.width - SettingsLayout.SEARCH_GAP * k,
        )
        val row = measurables[1].measure(Constraints(maxWidth = placement.width.roundToInt(), maxHeight = rowHeight))
        val x = placement.x
        val title = measurables[0].measure(Constraints(maxWidth = (x + outset - gap - edge).roundToInt().coerceAtLeast(0), maxHeight = rowHeight))
        // The circle's focus keeps the focus air from the R1 badge: the tabs give way toward the start (SettingsLayout.circleGive)
        val circleGap = (width - edge - button.width - (x + placement.width - outset)) / k
        layout(width, rowHeight) {
            title.place(edge.roundToInt(), (rowHeight - title.height) / 2)
            row.place((x - give(circleGap) * k).roundToInt(), (rowHeight - row.height) / 2)
            button.place((width - edge).roundToInt() - button.width, (rowHeight - button.height) / 2)
        }
    }
}

/**
 * The description panel of the global settings (520 px, [SettingsHelpPanel]) for a game: the focused option's icon, name, where its
 * value comes from (custom for this game, with the profile's value, or the profile's), its help and the autosave note. With nothing
 * focused it sums up how many settings this game customises.
 */
@Composable
internal fun GameSettingsPanel(
    modifier: Modifier, game: String, focused: SettingSpec?, isCustom: Boolean, touch: Boolean,
    currentLabel: String?, profileLabel: String?, detail: String?, tabCustom: List<Int>,
    showImpactLegend: Boolean = false,
    gpuFit: com.limelight.shell.settings.GpuFitNote? = null,
    /** The compact dock under the list; otherwise the panel beside it (16:9, or a compact stage's [SettingsFit.Variant.BESIDE]). */
    dock: Boolean,
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val compact = LocalStage.current.shape == StageShape.COMPACT
    val source: @Composable () -> Unit = {
        SourceBox(gameSettingsSource(res, focused, isCustom, touch, currentLabel, profileLabel, tabCustom))
    }
    val help: @Composable () -> Unit = {
        // The compact dock has no room between its icon and name: the benchmark's result opens its body
        if (dock) gpuFit?.let { GpuFitHelp(it) }
        BasicText(detail?.takeIf { it.isNotBlank() } ?: stringResource(R.string.settings_game_only_this_game, game),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (dock) 21 else 22).tpx, lineHeight = 1.45.em))
    }
    val savedNote: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.padding(top = (if (dock) 0 else 10).px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
            Symbol(Symbols.CHECK_CIRCLE, 20.tpx, colors.text3)
            BasicText(stringResource(R.string.settings_game_saved_note), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 17.tpx))
        }
    }
    if (dock) {
        // One scrolling body under the header: where the value comes from (custom for this game, with the profile's value, or the profile's)
        // first, then the help, what the impact chips mean and the autosave note
        HelpDock(modifier, focused?.icon ?: Symbols.TUNE, focused?.label ?: stringResource(R.string.settings_game_panel_title), focused?.key to detail,
            showImpactLegend, footer = savedNote) {
            source()
            help()
        }
        return
    }
    SettingsHelpPanel(modifier, focused?.icon ?: Symbols.TUNE, focused?.key to detail,
        head = {
            // The benchmark's result between the icon and the name (prototype variant A, owner 2026-12-13), clear of the icon
            gpuFit?.let { GpuFitHelp(it, Modifier.padding(top = GPU_FIT_HELP_GAP.px)) }
            BasicText(focused?.label ?: stringResource(R.string.settings_game_panel_title), style = TextStyle(color = colors.text, fontFamily = Unbounded,
                fontWeight = FontWeight.SemiBold, fontSize = 30.tpx), modifier = Modifier.padding(top = 8.px))
            source()
        },
        body = {
            help()
            // A compact stage's narrow panel keeps the chips' legend right under the help
            if (compact && showImpactLegend) ImpactLegend(wrap = true)
        },
        foot = {
            if (!compact && showImpactLegend) ImpactLegend()
            savedNote()
        },
    )
}

/**
 * What the source box says (the panel's and the companion screen's): where the focused value comes from (custom for this game, with the
 * profile's value and how to reset it, or the profile's), or with nothing focused how many settings this game customises ([tabCustom]:
 * per tab, [customCounts]). The value is the [HelpSource.strong] part, set in bold.
 */
internal fun gameSettingsSource(
    res: com.limelight.shell.platform.ShellText, focused: SettingSpec?, isCustom: Boolean, touch: Boolean,
    currentLabel: String?, profileLabel: String?, tabCustom: List<Int>,
): HelpSource {
    val total = tabCustom.sum()
    // The string is formatted around a marker that the value then replaces; %2$s is the name of the X button (the touch sentence has no second argument)
    val marker = "\u0001"
    val xButton = StreamMenuSettings.buttonName(res, ShellKeys.KEYCODE_BUTTON_X)
    fun sentence(@androidx.annotation.StringRes id: Int, value: String, custom: Boolean, icon: String, title: String) =
        helpSource(custom, icon, title, res.getString(id, marker, xButton), marker, value)
    return when {
        focused == null -> helpSource(total > 0, if (total > 0) Symbols.TUNE else Symbols.CHECK_CIRCLE, customSettingsLabel(res, total),
            customSummary(res, tabCustom), "", "")
        isCustom -> sentence(if (touch) R.string.settings_game_profile_value_touch else R.string.settings_game_profile_value_button,
            profileLabel.orEmpty(), true, Symbols.TUNE, res.getString(R.string.settings_game_custom_title))
        else -> sentence(R.string.settings_game_currently, currentLabel.orEmpty(), false, Symbols.ACCOUNT_CIRCLE, res.getString(R.string.settings_game_from_profile))
    }
}

/** The panel's source box (`.src`): a quiet frame, violet while the value is custom. */
@Composable
private fun SourceBox(source: HelpSource) {
    val colors = LocalDelosColors.current
    val tint = colors.accent3
    val custom = source.custom
    val icon = source.icon
    val title = source.title
    val body = buildAnnotatedString {
        append(source.before)
        if (source.strong.isNotEmpty()) withStyle(SpanStyle(color = colors.text, fontWeight = FontWeight.Bold)) { append(source.strong) }
        append(source.after)
    }
    if (LocalStage.current.shape == StageShape.COMPACT) {
        // In the dock's scrolling body: the marker and what the profile (or this game) has as one paragraph that wraps inside the box
        val shape = RoundedCornerShape(16.px)
        Row(Modifier.fillMaxWidth().clip(shape).background(if (custom) tint.copy(alpha = .22f) else colors.text.copy(alpha = .06f))
            .border(1.px, if (custom) tint.copy(alpha = .5f) else colors.line, shape).padding(horizontal = 14.px, vertical = 8.px),
            horizontalArrangement = Arrangement.spacedBy(10.px)) {
            Symbol(icon, 22.tpx, if (custom) tint else colors.text2, filled = true)
            BasicText(buildAnnotatedString {
                withStyle(SpanStyle(color = if (custom) tint else colors.text2, fontWeight = FontWeight.Bold)) { append(title) }
                append("   ")
                append(body)
            }, modifier = Modifier.weight(1f), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 19.tpx, lineHeight = 1.35.em))
        }
        return
    }
    val shape = RoundedCornerShape(20.px)
    Column(Modifier.fillMaxWidth().clip(shape).background(if (custom) tint.copy(alpha = .22f) else colors.text.copy(alpha = .06f))
        .border(1.px, if (custom) tint.copy(alpha = .5f) else colors.line, shape).padding(horizontal = 20.px, vertical = 16.px),
        verticalArrangement = Arrangement.spacedBy(8.px)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
            Symbol(icon, 24.tpx, if (custom) tint else colors.text2, filled = true)
            BasicText(title, style = TextStyle(color = if (custom) tint else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 20.tpx))
        }
        BasicText(body, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx, lineHeight = 1.3.em))
    }
}

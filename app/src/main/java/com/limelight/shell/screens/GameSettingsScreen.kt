package com.limelight.shell.screens

import com.limelight.binding.input.geranos.GeranosPrefs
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKind
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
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
    var device by remember(activity) { mutableStateOf(SettingsCapabilities.last) }
    LaunchedEffect(activity) {
        if (activity != null) device = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) }.also { stream.capabilities = it }
    }
    val caps = rememberDecodable(device, values, profiles.catalog)
    // The header, L1 / R1 and taps follow the selected tab at once; the content, its focus and its help the one it shows, which turns
    // to the selected one (TabTurn)
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val place = rememberSaveable(saver = SettingsPlace.saver(PAGES)) { SettingsPlace() }
    val turn = rememberSettingsTurn({ it }, GameSettingsStore.TABS.size) { SettingsView(selected, place.page) }
    val shown = turn.shown
    val tab = shown.tab
    // The global settings' rows of this tab, in their sections; without a touchscreen no on-screen controls, as there
    val touchscreen = remember(activity) { activity?.let { hasTouchscreen(it) } != false }
    val shownFor = (GeranosPrefs.KEYS + setOf("video_format", "list_sgsr_quality")).associateWith { values[it] }
    val all = remember(tab, caps, res, touchscreen, shownFor) {
        gameSettingRows(res, profiles.catalog, GameSettingsStore.TABS[tab], caps?.hidden ?: emptySet(), touchscreen, shownFor)
    }
    // Text rows (custom resolution, refresh rate, bitrate) open the global settings' dialog, writing this game's values
    val act = settingsActions(stream, screen)
    var focusedKey by remember(shown) { mutableStateOf<String?>(null) }
    val autoAudio = com.limelight.shell.settings.rememberAutoAudio()
    val transfer = rememberFocusTransfer()
    var landing by remember { mutableStateOf<String?>(null) }
    fun choicesOf(spec: SettingSpec) = if (spec.kind == SettingKind.CHOICE) (caps?.choices(res, spec, values) ?: spec.choices).withAutoAudio(res, spec.key, autoAudio) else spec.choices
    fun valueOf(spec: SettingSpec): RowValue {
        val current = values[spec.key] ?: spec.default
        val choices = choicesOf(spec)
        return when (spec.kind) {
            SettingKind.TOGGLE -> if (spec.key == SettingsPage.ADVANCED) RowValue.Toggle(place.advanced) { place.advanced = it }
                else RowValue.Toggle(current as? Boolean ?: false) { stream.write(spec, it) }
            SettingKind.CHOICE -> RowValue.Choice(spec.choiceLabel(res, current, choices), { dir ->
                nextSettingChoice(current, choices, dir)?.let { stream.write(spec, it.value) }
            }, options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current },
                onPick = { i -> choices.getOrNull(i)?.let { stream.write(spec, it.value) } })
            SettingKind.SLIDER -> RowValue.Slider((current as? Number)?.toInt() ?: spec.min,
                spec.min, spec.max, spec.step, spec.unit, spec.divisor,
                minText = if (spec.key == "seekbar_gyro_smoothing") res.getString(R.string.settings_screen_gyro_off, 0) else null) { stream.write(spec, it) }
            SettingKind.TEXT -> RowValue.Text(textValueLabel(res, spec.key, current)) { act(spec) }
            // A subpage's entry: the only row of a game that opens something
            SettingKind.ACTION -> RowValue.Action {
                transfer.request()
                landing = null
                PAGES.firstOrNull { it.entry == spec.key }?.let(place::open)
            }
        }
    }
    // Controls lists its subpages, as in Settings; an app-wide row and a page of nothing else are not here
    val pages = if (GameSettingsStore.TABS[tab] == SettingsTab.CONTROLS) PAGES else emptyList()
    val paged = PagedRows(all, { it.row }, pages, shown.page, place.advanced, { page, own ->
        val line = pageLine(res, page) { key -> own.firstOrNull { it.key == key }?.let(::valueOf) }
        SettingSpec(page.entry, res.getString(page.label), pageHelp(res, page, line), "", line, SettingsTab.CONTROLS, SettingKind.ACTION, null, symbol = page.icon)
    }) { hidden ->
        val names = hidden.map { it.label }
        SettingSpec(SettingsPage.ADVANCED, res.getString(R.string.debug_advanced_label), advancedHelp(res, names), "", advancedLine(names), SettingsTab.CONTROLS, SettingKind.TOGGLE, false,
            symbol = Symbols.ADVANCED)
    }
    val rows = paged.shown
    // Focus on the Reset all pill (above the list): the panel then shows the game, not the row last focused
    var onBanner by remember { mutableStateOf(false) }
    val focused = rows.firstOrNull { it.row == focusedKey }.takeIf { !onBanner }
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
    // How many of the rows behind an entry or the advanced rows' switch are this game's own
    fun customInside(spec: SettingSpec): String? {
        val page = PAGES.firstOrNull { it.entry == spec.key }
        val count = customCount(custom, page?.keys ?: if (spec.key == SettingsPage.ADVANCED) paged.page?.advanced.orEmpty() else return null)
        return if (count == 0) null else res.getQuantityString(R.plurals.settings_page_custom_values, count, count)
    }
    val window = LocalWindowInfo.current
    val scroll = remember(shown) { ScrollState(0) }
    val navigation = key(shown, game) { rememberFocusedListNavigation(rows.map { it.row }) }
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val compact = stage.shape == StageShape.COMPACT
    val room = SettingsLayout.listRoom(compact) * k
    fun heading(key: String): RowHeading? = if (pages.isEmpty()) sectionHeading(res, key) else paged.page?.let { pageHeading(res, it, key) }
    val headed = firstOfSections(paged.list.map { it.row }, ::heading)
    val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = k, toEnds = true) { if (focusedKey in headed) SettingsLayout.headingRoom(compact) * k else 0f }
    fun changeTab(next: Int) {
        if (next == selected) return
        transfer.request()
        place.leave()
        landing = null
        selected = next
    }
    PageBack(place) {
        transfer.request()
        landing = place.close()
    }
    DisposableEffect(shell) {
        val handler: (Int) -> Unit = { dir ->
            changeTab(Math.floorMod(selected + dir, GameSettingsStore.TABS.size))
            feedback.play(Cue.MOVE)
        }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    // Once the device is known, not with everything learnt of it later: the decoders' trials answer after every change of a video mode
    val known = caps != null
    LaunchedEffect(shown, navigation, known) {
        if (!known || shown != SettingsView(selected, place.page)) return@LaunchedEffect
        val first = landing?.takeIf { key -> rows.any { it.row == key } } ?: rows.firstOrNull()?.row ?: return@LaunchedEffect
        landing = null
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
            (focusedKey?.takeIf { row -> rows.any { it.row == row } } ?: rows.firstOrNull()?.row)?.let { navigation.requester(it).requestFocus() }
        }
    }
    // X resets the focused custom row (set only then: otherwise X keeps its other meaning, the context menu)
    val focusedCustomKey = focused?.key?.takeIf { it in custom }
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
    // What the help says of a row: where its value comes from, its help and its benchmark note (the docked help measures every row's)
    fun rowHelp(spec: SettingSpec): GameRowHelp {
        if (spec.symbol != null) return GameRowHelp(spec, false, null, null, spec.description, null, false)
        val choices = caps?.choices(res, spec, values) ?: spec.choices
        return GameRowHelp(spec, spec.key in custom, profileValueLabel(res, spec, values[spec.key] ?: spec.default, choices),
            profileValueLabel(res, spec, profileValues[spec.key] ?: spec.default, choices),
            gameSettingDetails(res, spec, values, choices, budget, caps?.note(res, spec.key, values)) + if (spec.key == "seekbar_bitrate_kbps" && linkNote != null) "\n\n$linkNote" else "",
            SettingsHelp.gpuFit(res, spec.key, values, gpu), impact(spec.key, values) != null)
    }
    val focusedHelp = focused?.let(::rowHelp)
    val detail = focusedHelp?.detail
    val gpuFit = focusedHelp?.gpuFit
    val currentLabel = focusedHelp?.currentLabel
    val profileLabel = focusedHelp?.profileLabel
    // On a dual-screen device the second panel shows the focused option's description, large; the list then has the room of the panel (docs/DUAL_SCREEN.md)
    val helpTitle = focused?.label ?: res.getString(R.string.settings_game_panel_title)
    val helpBody = listOfNotNull(gpuFit?.text, detail?.takeIf { it.isNotBlank() } ?: res.getString(R.string.settings_game_only_this_game, screen.app.name))
        .joinToString("\n\n")
    val help = CompanionHelp(
        identity = focused?.row ?: "game",
        icon = focused?.icon ?: Symbols.TUNE,
        title = helpTitle,
        body = helpBody,
        short = helpShort(focused?.description, helpBody, helpTitle),
        value = currentLabel,
        source = gameSettingsSource(res, focused, focused?.key in custom, touch, currentLabel, profileLabel, tabCustom),
        impact = focused?.let { impact(it.key, values) },
        savedNote = true,
    )
    PublishCompanionHelp(help)
    val hideDescription = hidesDescription(companionShowsHelp(), help)
    // One header row on the banner (the name, the tabs and Reset all as a circle; SettingsHeader); compact: the list at full width under it
    // and the description as a dock under the list, or beside it where the dock leaves fewer than three whole rows
    val headTop = GameSettingsLayout.headTop(stage)
    val arrangement = GameSettingsLayout.arrangement(stage, hideDescription)
    val listTop = arrangement.listTop
    val listInnerTop = arrangement.listInnerTop
    val beside = arrangement.beside
    // The help dock takes the height of the list's longest help: the list ends over its laid-out top (GameSettingsLayout.Arrangement.listBox)
    val dockShown = remember { mutableIntStateOf(0) }
    // The header breathes (docs/DESIGN_SYSTEM.md, "Breathing row"): the tabs give way to a focused Reset all
    val resetBreath = remember { FocusBreath() }
    // Nothing to reset: dimmed and skipped. Up from the list's first row reaches it (FocusedListNavigation.exitUp: it stands out of the
    // list's beam); Down returns to the row last focused, not the nearest one
    val resetRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    navigation.exitUp = resetRequester
    val resetModifier = Modifier.breathingItem(FocusSpacing.PILL, breath = resetBreath)
        .alpha(if (custom.isEmpty()) .4f else 1f)
        .onFocusChanged { onBanner = it.hasFocus }
        .focusRequester(resetRequester)
        .focusProperties {
            canFocus = custom.isNotEmpty()
            down = navigation.downTarget(focusedKey)
        }
    val tabs = remember(res, tabCustom) { GameSettingsStore.TABS.mapIndexed { i, next -> HeaderTab(next.icon, next.label(res), tabCustom[i]) } }
    Box(Modifier.fillMaxSize()) {
        FocusTransferTarget(transfer, holds = { turn.leaving })
        GameBanner(art, heroImage ?: coverImage ?: boxImage, appearance.heroBlur)
        // The eyebrow and the game's name (it keeps at least TITLE_MIN where the tabs need the room), the tabs and Reset all, which is flush
        // with the content's right edge like the settings' search; the count of the game's custom settings is the accent badge on the circle
        HeaderScope { SettingsHeader(headTop, tabs, selected, ::changeTab, title = {
                SettingsTitle(place.page, dotJoin(res, screen.app.name, GameSettingsStore.TABS[selected].label(res))) { GameTitle(screen.pc.name, screen.app.name, Modifier) }
            },
            height = GameSettingsLayout.headHeight(stage), titleKeeps = if (place.page == null) GameSettingsLayout.TITLE_MIN else Float.MAX_VALUE, buttonBreath = resetBreath, list = navigation) {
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
        } }
        // The content under the header row turns with the tab and switches it with a horizontal swipe (L16, tabSwipe)
        Box(Modifier.fillMaxSize().padding(top = listTop.px).tabSwipe(turn)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, LocalEntranceStagger provides rememberEntranceStagger(shown to game), LocalRowValueUnder provides beside) {
                key(shown, game) {
                    // One ring glides between the rows; the host carries the list's size and viewport (room at the sides for the plate's glow, edges
                    // that fade while rows continue behind them), so the ring fades with the rows
                    SettingRowList(arrangement.listBox(dockShown).fillMaxHeight().settingListViewport(stage, scroll, SettingsLayout.listFade(compact))) {
                        Column(
                            modifier = Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                                .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = listInnerTop.px, bottom = 140.px),
                            verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
                            val laidOut = com.limelight.shell.ui.stagedRows(shown, paged.list.size) { rows.indexOfFirst { it.row == landing } }
                            // The global settings' section headings, over the first row of each section
                            SettingsRows(paged, { it.row }, { spec -> heading(spec.row) },
                                place.advanced, laidOut, { focusedKey }) { spec, at ->
                                val choices = choicesOf(spec)
                                val value = valueOf(spec)
                                val isCustom = spec.key in custom
                                val hint = bitrateHint.takeIf { spec.key == "seekbar_bitrate_kbps" }
                                val profileLine = res.getString(R.string.settings_game_profile_line, profileValueLabel(res, spec, profileValues[spec.key] ?: spec.default, choices))
                                val enabled = caps != null && stream.enabled(spec, caps, gpu)
                                // A custom row resets from START: a choice's list of values ends with the reset, a slider's menu opens its popup
                                // or resets, another row's menu resets; X resets it directly
                                val adjust = rowPopupFor(spec.label, value).takeIf { value is RowValue.Slider && enabled && picker != null }
                                    ?.let { popup -> listOf(MenuItem(Symbols.TUNE, res.getString(R.string.shell_hint_adjust)) { picker?.invoke(popup) }) }.orEmpty()
                                val menu = if (isCustom) ContextMenu(spec.label, adjust + MenuItem(Symbols.RESET, res.getString(R.string.settings_game_reset_menu)) { resetRow(spec.key) }) else null
                                SettingRow(spec.icon, spec.label, value, at.focusedListRow(navigation, spec.row),
                                    // Compact: the dock under the list says where the focused value comes from, so a plain row keeps only the hint
                                    description = (if (compact) hint else dotJoin(res, res.getString(R.string.settings_game_from_profile), hint)).takeIf { !isCustom && spec.symbol == null },
                                    override = if (isCustom) RowOverride(dotJoin(res, profileLine, hint), touch) { resetRow(spec.key) } else null,
                                    enabled = enabled, contextMenu = menu,
                                    impact = impact(spec.key, values), beta = isBetaSetting(spec.key),
                                    subtitle = if (spec.symbol != null) spec.section.ifEmpty { null } else settingSubtitle(res, spec.key),
                                    custom = customInside(spec), status = SettingsHelp.gpuFit(res, spec.key, values, gpu)?.takeIf { SettingsHelp.showsGpuFitDot(spec.key) }?.state?.tone(),
                                    onFocused = { focusedKey = spec.row },
                                    popupReset = if (isCustom) ({ resetRow(spec.key) }) else null)
                            }
                        }
                    }
                }
            }
            if (!hideDescription) GameSettingsPanel(
                arrangement.panel(this, stage, dockShown),
                game = screen.app.name, focused = focused, isCustom = focused?.key in custom, touch = touch,
                currentLabel = currentLabel, profileLabel = profileLabel,
                detail = detail, tabCustom = tabCustom,
                showImpactLegend = focusedHelp?.legend == true, gpuFit = gpuFit,
                dock = compact && !beside,
                dockRows = if (arrangement.docked) paged.whole.map(::rowHelp) else emptyList(),
            )
        }
    }
}

/** A game is a PC's. */
private val PAGES = ControlsPages.on(com.limelight.shell.side.PlatformSide.PC)

/**
 * Where the per-game screen puts its banner, header row, list and panel (stage px; docs/GUI.md). The header row ([SettingsHeader]: the
 * title block, the tabs and Reset all) starts at the settings family's top ([SettingsLayout.top]: the content area under the status bar);
 * the list and the panel keep their distances under it, which are the global settings' ([SettingsLayout.listTop]).
 */
internal object GameSettingsLayout {
    /** The title block: the eyebrow (Figtree at its own line, 1.2 em: figtree.ttf hhea), [TITLE_GAP] and the game's name (Unbounded). */
    const val EYEBROW_SIZE = 16f
    const val EYEBROW_LINE = 1.2f
    const val TITLE_GAP = 4f
    const val NAME_SIZE = SettingsHeaderLayout.TITLE_SIZE
    const val NAME_LINE = 1.35f

    /** The title block's height: the eyebrow's line, the gap and the name's line, both texts as large as they are drawn ([StageMetrics.textPx]). */
    fun titleHeight(stage: StageMetrics): Float = stage.textPx(EYEBROW_SIZE) * EYEBROW_LINE + stage.textPx(NAME_SIZE) * NAME_LINE + TITLE_GAP

    /**
     * From the header row's bottom to the list's top edge, and the list's padding over its first row: its first row 44 px under the row
     * (compact 20), as in the global settings.
     */
    const val HEAD_TO_LIST = 14f
    const val LIST_INNER_TOP = 30f
    const val COMPACT_LIST_INNER_TOP = 20f

    /** Between the list's right edge and the wide panel: the list is 1080 wide on the 1920 stage, and narrower as the panel grows ([SettingsFit.widePanel]). */
    const val WIDE_GAP = 38f

    /** The 520 px panel's top under the list's: level with the list's first row less the 14 px the global settings' list keeps over it. */
    const val PANEL_BELOW_LIST = LIST_INNER_TOP - 14f

    /** The banner reaches this far under the header row (its art fades out under the list's top); compact: a shorter banner. */
    const val BANNER_BELOW_HEAD = 84f
    const val COMPACT_BANNER_BELOW_HEAD = 8f

    /** The header's top: the settings family's ([SettingsLayout.top]). */
    fun headTop(stage: StageMetrics): Float = SettingsLayout.top(stage)

    /** The header row's height: the tab row's, or the title block's where that is taller. */
    fun headHeight(stage: StageMetrics): Float = maxOf(SettingsLayout.TABS_HEIGHT, titleHeight(stage))

    /** The list's top edge, under the header row. */
    fun listTop(stage: StageMetrics): Float = headTop(stage) + headHeight(stage) + if (stage.shape == StageShape.COMPACT) 0f else HEAD_TO_LIST

    /** The 520 px panel's top on the taller shapes. */
    fun panelTop(stage: StageMetrics): Float = listTop(stage) + PANEL_BELOW_LIST

    /** The banner's height: it holds the header row. */
    fun bannerHeight(stage: StageMetrics): Float =
        headTop(stage) + headHeight(stage) + if (stage.shape == StageShape.COMPACT) COMPACT_BANNER_BELOW_HEAD else BANNER_BELOW_HEAD

    /** The game's name keeps at least this much of the header row where the tabs need the room; the tabs scroll in the rest. */
    const val TITLE_MIN = 240f

    /**
     * Where the list and the description stand on [stage] (the screen and its debug preview share it, so the preview never draws another
     * layout): wide, the list with its rows' text at the content's margin and the panel; compact, the list at the content's full width over the help dock, or
     * beside the help panel where the dock leaves fewer than three whole rows ([SettingsFit]); [hideDescription]: a companion screen shows
     * the help, the list takes its room.
     */
    fun arrangement(stage: StageMetrics, hideDescription: Boolean): Arrangement {
        val compact = stage.shape == StageShape.COMPACT
        val margin = SettingsLayout.margin(stage)
        val listTop = listTop(stage)
        val listInnerTop = if (compact) COMPACT_LIST_INNER_TOP else LIST_INNER_TOP
        val listX = margin - 18f
        val beside = compact && !hideDescription && SettingsFit.variant(stage, listTop + listInnerTop) == SettingsFit.Variant.BESIDE
        val panelWidth = SettingsFit.panelWidth(stage)
        val listWidth = when {
            beside -> stage.stageWidth - margin - panelWidth - SettingsFit.PANEL_GAP - listX
            compact -> stage.stageWidth - 2 * (margin - 18f)
            hideDescription -> stage.stageWidth - 2 * listX
            else -> stage.stageWidth - listX - WIDE_GAP - SettingsFit.widePanel(stage) - margin
        }
        val bottom = SettingsLayout.bottom(stage)
        val docked = compact && !hideDescription && !beside
        // The dock's height at most: it is as tall as the list's longest help needs (HelpDock)
        val dockHeight = HelpDockLayout.height(stage.stageHeight, listTop + listInnerTop, bottom, SettingsLayout.tallRow(stage))
        val listBottom = if (docked) bottom + dockHeight + HelpDockLayout.LIST_GAP else bottom
        return Arrangement(compact, beside, docked, margin, listTop, listInnerTop, listX, listWidth, listBottom, panelWidth, dockHeight, bottom)
    }

    /** [arrangement]'s result, stage px; [listBottom] over a [docked] help is the room under the list while the dock has its full height. */
    class Arrangement(
        val compact: Boolean, val beside: Boolean, val docked: Boolean, val margin: Float, val listTop: Float, val listInnerTop: Float, val listX: Float,
        val listWidth: Float, val listBottom: Float, val panelWidth: Float, val dockHeight: Float, val bottom: Float,
    ) {
        /**
         * The list's box: [listX] from the left and [listWidth] wide, ending [listBottom] over the screen's bottom; over the help dock,
         * [HelpDockLayout.LIST_GAP] over the dock's laid-out top instead ([dockShown], window px, 0 before the dock is laid out), so the list takes
         * the room the dock does not need where the list's helps are short (L15). Read while laying out: the list follows the dock without
         * recomposing.
         */
        @Composable
        fun listBox(dockShown: IntState): Modifier {
            if (!docked) return Modifier.padding(start = listX.px, bottom = listBottom.px).width(listWidth.px)
            val under = (bottom + HelpDockLayout.LIST_GAP).px
            val full = dockHeight.px
            return Modifier.padding(start = listX.px).width(listWidth.px).layout { measurable, constraints ->
                val dock = dockShown.intValue
                val cut = under.roundToPx() + if (dock > 0) dock else full.roundToPx()
                val height = (constraints.maxHeight - cut).coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minHeight = minOf(constraints.minHeight, height), maxHeight = height))
                layout(placeable.width, placeable.height + cut) { placeable.place(0, 0) }
            }
        }

        /** The description's place in the screen's box: beside the list, the dock under it (its height reported to [dockShown]), or the wide panel. */
        @Composable
        fun panel(scope: BoxScope, stage: StageMetrics, dockShown: MutableIntState): Modifier = with(scope) {
            when {
                beside -> Modifier.align(Alignment.TopEnd).padding(end = margin.px, bottom = bottom.px).width(panelWidth.px).fillMaxHeight()
                compact -> Modifier.align(Alignment.BottomCenter).padding(start = margin.px, end = margin.px, bottom = bottom.px)
                    .onSizeChanged { dockShown.intValue = it.height }.fillMaxWidth().heightIn(max = dockHeight.px)
                else -> Modifier.align(Alignment.TopEnd).padding(top = (panelTop(stage) - listTop).px, end = margin.px, bottom = bottom.px)
                    .width(SettingsFit.widePanel(stage).px).fillMaxHeight()
            }
        }
    }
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

/** The eyebrow ("Game settings · the PC") over the game's name, each on one line: the per-game header row's title ([SettingsHeader]). */
@Composable
internal fun GameTitle(pc: String, game: String, modifier: Modifier) {
    EyebrowTitle(stringResource(R.string.settings_game_eyebrow, pc), game, modifier)
}

/**
 * A header row's title of two lines: a small [eyebrow] over the [name] (one game's settings, a subpage of a tab). A long name scrolls in the
 * room it gets; [whole]: it is short, keeps its width and the eyebrow never asks for more than that or [GameSettingsLayout.TITLE_MIN].
 */
@Composable
internal fun EyebrowTitle(eyebrow: String, name: String, modifier: Modifier = Modifier, whole: Boolean = false) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    // The prototype's text shadows (0 2 10 and 0 4 24) keep the text legible on a bright hero
    val shadow = if (colors.dark) com.limelight.shell.ui.textShadow(.5f, 3f, 12f, k) else null
    val least = GameSettingsLayout.TITLE_MIN.px
    val gap = GameSettingsLayout.TITLE_GAP.px
    Layout(modifier = modifier, content = {
        BasicText(eyebrow.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = colors.accent2Text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = GameSettingsLayout.EYEBROW_SIZE.tpx, letterSpacing = .06.em, shadow = shadow))
        val style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = GameSettingsLayout.NAME_SIZE.tpx,
            lineHeight = GameSettingsLayout.NAME_LINE.em, shadow = shadow)
        if (whole) BasicText(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style) else MarqueeText(name, style = style)
    }) { (overM, nameM), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val under = nameM.measure(loose)
        val most = if (whole) maxOf(under.width, least.roundToPx()).coerceAtMost(loose.maxWidth) else loose.maxWidth
        val over = overM.measure(loose.copy(maxWidth = most))
        val overWidth = over.width.coerceAtMost(most)
        layout(maxOf(overWidth, under.width), over.height + gap.roundToPx() + under.height) {
            over.place(0, 0)
            under.place(0, over.height + gap.roundToPx())
        }
    }
}

/** What the per-game help says of one row: where its value comes from, its help, its benchmark note and whether its chips' legend shows. */
internal class GameRowHelp(
    val spec: SettingSpec, val isCustom: Boolean, val currentLabel: String?, val profileLabel: String?, val detail: String?,
    val gpuFit: com.limelight.shell.settings.GpuFitNote?, val legend: Boolean,
)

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
    /** Every row's help: the dock takes the height of the longest ([HelpDock]). */
    dockRows: List<GameRowHelp> = emptyList(),
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val compact = LocalStage.current.shape == StageShape.COMPACT
    val source: @Composable () -> Unit = {
        SourceBox(gameSettingsSource(res, focused, isCustom, touch, currentLabel, profileLabel, tabCustom))
    }
    val help: @Composable () -> Unit = {
        BasicText(detail?.takeIf { it.isNotBlank() } ?: stringResource(R.string.settings_game_only_this_game, game),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx, lineHeight = 1.45.em))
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
        val shown = focused?.let { GameRowHelp(it, isCustom, currentLabel, profileLabel, detail, gpuFit, showImpactLegend) }
        val panelTitle = stringResource(R.string.settings_game_panel_title)
        val onlyThisGame = stringResource(R.string.settings_game_only_this_game, game)
        HelpDock(modifier, dockRows, shown, { h -> DockEntry(h?.spec?.icon ?: Symbols.TUNE, h?.spec?.label ?: panelTitle, h?.spec?.key to h?.detail, h?.legend == true) },
            footer = savedNote) { h ->
            SourceBox(gameSettingsSource(res, h?.spec, h?.isCustom == true, touch, h?.currentLabel, h?.profileLabel, tabCustom))
            h?.gpuFit?.let { GpuFitHelp(it) }
            BasicText(h?.detail?.takeIf { it.isNotBlank() } ?: onlyThisGame,
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.45.em))
        }
        return
    }
    SettingsHelpPanel(modifier, focused?.icon ?: Symbols.TUNE, focused?.key to detail, focused?.label ?: stringResource(R.string.settings_game_panel_title), gpuFit,
        source = { source() },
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
        focused == null || focused.symbol != null -> helpSource(total > 0, if (total > 0) Symbols.TUNE else Symbols.CHECK_CIRCLE, customSettingsLabel(res, total),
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
            Symbol(icon, 22.tpx, if (custom) colors.accent3Text else colors.text2, filled = true)
            BasicText(buildAnnotatedString {
                withStyle(SpanStyle(color = if (custom) colors.accent3Text else colors.text2, fontWeight = FontWeight.Bold)) { append(title) }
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
            Symbol(icon, 24.tpx, if (custom) colors.accent3Text else colors.text2, filled = true)
            BasicText(title, style = TextStyle(color = if (custom) colors.accent3Text else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 20.tpx))
        }
        BasicText(body, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx, lineHeight = 1.3.em))
    }
}

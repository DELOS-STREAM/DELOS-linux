package com.limelight.shell.ps

import com.limelight.shell.screens.tone
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.limelight.shell.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.binding.video.AmbientSettings
import com.limelight.ps.PsPrefs
import com.limelight.ps.PsRoutes
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.companion.CompanionHelp
import com.limelight.shell.companion.PublishCompanionHelp
import com.limelight.shell.companion.settingValue
import com.limelight.shell.companion.companionShowsHelp
import com.limelight.shell.companion.helpShort
import com.limelight.shell.companion.hidesDescription
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.screens.HelpDock
import com.limelight.shell.screens.SectionHeading
import com.limelight.shell.screens.HelpDockLayout
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.screens.SettingsFit
import com.limelight.shell.screens.HeaderTab
import com.limelight.shell.screens.HeaderTitle
import com.limelight.shell.screens.SearchCircle
import com.limelight.shell.screens.SettingsHeader
import com.limelight.shell.screens.SettingsSearch
import com.limelight.shell.screens.SettingsSearchEntry
import com.limelight.shell.screens.rememberTabTurn
import com.limelight.shell.screens.tabSwipe
import com.limelight.shell.screens.settingSearchTerms
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.*
import com.limelight.shell.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * The PlayStation settings search's entries: every row of every shown tab in [rowsByTab], found by its summary, help details and the
 * catalog's search [terms] (a PlayStation-only row has none); a result calls [open] with its own tab and row.
 */
internal fun psSearchEntries(
    rowsByTab: Map<PsSettingsTab, List<PsRow>>, text: (Int) -> String, terms: (String) -> String?, open: (PsSettingsTab, String) -> Unit,
): List<SettingsSearchEntry> = rowsByTab.flatMap { (tab, rows) ->
    rows.map { row ->
        SettingsSearchEntry(row.key, row.icon, row.label, text(tab.label), text(tab.section(row.key)),
            "${row.summary} ${row.detail} ${terms(row.key).orEmpty()}") { open(tab, row.key) }
    }
}

/** The help a row shows ([note], the console's, where it has none of its own; null: nothing focused). */
internal fun psHelpDetail(row: PsRow?, note: String): String = row?.detail?.takeIf { it.isNotBlank() } ?: note

/**
 * What the compact help dock shows of [row] (null: nothing focused, the tab's icon and [tabTitle] over [note]): its icon, its name, what
 * restarts its help's scroll and whether the chips' legend shows. The dock measures every row's for its one height ([HelpDock]).
 */
internal fun psHelpDockEntry(row: PsRow?, tabIcon: String, tabTitle: String, note: String): com.limelight.shell.screens.DockEntry =
    if (row == null) com.limelight.shell.screens.DockEntry(tabIcon, tabTitle, null to note, false)
    else com.limelight.shell.screens.DockEntry(row.icon, row.label, row.key to psHelpDetail(row, note), row.impact != null)

/** One row of the screen: a classic setting from the catalog or a PlayStation-only one. */
internal class PsRow(
    val key: String,
    val icon: String,
    val label: String,
    val summary: String,
    val detail: String,
    val value: RowValue,
    val enabled: Boolean = true,
    val impact: SettingImpact? = null,
    /** DELOS Pearl's and DELOS Tide's rows: the background benchmark's result (the row's dot and its help's badge). */
    val gpuFit: com.limelight.shell.settings.GpuFitNote? = null,
)

/**
 * The PlayStation settings (issue #25) of a PS5 ([ps5]) or a PS4 (#180): every setting of a PlayStation stream, apart from the PC
 * settings, in the model's own file ([PsPrefs.FILE], [PsPrefs.FILE_PS4]); a PS4's do not show what it cannot stream ([PsPrefs.PS5_ONLY]). The layout is the settings screen's: the title, the L1 / R1 tab row, the list with the gliding plate and the
 * description panel (a dock on a compact stage; the companion window shows it on a dual-screen device). Every change is saved at once.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PsSettingsScreen(
    profiles: ProfileStore, appearance: Appearance, updateAppearance: ((Appearance) -> Appearance) -> Unit, ps5: Boolean,
    startTab: String? = null, startRow: String? = null,
    /** The settings search on this console's rows (Screen.PsSettingsSearch), as the PC settings' search. */
    search: Boolean = false,
) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val res = textResources()
    profiles.catalog.refresh(res)
    val feedback = LocalFeedback.current
    val activity = LocalActivity.current
    val prefs = remember(ps5) { PsPrefs.prefs(context, ps5) }
    val stream = remember(prefs) { StreamSettingsStore(profiles.catalog) { prefs } }
    val controllerSettings = remember { StreamSettingsStore(profiles.catalog) { ProfileStore.currentSettings(context) } }
    DisposableEffect(controllerSettings) { onDispose { controllerSettings.close() } }
    val controllerValues by controllerSettings.values.collectAsStateWithLifecycle()
    DisposableEffect(stream) { onDispose { stream.close() } }
    val consoleValues by stream.values.collectAsStateWithLifecycle()
    val values = consoleValues + ("controller_rumble_intensity" to (controllerValues["controller_rumble_intensity"] ?: 100))
    var caps by remember(activity) { mutableStateOf(SettingsCapabilities.last) }
    LaunchedEffect(activity) {
        if (activity != null) caps = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) }
    }
    var tabIndex by rememberSaveable { mutableIntStateOf(PsSettingsTab.visible(emptySet()).indexOfFirst { it.name == startTab }.coerceAtLeast(0)) }
    // A device that hides every row of a tab (Ambient mode on DELOS for Linux and Edge blur on a TV) does not show the tab
    val tv = remember(context) { com.limelight.shell.ui.isTvDevice(context) }
    val shownTabs = remember(caps, tv) { PsSettingsTab.visible(caps?.hidden.orEmpty() + if (tv) setOf(EDGE_BLUR_KEY) else emptySet()) }
    // The header, L1 / R1 and taps follow the selected tab at once; the content, its focus and its help the one it shows, which turns
    // to the selected one (TabTurn)
    val selected = shownTabs[tabIndex.coerceIn(0, shownTabs.lastIndex)]
    val turn = rememberTabTurn(selected, { shownTabs.indexOf(it) }, shownTabs.size)
    val tab = turn.shown
    val rowsOf: @Composable (PsSettingsTab) -> List<PsRow> = { shown ->
        val consoleRows = psRows(shown, profiles.catalog, stream, controllerSettings, values, caps, prefs, ps5)
        // Edge blur: the profile's one value, the same as the PC settings' Appearance row (a TV always draws the plain fade: no row)
        if (shown != PsSettingsTab.APPEARANCE || tv) consoleRows else {
            val description = res.getString(R.string.settings_native_edge_blur_description)
            val value = com.limelight.shell.screens.edgeBlurValue(res, appearance, updateAppearance)
            (consoleRows + PsRow(EDGE_BLUR_KEY, com.limelight.shell.ui.Symbols.BLUR_ON, res.getString(R.string.settings_native_edge_blur_title),
                description, com.limelight.shell.screens.NativeSettingsHelp.details(description, value, ""), value)).sortedBy { shown.order(it.key) }
        }
    }
    if (search) {
        val rowsByTab = shownTabs.associateWith { shown -> key(shown) { rowsOf(shown) } }
        var found by remember { mutableStateOf<String?>(null) }
        rowsByTab.values.firstNotNullOfOrNull { rows -> rows.firstOrNull { it.key == found } }?.let { row ->
            PublishCompanionHelp(CompanionHelp(row.key, row.icon, row.label, row.detail, short = helpShort(row.summary, row.detail, row.label), playStation = true,
                unavailable = !row.enabled, value = settingValue(res, row.value), impact = row.impact))
        }
        SettingsSearch(psSearchEntries(rowsByTab, { res.getString(it) },
            { key -> profiles.catalog.all.firstOrNull { it.key == key }?.let { settingSearchTerms(res, it) } }) { shown, row ->
            shell.navigate(Screen.PsSettings(ps5, startTab = shown.name, startRow = row))
        }, onFocused = { found = it })
        return
    }
    val rows = rowsOf(tab)
    // Back from a screen opened here (internet play's sign-in): its tab and row again
    var landing by remember { mutableStateOf(startRow) }
    var focusedKey by remember(tab) { mutableStateOf<String?>(null) }
    val focused = rows.firstOrNull { it.key == focusedKey }
    val transfer = rememberFocusTransfer()
    val window = LocalWindowInfo.current
    val scroll = remember(tab) { ScrollState(0) }
    val navigation = key(tab) { rememberFocusedListNavigation(rows.map { it.key }) }
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val compact = stage.shape == StageShape.COMPACT
    val room = SettingsLayout.listRoom(compact) * k
    val bringIntoView = rememberMarginBringIntoView(scroll, before = room, after = room, stagePx = k, toEnds = true)
    fun changeTab(next: Int) {
        if (next == tabIndex) return
        transfer.request()
        tabIndex = next
    }
    DisposableEffect(shell, tabIndex, shownTabs) {
        val handler: (Int) -> Unit = { dir ->
            changeTab(Math.floorMod(tabIndex + dir, shownTabs.size))
            feedback.play(Cue.TAB)
        }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    LaunchedEffect(tab, navigation, caps) {
        if (caps == null) return@LaunchedEffect
        val first = landing?.takeIf { key -> rows.any { it.key == key } } ?: rows.firstOrNull()?.key ?: return@LaunchedEffect
        landing = null
        snapshotFlow { window.isWindowFocused }.first { it }
        withFrameNanos { }
        withFrameNanos { }
        feedback.silenceNextFocus()
        navigation.requester(first).requestFocus()
    }
    val helpTitle = focused?.label ?: res.getString(tab.label)
    val helpBody = focused?.detail?.takeIf { it.isNotBlank() } ?: res.getString(R.string.ps_settings_note)
    val help = CompanionHelp(
        identity = focused?.key ?: "ps:${tab.name}",
        icon = focused?.icon ?: tab.icon,
        title = helpTitle,
        body = helpBody,
        short = helpShort(focused?.summary, helpBody, helpTitle),
        playStation = true,
        unavailable = focused?.enabled == false,
        value = settingValue(res, focused?.value),
        impact = focused?.impact,
        savedNote = true,
    )
    PublishCompanionHelp(help)
    val hideDescription = hidesDescription(companionShowsHelp(), help)
    val margin = SettingsLayout.margin(stage)
    val bottom = SettingsLayout.bottom(stage)
    val listTop = SettingsLayout.listTop(stage)
    val tabs = shownTabs.map { HeaderTab(it.icon, res.getString(it.label)) }
    // Search, as in the PC settings: X or the circle opens it on this console's rows; a result opens its tab and row here
    val focusedForSearch by rememberUpdatedState(focusedKey)
    DisposableEffect(shell, selected) {
        val handler: () -> Unit = {
            feedback.play(Cue.OPEN)
            shell.navigate(com.limelight.shell.Screen.PsSettingsSearch(ps5, selected.name, focusedForSearch))
        }
        shell.onSettingsSearch = handler
        onDispose { if (shell.onSettingsSearch === handler) shell.onSettingsSearch = null }
    }
    val list: @Composable (Modifier) -> Unit = { listModifier ->
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, LocalEntranceStagger provides rememberEntranceStagger(tab)) {
            key(tab) {
                // One ring glides between the rows; the host carries the list's viewport, so the ring fades with the rows
                SettingRowList(listModifier.settingListViewport(stage, scroll, SettingsLayout.listFade(compact))) {
                    Column(Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(scroll).verticalScroll(scroll)
                        .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = 14.px, bottom = 140.px),
                        verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
                        var previousSection: Int? = null
                        val laidOut = com.limelight.shell.ui.stagedRows(tab, rows.size, rows.indexOfFirst { it.key == landing })
                        rows.take(laidOut).forEach { row ->
                            val section = tab.section(row.key)
                            if (section != previousSection) {
                                key("section-$section") { SectionHeading(res.getString(section)) }
                                previousSection = section
                            }
                            key(row.key) {
                                SettingRow(row.icon, row.label, row.value, Modifier.focusedListRow(navigation, row.key),
                                    enabled = row.enabled, impact = row.impact, beta = isBetaSetting(row.key),
                                    danger = row.key == com.limelight.shell.settings.IGNORE_LIMITS_KEY,
                                    subtitle = settingSubtitle(res, row.key), status = row.gpuFit?.takeIf { SettingsHelp.showsGpuFitDot(row.key) }?.state?.tone(), onFocused = { focusedKey = row.key })
                            }
                        }
                    }
                }
            }
        }
    }
    val searchBreath = remember { com.limelight.shell.ui.FocusBreath() }
    Box(Modifier.fillMaxSize()) {
        FocusTransferTarget(transfer, holds = { turn.leaving })
        // "Settings", as on PC (#179): the status bar's badge says which ones
        SettingsHeader(SettingsLayout.top(stage), tabs, tabIndex.coerceIn(0, shownTabs.lastIndex), ::changeTab,
            title = { HeaderTitle(stringResource(R.string.settings_screen_title)) }, buttonBreath = searchBreath, list = navigation) {
            SearchCircle(searchBreath, navigation, { focusedKey }) { shell.onSettingsSearch?.invoke() }
        }
        if (compact) {
            // The list at full width and the description as a dock under it; where the dock leaves fewer than three whole rows the description
            // stands beside the list instead, the rows on two lines (SettingsFit)
            if (!hideDescription && SettingsFit.variant(stage, listTop + 14f) == SettingsFit.Variant.BESIDE) {
                Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px).tabSwipe(turn),
                    horizontalArrangement = Arrangement.spacedBy(SettingsFit.PANEL_GAP.px)) {
                    CompositionLocalProvider(LocalRowValueUnder provides true) { list(Modifier.weight(1f)) }
                    PsSettingsPanel(tab, focused, Modifier.width(SettingsFit.panelWidth(stage).px).fillMaxHeight(), AmbientSettings.read(values), appearance.reducedMotion, dock = false)
                }
            } else Column(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px).tabSwipe(turn),
                verticalArrangement = Arrangement.spacedBy(HelpDockLayout.LIST_GAP.px)) {
                list(Modifier.weight(1f).fillMaxWidth())
                if (!hideDescription) {
                    val dockHeight = HelpDockLayout.height(stage.stageHeight, listTop + 14f, bottom, SettingsLayout.tallRow(stage))
                    PsSettingsPanel(tab, focused, Modifier.fillMaxWidth().heightIn(max = dockHeight.px), AmbientSettings.read(values), appearance.reducedMotion, dock = true, rows = rows)
                }
            }
        } else {
            Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px).tabSwipe(turn),
                horizontalArrangement = Arrangement.spacedBy(56.px)) {
                list(Modifier.weight(1f))
                if (!hideDescription) PsSettingsPanel(tab, focused, Modifier.width(com.limelight.shell.screens.SettingsFit.widePanel(stage).px).fillMaxHeight(), AmbientSettings.read(values), appearance.reducedMotion, dock = false)
            }
        }
    }
}

/** The rows of [tab]: its classic settings (choices narrowed to what the console streams), then its own; device-hidden ones left out. */
@Composable
private fun psRows(
    tab: PsSettingsTab, catalog: SettingsCatalog, stream: StreamSettingsStore, controllerSettings: StreamSettingsStore,
    values: Map<String, *>, caps: SettingsCapabilities?,
    prefs: SharedPreferences,
    ps5: Boolean,
): List<PsRow> {
    val res = textResources()
    val auto = values[PsPrefs.AUTO_BITRATE] as? Boolean ?: true
    val unlocked = values[PsPrefs.UNLOCK_BITRATE] as? Boolean ?: false
    val maxBitrate = PsSettingsLogic.maxBitrate(unlocked)
    val height = (values["list_resolution"] as? String)?.substringAfter('x')?.toIntOrNull() ?: 1080
    val budget = com.limelight.shell.screens.rememberFrameBudget()
    val gpu = com.limelight.shell.screens.rememberGpuFit(values)
    // A Pearl or Tide that is on but too slow for these settings is turned off (owner, 2026-12-14)
    androidx.compose.runtime.LaunchedEffect(gpu) { gpu?.let { stream.turnOffWhatDoesNotFit(it) } }
    // A Kishi V3 Pro XL plays the console's DualSense haptics as Sensa HD frames: the Rumble feel row is left out
    val context = com.limelight.shell.platform.LocalContext.current
    val sensa = remember(context) { sensaPadConnected(context) }
    val classic = tab.classic.mapNotNull { key -> catalog.all.firstOrNull { it.key == key } }
        .filter { it.key !in (caps?.hidden ?: emptySet()) && (ps5 || it.key !in PsPrefs.PS5_ONLY) && PsSettingsTab.shows(it.key, sensa) &&
            com.limelight.shell.settings.rowShownFor(it.key, values) }
        .flatMap { pcSpec ->
            // The catalog's help speaks of the PC; the console's own wording replaces it where it matters
            val spec = PsSettingsLogic.help[pcSpec.key]?.let { pcSpec.copy(description = res.getString(it)) } ?: pcSpec
            val current = values[spec.key] ?: spec.default
            val writer = if (spec.key == "controller_rumble_intensity") controllerSettings else stream
            // A console streams its own 16:9 sizes whatever this screen's shape: the resolution row does not take the device's sizes
            // (on a 16:10 Steam Deck they hold no 1920 x 1080, which then showed as unavailable)
            val device = if (spec.kind == SettingKind.CHOICE && spec.key != "list_resolution") caps?.choices(res, spec, values) ?: spec.choices else spec.choices
            val choices = PsSettingsLogic.allowed[spec.key]?.let { allowed -> device.filter { it.value in allowed } } ?: device
            val bitrate = spec.key == BITRATE_KEY
            val value = when (spec.kind) {
                SettingKind.TOGGLE -> RowValue.Toggle(current as? Boolean ?: false) { stream.write(spec, it) }
                SettingKind.CHOICE -> RowValue.Choice(spec.choiceLabel(res, current, choices), { dir ->
                    nextSettingChoice(current, choices, dir)?.let { stream.write(spec, it.value) }
                }, options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current },
                    onPick = { i -> choices.getOrNull(i)?.let { stream.write(spec, it.value) } })
                // The bitrate within what the console streams (PsPrefs.maxBitrateKbps), coloured by what this size is sure to get
                SettingKind.SLIDER -> if (bitrate) RowValue.Slider(PsSettingsLogic.bitrate(current, unlocked),
                    PsPrefs.MIN_BITRATE_KBPS, maxBitrate,
                    spec.step, spec.unit, spec.divisor, zones = listOf(
                        SliderZone(PsPrefs.idealBitrateKbps(height), OnlineGreen),
                        SliderZone(PsPrefs.autoCeilingKbps(height), WarnOrange),
                        SliderZone(PsPrefs.UNLOCKED_MAX_BITRATE_KBPS, LowRed),
                    )) { stream.write(spec, it) }
                    else RowValue.Slider((current as? Number)?.toInt() ?: spec.min, spec.min, spec.max, spec.step, spec.unit, spec.divisor) { writer.write(spec, it) }
                else -> RowValue.Info(current?.toString().orEmpty())
            }
            // The bitrate's help is its zones (the PC text points at the stream menu's bitrate, which a console stream lacks)
            val row = PsRow(spec.key, spec.icon, spec.label, spec.description,
                if (bitrate) res.getString(R.string.ps_settings_bitrate_zones) else PsSettingsLogic.details(res, spec, values, choices, budget), value,
                enabled = caps != null && stream.enabled(spec, caps, gpu) && !(bitrate && auto), impact = impact(spec.key, values),
                gpuFit = SettingsHelp.gpuFit(res, spec.key, values, gpu))
            // Automatic bitrate sits right above the bitrate it replaces, the unlock and the metered bitrate below it
            if (bitrate) listOf(autoBitrateRow(res, auto, prefs), row, unlockBitrateRow(res, unlocked, !auto, prefs),
                meteredBitrateRow(res, spec, values, prefs), meteredAutoBitrateRow(res, values, prefs)) else listOf(row)
        }
    // A console row the device has no use for is hidden as the classic ones (PlayStation sound on device without USB host)
    val own = psOnlyRows(tab, values, prefs, ps5).filter { it.key !in (caps?.hidden ?: emptySet()) }
    return (classic + own).sortedBy { tab.order(it.key) }
}

/**
 * The most a stream asks for on a metered network (PsPrefs.METERED_BITRATE), as the PC streams' bitrate on metered networks; in the
 * bitrate's units ([spec]).
 */
private fun meteredBitrateRow(res: com.limelight.shell.platform.ShellText, spec: SettingSpec, values: Map<String, *>, prefs: SharedPreferences): PsRow {
    val text = res.getString(R.string.ps_settings_metered_bitrate_description)
    val value = PsSettingsLogic.meteredBitrate(values[PsPrefs.METERED_BITRATE])
    return PsRow(PsPrefs.METERED_BITRATE, Symbols.METERED_NETWORK, res.getString(R.string.title_seekbar_metered_bitrate), text, text,
        RowValue.Slider(value, PsPrefs.MIN_BITRATE_KBPS, PsPrefs.MAX_BITRATE_KBPS, PsPrefs.METERED_BITRATE_STEP_KBPS, spec.unit, spec.divisor) {
            prefs.edit().putInt(PsPrefs.METERED_BITRATE, it).apply()
        })
}

/** Automatic bitrate on a metered network (PsPrefs.METERED_AUTO_BITRATE), apart from the home choice; capped by the row above. */
private fun meteredAutoBitrateRow(res: com.limelight.shell.platform.ShellText, values: Map<String, *>, prefs: SharedPreferences): PsRow {
    val text = res.getString(R.string.ps_settings_metered_auto_bitrate_description)
    return PsRow(PsPrefs.METERED_AUTO_BITRATE, Symbols.METERED_NETWORK, res.getString(R.string.ps_settings_metered_auto_bitrate_title), text, text,
        RowValue.Toggle(values[PsPrefs.METERED_AUTO_BITRATE] as? Boolean ?: true) {
            prefs.edit().putBoolean(PsPrefs.METERED_AUTO_BITRATE, it).apply()
        })
}

private const val BITRATE_KEY = "seekbar_bitrate_kbps"

/** The console picks its bitrate from the loss DELOS reports (PsPrefs.AUTO_BITRATE); the fixed bitrate row is off while it does. */
private fun autoBitrateRow(res: com.limelight.shell.platform.ShellText, on: Boolean, prefs: SharedPreferences): PsRow {
    val text = res.getString(R.string.ps_settings_auto_bitrate_description)
    return PsRow(PsPrefs.AUTO_BITRATE, Symbols.NETWORK_CHECK, res.getString(R.string.ps_settings_auto_bitrate_title), text, text,
        RowValue.Toggle(on) { prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, it).apply() })
}

/** A fixed bitrate past what a PS5 is reported to send (PsPrefs.UNLOCK_BITRATE); locking it again brings a higher bitrate back down. */
private fun unlockBitrateRow(res: com.limelight.shell.platform.ShellText, on: Boolean, enabled: Boolean, prefs: SharedPreferences): PsRow {
    val text = res.getString(R.string.ps_settings_unlock_bitrate_description)
    return PsRow(PsPrefs.UNLOCK_BITRATE, Symbols.MANUAL_BITRATE, res.getString(R.string.ps_settings_unlock_bitrate_title), text, text,
        RowValue.Toggle(on) { unlock ->
            val edit = prefs.edit().putBoolean(PsPrefs.UNLOCK_BITRATE, unlock)
            val current = prefs.getInt(BITRATE_KEY, 0)
            val clamped = PsSettingsLogic.relockedBitrate(current, unlock)
            if (clamped != current) edit.putInt(BITRATE_KEY, clamped)
            edit.apply()
        }, enabled = enabled)
}

/** The PlayStation-only rows of [tab], written straight to the [PsPrefs] keys; [values] makes them follow every change of the file. */
@Composable
private fun psOnlyRows(tab: PsSettingsTab, values: Map<String, *>, prefs: SharedPreferences, ps5: Boolean): List<PsRow> {
    val res = textResources()
    val askMicrophone = rememberPsMicrophone { prefs.edit().putBoolean(PsPrefs.MICROPHONE, true).apply() }
    fun toggle(key: String, icon: String, @StringRes label: Int, @StringRes description: Int, default: Boolean): PsRow {
        val on = values[key] as? Boolean ?: default
        return PsRow(key, icon, res.getString(label), res.getString(description), res.getString(description),
            RowValue.Toggle(on) { prefs.edit().putBoolean(key, it).apply() })
    }
    fun <T> choice(
        key: String, icon: String, @StringRes label: Int, @StringRes description: Int, options: List<T>, current: T, names: List<String>,
        write: (com.limelight.shell.platform.SharedPreferencesEditor, T) -> Unit,
    ): PsRow {
        val index = PsSettingsLogic.choiceIndex(options, current)
        fun pick(i: Int) = prefs.edit().also { write(it, options[i]) }.apply()
        val text = res.getString(description)
        return PsRow(key, icon, res.getString(label), text, "${names[index]}\n\n$text",
            RowValue.Choice(names[index], { dir -> pick(PsSettingsLogic.nextChoice(index, dir, options.size)) }, options = names, selected = index, onPick = ::pick))
    }
    // One axis of the gyro aiming sensitivity, in percent: the default for games without their own value (PsPrefs.gyroAim)
    fun slider(key: String, @StringRes label: Int, @StringRes description: Int, default: Int): PsRow {
        val text = res.getString(description)
        val value = PsSettingsLogic.gyro(values[key], default)
        return PsRow(key, Symbols.GYRO_AIM_SENSITIVITY, res.getString(label), text, text,
            RowValue.Slider(value, PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX, PsPrefs.GYRO_AIM_STEP, " %") { prefs.edit().putInt(key, it).apply() })
    }
    // Internet play only where the platform has it (Android) and for a PS5 (a PS4 keeps the LAN path)
    val internet = if (tab == PsSettingsTab.NETWORK && ps5) internetPlayRows(values, prefs, ps5) else emptyList()
    return when (tab) {
        PsSettingsTab.NETWORK -> internet + listOf(
            toggle(PsPrefs.KEYFRAME_ON_LOSS, Symbols.REFRESH, R.string.ps_settings_keyframe_title, R.string.ps_settings_keyframe_description,
                false),
            toggle(PsPrefs.VISIBLE_LOSS, Symbols.HIGH_QUALITY, R.string.ps_settings_visible_loss_title, R.string.ps_settings_visible_loss_description,
                true),
            choice(PsPrefs.VIDEO_QUEUE, Symbols.HOURGLASS_TOP, R.string.ps_settings_video_queue_title, R.string.ps_settings_video_queue_description,
                listOf("few", "normal", "many"), values[PsPrefs.VIDEO_QUEUE] as? String ?: "few",
                listOf(R.string.ps_settings_video_queue_few, R.string.ps_settings_video_queue_normal, R.string.ps_settings_video_queue_many).map { res.getString(it) },
            ) { editor, v -> editor.putString(PsPrefs.VIDEO_QUEUE, v) },
        )
        // The device benchmark again, as on PC; back returns to these settings. A TV offers neither Pearl nor Tide
        PsSettingsTab.PICTURE -> if (com.limelight.shell.ui.isTvDevice(LocalContext.current)) emptyList() else listOf(run {
            val shell = LocalShell.current
            val text = res.getString(R.string.settings_device_benchmark_description)
            PsRow("gpu_benchmark_run", Symbols.SPEED, res.getString(R.string.settings_device_benchmark_title), text, text,
                RowValue.Action { shell.navigate(com.limelight.shell.Screen.DeviceBenchmark(back = com.limelight.shell.Screen.PsSettings(ps5, startTab = PsSettingsTab.PICTURE.name, startRow = "gpu_benchmark_run"))) })
        })
        PsSettingsTab.AUDIO -> listOf(
            toggle(PsPrefs.SOUND_ON_DEVICE, Symbols.PLAYER_VOLUME_LOW, R.string.title_checkbox_sound_on_device,
                R.string.summary_checkbox_sound_on_device, true),
            choice(PsPrefs.AUDIO_BUFFER, Symbols.TIMER, R.string.ps_settings_audio_buffer_title, R.string.ps_settings_audio_buffer_description,
                listOf("low", "normal", "high"), values[PsPrefs.AUDIO_BUFFER] as? String ?: "low",
                listOf(R.string.ps_settings_audio_buffer_low, R.string.ps_settings_audio_buffer_normal, R.string.ps_settings_audio_buffer_high).map { res.getString(it) },
            ) { editor, v -> editor.putString(PsPrefs.AUDIO_BUFFER, v) },
            toggle(PsPrefs.SWAP_CHANNELS, Symbols.SWAP_HORIZ, R.string.ps_settings_swap_channels_title, R.string.ps_settings_swap_channels_description,
                false),
            run {
                val on = values[PsPrefs.MICROPHONE] as? Boolean ?: false
                val text = res.getString(R.string.ps_settings_microphone_description)
                PsRow(PsPrefs.MICROPHONE, Symbols.MICROPHONE, res.getString(R.string.ps_settings_microphone_title), text, text, RowValue.Toggle(on) { want ->
                    if (want) askMicrophone()
                    else prefs.edit().putBoolean(PsPrefs.MICROPHONE, false).apply()
                })
            },
        )
        PsSettingsTab.CONTROLLER -> listOf(
            toggle(PsPrefs.DUALSENSE_USB, Symbols.PAD_DUALSENSE_R2, R.string.ps_settings_dualsense_usb_title,
                R.string.ps_settings_dualsense_usb_description, true),
            toggle(PsPrefs.TOUCHSCREEN_TOUCHPAD, Symbols.PAD_DUALSENSE_TOUCHPAD, R.string.ps_settings_touchscreen_touchpad_title,
                R.string.ps_settings_touchscreen_touchpad_description, true),
            choice(PsPrefs.GYRO_AIM, Symbols.GYRO_AIM, R.string.ps_settings_gyro_aim_title, R.string.ps_settings_gyro_aim_description,
                listOf("off", "aim", "always"), values[PsPrefs.GYRO_AIM] as? String ?: "off",
                listOf(R.string.ps_settings_gyro_aim_off, R.string.ps_settings_gyro_aim_l2, R.string.ps_settings_gyro_aim_always).map { res.getString(it) },
            ) { editor, v -> editor.putString(PsPrefs.GYRO_AIM, v) },
            slider(PsPrefs.GYRO_AIM_H, R.string.ps_settings_gyro_aim_h_title, R.string.ps_settings_gyro_aim_h_description, PsPrefs.GYRO_AIM_H_DEFAULT),
            slider(PsPrefs.GYRO_AIM_V, R.string.ps_settings_gyro_aim_v_title, R.string.ps_settings_gyro_aim_v_description, PsPrefs.GYRO_AIM_V_DEFAULT),
        )
        else -> emptyList()
    }
}

/**
 * Internet play's rows (PsRoutes.internet; none on a platform without it). The switch (opt-in) turns it on with the PSN sign-in kept on
 * this device, refreshed silently when needed; only without one, or when PSN refuses it, it opens pairing's sign-in screen
 * (PsPairStep.InternetSignIn), so Sony's page opens as every PSN sign-in does, and its sign-in keeps the tokens; back there returns to
 * this row. Turning it off keeps the sign-in (owner, 2026-12-12: sign in once). The handover of a home stream needs it on. While a
 * sign-in is kept, Sign out of PSN deletes it after a confirmation, with every console's PSN id.
 */
@Composable
private fun internetPlayRows(values: Map<String, *>, prefs: SharedPreferences, ps5: Boolean): List<PsRow> {
    val play = PsRoutes.internet ?: return emptyList()
    val res = textResources()
    val shell = LocalShell.current
    val context = LocalContext.current
    val tracker = com.limelight.shell.LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val on by remember(play) { play.on(context) }.collectAsStateWithLifecycle()
    val signedIn by remember(play) { play.signedIn(context) }.collectAsStateWithLifecycle()
    // One switch at a time: turning on may wait for PSN's refresh
    var switching by remember { mutableStateOf(false) }
    val playText = res.getString(R.string.ps_settings_internet_play_description)
    val handoverText = res.getString(R.string.ps_settings_internet_handover_description)
    val signOutText = res.getString(R.string.ps_settings_psn_sign_out_description)
    fun signOut() {
        feedback.play(Cue.OPEN)
        shell.openLayer(com.limelight.shell.Layer.Dialog(com.limelight.shell.DialogSpec(
            res.getString(R.string.ps_psn_sign_out_confirm_title), res.getString(R.string.ps_psn_sign_out_confirm_note), emptyList(),
            res.getString(R.string.ps_psn_sign_out_confirm_action),
        ) {
            play.signOut(context)
            shell.showToast(res.getString(R.string.ps_psn_signed_out), Symbols.LOGOUT)
            true
        }), tracker)
    }
    return listOfNotNull(
        PsRow(INTERNET_PLAY, Symbols.PUBLIC, res.getString(R.string.ps_settings_internet_play_title), playText, playText,
            RowValue.Toggle(on) { want ->
                if (switching) return@Toggle
                switching = true
                scope.launch {
                    val done = withContext(Dispatchers.IO) {
                        PsSettingsLogic.switchInternetPlay(want, signedIn, { play.turnOn(context) }, { play.turnOff(context) })
                    }
                    switching = false
                    when (done) {
                        PsSettingsLogic.InternetSwitch.OFF -> shell.showToast(res.getString(R.string.ps_internet_play_off), Symbols.PUBLIC)
                        PsSettingsLogic.InternetSwitch.ON ->
                            shell.showToast(res.getString(R.string.ps_internet_play_on), Symbols.PUBLIC, kind = com.limelight.utils.ToastKind.SUCCESS)
                        PsSettingsLogic.InternetSwitch.SIGN_IN -> shell.navigate(internetSignInScreen(ps5))
                    }
                }
            }),
        PsRow(PsPrefs.INTERNET_HANDOVER, Symbols.WIFI_OFF, res.getString(R.string.ps_settings_internet_handover_title), handoverText, handoverText,
            RowValue.Toggle(values[PsPrefs.INTERNET_HANDOVER] as? Boolean ?: false) { prefs.edit().putBoolean(PsPrefs.INTERNET_HANDOVER, it).apply() },
            enabled = on),
        if (signedIn) PsRow(PSN_SIGN_OUT, Symbols.LOGOUT, res.getString(R.string.ps_settings_psn_sign_out_title), signOutText, signOutText,
            RowValue.Action(::signOut)) else null,
    )
}

private const val INTERNET_PLAY = "ps_internet_play"
private const val PSN_SIGN_OUT = "ps_psn_sign_out"

/** Where the internet play switch goes: pairing's sign-in screen, back to the switch in the settings of this model ([ps5]). */
internal fun internetSignInScreen(ps5: Boolean) =
    Screen.PairPs(PsPairStep.InternetSignIn, back = Screen.PsSettings(ps5, startTab = PsSettingsTab.NETWORK.name, startRow = INTERNET_PLAY))

/**
 * The description panel (a dock on a compact stage): the focused row's icon, name and help, or the tab and what this screen is for when
 * nothing is focused; the impact legend while the row has chips, and the autosave note.
 */
@Composable
private fun PsSettingsPanel(
    tab: PsSettingsTab, focused: PsRow?, modifier: Modifier, ambient: AmbientSettings, reducedMotion: Boolean,
    /** The compact dock under the list; otherwise the panel beside it (16:9, or a compact stage's [SettingsFit.Variant.BESIDE]). */
    dock: Boolean,
    /** The rows of the list: the dock takes the height of the longest help among them (HelpDock). */
    rows: List<PsRow> = emptyList(),
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val compact = LocalStage.current.shape == StageShape.COMPACT
    val icon = focused?.icon ?: tab.icon
    val title = focused?.label ?: res.getString(tab.label)
    val note = stringResource(R.string.ps_settings_note)
    val detail = psHelpDetail(focused, note)
    // The help of [row] (null: the tab's); the dock measures it for every row of the list (HelpDock)
    val body: @Composable ColumnScope.(PsRow?) -> Unit = { row ->
        // The compact dock has no room between its icon and name: the benchmark's result opens its body
        if (dock) row?.gpuFit?.let { com.limelight.shell.screens.GpuFitHelp(it) }
        BasicText(psHelpDetail(row, note), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = (if (dock) 21 else 22).tpx, lineHeight = 1.45.em))
        if (row?.enabled == false) BasicText(stringResource(R.string.settings_screen_unavailable),
            style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 18.tpx))
        // The game on this screen's shape with the console's ambient look, for the Ambient mode rows
        if (row?.key in AmbientSettings.KEYS) com.limelight.shell.screens.AmbientPreview(ambient, reducedMotion)
    }
    val savedNote: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
            Symbol(Symbols.CHECK_CIRCLE, 20.tpx, colors.text3)
            BasicText(stringResource(R.string.settings_game_saved_note), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 17.tpx))
        }
    }
    if (dock) {
        val tabTitle = res.getString(tab.label)
        HelpDock(modifier, rows, focused, { row -> psHelpDockEntry(row, tab.icon, tabTitle, note) }, footer = savedNote, body = body)
        return
    }
    com.limelight.shell.screens.SettingsHelpPanel(modifier, icon, focused?.key to detail, title, focused?.gpuFit,
        body = {
            body(focused)
            // A compact stage's narrow panel keeps the chips' legend right under the help
            if (compact && focused?.impact != null) ImpactLegend(wrap = true)
        },
        foot = {
            if (!compact && focused?.impact != null) ImpactLegend()
            savedNote()
        },
    )
}

/** Console-independent row values used by the screen for both PS4 and PS5. */
internal object PsSettingsLogic {
    val allowed = mapOf(
        "list_resolution" to setOf("640x360", "1280x720", "1920x1080"),
        "list_fps" to setOf("30", "60"),
        "video_format" to setOf("neverh265", "forceh265"),
        "frame_pacing" to PsPrefs.FRAME_PACING,
    )
    val help = mapOf(
        "list_resolution" to R.string.ps_help_list_resolution,
        "list_fps" to R.string.ps_help_list_fps,
        "video_format" to R.string.ps_help_video_format,
        "checkbox_enable_hdr" to R.string.ps_help_checkbox_enable_hdr,
    )

    /** What setting the internet play switch did: off, on with the kept sign-in, or a sign-in is needed first. */
    enum class InternetSwitch { OFF, ON, SIGN_IN }

    /**
     * The internet play switch set to [want] (owner, 2026-12-12: sign in once): off keeps the PSN sign-in ([turnOff]); on reuses the
     * kept one ([signedIn]; [turnOn] refreshes it when needed), and only without one, or when PSN refuses it, the sign-in opens.
     * Blocking ([turnOn] may ask PSN).
     */
    fun switchInternetPlay(want: Boolean, signedIn: Boolean, turnOn: () -> Boolean, turnOff: () -> Unit): InternetSwitch = when {
        !want -> { turnOff(); InternetSwitch.OFF }
        signedIn && turnOn() -> InternetSwitch.ON
        else -> InternetSwitch.SIGN_IN
    }

    /**
     * The panel text of a console row: the selected choice's own console text (`ps_help_<key>_<value>`; every choice of the rows in
     * [help] has one, owner 2026-12-01), else the setting's console description; rows without console wording use the PC help.
     */
    fun details(res: ShellText, spec: SettingSpec, values: Map<String, *>, choices: List<SettingChoice>,
                budget: com.limelight.shell.settings.FrameBudgetHistory = com.limelight.shell.settings.FrameBudgetHistory.NONE): String {
        if (spec.key !in help) return SettingsHelp.details(res, spec, values, choices, budget)
        val value = (values[spec.key] ?: spec.default)?.toString()
        val selected = choices.firstOrNull { it.value == value }
        val own = selected?.let { com.limelight.shell.settings.lookup(res, "ps_help_${spec.key}_${com.limelight.shell.settings.slug(it.value)}") }
        return if (selected != null && own != null) "${selected.label}\n$own" else spec.description
    }

    fun maxBitrate(unlocked: Boolean) = if (unlocked) PsPrefs.UNLOCKED_MAX_BITRATE_KBPS else PsPrefs.MAX_BITRATE_KBPS
    fun bitrate(current: Any?, unlocked: Boolean) =
        ((current as? Number)?.toInt() ?: PsPrefs.MIN_BITRATE_KBPS).coerceIn(PsPrefs.MIN_BITRATE_KBPS, maxBitrate(unlocked))
    fun relockedBitrate(current: Int, unlocked: Boolean) =
        if (current > maxBitrate(unlocked)) maxBitrate(unlocked) else current
    fun meteredBitrate(current: Any?) = ((current as? Number)?.toInt() ?: PsPrefs.METERED_BITRATE_DEFAULT_KBPS)
        .coerceIn(PsPrefs.MIN_BITRATE_KBPS, PsPrefs.MAX_BITRATE_KBPS)
    fun gyro(current: Any?, default: Int) = ((current as? Int) ?: default).coerceIn(PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX)
    fun <T> choiceIndex(options: List<T>, current: T) = options.indexOf(current).coerceAtLeast(0)
    fun nextChoice(index: Int, direction: Int, size: Int) = Math.floorMod(index + direction, size)
}

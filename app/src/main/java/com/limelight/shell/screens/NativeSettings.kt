package com.limelight.shell.screens

import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.systemColorsOffered
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.platformDeviceBenchmark
import com.limelight.shell.platform.platformGpuBenchmark
import com.limelight.shell.platform.platformGpuDisplay
import com.limelight.BuildConfig
import com.limelight.R
import com.limelight.diag.DiagLog
import com.limelight.display.DualScreen
import com.limelight.display.MainScreenChoice
import com.limelight.display.SecondDisplayOverride
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.DialogAlternative
import com.limelight.shell.DialogField
import com.limelight.shell.DialogSpec
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalLibrary
import com.limelight.shell.LocalShell
import com.limelight.shell.data.Library
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.downloadAll
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.limelight.shell.Screen
import com.limelight.shell.StatsPosition
import com.limelight.shell.companion.CompanionDim
import com.limelight.shell.companion.rememberDualScreenPlan
import com.limelight.shell.data.Pc
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.ClockFormat
import com.limelight.shell.settings.InterfaceSize
import com.limelight.shell.settings.DecoderLimits
import com.limelight.shell.settings.DecoderLimitsStore
import com.limelight.shell.settings.DecoderTrials
import com.limelight.shell.settings.EdgeBlur
import com.limelight.shell.settings.Palette
import com.limelight.shell.settings.SettingImpact
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.ControlsPages
import com.limelight.shell.settings.SettingsLayout as Layout
import com.limelight.shell.settings.SettingsPage
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.Startup
import com.limelight.shell.settings.StreamMenuSettings
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.systemAccentHue
import com.limelight.shell.ui.textResources
import com.limelight.update.Updates
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import androidx.compose.ui.unit.em
import com.limelight.shell.ui.color

internal data class SettingsItem(
    val key: String,
    val tab: SettingsTab,
    val section: String,
    val icon: String,
    val label: String,
    val description: String,
    val value: RowValue,
    val enabled: Boolean = true,
    val detail: String = description,
    val searchTerms: String = "",
    val impact: SettingImpact? = null,
    /** Hangs under the row before it, joined by a connector: another way to do the same thing (Scan QR code under the key). */
    val attached: Boolean = false,
    /** DELOS Pearl's and DELOS Tide's rows: the background benchmark's result (the row's dot and its help's badge). */
    val gpuFit: com.limelight.shell.settings.GpuFitNote? = null,
    /** The second line of a subpage's entry and of its advanced rows' switch. */
    val line: String? = null,
)

/** A row a platform builds itself, in its place in the one layout. */
internal fun settingsItem(res: ShellText, key: String, icon: String, label: String, description: String, value: RowValue, detail: String = description, enabled: Boolean = true): SettingsItem =
    Layout.section(key)!!.let { SettingsItem(key, it.tab, res.getString(it.title), icon, label, description, value, enabled, detail, SearchAliases.terms(res, key)) }

/** The device's frame budget results ([com.limelight.shell.settings.FrameBudgetStore]) for the Settings screens' notes. */
@Composable
internal fun rememberFrameBudget(): com.limelight.shell.settings.FrameBudgetHistory {
    val context = LocalContext.current
    return remember(context) { com.limelight.shell.settings.FrameBudgetStore(context) }
}

/** The privacy policy of the apps on every platform. */
private const val PRIVACY_PAGE = "https://delos-stream.com/privacy.html"

/** Serialises the background GPU benchmarks: one at a time, whichever screen asked. */
private val gpuBenchmarkLock = kotlinx.coroutines.sync.Mutex()

/**
 * This device's GPU verdict for the settings [values] ([com.limelight.shell.settings.GpuFitStore]): Settings greys out DELOS Pearl and
 * DELOS Tide when they do not fit. Sizes nothing was measured for yet are benchmarked in the background ([platformGpuBenchmark]) once
 * the values rest for a moment; until then nothing is greyed out except Tide without room. Null on a TV: it offers neither, and the
 * benchmark's 4K pictures (over 400 MB of GPU memory) made a TV with 2.4 GB run out of memory and restart.
 */
@Composable
internal fun rememberGpuFit(values: Map<String, *>): com.limelight.shell.settings.GpuVerdict? {
    val context = LocalContext.current
    if (remember(context) { com.limelight.shell.ui.isTvDevice(context) }) return null
    val store = remember(context) { com.limelight.shell.settings.GpuFitStore(context) }
    val display = remember(context) { platformGpuDisplay(context)?.also { store.recordDisplay(it) } } ?: return null
    val stream = com.limelight.shell.settings.GpuStream.of(values) ?: return null
    val size = stream.size(display)
    val key = size.key()
    var cost by remember(key) { mutableStateOf(store.cost(size)) }
    // True until this size's benchmark finished (or could not run): the rows show that the graphics chip is being tested
    var testing by remember(key) { mutableStateOf(cost == null) }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (cost != null) return@LaunchedEffect
        kotlinx.coroutines.delay(GPU_BENCHMARK_SETTLE_MS)
        cost = measureGpuFit(context, store, size)
        testing = false
    }
    return com.limelight.shell.settings.GpuVerdict.of(stream, display, cost, store.slowdown(), store.base(stream.hdr)).copy(testing = testing && cost == null)
}

/** How long the settings rest before a benchmark runs, so stepping through resolutions measures only the one chosen. */
private const val GPU_BENCHMARK_SETTLE_MS = 600L

/**
 * [size]'s cost from [store], or measured off the main thread (one benchmark at a time, never while a stream runs:
 * [com.limelight.shell.settings.GpuBenchmarkGate]) and kept; null when it cannot run.
 */
private suspend fun measureGpuFit(context: com.limelight.shell.platform.Context, store: com.limelight.shell.settings.GpuFitStore,
                                  size: com.limelight.binding.video.GpuFit.Size): com.limelight.binding.video.GpuFit.Cost? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        gpuBenchmarkLock.lock()
        try {
            store.cost(size) ?: com.limelight.shell.settings.GpuBenchmarkGate.run { keepGoing ->
                platformGpuBenchmark(context, size) { _, _, _, _ -> keepGoing() }
            }?.also { store.record(size, it) }
        } finally {
            gpuBenchmarkLock.unlock()
        }
    }

/**
 * At start, in the background (owner, 2026-12-13): the sizes of the current profile's stream settings and both consoles' settings are
 * measured, so Settings shows DELOS Pearl's and DELOS Tide's result at once. Settings without a resolution are left to Settings.
 */
internal suspend fun prewarmGpuFit(context: com.limelight.shell.platform.Context) {
    val store = com.limelight.shell.settings.GpuFitStore(context)
    val display = platformGpuDisplay(context)?.also { store.recordDisplay(it) } ?: return
    val sources = listOf(com.limelight.shell.data.ProfileStore.currentSettings(context),
        context.getSharedPreferences(com.limelight.ps.PsPrefs.FILE, com.limelight.shell.platform.Context.MODE_PRIVATE),
        context.getSharedPreferences(com.limelight.ps.PsPrefs.FILE_PS4, com.limelight.shell.platform.Context.MODE_PRIVATE))
    for (prefs in sources) {
        val stream = com.limelight.shell.settings.GpuStream.of(prefs.all) ?: continue
        measureGpuFit(context, store, stream.size(display))
    }
}

/** How long the settings rest before the decoder trials run, as [GPU_BENCHMARK_SETTLE_MS]. */
private const val DECODER_TRIAL_SETTLE_MS = 400L

/**
 * [caps] with what the video decoders run ([com.limelight.shell.settings.DecoderLimits]) for the settings [values]: the frame rates the
 * row offers at the chosen resolution and the resolutions of the chosen ratio are tried in the background ([DecoderTrials]) where
 * nobody knows them yet; until then they stay offered. [allowed]: the choices a console's settings narrow the rows to.
 */
@Composable
internal fun rememberDecodable(caps: com.limelight.shell.settings.SettingsCapabilities?, values: Map<String, *>,
                               catalog: com.limelight.shell.settings.SettingsCatalog, allowed: Map<String, Set<String>> = emptyMap(),
): com.limelight.shell.settings.SettingsCapabilities? {
    val context = LocalContext.current
    val res = textResources()
    val request = caps?.videoRequest(values)
    var known by remember(caps) { mutableStateOf(caps?.decoding) }
    val aspect = values[com.limelight.shell.settings.AspectRatios.KEY]
    androidx.compose.runtime.LaunchedEffect(caps, request, aspect, values["checkbox_unlock_fps"], values["custom_refresh_rate"], values["edit_diy_w_h"]) {
        if (caps == null || request == null) return@LaunchedEffect
        kotlinx.coroutines.delay(DECODER_TRIAL_SETTLE_MS)
        // The rows' choices before the decoders narrow them, so a refusal that is old enough is tried again
        val device = caps.copy(decoding = DecoderLimits.NONE)
        fun offered(key: String): List<String> = catalog.all.first { it.key == key }.let { spec ->
            allowed[key]?.toList() ?: device.choices(res, spec, values).map { it.value }
        }
        known = DecoderTrials.run({ DecoderLimitsStore(context) }, request, offered("list_fps").mapNotNull { it.toFloatOrNull() },
            offered("list_resolution").mapNotNull { com.limelight.shell.settings.VideoRequest.size(it) })
    }
    return remember(caps, known) { known?.let { caps?.copy(decoding = it) } ?: caps }
}

/**
 * At start, in the background: the video modes of the current profile and of the consoles' settings are tried where nobody knows
 * them yet, so the first stream already starts in a mode that works. The other rows wait for Settings ([rememberDecodable]).
 */
internal suspend fun prewarmDecoderLimits(context: com.limelight.shell.platform.Context) {
    val hdr = com.limelight.shell.platform.platformShowsHdr(context)
    fun console(ps5: Boolean) = com.limelight.shell.ps.PsSettingsLogic.decoded(context.getSharedPreferences(
        if (ps5) com.limelight.ps.PsPrefs.FILE else com.limelight.ps.PsPrefs.FILE_PS4, com.limelight.shell.platform.Context.MODE_PRIVATE).all, ps5)
    val xbox = if (com.limelight.shell.xbox.XBOX_SUPPORTED) com.limelight.xbox.XboxPrefs.prefs(context).all else emptyMap()
    for (values in listOf(com.limelight.shell.data.ProfileStore.currentSettings(context).all, console(true), console(false), xbox)) {
        if (values["list_resolution"] == null) continue
        val request = com.limelight.shell.settings.VideoRequest.of(values, hdr) ?: continue
        DecoderTrials.run({ DecoderLimitsStore(context) }, request)
    }
}

/** A finished device benchmark: what it measured ([plan]), on which [display], for which stream ([stream]: the profile's, if any), and its [result]. */
internal class DeviceBenchmarkOutcome(
    val plan: com.limelight.shell.settings.DeviceBenchmark.Plan,
    val display: com.limelight.shell.settings.GpuDisplay,
    val stream: com.limelight.shell.settings.GpuStream?,
    val result: com.limelight.binding.video.GpuFit.Result,
)

/**
 * The device benchmark ([com.limelight.shell.settings.DeviceBenchmark], owner 2026-12-14): the sizes of the current profile's and both
 * consoles' settings and the resolution classes, measured in one go off the main thread and kept. [onProgress] gets, when a step
 * starts, the share of the whole run it covers (0 to 1, [com.limelight.shell.settings.DeviceBenchmark.span]), the step and its size,
 * on the benchmark's thread, and stops the benchmark by returning false. It never runs while a stream runs
 * ([com.limelight.shell.settings.GpuBenchmarkGate]): it waits for the stream to end, and a stream that starts stops it and it runs
 * again after that stream. Null when it could not run or was stopped.
 */
internal suspend fun runDeviceBenchmark(
    context: com.limelight.shell.platform.Context,
    onProgress: (ClosedFloatingPointRange<Float>, com.limelight.binding.video.GpuFit.Step, com.limelight.binding.video.GpuFit.Size) -> Boolean,
): DeviceBenchmarkOutcome? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    val store = com.limelight.shell.settings.GpuFitStore(context)
    val display = platformGpuDisplay(context)?.also { store.recordDisplay(it) } ?: return@withContext null
    val profile = com.limelight.shell.data.ProfileStore.currentSettings(context)
    val own = com.limelight.shell.settings.GpuStream.of(profile.all)
    val consoles = listOf(
        context.getSharedPreferences(com.limelight.ps.PsPrefs.FILE, com.limelight.shell.platform.Context.MODE_PRIVATE),
        context.getSharedPreferences(com.limelight.ps.PsPrefs.FILE_PS4, com.limelight.shell.platform.Context.MODE_PRIVATE))
        .mapNotNull { com.limelight.shell.settings.GpuStream.of(it.all) }
    val aspect = profile.getString(com.limelight.shell.settings.AspectRatios.KEY, null) ?: com.limelight.shell.settings.AspectRatios.NATIVE
    val plan = com.limelight.shell.settings.DeviceBenchmark.plan(display, own, consoles, aspect)
    gpuBenchmarkLock.lock()
    try {
        val result = com.limelight.shell.settings.GpuBenchmarkGate.run { keepGoing ->
            platformDeviceBenchmark(context, plan.sizes) { step, size, index, count ->
                keepGoing() && onProgress(com.limelight.shell.settings.DeviceBenchmark.span(step, index, count), step, size)
            }
        } ?: return@withContext null
        if (result.costs.isEmpty()) return@withContext null
        store.recordDeviceBenchmark(result.costs, result.slowdown)
        DeviceBenchmarkOutcome(plan, display, own, result)
    } finally {
        gpuBenchmarkLock.unlock()
    }
}

/**
 * The background benchmark's result at the top of a help box (owner, 2026-12-13): a pill that says the device was tested (or is being
 * tested, its dot pulsing), its dot green, red or yellow ([com.limelight.shell.ui.StatusPill]), then the result in the same state
 * colour; the row's own help follows.
 */
@Composable
internal fun GpuFitHelp(note: com.limelight.shell.settings.GpuFitNote, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val tone = note.state.tone()
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.px)) {
        com.limelight.shell.ui.StatusPill(tone, com.limelight.shell.platform.stringResource(
            if (note.state == com.limelight.shell.settings.GpuFitState.TESTING) R.string.settings_gpu_fit_testing else R.string.settings_gpu_fit_tested))
        androidx.compose.foundation.text.BasicText(note.text, style = androidx.compose.ui.text.TextStyle(
            color = tone.color(), fontFamily = com.limelight.shell.ui.Figtree, fontSize = 20.tpx, lineHeight = 1.4.em))
    }
}

/** The extra room between the help panel's icon disc and the benchmark's result under it (owner, 2026-12-13: not pressed together). */
internal const val GPU_FIT_HELP_GAP = 14f

/** The row dot's and help pill's state of a benchmark result. */
internal fun com.limelight.shell.settings.GpuFitState.tone(): com.limelight.shell.ui.StatusTone = when (this) {
    com.limelight.shell.settings.GpuFitState.FITS -> com.limelight.shell.ui.StatusTone.OK
    com.limelight.shell.settings.GpuFitState.EDGE -> com.limelight.shell.ui.StatusTone.WARN
    com.limelight.shell.settings.GpuFitState.TOO_SLOW -> com.limelight.shell.ui.StatusTone.BAD
    com.limelight.shell.settings.GpuFitState.TESTING -> com.limelight.shell.ui.StatusTone.BUSY
}

/**
 * The choice names and the alias words (English and localized, see [SearchAliases]) a setting can be found by, besides its own texts;
 * [help] is what a choice's help says.
 */
internal fun settingSearchTerms(res: ShellText, spec: SettingSpec, help: (value: String) -> String = { SettingsHelp.choice(res, spec.key, it) }): String =
    (spec.choices.map { "${it.label} ${help(it.value)}" } + listOfNotNull(SearchAliases.terms(res, spec.key).ifEmpty { null }))
        .joinToString(" ")

/**
 * The settings whose texts contain every word of [query], in any order and case. Kana, Hangul initials and pinyin initials
 * match too, so the letter picker of Japanese, Korean and Chinese reaches every title (see [SearchText]).
 */
internal fun searchSettings(res: ShellText, items: List<SettingsItem>, query: String): List<SettingsItem> {
    val matches = searchMatcher(res, query)
    return items.filter { matches(it.searchEntry(res, ControlsPages.ALL) {}) }
}

/**
 * A row the settings search finds: its tab's name ([place]) and [section], the texts it is found by
 * besides its label ([text]) and what opens it.
 */
internal class SettingsSearchEntry(
    val key: String, val icon: String, val label: String, val place: String, val section: String, val text: String, val scopes: List<com.limelight.shell.ui.ValueScope> = emptyList(), val open: () -> Unit,
)

/** A settings row as a search entry: its help, details and search terms are its [SettingsSearchEntry.text]. */
internal fun SettingsItem.searchEntry(res: ShellText, pages: List<SettingsPage>, scopes: List<com.limelight.shell.ui.ValueScope> = emptyList(), open: () -> Unit) =
    SettingsSearchEntry(key, icon, label, tab.label(res), if (tab == SettingsTab.CONTROLS) pageWay(res, pages, key).orEmpty() else section, "$description $detail $searchTerms", scopes, open)

/** The entries whose texts contain every word of [query] ([searchSettings]). */
internal fun searchEntries(res: ShellText, entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchEntry> =
    entries.filter(searchMatcher(res, query))

/** Whether an entry's texts contain every word of [query]. */
private fun searchMatcher(res: ShellText, query: String): (SettingsSearchEntry) -> Boolean {
    val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+"))
    val language = res.configuration.locales.get(0).language
    return { entry ->
        val matcher = SearchText.matcher("${entry.label} ${entry.text} ${entry.section} ${entry.place}", "${entry.label} ${entry.section} ${entry.place}", language)
        words.all { matcher.matches(it) }
    }
}

/** Shell preferences and device actions participate in the same search as stream settings. */
@Composable
internal fun nativeSettings(
    a: Appearance, update: ((Appearance) -> Appearance) -> Unit,
    startup: Startup, updateStartup: ((Startup) -> Startup) -> Unit, pcs: List<Pc>,
    /** The current profile's settings (the stream menu shortcut is kept there). */
    settings: SharedPreferences,
    /** The platform whose settings list them, and the screen to come back to from one opened here. */
    side: PlatformSide = PlatformSide.PC, back: Screen = Screen.Settings,
): List<SettingsItem> {
    val context = LocalContext.current
    val res = textResources()
    val shell = LocalShell.current
    val tv = com.limelight.shell.ui.isTvDevice(context)
    fun providerWebsite(url: String) {
        runCatching { openUrl(context, url) }
            .onFailure { shell.showToast(res.getString(R.string.settings_native_no_browser_toast), Symbols.ERROR) }
    }
    /** Opens [to] from the row [key], which has the focus again on the way back. */
    fun open(key: String, to: Screen) {
        shell.settings(side).focus = key
        shell.navigate(to)
    }
    val systemHue = remember { systemAccentHue(context) }
    val list = mutableListOf<SettingsItem>()
    val interfaceSection = res.getString(R.string.settings_native_section_interface)
    val streamMenuSection = res.getString(R.string.settings_native_section_stream_menu)
    val startupSection = res.getString(R.string.settings_native_section_startup)
    val pairedSection = res.getString(R.string.settings_native_section_paired_devices)
    val sgdbSection = res.getString(R.string.settings_native_section_steamgriddb)
    val delosSection = res.getString(R.string.settings_native_section_delos)
    val gameDataSection = res.getString(R.string.settings_native_section_game_data)
    /** [choiceHelp] explains the selected choice of a choice row (see [NativeSettingsHelp.choice]). */
    fun row(key: String, icon: String, title: String, value: RowValue, description: String, enabled: Boolean = true,
            tab: SettingsTab = SettingsTab.APPEARANCE, section: String = interfaceSection, choiceHelp: String = "", attached: Boolean = false) {
        val help = if (key == "ui_stream_menu_buttons") description else SettingsHelp.description(res, key, description)
        val group = com.limelight.shell.settings.SettingsLayout.section(key)
        list += SettingsItem(key, group?.tab ?: tab, group?.let { res.getString(it.title) } ?: section, icon, title, help, value, enabled,
            NativeSettingsHelp.details(help, value, choiceHelp), searchTerms = SearchAliases.terms(res, key), attached = attached)
    }
    // A TV has the same rows as an Apple TV (owner, 2026-12-24): every choice is drawn as one still picture there. Not Material You (a TV
    // has no wallpaper colors) and not the edges' blur, which it never draws (docs/gui/PERFORMANCE.md)
    val themes = ThemeChoice.offered
    row("ui_dark", Symbols.DARK_MODE, res.getString(R.string.settings_native_theme_title),
        RowValue.Choice(a.theme.label(res), { dir -> update { it.withTheme(it.theme.step(dir)) } },
            options = themes.map { it.label(res) }, selected = themes.indexOf(a.theme), onPick = { i -> update { it.withTheme(themes[i]) } }),
        res.getString(R.string.settings_native_theme_description), choiceHelp = NativeSettingsHelp.choice(res, "ui_dark", a.theme.name))
    if (!tv && systemColorsOffered) row("ui_material_you", Symbols.SYSTEM_COLORS, res.getString(R.string.settings_native_material_you_title), RowValue.Toggle(a.materialYou) { on -> update { it.copy(materialYou = on) } },
        if (systemHue != null) res.getString(R.string.settings_native_material_you_description)
        else res.getString(R.string.settings_native_material_you_fallback_description, Palette.MINT.label(res)))
    row("ui_palette", Symbols.PALETTE, res.getString(R.string.settings_native_palette_title), RowValue.Choice(a.palette.label(res), { dir -> update { it.copy(palette = it.palette.step(dir)) } }, hsl(a.palette.accent, 90f, 60f),
        options = Palette.entries.map { it.label(res) }, selected = a.palette.ordinal, onPick = { i -> update { it.copy(palette = Palette.entries[i]) } }),
        if (a.materialYou) res.getString(R.string.settings_native_needs_material_you_off) else res.getString(R.string.settings_native_palette_description), !a.materialYou,
        choiceHelp = if (a.materialYou) "" else NativeSettingsHelp.choice(res, "ui_palette", a.palette.name))
    row("ui_match_game_colors", Symbols.MATCH_COLORS, res.getString(R.string.settings_native_match_colors_title), RowValue.Toggle(a.matchGameColors) { on -> update { it.copy(matchGameColors = on) } },
        if (a.materialYou) res.getString(R.string.settings_native_needs_material_you_off) else res.getString(R.string.settings_native_match_colors_description), !a.materialYou)
    row("ui_clock", Symbols.SCHEDULE, res.getString(R.string.settings_native_clock_title), RowValue.Choice(a.clock.label(res), { dir -> update { it.copy(clock = it.clock.step(dir)) } },
        options = ClockFormat.entries.map { it.label(res) }, selected = a.clock.ordinal, onPick = { i -> update { it.copy(clock = ClockFormat.entries[i]) } }),
        res.getString(R.string.settings_native_clock_description), choiceHelp = NativeSettingsHelp.choice(res, "ui_clock", a.clock.name))
    row("ui_background", Symbols.ANIMATION, res.getString(R.string.settings_native_background_title), RowValue.Choice(a.background.label(res), { dir -> update { it.copy(background = it.background.step(dir)) } },
        options = BackgroundKind.entries.map { it.label(res) }, selected = a.background.ordinal, onPick = { i -> update { it.copy(background = BackgroundKind.entries[i]) } }),
        // A TV shows every kind as a still picture: its help promises no motion
        res.getString(if (tv) R.string.settings_native_background_description_still else R.string.settings_native_background_description),
        choiceHelp = if (tv) "" else NativeSettingsHelp.choice(res, "ui_background", a.background.name))
    row("ui_hero_background", Symbols.WALLPAPER, res.getString(R.string.settings_native_hero_background_title), RowValue.Toggle(a.heroBackground) { on -> update { it.copy(heroBackground = on) } },
        res.getString(R.string.settings_native_hero_background_description))
    row("ui_hero_blur", Symbols.BLUR_ON, res.getString(R.string.settings_native_hero_blur_title), RowValue.Slider(a.heroBlur, 0, 40, 5, " px") { v -> update { it.copy(heroBlur = v) } },
        res.getString(R.string.settings_native_hero_blur_description), a.heroBackground)
    row("ui_hero_opacity", Symbols.OPACITY, res.getString(R.string.settings_native_hero_opacity_title), RowValue.Slider(a.heroOpacity, 0, 100, 5, " %") { v -> update { it.copy(heroOpacity = v) } },
        res.getString(R.string.settings_native_hero_opacity_description), a.heroBackground)
    // Automatic in the middle of 80–120 %; choosing it again is the reset (InterfaceSize)
    val sizeLabel = { percent: Int ->
        if (percent == InterfaceSize.AUTOMATIC) res.getString(R.string.settings_native_interface_size_automatic) else res.getString(R.string.update_card_percent, percent)
    }
    row("ui_interface_size", Symbols.FORMAT_SIZE, res.getString(R.string.settings_native_interface_size_title),
        RowValue.Choice(sizeLabel(a.interfaceSize), { dir -> update { it.copy(interfaceSize = InterfaceSize.step(it.interfaceSize, dir)) } },
            options = InterfaceSize.options.map(sizeLabel), selected = InterfaceSize.options.indexOf(a.interfaceSize),
            onPick = { i -> update { it.copy(interfaceSize = InterfaceSize.options[i]) } }),
        res.getString(R.string.settings_native_interface_size_description))
    row("ui_reduced_motion", Symbols.REDUCED_MOTION, res.getString(R.string.settings_native_animations_title),
        RowValue.Choice(res.getString(if (a.reducedMotion) R.string.settings_native_animations_reduced else R.string.settings_native_animations_full), { update { it.copy(reducedMotion = !it.reducedMotion) } },
            options = listOf(res.getString(R.string.settings_native_animations_full), res.getString(R.string.settings_native_animations_reduced)),
            selected = if (a.reducedMotion) 1 else 0, onPick = { i -> update { it.copy(reducedMotion = i == 1) } }),
        res.getString(R.string.settings_native_animations_description), choiceHelp = NativeSettingsHelp.choice(res, "ui_reduced_motion", if (a.reducedMotion) "reduced" else "full"))
    // A TV always draws the plain fade (docs/gui/PERFORMANCE.md): no row there
    if (!tv) row("ui_edge_blur", Symbols.BLUR_ON, res.getString(R.string.settings_native_edge_blur_title),
        edgeBlurValue(res, a, update), res.getString(R.string.settings_native_edge_blur_description))
    if (com.limelight.shell.ui.uiHapticsAvailable()) row("ui_haptics", Symbols.HAPTICS, res.getString(R.string.settings_native_haptics_title), RowValue.Toggle(a.haptics) { on -> update { it.copy(haptics = on) } },
        res.getString(R.string.settings_native_haptics_description), tab = SettingsTab.CONTROLS)
    row("ui_sounds", Symbols.MUSIC_NOTE, res.getString(R.string.settings_native_sounds_title), RowValue.Toggle(a.sounds) { on -> update { it.copy(sounds = on) } },
        res.getString(R.string.settings_native_sounds_description), tab = SettingsTab.AUDIO)
    // Beside Select + Start, which always opens the menu
    val menuButtons = StreamMenuSettings.additionalButtons(settings)
    val recordMenuButtons = { shell.buttonCapture = { buttons -> StreamMenuSettings.setButtons(settings, buttons) } }
    row("ui_stream_menu_buttons", Symbols.STREAM_MENU_BUTTONS, res.getString(R.string.settings_native_menu_buttons_title),
        RowValue.Choice(if (menuButtons.isEmpty()) res.getString(R.string.row_not_set) else StreamMenuSettings.label(res, menuButtons), { recordMenuButtons() },
            options = listOf(res.getString(R.string.row_not_set), res.getString(R.string.settings_native_menu_buttons_record)),
            selected = if (menuButtons.isEmpty()) 0 else -1,
            onPick = { i -> if (i == 0) StreamMenuSettings.clearButtons(settings) else recordMenuButtons() }),
        res.getString(R.string.settings_native_menu_buttons_description) +
            StreamMenuSettings.keyboardShortcutSentence(res),
        tab = SettingsTab.CONTROLS, section = streamMenuSection)
    row("ui_stream_menu_swipe", Symbols.SWIPE_UP, res.getString(R.string.settings_native_menu_swipe_title), RowValue.Toggle(StreamMenuSettings.swipe(settings)) { on ->
        settings.edit().putBoolean(StreamMenuSettings.KEY_SWIPE, on).apply()
    }, res.getString(R.string.settings_native_menu_swipe_description),
        tab = SettingsTab.CONTROLS, section = streamMenuSection)
    // Discord's Rich Presence (DELOS-private#8; owner, 2026-12-20: on by default): only where the platform talks to Discord
    if (com.limelight.shell.settings.discordPresenceAvailable) {
        row(com.limelight.shell.settings.DISCORD_PRESENCE_KEY, Symbols.GROUP, res.getString(R.string.discord_presence_title),
            RowValue.Toggle(settings.getBoolean(com.limelight.shell.settings.DISCORD_PRESENCE_KEY, true)) { on ->
                settings.edit().putBoolean(com.limelight.shell.settings.DISCORD_PRESENCE_KEY, on).apply()
            }, res.getString(R.string.discord_presence_description))
    }
    val statsPosition = StatsPosition.read(settings)
    row("ui_stats_position", Symbols.STATS_POSITION, res.getString(R.string.settings_native_stats_position_title),
        RowValue.Choice(res.getString(statsPosition.labelRes), { dir ->
            settings.edit().putString(StatsPosition.KEY, statsPosition.step(dir).name).apply()
        }, options = StatsPosition.entries.map { res.getString(it.labelRes) }, selected = statsPosition.ordinal, onPick = { i ->
            settings.edit().putString(StatsPosition.KEY, StatsPosition.entries[i].name).apply()
        }), res.getString(R.string.settings_native_stats_position_description), tab = SettingsTab.DISPLAY,
        section = res.getString(R.string.settings_native_section_statistics), choiceHelp = NativeSettingsHelp.choice(res, "ui_stats_position", statsPosition.name))
    // Device-wide, not per profile: which role a second screen of THIS device has (docs/DUAL_SCREEN.md)
    val devicePrefs = remember { PreferenceManager.getDefaultSharedPreferences(context.applicationContext) }
    var secondDisplay by remember { mutableStateOf(SecondDisplayOverride.read(devicePrefs)) }
    val dualScreen by rememberDualScreenPlan()
    if (DualScreen.SUPPORTED) row(SecondDisplayOverride.KEY, Symbols.EXTERNAL_DISPLAY, res.getString(R.string.settings_native_second_display_title),
        RowValue.Choice(res.getString(secondDisplay.labelRes), { dir ->
            secondDisplay = secondDisplay.step(dir)
            SecondDisplayOverride.write(devicePrefs, secondDisplay)
        }, options = SecondDisplayOverride.entries.map { res.getString(it.labelRes) }, selected = secondDisplay.ordinal, onPick = { i ->
            secondDisplay = SecondDisplayOverride.entries[i]
            SecondDisplayOverride.write(devicePrefs, secondDisplay)
        }), res.getString(R.string.settings_native_second_display_description), tab = SettingsTab.DISPLAY,
        section = res.getString(R.string.settings_native_section_displays), choiceHelp = NativeSettingsHelp.choice(res, SecondDisplayOverride.KEY, secondDisplay.name))
    // Only a device with a built-in second panel has a main screen to choose; the row appears and goes with that display
    if (dualScreen != null) {
        val mainScreen = MainScreenChoice.read(devicePrefs)
        row(MainScreenChoice.KEY, Symbols.MONITOR, res.getString(R.string.settings_native_main_screen_title),
            RowValue.Choice(res.getString(mainScreen.labelRes), { dir -> MainScreenChoice.write(devicePrefs, mainScreen.step(dir)) },
                options = MainScreenChoice.entries.map { res.getString(it.labelRes) }, selected = mainScreen.ordinal,
                onPick = { i -> MainScreenChoice.write(devicePrefs, MainScreenChoice.entries[i]) }),
            res.getString(R.string.settings_native_main_screen_description), tab = SettingsTab.DISPLAY,
            section = res.getString(R.string.settings_native_section_displays), choiceHelp = NativeSettingsHelp.choice(res, MainScreenChoice.KEY, mainScreen.name))
        // The idle dimming of the companion screen (OLED burn-in); the delay only matters while dimming is on
        var dim by remember { mutableStateOf(CompanionDim.read(devicePrefs)) }
        val section = res.getString(R.string.settings_native_section_displays)
        row(CompanionDim.KEY_ENABLED, Symbols.EXTERNAL_DISPLAY, res.getString(R.string.settings_native_companion_dim_title),
            RowValue.Choice(res.getString(if (dim.enabled) R.string.common_on else R.string.common_off), { _ ->
                dim = dim.copy(enabled = !dim.enabled)
                CompanionDim.writeEnabled(devicePrefs, dim.enabled)
            }, options = listOf(res.getString(R.string.common_on), res.getString(R.string.common_off)), selected = if (dim.enabled) 0 else 1, onPick = { i ->
                dim = dim.copy(enabled = i == 0)
                CompanionDim.writeEnabled(devicePrefs, dim.enabled)
            }), res.getString(R.string.settings_native_companion_dim_description), tab = SettingsTab.DISPLAY, section = section,
            choiceHelp = NativeSettingsHelp.choice(res, CompanionDim.KEY_ENABLED, if (dim.enabled) "on" else "off"))
        if (companionDimDelayShown(true, dim)) {
            row(CompanionDim.KEY_MINUTES, Symbols.TIMER, res.getString(R.string.settings_native_companion_dim_minutes_title),
                RowValue.Choice(res.getQuantityString(R.plurals.settings_native_companion_dim_minutes_value, dim.minutes, dim.minutes), { dir ->
                    dim = dim.copy(minutes = CompanionDim.step(dim.minutes, dir))
                    CompanionDim.writeMinutes(devicePrefs, dim.minutes)
                }, options = CompanionDim.MINUTES.map { res.getQuantityString(R.plurals.settings_native_companion_dim_minutes_value, it, it) },
                    selected = CompanionDim.MINUTES.indexOf(dim.minutes), onPick = { i ->
                        dim = dim.copy(minutes = CompanionDim.MINUTES[i])
                        CompanionDim.writeMinutes(devicePrefs, dim.minutes)
                    }), res.getString(R.string.settings_native_companion_dim_minutes_description), tab = SettingsTab.DISPLAY, section = section)
        }
    }
    val choices = listOf<Pc?>(null) + pcs.filter { it.paired }.sortedBy { it.name.lowercase() }
    val index = choices.indexOfFirst { it?.uuid == startup.defaultPc }.coerceAtLeast(0)
    val noDefaultPc = res.getString(R.string.settings_native_default_pc_none)
    row("ui_default_pc", Symbols.STAR, res.getString(R.string.settings_native_default_pc_title), RowValue.Choice(choices[index]?.name ?: noDefaultPc, { dir ->
        val next = choices[Math.floorMod(index + dir, choices.size)]
        updateStartup { it.copy(defaultPc = next?.uuid, skipStart = next != null && it.skipStart) }
    }, options = choices.map { it?.name ?: noDefaultPc }, selected = index, onPick = { i ->
        val next = choices[i]
        updateStartup { it.copy(defaultPc = next?.uuid, skipStart = next != null && it.skipStart) }
    }), res.getString(R.string.settings_native_default_pc_description), choices.size > 1, SettingsTab.DEVICES, startupSection,
        NativeSettingsHelp.choice(res, "ui_default_pc", if (choices[index] == null) "none" else "pc"))
    row("ui_skip_start", Symbols.FAST_FORWARD, res.getString(R.string.settings_native_skip_start_title), RowValue.Toggle(startup.skipStart) { on -> updateStartup { it.copy(skipStart = on) } },
        res.getString(R.string.settings_native_skip_start_description), startup.defaultPc != null, SettingsTab.DEVICES, startupSection)
    row("devices_manage", Symbols.DEVICES, res.getString(R.string.settings_native_manage_devices_title), RowValue.Action { shell.navigate(Screen.Devices) },
        res.getString(R.string.settings_native_manage_devices_description), tab = SettingsTab.DEVICES, section = pairedSection)
    row("devices_pair", Symbols.ADD_LINK, res.getString(R.string.settings_native_pair_title), RowValue.Action { open("devices_pair", Screen.PairPc(Screen.Settings)) },
        res.getString(R.string.settings_native_pair_description), tab = SettingsTab.DEVICES, section = pairedSection)
    val artwork = LocalArtwork.current
    val tracker = LocalFocusTracker.current
    val library = LocalLibrary.current as? Library.Ready
    val scope = rememberCoroutineScope()
    row("covers_sgdb_key", Symbols.KEY, res.getString(R.string.settings_native_sgdb_key_title),
        RowValue.Text(res.getString(if (artwork.enabled) R.string.settings_native_sgdb_key_added else R.string.settings_native_sgdb_key_not_set)) {
        shell.openLayer(Layer.Dialog(DialogSpec(
            res.getString(R.string.settings_native_sgdb_key_title),
            res.getString(R.string.settings_native_sgdb_key_note),
            listOf(DialogField(Symbols.KEY, artwork.apiKey, res.getString(R.string.settings_native_sgdb_key_placeholder), password = true, maxLength = 64)),
            res.getString(R.string.settings_native_sgdb_key_save),
            // Typing 32 characters with a remote is slow: the same dialog offers the phone (#157)
            DialogAlternative(Symbols.QR_CODE, res.getString(R.string.phone_key_action)) {
                open("covers_sgdb_key", Screen.PhoneKey)
            },
        ) { values ->
            artwork.apiKey = values.first()
            shell.showToast(res.getString(if (artwork.enabled) R.string.settings_native_sgdb_key_saved_toast else R.string.settings_native_sgdb_off_toast), Symbols.CHECK_CIRCLE)
            true
        }), tracker)
    }, res.getString(R.string.settings_native_sgdb_key_description),
        tab = SettingsTab.COVERS, section = sgdbSection)
    row("covers_sgdb_phone", Symbols.QR_CODE, res.getString(R.string.phone_key_scan), RowValue.Action {
        open("covers_sgdb_phone", Screen.PhoneKey)
    }, res.getString(R.string.phone_key_note), tab = SettingsTab.COVERS, section = sgdbSection, attached = true)
    row("covers_sgdb_auto", Symbols.CLOUD_DOWNLOAD, res.getString(R.string.settings_native_sgdb_auto_title), RowValue.Toggle(artwork.automatic) { on -> artwork.automatic = on },
        res.getString(R.string.settings_native_sgdb_auto_description),
        artwork.enabled, SettingsTab.COVERS, sgdbSection)
    fun downloadAll(refresh: Boolean) {
        val ready = library ?: return shell.showToast(res.getString(R.string.settings_native_connect_first_toast), Symbols.ERROR)
        scope.launch {
            shell.showToast(res.getString(R.string.settings_native_downloading_toast, ready.pc.name), Symbols.DOWNLOAD)
            var failed = false
            val found = artwork.downloadAll(ready.pc, ready.apps, refresh) {
                failed = true
                shell.showToast(it.text(res), Symbols.ERROR)
            }
            if (!failed) shell.showToast(
                if (found == 0 && !refresh) res.getString(R.string.settings_native_artwork_complete_toast) else res.getQuantityString(R.plurals.settings_native_artwork_ready_toast, found, found),
                Symbols.CHECK_CIRCLE,
            )
        }
    }
    row("covers_sgdb_missing", Symbols.DOWNLOAD, res.getString(R.string.settings_native_missing_artwork_title), RowValue.Action { downloadAll(refresh = false) },
        library?.pc?.name?.let { res.getString(R.string.settings_native_missing_artwork_description, it) } ?: res.getString(R.string.settings_native_missing_artwork_description_current),
        artwork.enabled, SettingsTab.COVERS, sgdbSection)
    row("covers_sgdb_refresh", Symbols.REFRESH, res.getString(R.string.settings_native_refresh_artwork_title), RowValue.Action { downloadAll(refresh = true) },
        res.getString(R.string.settings_native_refresh_artwork_description), artwork.enabled, SettingsTab.COVERS, sgdbSection)
    row("covers_sgdb_choose", Symbols.IMAGE_CHOOSE, res.getString(R.string.settings_native_choose_artwork_title), RowValue.Info(res.getString(R.string.settings_native_choose_artwork_value)),
        res.getString(R.string.settings_native_choose_artwork_description),
        tab = SettingsTab.COVERS, section = sgdbSection)
    row("about_version", Symbols.VERSION, res.getString(R.string.settings_native_version_title), RowValue.Info(appVersionLabel(res)), res.getString(R.string.settings_native_version_description), tab = SettingsTab.ABOUT, section = delosSection)
    // What DELOS found on this device (owner, 2026-12-14; prototype build/bench-proto/f.html): the device page on A, back on this row.
    // No value on the row: a device's full name does not fit beside the title (the Odin's was cut), the page shows it whole
    row("about_device", Symbols.DEVICE_MODEL, res.getString(R.string.device_details_title), RowValue.Action {
        open("about_device", Screen.DeviceDetails(back))
    }, res.getString(R.string.device_details_description), tab = SettingsTab.ABOUT, section = delosSection)
    // The intro and the controls tutorial again (owner, 2026-11-24); B on the intro or the tutorial's end comes back here
    row("about_welcome", Symbols.REPLAY, res.getString(R.string.settings_native_welcome_title), RowValue.Action { open("about_welcome", Screen.Tutorial(back = back, run = TutorialRun.REPLAY)) },
        res.getString(R.string.settings_native_welcome_description), tab = SettingsTab.ABOUT, section = delosSection)
    // Within reach inside the app, as in every DELOS; the help names the address for devices without a browser
    row("about_privacy", Symbols.PRIVACY_POLICY, res.getString(R.string.settings_native_privacy_title), RowValue.Action { providerWebsite(PRIVACY_PAGE) },
        res.getString(R.string.settings_native_privacy_description), tab = SettingsTab.ABOUT, section = delosSection)
    // The device benchmark again (owner, 2026-12-14), under DELOS Pearl and DELOS Tide; a TV offers neither
    if (!tv) row("gpu_benchmark_run", Symbols.SPEED, res.getString(R.string.settings_device_benchmark_title),
        RowValue.Action { open("gpu_benchmark_run", Screen.DeviceBenchmark(back = back)) },
        res.getString(R.string.settings_device_benchmark_description), tab = SettingsTab.DISPLAY)
    // In-app updates (docs/UPDATES.md): the switch is device-wide and on by default; off means no request at all
    val updateSection = res.getString(R.string.settings_native_section_updates)
    val updateStore = remember { Updates.store(context) }
    val updateController = remember { Updates.controller(context) }
    var updatesOn by remember { mutableStateOf(updateStore.enabled) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    row("about_update_check", Symbols.CLOUD_DOWNLOAD, res.getString(R.string.settings_native_update_check_title), RowValue.Toggle(updatesOn) { on ->
        updatesOn = on
        updateStore.enabled = on
        updateStatus = null
    }, res.getString(R.string.settings_native_update_check_description), tab = SettingsTab.ABOUT, section = updateSection)
    row("about_update_now", Symbols.REFRESH, res.getString(R.string.settings_native_update_now_title), RowValue.Text(updateStatus ?: res.getString(R.string.settings_native_update_now_value)) {
        updateStatus = res.getString(R.string.settings_native_update_checking)
        scope.launch { updateStatus = updateResultText(res, updateController.checkNow()) }
    }, res.getString(R.string.settings_native_update_now_description), updatesOn, SettingsTab.ABOUT, updateSection)
    if (BuildConfig.DEBUG) {
        // Debug builds never offer an update; with a test server (docs/UPDATES.md "Testing") the flow can be tried against it
        row("about_update_debug_server", Symbols.DEBUG, "Update test server", // l10n-ignore: debug build only
            RowValue.Text(updateStore.debugServer ?: "off") { // l10n-ignore: debug build only
                shell.openLayer(Layer.Dialog(DialogSpec(
                    "Update test server", // l10n-ignore: debug build only
                    "URL of a release JSON, http allowed. Empty turns it off.", // l10n-ignore: debug build only
                    listOf(DialogField(Symbols.DOWNLOAD, updateStore.debugServer.orEmpty(), "http://10.0.2.2:8080/latest", maxLength = 300)), // l10n-ignore: debug build only
                    "Save", // l10n-ignore: debug build only
                ) { values ->
                    updateStore.debugServer = values.first()
                    true
                }), tracker)
            }, "Debug builds only: where the update check asks instead of GitHub.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
        // The PlayStation Remote Play bench (issue #25); its activity exists only in debug builds, so it is opened by name
        if (com.limelight.shell.ps.PLAYSTATION_SUPPORTED) row("about_ps_remote_play_debug", Symbols.DEBUG, "PS Remote Play (debug)", // l10n-ignore: debug build only
            RowValue.Text("Open") { // l10n-ignore: debug build only
                context.startActivity(com.limelight.shell.platform.Intent().setClassName(context, "com.limelight.ps.PsDebugActivity"))
            }, "Debug builds only: search, pair and stream a PlayStation.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
        // The XBOX side while it is being built
        row("about_xbox_debug", Symbols.DEBUG, "XBOX", // l10n-ignore: debug build only
            RowValue.Toggle(com.limelight.shell.xbox.XboxDebug.on) { on ->
                com.limelight.shell.xbox.XboxDebug.on = on
                // Its side must not stay the active one without its tab
                if (!on && com.limelight.shell.side.ShellSide.active.value == com.limelight.shell.side.PlatformSide.XBOX)
                    com.limelight.shell.side.ShellSide.set(com.limelight.shell.side.PlatformSide.PC)
            }, "Debug builds only: the XBOX tab of the start screen. On at every start.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
        // The test screen of the XBOX sign-in, consoles and cloud; its activity exists only in debug builds, so it is opened by name
        if (com.limelight.shell.xbox.XBOX_SUPPORTED) row("about_xbox_test_debug", Symbols.DEBUG, "XBOX test: console and cloud", // l10n-ignore: debug build only
            RowValue.Text("Open") { // l10n-ignore: debug build only
                context.startActivity(com.limelight.shell.platform.Intent().setClassName(context, "com.limelight.xbox.XboxFirstLightActivity"))
            }, "Debug builds only: what the account may play from the cloud, its titles, and one started title.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
        if (com.limelight.shell.xbox.XboxDebug.demo != null) {
            row("about_xbox_demo_debug", Symbols.DEBUG, "XBOX demo data", // l10n-ignore: debug build only
                RowValue.Toggle(com.limelight.shell.xbox.XboxDebug.demoOn, com.limelight.shell.xbox.XboxDebug::showDemo),
                "Debug builds only: invented consoles, games and a player in place of the account, until the app is closed. Off: the account itself, or its sign-in.", // l10n-ignore: debug build only
                tab = SettingsTab.ABOUT, section = updateSection)
        }
        // The cellular indicator and the network problem pill on a device without a modem (the AYN Odin): simulated, in memory only
        val preview = com.limelight.shell.system.NetworkPreview
        val previewModes = preview.modes
        row("about_network_preview_debug", Symbols.DEBUG, "Network preview (simulated)", // l10n-ignore: debug build only
            RowValue.Choice(preview.mode.label, { direction ->
                preview.index = Math.floorMod(preview.index + direction, previewModes.size)
            }, options = previewModes.map { it.label }, selected = preview.index, onPick = { preview.index = it }),
            "Debug builds only: shows the cellular indicator and the network pill with a simulated network. Off at every start.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
        // The edge blur's cost line (Appearance → Edge blur): in memory only
        row("about_edge_blur_cost_debug", Symbols.DEBUG, "Edge blur cost", // l10n-ignore: debug build only
            RowValue.Toggle(com.limelight.shell.ui.EdgeDissolve.costLine) { on -> com.limelight.shell.ui.EdgeDissolve.costLine = on },
            "Debug builds only: strips blurred per second and their pixels, at the top of the screen. Off at every start.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
        // Every first-use hint again, without replaying the tutorial (the replay clears the same store)
        var hintsReset by remember { mutableStateOf(false) }
        row("about_hints_reset_debug", Symbols.DEBUG, "Show first-use hints again", // l10n-ignore: debug build only
            RowValue.Text(if (hintsReset) "Done" else "Reset") { // l10n-ignore: debug build only
                com.limelight.shell.settings.FirstUseHintStore(context).resetAll()
                hintsReset = true
            }, "Debug builds only: every first-use hint shows again the next time its screen opens.", // l10n-ignore: debug build only
            tab = SettingsTab.ABOUT, section = updateSection)
    }
    var diagnosticLogs by remember { mutableStateOf(DiagLog.enabled) }
    row("about_diag_logs", Symbols.DIAGNOSTIC_LOGS, res.getString(R.string.settings_native_diag_logs_title), RowValue.Toggle(diagnosticLogs) { on ->
        diagnosticLogs = on
        DiagLog.setEnabled(context, on)
    }, res.getString(R.string.settings_native_diag_logs_description),
        tab = SettingsTab.ABOUT, section = res.getString(R.string.settings_native_section_diagnostics))
    rememberDiagnosticsActions(back) { shell.settings(side).focus = it }.rows().forEach { row(it.key, it.icon, it.label, it.value, it.description, tab = SettingsTab.ABOUT) }
    row("about_igdb", Symbols.PROVIDER_IGDB, res.getString(R.string.settings_native_igdb_title),
        RowValue.Action { providerWebsite("https://www.igdb.com/") },
        res.getString(R.string.settings_native_igdb_description), tab = SettingsTab.ABOUT, section = gameDataSection)
    row("about_pcgw", Symbols.PROVIDER_PCGW, res.getString(R.string.settings_native_pcgw_title),
        RowValue.Action { providerWebsite("https://www.pcgamingwiki.com/wiki/PCGamingWiki:Copyrights") },
        res.getString(R.string.settings_native_pcgw_description), tab = SettingsTab.ABOUT, section = gameDataSection)
    row("about_steam", Symbols.STEAM, res.getString(R.string.settings_native_steam_title),
        RowValue.Action { providerWebsite("https://store.steampowered.com/") },
        res.getString(R.string.settings_native_steam_description), tab = SettingsTab.ABOUT, section = gameDataSection)
    row("about_hltb", Symbols.COMPLETION_TIME, res.getString(R.string.settings_native_hltb_title),
        RowValue.Action { providerWebsite("https://howlongtobeat.com/") },
        res.getString(R.string.settings_native_hltb_description), tab = SettingsTab.ABOUT, section = gameDataSection)
    return list
}

/** The value of Settings → Appearance → Edge blur ([EdgeBlur], words only), written through the appearance store's [update]. */
private fun edgeBlurValue(res: ShellText, a: Appearance, update: ((Appearance) -> Appearance) -> Unit): RowValue.Choice =
    RowValue.Choice(a.edgeBlur.label(res), { dir ->
        update { it.copy(edgeBlur = EdgeBlur.entries[Math.floorMod(it.edgeBlur.ordinal + dir, EdgeBlur.entries.size)]) }
    }, options = EdgeBlur.entries.map { it.label(res) }, selected = a.edgeBlur.ordinal, onPick = { i -> update { it.copy(edgeBlur = EdgeBlur.entries[i]) } })

/** Whether the "Dim after" row shows: only with a companion display, and not while idle dimming is off. */
internal fun companionDimDelayShown(hasCompanion: Boolean, dim: CompanionDim.Policy): Boolean = hasCompanion && dim.enabled

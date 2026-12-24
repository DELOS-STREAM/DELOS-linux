package com.limelight.shell.screens

import com.limelight.shell.platform.Context
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.GlassRole
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.limelight.shell.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.annotation.StringRes
import com.limelight.display.DisplayInventory
import com.limelight.display.DualScreen
import com.limelight.display.PanelPair
import com.limelight.display.DisplayRole
import com.limelight.BuildConfig
import com.limelight.R
import com.limelight.diag.DiagExport
import com.limelight.diag.DiagLog
import com.limelight.diag.DiagnosticReport
import com.limelight.diag.ProblemReporter
import com.limelight.diag.ReportMode
import com.limelight.diag.ReportOutcomeText
import com.limelight.diag.ReportCode
import com.limelight.diag.ReportSubmission
import com.limelight.diag.ReportUpload
import com.limelight.diag.ReportUploader
import com.limelight.diag.shareFailedToast
import com.limelight.diag.shareRowDescription
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.ShapeSimulatorMenu
import com.limelight.shell.companion.CompanionDim
import com.limelight.shell.companion.CompanionHelp
import com.limelight.shell.companion.PublishCompanionHelp
import com.limelight.shell.companion.settingValue
import com.limelight.shell.companion.companionShowsHelp
import com.limelight.shell.companion.helpShort
import com.limelight.shell.companion.hidesDescription
import com.limelight.shell.Screen
import com.limelight.shell.ToastAction
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.rememberMarginBringIntoView
import com.limelight.shell.ui.rememberFocusedListNavigation
import com.limelight.shell.ui.focusedListBoundary
import com.limelight.shell.ui.focusedListRow
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.LocalRowValueUnder
import com.limelight.shell.ui.SettingRow
import com.limelight.shell.ui.SettingRowList
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.icon
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.SETTING_LIST_ROOM
import com.limelight.shell.ui.SETTING_ROWS
import com.limelight.shell.ui.settingListViewport
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.px
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.description
import com.limelight.shell.ui.label
import com.limelight.shell.ui.text
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.dpadScroll
import com.limelight.shell.ui.smoothWheelScrolling
import com.limelight.shell.ui.tpx
import com.limelight.utils.DeviceVibrator
import com.limelight.utils.RumbleCapabilities
import com.limelight.utils.RumblePlayback
import com.limelight.utils.RumblePreferences
import com.limelight.utils.RumblePresets
import com.limelight.utils.RumbleProblem
import com.limelight.utils.RumbleTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/** The groups of the debug screen, in the order their rows appear. */
private enum class DebugSection(@StringRes val title: Int) {
    DEVICE(R.string.debug_section_device),
    DISPLAYS(R.string.debug_section_displays),
    SHAPE_SIMULATOR(0), // debug builds only; the title comes from ShapeSimulatorMenu
    DIAGNOSTICS(R.string.debug_section_diagnostics),
    HAPTICS(R.string.debug_section_haptics),
    VIBRATION_TEST(R.string.debug_section_vibration_test),
    RUMBLE_LAB(R.string.debug_section_rumble_lab),
    RUMBLE_PATTERNS(R.string.debug_section_rumble_patterns),
    RUMBLE_ADVANCED(R.string.debug_section_rumble_advanced),
    ON_SCREEN_CONTROLS(R.string.debug_section_osc),
    CONTROLLERS(R.string.debug_section_controllers),
}

/** A row that a build flavor adds to the debug screen (the shape simulator of debug builds, [ShapeSimulatorMenu]). */
internal data class DebugToolRow(
    val key: String,
    val icon: String,
    val label: String,
    val value: RowValue,
    val description: String,
    val details: String? = null,
)

/** A row of the debug screen; [details] fill the panel on the right while it is focused. */
private data class DebugRow(
    val key: String,
    val section: DebugSection,
    val icon: String,
    val label: String,
    val value: RowValue,
    val description: String,
    val details: String? = null,
)

/**
 * Debug info (Settings → About → Debug info), in the style of the settings: the device (Android, kernel,
 * model, vibration motor), the diagnostic log (a preview of exactly what a problem report contains, Share, Copy
 * summary and Clear; docs/DIAGNOSTICS.md), a vibration test with its strength, and every connected controller with its
 * ids, motion sensors and vibration; the panel on the right shows the focused row's details. Controllers
 * are listed again whenever one connects or disconnects.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DebugInfoScreen() {
    val context = LocalContext.current
    val res = textResources()
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val shell = LocalShell.current
    val feedback = LocalFeedback.current
    val tracker = LocalFocusTracker.current
    val device = remember { DeviceVibrator.get(context) }
    var strength by remember { mutableIntStateOf(220) }
    var deviceContinuous by remember { mutableStateOf(false) }
    var padsContinuous by remember { mutableStateOf(false) }
    // cancel() reaches only an effect started through the same vibrator object (the same binder token), and a pad's
    // vibrator object is replaced whenever the system refreshes the device; so the pad vibrators the test started are
    // kept and cancelled themselves, as well as the current ones
    val padVibrators = remember { mutableListOf<DebugVibrator>() }
    var devices by remember { mutableIntStateOf(0) }
    val pads = remember(devices) { gamepads() }
    // A wired Razer Kishi's haptics, claimed only while the screen is in front (a stream claims them itself)
    var razer by remember { mutableStateOf<DebugRazer?>(null) }
    val preferences = remember(context) { ProfileStore.currentSettings(context) }
    var profile by remember(preferences) { mutableStateOf(RumblePreferences.readProfile(preferences)) }
    var translatorEnabled by remember(preferences) { mutableStateOf(RumblePreferences.isEnabled(preferences)) }
    var activePreset by remember(preferences) { mutableStateOf(RumblePreferences.activePreset(preferences)) }
    var advancedExpanded by remember { mutableStateOf(false) }
    val playbackState = remember { mutableStateOf<RumblePlayback?>(null) }
    var playback by playbackState
    val scope = rememberCoroutineScope()
    var patternJob by remember { mutableStateOf<Job?>(null) }
    var playing by remember { mutableStateOf<RumblePattern?>(null) }
    var patternRun by remember { mutableIntStateOf(0) }
    var amplitude by remember { mutableIntStateOf(0) }
    val capabilities = remember { RumbleCapabilities.get(context) }
    var problem by remember { mutableStateOf<RumbleProblem?>(null) }
    // The diagnostic report exactly as it would be shared now, built once off the main thread per run; Share waits for that same
    // build instead of starting a second one
    var report by remember { mutableStateOf<DiagnosticReport?>(null) }
    var reportRun by remember { mutableIntStateOf(0) }
    var reportProgress by remember { mutableFloatStateOf(0f) }
    val reportTask = remember(reportRun) {
        reportProgress = 0f
        scope.async { DiagExport.report(context, onProgress = { reportProgress = it }) }
    }
    LaunchedEffect(reportTask) { report = reportTask.await() }

    val tvUploads = remember(context) { isTvDevice(context) && ReportUploader.shared.enabled }
    fun shareLog() {
        scope.launch {
            val ready = reportTask.await()
            // A TV has no app to share with: the log goes to the report service and the phone opens it from a QR code
            if (tvUploads) {
                shell.showToast(ReportOutcomeText.uploading(res), Symbols.REPORT_ISSUE)
                when (val upload = ReportSubmission.upload(ready)) {
                    is ReportUpload.Uploaded -> shell.navigate(Screen.ReportCode(ReportCode(upload.link, draft = false), back = Screen.DebugInfo))
                    is ReportUpload.Failed -> shell.showToast(res.getString(R.string.report_upload_failed_tv, ReportOutcomeText.reason(res, upload.reason)), Symbols.WARNING, durationMs = 6_500)
                }
                return@launch
            }
            val shared = DiagExport.share(context, ready, res.getString(R.string.debug_share_label))
            val savedTo = shared.savedTo
            when {
                !shared.shared -> shell.showToast(res.getString(shareFailedToast), Symbols.ERROR)
                // No share sheet (DELOS for Linux): the log is in Downloads; the toast names it and opens its folder
                savedTo != null -> shell.showToast(res.getString(R.string.debug_share_saved_toast, savedTo), Symbols.CHECK_CIRCLE,
                    action = shared.openFolder?.let { ToastAction(res.getString(R.string.debug_open_folder), it) })
            }
        }
    }

    // Report a problem the user started here: upload the cleaned log and open the prefilled GitHub draft with its link, or save the
    // log to Downloads for the user to attach (the same two ways as the problem card, docs/DIAGNOSTICS.md)
    fun reportNow(mode: ReportMode) {
        scope.launch {
            if (mode == ReportMode.UPLOAD) shell.showToast(ReportOutcomeText.uploading(res), Symbols.REPORT_ISSUE)
            val result = ProblemReporter.report(context, null, mode)
            if (!shell.followReport(context, res, result)) shell.showToast(res.getString(R.string.shell_report_no_browser), Symbols.ERROR)
        }
    }

    fun copySummary() {
        scope.launch {
            DiagExport.copyToClipboard(context, DiagExport.summary(context))
            shell.showToast(res.getString(R.string.debug_summary_copied_toast), Symbols.CHECK_CIRCLE)
        }
    }

    fun clearLogs() {
        scope.launch {
            withContext(Dispatchers.IO) {
                DiagLog.clear()
                DiagExport.clearShared(context)
            }
            report = null
            reportRun++
            shell.showToast(res.getString(R.string.debug_logs_cleared_toast), Symbols.CHECK_CIRCLE)
        }
    }

    fun stopLab() {
        patternRun++
        patternJob?.cancel()
        patternJob = null
        playing = null
        playback?.stop()
        playback = null
        amplitude = 0
    }

    fun cancelPads() {
        padVibrators.forEach { it.cancel() }
        padVibrators.clear()
        gamepads().forEach { DeviceVibrator.get(it)?.cancel() }
        razer?.level(0)
    }

    fun stopAll() {
        stopLab()
        deviceContinuous = false
        padsContinuous = false
        device?.cancel()
        cancelPads()
    }

    fun updateProfile(edited: RumbleTranslator.Profile) {
        stopLab()
        // An advanced edit keeps the technique and pulse timings of the selected preset
        val updated = edited.withTechniqueOf(profile)
        profile = updated
        activePreset = null
        RumblePreferences.saveCustom(preferences, updated, translatorEnabled)
    }

    fun playPattern(pattern: RumblePattern, selectedProfile: RumbleTranslator.Profile) {
        stopAll()
        val vibrator = device?.takeIf { it.hasVibrator() }
        val kishi = razer?.takeIf { it.ready }
        if (vibrator == null && kishi == null) {
            shell.showToast(res.getString(R.string.debug_no_motor_toast), Symbols.INFO)
            return
        }
        val run = patternRun
        val runPlayback = RumblePlayback(selectedProfile)
        playback = runPlayback
        playing = pattern
        patternJob = scope.launch {
            try {
                playRumblePattern(pattern, runPlayback, vibrator, kishi)
            } finally {
                // A cancelled older pattern must never stop its replacement.
                if (patternRun == run) {
                    runPlayback.stop()
                    playback = null
                    playing = null
                    amplitude = 0
                    patternJob = null
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { playbackState.value?.stop() }
    }
    LaunchedEffect(playback) {
        val activePlayback = playback
        if (activePlayback != null) {
            while (isActive) {
                amplitude = activePlayback.lastAmplitude
                problem = activePlayback.problem
                delay(16)
            }
        }
    }

    // Displays that come and go (a monitor plugged in, an overlay display switched on) and their classification
    var displayChanges by remember { mutableIntStateOf(0) }
    val displays = remember(displayChanges) { DisplayInventory.list(context) }
    val dualScreen = remember(displays) { DualScreen.plan(displays, DualScreen.choiceOf(context)) }
    val companionDim = remember(displays) { CompanionDim.read(com.limelight.shell.platform.PreferenceManager.getDefaultSharedPreferences(context)) }
    DisposableEffect(Unit) {
        val stop = watchDisplays(context) { displayChanges++ }
        onDispose { stop() }
    }
    // Connected and disconnected controllers show up at once
    DisposableEffect(Unit) {
        val stop = watchInputDevices(context) { devices++ }
        onDispose {
            stop()
            device?.cancel()
            cancelPads()
        }
    }
    // Continuous vibration follows the strength while it runs
    LaunchedEffect(deviceContinuous, strength) { if (deviceContinuous) device?.let { rumble(it, strength) } }
    LaunchedEffect(padsContinuous, strength, pads) {
        if (padsContinuous) {
            pads.mapNotNull { DeviceVibrator.get(it)?.takeIf { v -> v.hasVibrator() } }.forEach {
                if (it !in padVibrators) padVibrators.add(it)
                rumble(it, strength)
            }
            razer?.takeIf { it.ready }?.level(strength)
        }
    }
    // A continuous test repeats until it is cancelled, so it must not go on while the app is in the background
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stopAll() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (razer == null) razer = openRazer(context) { devices++ } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        razer?.close()
        razer = null
    }
    DisposableEffect(Unit) { onDispose { razer?.close() } }

    val hasMotor = device?.hasVibrator() == true
    val presetName = activePreset?.label(res) ?: res.getString(R.string.debug_preset_custom)
    val problemText = problem?.text(res)
    val modeName = res.getString(if (translatorEnabled) R.string.debug_mode_translator_on else R.string.debug_mode_translator_off, presetName)
    val stopped = res.getString(R.string.debug_stopped)
    val playingName = playing?.let { res.getString(it.label) } ?: stopped
    val rows = buildList {
        // The system the app runs on (Android; the desktop's operating system), with the platform's own name, icon and text
        val system = systemRow()
        add(DebugRow("android", DebugSection.DEVICE, system.icon, system.name, RowValue.Info(systemVersionLine()),
            res.getString(system.description)))
        add(DebugRow("kernel", DebugSection.DEVICE, Symbols.MEMORY, res.getString(R.string.debug_kernel_label), RowValue.Info(System.getProperty("os.version").orEmpty().substringBefore('-')),
            res.getString(R.string.debug_kernel_description), System.getProperty("os.version")))
        val facts = buildFacts()
        val soc = facts.soc ?: res.getString(R.string.debug_soc_unknown)
        add(DebugRow("model", DebugSection.DEVICE, Symbols.DEVICE_MODEL, res.getString(R.string.debug_model_label), RowValue.Info("${facts.maker} ${facts.model}"),
            res.getString(R.string.debug_model_description), res.getString(R.string.debug_model_details, facts.board, facts.hardware, soc, facts.display)))
        add(DebugRow("motor", DebugSection.DEVICE, Symbols.VIBRATION, res.getString(R.string.debug_motor_label), RowValue.Info(res.getString(if (hasMotor) R.string.debug_yes else R.string.debug_no)),
            res.getString(if (hasMotor) R.string.debug_motor_yes_description else R.string.debug_motor_no_description)))
        displays.forEach { entry ->
            add(DebugRow("display_${entry.facts.id}", DebugSection.DISPLAYS, Symbols.MONITOR, entry.shownName(),
                RowValue.Info(res.getString(entry.role.labelRes())), res.getString(entry.role.descriptionRes()), entry.details() + panelLine(dualScreen, entry.facts.id, companionDim)))
        }
        ShapeSimulatorMenu.rows(shell, tracker, context).forEach {
            add(DebugRow(it.key, DebugSection.SHAPE_SIMULATOR, it.icon, it.label, it.value, it.description, it.details))
        }
        // What a problem report would contain; the panel on the right previews exactly that text
        val logValue = when {
            report == null -> res.getString(R.string.debug_log_reading)
            !DiagLog.enabled && report?.logLines == 0 -> res.getString(R.string.debug_log_off)
            else -> report!!.sizeLabel(res)
        }
        add(DebugRow("diag_log", DebugSection.DIAGNOSTICS, Symbols.DIAGNOSTIC_LOGS, res.getString(R.string.debug_log_label),
            RowValue.Info(logValue, progress = if (report == null) reportProgress else null),
            res.getString(R.string.debug_log_description),
            report?.preview(res) ?: res.getString(R.string.debug_log_preview_reading)))
        // Only in a build with the report service: without it the log leaves the device through Share alone
        if (ReportUploader.shared.enabled) {
            add(DebugRow("diag_report", DebugSection.DIAGNOSTICS, Symbols.REPORT_ISSUE, res.getString(R.string.debug_report_label), RowValue.Action { reportNow(ReportMode.UPLOAD) },
                res.getString(if (tvUploads) R.string.shell_problem_note_upload_tv else R.string.shell_problem_note_upload)))
            add(DebugRow("diag_report_save", DebugSection.DIAGNOSTICS, Symbols.DOWNLOAD, res.getString(R.string.report_save_downloads), RowValue.Action { reportNow(ReportMode.DOWNLOADS) },
                res.getString(if (tvUploads) R.string.debug_report_save_description_tv else R.string.debug_report_save_description)))
        }
        add(DebugRow("diag_share", DebugSection.DIAGNOSTICS, Symbols.SHARE_LOG, res.getString(R.string.debug_share_label), RowValue.Action { shareLog() },
            res.getString(if (tvUploads) R.string.debug_share_description_tv else shareRowDescription)))
        add(DebugRow("diag_copy", DebugSection.DIAGNOSTICS, Symbols.COPY_SUMMARY, res.getString(R.string.debug_copy_label), RowValue.Action { copySummary() },
            res.getString(R.string.debug_copy_description)))
        add(DebugRow("diag_clear", DebugSection.DIAGNOSTICS, Symbols.DELETE, res.getString(R.string.debug_clear_label), RowValue.Action { clearLogs() },
            res.getString(R.string.debug_clear_description)))
        // What the last stream of this session encrypted (the PC decides about video and audio)
        add(DebugRow("stream_encryption", DebugSection.DIAGNOSTICS, Symbols.KEY, res.getString(R.string.stream_encryption_label),
            RowValue.Info(com.limelight.diag.StreamEncryption.last?.text(res) ?: res.getString(R.string.stream_encryption_none)),
            res.getString(R.string.stream_encryption_description)))
        // Debug builds only (the row is never added in a release build): the way to see the crash capture and the report card work
        if (BuildConfig.DEBUG) {
            add(DebugRow("diag_test_crash", DebugSection.DIAGNOSTICS, Symbols.TEST_CRASH, "Trigger test crash", RowValue.Action { // l10n-ignore: debug builds only
                throw IllegalStateException("Test crash from Debug info") // l10n-ignore
            }, "Debug builds only. Crashes DELOS on purpose; the next start offers the problem report, once.")) // l10n-ignore
        }
        // Why an experimental preset is unavailable
        add(DebugRow("cap_vibrators", DebugSection.HAPTICS, Symbols.VIBRATORS, res.getString(R.string.debug_vibrators_label),
            RowValue.Info(if (capabilities.vibratorCount == 1) res.getString(R.string.debug_vibrators_single) else "${capabilities.vibratorCount}"),
            res.getString(R.string.debug_vibrators_description)))
        add(DebugRow("cap_amplitude", DebugSection.HAPTICS, Symbols.AMPLITUDE_SUPPORT, res.getString(R.string.debug_amplitude_label),
            RowValue.Info(res.getString(if (capabilities.amplitudeControl) R.string.debug_yes else R.string.debug_no)), res.getString(R.string.debug_amplitude_description)))
        add(DebugRow("cap_problem", DebugSection.HAPTICS, Symbols.WARNING, res.getString(R.string.debug_last_problem_label),
            RowValue.Info(problemText ?: res.getString(R.string.debug_none)),
            res.getString(R.string.debug_last_problem_description)))
        add(DebugRow("vibrate_once", DebugSection.VIBRATION_TEST, Symbols.DEVICE_VIBRATION, res.getString(R.string.debug_vibrate_once_label), RowValue.Action {
            stopAll()
            device?.let { DeviceVibrator.vibrateOnce(it, 1000) }
        }, res.getString(R.string.debug_vibrate_once_description)).let { if (hasMotor) it else it.copy(description = res.getString(R.string.debug_motor_no_description)) })
        add(DebugRow("vibrate_continuous", DebugSection.VIBRATION_TEST, Symbols.CONTINUOUS, res.getString(R.string.debug_continuous_label), RowValue.Toggle(deviceContinuous) {
            stopAll()
            deviceContinuous = it
        },
            res.getString(R.string.debug_continuous_description)))
        add(DebugRow("strength", DebugSection.VIBRATION_TEST, Symbols.STRENGTH, res.getString(R.string.debug_strength_label), RowValue.Slider(strength, 5, 255, 5, "") { strength = it },
            res.getString(R.string.debug_strength_description)))
        add(DebugRow("rumble_preset", DebugSection.RUMBLE_LAB, Symbols.PRESET, res.getString(R.string.debug_preset_label), RowValue.Info(presetName),
            res.getString(R.string.debug_preset_description),
            res.getString(R.string.debug_preset_details, modeName)))
        RumblePresets.values().forEach { preset ->
            val unavailable = capabilities.unavailableReason(preset.profile.technique)?.text(res)
            if (unavailable != null) {
                add(DebugRow("rumble_preset_${preset.name}", DebugSection.RUMBLE_LAB, preset.icon(), preset.label(res),
                    RowValue.Info(res.getString(R.string.debug_preset_problem)), res.getString(R.string.debug_preset_problem_description, preset.description(res), unavailable), unavailable))
                return@forEach
            }
            add(DebugRow("rumble_preset_${preset.name}", DebugSection.RUMBLE_LAB, preset.icon(), preset.label(res),
                RowValue.Text(res.getString(if (activePreset == preset) R.string.debug_preset_active else R.string.debug_preset_select)) {
                    RumblePreferences.applyPreset(preferences, preset)
                    profile = preset.profile
                    translatorEnabled = preset.enabled
                    activePreset = preset
                    // Pass the selection explicitly: this click still owns the previous composition's callbacks.
                    playPattern(RumblePattern.TEST, if (preset.enabled) preset.profile else RumbleTranslator.ORIGINAL)
                }, if (activePreset == preset && problemText != null) res.getString(R.string.debug_preset_problem_description, preset.description(res), problemText) else preset.description(res)))
        }
        add(DebugRow("rumble_amplitude", DebugSection.RUMBLE_LAB, Symbols.LIVE_AMPLITUDE, res.getString(R.string.debug_live_amplitude_label, presetName), RowValue.Info("$amplitude / 255"),
            res.getString(R.string.debug_live_amplitude_description),
            res.getString(R.string.debug_live_amplitude_details, modeName, playingName)))
        add(DebugRow("rumble_stop", DebugSection.RUMBLE_LAB, Symbols.STOP, res.getString(R.string.debug_stop_label), RowValue.Action { stopAll() },
            res.getString(R.string.debug_stop_description)))
        add(DebugRow("rumble_test", DebugSection.RUMBLE_LAB, Symbols.REPLAY, res.getString(R.string.debug_replay_label), RowValue.Action {
            playPattern(RumblePattern.TEST, if (translatorEnabled) profile else RumbleTranslator.ORIGINAL)
        }, res.getString(RumblePattern.TEST.description)))
        RumblePattern.entries.filter { it != RumblePattern.TEST }.forEach { pattern ->
            add(DebugRow("rumble_pattern_${pattern.name}", DebugSection.RUMBLE_PATTERNS, pattern.icon, res.getString(pattern.label),
                RowValue.Action { playPattern(pattern, if (translatorEnabled) profile else RumbleTranslator.ORIGINAL) }, res.getString(pattern.description),
                res.getString(R.string.debug_pattern_details, amplitude, modeName, playingName)))
        }
        add(DebugRow("rumble_advanced", DebugSection.RUMBLE_ADVANCED, Symbols.ADVANCED, res.getString(R.string.debug_advanced_label), RowValue.Toggle(advancedExpanded) {
            advancedExpanded = it
        }, res.getString(R.string.debug_advanced_description)))
        if (advancedExpanded) {
            add(DebugRow("rumble_enabled", DebugSection.RUMBLE_ADVANCED, Symbols.TRANSLATOR, res.getString(R.string.debug_enabled_label), RowValue.Toggle(translatorEnabled) {
                stopLab()
                translatorEnabled = it
                activePreset = null
                RumblePreferences.saveCustom(preferences, profile, it)
            }, res.getString(R.string.debug_enabled_description)))
            add(DebugRow("rumble_gain", DebugSection.RUMBLE_ADVANCED, Symbols.GAIN, res.getString(R.string.debug_gain_label), RowValue.Slider((profile.gain * 100).roundToInt(), 50, 300, 1, "%") {
                updateProfile(RumbleTranslator.Profile(it / 100f, profile.curve, profile.minAmplitude, profile.kickMs, profile.lowWeight, profile.highWeight, profile.smoothing))
            }, res.getString(R.string.debug_gain_description)))
            add(DebugRow("rumble_curve", DebugSection.RUMBLE_ADVANCED, Symbols.CURVE, res.getString(R.string.debug_curve_label), RowValue.Slider((profile.curve * 100).roundToInt(), 50, 300, 1, "%") {
                updateProfile(RumbleTranslator.Profile(profile.gain, it / 100f, profile.minAmplitude, profile.kickMs, profile.lowWeight, profile.highWeight, profile.smoothing))
            }, res.getString(R.string.debug_curve_description, 100)))
            add(DebugRow("rumble_min", DebugSection.RUMBLE_ADVANCED, Symbols.MIN_AMPLITUDE, res.getString(R.string.debug_min_label), RowValue.Slider(profile.minAmplitude, 0, 255, 1, "") {
                updateProfile(RumbleTranslator.Profile(profile.gain, profile.curve, it, profile.kickMs, profile.lowWeight, profile.highWeight, profile.smoothing))
            }, res.getString(R.string.debug_min_description)))
            add(DebugRow("rumble_kick", DebugSection.RUMBLE_ADVANCED, Symbols.PRESET_KICK, res.getString(R.string.debug_kick_label), RowValue.Slider(profile.kickMs, 0, 120, 1, " ms") {
                updateProfile(RumbleTranslator.Profile(profile.gain, profile.curve, profile.minAmplitude, it, profile.lowWeight, profile.highWeight, profile.smoothing))
            }, res.getString(R.string.debug_kick_description)))
            add(DebugRow("rumble_low", DebugSection.RUMBLE_ADVANCED, Symbols.LOW_WEIGHT, res.getString(R.string.debug_low_label), RowValue.Slider((profile.lowWeight * 100).roundToInt(), 0, 100, 1, "%") {
                updateProfile(RumbleTranslator.Profile(profile.gain, profile.curve, profile.minAmplitude, profile.kickMs, it / 100f, profile.highWeight, profile.smoothing))
            }, res.getString(R.string.debug_low_description)))
            add(DebugRow("rumble_high", DebugSection.RUMBLE_ADVANCED, Symbols.HIGH_WEIGHT, res.getString(R.string.debug_high_label), RowValue.Slider((profile.highWeight * 100).roundToInt(), 0, 100, 1, "%") {
                updateProfile(RumbleTranslator.Profile(profile.gain, profile.curve, profile.minAmplitude, profile.kickMs, profile.lowWeight, it / 100f, profile.smoothing))
            }, res.getString(R.string.debug_high_description)))
            add(DebugRow("rumble_smoothing", DebugSection.RUMBLE_ADVANCED, Symbols.SMOOTHING, res.getString(R.string.debug_smoothing_label), RowValue.Slider((profile.smoothing * 100).roundToInt(), 0, 100, 1, "%") {
                updateProfile(RumbleTranslator.Profile(profile.gain, profile.curve, profile.minAmplitude, profile.kickMs, profile.lowWeight, profile.highWeight, it / 100f))
            }, res.getString(R.string.debug_smoothing_description)))
            add(DebugRow("rumble_reset", DebugSection.RUMBLE_ADVANCED, Symbols.RESET, res.getString(R.string.debug_reset_label), RowValue.Action {
                updateProfile(RumbleTranslator.ORIGINAL)
            }, res.getString(R.string.debug_reset_description)))
        }
        add(DebugRow("osc_preview", DebugSection.ON_SCREEN_CONTROLS, Symbols.JOYSTICK, res.getString(R.string.debug_osc_label), RowValue.Action { shell.navigate(Screen.OscPreview) },
            res.getString(R.string.debug_osc_description)))
        if (pads.isEmpty()) {
            add(DebugRow("no_pads", DebugSection.CONTROLLERS, Symbols.SPORTS_ESPORTS, res.getString(R.string.debug_no_pads_label), RowValue.Info(""),
                res.getString(R.string.debug_no_pads_description)))
        } else {
            pads.forEach { pad ->
                val vibrator = DeviceVibrator.get(pad)
                val kishi = razer?.takeIf { it.drives(pad) }
                val vibrates = vibrator?.hasVibrator() == true || kishi != null
                val sensors = sensors(res, pad)
                val ids = String.format(Locale.ROOT, "%04x:%04x", pad.vendorId, pad.productId)
                add(DebugRow("pad_${pad.id}", DebugSection.CONTROLLERS, Symbols.SPORTS_ESPORTS, pad.name, RowValue.Text(ids) {
                    stopAll()
                    when {
                        kishi != null -> scope.launch {
                            kishi.level(strength)
                            delay(1000)
                            kishi.level(0)
                        }
                        vibrates -> DeviceVibrator.vibrateOnce(vibrator, 1000)
                        else -> shell.showToast(res.getString(R.string.debug_pad_no_vibration_toast, pad.name), Symbols.INFO)
                    }
                },
                    res.getString(if (vibrates) R.string.debug_pad_description_vibrates else R.string.debug_pad_description_silent, ids, "${pad.vendorId}_${pad.productId}", sensors),
                    pad.toString()))
            }
            add(DebugRow("pads_continuous", DebugSection.CONTROLLERS, Symbols.PADS_CONTINUOUS, res.getString(R.string.debug_pads_continuous_label), RowValue.Toggle(padsContinuous) {
                stopAll()
                padsContinuous = it
            },
                res.getString(R.string.debug_pads_continuous_description)))
        }
    }

    var focusedKey by remember { mutableStateOf<String?>(null) }
    val focused = rows.firstOrNull { it.key == focusedKey }
    val navigation = rememberFocusedListNavigation(rows.map { it.key })
    val window = LocalWindowInfo.current
    LaunchedEffect(Unit) {
        snapshotFlow { window.isWindowFocused }.first { it }
        feedback.silenceNextFocus()
        navigation.requester(rows.first().key).requestFocus()
    }
    val k = stage.dpPerPx * LocalDensity.current.density
    val listState = rememberScrollState()
    val compact = stage.shape == StageShape.COMPACT
    val room = SettingsLayout.listRoom(compact) * k
    val bringIntoView = rememberMarginBringIntoView(listState, before = room, after = room, stagePx = k)

    val margin = SettingsLayout.margin(stage)
    val list: @Composable (Modifier) -> Unit = { listModifier ->
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView, com.limelight.shell.ui.LocalEntranceStagger provides com.limelight.shell.ui.rememberEntranceStagger()) {
            // One ring glides between the rows; the host carries the list's weight and viewport (room at the sides for the plate's glow, edges
            // that fade while rows continue behind them), so the ring fades with the rows
            SettingRowList(listModifier.settingListViewport(stage, listState, SettingsLayout.listFade(compact))) {
                Column(
                    Modifier.fillMaxSize().focusedListBoundary(navigation).smoothWheelScrolling(listState).verticalScroll(listState)
                        .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = 14.px, bottom = 140.px),
                    verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px),
                ) {
                    var previous: DebugSection? = null
                    rows.forEach { row ->
                        if (row.section != previous) {
                            val section = row.section
                            key("section-${section.name}") {
                                BasicText((if (section.title == 0) ShapeSimulatorMenu.SECTION_TITLE else stringResource(section.title)).uppercase(Locale.ROOT), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 16.tpx, letterSpacing = .08.em),
                                    modifier = Modifier.padding(start = 26.px, top = SettingsLayout.SECTION_TOP.px, bottom = 2.px))
                            }
                            previous = section
                        }
                        key(row.key) {
                            // Rows on two lines (the panel beside a compact list) leave their description to the panel
                            SettingRow(row.icon, row.label, row.value, Modifier.focusedListRow(navigation, row.key),
                                description = row.description.takeIf { it.length <= 100 && !LocalRowValueUnder.current }, onFocused = { focusedKey = row.key })
                        }
                    }
                }
            }
        }
    }
    // On a dual-screen device the second panel shows the focused row's description and details, large; the list then has the room of the panel (docs/DUAL_SCREEN.md)
    val helpTitle = focused?.label ?: stringResource(R.string.debug_title)
    val helpBody = focused?.description ?: stringResource(R.string.debug_panel_default)
    val help = CompanionHelp(
        identity = focused?.key ?: "debug",
        icon = focused?.icon ?: Symbols.INFO,
        title = helpTitle,
        body = helpBody,
        short = helpShort(null, helpBody, helpTitle),
        value = settingValue(res, focused?.value),
        details = focused?.details,
    )
    PublishCompanionHelp(help)
    val hideDescription = hidesDescription(companionShowsHelp(), help)
    // The settings family's limits: the title at the content area's top, the list and the details above its bottom
    val top = SettingsLayout.area(stage).top
    val bottom = SettingsLayout.bottom(stage)
    val listTop = DebugLayout.compactListTop(stage)
    val rowsTop = listTop + 14f + SettingsLayout.SECTION_HEADING
    // Compact: where the dock would leave fewer than three whole rows the details stand beside the list instead, the rows on two lines
    val beside = compact && !hideDescription && SettingsFit.variant(stage, rowsTop) == SettingsFit.Variant.BESIDE
    // The list is laid out in another parent when the arrangement changes (the shape simulator or the interface size does it live): put the
    // focus back on its row
    val arrangement = when {
        !compact -> SettingsFit.Variant.WIDE
        beside -> SettingsFit.Variant.BESIDE
        else -> SettingsFit.Variant.DOCK
    }
    var arrangementSeen by remember { mutableStateOf(arrangement) }
    LaunchedEffect(arrangement) {
        if (arrangement == arrangementSeen) return@LaunchedEffect
        arrangementSeen = arrangement
        withFrameNanos { }
        withFrameNanos { }
        focusedKey?.let { runCatching { navigation.requester(it).requestFocus() } }
    }
    Box(Modifier.fillMaxSize()) {
        if (beside) {
            // Compact, the details beside the list as on 16:9 (narrower, to the content area's bottom), the rows on two lines
            BasicText(stringResource(R.string.debug_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx),
                modifier = Modifier.offset(margin.px, top.px))
            Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px),
                horizontalArrangement = Arrangement.spacedBy(SettingsFit.PANEL_GAP.px)) {
                CompositionLocalProvider(LocalRowValueUnder provides true) { list(Modifier.weight(1f)) }
                DetailsPanel(focused, Modifier.width(SettingsFit.panelWidth(stage).px).fillMaxHeight())
            }
        } else if (compact) {
            // Compact: the title is smaller and sits under the status bar, the list takes the full width, the details are a dock under it
            BasicText(stringResource(R.string.debug_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx),
                modifier = Modifier.offset(margin.px, top.px))
            Column(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = listTop.px, bottom = bottom.px),
                verticalArrangement = Arrangement.spacedBy(HelpDockLayout.LIST_GAP.px)) {
                list(Modifier.weight(1f).fillMaxWidth())
                if (!hideDescription) {
                    val dockHeight = HelpDockLayout.height(stage.stageHeight, rowsTop, bottom, SettingsLayout.tallRow(stage))
                    val title = stringResource(R.string.debug_title)
                    val panelDefault = stringResource(R.string.debug_panel_default)
                    // One height for the list: the longest of its rows' details, up to the dock's height (HelpDock)
                    HelpDock(Modifier.fillMaxWidth().heightIn(max = dockHeight.px), rows, focused,
                        { row -> DockEntry(row?.icon ?: Symbols.INFO, row?.label ?: title, Triple(row?.key, row?.description, row?.details), false) }) { row ->
                        BasicText(row?.description ?: panelDefault,
                            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.45.em))
                        row?.details?.let {
                            BasicText(it, style = TextStyle(color = colors.text3, fontFamily = FontFamily.Monospace, fontSize = 16.tpx, lineHeight = 1.4.em))
                        }
                    }
                }
            }
        } else {
            BasicText(stringResource(R.string.debug_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx),
                modifier = Modifier.offset(margin.px, top.px))
            Row(Modifier.fillMaxSize().padding(start = margin.px, end = margin.px, top = (top + DebugLayout.TITLE_TO_LIST).px, bottom = bottom.px), horizontalArrangement = Arrangement.spacedBy(56.px)) {
                list(Modifier.weight(1f))
                if (!hideDescription) DetailsPanel(focused, Modifier.width(SettingsFit.widePanel(stage).px))
            }
        }
    }
}

/** The focused row's description and details, scrolled with up / down once focused (like the settings). */
@Composable
private fun DetailsPanel(row: DebugRow?, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(34.px)
    val scroll = rememberScrollState()
    LaunchedEffect(row?.key) { scroll.scrollTo(0) }
    Column(
        modifier.dpadScroll(scroll).focusEffects(onClick = {}, corner = 34f, focusScale = 1f, clickCue = null, press = false)
            .glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).border(1.px, colors.line, shape).smoothWheelScrolling(scroll).verticalScroll(scroll).settingsPanelPadding(),
        verticalArrangement = Arrangement.spacedBy(18.px),
    ) {
        SettingsPanelDisc(row?.icon ?: Symbols.INFO)
        BasicText(row?.label ?: stringResource(R.string.debug_title), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx), modifier = Modifier.padding(top = 8.px))
        BasicText(row?.description ?: stringResource(R.string.debug_panel_default),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx, lineHeight = 1.45.em))
        row?.details?.let {
            BasicText(it, style = TextStyle(color = colors.text3, fontFamily = FontFamily.Monospace, fontSize = 16.tpx, lineHeight = 1.4.em))
        }
    }
}

private fun DisplayRole.labelRes() = when (this) {
    DisplayRole.MAIN -> R.string.debug_display_role_main
    DisplayRole.BUILT_IN_COMPANION -> R.string.debug_display_role_built_in
    DisplayRole.EXTERNAL -> R.string.debug_display_role_external
    DisplayRole.VIRTUAL -> R.string.debug_display_role_virtual
}

private fun DisplayRole.descriptionRes() = when (this) {
    DisplayRole.MAIN -> R.string.debug_display_main_description
    DisplayRole.BUILT_IN_COMPANION -> R.string.debug_display_built_in_description
    DisplayRole.EXTERNAL -> R.string.debug_display_external_description
    DisplayRole.VIRTUAL -> R.string.debug_display_virtual_description
}

/** Fixed host-motor inputs; the shared playback path owns kick and smoothing timing. */
private enum class RumblePattern(val icon: String, @StringRes val label: Int, @StringRes val description: Int) {
    TEST(Symbols.REPLAY, R.string.debug_pattern_test_label, R.string.debug_pattern_test_description),
    STEADY_25(Symbols.PATTERN_STEADY_25, R.string.debug_pattern_steady_25_label, R.string.debug_pattern_steady_25_description),
    STEADY_50(Symbols.PATTERN_STEADY_50, R.string.debug_pattern_steady_50_label, R.string.debug_pattern_steady_50_description),
    STEADY_75(Symbols.PATTERN_STEADY_75, R.string.debug_pattern_steady_75_label, R.string.debug_pattern_steady_75_description),
    STEADY_100(Symbols.PATTERN_STEADY_100, R.string.debug_pattern_steady_100_label, R.string.debug_pattern_steady_100_description),
    RAMP(Symbols.PATTERN_RAMP, R.string.debug_pattern_ramp_label, R.string.debug_pattern_ramp_description),
    TAP_30(Symbols.PATTERN_TAP_30, R.string.debug_pattern_tap_30_label, R.string.debug_pattern_tap_30_description),
    TAP_60(Symbols.PATTERN_TAP_60, R.string.debug_pattern_tap_60_label, R.string.debug_pattern_tap_60_description),
    TAP_100(Symbols.PATTERN_TAP_100, R.string.debug_pattern_tap_100_label, R.string.debug_pattern_tap_100_description),
    HEARTBEAT(Symbols.PATTERN_HEARTBEAT, R.string.debug_pattern_heartbeat_label, R.string.debug_pattern_heartbeat_description),
    EXPLOSION(Symbols.PATTERN_EXPLOSION, R.string.debug_pattern_explosion_label, R.string.debug_pattern_explosion_description),
    FLUTTER(Symbols.PATTERN_FLUTTER, R.string.debug_pattern_flutter_label, R.string.debug_pattern_flutter_description),
}

private suspend fun playRumblePattern(pattern: RumblePattern, playback: RumblePlayback, vibrator: DebugVibrator?, kishi: DebugRazer?) {
    suspend fun hold(percent: Int, milliseconds: Long) {
        val raw = (percent * 65535 / 100).toShort()
        vibrator?.let { playback.single(it, raw, raw) }
        kishi?.hold(playback, raw)
        delay(milliseconds)
    }
    when (pattern) {
        RumblePattern.TEST -> {
            hold(100, 60)
            hold(0, 180)
            hold(50, 1000)
            hold(0, 180)
            for (percent in 0..100 step 5) hold(percent, 25)
            hold(0, 120)
            for (percent in 100 downTo 0 step 5) hold(percent, 35)
        }
        RumblePattern.STEADY_25 -> hold(25, 2000)
        RumblePattern.STEADY_50 -> hold(50, 2000)
        RumblePattern.STEADY_75 -> hold(75, 2000)
        RumblePattern.STEADY_100 -> hold(100, 2000)
        RumblePattern.RAMP -> for (percent in 0..100 step 2) hold(percent, 40)
        RumblePattern.TAP_30, RumblePattern.TAP_60, RumblePattern.TAP_100 -> {
            val duration = when (pattern) {
                RumblePattern.TAP_30 -> 30L
                RumblePattern.TAP_60 -> 60L
                else -> 100L
            }
            repeat(4) {
                hold(100, duration)
                hold(0, 250)
            }
        }
        RumblePattern.HEARTBEAT -> repeat(4) {
            hold(100, 70)
            hold(0, 100)
            hold(100, 100)
            hold(0, 500)
        }
        RumblePattern.EXPLOSION -> for (percent in 100 downTo 0 step 2) hold(percent, 40)
        RumblePattern.FLUTTER -> repeat(20) {
            hold(100, 20)
            hold(0, 40)
        }
    }
}

/** The technical line that says which panel of a dual-screen device a display is (nothing on a single-screen device or for an external display). */
private fun panelLine(plan: PanelPair?, displayId: Int, dim: CompanionDim.Policy): String = when (displayId) {
    plan?.main?.id -> "\npanel: main (shell and stream)" // l10n-ignore
    plan?.companion?.id -> "\npanel: companion" + companionDimLine(dim)
    else -> ""
}

/** The technical line with the idle dimming of the companion screen as the user set it in Settings > Display. */
internal fun companionDimLine(dim: CompanionDim.Policy): String =
    if (dim.enabled) "\ncompanion dimming: On, after ${dim.minutes} min" else "\ncompanion dimming: Off" // l10n-ignore

/** Where Debug info puts its list under the title, which starts at the settings family's content area top ([SettingsLayout.area]). */
internal object DebugLayout {
    const val TITLE_TO_LIST = 106f
    const val COMPACT_TITLE_TO_LIST = 76f

    /** The compact list's top edge. */
    fun compactListTop(stage: com.limelight.shell.ui.StageMetrics): Float = SettingsLayout.area(stage).top + COMPACT_TITLE_TO_LIST
}

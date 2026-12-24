package com.limelight.shell

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.limelight.shell.screens.GameBanner
import com.limelight.shell.screens.CircleIconButton
import com.limelight.shell.screens.GameSettingsLayout
import com.limelight.shell.screens.GameRowHelp
import com.limelight.shell.screens.GameSettingsPanel
import com.limelight.shell.screens.GameTitle
import com.limelight.shell.screens.HeaderTab
import com.limelight.shell.screens.SettingsHeader
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.settings.impact
import com.limelight.shell.system.BatteryStatus
import com.limelight.shell.system.WifiStatus
import com.limelight.shell.ui.BarReach
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.Hint
import com.limelight.shell.ui.HintBar
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LocalRowValueUnder
import com.limelight.shell.ui.SETTING_LIST_ROOM
import com.limelight.shell.ui.SETTING_ROWS
import com.limelight.shell.ui.settingListViewport
import com.limelight.shell.ui.StatusBar
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.RowOverride
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.SettingRow
import com.limelight.shell.ui.SettingRowList
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.focusedListBoundary
import com.limelight.shell.ui.focusedListRow
import com.limelight.shell.ui.px
import com.limelight.shell.ui.rememberFocusedListNavigation
import kotlinx.coroutines.delay

/**
 * Debug builds only: the per-game settings screen's look with fixed data (no PC, no stores): the banner with the placeholder art, the
 * title block, the tabs with their counts, four rows (two custom, with the override marker and the reset affordance) and the panel.
 * `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity --es preview_screen game_settings`
 * with `--ez preview_touch true` (round reset buttons) and `--ez preview_auto true` (the focus steps down the rows 1.2 s apart, then
 * stops on the last one). The D-pad moves the focus; X resets nothing here.
 */
@OptIn(ExperimentalFoundationApi::class)
internal object GameSettingsPreview {
    fun from(intent: Intent): (@Composable () -> Unit)? {
        if (intent.getStringExtra("preview_screen") != "game_settings") return null
        val touch = intent.getBooleanExtra("preview_touch", false)
        val auto = intent.getBooleanExtra("preview_auto", false)
        return { Preview(touch, auto) }
    }

    private val previewValues = mapOf<String, Any>("list_resolution" to "1920x1080", "list_fps" to "120", "seekbar_bitrate_kbps" to 60000,
        "video_format" to "forceh265", "checkbox_sgsr" to true, "list_sgsr_quality" to "sharpen")

    private class Row(val key: String, val label: String, val value: RowValue, val profile: String?, val spec: SettingSpec)

    @Composable
    private fun Preview(touch: Boolean, auto: Boolean) {
        val colors = LocalDelosColors.current
        val rows = remember {
            fun spec(key: String, label: String, kind: SettingKind) =
                SettingSpec(key, label, "The size of the picture the PC renders and encodes.", "c", "s", SettingsTab.STREAM, kind, null)
            listOf(
                Row("res", "Resolution", RowValue.Choice("1280 × 720", {}), "1920 × 1080", spec("list_resolution", "Resolution", SettingKind.CHOICE)),
                Row("fps", "Frame rate", RowValue.Choice("60 FPS", {}), null, spec("list_fps", "Frame rate", SettingKind.CHOICE)),
                Row("br", "Video bitrate", RowValue.Slider(60, 5, 150, 1, " Mbps") {}, "40 Mbps", spec("seekbar_bitrate_kbps", "Video bitrate", SettingKind.SLIDER)),
                Row("codec", "Video codec", RowValue.Choice("HEVC", {}), null, spec("video_format", "Video codec", SettingKind.CHOICE)),
            )
        }
        val navigation = rememberFocusedListNavigation(rows.map { it.key })
        var focused by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) {
            delay(300)
            navigation.requester(rows[0].key).requestFocus()
            if (!auto) return@LaunchedEffect
            for (i in 1 until rows.size) { delay(1200); navigation.requester(rows[i].key).requestFocus() }
        }
        // The screen's bar can show the back button, as the shell's (Screen.barReach)
        val stage = LocalStage.current.copy(barReach = BarReach.BACK)
        val headTop = GameSettingsLayout.headTop(stage)
        // The screen's own arrangement (GameSettingsLayout.arrangement): the same list and help on every shape
        val a = GameSettingsLayout.arrangement(stage, hideDescription = false)
        val scroll = rememberScrollState()
        val dockShown = remember { mutableIntStateOf(0) }
        Box(Modifier.fillMaxSize().background(colors.bg)) {
            CompositionLocalProvider(LocalFocusTracker provides remember { FocusTracker() }, LocalStage provides stage) {
                GameBanner(GameArt("preview", 210f, 245f, Symbols.SPORTS_ESPORTS), null, 0)
                SettingsHeader(headTop, listOf(HeaderTab(Symbols.CAST, "Stream", 2), HeaderTab(Symbols.MONITOR, "Display")), 0, {},
                    title = { GameTitle("Gaming PC", "Elden Ring", Modifier) }, height = GameSettingsLayout.headHeight(stage)) {
                    CircleIconButton(Symbols.RESET, "Reset all", Modifier.size(SettingsLayout.searchSize(stage).px)) {}
                }
                Box(Modifier.fillMaxSize().padding(top = a.listTop.px)) {
                    CompositionLocalProvider(LocalRowValueUnder provides a.beside) {
                        SettingRowList(a.listBox(dockShown).fillMaxHeight()
                            .settingListViewport(stage, scroll, SettingsLayout.listFade(a.compact))) {
                            Column(Modifier.fillMaxSize().focusedListBoundary(navigation).verticalScroll(scroll)
                                .padding(start = (18f + SETTING_LIST_ROOM).px, end = (18f + SETTING_LIST_ROOM).px, top = a.listInnerTop.px, bottom = 140.px),
                                verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
                                rows.forEachIndexed { i, row ->
                                    SettingRow(Symbols.SETTINGS, row.label, row.value, Modifier.focusedListRow(navigation, row.key),
                                        description = "From profile".takeIf { row.profile == null && !a.compact },
                                        override = row.profile?.let { RowOverride("Profile: $it", touch) {} },
                                        impact = impact(row.spec.key, previewValues),
                                        onFocused = { focused = i })
                                }
                            }
                        }
                    }
                    val row = rows[focused]
                    GameSettingsPanel(
                        a.panel(this, stage, dockShown),
                        game = "Elden Ring", focused = row.spec, isCustom = row.profile != null, touch = touch,
                        currentLabel = "60 FPS", profileLabel = row.profile, detail = row.spec.description, tabCustom = listOf(2, 0, 0, 0),
                        dock = a.compact && !a.beside,
                        dockRows = rows.map { GameRowHelp(it.spec, it.profile != null, "60 FPS", it.profile, it.spec.description, null, impact(it.spec.key, previewValues) != null) },
                    )
                }
                // The persistent status bar (its back button without a controller) and hint bar of the app, as the shell draws them here
                com.limelight.shell.ui.ZoomedBar { StatusBar(null, null, false, WifiStatus(3), BatteryStatus(.8f, false), "21:08", onBack = {}) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    com.limelight.shell.ui.ZoomedBar {
                        HintBar(listOf(Hint(Glyph.L1, "Previous tab"), Hint(Glyph.R1, "Next tab"), Hint(Glyph.A, "Change"),
                            Hint(Glyph.X, "Reset to profile", "Reset"), Hint(Glyph.B, "Back")), note = null)
                    }
                }
            }
        }
    }
}

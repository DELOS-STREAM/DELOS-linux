package com.limelight.shell

import kotlinx.coroutines.launch
import android.content.Intent
import android.view.InputDevice
import android.view.KeyEvent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.SystemClock
import android.util.Log
import com.limelight.R
import com.limelight.binding.video.PyroWaveRenderer
import com.limelight.diag.Problem
import com.limelight.diag.ProblemKind
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.companion.PublishCompanionOverlays
import com.limelight.shell.data.ArtworkProgress
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.LocalBoxArt
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.data.LocalIgdbImages
import com.limelight.shell.ps.PsPairStep
import com.limelight.shell.screens.appArt
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.InterfaceSize
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Backdrop
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.HANDOFF_PROGRESS
import com.limelight.shell.ui.LaunchCard
import com.limelight.shell.ui.LaunchScene
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.StreamResultLayer
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.formatLaunchStreamParameters
import com.limelight.shell.ui.textResources
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Debug builds only: the app's screens with fixed fake data (no network, no paired PC, nothing written to the user's profile data), for the
 * layout script that screenshots every screen in many window shapes (`tools/layout/screens.txt` lists every id with its extras). Started with
 * `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity --es preview_screen <name> [--es preview_state <variant>]`
 * where `<name>` is one of:
 * - `home`: the real shell on Home, with 12 fake games of GAMING-PC (one running, one last played, two more hidden) whose covers are the placeholder art.
 *   `--es preview_state loading|no_pc|offline`: Home's messages instead of the games (GAMING-PC's list not read yet, no PC paired, the PC offline).
 * - `overview`: Home with the game overview of Hades (the focused, last played game; its story is long), opened by the D-pad Down 3 s after the
 *   start. `--es preview_section about|media|details|streaming|links|similar` focuses that section once it has settled (the page scrolls to it);
 *   `--ez preview_story true` opens About's story.
 * - `artwork`: the Artwork screen of Hades, with fixed choices for every kind. `artwork_filter`: the same with its filter sheet (Y 3 s after the start).
 * - `settings` (`--es preview_tab stream|display|audio|controls|appearance|covers|devices|about`), `settings_search`, `debug_info`,
 *   `device_details`, `profile`: the real Settings (on that tab), its search, Debug info, Device details and Profile screens.
 * - `row_picker`: Settings with the popup of a row (`--es preview_state options`: the resolution's list; `slider`: the bitrate's slider),
 *   opened by Options (Start) 3 s after the start, as a tap opens it. `button_capture`: Settings → Controls recording the menu buttons.
 * - `benchmark` (`--es preview_state result|device|running|cannot`): the device benchmark with a fixed result (four sizes in SDR and HDR) on
 *   its result or device slide, the running page held at 60 %, or the page of a device that cannot run it; nothing is measured.
 * - `game_options`: the real per-game settings screen of Hades (`game_settings` is the older component preview).
 * - `devices`: the Devices screen with GAMING-PC (online, connected), LIVING-ROOM-PC (asleep), ATTIC-PC (offline, no MAC address, no known pair state) and a PC with a very long name (online); the
 *   fifth fake PC, STUDY-LAPTOP, is unpaired and therefore not in this list.
 * - `start`: the start screen with three profiles and GAMING-PC as the default PC. `--ez preview_ps true`: its PlayStation side with three
 *   paired consoles (`--es preview_state empty`: none). `ps_model`: the PlayStation side under "Which console?".
 *   `--ei preview_pcs <n>` gives `start`, `devices` and `pair_pc` n paired PCs instead of three (the circle rows that scroll).
 * - `pair`: the pairing screen of STUDY-LAPTOP showing the PIN 4826 and waiting for it to be entered (`--es preview_state otp`: a one-time code from Vibepollo).
 * - `pair_ps --es preview_state searching|none|found|sign_in|internet|pin|pin_typed|done`: the PlayStation pairing's steps with fake consoles
 *   (Find while it searches, with none and with three found; Sign in; internet play's sign-in; the PIN, empty or with five digits typed; Done).
 * - `ps_settings --es preview_tab stream|picture|network|controller|audio|appearance` (`--ez preview_ps4 true` for a PS4): the PlayStation settings.
 * - `start --ez preview_xbox true --es preview_state ready|one|four|many|no_console|trouble|expired_account|loading|setup|no_picture|no_score|no_hours|no_plan|plan_unknown|bare|late_profile|menu`:
 *   the start screen's XBOX side with invented consoles and player ([XboxFakes]); `--ez preview_cloud false`: without the cloud; `--ez preview_cloud_half true`: its cloud half.
 * - `xbox_sign_in --es preview_state code|asking|expired|refused|no_network` (none: the notice before it), `xbox_consoles --es preview_state searching|found|none`,
 *   `xbox_problem --es preview_state off|unreachable|service|sign_in|other_device|cloud|idle|playtime`, `xbox_settings --es preview_tab stream|picture|network|controls|audio|appearance|account`,
 *   `xbox_settings_search`, `loader_xbox`: its other screens.
 * - `xbox_cloud --es preview_state <name>` ([com.limelight.xbox.XboxLibraryFake]): the cloud's games, invented, in one of the library's states;
 *   `--es preview_open filter|start|info|search` with one of its layers or pages, on the game `--ei preview_game <n>` of the list;
 *   `--ez preview_all true`: the whole catalogue; `--es preview_shelf new|leaving|popular|recent`; `--es preview_text <words>`: what is looked for;
 *   `--es preview_keys 20,20,99`: a pad's keys pressed once it stands; `--ez preview_empty true`: a filter nothing matches; `--ei preview_columns <3-6>`: covers a row; `--ez preview_grid true`: the focus in the grid.
 * - `tunnel --es preview_state classic|gates|honeycomb|coaster|equalizer|spiral [--es preview_side pc|playstation|xbox] [--ef preview_time <s>] [--ef preview_progress <0-1>]
 *   [--ef preview_opening <0-1>]`: a launch tunnel standing at one moment, over a grey ground ([TunnelPreview]); `--ez preview_run true`: a whole start from it to the opening,
 *   with `--ez preview_handover true` going on in a second window after two seconds, as the stream's does, and `--ei preview_slow <ms>` as on a GPU
 *   that takes so long for a frame: down to the calm scene. Each `preview_run` begins as on a device never judged; a slow one counts as one slow start.
 * - `tunnel_benchmark [--ei preview_seconds <n>]`: every tunnel at full speed on every side, one line each in the log (`adb logcat -s TunnelBenchmark`).
 * - `phone_key`: the SteamGridDB key from a phone (its QR code, a local page on this device). `osc_preview`: the touch controls preview.
 * - `filter`: the filter modal open over Home, with the genres and themes of the fake library.
 * - `dialog`: a dialog layer (title, message, Pair and Cancel) over Home; `--es preview_state field|password|alternative|search`: the rename
 *   dialog (one field), the one-time code (a PIN and a passphrase), the SteamGridDB key (a password with the phone as the alternative) and the
 *   metadata search.
 * - `portal --es preview_state wake|link|connect`: Start under the portal of waking a PC or testing its link (both cancel with B) or of connecting.
 * - `artwork_progress --es preview_state artwork|metadata`: Home with the download progress bar.
 * - `loader`: the stream launch scene of Hades at a fixed progress and a fixed scene time (no launch); a real second display shows the loader page of a launch in progress.
 * - `result`: the stream result card of a stream that could not start, over the plain background; a real second display shows the problem page of it.
 *   `--es preview_state lost`: a stream whose connection was lost, with blocked ports; `--ez preview_details true` opens its details;
 *   `--ez preview_ps true`: over the PlayStation side.
 * - `side_menu`: the side menu open over Home; `start --ez preview_side_menu true`: over the start screen, whatever its side and state. `home_context`: Home with the game menu of the focused game, opened by the
 *   Start key 3 s after the start. `problem`: Home with the problem report card. `stream_exit`: Home under the exit portal ("Closing Elden Ring").
 * - `boot`, `create_profile` (`--ez preview_editing true`: choosing another avatar for the current profile), `pair_pc`: the first-launch screens,
 *   and the PC pairing list.
 * - `tutorial`: the tutorial (a replay, on its Intro). `--es preview_page input|lesson_<move|back|info|stream|leave>|end` opens a page,
 *   `--es preview_input controller|touch|keyboard|remote` the lessons of that input; `--es preview_run first|returning|replay` (`--ez preview_first
 *   true` is `first`): the first launch's end names the device benchmark (`--ez preview_benchmark_next false` drops that).
 * - Every shell preview takes `--es preview_hint home|game_info`: that first-use hint shows whatever the store says (`home`, `overview`).
 *   `hint --es preview_hint stream|guide|playstation`: the stream's hints over a game scene, for the input in use, laid out by the
 *   stream's own [StreamHintLayer]; `playstation --es preview_state both`: a first PlayStation stream's two hints together;
 *   `--es preview_input controller|keyboard|pointer|touch`: as if that input was used last (a headless emulator has no pad).
 * - `stream_stats` (`preview_state` full|compact, `preview_position` TOP_LEFT|TOP_RIGHT|BOTTOM_LEFT|BOTTOM_RIGHT): the real statistics panel over the game scene, with fixed numbers.
 * - `stream_video`: the stream's own geometry (the video rectangle), see [StreamShapePreview].
 * - `overview_viewer`: the real viewer with public Hades Steam trailers and screenshots (network required).
 * - `update`, `launch`, `volume_hud`, `stream_toast`, `stream_exit_window`: single layers over a background, see [LayerPreviews].
 * Every shell preview takes `--ez preview_menu true`: Options (Start) 3 s after the start, the focused element's context menu (a PC's, a console's),
 * and `--es preview_geranos clean|action|gamepad`: DELOS Geranos on. `settings` and `ps_settings --es preview_row <key>` start on that row, on its subpage;
 * `--es preview_keys <codes>` on them and `game_options` presses keys.
 * Every preview of `ShellActivity` takes `--es preview_theme light` (the light theme instead of the dark one), `--ez preview_reduced true`
 * (reduced motion: the picture stands still) and `--es preview_palette <name>`
 * (`iris`, `rose`, ...); what is drawn over the video also `--es preview_picture white|black`: a plain picture instead of the game scene.
 * All of them but `loader`, `result`, the stream ones and [LayerPreviews] run the real `Shell` in a [PreviewWorld] (docs/GUI.md, "Screen previews");
 * `loader`, `result` and `stream_stats` draw `LaunchScene`, `StreamResultLayer` and `StreamStatsPanel` alone. Any other name is not handled here.
 * Every shell preview takes `--ez preview_film true`: the world of the showcase film ([PreviewFixtures.film]).
 * Every preview of `ShellActivity` takes `--ei preview_interface_size 80…120` and `--es preview_locale <tag>` ([Variant]).
 */
/** `--es preview_input controller|keyboard|pointer|touch` (every preview of the shell): as if that input was used last (an emulator has no pad). */
internal fun previewInput(intent: Intent) {
    intent.getStringExtra("preview_input")?.let { name ->
        com.limelight.shell.ui.InputKind.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let(com.limelight.shell.ui.ControllerGlyphs::preview)
    }
}

/** The interface size a preview's world takes as its profile's ([ScreenPreviews.Variant]); Automatic unless the launch asks for another. */
internal val LocalPreviewSize = androidx.compose.runtime.staticCompositionLocalOf { InterfaceSize.AUTOMATIC }

internal object ScreenPreviews {
    fun from(intent: Intent, @Suppress("UNUSED_PARAMETER") shell: ShellState): (@Composable () -> Unit)? {
        resetHooks()
        PreviewFixtures.film = intent.getBooleanExtra("preview_film", false)
        FirstUseHintPreview.off = PreviewFixtures.film
        PreviewFixtures.pairedPcs = intent.getIntExtra("preview_pcs", 0)
        PreviewFixtures.geranos = intent.getStringExtra("preview_geranos")
        // What the demo of Settings → About shows
        com.limelight.shell.xbox.XboxDebug.demo = { XboxFakes("ready", walk = true) }
        com.limelight.shell.xbox.XboxWorld.previewServers = XboxFakes.servers("all")
        com.limelight.shell.xbox.XboxDebug.demoLibrary = { com.limelight.xbox.XboxLibraryFake(it, "ready") }
        com.limelight.xbox.XboxTransports.factory = com.limelight.xbox.NativeXboxTransport.factory
        val name = intent.getStringExtra("preview_screen")
        if (name == null) {
            // A normal start of a debug build has the XBOX tab with the account, signed in or not (owner, 2026-12-29)
            com.limelight.shell.xbox.XboxDebug.on = com.limelight.xbox.XboxTransports.factory != null
            com.limelight.shell.xbox.XboxDebug.begin()
            return null
        }
        previewInput(intent)
        // The XBOX tab beside another side: what the header does, and that the side itself stays as it is
        if (intent.getBooleanExtra("preview_xbox_tab", false)) {
            com.limelight.shell.xbox.XboxDebug.on = true
            com.limelight.shell.xbox.XboxWorld.preview = XboxFakes("ready")
        }
        val state = intent.getStringExtra("preview_state")
        FirstUseHintPreview.kind = intent.getStringExtra("preview_hint")?.let { k -> com.limelight.shell.ui.HintKind.entries.firstOrNull { it.key == k } }
        val menu = if (intent.getBooleanExtra("preview_menu", false)) listOf(KeyEvent.KEYCODE_BUTTON_START) else emptyList()
        val side = if (intent.getBooleanExtra("preview_side_menu", false)) Layer.Side else null
        fun shellPreview(route: ShellRoute) = shellPreviewOf(ShellRoute(route.layer, route.after, route.presses + menu, route.screen))
        return when (name) {
            "home" -> shellPreview(ShellRoute(after = homeState(state)) { Screen.Home })
            "overview" -> {
                com.limelight.shell.screens.OverviewPreview.section = intent.getStringExtra("preview_section")
                    ?.let { s -> com.limelight.shell.screens.OverviewModel.Section.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } }
                com.limelight.shell.screens.OverviewPreview.storyOpen = intent.getBooleanExtra("preview_story", false)
                shellPreview(ShellRoute(presses = listOf(KeyEvent.KEYCODE_DPAD_DOWN)) { Screen.Home })
            }
            "artwork" -> shellPreview(ShellRoute { world -> artworkScreen(world) })
            "artwork_filter" -> shellPreview(ShellRoute(presses = listOf(KeyEvent.KEYCODE_BUTTON_Y)) { world -> artworkScreen(world) })
            "devices" -> shellPreview(ShellRoute { Screen.Devices })
            "settings" -> shellPreview(ShellRoute(after = settingsTab(intent, PlatformSide.PC), presses = keys(intent)) { Screen.Settings })
            "row_picker" -> shellPreview(ShellRoute(after = {
                it.shell.settings(PlatformSide.PC).open(if (state == "slider") "seekbar_bitrate_kbps" else "list_resolution")
            }, presses = listOf(KeyEvent.KEYCODE_BUTTON_START)) { Screen.Settings })
            "button_capture" -> shellPreview(ShellRoute(after = {
                it.shell.settings(PlatformSide.PC).tab = SettingsTab.CONTROLS
                it.shell.buttonCapture = { buttons -> Log.i("ScreenPreviews", "captured $buttons") }
            }) { Screen.Settings })
            "settings_search" -> shellPreview(ShellRoute { Screen.SettingsSearch })
            "debug_info" -> shellPreview(ShellRoute { Screen.DebugInfo() })
            "device_details" -> shellPreview(ShellRoute { Screen.DeviceDetails() })
            "benchmark" -> {
                val preview = com.limelight.shell.screens.DeviceBenchmarkPreview
                when (state) {
                    "running" -> preview.running = .6f
                    "cannot" -> preview.cannot = true
                    else -> {
                        preview.outcome = benchmarkOutcome()
                        preview.slide = if (state == "device") 1 else 0
                    }
                }
                shellPreview(ShellRoute { Screen.DeviceBenchmark(back = Screen.Start) })
            }
            "profile" -> shellPreview(ShellRoute { Screen.Profile })
            "game_options" -> shellPreview(ShellRoute(presses = keys(intent)) { world -> Screen.GameSettings(world.library.pc, world.library.apps.first { it.name == ARTWORK_GAME }) })
            "start" -> if (intent.getBooleanExtra("preview_xbox", false)) shellPreview(ShellRoute(layer = side ?: Layer.Side.takeIf { state == "menu" }, after = xbox(state, intent)) { Screen.Start })
                else if (intent.getBooleanExtra("preview_ps", false)) shellPreview(ShellRoute(layer = side, after = playStation(consoles = state != "empty")) { Screen.Start })
                else shellPreview(ShellRoute(layer = side) { Screen.Start })
            "ps_model" -> shellPreview(ShellRoute(layer = Layer.PsModel, after = playStation(consoles = true)) { Screen.Start })
            "pair" -> shellPreview(ShellRoute {
                val otp = if (state == "otp") Otp("7395", "correct-horse-battery") else null
                Screen.Pin(PreviewFixtures.STUDY_PC, PreviewFixtures.host(PreviewFixtures.STUDY_PC).name, otp, Screen.Start)
            })
            "pair_ps" -> pairPs(state)
            "ps_settings" -> {
                shellPreview(ShellRoute(after = { playStation(consoles = true)(it); settingsTab(intent, PlatformSide.PLAYSTATION)(it) }) {
                    Screen.PsSettings(ps5 = !intent.getBooleanExtra("preview_ps4", false))
                })
            }
            "xbox_sign_in" -> shellPreview(ShellRoute(after = xbox(state ?: "setup", intent)) {
                val want = if (intent.getBooleanExtra("preview_cloud_entry", false)) com.limelight.shell.xbox.XboxWant.CLOUD else com.limelight.shell.xbox.XboxWant.CONSOLE
                Screen.Xbox(if (state == null) com.limelight.shell.xbox.XboxStep.Notice(want) else com.limelight.shell.xbox.XboxStep.Code(want), back = Screen.Start)
            })
            "xbox_consoles" -> shellPreview(ShellRoute(after = xbox(state ?: "found", intent)) { Screen.Xbox(com.limelight.shell.xbox.XboxStep.Consoles, back = Screen.Start) })
            "xbox_problem" -> shellPreview(ShellRoute(after = xbox("ready", intent)) {
                val problem = com.limelight.shell.xbox.XboxProblem.entries.first { it.name.equals(state ?: "off", ignoreCase = true) }
                Screen.Xbox(com.limelight.shell.xbox.XboxStep.Problem(problem, "Ložnice", "session start · CONSOLE_OFFLINE · HTTP 404"), back = Screen.Start)
            })
            "xbox_settings" -> shellPreview(ShellRoute(after = { world ->
                xbox(state ?: "ready", intent)(world)
                settingsTab(intent, PlatformSide.XBOX)(world)
                val library = com.limelight.xbox.XboxLibraryFake(world.context, "ready")
                // One kept cover, so the row that deletes them shows
                library.state.value.games.firstNotNullOf { it.cover }.let { kotlinx.coroutines.runBlocking { library.picture(it, com.limelight.xbox.CloudPicture.COVER) } }
                com.limelight.shell.xbox.XboxWorld.previewLibrary = library
                // `--es preview_servers later|chosen|gone|refused`; `--es preview_keys 23` on `--es preview_row xbox_server` opens their list
                com.limelight.shell.xbox.XboxWorld.previewServers = XboxFakes.servers(intent.getStringExtra("preview_servers") ?: "all")
            }, presses = keys(intent)) { Screen.XboxSettings() })
            "xbox_settings_search" -> shellPreview(ShellRoute(after = xbox("ready", intent)) { Screen.XboxSettingsSearch })
            "phone_key" -> shellPreview(ShellRoute(after = { it.shell.settings(PlatformSide.PC).tab = SettingsTab.COVERS }) { Screen.PhoneKey })
            "report_code" -> shellPreview(ShellRoute {
                val link = "https://reports.example/r/AbCdEfGhIjKlMnOpQrStUv"
                val code = if (state == "log") link else com.limelight.diag.IssueUrl.forCode("?title=Crash%3A%20IllegalStateException&area=Other", link)
                Screen.ReportCode(com.limelight.diag.ReportCode(code, draft = state != "log"), back = Screen.DebugInfo())
            })
            "osc_preview" -> shellPreview(ShellRoute { Screen.OscPreview(Screen.DebugInfo()) })
            "filter" -> shellPreview(ShellRoute(layer = Layer.Filters) { Screen.Home })
            "dialog" -> shellPreview(ShellRoute(after = { it.shell.openLayer(Layer.Dialog(dialog(it, state)), FocusTracker()) }) { Screen.Home })
            "side_menu" -> shellPreview(ShellRoute(layer = Layer.Side) { Screen.Home })
            "home_context" -> shellPreview(ShellRoute(presses = listOf(KeyEvent.KEYCODE_BUTTON_START)) { Screen.Home })
            "problem" -> shellPreview(ShellRoute(after = { it.shell.problem = PROBLEM }) { Screen.Home })
            "stream_exit" -> shellPreview(ShellRoute(after = { it.shell.portal = PORTAL }) { Screen.Home })
            "portal" -> shellPreview(ShellRoute(after = { it.shell.portal = portal(it, state) }) { Screen.Start })
            "artwork_progress" -> shellPreview(ShellRoute(after = {
                if (state == "metadata") it.metadata.progress.value = ArtworkProgress(3, 14) else it.artwork.progress.value = ArtworkProgress(7, 14)
            }) { Screen.Home })
            "boot" -> shellPreview(ShellRoute { Screen.Boot() })
            "create_profile" -> shellPreview(ShellRoute {
                if (intent.getBooleanExtra("preview_editing", false)) Screen.CreateProfile(editing = true, back = Screen.Profile)
                else Screen.CreateProfile(editing = false, back = Screen.Boot())
            })
            "tutorial" -> {
                val run = intent.getStringExtra("preview_run")?.let { r -> com.limelight.shell.screens.TutorialRun.entries.firstOrNull { it.name.equals(r, ignoreCase = true) } }
                    ?: if (intent.getBooleanExtra("preview_first", false)) com.limelight.shell.screens.TutorialRun.FIRST else com.limelight.shell.screens.TutorialRun.REPLAY
                val tutorial = com.limelight.shell.screens.TutorialPreview
                tutorial.page = intent.getStringExtra("preview_page")
                tutorial.input = intent.getStringExtra("preview_input")
                tutorial.benchmarkNext = intent.getBooleanExtra("preview_benchmark_next", run == com.limelight.shell.screens.TutorialRun.FIRST)
                shellPreview(ShellRoute { Screen.Tutorial(back = if (run == com.limelight.shell.screens.TutorialRun.FIRST) null else Screen.Settings, run = run) })
            }
            "hint" -> {
                val kind = FirstUseHintPreview.kind;
                { StreamHintPreview(kind ?: com.limelight.shell.ui.HintKind.STREAM, both = state == "both") }
            }
            "pair_pc" -> shellPreview(ShellRoute { Screen.PairPc(back = Screen.Start) })
            "loader" -> loaderPreview
            "loader_ps" -> { { ConsoleLoaderPreview(com.limelight.shell.side.PlatformSide.PLAYSTATION) } }
            "tunnel" -> { { TunnelPreview(intent) } }
            "tunnel_benchmark" -> { { TunnelBenchmark(intent.getIntExtra("preview_seconds", 10)) } }
            "xbox_cloud" -> xboxCloud(state, intent)
            "loader_xbox" -> { { ConsoleLoaderPreview(com.limelight.shell.side.PlatformSide.XBOX) } }
            "result" -> {
                val lost = state == "lost"
                val details = intent.getBooleanExtra("preview_details", false)
                com.limelight.shell.side.ShellSide.set(if (intent.getBooleanExtra("preview_ps", false)) com.limelight.shell.side.PlatformSide.PLAYSTATION else com.limelight.shell.side.PlatformSide.PC)
                ({ ResultPreview(lost, details) })
            }
            "stream_stats" -> StatsPreview.from(intent)
            "stream_video" -> StreamShapePreview.from(intent)
            "overview_viewer" -> { { PreviewTheme { _, _ -> OverviewViewerPreview(intent, shell) } } }
            else -> LayerPreviews.from(intent)
        }
    }

    /**
     * Draws [content] at the interface size of `--ei preview_interface_size 80…120` (any value, kept on the setting's steps, 100 Automatic)
     * instead of the profile's (a stage of its own inside the window's; the previews' worlds take it as their profile's size), and in the app
     * language of `--es preview_locale <tag>` (`cs`, `de`, `es`, `fr`, `ja`, `ko`, `pt-BR`, `uk`, `zh-CN`, `en`) instead of the chosen one:
     * the activity's context with resources of that locale, for this window only; nothing is saved.
     */
    @Composable
    fun Variant(intent: Intent, content: @Composable () -> Unit) {
        val colors = remember(intent) {
            val palette = intent.getStringExtra("preview_palette")?.let { name -> com.limelight.shell.settings.Palette.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
            PreviewFixtures.look = Appearance(dark = intent.getStringExtra("preview_theme") != "light", palette = palette ?: com.limelight.shell.settings.Palette.DELOS,
                reducedMotion = intent.getBooleanExtra("preview_reduced", false))
            PreviewFixtures.picture = when (intent.getStringExtra("preview_picture")) {
                "white" -> androidx.compose.ui.graphics.Color.White
                "black" -> androidx.compose.ui.graphics.Color.Black
                else -> null
            }
            delosColors(PreviewFixtures.look, null)
        }
        CompositionLocalProvider(LocalDelosColors provides colors) { SizeAndLanguage(intent, content) }
    }

    /** What is drawn over the video, in the colours a stream of the preview's appearance gives it. */
    @Composable
    internal fun OverVideo(content: @Composable (DelosColors) -> Unit) {
        val colors = remember { com.limelight.shell.ui.overVideoColors(PreviewFixtures.look, null, com.limelight.shell.side.PlatformSide.PC) }
        CompositionLocalProvider(LocalDelosColors provides colors) { content(colors) }
    }

    @Composable
    private fun SizeAndLanguage(intent: Intent, content: @Composable () -> Unit) {
        val asked = intent.getIntExtra("preview_interface_size", 0)
        val scaled: @Composable () -> Unit = {
            if (asked <= 0) content() else {
                val size = InterfaceSize.read(asked)
                CompositionLocalProvider(LocalPreviewSize provides size) { Stage(InterfaceSize.factor(size), content) }
            }
        }
        val tag = intent.getStringExtra("preview_locale")?.takeIf { it.isNotBlank() } ?: return scaled()
        val base = LocalContext.current
        val current = androidx.compose.ui.platform.LocalConfiguration.current
        val localized = remember(base, current, tag) {
            val configuration = android.content.res.Configuration(current).apply { setLocales(android.os.LocaleList.forLanguageTags(tag)) }
            val resources = base.createConfigurationContext(configuration).resources
            object : android.content.ContextWrapper(base) {
                override fun getResources(): android.content.res.Resources = resources
            }
        }
        CompositionLocalProvider(
            LocalContext provides localized, androidx.compose.ui.platform.LocalConfiguration provides localized.resources.configuration,
            androidx.compose.ui.platform.LocalResources provides localized.resources,
        ) { scaled() }
    }

    /** The debug hooks of the real screens back to their defaults: each start chooses its own (a normal start none). */
    private fun resetHooks() {
        com.limelight.shell.screens.DeviceBenchmarkPreview.apply {
            outcome = null
            slide = 0
            running = null
            cannot = false
        }
        com.limelight.shell.screens.OverviewPreview.apply {
            section = null
            storyOpen = false
        }
        com.limelight.shell.screens.TutorialPreview.apply {
            page = null
            input = null
            benchmarkNext = null
        }
        FirstUseHintPreview.kind = null
        com.limelight.shell.ps.PsPairPreview.search = null
        com.limelight.shell.xbox.XboxWorld.preview = null
        com.limelight.shell.xbox.XboxWorld.previewLibrary = null
        com.limelight.shell.xbox.XboxDebug.cloud = true
        com.limelight.shell.screens.StartFocus.xbox = null
    }

    private const val ARTWORK_GAME = "Hades"

    private fun artworkScreen(world: PreviewWorld) = Screen.Artwork(world.library.pc, world.library.apps.first { it.name == ARTWORK_GAME })

    /** Home's states besides the games: GAMING-PC's list not read yet (the PC with the long name, online, has none), no PC, the PC offline. */
    private fun homeState(state: String?): (PreviewWorld) -> Unit = { world ->
        when (state) {
            "loading" -> world.repo.selectPc("preview-pc-workstation")
            "offline" -> world.repo.selectPc("preview-pc-living")
            "no_pc" -> world.forgetPcs()
        }
    }

    private fun settingsTab(intent: Intent, side: PlatformSide): (PreviewWorld) -> Unit = { world ->
        intent.getStringExtra("preview_tab")?.let { tab -> SettingsTab.entries.firstOrNull { it.name.equals(tab, ignoreCase = true) } }
            ?.let { world.shell.settings(side).tab = it }
        intent.getStringExtra("preview_row")?.let(world.shell.settings(side)::open)
    }

    /** `--es preview_keys 103,23`: the key codes pressed one after the other once the screen is in. */
    private fun keys(intent: Intent): List<Int> = intent.getStringExtra("preview_keys")?.split(',')?.map { it.trim().toInt() }.orEmpty()

    /**
     * The XBOX side with the fixtures of [state] ([XboxFakes]); `--ez preview_cloud false`: as a build without the cloud shows it;
     * `--ez preview_cloud_half true`: its cloud half;
     * `--es preview_focus <key>` (a console's id, `add`, `game_pass`, `settings`) puts the focus there.
     */
    private fun xbox(state: String?, intent: Intent): (PreviewWorld) -> Unit = {
        com.limelight.shell.xbox.XboxDebug.on = true
        com.limelight.shell.xbox.XboxDebug.cloud = intent.getBooleanExtra("preview_cloud", true)
        com.limelight.shell.xbox.XboxWorld.preview = XboxFakes(state)
        com.limelight.shell.screens.StartFocus.xbox = intent.getStringExtra("preview_focus")
        com.limelight.shell.xbox.XboxHalves.reset()
        com.limelight.shell.xbox.XboxHalves.cloud = intent.getBooleanExtra("preview_cloud_half", false)
        com.limelight.shell.side.ShellSide.set(com.limelight.shell.side.PlatformSide.XBOX)
    }

    /** The cloud's page with an invented library ([com.limelight.xbox.XboxLibraryFake]). */
    private fun xboxCloud(state: String?, intent: Intent): @Composable () -> Unit {
        val open = intent.getStringExtra("preview_open")
        var game: com.limelight.xbox.CloudGame? = null
        return shellPreviewOf(ShellRoute(after = { world ->
            // `--es preview_consoles none|one|asleep|off|two|five`, `--es preview_installed yes|no|unknown|some`: the ways to play a game
            val consoles = XboxFakes.ways(intent.getStringExtra("preview_consoles") ?: "one")
            xbox("ready", intent)(world)
            com.limelight.shell.xbox.XboxWorld.preview = consoles
            com.limelight.shell.xbox.XboxWorld.previewGames = XboxFakes.games(consoles, intent.getStringExtra("preview_installed") ?: "yes")
            val library = com.limelight.xbox.XboxLibraryFake(world.context, state)
            com.limelight.shell.xbox.XboxWorld.previewLibrary = library
            kotlinx.coroutines.MainScope().launch { library.run() }
            val locale = world.context.resources.configuration.locales[0]
            val page = com.limelight.shell.xbox.XboxCloudState.of(world.context, library, locale)
            intent.getIntExtra("preview_columns", 0).takeIf { it > 0 }?.let { n -> listOf("wide", "compact", "narrow", "flat").forEach { page.setColumns(it, n) } }
            page.filter { filter ->
                filter.copy(everything = intent.getBooleanExtra("preview_all", false),
                    shelf = intent.getStringExtra("preview_shelf")?.let { com.limelight.shell.xbox.CloudShelf.valueOf(it.uppercase()) } ?: filter.shelf,
                    touch = intent.getBooleanExtra("preview_empty", false), genres = if (intent.getBooleanExtra("preview_empty", false)) setOf("?") else emptySet())
            }
            if (intent.hasExtra("preview_game") || intent.getBooleanExtra("preview_grid", false)) {
                page.zone = com.limelight.shell.xbox.CloudZone.GRID
                page.focused = page.page.games.getOrNull(intent.getIntExtra("preview_game", 0))?.id
            }
            game = page.page.games.firstOrNull { it.id == page.focused } ?: page.page.games.firstOrNull()
            when (open) {
                "search" -> page.search(intent.getStringExtra("preview_text").orEmpty())
                "info" -> page.info = game
                "filter" -> world.shell.openLayer(Layer.XboxCloud(com.limelight.shell.xbox.XboxCloudSheet.Filter), FocusTracker())
                "start" -> game?.let { world.shell.openLayer(Layer.XboxCloud(com.limelight.shell.xbox.XboxCloudSheet.Start(it, null)), FocusTracker()) }
            }
        }, presses = keys(intent)) { Screen.XboxCloud })
    }

    /** The PlayStation side of the start screen (PlayStation colours), with the fake consoles paired or none. */
    private fun playStation(consoles: Boolean): (PreviewWorld) -> Unit = { world ->
        if (consoles) world.pairConsoles()
        com.limelight.shell.side.ShellSide.set(com.limelight.shell.side.PlatformSide.PLAYSTATION)
    }

    private fun pairPs(state: String?): @Composable () -> Unit {
        val ps5 = PreviewFixtures.PS_HOSTS.first()
        val step = when (state) {
            "sign_in" -> PsPairStep.SignIn(ps5)
            "internet" -> PsPairStep.InternetSignIn
            "pin", "pin_typed" -> PsPairStep.Pin(ps5, "AAAAAAAAAAA=")
            "done" -> PsPairStep.Done(PreviewFixtures.PS_HOSTS.last().name!!, "020000005003")
            else -> PsPairStep.Find
        }
        com.limelight.shell.ps.PsPairPreview.search = when (state) {
            "none" -> ({ emptyList() })
            "found" -> ({ PreviewFixtures.PS_HOSTS })
            else -> ({ awaitCancellation() })
        }
        // Digits typed on a keyboard go into the PIN's boxes; five of the eight, so it does not pair
        val presses = if (state == "pin_typed") listOf(KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_1) else emptyList()
        return shellPreviewOf(ShellRoute(after = playStation(consoles = false), presses = presses) {
            Screen.PairPs(step, back = if (step is PsPairStep.InternetSignIn) Screen.PsSettings(ps5 = true, row = com.limelight.ps.PsPrefs.INTERNET_PLAY) else Screen.Start)
        })
    }

    /** The dialogs with fields, as the screens open them (the same titles, notes, fields and buttons). */
    private fun dialog(world: PreviewWorld, state: String?): DialogSpec {
        val res = world.context.resources
        val longName = PreviewFixtures.HOSTS.first { it.uuid == "preview-pc-workstation" }.name
        return when (state) {
            "field" -> DialogSpec(
                res.getString(R.string.devices_rename_title), res.getString(R.string.devices_rename_note, longName),
                listOf(DialogField(Symbols.EDIT, initial = longName.take(24), maxLength = 24)), res.getString(R.string.devices_rename_action),
            ) { true }
            "password" -> DialogSpec(
                res.getString(R.string.pairing_otp_title), res.getString(R.string.pairing_otp_note),
                listOf(
                    DialogField(Symbols.DIALPAD, placeholder = res.getString(R.string.pairing_otp_pin_hint), keyboard = androidx.compose.ui.text.input.KeyboardType.NumberPassword, maxLength = 4),
                    DialogField(Symbols.PASSWORD, placeholder = res.getString(R.string.pairing_otp_passphrase_hint), password = true, maxLength = 64),
                ),
                res.getString(R.string.pairing_otp_action),
            ) { true }
            "alternative" -> DialogSpec(
                res.getString(R.string.settings_native_sgdb_key_title), res.getString(R.string.settings_native_sgdb_key_note),
                listOf(DialogField(Symbols.KEY, "0123456789abcdef0123456789abcdef", res.getString(R.string.settings_native_sgdb_key_placeholder), password = true, maxLength = 64)),
                res.getString(R.string.settings_native_sgdb_key_save),
                DialogAlternative(Symbols.QR_CODE, res.getString(R.string.phone_key_action)) {},
            ) { true }
            "search" -> DialogSpec(
                res.getString(R.string.metadata_search_title), res.getString(R.string.metadata_search_note),
                listOf(DialogField(Symbols.SEARCH, "The Witcher 3: Wild Hunt – Game of the Year Edition", res.getString(R.string.metadata_search_hint), maxLength = 100)),
                res.getString(R.string.metadata_search_action),
            ) { true }
            else -> DIALOG
        }
    }

    /** The portals of a PC: waking it and testing its link cancel with B; connecting does not. The PC has the long name. */
    private fun portal(world: PreviewWorld, state: String?): Portal {
        val res = world.context.resources
        val pc = PreviewFixtures.HOSTS.first { it.uuid == "preview-pc-workstation" }.name
        return when (state) {
            "wake" -> Portal(2, Symbols.WAKE, res.getString(R.string.devices_portal_waking_title, pc), res.getString(R.string.devices_portal_waking_note, "B"), cancellable = true)
            "link" -> Portal(2, Symbols.LINK_TEST, res.getString(R.string.devices_link_portal_title, pc),
                res.getString(R.string.devices_link_portal_start, com.limelight.shell.link.LinkTransport.WIFI.label(res), "B"), cancellable = true)
            else -> Portal(2, Symbols.DESKTOP_WINDOWS, res.getString(R.string.devices_portal_connecting_title, pc), res.getString(R.string.devices_portal_connecting_note), cancellable = false)
        }
    }

    private val DIALOG = DialogSpec(
        "Pair with GAMING-PC?",
        "Delos will ask GAMING-PC to start pairing. Enter the PIN that Delos shows on that PC to finish.",
        emptyList(), "Pair",
    ) { true }

    private val PROBLEM = Problem("preview-problem", ProblemKind.NATIVE_CRASH, PreviewFixtures.NOW, "SIGSEGV (SEGV_MAPERR)", "", viaExitRecord = true)

    private val PORTAL = Portal(1, Symbols.POWER_SETTINGS_NEW, "Closing Elden Ring", "GAMING-PC", cancellable = false)

    private fun shellPreviewOf(route: ShellRoute): @Composable () -> Unit = {
        // The native Vulkan probe behind Settings' capabilities dies with SIGILL on the layout emulator (SwiftShader): say "no PyroWave" up front
        remember {
            runCatching { PyroWaveRenderer::class.java.getDeclaredField("available").apply { isAccessible = true }.set(null, false) }
        }
        ShellPreview(route)
    }

    private val loaderPreview: @Composable () -> Unit = { LoaderPreview() }

    /** The scene time of the launch scene: where its tunnel has settled into the cruise. */
    private const val LOADER_SECONDS = 3f

    /** A key pressed and released by a pad ([code] a digit: by a keyboard), as the activity receives it from the system. */
    private fun press(activity: android.app.Activity, code: Int) {
        val source = if (code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) InputDevice.SOURCE_KEYBOARD else InputDevice.SOURCE_GAMEPAD
        val now = SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, -1, 0, 0, source))
        activity.dispatchKeyEvent(KeyEvent(now, now + 60, KeyEvent.ACTION_UP, code, 0, 0, -1, 0, 0, source))
    }

    /** The real shell, fed by a [PreviewWorld]: its repository, stores, appearance and profiles, and a [ShellState] that starts on the route. */
    @Composable
    private fun ShellPreview(route: ShellRoute) {
        val base = LocalContext.current
        val activity = LocalActivity.current ?: return
        val size = LocalPreviewSize.current
        val world = remember(route) { PreviewWorld(base, activity, route, size) }
        DisposableEffect(world) {
            (activity as? ShellActivity)?.prepareTextEntry(world.shell.textEntry)
            CompanionPreview.liveShell = world.shell // the companion window of a real second display follows this shell
            CompanionPreview.liveAppearance = world.appearanceStore.appearance // and its theme, palette and scale
            onDispose {
                if (CompanionPreview.liveShell === world.shell) {
                    CompanionPreview.liveShell = null
                    CompanionPreview.liveAppearance = null
                }
                world.close()
            }
        }
        LaunchedEffect(world) {
            if (route.presses.isEmpty()) return@LaunchedEffect
            delay(3000)
            // An emulator has no pad: the pressed keys must not turn the shown input over to touch
            val pad = com.limelight.shell.ui.ControllerGlyphs.kind == com.limelight.shell.ui.InputKind.CONTROLLER
            route.presses.forEach { code ->
                press(activity, code)
                if (pad) com.limelight.shell.ui.ControllerGlyphs.preview(com.limelight.shell.ui.InputKind.CONTROLLER)
                delay(500)
            }
        }
        val appearance by world.appearanceStore.appearance.collectAsStateWithLifecycle()
        // A console's side and its screens are in its own colours, as the activity's theme draws them
        val side = com.limelight.shell.side.ShellSide.preview
        var lastSide by remember { mutableStateOf(side) }
        val sideSwitch = side != lastSide
        androidx.compose.runtime.SideEffect { lastSide = side }
        val colors = com.limelight.shell.ui.animateDelosColors(remember(appearance, side) { side.colors(appearance, null) },
            animate = !sideSwitch && !com.limelight.shell.ui.TvLook.on)
        CompositionLocalProvider(
            LocalContext provides world.context, LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion,
            com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma,
            LocalBoxArt provides world.boxArt, LocalArtwork provides world.artwork, LocalGameMetadata provides world.metadata,
            LocalIgdbImages provides world.igdbImages,
        ) {
            // The activity's own GlobalKeys has no listener in a preview: the shell's global keys (L1 / R1, X, Y, Start, Select) reach the world's
            // here, so `adb shell input keyevent` (and a controller) can switch tabs and open the filter sheets of a previewed screen
            Box(Modifier.fillMaxSize().onPreviewKeyEvent { world.keys.dispatch(it.nativeKeyEvent) }) {
                Shell(
                    appearance, world.appearanceStore::update, world.keys, world.repo, world.launcher, world.profiles, world.startupStore,
                    world.setup, world.links, world.results, world.shell, previewProfiles = world.previewProfiles,
                )
            }
        }
    }

    /** The defaults in [PreviewFixtures.look] at the interface size of the window, and the palette they give: what the previews without a world draw in. */
    @Composable
    internal fun PreviewTheme(content: @Composable (Appearance, DelosColors) -> Unit) {
        val size = LocalPreviewSize.current
        val appearance = remember(size) { PreviewFixtures.look.copy(interfaceSize = size) }
        val colors = remember(appearance) { com.limelight.shell.side.ShellSide.preview.colors(appearance, null) }
        CompositionLocalProvider(
            LocalDelosColors provides colors, LocalReducedMotion provides false, LocalFocusTracker provides remember { FocusTracker() },
        ) { content(appearance, colors) }
    }

    @Composable
    private fun LoaderPreview() = PreviewTheme { appearance, colors ->
        val res = textResources()
        val pc = remember { PreviewFixtures.pc(PreviewFixtures.host(PreviewFixtures.ACTIVE_PC)) }
        val app = remember { PreviewFixtures.app(PreviewFixtures.game(ARTWORK_GAME)) }
        val card = remember(res) {
            LaunchCard(1, app.name, StreamLoader.greeting(res, pc.name), appArt(pc, app), null, null, "3840 × 2160 · 60 FPS · HEVC · HDR · 80 Mbps")
        }
        val shell = remember { ShellState(Screen.Home).also { it.pcName = pc.name; it.launch = LaunchRequest(1, pc, app, Intent(), null, null) } }
        CompanionOverlayPreview(shell, appearance, formatLaunchStreamParameters(3840, 2160, "HEVC", 60, hdr = true))
        Box(Modifier.fillMaxSize().background(colors.bg)) {
            LaunchScene(card, stage = null, progress = { HANDOFF_PROGRESS }, opening = { 0f }, clock = { LOADER_SECONDS })
        }
    }

    /**
     * A stream's first-use hint ([kind]: the first stream, the Guide hint after the stream menu's tour, the first PlayStation stream;
     * [both]: the first stream's and the PlayStation one together) over the game scene, laid out by the stream's [StreamHintLayer] in the
     * stream's colours (PlayStation's on a PlayStation stream). The stream menu's tour lives in the menu: `stream_menu --es preview_hint
     * stream_menu`.
     */
    @Composable
    private fun StreamHintPreview(kind: com.limelight.shell.ui.HintKind, both: Boolean) = PreviewTheme { _, _ ->
        val res = textResources()
        val context = com.limelight.shell.platform.LocalContext.current
        val device = rememberTutorialDevice()
        val input = currentTutorialInput()
        val activity = LocalActivity.current as? androidx.activity.ComponentActivity ?: return@PreviewTheme
        Box(Modifier.fillMaxSize()) {
            com.limelight.shell.screens.TutorialGameScreen(Modifier.fillMaxSize(), "")
            val shown = remember(res, input, device, kind, both) {
                buildList {
                    if (kind == com.limelight.shell.ui.HintKind.STREAM || both) add(com.limelight.shell.ui.HintKind.STREAM to streamHint(res, input, device))
                    if (kind == com.limelight.shell.ui.HintKind.GUIDE) guideHint(res, input, device)?.let { add(com.limelight.shell.ui.HintKind.GUIDE to it) }
                    if (kind == com.limelight.shell.ui.HintKind.PLAYSTATION) playStationHint(res, input, device)?.let { add(com.limelight.shell.ui.HintKind.PLAYSTATION to it) }
                    if (kind == com.limelight.shell.ui.HintKind.XBOX) xboxHint(res, input, device)?.let { add(com.limelight.shell.ui.HintKind.XBOX to it) }
                }.toMutableStateList()
            }
            val playStation = kind == com.limelight.shell.ui.HintKind.PLAYSTATION
            OverVideo { colors ->
                CompositionLocalProvider(LocalDelosColors provides if (playStation) com.limelight.shell.ps.playStationColors(dark = true) else colors) {
                    StreamHintLayer(activity, shown) { closed -> shown.removeAll { it.first == closed } }
                }
            }
        }
    }

    /** The loader of a console's stream: its side's palette and elements in the running tunnel (a TV's calm loader with `--ez preview_tv true`). */
    @Composable
    private fun ConsoleLoaderPreview(side: com.limelight.shell.side.PlatformSide) {
        val res = textResources()
        val start = remember { System.nanoTime() }
        val clock = com.limelight.shell.ui.rememberLaunchClock(start)
        val name = if (side == com.limelight.shell.side.PlatformSide.PLAYSTATION) "PS5-113" else "Obývák"
        val card = remember(res) {
            LaunchCard(1, name, StreamLoader.greeting(res, name), com.limelight.shell.ui.GameArt("ps", 220f, 250f, side.deviceIcon, null),
                null, null, formatLaunchStreamParameters(1920, 1080, if (side == com.limelight.shell.side.PlatformSide.XBOX) "H.264" else "HEVC", 60, hdr = false), side = side)
        }
        val colors = remember { side.passageColors(PreviewFixtures.look, null) }
        CompositionLocalProvider(com.limelight.shell.ui.LocalDelosColors provides colors) {
            Box(Modifier.fillMaxSize().background(colors.bg)) {
                LaunchScene(card, stage = res.getStringArray(com.limelight.R.array.stream_loader_lines_ps_wake)[0].format(name),
                    progress = { HANDOFF_PROGRESS }, opening = { 0f }, clock = clock)
            }
        }
    }

    /**
     * The companion window of a real second display for the previews that draw one layer without the shell (`loader`, `result`): [shell] holds what that layer
     * shows (`launch`, `result`), the overlay publisher is the one the real shell calls, and its buttons write a line to the log (`adb logcat -s CompanionPreview`).
     */
    @Composable
    private fun CompanionOverlayPreview(shell: ShellState, appearance: Appearance, launchParameters: String = "") {
        val appearances = remember(appearance) { MutableStateFlow(appearance) }
        DisposableEffect(shell, appearances) {
            CompanionPreview.liveShell = shell
            CompanionPreview.liveAppearance = appearances
            onDispose {
                if (CompanionPreview.liveShell === shell) {
                    CompanionPreview.liveShell = null
                    CompanionPreview.liveAppearance = null
                }
            }
        }
        val log = { what: String -> { Log.i("CompanionPreview", what); Unit } }
        val context = com.limelight.shell.platform.LocalContext.current
        CompositionLocalProvider(LocalShell provides shell, LocalArtwork provides remember(context) { com.limelight.shell.data.ArtworkStore(context) }) {
            PublishCompanionOverlays(
                launchParameters, log("cancel launch"), log("cancel portal"), log("try again"), log("back to library"), log("report"), log("dismiss"),
            )
        }
    }

    /** A stream that could not start, or ([lost]) whose connection was lost with blocked ports; [details] opens its details. */
    @Composable
    private fun ResultPreview(lost: Boolean, details: Boolean) = PreviewTheme { appearance, colors ->
        val res = textResources()
        val haze = rememberHazeState()
        val host = remember { PreviewFixtures.host(PreviewFixtures.ACTIVE_PC) }
        val result = remember(res) {
            if (lost) {
                val text = describeStreamFailure(res, null, MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC, "UDP 47998\nUDP 47999\nUDP 48000\nUDP 48010", portsBlocked = true)
                StreamResult(StreamResultKind.CONNECTION_LOST, text.title, text.sentence, text.details, host.uuid, host.name, PreviewFixtures.game(ARTWORK_GAME).id, ARTWORK_GAME, id = 1L)
            } else StreamResult(
                StreamResultKind.FAILED_TO_START, res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_timeout),
                res.getString(R.string.stream_result_failed_stage, "video stream", 5003) + "\n\n" + res.getString(R.string.stream_result_timeout_details),
                host.uuid, host.name, PreviewFixtures.game(ARTWORK_GAME).id, ARTWORK_GAME, id = 1L,
            )
        }
        val shell = remember(result) { ShellState(Screen.Home).also { it.pcName = host.name; it.result = result } }
        CompanionOverlayPreview(shell, appearance)
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) { Backdrop(appearance, colors, hero = null, animate = false) }
            // The face's float is the one motion that never settles: the preview holds it still, as with reduced motion
            StreamResultLayer(result, haze, reducedMotion = true, onRetry = {}, onBack = {}, detailsOpen = details)
        }
    }
}

/**
 * The `benchmark` preview's finished result: a 1920 × 1080 120 Hz HDR display, a 1080p 60 fps HDR profile, the four resolution
 * classes in SDR and HDR, with costs that grow with the pixels (one of them on the edge, one too slow), so every cell state shows.
 */
private fun benchmarkOutcome(): com.limelight.shell.screens.DeviceBenchmarkOutcome {
    val display = com.limelight.shell.settings.GpuDisplay(3840, 2160, 120f, hdr = true)
    val own = com.limelight.shell.settings.GpuStream(1920, 1080, 60f, hdr = true, pearl = true, pearlMode = true, supersamplingLevel = 1, frameGenMultiplier = 2)
    val plan = com.limelight.shell.settings.DeviceBenchmark.plan(display, own, emptyList(), "16:9")
    val costs = plan.sizes.associate { size ->
        val megapixels = size.outputWidth * size.outputHeight / 1e6f * (if (size.tenBit) 1.2f else 1f)
        size.key() to com.limelight.binding.video.GpuFit.Cost(1.6f * megapixels, 1.1f * megapixels, .3f * megapixels, .4f)
    }
    return com.limelight.shell.screens.DeviceBenchmarkOutcome(plan, display, own, com.limelight.binding.video.GpuFit.Result(costs, com.limelight.binding.video.GpuFit.Slowdown(1.04f, 1.04f, 1.04f, 1.04f)))
}

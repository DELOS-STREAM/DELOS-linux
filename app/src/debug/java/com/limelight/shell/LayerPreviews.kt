package com.limelight.shell

import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.limelight.binding.audio.VolumeRoute
import com.limelight.nvstream.input.HostInput
import com.limelight.shell.screens.appArt
import com.limelight.shell.ui.Backdrop
import com.limelight.shell.ui.LaunchCard
import com.limelight.shell.ui.LaunchOverlay
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.PortalOverlay
import com.limelight.shell.ui.UpdateOfferCard
import com.limelight.shell.ui.VolumeDial
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.update.SemVer
import com.limelight.update.UpdateCandidate
import com.limelight.update.UpdateFailure
import com.limelight.update.UpdateState
import com.limelight.utils.ToastKind
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Debug builds only: single layers of the shell and the stream with fake state, each over the background it is seen on (the shell's
 * backdrop or the drawn game scene), for the layout sweep (`tools/layout/screens.txt`). Started like every screen preview
 * (`--es preview_screen <name>`, routed through [ScreenPreviews]) with:
 * - `update --es preview_state offer|offer_page|permission|downloading|downloading_unknown|verified|installing|failed_<download|too_large|storage|checksum|signature|install>`:
 *   the update offer card of DELOS 1.9.0 in that state (`offer_page`: a release without an install of its own, whose page opens instead).
 * - `launch` (`--ez preview_reduced true`: the calm scene of reduced motion and a TV): the launch overlay of Hades as the shell shows it, with its cancel.
 * - `volume_hud --es preview_state speaker|headphones|bluetooth|muted` (`--ez preview_ps true`: the PlayStation palette): the volume dial
 *   over the game scene where its window sits.
 * - `stream_toast` (`--es preview_kind info|success|warning|error`, `--ei preview_long 1`): the toast of the stream window, the host the
 *   stream draws over the game ([ToastOverlayContent]); `--es preview_state controller|touch|pen|mouse|keyboard`: the notice that the PC does
 *   not allow that input.
 * - `stream_exit_window --es preview_state quit|disconnect` (`--ez preview_ps true`): what the stream's exit window settles on over the game:
 *   the background and the portal ("Closing <game>" or "Back to Delos"); the window itself, its blur of the video and its fade into the
 *   flat background need a real stream.
 */
internal object LayerPreviews {
    fun from(intent: Intent): (@Composable () -> Unit)? {
        val state = intent.getStringExtra("preview_state")
        val ps = intent.getBooleanExtra("preview_ps", false)
        return when (intent.getStringExtra("preview_screen")) {
            "update" -> { { UpdatePreview(state) } }
            "launch" -> {
                val reduced = intent.getBooleanExtra("preview_reduced", false)
                ({ LaunchPreview(reduced) })
            }
            "volume_hud" -> { { VolumePreview(state, ps) } }
            "stream_toast" -> {
                val kind = intent.getStringExtra("preview_kind")
                val long = intent.getIntExtra("preview_long", 0) == 1
                ({ StreamToastPreview(kind, long, HostInput.entries.firstOrNull { it.name.equals(state, ignoreCase = true) }) })
            }
            "stream_exit_window" -> { { StreamExitPreview(quit = state != "disconnect", ps) } }
            else -> null
        }
    }

    private fun candidate(page: Boolean) = UpdateCandidate(
        "v1.9.0", SemVer.parse("1.9.0")!!,
        "Game overview with screenshots and videos, a faster start screen and many fixes.", "delos-1.9.0.apk",
        "https://preview.invalid/delos-1.9.0.apk", 48_234_496L, "0".repeat(64),
        pageUrl = if (page) "https://preview.invalid/releases/v1.9.0" else null,
    )

    private fun updateState(state: String?): UpdateState {
        val c = candidate(state == "offer_page")
        return when {
            state == "permission" -> UpdateState.NeedsPermission(c)
            state == "downloading" -> UpdateState.Downloading(c, 21_495_808L, c.apkSize)
            state == "downloading_unknown" -> UpdateState.Downloading(c, 21_495_808L, -1L)
            state == "verified" -> UpdateState.Verified(c, File("delos-1.9.0.apk"))
            state == "installing" -> UpdateState.Installing(c)
            state != null && state.startsWith("failed_") ->
                UpdateState.Failed(c, UpdateFailure.entries.firstOrNull { it.name.equals(state.removePrefix("failed_"), ignoreCase = true) } ?: UpdateFailure.DOWNLOAD)
            else -> UpdateState.Offer(c)
        }
    }

    @Composable
    private fun UpdatePreview(state: String?) = ScreenPreviews.PreviewTheme { appearance, colors ->
        val haze = rememberHazeState()
        val update = remember(state) { updateState(state) }
        val log = { what: String -> { Log.i("LayerPreviews", what); Unit } }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) { Backdrop(appearance, colors, hero = null, animate = false) }
            UpdateOfferCard(update, haze, reducedMotion = true, onUpdate = log("update"), onAllow = log("allow"), onCancel = log("cancel"),
                onLater = log("later"), onOpenPage = { Log.i("LayerPreviews", "open $it") })
        }
    }

    /** The shell's launch overlay (not only its scene): the card fades in and the ring fills as in a real start, B or the cross cancels. */
    @Composable
    private fun LaunchPreview(reduced: Boolean) = ScreenPreviews.PreviewTheme { appearance, colors ->
        val res = textResources()
        val card = remember(res) {
            val pc = PreviewFixtures.pc(PreviewFixtures.host(PreviewFixtures.ACTIVE_PC))
            val app = PreviewFixtures.app(PreviewFixtures.game("Hades"))
            LaunchCard(1, app.name, StreamLoader.greeting(res, pc.name), appArt(pc, app), null, null, "3840 × 2160 · 60 FPS · HEVC · HDR · 80 Mbps")
        }
        var shown by remember { mutableStateOf<LaunchCard?>(null) }
        LaunchedEffect(card) {
            delay(300)
            shown = card
        }
        Box(Modifier.fillMaxSize()) {
            Backdrop(appearance, colors, hero = null, animate = false)
            LaunchOverlay(shown, reduced, onCancel = {
                Log.i("LayerPreviews", "cancel launch")
                shown = null
            })
        }
    }

    /**
     * The volume dial where `VolumeHud` puts its window (248 stage pixels, centred, at 80 % of the height or above the bottom cutout), on
     * the window's round glass ([VolumeDial] paints its colours).
     */
    @Composable
    private fun VolumePreview(state: String?, ps: Boolean) {
        val stage = LocalStage.current
        val (level, route) = when (state) {
            "headphones" -> 12 to VolumeRoute.HEADPHONES
            "bluetooth" -> 15 to VolumeRoute.BLUETOOTH
            "muted" -> 0 to VolumeRoute.SPEAKER
            else -> 9 to VolumeRoute.SPEAKER
        }
        var glass by remember { mutableStateOf(Color.Transparent to Color.Transparent) }
        val centreY = min(stage.stageHeight * .8f, stage.stageHeight - stage.safe.bottom - (124 + 92))
        Box(Modifier.fillMaxSize()) {
            GameScene()
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = (centreY - 124f).roundToInt().px).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(glass.first, glass.second))),
            ) {
                ScreenPreviews.OverVideo { colors ->
                    VolumeDial(level, (level - 1).coerceAtLeast(0).toFloat(), route, if (ps) com.limelight.shell.side.PlatformSide.PLAYSTATION else com.limelight.shell.side.PlatformSide.PC, colors) { top, bottom -> glass = Color(top) to Color(bottom) }
                }
            }
        }
    }

    @Composable
    private fun StreamToastPreview(kind: String?, long: Boolean, denied: HostInput?) = ScreenPreviews.PreviewTheme { appearance, _ ->
        val res = textResources()
        val session = remember { ToastSession(ShellState(Screen.Start)) }
        LaunchedEffect(session) {
            delay(400)
            val text = if (denied != null) res.getString(denied.denied) else if (long) "This server does not support clipboard sync. Please install or upgrade your server to the latest version of " +
                "Apollo, then restart the stream so that the clipboard can be shared again between the PC and this device."
                else "Screenshot saved to Pictures/DELOS"
            val toastKind = if (denied != null) ToastKind.WARNING else when (kind) {
                "success" -> ToastKind.SUCCESS
                "warning" -> ToastKind.WARNING
                "error" -> ToastKind.ERROR
                else -> ToastKind.INFO
            }
            // As DelosToast shows it, but it stays for the screenshot
            session.state.showToast(text, durationMs = 600_000L, kind = toastKind)
        }
        Box(Modifier.fillMaxSize()) {
            GameScene()
            ScreenPreviews.OverVideo { colors -> ToastOverlayContent(session, appearance, colors, window = null) }
        }
    }

    @Composable
    private fun StreamExitPreview(quit: Boolean, ps: Boolean) = ScreenPreviews.PreviewTheme { appearance, delos ->
        val res = textResources()
        val colors = if (ps) com.limelight.shell.side.PlatformSide.PLAYSTATION.passageColors(appearance, null) else delos
        val portal = remember(res) { StreamExit.portal(quit, StreamExit.label(res, quit, if (ps) null else "Elden Ring"), if (ps) "PS5-113" else "GAMING-PC") }
        androidx.compose.runtime.CompositionLocalProvider(com.limelight.shell.ui.LocalDelosColors provides colors) {
            Box(Modifier.fillMaxSize()) {
                GameScene()
                Backdrop(appearance, colors, hero = null, animate = false)
                PortalOverlay(portal, false, null, appearance.reducedMotion, dim = false)
            }
        }
    }
}

package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.LocalBoxArt
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.data.LocalIgdbImages
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.SystemBarIcons
import com.limelight.shell.platform.SystemTheme
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.animateDelosColors
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.rowFirstNavigation
import com.limelight.shell.ui.systemAccentHue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The shell with its stores and theme: what the Android activity and DELOS for Linux's window both compose. */
@Composable
fun ShellRoot(
    store: AppearanceStore,
    feedback: Feedback,
    keys: GlobalKeys,
    repo: PcRepository,
    boxArt: BoxArtCache,
    artwork: ArtworkStore,
    metadata: GameMetadataStore,
    igdbImages: IgdbImageCache,
    launcher: GameLauncher,
    profiles: ProfileStore,
    startup: StartupStore,
    setup: PcSetup,
    links: MutableStateFlow<ShellLink?>,
    results: MutableStateFlow<StreamResult?>,
    shell: ShellState,
) {
    ShellTheme(store, feedback) { appearance ->
        CompositionLocalProvider(
            LocalBoxArt provides boxArt, LocalArtwork provides artwork, LocalGameMetadata provides metadata, LocalIgdbImages provides igdbImages,
        ) {
            // Up and Down that no element handled land on the first element of the next row (RowNav, docs/GUI.md)
            Box(Modifier.fillMaxSize().rowFirstNavigation(), propagateMinConstraints = true) {
                Shell(appearance, store::update, keys, repo, launcher, profiles, startup, setup, links, results, shell)
            }
        }
    }
}

/** The [Appearance] to draw now: it changes with the settings and, while the theme is Auto, with the system's mode. */
@Composable
internal fun AppearanceStore.current(): Appearance {
    LaunchedEffect(this) { SystemTheme.dark.collect { reload() } }
    return appearance.collectAsStateWithLifecycle().value
}

/** Whether a window is coming back after it was out of sight ([rememberReturning]); not a state: nothing is drawn again for it. */
private class Returning { var now = false }

/**
 * True from the moment the window stops until its first frames after it starts again. What changed meanwhile (the system's mode under the
 * Auto theme) is there with the first of them: a cross-fade would show the old theme first, a bright flash in a dark room.
 */
@Composable
private fun rememberReturning(): Returning {
    val returning = remember { Returning() }
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(returning) {
        val settled = scope.launch {
            repeat(3) { withFrameNanos {} }
            returning.now = false
        }
        onStopOrDispose {
            settled.cancel()
            returning.now = true
        }
    }
    return returning
}

/** The palette, feedback, reduced motion and the 1920 x 1080 stage every screen of Delos is drawn in. */
@Composable
fun ShellTheme(store: AppearanceStore, feedback: Feedback, content: @Composable (Appearance) -> Unit) {
    val appearance = store.current()
    val returning = rememberReturning()
    val context = LocalContext.current
    val tv = remember(context) { com.limelight.shell.ui.isTvDevice(context) }
    val systemHue = remember { systemAccentHue(context) }
    // The PlayStation mode turns DELOS blue. That switch happens at once: a cross-fade of the palette recomposed the whole
    // interface every frame for 0.6 s and jerked the PC <-> PS switch (owner, 2026-11-24); the backgrounds still cross-fade
    val playStation = com.limelight.shell.ps.PsMode.preview
    var lastPlayStation by remember { mutableStateOf(playStation) }
    val modeSwitch = playStation != lastPlayStation
    SideEffect { lastPlayStation = playStation }
    // A TV switches a palette at once (owner, 2026-11-30): the cross-fade recomposed the whole interface every frame and stuttered there
    val target = remember(appearance, systemHue, playStation) { if (playStation) com.limelight.shell.ps.playStationColors() else delosColors(appearance, systemHue) }
    val colors = animateDelosColors(target, animate = !modeSwitch && !tv && !returning.now)
    SideEffect {
        feedback.soundsEnabled = appearance.sounds
        feedback.hapticsEnabled = appearance.haptics
    }
    SystemBarIcons(target.dark)
    CompositionLocalProvider(LocalDelosColors provides colors, LocalFeedback provides feedback, LocalReducedMotion provides appearance.reducedMotion,
        com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma,
        com.limelight.shell.ui.LocalAmbientMotion provides (!appearance.reducedMotion && !tv),
        com.limelight.shell.ui.LocalGlassLight provides com.limelight.shell.ui.rememberGlassLight(moves = !appearance.reducedMotion && !tv)) {
        Stage(appearance.stageSize) { content(appearance) }
    }
}

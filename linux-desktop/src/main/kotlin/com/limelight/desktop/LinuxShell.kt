// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.limelight.shell.ShellLink
import com.limelight.shell.ShellRoot
import com.limelight.shell.ShellState
import com.limelight.shell.StreamResult
import com.limelight.shell.GlobalKeys
import com.limelight.shell.Screen
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.BackDispatcher
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalBackDispatcher
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.LocalShellText
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.ui.Feedback
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * DELOS for Linux's window content: the same objects ShellActivity.onCreate makes on Android, and the same ShellRoot.
 * Only the platform around it differs: the XDG folders as the app's [Context], the window's back and key input, and
 * [onStartActivity], which receives what the shell would start as an Android activity (a stream, a browser).
 */
class LinuxShell(dataDir: File, cacheDir: File, language: String, onStartActivity: (com.limelight.shell.platform.Intent) -> Unit) {
    val text = ShellText(language)
    val context = Context(dataDir, cacheDir, text).apply { activityStarter = onStartActivity }
    val feedback = Feedback()
    val keys = GlobalKeys()
    val back = BackDispatcher()
    val profiles = ProfileStore(context)
    val appearance = AppearanceStore(profiles::settings)
    val repo = PcRepository(context, profiles::settings)
    val shell = ShellState(if (profiles.profiles.value.all.isEmpty()) Screen.Boot() else Screen.Start)
    val metadata = GameMetadataStore(context, profiles::settings)
    val igdbImages = IgdbImageCache(context)
    val startup = StartupStore(profiles::settings)
    val boxArt = BoxArtCache(context) { repo.binder?.uniqueId }
    val artwork = ArtworkStore(context)
    val launcher = GameLauncher(context, repo)
    val setup = PcSetup(context, repo, profiles)
    val links = MutableStateFlow<ShellLink?>(null)
    val results = MutableStateFlow<StreamResult?>(null)

    init {
        com.limelight.diag.CrashReporter.install(context)
        profiles.onSettingsChanged {
            appearance.reload()
            startup.reload()
            metadata.reloadFilters()
            repo.profileChanged()
        }
        repo.bind()
    }

    @Composable
    fun Content() {
        DisposableEffect(Unit) { onDispose { feedback.release() } }
        CompositionLocalProvider(
            LocalContext provides context, LocalActivity provides context, LocalShellText provides text,
            LocalBackDispatcher provides back, LocalConfiguration provides remember { text.configuration },
        ) {
            ShellRoot(appearance, feedback, keys, repo, boxArt, artwork, metadata, igdbImages, launcher, profiles, startup, setup, links, results, shell)
        }
    }
}

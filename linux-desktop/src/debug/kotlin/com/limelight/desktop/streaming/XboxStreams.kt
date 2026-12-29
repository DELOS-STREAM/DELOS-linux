// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import com.limelight.DelosStreamActivity
import com.limelight.console.ConsoleConnection
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativePsMedia
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.XboxFakes
import com.limelight.shell.companion.FlowLoader
import com.limelight.shell.data.PlaytimeTracker
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.xbox.XBOX_CONSOLE_EXTRA
import com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA
import com.limelight.shell.xbox.XboxDebug
import com.limelight.shell.xbox.XboxDesktopStreams
import com.limelight.shell.xbox.XboxWorld
import com.limelight.xbox.NativeXboxTransport
import com.limelight.xbox.XboxConnection
import com.limelight.xbox.XboxHours
import com.limelight.xbox.XboxLeftSessions
import com.limelight.xbox.XboxLibraryFake
import com.limelight.xbox.XboxPlayed
import com.limelight.xbox.XboxPrefs
import com.limelight.xbox.XboxService
import com.limelight.xbox.XboxTransports

/**
 * XBOX in a debug build (`-PdelosDebug`): the shared XboxConnection over the native transport, behind the in-process stream window
 * ([NativeStream] with an XBOX intent). Every other build has the empty half in src/release instead, and nothing of com.limelight.xbox.
 */
internal object XboxStreams {
    /**
     * As a normal start of Android's debug build (ScreenPreviews.from): the XBOX tab is there with the account, signed in or not, and the
     * demo of Settings → About is at hand; the streams start through [app]'s stream requests, as Android's launchXboxStream starts DelosStreamActivity.
     */
    @OptIn(InternalComposeUiApi::class)
    fun install(app: Context) {
        XboxTransports.factory = NativeXboxTransport.factory
        XboxDesktopStreams.launch = { target, name, product -> app.startActivity(intent(app, target, name, product)) }
        XboxDebug.demo = { XboxFakes("ready", walk = true) }
        XboxDebug.demoLibrary = { XboxLibraryFake(it, "ready") }
        XboxWorld.previewServers = XboxFakes.servers("all")
        XboxDebug.on = XboxTransports.factory != null
        XboxDebug.begin()
        // The invented player has a drawn picture, and the shell is made before its window
        registerSkikoComposeImplementation()
        XboxLeftSessions.endAtStart(XboxService.get(app))
    }

    /** The stream request of [target] (XboxTarget.text: a console's id on the account, or a title of the cloud), as XboxPlatform.android.kt's launchXboxStream. */
    fun intent(app: Context, target: String, name: String, product: String? = null): Intent = Intent()
        .setClassName(app, "com.limelight.DelosStreamActivity")
        .putExtra(XBOX_CONSOLE_EXTRA, target)
        .putExtra(XBOX_PRODUCT_EXTRA, product)
        .putExtra(DelosStreamActivity.EXTRA_PC_NAME, name)
        .putExtra(DelosStreamActivity.EXTRA_APP_NAME, FlowLoader.XBOX_APP)

    fun settings(context: Context): SharedPreferences = XboxPrefs.prefs(context)

    /** The connection to [target], which reads how its pictures fare from [renderer] and the engine's decoder. */
    fun connection(context: Context, target: String, prefs: PreferenceConfiguration, renderer: FfmpegVideoRenderer): ConsoleConnection =
        XboxConnection.open(context.applicationContext, target, prefs,
            { renderer.renderCounters().let { intArrayOf(it.delivered.toInt(), it.composeDrawCallbacks.toInt()) } }, DecodeTime()::next)

    /** Counts the time played of the game of the cloud that [intent] names ([XboxPlayed]); null where DELOS does not know the game. */
    fun playtime(context: Context, target: String, intent: Intent): PlaytimeTracker? {
        val key = XboxPlayed.ofStream(context, target, intent.getStringExtra(XBOX_PRODUCT_EXTRA)) ?: return null
        val store = XboxPlayed.store(context)
        return PlaytimeTracker(com.limelight.shell.platform.SystemClock::elapsedRealtime, store::add).apply { begin(key) }
    }

    /** The plan's hours while [playtime] counts a game of the cloud (DelosStreamActivity.java:607). */
    fun hours(context: Context, playtime: PlaytimeTracker): XboxHours? = XboxService.get(context).library.hours(playtime::total)

    /** The decoder's average time per picture since the last question, in ms (MediaCodecDecoderRenderer.getAverageDecoderLatency). */
    private class DecodeTime {
        private var nanos = 0L
        private var units = 0L
        private var last = 0

        fun next(): Int {
            val now = NativePsMedia.videoStats()
            val pictures = now.decodedUnits - units
            // A new decoder (another picture size) counts from zero
            if (pictures > 0) last = ((now.decodeNanos - nanos) / pictures / 1_000_000).toInt()
            nanos = now.decodeNanos
            units = now.decodedUnits
            return last
        }
    }
}

package com.limelight.shell.xbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.BuildConfig
import com.limelight.xbox.XboxTransports

/** Whether this version ships XBOX console play and its cloud (owner, 2026-12-27: from 1.8.0). While it is false, nothing in a release build shows, mentions or reaches it. */
private const val XBOX_SHIPS = true

/**
 * Whether this build contains XBOX console play at all: a constant for R8. Every place that leads into it asks for this or for [XBOX_SUPPORTED],
 * so that a release has neither its screens nor its protocol.
 */
internal val XBOX_BUILT: Boolean get() = XBOX_SHIPS || BuildConfig.DEBUG

/**
 * Whether the app offers XBOX console play: a release that ships it ([XBOX_SHIPS]), on a device its transport loads on; in a debug build the
 * tester's switch decides ([XboxDebug]).
 */
internal val XBOX_SUPPORTED: Boolean get() = if (BuildConfig.DEBUG) XboxDebug.on else XBOX_SHIPS && XboxTransports.factory != null

/**
 * Whether the XBOX side has its Game Pass card. While this is false nothing mentions the cloud and its slot takes no room.
 */
internal val XBOX_CLOUD_SUPPORTED: Boolean get() = if (BuildConfig.DEBUG) XboxDebug.cloud else XBOX_SHIPS

/** The extra of a stream's intent that makes it an XBOX stream: the console's id on the account. */
const val XBOX_CONSOLE_EXTRA = "xbox_console"

/** With it for a game of the cloud: its product id (`CloudGame.id`), under which the time played is counted. */
const val XBOX_PRODUCT_EXTRA = "xbox_product"

/** Debug builds: XBOX console play for this run of the app (Settings → About); a normal start turns it on, a screen preview does not. */
internal object XboxDebug {
    var on by mutableStateOf(false)

    /** Debug builds: makes invented consoles and a player to look at the side without an account (Settings → About); null where there are none. */
    var demo: (() -> XboxSource)? = null

    /** Whether the demo stands in for the account: only when a tester switched it on, and for this run of the app alone. */
    var demoOn by mutableStateOf(false)
        private set

    /** Settings → About: the demo in place of the account, or the account itself again, at once. */
    fun showDemo(show: Boolean) {
        demoOn = show && demo != null
        if (demoOn) on = true
        begin()
    }

    /** What the XBOX side shows at a start of the shell that is no preview: the account, signed in or not, unless the demo is on. */
    fun begin() {
        XboxWorld.previewLibrary = null
        XboxWorld.preview = if (demoOn) demo?.invoke() else null
    }

    /** Its games from the cloud. */
    var demoLibrary: ((com.limelight.shell.platform.Context) -> com.limelight.xbox.XboxLibrary)? = null

    /** Off: the side as a build without the cloud shows it (`--ez preview_cloud false`). */
    var cloud by mutableStateOf(true)
}

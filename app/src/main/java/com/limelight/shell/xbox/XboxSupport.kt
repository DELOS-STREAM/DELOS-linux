package com.limelight.shell.xbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.BuildConfig

/** Whether this version ships XBOX console play. While it is false, nothing in a release build shows, mentions or reaches it. */
private const val XBOX_SHIPS = false

/**
 * Whether this build contains XBOX console play at all: a constant for R8. Every place that leads into it asks for this or for [XBOX_SUPPORTED],
 * so that a release has neither its screens nor its protocol.
 */
internal val XBOX_BUILT: Boolean get() = XBOX_SHIPS || BuildConfig.DEBUG

/** Whether the app offers XBOX console play: [XBOX_SHIPS], or a debug build in which a tester turned it on ([XboxDebug]). */
internal val XBOX_SUPPORTED: Boolean get() = XBOX_SHIPS || BuildConfig.DEBUG && XboxDebug.on

/**
 * Whether the XBOX side has its Game Pass card. The cloud does not work yet, so only debug builds have it (owner, 2026-12-27): a release
 * never shows a card without a function, and while this is false nothing mentions the cloud and its slot takes no room.
 */
internal val XBOX_CLOUD_SUPPORTED: Boolean get() = BuildConfig.DEBUG && XboxDebug.cloud

/** The extra of a stream's intent that makes it an XBOX stream: the console's id on the account. */
const val XBOX_CONSOLE_EXTRA = "xbox_console"

/** With it for a game of the cloud: its product id (`CloudGame.id`), under which the time played is counted. */
const val XBOX_PRODUCT_EXTRA = "xbox_product"

/** Debug builds: XBOX console play for this run of the app (Settings → About); a normal start turns it on, a screen preview does not. */
internal object XboxDebug {
    var on by mutableStateOf(false)

    /** Debug builds: makes invented consoles and a player to look at the side without an account (Settings → About); null where there are none. */
    var demo: (() -> XboxSource)? = null

    /** Its games from the cloud. */
    var demoLibrary: ((com.limelight.shell.platform.Context) -> com.limelight.xbox.XboxLibrary)? = null

    /** Off: the side as a build without the cloud shows it (`--ez preview_cloud false`). */
    var cloud by mutableStateOf(true)
}

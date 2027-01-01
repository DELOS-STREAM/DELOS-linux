// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.shell.XboxFakes
import com.limelight.shell.xbox.XboxDebug
import com.limelight.shell.xbox.XboxWorld
import com.limelight.xbox.XboxLibraryFake
import com.limelight.xbox.XboxTransports

/**
 * What a debug build (`-PdelosDebug`) adds to XBOX, as a normal start of Android's (ScreenPreviews.from): the tester's switch is on with the
 * account, signed in or not, and the demo of Settings → About is at hand. Every other build has the empty half in src/release.
 */
internal object XboxTester {
    fun install() {
        XboxDebug.demo = { XboxFakes("ready", walk = true) }
        XboxDebug.demoLibrary = { XboxLibraryFake(it, "ready") }
        XboxWorld.previewServers = XboxFakes.servers("all")
        XboxDebug.on = XboxTransports.factory != null
        XboxDebug.begin()
    }
}

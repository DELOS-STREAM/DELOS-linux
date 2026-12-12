// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a refused native library reports (DELOS-STREAM/DELOS-linux#18): the missing dependency, without the user's home path. */
class NativeLoadFailureTest {
    @Test fun aMissingDependencyIsNamed() {
        val error = UnsatisfiedLinkError("/home/player/.cache/delos/native/linux-x86_64/libdelos-core-bridge.so: " +
            "libcrypto.so.4: cannot open shared object file: No such file or directory")

        val failure = NativeLoadFailure.of("libdelos-core-bridge.so", error, home = "/home/player")

        assertEquals("libcrypto.so.4", failure.missing)
        assertEquals("libdelos-core-bridge.so needs libcrypto.so.4, which this system does not have", failure.summary)
        assertEquals(false, failure.detail.contains("/home/player"))
        assertEquals("Couldn't start · libcrypto.so.4", failure.noticeText { "Couldn't start" })
    }

    @Test fun anotherLinkerErrorKeepsItsMessage() {
        val error = UnsatisfiedLinkError("/opt/delos/libdelos-sdl-controller.so: undefined symbol: LiSendControllerEvent")

        val failure = NativeLoadFailure.of("libdelos-sdl-controller.so", error, home = "/home/player")

        assertNull(failure.missing)
        assertEquals("No controller · libdelos-sdl-controller.so", failure.noticeText { "No controller" })
    }

    @Test fun anOptionalLibraryShowsNoNotice() {
        val failure = NativeLoadFailure.of("libdelos-trailer.so", UnsatisfiedLinkError("libavformat.so.63: cannot open shared object file"), null)

        assertEquals("libavformat.so.63", failure.missing)
        assertNull(failure.noticeText { "unused" })
    }
}

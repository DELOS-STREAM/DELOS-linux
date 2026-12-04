// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeLibraryBundle
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativeLibraryBundleTest {
    @Test fun extractsPrivateRelocatableLibrariesBesideTheirMoonlightDependency() {
        val cache = Files.createTempDirectory("delos-native-bundle")
        try {
            val core = checkNotNull(NativeLibraryBundle.extract("libmoonlight-common-c.so", cache))
            val bridge = checkNotNull(NativeLibraryBundle.extract("libdelos-core-bridge.so", cache))
            val controller = checkNotNull(NativeLibraryBundle.extract("libdelos-sdl-controller.so", cache))
            val trailer = checkNotNull(NativeLibraryBundle.extract("libdelos-trailer.so", cache))
            assertEquals(core.parent, bridge.parent)
            assertEquals(core.parent, controller.parent)
            assertEquals(core.parent, trailer.parent)
            assertTrue(Files.size(core) > 0)
            assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
                Files.getPosixFilePermissions(core.parent))
        } finally { cache.toFile().deleteRecursively() }
    }
}

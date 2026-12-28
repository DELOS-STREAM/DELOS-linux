// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.xbox

import com.limelight.desktop.nativeapi.NativeLibraryBundle
import java.nio.file.Files
import java.nio.file.Path

private const val LIBRARY = "libdelos-xbox-transport.so"

/** Loads the transport for NativeXboxTransport (Android: System.loadLibrary): the build's own file during development, else the bundled one. */
internal fun loadXboxTransport() {
    val built = listOf(Path.of("build/native", LIBRARY), Path.of("linux-desktop/build/native", LIBRARY)).firstOrNull(Files::isRegularFile)
    val library = built ?: checkNotNull(NativeLibraryBundle.extract(LIBRARY)) { "This build has no $LIBRARY" }
    System.load(library.toAbsolutePath().toString())
}

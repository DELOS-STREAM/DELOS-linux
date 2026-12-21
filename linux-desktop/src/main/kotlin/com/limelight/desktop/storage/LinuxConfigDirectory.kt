// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import java.nio.file.Path

/**
 * DELOS for Linux's XDG configuration directory: `$XDG_CONFIG_HOME/delos`, else `~/.config/delos`. It holds the desktop settings
 * ([LinuxDesktopSettingsStore]) and what the earlier previews stored there ([LegacyMigration], [LinuxKnownHostStore]); profiles and
 * their appearance live in the shared stores (ProfileStore, AppearanceStore).
 */
object LinuxConfigDirectory {
    fun default(): Path {
        val root = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".config")
        return root.resolve("delos")
    }
}

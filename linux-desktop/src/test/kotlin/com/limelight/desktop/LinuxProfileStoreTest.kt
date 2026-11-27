// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.storage.LinuxProfileStore
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.Palette
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class LinuxProfileStoreTest {
    @Test fun profilesAndIndependentAppearanceSurviveReloadAndSelection() {
        val directory = Files.createTempDirectory("delos-profile-test")
        try {
            val store = LinuxProfileStore(directory)
            assertNull(store.profiles().current)
            val first = store.create("Meiton", avatar = 2)
            val appearance = Appearance(palette = Palette.MINT, background = BackgroundKind.NEBULA, heroBlur = 21, uiScale = 115)
            store.saveAppearance(appearance)
            val second = store.create("Ada", avatar = 9)
            assertEquals("Ada", store.profiles().current?.name)
            assertEquals("Creating a profile copies the current profile's appearance", appearance, store.appearance())
            store.saveAppearance(appearance.copy(palette = Palette.ROSE, reducedMotion = true))

            val reopened = LinuxProfileStore(directory)
            assertEquals(2, reopened.profiles().profiles.size)
            assertEquals(second.id, reopened.profiles().currentId)
            assertEquals(Palette.ROSE, reopened.appearance().palette)
            reopened.select(first.id)
            assertEquals(appearance, reopened.appearance())
            reopened.rename(first.id, "Meiton TV")
            assertEquals("Meiton TV", LinuxProfileStore(directory).profiles().current?.name)
            reopened.delete(first.id)
            assertEquals(second.id, reopened.profiles().currentId)
            assertEquals(1, reopened.profiles().profiles.size)
            assertFalse(Files.exists(directory.resolve("profile-${first.id}.properties")))
        } finally {
            Files.walk(directory).sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
        }
    }

    @Test fun rejectsInvalidNamesAndAvatarIndexes() {
        val directory = Files.createTempDirectory("delos-profile-validation")
        try {
            val store = LinuxProfileStore(directory)
            assertThrows(IllegalArgumentException::class.java) { store.create("  ") }
            assertThrows(IllegalArgumentException::class.java) { store.create("Ada", avatar = 16) }
        } finally {
            Files.walk(directory).sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
        }
    }
}

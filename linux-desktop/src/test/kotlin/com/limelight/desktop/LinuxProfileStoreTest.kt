// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.storage.LinuxProfileStore
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.InterfaceSize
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
            val appearance = Appearance(palette = Palette.MINT, background = BackgroundKind.NEBULA, heroBlur = 21, interfaceSize = 115)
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

    @Test fun oldTextScaleIsDroppedAndInterfaceSizeSnapsToItsSteps() {
        val directory = Files.createTempDirectory("delos-profile-interface-size")
        try {
            val store = LinuxProfileStore(directory)
            val profile = store.create("Ada", avatar = 1)
            val file = directory.resolve("profile-${profile.id}.properties")
            Files.writeString(file, "uiScale=130\n")
            assertEquals("The text-only scale is not carried over", InterfaceSize.AUTOMATIC, store.appearance().interfaceSize)
            Files.writeString(file, "interfaceSize=147\n")
            assertEquals(InterfaceSize.MAX, store.appearance().interfaceSize)
            Files.writeString(file, "interfaceSize=93\n")
            assertEquals(95, store.appearance().interfaceSize)
            store.saveAppearance(Appearance(interfaceSize = 85))
            assertEquals(85, LinuxProfileStore(directory).appearance().interfaceSize)
            assertFalse(Files.readString(file).contains("uiScale"))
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

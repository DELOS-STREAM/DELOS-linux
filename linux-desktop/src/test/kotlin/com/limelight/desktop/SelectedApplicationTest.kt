// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.protocol.LinuxGameStreamTransport.GameStreamApp
import com.limelight.desktop.protocol.SelectedApplication
import org.junit.Assert.*
import org.junit.Test

class SelectedApplicationTest {
    private val goldenEye = GameStreamApp(1801956417, 15, "GoldenEye 007", "", false)
    private val cemu = GameStreamApp(7, 0, "Cemu", "", false)

    @Test fun missingUuidAndChangedIndexDoNotChangeTheSelectedApplication() {
        val fresh = listOf(goldenEye.copy(index = 0), cemu.copy(index = 15))
        assertEquals(fresh.first(), SelectedApplication.verify(goldenEye, fresh, true))
    }

    @Test fun staleIdCannotLaunchCemuOrSameNamedReplacement() {
        for (fresh in listOf(listOf(cemu.copy(id = goldenEye.id)), listOf(goldenEye.copy(id = 8)))) {
            assertThrows(IllegalArgumentException::class.java) { SelectedApplication.verify(goldenEye, fresh, true) }
        }
    }

    @Test fun ambiguousWorkerTitlesAndDuplicateIdsAreRejected() {
        for (fresh in listOf(listOf(goldenEye, goldenEye.copy(id = 8, name = "goldeneye 007")), listOf(goldenEye, goldenEye))) {
            assertThrows(IllegalArgumentException::class.java) { SelectedApplication.verify(goldenEye, fresh, true) }
        }
    }

    @Test fun knownUuidMustRemainTheSameButSunshineMayOmitItInitially() {
        assertEquals("uuid", SelectedApplication.verify(goldenEye, listOf(goldenEye.copy(uuid = "uuid")), true).uuid)
        assertThrows(IllegalArgumentException::class.java) {
            SelectedApplication.verify(goldenEye.copy(uuid = "old"), listOf(goldenEye.copy(uuid = "new")), true)
        }
    }

    @Test fun directIdNativePathCanDistinguishIdenticallyNamedApps() {
        assertEquals(goldenEye, SelectedApplication.verify(goldenEye, listOf(goldenEye, goldenEye.copy(id = 8)), false))
    }

    @Test fun diagnosticCorrelatesMetadataAndContainsNoControlCharacters() {
        val app = goldenEye.copy(name = "GoldenEye\n007", uuid = "\r\t")
        val diagnostic = SelectedApplication.diagnostic(app, app, listOf(app, cemu))
        assertTrue(diagnostic.contains("id=1801956417"))
        assertTrue(diagnostic.contains("artworkAppId=1801956417"))
        assertTrue(diagnostic.contains("count=2 mapping="))
        assertFalse(diagnostic.any { it.isISOControl() })
    }
}

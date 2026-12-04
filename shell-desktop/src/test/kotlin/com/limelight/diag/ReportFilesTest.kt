package com.limelight.diag

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportFilesTest {
    @Test
    fun `a shared report under Steam lands in Downloads with its name`() {
        val root = Files.createTempDirectory("delos-share").toFile()
        val report = java.io.File(root, "delos-diagnostic-1.txt").apply { writeText("log") }
        val saved = copyToDownloads(report, java.io.File(root, "Downloads"))!!
        assertEquals("delos-diagnostic-1.txt", saved.name)
        assertEquals("log", saved.readText())
        root.deleteRecursively()
    }
}

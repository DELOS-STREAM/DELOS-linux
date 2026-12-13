package com.limelight.shell.settings

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopPlatformWordingTest {
    /** Every language of the in-app Language setting (arrays.xml language_values). */
    private val languages = listOf("en", "cs", "de", "es", "fr", "ja", "ko", "pt-BR", "uk", "zh-CN")

    @Test
    fun `the settings rows DELOS for Linux shows do not name Android`() {
        val directory = File(".")
        val named = languages.flatMap { language ->
            val context = Context(directory, directory, ShellText(language))
            val hidden = SettingsCapabilities.read(context).hidden
            SettingsCatalog(context).visible.filter { it.key !in hidden }.flatMap { spec ->
                val texts = listOf(spec.label, spec.description) +
                    spec.choices.map { SettingsHelp.choice(context.resources, spec.key, it.value) }
                texts.filter { "Android" in it }.map { "$language ${spec.key}: $it" }
            }
        }
        assertEquals(emptyList(), named)
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.settings.AppLanguage
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SteamLanguageTest {
    /** A registry.vdf as Steam for Linux writes it, with another language key (a game's) that is not Steam's. */
    private fun registry(language: String) = """
        "Registry"
        {
        	"HKLM" { "Software" { "Valve" { "Steam" { "language"		"german" } } } }
        	"HKCU"
        	{
        		"Software"
        		{
        			"Valve"
        			{
        				"Steam"
        				{
        					"Apps" { "570" { "language"		"french" } }
        					"AutoLoginUser"		"player"
        					"Language"		"$language"
        				}
        			}
        		}
        	}
        }
    """.trimIndent()

    private val gameMode = mapOf("SteamGameId" to "12345", "GAMESCOPE_WAYLAND_DISPLAY" to "gamescope-0")
    private val english = Locale.forLanguageTag("en-US")

    private fun home(language: String?): String {
        val home = Files.createTempDirectory("steam-home").toFile().apply { deleteOnExit() }
        if (language != null) File(home, ".steam").apply { mkdirs() }.resolve("registry.vdf").writeText(registry(language))
        return home.path
    }

    @Test fun steamsOwnLanguageIsReadFromItsRegistryKeyOnly() {
        assertEquals("czech", SteamLanguage.registryLanguage(registry("czech")))
        assertNull(SteamLanguage.registryLanguage("\"Registry\" { \"HKCU\" { \"Software\" { \"Valve\" { \"Steam\" { \"Apps\" { } } } } } }"))
    }

    @Test fun underSteamSteamsLanguageComesBeforeTheSessions() {
        // Game Mode in Czech on a desktop in English: DELOS's "System default" is Czech
        val languages = SteamLanguage.systemLanguages(english, gameMode, home("czech"))
        assertEquals(listOf("cs", "en-US"), languages)
        assertEquals("cs", LinuxShell.appLanguage(AppLanguage.SYSTEM, languages))
        // Steam's names for the other DELOS languages
        for ((steam, tag) in listOf("brazilian" to "pt-BR", "schinese" to "zh-CN", "koreana" to "ko", "latam" to "es", "ukrainian" to "uk")) {
            assertEquals(tag, LinuxShell.appLanguage(AppLanguage.SYSTEM, SteamLanguage.systemLanguages(english, gameMode, home(steam))))
        }
    }

    @Test fun aLanguageThePlayerChoseWinsOverSteams() {
        assertEquals("de", LinuxShell.appLanguage("de", SteamLanguage.systemLanguages(english, gameMode, home("czech"))))
    }

    @Test fun withoutSteamOrItsLanguageTheSessionDecidesAsBefore() {
        // Started from the desktop, not by Steam
        assertEquals(listOf("en-US"), SteamLanguage.systemLanguages(english, emptyMap(), home("czech")))
        // No registry file, a value Steam does not have
        assertEquals(listOf("en-US"), SteamLanguage.systemLanguages(english, gameMode, home(null)))
        assertEquals(listOf("en-US"), SteamLanguage.systemLanguages(english, gameMode, home("klingon")))
        // A Steam language DELOS does not have: the session's language serves (Portugal's Portuguese is not Brazil's)
        assertEquals("fr", LinuxShell.appLanguage(AppLanguage.SYSTEM,
            SteamLanguage.systemLanguages(Locale.FRANCE, gameMode, home("portuguese"))))
    }
}

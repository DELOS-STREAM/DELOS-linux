// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.platform.SteamClient
import java.io.File
import java.util.Locale

/**
 * The system's languages for DELOS's "System default" app language: under Steam, Steam's own interface language first (owner,
 * 2026-12-21: the Steam Deck's Game Mode was Czech and DELOS English, because a game's session locale is the desktop's, here KDE's).
 * Steam sets no language variable for what it starts; it keeps the language chosen in its settings in its registry file
 * (`~/.steam/registry.vdf`, Registry/HKCU/Software/Valve/Steam/language, the value Proton's steam_helper takes from
 * ISteamUtils::GetSteamUILanguage), as an API language code of Steamworks' "Languages Supported on Steam".
 */
internal object SteamLanguage {
    /**
     * Steam's API language codes and the BCP 47 tags of their Web API codes (Steamworks, "Languages Supported on Steam"). Steam's
     * Portuguese is Portugal's, so it is pt-PT here: AppLanguage serves it with no entry (only pt-BR is DELOS's).
     */
    private val TAGS = mapOf(
        "arabic" to "ar", "brazilian" to "pt-BR", "bulgarian" to "bg", "czech" to "cs", "danish" to "da", "dutch" to "nl",
        "english" to "en", "finnish" to "fi", "french" to "fr", "german" to "de", "greek" to "el", "hungarian" to "hu",
        "indonesian" to "id", "italian" to "it", "japanese" to "ja", "koreana" to "ko", "latam" to "es-419", "malay" to "ms",
        "norwegian" to "no", "polish" to "pl", "portuguese" to "pt-PT", "romanian" to "ro", "russian" to "ru", "schinese" to "zh-CN",
        "spanish" to "es", "swedish" to "sv", "tchinese" to "zh-TW", "thai" to "th", "turkish" to "tr", "ukrainian" to "uk",
        "vietnamese" to "vi",
    )

    /** Steam's registry file under the home folder: Steam's own install, then Flathub's Steam. */
    private val REGISTRY_FILES = listOf(".steam/registry.vdf", ".var/app/com.valvesoftware.Steam/.steam/registry.vdf")

    private val LANGUAGE_PATH = listOf("Registry", "HKCU", "Software", "Valve", "Steam")
    private val TOKEN = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"|[{}]")

    /**
     * The language tags "System default" follows, best first: Steam's interface language and then the session's [sessionLocale] when
     * Steam started DELOS ([SteamClient.running]: Game Mode, Big Picture, a Steam shortcut) and its registry names a language Steam has;
     * else the session's alone, as before.
     */
    fun systemLanguages(
        sessionLocale: Locale,
        env: Map<String, String> = System.getenv(),
        home: String? = System.getProperty("user.home"),
    ): List<String> {
        val session = sessionLocale.toLanguageTag()
        if (home == null || !SteamClient.running(env)) return listOf(session)
        val steam = REGISTRY_FILES.firstNotNullOfOrNull { file ->
            runCatching { File(home, file).readText() }.getOrNull()?.let(::registryLanguage)
        }
        val tag = steam?.let { TAGS[it.lowercase(Locale.ROOT)] } ?: return listOf(session)
        return listOf(tag, session)
    }

    /** The value of Registry/HKCU/Software/Valve/Steam/language in a registry.vdf [text] (keys match in any case); null without one. */
    fun registryLanguage(text: String): String? {
        val path = ArrayList<String>()
        var key: String? = null
        for (match in TOKEN.findAll(text)) {
            when (match.value) {
                "{" -> {
                    path += key.orEmpty()
                    key = null
                }
                "}" -> {
                    if (path.isNotEmpty()) path.removeAt(path.lastIndex)
                    key = null
                }
                else -> {
                    val value = match.groupValues[1]
                    val name = key
                    if (name == null) {
                        key = value
                    } else {
                        if (name.equals("language", ignoreCase = true) && path.size == LANGUAGE_PATH.size &&
                            path.zip(LANGUAGE_PATH).all { (a, b) -> a.equals(b, ignoreCase = true) }
                        ) return value
                        key = null
                    }
                }
            }
        }
        return null
    }
}

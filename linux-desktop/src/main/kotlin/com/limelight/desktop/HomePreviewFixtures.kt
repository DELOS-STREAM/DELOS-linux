// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.ui.Symbols

/** Fixed data transcribed from the Android debug PreviewFixtures; never populated from a network or user profile. */
data class HomePreviewGame(
    val id: Int,
    val name: String,
    val year: Int,
    val hdr: Boolean,
    val genres: List<String>,
    val themes: List<String>,
    val hours: Int,
    val hue: Float,
    val hue2: Float,
    val icon: String,
    val running: Boolean = false,
    val lastPlayed: Boolean = false,
)

object HomePreviewFixtures {
    const val profile = "Meiton"
    const val host = "GAMING-PC"
    const val runningGameId = 4
    const val lastPlayedGameId = 2
    val games = listOf(
        HomePreviewGame(2, "Hades", 2020, false, listOf("Role-playing (RPG)", "Hack and slash/Beat 'em up", "Indie"), listOf("Fantasy", "Action"), 22, 12f, 340f, Symbols.SWORDS, lastPlayed = true),
        HomePreviewGame(1, "Cyberpunk 2077", 2020, true, listOf("Role-playing (RPG)", "Shooter"), listOf("Science fiction", "Open world"), 60, 42f, 190f, Symbols.GAMEPAD_DETECT),
        HomePreviewGame(7, "DOOM Eternal", 2020, true, listOf("Shooter"), listOf("Science fiction", "Horror", "Action"), 13, 2f, 35f, Symbols.SWORDS),
        HomePreviewGame(3, "Hollow Knight", 2017, false, listOf("Platform", "Adventure", "Indie"), listOf("Fantasy", "Action"), 27, 213f, 258f, Symbols.SPORTS_ESPORTS),
        HomePreviewGame(4, "Elden Ring", 2022, true, listOf("Role-playing (RPG)", "Adventure"), listOf("Fantasy", "Open world"), 60, 31f, 47f, Symbols.SWORDS, running = true),
        HomePreviewGame(5, "Forza Horizon 5", 2021, true, listOf("Racing", "Sport"), listOf("Open world"), 25, 182f, 210f, Symbols.DIRECTIONS_CAR),
        HomePreviewGame(6, "Celeste", 2018, false, listOf("Platform", "Indie"), listOf("Drama"), 8, 335f, 6f, Symbols.STAR),
        HomePreviewGame(8, "Stardew Valley", 2016, false, listOf("Simulator", "Role-playing (RPG)", "Indie"), listOf("Fantasy"), 53, 105f, 143f, Symbols.GAMEPAD_DETECT),
        HomePreviewGame(9, "The Witcher 3: Wild Hunt", 2015, true, listOf("Role-playing (RPG)"), listOf("Fantasy", "Open world"), 100, 18f, 82f, Symbols.SWORDS),
        HomePreviewGame(10, "Portal 2", 2011, false, listOf("Puzzle", "Platform"), listOf("Science fiction"), 9, 196f, 227f, Symbols.CHECK_CIRCLE),
        HomePreviewGame(11, "Disco Elysium", 2019, false, listOf("Role-playing (RPG)"), listOf("Mystery", "Drama"), 24, 29f, 8f, Symbols.METADATA),
        HomePreviewGame(12, "Balatro", 2024, false, listOf("Card & Board Game", "Indie"), listOf("Action"), 30, 335f, 278f, Symbols.STYLE),
    )
}

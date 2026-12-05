package com.limelight.shell.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/** The same font files as Android's res/font, bundled as fonts/ resources: only the loading differs. */
private fun variableFamily(file: String, weights: List<Int>) = FontFamily(
    weights.map { w -> Font("fonts/$file", FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) }
)

/** Display font (titles, logo, wordmark). */
val Unbounded = variableFamily("unbounded.ttf", listOf(400, 500, 600, 700))

/** Body font (everything else); up to ExtraBold for the hint bar's button letters. */
val Figtree = variableFamily("figtree.ttf", listOf(400, 500, 600, 700, 800))

internal val JetBrainsMono = FontFamily(Font("delos/fonts/jetbrains_mono.ttf"))

internal val symbolsRegular = FontFamily(Font("fonts/phosphor_regular.ttf"))
internal val symbolsFill = FontFamily(Font("fonts/phosphor_fill.ttf"))

package com.limelight.shell.platform

/**
 * The CLDR plural category of an integer [n] in [language] (ISO 639 code; "pt-BR" and "zh-CN" by their language), for
 * the ten languages DELOS ships. Android picks the `<plurals>` item the same way. https://cldr.unicode.org
 */
object PluralRules {
    fun category(language: String, n: Int): String {
        val v = kotlin.math.abs(n)
        val mod10 = v % 10
        val mod100 = v % 100
        return when (language.substringBefore('-')) {
            "ja", "ko", "zh" -> "other"
            "fr" -> if (v == 0 || v == 1) "one" else if (v != 0 && v % 1_000_000 == 0) "many" else "other"
            "pt" -> if (v == 0 || v == 1) "one" else if (v != 0 && v % 1_000_000 == 0) "many" else "other"
            "es" -> if (v == 1) "one" else if (v != 0 && v % 1_000_000 == 0) "many" else "other"
            "cs" -> when (v) { 1 -> "one"; in 2..4 -> "few"; else -> "other" }
            "uk" -> when {
                mod10 == 1 && mod100 != 11 -> "one"
                mod10 in 2..4 && mod100 !in 12..14 -> "few"
                else -> "many"
            }
            else -> if (v == 1) "one" else "other"
        }
    }
}

package com.limelight.shell.platform

import org.json.JSONObject
import java.util.Locale

/**
 * DELOS for Linux's text of the current language, with the methods shell code calls on Android's `Resources`
 * (`typealias ShellText = Resources` there). The tables are generated from the same string resources by
 * shell-desktop/gen_strings.py; a text the language lacks falls back to English, as on Android.
 */
class ShellText(val language: String) {
    /** Android's Resources.configuration: the locale the texts are in. */
    val configuration: Configuration by lazy { Configuration(LocaleList(Locale.forLanguageTag(language))) }
    fun getString(id: Int): String = string(name(Kind.STRING, id))
    fun getString(id: Int, vararg args: Any?): String = String.format(locale, getString(id), *args)
    fun getText(id: Int): CharSequence = getString(id)

    fun getQuantityString(id: Int, quantity: Int): String {
        val name = name(Kind.PLURALS, id)
        val forms = plural(language, name) ?: plural(DEFAULT, name) ?: error("No plurals $name")
        val category = PluralRules.category(language, quantity)
        return forms[category] ?: forms["other"] ?: error("No 'other' form for plurals $name")
    }

    fun getQuantityString(id: Int, quantity: Int, vararg args: Any?): String =
        String.format(locale, getQuantityString(id, quantity), *args)

    fun getStringArray(id: Int): Array<String> {
        val name = name(Kind.ARRAY, id)
        return (array(language, name) ?: array(DEFAULT, name) ?: error("No array $name")).toTypedArray()
    }

    private val locale: Locale = Locale.forLanguageTag(language)

    private fun string(name: String): String =
        table(language).optJSONObject("strings")?.optString(name, null)
            ?: table(DEFAULT).getJSONObject("strings").getString(name)

    private fun plural(lang: String, name: String): Map<String, String>? =
        table(lang).optJSONObject("plurals")?.optJSONObject(name)?.let { o -> o.keySet().associateWith(o::getString) }

    private fun array(lang: String, name: String): List<String>? =
        table(lang).optJSONObject("arrays")?.optJSONArray(name)?.let { a -> List(a.length(), a::getString) }

    private enum class Kind(val key: String) { STRING("string"), PLURALS("plurals"), ARRAY("array") }

    private companion object {
        const val DEFAULT = "en"
        val tables = HashMap<String, JSONObject>()
        val ids: JSONObject by lazy { load("ids") ?: error("Missing generated delos/strings/ids.json") }

        fun name(kind: Kind, id: Int): String {
            val base = when (kind) { Kind.STRING -> 0x7f010000; Kind.PLURALS -> 0x7f020000; Kind.ARRAY -> 0x7f030000 }
            return ids.getJSONArray(kind.key).getString(id - base)
        }

        @Synchronized
        fun table(language: String): JSONObject =
            tables.getOrPut(language) { load(language) ?: if (language == DEFAULT) error("Missing English strings") else JSONObject() }

        fun load(name: String): JSONObject? =
            ShellText::class.java.getResourceAsStream("/delos/strings/$name.json")?.use { JSONObject(it.reader(Charsets.UTF_8).readText()) }
    }
}

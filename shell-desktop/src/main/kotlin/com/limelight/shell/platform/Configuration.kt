package com.limelight.shell.platform

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

/** Android's LocaleList: the languages in order of preference. */
class LocaleList(vararg locales: Locale) {
    private val list = locales.toList()
    operator fun get(index: Int): Locale = list[index]
    fun size(): Int = list.size
    fun isEmpty(): Boolean = list.isEmpty()
    fun toLanguageTags(): String = list.joinToString(",") { it.toLanguageTag() }

    companion object {
        @JvmStatic fun getDefault(): LocaleList = LocaleList(Locale.getDefault())
        @JvmStatic fun forLanguageTags(tags: String): LocaleList =
            LocaleList(*tags.split(',').filter { it.isNotBlank() }.map(Locale::forLanguageTag).toTypedArray())
    }

    override fun equals(other: Any?) = other is LocaleList && other.list == list
    override fun hashCode() = list.hashCode()
}

/** What the shell reads of Android's Configuration: the languages. */
class Configuration(locales: LocaleList = LocaleList.getDefault()) {
    var locales: LocaleList = locales
        private set
    @JvmName("changeLocales") fun setLocales(locales: LocaleList) { this.locales = locales }
    override fun equals(other: Any?) = other is Configuration && other.locales == locales
    override fun hashCode() = locales.hashCode()
}

/** The current [Configuration]; DELOS for Linux provides it at the root and replaces it when the language changes. */
val LocalConfiguration = staticCompositionLocalOf { Configuration() }

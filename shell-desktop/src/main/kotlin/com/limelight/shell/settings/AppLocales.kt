package com.limelight.shell.settings

import com.limelight.shell.platform.Context
import java.util.Locale

/*
 * DELOS for Linux's half of [AppLanguage]: Linux keeps no per-app locale, so the chosen language is saved by the app (the path of
 * Android 10-12) and the window host shows its texts in [AppLanguage.selected], again whenever the app_language preferences change.
 */

/** Linux keeps no per-app locale: the app saves the choice. */
internal val platformAppLocales: Boolean get() = false

/** Linux keeps no per-app locale. */
@Suppress("UNUSED_PARAMETER")
internal fun platformAppLocaleTags(context: Context): List<String>? = null

/** Linux keeps no per-app locale: false, the app saves the choice. */
@Suppress("UNUSED_PARAMETER")
internal fun setPlatformAppLocales(context: Context, tags: List<String>): Boolean = false

/** [base] as it is: the window host picks the texts of the saved language, not the context. */
@Suppress("UNUSED_PARAMETER")
internal fun localeContext(base: Context, locale: Locale): Context = base

/** Nothing to apply: [Locale.setDefault] (by the caller) is the JVM's language, the window host picks the texts. */
@Suppress("UNUSED_PARAMETER")
internal fun applyLocale(app: Context, locale: Locale) {}

/** The JVM's language before a choice changed it: read with this file's first use, which every choice goes through. */
private val startLocale: Locale = Locale.getDefault()

/** The JVM's language is the system's again. */
@Suppress("UNUSED_PARAMETER")
internal fun applySystemLocales(app: Context) = Locale.setDefault(startLocale)

/** Nothing to recreate: the window host replaces its texts when the app_language preferences change. */
@Suppress("UNUSED_PARAMETER")
internal fun recreateActivity(context: Context) {}

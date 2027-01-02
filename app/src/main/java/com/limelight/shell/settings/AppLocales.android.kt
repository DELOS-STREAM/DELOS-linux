package com.limelight.shell.settings

import android.app.LocaleManager
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.Build
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Configuration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocaleList
import java.util.Locale

/*
 * The platform half of [AppLanguage]: Android 13+ keeps a per-app locale (LocaleManager), Android 10-12 applies the saved language to
 * the contexts. DELOS for Linux has a twin (shell-desktop/.../settings/AppLocales.kt).
 */

/** Whether the platform keeps the app's locale itself (Android 13+), so nothing is saved or applied by the app. */
internal val platformAppLocales: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** The app's locales as the platform keeps them (Android 13+); null where it keeps none. */
internal fun platformAppLocaleTags(context: Context): List<String>? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val locales = context.applicationContext.getSystemService(LocaleManager::class.java).applicationLocales
        List(locales.size()) { locales[it].toLanguageTag() }
    } else null

/** Gives the platform [tags] as the app's locales (Android 13+; it updates every activity); false where it keeps none. */
internal fun setPlatformAppLocales(context: Context, tags: List<String>): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    context.applicationContext.getSystemService(LocaleManager::class.java).applicationLocales =
        LocaleList.forLanguageTags(tags.joinToString(","))
    return true
}

/** [base] with its resources in [locale]. */
internal fun localeContext(base: Context, locale: Locale): Context {
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocales(LocaleList(locale))
    return base.createConfigurationContext(configuration)
}

/** Puts the application context's resources in [locale] (toasts and services use it). */
@Suppress("DEPRECATION")
internal fun applyLocale(app: Context, locale: Locale) {
    val configuration = Configuration(app.resources.configuration)
    configuration.setLocales(LocaleList(locale))
    app.resources.updateConfiguration(configuration, app.resources.displayMetrics)
}

/** Puts the application context's resources and the process's default back to the system's own languages. */
@Suppress("DEPRECATION")
internal fun applySystemLocales(app: Context) {
    val system = Resources.getSystem().configuration.locales
    LocaleList.setDefault(system)
    val configuration = Configuration(app.resources.configuration)
    configuration.setLocales(system)
    app.resources.updateConfiguration(configuration, app.resources.displayMetrics)
}

/** Recreates the activity [context] belongs to, if any, so its resources take the new language. */
internal fun recreateActivity(context: Context) {
    findActivity(context)?.recreate()
}

private fun findActivity(context: Context): Activity? {
    var c: Context? = context
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

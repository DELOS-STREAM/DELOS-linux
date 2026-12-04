package com.limelight.shell.platform

import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File

/**
 * DELOS for Linux's counterpart of Android's Context for shell code: where the app keeps its files and preferences,
 * and its text. One instance per app (DELOS for Linux creates it at start with the XDG directories).
 */
open class Context(
    val dataDir: File,
    val cacheDir: File,
    open val resources: ShellText,
    val packageName: String = "io.github.meitoncz.delos",
) {
    val filesDir: File get() = File(dataDir, "files").apply { mkdirs() }
    open val applicationContext: Context get() = this

    fun getString(id: Int): String = resources.getString(id)
    fun getString(id: Int, vararg args: Any?): String = resources.getString(id, *args)
    fun getText(id: Int): CharSequence = resources.getString(id)

    /** Where [startActivity] goes: DELOS for Linux's host routes the request by [Intent.className]. */
    var activityStarter: (Intent) -> Unit = { Log.w("Context", "no host for ${it.className}") }

    fun startActivity(intent: Intent) = activityStarter(intent)

    private val prefs = HashMap<String, SharedPreferences>()

    @Synchronized
    fun getSharedPreferences(name: String, @Suppress("UNUSED_PARAMETER") mode: Int): SharedPreferences =
        prefs.getOrPut(name) { JsonSharedPreferences(File(dataDir, "shared_prefs/$name.json")) }

    companion object {
        const val MODE_PRIVATE = 0
    }
}

/** The app's [Context]; DELOS for Linux provides it at the root of the window. */
val LocalContext = staticCompositionLocalOf<Context> { error("DELOS for Linux provides LocalContext at the root") }

object PreferenceManager {
    fun getDefaultSharedPreferences(context: Context): SharedPreferences =
        context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
}

/** DELOS for Linux has one window and one [Context]: the shell's Activity is that context. */
typealias Activity = Context

/** The window's [Activity] (its [Context]); DELOS for Linux provides it at the root. */
val LocalActivity = androidx.compose.runtime.staticCompositionLocalOf<Activity?> { null }

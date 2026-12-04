package com.limelight.update

import com.limelight.BuildConfig
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

/**
 * The one [UpdateController] of the process, as on Android, for DELOS for Linux. DELOS for Linux has no update installer:
 * a release's downloads are Android APKs, so the check asks for none of them (no ABIs) and a newer release is reported as
 * [CheckResult.NoDownload], never offered. The offer card stays idle; Settings > About > Check now still says what is there.
 */
object Updates {
    @Volatile private var instance: UpdateController? = null
    private val client by lazy { OkHttpClient() }

    /** The controller; the first call creates it and removes what an earlier run left in the cache. */
    fun controller(context: Context): UpdateController = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    /** The controller if it exists. */
    fun peek(): UpdateController? = instance

    fun store(context: Context): UpdateStore = UpdateStore(PreferenceManager.getDefaultSharedPreferences(context.applicationContext))

    private fun create(app: Context): UpdateController {
        val store = store(app)
        fun policy() = UpdatePolicy(BuildConfig.DEBUG, if (BuildConfig.DEBUG) store.debugServer else null)
        fun http() = UpdateHttp(client, "Delos/${BuildConfig.VERSION_NAME}", policy().allowCleartext)
        val log = { message: String -> DiagLog.i("Update", message) }
        return UpdateController(
            store,
            checker = { UpdateChecker(http(), store, policy(), BuildConfig.VERSION_NAME, emptyList(), System::currentTimeMillis, log) },
            http = ::http,
            installer = NoUpdateInstaller,
            cacheDir = app.cacheDir,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            io = Dispatchers.IO,
            clock = System::currentTimeMillis,
            log = log,
        ).also { it.cleanCache() }
    }
}

/** DELOS for Linux installs no APK: nothing is ever offered ([Updates]), so nothing reaches this installer. */
private object NoUpdateInstaller : ApkInstaller {
    override fun canInstall(): Boolean = false

    override fun openPermissionSettings() = Unit

    override fun install(apk: File): Unit = throw IOException("DELOS for Linux has no update installer")
}

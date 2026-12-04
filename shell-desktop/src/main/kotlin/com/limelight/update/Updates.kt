package com.limelight.update

import com.google.gson.JsonParser
import com.limelight.BuildConfig
import com.limelight.R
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
 * The one [UpdateController] of the process, as on Android, for DELOS for Linux. DELOS for Linux is released on its own
 * (DELOS-STREAM/DELOS-linux, pre-releases tagged `preview-N`) and installs nothing itself: [LinuxReleaseCheck] compares the newest
 * preview with this build's ([BuildConfig.LINUX_PREVIEW]) and a newer one is offered with its release page, which the card opens.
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
        fun http() = UpdateHttp(client, "Delos/${BuildConfig.VERSION_NAME}", false)
        val log = { message: String -> DiagLog.i("Update", message) }
        return UpdateController(
            store,
            checker = {
                LinuxReleaseCheck(http(), store, BuildConfig.VERSION_NAME, BuildConfig.LINUX_PREVIEW,
                    label = { preview -> app.resources.getString(R.string.update_linux_preview_label, preview) }, log = log)
            },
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

/**
 * DELOS for Linux's check: one request for the newest releases of DELOS-STREAM/DELOS-linux (pre-releases included, which GitHub's
 * `releases/latest` never returns), the highest `preview-N` that is not a draft, and an offer when N is above [installedPreview].
 * A build without a preview number (a development run) asks nothing. Blocking; call it off the main thread.
 */
internal class LinuxReleaseCheck(
    private val http: UpdateHttp,
    private val store: UpdateStore,
    private val version: String,
    private val installedPreview: Int,
    private val label: (Int) -> String,
    private val log: (String) -> Unit,
) : UpdateCheck {
    override fun check(): CheckResult {
        if (!store.enabled) return CheckResult.Disabled
        if (installedPreview <= 0) return CheckResult.DebugBuild
        return try {
            val body = http.latest(RELEASES_URL, null) as? Latest.Body ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER)
            val newest = newestPreview(body.text) ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER).also { log("no preview release in the answer") }
            log("newest release ${newest.tag}, installed preview $installedPreview")
            if (newest.number <= installedPreview) return CheckResult.UpToDate(newest.tag)
            val semVer = SemVer.parse(version) ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER)
            CheckResult.Available(UpdateCandidate(newest.tag, semVer, ReleaseNotes.summary(newest.notes), "", "", 0, "",
                pageUrl = newest.page, label = label(newest.number)))
        } catch (e: UpdateException) {
            log("check failed: ${e.kind} ${e.message}")
            CheckResult.Failed(e.kind)
        } catch (e: IOException) {
            log("check failed: ${e.javaClass.simpleName}")
            CheckResult.Failed(UpdateErrorKind.NETWORK)
        }
    }

    /** A `preview-N` release: its tag, N, its page and its notes. */
    data class Preview(val tag: String, val number: Int, val page: String, val notes: String)

    companion object {
        const val RELEASES_URL = "https://api.github.com/repos/DELOS-STREAM/DELOS-linux/releases?per_page=30"
        private val TAG = Regex("preview-(\\d+)")

        /** The highest non-draft `preview-N` release with an https page in GitHub's release list [json]; null when there is none. */
        fun newestPreview(json: String): Preview? {
            val list = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            return list.mapNotNull { element ->
                val release = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                fun text(name: String) = release.get(name)?.takeIf { it.isJsonPrimitive }?.asString
                if (release.get("draft")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) return@mapNotNull null
                val tag = text("tag_name") ?: return@mapNotNull null
                val number = TAG.matchEntire(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val page = text("html_url")?.takeIf { it.startsWith("https://github.com/") } ?: return@mapNotNull null
                Preview(tag, number, page, text("body").orEmpty())
            }.maxByOrNull { it.number }
        }
    }
}

/** DELOS for Linux installs no APK: its offers carry a release page ([LinuxReleaseCheck]), so nothing reaches this installer. */
private object NoUpdateInstaller : ApkInstaller {
    override fun canInstall(): Boolean = false

    override fun openPermissionSettings() = Unit

    override fun install(apk: File): Unit = throw IOException("DELOS for Linux has no update installer")
}

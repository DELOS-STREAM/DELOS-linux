package com.limelight.update

import com.google.gson.JsonParser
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
 * The one [UpdateController] of the process, as on Android, for DELOS for Linux. DELOS for Linux is released in its own repository
 * (DELOS-STREAM/DELOS-linux, tagged `vX.Y.Z` with DELOS's one version) and installs nothing itself: [LinuxReleaseCheck] compares the
 * newest release with this build's version and a newer one is offered with its release page, which the card opens.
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
                LinuxReleaseCheck(http(), store, BuildConfig.VERSION_NAME, offersUpdates = !BuildConfig.DEBUG, log = log)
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
 * DELOS for Linux's check: one request for the newest releases of DELOS-STREAM/DELOS-linux, the highest `vX.Y.Z` that is neither a
 * draft nor a pre-release (as on Android, release candidates are never offered), and an offer when it is above the installed
 * [version]. A debug build ([offersUpdates] false) asks nothing. Blocking; call it off the main thread.
 */
internal class LinuxReleaseCheck(
    private val http: UpdateHttp,
    private val store: UpdateStore,
    private val version: String,
    private val offersUpdates: Boolean,
    private val log: (String) -> Unit,
) : UpdateCheck {
    override fun check(): CheckResult {
        if (!store.enabled) return CheckResult.Disabled
        if (!offersUpdates) return CheckResult.DebugBuild
        val installed = SemVer.parse(version) ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER)
        return try {
            val body = http.latest(RELEASES_URL, null) as? Latest.Body ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER)
            val newest = newestRelease(body.text) ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER).also { log("no release in the answer") }
            log("newest release ${newest.tag}, installed $version")
            if (newest.version <= installed) return CheckResult.UpToDate(newest.tag)
            CheckResult.Available(UpdateCandidate(newest.tag, newest.version, ReleaseNotes.summary(newest.notes), "", "", 0, "",
                pageUrl = newest.page))
        } catch (e: UpdateException) {
            log("check failed: ${e.kind} ${e.message}")
            CheckResult.Failed(e.kind)
        } catch (e: IOException) {
            log("check failed: ${e.javaClass.simpleName}")
            CheckResult.Failed(UpdateErrorKind.NETWORK)
        }
    }

    /** A `vX.Y.Z` release: its tag, version, page and notes. */
    data class Release(val tag: String, val version: SemVer, val page: String, val notes: String)

    companion object {
        const val RELEASES_URL = "https://api.github.com/repos/DELOS-STREAM/DELOS-linux/releases?per_page=30"

        /**
         * The highest `vX.Y.Z` release that is neither a draft nor a pre-release and has a GitHub page, in GitHub's release list [json]
         * (the earlier `preview-N` pre-releases never count); null when there is none.
         */
        fun newestRelease(json: String): Release? {
            val list = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            return list.mapNotNull { element ->
                val release = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                fun text(name: String) = release.get(name)?.takeIf { it.isJsonPrimitive }?.asString
                fun flag(name: String) = release.get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                if (flag("draft") || flag("prerelease")) return@mapNotNull null
                val tag = text("tag_name")?.takeIf { it.startsWith("v") } ?: return@mapNotNull null
                val version = SemVer.parseTag(tag) ?: return@mapNotNull null
                val page = text("html_url")?.takeIf { it.startsWith("https://github.com/") } ?: return@mapNotNull null
                Release(tag, version, page, text("body").orEmpty())
            }.maxByOrNull { it.version }
        }
    }
}

/** DELOS for Linux installs no APK: its offers carry a release page ([LinuxReleaseCheck]), so nothing reaches this installer. */
private object NoUpdateInstaller : ApkInstaller {
    override fun canInstall(): Boolean = false

    override fun openPermissionSettings() = Unit

    override fun install(apk: File): Unit = throw IOException("DELOS for Linux has no update installer")
}

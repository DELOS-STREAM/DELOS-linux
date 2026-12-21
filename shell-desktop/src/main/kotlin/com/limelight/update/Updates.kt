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
import kotlin.system.exitProcess

/**
 * The one [UpdateController] of the process, as on Android, for DELOS for Linux (docs/UPDATES.md, "DELOS for Linux"). DELOS for Linux is
 * released in its own repository (DELOS-STREAM/DELOS-linux, tagged `vX.Y.Z` with DELOS's one version). [LinuxReleaseCheck] offers the
 * newest release with the package of this install ([LinuxInstall]) and its SHA-256; [LinuxPackageInstaller] installs it and starts the
 * new DELOS. An install the updater does not know (a development run) is offered with the release page instead.
 */
object Updates {
    @Volatile private var instance: UpdateController? = null
    private val client by lazy { OkHttpClient() }

    /**
     * Starts the installed DELOS with the command given and ends this one; DELOS for Linux's window sets it (it closes its single
     * instance first, so the new DELOS does not hand itself over to this one). Without it the command starts and the process ends.
     */
    @Volatile var restart: (List<String>) -> Unit = { command ->
        runCatching { ProcessBuilder(command).start() }
        exitProcess(0)
    }

    /** The install of this DELOS, read once. */
    internal val install: LinuxInstall? by lazy {
        LinuxInstall.detect(System.getenv(), LinuxInstall.appRoot(System.getProperty("skiko.library.path")),
            File(System.getProperty("user.home")), System.getProperty("os.arch").orEmpty())
    }

    /** Whether installing an update asks for the user's password (the Arch package). */
    val asksPassword: Boolean get() = install?.asksPassword == true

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
        val install = install
        log("install: ${install ?: "unknown, offers open the release page"}")
        val installer = install?.let { LinuxPackageInstaller(it, { File(app.cacheDir, "updates/unpacked") }, ProcessRunner.SYSTEM, log) }
        return UpdateController(
            store,
            checker = {
                LinuxReleaseCheck(http(), store, BuildConfig.VERSION_NAME, offersUpdates = !BuildConfig.DEBUG, install = install, log = log)
            },
            http = ::http,
            installer = installer ?: NoUpdateInstaller,
            cacheDir = app.cacheDir,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            io = Dispatchers.IO,
            clock = System::currentTimeMillis,
            log = log,
            fileName = LinuxInstall.FILE_NAME,
            maxBytes = LinuxInstall.MAX_BYTES,
        ).also { controller ->
            installer?.onResult = controller::onInstallResult
            installer?.restart = { command -> log("starting the new DELOS"); restart(command) }
            controller.cleanCache()
        }
    }
}

/**
 * DELOS for Linux's check: one request for the newest releases of DELOS-STREAM/DELOS-linux, the highest `vX.Y.Z` that is neither a
 * draft nor a pre-release (as on Android, release candidates are never offered), and an offer when it is above the installed
 * [version]: with the package of [install] and its line of the release's `SHA256SUMS`, or, for an unknown install, with the release page.
 * A newer release without that package or its checksum is [CheckResult.NoDownload]. A debug build ([offersUpdates] false) asks nothing.
 * Blocking; call it off the main thread.
 */
internal class LinuxReleaseCheck(
    private val http: UpdateHttp,
    private val store: UpdateStore,
    private val version: String,
    private val offersUpdates: Boolean,
    private val install: LinuxInstall?,
    private val log: (String) -> Unit,
) : UpdateCheck {
    override fun check(): CheckResult {
        if (!store.enabled) return CheckResult.Disabled
        if (!offersUpdates) return CheckResult.DebugBuild
        val installed = SemVer.parse(version) ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER)
        return try {
            val body = http.latest(RELEASES_URL, null) as? Latest.Body ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER)
            val newest = newestRelease(body.text) ?: return CheckResult.Failed(UpdateErrorKind.BAD_ANSWER).also { log("no release in the answer") }
            val release = newest.release
            log("newest release ${release.tag}, installed $version")
            if (release.version <= installed) return CheckResult.UpToDate(release.tag)
            val notes = ReleaseNotes.summary(release.notes)
            if (install == null) return CheckResult.Available(UpdateCandidate(release.tag, release.version, notes, "", "", 0, "", pageUrl = newest.page))
            val name = release.version.toString()
            val file = release.assets.firstOrNull { install.matches(it.name, name) && LinuxInstall.FILE_NAME.matches(it.name) }
            val sums = release.assets.firstOrNull { it.name == CHECKSUMS }
            if (file == null || sums == null || file.size <= 0 || file.size > LinuxInstall.MAX_BYTES) {
                log("no offer: ${release.tag} has no usable package for $install or no $CHECKSUMS")
                return CheckResult.NoDownload(release.tag)
            }
            val sha = Checksums.parse(http.text(sums.url))[file.name]
                ?: return CheckResult.NoDownload(release.tag).also { log("no offer: $CHECKSUMS has no line for ${file.name}") }
            CheckResult.Available(UpdateCandidate(release.tag, release.version, notes, file.name, file.url, file.size, sha))
        } catch (e: UpdateException) {
            log("check failed: ${e.kind} ${e.message}")
            CheckResult.Failed(e.kind)
        } catch (e: IOException) {
            log("check failed: ${e.javaClass.simpleName}")
            CheckResult.Failed(UpdateErrorKind.NETWORK)
        }
    }

    /** A `vX.Y.Z` release and its GitHub [page]. */
    data class Newest(val release: Release, val page: String)

    companion object {
        const val RELEASES_URL = "https://api.github.com/repos/DELOS-STREAM/DELOS-linux/releases?per_page=30"

        /** The checksum list every DELOS for Linux release carries (`sha256sum` lines). */
        const val CHECKSUMS = "SHA256SUMS"

        /**
         * The highest `vX.Y.Z` release that is neither a draft nor a pre-release and has a GitHub page, in GitHub's release list [json]
         * (the earlier `preview-N` pre-releases never count); null when there is none.
         */
        fun newestRelease(json: String): Newest? {
            val list = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            return list.mapNotNull { element ->
                val parsed = ReleaseParser.parse(element.toString()) as? ParsedRelease.Usable ?: return@mapNotNull null
                if (!parsed.release.tag.startsWith("v")) return@mapNotNull null
                val page = element.asJsonObject.get("html_url")?.takeIf { it.isJsonPrimitive }?.asString
                    ?.takeIf { it.startsWith("https://github.com/") } ?: return@mapNotNull null
                Newest(parsed.release, page)
            }.maxByOrNull { it.release.version }
        }
    }
}

/** An install the updater does not know: its offers carry a release page ([LinuxReleaseCheck]), so nothing reaches this installer. */
private object NoUpdateInstaller : ApkInstaller {
    override fun canInstall(): Boolean = false

    override fun openPermissionSettings() = Unit

    override fun install(apk: File): Unit = throw IOException("this DELOS for Linux install cannot update itself")
}

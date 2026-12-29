package com.limelight.xbox

import com.limelight.diag.DiagLog
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Log
import com.limelight.shell.platform.StreamActivity
import com.limelight.ps.PsRoutes
import com.limelight.shell.StreamStops
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.HttpMetadataProviders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.Locale

/** The signed-in account's parts that the interface and a stream share: one owner of the tokens, or two would renew them against each other. */
internal class XboxService private constructor(private val context: Context) {
    val log = XboxLog { Log.i(TAG, it); DiagLog.i(TAG, it) }
    val http: XboxHttp = OkXboxHttp()
    val store = XboxTokenStore(context, log)
    val profiles = XboxProfiles(http, OkXboxPictures, log)
    val profileStore = XboxProfileCache(context, log)

    /** Opens the Keystore the first time: off the main thread. */
    val tokens by lazy { XboxTokens(http, SystemXboxClock, store, log) }

    /** The cloud's library; its files are left out of backups. The main thread's. */
    val library: XboxLiveLibrary by lazy {
        XboxLiveLibrary(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), http, { tokens }, store, XboxLibraryStore(File(context.filesDir, FOLDER), log), OkXboxPictures, { XboxPlayTime(tokens, log) },
            SystemXboxClock, log, locale = { Locale.getDefault().run { if (country.isEmpty()) language else "$language-$country" } },
            streaming = { StreamActivity.instance != null || StreamStops.busy }, metered = { PsRoutes.metered?.invoke(context) == true },
            facts = XboxGameFacts(GameMetadataStore(File(context.filesDir, "$FOLDER/facts"), { context.getSharedPreferences("xbox", Context.MODE_PRIVATE) }, HttpMetadataProviders(), System::currentTimeMillis, Dispatchers.IO, Dispatchers.Main)),
            playedStore = XboxPlayed.store(context))
    }

    /** What is installed on the account's consoles. The main thread's. */
    val consoleGames: XboxLiveConsoleGames by lazy {
        XboxLiveConsoleGames(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), SystemXboxClock, log) { XboxCommands(http, tokens, log) { java.util.UUID.randomUUID().toString() }.games(it) }
    }

    /** The choice of the cloud's server. The main thread's. */
    val servers: XboxServers by lazy { XboxLiveServers({ tokens }, store, SystemXboxClock, log, streaming = { StreamActivity.instance != null }) }

    companion object {
        /** In both backup rules (BackupRulesTest). */
        const val FOLDER = "xbox-cloud"

        const val TAG = "XBOX" // l10n-ignore
        private var instance: XboxService? = null

        @Synchronized
        fun get(context: Context): XboxService = instance ?: XboxService(context.applicationContext).also { instance = it }
    }
}

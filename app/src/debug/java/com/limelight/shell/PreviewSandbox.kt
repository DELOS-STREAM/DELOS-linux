package com.limelight.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import com.limelight.diag.ProblemMonitor
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.Library
import com.limelight.shell.data.Pc
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.data.Profiles
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.StartupStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Debug builds only: preferences that live in memory and vanish with the process. The preview sandbox ([PreviewContext]) hands them
 * out instead of the app's preference files, so a screen preview never writes the user's settings, profiles or paired PCs.
 */
internal class MemoryPrefs : SharedPreferences {
    private val store = HashMap<String, Any>()
    private val listeners = CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = synchronized(store) { HashMap(store) }
    override fun getString(key: String, defValue: String?): String? = synchronized(store) { store[key] as? String } ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        synchronized(store) { (store[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet() } ?: defValues
    override fun getInt(key: String, defValue: Int): Int = synchronized(store) { store[key] as? Int } ?: defValue
    override fun getLong(key: String, defValue: Long): Long = synchronized(store) { store[key] as? Long } ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = synchronized(store) { store[key] as? Float } ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = synchronized(store) { store[key] as? Boolean } ?: defValue
    override fun contains(key: String): Boolean = synchronized(store) { store.containsKey(key) }
    override fun edit(): SharedPreferences.Editor = Edit()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners += listener
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners -= listener
    }

    private inner class Edit : SharedPreferences.Editor {
        private val staged = LinkedHashMap<String, Any?>()
        private var cleared = false

        private fun stage(key: String, value: Any?): SharedPreferences.Editor {
            staged[key] = value
            return this
        }

        override fun putString(key: String, value: String?) = stage(key, value)
        override fun putStringSet(key: String, value: MutableSet<String>?) = stage(key, value?.toSet())
        override fun putInt(key: String, value: Int) = stage(key, value)
        override fun putLong(key: String, value: Long) = stage(key, value)
        override fun putFloat(key: String, value: Float) = stage(key, value)
        override fun putBoolean(key: String, value: Boolean) = stage(key, value)
        override fun remove(key: String) = stage(key, null)

        override fun clear(): SharedPreferences.Editor {
            cleared = true
            return this
        }

        override fun commit(): Boolean {
            flush()
            return true
        }

        override fun apply() = flush()

        private fun flush() {
            val changed = LinkedHashSet<String>()
            synchronized(store) {
                if (cleared) {
                    changed += store.keys
                    store.clear()
                }
                staged.forEach { (key, value) ->
                    if (value == null) {
                        if (store.remove(key) != null) changed += key
                    } else if (store.put(key, value) != value) changed += key
                }
            }
            changed.forEach { key -> listeners.forEach { it.onSharedPreferenceChanged(this@MemoryPrefs, key) } }
        }
    }
}

/**
 * Debug builds only: the context the screen previews run the real shell in. Preferences are [MemoryPrefs], every directory (files, cache,
 * databases) is under [root], the application context is this one, and no service is ever bound; everything else is the activity's.
 */
internal class PreviewContext(base: Context, private val root: File) : ContextWrapper(base) {
    private val prefs = HashMap<String, MemoryPrefs>()

    private fun dir(name: String) = File(root, name).apply { mkdirs() }

    override fun getApplicationContext(): Context = this
    // Before Android 12 a context hands these to its application context: this one, without an end
    override fun registerComponentCallbacks(callback: android.content.ComponentCallbacks) = baseContext.registerComponentCallbacks(callback)
    override fun unregisterComponentCallbacks(callback: android.content.ComponentCallbacks) = baseContext.unregisterComponentCallbacks(callback)
    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
        val created: Boolean
        val shared = synchronized(prefs) {
            created = name.orEmpty() !in prefs
            prefs.getOrPut(name.orEmpty()) { MemoryPrefs() }
        }
        // A preview is a screen the device benchmark has already been seen on, so a start never turns into the benchmark page
        if (created && name == com.limelight.shell.settings.GpuFitStore.FILE) com.limelight.shell.settings.GpuFitStore(this).markDeviceBenchmarkSeen()
        return shared
    }
    override fun deleteSharedPreferences(name: String?): Boolean = synchronized(prefs) { prefs.remove(name.orEmpty()) != null }
    override fun moveSharedPreferencesFrom(sourceContext: Context?, name: String?): Boolean = false
    override fun getFilesDir(): File = dir("files")
    override fun getNoBackupFilesDir(): File = dir("no-backup")
    override fun getCacheDir(): File = dir("cache")
    override fun getCodeCacheDir(): File = dir("code-cache")
    override fun getDir(name: String?, mode: Int): File = dir("app_${name.orEmpty()}")
    override fun getExternalFilesDir(type: String?): File = dir("external-files/${type.orEmpty()}")
    override fun getExternalCacheDir(): File = dir("external-cache")
    override fun getDatabasePath(name: String?): File = File(dir("databases"), name.orEmpty())
    override fun getFileStreamPath(name: String?): File = File(filesDir, name.orEmpty())
    override fun openFileInput(name: String?): FileInputStream = FileInputStream(getFileStreamPath(name))
    override fun openFileOutput(name: String?, mode: Int): FileOutputStream = FileOutputStream(getFileStreamPath(name), mode and MODE_APPEND != 0)
    override fun deleteFile(name: String?): Boolean = getFileStreamPath(name).delete()
    override fun fileList(): Array<String> = filesDir.list() ?: emptyArray()
    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean = false
}

/** Debug builds only: pairing that shows its fixed PIN and then waits, as it does while nobody enters it on the PC. */
internal class PreviewSetup(context: Context, repo: PcRepository, profiles: ProfileStore) : PcSetup(context, repo, profiles) {
    override fun newPin(): String = PreviewFixtures.PIN
    override suspend fun pair(pc: Pc, pin: String, passphrase: String?): PcSetup.PairResult = awaitCancellation()
}

/**
 * What a shell preview opens: the [screen] (it gets the world, to pick a fake PC or game) and a [layer] over it. [after] sets more state
 * on the shell once it exists (a problem to offer, a portal, a settings tab); [presses] are keys (`KeyEvent` codes such as the Start
 * button or the D-pad) the preview presses through the activity 3 s after the start, 500 ms apart, as a controller would: to open what
 * they open (the context menu, the game overview, a row's popup).
 */
internal class ShellRoute(
    val layer: Layer? = null,
    val after: (PreviewWorld) -> Unit = {},
    val presses: List<Int> = emptyList(),
    val screen: (PreviewWorld) -> Screen,
)

/**
 * Debug builds only: everything the real [Shell] needs, with fake data and no way to reach the user's data: a [PreviewContext] (memory
 * preferences, files in a cache folder that is emptied at each start), a [PcRepository] that was never bound to the service and is
 * fed [PreviewFixtures] PCs, the artwork and metadata stores of the fixtures (no network), and a [ProfileStore] that never has a
 * profile (a profile would be projected into the user's stream settings profiles); the profiles the screens show are
 * [PreviewFixtures.profiles] (`Shell`'s `previewProfiles`). The appearance is the defaults, in [PreviewFixtures.look]'s theme and palette; it is
 * kept in the memory preferences, so the user's settings are not touched.
 */
internal class PreviewWorld(base: Context, activity: Activity, route: ShellRoute, interfaceSize: Int) {
    private val root = File(base.cacheDir, "screen-previews").apply {
        deleteRecursively()
        mkdirs()
    }
    val context = PreviewContext(base, root)
    val profiles = ProfileStore(context, later = { _, _ -> })
    val keys = GlobalKeys()
    val appearanceStore = AppearanceStore(profiles::settings)
    val startupStore = StartupStore(profiles::settings)
    val repo = PcRepository(context, profiles::settings)
    val boxArt = BoxArtCache(context) { null }
    val artwork: ArtworkStore = PreviewArtworkStore(context)
    val metadata = GameMetadataStore(
        root = File(context.filesDir, "game-metadata"), settings = profiles::settings, providers = PreviewMetadataProviders,
        clock = { PreviewFixtures.NOW }, io = Dispatchers.IO, main = Dispatchers.Main,
    )
    val igdbImages = IgdbImageCache(context)
    val launcher = GameLauncher(activity, repo)
    val setup: PcSetup = PreviewSetup(context, repo, profiles)
    val links = MutableStateFlow<ShellLink?>(null)
    val results = MutableStateFlow<StreamResult?>(null)
    val previewProfiles: Profiles = PreviewFixtures.profiles()
    val shell: ShellState

    /**
     * The paired PlayStation consoles of the screens: a store of the sandbox, put in place of the app's one (the screens ask
     * `PsConsoleStore.get`) while the world lives, so a preview never shows or changes the user's consoles. It starts empty.
     */
    val psConsoles = com.limelight.shell.ps.PsConsoleStore(context)
    private val psInstance = com.limelight.shell.ps.PsConsoleStore::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val appPsConsoles = psInstance.get(null)

    init {
        psInstance.set(null, psConsoles)
        // The shell offers a report for a crash of an earlier run, once per process: that was this call, so no card covers a preview
        runCatching { ProblemMonitor.detectAtStart(context) }
        appearanceStore.update { it.copy(followSystem = false, dark = PreviewFixtures.look.dark, palette = PreviewFixtures.look.palette,
            reducedMotion = PreviewFixtures.look.reducedMotion, interfaceSize = interfaceSize) }
        startupStore.update { it.copy(defaultPc = PreviewFixtures.ACTIVE_PC) }
        PreviewFixtures.seed(repo, profiles.settings())
        checkNotNull(repo.library.value as? Library.Ready) { "The preview library did not load" } // l10n-ignore
        shell = ShellState(route.screen(this))
        route.layer?.let { shell.openLayer(it, FocusTracker()) }
        route.after(this)
    }

    /** The games of the active fake PC, once the repository has parsed them. */
    val library: Library.Ready get() = repo.library.value as Library.Ready

    /** Adds the fake consoles of [PreviewFixtures.psConsoles] to [psConsoles]. */
    fun pairConsoles() {
        PreviewFixtures.psConsoles().forEach { (name, address, console) -> psConsoles.add(name, address, console) }
    }

    /** The service has reported every PC and none is paired: Home's "no PC" state (the repository waits for that report). */
    fun forgetPcs() {
        PcRepository::class.java.getDeclaredField("everyPcReported").apply { isAccessible = true }.setBoolean(repo, true)
        repo.pcs.value.forEach { repo.forget(it.uuid) }
    }

    fun close() {
        profiles.streamProfiles.close()
        if (psInstance.get(null) === psConsoles) psInstance.set(null, appPsConsoles)
        com.limelight.shell.side.ShellSide.set(com.limelight.shell.side.PlatformSide.PC)
    }
}

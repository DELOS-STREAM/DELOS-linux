package com.limelight.shell.data

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.AtomicFile
import com.limelight.shell.platform.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.limelight.shell.platform.PreferenceManager
import com.google.gson.Gson
import com.limelight.diag.DiagLog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * A game the store looks up: [scope] and [id] name it, [folder] is where its record lies under the store's root. [match] picks the
 * provider's entry for [name], which is only asked for when a search is due, off the main thread. [timeOnly]: neither HDR facts nor Steam's tags are asked for.
 */
internal class MetadataSubject(
    val scope: String, val id: String, val name: () -> String, val folder: () -> String, val timeOnly: Boolean = false,
    val match: (List<MetadataCandidate>) -> MetadataCandidate?,
) {
    val key: String get() = "$scope/$id"
}

/** Provider data and matches are device-local; filters follow the active Delos profile. */
class GameMetadataStore internal constructor(
    private val root: File,
    private val settings: () -> SharedPreferences,
    private val providers: MetadataProviders,
    private val clock: () -> Long,
    private val io: CoroutineDispatcher,
    private val main: CoroutineDispatcher,
) {
    constructor(
        context: Context,
        settings: () -> SharedPreferences = {
            PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        },
    ) : this(
        File(context.applicationContext.filesDir, "game-metadata"), settings, HttpMetadataProviders(),
        System::currentTimeMillis, Dispatchers.IO, Dispatchers.Main,
    )

    private val gson = Gson()
    private val states = mutableStateMapOf<String, GameMetadataState>()
    private val initialized = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val locks = HashMap<String, Mutex>()
    private val network = Semaphore(2)
    /** The keys of records whose details were just answered, before the rest of their lookup. */
    private val detailed = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private val emptyState = GameMetadataState()
    private val resolvedEmptyState = GameMetadataState(resolved = true)
    private var filterState by mutableStateOf(readFilters())

    /** Games being fetched from providers; cached/backed-off reads never start a batch. */
    val progress = mutableStateOf<ArtworkProgress?>(null)
    private val progressMutex = Mutex()
    private val progressBatches = ArrayList<ProgressBatch>()

    val proxyAvailable: Boolean get() = providers.proxyAvailable

    val filters: MetadataFilters get() = filterState

    fun reloadFilters() { filterState = readFilters() }

    /** Applies and keeps the filter; each row is a comma-separated list (genre and theme ids, HDR and length names). */
    fun updateFilters(value: MetadataFilters) {
        filterState = value
        settings().edit()
            .putString(KEY_GENRES, value.genres.sorted().joinToString(","))
            .putString(KEY_THEMES, value.themes.sorted().joinToString(","))
            .putString(KEY_HDR, value.hdr.sorted().joinToString(",") { it.name })
            .putString(KEY_LENGTH, value.length.sorted().joinToString(",") { it.name })
            .remove(KEY_OLD_GENRE).remove(KEY_OLD_THEME)
            .apply()
    }

    fun entry(pc: Pc, app: App): GameMetadataState =
        if (BundledArtwork.kind(app) != null) resolvedEmptyState else states[key(pc, app)] ?: emptyState

    private fun entry(game: MetadataSubject): GameMetadataState = states[game.key] ?: emptyState

    private fun subject(pc: Pc, app: App) =
        MetadataSubject(pc.uuid, "${app.id}", { app.name }, { "pc-${Uri.encode(pc.uuid)}" }) { chooseMatch(app.name, it) }

    /** Every genre any of [apps] has in the records published so far, by name. */
    fun genres(pc: Pc, apps: List<App>): List<GameGenre> = apps.asSequence()
        .flatMap { entry(pc, it).data?.candidate?.genres.orEmpty().asSequence() }
        .distinctBy { it.id }.sortedBy { it.name }.toList()

    /** Every theme any of [apps] has in the records published so far, by name. */
    fun themes(pc: Pc, apps: List<App>): List<GameGenre> = apps.asSequence()
        .flatMap { entry(pc, it).data?.candidate?.themes.orEmpty().asSequence() }
        .distinctBy { it.id }.sortedBy { it.name }.toList()

    /**
     * Publishes every cached record first, so filters and the genre list are complete immediately, and only
     * then refreshes the stale ones with bounded concurrency. A slow provider never hides cached games.
     */
    suspend fun ensureLibrary(pc: Pc, apps: List<App>) {
        val games = apps.filter { BundledArtwork.kind(it) == null }
        for (app in games) {
            currentCoroutineContext().ensureActive()
            subject(pc, app).let { lock(it).withLock { loadLocked(it) } }
        }
        val now = clock()
        val pending = games.filter { refreshDue(entry(pc, it).data, now) }
        if (pending.isNotEmpty() && !providers.proxyAvailable) {
            for (app in pending) ensure(pc, app)
            return
        }
        val gate = Semaphore(LIBRARY_CONCURRENCY)
        if (pending.isNotEmpty()) withProgressBatch(pending.size) { batch ->
            coroutineScope {
                for (app in pending) launch {
                    gate.withPermit {
                        val fetched = ensure(subject(pc, app), force = false, batch = batch)
                        finishProgressGame(batch, fetched)
                    }
                }
            }
        }
        // Then every matched game's details, quietly, a few at a time: the library's description, ratings and facts show for
        // each game as it is focused, not only for one focused for a second (owner, 2026-12-21: many games had none)
        val details = games.filter { detailsDue(entry(pc, it).data ?: return@filter false, clock()) }
        if (details.isEmpty() || !providers.proxyAvailable) return
        coroutineScope {
            for (app in details) launch { gate.withPermit { ensureDetails(pc, app) } }
        }
    }

    suspend fun ensure(pc: Pc, app: App, force: Boolean = false) {
        if (BundledArtwork.kind(app) == null) ensure(subject(pc, app), force, batch = null)
    }

    /**
     * The record of [game]: from the device, looked up or refreshed when that is due, and with the matched entry's details. [early] is told the record as
     * soon as its details are answered, also when another caller asked for them: the time to beat may take seconds longer.
     */
    internal suspend fun record(game: MetadataSubject, early: suspend (GameMetadata) -> Unit = {}): GameMetadata? = coroutineScope {
        val tells = launch(start = CoroutineStart.UNDISPATCHED) {
            early(detailed.onSubscription { emit(game.key) }.filter { it == game.key }
                .mapNotNull { entry(game).data?.takeIf { it.detailsUpdatedAt > 0 || it.detailsFailedAt > 0 } }.first())
        }
        try {
            ensure(game, force = false, batch = null)
            ensureDetails(game)
        } finally {
            tells.cancel()
        }
        entry(game).data
    }

    /** What the device has of [game], however old; never waits for a lookup that runs. */
    internal suspend fun kept(game: MetadataSubject): GameMetadata? =
        if (game.key in initialized) entry(game).data else lock(game).withLock { loadLocked(game) }.data

    /** Whether [game] is being looked up right now, so that what is kept of it may still be a part. */
    internal fun busy(game: MetadataSubject): Boolean = entry(game).loading

    /** Nothing of any game stays, in memory or on the device. */
    internal suspend fun forget() {
        withContext(io) { root.deleteRecursively() }
        initialized.clear()
        withContext(NonCancellable + main) { states.clear() }
    }

    /**
     * Fetches the matched game's overview details ([GameMetadata.details]) when [detailsDue]; a record not matched yet is looked up
     * first. [force] only ignores a failure's backoff: fresh details (or a fresh "no such game") are never asked for again. A failure
     * keeps the earlier details and is remembered in [GameMetadata.detailsFailedAt].
     */
    suspend fun ensureDetails(pc: Pc, app: App, force: Boolean = false) {
        if (BundledArtwork.kind(app) == null) ensureDetails(subject(pc, app), force)
    }

    private suspend fun ensureDetails(game: MetadataSubject, force: Boolean = false) {
        val loaded = lock(game).withLock { loadLocked(game) }
        if (loaded.data?.candidate == null) ensure(game, force = false, batch = null)
        lock(game).withLock {
            val key = game.key
            val previous = loadLocked(game)
            val data = previous.data ?: return
            val candidate = data.candidate ?: return
            val now = clock()
            // An explicit request ignores only the failure backoff
            if (!detailsDue(if (force) data.copy(detailsFailedAt = 0) else data, now)) return
            if (!providers.proxyAvailable) return
            publish(key, previous.copy(detailsLoading = true))
            try {
                val answered = network.withPermit { askDetails(game, data) }
                try {
                    withContext(io) { write(game, answered) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The in-memory state below still suppresses retries for this session.
                }
                publish(key, previous.copy(data = answered))
                detailed.emit(key)
            } finally {
                clearDetailsLoading(key)
            }
        }
    }

    /** [data] with its entry's details as the provider has them now, or with the time it failed; the caller holds a permit and keeps the answer. */
    private suspend fun askDetails(game: MetadataSubject, data: GameMetadata): GameMetadata {
        val candidate = data.candidate ?: return data
        return try {
            val json = blocking { providers.details(candidate.id) }
            val details = json?.let { GameDetailsParser.parse(it) ?: throw IgdbMetadataException("IGDB returned invalid game details") }
            if (details != null && details.id != candidate.id) throw IgdbMetadataException("IGDB returned another game's details")
            currentCoroutineContext().ensureActive()
            data.copy(detailsJson = json, details = details, detailsUpdatedAt = clock(), detailsFailedAt = 0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // A cancelled call can surface as an I/O error; that is not a provider failure.
            currentCoroutineContext().ensureActive()
            DiagLog.w("Metadata", "Game details failed${if (game.timeOnly) "" else " for IGDB ${candidate.id}"}: ${error.javaClass.simpleName}: ${error.message}")
            data.copy(detailsFailedAt = clock())
        }
    }

    private suspend fun ensure(game: MetadataSubject, force: Boolean, batch: ProgressBatch?): Boolean {
        lock(game).withLock {
            val key = game.key
            val previous = loadLocked(game)
            if (!force && !refreshDue(previous.data, clock())) return false
            if (!providers.proxyAvailable) {
                publish(key, previous.copy(resolved = true, error = MetadataProblem.UNAVAILABLE))
                return false
            }
            if (batch == null) {
                withProgressBatch(1) { single ->
                    refreshLocked(game, key, previous, force)
                    finishProgressGame(single, fetched = true)
                }
            } else {
                refreshLocked(game, key, previous, force)
            }
            return true
        }
    }

    private suspend fun refreshLocked(game: MetadataSubject, key: String, previous: GameMetadataState, force: Boolean) {
        publish(key, previous.copy(loading = true, error = null))
        try {
            network.withPermit { refresh(game, previous.data, force) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A cancelled call can surface as an I/O error; that is not a provider failure.
            currentCoroutineContext().ensureActive()
            // Provider payloads and failures must never leak details to the UI/log.
            recordLookupFailure(game, previous.data)
        } finally {
            clearLoading(key)
        }
    }

    suspend fun search(query: String): List<MetadataCandidate> = withProgressBatch(1) { batch ->
        val matches = blocking { providers.search(query.trim()) }
        finishProgressGame(batch, fetched = true)
        matches
    }

    suspend fun select(pc: Pc, app: App, candidate: MetadataCandidate) {
        if (BundledArtwork.kind(app) != null) return
        val game = subject(pc, app)
        lock(game).withLock {
            val key = game.key
            withProgressBatch(1) { batch ->
                network.withPermit {
                    // Commit the explicit identity before slower secondary lookups. Never reuse another game's evidence.
                    val selected = GameMetadata(candidate = candidate, manual = true)
                    withContext(io) { write(game, selected) }
                    initialized.add(key)
                    publish(key, GameMetadataState(data = selected, loading = true, resolved = true))
                    try {
                        resolve(game, candidate, manual = true, previous = null, force = true)
                        finishProgressGame(batch, fetched = true)
                    } finally {
                        clearLoading(key)
                    }
                }
            }
        }
    }

    suspend fun reset(pc: Pc, app: App) {
        if (BundledArtwork.kind(app) != null) return
        val game = subject(pc, app)
        lock(game).withLock {
            withContext(io) { AtomicFile(file(game)).delete() }
            initialized.add(game.key)
            publish(game.key, emptyState)
        }
        ensure(game, force = true, batch = null)
    }

    /** Reads the record from disk once per process; the caller holds the game's lock. */
    private suspend fun loadLocked(game: MetadataSubject): GameMetadataState {
        val key = game.key
        if (!initialized.contains(key)) {
            val disk = withContext(io) { read(game) }
            initialized.add(key)
            if (disk != null) publish(key, GameMetadataState(data = disk, resolved = true, error = errorFor(disk)))
        }
        return entry(game)
    }

    private suspend fun refresh(game: MetadataSubject, previous: GameMetadata?, force: Boolean) {
        val manualCandidate = previous?.takeIf { it.manual }?.candidate
        val candidate = if (manualCandidate != null) {
            blocking { providers.game(manualCandidate.id) } ?: throw IgdbMetadataException("IGDB match unavailable")
        } else {
            game.match(blocking { providers.search(game.name()) })
        }
        currentCoroutineContext().ensureActive()
        if (candidate == null) {
            val absent = GameMetadata(updatedAt = clock())
            withContext(io) { write(game, absent) }
            publish(game.key, GameMetadataState(data = absent, resolved = true))
        } else {
            resolve(game, candidate, manualCandidate != null, previous, force)
        }
    }

    /**
     * Asks PCGamingWiki, HowLongToBeat and (for a game with a Steam id) the Steam store about a matched game. A provider whose last failure is still inside its
     * backoff is skipped (unless [force]) and keeps its previous answer; the failure time is persisted per provider.
     */
    private suspend fun resolve(game: MetadataSubject, candidate: MetadataCandidate, manual: Boolean, previous: GameMetadata?, force: Boolean) {
        var carried = previous?.takeIf { it.candidate?.id == candidate.id }
        val started = clock()
        // A page waits for the ratings: they are asked for first and told at once. Not dated yet, so an interrupted lookup is due again
        if (game.timeOnly) {
            carried = (carried ?: GameMetadata()).copy(candidate = candidate, manual = manual, updatedAt = 0, igdbFailedAt = 0)
            if (detailsDue(carried, started)) carried = askDetails(game, carried)
            withContext(io) { write(game, carried) }
            publish(game.key, GameMetadataState(data = carried, loading = true, resolved = true))
            detailed.emit(game.key)
            currentCoroutineContext().ensureActive()
        }
        var hdr = carried?.hdr ?: HdrEvidence(NativeHdr.UNKNOWN)
        var hdrFailedAt = carried?.pcgwFailedAt ?: 0L
        if (!game.timeOnly && (force || !isBackedOff(hdrFailedAt, started))) {
            try {
                hdr = blocking { providers.hdr(candidate) }
                hdrFailedAt = 0
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                hdrFailedAt = clock()
            }
        }
        currentCoroutineContext().ensureActive()
        var completion = carried?.completion
        var completionFailedAt = carried?.hltbFailedAt ?: 0L
        if (force || !isBackedOff(completionFailedAt, started)) {
            try {
                completion = blocking { providers.completion(candidate) }
                completionFailedAt = 0
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                completionFailedAt = clock()
            }
        }
        currentCoroutineContext().ensureActive()
        // Steam store user tags drive the card's genre and theme pills for games that have a Steam id; a failed
        // fetch keeps the earlier tags and, like the other providers, is remembered so it is not retried on every focus.
        var steamTags = carried?.steamTags.orEmpty()
        var steamFailedAt = carried?.steamFailedAt ?: 0L
        if (game.timeOnly || candidate.steamAppIds.isEmpty()) {
            steamTags = emptyList()
            steamFailedAt = 0
        } else if (force || !isBackedOff(steamFailedAt, started)) {
            try {
                steamTags = blocking { providers.steamTags(candidate) }
                steamFailedAt = 0
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                steamFailedAt = clock()
            }
        }
        currentCoroutineContext().ensureActive()
        val failed = hdrFailedAt > 0 || completionFailedAt > 0 || steamFailedAt > 0
        val data = GameMetadata(
            candidate, hdr, completion, if (failed) 0 else clock(), manual,
            igdbFailedAt = 0, pcgwFailedAt = hdrFailedAt, hltbFailedAt = completionFailedAt,
            steamFailedAt = steamFailedAt, steamTags = steamTags,
            // The details belong to the IGDB entry and refresh on their own schedule (ensureDetails)
            detailsJson = carried?.detailsJson, detailsUpdatedAt = carried?.detailsUpdatedAt ?: 0,
            detailsFailedAt = carried?.detailsFailedAt ?: 0, details = carried?.details,
        )
        withContext(io) { write(game, data) }
        publish(game.key, GameMetadataState(data = data, resolved = true, error = errorFor(data)))
    }

    /** IGDB (or the cache) failed: remember when, so focusing the game again does not retry before the backoff. */
    private suspend fun recordLookupFailure(game: MetadataSubject, previous: GameMetadata?) {
        val failed = (previous ?: GameMetadata()).copy(updatedAt = 0, igdbFailedAt = clock())
        try {
            withContext(io) { write(game, failed) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The in-memory state below still suppresses retries for this session.
        }
        publish(game.key, GameMetadataState(data = failed, resolved = true, error = errorFor(failed)))
    }

    private fun errorFor(data: GameMetadata): MetadataProblem? = when {
        data.igdbFailedAt > 0 -> MetadataProblem.UPDATE_FAILED
        data.pcgwFailedAt > 0 || data.hltbFailedAt > 0 -> MetadataProblem.PARTIAL
        else -> null
    }

    private suspend fun <T> withProgressBatch(total: Int, block: suspend (ProgressBatch) -> T): T {
        val batch = ProgressBatch(total)
        try {
            withContext(main) {
                progressMutex.withLock {
                    progressBatches.add(batch)
                    publishProgress()
                }
            }
            return block(batch)
        } finally {
            withContext(NonCancellable + main) {
                progressMutex.withLock {
                    progressBatches.remove(batch)
                    publishProgress()
                }
            }
        }
    }

    private suspend fun finishProgressGame(batch: ProgressBatch, fetched: Boolean) =
        withContext(NonCancellable + main) {
            progressMutex.withLock {
                if (fetched) batch.done++ else batch.total--
                publishProgress()
            }
        }

    /** Called on main with progressMutex held; a focused lookup cannot replace a larger library batch. */
    private fun publishProgress() {
        val batch = progressBatches.maxByOrNull { it.total }
        progress.value = if (batch == null || batch.total == 0) null else ArtworkProgress(batch.done, batch.total)
    }

    private suspend fun clearDetailsLoading(key: String) = withContext(NonCancellable + main) {
        val current = states[key]
        if (current?.detailsLoading == true) states[key] = current.copy(detailsLoading = false)
    }

    private suspend fun clearLoading(key: String) = withContext(NonCancellable + main) {
        val current = states[key]
        if (current?.loading == true) states[key] = current.copy(loading = false)
    }

    /** Provider clients block; cancelling the coroutine interrupts them (pacing sleeps and the next socket call). */
    private suspend fun <T> blocking(block: () -> T): T = runInterruptible(io, block)

    private suspend fun publish(key: String, state: GameMetadataState) =
        withContext(NonCancellable + main) { states[key] = state }

    private fun read(game: MetadataSubject): GameMetadata? = runCatching {
        val atomic = AtomicFile(file(game))
        if (!atomic.baseFile.exists()) return@runCatching null
        atomic.openRead().bufferedReader().use { reader ->
            gson.fromJson(reader, CachedMetadata::class.java)?.takeIf { it.schema == CACHE_SCHEMA }?.data?.validated()
        }
    }.getOrNull()

    private fun write(game: MetadataSubject, data: GameMetadata) {
        val target = file(game)
        target.parentFile!!.mkdirs()
        val atomic = AtomicFile(target)
        val output = atomic.startWrite()
        try {
            output.write(gson.toJson(CachedMetadata(CACHE_SCHEMA, data)).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }

    private fun file(game: MetadataSubject) = File(File(root, game.folder()), "${game.id}.json")
    private fun key(pc: Pc, app: App) = "${pc.uuid}/${app.id}"

    @Synchronized
    private fun lock(game: MetadataSubject) = locks.getOrPut(game.key) { Mutex() }

    private fun readFilters(): MetadataFilters {
        val prefs = settings()
        fun list(key: String) = prefs.getString(key, null).orEmpty().split(',').filter { it.isNotEmpty() }
        // A filter kept before a row could hold several values: one genre or theme id in an int (HDR and length kept one name)
        fun ids(key: String, old: String) = if (prefs.contains(key)) list(key).mapNotNull { it.toIntOrNull() }.toSet()
            else setOfNotNull(prefs.getInt(old, 0).takeIf { it > 0 })
        return MetadataFilters(
            ids(KEY_GENRES, KEY_OLD_GENRE),
            ids(KEY_THEMES, KEY_OLD_THEME),
            list(KEY_HDR).mapNotNull { name -> HdrFilter.entries.firstOrNull { it.name == name } }.toSet(),
            list(KEY_LENGTH).mapNotNull { name -> LengthFilter.entries.firstOrNull { it.name == name } }.toSet(),
        )
    }

    private class ProgressBatch(var total: Int, var done: Int = 0)

    private data class CachedMetadata(val schema: Int, val data: GameMetadata)

    private companion object {
        /** 8: the details carry Steam's trailers and screenshots (`steam`); older files are fetched again once. */
        const val CACHE_SCHEMA = 8
        const val LIBRARY_CONCURRENCY = 2
        const val KEY_GENRES = "metadata_filter_genres"
        const val KEY_THEMES = "metadata_filter_themes"
        const val KEY_OLD_GENRE = "metadata_filter_genre"
        const val KEY_OLD_THEME = "metadata_filter_theme"
        const val KEY_HDR = "metadata_filter_hdr"
        const val KEY_LENGTH = "metadata_filter_length"
    }
}

val LocalGameMetadata = staticCompositionLocalOf<GameMetadataStore> { error("GameMetadataStore not provided") }

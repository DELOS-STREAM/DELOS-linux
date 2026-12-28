package com.limelight.xbox

import com.limelight.shell.data.PlaytimeStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The real [XboxLibrary]. Everything here runs on [scope]'s thread, the main one; the blocking calls and the disk on [io]. One check at a time brings the
 * lists up to date, and one job fetches ahead what they need: the covers (what is on the screen, then the playable games, then the rest), after
 * them the full records. It goes on when the dashboard is left, rests while a stream plays or the network is metered, and what is missing after a
 * restart is seen from the files that are there.
 */
internal class XboxLiveLibrary(
    private val scope: CoroutineScope, private val http: XboxHttp, private val tokens: () -> XboxTokens, private val store: XboxStore, private val files: XboxLibraryStore,
    private val pictures: XboxPictures, private val playTime: () -> XboxPlayTime, private val clock: XboxClock, private val log: XboxLog,
    /** The language of the lists, as "cs-CZ". */
    private val locale: () -> String,
    private val streaming: () -> Boolean, private val metered: () -> Boolean,
    private val facts: XboxGameFacts, private val playedStore: PlaytimeStore,
    private val io: CoroutineDispatcher = Dispatchers.IO, private val wall: () -> Long = System::currentTimeMillis,
    private val rest: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) : XboxLibrary {
    private val flow = MutableStateFlow(CloudLibrary())
    override val state: StateFlow<CloudLibrary> get() = flow

    private val cloud by lazy { XboxCloud(http, tokens(), store, clock, log) }

    private var opened: String? = null
    private var market = "US"
    private var namesAt = 0L
    private var opening: Job? = null
    private var check: Job? = null
    private var ahead: Job? = null
    private var triedAt: Long? = null

    private suspend fun <T> blocking(call: () -> T): T = try {
        runInterruptible(io, call)
    } catch (e: XboxException) {
        // The interrupt of a cancelled call comes back as its failure
        if (e.failure == XboxFailure.CANCELLED) throw CancellationException("stopped") else throw e
    }

    // What is done for one game or picture, beside the three jobs above: it belongs to the account as well and ends with it
    private var work = newWork()
    private fun newWork() = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private suspend fun endWork() {
        work.coroutineContext.job.cancelAndJoin()
        work = newWork()
    }

    /** Runs [call] so that it outlives who asks and ends with the account; null then. */
    private suspend fun <T> own(call: suspend () -> T?): T? = try {
        work.async { call() }.await()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    }

    // ---- Opening and checking ----

    override fun shown() = begin(wish = false)
    override fun refresh() = begin(wish = true)

    /** Reads what is kept and goes on fetching ahead, without asking the service for anything new: for the start of the app. */
    fun resume() { if (opening?.isActive != true) opening = scope.launch { if (open()) goAhead() } }

    private fun begin(wish: Boolean) {
        if (opening?.isActive == true && !wish || check?.isActive == true) return
        val before = opening
        opening = scope.launch {
            before?.join()
            if (!open()) return@launch
            if (wish || due()) check = scope.launch { check() }
            goAhead()
        }
    }

    /** Whether somebody is signed in; then the kept lists of the language are there. */
    private suspend fun open(): Boolean {
        if (!blocking { tokens().signedIn }) return false
        val now = locale()
        if (opened == now) return true
        check?.cancelAndJoin()
        ahead?.cancelAndJoin()
        val kept = blocking {
            files.open()
            files.read(now)?.let { kept ->
                // Another account signed in since
                if (kept.account != null && store.account.let { it != null && it != kept.account }) { files.forget(); null } else kept
            }
        }
        opened = now
        triedAt = null
        namesAt = kept?.namesAt ?: 0
        kept?.let { market = it.market }
        flow.value = kept?.library ?: CloudLibrary()
        return true
    }

    private fun due(): Boolean {
        val checked = flow.value.checkedAt
        if (checked != null && wall() - checked in 0 until FRESH_MS) return false
        return triedAt?.let { clock.now() - it >= AGAIN_MS } != false
    }

    private suspend fun check() {
        val language = opened ?: return
        val first = flow.value.games.isEmpty()
        triedAt = clock.now()
        fun step(step: CloudStep, done: Int = 0, total: Int? = null) { if (first) flow.update { it.copy(opening = CloudOpening(step, done, total)) } }
        flow.update { it.copy(checking = !first, failure = null) }
        step(CloudStep.TITLES)
        try {
            val logins = blocking { cloud.logins(anew = false) }
            val grants = logins.mapNotNull { it.grant }
            if (grants.isEmpty()) return refused(logins)
            // One login that did not work this time must not take its games, covers and records away
            val before = flow.value.games.mapTo(HashSet()) { it.target.offering }
            logins.firstNotNullOfOrNull { login -> login.refusal?.takeIf { login.offering in before && !definite(it) } }?.let { throw it }
            market = grants.firstNotNullOfOrNull { it.market } ?: market
            // A game in both lists is the plan's, unless only the other lets this account play it
            val titles = LinkedHashMap<String, XboxTitle>()
            for (login in logins) if (login.grant != null) for (title in blocking { cloud.titles(login.offering) }) {
                if (title.productId.isNotEmpty() && (titles[title.productId]?.playable != true)) titles[title.productId] = title
            }
            // Never the end of a library that was there: such an answer is a fault of the service
            if (titles.isEmpty()) throw XboxException(XboxFailure.UNREADABLE, "titles", 200, "none")
            flow.update { it.copy(access = CloudAccess.ALLOWED) }

            optional("account", Unit) { tokens().learnAccount() }
            val catalog = XboxCatalog(http, log, market, language)
            val (entries, complete) = names(catalog, titles.values.sortedByDescending { it.playable }.map { it.productId }) { done, total -> step(CloudStep.NAMES, done, total) }
            val old = flow.value
            val games = titles.values.mapNotNull { title ->
                val entry = entries[title.productId] ?: return@mapNotNull null
                val before = old.byId[title.productId]
                CloudGame(title.productId, XboxTarget(title.offering, title.id), entry.name, title.playable, entry.publisher, entry.categories, entry.cover, title.touch, before?.players, before?.released)
            }
            log.line("library: ${games.size} games of ${titles.size} titles, ${games.count { it.playable }} playable")

            val known = games.mapTo(HashSet()) { it.id }
            val recent = optional("recent titles", old.recent) { grants(logins).flatMap(cloud::recent).filter { it.productId in known }.distinctBy { it.productId }.map { CloudPlayed(it.productId, it.lastPlayed) } }
            suspend fun shelf(id: String, before: List<String>) = optional("shelf", before) { catalog.shelf(id).filter(known::contains) }
            val new = shelf(XboxCatalog.NEW, old.new)
            val leaving = shelf(XboxCatalog.LEAVING, old.leaving)
            val popular = shelf(XboxCatalog.POPULAR, old.popular)
            val time = optional("play time", old.time) { playTime().time(market) }
            if (first) firstCovers(games.filter { it.playable }.mapNotNull { it.cover }) { done, total -> step(CloudStep.COVERS, done, total) }

            // Names that did not come are asked for at the next showing
            // The job that fetches ahead went on meanwhile: what it learned of a game stays
            val now = flow.value.byId
            val whole = games.map { g -> now[g.id]?.let { g.copy(players = it.players, released = it.released) } ?: g }
            val library = CloudLibrary(CloudAccess.ALLOWED, plan(titles.values.flatMapTo(HashSet()) { it.subscriptions }), time, whole, recent, new, leaving, popular, checkedAt = if (complete) wall() else null)
            flow.value = library.copy(ahead = flow.value.ahead)
            keep()
            blocking {
                files.dropCoversBut(games.mapNotNull { it.cover })
                files.dropDetails(language, files.details(language) - known)
            }
            // The games may be others than those it works on
            ahead?.cancelAndJoin()
            goAhead()
        } catch (e: XboxException) {
            log.line("library: ${e.message}")
            flow.update { it.copy(opening = null, checking = false, failure = e.failure) }
            // Microsoft no longer accepts the sign-in: its lists are nobody's
            if (e.failure == XboxFailure.SIGNED_OUT) scope.launch {
                forget()
                flow.value = CloudLibrary(failure = XboxFailure.SIGNED_OUT)
            }
        } catch (e: CancellationException) {
            flow.update { it.copy(opening = null, checking = false) }
            throw e
        }
    }

    /** The account may not use this offer; any other refusal may be gone at the next try. */
    private fun definite(refusal: XboxException) = refusal.code == "OfferingAccessDenied" || refusal.status == 404

    private fun grants(logins: List<XboxCloudLogin>) = logins.filter { it.grant != null }.map { it.offering }

    /** Neither login lets the account in: its library is over. A fault of the service is thrown and changes nothing. */
    private suspend fun refused(logins: List<XboxCloudLogin>) {
        val refusals = logins.mapNotNull { it.refusal }
        val access = when {
            refusals.any { it.failure == XboxFailure.SERVICE_DOWN } -> throw refusals.first { it.failure == XboxFailure.SERVICE_DOWN }
            refusals.any { it.code == "OfferingAccessDenied" } -> CloudAccess.NO_PLAN
            refusals.all { it.status == 404 } -> CloudAccess.NOT_IN_COUNTRY
            else -> throw refusals.first()
        }
        ahead?.cancelAndJoin()
        endWork()
        blocking { files.forget() }
        facts.forget()
        flow.value = CloudLibrary(access, checkedAt = wall())
    }

    /** What a check can do without: [before] stays when it does not come. */
    private suspend fun <T> optional(what: String, before: T, call: () -> T): T = try {
        blocking(call)
    } catch (e: XboxException) {
        log.line("library: $what not there, ${e.message}")
        before
    }

    /**
     * The catalogue's entries of [ids]: those of new games, and once a day of all, since a name or a cover may change. The second value is false when a
     * part did not come; the failure is thrown when none came and none is known.
     */
    private suspend fun names(catalog: XboxCatalog, ids: List<String>, progress: (Int, Int) -> Unit): Pair<Map<String, CatalogEntry>, Boolean> {
        val known = flow.value.games.associateTo(HashMap()) { it.id to CatalogEntry(it.name, it.publisher, it.categories, it.cover) }
        val all = wall() - namesAt !in 0 until NAMES_FRESH_MS
        val parts = ArrayDeque((if (all) ids else ids.filter { it !in known }).chunked(XboxCatalog.AT_ONCE))
        val total = parts.sumOf { it.size }
        var done = 0
        var failure: XboxException? = null
        var answered = false
        progress(0, total)
        coroutineScope {
            repeat(WORKERS) {
                launch {
                    while (true) {
                        val part = parts.removeFirstOrNull() ?: break
                        try {
                            known += blocking { catalog.entries(part) }
                            answered = true
                        } catch (e: XboxException) {
                            failure = e
                            // Without a connection every other part would wait as long
                            if (e.failure == XboxFailure.NO_NETWORK) parts.clear()
                        }
                        done += part.size
                        progress(done, total)
                    }
                }
            }
        }
        failure?.let { if (!answered && ids.none(known::containsKey)) throw it }
        if (all && failure == null) namesAt = wall()
        return known to (failure == null)
    }

    /** The covers the dashboard opens with, unless this is no time for that ([pause]). One that does not come is left to the job that fetches ahead. */
    private suspend fun firstCovers(addresses: List<String>, progress: (Int, Int) -> Unit) {
        val waiting = ArrayDeque(addresses)
        var done = 0
        var failed = 0
        progress(0, addresses.size)
        coroutineScope {
            repeat(WORKERS) {
                launch {
                    while (failed < GIVE_UP && pause() == null) {
                        val address = waiting.removeFirstOrNull() ?: break
                        if (fetched(address, CloudPicture.COVER) is Fetched.Unreached) failed++
                        progress(++done, addresses.size)
                    }
                }
            }
        }
    }

    private val keeping = Mutex()

    /** One at a time, or two would write the same file, and an older state could be the last one. */
    private suspend fun keep() = keeping.withLock {
        val kept = KeptLibrary(flow.value, market, namesAt, store.account)
        opened?.let { language -> blocking { files.write(language, kept) } }
    }

    // ---- Ahead ----

    private var visible = emptyList<String>()
    private var wanted = LinkedHashSet<String>()
    private val broken = HashMap<String, Int>()
    private val read = HashSet<String>()
    private var offlineUntil = 0L
    // The covers that got no answer, one after the other: from [GIVE_UP] on that is the connection, not the pictures
    private val unreached = ArrayList<String>()
    /** The device could not keep what came: nothing is fetched ahead any more until the pictures are deleted or the app starts again. */
    private var full = false

    override fun visible(ids: List<String>) { visible = ids }

    private fun goAhead() {
        if (flow.value.games.isEmpty() || ahead?.isActive == true || full) return
        offlineUntil = 0
        ahead = scope.launch { ahead() }
    }

    private suspend fun pause(): CloudPause? = when {
        streaming() -> CloudPause.STREAM
        clock.now() < offlineUntil -> CloudPause.NO_NETWORK
        blocking(metered) -> CloudPause.METERED
        else -> null
    }

    private suspend fun ahead() {
        val games = flow.value.games.sortedByDescending { it.playable }
        val covers = games.mapNotNullTo(LinkedHashSet()) { it.cover }
        val language = opened ?: return
        while (!full) {
            val pause = pause()
            // Nothing changes through a whole stream
            if (pause == CloudPause.STREAM && flow.value.ahead?.pause == pause) { rest(PAUSE_MS); continue }
            wanted = covers.filterTo(LinkedHashSet()) { files.kept(it, CloudPicture.COVER) == null }
            val kept = covers.size - wanted.size
            // A cover the host does not have is not waited for
            wanted.removeAll { (broken[it] ?: 0) >= TRIES }
            val progress = CloudAhead(kept, kept + wanted.size, pause)
            flow.update { if (it.ahead == progress) it else it.copy(ahead = progress) }
            if (pause != null) { rest(PAUSE_MS); continue }
            if (wanted.isNotEmpty()) covers(progress.total) else if (!records(language, games.map { it.id })) return
        }
    }

    /** Fetches what is [wanted] until nothing is left or a pause begins. */
    private suspend fun covers(total: Int) = coroutineScope {
        var told = clock.now()
        repeat(WORKERS) {
            launch {
                while (!full && pause() == null) {
                    val address = nextCover() ?: break
                    when (val got = fetched(address, CloudPicture.COVER)) {
                        is Fetched.Kept -> unreached.clear()
                        // The host answered, which says nothing of the connection
                        is Fetched.None -> broken[address] = if (got.forGood) TRIES else (broken[address] ?: 0) + 1
                        Fetched.Full -> full = true
                        Fetched.Unreached -> {
                            broken[address] = (broken[address] ?: 0) + 1
                            unreached += address
                            if (unreached.size >= GIVE_UP) {
                                unreached.forEach(broken::remove)
                                unreached.clear()
                                offlineUntil = clock.now() + OFFLINE_MS
                            }
                        }
                    }
                    if (clock.now() - told >= TELL_MS) {
                        told = clock.now()
                        flow.update { it.copy(ahead = CloudAhead(total - wanted.size, total)) }
                    }
                }
            }
        }
    }

    /** What is on the screen first, then the order of the list. */
    private fun nextCover(): String? {
        val games = flow.value.byId
        val next = visible.firstNotNullOfOrNull { games[it]?.cover?.takeIf(wanted::contains) } ?: wanted.firstOrNull() ?: return null
        wanted -= next
        return next
    }

    /** Fetches the full records that are missing among [ids], until a pause begins; false when there is nothing left to do. */
    private suspend fun records(language: String, ids: List<String>): Boolean {
        val there = blocking { files.details(language) }
        // Records that were written before the lists learned of them: the app was closed in between
        val silent = flow.value.games.filter { it.players == null && it.released == null && it.id in there && read.add(it.id) }.map { it.id }
        if (silent.isNotEmpty()) tell(blocking { silent.mapNotNull { files.details(language, it)?.first }.associateByTo(HashMap()) { it.id } })
        val parts = ArrayDeque(ids.filter { it !in there && (broken[it] ?: 0) < TRIES }.chunked(XboxCatalog.DETAILS_AT_ONCE))
        if (parts.isEmpty()) return false
        val catalog = XboxCatalog(http, log, market, language)
        val facts = HashMap<String, CloudDetails>()
        coroutineScope {
            repeat(RECORD_WORKERS) {
                launch {
                    while (!full && pause() == null) {
                        val part = parts.removeFirstOrNull() ?: break
                        try {
                            val found = blocking { catalog.details(part).also { records -> if (!records.values.all { files.write(language, it) }) full = true } }
                            facts += found
                            // Those without a record are not asked for in every round
                            part.forEach { if (it !in found) broken[it] = TRIES }
                        } catch (e: XboxException) {
                            part.forEach { broken[it] = (broken[it] ?: 0) + 1 }
                            if (e.failure == XboxFailure.NO_NETWORK) { offlineUntil = clock.now() + OFFLINE_MS; part.forEach(broken::remove) }
                        }
                        // The grid's filter knows more with every record, but a new list for each would keep it busy
                        if (facts.size >= FACTS_AT_ONCE) tell(facts)
                    }
                }
            }
        }
        tell(facts)
        return true
    }

    /** Puts what the lists need of the full records into the games. */
    private suspend fun tell(facts: MutableMap<String, CloudDetails>) {
        if (facts.isEmpty()) return
        val now = HashMap(facts)
        facts.clear()
        flow.update { library -> library.copy(games = library.games.map { g -> now[g.id]?.let { g.copy(players = it.players, released = it.released) } ?: g }) }
        keep()
    }

    // ---- One game ----

    override fun kept(address: String, kind: CloudPicture): File? = files.kept(address, kind)

    /** What became of a picture that was asked for. */
    private sealed interface Fetched {
        class Kept(val file: File) : Fetched
        /** The host has none, or what it sent is no picture; not [forGood]: a fault on its side. */
        class None(val forGood: Boolean) : Fetched
        data object Unreached : Fetched
        data object Full : Fetched
    }

    private val running = HashMap<Pair<String, CloudPicture>, Deferred<Fetched>>()

    override suspend fun picture(address: String, kind: CloudPicture): File? = withContext(scope.coroutineContext[kotlin.coroutines.ContinuationInterceptor]!!) {
        (fetched(address, kind) as? Fetched.Kept)?.file
    }

    private suspend fun fetched(address: String, kind: CloudPicture): Fetched = files.kept(address, kind)?.let { Fetched.Kept(it) } ?: own {
        running.getOrPut(address to kind) {
            // Of its own: another may wait for the same one
            work.async { try { load(address, kind) } finally { running -= address to kind } }
        }.await()
    } ?: Fetched.Unreached

    private suspend fun load(address: String, kind: CloudPicture): Fetched {
        val url = XboxCatalogPictures.url(address, kind.width) ?: return Fetched.None(forGood = true)
        return try {
            blocking {
                val bytes = pictures.fetch(url, null)!!.bytes
                if (!XboxCatalogPictures.isPicture(bytes)) Fetched.None(forGood = true) else files.keep(address, kind, bytes)?.let { Fetched.Kept(it) } ?: Fetched.Full
            }
        } catch (e: XboxNoPicture) {
            Fetched.None(forGood = e.code < 500)
        } catch (_: IOException) {
            Fetched.Unreached
        }
    }

    override suspend fun details(id: String): CloudDetails? = own { record(id) }

    private suspend fun record(id: String): CloudDetails? {
        val language = opened ?: return null
        val kept = blocking { files.details(language, id) }
        if (kept != null && wall() - kept.second < RECORD_FRESH_MS) return kept.first
        return try {
            val fresh = blocking { XboxCatalog(http, log, market, language).details(listOf(id))[id]?.also { files.write(language, it) } }
            fresh?.let { tell(hashMapOf(id to it)) }
            fresh ?: kept?.first
        } catch (_: XboxException) {
            kept?.first
        }
    }

    override suspend fun facts(id: String): CloudFacts? = own { factsOf(id) }

    private suspend fun factsOf(id: String): CloudFacts? {
        val game = flow.value.byId[id] ?: return null
        // The record names the studio and the year, which tell two games of one name apart
        val record = record(id) ?: return null
        // Kept facts at once; what is due is asked for behind them and shows the next time
        facts.kept(record)?.let { kept ->
            work.launch { facts.of(record) { english(game) } }
            return kept
        }
        return facts.of(record) { english(game) }
    }

    /** The sources know the English names; some games have another one here ("Zaklínač 3"). Blocking. */
    private fun english(game: CloudGame): String = if (opened?.startsWith("en") != false) game.name else try {
        XboxCatalog(http, log, market, "en-US").entries(listOf(game.id))[game.id]?.name ?: game.name
    } catch (e: XboxException) {
        // The search then fails for the same reason, or finds the game by the name there is
        if (e.failure == XboxFailure.CANCELLED) throw CancellationException("stopped")
        game.name
    }

    override fun played(id: String): CloudPlayTime? = XboxPlayed.key(store.account, id)?.let { key ->
        playedStore.playtime(null, key.pcUuid, key.appId).takeIf { it.totalMillis > 0 }?.let { CloudPlayTime(it.totalMillis, it.lastStreamedMillis) }
    }

    override val playedChanges: StateFlow<Int> get() = playedStore.changes

    override suspend fun wait(id: String): Int? {
        val target = flow.value.byId[id]?.target ?: return null
        return optional("wait", null) { cloud.wait(target)?.let { (it / 60).toInt() } }
    }

    // What [running] found last; null when it could not ask
    private var others: List<Pair<XboxOffering, String>>? = null

    override suspend fun running(): CloudRunning? {
        if (flow.value.access != CloudAccess.ALLOWED) return null
        val open = optional("active sessions", null) {
            XboxCloud.CLOUD.flatMap { offering ->
                // The offering the account has no access to has no sessions either
                val sessions = try { cloud.activeSessions(offering) } catch (e: XboxException) { if (e.failure == XboxFailure.REFUSED) emptyList() else throw e }
                sessions.map { offering to it }
            }
        }
        others = open?.map { (offering, session) -> offering to session.address }
        val (offering, session) = open?.firstOrNull() ?: return null
        return CloudRunning(session.title?.let { title -> flow.value.games.firstOrNull { it.target == XboxTarget(offering, title) } }, open.size)
    }

    override suspend fun endRunning(): Boolean {
        val sessions = others ?: return false
        val over = optional("session end", false) { sessions.groupBy({ it.first }, { it.second }).map { (offering, addresses) -> cloud.end(offering, addresses) }.all { it } }
        if (over) others = null
        return over
    }

    // ---- Settings and signing out ----

    override suspend fun picturesSize(): Long = blocking { files.size() }

    override suspend fun deletePictures() {
        withContext(scope.coroutineContext[kotlin.coroutines.ContinuationInterceptor]!!) {
            ahead?.cancelAndJoin()
            blocking { files.deletePictures() }
            full = false
            flow.update { library -> library.copy(ahead = CloudAhead(0, library.games.mapNotNullTo(HashSet()) { it.cover }.size)) }
        }
    }

    /** The account signs out, or another one signs in: nothing of its lists stays. */
    suspend fun forget() {
        for (job in listOf(opening, check, ahead)) job?.cancelAndJoin()
        endWork()
        blocking { files.forget() }
        facts.forget()
        opened = null
        triedAt = null
        others = null
        broken.clear()
        unreached.clear()
        full = false
        read.clear()
        flow.value = CloudLibrary()
    }

    companion object {
        /** The shelves may be kept for 6 to 10 minutes, by the service's word. */
        const val FRESH_MS = 10 * 60_000L
        /** After a failed check, when the dashboard is shown again. */
        const val AGAIN_MS = 60_000L
        const val NAMES_FRESH_MS = 24 * 60 * 60_000L
        const val RECORD_FRESH_MS = 7 * 24 * 60 * 60_000L
        /** 2933 names came in 10 s this way, 100 covers in 2 to 8 s. */
        private const val WORKERS = 6
        private const val RECORD_WORKERS = 2
        private const val TRIES = 2
        private const val GIVE_UP = 6
        const val OFFLINE_MS = 30_000L
        const val PAUSE_MS = 15_000L
        private const val TELL_MS = 1_000L
        private const val FACTS_AT_ONCE = 400

        /** The plan by the codes the service gives the account; null for one that is not known (the owner's, 2026-12-28: XGPSTARTER). */
        fun plan(codes: Set<String>): String? = codes.map { it.uppercase() }.run {
            when {
                any { "ULTIMATE" in it } -> "Game Pass Ultimate"
                any { "PREMIUM" in it || "STANDARD" in it } -> "Game Pass Premium"
                any { "ESSENTIAL" in it || "CORE" in it } -> "Game Pass Essential"
                any { "STARTER" in it } -> "Game Pass Starter Edition"
                else -> null
            }
        }
    }
}

/** The catalogue's pictures: which address may be asked, in which size, and whether a file is one. */
internal object XboxCatalogPictures {
    private val HOSTS = listOf(".s-microsoft.com", ".xboxservices.com")

    /** [address] over HTTPS, [width] wide, as a JPEG; null when it is not at one of Microsoft's picture hosts. */
    fun url(address: String, width: Int): String? {
        val uri = runCatching { java.net.URI(address) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 || HOSTS.none(host::endsWith)) return null
        return "https://$host${uri.rawPath.orEmpty()}?w=$width&format=jpg"
    }

    fun isPicture(bytes: ByteArray): Boolean {
        fun starts(vararg with: Int) = bytes.size > 100 && with.indices.all { bytes[it].toInt() and 0xFF == with[it] }
        return starts(0xFF, 0xD8, 0xFF) || starts(0x89, 0x50, 0x4E, 0x47)
    }
}

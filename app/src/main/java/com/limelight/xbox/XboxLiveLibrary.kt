package com.limelight.xbox

import com.limelight.shell.data.PlaytimeStore
import com.limelight.xbox.XboxCloud.Companion.definite
import com.limelight.xbox.XboxHours.Companion.knowsNoMoreThan
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
    /** [opening] only reads what is kept: the dashboard does not take it for its own. */
    private var light = false
    private var glancedAt: Long? = null
    /** The last glance was answered: it holds as long as a check does. */
    private var glanced = false
    private var glance: Job? = null
    /** A game was streamed since the hours and the games played last were asked for. */
    private var streamed = false
    /** When the last stream ended, while [state]'s hours are DELOS's own count of it; null once they are Microsoft's. */
    private val uncounted = MutableStateFlow<Long?>(null)

    init {
        scope.launch {
            playedStore.changes.drop(1).collect {
                streamed = true
                afterGame()
            }
        }
    }

    /** Asks for the games played last once a stream ended, however old the last check is; the hours have [awaitCount]. */
    private fun afterGame() {
        if (!streamed || opened == null || streaming()) return
        streamed = false
        work.launch {
            rest(SETTLED_MS)
            check?.join()
            try {
                val logins = blocking { cloud.logins(anew = false) }
                val recent = recent(logins, flow.value.byId.keys, flow.value.recent)
                flow.update { it.copy(recent = recent) }
                keep()
            } catch (e: XboxException) {
                log.line("library: nothing new after the game, ${e.message}")
            }
        }
    }

    override suspend fun awaitCount() = uncounted.collectLatest { ended ->
        if (ended == null) return@collectLatest
        for (after in listOf(COUNTED_MS, COUNTED_LATER_MS)) {
            val wait = ended + after - clock.now()
            // Opened long after the game: one request says it
            if (after == COUNTED_LATER_MS && wait <= 0) break
            if (wait > 0) rest(wait)
            if (streaming() || uncounted.value != ended) break
            // An answer ends this wait as well, and is kept all the same
            work.launch {
                val time = time(market)
                flow.update { it.copy(time = time) }
                keep()
            }.join()
        }
    }

    /** The hours of the plan in [market]; what was there before when they do not come, or when they do not know the last stream yet. */
    private suspend fun time(market: String): CloudTime? {
        val before = flow.value.time
        if (uncounted.value?.let { clock.now() - it < COUNTED_MS } == true) return before
        val answer = optional("play time", before) { playTime().time(market) }
        val own = flow.value.time.takeIf { uncounted.value?.let { clock.now() - it < COUNT_HOLDS_MS } == true }
        val stays = answer != null && answer.knowsNoMoreThan(own)
        if (answer !== before) compared("in the library", flow.value.time, !stays)
        if (!stays && answer !== before) uncounted.value = null
        return if (stays) own else answer
    }

    /** What Microsoft's answer, logged before, was held against; seconds only. */
    private fun compared(where: String, shown: CloudTime?, taken: Boolean) =
        log.line("play time $where: ${shown?.leftSeconds ?: "?"} s left were shown, ${if (taken) "the answer is taken" else "the own count stays"}")

    /** The hours of a stream that begins now; [played] as [XboxHours]. */
    fun hours(played: () -> Long) = XboxHours(flow.value.time, played, clock::now, wall, ask = { hours ->
        work.launch {
            try {
                val answer = blocking { playTime().time(market) }
                val own = hours.time
                compared("in the game", own, hours.take(answer))
            } catch (e: XboxException) {
                log.line("library: play time not there, ${e.message}")
            }
        }
    }, ended = { left -> scope.launch { counted(left) } })

    /** A stream ended with [left] by DELOS's own count: shown until Microsoft has counted it as well. */
    private suspend fun counted(left: CloudTime?) {
        if (opened == null) return
        streamed = true
        if (left != null) {
            flow.update { it.copy(time = left) }
            keep()
        }
        uncounted.value = clock.now()
        work.launch {
            // The page is often back before the stream's stop is through
            while (streaming()) rest(SETTLED_MS)
            afterGame()
        }
    }

    private suspend fun recent(logins: List<XboxCloudLogin>, known: Set<String>, before: List<CloudPlayed>) =
        optional("recent titles", before) { grants(logins).flatMap(cloud::recent).filter { it.productId in known }.distinctBy { it.productId }.map { CloudPlayed(it.productId, it.lastPlayed) } }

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

    override fun shown() {
        begin(wish = false)
        afterGame()
    }
    override fun refresh() = begin(wish = true)

    /** Reads what is kept and goes on fetching ahead, without asking the service for anything new: for the start of the app. */
    fun resume() {
        if (opening?.isActive == true) return
        light = true
        opening = scope.launch { if (open()) goAhead() }
    }

    override fun glance() {
        afterGame()
        if (opening?.isActive == true && !light || check?.isActive == true) return
        val before = opening
        light = true
        opening = scope.launch {
            before?.join()
            if (!open() || !due() || glancedAt?.let { clock.now() - it < if (glanced) FRESH_MS else AGAIN_MS } == true) return@launch
            glancedAt = clock.now()
            glanced = false
            // Not in [work], which a refusal ends
            glance = scope.launch { planAndHours() }
        }
    }

    /** What the account may do and how long, for the start screen; a failure says nothing there, the dashboard's own check tells of it. */
    private suspend fun planAndHours() {
        try {
            val logins = blocking { cloud.logins(anew = false) }
            val open = logins.filter { it.grant != null }
            if (open.isEmpty()) { if (flow.value.games.isEmpty()) { refused(logins); glanced = true }; return }
            val subscriptions = open.flatMap { blocking { cloud.titles(it.offering) } }.flatMapTo(HashSet()) { it.subscriptions }
            val where = open.firstNotNullOfOrNull { it.grant?.market } ?: market
            val time = time(where)
            flow.update { it.copy(access = CloudAccess.ALLOWED, plan = plan(subscriptions) ?: it.plan, time = time) }
            glanced = true
        } catch (e: XboxException) {
            log.line("library: plan not there, ${e.message}")
        }
    }

    private fun begin(wish: Boolean) {
        if (opening?.isActive == true && !light && !wish || check?.isActive == true) return
        val before = opening
        light = false
        opening = scope.launch {
            before?.join()
            if (!open()) {
                // Signed out meanwhile: the page would wait for good
                flow.value = CloudLibrary(failure = XboxFailure.SIGNED_OUT)
                return@launch
            }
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
            // Whether every offering said what it has: a login that did not work this time, or an empty list, says nothing of its games
            var told = logins.none { login -> login.refusal?.let { !definite(it) } == true }
            for (login in logins) if (login.grant != null) blocking { cloud.titles(login.offering) }.also { if (it.isEmpty()) told = false }.forEach { title ->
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
            val recent = recent(logins, known, old.recent)
            suspend fun shelf(id: String, before: List<String>) = optional("shelf", before) { catalog.shelf(id).filter(known::contains) }
            val new = shelf(XboxCatalog.NEW, old.new)
            val leaving = shelf(XboxCatalog.LEAVING, old.leaving)
            val popular = shelf(XboxCatalog.POPULAR, old.popular)
            val time = time(market)
            if (first) firstCovers(games.filter { it.playable }.mapNotNull { it.cover }) { done, total -> step(CloudStep.COVERS, done, total) }

            // Names that did not come are asked for at the next showing
            // The job that fetches ahead went on meanwhile: what it learned of a game stays
            val now = flow.value.byId
            val whole = games.map { g -> now[g.id]?.let { g.copy(players = it.players, released = it.released) } ?: g }
            val answered = complete && logins.none { login -> login.refusal?.let { !definite(it) } == true }
            val library = CloudLibrary(CloudAccess.ALLOWED, plan(titles.values.flatMapTo(HashSet()) { it.subscriptions }), time, whole, recent, new, leaving, popular, checkedAt = if (answered) wall() else null)
            flow.value = library.copy(ahead = flow.value.ahead)
            keep()
            // Neither do names that did not come say anything of their covers, nor offerings that did not
            if (complete && told) blocking {
                files.dropCoversBut(games.mapNotNull { it.cover })
                files.dropDetails(language, files.details(language) - known)
            }
            // What a host did not give for a fault of its own is asked for again
            broken.values.removeAll { it != GONE }
            // The games may be others than those it works on
            ahead?.cancelAndJoin()
            goAhead()
        } catch (e: XboxException) {
            log.line("library: ${e.message}")
            flow.update { it.copy(checking = false, failure = e.failure) }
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

    private fun grants(logins: List<XboxCloudLogin>) = logins.filter { it.grant != null }.map { it.offering }

    /** Neither login lets the account in: its library is over. A fault of the service is thrown and changes nothing. */
    private suspend fun refused(logins: List<XboxCloudLogin>) {
        val refusals = logins.mapNotNull { it.refusal }
        val access = when {
            // One offering's word is not the other's: the plan is only known when both gave theirs
            !refusals.all(::definite) -> throw refusals.first { !definite(it) }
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
                        val got = fetched(address, CloudPicture.COVER)
                        if (got is Fetched.Unreached || got is Fetched.None && !got.forGood) failed++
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
    // The covers that got no answer or a refusal for now, one after the other: from [GIVE_UP] on that is the connection or a host that wants
    // fewer questions, not the pictures. Each such pause is twice as long as the one before
    private val unreached = ArrayList<String>()
    private var pauses = 0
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
                        is Fetched.Kept -> { unreached.clear(); pauses = 0 }
                        is Fetched.None -> if (got.forGood) broken[address] = GONE else failed(address)
                        Fetched.Full -> full = true
                        Fetched.Unreached -> failed(address)
                    }
                    if (clock.now() - told >= TELL_MS) {
                        told = clock.now()
                        flow.update { it.copy(ahead = CloudAhead(total - wanted.size, total)) }
                    }
                }
            }
        }
    }

    private fun failed(address: String) {
        broken[address] = (broken[address] ?: 0) + 1
        unreached += address
        if (unreached.size < GIVE_UP) return
        unreached.forEach(broken::remove)
        unreached.clear()
        offlineUntil = clock.now() + (OFFLINE_MS shl pauses)
        if (pauses < MOST_PAUSES) pauses++
    }

    // The state is another with every cover that is told of, the list mostly the same
    private var byId = emptyMap<String, CloudGame>()
    private var byIdOf: List<CloudGame>? = null
    private fun byId(): Map<String, CloudGame> {
        val games = flow.value.games
        if (byIdOf !== games) {
            byIdOf = games
            byId = flow.value.byId
        }
        return byId
    }

    /** What is on the screen first, then the order of the list. */
    private fun nextCover(): String? {
        val games = byId()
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
        // Most records only say again what the lists know: no new list, no file
        val games = byId()
        if (now.values.none { new -> games[new.id]?.let { it.players != new.players || it.released != new.released } == true }) return
        flow.update { library -> library.copy(games = library.games.map { g -> now[g.id]?.let { g.copy(players = it.players, released = it.released) } ?: g }) }
        keep()
    }

    private val news = HashMap<String, CloudDetails>()
    private var telling: Job? = null

    /** [tell], for one record at a time: those of the next seconds together. */
    private fun tellSoon(record: CloudDetails) {
        news[record.id] = record
        if (telling?.isActive != true) telling = work.launch {
            rest(TOGETHER_MS)
            tell(news)
        }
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

    private val turns = NewestFirst(WORKERS)

    override suspend fun picture(address: String, kind: CloudPicture): File? = withContext(scope.coroutineContext[kotlin.coroutines.ContinuationInterceptor]!!) {
        files.kept(address, kind) ?: run {
            // One that scrolled away before its turn is never asked for; one that is on its way needs none
            val turn = address to kind !in running
            if (turn) turns.take()
            (fetched(address, kind, if (turn) turns::giveBack else null) as? Fetched.Kept)?.file
        }
    }

    /** [taken]: gives back the turn that was taken for it, once the call is over, not when nobody waits for it any more. */
    private suspend fun fetched(address: String, kind: CloudPicture, taken: (() -> Unit)? = null): Fetched {
        // Given to the call that is made for it; without one (kept already, on its way, the account gone) it goes back here
        var turn = taken
        try {
            return files.kept(address, kind)?.let { Fetched.Kept(it) } ?: own {
                running.getOrPut(address to kind) {
                    // Of its own: another may wait for the same one
                    work.async { try { load(address, kind) } finally { running -= address to kind } }.also { call -> turn?.let { giveBack -> turn = null; call.invokeOnCompletion { giveBack() } } }
                }.also { turn?.invoke(); turn = null }.await()
            } ?: Fetched.Unreached
        } finally {
            turn?.invoke()
        }
    }

    private suspend fun load(address: String, kind: CloudPicture): Fetched {
        val url = XboxCatalogPictures.url(address, kind.width) ?: return Fetched.None(forGood = true)
        return try {
            blocking {
                val bytes = pictures.fetch(url, null)!!.bytes
                if (!XboxCatalogPictures.isPicture(bytes)) Fetched.None(forGood = true) else files.keep(address, kind, bytes)?.let { Fetched.Kept(it) } ?: Fetched.Full
            }
        } catch (e: XboxNoPicture) {
            Fetched.None(forGood = e.code == 404 || e.code == 410 || e.code in 200..299)
        } catch (_: IOException) {
            Fetched.Unreached
        }
    }

    override suspend fun details(id: String): CloudDetails? = own { record(id) }

    /** The kept record at once; an old one is asked for behind it and shows the next time. */
    private suspend fun record(id: String): CloudDetails? {
        val language = opened ?: return null
        val kept = blocking { files.details(language, id) } ?: return renewed(language, id)
        if (wall() - kept.second >= RECORD_FRESH_MS && renewing.add(id)) work.launch { try { renewed(language, id) } finally { renewing -= id } }
        return kept.first
    }

    private val renewing = HashSet<String>()

    private suspend fun renewed(language: String, id: String): CloudDetails? = try {
        blocking { XboxCatalog(http, log, market, language).details(listOf(id))[id]?.also { files.write(language, it) } }?.also(::tellSoon)
    } catch (_: XboxException) {
        null
    }

    override suspend fun facts(id: String, early: (CloudFacts?) -> Unit): CloudFacts? = own { factsOf(id, early) }

    private suspend fun factsOf(id: String, early: (CloudFacts?) -> Unit): CloudFacts? {
        val game = flow.value.byId[id] ?: return null
        // The record names the studio and the year, which tell two games of one name apart
        val record = record(id) ?: return null
        // Kept facts at once; what is due is asked for behind them and shows the next time
        facts.kept(record)?.takeUnless { facts.busy(record) }?.let { kept ->
            work.launch { facts.of(record) { english(game) } }
            return kept
        }
        return facts.of(record, early) { english(game) }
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
        if (open == null) return null
        val (offering, session) = open.firstOrNull() ?: return CloudRunning(null, 0)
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
        for (job in listOf(opening, check, glance, ahead)) job?.cancelAndJoin()
        endWork()
        blocking { files.forget() }
        facts.forget()
        opened = null
        triedAt = null
        glancedAt = null
        streamed = false
        uncounted.value = null
        others = null
        broken.clear()
        unreached.clear()
        pauses = 0
        news.clear()
        full = false
        read.clear()
        flow.value = CloudLibrary()
    }

    companion object {
        /** The shelves may be kept for 6 to 10 minutes, by the service's word. */
        const val FRESH_MS = 10 * 60_000L
        /** After a failed check, when the dashboard is shown again. */
        const val AGAIN_MS = 60_000L
        /** After a stream, before the games played last are asked for. */
        const val SETTLED_MS = 5_000L
        /** After a stream, before the hours are asked for: Microsoft counted a game 22 s after its end (measured 2026-12-29). */
        const val COUNTED_MS = 30_000L
        /** Once more when it had not by then. */
        const val COUNTED_LATER_MS = 90_000L
        /** For how long DELOS's own count stands against an answer that does not know the stream. */
        const val COUNT_HOLDS_MS = 30 * 60_000L
        const val NAMES_FRESH_MS = 24 * 60 * 60_000L
        const val RECORD_FRESH_MS = 7 * 24 * 60 * 60_000L
        /** 2933 names came in 10 s this way, 100 covers in 2 to 8 s. */
        private const val WORKERS = 6
        private const val RECORD_WORKERS = 2
        private const val TRIES = 2
        /** In [broken]: the host has no such picture, now or later. */
        private const val GONE = Int.MAX_VALUE
        /** A pause doubles this often, to 16 minutes. */
        private const val MOST_PAUSES = 5
        /** Single records that change the lists are told together after this. */
        private const val TOGETHER_MS = 5_000L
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

/** Gives [free] turns at a time; who waits last gets the next one, since a scrolling grid wants what it shows now. One thread. */
internal class NewestFirst(private var free: Int) {
    private val waiting = ArrayList<CompletableDeferred<Unit>>()

    suspend fun take() {
        if (free > 0) { free--; return }
        val turn = CompletableDeferred<Unit>()
        waiting += turn
        try {
            turn.await()
        } catch (e: CancellationException) {
            // It may have been given in the moment before
            if (!waiting.remove(turn)) giveBack()
            throw e
        }
    }

    fun giveBack() { waiting.removeLastOrNull()?.complete(Unit) ?: free++ }
}

/** The catalogue's pictures and trailers: which address may be asked, a picture's size, and whether a file is one. */
internal object XboxCatalogPictures {
    private val HOSTS = listOf(".s-microsoft.com", ".xboxservices.com")
    /** Of 3,933 trailers in the catalogue of December 2026, 12 lie at Steam's. */
    private val TRAILER_HOSTS = HOSTS + ".steamstatic.com"

    /** [address], when it is over HTTPS and at one of [hosts]; else null. */
    private fun at(hosts: List<String>, address: String): java.net.URI? = runCatching { java.net.URI(address) }.getOrNull()?.takeIf { uri ->
        uri.scheme == "https" && uri.userInfo == null && uri.port == -1 && uri.host?.lowercase()?.let { host -> hosts.any(host::endsWith) } == true
    }

    /** Whether a trailer may be asked for at [address]. */
    fun trailer(address: String): Boolean = at(TRAILER_HOSTS, address) != null

    /** The picture at [address], [width] wide, as a JPEG; null when it is not at one of Microsoft's hosts for them. */
    fun url(address: String, width: Int): String? = at(HOSTS, address)?.let { "https://${it.host.lowercase()}${it.rawPath.orEmpty()}?w=$width&format=jpg" }

    fun isPicture(bytes: ByteArray): Boolean {
        fun starts(vararg with: Int) = bytes.size > 100 && with.indices.all { bytes[it].toInt() and 0xFF == with[it] }
        return starts(0xFF, 0xD8, 0xFF) || starts(0x89, 0x50, 0x4E, 0x47)
    }
}

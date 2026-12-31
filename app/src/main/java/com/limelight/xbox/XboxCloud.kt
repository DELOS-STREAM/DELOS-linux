package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer

/** How one login of the cloud ended: with a [grant], or with the reason it was refused. */
internal class XboxCloudLogin(val offering: XboxOffering, val grant: XboxGrant?, val refusal: XboxException?) {
    /** What the refusal means as far as it is known (2.4). */
    val meaning: String get() = when {
        grant != null -> "Allowed."
        refusal?.code == "OfferingAccessDenied" -> "The account has no access to this offer."
        refusal?.status == 404 -> "The offer is not available in this country."
        else -> refusal?.failure?.sentence.orEmpty()
    }
}

/** A title of a cloud offering with this account's rights (4.3). [id] and [productId] are what the player plays: never logged. */
internal class XboxTitle(
    val offering: XboxOffering, val id: String, val productId: String, val entitled: Boolean, val freeInStore: Boolean,
    val programs: Set<String>, val subscriptions: Set<String>, val userPrograms: Set<String>, val inputs: Set<String>, val maxSessionSeconds: Long?,
    /** In epoch milliseconds, in the list of what was played last. */
    val lastPlayed: Long? = null,
) {
    /** The title is in a program that a subscription of this account holds. */
    val inPlan: Boolean get() = programs.any(subscriptions::contains)

    /** The rule of 4.3. */
    val playable: Boolean get() = entitled || inPlan || offering == XboxOffering.CLOUD_FREE

    /** Plays with the fingers on the screen. */
    val touch: Boolean get() = inputs.any { it in TOUCH }

    /** The account's rights, without a name: for the screen and the log. */
    fun rights(): String = "hasEntitlement ${yes(entitled)}, in the plan ${yes(inPlan)}, free in the store ${yes(freeInStore)}, " +
        "programs ${codes(programs)}, subscriptions ${codes(subscriptions)}, own programs ${codes(userPrograms)}, inputs ${codes(inputs)}, " +
        "longest session ${maxSessionSeconds?.let { "${it / 60} min" } ?: "not stated"}"

    companion object {
        private val TOUCH = setOf("NativeTouch", "CustomTouchOverlay", "GenericTouch")

        fun yes(value: Boolean) = if (value) "yes" else "no"
        fun codes(values: Set<String>) = values.sorted().joinToString("+").ifEmpty { "none" }

        /** Null for an entry without a title id: it cannot be started. */
        fun read(offering: XboxOffering, o: JsonObject): XboxTitle? {
            val details = o.child("details") ?: JsonObject()
            fun set(key: String): Set<String> = (details.get(key) as? com.google.gson.JsonArray)?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.let(XboxLog::code) }.orEmpty().toSet()
            return XboxTitle(offering, o.text("titleId")?.ifBlank { null } ?: return null, details.text("productId").orEmpty().uppercase(), details.flag("hasEntitlement"),
                details.flag("isFreeInStore"), set("programs"), set("userSubscriptions"), set("userPrograms"), set("supportedInputTypes"), details.long("maxSessionLengthInSeconds"),
                (o.child("titleHistory") ?: details.child("titleHistory"))?.text("lastTimePlayed")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() })
        }
    }
}

/** What a list of titles says of the account, in numbers and codes: it may be shown and logged. */
internal class XboxTitleCounts(private val titles: List<XboxTitle>) {
    private fun many(match: (XboxTitle) -> Boolean) = titles.count(match)

    fun lines(): List<String> = buildList {
        add("${titles.size} titles, ${many { it.playable }} playable by the rule of the specification")
        if (titles.isEmpty()) return@buildList
        add("hasEntitlement: ${many { it.entitled }}; in the plan: ${many { it.inPlan }}; free in the store: ${many { it.freeInStore }}")
        add("hasEntitlement and in the plan: ${many { it.entitled && it.inPlan }}; only hasEntitlement: ${many { it.entitled && !it.inPlan }}; only in the plan: ${many { !it.entitled && it.inPlan }}; neither: ${many { !it.entitled && !it.inPlan }}")
        add("Only hasEntitlement, by program: ${byCode(titles.filter { it.entitled && !it.inPlan }) { it.programs }}")
        add("Programs: ${byCode(titles) { it.programs }}")
        add("Subscriptions of the account: ${byCode(titles) { it.subscriptions }}")
        add("Own programs: ${byCode(titles) { it.userPrograms }}")
        add("Inputs: ${byCode(titles) { it.inputs }}")
        add("With a longest session: ${many { it.maxSessionSeconds != null }}")
    }

    private fun byCode(from: List<XboxTitle>, codes: (XboxTitle) -> Set<String>): String =
        from.flatMap(codes).groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).joinToString(", ") { "${it.key} ${it.value}" }.ifEmpty { "none" }
}

/**
 * The account's cloud gaming: its two logins, the titles with their rights, their names and the wait (2.4, 4.3). Blocking. Names and ids of titles
 * are shown and never logged; the log gets numbers and codes.
 */
internal class XboxCloud(private val http: XboxHttp, private val tokens: XboxTokens, store: XboxStore, private val clock: XboxClock, private val log: XboxLog) {
    private val apis = CLOUD.associateWith { XboxApi(http, tokens, XboxIdentity.WINDOWS, log, it) }
    private val left = XboxLeftSessions(store, log, clock) { apis[it] ?: XboxApi(http, tokens, XboxIdentity.WINDOWS, log, it) }

    /** Tries both logins, [anew] or with what an earlier one gave while it is good; a refusal of one never fails the other. No network and a sign-in that is over are failures of all. */
    fun logins(anew: Boolean = true): List<XboxCloudLogin> = CLOUD.map { offering ->
        try {
            val grant = tokens.streaming(offering, anyway = anew)
            log.line("${offering.loginStep}: ${grant.regions.size} regions, choice ${XboxTitle.yes(grant.mayChooseRegion)}, good for ${(grant.expiresAt - clock.now()) / 60_000} min")
            XboxCloudLogin(offering, grant, null)
        } catch (e: XboxException) {
            if (e.failure in FOR_ALL) throw e
            log.line("${offering.loginStep}: refused, ${e.message}")
            XboxCloudLogin(offering, null, e)
        }
    }

    fun endLeft() = left.endAll()

    /** The titles of [offering] with this account's rights. */
    fun titles(offering: XboxOffering): List<XboxTitle> = list(offering, "titles", "v2/titles")

    /** What was played last, the newest first as the service sends it. */
    fun recent(offering: XboxOffering): List<XboxTitle> = list(offering, "recent titles", "v2/titles/mru?mr=25")

    private fun list(offering: XboxOffering, step: String, path: String): List<XboxTitle> {
        val api = apis.getValue(offering)
        val o = api.send(step, "GET", "${tokens.home(offering).base}/$path", limitMs = LIST_LIMIT_MS).objectOrFail(step, log)
        val entries = o.children("results")
        val found = entries.mapNotNull { XboxTitle.read(offering, it) }
        log.line("$step (${offering.id}): ${o.long("totalItems") ?: "no"} stated, ${entries.size} sent, more to come ${XboxTitle.yes(o.text("continuationToken") != null)}")
        XboxTitleCounts(found).lines().forEach { log.line("$step (${offering.id}): $it") }
        return found
    }

    /**
     * The names of [titles] by product id, from the public catalogue, which needs no account. One that has no name there is left out, and so is a part
     * the catalogue did not answer in two tries; only when it answers none of them this fails.
     */
    fun names(titles: List<XboxTitle>, market: String, locale: String, progress: (Int, Int) -> Unit = { _, _ -> }): Map<String, String> {
        val ids = titles.map { it.productId }.filter { it.isNotEmpty() }.distinct()
        val catalog = XboxCatalog(http, log, market, locale)
        val names = HashMap<String, String>()
        var answered = false
        var failure: XboxException? = null
        ids.chunked(XboxCatalog.AT_ONCE).forEachIndexed { i, some ->
            progress(i * XboxCatalog.AT_ONCE, ids.size)
            try {
                catalog.entries(some).forEach { (id, entry) -> names[id] = entry.name }
                answered = true
            } catch (e: XboxException) {
                if (e.failure == XboxFailure.CANCELLED) throw e
                failure = e
            }
        }
        log.line("${XboxCatalog.NAMES}: ${names.size} of ${ids.size} found")
        failure?.let { if (!answered) throw it }
        return names
    }

    /** The whole wait the service expects for [title] now, in seconds. */
    fun wait(title: XboxTitle): Long? = wait(XboxTarget(title.offering, title.id))

    /** Where the chosen server refuses the question, the service's own is asked: a start would go there ([XboxSession.start]). */
    fun wait(target: XboxTarget): Long? {
        val api = apis.getValue(target.offering)
        val bases = api.cloudBases()
        var refused = false
        val here = try {
            wait(api, target.id, log, bases.first()) { refused = true }
        } catch (e: XboxException) {
            if (bases.size == 1 || e.failure !in XboxRegions.REFUSALS) throw e
            refused = true
            null
        }
        return if (refused && bases.size > 1) wait(api, target.id, log, bases.last()) else here
    }

    /** The cloud sessions of this account that DELOS did not end, on whichever device they play. */
    fun active(offering: XboxOffering): List<String> = activeSessions(offering).map { it.address }
    fun activeSessions(offering: XboxOffering): List<XboxLeftSessions.Active> = left.activeSessions(offering, lenient = true)

    /** Ends [sessions], which the player agreed to; false when one could not be ended. */
    fun end(offering: XboxOffering, sessions: List<String>): Boolean = sessions.map { left.end(left.left(offering, it)) }.all { it }

    companion object {
        val CLOUD = listOf(XboxOffering.CLOUD, XboxOffering.CLOUD_FREE)
        /** The whole catalogue is an answer of some megabytes. */
        private const val LIST_LIMIT_MS = 40_000L
        /** The failures of one login that are the other's as well. */
        val FOR_ALL = setOf(XboxFailure.NO_NETWORK, XboxFailure.SIGNED_OUT, XboxFailure.CANCELLED)

        /** The account may not use this offer; any other refusal of a login may be gone at the next try. */
        fun definite(refusal: XboxException) = refusal.code == "OfferingAccessDenied" || refusal.status == 404

        /** What the last cloud stream of this run of the app found out, for the test screen. Numbers and codes only. */
        @Volatile var lastRun: List<String> = emptyList()

        /** Asks the host [base]; [refused] is called when it answers with a refusal. */
        fun wait(api: XboxApi, titleId: String, log: XboxLog, base: String = api.base ?: api.cloudBase(), refused: () -> Unit = {}): Long? {
            val step = "waiting time"
            val id = java.net.URLEncoder.encode(titleId, "UTF-8").replace("+", "%20")
            val answer: HttpsAnswer = api.send(step, "GET", "$base/v1/waittime/$id")
            if (!answer.ok) refused()
            val o = if (answer.ok) parseObject(answer.body) else null
            log.line("$step: HTTP ${answer.code} ${o?.let { XboxLog.fields(it, codes = false) } ?: errorCode(answer.body).orEmpty()}")
            return o?.long("estimatedTotalWaitTimeInSeconds")
        }
    }
}

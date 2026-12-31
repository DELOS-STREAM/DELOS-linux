package com.limelight.xbox

import com.google.gson.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What the lists need of a game, as the catalogue names it. */
internal data class CatalogEntry(val name: String, val publisher: String?, val categories: List<String>, val cover: String?)

/**
 * The public catalogue (4.3), without an account, for one country and language. Blocking; any thread. The short record of a game comes 50 at a time in
 * about a second, the full one 20 at a time in 4 to 18 s (measured 2026-12-28). Names are shown and never logged.
 */
internal class XboxCatalog(private val http: XboxHttp, private val log: XboxLog, private val market: String, private val locale: String) {
    /** The short records of [ids], at most [AT_ONCE], by id in capitals; one the catalogue does not know is left out. */
    fun entries(ids: List<String>): Map<String, CatalogEntry> = products(ids, SHORT, NAMES).mapNotNull { (id, o) ->
        id to CatalogEntry(o.named("ProductTitle") ?: return@mapNotNull null, o.named("PublisherName"), o.texts("LocalizedCategories"), picture(o.child("Image_Poster")))
    }.toMap()

    /** The full records of [ids], at most [DETAILS_AT_ONCE]. */
    fun details(ids: List<String>): Map<String, CloudDetails> {
        val records = products(ids, FULL, DETAILS)
        // A host of Microsoft's that DELOS does not know yet would take its trailers away without a word
        val strange = records.flatMap { (_, o) -> o.children("Trailers").mapNotNull(::stream) }.filterNot(XboxCatalogPictures::trailer)
        if (strange.isNotEmpty()) log.line("$DETAILS: ${strange.size} trailers left out, at " +
            strange.map { XboxLog.code(runCatching { java.net.URI(it).host }.getOrNull()) ?: "no readable host" }.distinct().joinToString(", "))
        return records.associate { (id, o) -> id to details(id, o) }
    }

    /** The games of shelf [id] in its order; the first element of the answer describes the shelf. */
    fun shelf(id: String): List<String> {
        val step = "shelf"
        val answer = http.call(XboxRequest(step, "GET", "https://catalog.gamepass.com/sigls/v2?id=$id&market=$market&language=$locale", XboxConstants.CATALOG_HEADERS), log)
        if (!answer.ok) throw XboxException(XboxFailure.REFUSED, step, answer.code, errorCode(answer.body))
        val list = runCatching { com.google.gson.JsonParser.parseString(answer.body).asJsonArray }.getOrNull() ?: throw XboxException(XboxFailure.UNREADABLE, step, answer.code)
        return list.mapNotNull { (it as? JsonObject)?.text("id")?.uppercase() }.distinct()
    }

    /** Asked once more when it did not come or the catalogue was overloaded, as it often is the first time. */
    private fun products(ids: List<String>, hydration: String, step: String): List<Pair<String, JsonObject>> {
        fun ask() = http.call(XboxRequest(step, "POST", XboxConstants.catalogUrl(market, locale, hydration), XboxConstants.CATALOG_HEADERS,
            json("Products" to ids).toString(), limitMs = LIMIT_MS), log).objectOrFail(step, log)
        val o = try { ask() } catch (e: XboxException) {
            if (e.failure != XboxFailure.NO_NETWORK && e.failure != XboxFailure.SERVICE_DOWN) throw e
            ask()
        }
        // A map by product id, or a list (4.3)
        return o.child("Products")?.entrySet()?.mapNotNull { (id, value) -> (value as? JsonObject)?.let { id.uppercase() to it } }
            ?: o.children("Products").mapNotNull { p -> p.text("StoreId")?.let { it.uppercase() to p } }
    }

    companion object {
        /** The catalogue takes 100 at most. */
        const val AT_ONCE = 50
        const val DETAILS_AT_ONCE = 20
        const val NAMES = "title names"
        private const val DETAILS = "game details"
        private const val LIMIT_MS = 25_000L
        private const val SHORT = "RemoteLowJade0"
        private const val FULL = "RemoteHighSapphire0"

        const val NEW = "44a55037-770f-4bbf-bde5-a9fa27dba1da"
        const val LEAVING = "393f05bf-e596-4ef6-9487-6d4fa0eab987"
        const val POPULAR = "e7590b22-e299-44db-ae22-25c61405454c"

        private fun JsonObject.named(key: String) = text(key)?.trim()?.ifEmpty { null }
        private fun JsonObject.texts(key: String): List<String> =
            (get(key) as? com.google.gson.JsonArray)?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.replace('\u00a0', ' ')?.trim()?.ifEmpty { null } }.orEmpty()

        private fun picture(o: JsonObject?): String? = o?.named("URL")?.let { if (it.startsWith("//")) "https:$it" else it }
        private fun stream(trailer: JsonObject): String? = trailer.child("FormatURL")?.named("Hls")

        fun details(id: String, o: JsonObject): CloudDetails {
            val features = o.children("Attributes")
            return CloudDetails(id, description = o.named("ProductDescription"), summary = o.named("ProductDescriptionShort"), publisher = o.named("PublisherName"), developer = o.named("DeveloperName"),
                // The day in UTC: the service means the moment of the start of sale. A placeholder far ahead is no day
                released = o.text("OriginalReleaseDate")?.let { runCatching { Instant.parse(it).atZone(ZoneOffset.UTC).toLocalDate() }.getOrNull() }?.takeIf { it.year in 1980..2100 },
                rating = o.child("ContentRating")?.let { r -> r.named("LongName")?.let { CloudRating(it, r.named("Description"), r.long("Age")?.toInt(), r.texts("LocalizedDescriptors") + r.texts("LocalizedInteractiveElements")) } },
                features = features.mapNotNull { it.named("LocalizedName")?.replace(Regex("""\s+"""), " ") },
                wide = picture(o.child("Image_Hero")) ?: picture(o.child("Image_TitledHero")),
                screenshots = o.children("Screenshots").mapNotNull(::picture).distinct(),
                trailers = o.children("Trailers").mapNotNull { t ->
                    // The player and the still made from it ask this address by themselves
                    CloudTrailer(t.named("Caption"), stream(t)?.takeIf(XboxCatalogPictures::trailer) ?: return@mapNotNull null, t.named("PreviewImageURL")?.let { if (it.startsWith("//")) "https:$it" else it })
                },
                players = players(features.mapNotNull { it.text("Name") }))
        }

        /** Null when the record names no way to play. */
        fun players(names: List<String>): Set<CloudPlayers>? = buildSet {
            if ("SinglePlayer" in names) add(CloudPlayers.SOLO)
            if (names.any { it.startsWith("XblOnline") || it.startsWith("XblCrossPlatform") }) add(CloudPlayers.ONLINE)
            if (names.any { it.startsWith("XblLocal") || it == "SharedSplitScreen" }) add(CloudPlayers.LOCAL)
        }.ifEmpty { null }
    }
}

/** The day as it is kept, and back. */
internal fun LocalDate?.kept(): String = this?.toString().orEmpty()
internal fun keptDay(text: String?): LocalDate? = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

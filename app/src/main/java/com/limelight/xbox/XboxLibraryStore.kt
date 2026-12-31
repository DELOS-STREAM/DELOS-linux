package com.limelight.xbox

import com.google.gson.JsonObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** The lists as they are kept: [library] without what only a running check knows, the country they are for, and when all names were asked for last. */
internal class KeptLibrary(val library: CloudLibrary, val market: String, val namesAt: Long, /** Whose it is ([XboxStore.account]); null when that was not known. */ val account: String? = null)

/**
 * The cloud library on the device, under [root] (the app's own files, left out of backups): the lists and full records of the signed-in account per
 * language, and the pictures, which are the same for everybody. A file is written beside its place and then moved there, so that none is ever half; one
 * that cannot be read is none. Blocking; any thread, but for [kept].
 */
internal class XboxLibraryStore(private val root: File, private val log: XboxLog) {
    private val pictures = File(root, "pictures")
    // The names of the files that are there: asked while the grid is drawn, so never from the disk
    private val there = CloudPicture.entries.associateWith { ConcurrentHashMap.newKeySet<String>() }

    /** Learns which pictures there are; once, before anything else is asked. */
    fun open() {
        for (kind in CloudPicture.entries) folder(kind).listFiles()?.forEach { if (!it.name.endsWith(PART) && it.length() > 0) there.getValue(kind) += it.name }
    }

    // ---- Lists ----

    private fun lists(locale: String) = File(root, "lists-$locale.json")

    fun read(locale: String): KeptLibrary? {
        val file = lists(locale).takeIf { it.isFile } ?: return null
        return runCatching { library(parseObject(file.readText())!!) }.onFailure { log.line("the kept library cannot be read (${it.javaClass.simpleName})"); file.delete() }.getOrNull()
    }

    fun write(locale: String, kept: KeptLibrary) = put(lists(locale)) { it.writeText(json(kept).toString()) }

    // ---- Full records ----

    private fun records(locale: String) = File(root, "details-$locale")

    /** Null for an id that is no plain name: it comes from the service and becomes a file's. */
    private fun record(locale: String, id: String) = if (ID.matches(id)) File(records(locale), "$id.json") else null

    fun details(locale: String): Set<String> = records(locale).list()?.filter { it.endsWith(".json") }?.mapTo(HashSet()) { it.removeSuffix(".json") }.orEmpty()

    /** The kept record and when it was written. */
    fun details(locale: String, id: String): Pair<CloudDetails, Long>? {
        val file = record(locale, id)?.takeIf { it.isFile } ?: return null
        return runCatching { details(id, parseObject(file.readText())!!) to file.lastModified() }.getOrElse { file.delete(); null }
    }

    /** False when the device has no room for it. */
    fun write(locale: String, details: CloudDetails): Boolean = record(locale, details.id)?.let { file -> put(file) { it.writeText(json(details).toString()) } } != false

    fun dropDetails(locale: String, ids: Collection<String>) = ids.forEach { record(locale, it)?.delete() }

    /** The account is gone: its lists and records in every language, and the pictures of what was looked at. The covers are everybody's and stay. */
    fun forget() {
        root.listFiles()?.filter { it.name.startsWith("lists-") || it.name.startsWith("details-") }?.forEach { it.deleteRecursively() }
        for (kind in CloudPicture.entries) if (kind != CloudPicture.COVER) delete(kind)
    }

    // ---- Pictures ----

    private fun folder(kind: CloudPicture) = File(pictures, kind.name.lowercase())

    /** The file of [address] when it is there. Does not touch the disk. */
    fun kept(address: String, kind: CloudPicture): File? = name(address).let { name -> if (name in there.getValue(kind)) File(folder(kind), name) else null }

    fun keep(address: String, kind: CloudPicture, bytes: ByteArray): File? {
        val file = File(folder(kind), name(address))
        if (!put(file) { it.writeBytes(bytes) }) return null
        there.getValue(kind) += file.name
        return file
    }

    /** Deletes the covers that belong to none of [addresses]. */
    fun dropCoversBut(addresses: Collection<String>) {
        val wanted = addresses.mapTo(HashSet(), ::name)
        val gone = there.getValue(CloudPicture.COVER).filter { it !in wanted }
        gone.forEach { there.getValue(CloudPicture.COVER) -= it; File(folder(CloudPicture.COVER), it).delete() }
        if (gone.isNotEmpty()) log.line("covers: ${gone.size} of games that are gone deleted")
    }

    fun size(): Long = pictures.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun deletePictures() = CloudPicture.entries.forEach(::delete)

    private fun delete(kind: CloudPicture) {
        there.getValue(kind).clear()
        folder(kind).deleteRecursively()
    }

    private fun put(file: File, write: (File) -> Unit): Boolean = try {
        file.parentFile?.mkdirs()
        val part = File(file.path + PART)
        write(part)
        if (!part.renameTo(file)) throw IOException("not renamed")
        true
    } catch (e: IOException) {
        // A full disk: what is there stays
        log.line("the library is not kept (${e.javaClass.simpleName})")
        false
    }

    companion object {
        private const val PART = ".part"
        private const val VERSION = 1
        private val ID = Regex("[A-Z0-9]{4,32}")
        private val NAME = Regex("""[A-Za-z0-9][A-Za-z0-9.\-]{7,199}""")
        private val names = ConcurrentHashMap<String, String>()

        /** The last part of an address holds the picture's own id; anything else is named by its hash. */
        fun name(address: String): String = names.getOrPut(address) {
            address.substringBefore('?').substringAfterLast('/').takeIf(NAME::matches)
                ?: java.security.MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString("") { "%02x".format(it) }
        }

        // ---- The files' form ----

        private fun players(set: Set<CloudPlayers>?) = set?.joinToString(",") { it.name }.orEmpty()
        private fun players(text: String?) = text?.split(',')?.mapNotNull { n -> CloudPlayers.entries.firstOrNull { it.name == n } }?.toSet()?.ifEmpty { null }
        private fun JsonObject.texts(key: String) = (get(key) as? com.google.gson.JsonArray)?.map { it.asString }.orEmpty()
        private fun JsonObject.maybe(key: String) = text(key)?.ifEmpty { null }

        /** Without what is empty: most of three thousand games' fields. */
        private fun slim(vararg fields: Pair<String, Any?>) = json(*fields.mapNotNull { (key, value) ->
            if (value == null || value == "" || value == false || value is List<*> && value.isEmpty()) null else key to value }.toTypedArray())

        fun json(kept: KeptLibrary): JsonObject = kept.library.run {
            slim("version" to VERSION, "market" to kept.market, "namesAt" to kept.namesAt, "account" to kept.account, "checkedAt" to checkedAt, "access" to access.name, "plan" to plan,
                "time" to time?.let { slim("left" to it.leftMinutes, "total" to it.totalMinutes, "unlimited" to it.unlimited, "resets" to it.resets?.name, "seconds" to it.leftSeconds, "countedAt" to it.countedAt) },
                "games" to games.map { g ->
                    slim("id" to g.id, "target" to g.target.text, "name" to g.name, "playable" to g.playable, "publisher" to g.publisher, "categories" to g.categories, "cover" to g.cover,
                        "touch" to g.touch, "players" to players(g.players), "released" to g.released.kept())
                },
                "recent" to recent.map { slim("id" to it.id, "at" to it.at) }, "new" to new, "leaving" to leaving, "popular" to popular)
        }

        fun library(o: JsonObject): KeptLibrary {
            require(o.long("version") == VERSION.toLong())
            val games = o.children("games").map { g ->
                CloudGame(g.text("id")!!, XboxTarget.read(g.text("target")!!), g.text("name")!!, g.flag("playable"), g.text("publisher"), g.texts("categories"), g.text("cover"), g.flag("touch"),
                    players(g.text("players")), keptDay(g.text("released")))
            }
            return KeptLibrary(CloudLibrary(CloudAccess.valueOf(o.text("access")!!), o.text("plan"),
                o.child("time")?.let {
                    val left = it.long("left")?.toInt() ?: 0
                    CloudTime(left, it.long("total")?.toInt(), it.flag("unlimited"), CloudReset.entries.firstOrNull { r -> r.name == it.text("resets") }, it.long("seconds")?.toInt() ?: (left * 60), it.long("countedAt"))
                }, games,
                o.children("recent").map { CloudPlayed(it.text("id")!!, it.long("at")) }, o.texts("new"), o.texts("leaving"), o.texts("popular"), checkedAt = o.long("checkedAt")),
                o.text("market")!!, o.long("namesAt") ?: 0, o.text("account"))
        }

        fun json(d: CloudDetails): JsonObject = slim("description" to d.description, "summary" to d.summary, "publisher" to d.publisher, "developer" to d.developer, "released" to d.released.kept(),
            "rating" to d.rating?.let { slim("name" to it.name, "description" to it.description, "age" to it.age, "reasons" to it.reasons) }, "features" to d.features, "wide" to d.wide,
            "screenshots" to d.screenshots, "trailers" to d.trailers.map { slim("title" to it.title, "stream" to it.stream, "poster" to it.poster) }, "players" to players(d.players))

        fun details(id: String, o: JsonObject) = CloudDetails(id, o.maybe("description"), o.maybe("summary"), o.maybe("publisher"), o.maybe("developer"), keptDay(o.text("released")),
            o.child("rating")?.let { CloudRating(it.text("name")!!, it.maybe("description"), it.long("age")?.toInt(), it.texts("reasons")) }, o.texts("features"), o.maybe("wide"),
            // Records were kept before a trailer's host was looked at
            o.texts("screenshots"), o.children("trailers").filter { XboxCatalogPictures.trailer(it.text("stream")!!) }.map { CloudTrailer(it.maybe("title"), it.text("stream")!!, it.maybe("poster")) }, players(o.text("players")))
    }
}

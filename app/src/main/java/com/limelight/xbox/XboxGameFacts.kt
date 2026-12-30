package com.limelight.xbox

import com.limelight.shell.data.GameDetails
import com.limelight.shell.data.GameMetadata
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.MetadataCandidate
import com.limelight.shell.data.MetadataSubject
import com.limelight.shell.data.PlaytimeKey
import com.limelight.shell.data.PlaytimeStore
import com.limelight.shell.data.literalKey
import com.limelight.shell.data.matchKey
import com.limelight.shell.platform.Context
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Ratings and time to beat for a game of the cloud, through the PC side's sources, their pauses and their records ([GameMetadataStore], in a place of
 * its own). They know a game by its name alone, so an entry counts only when its studio or its year agrees as well; anything less is no match.
 */
internal class XboxGameFacts(private val records: GameMetadataStore) {
    private fun subject(record: CloudDetails, name: () -> String): MetadataSubject? {
        val title by lazy { title(name()) }
        return if (ID.matches(record.id)) MetadataSubject("xbox", record.id, { title }, { "games" }, timeOnly = true) { match(title, record, it) } else null
    }

    /** The facts of the game with the full record [record], after asking the sources where that is due; [name], its English name, is then asked for off the main thread. [early]: the ratings, once they are answered. */
    suspend fun of(record: CloudDetails, early: (CloudFacts?) -> Unit = {}, name: () -> String): CloudFacts? =
        subject(record, name)?.let { facts(records.record(it) { found -> early(facts(found, record)) }, record) }

    /** What the device has of them. */
    suspend fun kept(record: CloudDetails): CloudFacts? = subject(record) { "" }?.let { facts(records.kept(it), record) }

    /** Whether the sources are being asked about it. */
    fun busy(record: CloudDetails): Boolean = subject(record) { "" }?.let(records::busy) == true

    suspend fun forget() = records.forget()

    companion object {
        private val ID = Regex("[A-Z0-9]{4,32}")
        /** What the Store adds to a name: which of its consoles or shops the package is for. */
        private val PACKAGE = Regex("""(?i)\s*(?:[-\u2013\u2014:]\s*)?(?:for\s+)?(?:xbox (?:one|series x\s*[|/&]\s*s|series x)(?:\s*(?:&|and|\+)\s*xbox (?:one|series x\s*[|/&]\s*s))?|windows(?: 10| 11)?)(?:\s+(?:edition|version))?\s*$""")
        /** Packages of one and the same game; its ratings stand at the plain name. "Definitive" and "Remastered" are games of their own. */
        private val BUNDLE = Regex("""(?i)\s*[-\u2013\u2014:]?\s*(?:digital |super |cross-gen )*(?:deluxe|ultimate|gold|premium|standard|digital|launch|starter|cross-gen)(?: edition| bundle)\s*$""")
        /** What a company's name may carry or leave out. */
        private val LEGAL = Regex("""\b(?:inc|llc|ltd|limited|gmbh|co|corp|corporation|company|sa|ab|as|bv|srl|sro|plc|games?|studios?|entertainment|interactive|publishing|software|digital|the)\b""")

        fun title(name: String): String = name.replace(PACKAGE, "").replace(BUNDLE, "").trim().ifEmpty { name }

        /** The one entry of the same name; of several the one of the same spelling, then of the same year. Null when more than one is left. */
        fun match(name: String, record: CloudDetails, candidates: List<MetadataCandidate>): MetadataCandidate? {
            val key = matchKey(name).ifEmpty { return null }
            val same = candidates.filter { matchKey(it.name) == key }
            val literal = same.filter { literalKey(it.name) == literalKey(name) }.ifEmpty { same }
            return literal.singleOrNull() ?: literal.filter { near(it.year, record) }.singleOrNull()
        }

        private fun near(year: Int?, record: CloudDetails) = year != null && record.released != null && abs(record.released.year - year) <= 1

        /** A studio's or publisher's name without what companies add to it. */
        private fun company(name: String): String = literalKey(name.lowercase().replace(LEGAL, " ")).ifEmpty { literalKey(name) }

        /** Whether [entry] is the game of [record]: a company of both agrees, or at least the year does. */
        fun sure(entry: GameDetails, candidate: MetadataCandidate, record: CloudDetails): Boolean {
            val ours = listOfNotNull(record.publisher, record.developer).map(::company).filter { it.isNotEmpty() }
            val theirs = entry.companies.map { company(it.name) }.filter { it.isNotEmpty() }
            if (ours.any { a -> theirs.any { b -> a == b || a.length >= 4 && b.length >= 4 && (a.startsWith(b) || b.startsWith(a)) } }) return true
            return near(candidate.year, record)
        }

        fun facts(data: GameMetadata?, record: CloudDetails): CloudFacts? {
            val candidate = data?.candidate ?: return null
            val entry = data.details ?: return null
            if (!sure(entry, candidate, record)) return null
            fun score(value: Double?, count: Int) = value?.takeIf { count > 0 && it in 0.0..100.0 }?.let { CloudScore(it.roundToInt(), count) }
            return CloudFacts(score(entry.criticRating, entry.criticRatingCount), score(entry.rating, entry.ratingCount), data.completion?.seconds?.takeIf { it >= 60 }?.let { (it / 60).toInt() })
                .takeIf { it != CloudFacts() }
        }
    }
}

/** DELOS's own count of the cloud's streams, by the PC side's rules and code ([PlaytimeStore]) in a file of its own, per account and game. */
internal object XboxPlayed {
    private const val FILE = "xbox_playtime"

    fun store(context: Context) = PlaytimeStore({ context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE) })

    /** What a game's time is kept under; null while the [account] ([XboxStore.account]) or the game is not known. */
    fun key(account: String?, id: String?): PlaytimeKey? = if (account.isNullOrEmpty() || id.isNullOrEmpty()) null else PlaytimeKey(null, "xbox-cloud/$account/$id", 0)

    /** The key of the stream of [target] ([XboxTarget.text]) that plays the game with product id [id]; null for a console, whose games DELOS does not know. */
    fun ofStream(context: Context, target: String, id: String?): PlaytimeKey? = if (XboxTarget.read(target).cloud) key(XboxService.get(context).store.account, id) else null
}

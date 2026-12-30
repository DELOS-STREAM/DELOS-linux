package com.limelight.xbox

import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.LocalDate

/** How a game can be played together, as far as the catalogue says it. */
internal enum class CloudPlayers { SOLO, ONLINE, LOCAL }

/** A game of the cloud's catalogue as the lists show it. Personal in what it says of the account: shown, never logged. */
internal data class CloudGame(
    /** The product id in capitals: the key of everything here. */
    val id: String,
    /** What a start asks for (the stream's intent carries [XboxTarget.text]). */
    val target: XboxTarget,
    val name: String,
    /** The account may play it now. The others are the rest of the catalogue. */
    val playable: Boolean,
    val publisher: String? = null,
    /** In the language of the lists, the main one first. */
    val categories: List<String> = emptyList(),
    /** The address of the upright cover, for [XboxLibrary.picture]. */
    val cover: String? = null,
    /** Plays with the fingers on the screen, by the service's word. */
    val touch: Boolean = false,
    /** Null until the game's full record came: neither "alone" nor "not together". */
    val players: Set<CloudPlayers>? = null,
    /** Null until the full record came, or when it names no day. */
    val released: LocalDate? = null,
)

/** A game the account played in the cloud or on a console; [at]: when, in epoch milliseconds, null when the service does not say. */
internal data class CloudPlayed(val id: String, val at: Long?)

/** The age rating, all in the catalogue's words: "PEGI 12", "Od dvanácti let", what for. */
internal data class CloudRating(val name: String, val description: String?, val age: Int?, val reasons: List<String>)

/** A trailer: [stream] is an HLS address, [poster] a picture's. */
internal data class CloudTrailer(val title: String?, val stream: String, val poster: String?)

/** The full record of one game. A value the catalogue does not have is null or empty; nothing is made up. */
internal data class CloudDetails(
    val id: String,
    /** The catalogue answers in English where it has no text in the player's language. */
    val description: String? = null,
    val summary: String? = null,
    val publisher: String? = null,
    val developer: String? = null,
    val released: LocalDate? = null,
    val rating: CloudRating? = null,
    /** Ways to play in the catalogue's words ("Online kooperativní hra (33)"). */
    val features: List<String> = emptyList(),
    /** Addresses for [XboxLibrary.picture]. */
    val wide: String? = null,
    val screenshots: List<String> = emptyList(),
    val trailers: List<CloudTrailer> = emptyList(),
    /** As [CloudGame.players]. */
    val players: Set<CloudPlayers>? = null,
)

/** A rating of 0 to 100 and by how many it was given. */
internal data class CloudScore(val percent: Int, val count: Int)

/**
 * What Microsoft does not say of a game, from DELOS's own sources as for a PC game (IGDB, HowLongToBeat). Each value is null where the source has none.
 */
internal data class CloudFacts(val critics: CloudScore? = null, val players: CloudScore? = null, /** All styles of play together. */ val beatMinutes: Int? = null)

/** DELOS's own count of a game's cloud streams on this device: the time with a picture, and when it ended last, in epoch milliseconds. */
internal data class CloudPlayTime(val millis: Long, val lastAt: Long)

/** How often the hours of the plan are full again. The service names no day (seen 2026-12-28), so neither does DELOS. */
internal enum class CloudReset { DAILY, WEEKLY, MONTHLY }

/** The cloud's hours of the plan. [resets]: null when they never are full again, or the service does not say. */
internal data class CloudTime(
    val leftMinutes: Int, val totalMinutes: Int?, val unlimited: Boolean = false, val resets: CloudReset? = null,
    val leftSeconds: Int = leftMinutes * 60, /** When Microsoft last changed it, in epoch seconds; null: not said. */ val countedAt: Long? = null,
) {
    /** The same hours with [seconds] left. */
    fun leaving(seconds: Int) = copy(leftMinutes = seconds / 60, leftSeconds = seconds)
}

/** A cloud session of the account that still runs, on this or another device; [game] is null when the service does not say which one, or it is not in the lists. */
internal data class CloudRunning(val game: CloudGame?, /** How many run, 0: none; [XboxLibrary.endRunning] ends them all. */ val sessions: Int = 1)

/** What the account may do in the cloud. [UNKNOWN]: not answered yet, or no connection; it never reads as a missing plan. */
internal enum class CloudAccess { UNKNOWN, ALLOWED, NO_PLAN, NOT_IN_COUNTRY }

/** The three steps of the first opening, in this order. */
internal enum class CloudStep { TITLES, NAMES, COVERS }

/** Where the first opening is: [done] of [total] games in [step]; [total] is null until the first answer. */
internal data class CloudOpening(val step: CloudStep, val done: Int = 0, val total: Int? = null)

/** The pictures ahead: [kept] of [total] covers are on the device. */
internal data class CloudAhead(val kept: Int, val total: Int, val pause: CloudPause? = null) {
    val finished: Boolean get() = kept >= total
}

/** Why nothing is fetched ahead now: a stream plays, the network is metered, or there is none. */
internal enum class CloudPause { STREAM, METERED, NO_NETWORK }

/** Everything the dashboard shows of the library. Lists name games by [CloudGame.id], in the service's order; an empty shelf is hidden. */
internal data class CloudLibrary(
    val access: CloudAccess = CloudAccess.UNKNOWN,
    /** The plan's name when it is one we know ("Game Pass Ultimate"); null: say nothing. */
    val plan: String? = null,
    val time: CloudTime? = null,
    /** The whole catalogue in the service's order; empty before the first answer. */
    val games: List<CloudGame> = emptyList(),
    val recent: List<CloudPlayed> = emptyList(),
    val new: List<String> = emptyList(),
    val leaving: List<String> = emptyList(),
    val popular: List<String> = emptyList(),
    /** Set only while there is nothing to show yet. */
    val opening: CloudOpening? = null,
    /** The lists are being checked in the background. */
    val checking: Boolean = false,
    /** When the lists were last checked, in epoch milliseconds. */
    val checkedAt: Long? = null,
    /** Why the last check failed; what was there before stays. */
    val failure: XboxFailure? = null,
    val ahead: CloudAhead? = null,
) {
    /** By id; worked out once per state. */
    val byId: Map<String, CloudGame> by lazy(LazyThreadSafetyMode.PUBLICATION) { games.associateBy { it.id } }
    val playable: List<CloudGame> by lazy(LazyThreadSafetyMode.PUBLICATION) { games.filter { it.playable } }
}

/** What a picture is for: its size at the host and its place on the device. */
internal enum class CloudPicture(val width: Int) {
    /** Upright, 2 : 3. */
    COVER(480),
    /** The background and the head of the info page, 16 : 9. */
    WIDE(1600),
    /** A screenshot or a trailer's poster in a row. */
    SHOT(640),
    /** A screenshot on the whole screen. */
    SHOT_LARGE(1920),
}

/**
 * The signed-in account's cloud library: read from the device at once, checked in the background, and only what changed is fetched. The functions return
 * at once and belong to the main thread, but for the suspending ones, which do their work elsewhere.
 */
internal interface XboxLibrary {
    val state: StateFlow<CloudLibrary>

    /** The dashboard is on the screen: opens the library, and checks it when the last check is some minutes old. */
    fun shown()

    /** The start screen shows the account: asks for its plan and hours alone, without the catalogue, when they are not known or some minutes old. */
    fun glance()
    /** Asks for the plan's hours until Microsoft has counted the last game, at most twice; called for as long as they are on the screen, and never returns. */
    suspend fun awaitCount() = Unit

    /** The player's own wish for a check, whatever the age of the last one. Also the way out of a failed first opening. */
    fun refresh()

    /** The games on the screen now, the focused one first: their covers come before all others. */
    fun visible(ids: List<String>)

    /** The file of the picture at [address] when it is on the device; does not touch the disk, so it may be asked while drawing. */
    fun kept(address: String, kind: CloudPicture): File?

    /** The file of the picture at [address], fetched when it is not on the device; null when that failed. */
    suspend fun picture(address: String, kind: CloudPicture): File?

    /** The full record of game [id], from the device or the service; null when there is none or no connection. */
    suspend fun details(id: String): CloudDetails?

    /**
     * Ratings and time to beat of game [id]; null without a sure match, before the first answer came, or without a connection. Asks the sources about this
     * one game when nothing recent is kept, so it is only for a game the player opened or rests on, never for a list. [early]: the ratings as soon as they are known; the
     * time to beat comes from a slower source.
     */
    suspend fun facts(id: String, early: (CloudFacts?) -> Unit = {}): CloudFacts?

    /** How long the signed-in account played game [id] from the cloud with DELOS here; null: never. Cheap enough for drawing. */
    fun played(id: String): CloudPlayTime?

    /** Changes whenever [played] may say something new. */
    val playedChanges: StateFlow<Int>

    /** The wait the service expects for game [id] now, in whole minutes; 0: none, or less than a minute; null: not known. */
    suspend fun wait(id: String): Int?

    /** The sessions that must end before a start, the same game on another device among them; null when the service could not be asked. */
    suspend fun running(): CloudRunning?

    /** Ends the sessions [running] told of, which the player agreed to; a start is refused while one runs. False when one could not be ended. */
    suspend fun endRunning(): Boolean

    /** The size of all kept pictures in bytes, for the settings. */
    suspend fun picturesSize(): Long

    /** Deletes all kept pictures; they are fetched ahead again once the dashboard is shown. */
    suspend fun deletePictures()
}

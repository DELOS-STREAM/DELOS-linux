package com.limelight.utils

/**
 * The rules of the Android TV home screen row of recently played games ([TvChannelHelper]): one channel per PC, one preview
 * program per game started on it, newest first, at most [MAX_PROGRAMS], each with a wide (16:9) card. Pure, so the
 * launcher-independent part is tested without a TV provider.
 */
object TvRecentGames {
    /** The games a PC's row keeps; the oldest beyond go when another game starts. */
    const val MAX_PROGRAMS = 10

    /** A preview program of a PC's channel as the TV provider has it (`internal provider id` = the app id). */
    data class Program(val id: Long, val appId: String?, val weight: Int)

    /** Where a game's card comes from, in this order. */
    enum class ArtSource {
        /** A host utility's built-in wide art (the library ignores SteamGridDB for those as well). */
        BUNDLED_WIDE,
        /** The wide cover from SteamGridDB, as the library's first tile shows it. */
        WIDE,
        /** The PC's box art (portrait) on the game's colors with its name. */
        POSTER_CARD,
        /** The game's colors with its name, the library's placeholder art. */
        TITLE_CARD,
    }

    /**
     * The weight of a start at [nowMillis]: whole seconds since 1 500 000 000 000 ms of the Unix epoch, so each start weighs
     * more than the one before and the launcher shows the heaviest (the newest) first.
     */
    @JvmStatic
    fun weight(nowMillis: Long): Int = ((nowMillis - 1_500_000_000_000L) / 1000).toInt()

    @JvmStatic
    fun artSource(bundled: Boolean, hasWide: Boolean, hasPoster: Boolean): ArtSource = when {
        bundled -> ArtSource.BUNDLED_WIDE
        hasWide -> ArtSource.WIDE
        hasPoster -> ArtSource.POSTER_CARD
        else -> ArtSource.TITLE_CARD
    }

    /**
     * The programs to delete from a channel: those of games no longer in the PC's library ([apps], the app ids of a list the
     * PC confirmed; null when not known), then all but the [MAX_PROGRAMS] newest of the rest. Equal weights keep the newer
     * row id.
     */
    @JvmStatic
    fun stale(programs: List<Program>, apps: Set<String>?): List<Program> {
        val (kept, removed) = programs.partition { apps == null || it.appId in apps }
        val newest = kept.sortedWith(compareByDescending<Program> { it.weight }.thenByDescending { it.id })
        return removed + newest.drop(MAX_PROGRAMS)
    }
}

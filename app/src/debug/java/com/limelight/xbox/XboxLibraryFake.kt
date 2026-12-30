package com.limelight.xbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * Debug builds only: a cloud library of invented games, one fixed [name] per preview; nothing asks the network. Its pictures are drawn into the app's
 * cache. The names:
 * - `ready` (and every unknown one): 48 playable games of 160, all shelves, 9 h 40 min of 10 h left; `few`: three playable games.
 * - `titles`, `names`, `covers`: the steps of the first opening, standing still; `opening`: the same three running, about 6 s, then `ready`.
 * - `failed`: the first opening without a connection. `offline`: the kept library after a failed check. `checking`: the kept one during a check.
 * - `no_plan`, `not_here`: the account may not play; `none`: it may, but has no game.
 * - `hours_low`, `hours_none`, `unlimited`, `no_hours`: the time left. `no_shelves`: the service gave no shelf and nothing was played.
 * - `ahead`, `ahead_paused`: covers of the catalogue on their way, or waiting for a network that is not metered; missing covers come after a moment.
 * - `wait_short`, `wait_long`: 4 and 12 minutes of wait for every game. `other_game`: another game of the account still runs; `other_several`: two of them; `same_game`: the first game itself, on another device; `signed_out`: the sign-in has expired; `other_unknown`: the
 *   same, and the service does not say which.
 * Ratings, time to beat and time played: every sixth game has no sure match, others only one value; the first eight of "recent" were played. `bare`: none.
 * - `no_pictures`: no picture ever comes. `bare`: full records with the name alone.
 */
internal class XboxLibraryFake(context: Context, private val name: String?) : XboxLibrary {
    private val folder = File(context.cacheDir, "xbox-library-fake")
    private val games = (0 until 160).map(::game)
    override val state = MutableStateFlow(library(name))
    private val drawn = HashSet<String>()

    override fun shown() = Unit
    override fun glance() = Unit
    override fun refresh() { if (name == "failed" || name == "offline") state.update { it.copy(failure = null, checking = true) } }
    override fun visible(ids: List<String>) = Unit

    /** `opening`: runs the three steps; the preview calls it from its own scope. */
    suspend fun run() {
        if (name != "opening") return
        delay(1_000)
        for ((step, total) in listOf(CloudStep.TITLES to 2_933, CloudStep.NAMES to 2_933, CloudStep.COVERS to 48)) for (tenth in 0..10) {
            state.value = CloudLibrary(CloudAccess.ALLOWED, opening = CloudOpening(step, total * tenth / 10, total))
            delay(180)
        }
        state.value = library("ready")
    }

    private fun library(name: String?): CloudLibrary {
        val full = CloudLibrary(CloudAccess.ALLOWED, "Game Pass Premium", CloudTime(580, 600, resets = CloudReset.MONTHLY), games,
            recent = listOf(0, 7, 12, 3, 21, 30, 5, 18, 40, 9, 33, 26).mapIndexed { i, n -> CloudPlayed(id(n), NOW - i * i * 11 * 3_600_000L - 3_600_000L) },
            new = listOf(3, 50, 61, 14, 72, 80, 95).map(::id), leaving = listOf(9, 55, 70).map(::id), popular = listOf(12, 0, 60, 33, 51, 7, 90, 21, 104).map(::id),
            checkedAt = NOW, ahead = CloudAhead(games.size, games.size))
        fun opening(step: CloudStep, done: Int, total: Int?) = CloudLibrary(CloudAccess.ALLOWED, opening = CloudOpening(step, done, total))
        return when (name) {
            "titles" -> CloudLibrary(opening = CloudOpening(CloudStep.TITLES))
            "names" -> opening(CloudStep.NAMES, 1_250, 2_933)
            "covers" -> opening(CloudStep.COVERS, 41, 69)
            "opening" -> CloudLibrary(opening = CloudOpening(CloudStep.TITLES))
            "failed" -> CloudLibrary(failure = XboxFailure.NO_NETWORK)
            "signed_out" -> CloudLibrary(failure = XboxFailure.SIGNED_OUT)
            "offline" -> full.copy(failure = XboxFailure.NO_NETWORK)
            "checking" -> full.copy(checking = true)
            "no_plan" -> CloudLibrary(CloudAccess.NO_PLAN)
            "not_here" -> CloudLibrary(CloudAccess.NOT_IN_COUNTRY)
            "none" -> full.copy(games = games.map { it.copy(playable = false) }, recent = emptyList())
            "few" -> full.copy(games = games.mapIndexed { i, g -> g.copy(playable = i < 3) }, recent = full.recent.take(1))
            "hours_low" -> full.copy(time = CloudTime(42, 600, resets = CloudReset.MONTHLY))
            "hours_none" -> full.copy(time = CloudTime(0, 600, resets = CloudReset.MONTHLY))
            "unlimited" -> full.copy(plan = "Game Pass Ultimate", time = CloudTime(0, null, unlimited = true))
            "no_hours" -> full.copy(plan = null, time = null)
            "no_shelves" -> full.copy(recent = emptyList(), new = emptyList(), leaving = emptyList(), popular = emptyList())
            "ahead" -> full.copy(ahead = CloudAhead(61, games.size))
            "ahead_paused" -> full.copy(ahead = CloudAhead(61, games.size, CloudPause.METERED))
            else -> full
        }
    }

    override fun kept(address: String, kind: CloudPicture): File? = file(address, kind).takeIf { synchronized(drawn) { it.name in drawn } }

    override suspend fun picture(address: String, kind: CloudPicture): File? {
        if (name == "no_pictures") return null
        kept(address, kind)?.let { return it }
        if (name == "ahead") delay(700)
        return withContext(Dispatchers.IO) {
            file(address, kind).also {
                draw(it, address, kind)
                synchronized(drawn) { drawn += it.name }
            }
        }
    }

    override suspend fun details(id: String): CloudDetails? {
        delay(150)
        val n = games.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return null
        if (name == "bare") return CloudDetails(id)
        val game = games[n]
        return CloudDetails(id, description = List(4) { STORY[(n + it) % STORY.size] }.joinToString("\n\n"), summary = STORY[n % STORY.size], publisher = game.publisher,
            developer = STUDIOS[(n + 2) % STUDIOS.size], released = game.released,
            rating = listOf(CloudRating("PEGI 7", "Od sedmi let", 7, listOf("Mírné násilí")), CloudRating("PEGI 12", "Od dvanácti let", 12, listOf("Střední násilí", "Nákupy ve hře")),
                CloudRating("PEGI 16", "Od šestnácti let", 16, listOf("Silné násilí")))[n % 3],
            features = listOf("Jeden hráč", "Online kooperativní hra (4)", "Úspěchy Xbox").take(1 + n % 3), wide = "fake:$n:wide",
            screenshots = List(3 + n % 6) { "fake:$n:shot$it" },
            // Nothing plays behind these addresses
            trailers = List(n % 3) { CloudTrailer("${game.name}: ukázka ${it + 1}", "https://example.com/$n-$it.m3u8", "fake:$n:trailer$it") })
    }

    override suspend fun facts(id: String, early: (CloudFacts?) -> Unit): CloudFacts? {
        // As in life: some time after the page is there
        delay(1_500)
        val n = games.indexOfFirst { it.id == id }.takeIf { it >= 0 && name != "bare" && name != "offline" } ?: return null
        // As in life: some have no match, some only one of the three
        val found = when (n % 6) {
            4 -> null
            5 -> CloudFacts(beatMinutes = 312)
            3 -> CloudFacts(players = CloudScore(71, 24))
            else -> CloudFacts(CloudScore(70 + n * 7 % 27, 12 + n % 40), CloudScore(64 + n * 5 % 33, 180 + n * 131 % 9_000), 95 + n * 347 % 5_400)
        }
        early(found?.copy(beatMinutes = null))
        delay(1_500)
        return found
    }

    override val playedChanges = MutableStateFlow(0)
    override fun played(id: String): CloudPlayTime? {
        val i = state.value.recent.indexOfFirst { it.id == id }.takeIf { it in 0..7 && name != "bare" } ?: return null
        return CloudPlayTime((9 - i) * 5_400_000L + i * 780_000L, state.value.recent[i].at!!)
    }

    override suspend fun wait(id: String): Int? {
        delay(300)
        return when (name) { "wait_short" -> 4; "wait_long" -> 12; "offline" -> null; else -> 0 }
    }

    private var other = name == "other_game" || name == "other_unknown" || name == "other_several" || name == "same_game"
    override suspend fun running(): CloudRunning? {
        delay(300)
        if (name == "offline") return null
        return if (other) CloudRunning(if (name == "other_game") games[7] else if (name == "same_game") games[0] else null, if (name == "other_several") 2 else 1) else CloudRunning(null, 0)
    }
    override suspend fun endRunning(): Boolean {
        delay(600)
        other = false
        return true
    }

    override suspend fun picturesSize(): Long = withContext(Dispatchers.IO) { folder.listFiles().orEmpty().sumOf { it.length() } }

    override suspend fun deletePictures() = withContext(Dispatchers.IO) {
        synchronized(drawn) { drawn.clear() }
        folder.deleteRecursively()
        state.update { it.copy(ahead = CloudAhead(0, games.size)) }
    }

    private fun file(address: String, kind: CloudPicture) = File(folder, "${address.substringAfter(':').replace(':', '-')}-${kind.width}.png")

    /** Two hues of the game's own, a few shapes, and on a cover its name. */
    private fun draw(file: File, address: String, kind: CloudPicture) {
        val n = address.split(':')[1].toInt()
        val width = if (kind == CloudPicture.COVER) 320 else 960
        val height = if (kind == CloudPicture.COVER) 480 else 540
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val hue = n * 47f % 360
        // Every ninth is nearly white and every eleventh nearly black: what stands on a picture must be readable on them too
        val light = if (n % 9 == 4) .97f else if (n % 11 == 6) .12f else .8f
        val strong = if (n % 9 == 4) .12f else .7f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Color.HSVToColor(floatArrayOf(hue, strong, light)),
            Color.HSVToColor(floatArrayOf((hue + 70) % 360, strong, light * .55f)), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        val seed = java.util.Random(address.hashCode().toLong())
        repeat(6) {
            paint.color = Color.HSVToColor(60, floatArrayOf((hue + seed.nextInt(90)) % 360, strong * .8f, minOf(1f, light * 1.2f)))
            canvas.drawCircle(seed.nextInt(width).toFloat(), seed.nextInt(height).toFloat(), width * (.08f + seed.nextFloat() * .25f), paint)
        }
        if (kind == CloudPicture.COVER) {
            val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (light > .9f) Color.BLACK else Color.WHITE; textSize = 40f; typeface = Typeface.DEFAULT_BOLD }
            val name = NAMES.let { "${it[n % it.size]}${if (n >= it.size) " ${n / it.size + 1}" else ""}" }
            val block = StaticLayout.Builder.obtain(name, 0, name.length, text, width - 48).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            // Clear of the "Game info" chip, as real artwork mostly is not: the chip has its own plate
            canvas.translate(24f, height * .74f - block.height)
            block.draw(canvas)
        }
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private companion object {
        /** 2026-12-28, a fixed day: a preview looks the same tomorrow. */
        const val NOW = 1_798_480_800_000L

        val NAMES = listOf("Lucerna pod ledem", "Copper Tide", "Říční pošta", "Nightglass", "The Quiet Orchard", "Sedm mostů", "Volt Rally", "Harbour of Paper Kings", "Moss & Iron", "Echo Valley Express",
            "Poslední cukrárna", "Starling", "Hollow Crown Tactics", "Pan Vítr", "Deep Lantern: The Long Way Home", "Orbit Farm", "Cinder Road", "Zahrada stínů", "Skyline Couriers", "Ember & Oak",
            "Tichá stanice", "Blue Meridian", "Kingdom of Kites", "Marble Fox", "Northern Freight Simulator 2026", "Ink Harbor", "Drátenictví", "Solstice Runner", "Glass Dunes", "Wren", "Papírový drak",
            "Iron Petals", "Two Rivers", "Midnight Bakery", "Fathom")
        val STUDIOS = listOf("Modrá sova", "Tallow Games", "Studio Kaštan", "Nine Paper Boats", "Harbor Light Interactive", "Drobné kolo")
        val CATEGORIES = listOf("Akční a adventury", "Rolové", "Strategie", "Simulátory", "Závodění a létání", "Plošinové", "Rodina a děti", "Střílečky", "Sport", "Puzzle a minihry")
        val STORY = listOf("Město usnulo pod sněhem a jen jedna lucerna ještě svítí. Vydej se s ní ulicemi, které si pamatují víc než jejich obyvatelé.",
            "Build a small fleet, trade with the islands and find out why the tide stopped coming back.",
            "Každé ráno přijde balík bez adresy. Doruč ho dřív, než si řeka najde nové koryto.",
            "A calm game about a very loud machine. Repair it piece by piece, or let it teach you a new song.")

        fun id(n: Int) = "FAKE%08d".format(n)

        fun game(n: Int) = CloudGame(id(n), XboxTarget(XboxOffering.CLOUD, "FAKE$n"), "${NAMES[n % NAMES.size]}${if (n >= NAMES.size) " ${n / NAMES.size + 1}" else ""}", playable = n < 48,
            publisher = STUDIOS[n % STUDIOS.size], categories = listOf(CATEGORIES[n % CATEGORIES.size], CATEGORIES[(n * 3 + 1) % CATEGORIES.size]).distinct(), cover = "fake:$n:cover",
            touch = n % 4 == 0, players = if (n % 13 == 5) null else buildSet { add(CloudPlayers.SOLO); if (n % 3 == 0) add(CloudPlayers.ONLINE); if (n % 5 == 0) add(CloudPlayers.LOCAL) },
            released = if (n % 13 == 5) null else LocalDate.of(2015 + n % 12, 1 + n % 12, 1 + n % 27))
    }
}

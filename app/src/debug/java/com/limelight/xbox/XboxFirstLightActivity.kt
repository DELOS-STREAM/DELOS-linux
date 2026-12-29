package com.limelight.xbox

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.limelight.DelosStreamActivity
import com.limelight.shell.data.qrCode
import com.limelight.shell.xbox.XBOX_CONSOLE_EXTRA
import com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA
import com.limelight.shell.xbox.launchXboxStream
import com.limelight.diag.DiagLog
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Debug-build screen for the first contact with the owner's Xbox and its cloud: sign in with a code, choose a console, count its video while the
 * controller's state goes to it (a button of the controller does not press anything on this screen then); or see what the account may play from the
 * cloud and start one title, with picture and sound, in the stream activity. Not in release builds. Settings → About opens it, and the adb shell
 * (the manifest asks for the DUMP permission, which other apps do not have):
 * `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.xbox.XboxFirstLightActivity`.
 * Everything it logs is under the tag [XboxService.TAG], without tokens, codes, names, titles, ids and addresses ([XboxLog]).
 */
class XboxFirstLightActivity : Activity() {
    // The app's own: a second owner of the tokens would renew them against the first
    private val service by lazy { XboxService.get(this) }
    private val log get() = service.log
    private val http get() = service.http
    private val store get() = service.store
    private lateinit var tokens: XboxTokens
    private lateinit var column: LinearLayout
    private var consoles: List<XboxConsole> = emptyList()

    /** The work under way; what an older one still reports is ignored. */
    private var work: Thread? = null
    private var streaming = false

    /** The run that gets the controller's state, and that state; main thread. */
    private var light: XboxFirstLight? = null
    private var pad = XboxPad()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(10, 18, 12))
            isFillViewport = true
            addView(column)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = if (android.os.Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()) else null
                @Suppress("DEPRECATION")
                if (bars != null) view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                else view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        })
        show("One moment.")
        start {
            tokens = service.tokens
            if (tokens.signedIn) loadConsoles() else ui { notice() }
        }
    }

    /** Leaving the screen ends a stream; a sign-in goes on, because the player may approve it in another app on this device. */
    override fun onStop() {
        super.onStop()
        if (streaming) work?.interrupt()
    }

    override fun onDestroy() {
        work?.interrupt()
        super.onDestroy()
    }

    // ---- Work off the main thread ----

    private fun start(block: () -> Unit) {
        work?.interrupt()
        work = thread(name = "XboxFirstLight") {
            try {
                block()
            } catch (e: XboxException) {
                log.line("failed: ${e.message}")
                ui { failed(e) }
            } catch (e: Exception) {
                // A defect of this screen: its kind is enough, a message could quote an answer
                log.line("failed: ${e.javaClass.simpleName} at ${e.stackTrace.firstOrNull { it.className.startsWith("com.limelight") }}")
                ui { show("Something in this test screen broke (${e.javaClass.simpleName})."); button("Start over") { startOver() } }
            }
        }
    }

    /** Runs [block] on the main thread, unless other work has started or the screen is gone by then. */
    private fun ui(block: () -> Unit) {
        val from = Thread.currentThread()
        runOnUiThread { if (work === from && !isDestroyed) block() }
    }

    private fun startOver() {
        show("One moment.")
        start { if (tokens.signedIn) loadConsoles() else ui { notice() } }
    }

    private fun failed(e: XboxException) {
        if (e.failure == XboxFailure.CANCELLED) return
        show(e.failure.sentence)
        text("Step: ${e.step}\nHTTP: ${e.status ?: "none"}\nCode: ${e.code ?: "none"}", 16f)
        when (e.failure) {
            XboxFailure.CODE_EXPIRED -> button("Get a new code") { signIn() }
            XboxFailure.SIGNED_OUT, XboxFailure.DECLINED -> button("Sign in again") { signIn() }
            else -> {
                button("Try again") { startOver() }
                if (tokens.signedIn) button("Cloud gaming") { cloud() }
                if (tokens.signedIn) button("Sign out") { signOut() }
            }
        }
    }

    // ---- The steps ----

    private fun notice() {
        show("DELOS is unofficial: Microsoft does not support it, and you use your account at your own risk.")
        button("I understand, sign in") { signIn() }
    }

    private fun signIn() {
        show("Getting a code from Microsoft.")
        start {
            val signIn = XboxSignIn(http, SystemXboxClock, log)
            val code = signIn.start()
            ui { showCode(code) }
            tokens.signIn(signIn.await(code))
            loadConsoles()
        }
    }

    private fun showCode(code: XboxDeviceCode) {
        show("Scan this with your phone and sign in to your Microsoft account.")
        // The code is a key to the account: not in screenshots or recordings
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val matrix = qrCode(code.qr)
        val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        val side = minOf(dp(280), resources.displayMetrics.widthPixels * 2 / 3, resources.displayMetrics.heightPixels * 2 / 3)
        column.addView(ImageView(this).apply {
            setImageDrawable(BitmapDrawable(resources, bitmap).apply { isFilterBitmap = false })
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "QR code of the sign-in page"
        }, LinearLayout.LayoutParams(side, side).apply { topMargin = dp(16) })
        text("Or open ${code.page} and enter this code:", 18f)
        text(code.userCode, 40f, bold = true)
        text("This screen goes on by itself when you are done.", 16f)
    }

    private fun loadConsoles() {
        ui { show("Looking for your consoles.") }
        val found = XboxFirstLight(http, tokens, store, NativeXboxTransport.FACTORY, SystemXboxClock, log, { UUID.randomUUID().toString() }).consoles()
        ui { consoles = found; showConsoles() }
    }

    private fun showConsoles() {
        streaming = false
        show(if (consoles.isEmpty()) "No console found. Turn it on and allow remote features in its settings." else "Turn the console on, then tap it.")
        for (console in consoles) button("${console.name}\n${power(console.power)}") { run(console, XboxTest.WITH_INPUT) }
        button(qualityLabel()) { quality(::showConsoles) }
        for (console in consoles) button("Probe \"Play from the console\": ${console.name}") { probePage(console) }
        button("Cloud gaming") { cloud() }
        button("Look again") { startOver() }
        button("Sign out") { signOut() }
    }

    private fun qualityLabel() = "Picture quality asked for (now: ${XboxQuality.trial ?: "normal"})"

    /** For this run of the app, and for every stream: the console test here, the console from the start screen, and the cloud. */
    private fun quality(back: () -> Unit) {
        show("Which picture quality should be asked for?")
        text("Holds until DELOS is closed, for every XBOX stream, also one started outside this screen. 30 Mbit are then asked for, so only the quality sets the limit. " +
            "Compare the same busy scene for a minute each; the line \"Mbit/s\" of the report tells the difference.", 16f)
        button("Normal: what the settings say") { XboxQuality.trial = null; back() }
        for ((tier, _) in XboxQuality.TIERS) button(tier) { XboxQuality.trial = tier; back() }
        button("Back") { back() }
    }

    private fun power(state: String) = when (state) {
        "On" -> "On"
        "Off" -> "Off: turn it on first"
        "ConnectedStandby" -> "Asleep: turn it on first"
        else -> "State: $state"
    }

    private fun signOut() {
        show("One moment.")
        start { tokens.signOut(); ui { notice() } }
    }

    private fun run(console: XboxConsole, test: XboxTest) {
        show(XboxStage.STARTING.sentence)
        streaming = true
        val light = XboxFirstLight(http, tokens, store, NativeXboxTransport.FACTORY, SystemXboxClock, log) { UUID.randomUUID().toString() }
        this.light = light.takeIf { test.withInput }
        pad = XboxPad()
        start {
            var numbers: TextView? = null
            val progress = object : XboxRun.Listener {
                override fun stage(stage: XboxStage) = ui {
                    val sentence = show(stage.sentence)
                    numbers = text("", 24f, bold = true)
                    if (stage != XboxStage.ENDING) button("Stop") { sentence.text = XboxStage.ENDING.sentence; work?.interrupt() }
                }

                override fun second(second: XboxSecond) = ui {
                    numbers?.text = "${test.seconds - second.number} s left\n${second.picture ?: "No picture yet"}\n" +
                        "${second.frames} pictures per second\n${XboxReport.rounded(second.megabits)} Mbit per second\n${second.packetsLostTotal} packets lost\n${second.input.reports} controller changes sent"
                }
            }
            val report = light.run(console, test, Locale.getDefault().toLanguageTag(), TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000, progress)
            ui { showReport(console, test, report) }
        }
    }

    private fun showReport(console: XboxConsole, shown: XboxTest, report: XboxReport) {
        streaming = false
        light = null
        show(report.verdict())
        if (report.seconds.isNotEmpty()) text(if (report.outlivedAMinute) "The session outlived a minute." else "The session did not outlive a minute.", 20f, bold = true)
        text(report.lines().drop(1).joinToString("\n\n"), 15f).gravity = Gravity.START
        for (test in XboxTest.entries) button(if (test == shown) "${test.label}: again" else test.label) { run(console, test) }
        button("Back to the consoles") { startOver() }
    }

    // ---- "Play from the console": what the console allows (decisions 55 to 57). Every request is one press, and nothing is repeated ----

    private var installed: List<XboxConsoleProbe.Installed>? = null
    /** The answer to the same question without a console. */
    private var anywhere: List<XboxConsoleProbe.Installed>? = null
    private var installedOn: String? = null
    /** What each press brought, for the owner to read; the log has the codes alone. */
    private var probed = emptyList<String>()

    private fun probe() = XboxConsoleProbe(http, tokens, log) { UUID.randomUUID().toString() }
    private fun library() = service.library.state.value.games

    private fun probePage(console: XboxConsole, note: String? = null) {
        if (installedOn != console.id) { installed = null; anywhere = null; probed = emptyList(); installedOn = console.id }
        show(note ?: "What can DELOS do on ${console.name}?")
        text("Nothing happens by itself: every button sends one question or one command. State when last looked: ${power(console.power)}", 16f)
        probed.forEach { text(it, 16f) }
        button("1. What is installed?") { readInstalled(console, console.id) }
        button("1b. The same question without naming the console") { readInstalled(console, null) }
        installed?.let { button("The names of all entries") { namesPage(console, it) } }
        anywhere?.let { button("The names of all entries of 1b") { namesPage(console, it) } }
        if (installed != null || anywhere != null) {
            val list = (installed.orEmpty() + anywhere.orEmpty()).filter { it.product != null }.distinctBy { it.product }
            val there = list.mapTo(HashSet()) { it.product!! }
            val known = library().mapTo(HashSet()) { it.id }
            button("2. Start something that is installed") {
                probeList(console, "Start what on the console?", list.sortedWith(compareByDescending<XboxConsoleProbe.Installed> { it.product in known }.thenByDescending { it.bytes }).map { it.product!! to it.name }, installed = true)
            }
            button("3. Open a Game Pass game that is NOT in the list") {
                probeList(console, "Which game that is not on the console?", library().filter { it.playable && it.id !in there }.sortedBy { it.name.lowercase() }.map { it.id to it.name }, installed = false)
            }
        }
        button("Any game of our library, by its name") {
            probeList(console, "Which game? It may be installed or not.", library().sortedBy { it.name.lowercase() }.map { it.id to it.name }, installed = null)
        }
        button("4. Open the console's stream, to see where it stands") { launchXboxStream(this, console.id, console.name, null) }
        button("Back to the consoles") { startOver() }
    }

    private fun readInstalled(console: XboxConsole, id: String?) {
        show("Asking the console.")
        start {
            val from = System.nanoTime()
            val catalogue = library().mapTo(HashSet()) { it.id }
            val found = probe().installed(id, catalogue)
            val took = (System.nanoTime() - from) / 1_000_000
            ui {
                if (id == null) anywhere = found else installed = found
                probed = probed + "${if (id == null) "1b, without the console" else "1, on the console"}, answered in $took ms:" + XboxConsoleProbe.counts(found, catalogue)
                probePage(console, "That is the answer.")
            }
        }
    }

    private fun namesPage(console: XboxConsole, list: List<XboxConsoleProbe.Installed>) {
        val known = library().mapTo(HashSet()) { it.id }
        show("All ${list.size} entries (+ is in our library)")
        text(list.sortedByDescending { it.bytes }.joinToString("\n") { "${if (it.product in known) "+" else "–"} ${it.name.ifEmpty { "(no name)" }}: ${it.facts}" }, 16f).gravity = Gravity.START
        button("Back") { probePage(console) }
    }

    private fun probeList(console: XboxConsole, heading: String, games: List<Pair<String, String>>, installed: Boolean?, part: String = "") {
        show(if (games.isEmpty()) "There is none to choose from. Open the library once in DELOS, then look again." else heading)
        val field = EditText(this).apply {
            setTextColor(Color.WHITE)
            isSingleLine = true
            setText(part)
        }
        column.addView(field, LinearLayout.LayoutParams(minOf(dp(480), resources.displayMetrics.widthPixels - dp(48)), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        button("Show only names with this") { probeList(console, heading, games, installed, field.text.toString().trim()) }
        val found = games.filter { it.second.contains(part, ignoreCase = true) }
        for ((product, name) in found.take(MOST_ROWS)) button(name.ifEmpty { "(no name)" }) { openPage(console, product, name, installed) }
        if (found.size > MOST_ROWS) text("${found.size - MOST_ROWS} more: write a part of the name.", 16f)
        button("Back") { probePage(console) }
    }

    private fun kind(installed: Boolean?) = when (installed) { true -> "installed"; false -> "not listed"; null -> "any library" }

    /** The last look before the command: a second press sends it. */
    private fun openPage(console: XboxConsole, product: String, name: String, installed: Boolean?) {
        show(name)
        text(when (installed) {
            true -> "This starts it on ${console.name}, now. A game that runs there may be closed."
            false -> "This game is not in the console's list. The same command is sent: the console may open its Store page, ask to install it, or refuse. Watch its picture."
            null -> "If it is on ${console.name}, it may start now and close a game that runs there; if not, the console may open its Store page. Watch its picture."
        }, 18f)
        button(if (installed == true) "Start it on the console" else "Send it to the console") {
            show("Sending it.")
            start {
                val operation = try {
                    probe().open(console.id, product)
                } catch (e: XboxException) {
                    if (e.failure == XboxFailure.CANCELLED) throw e
                    log.line("probe: ${kind(installed)} game refused")
                    ui { probed = probed + "$name: refused, ${e.message}"; probePage(console, "The console refused.") }
                    return@start
                }
                log.line("probe: ${kind(installed)} game sent")
                ui { probed = probed + "$name: the service took the command"; sentPage(console, name, operation) }
            }
        }
        button("Back") { probePage(console) }
    }

    private fun sentPage(console: XboxConsole, name: String, operation: String?, answers: List<String> = emptyList()) {
        show("Sent: $name. What does the console show?")
        answers.forEach { text(it, 16f) }
        if (operation != null) button("Ask how it went") {
            show("Asking.")
            start {
                val now = probe().status(console.id, operation).ifEmpty { listOf("The service says nothing of it.") }
                ui { probed = probed + now.map { "$name: $it" }; sentPage(console, name, operation, answers + now) }
            }
        } else text("The answer named no operation to ask about.", 16f)
        for (seen in listOf("The game started", "Its Store page opened", "It asked to install", "Nothing happened", "Something else")) button("I saw: $seen") {
            log.line("probe: seen on the console: $seen")
            probed = probed + "$name, seen: $seen"
            probePage(console, "Noted.")
        }
        button("Back") { probePage(console) }
    }

    // ---- Cloud gaming, first light: nothing here starts a title but the button that says so ----

    private var logins: List<XboxCloudLogin> = emptyList()
    private var titles: List<XboxTitle> = emptyList()
    private var recent: List<XboxTitle> = emptyList()
    private var names: Map<String, String> = emptyMap()

    private fun newCloud() = XboxCloud(http, tokens, store, SystemXboxClock, log)
    private val market get() = logins.firstNotNullOfOrNull { it.grant?.market } ?: "US"

    private fun cloud() {
        streaming = false
        show("Asking the cloud what your account may do.")
        start {
            val cloud = newCloud()
            cloud.endLeft()
            val found = cloud.logins()
            ui { logins = found; cloudPage() }
        }
    }

    private fun cloudPage() {
        val allowed = logins.filter { it.grant != null }
        show(if (allowed.isEmpty()) "The cloud lets this account in nowhere." else "Cloud gaming")
        for (login in logins) {
            text(if (login.offering == XboxOffering.CLOUD) "Game Pass and own games" else "Free games with advertisements", 20f, bold = true)
            val grant = login.grant
            text(login.meaning + if (grant == null) "\nHTTP ${login.refusal?.status ?: "none"}, code ${login.refusal?.code ?: "none"}"
                else "\nCountry: ${grant.market ?: "not stated"}\nRegions: ${grant.regions.joinToString(", ") { it.name + if (it.default) " (default)" else "" }}\n" +
                    "A region may be chosen: ${XboxTitle.yes(grant.mayChooseRegion)}", 16f)
        }
        if (allowed.isNotEmpty()) {
            button("1. Load the titles") { loadTitles() }
            button("2. Measure the way to the regions") { measure() }
            button("3. Choose the region (now: ${service.store.server ?: "the service's default"})") { regions() }
        }
        if (allowed.isNotEmpty()) button("4. The play time that is left") { playTime() }
        if (allowed.isNotEmpty()) button("5. ${qualityLabel()}") { quality(::cloudPage) }
        if (XboxCloud.lastRun.isNotEmpty()) button("The last cloud stream") { report("The last cloud stream", XboxCloud.lastRun) { cloudPage() } }
        button("Ask again") { cloud() }
        button("Back to the consoles") { startOver() }
    }

    private fun report(title: String, lines: List<String>, back: () -> Unit) {
        show(title)
        button("Back") { back() }
        text(lines.joinToString("\n\n"), 15f).gravity = Gravity.START
    }

    private fun playTime() {
        show("Asking for the play time.")
        start {
            val lines = XboxPlayTimeProbe(XboxPlayTime(tokens, log), log).lines(market)
            ui { report("The play time that is left", lines) { cloudPage() } }
        }
    }

    /** The regions of both logins, each name once. */
    private fun allRegions() = logins.mapNotNull { it.grant }.flatMap { it.regions }.distinctBy { it.name }

    private fun measure() {
        show("Measuring the way to every region. This takes up to a minute.")
        start {
            val found = XboxRegionProbe.all(allRegions())
            // Past XboxLog, which takes a long name for a token: the names are the service's, and only this says them
            for (result in found) DiagLog.i("XBOX", "region ${result.region.name} test server: ${result.region.testHost ?: "none"}")
            found.forEach { log.line("region $it") }
            ui { report("The regions, the nearest first", found.map { "$it\n${it.region.testHost.orEmpty()}" }) { cloudPage() } }
        }
    }

    /** The setting of the XBOX settings. */
    private fun regions() {
        show("Where should the games run?")
        text("The same choice as in the XBOX settings. If the region refuses, the service's default plays. The last cloud stream tells which one it was.", 16f)
        button("The service's default") { service.servers.choose(null); cloudPage() }
        for (region in allRegions().sortedBy { it.name }) button(region.name + if (region.default) " (default)" else "") { service.servers.choose(region.name); cloudPage() }
        button("Back") { cloudPage() }
    }

    private fun loadTitles() {
        show("Loading the titles. This can take a minute.")
        start {
            val cloud = newCloud()
            val offers = logins.filter { it.grant != null }.map { it.offering }
            // One list that fails does not take the other away
            val lines = ArrayList<String>()
            fun <T> tried(what: String, call: () -> List<T>): List<T> = try { call() } catch (e: XboxException) {
                if (e.failure == XboxFailure.CANCELLED) throw e
                lines += "$what: failed, ${e.message}"
                emptyList()
            }
            val all = offers.flatMap { offer ->
                tried("${offer.id} titles") { cloud.titles(offer) }.also { found -> lines += "${offer.id}, all titles"; lines += XboxTitleCounts(found).lines() }
            }
            val last = offers.flatMap { offer ->
                tried("${offer.id} recently played") { cloud.recent(offer) }.also { found -> lines += "${offer.id}, recently played"; lines += XboxTitleCounts(found).lines() }
            }
            ui { titles = all; recent = last; titlesPage(lines) }
        }
    }

    private fun titlesPage(lines: List<String>) {
        show("${titles.size} titles, ${recent.size} played recently")
        if (recent.isNotEmpty()) button("Recently played") { named(recent) { list("Recently played", recent) { titlesPage(lines) } } }
        // Only what the account may play: the names of the whole catalogue take minutes
        val mine = titles.filter { it.playable }
        if (mine.isNotEmpty()) {
            button("Games you can play (${mine.size})") { named(mine) { list("Games you can play", mine.sortedBy { name(it).lowercase() }) { titlesPage(lines) } } }
            button("Find a game you can play") { named(mine) { search(mine) { titlesPage(lines) } } }
        }
        button("Back") { cloudPage() }
        text(lines.joinToString("\n\n"), 15f).gravity = Gravity.START
    }

    /** Gets the names of [wanted] that are not known yet, then goes on. */
    private fun named(wanted: List<XboxTitle>, then: () -> Unit) {
        val missing = wanted.filter { it.productId !in names }
        if (missing.isEmpty()) return then()
        show("Getting the names.")
        start {
            val found = newCloud().names(missing, market, Locale.getDefault().toLanguageTag()) { done, of -> ui { show("Getting the names: $done of $of.") } }
            // One without a name is not asked for again
            ui { names = names + missing.associate { it.productId to "" } + found; then() }
        }
    }

    private fun name(title: XboxTitle) = names[title.productId]?.ifEmpty { null } ?: title.id

    private fun list(heading: String, found: List<XboxTitle>, back: () -> Unit) {
        show(heading)
        for (title in found.take(MOST_ROWS)) button("${name(title)}${if (title.offering == XboxOffering.CLOUD_FREE) " (free, advertisements)" else ""}") { titlePage(title) { list(heading, found, back) } }
        if (found.size > MOST_ROWS) text("${found.size - MOST_ROWS} more: write more of the name.", 16f)
        button("Back") { back() }
    }

    private fun search(among: List<XboxTitle>, back: () -> Unit) {
        show("Write a part of the name.")
        val field = EditText(this).apply {
            setTextColor(Color.WHITE)
            isSingleLine = true
        }
        column.addView(field, LinearLayout.LayoutParams(minOf(dp(480), resources.displayMetrics.widthPixels - dp(48)), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        field.requestFocus()
        button("Find") {
            val part = field.text.toString().trim()
            list("Found for \"$part\"", among.filter { part.isNotEmpty() && name(it).contains(part, ignoreCase = true) }) { search(among, back) }
        }
        button("Back") { back() }
    }

    private fun titlePage(title: XboxTitle, back: () -> Unit) {
        show(name(title))
        text(title.rights().replace(", ", "\n"), 18f)
        text("Do you own this game yourself (bought it)? The answer is logged as yes or no beside the lines above, without the name.", 16f)
        for (own in listOf(true, false)) button(if (own) "Yes, I bought it" else "No, it is only in Game Pass") {
            log.line("entitlement check: bought ${XboxTitle.yes(own)}; ${title.rights()}")
            text("Noted.", 18f, bold = true)
        }
        button("Start it from the cloud") { ready(title, back) }
        button("Back") { back() }
    }

    /** What the start would mean: the wait, and what else plays. Starts nothing. */
    private fun ready(title: XboxTitle, back: () -> Unit) {
        show("Asking about the queue.")
        start {
            val cloud = newCloud()
            val others = cloud.active(title.offering)
            val wait = cloud.wait(title)
            ui {
                show(name(title))
                text("Expected wait: ${wait?.let { "${(it + 59) / 60} min" } ?: "not stated"}. It uses the hours of your account.", 18f)
                if (others.isNotEmpty()) {
                    text("${others.size} cloud game already runs on this account, maybe on another device. Starting ends it, and what was not saved there is lost.", 20f, bold = true)
                    button("End it and start") { endAndStart(title, others) }
                } else button("Start now") { play(title) }
                button("Back") { titlePage(title, back) }
            }
        }
    }

    private fun endAndStart(title: XboxTitle, others: List<String>) {
        show("Ending the other game.")
        start {
            val over = newCloud().end(title.offering, others)
            ui { if (over) play(title) else { show("The other game could not be ended."); button("Back") { cloudPage() } } }
        }
    }

    private fun play(title: XboxTitle) {
        cloudPage()
        startActivity(Intent(this, DelosStreamActivity::class.java).putExtra(XBOX_CONSOLE_EXTRA, XboxTarget(title.offering, title.id).text).putExtra(XBOX_PRODUCT_EXTRA, title.productId)
            .putExtra(DelosStreamActivity.EXTRA_PC_NAME, "Cloud gaming").putExtra(DelosStreamActivity.EXTRA_APP_NAME, "XBOX"))
    }

    // ---- The controller, for a run with input ----

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val button = BUTTONS[event.keyCode]
        if (light == null || button == null || !event.isFromSource(InputDevice.SOURCE_GAMEPAD) && !event.isFromSource(InputDevice.SOURCE_DPAD)) return super.dispatchKeyEvent(event)
        change(pad.copy(buttons = if (event.action == KeyEvent.ACTION_DOWN) pad.buttons or button else pad.buttons and button.inv()))
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (light == null || !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return super.dispatchGenericMotionEvent(event)
        fun stick(axis: Int, sign: Int = 1) = (event.getAxisValue(axis) * sign * 32767).toInt().coerceIn(-32767, 32767)
        fun trigger(vararg axes: Int) = (axes.maxOf(event::getAxisValue) * 65535).toInt().coerceIn(0, 65535)
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val hat = (if (hatX < -.5f) XboxButton.LEFT else 0) or (if (hatX > .5f) XboxButton.RIGHT else 0) or
            (if (hatY < -.5f) XboxButton.UP else 0) or (if (hatY > .5f) XboxButton.DOWN else 0)
        change(XboxPad(pad.buttons and HAT.inv() or hat, trigger(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE), trigger(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS),
            stick(MotionEvent.AXIS_X), stick(MotionEvent.AXIS_Y, -1), stick(MotionEvent.AXIS_Z), stick(MotionEvent.AXIS_RZ, -1)))
        return true
    }

    private fun change(next: XboxPad) {
        if (next == pad) return
        pad = next
        light?.controller(next)
    }

    // ---- Views ----

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** Clears the screen and says [sentence]. */
    private fun show(sentence: String): TextView {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        column.removeAllViews()
        text("DELOS · XBOX test", 14f)
        return text(sentence, 26f, bold = true)
    }

    private fun text(value: String, size: Float, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        column.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
    }

    private fun button(label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            textSize = 20f
            isAllCaps = false
            minHeight = dp(72)
            setOnClickListener { action() }
        }
        val width = minOf(dp(480), resources.displayMetrics.widthPixels - dp(48))
        column.addView(button, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        // The first button is the next step: a controller or a remote starts there
        if (column.focusedChild == null) button.requestFocus()
    }

    private companion object {
        /** Rows of a list of titles. */
        const val MOST_ROWS = 100
        const val HAT = XboxButton.UP or XboxButton.DOWN or XboxButton.LEFT or XboxButton.RIGHT
        val BUTTONS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to XboxButton.A, KeyEvent.KEYCODE_BUTTON_B to XboxButton.B, KeyEvent.KEYCODE_BUTTON_X to XboxButton.X,
            KeyEvent.KEYCODE_BUTTON_Y to XboxButton.Y, KeyEvent.KEYCODE_BUTTON_L1 to XboxButton.LB, KeyEvent.KEYCODE_BUTTON_R1 to XboxButton.RB,
            KeyEvent.KEYCODE_BUTTON_THUMBL to XboxButton.LS, KeyEvent.KEYCODE_BUTTON_THUMBR to XboxButton.RS, KeyEvent.KEYCODE_BUTTON_START to XboxButton.MENU,
            KeyEvent.KEYCODE_BUTTON_SELECT to XboxButton.VIEW, KeyEvent.KEYCODE_BUTTON_MODE to XboxButton.XBOX, KeyEvent.KEYCODE_DPAD_UP to XboxButton.UP,
            KeyEvent.KEYCODE_DPAD_DOWN to XboxButton.DOWN, KeyEvent.KEYCODE_DPAD_LEFT to XboxButton.LEFT, KeyEvent.KEYCODE_DPAD_RIGHT to XboxButton.RIGHT)
    }
}

package com.limelight.xbox

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.limelight.shell.data.qrCode
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Debug-build screen for the first contact with the owner's Xbox: sign in with a code, choose a console, count its video for a minute.
 * No picture, sound or input. Not in release builds, and nothing in the app opens it; only the adb shell may (the manifest asks for the
 * DUMP permission, which apps do not have):
 * `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.xbox.XboxFirstLightActivity`.
 * Everything it logs is under the tag [TAG], without tokens, codes, names, ids and addresses ([XboxLog]).
 */
class XboxFirstLightActivity : Activity() {
    private val log = XboxLog { Log.i(TAG, it) }
    private val http = OkXboxHttp()
    private lateinit var store: XboxTokenStore
    private lateinit var tokens: XboxTokens
    private lateinit var column: LinearLayout
    private var consoles: List<XboxConsole> = emptyList()

    /** The work under way; what an older one still reports is ignored. */
    private var work: Thread? = null
    private var streaming = false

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
        store = XboxTokenStore(this, log)
        show("One moment.")
        start {
            tokens = XboxTokens(http, SystemXboxClock, store, log)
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
        for (console in consoles) button("${console.name}\n${power(console.power)}") { run(console, XboxTest.STANDARD) }
        button("Look again") { startOver() }
        button("Sign out") { signOut() }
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
        start {
            var numbers: TextView? = null
            val progress = object : XboxFirstLight.Progress {
                override fun stage(stage: XboxStage) = ui {
                    val sentence = show(stage.sentence)
                    numbers = text("", 24f, bold = true)
                    if (stage != XboxStage.ENDING) button("Stop") { sentence.text = XboxStage.ENDING.sentence; work?.interrupt() }
                }

                override fun second(second: XboxSecond) = ui {
                    numbers?.text = "${XboxFirstLight.COUNT_SECONDS - second.number} s left\n${second.picture ?: "No picture yet"}\n" +
                        "${second.frames} pictures per second\n${XboxReport.rounded(second.megabits)} Mbit per second\n${second.packetsLostTotal} packets lost"
                }
            }
            val report = XboxFirstLight(http, tokens, store, NativeXboxTransport.FACTORY, SystemXboxClock, log, { UUID.randomUUID().toString() })
                .run(console, test, Locale.getDefault().toLanguageTag(), TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000, progress)
            ui { showReport(console, report) }
        }
    }

    private fun showReport(console: XboxConsole, report: XboxReport) {
        streaming = false
        show(report.verdict())
        text(report.lines().drop(1).joinToString("\n\n"), 15f).gravity = Gravity.START
        for (test in XboxTest.entries) button(if (test == report.test) "${test.label}: again" else test.label) { run(console, test) }
        button("Back to the consoles") { startOver() }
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
        const val TAG = "XboxFirstLight"
    }
}

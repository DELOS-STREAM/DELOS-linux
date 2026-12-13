// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.TrackpadCursor
import com.limelight.desktop.input.TrackpadPointer
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.desktop.streaming.NativeStream
import com.limelight.diag.DiagLog
import com.limelight.ps.PsOAuth
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.SteamClient
import com.limelight.shell.ps.PsDesktopSignIn
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.event.EventType
import javafx.scene.Scene
import javafx.scene.image.Image
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCombination
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.Pane
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.scene.shape.Polygon
import javafx.scene.web.WebView
import javafx.stage.Stage
import javafx.util.Duration
import java.awt.Rectangle
import java.io.File
import java.net.CookieHandler
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javafx.scene.input.KeyEvent as FxKeyEvent

/**
 * Sony's PSN sign-in in a window of DELOS ([PsDesktopSignIn], Android's PsSignInActivity): a JavaFX web view shows the page, the
 * redirect with the code (PsOAuth.REDIRECT) is caught as soon as the page's address becomes it, and the window closes. The browser
 * way could not finish under Steam's Game Mode: Steam's overlay browser ends on Sony's blank redirect page and has no address to copy.
 *
 * The page's cookies live in memory for one sign-in and its web storage in a fresh folder under DELOS's cache that is deleted when
 * the window closes, as Android clears the WebView's cookies for every sign-in. Sony's page has no passkey here (the web view has no
 * WebAuthn): its "Can't sign in with passkey" offers the e-mail and QR code ways, and a password works as always.
 *
 * In gamescope (Game Mode) the window is full screen and the DELOS window turns fully transparent meanwhile ([X11Opacity]), so
 * gamescope shows and focuses the sign-in only. A pad works the page ([padAction]): the D-pad moves between its fields and buttons,
 * A presses, B goes back in the page and then closes it, Y opens Steam's on-screen keyboard under Steam; the Steam Deck's trackpads
 * move DELOS's pointer over the page ([trackpad]). Without GTK 3 (or any display JavaFX can use) or ALSA's library ([toolkit]) the
 * window cannot open: the shell then signs in through the browser and the clipboard.
 */
internal object LinuxPsSignIn {
    /** What a pad's key does on Sony's page. */
    enum class PadAction { NEXT, PREVIOUS, LEFT, RIGHT, PRESS, BACK, KEYBOARD }

    /** The action of a pad's [keyCode] on the page; null for a key the page has no use for (it reaches nothing else either). */
    fun padAction(keyCode: Int): PadAction? = when (keyCode) {
        ShellKeys.KEYCODE_DPAD_DOWN -> PadAction.NEXT
        ShellKeys.KEYCODE_DPAD_UP -> PadAction.PREVIOUS
        ShellKeys.KEYCODE_DPAD_LEFT -> PadAction.LEFT
        ShellKeys.KEYCODE_DPAD_RIGHT -> PadAction.RIGHT
        ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_DPAD_CENTER -> PadAction.PRESS
        ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_BACK -> PadAction.BACK
        ShellKeys.KEYCODE_BUTTON_Y -> PadAction.KEYBOARD
        else -> null
    }

    /** Whether a held key repeats its action: moving does, pressing, going back and the keyboard act once per press. */
    fun repeats(action: PadAction): Boolean = action in setOf(PadAction.NEXT, PadAction.PREVIOUS, PadAction.LEFT, PadAction.RIGHT)

    /** The sign-in window on screen, null when none is. Set and cleared on JavaFX's thread, read by the pads' thread. */
    @Volatile private var page: Page? = null

    /** Whether the sign-in window shows: the pads work its page, not the shell behind it. Any thread. */
    val showing: Boolean get() = page != null

    /**
     * Makes [window] (the DELOS window) the sign-in's owner; [fullscreen] says whether DELOS is full screen now; [context] gives the
     * loading screen its title. UI thread.
     */
    fun install(window: java.awt.Window, context: com.limelight.shell.platform.Context, fullscreen: () -> Boolean) {
        PsDesktopSignIn.open = { url, result ->
            val request = Request(window, window.bounds, NativeHdrPresentation.gamescope || fullscreen(), url,
                context.getString(com.limelight.R.string.ps_sign_in_title), result)
            // JavaFX starts once, off the window's thread (its first start takes a moment)
            Thread({
                toolkit.onSuccess { Platform.runLater { show(request) } }.onFailure { result(Result.failure(it)) }
            }, "DELOS PSN sign-in").apply { isDaemon = true }.start()
        }
    }

    /** The DELOS window is going: no sign-in window outlives it. UI thread. */
    fun uninstall() {
        PsDesktopSignIn.open = null
        if (page != null) Platform.runLater { page?.finish(null) }
    }

    /** A pad's [event] while the sign-in shows: true when the window took it (every key does then). Any thread. */
    fun padKey(event: KeyEvent): Boolean {
        if (page == null) return false
        val action = padAction(event.keyCode) ?: return true
        if (event.action != KeyEvent.ACTION_DOWN || (event.repeatCount > 0 && !repeats(action))) return true
        Platform.runLater { page?.act(action) }
        return true
    }

    /**
     * The trackpads' pointer events ([TrackpadPointer], in the DELOS scene of [width] x [height] pixels) while the sign-in shows: on
     * Sony's page, never the shell behind it. True when the window took them. Window thread.
     */
    fun trackpad(events: List<TrackpadPointer.SceneEvent>, width: Float, height: Float): Boolean {
        if (page == null) return false
        if (events.isNotEmpty()) Platform.runLater { page?.pointer(events, width, height) }
        return true
    }

    private class Request(
        val owner: java.awt.Window, val bounds: Rectangle, val fullscreen: Boolean, val url: String, val title: String,
        val result: (Result<String?>) -> Unit,
    )

    /**
     * JavaFX's start, once: it fails where GTK 3 or a display it can use is missing, and where JavaFX Media cannot load (its
     * libjfxmedia needs ALSA's libasound.so.2): WebKit asks it what media it plays while a page loads and crashes the whole process
     * when it cannot answer, so without it no page opens.
     */
    private val toolkit: Result<Unit> by lazy {
        runCatching {
            // The page's cookies are the sign-in's own (Page), never a cookie store for DELOS's other HTTP connections
            System.setProperty("com.sun.webkit.setDefaultCookieHandler", "false")
            // Prism draws in software: OpenGL beside the DELOS window's and the HDR window's on gamescope's Xwayland lost its
            // renderer on the Steam Deck (no pipeline when a click picked the page, DELOS-linux#37); one page needs no GPU
            System.setProperty("prism.order", "sw")
            val started = CountDownLatch(1)
            Platform.startup { started.countDown() }
            check(started.await(TOOLKIT_WAIT_S, TimeUnit.SECONDS)) { "JavaFX did not start" } // l10n-ignore
            // The toolkit stays for the next sign-in when the window closes
            Platform.setImplicitExit(false)
            check(com.sun.media.jfxmedia.MediaManager.getSupportedContentTypes().isNotEmpty()) { "JavaFX Media plays nothing" } // l10n-ignore
        }.onFailure { DiagLog.w(TAG, "The PSN sign-in window cannot open: ${it.javaClass.simpleName}: ${it.message}") } // l10n-ignore
    }

    /** Shows Sony's page for [request] (JavaFX's thread); a second request while it shows brings the window to the front. */
    private fun show(request: Request) {
        page?.let {
            it.stage.toFront()
            request.result(Result.success(null))
            return
        }
        runCatching { Page(request) }
            .onSuccess { page = it }
            .onFailure {
                CookieHandler.setDefault(null)
                DiagLog.w(TAG, "The PSN sign-in window did not open: ${it.javaClass.simpleName}: ${it.message}") // l10n-ignore
                request.result(Result.failure(it))
            }
    }

    /** One sign-in's window. Created, used and finished on JavaFX's thread. */
    private class Page(private val request: Request) {
        private val storage: File = freshStorage()
        private val view = WebView().apply { isVisible = false }
        private val engine = view.engine
        val stage = Stage()
        private var veiled = false
        // DELOS's look until Sony's page has drawn (PlayStation colours, the heading and Controls.kt's Spinner), never a white page
        private val colors = com.limelight.shell.ps.playStationColors()
        private val loading = loadingScreen(request.title, colors, request.bounds.width / STAGE_WIDTH)
        // DELOS's trackpad pointer (TrackpadCursor's arrow) over the page; it hides after the same pause
        private val arrow = Polygon(0.0, 0.0, 0.0, 17.0, 4.5, 13.0, 7.5, 19.5, 10.5, 18.2, 7.6, 11.8, 13.0, 11.8).apply {
            fill = Color.WHITE
            stroke = Color.BLACK
            strokeWidth = 1.2
            isManaged = false
            isVisible = false
        }
        private val arrowHide = PauseTransition(Duration.millis(TrackpadCursor.HIDE_MS.toDouble())).apply { setOnFinished { arrow.isVisible = false } }

        init {
            // A cookie store of this sign-in alone, as Android empties the WebView's cookies before every sign-in
            CookieHandler.setDefault(com.sun.webkit.network.CookieManager())
            view.isContextMenuEnabled = false
            engine.userDataDirectory = storage
            // A link that asks for a new window opens in this one (Android's WebView without multiple windows)
            engine.setCreatePopupHandler { engine }
            // Caught as the page moves there; finished once the address change is through. The page shows once it has loaded
            engine.loadWorker.stateProperty().addListener { _, _, state ->
                if (state == javafx.concurrent.Worker.State.SUCCEEDED && !view.isVisible && page === this) {
                    view.isVisible = true
                    loading.isVisible = false
                }
            }
            engine.locationProperty().addListener { _, _, location ->
                PsOAuth.codeFrom(location.orEmpty())?.let { code -> Platform.runLater { finish(code) } }
            }
            view.addEventFilter(FxKeyEvent.KEY_PRESSED) { key ->
                if (key.code == KeyCode.ESCAPE) {
                    key.consume()
                    act(PadAction.BACK)
                }
            }
            // A tap, a click or the trackpads' click into a field: the on-screen keyboard comes up by itself
            view.addEventFilter(MouseEvent.MOUSE_RELEASED) { Platform.runLater { if (textFieldFocused()) openKeyboard() } }
            stage.title = "DELOS" // l10n-ignore
            LinuxPsSignIn::class.java.getResourceAsStream("/delos-icon.png")?.use { stage.icons += Image(it) }
            val pointerLayer = Pane(arrow).apply { isMouseTransparent = true }
            val background = fx(colors.bg)
            view.pageFill = background
            stage.scene = Scene(StackPane(loading, view, pointerLayer), request.bounds.width.toDouble(), request.bounds.height.toDouble(), background)
            stage.x = request.bounds.x.toDouble()
            stage.y = request.bounds.y.toDouble()
            if (request.fullscreen) {
                stage.fullScreenExitHint = ""
                stage.fullScreenExitKeyCombination = KeyCombination.NO_MATCH
                stage.isFullScreen = true
            }
            stage.setOnCloseRequest { finish(null) }
            engine.load(request.url)
            stage.show()
            // gamescope shows the newest window of the app; the DELOS window, fully transparent, never competes with it
            veiled = NativeHdrPresentation.gamescope && X11Opacity.set(request.owner, transparent = true)
            DiagLog.i(TAG, "PSN sign-in window shown") // l10n-ignore
        }

        fun act(action: PadAction) {
            if (page !== this) return
            when (action) {
                PadAction.NEXT -> { key(KeyCode.TAB, null, shift = false); keyboardIfTextField() }
                PadAction.PREVIOUS -> { key(KeyCode.TAB, null, shift = true); keyboardIfTextField() }
                PadAction.LEFT -> key(KeyCode.LEFT, null, shift = false)
                PadAction.RIGHT -> key(KeyCode.RIGHT, null, shift = false)
                // A on a field brings the keyboard (Enter would send the form half filled); elsewhere it presses
                PadAction.PRESS -> if (textFieldFocused()) openKeyboard() else key(KeyCode.ENTER, "\r", shift = false)
                // Back goes back in the page, then cancels (PsSignInActivity.onBackPressed)
                PadAction.BACK -> if (engine.history.currentIndex > 0) engine.history.go(-1) else finish(null)
                PadAction.KEYBOARD -> openKeyboard()
            }
        }

        /** The D-pad moved the focus: on a text field the keyboard comes up, as on a tap. */
        private fun keyboardIfTextField() {
            Platform.runLater { if (textFieldFocused()) openKeyboard() }
        }

        /** Whether the page's focused element takes text (an input that is not a button or box, a text area, editable content). */
        private fun textFieldFocused(): Boolean = runCatching { engine.executeScript(TEXT_FIELD_FOCUSED) == true }.getOrDefault(false)

        private var keyboardOpened = 0L

        /**
         * Steam's on-screen keyboard (steam://open/keyboard, what Steam+X opens) under Steam, Game Mode or Desktop Mode, once per
         * [KEYBOARD_REPEAT_MS] (a tap and a pad press on the same field ask once). Without Steam, the computer's keyboard types.
         */
        private fun openKeyboard() {
            val now = System.currentTimeMillis()
            if (!SteamClient.running() || now - keyboardOpened < KEYBOARD_REPEAT_MS) return
            keyboardOpened = now
            SteamClient.open(NativeStream.STEAM_KEYBOARD)
        }

        /** A key typed into the page as a keyboard would: pressed, its character (Enter's carriage return), released. */
        private fun key(code: KeyCode, character: String?, shift: Boolean) {
            view.fireEvent(FxKeyEvent(FxKeyEvent.KEY_PRESSED, "", "", code, shift, false, false, false))
            if (character != null) view.fireEvent(FxKeyEvent(FxKeyEvent.KEY_TYPED, character, "", KeyCode.UNDEFINED, shift, false, false, false))
            view.fireEvent(FxKeyEvent(FxKeyEvent.KEY_RELEASED, "", "", code, shift, false, false, false))
        }

        /** The trackpads' pointer events of the DELOS scene ([width] x [height] pixels) as the mouse on the page, the arrow drawn there. */
        fun pointer(events: List<TrackpadPointer.SceneEvent>, width: Float, height: Float) {
            if (page !== this) return
            for (event in events) {
                if (event.kind == TrackpadPointer.Kind.FINGER) continue
                val x = event.x * view.width / width
                val y = event.y * view.height / height
                arrow.layoutX = x
                arrow.layoutY = y
                arrow.isVisible = true
                arrowHide.playFromStart()
                val button = when (event.button) {
                    TrackpadPointer.Button.PRIMARY -> MouseButton.PRIMARY
                    TrackpadPointer.Button.SECONDARY -> MouseButton.SECONDARY
                    null -> MouseButton.NONE
                }
                when (event.kind) {
                    TrackpadPointer.Kind.MOVE ->
                        mouse(if (event.primary || event.secondary) MouseEvent.MOUSE_DRAGGED else MouseEvent.MOUSE_MOVED, x, y, button, 0, event)
                    TrackpadPointer.Kind.PRESS -> mouse(MouseEvent.MOUSE_PRESSED, x, y, button, 1, event)
                    TrackpadPointer.Kind.RELEASE -> {
                        mouse(MouseEvent.MOUSE_RELEASED, x, y, button, 1, event)
                        mouse(MouseEvent.MOUSE_CLICKED, x, y, button, 1, event)
                    }
                    // A notch of the trackpad's wheel scrolls as a mouse wheel's notch; JavaFX's up is positive
                    TrackpadPointer.Kind.SCROLL -> view.fireEvent(ScrollEvent(ScrollEvent.SCROLL, x, y, stage.x + x, stage.y + y,
                        false, false, false, false, false, false, -event.scrollX * WHEEL_NOTCH_PX, -event.scrollY * WHEEL_NOTCH_PX,
                        -event.scrollX * WHEEL_NOTCH_PX, -event.scrollY * WHEEL_NOTCH_PX, ScrollEvent.HorizontalTextScrollUnits.NONE, 0.0,
                        ScrollEvent.VerticalTextScrollUnits.NONE, 0.0, 0, null))
                    TrackpadPointer.Kind.FINGER -> Unit
                }
            }
        }

        private fun mouse(type: EventType<MouseEvent>, x: Double, y: Double, button: MouseButton, clicks: Int, event: TrackpadPointer.SceneEvent) {
            view.fireEvent(MouseEvent(type, x, y, stage.x + x, stage.y + y, button, clicks, false, false, false, false,
                event.primary, false, event.secondary, false, false, true, null))
        }

        /** Ends the sign-in with Sony's [code], null when the player closed it: the window, its cookies and storage go. */
        fun finish(code: String?) {
            if (page !== this) return
            page = null
            // The page stops; its cookies and storage go with the window
            engine.load("about:blank")
            CookieHandler.setDefault(null)
            // Under gamescope the DELOS window is one it shows again before this one goes (X11Opacity needs no AWT thread)
            if (veiled) X11Opacity.set(request.owner, transparent = false)
            stage.hide()
            storage.deleteRecursively()
            // gamescope and the desktop give the focus back to DELOS
            java.awt.EventQueue.invokeLater { request.owner.toFront(); request.owner.requestFocus() }
            DiagLog.i(TAG, if (code != null) "PSN sign-in window: signed in" else "PSN sign-in window closed") // l10n-ignore
            request.result(Result.success(code))
        }
    }

    /** A Compose colour as JavaFX's. */
    private fun fx(color: androidx.compose.ui.graphics.Color): Color =
        Color.color(color.red.toDouble(), color.green.toDouble(), color.blue.toDouble(), color.alpha.toDouble())

    /**
     * The sign-in screen's look while Sony's page loads: [title] as the shell's Heading (Unbounded, 64 stage px, text colour) over
     * Controls.kt's Spinner (an accent ring at a quarter alpha, a 100° arc of it turning once in 900 ms, stroke 12 % of its size),
     * on the page background. [scale]: stage pixels to window pixels.
     */
    private fun loadingScreen(title: String, colors: com.limelight.shell.ui.DelosColors, scale: Double): javafx.scene.layout.VBox {
        val heading = javafx.scene.text.Text(title).apply {
            fill = fx(colors.text)
            val unbounded = LinuxPsSignIn::class.java.getResourceAsStream("/fonts/unbounded.ttf")?.use { javafx.scene.text.Font.loadFont(it, 64 * scale) }
            font = unbounded ?: javafx.scene.text.Font.font(64 * scale)
        }
        val size = SPINNER_PX * scale
        val stroke = size * .12
        val radius = (size - stroke) / 2
        val accent = fx(colors.accent)
        val track = javafx.scene.shape.Arc(0.0, 0.0, radius, radius, 0.0, 360.0).apply {
            this.stroke = accent.deriveColor(0.0, 1.0, 1.0, .25)
            strokeWidth = stroke
            fill = null
            type = javafx.scene.shape.ArcType.OPEN
        }
        val arc = javafx.scene.shape.Arc(0.0, 0.0, radius, radius, 0.0, 100.0).apply {
            this.stroke = accent
            strokeWidth = stroke
            strokeLineCap = javafx.scene.shape.StrokeLineCap.ROUND
            fill = null
            type = javafx.scene.shape.ArcType.OPEN
        }
        // Compose's angles turn clockwise, JavaFX's counterclockwise: the arc's start goes down by a turn
        javafx.animation.Timeline(
            javafx.animation.KeyFrame(Duration.ZERO, javafx.animation.KeyValue(arc.startAngleProperty(), 0.0)),
            javafx.animation.KeyFrame(Duration.millis(900.0), javafx.animation.KeyValue(arc.startAngleProperty(), -360.0, javafx.animation.Interpolator.LINEAR)),
        ).apply {
            cycleCount = javafx.animation.Animation.INDEFINITE
            play()
        }
        val spinner = javafx.scene.Group(track, arc)
        return javafx.scene.layout.VBox(44 * scale, heading, spinner).apply { alignment = javafx.geometry.Pos.CENTER }
    }

    /** A new, empty folder for the page's web storage; folders an earlier sign-in left (DELOS was killed meanwhile) go first. */
    private fun freshStorage(): File {
        val cache = LinuxDataDirs.cache()
        cache.listFiles { file -> file.name.startsWith(STORAGE_PREFIX) }?.forEach { it.deleteRecursively() }
        return Files.createTempDirectory(cache.toPath(), STORAGE_PREFIX).toFile()
    }

    private const val TAG = "PlayStation"
    private const val STORAGE_PREFIX = "ps-sign-in-"

    /** The shell's stage width (the 1920-pixel layout its sizes are given in). */
    private const val STAGE_WIDTH = 1920.0

    /** Asks the page whether its focused element takes text. */
    private const val TEXT_FIELD_FOCUSED = "(function(){var e=document.activeElement;if(!e)return false;" +
        "if(e.isContentEditable||e.tagName=='TEXTAREA')return true;" +
        "return e.tagName=='INPUT'&&!/^(button|submit|reset|checkbox|radio|hidden|image|file|range|color)$/i.test(e.type||'')})()"

    /** The keyboard is asked for at most once in this time (a tap and a pad press on the same field). */
    private const val KEYBOARD_REPEAT_MS = 1_000L

    /** The loading spinner's size in stage pixels. */
    private const val SPINNER_PX = 72.0

    /** How far a notch of the trackpad's wheel scrolls the page, in pixels (a desktop mouse wheel's notch in JavaFX). */
    private const val WHEEL_NOTCH_PX = 40.0

    /** How long the first sign-in waits for JavaFX to start before it takes the browser instead. */
    private const val TOOLKIT_WAIT_S = 15L
}

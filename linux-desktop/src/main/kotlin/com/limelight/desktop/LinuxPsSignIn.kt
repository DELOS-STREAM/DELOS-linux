// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import com.limelight.desktop.input.TrackpadCursor
import com.limelight.desktop.input.TrackpadPointer
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.desktop.streaming.NativeStream
import com.limelight.diag.DiagLog
import com.limelight.ps.PsOAuth
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.SteamClient
import com.limelight.shell.platform.stringResource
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
 * Until Sony's page is ready the window stays fully transparent and the DELOS window shows [LoadingScreen] (the PlayStation tab's
 * animated background with DELOS's spinner), so neither a blank X window nor Sony's own grey loader ever shows. In gamescope (Game
 * Mode) the window is full screen and, once it shows the page, the DELOS window turns fully transparent ([X11Opacity]), so gamescope
 * shows and focuses the sign-in only. A pad works the page ([padAction]): the D-pad moves between its fields and buttons, A presses,
 * B goes back in the page and then closes it, Y opens Steam's on-screen keyboard under Steam; the Steam Deck's trackpads move DELOS's
 * pointer over the page ([trackpad]) and a finger taps and scrolls it ([touch]). Without GTK 3 (or any display JavaFX can use) or
 * ALSA's library ([toolkit]) the window cannot open: the shell then signs in through the browser and the clipboard.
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

    /** Whether the sign-in window has the keyboard focus (the desktop's trackpad mouse works for it then). Any thread. */
    @Volatile var focused = false
        private set

    /**
     * Sony's page is on its way: from the sign-in's start until the page has loaded and its window shows it, DELOS's window keeps
     * showing and draws [LoadingScreen] over the shell. Window thread.
     */
    var loading by androidx.compose.runtime.mutableStateOf(false)
        private set

    /**
     * Makes [window] (the DELOS window) the sign-in's owner; [fullscreen] says whether DELOS is full screen now, [dark] whether its theme
     * is dark. UI thread.
     */
    fun install(window: java.awt.Window, dark: () -> Boolean, fullscreen: () -> Boolean) {
        PsDesktopSignIn.open = { url, result ->
            val request = Request(window, window.bounds, NativeHdrPresentation.gamescope || fullscreen(), ground(dark()), url, result)
            loading = true
            // JavaFX starts once, off the window's thread (its first start takes a moment)
            Thread({
                toolkit.onSuccess { Platform.runLater { show(request) } }.onFailure { loaded(); result(Result.failure(it)) }
            }, "DELOS PSN sign-in").apply { isDaemon = true }.start()
        }
    }

    /** The loading screen goes (the page shows, or there is none to wait for). Any thread. */
    private fun loaded() = java.awt.EventQueue.invokeLater { loading = false }

    /** Ends a sign-in whose page is still loading (the loading screen's Cancel). Window thread. */
    private fun cancel() = Platform.runLater { page?.finish(null) }

    /**
     * The loading screen while Sony's page loads ([loading]), over the whole DELOS window: the PlayStation tab's animated background
     * (the shell's Backdrop in the PlayStation colours, the player's appearance), sharp as on the tab, under DELOS's connecting loader
     * (the shell's PortalOverlay without its blur and darkening: the DELOS mark in the orb, "Sign in to PlayStation Network" and
     * "Opening Sony's sign-in page…", Cancel while a finger, a mouse or a keyboard is the input). It fades in and out as the shell's
     * overlays do and takes every pointer event; the pads and fingers go to the sign-in meanwhile (B cancels it).
     */
    @androidx.compose.runtime.Composable
    fun LoadingScreen(store: com.limelight.shell.settings.AppearanceStore, feedback: com.limelight.shell.ui.Feedback) {
        val fade = androidx.compose.animation.core.tween<Float>(com.limelight.shell.ui.Motion.FADE)
        androidx.compose.animation.AnimatedVisibility(loading, enter = androidx.compose.animation.fadeIn(fade), exit = androidx.compose.animation.fadeOut(fade)) {
            com.limelight.shell.ShellTheme(store, feedback) { look -> LoadingContent(look, ::cancel) }
        }
    }

    /**
     * What [LoadingScreen] shows, in ShellTheme's colours: the sign-in starts on the PlayStation side, so they are that side's, dark or
     * light, and fade when the theme changes.
     */
    @androidx.compose.runtime.Composable
    internal fun LoadingContent(look: com.limelight.shell.settings.Appearance, onCancel: () -> Unit) {
        val colors = com.limelight.shell.ui.LocalDelosColors.current
        // The orb shows the DELOS mark (brand), never the portal's icon
        val portal = com.limelight.shell.Portal(LOADING_PORTAL, "",
            stringResource(com.limelight.R.string.ps_sign_in_button), stringResource(com.limelight.R.string.ps_sign_in_opening), cancellable = true)
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize().background(colors.bg).pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            },
        ) {
            com.limelight.shell.ui.Backdrop(look, colors, hero = null)
            // Over the shell, not in it: the Cancel pill (shown to a finger, a mouse and a keyboard) needs a tracker of its own
            val tracker = androidx.compose.runtime.remember { com.limelight.shell.FocusTracker() }
            androidx.compose.runtime.CompositionLocalProvider(com.limelight.shell.LocalFocusTracker provides tracker) {
                com.limelight.shell.ui.PortalOverlay(portal, burst = false, haze = null, reducedMotion = look.reducedMotion, veil = false, brand = true, onCancel = onCancel)
            }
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

    /**
     * Tells the touch watch (X11TouchScreen.signInWindow) which X window the sign-in's is, 0 when it went; set by LinuxInput where
     * DELOS takes touches as touches. JavaFX's thread.
     */
    @Volatile var touchWindow: ((Long) -> Unit)? = null

    /**
     * A finger on the screen while the sign-in shows Sony's page ([touch], X's root pixels): it presses the page there as a mouse does,
     * never the shell behind it. While the page loads, fingers stay with the DELOS window's loading screen (its Cancel). True when the
     * window took it. Any thread.
     */
    fun touch(touch: com.limelight.desktop.input.XTouch): Boolean {
        if (page?.revealed != true) return false
        Platform.runLater { page?.finger(touch) }
        return true
    }

    private class Request(
        val owner: java.awt.Window, val bounds: Rectangle, val fullscreen: Boolean, val ground: Color, val url: String, val result: (Result<String?>) -> Unit,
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
                loaded()
                DiagLog.w(TAG, "The PSN sign-in window did not open: ${it.javaClass.simpleName}: ${it.message}") // l10n-ignore
                request.result(Result.failure(it))
            }
    }

    /** One sign-in's window. Created, used and finished on JavaFX's thread. */
    private class Page(private val request: Request) {
        private val storage: File = freshStorage()
        private val view = WebView()
        private val engine = view.engine
        val stage = Stage()
        private var veiled = false
        /** Whether the window shows the page; until then it is fully transparent and DELOS's window shows [LoadingScreen]. */
        @Volatile var revealed = false
            private set
        /** The window's X window, null when Glass gave none. */
        private var xid: Long? = null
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
            // Caught as the page moves there; finished once the address change is through. The page shows once it is ready
            engine.loadWorker.stateProperty().addListener { _, _, state ->
                when (state) {
                    javafx.concurrent.Worker.State.SUCCEEDED -> whenReady(System.nanoTime())
                    javafx.concurrent.Worker.State.FAILED -> reveal()
                    else -> Unit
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
            view.pageFill = request.ground
            stage.scene = Scene(StackPane(view, pointerLayer), request.bounds.width.toDouble(), request.bounds.height.toDouble(), request.ground)
            stage.x = request.bounds.x.toDouble()
            stage.y = request.bounds.y.toDouble()
            if (request.fullscreen) {
                stage.fullScreenExitHint = ""
                stage.fullScreenExitKeyCombination = KeyCombination.NO_MATCH
                stage.isFullScreen = true
            }
            stage.setOnCloseRequest { finish(null) }
            stage.focusedProperty().addListener { _, _, now -> focused = now }
            engine.load(request.url)
            // Fully transparent until Sony's page is ready (reveal): the X window is blank (white) until JavaFX has drawn into it,
            // and Sony's page draws its own grey loader first. DELOS's window shows LoadingScreen meanwhile. GTK sets the opacity only
            // under a compositing manager, which gamescope's Xwayland lacks: the X window gets the property itself as well, and
            // gamescope neither shows nor focuses a window that is fully transparent (X11Opacity)
            stage.opacity = 0.0
            stage.show()
            xid = nativeWindow()
            xid?.let { X11Opacity.set(it, transparent = true); touchWindow?.invoke(it) }
            DiagLog.i(TAG, "PSN sign-in window opened, the page loads") // l10n-ignore
        }

        /**
         * The page has loaded (since [since], System.nanoTime): it shows once it has something to press (Sony's own loader has made
         * way for its form or QR code), at the latest [READY_WAIT_MS] after it loaded.
         */
        private fun whenReady(since: Long) {
            if (revealed || page !== this) return
            val ready = runCatching { engine.executeScript(PAGE_READY) == true }.getOrDefault(false)
            if (ready || System.nanoTime() - since >= READY_WAIT_MS * 1_000_000) {
                reveal()
                return
            }
            PauseTransition(Duration.millis(READY_POLL_MS.toDouble())).apply { setOnFinished { whenReady(since) } }.play()
        }

        /** Sony's page shows: the window turns opaque, the DELOS window fully transparent behind it, and the loading screen goes. */
        private fun reveal() {
            if (revealed || page !== this) return
            revealed = true
            stage.opacity = 1.0
            xid?.let { X11Opacity.set(it, transparent = false) }
            stage.toFront()
            // gamescope shows the newest window of the app; the DELOS window, fully transparent, never competes with it
            veiled = NativeHdrPresentation.gamescope && X11Opacity.set(request.owner, transparent = true)
            loaded()
            DiagLog.i(TAG, "PSN sign-in window shows the page") // l10n-ignore
        }

        /** The sign-in window's X window (Glass's native window of the one stage on screen), null when Glass has none. */
        private fun nativeWindow(): Long? = runCatching {
            com.sun.glass.ui.Window.getWindows().lastOrNull { it.isVisible }?.nativeWindow?.takeIf { it != 0L }
        }.getOrNull()

        private val pageFinger = PageFinger()

        /** A finger on the screen (X's root pixels) on the page ([PageFinger]): a tap presses there, a moving finger scrolls. */
        fun finger(touch: com.limelight.desktop.input.XTouch) {
            if (page !== this) return
            val at = view.screenToLocal(touch.rootX / stage.outputScaleX, touch.rootY / stage.outputScaleY) ?: return
            arrow.isVisible = false
            when (val gesture = pageFinger.touch(touch.kind, touch.id, at.x, at.y)) {
                is PageFinger.Gesture.Scroll -> view.fireEvent(ScrollEvent(ScrollEvent.SCROLL, at.x, at.y, stage.x + at.x, stage.y + at.y,
                    false, false, false, false, false, false, gesture.dx, gesture.dy, gesture.dx, gesture.dy,
                    ScrollEvent.HorizontalTextScrollUnits.NONE, 0.0, ScrollEvent.VerticalTextScrollUnits.NONE, 0.0, 0, null))
                is PageFinger.Gesture.Tap -> {
                    mouse(MouseEvent.MOUSE_MOVED, gesture.x, gesture.y, MouseButton.NONE, 0, primary = false, secondary = false)
                    mouse(MouseEvent.MOUSE_PRESSED, gesture.x, gesture.y, MouseButton.PRIMARY, 1, primary = true, secondary = false)
                    mouse(MouseEvent.MOUSE_RELEASED, gesture.x, gesture.y, MouseButton.PRIMARY, 1, primary = false, secondary = false)
                    mouse(MouseEvent.MOUSE_CLICKED, gesture.x, gesture.y, MouseButton.PRIMARY, 1, primary = false, secondary = false)
                }
                null -> Unit
            }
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
                        mouse(if (event.primary || event.secondary) MouseEvent.MOUSE_DRAGGED else MouseEvent.MOUSE_MOVED, x, y, button, 0, event.primary, event.secondary)
                    TrackpadPointer.Kind.PRESS -> mouse(MouseEvent.MOUSE_PRESSED, x, y, button, 1, event.primary, event.secondary)
                    TrackpadPointer.Kind.RELEASE -> {
                        mouse(MouseEvent.MOUSE_RELEASED, x, y, button, 1, event.primary, event.secondary)
                        mouse(MouseEvent.MOUSE_CLICKED, x, y, button, 1, event.primary, event.secondary)
                    }
                    // A notch of the trackpad's wheel scrolls as a mouse wheel's notch; JavaFX's up is positive
                    TrackpadPointer.Kind.SCROLL -> view.fireEvent(ScrollEvent(ScrollEvent.SCROLL, x, y, stage.x + x, stage.y + y,
                        false, false, false, false, false, false, -event.scrollX * WHEEL_NOTCH_PX, -event.scrollY * WHEEL_NOTCH_PX,
                        -event.scrollX * WHEEL_NOTCH_PX, -event.scrollY * WHEEL_NOTCH_PX, ScrollEvent.HorizontalTextScrollUnits.NONE, 0.0,
                        ScrollEvent.VerticalTextScrollUnits.NONE, 0.0, 0, null))
                }
            }
        }

        /** A mouse event on the page at [x], [y] (page px); [primary] and [secondary] say which buttons are held. */
        private fun mouse(type: EventType<MouseEvent>, x: Double, y: Double, button: MouseButton, clicks: Int, primary: Boolean, secondary: Boolean) {
            view.fireEvent(MouseEvent(type, x, y, stage.x + x, stage.y + y, button, clicks, false, false, false, false,
                primary, false, secondary, false, false, true, null))
        }

        /** Ends the sign-in with Sony's [code], null when the player closed it: the window, its cookies and storage go. */
        fun finish(code: String?) {
            if (page !== this) return
            page = null
            loaded()
            touchWindow?.invoke(0L)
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

    /**
     * The sign-in window's own colour: the background of the PlayStation side it came from. A dark one would blink between DELOS's light
     * screen and Sony's light page (PsSignInActivity.android.kt:47).
     */
    internal fun ground(dark: Boolean): Color = fx(com.limelight.shell.ps.playStationColors(dark).bg)

    /** A Compose colour as JavaFX's. */
    private fun fx(color: androidx.compose.ui.graphics.Color): Color =
        Color.color(color.red.toDouble(), color.green.toDouble(), color.blue.toDouble(), color.alpha.toDouble())

    /** A new, empty folder for the page's web storage; folders an earlier sign-in left (DELOS was killed meanwhile) go first. */
    private fun freshStorage(): File {
        val cache = LinuxDataDirs.cache()
        cache.listFiles { file -> file.name.startsWith(STORAGE_PREFIX) }?.forEach { it.deleteRecursively() }
        return Files.createTempDirectory(cache.toPath(), STORAGE_PREFIX).toFile()
    }

    private const val TAG = "PlayStation"
    private const val STORAGE_PREFIX = "ps-sign-in-"

    /** The loading screen's portal id (the shell's portals count up from 0). */
    private const val LOADING_PORTAL = -37

    /** Asks the page whether it has something to press yet (a visible field or button), Sony's own loader gone. */
    private const val PAGE_READY = "(function(){if(document.readyState!='complete'||!document.body)return false;" +
        "var e=document.body.querySelectorAll('input:not([type=hidden]),button');" +
        "for(var i=0;i<e.length;i++){var r=e[i].getBoundingClientRect();if(r.width>0&&r.height>0)return true}return false})()"

    /** How often a loaded page is asked whether it is ready, and how long after it loaded it shows at the latest. */
    private const val READY_POLL_MS = 150L
    private const val READY_WAIT_MS = 10_000L

    /** Asks the page whether its focused element takes text. */
    private const val TEXT_FIELD_FOCUSED = "(function(){var e=document.activeElement;if(!e)return false;" +
        "if(e.isContentEditable||e.tagName=='TEXTAREA')return true;" +
        "return e.tagName=='INPUT'&&!/^(button|submit|reset|checkbox|radio|hidden|image|file|range|color)$/i.test(e.type||'')})()"

    /** The keyboard is asked for at most once in this time (a tap and a pad press on the same field). */
    private const val KEYBOARD_REPEAT_MS = 1_000L

    /** How far a notch of the trackpad's wheel scrolls the page, in pixels (a desktop mouse wheel's notch in JavaFX). */
    private const val WHEEL_NOTCH_PX = 40.0

    /** How long the first sign-in waits for JavaFX to start before it takes the browser instead. */
    private const val TOOLKIT_WAIT_S = 15L
}

/**
 * One finger on the sign-in page, as Android's WebView takes it: a finger that lifts within [TOUCH_SLOP_PX] of where it went down
 * taps there; one that moves further scrolls the page with it, by each move, and taps nothing. Only the first finger down counts until
 * it lifts. Positions are page pixels; [touch]'s kind is XTouch's.
 */
internal class PageFinger {
    sealed interface Gesture {
        data class Tap(val x: Double, val y: Double) : Gesture
        /** The page follows the finger: JavaFX's scroll deltas, positive when the content moves right or down. */
        data class Scroll(val dx: Double, val dy: Double) : Gesture
    }

    private var id = NONE
    private var startX = 0.0
    private var startY = 0.0
    private var lastX = 0.0
    private var lastY = 0.0
    private var scrolls = false

    fun touch(kind: Int, id: Int, x: Double, y: Double): Gesture? {
        if (this.id == NONE && kind == com.limelight.desktop.input.XTouch.BEGIN) this.id = id
        if (id != this.id) return null
        return when (kind) {
            com.limelight.desktop.input.XTouch.BEGIN -> {
                startX = x; startY = y; lastX = x; lastY = y
                scrolls = false
                null
            }
            com.limelight.desktop.input.XTouch.UPDATE -> {
                if (!scrolls && kotlin.math.hypot(x - startX, y - startY) > TOUCH_SLOP_PX) scrolls = true
                if (!scrolls) return null
                Gesture.Scroll(x - lastX, y - lastY).also { lastX = x; lastY = y }
            }
            else -> {
                this.id = NONE
                if (scrolls) null else Gesture.Tap(x, y)
            }
        }
    }

    private companion object {
        const val NONE = Int.MIN_VALUE
        /** Android's touch slop (ViewConfiguration, 8 dp) at the Steam Deck's density, page px. */
        const val TOUCH_SLOP_PX = 8.0
    }
}

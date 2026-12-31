package com.limelight.shell

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import com.limelight.diag.DiagLog
import com.limelight.diag.Problem
import com.limelight.shell.data.App
import com.limelight.shell.data.Pc
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.MenuPath
import com.limelight.shell.ui.RowPopup
import com.limelight.shell.ui.RowPopupRequest
import com.limelight.shell.ui.ToastTiming
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.toastKindFor
import com.limelight.utils.ToastKind

/** Screens of the shell. [main] screens show the top navigation and the PC; [back] is where B goes (null: the system). */
sealed interface Screen {
    val main: Boolean get() = false
    val back: Screen? get() = null

    /** The left menu button opens the side menu on the main screens and the start screen, not during the first launch. */
    val sideMenu: Boolean get() = main || this == Start

    /** The dashboard of the connected PC; back goes to the start screen (the PC / PlayStation choice). */
    data object Home : Screen {
        override val main get() = true
        override val back: Screen get() = Start
    }

    data object Settings : Screen {
        override val main get() = true
        override val back: Screen get() = Home
    }

    data object SettingsSearch : Screen {
        override val back: Screen get() = Settings
    }

    data object Profile : Screen {
        override val main get() = true
        override val back: Screen get() = Home
    }

    data object Devices : Screen {
        override val main get() = true
        override val back: Screen get() = Home
    }

    /** The start screen on every launch: the PCs to connect to, the profile in the corner. */
    data object Start : Screen

    /** First launch: the logo and "Get started" (also replayed from the settings, then B returns there). */
    data class Boot(override val back: Screen? = null) : Screen

    /** Guided practice after profile creation; replay returns to About without pairing. */
    data class Tutorial(override val back: Screen?, val run: com.limelight.shell.screens.TutorialRun) : Screen {
        val replay: Boolean get() = run == com.limelight.shell.screens.TutorialRun.REPLAY
    }

    /**
     * The device benchmark (owner, 2026-12-14): after the tutorial, at a start when this benchmark revision has not run yet, or from
     * Settings. Continue and B (skip) go [back].
     */
    data class DeviceBenchmark(override val back: Screen) : Screen

    /** Creating a profile, or choosing another avatar for the current one ([editing]). */
    data class CreateProfile(val editing: Boolean, override val back: Screen?) : Screen

    /** The PCs to pair: discovered ones, an address to enter, searching again. */
    data class PairPc(override val back: Screen?) : Screen

    /** Pairing a PlayStation, one step per screen (prototype F; issue #25). */
    data class PairPs(val step: com.limelight.shell.ps.PsPairStep, override val back: Screen?) : Screen

    /**
     * The PlayStation settings of a PS5 ([ps5]) or a PS4 (#180): the button under the consoles on the start screen asks which
     * ([com.limelight.shell.ps.PsModelLayer]). [row] opens them on that row: back from internet play's sign-in, to its switch.
     */
    data class PsSettings(val ps5: Boolean, val row: String? = null) : Screen {
        override val back: Screen get() = Start
    }

    /** The settings search on a console's PlayStation settings: B returns there. */
    data class PsSettingsSearch(val ps5: Boolean) : Screen {
        override val back: Screen get() = PsSettings(ps5)
    }

    /** A page of the XBOX side: the sign-in, the account's consoles, a start that failed. */
    data class Xbox(val step: com.limelight.shell.xbox.XboxStep, override val back: Screen?) : Screen

    /** The games of Game Pass from the cloud, opened from the start screen's XBOX side. */
    data object XboxCloud : Screen {
        override val back: Screen get() = Start
    }

    /** The XBOX settings with the account; [row] opens them on that row. */
    data class XboxSettings(val row: String? = null) : Screen {
        override val back: Screen get() = Start
    }

    /** The settings search on the XBOX settings: B returns there. */
    data object XboxSettingsSearch : Screen {
        override val back: Screen get() = XboxSettings()
    }

    /** One-time local SteamGridDB key entry (Settings → Covers). */
    data object PhoneKey : Screen {
        override val back: Screen get() = Settings
    }

    /** An uploaded log or its GitHub draft as a QR code for the phone (an Android TV, docs/DIAGNOSTICS.md); B returns to where the report started. */
    data class ReportCode(val code: com.limelight.diag.ReportCode, override val back: Screen) : Screen

    /** Debug info: the device, a vibration test and the connected controllers (Settings → About); [back]: the settings it was opened from. */
    data class DebugInfo(override val back: Screen = Settings) : Screen

    /** What DELOS found on this device (Settings → About → Device details), the device benchmark's second slide as a page. */
    data class DeviceDetails(override val back: Screen = Settings) : Screen

    /** The touch controls without a stream, to try them (Debug info). */
    data class OscPreview(override val back: Screen) : Screen

    /** Selected stream/display overrides for one game, within the current user profile. */
    data class GameSettings(val pc: Pc, val app: App) : Screen {
        override val back: Screen get() = Home
    }

    /** The SteamGridDB artwork of one game, chosen by hand (the game's options → Artwork). */
    data class Artwork(val pc: com.limelight.shell.data.Pc, val app: com.limelight.shell.data.App) : Screen {
        override val back: Screen get() = Home
    }

    /** Pairing [pcUuid]: the PIN to enter on the PC, or a one-time code from Vibepollo ([otp]). */
    data class Pin(val pcUuid: String, val pcName: String, val otp: Otp?, override val back: Screen) : Screen
}

/** The platform whose settings this screen shows, their search included; null: another screen. */
val Screen.settingsSide: PlatformSide?
    get() = when (this) {
        Screen.Settings, Screen.SettingsSearch -> PlatformSide.PC
        is Screen.PsSettings, is Screen.PsSettingsSearch -> PlatformSide.PLAYSTATION
        is Screen.XboxSettings, Screen.XboxSettingsSearch -> PlatformSide.XBOX
        else -> null
    }

/** A one-time PIN and passphrase created in the Vibepollo web UI. */
data class Otp(val pin: String, val passphrase: String)

/**
 * The tallest thing this screen's status bar can show (L1, [com.limelight.shell.ui.BarReach]): the navigation and the PC on the main
 * screens, the settings badge (PC and PlayStation settings), the start screen's mode pill; else the back button where the screen goes
 * back (shown without a controller) or a desktop window has its buttons; else only the brand.
 */
fun Screen.barReach(windowControls: Boolean): com.limelight.shell.ui.BarReach = when {
    main || this == Screen.Start || this == Screen.XboxCloud || settingsSide.let { it != null && it != PlatformSide.PC } -> com.limelight.shell.ui.BarReach.PILLS
    back != null || windowControls -> com.limelight.shell.ui.BarReach.BACK
    else -> com.limelight.shell.ui.BarReach.BRAND
}

/**
 * A row of a context menu. A [danger] row (Quit, Remove) is red and its focus plate turns red: choosing it is the
 * confirmation, there is no dialog. An item with [children] opens them inside the same card (B goes back one level)
 * and has no [action].
 */
@Immutable
data class MenuItem(
    val icon: String,
    val label: String,
    val danger: Boolean = false,
    val children: List<MenuItem>? = null,
    val action: () -> Unit = {},
)

/** The color of a menu header's icon tile. */
sealed interface HeaderTint {
    /** The theme's accent. */
    data object Accent : HeaderTint

    /** The game's main color is still being worked out: a neutral tile, which takes the color when it arrives. */
    data object Pending : HeaderTint

    /** The game's main [color]. */
    data class Game(val color: Color) : HeaderTint
}

/**
 * What a menu says about its subject above the [ContextMenu.title]: an icon tile in the game's main color ([tint], read while
 * the menu is shown, so a color worked out after it opened still reaches it), a [status] line (a green dot
 * before it while [running]) and one line of [meta]. Menus without a header show just the title.
 */
@Immutable
data class MenuHeader(val status: String, val tint: () -> HeaderTint = { HeaderTint.Accent }, val running: Boolean = false, val meta: String? = null)

/**
 * A context menu (right menu button / Start) for the focused element. With [below] the card opens under the
 * element with its caret on top (a menu that belongs to a PC or a button) instead of beside it.
 */
@Immutable
data class ContextMenu(val title: String, val items: List<MenuItem>, val header: MenuHeader? = null, val below: Boolean = false)

/** Overlays above the current screen. */
sealed interface Layer {
    /** [anchor]: bounds of the element the menu belongs to, in root pixels. */
    data class Context(val menu: ContextMenu, val anchor: Rect?) : Layer
    data object Side : Layer
    /** The library filter modal (Y on the home screen). */
    data object Filters : Layer
    data class Dialog(val dialog: DialogSpec) : Layer
    /** Over the cloud's page: its filter, or the start of a game ([com.limelight.shell.xbox.XboxCloudLayer]). */
    data class XboxCloud internal constructor(internal val sheet: com.limelight.shell.xbox.XboxCloudSheet) : Layer
    /** "Which console?" before the PlayStation settings (#180). */
    data object PsModel : Layer
}

/** A field of a dialog. */
@Immutable
data class DialogField(
    val icon: String,
    val initial: String = "",
    val placeholder: String = "",
    val keyboard: KeyboardType = KeyboardType.Text,
    val password: Boolean = false,
    val maxLength: Int = 24,
)

/** A small dialog (`.dialog`): title, note, fields and a confirm button. [onConfirm] gets the values and returns whether it may close. */
@Immutable
data class DialogSpec(
    val title: String,
    val note: String,
    val fields: List<DialogField>,
    val confirm: String,
    /** Another way to fill the fields, offered under the buttons (e.g. the SteamGridDB key from a phone); closes the dialog first. */
    val alternative: DialogAlternative? = null,
    val onConfirm: (List<String>) -> Boolean,
)

/** [DialogSpec.alternative]: a glyph, a label and what it opens. */
data class DialogAlternative(val icon: String, val label: String, val open: () -> Unit)

/**
 * The portal into a PC (`#portal`): pulses around an orb with the PC, then a burst into home. [arriving]:
 * the end of a burst that began over the stream (StreamExit), shown at once and without the orb.
 */
@Immutable
data class Portal(val id: Int, val icon: String, val label: String, val sub: String, val cancellable: Boolean, val arriving: Boolean = false)

/** The one thing a toast offers (Undo): [run] on Y of the controller or a tap, while the toast is visible. */
@Immutable
data class ToastAction(val label: String, val run: () -> Unit)

@Immutable
data class Toast(
    val text: String,
    val icon: String?,
    val id: Int,
    val action: ToastAction? = null,
    val durationMs: Long = if (action != null) ToastTiming.ACTION_MS else ToastTiming.SHELL_MS,
    val kind: ToastKind = ToastKind.INFO,
)

/** Starting [app] on [pc]; [intent] opens the stream. */
data class LaunchRequest(val id: Int, val pc: Pc, val app: App, val intent: com.limelight.shell.platform.Intent, val image: ImageBitmap?, val background: ImageBitmap?)

/** Game actions the screens can trigger (implemented by the shell). */
interface GameActions {
    /** Starts or resumes [app] (with the launch animation). */
    fun start(pc: Pc, app: App, image: ImageBitmap?)

    /** Quits the game running on [pc]. */
    fun quit(pc: Pc, app: App)

    /** Quits the running game, then starts [app]. */
    fun quitAndStart(pc: Pc, running: App, app: App, image: ImageBitmap?)
}

val LocalGameActions = staticCompositionLocalOf<GameActions> { error("GameActions not provided") }

/**
 * Remembers the focused element: its focus requester (to return the focus after a layer closes),
 * its position (to place the context menu) and what it offers (context menu, left/right adjusting).
 */
@Stable
class FocusTracker {
    var requester: FocusRequester? = null
        private set
    var contextMenu: ContextMenu? = null
        private set
    var adjustable by mutableStateOf(false)
        private set
    /** What Options (the right menu button, Start) does on the focused element instead of opening [contextMenu]: a settings row's popup. */
    var options: (() -> Unit)? = null
        private set

    /** Whether Options opens something on the focused element (the Options hint shows only then): its [options] or its [contextMenu], read in composition. */
    var hasContextMenu by mutableStateOf(false)
        private set

    /**
     * The element whose context menu is open: it keeps its focus look (ring, scale, glow) while the focus is in the menu, so
     * the menu points at a lit cover ([holds]). Set when the menu opens ([hold]), cleared when the element has the focus again
     * (the menu closed) or by [release].
     */
    private var held by mutableStateOf<FocusRequester?>(null)
    private var heldCoordinates: LayoutCoordinates? = null
    private var coordinates: LayoutCoordinates? = null
    private var activate: (() -> Unit)? = null
    private var adjust: ((direction: Int, repeatCount: Int) -> Unit)? = null

    fun focused(
        requester: FocusRequester,
        coordinates: LayoutCoordinates?,
        contextMenu: ContextMenu?,
        adjustable: Boolean,
        activate: (() -> Unit)? = null,
        adjust: ((direction: Int, repeatCount: Int) -> Unit)? = null,
        options: (() -> Unit)? = null,
    ) {
        if (requester == held) release()
        this.requester = requester
        this.coordinates = coordinates
        this.contextMenu = contextMenu
        this.options = options
        hasContextMenu = contextMenu != null || options != null
        this.adjustable = adjustable
        this.activate = activate
        this.adjust = adjust
    }

    /** The focused element keeps its focus look until [release] or until it has the focus again. */
    fun hold() {
        held = requester
        heldCoordinates = coordinates
    }

    fun release() {
        held = null
        heldCoordinates = null
    }

    /** Whether [requester] is the held element (reads state: the look follows it). */
    fun holds(requester: FocusRequester): Boolean = held == requester

    fun moved(requester: FocusRequester, coordinates: LayoutCoordinates) {
        if (requester == this.requester) this.coordinates = coordinates
    }

    /**
     * Where a popup opens: the held element while one is held, else the focused element. A menu's action that opens the next menu
     * (Metadata, its search results, Artwork's matches) runs while the focus is still on the menu's row; the next menu belongs beside
     * the element the first one was opened for, not beside that row (owner, 2026-12-18).
     */
    fun bounds(): Rect? = anchor()?.takeIf { it.isAttached }?.boundsInRoot()

    /** The coordinates [bounds] reads: the held element's while one is held, else the focused element's. */
    internal fun anchor(): LayoutCoordinates? = if (held != null) heldCoordinates else coordinates

    /**
     * The focus goes back to [to], the tracked element (the game that was started, after its launch or stream); when that element cannot
     * take it (it left the screen meanwhile), [screen] (the screen's own element, [ShellState.restoreScreenFocus]) takes it.
     * Returns whether an element took it.
     */
    fun returnFocus(to: FocusRequester? = requester, screen: (() -> Boolean)?): Boolean =
        to?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true ||
            runCatching { screen?.invoke() == true }.getOrDefault(false)

    /** Performs the focused control's semantic click without manufacturing a key event. */
    fun activate(): Boolean = activate?.let { it(); true } ?: false

    /** Adjusts the focused slider/choice. False means left/right should move focus instead. */
    fun adjust(direction: Int, repeatCount: Int): Boolean = adjust?.let { it(direction, repeatCount); true } ?: false
}

/** Navigation, overlays and toasts of the shell. */
@Stable
class ShellState(initial: Screen) {
    /** The DELOS keyboard for the shell's text fields. */
    val textEntry = com.limelight.shell.keyboard.TextEntry()

    var screen by mutableStateOf(initial)
        private set
    var layer by mutableStateOf<Layer?>(null)
        private set
    var toast by mutableStateOf<Toast?>(null)
        private set

    /** The submenus of the open context menu, as the index of the opened item at each level (empty: the menu itself). */
    var menuPath by mutableStateOf<List<Int>>(emptyList())

    /** Counts the presses of a toast's action (Y or a tap), so the toast can squeeze its chip before it leaves. */
    var toastPress by mutableIntStateOf(0)
        private set

    /** Key ("pc uuid/app id") of the focused game on the home screen. */
    var homeGame by mutableStateOf<String?>(null)

    /**
     * Key ("pc uuid/app id") of the game whose overview is open (docs/gui/GAME_INFO.md, "Game overview"); kept while its app settings are
     * open, so the overview is there again when they close.
     */
    var overviewGame by mutableStateOf<String?>(null)

    /** The overview's viewer is open: null when it is not, else what the hint bar names for the item shown. */
    var overviewViewer by mutableStateOf<OverviewViewerHints?>(null)

    /** Actual fullscreen viewer overlay visibility, independent of its media/hint model updates. */
    var overviewViewerControlsVisible by mutableStateOf(true)

    /** Early input observation, before global shortcuts consume a key/controller/motion event. */
    var overviewViewerInput: (() -> Unit)? = null

    /** The PC whose games the shell shows (null before a PC is chosen); the companion screen shows it (docs/DUAL_SCREEN.md). */
    var pcName by mutableStateOf<String?>(null)

    /**
     * What the screens and layers of the shell want the companion screen to show, one page per publisher (the key is the publisher's token): the focused game,
     * the focused PC, a settings row's help, a filter sheet, a launch in progress ... The window shows the page of the highest priority
     * (docs/DUAL_SCREEN.md, "Companion pages"). Written by `PublishCompanionPage`.
     */
    internal val companionPages = androidx.compose.runtime.mutableStateMapOf<Any, com.limelight.shell.companion.CompanionPage>()

    /** The title and purpose of the current screen, the entries of the hint bar and the connected PC: what the companion's fallback card is made of. */
    internal var companionContext by mutableStateOf<com.limelight.shell.companion.ShellContext?>(null)

    /** Everything the companion window shows in the shell state, read live inside composition. */
    internal fun companionState(): com.limelight.shell.companion.CompanionState.Shell =
        com.limelight.shell.companion.CompanionState.Shell(pcName, companionPages.values.toList(), companionContext)

    /** The game background behind the home screen (the focused game's art). */
    var hero by mutableStateOf<GameArt?>(null)

    /** Game info is scrolled so far that its darkened copy of [hero] is what shows. */
    var heroDeep by mutableStateOf(false)

    /** The portal while connecting to a PC; [portalBurst] once it bursts into home. */
    var portal by mutableStateOf<Portal?>(null)
    var portalBurst by mutableStateOf(false)

    /** While a stream is left through the portal the chosen animated background (the game background when it is still) covers the dashboard. */
    var exitCover by mutableStateOf(false)

    /** The animated lights of the exit background: they fade in from the flat background color, so the dashboard is covered before the scene is lit. */
    var exitLights by mutableStateOf(false)

    /** A game being started: the launch overlay is shown until the stream has opened (step 6.5). */
    var launch by mutableStateOf<LaunchRequest?>(null)

    /** The stream window has been opened for [launch] (it took over the launch scene). */
    var diving by mutableStateOf(false)

    /** The result overlay of a stream that failed or lost its connection (docs/GUI.md, "Stream exits"), until it is answered. */
    var result by mutableStateOf<StreamResult?>(null)

    /** A problem of an earlier run (or a failed stream) to offer a report for; it stays until the user reports or dismisses it. */
    var problem by mutableStateOf<Problem?>(null)

    /**
     * Whether the report card shows: on the start screen and the home screen only, and never over a layer, the portal, the launch
     * loader or the stream result, which come first. It is read in composition.
     */
    val offerShown: Boolean
        get() = problem != null && (screen == Screen.Home || screen == Screen.Start) && layer == null && portal == null && launch == null && result == null

    /** L1 / R1 handler of the current screen (settings tabs), -1 / +1. */
    var onShoulder: ((Int) -> Unit)? = null

    /** L2 / R2 handler of the current screen (the benchmark result's frame rate), -1 / +1. */
    var onTrigger: ((Int) -> Unit)? = null

    /** X handler of the current screen (the benchmark result's SDR / HDR switch); while set, X does nothing else there. */
    var onScreenX: (() -> Unit)? = null

    /** The artwork page's Y (filter sheet) and X (search for another name, or reset filters while the sheet is open), and whether its sheet is open. */
    var onArtworkFilter: (() -> Unit)? = null
    var onArtworkSearch: (() -> Unit)? = null
    var artworkSheetOpen by mutableStateOf(false)

    private val settingsAt = PlatformSide.entries.associateWith { com.limelight.shell.settings.SettingsAt(it) }

    /** Where the player stands in the settings of [side]. */
    internal fun settings(side: PlatformSide): com.limelight.shell.settings.SettingsAt = settingsAt.getValue(side)

    /** The entry of a subpage that has the focus (its key): the hint bar's A opens it. */
    var pageEntry by mutableStateOf<String?>(null)

    /** The settings row that has the focus and offers more than its values (its key): holding A opens its Options. */
    internal var heldRow: String? = null

    /** Whether holding A now is the focused settings row's Options. */
    internal val holdsRow: Boolean get() = heldRow != null && picker == null && layer == null && launch == null

    /** B on an open subpage of a settings screen: back to its tab's entries. */
    var onPageBack: (() -> Unit)? = null
    var onSettingsSearch: (() -> Unit)? = null

    /** The start screen's focused element (a PC's uuid, a console's id or a `StartFocus` key): the hint bar's A says what it does. */
    var startFocus by mutableStateOf<String?>(null)

    /** Settings → About → Device details shows its facts in pages (DeviceDetailsFit): the hint bar names D-pad ← →. */
    var deviceDetailsPages by mutableStateOf(false)

    /** X on the per-game settings: resets the focused custom row to the profile value. Set only while such a row is focused. */
    var onGameReset by mutableStateOf<(() -> Unit)?>(null)

    /** While set, the next buttons pressed together are recorded (the stream menu shortcut) and passed here. */
    var buttonCapture by mutableStateOf<((Set<Int>) -> Unit)?>(null)

    /** The first-use hint over the screen (Shell's overlays draw it, B closes it first; [rememberFirstUseHint] sets it). */
    var hint by mutableStateOf<ShellHint?>(null)

    /**
     * Puts the focus back into the current screen when the element that had it is gone (e.g. the home
     * layout changed while a menu was open). Set by the screen; returns whether it worked.
     */
    var restoreScreenFocus: (() -> Boolean)? = null
    private var toastCounter by mutableIntStateOf(0)

    /** Focus to return to when the current layer closes. */
    private var returnFocus: FocusRequester? = null

    /** The side menu's focused row opens or does something instead of changing a setting: the hint's word for A. */
    var sideRowOpens by mutableStateOf(false)

    /**
     * The popup of a settings row (an options list or a slider's popup, issue #92), open over the screen and over whatever layer is open: a
     * row of the side menu opens one too. It is its own state, not a [Layer], so the layer under it stays open.
     */
    var picker by mutableStateOf<RowPopupRequest?>(null)
        private set
    private var pickerReturn: FocusRequester? = null

    /** Opens [popup] at the focused row (the [tracker]'s element, which keeps its focus look meanwhile). */
    fun openPicker(popup: RowPopup, tracker: FocusTracker) {
        if (picker == null) pickerReturn = tracker.requester
        tracker.hold()
        picker = RowPopupRequest(popup, tracker.bounds())
    }

    fun closePicker() {
        picker = null
    }

    /** The row to focus again once the popup has closed. */
    fun takePickerReturn(): FocusRequester? = pickerReturn.also { pickerReturn = null }

    /**
     * Settings were opened from the start screen (its PC settings button, #179), so Back returns there, to the PC or PlayStation side it showed,
     * not to a PC's dashboard (owner, 2026-11-28: from the PlayStation side Back landed on a dashboard in PlayStation colours).
     * Kept while Settings' own pages (search, debug info) come and go; opening Settings from a dashboard screen clears it.
     */
    private var settingsFromStart = false

    /** The profile or the XBOX settings were opened from the cloud's page: back goes there. */
    private var fromCloud = false

    fun navigate(to: Screen) {
        if (to == Screen.Settings) {
            if (screen == Screen.Start) settingsFromStart = true
            else if (screen.main) settingsFromStart = false
            if (screen == Screen.Start || screen.main) settings(PlatformSide.PC).place.leave()
        }
        // A console's settings open on their first tab, unless the player comes back from a screen they opened
        if (to is Screen.PsSettings || to is Screen.XboxSettings) settings(to.settingsSide!!).let { at ->
            val row = (to as? Screen.PsSettings)?.row ?: (to as? Screen.XboxSettings)?.row
            if (row != null) at.open(row) else if (screen == Screen.Start || screen == Screen.XboxCloud || screen.main) at.start()
        }
        if (to == Screen.Start || to == Screen.Home) fromCloud = false else if (screen == Screen.XboxCloud) fromCloud = true
        layer = null
        picker = null
        pickerReturn = null
        menuPath = emptyList()
        returnFocus = null
        screen = to
    }

    /** B / Back: closes the row popup, else the layer, then goes to the screen's [Screen.back]. Returns false at the root (the system handles it). */
    fun back(): Boolean {
        if (picker != null) {
            closePicker()
            return true
        }
        if (layer != null) {
            // A submenu of the context menu goes back to its parent first
            if (layer is Layer.Context && menuPath.isNotEmpty()) menuPath = MenuPath.back(menuPath)
            else closeLayer()
            return true
        }
        onPageBack?.let {
            it()
            return true
        }
        val to = when {
            screen == Screen.Settings && settingsFromStart -> Screen.Start
            fromCloud && (screen == Screen.Profile || screen is Screen.XboxSettings) -> Screen.XboxCloud
            else -> screen.back
        } ?: return false
        navigate(to)
        return true
    }

    fun openLayer(next: Layer, tracker: FocusTracker) {
        // Switching from one layer to another (also right after closing one) keeps the original return focus
        if (layer == null && returnFocus == null) {
            returnFocus = tracker.requester
            // The element a context menu belongs to stays lit behind it
            if (next is Layer.Context) tracker.hold()
        }
        layer = next
        menuPath = emptyList()
    }

    fun closeLayer() {
        layer = null
        menuPath = emptyList()
    }

    /** The focus goes to [target] instead of where it was when the layer closes (a dialog that finishes a step moves on to the next one). */
    fun returnFocusTo(target: FocusRequester) {
        returnFocus = target
    }

    /** The element to focus again once the closed layer has left the composition. */
    fun takeReturnFocus(): FocusRequester? = returnFocus.also { returnFocus = null }

    /** Told the kind of every toast shown (the shell plays its sound); the stream window's toasts stay silent over the game. */
    var onToast: ((ToastKind) -> Unit)? = null

    /**
     * A toast with an [action] keeps its existing Undo window unless a duration is supplied. Its [kind] is the caller's, else it is
     * read from the [icon] (`toastKindFor`); information by default.
     */
    fun showToast(
        text: String,
        icon: String? = null,
        action: ToastAction? = null,
        durationMs: Long = if (action != null) ToastTiming.ACTION_MS else ToastTiming.SHELL_MS,
        kind: ToastKind? = null,
    ) {
        val shown = toastKindFor(kind, icon, action != null)
        DiagLog.logToast(shown, text)
        toast = Toast(text, icon, ++toastCounter, action, durationMs, shown)
        onToast?.invoke(shown)
    }

    fun hideToast(id: Int) {
        if (toast?.id == id) toast = null
    }

    /** Runs the action of the visible toast and hides it; false when there is none. */
    fun runToastAction(): Boolean {
        val shown = toast ?: return false
        val action = shown.action ?: return false
        toast = null
        toastPress++
        action.run()
        return true
    }
}

val LocalShell = staticCompositionLocalOf<ShellState> { error("ShellState not provided") }

/**
 * What the hint bar shows for the overview's viewer: L1/R1 browse; on a [video] the player can play, Y mutes or turns the sound on
 * ([muted]), and the focused stop of the dock ([target]) decides what Left/Right (seek 5 s, volume) and A (play or pause, select) do.
 */
@androidx.compose.runtime.Immutable
data class OverviewViewerHints(val video: Boolean, val playing: Boolean = false, val muted: Boolean = false, val target: ViewerHintTarget = ViewerHintTarget.SEEK)

/** The kind of stop the viewer dock's focus is on, for its hints. */
enum class ViewerHintTarget { SEEK, PLAY, VOLUME, BUTTON }

val LocalFocusTracker = staticCompositionLocalOf<FocusTracker> { error("FocusTracker not provided") }

/**
 * Touch: opens a focusable's context menu at its bounds (root pixels) on a long press; null where no shell can show one (the stream's menu).
 * Called after the press has focused the element.
 */
val LocalContextMenuOpener = staticCompositionLocalOf<((ContextMenu, Rect?) -> Unit)?> { null }

/**
 * Whether a long press may open a context menu: the element has one and a shell takes it, and nothing else is open (a layer, the launch, the
 * portal, a result or a row popup), the same moments the Start button opens one in.
 */
internal fun longPressOpensContext(menu: ContextMenu?, shellTakesIt: Boolean, layerOpen: Boolean, busy: Boolean): Boolean =
    menu != null && shellTakesIt && !layerOpen && !busy

/** The current PC's games, e.g. for the settings that download artwork for all of them. */
val LocalLibrary = androidx.compose.runtime.compositionLocalOf<com.limelight.shell.data.Library> { com.limelight.shell.data.Library.Loading }

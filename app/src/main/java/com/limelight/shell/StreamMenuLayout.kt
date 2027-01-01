package com.limelight.shell

import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.CardCaret
import com.limelight.shell.platform.ShellText
import com.limelight.R
import com.limelight.binding.video.UpscalerStatus
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.StreamMenuHelp
import kotlin.math.floor
import com.limelight.shell.ui.FocusGap
import com.limelight.shell.ui.InsetGroupLayout
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.FocusSpacing

/**
 * The decisions of the stream menu that need no Compose: which tile of the dock a page belongs to, where the
 * focus goes when a popover closes, where the tiles, the ring and the popover with its caret sit, and how much
 * room the help texts have. Sizes are stage pixels (the 1920 x 1080 stage of docs/GUI.md); the numbers are the
 * CSS variables of prototype B (docs/prototype/delos-gui.html, `#quickmenu`), one for one.
 */

/** The tiles of the dock, in the order they appear. */
internal enum class BarItem { RESUME, KEYBOARD, OVERLAY, BRIGHTNESS, BITRATE, UPSCALER, TOUCH, MORE, DISCONNECT, QUIT }

/**
 * What the popover above the dock shows; [MAIN] is no popover (the dock alone).
 * Categories open from More; their nested controls reuse the same page navigation.
 */
internal enum class MenuPage { MAIN, MORE, INPUT, CONTROLLER, DISPLAY, VISUALS, PC, CONSOLE, KEYS, COMMANDS, OVERLAY, BRIGHTNESS, BITRATE, UPSCALER, FRAME_GEN, TOUCH, MOUSE, RUMBLE, TOUCH_RUMBLE }

/** B returns to the immediate parent: dock, More category list, or category controls. */
internal fun MenuPage.parent(): MenuPage? = when (this) {
    MenuPage.MAIN -> null
    MenuPage.KEYS, MenuPage.MOUSE -> MenuPage.INPUT
    MenuPage.COMMANDS -> MenuPage.PC
    MenuPage.RUMBLE -> MenuPage.CONTROLLER
    MenuPage.TOUCH_RUMBLE -> MenuPage.TOUCH
    MenuPage.INPUT, MenuPage.CONTROLLER, MenuPage.DISPLAY, MenuPage.VISUALS, MenuPage.PC, MenuPage.CONSOLE -> MenuPage.MORE
    else -> MenuPage.MAIN
}

/**
 * What lies over the stream while the menu shows, as the alphas of [StreamMenuLayout.GRADIENT], [StreamMenuLayout.GRADIENT_SHARP] and the
 * scrim of an open page. [shade] is 1 on most pages and 0 on those that change the picture itself ([showsStreamSharp]; owner, 2027-01-01).
 */
internal object StreamShade {
    fun gradient(shown: Float, shade: Float): Float = shown * shade
    fun sharpGradient(shown: Float, shade: Float): Float = shown * (1f - shade)
    fun scrim(shown: Float, shade: Float): Float = shown * shade
}

/**
 * The pages whose rows change the picture itself, so the menu's blur and its shade over the stream lift while they show: the Upscaler, and
 * Visuals with Ambient mode's bars (#174; DELOS for Apple `MenuPage.showsVideoSharp`).
 */
internal val MenuPage.showsStreamSharp: Boolean get() = this == MenuPage.UPSCALER || this == MenuPage.VISUALS || this == MenuPage.TOUCH || this == MenuPage.TOUCH_RUMBLE

/**
 * The tile that opens this page, directly or through More. The Bitrate slot holds the Upscaler and the Upscaler slot Frame
 * generation; the Brightness slot holds the Bitrate on a PC (brightness is a More row there) and stays Brightness on a console
 * stream, which keeps its bitrate for the session (owner, 2026-11-22). The dock keeps its nine tiles.
 */
internal fun MenuPage.barItem(): BarItem? = when (this) {
    MenuPage.MAIN -> null
    MenuPage.MORE, MenuPage.INPUT, MenuPage.CONTROLLER, MenuPage.DISPLAY, MenuPage.VISUALS, MenuPage.PC, MenuPage.CONSOLE,
    MenuPage.KEYS, MenuPage.COMMANDS, MenuPage.MOUSE, MenuPage.RUMBLE -> BarItem.MORE
    MenuPage.FRAME_GEN -> BarItem.UPSCALER
    MenuPage.TOUCH, MenuPage.TOUCH_RUMBLE -> BarItem.TOUCH
    MenuPage.OVERLAY -> BarItem.OVERLAY
    MenuPage.BRIGHTNESS -> BarItem.BRIGHTNESS
    MenuPage.BITRATE -> BarItem.BRIGHTNESS
    MenuPage.UPSCALER -> BarItem.BITRATE
}

/** The labels of the rows of More that open a page of their own (the focus returns to them). */
internal object MoreRow {
    const val KEYS = "Send keys"
    const val COMMANDS = "Commands"
    const val MOUSE = "Mouse mode"

    /** The More row that opens the platform's own keyboard ([SystemKeyboard]; the Keyboard tile is the Delos keyboard). */
    const val ANDROID_KEYBOARD = "Open Android keyboard"

    /** The More row that opens the live rumble feel page. */
    const val RUMBLE = "Rumble feel"
    const val RUMBLE_INTENSITY = "Controller rumble intensity"
    const val VIDEO_SCALE_MODE = "list_video_scale_mode"

    /** The More row that opens the frame generation page (its switch and multiplier). */
    const val FRAME_GEN = "Frame generation"

    /** A console stream's More row that presses its Create button (the dock's slot holds the Upscaler there). */
    const val CREATE = "Create"

    /** An XBOX stream's More row that presses the XBOX button. */
    const val XBOX_BUTTON = "XBOX button"

    /** A console stream's More row that mutes the microphone (shown while it is on, PsPrefs.MICROPHONE). */
    const val MICROPHONE = "Microphone"

    /** A console stream's More row that sets gyro aiming: off, while L2 is held, always. */
    const val GYRO_AIM = "Gyro aiming"

    /** A console stream's More slider rows for the gyro aiming sensitivity of each axis (shown while gyro aiming is on). */
    const val GYRO_AIM_H = "Gyro aiming left and right"
    const val GYRO_AIM_V = "Gyro aiming up and down"

    /** The More slider row for the live gyro smoothing strength (shown where the Settings row is). */
    const val GYRO = "Gyro smoothing"

    /** The help key of [GYRO] while no gyroscope source is on: it says why the row does nothing. */
    const val GYRO_DISABLED = "Gyro smoothing (disabled)"

    /**
     * Ambient mode's rows on More → Visuals (#174): its switch, then, greyed while it is off, its style, opacity, blur and Remove
     * letterboxing (#289). They apply at once and are kept like the upscaler (the profile on a PC, the PlayStation settings on a
     * console).
     */
    const val AMBIENT = "Ambient mode"
    const val AMBIENT_STYLE = "Ambient style"
    const val AMBIENT_OPACITY = "Ambient opacity"
    const val AMBIENT_BLUR = "Ambient blur"
    const val AMBIENT_REMOVE_LETTERBOX = "Ambient remove letterbox"
    val AMBIENT_ROWS = listOf(AMBIENT, AMBIENT_STYLE, AMBIENT_OPACITY, AMBIENT_BLUR, AMBIENT_REMOVE_LETTERBOX)
}

/**
 * The keyboard the More row [MoreRow.ANDROID_KEYBOARD] opens ([StreamMenuHost.systemKeyboard]), with that row's [label] and [help]:
 * Android's system keyboard; on DELOS for Linux Steam's on-screen keyboard when Steam started DELOS, else the Delos keyboard (the
 * Keyboard tile's), as a desktop has no system on-screen keyboard (DELOS-STREAM/DELOS-linux#8).
 */
enum class SystemKeyboard(@androidx.annotation.StringRes val label: Int, @androidx.annotation.StringRes val help: Int) {
    ANDROID(R.string.stream_menu_row_android_keyboard, R.string.stream_help_open_android_keyboard),
    STEAM(R.string.stream_menu_row_steam_keyboard, R.string.stream_help_open_steam_keyboard),
    DELOS(R.string.stream_menu_row_onscreen_keyboard, R.string.stream_help_open_onscreen_keyboard),
}

/** More's category rows and their existing popover sub-pages. Keys are stable, never localized. */
internal enum class MoreSection(
    @androidx.annotation.StringRes val title: Int,
    val page: MenuPage,
    val icon: String,
) {
    INPUT(R.string.stream_menu_section_input, MenuPage.INPUT, com.limelight.shell.ui.Symbols.KEYBOARD_COMMAND_KEY),
    CONTROLLER(R.string.stream_menu_section_controller, MenuPage.CONTROLLER, com.limelight.shell.ui.Symbols.JOYSTICK),
    DISPLAY(R.string.settings_tab_display, MenuPage.DISPLAY, com.limelight.shell.ui.Symbols.ZOOM_IN),
    VISUALS(R.string.stream_menu_section_visuals, MenuPage.VISUALS, com.limelight.shell.ui.Symbols.SPARKLE),
    PC(R.string.stream_menu_section_pc, MenuPage.PC, com.limelight.shell.ui.Symbols.TERMINAL),
    CONSOLE(R.string.stream_menu_section_console, MenuPage.CONSOLE, com.limelight.shell.ui.Symbols.CONSOLE_CREATE);

    val key: String = "category:${page.name}"
}

internal data class MoreMenuSection(val section: MoreSection, val rows: List<String>)

private val PcMoreSections = listOf(
    MoreMenuSection(MoreSection.DISPLAY, listOf(MenuKey.ZOOM, MenuKey.SCREEN_BRIGHTNESS)),
    MoreMenuSection(MoreSection.VISUALS, MoreRow.AMBIENT_ROWS),
    MoreMenuSection(MoreSection.CONTROLLER, listOf(MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY, MoreRow.GYRO)),
    MoreMenuSection(MoreSection.INPUT, listOf(MoreRow.MOUSE, MenuKey.TOUCH_SENSITIVITY,
        MoreRow.ANDROID_KEYBOARD, MoreRow.KEYS)),
    MoreMenuSection(MoreSection.PC, listOf(MenuKey.SEND_CLIPBOARD, MenuKey.GET_CLIPBOARD, MoreRow.COMMANDS, MenuKey.TASK_MANAGER)),
)

private val ConsoleMoreSections = listOf(
    MoreMenuSection(MoreSection.CONSOLE, listOf(MoreRow.CREATE, MoreRow.XBOX_BUTTON, MoreRow.MICROPHONE)),
    MoreMenuSection(MoreSection.DISPLAY, listOf(MoreRow.VIDEO_SCALE_MODE, MenuKey.ZOOM)),
    MoreMenuSection(MoreSection.VISUALS, MoreRow.AMBIENT_ROWS),
    MoreMenuSection(MoreSection.CONTROLLER, listOf(MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY,
        MoreRow.GYRO_AIM, MoreRow.GYRO_AIM_H, MoreRow.GYRO_AIM_V, MoreRow.GYRO)),
    MoreMenuSection(MoreSection.INPUT, listOf(MenuKey.TOUCH_SENSITIVITY)),
)

/** The same visible rows drive category visibility, rendering, entry focus and ordered navigation. */
internal fun moreMenuSections(console: Boolean, visibleRows: Set<String>): List<MoreMenuSection> =
    (if (console) ConsoleMoreSections else PcMoreSections).mapNotNull { group ->
        val rows = group.rows.filter { it in visibleRows }
        if (rows.isEmpty()) null else MoreMenuSection(group.section, rows)
    }

internal fun moreMenuSections(host: StreamMenuHost): List<MoreMenuSection> =
    moreMenuSections(host.console, buildSet {
        if (host.keyboardAndMouse) {
            add(MoreRow.KEYS)
            if (host.allowChangeMouseMode) add(MoreRow.MOUSE)
            add(MoreRow.ANDROID_KEYBOARD)
            add(MenuKey.SEND_CLIPBOARD)
            add(MenuKey.GET_CLIPBOARD)
            add(MoreRow.COMMANDS)
            add(MenuKey.TASK_MANAGER)
        }
        // A device without a touchscreen (a TV) has no use for touch sensitivity or the touch-driven zoom
        if (host.touchscreen) add(MenuKey.TOUCH_SENSITIVITY)
        // On a console stream a Kishi V3 Pro XL plays the DualSense haptics as Sensa HD frames, which the presets do not shape
        if (!(host.playStation && host.sensaPad)) add(MoreRow.RUMBLE)
        add(MoreRow.RUMBLE_INTENSITY)
        if (host.zoomAvailable) add(MenuKey.ZOOM)
        if (host.console) {
            add(if (host.playStation) MoreRow.CREATE else MoreRow.XBOX_BUTTON)
            add(MoreRow.VIDEO_SCALE_MODE)
        } else if (host.screenBrightnessAvailable) add(MenuKey.SCREEN_BRIGHTNESS)
        if (host.microphoneAvailable || host.microphoneRefused) add(MoreRow.MICROPHONE)
        if (host.gyroAimMode != null) add(MoreRow.GYRO_AIM)
        if (host.gyroAimAvailable) { add(MoreRow.GYRO_AIM_H); add(MoreRow.GYRO_AIM_V) }
        if (host.gyroSmoothingAvailable) add(MoreRow.GYRO)
        if (host.ambientAvailable) addAll(MoreRow.AMBIENT_ROWS)
    })

/**
 * The names the stream menu's tiles and rows are known by: the focus order, the help lookup ([StreamMenuHelp]) and the tests
 * use them. They are identifiers, not text: the words on screen come from the string resources.
 */
internal object MenuKey {
    const val RESUME = "Resume"
    const val KEYBOARD = "Keyboard"
    const val OVERLAY = "Overlay"
    const val BRIGHTNESS = "Brightness"
    const val BITRATE = "Bitrate"
    const val UPSCALER = "DELOS Pearl"
    const val UPSCALING = "Upscaling"
    const val SUPERSAMPLING = "Supersampling"
    const val SUPERSAMPLING_ON = "Supersampling on"
    /** The tile of DELOS Geranos; the rows of its page are known by their setting keys. */
    const val TOUCH = "Touch controls"
    const val MORE = "More"
    const val DISCONNECT = "Disconnect"
    const val QUIT_GAME = "Quit game"
    const val SCREEN_BRIGHTNESS = "Screen brightness"
    const val TOUCHSCREEN_MODE = "Touchscreen mode"
    const val APPLY_BITRATE = "Apply bitrate"
    const val APPLY = "Apply"
    const val ENABLED = "Enabled"
    const val MODE = "Mode"
    const val SUPERSAMPLING_QUALITY = "Supersampling quality"
    const val SHARPNESS = "Sharpness"
    const val NEURAL_MODEL = "Neural model"
    const val FRAME_GEN_ON = "Frame generation on"
    const val MULTIPLIER = "Multiplier"
    const val LOCAL_MOUSE_CURSOR = "Local mouse cursor"
    const val SEND_CLIPBOARD = "Send clipboard"
    const val GET_CLIPBOARD = "Get clipboard"
    const val TASK_MANAGER = "Task manager"
    const val ZOOM = "Zoom"
    const val TOUCH_SENSITIVITY = "Touch sensitivity"
    const val OVERLAY_ON = "Overlay on"
    const val OVERLAY_MODE = "Overlay mode"
    const val OVERLAY_SIZE = "Overlay size"
}

/**
 * How many presses of the Overlay cycle (Full → Compact → Off → Full, [StreamMenuHost.toggleOverlay]) take the statistics from [on] /
 * [compact] to [wantOn] / [wantCompact]: the Overlay page's rows go through the cycle, so every host keeps its one way of switching them.
 * Off is one state whatever [compact] says.
 */
internal fun overlayPresses(on: Boolean, compact: Boolean, wantOn: Boolean, wantCompact: Boolean): Int {
    fun step(on: Boolean, compact: Boolean) = if (!on) 0 else if (compact) 2 else 1
    return Math.floorMod(step(wantOn, wantCompact) - step(on, compact), 3)
}

/** The More page's Gyro smoothing row: shown where the motion settings are, usable while a gyroscope source is on. */
internal fun gyroSmoothingShown(sdk: Int, hasDeviceSensors: Boolean): Boolean =
    com.limelight.shell.settings.SettingsCapabilities.motionHiddenKeys(sdk, hasDeviceSensors).let { "seekbar_gyro_smoothing" !in it }

/** The help key of the Gyro smoothing row. */
internal fun gyroSmoothingHelpKey(enabled: Boolean): String = if (enabled) MoreRow.GYRO else MoreRow.GYRO_DISABLED

/** The row of the parent page that opened this page (by its label), or null when the dock's tile did. */
internal fun MenuPage.openedByRow(): String? = when (this) {
    MenuPage.INPUT -> MoreSection.INPUT.key
    MenuPage.CONTROLLER -> MoreSection.CONTROLLER.key
    MenuPage.DISPLAY -> MoreSection.DISPLAY.key
    MenuPage.VISUALS -> MoreSection.VISUALS.key
    MenuPage.PC -> MoreSection.PC.key
    MenuPage.CONSOLE -> MoreSection.CONSOLE.key
    MenuPage.KEYS -> MoreRow.KEYS
    MenuPage.COMMANDS -> MoreRow.COMMANDS
    MenuPage.MOUSE -> MoreRow.MOUSE
    MenuPage.RUMBLE -> MoreRow.RUMBLE
    MenuPage.TOUCH_RUMBLE -> GeranosPrefs.FEEL
    else -> null
}

/** Where the menu goes after a page closes: the [page] to show and what gets the focus there. */
internal data class PageExit(val page: MenuPage, val focusCircle: BarItem?, val focusRow: String?)

/**
 * B (or the back chevron) on [page]: one level up, to the row that opened it or to its tile on the dock.
 * Null on the dock itself: there B resumes the stream.
 */
internal fun pageAfterBack(page: MenuPage): PageExit? {
    val parent = page.parent() ?: return null
    return if (parent == MenuPage.MAIN) PageExit(parent, page.barItem(), null)
        else PageExit(parent, null, page.openedByRow())
}

/** A tap outside the popover: the whole popover closes and its tile gets the focus. Null when none is open. */
internal fun pageAfterDismiss(page: MenuPage): PageExit? =
    if (page == MenuPage.MAIN) null else PageExit(MenuPage.MAIN, page.barItem(), null)

/** What a tap outside the menu's own controls does. */
internal enum class OutsideTap { NONE, CLOSE_POPOVER, CLOSE_MENU }

/** The popover closes if one is open, else the menu closes like Resume; nothing while the menu is already closing. */
internal fun outsideTapAction(page: MenuPage, closing: Boolean): OutsideTap = when {
    closing -> OutsideTap.NONE
    page == MenuPage.MAIN -> OutsideTap.CLOSE_MENU
    else -> OutsideTap.CLOSE_POPOVER
}

internal object StreamMenuLayout {
    /**
     * The reference stage every number below is measured on. The dock is a 1920-pixel-wide box centered on the real stage
     * and anchored to its bottom edge, so [STAGE_HEIGHT] only fixes where [DOCK_TOP] and [POPOVER_BOTTOM] lie relative to
     * that edge; the height of the real stage ([StageMetrics.stageHeight]) only limits how tall a popover may grow.
     */
    const val STAGE_WIDTH = 1920f
    const val STAGE_HEIGHT = 1080f

    /** The share of its font size that an average character of Figtree is wide (the model of the help fit tests). */
    const val AVERAGE_CHAR_WIDTH = .5f

    // The tiles: 9 x 150 + 8 x 44 = 1702, 109 left and right; the gap keeps the focused tile's ring 8 px clear of its neighbours
    // (docs/GUI.md, "Focus spacing": [TILES])
    const val TILE = 150f
    const val TILE_RADIUS = 42f
    const val TILE_GAP = 44f
    const val TILE_ICON = 64f
    const val TILES_WIDTH = 9 * TILE + 8 * TILE_GAP
    const val TILES_LEFT = (STAGE_WIDTH - TILES_WIDTH) / 2f
    const val FOCUS_SCALE = 1.12f
    const val ICON_FOCUS_SCALE = 1.04f

    /** The gold ring around the focused tile: a 186 box (the tile at 1.12 is 168, plus 9 on each side). */
    const val RING = 186f
    const val RING_RADIUS = 56f
    const val RING_WIDTH = 4f

    /** The tiles' focus spacing: the ring's 4 px band lies inside the [RING] box around the scaled tile. */
    val TILES = FocusGap(FocusLook(FOCUS_SCALE, outset = (RING - TILE * FOCUS_SCALE) / 2f - RING_WIDTH, band = RING_WIDTH, ringScales = false), TILE, TILE_GAP)

    // Labels, pills and the caption
    const val LABEL_SIZE = 24f
    const val LABEL_LINE_HEIGHT = 1.2f
    const val LABEL_GAP = 24f

    /**
     * How far a focused tile's label slides down with its growth (on the tile's focus timing, without overshoot): the ring, [ring] around
     * the [tile], keeps the focus air ([FocusSpacing.AIR]) from it; 18 px for the full-size dock.
     */
    fun labelFocusShift(tile: Float, ring: Float): Float = Breathing.labelSlide(LABEL_GAP - (ring - tile) / 2f)
    val LABEL_FOCUS_SHIFT = labelFocusShift(TILE, RING)
    const val PILL_HEIGHT = 34f
    const val PILL_SIZE = 19f
    const val PILL_PADDING_X = 15f
    const val PILL_RIGHT = -12f
    const val PILL_TOP = -14f
    const val CAPTION_SIZE = 28f
    const val CAPTION_LINE_HEIGHT = 1.4f
    const val CAPTION_WIDTH = 1100f
    const val CAPTION_GAP = 26f

    /** The caption's box is this many lines tall at the current text scale: it never grows, nothing scrolls. */
    const val CAPTION_LINES = 3

    // The dock: the title block above the tiles, the tiles, the caption; it sinks while a popover is open
    const val DOCK_TOP = 628f
    const val DOCK_SHIFT = 160f
    const val HEAD_BOTTOM = 46f
    const val HEAD_GAP = 22f
    const val HINTS_GAP = 12f
    const val HINTS_ROW_GAP = 32f
    const val TITLE_SIZE = 36f
    const val TITLE_LINE_HEIGHT = 1.15f
    const val HINT_SIZE = 24f
    const val HINT_GLYPH_SIZE = 44

    /** The room of a tile's label under the tiles' top: its line's middle. */
    private const val LABEL_MIDDLE = TILE + LABEL_GAP + LABEL_SIZE * .6f

    /**
     * How far the gradient under the menu starts higher than on 16:9, a share of the stage's height: its stops are shares of that height, but
     * the dock keeps its size, so on a lower stage, or lifted from the bottom edge, its labels would stand on a brighter part. With
     * their middle at the same share of the gradient everywhere they read over a white picture on every shape (C3). [tilesTop]: stage px.
     */
    fun gradientRise(stageHeight: Float, tilesTop: Float): Float =
        ((DOCK_TOP + LABEL_MIDDLE) / STAGE_HEIGHT - (tilesTop + LABEL_MIDDLE) / stageHeight).coerceIn(0f, .3f)

    /** The menu's gradient over the stream, from the top down: (share of the height, alpha); [gradientRise] moves all but the last up. */
    val GRADIENT = listOf(.34f to 0f, .48f to .22f, .66f to .55f, .84f to .80f, 1f to .90f)

    /** The same on a page that changes the picture itself ([showsStreamSharp]): only the ground of the tiles and their labels. */
    val GRADIENT_SHARP = listOf(.70f to 0f, .84f to .50f, 1f to .85f)

    /** The shade under the title block ([StreamMenuDock]'s head): how far it reaches past the block at the sides and above and below, and its strength. */
    const val HEAD_SHADE_X = 620f
    const val HEAD_SHADE_Y = 300f
    const val HEAD_SHADE_ALPHA = .56f

    /** A long game name stops here (one line, ellipsis) instead of running over the HUD. */
    const val TITLE_MAX_WIDTH = 900f

    // The popover: a frosted card with a caret on its bottom edge, pointing at the tile that opened it
    const val POPOVER_RADIUS = 44f
    const val POPOVER_PADDING_X = 40f
    const val POPOVER_PADDING_Y = 30f
    const val POPOVER_PADDING_BOTTOM = 24f
    const val POPOVER_HEAD_HEIGHT = 64f
    /** A page header with a second line under its title (DELOS Tide: Frame generation and the Beta badge). */
    const val POPOVER_SUBTITLE_EXTRA = 34f
    // The card's height limit (popoverMaxHeight) is derived below from the margin.
    const val POPOVER_HEAD_GAP = 20f
    const val POPOVER_GAP_AFTER_HEAD = 12f
    const val POPOVER_HELP_GAP = 18f
    const val POPOVER_TITLE_SIZE = 30f
    const val CARET_WIDTH = CardCaret.WIDTH
    const val CARET_HEIGHT = CardCaret.DEPTH

    /** The popover's box ends here above the bottom of the stage: card bottom 734, caret tip about 13 above the sunk tile's ring. */
    const val POPOVER_BOTTOM = 322f

    /** The caret keeps this far from the card's corners. */
    const val CARET_MIN_INSET = 72f
    const val POPOVER_HIDDEN_SCALE = .86f

    /**
     * Both statistics overlays keep this stage margin (plus safe insets) from the screen edges next to them; the Compact notch keeps
     * it from the sides only and hangs from the top edge (owner, 2026-12-06).
     */
    const val STATS_EDGE_INSET = 46f
    const val STATS_COMPACT_HEIGHT = 64f

    /** The Compact notch in two lines on narrow stages ([compactStatsFit]): 6 + two 52 px lines + 4, bottom corners 40. */
    const val STATS_COMPACT_TWO_LINE_HEIGHT = 114f
    const val STATS_COMPACT_TWO_LINE_RADIUS = 40f

    /** The Compact notch's backdrop blur radius, stage pixels (owner, 2026-12-06; was 20). */
    const val STATS_COMPACT_BLUR = 10f

    /** Full's width at text scale 1 (it grows with the text), and its height rolled up over the menu: 12 px padding, its header line (the 27 px drawn FPS) and 12 px. */
    const val STATS_FULL_WIDTH = 660f
    const val STATS_FULL_HEADER_HEIGHT = 56f

    /** The Screenshot button: a 96 px pill whose content (30 px padding, 44 px symbol, 18 px gap, its word, 36 px padding) sets its width. */
    const val CAMERA_HEIGHT = 96f
    const val CAMERA_CHROME_WIDTH = 30f + 44f + 18f + 36f

    /** The Screenshot button keeps this far from everything else on the stage: its focus ring (5 px gap and 5 px band) lies there. */
    const val CAMERA_AIR = 10f

    /** The Screenshot button's bottom edge lies this far above the tiles (owner, 2026-12-05: a little higher than the name's 46). */
    const val CAMERA_GAP = 52f

    /**
     * The button's round right end reaches this far past the last tile's right edge: a semicircle touches the edge at one point only and
     * reads as set in next to the tile's long straight side. Flush (both at x 1810 on the Odin) looked too far left (owner, 2026-12-05).
     */
    const val CAMERA_OPTICAL_OVERHANG = 6f

    /**
     * The ONE margin of the popover: the card keeps it from the stage's left, right and top edges. 120 is the gap
     * the rightmost popover (More, centered on its tile: its right edge is at 1800) already had to the stage's right
     * edge; the height limit gives a too-tall card the same gap to the top. It clears the Compact statistics pill at the top edge
     * (bottom edge 110, [compactStatsBottom]) by 10, so the pill can stay over the open menu ([compactStatsClearOfMenu]).
     */
    const val POPOVER_MARGIN = 120f
    const val POPOVER_MIN_LEFT = POPOVER_MARGIN
    const val POPOVER_MAX_RIGHT = STAGE_WIDTH - POPOVER_MARGIN

    /** The card's bottom edge (the caret excluded) above the stage's bottom: it does not depend on the stage's height. */
    const val POPOVER_CARD_BOTTOM_INSET = POPOVER_BOTTOM + CARET_HEIGHT

    // Rows of a page
    const val ROW_HEIGHT = 72f
    const val ROW_RADIUS = 28f
    const val ROW_GAP = 8f
    const val ROW_SIZE = 25f
    const val ROW_ICON = 32f
    const val ROW_ICON_COLUMN = 56f
    const val ROW_COLUMN_GAP = 14f
    const val ROW_PADDING_START = 22f
    const val ROW_PADDING_END = 28f
    const val ROW_RING = 3f
    const val CHOICE_VALUE_MIN_WIDTH = 170f
    const val NUMBER_MIN_WIDTH = 104f
    const val SWITCH_WIDTH = 78f
    const val SWITCH_HEIGHT = 44f
    const val SLIDER_WIDTH = 240f
    const val SLIDER_HEIGHT = 12f
    const val KNOB = 32f
    const val HELP_SIZE = 24f
    const val HELP_LINE_HEIGHT = 1.4f

    /** The soft tint under the tiles and the extra one under an open popover. */
    const val SCRIM_POPOVER_ALPHA = .22f

    /**
     * Where the menu draws no live glass (a TV, no live blur; else its glass is G1's, [LocalStreamGlass]): these dark undercoats stand in
     * for the glass so the tiles and the card stay readable on a bright picture; the prototype's own tint and white gradients are drawn
     * over them unchanged.
     */
    const val TILE_BACKING_ALPHA = .28f
    const val CARD_BACKING_ALPHA = .30f

    /**
     * A TV's undercoat of a tile (owner, 2026-11-30): a TV has no blur anywhere, so its tiles are nearly solid and stay readable
     * on any picture.
     */
    const val TILE_BACKING_ALPHA_TV = .78f

    /** The undercoat of a tile on this device. */
    fun tileBackingAlpha(): Float = if (com.limelight.shell.ui.TvLook.on) TILE_BACKING_ALPHA_TV else TILE_BACKING_ALPHA
}

/**
 * Where the dock's tiles, its ring and the popover sit on a stage [width] stage pixels across. On a stage 1920 across or wider that is not
 * compact this is the prototype's 1920-wide dock ([Standard]: 150 px tiles 40 px apart, centred, the popover 120 px from the sides). A
 * compact stage, and any stage narrower than 1920 ([forStage]), is narrower than the dock: the tiles, their gaps, labels, ring and caption keep the prototype's sizes and the
 * row scrolls sideways instead ([scrollMax], [dockScrollFor]), starting [COMPACT_SIDE] from the left edge; the dock sits lower (the
 * caption ends 48 px above the bottom) and the popover gets the margin of 48 on the sides and above, so it keeps the room a short stage
 * has.
 *
 * [items] are the tiles the row shows, in order: a PC's nine ([PC_ITEMS]), a PlayStation stream's eight ([PLAYSTATION_ITEMS]), and Touch on a
 * touchscreen. The row is laid out for them: centred as the nine are, or scrolling as far as they reach. A tenth tile does not fit the
 * prototype's dock: there the tiles, gaps, icons and ring get smaller together until the row is as wide as nine ([scale], L12).
 */
internal class DockGeometry(
    val width: Float,
    /** The popover's distance from the stage's left and right edges, and from its top edge where that is not [topMargin]. */
    val margin: Float,
    val compact: Boolean,
    /** The stage's height: a low compact stage sets the two button hints side by side. */
    height: Float = StreamMenuLayout.STAGE_HEIGHT,
    val items: List<BarItem> = PC_ITEMS,
    /** The lines the tiles' labels take (1 or 2, [DockLabels.fit]): the caption and a compact dock's height leave room for them. */
    val labelLines: Int = 1,
    /** The tallest card's distance from the stage's top edge (StatsLayout.swift · tallestCardTop). */
    val topMargin: Float = margin,
    /** How far the whole dock and its card stand higher than on the prototype: a TV's title-safe frame under them ([forStage]). */
    val lift: Float = 0f,
    /** The stage's smallest text where it is above the labels' and the help's 24 (a small panel), stage px: they are drawn that large. */
    textFloor: Float = 0f,
) {
    private val c = StreamMenuLayout

    /** The size of the tiles against the prototype's. */
    val scale = if (compact) 1f else tileScale(items.size)
    val tile = c.TILE * scale
    val gap = c.TILE_GAP * scale

    /** The size the tiles' labels, the popover's help and the caption are drawn at ([com.limelight.shell.ui.StageMetrics.textPx]). */
    val labelSize = maxOf(c.LABEL_SIZE, textFloor)
    val helpSize = maxOf(c.HELP_SIZE, textFloor)

    val tilesWidth = items.size * tile + (items.size - 1) * gap
    val tileRadius = c.TILE_RADIUS * scale
    val icon = c.TILE_ICON * scale
    val ring = c.RING * scale
    val ringRadius = c.RING_RADIUS * scale

    /** How far the row can scroll: the tiles and the two side margins less the stage's width; 0 where they fit (every shape but the compact one). */
    val scrollMax = if (compact) (tilesWidth + 2f * COMPACT_SIDE - width).coerceAtLeast(0f) else 0f
    val scrolls = scrollMax > 0f

    /** The first tile's left edge in the row (which is the stage while the row does not scroll): centred, or the side margin of a scrolling row. */
    val tilesLeft = if (scrolls) COMPACT_SIDE else (width - tilesWidth) / 2f

    /** The row as wide as it scrolls: the stage's width where it does not. */
    val rowWidth = if (scrolls) tilesWidth + 2f * COMPACT_SIDE else width

    /**
     * The A / B hints above the tiles stand in one line instead of one above the other on a compact stage under [LOW_STAGE] high: the
     * game's name above them then stays clear of the compact statistics line at the top.
     */
    val hintsInRow = compact && height < LOW_STAGE

    /** The ring's top edge relative to the tiles' top edge (negative: it reaches above the tile). */
    val ringTop = (tile - ring) / 2f
    val popoverMinLeft = margin
    val popoverMaxRight = width - margin
    val captionWidth = if (compact) minOf(c.CAPTION_WIDTH, width - 2f * margin) else c.CAPTION_WIDTH

    /** The tile's label under it on a compact stage: its gap and its [labelLines] lines. */
    private val label = c.LABEL_GAP + labelSize * c.LABEL_LINE_HEIGHT * labelLines

    /** The dock's height: the box its tiles hang from, its bottom edge on the stage's. The caption ends [margin] above the bottom on a compact stage. */
    val dockHeight = if (compact) tile + label + c.CAPTION_GAP + 8f + captionHeight() + margin else c.STAGE_HEIGHT - c.DOCK_TOP + lift

    /**
     * Whether the sunk dock (a popover is open) keeps the labels under its tiles. A compact stage under [LOW_STAGE] high needs their
     * room for the card (two rows would show otherwise): the labels fade out there and the tiles sink that much further.
     */
    val sunkLabels = !(compact && height < LOW_STAGE)

    /** How far the dock sinks while a popover is open: the tiles end up with their label (or, without it, themselves) 48 px above the bottom on a compact stage. */
    val dockShift = if (compact) dockHeight - (tile + (if (sunkLabels) label else 0f) + margin) else c.DOCK_SHIFT

    /** The popover's box ends here above the stage's bottom edge: the sunk dock's ring top and the caret's gap to it. */
    val popoverBottom = if (compact) dockHeight - dockShift - ringTop + 12f else c.POPOVER_BOTTOM + lift

    val popoverCardBottomInset = popoverBottom + c.CARET_HEIGHT

    companion object {
        /** A PC's row without a touchscreen (before [Standard], which is laid out for it). */
        val PC_ITEMS: List<BarItem> = BarItem.entries - BarItem.TOUCH

        val Standard = DockGeometry(StreamMenuLayout.STAGE_WIDTH, StreamMenuLayout.POPOVER_MARGIN, compact = false)

        /** The size of [count] tiles that keep to the width of nine, against the prototype's. */
        fun tileScale(count: Int): Float = minOf(1f, StreamMenuLayout.TILES_WIDTH / (count * StreamMenuLayout.TILE + (count - 1) * StreamMenuLayout.TILE_GAP))

        private fun scrolling(stage: com.limelight.shell.ui.StageMetrics) =
            stage.shape == com.limelight.shell.ui.StageShape.COMPACT || stage.stageWidth < StreamMenuLayout.STAGE_WIDTH

        /** The distance between two neighbouring tiles' centres in a row of [count] on [stage]. */
        fun pitch(stage: com.limelight.shell.ui.StageMetrics, count: Int): Float = DockLabels.PITCH * if (scrolling(stage)) 1f else tileScale(count)

        /** A PlayStation stream's row: a console takes no keyboard, so that tile is not in it. */
        val PLAYSTATION_ITEMS: List<BarItem> = PC_ITEMS - BarItem.KEYBOARD

        /** The prototype's dock with a PlayStation stream's row. */
        val PlayStation = DockGeometry(StreamMenuLayout.STAGE_WIDTH, StreamMenuLayout.POPOVER_MARGIN, compact = false, items = PLAYSTATION_ITEMS)

        /**
         * The tiles of this stream's row: a console's has no Keyboard; a device that cannot run the upscaler (a TV) has no Upscaler tile
         * (the Bitrate slot) and one without frame generation no Frame generation tile (the Upscaler slot). Only a
         * touchscreen has [touch], the tile of DELOS Geranos. An [inputOnly] stream has no picture tiles and no Quit ([StreamMenuHost.inputOnly]), one with [leavingQuits] no Disconnect ([StreamMenuHost.leavingQuits]).
         */
        fun items(console: Boolean, upscaler: Boolean = true, frameGen: Boolean = true, touch: Boolean = false, inputOnly: Boolean = false, leavingQuits: Boolean = false): List<BarItem> =
            BarItem.entries.filter {
                !(console && it == BarItem.KEYBOARD) && (upscaler || it != BarItem.BITRATE) && (frameGen || it != BarItem.UPSCALER) && (touch || it != BarItem.TOUCH) &&
                    !(inputOnly && it in PICTURE_AND_QUIT) && !(leavingQuits && it == BarItem.DISCONNECT)
            }

        private val PICTURE_AND_QUIT = setOf(BarItem.OVERLAY, BarItem.BRIGHTNESS, BarItem.BITRATE, BarItem.UPSCALER, BarItem.QUIT)

        /**
         * The dock of this stage for the row's [items]: the prototype's where the stage is the prototype's 1920 across or wider, else the
         * scrolling one of a compact stage. A standard or tall stage can be narrower than 1920 (Retroid Pocket 5 1786, Odin 2 Mini 1624,
         * Retroid Pocket 4 Pro 1504): the 1920-wide dock would hang its last tiles and its popovers off the right edge there.
         */
        fun forStage(
            stage: com.limelight.shell.ui.StageMetrics, console: Boolean = false, items: List<BarItem> = items(console), labelLines: Int = 1,
        ): DockGeometry {
            val floor = stage.textPx(0f).let { if (it > StreamMenuLayout.LABEL_SIZE) it else 0f }
            // A TV: the dock on the whole stage, so its cards may stand anywhere between the margins inside its frame; its caption keeps
            // [FRAME_AIR] above the frame's bottom (StreamDock.swift · lift)
            if (stage.frame != com.limelight.shell.ui.StageInsets.None && stage.shape != com.limelight.shell.ui.StageShape.COMPACT) {
                val c = StreamMenuLayout
                val caption = c.TILE + c.LABEL_GAP + stage.textPx(c.LABEL_SIZE) * c.LABEL_LINE_HEIGHT * labelLines + c.CAPTION_GAP + 8f + captionHeight()
                return DockGeometry(
                    stage.stageWidth, c.POPOVER_MARGIN + stage.frame.left, compact = false, items = items, labelLines = labelLines,
                    topMargin = maxOf(c.POPOVER_MARGIN, stage.frame.top + c.POPOVER_MARGIN / 2f),
                    lift = (caption + stage.frame.bottom + FRAME_AIR - (c.STAGE_HEIGHT - c.DOCK_TOP)).coerceAtLeast(0f), textFloor = floor,
                )
            }
            if (!scrolling(stage)) return when {
                labelLines != 1 || floor > 0f ->
                    DockGeometry(StreamMenuLayout.STAGE_WIDTH, StreamMenuLayout.POPOVER_MARGIN, compact = false, items = items, labelLines = labelLines, textFloor = floor)
                items == PC_ITEMS -> Standard
                items == PLAYSTATION_ITEMS -> PlayStation
                else -> DockGeometry(StreamMenuLayout.STAGE_WIDTH, StreamMenuLayout.POPOVER_MARGIN, compact = false, items = items)
            }
            return DockGeometry(
                stage.stageWidth, COMPACT_MARGIN, compact = true, height = stage.stageHeight, items = items, labelLines = labelLines, textFloor = floor,
            )
        }

        /** Between the dock's caption and the bottom of a TV's title-safe frame. */
        const val FRAME_AIR = 16f

        /** A compact stage: the popover's margin, which is also the least margin of everything else. */
        const val COMPACT_MARGIN = com.limelight.shell.ui.Compact.MARGIN

        /**
         * A compact stage: the first tile's distance from the left edge with the row at its start (and the last one's from the right edge
         * at its end). The ring is 18 px outside the tile and its glow 62 px outside the ring: 80 keeps all of it on the screen.
         */
        const val COMPACT_SIDE = 80f

        /** The focused tile keeps this far from the stage's edges while the row can still scroll: the 40 px gap and 110 px of the next tile. */
        const val FOCUS_MARGIN = 150f

        /** The fade at an edge where the row goes on, from the stage's edge: it ends before the focused tile's ring (132 px from the edge). */
        const val FADE = 80f

        /** A compact stage lower than this sets the hints side by side ([hintsInRow]) and sinks the dock without its labels ([sunkLabels]). */
        const val LOW_STAGE = 800f

        /** The scroll area's room above the tiles: the ring, its glow and the On pill (the area's layer would cut what reaches further). */
        const val ROOM_TOP = 110f
    }
}

/** The dock's geometry of the stage the menu is shown on ([DockGeometry.forStage]); provided by [StreamMenuRoot]. */
internal val LocalDockGeometry = androidx.compose.runtime.staticCompositionLocalOf { DockGeometry.Standard }

/** The left edge of [item]'s tile in the row, stage pixels (on the stage: less the row's scroll): by its place among the row's tiles. */
internal fun tileLeft(item: BarItem, g: DockGeometry = DockGeometry.Standard): Float = g.tilesLeft + g.items.indexOf(item) * (g.tile + g.gap)

/** The horizontal center of [item]'s tile in the row. */
internal fun tileCenterX(item: BarItem, g: DockGeometry = DockGeometry.Standard): Float = tileLeft(item, g) + g.tile / 2f

/** The left edge of the ring's box around [item]'s tile. */
internal fun ringLeft(item: BarItem, g: DockGeometry = DockGeometry.Standard): Float = tileCenterX(item, g) - g.ring / 2f

/**
 * The scroll of a compact stage's row (stage pixels, 0 to [DockGeometry.scrollMax]) that shows the focused [item], coming from [scroll]:
 * it moves only as far as it must to keep the tile [DockGeometry.FOCUS_MARGIN] from both edges of the stage, so the tile, its ring and
 * glow are whole and the next tile peeks in; at the ends of the row it stops, the first and the last tile [DockGeometry.COMPACT_SIDE]
 * from the edge. The focus drives the real row the same way (a margin bring-into-view); this is what it settles on.
 */
internal fun dockScrollFor(item: BarItem, scroll: Float, g: DockGeometry): Float {
    if (!g.scrolls) return 0f
    val left = tileLeft(item, g)
    val right = left + g.tile
    val margin = DockGeometry.FOCUS_MARGIN
    return when {
        left - margin < scroll -> left - margin
        right + margin > scroll + g.width -> right + margin - g.width
        else -> scroll
    }.coerceIn(0f, g.scrollMax)
}

/** The ring's top edge relative to the tiles' top edge (negative: it reaches above the tile). */
internal const val RING_TOP = (StreamMenuLayout.TILE - StreamMenuLayout.RING) / 2f

/** The popover's width: wide enough for its rows. More and the pages it opens share one width. */
internal fun popoverWidth(page: MenuPage, g: DockGeometry = DockGeometry.Standard): Float {
    val natural = when (page) {
        MenuPage.MAIN -> 0f
        MenuPage.BRIGHTNESS -> 780f
        MenuPage.OVERLAY -> 860f
        MenuPage.BITRATE -> 860f
        MenuPage.UPSCALER -> 980f
        MenuPage.MORE, MenuPage.INPUT, MenuPage.CONTROLLER, MenuPage.DISPLAY, MenuPage.VISUALS, MenuPage.PC, MenuPage.CONSOLE,
        MenuPage.KEYS, MenuPage.COMMANDS, MenuPage.MOUSE, MenuPage.RUMBLE, MenuPage.TOUCH, MenuPage.TOUCH_RUMBLE -> 920f
        MenuPage.FRAME_GEN -> 860f
    }
    // A stage narrower than the card keeps its margins and the card gets what is left
    return minOf(natural, g.popoverMaxRight - g.popoverMinLeft)
}

/** The card's left edge: centered on [anchorX] (the center of the tile that opened it), [StreamMenuLayout.POPOVER_MIN_LEFT] to [StreamMenuLayout.POPOVER_MAX_RIGHT]. */
internal fun popoverLeft(anchorX: Float, width: Float, g: DockGeometry = DockGeometry.Standard): Float =
    (anchorX - width / 2f).coerceIn(g.popoverMinLeft, (g.popoverMaxRight - width).coerceAtLeast(g.popoverMinLeft))

/** The caret's center from the card's left edge: the anchor kept [StreamMenuLayout.CARET_MIN_INSET] from both corners. */
internal fun caretCenterX(anchorX: Float, left: Float, width: Float): Float =
    (anchorX - left).coerceIn(StreamMenuLayout.CARET_MIN_INSET, (width - StreamMenuLayout.CARET_MIN_INSET).coerceAtLeast(StreamMenuLayout.CARET_MIN_INSET))

/** Where the popover of a page sits, stage pixels: the card's left edge, its width, and the caret's center from the left edge. */
internal data class PopoverPlacement(val left: Float, val width: Float, val caretX: Float)

/** The popover of [page] above its tile where that is on the stage: the row's [scroll] (a compact stage's) moves the tile and the caret with it. */
internal fun popoverPlacement(page: MenuPage, g: DockGeometry = DockGeometry.Standard, scroll: Float = 0f): PopoverPlacement? {
    val item = page.barItem() ?: return null
    val anchor = tileCenterX(item, g) - scroll
    val width = popoverWidth(page, g)
    val left = popoverLeft(anchor, width, g)
    return PopoverPlacement(left, width, caretCenterX(anchor, left, width))
}

/**
 * Whether a compact stage's open card covers the game's name and the A / B hints above the dock (they lie beside the card's lower part
 * once the dock has sunk): the card from [cardLeft] to [cardRight] comes within [air] of the block from [headLeft] to [headRight].
 * The block fades out while it does.
 */
internal fun dockHeadCovered(cardLeft: Float, cardRight: Float, headLeft: Float, headRight: Float, air: Float = 24f): Boolean =
    cardLeft < headRight + air && cardRight > headLeft - air

/** The top edge of the dock's head (the game's name over the A / B hints, [StreamMenuLayout.HEAD_BOTTOM] above the tiles) on a stage [stageHeight] high. */
internal fun dockHeadTop(stageHeight: Float, g: DockGeometry, /** The cloud's hours stand over the name. */ hours: Boolean = false): Float {
    val c = StreamMenuLayout
    val hints = if (g.hintsInRow) c.HINT_GLYPH_SIZE.toFloat() else 2f * c.HINT_GLYPH_SIZE + c.HINTS_GAP
    return stageHeight - g.dockHeight - c.HEAD_BOTTOM - (c.TITLE_SIZE * c.TITLE_LINE_HEIGHT + c.HEAD_GAP + hints) - if (hours) com.limelight.shell.xbox.StreamHoursLayout.run { RING + OVER_NAME } else 0f
}

/**
 * The bottom edge of the Compact statistics notch, which hangs from the stage's safe top ([safeTop]), drawn at [scale] (the overlay's
 * size, [StatsSize.scale]): its own stage is zoomed, so its height grows and the safe inset stays the same distance.
 */
internal fun compactStatsBottom(safeTop: Float, scale: Float): Float = safeTop + StreamMenuLayout.STATS_COMPACT_HEIGHT * scale

/**
 * Whether the Compact statistics notch stays in view over the open stream menu (owner, 2026-12-05): only where it touches no part of
 * the menu: it ends above the tallest popover card ([DockGeometry.topMargin] below the stage's top) and above the dock's head
 * ([dockHeadTop]). It hides where it would not fit (a deep cutout at the top, a short stage).
 */
internal fun compactStatsClearOfMenu(safeTop: Float, stageHeight: Float, g: DockGeometry, scale: Float): Boolean {
    val bottom = compactStatsBottom(safeTop, scale)
    return bottom < g.topMargin && bottom < dockHeadTop(stageHeight, g)
}

/**
 * Whether Full statistics in the top-left corner, rolled up to their header ([statsMenuBox]), stay in view over the open stream menu:
 * like the Compact notch ([compactStatsClearOfMenu]), only where the header ends above the tallest popover card ([DockGeometry.topMargin]
 * below the stage's top) and above the dock's head. A compact stage's card reaches 48 px from the top, so Full hides there.
 */
internal fun fullStatsClearOfMenu(safe: com.limelight.shell.ui.StageInsets, stageWidth: Float, stageHeight: Float, g: DockGeometry, scale: Float): Boolean {
    val bottom = statsMenuBox(compact = false, safe, stageWidth, scale).bottom
    return bottom < g.topMargin && bottom < dockHeadTop(stageHeight, g)
}

/** A box on the stage, stage pixels. */
internal data class StageBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** Whether it comes within [air] of [other]. */
    fun near(other: StageBox, air: Float = 0f): Boolean =
        left < other.right + air && right > other.left - air && top < other.bottom + air && bottom > other.top - air

    fun shifted(dx: Float, dy: Float) = StageBox(left + dx, top + dy, right + dx, bottom + dy)
}

/**
 * Where the statistics overlay that stays over the open menu lies on a stage [stageWidth] across with the stream window's [safe] insets:
 * the Compact notch across the top, or Full in the top-left corner rolled up to its header. The overlay is drawn at [scale] (its size,
 * [StatsSize.scale]) on a zoomed stage: its insets and sizes grow by [scale], the window's safe insets stay.
 */
internal fun statsMenuBox(compact: Boolean, safe: com.limelight.shell.ui.StageInsets, stageWidth: Float, scale: Float): StageBox {
    val c = StreamMenuLayout
    val inset = c.STATS_EDGE_INSET * scale
    val left = inset + safe.left
    return if (compact) StageBox(left, safe.top, stageWidth - inset - safe.right, compactStatsBottom(safe.top, scale))
    else StageBox(left, inset + safe.top, left + c.STATS_FULL_WIDTH * scale, inset + safe.top + c.STATS_FULL_HEADER_HEIGHT * scale)
}

/**
 * The Screenshot button on the dock's box ([DockGeometry.width] across, centred on the stage; [stageHeight] high), [width] wide (owner,
 * 2026-12-05): its right end on the last tile's right edge (a scrolling row's at its end; optically, [StreamMenuLayout.CAMERA_OPTICAL_OVERHANG]
 * past it), its bottom edge [StreamMenuLayout.CAMERA_GAP] above the tiles; it sinks with the dock by [shift].
 */
internal fun screenshotButtonBox(g: DockGeometry, stageHeight: Float, width: Float, shift: Float = 0f): StageBox {
    val c = StreamMenuLayout
    val right = g.width - (if (g.scrolls) DockGeometry.COMPACT_SIDE else g.tilesLeft) + c.CAMERA_OPTICAL_OVERHANG
    val bottom = stageHeight - g.dockHeight + shift - c.CAMERA_GAP
    return StageBox(right - width, bottom - c.CAMERA_HEIGHT, right, bottom)
}

/** The dock's head (the game's name, [headWidth] wide, over the A / B hints) on the dock's box, sunk by [shift]. */
internal fun dockHeadBox(g: DockGeometry, stageHeight: Float, headWidth: Float, shift: Float = 0f, hours: Boolean = false): StageBox =
    StageBox(g.tilesLeft, dockHeadTop(stageHeight, g, hours) + shift, g.tilesLeft + headWidth, stageHeight - g.dockHeight + shift - StreamMenuLayout.HEAD_BOTTOM)

/** The open popover's card [cardHeight] high with its caret, on the dock's box. */
internal fun popoverBox(p: PopoverPlacement, cardHeight: Float, stageHeight: Float, g: DockGeometry): StageBox {
    val cardBottom = popoverCardBottom(stageHeight, g)
    return StageBox(p.left, cardBottom - cardHeight, p.left + p.width, stageHeight - g.popoverBottom)
}

/** The focus ring of [item]'s tile, on the dock's box: the row scrolled by [scroll], the dock sunk by [shift]. */
internal fun tileRingBox(item: BarItem, g: DockGeometry, stageHeight: Float, scroll: Float, shift: Float): StageBox {
    val left = ringLeft(item, g) - scroll
    val top = stageHeight - g.dockHeight + shift + g.ringTop
    return StageBox(left, top, left + g.ring, top + g.ring)
}

/**
 * Whether the Screenshot button shows: it hides (fading and shrinking) while it would come within [StreamMenuLayout.CAMERA_AIR] of
 * anything in [others] (the open card and its caret, the name and hints, the focused tile's ring, the statistics over the menu).
 */
internal fun screenshotButtonShows(button: StageBox, others: List<StageBox>): Boolean =
    others.none { button.near(it, StreamMenuLayout.CAMERA_AIR) }

/** The lines the popover's help text reserves. */
internal const val HELP_LINES = 2

/** The height of the popover's help box. */
internal fun popoverHelpHeight(g: DockGeometry = DockGeometry.Standard): Float = g.helpSize * StreamMenuLayout.HELP_LINE_HEIGHT * HELP_LINES

/** The height of [rows] rows with the gaps between them. */
internal fun rowsHeight(rows: Int): Float =
    if (rows <= 0) 0f else rows * StreamMenuLayout.ROW_HEIGHT + (rows - 1) * StreamMenuLayout.ROW_GAP

/** The card's bottom edge (the caret excluded) on a stage [stageHeight] stage pixels high, from the stage's top. */
internal fun popoverCardBottom(stageHeight: Float, g: DockGeometry = DockGeometry.Standard): Float = stageHeight - g.popoverCardBottomInset

/** The tallest card on a stage [stageHeight] high: from its bottom edge up to the [StreamMenuLayout.POPOVER_MARGIN] below the stage's top. */
internal fun popoverMaxHeight(stageHeight: Float, g: DockGeometry = DockGeometry.Standard): Float = popoverCardBottom(stageHeight, g) - g.topMargin

/**
 * The card's height with [rows] rows when nothing scrolls, caret excluded; capped at [popoverMaxHeight], the one height
 * every page shares as its limit. [subtitle]: the title has a second line (DELOS Pearl, DELOS Tide); [insetRows]: that many more rows
 * in an open inset group after the others' gap ([com.limelight.shell.ui.InsetGroup]).
 */
internal fun popoverCardHeight(
    rows: Int, stageHeight: Float, g: DockGeometry = DockGeometry.Standard, subtitle: Boolean = false, insetRows: Int = 0,
): Float {
    val c = StreamMenuLayout
    val inset = if (insetRows > 0) c.ROW_GAP + InsetGroupLayout.height(insetRows, c.ROW_HEIGHT) else 0f
    val natural = c.POPOVER_PADDING_Y + c.POPOVER_HEAD_HEIGHT + (if (subtitle) c.POPOVER_SUBTITLE_EXTRA else 0f) + c.POPOVER_GAP_AFTER_HEAD +
        rowsHeight(rows) + inset + c.POPOVER_HELP_GAP + popoverHelpHeight(g) + c.POPOVER_PADDING_BOTTOM
    return minOf(natural, popoverMaxHeight(stageHeight, g))
}

/**
 * The Upscaler page's card height while its DELOS Pearl inset is [open] (0 closed, 1 open, past either end while the spring settles):
 * between the two cards [popoverCardHeight] gives, so the card's top edge carries the header and the rows above the inset as one
 * block while the help stays at the bottom (owner's variant D, 2026-12-14). Never above [popoverMaxHeight]. The inset holds the
 * Neural model row, and the Supersampling quality row while the stream [supersamples].
 */
internal fun upscalerCardHeight(open: Float, supersamples: Boolean, stageHeight: Float, g: DockGeometry = DockGeometry.Standard): Float {
    val closed = popoverCardHeight(UPSCALER_BASE_ROWS, stageHeight, g, subtitle = true)
    val opened = popoverCardHeight(UPSCALER_BASE_ROWS, stageHeight, g, subtitle = true, insetRows = if (supersamples) 2 else 1)
    return minOf(closed + (opened - closed) * open, popoverMaxHeight(stageHeight, g))
}

/** The Upscaler page's rows outside the DELOS Pearl inset: Enabled, Mode, Sharpness. */
private const val UPSCALER_BASE_ROWS = 3

/** True when a page of [rows] rows needs no scrolling. */
internal fun popoverFits(rows: Int, stageHeight: Float): Boolean {
    val c = StreamMenuLayout
    return c.POPOVER_PADDING_Y + c.POPOVER_HEAD_HEIGHT + c.POPOVER_GAP_AFTER_HEAD + rowsHeight(rows) + c.POPOVER_HELP_GAP + popoverHelpHeight() + c.POPOVER_PADDING_BOTTOM <= popoverMaxHeight(stageHeight)
}

/** The height of the caption's box. */
internal fun captionHeight(): Float = StreamMenuLayout.CAPTION_SIZE * StreamMenuLayout.CAPTION_LINE_HEIGHT * StreamMenuLayout.CAPTION_LINES

/** The caption's top edge below the tiles' top edge (below the label's [DockGeometry.labelLines] lines, its gap and 8). */
internal fun captionTop(g: DockGeometry = DockGeometry.Standard): Float {
    val c = StreamMenuLayout
    return g.tile + c.LABEL_GAP + g.labelSize * c.LABEL_LINE_HEIGHT * g.labelLines + c.CAPTION_GAP + 8f
}

/**
 * How a tile's label is set under its tile: [width] stage px and [lines]. [broken]: the label had to be
 * narrower than its longest word; it is set at [width] with the word hyphenated (or broken between letters where the language has
 * no hyphenation), and an ellipsis only where even two lines do not hold it.
 */
internal data class DockLabelFit(val width: Float, val lines: Int, val broken: Boolean = false)

/**
 * The dock's tile labels (owner, 2026-12-15: two lines rather than overlapping). Each label is centred on its tile, one tile pitch
 * from the next; neighbouring labels keep [CLEARANCE] between them. A label stays on one line where that holds; where it does
 * not, the widest label that can wrap goes on two lines (between words, after a hyphen, between CJK characters), until every
 * pair holds; a label that cannot wrap and still does not fit is set narrower and broken ([DockLabelFit.broken]).
 */
internal object DockLabels {
    /** The least gap between two neighbouring labels, stage px. */
    const val CLEARANCE = 28f

    /** The narrowest a broken word is set, as a share of the pitch. */
    private const val LEAST_BROKEN = .6f

    /** The distance between two neighbouring tiles' centres. */
    const val PITCH = StreamMenuLayout.TILE + StreamMenuLayout.TILE_GAP

    /** Kana and punctuation a CJK line does not start with: no break before them. */
    private const val NO_LINE_START = "ーァィゥェォッャュョヮヵヶぁぃぅぇぉっゃゅょゎ、。，．！？）」』】〕〉》・：；"

    private fun cjk(c: Char) = c.code >= 0x2E80

    /** Whether a line may end between [before] and [at], one of them a CJK character. */
    fun breaksCjk(before: Char, at: Char): Boolean = (cjk(before) || cjk(at)) && at !in NO_LINE_START

    /** Where [text] can go on to a second line: after a space, after a hyphen, between CJK characters. Each is (first line, second line). */
    fun breaks(text: String): List<Pair<String, String>> = buildList {
        for (i in 1 until text.length) {
            val before = text[i - 1]
            val at = text[i]
            when {
                before == ' ' -> add(text.substring(0, i).trimEnd() to text.substring(i))
                at == ' ' -> Unit
                before == '-' -> add(text.substring(0, i) to text.substring(i))
                breaksCjk(before, at) -> add(text.substring(0, i) to text.substring(i))
            }
        }
    }

    /** The narrowest [text] gets on two lines (its wider line), by [width] of a line; null where it cannot wrap. */
    fun twoLineWidth(text: String, width: (String) -> Float): Float? =
        breaks(text).minOfOrNull { (a, b) -> maxOf(width(a), width(b)) }

    /** The fit of each label of the row, in order, by its one-line width [oneLine] and its [twoLines] width (null: it cannot wrap). */
    fun fit(oneLine: List<Float>, twoLines: List<Float?>, pitch: Float = PITCH, clearance: Float = CLEARANCE): List<DockLabelFit> {
        val w = oneLine.toFloatArray()
        val lines = IntArray(w.size) { 1 }
        val broken = BooleanArray(w.size)
        while (true) {
            val bad = (0 until w.size - 1).filter { pitch - w[it] / 2f - w[it + 1] / 2f < clearance - .001f }
            if (bad.isEmpty()) break
            val wrap = bad.flatMap { listOf(it, it + 1) }.filter { lines[it] == 1 && twoLines[it] != null && twoLines[it]!! < w[it] }.maxByOrNull { w[it] }
            if (wrap != null) {
                w[wrap] = twoLines[wrap]!!
                lines[wrap] = 2
                continue
            }
            // Nothing left to wrap: the wider of the first pair that does not hold is set as wide as its neighbour leaves it
            val i = bad.first()
            // A word that has a place to wrap is not broken inside while its neighbour, which has none, can give the room
            val stuck = if ((twoLines[i] == null) != (twoLines[i + 1] == null)) (if (twoLines[i] == null) i else i + 1) else -1
            val left = if (stuck < 0) 0f else 2f * (pitch - clearance) - w[if (stuck == i) i + 1 else i]
            val wide = if (stuck >= 0 && left >= pitch * LEAST_BROKEN && left < w[stuck]) stuck else if (w[i] >= w[i + 1]) i else i + 1
            val other = if (wide == i) i + 1 else i
            // Each turn makes one label narrower and settles its pair or leaves both at the same width, so this ends
            w[wide] = if (wide == stuck && left >= pitch * LEAST_BROKEN) left else maxOf(2f * (pitch - clearance) - w[other], pitch - clearance)
            lines[wide] = 2
            broken[wide] = true
        }
        return w.indices.map { DockLabelFit(w[it], lines[it], broken[it]) }
    }

    /** The lines the row's labels need: the most any of them takes. */
    fun lines(fits: List<DockLabelFit>): Int = fits.maxOfOrNull { it.lines } ?: 1

    /**
     * The label of [item]'s tile: a console's row has Brightness in the Brightness slot and its sleep for Quit, a PC's Bitrate and Quit
     * app; the Bitrate slot (DELOS Pearl) reads Supersampling while the stream [supersampling].
     */
    @androidx.annotation.StringRes
    fun labelRes(item: BarItem, side: PlatformSide, supersampling: Boolean, leavingQuits: Boolean = false): Int = when (item) {
        BarItem.RESUME -> R.string.stream_menu_tile_resume
        BarItem.KEYBOARD -> R.string.stream_menu_tile_keyboard
        BarItem.OVERLAY -> R.string.stream_menu_tile_overlay
        BarItem.BRIGHTNESS -> if (side != PlatformSide.PC) R.string.stream_menu_tile_brightness else R.string.stream_menu_tile_bitrate
        BarItem.BITRATE -> if (supersampling) R.string.stream_menu_tile_supersampling else R.string.stream_menu_tile_upscaler
        BarItem.UPSCALER -> R.string.stream_menu_tile_frame_gen
        BarItem.TOUCH -> R.string.stream_menu_tile_touch
        BarItem.MORE -> R.string.stream_menu_tile_more
        BarItem.DISCONNECT -> R.string.stream_menu_tile_disconnect
        BarItem.QUIT -> quitLabel(side, leavingQuits)
    }
}

/** How many characters of [textSize] (stage pixels) fit a line of [width] stage pixels. */
internal fun helpLineChars(width: Float, textSize: Float): Int =
    floor(width / (textSize * StreamMenuLayout.AVERAGE_CHAR_WIDTH)).toInt()

/** The characters of a caption line. */
internal fun captionLineChars(): Int = helpLineChars(StreamMenuLayout.CAPTION_WIDTH, StreamMenuLayout.CAPTION_SIZE)

/** The width of the help text in the popover of [page]. */
internal fun popoverHelpWidth(page: MenuPage): Float = popoverWidth(page) - 2 * StreamMenuLayout.POPOVER_PADDING_X

/** The characters of a help line in the popover of [page]. */
internal fun popoverHelpLineChars(page: MenuPage): Int = helpLineChars(popoverHelpWidth(page), StreamMenuLayout.HELP_SIZE)

/** The lines [text] needs with greedy word wrapping at [lineChars] characters per line. */
internal fun wrappedLineCount(text: String, lineChars: Int): Int {
    var lines = 1
    var used = 0
    for (word in text.split(' ', '\n').filter { it.isNotEmpty() }) {
        if (used == 0) used = word.length
        else if (used + 1 + word.length <= lineChars) used += 1 + word.length
        else { lines++; used = word.length }
    }
    return lines
}

/** The heading of a popover. */
internal fun pageTitle(res: ShellText, page: MenuPage, supersampling: Boolean): String = when (page) {
    MenuPage.MAIN -> ""
    MenuPage.MORE -> res.getString(R.string.stream_menu_title_more)
    MenuPage.INPUT -> res.getString(MoreSection.INPUT.title)
    MenuPage.CONTROLLER -> res.getString(MoreSection.CONTROLLER.title)
    MenuPage.DISPLAY -> res.getString(MoreSection.DISPLAY.title)
    MenuPage.VISUALS -> res.getString(MoreSection.VISUALS.title)
    MenuPage.PC -> res.getString(MoreSection.PC.title)
    MenuPage.CONSOLE -> res.getString(MoreSection.CONSOLE.title)
    MenuPage.KEYS -> res.getString(R.string.stream_menu_title_keys)
    MenuPage.COMMANDS -> res.getString(R.string.stream_menu_title_commands)
    MenuPage.OVERLAY -> res.getString(R.string.stream_menu_title_overlay)
    MenuPage.BRIGHTNESS -> res.getString(R.string.stream_menu_title_brightness)
    MenuPage.BITRATE -> res.getString(R.string.stream_menu_title_bitrate)
    // DELOS Pearl in both cases; the subtitle says whether it upscales or supersamples
    MenuPage.UPSCALER -> res.getString(R.string.stream_menu_title_upscaler)
    MenuPage.FRAME_GEN -> res.getString(R.string.title_frame_generation)
    MenuPage.TOUCH -> res.getString(R.string.title_checkbox_geranos)
    MenuPage.MOUSE -> res.getString(R.string.stream_menu_title_mouse)
    MenuPage.RUMBLE, MenuPage.TOUCH_RUMBLE -> res.getString(R.string.stream_menu_title_rumble)
}

/** The help key of the tile (or the page's first row) that shows before anything inside a page is focused. */
internal fun pageHelpKey(page: MenuPage): String = when (page) {
    MenuPage.MAIN -> MenuKey.RESUME
    MenuPage.MORE -> MenuKey.MORE
    MenuPage.INPUT -> MoreRow.KEYS
    MenuPage.CONTROLLER -> MoreRow.RUMBLE
    MenuPage.DISPLAY -> MenuKey.ZOOM
    MenuPage.VISUALS -> MoreRow.AMBIENT
    MenuPage.PC -> MenuKey.SEND_CLIPBOARD
    MenuPage.CONSOLE -> MoreRow.CREATE
    MenuPage.KEYS -> MoreRow.KEYS
    MenuPage.COMMANDS -> MoreRow.COMMANDS
    MenuPage.OVERLAY -> MenuKey.OVERLAY_ON
    MenuPage.BRIGHTNESS -> MenuKey.SCREEN_BRIGHTNESS
    MenuPage.BITRATE -> MenuKey.BITRATE
    MenuPage.UPSCALER -> MenuKey.UPSCALING
    MenuPage.FRAME_GEN -> MenuKey.FRAME_GEN_ON
    MenuPage.TOUCH -> MenuKey.TOUCH
    MenuPage.MOUSE -> MenuKey.TOUCHSCREEN_MODE
    MenuPage.RUMBLE, MenuPage.TOUCH_RUMBLE -> MoreRow.RUMBLE
}

/** The help key of a tile: the upscaler's tile is called Supersampling when the stream is supersampled. */
internal fun circleHelpKey(item: BarItem, supersampling: Boolean, console: Boolean = false): String = when (item) {
    BarItem.RESUME -> MenuKey.RESUME
    BarItem.KEYBOARD -> MenuKey.KEYBOARD
    BarItem.OVERLAY -> MenuKey.OVERLAY
    BarItem.BRIGHTNESS -> if (console) MenuKey.BRIGHTNESS else MenuKey.BITRATE
    BarItem.BITRATE -> if (supersampling) MenuKey.SUPERSAMPLING else MenuKey.UPSCALER
    BarItem.UPSCALER -> MoreRow.FRAME_GEN
    BarItem.TOUCH -> MenuKey.TOUCH
    BarItem.MORE -> MenuKey.MORE
    BarItem.DISCONNECT -> MenuKey.DISCONNECT
    BarItem.QUIT -> MenuKey.QUIT_GAME
}

/** The mode the Mode row shows after a press in [direction] (-1 or +1): the list wraps around. */
internal fun nextUpscalerMode(mode: Int, direction: Int): Int =
    Math.floorMod(mode + direction, UpscalerMode.values().size)

/**
 * Whether the Upscaler page offers the supersampling quality row: only while the stream could be supersampled and
 * the mode scales at all. Sharpen only keeps the stream's size, so the quality means nothing for it.
 */
internal fun showsSupersamplingQuality(supersamplingMode: Boolean, mode: Int): Boolean =
    supersamplingMode && UpscalerMode.fromIndex(mode).scales()

/**
 * What the help of [key] says. The Mouse mode row follows the active mode, the Mode row the selected method and
 * the upscaler's toggles start with the renderer's status.
 */
internal fun streamMenuHelp(
    res: ShellText,
    key: String,
    upscalerStatus: UpscalerStatus,
    upscalerMode: Int,
    mouseMode: Int,
    bitrateFailure: String? = null,
): String = when (key) {
    // A failed Apply explains itself where the help is
    MenuKey.APPLY_BITRATE -> bitrateFailure ?: StreamMenuHelp.description(res, key)
    MenuKey.TOUCHSCREEN_MODE -> SettingsHelp.choice(res, "mouse_mode_list", mouseMode.toString()) +
        "\n\n" + res.getString(R.string.stream_menu_mouse_applies_saved)
    MenuKey.MODE -> SettingsHelp.choice(res, "list_sgsr_quality", UpscalerMode.fromIndex(upscalerMode).value()) +
        "\n\n" + StreamMenuHelp.description(res, key)
    MenuKey.UPSCALER, MenuKey.UPSCALING, MenuKey.SUPERSAMPLING, MenuKey.SUPERSAMPLING_ON -> "${upscalerStatus.statusText(res)}\n\n${StreamMenuHelp.description(res, key)}"
    else -> StreamMenuHelp.description(res, key)
}

/** The help of a row of DELOS Geranos' page with its [value]: the setting's own, a choice's where it has one; the switch says what the tile says. */
internal fun touchControlHelp(res: ShellText, key: String, value: Any?): String =
    if (key == GeranosPrefs.ENABLED) StreamMenuHelp.description(res, MenuKey.TOUCH)
    else SettingsHelp.choice(res, key, value.toString()).ifEmpty { SettingsHelp.description(res, key, "") }

/**
 * The background benchmark's result for the help of DELOS Pearl's switch (in its Pearl mode) and DELOS Tide's switch, in Settings'
 * words ([SettingsHelp.gpuFit] with the menu's [StreamMenuHost.gpuVerdict]); null for other rows or without a verdict.
 */
internal fun gpuFitNote(res: ShellText, key: String, host: StreamMenuHost): com.limelight.shell.settings.GpuFitNote? {
    val setting = when (key) {
        MenuKey.MODE -> "list_sgsr_quality"
        MenuKey.UPSCALING, MenuKey.SUPERSAMPLING_ON, MenuKey.NEURAL_MODEL -> "checkbox_sgsr"
        MenuKey.FRAME_GEN_ON -> "list_frame_generation"
        else -> return null
    }
    return SettingsHelp.gpuFit(res, setting, mapOf("list_sgsr_quality" to UpscalerMode.fromIndex(host.upscalerMode).value()), host.gpuVerdict)
}

/** The Bitrate page's recommendation row (PyroWave): its focus key and help key; its label is the changing recommendation line. */
internal const val RECOMMENDED_ROW = "Recommended bitrate"

/** What gyro aiming "while the left trigger is held" is called: by the console's own name of the trigger. */
@androidx.annotation.StringRes
internal fun gyroAimHeldLabel(side: PlatformSide): Int = if (side == PlatformSide.XBOX) R.string.xbox_settings_gyro_aim_lt else R.string.ps_settings_gyro_aim_l2

/** The tile that quits the game on a PC and puts a console to sleep, which each calls by its own name; in a cloud stream ([StreamMenuHost.leavingQuits]) it leaves. */
@androidx.annotation.StringRes
internal fun quitLabel(side: PlatformSide, leavingQuits: Boolean = false): Int = when {
    leavingQuits -> R.string.xbox_menu_quit_game
    side == PlatformSide.PC -> R.string.stream_menu_tile_quit
    side == PlatformSide.PLAYSTATION -> R.string.ps_menu_rest
    else -> R.string.xbox_menu_sleep
}

/** The help of [key] for what does something else on a console ([side]); null: the general one. */
@androidx.annotation.StringRes
internal fun consoleHelp(key: String, side: PlatformSide, leavingQuits: Boolean = false): Int? = if (side == PlatformSide.PC) null else when (key) {
    MoreRow.CREATE -> R.string.ps_menu_help_create
    MenuKey.DISCONNECT -> R.string.ps_menu_help_disconnect
    MenuKey.QUIT_GAME -> if (leavingQuits) R.string.xbox_menu_help_quit_game else if (side == PlatformSide.XBOX) R.string.xbox_menu_help_sleep else R.string.ps_menu_help_rest
    else -> null
}

/** What the Apply row of the Bitrate page says on its right: null before anything was applied. */
internal fun bitrateStatusText(res: ShellText, busy: Boolean, result: BitrateResult?): String? = when {
    busy -> res.getString(R.string.stream_menu_bitrate_applying)
    result is BitrateResult.Accepted -> res.getString(R.string.stream_menu_bitrate_accepted, result.kbps / 1000)
    result is BitrateResult.Limited -> res.getString(R.string.stream_menu_bitrate_limited, result.kbps / 1000)
    result is BitrateResult.Failed -> res.getString(R.string.stream_menu_bitrate_failed)
    else -> null
}

/** The reasons a bitrate change can fail, as the help says them (all short enough for it). */
internal class BitrateFailure private constructor(private val message: Int, private val detail: String? = null) {
    /** The sentence the help shows, in the language of [res]. */
    fun text(res: ShellText): String = if (detail == null) res.getString(message) else res.getString(message, detail)

    companion object {
        val NOT_CONNECTED = BitrateFailure(R.string.stream_menu_bitrate_not_connected)
        val UNSUPPORTED = BitrateFailure(R.string.stream_menu_bitrate_unsupported)
        val DENIED = BitrateFailure(R.string.stream_menu_bitrate_denied)
        val UNCONFIRMED = BitrateFailure(R.string.stream_menu_bitrate_unconfirmed)

        /** The host answered with an error of its own; its [detail] is cut so the sentence still fits. */
        fun rejected(detail: String?): BitrateFailure {
            val clean = detail?.trim().orEmpty().replace('\n', ' ')
            if (clean.isEmpty()) return BitrateFailure(R.string.stream_menu_bitrate_rejected)
            return BitrateFailure(R.string.stream_menu_bitrate_rejected_detail, if (clean.length > 60) clean.take(59) + "\u2026" else clean)
        }
    }
}

/**
 * The renderer's status as the help of the upscaler's tile and page says it first: "On: Pearl", "Starting",
 * "Unavailable; direct rendering is active".
 */
internal fun UpscalerStatus.statusText(res: ShellText): String = when (state) {
    UpscalerStatus.State.OFF -> res.getString(R.string.common_off)
    UpscalerStatus.State.STARTING -> res.getString(R.string.stream_menu_upscaler_starting)
    UpscalerStatus.State.STOPPING -> res.getString(R.string.stream_menu_upscaler_stopping)
    UpscalerStatus.State.ON -> mode?.let { res.getString(R.string.stream_menu_upscaler_on_mode, res.getString(it.labelRes())) } ?: res.getString(R.string.common_on)
    UpscalerStatus.State.UNAVAILABLE -> res.getString(R.string.stream_menu_upscaler_unavailable_status)
}

/** The one word that fits in the pill of the upscaler's tile ("On", "Off", "Starting", "Unavailable"). The full status stays in the help. */
internal fun UpscalerStatus.pillText(res: ShellText): String = res.getString(when (state) {
    UpscalerStatus.State.OFF -> R.string.common_off
    UpscalerStatus.State.STARTING -> R.string.stream_menu_upscaler_starting
    UpscalerStatus.State.STOPPING -> R.string.stream_menu_upscaler_stopping
    UpscalerStatus.State.ON -> R.string.common_on
    UpscalerStatus.State.UNAVAILABLE -> R.string.stream_menu_upscaler_unavailable
})

/** The help's text: its paragraphs as one flowing text, each joined to the next with a space or a middle dot. */
internal fun helpLineText(text: String): String {
    val paragraphs = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    return paragraphs.fold("") { line, next ->
        when {
            line.isEmpty() -> next
            line.last() in ".!?" -> "$line $next"
            else -> "$line \u00B7 $next" // l10n-ignore
        }
    }
}

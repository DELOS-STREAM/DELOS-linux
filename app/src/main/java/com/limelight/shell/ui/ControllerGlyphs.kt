package com.limelight.shell.ui

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.platform.controllerBuiltIn
import com.limelight.shell.platform.aynHandheld
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The family of face-button labels a controller shows: what every hint is drawn with. [GENERIC] (no controller, or an unknown one) is the Xbox lettering. */
enum class PadFamily { GENERIC, XBOX, DUALSENSE, DUALSHOCK, NINTENDO, AYN }

/**
 * A button's place on a pad, named by its position, not its label: the same action sits at the same place on every layout (confirm is
 * always the south button, `KEYCODE_BUTTON_A` of Android) and only the glyph drawn for the place changes.
 */
enum class GlyphRole {
    /** A, cross, B of a Nintendo pad: confirm. */
    SOUTH,
    /** B, circle, A of a Nintendo pad: back. */
    EAST,
    /** X, square, Y of a Nintendo pad. */
    WEST,
    /** Y, triangle, X of a Nintendo pad. */
    NORTH,
    LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_TRIGGER, RIGHT_TRIGGER,
    LEFT_STICK, RIGHT_STICK,
    /** The left menu button: View, Create, Share, -. */
    MENU_LEFT,
    /** The right menu button: Menu, Options, +. */
    MENU_RIGHT,
    TOUCHPAD,
    DPAD, GUIDE, BACK,
    /** The D-pad with its down arm pressed (Game info), with left and right pressed (browse) and with up and down pressed (scroll). */
    DPAD_DOWN, DPAD_HORIZONTAL, DPAD_VERTICAL,
}

/** Complete, owner-approved button glyph; physical positions never change with the printed label. */
fun PadFamily.fontSymbol(role: GlyphRole): String =
    if (this == PadFamily.AYN) aynFontSymbol(role) else standardFontSymbol(role)

private fun aynFontSymbol(role: GlyphRole): String = when (role) {
    GlyphRole.SOUTH -> Symbols.PAD_AYN_A
    GlyphRole.EAST -> Symbols.PAD_AYN_B
    GlyphRole.WEST -> Symbols.PAD_AYN_X
    GlyphRole.NORTH -> Symbols.PAD_AYN_Y
    GlyphRole.MENU_LEFT -> Symbols.PAD_AYN_SELECT
    GlyphRole.MENU_RIGHT -> Symbols.PAD_AYN_MENU
    GlyphRole.GUIDE -> Symbols.PAD_AYN_HOME
    GlyphRole.BACK -> Symbols.PAD_AYN_BACK
    GlyphRole.DPAD -> Symbols.PAD_AYN_DPAD_NEUTRAL
    GlyphRole.DPAD_DOWN -> Symbols.PAD_AYN_DPAD_DOWN
    GlyphRole.DPAD_HORIZONTAL -> Symbols.PAD_AYN_DPAD_HORIZONTAL
    GlyphRole.DPAD_VERTICAL -> Symbols.PAD_AYN_DPAD_VERTICAL
    else -> PadFamily.XBOX.standardFontSymbol(role)
}

private fun PadFamily.standardFontSymbol(role: GlyphRole): String = when (role) {
    GlyphRole.BACK -> Symbols.ARROW_BACK
    GlyphRole.SOUTH -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_A
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_CROSS
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_CROSS
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_B
    }
    GlyphRole.EAST -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_B
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_CIRCLE
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_CIRCLE
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_A
    }
    GlyphRole.WEST -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_X
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_SQUARE
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_SQUARE
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_Y
    }
    GlyphRole.NORTH -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_Y
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_TRIANGLE
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_TRIANGLE
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_X
    }
    GlyphRole.LEFT_SHOULDER -> when (this) {
        PadFamily.GENERIC, PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_L1
        PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_LB
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_L1
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_L
    }
    GlyphRole.RIGHT_SHOULDER -> when (this) {
        PadFamily.GENERIC, PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_R1
        PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_RB
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_R1
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_R
    }
    GlyphRole.LEFT_TRIGGER -> when (this) {
        PadFamily.GENERIC, PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_L2
        PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_LT
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_L2
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_ZL
    }
    GlyphRole.RIGHT_TRIGGER -> when (this) {
        PadFamily.GENERIC, PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_R2
        PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_RT
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_R2
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_ZR
    }
    GlyphRole.LEFT_STICK -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_STICK_L_CLICK
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_STICK_L_CLICK
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_STICK_L_CLICK
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_STICK_L_CLICK
    }
    GlyphRole.RIGHT_STICK -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_STICK_R_CLICK
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_STICK_R_CLICK
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_STICK_R_CLICK
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_STICK_R_CLICK
    }
    GlyphRole.MENU_LEFT -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_VIEW
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_CREATE
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_SHARE
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_MINUS
    }
    GlyphRole.MENU_RIGHT -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_MENU
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_OPTIONS
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_OPTIONS
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_PLUS
    }
    GlyphRole.TOUCHPAD -> if (this == PadFamily.DUALSHOCK) Symbols.PAD_DUALSHOCK4_TOUCHPAD else Symbols.PAD_DUALSENSE_TOUCHPAD
    GlyphRole.DPAD -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_DPAD_NEUTRAL
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_DPAD_NEUTRAL
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_DPAD_NEUTRAL
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_DPAD_NEUTRAL
    }
    GlyphRole.DPAD_DOWN -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_DPAD_DOWN
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_DPAD_DOWN
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_DPAD_DOWN
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_DPAD_DOWN
    }
    GlyphRole.DPAD_HORIZONTAL -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_DPAD_HORIZONTAL
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_DPAD_HORIZONTAL
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_DPAD_HORIZONTAL
        // The Joy-Con caps have no left-right cut: the neutral pad
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_DPAD_NEUTRAL
    }
    GlyphRole.DPAD_VERTICAL -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_DPAD_VERTICAL
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_DPAD_VERTICAL
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_DPAD_VERTICAL
        // Nor an up-down cut
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_DPAD_NEUTRAL
    }
    GlyphRole.GUIDE -> when (this) {
        PadFamily.GENERIC, PadFamily.XBOX, PadFamily.AYN -> Symbols.PAD_XBOX_GUIDE
        PadFamily.DUALSENSE -> Symbols.PAD_DUALSENSE_PS
        PadFamily.DUALSHOCK -> Symbols.PAD_DUALSHOCK4_PS
        PadFamily.NINTENDO -> Symbols.PAD_JOYCON_HOME
    }
}

/**
 * The printed name of the shoulder or trigger at [role] on this family's pads, as its cap ([fontSymbol]) shows it: Xbox (and an AYN
 * handheld, whose caps are the Xbox ones) LB / RB / LT / RT, Nintendo L / R / ZL / ZR, PlayStation and an unknown pad L1 / R1 / L2 / R2.
 * DELOS for Apple `PadFamily.mark`.
 */
fun PadFamily.shoulderName(role: GlyphRole): String {
    val (xbox, nintendo, other) = when (role) {
        GlyphRole.LEFT_SHOULDER -> Triple("LB", "L", "L1")
        GlyphRole.RIGHT_SHOULDER -> Triple("RB", "R", "R1")
        GlyphRole.LEFT_TRIGGER -> Triple("LT", "ZL", "L2")
        GlyphRole.RIGHT_TRIGGER -> Triple("RT", "ZR", "R2")
        else -> throw IllegalArgumentException("$role is no shoulder or trigger")
    }
    return when (this) {
        PadFamily.XBOX, PadFamily.AYN -> xbox
        PadFamily.NINTENDO -> nintendo
        PadFamily.GENERIC, PadFamily.DUALSENSE, PadFamily.DUALSHOCK -> other
    }
}

/**
 * The text of the shoulder badge for [role] beside a tab row (`ShoulderLabel`), from the same glyph source as the hint bar
 * ([Glyph.forKind], [GlyphButton]): the keyboard's [ and ] ([Glyph.keyCap]), a TV remote's Channel − / + ([RemoteKeys.forRole]), else
 * the name of the button on the controller used last ([shoulderName]; also for the mouse, and for touch while a gamepad is connected, [pad]).
 * Null: there is nothing to press (a keyboard's trigger, a remote without Channel, touch without a gamepad); the badge keeps its room, empty.
 */
fun shoulderBadge(role: GlyphRole, kind: InputKind, family: PadFamily, remote: RemoteKeys?, pad: Boolean): String? = when {
    kind == InputKind.TOUCH && !pad -> null
    kind == InputKind.KEYBOARD -> Glyph.Pad(role).keyCap()?.let { if (it == InputCap.LEFT_BRACKET) "[" else "]" }
    kind == InputKind.CONTROLLER && remote != null -> when (remote.forRole(role)) {
        RemoteKey.CHANNEL_DOWN -> "CH\u2212"
        RemoteKey.CHANNEL_UP -> "CH+"
        else -> null
    }
    else -> family.shoulderName(role)
}

/** What Android says about an input device, as far as the glyphs need it (a value, so tests can fake controllers). */
data class PadDescriptor(
    val vendorId: Int, val productId: Int, val name: String, val gamepad: Boolean = true,
    val builtIn: Boolean? = null, val aynHost: Boolean = false,
) {
    /** The glyph family: the vendor first (Sony, Nintendo, Microsoft), then the device name (a pad through a driver or a dongle that reports another vendor). */
    val family: PadFamily
        get() {
            if (gamepad && (aynHost && (builtIn == true || vendorId == VENDOR_AYN && !forwardedNonXbox()) || builtIn == null && legacyAynPad())) {
                return PadFamily.AYN
            }
            when (vendorId) {
                VENDOR_SONY -> return if (productId in DUALSHOCK_PRODUCTS || name.lowercase().let { "dualshock" in it || "ds4" in it }) PadFamily.DUALSHOCK else PadFamily.DUALSENSE
                VENDOR_NINTENDO -> return PadFamily.NINTENDO
                VENDOR_MICROSOFT -> return PadFamily.XBOX
            }
            val n = name.lowercase()
            fun has(vararg words: String) = words.any { it in n }
            return when {
                has("dualsense") -> PadFamily.DUALSENSE
                has("dualshock", "ds4", "playstation") -> PadFamily.DUALSHOCK
                has("nintendo", "joy-con", "joycon", "pro controller") -> PadFamily.NINTENDO
                has("xbox") -> PadFamily.XBOX
                else -> PadFamily.GENERIC
            }
        }

    /** A Sony or Nintendo pad the AYN firmware forwards under its own vendor keeps its name, so it keeps its glyphs. */
    private fun forwardedNonXbox(): Boolean = name.lowercase().let { n ->
        listOf("dualsense", "dualshock", "playstation", "nintendo", "joy-con", "pro controller").any { it in n } // l10n-ignore: device names
    }

    /** Old Android does not report external status; require the known signature, not the vendor alone. */
    private fun legacyAynPad(): Boolean = vendorId == VENDOR_AYN && (productId == 0x0111 || productId == 0x3001) &&
        name.trim().startsWith("Odin", ignoreCase = true) // l10n-ignore: hardware device name

    companion object {
        const val VENDOR_SONY = 0x054c
        const val VENDOR_NINTENDO = 0x057e
        const val VENDOR_MICROSOFT = 0x045e

        /**
         * AYN's own USB vendor: on an AYN handheld this is the built-in controller in every firmware mode, also in Xbox mode, where
         * it is named "Xbox Wireless Controller" (0x2020:0x0112) and reports itself as external (measured on the Odin 2 Portal,
         * 2026-12-15). A pad plugged into the handheld keeps its own vendor, so it keeps its own glyphs.
         */
        const val VENDOR_AYN = 0x2020

        /** DualShock 4 (both revisions and the USB wireless adapter); the other Sony pads are DualSense (0x0ce6) and DualSense Edge (0x0df2). */
        private val DUALSHOCK_PRODUCTS = setOf(0x05c4, 0x09cc, 0x0ba0)

        fun of(device: InputDevice) = PadDescriptor(device.vendorId, device.productId, device.name.orEmpty(), isGamepad(device),
            controllerBuiltIn(device), aynHandheld())

        /** A pad with face buttons to press (not a keyboard, a mouse or a virtual device). */
        fun isGamepad(device: InputDevice): Boolean {
            if (device.isVirtual) return false
            val s = device.sources
            return s and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD || s and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        }
    }
}

/**
 * The glyph source of the interface: the kind of input used last ([kind], kept by [InputKindState]) and, for a controller, the glyph
 * family ([family]) of the controller used last, else the first one connected, else [PadFamily.GENERIC]. The family is evaluated again
 * when a controller connects or disconnects and when a key or motion event comes from another one; the kind changes only when a
 * deliberate input arrives ([key], [touch], [motion]: a touch, a key, the mouse, a pad's button or stick), or when the last controller
 * goes away. The shell's and the stream's windows feed it from their event dispatch. Every hint reads it (Compose state), so one change
 * redraws them all.
 */
object ControllerGlyphs {
    var family by mutableStateOf(PadFamily.GENERIC)
        private set

    var kind by mutableStateOf(InputKind.TOUCH)
        private set

    /** Whether a gamepad is connected now (a handheld's own controls count): the tutorial's Controller card says so. */
    var padConnected by mutableStateOf(false)
        private set

    /**
     * The keys of the TV remote while the remote is the controller used last (on an Android TV, issue #151): the hints show its keys
     * ([RemoteCap]); null while a pad (or no remote) is. The input kind stays the controller: a remote drives the shell as a pad does.
     */
    var remote by mutableStateOf<RemoteKeys?>(null)
        private set

    private var tv = false
    private val remoteKeys = HashMap<Int, RemoteKeys>()
    private val tvChoice = TvGlyphChoice()
    /** The keys of the remote pressed last, and of the first remote connected (the default on a TV). */
    private var usedRemote: RemoteKeys? = null
    private var defaultRemote: RemoteKeys? = null
    private var loggedInventory = ""

    private var lastUsed: Int? = null
    private var started = false
    private val state = InputKindState()
    private val stick = StickPress()

    /** What a device without any input yet and no gamepad is taken to use ([noInputKind]). */
    private var fallback = InputKind.TOUCH

    /** The family for the controller used last ([lastUsed]) and the ones connected, in the order the system lists them. */
    fun choose(lastUsed: PadDescriptor?, connected: List<PadDescriptor>): PadFamily {
        if (lastUsed != null && lastUsed.gamepad) return lastUsed.family
        return connected.firstOrNull { it.gamepad }?.family ?: PadFamily.GENERIC
    }

    /** Starts following the controllers (connect and disconnect); calling it again does nothing. */
    fun start(context: Context) {
        if (started) return
        val app = context.applicationContext
        fallback = noInputKind(app)
        tv = isTvDevice(app)
        started = true
        watchInputDevices(app) { refresh() }
        refresh()
    }

    /**
     * A key event reached a window: a press of a pad's button or of a keyboard's key is the input from now on; on an Android TV a press
     * of a TV remote's key is the controller with the remote's keys ([remote]).
     */
    fun key(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        val source = event.source
        val pad = InputKinds.fromPad(source)
        if (!pad && tv && !InputKinds.systemKey(event.keyCode)) {
            val device = InputDevice.getDevice(event.deviceId)
            if (InputKinds.isTvRemote(device)) {
                usedRemote = remoteKeys.getOrPut(device!!.id) { RemoteKeys.of(device) }
                tvChoice.remoteUsed()
                updateRemote()
                note(InputKind.CONTROLLER)
                return
            }
        }
        val kind = InputKinds.key(event.action, event.keyCode, source, keyboard = !pad && InputKinds.isKeyboard(InputDevice.getDevice(event.deviceId))) ?: return
        if (kind == InputKind.CONTROLLER) usedPad(event.deviceId)
        note(kind)
    }

    /** A touch event reached a window: a finger (or a pen) going down is touch, a mouse button the pointer. */
    fun touch(event: MotionEvent) {
        val index = event.actionIndex
        InputKinds.touch(event.actionMasked, event.getToolType(index), event.source)?.let(::note)
    }

    /** A generic motion event reached a window (or the stream's captured pointer): the mouse moving, a pad's stick or hat pushed. */
    fun motion(event: MotionEvent) {
        val source = event.source
        if (InputKinds.fromPad(source)) {
            if (event.actionMasked != MotionEvent.ACTION_MOVE) return
            val push = InputKinds.stickMagnitude(
                event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y),
                event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            )
            if (!stick.update(push)) return
            usedPad(event.deviceId)
            note(InputKind.CONTROLLER)
            return
        }
        InputKinds.pointer(event.actionMasked, event.getToolType(0), source)?.let(::note)
    }

    /** The player used [input] on purpose: the hints show it from now on, and the pointer owns the scrolling while it is the input ([PointerFocus]). */
    fun note(input: InputKind) {
        state.used(input)
        PointerFocus.used(input)
        evaluate()
    }

    /** Debug previews (`--es preview_input`): as if [input] was used last, a pad connected for the controller (an emulator has none). */
    fun preview(input: InputKind) {
        if (input == InputKind.CONTROLLER) state.controllersChanged(true)
        note(input)
    }

    /** A press came from the pad [deviceId]: it is the controller used last, and the hints show a pad's buttons again. */
    private fun usedPad(deviceId: Int) {
        tvChoice.padUsed()
        updateRemote()
        if (deviceId == lastUsed) return
        lastUsed = deviceId
        refresh()
    }

    /** On a TV the remote's keys unless a pad is the choice ([TvGlyphChoice]); elsewhere never. */
    private fun updateRemote() {
        val next = if (!tv || tvChoice.padChosen) null else usedRemote ?: defaultRemote
        if (next == remote) return
        remote = next
        // Diagnostics (#151): which glyphs a TV's hints show and why, so a shared log tells a remote from a pad
        com.limelight.diag.DiagLog.i("Glyphs", "TV hints: " + (next?.keys?.joinToString() ?: "pad") + // l10n-ignore
            " (pad chosen ${tvChoice.padChosen}, remote pressed ${usedRemote != null}, default remote ${defaultRemote != null})") // l10n-ignore
    }

    private fun refresh() {
        if (!started) return
        val devices = InputDevice.getDeviceIds().asList().mapNotNull { InputDevice.getDevice(it) }
        val last = lastUsed?.let { id -> devices.firstOrNull { it.id == id } }
        if (last == null) lastUsed = null
        val pads = devices.map(PadDescriptor::of)
        family = choose(last?.let(PadDescriptor::of), pads)
        padConnected = pads.any { it.gamepad }
        state.controllersChanged(padConnected)
        if (tv) {
            // A TV's own input devices can report a gamepad source (TCL's "virtual-search") and a Bluetooth remote a joystick
            // (TCL's "BT_RC833A_B5 Consumer Control"): only a pad connected from outside that is no remote counts
            tvChoice.devicesChanged(devices.any { PadDescriptor.isGamepad(it) && it.isExternal && !InputKinds.isTvRemote(it) })
            val remoteDevice = devices.firstOrNull { InputKinds.isTvRemote(it) }
            defaultRemote = remoteDevice?.let { d -> remoteKeys.getOrPut(d.id) { RemoteKeys.of(d) } }
            // The remote is a controller that is there: without this its keys counted as the mouse or keyboard used before them, and a field
            // opened the system's keyboard
            state.controllersChanged(padConnected || remoteDevice != null)
            val inventory = devices.joinToString { "${it.name} ext=${it.isExternal} pad=${PadDescriptor.isGamepad(it)} remote=${InputKinds.isTvRemote(it)}" } // l10n-ignore
            if (inventory != loggedInventory) {
                loggedInventory = inventory
                com.limelight.diag.DiagLog.i("Glyphs", "TV input devices: $inventory") // l10n-ignore
            }
            updateRemote()
        }
        evaluate()
    }

    private fun evaluate() {
        val next = state.kind(fallback)
        if (next != kind) kind = next
    }

}

/**
 * On a TV, whether the hints show a pad's buttons instead of the remote's keys (owner, 2026-12-01): the remote is the default; a gamepad
 * connecting or a pad's press switches to the pad, a remote key back to the remote, and the last gamepad leaving returns to the remote.
 */
internal class TvGlyphChoice {
    var padChosen = false
        private set
    private var hadPad = false

    /** The external gamepads connected changed: [externalPad] whether one is connected now. */
    fun devicesChanged(externalPad: Boolean) {
        if (externalPad && !hadPad) padChosen = true
        if (!externalPad) padChosen = false
        hadPad = externalPad
    }

    fun padUsed() { padChosen = true }

    fun remoteUsed() { padChosen = false }
}

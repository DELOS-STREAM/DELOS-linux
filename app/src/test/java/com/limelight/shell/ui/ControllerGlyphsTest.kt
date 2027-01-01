package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerGlyphsTest {
    private fun pad(vendor: Int, product: Int, name: String, gamepad: Boolean = true) = PadDescriptor(vendor, product, name, gamepad)

    private val dualSense = pad(0x054c, 0x0ce6, "DualSense Wireless Controller")
    private val dualShock = pad(0x054c, 0x09cc, "Wireless Controller")
    private val proController = pad(0x057e, 0x2009, "Pro Controller")
    private val joyConL = pad(0x057e, 0x2006, "Joy-Con (L)")
    private val xbox = pad(0x045e, 0x0b12, "Xbox Wireless Controller")
    private val handheld = pad(0x2020, 0x0001, "Odin Controller")

    @Test fun `shoulder badges name the buttons as the hint bar's caps do`() {
        val l = GlyphRole.LEFT_SHOULDER
        val r = GlyphRole.RIGHT_SHOULDER
        // An AYN handheld's caps are Xbox's (fontSymbol), so its badges say LB / RB as its hint bar does, never L1 / R1
        assertEquals("LB", shoulderBadge(l, InputKind.CONTROLLER, PadFamily.AYN, null, pad = true))
        assertEquals("RB", shoulderBadge(r, InputKind.CONTROLLER, PadFamily.XBOX, null, pad = true))
        assertEquals("L1", shoulderBadge(l, InputKind.CONTROLLER, PadFamily.DUALSENSE, null, pad = true))
        assertEquals("R", shoulderBadge(r, InputKind.CONTROLLER, PadFamily.NINTENDO, null, pad = true))
        assertEquals("ZL", shoulderBadge(GlyphRole.LEFT_TRIGGER, InputKind.CONTROLLER, PadFamily.NINTENDO, null, pad = true))
        // The keyboard's [ and ] (the hint bar's keys); a trigger has no key
        assertEquals("[", shoulderBadge(l, InputKind.KEYBOARD, PadFamily.XBOX, null, pad = false))
        assertEquals("]", shoulderBadge(r, InputKind.KEYBOARD, PadFamily.XBOX, null, pad = true))
        assertEquals(null, shoulderBadge(GlyphRole.LEFT_TRIGGER, InputKind.KEYBOARD, PadFamily.XBOX, null, pad = false))
        // A TV remote's Channel keys, only where it has them
        val channel = RemoteKeys(setOf(RemoteKey.OK, RemoteKey.BACK, RemoteKey.CHANNEL_UP, RemoteKey.CHANNEL_DOWN))
        assertEquals("CH\u2212", shoulderBadge(l, InputKind.CONTROLLER, PadFamily.GENERIC, channel, pad = false))
        assertEquals("CH+", shoulderBadge(r, InputKind.CONTROLLER, PadFamily.GENERIC, channel, pad = false))
        assertEquals(null, shoulderBadge(r, InputKind.CONTROLLER, PadFamily.GENERIC, RemoteKeys(setOf(RemoteKey.OK, RemoteKey.BACK)), pad = false))
    }

    @Test fun `touch shows the shoulder badges only while a gamepad is connected`() {
        val badges = listOf(GlyphRole.LEFT_SHOULDER, GlyphRole.RIGHT_SHOULDER, GlyphRole.LEFT_TRIGGER, GlyphRole.RIGHT_TRIGGER)
        for (role in badges) assertEquals(null, shoulderBadge(role, InputKind.TOUCH, PadFamily.GENERIC, null, pad = false))
        assertEquals(listOf("LB", "RB", "LT", "RT"), badges.map { shoulderBadge(it, InputKind.TOUCH, PadFamily.XBOX, null, pad = true) })
        // The mouse keeps them, with or without a gamepad
        for (pad in listOf(false, true)) assertEquals("L1", shoulderBadge(GlyphRole.LEFT_SHOULDER, InputKind.POINTER, PadFamily.GENERIC, null, pad))
    }

    @Test fun `vendor picks the family`() {
        assertEquals(PadFamily.DUALSENSE, dualSense.family)
        assertEquals(PadFamily.DUALSENSE, pad(0x054c, 0x0df2, "DualSense Edge Wireless Controller").family)
        assertEquals(PadFamily.DUALSHOCK, dualShock.family)
        assertEquals(PadFamily.DUALSHOCK, pad(0x054c, 0x05c4, "Wireless Controller").family)
        assertEquals(PadFamily.NINTENDO, proController.family)
        assertEquals(PadFamily.NINTENDO, joyConL.family)
        assertEquals(PadFamily.XBOX, xbox.family)
    }

    @Test fun `name picks the family when the vendor is another`() {
        assertEquals(PadFamily.DUALSENSE, pad(0x1234, 1, "DualSense").family)
        assertEquals(PadFamily.DUALSHOCK, pad(0x1234, 1, "PlayStation 4 pad").family)
        assertEquals(PadFamily.NINTENDO, pad(0x1234, 1, "Nintendo Switch Pro Controller").family)
        assertEquals(PadFamily.XBOX, pad(0x1234, 1, "Xbox 360 Controller").family)
        assertEquals(PadFamily.GENERIC, handheld.family)
        assertEquals(PadFamily.GENERIC, pad(0, 0, "").family)
    }

    @Test fun `last used controller wins, else the first connected pad, else generic`() {
        assertEquals(PadFamily.NINTENDO, ControllerGlyphs.choose(proController, listOf(dualSense, proController)))
        assertEquals(PadFamily.DUALSENSE, ControllerGlyphs.choose(null, listOf(pad(0x046d, 1, "Keyboard", gamepad = false), dualSense, xbox)))
        assertEquals(PadFamily.GENERIC, ControllerGlyphs.choose(null, emptyList()))
        assertEquals(PadFamily.GENERIC, ControllerGlyphs.choose(null, listOf(pad(0x054c, 1, "Touchpad mouse", gamepad = false))))
        assertEquals(PadFamily.XBOX, ControllerGlyphs.choose(pad(0x054c, 1, "x", gamepad = false), listOf(xbox)))
    }

    @Test fun `family face labels preserve physical button positions`() {
        val roles = listOf(GlyphRole.SOUTH, GlyphRole.EAST, GlyphRole.WEST, GlyphRole.NORTH)
        val expected = mapOf(
            PadFamily.GENERIC to listOf(Symbols.PAD_XBOX_A, Symbols.PAD_XBOX_B, Symbols.PAD_XBOX_X, Symbols.PAD_XBOX_Y),
            PadFamily.XBOX to listOf(Symbols.PAD_XBOX_A, Symbols.PAD_XBOX_B, Symbols.PAD_XBOX_X, Symbols.PAD_XBOX_Y),
            PadFamily.DUALSENSE to listOf(Symbols.PAD_DUALSENSE_CROSS, Symbols.PAD_DUALSENSE_CIRCLE, Symbols.PAD_DUALSENSE_SQUARE, Symbols.PAD_DUALSENSE_TRIANGLE),
            PadFamily.DUALSHOCK to listOf(Symbols.PAD_DUALSHOCK4_CROSS, Symbols.PAD_DUALSHOCK4_CIRCLE, Symbols.PAD_DUALSHOCK4_SQUARE, Symbols.PAD_DUALSHOCK4_TRIANGLE),
            PadFamily.NINTENDO to listOf(Symbols.PAD_JOYCON_B, Symbols.PAD_JOYCON_A, Symbols.PAD_JOYCON_Y, Symbols.PAD_JOYCON_X),
        )
        expected.forEach { (family, symbols) -> assertEquals(family.name, symbols, roles.map(family::fontSymbol)) }
    }

    @Test fun `shoulders and triggers preserve each family and generic labels`() {
        val roles = listOf(GlyphRole.LEFT_SHOULDER, GlyphRole.RIGHT_SHOULDER, GlyphRole.LEFT_TRIGGER, GlyphRole.RIGHT_TRIGGER)
        val expected = mapOf(
            PadFamily.GENERIC to listOf(Symbols.PAD_DUALSENSE_L1, Symbols.PAD_DUALSENSE_R1, Symbols.PAD_DUALSENSE_L2, Symbols.PAD_DUALSENSE_R2),
            PadFamily.XBOX to listOf(Symbols.PAD_XBOX_LB, Symbols.PAD_XBOX_RB, Symbols.PAD_XBOX_LT, Symbols.PAD_XBOX_RT),
            PadFamily.DUALSENSE to listOf(Symbols.PAD_DUALSENSE_L1, Symbols.PAD_DUALSENSE_R1, Symbols.PAD_DUALSENSE_L2, Symbols.PAD_DUALSENSE_R2),
            PadFamily.DUALSHOCK to listOf(Symbols.PAD_DUALSHOCK4_L1, Symbols.PAD_DUALSHOCK4_R1, Symbols.PAD_DUALSHOCK4_L2, Symbols.PAD_DUALSHOCK4_R2),
            PadFamily.NINTENDO to listOf(Symbols.PAD_JOYCON_L, Symbols.PAD_JOYCON_R, Symbols.PAD_JOYCON_ZL, Symbols.PAD_JOYCON_ZR),
        )
        expected.forEach { (family, symbols) -> assertEquals(family.name, symbols, roles.map(family::fontSymbol)) }
    }

    @Test fun `menu stick dpad and guide glyphs belong to their physical family`() {
        val roles = listOf(GlyphRole.MENU_LEFT, GlyphRole.MENU_RIGHT, GlyphRole.LEFT_STICK, GlyphRole.RIGHT_STICK, GlyphRole.DPAD, GlyphRole.GUIDE, GlyphRole.TOUCHPAD)
        val expected = mapOf(
            PadFamily.GENERIC to listOf(Symbols.PAD_XBOX_VIEW, Symbols.PAD_XBOX_MENU, Symbols.PAD_XBOX_STICK_L_CLICK, Symbols.PAD_XBOX_STICK_R_CLICK, Symbols.PAD_XBOX_DPAD_NEUTRAL, Symbols.PAD_XBOX_GUIDE, Symbols.PAD_DUALSENSE_TOUCHPAD),
            PadFamily.XBOX to listOf(Symbols.PAD_XBOX_VIEW, Symbols.PAD_XBOX_MENU, Symbols.PAD_XBOX_STICK_L_CLICK, Symbols.PAD_XBOX_STICK_R_CLICK, Symbols.PAD_XBOX_DPAD_NEUTRAL, Symbols.PAD_XBOX_GUIDE, Symbols.PAD_DUALSENSE_TOUCHPAD),
            PadFamily.DUALSENSE to listOf(Symbols.PAD_DUALSENSE_CREATE, Symbols.PAD_DUALSENSE_OPTIONS, Symbols.PAD_DUALSENSE_STICK_L_CLICK, Symbols.PAD_DUALSENSE_STICK_R_CLICK, Symbols.PAD_DUALSENSE_DPAD_NEUTRAL, Symbols.PAD_DUALSENSE_PS, Symbols.PAD_DUALSENSE_TOUCHPAD),
            PadFamily.DUALSHOCK to listOf(Symbols.PAD_DUALSHOCK4_SHARE, Symbols.PAD_DUALSHOCK4_OPTIONS, Symbols.PAD_DUALSHOCK4_STICK_L_CLICK, Symbols.PAD_DUALSHOCK4_STICK_R_CLICK, Symbols.PAD_DUALSHOCK4_DPAD_NEUTRAL, Symbols.PAD_DUALSHOCK4_PS, Symbols.PAD_DUALSHOCK4_TOUCHPAD),
            PadFamily.NINTENDO to listOf(Symbols.PAD_JOYCON_MINUS, Symbols.PAD_JOYCON_PLUS, Symbols.PAD_JOYCON_STICK_L_CLICK, Symbols.PAD_JOYCON_STICK_R_CLICK, Symbols.PAD_JOYCON_DPAD_NEUTRAL, Symbols.PAD_JOYCON_HOME, Symbols.PAD_DUALSENSE_TOUCHPAD),
        )
        expected.forEach { (family, symbols) -> assertEquals(family.name, symbols, roles.map(family::fontSymbol)) }
    }

    @Test fun `AYN built-in roles and Xbox fallbacks match the physical caps`() {
        val ayn = PadFamily.AYN
        assertEquals(listOf(Symbols.PAD_AYN_A, Symbols.PAD_AYN_B, Symbols.PAD_AYN_X, Symbols.PAD_AYN_Y),
            listOf(GlyphRole.SOUTH, GlyphRole.EAST, GlyphRole.WEST, GlyphRole.NORTH).map(ayn::fontSymbol))
        assertEquals(listOf(Symbols.PAD_AYN_SELECT, Symbols.PAD_AYN_MENU, Symbols.PAD_AYN_HOME, Symbols.PAD_AYN_BACK),
            listOf(GlyphRole.MENU_LEFT, GlyphRole.MENU_RIGHT, GlyphRole.GUIDE, GlyphRole.BACK).map(ayn::fontSymbol))
        assertEquals(Symbols.PAD_AYN_DPAD_VERTICAL, ayn.fontSymbol(GlyphRole.DPAD_VERTICAL))
        for (role in listOf(GlyphRole.LEFT_SHOULDER, GlyphRole.RIGHT_TRIGGER, GlyphRole.LEFT_STICK, GlyphRole.TOUCHPAD)) {
            assertEquals(PadFamily.XBOX.fontSymbol(role), ayn.fontSymbol(role))
        }
        assertEquals(Symbols.ARROW_BACK, PadFamily.XBOX.fontSymbol(GlyphRole.BACK))
    }

    @Test fun `AYN firmware forwarded controllers keep their original family`() {
        assertEquals(PadFamily.AYN, pad(0x2020, 0x0111, "Odin Controller").family)
        assertEquals(PadFamily.AYN, pad(0x2020, 0x3001, "Odin2 Gamepad").family)
        assertEquals(PadFamily.XBOX, pad(0x2020, 0x0111, "Xbox Wireless Controller").family)
        assertEquals(PadFamily.DUALSENSE, pad(0x2020, 0x0111, "DualSense Wireless Controller").family)
        assertEquals(PadFamily.GENERIC, pad(0x2020, 0x0111, "Odin Controller", gamepad = false).family)
    }

    @Test fun `built-in AYN detection does not depend on device model or product ID`() {
        for (name in listOf("Thor Pad", "Odin 3 Controller", "Future handheld pad")) {
            assertEquals(PadFamily.AYN, pad(0, 0, name).copy(builtIn = true, aynHost = true).family)
            assertEquals(PadFamily.GENERIC, pad(0, 0, name).copy(builtIn = true).family)
        }
        assertEquals(PadFamily.XBOX, pad(PadDescriptor.VENDOR_MICROSOFT, 0, "Xbox Wireless Controller").copy(builtIn = false, aynHost = true).family)
        assertEquals(PadFamily.DUALSENSE, pad(PadDescriptor.VENDOR_SONY, 0x0ce6, "DualSense").copy(builtIn = false, aynHost = true).family)
        // The built-in pad keeps AYN's vendor in every firmware mode, even reported as external (Odin 2 Portal in Xbox mode).
        assertEquals(PadFamily.AYN, pad(0x2020, 0x0111, "Odin Controller").copy(builtIn = false, aynHost = true).family)
        assertEquals(PadFamily.AYN, pad(0x2020, 0x0112, "Xbox Wireless Controller").copy(builtIn = false, aynHost = true).family)
        assertEquals(PadFamily.DUALSENSE, pad(0x2020, 0x0111, "DualSense Wireless Controller").copy(builtIn = false, aynHost = true).family)
        assertEquals(PadFamily.XBOX, pad(0x2020, 0x0112, "Xbox Wireless Controller").copy(builtIn = false).family)
        assertEquals(PadFamily.GENERIC, pad(0, 0, "Keyboard", gamepad = false).copy(builtIn = true, aynHost = true).family)
    }

    @Test fun `every role on every controller resolves in both bundled fonts`() {
        val fonts = FontCoverageTest()
        for (style in listOf("phosphor_regular", "phosphor_fill")) {
            val covered = fonts.cmap(style)
            for (family in PadFamily.entries) for (role in GlyphRole.entries) {
                val codepoint = family.fontSymbol(role).single().code
                assertTrue("$family / $role is missing from $style", codepoint in covered)
            }
        }
    }
}

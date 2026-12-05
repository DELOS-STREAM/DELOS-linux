// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.binding.audio.VolumeController
import com.limelight.binding.audio.VolumeRoute
import com.limelight.desktop.input.SdlKeys
import com.limelight.desktop.input.ShellKeyMap
import com.limelight.desktop.nativeapi.SystemVolume
import com.limelight.shell.platform.ShellKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The volume keys reach the volume dial from either window, and the system's output reads as the dial shows it. */
class VolumeKeysTest {
    @Test fun theVolumeKeysAreKnownByTheirXKeyCode() {
        // The Steam Deck's volume buttons (AT keyboard KEY_VOLUMEUP/DOWN) and a keyboard's mute: evdev + 8
        assertEquals(ShellKeys.KEYCODE_VOLUME_UP, ShellKeyMap.fromXKeyCode(123))
        assertEquals(ShellKeys.KEYCODE_VOLUME_DOWN, ShellKeyMap.fromXKeyCode(122))
        assertEquals(ShellKeys.KEYCODE_VOLUME_MUTE, ShellKeyMap.fromXKeyCode(121))
        // XF86AudioPlay, and a synthetic event without an X key code
        assertEquals(ShellKeys.KEYCODE_UNKNOWN, ShellKeyMap.fromXKeyCode(172))
        assertEquals(ShellKeys.KEYCODE_UNKNOWN, ShellKeyMap.fromXKeyCode(0))
    }

    @Test fun theHdrWindowsVolumeKeysCarryAndroidsKeyCode() {
        assertEquals(ShellKeys.KEYCODE_VOLUME_UP, SdlKeys.toAwt(scancode = 128, keycode = 0x40000080)?.keyCode)
        assertEquals(ShellKeys.KEYCODE_VOLUME_DOWN, SdlKeys.toAwt(scancode = 129, keycode = 0x40000081)?.keyCode)
        assertEquals(ShellKeys.KEYCODE_VOLUME_MUTE, SdlKeys.toAwt(scancode = 127, keycode = 0x4000007f)?.keyCode)
        assertEquals(ShellKeys.KEYCODE_VOLUME_MUTE, SdlKeys.toAwt(scancode = 262, keycode = 0x40000106)?.keyCode)
        assertNull(SdlKeys.toAwt(scancode = 4, keycode = 'a'.code)?.keyCode)
    }

    @Test fun theSinksOutputGivesTheDialsGlyph() {
        // The Steam Deck's two sinks: "[Out] Speaker" (type Speaker) and "[Out] Headphones" (type Headphones)
        assertEquals(VolumeRoute.SPEAKER, SystemVolume.route(bus = 0, portType = 2, portNamed = false))
        assertEquals(VolumeRoute.HEADPHONES, SystemVolume.route(bus = 0, portType = SystemVolume.PORT_HEADPHONES, portNamed = true))
        // A USB headset or DAC, and an older server without port types that names the port
        assertEquals(VolumeRoute.HEADPHONES, SystemVolume.route(bus = SystemVolume.BUS_USB, portType = 0, portNamed = false))
        assertEquals(VolumeRoute.HEADPHONES, SystemVolume.route(bus = 0, portType = 0, portNamed = true))
        // Bluetooth headphones are Bluetooth whatever their port says; HDMI is a speaker
        assertEquals(VolumeRoute.BLUETOOTH, SystemVolume.route(bus = SystemVolume.BUS_BLUETOOTH, portType = SystemVolume.PORT_HEADPHONES, portNamed = true))
        assertEquals(VolumeRoute.SPEAKER, SystemVolume.route(bus = 0, portType = 10, portNamed = false))
    }

    @Test fun aReadingWithoutASinkLeavesTheKeysToTheDesktop() {
        assertNull(SystemVolume.output(IntArray(6)))
        assertEquals(VolumeController.Output(50, muted = true, route = VolumeRoute.SPEAKER),
            SystemVolume.output(intArrayOf(1, 50, 1, 0, 2, 0)))
    }
}

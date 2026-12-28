package com.limelight.binding.input;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/** The Shield TV reports a gamepad's Select as Back (#293): it becomes Select there and only there. */
public class ShieldGamepadSelectTest {
    @Test
    public void aGamepadsBackOnTheShieldIsSelect() {
        assertTrue(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, "SHIELD Android TV", true));
        assertTrue(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, "shield android tv", true));
    }

    @Test
    public void theShieldRemotesBackStaysBack() {
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, "SHIELD Android TV", false));
    }

    /** Android's generic layout: the scan code says Select, so Select + Start works there too; a real Back key has another. */
    @Test
    public void aSelectThatALayoutCallsBackIsSelectEverywhere() {
        assertTrue(ControllerHandler.isBackFromSelect(KeyEvent.KEYCODE_BACK, 314, true));
        assertFalse(ControllerHandler.isBackFromSelect(KeyEvent.KEYCODE_BACK, 158, true));
        assertFalse(ControllerHandler.isBackFromSelect(KeyEvent.KEYCODE_BACK, 314, false));
    }

    /** A handheld's own Back is the stream's button; a phone's and a TV's (its remote) opens the stream menu. */
    @Test
    public void onlyAHandheldsInternalBackIsTheStreams() {
        assertFalse(ControllerHandler.internalBackIsSystems(true, true, false));
        assertFalse(ControllerHandler.internalBackIsSystems(true, false, false));
        assertTrue(ControllerHandler.internalBackIsSystems(false, false, false));
        assertTrue(ControllerHandler.internalBackIsSystems(true, true, true));
    }

    @Test
    public void otherDevicesAndOtherKeysAreLeftAlone() {
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, "AYN Odin2 Portal", true));
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, null, true));
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BUTTON_B, "SHIELD Android TV", true));
    }
}

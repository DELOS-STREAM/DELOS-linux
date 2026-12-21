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

    @Test
    public void otherDevicesAndOtherKeysAreLeftAlone() {
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, "AYN Odin2 Portal", true));
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BACK, null, true));
        assertFalse(ControllerHandler.isShieldGamepadSelect(KeyEvent.KEYCODE_BUTTON_B, "SHIELD Android TV", true));
    }
}

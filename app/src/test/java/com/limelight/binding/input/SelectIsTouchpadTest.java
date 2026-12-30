package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.view.KeyEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.console.ConsoleConnection;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.StreamConnection;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/** Select is the game's left menu button with the gyroscope too: the PC then shows games a PlayStation pad, whose menu is the touchpad's press. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class SelectIsTouchpadTest extends PadOnAStream {
    private static final int SELECT = ControllerPacket.BACK_FLAG, TOUCHPAD = ControllerPacket.TOUCHPAD_FLAG, L1 = ControllerPacket.LB_FLAG, A = ControllerPacket.A_FLAG;

    /** A stream whose pad sends its motion. */
    private void motion(Class<? extends StreamConnection> host) throws ReflectiveOperationException {
        start(host);
        pad.needsClickpadEmulation = true;
    }

    @Test
    public void selectIsTheTouchpadFromThePressToTheRelease() throws Exception {
        motion(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals("at once", List.of(TOUCHPAD), told());
        down(KeyEvent.KEYCODE_BUTTON_A);
        up(KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(List.of(TOUCHPAD | A, TOUCHPAD), told());
        up(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(0), told());
    }

    /** A tap of L1 just before it is no combination. */
    @Test
    public void selectRightAfterL1IsStillTheTouchpad() throws Exception {
        motion(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_L1);
        up(KeyEvent.KEYCODE_BUTTON_L1);
        told();
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(TOUCHPAD), told());
    }

    @Test
    public void withL1ItIsCreateUntilSelectIsLetGo() throws Exception {
        motion(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_L1);
        told();
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals("L1 is part of it", List.of(SELECT), told());
        up(KeyEvent.KEYCODE_BUTTON_L1);
        assertEquals("no touchpad on the way out", List.of(SELECT), told());
        up(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(0), told());

        down(KeyEvent.KEYCODE_BUTTON_L1);
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        up(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals("L1 does not come back by itself", List.of(L1, SELECT, 0), told());
        up(KeyEvent.KEYCODE_BUTTON_L1);
        down(KeyEvent.KEYCODE_BUTTON_L1);
        assertEquals(List.of(0, L1), told());
    }

    @Test
    public void withoutMotionSelectStaysSelect() throws Exception {
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_L1);
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        up(KeyEvent.KEYCODE_BUTTON_L1);
        up(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(L1, L1 | SELECT, SELECT, 0), told());
    }

    /** A PlayStation console has its own rule for a pad without a touchpad (PsConnection). */
    @Test
    public void aConsoleKeepsItsRule() throws Exception {
        motion(ConsoleConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        up(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(SELECT, 0), told());
        idle(200);
        down(KeyEvent.KEYCODE_BUTTON_L1);
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(L1, TOUCHPAD), told());
    }

    /** Select + Start: Start completes the stream menu's buttons and never gets here (ButtonShortcut); Select's release does. */
    @Test
    public void nothingStaysPressedAfterTheStreamMenusButtons() throws Exception {
        motion(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        up(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(TOUCHPAD, 0), told());
    }

    private void usbWithMotion(byte type) throws Exception {
        SensorManager sensors = (SensorManager) ApplicationProvider.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        shadowOf(sensors).addSensor(org.robolectric.shadows.ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE));
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        start(NvConnection.class);
        usb(type);
    }

    @Test
    public void aUsbControllerFollowsTheSameRule() throws Exception {
        usbWithMotion(MoonBridge.LI_CTYPE_XBOX);
        for (int buttons : new int[] {SELECT, SELECT | A, 0, L1, L1 | SELECT, SELECT, 0}) report(buttons);
        assertEquals(List.of(TOUCHPAD, TOUCHPAD | A, 0, L1, SELECT, 0), told());
        // The Full keyboard takes the controllers with Select held
        report(SELECT);
        handler.setInputSuspended(true);
        assertEquals(List.of(TOUCHPAD, 0), told());
        handler.setInputSuspended(false);
        told();
        // Its buttons for the stream menu: the one that completes them is kept, Select is let go
        report(SELECT);
        report(SELECT | ControllerPacket.PLAY_FLAG);
        report(ControllerPacket.PLAY_FLAG);
        report(0);
        assertEquals(List.of(TOUCHPAD, 0), told());
    }

    @Test
    public void aUsbPlayStationPadKeepsItsButtons() throws Exception {
        usbWithMotion(MoonBridge.LI_CTYPE_PS);
        for (int buttons : new int[] {SELECT, 0, L1 | SELECT, 0, TOUCHPAD, 0}) report(buttons);
        assertEquals(List.of(SELECT, 0, L1 | SELECT, 0, TOUCHPAD, 0), told());
    }

    /** A pad that is unplugged with Select held lets go of the touchpad. */
    @Test
    public void aRemovedControllerLeavesNothingPressed() throws Exception {
        usbWithMotion(MoonBridge.LI_CTYPE_XBOX);
        com.limelight.binding.input.driver.AbstractController gone = org.mockito.Mockito.mock(com.limelight.binding.input.driver.AbstractController.class);
        org.mockito.Mockito.when(gone.getControllerId()).thenReturn(USB_PAD);
        report(SELECT);
        handler.deviceRemoved(gone);
        assertEquals(List.of(TOUCHPAD, 0), told());
    }
}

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

    /** A stream whose PC runs a PlayStation pad for player 1. */
    private void motion(Class<? extends StreamConnection> host) throws ReflectiveOperationException {
        prefs.multiController = false;
        start(host);
        pad.needsClickpadEmulation = ConsoleConnection.class.isAssignableFrom(host);
        asksForMotion(0);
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
        report(0);
        asksForMotion(0);
        told();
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

    /** The host makes an XBOX pad for it (its type is fixed there, or it was made for the touch controls): that has no touchpad. */
    @Test
    public void aPcWithoutAPlayStationPadGetsSelect() throws Exception {
        usbPad(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        report(0);
        told();
        report(SELECT);
        assertEquals("Select is never lost", List.of(SELECT), told());
        asksForMotion(0);
        report(SELECT | A);
        assertEquals("a press stays what it was sent as", List.of(SELECT | A), told());
        report(0);
        report(SELECT);
        assertEquals(List.of(0, TOUCHPAD), told());
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 0);
        report(0);
        report(SELECT);
        assertEquals("motion no longer wanted: the same pad", List.of(0, TOUCHPAD), told());
    }

    @Test
    public void everyPlayerHasHisOwn() throws Exception {
        prefs.multiController = true;
        start(NvConnection.class);
        usb(1, MoonBridge.LI_CTYPE_XBOX);
        usb(2, MoonBridge.LI_CTYPE_XBOX);
        for (int id : new int[] {1, 2}) handler.reportControllerState(id, 0, 0, 0, 0, 0, 0, 0);
        asksForMotion(1);
        told();
        handler.reportControllerState(1, SELECT, 0, 0, 0, 0, 0, 0);
        assertEquals(List.of(SELECT), told());
        handler.reportControllerState(2, SELECT, 0, 0, 0, 0, 0, 0);
        assertEquals(List.of(TOUCHPAD), told());
    }

    /** The PC keeps the pad it made while its player stays: the touch controls take over a DualSense's. */
    @Test
    public void theTouchControlsThatTakeOverAPlayStationPadPressItsTouchpad() throws Exception {
        java.util.Map<String, Object> values = new java.util.LinkedHashMap<>(prefs.geranosValues);
        values.put(com.limelight.binding.input.geranos.GeranosPrefs.ENABLED, true);
        prefs.setGeranos(values);
        start(NvConnection.class);
        com.limelight.binding.input.driver.AbstractController dualSense = usb(USB_PAD, MoonBridge.LI_CTYPE_PS);
        report(A);
        asksForMotion(0);
        told();
        report(SELECT);
        assertEquals("a PlayStation pad's own Create", List.of(SELECT), told());
        handler.deviceRemoved(dualSense);
        idle(1);
        told();
        touch(SELECT);
        touch(0);
        assertEquals(List.of(TOUCHPAD, 0), told());
    }

    @Test
    public void aPlayerWhoLeftTakesHisPadWithHim() throws Exception {
        prefs.multiController = true;
        start(NvConnection.class);
        com.limelight.binding.input.driver.AbstractController dualSense = usb(USB_PAD, MoonBridge.LI_CTYPE_PS);
        report(A);
        asksForMotion(0);
        handler.deviceRemoved(dualSense);
        usb(USB_PAD, MoonBridge.LI_CTYPE_XBOX);
        told();
        report(SELECT);
        assertEquals("the PC makes a new one", List.of(SELECT), told());
    }

    private void usbPad(byte type) throws Exception {
        start(NvConnection.class);
        usb(type);
    }

    private void touch(int buttons) { handler.reportOscState(buttons, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0); }

    /** Sunshine asks for motion exactly when it made a DualShock 4 or a DualSense for the player. */
    private void asksForMotion(int player) {
        handler.handleSetMotionEventState((short) player, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
    }

    /** Newer hosts make a Switch Pro pad for it and ask for its motion too; that one has no touchpad either. */
    @Test
    public void aSwitchPadsMinusIsNeverTheTouchpad() throws Exception {
        java.util.Map<String, Object> values = new java.util.LinkedHashMap<>(prefs.geranosValues);
        values.put(com.limelight.binding.input.geranos.GeranosPrefs.ENABLED, true);
        prefs.setGeranos(values);
        start(NvConnection.class);
        com.limelight.binding.input.driver.AbstractController switchPro = usb(USB_PAD, MoonBridge.LI_CTYPE_NINTENDO);
        report(A);
        asksForMotion(0);
        report(0);
        told();
        report(SELECT);
        assertEquals(List.of(SELECT), told());
        handler.deviceRemoved(switchPro);
        idle(1);
        told();
        touch(SELECT);
        touch(0);
        assertEquals("the PC keeps its pad for the touch controls", List.of(SELECT, 0), told());
    }

    @Test
    public void afterASwitchPadThePlayerStartsAnew() throws Exception {
        prefs.multiController = true;
        start(NvConnection.class);
        com.limelight.binding.input.driver.AbstractController switchPro = usb(USB_PAD, MoonBridge.LI_CTYPE_NINTENDO);
        report(A);
        asksForMotion(0);
        handler.deviceRemoved(switchPro);
        usb(USB_PAD, MoonBridge.LI_CTYPE_XBOX);
        report(A);
        asksForMotion(0);
        report(0);
        told();
        report(SELECT);
        assertEquals(List.of(TOUCHPAD), told());
    }

    /** Back in a game that kept running: Sunshine asks for the pad it kept as soon as the stream is there, before the first button. */
    @Test
    public void aSwitchPadAnnouncedAfterThePcAskedIsOneToo() throws Exception {
        start(NvConnection.class);
        asksForMotion(0);
        usb(MoonBridge.LI_CTYPE_NINTENDO);
        report(SELECT);
        assertEquals(List.of(SELECT), told());
    }
}

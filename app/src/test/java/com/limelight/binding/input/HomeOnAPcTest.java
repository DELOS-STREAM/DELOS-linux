package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.view.KeyEvent;

import com.limelight.console.ConsoleConnection;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/** Home (Guide) on a PC stream: a tap is Guide (#320), a hold Task View, and with another button Guide from then on, for Steam's chords. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class HomeOnAPcTest extends PadOnAStream {
    private static final int GUIDE = ControllerPacket.SPECIAL_BUTTON_FLAG, A = ControllerPacket.A_FLAG, B = ControllerPacket.B_FLAG;
    private static final int HOLD = GuideTapHold.HOLD_MS + 20;

    private void taskView(boolean opened) {
        verify(conn, opened ? atLeastOnce() : never()).sendKeyboardInput(anyShort(), anyByte(), anyByte(), anyByte());
    }

    @Test
    public void aTapIsOneGuidePress() throws Exception {
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_MODE);
        assertEquals("undecided", List.of(), told());
        idle(100);
        up(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(500);
        assertEquals("whatever Back is set to", List.of(GUIDE, 0), told());
        taskView(false);
        verify(gestures, never()).showGameMenu();
    }

    @Test
    public void aHoldIsTaskViewWithoutGuide() throws Exception {
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(HOLD);
        taskView(true);
        down(KeyEvent.KEYCODE_BUTTON_A);
        up(KeyEvent.KEYCODE_BUTTON_A);
        repeat(KeyEvent.KEYCODE_BUTTON_MODE);
        up(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(500);
        assertEquals("decided: a later button is only itself", List.of(A, 0), told());
    }

    @Test
    public void withAnotherButtonItIsGuideUntilItsRelease() throws Exception {
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_B);
        told();
        down(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(50);
        up(KeyEvent.KEYCODE_BUTTON_B);
        assertEquals("a button from before, and a release, are none", List.of(0), told());
        down(KeyEvent.KEYCODE_BUTTON_A);
        assertEquals("Guide first", List.of(GUIDE, GUIDE | A), told());
        idle(HOLD);
        up(KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(List.of(GUIDE), told());
        up(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(500);
        assertEquals("no pulse after it", List.of(0), told());
        taskView(false);
    }

    @Test
    public void aRecordedHomeAndAConsolesAreHeldFromThePress() throws Exception {
        recorded(KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_X);
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(HOLD);
        up(KeyEvent.KEYCODE_BUTTON_MODE);
        assertEquals(List.of(GUIDE, 0), told());
        taskView(false);
        handler.destroy();
        start(ConsoleConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_MODE);
        assertEquals(List.of(GUIDE), told());
        idle(HOLD);
        up(KeyEvent.KEYCODE_BUTTON_MODE);
        assertEquals(List.of(0), told());
        taskView(false);
    }

    @Test
    public void theMenuOrALostFocusForgetsIt() throws Exception {
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_BUTTON_MODE);
        handler.releaseGuide();
        idle(HOLD);
        repeat(KeyEvent.KEYCODE_BUTTON_MODE);
        up(KeyEvent.KEYCODE_BUTTON_MODE);
        idle(500);
        assertEquals(List.of(), told());
        taskView(false);
    }

    @Test
    public void aUsbControllersTapSurvivesItsNextReports() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(GUIDE);
        report(0);
        report(0);
        idle(20);
        report(0);
        assertEquals("the pulse is not cut off", GUIDE, (int) sent.get(sent.size() - 1));
        idle(500);
        assertEquals(List.of(0, GUIDE, 0), told());
        taskView(false);
    }

    @Test
    public void aUsbControllersHoldAndItsChords() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(GUIDE);
        idle(HOLD);
        report(0);
        idle(500);
        assertEquals(List.of(0), told());
        taskView(true);

        report(GUIDE | B);
        assertEquals("in one report", List.of(GUIDE, GUIDE | B), told());
        report(0);
        assertEquals("Guide goes, then the button", List.of(B, 0), told());

        // Running and shooting while Home is tapped is none; a new push and a new pull are
        report(0, 1f, 1f);
        report(GUIDE, 1f, 1f);
        report(GUIDE, .9f, .9f);
        assertEquals(List.of(0), told());
        report(GUIDE, 0, 1f);
        report(GUIDE, .8f, 1f);
        assertEquals(List.of(0, GUIDE), told());
        report(0);
        told();
        report(GUIDE);
        report(GUIDE, 0, .3f);
        assertEquals(List.of(0), told());
        report(GUIDE, 0, .8f);
        assertEquals(List.of(GUIDE), told());
    }

    @Test
    public void aUsbControllersHomeBelongsToTheOpenMenu() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        when(gestures.isStreamMenuOpen()).thenReturn(true);
        report(GUIDE);
        idle(HOLD);
        when(gestures.isStreamMenuOpen()).thenReturn(false);
        report(GUIDE);
        idle(HOLD);
        report(0);
        idle(500);
        assertEquals("held over the menu's end it is no new press", List.of(0), told());
        taskView(false);
    }
}

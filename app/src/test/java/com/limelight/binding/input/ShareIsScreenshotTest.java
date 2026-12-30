package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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

/** The controller's Share takes DELOS' own screenshot on every stream (owner, 2026-12-30) and does not reach the host. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class ShareIsScreenshotTest extends PadOnAStream {
    private static final int SHARE = ControllerPacket.MISC_FLAG, A = ControllerPacket.A_FLAG;

    @Test
    public void onePressIsOneScreenshotAndNothingForThePc() throws Exception {
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_MEDIA_RECORD);
        repeat(KeyEvent.KEYCODE_MEDIA_RECORD);
        up(KeyEvent.KEYCODE_MEDIA_RECORD);
        verify(gestures, times(1)).takeStreamScreenshot();
        assertEquals(List.of(), told());
        down(KeyEvent.KEYCODE_MEDIA_RECORD);
        verify(gestures, times(2)).takeStreamScreenshot();
    }

    /** A console's Create or View is the pad's Select, so nothing is lost there. */
    @Test
    public void onAConsoleItIsTheSame() throws Exception {
        start(ConsoleConnection.class);
        down(KeyEvent.KEYCODE_MEDIA_RECORD);
        up(KeyEvent.KEYCODE_MEDIA_RECORD);
        verify(gestures, times(1)).takeStreamScreenshot();
        usb(MoonBridge.LI_CTYPE_XBOX);
        for (int buttons : new int[] {SHARE, SHARE | A, 0}) report(buttons);
        idle(10);
        verify(gestures, times(2)).takeStreamScreenshot();
        assertEquals(List.of(0, A, 0), told());
        down(KeyEvent.KEYCODE_BUTTON_SELECT);
        assertEquals(List.of(ControllerPacket.BACK_FLAG), told());
    }

    /** DELOS Geranos' Create and a PlayStation pad's own buttons are the console's. */
    @Test
    public void theConsolesOwnButtonsStay() throws Exception {
        start(ConsoleConnection.class);
        handler.reportOscState(SHARE, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        handler.reportOscState(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        usb(MoonBridge.LI_CTYPE_PS);
        report(SHARE);
        report(0);
        idle(10);
        assertEquals(List.of(SHARE, 0, SHARE, 0), told());
        verify(gestures, never()).takeStreamScreenshot();
    }

    /** Recorded for the stream menu (here as part of a combination, whose first button does get this far). */
    @Test
    public void aRecordedShareStaysTheStreamMenus() throws Exception {
        recorded(KeyEvent.KEYCODE_MEDIA_RECORD, KeyEvent.KEYCODE_BUTTON_X);
        start(NvConnection.class);
        down(KeyEvent.KEYCODE_MEDIA_RECORD);
        up(KeyEvent.KEYCODE_MEDIA_RECORD);
        assertEquals(List.of(SHARE, 0), told());
        verify(gestures, never()).takeStreamScreenshot();
    }

    @Test
    public void aUsbControllersShareIsTheSame() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        for (int buttons : new int[] {SHARE, SHARE | A, SHARE, 0}) report(buttons);
        idle(10);
        verify(gestures, times(1)).takeStreamScreenshot();
        assertEquals(List.of(0, A, 0), told());
    }

    /** With the menu open or the Full keyboard up nothing happens, then or when it closes with Share still held. */
    @Test
    public void somethingElseHasTheInput() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        when(gestures.isStreamMenuOpen()).thenReturn(true);
        report(SHARE);
        when(gestures.isStreamMenuOpen()).thenReturn(false);
        report(SHARE);
        report(0);
        handler.setInputSuspended(true);
        report(SHARE);
        handler.setInputSuspended(false);
        report(SHARE);
        idle(10);
        verify(gestures, never()).takeStreamScreenshot();
    }

    /** A DualSense has no Share there: the bit is its mute button. */
    @Test
    public void aDualSensesMuteStaysThePcs() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_PS);
        report(SHARE);
        report(0);
        idle(10);
        assertEquals(List.of(SHARE, 0), told());
        verify(gestures, never()).takeStreamScreenshot();
    }
}

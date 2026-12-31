package com.limelight.binding.input;

import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GameGestures;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;

/**
 * Mouse emulation (A = left click, B = right click): a click held when the pad disconnects or
 * emulation is turned off must be released on the host (DELOS-STREAM/DELOS-android#98).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class ControllerMouseEmulationReleaseTest {
    private static final long T = 1_000_000;
    private static final int DEVICE_ID = 7;

    private NvConnection conn;
    private ControllerHandler handler;
    private ControllerHandler.InputDeviceContext pad;

    @Before
    public void setUp() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PreferenceConfiguration prefs =
                PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
        conn = mock(NvConnection.class);
        handler = new ControllerHandler(activity, conn, mock(GameGestures.class), prefs);
        try {
            shadowOf(Looper.getMainLooper()).idle();
        } catch (NullPointerException expectedNullBinder) {
            // nothing else is pending
        }
        // Events with device id 0 land in the default context; register it as a connected pad
        // so that the test can disconnect it.
        Field defaultField = ControllerHandler.class.getDeclaredField("defaultContext");
        defaultField.setAccessible(true);
        pad = (ControllerHandler.InputDeviceContext) defaultField.get(handler);
        Field contextsField = ControllerHandler.class.getDeclaredField("inputDeviceContexts");
        contextsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        ControllerHandler.Contexts<ControllerHandler.InputDeviceContext> contexts =
                (ControllerHandler.Contexts<ControllerHandler.InputDeviceContext>) contextsField.get(handler);
        pad.id = DEVICE_ID;
        contexts.put(pad);
        pad.toggleMouseEmulation();
    }

    @After
    public void tearDown() {
        handler.destroy();
    }

    private void pressA() {
        handler.handleButtonDown(new KeyEvent(T, T, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0, 0, 0, 0));
        verify(conn, times(1)).sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
    }

    @Test
    public void heldClickIsReleasedWhenThePadDisconnects() {
        pressA();
        handler.onInputDeviceRemoved(DEVICE_ID);
        verify(conn, times(1)).sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
        verify(conn, never()).sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
    }

    @Test
    public void heldClickIsReleasedWhenEmulationTurnsOff() {
        pressA();
        pad.toggleMouseEmulation();
        verify(conn, times(1)).sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
    }

    @Test
    public void nothingIsReleasedWhenNoClickIsHeld() {
        handler.onInputDeviceRemoved(DEVICE_ID);
        verify(conn, never()).sendMouseButtonUp(anyByte());
    }
}

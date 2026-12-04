package com.limelight.binding.input;

import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.nvstream.NvConnection;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GameGestures;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** A controller DELOS drives over USB rumbles through the rumble feel and the controller rumble intensity (DELOS-apple#58). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class ControllerHandlerRumbleTest {
    private ControllerHandler handler;

    private AbstractController usbController(int intensity) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
        prefs.controllerRumbleIntensity = intensity;
        handler = new ControllerHandler(activity, mock(NvConnection.class), mock(GameGestures.class), prefs);
        try {
            shadowOf(Looper.getMainLooper()).idle();
        } catch (NullPointerException expectedNullBinder) {
            // The Shield extensions bind a service that does not exist here
        }
        AbstractController controller = mock(AbstractController.class);
        when(controller.getControllerId()).thenReturn(7);
        handler.deviceAdded(controller);
        return controller;
    }

    @After
    public void tearDown() {
        handler.destroy();
    }

    @Test
    public void aUsbControllerRumblesAtTheChosenIntensity() {
        AbstractController controller = usbController(50);
        handler.handleRumble((short) 0, (short) 0x8000, (short) 0x4000);
        // 0x80 and 0x40 at 50 %, widened back to 16 bits
        verify(controller, atLeastOnce()).rumble(eq((short) (0x40 * 257)), eq((short) (0x20 * 257)));
    }

    @Test
    public void aUsbControllerAtFullIntensityKeepsTheHostStrength() {
        AbstractController controller = usbController(100);
        handler.handleRumble((short) 0, (short) 0x8000, (short) 0);
        verify(controller, atLeastOnce()).rumble(eq((short) (0x80 * 257)), anyShort());
    }
}

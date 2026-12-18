package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.binding.input.razer.RazerHaptics;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GameGestures;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * A Kishi V3 Pro XL asks a Vibepollo PC for the DualSense haptics waveform, and DualSense haptics stay rumble while no XL's
 * haptics interface plays them (DELOS-android#284).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class ControllerHandlerSensaTest {
    private ControllerHandler handler;
    private NvConnection conn;

    /** A controller DELOS's USB driver claims, with [vendorId]:[productId], reported once so it arrives at the host. */
    private void usbController(int vendorId, int productId) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
        conn = mock(NvConnection.class);
        handler = new ControllerHandler(activity, conn, mock(GameGestures.class), prefs);
        try {
            shadowOf(Looper.getMainLooper()).idle();
        } catch (NullPointerException expectedNullBinder) {
            // The Shield extensions bind a service that does not exist here
        }
        AbstractController controller = mock(AbstractController.class);
        when(controller.getControllerId()).thenReturn(7);
        when(controller.getVendorId()).thenReturn(vendorId);
        when(controller.getProductId()).thenReturn(productId);
        when(controller.getType()).thenReturn(MoonBridge.LI_CTYPE_XBOX);
        handler.deviceAdded(controller);
        handler.reportControllerState(7, 0, 0, 0, 0, 0, 0, 0);
    }

    private short arrivalCapabilities() {
        ArgumentCaptor<Short> capabilities = ArgumentCaptor.forClass(Short.class);
        verify(conn, atLeastOnce()).sendControllerArrivalEvent(anyByte(), anyShort(), anyByte(), anyInt(), capabilities.capture());
        return capabilities.getValue();
    }

    @After
    public void tearDown() {
        handler.destroy();
    }

    @Test
    public void aKishiXlAsksForTheHapticsWaveform() {
        usbController(RazerHaptics.VENDOR_ID, RazerHaptics.PRODUCT_KISHI_V3_PRO_XL);
        assertEquals(MoonBridge.LI_CCAP_HAPTICS_PCM, (short) (arrivalCapabilities() & MoonBridge.LI_CCAP_HAPTICS_PCM));
    }

    @Test
    public void aKishiV3ProOffersHaptics() {
        // The V3 Pro has the Razer HD Haptics interface too (#307)
        usbController(RazerHaptics.VENDOR_ID, RazerHaptics.PRODUCT_KISHI_V3_PRO);
        assertEquals(MoonBridge.LI_CCAP_HAPTICS_PCM, arrivalCapabilities() & MoonBridge.LI_CCAP_HAPTICS_PCM);
    }

    @Test
    public void consoleHapticsStayRumbleWithoutAnOpenKishiXl() {
        // The XL's gamepad is there, its haptics interface is not open: the units are left to the rumble levels
        usbController(RazerHaptics.VENDOR_ID, RazerHaptics.PRODUCT_KISHI_V3_PRO_XL);
        assertFalse(handler.handleSensaHaptics((short) 0, new byte[360], 360, 6000));
    }
}

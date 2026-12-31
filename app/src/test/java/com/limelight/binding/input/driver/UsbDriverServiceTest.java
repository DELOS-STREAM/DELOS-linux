package com.limelight.binding.input.driver;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.content.BroadcastReceiver;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.HashMap;

/** Which controllers DELOS' USB driver takes, and when. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = com.limelight.shadows.ShadowMoonBridge.class)
public class UsbDriverServiceTest {
    private final UsbManager usb = mock(UsbManager.class);
    private final UsbDriverService service = Robolectric.buildService(UsbDriverService.class).create().get();

    private Field field(String name) throws ReflectiveOperationException {
        Field field = UsbDriverService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private void plugIn() throws ReflectiveOperationException {
        UsbDevice dualSense = mock(UsbDevice.class);
        when(dualSense.getVendorId()).thenReturn(0x054c);
        when(dualSense.getProductId()).thenReturn(0x0ce6);
        when(usb.hasPermission(dualSense)).thenReturn(true);
        Intent attached = mock(Intent.class);
        when(attached.getAction()).thenReturn(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        when(attached.getParcelableExtra(UsbManager.EXTRA_DEVICE)).thenReturn(dualSense);
        ((BroadcastReceiver) field("receiver").get(service)).onReceive(service, attached);
    }

    @Test
    public void aControllerPluggedInAsTheStreamEndsStaysWithAndroid() throws ReflectiveOperationException {
        when(usb.getDeviceList()).thenReturn(new HashMap<>());
        field("usbManager").set(service, usb);
        UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) service.onBind(null);
        binder.start();
        plugIn();
        binder.stop();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        // Nobody would ever give it back
        verify(usb, never()).openDevice(any());

        binder.start();
        plugIn();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        verify(usb).openDevice(any());
    }
}

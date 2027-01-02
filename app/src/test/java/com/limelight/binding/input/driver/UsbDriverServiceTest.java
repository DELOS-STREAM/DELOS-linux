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

    /** Else the controller plays nothing for the whole stream: Android's device waits for the driver that never comes. */
    @Test
    public void aControllerThePlayerRefusesIsLeftToAndroid() throws ReflectiveOperationException {
        when(usb.getDeviceList()).thenReturn(new HashMap<>());
        field("usbManager").set(service, usb);
        UsbDriverListener listener = mock(UsbDriverListener.class);
        UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) service.onBind(null);
        binder.setListener(listener);
        binder.start();
        UsbDevice dualSense = mock(UsbDevice.class);
        when(dualSense.getDeviceName()).thenReturn("/dev/bus/usb/001/002");
        answer(dualSense, true);
        verify(listener, never()).deviceLeftToAndroid(any());
        answer(dualSense, false);
        verify(listener).deviceLeftToAndroid("/dev/bus/usb/001/002");
    }

    /** Permitted, but another app holds it, or the system does not open it. */
    @Test
    public void aControllerThatDoesNotOpenIsLeftToAndroid() throws ReflectiveOperationException {
        when(usb.getDeviceList()).thenReturn(new HashMap<>());
        field("usbManager").set(service, usb);
        UsbDriverListener listener = mock(UsbDriverListener.class);
        UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) service.onBind(null);
        binder.setListener(listener);
        binder.start();
        plugIn();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        verify(listener).deviceLeftToAndroid(any());
    }

    private void answer(UsbDevice device, boolean granted) throws ReflectiveOperationException {
        Intent answer = mock(Intent.class);
        when(answer.getAction()).thenReturn("com.limelight.USB_PERMISSION");
        when(answer.getParcelableExtra(UsbManager.EXTRA_DEVICE)).thenReturn(device);
        when(answer.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)).thenReturn(granted);
        ((BroadcastReceiver) field("receiver").get(service)).onReceive(service, answer);
    }
}

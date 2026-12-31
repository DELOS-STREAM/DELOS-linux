package com.limelight.binding.input.driver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** Xbox pads over USB: which devices are claimed, the init packets per model, rumble packets, start and stop. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class XboxUsbLifecycleTest {
    private final List<byte[]> sent = new ArrayList<>();
    private int removed;

    private final UsbDriverListener listener = new UsbDriverListener() {
        @Override public void reportControllerState(int id, int buttons, float lx, float ly, float rx, float ry, float lt, float rt) {}
        @Override public void reportControllerMotion(int id, byte type, float x, float y, float z) {}
        @Override public void deviceRemoved(AbstractController controller) { removed++; }
        @Override public void deviceAdded(AbstractController controller) {}
    };

    private static UsbEndpoint endpoint(int direction) {
        UsbEndpoint e = mock(UsbEndpoint.class);
        when(e.getDirection()).thenReturn(direction);
        return e;
    }

    private static UsbDevice device(int vid, int pid, int subclass, int protocol, UsbEndpoint... endpoints) {
        UsbInterface iface = mock(UsbInterface.class);
        when(iface.getInterfaceClass()).thenReturn(UsbConstants.USB_CLASS_VENDOR_SPEC);
        when(iface.getInterfaceSubclass()).thenReturn(subclass);
        when(iface.getInterfaceProtocol()).thenReturn(protocol);
        when(iface.getEndpointCount()).thenReturn(endpoints.length);
        for (int i = 0; i < endpoints.length; i++) when(iface.getEndpoint(i)).thenReturn(endpoints[i]);
        UsbDevice device = mock(UsbDevice.class);
        when(device.getVendorId()).thenReturn(vid);
        when(device.getProductId()).thenReturn(pid);
        when(device.getInterfaceCount()).thenReturn(1);
        when(device.getInterface(0)).thenReturn(iface);
        return device;
    }

    /** A connection whose OUT transfers succeed (recorded) unless [failOut]; IN transfers fail at once. */
    private UsbDeviceConnection connection(UsbEndpoint out, boolean failOut) {
        UsbDeviceConnection c = mock(UsbDeviceConnection.class);
        when(c.claimInterface(any(), anyBoolean())).thenReturn(true);
        when(c.releaseInterface(any())).thenReturn(true);
        when(c.bulkTransfer(any(), any(), anyInt(), anyInt())).thenAnswer(inv -> {
            if (inv.getArgument(0) != out) return -1;
            byte[] data = ((byte[]) inv.getArgument(1)).clone();
            sent.add(data);
            return failOut ? -1 : (int) inv.getArgument(2);
        });
        return c;
    }

    @Test public void onlyXboxInterfacesOfKnownVendorsAreClaimed() {
        assertTrue(XboxOneController.canClaimDevice(device(0x045e, 0x0b12, 71, 208)));
        assertFalse(XboxOneController.canClaimDevice(device(0x1234, 0x0b12, 71, 208)));
        assertFalse(XboxOneController.canClaimDevice(device(0x045e, 0x0b12, 93, 1)));
        assertTrue(Xbox360Controller.canClaimDevice(device(0x045e, 0x028e, 93, 1)));
        assertFalse(Xbox360Controller.canClaimDevice(device(0x045e, 0x028e, 71, 208)));
    }

    @Test public void anXboxOneStartsWithItsModelsInitPacketsAndStopsCleanly() {
        UsbEndpoint in = endpoint(UsbConstants.USB_DIR_IN), out = endpoint(UsbConstants.USB_DIR_OUT);
        UsbDevice device = device(0x0f0d, 0x0067, 71, 208, in, out);
        UsbDeviceConnection connection = connection(out, false);
        XboxOneController pad = new XboxOneController(device, connection, 3, listener);
        assertTrue(pad.start());
        // Hori's own packet and the 2015 firmware packet that every pad gets, with rising sequence numbers
        assertEquals(2, sent.size());
        assertEquals(0x01, sent.get(0)[0]);
        assertEquals(0x05, sent.get(1)[0]);
        assertEquals(sent.get(0)[2] + 1, sent.get(1)[2]);
        sent.clear();
        pad.rumble((short) 0x7fff, (short) 0x4000);
        pad.rumbleTriggers((short) 0x2000, (short) 0);
        assertEquals(2, sent.size());
        assertEquals(0x3f, sent.get(0)[8]);
        assertEquals(0x20, sent.get(0)[9]);
        assertEquals(0x10, sent.get(1)[6]);
        pad.stop();
        pad.stop();
        assertEquals("removed once", 1, removed);
        verify(connection).close();
    }

    @Test public void startFailsWithoutEndpointsOrWhenInitIsNotTaken() {
        UsbEndpoint in = endpoint(UsbConstants.USB_DIR_IN), out = endpoint(UsbConstants.USB_DIR_OUT);
        assertFalse(new XboxOneController(device(0x045e, 0x0b12, 71, 208, in), connection(out, false), 1, listener).start());
        assertFalse(new XboxOneController(device(0x045e, 0x0b12, 71, 208, in, in), connection(out, false), 1, listener).start());
        assertFalse(new XboxOneController(device(0x045e, 0x0b12, 71, 208, in, out), connection(out, true), 1, listener).start());
        UsbDeviceConnection refusing = mock(UsbDeviceConnection.class);
        when(refusing.claimInterface(any(), anyBoolean())).thenReturn(false);
        assertFalse(new XboxOneController(device(0x045e, 0x0b12, 71, 208, in, out), refusing, 1, listener).start());
    }

    @Test public void anXbox360LightsItsLedAndRumblesOnTheSmallAndLargeMotor() {
        UsbEndpoint in = endpoint(UsbConstants.USB_DIR_IN), out = endpoint(UsbConstants.USB_DIR_OUT);
        Xbox360Controller pad = new Xbox360Controller(device(0x045e, 0x028e, 93, 1, in, out), connection(out, false), 1, listener);
        assertTrue(pad.start());
        assertArrayEquals(new byte[] {0x01, 0x03, (byte) (2 + pad.getControllerId() % 4)}, sent.get(0));
        sent.clear();
        pad.rumble((short) 0x7f00, (short) 0x1000);
        pad.rumbleTriggers((short) 1, (short) 1);
        assertEquals(1, sent.size());
        assertEquals(0x7f, sent.get(0)[3]);
        assertEquals(0x10, sent.get(0)[4]);
        pad.stop();
    }

    /** The motors take 0 to 0x7f, as Linux' xpad sends them. */
    @Test public void anXboxOnesMotorsFollowTheStrongHalfToo() {
        UsbEndpoint in = endpoint(UsbConstants.USB_DIR_IN), out = endpoint(UsbConstants.USB_DIR_OUT);
        XboxOneController pad = new XboxOneController(device(0x045e, 0x0b12, 71, 208, in, out), connection(out, false), 1, listener);
        assertTrue(pad.start());
        pad.rumble((short) 0x8000, (short) 0xffff);
        assertEquals(0x40, sent.get(sent.size() - 1)[8]);
        assertEquals(0x7f, sent.get(sent.size() - 1)[9]);
        pad.rumbleTriggers((short) 0xffff, (short) 0x8000);
        assertEquals(0x7f, sent.get(sent.size() - 1)[6]);
        assertEquals(0x40, sent.get(sent.size() - 1)[7]);
        pad.stop();
    }
}

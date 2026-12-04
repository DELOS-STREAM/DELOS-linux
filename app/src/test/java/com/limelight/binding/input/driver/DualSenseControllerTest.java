package com.limelight.binding.input.driver;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import org.junit.Before;
import org.junit.Test;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class DualSenseControllerTest {
    private DualSenseController controller;
    private UsbDeviceConnection connection;
    private final List<byte[]> reports = new ArrayList<>();

    @Before public void connectOutputWithoutStartingAnInputThread() throws Exception {
        UsbDevice device = mock(UsbDevice.class);
        when(device.getVendorId()).thenReturn(0x054c);
        when(device.getProductId()).thenReturn(0x0ce6);
        connection = mock(UsbDeviceConnection.class);
        UsbEndpoint endpoint = mock(UsbEndpoint.class);
        controller = new DualSenseController(device, connection, 1, mock(UsbDriverListener.class));
        // Only replace USB discovery; exercise the real report builder and public output methods.
        Field output = DualSenseController.class.getDeclaredField("outEndpt");
        output.setAccessible(true);
        output.set(controller, endpoint);
        when(connection.bulkTransfer(eq(endpoint), any(byte[].class), anyInt(), eq(100))).thenAnswer(call -> {
            byte[] report = call.getArgument(1);
            assertEquals(report.length, (int) call.getArgument(2));
            reports.add(report.clone());
            return report.length;
        });
    }

    private byte[] latest() { return reports.get(reports.size() - 1); }
    private int u(byte[] report, int offset) { return report[offset] & 255; }

    @Test public void rumbleUsesUnsignedHighBytesAndCorrectLeftRightMotorOffsets() {
        controller.rumble((short) 0xabcd, (short) 0x1234);
        byte[] expected = new byte[63];
        expected[0] = 2; expected[1] = 3;
        expected[3] = 0x12; expected[4] = (byte) 0xab;
        expected[44] = 0x24; expected[47] = 64;
        assertArrayEquals(expected, latest());
        controller.rumble((short) 0xffff, (short) 0);
        assertEquals(255, u(latest(), 4)); assertEquals(0, u(latest(), 3));
        controller.rumble((short) 0x00ff, (short) 0x00ff);
        assertEquals(0, u(latest(), 4)); assertEquals(0, u(latest(), 3));
    }

    @Test public void audioHapticsClearsCompatibilityRumbleWithoutChangingTriggers() {
        controller.rumble((short) 0xffff, (short) 0x8000);
        controller.setAdaptiveTriggers((byte) 12, (byte) 1, (byte) 2, new byte[10], new byte[10]);
        controller.selectAudioHaptics();
        assertEquals(0, latest()[1]);
        assertEquals(0, latest()[3]);
        assertEquals(0, latest()[4]);
        assertEquals(2, latest()[11]);
        assertEquals(1, latest()[22]);
        controller.rumble((short) 0xffff, (short) 0);
        assertEquals(3, latest()[1]);
        assertEquals(255, u(latest(), 4));
    }

    @Test public void audioHapticsFirstStopsMotorsThatAreStillRunning() {
        controller.rumble((short) 0xffff, (short) 0x8000);
        int before = reports.size();
        controller.selectAudioHaptics();
        assertEquals(before + 2, reports.size());
        // The motors get an explicit zero with the rumble flags, then the report without them hands over to the voice coils
        byte[] stop = reports.get(before);
        assertEquals(3, stop[1]);
        assertEquals(0, stop[3]);
        assertEquals(0, stop[4]);
        assertEquals(0, latest()[1]);
    }

    @Test public void adaptiveTriggerModesAndTenParametersUseIndependentElevenByteBlocks() {
        byte[] left = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 99};
        byte[] right = {(byte) 0xff, 12, 13, 14, 15, 16, 17, 18, 19, 20};
        controller.setAdaptiveTriggers((byte) 0xff, (byte) 0x21, (byte) 0x26, left, right);
        byte[] report = latest();
        assertEquals(2, report[0]); assertEquals(12, report[1]);
        assertEquals(0x26, u(report, 11)); assertEquals(0x21, u(report, 22));
        assertArrayEquals(right, Arrays.copyOfRange(report, 12, 22));
        assertArrayEquals(Arrays.copyOf(left, 10), Arrays.copyOfRange(report, 23, 33));
        controller.setAdaptiveTriggers((byte) 8, (byte) 5, (byte) 0, new byte[10], new byte[10]);
        assertEquals(8, latest()[1]); assertEquals(5, latest()[22]);
        assertEquals(0x26, u(latest(), 11));
        assertArrayEquals(right, Arrays.copyOfRange(latest(), 12, 22));
        assertArrayEquals(new byte[10], Arrays.copyOfRange(latest(), 23, 33));
        int writes = reports.size();
        controller.setAdaptiveTriggers((byte) 3, (byte) 0, (byte) 0, left, right);
        assertEquals(writes, reports.size());
    }

    @Test public void changingColorPreservesRumbleAndTriggersAndStoppingResetsEffectsOnce() {
        controller.rumble((short) 0xffff, (short) 0x8000);
        controller.setAdaptiveTriggers((byte) 12, (byte) 1, (byte) 2, new byte[10], new byte[10]);
        controller.setLed((byte) 255, (byte) 128, (byte) 1);
        assertEquals(4, latest()[2]); assertEquals(0, latest()[1]);
        assertEquals(255, u(latest(), 4)); assertEquals(128, u(latest(), 3));
        assertEquals(2, latest()[11]); assertEquals(1, latest()[22]);
        assertEquals(255, u(latest(), 45)); assertEquals(128, u(latest(), 46)); assertEquals(1, latest()[47]);
        controller.stop();
        assertEquals(15, latest()[1]);
        assertEquals(0, latest()[3]); assertEquals(0, latest()[4]);
        assertArrayEquals(new byte[22], Arrays.copyOfRange(latest(), 11, 33));
        int writes = reports.size();
        controller.stop(); controller.rumble((short) 1, (short) 2);
        assertEquals(writes, reports.size());
        verify(connection, times(1)).close();
    }
}

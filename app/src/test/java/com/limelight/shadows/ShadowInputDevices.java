package com.limelight.shadows;

import android.view.InputDevice;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.Map;
import java.util.TreeMap;

/** The input devices connected to this device: those a test puts into {@link #CONNECTED} by their id, and takes out at its end. */
@Implements(InputDevice.class)
public class ShadowInputDevices {
    public static final Map<Integer, InputDevice> CONNECTED = new TreeMap<>();

    @Implementation
    protected static int[] getDeviceIds() { return CONNECTED.keySet().stream().mapToInt(i -> i).toArray(); }

    @Implementation
    protected static InputDevice getDevice(int id) { return CONNECTED.get(id); }
}

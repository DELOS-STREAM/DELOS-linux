package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.binding.input.geranos.GeranosPrefs;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GameGestures;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Which controllers are there for DELOS Geranos, and who player 1 is as it comes and goes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33}, shadows = {ShadowMoonBridge.class})
public class TouchControlsPlayerTest {
    public static class Device extends Activity {
        static InputManager inputs;

        @Override
        public Object getSystemService(String name) {
            return inputs != null && Context.INPUT_SERVICE.equals(name) ? inputs : super.getSystemService(name);
        }
    }

    private final Map<Integer, InputDevice> devices = new LinkedHashMap<>();
    private final PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
    private final NvConnection conn = mock(NvConnection.class);
    /** Controller number and mask of every packet. */
    private final List<String> sent = new ArrayList<>();
    private int told;
    private ControllerHandler handler;

    @Before
    public void setUp() {
        Device.inputs = mock(InputManager.class);
        when(Device.inputs.getInputDeviceIds()).thenAnswer(call -> devices.keySet().stream().mapToInt(i -> i).toArray());
        when(Device.inputs.getInputDevice(anyInt())).thenAnswer(call -> devices.get((Integer) call.getArgument(0)));
        doAnswer(call -> sent.add(call.getArgument(0) + "/" + call.getArgument(1)))
                .when(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        prefs.multiController = true;
        prefs.usbDriver = false;
    }

    @After
    public void tearDown() {
        Device.inputs = null;
        if (handler != null) handler.destroy();
    }

    private void start(boolean geranos, boolean onlyWithout) {
        Map<String, Object> values = new LinkedHashMap<>(prefs.geranosValues);
        values.put(GeranosPrefs.ENABLED, geranos);
        values.put(GeranosPrefs.ONLY_WITHOUT, onlyWithout);
        prefs.setGeranos(values);
        handler = new ControllerHandler(Robolectric.buildActivity(Device.class).setup().get(), conn, mock(GameGestures.class), prefs);
        idle();
        handler.setControllersListener(() -> told++);
    }

    private static void idle() {
        try {
            shadowOf(Looper.getMainLooper()).idle();
        } catch (NullPointerException expectedNullBinder) {
            // The Shield extensions bind a service that does not exist here
        }
    }

    private static InputDevice device(int sources, boolean axes, boolean virtual) {
        InputDevice device = mock(InputDevice.class);
        when(device.getSources()).thenReturn(sources);
        when(device.isVirtual()).thenReturn(virtual);
        if (axes) for (int axis : new int[] {MotionEvent.AXIS_X, MotionEvent.AXIS_Y}) {
            InputDevice.MotionRange range = range(axis);
            when(device.getMotionRange(eq(axis), anyInt())).thenReturn(range);
        }
        return device;
    }

    /** Android makes them only from its own code. */
    private static InputDevice.MotionRange range(int axis) {
        try {
            Constructor<?> made = InputDevice.MotionRange.class.getDeclaredConstructor(int.class, int.class, float.class, float.class, float.class, float.class, float.class);
            made.setAccessible(true);
            return (InputDevice.MotionRange) made.newInstance(axis, InputDevice.SOURCE_JOYSTICK, -1f, 1f, 0f, 0f, 0f);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static InputDevice pad() { return device(InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK, true, false); }

    private AbstractController usb(int id) {
        AbstractController controller = mock(AbstractController.class);
        when(controller.getControllerId()).thenReturn(id);
        when(controller.getType()).thenReturn(MoonBridge.LI_CTYPE_XBOX);
        handler.deviceAdded(controller);
        idle();
        return controller;
    }

    private void press(int id) { handler.reportControllerState(id, 0x1000, 0, 0, 0, 0, 0, 0); }

    private String last() { return sent.get(sent.size() - 1); }

    @Test
    public void onlyRealControllersCount() {
        devices.put(1, device(InputDevice.SOURCE_KEYBOARD, false, false));
        devices.put(2, device(InputDevice.SOURCE_MOUSE | InputDevice.SOURCE_TOUCHPAD, true, false));
        devices.put(3, device(InputDevice.SOURCE_GAMEPAD, false, false));
        devices.put(4, device(InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK, false, false));
        devices.put(5, device(InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD, false, false));
        devices.put(-1, device(InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK, true, true));
        start(true, true);
        assertEquals("a keyboard, a mouse, a fingerprint sensor, a remote and Android's virtual device", 0, handler.getControllers());
        devices.put(6, pad());
        handler.onInputDeviceAdded(6);
        assertEquals(1, handler.getControllers());
        AbstractController usb = usb(7);
        assertEquals(2, handler.getControllers());
        devices.remove(6);
        handler.onInputDeviceRemoved(6);
        handler.deviceRemoved(usb);
        idle();
        assertEquals(0, handler.getControllers());
        assertEquals("each told", 4, told);
    }

    @Test
    public void aPadTheUsbDriverTakesOverGoesAndComesBack() {
        devices.put(6, pad());
        start(true, true);
        List<Integer> seen = new ArrayList<>();
        handler.setControllersListener(() -> seen.add(handler.getControllers()));
        devices.remove(6);
        handler.onInputDeviceRemoved(6);
        usb(7);
        assertEquals(List.of(0, 1), seen);
    }

    @Test
    public void aControllerTakesPlayerOneOverFromTheTouchControlsAndGivesHimBack() {
        start(true, true);
        handler.setTouchControlsUp(true);
        handler.reportOscState(0x1000, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        assertEquals("0/1", last());
        AbstractController pad = usb(7);
        handler.reportOscState(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        handler.setTouchControlsUp(false);
        // The overlay repeats its release while the pad has not spoken yet
        handler.reportOscState(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        assertEquals("player 1 is kept for the pad", "0/1", last());
        press(7);
        assertEquals("the same player, no second one", "0/1", last());
        handler.deviceRemoved(pad);
        assertEquals("kept for the touch controls, which follow", "0/1", last());
        idle();
        handler.setTouchControlsUp(true);
        handler.reportOscState(0x1000, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        assertEquals("0/1", last());
        for (String packet : sent) assertEquals("0/1", packet);
    }

    @Test
    public void nobodyIsPlayerOneWhereThePadLeavesAndTheTouchControlsStayAway() {
        start(true, true);
        AbstractController first = usb(7);
        press(7);
        usb(8);
        press(8);
        assertEquals("1/3", last());
        handler.deviceRemoved(first);
        assertEquals("the second one plays on alone", "0/2", last());
    }

    @Test
    public void withoutTheTouchControlsThePadIsUnpluggedAsEver() {
        start(false, true);
        AbstractController pad = usb(7);
        press(7);
        handler.deviceRemoved(pad);
        assertEquals("0/0", last());
    }

    @Test
    public void besideAControllerTheTouchControlsAreTheSamePlayer() {
        start(true, false);
        handler.setTouchControlsUp(true);
        usb(7);
        press(7);
        handler.reportOscState(0x2000, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        for (String packet : sent) assertEquals("0/1", packet);
    }

    /** A Bluetooth pad whose battery dies: Android's own device, which has a player's number from its first key on. */
    @Test
    public void anAndroidPadGivesPlayerOneBackToo() {
        InputDevice bluetooth = PadSequencesTest.gamepad(5);
        devices.put(5, bluetooth);
        start(true, true);
        handler.handleButtonDown(PadSequencesTest.key(bluetooth, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A));
        handler.handleButtonUp(PadSequencesTest.key(bluetooth, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A));
        assertEquals("0/1", last());
        devices.remove(5);
        handler.onInputDeviceRemoved(5);
        assertEquals("the PC keeps player 1 for the touch controls", "0/1", last());
    }

    /** A handheld's own controls are player 1 without a number of their own, which another gamepad takes first. */
    @Test
    public void aHandheldPlaysOnWhenTheGamepadBesideItLeaves() {
        InputDevice own = PadSequencesTest.gamepad(4), bluetooth = PadSequencesTest.gamepad(5);
        when(own.isExternal()).thenReturn(false);
        devices.put(4, own);
        start(false, true);
        tap(own);
        assertEquals("0/1", last());
        devices.put(5, bluetooth);
        handler.onInputDeviceAdded(5);
        tap(bluetooth);
        assertEquals("0/1", last());
        devices.remove(5);
        handler.onInputDeviceRemoved(5);
        tap(own);
        assertEquals("the PC would drop what comes from a player who is not there", "0/1", last());
    }

    private void tap(InputDevice device) {
        handler.handleButtonDown(PadSequencesTest.key(device, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A));
        handler.handleButtonUp(PadSequencesTest.key(device, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A));
    }

    @Test
    public void aControllerOnlyOurUsbDriverRunsIsAwaited() {
        android.hardware.usb.UsbInterface face = mock(android.hardware.usb.UsbInterface.class);
        when(face.getInterfaceClass()).thenReturn(android.hardware.usb.UsbConstants.USB_CLASS_VENDOR_SPEC);
        when(face.getInterfaceSubclass()).thenReturn(93);
        when(face.getInterfaceProtocol()).thenReturn(1);
        android.hardware.usb.UsbDevice xbox = mock(android.hardware.usb.UsbDevice.class);
        when(xbox.getDeviceName()).thenReturn("/dev/bus/usb/001/002");
        when(xbox.getVendorId()).thenReturn(0x045e);
        when(xbox.getProductId()).thenReturn(0x028e);
        when(xbox.getInterfaceCount()).thenReturn(1);
        when(xbox.getInterface(0)).thenReturn(face);
        android.hardware.usb.UsbManager usb = (android.hardware.usb.UsbManager)
                ApplicationProvider.getApplicationContext().getSystemService(Context.USB_SERVICE);
        org.robolectric.Shadows.shadowOf(usb).addOrUpdateUsbDevice(xbox, true);
        start(true, true);
        assertEquals("the driver is off", false, handler.awaitsUsbController());
        prefs.usbDriver = true;
        assertEquals(true, handler.awaitsUsbController());
        usb(7);
        assertEquals("it is there", false, handler.awaitsUsbController());
    }
}

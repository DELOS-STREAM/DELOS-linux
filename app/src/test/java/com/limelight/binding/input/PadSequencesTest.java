package com.limelight.binding.input;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.hardware.BatteryState;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.input.InputManager;
import android.hardware.lights.LightsManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.console.ConsoleConnection;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSensor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** What a player holds while something else happens: the focus goes, the stream ends, a pad leaves or changes, two pads play at once. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class PadSequencesTest extends PadOnAStream {
    private static final int A = ControllerPacket.A_FLAG, B = ControllerPacket.B_FLAG, START = ControllerPacket.PLAY_FLAG,
            SELECT = ControllerPacket.BACK_FLAG, GUIDE = ControllerPacket.SPECIAL_BUTTON_FLAG;
    private static final int PAD = 5, FULL = 0x7FFE;

    /** An activity whose input devices are the test's. */
    public static class Device extends Activity {
        static InputManager inputs;
        static UsbManager usb;

        @Override
        public Object getSystemService(String name) {
            if (usb != null && Context.USB_SERVICE.equals(name)) return usb;
            return inputs != null && Context.INPUT_SERVICE.equals(name) ? inputs : super.getSystemService(name);
        }
    }

    private final Map<Integer, InputDevice> devices = new LinkedHashMap<>();

    @After
    public void forgetDevices() {
        Device.inputs = null;
        Device.usb = null;
    }

    /** A stream with a gamepad Android drives, and with the setting of its battery report. */
    private void startWithPad(Class<? extends com.limelight.nvstream.StreamConnection> host) throws ReflectiveOperationException {
        devices.put(PAD, gamepad(PAD));
        Device.inputs = mock(InputManager.class);
        when(Device.inputs.getInputDeviceIds()).thenAnswer(call -> devices.keySet().stream().mapToInt(i -> i).toArray());
        when(Device.inputs.getInputDevice(anyInt())).thenAnswer(call -> devices.get((Integer) call.getArgument(0)));
        prefs.usbDriver = false;
        start(host, Device.class);
    }

    static InputDevice gamepad(int id) {
        InputDevice device = mock(InputDevice.class);
        when(device.getId()).thenReturn(id);
        when(device.getName()).thenReturn("Pad");
        when(device.getSources()).thenReturn(InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK);
        when(device.isExternal()).thenReturn(true);
        when(device.hasKeys(any(int[].class))).thenAnswer(call -> new boolean[call.getArguments().length]);
        VibratorManager motors = mock(VibratorManager.class);
        when(motors.getVibratorIds()).thenReturn(new int[0]);
        when(device.getVibratorManager()).thenReturn(motors);
        Vibrator none = mock(Vibrator.class);
        when(device.getVibrator()).thenReturn(none);
        LightsManager lights = mock(LightsManager.class);
        when(lights.getLights()).thenReturn(List.of());
        when(device.getLightsManager()).thenReturn(lights);
        BatteryState battery = mock(BatteryState.class);
        when(battery.isPresent()).thenReturn(true);
        when(battery.getCapacity()).thenReturn(.5f);
        when(battery.getStatus()).thenReturn(BatteryState.STATUS_DISCHARGING);
        when(device.getBatteryState()).thenReturn(battery);
        for (int axis : new int[] {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ}) {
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

    /** An event of a [device]: a real one asks Android for it. */
    static KeyEvent key(InputDevice device, int action, int keyCode) {
        final long now = SystemClock.uptimeMillis();
        final int id = device.getId();
        KeyEvent event = mock(KeyEvent.class);
        when(event.getAction()).thenReturn(action);
        when(event.getKeyCode()).thenReturn(keyCode);
        when(event.getDeviceId()).thenReturn(id);
        when(event.getDevice()).thenReturn(device);
        when(event.getDownTime()).thenReturn(now - 100);
        when(event.getEventTime()).thenReturn(now);
        when(event.isFromSource(InputDevice.SOURCE_GAMEPAD)).thenReturn(true);
        when(event.hasNoModifiers()).thenReturn(true);
        return event;
    }

    private void padKey(int action, int keyCode) {
        KeyEvent event = key(devices.get(PAD), action, keyCode);
        assertTrue(action == KeyEvent.ACTION_DOWN ? handler.handleButtonDown(event) : handler.handleButtonUp(event));
    }

    private void padStick(float x) {
        MotionEvent event = mock(MotionEvent.class);
        InputDevice device = devices.get(PAD);
        when(event.getDeviceId()).thenReturn(PAD);
        when(event.getDevice()).thenReturn(device);
        when(event.getActionMasked()).thenReturn(MotionEvent.ACTION_MOVE);
        when(event.getAxisValue(MotionEvent.AXIS_X)).thenReturn(x);
        handler.handleMotionEvent(event);
    }

    private void stick(int action, float x) {
        MotionEvent.PointerProperties[] properties = {new MotionEvent.PointerProperties()};
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].setAxisValue(MotionEvent.AXIS_X, x);
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, 1, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_JOYSTICK, 0);
        handler.handleMotionEvent(event);
        event.recycle();
    }

    private Handler background() throws ReflectiveOperationException {
        Field field = ControllerHandler.class.getDeclaredField("backgroundThreadHandler");
        field.setAccessible(true);
        return (Handler) field.get(handler);
    }

    private void idleBackground(long ms) throws ReflectiveOperationException {
        shadowOf(background().getLooper()).idleFor(Duration.ofMillis(ms));
    }

    // ---- The focus goes ----

    /** Android tells a window that loses the focus with a stick pushed a CANCEL that repeats the stick's last place (InputState). */
    @Test
    public void aStickPushedAsTheFocusGoesIsLetGo() throws Exception {
        start(NvConnection.class);
        stick(MotionEvent.ACTION_MOVE, 1f);
        assertEquals(FULL, state[3]);
        stick(MotionEvent.ACTION_CANCEL, 1f);
        assertEquals("nobody would centre it any more", 0, state[3]);
    }

    /** A menu on the external display takes no focus, so Android cancels nothing. */
    @Test
    public void whatAPadHoldsAsTheMenuTakesTheInputIsLetGo() throws Exception {
        startWithPad(NvConnection.class);
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        padStick(1f);
        assertArrayEquals(new int[] {A, 0, 0, FULL, 0, 0, 0}, state);
        handler.releaseHeld();
        assertArrayEquals(new int[7], state);
    }

    @Test
    public void aStartTheFocusTookAwayTurnsNoMouseOn() throws Exception {
        prefs.mouseEmulation = true;
        start(NvConnection.class);
        long now = SystemClock.uptimeMillis() + 10_000;
        handler.handleButtonDown(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_START, 0, 0, 0, 0));
        handler.handleButtonUp(new KeyEvent(now, now + 2000, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_START, 0, 0, 0, 0, KeyEvent.FLAG_CANCELED));
        assertFalse(pad.mouseEmulationActive);
        assertEquals("but Start is let go", 0, state[0]);
        now += 10_000;
        handler.handleButtonDown(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_START, 0, 0, 0, 0));
        handler.handleButtonUp(new KeyEvent(now, now + 2000, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_START, 0, 0, 0, 0));
        assertTrue("the player's own release does", pad.mouseEmulationActive);
    }

    // ---- A wired DualSense the USB driver claims ----

    @Test
    public void aWiredDualSenseThePlayerDidNotGiveToTheDriverPlaysThroughAndroid() throws Exception {
        UsbDevice dualSense = mock(UsbDevice.class);
        when(dualSense.getDeviceName()).thenReturn("/dev/bus/usb/001/002");
        when(dualSense.getProductName()).thenReturn("Pad");
        when(dualSense.getVendorId()).thenReturn(0x054c);
        when(dualSense.getProductId()).thenReturn(0x0ce6);
        Device.usb = mock(UsbManager.class);
        when(Device.usb.getDeviceList()).thenReturn(new java.util.HashMap<>(Map.of("/dev/bus/usb/001/002", dualSense)));
        startWithPad(NvConnection.class);
        prefs.usbDriver = true;
        handler.setUsbClaimsDualSense(true);
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        padKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A);
        assertEquals("the driver's own controller would be a second player", List.of(), told());
        handler.deviceLeftToAndroid(dualSense.getDeviceName());
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(A, state[0]);
    }

    // ---- A controller over USB and the stream menu ----

    @Test
    public void aUsbControllersTriggerIsLetGoUnderTheOpenMenu() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(0, 0, 1f);
        assertEquals(255, state[1]);
        when(gestures.isStreamMenuOpen()).thenReturn(true);
        report(0, 0, 1f);
        assertEquals("the car would drive on", 0, state[1]);
    }

    @Test
    public void theButtonThatClosedTheMenuIsNoPressForTheGame() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        when(gestures.isStreamMenuOpen()).thenReturn(true);
        report(B);
        when(gestures.isStreamMenuOpen()).thenReturn(false);
        report(B);
        report(B | A);
        report(0);
        report(B);
        assertEquals("held over the menu's end B is none, pressed anew it is", List.of(0, A, 0, B), told());
    }

    @Test
    public void aUsbControllerThatLeavesLetsGoOfItsMenuButtons() throws Exception {
        start(NvConnection.class);
        AbstractController controller = usb(MoonBridge.LI_CTYPE_XBOX);
        report(SELECT);
        idle(1);
        verify(gestures).streamMenuKey(argThat(e -> e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT && e.getAction() == KeyEvent.ACTION_DOWN));
        handler.deviceRemoved(controller);
        idle(1);
        // Else the next controller's Start alone would open the menu
        verify(gestures).streamMenuKey(argThat(e -> e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT && e.getAction() == KeyEvent.ACTION_UP && e.isCanceled()));
    }

    // ---- The stream ends ----

    @Test
    public void nothingIsSentOnceTheStreamHasEnded() throws Exception {
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(0);
        handler.tapGuide();
        pad.toggleMouseEmulation();
        pad.leftStickX = FULL;
        handler.stop();
        told();
        idle(500);
        report(GUIDE);
        idle(500);
        handler.reportControllerMotion(USB_PAD, MoonBridge.LI_MOTION_TYPE_GYRO, 1, 1, 1);
        assertEquals("a tap's end, a report on its way", List.of(), told());
        verify(conn, never()).sendMouseMove(anyShort(), anyShort());
        verify(conn, never()).sendKeyboardInput(anyShort(), anyByte(), anyByte(), anyByte());
        verify(conn, never()).sendControllerMotionEvent(anyByte(), anyByte(), org.mockito.ArgumentMatchers.anyFloat(), org.mockito.ArgumentMatchers.anyFloat(),
                org.mockito.ArgumentMatchers.anyFloat());
    }

    // ---- Android reports the pad as changed ----

    @Test
    public void aPadThatChangesKeepsNoBatteryReportThePlayerTurnedOff() throws Exception {
        prefs.enableBatteryReport = false;
        startWithPad(NvConnection.class);
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        handler.onInputDeviceChanged(PAD);
        idleBackground(10);
        verify(conn, never()).sendControllerBatteryEvent(anyByte(), anyByte(), anyByte());
    }

    @Test
    public void aGuideHeldAsThePadChangesIsLetGo() throws Exception {
        startWithPad(ConsoleConnection.class);
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_MODE);
        assertEquals(GUIDE, state[0]);
        handler.onInputDeviceChanged(PAD);
        padKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_MODE);
        assertEquals("the console would hold its own button", 0, state[0]);
    }

    // ---- Motion ----

    private SensorManager sensors() throws ReflectiveOperationException {
        Field field = ControllerHandler.class.getDeclaredField("deviceSensorManager");
        field.setAccessible(true);
        return (SensorManager) field.get(handler);
    }

    private boolean gyroOn() throws ReflectiveOperationException { return !shadowOf(sensors()).getListeners().isEmpty(); }

    /** This device's own gyroscope plays for a pad without one. */
    private void deviceGyro() throws ReflectiveOperationException {
        shadowOf(sensors()).addSensor(ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE));
    }

    @Test
    public void inPictureInPictureTheGyroscopeRestsForAUsbControllerToo() throws Exception {
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        start(NvConnection.class);
        deviceGyro();
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        assertTrue(gyroOn());
        handler.disableSensors();
        assertFalse(gyroOn());
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        assertFalse("the PC asks again meanwhile", gyroOn());
        handler.enableSensors();
        idleBackground(1100);
        assertTrue("and after it plays on", gyroOn());
        handler.stop();
        assertFalse(gyroOn());
    }

    @Test
    public void aPadThatChangesInPictureInPictureLeavesTheGyroscopeOff() throws Exception {
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        startWithPad(NvConnection.class);
        deviceGyro();
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        assertTrue(gyroOn());
        handler.disableSensors();
        // Letting go of the pointer capture changes a pad with a touchpad
        handler.onInputDeviceChanged(PAD);
        idleBackground(1100);
        assertFalse(gyroOn());
        handler.enableSensors();
        idleBackground(1100);
        assertTrue(gyroOn());
    }

    // ---- Two controllers ----

    @Test
    public void twoPadsOfOnePlayerGiveTheStrongerStickAndTrigger() throws Exception {
        prefs.multiController = false;
        start(NvConnection.class);
        usb(1, MoonBridge.LI_CTYPE_XBOX);
        usb(2, MoonBridge.LI_CTYPE_XBOX);
        handler.reportControllerState(1, 0, -.25f, 0, 0, 0, .3f, 0);
        handler.reportControllerState(2, 0, 1f, 0, 0, 0, 1f, 0);
        assertEquals("no mix of both", FULL, state[3]);
        assertEquals(255, state[1]);
    }

    @Test
    public void twoUsbPadsNeverShareAStick() throws Exception {
        prefs.multiController = true;
        start(NvConnection.class);
        AtomicReference<String> wrong = new AtomicReference<>();
        doAnswer(call -> {
            int pad = (short) call.getArgument(0), x = (short) call.getArgument(5);
            if (pad == 0 ? x != 0 : x != FULL) wrong.compareAndSet(null, "player " + (pad + 1) + " " + x);
            return null;
        }).when(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        usb(1, MoonBridge.LI_CTYPE_XBOX);
        usb(2, MoonBridge.LI_CTYPE_XBOX);
        handler.reportControllerState(1, 0, 0, 0, 0, 0, 0, 0);
        handler.reportControllerState(2, 0, 1f, 0, 0, 0, 0, 0);
        // Every USB controller reports on a thread of its own
        Thread[] threads = {reports(1, 0, wrong), reports(2, 1f, wrong)};
        for (Thread thread : threads) thread.start();
        for (Thread thread : threads) thread.join();
        assertNull(wrong.get());
    }

    private Thread reports(int id, float x, AtomicReference<String> wrong) {
        return new Thread(() -> {
            for (int i = 0; i < 30_000 && wrong.get() == null; i++) handler.reportControllerState(id, 0, x, 0, 0, 0, 0, 0);
        });
    }

    /** The touch controls (main thread) and a USB controller are one player: the state sent last is the newest. */
    @Test
    public void aReleaseIsNotOvertakenByTheOtherPadsOlderState() throws Exception {
        prefs.multiController = false;
        start(NvConnection.class);
        usb(MoonBridge.LI_CTYPE_XBOX);
        CountDownLatch composed = new CountDownLatch(1), released = new CountDownLatch(1);
        Thread usb = new Thread(() -> report(A));
        doAnswer(call -> {
            if (Thread.currentThread() == usb) {
                composed.countDown();
                released.await(300, TimeUnit.MILLISECONDS);
            }
            hear((int) call.getArgument(2));
            return null;
        }).when(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        handler.reportOscState(B, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        usb.start();
        assertTrue(composed.await(5, TimeUnit.SECONDS));
        handler.reportOscState(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        released.countDown();
        usb.join();
        assertEquals("B was let go", A, (int) sent.get(sent.size() - 1));
    }

    /** The host's rumble comes on a native thread, where an exception ends the app. */
    @Test
    public void padsMayComeAndGoWhileTheGameRumbles() throws Exception {
        start(NvConnection.class);
        AtomicReference<Throwable> crash = new AtomicReference<>();
        boolean[] over = new boolean[1];
        Thread host = new Thread(() -> {
            try {
                while (!over[0]) handler.handleSetControllerLED((short) 9, (byte) 0, (byte) 0, (byte) 0);
            } catch (Throwable e) {
                crash.set(e);
            }
        });
        AbstractController[] pads = new AbstractController[4];
        for (int i = 0; i < pads.length; i++) pads[i] = usb(i, MoonBridge.LI_CTYPE_XBOX);
        host.start();
        for (int i = 0; i < 20_000 && crash.get() == null; i++) {
            handler.deviceRemoved(pads[i % 4]);
            handler.deviceAdded(pads[i % 4]);
        }
        over[0] = true;
        host.join();
        assertNull(crash.get());
    }

    // ---- A controller leaves and another one takes its player ----

    private void geranos() {
        Map<String, Object> values = new LinkedHashMap<>(prefs.geranosValues);
        values.put(com.limelight.binding.input.geranos.GeranosPrefs.ENABLED, true);
        prefs.setGeranos(values);
    }

    /** The PC keeps the player's pad and asks for motion only as it makes one. */
    private void theGyroscopeOutlivesTheController(Class<? extends com.limelight.nvstream.StreamConnection> host) throws Exception {
        prefs.multiController = true;
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        start(host);
        deviceGyro();
        AbstractController first = usb(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        assertTrue(gyroOn());
        handler.deviceRemoved(first);
        assertFalse(gyroOn());
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        idleBackground(1100);
        assertTrue(gyroOn());
    }

    @Test
    public void theNextControllerOfAPlayerThePcKeptGetsHisMotion() throws Exception {
        geranos();
        theGyroscopeOutlivesTheController(NvConnection.class);
    }

    /** It asks once, for the player, whatever pad he has. */
    @Test
    public void aConsolesMotionIsForThePlayer() throws Exception {
        theGyroscopeOutlivesTheController(ConsoleConnection.class);
    }

    @Test
    public void thePcsNewPadStartsWithoutMotion() throws Exception {
        prefs.multiController = true;
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        start(NvConnection.class);
        deviceGyro();
        AbstractController first = usb(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        handler.deviceRemoved(first);
        usb(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        idleBackground(1100);
        assertFalse("the PC has not asked for it", gyroOn());
    }

    @Test
    public void aPlayersMotionIsNotForAControllerWithoutANumber() throws Exception {
        prefs.multiController = true;
        start(NvConnection.class);
        usb(1, MoonBridge.LI_CTYPE_PS);
        usb(2, MoonBridge.LI_CTYPE_XBOX);
        handler.reportControllerState(1, A, 0, 0, 0, 0, 0, 0);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        handler.reportControllerState(2, 0, 0, 0, 0, 0, 0, 0);
        // The device is turned
        handler.disableSensors();
        handler.enableSensors();
        idleBackground(1100);
        handler.reportControllerState(2, SELECT, 0, 0, 0, 0, 0, 0);
        assertEquals("the PC runs an Xbox pad for player 2", SELECT, state[0]);
    }

    @Test
    public void whatAHandheldHoldsStaysHeldAsTheGamepadBesideItLeaves() throws Exception {
        prefs.multiController = true;
        InputDevice own = gamepad(4);
        when(own.isExternal()).thenReturn(false);
        devices.put(4, own);
        startWithPad(NvConnection.class);
        handler.handleButtonDown(key(own, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A));
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B);
        assertEquals(A | B, state[0]);
        devices.remove(PAD);
        handler.onInputDeviceRemoved(PAD);
        assertEquals("the gamepad's button goes, the handheld's stays", A, state[0]);
    }

    /** Another input of the same player right behind the last state of a controller that is pulled out. */
    @Test
    public void aControllerThatLeftHoldsNothingAnyMore() throws Exception {
        prefs.multiController = false;
        start(NvConnection.class);
        AbstractController pulled = usb(MoonBridge.LI_CTYPE_XBOX);
        report(A);
        boolean[] once = new boolean[1];
        doAnswer(call -> {
            state = new int[] {call.getArgument(2)};
            if (!once[0]) {
                once[0] = true;
                handler.reportOscState(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
            }
            return null;
        }).when(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        handler.deviceRemoved(pulled);
        assertEquals(0, state[0]);
    }

    // ---- One gyroscope for each player ----

    @Test
    public void aHandheldsGyroscopeWaitsForTheGamepadsToLeave() throws Exception {
        prefs.multiController = true;
        prefs.gamepadMotionSensors = true;
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        InputDevice own = gamepad(4);
        when(own.isExternal()).thenReturn(false);
        devices.put(4, own);
        startWithPad(NvConnection.class);
        InputDevice dualSense = devices.get(PAD);
        when(dualSense.getName()).thenReturn("DualSense Wireless Controller");
        SensorManager ofPad = mock(SensorManager.class);
        Sensor gyro = ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE);
        when(ofPad.getDefaultSensor(Sensor.TYPE_GYROSCOPE)).thenReturn(gyro);
        when(dualSense.getSensorManager()).thenReturn(ofPad);
        deviceGyro();
        padKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        verify(ofPad).registerListener(any(), eq(gyro), anyInt());
        handler.handleButtonDown(key(own, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B));
        idleBackground(1100);
        assertFalse("the gamepad aims", gyroOn());
        devices.remove(PAD);
        handler.onInputDeviceRemoved(PAD);
        assertTrue("now the handheld does", gyroOn());
    }

    private AbstractController usbDualSense() {
        AbstractController controller = mock(AbstractController.class);
        when(controller.getControllerId()).thenReturn(USB_PAD);
        when(controller.getType()).thenReturn(MoonBridge.LI_CTYPE_PS);
        when(controller.getCapabilities()).thenReturn((short) (MoonBridge.LI_CCAP_GYRO | MoonBridge.LI_CCAP_ACCEL));
        handler.deviceAdded(controller);
        report(A);
        handler.handleSetMotionEventState((short) 0, MoonBridge.LI_MOTION_TYPE_GYRO, (short) 100);
        handler.reportControllerMotion(USB_PAD, MoonBridge.LI_MOTION_TYPE_GYRO, 1, 2, 3);
        return controller;
    }

    @Test
    public void aUsbControllersOwnGyroscopeGoesBeforeTheDevices() throws Exception {
        prefs.gamepadMotionSensorsFallbackToDevice = true;
        start(NvConnection.class);
        deviceGyro();
        usbDualSense();
        assertFalse(gyroOn());
        verify(conn).sendControllerMotionEvent((byte) 0, MoonBridge.LI_MOTION_TYPE_GYRO, 1, 2, 3);
    }

    /** "Always takes motion input from this device". */
    @Test
    public void theDevicesGyroscopeGoesBeforeAUsbControllersWhereThePlayerWantsThat() throws Exception {
        prefs.gamepadMotionSensorsFallbackToDevice = prefs.forceMotionSensorsFallbackToDevice = true;
        start(NvConnection.class);
        deviceGyro();
        usbDualSense();
        assertTrue(gyroOn());
        verify(conn, never()).sendControllerMotionEvent((byte) 0, MoonBridge.LI_MOTION_TYPE_GYRO, 1, 2, 3);
    }

    /** The PC keeps the pad for the touch controls and would go on turning as it was told last. */
    @Test
    public void aGyroscopeThatLeavesTurnsNothingAnyMore() throws Exception {
        geranos();
        start(NvConnection.class);
        handler.deviceRemoved(usbDualSense());
        verify(conn).sendControllerMotionEvent((byte) 0, MoonBridge.LI_MOTION_TYPE_GYRO, 0, 0, 0);
    }
}

package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.InputDevice;
import android.view.KeyEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.binding.input.geranos.GeranosPrefs;
import com.limelight.nvstream.NvConnection;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GameGestures;
import com.limelight.utils.RumblePlayback;
import com.limelight.utils.RumblePresets;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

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

    // --- The touch controls: the game's rumble on this device ---

    /** An activity on a device whose motor the test reads. */
    public static class MotorActivity extends Activity {
        static VibratorManager motors;

        @Override
        public Object getSystemService(String name) {
            return motors != null && Context.VIBRATOR_MANAGER_SERVICE.equals(name) ? motors : super.getSystemService(name);
        }
    }

    /** A motor with amplitude control; the array holds the effect that plays, null while it rests. */
    private static Vibrator motor(VibrationEffect[] playing) {
        Vibrator motor = mock(Vibrator.class);
        when(motor.hasVibrator()).thenReturn(true);
        when(motor.hasAmplitudeControl()).thenReturn(true);
        doAnswer(call -> playing[0] = call.getArgument(0)).when(motor).vibrate(any(VibrationEffect.class), any(VibrationAttributes.class));
        doAnswer(call -> playing[0] = null).when(motor).cancel();
        return motor;
    }

    private final VibrationEffect[] device = new VibrationEffect[1];
    private PreferenceConfiguration prefs;

    private void touchPlay() { touchPlay(0); }

    private void touchPlay(int... ids) {
        MotorActivity.motors = mock(VibratorManager.class);
        Vibrator motor = motor(device);
        when(MotorActivity.motors.getDefaultVibrator()).thenReturn(motor);
        when(MotorActivity.motors.getVibratorIds()).thenReturn(ids);
        for (int id : ids) when(MotorActivity.motors.getVibrator(id)).thenReturn(motor);
        Activity activity = Robolectric.buildActivity(MotorActivity.class).setup().get();
        prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
        set(GeranosPrefs.ENABLED, true);
        handler = new ControllerHandler(activity, mock(NvConnection.class), mock(GameGestures.class), prefs);
        MotorActivity.motors = null;
    }

    private void set(String row, Object value) {
        Map<String, Object> values = new LinkedHashMap<>(prefs.geranosValues);
        values.put(row, value);
        prefs.setGeranos(values);
    }

    private void feel(RumblePresets preset) {
        prefs.rumbleProfile = preset.profile;
        prefs.rumbleTranslatorEnabled = preset.enabled;
    }

    /** What a preset makes of these motor strengths. */
    private static VibrationEffect translated(RumblePresets preset, int low, int high) {
        VibrationEffect[] playing = new VibrationEffect[1];
        new RumblePlayback(preset.profile).single(motor(playing), (short) low, (short) high);
        return playing[0];
    }

    @Test
    public void touchPlayGetsEveryPresetAtTheDevicesStrength() {
        touchPlay();
        Set<VibrationEffect> feels = new HashSet<>();
        for (RumblePresets preset : RumblePresets.values()) {
            feel(preset);
            prefs.vibrateFallbackToDeviceStrength = 100;
            handler.handleRumble((short) 0, (short) 0x6000, (short) 0x3000);
            assertEquals(preset.name(), translated(preset, 0x6000, 0x3000), device[0]);
            feels.add(device[0]);
            handler.handleRumble((short) 0, (short) 0, (short) 0);
            assertEquals(preset.name(), null, device[0]);
            prefs.vibrateFallbackToDeviceStrength = 50;
            handler.handleRumble((short) 0, (short) 0x6000, (short) 0x3000);
            assertEquals(preset.name() + " at half", translated(preset, 0x3000, 0x1800), device[0]);
            handler.handleRumble((short) 0, (short) 0, (short) 0);
        }
        assertEquals("each feels its own", RumblePresets.values().length, feels.size());
    }

    @Test
    public void theGamesVibrationHasItsOwnSwitch() {
        touchPlay();
        set(GeranosPrefs.HAPTICS, false);
        handler.handleRumble((short) 0, (short) 0x6000, (short) 0);
        assertTrue("the tick of a button is another switch", handler.isGameRumbling());
        // Off in the menu while the game holds a rumble: it ends, and nothing plays after it
        set(GeranosPrefs.RUMBLE, false);
        handler.refreshDeviceRumble();
        assertEquals(null, device[0]);
        handler.handleRumble((short) 0, (short) 0x7000, (short) 0);
        assertEquals(null, device[0]);
        assertFalse(handler.isGameRumbling());
        set(GeranosPrefs.RUMBLE, true);
        handler.refreshDeviceRumble();
        assertEquals("back on, the held rumble plays", translated(RumblePresets.ORIGINAL, 0x7000, 0), device[0]);
        // The controls go away and take it with them
        set(GeranosPrefs.ENABLED, false);
        handler.refreshDeviceRumble();
        assertEquals(null, device[0]);
    }

    @Test
    public void aNewStrengthReachesARumbleTheGameHolds() {
        touchPlay();
        handler.handleRumble((short) 0, (short) 0x4000, (short) 0);
        VibrationEffect before = device[0];
        prefs.vibrateFallbackToDeviceStrength = 200;
        handler.refreshDeviceRumble();
        assertNotEquals(before, device[0]);
        assertEquals(translated(RumblePresets.ORIGINAL, 0x8000, 0), device[0]);
    }

    /** A gamepad that plays as player 1, with this device's motor in it or with none. */
    private ControllerHandler.InputDeviceContext join(int id, Vibrator motor) throws ReflectiveOperationException {
        ControllerHandler.InputDeviceContext pad = handler.new InputDeviceContext();
        pad.id = id;
        pad.name = "pad " + id;
        pad.inputDevice = mock(InputDevice.class);
        when(pad.inputDevice.getId()).thenReturn(id);
        pad.vibrator = motor;
        pad.assignedControllerNumber = true;
        Field contexts = ControllerHandler.class.getDeclaredField("inputDeviceContexts");
        contexts.setAccessible(true);
        @SuppressWarnings("unchecked")
        ControllerHandler.Contexts<ControllerHandler.InputDeviceContext> pads = (ControllerHandler.Contexts<ControllerHandler.InputDeviceContext>) contexts.get(handler);
        pads.put(pad);
        return pad;
    }

    @Test
    public void aRumbleInPlaceOfAPadEndsWithThatPad() throws ReflectiveOperationException {
        touchPlay();
        set(GeranosPrefs.ENABLED, false);
        prefs.vibrateFallbackToDevice = true;
        join(5, null);
        handler.handleRumble((short) 0, (short) 0x6000, (short) 0);
        assertEquals("the pad has no motor", translated(RumblePresets.ORIGINAL, 0x6000, 0), device[0]);
        // The host may send no closing zero for a pad it removes
        handler.onInputDeviceRemoved(5);
        assertEquals(null, device[0]);
        handler.refreshDeviceRumble();
        assertEquals("nothing brings it back", null, device[0]);
    }

    @Test
    public void anotherPadOfPlayerOneKeepsTheRumble() throws ReflectiveOperationException {
        touchPlay();
        set(GeranosPrefs.ENABLED, false);
        prefs.vibrateFallbackToDevice = true;
        join(5, null);
        join(6, null);
        handler.handleRumble((short) 0, (short) 0x6000, (short) 0);
        handler.onInputDeviceRemoved(5);
        assertEquals(translated(RumblePresets.ORIGINAL, 0x6000, 0), device[0]);
        handler.onInputDeviceRemoved(6);
        assertEquals(null, device[0]);
    }

    @Test
    public void aPadThatJoinsATouchRumbleKeepsItsFirstValue() throws ReflectiveOperationException {
        touchPlay();
        handler.handleRumble((short) 0, (short) 0x6000, (short) 0);
        Field motor = ControllerHandler.class.getDeclaredField("deviceVibrator");
        motor.setAccessible(true);
        // A handheld's own buttons rumble with the device's motor, the one the touch controls used
        join(5, (Vibrator) motor.get(handler));
        handler.handleRumble((short) 0, (short) 0x4000, (short) 0);
        assertEquals(translated(RumblePresets.ORIGINAL, 0x4000, 0), device[0]);
        handler.handleRumble((short) 0, (short) 0, (short) 0);
        assertEquals(null, device[0]);
    }

    /** The volume keys are an input device of the phone; a press of them makes it known to the handler. */
    private void pressVolume() {
        InputDevice keys = PadSequencesTest.gamepad(3);
        when(keys.getName()).thenReturn("gpio-keys");
        when(keys.getSources()).thenReturn(InputDevice.SOURCE_KEYBOARD);
        when(keys.getKeyboardType()).thenReturn(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC);
        when(keys.isExternal()).thenReturn(false);
        KeyEvent volume = mock(KeyEvent.class);
        when(volume.getKeyCode()).thenReturn(KeyEvent.KEYCODE_VOLUME_UP);
        when(volume.getDeviceId()).thenReturn(3);
        when(volume.getDevice()).thenReturn(keys);
        assertFalse(handler.handleButtonDown(volume));
    }

    @Test
    public void thePhonesOwnKeysAreNoGamepadThatRumbles() {
        touchPlay();
        pressVolume();
        handler.handleRumble((short) 0, (short) 0x6000, (short) 0);
        assertEquals("at the strength of this device", translated(RumblePresets.ORIGINAL, 0x6000, 0), device[0]);
        handler.handleRumble((short) 0, (short) 0, (short) 0);
        set(GeranosPrefs.RUMBLE, false);
        handler.handleRumble((short) 0, (short) 0x6000, (short) 0);
        assertEquals("the game's vibration is off", null, device[0]);
    }

    /** The host's thread would end the app. */
    @Test
    public void aDeviceWithFourMotorsTakesTheTriggersRumbleAfterAVolumeKey() {
        touchPlay(0, 1, 2, 3);
        pressVolume();
        handler.handleRumbleTriggers((short) 0, (short) 0x6000, (short) 0x6000);
        assertEquals(null, device[0]);
    }
}

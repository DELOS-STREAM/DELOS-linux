package com.limelight.binding.input;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.nvstream.StreamConnection;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shell.data.ProfileStore;
import com.limelight.shell.settings.StreamMenuSettings;
import com.limelight.ui.GameGestures;

import org.junit.After;
import org.robolectric.Robolectric;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** A controller on a stream: its keys (Android) or reports (USB) in, the buttons the host is told out. */
abstract class PadOnAStream {
    static final int USB_PAD = 7;
    final GameGestures gestures = mock(GameGestures.class);
    final List<Integer> sent = new ArrayList<>();
    /** The state the host was told last: buttons, triggers, left stick, right stick. */
    volatile int[] state;
    final PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
    StreamConnection conn;
    ControllerHandler handler;
    ControllerHandler.InputDeviceContext pad;

    /** The buttons the player recorded for the stream menu, before {@link #start}. */
    static void recorded(Integer... keyCodes) {
        StreamMenuSettings.INSTANCE.setButtons(ProfileStore.Companion.currentSettings(ApplicationProvider.getApplicationContext()), Set.of(keyCodes));
    }

    void start(Class<? extends StreamConnection> host) throws ReflectiveOperationException { start(host, Activity.class); }

    void start(Class<? extends StreamConnection> host, Class<? extends Activity> device) throws ReflectiveOperationException {
        conn = mock(host);
        doAnswer(call -> {
            hear(call.getArgument(2), (byte) call.getArgument(3) & 0xff, (byte) call.getArgument(4) & 0xff,
                    (short) call.getArgument(5), (short) call.getArgument(6), (short) call.getArgument(7), (short) call.getArgument(8));
            return null;
        }).when(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        handler = new ControllerHandler(Robolectric.buildActivity(device).setup().get(), conn, gestures, prefs);
        // As in ControllerHandlerSendTest: the Shield extensions get their null binder now
        try {
            shadowOf(Looper.getMainLooper()).idle();
        } catch (NullPointerException expectedNullBinder) {
            // nothing else is pending
        }
        Field field = ControllerHandler.class.getDeclaredField("defaultContext");
        field.setAccessible(true);
        pad = (ControllerHandler.InputDeviceContext) field.get(handler);
    }

    @After
    public void tearDown() {
        if (handler != null) handler.destroy();
    }

    void down(int keyCode) { key(KeyEvent.ACTION_DOWN, keyCode, 0); }
    void repeat(int keyCode) { key(KeyEvent.ACTION_DOWN, keyCode, 1); }
    void up(int keyCode) { key(KeyEvent.ACTION_UP, keyCode, 0); }

    private void key(int action, int keyCode, int repeat) {
        KeyEvent event = new KeyEvent(0, SystemClock.uptimeMillis(), action, keyCode, repeat, 0, 0, 0);
        assertTrue(action == KeyEvent.ACTION_DOWN ? handler.handleButtonDown(event) : handler.handleButtonUp(event));
    }

    /** One state packet as the connection gets it. */
    void hear(int... now) {
        state = now;
        synchronized (sent) { sent.add(now[0]); }
    }

    AbstractController usb(byte type) { return usb(USB_PAD, type); }

    AbstractController usb(int id, byte type) {
        AbstractController controller = mock(AbstractController.class);
        when(controller.getControllerId()).thenReturn(id);
        when(controller.getType()).thenReturn(type);
        handler.deviceAdded(controller);
        return controller;
    }

    void report(int buttons) { report(buttons, 0, 0); }
    void report(int buttons, float stick, float trigger) { handler.reportControllerState(USB_PAD, buttons, stick, 0, 0, 0, trigger, 0); }

    static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** What was sent since the last call, without repeats of the same buttons. */
    List<Integer> told() {
        List<Integer> out = new ArrayList<>();
        for (int buttons : sent) if (out.isEmpty() || out.get(out.size() - 1) != buttons) out.add(buttons);
        sent.clear();
        return out;
    }
}

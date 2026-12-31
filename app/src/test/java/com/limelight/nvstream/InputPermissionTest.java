package com.limelight.nvstream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.FakeTlsHost;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.TestIdentity;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.input.HostInput;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The notice that the PC does not allow an input of this device: which permission, which input, once, and never for a host that does not say. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = android.app.Application.class, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
public class InputPermissionTest {
    private static final int ALL = 0x071F1F00;
    /** What Apollo gives a device paired after the first one: list and view, no input. */
    private static final int NEW_DEVICE = 0x03000000;

    private final Context context = ApplicationProvider.getApplicationContext();
    private final List<HostInput> told = new ArrayList<>();
    private final InputPermissionWatch watch = new InputPermissionWatch(told::add);
    private final List<String> notices = new CopyOnWriteArrayList<>();
    /** Everything else the start told its listener, for a failure's message. */
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private NvConnection connection;
    private FakeTlsHost host;

    @After
    public void end() throws Exception {
        if (connection != null) connection.stop();
        if (host != null) host.close();
    }

    private void useEverything() {
        for (HostInput input : HostInput.values()) watch.used(input);
    }

    @Test
    public void eachMissingBitIsToldForItsInputAlone() {
        int[] bits = {0x100, 0x200, 0x400, 0x800, 0x1000};
        HostInput[] inputs = {HostInput.CONTROLLER, HostInput.TOUCH, HostInput.PEN, HostInput.MOUSE, HostInput.KEYBOARD};
        for (int i = 0; i < bits.length; i++) {
            told.clear();
            watch.streamStarted(ALL & ~bits[i]);
            useEverything();
            assertEquals(Collections.singletonList(inputs[i]), told);
        }
    }

    @Test
    public void anInputIsToldOnceAStreamAndOnlyWhenItIsUsed() {
        watch.streamStarted(NEW_DEVICE);
        assertTrue(told.isEmpty());
        for (int i = 0; i < 3; i++) watch.used(HostInput.CONTROLLER);
        assertEquals(Collections.singletonList(HostInput.CONTROLLER), told);
        watch.used(HostInput.MOUSE);
        watch.used(HostInput.CONTROLLER);
        assertEquals(Arrays.asList(HostInput.CONTROLLER, HostInput.MOUSE), told);
        // The next stream says it again
        watch.streamStarted(NEW_DEVICE);
        watch.used(HostInput.CONTROLLER);
        assertEquals(3, told.size());
    }

    @Test
    public void allAllowedUnknownAndNotYetStreamingAreSilent() {
        useEverything();
        watch.streamStarted(-1);
        useEverything();
        watch.streamStarted(ALL);
        useEverything();
        assertTrue(told.isEmpty());
    }

    @Test
    public void aDeviceWithoutAnyPermissionIsToldForEveryInput() {
        watch.streamStarted(0);
        useEverything();
        assertEquals(EnumSet.allOf(HostInput.class), EnumSet.copyOf(told));
    }

    /** A real start against a local host: the permission is the one of this start's serverinfo, and every way to send an input counts as that input. */
    @Test
    public void aStreamTellsWhatItsOwnServerinfoForbids() throws Exception {
        start(NEW_DEVICE);
        // Neither what is sent without the player doing anything nor what ends an input counts
        Runnable nothing = () -> {
            connection.sendControllerInput((short) 0, (short) 1, 0, (byte) 0, (byte) 0, (short) 0, (short) 0, (short) 0, (short) 0);
            connection.sendControllerArrivalEvent((byte) 0, (short) 1, (byte) 1, 0, (short) 0);
            connection.sendKeyboardInput((short) 0x41, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
            connection.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
            connection.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0, 0, 0, 0, 0, 0, (short) 0);
        };
        nothing.run();
        // The start runs on its own thread: the first press after it is through is told
        long end = System.nanoTime() + 20_000_000_000L;
        while (notices.isEmpty() && System.nanoTime() < end) {
            connection.sendControllerInput((short) 0, (short) 1, ControllerPacket.A_FLAG, (byte) 0, (byte) 0, (short) 0, (short) 0, (short) 0, (short) 0);
            Thread.sleep(10);
        }
        assertEquals(calls.toString(), texts(HostInput.CONTROLLER), notices);
        connection.sendControllerInput((short) 0, (short) 1, 0, (byte) 0, (byte) 0, (short) 0x4000, (short) 0, (short) 0, (short) 0);
        nothing.run();
        assertEquals("once", texts(HostInput.CONTROLLER), notices);

        connection.sendMouseMove((short) 4, (short) 0);
        connection.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
        connection.sendMouseScroll((byte) 1);
        connection.sendKeyboardInput((short) 0x41, KeyboardPacket.KEY_DOWN, (byte) 0, (byte) 0);
        connection.sendUtf8Text("a");
        connection.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_DOWN, 0, .5f, .5f, 1, 0, 0, (short) 0);
        connection.sendPenEvent(MoonBridge.LI_TOUCH_EVENT_DOWN, (byte) 1, (byte) 0, .5f, .5f, 1, 0, 0, (short) 0, (byte) 0);
        assertEquals(texts(HostInput.CONTROLLER, HostInput.MOUSE, HostInput.KEYBOARD, HostInput.TOUCH, HostInput.PEN), notices);
    }

    private List<String> texts(HostInput... inputs) {
        List<String> texts = new ArrayList<>();
        for (HostInput input : inputs) texts.add(context.getString(input.denied));
        return texts;
    }

    private void start(int permission) throws Exception {
        TestIdentity pc = TestIdentity.create("pc");
        host = new FakeTlsHost(pc, "<root status_code=\"200\"><hostname>PC</hostname><appversion>7.1.431.-1</appversion><GfeVersion>3.23.0.74</GfeVersion>"
                + "<uniqueid>7C1D0A55-0000-4000-8000-00000000BEEF</uniqueid><HttpsPort>47984</HttpsPort><Permission>" + permission + "</Permission>"
                + "<PairStatus>1</PairStatus><currentgame>0</currentgame><state>SUNSHINE_SERVER_FREE</state>"
                + "<gamesession>1</gamesession><sessionUrl0>rtsp://127.0.0.1:48010</sessionUrl0></root>");
        StreamConfiguration config = new StreamConfiguration.Builder().setApp(new NvApp("Game", "APP", 7, false))
                // The shadow skips the static initializer that makes the default
                .setAudioConfiguration(new MoonBridge.AudioConfiguration(2, 0x3))
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_LOCAL).build();
        connection = new NvConnection(context, new ComputerDetails.AddressTuple("127.0.0.1", host.port()), host.port(), "client", config,
                TestIdentity.create("device"), pc.cert);
        connection.start(silent(AudioRenderer.class), new NoVideo(), silent(NvConnectionListener.class));
    }

    private static final class NoVideo extends VideoDecoderRenderer {
        @Override public int setup(int format, int width, int height, int redrawRate) { return 0; }
        @Override public void start() {}
        @Override public void stop() {}
        @Override public int submitDecodeUnit(byte[] decodeUnitData, int decodeUnitLength, int decodeUnitType, int frameNumber, int frameType, char frameHostProcessingLatency, long receiveTimeUs, long enqueueTimeUs) { return 0; }
        @Override public void cleanup() {}
        @Override public int getCapabilities() { return 0; }
        @Override public void setHdrMode(boolean enabled, byte[] hdrMetadata) {}
    }

    /** A listener or renderer that does nothing but keep the short notices. */
    private <T> T silent(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            if (method.getName().equals("displayTransientMessage")) notices.add((String) args[0]);
            else calls.add(method.getName() + Arrays.toString(args));
            Class<?> result = method.getReturnType();
            return result == boolean.class ? (Object) false : result == int.class ? (Object) 0 : null;
        }));
    }

    /** Every sender on its own: after the first one of a kind the others would prove nothing. */
    @Test
    public void everySenderCountsAlone() throws Exception {
        start(NEW_DEVICE);
        long end = System.nanoTime() + 20_000_000_000L;
        while (notices.isEmpty() && System.nanoTime() < end) {
            connection.sendMouseMove((short) 1, (short) 0);
            Thread.sleep(10);
        }
        java.lang.reflect.Field field = NvConnection.class.getDeclaredField("inputPermission");
        field.setAccessible(true);
        InputPermissionWatch ofStream = (InputPermissionWatch) field.get(connection);
        java.util.Map<String, Runnable> mouse = new java.util.LinkedHashMap<>();
        mouse.put("move", () -> connection.sendMouseMove((short) 1, (short) 0));
        mouse.put("position", () -> connection.sendMousePosition((short) 1, (short) 1, (short) 9, (short) 9));
        mouse.put("move as position", () -> connection.sendMouseMoveAsMousePosition((short) 1, (short) 1, (short) 9, (short) 9));
        mouse.put("button", () -> connection.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT));
        mouse.put("scroll", () -> connection.sendMouseScroll((byte) 1));
        mouse.put("horizontal scroll", () -> connection.sendMouseHScroll((byte) 1));
        mouse.put("fine scroll", () -> connection.sendMouseHighResScroll((short) 1));
        mouse.put("fine horizontal scroll", () -> connection.sendMouseHighResHScroll((short) 1));
        java.util.Map<String, Runnable> keyboard = new java.util.LinkedHashMap<>();
        keyboard.put("key", () -> connection.sendKeyboardInput((short) 0x41, KeyboardPacket.KEY_DOWN, (byte) 0, (byte) 0));
        keyboard.put("text", () -> connection.sendUtf8Text("a"));
        java.util.Map<String, Runnable> pad = new java.util.LinkedHashMap<>();
        pad.put("button", () -> controller(1, 0, 0));
        pad.put("trigger", () -> controller(0, 1, 0));
        pad.put("stick", () -> controller(0, 0, 1));
        java.util.Map<HostInput, java.util.Map<String, Runnable>> senders = new java.util.LinkedHashMap<>();
        senders.put(HostInput.MOUSE, mouse);
        senders.put(HostInput.KEYBOARD, keyboard);
        senders.put(HostInput.CONTROLLER, pad);
        senders.forEach((input, all) -> all.forEach((name, send) -> {
            ofStream.streamStarted(NEW_DEVICE);
            notices.clear();
            send.run();
            assertEquals(input + " " + name, texts(input), notices);
        }));
        ofStream.streamStarted(NEW_DEVICE);
        notices.clear();
        controller(0, 0, 0);
        assertTrue("a pad that is only plugged in", notices.isEmpty());
    }

    private void controller(int buttons, int trigger, int stick) {
        connection.sendControllerInput((short) 0, (short) 1, buttons, (byte) trigger, (byte) 0, (short) stick, (short) 0, (short) 0, (short) 0);
    }
}

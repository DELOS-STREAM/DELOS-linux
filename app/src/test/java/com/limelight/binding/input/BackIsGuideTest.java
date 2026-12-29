package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.driver.AbstractController;
import com.limelight.console.ConsoleConnection;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.StreamConnection;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.shell.data.ProfileStore;
import com.limelight.shell.settings.StreamMenuSettings;
import com.limelight.ui.GameGestures;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Back as the stream's own button: on a console the PS or XBOX button from the press to the release, on a PC Guide (a tap) and Task View (a
 * hold). Select + Start opens the stream menu before these keys get here (ButtonShortcutTest). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class BackIsGuideTest {
    private static final int GUIDE = ControllerPacket.SPECIAL_BUTTON_FLAG;
    private final GameGestures gestures = mock(GameGestures.class);
    private final List<Integer> sent = new ArrayList<>();
    private final PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext());
    private StreamConnection conn;
    private ControllerHandler handler;

    @Before
    public void setUp() throws Exception {
        conn = mock(ConsoleConnection.class);
        handler = handler();
    }

    /** A handler for a PC stream instead of a console's; [backGameBar]: "Back as Guide and Task View". */
    private void pc(boolean backGameBar) throws Exception {
        handler.destroy();
        sent.clear();
        conn = mock(NvConnection.class);
        prefs.backGameBar = backGameBar;
        handler = handler();
    }

    private ControllerHandler handler() throws Exception {
        doAnswer(call -> {
            sent.add(call.getArgument(2));
            return null;
        }).when(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        ControllerHandler made = new ControllerHandler(Robolectric.buildActivity(Activity.class).setup().get(), conn, gestures, prefs);
        // As in ControllerHandlerSendTest: the Shield extensions get their null binder now
        try {
            shadowOf(Looper.getMainLooper()).idle();
        } catch (NullPointerException expectedNullBinder) {
            // nothing else is pending
        }
        // The context without a device leaves Back to the system; a handheld's own controls do not
        Field field = ControllerHandler.class.getDeclaredField("defaultContext");
        field.setAccessible(true);
        ((ControllerHandler.InputDeviceContext) field.get(made)).ignoreBack = false;
        return made;
    }

    @After
    public void tearDown() {
        handler.destroy();
    }

    private void down(int keyCode, long at, int repeat) {
        assertTrue(handler.handleButtonDown(new KeyEvent(0, at, KeyEvent.ACTION_DOWN, keyCode, repeat, 0, 0, 0)));
    }

    private void up(int keyCode, long at) {
        assertTrue(handler.handleButtonUp(new KeyEvent(0, at, KeyEvent.ACTION_UP, keyCode, 0, 0, 0, 0)));
    }

    private void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    @Test
    public void backIsHeldForAsLongAsTheFingerHoldsIt() {
        down(KeyEvent.KEYCODE_BACK, 0, 0);
        assertEquals("on the press, not after a hold", List.of(GUIDE), sent);
        idle(3000);
        down(KeyEvent.KEYCODE_BACK, 3000, 1);
        assertEquals(List.of(GUIDE), sent);
        up(KeyEvent.KEYCODE_BACK, 3000);
        assertEquals(List.of(GUIDE, 0), sent);
        verify(gestures, never()).showGameMenu();
    }

    @Test
    public void aShortBackIsAShortPressAndNoMenu() {
        down(KeyEvent.KEYCODE_BACK, 0, 0);
        up(KeyEvent.KEYCODE_BACK, 40);
        idle(1000);
        assertEquals(List.of(GUIDE, 0), sent);
        verify(gestures, never()).showGameMenu();
    }

    @Test
    public void aMenuOrALostFocusLetsGoAndTheRestOfTheHoldDoesNotPressAgain() {
        down(KeyEvent.KEYCODE_BACK, 0, 0);
        handler.releaseGuide();
        assertEquals(List.of(GUIDE, 0), sent);
        down(KeyEvent.KEYCODE_BACK, 800, 9);
        up(KeyEvent.KEYCODE_BACK, 900);
        handler.releaseGuide();
        assertEquals("neither the repeats nor the release reach the console", List.of(GUIDE, 0), sent);
        down(KeyEvent.KEYCODE_BACK, 2000, 0);
        assertEquals("a new press counts", List.of(GUIDE, 0, GUIDE), sent);
    }

    @Test
    public void theSystemsBackGestureIsOneShortPress() {
        handler.tapGuide();
        assertEquals(List.of(GUIDE), sent);
        idle(500);
        assertEquals(List.of(GUIDE, 0), sent);
    }

    @Test
    public void onAPcATapIsOneCleanGuideAndAHoldIsTaskView() throws Exception {
        assertTrue("on unless the player chose otherwise", prefs.backGameBar);
        pc(true);
        down(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis(), 0);
        assertEquals("undecided", List.of(), sent);
        up(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis());
        assertEquals(List.of(GUIDE), sent);
        idle(500);
        assertEquals("let go by itself", List.of(GUIDE, 0), sent);

        sent.clear();
        down(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis(), 0);
        idle(GuideTapHold.WINDOWS_HOLD_MS + 50);
        up(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis());
        idle(500);
        assertEquals("no Guide with it", List.of(), sent);
        verify(conn, atLeastOnce()).sendKeyboardInput(anyShort(), anyByte(), anyByte(), anyByte());
        verify(gestures, never()).showGameMenu();
    }

    @Test
    public void withThePreferenceOffATapOpensTheMenuAndAHoldIsGuide() throws Exception {
        pc(false);
        down(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis(), 0);
        up(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis());
        verify(gestures).showGameMenu();
        down(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis(), 0);
        idle(GuideTapHold.HOLD_MS + 50);
        assertEquals(List.of(GUIDE), sent);
        handler.releaseGuide();
        assertEquals("a lost focus lets go of it", List.of(GUIDE, 0), sent);
    }

    /** Back held while Select + Start open the menu: it must not act once the menu is there. */
    @Test
    public void aBackThatIsNotDecidedYetDoesNothingBehindTheMenu() throws Exception {
        pc(true);
        down(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis(), 0);
        handler.releaseGuide();
        idle(GuideTapHold.WINDOWS_HOLD_MS + 50);
        down(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis(), 5);
        up(KeyEvent.KEYCODE_BACK, SystemClock.uptimeMillis());
        idle(500);
        assertEquals(List.of(), sent);
        verify(conn, never()).sendKeyboardInput(anyShort(), anyByte(), anyByte(), anyByte());
    }

    @Test
    public void theGuideButtonIsLetGoWithTheMenuToo() {
        down(KeyEvent.KEYCODE_BUTTON_MODE, 0, 0);
        handler.releaseGuide();
        down(KeyEvent.KEYCODE_BUTTON_MODE, 900, 3);
        assertEquals(List.of(GUIDE, 0), sent);
    }

    /** Android sees nothing of a controller DELOS drives over USB: its Select + Start open the menu on every stream, over the Full keyboard too. */
    @Test
    public void aUsbControllersSelectAndStartReachTheMenuAndNothingStaysPressed() throws Exception {
        pc(true);
        AbstractController pad = mock(AbstractController.class);
        when(pad.getControllerId()).thenReturn(7);
        when(pad.getType()).thenReturn(MoonBridge.LI_CTYPE_XBOX);
        handler.deviceAdded(pad);
        final int select = ControllerPacket.BACK_FLAG, start = ControllerPacket.PLAY_FLAG;
        List<String> keys = new ArrayList<>();
        when(gestures.streamMenuKey(any())).thenAnswer(call -> {
            KeyEvent key = call.getArgument(0);
            keys.add((key.getAction() == KeyEvent.ACTION_DOWN ? "+" : "-") + key.getKeyCode());
            return false;
        });
        for (int flags : new int[] {select, select | start, start, 0}) handler.reportControllerState(7, flags, 0, 0, 0, 0, 0, 0);
        idle(10);
        assertEquals(List.of("+109", "+108", "-109", "-108"), keys);
        assertEquals("the completing button is kept from the game", List.of(select, select, 0, 0), sent);

        keys.clear();
        handler.setInputSuspended(true);
        sent.clear();
        for (int flags : new int[] {select | start, 0}) handler.reportControllerState(7, flags, 0, 0, 0, 0, 0, 0);
        idle(10);
        assertEquals(4, keys.size());
        assertEquals(List.of(), sent);
    }

    private void usbPad() {
        AbstractController pad = mock(AbstractController.class);
        when(pad.getControllerId()).thenReturn(7);
        when(pad.getType()).thenReturn(MoonBridge.LI_CTYPE_XBOX);
        handler.deviceAdded(pad);
    }

    /** The B that closes a first-use hint is the hint's: the game hears neither its press nor its release; the next B is the game's again. */
    @Test
    public void aUsbControllersBForAHintIsNotTheGames() throws Exception {
        pc(true);
        usbPad();
        final int a = ControllerPacket.A_FLAG, b = ControllerPacket.B_FLAG;
        when(gestures.isStreamHintOpen()).thenReturn(true);
        handler.reportControllerState(7, b, 0, 0, 0, 0, 0, 0);
        when(gestures.isStreamHintOpen()).thenReturn(false);
        for (int flags : new int[] {b | a, 0, b}) handler.reportControllerState(7, flags, 0, 0, 0, 0, 0, 0);
        assertEquals(List.of(0, a, 0, b), sent);
    }

    /** The player's own buttons, a trigger among them, reach the menu; the one that completes them is kept from the game. */
    @Test
    public void aUsbControllersOwnMenuButtonsReachTheMenu() throws Exception {
        StreamMenuSettings.INSTANCE.setButtons(ProfileStore.Companion.currentSettings(ApplicationProvider.getApplicationContext()),
                Set.of(KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_L2));
        pc(true);
        usbPad();
        List<Integer> keys = new ArrayList<>();
        when(gestures.streamMenuKey(any())).thenAnswer(call -> keys.add(((KeyEvent) call.getArgument(0)).getKeyCode()));
        List<Byte> pulls = new ArrayList<>();
        doAnswer(call -> pulls.add(call.getArgument(3))).when(conn)
                .sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort());
        handler.reportControllerState(7, ControllerPacket.LS_CLK_FLAG, 0, 0, 0, 0, 0, 0);
        handler.reportControllerState(7, ControllerPacket.LS_CLK_FLAG, 0, 0, 0, 0, 1, 0);
        handler.reportControllerState(7, 0, 0, 0, 0, 0, 0, 0);
        handler.reportControllerState(7, 0, 0, 0, 0, 0, 1, 0);
        idle(10);
        assertEquals("the trigger alone is the game's", List.of((byte) 0, (byte) 0, (byte) 0, (byte) 0xFF), pulls);
        assertEquals(List.of(KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_L2), keys.subList(0, 2));
    }

    /** Some controllers send Menu for Start: Select + Start must open the menu with them too. */
    @Test
    public void aControllersMenuIsItsStart() {
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, handler.button(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0, 0, 0, 0)));
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, handler.button(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0, 0, 0, 0)));
    }
}

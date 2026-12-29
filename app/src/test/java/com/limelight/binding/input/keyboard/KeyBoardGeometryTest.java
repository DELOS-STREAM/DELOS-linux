package com.limelight.binding.input.keyboard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The on-screen key grid on every screen shape of docs/HANDHELD_DEVICES.md, with 16:9 as it was. */
public class KeyBoardGeometryTest {
    private static final int KEYS = 74 + 6; // 67 keys + 7 mouse buttons of keyboard.json, and a few custom keys

    private static final int[][] SHAPES = {
            { 720, 720 }, { 1280, 1024 }, { 1240, 1080 }, { 960, 720 }, { 1280, 960 }, { 960, 640 }, { 1620, 1080 },
            { 1920, 1200 }, { 1920, 1080 }, { 1280, 720 }, { 1334, 750 }, { 2560, 1440 }, { 2400, 1080 }, { 2520, 1080 }, { 3840, 1080 },
    };

    private static int s(int units, int height) {
        return (int) (((float) height / (float) 72) * (float) units);
    }

    /** The arithmetic of KeyBoardControllerConfigurationLoader.createDefaultLayout before the geometry was extracted. */
    private static int[] legacyKey(int i, int width, int height) {
        int buttonSize = 10;
        int w = s(buttonSize, height);
        int maxW = width / 18;
        if (w > maxW) {
            buttonSize = maxW * 72 / height;
            w = s(buttonSize, height);
        }
        double buttonSum = 14.0;
        int lastIndex = (int) (i / buttonSum);
        int x = s(1 + (int) (i % buttonSum) * buttonSize, height);
        int y = s(buttonSize + lastIndex * buttonSize, height);
        return new int[] { x, y, w, w };
    }

    private static int[] legacyDpad(int width, int height) {
        int w = legacyKey(0, width, height)[2];
        int rd = width - height * 16 / 9;
        return new int[] { s(92, height) + rd, s(41, height), (int) (w * 2.5), (int) (w * 2.5) };
    }

    private static int[] legacyStick(int width, int height) {
        int w = legacyKey(0, width, height)[2];
        return new int[] { s(4, height), s(41, height), (int) (w * 2.5), (int) (w * 2.5) };
    }

    @Test
    public void keysAreExactlyTheOldGridOnEveryShape() {
        // The keys, the stick and the D-pad are where they were on every shape of the list: the grid already fit them all (the keys are
        // limited by the width, the D-pad is anchored to the right edge); only the clamp is new, for a screen the grid could not fit
        for (int[] shape : SHAPES) {
            for (int i = 0; i < KEYS; i++) {
                assertArrayEquals(shape[0] + "x" + shape[1] + " key " + i, legacyKey(i, shape[0], shape[1]), KeyBoardGeometry.key(i, shape[0], shape[1]));
            }
            assertArrayEquals(shape[0] + "x" + shape[1] + " stick", legacyStick(shape[0], shape[1]), KeyBoardGeometry.stick(shape[0], shape[1]));
            assertArrayEquals(shape[0] + "x" + shape[1] + " d-pad", legacyDpad(shape[0], shape[1]), KeyBoardGeometry.dpad(shape[0], shape[1]));
        }
    }

    @Test
    public void everyKeyAndTheStickAndDpadAreOnTheScreen() {
        for (int[] shape : SHAPES) {
            int w = shape[0];
            int h = shape[1];
            for (int i = 0; i < KEYS; i++) {
                assertOnScreen(shape, "key " + i, KeyBoardGeometry.key(i, w, h));
            }
            assertOnScreen(shape, "stick", KeyBoardGeometry.stick(w, h));
            assertOnScreen(shape, "d-pad", KeyBoardGeometry.dpad(w, h));
        }
    }

    private static void assertOnScreen(int[] shape, String what, int[] r) {
        String name = shape[0] + "x" + shape[1] + " " + what + " " + java.util.Arrays.toString(r);
        assertTrue(name, r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= shape[0] && r[1] + r[3] <= shape[1]);
    }

    @Test
    public void aRowOfFourteenKeysFitsTheWidth() {
        for (int[] shape : SHAPES) {
            int[] last = KeyBoardGeometry.key(KeyBoardGeometry.KEYS_PER_ROW - 1, shape[0], shape[1]);
            assertTrue(shape[0] + "x" + shape[1], last[0] + last[2] <= shape[0]);
        }
    }

    @Test
    public void keysAreSquare() {
        for (int[] shape : SHAPES) {
            int[] k = KeyBoardGeometry.key(3, shape[0], shape[1]);
            assertEquals(k[2], k[3]);
            assertEquals(KeyBoardGeometry.keySize(shape[0], shape[1]), k[2]);
        }
    }

    @Test
    public void theStickAndTheDpadDoNotMeetInTheMiddle() {
        for (int[] shape : SHAPES) {
            int[] stick = KeyBoardGeometry.stick(shape[0], shape[1]);
            int[] dpad = KeyBoardGeometry.dpad(shape[0], shape[1]);
            assertTrue(shape[0] + "x" + shape[1], stick[0] + stick[2] <= dpad[0]);
        }
    }

    @Test
    public void sixteenByNineKeysArePinned() {
        // 1920x1080: a key is 7 units of 15 px (an eighteenth of the width is 106 px, 10 units would be 150), and the row starts at 15 px
        assertEquals(7, KeyBoardGeometry.keyUnits(1920, 1080));
        assertArrayEquals(new int[] { 15, 105, 105, 105 }, KeyBoardGeometry.key(0, 1920, 1080));
        assertArrayEquals(new int[] { 15 + 105, 105, 105, 105 }, KeyBoardGeometry.key(1, 1920, 1080));
        assertArrayEquals(new int[] { 15, 210, 105, 105 }, KeyBoardGeometry.key(14, 1920, 1080));
        assertArrayEquals(new int[] { 60, 615, 262, 262 }, KeyBoardGeometry.stick(1920, 1080));
        assertArrayEquals(new int[] { 1380, 615, 262, 262 }, KeyBoardGeometry.dpad(1920, 1080));
    }

    // --- saved layouts

    @Test
    public void aSavedLayoutOnTheSameScreenIsKept() {
        assertArrayEquals(new int[] { 100, 200, 150, 150 }, KeyBoardGeometry.mapSaved(100, 200, 150, 150, 1920, 1080, 1920, 1080));
    }

    @Test
    public void aLayoutSavedBeforeTheScreenWasStoredIsKeptWhenItFits() {
        assertArrayEquals(new int[] { 1500, 300, 150, 150 }, KeyBoardGeometry.mapSaved(1500, 300, 150, 150, 0, 0, 1920, 1080));
    }

    @Test
    public void aLayoutSavedBeforeTheScreenWasStoredIsPulledOntoASmallerScreenWhenItsCenterIsOffIt() {
        // A right-hand button at x 1700 on a 960 wide screen used to be off it
        int[] r = KeyBoardGeometry.mapSaved(1700, 900, 150, 150, 0, 0, 960, 720);
        assertArrayEquals(new int[] { 810, 570, 150, 150 }, r);
        // one pushed half over the edge of the screen it was saved on stays so (its center is on the screen)
        assertArrayEquals(new int[] { 880, 300, 150, 150 }, KeyBoardGeometry.mapSaved(880, 300, 150, 150, 0, 0, 960, 720));
        // one whose center is off the screen is moved onto it
        assertArrayEquals(new int[] { 810, 570, 150, 150 }, KeyBoardGeometry.mapSaved(1000, 800, 150, 150, 0, 0, 960, 720));
    }

    @Test
    public void aLayoutSavedAtAnotherResolutionOfTheSameShapeScales() {
        assertArrayEquals(new int[] { 30, 307, 225, 225 }, KeyBoardGeometry.mapSaved(60, 615, 450, 450, 1920, 1080, 960, 540));
        assertArrayEquals(new int[] { 3180, 630, 300, 300 }, KeyBoardGeometry.mapSaved(1590, 315, 150, 150, 1920, 1080, 3840, 2160));
    }

    @Test
    public void aLayoutSavedOn16by9KeepsTheRightControlsOnTheRightEdgeOf21by9() {
        // The right edge of A is 1740 on 1920x1080: 180 from the edge
        int[] a = KeyBoardGeometry.mapSaved(1590, 315, 150, 150, 1920, 1080, 2520, 1080);
        assertEquals(2520 - 180, a[0] + a[2]);
        assertEquals(315, a[1]);
        assertEquals(150, a[2]);
        // the left control stays 60 from the left edge
        assertEquals(60, KeyBoardGeometry.mapSaved(60, 615, 450, 450, 1920, 1080, 2520, 1080)[0]);
        // and the middle one stays in the middle
        int[] guide = KeyBoardGeometry.mapSaved(870, 960, 180, 105, 1920, 1080, 2520, 1080);
        assertEquals(1260, guide[0] + guide[2] / 2);
    }

    @Test
    public void aLayoutSavedOn16by9FitsAndKeepsTheProportionsOnEveryScreen() {
        int[][] saved = { { 60, 615, 450, 450 }, { 1590, 315, 150, 150 }, { 870, 960, 180, 105 } };
        for (int[] shape : SHAPES) {
            int w = shape[0];
            int h = shape[1];
            float k = Math.min((float) w / 1920, (float) h / 1080);
            for (int[] s : saved) {
                int[] r = KeyBoardGeometry.mapSaved(s[0], s[1], s[2], s[3], 1920, 1080, w, h);
                String what = w + "x" + h + " from " + s[0];
                assertTrue(what, r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= w && r[1] + r[3] <= h);
                assertEquals(what + " width", s[2] * k, r[2], 1.0);
                assertEquals(what + " height", s[3] * k, r[3], 1.0);
            }
        }
    }

    @Test
    public void clampKeepsARectangleOnTheScreen() {
        assertArrayEquals(new int[] { 0, 0, 10, 10 }, KeyBoardGeometry.clamp(-5, -5, 10, 10, 100, 50));
        assertArrayEquals(new int[] { 90, 40, 10, 10 }, KeyBoardGeometry.clamp(200, 200, 10, 10, 100, 50));
        assertArrayEquals(new int[] { 0, 0, 100, 50 }, KeyBoardGeometry.clamp(30, 30, 300, 300, 100, 50));
    }
}

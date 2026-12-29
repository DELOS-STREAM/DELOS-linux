package com.limelight.binding.input.keyboard;

/**
 * Where the keys of the on-screen key grid (the editable {@link KeyBoardController}, not the Full keyboard) go on a screen. Pure, so
 * {@code KeyBoardGeometryTest} can check every screen shape. The default layout is specified on a grid of 128 x 72 units
 * (a 16:9 screen): a key is 10 units, but never more than an eighteenth of the screen's width, so the row of
 * 14 keys fits any shape; the stick is kept against the left edge and the D-pad against the right one, both on the screen.
 *
 * <p>Saved layouts are absolute pixels of the screen they were saved on; {@link #mapSaved} carries them to the screen they are loaded on.
 */
public final class KeyBoardGeometry {
    /** Keys per row of the default layout. */
    public static final int KEYS_PER_ROW = 14;

    private static final int KEY_UNITS = 10;
    private static final int KEY_ROW_LEFT_UNITS = 1;
    private static final int PAD_X_UNITS = 92;
    private static final int STICK_X_UNITS = 4;
    private static final int PAD_Y_UNITS = 41;

    private KeyBoardGeometry() {
    }

    /** The default controls are specified using a grid of 128*72 cells at 16:9. */
    public static int screenScale(int units, int height) {
        return (int) (((float) height / (float) 72) * (float) units);
    }

    public static int screenScaleSwitch(int result, int height) {
        return result * 72 / height;
    }

    /** A key's size in grid units on a screen: 10, less when the row of {@link #KEYS_PER_ROW} would not fit the width. */
    public static int keyUnits(int width, int height) {
        int units = KEY_UNITS;
        int maxW = width / 18;
        if (screenScale(units, height) > maxW) {
            units = screenScaleSwitch(maxW, height);
        }
        return units;
    }

    /** A key's side in pixels. */
    public static int keySize(int width, int height) {
        return screenScale(keyUnits(width, height), height);
    }

    /** The key at {@code index} of the default layout, rows of {@link #KEYS_PER_ROW} below the top row: {left, top, width, height}. */
    public static int[] key(int index, int width, int height) {
        int units = keyUnits(width, height);
        int size = screenScale(units, height);
        int column = index % KEYS_PER_ROW;
        int row = index / KEYS_PER_ROW;
        return new int[] {
                screenScale(KEY_ROW_LEFT_UNITS + column * units, height),
                screenScale(units + row * units, height),
                size, size
        };
    }

    /** The D-pad: {left, top, width, height}, 2.5 keys wide against the right edge of 16:9 (kept on a narrower screen). */
    public static int[] dpad(int width, int height) {
        int rightDisplacement = width - height * 16 / 9;
        int size = (int) (keySize(width, height) * 2.5);
        return clamp(screenScale(PAD_X_UNITS, height) + rightDisplacement, screenScale(PAD_Y_UNITS, height), size, size, width, height);
    }

    /** The stick: {left, top, width, height}, 2.5 keys wide against the left edge. */
    public static int[] stick(int width, int height) {
        int size = (int) (keySize(width, height) * 2.5);
        return clamp(screenScale(STICK_X_UNITS, height), screenScale(PAD_Y_UNITS, height), size, size, width, height);
    }

    /**
     * A saved element's rectangle {left, top, width, height} on the screen it is loaded on.
     *
     * <p>Saved on a screen of {@code refWidth} x {@code refHeight} pixels. When that is the screen it is loaded on, the rectangle is
     * kept as it is. When it is unknown (layouts saved before the screen was stored, or imported from a file; {@code refWidth} or
     * {@code refHeight} at or under 0) it is kept too, unless its center is off the screen, then it is moved onto it. Otherwise sizes scale by the one factor that makes the old screen fit the new one ({@code min(width / refWidth, height / refHeight)},
     * so a button stays as round as it was), and the position keeps the element's distance to the edge it was nearest to: the
     * left or right edge for an element in the outer thirds of the old width, the top or bottom edge for one in the outer thirds
     * of the old height, the middle otherwise (a layout made on 16:9 and loaded on 21:9 keeps the right-hand controls on the
     * right edge instead of mid-screen). A rectangle that was mapped is always on the screen.
     */
    public static int[] mapSaved(int left, int top, int width, int height, int refWidth, int refHeight,
                                 int screenWidth, int screenHeight) {
        int newLeft = left;
        int newTop = top;
        int newWidth = width;
        int newHeight = height;
        if (refWidth > 0 && refHeight > 0) {
            if (refWidth == screenWidth && refHeight == screenHeight) {
                return new int[] { left, top, width, height };
            }
            float k = Math.min((float) screenWidth / refWidth, (float) screenHeight / refHeight);
            newWidth = Math.max(1, Math.round(width * k));
            newHeight = Math.max(1, Math.round(height * k));
            newLeft = place(left, width, refWidth, newWidth, screenWidth, k);
            newTop = place(top, height, refHeight, newHeight, screenHeight, k);
            return clamp(newLeft, newTop, newWidth, newHeight, screenWidth, screenHeight);
        }
        // Unknown screen: kept as saved (a control pushed half over an edge on this very screen stays so), unless its center is off the screen
        float centerX = left + width / 2f;
        float centerY = top + height / 2f;
        if (centerX >= 0 && centerX <= screenWidth && centerY >= 0 && centerY <= screenHeight) {
            return new int[] { left, top, width, height };
        }
        return clamp(left, top, width, height, screenWidth, screenHeight);
    }

    /** One axis of {@link #mapSaved}: the new start of a span of {@code size} at {@code start} on an axis of {@code refLength}. */
    private static int place(int start, int size, int refLength, int newSize, int length, float k) {
        float center = start + size / 2f;
        if (center < refLength / 3f) {
            return Math.round(start * k);
        }
        if (center > refLength * 2f / 3f) {
            return length - Math.round((refLength - start - size) * k) - newSize;
        }
        return Math.round(length / 2f + (center - refLength / 2f) * k - newSize / 2f);
    }

    /** The rectangle moved (and, when larger than the screen, shrunk) onto the screen. */
    public static int[] clamp(int left, int top, int width, int height, int screenWidth, int screenHeight) {
        int w = Math.max(1, Math.min(width, screenWidth));
        int h = Math.max(1, Math.min(height, screenHeight));
        int l = Math.max(0, Math.min(left, screenWidth - w));
        int t = Math.max(0, Math.min(top, screenHeight - h));
        return new int[] { l, t, w, h };
    }
}

package com.limelight.utils;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import android.view.InputDevice;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Sticks and pointers asked for at once, without waiting for the display's refresh. */
@RunWith(RobolectricTestRunner.class)
public class UnbufferedInputTest {
    private static final int EVERYTHING = InputDevice.SOURCE_CLASS_BUTTON | InputDevice.SOURCE_CLASS_JOYSTICK | InputDevice.SOURCE_CLASS_POINTER
            | InputDevice.SOURCE_CLASS_POSITION | InputDevice.SOURCE_CLASS_TRACKBALL;

    /** The system ignores a value it already has: a second request takes the first back before it asks again. */
    @Test @Config(sdk = 33) public void everyRequestTakesTheOldOneBackFirst() {
        View view = mock(View.class);
        UnbufferedInput.request(null, view);
        InOrder order = inOrder(view);
        order.verify(view).requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_NONE);
        order.verify(view).requestUnbufferedDispatch(EVERYTHING);
    }

    /** Android 10 has no such request. */
    @Test @Config(sdk = 29) public void android10IsNotAsked() {
        View view = mock(View.class);
        UnbufferedInput.request(view);
        verifyNoInteractions(view);
    }
}

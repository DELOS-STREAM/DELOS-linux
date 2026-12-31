package com.limelight.binding.input.capture;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.hardware.input.InputManager;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The mouse's capture over a stream. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class PointerCaptureTest {
    /** Leaving with the Home button ends a stream without letting the mouse go first. */
    @Test
    public void aStreamThatEndsWhileItHasTheMouseIsNotKept() {
        InputManager inputs = mock(InputManager.class);
        Activity stream = mock(Activity.class);
        when(stream.getSystemService(InputManager.class)).thenReturn(inputs);
        InputCaptureProvider capture = new AndroidNativePointerCaptureProvider(stream, mock(View.class));
        capture.enableCapture();
        verify(inputs, never()).unregisterInputDeviceListener((InputManager.InputDeviceListener) capture);
        capture.destroy();
        verify(inputs).unregisterInputDeviceListener((InputManager.InputDeviceListener) capture);
    }
}

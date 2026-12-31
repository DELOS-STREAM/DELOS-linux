package com.limelight.nvstream;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.content.Context;

import com.limelight.R;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.QuitTimeoutException;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.net.SocketTimeoutException;

/** Quitting the game that runs on the PC to start another one. */
public class QuitAndLaunchTest {
    private final NvConnection connection = mock(NvConnection.class, CALLS_REAL_METHODS);
    private final ConnectionGate gate = new ConnectionGate();
    private final ConnectionContext context = new ConnectionContext();
    private final NvHTTP http = mock(NvHTTP.class);

    @Before
    public void setUp() throws Exception {
        Context app = mock(Context.class);
        when(app.getString(R.string.conn_quit_failed)).thenReturn("not quit");
        set("appContext", app);
        set("gate", gate);
        context.connListener = mock(NvConnectionListener.class);
        context.streamConfig = mock(StreamConfiguration.class);
        when(context.streamConfig.getApp()).thenReturn(new NvApp("Y", "y", 2, false));
        when(http.launchApp(any(), any(), any(), anyInt(), anyBoolean())).thenReturn(true);
    }

    private void set(String name, Object value) throws Exception {
        Field field = NvConnection.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(connection, value);
    }

    @Test
    public void aPcThatNeverAnswersTheQuitIsSaidInTheAppsWords() throws Exception {
        when(http.quitApp()).thenThrow(mock(QuitTimeoutException.class));

        assertFalse(connection.quitAndLaunch(http, context));

        verify(context.connListener).displayMessage("not quit");
    }

    /** No connection for a moment, or a busy PC after it quit the game: the start is tried again. */
    @Test
    public void anotherTimeOutIsLeftToTheStartsRetry() throws Exception {
        SocketTimeoutException busy = new SocketTimeoutException("timeout");
        when(http.quitApp()).thenThrow(busy);

        assertSame(busy, assertThrows(SocketTimeoutException.class, () -> connection.quitAndLaunch(http, context)));

        verifyNoInteractions(context.connListener);
    }

    @Test
    public void aStartCancelledDuringTheQuitLaunchesNothing() throws Exception {
        when(http.quitApp()).thenAnswer(call -> { gate.requestStop(); return true; });

        assertFalse(connection.quitAndLaunch(http, context));

        verify(http, never()).launchApp(any(), any(), any(), anyInt(), anyBoolean());
        verifyNoInteractions(context.connListener);
    }

    @Test
    public void aStartCancelledDuringTheQuitSaysNothingOfItsTimeOut() throws Exception {
        QuitTimeoutException late = mock(QuitTimeoutException.class);
        when(http.quitApp()).thenAnswer(call -> { gate.requestStop(); throw late; });

        assertFalse(connection.quitAndLaunch(http, context));

        verifyNoInteractions(context.connListener);
    }
}

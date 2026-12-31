package com.limelight;

import com.limelight.nvstream.http.HostHttpResponseException;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.junit.Assert.*;

public class AppLaunchTitleTest {
    @Test
    public void missingTitleUsesGenericQuitConfirmation() {
        String generic = "Successfully quit the app";
        assertEquals(generic, AppLaunchTitle.quitSuccess(null, "Successfully quit", generic));
        assertEquals(generic, AppLaunchTitle.quitSuccess("   ", "Successfully quit", generic));
        assertEquals("Successfully quit Portal", AppLaunchTitle.quitSuccess("Portal", "Successfully quit", generic));
    }

    @Test
    public void aPcThatDoesNotAnswerAQuitIsSaidInTheAppsWords() {
        HostHttpResponseException refused = new HostHttpResponseException(503, "Another stream operation is still running");
        assertEquals(refused.getMessage(), AppLaunchTitle.quitRefusal(refused));
        assertNull("OkHttp's text for a PC that does not answer", AppLaunchTitle.quitRefusal(new SocketTimeoutException("timeout")));
        assertNull(AppLaunchTitle.quitRefusal(new IOException()));
    }

    @Test
    public void aTitleIsResolvedOnlyForTheRequestedIdentity() {
        assertTrue(AppLaunchTitle.matches(null, 42, "abc", 42));
        assertFalse(AppLaunchTitle.matches(null, 0, "abc", 0));
        assertFalse(AppLaunchTitle.matches(null, 42, "abc", 43));
        assertTrue(AppLaunchTitle.matches("ABC", -1, "abc", 42));
        assertFalse(AppLaunchTitle.matches("ABC", 42, "def", 42));
    }
}

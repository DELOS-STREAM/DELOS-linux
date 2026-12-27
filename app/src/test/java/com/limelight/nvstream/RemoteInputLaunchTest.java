package com.limelight.nvstream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.NvConnection.LaunchStep;
import com.limelight.nvstream.http.NvApp;

import org.junit.Test;

import java.util.Locale;

/** The hosts' two Remote Input entries: known by their UUID, and started without quitting what runs on the PC. */
public class RemoteInputLaunchTest {
    private static final String APOLLO = "8CB5C136-DA67-4F99-B4A1-F9CD35005CF4";
    private static final String VIBEPOLLO = "9a1c5a25-58fe-40e0-b9aa-7d3f00000006";
    private static final String GAME = "11111111-2222-3333-4444-555555555555";

    private static NvApp app(String name, String uuid, int id) {
        return new NvApp(name, uuid, id, false);
    }

    @Test
    public void bothEntriesAreInputOnlyInEitherCase() {
        for (String uuid : new String[] {APOLLO, VIBEPOLLO}) {
            assertTrue(uuid, app("Remote Input", uuid.toUpperCase(Locale.ROOT), 5).isInputOnly());
            assertTrue(uuid, app("Remote Input", uuid.toLowerCase(Locale.ROOT), 5).isInputOnly());
        }
    }

    @Test
    public void theNameAloneAndTheHostsOtherControlsAreNot() {
        assertFalse(app("Remote Input", GAME, 5).isInputOnly());
        assertFalse(app("Remote Input", "", 5).isInputOnly());
        assertFalse(NvApp.isInputOnly(null));
        // Remote Monitor has a picture
        assertFalse(NvApp.isInputOnly("9a1c5a25-58fe-40e0-b9aa-7d3f00000005"));
    }

    @Test
    public void remoteInputIsLaunchedBesideARunningAppWithoutQuittingIt() {
        for (String uuid : new String[] {APOLLO, VIBEPOLLO}) {
            assertEquals(uuid, LaunchStep.LAUNCH, NvConnection.launchStep(7, GAME, app("Remote Input", uuid, 5)));
            assertEquals(uuid, LaunchStep.LAUNCH, NvConnection.launchStep(0, null, app("Remote Input", uuid, 5)));
            assertEquals(uuid, LaunchStep.RESUME, NvConnection.launchStep(5, uuid, app("Remote Input", uuid, 5)));
        }
    }

    @Test
    public void aGameStillReplacesOrResumesTheRunningOne() {
        NvApp game = app("Game", GAME, 7);
        assertEquals(LaunchStep.LAUNCH, NvConnection.launchStep(0, "", game));
        assertEquals(LaunchStep.RESUME, NvConnection.launchStep(7, null, game));
        assertEquals(LaunchStep.RESUME, NvConnection.launchStep(9, GAME, game));
        assertEquals(LaunchStep.QUIT_AND_LAUNCH, NvConnection.launchStep(9, "other", game));
    }
}

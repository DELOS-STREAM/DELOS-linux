package com.limelight.utils;

import com.limelight.DelosStreamActivity;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.shell.platform.Context;
import com.limelight.shell.platform.Intent;

import java.io.IOException;
import java.security.cert.CertificateEncodingException;
import java.util.ArrayList;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/ServerHelper.java: the members the shell uses, with the
 * same logic. A PC streams in its own window, so a start never goes to an external-display control screen.
 */
public class ServerHelper {
    public static final String CONNECTION_TEST_SERVER = "android.conntest.moonlight-stream.org";

    public static ComputerDetails.AddressTuple getCurrentAddressFromComputer(ComputerDetails computer) throws IOException {
        if (computer.activeAddress == null) {
            throw new IOException("No active address for "+computer.name);
        }
        return computer.activeAddress;
    }

    public static Intent getStreamIntent(Intent launchIntent) {
        if (launchIntent == null) {
            return null;
        }

        Intent nested = launchIntent.getIntentExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT);
        return nested != null ? nested : launchIntent;
    }

    /** The stream request DELOS for Linux's host routes by its class name, with Android's extras. */
    public static Intent createStartIntent(Context parent, NvApp app, ComputerDetails computer,
                                           ComputerManagerService.ComputerManagerBinder managerBinder,
                                           boolean withVDisplay) {
        Intent gameIntent = new Intent((String) null).setClassName(parent, DelosStreamActivity.class.getName());
        gameIntent.putExtra(DelosStreamActivity.EXTRA_HOST, computer.activeAddress.address);
        gameIntent.putExtra(DelosStreamActivity.EXTRA_PORT, computer.activeAddress.port);
        gameIntent.putExtra(DelosStreamActivity.EXTRA_HTTPS_PORT, computer.httpsPort);
        gameIntent.putExtra(DelosStreamActivity.EXTRA_APP_NAME, app.getAppName());
        gameIntent.putExtra(DelosStreamActivity.EXTRA_APP_UUID, app.getAppUUID());
        gameIntent.putExtra(DelosStreamActivity.EXTRA_APP_ID, app.getAppId());
        gameIntent.putExtra(DelosStreamActivity.EXTRA_APP_HDR, app.isHdrSupported());
        gameIntent.putExtra(DelosStreamActivity.EXTRA_UNIQUEID, managerBinder.getUniqueId());
        gameIntent.putExtra(DelosStreamActivity.EXTRA_PC_UUID, computer.uuid);
        gameIntent.putExtra(DelosStreamActivity.EXTRA_PC_NAME, computer.name);
        gameIntent.putExtra(DelosStreamActivity.EXTRA_VDISPLAY, withVDisplay);
        // A copy: the list may be any List (an unmodifiable or a shared one), the extra needs an ArrayList
        gameIntent.putStringArrayListExtra(DelosStreamActivity.EXTRA_SERVER_COMMANDS,
                computer.serverCommands == null ? null : new ArrayList<>(computer.serverCommands));

        try {
            if (computer.serverCert != null) {
                gameIntent.putExtra(DelosStreamActivity.EXTRA_SERVER_CERT, computer.serverCert.getEncoded());
            }
        } catch (CertificateEncodingException e) {
            e.printStackTrace();
        }

        return gameIntent;
    }
}

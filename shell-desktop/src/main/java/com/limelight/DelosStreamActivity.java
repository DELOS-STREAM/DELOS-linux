package com.limelight;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/DelosStreamActivity.java: only the names of its launch extras,
 * which the shell puts into the stream request (ServerHelper.createStartIntent) and DELOS for Linux's host reads. The
 * stream itself is DELOS for Linux's own.
 */
public final class DelosStreamActivity {
    private DelosStreamActivity() {}

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_UUID = "AppUUID";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    /** The stream returns into a console session kept in the background: the loader stays black instead of the tunnel (StreamLoader). */
    public static final String EXTRA_RESUMED = "ResumedSession";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";
    public static final String EXTRA_VDISPLAY = "VirtualDisplay";
    public static final String EXTRA_SERVER_COMMANDS = "ServerCommands";
    public static final String EXTRA_DISPLAY_ID = "DisplayID";
}

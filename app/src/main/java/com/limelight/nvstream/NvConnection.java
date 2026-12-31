package com.limelight.nvstream;

import static java.lang.Thread.sleep;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.os.Build;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Objects;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Semaphore;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import org.xmlpull.v1.XmlPullParserException;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.QuitTimeoutException;
import com.limelight.nvstream.input.HostInput;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;

public class NvConnection implements StreamConnection {
    // Context parameters
    private LimelightCryptoProvider cryptoProvider;
    private String uniqueId;
    private ConnectionContext context;
    private static Semaphore connectionAllowed = new Semaphore(1);
    private static final long RESTART_DELAY_MS = 1000;
    // Lets stop() be called at any moment of start(), see ConnectionGate
    private final ConnectionGate gate = new ConnectionGate();
    private final boolean isMonkey;
    private final Context appContext;
    private final InputPermissionWatch inputPermission = new InputPermissionWatch(this::showInputDenied);

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert)
    {
        this.appContext = appContext;
        this.cryptoProvider = cryptoProvider;
        this.uniqueId = uniqueId;

        this.context = new ConnectionContext();
        this.context.serverAddress = host;
        this.context.httpsPort = httpsPort;
        this.context.streamConfig = config;
        this.context.serverCert = serverCert;

        // This is unique per connection
        this.context.riKey = generateRiAesKey();
        this.context.riKeyId = generateRiKeyId();

        this.isMonkey = ActivityManager.isUserAMonkey();
    }
    
    private static SecretKey generateRiAesKey() {
        try {
            KeyGenerator keyGen = KeyGenerator.getInstance("AES");

            // RI keys are 128 bits
            keyGen.init(128);

            return keyGen.generateKey();
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }
    
    private static int generateRiKeyId() {
        return new SecureRandom().nextInt();
    }

    /**
     * Ends this connection in whatever state its start is: one that has not reached the native
     * start never starts, a running native start is interrupted, a started connection is stopped.
     * Safe to call more than once.
     */
    public void stop() {
        gate.requestStop();

        // Interrupt any pending connection. This is thread-safe.
        MoonBridge.interruptConnection();

        // Moonlight-core is not thread-safe with respect to connection start and stop, so
        // we must not invoke that functionality in parallel.
        synchronized (MoonBridge.class) {
            if (!gate.takeStarted()) {
                // Nothing was started (or the start failed and gave its permit back itself)
                return;
            }
            MoonBridge.stopConnection();
            MoonBridge.cleanupBridge();
        }

        // Now a pending connection can be processed
        connectionAllowed.release();
    }

    /** The host's {@code appversion}, known once the start has read {@code serverinfo}. */
    @Override
    public String getServerAppVersion() {
        return context.serverAppVersion;
    }

    @Override
    public long getEstimatedRttInfo() {
        return MoonBridge.getEstimatedRttInfo();
    }

    @Override
    public int getPendingAudioDurationMs() {
        return MoonBridge.getPendingAudioDuration();
    }

    @Override
    public void sendKeepAlive() {
        MoonBridge.sendEmptyPayload();
    }

    @Override
    public boolean reportsMoonlightPortFailures() {
        return true;
    }

    @Override
    public boolean supportsRuntimeBitrate() {
        return true;
    }

    @Override
    public boolean supportsKeyboardAndMouse() {
        return true;
    }

    private InetAddress resolveServerAddress() throws IOException {
        // Try to find an address that works for this host
        InetAddress[] addrs = InetAddress.getAllByName(context.serverAddress.address);
        for (InetAddress addr : addrs) {
            try (Socket s = new Socket()) {
                s.setSoLinger(true, 0);
                s.connect(new InetSocketAddress(addr, context.serverAddress.port), 1000);
                return addr;
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        // If we made it here, we didn't manage to find a working address. If DNS returned any
        // address, we'll use the first available address and hope for the best.
        if (addrs.length > 0) {
            return addrs[0];
        }
        else {
            throw new IOException("No addresses found for "+context.serverAddress);
        }
    }

    private int detectServerConnectionType() {
        ConnectivityManager connMgr = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                InetAddress host = InetAddress.getByName(context.serverAddress.address);
                HostRoute.Path path = HostRoute.to(host, context.serverAddress.port);
                if (path != null) {
                    int mtu = path.device.getMTU();
                    boolean remote = HostRoute.isTunnelName(path.device.getName()) || path.device.isPointToPoint();
                    for (Network network : connMgr.getAllNetworks()) {
                        LinkProperties link = connMgr.getLinkProperties(network);
                        if (link == null || !path.device.getName().equals(link.getInterfaceName())) continue;
                        NetworkCapabilities caps = connMgr.getNetworkCapabilities(network);
                        remote |= caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN));
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            IpPrefix nat64 = link.getNat64Prefix();
                            remote |= nat64 != null && nat64.contains(host);
                        }
                        break;
                    }
                    return HostRoute.location(host, true, mtu, remote, path.isOnLink(host));
                }
            } catch (IOException | SecurityException ignored) {
                // Keep the existing active-network decision when route lookup is unavailable.
            }
            Network activeNetwork = connMgr.getActiveNetwork();
            if (activeNetwork != null) {
                NetworkCapabilities netCaps = connMgr.getNetworkCapabilities(activeNetwork);
                if (netCaps != null) {
                    if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                            !netCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                        // VPNs are treated as remote connections
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                    else if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        // Cellular is always treated as remote to avoid any possible
                        // issues with 464XLAT or similar technologies.
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                }

                // Check if the server address is on-link
                LinkProperties linkProperties = connMgr.getLinkProperties(activeNetwork);
                if (linkProperties != null) {
                    InetAddress serverAddress;
                    try {
                        serverAddress = resolveServerAddress();
                    } catch (IOException e) {
                        e.printStackTrace();

                        // We can't decide without being able to resolve the server address
                        return StreamConfiguration.STREAM_CFG_AUTO;
                    }

                    // If the address is in the NAT64 prefix, always treat it as remote
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        IpPrefix nat64Prefix = linkProperties.getNat64Prefix();
                        if (nat64Prefix != null && nat64Prefix.contains(serverAddress)) {
                            return StreamConfiguration.STREAM_CFG_REMOTE;
                        }
                    }

                    for (RouteInfo route : linkProperties.getRoutes()) {
                        // Skip non-unicast routes (which are all we get prior to Android 13)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && route.getType() != RouteInfo.RTN_UNICAST) {
                            continue;
                        }

                        // Find the first route that matches this address
                        if (route.matches(serverAddress)) {
                            // If there's no gateway, this is an on-link destination
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                // We want to use hasGateway() because getGateway() doesn't adhere
                                // to documented behavior of returning null for on-link addresses.
                                if (!route.hasGateway()) {
                                    return StreamConfiguration.STREAM_CFG_LOCAL;
                                }
                            }
                            else {
                                // getGateway() is documented to return null for on-link destinations,
                                // but it actually returns the unspecified address (0.0.0.0 or ::).
                                InetAddress gateway = route.getGateway();
                                if (gateway == null || gateway.isAnyLocalAddress()) {
                                    return StreamConfiguration.STREAM_CFG_LOCAL;
                                }
                            }

                            // We _should_ stop after the first matching route, but for some reason
                            // Android doesn't always report IPv6 routes in descending order of
                            // specificity and metric. To handle that case, we enumerate all matching
                            // routes, assuming that an on-link route will always be preferred.
                        }
                    }
                }
            }
        }
        else {
            NetworkInfo activeNetworkInfo = connMgr.getActiveNetworkInfo();
            if (activeNetworkInfo != null) {
                switch (activeNetworkInfo.getType()) {
                    case ConnectivityManager.TYPE_VPN:
                    case ConnectivityManager.TYPE_MOBILE:
                    case ConnectivityManager.TYPE_MOBILE_DUN:
                    case ConnectivityManager.TYPE_MOBILE_HIPRI:
                    case ConnectivityManager.TYPE_MOBILE_MMS:
                    case ConnectivityManager.TYPE_MOBILE_SUPL:
                    case ConnectivityManager.TYPE_WIMAX:
                        // VPNs and cellular connections are always remote connections
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                }
            }
        }

        // If we can't determine the connection type, let moonlight-common-c decide.
        return StreamConfiguration.STREAM_CFG_AUTO;
    }
    
    private boolean startApp() throws XmlPullParserException, IOException
    {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);

        String serverInfo = h.getServerInfo(true);
        
        context.serverAppVersion = h.getServerVersion(serverInfo);
        if (context.serverAppVersion == null) {
            context.connListener.displayMessage(appContext.getString(R.string.conn_server_version_malformed));
            return false;
        }

        ComputerDetails details = h.getComputerDetails(serverInfo);
        context.isNvidiaServerSoftware = details.nvidiaServer;

        // May be missing for older servers
        context.serverGfeVersion = h.getGfeVersion(serverInfo);
                
        if (h.getPairState(serverInfo) != PairingManager.PairState.PAIRED) {
            context.connListener.displayMessage(appContext.getString(R.string.conn_not_paired));
            return false;
        }

        // Only the reply to a paired device names its permissions; an unknown one is always answered with 0
        context.permission = details.permission;

        context.serverCodecModeSupport = (int)h.getServerCodecModeSupport(serverInfo);

        context.negotiatedHdr = (context.streamConfig.getSupportedVideoFormats() & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0;
        if ((context.serverCodecModeSupport & 0x20200) == 0 && context.negotiatedHdr) {
            context.connListener.displayTransientMessage(appContext.getString(R.string.conn_hdr_unsupported_host));
            context.negotiatedHdr = false;
        }
        
        //
        // Decide on negotiated stream parameters now
        //
        
        // Check for a supported stream resolution
        if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (h.getServerCodecModeSupport(serverInfo) & 0x200) == 0 && context.isNvidiaServerSoftware) {
            context.connListener.displayMessage(appContext.getString(R.string.conn_above_4k_host));
            return false;
        }
        else if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (context.streamConfig.getSupportedVideoFormats() & ~MoonBridge.VIDEO_FORMAT_MASK_H264) == 0) {
            context.connListener.displayMessage(appContext.getString(R.string.conn_above_4k_device));
            return false;
        }
        else if (context.streamConfig.getHeight() >= 2160 && !h.supports4K(serverInfo)) {
            // Client wants 4K but the server can't do it
            context.connListener.displayTransientMessage(appContext.getString(R.string.conn_4k_needs_update));
            
            // Lower resolution to 1080p
            context.negotiatedWidth = 1920;
            context.negotiatedHeight = 1080;
        }
        else {
            // Take what the client wanted
            context.negotiatedWidth = context.streamConfig.getWidth();
            context.negotiatedHeight = context.streamConfig.getHeight();
        }

        // We will perform some connection type detection if the caller asked for it
        if (context.streamConfig.getRemote() == StreamConfiguration.STREAM_CFG_AUTO) {
            context.negotiatedRemoteStreaming = detectServerConnectionType();
            context.negotiatedPacketSize = HostRoute.packetSize(context.negotiatedRemoteStreaming, context.streamConfig.getMaxPacketSize());
        }
        else {
            context.negotiatedRemoteStreaming = context.streamConfig.getRemote();
            context.negotiatedPacketSize = context.streamConfig.getMaxPacketSize();
        }
        
        //
        // Video stream format will be decided during the RTSP handshake
        //
        
        NvApp app = context.streamConfig.getApp();
        
        // If the client did not provide an exact app ID, do a lookup with the applist
        if (!context.streamConfig.getApp().isInitialized()) {
            LimeLog.info("Using deprecated app lookup method - Please specify an app ID in your StreamConfiguration instead");
            app = h.getAppByName(context.streamConfig.getApp().getAppName());
            if (app == null) {
                context.connListener.displayMessage(appContext.getString(R.string.conn_app_not_found, context.streamConfig.getApp().getAppName()));
                return false;
            }
        }
        
        // A start the player left meanwhile changes nothing on the PC: the game that runs there goes on
        if (gate.isStopRequested()) return false;

        // If there's a game running, resume it
        LaunchStep step = launchStep(h.getCurrentGame(serverInfo), h.getCurrentGameUUID(serverInfo), app);
        if (step != LaunchStep.LAUNCH) {
            try {
                if (step == LaunchStep.RESUME) {
                    if (!h.launchApp(context, "resume", app.getAppUUID(), app.getAppId(), context.negotiatedHdr)) {
                        context.connListener.displayMessage(appContext.getString(R.string.conn_resume_failed));
                        return false;
                    }
                } else {
                    return quitAndLaunch(h, context);
                }
            } catch (HostHttpResponseException e) {
                if (e.getErrorCode() == 470) {
                    // This is the error you get when you try to resume a session that's not yours.
                    // Because this is fairly common, we'll display a more detailed message.
                    context.connListener.displayMessage(appContext.getString(R.string.conn_resume_foreign, e.getErrorCode()));
                    return false;
                }
                else if (e.getErrorCode() == 525) {
                    context.connListener.displayMessage(appContext.getString(R.string.conn_app_minimized));
                    return false;
                } else {
                    throw e;
                }
            }
            
            LimeLog.info("Resumed existing game session");
            return true;
        }
        else {
            return launchNotRunningApp(h, context);
        }
    }

    /** How an app starts on a PC: beside nothing or beside the running app, back into it, or after the running one is quit. */
    enum LaunchStep { LAUNCH, RESUME, QUIT_AND_LAUNCH }

    /** An input-only app starts beside the running one, which is never quit for it here: only the player quits it, in the library's menu. */
    static LaunchStep launchStep(int currentGame, String currentGameUuid, NvApp app) {
        if (currentGame == 0 && (currentGameUuid == null || currentGameUuid.isEmpty())) return LaunchStep.LAUNCH;
        if (currentGame == app.getAppId() || Objects.equals(currentGameUuid, app.getAppUUID())) return LaunchStep.RESUME;
        return app.isInputOnly() ? LaunchStep.LAUNCH : LaunchStep.QUIT_AND_LAUNCH;
    }

    protected boolean quitAndLaunch(NvHTTP h, ConnectionContext context) throws IOException,
            XmlPullParserException {
        boolean quit;
        try {
            quit = h.quitApp();
        } catch (IOException e) {
            if (gate.isStopRequested()) return false;
            if (e instanceof HostHttpResponseException && ((HostHttpResponseException) e).getErrorCode() == 599) {
                context.connListener.displayMessage(appContext.getString(R.string.conn_quit_foreign, 599));
                return false;
            }
            // Any other time-out is a PC that is busy or away for a moment: the start tries again
            if (!(e instanceof QuitTimeoutException)) throw e;
            quit = false;
        }
        // The PC may take minutes to quit: a start the player left meanwhile launches nothing
        if (gate.isStopRequested()) return false;
        if (!quit) {
            context.connListener.displayMessage(appContext.getString(R.string.conn_quit_failed));
            return false;
        }
        return launchNotRunningApp(h, context);
    }
    
    private boolean launchNotRunningApp(NvHTTP h, ConnectionContext context)
            throws IOException, XmlPullParserException {
        // Launch the app since it's not running
        if (!h.launchApp(context, "launch", context.streamConfig.getApp().getAppUUID(), context.streamConfig.getApp().getAppId(), context.negotiatedHdr)) {
            context.connListener.displayMessage(appContext.getString(R.string.conn_launch_failed));
            return false;
        }
        
        LimeLog.info("Launched new game session");
        
        return true;
    }

    public void start(final AudioRenderer audioRenderer, final VideoDecoderRenderer videoDecoderRenderer, final NvConnectionListener connectionListener)
    {
        new Thread(() -> {
            while (startOnce(audioRenderer, videoDecoderRenderer, connectionListener)) {
                LimeLog.info("Starting the stream again in a lower video mode");
            }
        }).start();
    }

    /** One start, from the launch on the host to the running stream; true when it failed and is to be made again in a lower video mode. */
    private boolean startOnce(AudioRenderer audioRenderer, VideoDecoderRenderer videoDecoderRenderer, NvConnectionListener connectionListener)
    {
        context.connListener = connectionListener;
        context.videoCapabilities = videoDecoderRenderer.getCapabilities();

        String appName = context.streamConfig.getApp().getAppName();

        context.connListener.stageStarting(appName);

        int tryCount = 0;

        do {
            if (gate.isStopRequested()) {
                // The stream was left before the app was launched
                return false;
            }
            boolean retry = false;
            try {
                if (!startApp()) {
                    retry = context.connListener.stageFailed(appName, 0, 0);
                    if (!retry) {
                        return false;
                    }
                }
                context.connListener.stageComplete(appName);
            } catch (HostHttpResponseException e) {
                e.printStackTrace();
                context.connListener.displayMessage(e.getMessage());
                retry = context.connListener.stageFailed(appName, 0, e.getErrorCode());
                if (!retry) {
                    return false;
                }
            } catch (XmlPullParserException | IOException e) {
                e.printStackTrace();
                context.connListener.displayMessage(e.getMessage());
                retry = context.connListener.stageFailed(appName, MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989, tryCount < 2 ? 0 : -408);
                if (!retry) {
                    return false;
                }
            }

            if (!retry) break;
            tryCount += 1;

            try {
                sleep(2000);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        } while (tryCount < 5);

        if (tryCount >= 5) {
            context.connListener.stageFailed(appName, 0, -408);
            return false;
        }

        ByteBuffer ib = ByteBuffer.allocate(16);
        ib.putInt(context.riKeyId);

        // Acquire the connection semaphore to ensure we only have one
        // connection going at once.
        try {
            connectionAllowed.acquire();
        } catch (InterruptedException e) {
            context.connListener.displayMessage(e.getMessage());
            context.connListener.stageFailed(appName, 0, 0);
            return false;
        }

        // Moonlight-core is not thread-safe with respect to connection start and stop, so
        // we must not invoke that functionality in parallel.
        boolean refused = false;
        synchronized (MoonBridge.class) {
            if (!gate.mayStart()) {
                // The stream was left while it was being set up: nothing native starts
                connectionAllowed.release();
                return false;
            }
            MoonBridge.setupBridge(videoDecoderRenderer, audioRenderer, connectionListener);
            int ret = MoonBridge.startConnection(context.serverAddress.address,
                    context.serverAppVersion, context.serverGfeVersion, context.rtspSessionUrl,
                    context.serverCodecModeSupport,
                    context.negotiatedWidth, context.negotiatedHeight,
                    context.streamConfig.getRefreshRate(), context.streamConfig.getBitrate(),
                    context.negotiatedPacketSize, context.negotiatedRemoteStreaming,
                    context.streamConfig.getAudioConfiguration().toInt(),
                    context.streamConfig.getSupportedVideoFormats(),
                    context.streamConfig.getClientRefreshRateX100(),
                    context.riKey.getEncoded(), ib.array(),
                    context.videoCapabilities,
                    context.streamConfig.getColorSpace(),
                    context.streamConfig.getColorRange());
            gate.onStartResult(ret == 0);
            if (ret == 0) inputPermission.streamStarted(context.permission);
            if (ret != 0) {
                // LiStartConnection() failed, so the caller is not expected
                // to stop the connection themselves. We need to release their
                // semaphore count for them.
                connectionAllowed.release();
                refused = true;
            }
        }
        return refused && !gate.isStopRequested() && context.connListener.lowerVideoMode(context.streamConfig) && prepareRestart();
    }

    /** The PC takes the stream's connection but not this input: a short notice over the stream, as every other message of the start. */
    private void showInputDenied(HostInput input)
    {
        context.connListener.displayTransientMessage(appContext.getString(input.denied));
    }

    /** The host resumes the app with the new mode in a session of its own, under a new key: the old one has already encrypted packets. */
    private boolean prepareRestart()
    {
        context.riKey = generateRiAesKey();
        context.riKeyId = generateRiKeyId();
        try {
            // The host sets its display for a new mode only while no session runs: let it end the refused one first
            sleep(RESTART_DELAY_MS);
        } catch (InterruptedException e) {
            return false;
        }
        return true;
    }

    /** Delos: no control-stream extension is needed for Vibepollo's authenticated bitrate endpoint. */
    public int setRuntimeBitrate(int bitrateKbps) throws IOException, XmlPullParserException {
        NvHTTP http = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId,
                context.serverCert, cryptoProvider);
        return http.setRuntimeBitrate(bitrateKbps);
    }

    public void sendExecServerCmd(final int cmdId) {
        if (!isMonkey) {
            MoonBridge.sendExecServerCmd(cmdId);
        }
    }
    
    public void sendMouseMove(final short deltaX, final short deltaY)
    {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseMove(deltaX, deltaY);
        }
    }

    public void sendMousePosition(short x, short y, short referenceWidth, short referenceHeight)
    {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMousePosition(x, y, referenceWidth, referenceHeight);
        }
    }

    public void sendMouseMoveAsMousePosition(short deltaX, short deltaY, short referenceWidth, short referenceHeight)
    {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight);
        }
    }

    public void sendMouseButtonDown(final byte mouseButton)
    {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseButton(MouseButtonPacket.PRESS_EVENT, mouseButton);
        }
    }
    
    public void sendMouseButtonUp(final byte mouseButton)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.RELEASE_EVENT, mouseButton);
        }
    }
    
    public void sendControllerInput(final short controllerNumber,
            final short activeGamepadMask, final int buttonFlags,
            final byte leftTrigger, final byte rightTrigger,
            final short leftStickX, final short leftStickY,
            final short rightStickX, final short rightStickY)
    {
        if (!isMonkey) {
            // A connected or released controller sends a neutral packet: that is no use of it
            if (buttonFlags != 0 || (leftTrigger | rightTrigger | leftStickX | leftStickY | rightStickX | rightStickY) != 0) {
                inputPermission.used(HostInput.CONTROLLER);
            }
            MoonBridge.sendMultiControllerInput(controllerNumber, activeGamepadMask, buttonFlags,
                    leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
        }
    }

    public void sendKeyboardInput(final short keyMap, final byte keyDirection, final byte modifier, final byte flags) {
        if (!isMonkey) {
            // Keys are also let go when the stream loses the focus
            if (keyDirection == KeyboardPacket.KEY_DOWN) inputPermission.used(HostInput.KEYBOARD);
            MoonBridge.sendKeyboardInput(keyMap, keyDirection, modifier, flags);
        }
    }
    
    public void sendMouseScroll(final byte scrollClicks) {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseHighResScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHScroll(final byte scrollClicks) {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseHighResHScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHighResScroll(final short scrollAmount) {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseHighResScroll(scrollAmount);
        }
    }

    public void sendMouseHighResHScroll(final short scrollAmount) {
        if (!isMonkey) {
            inputPermission.used(HostInput.MOUSE);
            MoonBridge.sendMouseHighResHScroll(scrollAmount);
        }
    }

    public int sendTouchEvent(byte eventType, int pointerId, float x, float y, float pressureOrDistance,
                              float contactAreaMajor, float contactAreaMinor, short rotation) {
        if (!isMonkey) {
            if (eventType == MoonBridge.LI_TOUCH_EVENT_DOWN) inputPermission.used(HostInput.TOUCH);
            return MoonBridge.sendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendPenEvent(byte eventType, byte toolType, byte penButtons, float x, float y,
                            float pressureOrDistance, float contactAreaMajor, float contactAreaMinor,
                            short rotation, byte tilt) {
        if (!isMonkey) {
            if (eventType == MoonBridge.LI_TOUCH_EVENT_DOWN) inputPermission.used(HostInput.PEN);
            return MoonBridge.sendPenEvent(eventType, toolType, penButtons, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation, tilt);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerArrivalEvent(byte controllerNumber, short activeGamepadMask, byte type,
                                          int supportedButtonFlags, short capabilities) {
        return MoonBridge.sendControllerArrivalEvent(controllerNumber, activeGamepadMask, type, supportedButtonFlags, capabilities);
    }

    public int sendControllerTouchEvent(byte controllerNumber, byte eventType, int pointerId,
                                        float x, float y, float pressure) {
        if (!isMonkey) {
            return MoonBridge.sendControllerTouchEvent(controllerNumber, eventType, pointerId, x, y, pressure);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerMotionEvent(byte controllerNumber, byte motionType,
                                         float x, float y, float z) {
        if (!isMonkey) {
            return MoonBridge.sendControllerMotionEvent(controllerNumber, motionType, x, y, z);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public void sendControllerBatteryEvent(byte controllerNumber, byte batteryState, byte batteryPercentage) {
        MoonBridge.sendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage);
    }

    public void sendUtf8Text(final String text) {
        if (!isMonkey) {
            inputPermission.used(HostInput.KEYBOARD);
            MoonBridge.sendUtf8Text(text);
        }
    }

    public static String findExternalAddressForMdns(String stunHostname, int stunPort) {
        return MoonBridge.findExternalAddressIP4(stunHostname, stunPort);
    }
}

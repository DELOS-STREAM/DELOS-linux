package com.limelight.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

/** Keeps Wi-Fi fully powered up (high-performance and, on Android 10+ but not on Wi-Fi 7, low-latency locks) during a stream. */
public final class WifiLockHolder {
    private WifiManager.WifiLock highPerfWifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;

    /** Creates and acquires the locks. */
    public void acquire(Context context) {
        WifiManager wifiMgr = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            highPerfWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Moonlight High Perf Lock");
            highPerfWifiLock.setReferenceCounted(false);
            highPerfWifiLock.acquire();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !breaksInLowLatencyMode(wifiMgr)) {
                lowLatencyWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Moonlight Low Latency Lock");
                lowLatencyWifiLock.setReferenceCounted(false);
                lowLatencyWifiLock.acquire();
            }
        } catch (SecurityException e) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            e.printStackTrace();
        }
    }

    /**
     * Whether the connection breaks when the low-latency mode turns on: on Wi-Fi 7 it can move the radio away from links in use. An AYN
     * Odin 2 on a multi-link network lost over half of its packets for 15 s and no stream started; without the mode it lost none.
     */
    @SuppressLint("MissingPermission")
    private static boolean breaksInLowLatencyMode(WifiManager wifiMgr) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false; // Wi-Fi 7 came with Android 13
        WifiInfo info = wifiMgr.getConnectionInfo();
        return info != null && info.getWifiStandard() >= ScanResult.WIFI_STANDARD_11BE;
    }

    /** Releases whichever locks were created. */
    public void release() {
        if (lowLatencyWifiLock != null) {
            lowLatencyWifiLock.release();
        }
        if (highPerfWifiLock != null) {
            highPerfWifiLock.release();
        }
    }
}

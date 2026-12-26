package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkCapabilities;

/** Whether the stream would go through a VPN, and the Wi-Fi locks held during a stream. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class NetworkHelpersTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    private void activeNetworkWith(boolean vpnTransport, boolean notVpn) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
        if (vpnTransport) shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_VPN);
        else shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        if (notVpn) shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
        shadowOf(cm).setNetworkCapabilities(cm.getActiveNetwork(), caps);
    }

    @Test public void aVpnIsRecognisedByItsTransportOrMissingNotVpnCapability() {
        activeNetworkWith(true, false);
        assertTrue(NetHelper.isActiveNetworkVpn(context));
        activeNetworkWith(false, true);
        assertFalse(NetHelper.isActiveNetworkVpn(context));
    }

    @Test public void noActiveNetworkIsNoVpn() {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        shadowOf(cm).setDefaultNetworkActive(false);
        shadowOf(cm).setActiveNetworkInfo(null);
        assertFalse(NetHelper.isActiveNetworkVpn(context));
    }

    @Test @org.robolectric.annotation.Config(sdk = 33) public void wifi7KeepsTheLowLatencyModeOff() {
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        for (int[] c : new int[][] {{android.net.wifi.ScanResult.WIFI_STANDARD_11AX, 2}, {android.net.wifi.ScanResult.WIFI_STANDARD_11BE, 1}}) {
            android.net.wifi.WifiInfo info = org.mockito.Mockito.mock(android.net.wifi.WifiInfo.class);
            org.mockito.Mockito.when(info.getWifiStandard()).thenReturn(c[0]);
            shadowOf(wifi).setConnectionInfo(info);
            WifiLockHolder holder = new WifiLockHolder();
            holder.acquire(context);
            assertEquals("standard " + c[0], c[1], shadowOf(wifi).getActiveLockCount());
            holder.release();
        }
    }

    @Test public void bothWifiLocksAreHeldDuringAStreamAndReleasedAfter() {
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiLockHolder holder = new WifiLockHolder();
        holder.acquire(context);
        assertTrue(shadowOf(wifi).getActiveLockCount() >= 2);
        holder.release();
        assertTrue(shadowOf(wifi).getActiveLockCount() == 0);
        new WifiLockHolder().release();
    }
}

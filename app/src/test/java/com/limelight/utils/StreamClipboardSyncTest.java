package com.limelight.utils;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.nvstream.http.NvHTTP;
import com.limelight.preferences.PreferenceConfiguration;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
public class StreamClipboardSyncTest {
    private ClipboardManager clipboard;
    private PreferenceConfiguration prefs;
    private StreamClipboardSync sync;
    private boolean connected;
    private NvHTTP http;
    private String toast;
    private final CountDownLatch toasted = new CountDownLatch(1);

    @Before
    public void setUp() {
        Context ctx = ApplicationProvider.getApplicationContext();
        clipboard = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        prefs = PreferenceConfiguration.readPreferences(ctx);
        sync = new StreamClipboardSync(ctx, prefs, new StreamClipboardSync.Host() {
            @Override
            public NvHTTP httpConn() {
                return http;
            }

            @Override
            public boolean isConnected() {
                return connected;
            }

            @Override
            public void showToast(String text, ToastKind kind) {
                toast = text;
                toasted.countDown();
            }
        });
    }

    @Test
    public void emptyClipboard_hasNoContent() {
        assertNull(sync.getClipboardContent(false));
        assertNull(sync.getClipboardContent(true));
    }

    @Test
    public void plainText_isReturnedOnce_thenMarkedAsSeen() {
        clipboard.setPrimaryClip(ClipData.newPlainText("label", "hello"));
        assertEquals("hello", sync.getClipboardContent(false));

        // The clip is now marked as Delos's own, so smart sync does not send it again
        PersistableBundle extras = clipboard.getPrimaryClipDescription().getExtras();
        assertTrue(extras.getBoolean(StreamClipboardSync.CLIPBOARD_IDENTIFIER));
        assertNull(sync.getClipboardContent(false));

        // A forced send (stream menu) still gets it
        assertEquals("hello", sync.getClipboardContent(true));
    }

    @Test
    public void ownClip_isSkippedUnlessForced() {
        ClipData own = ClipData.newPlainText(StreamClipboardSync.CLIPBOARD_IDENTIFIER, "from host");
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(StreamClipboardSync.CLIPBOARD_IDENTIFIER, true);
        own.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(own);

        assertNull(sync.getClipboardContent(false));
        assertEquals("from host", sync.getClipboardContent(true));
    }

    @Test
    public void nonTextClip_hasNoContent() {
        clipboard.setPrimaryClip(ClipData.newIntent("intent", new Intent(Intent.ACTION_VIEW)));
        assertNull(sync.getClipboardContent(false));
    }

    @Test
    public void focusChange_doesNothingWhenNotConnected() {
        prefs.smartClipboardSync = true;
        clipboard.setPrimaryClip(ClipData.newPlainText("label", "hello"));
        connected = false;
        assertFalse(sync.handleFocusChange(true));
        // Not read, so not marked either
        assertEquals("hello", sync.getClipboardContent(false));
    }

    @Test
    public void sendAndGet_failWithoutHttpClient() {
        connected = true;
        prefs.smartClipboardSync = true;
        clipboard.setPrimaryClip(ClipData.newPlainText("label", "hello"));
        assertFalse(sync.handleFocusChange(true));
        assertFalse(sync.handleFocusChange(false));
        assertFalse(sync.sendClipboard(true));
        assertFalse(sync.getClipboard(0));
    }

    @Test
    public void sendFailure_showsNoExceptionText() throws Exception {
        http = mock(NvHTTP.class);
        // A failure that carries the copied text must not put it on screen
        when(http.sendClipboard("secret password")).thenThrow(new IOException("bad request: secret password"));
        prefs.smartClipboardSyncToast = true;
        clipboard.setPrimaryClip(ClipData.newPlainText("label", "secret password"));
        assertTrue(sync.sendClipboard(true));
        assertTrue(toasted.await(5, TimeUnit.SECONDS));
        assertFalse(toast.contains("secret"));
    }
}

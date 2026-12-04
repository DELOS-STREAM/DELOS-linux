package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;

/** The exported poster provider as other apps call it: read-only, only cached box art, nothing else. */
@RunWith(RobolectricTestRunner.class)
public class PosterContentProviderAccessTest {
    private PosterContentProvider provider() {
        return Robolectric.buildContentProvider(PosterContentProvider.class).create().get();
    }

    @Test public void aCachedPosterOpensReadOnly() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File dir = new File(new File(context.getCacheDir(), "boxart"), "uuid-1");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, "42.png"))) { out.write(new byte[] {1, 2, 3}); }
        Uri uri = PosterContentProvider.createBoxArtUri("uuid-1", "42");
        try (ParcelFileDescriptor fd = provider().openFile(uri, "r")) {
            assertNotNull(fd);
            assertEquals(3, fd.getStatSize());
        }
        assertEquals(PosterContentProvider.PNG_MIME_TYPE, provider().getType(uri));
    }

    @Test public void writesQueriesAndMalformedUrisAreRefused() {
        PosterContentProvider p = provider();
        Uri uri = PosterContentProvider.createBoxArtUri("uuid-1", "42");
        assertThrows(UnsupportedOperationException.class, () -> p.openFile(uri, "w"));
        assertThrows(UnsupportedOperationException.class, () -> p.insert(uri, null));
        assertThrows(UnsupportedOperationException.class, () -> p.delete(uri, null, null));
        assertThrows(UnsupportedOperationException.class, () -> p.update(uri, null, null, null));
        assertThrows(UnsupportedOperationException.class, () -> p.query(uri, null, null, null, null));
        Uri tooShort = Uri.parse("content://" + PosterContentProvider.AUTHORITY + "/boxart/uuid-1");
        assertThrows(FileNotFoundException.class, () -> p.openFile(tooShort, "r"));
        assertThrows(FileNotFoundException.class, () -> p.openFile(PosterContentProvider.createBoxArtUri("missing", "1"), "r"));
    }
}

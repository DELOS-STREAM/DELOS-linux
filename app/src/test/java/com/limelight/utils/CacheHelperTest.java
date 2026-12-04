package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** The cache paths carry values from outside the app (server UUIDs, content URIs): no component may leave its directory. */
public class CacheHelperTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void unsafeComponentsAreRefused() {
        File root = folder.getRoot();
        for (String bad : new String[] {"..", "a/b", "a\\b", "a\0b", null}) {
            assertThrows(IllegalArgumentException.class, () -> CacheHelper.openPath(false, root, "boxart", bad));
        }
        assertEquals(new File(new File(root, "boxart"), "1.png"), CacheHelper.openPath(false, root, "boxart", "1.png"));
    }

    @Test public void writeReadSizeExistsDelete() throws IOException {
        File root = folder.getRoot();
        try (OutputStream out = CacheHelper.openCacheFileForOutput(root, "uuid-1", "art.txt")) {
            CacheHelper.writeStringToOutputStream(out, "héllo");
        }
        assertTrue("parent directories are created for a write", new File(root, "uuid-1").isDirectory());
        assertTrue(CacheHelper.cacheFileExists(root, "uuid-1", "art.txt"));
        assertEquals("héllo".getBytes(StandardCharsets.UTF_8).length, CacheHelper.getFileSize(root, "uuid-1", "art.txt"));
        try (InputStream in = CacheHelper.openCacheFileForInput(root, "uuid-1", "art.txt")) {
            assertEquals("héllo", CacheHelper.readInputStreamToString(in));
        }
        assertTrue(CacheHelper.deleteCacheFile(root, "uuid-1", "art.txt"));
        assertFalse(CacheHelper.cacheFileExists(root, "uuid-1", "art.txt"));
    }

    @Test public void copyingStopsAtTheMaximumLength() throws IOException {
        byte[] data = new byte[10_000];
        ByteArrayOutputStream small = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> CacheHelper.writeInputStreamToOutputStream(new ByteArrayInputStream(data), small, 5_000));
        ByteArrayOutputStream big = new ByteArrayOutputStream();
        CacheHelper.writeInputStreamToOutputStream(new ByteArrayInputStream(data), big, 20_000);
        assertEquals(10_000, big.size());
    }
}

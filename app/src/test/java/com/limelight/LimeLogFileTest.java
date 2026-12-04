package com.limelight;

import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;

/** The streaming core's log can also go to a file: every level written there. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class LimeLogFileTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void messagesOfEveryLevelReachTheLogFile() throws Exception {
        File file = new File(folder.getRoot(), "lime.log");
        LimeLog.setFileHandler(file.getPath());
        LimeLog.info("info line");
        LimeLog.warning("warning line");
        LimeLog.severe("severe line");
        String text = new String(Files.readAllBytes(file.toPath()), "UTF-8");
        assertTrue(text.contains("info line"));
        assertTrue(text.contains("warning line"));
        assertTrue(text.contains("severe line"));
    }
}

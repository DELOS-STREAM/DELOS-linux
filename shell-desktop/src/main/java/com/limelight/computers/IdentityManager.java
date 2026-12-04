package com.limelight.computers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Random;

import com.limelight.LimeLog;
import com.limelight.shell.platform.Context;
import com.limelight.utils.OwnerOnlyFiles;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/computers/IdentityManager.java: the same 16-hex-digit id in the
 * file "uniqueid" of the files folder, written owner-only.
 */
public class IdentityManager {
    private static final String UNIQUE_ID_FILE_NAME = "uniqueid";
    private static final int UID_SIZE_IN_BYTES = 8;

    private String uniqueId;

    public IdentityManager(Context c) {
        uniqueId = loadUniqueId(c);
        if (uniqueId == null) {
            uniqueId = generateNewUniqueId(c);
        }

        LimeLog.info("UID is now: "+uniqueId);
    }

    public String getUniqueId() {
        return uniqueId;
    }

    private static String loadUniqueId(Context c) {
        File file = new File(c.getFilesDir(), UNIQUE_ID_FILE_NAME);
        LimeLog.info("Reading UID from disk");
        if (!file.isFile()) {
            LimeLog.info("No UID file found");
            return null;
        }
        try {
            String uid = new String(Files.readAllBytes(file.toPath()), StandardCharsets.US_ASCII);
            // 2 Hex digits per byte
            if (uid.length() < UID_SIZE_IN_BYTES * 2) {
                LimeLog.severe("UID file data is truncated");
                return null;
            }
            return uid.substring(0, UID_SIZE_IN_BYTES * 2);
        } catch (IOException e) {
            LimeLog.severe("Error while reading UID file");
            e.printStackTrace();
            return null;
        }
    }

    private static String generateNewUniqueId(Context c) {
        // Generate a new UID hex string
        LimeLog.info("Generating new UID");
        String uidStr = String.format((Locale)null, "%016x", new Random().nextLong());

        try {
            OwnerOnlyFiles.write(new File(c.getFilesDir(), UNIQUE_ID_FILE_NAME), uidStr.getBytes(StandardCharsets.US_ASCII));
            LimeLog.info("UID written to disk");
        } catch (IOException e) {
            LimeLog.severe("Error while writing UID file");
            e.printStackTrace();
        }

        // We can return a UID even if I/O fails
        return uidStr;
    }
}

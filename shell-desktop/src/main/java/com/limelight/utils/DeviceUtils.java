package com.limelight.utils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/DeviceUtils.java: the same answers read from the PC's
 * firmware tables (/sys/class/dmi/id) and the kernel version instead of Android's Build.
 */
public final class DeviceUtils {

    private DeviceUtils() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @return the Linux kernel version, e.g. "6.8.0-45-generic"
     */
    public static String getSDKVersionName() {
        return System.getProperty("os.version", "");
    }

    /**
     * @return the PC's manufacturer, e.g. "Valve"
     */
    public static String getManufacturer() {
        return dmi("sys_vendor");
    }

    /**
     * @return the PC's model without whitespace, e.g. "Jupiter"
     */
    public static String getModel() {
        String model = dmi("product_name");
        if (model.isEmpty()) {
            model = "Linux";
        }
        return model.trim().replaceAll("\\s*", "");
    }

    private static String dmi(String field) {
        try {
            return new String(Files.readAllBytes(Path.of("/sys/class/dmi/id", field)), StandardCharsets.UTF_8).trim();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}

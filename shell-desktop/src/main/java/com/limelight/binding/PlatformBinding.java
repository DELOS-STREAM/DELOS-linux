package com.limelight.binding;

import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.shell.platform.Context;

/** DELOS for Linux twin of app/src/main/java/com/limelight/binding/PlatformBinding.java: the same client identity. */
public class PlatformBinding {
    public static LimelightCryptoProvider getCryptoProvider(Context c) {
        return new AndroidCryptoProvider(c);
    }
}

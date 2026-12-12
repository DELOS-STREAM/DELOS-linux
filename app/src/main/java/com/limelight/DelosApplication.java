package com.limelight;

import android.app.Application;
import com.limelight.shell.settings.AppLanguage;
import com.limelight.display.DisplayInventory;
import com.limelight.diag.CrashReporter;
import com.limelight.diag.DiagLog;
import com.limelight.utils.DelosToast;
import com.limelight.utils.ToastKind;

import com.limelight.profiles.ProfilesManager;

public class DelosApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        // The diagnostic log starts first, so everything that follows can be in it (docs/DIAGNOSTICS.md)
        DiagLog.init(this);
        // One diagnostic-log line per display now and per display change (docs/DUAL_SCREEN.md)
        DisplayInventory.startLogging(this);
        CrashReporter.INSTANCE.install(this);
        // The app language before anything shows text (Android 10-12: onto the application context; every version: adopts the old Language preference once)
        AppLanguage.initApplication(this);
        // PlayStation internet play: a console not found on this network is reached through PSN (ps/remote)
        com.limelight.ps.remote.PsRemoteAndroid.registerInternetPlay();
        ProfilesManager profilesManager = ProfilesManager.getInstance();
        if (!profilesManager.load(this)) {
            DelosToast.show(this, R.string.profile_manager_failed_to_load, DelosToast.LONG, ToastKind.ERROR);
        }
    }
}
package com.arview.cardboard;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

/** Installs the in-app crash log handler as early as possible. */
public class ArViewApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        clearStaleCrashLog();
        CrashLog.install(this);
    }

    private void clearStaleCrashLog() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            long versionCode = android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode()
                    : info.versionCode;
            SharedPreferences prefs = getSharedPreferences("ar_view_internal", Context.MODE_PRIVATE);
            if (prefs.getLong("last_crash_version", -1L) != versionCode) {
                CrashLog.clear(this);
                prefs.edit().putLong("last_crash_version", versionCode).apply();
            }
        } catch (Throwable ignored) {
            // Never let diagnostics break application startup.
        }
    }
}

package com.arview.cardboard;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.google.ar.core.ArCoreApk;
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException;

/** Start screen: how to use the hands, with or without a headset, and go. */
public class MainActivity extends Activity {
    private static final int REQUEST_CAMERA = 1001;

    private Settings settings;
    private View modeGlasses;
    private View modePhone;
    private TextView startHint;
    private boolean pendingArCoreStart;
    private boolean arCoreInstallRequested;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new Settings(this);
        setContentView(R.layout.activity_main);
        modeGlasses = findViewById(R.id.modeGlasses);
        modePhone = findViewById(R.id.modePhone);
        startHint = findViewById(R.id.startHint);
        modeGlasses.setOnClickListener(v -> setMode(false));
        modePhone.setOnClickListener(v -> setMode(true));
        findViewById(R.id.startButton).setOnClickListener(v -> startVr());
        findViewById(R.id.settingsButton).setOnClickListener(
                v -> startActivity(new Intent(this, SettingsActivity.class)));
        showCrash();
    }

    private void setMode(boolean mono) {
        settings.setMonoView(mono);
        showMode();
    }

    private void showMode() {
        boolean mono = settings.isMonoView();
        modeGlasses.setSelected(!mono);
        modePhone.setSelected(mono);
        startHint.setText(mono ? R.string.start_hint_phone : R.string.start_hint_glasses);
    }

    private void showCrash() {
        String crash = CrashLog.read(this);
        if (crash == null || crash.isEmpty()) {
            return;
        }
        View card = findViewById(R.id.crashCard);
        ((TextView) findViewById(R.id.crashText)).setText(crash);
        card.setVisibility(View.VISIBLE);
        findViewById(R.id.copyCrashButton).setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("AR View crash", crash));
                Toast.makeText(this, R.string.crash_copied, Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.hideCrashButton).setOnClickListener(v -> {
            CrashLog.clear(this);
            card.setVisibility(View.GONE);
        });
    }

    private void startVr() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
            return;
        }
        prepareAndLaunchVr();
    }

    private void prepareAndLaunchVr() {
        if (!settings.isUseArCore()) {
            launchVr(false);
            return;
        }
        try {
            ArCoreApk.Availability availability =
                    ArCoreApk.getInstance().checkAvailability(this);
            if (availability == ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE) {
                Toast.makeText(this, R.string.arcore_fallback_toast, Toast.LENGTH_LONG).show();
                launchVr(false);
                return;
            }
            if (availability == ArCoreApk.Availability.SUPPORTED_INSTALLED) {
                arCoreInstallRequested = false;
                pendingArCoreStart = false;
                launchVr(true);
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to the install request, which reports its own error.
        }
        try {
            boolean firstRequest = !arCoreInstallRequested;
            ArCoreApk.InstallStatus status = ArCoreApk.getInstance()
                    .requestInstall(this, firstRequest);
            if (status == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                if (firstRequest) {
                    arCoreInstallRequested = true;
                    pendingArCoreStart = true;
                    return;
                }
                // We came back from the install flow, but ARCore is still absent.
                arCoreInstallRequested = false;
                pendingArCoreStart = false;
                Toast.makeText(this, R.string.arcore_fallback_toast, Toast.LENGTH_LONG).show();
                launchVr(false);
                return;
            }
            arCoreInstallRequested = false;
            pendingArCoreStart = false;
            launchVr(true);
        } catch (UnavailableUserDeclinedInstallationException e) {
            // Respect the answer: do not open the store on every start.
            settings.setUseArCore(false);
            pendingArCoreStart = false;
            arCoreInstallRequested = false;
            Toast.makeText(this, R.string.arcore_declined_toast, Toast.LENGTH_LONG).show();
            launchVr(false);
        } catch (Throwable t) {
            arCoreInstallRequested = false;
            pendingArCoreStart = false;
            Toast.makeText(this, R.string.arcore_fallback_toast, Toast.LENGTH_LONG).show();
            launchVr(false);
        }
    }

    private void launchVr(boolean useArCore) {
        Intent intent = new Intent(this, VrActivity.class);
        intent.putExtra(VrActivity.EXTRA_USE_ARCORE, useArCore);
        startActivity(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        showMode();
        if (pendingArCoreStart) {
            pendingArCoreStart = false;
            startVr();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_CAMERA) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            prepareAndLaunchVr();
        } else {
            Toast.makeText(this, R.string.permission_denied, Toast.LENGTH_LONG).show();
        }
    }
}

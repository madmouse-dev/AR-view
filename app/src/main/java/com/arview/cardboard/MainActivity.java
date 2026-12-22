package com.arview.cardboard;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.ar.core.ArCoreApk;

/**
 * Menu with calibration controls. The VR activity itself is intentionally
 * minimal so that nothing steals focus while the phone sits inside a headset.
 */
public class MainActivity extends Activity {
    private static final int REQUEST_CAMERA = 1001;
    private static final int IPD_MIN = Settings.MIN_IPD_MM;
    private static final int SCALE_MIN = 80;

    private Settings settings;

    private SeekBar ipdSeek;
    private SeekBar lensSeek;
    private SeekBar scaleSeek;
    private SeekBar screenDistanceSeek;
    private SeekBar screenSizeSeek;
    private SeekBar screenOffsetXSeek;
    private SeekBar screenOffsetYSeek;
    private SeekBar eyeVerticalSeek;
    private SeekBar screenConvergenceSeek;
    private TextView ipdValue;
    private TextView lensValue;
    private TextView scaleValue;
    private TextView screenDistanceValue;
    private TextView screenSizeValue;
    private TextView screenOffsetXValue;
    private TextView screenOffsetYValue;
    private TextView eyeVerticalValue;
    private TextView screenConvergenceValue;
    private Button rotationButton;
    private Switch handsSwitch;
    private Switch arCoreSwitch;
    private Switch swapEyesSwitch;
    private View crashCard;
    private TextView crashText;

    private int cameraRotation;
    private boolean bindingUi;
    private boolean pendingArCoreStart;
    private boolean arCoreInstallRequested;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new Settings(this);
        setContentView(R.layout.activity_main);

        ipdSeek = findViewById(R.id.ipdSeek);
        lensSeek = findViewById(R.id.lensSeek);
        scaleSeek = findViewById(R.id.scaleSeek);
        screenDistanceSeek = findViewById(R.id.screenDistanceSeek);
        screenSizeSeek = findViewById(R.id.screenSizeSeek);
        screenOffsetXSeek = findViewById(R.id.screenOffsetXSeek);
        screenOffsetYSeek = findViewById(R.id.screenOffsetYSeek);
        eyeVerticalSeek = findViewById(R.id.eyeVerticalSeek);
        screenConvergenceSeek = findViewById(R.id.screenConvergenceSeek);
        ipdValue = findViewById(R.id.ipdValue);
        lensValue = findViewById(R.id.lensValue);
        scaleValue = findViewById(R.id.scaleValue);
        screenDistanceValue = findViewById(R.id.screenDistanceValue);
        screenSizeValue = findViewById(R.id.screenSizeValue);
        screenOffsetXValue = findViewById(R.id.screenOffsetXValue);
        screenOffsetYValue = findViewById(R.id.screenOffsetYValue);
        eyeVerticalValue = findViewById(R.id.eyeVerticalValue);
        screenConvergenceValue = findViewById(R.id.screenConvergenceValue);
        rotationButton = findViewById(R.id.rotationButton);
        handsSwitch = findViewById(R.id.handsSwitch);
        arCoreSwitch = findViewById(R.id.arCoreSwitch);
        swapEyesSwitch = findViewById(R.id.swapEyesSwitch);

        setupSeekBar(ipdSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int mm = IPD_MIN + progress;
                ipdValue.setText(getString(R.string.settings_ipd_value, mm));
                if (fromUser && !bindingUi) {
                    settings.setIpdMm(mm);
                }
            }
        });
        setupSeekBar(lensSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                lensValue.setText(progress + "%");
                if (fromUser && !bindingUi) {
                    settings.setLensPercent(progress);
                }
            }
        });
        setupSeekBar(scaleSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                scaleValue.setText((SCALE_MIN + progress) + "%");
                if (fromUser && !bindingUi) {
                    settings.setScalePercent(SCALE_MIN + progress);
                }
            }
        });
        setupSeekBar(screenDistanceSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int value = Settings.MIN_SCREEN_DISTANCE_CM + progress;
                screenDistanceValue.setText(getString(R.string.value_cm, value));
                if (fromUser && !bindingUi) {
                    settings.setScreenDistanceCm(value);
                }
            }
        });
        setupSeekBar(screenSizeSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int value = Settings.MIN_SCREEN_SIZE_PCT + progress;
                screenSizeValue.setText(getString(R.string.value_percent, value));
                if (fromUser && !bindingUi) {
                    settings.setScreenSizePercent(value);
                }
            }
        });
        setupSeekBar(screenOffsetXSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int value = Settings.MIN_SCREEN_OFFSET_CM + progress;
                screenOffsetXValue.setText(getString(R.string.value_signed_cm, value));
                if (fromUser && !bindingUi) {
                    settings.setScreenOffsetXCm(value);
                }
            }
        });
        setupSeekBar(screenOffsetYSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int value = Settings.MIN_SCREEN_OFFSET_CM + progress;
                screenOffsetYValue.setText(getString(R.string.value_signed_cm, value));
                if (fromUser && !bindingUi) {
                    settings.setScreenOffsetYCm(value);
                }
            }
        });
        setupSeekBar(eyeVerticalSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int value = Settings.MIN_EYE_VERTICAL_MM + progress;
                eyeVerticalValue.setText(getString(R.string.value_signed_mm, value));
                if (fromUser && !bindingUi) {
                    settings.setEyeVerticalMm(value);
                }
            }
        });
        setupSeekBar(screenConvergenceSeek, new ValueHandler() {
            @Override
            public void onValue(int progress, boolean fromUser) {
                int value = Settings.MIN_SCREEN_CONVERGENCE_PCT + progress;
                screenConvergenceValue.setText(
                        getString(R.string.value_signed_percent, value));
                if (fromUser && !bindingUi) {
                    settings.setScreenConvergencePercent(value);
                }
            }
        });

        rotationButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cameraRotation < 0) {
                    cameraRotation = 0;
                } else if (cameraRotation >= 270) {
                    cameraRotation = -1;
                } else {
                    cameraRotation += 90;
                }
                updateRotationLabel();
                settings.setCameraRotation(cameraRotation);
            }
        });

        handsSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!bindingUi) {
                settings.setHandTracking(isChecked);
            }
        });
        arCoreSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!bindingUi) {
                settings.setUseArCore(isChecked);
            }
        });
        swapEyesSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!bindingUi) {
                settings.setSwapEyes(isChecked);
            }
        });

        findViewById(R.id.resetButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                settings.reset();
                refreshUi();
                Toast.makeText(MainActivity.this, R.string.settings_reset_done, Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.startButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startVr();
            }
        });

        refreshUi();
        setupCrashCard();
    }

    private void setupCrashCard() {
        crashCard = findViewById(R.id.crashCard);
        crashText = findViewById(R.id.crashText);
        if (crashCard == null || crashText == null) {
            return;
        }

        findViewById(R.id.copyCrashButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager clipboard =
                        (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(
                            ClipData.newPlainText("AR View crash", crashText.getText()));
                    Toast.makeText(MainActivity.this, R.string.crash_copied,
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
        findViewById(R.id.hideCrashButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CrashLog.clear(MainActivity.this);
                crashCard.setVisibility(View.GONE);
            }
        });

        String crash = CrashLog.read(this);
        if (crash != null && !crash.isEmpty()) {
            crashText.setText(crash);
            crashCard.setVisibility(View.VISIBLE);
        }
    }

    private interface ValueHandler {
        void onValue(int progress, boolean fromUser);
    }

    private void setupSeekBar(SeekBar seekBar, final ValueHandler handler) {
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                handler.onValue(progress, fromUser);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
    }

    private void refreshUi() {
        bindingUi = true;
        ipdSeek.setProgress(settings.getIpdMm() - IPD_MIN);
        lensSeek.setProgress(settings.getLensPercent());
        scaleSeek.setProgress(settings.getScalePercent() - SCALE_MIN);
        screenDistanceSeek.setProgress(settings.getScreenDistanceCm()
                - Settings.MIN_SCREEN_DISTANCE_CM);
        screenSizeSeek.setProgress(settings.getScreenSizePercent()
                - Settings.MIN_SCREEN_SIZE_PCT);
        screenOffsetXSeek.setProgress(settings.getScreenOffsetXCm()
                - Settings.MIN_SCREEN_OFFSET_CM);
        screenOffsetYSeek.setProgress(settings.getScreenOffsetYCm()
                - Settings.MIN_SCREEN_OFFSET_CM);
        eyeVerticalSeek.setProgress(settings.getEyeVerticalMm()
                - Settings.MIN_EYE_VERTICAL_MM);
        screenConvergenceSeek.setProgress(settings.getScreenConvergencePercent()
                - Settings.MIN_SCREEN_CONVERGENCE_PCT);
        handsSwitch.setChecked(settings.isHandTracking());
        arCoreSwitch.setChecked(settings.isUseArCore());
        swapEyesSwitch.setChecked(settings.isSwapEyes());
        cameraRotation = settings.getCameraRotation();
        updateRotationLabel();
        bindingUi = false;

        // Programmatic SeekBar updates use fromUser=false, so refresh the labels
        // explicitly as well.
        ipdValue.setText(getString(R.string.settings_ipd_value, settings.getIpdMm()));
        lensValue.setText(settings.getLensPercent() + "%");
        scaleValue.setText(settings.getScalePercent() + "%");
        screenDistanceValue.setText(getString(R.string.value_cm,
                settings.getScreenDistanceCm()));
        screenSizeValue.setText(getString(R.string.value_percent,
                settings.getScreenSizePercent()));
        screenOffsetXValue.setText(getString(R.string.value_signed_cm,
                settings.getScreenOffsetXCm()));
        screenOffsetYValue.setText(getString(R.string.value_signed_cm,
                settings.getScreenOffsetYCm()));
        eyeVerticalValue.setText(getString(R.string.value_signed_mm,
                settings.getEyeVerticalMm()));
        screenConvergenceValue.setText(getString(R.string.value_signed_percent,
                settings.getScreenConvergencePercent()));
    }

    private void updateRotationLabel() {
        if (cameraRotation < 0) {
            rotationButton.setText(R.string.rotation_auto);
        } else {
            rotationButton.setText(getString(R.string.rotation_deg, cameraRotation));
        }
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
        refreshUi();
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

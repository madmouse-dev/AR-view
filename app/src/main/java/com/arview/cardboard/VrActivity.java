package com.arview.cardboard;

import android.Manifest;
import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Toast;

import com.arview.cardboard.camera.CameraController;
import com.arview.cardboard.browser.BrowserController;
import com.arview.cardboard.gl.ArRenderer;
import com.arview.cardboard.hands.HandTracker;
import com.google.ar.core.Config;
import com.google.ar.core.Session;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Full-screen stereoscopic AR activity. All UI is rendered in OpenGL; the
 * system bars are hidden so the phone can be inserted into a Cardboard-style
 * viewer.
 */
public class VrActivity extends Activity {
    public static final String EXTRA_USE_ARCORE = "use_arcore";
    private static final long EXIT_HOLD_MS = 1300L;

    private Settings settings;
    private GLSurfaceView glView;
    private ArRenderer renderer;
    private CameraController cameraController;
    private HandTracker handTracker;
    private BrowserController browserController;
    private Session arCoreSession;
    private boolean arCoreResumed;
    private SensorManager sensorManager;
    private Sensor rotationSensor;
    private DisplayManager displayManager;
    private final float[] rotationMatrix = new float[9];
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable volumeDownExit;
    private boolean volumeDownLongPressed = false;

    private final SensorEventListener sensorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (renderer == null) {
                return;
            }
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            renderer.setSensorRotation(rotationMatrix);
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
        }
    };

    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    // onConfigurationChanged() is not delivered for a 180
                    // degree rotation inside the same landscape orientation.
                    // ARCore needs every display rotation change.
                    updateDisplayRotation();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.camera_permission_lost, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        settings = new Settings(this);
        if (settings.isHandTracking()) {
            handTracker = new HandTracker(this);
        }

        boolean useArCore = getIntent().getBooleanExtra(EXTRA_USE_ARCORE,
                settings.isUseArCore());
        if (useArCore) {
            Session session = null;
            try {
                session = new Session(this);
                Config config = new Config(session);
                config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
                config.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
                config.setDepthMode(Config.DepthMode.DISABLED);
                config.setInstantPlacementMode(Config.InstantPlacementMode.DISABLED);
                config.setFocusMode(Config.FocusMode.AUTO);
                session.configure(config);
                arCoreSession = session;
            } catch (Throwable t) {
                if (session != null) {
                    try {
                        session.close();
                    } catch (Throwable ignored) {
                    }
                }
                arCoreSession = null;
                Toast.makeText(this, R.string.arcore_fallback_toast, Toast.LENGTH_LONG).show();
            }
        }

        if (arCoreSession == null) {
            sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
            rotationSensor = pickRotationSensor();
        }
        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);

        try {
            browserController = new BrowserController(this);
        } catch (Throwable t) {
            Log.w("ARViewVr", "Could not start browser", t);
            browserController = null;
            Toast.makeText(this, R.string.browser_unavailable, Toast.LENGTH_LONG).show();
        }

        renderer = new ArRenderer(this, settings, handTracker, arCoreSession, browserController);
        if (arCoreSession == null) {
            cameraController = new CameraController(this, renderer, handTracker,
                    settings.isHandTracking());
            renderer.setCameraController(cameraController);
        }
        renderer.setExitAction(() -> runOnUiThread(() -> {
            if (!isFinishing()) {
                finish();
            }
        }));

        glView = new GLSurfaceView(this);
        // ARCore requires an OpenGL ES 3.x context for its camera texture
        // integration. The 3DoF Camera2 fallback keeps the old ES 2.0 context.
        glView.setEGLContextClientVersion(arCoreSession != null ? 3 : 2);
        glView.setEGLConfigChooser(8, 8, 8, 0, 16, 0);
        glView.setPreserveEGLContextOnPause(true);
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        glView.setOnClickListener(v -> glView.queueEvent(renderer::toggleBrowser));
        setContentView(glView);
        // Android 17's PhoneWindow.getInsetsController() dereferences the
        // DecorView, so this must run after setContentView().
        hideSystemUi();

        updateDisplayRotation();
        if (arCoreSession == null && rotationSensor == null) {
            Toast.makeText(this, R.string.no_rotation_sensor, Toast.LENGTH_LONG).show();
        }
    }

    private Sensor pickRotationSensor() {
        if (sensorManager == null) {
            return null;
        }
        // Gyro + accelerometer fusion, without a magnetometer, is the most
        // stable choice inside a viewer that may contain magnets.
        Sensor sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (sensor != null) {
            return sensor;
        }
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (sensor != null) {
            return sensor;
        }
        return sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        updateDisplayRotation();
        if (browserController != null) {
            browserController.resume();
        }
        if (displayManager != null) {
            displayManager.registerDisplayListener(displayListener, mainHandler);
        }
        if (sensorManager != null && rotationSensor != null) {
            sensorManager.registerListener(sensorListener, rotationSensor,
                    SensorManager.SENSOR_DELAY_GAME);
        }
        if (arCoreSession != null) {
            try {
                arCoreSession.resume();
                arCoreResumed = true;
                if (renderer != null) {
                    renderer.setArCoreSessionActive(true);
                }
            } catch (Throwable e) {
                Log.w("ARViewVr", "ARCore camera not available", e);
                Toast.makeText(this, R.string.camera_error_open, Toast.LENGTH_LONG).show();
                try {
                    arCoreSession.close();
                } catch (Throwable ignored) {
                }
                arCoreSession = null;
                arCoreResumed = false;
                finish();
                return;
            }
        }
        if (glView != null) {
            glView.onResume();
            if (renderer != null) {
                glView.queueEvent(renderer::startCameraIfNeeded);
            }
        }
    }

    @Override
    protected void onPause() {
        if (displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
        }
        if (sensorManager != null) {
            sensorManager.unregisterListener(sensorListener);
        }
        mainHandler.removeCallbacksAndMessages(null);
        if (glView != null && renderer != null) {
            final CountDownLatch latch = new CountDownLatch(1);
            glView.queueEvent(() -> {
                try {
                    renderer.stopCamera();
                } finally {
                    latch.countDown();
                }
            });
            try {
                latch.await(2500L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (glView != null) {
            glView.onPause();
        }
        if (arCoreResumed && arCoreSession != null) {
            arCoreSession.pause();
            arCoreResumed = false;
        }
        if (renderer != null) {
            renderer.setArCoreSessionActive(false);
        }
        if (browserController != null) {
            browserController.cancelTouch();
            browserController.pause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (renderer != null) {
            renderer.setArCoreSessionActive(false);
        }
        if (cameraController != null) {
            cameraController.destroy();
        }
        if (handTracker != null) {
            handTracker.close();
        }
        if (arCoreSession != null) {
            try {
                arCoreSession.close();
            } catch (Throwable ignored) {
            }
            arCoreSession = null;
        }
        if (browserController != null) {
            browserController.destroy();
            browserController = null;
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateDisplayRotation();
        hideSystemUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    private void updateDisplayRotation() {
        // getDefaultDisplay() is deprecated, but using it keeps the code
        // compatible with API 24 without version branches.
        @SuppressWarnings("deprecation")
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = OrientationHelper.rotationToDegrees(rotation);
        if (renderer != null) {
            renderer.setDisplayRotation(degrees);
        }
    }

    private void hideSystemUi() {
        View decor = getWindow().peekDecorView();
        if (decor == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = decor.getWindowInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        final int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0
                    && glView != null && renderer != null) {
                glView.queueEvent(renderer::toggleBrowser);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                volumeDownLongPressed = false;
                if (volumeDownExit != null) {
                    mainHandler.removeCallbacks(volumeDownExit);
                }
                volumeDownExit = () -> {
                    volumeDownLongPressed = true;
                    finish();
                };
                mainHandler.postDelayed(volumeDownExit, EXIT_HOLD_MS);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                if (volumeDownExit != null) {
                    mainHandler.removeCallbacks(volumeDownExit);
                }
                if (!volumeDownLongPressed && glView != null && renderer != null) {
                    glView.queueEvent(renderer::requestRecenter);
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}

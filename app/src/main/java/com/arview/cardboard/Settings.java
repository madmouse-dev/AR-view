package com.arview.cardboard;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent user settings shared by the menu and the VR activity.
 */
public final class Settings {
    private static final String PREFS = "ar_view_settings_v2";

    private static final String KEY_IPD = "ipd_mm";
    private static final String KEY_LENS = "lens_distortion_pct";
    private static final String KEY_SCALE = "image_scale_pct";
    private static final String KEY_ROTATION = "camera_rotation";
    private static final String KEY_HANDS = "hand_tracking";
    private static final String KEY_ARCORE = "use_arcore";
    private static final String LEGACY_KEY_ULTRA_WIDE_CAMERA = "ultra_wide_camera";
    private static final String KEY_ENV_VR = "vr_environment";
    private static final String KEY_MONO = "mono_view";
    private static final String KEY_SCREEN_DISTANCE = "screen_distance_cm";
    private static final String KEY_SCREEN_SIZE = "screen_size_pct";
    private static final String KEY_SCREEN_OFFSET_X = "screen_offset_x_cm";
    private static final String KEY_SCREEN_OFFSET_Y = "screen_offset_y_cm";
    private static final String KEY_EYE_VERTICAL = "eye_vertical_mm";
    private static final String KEY_SWAP_EYES = "swap_eyes";
    private static final String KEY_SCREEN_CONVERGENCE = "screen_convergence_pct";
    private static final String KEY_WINDOW_SCALE = "window_scale_pct";
    private static final String KEY_ENV_MAP = "vr_environment_map";
    private static final String KEY_BACKGROUND_DIM = "background_dim_pct";

    private static final String KEY_HINT_DONE = "hint_done";

    public static final int DEF_IPD_MM = 62;
    public static final int DEF_LENS_PCT = 20;
    public static final int DEF_SCALE_PCT = 100;
    public static final int DEF_CAMERA_ROTATION = -1; // auto
    public static final boolean DEF_HANDS = true;
    public static final boolean DEF_ARCORE = true;
    public static final boolean DEF_ENV_VR = false;
    public static final boolean DEF_MONO = false;
    public static final int DEF_SCREEN_DISTANCE_CM = 240;
    public static final int DEF_SCREEN_SIZE_PCT = 100;
    public static final int DEF_SCREEN_OFFSET_X_CM = 0;
    public static final int DEF_SCREEN_OFFSET_Y_CM = 0;
    public static final int DEF_EYE_VERTICAL_MM = 0;
    public static final boolean DEF_SWAP_EYES = false;
    public static final int DEF_SCREEN_CONVERGENCE_PCT = 0;
    public static final int MIN_IPD_MM = 50;
    public static final int MAX_IPD_MM = 80;
    public static final int MIN_SCREEN_DISTANCE_CM = 200;
    public static final int MAX_SCREEN_DISTANCE_CM = 450;
    public static final int MIN_SCREEN_SIZE_PCT = 80;
    public static final int MAX_SCREEN_SIZE_PCT = 125;
    public static final int MIN_SCREEN_OFFSET_CM = -40;
    public static final int MAX_SCREEN_OFFSET_CM = 40;
    public static final int MIN_EYE_VERTICAL_MM = -15;
    public static final int MAX_EYE_VERTICAL_MM = 15;
    public static final int MIN_SCREEN_CONVERGENCE_PCT = -15;
    public static final int MAX_SCREEN_CONVERGENCE_PCT = 15;
    public static final int DEF_WINDOW_SCALE_PCT = 100;
    public static final int MIN_WINDOW_SCALE_PCT = 60;
    public static final int MAX_WINDOW_SCALE_PCT = 160;
    public static final int DEF_ENV_MAP = 0;
    public static final int DEF_BACKGROUND_DIM_PCT = 0;
    public static final int MIN_BACKGROUND_DIM_PCT = 0;
    public static final int MAX_BACKGROUND_DIM_PCT = 100;

    private final SharedPreferences prefs;

    public Settings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // The ultra-wide camera mode required dropping ARCore, so it was
        // removed. Restore 6DoF if that experimental mode had turned ARCore off.
        if (prefs.contains(LEGACY_KEY_ULTRA_WIDE_CAMERA)) {
            android.content.SharedPreferences.Editor editor = prefs.edit()
                    .remove(LEGACY_KEY_ULTRA_WIDE_CAMERA)
                    .putBoolean(KEY_ARCORE, true);
            editor.apply();
        }
    }

    public int getIpdMm() {
        return prefs.getInt(KEY_IPD, DEF_IPD_MM);
    }

    public void setIpdMm(int value) {
        prefs.edit().putInt(KEY_IPD, value).apply();
    }

    public int getLensPercent() {
        return prefs.getInt(KEY_LENS, DEF_LENS_PCT);
    }

    public void setLensPercent(int value) {
        prefs.edit().putInt(KEY_LENS, value).apply();
    }

    public int getScalePercent() {
        return prefs.getInt(KEY_SCALE, DEF_SCALE_PCT);
    }

    public void setScalePercent(int value) {
        prefs.edit().putInt(KEY_SCALE, value).apply();
    }

    /** -1 means automatic, otherwise 0, 90, 180 or 270 degrees. */
    public int getCameraRotation() {
        return prefs.getInt(KEY_ROTATION, DEF_CAMERA_ROTATION);
    }

    public void setCameraRotation(int value) {
        prefs.edit().putInt(KEY_ROTATION, value).apply();
    }

    public boolean isHandTracking() {
        return prefs.getBoolean(KEY_HANDS, DEF_HANDS);
    }

    public void setHandTracking(boolean value) {
        prefs.edit().putBoolean(KEY_HANDS, value).apply();
    }

    public boolean isUseArCore() {
        return prefs.getBoolean(KEY_ARCORE, DEF_ARCORE);
    }

    public void setUseArCore(boolean value) {
        prefs.edit().putBoolean(KEY_ARCORE, value).apply();
    }

    public boolean isVrEnvironment() {
        return prefs.getBoolean(KEY_ENV_VR, DEF_ENV_VR);
    }

    public void setVrEnvironment(boolean value) {
        prefs.edit().putBoolean(KEY_ENV_VR, value).apply();
    }

    public boolean isMonoView() {
        return prefs.getBoolean(KEY_MONO, DEF_MONO);
    }

    public void setMonoView(boolean value) {
        prefs.edit().putBoolean(KEY_MONO, value).apply();
    }

    public int getScreenDistanceCm() {
        return prefs.getInt(KEY_SCREEN_DISTANCE, DEF_SCREEN_DISTANCE_CM);
    }

    public void setScreenDistanceCm(int value) {
        prefs.edit().putInt(KEY_SCREEN_DISTANCE, value).apply();
    }

    public int getScreenSizePercent() {
        return prefs.getInt(KEY_SCREEN_SIZE, DEF_SCREEN_SIZE_PCT);
    }

    public void setScreenSizePercent(int value) {
        prefs.edit().putInt(KEY_SCREEN_SIZE, value).apply();
    }

    public int getScreenOffsetXCm() {
        return prefs.getInt(KEY_SCREEN_OFFSET_X, DEF_SCREEN_OFFSET_X_CM);
    }

    public void setScreenOffsetXCm(int value) {
        prefs.edit().putInt(KEY_SCREEN_OFFSET_X, value).apply();
    }

    public int getScreenOffsetYCm() {
        return prefs.getInt(KEY_SCREEN_OFFSET_Y, DEF_SCREEN_OFFSET_Y_CM);
    }

    public void setScreenOffsetYCm(int value) {
        prefs.edit().putInt(KEY_SCREEN_OFFSET_Y, value).apply();
    }

    public int getEyeVerticalMm() {
        return prefs.getInt(KEY_EYE_VERTICAL, DEF_EYE_VERTICAL_MM);
    }

    public void setEyeVerticalMm(int value) {
        prefs.edit().putInt(KEY_EYE_VERTICAL, value).apply();
    }

    public boolean isSwapEyes() {
        return prefs.getBoolean(KEY_SWAP_EYES, DEF_SWAP_EYES);
    }

    public void setSwapEyes(boolean value) {
        prefs.edit().putBoolean(KEY_SWAP_EYES, value).apply();
    }

    /** Positive value pulls the two eye images toward the centre. */
    public int getScreenConvergencePercent() {
        return prefs.getInt(KEY_SCREEN_CONVERGENCE, DEF_SCREEN_CONVERGENCE_PCT);
    }

    public void setScreenConvergencePercent(int value) {
        prefs.edit().putInt(KEY_SCREEN_CONVERGENCE, value).apply();
    }

    public int getWindowScalePercent() {
        return prefs.getInt(KEY_WINDOW_SCALE, DEF_WINDOW_SCALE_PCT);
    }

    public void setWindowScalePercent(int value) {
        prefs.edit().putInt(KEY_WINDOW_SCALE, value).apply();
    }

    public int getEnvironmentMap() {
        return prefs.getInt(KEY_ENV_MAP, DEF_ENV_MAP);
    }

    public void setEnvironmentMap(int value) {
        prefs.edit().putInt(KEY_ENV_MAP, value).apply();
    }

    public int getBackgroundDimPercent() {
        return prefs.getInt(KEY_BACKGROUND_DIM, DEF_BACKGROUND_DIM_PCT);
    }

    public void setBackgroundDimPercent(int value) {
        prefs.edit().putInt(KEY_BACKGROUND_DIM, value).apply();
    }

    /** The first-run hint is over once the user has pressed something. */
    public boolean isHintDone() {
        return prefs.getBoolean(KEY_HINT_DONE, false);
    }

    public void setHintDone(boolean value) {
        if (isHintDone() != value) {
            prefs.edit().putBoolean(KEY_HINT_DONE, value).apply();
        }
    }

    public void reset() {
        prefs.edit().clear().putBoolean(KEY_HINT_DONE, isHintDone()).apply();
    }
}

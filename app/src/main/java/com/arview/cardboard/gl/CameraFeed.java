package com.arview.cardboard.gl;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;

import com.arview.cardboard.OrientationHelper;
import com.arview.cardboard.R;
import com.arview.cardboard.camera.CameraController;
import com.arview.cardboard.tracking.FrameClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/** The Camera2 picture: used when ARCore is off or not available. */
final class CameraFeed implements CameraController.Listener {
    interface RotationListener {
        void onCameraRotation(int degrees);
    }

    private static final String TAG = "ARViewCamera";
    private static final long CAMERA_AGE_NS = 45_000_000L;

    private static final String VS =
            "attribute vec2 aPosition;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "  vUv = aPosition * 0.5 + 0.5;\n"
                    + "}\n";

    private static final String FS =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "uniform samplerExternalOES uTexture;\n"
                    + "uniform mat4 uTexMatrix;\n"
                    + "uniform vec2 uCropScale;\n"
                    + "uniform int uRotation;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vec2 uv = (vUv - 0.5) * uCropScale + 0.5;\n"
                    + "  if (uRotation == 1) uv = vec2(1.0 - uv.y, uv.x);\n"
                    + "  else if (uRotation == 2) uv = vec2(1.0 - uv.x, 1.0 - uv.y);\n"
                    + "  else if (uRotation == 3) uv = vec2(uv.y, 1.0 - uv.x);\n"
                    + "  gl_FragColor = texture2D(uTexture,\n"
                    + "      (uTexMatrix * vec4(uv, 0.0, 1.0)).xy);\n"
                    + "}\n";

    private final Context context;
    private final RotationListener rotationListener;
    private CameraController controller;

    private volatile CameraController.CameraInfo info;
    private volatile String error;
    private volatile boolean frameReady;
    private volatile int rotationSetting = -1;
    private volatile int displayRotation;
    private volatile int rotation;

    private int program;
    private int textureLoc;
    private int matrixLoc;
    private int cropLoc;
    private int rotationLoc;
    private FloatBuffer quad;
    private int textureId;
    private SurfaceTexture surfaceTexture;
    private boolean active;
    private final AtomicBoolean frameAvailable = new AtomicBoolean(false);
    private final float[] textureMatrix = new float[16];
    private long frameNs;

    /** Results of {@link #project}: what part of the picture is on screen. */
    float cropX = 1f;
    float cropY = 1f;
    float fovY = 60f;

    CameraFeed(Context context, RotationListener rotationListener) {
        this.context = context;
        this.rotationListener = rotationListener;
        Matrix.setIdentityM(textureMatrix, 0);
    }

    void setController(CameraController controller) {
        this.controller = controller;
    }

    void init() {
        textureId = 0;
        surfaceTexture = null;
        active = false;
        frameReady = false;
        frameAvailable.set(false);
        program = GlUtil.createProgram(VS, FS, new String[]{"aPosition"}, new int[]{0});
        textureLoc = GlUtil.uniform(program, "uTexture");
        matrixLoc = GlUtil.uniform(program, "uTexMatrix");
        cropLoc = GlUtil.uniform(program, "uCropScale");
        rotationLoc = GlUtil.uniform(program, "uRotation");
        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f});
        quad.position(0);
    }

    void start() {
        if (active || controller == null || program == 0) {
            return;
        }
        try {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            textureId = ids[0];
            int target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            GLES20.glBindTexture(target, textureId);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glBindTexture(target, 0);
            surfaceTexture = new SurfaceTexture(textureId);
            surfaceTexture.setOnFrameAvailableListener(texture -> frameAvailable.set(true));
            frameAvailable.set(false);
            frameReady = false;
            error = null;
            active = true;
            controller.start(surfaceTexture);
        } catch (Throwable t) {
            active = false;
            error = context.getString(R.string.camera_error_open);
            Log.e(TAG, "Failed to create the camera surface", t);
        }
    }

    void stop() {
        if (controller != null) {
            controller.close();
        }
        if (surfaceTexture != null) {
            try {
                surfaceTexture.setOnFrameAvailableListener(null);
                surfaceTexture.release();
            } catch (Throwable t) {
                Log.w(TAG, "SurfaceTexture release failed", t);
            }
            surfaceTexture = null;
        }
        if (textureId != 0) {
            GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
            textureId = 0;
        }
        active = false;
        frameReady = false;
        frameAvailable.set(false);
    }

    // Camera thread.

    @Override
    public void onCameraStarted(CameraController.CameraInfo newInfo) {
        info = newInfo;
        error = null;
        frameReady = false;
        updateRotation();
    }

    @Override
    public void onCameraError(String message) {
        error = message;
        frameReady = false;
        Log.w(TAG, "Camera error: " + message);
    }

    void setRotationSetting(int degreesOrAuto) {
        rotationSetting = degreesOrAuto;
        updateRotation();
    }

    void setDisplayRotation(int degrees) {
        displayRotation = OrientationHelper.normalizeDegrees(degrees);
        updateRotation();
    }

    private synchronized void updateRotation() {
        CameraController.CameraInfo current = info;
        if (current == null) {
            return;
        }
        rotation = OrientationHelper.normalizeDegrees(rotationSetting < 0
                ? OrientationHelper.autoCameraRotation(current.sensorOrientation,
                displayRotation)
                : rotationSetting);
        rotationListener.onCameraRotation(rotation);
    }

    // GL thread.

    void updateFrame() {
        if (!active || surfaceTexture == null || error != null
                || !frameAvailable.getAndSet(false)) {
            return;
        }
        try {
            surfaceTexture.updateTexImage();
            surfaceTexture.getTransformMatrix(textureMatrix);
            frameNs = FrameClock.toElapsed(surfaceTexture.getTimestamp(),
                    SystemClock.elapsedRealtimeNanos(), System.nanoTime(), CAMERA_AGE_NS);
            frameReady = true;
        } catch (Throwable t) {
            Log.w(TAG, "updateTexImage failed", t);
        }
    }

    boolean isReady() {
        return active && frameReady && info != null && error == null;
    }

    String error() {
        return error;
    }

    boolean hasHandStream() {
        CameraController.CameraInfo current = info;
        return current != null && current.handStreamEnabled;
    }

    /** Capture time of the picture on screen, SystemClock.elapsedRealtimeNanos(). */
    long frameNs() {
        return frameNs;
    }

    private boolean swapped() {
        return rotation == 90 || rotation == 270;
    }

    float displayAspect() {
        CameraController.CameraInfo current = info;
        if (current == null || current.previewHeight <= 0) {
            return 0f;
        }
        float raw = current.previewWidth / (float) current.previewHeight;
        return swapped() ? 1f / raw : raw;
    }

    /**
     * Matches the virtual camera to the real one. When the viewport is wider or
     * taller than the picture, the picture is cropped rather than stretched.
     */
    void project(float viewportAspect) {
        CameraController.CameraInfo current = info;
        cropX = 1f;
        cropY = 1f;
        fovY = 60f;
        if (current == null || current.previewHeight <= 0) {
            return;
        }
        float raw = current.previewWidth / (float) current.previewHeight;
        double tanLong = Math.tan(Math.toRadians(current.sensorFovHDeg * 0.5));
        double tanShort = tanLong / raw;
        double tanX = swapped() ? tanShort : tanLong;
        double tanY = swapped() ? tanLong : tanShort;
        float aspect = displayAspect();
        if (viewportAspect < aspect) {
            cropX = viewportAspect / aspect;
        } else {
            cropY = aspect / viewportAspect;
            tanY = tanX / viewportAspect;
        }
        fovY = (float) Math.toDegrees(2.0 * Math.atan(tanY));
    }

    void draw() {
        CameraController.CameraInfo current = info;
        if (current == null || textureId == 0) {
            return;
        }
        // Most devices let SurfaceTexture handle the sensor quarter-turn. If a
        // vendor camera does not, turn the picture here.
        int handled = textureHandlesSensorTurn(textureMatrix, current.sensorOrientation)
                ? current.sensorOrientation : 0;
        int quarter = OrientationHelper.normalizeDegrees(rotation - handled) / 90 % 4;
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(program);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glDisableVertexAttribArray(1);
        quad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
        GLES20.glUniform1i(textureLoc, 0);
        GLES20.glUniformMatrix4fv(matrixLoc, 1, false, textureMatrix, 0);
        GLES20.glUniform2f(cropLoc, cropX, cropY);
        GLES20.glUniform1i(rotationLoc, quarter);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
    }

    /** A quarter turn shows up as off-diagonal entries of the texture matrix. */
    private static boolean textureHandlesSensorTurn(float[] matrix, int sensorOrientation) {
        int s = OrientationHelper.normalizeDegrees(sensorOrientation);
        return (s != 90 && s != 270) || Math.abs(matrix[1]) + Math.abs(matrix[4]) > 1e-3f;
    }
}

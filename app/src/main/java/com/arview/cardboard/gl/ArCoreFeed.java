package com.arview.cardboard.gl;

import android.content.Context;
import android.media.Image;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;

import com.arview.cardboard.OrientationHelper;
import com.arview.cardboard.R;
import com.arview.cardboard.hands.HandTracker;
import com.arview.cardboard.tracking.FrameClock;
import com.google.ar.core.Anchor;
import com.google.ar.core.Camera;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingFailureReason;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** ARCore: camera picture, 6DoF head pose and camera frames for the hands. */
final class ArCoreFeed {
    private static final String TAG = "ARViewArCore";
    private static final long SETTLE_NS = 1_000_000_000L;
    private static final long CAMERA_AGE_NS = 45_000_000L;
    private static final float BASE_TAU_S = 0.35f;
    private static final float BASE_SNAP_M = 0.5f;
    private static final float[] QUAD_NDC = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};

    private static final String VS =
            "attribute vec2 aPosition;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String FS =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "uniform samplerExternalOES uTexture;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uTexture, vUv);\n"
                    + "}\n";

    private final Context context;
    private final Session session;
    private final HandTracker handTracker;

    private volatile boolean sessionActive;
    private volatile boolean needsStart;
    private volatile boolean geometryDirty = true;
    private volatile int displayRotation;

    private int program;
    private int textureLoc;
    private int textureId;
    private boolean textureSet;
    private boolean uvsValid;
    private final float[] uvs = new float[8];
    private FloatBuffer quad;
    private int shownWidth = -1;
    private int shownHeight = -1;
    private int handRotation = -1;

    private Frame frame;
    private long frameNs;
    private long lastTimestamp;
    private boolean pictureReady;
    private boolean tracking;
    private String status;
    private float cameraAspect = 4f / 3f;

    private Anchor anchor;
    private boolean basePoseSet;
    private boolean baseJustSet;
    private long settleStartNs;
    private final float[] raw = new float[16];
    private final float[] aligned = new float[16];
    private final float[] base = new float[16];
    private final float[] view = new float[16];
    /** Workspace to camera, at the moment of the current picture. */
    final float[] headView = new float[16];
    final float[] projection = new float[16];

    ArCoreFeed(Context context, Session session, HandTracker handTracker) {
        this.context = context;
        this.session = session;
        this.handTracker = handTracker;
        Matrix.setIdentityM(headView, 0);
        Matrix.setIdentityM(projection, 0);
    }

    void setSessionActive(boolean active) {
        if (active) {
            needsStart = true;
        }
        sessionActive = active;
    }

    void setDisplayRotation(int degrees) {
        displayRotation = degrees;
        geometryDirty = true;
    }

    void init() {
        textureId = 0;
        textureSet = false;
        uvsValid = false;
        frame = null;
        handRotation = -1;
        shownWidth = -1;
        settleStartNs = 0L;
        geometryDirty = true;
        program = GlUtil.createProgram(VS, FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});
        textureLoc = GlUtil.uniform(program, "uTexture");
        quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    void pause() {
        frame = null;
    }

    boolean pictureReady() {
        return pictureReady;
    }

    boolean isTracking() {
        return tracking;
    }

    String status() {
        return status;
    }

    float cameraAspect() {
        return cameraAspect;
    }

    long frameNs() {
        return frameNs;
    }

    /** True once after the origin of the workspace has moved. */
    boolean consumeBaseChange() {
        boolean changed = baseJustSet;
        baseJustSet = false;
        return changed;
    }

    /** Returns true when a picture and a pose for the workspace exist. */
    boolean update(int width, int height, float dt, boolean recenter) {
        pictureReady = false;
        if (!sessionActive) {
            status = context.getString(R.string.arcore_status_initializing);
            return false;
        }
        if (needsStart) {
            // The texture and geometry must be registered again after a pause,
            // even if the EGL context survived.
            needsStart = false;
            textureSet = false;
            geometryDirty = true;
            handRotation = -1;
        }
        try {
            boolean ready = updateSession(width, height, dt, recenter);
            restoreGlState();
            return ready;
        } catch (Throwable t) {
            restoreGlState();
            frame = null;
            tracking = false;
            status = context.getString(R.string.arcore_status_error);
            Log.w(TAG, "ARCore update failed", t);
            return false;
        }
    }

    private boolean updateSession(int width, int height, float dt, boolean recenter)
            throws Exception {
        if (textureId == 0) {
            createTexture();
        }
        if (!textureSet) {
            session.setCameraTextureNames(new int[]{textureId});
            textureSet = true;
        }
        if (geometryDirty || shownWidth != width || shownHeight != height) {
            geometryDirty = false;
            session.setDisplayGeometry(displayRotation / 90 & 3, width, height);
            shownWidth = width;
            shownHeight = height;
            uvsValid = false;
            handRotation = -1;
        }

        frame = session.update();
        if (frame.getTimestamp() == 0) {
            status = context.getString(R.string.arcore_status_initializing);
            return false;
        }
        boolean newPicture = frame.getTimestamp() != lastTimestamp;
        if (newPicture) {
            lastTimestamp = frame.getTimestamp();
            frameNs = FrameClock.toElapsed(lastTimestamp, SystemClock.elapsedRealtimeNanos(),
                    System.nanoTime(), CAMERA_AGE_NS);
        }
        if (!uvsValid || frame.hasDisplayGeometryChanged()) {
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                    QUAD_NDC, Coordinates2d.TEXTURE_NORMALIZED, uvs);
            uvsValid = true;
        }
        pictureReady = true;

        Camera camera = frame.getCamera();
        updateAspect(camera);
        tracking = camera.getTrackingState() == TrackingState.TRACKING;
        if (tracking) {
            if (!updateBase(camera, dt, recenter)) {
                return false;
            }
            camera.getViewMatrix(view, 0);
            Matrix.multiplyMM(headView, 0, view, 0, base, 0);
            camera.getProjectionMatrix(projection, 0, 0.08f, 100f);
            status = null;
        } else {
            settleStartNs = 0L;
            status = lostMessage(camera);
        }
        if (newPicture) {
            // Hands do not need the world map, so they survive a tracking loss.
            submitHands(camera);
        }
        return basePoseSet;
    }

    private boolean updateBase(Camera camera, float dt, boolean recenter) {
        if (!basePoseSet) {
            long now = System.nanoTime();
            if (settleStartNs == 0L) {
                settleStartNs = now;
            }
            if (now - settleStartNs < SETTLE_NS) {
                status = context.getString(R.string.arcore_status_calibrating);
                return false;
            }
        }
        if (!basePoseSet || recenter) {
            // The display-oriented pose matches Camera.getViewMatrix().
            Pose pose = camera.getDisplayOrientedPose();
            try {
                Anchor fresh = session.createAnchor(pose);
                if (anchor != null) {
                    anchor.detach();
                }
                anchor = fresh;
            } catch (Throwable t) {
                Log.w(TAG, "Could not create the base anchor", t);
            }
            pose.toMatrix(raw, 0);
            OrientationHelper.gravityAlignedYaw(raw, 0f, 1f, 0f, base);
            basePoseSet = true;
            baseJustSet = true;
        } else if (anchor != null && anchor.getTrackingState() == TrackingState.TRACKING) {
            anchor.getPose().toMatrix(raw, 0);
            OrientationHelper.gravityAlignedYaw(raw, 0f, 1f, 0f, aligned);
            followAnchor(dt);
        }
        return true;
    }

    /** ARCore corrects its map in steps; blend them in instead of jumping. */
    private void followAnchor(float dt) {
        float dx = aligned[12] - base[12];
        float dy = aligned[13] - base[13];
        float dz = aligned[14] - base[14];
        double yaw = Math.atan2(base[8], base[10]);
        double turn = Math.atan2(aligned[8], aligned[10]) - yaw;
        turn = Math.atan2(Math.sin(turn), Math.cos(turn));
        if (dx * dx + dy * dy + dz * dz > BASE_SNAP_M * BASE_SNAP_M
                || Math.abs(turn) > 0.35) {
            System.arraycopy(aligned, 0, base, 0, 16);
            return;
        }
        float k = 1f - (float) Math.exp(-dt / BASE_TAU_S);
        float x = base[12] + dx * k;
        float y = base[13] + dy * k;
        float z = base[14] + dz * k;
        Matrix.setRotateM(base, 0, (float) Math.toDegrees(yaw + turn * k), 0f, 1f, 0f);
        base[12] = x;
        base[13] = y;
        base[14] = z;
    }

    private void submitHands(Camera camera) {
        if (handTracker == null || !handTracker.wantsFrame()) {
            return;
        }
        if (handRotation < 0) {
            handRotation = imageRotation(camera);
            if (handRotation < 0) {
                return;
            }
            handTracker.setCameraRotation(handRotation);
        }
        try {
            Image image = frame.acquireCameraImage();
            handTracker.submit(image);
        } catch (NotYetAvailableException e) {
            // Normal while the camera warms up.
        } catch (Throwable t) {
            Log.w(TAG, "Could not take a camera image for the hands", t);
        }
    }

    /** Maps raw image pixels to normalised device coordinates of the picture. */
    boolean imageToNdc(float[] rawPixels, float[] out) {
        if (frame == null) {
            return false;
        }
        try {
            frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, rawPixels,
                    Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, out);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private int imageRotation(Camera camera) {
        int[] size = camera.getImageIntrinsics().getImageDimensions();
        if (size[0] <= 0 || size[1] <= 0) {
            return -1;
        }
        float cx = size[0] * 0.5f;
        float cy = size[1] * 0.5f;
        float[] src = {cx, cy, cx, cy - Math.min(size[0], size[1]) * 0.25f};
        float[] dst = new float[4];
        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, src,
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, dst);
        double angle = Math.toDegrees(Math.atan2(dst[2] - dst[0], dst[3] - dst[1]));
        return OrientationHelper.normalizeDegrees((int) Math.round(-angle / 90.0) * 90);
    }

    private void updateAspect(Camera camera) {
        int[] size = camera.getTextureIntrinsics().getImageDimensions();
        if (size[0] <= 0 || size[1] <= 0) {
            return;
        }
        float aspect = Math.max(size[0], size[1]) / (float) Math.min(size[0], size[1]);
        if (Math.abs(aspect - cameraAspect) > 0.01f) {
            cameraAspect = aspect;
            geometryDirty = true;
        }
    }

    private String lostMessage(Camera camera) {
        TrackingFailureReason reason = camera.getTrackingFailureReason();
        if (reason == TrackingFailureReason.INSUFFICIENT_LIGHT) {
            return context.getString(R.string.arcore_status_low_light);
        }
        if (reason == TrackingFailureReason.EXCESSIVE_MOTION) {
            return context.getString(R.string.arcore_status_fast_motion);
        }
        if (reason == TrackingFailureReason.INSUFFICIENT_FEATURES) {
            return context.getString(R.string.arcore_status_no_features);
        }
        return context.getString(R.string.arcore_status_searching);
    }

    private void createTexture() {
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
        textureSet = false;
    }

    /** ARCore shares our context; undo what it may have left bound. */
    private static void restoreGlState() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES30.glBindVertexArray(0);
        GLES20.glColorMask(true, true, true, true);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
    }

    void draw() {
        if (!pictureReady) {
            return;
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        quad.position(0);
        for (int i = 0; i < 4; i++) {
            quad.put(QUAD_NDC[i * 2]).put(QUAD_NDC[i * 2 + 1]).put(uvs[i * 2])
                    .put(uvs[i * 2 + 1]);
        }
        GLES20.glUseProgram(program);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        quad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quad);
        quad.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
        GLES20.glUniform1i(textureLoc, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
    }
}

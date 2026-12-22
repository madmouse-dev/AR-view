package com.arview.cardboard.camera;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;

import com.arview.cardboard.R;
import com.arview.cardboard.hands.HandTracker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns the rear camera, the GL preview surface and the optional YUV stream used
 * by hand tracking. All Camera2 calls run on one private HandlerThread.
 *
 * The controller is designed to survive pause/resume: the camera can be closed
 * and reopened while the same controller instance and thread are kept alive.
 */
public final class CameraController {
    private static final String TAG = "ARViewCamera";

    public interface Listener {
        /** Called on the camera thread. */
        void onCameraStarted(CameraInfo info);

        /** Called on the camera thread. */
        void onCameraError(String message);
    }

    public static final class CameraInfo {
        public final String cameraId;
        public final int sensorOrientation;
        public final float sensorFovHDeg;
        public final int previewWidth;
        public final int previewHeight;
        public final int handWidth;
        public final int handHeight;
        public final boolean handStreamEnabled;

        CameraInfo(String cameraId, int sensorOrientation, float sensorFovHDeg,
                   int previewWidth, int previewHeight, int handWidth, int handHeight,
                   boolean handStreamEnabled) {
            this.cameraId = cameraId;
            this.sensorOrientation = sensorOrientation;
            this.sensorFovHDeg = sensorFovHDeg;
            this.previewWidth = previewWidth;
            this.previewHeight = previewHeight;
            this.handWidth = handWidth;
            this.handHeight = handHeight;
            this.handStreamEnabled = handStreamEnabled;
        }
    }

    private static final class Choice {
        String id;
        int sensorOrientation;
        float fovH;
        boolean logical;
        int previewWidth;
        int previewHeight;
        int handWidth;
        int handHeight;
        int afMode;
        Range<Integer> fpsRange;
        boolean opticalStabilization;
        Rect activeArray;
        float rank;
    }

    private final Context context;
    private final CameraManager cameraManager;
    private final Listener listener;
    private final HandTracker handTracker;
    private final boolean handsRequested;
    private final HandlerThread thread;
    private final Handler handler;
    private volatile boolean destroyed = false;

    // All fields below are only accessed on the camera HandlerThread.
    private int generation = 0;
    private int openAttempt = 0;
    private int sessionAttempt = 0;
    private List<Choice> choices = Collections.emptyList();
    private int choiceIndex = 0;
    private Choice currentChoice;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader imageReader;
    private Surface previewSurface;
    private SurfaceTexture previewTexture;
    private CaptureRequest.Builder requestBuilder;

    public CameraController(Context context, Listener listener, HandTracker handTracker,
                            boolean handsRequested) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.handTracker = handTracker;
        this.handsRequested = handsRequested && handTracker != null;
        this.cameraManager = (CameraManager) this.context.getSystemService(Context.CAMERA_SERVICE);
        this.thread = new HandlerThread("ar-camera");
        this.thread.start();
        this.handler = new Handler(thread.getLooper());
    }

    /**
     * Starts (or restarts) the camera. May be called from any thread. The
     * caller keeps ownership of the SurfaceTexture and must not release it
     * before {@link #close()} returns.
     */
    public void start(SurfaceTexture surfaceTexture) {
        if (destroyed || surfaceTexture == null) {
            return;
        }
        handler.post(() -> startOnThread(surfaceTexture));
    }

    private void startOnThread(SurfaceTexture surfaceTexture) {
        if (destroyed) {
            return;
        }
        generation++;
        final int gen = generation;
        closeCurrent();
        previewTexture = surfaceTexture;
        try {
            choices = enumerateCandidates();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to enumerate cameras", t);
            listener.onCameraError(context.getString(R.string.camera_error_open));
            return;
        }
        if (choices.isEmpty()) {
            listener.onCameraError(context.getString(R.string.camera_error_none));
            return;
        }
        openChoice(gen, 0, 0);
    }

    /**
     * Closes the camera and waits until the camera thread has released its
     * surfaces. The SurfaceTexture itself stays alive for the caller.
     */
    public void close() {
        if (destroyed) {
            return;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        boolean posted = handler.post(() -> {
            generation++;
            closeCurrent();
            previewTexture = null;
            latch.countDown();
        });
        awaitLatch(latch, posted, 2000L);
    }

    public void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        final CountDownLatch latch = new CountDownLatch(1);
        boolean posted = handler.post(() -> {
            generation++;
            closeCurrent();
            previewTexture = null;
            latch.countDown();
        });
        awaitLatch(latch, posted, 1500L);
        thread.quitSafely();
    }

    private static void awaitLatch(CountDownLatch latch, boolean posted, long timeoutMs) {
        if (!posted) {
            return;
        }
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void openChoice(int gen, int index, int retries) {
        if (destroyed || gen != generation) {
            return;
        }
        closeCurrent();
        if (index >= choices.size()) {
            listener.onCameraError(context.getString(R.string.camera_error_open));
            return;
        }
        choiceIndex = index;
        currentChoice = choices.get(index);
        if (previewTexture == null) {
            listener.onCameraError(context.getString(R.string.camera_error_open));
            return;
        }

        try {
            previewTexture.setDefaultBufferSize(currentChoice.previewWidth, currentChoice.previewHeight);
            previewSurface = new Surface(previewTexture);
        } catch (Throwable t) {
            Log.w(TAG, "Could not create preview surface", t);
            openNextOrFail(gen, index, retries, false);
            return;
        }

        openAttempt++;
        final int attempt = openAttempt;
        try {
            cameraManager.openCamera(currentChoice.id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    if (destroyed || gen != generation || attempt != openAttempt) {
                        camera.close();
                        return;
                    }
                    device = camera;
                    createSession(gen, attempt, handsRequested);
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    if (destroyed || gen != generation || attempt != openAttempt) {
                        return;
                    }
                    Log.w(TAG, "Camera disconnected: " + currentChoice.id);
                    openChoice(gen, choiceIndex + 1, 0);
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    camera.close();
                    if (destroyed || gen != generation || attempt != openAttempt) {
                        return;
                    }
                    Log.w(TAG, "Camera error " + error + " on " + currentChoice.id);
                    boolean transientError =
                            error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE
                                    || error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE;
                    openNextOrFail(gen, choiceIndex, retries, transientError);
                }
            }, handler);
        } catch (CameraAccessException e) {
            Log.w(TAG, "openCamera failed for " + currentChoice.id, e);
            boolean transientError = e.getReason() == CameraAccessException.CAMERA_IN_USE
                    || e.getReason() == CameraAccessException.MAX_CAMERAS_IN_USE;
            openNextOrFail(gen, choiceIndex, retries, transientError);
        } catch (SecurityException | IllegalArgumentException e) {
            Log.w(TAG, "openCamera rejected for " + currentChoice.id, e);
            openNextOrFail(gen, choiceIndex, retries, false);
        }
    }

    private void openNextOrFail(int gen, int index, int retries, boolean transientError) {
        if (destroyed || gen != generation) {
            return;
        }
        if (transientError && retries < 2) {
            handler.postDelayed(() -> openChoice(gen, index, retries + 1), 180L);
        } else {
            openChoice(gen, index + 1, 0);
        }
    }

    private void createSession(int gen, int attempt, boolean requestHands) {
        if (destroyed || gen != generation || attempt != openAttempt || device == null) {
            return;
        }
        // A new session supersedes the old one. Late callbacks from the old
        // session fail the token checks below.
        if (session != null) {
            try {
                session.close();
            } catch (Throwable ignored) {
            }
            session = null;
        }
        if (imageReader != null) {
            try {
                imageReader.setOnImageAvailableListener(null, null);
                imageReader.close();
            } catch (Throwable ignored) {
            }
            imageReader = null;
        }
        final int sess = ++sessionAttempt;
        boolean useHands = requestHands
                && currentChoice.handWidth > 0
                && currentChoice.handHeight > 0;

        final List<Surface> surfaces = new ArrayList<>(2);
        surfaces.add(previewSurface);

        if (useHands) {
            try {
                final ImageReader reader = ImageReader.newInstance(
                        currentChoice.handWidth, currentChoice.handHeight,
                        ImageFormat.YUV_420_888, 3);
                reader.setOnImageAvailableListener(r -> {
                    if (destroyed || gen != generation || attempt != openAttempt
                            || sess != sessionAttempt) {
                        return;
                    }
                    Image image = null;
                    try {
                        image = r.acquireLatestImage();
                        if (image != null) {
                            if (handTracker != null) {
                                handTracker.submit(image);
                            } else {
                                image.close();
                            }
                        }
                    } catch (Throwable t) {
                        if (image != null && handTracker == null) {
                            image.close();
                        }
                    }
                }, handler);
                imageReader = reader;
                surfaces.add(reader.getSurface());
            } catch (Throwable t) {
                Log.w(TAG, "Hand stream is not available", t);
                useHands = false;
                if (imageReader != null) {
                    try {
                        imageReader.close();
                    } catch (Throwable ignored) {
                    }
                    imageReader = null;
                }
            }
        }

        final boolean finalUseHands = useHands;
        try {
            requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            requestBuilder.addTarget(previewSurface);
            if (finalUseHands) {
                requestBuilder.addTarget(imageReader.getSurface());
            }
            requestBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
            requestBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            if (currentChoice.activeArray != null) {
                // Keep the preview at the full sensor field of view instead of
                // letting a vendor default crop it.
                requestBuilder.set(CaptureRequest.SCALER_CROP_REGION,
                        currentChoice.activeArray);
            }
            // A steady 30 fps keeps the exposure short, which matters for hand
            // tracking. Stabilisation shifts the picture against the gyroscope
            // and would make the virtual windows wobble.
            if (currentChoice.fpsRange != null) {
                requestBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                        currentChoice.fpsRange);
            }
            requestBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
            if (currentChoice.opticalStabilization) {
                requestBuilder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
            }
            if (currentChoice.afMode != CaptureRequest.CONTROL_AF_MODE_OFF) {
                requestBuilder.set(CaptureRequest.CONTROL_AF_MODE, currentChoice.afMode);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not build preview request", t);
            if (finalUseHands) {
                createSession(gen, attempt, false);
            } else {
                openChoice(gen, choiceIndex + 1, 0);
            }
            return;
        }

        try {
            device.createCaptureSession(surfaces, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession configured) {
                    if (destroyed || gen != generation || attempt != openAttempt
                            || sess != sessionAttempt) {
                        try {
                            configured.close();
                        } catch (Throwable ignored) {
                        }
                        return;
                    }
                    session = configured;
                    try {
                        configured.setRepeatingRequest(requestBuilder.build(), null, handler);
                    } catch (Throwable t) {
                        Log.w(TAG, "setRepeatingRequest failed", t);
                        if (destroyed || gen != generation) {
                            return;
                        }
                        if (finalUseHands) {
                            createSession(gen, attempt, false);
                        } else {
                            openChoice(gen, choiceIndex + 1, 0);
                        }
                        return;
                    }
                    listener.onCameraStarted(buildInfo(finalUseHands));
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession failed) {
                    try {
                        failed.close();
                    } catch (Throwable ignored) {
                    }
                    if (destroyed || gen != generation || attempt != openAttempt
                            || sess != sessionAttempt) {
                        return;
                    }
                    Log.w(TAG, "Capture session configuration failed");
                    if (finalUseHands) {
                        createSession(gen, attempt, false);
                    } else {
                        openChoice(gen, choiceIndex + 1, 0);
                    }
                }
            }, handler);
        } catch (Throwable t) {
            Log.w(TAG, "createCaptureSession failed", t);
            if (finalUseHands) {
                createSession(gen, attempt, false);
            } else {
                openChoice(gen, choiceIndex + 1, 0);
            }
        }
    }

    private CameraInfo buildInfo(boolean hands) {
        return new CameraInfo(
                currentChoice.id,
                currentChoice.sensorOrientation,
                currentChoice.fovH,
                currentChoice.previewWidth,
                currentChoice.previewHeight,
                hands ? currentChoice.handWidth : 0,
                hands ? currentChoice.handHeight : 0,
                hands
        );
    }

    private void closeCurrent() {
        // Invalidate all pending open/session callbacks before tearing down.
        openAttempt++;
        sessionAttempt++;
        if (session != null) {
            try {
                session.close();
            } catch (Throwable ignored) {
            }
            session = null;
        }
        if (imageReader != null) {
            try {
                imageReader.setOnImageAvailableListener(null, null);
                imageReader.close();
            } catch (Throwable ignored) {
            }
            imageReader = null;
        }
        if (device != null) {
            try {
                device.close();
            } catch (Throwable ignored) {
            }
            device = null;
        }
        if (previewSurface != null) {
            try {
                previewSurface.release();
            } catch (Throwable ignored) {
            }
            previewSurface = null;
        }
        requestBuilder = null;
    }

    private List<Choice> enumerateCandidates() {
        List<Choice> result = new ArrayList<>();
        if (cameraManager == null) {
            return result;
        }
        String[] ids;
        try {
            ids = cameraManager.getCameraIdList();
        } catch (CameraAccessException e) {
            Log.w(TAG, "getCameraIdList failed", e);
            return result;
        }

        for (String id : ids) {
            try {
                CameraCharacteristics characteristics = cameraManager.getCameraCharacteristics(id);
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                    continue;
                }
                StreamConfigurationMap map = characteristics.get(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map == null) {
                    continue;
                }
                Size preview = choosePreviewSize(map.getOutputSizes(SurfaceTexture.class));
                if (preview == null) {
                    continue;
                }

                Choice choice = new Choice();
                choice.id = id;
                choice.previewWidth = preview.getWidth();
                choice.previewHeight = preview.getHeight();
                choice.sensorOrientation = intValue(
                        characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION), 90);
                choice.fovH = estimateHorizontalFov(characteristics);
                int[] capabilities = characteristics.get(
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
                choice.logical = contains(capabilities,
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA);
                choice.afMode = chooseAfMode(characteristics);
                choice.fpsRange = chooseFpsRange(characteristics.get(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES));
                choice.opticalStabilization = contains(characteristics.get(
                        CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
                Rect activeArray = characteristics.get(
                        CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                if (activeArray != null && preview.getHeight() > 0) {
                    float activeAspect = Math.max(activeArray.width(), activeArray.height())
                            / (float) Math.min(activeArray.width(), activeArray.height());
                    float previewAspect = Math.max(preview.getWidth(), preview.getHeight())
                            / (float) Math.min(preview.getWidth(), preview.getHeight());
                    if (Math.abs(activeAspect - previewAspect) <= 0.02f) {
                        choice.activeArray = activeArray;
                    }
                }

                if (handsRequested) {
                    Size hand = chooseHandSize(
                            map.getOutputSizes(ImageFormat.YUV_420_888), preview);
                    if (hand != null) {
                        choice.handWidth = hand.getWidth();
                        choice.handHeight = hand.getHeight();
                    }
                }

                Size pixelArray = characteristics.get(
                        CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
                long pixels = pixelArray == null ? 0L
                        : (long) pixelArray.getWidth() * pixelArray.getHeight();
                double resolutionScore = Math.log(pixels / 1_000_000.0 + 1.0) / Math.log(2.0) * 2.0;
                choice.rank = (float) resolutionScore
                        - Math.abs(choice.fovH - 70f) / 12f
                        - (choice.logical ? 0.5f : 0f);
                result.add(choice);
            } catch (Throwable t) {
                Log.w(TAG, "Skipping camera " + id, t);
            }
        }

        Collections.sort(result, new Comparator<Choice>() {
            @Override
            public int compare(Choice a, Choice b) {
                return Float.compare(b.rank, a.rank);
            }
        });
        return result;
    }

    private static int intValue(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    private static boolean contains(int[] values, int wanted) {
        if (values == null) {
            return false;
        }
        for (int value : values) {
            if (value == wanted) {
                return true;
            }
        }
        return false;
    }

    /** Prefers a range that tops out at 30 fps and dips as little as possible. */
    private static Range<Integer> chooseFpsRange(Range<Integer>[] ranges) {
        Range<Integer> best = null;
        int bestScore = Integer.MIN_VALUE;
        if (ranges != null) {
            for (Range<Integer> range : ranges) {
                int score = -4 * Math.abs(range.getUpper() - 30)
                        - Math.abs(range.getLower() - 24);
                if (score > bestScore) {
                    bestScore = score;
                    best = range;
                }
            }
        }
        return best;
    }

    private static int chooseAfMode(CameraCharacteristics characteristics) {
        int[] modes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (modes == null) {
            return CaptureRequest.CONTROL_AF_MODE_OFF;
        }
        int[] preferred = new int[]{
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureRequest.CONTROL_AF_MODE_AUTO
        };
        for (int wanted : preferred) {
            if (contains(modes, wanted)) {
                return wanted;
            }
        }
        return CaptureRequest.CONTROL_AF_MODE_OFF;
    }

    private static float estimateHorizontalFov(CameraCharacteristics characteristics) {
        try {
            SizeF physical = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            float[] focalLengths = characteristics.get(
                    CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (physical != null && focalLengths != null && focalLengths.length > 0
                    && focalLengths[0] > 0f) {
                double fov = Math.toDegrees(2.0 * Math.atan(
                        physical.getWidth() / (2.0 * focalLengths[0])));
                if (fov > 25.0 && fov < 150.0) {
                    return (float) fov;
                }
            }
        } catch (Throwable ignored) {
        }
        return 65f;
    }

    /**
     * Picks a 4:3 preview, preferring something near 1440x1080. A too large
     * preview wastes bandwidth in a phone-powered headset.
     */
    private static Size choosePreviewSize(Size[] sizes) {
        if (sizes == null || sizes.length == 0) {
            return null;
        }
        Size best = null;
        float bestScore = Float.MAX_VALUE;
        for (Size size : sizes) {
            int longSide = Math.max(size.getWidth(), size.getHeight());
            int shortSide = Math.min(size.getWidth(), size.getHeight());
            if (longSide > 1920 || shortSide < 480 || size.getWidth() < size.getHeight()) {
                continue;
            }
            float aspect = longSide / (float) shortSide;
            float aspectError = Math.abs(aspect - 4f / 3f);
            float sizeError = Math.abs(longSide - 1440f) / 1440f;
            float score = aspectError * 40f + sizeError - 0.02f * (longSide / 1920f);
            if (score < bestScore) {
                bestScore = score;
                best = size;
            }
        }
        if (best != null) {
            return best;
        }

        // Very unusual camera: relax the lower bound on the short side.
        for (Size size : sizes) {
            int longSide = Math.max(size.getWidth(), size.getHeight());
            int shortSide = Math.min(size.getWidth(), size.getHeight());
            if (longSide > 1920 || shortSide < 240 || size.getWidth() < size.getHeight()) {
                continue;
            }
            float aspect = longSide / (float) shortSide;
            float score = Math.abs(aspect - 4f / 3f) * 40f
                    + Math.abs(longSide - 1440f) / 1440f;
            if (score < bestScore) {
                bestScore = score;
                best = size;
            }
        }
        if (best != null) {
            return best;
        }

        // Last resort: the smallest landscape size up to 1920 px.
        for (Size size : sizes) {
            if (size.getWidth() >= size.getHeight()
                    && Math.max(size.getWidth(), size.getHeight()) <= 1920) {
                if (best == null || size.getWidth() * size.getHeight()
                        < best.getWidth() * best.getHeight()) {
                    best = size;
                }
            }
        }
        return best != null ? best : sizes[0];
    }

    private static Size chooseHandSize(Size[] sizes, Size preview) {
        if (sizes == null || sizes.length == 0) {
            return null;
        }
        final float previewAspect = preview.getWidth() / (float) preview.getHeight();
        Size best = null;
        double bestScore = Double.MAX_VALUE;
        for (Size size : sizes) {
            int longSide = Math.max(size.getWidth(), size.getHeight());
            int shortSide = Math.min(size.getWidth(), size.getHeight());
            if (longSide > 1280 || shortSide < 240 || size.getWidth() < size.getHeight()) {
                continue;
            }
            float aspect = longSide / (float) shortSide;
            float aspectError = Math.abs(aspect - previewAspect);
            if (aspectError > 0.02f) {
                continue;
            }
            double score = aspectError * 100.0
                    + Math.abs(longSide - 640.0) / 640.0
                    + (longSide > 640 ? 1.5 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = size;
            }
        }
        return best;
    }
}

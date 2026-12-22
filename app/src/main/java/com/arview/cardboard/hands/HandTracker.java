package com.arview.cardboard.hands;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.Image;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import com.arview.cardboard.camera.YuvBitmap;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runs MediaPipe Hand Landmarker on camera frames on a dedicated worker thread.
 *
 * Frames that arrive while the worker is busy (or too soon after the previous
 * frame) are dropped. The renderer pulls the newest immutable snapshot.
 */
public final class HandTracker {
    private static final String TAG = "ARViewHands";
    private static final long PROCESS_INTERVAL_MS = 35L;
    private static final int MAX_HANDS = 2;
    private static final int HAND_IMAGE_MAX_SIDE = 480;
    private static final long HAND_LOST_GRACE_MS = 240L;

    private static final float PINCH_ENTER_RATIO = 0.30f;
    private static final float PINCH_EXIT_RATIO = 0.42f;
    private static final float FIST_ENTER_RATIO = 1.55f;
    private static final float FIST_EXIT_RATIO = 1.70f;
    private static final float MENU_TOUCH_ENTER_RATIO = 0.55f;
    private static final float MENU_TOUCH_EXIT_RATIO = 0.72f;
    private static final float MENU_READY_RATIO = 0.82f;

    public static final class Hand {
        /** 21 landmarks * (x, y), normalised in the rotated camera image, y down. */
        public final float[] points;
        /** 21 landmarks * (x, y) in the raw CPU camera image, in pixels. */
        public final float[] rawPixels;
        public final boolean pinch;
        /** True when all four fingers are curled into a fist. */
        public final boolean fist;
        /**
         * True while thumb and little-finger tips touch and the hand is not a
         * clenched fist. Palm-side detection is deliberately not required:
         * it was unreliable across cameras and could block the gesture.
         */
        public final boolean menuGesture;
        /** Thumb and little finger are close, so the menu gesture is ready. */
        public final boolean menuGestureReady;

        Hand(float[] points, float[] rawPixels, boolean pinch, boolean fist,
             boolean menuGesture, boolean menuGestureReady) {
            this.points = points;
            this.rawPixels = rawPixels;
            this.pinch = pinch;
            this.fist = fist;
            this.menuGesture = menuGesture;
            this.menuGestureReady = menuGestureReady;
        }
    }

    public static final class Snapshot {
        public final long timestampMs;
        public final Hand[] hands;

        Snapshot(long timestampMs, Hand[] hands) {
            this.timestampMs = timestampMs;
            this.hands = hands;
        }
    }

    private final Context context;
    private final HandlerThread workerThread;
    private final Handler workerHandler;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final AtomicLong lastSubmittedMs = new AtomicLong(0L);
    private long lastDetectedHandMs = 0L;
    private long lastVideoTimestampMs = 0L;

    private final boolean[] previousPinch = new boolean[MAX_HANDS];
    private final boolean[] previousFist = new boolean[MAX_HANDS];
    private final boolean[] previousMenuGesture = new boolean[MAX_HANDS];
    private volatile Snapshot latest = new Snapshot(0L, new Hand[0]);
    private volatile boolean ready = false;
    private volatile boolean failed = false;
    private volatile boolean closed = false;
    private volatile int cameraRotation = 0;
    private HandLandmarker landmarker;

    public HandTracker(Context context) {
        this.context = context.getApplicationContext();
        workerThread = new HandlerThread("ar-hand-tracker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        workerHandler.post(this::initialize);
    }

    private void initialize() {
        try {
            BaseOptions baseOptions = BaseOptions.builder()
                    .setModelAssetPath("hand_landmarker.task")
                    .setDelegate(Delegate.CPU)
                    .build();
            HandLandmarker.HandLandmarkerOptions options =
                    HandLandmarker.HandLandmarkerOptions.builder()
                            .setBaseOptions(baseOptions)
                            .setRunningMode(RunningMode.VIDEO)
                            .setNumHands(MAX_HANDS)
                            .setMinHandDetectionConfidence(0.4f)
                            .setMinHandPresenceConfidence(0.4f)
                            .setMinTrackingConfidence(0.35f)
                            .build();
            landmarker = HandLandmarker.createFromOptions(context, options);
            ready = true;
            Log.i(TAG, "Hand landmarker ready");
        } catch (Throwable t) {
            failed = true;
            ready = false;
            Log.e(TAG, "Hand landmarker failed to initialize", t);
        }
    }

    /** Camera display rotation in degrees, applied before detection. */
    public void setCameraRotation(int degrees) {
        cameraRotation = ((degrees % 360) + 360) % 360;
    }

    public boolean isReady() {
        return ready && !failed && !closed;
    }

    public Snapshot getLatest() {
        return latest;
    }

    public boolean isBusy() {
        return busy.get();
    }

    /**
     * Called from the camera thread. The tracker always takes ownership of the
     * image and closes it.
     */
    public void submit(Image image) {
        if (image == null) {
            return;
        }
        if (!ready || failed || closed) {
            image.close();
            return;
        }
        long now = SystemClock.uptimeMillis();
        long last = lastSubmittedMs.get();
        if (now - last < PROCESS_INTERVAL_MS || !lastSubmittedMs.compareAndSet(last, now)) {
            image.close();
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            image.close();
            return;
        }
        boolean posted = workerHandler.post(() -> {
            try {
                process(image);
            } catch (Throwable t) {
                Log.w(TAG, "Hand frame failed", t);
            } finally {
                busy.set(false);
            }
        });
        if (!posted) {
            image.close();
            busy.set(false);
        }
    }

    private void process(Image image) {
        final int rawWidth;
        final int rawHeight;
        final int rotation;
        final Bitmap bitmap;
        try {
            rawWidth = image.getWidth();
            rawHeight = image.getHeight();
            rotation = cameraRotation;
            bitmap = (!closed && landmarker != null)
                    ? YuvBitmap.convert(image, rotation, HAND_IMAGE_MAX_SIDE)
                    : null;
        } finally {
            // The worker must give the camera image back immediately. ARCore's
            // CPU image pool is very small, and Camera2 readers need their
            // buffers recycled as well.
            try {
                image.close();
            } catch (Throwable ignored) {
            }
        }
        if (bitmap == null) {
            return;
        }

        final int width = bitmap.getWidth();
        final int height = bitmap.getHeight();
        MPImage mpImage = new BitmapImageBuilder(bitmap).build();
        HandLandmarkerResult result;
        try {
            long videoTimestampMs = SystemClock.uptimeMillis();
            if (videoTimestampMs <= lastVideoTimestampMs) {
                videoTimestampMs = lastVideoTimestampMs + 1L;
            }
            lastVideoTimestampMs = videoTimestampMs;
            result = landmarker.detectForVideo(mpImage, videoTimestampMs);
        } finally {
            bitmap.recycle();
        }

        final List<List<NormalizedLandmark>> detected = result == null ? null : result.landmarks();
        if (detected == null || detected.isEmpty()) {
            final long now = SystemClock.uptimeMillis();
            if (latest != null && latest.hands.length > 0
                    && lastDetectedHandMs > 0L
                    && now - lastDetectedHandMs <= HAND_LOST_GRACE_MS) {
                latest = new Snapshot(now, latest.hands);
                return;
            }
            for (int i = 0; i < previousPinch.length; i++) {
                previousPinch[i] = false;
            }
            for (int i = 0; i < previousFist.length; i++) {
                previousFist[i] = false;
            }
            for (int i = 0; i < previousMenuGesture.length; i++) {
                previousMenuGesture[i] = false;
            }
            lastDetectedHandMs = 0L;
            latest = new Snapshot(now, new Hand[0]);
            return;
        }

        final int count = Math.min(MAX_HANDS, detected.size());
        final Hand[] hands = new Hand[count];
        final boolean[] newPinch = new boolean[MAX_HANDS];
        final boolean[] newFist = new boolean[MAX_HANDS];
        final boolean[] newMenuGesture = new boolean[MAX_HANDS];

        for (int h = 0; h < count; h++) {
            final List<NormalizedLandmark> landmarks = detected.get(h);
            if (landmarks == null || landmarks.size() < 21) {
                continue;
            }
            final float[] points = new float[42];
            final float[] rawPixels = new float[42];
            final boolean swapped = rotation == 90 || rotation == 270;
            final float uprightWidth = swapped ? rawHeight : rawWidth;
            final float uprightHeight = swapped ? rawWidth : rawHeight;
            for (int i = 0; i < 21; i++) {
                NormalizedLandmark landmark = landmarks.get(i);
                points[i * 2] = landmark.x();
                points[i * 2 + 1] = landmark.y();

                float dx = landmark.x() * uprightWidth;
                float dy = landmark.y() * uprightHeight;
                float rawX;
                float rawY;
                switch (rotation) {
                    case 90:
                        rawX = dy;
                        rawY = rawHeight - 1 - dx;
                        break;
                    case 180:
                        rawX = rawWidth - 1 - dx;
                        rawY = rawHeight - 1 - dy;
                        break;
                    case 270:
                        rawX = rawWidth - 1 - dy;
                        rawY = dx;
                        break;
                    case 0:
                    default:
                        rawX = dx;
                        rawY = dy;
                        break;
                }
                rawPixels[i * 2] = rawX;
                rawPixels[i * 2 + 1] = rawY;
            }

            final float ratio = pinchRatio(points, width, height);
            final boolean wasPinching = previousPinch[h];
            final boolean pinching = wasPinching
                    ? ratio < PINCH_EXIT_RATIO
                    : ratio < PINCH_ENTER_RATIO;
            newPinch[h] = pinching;
            final float fistRatio = fistRatio(points, width, height);
            final boolean wasFist = previousFist[h];
            final boolean fist = wasFist
                    ? fistRatio < FIST_EXIT_RATIO
                    : fistRatio < FIST_ENTER_RATIO;
            newFist[h] = fist;
            final boolean wasMenuGesture = previousMenuGesture[h];
            final float touchRatio = thumbPinkyRatio(points, width, height);
            final boolean touching = wasMenuGesture
                    ? touchRatio < MENU_TOUCH_EXIT_RATIO
                    : touchRatio < MENU_TOUCH_ENTER_RATIO;
            // Palm-side detection proved fragile across cameras. The intent
            // gesture is distinctive enough by itself: thumb and little-finger
            // tips meet, while a clenched climbing fist must not trigger it.
            final boolean menuGesture = touching && !fist;
            final boolean menuGestureReady = !fist
                    && touchRatio < MENU_READY_RATIO;
            newMenuGesture[h] = menuGesture;
            hands[h] = new Hand(points, rawPixels, pinching, fist,
                    menuGesture, menuGestureReady);
        }

        for (int i = 0; i < previousPinch.length; i++) {
            previousPinch[i] = newPinch[i];
        }
        for (int i = 0; i < previousFist.length; i++) {
            previousFist[i] = newFist[i];
        }
        for (int i = 0; i < previousMenuGesture.length; i++) {
            previousMenuGesture[i] = newMenuGesture[i];
        }
        final long now = SystemClock.uptimeMillis();
        lastDetectedHandMs = now;
        latest = new Snapshot(now, hands);
    }

    /**
     * Thumb tip (4) to index tip (8), divided by palm length wrist (0) to
     * middle-finger MCP (9). The ratio is independent of how far the hand is
     * from the camera.
     */
    private static float pinchRatio(float[] p, int width, int height) {
        final float tipDx = (p[4 * 2] - p[8 * 2]) * width;
        final float tipDy = (p[4 * 2 + 1] - p[8 * 2 + 1]) * height;
        final float palmDx = (p[0] - p[9 * 2]) * width;
        final float palmDy = (p[1] - p[9 * 2 + 1]) * height;
        final float tipDistance = (float) Math.sqrt(tipDx * tipDx + tipDy * tipDy);
        final float palmLength = (float) Math.sqrt(palmDx * palmDx + palmDy * palmDy);
        return tipDistance / Math.max(palmLength, 1f);
    }

    /**
     * Fist detection: every fingertip must be pulled close to the wrist.
     * The largest fingertip-to-wrist distance is divided by the palm length,
     * so an extended finger (or a pinch with a straight middle/ring/pinky
     * finger) keeps the ratio well above the threshold.
     */
    private static float fistRatio(float[] p, int width, int height) {
        final float palmDx = (p[9 * 2] - p[0]) * width;
        final float palmDy = (p[9 * 2 + 1] - p[1]) * height;
        final float palmLength = (float) Math.sqrt(
                palmDx * palmDx + palmDy * palmDy);
        final float safePalm = Math.max(palmLength, 1f);
        final int[] tips = {8, 12, 16, 20};
        float largest = 0f;
        for (int tip : tips) {
            final float dx = (p[tip * 2] - p[0]) * width;
            final float dy = (p[tip * 2 + 1] - p[1]) * height;
            final float distance = (float) Math.sqrt(dx * dx + dy * dy);
            largest = Math.max(largest, distance / safePalm);
        }
        return largest;
    }

    private static float thumbPinkyRatio(float[] p, int width, int height) {
        final float tipDx = (p[4 * 2] - p[20 * 2]) * width;
        final float tipDy = (p[4 * 2 + 1] - p[20 * 2 + 1]) * height;
        final float palmDx = (p[9 * 2] - p[0]) * width;
        final float palmDy = (p[9 * 2 + 1] - p[1]) * height;
        final float tipDistance = (float) Math.sqrt(tipDx * tipDx + tipDy * tipDy);
        final float palmLength = (float) Math.sqrt(
                palmDx * palmDx + palmDy * palmDy);
        return tipDistance / Math.max(palmLength, 1f);
    }

    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        final CountDownLatch latch = new CountDownLatch(1);
        boolean posted = workerHandler.post(() -> {
            try {
                if (landmarker != null) {
                    landmarker.close();
                    landmarker = null;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Error while closing landmarker", t);
            } finally {
                ready = false;
                latch.countDown();
            }
        });
        if (posted) {
            try {
                latch.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        workerThread.quitSafely();
    }
}

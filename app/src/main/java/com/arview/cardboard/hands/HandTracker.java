package com.arview.cardboard.hands;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.Image;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import com.arview.cardboard.camera.YuvConverter;
import com.arview.cardboard.tracking.FrameClock;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.Landmark;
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

/**
 * Runs MediaPipe Hand Landmarker on camera frames on a dedicated worker thread.
 *
 * Frames that arrive while the worker is busy are dropped, so the detector
 * always works on the newest picture. The renderer pulls immutable snapshots
 * in which every physical hand keeps its own slot.
 */
public final class HandTracker {
    private static final String TAG = "ARViewHands";
    public static final int MAX_HANDS = HandSlots.COUNT;

    /**
     * Must stay well below the 33 ms camera period: a limit close to it makes
     * every other camera frame arrive "too early" and halves the rate.
     */
    private static final long MIN_INTERVAL_MS = 20L;
    /** With no hands around, look less often to save heat and battery. */
    private static final long IDLE_INTERVAL_MS = 90L;
    private static final long IDLE_AFTER_MS = 4000L;
    private static final int IMAGE_MAX_SIDE = 480;
    private static final long HOLD_MS = 180L;
    private static final long CAMERA_AGE_NS = 45_000_000L;

    public static final class Hand {
        /** 21 landmarks * (x, y), normalised in the rotated camera image, y down. */
        public final float[] points;
        /** 21 landmarks * (x, y) in the raw CPU camera image, in pixels. */
        public final float[] rawPixels;
        public final boolean pinch;
        /** 0 for an open hand, 1 for a closed pinch. */
        public final float pinchStrength;
        /** True when all four fingers are curled into a fist. */
        public final boolean fist;
        /** Thumb held to the little finger: 1 means the menu should toggle. */
        public final float menuProgress;
        /** Capture time of the picture, SystemClock.elapsedRealtimeNanos(). */
        public final long captureNs;
        /** Changes when the slot is taken over by another hand. */
        public final int trackId;

        Hand(float[] points, float[] rawPixels, HandGestures gestures,
             long captureNs, int trackId) {
            this.points = points;
            this.rawPixels = rawPixels;
            this.pinch = gestures.pinch;
            this.pinchStrength = gestures.pinchStrength;
            this.fist = gestures.fist;
            this.menuProgress = gestures.menuProgress;
            this.captureNs = captureNs;
            this.trackId = trackId;
        }
    }

    public static final class Snapshot {
        public final long timestampMs;
        /** Always {@link #MAX_HANDS} long; empty slots are null. */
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
    private volatile long lastSubmittedMs = 0L;
    private volatile long lastSeenMs = 0L;
    private volatile Snapshot latest = new Snapshot(0L, new Hand[MAX_HANDS]);
    private volatile boolean ready = false;
    private volatile boolean closed = false;
    private volatile int cameraRotation = 0;

    // Worker thread only.
    private HandLandmarker landmarker;
    private long lastVideoTimestampMs = 0L;
    private final YuvConverter converter = new YuvConverter();
    private final HandSlots slots = new HandSlots();
    private final HandGestures[] gestures = {new HandGestures(), new HandGestures()};
    private final int[] trackIds = new int[MAX_HANDS];
    private final long[] slotSeenMs = new long[MAX_HANDS];
    private int nextTrackId = 1;

    public HandTracker(Context context) {
        this.context = context.getApplicationContext();
        workerThread = new HandlerThread("ar-hand-tracker",
                android.os.Process.THREAD_PRIORITY_DISPLAY);
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        workerHandler.post(this::initialize);
    }

    private void initialize() {
        try {
            HandLandmarker.HandLandmarkerOptions options =
                    HandLandmarker.HandLandmarkerOptions.builder()
                            .setBaseOptions(BaseOptions.builder()
                                    .setModelAssetPath("hand_landmarker.task")
                                    .setDelegate(Delegate.CPU)
                                    .build())
                            .setRunningMode(RunningMode.VIDEO)
                            .setNumHands(MAX_HANDS)
                            .setMinHandDetectionConfidence(0.5f)
                            .setMinHandPresenceConfidence(0.5f)
                            .setMinTrackingConfidence(0.45f)
                            .build();
            landmarker = HandLandmarker.createFromOptions(context, options);
            ready = true;
            Log.i(TAG, "Hand landmarker ready");
        } catch (Throwable t) {
            Log.e(TAG, "Hand landmarker failed to initialize", t);
        }
    }

    /** Camera display rotation in degrees, applied before detection. */
    public void setCameraRotation(int degrees) {
        cameraRotation = ((degrees % 360) + 360) % 360;
    }

    public boolean isReady() {
        return ready && !closed;
    }

    public Snapshot getLatest() {
        return latest;
    }

    /** True when {@link #submit} would accept a frame right now. */
    public boolean wantsFrame() {
        if (!isReady() || busy.get()) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        long interval = now - lastSeenMs > IDLE_AFTER_MS ? IDLE_INTERVAL_MS : MIN_INTERVAL_MS;
        return now - lastSubmittedMs >= interval;
    }

    /**
     * Called from the camera or GL thread. The tracker always takes ownership
     * of the image and closes it.
     */
    public void submit(Image image) {
        if (image == null) {
            return;
        }
        if (!wantsFrame() || !busy.compareAndSet(false, true)) {
            image.close();
            return;
        }
        lastSubmittedMs = SystemClock.uptimeMillis();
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
        final long captureNs;
        final int rotation = cameraRotation;
        try {
            if (closed || landmarker == null) {
                return;
            }
            rawWidth = image.getWidth();
            rawHeight = image.getHeight();
            captureNs = FrameClock.toElapsed(image.getTimestamp(),
                    SystemClock.elapsedRealtimeNanos(), System.nanoTime(), CAMERA_AGE_NS);
            converter.load(image);
        } finally {
            // Give the buffer back immediately: ARCore's CPU image pool is tiny.
            image.close();
        }

        Bitmap bitmap = converter.toBitmap(rotation, IMAGE_MAX_SIDE);
        long videoMs = Math.max(SystemClock.uptimeMillis(), lastVideoTimestampMs + 1L);
        lastVideoTimestampMs = videoMs;
        HandLandmarkerResult result = landmarker.detectForVideo(
                new BitmapImageBuilder(bitmap).build(), videoMs);
        publish(result, rotation, rawWidth, rawHeight, captureNs);
    }

    private void publish(HandLandmarkerResult result, int rotation, int rawWidth,
                         int rawHeight, long captureNs) {
        final long now = SystemClock.uptimeMillis();
        final List<List<NormalizedLandmark>> detected = result.landmarks();
        final int count = Math.min(MAX_HANDS, detected.size());
        final boolean swapped = rotation == 90 || rotation == 270;
        final float width = swapped ? rawHeight : rawWidth;
        final float height = swapped ? rawWidth : rawHeight;

        final float[][] points = new float[count][42];
        final float[][] pixels = new float[count][42];
        final float[] centerX = new float[count];
        final float[] centerY = new float[count];
        final float[] palm = new float[count];
        final int[] side = new int[count];
        final float[] score = new float[count];
        for (int d = 0; d < count; d++) {
            List<NormalizedLandmark> landmarks = detected.get(d);
            for (int i = 0; i < 21; i++) {
                points[d][i * 2] = landmarks.get(i).x();
                points[d][i * 2 + 1] = landmarks.get(i).y();
                pixels[d][i * 2] = landmarks.get(i).x() * width;
                pixels[d][i * 2 + 1] = landmarks.get(i).y() * height;
            }
            centerX[d] = (pixels[d][0] + pixels[d][10] + pixels[d][34]) / 3f;
            centerY[d] = (pixels[d][1] + pixels[d][11] + pixels[d][35]) / 3f;
            palm[d] = (float) Math.max(1.0, Math.hypot(
                    pixels[d][18] - pixels[d][0], pixels[d][19] - pixels[d][1]));
            side[d] = -1;
            if (d < result.handedness().size() && !result.handedness().get(d).isEmpty()) {
                Category category = result.handedness().get(d).get(0);
                score[d] = category.score();
                if (category.score() > 0.8f) {
                    side[d] = "Left".equals(category.categoryName()) ? 0 : 1;
                }
            }
        }

        final boolean[] fresh = new boolean[MAX_HANDS];
        final int[] slotOf = slots.assign(count, centerX, centerY, palm, side, score,
                now, fresh);
        final Hand[] previous = latest.hands;
        final Hand[] hands = new Hand[MAX_HANDS];
        for (int d = 0; d < count; d++) {
            int slot = slotOf[d];
            if (slot < 0) {
                continue;
            }
            if (fresh[slot]) {
                gestures[slot].reset();
                trackIds[slot] = nextTrackId++;
            }
            gestures[slot].update(pixels[d], world(result, d), now);
            hands[slot] = new Hand(points[d],
                    toRaw(points[d], rotation, rawWidth, rawHeight),
                    gestures[slot], captureNs, trackIds[slot]);
            slotSeenMs[slot] = now;
            lastSeenMs = now;
        }
        // Bridge short dropouts, so a drag survives one or two missed frames.
        for (int s = 0; s < MAX_HANDS; s++) {
            if (hands[s] == null && previous[s] != null && now - slotSeenMs[s] <= HOLD_MS) {
                hands[s] = previous[s];
            }
        }
        latest = new Snapshot(now, hands);
    }

    private static float[] world(HandLandmarkerResult result, int hand) {
        if (hand >= result.worldLandmarks().size()) {
            return null;
        }
        List<Landmark> landmarks = result.worldLandmarks().get(hand);
        if (landmarks.size() < 21) {
            return null;
        }
        float[] out = new float[63];
        for (int i = 0; i < 21; i++) {
            out[i * 3] = landmarks.get(i).x();
            out[i * 3 + 1] = landmarks.get(i).y();
            out[i * 3 + 2] = landmarks.get(i).z();
        }
        return out;
    }

    private static float[] toRaw(float[] points, int rotation, int rawWidth, int rawHeight) {
        final boolean swapped = rotation == 90 || rotation == 270;
        final float uprightWidth = swapped ? rawHeight : rawWidth;
        final float uprightHeight = swapped ? rawWidth : rawHeight;
        final float[] raw = new float[42];
        for (int i = 0; i < 42; i += 2) {
            float dx = points[i] * uprightWidth;
            float dy = points[i + 1] * uprightHeight;
            switch (rotation) {
                case 90:
                    raw[i] = dy;
                    raw[i + 1] = rawHeight - 1 - dx;
                    break;
                case 180:
                    raw[i] = rawWidth - 1 - dx;
                    raw[i + 1] = rawHeight - 1 - dy;
                    break;
                case 270:
                    raw[i] = rawWidth - 1 - dy;
                    raw[i + 1] = dx;
                    break;
                default:
                    raw[i] = dx;
                    raw[i + 1] = dy;
                    break;
            }
        }
        return raw;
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

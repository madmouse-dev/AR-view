package com.arview.cardboard.hands;

import java.util.Arrays;

/**
 * Smooths one hand and hides the detector latency.
 *
 * A One-Euro filter runs once per detection, with the real time between
 * detections. Every rendered frame then asks for the hand at the moment of the
 * picture it is drawn over, and the filter extrapolates with the measured
 * velocity. A resting hand is never extrapolated, so it does not tremble.
 */
public final class HandFilter {
    public static final int COORDS = 42;

    private static final float MIN_CUTOFF = 0.9f;
    private static final float BETA = 3.2f;
    private static final float DERIVATIVE_CUTOFF = 4.2f;
    private static final float VELOCITY_BLEND = 0.8f;
    private static final float MAX_LEAD_S = 0.085f;
    /** Above 1 because it also makes up for the lag of the filter itself. */
    private static final float LEAD_GAIN = 1.15f;
    /** Palm lengths per second: below the first value there is no prediction. */
    private static final float LEAD_SPEED_FROM = 0.5f;
    private static final float LEAD_SPEED_TO = 1.0f;
    private static final float OUTPUT_TAU_S = 0.022f;
    private static final float RESET_GAP_S = 0.30f;

    private final float[] raw = new float[COORDS];
    private final float[] derivative = new float[COORDS];
    private final float[] value = new float[COORDS];
    private final float[] velocity = new float[COORDS];
    private final float[] output = new float[COORDS];
    private float palm = 1f;
    private long lastCaptureNs = 0L;
    private boolean initialized = false;
    private boolean outputValid = false;

    public void reset() {
        initialized = false;
        outputValid = false;
        lastCaptureNs = 0L;
        Arrays.fill(derivative, 0f);
        Arrays.fill(velocity, 0f);
    }

    public boolean isInitialized() {
        return initialized;
    }

    /** Feeds a detection. Repeated calls with the same capture time are ignored. */
    public void add(long captureNs, float[] points) {
        if (initialized && captureNs <= lastCaptureNs) {
            return;
        }
        float dt = (captureNs - lastCaptureNs) / 1e9f;
        if (!initialized || dt > RESET_GAP_S) {
            System.arraycopy(points, 0, raw, 0, COORDS);
            System.arraycopy(points, 0, value, 0, COORDS);
            Arrays.fill(derivative, 0f);
            Arrays.fill(velocity, 0f);
            palm = palmLength(points);
            lastCaptureNs = captureNs;
            initialized = true;
            return;
        }
        dt = Math.max(dt, 1f / 240f);
        palm += (palmLength(points) - palm) * 0.2f;
        final float derivativeAlpha = alpha(DERIVATIVE_CUTOFF, dt);
        for (int i = 0; i < COORDS; i += 2) {
            derivative[i] += derivativeAlpha
                    * ((points[i] - raw[i]) / dt - derivative[i]);
            derivative[i + 1] += derivativeAlpha
                    * ((points[i + 1] - raw[i + 1]) / dt - derivative[i + 1]);
            // Speed in palm lengths, so near and far hands feel the same.
            final float speed = (float) Math.hypot(derivative[i], derivative[i + 1]) / palm;
            final float a = alpha(MIN_CUTOFF + BETA * speed, dt);
            for (int j = i; j < i + 2; j++) {
                final float previous = value[j];
                value[j] += a * (points[j] - previous);
                velocity[j] += VELOCITY_BLEND * ((value[j] - previous) / dt - velocity[j]);
                raw[j] = points[j];
            }
        }
        lastCaptureNs = captureNs;
    }

    /** Hand position at targetNs; dtSeconds is the time since the previous call. */
    public void sample(long targetNs, float dtSeconds, float[] out) {
        final float lead = Math.max(0f,
                Math.min(MAX_LEAD_S, (targetNs - lastCaptureNs) / 1e9f)) * LEAD_GAIN;
        final float follow = outputValid
                ? 1f - (float) Math.exp(-Math.max(dtSeconds, 0f) / OUTPUT_TAU_S) : 1f;
        for (int i = 0; i < COORDS; i += 2) {
            final float speed = (float) Math.hypot(velocity[i], velocity[i + 1]) / palm;
            final float gate = smoothstep(LEAD_SPEED_FROM, LEAD_SPEED_TO, speed) * lead;
            for (int j = i; j < i + 2; j++) {
                final float target = value[j] + velocity[j] * gate;
                output[j] = outputValid ? output[j] + (target - output[j]) * follow : target;
                out[j] = output[j];
            }
        }
        outputValid = true;
    }

    private static float palmLength(float[] p) {
        return Math.max(0.02f, (float) Math.hypot(p[18] - p[0], p[19] - p[1]));
    }

    private static float smoothstep(float from, float to, float v) {
        float t = Math.max(0f, Math.min(1f, (v - from) / (to - from)));
        return t * t * (3f - 2f * t);
    }

    static float alpha(float cutoff, float dt) {
        final float tau = 1f / ((float) (Math.PI * 2.0) * cutoff);
        return 1f / (1f + tau / dt);
    }
}

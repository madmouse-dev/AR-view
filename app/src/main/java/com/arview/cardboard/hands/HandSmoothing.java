package com.arview.cardboard.hands;

import java.util.Arrays;

/**
 * One-Euro filter for the 21 hand landmarks (2D NDC). Filtering happens in the
 * renderer every frame, so the cursor interpolates between the lower-frequency
 * MediaPipe detections while still reacting quickly to real hand motion.
 */
public final class HandSmoothing {
    private static final int COORDS = 42;
    private static final float MIN_DT = 1f / 120f;
    private static final float MAX_DT = 0.25f;
    private static final float TWO_PI = (float) (Math.PI * 2.0);

    private final int maxHands;
    private final float[][] value = new float[2][COORDS];
    private final float[][] previousRaw = new float[2][COORDS];
    private final float[][] derivative = new float[2][COORDS];
    private final boolean[] initialized = new boolean[2];

    public HandSmoothing(int maxHands) {
        this.maxHands = Math.min(2, Math.max(1, maxHands));
    }

    public void reset() {
        Arrays.fill(initialized, false);
        for (float[] row : value) {
            Arrays.fill(row, 0f);
        }
        for (float[] row : previousRaw) {
            Arrays.fill(row, 0f);
        }
        for (float[] row : derivative) {
            Arrays.fill(row, 0f);
        }
    }

    public void filter(int handCount, float[][] points, float dtSeconds,
                       float minCutoff, float beta, float dCutoff) {
        int count = Math.min(Math.min(handCount, maxHands), points.length);
        float dt = Math.max(MIN_DT, Math.min(MAX_DT, dtSeconds));
        for (int h = 0; h < count; h++) {
            float[] p = points[h];
            if (p == null || p.length < COORDS) {
                initialized[h] = false;
                continue;
            }
            if (!initialized[h]) {
                System.arraycopy(p, 0, value[h], 0, COORDS);
                System.arraycopy(p, 0, previousRaw[h], 0, COORDS);
                Arrays.fill(derivative[h], 0f);
                initialized[h] = true;
                continue;
            }
            final float alphaDerivative = alpha(dCutoff, dt);
            for (int i = 0; i < COORDS; i++) {
                final float raw = p[i];
                final float dx = (raw - previousRaw[h][i]) / dt;
                derivative[h][i] = alphaDerivative * dx
                        + (1f - alphaDerivative) * derivative[h][i];
                final float cutoff = minCutoff + beta * Math.abs(derivative[h][i]);
                final float alpha = alpha(cutoff, dt);
                value[h][i] = alpha * raw + (1f - alpha) * value[h][i];
                previousRaw[h][i] = raw;
                p[i] = value[h][i];
            }
        }
        for (int h = count; h < maxHands; h++) {
            initialized[h] = false;
        }
    }

    private static float alpha(float cutoff, float dt) {
        final float tau = 1f / (TWO_PI * Math.max(cutoff, 0.01f));
        return 1f / (1f + tau / dt);
    }
}

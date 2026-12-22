package com.arview.cardboard.hands;

import java.util.Arrays;

/**
 * Keeps every physical hand in the same slot from frame to frame. MediaPipe
 * returns hands in arbitrary order, which used to swap filters and gestures
 * between the hands.
 */
final class HandSlots {
    static final int COUNT = 2;

    private static final long LOST_AFTER_MS = 200L;
    private static final float MAX_JUMP_PALMS = 3.0f;
    private static final float HANDEDNESS_PENALTY = 0.6f;
    private static final float DUPLICATE_PALMS = 0.45f;

    private final float[] x = new float[COUNT];
    private final float[] y = new float[COUNT];
    private final float[] vx = new float[COUNT];
    private final float[] vy = new float[COUNT];
    private final int[] handedness = new int[COUNT];
    private final long[] seenMs = new long[COUNT];
    private final boolean[] used = new boolean[COUNT];

    boolean isUsed(int slot) {
        return used[slot];
    }

    /** Frees slots whose hand has been missing for too long. */
    void expire(long nowMs) {
        for (int s = 0; s < COUNT; s++) {
            if (used[s] && nowMs - seenMs[s] > LOST_AFTER_MS) {
                used[s] = false;
            }
        }
    }

    /**
     * @param cx,cy palm centres in pixels
     * @param palm palm lengths in pixels
     * @param side 0 or 1 for left/right, -1 when unknown
     * @param score detector confidence, used to drop duplicates
     * @param fresh set to true for slots that got a different hand than before
     * @return slot for every detection, or -1 for a dropped duplicate
     */
    int[] assign(int count, float[] cx, float[] cy, float[] palm, int[] side,
                 float[] score, long nowMs, boolean[] fresh) {
        Arrays.fill(fresh, false);
        expire(nowMs);
        int[] result = new int[count];
        Arrays.fill(result, -1);
        if (count == 0) {
            return result;
        }
        int first = 0;
        int second = count > 1 ? 1 : -1;
        if (second >= 0 && Math.hypot(cx[0] - cx[1], cy[0] - cy[1])
                < DUPLICATE_PALMS * Math.max(palm[0], palm[1])) {
            first = score[1] > score[0] ? 1 : 0;
            second = -1;
        }

        if (second < 0) {
            float a = cost(first, 0, cx, cy, palm, side, nowMs);
            float b = cost(first, 1, cx, cy, palm, side, nowMs);
            int slot;
            if (Math.min(a, b) <= MAX_JUMP_PALMS) {
                slot = a <= b ? 0 : 1;
            } else {
                slot = freeOrOldest();
            }
            put(first, slot, a, b, cx, cy, side, nowMs, fresh);
            result[first] = slot;
            return result;
        }

        float direct = bounded(cost(first, 0, cx, cy, palm, side, nowMs))
                + bounded(cost(second, 1, cx, cy, palm, side, nowMs));
        float swapped = bounded(cost(first, 1, cx, cy, palm, side, nowMs))
                + bounded(cost(second, 0, cx, cy, palm, side, nowMs));
        int slotFirst = direct <= swapped ? 0 : 1;
        float a0 = cost(first, 0, cx, cy, palm, side, nowMs);
        float a1 = cost(first, 1, cx, cy, palm, side, nowMs);
        float b0 = cost(second, 0, cx, cy, palm, side, nowMs);
        float b1 = cost(second, 1, cx, cy, palm, side, nowMs);
        put(first, slotFirst, a0, a1, cx, cy, side, nowMs, fresh);
        put(second, 1 - slotFirst, b0, b1, cx, cy, side, nowMs, fresh);
        result[first] = slotFirst;
        result[second] = 1 - slotFirst;
        return result;
    }

    private int freeOrOldest() {
        if (!used[0]) {
            return 0;
        }
        if (!used[1]) {
            return 1;
        }
        return seenMs[0] <= seenMs[1] ? 0 : 1;
    }

    private static float bounded(float cost) {
        return Math.min(cost, MAX_JUMP_PALMS + 1f);
    }

    private float cost(int d, int s, float[] cx, float[] cy, float[] palm, int[] side,
                       long nowMs) {
        if (!used[s]) {
            return Float.MAX_VALUE;
        }
        float dt = Math.min(0.12f, (nowMs - seenMs[s]) / 1000f);
        float dx = cx[d] - (x[s] + vx[s] * dt);
        float dy = cy[d] - (y[s] + vy[s] * dt);
        float cost = (float) Math.hypot(dx, dy) / Math.max(1f, palm[d]);
        if (side[d] >= 0 && handedness[s] >= 0 && side[d] != handedness[s]) {
            cost += HANDEDNESS_PENALTY;
        }
        return cost;
    }

    private void put(int d, int s, float cost0, float cost1, float[] cx, float[] cy,
                     int[] side, long nowMs, boolean[] fresh) {
        boolean same = used[s] && (s == 0 ? cost0 : cost1) <= MAX_JUMP_PALMS;
        if (same) {
            float dt = Math.max(0.005f, (nowMs - seenMs[s]) / 1000f);
            vx[s] += 0.5f * ((cx[d] - x[s]) / dt - vx[s]);
            vy[s] += 0.5f * ((cy[d] - y[s]) / dt - vy[s]);
            if (handedness[s] < 0) {
                handedness[s] = side[d];
            }
        } else {
            fresh[s] = true;
            vx[s] = 0f;
            vy[s] = 0f;
            handedness[s] = side[d];
        }
        x[s] = cx[d];
        y[s] = cy[d];
        seenMs[s] = nowMs;
        used[s] = true;
    }
}

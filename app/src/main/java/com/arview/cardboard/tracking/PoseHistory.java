package com.arview.cardboard.tracking;

/**
 * Short history of device orientations. The renderer asks for the pose at the
 * exact moment a camera frame was captured, so virtual windows stay glued to
 * the picture instead of swimming ahead of it. Asking for a time slightly in
 * the future extrapolates with the current angular velocity.
 *
 * All timestamps are SystemClock.elapsedRealtimeNanos().
 */
public final class PoseHistory {
    private static final int CAPACITY = 128;
    private static final long MAX_EXTRAPOLATION_NS = 40_000_000L;
    private static final long VELOCITY_WINDOW_NS = 24_000_000L;

    private final long[] times = new long[CAPACITY];
    private final float[][] quats = new float[CAPACITY][4];
    private int head = -1;
    private int size = 0;

    /** Quaternion order is w, x, y, z, as in SensorManager.getQuaternionFromVector. */
    public synchronized void add(long timeNs, float w, float x, float y, float z) {
        if (size > 0 && timeNs <= times[head]) {
            return;
        }
        float length = (float) Math.sqrt(w * w + x * x + y * y + z * z);
        if (!(length > 1e-6f)) {
            return;
        }
        head = (head + 1) % CAPACITY;
        times[head] = timeNs;
        float[] q = quats[head];
        q[0] = w / length;
        q[1] = x / length;
        q[2] = y / length;
        q[3] = z / length;
        size = Math.min(size + 1, CAPACITY);
    }

    public synchronized boolean isEmpty() {
        return size == 0;
    }

    public synchronized void clear() {
        size = 0;
        head = -1;
    }

    /** Writes a row-major device-to-world 3x3 matrix; false when there is no data. */
    public synchronized boolean sample(long timeNs, float[] outRowMajor3x3) {
        if (size == 0) {
            return false;
        }
        float[] q = new float[4];
        if (size == 1) {
            System.arraycopy(quats[head], 0, q, 0, 4);
        } else if (timeNs >= times[head]) {
            extrapolate(timeNs, q);
        } else {
            interpolate(timeNs, q);
        }
        toMatrix(q, outRowMajor3x3);
        return true;
    }

    private int back(int steps) {
        return ((head - steps) % CAPACITY + CAPACITY) % CAPACITY;
    }

    private void interpolate(long timeNs, float[] out) {
        for (int i = 1; i < size; i++) {
            int older = back(i);
            if (times[older] <= timeNs) {
                int newer = back(i - 1);
                float t = (timeNs - times[older]) / (float) (times[newer] - times[older]);
                slerp(quats[older], quats[newer], t, out);
                return;
            }
        }
        System.arraycopy(quats[back(size - 1)], 0, out, 0, 4);
    }

    private void extrapolate(long timeNs, float[] out) {
        long ahead = Math.min(timeNs - times[head], MAX_EXTRAPOLATION_NS);
        int reference = back(1);
        for (int i = 1; i < size; i++) {
            reference = back(i);
            if (times[head] - times[reference] >= VELOCITY_WINDOW_NS) {
                break;
            }
        }
        long span = times[head] - times[reference];
        if (ahead <= 0L || span <= 0L || span > 200_000_000L) {
            System.arraycopy(quats[head], 0, out, 0, 4);
            return;
        }
        slerp(quats[reference], quats[head], 1f + ahead / (float) span, out);
    }

    /** Also valid for t above 1, where it continues the same rotation. */
    static void slerp(float[] a, float[] b, float t, float[] out) {
        float dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        float sign = dot < 0f ? -1f : 1f;
        dot = Math.min(1f, Math.abs(dot));
        float wa;
        float wb;
        if (dot > 0.99999f) {
            wa = 1f - t;
            wb = t;
        } else {
            double theta = Math.acos(dot);
            double sin = Math.sin(theta);
            wa = (float) (Math.sin((1.0 - t) * theta) / sin);
            wb = (float) (Math.sin(t * theta) / sin);
        }
        float length = 0f;
        for (int i = 0; i < 4; i++) {
            out[i] = wa * a[i] + wb * sign * b[i];
            length += out[i] * out[i];
        }
        length = (float) Math.sqrt(length);
        for (int i = 0; i < 4; i++) {
            out[i] /= length;
        }
    }

    static void toMatrix(float[] q, float[] r) {
        float w = q[0];
        float x = q[1];
        float y = q[2];
        float z = q[3];
        r[0] = 1f - 2f * (y * y + z * z);
        r[1] = 2f * (x * y - z * w);
        r[2] = 2f * (x * z + y * w);
        r[3] = 2f * (x * y + z * w);
        r[4] = 1f - 2f * (x * x + z * z);
        r[5] = 2f * (y * z - x * w);
        r[6] = 2f * (x * z - y * w);
        r[7] = 2f * (y * z + x * w);
        r[8] = 1f - 2f * (x * x + y * y);
    }
}

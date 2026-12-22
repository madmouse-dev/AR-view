package com.arview.cardboard.ui;

import android.opengl.Matrix;

/**
 * Where the windows hang. All of them share one upright plane that faces the
 * user, so one ray test is enough and nothing ever tilts.
 *
 * Plane coordinates are metres before {@link #scale}, x right and y up, with
 * the origin at the height of the gaze.
 */
public final class Workspace {
    private static final float YAW_TAU_S = 0.25f;
    private static final float MAX_PITCH = (float) Math.toRadians(40);

    public float distance = 3f;
    public float scale = 1f;
    public float offsetX;
    public float offsetY;

    private final float[] origin = {0f, 0f, -3f};
    private float yaw;
    private final float[] head = new float[3];
    private final float[] inverse = new float[16];
    private final float[] near = new float[4];
    private final float[] direction = new float[4];
    private final float[] invProj = new float[16];

    private float dragYaw;
    private float dragPitch;

    /** Result of {@link #cast}. */
    public float hitX;
    public float hitY;
    public float hitDepth;

    /** Call once per frame. @return false when the view matrix is unusable */
    public boolean update(float[] headView, float[] proj, float dt) {
        if (!Matrix.invertM(inverse, 0, headView, 0) || !Matrix.invertM(invProj, 0, proj, 0)) {
            return false;
        }
        System.arraycopy(inverse, 12, head, 0, 3);
        float dx = head[0] - origin[0];
        float dz = head[2] - origin[2];
        if (dx * dx + dz * dz > 0.04f) {
            float delta = wrap((float) Math.atan2(dx, dz) - yaw);
            yaw = wrap(yaw + delta * (1f - (float) Math.exp(-dt / YAW_TAU_S)));
        }
        return true;
    }

    /** Hangs the windows in front of the current gaze. */
    public void align() {
        place((float) Math.atan2(-inverse[8], -inverse[10]), pitchOf(-inverse[9]));
        yaw = (float) Math.atan2(head[0] - origin[0], head[2] - origin[2]);
    }

    /** Applies a changed distance or offset without jumping to the gaze. */
    public void refit(float oldOffsetX, float oldOffsetY) {
        float rightX = (float) Math.cos(yaw);
        float rightZ = -(float) Math.sin(yaw);
        origin[0] -= oldOffsetX * rightX;
        origin[1] -= oldOffsetY;
        origin[2] -= oldOffsetX * rightZ;
        float dx = origin[0] - head[0];
        float dy = origin[1] - head[1];
        float dz = origin[2] - head[2];
        place((float) Math.atan2(dx, dz),
                (float) Math.atan2(dy, Math.max(0.1, Math.hypot(dx, dz))));
    }

    private void place(float heading, float pitch) {
        pitch = Math.max(-MAX_PITCH, Math.min(MAX_PITCH, pitch));
        float sin = (float) Math.sin(heading);
        float cos = (float) Math.cos(heading);
        // The right-hand direction of someone who looks along the heading.
        origin[0] = head[0] + sin * distance - cos * offsetX;
        origin[1] = head[1] + (float) Math.tan(pitch) * distance + offsetY;
        origin[2] = head[2] + cos * distance + sin * offsetX;
    }

    private static float pitchOf(float forwardY) {
        return (float) Math.asin(Math.max(-1f, Math.min(1f, forwardY)));
    }

    /** Shoots a ray from the head through a screen point. */
    public boolean cast(float ndcX, float ndcY) {
        ray(ndcX, ndcY);
        float nx = (float) Math.sin(yaw);
        float nz = (float) Math.cos(yaw);
        float along = direction[0] * nx + direction[2] * nz;
        if (along > -1e-3f) {
            return false;
        }
        float t = ((origin[0] - head[0]) * nx + (origin[2] - head[2]) * nz) / along;
        if (t < 0.05f || t > 50f) {
            return false;
        }
        float px = head[0] + direction[0] * t - origin[0];
        float py = head[1] + direction[1] * t - origin[1];
        float pz = head[2] + direction[2] * t - origin[2];
        hitX = (px * nz - pz * nx) / scale;
        hitY = py / scale;
        hitDepth = t;
        return true;
    }

    private void ray(float ndcX, float ndcY) {
        near[0] = ndcX * invProj[0] + ndcY * invProj[4] - invProj[8] + invProj[12];
        near[1] = ndcX * invProj[1] + ndcY * invProj[5] - invProj[9] + invProj[13];
        near[2] = ndcX * invProj[2] + ndcY * invProj[6] - invProj[10] + invProj[14];
        near[3] = ndcX * invProj[3] + ndcY * invProj[7] - invProj[11] + invProj[15];
        float x = near[0] / near[3];
        float y = near[1] / near[3];
        float z = near[2] / near[3];
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        x /= length;
        y /= length;
        z /= length;
        for (int i = 0; i < 3; i++) {
            direction[i] = inverse[i] * x + inverse[4 + i] * y + inverse[8 + i] * z;
        }
    }

    /** Remembers where the ray holds the windows. */
    public void beginDrag(float ndcX, float ndcY) {
        ray(ndcX, ndcY);
        dragYaw = wrap((float) Math.atan2(origin[0] - head[0], origin[2] - head[2])
                - (float) Math.atan2(direction[0], direction[2]));
        float flat = (float) Math.hypot(origin[0] - head[0], origin[2] - head[2]);
        dragPitch = (float) Math.atan2(origin[1] - head[1], Math.max(0.1f, flat))
                - pitchOf(direction[1]);
    }

    /** Moves the windows around the user; the distance never changes. */
    public void drag(float ndcX, float ndcY) {
        ray(ndcX, ndcY);
        float flat = (float) Math.hypot(origin[0] - head[0], origin[2] - head[2]);
        float heading = (float) Math.atan2(direction[0], direction[2]) + dragYaw;
        float pitch = Math.max(-MAX_PITCH, Math.min(MAX_PITCH,
                pitchOf(direction[1]) + dragPitch));
        origin[0] = head[0] + (float) Math.sin(heading) * flat;
        origin[1] = head[1] + (float) Math.tan(pitch) * flat;
        origin[2] = head[2] + (float) Math.cos(heading) * flat;
        yaw = (float) Math.atan2(head[0] - origin[0], head[2] - origin[2]);
    }

    /** Model matrix of a window centred at a point of the plane. */
    public void model(float x, float y, float extraScale, float[] out) {
        float cos = (float) Math.cos(yaw);
        float sin = (float) Math.sin(yaw);
        float s = scale * extraScale;
        Matrix.setIdentityM(out, 0);
        out[0] = cos * s;
        out[2] = -sin * s;
        out[5] = s;
        out[8] = sin * s;
        out[10] = cos * s;
        out[12] = origin[0] + cos * x * scale;
        out[13] = origin[1] + y * scale;
        out[14] = origin[2] - sin * x * scale;
    }

    /** Whether a point of the plane is comfortably inside the picture. */
    public boolean inView(float x, float y, float[] headView, float[] proj) {
        float[] m = new float[16];
        model(x, y, 1f, m);
        float[] eye = new float[4];
        Matrix.multiplyMV(eye, 0, headView, 0, new float[]{m[12], m[13], m[14], 1f}, 0);
        float[] clip = new float[4];
        Matrix.multiplyMV(clip, 0, proj, 0, eye, 0);
        return clip[3] > 0.05f && Math.abs(clip[0] / clip[3]) < 0.95f
                && Math.abs(clip[1] / clip[3]) < 0.95f;
    }

    private static float wrap(float angle) {
        return (float) Math.atan2(Math.sin(angle), Math.cos(angle));
    }
}

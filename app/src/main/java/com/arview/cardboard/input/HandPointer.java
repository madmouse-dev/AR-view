package com.arview.cardboard.input;

/**
 * Turns a tracked hand into a cursor.
 *
 * Three things make small targets easy to hit: the cursor rests on the
 * knuckles, which barely move during a pinch; the click lands where the cursor
 * was just before the fingers started closing; and a drag starts smoothly from
 * that point instead of jumping to the hand.
 */
public final class HandPointer {
    private static final float RAY_AHEAD = 0.20f;
    private static final float DRAG_START = 0.055f;
    private static final long LOOK_BACK_NS = 110_000_000L;
    private static final float LOOK_BACK_MAX_SHIFT = 0.16f;
    private static final float MIN_CUTOFF = 1.4f;
    private static final float BETA = 5.0f;
    private static final float OFFSET_DECAY_S = 0.12f;
    private static final int HISTORY = 48;

    private final long[] historyNs = new long[HISTORY];
    private final float[] historyX = new float[HISTORY];
    private final float[] historyY = new float[HISTORY];
    private int historyHead = -1;
    private int historySize = 0;

    private float aimX;
    private float aimY;
    private float speedX;
    private float speedY;
    private float offsetX;
    private float offsetY;
    private float pressX;
    private float pressY;
    private boolean active;
    private boolean pressed;
    private boolean dragging;

    public float x;
    public float y;

    public void reset() {
        active = false;
        pressed = false;
        dragging = false;
        historySize = 0;
        historyHead = -1;
        offsetX = 0f;
        offsetY = 0f;
        speedX = 0f;
        speedY = 0f;
    }

    /** Lets sliders and window drags follow the hand without the dead zone. */
    public void startDragNow() {
        if (pressed && !dragging) {
            beginDrag();
        }
    }

    /**
     * @param hand 21 smoothed landmarks in NDC, y up
     * @param aspect viewport width divided by height
     */
    public void update(long nowNs, float dt, float[] hand, float aspect, boolean pinch) {
        // Knuckles of the index and middle fingers, seen from the wrist.
        float kx = (hand[10] + hand[18]) * 0.5f;
        float ky = (hand[11] + hand[19]) * 0.5f;
        float dx = (kx - hand[0]) * aspect;
        float dy = ky - hand[1];
        float length = (float) Math.hypot(dx, dy);
        if (length < 0.02f) {
            dx = 0f;
            dy = 1f;
        } else {
            dx /= length;
            dy /= length;
        }
        float rawX = kx + dx * RAY_AHEAD / aspect;
        float rawY = ky + dy * RAY_AHEAD;
        dt = Math.max(1f / 240f, Math.min(0.1f, dt));

        if (!active) {
            aimX = rawX;
            aimY = rawY;
            active = true;
        } else {
            float da = alpha(1.5f, dt);
            speedX += da * ((rawX - aimX) / dt - speedX);
            speedY += da * ((rawY - aimY) / dt - speedY);
            float a = alpha(MIN_CUTOFF + BETA * (float) Math.hypot(speedX, speedY), dt);
            aimX += a * (rawX - aimX);
            aimY += a * (rawY - aimY);
        }
        historyHead = (historyHead + 1) % HISTORY;
        historyNs[historyHead] = nowNs;
        historyX[historyHead] = aimX;
        historyY[historyHead] = aimY;
        historySize = Math.min(historySize + 1, HISTORY);

        if (pinch && !pressed) {
            pressed = true;
            dragging = false;
            pickPressPoint(nowNs);
            offsetX = pressX - aimX;
            offsetY = pressY - aimY;
        } else if (!pinch && pressed) {
            pressed = false;
            dragging = false;
            offsetX = x - aimX;
            offsetY = y - aimY;
        }

        if (pressed && !dragging) {
            float moved = (float) Math.hypot(
                    (aimX + offsetX - pressX) * aspect, aimY + offsetY - pressY);
            if (moved >= DRAG_START) {
                beginDrag();
            }
        }
        if (pressed && !dragging) {
            x = pressX;
            y = pressY;
        } else {
            if (!pressed) {
                float keep = (float) Math.exp(-dt / OFFSET_DECAY_S);
                offsetX *= keep;
                offsetY *= keep;
            }
            x = clamp(aimX + offsetX);
            y = clamp(aimY + offsetY);
        }
    }

    private void beginDrag() {
        dragging = true;
        // Continue from where the cursor stands, not from where the hand is.
        offsetX = pressX - aimX;
        offsetY = pressY - aimY;
    }

    private void pickPressPoint(long nowNs) {
        pressX = x;
        pressY = y;
        for (int i = 0; i < historySize; i++) {
            int index = ((historyHead - i) % HISTORY + HISTORY) % HISTORY;
            if (nowNs - historyNs[index] >= LOOK_BACK_NS || i == historySize - 1) {
                if (Math.hypot(historyX[index] - aimX, historyY[index] - aimY)
                        <= LOOK_BACK_MAX_SHIFT) {
                    pressX = clamp(historyX[index]);
                    pressY = clamp(historyY[index]);
                } else {
                    pressX = clamp(aimX);
                    pressY = clamp(aimY);
                }
                return;
            }
        }
    }

    private static float alpha(float cutoff, float dt) {
        return 1f / (1f + 1f / ((float) (Math.PI * 2.0) * cutoff * dt));
    }

    private static float clamp(float v) {
        return Math.max(-1.1f, Math.min(1.1f, v));
    }
}

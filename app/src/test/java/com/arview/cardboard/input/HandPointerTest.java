package com.arview.cardboard.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HandPointerTest {
    private static final long FRAME = 16_666_667L;

    private static float[] hand(float x, float y) {
        float[] p = new float[42];
        for (int i = 0; i < 21; i++) {
            p[i * 2] = x;
            p[i * 2 + 1] = y;
        }
        p[1] = y - 0.4f;
        return p;
    }

    private long now = 0L;

    private void step(HandPointer pointer, float x, float y, boolean pinch) {
        now += FRAME;
        pointer.update(now, 1f / 60f, hand(x, y), 1f, pinch);
    }

    @Test
    public void clickLandsWhereTheHandAimed() {
        HandPointer pointer = new HandPointer();
        for (int i = 0; i < 60; i++) {
            step(pointer, 0.1f, 0f, false);
        }
        float aimed = pointer.y;
        // Closing the fingers drags the hand down before the pinch registers.
        for (int i = 1; i <= 6; i++) {
            step(pointer, 0.1f, -0.008f * i, false);
        }
        step(pointer, 0.1f, -0.05f, true);
        assertEquals(aimed, pointer.y, 0.006f);
    }

    @Test
    public void dragStartsWithoutAJump() {
        HandPointer pointer = new HandPointer();
        for (int i = 0; i < 60; i++) {
            step(pointer, 0f, 0f, false);
        }
        step(pointer, 0f, 0f, true);
        float previous = pointer.x;
        float largest = 0f;
        for (int i = 1; i <= 60; i++) {
            step(pointer, 0.008f * i, 0f, true);
            largest = Math.max(largest, Math.abs(pointer.x - previous));
            previous = pointer.x;
        }
        assertTrue("largest step " + largest, largest < 0.02f);
        assertTrue("dragged " + pointer.x, pointer.x > 0.35f);
    }

    @Test
    public void releaseReturnsToTheHandSmoothly() {
        HandPointer pointer = new HandPointer();
        for (int i = 0; i < 60; i++) {
            step(pointer, 0f, 0f, false);
        }
        step(pointer, 0f, 0f, true);
        for (int i = 0; i < 10; i++) {
            step(pointer, 0.04f, 0f, true);
        }
        float held = pointer.x;
        step(pointer, 0.04f, 0f, false);
        assertEquals(held, pointer.x, 0.01f);
        for (int i = 0; i < 60; i++) {
            step(pointer, 0.04f, 0f, false);
        }
        assertEquals(0.04f, pointer.x, 0.002f);
    }
}

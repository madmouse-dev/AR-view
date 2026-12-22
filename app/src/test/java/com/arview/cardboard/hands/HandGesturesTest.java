package com.arview.cardboard.hands;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HandGesturesTest {
    private static final float PX_PER_M = 1000f;

    /** Open hand, metres: wrist at the origin, fingers up. */
    private static float[] open() {
        float[] w = new float[63];
        float[] fingerX = {-0.03f, -0.01f, 0.01f, 0.03f};
        for (int f = 0; f < 4; f++) {
            for (int j = 0; j < 4; j++) {
                set(w, 5 + f * 4 + j, fingerX[f], 0.09f + j * 0.027f, 0f);
            }
        }
        for (int j = 1; j <= 4; j++) {
            set(w, j, -0.02f - j * 0.014f, 0.02f * j, 0f);
        }
        return w;
    }

    private static void set(float[] w, int i, float x, float y, float z) {
        w[i * 3] = x;
        w[i * 3 + 1] = y;
        w[i * 3 + 2] = z;
    }

    private static float[] project(float[] w) {
        float[] p = new float[42];
        for (int i = 0; i < 21; i++) {
            p[i * 2] = 300f + w[i * 3] * PX_PER_M;
            p[i * 2 + 1] = 400f - w[i * 3 + 1] * PX_PER_M;
        }
        return p;
    }

    private static void feed(HandGestures g, float[] w, int frames, long from) {
        for (int i = 0; i < frames; i++) {
            g.update(project(w), w, from + i * 33L);
        }
    }

    @Test
    public void openHandDoesNothing() {
        HandGestures g = new HandGestures();
        feed(g, open(), 5, 1);
        assertFalse(g.pinch || g.fist);
        assertTrue(g.menuProgress == 0f);
    }

    @Test
    public void touchingFingersPinchAndRelease() {
        HandGestures g = new HandGestures();
        float[] w = open();
        set(w, 4, -0.04f, 0.13f, 0f);
        set(w, 8, -0.028f, 0.135f, 0f);
        feed(g, w, 3, 1);
        assertTrue(g.pinch);
        feed(g, open(), 3, 200);
        assertFalse(g.pinch);
    }

    @Test
    public void overlapInThePictureIsNotAPinch() {
        HandGestures g = new HandGestures();
        float[] w = open();
        // Same pixel, but 6 cm apart in depth.
        set(w, 4, -0.03f, 0.17f, 0.06f);
        feed(g, w, 6, 1);
        assertFalse(g.pinch);
    }

    @Test
    public void oneNoisyFrameIsIgnored() {
        HandGestures g = new HandGestures();
        float[] w = open();
        set(w, 4, -0.052f, 0.171f, 0f);
        feed(g, w, 1, 1);
        assertFalse(g.pinch);
        feed(g, open(), 1, 34);
        assertFalse(g.pinch);
    }

    @Test
    public void fistIsNotAMenuGesture() {
        HandGestures g = new HandGestures();
        float[] w = open();
        for (int f = 0; f < 4; f++) {
            set(w, 8 + f * 4, -0.03f + f * 0.02f, 0.05f, 0.03f);
        }
        set(w, 4, 0.01f, 0.06f, 0.03f);
        feed(g, w, 12, 1);
        assertTrue(g.fist);
        assertTrue(g.menuProgress == 0f);
    }

    @Test
    public void menuNeedsToBeHeld() {
        HandGestures g = new HandGestures();
        float[] w = open();
        set(w, 4, 0.02f, 0.10f, 0.01f);
        set(w, 20, 0.03f, 0.11f, 0.01f);
        feed(g, w, 3, 1);
        assertTrue(g.menuProgress > 0f && g.menuProgress < 1f);
        feed(g, w, 9, 100);
        assertTrue(g.menuProgress == 1f);
    }
}

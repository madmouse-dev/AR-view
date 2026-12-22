package com.arview.cardboard.gl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HitSphereTest {
    private static final float[] EYE = {0f, 0f, 0f};
    private static final float[] FORWARD = {0f, 0f, -1f};

    @Test
    public void hitsTheBallAhead() {
        assertEquals(1.9f, GameRenderer.hitSphere(EYE, FORWARD, 0f, 0f, -2f, 0.1f), 1e-4f);
    }

    @Test
    public void missesBehindAndBeside() {
        assertEquals(-1f, GameRenderer.hitSphere(EYE, FORWARD, 0f, 0f, 2f, 0.1f), 0f);
        assertEquals(-1f, GameRenderer.hitSphere(EYE, FORWARD, 0.2f, 0f, -2f, 0.1f), 0f);
    }
}

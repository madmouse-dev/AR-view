package com.arview.cardboard.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PoseHistoryTest {
    private static final long MS = 1_000_000L;

    /** Yaw around Z at 90 degrees per second, sampled every 5 ms. */
    private static PoseHistory turning() {
        PoseHistory history = new PoseHistory();
        for (int i = 0; i <= 60; i++) {
            double half = Math.toRadians(90.0 * i * 0.005) * 0.5;
            history.add(i * 5 * MS, (float) Math.cos(half), 0f, 0f, (float) Math.sin(half));
        }
        return history;
    }

    private static double yaw(float[] r) {
        return Math.toDegrees(Math.atan2(r[3], r[0]));
    }

    @Test
    public void returnsThePoseOfTheRequestedMoment() {
        float[] r = new float[9];
        assertTrue(turning().sample(247 * MS + MS / 2, r));
        assertEquals(90.0 * 0.2475, yaw(r), 0.02);
    }

    @Test
    public void predictsAFewMillisecondsAhead() {
        float[] r = new float[9];
        turning().sample(320 * MS, r);
        assertEquals(90.0 * 0.320, yaw(r), 0.05);
    }

    @Test
    public void predictionIsLimited() {
        float[] r = new float[9];
        turning().sample(2000 * MS, r);
        assertEquals(90.0 * 0.340, yaw(r), 0.05);
    }

    @Test
    public void emptyHistoryHasNoPose() {
        assertFalse(new PoseHistory().sample(1L, new float[9]));
    }

    @Test
    public void clocksAreConverted() {
        long elapsed = 9_000_000 * MS;
        long monotonic = 5_000_000 * MS;
        assertEquals(elapsed - 40 * MS,
                FrameClock.toElapsed(elapsed - 40 * MS, elapsed, monotonic, 50 * MS));
        assertEquals(elapsed - 40 * MS,
                FrameClock.toElapsed(monotonic - 40 * MS, elapsed, monotonic, 50 * MS));
        assertEquals(elapsed - 50 * MS,
                FrameClock.toElapsed(123L, elapsed, monotonic, 50 * MS));
    }
}

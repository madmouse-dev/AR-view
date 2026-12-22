package com.arview.cardboard.hands;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** Simulates a 30 Hz detector with noise and latency, rendered at 60 Hz. */
public class HandFilterTest {
    private static final long DETECT_NS = 33_333_333L;
    private static final long RENDER_NS = 16_666_667L;
    private static final long LATENCY_NS = 45_000_000L;

    private interface Motion {
        float at(double seconds);
    }

    /** Returns {rms error, rms frame-to-frame jitter} for one coordinate. */
    private static double[] run(Motion motion, float noise) {
        HandFilter filter = new HandFilter();
        Random random = new Random(7);
        float[] out = new float[42];
        long nextCapture = 0L;
        long pendingCapture = -1L;
        double error = 0;
        double jitter = 0;
        int n = 0;
        float previous = 0f;
        for (long now = 0L; now < 6_000_000_000L; now += RENDER_NS) {
            while (nextCapture + LATENCY_NS <= now) {
                pendingCapture = nextCapture;
                nextCapture += DETECT_NS;
            }
            if (pendingCapture < 0L) {
                continue;
            }
            if (!filter.isInitialized() || pendingCapture > 0L) {
                filter.add(pendingCapture + 1L,
                        hand(motion.at(pendingCapture / 1e9), noise, random));
            }
            filter.sample(now, RENDER_NS / 1e9f, out);
            if (now > 1_000_000_000L) {
                double e = out[10] - motion.at(now / 1e9);
                error += e * e;
                double step = (out[10] - previous)
                        - (motion.at(now / 1e9) - motion.at((now - RENDER_NS) / 1e9));
                jitter += step * step;
                n++;
            }
            previous = out[10];
        }
        return new double[]{Math.sqrt(error / n), Math.sqrt(jitter / n)};
    }

    private static float[] hand(float x, float noise, Random random) {
        float[] p = new float[42];
        for (int i = 0; i < 21; i++) {
            p[i * 2] = x + (float) random.nextGaussian() * noise;
            p[i * 2 + 1] = i / 21f * 0.6f + (float) random.nextGaussian() * noise;
        }
        return p;
    }

    @Test
    public void restingHandIsStill() {
        double[] r = run(t -> 0.2f, 0.004f);
        assertTrue("error " + r[0], r[0] < 0.0035);
        assertTrue("jitter " + r[1], r[1] < 0.0015);
    }

    @Test
    public void movingHandHasLittleLag() {
        // 0.5 NDC back and forth at 0.7 Hz: peak speed 2.2 NDC/s.
        double[] r = run(t -> (float) (0.5 * Math.sin(2 * Math.PI * 0.7 * t)), 0.004f);
        // The filter this one replaced scores 0.18 here.
        assertTrue("error " + r[0], r[0] < 0.05);
    }

    @Test
    public void longGapRestartsWithoutSliding() {
        HandFilter filter = new HandFilter();
        float[] out = new float[42];
        filter.add(1L, hand(0f, 0f, new Random(1)));
        filter.sample(1L, 0.016f, out);
        filter.reset();
        filter.add(900_000_000L, hand(0.8f, 0f, new Random(1)));
        filter.sample(900_000_000L, 0.016f, out);
        assertEquals(0.8f, out[10], 1e-5f);
    }
}

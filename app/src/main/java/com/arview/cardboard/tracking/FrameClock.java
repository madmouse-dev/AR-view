package com.arview.cardboard.tracking;

/**
 * Camera and sensor timestamps come in different clocks depending on the
 * vendor: either elapsedRealtimeNanos or System.nanoTime. This maps both to
 * elapsedRealtimeNanos and falls back to a typical camera age when neither
 * clock gives a plausible answer.
 */
public final class FrameClock {
    private static final long MAX_AGE_NS = 400_000_000L;
    private static final long FUTURE_TOLERANCE_NS = 5_000_000L;

    private FrameClock() {
    }

    public static long toElapsed(long timestampNs, long elapsedNowNs, long monotonicNowNs,
                                 long fallbackAgeNs) {
        if (plausible(elapsedNowNs - timestampNs)) {
            return Math.min(timestampNs, elapsedNowNs);
        }
        long monotonicAge = monotonicNowNs - timestampNs;
        if (plausible(monotonicAge)) {
            return elapsedNowNs - Math.max(0L, monotonicAge);
        }
        return elapsedNowNs - fallbackAgeNs;
    }

    private static boolean plausible(long ageNs) {
        return ageNs >= -FUTURE_TOLERANCE_NS && ageNs <= MAX_AGE_NS;
    }
}

package com.arview.cardboard.hands;

import android.os.SystemClock;

/**
 * The hands as the renderer sees them this frame: two fixed slots in screen
 * coordinates, smoothed and moved to the moment of the picture on screen.
 */
public final class HandState {
    public interface Mapper {
        /** Converts landmarks to normalised device coordinates, y up. */
        boolean toNdc(HandTracker.Hand hand, float[] out42);
    }

    private static final long STALE_MS = 400L;

    public final boolean[] present = new boolean[2];
    public final float[][] points = new float[2][42];
    public final boolean[] pinch = new boolean[2];
    public final float[] pinchStrength = new float[2];
    public final boolean[] fist = new boolean[2];
    public final float[] menuProgress = new float[2];
    /** The hand that drives the cursor, or -1. */
    public int primary = -1;
    /** Changes whenever the cursor moves over to another hand. */
    public int primaryTrack = 0;

    private final HandFilter[] filters = {new HandFilter(), new HandFilter()};
    private final int[] tracks = new int[2];
    private final long[] captures = new long[2];
    private final float[] mapped = new float[42];

    public void reset() {
        for (int s = 0; s < 2; s++) {
            drop(s);
        }
        primary = -1;
    }

    public void update(HandTracker tracker, Mapper mapper, long targetNs, float dt) {
        HandTracker.Snapshot snapshot = tracker.getLatest();
        boolean fresh = SystemClock.uptimeMillis() - snapshot.timestampMs < STALE_MS;
        for (int s = 0; s < 2; s++) {
            HandTracker.Hand hand = fresh ? snapshot.hands[s] : null;
            if (hand == null) {
                drop(s);
                continue;
            }
            if (hand.trackId != tracks[s]) {
                filters[s].reset();
                tracks[s] = hand.trackId;
                captures[s] = 0L;
            }
            if (hand.captureNs != captures[s]) {
                if (mapper.toNdc(hand, mapped)) {
                    filters[s].add(hand.captureNs, mapped);
                    captures[s] = hand.captureNs;
                } else if (!filters[s].isInitialized()) {
                    drop(s);
                    continue;
                }
            }
            filters[s].sample(targetNs, dt, points[s]);
            present[s] = true;
            pinch[s] = hand.pinch;
            pinchStrength[s] = hand.pinchStrength;
            fist[s] = hand.fist;
            menuProgress[s] = hand.menuProgress;
        }
        choosePrimary();
    }

    private void choosePrimary() {
        int next = primary;
        if (next < 0 || !present[next]) {
            next = present[0] ? 0 : present[1] ? 1 : -1;
        } else {
            int other = 1 - next;
            if (present[other] && pinch[other] && !pinch[next]) {
                next = other;
            }
        }
        if (next != primary) {
            primary = next;
            primaryTrack++;
        } else if (next >= 0 && lastPrimaryTrack != tracks[next]) {
            primaryTrack++;
        }
        lastPrimaryTrack = next >= 0 ? tracks[next] : 0;
    }

    private int lastPrimaryTrack;

    private void drop(int s) {
        present[s] = false;
        pinch[s] = false;
        pinchStrength[s] = 0f;
        fist[s] = false;
        menuProgress[s] = 0f;
        tracks[s] = 0;
        filters[s].reset();
    }
}
